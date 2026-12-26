package ei.db.mybatis;

import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.impl.LoadTextUtil;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.roots.ProjectFileIndex;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.search.FilenameIndex;
import com.intellij.psi.search.GlobalSearchScope;
import ei.db.ai.AiPrompt;
import ei.db.ai.Json;
import ei.db.front.FrontAlias;
import ei.db.front.FrontFlow;
import ei.db.front.UrlMatch;
import org.jetbrains.annotations.Nullable;

import java.lang.ref.SoftReference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * 한때의 화면 파일들: FrontFlow 가 읽는 글과, 거꾸로 찾기에 쓰는 주소 식들.
 * 바뀐 파일이 없으면 앞에 읽은 것을 다시 쓴다(메모리가 모자라면 버린다). 화면 스레드에서 부르지 않는다.
 */
final class FrontSource implements FrontFlow.Files {
  private static final Key<SoftReference<FrontSource>> LAST = Key.create("ei.db.mybatis.FrontSource");
  /** 첫 문자열 파라미터를 API 주소로 볼 함수 이름들(쉼표로 나눔, 프로젝트마다). */
  private static final String CALL_NAMES_KEY = "ei.db.codeflow.callNames";
  private static final List<String> ALIAS_CONFIGS = List.of("jsconfig.json", "tsconfig.json", "tsconfig.app.json");
  /** 별칭을 자바스크립트로 적는 설정 파일들. */
  private static final List<String> SCRIPT_CONFIGS = List.of("vite.config.ts", "vite.config.js", "vite.config.mts", "vite.config.mjs", "vue.config.js", "vue.config.ts", "webpack.config.js", "craco.config.js", "build/webpack.base.conf.js", "build/webpack.base.js", "config/webpack.config.js");
  private static final List<String> NAMES = joined(ALIAS_CONFIGS, SCRIPT_CONFIGS);
  private static final String PACKAGE = "package.json";
  private static final String NODE_MODULES = "/node_modules/";
  /** 화면 파일이 아닌 것 가운데 읽는 것: 퍼블리싱 스타일과 다국어 메시지. */
  private static final List<String> STYLES = List.of("css", "scss", "sass", "less", "styl");
  private static final List<String> MESSAGES = List.of("json", "properties", "yml", "yaml");
  private static final Pattern MESSAGE_PATH = Pattern.compile("(?i).*(?:lang|locale|i18n|message|translation).*");
  private static final long MAX_EXTRA_BYTES = 1024 * 1024;

  /** 화면에서 URL 을 쓰는 자리 하나. */
  record Use(CodeFlow.Front front, int offset) {}

  private record Site(CodeFlow.Front front, int offset, String url) {}

  /** 별칭 설정 파일 하나: 그 폴더와 글. */
  private record Config(String dir, String text, boolean script) {}

  private final Project project;
  private final List<CodeFlow.Front> fronts;
  private final String callNames;
  private final Map<String, CodeFlow.Front> byPath = new HashMap<>();
  private final Map<String, String> texts = new ConcurrentHashMap<>();
  private final Map<String, List<String>> words = new ConcurrentHashMap<>();
  private final Map<String, String> scripts = new ConcurrentHashMap<>();
  private final Map<String, List<Config>> configs = new ConcurrentHashMap<>();
  /** 주소의 마지막 글자 마디 → 그 주소를 쓰는 자리들. */
  private volatile Map<String, List<Site>> sites;

  private FrontSource(Project project, List<CodeFlow.Front> fronts, String callNames) {
    this.project = project;
    this.fronts = fronts;
    this.callNames = callNames;
    for (CodeFlow.Front f : fronts) byPath.put(f.file().getPath(), f);
  }

  static FrontSource read(Project project) {
    SoftReference<FrontSource> ref = project.getUserData(LAST);
    FrontSource before = ref == null ? null : ref.get();
    List<CodeFlow.Front> now = CodeFlow.read(project, () -> CodeFlow.fronts(project, before == null ? List.of() : before.fronts));
    String names = callNames(project);
    if (before != null && same(before.fronts, now) && before.callNames.equals(names)) {
      before.configs.clear();
      before.scripts.clear();
      before.extras = null;
      before.packages = null;
      return before;
    }
    FrontSource s = new FrontSource(project, now, names);
    project.putUserData(LAST, new SoftReference<>(s));
    return s;
  }

