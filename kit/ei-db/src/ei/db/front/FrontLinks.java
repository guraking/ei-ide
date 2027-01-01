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
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 고친 화면 파일이 다른 파일과 어긋난 곳을 찾는다: 없는 파일 · export 하지 않은 이름의 import, 자식이 받지 않는 props 와 emit 하지 않는 이벤트, 못 찾는 컴포넌트,
 * JSP 의 없는 함수, 소스에 없는 다국어 키와 class. 고치기 전에도 그랬던 것과 확실하지 않은 것은 내지 않는다. IntelliJ 클래스를 쓰지 않는다.
 */
public final class FrontLinks {
  private static final String NO_FILE = "없는 파일의 import: ";
  private static final String NO_EXPORT = "그 파일에서 export 하지 않은 이름: ";
  private static final String NO_COMPONENT = "import 하지 않았거나 없는 컴포넌트: ";
  private static final String NO_PROP = "자식 컴포넌트가 받지 않는 props: ";
  private static final String NO_EMIT = "자식 컴포넌트가 emit 하지 않는 이벤트: ";
  private static final String NO_FUNCTION = "프로젝트에 없는 함수: ";
  private static final String NO_KEY = "소스에 없는 다국어 키(지어내지 말고 있는 키나 빈 문자열로): ";
  private static final String NO_CLASS = "CSS 와 다른 화면 어디에도 없는 class: ";
  /** 이 화면이 부르는 API 의 DTO 와 견준 것({@link FieldNames}). */
  public static final String NO_FIELD = "부르는 API 의 DTO 에 없는 필드(쓴 이름 → 비슷한 DTO 필드): ";
  /** 뒤의 것들은 매퍼 XML · 인터페이스 · DTO 끼리 견준 것(MapperLinks)의 머리글이다. */
  private static final List<String> HEADS = List.of(NO_FILE, NO_EXPORT, NO_COMPONENT, NO_PROP, NO_EMIT, NO_FUNCTION,
                                                    "매퍼 인터페이스에 없는 쿼리 id: ", "매퍼 XML 에 없는 쿼리 id: ", "파라미터 타입에 없는 이름: ", "결과 DTO 에 없는 칼럼 · 필드: ", "인터페이스에 없는데 @Override 한 메서드: ");

  /** 알리기만 할 것인가: 스크립트가 찾는 자리 표시로 일부러 붙인 class 일 수 있다. */
  public static boolean soft(String line) { return line.contains(NO_CLASS); }

  /** 찾은 한 줄에서 later(뒤에 할 일)에 이름이나 괄호 안의 파일이 나온 것을 뺀 것. 다 빠지면 null. */
  public static @Nullable String without(String line, String later) {
    int at = line.indexOf(": ");
    if (at < 0 || later.isBlank()) return line;
    List<String> left = new ArrayList<>();
    for (String one : line.substring(at + 2).split(", ")) {
      String name = one.replaceAll("^[<@]+|[> (].*$", "");
      // ./OrderPopup.vue 는 OrderPopup, api.save 는 save.
      String last = name.contains("/") ? file(name) : name.substring(name.lastIndexOf('.') + 1);
      String to = one.endsWith(")") && one.contains("(") ? file(one.substring(one.lastIndexOf('(') + 1, one.length() - 1)) : "";
      boolean edited = !to.isEmpty() && Pattern.compile("(?<![\\w$-])" + Pattern.quote(to) + "(?:/index)?\\.\\w").matcher(later).find();
      if (!edited && !FrontCheck.word(later, last)) left.add(one);
    }
    return left.isEmpty() ? null : line.substring(0, at + 2) + String.join(", ", left);
  }

  /** 찾은 한 줄에 든 이름 수. f(a, b) 처럼 괄호 안의 쉼표는 세지 않는다. */
  public static int count(String line) {
    int out = 1;
    int depth = 0;
    for (int k = line.indexOf(": ") + 1; k < line.length(); k++) {
      char c = line.charAt(k);
      if (c == '(' || c == '[' || c == '{') depth++;
      if (c == ')' || c == ']' || c == '}') depth--;
      if (depth == 0 && line.startsWith(", ", k)) out++;
    }
    return out;
  }

  /** 폴더와 확장자를 뗀 파일 이름. */
  private static String file(String path) { return path.substring(path.lastIndexOf('/') + 1).replaceFirst("\\.\\w+$", ""); }

  /** 이보다 많은 화면이 쓰는 공통 파일을 고쳤으면 쓰는 쪽은 보지 않는다. */
  private static final int MAX_USERS = 30;

  /** 지우라고 한 일이어도 고쳐야 하는 것인가. */
  public static boolean broken(String line) { return line.contains(NO_FIELD) || line.contains(NO_KEY) || line.contains(NO_CLASS) || HEADS.stream().anyMatch(line::contains); }

  /**
   * after 는 고친 · 새로 만든 파일의 경로 → 글, files 는 고치기 전의 소스, said 는 사용자가 한 말(거기 적은 키 · class 는 지어낸 것이 아니다). 결과는 경로 → 찾은 것들(한 줄에 한 가지)이고, 고친 컴포넌트를 쓰는 다른 화면도 들어 있을 수 있다.
   */
  public static Map<String, List<String>> problems(FrontFlow.Files files, Map<String, String> after, String said) { return problems(files, after, after.keySet(), said); }

  /** 이번 답이 고친 mine 과 그것을 쓰는 화면만 본다. after 의 나머지(아직 반영하지 않은 앞의 답)는 이미 있는 소스로 친다. */
  public static Map<String, List<String>> problems(FrontFlow.Files files, Map<String, String> after, Collection<String> mine, String said) {
    Map<String, String> own = new LinkedHashMap<>(after);
    own.keySet().retainAll(mine);
    Map<String, String> drafts = new LinkedHashMap<>(after);
    drafts.keySet().removeAll(mine);
    return compared(drafts.isEmpty() ? files : new Over(files, sources(drafts), extras(files, drafts)), own, said);
  }

  private static Map<String, String> sources(Map<String, String> after) {
    Map<String, String> out = new LinkedHashMap<>(after);
    out.keySet().removeIf(p -> !FrontCheck.reads(p));
    return out;
  }

  /** 같이 고친 메시지 파일 · CSS 에 등록한 것도 있는 것이다. */
  private static Map<String, String> extras(FrontFlow.Files files, Map<String, String> after) {
    Map<String, String> out = new LinkedHashMap<>(files.extras());
    after.forEach((p, t) -> {
      if (MESSAGES.matcher(p).matches() || STYLE.matcher(p).find()) out.put(p, t);
    });
    return out;
  }

  private static Map<String, List<String>> compared(FrontFlow.Files files, Map<String, String> after, String said) {
    Map<String, List<String>> out = new LinkedHashMap<>();
    Map<String, String> changed = sources(after);
    changed.entrySet().removeIf(e -> e.getValue().equals(files.text(e.getKey())));
    if (changed.isEmpty()) return out;
    FrontLinks was = new FrontLinks(files, null, Set.of());
    FrontLinks now = new FrontLinks(new Over(files, changed, extras(files, after)), was, changed.keySet());
    Set<String> look = new LinkedHashSet<>(changed.keySet());
    // 새 파일은 먼저 import 해 둔 화면이 있을 수 있다.
    for (String p : changed.keySet()) look.addAll((files.text(p) != null ? was : now).flow.users(p, MAX_USERS));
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
    @Override public @Nullable String script(String name) { return files.script(name); }
    @Override public void check() { files.check(); }
  }

  private static String parent(String path) { return path.contains("/") ? path.substring(0, path.lastIndexOf('/')) : ""; }

  // ---------------------------------------------------------------- 한 파일만 본 검사의 결과

  /** import 를 저절로 넣는 도구가 주는 이름: Composition API 함수와 Element Plus · Vant 의 것. */
  private static final Pattern AUTO_NAME = Pattern.compile("(?:use|define|El)[A-Z].*|show\\w*(?:Toast|Dialog|Notify|ImagePreview)");
  private static final String AUTO_IMPORT = "unplugin-auto-import";
  private static final String AUTO_DIRS = "dirs";
  private static final Pattern NUXT = Pattern.compile("(?:.*/)?nuxt\\.config\\.[mc]?[jt]s");
  /** 이름 하나를 다른 파일이 어떻게 쓰는지 이만큼까지만 읽어 본다. */
  private static final int MAX_SEEN = 10;

  /** 'vue' · 'vue-router' 의 onMounted · onBeforeRouteLeave 들. */
  private static final Pattern HOOK = Pattern.compile("on[A-Z]\\w*");
  private static final Pattern AUTO_VUE = Pattern.compile("\\bimports\\s*:\\s*\\[[^\\]]*['\"]vue['\"]");

  /** 한 파일만 보고 찾아, 프로젝트가 주는 이름일 수 있는 것인가. */
  public static boolean single(String line) { return line.startsWith(FrontCheck.LOST_IMPORT) || line.startsWith(FrontCheck.UNDECLARED) || line.startsWith(FrontCheck.NO_IMPORT) || line.startsWith(FrontCheck.UNKNOWN) || line.startsWith(FrontCheck.NOT_IN_DATA); }

  /** {@link FrontCheck#problems} 가 path 에서 찾은 lines 에서, 프로젝트가 import 없이 주는 이름(자동 import · 전역 등록 · mixin)을 뺀 것. */
  public static List<String> unsupplied(FrontFlow.Files files, String path, List<String> lines) {
    List<String> out = new ArrayList<>();
    // 태그는 파일을 모두 읽어 세므로 이름마다 새로 만들지 않는다.
    FrontLinks links = new FrontLinks(files, null, Set.of());
    // path 를 모르면 어느 프로젝트의 것인지도 모른다.
    boolean nuxt = NUXT.matcher(path).matches() || links.nuxt.stream().anyMatch(dir -> path.isEmpty() || path.startsWith(dir));
    for (String line : lines) {
      if (!single(line)) {
        out.add(line);
        continue;
      }
      if (nuxt) continue;
      boolean lost = line.startsWith(FrontCheck.LOST_IMPORT);
      boolean script = lost || line.startsWith(FrontCheck.UNDECLARED) || line.startsWith(FrontCheck.NO_IMPORT);
      String head = line.substring(0, line.indexOf(": ") + 2);
      List<String> left = new ArrayList<>();
      for (String name : line.substring(head.length()).split(", ")) if (!(script ? imported(files, path, name, lost) || lost && links.supplied(path, name) : registered(files, path, name))) left.add(name);
      if (!left.isEmpty()) out.add(head + String.join(", ", left));
    }
    return out;
  }

