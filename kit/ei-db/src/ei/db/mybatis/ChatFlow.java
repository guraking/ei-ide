package ei.db.mybatis;

import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.pom.Navigatable;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiJavaCodeReferenceElement;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiManager;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.PsiTypeElement;
import com.intellij.psi.search.FilenameIndex;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.search.PsiShortNamesCache;
import com.intellij.psi.search.searches.ClassInheritorsSearch;
import com.intellij.psi.search.searches.ReferencesSearch;
import com.intellij.psi.util.PsiTreeUtil;
import ei.db.ai.AiCuts;
import ei.db.ai.AiParts;
import ei.db.front.FixSpot;
import ei.db.front.FrontFlow;
import ei.db.front.Samples;
import ei.db.front.NameGuess;
import ei.db.front.Publish;
import ei.db.front.UrlMatch;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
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
  public record Stop(VirtualFile file, String text, Set<String> uses, boolean part) {}

  /** 이어지는 파일들과, 서버 쪽을 끝내 못 찾은 API 의 이름들(주소를 읽었으면 주소도). */
  public record Flow(List<Stop> stops, List<String> broken, Set<VirtualFile> parts) {}

  /** 한 파일에서 따라가는 API · 메서드 수. */
  private static final int MAX_STARTS = 12;
  /** 주소가 이보다 많은 컨트롤러와 맞으면 어느 것인지 알 수 없다. */
  private static final int MAX_SAME_URL = 3;
  /** 빠진 파일을 채울 때 새로 더하는 파일 수. */
  private static final int MAX_FILLED = 40;
  /** 이름으로 짐작한 컨트롤러에서 따라가는 메서드 수. */
  private static final int MAX_GUESSED = 4;
  private static final int MAX_IMPLS = 2;
  /** 물어본 자바 파일을 부르는 파일 수와, 거슬러 올라가는 단계 수(매퍼 ← 서비스 ← 컨트롤러). */
  private static final int MAX_CALLERS = 5;
  private static final int CALLER_STEPS = 2;
  /** 이보다 많은 화면이 쓰는 파일은 공통 파일로 본다. */
  private static final int MAX_USERS = 5;
  private static final int MAX_SCREENS = 3;
  /** 서버를 부르지 않는 조각에서 거슬러 올라가 서버까지 따라가는 화면 수. */
  private static final int FEW = 2;
  private static final Set<String> SCRIPTS = Set.of("js", "ts", "mjs", "cjs");
  /** 안내에 적는, 못 찾은 API 수. */
  private static final int MAX_BROKEN = 8;
  /** 같이 보내는 공통 컴포넌트 · 함수 파일 수와 스타일 파일 수. */
  private static final int MAX_COMMONS = 5;
  private static final int MAX_STYLES = 2;
  private static final Pattern SCREEN = Pattern.compile("(?i).*\\.(?:vue|jsx|tsx|jsp|html?)");
  /** 서버 쪽 다음 단계를 담는 필드의 타입 이름. */
  private static final Pattern LAYER = Pattern.compile(".*(?:Service|ServiceImpl|Mapper|Dao|DAO|Repository|Validator|Manager|Facade|Handler|Component|Client|Converter)");
  /** QtyUtil.toNumber( 처럼 클래스 이름으로 부른 곳. */
  private static final Pattern STATIC = Pattern.compile("(?<![\\w$.])([A-Z]\\w*[a-z]\\w*)\\s*\\.\\s*([a-z]\\w*)\\s*\\(");
  private static final Pattern LAST_NAME = Pattern.compile("([\\w$]+)\\W*$");

  private final Project project;
  private final FixFind find;

  public ChatFlow(Project project) {
    this.project = project;
    find = new FixFind(project);
  }

  /**
   * starts 에서 이어지는 파일들을 부르는 차례대로. starts 는 넣지 않는다. names(소문자)에 이름이 나온 API · 메서드를 먼저 따라간다.
   * screens 면 자바 · 매퍼에서 시작했을 때 그 API 를 부르는 화면까지 찾는다. fresh 면 새 화면을 등록할 라우터도 찾는다.
   */
  public Flow follow(ProgressIndicator indicator, List<VirtualFile> starts, Set<String> names, boolean screens, boolean fresh) {
    Map<VirtualFile, Set<String>> out = new LinkedHashMap<>();
    Map<VirtualFile, Set<String>> up = new LinkedHashMap<>();
    Set<String> broken = new LinkedHashSet<>();
    List<VirtualFile> begin = new ArrayList<>(starts);
    // 화면 쪽 이웃. 자리가 남을 때만 보내게 맨 뒤에 둔다.
    Set<VirtualFile> fronts = new LinkedHashSet<>();
    Set<VirtualFile> parts = new LinkedHashSet<>();
    Map<VirtualFile, String> styles = new LinkedHashMap<>();
    ProgressManager.getInstance().runProcess(() -> {
      for (VirtualFile f : starts) {
        if (CodeFlow.isFront(f)) {
          FrontSource source = FrontSource.read(project);
          FrontFlow flow = source.flow();
          List<String> ups = flow.screens(f.getPath(), MAX_USERS);
          for (String p : flow.parts(f.getPath())) parts.add(source.front(p).file());
          fronts.addAll(parts);
          for (String p : ups) fronts.add(source.front(p).file());
          // 표 · 검색 조건처럼 서버를 부르지 않는 조각은 부르는 화면에서 따라간다.
          if (!screen(indicator, f, names, out, broken)) {
            int traced = 0;
            for (String p : AiCuts.first(ups, MAX_USERS, "조각을 부르는 화면")) {
              if (traced < FEW && screen(indicator, source.front(p).file(), names, out, new HashSet<>())) traced++;
            }
          }
        }
        else if ("java".equals(f.getExtension())) {
          callers(f, up);
          java(f, names, out);
        }
        else for (VirtualFile mapper : mappers(f)) {
          if (begin.contains(mapper)) continue;
          begin.add(mapper);
          callers(mapper, up);
          out.computeIfAbsent(mapper, k -> new LinkedHashSet<>());
        }
      }
      Map<VirtualFile, Set<String>> down = new LinkedHashMap<>(out);
      up.keySet().removeAll(down.keySet());
      out.clear();
      out.putAll(up);
      out.putAll(down);
      fill(begin, up.keySet(), out);
      if (screens && begin.stream().noneMatch(CodeFlow::isFront)) fronts.addAll(screens(begin, out, names));
      if (!fronts.isEmpty() || begin.stream().anyMatch(CodeFlow::isFront)) {
        FrontSource source = FrontSource.read(project);
        Set<VirtualFile> all = new LinkedHashSet<>(begin);
        all.addAll(out.keySet());
        all.addAll(fronts);
        for (VirtualFile f : all) if (CodeFlow.isFront(f)) for (String p : source.flow().types(f.getPath(), MAX_USERS)) fronts.add(source.front(p).file());
        if (fresh) for (VirtualFile f : all) if (CodeFlow.isFront(f)) for (String p : source.flow().routes(f.getPath())) fronts.add(source.front(p).file());
      }
      for (VirtualFile f : fronts) out.putIfAbsent(f, Set.of());
      shared(begin, out, styles);
    }, indicator);
    List<Stop> stops = new ArrayList<>();
    out.forEach((f, uses) -> {
      String text = starts.contains(f) ? "" : ReadAction.compute(() -> f.isValid() ? MapperFiles.text(f) : "");
      if (!text.isEmpty()) stops.add(new Stop(f, text, uses, false));
    });
    styles.forEach((f, rules) -> stops.add(new Stop(f, rules, Set.of(), true)));
    return new Flow(stops, AiCuts.first(List.copyOf(broken), MAX_BROKEN, "컨트롤러를 못 찾은 주소"), parts);
  }

  /** 물어본 화면이 쓰는 다른 폴더의 공통 컴포넌트 · 함수를 out 에, 퍼블리싱 HTML 을 out 에, 쓰는 class 의 스타일을 styles 에 더한다. */
  private void shared(List<VirtualFile> begin, Map<VirtualFile, Set<String>> out, Map<VirtualFile, String> styles) {
    Set<String> screens = new LinkedHashSet<>();
    for (VirtualFile f : begin) if (CodeFlow.isFront(f)) screens.add(f.getPath());
    // 서버 쪽에서 시작했으면 이어진 첫 화면.
    if (screens.isEmpty()) for (VirtualFile f : out.keySet()) if (screens.isEmpty() && CodeFlow.isFront(f) && SCREEN.matcher(f.getName()).matches()) screens.add(f.getPath());
    if (screens.isEmpty()) return;
    FrontSource source = FrontSource.read(project);
    FrontFlow flow = source.flow();
    Set<String> used = new LinkedHashSet<>();
    for (String p : screens) {
      for (String c : flow.commons(p, MAX_COMMONS)) {
        out.putIfAbsent(source.front(c).file(), Set.of());
        // 버튼 · 표의 class 는 공통 컴포넌트 안에 있다.
        used.addAll(Publish.classes(source.text(c)));
      }
      if (source.text(p) != null) used.addAll(Publish.classes(source.text(p)));
      for (String part : flow.parts(p)) used.addAll(Publish.classes(source.text(part)));
    }
    if (used.isEmpty()) return;
    String html = Publish.markup(source, source.all(), screens.iterator().next(), used);
    if (html != null) out.putIfAbsent(source.front(html).file(), Set.of());
    Publish.styles(source.extras(), used, MAX_STYLES).forEach((p, rules) -> {
      VirtualFile f = LocalFileSystem.getInstance().findFileByPath(p);
      if (f != null && !begin.contains(f)) styles.put(f, rules);
    });
  }

  /** 새로 만드는 기능이 본뜰 만한 화면(화면이 없는 프로젝트면 컨트롤러) 파일들. 좋은 것부터. */
  public List<VirtualFile> samples(ProgressIndicator indicator, String question, int limit) {
    List<Samples.File> files = new ArrayList<>();
    ProgressManager.getInstance().runProcess(() -> {
      for (CodeFlow.Front f : FrontSource.read(project).fronts()) files.add(new Samples.File(f.file().getPath(), f.text().length()));
      files.addAll(CodeFlow.read(project, () -> {
        List<Samples.File> java = new ArrayList<>();
        for (VirtualFile f : FilenameIndex.getAllFilesByExt(project, "java", GlobalSearchScope.projectScope(project))) {
          if (f.getName().endsWith("Controller.java") && SourceFinder.source(f)) java.add(new Samples.File(f.getPath(), (int)f.getLength()));
        }
        return java;
      }));
    }, indicator);
    List<VirtualFile> out = new ArrayList<>();
    for (String p : Samples.best(files, question, limit)) {
      VirtualFile f = LocalFileSystem.getInstance().findFileByPath(p);
      if (f != null) out.add(f);
    }
    return out;
  }

  /** 물어본 매퍼 XML 의 매퍼 인터페이스. 매퍼가 아니면 빈 목록. */
  private List<VirtualFile> mappers(VirtualFile xml) {
    return CodeFlow.read(project, () -> {
      String text = !xml.isValid() || !"xml".equalsIgnoreCase(xml.getExtension()) ? "" : MapperFiles.text(xml);
      String namespace = MapperDoc.isMapperText(text) ? MapperDoc.parse(text).namespace : null;
      List<VirtualFile> out = new ArrayList<>();
      if (namespace == null || namespace.isBlank()) return out;
      for (PsiClass c : JavaPsiFacade.getInstance(project).findClasses(namespace.strip(), GlobalSearchScope.projectScope(project))) {
        VirtualFile f = c.getContainingFile().getVirtualFile();
        if (f != null && SourceFinder.source(f)) out.add(f);
      }
      return out;
    });
  }

  /** 컨트롤러들의 API 를 부르는 화면과 API 파일들. names 에 이름이 나온 메서드의 것부터. */
  private List<VirtualFile> screens(List<VirtualFile> starts, Map<VirtualFile, Set<String>> out, Set<String> names) {
    List<CodeFlow.Api> apis = CodeFlow.read(project, () -> {
      List<CodeFlow.Api> asked = new ArrayList<>();
      List<CodeFlow.Api> rest = new ArrayList<>();
      CodeFlow.Run run = new CodeFlow.Run(project);
      Set<VirtualFile> all = new LinkedHashSet<>(starts);
      all.addAll(out.keySet());
      for (VirtualFile f : all) {
        if (!f.isValid() || !(PsiManager.getInstance(project).findFile(f) instanceof PsiJavaFile java)) continue;
        for (PsiClass c : java.getClasses()) {
          if (!run.isController(c)) continue;
          for (PsiMethod m : c.getMethods()) {
            String name = m.getName().toLowerCase(Locale.ROOT);
            if (starts.contains(f) || out.getOrDefault(f, Set.of()).contains(name)) (names.contains(name) ? asked : rest).addAll(run.apisOf(m));
          }
        }
      }
      asked.addAll(rest);
      return asked;
    });
    if (apis.isEmpty()) return List.of();
    FrontSource source = FrontSource.read(project);
    source.prepare();
    FrontFlow flow = source.flow();
    Set<String> found = new LinkedHashSet<>();
    Set<String> scripts = new LinkedHashSet<>();
    if (apis.size() > MAX_STARTS) {
      List<String> past = new ArrayList<>();
      for (CodeFlow.Api api : apis.subList(MAX_STARTS, apis.size())) past.add(api.where());
      AiCuts.left("화면을 찾는 API " + MAX_STARTS + "개", past);
    }
    for (CodeFlow.Api api : apis.subList(0, Math.min(apis.size(), MAX_STARTS))) {
      for (FrontSource.Use u : source.calls(api)) {
        String p = u.front().file().getPath();
        if (!SCRIPTS.contains(String.valueOf(u.front().file().getExtension()).toLowerCase(Locale.ROOT))) found.add(p);
        else scripts.add(p);
      }
    }
    List<String> direct = AiCuts.first(List.copyOf(found), MAX_SCREENS, "API 를 부르는 화면");
    List<String> api = AiCuts.first(List.copyOf(scripts), MAX_SCREENS, "API 를 부르는 스크립트");
    Set<VirtualFile> list = new LinkedHashSet<>();
    for (String p : api) list.add(source.front(p).file());
    for (String p : api) for (String up : flow.screens(p, MAX_USERS)) list.add(source.front(up).file());
    for (String p : direct) {
      list.add(source.front(p).file());
      for (String part : flow.parts(p)) list.add(source.front(part).file());
      for (String up : flow.screens(p, MAX_USERS)) list.add(source.front(up).file());
    }
    return List.copyOf(list);
  }

  /** 서버를 부르는 것을 하나도 못 찾았으면 false. */
  private boolean screen(ProgressIndicator indicator, VirtualFile file, Set<String> names, Map<VirtualFile, Set<String>> out, Set<String> broken) {
    FixFind.Traced t = find.trace(indicator, file, FixFind.REACH, false);
    if (t == null) return false;
    List<FixFind.Link> links = new ArrayList<>();
    List<FixFind.Link> unsure = new ArrayList<>();
    for (FixFind.Link l : t.links()) (l.api() != null && l.many() <= MAX_SAME_URL ? links : unsure).add(l);
    links.sort(Comparator.comparing((FixFind.Link l) -> !asked(l, names)).thenComparing(l -> !l.call().sure()));
    if (links.size() > MAX_STARTS) {
      List<String> past = new ArrayList<>();
      for (FixFind.Link l : links.subList(MAX_STARTS, links.size())) past.add(UrlMatch.display(String.join(" | ", l.call().urls())));
      AiCuts.left("화면이 부르는 API " + MAX_STARTS + "개", past);
    }
    for (FixFind.Link l : links.subList(0, Math.min(links.size(), MAX_STARTS))) {
      List<FixTrace.Place> places = new ArrayList<>(t.screensOf().getOrDefault(l, List.of()));
      places.addAll(find.server(t, l.api()).places());
      add(places, out);
    }
    // 주소로 못 정한 것은 API 함수가 있는 화면 쪽 파일을 보내고, 이름으로 컨트롤러를 찾는다.
    Set<FrontFlow.Call> done = new HashSet<>();
    for (FixFind.Link l : unsure) {
      if (!done.add(l.call())) continue;
      if (done.size() > MAX_STARTS) {
        AiCuts.note("컨트롤러를 이름으로 찾는 API " + MAX_STARTS + "개", "따라가지 않은 것: " + UrlMatch.display(String.join(" | ", l.call().urls())));
        continue;
      }
      add(new ArrayList<>(t.screensOf().getOrDefault(l, List.of())), out);
      List<String> known = new ArrayList<>();
      for (int k = l.call().trail().size() - 1; k > 0; k--) {
        FrontFlow.Site s = l.call().trail().get(k);
        if (s.name().matches("[\\w$]+")) known.add(s.name());
      }
      if (!l.call().trail().isEmpty()) known.add(base(l.call().trail().get(l.call().trail().size() - 1).path()));
      if (!guess(known, out) && l.call().sure()) broken.add((known.isEmpty() ? "" : known.get(0) + " ") + "(" + UrlMatch.display(String.join(" | ", l.call().urls())) + ")");
    }
    for (FrontFlow.Lost l : t.lost()) {
      VirtualFile f = LocalFileSystem.getInstance().findFileByPath(l.path());
      if (f != null && SourceFinder.source(f)) out.computeIfAbsent(f, k -> new LinkedHashSet<>()).add(l.name().toLowerCase(Locale.ROOT));
      if (!guess(List.of(l.name(), base(l.path())), out)) broken.add(l.name());
    }
    return !t.links().isEmpty() || !t.lost().isEmpty();
  }

  private static String base(String path) {
    String file = path.substring(path.lastIndexOf('/') + 1);
    return file.replaceFirst("\\..*$", "");
  }

  /** names 의 낱말로 된 컨트롤러를 찾아 그 메서드부터 따라간다. 없으면 false. */
  private boolean guess(List<String> names, Map<VirtualFile, Set<String>> out) {
    List<FixTrace.Place> places = CodeFlow.read(project, () -> {
      List<FixTrace.Place> found = new ArrayList<>();
      CodeFlow.Run run = new CodeFlow.Run(project);
      for (String name : NameGuess.controllers(names)) {
        for (PsiClass c : PsiShortNamesCache.getInstance(project).getClassesByName(name, GlobalSearchScope.projectScope(project))) {
          if (!run.isController(c)) continue;
          List<String> all = new ArrayList<>();
          for (PsiMethod m : c.getMethods()) if (!run.apisOf(m).isEmpty()) all.add(m.getName());
          List<String> pick = NameGuess.methods(names.get(0), name, all);
          for (PsiMethod m : c.getMethods()) {
            if (pick.indexOf(m.getName()) >= 0 && pick.indexOf(m.getName()) < MAX_GUESSED && !run.apisOf(m).isEmpty()) found.addAll(FixTrace.of(project, m).places());
          }
        }
        if (!found.isEmpty()) break;
      }
      return found;
    });
    add(places, out);
    return !places.isEmpty();
  }

  /**
   * 지나가는 메서드가 쓰는 서비스 · 매퍼 · XML · DTO 가운데 빠진 파일을 이름으로 채운다.
   * 라이브러리를 못 읽은 모듈은 호출이 풀리지 않아 흐름이 중간에서 끊기는데, 필드의 타입 이름은 그래도 읽힌다.
   * callers(물어본 파일을 부르기만 하는 파일)에서는 물어본 파일과 같은 업무의 것만 따라간다.
   */
  private void fill(List<VirtualFile> starts, Set<VirtualFile> callers, Map<VirtualFile, Set<String>> out) {
    Map<VirtualFile, Set<String>> before = new LinkedHashMap<>();
    out.forEach((f, uses) -> before.put(f, new LinkedHashSet<>(uses)));
    List<Path> work = new ArrayList<>();
    for (VirtualFile f : starts) work.add(f.toNioPath());
    Map<VirtualFile, Set<String>> all = CodeFlow.read(project, () -> {
      Map<VirtualFile, Set<String>> now = new LinkedHashMap<>();
      before.forEach((f, uses) -> now.put(f, new LinkedHashSet<>(uses)));
      Map<VirtualFile, Set<String>> dtos = new LinkedHashMap<>();
      Map<VirtualFile, Set<String>> utils = new LinkedHashMap<>();
      Deque<VirtualFile> todo = new ArrayDeque<>(now.keySet());
      for (VirtualFile f : starts) if ("java".equals(f.getExtension())) todo.addFirst(f);
      while (!todo.isEmpty() && now.size() < before.size() + MAX_FILLED) {
        VirtualFile f = todo.poll();
        if (!f.isValid() || !(PsiManager.getInstance(project).findFile(f) instanceof PsiJavaFile java)) continue;
        Set<String> uses = starts.contains(f) ? Set.of() : now.getOrDefault(f, Set.of());
        boolean caller = callers.contains(f);
        for (PsiClass c : java.getClasses()) {
          if (c.isInterface() && c.getQualifiedName() != null) for (VirtualFile xml : MapperFiles.xmlFor(project, c.getQualifiedName())) if (SourceFinder.source(xml)) now.computeIfAbsent(xml, k -> new LinkedHashSet<>()).addAll(uses);
          for (PsiMethod m : c.getMethods()) {
            // 물어본 파일은 모든 메서드를, 이어진 파일은 지나가는 메서드만 본다.
            if (!starts.contains(f) && !uses.contains(m.getName().toLowerCase(Locale.ROOT))) continue;
            ProgressManager.checkCanceled();
            Map<VirtualFile, Set<String>> own = caller ? new LinkedHashMap<>() : dtos;
            types(m, java, own);
            if (caller) own.forEach((to, none) -> {
              if (AiParts.sameWork(to.toNioPath(), work)) dtos.putIfAbsent(to, none);
            });
            if (m.getBody() == null) continue;
            String body = m.getBody().getText();
            // 유틸이 null 을 돌려주는지는 몸을 봐야 안다.
            Matcher at = STATIC.matcher(body);
            while (at.find()) {
              PsiClass util = byName(at.group(1), java);
              VirtualFile to = util == null ? null : util.getContainingFile().getVirtualFile();
              if (to != null && !to.equals(f) && SourceFinder.source(to) && (!caller || AiParts.sameWork(to.toNioPath(), work))) utils.computeIfAbsent(to, k -> new LinkedHashSet<>()).add(at.group(2).toLowerCase(Locale.ROOT));
            }
            for (PsiField field : c.getFields()) {
              PsiTypeElement type = field.getTypeElement();
              PsiJavaCodeReferenceElement ref = type == null ? null : type.getInnermostComponentReferenceElement();
              if (ref == null || ref.getReferenceName() == null || !LAYER.matcher(ref.getReferenceName()).matches()) continue;
              Set<String> called = new LinkedHashSet<>();
              Matcher call = Pattern.compile("(?<![\\w$])" + Pattern.quote(field.getName()) + "\\s*\\.\\s*(\\w+)\\s*\\(").matcher(body);
              while (call.find()) called.add(call.group(1).toLowerCase(Locale.ROOT));
              if (called.isEmpty()) continue;
              for (PsiClass target : withImpls(byName(ref.getReferenceName(), java))) {
                VirtualFile to = target.getContainingFile().getVirtualFile();
                if (to == null || !SourceFinder.source(to) || caller && !AiParts.sameWork(to.toNioPath(), work)) continue;
                Set<String> had = now.computeIfAbsent(to, k -> new LinkedHashSet<>());
                if (had.addAll(called)) todo.add(to);
              }
            }
          }
        }
      }
      utils.forEach((f, uses) -> now.computeIfAbsent(f, k -> new LinkedHashSet<>()).addAll(uses));
      dtos.forEach((f, uses) -> now.putIfAbsent(f, uses));
      return now;
    });
    out.putAll(all);
  }

  /** 물어본 자바 파일을 부르는 컨트롤러 · 서비스들. 값을 앞에서 막고 있는지는 부르는 쪽에 있다. */
  private void callers(VirtualFile file, Map<VirtualFile, Set<String>> out) {
    out.putAll(CodeFlow.read(project, () -> {
      Map<VirtualFile, Set<String>> found = new LinkedHashMap<>();
      if (!file.isValid() || !(PsiManager.getInstance(project).findFile(file) instanceof PsiJavaFile java)) return found;
      List<PsiClass> now = List.of(java.getClasses());
      for (PsiClass c : now) if (!c.isInterface() && c.getName() != null && !LAYER.matcher(c.getName()).matches() && !c.getName().endsWith("Controller")) carriers(c, file, found);
      for (int step = 0; step < CALLER_STEPS && !now.isEmpty(); step++) {
        Set<PsiClass> types = new LinkedHashSet<>();
        for (PsiClass c : now) {
          if (c.getName() == null || !LAYER.matcher(c.getName()).matches()) continue;
          types.add(c);
          for (PsiClass i : c.getInterfaces()) {
            VirtualFile f = i.getContainingFile() == null ? null : i.getContainingFile().getVirtualFile();
            if (f != null && SourceFinder.source(f)) types.add(i);
          }
        }
        List<PsiClass> next = new ArrayList<>();
        for (PsiClass t : types) {
          ReferencesSearch.search(t, GlobalSearchScope.projectScope(project)).forEach(r -> {
            ProgressManager.checkCanceled();
            PsiField field = PsiTreeUtil.getParentOfType(r.getElement(), PsiField.class);
            PsiClass user = field == null ? null : field.getContainingClass();
            VirtualFile f = user == null ? null : user.getContainingFile().getVirtualFile();
            if (f == null || f.equals(file) || !SourceFinder.source(f) || found.containsKey(f)) return true;
            Set<String> uses = new LinkedHashSet<>();
            for (PsiMethod m : user.getMethods()) if (m.getBody() != null && m.getBody().getText().contains(field.getName() + ".")) uses.add(m.getName().toLowerCase(Locale.ROOT));
            found.put(f, uses);
            next.add(user);
            return found.size() < MAX_CALLERS;
          });
        }
        now = next;
      }
      return found;
    }));
  }

  /** DTO 를 받거나 돌려주는 매퍼 · 서비스 · 컨트롤러와 그 메서드들. 여러 업무가 쓰는 DTO 면 같은 업무의 것만. */
  private void carriers(PsiClass dto, VirtualFile file, Map<VirtualFile, Set<String>> out) {
    Map<VirtualFile, Set<String>> found = new LinkedHashMap<>();
    ReferencesSearch.search(dto, GlobalSearchScope.projectScope(project)).forEach(r -> {
      ProgressManager.checkCanceled();
      PsiMethod m = PsiTreeUtil.getParentOfType(r.getElement(), PsiMethod.class);
      PsiClass in = m == null ? null : m.getContainingClass();
      VirtualFile f = in == null || in.getName() == null ? null : in.getContainingFile().getVirtualFile();
      if (f == null || f.equals(file) || !SourceFinder.source(f) || !LAYER.matcher(in.getName()).matches() && !in.getName().endsWith("Controller")) return true;
      found.computeIfAbsent(f, k -> new LinkedHashSet<>()).add(m.getName().toLowerCase(Locale.ROOT));
      return found.size() < MAX_FILLED;
    });
    List<String> past = new ArrayList<>();
    if (found.size() >= MAX_FILLED) AiCuts.note("DTO 를 쓰는 곳 " + MAX_FILLED + "개", file.getName() + " 을 쓰는 곳을 여기까지만 찾음");
    if (found.size() > MAX_CALLERS) {
      for (VirtualFile f : List.copyOf(found.keySet())) if (!AiParts.sameWork(f.toNioPath(), List.of(file.toNioPath()))) {
        found.remove(f);
        past.add(f.getName());
      }
    }
    found.forEach((f, uses) -> {
      if (out.size() < MAX_CALLERS) out.put(f, uses);
      else past.add(f.getName());
    });
    AiCuts.left("DTO 를 쓰는 곳 " + MAX_CALLERS + "개", past);
  }

  /** 메서드가 받고 돌려주는 프로젝트 클래스들(DTO). */
  private void types(PsiMethod m, PsiJavaFile from, Map<VirtualFile, Set<String>> out) {
    List<PsiElement> at = new ArrayList<>();
    if (m.getReturnTypeElement() != null) at.add(m.getReturnTypeElement());
    for (PsiParameter p : m.getParameterList().getParameters()) if (p.getTypeElement() != null) at.add(p.getTypeElement());
    for (PsiElement e : at) {
      for (PsiJavaCodeReferenceElement ref : PsiTreeUtil.findChildrenOfType(e, PsiJavaCodeReferenceElement.class)) {
        PsiClass c = ref.getReferenceName() == null ? null : byName(ref.getReferenceName(), from);
        VirtualFile f = c == null ? null : c.getContainingFile().getVirtualFile();
        if (f != null && SourceFinder.source(f) && out.size() < MAX_FILLED) out.putIfAbsent(f, new LinkedHashSet<>());
      }
    }
  }

  /** from 이 쓰는 그 이름의 프로젝트 클래스. 여럿인데 import · 패키지로 못 고르면 null. */
  private @Nullable PsiClass byName(String name, PsiJavaFile from) {
    PsiClass[] all = PsiShortNamesCache.getInstance(project).getClassesByName(name, GlobalSearchScope.projectScope(project));
    if (all.length == 1) return all[0];
    String text = from.getText();
    for (PsiClass c : all) if (c.getQualifiedName() != null && text.contains("import " + c.getQualifiedName() + ";")) return c;
    for (PsiClass c : all) if (c.getContainingFile() instanceof PsiJavaFile j && j.getPackageName().equals(from.getPackageName())) return c;
    return null;
  }

  private static List<PsiClass> withImpls(@Nullable PsiClass c) {
    if (c == null) return List.of();
    List<PsiClass> out = new ArrayList<>(List.of(c));
    if (c.isInterface()) ClassInheritorsSearch.search(c, GlobalSearchScope.projectScope(c.getProject()), true).forEach(impl -> {
      if (!impl.isInterface()) out.add(impl);
      return out.size() <= MAX_IMPLS;
    });
    return out;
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
      if (methods.size() > MAX_STARTS) {
        List<String> past = new ArrayList<>();
        for (PsiMethod m : methods.subList(MAX_STARTS, methods.size())) past.add(m.getName());
        AiCuts.left(file.getName() + " 에서 따라가는 메서드 " + MAX_STARTS + "개", past);
      }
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
