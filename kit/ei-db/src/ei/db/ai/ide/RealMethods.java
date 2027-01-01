package ei.db.ai.ide;

import com.intellij.ide.highlighter.JavaFileType;
import com.intellij.openapi.application.NonBlockingReadAction;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiClassType;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiEnumConstant;
import com.intellij.psi.PsiErrorElement;
import com.intellij.psi.PsiExpression;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiFileFactory;
import com.intellij.psi.PsiImplicitClass;
import com.intellij.psi.PsiImportList;
import com.intellij.psi.PsiImportStatement;
import com.intellij.psi.PsiJavaCodeReferenceElement;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiManager;
import com.intellij.psi.PsiMember;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiMethodCallExpression;
import com.intellij.psi.PsiModifier;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.PsiRecordComponent;
import com.intellij.psi.PsiReferenceExpression;
import com.intellij.psi.PsiSuperExpression;
import com.intellij.psi.PsiTypeParameter;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.search.PsiSearchHelper;
import com.intellij.psi.search.PsiShortNamesCache;
import com.intellij.psi.search.searches.ReferencesSearch;
import com.intellij.psi.util.InheritanceUtil;
import com.intellij.psi.util.PropertyUtilBase;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.util.PsiUtil;
import com.intellij.util.text.EditDistance;
import ei.db.ai.AiCuts;
import ei.db.ai.AiMarkdown;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * AI 가 유틸 · 빌더의 메서드를 지어내지 않게 한다: 프로젝트와 라이브러리(jar)에 있는 실제 메서드 목록과 사용 예를 모아 같이 보내고,
 * 답에 나온 메서드가 정말 있는지 견준다. 화면 스레드에서 부르지 않는다. 인덱싱 중이면 빈 값.
 */
public final class RealMethods {
  private static final String FAILED = "클래스의 메서드를 읽지 못했습니다";
  private static final Logger LOG = Logger.getInstance(RealMethods.class);

  private RealMethods() {}

  /** 답이 부른, 소스에 없는 메서드 하나. real: 그 클래스에 실제로 있는 비슷한 메서드들(클래스가 없으면 빈 목록), owners: 그 클래스와 상위 클래스들 이름, in: 부르는 자리의 메서드, on: 메서드 앞에 적은 것, face: 그 클래스가 인터페이스인가. */
  public record Invented(String call, List<String> real, String name, Set<String> owners, @Nullable String in, String on, boolean face) {
    @Override
    public String toString() { return real.isEmpty() ? call : call + " → 실제: " + String.join(", ", real); }
  }

  /** 모델이 이미 아는 라이브러리. 메서드 목록을 보내지 않는다. */
  private static final Pattern KNOWN = Pattern.compile("(?:javax?|jdk|sun|jakarta|kotlin|lombok|org\\.(?:springframework|apache|slf4j|mybatis|hibernate|junit|assertj|mockito|json|w3c|xml)|com\\.(?:fasterxml|google|sun|querydsl)|io\\.(?:swagger|micrometer))\\..*");
  private static final Pattern TYPE_NAME = Pattern.compile("(?<![\\w$.])[A-Z][A-Za-z0-9_$]*[a-z][A-Za-z0-9_$]*");
  private static final Pattern ONE_WORD = Pattern.compile("[A-Z][a-z0-9]*");
  private static final Pattern NAME = Pattern.compile("(?<![\\w$])[A-Za-z_$][\\w$]{2,}");
  private static final Pattern HELPER = Pattern.compile(".*(?:Utils?|Helper|Builder|Provider|Sender|Producer|Publisher)");
  private static final Pattern DECLARES_TYPE = Pattern.compile("(?m)^\\s*(?:(?:@[\\w.]+(?:\\([^)\\n]*\\))?|public|protected|private|abstract|final|static|sealed|non-sealed)\\s+)*(?:class|interface|enum|record)\\s+\\w+");
  /** 답에 적힌 이름만으로 import 를 찾아 주는, 업무 코드가 쓰는 라이브러리. */
  private static final Pattern EVERYDAY = Pattern.compile("(?:java\\.(?:io|math|net|nio|sql|text|time|util)|(?:javax|jakarta)\\.(?:annotation|persistence|servlet|transaction|validation)|org\\.(?:slf4j|mybatis\\.spring|apache\\.(?:commons|ibatis)|springframework\\.(?:beans|boot|cache|context|core|data|format|http|jdbc|scheduling|security|stereotype|transaction|ui|util|validation|web))|lombok|com\\.fasterxml\\.jackson)\\..*");
  /** import 를 적지 않아도 보이는 것. 답을 감쌀 때 java.util 은 통째로 import 한다. */
  private static final Pattern SEEN = Pattern.compile("java\\.(?:lang|util)\\.\\w+");
  /** 같은 이름의 어노테이션이 여럿이면 먼저 보는 것: @Param 은 MyBatis, @Transactional 은 스프링의 것. */
  private static final List<String> ANNOTATIONS_FIRST = List.of("org.apache.ibatis.", "org.springframework.");
  /** 메서드만 준 조각의 위에 적은 package · import. */
  private static final Pattern IMPORT = Pattern.compile("(?m)^[ \\t]*(?:(import)\\s[\\w\\s.*]+|package\\s[\\w\\s.]+);[ \\t]*\\n?");
  private static final Pattern XML_ID = Pattern.compile("<(?:select|insert|update|delete)\\b[^>]*?\\bid\\s*=\\s*[\"'](\\w+)");
  /** 대화에 보내는 글 길이(글자): 클래스 하나 · 모두 · 사용 예 하나. 노트북에서 읽는 시간이 이 길이에 비례한다. */
  private static final int CLASS_LIMIT = 2_000;
  public static final int LIMIT = 8_000;
  private static final int USAGE_LIMIT = 2_500;
  private static final int USAGES = 2;
  private static final int REFERENCES = 50;
  private static final int SAME_NAME = 3;
  private static final int CONSTANTS = 30;
  private static final int SIMILAR = 5;
  /** 이름이 흔한지 볼 만큼의 메서드 수. */
  private static final int USAGE_METHODS = 10;
  private static final String ACCESSOR = "^(?:get|set|is|with)(?=[A-Z])";
  /** 클래스 없이 적은 코드 조각을 감싸는 이름. */
  public static final String SNIPPET = "Answer__";
  /** 메서드 안의 문장들만 준 조각을 감싼 메서드. */
  public static final String BODY = "answer__";

