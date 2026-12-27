package ei.db.mybatis;

import com.intellij.ide.highlighter.JavaFileType;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.fileTypes.FileTypeManager;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.PackageIndex;
import com.intellij.openapi.roots.ProjectFileIndex;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiAnnotationMemberValue;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiClassInitializer;
import com.intellij.psi.PsiClassType;
import com.intellij.psi.PsiComment;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiEnumConstant;
import com.intellij.psi.PsiErrorElement;
import com.intellij.psi.PsiExpression;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiFileFactory;
import com.intellij.psi.PsiImportList;
import com.intellij.psi.PsiImportStatement;
import com.intellij.psi.PsiImportStaticStatement;
import com.intellij.psi.PsiJavaCodeReferenceElement;
import com.intellij.psi.PsiJavaDocumentedElement;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiManager;
import com.intellij.psi.PsiMember;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiMethodCallExpression;
import com.intellij.psi.PsiModifier;
import com.intellij.psi.PsiModifierList;
import com.intellij.psi.PsiPackage;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.PsiReferenceExpression;
import com.intellij.psi.PsiResolveHelper;
import com.intellij.psi.PsiThisExpression;
import com.intellij.psi.PsiTypeElement;
import com.intellij.psi.PsiTypeParameter;
import com.intellij.psi.PsiWhiteSpace;
import com.intellij.psi.javadoc.PsiDocComment;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.search.PsiShortNamesCache;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.util.concurrency.AppExecutorUtil;
import ei.db.EiDbBundle;
import ei.db.Notify;
import ei.db.ai.AiLinks;
import ei.db.ai.ide.RealMethods;
import ei.db.front.AiEdits;
import ei.db.front.FrontLinks;
import ei.db.front.NewFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 「AI 대화」 답의 「교체」: 고치기 전 글이 있는 자리, 모르면 매퍼 XML 은 같은 id 의 문장, 자바는 같은 이름의 메서드 · 필드 자리를 바꾼다.
 * 답에 없는 것은 지우지 않고, 파일은 사용자가 누를 때만 바뀐다. 커밋은 하지 않는다.
 */
public final class AnswerApply {
  private static final String MEMBER_INDENT = "    ";
  private static final Pattern MAPPING = Pattern.compile("[A-Z][a-z]+Mapping");
  private static final Pattern CONTROLLER = Pattern.compile("\\w*Controller");
  private static final Pattern BEAN = Pattern.compile("\\w*(?:Controller|Service|Component|Repository|Configuration)");
  /** DB 를 부르는 필드의 이름. 컨트롤러는 이것을 갖지 않는다. */
  private static final Pattern DATA = Pattern.compile("(?i)\\w*(?:mapper|dao|repository)");
  /** 주입하는 어노테이션. 필드 하나에 하나만 쓴다. */
  private static final Set<String> INJECT = Set.of("Autowired", "Resource", "Inject");
  /** 오버로드가 있을 수 있는 DB 인터페이스의 이름. */
  private static final Pattern JPA = Pattern.compile("(?i)\\w*repository");
  private static final Pattern SETTER = Pattern.compile("set[A-Z]\\w*");
  /** 컨트롤러가 화면이나 본문을 스스로 정해 돌려주는 타입. */
  private static final Pattern VIEW = Pattern.compile("(?:[\\w.]*\\.)?(?:String|void|ModelAndView|View|Object|(?:Response|Http)Entity\\b.*)");
  private static final Pattern PATH_VARIABLES = Pattern.compile("(?:/\\{\\w+})+$");
  private static final Pattern OUTER = Pattern.compile("\\w+\\.");
  private static final Set<String> LOGGERS = Set.of("log", "logger");
  /** 상위 타입을 적지 않은 클래스도 @Override 로 바꾸는 메서드. */
  private static final Set<String> OBJECT_METHODS = Set.of("toString", "equals", "hashCode", "clone");
  /** 전 · 후를 같이 적은 답에서 고치기 전 코드 위의 주석. */
  private static final Pattern OLD_CODE = Pattern.compile("(?i)(?:수정|변경|개선|교체)\\s*전|기존|이전|원본|\\bbefore\\b|as[- ]is");
  private static final Pattern NEW_CODE = Pattern.compile("(?i)(?:수정|변경|개선|교체)\\s*후|\\bafter\\b|to[- ]be");

  /** 코드 위의 말(AiMarkdown 의 HTML)에서 줄을 바꾸는 태그와 그 밖의 태그. */
  private static final Pattern LINE_TAG = Pattern.compile("</?(?:p|br|hr|h[1-6]|li|[ou]l|blockquote|t[rdh]|table)\\b[^>]*+>");
  private static final Pattern TAG = Pattern.compile("</?[a-z][^>]*+>");
  private static final String TITLE = "# ";
  /** 파일 이름만 적은 줄. */
  private static final Pattern FILE_LINE = Pattern.compile("^[^\\p{L}]*+(?:파일[^\\p{L}]*+)?(?:[\\w-]++/)*+[A-Z]\\w*+\\.java\\b[`*:\\s]*+(?:[(\\-].*)?$");
  private static final Pattern XML_LINE = Pattern.compile("^[^\\p{L}]*+(?:파일[^\\p{L}]*+)?(?:[\\w.-]++/)*+[\\w-]++\\.xml\\b[`*:\\s]*+(?:[(\\-].*)?$");
  /** 필드와 getter · setter 를 담는 클래스의 이름. */
  private static final Pattern VALUE_CLASS = Pattern.compile("\\w+(?:VO|Vo|DTO|Dto|Entity|Param|Params|Request|Response|Req|Res|Cond|Condition|Search|Result|Model|Form|Info)");
  private static final Pattern CLASS_NAME = Pattern.compile("(?<!\\w)[A-Z]\\w*+");
  /** 이름만 적은 줄에서 이름 앞뒤의 번호와 부호. */
  private static final Pattern AROUND = Pattern.compile("^[^\\p{L}]++|[^\\w\\p{L}]++$");
  /** 이 파일이 아니라 다른 것을 가리키는 말, 넣을 곳을 가리키는 말. */
  private static final String KIND = "`?(?:\\s*(?:인터페이스|클래스|파일|구현체))?+\\s*";
  private static final String NOT_HERE = "(?!" + KIND + "(?:에서|에 있|에\\s*(?:맞[추춰게]|따라|따른|필요|담|추가(?:한|된))|(?:이|가|처럼)(?!\\p{L})|[와과](?!\\p{L})(?!\\s*`?[A-Z])|[은는]\\s+그대로|[을를]?\\s*(?:호출|부르|통해|쓰는|사용|참조|주입)|의(?!\\p{L}).*?(?:맞[추춰게]|호출|부르|처럼)))";
  private static final String HERE = NOT_HERE + "(?=" + KIND + "에(?!서|게| 의존| 대한))";
  /** 이름 뒤에서 거기에 넣거나 그것을 고치라는 말, 문장의 끝. */
  private static final String PUT = "(?:\\.java)?" + KIND + "(?:에(?:는|도)?\\s(?:(?!담|채[우워]|값)[^.])*?(?:추가|넣|작성|구현|만[들듭])(?!\\s*(?:한|된|할|했|하?도록|하?는))|[을를]\\s(?:다음과 같이\\s)?(?:수정|변경|고[치칩]))";
  private static final Pattern SENTENCE = Pattern.compile("(?:[다요][.:]?|\\.)$");
  /** 매퍼에 넣으라는 말, 서비스를 같이 적은 말. */
  private static final Pattern TO_MAPPER = Pattern.compile("매퍼|(?<!\\w)(?:[Mm]apper|DAO|Dao)(?!\\w)");
  private static final Pattern TO_SERVICE = Pattern.compile("서비스|(?<!\\w)[Ss]ervice(?!\\w)");
  /** 값을 돌려주거나 담기만 하는 getter · setter. */
  private static final Pattern PLAIN = Pattern.compile("(?:get|is|set)[A-Z]\\w*+\\([^)]*+\\)\\{(?:return (?:this\\.)?\\w++|(?:this\\.)?\\w++=\\w++);}$");

  /** 계층의 이름이나 「추가된 필드」 · 「수정 후」 만 적은 주석. 코드가 아니라 답을 설명한다. */
  private static final Pattern LABEL = Pattern.compile("^/[/*\\s=-]*+(?:\\d+[.)]\\s*+)?(?:(?:\\w*(?:Controller|Service|Impl|Mapper|D[Aa][Oo]|D[Tt][Oo]|VO)|컨트롤러|서비스|매퍼)(?:\\s*+(?:인터페이스|클래스|계층|구현체|구현))?|(?:새로\\s*+)?(?:추가|신규|수정|변경)(?:된|한|할)?\\s*+(?:필드|메서드|상수|코드|부분|전|후)?)[\\s*/=:-]*+$");

  /** 파일 하나와 답을 넣은 결과. */
  private record Merged(VirtualFile file, String before, AnswerMerge.Result now) {}

  private AnswerApply() {}

