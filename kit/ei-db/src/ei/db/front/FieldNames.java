package ei.db.front;

import ei.db.ai.AiNames;
import ei.db.front.FrontDoc.Attr;
import ei.db.front.FrontDoc.Def;
import ei.db.front.FrontDoc.Kind;
import ei.db.front.FrontDoc.Param;
import ei.db.front.FrontDoc.Tag;
import ei.db.front.FrontDoc.Tok;
import ei.db.front.FrontDoc.Type;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 화면이 새로 쓴 필드 이름을, 그 화면이 부르는 API 의 DTO 필드와 견준다. IntelliJ 클래스를 쓰지 않는다. */
public final class FieldNames {
  private FieldNames() {}

  /** 이보다 짧은 이름은 비슷한지 가리지 않는다. */
  private static final int MIN = 4;
  /** 글자 몇 개에 하나까지 달라야 비슷한 이름인가. */
  private static final int PER = 4;
  private static final Set<String> VERBS = Set.of("get", "post", "put", "delete", "patch", "request");

  /**
   * after 가 새로 쓴 필드 가운데, 같이 고친 글(made)에도 DTO(known, {@link FixRank#key} → 이름)에도 없고 DTO 에 비슷한 이름이 있는 것들: 「쓴 이름 → DTO 의 이름」.
   * calls 는 서버까지 이어지는 함수들의 이름. 부모 · 스토어 · 주소에서 받은 값은 이 화면이 부르는 API 의 것이 아니라 보지 않는다.
   */
  public static List<String> wrong(String path, String before, String after, Map<String, String> known, Collection<String> made, Set<String> calls) {
    FrontDoc d = FrontDoc.of(path, after);
    Set<String> given = given(d);
    Set<String> names = new LinkedHashSet<>();
    for (String n : AiNames.bound(before, after)) if (!foreign(d, n, given)) names.add(n);
    names.addAll(sent(d, before, calls));
    List<String> out = new ArrayList<>();
    for (String n : names) {
      if (known.containsKey(FixRank.key(n)) || made.stream().anyMatch(t -> FrontCheck.word(t, n))) continue;
      // r.statusNm = CODES[r.status]: 화면이 만들어 붙인 필드다.
      if (Pattern.compile("\\.\\s*" + Pattern.quote(n) + "\\s*=(?!=)").matcher(after).find()) continue;
      String like = similar(FixRank.key(n), known);
      if (like != null) out.add(n + " → " + like);
    }
    return out;
  }

  private static final Set<String> GIVEN = Set.of("props", "$props", "$attrs", "$store", "$route", "$router", "$parent", "$root", "$refs", "$listeners", "route", "router", "store");
  private static final Pattern HOOK = Pattern.compile("use[A-Z]\\w*|inject|storeToRefs");
  private static final Pattern MAPS = Pattern.compile("map(?:State|Getters|WritableState|Stores)");
  private static final Pattern NAME = Pattern.compile("(?<![\\w$.])(?:this\\s*\\.\\s*)?([A-Za-z_$][\\w$]*)(?!\\s*\\()");
  private static final Pattern LOOP = Pattern.compile("(?s)\\s*(.*?)\\s+(?:in|of)\\s+(.*)");
  /** 표 · 목록 컴포넌트에 행을 넘기는 속성. */
  private static final Pattern ROWS = Pattern.compile("(?i):?(?:data|rows|items|options|row-?data|data-?source|value|list)");

  /** 부모 · 스토어 · 주소 · import 에서 받은 이름들과, 거기서 만든 이름들. */
  private static Set<String> given(FrontDoc d) {
    Set<String> out = new HashSet<>(GIVEN);
    out.addAll(d.imports.keySet());
    if (d.ext.equals("vue")) {
      Set<String> props = FrontParts.props(d);
      if (props != null) out.addAll(props);
    }
    for (Def x : d.defs) {
      if (x.parent == null && x.function && !x.name.isEmpty() && Character.isUpperCase(x.name.charAt(0))) for (Param p : x.params) {
        out.add(p.name());
        out.addAll(p.keys().keySet());
      }
      if (x.kind == Kind.VARIABLE && !x.function && x.from >= 0 && HOOK.matcher(d.tok(x.from).text()).matches() && d.tok(x.from + 1).is("(") && !d.tok(x.from).text().matches("useState|useReducer|useRef|useMemo|useCallback")) out.add(x.name);
    }
    for (int k = 0; k < d.toks.size(); k++) {
      if (!d.tok(k).name() || !MAPS.matcher(d.tok(k).text()).matches() || !d.tok(k + 1).is("(") || d.pair[k + 1] < 0) continue;
      for (int n = k + 2; n < d.pair[k + 1]; n++) if (d.tok(n).name() || d.tok(n).type() == Type.STRING) out.add(d.tok(n).text());
    }
    int size;
    do {
      size = out.size();
      for (Def x : d.defs) {
        boolean computed = x.function && x.parent != null && x.parent.name.equals("computed");
        if (computed || x.kind == Kind.VARIABLE && !x.function) if (uses(d, x.from, x.to, out)) out.add(x.name);
      }
      for (int k = 0; k < d.toks.size(); k++) if (d.tok(k).is("=>")) arrow(d, k, out);
      boolean rows = false;
      for (Tag t : d.tags) for (Attr a : t.attrs()) {
        Matcher m = a.name().equals("v-for") ? LOOP.matcher(a.value()) : null;
        if (m != null && m.matches() && uses(m.group(2), out)) names(m.group(1), out);
        if (ROWS.matcher(a.name()).matches() && uses(a.value(), out)) rows = true;
      }
      if (rows) {
        out.add(COLUMNS);
        for (Tag t : d.tags) for (Attr a : t.attrs()) if (a.name().startsWith("#") || a.name().startsWith("v-slot") || a.name().equals("slot-scope")) names(a.value(), out);
      }
    } while (out.size() > size);
    return out;
  }