  /**
   * AI 에게 줄 [실제 메서드] · [사용 예]. 없거나 못 읽으면 빈 글.
   *
   * @param current  보고 있는 파일. 여기서 쓰는 클래스들도 넣는다. 없으면 null
   * @param question 질문이나 고칠 내용. 여기 적힌 클래스를 먼저 넣고, 사용 예를 찾는다
   * @param whole    통째로 보내서 메서드 목록이 필요 없는 파일들
   */
  public static String describe(Project project, @Nullable VirtualFile current, String question, Set<Path> whole, int limit) {
    try {
      return DumbService.isDumb(project) ? "" : find(project, current, question, whole, limit);
    }
    catch (ProcessCanceledException e) {
      throw e;
    }
    catch (RuntimeException e) {
      LOG.warn(FAILED, e);
      return "";
    }
  }

  private static String find(Project project, @Nullable VirtualFile current, String question, Set<Path> whole, int limit) {
    Set<PsiClass> named = new LinkedHashSet<>();
    Matcher m = TYPE_NAME.matcher(question);
    while (m.find()) {
      // 요청 글의 「Count · Summary · Tab」 은 그냥 영어 낱말이다. 한 낱말 이름은 프로젝트 소스에 있는 클래스만 본다.
      boolean word = ONE_WORD.matcher(m.group()).matches();
      for (PsiClass c : classes(project, m.group())) if (!word || path(c) != null) named.add(c);
    }
    Set<PsiClass> used = new LinkedHashSet<>(named);
    PsiJavaFile file = java(project, current);
    if (file != null) {
      for (PsiJavaCodeReferenceElement r : PsiTreeUtil.findChildrenOfType(file, PsiJavaCodeReferenceElement.class)) {
        if (r instanceof PsiReferenceExpression e && e.isQualified()) continue;
        if (r.resolve() instanceof PsiClass c && !(c instanceof PsiTypeParameter) && c.getContainingFile() != file) used.add(c);
      }
    }
    StringBuilder list = new StringBuilder();
    // 소스가 안 간 유틸 · 빌더를 먼저.
    List<PsiClass> order = new ArrayList<>(used);
    order.sort(Comparator.comparing(c -> named.contains(c) ? 0 : HELPER.matcher(String.valueOf(c.getName())).matches() ? 1 : 2));
    for (PsiClass c : order) {
      Path at = path(c);
      if (c.getQualifiedName() == null || KNOWN.matcher(c.getQualifiedName()).matches() || c.isAnnotationType() || at != null && whole.contains(at)) continue;
      String one = members(c);
      if (one.isEmpty() || list.length() + one.length() > limit) continue;
      list.append(one);
    }
    Set<PsiClass> targets = new LinkedHashSet<>(named);
    Set<String> words = new HashSet<>();
    m = NAME.matcher(question);
    while (m.find()) words.add(m.group());
    if (file != null) for (PsiClass c : file.getClasses()) if (HELPER.matcher(String.valueOf(c.getName())).matches() || !calledBy(c, words).isEmpty()) targets.add(c);
    StringBuilder usages = new StringBuilder();
    int n = 0;
    for (PsiClass c : targets) {
      if (n == USAGES) break;
      String u = usage(project, c, words);
      if (u.isEmpty() || usages.indexOf(u) >= 0) continue;
      usages.append(u);
      n++;
    }
    return (list.isEmpty() ? "" : "[실제 메서드] 소스 · 라이브러리에서 읽은 것이다. 이 클래스들에서는 여기 있는 메서드만 부른다. 필요한 것이 없으면 지어내지 말고 없다고 적는다.\n" + list + "\n")
         + (usages.isEmpty() ? "" : "[사용 예] 프로젝트에서 이미 이렇게 부르고 있다. 부르는 차례 · 목록을 넘기는 방식까지 그대로 따른다.\n" + usages + "\n");
  }

