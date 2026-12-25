package ei.db.mybatis;

import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.pom.Navigatable;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiManager;
import com.intellij.psi.PsiMethod;
import ei.db.front.FixSpot;
import ei.db.front.FrontFlow;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 「AI 대화」 에 같이 보낼, 물어본 파일에서 이어지는 파일들: 화면 → API → 컨트롤러 → 서비스 → 매퍼 · 쿼리 · DTO. 화면 스레드 · 읽기 동작 안에서 부르지 않는다. */
public final class ChatFlow {
  /** 이어지는 파일 하나: 지금 글과, 흐름이 지나가는 메서드 · 쿼리 이름(소문자). */
  public record Stop(VirtualFile file, String text, Set<String> uses) {}

  /** 한 파일에서 따라가는 API · 메서드 수. */
  private static final int MAX_STARTS = 12;
  /** 주소가 이보다 많은 컨트롤러와 맞으면 어느 것인지 알 수 없다. */
  private static final int MAX_SAME_URL = 3;
  private static final Pattern LAST_NAME = Pattern.compile("([\\w$]+)\\W*$");

  private final Project project;
  private final FixFind find;

  public ChatFlow(Project project) {
    this.project = project;
    find = new FixFind(project);
  }

  /** starts 에서 이어지는 파일들을 부르는 차례대로. starts 는 넣지 않는다. names(소문자)에 이름이 나온 API · 메서드를 먼저 따라간다. */
  public List<Stop> follow(ProgressIndicator indicator, List<VirtualFile> starts, Set<String> names) {
    Map<VirtualFile, Set<String>> out = new LinkedHashMap<>();
    ProgressManager.getInstance().runProcess(() -> {
      for (VirtualFile f : starts) {
        if (CodeFlow.isFront(f)) screen(indicator, f, names, out);
        else if ("java".equals(f.getExtension())) java(f, names, out);
      }
    }, indicator);
    List<Stop> stops = new ArrayList<>();
    out.forEach((f, uses) -> {
      String text = starts.contains(f) ? "" : ReadAction.compute(() -> f.isValid() ? MapperFiles.text(f) : "");
      if (!text.isEmpty()) stops.add(new Stop(f, text, uses));
    });
    return stops;
  }

  private void screen(ProgressIndicator indicator, VirtualFile file, Set<String> names, Map<VirtualFile, Set<String>> out) {
    FixFind.Traced t = find.trace(indicator, file, FixFind.WHOLE, false);
    if (t == null) return;
    List<FixFind.Link> links = new ArrayList<>();
    for (FixFind.Link l : t.links()) if (l.api() != null && l.many() <= MAX_SAME_URL) links.add(l);
    links.sort(Comparator.comparing((FixFind.Link l) -> !asked(l, names)).thenComparing(l -> !l.call().sure()));
    for (FixFind.Link l : links.subList(0, Math.min(links.size(), MAX_STARTS))) {
      List<FixTrace.Place> places = new ArrayList<>(t.screensOf().getOrDefault(l, List.of()));
      places.addAll(find.server(t, l.api()).places());
      add(places, out);
    }
  }

  /** 거쳐 간 함수나 주소 마디의 이름이 질문에 나왔는가. */
  private static boolean asked(FixFind.Link l, Set<String> names) {
    for (FrontFlow.Site s : l.call().trail()) if (names.contains(s.name().toLowerCase(Locale.ROOT))) return true;
    for (String part : l.api().url().toLowerCase(Locale.ROOT).split("/")) if (names.contains(part)) return true;
    return false;
  }

  private void java(VirtualFile file, Set<String> names, Map<VirtualFile, Set<String>> out) {
    Set<VirtualFile> xmls = new LinkedHashSet<>();
    List<FixTrace.Place> places = CodeFlow.read(project, () -> {
      xmls.clear();
      List<FixTrace.Place> found = new ArrayList<>();
      if (!file.isValid() || !(PsiManager.getInstance(project).findFile(file) instanceof PsiJavaFile java)) return found;
      List<PsiMethod> methods = new ArrayList<>();
      CodeFlow.Run run = new CodeFlow.Run(project);
      for (PsiClass c : java.getClasses()) {
        if (c.isInterface() && c.getQualifiedName() != null) xmls.addAll(MapperFiles.xmlFor(project, c.getQualifiedName()));
        // 서비스 인터페이스면 구현한 메서드를 따라간다.
        for (PsiMethod m : c.getMethods()) if (!m.isConstructor()) for (PsiMethod body : run.implementations(m)) if (body.getBody() != null) methods.add(body);
      }
      methods.sort(Comparator.comparing(m -> !names.contains(m.getName().toLowerCase(Locale.ROOT))));
      for (PsiMethod m : methods.subList(0, Math.min(methods.size(), MAX_STARTS))) found.addAll(FixTrace.of(project, m).places());
      return found;
    });
    add(places, out);
    for (VirtualFile xml : xmls) if (SourceFinder.source(xml)) out.computeIfAbsent(xml, k -> new LinkedHashSet<>()).addAll(names);
  }

  /** 한 흐름의 곳들을 파일로 모은다. 부르는 차례대로 놓고 DTO 는 맨 뒤에. */
  private static void add(List<FixTrace.Place> places, Map<VirtualFile, Set<String>> out) {
    places.sort(Comparator.comparingInt(p -> order(p.spot().kind())));
    for (FixTrace.Place p : places) {
      VirtualFile f = file(p.nav());
      if (f == null || !SourceFinder.source(f)) continue;
      Set<String> uses = out.computeIfAbsent(f, k -> new LinkedHashSet<>());
      FixSpot.Kind kind = p.spot().kind();
      if (kind == FixSpot.Kind.DTO || kind == FixSpot.Kind.SCREEN || kind == FixSpot.Kind.REMOTE) continue;
      Matcher m = LAST_NAME.matcher(p.spot().name());
      if (m.find()) uses.add(m.group(1).toLowerCase(Locale.ROOT));
    }
  }

  private static int order(FixSpot.Kind kind) {
    return switch (kind) {
      case SCREEN, SCRIPT -> 0;
      case CONTROLLER -> 1;
      case SERVICE, METHOD, REMOTE -> 2;
      case MAPPER, REPOSITORY -> 3;
      case SELECT, INSERT, UPDATE, DELETE -> 4;
      case DTO -> 5;
    };
  }

  static @Nullable VirtualFile file(Navigatable nav) {
    return nav instanceof OpenFileDescriptor d ? d.getFile() : nav instanceof CodeFlow.PsiNav p ? p.file() : null;
  }
}
