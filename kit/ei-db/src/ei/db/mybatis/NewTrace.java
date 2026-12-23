package ei.db.mybatis;

import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.impl.LoadTextUtil;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ProjectFileIndex;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiImportStatement;
import com.intellij.psi.PsiJavaCodeReferenceElement;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiManager;
import com.intellij.psi.PsiMember;
import com.intellij.psi.PsiReference;
import com.intellij.psi.PsiTypeParameter;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.search.searches.ReferencesSearch;
import com.intellij.psi.util.PsiTreeUtil;
import ei.db.EiDbBundle;
import ei.db.front.FixSpot.Kind;
import ei.db.front.FrontFlow;
import ei.db.front.FrontSpots;
import ei.db.front.NameSwap;
import ei.db.gen.Merge;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 「새로 만들기」의 본보기: 화면 하나가 쓰는 화면 · 스크립트 · 컨트롤러 · 서비스 · 매퍼 · 쿼리 · DTO 파일들을 모으고, 이름을 바꾼 초안을 만든다.
 * 복사하지 않는 파일을 가리키는 이름은 그대로 두어 초안이 컴파일되게 한다.
 */
final class NewTrace {
  /** 만드는 차례. 뒤의 것이 앞의 것을 쓴다. */
  enum Layer { DTO, QUERY, MAPPER, SERVICE, CONTROLLER, SCRIPT, SCREEN }

  /**
   * 글에서 다른 파일을 가리키는 자리. owner 는 그 파일 경로(프로젝트 밖이면 빈 글, 「pkg:」 로 시작하면 통째로 import 한 패키지).
   * fqn 은 import 없이 쓴 클래스의 전체 이름(아니면 null).
   */
  record Ref(int from, int to, String owner, @Nullable String fqn) {}

  /** 본보기 파일 하나. root 는 이름을 바꾸지 않는 앞쪽 폴더, relative 는 그 뒤. mine 이면 처음에 체크한다. packageName 은 자바 파일만. */
  record Source(VirtualFile file, String root, String relative, Layer layer, boolean last, String text, List<Ref> refs, @Nullable String packageName, boolean mine) {
    String path() { return file.getPath(); }
    boolean code() { return relative.endsWith(".java") || relative.endsWith(".xml"); }
  }

  /** 모은 것. name 은 짐작한 본보기 이름, elsewhere 는 본보기 화면을 적은 다른 파일들(라우터 · 메뉴). */
  record Sample(String start, String name, List<Source> sources, List<String> elsewhere, boolean cut) {}

  private static final int MAX_FILES = 60;
  private static final int MAX_ELSEWHERE = 5;
  /** 이름을 바꾸지 않는 폴더의 끝. */
  private static final List<String> ROOTS = List.of("/src/main/java/", "/src/main/resources/", "/webapp/", "/WebContent/", "/src/");
  private static final Pattern CLASS_NAME = Pattern.compile("\\b[a-z]\\w*(?:\\.\\w+)*\\.[A-Z]\\w*|(?<=(?:type|Type)=\")[\\w$]+(?=\")");
  private static final Pattern SCREENS = Pattern.compile("(?i)\\.(?:vue|jsx|tsx|html?|jspf?)$");
  private static final String PACKAGE = "pkg:";

  private final Project project;
  private final FixFind find;
  private final Map<String, Set<Kind>> kinds = new LinkedHashMap<>();
  private FrontSource source;
  private FrontFlow flow;

  NewTrace(Project project, FixFind find) {
    this.project = project;
    this.find = find;
  }