  /** {@link #describe} 를 백그라운드에서. */
  public static String read(Project project, String question, int limit) {
    return ReadAction.nonBlocking(() -> describe(project, null, question, Set.of(), limit)).expireWhen(project::isDisposed).executeSynchronously();
  }

  /** 있으면 좋은 것이라, 깨진 클래스 파일 등으로 실패해도 하던 일을 멈추지 않는다. */
  private static List<Invented> quiet(NonBlockingReadAction<List<Invented>> action) {
    try {
      return action.executeSynchronously();
    }
    catch (ProcessCanceledException e) {
      throw e;
    }
    catch (RuntimeException e) {
      LOG.warn(FAILED, e);
      return List.of();
    }
  }

  private static List<PsiClass> classes(Project project, String name) {
    PsiClass[] all = PsiShortNamesCache.getInstance(project).getClassesByName(name, GlobalSearchScope.allScope(project));
    // 여러 모듈이 같은 jar 를 물면 같은 클래스가 여러 번 나온다.
    Map<String, PsiClass> out = new LinkedHashMap<>();
    for (PsiClass c : all) if (c.getQualifiedName() != null && !KNOWN.matcher(c.getQualifiedName()).matches()) out.putIfAbsent(c.getQualifiedName(), c);
    if (out.size() <= SAME_NAME) return List.copyOf(out.values());
    AiCuts.note("같은 이름 클래스 " + SAME_NAME + "개", name + " 이 " + out.size() + "개라 어느 것인지 몰라 메서드 목록을 보내지 않음: " + String.join(", ", out.keySet()));
    return List.of();
  }

  /** 답이 import 없이 쓴 이름의 클래스: 프로젝트 · 라이브러리에 하나뿐인 것, 없으면 업무 코드가 쓰는 라이브러리의 것. 어느 것인지 모르면 null. */
  private static @Nullable PsiClass toImport(Project project, String name, String code) {
    boolean annotation = Pattern.compile("@" + Pattern.quote(name) + "(?![\\w$])").matcher(code).find();
    Map<String, PsiClass> own = new LinkedHashMap<>();
    Map<String, PsiClass> known = new LinkedHashMap<>();
    boolean seen = false;
    for (PsiClass c : PsiShortNamesCache.getInstance(project).getClassesByName(name, GlobalSearchScope.allScope(project))) {
      String q = c.getQualifiedName();
      if (q == null) continue;
      if (!KNOWN.matcher(q).matches()) own.putIfAbsent(q, c);
      else if (SEEN.matcher(q).matches()) seen = true;
      else if (EVERYDAY.matcher(q).matches() && c.getContainingClass() == null && c.hasModifierProperty(PsiModifier.PUBLIC) && c.isAnnotationType() == annotation) known.putIfAbsent(q, c);
    }
    if (!own.isEmpty()) {
      PsiClass one = own.values().iterator().next();
      return own.size() == 1 && one.getContainingClass() == null ? one : null;
    }
    if (seen) return null;
    if (known.size() == 1) return known.values().iterator().next();
    for (String first : annotation ? ANNOTATIONS_FIRST : List.of("java.")) {
      List<PsiClass> some = new ArrayList<>();
      for (Map.Entry<String, PsiClass> e : known.entrySet()) if (e.getKey().startsWith(first)) some.add(e.getValue());
      if (some.size() == 1) return some.get(0);
    }
    return null;
  }