  /** 파일 전체로 고친 글을 넣는 창을 연다. before 는 고치기 전에 읽은 글이고, 그 뒤에 파일이 바뀌었으면 code 하나만 was 자리에 넣는다. with 는 같이 고친 파일들의 경로 → 글, keep 이면 기존 코드를 주석으로 남긴다. */
  public static void open(Project project, VirtualFile file, String before, String after, String was, String code, Map<String, String> with, boolean keep) {
    String now = file.isValid() ? MapperFiles.text(file) : "";
    if (!now.equals(before)) {
      String one = AiEdits.put(now, was, code);
      if (one != null && !one.equals(now)) {
        open(project, file, now, one, was, code, with, keep);
        return;
      }
      // 필드만 적은 코드에는 고치기 전 글이 없어, 지금 파일에서 넣을 자리를 다시 찾는다.
      if (one == null && was.isBlank() && AnswerMerge.fields(code) && file.isValid() && file.getName().endsWith(".java") && !has(now, was, code)) {
        ReadAction.nonBlocking(() -> Optional.ofNullable(fields(project, code, file.getName(), List.of(file)))).withDocumentsCommitted(project).inSmartMode(project).expireWhen(project::isDisposed)
          .finishOnUiThread(ModalityState.defaultModalityState(), f -> {
            if (f.isPresent() && f.get().before.equals(MapperFiles.text(file))) open(project, file, f.get().before, f.get().after, was, code, with, keep);
            else Notify.warning(project, EiDbBundle.message("answerapply.moved", file.getName()));
          }).submit(AppExecutorUtil.getAppExecutorService());
        return;
      }
      Notify.warning(project, now.stripTrailing().equals(after.stripTrailing()) || was.isBlank() && has(now, was, code) ? EiDbBundle.message("answerapply.same") : EiDbBundle.message("answerapply.moved", file.getName()));
      return;
    }
    new Task.Backgroundable(project, EiDbBundle.message("answerapply.progress"), true) {
      private FixReview.Answer row;

      @Override
      public void run(@NotNull ProgressIndicator indicator) {
        row = answer(project, new Merged(file, before, new AnswerMerge.Result(after, List.of(), List.of(), List.of())), List.of(after), with, keep);
      }

      @Override
      public void onSuccess() {
        if (row != null) new FixReview(project, List.of(new FixReview.Edited(row)), () -> {}).show();
        else Notify.warning(project, EiDbBundle.message("answerapply.nokeep", file.getName()));
      }
    }.queue();
  }

  /** 답의 자바 코드를 넣으면 원본에서 빠지는 것들. head 는 코드 바로 위의 말. */
  public static List<String> lost(Project project, String code, String head, @Nullable VirtualFile open) {
    List<String> out = new ArrayList<>();
    for (Merged m : merge(project, code, head, open)) out.addAll(AnswerLoss.of(m.file.getName(), m.before, m.now.text()));
    return out;
  }

  /** 답의 자바 메서드들이 지금 어떤지. was 는 그 메서드들의 글(새 메서드는 뺀다), before · after 는 그 파일의 지금 글과 답을 넣은 글. */
  public record Old(VirtualFile file, String was, String before, String after) {}

  private static final Pattern NOTES = Pattern.compile("^(?:\\s*+(?:/\\*(?s:.*?)\\*/|//[^\\n]*+))++\\s*+");

  /** 메서드만 적은 자바 코드가 바꿀 메서드들. head 는 코드 바로 위의 말. 바꿀 메서드가 없거나 파일이 여럿이거나 같은 이름이 둘 이상이면 null. 읽기 동작 안에서 부른다. */
  public static @Nullable Old old(Project project, String code, String head, @Nullable VirtualFile open) {
    List<String> names = AiLinks.methods(code);
    if (names.isEmpty() || Set.copyOf(names).size() < names.size() || AnswerMerge.typed(code)) return null;
    List<Merged> all = merge(project, code, head, open);
    if (all.size() != 1 || !all.get(0).now.failed().isEmpty() || !all.get(0).file.getName().endsWith(".java")) return null;
    String before = all.get(0).before;
    List<String> have = AiLinks.methods(before);
    List<int[]> at = AiLinks.units(before, false);
    StringBuilder was = new StringBuilder();
    for (String n : names) {
      int k = have.indexOf(n);
      if (k < 0) continue;
      if (have.lastIndexOf(n) != k) return null;
      String old = before.substring(at.get(k)[0], at.get(k)[1]);
      Matcher note = NOTES.matcher(old);
      // 답이 주석을 안 적었으면 원본의 주석은 그대로 남는다.
      if (note.find() && !code.contains(note.group().strip())) old = old.substring(note.end());
      String indent = before.substring(before.lastIndexOf('\n', at.get(k)[0]) + 1, at.get(k)[0]);
      was.append(was.isEmpty() ? "" : "\n\n").append(indent.isBlank() ? indent : "").append(old);
    }
    return was.isEmpty() ? null : new Old(all.get(0).file, was.toString(), before, all.get(0).now.text());
  }

  /** 필드 · 상수만 적은 답을 넣은 파일 하나. before 는 그 파일의 지금 글. */
  public record Fields(VirtualFile file, String before, String after) {}

  /** 필드 · 상수만 적은 code 를 files 가운데 하나에 넣은 것: 코드의 주석 · 바로 위의 말 head 가 적은 클래스, 아니면 그 이름의 필드가 있는 하나뿐인 클래스. 모르면 null. 읽기 동작 안에서 부른다. */
  public static @Nullable Fields fields(Project project, String code, String head, List<VirtualFile> files) {
    PsiJavaFile answer = AnswerMerge.fields(code) ? RealMethods.answer(project, code) : null;
    if (answer == null || broken(answer) || answer.getClasses().length != 1) return null;
    Set<String> names = new HashSet<>();
    Set<String> types = new HashSet<>();
    for (PsiField f : answer.getClasses()[0].getFields()) {
      names.add(f.getName());
      for (PsiJavaCodeReferenceElement r : PsiTreeUtil.findChildrenOfType(f.getTypeElement(), PsiJavaCodeReferenceElement.class)) types.add(r.getReferenceName());
    }
    String said = AnswerMerge.named(code);
    Set<String> told = new HashSet<>();
    for (VirtualFile file : files) told.add(file.getNameWithoutExtension());
    told = told(head, told, types);
    if (said == null && told.isEmpty() && absent(project, head, types)) return null;
    List<VirtualFile> named = new ArrayList<>();
    List<VirtualFile> having = new ArrayList<>();
    for (VirtualFile file : new LinkedHashSet<>(files)) {
      if (!file.isValid() || !(PsiManager.getInstance(project).findFile(file) instanceof PsiJavaFile f) || f.getClasses().length == 0 || f.getClasses()[0].isInterface()) continue;
      PsiClass c = f.getClasses()[0];
      if (said != null ? said.equals(c.getName()) : told.contains(c.getName())) named.add(file);
      if (names.stream().anyMatch(n -> c.findFieldByName(n, false) != null)) having.add(file);
    }
    List<VirtualFile> to = said != null || !named.isEmpty() || AnswerMerge.file(head) ? named : having;
    if (to.size() != 1) return null;
    // 안쪽 클래스에 넣으라는 것일 수 있다.
    PsiClass at = ((PsiJavaFile)PsiManager.getInstance(project).findFile(to.get(0))).getClasses()[0];
    for (PsiClass in : at.getInnerClasses()) if (in.getName() != null && !types.contains(in.getName()) && Pattern.compile("(?<!\\w)" + Pattern.quote(in.getName()) + "(?!\\w)").matcher(head).find() || names.stream().anyMatch(n -> in.findFieldByName(n, false) != null && at.findFieldByName(n, false) == null)) return null;
    List<Merged> put = merge(project, code, to.get(0));
    if (put.size() != 1 || !put.get(0).file.equals(to.get(0)) || !put.get(0).now.failed().isEmpty() || !put.get(0).now.notes().isEmpty() || put.get(0).now.text().equals(put.get(0).before)) return null;
    return new Fields(to.get(0), put.get(0).before, put.get(0).now.text());
  }

  /**
   * 코드 위의 말 head 가 names 가운데 어디에 넣으라고 적었는지: 마지막 줄, 거기 없으면 그 위의 제목이나 파일 이름만 적은 줄의 이름. .java 까지 적은 이름이 있으면 그것만.
   * types(넣을 필드의 타입)는 「OrderDto 에」 처럼 적었을 때만.
   */
  static Set<String> told(String head, Collection<String> names, Set<String> types) {
    String[] lines = lines(head);
    Set<String> out = new HashSet<>();
    for (int k = lines.length - 1; k >= 0 && out.isEmpty(); k--) {
      boolean title = lines[k].startsWith(TITLE);
      if (k < lines.length - 1 && !title && !FILE_LINE.matcher(lines[k]).find()) continue;
      Set<String> files = new HashSet<>();
      for (String n : names) {
        String name = "(?<!\\w)" + Pattern.quote(n);
        if (Pattern.compile(name + "\\.java\\b" + NOT_HERE).matcher(lines[k]).find()) files.add(n);
        else if (Pattern.compile(name + "(?!\\w|\\.java\\b)" + (types.contains(n) ? HERE : NOT_HERE)).matcher(lines[k]).find()) out.add(n);
      }
      if (!files.isEmpty()) return files;
      if (title) break;
    }
    return out;
  }

  /** 코드 위의 말 head 가 넣으라고 적은 클래스가 아직 없는 것인가. types 는 코드가 쓰는 타입들. */
  private static boolean absent(Project project, String head, Set<String> types) {
    Set<String> names = CLASS_NAME.matcher(head).results().map(MatchResult::group).filter(n -> VALUE_CLASS.matcher(n).matches()).collect(Collectors.toSet());
    Set<String> told = told(head, names, types);
    return !told.isEmpty() && told.stream().noneMatch(n -> PsiShortNamesCache.getInstance(project).getClassesByName(n, GlobalSearchScope.allScope(project)).length > 0);
  }

  /** 코드 위의 말의 줄들. 제목은 TITLE 로 시작한다. */
  private static String[] lines(String head) { return TAG.matcher(LINE_TAG.matcher(head.replaceAll("<h[1-6]>", "\n" + TITLE)).replaceAll("\n")).replaceAll("").strip().split("\\s*\n\\s*"); }

  /** 코드 바로 위의 줄이 서비스가 아니라 매퍼에 넣으라고 했는가. 클래스 이름은 보지 않는다. */
  static boolean toMapper(String head) {
    String[] lines = lines(head);
    String said = CLASS_NAME.matcher(lines[lines.length - 1]).replaceAll(m -> m.group().matches("Mapper|DAO|Dao|Service") ? m.group() : "");
    return TO_MAPPER.matcher(said).find() && !TO_SERVICE.matcher(said).find();
  }

