package ei.db.gen;

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiAnnotationMemberValue;
import com.intellij.psi.PsiArrayType;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiClassType;
import com.intellij.psi.PsiComment;
import com.intellij.psi.PsiDirectory;
import com.intellij.psi.PsiDocCommentOwner;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiEnumConstant;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiJavaCodeReferenceElement;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiLiteralExpression;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiModifier;
import com.intellij.psi.PsiModifierListOwner;
import com.intellij.psi.PsiPackage;
import com.intellij.psi.PsiNameValuePair;
import com.intellij.psi.PsiPrimitiveType;
import com.intellij.psi.PsiRecordComponent;
import com.intellij.psi.PsiType;
import com.intellij.psi.PsiTypeParameter;
import com.intellij.psi.PsiTypes;
import com.intellij.psi.PsiWhiteSpace;
import com.intellij.psi.PsiWildcardType;
import com.intellij.psi.javadoc.PsiDocComment;
import com.intellij.psi.search.GlobalSearchScope;
import ei.db.ts.TsModel;
import ei.db.ts.TsModel.Ann;
import ei.db.ts.TsModel.Cls;
import ei.db.ts.TsModel.Field;
import ei.db.ts.TsModel.JType;
import ei.db.ts.TsModel.Kind;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 프로젝트 자바 클래스(PSI) → TsModel. 고른 클래스에서 필드 형식 · 부모 · 형식 인자로 닿는 클래스를 따라가 함께 읽는다.
 * JDK · 스프링 · Jackson 같은 틀 클래스는 따라가지 않는다(TsGen 이 이름으로 형식을 정한다). 모두 read action 안에서 부른다.
 */
final class TsRead {
  private TsRead() {}

  /** 한 번에 읽는 클래스 수 한도(라이브러리 엔티티를 끝없이 따라가지 않게). */
  static final int MAX_CLASSES = 3000;

  /** 따라가지 않는 패키지 머리. */
  private static final List<String> SKIP = List.of("java.", "javax.", "jakarta.", "kotlin.", "kotlinx.", "scala.", "groovy.",
      "org.springframework.", "com.fasterxml.", "org.apache.", "lombok.", "io.swagger.", "org.hibernate.", "reactor.",
      "com.google.", "org.slf4j.", "org.mybatis.", "org.openapitools.", "io.micrometer.", "org.jetbrains.");
  private static final String OBJECT = "java.lang.Object";
  private static final String JSON_VALUE = "JsonValue";
  private static final String VALUE = "value";

  /** 다 읽었으면 classes, 한도에서 멈췄으면 cut 이 true. beans 는 고른 것 가운데 컨트롤러 · 서비스 · 매퍼라 뺀 클래스 이름. */
  record Read(List<Cls> classes, boolean cut, List<String> beans) {}

  static Read read(Project project, Collection<String> rootNames) {
    JavaPsiFacade facade = JavaPsiFacade.getInstance(project);
    GlobalSearchScope scope = GlobalSearchScope.allScope(project);
    Deque<PsiClass> queue = new ArrayDeque<>();
    Set<String> roots = new LinkedHashSet<>(rootNames);
    List<String> beans = new ArrayList<>();
    for (String qn : rootNames) {
      PsiClass c = facade.findClass(qn, scope);
      if (c == null) continue;
      if (bean(c)) beans.add(c.getName());
      else queue.add(c);
    }
    Map<String, Cls> out = new LinkedHashMap<>();
    boolean cut = false;
    while (!queue.isEmpty()) {
      ProgressManager.checkCanceled();
      PsiClass c = queue.poll();
      String qn = c.getQualifiedName();
      if (qn == null || out.containsKey(qn) || c.isInterface() || c.isAnnotationType()) continue;
      if (out.size() >= MAX_CLASSES) {
        cut = true;
        break;
      }
      out.put(qn, cls(c, roots.contains(qn), queue));
    }
    return new Read(new ArrayList<>(out.values()), cut, beans);
  }

  private static Cls cls(PsiClass c, boolean root, Deque<PsiClass> queue) {
    String qn = c.getQualifiedName();
    List<Ann> classAnns = anns(c);
    String comment = TsModel.comment(classAnns, docText(c));
    if (c.isEnum()) {
      List<String> values = new ArrayList<>();
      for (PsiField f : c.getFields()) if (f instanceof PsiEnumConstant) values.add(f.getName());
      boolean jsonValue = false;
      for (PsiMethod m : c.getMethods()) if (has(m, JSON_VALUE)) jsonValue = true;
      for (PsiField f : c.getFields()) if (!(f instanceof PsiEnumConstant) && has(f, JSON_VALUE)) jsonValue = true;
      return new Cls(qn, c.getName(), List.of(), null, List.of(), comment, true, jsonValue ? null : values, root);
    }
    List<String> params = new ArrayList<>();
    for (PsiTypeParameter p : c.getTypeParameters()) params.add(p.getName());
    JType parent = null;
    PsiClassType[] ext = c.getExtendsListTypes();
    if (!c.isRecord() && ext.length > 0) {
      PsiClass pc = ext[0].resolve();
      if (pc == null || !OBJECT.equals(pc.getQualifiedName())) parent = type(ext[0], queue);
    }
    String naming = TsModel.naming(classAnns);
    List<Field> fields = new ArrayList<>();
    if (c.isRecord()) {
      for (PsiRecordComponent rc : c.getRecordComponents()) {
        List<Ann> anns = anns(rc);
        if (TsModel.ignored(anns) || beanType(rc.getType())) continue;
        fields.add(field(rc.getName(), rc.getType(), anns, comment(rc), naming, true, queue));
      }
    } else {
      for (PsiField f : c.getFields()) {
        if (f.hasModifierProperty(PsiModifier.STATIC) || f.hasModifierProperty(PsiModifier.TRANSIENT)) continue;
        List<Ann> anns = anns(f);
        if (TsModel.ignored(anns) || beanType(f.getType())) continue;
        fields.add(field(f.getName(), f.getType(), anns, comment(f), naming, false, queue));
      }
    }
    return new Cls(qn, c.getName(), params, parent, fields, comment, false, null, root);
  }