  /** text 가 쓰는 이름들 가운데 import 할 클래스가 하나로 정해지는 것의 전체 이름들. 읽기 동작 안에서 부른다. */
  public static List<String> imports(Project project, String text, Collection<String> names) {
    List<String> out = new ArrayList<>();
    for (String n : names) {
      PsiClass c = toImport(project, n, text);
      if (c != null) out.add(c.getQualifiedName());
    }
    return out;
  }

  private static @Nullable PsiJavaFile java(Project project, @Nullable VirtualFile f) {
    return f != null && f.isValid() && PsiManager.getInstance(project).findFile(f) instanceof PsiJavaFile j ? j : null;
  }

  private static @Nullable Path path(PsiClass c) {
    VirtualFile f = c.getContainingFile() == null ? null : c.getContainingFile().getVirtualFile();
    return f == null || !f.isInLocalFileSystem() ? null : f.toNioPath();
  }

  /** 클래스 하나: 이름, 밖에서 부를 수 있는 메서드, 상수. 값만 담는 클래스는 필드 이름. */
  private static String members(PsiClass c) {
    StringBuilder b = new StringBuilder(c.isInterface() ? "interface " : c.isEnum() ? "enum " : "class ").append(c.getQualifiedName()).append('\n');
    int head = b.length();
    List<String> constants = new ArrayList<>();
    List<String> fields = new ArrayList<>();
    for (PsiField f : c.getAllFields()) {
      PsiClass owner = f.getContainingClass();
      if (owner == null || owner.getQualifiedName() != null && KNOWN.matcher(owner.getQualifiedName()).matches()) continue;
      if (f instanceof PsiEnumConstant || f.hasModifierProperty(PsiModifier.STATIC) && f.hasModifierProperty(PsiModifier.PUBLIC)) constants.add(f.getName());
      else if (!f.hasModifierProperty(PsiModifier.STATIC) && (PropertyUtilBase.findGetterForField(f) != null || PropertyUtilBase.findSetterForField(f) != null)) fields.add(f.getType().getPresentableText() + " " + f.getName());
    }
    if (!constants.isEmpty()) b.append("  상수: ").append(String.join(", ", constants.subList(0, Math.min(CONSTANTS, constants.size())))).append(constants.size() > CONSTANTS ? " …" : "").append('\n');
    if (!fields.isEmpty()) b.append("  필드(getter · setter): ").append(cut(String.join(", ", fields))).append('\n');
    for (String s : signatures(c, false)) {
      if (b.length() + s.length() > CLASS_LIMIT) {
        b.append("  …(더 있음)\n");
        AiCuts.note("메서드 목록 " + CLASS_LIMIT + "자", c.getName() + " 의 목록을 " + s + " 부터 적지 못함");
        break;
      }
      b.append("  ").append(s).append('\n');
    }
    return b.length() == head ? "" : b.toString();
  }

  private static String cut(String s) { return s.length() <= CLASS_LIMIT ? s : s.substring(0, s.lastIndexOf(',', CLASS_LIMIT)) + " …(더 있음)"; }

  /** 밖에서 부를 수 있는 메서드들(상속한 것도). Object 의 것은 뺀다. accessors 가 false 면 필드로 적은 getter · setter 도 뺀다. */
  private static Collection<String> signatures(PsiClass c, boolean accessors) {
    Set<String> out = new LinkedHashSet<>();
    for (PsiMethod m : c.getAllMethods()) {
      PsiClass owner = m.getContainingClass();
      if (owner == null || owner.getQualifiedName() != null && KNOWN.matcher(owner.getQualifiedName()).matches()) continue;
      if (!m.hasModifierProperty(PsiModifier.PUBLIC) || m.isConstructor() && owner != c || !accessors && listed(c, m)) continue;
      out.add(signature(m));
    }
    return out;
  }

  private static boolean listed(PsiClass c, PsiMethod m) {
    if (m.hasModifierProperty(PsiModifier.STATIC) || !PropertyUtilBase.isSimplePropertyAccessor(m)) return false;
    PsiField f = c.findFieldByName(PropertyUtilBase.getPropertyName(m), true);
    return f != null && !f.hasModifierProperty(PsiModifier.STATIC);
  }

