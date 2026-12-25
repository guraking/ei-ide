package ei.db.mybatis;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.fileTypes.FileTypeManager;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ProjectFileIndex;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiClassType;
import com.intellij.psi.PsiComment;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiEnumConstant;
import com.intellij.psi.PsiErrorElement;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiImportList;
import com.intellij.psi.PsiImportStatementBase;
import com.intellij.psi.PsiJavaCodeReferenceElement;
import com.intellij.psi.PsiJavaDocumentedElement;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiManager;
import com.intellij.psi.PsiMember;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiModifierList;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.PsiTypeElement;
import com.intellij.psi.PsiTypeParameter;
import com.intellij.psi.PsiWhiteSpace;
import com.intellij.psi.javadoc.PsiDocComment;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.search.PsiShortNamesCache;
import com.intellij.psi.util.PsiTreeUtil;
import ei.db.EiDbBundle;
import ei.db.Notify;
import ei.db.ai.ide.RealMethods;
import ei.db.front.AiEdits;
import ei.db.front.NewFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * 「AI 대화」 답의 「파일에 적용」: 매퍼 XML 은 같은 id 의 문장, 자바는 같은 이름의 메서드 · 필드 자리만 바꾼 글을 만들어 {@link FixReview} 로 보인다.
 * 답에 없는 것은 지우지 않고, 파일은 사용자가 적용할 때만 바뀐다. 커밋은 하지 않는다.
 */
public final class AnswerApply {
  private static final String MEMBER_INDENT = "    ";

  /** 파일 하나와 답을 넣은 결과. */
  private record Merged(VirtualFile file, String before, AnswerMerge.Result now) {}

  private AnswerApply() {}

  /** 파일 전체로 고친 글을 넣는 창을 연다. before 는 고치기 전에 읽은 글. */
  public static void open(Project project, VirtualFile file, String before, String after) {
    String now = file.isValid() ? MapperFiles.text(file) : "";
    if (!now.equals(before)) {
      Notify.warning(project, now.equals(after) ? EiDbBundle.message("answerapply.same") : EiDbBundle.message("answerapply.moved", file.getName()));
      return;
    }
    new Task.Backgroundable(project, EiDbBundle.message("answerapply.progress"), true) {
      private FixReview.Answer row;

      @Override
      public void run(@NotNull ProgressIndicator indicator) {
        Merged m = new Merged(file, before, new AnswerMerge.Result(after, List.of(), List.of(), List.of()));
        row = new FixReview.Answer(file, path(project, file), before, after, state(project, m).calls(project, file.getName(), before, after, List.of(after)));
      }

      @Override
      public void onSuccess() { new FixReview(project, List.of(new FixReview.Edited(row)), () -> {}).show(); }
    }.queue();
  }

  /** 답의 자바 코드를 넣으면 원본에서 빠지는 것들. */
  public static List<String> lost(Project project, String code, @Nullable VirtualFile open) {
    List<String> out = new ArrayList<>();
    for (Merged m : merge(project, code, open)) out.addAll(AnswerLoss.of(m.file.getName(), m.before, m.now.text()));
    return out;
  }

  /** open 은 보고 있는 파일. */
  public static void open(Project project, String code, @Nullable VirtualFile open) {
    new Task.Backgroundable(project, EiDbBundle.message("answerapply.progress"), true) {
      private final List<FixReview.Answer> rows = new ArrayList<>();
      private boolean found;

      @Override
      public void run(@NotNull ProgressIndicator indicator) {
        List<Merged> all = ReadAction.nonBlocking(() -> merge(project, code, open)).withDocumentsCommitted(project).inSmartMode(project).wrapProgress(indicator).executeSynchronously();
        List<String> texts = new ArrayList<>();
        for (Merged m : all) texts.add(m.now.text());
        for (Merged m : all) {
          found = true;
          if (m.now.text().equals(m.before) && m.now.failed().isEmpty()) continue;
          rows.add(new FixReview.Answer(m.file, path(project, m.file), m.before, m.now.text(), state(project, m).calls(project, m.file.getName(), m.before, m.now.text(), texts)));
        }
      }

      @Override
      public void onSuccess() {
        if (rows.isEmpty()) {
          Notify.warning(project, EiDbBundle.message(found ? "answerapply.same" : "answerapply.nowhere"));
          return;
        }
        List<FixReview.Edited> edited = new ArrayList<>();
        for (FixReview.Answer a : rows) edited.add(new FixReview.Edited(a));
        new FixReview(project, edited, () -> {}).show();
      }
    }.queue();
  }

