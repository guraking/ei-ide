package ei.db.front;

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
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 고친 화면 파일이 다른 파일과 어긋난 곳을 찾는다: 없는 파일 · 내보내지 않는 이름의 import, 자식이 받지 않는 props 와 알리지 않는 이벤트, 못 찾는 컴포넌트,
 * JSP 의 없는 함수, 소스에 없는 다국어 키와 class. 고치기 전에도 그랬던 것과 확실하지 않은 것은 내지 않는다. IntelliJ 클래스를 쓰지 않는다.
 */
public final class FrontLinks {
  private static final String NO_FILE = "없는 파일의 import: ";
  private static final String NO_EXPORT = "그 파일이 내보내지 않는 이름: ";
  private static final String NO_COMPONENT = "import 하지 않았거나 없는 컴포넌트: ";
  private static final String NO_PROP = "자식 컴포넌트가 받지 않는 props: ";
  private static final String NO_EMIT = "자식 컴포넌트가 알리지 않는 이벤트: ";
  private static final String NO_FUNCTION = "프로젝트에 없는 함수: ";
  private static final String NO_KEY = "소스에 없는 다국어 키(지어내지 말고 있는 키나 빈 문자열로): ";
  private static final String NO_CLASS = "CSS 와 다른 화면 어디에도 없는 class: ";
  /** 이 화면이 부르는 API 의 DTO 와 견준 것({@link FieldNames}). */
  public static final String NO_FIELD = "부르는 API 의 DTO 에 없는 필드(쓴 이름 → 비슷한 DTO 필드): ";
  private static final List<String> HEADS = List.of(NO_FILE, NO_EXPORT, NO_COMPONENT, NO_PROP, NO_EMIT, NO_FUNCTION);

  /** 알리기만 할 것인가: 스크립트가 찾는 자리 표시로 일부러 붙인 class 일 수 있다. */
  public static boolean soft(String line) { return line.contains(NO_CLASS); }

  /** 찾은 한 줄에서 later(뒤에 할 일)에 이름이 나온 것을 뺀 것. 다 빠지면 null. */
  public static @Nullable String without(String line, String later) {
    int at = line.indexOf(": ");
    if (at < 0 || later.isBlank()) return line;
    List<String> left = new ArrayList<>();
    for (String one : line.substring(at + 2).split(", ")) {
      String name = one.replaceAll("^[<@]+|[> (].*$", "");
      // ./OrderPopup.vue 는 OrderPopup, api.save 는 save.
      String last = name.contains("/") ? name.substring(name.lastIndexOf('/') + 1).replaceFirst("\\.\\w+$", "") : name.substring(name.lastIndexOf('.') + 1);
      if (!FrontCheck.word(later, last)) left.add(one);
    }
    return left.isEmpty() ? null : line.substring(0, at + 2) + String.join(", ", left);
  }

  /** 이보다 많은 화면이 쓰는 공통 파일을 고쳤으면 쓰는 쪽은 보지 않는다. */
  private static final int MAX_USERS = 30;

  /** 지우라고 한 일이어도 고쳐야 하는 것인가. */
  public static boolean broken(String line) { return line.contains(NO_FIELD) || line.contains(NO_KEY) || line.contains(NO_CLASS) || HEADS.stream().anyMatch(line::contains); }

  /**
   * after 는 고친 · 새로 만든 파일의 경로 → 글, files 는 고치기 전의 소스, said 는 사용자가 한 말(거기 적은 키 · class 는 지어낸 것이 아니다). 결과는 경로 → 찾은 것들(한 줄에 한 가지)이고, 고친 컴포넌트를 쓰는 다른 화면도 들어 있을 수 있다.
   */
  public static Map<String, List<String>> problems(FrontFlow.Files files, Map<String, String> after, String said) {
    Map<String, List<String>> out = new LinkedHashMap<>();
    Map<String, String> changed = new LinkedHashMap<>();
    after.forEach((p, t) -> {
      if (FrontCheck.reads(p) && !t.equals(files.text(p))) changed.put(p, t);
    });
    if (changed.isEmpty()) return out;
    // 같이 고친 메시지 파일 · CSS 에 등록한 것도 있는 것이다.
    Map<String, String> extras = new LinkedHashMap<>(files.extras());
    after.forEach((p, t) -> {
      if (MESSAGES.matcher(p).matches() || STYLE.matcher(p).find()) extras.put(p, t);
    });
    FrontLinks was = new FrontLinks(files);
    FrontLinks now = new FrontLinks(new Over(files, changed, extras));
    Set<String> look = new LinkedHashSet<>(changed.keySet());
    for (String p : changed.keySet()) if (files.text(p) != null) look.addAll(was.flow.users(p, MAX_USERS));
    for (String p : look) {
      files.check();
      Map<String, Set<String>> old = files.text(p) == null ? Map.of() : was.of(p, changed.containsKey(p));
      List<String> lines = new ArrayList<>();
      now.of(p, changed.containsKey(p)).forEach((head, all) -> {
        all.removeAll(old.getOrDefault(head, Set.of()));
        if (!all.isEmpty()) lines.add(head + String.join(", ", all));
      });
      if (changed.containsKey(p)) {
        FrontDoc before = files.text(p) == null ? null : was.flow.doc(p);
        add(lines, NO_KEY, now.newKeys(now.flow.doc(p), before), said);
        add(lines, NO_CLASS, now.newClasses(now.flow.doc(p), before), said);
      }
      // 한 파일만 보는 검사에 다른 파일에서 확인한 것(기다려야 하는 함수)을 더한 것.
      if (changed.containsKey(p)) {
        String before = files.text(p) == null ? "" : files.text(p);
        Set<String> late = now.late(p);
        if (!late.isEmpty()) {
          List<String> known = FrontCheck.problems(p, before, changed.get(p));
          for (String line : FrontCheck.problems(p, before, changed.get(p), late)) if (line.startsWith(FrontHabits.AWAIT) && !known.contains(line)) lines.add(line);
        }
      }
      if (!lines.isEmpty()) out.put(p, lines);
    }
    return out;
  }