  /** 고친 파일 하나를 살펴본 것. keep 이면 기존 코드를 주석으로 남기고, 남길 수 없으면 null. */
  private static FixReview.@Nullable Answer answer(Project project, Merged m, List<String> all, Map<String, String> with, boolean keep) {
    String name = m.file.getName();
    String after = keep ? AnswerKeep.of(name, m.before, m.now.text()) : m.now.text();
    if (after == null) return null;
    EditState state = state(project, m, with).calls(project, name, m.before, m.now.text(), all);
    // 주석이 문법을 깼으면 창에서 보게 한다.
    int line = keep && !state.bad() ? EditState.errorLine(project, m.file, after) : 0;
    return new FixReview.Answer(m.file, path(project, m.file), m.before, after, line == 0 ? state : new EditState(EiDbBundle.message("codeflow.new.state.error", line), true));
  }

  /** 바꿀 자리를 찾은 결과. nokeep 은 주석을 남길 수 없는 파일(없으면 null), sure 는 고치기 전 글이 그대로 있는 자리를 바꾼 것, fresh 는 바꿀 원본도 넣을 곳도 모르는 것. */
  private record Found(@Nullable String nokeep, boolean sure, boolean fresh, List<FixReview.Answer> rows) {}

  /**
   * 기존 코드를 찾아 그 자리를 code 로 바꾸고 보여 준다. keep 이면 기존 코드를 주석으로 남긴다. 빠진 것 · 에러가 있거나 이름만으로 찾은 다른 파일이면 바꾸지 않고 전 · 후를 보이는 창을 연다.
   *
   * @param was  고치기 전 글. 모르면 빈 글
   * @param head 답에서 코드 바로 위의 말. 모르면 빈 글
   * @param file 원본이 든 파일. 모르면 보고 있는 파일
   * @param with 같이 고친 파일들의 경로 → 글
   * @param all  file 을 알 때 그 파일의 전 · 후 창을 여는 일
   * @param none 원본이 없을 때 할 일
   */
  public static void replace(Project project, String code, String was, String head, @Nullable VirtualFile file, Map<String, String> with, @Nullable Runnable all, boolean keep, Consumer<VirtualFile> done, Runnable none) {
    new Task.Backgroundable(project, EiDbBundle.message("answerapply.progress"), true) {
      private Found found;
      private boolean same;

      @Override
      public void run(@NotNull ProgressIndicator indicator) {
        String text = all == null ? "" : ReadAction.compute(() -> file.isValid() ? MapperFiles.text(file) : "");
        if (all == null || AiEdits.put(text, was, code) != null) found = found(project, code, was, head, file, with, keep, indicator);
        else same = has(text, was, code);
      }

      @Override
      public void onSuccess() {
        if (same || found != null && !found.fresh && found.rows.isEmpty()) Notify.info(project, EiDbBundle.message("answerapply.same"));
        else if (found == null) all.run();
        else if (found.nokeep != null) Notify.warning(project, EiDbBundle.message("answerapply.nokeep", found.nokeep));
        else if (found.fresh) none.run();
        else {
          FixReview.Answer one = found.rows.get(0);
          if (found.rows.size() == 1 && (found.sure || one.file().equals(file)) && FixReview.put(project, one)) {
            int changed = StringUtil.commonPrefixLength(one.before(), one.after());
            new OpenFileDescriptor(project, one.file(), one.after().lastIndexOf('\n', changed - 1) + 1).navigate(true);
            done.accept(one.file());
            return;
          }
          List<FixReview.Edited> edited = new ArrayList<>();
          for (FixReview.Answer a : found.rows) edited.add(new FixReview.Edited(a));
          new FixReview(project, edited, () -> {}).show();
        }
      }
    }.queue();
  }

  private static Found found(Project project, String code, String was, String head, @Nullable VirtualFile file, Map<String, String> with, boolean keep, ProgressIndicator indicator) {
    boolean[] sure = {false};
    VirtualFile[] mapper = {null};
    List<Merged> all = ReadAction.nonBlocking(() -> {
      Merged put = placed(project, code, was, file);
      sure[0] = put != null;
      if (put == null && code.stripLeading().startsWith("<")) mapper[0] = mapper(project, code, head);
      return put == null ? merge(project, code, head, file) : List.of(imported(project, put, code));
    }).withDocumentsCommitted(project).inSmartMode(project).wrapProgress(indicator).executeSynchronously();
    List<String> texts = new ArrayList<>();
    for (Merged m : all) texts.add(m.now.text());
    List<FixReview.Answer> rows = new ArrayList<>();
    String nokeep = null;
    boolean fresh = true;
    // 클래스 · 파일 이름을 적었으면 새 메서드라도 넣을 곳을 안다.
    boolean known = AnswerMerge.typed(code) || AnswerMerge.named(code) != null || file != null && AnswerMerge.file(head) && told(head, List.of(file.getNameWithoutExtension()), Set.of()).size() == 1;
    for (Merged m : all) {
      boolean same = m.now.text().equals(m.before) && m.now.failed().isEmpty();
      if (!same && m.file.getName().endsWith(".java")) fresh &= !known && m.file.equals(file);
      fresh &= !m.file.equals(mapper[0]) && !same && !m.now.added().isEmpty() && m.now.changed().isEmpty() && m.now.failed().isEmpty() && m.now.notes().isEmpty();
      if (same) continue;
      FixReview.Answer row = answer(project, m, texts, with, keep);
      if (row == null) nokeep = m.file.getName();
      else rows.add(row);
    }
    return new Found(fresh ? null : nokeep, sure[0], fresh, rows);
  }

  /** 글 자리를 바꾼 자바 파일에, 넣은 코드가 쓰는데 안 보이는 클래스의 import 를 더한 것. */
  private static Merged imported(Project project, Merged put, String code) {
    if (!(PsiManager.getInstance(project).findFile(put.file) instanceof PsiJavaFile f) || f.getClasses().length == 0) return put;
    PsiJavaFile answer = RealMethods.answer(project, code);
    if (answer == null) return put;
    JavaMerge m = new JavaMerge(f);
    for (PsiClass c : answer.getClasses()) m.imports(c, f.getClasses()[0]);
    m.imports.removeIf(q -> put.now.text().contains("import " + q + ";"));
    m.failed.removeIf(q -> put.now.text().contains(q + ";"));
    return new Merged(put.file, put.before, new AnswerMerge.Result(AnswerMerge.withImports(put.now.text(), m.imports), List.of(), List.of(), m.failed));
  }

  /** 고치기 전 글이 그대로 있는 파일에서 그 자리를 바꾼 것: first, 아니면 하나뿐인 매퍼. 없으면 null. */
  private static @Nullable Merged placed(Project project, String code, String was, @Nullable VirtualFile first) {
    if (was.isBlank()) return null;
    List<VirtualFile> files = new ArrayList<>();
    if (first != null && first.isValid()) files.add(first);
    Set<VirtualFile> mappers = new LinkedHashSet<>();
    Set<String> ids = new HashSet<>();
    for (MapperDoc.Node n : AnswerMerge.parts(MapperDoc.parse(MapperPart.whole(was, null))).values()) ids.add(n.attr("id"));
    for (MapperIndex.Entry e : MapperIndex.all(project)) if (e.ids().keySet().containsAll(ids)) mappers.add(e.file());
    mappers.remove(first);
    files.addAll(MapperFiles.originals(project, mappers));
    Merged found = null;
    for (VirtualFile f : files) {
      ProgressManager.checkCanceled();
      String before = MapperFiles.text(f);
      String now = AiEdits.put(before, was, code);
      if (now == null) continue;
      if (found != null) return null;
      found = new Merged(f, before, new AnswerMerge.Result(now, List.of(), List.of(), List.of()));
      if (f.equals(first)) return found;
    }
    return found;
  }

  /** 이미 바꾼 파일인가. 따로 보인 import 는 메서드를 바꿀 때 같이 들어간다. */
  private static boolean has(String text, String was, String code) {
    if (AiEdits.put(text, code, code) != null) return true;
    boolean imports = false;
    for (String line : code.split("\n")) {
      if (line.isBlank() || was.contains(line.strip())) continue;
      if (!line.strip().startsWith("import ") || !text.contains(line.strip())) return false;
      imports = true;
    }
    return imports;
  }

  /** 답이 새로 만드는 파일 하나. path 는 절대 경로, sample 은 인코딩 · 줄바꿈을 따를 파일. */
  public record Made(String path, VirtualFile sample, String code) {}

  /** 답에서 새로 만들 파일들(코드 → 파일). 이미 있는 파일과 자리를 못 정한 파일은 뺀다. near 는 보고 있는 파일 · 보낸 파일. 읽기 동작 안에서 부른다. */
  public static Map<String, Made> made(Project project, String answer, List<VirtualFile> near) {
    Map<String, Made> out = new LinkedHashMap<>();
    SourceFinder finder = new SourceFinder(project, Map.of(), near);
    AnswerNew.of(answer).forEach((code, said) -> {
      if (!finder.files(said).isEmpty() && (!said.contains("/") || SourceFinder.path(project, finder.files(said).get(0)).endsWith(said))) return;
      // 다른 이름의 파일이나 다른 클래스 안에 있는 클래스를 고친 것이다.
      if (said.endsWith(".java") && !said.contains("/") && PsiShortNamesCache.getInstance(project).getClassesByName(said.substring(0, said.length() - ".java".length()), GlobalSearchScope.projectScope(project)).length > 0) return;
      String path = finder.newPath(said);
      if (path == null || LocalFileSystem.getInstance().findFileByPath(path) != null) return;
      VirtualFile sample = finder.sample(LocalFileSystem.getInstance().findFileByPath(path.substring(0, path.lastIndexOf('/'))), path);
      if (sample == null && !near.isEmpty()) sample = near.get(0);
      if (sample != null) out.put(code, new Made(path, sample, packaged(project, path, code)));
    });
    return out;
  }