  private static String signature(PsiMethod m) {
    List<String> params = new ArrayList<>();
    for (PsiParameter p : m.getParameterList().getParameters()) params.add(p.getType().getPresentableText() + " " + p.getName());
    return (m.hasModifierProperty(PsiModifier.STATIC) ? "static " : "") + (m.getReturnType() == null ? "new " : m.getReturnType().getPresentableText() + " ") + m.getName() + "(" + String.join(", ", params) + ")";
  }

  private static List<PsiMethod> calledBy(PsiClass c, Set<String> words) {
    List<PsiMethod> out = new ArrayList<>();
    for (PsiMethod m : c.getMethods()) if (!m.isConstructor() && words.contains(m.getName())) out.add(m);
    return out;
  }

  /** 프로젝트에서 이 클래스(질문에 메서드 이름이 있으면 그 메서드)를 부르는 메서드 하나. 없으면 빈 글. */
  private static String usage(Project project, PsiClass c, Set<String> words) {
    for (PsiMethod m : calledBy(c, words)) {
      String found = usage(project, c, m);
      if (!found.isEmpty()) return found;
    }
    if (signatures(c, false).isEmpty()) return "";
    String found = usage(project, c, c);
    // 주입받은 빈은 부르는 자리에 클래스 이름이 없다. 메서드로 찾는다.
    int n = 0;
    for (PsiMethod m : c.getMethods()) {
      if (!found.isEmpty() || n == USAGE_METHODS) break;
      if (!m.hasModifierProperty(PsiModifier.PUBLIC) || m.isConstructor() || listed(c, m)) continue;
      found = usage(project, c, m);
      n++;
    }
    return found;
  }

  private static String usage(Project project, PsiClass c, PsiMember target) {
    GlobalSearchScope scope = GlobalSearchScope.projectScope(project);
    // list · get 처럼 흔한 이름은 온 프로젝트를 풀어 봐야 한다.
    if (target.getName() == null || PsiSearchHelper.getInstance(project).isCheapEnoughToSearch(target.getName(), scope, null) != PsiSearchHelper.SearchCostResult.FEW_OCCURRENCES) return "";
    PsiMethod[] found = {null};
    int[] seen = {0};
    ReferencesSearch.search(target, scope).forEach(r -> {
      PsiElement e = r.getElement();
      PsiMethod in = PsiTreeUtil.getParentOfType(e, PsiMethod.class);
      if (in != null && in.getBody() != null && PsiTreeUtil.isAncestor(in.getBody(), e, true) && in.getTextLength() <= USAGE_LIMIT && !same(in, c)) found[0] = in;
      return found[0] == null && ++seen[0] < REFERENCES;
    });
    if (found[0] == null) return "";
    // 예에 나오는 클래스의 패키지를 짐작하지 않게 import 도 준다.
    Set<String> imports = new TreeSet<>();
    for (PsiJavaCodeReferenceElement r : PsiTreeUtil.findChildrenOfType(found[0], PsiJavaCodeReferenceElement.class)) {
      if (r.resolve() instanceof PsiClass used && used.getQualifiedName() != null && !KNOWN.matcher(used.getQualifiedName()).matches()) imports.add("import " + used.getQualifiedName() + ";\n");
    }
    return "── " + found[0].getContainingFile().getName() + " · " + found[0].getName() + " ──\n" + String.join("", imports) + found[0].getText() + "\n";
  }

  private static boolean same(PsiElement e, PsiClass c) { return e.getContainingFile().getOriginalFile().equals(c.getContainingFile()); }

  // ---------------------------------------------------------------- 답 견주기

  /** 답이나 같이 고친 파일들이 새로 만든 것: 클래스마다 메서드 · 필드 이름(소문자), 클래스 없이 적은 메서드, 매퍼 문장 id. */
  private static final class Declared {
    final Map<String, Set<String>> byClass = new HashMap<>();
    final Set<String> loose = new HashSet<>();
    /** 클래스 없이 적은 메서드의 이름마다 본문들. 본문이 없는 선언은 빈 글이다. */
    final Map<String, Set<String>> bodies = new HashMap<>();
    final Set<String> statements = new HashSet<>();

    /** borrowed: 조각을 감싸며 빌려 온 필드들. 답이 만든 것이 아니다. */
    void java(PsiJavaFile f, Set<String> borrowed) {
      for (PsiClass c : PsiTreeUtil.findChildrenOfType(f, PsiClass.class)) {
        if (c.getName() == null || c instanceof PsiTypeParameter) continue;
        Set<String> names = SNIPPET.equals(c.getName()) ? loose : byClass.computeIfAbsent(c.getName(), k -> new HashSet<>());
        for (PsiMethod m : c.getMethods()) {
          names.add(m.getName().toLowerCase(Locale.ROOT));
          if (names == loose) bodies.computeIfAbsent(m.getName(), k -> new HashSet<>()).add(m.getBody() == null ? "" : m.getBody().getText());
        }
        for (PsiField m : c.getFields()) if (names != loose || !borrowed.contains(m.getName())) names.add(m.getName().toLowerCase(Locale.ROOT));
        for (PsiRecordComponent m : c.getRecordComponents()) if (m.getName() != null) names.add(m.getName().toLowerCase(Locale.ROOT));
      }
    }