  private static void add(List<String> lines, String head, Set<String> names, String said) {
    List<String> left = new ArrayList<>();
    for (String name : names) if (!said.contains(name)) left.add(name);
    if (!left.isEmpty()) lines.add(head + String.join(", ", left));
  }

  /** changed(경로 → 고친 글)를 덮은 소스. */
  public static FrontFlow.Files over(FrontFlow.Files files, Map<String, String> changed) { return new Over(files, changed, files.extras()); }

  private record Over(FrontFlow.Files files, Map<String, String> changed, Map<String, String> extras) implements FrontFlow.Files {
    @Override public String text(String path) { return changed.containsKey(path) ? changed.get(path) : files.text(path); }
    @Override public Collection<String> all() {
      Set<String> out = new LinkedHashSet<>(files.all());
      out.addAll(changed.keySet());
      return out;
    }
    @Override public Collection<String> withWord(String word) {
      Set<String> out = new LinkedHashSet<>(files.withWord(word));
      changed.forEach((p, t) -> {
        if (FrontCheck.word(t, word)) out.add(p);
        else out.remove(p);
      });
      return out;
    }
    @Override public List<String> aliases(String from, String spec) {
      List<String> own = files.aliases(from, spec);
      if (!own.isEmpty() || files.text(from) != null) return own;
      // 새 파일은 같은 폴더(없으면 위 폴더)의 다른 파일과 같은 설정을 쓴다.
      for (String dir = parent(from); !dir.isEmpty(); dir = parent(dir)) {
        for (String p : files.all()) if (p.startsWith(dir + "/")) return files.aliases(p, spec);
      }
      return own;
    }
    @Override public boolean exists(String path) { return files.exists(path); }
    @Override public Map<String, String> packages() { return files.packages(); }
    @Override public void check() { files.check(); }
  }

  private static String parent(String path) { return path.contains("/") ? path.substring(0, path.lastIndexOf('/')) : ""; }

  // ---------------------------------------------------------------- 파일 하나

  private final FrontFlow.Files files;
  private final FrontFlow flow;

  private FrontLinks(FrontFlow.Files files) {
    this.files = files;
    this.flow = new FrontFlow(files, List.of());
  }

  /** own 이 아니면(고친 컴포넌트를 쓰기만 하는 파일) 고친 파일에 달린 것만 본다. */
  private Map<String, Set<String>> of(String path, boolean own) {
    Map<String, Set<String>> out = new LinkedHashMap<>();
    FrontDoc d = flow.doc(path);
    if (d == null) return out;
    for (String head : HEADS) out.put(head, new LinkedHashSet<>());
    imports(d, out);
    tags(d, out);
    if (own && FrontCheck.plain(d)) functions(d, out.get(NO_FUNCTION));
    return out;
  }

  // ---------------------------------------------------------------- import

  /** 화면 소스가 아니라 읽지 않는 파일. */
  private static final Pattern ASSET = Pattern.compile("(?i).*(?:\\.(?:css|scss|sass|less|styl|json|svg|png|jpe?g|gif|webp|ico|bmp|woff2?|ttf|eot|otf|md|mdx|ya?ml|txt|html?|xml|wasm|mp[34]|pdf|xlsx?|csv|graphql|gql|glsl|worker)|\\?.*)");

  private void imports(FrontDoc d, Map<String, Set<String>> out) {
    Set<String> specs = new LinkedHashSet<>();
    for (Import in : d.imports.values()) specs.add(in.spec());
    for (int k = 0; k < d.toks.size(); k++) if (d.tok(k).name("import") && d.tok(k + 1).is("(") && d.tok(k + 2).type() == Type.STRING && (d.tok(k + 3).is(")") || d.tok(k + 3).is(","))) specs.add(d.tok(k + 2).text());
    Set<String> gone = new HashSet<>();
    for (String spec : specs) if (missing(d, spec)) {
      out.get(NO_FILE).add(spec);
      gone.add(spec);
    }
    for (Map.Entry<String, Import> e : d.imports.entrySet()) {
      Import in = e.getValue();
      String p = gone.contains(in.spec()) || !sure(d, in.spec()) ? null : flow.path(d.path, in.spec());
      FrontDoc to = p == null || p.equals(d.path) ? null : flow.doc(p);
      if (to == null || to.ext.equals("vue")) continue;
      if (in.name().equals(FrontDoc.ALL)) members(d, e.getKey(), to, null, in.spec(), out.get(NO_EXPORT));
      else if (!given(to, in.name(), new HashSet<>())) out.get(NO_EXPORT).add((in.name().equals(FrontDoc.DEFAULT_NAME) ? "export default" : in.name()) + " (" + in.spec() + ")");
      else {
        FrontFlow.Target t = flow.exported(to, in.name(), new HashSet<>());
        if (t != null && t.def() != null) members(d, e.getKey(), t.doc(), t.def(), in.spec(), out.get(NO_EXPORT));
      }
    }
  }

  /** 이름만 비슷한 파일이 아니라 정말 그 파일로 풀리는 경로인가. */
  private boolean sure(FrontDoc d, String spec) {
    if (spec.startsWith(".") || spec.matches("[@~#]/.+")) return true;
    for (String name : files.packages().keySet()) if (spec.equals(name) || spec.startsWith(name + "/")) return true;
    // tsconfig 의 baseUrl 은 @vueuse/core 같은 라이브러리에도 후보를 만든다. 그 후보로 풀린 것만 믿는다.
    String p = flow.path(d.path, spec);
    return p != null && files.aliases(d.path, spec).stream().map(FrontFlow::normal).anyMatch(a -> p.equals(a) || p.startsWith(a + ".") || p.startsWith(a + "/index."));
  }