  /** 답이 새로 만드는 파일 하나. path 는 절대 경로, sample 은 인코딩 · 줄바꿈을 따를 파일. */
  public record Made(String path, VirtualFile sample, String code) {}

  /** 답에서 새로 만들 파일들(코드 → 파일). 이미 있는 파일과 자리를 못 정한 파일은 뺀다. near 는 보고 있는 파일 · 보낸 파일. 읽기 동작 안에서 부른다. */
  public static Map<String, Made> made(Project project, String answer, List<VirtualFile> near) {
    Map<String, Made> out = new LinkedHashMap<>();
    SourceFinder finder = new SourceFinder(project, Map.of(), near);
    AnswerNew.of(answer).forEach((code, said) -> {
      if (!finder.files(said).isEmpty() && (!said.contains("/") || SourceFinder.path(project, finder.files(said).get(0)).endsWith(said))) return;
      String path = finder.place(said);
      if (path == null || LocalFileSystem.getInstance().findFileByPath(path) != null) return;
      VirtualFile sample = finder.sample(LocalFileSystem.getInstance().findFileByPath(path.substring(0, path.lastIndexOf('/'))), path);
      if (sample == null && !near.isEmpty()) sample = near.get(0);
      if (sample != null) out.put(code, new Made(path, sample, code));
    });
    return out;
  }

  /** 답의 새 파일들을 만드는 창을 연다. at 은 처음에 고를 파일. 화면 스레드에서 부른다. */
  public static void create(Project project, List<Made> files, Made at) {
    List<FixReview.Edited> rows = new ArrayList<>();
    for (Made f : files) {
      if (LocalFileSystem.getInstance().refreshAndFindFileByPath(f.path) != null) continue;
      String name = f.path.substring(f.path.lastIndexOf('/') + 1);
      String text = f.code.stripTrailing() + "\n";
      List<String> notes = new ArrayList<>(AnswerLoss.of(name, "", text));
      int line = EditState.errorLine(project, name, FileTypeManager.getInstance().getFileTypeByFileName(name), text);
      if (line > 0) notes.add(EiDbBundle.message("codeflow.new.state.error", line));
      rows.add(new FixReview.Edited(new FixReview.Answer(f.sample, SourceFinder.path(project, f.path), "", text, new EditState(String.join(" · ", notes), !notes.isEmpty()), f.path)));
    }
    if (rows.isEmpty()) {
      Notify.warning(project, EiDbBundle.message("answerapply.exists"));
      return;
    }
    FixReview review = new FixReview(project, rows, () -> {});
    review.select(SourceFinder.path(project, at.path));
    review.show();
  }

  private static EditState state(Project project, Merged m) {
    List<String> out = new ArrayList<>();
    AnswerMerge.Result r = m.now;
    if (!r.changed().isEmpty()) out.add(EiDbBundle.message("answerapply.changed", String.join(", ", r.changed())));
    if (!r.added().isEmpty()) out.add(EiDbBundle.message("answerapply.added", String.join(", ", r.added())));
    int good = out.size();
    if (!r.failed().isEmpty()) out.add(EiDbBundle.message("answerapply.failed", String.join(", ", r.failed())));
    int line = EditState.errorLine(project, m.file, r.text());
    if (line > 0) out.add(EiDbBundle.message("codeflow.new.state.error", line));
    if (AiEdits.elided(m.before, r.text())) out.add(EiDbBundle.message("answerapply.elided"));
    List<String> gone = AnswerLoss.of(m.file.getName(), m.before, r.text());
    if (!gone.isEmpty()) out.add(EiDbBundle.message("ai.lost", String.join(" / ", gone)));
    List<String> lost = m.file.getName().endsWith(".java") ? NewFile.lost(m.before, r.text()) : List.of();
    if (!lost.isEmpty()) out.add(EiDbBundle.message("codeflow.new.state.lost", String.join(", ", lost)));
    return new EditState(String.join(" · ", out), out.size() > good);
  }

  private static String path(Project project, VirtualFile file) {
    return ReadAction.compute(() -> {
      VirtualFile root = ProjectFileIndex.getInstance(project).getContentRootForFile(file);
      String path = root == null ? null : VfsUtilCore.getRelativePath(file, root);
      return path == null ? file.getPath() : path;
    });
  }