  /** screen 을 본보기로 모은다. name 이 비면 파일 이름들에서 짐작한다. 화면 파일이 아니면 null. */
  @Nullable Sample of(ProgressIndicator indicator, VirtualFile screen, String name) {
    FixFind.Traced t = find.trace(indicator, screen, FixFind.WHOLE, false);
    if (t == null) return null;
    source = FrontSource.read(project);
    flow = source.flow();
    kinds.computeIfAbsent(screen.getPath(), k -> EnumSet.noneOf(Kind.class)).add(Kind.SCREEN);
    boolean cut = t.cut();
    for (FixTrace.Place p : t.screens()) add(p);
    for (FixFind.Link l : t.links()) {
      if (l.api() == null || l.many() > 1) continue;
      for (FixTrace.Place p : t.screensOf().getOrDefault(l, List.of())) add(p);
      indicator.setText(EiDbBundle.message("codeflow.fix.step.server", l.api().label()));
      FixTrace.Result r = find.server(t, l.api());
      cut |= r.cut();
      for (FixTrace.Place p : r.places()) add(p);
    }
    List<String> names = new ArrayList<>();
    for (String p : kinds.keySet()) names.add(p.substring(p.lastIndexOf('/') + 1));
    String stem = name.isBlank() ? NameSwap.guess(names) : name;
    if (stem.isEmpty()) return new Sample(screen.getName(), "", List.of(), List.of(), cut);

    indicator.setText(EiDbBundle.message("codeflow.new.step.files"));
    NameSwap probe = new NameSwap(stem, stem + PROBE, "", "");
    Map<String, Source> out = new LinkedHashMap<>();
    Set<String> seen = new LinkedHashSet<>(kinds.keySet());
    ArrayDeque<String> todo = new ArrayDeque<>(seen);
    while (!todo.isEmpty()) {
      ProgressManager.checkCanceled();
      String path = todo.poll();
      Source s = read(path, probe, screen);
      if (s == null) continue;
      if (out.size() >= MAX_FILES) {
        cut = true;
        break;
      }
      out.put(path, s);
      for (Ref r : s.refs()) {
        if (!r.owner().isEmpty() && !r.owner().startsWith(PACKAGE) && probe.in(r.owner().substring(r.owner().lastIndexOf('/') + 1)) && seen.add(r.owner())) todo.add(r.owner());
      }
    }
    List<Source> list = new ArrayList<>();
    for (Source s : out.values()) list.add(kept(s, out.keySet(), probe));
    list.sort(Comparator.comparing(Source::layer).thenComparing(Source::last).thenComparing(Source::path));
    return new Sample(screen.getName(), stem, list, elsewhere(screen, out.keySet()), cut);
  }

  /** 이름이 드는지 볼 때만 쓰는 새 이름의 꼬리. */
  private static final String PROBE = "Copy";

  private void add(FixTrace.Place p) {
    String path = p.key().replaceFirst("#.*$", "").replaceFirst(":\\d+$", "");
    kinds.computeIfAbsent(path, k -> EnumSet.noneOf(Kind.class)).add(p.spot().kind());
  }

  /** 파일 하나를 읽는다. 새 이름으로 바꿔도 경로가 그대로면(공통 파일) null. */
  private @Nullable Source read(String path, NameSwap probe, VirtualFile screen) {
    return CodeFlow.read(project, () -> {
      VirtualFile f = LocalFileSystem.getInstance().findFileByPath(path);
      if (f == null || f.isDirectory()) return null;
      String root = root(f);
      String relative = path.substring(root.length());
      if (probe.file(relative).equals(relative)) return null;
      Document doc = FileDocumentManager.getInstance().getCachedDocument(f);
      String text = (doc != null ? doc.getImmutableCharSequence() : LoadTextUtil.loadText(f)).toString();
      PsiFile psi = PsiManager.getInstance(project).findFile(f);
      List<Ref> refs = new ArrayList<>();
      String pkg = null;
      boolean isInterface = false;
      if (psi instanceof PsiJavaFile java) {
        pkg = java.getPackageName();
        javaRefs(java, refs);
        isInterface = java.getClasses().length > 0 && java.getClasses()[0].isInterface();
      }
      else if (relative.endsWith(".xml")) xmlRefs(f, text, refs);
      else for (FrontSpots.Ref r : FrontSpots.refs(flow, path)) refs.add(new Ref(r.from(), r.to(), r.owner(), null));
      Set<Kind> k = kinds.getOrDefault(path, Set.of());
      return new Source(f, root, relative, layer(relative, k, isInterface, java(psi)), f.equals(screen) || java(psi) && !isInterface, text, refs, pkg, true);
    });
  }

  private static boolean java(@Nullable PsiFile f) { return f instanceof PsiJavaFile; }