    void xml(String text) {
      Matcher id = XML_ID.matcher(text);
      while (id.find()) statements.add(id.group(1));
    }

    boolean has(Invented i) {
      if (statements.contains(i.name())) return true;
      String name = i.name().toLowerCase(Locale.ROOT);
      String field = i.name().replaceFirst(ACCESSOR, "").toLowerCase(Locale.ROOT);
      for (String o : i.owners()) {
        Set<String> names = byClass.get(o);
        if (names != null && (i.real().isEmpty() || names.contains(name) || names.contains(field))) return true;
      }
      if (!i.name().equals(i.in())) return loose.contains(name) || loose.contains(field);
      // 이름이 같은 메서드 안에서 부르는 것은 감싼 것이지 만든 것이 아니다. 인터페이스면 선언을, 클래스면 이것을 부르지 않는 같은 이름의 메서드를 적었어야 만든 것이다.
      return bodies.getOrDefault(i.name(), Set.of()).stream().anyMatch(b -> i.face() ? b.isEmpty() : !b.isEmpty() && !b.contains(i.on() + "." + i.name()));
    }
  }

  /**
   * 대화의 답에 든 자바 코드가 부르는, 소스에 없는 메서드들. 답이 새로 만드는 메서드 · 필드 · 매퍼 문장은 뺀다.
   *
   * @param current 보고 있던 파일. import · 필드를 빌려 쓴다. 없으면 null
   * @param now     이번 답의 코드들
   * @param before  앞 답들의 코드. 거기서 만든 것은 아직 저장하지 않았어도 있는 것으로 본다
   */
  static List<Invented> inAnswer(Project project, @Nullable VirtualFile current, List<AiMarkdown.Block> now, List<AiMarkdown.Block> before) {
    return quiet(ReadAction.nonBlocking(() -> {
      if (DumbService.isDumb(project)) return List.<Invented>of();
      PsiJavaFile context = java(project, current);
      Set<String> borrowed = new HashSet<>();
      if (context != null && context.getClasses().length > 0) for (PsiField f : context.getClasses()[0].getFields()) borrowed.add(f.getName());
      Declared made = new Declared();
      List<PsiJavaFile> files = new ArrayList<>();
      for (List<AiMarkdown.Block> blocks : List.of(before, now)) {
        for (AiMarkdown.Block b : blocks) {
          if (b.lang().equalsIgnoreCase("xml")) made.xml(b.text());
          PsiJavaFile f = b.lang().equalsIgnoreCase("java") ? parse(project, context, b.text()) : null;
          if (f == null) continue;
          made.java(f, borrowed);
          if (blocks == now) files.add(f);
        }
      }
      Map<String, Invented> out = new LinkedHashMap<>();
      for (PsiJavaFile f : files) for (Invented i : invented(project, f)) if (!made.has(i)) out.putIfAbsent(i.call(), i);
      return List.copyOf(out.values());
    }).expireWhen(project::isDisposed));
  }

  /** 답의 자바 코드. 메서드만 준 조각은 {@link #SNIPPET} 클래스로 감싼다. 자바가 아니면 null. 읽기 동작 안에서 부른다. */
  public static @Nullable PsiJavaFile answer(Project project, String code) { return parse(project, null, code); }

  /** 고친 자바 파일이 새로 부르는, 소스에 없는 메서드들. all 은 같이 고친 파일들(자바 · 매퍼 XML)의 고친 뒤 글. */
  public static List<Invented> inFile(Project project, String before, String after, List<String> all) {
    return quiet(ReadAction.nonBlocking(() -> {
      if (DumbService.isDumb(project)) return List.<Invented>of();
      Set<String> had = new HashSet<>();
      for (Invented i : invented(project, file(project, before))) had.add(i.call());
      Declared made = new Declared();
      for (String text : all) {
        if (text.stripLeading().startsWith("<")) made.xml(text);
        else if (DECLARES_TYPE.matcher(text).find()) made.java(file(project, text), Set.of());
      }
      List<Invented> out = new ArrayList<>();
      for (Invented i : invented(project, file(project, after))) if (had.add(i.call()) && !made.has(i)) out.add(i);
      return out;
    }).expireWhen(project::isDisposed));
  }