  private static boolean same(List<CodeFlow.Front> a, List<CodeFlow.Front> b) {
    if (a.size() != b.size()) return false;
    for (int i = 0; i < a.size(); i++) if (a.get(i) != b.get(i)) return false;
    return true;
  }

  static String callNames(Project project) { return PropertiesComponent.getInstance(project).getValue(CALL_NAMES_KEY, ""); }

  static void setCallNames(Project project, String names) { PropertiesComponent.getInstance(project).setValue(CALL_NAMES_KEY, names.trim(), ""); }

  List<CodeFlow.Front> fronts() { return fronts; }

  @Nullable CodeFlow.Front front(String path) { return byPath.get(path); }

  private static List<String> joined(List<String> a, List<String> b) {
    List<String> out = new ArrayList<>(a);
    out.addAll(b);
    return out;
  }

  FrontFlow flow() { return flow(this); }

  /** files 는 이것이나, 고친 글을 덮은 것. */
  FrontFlow flow(FrontFlow.Files files) {
    List<String> names = new ArrayList<>();
    for (String n : callNames.split("[,\\s]+")) if (!n.isEmpty()) names.add(n);
    return new FrontFlow(files, names);
  }

  // ---------------------------------------------------------------- 거꾸로 찾기

  /** 모든 화면 파일의 주소 식을 읽어 둔다. 읽기 접근 밖에서 부른다(오래 걸릴 수 있다). */
  void prepare() {
    if (sites != null) return;
    Map<String, List<Site>> out = new HashMap<>();
    FrontFlow flow = flow();
    for (CodeFlow.Front f : fronts) {
      for (FrontFlow.UrlSite u : flow.urls(f.file().getPath())) {
        for (String url : u.urls()) {
          List<String> literal = UrlMatch.literalSegments(url);
          if (!literal.isEmpty()) out.computeIfAbsent(literal.get(literal.size() - 1), k -> new ArrayList<>()).add(new Site(f, u.offset(), url));
        }
      }
    }
    sites = out;
  }

  /** api 를 부르는 주소 식들: 상수로 나눠 적었거나 앞 경로가 변수인 주소도 찾는다. {@link #prepare} 뒤에 부른다. */
  List<Use> calls(CodeFlow.Api api) {
    Map<String, List<Site>> all = sites;
    if (all == null) return List.of();
    List<UrlMatch.Endpoint> one = List.of(new UrlMatch.Endpoint(api.http(), api.url()));
    Set<Use> out = new LinkedHashSet<>();
    for (String segment : new HashSet<>(UrlMatch.literalSegments(api.url()))) {
      for (Site s : all.getOrDefault(segment, List.of())) {
        ProgressManager.checkCanceled();
        for (UrlMatch.Hit h : UrlMatch.match(s.url(), "", one)) if (UrlMatch.solid(s.url(), h)) out.add(new Use(s.front(), s.offset()));
      }
    }
    return new ArrayList<>(out);
  }

  // ---------------------------------------------------------------- FrontFlow.Files

  @Override
  public @Nullable String text(String path) {
    CodeFlow.Front f = byPath.get(path);
    return f == null ? null : texts.computeIfAbsent(path, k -> f.text().toString());
  }

  @Override
  public Collection<String> all() { return byPath.keySet(); }

  @Override
  public Collection<String> withWord(String word) {
    List<String> known = words.get(word);
    if (known != null) return known;
    List<String> out = new ArrayList<>();
    for (CodeFlow.Front f : fronts) {
      check();
      if (FlowRules.hasWord(text(f.file().getPath()), word)) out.add(f.file().getPath());
    }
    words.put(word, out);
    return out;
  }

  @Override
  public List<String> aliases(String from, String spec) {
    CodeFlow.Front f = byPath.get(from);
    if (f == null) return List.of();
    VirtualFile dir = f.file().getParent();
    if (dir == null) return List.of();
    List<Config> found = configs.computeIfAbsent(dir.getPath(), k -> ReadAction.compute(() -> configs(dir)));
    List<String> out = new ArrayList<>();
    for (Config c : found) for (String t : c.script() ? FrontAlias.targets(c.text(), spec) : AiPrompt.aliasTargets(c.text(), spec)) out.add(c.dir() + "/" + t);
    return out;
  }