  /** 모듈마다 주는 이름과 컴포넌트가 달라 다 알 수 없는 Nuxt 프로젝트의 폴더들. */
  private static List<String> nuxt(FrontFlow.Files files) { return files.all().stream().filter(p -> NUXT.matcher(p).matches()).map(p -> p.substring(0, p.lastIndexOf('/') + 1)).toList(); }

  /** 스크립트에서 부르는 Element 의 함수. 태그로 등록한다고 쓸 수 있는 것이 아니다. */
  private static final Pattern SERVICE = Pattern.compile("El(?:Message|Notification|Loading)|(?:El)?MessageBox");

  /** import 를 없앤 컴포넌트를 프로젝트가 저절로 등록하는가. path 는 모르면 빈 글이다. */
  private boolean supplied(String path, String name) {
    if (!path.isEmpty() && !path.endsWith(".vue") || !Character.isUpperCase(name.charAt(0)) || SERVICE.matcher(name).matches()) return false;
    FrontDoc d = flow.doc(path);
    return !lost(d == null ? FrontDoc.of(path, "") : d, name, true);
  }

  /** 스크립트에서 import 없이 쓸 수 있는 이름인가. lost 는 지금까지 import 해서 썼는가. */
  private static boolean imported(FrontFlow.Files files, String path, String name, boolean lost) {
    boolean auto = AUTO_NAME.matcher(name).matches();
    // import 하던 이 프로젝트의 useOrder 는 설정에 폴더를 적었을 때만 저절로 들어온다.
    Pattern made = Pattern.compile("\\bexport\\s+(?:default\\s+)?(?:async\\s+)?(?:const|let|function)\\s+" + Pattern.quote(name) + "(?![\\w$])");
    boolean own = auto && lost && files.withWord(name).stream().anyMatch(p -> made.matcher(String.valueOf(files.text(p))).find());
    if (auto || FrontCheck.VUE.contains(name) || HOOK.matcher(name).matches()) for (String p : files.withWord(AUTO_IMPORT)) if (auto ? !own || FrontCheck.word(String.valueOf(files.text(p)), AUTO_DIRS) : AUTO_VUE.matcher(String.valueOf(files.text(p))).find()) return true;
    Pattern global = Pattern.compile("(?m)^[ \\t]*+(?:declare\\s+)?(?:const|let|var|function|type|interface|class|enum|namespace)\\s+" + Pattern.quote(name) + "(?![\\w$])");
    Pattern call = Pattern.compile("(?<![\\w$.])" + Pattern.quote(name) + "\\s*(?:[(<]|\\.\\s*[\\w$]+\\s*\\()");
    // window.Swal = Swal, webpack 의 ProvidePlugin({ _: 'lodash' })
    Pattern given = Pattern.compile("(?<![\\w$.])(?:window|globalThis)\\s*(?:\\.\\s*" + Pattern.quote(name) + "|\\[\\s*['\"]" + Pattern.quote(name) + "['\"]\\s*])\\s*=(?!=)|\\bProvidePlugin\\s*\\(\\s*\\{[^}]*(?<![\\w$.])['\"]?" + Pattern.quote(name) + "['\"]?\\s*:");
    int seen = 0;
    for (String p : files.withWord(name)) {
      String text = p.equals(path) ? null : files.text(p);
      if (text == null) continue;
      files.check();
      if (given.matcher(text).find()) return true;
      if (p.endsWith(".d.ts") ? global.matcher(text).find() : call.matcher(text).find() && seen++ < MAX_SEEN && bare(p, text, name)) return true;
    }
    return false;
  }

  /** 다른 화면 소스가 선언도 import 도 없이 부르는가. JSP 와 거기 붙이는 .js 는 언제나 그런다. */
  private static boolean bare(String path, String text, String name) {
    FrontDoc d = FrontDoc.of(path, text);
    return !FrontCheck.plain(d) && FrontCheck.undeclared(d).contains(name);
  }

  private static final Pattern MIXIN = Pattern.compile("\\.mixin\\(([^)]*)");

  /** 전역 mixin · prototype · globalProperties 로 모든 화면에 준 이름이거나, 다른 화면도 그렇게 쓰는 이름인가. */
  private static boolean registered(FrontFlow.Files files, String path, String name) {
    String n = Pattern.quote(name);
    Pattern set = Pattern.compile("\\b(?:prototype|globalProperties)(?:\\." + n + "|\\[\\s*['\"]" + n + "['\"]\\s*])\\s*=(?!=)|\\b(?:prototype|globalProperties)\\s*,\\s*(?:['\"]" + n + "['\"]|\\{[^}]*(?<![\\w$])" + n + "(?![\\w$]))");
    // const g = app.config.globalProperties; g.fmt = …
    Pattern assigned = Pattern.compile("\\." + n + "\\s*=(?!=)");
    Pattern custom = Pattern.compile("\\bComponentCustomProperties\\b[^}]*(?<![\\w$])" + n + "\\s*\\??\\s*[:(]");
    Pattern call = Pattern.compile("(?<![\\w$.])(?:this\\.)?" + n + "(?![\\w$])(?!\\s*[:=])");
    int seen = 0;
    for (String p : files.withWord(name)) {
      String text = p.equals(path) ? null : files.text(p);
      if (text == null) continue;
      files.check();
      if (set.matcher(text).find() || text.contains("globalProperties") && assigned.matcher(text).find() || custom.matcher(text).find()) return true;
      if (p.endsWith(".vue") && call.matcher(text).find() && seen++ < MAX_SEEN) for (String line : FrontCheck.problems(p, "", text)) {
        if ((line.startsWith(FrontCheck.UNKNOWN) || line.startsWith(FrontCheck.NOT_IN_DATA)) && List.of(line.substring(line.indexOf(": ") + 2).split(", ")).contains(name)) return true;
      }
    }
    FrontFlow flow = new FrontFlow(files, List.of());
    for (String p : files.withWord("mixin")) if (!p.endsWith(".vue")) {
      String text = files.text(p);
      Matcher m = MIXIN.matcher(String.valueOf(text));
      while (m.find()) {
        if (!p.equals(path) && FrontCheck.word(text, name)) return true;
        for (Map.Entry<String, Import> e : flow.doc(p).imports.entrySet()) {
          String to = FrontCheck.word(m.group(1), e.getKey()) ? flow.path(p, e.getValue().spec()) : null;
          if (to != null && FrontCheck.word(files.text(to), name)) return true;
        }
      }
    }
    return false;
  }

  // ---------------------------------------------------------------- 파일 하나

  private final FrontFlow.Files files;
  private final FrontFlow flow;
  /** changed 만 다른, 고치기 전의 것. 없으면 null. */
  private final @Nullable FrontLinks was;
  private final Set<String> changed;
  private final List<String> nuxt;