  /** 이 프로젝트의 경로인데 파일이 없는가. 라이브러리나 별칭을 모르는 것은 아니다. */
  private boolean missing(FrontDoc d, String spec) {
    if (ASSET.matcher(spec).matches() || flow.path(d.path, spec) != null) return false;
    List<String> at = new ArrayList<>();
    if (spec.startsWith(".")) at.add(FrontFlow.normal(parent(d.path) + "/" + spec));
    else {
      // tsconfig 의 baseUrl 은 라이브러리 이름에도 후보를 만든다.
      if (!spec.matches("[@~#]/.+")) return false;
      at.addAll(files.aliases(d.path, spec));
      int src = d.path.lastIndexOf("/src/");
      if (at.isEmpty() && src < 0) return false;
      if (src >= 0) at.add(d.path.substring(0, src) + "/src/" + spec.substring(2));
    }
    for (String p : at) if (files.exists(FrontFlow.normal(p))) return false;
    return true;
  }

  /** 이름을 내보내는가. 확실히 아닐 때만 false. */
  private boolean given(FrontDoc d, String name, Set<String> seen) {
    if (!seen.add(d.path)) return false;
    boolean main = name.equals(FrontDoc.DEFAULT_NAME);
    if (COMMON_JS.matcher(d.text).find()) return true;
    if (d.exportNames.containsKey(name) || d.reexports.containsKey(name)) return true;
    if (main) return d.text.contains("export default") || d.text.matches("(?s).*\\bas\\s+default\\b.*");
    if (Pattern.compile("\\bexport\\b[^;{}=(]*?(?<![\\w$])" + Pattern.quote(name) + "(?![\\w$])").matcher(d.text).find()) return true;
    // export const { a, b } = … · export { a, … } · export const a = 1, b = 2
    if (Pattern.compile("\\bexport\\s+(?:type\\s+)?(?:(?:const|let|var)\\s*)?[{\\[][^}\\]]*(?<![\\w$])" + Pattern.quote(name) + "(?![\\w$])").matcher(d.text).find()) return true;
    for (Def x : d.defs) if (x.parent == null && x.name.equals(name) && x.kind == Kind.VARIABLE && !d.tok(x.nameTok - 1).name("const") && !d.tok(x.nameTok - 1).name("let") && !d.tok(x.nameTok - 1).name("var")) return true;
    for (String spec : d.exportAll) {
      String p = flow.path(d.path, spec);
      FrontDoc to = p == null ? null : flow.doc(p);
      if (to == null || given(to, name, seen)) return true;
    }
    return false;
  }

  private static final Pattern COMMON_JS = Pattern.compile("\\bmodule\\.exports\\b|(?<![\\w$.])exports\\.|\\bexport\\s*=|\\bdefine\\s*\\(");

  /** api.order( 처럼 쓴 이름이 그 객체 · 파일에 있는가. def 가 null 이면 파일 전체. */
  private void members(FrontDoc d, String name, FrontDoc to, @Nullable Def def, String spec, Set<String> out) {
    if (def != null) {
      // 펼치거나 만들어 낸 객체는 무엇이 들었는지 알 수 없다.
      if (def.function || !to.tok(def.from).is("{") || to.pair[def.from] < 0) return;
      if (to.pair[def.from] == def.from + 1 || Pattern.compile("\\bassign\\(\\s*" + Pattern.quote(def.name) + "(?![\\w$])|(?<![\\w$.])" + Pattern.quote(def.name) + "\\[").matcher(to.text).find()) return;
      for (int k = def.from; k < to.pair[def.from]; k++) if (to.tok(k).is("...") || to.tok(k).is("[") && to.outer[k] == def.from) return;
    }
    for (int k = 0; k + 2 < d.toks.size(); k++) {
      if (!d.tok(k).name(name) || d.tok(k - 1).is(".") || d.tok(k - 1).is("?.") || !d.tok(k + 1).is(".") || !d.tok(k + 2).name() || !d.tok(k + 3).is("(")) continue;
      if (d.defs.stream().anyMatch(x -> x.name.equals(name) || x.params.stream().anyMatch(p -> p.name().equals(name) || p.keys().containsKey(name)))) return;
      String m = d.tok(k + 2).text();
      boolean has = def == null ? given(to, m, new HashSet<>()) : FrontCheck.word(to.text, m);
      // export default X 뒤에 X.open = … 으로 붙인 것.
      if (!has && !OBJECT.contains(m) && !FrontCheck.word(flow.doc(flow.path(d.path, spec)).text, m)) out.add(name + "." + m + " (" + spec + ")");
    }
  }

  private static final Set<String> OBJECT = Set.of("hasOwnProperty", "toString", "valueOf", "isPrototypeOf");

  /** 다른 파일에 있는, 기다려야 결과를 쓸 수 있는 함수들(이 파일에서 부르는 이름). */
  private Set<String> late(String path) {
    Set<String> out = new LinkedHashSet<>();
    FrontDoc d = flow.doc(path);
    if (d == null) return out;
    for (Map.Entry<String, Import> e : d.imports.entrySet()) {
      String p = flow.path(path, e.getValue().spec());
      FrontDoc to = p == null ? null : flow.doc(p);
      if (to == null || to.ext.equals("vue")) continue;
      FrontFlow.Target t = flow.exported(to, e.getValue().name(), new HashSet<>());
      if (t == null) continue;
      if (t.def() != null && t.def().function) {
        if (promised(t)) out.add(e.getKey());
        continue;
      }
      for (int k = 0; k + 3 < d.toks.size(); k++) {
        if (!d.tok(k).name(e.getKey()) || !d.tok(k + 1).is(".") || !d.tok(k + 2).name() || !d.tok(k + 3).is("(")) continue;
        FrontFlow.Target m = flow.member(t, d.tok(k + 2).text(), 1);
        if (m != null && promised(m)) out.add(e.getKey() + "." + d.tok(k + 2).text());
      }
    }
    return out;
  }

