package ei.db.mybatis;

import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.impl.LoadTextUtil;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.vfs.VirtualFile;
import ei.db.ai.AiPrompt;
import ei.db.front.FrontFlow;
import ei.db.front.UrlMatch;
import org.jetbrains.annotations.Nullable;

import java.lang.ref.SoftReference;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 한때의 화면 파일들: FrontFlow 가 읽는 글과, 거꾸로 찾기에 쓰는 주소 식들.
 * 바뀐 파일이 없으면 앞에 읽은 것을 다시 쓴다(메모리가 모자라면 버린다). 화면 스레드에서 부르지 않는다.
 */
final class FrontSource implements FrontFlow.Files {
  private static final Key<SoftReference<FrontSource>> LAST = Key.create("ei.db.mybatis.FrontSource");
  /** 첫 문자열 파라미터를 API 주소로 볼 함수 이름들(쉼표로 나눔, 프로젝트마다). */
  private static final String CALL_NAMES_KEY = "ei.db.codeflow.callNames";
  private static final List<String> ALIAS_CONFIGS = List.of("jsconfig.json", "tsconfig.json", "tsconfig.app.json");

  /** 화면에서 URL 을 쓰는 자리 하나. */
  record Use(CodeFlow.Front front, int offset) {}

  private record Site(CodeFlow.Front front, int offset, String url) {}

  /** 별칭 설정 파일 하나: 그 폴더와 글. */
  private record Config(String dir, String text) {}

  private final List<CodeFlow.Front> fronts;
  private final String callNames;
  private final Map<String, CodeFlow.Front> byPath = new HashMap<>();
  private final Map<String, String> texts = new ConcurrentHashMap<>();
  private final Map<String, List<String>> words = new ConcurrentHashMap<>();
  private final Map<String, List<Config>> configs = new ConcurrentHashMap<>();
  /** 주소의 마지막 글자 마디 → 그 주소를 쓰는 자리들. */
  private volatile Map<String, List<Site>> sites;

  private FrontSource(List<CodeFlow.Front> fronts, String callNames) {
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
      return before;
    }
    FrontSource s = new FrontSource(now, names);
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

  FrontFlow flow() {
    List<String> names = new ArrayList<>();
    for (String n : callNames.split("[,\\s]+")) if (!n.isEmpty()) names.add(n);
    return new FrontFlow(this, names);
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
    for (Config c : found) {
      List<String> targets = AiPrompt.aliasTargets(c.text(), spec);
      if (targets.isEmpty()) continue;
      List<String> out = new ArrayList<>();
      for (String t : targets) out.add(c.dir() + "/" + t);
      return out;
    }
    return List.of();
  }

  /** dir 에서 위로 가장 가까운, 별칭 설정 파일이 있는 폴더의 것들. */
  private static List<Config> configs(VirtualFile dir) {
    for (VirtualFile d = dir; d != null && d.isValid(); d = d.getParent()) {
      List<Config> out = new ArrayList<>();
      for (String name : ALIAS_CONFIGS) {
        VirtualFile c = d.findChild(name);
        if (c == null || c.isDirectory()) continue;
        Document doc = FileDocumentManager.getInstance().getCachedDocument(c);
        out.add(new Config(d.getPath(), (doc != null ? doc.getImmutableCharSequence() : LoadTextUtil.loadText(c)).toString()));
      }
      if (!out.isEmpty()) return out;
    }
    return List.of();
  }

  @Override
  public void check() { ProgressManager.checkCanceled(); }
}
