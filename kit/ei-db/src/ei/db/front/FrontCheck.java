package ei.db.front;

import ei.db.ai.AiLinks;
import ei.db.front.FrontDoc.Attr;
import ei.db.front.FrontDoc.Def;
import ei.db.front.FrontDoc.Kind;
import ei.db.front.FrontDoc.Tag;
import ei.db.front.FrontDoc.Tok;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 고친 화면 파일(Vue · JS · TS)이 돌지 않게 된 곳을 찾는다: 괄호 · 태그 짝, 두 번 선언한 이름, 없어졌는데 아직 쓰는 이름, 빠진 import, 화면에서만 쓰는 이름.
 * 고치기 전에도 그랬던 것은 내지 않는다. IntelliJ 클래스를 쓰지 않는다.
 */
public final class FrontCheck {
  private FrontCheck() {}

  private static final String BRACKET = "괄호 짝이 맞지 않는다: ";
  private static final String TAG = "태그 짝이 맞지 않는다: ";
  private static final String TWICE = "두 번 선언한 이름: ";
  private static final String LOST_IMPORT = "쓰는데 빠진 import: ";
  private static final String GONE = "없앴는데 아직 쓰는 이름: ";
  private static final String NO_IMPORT = "import 가 없는 이름: ";
  private static final String UNKNOWN = "script 에 없는데 화면에서 쓰는 이름: ";
  private static final String UNDECLARED = "선언하지 않고 쓰는 이름: ";
  private static final String NOT_IN_DATA = "data · methods 에 없는데 this 로 쓰는 이름: ";
  private static final List<String> BROKEN = List.of(BRACKET, TAG, TWICE, LOST_IMPORT, GONE, NO_IMPORT, UNKNOWN, UNDECLARED, NOT_IN_DATA);

  public static boolean reads(String name) { return FILE.matcher(name).matches(); }

  /** 지우라고 한 일이어도 고쳐야 하는 것인가. */
  public static boolean broken(String line) { return BROKEN.stream().anyMatch(line::contains); }

  private static final Pattern FILE = Pattern.compile(".*\\.(?:vue|[mc]?[jt]s)");
  /** 'vue' 에서 가져와야 쓸 수 있는 것들. */
  private static final Set<String> VUE = Set.of("ref", "reactive", "computed", "watch", "watchEffect", "onMounted", "onBeforeMount", "onUnmounted", "onBeforeUnmount", "onUpdated", "onActivated", "onDeactivated",
                                                "nextTick", "toRefs", "toRef", "toRaw", "unref", "shallowRef", "shallowReactive", "readonly", "provide", "inject", "defineAsyncComponent", "useSlots", "useAttrs", "markRaw", "h");
  private static final Pattern TEMPLATE = Pattern.compile("(?s)<template\\b[^>]*>(.*)</template>");
  private static final Pattern MARKUP = Pattern.compile("(?s)<!--.*?-->|<(/?)([A-Za-z][\\w.:-]*)((?:[^>\"']|\"[^\"]*\"|'[^']*')*?)(/?)>");
  private static final Set<String> VOID = Set.of("area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta", "param", "source", "track", "wbr");
  /** 닫지 않아도 되는 태그. */
  private static final Set<String> LOOSE = Set.of("p", "li", "option", "tr", "td", "th", "thead", "tbody", "tfoot", "dt", "dd");
  private static final Pattern MUSTACHE = Pattern.compile("(?s)\\{\\{(.*?)}}");
  private static final Pattern STRING = Pattern.compile("'(?:\\\\.|[^'\\\\])*'|`([^`]*)`");
  private static final Pattern HOLE = Pattern.compile("\\$\\{([^{}]*)}");
  private static final Pattern ROOT = Pattern.compile("(?<![\\w$.])([A-Za-z_$][\\w$]*)(?!\\s*:(?!:)|[\\w$])");
  private static final Pattern NAME = Pattern.compile("[A-Za-z_$][\\w$]*");
  private static final Set<String> KNOWN = Set.of("true", "false", "null", "undefined", "in", "of", "typeof", "instanceof", "new", "return", "if", "else", "const", "let", "var", "void", "delete", "this", "async", "await", "function", "NaN", "Infinity",
                                                  "Math", "Number", "String", "Date", "Array", "Object", "JSON", "Boolean", "RegExp", "Map", "Set", "Intl", "BigInt", "Error", "Symbol", "console", "parseInt", "parseFloat", "isNaN", "isFinite",
                                                  "encodeURIComponent", "decodeURIComponent", "encodeURI", "decodeURI", "as", "any", "string", "number", "boolean", "unknown", "arguments");