  private static Layer layer(String relative, Set<Kind> k, boolean isInterface, boolean java) {
    if (relative.endsWith(".xml")) return Layer.QUERY;
    if (!java) return SCREENS.matcher(relative).find() ? Layer.SCREEN : Layer.SCRIPT;
    if (k.contains(Kind.CONTROLLER)) return Layer.CONTROLLER;
    if (k.contains(Kind.MAPPER) || k.contains(Kind.REPOSITORY)) return Layer.MAPPER;
    return k.contains(Kind.SERVICE) || k.contains(Kind.METHOD) || k.contains(Kind.REMOTE) || k.isEmpty() && isInterface ? Layer.SERVICE : Layer.DTO;
  }

  /**
   * 처음에 체크할지 정한다. 이름에 본보기 이름이 든 것은 이 기능의 것이다. 이름이 그대로인 클래스와, 다른 기능도 쓰는 DTO · 열거형은 체크하지 않는다(새 파일이 본보기 것을 같이 쓴다).
   */
  private Source kept(Source s, Set<String> sample, NameSwap probe) {
    return CodeFlow.read(project, () -> {
      if (!s.file().isValid()) return s;
      boolean named = probe.in(s.file().getNameWithoutExtension());
      PsiClass c = s.packageName() == null ? null : first(s.file());
      boolean mine;
      // 클래스 이름이 그대로면 스프링 빈 · MyBatis 별칭이 본보기 것과 겹친다.
      if (c != null) mine = named && (!c.isEnum() && (kinds.containsKey(s.path()) || c.isInterface()) || !usedOutside(c, sample));
      else if (s.code()) mine = named || kinds.containsKey(s.path());
      else mine = kinds.containsKey(s.path()) && (named || s.layer() == Layer.SCREEN) || !usedOutside(s, sample);
      return new Source(s.file(), s.root(), s.relative(), s.layer(), s.last(), s.text(), s.refs(), s.packageName(), mine);
    });
  }

  private @Nullable PsiClass first(VirtualFile f) {
    return PsiManager.getInstance(project).findFile(f) instanceof PsiJavaFile j && j.getClasses().length > 0 ? j.getClasses()[0] : null;
  }

  private static boolean usedOutside(PsiClass c, Set<String> sample) {
    return !ReferencesSearch.search(c, GlobalSearchScope.projectScope(c.getProject())).forEach((PsiReference r) -> {
      ProgressManager.checkCanceled();
      PsiFile f = r.getElement().getContainingFile();
      return f == null || f.getVirtualFile() == null || sample.contains(f.getVirtualFile().getPath());
    });
  }

  private boolean usedOutside(Source s, Set<String> sample) {
    String word = s.file().getNameWithoutExtension();
    if (GENERIC_FILE.matcher(word).matches()) return false;
    for (String p : source.withWord(word)) if (!sample.contains(p)) return true;
    return false;
  }

  private static final Pattern GENERIC_FILE = Pattern.compile("(?i)index|main|list|detail|form|view|edit");

  /** 이름을 바꾸지 않는 앞쪽 폴더(빗금까지). 저장소 · 모듈 폴더 이름에 본보기 이름이 들어도 새 파일은 같은 모듈에 만든다. */
  private String root(VirtualFile f) {
    ProjectFileIndex index = ProjectFileIndex.getInstance(project);
    VirtualFile src = index.getSourceRootForFile(f);
    if (src != null && !src.equals(f)) return src.getPath() + "/";
    String path = f.getPath();
    for (String r : ROOTS) {
      int at = path.lastIndexOf(r);
      if (at >= 0) return path.substring(0, at + r.length());
    }
    VirtualFile content = index.getContentRootForFile(f);
    return (content == null || content.equals(f) ? f.getParent().getPath() : content.getPath()) + "/";
  }

  // ---------------------------------------------------------------- 다른 파일을 가리키는 자리

