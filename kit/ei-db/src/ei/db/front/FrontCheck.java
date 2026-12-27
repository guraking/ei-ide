package ei.db.front;

import ei.db.ai.AiLinks;
import ei.db.front.FrontDoc.Attr;
import ei.db.front.FrontDoc.Def;
import ei.db.front.FrontDoc.Kind;
import ei.db.front.FrontDoc.Tag;
import ei.db.front.FrontDoc.Tok;
import ei.db.front.FrontDoc.Type;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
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
  static final String LOST_IMPORT = "쓰는데 빠진 import: ";
  public static final String GONE = "없앴는데 아직 쓰는 이름: ";
  static final String NO_IMPORT = "import 가 없는 이름: ";
  static final String UNKNOWN = "script 에 없는데 화면에서 쓰는 이름: ";
  static final String UNDECLARED = "선언하지 않고 쓰는 이름: ";
  static final String NOT_IN_DATA = "data · methods 에 없는데 this 로 쓰는 이름: ";
  private static final List<String> BROKEN = List.of(BRACKET, TAG, TWICE, LOST_IMPORT, GONE, NO_IMPORT, UNKNOWN, UNDECLARED, NOT_IN_DATA,
                                                     FrontHabits.VALUE, FrontHabits.AWAIT, FrontHabits.PROPS, FrontHabits.STATE, FrontHabits.KEY);

  public static boolean reads(String name) { return FILE.matcher(name).matches(); }

  /** 문법이 깨져 화면이 뜨지 않는 것인가. */
  public static boolean unreadable(String line) { return line.contains(BRACKET) || line.contains(TAG); }

  /** 지우라고 한 일이어도 고쳐야 하는 것인가. */
  public static boolean broken(String line) { return BROKEN.stream().anyMatch(line::contains) || FrontLinks.broken(line); }

  private static final Pattern FILE = Pattern.compile(".*\\.(?:vue|[mc]?[jt]s|[jt]sx|jspf?|html?)");
  /** 'vue' 에서 가져와야 쓸 수 있는 것들. */
  static final Set<String> VUE = Set.of("ref", "reactive", "computed", "watch", "watchEffect", "onMounted", "onBeforeMount", "onUnmounted", "onBeforeUnmount", "onUpdated", "onActivated", "onDeactivated",
                                                "nextTick", "toRefs", "toRef", "toRaw", "unref", "shallowRef", "shallowReactive", "readonly", "provide", "inject", "defineAsyncComponent", "useSlots", "useAttrs", "markRaw", "h");
  /** import 하지 않아도 되는 script setup 의 함수들. */
  private static final Set<String> MACROS = Set.of("defineProps", "defineEmits", "defineExpose", "defineModel", "defineOptions", "defineSlots", "withDefaults");
  /** @types/react 의 전역 React 가 주지 않는 값들. 대문자로 시작하는 나머지 React.X 는 타입이라 import 가 없어도 된다. */
  private static final Set<String> REACT_VALUES = Set.of("Component", "PureComponent", "Fragment", "Children", "Suspense", "StrictMode", "Profiler", "Activity", "ViewTransition");
  private static final Pattern TEMPLATE = Pattern.compile("(?s)<template\\b[^>]*>(.*)</template>");
  private static final Pattern FUNCTIONAL = Pattern.compile("<template\\s[^>]*\\bfunctional\\b");
  private static final Pattern MARKUP = Pattern.compile("(?s)<!--.*?-->|<(/?)([A-Za-z][\\w.:-]*)((?:[^>\"'/]++|\"[^\"]*+\"|'[^']*+'|/(?!>))*+)(/?)>");
  private static final Set<String> VOID = Set.of("area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta", "param", "source", "track", "wbr");
  /** 닫지 않아도 되는 태그. */
  private static final Set<String> LOOSE = Set.of("p", "li", "option", "tr", "td", "th", "thead", "tbody", "tfoot", "dt", "dd");
  /** 화면에서 태그가 아닌 것: 주석과 {{ }}. */
  private static final Pattern TEXT = Pattern.compile("(?s)<!--.*?-->|\\{\\{.*?}}");
  private static final Pattern MUSTACHE = Pattern.compile("(?s)\\{\\{(.*?)}}");
  private static final Pattern NAME = Pattern.compile("[A-Za-z_$][\\w$]*");
  private static final Set<String> KNOWN = Set.of("true", "false", "null", "undefined", "in", "of", "typeof", "instanceof", "new", "return", "if", "else", "const", "let", "var", "void", "delete", "this", "async", "await", "function", "NaN", "Infinity",
                                                  "Math", "Number", "String", "Date", "Array", "Object", "JSON", "Boolean", "RegExp", "Map", "Set", "Intl", "BigInt", "Error", "Symbol", "console", "parseInt", "parseFloat", "isNaN", "isFinite",
                                                  "encodeURIComponent", "decodeURIComponent", "encodeURI", "decodeURI", "require", "as", "any", "string", "number", "boolean", "unknown", "arguments");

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
    Set<String> shown = gone.isEmpty() ? Set.of() : shown(was, now);
    gone.removeIf(n -> now.imports.containsKey(n) || now.ext.equals("vue") && MACROS.contains(n) || !used(now, n, shown, was.imports.containsKey(n) || Character.isUpperCase(n.charAt(0))));
    Set<String> imports = new LinkedHashSet<>(gone);
    imports.retainAll(was.imports.keySet());
    add(out, LOST_IMPORT, imports);
    Set<String> declared = new LinkedHashSet<>(gone);
    declared.removeAll(imports);
    declared.addAll(dropped(was, now));
    add(out, GONE, declared);
    // JSP · HTML 은 붙인 스크립트의 함수를 그냥 쓴다. {@link FrontLinks} 가 프로젝트에서 찾아본다.
    boolean plain = plain(now);
    boolean blank = before.isBlank();
    FrontDoc base = blank ? now : was;
    boolean auto = !plain && VUE.stream().anyMatch(n -> bare(base, n));
    Set<String> vue = new LinkedHashSet<>();
    if ((blank || !auto) && byHand(base)) for (String n : VUE) if (bare(now, n) && !bare(was, n)) vue.add(n);
    Set<String> calls = plain || auto ? new LinkedHashSet<>() : undeclared(now);
    calls.removeAll(vue);
    calls.removeAll(gone);
    // 지금까지도 import 없이 ElMessage.success( 를 쓰던 파일이면 ElMessageBox 도 그렇게 쓴다.
    boolean given = undeclared(was).stream().anyMatch(n -> IMPORTED.matcher(n).matches());
    calls.removeIf(n -> word(before, n) || given && IMPORTED.matcher(n).matches());
    // 저절로 import 되는 프로젝트면 import 없이 쓰는 것이 맞고, 새 이름도 다른 파일의 것일 수 있다.
    if (blank || vue.isEmpty() && calls.isEmpty() || undeclared(was).stream().noneMatch(n -> COMPOSABLE.matcher(n).matches())) {
      add(out, NO_IMPORT, vue);
      add(out, UNDECLARED, calls);
    }
    // 다른 파일에서 받은 이름은 이 파일에 없는 것이 맞다.
    if (name.endsWith(".vue") && !now.scripts.isEmpty() && !FUNCTIONAL.matcher(after).find() && !opaque(now)) {
      Set<String> fresh = unknown(now);
      fresh.removeAll(unknown(was));
      fresh.removeAll(gone);
      fresh.removeAll(declared);
      add(out, UNKNOWN, fresh);
      Set<String> mine = unset(now, after);
      mine.removeIf(n -> word(before, n));
      add(out, NOT_IN_DATA, mine);
    }
    Map<String, Set<String>> old = FrontHabits.of(was, promises);
    FrontHabits.of(now, promises).forEach((head, all) -> {
      // 예전부터 받은 객체의 안쪽을 바꾸는 파일이면 그 파일의 방식이다.
      if (head.equals(FrontHabits.PROPS) && old.get(head).stream().anyMatch(FrontHabits::inside)) all.removeIf(FrontHabits::inside);
      all.removeAll(old.get(head));
      add(out, head, all);
    });
    return out;
  }

  /** use… · define… 처럼 import 를 저절로 넣어 주는 함수들. */
  private static final Pattern COMPOSABLE = Pattern.compile("(?:use|define)[A-Z].*");

  /** 'vue' 의 함수를 직접 import 하는가. PropType · Ref 같은 타입만 가져온 것은 아니다. */
  private static boolean byHand(FrontDoc d) { return d.imports.entrySet().stream().anyMatch(i -> i.getValue().spec().equals("vue") && Character.isLowerCase(i.getKey().charAt(0)) && !typed(d, i.getKey())); }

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
    // {{ i<n }} 의 「<」 는 태그가 아니다.
    Matcher m = MARKUP.matcher(vue ? TEXT.matcher(t.group(1)).replaceAll(" ") : d.markup);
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
      if (first != null && first != x.nameTok && !apart(d, d.tok(first).from(), d.tok(x.nameTok).from()) || d.imports.containsKey(x.name) && !typed(d, x.name)) out.add(x.name);
    }
    return out;
  }

  /** 조건을 여닫는 JSTL 태그와 괄호가 든 스크립틀릿. */
  private static final Pattern SERVER_BRANCH = Pattern.compile("<(/?)c:(?:if|when|otherwise)\\b|<%(?![@=!-])[^%]*[{}]");

  /** JSP 의 두 자리가 서로 다른 조건 안인가. 브라우저는 그중 하나만 받을 수 있다. */
  private static boolean apart(FrontDoc d, int from, int to) {
    if (!d.page || d.ext.equals("vue")) return false;
    int depth = 0;
    Matcher m = SERVER_BRANCH.matcher(d.text).region(from, to);
    while (m.find()) {
      if (m.group(1) == null || !m.group(1).isEmpty() && --depth < 0) return true;
      if (m.group(1).isEmpty()) depth++;
    }
    return depth > 0;
  }

  /** 타입만 가져온 import 면 같은 이름의 값을 만들어도 된다. */
  private static boolean typed(FrontDoc d, String name) { return Pattern.compile("\\bimport\\s+type\\b[^;'\"]*\\b" + Pattern.quote(name) + "\\b|\\btype\\s+" + Pattern.quote(name) + "\\s*[,}]").matcher(d.text).find(); }

  /** 스크립트나 화면에서 그 이름을 쓰는가. shown 은 {@link #shown} 의 이름들, tag 는 컴포넌트일 수 있는 이름인가(변수 form 은 &lt;form&gt; 이 아니다). */
  private static boolean used(FrontDoc d, String name, Set<String> shown, boolean tag) {
    // 함수의 파라미터나 지역 변수 · 타입 · 메서드로 다시 만든 이름이면 그것을 쓰는 것이다.
    for (Def x : d.defs) if (takes(x, name) || x.name.equals(name) && x.kind != Kind.PROPERTY && (x.kind != Kind.ASSIGNED || d.tok(x.nameTok - 1).is("."))) return false;
    if (params(d).contains(name) || Pattern.compile("\\b(?:enum|type|interface|class|function|const|let|var|namespace)\\s+(?:(?:[^=;(){}\\n]*,\\s*|[\\[{][^=;]*?)(?<![\\w$]))?" + Pattern.quote(name) + "(?![\\w$])").matcher(d.text).find()) return false;
    for (int k = 0; k < d.toks.size(); k++) if (d.tok(k).name(name) && !d.attributes.contains(d.tok(k).from()) && !d.tok(k - 1).is(".") && !d.tok(k - 1).is("?.") && !key(d, k) && !passed(d, k) && !syntax(d, k) && !typeOnly(d, k)) return true;
    if (!d.ext.equals("vue")) return d.tags.stream().anyMatch(t -> Character.isUpperCase(name.charAt(0)) && t.name().equals(name) || t.name().startsWith(name + ".") || d.page && t.attrs().stream().anyMatch(a -> handler(a) && word(a.value(), name)));
    String kebab = kebab(name);
    if (tag && !FrontLinks.HTML.contains(name) && !renamed(d, name)) for (Tag t : d.tags) if (t.name().equals(name) || t.name().equals(kebab)) return true;
    return shown.contains(name);
  }

  /** 화면의 태그가 name 이 아니라, 대소문자만 다르게 가져오거나 components 에 적은 것을 가리키는가. */
  private static boolean renamed(FrontDoc d, String name) {
    String flat = FrontFlow.flat(name);
    return d.imports.keySet().stream().anyMatch(n -> FrontFlow.flat(n).equals(flat))
           || d.defs.stream().anyMatch(x -> (x.kind != Kind.PROPERTY || x.parent != null && x.parent.name.equals("components")) && FrontFlow.flat(x.name).equals(flat));
  }

  private static final Pattern SETUP = Pattern.compile("<script\\s[^>]*\\bsetup\\b");

  /** Vue 화면의 식이 스크립트의 맨 위 선언에서 받아야 하는 이름들. props · v-for · data · 다른 파일에서 받을 수 있는 이름은 뺀다. */
  private static Set<String> shown(FrontDoc was, FrontDoc d) {
    if (!d.ext.equals("vue")) return Set.of();
    boolean setup = SETUP.matcher(d.text).find();
    Set<String> props = FrontParts.props(d);
    // 받는 것을 다 알 수 없어도 defineProps 를 고치지 않았으면, 없앤 변수를 props 로 받게 된 것은 아니다.
    if (setup ? props == null && !taken(d).equals(taken(was)) : opaque(d)) return Set.of();
    Set<String> out = setup && props != null ? roots(d) : unknown(d);
    if (props != null) out.removeAll(props);
    out.removeAll(made(d));
    return out;
  }

  /** defineProps 를 적은 글들. */
  private static List<String> taken(FrontDoc d) {
    List<String> out = new ArrayList<>();
    for (int k = 0; k < d.toks.size(); k++) if (d.tok(k).name("defineProps")) out.add(d.text.substring(d.tok(k).from(), d.tok(d.exprEnd(k, d.toks.size()) - 1).to()));
    return out;
  }

  /** mixin · 다른 파일의 props · ...useTable() 처럼, 이 파일에 적지 않은 이름을 화면이 받을 수 있는가. */
  private static boolean opaque(FrontDoc d) {
    if (FrontParts.props(d) == null || d.toks.stream().anyMatch(t -> t.name("mixins") || t.name("extends"))) return true;
    for (Def x : d.defs) {
      // export default create({ … }): 감싸는 함수가 더 넣어 줄 수 있다.
      if (x.kind == Kind.DEFAULT && d.tok(x.from).name() && d.tok(x.from + 1).is("(") && !d.tok(x.from).text().startsWith("define")) return true;
      if (x.parent == null || x.parent.kind != Kind.DEFAULT) continue;
      if (x.name.equals("setup") || x.name.equals("data")) for (int open : returned(d, x)) if (open < 0 || spreads(d, open)) return true;
      if ((x.name.equals("computed") || x.name.equals("methods")) && !x.function && (d.tok(x.from).is("{") ? spreads(d, x.from) : !maps(d, x.from))) return true;
    }
    return false;
  }

  /** 함수가 바로 돌려주는 객체들의 「{」. 객체를 적지 않고 돌려주는 곳은 -1. */
  private static List<Integer> returned(FrontDoc d, Def x) {
    if (!x.function) return List.of(d.tok(x.from).is("{") ? x.from : -1);
    if (!d.tok(x.body).is("{")) return List.of(d.tok(x.body).is("(") && d.tok(x.body + 1).is("{") ? x.body + 1 : -1);
    List<Integer> out = new ArrayList<>();
    for (int k = x.body + 1; k < x.to; k++) if (d.tok(k).name("return") && !d.tok(k - 1).is(".")) {
      int in = d.outer[k];
      // if (…) { return … }
      boolean branch = d.tok(in - 1).is(")") && d.pair[in - 1] > 0 && d.tok(d.pair[in - 1] - 1).name("if") && d.outer[in] == x.body;
      if (in == x.body || branch) out.add(d.tok(k + 1).is("{") && d.pair[k + 1] > 0 ? k + 1 : -1);
    }
    return out;
  }

  /** 객체에 이 파일에서 이름을 볼 수 없는 것을 펼치는가. mapState([…]) 와 여기 적은 객체 · reactive({…}) 는 보인다. */
  private static boolean spreads(FrontDoc d, int open) {
    for (int[] r : d.split(open + 1, d.pair[open], ",")) {
      if (!d.tok(r[0]).is("...")) continue;
      int k = d.tok(r[0] + 1).name("toRefs") && d.tok(r[0] + 2).is("(") ? r[0] + 3 : r[0] + 1;
      if (d.tok(k).is("{") || maps(d, k)) continue;
      String n = d.tok(k).name() && (d.tok(k + 1).is(")") || k + 1 == r[1]) ? d.tok(k).text() : "";
      if (d.defs.stream().noneMatch(x -> x.name.equals(n) && x.kind == Kind.VARIABLE && x.key == null && (d.tok(x.from).is("{") || d.tok(x.from).name("reactive") && d.tok(x.from + 2).is("{")))) return true;
    }
    return false;
  }

  /** mapState · mapGetters( 처럼 받을 이름을 적는 호출인가. */
  private static boolean maps(FrontDoc d, int k) { return d.tok(k).name() && d.tok(k).text().startsWith("map") && d.tok(k + 1).is("("); }

  /** data() 가 돌려주는 필드들. 다 적지 않았으면 「...」 도 든다. */
  static Set<String> data(FrontDoc d) {
    Set<String> out = new LinkedHashSet<>();
    for (Def x : d.defs) {
      if (!x.name.equals("data") || x.parent == null || x.parent.kind != Kind.DEFAULT) continue;
      List<Integer> all = returned(d, x);
      if (all.size() != 1) out.add(SPREAD);
      for (int open : all) for (int[] r : open < 0 ? List.of(new int[]{-1, 0}) : d.split(open + 1, d.pair[open], ",")) out.add(d.tok(r[0]).name() || d.tok(r[0]).type() == Type.STRING ? d.tok(r[0]).text() : SPREAD);
    }
    return out;
  }

  private static final String SPREAD = "...";

  /** data() 에서 없앴는데 this 나 화면에서 아직 쓰는 필드들. 다른 곳에서 받게 바꾼 것은 뺀다. */
  private static Set<String> dropped(FrontDoc was, FrontDoc now) {
    Set<String> out = now.ext.equals("vue") ? data(was) : new LinkedHashSet<>();
    Set<String> has = out.isEmpty() ? Set.of() : data(now);
    out.removeAll(has);
    out.remove(SPREAD);
    if (out.isEmpty() || has.contains(SPREAD) || opaque(now)) return Set.of();
    out.removeAll(FrontParts.props(now));
    out.removeAll(early(now));
    for (Tok t : now.toks) if (t.type() == Type.STRING) out.remove(t.text());
    for (Def x : now.defs) {
      if (x.parent != null && x.parent.kind == Kind.DEFAULT && (x.name.equals("setup") || x.name.equals("asyncData"))) return Set.of();
      // computed · methods · inject 처럼 옵션 객체에 만든 이름. watch 는 만드는 것이 아니다.
      boolean option = x.parent != null && !x.parent.function && x.parent.parent != null && x.parent.parent.kind == Kind.DEFAULT && !x.parent.name.equals("watch");
      if (option || (x.kind == Kind.VARIABLE || x.kind == Kind.FUNCTION) && x.parent == null) out.remove(x.name);
    }
    Set<String> used = roots(now);
    used.removeAll(made(now));
    for (int k = 2; k < now.toks.size(); k++) if (now.tok(k).name() && now.tok(k - 1).is(".") && now.tok(k - 2).name("this")) used.add(now.tok(k).text());
    out.retainAll(used);
    return out;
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
      else if (!List.of("if", "while", "switch").contains(d.tok(k - 1).text()) && (d.tok(end + 1).is("=>") || d.tok(end + 1).is("{") || d.tok(end + 1).is(":") && !d.tok(k - 1).is("?"))) for (int n = k + 1; n < end; n++) if (d.tok(n).name() && !d.tok(n + 1).is("(")) out.add(d.tok(n).text());
    }
    return out;
  }

  /** 선언하는 말 바로 뒤의 이름. const enum A 는 A 도 본다. */
  private static final Pattern MADE = Pattern.compile("\\b(?:enum|type|interface|class|function|const|let|var|namespace)\\s++(?=([\\p{L}\\p{N}_$]++))");

  /** 이름.함수( 로 부르는, import 해야 쓸 수 있는 것들. */
  private static final Pattern IMPORTED = Pattern.compile("El[A-Z]\\w+|axios|moment|dayjs|Swal|Cookies|_|qs");

  /** 부르는데 선언도 import 도 없는 함수와, 선언 없이 쓰는 대문자 상수. */
  static Set<String> undeclared(FrontDoc d) {
    Set<String> out = new LinkedHashSet<>();
    Set<String> params = params(d);
    // 여러 번 불러도 이름마다 한 번만 본다.
    Set<String> seen = new HashSet<>();
    // enum · type · declare 로 만든 이름들.
    Set<String> made = new HashSet<>();
    Matcher m = MADE.matcher(d.text);
    while (m.find()) made.add(m.group(1));
    for (int i = 0; i < d.toks.size(); i++) {
      int k = i;
      Tok t = d.tok(k);
      if (!t.name() || params.contains(t.text()) || d.tok(k - 1).is(".") || d.tok(k - 1).is("?.") || d.tok(k - 1).is("#") || KNOWN.contains(t.text()) || GLOBAL.contains(t.text()) || FrontDoc.KEYWORDS.contains(t.text()) || t.text().startsWith("$")) continue;
      boolean call = d.tok(k + 1).is("(") && d.pair[k + 1] > 0 && !d.tok(d.pair[k + 1] + 1).is("{") && !d.tok(d.pair[k + 1] + 1).is(":") && !d.tok(k - 1).name("function") && !d.tok(k - 1).name("new");
      call |= d.tok(k + 1).is(".") && d.tok(k + 2).name() && d.tok(k + 3).is("(") && IMPORTED.matcher(t.text()).matches();
      // <Grid · onClick={save}
      boolean tag = !d.page && d.tok(k - 1).is("<") && Character.isUpperCase(t.text().charAt(0)) && d.deep.stream().anyMatch(x -> x.from() == d.tok(k - 1).from());
      boolean given = d.tok(k - 1).is("{") && d.tok(k - 2).is("=") && d.tok(k + 1).is("}") && !LITERAL_NAMES.contains(t.text());
      if (!call && !tag && !given && (!CONSTANT.matcher(t.text()).matches() || key(d, k) || listed(d, k) || d.outer[k] > 1 && d.tok(d.outer[k] - 2).name("enum"))) continue;
      if (!seen.add(t.text()) || made.contains(t.text()) || d.imports.containsKey(t.text()) || d.defs.stream().anyMatch(x -> x.name.equals(t.text()) || takes(x, t.text()))) continue;
      out.add(t.text());
    }
    return out;
  }

  /** import type · type X = 의 type 이나 JSX 의 &lt;label&gt; · &lt;/label&gt; 처럼 변수가 아닌 자리인가. */
  private static boolean syntax(FrontDoc d, int k) {
    Tok t = d.tok(k);
    if (t.name("type")) return d.tok(k - 1).name("import") || d.tok(k - 1).name("export") || d.tok(k + 1).name() && (d.tok(k + 2).is("=") || d.tok(k + 2).is("<"));
    int open = d.tok(k - 1).is("/") ? k - 2 : k - 1;
    return !d.tags.isEmpty() && Character.isLowerCase(t.text().charAt(0)) && d.tok(open).is("<") && d.tok(k - 1).to() == t.from() && !d.tok(k + 1).is(".");
  }

  /** 타입스크립트에서 React.FC · React.ReactNode 처럼 전역 React 의 타입을 쓰는 자리인가. */
  private static boolean typeOnly(FrontDoc d, int k) {
    String member = d.tok(k + 2).text();
    return d.tok(k).name("React") && d.ext.matches("tsx?") && d.tok(k + 1).is(".") && d.tok(k + 2).name() && Character.isUpperCase(member.charAt(0)) && !REACT_VALUES.contains(member);
  }

  /** { name: 값 } 이나 타입의 { name?: 타입 } 에서 이름 자리인가. */
  private static boolean key(FrontDoc d, int k) { return d.tok(k + 1).is(":") || d.tok(k + 1).is("?") && d.tok(k + 2).is(":"); }

  /** import { A as b } · export { A as b } from 에 든 이름인가. */
  private static boolean listed(FrontDoc d, int k) { return passed(d, k) || d.tok(k - 1).name("as"); }

  /** import { A } · export { A } from · export * as A from 의 이름처럼, 이 파일의 것을 쓰는 것이 아닌 자리인가. */
  private static boolean passed(FrontDoc d, int k) {
    int open = d.outer[k];
    int at = d.tok(open - 1).name("type") ? open - 2 : open - 1;
    return open > 0 && d.tok(open).is("{") && (d.tok(at).name("import") || d.tok(at).name("export") && d.tok(d.pair[open] + 1).name("from") || d.tok(open - 1).is(",") && d.tok(open - 3).name("import")) || d.tok(k - 1).name("as") && d.tok(k - 2).is("*");
  }

  private static final Pattern BARE = Pattern.compile("(?<![\\w$])(this\\.)?([A-Za-z_$][\\w$]*+)");
  /** 화면을 처음 그리기 전에 도는 것들. 여기서 넣은 this.값 은 화면에서 쓸 수 있다. */
  private static final Set<String> EARLY = Set.of("beforeCreate", "created", "beforeMount", "data");

  /** this 로 부르거나 화면에서도 쓰는데, 스크립트에 this 없이는 나오지 않는 이름들. */
  private static Set<String> unset(FrontDoc d, String text) {
    Set<String> out = new LinkedHashSet<>();
    if (!word(text, "default")) return out;
    Set<String> page = roots(d);
    Set<String> known = new HashSet<>();
    for (int[] s : d.scripts) {
      Matcher m = BARE.matcher(text).region(s[0], s[1]);
      while (m.find()) if (m.group(1) == null) known.add(m.group(2));
    }
    Set<String> given = new HashSet<>();
    for (int k = 2; k < d.toks.size(); k++) {
      if (!d.tok(k).name() || !d.tok(k - 1).is(".") || !d.tok(k - 2).name("this") || d.tok(k).text().startsWith("$")) continue;
      String n = d.tok(k).text();
      if (d.tok(k + 1).is("(") || page.contains(n)) out.add(n);
      if (d.tok(k + 1).is("=")) given.add(n);
    }
    // 부르기만 하는 것은 어디서든 넣었으면 되고, 화면에서 쓰는 것은 그리기 전에 넣어야 한다.
    Set<String> early = early(d);
    out.removeIf(n -> known.contains(n) || early.contains(n) || given.contains(n) && !page.contains(n));
    return out;
  }

  /** 화면을 처음 그리기 전에 this 에 넣는 이름들. */
  private static Set<String> early(FrontDoc d) {
    Set<String> out = new HashSet<>();
    for (Def x : d.defs) if (x.function && EARLY.contains(x.name)) for (int k = x.body; k < x.to; k++) if (d.tok(k).name("this") && d.tok(k + 1).is(".") && d.tok(k + 3).is("=")) out.add(d.tok(k + 2).text());
    return out;
  }

  static boolean word(String text, String name) { return Pattern.compile("(?<![\\w$])" + Pattern.quote(name) + "(?![\\w$])").matcher(text).find(); }

  /** 스크립트가 만든 것일 수 있는 이름. res.total 의 total 은 아니고, this.total · vm.total · ...total 은 맞다. */
  private static final Pattern ROOTED = Pattern.compile("(?:(?<![\\p{L}\\p{N}_$.])|(?<=\\.\\.\\.)|(?<=\\b(?:this|_this|self|_self|that|vm)\\.))[\\p{L}_$][\\p{L}\\p{N}_$]*+");

  /** 화면의 식에서 쓰는데 스크립트에 글자로 없거나 다른 것의 필드로만 나오고, 화면에서 만들지도 않은 이름들. */
  private static Set<String> unknown(FrontDoc d) {
    Set<String> script = new LinkedHashSet<>();
    for (int[] s : d.scripts) {
      Matcher m = ROOTED.matcher(d.text.substring(s[0], s[1]));
      while (m.find()) script.add(m.group());
    }
    // mapFields(['form.total']) 은 total 을 만든다.
    for (Tok t : d.toks) if (t.type() == Type.STRING) script.addAll(List.of(t.text().split("[^\\w$]+")));
    Set<String> out = roots(d);
    out.removeIf(n -> n.startsWith("$") || KNOWN.contains(n) || script.contains(n));
    out.removeAll(made(d));
    return out;
  }

  /** v-for 와 슬롯이 화면에서 만드는 이름들. */
  static Set<String> made(FrontDoc d) {
    Set<String> out = new HashSet<>();
    for (Tag t : d.tags) {
      for (Attr a : t.attrs()) {
        boolean slot = a.name().startsWith("#") || a.name().startsWith("v-slot") || a.name().equals("slot-scope") || a.name().equals("scope");
        Matcher m = NAME.matcher(slot ? a.value() : a.name().equals("v-for") ? a.value().replaceFirst(EACH, "") : "");
        while (m.find()) out.add(m.group());
      }
    }
    return out;
  }

  /** v-for="(row, i) in rows" 의 in 뒤. */
  private static final String EACH = "(?s)\\s(?:in|of)\\s.*";

  /** 화면의 식({{ }} · :속성 · v- · @이벤트)에 나온, 점 앞의 이름들. */
  private static Set<String> roots(FrontDoc d) {
    Set<String> out = new LinkedHashSet<>();
    StringBuilder page = new StringBuilder(d.text);
    // v-pre 의 안쪽은 식이 아니다.
    for (Tag g : d.tags) if (g.attr("v-pre") != null) page.replace(g.from(), g.end(), " ".repeat(g.end() - g.from()));
    Matcher t = TEMPLATE.matcher(page);
    if (!t.find()) return out;
    Matcher m = MARKUP.matcher(TEXT.matcher(t.group(1)).replaceAll(" "));
    while (m.find()) {
      if (m.group(2) == null) continue;
      Matcher a = BINDING.matcher(m.group(3));
      while (a.find()) {
        String code = a.group(2) != null ? a.group(2) : a.group(3);
        if (a.group(1).equals("v-for")) code = code.replaceFirst("(?s)^.*?\\s(?:in|of)\\s", "");
        if (!a.group(1).startsWith("#") && !a.group(1).startsWith("v-slot")) names(code, out);
      }
    }
    m = MUSTACHE.matcher(t.group(1).replaceAll("(?s)<!--.*?-->", " "));
    while (m.find()) names(m.group(1), out);
    out.removeAll(KNOWN);
    out.removeAll(FrontDoc.KEYWORDS);
    return out;
  }

  /** 식 하나에서 점 앞의 이름들을 out 에 더한다. 그 식의 파라미터 · 지역 변수 · 타입 · 객체의 키 · 필터는 뺀다. */
  private static void names(String code, Set<String> out) {
    FrontDoc d = FrontDoc.of("a.ts", code);
    Set<String> some = new LinkedHashSet<>();
    Set<String> mine = new HashSet<>();
    for (Def x : d.defs) if (x.kind == Kind.VARIABLE) mine.add(x.name);
    for (int k = 0; k < d.toks.size(); k++) {
      Tok t = d.tok(k);
      // `${ … }` 안의 식
      if (t.parts() != null) for (Object p : t.parts()) if (p instanceof List<?> l && !l.isEmpty() && l.get(0) instanceof Tok from && l.get(l.size() - 1) instanceof Tok to) names(code.substring(from.from(), to.to()), some);
      int end = d.arrow(k, d.toks.size());
      if (end < 0 && t.is("(") && d.pair[k] > 0 && d.tok(d.pair[k] + 1).is("{") && !List.of("if", "for", "while", "switch").contains(d.tok(k - 1).text())) end = d.pair[k];
      for (int n = k; n < end; n++) if (d.tok(n).name()) mine.add(d.tok(n).text());
      if (t.name("as")) k = type(d, k + 1) - 1;
      else if (t.name() && !d.tok(k - 1).is(".") && !d.tok(k - 1).is("?.") && !d.tok(k - 1).is("|") && !(d.tok(k + 1).is(":") && (d.tok(k - 1).is("{") || d.tok(k - 1).is(",")))) some.add(t.text());
    }
    some.removeAll(mine);
    out.addAll(some);
  }

  /** as 뒤의 타입이 끝나는 자리. */
  private static int type(FrontDoc d, int at) {
    int depth = 0;
    for (int k = at; k < d.toks.size(); k++) {
      Tok t = d.tok(k);
      if (t.is("<")) depth++;
      else if (t.is(">") && depth > 0) depth--;
      else if ((t.is("[") || t.is("{")) && d.pair[k] > 0) k = d.pair[k];
      else if (t.type() == Type.PUNCT && !t.is(".") && !t.is("|") && !t.is("&") && depth == 0) return k;
    }
    return d.toks.size();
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

  /**
   * 이름이 있는 함수 · 선언 하나의 [from, to). 앞에 붙은 주석부터다.
   *
   * @param block 이것을 담은 「{」 의 자리. 맨 위면 -1
   * @param key   그 「{」 의 이름: methods · 클래스 이름, 컴포넌트 옵션이면 OPTIONS. 모르면 빈 글
   * @param head  값의 첫 낱말. 함수면 FUNCTION, 구조 분해로 받았으면 앞에 「{」, 값이 없으면 빈 글
   * @param sure  이 자리의 것을 바꿔도 되는가. 다른 함수의 지역 변수면 false
   */
  public record Unit(String name, int from, int to, Place place, int block, String key, String head, boolean sure) {}

  /** export default { … } 처럼 컴포넌트 옵션을 바로 담은 블록의 이름. */
  public static final String OPTIONS = "default";
  private static final Set<String> ROOTS = Set.of(OPTIONS, "Vue", "createApp");
  /** export default defineComponent({ 처럼 「{」 와 ROOTS 사이에 올 수 있는 토큰 수. */
  private static final int ROOT_TOKENS = 6;
  public static final String FUNCTION = "()";
  private static final Pattern COMPONENT = Pattern.compile("[A-Z].*|use[A-Z].*");

  /** 맨 위의 함수 · 변수 · 클래스와, 객체 안의 메서드. 안에 든 것도 따로 나온다. */
  public static List<Unit> units(String name, String text) {
    FrontDoc d = FrontDoc.of(name, text);
    Map<Integer, String> classes = classes(d);
    List<Unit> out = new ArrayList<>();
    for (Def x : d.defs) {
      if (!declared(x) && !inner(d, x)) continue;
      int[] at = range(d, x);
      out.add(unit(d, classes, x.name, at[0], at[1], head(d, x), true));
    }
    // :deep(.x) { 는 함수가 아니다.
    String code = d.unstyled();
    List<String> names = AiLinks.methods(code);
    List<int[]> all = AiLinks.units(code, true);
    for (int k = 0; k < all.size(); k++) {
      String n = names.get(k);
      int[] at = all.get(k);
      int line = text.lastIndexOf('\n', at[0] - 1) + 1;
      if (text.substring(line, at[0]).isBlank()) at[0] = line;
      // text() { let text = … } 의 안쪽 변수나 읽다 만 것이 아니라 그 함수 전체다.
      out.removeIf(u -> u.name.equals(n) && at[0] <= u.from && u.to < at[1]);
      if (out.stream().noneMatch(u -> u.name.equals(n) && u.from < at[1] && at[0] < u.to)) out.add(unit(d, classes, n, at[0], at[1], FUNCTION, true));
    }
    out.sort(Comparator.comparingInt(Unit::from).thenComparingInt(u -> -u.to));
    return out;
  }

  /** units 에 없는 선언들: 함수 안의 변수 · 함수, 값 없이 만든 변수. 컴포넌트 · setup 바로 안의 변수와 맨 위의 것만 sure 다. */
  public static List<Unit> locals(String name, String text) {
    FrontDoc d = FrontDoc.of(name, text);
    Map<Integer, String> classes = classes(d);
    List<Unit> out = new ArrayList<>();
    Set<Integer> known = new LinkedHashSet<>();
    for (Def x : d.defs) {
      if (x.kind != Kind.VARIABLE && x.kind != Kind.FUNCTION && x.kind != Kind.CLASS) continue;
      known.add(x.nameTok);
      if (declared(x) || inner(d, x) || shadows(x)) continue;
      int[] at = range(d, x);
      Unit u = unit(d, classes, x.name, at[0], at[1], head(d, x), false);
      out.add(direct(d, x, u.block) ? new Unit(u.name, u.from, u.to, u.place, u.block, u.key, u.head, true) : u);
    }
    for (int k = 0; k < d.toks.size(); k++) {
      if (!d.tok(k).name("let") && !d.tok(k).name("var") || d.tok(k - 1).is("(") || d.tok(k - 1).is(".") || known.contains(k + 1)) continue;
      boolean one = !d.tok(k + 2).is(",");
      for (int n = k + 1; d.tok(n).name(); n += 2) {
        int end = d.exprEnd(n, d.toks.size());
        int to = d.tok(d.tok(end).is(";") ? end : end - 1).to();
        if (!known.contains(n)) out.add(unit(d, classes, d.tok(n).text(), d.text.lastIndexOf('\n', Math.max(0, d.tok(k).from() - 1)) + 1, to, "", one && d.outer[k] < 0));
        if (!d.tok(n + 1).is(",")) break;
      }
    }
    return out;
  }

  /** 함수 · 선언이 어디에 든 것인가. */
  public enum Place { OBJECT, CLASS, CODE }

  /** 클래스의 닫는 괄호 자리마다 그 이름. */
  private static Map<Integer, String> classes(FrontDoc d) {
    Map<Integer, String> out = new HashMap<>();
    for (Def x : d.defs) if (x.kind == Kind.CLASS) out.put(x.to - 1, x.name);
    return out;
  }

  /** 줄 앞 from 에서 시작하는 것. 앞의 주석까지 넣는다. */
  private static Unit unit(FrontDoc d, Map<Integer, String> classes, String name, int from, int to, String head, boolean sure) {
    int k = 0;
    for (int hi = d.toks.size(); k < hi; ) {
      int mid = (k + hi) >>> 1;
      if (d.tok(mid).from() < from) k = mid + 1;
      else hi = mid;
    }
    int open = k < d.toks.size() ? d.outer[k] : -1;
    Place place = Place.CODE;
    String key = "";
    if (open >= 0 && d.tok(open).is("{")) {
      Tok p = d.tok(open - 1);
      if (p.is("=") || p.is(":") || p.is("(") || p.is(",") || p.is("[") || p.name("return") || p.name("default")) place = Place.OBJECT;
      if (p.is("=") || p.is(":")) key = d.tok(open - 2).text();
      else for (int n = open - 1; place == Place.OBJECT && n > open - ROOT_TOKENS && key.isEmpty() && !d.tok(n).is(";") && !d.tok(n).is("}"); n--) if (ROOTS.contains(d.tok(n).text())) key = OPTIONS;
      if (classes.containsKey(d.pair[open])) {
        place = Place.CLASS;
        key = classes.get(d.pair[open]);
      }
    }
    return new Unit(name, noted(d.text, from), to, place, open < 0 ? -1 : d.tok(open).from(), key, head, sure);
  }

  private static String head(FrontDoc d, Def x) {
    Tok t = d.tok(x.from);
    return x.function || x.kind == Kind.FUNCTION ? FUNCTION : x.kind == Kind.CLASS ? "class" : (x.key == null ? "" : "{") + (t.name() || t.type() == FrontDoc.Type.PUNCT ? t.text() : t.type().name());
  }

  /** 컴포넌트 함수 · setup() 바로 안에 만든 함수. useCallback(() => …) 처럼 감싼 것도. */
  private static boolean inner(FrontDoc d, Def x) {
    Def up = x.parent;
    if (up == null || d.outer[x.nameTok] != up.body || up.parent != null && up.parent.kind != Kind.CLASS && !up.name.equals("setup") || !up.function || x.key != null || x.kind != Kind.VARIABLE && x.kind != Kind.FUNCTION) return false;
    for (int k = x.nameTok; !x.function && k < x.to; k++) if (d.tok(k).is("=>") || d.tok(k).name("function")) return true;
    return x.function;
  }

  /** 컴포넌트 · setup · use… 함수 바로 안의 변수인가. block 은 x 를 담은 「{」 의 자리. */
  private static boolean direct(FrontDoc d, Def x, int block) {
    Def up = x.parent;
    if (up == null || !up.function || x.kind != Kind.VARIABLE || d.tok(up.body).from() != block) return false;
    return up.name.equals("setup") || (up.parent == null || up.parent.kind == Kind.DEFAULT) && (up.kind == Kind.DEFAULT || COMPONENT.matcher(up.name).matches());
  }

  /** 같은 이름의 선언 안에 든 것인가: const Row = memo(function Row() { … }) */
  private static boolean shadows(Def x) {
    for (Def up = x.parent; up != null; up = up.parent) if (up.name.equals(x.name)) return true;
    return false;
  }

  /** 파일 맨 위에 만든 함수 function 의 본문을 여는 「{」 의 자리. 없으면 -1. */
  public static int body(String name, String text, String function) {
    FrontDoc d = FrontDoc.of(name, text);
    for (Def x : d.defs) if (x.function && x.name.equals(function) && (x.parent == null || x.parent.kind == Kind.DEFAULT) && d.tok(x.body).is("{")) return d.tok(x.body).from();
    return -1;
  }

  private static final Set<String> BLOCKS = Set.of("if", "for", "while", "switch", "catch", "with");

  /** at 보다 앞에서, 나중에 불리는 함수의 안이 아닌 곳에서 variable 을 쓰는가. */
  public static boolean early(String name, String text, String variable, int at) {
    if (text.lastIndexOf(variable, at) < 0) return false;
    FrontDoc d = FrontDoc.of(name, text);
    for (int k = 0; k < d.toks.size() && d.tok(k).from() < at; k++) {
      if (!d.tok(k).name(variable) || d.tok(k - 1).is(".") || d.tok(k - 1).is("?.") || d.tok(k + 1).is(":") && (d.tok(k - 1).is("{") || d.tok(k - 1).is(","))) continue;
      if (!later(d, k, at)) return true;
    }
    return false;
  }

  /** 토큰 k 가 at 보다 앞에서 끝난 함수의 안인가. */
  private static boolean later(FrontDoc d, int k, int at) {
    for (Def x : d.defs) if (x.function && x.body <= k && k < x.to && d.tok(x.to - 1).to() <= at) return true;
    for (int in = k; in >= 0; in = d.outer[in]) {
      int open = d.outer[in];
      for (int n = in - 1; n > open && !d.tok(n).is(",") && !d.tok(n).is(";"); n--) {
        if (d.tok(n).is("=>")) return true;
        if (d.pair[n] >= 0 && d.pair[n] < n) n = d.pair[n];
      }
      if (open < 0 || !d.tok(open).is("{") || d.pair[open] < 0 || d.tok(d.pair[open]).to() > at) continue;
      if (d.tok(open - 1).is("=>") || d.tok(open - 1).is(")") && !BLOCKS.contains(d.tok(d.pair[open - 1] - 1).text())) return true;
    }
    return false;
  }

  /** 줄 앞 from 바로 위에 붙은 주석의 시작. */
  private static int noted(String text, int from) {
    int at = from;
    int first = from;
    while (first < text.length() && Character.isWhitespace(text.charAt(first))) first++;
    int start = text.startsWith("*", first) ? text.lastIndexOf("/*", first) : -1;
    // from 이 여러 줄 주석의 가운데다(*gen() { … } 은 아니다).
    if (start >= 0 && text.indexOf("*/", start + 2) >= first) {
      at = text.lastIndexOf('\n', start) + 1;
      if (!text.substring(at, start).isBlank()) return from;
    }
    while (at > 0 && text.charAt(at - 1) == '\n') {
      int up = text.lastIndexOf('\n', at - 2) + 1;
      String line = text.substring(up, at - 1);
      Matcher end = NOTE_END.matcher(line);
      // 여러 줄 주석은 여는 줄부터다. 그 줄의 앞에 코드가 있으면 붙은 주석이 아니다.
      if (end.matches()) {
        int close = up + end.end(1);
        int open = text.lastIndexOf("/*", up);
        up = open < 0 ? up : text.lastIndexOf('\n', open) + 1;
        if (open < 0 || !text.substring(up, open).isBlank() || text.indexOf("*/", open + 2) + 2 < close) break;
      }
      else if (!NOTE.matcher(line).matches()) break;
      at = up;
    }
    return at;
  }

  private static final Pattern NOTE = Pattern.compile("\\s*+(?=/)(?:/\\*[^*]*+(?:\\*(?!/)[^*]*+)*+\\*/\\s*)*+(?://.*)?");
  /** 여러 줄 주석을 닫는 줄. */
  private static final Pattern NOTE_END = Pattern.compile("((?:(?!/\\*|\\*/).)*+\\*/)\\s*(?://.*)?");

  private static boolean statement(Def x) { return x.parent == null && x.kind == Kind.VARIABLE && !x.function && x.key == null; }

  private static int[] range(FrontDoc d, Def x) {
    int from = d.text.lastIndexOf('\n', Math.max(0, d.tok(x.nameTok).from() - 1)) + 1;
    int to = d.tok(x.to - 1).to();
    if (d.tok(x.to).is(";")) to = d.tok(x.to).to();
    return new int[]{from, to};
  }
}
