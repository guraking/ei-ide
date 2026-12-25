package ei.db.mybatis;

import com.intellij.lang.java.JavaLanguage;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.util.PsiModificationTracker;
import ei.db.EiDbBundle;
import ei.db.front.FixSpot;
import ei.db.front.FrontFlow;
import ei.db.front.FrontSpots;
import ei.db.front.UrlMatch;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** 화면에서 부르는 API 와 그 서버 쪽을 모은다(「고칠 곳 찾기」 · 「새로 만들기」 탭이 같이 쓴다). 화면 스레드에서 부르지 않는다. */
final class FixFind {
  static final int WHOLE = -1;
  /** 화면 전체에 더해, 넘기기만 한 API · 자식 컴포넌트가 부르는 것까지. */
  static final int REACH = -2;

  /** 왼쪽 한 줄: 화면의 호출 하나와 그 컨트롤러 후보 하나. api 가 null 이면 맞는 컨트롤러가 없다. many 는 후보 수. */
  record Link(FrontFlow.Call call, @Nullable CodeFlow.Api api, int many) {}

  /** 화면에서 찾은 것 한 벌. lost 는 REACH 에서 못 따라간 API 이름들. own 은 우클릭한 버튼 · 함수가 부르는 API 들(화면 전체로 넓혔을 때만). places 는 API 마다 모은 서버 쪽 곳들(체크할 때 채운다). */
  record Traced(String start, boolean whole, Set<String> own, List<Link> links, List<FixTrace.Place> screens,
                        Map<Link, List<FixTrace.Place>> screensOf, Map<String, Set<String>> labels, Map<String, FixTrace.Result> places, boolean cut, List<FrontFlow.Lost> lost) {}

  private final Project project;
  /** 컨트롤러 URL 들과 그것을 읽을 때의 자바 수정 표시. */
  private volatile List<CodeFlow.Api> apis = List.of();
  private volatile long apisStamp = -1;

  FixFind(Project project) { this.project = project; }

  /**
   * file 의 offset 자리(버튼 · 함수)에서 부르는 API 와 거쳐 간 화면 쪽 곳들. offset 이 WHOLE · REACH 면 파일 전체. 화면 파일이 아니면 null.
   *
   * @param scenario 할 일이 여럿이면 true. 버튼에서 시작했어도 화면 전체를 본다(부르는 API 가 없는 자리면 늘 그렇다)
   */
  @Nullable Traced trace(ProgressIndicator indicator, VirtualFile file, int offset, boolean scenario) {
    indicator.setText(EiDbBundle.message("codeflow.fix.step.screen"));
    FrontSource source = FrontSource.read(project);
    String path = file.getPath();
    if (source.front(path) == null) return null;
    List<CodeFlow.Api> known = apis();
    List<UrlMatch.Endpoint> endpoints = new ArrayList<>();
    for (CodeFlow.Api a : known) endpoints.add(new UrlMatch.Endpoint(a.http(), a.url()));

    FrontFlow flow = source.flow();
    FrontFlow.Reach reach = offset == REACH ? flow.reach(path) : null;
    FrontFlow.Found found = reach != null ? reach.found() : offset < 0 ? flow.whole(path) : flow.from(path, offset);
    if (found == null) return null;
    List<FrontFlow.Call> all = new ArrayList<>(found.calls());
    // 할 일이 여럿이면 저장 버튼에서 시작했어도 조회 · 목록의 일이 섞여 있다. 화면 전체에서 찾되 그 버튼의 것을 앞에 둔다.
    // 그리드 컬럼 목록처럼 부르는 API 가 없는 자리에서 시작했어도 화면 전체에서 찾는다.
    boolean nothing = found.calls().isEmpty();
    boolean widen = (scenario || nothing) && !found.whole();
    FrontFlow.Found whole = widen ? flow.whole(path) : null;
    if (whole != null) all.addAll(whole.calls());
    List<Link> out = new ArrayList<>();
    Set<String> own = new HashSet<>();
    Set<String> seen = new HashSet<>();
    for (int i = 0; i < all.size(); i++) {
      FrontFlow.Call c = all.get(i);
      FrontFlow.Match m = flow.match(c, endpoints);
      if (m.hits().isEmpty()) {
        if (c.sure() && !c.urls().isEmpty() && seen.add(c.http() + c.urls())) out.add(new Link(c, null, 0));
        continue;
      }
      // 주소가 조건에 따라 갈리는 호출은 후보가 여럿이어도 모두 실제로 부르는 것이다.
      int many = m.decided() ? 1 : m.hits().size();
      for (UrlMatch.Hit h : m.hits()) {
        CodeFlow.Api a = known.get(h.index());
        if (widen && i < found.calls().size()) own.add(a.key());
        if (seen.add(a.key())) out.add(new Link(c, a, many));
      }
    }
    Map<String, Set<String>> labels = new LinkedHashMap<>();
    Map<String, FixTrace.Place> screens = new LinkedHashMap<>();
    List<FrontFlow.Call> calls = new ArrayList<>();
    for (Link l : out) calls.add(l.call());
    for (FrontSpots.Spot s : FrontSpots.of(flow, path, calls, labels)) {
      String key = s.path() + ":" + s.offset();
      CodeFlow.Front f = source.front(s.path());
      if (f != null) screens.put(key, new FixTrace.Place(key, s.spot(), new OpenFileDescriptor(project, f.file(), s.offset())));
    }
    // 거쳐 간 함수는 체크한 API 의 것만 보인다.
    Map<Link, List<FixTrace.Place>> of = new HashMap<>();
    for (Link l : out) {
      List<FixTrace.Place> mine = new ArrayList<>();
      for (FrontFlow.Site s : l.call().trail()) {
        FixTrace.Place p = screens.get(s.path() + ":" + s.offset());
        if (p != null && !mine.contains(p)) mine.add(p);
      }
      of.put(l, mine);
    }
    List<FixTrace.Place> files = new ArrayList<>();
    for (FixTrace.Place p : screens.values()) if (p.spot().kind() == FixSpot.Kind.SCREEN) files.add(p);
    String name = found.whole() ? EiDbBundle.message("codeflow.fix.whole", found.name()) : file.getName() + " · " + found.name();
    if (widen) name = EiDbBundle.message(nothing ? "codeflow.fix.wide.none" : "codeflow.fix.wide", name);
    return new Traced(name, found.whole() || widen, own, out, files, of, labels, new ConcurrentHashMap<>(), found.cut() || whole != null && whole.cut(), reach == null ? List.of() : reach.lost());
  }

  /** 컨트롤러 URL 들. 자바 소스가 그대로면 앞에 읽은 것을 쓴다. */
  private List<CodeFlow.Api> apis() {
    long now = PsiModificationTracker.getInstance(project).forLanguage(JavaLanguage.INSTANCE).getModificationCount();
    if (apisStamp == now) return apis;
    List<CodeFlow.Api> read = CodeFlow.read(project, () -> CodeFlow.apis(project));
    apis = read;
    apisStamp = now;
    return read;
  }

  /** API 하나의 서버 쪽. 앞에 모은 것은 다시 쓴다. */
  FixTrace.Result server(Traced t, CodeFlow.Api api) {
    FixTrace.Result r = t.places().get(api.key());
    if (r != null) return r;
    r = CodeFlow.read(project, () -> {
      PsiMethod m = api.method().getElement();
      return m == null ? new FixTrace.Result(List.of(), Map.of(), false) : FixTrace.of(project, m);
    });
    t.places().put(api.key(), r);
    return r;
  }
}