  /** name 은 파일 이름. 한 줄에 한 가지. */
  public static List<String> problems(String name, String before, String after) {
    if (!reads(name)) return List.of();
    FrontDoc was = FrontDoc.of(name, before);
    FrontDoc now = FrontDoc.of(name, after);
    List<String> out = new ArrayList<>();
    if (alone(was) == null && alone(now) != null) {
      // 괄호가 틀리면 그 뒤의 것은 믿을 수 없다.
      out.add(BRACKET + alone(now));
      return out;
    }
    if (tag(before).isEmpty()) add(out, TAG, List.of(tag(after)));
    Set<String> had = top(was);
    Set<String> has = top(now);
    Set<String> twice = twice(now);
    twice.removeAll(twice(was));
    add(out, TWICE, twice);
    Set<String> gone = new LinkedHashSet<>(had);
    gone.removeAll(has);
    gone.removeIf(n -> now.imports.containsKey(n) || !used(now, n));
    Set<String> imports = new LinkedHashSet<>(gone);
    imports.retainAll(was.imports.keySet());
    add(out, LOST_IMPORT, imports);
    Set<String> declared = new LinkedHashSet<>(gone);
    declared.removeAll(imports);
    add(out, GONE, declared);
    Set<String> vue = new LinkedHashSet<>();
    // 저절로 import 되는 프로젝트면 import 없이 쓰는 것이 맞다.
    if ((before.isBlank() ? now : was).imports.values().stream().anyMatch(i -> i.spec().equals("vue"))) for (String n : VUE) if (bare(now, n) && !bare(was, n)) vue.add(n);
    add(out, NO_IMPORT, vue);
    // 저절로 import 되는 프로젝트면 새 이름도 다른 파일의 것일 수 있다.
    if (VUE.stream().noneMatch(n -> bare(before.isBlank() ? now : was, n))) {
      Set<String> calls = undeclared(now);
      calls.removeAll(vue);
      calls.removeAll(gone);
      calls.removeIf(n -> word(before, n));
      add(out, UNDECLARED, calls);
    }
    // mixins · extends 로 받은 이름은 이 파일에 없는 것이 맞다.
    if (name.endsWith(".vue") && !now.scripts.isEmpty() && now.toks.stream().noneMatch(t -> t.name("mixins") || t.name("extends"))) {
      Set<String> fresh = unknown(now, after);
      fresh.removeAll(unknown(was, before));
      fresh.removeAll(gone);
      add(out, UNKNOWN, fresh);
      Set<String> mine = unset(now, after);
      mine.removeIf(n -> word(before, n));
      add(out, NOT_IN_DATA, mine);
    }
    return out;
  }

  private static void add(List<String> out, String head, Iterable<String> names) {
    String all = String.join(", ", names);
    if (!all.isEmpty()) out.add(head + all);
  }

  /** 짝이 없는 첫 괄호가 있는 줄. 없으면 null. */
  private static @Nullable String alone(FrontDoc d) {
    for (int k = 0; k < d.toks.size(); k++) {
      Tok t = d.tok(k);
      if (d.pair[k] >= 0 || !(t.is("(") || t.is(")") || t.is("{") || t.is("}") || t.is("[") || t.is("]"))) continue;
      int from = d.text.lastIndexOf('\n', Math.max(0, t.from() - 1)) + 1;
      int to = d.text.indexOf('\n', t.from());
      return d.text.substring(Math.min(from, t.from()), to < 0 ? d.text.length() : to).strip();
    }
    return null;
  }

  /** 여닫는 짝이 맞지 않는 첫 태그. 맞으면 빈 글. */
  private static String tag(String text) {
    Matcher t = TEMPLATE.matcher(text);
    if (!t.find()) return "";
    List<String> open = new ArrayList<>();
    Matcher m = MARKUP.matcher(t.group(1));
    while (m.find()) {
      String name = m.group(2);
      if (name == null || VOID.contains(name) || LOOSE.contains(name) || !m.group(4).isEmpty()) continue;
      if (m.group(1).isEmpty()) open.add(name);
      else if (open.isEmpty() || !open.get(open.size() - 1).equals(name)) return open.isEmpty() ? "</" + name + ">" : "<" + open.get(open.size() - 1) + ">";
      else open.remove(open.size() - 1);
    }
    return open.isEmpty() ? "" : "<" + open.get(open.size() - 1) + ">";
  }