  /** async 이거나, 서버를 부른 것을 그대로 돌려주는 함수인가. */
  private boolean promised(FrontFlow.Target t) {
    FrontDoc d = t.doc();
    Def f = t.def();
    if (f == null || !f.function) return false;
    if (d.tok(f.from).name("async") || d.tok(f.nameTok - 1).name("async") || d.tok(f.nameTok - 1).name("function") && d.tok(f.nameTok - 2).name("async")) return true;
    List<int[]> all = FrontFlow.returns(d, f);
    if (all.isEmpty()) return false;
    for (int[] r : all) {
      Tok first = d.tok(r[0]);
      int call = d.tok(r[0] + 1).is(".") && REQUEST.contains(d.tok(r[0] + 2).text()) ? r[0] + 3 : r[0] + 1;
      if (!first.name() || !SERVER.matcher(first.text()).matches() || !d.tok(call).is("(") && !d.tok(call).is("<") || !d.tok(r[1] - 1).is(")")) return false;
    }
    return true;
  }

  private static final Set<String> REQUEST = Set.of("get", "post", "put", "delete", "patch", "head", "request", "postForm", "putForm", "patchForm");
  private static final Pattern SERVER = Pattern.compile("(?i)\\$?(?:axios|request|http|https|service|api|ajax|fetch|instance|defHttp|httpClient|apiClient|axiosInstance|requestClient)");

  // ---------------------------------------------------------------- 컴포넌트

  private static final Set<String> BUILT_IN = Set.of("component", "transition", "transitiongroup", "keepalive", "teleport", "suspense", "slot", "template", "routerview", "routerlink", "nuxt", "nuxtlink", "nuxtpage", "nuxtlayout", "clientonly", "fragment");
  /** 받지 않아도 맨 바깥 요소로 넘어가는 HTML 속성. */
  private static final Set<String> NATIVE = Set.of("class", "style", "id", "key", "ref", "is", "slot", "slotscope", "title", "name", "type", "role", "tabindex", "hidden", "disabled", "readonly", "placeholder", "width", "height", "lang", "dir", "for", "href", "src", "alt",
                                                   "target", "rel", "autofocus", "autocomplete", "maxlength", "minlength", "min", "max", "step", "pattern", "required", "checked", "multiple", "accept", "colspan", "rowspan", "draggable", "contenteditable",
                                                   "children", "classname", "dangerouslysetinnerhtml", "bind", "on", "value");
  private static final Pattern EVENT = Pattern.compile("(?:click|dblclick|contextmenu|wheel|scroll|input|change|focus|blur|focusin|focusout|submit|reset|load|error|resize|select|invalid|(?:mouse|key|touch|pointer|drag|animation|transition|composition)\\w*|drop|copy|cut|paste)");

  private void tags(FrontDoc d, Map<String, Set<String>> out) {
    boolean vue = d.ext.equals("vue");
    if (!vue && d.page) return;
    for (Tag t : d.tags) {
      boolean named = !t.name().isEmpty() && Character.isUpperCase(t.name().charAt(0));
      if (t.name().contains(".") || t.name().contains(":") || !named && !(vue && t.name().contains("-")) || BUILT_IN.contains(FrontFlow.flat(t.name()))) continue;
      if (vue && !own(d, t.name()) && lost(d, t.name())) {
        out.get(NO_COMPONENT).add("<" + t.name() + ">");
        continue;
      }
      if (!vue) {
        react(d, t, out.get(NO_PROP));
        continue;
      }
      FrontDoc c = certain(d, t.name());
      if (c == null || !c.ext.equals("vue") || FrontParts.passes(c) || wraps(c)) continue;
      Set<String> props = flats(FrontParts.props(c));
      Set<String> emits = flats(FrontParts.emits(c));
      String file = c.path.substring(c.path.lastIndexOf('/') + 1);
      for (Attr a : t.attrs()) {
        String n = a.name().replaceFirst("^v-bind:", ":").replaceFirst("^v-on:", "@");
        String bare = n.replaceFirst("^[:@]", "").replaceFirst("\\..*", "");
        if (n.startsWith("#") || bare.startsWith("[") || n.contains(".native") || bare.matches("(?i)(?:data|aria)-.*")) continue;
        if (n.startsWith("@")) {
          if (emits != null && !EVENT.matcher(bare).matches() && !bare.startsWith("hook:") && !bare.startsWith("vue:") && !bare.startsWith("vnode-") && !emits.contains(FrontFlow.flat(bare)) && (props == null || !props.contains("on" + FrontFlow.flat(bare)))) out.get(NO_EMIT).add("@" + bare + " (" + file + ")");
        }
        else if (props == null) continue;
        else if (n.startsWith("v-model")) {
          String of = n.startsWith("v-model:") ? n.substring("v-model:".length()).replaceFirst("\\..*", "") : "";
          if (of.isEmpty() ? !props.contains("modelvalue") && !props.contains("value") && !c.text.contains("model:") : !props.contains(FrontFlow.flat(of))) out.get(NO_PROP).add((of.isEmpty() ? "v-model" : "v-model:" + of) + " (" + file + ")");
        }
        else if (!n.startsWith("v-") && !bare.isEmpty() && !NATIVE.contains(FrontFlow.flat(bare)) && !props.contains(FrontFlow.flat(bare))) out.get(NO_PROP).add(bare + " (" + file + ")");
      }
    }
  }