  private volatile Map<String, String> extras;
  private volatile Map<String, String> packages;

  @Override
  public boolean exists(String path) {
    Path p = Path.of(path);
    if (Files.exists(p)) return true;
    String head = p.getFileName() + ".";
    String[] near = p.getParent() == null ? null : p.getParent().toFile().list((d, n) -> n.startsWith(head));
    return near != null && near.length > 0;
  }

  @Override
  public @Nullable String script(String name) {
    String text = scripts.computeIfAbsent(name, n -> CodeFlow.read(project, () -> {
      StringBuilder b = new StringBuilder();
      for (VirtualFile f : FilenameIndex.getVirtualFilesByName(n, GlobalSearchScope.projectScope(project))) if (!byPath.containsKey(f.getPath())) b.append(LoadTextUtil.loadText(f)).append('\n');
      return b.toString();
    }));
    return text.isEmpty() ? null : text;
  }

  @Override
  public Map<String, String> extras() {
    Map<String, String> now = extras;
    if (now == null) {
      now = CodeFlow.read(project, () -> {
        Map<String, String> out = new LinkedHashMap<>();
        for (String ext : STYLES) for (VirtualFile f : FilenameIndex.getAllFilesByExt(project, ext, GlobalSearchScope.projectScope(project))) extra(f, out);
        for (String ext : MESSAGES) for (VirtualFile f : FilenameIndex.getAllFilesByExt(project, ext, GlobalSearchScope.projectScope(project))) if (MESSAGE_PATH.matcher(f.getPath()).matches()) extra(f, out);
        return out;
      });
      extras = now;
    }
    return now;
  }

  private void extra(VirtualFile f, Map<String, String> out) {
    ProgressManager.checkCanceled();
    if (f.getLength() > MAX_EXTRA_BYTES || f.getPath().contains(NODE_MODULES)) return;
    VirtualFile root = ProjectFileIndex.getInstance(project).getContentRootForFile(f);
    String relative = root == null ? null : VfsUtilCore.getRelativePath(f, root);
    // 빌드한 결과에 든 것은 원본이 따로 있다.
    if (!FlowRules.skippedFront(relative == null ? f.getPath() : relative)) out.put(f.getPath(), MapperFiles.text(f));
  }

  @Override
  public Map<String, String> packages() {
    Map<String, String> now = packages;
    if (now == null) {
      now = CodeFlow.read(project, () -> {
        Map<String, String> out = new LinkedHashMap<>();
        for (VirtualFile f : FilenameIndex.getVirtualFilesByName(PACKAGE, GlobalSearchScope.projectScope(project))) {
          if (f.getPath().contains(NODE_MODULES) || f.getParent() == null || f.getLength() > MAX_EXTRA_BYTES) continue;
          try {
            String name = Json.string(Json.parse(MapperFiles.text(f)), "name");
            if (name != null && !name.isBlank()) out.putIfAbsent(name, f.getParent().getPath());
          }
          catch (IllegalArgumentException e) {
            // 쓰다 만 package.json 은 이름을 모르는 것이다.
          }
        }
        return out;
      });
      packages = now;
    }
    return now;
  }

  /** dir 에서 위로 가장 가까운, 별칭 설정 파일이 있는 폴더의 것들. */
  private static List<Config> configs(VirtualFile dir) {
    for (VirtualFile d = dir; d != null && d.isValid(); d = d.getParent()) {
      List<Config> out = new ArrayList<>();
      for (String name : NAMES) {
        VirtualFile c = d.findFileByRelativePath(name);
        if (c == null || c.isDirectory()) continue;
        Document doc = FileDocumentManager.getInstance().getCachedDocument(c);
        out.add(new Config(d.getPath(), (doc != null ? doc.getImmutableCharSequence() : LoadTextUtil.loadText(c)).toString(), !ALIAS_CONFIGS.contains(name)));
      }
      if (!out.isEmpty()) return out;
    }
    return List.of();
  }

  @Override
  public void check() { ProgressManager.checkCanceled(); }
}