  private static List<Merged> merge(Project project, String code, @Nullable VirtualFile open) {
    if (code.stripLeading().startsWith("<")) {
      VirtualFile file = MapperFiles.of(project, code, open);
      if (file == null) return List.of();
      String before = MapperFiles.text(file);
      return List.of(new Merged(file, before, AnswerMerge.merge(before, code)));
    }
    PsiJavaFile answer = RealMethods.answer(project, code);
    if (answer == null) return List.of();
    PsiJavaFile seen = open != null && open.isValid() && PsiManager.getInstance(project).findFile(open) instanceof PsiJavaFile j ? j : null;
    Map<VirtualFile, JavaMerge> files = new LinkedHashMap<>();
    for (PsiClass c : answer.getClasses()) {
      PsiClass to = RealMethods.SNIPPET.equals(c.getName()) ? holder(project, c, seen) : same(project, c, answer, seen);
      if (to == null || !(to.getContainingFile() instanceof PsiJavaFile f) || f.getVirtualFile() == null || to.getRBrace() == null) continue;
      files.computeIfAbsent(f.getVirtualFile(), k -> new JavaMerge(f)).members(c, to);
    }
    List<Merged> out = new ArrayList<>();
    files.forEach((file, m) -> {
      if (!m.touched) return;
      out.add(new Merged(file, m.text, m.result()));
    });
    return out;
  }

  /** 답의 클래스와 이름이 같은 프로젝트의 클래스. 여럿이면 보고 있는 파일의 것, 패키지가 같은 것. */
  private static @Nullable PsiClass same(Project project, PsiClass c, PsiJavaFile answer, @Nullable PsiJavaFile seen) {
    if (c.getName() == null) return null;
    PsiClass[] all = PsiShortNamesCache.getInstance(project).getClassesByName(c.getName(), GlobalSearchScope.projectScope(project));
    for (PsiClass p : all) if (p.getContainingFile().equals(seen)) return p;
    if (all.length == 1) return all[0];
    for (PsiClass p : all) if (!answer.getPackageName().isEmpty() && p.getContainingFile() instanceof PsiJavaFile f && f.getPackageName().equals(answer.getPackageName())) return p;
    return null;
  }

  /** 메서드만 준 답이 들어갈 클래스: 같은 이름의 메서드가 있는 보고 있는 파일, 아니면 프로젝트에서 그 메서드들이 가장 많은 하나, 어디에도 없으면 보고 있는 파일. */
  private static @Nullable PsiClass holder(Project project, PsiClass answer, @Nullable PsiJavaFile seen) {
    PsiClass open = seen == null || seen.getClasses().length == 0 ? null : seen.getClasses()[0];
    Map<PsiClass, Integer> found = new HashMap<>();
    boolean any = false;
    for (PsiElement e : answer.getChildren()) {
      if (!(e instanceof PsiMethod m) || broken(m)) continue;
      any = true;
      if (open != null && open.findMethodsByName(m.getName(), false).length > 0) return open;
      Set<PsiClass> once = new HashSet<>();
      for (PsiMethod p : PsiShortNamesCache.getInstance(project).getMethodsByName(m.getName(), GlobalSearchScope.projectScope(project))) {
        PsiClass c = p.getContainingClass();
        if (c != null && c.getName() != null && (p.getBody() == null) == (m.getBody() == null) && p.getParameterList().getParametersCount() == m.getParameterList().getParametersCount() && once.add(c)) found.merge(c, 1, Integer::sum);
      }
    }
    if (!any) return null;
    if (found.isEmpty()) return open;
    int most = Collections.max(found.values());
    List<PsiClass> best = new ArrayList<>();
    found.forEach((c, n) -> { if (n == most) best.add(c); });
    return best.size() == 1 ? best.get(0) : null;
  }

  private static boolean broken(PsiElement e) { return PsiTreeUtil.findChildOfType(e, PsiErrorElement.class) != null; }

  /** 자바 파일 하나에 답의 메서드 · 필드 · 안쪽 클래스를 넣는다. */
  private static final class JavaMerge {
    private record Edit(int start, int end, String text) {}

    private final PsiJavaFile file;
    private final String text;
    private final List<Edit> edits = new ArrayList<>();
    private final List<String> changed = new ArrayList<>();
    private final List<String> added = new ArrayList<>();
    private final List<String> failed = new ArrayList<>();
    private final Set<String> imports = new TreeSet<>();
    private boolean touched;

    JavaMerge(PsiJavaFile file) {
      this.file = file;
      text = file.getText();
    }