  private static Field field(String name, PsiType t, List<Ann> anns, String comment, String naming, boolean record, Deque<PsiClass> queue) {
    boolean primitiveBoolean = PsiTypes.booleanType().equals(t);
    return new Field(TsModel.jsonName(name, anns, naming, primitiveBoolean, record), type(t, queue),
                     TsModel.required(anns), TsModel.asString(anns), TsModel.comment(anns, comment));
  }

  /** PSI 형식 → JType. 따라갈 프로젝트 · 라이브러리 클래스는 queue 에 넣는다. */
  private static JType type(PsiType t, Deque<PsiClass> queue) {
    if (t instanceof PsiArrayType a) {
      JType c = type(a.getComponentType(), queue);
      return c.withDims(c.dims() + 1);
    }
    if (t instanceof PsiPrimitiveType p) return new JType(Kind.PRIMITIVE, p.getName(), List.of(), 0);
    if (t instanceof PsiWildcardType w) {
      PsiType bound = w.getExtendsBound();
      return w.isExtends() && bound != null ? type(bound, queue) : JType.ANY_TYPE;
    }
    if (t instanceof PsiClassType ct) {
      PsiClass c = ct.resolve();
      if (c instanceof PsiTypeParameter) return new JType(Kind.VAR, c.getName(), List.of(), 0);
      List<JType> args = new ArrayList<>();
      for (PsiType a : ct.getParameters()) args.add(type(a, queue));
      if (c == null || c.getQualifiedName() == null) return new JType(Kind.CLASS, ct.getClassName(), args, 0);
      if (follow(c)) queue.add(c);
      return new JType(Kind.CLASS, c.getQualifiedName(), args, 0);
    }
    return JType.ANY_TYPE;
  }

  private static boolean follow(PsiClass c) {
    String qn = c.getQualifiedName();
    if (qn == null || c.isInterface() || c.isAnnotationType()) return false;
    for (String s : SKIP) if (qn.startsWith(s)) return false;
    return true;
  }

  // ---- 주석 · 설명 ----

  private static boolean has(PsiModifierListOwner owner, String simpleName) {
    for (Ann a : anns(owner)) if (a.name().equals(simpleName)) return true;
    return false;
  }

  private static List<Ann> anns(PsiModifierListOwner owner) {
    List<Ann> r = new ArrayList<>();
    if (owner.getModifierList() == null) return r;
    for (PsiAnnotation a : owner.getModifierList().getAnnotations()) {
      PsiJavaCodeReferenceElement ref = a.getNameReferenceElement();
      if (ref == null || ref.getReferenceName() == null) continue;
      Map<String, String> attrs = new LinkedHashMap<>();
      for (PsiNameValuePair p : a.getParameterList().getAttributes()) {
        attrs.put(p.getName() == null ? VALUE : p.getName(), value(p.getValue()));
      }
      r.add(new Ann(ref.getReferenceName(), attrs));
    }
    return r;
  }

  /** 주석 값: 글자 상수(이어 붙인 것 · 상수 필드 포함)는 그 값, 아니면 소스 글. */
  private static String value(PsiAnnotationMemberValue v) {
    if (v == null) return "";
    if (v instanceof PsiLiteralExpression lit && lit.getValue() instanceof String s) return s;
    Object constant = JavaPsiFacade.getInstance(v.getProject()).getConstantEvaluationHelper().computeConstantExpression(v);
    if (constant instanceof String s) return s;
    return v.getText();
  }

  private static String docText(PsiDocCommentOwner owner) {
    PsiDocComment doc = owner.getDocComment();
    return doc == null ? "" : doc.getText();
  }