  /** 파일 맨 위에 선언한 이름들. */
  private static Set<String> top(FrontDoc d) {
    Set<String> out = new LinkedHashSet<>(d.imports.keySet());
    for (Def x : d.defs) if (declared(x)) out.add(x.name);
    return out;
  }

  private static boolean declared(Def x) { return x.parent == null && (x.kind == Kind.VARIABLE || x.kind == Kind.FUNCTION || x.kind == Kind.CLASS); }

  private static Set<String> twice(FrontDoc d) {
    Map<String, Integer> at = new HashMap<>();
    Set<String> out = new LinkedHashSet<>();
    for (Def x : d.defs) {
      // 타입스크립트의 오버로드와 var 다시 쓰기는 틀린 것이 아니다.
      if (!declared(x) || d.outer[x.nameTok] >= 0 && x.key == null || d.tok(x.nameTok - 1).name("var")) continue;
      Integer first = at.putIfAbsent(x.name, x.nameTok);
      if (first != null && first != x.nameTok || d.imports.containsKey(x.name)) out.add(x.name);
    }
    return out;
  }

  /** 스크립트나 화면에서 그 이름을 쓰는가. */
  private static boolean used(FrontDoc d, String name) {
    // 함수의 파라미터나 지역 변수로 만든 이름이면 그것을 쓰는 것이다.
    for (Def x : d.defs) if (takes(x, name) || x.kind == Kind.VARIABLE && x.name.equals(name)) return false;
    for (int k = 0; k < d.toks.size(); k++) if (d.tok(k).name(name) && !d.tok(k - 1).is(".") && !d.tok(k - 1).is("?.") && !d.tok(k + 1).is(":")) return true;
    if (!d.ext.equals("vue")) return false;
    String kebab = kebab(name);
    for (Tag t : d.tags) if (t.name().equals(name) || t.name().equals(kebab)) return true;
    return roots(d.text).contains(name);
  }

  private static boolean takes(Def x, String name) { return x.params.stream().anyMatch(p -> p.name().equals(name) || p.keys().containsKey(name)); }

  /** import 도 선언도 없이 부르는가. */
  private static boolean bare(FrontDoc d, String name) {
    if (d.imports.containsKey(name)) return false;
    for (Def x : d.defs) if (x.name.equals(name) || takes(x, name)) return false;
    for (int k = 0; k < d.toks.size(); k++) if (d.tok(k).name(name) && (d.tok(k + 1).is("(") || d.tok(k + 1).is("<")) && !d.tok(k - 1).is(".") && !d.tok(k - 1).is("?.") && !d.tok(k - 1).name("function")) return true;
    return false;
  }

  private static final Set<String> GLOBAL = Set.of("setTimeout", "clearTimeout", "setInterval", "clearInterval", "requestAnimationFrame", "cancelAnimationFrame", "queueMicrotask", "structuredClone", "alert", "confirm", "prompt", "fetch", "atob", "btoa",
                                                   "getComputedStyle", "matchMedia", "open", "close", "print", "scrollTo", "addEventListener", "removeEventListener", "getSelection", "require", "super", "import", "eval", "Function", "Proxy", "Promise",
                                                   "defineProps", "defineEmits", "defineExpose", "defineModel", "defineOptions", "defineSlots", "withDefaults", "with", "constructor", "keyof", "infer", "satisfies", "asserts", "is", "yield", "throw", "case", "else", "extends");
  private static final Pattern CONSTANT = Pattern.compile("[A-Z][A-Z0-9]*(?:_[A-Z0-9]+)+");