    void members(PsiClass from, PsiClass to) {
      // 클래스 선언은 바꾸지 않는다. 답이 어노테이션이나 상속을 더했으면 알린다.
      boolean more = false;
      Set<String> has = new HashSet<>();
      for (PsiAnnotation a : annotations(to)) has.add(name(a));
      for (PsiAnnotation a : annotations(from)) more |= !has.contains(name(a));
      Set<String> supers = new HashSet<>();
      for (PsiClassType t : to.getSuperTypes()) supers.add(t.getClassName());
      for (PsiClassType t : from.getSuperTypes()) more |= !supers.contains(t.getClassName());
      if (more) {
        touched = true;
        failed.add(EiDbBundle.message("answerapply.head", to.getName()));
      }
      for (PsiElement e : from.getChildren()) {
        if (!(e instanceof PsiMember m) || m.getName() == null || m instanceof PsiTypeParameter) continue;
        touched = true;
        PsiMember old = old(m, to);
        if (broken(m)) failed.add(m.getName());
        else if (m instanceof PsiClass c && old instanceof PsiClass o) members(c, o);
        else if (m instanceof PsiEnumConstant) {
          if (old == null) failed.add(m.getName());
        }
        else if (old != null) replace(m, old);
        else if (to.getLBrace() == null || to.getRBrace() == null) failed.add(m.getName());
        else add(m, to);
      }
    }

    /** 파라미터 타입까지 같은 메서드, 없으면 양쪽에 그 이름이 하나뿐일 때 그것(파라미터가 바뀐 것). */
    private static @Nullable PsiMember old(PsiMember m, PsiClass to) {
      if (m instanceof PsiField f) return to.findFieldByName(f.getName(), false);
      if (m instanceof PsiClass c) return to.findInnerClassByName(c.getName(), false);
      if (!(m instanceof PsiMethod method)) return null;
      List<PsiMethod> named = named(to, method.getName());
      for (PsiMethod p : named) if (types(p).equals(types(method))) return p;
      return named.size() == 1 && named(method.getContainingClass(), method.getName()).size() == 1 ? named.get(0) : null;
    }

    /** 소스에 적힌 메서드만(lombok 이 만든 것은 뺀다). */
    private static List<PsiMethod> named(PsiClass c, String name) {
      List<PsiMethod> out = new ArrayList<>();
      for (PsiElement e : c.getChildren()) if (e instanceof PsiMethod m && m.getName().equals(name)) out.add(m);
      return out;
    }

    private static List<String> types(PsiMethod m) {
      List<String> out = new ArrayList<>();
      for (PsiParameter p : m.getParameterList().getParameters()) {
        PsiTypeElement t = p.getTypeElement();
        out.add(t == null ? "" : t.getText().replaceAll("\\s|\\b[a-z]\\w*\\.", ""));
      }
      return out;
    }

    /** 답이 빠뜨린 문서 주석 · 어노테이션(@Transactional 등)은 원래 것을 남긴다. */
    private void replace(PsiMember m, PsiMember old) {
      // int a, b; 처럼 한 줄에 여럿인 필드는 하나만 바꿀 수 없다.
      boolean shared = old instanceof PsiField f && (!f.getText().endsWith(";") || f.getTypeElement() == null || f.getTypeElement().getParent() != f);
      if (!old.isPhysical() || old.getContainingFile() != file || shared) {
        failed.add(m.getName());
        return;
      }
      String said = m.getContainingFile().getText();
      String has = AiEdits.indentAt(text, head(old));
      String from = AiEdits.indentAt(said, head(m));
      PsiDocComment doc = doc(m) != null ? doc(m) : doc(old);
      StringBuilder b = new StringBuilder();
      if (doc != null) b.append(doc == doc(old) ? doc.getText() : AiEdits.indented(doc.getText(), AiEdits.indentAt(said, doc.getTextOffset()), has)).append('\n').append(has);
      Set<String> names = new HashSet<>();
      for (PsiAnnotation a : annotations(m)) names.add(name(a));
      boolean lost = false;
      for (PsiAnnotation a : annotations(old)) lost |= !names.contains(name(a));
      if (lost) {
        for (PsiAnnotation a : annotations(old)) if (!names.contains(name(a))) b.append(a.getText()).append('\n').append(has);
      }
      b.append(AiEdits.indented(said.substring(head(m), m.getTextRange().getEndOffset()), from, has));
      int start = doc(old) != null ? doc(old).getTextRange().getStartOffset() : head(old);
      int end = old.getTextRange().getEndOffset();
      if (b.toString().replaceAll("\\s", "").equals(text.substring(start, end).replaceAll("\\s", ""))) return;
      edits.add(new Edit(start, end, b.toString()));
      changed.add(m.getName());
      imports(m, old);
    }