  private static PsiJavaFile file(Project project, String text) {
    return (PsiJavaFile)PsiFileFactory.getInstance(project).createFileFromText("Answer.java", JavaFileType.INSTANCE, text);
  }

  /** 코드 조각을 파일로: 통째인 파일 · 클래스 안의 메서드들 · 메서드 안의 문장들 가운데 문법 에러가 가장 적은 꼴. 자바가 아니면 null. */
  private static @Nullable PsiJavaFile parse(Project project, @Nullable PsiJavaFile context, String code) {
    StringBuilder head = new StringBuilder();
    if (context != null && !context.getPackageName().isEmpty()) head.append("package ").append(context.getPackageName()).append(";\n");
    head.append("import java.util.*;\n");
    PsiImportList imports = context == null ? null : context.getImportList();
    if (imports != null) head.append(imports.getText()).append('\n');
    // 답은 import 를 빼먹곤 한다. 이름이 하나뿐인 클래스는 찾아 넣는다.
    Set<String> names = new LinkedHashSet<>();
    Matcher m = TYPE_NAME.matcher(code);
    while (m.find()) names.add(m.group());
    for (String n : names) {
      if (head.indexOf("." + n + ";") >= 0 || code.contains("." + n + ";")) continue;
      PsiClass found = toImport(project, n, code);
      if (found != null) head.append("import ").append(found.getQualifiedName()).append(";\n");
    }
    StringBuilder fields = new StringBuilder();
    if (context != null && context.getClasses().length > 0) for (PsiField f : context.getClasses()[0].getFields()) if (f.getContainingFile() == context && f.isPhysical()) fields.append(f.getText()).append('\n');
    boolean type = DECLARES_TYPE.matcher(code).find();
    String whole = !type ? "" : code.contains("import ") || code.stripLeading().startsWith("package ") ? withImports(code, head.toString()) : head + code;
    Matcher i = IMPORT.matcher(code);
    while (i.find()) if (i.group(1) != null) head.append(i.group().strip()).append('\n');
    code = i.replaceAll("");
    String open = head + "class " + SNIPPET + " {\n" + fields;
    List<String> shapes = List.of(type ? whole : open + code + "\n}", type ? open + code + "\n}" : open + "void " + BODY + "() {\n" + code + "\n}\n}");
    PsiJavaFile best = null;
    int errors = Integer.MAX_VALUE;
    for (String s : shapes) {
      if (type && errors == 0) break;
      PsiJavaFile f = file(project, s);
      // 클래스와 클래스 없는 메서드를 섞어 적은 답은 통째로 감싼다.
      if (type && s.equals(whole) && Arrays.stream(f.getClasses()).anyMatch(c -> c instanceof PsiImplicitClass)) continue;
      int n = PsiTreeUtil.findChildrenOfType(f, PsiErrorElement.class).size();
      if (n >= errors) continue;
      best = f;
      errors = n;
    }
    // 자바가 아닌 글(XML · SQL)은 에러투성이다.
    return errors > MAX_ERRORS ? null : best;
  }

  private static final int MAX_ERRORS = 5;

  /** 답이 적은 package · import 뒤에 빠진 import 를 더한다. */
  private static String withImports(String code, String head) {
    Matcher p = Pattern.compile("(?m)^\\s*package\\s+[\\w.]+\\s*;").matcher(code);
    String imports = head.replaceFirst("(?m)^package .*;\\n", "");
    return p.find() ? code.substring(0, p.end()) + "\n" + imports + code.substring(p.end()) : imports + code;
  }