  /** 부르는데 선언도 import 도 없는 함수와, 선언 없이 쓰는 대문자 상수. */
  private static Set<String> undeclared(FrontDoc d) {
    Set<String> out = new LinkedHashSet<>();
    // 이름 없는 함수의 파라미터도 선언이다.
    Set<String> params = new LinkedHashSet<>();
    for (int k = 0; k < d.toks.size(); k++) {
      int end = d.tok(k).is("(") ? d.pair[k] : -1;
      if (d.tok(k).name() && d.tok(k + 1).is("=>")) params.add(d.tok(k).text());
      if (end > k && !List.of("if", "for", "while", "switch").contains(d.tok(k - 1).text()) && (d.tok(end + 1).is("=>") || d.tok(end + 1).is("{") || d.tok(end + 1).is(":"))) for (int n = k + 1; n < end; n++) if (d.tok(n).name() && !d.tok(n + 1).is("(")) params.add(d.tok(n).text());
    }
    for (int k = 0; k < d.toks.size(); k++) {
      Tok t = d.tok(k);
      if (!t.name() || params.contains(t.text()) || d.tok(k - 1).is(".") || d.tok(k - 1).is("?.") || d.tok(k - 1).is("#") || KNOWN.contains(t.text()) || GLOBAL.contains(t.text()) || FrontDoc.KEYWORDS.contains(t.text()) || t.text().startsWith("$")) continue;
      boolean call = d.tok(k + 1).is("(") && d.pair[k + 1] > 0 && !d.tok(d.pair[k + 1] + 1).is("{") && !d.tok(d.pair[k + 1] + 1).is(":") && !d.tok(k - 1).name("function") && !d.tok(k - 1).name("new");
      if (!call && (!CONSTANT.matcher(t.text()).matches() || d.tok(k + 1).is(":"))) continue;
      if (d.imports.containsKey(t.text()) || d.defs.stream().anyMatch(x -> x.name.equals(t.text()) || takes(x, t.text()))) continue;
      // enum · type · declare 로 만든 이름이다.
      if (Pattern.compile("\\b(?:enum|type|interface|class|function|const|let|var|namespace)\\s+" + Pattern.quote(t.text()) + "(?![\\w$])").matcher(d.text).find()) continue;
      out.add(t.text());
    }
    return out;
  }

  private static final Pattern MINE = Pattern.compile("(?<![\\w$.])this\\.([A-Za-z_][\\w$]*)\\s*(\\()?");

  /** this 로 부르거나 화면에서도 쓰는데, 스크립트에 this 없이는 나오지 않는 이름들. */
  private static Set<String> unset(FrontDoc d, String text) {
    Set<String> out = new LinkedHashSet<>();
    if (!word(text, "default")) return out;
    Set<String> page = roots(text);
    for (int[] s : d.scripts) {
      String script = text.substring(s[0], s[1]);
      Matcher m = MINE.matcher(script);
      while (m.find()) if ((m.group(2) != null || page.contains(m.group(1))) && !Pattern.compile("(?<![\\w$]|this\\.)" + Pattern.quote(m.group(1)) + "(?![\\w$])").matcher(script).find()) out.add(m.group(1));
    }
    return out;
  }

  private static boolean word(String text, String name) { return Pattern.compile("(?<![\\w$])" + Pattern.quote(name) + "(?![\\w$])").matcher(text).find(); }

  /** 화면의 식에서 쓰는데 스크립트 어디에도 글자로 없고 화면에서 만들지도 않은 이름들. */
  private static Set<String> unknown(FrontDoc d, String text) {
    Set<String> script = new LinkedHashSet<>();
    for (int[] s : d.scripts) {
      Matcher m = NAME.matcher(text.substring(s[0], s[1]));
      while (m.find()) script.add(m.group());
    }
    Set<String> out = roots(text);
    out.removeIf(n -> n.startsWith("$") || KNOWN.contains(n) || script.contains(n));
    for (Tag t : d.tags) {
      for (Attr a : t.attrs()) {
        boolean slot = a.name().startsWith("#") || a.name().startsWith("v-slot");
        String made = slot ? a.value() : a.name().equals("v-for") ? a.value().replaceFirst("(?s)\\s(?:in|of)\\s.*", "") : a.value().contains("=>") ? a.value() : "";
        Matcher m = NAME.matcher(made);
        while (m.find()) if (slot || a.name().equals("v-for") || Pattern.compile("(?<![\\w$.])" + Pattern.quote(m.group()) + "\\s*(?:=>|[,)][^()]*=>)").matcher(made).find()) out.remove(m.group());
      }
    }
    return out;
  }

  /** 화면의 식({{ }} · :속성 · v- · @이벤트)에 나온, 점 앞의 이름들. */
  private static Set<String> roots(String text) {
    Set<String> out = new LinkedHashSet<>();
    Matcher t = TEMPLATE.matcher(text);
    if (!t.find()) return out;
    Matcher m = MARKUP.matcher(t.group(1));
    StringBuilder code = new StringBuilder();
    while (m.find()) {
      if (m.group(2) == null) continue;
      Matcher a = BINDING.matcher(m.group(3));
      while (a.find()) if (!a.group(1).startsWith("#") && !a.group(1).startsWith("v-slot")) code.append(a.group(2) != null ? a.group(2) : a.group(3)).append("\n;");
    }
    m = MUSTACHE.matcher(t.group(1).replaceAll("(?s)<!--.*?-->", " "));
    while (m.find()) code.append(m.group(1)).append("\n;");
    m = ROOT.matcher(STRING.matcher(code).replaceAll(x -> Matcher.quoteReplacement(holes(x.group(1)))));
    while (m.find()) out.add(m.group(1));
    out.removeAll(KNOWN);
    return out;
  }

