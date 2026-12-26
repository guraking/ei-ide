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
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 고친 화면 파일(Vue · React · JSP · JS · TS)이 돌지 않게 된 곳을 찾는다: 괄호 · 태그 짝, 두 번 선언한 이름, 없어졌는데 아직 쓰는 이름, 빠진 import, 화면에서만 쓰는 이름, {@link FrontHabits} 의 실수.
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
  private static final List<String> BROKEN = List.of(BRACKET, TAG, TWICE, LOST_IMPORT, GONE, NO_IMPORT, UNKNOWN, UNDECLARED, NOT_IN_DATA,
                                                     FrontHabits.VALUE, FrontHabits.AWAIT, FrontHabits.PROPS, FrontHabits.STATE, FrontHabits.KEY);

  public static boolean reads(String name) { return FILE.matcher(name).matches(); }

  /** 지우라고 한 일이어도 고쳐야 하는 것인가. */
  public static boolean broken(String line) { return BROKEN.stream().anyMatch(line::contains) || FrontLinks.broken(line); }

  private static final Pattern FILE = Pattern.compile(".*\\.(?:vue|[mc]?[jt]s|[jt]sx|jspf?|html?)");
  /** 'vue' 에서 가져와야 쓸 수 있는 것들. */
  private static final Set<String> VUE = Set.of("ref", "reactive", "computed", "watch", "watchEffect", "onMounted", "onBeforeMount", "onUnmounted", "onBeforeUnmount", "onUpdated", "onActivated", "onDeactivated",
                                                "nextTick", "toRefs", "toRef", "toRaw", "unref", "shallowRef", "shallowReactive", "readonly", "provide", "inject", "defineAsyncComponent", "useSlots", "useAttrs", "markRaw", "h");
  private static final Pattern TEMPLATE = Pattern.compile("(?s)<template\\b[^>]*>(.*)</template>");
  private static final Pattern FUNCTIONAL = Pattern.compile("<template\\s[^>]*\\bfunctional\\b");
  private static final Pattern MARKUP = Pattern.compile("(?s)<!--.*?-->|<(/?)([A-Za-z][\\w.:-]*)((?:[^>\"'/]++|\"[^\"]*+\"|'[^']*+'|/(?!>))*+)(/?)>");
  private static final Set<String> VOID = Set.of("area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta", "param", "source", "track", "wbr");
  /** 닫지 않아도 되는 태그. */
  private static final Set<String> LOOSE = Set.of("p", "li", "option", "tr", "td", "th", "thead", "tbody", "tfoot", "dt", "dd");
  private static final Pattern MUSTACHE = Pattern.compile("(?s)\\{\\{(.*?)}}");
  private static final Pattern STRING = Pattern.compile("'(?:\\\\.|[^'\\\\]++)*+'|`([^`]*)`");
  private static final Pattern HOLE = Pattern.compile("\\$\\{([^{}]*)}");
  private static final Pattern ROOT = Pattern.compile("(?<![\\w$.])([A-Za-z_$][\\w$]*)(?!\\s*:(?!:)|[\\w$])");
  private static final Pattern NAME = Pattern.compile("[A-Za-z_$][\\w$]*");
  private static final Set<String> KNOWN = Set.of("true", "false", "null", "undefined", "in", "of", "typeof", "instanceof", "new", "return", "if", "else", "const", "let", "var", "void", "delete", "this", "async", "await", "function", "NaN", "Infinity",
                                                  "Math", "Number", "String", "Date", "Array", "Object", "JSON", "Boolean", "RegExp", "Map", "Set", "Intl", "BigInt", "Error", "Symbol", "console", "parseInt", "parseFloat", "isNaN", "isFinite",
                                                  "encodeURIComponent", "decodeURIComponent", "encodeURI", "decodeURI", "as", "any", "string", "number", "boolean", "unknown", "arguments");

  /** name 은 파일 이름. 한 줄에 한 가지. */
  public static List<String> problems(String name, String before, String after) { return problems(name, before, after, Set.of()); }

  /** promises 는 다른 파일에서 확인한, 기다려야 하는 함수들. */
  static List<String> problems(String name, String before, String after, Set<String> promises) {
    if (!reads(name)) return List.of();
    FrontDoc was = FrontDoc.of(name, before);
    FrontDoc now = FrontDoc.of(name, after);
    List<String> out = new ArrayList<>();
    // JSX 는 태그가 틀리면 그 뒤의 코드도 믿을 수 없다.
    if (was.unpaired.isEmpty() && !now.unpaired.isEmpty()) return List.of(TAG + now.unpaired);
    if (alone(was) == null && alone(now) != null) {
      // 괄호가 틀리면 그 뒤의 것은 믿을 수 없다.
      out.add(BRACKET + alone(now));
      return out;
    }
    if (tag(was).isEmpty()) add(out, TAG, List.of(tag(now)));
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
    // JSP · HTML 은 붙인 스크립트의 함수를 그냥 쓴다. {@link FrontLinks} 가 프로젝트에서 찾아본다.
    boolean plain = plain(now);
    // 저절로 import 되는 프로젝트면 새 이름도 다른 파일의 것일 수 있다.
    if (!plain && VUE.stream().noneMatch(n -> bare(before.isBlank() ? now : was, n))) {
      Set<String> calls = undeclared(now);
      calls.removeAll(vue);
      calls.removeAll(gone);
      calls.removeIf(n -> word(before, n));
      add(out, UNDECLARED, calls);
    }
    // mixins · extends 로 받은 이름은 이 파일에 없는 것이 맞다.
    if (name.endsWith(".vue") && !now.scripts.isEmpty() && !FUNCTIONAL.matcher(after).find() && now.toks.stream().noneMatch(t -> t.name("mixins") || t.name("extends"))) {
      Set<String> fresh = unknown(now, after);
      fresh.removeAll(unknown(was, before));
      fresh.removeAll(gone);
      add(out, UNKNOWN, fresh);
      Set<String> mine = unset(now, after);
      mine.removeIf(n -> word(before, n));
      add(out, NOT_IN_DATA, mine);
    }
    Map<String, Set<String>> old = FrontHabits.of(was, promises);
    FrontHabits.of(now, promises).forEach((head, all) -> {
      all.removeAll(old.get(head));
      add(out, head, all);
    });
    return out;
  }

  /** 다른 파일의 함수를 import 없이 쓰는 파일인가: JSP · HTML 과, 거기 붙이는 .js. */
  static boolean plain(FrontDoc d) { return d.page ? !d.ext.equals("vue") : d.ext.equals("js") && d.imports.isEmpty() && !MODULE.matcher(d.text).find(); }

  private static final Pattern MODULE = Pattern.compile("\\bexports?\\b|\\brequire\\s*\\(|\\bimport\\b");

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

  private static final Set<String> CONDITION = Set.of("c:if", "c:when", "c:otherwise");
  /** 조건에 따라 태그를 달리 여는 스크립틀릿. */
  private static final Pattern BRANCH = Pattern.compile("<%(?![@=!-])[^%]*\\b(?:if|else)\\b[^%]*\\{");

  /** 여닫는 짝이 맞지 않는 첫 태그. 맞거나 알 수 없으면 빈 글. */
  private static String tag(FrontDoc d) {
    if (!d.page) return d.unpaired;
    Matcher t = TEMPLATE.matcher(d.text);
    boolean vue = d.ext.equals("vue");
    if (vue && !t.find()) return "";
    if (!vue && BRANCH.matcher(d.text).find()) return "";
    List<String> open = new ArrayList<>();
    List<Integer> marks = new ArrayList<>();
    Matcher m = MARKUP.matcher(vue ? t.group(1) : d.markup);
    while (m.find()) {
      // HTML 의 태그 이름은 대소문자를 가리지 않는다.
      String name = vue || m.group(2) == null ? m.group(2) : m.group(2).toLowerCase(Locale.ROOT);
      // <option <c:if …>selected</c:if>> 처럼 태그 안에도 쓴다. 조건 안에서 짝이 맞지 않으면 다른 조건에서 닫는 것이다.
      if (!vue && name != null && name.contains(":")) {
        if (!CONDITION.contains(name) || !m.group(4).isEmpty()) continue;
        if (m.group(1).isEmpty()) marks.add(open.size());
        else if (!marks.isEmpty() && marks.remove(marks.size() - 1) != open.size()) return "";
        continue;
      }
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
    Map<String, Integer> seen = new HashMap<>();
    Set<String> out = new LinkedHashSet<>();
    for (Def x : d.defs) {
      // 타입스크립트의 오버로드와 var 다시 쓰기는 틀린 것이 아니다.
      int at = "".equals(x.key) || x.key != null && x.key.startsWith("[") ? d.outer[x.nameTok] : x.nameTok;
      if (!declared(x) || at < 0 || d.outer[at] >= 0 || d.tok(x.nameTok - 1).name("var")) continue;
      // const Head = function Head() { … }
      if (d.tok(x.nameTok - 1).name("function") && (d.tok(x.nameTok - 2).is("=") || d.tok(x.nameTok - 2).name("async") && d.tok(x.nameTok - 3).is("="))) continue;
      Integer first = seen.putIfAbsent(x.name, x.nameTok);
      if (first != null && first != x.nameTok || d.imports.containsKey(x.name) && !typed(d, x.name)) out.add(x.name);
    }
    return out;
  }

  /** 타입만 가져온 import 면 같은 이름의 값을 만들어도 된다. */
  private static boolean typed(FrontDoc d, String name) { return Pattern.compile("\\bimport\\s+type\\b[^;'\"]*\\b" + Pattern.quote(name) + "\\b|\\btype\\s+" + Pattern.quote(name) + "\\s*[,}]").matcher(d.text).find(); }

  /** 스크립트나 화면에서 그 이름을 쓰는가. */
  private static boolean used(FrontDoc d, String name) {
    // 함수의 파라미터나 지역 변수 · 타입 · 메서드로 다시 만든 이름이면 그것을 쓰는 것이다.
    for (Def x : d.defs) if (takes(x, name) || x.name.equals(name) && x.kind != Kind.PROPERTY && (x.kind != Kind.ASSIGNED || d.tok(x.nameTok - 1).is("."))) return false;
    if (params(d).contains(name) || Pattern.compile("\\b(?:enum|type|interface|class|function|const|let|var|namespace)\\s+(?:(?:[^=;(){}\\n]*,\\s*|[\\[{][^=;]*?)(?<![\\w$]))?" + Pattern.quote(name) + "(?![\\w$])").matcher(d.text).find()) return false;
    for (int k = 0; k < d.toks.size(); k++) if (d.tok(k).name(name) && !d.attributes.contains(d.tok(k).from()) && !d.tok(k - 1).is(".") && !d.tok(k - 1).is("?.") && !key(d, k)) return true;
    if (!d.ext.equals("vue")) return d.tags.stream().anyMatch(t -> t.name().equals(name) || t.name().startsWith(name + ".") || d.page && t.attrs().stream().anyMatch(a -> handler(a) && word(a.value(), name)));
    String kebab = kebab(name);
    for (Tag t : d.tags) if (t.name().equals(name) || t.name().equals(kebab)) return true;
    return roots(d.text).contains(name);
  }

  /** onclick="…" · href="javascript:…" 처럼 코드가 든 어트리뷰트인가. */
  static boolean handler(Attr a) { return a.name().matches("(?i)(?:th:)?on[a-z]+") || a.value().strip().toLowerCase(Locale.ROOT).startsWith("javascript:"); }

  private static boolean takes(Def x, String name) { return x.params.stream().anyMatch(p -> p.name().equals(name) || p.keys().containsKey(name)); }

  /** import 도 선언도 없이 부르는가. */
  private static boolean bare(FrontDoc d, String name) {
    if (d.imports.containsKey(name)) return false;
    for (Def x : d.defs) if (x.name.equals(name) || takes(x, name)) return false;
    for (int k = 0; k < d.toks.size(); k++) if (d.tok(k).name(name) && (d.tok(k + 1).is("(") || d.tok(k + 1).is("<")) && !d.tok(k - 1).is(".") && !d.tok(k - 1).is("?.") && !d.tok(k - 1).name("function")) return true;
    return false;
  }

  static final Set<String> GLOBAL = Set.of("define", "escape", "unescape", "jQuery", "postMessage", "dispatchEvent", "scrollBy", "moveTo", "moveBy", "resizeTo", "focus", "blur", "stop", "requestIdleCallback", "cancelIdleCallback", "reportError", "createImageBitmap", "importScripts", "setTimeout", "clearTimeout", "setInterval", "clearInterval", "requestAnimationFrame", "cancelAnimationFrame", "queueMicrotask", "structuredClone", "alert", "confirm", "prompt", "fetch", "atob", "btoa",
                                                   "getComputedStyle", "matchMedia", "open", "close", "print", "scrollTo", "addEventListener", "removeEventListener", "getSelection", "require", "super", "import", "eval", "Function", "Proxy", "Promise",
                                                   "describe", "it", "test", "expect", "beforeEach", "afterEach", "beforeAll", "afterAll",
                                                   "defineProps", "defineEmits", "defineExpose", "defineModel", "defineOptions", "defineSlots", "withDefaults", "with", "constructor", "keyof", "infer", "satisfies", "asserts", "is", "yield", "throw", "case", "else", "extends");
  private static final Set<String> LITERAL_NAMES = Set.of("window", "document", "location", "navigator", "history", "localStorage", "sessionStorage", "event");
  private static final Pattern CONSTANT = Pattern.compile("[A-Z][A-Z0-9]*(?:_[A-Z0-9]+)+");

  /** 이름 없는 함수의 파라미터와 for (const [a, b] of …) 의 이름들. */
  private static Set<String> params(FrontDoc d) {
    Set<String> out = new LinkedHashSet<>();
    for (int k = 0; k < d.toks.size(); k++) {
      int end = d.tok(k).is("(") ? d.pair[k] : -1;
      if (d.tok(k).name() && d.tok(k + 1).is("=>")) out.add(d.tok(k).text());
      if (end < k) continue;
      if (d.tok(k - 1).name("for") || d.tok(k - 1).name("await") && d.tok(k - 2).name("for")) for (int n = k + 1; n < end && !d.tok(n).name("of") && !d.tok(n).name("in") && !d.tok(n).is("=") && !d.tok(n).is(";"); n++) {
        if (d.tok(n).name()) out.add(d.tok(n).text());
      }
      else if (!List.of("if", "while", "switch").contains(d.tok(k - 1).text()) && (d.tok(end + 1).is("=>") || d.tok(end + 1).is("{") || d.tok(end + 1).is(":"))) for (int n = k + 1; n < end; n++) if (d.tok(n).name() && !d.tok(n + 1).is("(")) out.add(d.tok(n).text());
    }
    return out;
  }

  /** 부르는데 선언도 import 도 없는 함수와, 선언 없이 쓰는 대문자 상수. */
  static Set<String> undeclared(FrontDoc d) {
    Set<String> out = new LinkedHashSet<>();
    Set<String> params = params(d);
    for (int i = 0; i < d.toks.size(); i++) {
      int k = i;
      Tok t = d.tok(k);
      if (!t.name() || params.contains(t.text()) || d.tok(k - 1).is(".") || d.tok(k - 1).is("?.") || d.tok(k - 1).is("#") || KNOWN.contains(t.text()) || GLOBAL.contains(t.text()) || FrontDoc.KEYWORDS.contains(t.text()) || t.text().startsWith("$")) continue;
      boolean call = d.tok(k + 1).is("(") && d.pair[k + 1] > 0 && !d.tok(d.pair[k + 1] + 1).is("{") && !d.tok(d.pair[k + 1] + 1).is(":") && !d.tok(k - 1).name("function") && !d.tok(k - 1).name("new");
      // <Grid · onClick={save}
      boolean tag = !d.page && d.tok(k - 1).is("<") && Character.isUpperCase(t.text().charAt(0)) && d.tags.stream().anyMatch(x -> x.from() == d.tok(k - 1).from());
      boolean given = d.tok(k - 1).is("{") && d.tok(k - 2).is("=") && d.tok(k + 1).is("}") && !LITERAL_NAMES.contains(t.text());
      if (!call && !tag && !given && (!CONSTANT.matcher(t.text()).matches() || key(d, k) || listed(d, k) || d.outer[k] > 1 && d.tok(d.outer[k] - 2).name("enum"))) continue;
      if (d.imports.containsKey(t.text()) || d.defs.stream().anyMatch(x -> x.name.equals(t.text()) || takes(x, t.text()))) continue;
      // enum · type · declare 로 만든 이름이다.
      if (Pattern.compile("\\b(?:enum|type|interface|class|function|const|let|var|namespace)\\s+" + Pattern.quote(t.text()) + "(?![\\w$])").matcher(d.text).find()) continue;
      out.add(t.text());
    }
    return out;
  }

  /** { name: 값 } 이나 타입의 { name?: 타입 } 에서 이름 자리인가. */
  private static boolean key(FrontDoc d, int k) { return d.tok(k + 1).is(":") || d.tok(k + 1).is("?") && d.tok(k + 2).is(":"); }

  /** import { A as b } · export { A as b } from 에 든 이름인가. */
  private static boolean listed(FrontDoc d, int k) {
    int open = d.outer[k];
    return open > 0 && d.tok(open).is("{") && (d.tok(open - 1).name("import") || d.tok(open - 1).name("export") && d.tok(d.pair[open] + 1).name("from") || d.tok(open - 1).is(",") && d.tok(open - 3).name("import")) || d.tok(k - 1).name("as");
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
      while (m.find()) if ((m.group(2) != null && !Pattern.compile("this\\." + Pattern.quote(m.group(1)) + "\\s*=[^=]").matcher(script).find() || page.contains(m.group(1))) && !Pattern.compile("(?<![\\w$]|this\\.)" + Pattern.quote(m.group(1)) + "(?![\\w$])").matcher(script).find()) out.add(m.group(1));
    }
    return out;
  }

  static boolean word(String text, String name) { return Pattern.compile("(?<![\\w$])" + Pattern.quote(name) + "(?![\\w$])").matcher(text).find(); }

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
        boolean slot = a.name().startsWith("#") || a.name().startsWith("v-slot") || a.name().equals("slot-scope") || a.name().equals("scope");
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
    while (m.find()) out.append("+(").append(STRING.matcher(m.group(1)).replaceAll("''")).append(')');
    return out.toString();
  }

  private static final Pattern BINDING = Pattern.compile("(?<=\\s)([:@#][\\w.:\\[\\]$-]*|v-[\\w.:\\[\\]$-]+)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')");

  /** OrderGrid → order-grid */
  private static String kebab(String name) { return name.replaceAll("(?<=[a-z0-9])(?=[A-Z])", "-").toLowerCase(Locale.ROOT); }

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
      if (!declared(x) && !inner(d, x)) continue;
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

  /** 함수 · 선언이 어디에 든 것인가. */
  public enum Place { OBJECT, CLASS, CODE }

  /** text 의 at(줄 앞이어도 된다)에 있는 함수 · 선언이 객체의 메서드인지, 클래스의 메서드인지. */
  public static Place place(String name, String text, int at) {
    FrontDoc d = FrontDoc.of(name, text);
    int k = 0;
    while (k < d.toks.size() && d.tok(k).from() < at) k++;
    int open = k < d.toks.size() ? d.outer[k] : -1;
    if (open < 0 || !d.tok(open).is("{")) return Place.CODE;
    if (d.defs.stream().anyMatch(x -> x.kind == Kind.CLASS && d.pair[open] == x.to - 1)) return Place.CLASS;
    Tok p = d.tok(open - 1);
    return p.is("=") || p.is(":") || p.is("(") || p.is(",") || p.is("[") || p.name("return") || p.name("default") ? Place.OBJECT : Place.CODE;
  }

  /** 컴포넌트 함수 · setup() 바로 안에 만든 함수. useCallback(() => …) 처럼 감싼 것도. */
  private static boolean inner(FrontDoc d, Def x) {
    Def up = x.parent;
    if (up == null || up.parent != null && up.parent.kind != Kind.CLASS && !up.name.equals("setup") || !up.function || x.key != null || x.kind != Kind.VARIABLE && x.kind != Kind.FUNCTION) return false;
    for (int k = x.nameTok; !x.function && k < x.to; k++) if (d.tok(k).is("=>") || d.tok(k).name("function")) return true;
    return x.function;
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