    private void add(PsiMember m, PsiClass to) {
      String said = m.getContainingFile().getText();
      PsiMember last = null;
      PsiMember lastField = null;
      for (PsiElement e : to.getChildren()) {
        if (!(e instanceof PsiMember p) || p instanceof PsiTypeParameter) continue;
        last = p;
        if (p instanceof PsiField && !(p instanceof PsiEnumConstant)) lastField = p;
      }
      String has = last == null || last instanceof PsiEnumConstant ? AiEdits.indentAt(text, to.getRBrace().getTextOffset()) + MEMBER_INDENT : AiEdits.indentAt(text, head(last));
      int start = doc(m) != null ? doc(m).getTextRange().getStartOffset() : head(m);
      String member = has + AiEdits.indented(said.substring(start, m.getTextRange().getEndOffset()), AiEdits.indentAt(said, start), has);
      int at;
      if (m instanceof PsiField && !to.isEnum()) {
        at = lastField != null ? lastField.getTextRange().getEndOffset() : to.getLBrace().getTextRange().getEndOffset();
        edits.add(new Edit(at, at, "\n" + member));
      }
      else {
        at = to.getRBrace().getTextRange().getStartOffset();
        while (at > 0 && Character.isWhitespace(text.charAt(at - 1))) at--;
        boolean same = text.substring(at, to.getRBrace().getTextRange().getStartOffset()).indexOf('\n') < 0;
        edits.add(new Edit(at, at, (last == null ? "\n" : "\n\n") + member + (same ? "\n" : "")));
      }
      added.add(m.getName());
      imports(m, to);
    }

    /** 넣는 코드가 쓰는데 이 파일에서는 안 보이는 클래스의 import. */
    private void imports(PsiMember m, PsiElement at) {
      JavaPsiFacade facade = JavaPsiFacade.getInstance(file.getProject());
      for (PsiJavaCodeReferenceElement r : PsiTreeUtil.findChildrenOfType(m, PsiJavaCodeReferenceElement.class)) {
        if (r.isQualified() || !(r.resolve() instanceof PsiClass c) || c instanceof PsiTypeParameter || c.getContainingFile() == m.getContainingFile()) continue;
        String q = c.getQualifiedName();
        if (q == null || c.getContainingClass() != null || facade.getResolveHelper().resolveReferencedClass(c.getName(), at) != null) continue;
        imports.add(q);
      }
    }

    AnswerMerge.Result result() {
      if (!imports.isEmpty()) {
        StringBuilder b = new StringBuilder();
        for (String q : imports) b.append("\nimport ").append(q).append(';');
        PsiImportList list = file.getImportList();
        PsiImportStatementBase[] all = list == null ? new PsiImportStatementBase[0] : list.getAllImportStatements();
        if (all.length > 0) {
          int at = all[all.length - 1].getTextRange().getEndOffset();
          edits.add(new Edit(at, at, b.toString()));
        }
        else {
          int at = file.getPackageStatement() == null ? 0 : file.getPackageStatement().getTextRange().getEndOffset();
          edits.add(new Edit(at, at, at == 0 ? b.substring(1) + "\n\n" : "\n" + b));
        }
      }
      // 뒤에서부터 넣되, 같은 자리에 넣는 것들은 답의 차례를 지킨다.
      List<Edit> order = new ArrayList<>(edits);
      Collections.reverse(order);
      order.sort(Comparator.comparingInt(Edit::start).reversed());
      StringBuilder out = new StringBuilder(text);
      for (Edit e : order) out.replace(e.start, e.end, e.text);
      return new AnswerMerge.Result(out.toString(), changed, added, failed);
    }

    private static @Nullable PsiDocComment doc(PsiMember m) { return m instanceof PsiJavaDocumentedElement d ? d.getDocComment() : null; }

    /** 문서 주석 뒤, 어노테이션 · public 이 시작하는 자리. */
    private static int head(PsiMember m) {
      for (PsiElement e = m.getFirstChild(); e != null; e = e.getNextSibling()) {
        if (!(e instanceof PsiComment) && !(e instanceof PsiWhiteSpace) && e.getTextLength() > 0) return e.getTextRange().getStartOffset();
      }
      return m.getTextRange().getStartOffset();
    }

    private static List<PsiAnnotation> annotations(PsiMember m) {
      PsiModifierList list = m.getModifierList();
      return list == null ? List.of() : List.of(list.getAnnotations());
    }

    private static String name(PsiAnnotation a) {
      PsiJavaCodeReferenceElement r = a.getNameReferenceElement();
      return r == null ? "" : String.valueOf(r.getReferenceName());
    }
  }
}
