package ei.db.front;

import ei.db.ai.AiNames;
import ei.db.front.FrontDoc.Attr;
import ei.db.front.FrontDoc.Def;
import ei.db.front.FrontDoc.Import;
import ei.db.front.FrontDoc.Kind;
import ei.db.front.FrontDoc.Param;
import ei.db.front.FrontDoc.Tag;
import ei.db.front.FrontDoc.Tok;
import ei.db.front.FrontDoc.Type;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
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
  /** 이름 끝의 줄임말. */
  private static final Map<String, String> SHORT = Map.of("dt", "date", "nm", "name", "cd", "code", "amt", "amount", "no", "number", "qty", "quantity", "cnt", "count");
  private static final Set<String> VERBS = Set.of("get", "post", "put", "delete", "patch", "request", "ajax", "getJSON");
  /** 서버를 부르는 객체의 이름이나 그것을 가져온 파일. */
  private static final Pattern CLIENT = Pattern.compile("^(?:\\$|jQuery)$|(?i:axios|http|api|request|client|service|fetch)");
  /** 객체 하나로 부르는 것: axios({ url, data }). */
  private static final Set<String> CLIENTS = Set.of("axios", "$axios", "$http");

  /**
   * after 가 새로 쓴 필드 가운데, 같이 고친 글(made)에도 DTO(known, {@link FixRank#key} → 이름)에도 없고 DTO 에 비슷한 이름이 있는 것들: 「쓴 이름 → DTO 의 이름」.
   * calls 는 서버까지 이어지는 함수들의 이름. 부모 · 스토어 · 주소에서 받은 값은 이 화면이 부르는 API 의 것이 아니라 보지 않는다.
   */
  public static List<String> wrong(String path, String before, String after, Map<String, String> known, Collection<String> made, Set<String> calls) {
    FrontDoc d = FrontDoc.of(path, after);
    Given given = given(d, calls);
    Map<String, Set<Got>> got = d.ext.equals("vue") ? Map.of() : got(d, calls);
    Set<String> sure = new LinkedHashSet<>(read(d, before, got));
    sure.addAll(taken(d, before, given.names));
    sure.addAll(sent(d, before, calls));
    Set<String> names = new LinkedHashSet<>(AiNames.bound(before, after));
    names.addAll(sure);
    Set<String> real = new HashSet<>(known.values());
    List<String> out = new ArrayList<>();
    Boolean exact = null;
    for (String n : names) {
      if (real.contains(n)) continue;
      String key = FixRank.key(n);
      String same = known.get(key);
      if (same != null) {
        if (exact == null) exact = exact(before.isBlank() ? after : before, known, real);
        // eMail · xAxis 처럼 JSON 에서 대소문자가 달라지는 이름과 한 낱말 이름은 가리지 않는다.
        if (!exact || same.equals(key) || !PLAIN.matcher(same).find()) continue;
      }
      String like = same != null ? same : similar(key, known);
      if (like == null || made.stream().anyMatch(t -> FrontCheck.word(t, n))) continue;
      // r.statusNm = CODES[r.status] · r['statusNm'] = …: 화면이 만들어 붙인 필드다.
      if (Pattern.compile("(?:\\.\\s*" + Pattern.quote(n) + "|\\[\\s*['\"]" + Pattern.quote(n) + "['\"]\\s*])\\s*=(?!=)").matcher(after).find()) continue;
      if (sure.contains(n) || !foreign(d, n, given, got)) out.add(n + " → " + like);
    }
    return out;
  }

  /** 앞 두 글자가 소문자인 이름. */
  private static final Pattern PLAIN = Pattern.compile("^[a-z]{2}");
  private static final Pattern WORD = Pattern.compile("[A-Za-z_$][\\w$]*+");

  /** 화면이 DTO 의 이름을 글자 그대로 쓰는 프로젝트인가. 이름 모양을 바꿔 주고받으면(order_no) 아니다. 두 낱말 이상의 이름으로만 본다. */
  private static boolean exact(String text, Map<String, String> known, Set<String> real) {
    Set<String> same = new HashSet<>();
    Set<String> other = new HashSet<>();
    Set<String> seen = new HashSet<>();
    Matcher m = WORD.matcher(text);
    while (m.find()) {
      if (!seen.add(m.group())) continue;
      String key = FixRank.key(m.group());
      String name = known.get(key);
      if (name != null && !name.equals(key)) (real.contains(m.group()) ? same : other).add(key);
    }
    return same.size() > other.size();
  }

  private static final Set<String> GIVEN = Set.of("props", "$props", "$attrs", "$store", "$route", "$router", "$parent", "$root", "$refs", "$listeners", "route", "router", "store", "localStorage", "sessionStorage", "window", "document", "location", "$event", "event");
  private static final Pattern HOOK = Pattern.compile("use[A-Z]\\w*|inject|storeToRefs|defineProps|defineModel|withDefaults");
  private static final Set<String> LOCAL_HOOKS = Set.of("useState", "useReducer", "useRef", "useMemo", "useCallback");
  /** 주소를 바로 적어 서버를 부르는 훅. */
  private static final Pattern FETCH = Pattern.compile("use(?:Lazy)?Fetch");
  private static final Pattern MAPS = Pattern.compile("map(?:State|Getters|WritableState|Stores)");
  private static final Pattern NAME = Pattern.compile("(?<![\\w$.])(?:this\\s*\\.\\s*)?([A-Za-z_$][\\w$]*+)(?!\\s*\\()");
  private static final Pattern LOOP = Pattern.compile("(?s)\\s*(.*?)\\s+(?:in|of)\\s+(.*)");
  /** 표 · 목록 컴포넌트에 행을 넘기는 속성. */
  private static final Pattern ROWS = Pattern.compile("(?i)(?:v-bind)?:?(?:data|rows|items|options|row-?data|data-?source|value|list)");
  /** 그 가운데 표라고 볼 수 있는 것. 나머지는 칼럼을 같이 받아야 표다. */
  private static final Pattern GRID = Pattern.compile("(?i)(?:v-bind)?:?(?:data|rows|row-?data|data-?source)");
  private static final Pattern COLUMNS = Pattern.compile("(?i)(?:v-bind)?:?(?:columns?|cols|headers?|fields|column-?defs)");
  /** 칼럼 태그가 필드를 적는 속성. */
  private static final Pattern FIELD = Pattern.compile("(?i)field|prop|data-?index|data-?field|accessor-?key|field-?name");
  /** 이 파일이 아닌 프로젝트 파일의 경로. */
  private static final Pattern OURS = Pattern.compile("[.@~]{1,2}/.*");

  /** 밖에서 받은 이름들. columns 는 받은 행을 보이는 표의 칼럼 태그에 적은 필드, own 은 그렇지 않은 표의 것. grids 면 받은 행을 보이는 표가 있어, 스크립트에 적은 칼럼도 받은 것일 수 있다. */
  private record Given(Set<String> names, Set<String> columns, Set<String> own, boolean grids) {}

  /** 부모 · 스토어 · 주소 · import 에서 받은 이름들과, 거기서 만든 이름들. */
  private static Given given(FrontDoc d, Set<String> calls) {
    Set<String> out = new HashSet<>(GIVEN);
    out.addAll(d.imports.keySet());
    if (d.ext.equals("vue")) {
      Set<String> props = FrontParts.props(d);
      out.addAll(props != null ? props : undeclared(d));
    }
    List<Def> values = new ArrayList<>();
    for (Def x : d.defs) {
      boolean component = x.parent == null && (x.kind == Kind.DEFAULT || !x.name.isEmpty() && Character.isUpperCase(x.name.charAt(0)));
      if (component && x.function) for (Param p : x.params) {
        out.add(p.name());
        out.addAll(p.keys().keySet());
      }
      // memo(forwardRef(({ item }, ref) => …))
      if (component && !x.function && x.kind != Kind.CLASS) for (int k = x.from; k < x.to; k++) {
        Fn f = d.tok(k).is("(") ? function(d, k + 1) : null;
        if (f == null) continue;
        for (int[] p : f.params) names(d, p[0], p[1], out);
        break;
      }
      boolean computed = x.function && x.parent != null && x.parent.name.equals("computed");
      if (!computed && (x.kind != Kind.VARIABLE || x.function || x.from < 0)) continue;
      int from = !computed && d.tok(x.from).name("await") ? x.from + 1 : x.from;
      if (!computed && HOOK.matcher(d.tok(from).text()).matches() && !LOCAL_HOOKS.contains(d.tok(from).text()) && open(d, from) > 0) {
        if (queries(d, from, calls)) continue;
        out.add(x.name);
      }
      values.add(x);
    }
    for (int k = 0; k < d.toks.size(); k++) {
      if (!d.tok(k).name() || !MAPS.matcher(d.tok(k).text()).matches() || !d.tok(k + 1).is("(") || d.pair[k + 1] < 0) continue;
      for (int n = k + 2; n < d.pair[k + 1]; n++) if (d.tok(n).name() || d.tok(n).type() == Type.STRING) out.add(d.tok(n).text());
    }
    chosen(d, calls, out);
    // ref="grid": 컴포넌트 자신이다.
    for (Tag t : d.tags) for (Attr a : t.attrs()) if (a.name().equals("ref")) out.add(a.value());
    int[] owner = owners(d);
    int size;
    do {
      size = out.size();
      for (Def x : values) if (!out.contains(x.name) && uses(d, x.from, x.to, out, calls)) out.add(x.name);
      for (int k = 0; k < d.toks.size(); k++) if (d.tok(k).is("=>")) arrow(d, k, out, calls);
      boolean[] rows = rows(d, out);
      for (int i = 0; i < d.tags.size(); i++) for (Attr a : d.tags.get(i).attrs()) {
        Matcher m = a.name().equals("v-for") ? LOOP.matcher(a.value()) : null;
        if (m != null && m.matches() && uses(m.group(2), out)) names(m.group(1), out);
        if (owner[i] >= 0 && rows[owner[i]] && slot(a)) names(a.value(), out);
      }
    } while (out.size() > size);
    boolean[] rows = rows(d, out);
    Set<String> columns = new HashSet<>();
    Set<String> own = new HashSet<>();
    boolean grids = false;
    for (int i = 0; i < d.tags.size(); i++) {
      boolean grid = false;
      for (Attr a : d.tags.get(i).attrs()) {
        if (owner[i] >= 0 && FIELD.matcher(a.name()).matches()) (rows[owner[i]] ? columns : own).add(a.value().substring(a.value().lastIndexOf('.') + 1));
        grid |= GRID.matcher(a.name()).matches() || COLUMNS.matcher(a.name()).matches();
      }
      grids |= grid && rows[i];
    }
    return new Given(out, columns, own, grids);
  }

  private static boolean slot(Attr a) { return a.name().startsWith("#") || a.name().startsWith("v-slot") || a.name().equals("slot-scope"); }

  /** 태그마다 받은 행을 넘기는가. */
  private static boolean[] rows(FrontDoc d, Set<String> given) {
    boolean[] out = new boolean[d.tags.size()];
    for (int i = 0; i < out.length; i++) for (Attr a : d.tags.get(i).attrs()) out[i] |= ROWS.matcher(a.name()).matches() && uses(a.value(), given);
    return out;
  }

  /** 태그마다 행을 받는 가장 안쪽 태그(자신도). 없으면 -1. */
  private static int[] owners(FrontDoc d) {
    int[] out = new int[d.tags.size()];
    List<Integer> open = new ArrayList<>();
    for (int i = 0; i < out.length; i++) {
      Tag t = d.tags.get(i);
      while (!open.isEmpty() && d.tags.get(open.get(open.size() - 1)).end() <= t.from()) open.remove(open.size() - 1);
      for (Attr a : t.attrs()) if (ROWS.matcher(a.name()).matches()) {
        open.add(i);
        break;
      }
      out[i] = open.isEmpty() ? -1 : open.get(open.size() - 1);
    }
    return out;
  }

  /** props 를 다 알 수 없는 Vue 파일에서, 어디서도 만들지 않고 쓰는 이름들. */
  private static Set<String> undeclared(FrontDoc d) {
    Set<String> out = new HashSet<>();
    names(d.markup, out);
    for (int k = 2; k < d.toks.size(); k++) if (d.tok(k).name() && d.tok(k - 1).is(".") && d.tok(k - 2).name("this")) out.add(d.tok(k).text());
    Set<String> made = new HashSet<>();
    for (Def x : d.defs) made.add(x.name);
    for (Tag t : d.tags) for (Attr a : t.attrs()) {
      Matcher m = a.name().equals("v-for") ? LOOP.matcher(a.value()) : null;
      if (m != null && m.matches()) names(m.group(1), made);
      if (slot(a)) names(a.value(), made);
    }
    out.removeAll(made);
    return out;
  }

  /** 이 파일이 가져온 컴포넌트(고르는 팝업)가 이벤트로 준 값을 담은 이름들. */
  private static void chosen(FrontDoc d, Set<String> calls, Set<String> out) {
    Set<String> parts = new HashSet<>();
    for (String n : d.imports.keySet()) parts.add(FixRank.key(n));
    Set<String> handlers = new HashSet<>();
    for (Tag t : d.tags) if (parts.contains(FixRank.key(t.name()))) for (Attr a : t.attrs()) if (a.name().startsWith("@") || a.name().startsWith("v-on:")) handlers.add(a.value().trim());
    for (Def f : d.defs) {
      if (!f.function || !handlers.contains(f.name)) continue;
      Set<String> got = new HashSet<>();
      for (Param p : f.params) {
        got.add(p.name());
        got.addAll(p.keys().keySet());
      }
      for (Def x : d.defs) {
        if (x.kind != Kind.ASSIGNED || x.function || !f.contains(x.nameTok) || !uses(d, x.from, x.to, got, calls)) continue;
        int root = x.name.equals("value") && d.tok(x.nameTok - 1).is(".") ? x.nameTok - 2 : x.nameTok;
        if (!d.tok(root - 1).is(".") || d.tok(root - 2).name("this")) out.add(d.tok(root).text());
      }
    }
  }

  /** at 의 use… 훅이 이 화면의 API 를 불러 그 값을 주는가. */
  private static boolean queries(FrontDoc d, int at, Set<String> calls) {
    if (FETCH.matcher(d.tok(at).text()).matches() && calls.contains(d.tok(at).text())) return true;
    int open = open(d, at);
    for (int k = open + 1; k < d.pair[open]; k++) if (api(d, k, calls) >= 0 || d.tok(k).name() && calls.contains(d.tok(k).text()) && !d.tok(k - 1).is(".") && !d.tok(k + 1).is(":")) return true;
    return false;
  }

  /** rows.map(o => …) 에서 rows 가 받은 것이면 o 도. */
  private static void arrow(FrontDoc d, int k, Set<String> out, Set<String> calls) {
    int from = d.tok(k - 1).is(")") ? d.pair[k - 1] : k - 1;
    int open = from < 0 ? -1 : d.outer[from];
    int at = open < 0 || !d.tok(open).is("(") ? -1 : receiver(d, open - 1);
    if (at < 0 || !out.contains(d.tok(at).text()) || api(d, at, calls) >= 0) return;
    names(d, from, k, out);
  }

  /** rows.value.map 의 map 자리(at)에서 거슬러 본 첫 이름 rows. 메서드 부르기가 아니면 -1. */
  private static int receiver(FrontDoc d, int at) {
    if (at < 2 || !d.tok(at).name() || !d.tok(at - 1).is(".") && !d.tok(at - 1).is("?.")) return -1;
    int k = at - 2;
    while (k > 0) {
      if ((d.tok(k).is(")") || d.tok(k).is("]")) && d.pair[k] > 0) k = d.pair[k] - 1;
      else if (d.tok(k).name() && (d.tok(k - 1).is(".") || d.tok(k - 1).is("?.")) && !d.tok(k - 2).name("this")) k -= 2;
      else break;
    }
    return k;
  }

  /** 식이 받은 이름을 값으로 쓰는가. 타입 이름과 이 화면의 API 에 넘기는 인자는 값이 아니다. */
  private static boolean uses(FrontDoc d, int from, int to, Set<String> given, Set<String> calls) {
    for (int k = Math.max(from, 0); k < to; k++) {
      if (!d.tok(k).name() || (d.tok(k - 1).is(".") || d.tok(k - 1).is("?.")) && !d.tok(k - 2).name("this")) continue;
      int last = api(d, k, calls);
      int open = last < 0 ? -1 : open(d, last);
      if (open > 0) {
        k = d.pair[open];
        continue;
      }
      String name = d.tok(k).text();
      int end = typed(d, k);
      boolean type = d.tok(k - 1).name("as") || d.tok(k - 1).name("satisfies");
      // 우리 파일에서 가져온 함수가 만든 값은 무엇이 드는지 모른다.
      if (!type && d.tok(end + 1).is("(") && d.imports.containsKey(name) && OURS.matcher(d.imports.get(name).spec()).matches()) return true;
      if (!type && !d.tok(end + 1).is("(") && !d.tok(k + 1).is(":") && given.contains(name)) return true;
      k = end;
    }
    return false;
  }

  /** 이름 뒤에 붙은 타입 파라미터 ref&lt;Order[]&gt; 의 「&gt;」. 없으면 이름 자리. */
  private static int typed(FrontDoc d, int at) {
    if (!d.tok(at + 1).is("<") || d.tok(at).to() != d.tok(at + 1).from()) return at;
    int depth = 0;
    for (int k = at + 1; k < d.toks.size() && k < at + MAX_TYPE; k++) {
      Tok t = d.tok(k);
      if (t.is(";") || t.is(")") || t.is("}") || t.is("&&") || t.is("||")) return at;
      if (t.is("<")) depth++;
      if (t.is(">") && --depth == 0) return k;
      if (d.pair[k] > k) k = d.pair[k];
    }
    return at;
  }

  private static final int MAX_TYPE = 200;

  /** 이름 뒤의 부르는 「(」. 부르기가 아니면 -1. */
  private static int open(FrontDoc d, int at) {
    int open = typed(d, at) + 1;
    return d.tok(open).is("(") && d.pair[open] > 0 ? open : -1;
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

  private static void names(FrontDoc d, int from, int to, Set<String> out) {
    for (int k = Math.max(from, 0); k < to; k++) if (d.tok(k).name()) out.add(d.tok(k).text());
  }

  /** ag-Grid 의 valueGetter: p => p.data.custName. */
  private static final Pattern ROW_DATA = Pattern.compile("\\bdata\\s*\\??\\.");

  /** 이 필드를 받은 값에서만 읽는가. JSP 의 ${ } 는 화면을 연 컨트롤러가 준 것이고, 스크립트에서는 API 가 준 행(got)만 확실하다. */
  private static boolean foreign(FrontDoc d, String field, Given given, Map<String, Set<Got>> got) {
    boolean page = d.page && !d.ext.equals("vue");
    Matcher m = Pattern.compile("(?<![\\w$.])(?:this\\s*\\??\\.\\s*)?([A-Za-z_$][\\w$]*+)(?:\\s*\\??\\.\\s*[\\w$]++|\\[[^\\]\\n]*+]){0,20}?\\s*\\??\\.\\s*" + Pattern.quote(field) + "(?![\\w$])").matcher(d.text);
    boolean read = false;
    while (m.find()) {
      read = true;
      if (page) {
        int at = d.inScript(m.start()) ? d.tokAt(m.start()) : -1;
        if (at >= 0 && d.tok(at).type() != Type.STRING && row(got, m.group(1), at)) return false;
      }
      else if (!given.names.contains(m.group(1)) && !(given.grids && ROW_DATA.matcher(m.group()).find())) return false;
    }
    return read || given.columns.contains(field) || given.grids && !given.own.contains(field);
  }

  // ---------------------------------------------------------------- API 가 준 행

  /** API 가 준 값을 담은 이름이 통하는 토큰 범위. row 면 목록의 한 건이다. */
  private record Got(int from, int to, boolean row) {}
  /** 함수 하나의 파라미터들과 본문의 토큰 범위. */
  private record Fn(List<int[]> params, int from, int to) {}

  /** 값을 다른 변수 · 함수로 몇 번 넘기는 데까지 따라가는가. */
  private static final int MAX_ROUNDS = 20;
  private static final Set<String> DONE = Set.of("success", "callback", "onSuccess", "done", "complete");
  private static final Set<String> THEN = Set.of("done", "then", "success");
  private static final Set<String> EACH = Set.of("map", "forEach", "filter", "find", "some", "every", "flatMap");

  /** at 에서 시작하는 함수(화살표 · function · 메서드). 아니면 null. */
  private static @Nullable Fn function(FrontDoc d, int at) {
    int k = d.tok(at).name("async") ? at + 1 : at;
    int arrow = d.arrow(k, d.toks.size());
    if (arrow > 0) {
      int body = arrow + 1;
      int to = d.tok(body).is("{") && d.pair[body] > 0 ? d.pair[body] : d.exprEnd(body, d.toks.size());
      if (d.tok(k).name()) return new Fn(List.of(new int[]{k, k + 1}), body, to);
      while (!d.tok(k).is("(")) k++;
      return new Fn(d.split(k + 1, d.pair[k], ","), body, to);
    }
    if (d.tok(k).name("function") && d.tok(k + 1).name()) k++;
    if (!d.tok(k).name() || !d.tok(k + 1).is("(") || d.pair[k + 1] < 0) return null;
    int body = d.pair[k + 1] + 1;
    return d.tok(body).is("{") && d.pair[body] > 0 ? new Fn(d.split(k + 2, d.pair[k + 1], ","), body, d.pair[body]) : null;
  }

  /** 스크립트에서 API 가 준 값을 담은 이름들: 성공 콜백 · then 의 파라미터, 거기서 꺼낸 변수와 돌며 받은 행. */
  private static Map<String, Set<Got>> got(FrontDoc d, Set<String> calls) {
    Map<String, Set<Got>> out = new HashMap<>();
    Map<String, Def> functions = new HashMap<>();
    Map<String, Def> declared = new HashMap<>();
    for (Def x : d.defs) {
      if (x.function) functions.putIfAbsent(x.name, x);
      else if (x.kind == Kind.VARIABLE) declared.putIfAbsent(x.name, x);
    }
    boolean more = true;
    for (int round = 0; more && round < MAX_ROUNDS; round++) {
      more = false;
      for (Def x : d.defs) {
        if (x.function || x.kind != Kind.VARIABLE && x.kind != Kind.ASSIGNED || d.tok(x.nameTok - 1).is(".")) continue;
        int root = x.from;
        while (d.tok(root).name("await") || d.tok(root).is("(")) root++;
        boolean row = d.tok(x.to - 1).is("]") && !d.tok(root).is("[");
        if ((api(d, root, calls) < 0 || row) && !has(out, d, root)) continue;
        Def first = x.kind == Kind.ASSIGNED ? declared.get(x.name) : x;
        int[] in = first == null && !row ? new int[]{0, d.toks.size()} : block(d, (first == null ? x : first).nameTok);
        more |= put(out, x.name, new Got(in[0], in[1], row));
      }
      for (int k = 0; k < d.toks.size(); k++) {
        if (!d.tok(k).name()) continue;
        int last = api(d, k, calls);
        int open = open(d, last < 0 ? k : last);
        if (open < 0) continue;
        List<int[]> args = d.split(open + 1, d.pair[open], ",");
        if (last >= 0) {
          for (int[] a : args) {
            more |= give(d, a[0], 0, false, functions, out);
            if (d.tok(a[0]).is("{") && d.pair[a[0]] > 0) for (int[] p : d.split(a[0] + 1, d.pair[a[0]], ",")) if (DONE.contains(d.tok(p[0]).text())) more |= give(d, d.tok(p[0] + 1).is(":") ? p[0] + 2 : p[0], 0, false, functions, out);
          }
          for (int end = d.pair[open]; d.tok(end + 1).is(".") && d.tok(end + 2).name() && d.tok(end + 3).is("(") && d.pair[end + 3] > 0; end = d.pair[end + 3]) if (THEN.contains(d.tok(end + 2).text())) more |= give(d, end + 4, 0, false, functions, out);
          continue;
        }
        if (args.isEmpty()) continue;
        String name = d.tok(k).text();
        boolean dot = d.tok(k - 1).is(".");
        if (dot && name.equals("each")) {
          // $.each(rows, function (i, r) …) · $(rows).each(function (i, r) …)
          boolean wrapped = d.tok(k - 2).is(")") && d.pair[k - 2] > 0;
          int rows = wrapped ? d.pair[k - 2] + 1 : args.get(0)[0];
          if (has(out, d, rows) && (wrapped || args.size() > 1)) more |= give(d, args.get(wrapped ? 0 : 1)[0], 1, true, functions, out);
        }
        else if (dot && EACH.contains(name) && has(out, d, receiver(d, k))) more |= give(d, args.get(0)[0], 0, true, functions, out);
        else if (!dot && functions.containsKey(name)) for (int i = 0; i < args.size(); i++) {
          int a = args.get(i)[0];
          if (has(out, d, a)) more |= give(d, k, i, args.get(i)[1] == a + 1 && row(out, d.tok(a).text(), a), functions, out);
        }
        else if (name.equals("for")) {
          int item = d.tok(open + 2).name() ? open + 2 : open + 1;
          int body = d.pair[open] + 1;
          if (d.tok(item + 1).name("of") && has(out, d, item + 2)) more |= put(out, d.tok(item).text(), new Got(item, d.tok(body).is("{") && d.pair[body] > 0 ? d.pair[body] : d.exprEnd(body, d.toks.size()), true));
        }
      }
    }
    return out;
  }

  /** at 의 함수(이 파일의 함수 이름일 수도)가 index 번째 파라미터로 API 가 준 값을 받는다. */
  private static boolean give(FrontDoc d, int at, int index, boolean row, Map<String, Def> functions, Map<String, Set<Got>> out) {
    Fn f = function(d, at);
    if (f != null) return index < f.params.size() && d.tok(f.params.get(index)[0]).name() && put(out, d.tok(f.params.get(index)[0]).text(), new Got(f.from, f.to, row));
    Def x = d.tok(at).name() ? functions.get(d.tok(at).text()) : null;
    return x != null && index < x.params.size() && !x.params.get(index).name().isEmpty() && put(out, x.params.get(index).name(), new Got(x.body, x.to, row));
  }

  private static boolean put(Map<String, Set<Got>> out, String name, Got g) { return out.computeIfAbsent(name, n -> new HashSet<>()).add(g); }

  private static boolean has(Map<String, Set<Got>> got, FrontDoc d, int at) {
    if (at < 0 || !d.tok(at).name() || d.tok(at - 1).is(".")) return false;
    for (Got g : got.getOrDefault(d.tok(at).text(), Set.of())) if (at >= g.from && at < g.to) return true;
    return false;
  }

  private static boolean row(Map<String, Set<Got>> got, String name, int at) {
    for (Got g : got.getOrDefault(name, Set.of())) if (g.row && at >= g.from && at < g.to) return true;
    return false;
  }

  /** 토큰을 감싼 가장 안쪽 { } 의 범위. 없으면 파일 전체. */
  private static int[] block(FrontDoc d, int at) {
    int open = d.outer[at];
    while (open >= 0 && !d.tok(open).is("{")) open = d.outer[open];
    return open < 0 || d.pair[open] < 0 ? new int[]{0, d.toks.size()} : new int[]{open, d.pair[open]};
  }

  /** 스크립트가 API 가 준 행에서 새로 읽는 이름들: item.custName · res.list[0].custName. */
  private static Set<String> read(FrontDoc d, String before, Map<String, Set<Got>> got) {
    Set<String> out = new LinkedHashSet<>();
    if (got.isEmpty()) return out;
    for (int k = 0; k < d.toks.size(); k++) {
      if (!has(got, d, k)) continue;
      boolean row = row(got, d.tok(k).text(), k);
      int at = k + 1;
      while (true) {
        if (d.tok(at).is("[") && d.pair[at] > 0) {
          row = true;
          at = d.pair[at] + 1;
        }
        else if ((d.tok(at).is(".") || d.tok(at).is("?.")) && d.tok(at + 1).name() && !d.tok(at + 2).is("(")) {
          if (row) out.add(d.tok(at + 1).text());
          at += 2;
        }
        else break;
      }
    }
    out.removeIf(n -> AiNames.own(n, before, d.text));
    return out;
  }

  /** rows.map(({ custName }) => …) 처럼 받은 것이 아닌 행에서 꺼낸 새 이름들. */
  private static Set<String> taken(FrontDoc d, String before, Set<String> given) {
    Set<String> out = new LinkedHashSet<>();
    for (int k = 0; k < d.toks.size(); k++) {
      if (!d.tok(k).name() || !EACH.contains(d.tok(k).text()) || !d.tok(k + 1).is("(")) continue;
      int root = receiver(d, k);
      Fn f = root < 0 || !d.tok(root).name() || given.contains(d.tok(root).text()) ? null : function(d, k + 2);
      int open = f == null || f.params.isEmpty() ? -1 : f.params.get(0)[0];
      if (open < 0 || !d.tok(open).is("{") || d.pair[open] < 0) continue;
      for (int[] p : d.split(open + 1, d.pair[open], ",")) if (d.tok(p[0]).name()) out.add(d.tok(p[0]).text());
    }
    out.removeIf(n -> FrontCheck.word(before, n) || Pattern.compile("(?<![\\w$.])" + Pattern.quote(n) + "\\s*(?::|=(?![=>]))").matcher(d.text).find());
    return out;
  }

  // ---------------------------------------------------------------- 보내는 값

  /** k 에서 시작하는 이름이 서버를 부르는 함수(getOrders · orderApi.list · axios.post · $.ajax)면 그 마지막 이름의 자리, 아니면 -1. */
  private static int api(FrontDoc d, int k, Set<String> calls) {
    if (!d.tok(k).name() || d.tok(k - 1).is(".") || d.tok(k - 1).is("?.")) return -1;
    int root = d.tok(k).name("this") && d.tok(k + 1).is(".") ? k + 2 : k;
    int last = d.tok(root + 1).is(".") && d.tok(root + 2).name() ? root + 2 : root;
    String top = d.tok(root).text();
    String name = d.tok(last).text();
    Import from = root == k ? d.imports.get(top) : null;
    if (last > root) {
      boolean api = VERBS.contains(name) ? CLIENT.matcher(top).find() || from != null && CLIENT.matcher(from.spec()).find() : from != null && calls.contains(name);
      return api ? last : -1;
    }
    if (CLIENTS.contains(top)) return last;
    if (from != null) return calls.contains(top) || calls.contains(from.name()) ? last : -1;
    if (root != k || !calls.contains(top)) return -1;
    // 다른 스크립트의 전역 함수이거나, 주소를 받는 이 파일의 공통 함수.
    if (d.tok(k + 2).type() == Type.STRING && d.tok(k + 2).text().contains("/")) return last;
    for (Def x : d.defs) if (x.name.equals(top)) return -1;
    return d.tok(k - 1).name("function") ? -1 : last;
  }

  /** 서버를 부르는 함수에 넘기는 { … } 의 이름 가운데 새로 쓴 것. */
  private static Set<String> sent(FrontDoc d, String before, Set<String> calls) {
    Set<String> out = new LinkedHashSet<>();
    Set<Integer> seen = new HashSet<>();
    for (int k = 0; k + 1 < d.toks.size(); k++) {
      int last = api(d, k, calls);
      int open = last < 0 || HOOK.matcher(d.tok(last).text()).matches() ? -1 : open(d, last);
      if (open > 0) for (int[] a : d.split(open + 1, d.pair[open], ",")) value(d, a[0], a[1], out, seen);
    }
    out.removeIf(n -> FrontCheck.word(before, n));
    return out;
  }

  /** 받은 값을 그대로 돌려주거나 합치는 함수들. */
  private static final Set<String> WRAPS = Set.of("stringify", "ref", "reactive", "shallowRef", "shallowReactive", "toRaw", "unref", "assign", "extend", "cloneDeep", "structuredClone");
  /** 이 키나 함수가 든 객체는 보내는 값이 아니라 요청 설정이다. 보내는 값은 params · data 에 든다. */
  private static final Set<String> CONFIG = Set.of("url", "method", "headers", "params");
  private static final Set<String> BODY = Set.of("params", "data", "body");

  /** 보내는 값 from~to 에 적은 이름들. 변수면 그것을 만든 곳을 본다. */
  private static void value(FrontDoc d, int from, int to, Set<String> out, Set<Integer> seen) {
    while (from < to && (d.tok(from).is("...") || d.tok(from).name("await"))) from++;
    if (from >= to || !seen.add(from)) return;
    if (d.pair[from] > from) {
      if (d.tok(from).is("{")) object(d, from, out, seen);
      else for (int[] r : d.split(from + 1, d.pair[from], ",")) value(d, r[0], r[1], out, seen);
      return;
    }
    if (!d.tok(from).name() || function(d, from) != null) return;
    boolean self = d.tok(from).name("this") && d.tok(from + 1).is(".");
    int name = self ? from + 2 : from;
    int last = name;
    while (d.tok(last + 1).is(".") && d.tok(last + 2).name()) last += 2;
    int open = open(d, last);
    if (open > 0) {
      List<int[]> args = d.split(open + 1, d.pair[open], ",");
      if (WRAPS.contains(d.tok(last).text())) for (int[] a : args) value(d, a[0], a[1], out, seen);
      Fn f = d.tok(last).text().equals("map") && !args.isEmpty() ? function(d, args.get(0)[0]) : null;
      if (f == null) return;
      if (!d.tok(f.from).is("{")) value(d, f.from, f.to, out, seen);
      else for (int k = f.from; k < f.to; k++) if (d.tok(k).name("return") && d.outer[k] == f.from) value(d, k + 1, f.to, out, seen);
      return;
    }
    if (last > name && !(last == name + 2 && d.tok(last).text().equals("value"))) return;
    Def made = made(d, d.tok(name).text(), from, self);
    if (made != null) value(d, made.from, made.to, out, seen);
  }

  private static void object(FrontDoc d, int open, Set<String> out, Set<Integer> seen) {
    List<int[]> parts = d.split(open + 1, d.pair[open], ",");
    boolean config = false;
    for (int[] r : parts) config |= CONFIG.contains(d.tok(r[0]).text()) || function(d, d.tok(r[0] + 1).is(":") ? r[0] + 2 : r[0]) != null;
    for (int[] r : parts) {
      Tok t = d.tok(r[0]);
      boolean colon = d.tok(r[0] + 1).is(":");
      int at = colon ? r[0] + 2 : r[0];
      if (t.is("...")) value(d, r[0], r[1], out, seen);
      else if (!t.name() && t.type() != Type.STRING || !WORD.matcher(t.text()).matches()) continue;
      else if (BODY.contains(t.text()) && (config || colon && d.tok(at).is("{"))) value(d, at, r[1], out, seen);
      // 빈 배열은 달력 · 고르기에 쓰는 화면 값일 때가 많다.
      else if (!config && !(d.tok(at).is("[") && d.pair[at] == at + 1)) {
        out.add(t.text());
        if (colon) value(d, at, r[1], out, seen);
      }
    }
  }

  /** at 에서 보이는 변수 name 을 만든 선언. self 면 data() 의 프로퍼티. 모르면 null. */
  private static @Nullable Def made(FrontDoc d, String name, int at, boolean self) {
    Def best = null;
    int inner = -1;
    for (Def x : d.defs) {
      if (self) {
        if (x.kind == Kind.PROPERTY && !x.function && x.name.equals(name) && x.parent != null && x.parent.name.equals("data")) return x;
        continue;
      }
      int[] in = null;
      if (x.function && at >= x.from && at < x.to) for (Param p : x.params) if (p.name().equals(name) || p.keys().containsKey(name)) in = new int[]{x.from, x.to};
      boolean variable = in == null && x.kind == Kind.VARIABLE && x.name.equals(name);
      if (variable) in = block(d, x.nameTok);
      if (in == null || at < in[0] || at >= in[1] || in[0] < inner) continue;
      inner = in[0];
      best = variable && !x.function && x.key == null ? x : null;
    }
    return best;
  }

  private static @Nullable String similar(String key, Map<String, String> known) {
    if (key.length() < MIN) return null;
    String best = null;
    int least = Integer.MAX_VALUE;
    for (Map.Entry<String, String> e : known.entrySet()) {
      int size = Math.max(key.length(), e.getKey().length());
      int n = full(key).equals(full(e.getKey())) ? 0 : distance(key, e.getKey());
      if (e.getKey().length() < MIN || n > size / PER || n >= least) continue;
      least = n;
      best = e.getValue();
    }
    return best;
  }

  /** 끝의 줄임말을 푼 이름: regdt → regdate. */
  private static String full(String key) {
    for (Map.Entry<String, String> e : SHORT.entrySet()) if (key.length() > e.getKey().length() && key.endsWith(e.getKey())) return key.substring(0, key.length() - e.getKey().length()) + e.getValue();
    return key;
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