  private static List<Invented> invented(Project project, PsiFile file) {
    List<Invented> out = new ArrayList<>();
    // JDK 가 안 잡힌 프로젝트에서는 아무것도 풀리지 않는다.
    if (JavaPsiFacade.getInstance(project).findClass("java.lang.String", GlobalSearchScope.allScope(project)) == null) return out;
    for (PsiMethodCallExpression call : PsiTreeUtil.findChildrenOfType(file, PsiMethodCallExpression.class)) {
      PsiReferenceExpression ref = call.getMethodExpression();
      PsiExpression on = ref.getQualifierExpression();
      String name = ref.getReferenceName();
      if (on == null || on instanceof PsiSuperExpression || name == null || ref.multiResolve(true).length > 0) continue;
      PsiElement target = on instanceof PsiReferenceExpression r ? r.resolve() : null;
      if (target == null && on instanceof PsiReferenceExpression r && !r.isQualified() && TYPE_NAME.matcher(r.getText()).matches()) {
        if (PsiShortNamesCache.getInstance(project).getClassesByName(r.getText(), GlobalSearchScope.allScope(project)).length == 0 && !unread(project, file, r.getText())) out.add(new Invented(r.getText() + "." + name, List.of(), name, Set.of(r.getText()), in(call), r.getText(), false));
        continue;
      }
      PsiClass c = target instanceof PsiClass t ? t : PsiUtil.resolveClassInClassTypeOnly(on.getType());
      if (target == null && c == null && on instanceof PsiReferenceExpression r && !r.isQualified()) {
        // 필드 선언 없이 메서드만 준 조각: userMapper 는 프로젝트에 하나뿐인 UserMapper 로 본다.
        PsiClass[] named = PsiShortNamesCache.getInstance(project).getClassesByName(StringUtil.capitalize(r.getText()), GlobalSearchScope.projectScope(project));
        if (named.length == 1) c = named[0];
      }
      if (c == null || c instanceof PsiTypeParameter || c.getContainingFile() == file || c.findMethodsByName(name, true).length > 0 || generated(c, name) || !complete(c, new HashSet<>())) continue;
      List<String> real = new ArrayList<>(signatures(c, true));
      real.removeIf(x -> x.startsWith("new "));
      real.sort(Comparator.comparingInt(s -> EditDistance.optimalAlignment(name, s.substring(0, s.indexOf('(')).replaceFirst(".* ", ""), false)));
      Set<String> owners = new HashSet<>();
      for (PsiClass o : InheritanceUtil.getSuperClasses(c)) owners.add(o.getName());
      // 만들어지는 builder 의 메서드는 바깥 클래스의 필드다.
      for (PsiClass o = c; o != null; o = o.getContainingClass()) owners.add(o.getName());
      out.add(new Invented(c.getName() + "." + name, List.copyOf(real.subList(0, Math.min(SIMILAR, real.size()))), name, owners, in(call), on.getText(), c.isInterface()));
    }
    return out;
  }

  /** 프로젝트에 붙지 않은 라이브러리(그 패키지도 못 읽는 것)에서 import 했을 수 있는 이름인가. 있는지 알 수 없다. */
  private static boolean unread(Project project, PsiFile file, String name) {
    PsiImportList list = file instanceof PsiJavaFile j ? j.getImportList() : null;
    if (list == null) return false;
    for (PsiImportStatement i : list.getImportStatements()) {
      String q = i.getQualifiedName();
      if (q == null || !i.isOnDemand() && !q.endsWith("." + name)) continue;
      if (JavaPsiFacade.getInstance(project).findPackage(i.isOnDemand() ? q : StringUtil.getPackageName(q)) == null) return true;
    }
    return false;
  }

  private static @Nullable String in(PsiElement call) {
    PsiMethod m = PsiTreeUtil.getParentOfType(call, PsiMethod.class);
    return m == null ? null : m.getName();
  }

  /** 컴파일할 때 만들어지는 것인가(lombok 플러그인이 꺼져 있어도 없는 메서드라고 하지 않게). */
  private static boolean generated(PsiClass c, String name) {
    if (name.matches("(?:toB|b)uilder")) return true;
    String field = name.replaceFirst(ACCESSOR, "");
    if (field.equals(name)) return false;
    for (PsiField f : c.getAllFields()) if (f.getName().equalsIgnoreCase(field) || f.getName().equalsIgnoreCase("is" + field)) return true;
    return false;
  }

  /** 클래스에 그 이름의 메서드 · 필드 · 안쪽 클래스가 있는가. 상위 클래스를 못 읽으면 없다고 할 수 없어 true. */
  public static boolean has(PsiClass c, String name) {
    return c.findMethodsByName(name, true).length > 0 || c.findFieldByName(name, true) != null || c.findInnerClassByName(name, true) != null || generated(c, name) || !complete(c, new HashSet<>());
  }

  /** 상위 클래스까지 다 읽을 수 있는가. 못 읽는 것이 있으면 메서드가 없다고 할 수 없다. */
  private static boolean complete(PsiClass c, Set<PsiClass> seen) {
    if (!seen.add(c)) return true;
    for (PsiClassType t : c.getSuperTypes()) {
      PsiClass s = t.resolve();
      if (s == null || !complete(s, seen)) return false;
    }
    return true;
  }
}