  /** 새 자바 파일의 글 code 에 package 가 없으면 그 폴더의 것을 적은 글. */
  private static String packaged(Project project, String path, String code) {
    if (!path.endsWith(".java") || AnswerNew.packaged(code)) return code;
    String dir = path.substring(0, path.lastIndexOf('/'));
    String below = "";
    VirtualFile at = LocalFileSystem.getInstance().findFileByPath(dir);
    while (at == null && dir.lastIndexOf('/') > 0) {
      below = "." + dir.substring(dir.lastIndexOf('/') + 1) + below;
      dir = dir.substring(0, dir.lastIndexOf('/'));
      at = LocalFileSystem.getInstance().findFileByPath(dir);
    }
    if (at == null) return code;
    String pack = null;
    for (VirtualFile f : at.getChildren()) if (pack == null && f.getName().endsWith(".java") && PsiManager.getInstance(project).findFile(f) instanceof PsiJavaFile j) pack = j.getPackageName();
    if (pack == null) pack = PackageIndex.getInstance(project).getPackageNameByDirectory(at);
    if (pack == null) return code;
    pack = StringUtil.trimStart(pack + below, ".");
    return pack.isEmpty() ? code : "package " + pack + ";\n\n" + code.stripLeading();
  }

  /** 답의 새 파일들을 만드는 창을 연다. at 은 처음에 고를 파일. 화면 스레드에서 부른다. */
  public static void create(Project project, List<Made> files, Made at) {
    List<FixReview.Edited> rows = new ArrayList<>();
    for (Made f : files) {
      if (LocalFileSystem.getInstance().refreshAndFindFileByPath(f.path) != null) continue;
      String name = f.path.substring(f.path.lastIndexOf('/') + 1);
      String text = f.code.stripTrailing() + "\n";
      List<String> notes = new ArrayList<>(AnswerLoss.of(name, "", text));
      // 프로젝트가 주는 이름인지는 답을 받을 때 보고 답 아래에 적었다.
      notes.removeIf(FrontLinks::single);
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

  /** 기존 코드를 주석으로 남길 수 있는 파일인가. */
  public static boolean keeps(String name) { return AnswerKeep.can(name); }

  private static EditState state(Project project, Merged m, Map<String, String> with) {
    List<String> out = new ArrayList<>();
    AnswerMerge.Result r = m.now;
    if (!r.changed().isEmpty()) out.add(EiDbBundle.message("answerapply.changed", String.join(", ", r.changed())));
    if (!r.added().isEmpty()) out.add(EiDbBundle.message("answerapply.added", String.join(", ", r.added())));
    int good = out.size();
    if (!r.failed().isEmpty()) out.add(EiDbBundle.message("answerapply.failed", String.join(", ", r.failed())));
    out.addAll(r.notes());
    int line = EditState.errorLine(project, m.file, r.text());
    if (line > 0) out.add(EiDbBundle.message("codeflow.new.state.error", line));
    if (AiEdits.elided(m.before, r.text())) out.add(EiDbBundle.message("answerapply.elided"));
    List<String> gone = AnswerLinks.unsupplied(project, with, m.file.getPath(), AnswerLoss.of(m.file.getName(), m.before, r.text()));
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

  private static List<Merged> merge(Project project, String code, @Nullable VirtualFile open) { return merge(project, code, "", open); }

  /** namespace 를 적지 않은 쿼리들을 넣을 매퍼: 코드 위의 말 head 가 적은 것, 어느 매퍼에도 없는 id 면 그 이름의 메서드가 있는 매퍼 인터페이스의 것. 모르거나 여럿이면 null. */
  private static @Nullable VirtualFile mapper(Project project, String code, String head) {
    MapperDoc doc = MapperDoc.parse(MapperPart.whole(code, null));
    if (doc.namespace != null && !doc.namespace.isBlank() || AnswerMerge.parts(doc).isEmpty()) return null;
    List<MapperIndex.Entry> all = MapperIndex.all(project);
    Set<String> names = new HashSet<>();
    for (MapperIndex.Entry e : all) names.add(e.file().getNameWithoutExtension());
    Set<String> told = mappers(head, names);
    Set<VirtualFile> files = new LinkedHashSet<>();
    for (MapperIndex.Entry e : all) if (told.contains(e.file().getNameWithoutExtension())) files.add(e.file());
    if (told.isEmpty()) for (MapperDoc.Node n : doc.statements) {
      String id = n.attr("id");
      if (id == null || all.stream().anyMatch(e -> e.ids().containsKey(id))) return null;
      for (PsiMethod m : PsiShortNamesCache.getInstance(project).getMethodsByName(id, GlobalSearchScope.projectScope(project))) {
        if (m.getContainingClass() != null) files.addAll(MapperFiles.xmlFor(project, m.getContainingClass().getQualifiedName()));
      }
    }
    Collection<VirtualFile> one = MapperFiles.originals(project, files);
    return one.size() == 1 ? one.iterator().next() : null;
  }

  /** 코드 위의 말 head 가 쿼리를 넣으라고 적은 매퍼 파일의 이름들(names 가운데): 마지막 줄, 거기 없으면 그 위의 제목이나 파일 이름만 적은 줄. .xml 까지 적은 이름이 있으면 그것만. */
  static Set<String> mappers(String head, Collection<String> names) {
    String[] lines = lines(head);
    Set<String> out = new HashSet<>();
    for (int k = lines.length - 1; k >= 0 && out.isEmpty(); k--) {
      String line = lines[k];
      boolean title = line.startsWith(TITLE);
      if (k < lines.length - 1 && !title && !XML_LINE.matcher(line).find()) continue;
      Set<String> files = new HashSet<>();
      for (String n : names) {
        if (!line.contains(n)) continue;
        String name = "(?<![\\w-])" + Pattern.quote(n);
        if (Pattern.compile(name + "\\.xml\\b" + NOT_HERE).matcher(line).find()) files.add(n);
        else if (Pattern.compile(name + "(?![\\w-]|\\.\\w)" + NOT_HERE).matcher(line).find()) out.add(n);
      }
      if (!files.isEmpty()) return files;
      if (title) break;
    }
    return out;
  }

  private static List<Merged> merge(Project project, String code, String head, @Nullable VirtualFile open) {
    if (code.stripLeading().startsWith("<")) {
      VirtualFile told = mapper(project, code, head);
      VirtualFile file = told != null ? told : MapperFiles.of(project, code, open);
      if (file == null) return List.of();
      String before = MapperFiles.text(file);
      return List.of(new Merged(file, before, AnswerMerge.merge(before, code)));
    }
    PsiJavaFile answer = RealMethods.answer(project, code);
    if (answer == null) return List.of();
    PsiJavaFile seen = open != null && open.isValid() && PsiManager.getInstance(project).findFile(open) instanceof PsiJavaFile j ? j : null;
    Map<VirtualFile, JavaMerge> files = new LinkedHashMap<>();
    List<String> dropped = new ArrayList<>();
    for (PsiClass c : answer.getClasses()) {
      if (RealMethods.SNIPPET.equals(c.getName())) loose(project, c, head, answer, seen, files, dropped);
      else whole(project, c, answer, seen, files, dropped);
    }
    List<Merged> out = new ArrayList<>();
    files.forEach((file, m) -> {
      if (!m.touched) return;
      m.failed.addAll(dropped);
      out.add(new Merged(file, m.text, m.result()));
    });
    return out;
  }

  /**
   * 고칠 파일을 아는 답(계획의 한 단계)의 클래스 · 메서드 · 필드를 그 파일의 글 text 에 넣은 글. 바꿀 메서드가 확실하지 않거나 넣지 못한 것이 있으면 null.
   * 읽기 동작 안에서 부른다.
   */
  public static @Nullable String put(Project project, String text, String code) {
    PsiJavaFile answer = RealMethods.answer(project, code);
    if (answer == null || broken(answer) || answer.getClasses().length != 1 || !(PsiFileFactory.getInstance(project).createFileFromText("Answer.java", JavaFileType.INSTANCE, text) instanceof PsiJavaFile f) || f.getClasses().length != 1) return null;
    PsiClass from = answer.getClasses()[0];
    PsiClass to = f.getClasses()[0];
    JavaMerge j = new JavaMerge(f);
    if (!RealMethods.SNIPPET.equals(from.getName())) {
      if (!String.valueOf(from.getName()).equals(to.getName()) || !answer.getPackageName().isEmpty() && !answer.getPackageName().equals(f.getPackageName())) return null;
      j.members(from, to);
    }
    else for (PsiElement e : from.getChildren()) {
      if (!(e instanceof PsiMember m) || m.getName() == null || m instanceof PsiTypeParameter) continue;
      String said = AnswerMerge.named(JavaMerge.above(m));
      if (said != null && !said.equals(to.getName()) || m.getName().equals(RealMethods.BODY) || m instanceof PsiClass && to.findInnerClassByName(m.getName(), false) == null || m instanceof PsiMethod x && foreign(x, to)) return null;
      j.member(m, to);
    }
    return j.failed.isEmpty() && !j.unsure ? j.result().text() : null;
  }

  private static void whole(Project project, PsiClass c, PsiJavaFile answer, @Nullable PsiJavaFile seen, Map<VirtualFile, JavaMerge> files, List<String> dropped) {
    PsiClass to = same(project, c.getName(), answer, seen);
    JavaMerge m = into(to, files);
    if (m != null) m.members(c, to);
    else if (c.getName() != null) dropped.add(c.getName());
  }

  /** 이름이 name 인 프로젝트의 클래스: 보고 있는 파일의 것(답이 적은 패키지가 같을 때), 패키지가 답과 같은 하나, 하나뿐인 것. 클래스가 있는 다른 패키지를 적은 답이면 새 클래스다. */
  private static @Nullable PsiClass same(Project project, @Nullable String name, PsiJavaFile answer, @Nullable PsiJavaFile seen) {
    if (name == null) return null;
    PsiClass[] all = PsiShortNamesCache.getInstance(project).getClassesByName(name, GlobalSearchScope.projectScope(project));
    String pack = answer.getPackageName();
    for (PsiClass p : all) if (p.getContainingFile().equals(seen) && (pack.isEmpty() || seen.getPackageName().equals(pack))) return p;
    if (!pack.isEmpty()) {
      List<PsiClass> own = new ArrayList<>();
      for (PsiClass p : all) if (p.getContainingFile() instanceof PsiJavaFile f && f.getPackageName().equals(pack)) own.add(p);
      // 모듈마다 있으면 어느 것인지 모른다.
      if (!own.isEmpty()) return own.size() == 1 ? own.get(0) : null;
      PsiPackage there = JavaPsiFacade.getInstance(project).findPackage(pack);
      if (there != null && there.getClasses(GlobalSearchScope.projectScope(project)).length > 0) return null;
    }
    for (PsiClass p : all) if (p.getContainingFile().equals(seen)) return p;
    return all.length == 1 ? all[0] : null;
  }

  /** 메서드들을 넣을 곳으로 코드 위의 말 head 가 적은 클래스. 없거나 여럿이거나 거기 둘 수 없는 메서드가 있으면 null. 같은 이름의 메서드가 서비스와 매퍼에, 여러 VO 에 다 있을 수 있다. */
  private static @Nullable PsiClass told(Project project, List<PsiMethod> methods, String head, PsiJavaFile file, @Nullable PsiJavaFile seen) {
    if (methods.isEmpty()) return null;
    Set<String> names = CLASS_NAME.matcher(head).results().map(MatchResult::group).collect(Collectors.toSet());
    PsiClass open = seen == null || seen.getClasses().length == 0 ? null : seen.getClasses()[0];
    boolean body = methods.stream().anyMatch(m -> m.getBody() != null);
    boolean param = methods.stream().anyMatch(AnswerApply::param);
    Set<PsiClass> out = new HashSet<>();
    for (String n : told(head, names, Set.of())) {
      if (!(same(project, n, file, seen) instanceof PsiClass c) || methods.stream().anyMatch(m -> foreign(m, c)) || c.isInterface() && !mapper(c) && (param || toMapper(head)) || body && !into(head, c, methods, open)) continue;
      out.add(c);
    }
    return out.size() == 1 ? out.iterator().next() : null;
  }

  /** 본문을 적은 메서드들을 c 에 넣으라고 적었는가: 파일이나 클래스 이름만 적은 줄이 있거나, 「OrderServiceImpl 에 추가합니다」 처럼 적었고 쓰는 필드가 다 있으며 보고 있는 파일에만 있는 메서드가 아니다. */
  private static boolean into(String head, PsiClass c, List<PsiMethod> methods, @Nullable PsiClass open) {
    String name = String.valueOf(c.getName());
    String[] lines = lines(head);
    for (String line : lines) if (AROUND.matcher(line).replaceAll("").equals(name) || line.contains(name + ".java") && (FILE_LINE.matcher(line).find() || !SENTENCE.matcher(line).find())) return true;
    if (!Pattern.compile("(?<!\\w)" + Pattern.quote(name) + PUT).matcher(lines[lines.length - 1]).find()) return false;
    for (PsiMethod m : methods) if (!fields(c).containsAll(uses(m)) || open != null && !open.equals(c) && !plain(m) && !JavaMerge.named(open, m.getName()).isEmpty() && JavaMerge.named(c, m.getName()).isEmpty()) return false;
    return true;
  }

  /** 클래스 없이 준 메서드 · 필드들을 넣는다. 위의 주석 · 말이 파일을 적었으면 그 클래스에, 한 답에 여러 계층의 메서드가 있으면 메서드마다 맞는 클래스에. */
  private static void loose(Project project, PsiClass answer, String head, PsiJavaFile file, @Nullable PsiJavaFile seen, Map<VirtualFile, JavaMerge> files, List<String> dropped) {
    List<PsiMethod> methods = new ArrayList<>();
    for (PsiElement e : answer.getChildren()) if (e instanceof PsiMethod m && !broken(m)) methods.add(m);
    // 메서드 안의 문장들은 어느 메서드의 것인지 모른다.
    if (answer.findMethodsByName(RealMethods.BODY, false).length > 0) return;
    PsiClass open = seen == null || seen.getClasses().length == 0 ? null : seen.getClasses()[0];
    PsiClass told = told(project, methods, head, file, seen);
    // 아직 없는 VO 에 넣으라고 한 것을, 이름이 같은 필드가 있는 다른 VO 에 넣지 않는다.
    if (told == null && AnswerMerge.named(answer.getText()) == null && methods.stream().allMatch(AnswerApply::plain) && absent(project, head, Set.of())) return;
    boolean mapper = toMapper(head);
    PsiClass home = told != null ? told : !methods.isEmpty() ? holder(project, methods, open, mapper) : open == null || open.isInterface() ? null : open;
    String said = null;
    for (PsiElement e : answer.getChildren()) {
      if (!(e instanceof PsiMember m) || m.getName() == null || m instanceof PsiTypeParameter) continue;
      String above = AnswerMerge.named(JavaMerge.above(m));
      if (above != null) said = above;
      PsiClass at = said == null ? home : same(project, said, file, seen);
      if (m instanceof PsiClass c) {
        // private · static 은 안쪽 클래스에만 쓴다.
        boolean inner = at != null && (c.hasModifierProperty(PsiModifier.STATIC) || c.hasModifierProperty(PsiModifier.PRIVATE)) && same(project, c.getName(), file, seen) == null;
        JavaMerge j = inner || at != null && at.findInnerClassByName(c.getName(), false) != null ? into(at, files) : null;
        if (j == null) whole(project, c, file, seen, files, dropped);
        else j.member(c, at);
        continue;
      }
      PsiMethod method = m instanceof PsiMethod x && !broken(x) ? x : null;
      if (method != null && (at == null || foreign(method, at))) {
        at = named(project, method.getName()).isEmpty() ? null : holder(project, List.of(method), open, mapper);
        if (at != null && said != null && !said.equals(at.getName())) at = null;
      }
      if (at != null && method != null && foreign(method, at)) at = null;
      JavaMerge j = into(at, files);
      if (j == null) {
        dropped.add(m.getName());
        continue;
      }
      j.member(m, at);
      // 주소가 있던 메서드를 주소도, 부르는 서비스도 없는 코드로 바꾸면 다른 계층의 것일 수 있다.
      if (method == null || !controller(at) || mapping(method) != null || !uses(method).isEmpty() || JavaMerge.named(at, method.getName()).stream().allMatch(p -> mapping(p) == null)) continue;
      for (PsiMethod p : named(project, method.getName())) {
        PsiClass c = p.getContainingClass();
        if (at.equals(c) || c == null || c.getName() == null || p.getBody() == null || controller(c) || p.getParameterList().getParametersCount() != method.getParameterList().getParametersCount()) continue;
        j.note("answerapply.elsewhere", c.getName());
        break;
      }
    }
  }

  private static @Nullable JavaMerge into(@Nullable PsiClass to, Map<VirtualFile, JavaMerge> files) {
    if (to == null || !(to.getContainingFile() instanceof PsiJavaFile f) || f.getVirtualFile() == null || to.getLBrace() == null || to.getRBrace() == null) return null;
    return files.computeIfAbsent(f.getVirtualFile(), k -> new JavaMerge(f));
  }

  private static List<PsiMethod> named(Project project, String name) { return List.of(PsiShortNamesCache.getInstance(project).getMethodsByName(name, GlobalSearchScope.projectScope(project))); }

  /**
   * 메서드들이 들어갈 클래스: 같은 이름의 메서드와 답이 쓰는 필드가 다 있는 보고 있는 파일, 아니면 프로젝트에서 그 필드들이 있고 그 메서드들이 가장 많은 하나.
   * 필드로 가릴 수 없으면 같은 이름의 메서드가 있는 보고 있는 파일. 어디에도 없는 메서드들이면 보고 있는 파일, 여럿이라 모르면 null. mapper 는 매퍼에 넣으라고 했는가.
   */
  private static @Nullable PsiClass holder(Project project, List<PsiMethod> methods, @Nullable PsiClass open, boolean mapper) {
    Set<String> uses = new HashSet<>();
    Map<PsiClass, Integer> found = new HashMap<>();
    // 파라미터 수가 다른 것까지.
    Set<PsiClass> any = new HashSet<>();
    Set<PsiClass> other = new HashSet<>();
    for (PsiMethod m : methods) {
      uses.addAll(uses(m));
      Set<PsiClass> once = new HashSet<>();
      for (PsiMethod p : named(project, m.getName())) {
        PsiClass c = p.getContainingClass();
        if (c == null || c.getName() == null || foreign(m, c)) continue;
        // 다른 클래스에 있는 같은 이름의 getter · setter 를 단순한 것으로 바꾸라는 답은 아니다.
        if (!c.equals(open) && plain(m) && JavaMerge.types(p).equals(JavaMerge.types(m))) continue;
        if (!mapper && layer(m, p, open)) {
          other.add(c);
          continue;
        }
        any.add(c);
        if (p.getParameterList().getParametersCount() == m.getParameterList().getParametersCount() && once.add(c)) found.merge(c, 1, Integer::sum);
      }
    }
    if (any.isEmpty()) return other.isEmpty() || open != null && open.isInterface() && !other.contains(open) && methods.stream().noneMatch(m -> param(m) && !mapper(open)) ? open : null;
    if (any.contains(open) && fields(open).containsAll(uses)) return open;
    if (!uses.isEmpty()) {
      Map<PsiClass, Integer> own = new HashMap<>();
      for (PsiClass c : any) if (fields(c).containsAll(uses)) own.put(c, found.getOrDefault(c, 0));
      if (!own.isEmpty()) return most(own);
    }
    if (any.contains(open)) return open;
    if (!found.isEmpty()) return most(found);
    // 본문 없이 적은 메서드는 인터페이스의 것이다. 보고 있는 것이 인터페이스면 거기에 새로 넣으려는 것일 수 있다.
    return any.size() == 1 && (open == null || !open.isInterface() || mapper && mapper(any.iterator().next())) && methods.stream().allMatch(m -> m.getBody() == null) ? any.iterator().next() : null;
  }

  /** 본문 없는 메서드 m 이 같은 이름의 p 와 다른 계층의 선언인가: @Param 은 매퍼에만 쓰고, 매퍼의 @Param 을 다 빼고 리턴 타입도 다르게 적었거나 서비스 인터페이스를 보고 있으면 서비스의 것이다. */
  private static boolean layer(PsiMethod m, PsiMethod p, @Nullable PsiClass open) {
    if (m.getBody() != null || p.getContainingClass() == null || !p.getContainingClass().isInterface()) return false;
    if (param(m)) return !param(p) && !mapper(p.getContainingClass());
    boolean service = open != null && open.isInterface() && !open.equals(p.getContainingClass()) && !mapper(open);
    boolean returns = m.getReturnTypeElement() != null && p.getReturnTypeElement() != null && !AnswerMerge.bare(m.getReturnTypeElement().getText()).equals(AnswerMerge.bare(p.getReturnTypeElement().getText()));
    return param(p) && !m.getParameterList().isEmpty() && (service || returns) && List.of(m.getParameterList().getParameters()).stream().allMatch(JavaMerge::simple);
  }

  private static boolean plain(PsiMethod m) { return m.getBody() != null && PLAIN.matcher(AnswerMerge.bare(m.getName() + m.getParameterList().getText() + m.getBody().getText())).matches(); }

  private static boolean param(PsiMethod m) { return m.getParameterList().getText().contains("@Param"); }

  private static boolean mapper(PsiClass c) {
    return DATA.matcher(String.valueOf(c.getName())).matches() || JavaMerge.annotations(c).stream().anyMatch(a -> JavaMerge.simple(a).equals("Mapper")) || JavaMerge.mybatis(c);
  }

  /** 가장 많은 것 하나. 같은 것이 있으면 null. */
  private static @Nullable PsiClass most(Map<PsiClass, Integer> found) {
    int most = Collections.max(found.values());
    PsiClass one = null;
    for (Map.Entry<PsiClass, Integer> e : found.entrySet()) {
      if (e.getValue() != most) continue;
      if (one != null) return null;
      one = e.getKey();
    }
    return one;
  }

  /** 이 클래스에 있을 수 없는, 다른 계층의 메서드인가. */
  private static boolean foreign(PsiMethod m, PsiClass c) {
    if (misplaced(m, c)) return true;
    boolean controller = controller(c);
    if (mapping(m) != null && m.getBody() != null && !controller) return true;
    boolean alone = c.getExtendsListTypes().length + c.getImplementsListTypes().length == 0 && !c.isRecord() && !OBJECT_METHODS.contains(m.getName());
    if (alone) for (PsiAnnotation a : JavaMerge.annotations(m)) if (JavaMerge.simple(a).equals("Override")) return true;
    if (!controller) return false;
    Set<String> data = uses(m);
    data.removeIf(f -> !DATA.matcher(f).matches());
    return !data.isEmpty() && !fields(c).containsAll(data);
  }

  /** 본문 없는 메서드를 보통 클래스에, 본문 있는 메서드를 인터페이스에 넣는 것인가. */
  private static boolean misplaced(PsiMethod m, PsiClass c) {
    if (m.getBody() == null) return !c.isInterface() && !m.getModifierList().hasExplicitModifier(PsiModifier.ABSTRACT) && !m.getModifierList().hasExplicitModifier(PsiModifier.NATIVE);
    PsiModifierList l = m.getModifierList();
    return c.isInterface() && !l.hasExplicitModifier(PsiModifier.DEFAULT) && !l.hasExplicitModifier(PsiModifier.STATIC) && !l.hasExplicitModifier(PsiModifier.PRIVATE);
  }

  private static boolean controller(PsiClass c) {
    for (PsiAnnotation a : JavaMerge.annotations(c)) if (CONTROLLER.matcher(JavaMerge.simple(a)).matches()) return true;
    return c.getName() != null && CONTROLLER.matcher(c.getName()).matches();
  }

  /** 주소를 적은 어노테이션. 없으면 null. */
  private static @Nullable PsiAnnotation mapping(PsiMethod m) {
    for (PsiAnnotation a : JavaMerge.annotations(m)) if (MAPPING.matcher(JavaMerge.simple(a)).matches()) return a;
    return null;
  }

  /** 메서드가 부르는데 답에 선언이 없는 것(orderMapper.)의 이름. 로그는 뺀다. */
  private static Set<String> uses(PsiMethod m) {
    Set<String> out = new HashSet<>();
    for (PsiMethodCallExpression c : PsiTreeUtil.findChildrenOfType(m, PsiMethodCallExpression.class)) {
      if (!(c.getMethodExpression().getQualifierExpression() instanceof PsiReferenceExpression q) || q.getReferenceName() == null) continue;
      PsiExpression on = q.getQualifierExpression();
      if (on != null && !(on instanceof PsiThisExpression) || !Character.isLowerCase(q.getReferenceName().charAt(0)) || LOGGERS.contains(q.getReferenceName()) || q.resolve() != null) continue;
      out.add(q.getReferenceName());
    }
    return out;
  }

  private static Set<String> fields(PsiClass c) {
    Set<String> out = new HashSet<>();
    for (PsiField f : c.getAllFields()) out.add(f.getName());
    return out;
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
    private final Set<String> notes = new LinkedHashSet<>();
    private final Set<String> imports = new TreeSet<>();
    /** 넣은 새 메서드들(클래스 · 이름 · 파라미터 타입 → 글). */
    private final Map<String, String> fresh = new HashMap<>();
    private boolean touched;
    /** 어느 메서드를 바꿀지 짐작했다. */
    private boolean unsure;

    JavaMerge(PsiJavaFile file) {
      this.file = file;
      text = file.getText();
    }

    void members(PsiClass from, PsiClass to) {
      // 클래스 선언은 바꾸지 않는다. 답이 어노테이션 · 상속을 더했거나 어노테이션 · record 의 칸을 바꿨으면 알린다.
      Map<String, String> has = new HashMap<>();
      for (PsiAnnotation a : annotations(to)) has.put(simple(a), AnswerMerge.bare(a.getText()));
      boolean more = from.getRecordHeader() != null && to.getRecordHeader() != null && !AnswerMerge.bare(from.getRecordHeader().getText()).equals(AnswerMerge.bare(to.getRecordHeader().getText()));
      for (PsiAnnotation a : annotations(from)) more |= !AnswerMerge.bare(a.getText()).equals(has.get(simple(a)));
      Set<String> supers = new HashSet<>();
      for (PsiClassType t : to.getSuperTypes()) supers.add(t.getClassName());
      for (PsiClassType[] all : List.of(from.getExtendsListTypes(), from.getImplementsListTypes())) for (PsiClassType t : all) more |= !supers.contains(t.getClassName());
      if (more) {
        touched = true;
        failed.add(EiDbBundle.message("answerapply.head", to.getName()));
      }
      for (PsiElement e : from.getChildren()) {
        if (e instanceof PsiClassInitializer i) initializer(i, to);
        else if (e instanceof PsiMember m && m.getName() != null && !(m instanceof PsiTypeParameter)) member(m, to);
      }
    }

    private void initializer(PsiClassInitializer i, PsiClass to) {
      for (PsiClassInitializer o : to.getInitializers()) if (AnswerMerge.bare(o.getText()).equals(AnswerMerge.bare(i.getText()))) return;
      touched = true;
      failed.add(i.hasModifierProperty(PsiModifier.STATIC) ? "static { }" : "{ }");
    }

    void member(PsiMember m, PsiClass to) {
      touched = true;
      if (broken(m)) {
        failed.add(m.getName());
        return;
      }
      if (earlier(m)) return;
      PsiMember old = old(m, to);
      if (m instanceof PsiClass c && old instanceof PsiClass o) members(c, o);
      else if (m instanceof PsiEnumConstant) {
        if (old == null || !AnswerMerge.bare(m.getText()).equals(AnswerMerge.bare(old.getText()))) failed.add(m.getName());
      }
      else if (old != null) replace(m, old);
      else add(m, to);
    }

    /** 전 · 후를 같이 적은 답의 고치기 전 메서드인가: 「수정 전」 같은 주석이 위에 있고 같은 메서드가 뒤에 또 있다. */
    private static boolean earlier(PsiMember m) {
      if (!(m instanceof PsiMethod method) || method.getContainingClass() == null) return false;
      String above = above(m);
      if (!OLD_CODE.matcher(above).find() || NEW_CODE.matcher(above).find()) return false;
      for (PsiMethod o : named(method.getContainingClass(), method.getName())) if (o.getTextOffset() > method.getTextOffset() && types(o).equals(types(method))) return true;
      return false;
    }

    /** 멤버 위에 적은 주석들. */
    static String above(PsiMember m) {
      StringBuilder out = new StringBuilder(m.getContainingFile().getText().substring(m.getTextRange().getStartOffset(), head(m)));
      for (PsiElement e = m.getPrevSibling(); e instanceof PsiComment || e instanceof PsiWhiteSpace; e = e.getPrevSibling()) out.insert(0, e.getText());
      return out.toString();
    }

    /** 창에서 보고 정할 것. key 는 메시지의 이름. */
    void note(String key, String what) {
      notes.add(EiDbBundle.message(key, what));
      unsure |= !key.equals("answerapply.kept");
    }

    /** 파라미터 타입까지 같은 메서드, 없으면 양쪽에 그 이름이 한 가지뿐이고 파라미터가 바뀐 것으로 볼 수 있을 때 그것. 새 오버로드면 null. */
    private @Nullable PsiMember old(PsiMember m, PsiClass to) {
      if (m instanceof PsiField f) return to.findFieldByName(f.getName(), false);
      if (m instanceof PsiClass c) return to.findInnerClassByName(c.getName(), false);
      if (!(m instanceof PsiMethod method)) return null;
      List<PsiMethod> named = named(to, method.getName());
      for (PsiMethod p : named) if (types(p).equals(types(method))) return p;
      List<PsiMethod> alike = new ArrayList<>(named);
      alike.removeIf(p -> !alike(types(p), types(method)));
      if (alike.size() == 1) return alike.get(0);
      if (named.size() != 1) return null;
      for (PsiMethod o : named(method.getContainingClass(), method.getName())) if (!types(o).equals(types(method))) return null;
      PsiMethod one = named.get(0);
      // record 의 짧은 생성자에는 파라미터가 없다.
      if (types(one).contains("") && types(method).contains("")) return one;
      if (calls(method, one)) return null;
      PsiAnnotation was = mapping(one);
      PsiAnnotation now = mapping(method);
      boolean both = was != null && now != null;
      if (retyped(method, to)) return one;
      if (both && url(was).equals(url(now)) && (simple(was).equals(simple(now)) || !url(now).isEmpty()) || method.isConstructor() && bean(to)) return one;
      String change = signature(one) + " → " + signature(method);
      boolean grown = within(types(one), types(method)) || within(types(method), types(one));
      // MyBatis 매퍼에는 오버로드가 없다. 주소가 다르면 새 메서드다(@PostMapping 을 @PutMapping("/{id}") 로 바꾼 것은 같은 것).
      boolean mapper = to.isInterface() && DATA.matcher(String.valueOf(to.getName())).matches();
      if (mapper || (both ? !simple(was).equals(simple(now)) && base(was).equals(base(now)) && grown : grown || packed(one, method))) {
        if (!mapper || !grown || !mybatis(to)) note("answerapply.signature", change);
        return one;
      }
      note("answerapply.overload", signature(one));
      return null;
    }

    /** 답이 타입을 바꾼 필드의 setter 인가. */
    private static boolean retyped(PsiMethod m, PsiClass to) {
      if (!SETTER.matcher(m.getName()).matches() || m.getParameterList().getParametersCount() != 1 || m.getContainingClass() == null) return false;
      String name = StringUtil.decapitalize(m.getName().substring(3));
      PsiField f = m.getContainingClass().findFieldByName(name, false);
      return f != null && to.findFieldByName(name, false) != null && f.getType().getPresentableText().equals(m.getParameterList().getParameters()[0].getType().getPresentableText());
    }

    /** @Param 을 쓰는 매퍼 인터페이스인가. MapStruct 의 매퍼 · JPA 의 리포지터리에는 오버로드가 있다. */
    private static boolean mybatis(PsiClass c) {
      if (JPA.matcher(String.valueOf(c.getName())).matches()) return false;
      for (PsiMethod m : c.getMethods()) if (m.getParameterList().getText().contains("@Param")) return true;
      return !MapperIndex.find(c.getProject(), c.getQualifiedName()).isEmpty();
    }

    /** 파라미터들을 객체 하나로 묶은 것인가: 있던 메서드가 부르던 것을 새 메서드도 다 부른다. 파라미터가 하나였으면 같은 매퍼 메서드에 그대로 넘기던 것을 객체로 바꾼 것만(매퍼에는 오버로드가 없다). */
    private static boolean packed(PsiMethod old, PsiMethod method) {
      if (old.getParameterList().isEmpty() || method.getParameterList().getParametersCount() != 1 || simple(method.getParameterList().getParameters()[0])) return false;
      if (method.getBody() == null) {
        // 인터페이스는 같은 답의 구현을 따른다.
        for (PsiMethod m : PsiTreeUtil.findChildrenOfType(method.getContainingFile(), PsiMethod.class)) {
          if (m.getBody() == null || !m.getName().equals(method.getName()) || !types(m).equals(types(method))) continue;
          for (PsiMethod o : AnswerApply.named(old.getProject(), old.getName())) if (o.getBody() != null && types(o).equals(types(old)) && packed(o, m)) return true;
        }
        return false;
      }
      Set<String> calls = called(old);
      return !calls.isEmpty() && called(method).containsAll(calls) && (old.getParameterList().getParametersCount() > 1 || simple(old.getParameterList().getParameters()[0]) && !Collections.disjoint(passed(old), passed(method)));
    }

    /** 하나뿐인 파라미터를 그대로 넘기는 매퍼 메서드들. */
    private static Set<String> passed(PsiMethod m) {
      Set<String> out = new HashSet<>();
      for (PsiMethodCallExpression c : PsiTreeUtil.findChildrenOfType(m, PsiMethodCallExpression.class)) {
        PsiExpression[] args = c.getArgumentList().getExpressions();
        if (args.length == 1 && args[0].getText().equals(m.getParameterList().getParameters()[0].getName()) && c.getMethodExpression().getQualifierExpression() instanceof PsiReferenceExpression q && DATA.matcher(String.valueOf(q.getReferenceName())).matches()) out.add(q.getReferenceName() + "." + c.getMethodExpression().getReferenceName());
      }
      return out;
    }

    private static boolean simple(PsiParameter p) { return !(p.getType() instanceof PsiClassType t) || t.getParameterCount() > 0 || t.getCanonicalText().startsWith("java."); }

    /** 다른 객체에 부르는 메서드들(orderMapper.selectList). */
    private static Set<String> called(PsiMethod m) {
      Set<String> out = new HashSet<>();
      for (PsiMethodCallExpression c : PsiTreeUtil.findChildrenOfType(m, PsiMethodCallExpression.class)) {
        if (!(c.getMethodExpression().getQualifierExpression() instanceof PsiReferenceExpression q) || LOGGERS.contains(String.valueOf(q.getReferenceName()))) continue;
        PsiElement is = q.resolve();
        if (is == null || is instanceof PsiField) out.add(q.getReferenceName() + "." + c.getMethodExpression().getReferenceName());
      }
      return out;
    }

    /** 새 메서드가 있던 메서드를 부르는가: 파라미터 수가 다르거나 타입이 다 다르면 자기를 부르는 것이 아니다. */
    private static boolean calls(PsiMethod method, PsiMethod old) {
      int count = old.getParameterList().getParametersCount();
      String self = method.isConstructor() ? "this" : method.getName();
      if (count == method.getParameterList().getParametersCount() && !Collections.disjoint(types(old), types(method))) return false;
      for (PsiMethodCallExpression c : PsiTreeUtil.findChildrenOfType(method, PsiMethodCallExpression.class)) {
        PsiExpression on = c.getMethodExpression().getQualifierExpression();
        if (self.equals(c.getMethodExpression().getReferenceName()) && (on == null || on instanceof PsiThisExpression) && c.getArgumentList().getExpressionCount() == count) return true;
      }
      return false;
    }

    /** 스프링이 생성자로 주입하는 클래스인가. */
    private static boolean bean(PsiClass c) {
      for (PsiAnnotation a : annotations(c)) if (BEAN.matcher(simple(a)).matches()) return true;
      return false;
    }

    /** 어노테이션이 적은 주소. method = 같은 것은 보지 않는다. */
    private static String url(PsiAnnotation a) { return value(a).replaceAll("[{}\\s]", ""); }

    private static String value(PsiAnnotation a) {
      PsiAnnotationMemberValue v = a.findDeclaredAttributeValue("value");
      if (v == null) v = a.findDeclaredAttributeValue("path");
      return v == null ? "" : v.getText();
    }

    /** 끝의 경로 변수를 뺀 주소. */
    private static String base(PsiAnnotation a) { return PATH_VARIABLES.matcher(value(a).replace("\"", "")).replaceFirst(""); }

    /** 안쪽 클래스의 바깥 이름만 적거나 뺀 것까지(InspectResult.Item 과 Item) 같은 타입들인가. */
    private static boolean alike(List<String> a, List<String> b) {
      if (a.size() != b.size()) return false;
      for (int k = 0; k < a.size(); k++) {
        String x = a.get(k);
        String y = b.get(k);
        if (!x.equals(y) && (x.contains(".") == y.contains(".") || !OUTER.matcher(x).replaceAll("").equals(OUTER.matcher(y).replaceAll("")))) return false;
      }
      return true;
    }

    /** 파라미터를 더하거나 뺀 것인가: some 이 all 안에 차례대로 다 있다. */
    private static boolean within(List<String> some, List<String> all) {
      int k = 0;
      for (String t : all) if (k < some.size() && some.get(k).equals(t)) k++;
      return k == some.size();
    }

    private static String signature(PsiMethod m) { return m.getName() + "(" + String.join(", ", types(m)) + ")"; }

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

    /** 답이 빠뜨린 문서 주석 · 어노테이션(@Transactional 등)은 원래 것을 남긴다. 어노테이션을 일부만 적었으면 뺀 것인지 몰라 알린다. */
    private void replace(PsiMember m, PsiMember old) {
      if (AnswerMerge.bare(m.getText()).equals(AnswerMerge.bare(old.getText()))) return;
      if (shared(old) && !shared(m) && m instanceof PsiField a && old instanceof PsiField b && declares(a, b)) return;
      if (old.getNode() == null || old.getContainingFile() != file || shared(old) || shared(m) || m instanceof PsiMethod n && misplaced(n, old.getContainingClass())) {
        failed.add(m.getName());
        return;
      }
      String said = m.getContainingFile().getText();
      String has = AiEdits.indentAt(text, head(old));
      String from = AiEdits.indentAt(said, head(m));
      PsiDocComment mine = doc(m);
      PsiDocComment its = doc(old);
      StringBuilder b = new StringBuilder();
      if (mine != null && (its == null || !AnswerMerge.bare(mine.getText()).equals(AnswerMerge.bare(its.getText())))) b.append(AiEdits.indented(mine.getText(), AiEdits.indentAt(said, mine.getTextOffset()), has));
      else if (its != null) b.append(its.getText());
      if (!b.isEmpty()) {
        // 문서 주석과 어노테이션 사이의 주석.
        String gap = mine == null ? "" : AiEdits.indented(said.substring(mine.getTextRange().getEndOffset(), head(m)), from, has);
        if (gap.isBlank()) gap = its == null ? "\n" + has : text.substring(its.getTextRange().getEndOffset(), head(old));
        b.append(gap);
      }
      List<PsiAnnotation> own = annotations(m);
      Set<String> names = new HashSet<>();
      for (PsiAnnotation a : own) names.add(name(a));
      // 답의 어노테이션보다 앞에 있던 것은 앞에, 나머지는 답의 어노테이션들 뒤에 둔다.
      int split = head(m);
      for (PsiAnnotation a : own) if (said.substring(split, a.getTextRange().getStartOffset()).isBlank()) split = a.getTextRange().getEndOffset();
      StringBuilder first = new StringBuilder();
      StringBuilder rest = new StringBuilder();
      List<String> kept = new ArrayList<>();
      boolean met = own.isEmpty() || split == head(m);
      for (PsiAnnotation a : annotations(old)) {
        if (names.contains(name(a))) met = true;
        else {
          if (met) rest.append(a.getText()).append('\n').append(has);
          else first.append(a.getText()).append('\n').append(has);
          // 화면 이름이 아닌 값을 돌려주는 메서드의 @ResponseBody 는 빼려던 것이 아니다.
          if (!own.isEmpty() && !name(a).equals("Override") && !(name(a).equals("ResponseBody") && m instanceof PsiMethod n && n.getReturnTypeElement() != null && !VIEW.matcher(n.getReturnTypeElement().getText()).matches())) kept.add(a.getText());
        }
      }
      int end = said(m) ? old.getTextRange().getEndOffset() : end(old);
      b.append(first).append(AiEdits.indented(said.substring(head(m), split), from, has));
      if (split > head(m) && !rest.isEmpty()) b.append('\n').append(has);
      b.append(rest).append(AiEdits.indented(rest.isEmpty() ? said.substring(split, m.getTextRange().getEndOffset()) : said.substring(split, m.getTextRange().getEndOffset()).stripLeading(), from, has));
      int start = its != null ? its.getTextRange().getStartOffset() : head(old);
      if (AnswerMerge.bare(b.toString()).equals(AnswerMerge.bare(text.substring(start, end)))) return;
      // 한 메서드를 두 번 적은 답은 어느 것인지 몰라 뒤의 것을 넣고 창에서 보게 한다.
      if (edits.removeIf(e -> e.start == start && e.end > start)) note("answerapply.twice", m.getName());
      else changed.add(m.getName());
      if (!kept.isEmpty()) note("answerapply.kept", String.join(", ", kept));
      edits.add(new Edit(start, end, b.toString()));
      imports(m, old);
    }

    /** int a, b; 처럼 한 줄에 여럿이라 하나만 넣거나 바꿀 수 없는 필드인가. */
    private static boolean shared(PsiMember m) {
      return m instanceof PsiField f && !(m instanceof PsiEnumConstant) && (f.getTypeElement() == null || f.getTypeElement().getParent() != f || !f.getText().substring(0, end(f) - f.getTextRange().getStartOffset()).endsWith(";"));
    }

    /** 한 줄에 여럿이던 필드를 따로 적었을 뿐인가. */
    private static boolean declares(PsiField m, PsiField old) {
      PsiExpression now = m.getInitializer();
      PsiExpression was = old.getInitializer();
      return doc(m) == null && m.getType().getPresentableText().equals(old.getType().getPresentableText()) && m.getModifierList() != null && old.getModifierList() != null && AnswerMerge.bare(m.getModifierList().getText()).equals(AnswerMerge.bare(old.getModifierList().getText()))
          && (now == null ? was == null : was != null && AnswerMerge.bare(now.getText()).equals(AnswerMerge.bare(was.getText())));
    }

    /** 뒤에 붙은 주석을 뺀 끝. */
    private static int end(PsiMember m) {
      PsiElement e = m.getLastChild();
      while (e != null && (e instanceof PsiComment || e instanceof PsiWhiteSpace)) e = e.getPrevSibling();
      return e == null ? m.getTextRange().getEndOffset() : e.getTextRange().getEndOffset();
    }

    /** 뒤에 주석을 붙여 적었는가. */
    private static boolean said(PsiMember m) { return end(m) < m.getTextRange().getEndOffset(); }

    private void add(PsiMember m, PsiClass to) {
      String twice = m instanceof PsiMethod n ? fresh.putIfAbsent(to.getQualifiedName() + "#" + signature(n), AnswerMerge.bare(m.getText())) : null;
      // 새 메서드를 똑같이 두 번 적은 답.
      if (twice != null && twice.equals(AnswerMerge.bare(m.getText()))) return;
      if (to.getLBrace() == null || to.getRBrace() == null || shared(m) || twice != null || m instanceof PsiMethod n && misplaced(n, to) || to.isRecord() && m instanceof PsiField f && !f.hasModifierProperty(PsiModifier.STATIC)) {
        failed.add(m.getName());
        return;
      }
      String said = m.getContainingFile().getText();
      PsiMember last = null;
      PsiMember lastField = null;
      for (PsiElement e : to.getChildren()) {
        if (!(e instanceof PsiMember p) || p instanceof PsiTypeParameter) continue;
        last = p;
        if (p instanceof PsiField && !(p instanceof PsiEnumConstant)) lastField = p;
      }
      String has = last == null || last instanceof PsiEnumConstant ? AiEdits.indentAt(text, to.getRBrace().getTextOffset()) + MEMBER_INDENT : AiEdits.indentAt(text, head(last));
      int start = doc(m) != null ? doc(m).getTextRange().getStartOffset() : said(m, head(m));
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

    /** 멤버 바로 위에 적은 주석부터의 자리. 파일 · 계층의 이름 · 「수정 후」 · 줄임을 적은 주석은 멤버의 것이 아니다. */
    private static int said(PsiMember m, int head) {
      int at = head;
      for (PsiElement e = m.getFirstChild(); e != null && e.getTextRange().getStartOffset() < head; e = e.getNextSibling()) {
        if (!(e instanceof PsiComment)) continue;
        String t = e.getText();
        at = AnswerMerge.named(t) != null || LABEL.matcher(t).matches() || AiEdits.elided("", t) ? head : Math.min(at, e.getTextRange().getStartOffset());
      }
      return at;
    }

    /** 넣는 코드가 쓰는데 이 파일에서는 안 보이는 클래스의 import. */
    private void imports(PsiMember m, PsiElement at) {
      PsiResolveHelper helper = JavaPsiFacade.getInstance(file.getProject()).getResolveHelper();
      PsiImportList list = m.getContainingFile() instanceof PsiJavaFile j ? j.getImportList() : null;
      Map<String, String> said = singles(list);
      Map<String, String> had = singles(file.getImportList());
      if (list != null) {
        for (PsiImportStaticStatement i : list.getImportStaticStatements()) {
          PsiJavaCodeReferenceElement from = i.getImportReference();
          String name = i.getReferenceName();
          if (from == null || name != null && !Pattern.compile("(?<![\\w$.])" + Pattern.quote(name) + "(?![\\w$])").matcher(m.getText()).find()) continue;
          String q = from.getText().replaceAll("\\s", "");
          String owner = StringUtil.getPackageName(q);
          if (!text.contains("import static " + q + (name == null ? ".*" : "") + ";") && !text.contains("import static " + owner + ".*;")) imports.add("static " + q + (name == null ? ".*" : ""));
        }
      }
      for (PsiJavaCodeReferenceElement r : PsiTreeUtil.findChildrenOfType(m, PsiJavaCodeReferenceElement.class)) {
        if (r.isQualified() || r.getReferenceName() == null) continue;
        PsiElement is = r.resolve();
        // 아직 붙지 않은 라이브러리의 것은 답이 적은 import 로 안다.
        String q = is instanceof PsiClass c && !(c instanceof PsiTypeParameter) && c.getContainingFile() != m.getContainingFile() && (c.getContainingClass() == null || said.containsValue(c.getQualifiedName())) ? c.getQualifiedName() : is == null ? said.get(r.getReferenceName()) : null;
        if (q == null) continue;
        PsiClass has = helper.resolveReferencedClass(r.getReferenceName(), at);
        if (has == null) {
          // 이 파일의 import 를 못 읽는 것이면 이름만 본다.
          if (!StringUtil.getPackageName(q).equals(file.getPackageName()) && !had.containsKey(r.getReferenceName())) imports.add(q);
        }
        // 이 파일에서는 같은 이름이 다른 클래스다.
        else if (q.equals(said.get(r.getReferenceName())) && !q.equals(has.getQualifiedName()) && !failed.contains("import " + q)) failed.add("import " + q);
      }
    }

    /** 클래스 하나씩 적은 import 의 이름 → 패키지까지 적은 이름. */
    private static Map<String, String> singles(@Nullable PsiImportList list) {
      Map<String, String> out = new HashMap<>();
      if (list != null) for (PsiImportStatement i : list.getImportStatements()) if (!i.isOnDemand() && i.getQualifiedName() != null) out.put(StringUtil.getShortName(i.getQualifiedName()), i.getQualifiedName());
      return out;
    }

    AnswerMerge.Result result() {
      // 뒤에서부터 넣되, 같은 자리에 넣는 것들은 답의 차례를 지킨다.
      List<Edit> order = new ArrayList<>(edits);
      Collections.reverse(order);
      order.sort(Comparator.comparingInt(Edit::start).reversed());
      StringBuilder out = new StringBuilder(text);
      for (Edit e : order) out.replace(e.start, e.end, e.text);
      return new AnswerMerge.Result(AnswerMerge.withImports(out.toString(), imports), changed, added, failed, List.copyOf(notes));
    }

    private static @Nullable PsiDocComment doc(PsiMember m) { return m instanceof PsiJavaDocumentedElement d ? d.getDocComment() : null; }

    /** 문서 주석 뒤, 어노테이션 · public 이 시작하는 자리. */
    private static int head(PsiMember m) {
      for (PsiElement e = m.getFirstChild(); e != null; e = e.getNextSibling()) {
        if (!(e instanceof PsiComment) && !(e instanceof PsiWhiteSpace) && e.getTextLength() > 0) return e.getTextRange().getStartOffset();
      }
      return m.getTextRange().getStartOffset();
    }

    static List<PsiAnnotation> annotations(PsiMember m) {
      PsiModifierList list = m.getModifierList();
      return list == null ? List.of() : List.of(list.getAnnotations());
    }

    static String simple(PsiAnnotation a) {
      PsiJavaCodeReferenceElement r = a.getNameReferenceElement();
      return r == null ? "" : String.valueOf(r.getReferenceName());
    }

    /** 메서드 · 필드의 어노테이션 이름. 하나만 쓰는 것끼리(@GetMapping 과 @PostMapping, @Autowired 와 @Resource)는 같은 이름으로 본다. */
    private static String name(PsiAnnotation a) {
      String name = simple(a);
      return MAPPING.matcher(name).matches() ? "Mapping" : INJECT.contains(name) ? "Inject" : name;
    }
  }
}