  private FrontLinks(FrontFlow.Files files, @Nullable FrontLinks was, Set<String> changed) {
    this.files = files;
    this.was = was;
    this.changed = changed;
    this.nuxt = nuxt(files);
    this.flow = new FrontFlow(files, List.of(), was == null ? null : was.flow);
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
    for (Import in : d.reexports.values()) specs.add(in.spec());
    specs.addAll(d.exportAll);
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
      else if (!given(to, in.name(), new HashSet<>())) out.get(NO_EXPORT).add(shown(in));
      else {
        FrontFlow.Target t = flow.exported(to, in.name(), new HashSet<>());
        if (t != null && t.def() != null) members(d, e.getKey(), t.doc(), t.def(), in.spec(), out.get(NO_EXPORT));
      }
    }
    for (Import in : d.reexports.values()) {
      String p = in.name().equals(FrontDoc.ALL) || gone.contains(in.spec()) || !sure(d, in.spec()) ? null : flow.path(d.path, in.spec());
      FrontDoc to = p == null || p.equals(d.path) ? null : flow.doc(p);
      if (to != null && !to.ext.equals("vue") && !given(to, in.name(), new HashSet<>())) out.get(NO_EXPORT).add(shown(in));
    }
  }

  private static String shown(Import in) { return (in.name().equals(FrontDoc.DEFAULT_NAME) ? "export default" : in.name()) + " (" + in.spec() + ")"; }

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
    else if (spec.matches("[@~#]/.+")) {
      at.addAll(files.aliases(d.path, spec));
      int src = d.path.lastIndexOf("/src/");
      if (src >= 0) at.add(d.path.substring(0, src) + "/src/" + spec.substring(2));
      // 설정에 적지 않는 Nuxt 의 ~/ · @/: 다른 import 가 풀린 폴더가 뿌리다.
      if (at.isEmpty() && !spec.startsWith("#")) for (Import in : d.imports.values()) {
        String p = in.spec().matches("[@~]/.+") ? flow.path(d.path, in.spec()) : null;
        int rest = p == null ? -1 : p.lastIndexOf(in.spec().substring(1));
        if (rest >= 0) at.add(p.substring(0, rest) + spec.substring(1));
      }
    }
    else at.addAll(inside(d, spec));
    for (String p : at) if (files.exists(FrontFlow.normal(p))) return false;
    return !at.isEmpty();
  }

  /** @common/x · components/x 처럼 별칭 · baseUrl 로 적은 경로 가운데 이 프로젝트의 폴더를 가리키는 것이 확실한 후보들. */
  private List<String> inside(FrontDoc d, String spec) {
    List<String> out = new ArrayList<>();
    for (String a : files.aliases(d.path, spec)) {
      String p = FrontFlow.normal(a);
      String rest = spec;
      while (!rest.isEmpty() && !p.endsWith("/" + rest)) rest = rest.contains("/") ? rest.substring(rest.indexOf('/') + 1) : "";
      // 통째로 남으면 baseUrl 이 라이브러리 이름에도 만드는 후보라, 첫 폴더가 그 밑에 있어야 한다. 하나도 안 남으면 파일 하나의 별칭이다.
      if (rest.isEmpty() || rest.equals(spec) && !spec.contains("/")) continue;
      String root = p.substring(0, p.length() - rest.length()) + (rest.equals(spec) ? spec.substring(0, spec.indexOf('/') + 1) : "");
      if (files.all().stream().anyMatch(x -> x.startsWith(root))) out.add(p);
    }
    if (out.isEmpty()) return out;
    String library = spec.replaceFirst("^(@[^/]+/[^/]+|[^@/][^/]*).*$", "$1");
    for (String dir = parent(d.path); !dir.isEmpty(); dir = parent(dir)) if (files.exists(dir + "/node_modules/" + library)) return List.of();
    return out;
  }

  /** 이름을 내보내는가. 확실히 아닐 때만 false. */
  private boolean given(FrontDoc d, String name, Set<String> seen) {
    if (!seen.add(d.path)) return false;
    boolean main = name.equals(FrontDoc.DEFAULT_NAME);
    if (common.computeIfAbsent(d.path, p -> COMMON_JS.matcher(d.text).find())) return true;
    if (d.exportNames.containsKey(name) || d.reexports.containsKey(name)) return true;
    if (main) return d.text.contains("export default") || d.text.matches("(?s).*\\bas\\s+default\\b.*");
    boolean told = d.text.contains(name);
    if (told && Pattern.compile("\\bexport\\b(?!\\s+default\\b)[^;{}=(]*?(?<![\\w$])" + Pattern.quote(name) + "(?![\\w$])").matcher(d.text).find()) return true;
    // export const { a, b } = … · export { a, … } · export const a = 1, b = 2
    if (told && Pattern.compile("\\bexport\\s+(?:type\\s+)?(?:(?:const|let|var)\\s*)?[{\\[][^}\\]]*(?<![\\w$])" + Pattern.quote(name) + "(?![\\w$])").matcher(d.text).find()) return true;
    for (Def x : d.defs) if (x.parent == null && x.name.equals(name) && x.kind == Kind.VARIABLE && !d.tok(x.nameTok - 1).name("const") && !d.tok(x.nameTok - 1).name("let") && !d.tok(x.nameTok - 1).name("var")) return true;
    for (String spec : d.exportAll) {
      String p = flow.path(d.path, spec);
      FrontDoc to = p == null ? null : flow.doc(p);
      if (to == null || given(to, name, seen)) return true;
    }
    return false;
  }

  /** 파일 → 내보내는 이름을 다 알 수 없는 CommonJS 모양인가. */
  private final Map<String, Boolean> common = new HashMap<>();
  private static final Pattern COMMON_JS = Pattern.compile("\\bmodule\\.exports\\b|(?<![\\w$.])exports\\.|\\bexport\\s*=|\\bdefine\\s*\\(");

  /** api.order( 처럼 쓴 이름이 그 객체 · 파일에 있는가. def 가 null 이면 파일 전체. */
  private void members(FrontDoc d, String name, FrontDoc to, @Nullable Def def, String spec, Set<String> out) {
    Set<String> keys = new HashSet<>();
    if (def != null) {
      // 펼치거나 만들어 낸 객체는 무엇이 들었는지 알 수 없다.
      if (def.function || def.key != null || !to.tok(def.from).is("{") || to.pair[def.from] < 0) return;
      if (to.pair[def.from] == def.from + 1 || Pattern.compile("\\bassign\\(\\s*" + Pattern.quote(def.name) + "(?![\\w$])|(?<![\\w$.])" + Pattern.quote(def.name) + "\\[").matcher(to.text).find()) return;
      for (int[] one : to.split(def.from + 1, to.pair[def.from], ",")) {
        int k = one[0];
        while (k + 1 < one[1] && (to.tok(k).is("*") || ACCESS.contains(to.tok(k).text()) && !to.tok(k + 1).is(":") && !to.tok(k + 1).is("(") && !to.tok(k + 1).is("<"))) k++;
        if (to.tok(k).is("...") || to.tok(k).is("[")) return;
        keys.add(to.tok(k).text());
      }
      // 만든 뒤에 붙인 것과, 다른 함수에 넘겨 거기서 붙일 수 있는 것.
      for (int k = 0; k < to.toks.size(); k++) {
        if (!to.tok(k).name(def.name) || to.tok(k - 1).is(".")) continue;
        if (to.tok(k + 1).is(".") && to.tok(k + 3).is("=")) keys.add(to.tok(k + 2).text());
        if (to.outer[k] >= 0 && to.tok(to.outer[k]).is("(") && (to.tok(k - 1).is("(") || to.tok(k - 1).is(",")) && (to.tok(k + 1).is(")") || to.tok(k + 1).is(","))) return;
      }
    }
    for (int k = 0; k + 2 < d.toks.size(); k++) {
      if (!d.tok(k).name(name) || d.tok(k - 1).is(".") || d.tok(k - 1).is("?.") || !d.tok(k + 1).is(".") || !d.tok(k + 2).name() || !d.tok(k + 3).is("(")) continue;
      if (d.defs.stream().anyMatch(x -> x.name.equals(name) || x.params.stream().anyMatch(p -> p.name().equals(name) || p.keys().containsKey(name)))) return;
      String m = d.tok(k + 2).text();
      boolean has = def == null ? given(to, m, new HashSet<>()) : keys.contains(m);
      // 중간 파일이 X.open = … 으로 붙인 것.
      FrontDoc by = flow.doc(flow.path(d.path, spec));
      if (!has && !OBJECT.contains(m) && (by == to || !FrontCheck.word(by.text, m))) out.add(name + "." + m + " (" + spec + ")");
    }
  }

  private static final Set<String> ACCESS = Set.of("async", "get", "set");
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

  /** 서버를 부르는 함수를 겹쳐 감싼 것을 이만큼까지 따라간다. */
  private static final int MAX_CALLS = 3;

  private boolean promised(FrontFlow.Target t) { return promised(t, MAX_CALLS); }

  /** async 이거나, Promise 를 돌려준다고 적었거나, 서버를 부른 것을 그대로 돌려주는 함수인가. */
  private boolean promised(FrontFlow.Target t, int depth) {
    FrontDoc d = t.doc();
    Def f = t.def();
    if (f == null || !f.function) return false;
    if (d.tok(f.from).name("async") || d.tok(f.nameTok - 1).name("async") || d.tok(f.nameTok - 1).name("function") && d.tok(f.nameTok - 2).name("async") || typed(d, f)) return true;
    List<int[]> all = FrontFlow.returns(d, f);
    if (all.isEmpty()) return false;
    for (int[] r : all) {
      Tok first = d.tok(r[0]);
      boolean client = SERVER.matcher(first.text()).matches();
      int call = d.tok(r[0] + 1).is(".") && (!client || REQUEST.contains(d.tok(r[0] + 2).text())) ? r[0] + 3 : r[0] + 1;
      if (first.name("new") && PROMISES.contains(d.tok(r[0] + 1).text()) && d.pair[r[1] - 1] == r[0] + 2) continue;
      if (!first.name() || !d.tok(call).is("(") && !d.tok(call).is("<") || !d.tok(r[1] - 1).is(")")) return false;
      if (!client && !server(d, f, first.text(), call > r[0] + 1 ? d.tok(call - 1).text() : "", depth)) return false;
    }
    return true;
  }

  /** f 안에서 부른 name(…) 이나 name.member(…) 가 axios.create(…) 로 만든 것의 호출이거나, 그 자신이 기다려야 하는 함수인가. */
  private boolean server(FrontDoc d, Def f, String name, String member, int depth) {
    if (depth == 0 || f.params.stream().anyMatch(p -> p.name().equals(name) || p.keys().containsKey(name)) || d.defs.stream().anyMatch(x -> x.parent == f && x.name.equals(name))) return false;
    FrontFlow.Target t = flow.exported(d, name, new HashSet<>());
    if (t == null || t.def() == null) return false;
    FrontDoc to = t.doc();
    int from = t.def().from;
    if (SERVER.matcher(to.tok(from).text()).matches() && to.tok(from + 1).is(".") && to.tok(from + 2).name("create")) return member.isEmpty() || REQUEST.contains(member);
    FrontFlow.Target m = member.isEmpty() ? t : flow.member(t, member, 1);
    return m != null && promised(m, depth - 1);
  }

  /** (…): Promise&lt;X&gt; 로 적었는가. Promise&lt;X&gt; | null 은 아니다. */
  private static boolean typed(FrontDoc d, Def f) {
    int open = paren(d, f.from, f.body);
    int k = open < 0 ? -1 : d.pair[open] + 1;
    if (k <= 0 || !d.tok(k).is(":") || !PROMISES.contains(d.tok(k + 1).text()) || !d.tok(k + 2).is("<")) return false;
    int end = past(d, k + 2, f.body);
    return d.tok(end).is("=>") || end == f.body;
  }

  /** at 의 「&lt;…&gt;」 를 지난 자리. 「&lt;」 가 아니면 at. */
  private static int past(FrontDoc d, int at, int to) {
    int depth = 0;
    for (int k = at; k < to; k++) {
      if (d.tok(k).is("<")) depth++;
      if (d.tok(k).is(">")) depth--;
      if (depth == 0) return d.tok(at).is("<") ? k + 1 : at;
      if (d.pair[k] > k) k = d.pair[k];
    }
    return to;
  }

  /** at 에서 시작하는 (타입 파라미터 뒤의) 「(」. 다른 것이면 -1. */
  private static int paren(FrontDoc d, int at, int to) {
    int k = past(d, d.tok(at).name("async") ? at + 1 : at, to);
    return d.tok(k).is("(") && d.pair[k] > k ? k : -1;
  }

  private static final Set<String> PROMISES = Set.of("Promise", "AxiosPromise");
  private static final Set<String> REQUEST = Set.of("get", "post", "put", "delete", "patch", "head", "request", "postForm", "putForm", "patchForm");
  private static final Pattern SERVER = Pattern.compile("(?i)\\$?(?:axios|request|http|https|service|api|ajax|fetch|instance|defHttp|httpClient|apiClient|axiosInstance|requestClient)");

  // ---------------------------------------------------------------- 컴포넌트

  private static final Set<String> BUILT_IN = Set.of("component", "transition", "transitiongroup", "keepalive", "teleport", "suspense", "slot", "template", "routerview", "routerlink", "nuxt", "nuxtlink", "nuxtpage", "nuxtlayout", "clientonly", "fragment", "i18nt", "i18nd", "i18nn");
  /** 받지 않아도 맨 바깥 요소로 넘어가는 HTML 속성. */
  private static final Set<String> NATIVE = Set.of("class", "style", "id", "key", "ref", "is", "slot", "slotscope", "title", "name", "type", "role", "tabindex", "hidden", "disabled", "readonly", "placeholder", "width", "height", "lang", "dir", "for", "href", "src", "alt",
                                                   "target", "rel", "autofocus", "autocomplete", "maxlength", "minlength", "min", "max", "step", "pattern", "required", "checked", "multiple", "accept", "colspan", "rowspan", "draggable", "contenteditable",
                                                   "children", "classname", "dangerouslysetinnerhtml", "bind", "on", "value", "inert", "spellcheck", "inputmode", "enterkeyhint", "translate", "popover", "nonce", "part", "autocapitalize", "accesskey");
  /** 맨 바깥 요소가 이것일 때 거기로 넘어가 쓰이는 속성. */
  private static final Map<String, Set<String>> FALLS = Map.ofEntries(
      Map.entry("button", Set.of("form", "formaction", "formmethod", "formenctype", "formnovalidate", "formtarget", "popovertarget")), Map.entry("a", Set.of("download", "hreflang", "ping", "referrerpolicy")),
      Map.entry("img", Set.of("loading", "decoding", "srcset", "sizes", "border", "align", "usemap", "crossorigin", "referrerpolicy", "fetchpriority")), Map.entry("form", Set.of("action", "method", "enctype", "novalidate", "acceptcharset")),
      Map.entry("table", Set.of("border", "cellspacing", "cellpadding", "align", "summary", "bgcolor", "frame", "rules")), Map.entry("tr", Set.of("align", "valign", "bgcolor")), Map.entry("td", Set.of("align", "valign", "bgcolor", "headers", "nowrap")),
      Map.entry("th", Set.of("align", "valign", "bgcolor", "headers", "nowrap", "scope")), Map.entry("col", Set.of("span", "align")), Map.entry("div", Set.of("align")), Map.entry("p", Set.of("align")), Map.entry("fieldset", Set.of("form")), Map.entry("label", Set.of("form")), Map.entry("ol", Set.of("start", "reversed")),
      Map.entry("video", Set.of("controls", "autoplay", "loop", "muted", "poster", "preload", "playsinline", "crossorigin")), Map.entry("audio", Set.of("controls", "autoplay", "loop", "muted", "preload", "crossorigin")),
      Map.entry("iframe", Set.of("loading", "allow", "allowfullscreen", "frameborder", "scrolling", "sandbox", "srcdoc", "referrerpolicy")), Map.entry("details", Set.of("open")), Map.entry("dialog", Set.of("open")));
  /** 컴포넌트 이름과 같아도 HTML 로 그리는 태그. */
  static final Set<String> HTML = Set.of("a", "abbr", "address", "area", "article", "aside", "audio", "b", "base", "blockquote", "body", "br", "button", "canvas", "caption", "center", "circle", "cite", "code", "col", "colgroup", "data", "datalist", "dd", "defs", "del", "details", "dialog", "div", "dl",
                                                 "dt", "ellipse", "em", "embed", "fieldset", "figcaption", "figure", "filter", "font", "footer", "form", "frame", "g", "h1", "h2", "h3", "h4", "h5", "h6", "head", "header", "hgroup", "hr", "html", "i", "iframe", "image", "img", "input", "ins", "kbd", "label",
                                                 "legend", "li", "line", "link", "main", "map", "mark", "marker", "mask", "menu", "meta", "metadata", "meter", "nav", "noscript", "object", "ol", "optgroup", "option", "output", "p", "param", "path", "pattern", "picture", "polygon", "polyline", "pre", "progress",
                                                 "q", "rect", "s", "samp", "script", "search", "section", "select", "set", "small", "source", "span", "stop", "strong", "style", "sub", "summary", "sup", "svg", "switch", "symbol", "table", "tbody", "td", "text", "textarea", "tfoot", "th", "thead", "time", "title", "tr",
                                                 "track", "tspan", "u", "ul", "use", "var", "video", "view", "wbr");
  private static final Pattern EVENT = Pattern.compile("(?:click|dblclick|contextmenu|wheel|scroll|input|change|focus|blur|focusin|focusout|submit|reset|load|error|resize|select|invalid|(?:mouse|key|touch|pointer|drag|animation|transition|composition)\\w*|drop|copy|cut|paste)");

  /** 값을 넣는 요소만 내는 이벤트. 안에서 올라와 부모의 @ 에 잡힌다. */
  private static final Set<String> VALUE_EVENTS = Set.of("change", "input");

  /** 태그 t 안(슬롯에 넣는 것)에 값을 넣는 요소가 있거나, 있는지 모르는가. */
  private static boolean typed(FrontDoc d, Tag t) {
    for (Tag in : d.deep) if (in.from() > t.from() && in.end() <= t.end() && !in.name().isEmpty() && (INPUTS.contains(in.name()) || !HTML.contains(in.name()) && !FrontFlow.flat(in.name()).equals("template"))) return true;
    return false;
  }

  /** 컴포넌트 c 가 값을 넣는 요소를 그리거나, 그리는지 모르는가. */
  private boolean typed(FrontDoc c, int depth) {
    for (Tag in : c.deep) {
      String n = in.name();
      if (INPUTS.contains(n) || in.attr("contenteditable") != null || in.attr(":contenteditable") != null || in.attr("v-html") != null) return true;
      if (n.isEmpty() || HTML.contains(n) || Set.of("template", "slot", "transition", "transitiongroup", "keepalive").contains(FrontFlow.flat(n))) continue;
      FrontDoc kid = depth == 0 || BUILT_IN.contains(FrontFlow.flat(n)) ? null : certain(c, n);
      if (kid == null || !kid.ext.equals("vue") || typed(kid, depth - 1)) return true;
    }
    return c.text.contains("dispatchEvent");
  }

  /** 받는 것을 아는 자식 컴포넌트. props · emits 가 null 이면 다 알 수 없는 것이다. types 는 React 에서 props 의 타입을 적은 글이다. */
  private record Kid(FrontDoc doc, @Nullable Set<String> props, @Nullable Set<String> emits, String types) {}

  private void tags(FrontDoc d, Map<String, Set<String>> out) {
    boolean vue = d.ext.equals("vue");
    if (!vue && d.page) return;
    Set<String> imported = flats(d.imports.keySet());
    // 한 파일에서 태그 이름의 뜻은 하나다.
    Map<String, Boolean> absent = new HashMap<>();
    Map<String, Optional<Kid>> kids = new HashMap<>();
    for (Tag t : d.deep) {
      boolean named = !t.name().isEmpty() && Character.isUpperCase(t.name().charAt(0));
      if (t.name().contains(".") || t.name().contains(":") || !named && !(vue && (t.name().contains("-") || !HTML.contains(t.name()) && imported.contains(FrontFlow.flat(t.name())))) || BUILT_IN.contains(FrontFlow.flat(t.name()))) continue;
      if (vue && absent.computeIfAbsent(t.name(), n -> !own(d, n) && lost(d, n, false))) {
        out.get(NO_COMPONENT).add("<" + t.name() + ">");
        continue;
      }
      Kid kid = kids.computeIfAbsent(t.name(), n -> Optional.ofNullable(vue ? kid(d, n) : react(d, n))).orElse(null);
      if (kid == null) continue;
      FrontDoc c = kid.doc;
      Set<String> props = kid.props;
      Set<String> emits = kid.emits;
      String file = c.path.substring(c.path.lastIndexOf('/') + 1);
      if (!vue) {
        // Emotion 은 css 를 className 으로 바꿔 넘긴다.
        for (Attr a : t.attrs()) if (!a.name().equals("key") && !a.name().equals("ref") && !(a.name().equals("css") && props.contains("className")) && !a.name().contains("-") && !props.contains(a.name()) && !listed(kid.types, a.name())) out.get(NO_PROP).add(a.name() + " (" + file + ")");
        continue;
      }
      for (Attr a : t.attrs()) {
        String n = a.name().replaceFirst("^v-bind:", ":").replaceFirst("^v-on:", "@");
        String bare = n.replaceFirst("^[:@]", "").replaceFirst("\\..*", "");
        if (n.startsWith("#") || bare.startsWith("[") || n.contains(".native") || bare.matches("(?i)(?:data|aria)-.*")) continue;
        if (n.startsWith("@")) {
          if (emits != null && (!EVENT.matcher(bare).matches() || VALUE_EVENTS.contains(bare) && !typed(d, t) && !typed(c, MAX_WRAPS)) && !bare.startsWith("hook:") && !bare.startsWith("vue:") && !bare.startsWith("vnode-") && !emits.contains(FrontFlow.flat(bare)) && (props == null || !props.contains("on" + FrontFlow.flat(bare)))) out.get(NO_EMIT).add("@" + bare + " (" + file + ")");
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

  /** 쓰지 않아도 타입 · propTypes 에 적었으면 받는 것이다: size?: · size(): · Pick&lt;P, 'size'&gt; */
  private static boolean listed(String types, String name) {
    String n = Pattern.quote(name);
    return types.contains(name) && Pattern.compile("(?<![\\w$])" + n + "\\s*\\??\\s*:|['\"]" + n + "['\"]|(?<![\\w$.])" + n + "\\s*\\??\\s*\\([^()]*\\)\\s*:").matcher(types).find();
  }

  private @Nullable Kid kid(FrontDoc d, String tag) { return kid(d, tag, MAX_WRAPS); }

  /** 견줄 수 있는 Vue 자식. 어느 파일인지, 무엇을 받는지 확실하지 않으면 null. 맨 바깥이 다른 컴포넌트면 그것이 받는 것도 받는다. */
  private @Nullable Kid kid(FrontDoc d, String tag, int depth) {
    files.check();
    FrontDoc c = certain(d, tag);
    List<String> roots = c == null || !c.ext.equals("vue") || FrontParts.passes(c) ? List.of() : roots(c);
    if (roots.isEmpty()) return null;
    Set<String> props = flats(FrontParts.props(c));
    Set<String> emits = flats(FrontParts.emits(c));
    for (String root : roots) {
      // Teleport 는 받은 속성도 이벤트도 안쪽으로 넘기지 않는다.
      boolean html = HTML.contains(root) && !INPUTS.contains(root) || FrontFlow.flat(root).equals("teleport") && !two() && !own(c, root);
      Kid in = html || depth == 0 || BUILT_IN.contains(FrontFlow.flat(root)) || HTML.contains(root) ? null : kid(c, root, depth - 1);
      props = root.equals("svg") ? null : both(props, html ? FALLS.getOrDefault(root, Set.of()) : in == null ? null : in.props);
      if (!html && !two()) emits = both(emits, in == null ? null : in.emits);
    }
    return props == null && emits == null ? null : new Kid(c, props, emits, "");
  }

  /** 둘을 더한 것. 하나라도 모르면 null. */
  private static @Nullable Set<String> both(@Nullable Set<String> a, @Nullable Set<String> b) {
    if (a == null || b == null) return null;
    Set<String> out = new HashSet<>(a);
    out.addAll(b);
    return out;
  }

  private static final Pattern NEW_VUE = Pattern.compile("\\bnew\\s+Vue\\s*\\(");
  private Boolean two;

  /** Vue 2 만 쓰는 프로젝트인가. Vue 2 는 알리지 않은 이벤트를 안쪽으로 넘기지 않는다. */
  private boolean two() {
    if (two == null) two = files.withWord("createApp").isEmpty() && files.withWord("Vue").stream().anyMatch(p -> NEW_VUE.matcher(String.valueOf(files.text(p))).find());
    return two;
  }

  private static final Pattern LAZY = Pattern.compile("(?<![\\w$-])([\\w$-]++)['\"]?\\s*[:=]\\s*(?:defineAsyncComponent\\(\\s*)?\\(\\)\\s*=>\\s*import\\(\\s*(?:/\\*[^*]*\\*/\\s*)?['\"]([^'\"]+)['\"]\\s*\\)");

  private static final Pattern RENAMED = Pattern.compile("(?<![\\w$-])([\\w$-]++)['\"]?\\s*:\\s*([A-Z][\\w$]*+)(?=\\s*[,}])");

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
    m = RENAMED.matcher(script);
    while (m.find()) if (FrontFlow.flat(m.group(1)).equals(flat) && d.imports.containsKey(m.group(2))) return flow.component(d, m.group(2));
    if (own(d, tag)) return null;
    String registered = flow.registered(d.path, tag);
    if (registered != null) return flow.doc(registered);
    // 저절로 등록되는 프로젝트: 그 이름의 파일이 하나뿐이고, 다른 화면이 import 해서 쓰지 않는다.
    String name = FrontFlow.pascal(tag);
    if (flow.named(name + ".vue").isEmpty()) return library(d, prefixed(tag)) ? null : foldered(d, tag);
    if (flow.named(name + ".vue").size() != 1) return null;
    Pattern imported = Pattern.compile("/" + Pattern.quote(name) + "(?:\\.vue)?['\"]");
    for (String p : files.withWord(name)) if (imported.matcher(files.text(p)).find()) return null;
    return flow.component(d, tag);
  }

  /** components 폴더부터의 이름(붙임 꼴) → 파일들. */
  private Map<String, List<String>> folders;

  private List<String> foldered(String tag) {
    if (folders == null) {
      folders = new HashMap<>();
      for (String p : files.all()) {
        int at = p.endsWith(".vue") ? p.lastIndexOf(COMPONENTS) : -1;
        if (at >= 0) folders.computeIfAbsent(FrontFlow.flat(p.substring(at + COMPONENTS.length()).replaceFirst("(?:/index)?(?:\\.(?:client|server|global))?\\.vue$", "").replace("/", "")), k -> new ArrayList<>()).add(p);
      }
    }
    return folders.getOrDefault(FrontFlow.flat(tag.replaceFirst("^Lazy(?=[A-Z])", "")), List.of());
  }

  private static final String COMPONENTS = "/components/";
  /** components 폴더의 것을 저절로 등록하는 도구. */
  private static final String AUTO_COMPONENTS = "unplugin-vue-components";

  /** Nuxt: components/order/Popup.vue 는 &lt;OrderPopup&gt;, 앞에 Lazy 를 붙여도 된다. 앱이 여럿이면 가까운 쪽의 것이고, 어느 것인지 모르면 null. */
  private @Nullable FrontDoc foldered(FrontDoc d, String tag) {
    String best = null;
    int most = -1;
    for (String p : foldered(tag)) {
      int n = FrontFlow.common(p, d.path);
      if (n >= most) best = n == most ? null : p;
      most = Math.max(most, n);
    }
    return best == null ? null : flow.doc(best);
  }

  /** 네이티브 속성 · 이벤트를 다 받는 입력 요소. */
  private static final Set<String> INPUTS = Set.of("input", "textarea", "select");

  /** 화면의 맨 바깥 태그. v-if · v-else 로 나뉘면 여럿이다. 받지 않은 속성과 이벤트가 거기로 넘어간다. */
  private static List<String> roots(FrontDoc c) {
    List<String> out = new ArrayList<>();
    int end = 0;
    boolean branch = true;
    for (Tag t : c.tags) {
      if (t.name().isEmpty() || t.from() < end) continue;
      branch |= t.attr("v-else") != null || t.attr("v-else-if") != null;
      if (t.name().equals("template")) continue;
      if (!branch) break;
      branch = false;
      out.add(t.name());
      end = t.end();
    }
    return out;
  }

  private static @Nullable Set<String> flats(@Nullable Set<String> names) {
    if (names == null) return null;
    Set<String> out = new HashSet<>();
    for (String n : names) out.add(FrontFlow.flat(n));
    return out;
  }

  /** React 자식: 받는 것을 { rows, onSelect } 로 모두 적었거나 props.rows 로만 쓰는 컴포넌트. 아니면 null. */
  private @Nullable Kid react(FrontDoc d, String tag) {
    files.check();
    Import in = d.imports.get(tag);
    FrontDoc c = d;
    Def f = null;
    if (in != null) {
      String p = flow.path(d.path, in.spec());
      FrontFlow.Target to = p == null || flow.doc(p) == null ? null : flow.exported(flow.doc(p), in.name(), new HashSet<>());
      if (to == null || to.def() == null) return null;
      c = to.doc();
      f = to.def();
    }
    else for (Def x : d.defs) if (x.parent == null && x.name.equals(tag)) f = x;
    return f == null ? null : taken(c, f);
  }

  private static final Pattern DECLARED = Pattern.compile("\\b(?:propTypes|defaultProps)\\b");
  private static final Set<String> WRAPPERS = Set.of("memo", "forwardRef");
  /** memo(forwardRef(Modal)) 처럼 겹쳐 감싼 것을 이만큼까지 푼다. */
  private static final int MAX_WRAPS = 4;

  /** React 컴포넌트 f 가 받는 것. 나머지를 다 받거나(...rest) 통째로 넘기거나 타입을 읽을 수 없으면 null. */
  private @Nullable Kid taken(FrontDoc c, Def f) {
    int head = f.nameTok;
    int at = f.from;
    int to = f.to;
    boolean function = f.function;
    for (int n = 0; !function && n < MAX_WRAPS; n++) {
      if (c.tok(at).name("React") && c.tok(at + 1).is(".")) at += 2;
      int open = WRAPPERS.contains(c.tok(at).text()) ? paren(c, at + 1, to) : -1;
      if (open >= 0) {
        at = open + 1;
        to = c.pair[open];
        function = c.tok(at).name("function") || c.arrow(at, to) > 0;
        continue;
      }
      // memo(Modal)
      Def inner = null;
      for (Def x : c.defs) if (x.parent == null && x != f && c.tok(at).name(x.name) && (at + 1 == to || c.tok(at + 1).is(","))) inner = x;
      if (inner == null) return null;
      head = inner.nameTok;
      at = inner.from;
      to = inner.to;
      function = inner.function;
    }
    if (!function) return null;
    if (c.tok(at).name("function")) at += c.tok(at + 1).name() ? 2 : 1;
    boolean bare = c.tok(at).name() && c.tok(at + 1).is("=>");
    int open = bare ? at : paren(c, at, to);
    if (open < 0) return null;
    int first = bare ? at : open + 1;
    int close = bare ? at + 1 : c.pair[open];
    Set<String> props = c.tok(first).is("{") && c.pair[first] > first ? fields(c, first) : c.tok(first).name() ? used(c, c.tok(first).text(), close + 1, to) : null;
    // 어디에도 없는 타입은 전역으로 선언한 것이라 무엇을 받는지 알 수 없다.
    int type = (c.tok(first).is("{") ? c.pair[first] : first) + 2;
    boolean known = !c.tok(type - 1).is(":") || !c.tok(type).name() || c.imports.containsKey(c.tok(type).text()) || STANDARD.contains(c.tok(type).text()) || Pattern.compile("\\b(?:type|interface|class)\\s+" + Pattern.quote(c.tok(type).text()) + "(?![\\w$])").matcher(c.text).find();
    StringBuilder types = new StringBuilder();
    if (props == null || !known || c.ext.equals("tsx") && !types(c, head, close, types, new HashSet<>())) return null;
    return new Kid(c, props, null, c.ext.equals("tsx") || DECLARED.matcher(c.text).find() ? types.append(c.text).toString() : "");
  }

  /** 선언하지 않아도 있는 타입. */
  private static final Set<String> STANDARD = Set.of("React", "Readonly", "Partial", "Required", "Pick", "Omit", "Record", "any");
  /** HTML 요소가 받는 것을 다 받는 React 의 타입. */
  private static final Pattern ELEMENT_PROPS = Pattern.compile("(?:\\w*HTML|SVG|DOM|Aria)(?:Attributes|Props)|ComponentProps(?:With\\w+)?|IntrinsicElements");

  /** from~to 에 적은 타입 가운데 다른 파일에서 가져온 것의 글을 out 에 모은다. 읽을 수 없는 타입이면 false. */
  private boolean types(FrontDoc c, int from, int to, StringBuilder out, Set<String> seen) {
    for (int k = from; k < to; k++) {
      Tok t = c.tok(k);
      if (t.is("{") && c.pair[k] > k) k = c.pair[k];
      if (!t.name() || !Character.isUpperCase(t.text().charAt(0)) || !seen.add(t.text())) continue;
      Import in = c.imports.get(t.text());
      if ((in == null || in.spec().equals("react")) && ELEMENT_PROPS.matcher(t.text()).matches()) return false;
      if (in != null && !in.spec().equals("react")) {
        String p = flow.path(c.path, in.spec());
        FrontDoc of = p == null ? null : flow.doc(p);
        if (of == null || !Pattern.compile("\\b(?:type|interface)\\s+" + Pattern.quote(in.name()) + "(?![\\w$])").matcher(of.text).find()) return false;
        out.append(of.text).append('\n');
      }
      // type Props = Base & { … } · interface Props extends Base { … }
      if (in == null) for (int x = 0; x < c.toks.size(); x++) {
        if (!c.tok(x).name("interface") && !c.tok(x).name("type") || !c.tok(x + 1).name(t.text())) continue;
        int end = x + 2;
        while (end < c.toks.size() && !c.tok(end).is(c.tok(x).name("type") ? "=" : "{") && !c.tok(end).is(";")) end++;
        if (!types(c, x + 2, c.tok(end).is("=") ? c.exprEnd(end + 1, c.toks.size()) : end, out, seen)) return false;
      }
    }
    return true;
  }

  /** { rows, order: { id }, 'aria-label': label } 가 꺼내는 이름들. 나머지(...rest)도 받으면 null. */
  private static @Nullable Set<String> fields(FrontDoc c, int open) {
    Set<String> out = new HashSet<>();
    for (int[] one : c.split(open + 1, c.pair[open], ",")) {
      Tok t = c.tok(one[0]);
      if (!t.name() && t.type() != Type.STRING) return null;
      out.add(t.text());
    }
    return out;
  }

  /** 본문 from~to 에서 props.x 와 { x } = props 로 꺼내는 이름들. 다른 데 쓰면(넘기기 · 펼치기) null. */
  private static @Nullable Set<String> used(FrontDoc c, String props, int from, int to) {
    Set<String> out = new HashSet<>();
    Pattern part = Pattern.compile("(?<![\\w$.])" + Pattern.quote(props) + "(?![\\w$])(?:\\??\\.(\\w+))?");
    for (int k = from; k < to; k++) {
      Tok t = c.tok(k);
      if (t.type() == Type.TEMPLATE) {
        Matcher m = part.matcher(t.text());
        while (m.find()) if (m.group(1) == null) return null;
        else out.add(m.group(1));
      }
      if (!t.name(props) || c.tok(k - 1).is(".") || c.tok(k - 1).is("?.")) continue;
      if ((c.tok(k + 1).is(".") || c.tok(k + 1).is("?.")) && c.tok(k + 2).name()) out.add(c.tok(k + 2).text());
      else {
        int open = c.tok(k - 1).is("=") && c.tok(k - 2).is("}") ? c.pair[k - 2] : -1;
        Set<String> some = open < 0 ? null : fields(c, open);
        if (some == null) return null;
        out.addAll(some);
      }
    }
    return out.isEmpty() ? null : out;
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

  /** import 없이 쓴 태그들: 태그(el-table 꼴, 대문자로 썼으면 쓴 그대로도) → 그렇게 쓴 파일 수. */
  private Map<String, Integer> free;

  private Map<String, Integer> free() {
    if (free != null) return free;
    free = new HashMap<>();
    if (was == null) for (String p : files.all()) count(p, files.text(p), 1);
    else {
      free.putAll(was.free());
      for (String p : changed) {
        count(p, was.files.text(p), -1);
        count(p, files.text(p), 1);
      }
    }
    return free;
  }

  private void count(String path, @Nullable String text, int n) {
    if (text == null || !path.endsWith(".vue")) return;
    files.check();
    Set<String> mine = new HashSet<>();
    Matcher m = LOCAL.matcher(text);
    while (m.find()) for (int g = 1; g <= m.groupCount(); g++) if (m.group(g) != null) for (String x : m.group(g).split("[^\\w$-]+")) mine.add(FrontFlow.flat(x));
    Set<String> used = new HashSet<>();
    m = TAG.matcher(text);
    while (m.find()) if (!mine.contains(FrontFlow.flat(m.group(1)))) {
      used.add(prefixed(m.group(1)));
      if (Character.isUpperCase(m.group(1).charAt(0))) used.add(m.group(1));
    }
    for (String u : used) free.merge(u, n, (a, b) -> a + b == 0 ? null : a + b);
  }

  private static final Pattern TAG = Pattern.compile("<([A-Z][\\w]*|[a-z][\\w]*-[\\w-]+)(?=[\\s/>])");
  private static final Pattern LOCAL = Pattern.compile("\\bimport\\s+(?:\\w+\\s*,\\s*)?([\\w$]+|\\{[^}]*})\\s*(?:,\\s*\\{([^}]*)})?\\s*from\\b|(?<![\\w$])([\\w$]++)\\s*=\\s*(?:defineAsyncComponent|\\(\\)\\s*=>\\s*import)|(?<![\\w$'\"-])([\\w$'\"-]++)\\s*:\\s*(?:\\(\\)\\s*=>\\s*import|defineAsyncComponent)");

  /** 이 태그가 전역 컴포넌트도, 쓰는 UI 라이브러리의 것도 아닌가. imported 는 d 가 지금까지 import 해서 썼는가. */
  private boolean lost(FrontDoc d, String tag, boolean imported) {
    if (nuxt.stream().anyMatch(d.path::startsWith)) return false;
    String key = prefixed(tag);
    if (!imported) for (String p : foldered(tag)) if (!p.endsWith(COMPONENTS + FrontFlow.pascal(tag) + ".vue")) return false;
    // 이 태그를 이 파일만 import 없이 쓴다면 새로 쓴 것이다.
    if (free().getOrDefault(key, 0) > (imported ? 0 : 1)) return false;
    FrontDoc file = flow.component(d, tag);
    boolean local = file != null;
    if (local && file.path.contains(COMPONENTS) && !files.withWord(AUTO_COMPONENTS).isEmpty()) return false;
    // import DataTables from 'vue-data-tables'; Vue.use(DataTables) · components.d.ts 에 적은 것
    for (String p : files.withWord(FrontFlow.pascal(tag))) if (!p.equals(d.path) && (!local && !imported || p.endsWith(".d.ts"))) return false;
    if (!local && (library(d, key) || plugged(key)) || global(tag)) return false;
    // 폴더나 라이브러리의 컴포넌트를 모두 전역으로 등록하는 프로젝트. 아이콘만 등록했으면 import 해서 쓰던 화면은 거기 들지 않는다.
    for (String p : files.withWord("component")) {
      Matcher m = REGISTERS.matcher(String.valueOf(files.text(p)));
      if (m.find() && (goes(flow.doc(p)) ? !imported || m.find() : local)) return false;
    }
    // import 를 저절로 넣는 프로젝트.
    if (local) for (String other : free().keySet()) if (Character.isLowerCase(other.charAt(0)) && !other.equals(key) && flow.registered(d.path, other) == null && flow.component(d, other) != null) return false;
    return local || !unprefixed(d, tag);
  }

  /** 라이브러리에서 통째로 가져온 객체를 도는가: for (const [key, icon] of Object.entries(Icons)) · for (const key in Icons) · Object.keys(Icons).forEach */
  private boolean goes(FrontDoc d) {
    for (Map.Entry<String, Import> e : d.imports.entrySet()) {
      String spec = e.getValue().spec();
      if (!spec.startsWith(".") && flow.path(d.path, spec) == null && Pattern.compile("(?:\\bObject\\.(?:entries|keys|values)\\(\\s*|\\bin\\s+)" + Pattern.quote(e.getKey()) + "(?![\\w$])").matcher(d.text).find()) return true;
    }
    return false;
  }

  /** app.component('이름', …) 로 등록했는가. */
  private boolean global(String tag) {
    String key = prefixed(tag);
    Pattern p = Pattern.compile("(?i)\\.component\\(\\s*['\"](?:" + Pattern.quote(tag) + "|" + Pattern.quote(key) + "|" + Pattern.quote(key.replace("-", "")) + ")['\"]");
    return files.withWord("component").stream().anyMatch(f -> p.matcher(String.valueOf(files.text(f))).find());
  }

  private static final Pattern USE = Pattern.compile("\\.use\\(\\s*([A-Za-z_$][\\w$]*)");
  /** 이보다 짧은 머리는 el- · van- 처럼 라이브러리가 붙인 것이다. */
  private static final int MIN_WORD = 4;
  /** app.use(X) 로 넣은 라이브러리들의 패키지 이름(붙임 꼴). */
  private Set<String> plugins;

  /** app.use 로 넣은 라이브러리의 것인가: vue-awesome-swiper 의 &lt;swiper-slide&gt;. */
  private boolean plugged(String key) {
    if (plugins == null) {
      plugins = new HashSet<>();
      for (String p : files.withWord("use")) {
        Matcher m = USE.matcher(String.valueOf(files.text(p)));
        while (m.find()) {
          Import in = flow.doc(p).imports.get(m.group(1));
          if (in != null && flow.path(p, in.spec()) == null) plugins.add(FrontFlow.flat(in.spec().replace("@", "")));
        }
      }
    }
    String head = key.replaceFirst("^vue-", "").replaceFirst("-.*", "");
    // 짧은 머리는 패키지 이름의 앞이다: element-ui 의 el, v-calendar 의 vc
    return plugins.stream().anyMatch(p -> head.length() < MIN_WORD ? p.startsWith(head) : p.contains(head));
  }

  /** &lt;DataTable&gt; · &lt;Column&gt; 처럼 머리가 없는 라이브러리(PrimeVue · iView)의 태그를 고치기 전부터 둘 넘게 import 없이 쓰는 프로젝트인가. */
  private boolean unprefixed(FrontDoc d, String tag) {
    Set<String> heads = new HashSet<>();
    for (String other : (was == null ? this : was).free().keySet()) {
      if (!Character.isUpperCase(other.charAt(0)) || prefixed(other).equals(prefixed(tag)) || BUILT_IN.contains(FrontFlow.flat(other))) continue;
      String key = prefixed(other);
      String head = key.replaceFirst("-.*", "");
      if ((head.equals(key) || head.length() >= MIN_WORD) && !heads.contains(head) && foldered(other).isEmpty() && flow.component(d, other) == null && !global(other)) heads.add(head);
      if (heads.size() > 1) return true;
    }
    return false;
  }

  /** el- · a- 처럼 앞이 같은 태그를 import 없이 쓰는 프로젝트면 그 라이브러리의 것이다. */
  private boolean library(FrontDoc d, String key) {
    String head = key.substring(0, key.indexOf('-') + 1);
    if (!head.isEmpty()) for (String other : free().keySet()) if (!other.equals(key) && other.startsWith(head) && foldered(other).isEmpty() && flow.component(d, other) == null) return true;
    return false;
  }

  private static final Pattern REGISTERS = Pattern.compile("\\.component\\(\\s*(?!['\"])");

  /** ElTable · el-table → el-table, VDialog → v-dialog */
  private static String prefixed(String tag) { return tag.replaceAll("(?<=[a-z0-9])(?=[A-Z])|(?<=^[A-Z])(?=[A-Z][a-z])", "-").toLowerCase(Locale.ROOT); }

  // ---------------------------------------------------------------- JSP · HTML

  private static final Pattern CALLED = Pattern.compile("(?<![\\w$.])([A-Za-z_$][\\w$]*)\\s*\\(");
  private static final Set<String> WORDS = Set.of("if", "for", "while", "switch", "return", "function", "typeof", "void", "new", "catch", "alert", "confirm", "prompt", "open", "close", "print", "setTimeout", "setInterval", "parseInt", "parseFloat", "isNaN", "Number", "String", "Date", "encodeURIComponent",
                                                   "decodeURIComponent", "encodeURI", "escape", "unescape", "eval", "submit", "focus", "blur", "scrollTo", "getComputedStyle", "event", "Boolean", "Array", "Object", "url", "jQuery");

  private void functions(FrontDoc d, Set<String> out) {
    Set<String> used = FrontCheck.undeclared(d);
    used.removeIf(n -> n.toUpperCase(Locale.ROOT).equals(n));
    for (Tag t : d.tags) for (Attr a : t.attrs()) {
      if (!FrontCheck.handler(a)) continue;
      Matcher m = CALLED.matcher(a.value().replaceAll("'[^']*'|\"[^\"]*\"", "''"));
      while (m.find()) used.add(m.group(1));
    }
    used.removeIf(n -> n.startsWith("$") || WORDS.contains(n) || FrontCheck.GLOBAL.contains(n) || d.includes.stream().anyMatch(i -> i.toLowerCase(Locale.ROOT).contains(n.toLowerCase(Locale.ROOT))) || d.defs.stream().anyMatch(x -> x.name.equals(n)) || d.text.matches("(?s).*\\bfunction\\s+" + Pattern.quote(n) + "\\b.*"));
    // 다른 파일에 이름이 있으면 그 파일이 만든 것이거나 라이브러리의 것이다.
    used.removeIf(n -> files.withWord(n).stream().anyMatch(p -> !p.equals(d.path)));
    if (used.isEmpty()) return;
    for (String file : flow.unread(d)) {
      if (ON_JQUERY.matcher(file).matches()) continue;
      // 인터넷이나 다른 서버에서 읽는 라이브러리의 이름은 알 수 없다.
      String text = files.script(file);
      if (text == null) return;
      used.removeIf(n -> FrontCheck.word(text, n));
    }
    out.addAll(used);
  }

  /** 전역 함수를 만들지 않고 $ 에 붙는 것. */
  private static final Pattern ON_JQUERY = Pattern.compile("(?i)(?:jquery|bootstrap)[\\w.-]*");

  // ---------------------------------------------------------------- 다국어 키

  /** 글자를 이어 만드는 키와, 없을 때 보일 글을 같이 적은 키는 뺀다. */
  private static final Pattern KEY = Pattern.compile("(?<![\\w$])(?:\\$?tc?|i18n(?:\\.global)?\\.tc?|formatMessage)\\(\\s*(?:\\{\\s*id\\s*:\\s*)?['\"]([\\w-]+(?:[.:/][\\w-]+)+)['\"](?!\\s*\\+|\\s*,\\s*['\"`]|\\s*,[^;]{0,300}?\\bdefault(?:Value|Message)\\w*\\s*:)|<(?:spring:message|s:message)\\b(?![^>]*\\btext\\s*=)[^>]*?\\bcode\\s*=\\s*[\"']([\\w.-]+)[\"']|<fmt:message\\b[^>]*?\\bkey\\s*=\\s*[\"']([\\w.-]+)[\"']|\\bi18nKey\\s*=\\s*[\"']([\\w.:-]+)[\"'](?![^>]*\\bdefaults\\s*=)(?=[^>]*/>)");
  private static final Pattern MESSAGES = Pattern.compile("(?i).*\\.(?:json|ya?ml|properties)");

  private static final Pattern LOCALES = Pattern.compile("(?i).*(?:locale|lang|i18n|message|nls|translation).*");
  /** 새 파일의 이웃 가운데 몇 개로 이 프로젝트의 키를 소스에서 찾을 수 있는지 보는가. */
  private static final int SAMPLES = 10;

  /** d 에 새로 쓴, 소스에 없는 키들. 전부터 쓰는 키도 소스에서 못 찾는 프로젝트(DB · 서버의 메시지)면 빈 것. */
  private Set<String> newKeys(FrontDoc d, @Nullable FrontDoc was) {
    Set<String> out = keys(d);
    if (was != null) out.removeIf(k -> written(was.text, k));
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
  private static final Pattern INNER = Pattern.compile("(?s)<i18n\\b[^>]*>(.*?)</i18n>|\\bmessages\\s*:.*");
  private Map<String, String> locales;
  private Keys shared;
  private final Map<String, Keys> inner = new HashMap<>();

  /** 메시지 파일에 있는 키인가. */
  private boolean messaged(FrontDoc d, String key) {
    if (locales == null) {
      locales = new LinkedHashMap<>();
      files.extras().forEach((p, t) -> {
        if (MESSAGES.matcher(p).matches()) locales.put(p, t);
      });
      // 메시지를 export default { order: { title: … } } 로 적은 파일.
      for (String p : files.all()) if (p.matches("(?i).*\\.[mc]?[jt]s") && LOCALES.matcher(p).matches()) locales.put(p, files.text(p));
      shared = new Keys();
      locales.forEach((p, t) -> {
        files.check();
        if (t != null) shared.read(p, t);
      });
    }
    for (String t : locales.values()) {
      files.check();
      if (t != null && written(t, key)) return true;
    }
    Keys own = inner.computeIfAbsent(d.path, p -> {
      Keys out = new Keys();
      Matcher m = INNER.matcher(d.text);
      while (m.find()) out.read(m.group(1) != null && !m.group(1).stripLeading().startsWith("{") ? "a.yml" : "a.ts", m.group(1) != null ? m.group(1) : m.group());
      return out;
    });
    return shared.has(key) || own.has(key);
  }

  /** 키를 통째로 적었는가. 더 긴 이름의 앞부분은 아니다. order.count 는 order.count_one 으로 적는다. */
  private static boolean written(String text, String key) { return text.contains(key) && Pattern.compile("(?<![\\w-])" + Pattern.quote(key) + "(?:_\\w+)?(?![\\w-])").matcher(text).find(); }

  /** 메시지 파일들이 가진 키. 파일이 어떤 이름 아래에 들어가는지는 다 알 수 없어, 앞 마디가 더 있는 것은 있는 키로 본다. */
  private static final class Keys {
    private static final Pattern YAML = Pattern.compile("(?m)^([ \\t]*(?:- +)?)(?:\"([^\"\\n]+)\"|'([^'\\n]+)'|([^\\s#\"':-][^:#\\n]*?))[ \\t]*:(?=[ \\t\\r\\n]|$)([^\\n]*)");
    /** 이름을 붙인 맨 바깥 객체(const ko = { … })의 이름과 그 안의 경로 사이. */
    private static final char NAMED = '\n';

    /** 맨 바깥부터의 경로 가운데 두 마디 이상인 것과, 한 마디뿐인 것. */
    private final Set<String> roots = new HashSet<>();
    private final Set<String> singles = new HashSet<>();
    /** 경로의 뒤쪽 마디들. */
    private final Set<String> tails = new HashSet<>();
    /** 한 마디뿐인 것에 파일 · 폴더 이름을 앞에 붙인 것: ko/order.json 의 title 은 order.title. */
    private final Set<String> filed = new HashSet<>();
    /** 다른 파일의 객체를 넣거나 펼친 경로와, 무엇이 들었는지 모르는 경로. */
    private final Set<String> open = new HashSet<>();
    private final Set<String> any = new HashSet<>();

    void read(String file, String text) {
      Set<String> all = new LinkedHashSet<>();
      if (file.matches("(?i).*\\.ya?ml")) lines(text, all);
      else if (!file.endsWith(".properties")) braces(FrontDoc.of(file, text), all);
      Set<String> names = new HashSet<>(List.of(file.toLowerCase(Locale.ROOT).replaceFirst("\\.\\w+$", "").split("/")));
      for (String n : List.copyOf(names)) names.add(n.replaceFirst("[._-][a-z]{2}(?:[_-][a-z]{2})?$", ""));
      for (String path : all) {
        int named = path.indexOf(NAMED);
        if (named >= 0) add(path.replace(NAMED, '.'), names);
        add(path.substring(named + 1), names);
      }
    }

    private void add(String path, Set<String> names) {
      if (path.indexOf('.') < 0) {
        singles.add(path);
        for (String n : names) filed.add((n + "." + path).toLowerCase(Locale.ROOT));
      }
      else roots.add(path);
      for (int at = 0; at >= 0; at = path.indexOf('.', at) < 0 ? -1 : path.indexOf('.', at) + 1) tails.add(path.substring(at));
      // count_one · status_A 는 count · status 로 부른다.
      String base = path.replaceFirst("(?<=\\w)_\\w+$", "");
      if (!base.equals(path)) add(base, names);
    }

    private static String under(String path, String name) { return path + (path.isEmpty() || path.charAt(path.length() - 1) == NAMED ? "" : ".") + name.replace(':', '.').replace('/', '.'); }

    private void braces(FrontDoc d, Set<String> all) {
      Map<Integer, String> made = new HashMap<>();
      for (Def x : d.defs) if (x.kind == Kind.VARIABLE || x.kind == Kind.ASSIGNED && !x.name.equals("exports")) made.put(x.from, x.name + NAMED);
      // 「{」 → 그 앞까지의 경로, 「{」 → 그 안에서 마지막으로 나온 이름의 경로.
      Map<Integer, String> before = new HashMap<>();
      Map<Integer, String> last = new HashMap<>();
      for (int k = 0; k < d.toks.size(); k++) {
        int in = d.outer[k];
        if (d.tok(k).is("{")) {
          while (in >= 0 && !d.tok(in).is("{")) in = d.outer[in];
          before.put(k, made.containsKey(k) ? made.get(k) : last.getOrDefault(in, before.getOrDefault(in, "")));
        }
        if (in < 0 || !d.tok(in).is("{") || d.tok(k).is("{") || !d.tok(k - 1).is("{") && !d.tok(k - 1).is(",")) continue;
        if (d.tok(k).is("...")) open.add(before.get(in).substring(before.get(in).indexOf(NAMED) + 1));
        if (!d.tok(k).name() && d.tok(k).type() != Type.STRING && d.tok(k).type() != Type.NUMBER) continue;
        String path = under(before.get(in), d.tok(k).text());
        last.put(in, path);
        all.add(path);
        if (!d.tok(k + 1).is(":") || d.tok(k + 2).name()) open.add(path.substring(path.indexOf(NAMED) + 1));
      }
    }

    private void lines(String text, Set<String> all) {
      List<Integer> depths = new ArrayList<>();
      List<String> paths = new ArrayList<>();
      Matcher m = YAML.matcher(text);
      while (m.find()) {
        int depth = m.group(1).length();
        while (!depths.isEmpty() && depths.get(depths.size() - 1) >= depth) {
          depths.remove(depths.size() - 1);
          paths.remove(paths.size() - 1);
        }
        String up = paths.isEmpty() ? "" : paths.get(paths.size() - 1);
        String path = under(up, m.group(2) != null ? m.group(2) : m.group(3) != null ? m.group(3) : m.group(4));
        // popup: *base · <<: *base
        if (m.group(5).strip().startsWith("*")) any.add(m.group(4) != null && m.group(4).equals("<<") ? up : path);
        depths.add(depth);
        paths.add(path);
        all.add(path);
      }
    }

    /** rows.0.title 의 0 은 배열의 차례일 수 있다. */
    boolean has(String key) { return has(key.split("[.:/]")) || has(key.replaceAll("[.:/]\\d+(?=[.:/])", "").split("[.:/]")); }

    private boolean has(String[] parts) {
      int n = parts.length;
      if (any.contains("") || tails.contains(joined(parts, 0, n))) return true;
      if (n == 2 && singles.contains(parts[1]) || n > 1 && filed.contains(joined(parts, n - 2, n).toLowerCase(Locale.ROOT))) return true;
      for (int k = 1; k < n; k++) {
        String rest = joined(parts, k, n);
        if (roots.contains(rest)) return true;
        for (int j = 0; j < k; j++) if (any.contains(joined(parts, j, k)) || singles.contains(rest) && open.contains(joined(parts, j, k))) return true;
      }
      return false;
    }

    private static String joined(String[] parts, int from, int to) { return String.join(".", java.util.Arrays.copyOfRange(parts, from, to)); }
  }

  // ---------------------------------------------------------------- class

  private static final Pattern CLASS = Pattern.compile("(?<![\\w:-])(?:class|className)\\s*=\\s*(?:\"([^\"{}$<%\u0001]*)\"|'([^'{}$<%\u0001]*)')");
  private static final Pattern STYLE = Pattern.compile("(?i)\\.(?:css|scss|sass|less|styl)$");
  /** 이름을 그때그때 조합해 쓰는 CSS 도구. class 가 CSS 파일에 없는 것이 맞다. */
  private static final Pattern UTILITY = Pattern.compile("@tailwind|['\"]uno\\.css|@import\\s+['\"](?:tailwindcss|uno)|@unocss|@apply|tailwindcss|unocss|windicss|virtual:uno|(?:@import|@use|import|from|require\\()\\s*(?:url\\(\\s*)?['\"][^'\"]*\\b(?:bootstrap|vuetify|quasar|bulma|primeflex|foundation)\\b"
                                                          + "|(?i:<link\\b[^>]*\\b(?:bootstrap|tailwind\\w*|bulma|foundation)\\b)");
  /** UI 라이브러리가 만드는 class. */
  private static final Pattern LIBRARY = Pattern.compile("(?:el|ant|v|q|ag|fa|fas|far|fab|mdi|pi|bi|p|swiper|vue|ql|tox|ui|k|dx|rg|tui|fc|cm|leaflet|highcharts|jstree|select2|dataTables?|glyphicon|material|icon|js|is|has)[-_].*|fa[bdlrs]?|Mui[A-Z].*");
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
    for (String t : files.extras().values()) {
      files.check();
      if (t.contains(name) && p.matcher(t).find() || nestedStyle(t, name)) return true;
    }
    for (String f : files.withWord(name.contains("-") ? name.substring(name.lastIndexOf('-') + 1) : name)) if (!f.equals(d.path) && p.matcher(files.text(f)).find()) return true;
    return false;
  }

  /** 변수로 이름을 만드는 선택자: .mt-#{$i} · .@{ns}-card · &-#{$k}. */
  private static final Pattern HOLED = Pattern.compile("([.&])([\\w-]*)[#@]\\{[^}\\n]*}([\\w-]*)([#@]\\{)?");
  /** 이름을 믹스인에 넘기는 BEM: @include b(order) { @include e(title) { … } }. */
  private static final Pattern MIXED = Pattern.compile("@include\\s+(?:b|e|m|bem|block|element|modifier)\\(");

  /** SCSS 의 .card { &-title · &__title { … } } 로 적은 card-title · card__title, 변수 · 믹스인으로 이름을 만들어 이 class 일 수 있는 것. */
  private static boolean nestedStyle(String text, String name) {
    String[] parts = name.split("(?:__|--?)");
    String head = parts[0];
    boolean rootless = false;
    if (text.contains("#{") || text.contains("@{")) {
      Matcher m = HOLED.matcher(text);
      while (m.find()) {
        boolean dot = m.group(1).equals(".");
        String before = m.group(2);
        String after = m.group(3);
        if (dot && !before.isEmpty() && name.startsWith(before)) return true;
        if (!dot && !before.isEmpty() && name.indexOf(before) > 0 && FrontCheck.word(text, head)) return true;
        if (!dot || !before.isEmpty()) continue;
        // .#{$ns} { &-title { … } } 의 앞은 다른 파일에 적은 이름일 수 있다.
        rootless = true;
        if (!after.isEmpty() && (m.group(4) == null ? name.endsWith(after) : name.contains(after))) return true;
      }
    }
    if (parts.length > 1 && MIXED.matcher(text).find() && FrontCheck.word(text, parts[parts.length - 1])) return true;
    if (!text.contains("&")) return false;
    Set<String> tried = new HashSet<>();
    Matcher m = SUFFIX.matcher(text);
    while (m.find()) if (name.length() > m.group(1).length() && name.endsWith(m.group(1)) && tried.add(m.group(1)) && (rootless || FrontCheck.word(text, name.substring(0, name.length() - m.group(1).length()).split("(?:__|--?)")[0]))) return true;
    return false;
  }

  /** &-title 과 @at-root #{&}-title. */
  private static final Pattern SUFFIX = Pattern.compile("&}?([\\w-]+)");

  private static boolean inClass(String text, int at) {
    int quote = Math.max(text.lastIndexOf('"', at - 1), text.lastIndexOf('\'', at - 1));
    return quote > 0 && text.substring(Math.max(0, quote - 12), quote).matches("(?s).*(?:class|className)\\s*=\\s*");
  }
}