  private void javaRefs(PsiJavaFile file, List<Ref> out) {
    Set<String> imported = new LinkedHashSet<>();
    if (file.getImportList() != null) {
      for (PsiImportStatement i : file.getImportList().getImportStatements()) {
        PsiJavaCodeReferenceElement ref = i.getImportReference();
        if (ref == null || i.getQualifiedName() == null) continue;
        if (i.isOnDemand()) out.add(new Ref(ref.getTextRange().getStartOffset(), ref.getTextRange().getEndOffset(), PACKAGE + i.getQualifiedName(), null));
        else imported.add(i.getQualifiedName());
      }
    }
    for (PsiJavaCodeReferenceElement ref : PsiTreeUtil.findChildrenOfType(file, PsiJavaCodeReferenceElement.class)) {
      PsiElement target = ref.resolve();
      if (!(target instanceof PsiMember m) || target instanceof PsiTypeParameter) continue;
      PsiFile of = m.getContainingFile();
      if (of == null || of.equals(file)) continue;
      VirtualFile vf = of.getVirtualFile();
      boolean inside = vf != null && vf.isInLocalFileSystem() && ProjectFileIndex.getInstance(project).isInContent(vf);
      String owner = inside ? vf.getPath() : "";
      PsiElement name = ref.getReferenceNameElement();
      if (name == null) continue;
      // List<Order> 는 List 까지만이다.
      int from = (m instanceof PsiClass ? ref : name).getTextRange().getStartOffset();
      boolean bare = m instanceof PsiClass c && inside && !ref.isQualified() && c.getContainingClass() == null && !imported.contains(c.getQualifiedName());
      out.add(new Ref(from, name.getTextRange().getEndOffset(), owner, bare ? ((PsiClass)m).getQualifiedName() : null));
    }
  }

  private void xmlRefs(VirtualFile f, String text, List<Ref> out) {
    Matcher m = CLASS_NAME.matcher(text);
    while (m.find()) {
      PsiClass c = DtoFields.find(project, m.group(), f);
      VirtualFile vf = c == null || c.getContainingFile() == null ? null : c.getContainingFile().getVirtualFile();
      if (vf != null) out.add(new Ref(m.start(), m.end(), vf.isInLocalFileSystem() ? vf.getPath() : "", null));
    }
  }

  /** 본보기 화면을 적은 다른 화면 파일(라우터 · 메뉴)들. 새 화면도 여기에 등록해야 열린다. */
  private List<String> elsewhere(VirtualFile screen, Collection<String> sample) {
    String base = screen.getNameWithoutExtension();
    VirtualFile dir = screen.getParent();
    boolean generic = GENERIC_FILE.matcher(base).matches() && dir != null;
    Pattern at = Pattern.compile("/" + Pattern.quote(generic ? dir.getName() + (base.equalsIgnoreCase("index") ? "" : "/" + base) : base) + "(?=['\"`./])");
    List<String> out = new ArrayList<>();
    for (String p : source.withWord(generic ? dir.getName() : base)) {
      ProgressManager.checkCanceled();
      if (out.size() < MAX_ELSEWHERE && !sample.contains(p) && at.matcher(String.valueOf(source.text(p))).find()) out.add(p);
    }
    return out;
  }

  // ---------------------------------------------------------------- 초안

  static String target(Source s, NameSwap swap) { return s.root() + swap.file(s.relative()); }

  /** 이름을 바꾼 초안. copied 는 새로 만드는(또는 이미 만든) 본보기 파일들이다. 그 밖의 것을 가리키는 이름은 그대로 둔다. */
  static String draft(Source s, NameSwap swap, Collection<Source> copied) {
    Set<String> now = new LinkedHashSet<>();
    for (Source c : copied) {
      now.add(c.path());
      if (c.packageName() != null) now.add(PACKAGE + c.packageName());
    }
    List<NameSwap.Keep> keep = new ArrayList<>();
    Set<String> imports = new LinkedHashSet<>();
    for (Ref r : s.refs()) {
      if (now.contains(r.owner())) continue;
      keep.add(new NameSwap.Keep(r.from(), r.to()));
      if (r.fqn() != null) imports.add(r.fqn());
    }
    String out = swap.apply(s.text(), s.code(), keep);
    boolean moved = !dir(s.relative()).equals(dir(swap.file(s.relative())));
    return s.packageName() == null || !moved || imports.isEmpty() ? out : Merge.addImports(out, new ArrayList<>(imports));
  }

  private static String dir(String path) { return path.substring(0, path.lastIndexOf('/') + 1); }
}