  private static final Pattern LAZY = Pattern.compile("(?<![\\w$])['\"]?([\\w$-]+)['\"]?\\s*[:=]\\s*(?:defineAsyncComponent\\(\\s*)?\\(\\)\\s*=>\\s*import\\(\\s*(?:/\\*[^*]*\\*/\\s*)?['\"]([^'\"]+)['\"]\\s*\\)");

  /** 태그가 틀림없이 이 파일인 컴포넌트. 이름만 같은 파일이면 null. */
  private @Nullable FrontDoc certain(FrontDoc d, String tag) {
    String flat = FrontFlow.flat(tag);
    for (String n : d.imports.keySet()) if (FrontFlow.flat(n).equals(flat)) return flow.component(d, tag);
    String script = FrontParts.script(d);
    Matcher m = LAZY.matcher(script);
    while (m.find()) if (FrontFlow.flat(m.group(1)).equals(flat)) {
      String p = sure(d, m.group(2)) ? flow.path(d.path, m.group(2)) : null;
      return p == null ? null : flow.doc(p);
    }
    // components: { Grid: OrderGrid }
    m = Pattern.compile("(?<![\\w$])['\"]?([\\w$-]+)['\"]?\\s*:\\s*([A-Z][\\w$]*)(?=\\s*[,}])").matcher(script);
    while (m.find()) if (FrontFlow.flat(m.group(1)).equals(flat) && d.imports.containsKey(m.group(2))) return flow.component(d, m.group(2));
    if (own(d, tag)) return null;
    String registered = flow.registered(d.path, tag);
    if (registered != null) return flow.doc(registered);
    // 저절로 등록되는 프로젝트: 그 이름의 파일이 하나뿐이고, 다른 화면이 import 해서 쓰지 않는다.
    String name = FrontFlow.pascal(tag);
    if (flow.named(name + ".vue").size() != 1) return null;
    Pattern imported = Pattern.compile("/" + Pattern.quote(name) + "(?:\\.vue)?['\"]");
    for (String p : files.withWord(name)) if (imported.matcher(files.text(p)).find()) return null;
    return flow.component(d, tag);
  }

  private static final Set<String> INPUTS = Set.of("input", "textarea", "select");

  /** 맨 바깥이 다른 컴포넌트나 입력 요소인가. 받지 않은 속성과 이벤트가 거기로 넘어간다. */
  private static boolean wraps(FrontDoc c) {
    for (Tag t : c.tags) {
      if (t.name().equals("template") || t.name().isEmpty()) continue;
      return t.name().contains("-") || Character.isUpperCase(t.name().charAt(0)) || INPUTS.contains(t.name()) || t.name().equals("component") || t.name().equals("slot");
    }
    return true;
  }

  private static @Nullable Set<String> flats(@Nullable Set<String> names) {
    if (names == null) return null;
    Set<String> out = new HashSet<>();
    for (String n : names) out.add(FrontFlow.flat(n));
    return out;
  }

  /** React: 받는 것을 { rows, onSelect } 로 모두 적은 컴포넌트에 없는 것을 넘기는가. */
  private void react(FrontDoc d, Tag t, Set<String> out) {
    Import in = d.imports.get(t.name());
    FrontDoc c = d;
    Def f = null;
    if (in != null) {
      String p = flow.path(d.path, in.spec());
      FrontFlow.Target to = p == null || flow.doc(p) == null ? null : flow.exported(flow.doc(p), in.name(), new HashSet<>());
      if (to == null || to.def() == null) return;
      c = to.doc();
      f = to.def();
    }
    else for (Def x : d.defs) if (x.parent == null && x.name.equals(t.name())) f = x;
    if (f == null || !f.function || f.params.size() != 1) return;
    Param p = f.params.get(0);
    if (!p.name().isEmpty() || p.keys().isEmpty()) return;
    for (int k = f.from; k < f.body; k++) if (c.tok(k).is("...")) return;
    String file = c.path.substring(c.path.lastIndexOf('/') + 1);
    // 타입에 적고 쓰지 않는 것도 받는 것이다.
    for (Attr a : t.attrs()) if (!a.name().equals("key") && !a.name().equals("ref") && !a.name().contains("-") && p.keys().values().stream().noneMatch(v -> v.equals(a.name()) || v.startsWith(a.name() + ".")) && !(c.ext.equals("tsx") && FrontCheck.word(c.text, a.name()))) out.add(a.name() + " (" + file + ")");
  }

  /** 이 파일에서 가져오거나 만들거나 등록한 컴포넌트인가. */
  private static boolean own(FrontDoc d, String tag) {
    String flat = FrontFlow.flat(tag);
    for (String n : d.imports.keySet()) if (FrontFlow.flat(n).equals(flat)) return true;
    for (Def x : d.defs) if (FrontFlow.flat(x.name).equals(flat)) return true;
    // components: { NodeContent: { … } } · 믹스인에 넣은 것.
    if (FrontCheck.word(FrontParts.script(d), FrontFlow.pascal(tag))) return true;
    // 자기 자신을 다시 부르는 나무 모양.
    String file = d.path.substring(d.path.lastIndexOf('/') + 1).replace(".vue", "");
    return FrontFlow.flat(file).equals(flat) || Pattern.compile("\\bname\\s*:\\s*['\"]" + Pattern.quote(tag) + "['\"]", Pattern.CASE_INSENSITIVE).matcher(d.text).find();
  }

  /** import 없이 쓴 태그들: 태그(붙임 꼴) → 그렇게 쓴 파일 수. */
  private Map<String, Integer> free;
  private static final Pattern TAG = Pattern.compile("<([A-Z][\\w]*|[a-z][\\w]*-[\\w-]+)(?=[\\s/>])");
  private static final Pattern LOCAL = Pattern.compile("\\bimport\\s+(?:\\w+\\s*,\\s*)?([\\w$]+|\\{[^}]*})\\s*(?:,\\s*\\{([^}]*)})?\\s*from\\b|([\\w$]+)\\s*=\\s*(?:defineAsyncComponent|\\(\\)\\s*=>\\s*import)|([\\w$'\"-]+)\\s*:\\s*(?:\\(\\)\\s*=>\\s*import|defineAsyncComponent)");