  /** 필드 설명: 문서 주석 → 바로 위 줄 주석(필드 안 · 앞) → 같은 줄 끝 // 주석. */
  private static String comment(PsiElement member) {
    if (member instanceof PsiDocCommentOwner d && d.getDocComment() != null) return d.getDocComment().getText();
    StringBuilder above = new StringBuilder();
    for (PsiElement e = member.getFirstChild(); e instanceof PsiComment || e instanceof PsiWhiteSpace; e = e.getNextSibling()) {
      if (e instanceof PsiComment pc && !(pc instanceof PsiDocComment)) above.append(pc.getText()).append('\n');
    }
    for (PsiElement e = member.getPrevSibling(); e instanceof PsiComment || e instanceof PsiWhiteSpace; e = e.getPrevSibling()) {
      if (e instanceof PsiWhiteSpace w && w.getText().indexOf('\n') != w.getText().lastIndexOf('\n')) break;
      if (e instanceof PsiComment pc && !(pc instanceof PsiDocComment) && !sameLineAsPrevious(pc)) above.insert(0, pc.getText() + "\n");
    }
    if (!above.isEmpty()) return above.toString();
    // 같은 줄 끝 주석은 파서가 필드 끝에 붙이기도, 필드 뒤에 두기도 한다.
    if (member.getLastChild() instanceof PsiComment pc && !(pc instanceof PsiDocComment)) return pc.getText();
    PsiElement next = member.getNextSibling();
    if (next instanceof PsiWhiteSpace w && w.getText().indexOf('\n') < 0) next = next.getNextSibling();
    if (next instanceof PsiComment pc && !(pc instanceof PsiDocComment)) return pc.getText();
    // 레코드 칸 · 마지막 필드는 // 가 다음 쉼표 · 괄호 뒤에 붙기도 한다.
    if (next != null && (next.getText().equals(",") || next.getText().equals(";"))) {
      PsiElement after = next.getNextSibling();
      if (after instanceof PsiWhiteSpace w && w.getText().indexOf('\n') < 0) after = after.getNextSibling();
      if (after instanceof PsiComment pc && !(pc instanceof PsiDocComment)) return pc.getText();
    }
    return "";
  }

  /** 앞 필드 줄 끝에 붙은 // 인가(그러면 앞 필드의 설명이다). */
  private static boolean sameLineAsPrevious(PsiComment c) {
    PsiElement prev = c.getPrevSibling();
    return prev != null && !(prev instanceof PsiWhiteSpace w && w.getText().contains("\n"));
  }

  // ---- 고른 것 → 클래스 이름 ----

  /** 패키지 · 파일 · 클래스를 넣을 때 쓸 클래스 전체 이름들. 패키지는 하위 패키지까지, 컨트롤러 · 서비스 · 인터페이스는 뺀다. */
  static List<String> collect(Collection<PsiElement> picked, int limit) {
    Set<String> r = new LinkedHashSet<>();
    for (PsiElement e : picked) collect(e, r, limit);
    return new ArrayList<>(r);
  }

  private static void collect(PsiElement e, Set<String> out, int limit) {
    if (out.size() >= limit) return;
    ProgressManager.checkCanceled();
    if (e instanceof PsiClass c) {
      if (dto(c)) out.add(c.getQualifiedName());
    } else if (e instanceof PsiJavaFile f) {
      for (PsiClass c : f.getClasses()) collect(c, out, limit);
    } else if (e instanceof PsiDirectory d) {
      for (PsiFile f : d.getFiles()) collect(f, out, limit);
      for (PsiDirectory sub : d.getSubdirectories()) collect(sub, out, limit);
    } else if (e instanceof PsiPackage p) {
      for (PsiDirectory d : p.getDirectories(GlobalSearchScope.projectScope(p.getProject()))) collect(d, out, limit);
    }
  }

  private static boolean dto(PsiClass c) {
    return c.getQualifiedName() != null && !c.isInterface() && !c.isAnnotationType() && !bean(c);
  }

  /** 컨트롤러 · 서비스 · 매퍼 같은 스프링 부품인가(주석은 이름만 본다). */
  private static boolean bean(PsiClass c) {
    List<Ann> names = new ArrayList<>();
    if (c.getModifierList() == null) return false;
    for (PsiAnnotation a : c.getModifierList().getAnnotations()) {
      PsiJavaCodeReferenceElement ref = a.getNameReferenceElement();
      if (ref != null && ref.getReferenceName() != null) names.add(new Ann(ref.getReferenceName(), Map.of()));
    }
    return TsModel.bean(names);
  }

  /** 필드 형식이 주입받는 부품(서비스 · 매퍼 등)인가. */
  private static boolean beanType(PsiType t) {
    return t instanceof PsiClassType ct && ct.resolve() instanceof PsiClass c && !(c instanceof PsiTypeParameter) && bean(c);
  }

  /** 편집기 커서가 있는 바깥쪽 클래스(맨 위 클래스가 아니라 커서를 감싼 가장 안쪽 이름 있는 클래스). */
  static PsiClass classAt(PsiFile file, int offset) {
    if (!(file instanceof PsiJavaFile)) return null;
    PsiElement e = file.findElementAt(offset);
    while (e != null && !(e instanceof PsiFile)) {
      if (e instanceof PsiClass c && c.getQualifiedName() != null && !(c instanceof PsiTypeParameter)) return c;
      e = e.getParent();
    }
    PsiClass[] all = ((PsiJavaFile) file).getClasses();
    return all.length == 0 ? null : all[0];
  }
}