  /** 템플릿 문자열이면 ${ } 안의 식들만. 다른 문자열은 빈 글. */
  private static String holes(@Nullable String literal) {
    StringBuilder out = new StringBuilder("''");
    Matcher m = HOLE.matcher(literal == null ? "" : literal);
    while (m.find()) out.append("+(").append(m.group(1)).append(')');
    return out.toString();
  }

  private static final Pattern BINDING = Pattern.compile("(?<=\\s)([:@#][\\w.:\\[\\]$-]*|v-[\\w.:\\[\\]$-]+)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')");

  /** OrderGrid → order-grid */
  private static String kebab(String name) { return name.replaceAll("(?<=[a-z0-9])(?=[A-Z])", "-").toLowerCase(java.util.Locale.ROOT); }

  /** from 과 last 가 든, 파일 맨 위의 변수 선언(그리드 칼럼 · computed · 상수) 이름. 함수이거나 lines 줄보다 길거나 그런 것이 없으면 null. */
  public static @Nullable String variable(String name, String text, int from, int last, int lines) {
    if (!reads(name)) return null;
    FrontDoc d = FrontDoc.of(name, text);
    for (Def x : d.defs) {
      if (!statement(x)) continue;
      int[] at = range(d, x);
      if (at[0] <= from && last < at[1] && text.substring(at[0], at[1]).lines().count() <= lines) return x.name;
    }
    return null;
  }

  /** 그 이름의 변수 선언이 있는 [시작, 끝). 없으면 null. */
  public static int @Nullable [] statement(String name, String text, String variable) {
    FrontDoc d = FrontDoc.of(name, text);
    for (Def x : d.defs) if (statement(x) && x.name.equals(variable)) return range(d, x);
    return null;
  }

  /** 이름이 있는 함수 · 선언 하나의 [from, to). 앞에 붙은 주석부터다. */
  public record Unit(String name, int from, int to) {}

  /** 맨 위의 함수 · 변수 · 클래스와, 객체 안의 메서드. 안에 든 것도 따로 나온다. */
  public static List<Unit> units(String name, String text) {
    FrontDoc d = FrontDoc.of(name, text);
    List<Unit> out = new ArrayList<>();
    for (Def x : d.defs) {
      if (!declared(x)) continue;
      int[] at = range(d, x);
      out.add(new Unit(x.name, noted(text, at[0]), at[1]));
    }
    List<Unit> top = List.copyOf(out);
    List<String> names = AiLinks.methods(text);
    List<int[]> all = AiLinks.units(text, true);
    for (int k = 0; k < all.size(); k++) {
      String n = names.get(k);
      int[] at = all.get(k);
      int line = text.lastIndexOf('\n', at[0] - 1) + 1;
      if (text.substring(line, at[0]).isBlank()) at[0] = line;
      if (top.stream().noneMatch(u -> u.name.equals(n) && u.from < at[1] && at[0] < u.to)) out.add(new Unit(n, noted(text, at[0]), at[1]));
    }
    out.sort(Comparator.comparingInt(Unit::from).thenComparingInt(u -> -u.to));
    return out;
  }

  /** 줄 앞 from 바로 위에 붙은 주석의 시작. */
  private static int noted(String text, int from) {
    int at = from;
    while (at > 0 && text.charAt(at - 1) == '\n') {
      int up = text.lastIndexOf('\n', at - 2) + 1;
      if (!NOTE.matcher(text.substring(up, at - 1)).matches()) break;
      at = up;
    }
    return at;
  }

  private static final Pattern NOTE = Pattern.compile("^\\s*(?://|/\\*|\\*).*");

  private static boolean statement(Def x) { return x.parent == null && x.kind == Kind.VARIABLE && !x.function && x.key == null; }

  private static int[] range(FrontDoc d, Def x) {
    int from = d.text.lastIndexOf('\n', Math.max(0, d.tok(x.nameTok).from() - 1)) + 1;
    int to = d.tok(x.to - 1).to();
    if (d.tok(x.to).is(";")) to = d.tok(x.to).to();
    return new int[]{from, to};
  }
}