  /** 이 태그가 전역 컴포넌트도, 쓰는 UI 라이브러리의 것도 아닌가. */
  private boolean lost(FrontDoc d, String tag) {
    if (free == null) {
      free = new HashMap<>();
      for (String p : files.all()) {
        if (!p.endsWith(".vue")) continue;
        files.check();
        String text = files.text(p);
        Set<String> mine = new HashSet<>();
        Matcher m = LOCAL.matcher(text);
        while (m.find()) for (int g = 1; g <= m.groupCount(); g++) if (m.group(g) != null) for (String n : m.group(g).split("[^\\w$-]+")) mine.add(FrontFlow.flat(n));
        Set<String> used = new HashSet<>();
        m = TAG.matcher(text);
        while (m.find()) if (!mine.contains(FrontFlow.flat(m.group(1)))) used.add(prefixed(m.group(1)));
        for (String u : used) free.merge(u, 1, Integer::sum);
      }
    }
    String key = prefixed(tag);
    // Nuxt: components/order/Popup.vue 는 <OrderPopup>, 앞에 Lazy 를 붙여도 된다.
    String flat = FrontFlow.flat(tag.replaceFirst("^Lazy(?=[A-Z])", ""));
    for (String p : files.all()) {
      int at = p.endsWith(".vue") ? p.lastIndexOf("/components/") : -1;
      if (at >= 0 && FrontFlow.flat(p.substring(at + "/components/".length()).replaceFirst("(?:/index)?\\.vue$", "").replace("/", "")).equals(flat) && !p.substring(at + "/components/".length()).equals(FrontFlow.pascal(tag) + ".vue")) return false;
    }
    // 이 태그를 이 파일만 import 없이 쓴다면 새로 쓴 것이다.
    if (free.getOrDefault(key, 0) > 1) return false;
    // el- · a- 처럼 앞이 같은 태그를 import 없이 쓰는 프로젝트면 그 라이브러리의 것이다.
    String head = key.substring(0, key.indexOf('-') + 1);
    boolean local = flow.component(d, tag) != null;
    // import DataTables from 'vue-data-tables'; Vue.use(DataTables)
    if (!local) for (String p : files.withWord(FrontFlow.pascal(tag))) if (!p.equals(d.path)) return false;
    if (!local && !head.isEmpty()) for (String other : free.keySet()) if (!other.equals(key) && other.startsWith(head) && flow.component(d, other) == null) return false;
    for (String p : files.withWord("component")) {
      String text = files.text(p);
      if (text != null && Pattern.compile("(?i)\\.component\\(\\s*['\"](?:" + Pattern.quote(tag) + "|" + Pattern.quote(key) + "|" + Pattern.quote(key.replace("-", "")) + ")['\"]").matcher(text).find()) return false;
      // 폴더의 컴포넌트를 모두 전역으로 등록하는 프로젝트.
      if (local && text != null && REGISTERS.matcher(text).find()) return false;
    }
    // import 를 저절로 넣는 프로젝트.
    if (local) for (Map.Entry<String, Integer> e : free.entrySet()) if (!e.getKey().equals(key) && flow.component(d, e.getKey()) != null) return false;
    return true;
  }

  private static final Pattern REGISTERS = Pattern.compile("\\.component\\(\\s*(?!['\"])");

  /** ElTable · el-table → el-table, VDialog → v-dialog */
  private static String prefixed(String tag) { return tag.replaceAll("(?<=[a-z0-9])(?=[A-Z])|(?<=^[A-Z])(?=[A-Z][a-z])", "-").toLowerCase(Locale.ROOT); }

  // ---------------------------------------------------------------- JSP · HTML

  private static final Pattern CALLED = Pattern.compile("(?<![\\w$.])([A-Za-z_$][\\w$]*)\\s*\\(");
  private static final Set<String> WORDS = Set.of("if", "for", "while", "switch", "return", "function", "typeof", "void", "new", "catch", "alert", "confirm", "prompt", "open", "close", "print", "setTimeout", "setInterval", "parseInt", "parseFloat", "isNaN", "Number", "String", "Date", "encodeURIComponent",
                                                   "decodeURIComponent", "encodeURI", "escape", "unescape", "eval", "submit", "focus", "blur", "scrollTo", "getComputedStyle", "event", "Boolean", "Array", "Object", "url", "jQuery");

  private void functions(FrontDoc d, Set<String> out) {
    // 인터넷에서 읽는 라이브러리의 이름은 알 수 없다.
    if (d.includes.stream().anyMatch(i -> i.matches("(?i)(?:https?:)?//.*"))) return;
    Set<String> used = FrontCheck.undeclared(d);
    used.removeIf(n -> n.toUpperCase(Locale.ROOT).equals(n));
    for (Tag t : d.tags) for (Attr a : t.attrs()) {
      if (!FrontCheck.handler(a)) continue;
      Matcher m = CALLED.matcher(a.value().replaceAll("'[^']*'|\"[^\"]*\"", "''"));
      while (m.find()) used.add(m.group(1));
    }
    used.removeIf(n -> n.startsWith("$") || WORDS.contains(n) || FrontCheck.GLOBAL.contains(n) || d.includes.stream().anyMatch(i -> i.toLowerCase(Locale.ROOT).contains(n.toLowerCase(Locale.ROOT))) || d.defs.stream().anyMatch(x -> x.name.equals(n)) || d.text.matches("(?s).*\\bfunction\\s+" + Pattern.quote(n) + "\\b.*"));
    // 다른 파일에 이름이 있으면 그 파일이 만든 것이거나 라이브러리의 것이다.
    for (String n : used) if (files.withWord(n).stream().allMatch(p -> p.equals(d.path))) out.add(n);
  }