  /** 받은 행을 보이는 표가 있다: 칼럼 정의의 필드도 받은 것일 수 있다. */
  private static final String COLUMNS = "[]";

  /** rows.map(o => …) 에서 rows 가 받은 것이면 o 도. */
  private static void arrow(FrontDoc d, int k, Set<String> out) {
    int from = d.tok(k - 1).is(")") ? d.pair[k - 1] : k - 1;
    int open = from < 0 ? -1 : d.outer[from];
    if (open < 3 || !d.tok(open).is("(") || !d.tok(open - 1).name() || !d.tok(open - 2).is(".") && !d.tok(open - 2).is("?.")) return;
    int at = open - 3;
    while (at > 0) {
      if ((d.tok(at).is(")") || d.tok(at).is("]")) && d.pair[at] > 0) at = d.pair[at] - 1;
      else if (d.tok(at).name() && (d.tok(at - 1).is(".") || d.tok(at - 1).is("?.")) && !d.tok(at - 2).name("this")) at -= 2;
      else break;
    }
    if (at < 0 || !out.contains(d.tok(at).text())) return;
    for (int n = from; n < k; n++) if (d.tok(n).name()) out.add(d.tok(n).text());
  }

  private static boolean uses(FrontDoc d, int from, int to, Set<String> given) {
    for (int k = Math.max(from, 0); k < to; k++) if (d.tok(k).name() && !d.tok(k + 1).is("(") && !d.tok(k + 1).is(":") && (!d.tok(k - 1).is(".") && !d.tok(k - 1).is("?.") || d.tok(k - 2).name("this")) && given.contains(d.tok(k).text())) return true;
    return false;
  }

  private static boolean uses(String code, Set<String> given) {
    Matcher m = NAME.matcher(code);
    while (m.find()) if (given.contains(m.group(1))) return true;
    return false;
  }

  private static void names(String code, Set<String> out) {
    Matcher m = NAME.matcher(code);
    while (m.find()) out.add(m.group(1));
  }

  /** 이 필드를 받은 값에서만 읽는가. JSP 의 ${ } 는 화면을 연 컨트롤러가 준 것이다. */
  private static boolean foreign(FrontDoc d, String field, Set<String> given) {
    boolean page = d.page && !d.ext.equals("vue");
    Matcher m = Pattern.compile("(?<![\\w$.])(?:this\\s*\\??\\.\\s*)?([A-Za-z_$][\\w$]*+)(?:\\s*\\??\\.\\s*[\\w$]++|\\[[^\\]\\n]*+])*?\\s*\\??\\.\\s*" + Pattern.quote(field) + "(?![\\w$])").matcher(d.text);
    boolean read = false;
    while (m.find()) {
      read = true;
      if (!page && !given.contains(m.group(1))) return false;
    }
    return read || given.contains(COLUMNS);
  }

  /** 서버를 부르는 함수 · axios.post 에 { … } 로 넘기는 이름 가운데 새로 쓴 것. */
  private static Set<String> sent(FrontDoc d, String before, Set<String> calls) {
    Set<String> out = new LinkedHashSet<>();
    for (int k = 0; k + 1 < d.toks.size(); k++) {
      if (!d.tok(k).name() || !d.tok(k + 1).is("(") || d.pair[k + 1] < 0) continue;
      boolean imported = d.tok(k - 1).is(".") ? d.imports.containsKey(d.tok(k - 2).text()) && !d.tok(k - 3).is(".") && (calls.contains(d.tok(k).text()) || VERBS.contains(d.tok(k).text())) : d.imports.containsKey(d.tok(k).text()) && (calls.contains(d.tok(k).text()) || calls.contains(d.imports.get(d.tok(k).text()).name()));
      if (!imported) continue;
      for (int[] a : d.split(k + 2, d.pair[k + 1], ",")) keys(d, a[0], out);
    }
    out.removeIf(n -> FrontCheck.word(before, n));
    return out;
  }

  private static void keys(FrontDoc d, int open, Set<String> out) {
    if (!d.tok(open).is("{") || d.pair[open] < 0) return;
    for (int[] r : d.split(open + 1, d.pair[open], ",")) {
      Tok t = d.tok(r[0]);
      if (!t.name() && t.type() != Type.STRING) continue;
      if (d.tok(r[0] + 1).is(":") && (t.text().equals("params") || t.text().equals("data"))) keys(d, r[0] + 2, out);
      else out.add(t.text());
    }
  }

  private static @Nullable String similar(String key, Map<String, String> known) {
    if (key.length() < MIN) return null;
    String best = null;
    int least = Integer.MAX_VALUE;
    for (Map.Entry<String, String> e : known.entrySet()) {
      int size = Math.max(key.length(), e.getKey().length());
      int n = distance(key, e.getKey());
      if (e.getKey().length() < MIN || n > size / PER || n >= least) continue;
      least = n;
      best = e.getValue();
    }
    return best;
  }

  private static int distance(String a, String b) {
    int[] row = new int[b.length() + 1];
    for (int j = 0; j < row.length; j++) row[j] = j;
    for (int i = 1; i <= a.length(); i++) {
      int diagonal = row[0];
      row[0] = i;
      for (int j = 1; j < row.length; j++) {
        int up = row[j];
        row[j] = Math.min(Math.min(up, row[j - 1]) + 1, diagonal + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
        diagonal = up;
      }
    }
    return row[b.length()];
  }
}