  // ---------------------------------------------------------------- 다국어 키

  private static final Pattern KEY = Pattern.compile("(?<![\\w$])(?:\\$?tc?|i18n(?:\\.global)?\\.tc?|formatMessage)\\(\\s*(?:\\{\\s*id\\s*:\\s*)?['\"]([\\w-]+(?:[.:/][\\w-]+)+)['\"]|<(?:spring:message|s:message)\\b(?![^>]*\\btext\\s*=)[^>]*?\\bcode\\s*=\\s*[\"']([\\w.-]+)[\"']|<fmt:message\\b[^>]*?\\bkey\\s*=\\s*[\"']([\\w.-]+)[\"']|\\bi18nKey\\s*=\\s*[\"']([\\w.:-]+)[\"']");
  private static final Pattern MESSAGES = Pattern.compile("(?i).*\\.(?:json|ya?ml|properties)");

  private static final Pattern LOCALES = Pattern.compile("(?i).*(?:locale|lang|i18n|message|nls).*");
  /** 새 파일의 이웃 가운데 몇 개로 이 프로젝트의 키를 소스에서 찾을 수 있는지 보는가. */
  private static final int SAMPLES = 10;

  /** d 에 새로 쓴, 소스에 없는 키들. 전부터 쓰는 키도 소스에서 못 찾는 프로젝트(DB · 서버의 메시지)면 빈 것. */
  private Set<String> newKeys(FrontDoc d, @Nullable FrontDoc was) {
    Set<String> out = keys(d);
    if (was != null) out.removeIf(was.text::contains);
    out.removeIf(k -> registered(d, k));
    if (out.isEmpty()) return out;
    Set<String> known = was == null ? new LinkedHashSet<>() : keys(was);
    if (known.isEmpty()) {
      int n = 0;
      for (String p : files.all()) {
        if (p.equals(d.path) || !p.startsWith(parent(parent(d.path)) + "/") || !KEY.matcher(String.valueOf(files.text(p))).find()) continue;
        known.addAll(keys(flow.doc(p)));
        if (++n >= SAMPLES) break;
      }
    }
    if (known.isEmpty()) return files.extras().keySet().stream().anyMatch(p -> MESSAGES.matcher(p).matches() && LOCALES.matcher(p).matches()) ? out : Set.of();
    long found = known.stream().filter(k -> messaged(d, k)).count();
    return found * 2 > known.size() ? out : Set.of();
  }

  private Set<String> keys(FrontDoc d) {
    Set<String> out = new LinkedHashSet<>();
    Matcher m = KEY.matcher(d.text);
    while (m.find()) {
      String key = m.group(1) != null ? m.group(1) : m.group(2) != null ? m.group(2) : m.group(3) != null ? m.group(3) : m.group(4);
      // titles.0 은 메시지 배열의 차례다.
      out.add(key.replaceFirst("(?:\\.\\d+)+$", ""));
    }
    return out;
  }

  /** 다른 화면이 쓰거나 메시지 파일에 있는 키인가. */
  private boolean registered(FrontDoc d, String key) {
    if (messaged(d, key)) return true;
    for (String p : files.withWord(key.substring(Math.max(key.lastIndexOf('.'), Math.max(key.lastIndexOf(':'), key.lastIndexOf('/'))) + 1))) {
      String text = p.equals(d.path) ? null : files.text(p);
      if (text != null && (text.contains("'" + key + "'") || text.contains("\"" + key + "\""))) return true;
    }
    return false;
  }

  /** 이 파일 안에 적은 메시지: &lt;i18n&gt; 블록과 useI18n({ messages: … }). */
  private static final Pattern INNER = Pattern.compile("(?s)<i18n\\b[^>]*>.*?</i18n>|\\bmessages\\s*:.*");
  private Map<String, String> locales;

  /** 메시지 파일에 있는 키인가. */
  private boolean messaged(FrontDoc d, String key) {
    if (locales == null) {
      locales = new LinkedHashMap<>();
      files.extras().forEach((p, t) -> {
        if (MESSAGES.matcher(p).matches()) locales.put(p, t);
      });
      // 메시지를 export default { order: { title: … } } 로 적은 파일.
      for (String p : files.all()) if (p.matches("(?i).*\\.[mc]?[jt]s") && LOCALES.matcher(p).matches()) locales.put(p, files.text(p));
    }
    String[] parts = key.split("[.:/]");
    for (Map.Entry<String, String> e : locales.entrySet()) {
      files.check();
      if (e.getValue() != null && (e.getValue().contains(key) || nested(e.getKey(), e.getValue(), parts))) return true;
    }
    Matcher m = INNER.matcher(d.text);
    while (m.find()) if (nested(d.path, m.group(), parts)) return true;
    return false;
  }

  /** 마디 이름들이 「이름:」 으로 차례로 나오는가. 앞 마디들은 파일 이름일 수 있어 뒤의 둘(하나뿐이면 하나)만 본다. */
  private static boolean nested(String path, String text, String[] parts) {
    if (!text.contains(parts[parts.length - 1])) return false;
    // { "order": { "popup.title": … } }
    for (int k = 1; k < parts.length - 1; k++) if (text.contains("\"" + String.join(".", java.util.Arrays.copyOfRange(parts, k, parts.length)) + "\"")) return true;
    int at = 0;
    for (int k = Math.max(0, parts.length - 2); k < parts.length; k++) {
      Matcher m = Pattern.compile("(?<![\\w$-])['\"]?" + Pattern.quote(parts[k]) + (k == parts.length - 1 ? "(?:_\\w+)?" : "") + "['\"]?\\s*:" + (k < parts.length - 1 ? "\\s*(?:\\{|#|\\r?\\n)" : "")).matcher(text);
      if (!m.find(at)) {
        // 파일 하나가 첫 마디 하나인 모양: order.json 의 { "title": … }
        if (k == 0 && parts.length == 2 || k < parts.length - 1 && path.matches("(?i).*/" + Pattern.quote(parts[k]) + "(?:/.*|\\.\\w+)")) continue;
        return false;
      }
      at = m.end();
    }
    return parts.length > 2 || at > 0;
  }

  // ---------------------------------------------------------------- class

  private static final Pattern CLASS = Pattern.compile("(?<![\\w:-])(?:class|className)\\s*=\\s*(?:\"([^\"{}$<%\u0001]*)\"|'([^'{}$<%\u0001]*)')");
  private static final Pattern STYLE = Pattern.compile("(?i)\\.(?:css|scss|sass|less|styl)$");
  /** 이름을 그때그때 조합해 쓰는 CSS 도구. class 가 CSS 파일에 없는 것이 맞다. */
  private static final Pattern UTILITY = Pattern.compile("@tailwind|@import\\s+['\"](?:tailwindcss|uno)|@unocss|@apply|tailwindcss|unocss|windicss|virtual:uno|(?:@import|@use|import|from|require\\()\\s*(?:url\\(\\s*)?['\"][^'\"]*\\b(?:bootstrap|vuetify|quasar|bulma|primeflex|foundation)\\b"
                                                          + "|(?i:<link\\b[^>]*\\b(?:bootstrap|tailwind\\w*|bulma|foundation)\\b)");
  /** UI 라이브러리가 만드는 class. */
  private static final Pattern LIBRARY = Pattern.compile("(?:el|ant|v|q|ag|fa|fas|far|fab|mdi|pi|bi|p|swiper|vue|ql|tox|ui|k|dx|rg|tui|fc|cm|leaflet|highcharts|jstree|select2|dataTables?|glyphicon|material|icon|js|is|has)[-_].*|Mui[A-Z].*");
  private Boolean utility;

  /** d 에 새로 쓴, 어디에도 없는 class 들. 전부터 쓰는 class 도 못 찾는 프로젝트면 빈 것. */
  private Set<String> newClasses(FrontDoc d, @Nullable FrontDoc was) {
    Set<String> out = classes(d, was == null ? "" : was.text);
    return out.isEmpty() || was == null || classes(was, "").isEmpty() ? out : Set.of();
  }

  /** known 에 없는 class 가운데 찾지 못한 것들. */
  private Set<String> classes(FrontDoc d, String known) {
    Set<String> out = new LinkedHashSet<>();
    Map<String, String> extras = files.extras();
    if (extras.keySet().stream().noneMatch(p -> STYLE.matcher(p).find())) return out;
    if (utility == null) {
      utility = extras.values().stream().anyMatch(t -> UTILITY.matcher(t).find()) || files.all().stream().filter(p -> p.matches("(?i).*/(?:main|index|app|(?:vite|uno|tailwind|postcss|vue|nuxt|next)\\.config)\\.[mc]?[jt]sx?|.*(?:index|head|header|layout|common|include|top|meta|style|css)[^/]*\\.(?:html?|jspf?)")).anyMatch(p -> UTILITY.matcher(String.valueOf(files.text(p))).find());
    }
    if (utility || UTILITY.matcher(d.text).find()) return out;
    Matcher m = CLASS.matcher(d.page ? d.markup : d.text);
    while (m.find()) for (String c : (m.group(1) != null ? m.group(1) : m.group(2)).trim().split("\\s+")) if (c.matches("[A-Za-z_][\\w-]+") && !LIBRARY.matcher(c).matches() && !out.contains(c) && !FrontCheck.word(known, c) && !styled(d, c)) out.add(c);
    return out;
  }

  private boolean styled(FrontDoc d, String name) {
    Pattern p = Pattern.compile("(?<![\\w-])" + Pattern.quote(name) + "(?![\\w-])");
    Matcher here = p.matcher(d.text);
    // 이 파일의 style 이나 스크립트(선택자)에서도 쓰면 자리 표시로 만든 것이다.
    int n = 0;
    while (here.find()) if (!inClass(d.text, here.start())) n++;
    if (n > 0 || nestedStyle(d.text, name)) return true;
    for (String t : files.extras().values()) if (t.contains(name) && p.matcher(t).find() || nestedStyle(t, name)) return true;
    for (String f : files.withWord(name.contains("-") ? name.substring(name.lastIndexOf('-') + 1) : name)) if (!f.equals(d.path) && p.matcher(files.text(f)).find()) return true;
    return false;
  }

  private static final Pattern HOLED = Pattern.compile("\\.([A-Za-z_][\\w-]*)[#@]\\{");

  /** SCSS 의 .card { &-title · &__title { … } } 로 적은 card-title · card__title, .mt-#{$i} 로 적은 mt-10. */
  private static boolean nestedStyle(String text, String name) {
    if (text.contains("{$") || text.contains("@{")) {
      Matcher m = HOLED.matcher(text);
      while (m.find()) if (name.startsWith(m.group(1))) return true;
    }
    if (!text.contains("&")) return false;
    Matcher m = SUFFIX.matcher(text);
    while (m.find()) if (name.length() > m.group(1).length() && name.endsWith(m.group(1)) && FrontCheck.word(text, name.substring(0, name.length() - m.group(1).length()).split("(?:__|--?)")[0])) return true;
    return false;
  }

  private static final Pattern SUFFIX = Pattern.compile("&([\\w-]+)");

  private static boolean inClass(String text, int at) {
    int quote = Math.max(text.lastIndexOf('"', at - 1), text.lastIndexOf('\'', at - 1));
    return quote > 0 && text.substring(Math.max(0, quote - 12), quote).matches("(?s).*(?:class|className)\\s*=\\s*");
  }
}
