package ei.db.mybatis;

import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.pom.Navigatable;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiAnnotationMemberValue;
import com.intellij.psi.PsiArrayInitializerMemberValue;
import com.intellij.psi.PsiArrayType;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiClassType;
import com.intellij.psi.PsiComment;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiExpression;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiJavaCodeReferenceElement;
import com.intellij.psi.PsiJavaDocumentedElement;
import com.intellij.psi.PsiLiteralExpression;
import com.intellij.psi.PsiMember;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiMethodCallExpression;
import com.intellij.psi.PsiMethodReferenceExpression;
import com.intellij.psi.PsiModifierListOwner;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.PsiPrimitiveType;
import com.intellij.psi.PsiRecordComponent;
import com.intellij.psi.PsiStatement;
import com.intellij.psi.PsiSubstitutor;
import com.intellij.psi.PsiType;
import com.intellij.psi.PsiTypeParameter;
import com.intellij.psi.PsiWhiteSpace;
import com.intellij.psi.PsiWildcardType;
import com.intellij.psi.javadoc.PsiDocComment;
import com.intellij.psi.util.InheritanceUtil;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.util.TypeConversionUtil;
import ei.db.front.FixRank;
import ei.db.front.FixSpot;
import ei.db.front.FixSpot.Kind;
import ei.db.front.FixSpot.Side;
import ei.db.front.FrontSpots;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 「고칠 곳 찾기」의 서버 쪽: 컨트롤러 메서드 하나에서 서비스 · 매퍼 · 쿼리 · 리포지토리와 그 사이를 오가는 DTO 를 고칠 수 있는 곳들로 모은다.
 * 다른 서버를 부르는 곳에서는 멈추고 그 자리를 적는다. {@link CodeFlow#read} 안에서 돈다.
 */
final class FixTrace {
  /** 고칠 수 있는 곳 하나와 그 자리. key 가 같으면 같은 곳이다. */
  record Place(String key, FixSpot spot, Navigatable nav) {}

  /** 모은 곳들. labels 는 DTO 필드 설명 · 쿼리 주석의 「설명 → 필드」. cut 은 너무 많아 일부만 모은 것. */
  record Result(List<Place> places, Map<String, Set<String>> labels, boolean cut) {}

  /** 컨트롤러에서 서비스를 몇 번 건너까지 따라가는지. 더 깊은 곳은 대개 여러 기능이 같이 쓰는 공통 코드다. */
  private static final int MAX_LEVELS = 3;
  private static final int MAX_PLACES = 150;
  private static final int MAX_DTO_LEVELS = 3;
  private static final int MAX_NESTED = 12;
  /** 필드를 이만큼 옮겨 담아야 「옮겨 담는 코드」로 본다. 등록자 하나만 채우는 메서드는 아니다. */
  private static final int MIN_COPIED = 2;

  private static final String REPOSITORY = "org.springframework.data.repository.Repository";
  /** 다른 서버를 부르는 클래스들. */
  private static final Set<String> REMOTE_CLASSES = Set.of("RestTemplate", "RestClient", "WebClient", "HttpClient", "OkHttpClient", "CloseableHttpClient", "TestRestTemplate");
  /** 다른 서버의 API 를 적은 인터페이스에 붙는 어노테이션. */
  private static final Set<String> REMOTE_ANNOTATIONS = Set.of("FeignClient", "HttpExchange");
  /** 파라미터에 이것만 있으면 화면이 보낸 값이다. 다른 어노테이션(@LoginUser 등)이 붙은 것은 서버가 채운 값이다. */
  private static final Set<String> FROM_SCREEN = Set.of("RequestBody", "ModelAttribute", "RequestPart", "RequestParam", "PathVariable", "Valid", "Validated", "NotNull", "Nullable", "Parameter", "ParameterObject", "SpringQueryMap");
  private static final Map<String, List<String>> DESCRIBED = Map.of(
      "Operation", List.of("summary", "description"), "ApiOperation", List.of("value", "notes"),
      "Schema", List.of("description", "title"), "ApiModel", List.of("description", "value"), "ApiModelProperty", List.of("value", "notes"),
      "Comment", List.of("value"));
  private static final Set<String> SCALARS = Set.of("Long", "Integer", "Boolean", "Void", "BigDecimal", "Short");
  /** 화면에 보일 값을 파라미터에 담는 형식: HttpServletResponse · Model · ModelMap · Map&lt;String, Object&gt;. */
  private static final Pattern OUTPUTS = Pattern.compile("Response$|^Model|^Map\\b");
  private static final String COLUMN = "Column";
  private static final String XML_COMMENT_END = "-->";
  private static final String XML_COMMENT = "<!--";

  private final Project project;
  private final CodeFlow.Run run;
  private final Map<String, Place> places = new LinkedHashMap<>();
  private final Map<String, Set<String>> labels = new LinkedHashMap<>();
  /** 컨트롤러가 받는 · 돌려주는 필드들. */
  private final Set<String> request = new HashSet<>();
  private final Set<String> response = new HashSet<>();
  private final Set<PsiMethod> walked = new HashSet<>();
  /** 컨트롤러가 돌려주는 것이 번호 · 건수뿐이거나 없다. 그러면 화면에 보일 필드가 없는 API 다. */
  private boolean returnsNoFields;
  private boolean cut;

  private FixTrace(Project project) {
    this.project = project;
    this.run = new CodeFlow.Run(project);
  }

  /** 컨트롤러 메서드에서 시작해 모은 것. */
  static Result of(Project project, PsiMethod controller) {
    FixTrace t = new FixTrace(project);
    for (PsiParameter p : controller.getParameterList().getParameters()) {
      if (fromScreen(p)) t.request.add(FixRank.key(p.getName()));
    }
    t.returnsNoFields = noFields(controller);
    t.method(controller, Kind.CONTROLLER, 0);
    if (t.readsOnly()) t.places.replaceAll((k, p) -> new Place(k, p.spot().on(switch (p.spot().side()) {
      case REQUEST -> Side.CONDITION;
      case BOTH -> p.spot().kind() == Kind.DTO ? Side.READ : Side.RESPONSE;
      default -> p.spot().side();
    }), p.nav()));
    return new Result(new ArrayList<>(t.places.values()), t.labels, t.cut);
  }

  /** Long · ApiResponse&lt;Long&gt; · ResponseEntity&lt;Void&gt; · void(응답에 직접 쓰거나 Model 에 담는 것은 아님)를 돌려주는가. */
  private static boolean noFields(PsiMethod controller) {
    PsiType type = controller.getReturnType();
    while (type instanceof PsiClassType t && t.getParameterCount() == 1) type = t.getParameters()[0];
    if (type instanceof PsiClassType t) return SCALARS.contains(String.valueOf(t.getClassName()));
    if (!(type instanceof PsiPrimitiveType)) return false;
    for (PsiParameter p : controller.getParameterList().getParameters()) if (OUTPUTS.matcher(p.getType().getPresentableText()).find()) return false;
    return true;
  }

  /** 조회만 하는 API 인가: 조회 쿼리가 있고, 바꾸는 쿼리 · 저장하는 리포지토리 메서드 · 다른 서버 호출이 없다. */
  private boolean readsOnly() {
    boolean reads = false;
    for (Place p : places.values()) {
      switch (p.spot().kind()) {
        case SELECT -> reads = true;
        case REPOSITORY -> {
          if (!FixRank.reads(p.spot().name())) return false;
          reads = true;
        }
        case INSERT, UPDATE, DELETE, REMOTE -> { return false; }
        default -> {}
      }
    }
    return reads;
  }

  private boolean room() {
    if (places.size() < MAX_PLACES) return true;
    cut = true;
    return false;
  }

  private void add(String key, FixSpot spot, Navigatable nav) {
    if (room()) places.putIfAbsent(key, new Place(key, spot, nav));
  }

  private static String key(PsiElement e) {
    return e.getContainingFile() == null || e.getContainingFile().getVirtualFile() == null ? "" + System.identityHashCode(e)
        : e.getContainingFile().getVirtualFile().getPath() + ":" + e.getTextOffset();
  }

  private static String name(PsiMethod m) {
    PsiClass c = m.getContainingClass();
    return (c == null || c.getName() == null ? "" : c.getName() + ".") + m.getName();
  }

  // ---------------------------------------------------------------- 메서드

  private void method(PsiMethod m, Kind kind, int depth) {
    if (!room() || !walked.add(m)) return;
    int at = places.size();
    add(key(m), new FixSpot(kind, name(m), about(m), Side.NONE, null, m.getText(), depth), run.nav(m));
    boolean added = places.size() > at;
    for (PsiParameter p : m.getParameterList().getParameters()) {
      dtos(p.getType(), depth > 0 || fromScreen(p) ? Side.REQUEST : Side.NONE, depth, new HashSet<>());
    }
    dtos(m.getReturnType(), Side.RESPONSE, depth, new HashSet<>());
    if (m.getBody() == null) return;
    // 컨트롤러가 주고받는 필드들이 다 모인 뒤에 견준다.
    Set<String> copied = FixRank.copied(m.getBody().getText());
    if (added && copied.size() >= MIN_COPIED) {
      Side side = related(Side.BOTH, copied);
      Place p = places.get(key(m));
      FixSpot s = p.spot();
      if (side != Side.NONE) {
        places.put(p.key(), new Place(p.key(), new FixSpot(s.kind(), s.name(), s.about(), side, FixRank.javaNames(m.getText()), s.source(), s.depth()), p.nav()));
      }
    }
    for (PsiElement e : PsiTreeUtil.findChildrenOfAnyType(m.getBody(), PsiMethodCallExpression.class, PsiMethodReferenceExpression.class)) {
      ProgressManager.checkCanceled();
      if (!room()) return;
      if (e instanceof PsiMethodCallExpression call) {
        statementByName(call, depth);
        called(m, call.resolveMethod(), CodeFlow.Run.classOf(call.getMethodExpression().getQualifierExpression()), call, depth);
      }
      else if (e instanceof PsiMethodReferenceExpression ref && ref.resolve() instanceof PsiMethod called) {
        called(m, called, CodeFlow.Run.classOf(ref.getQualifierExpression()), ref, depth);
      }
    }
  }

  private void called(PsiMethod from, @Nullable PsiMethod called, @Nullable PsiClass via, PsiElement at, int depth) {
    PsiClass owner = called == null ? null : called.getContainingClass();
    PsiClass on = via != null ? via : owner;
    if (on == null) return;
    if (remote(on) || owner != null && remote(owner)) {
      remoteCall(from, on, at, depth);
      return;
    }
    if (InheritanceUtil.isInheritor(on, REPOSITORY)) {
      repository(on, called, depth);
      return;
    }
    if (owner == null) return;
    if (LayerRules.any(LayerNav.annotationNames(owner), REMOTE_ANNOTATIONS)) {
      add(key(called), new FixSpot(Kind.REMOTE, name(called), about(called), Side.NONE, null, called.getText(), depth), run.nav(called));
      return;
    }
    PsiClass mapper = run.isMapper(on, called) ? on : run.isMapper(owner, called) ? owner : null;
    if (mapper != null) {
      mapper(mapper, called, depth);
      return;
    }
    PsiClass source = run.source(owner);
    if (!run.inProject(source)) return;
    PsiClass self = from.getContainingClass();
    if (self != null && run.source(called).getBody() != null && (owner == self || self.isInheritor(owner, true))) {
      method(run.source(called), Kind.METHOD, depth);
    }
    else if (LayerRules.isBean(owner.isInterface(), LayerNav.annotationNames(source))) {
      if (depth >= MAX_LEVELS) return;
      for (PsiMethod impl : run.implementations(called)) {
        PsiClass c = impl.getContainingClass();
        method(impl, c != null && LayerRules.any(LayerNav.annotationNames(c), LayerRules.SERVICE_ANNOTATIONS) ? Kind.SERVICE : Kind.METHOD, depth + 1);
      }
    }
  }

  private static boolean remote(PsiClass c) {
    for (PsiClass o = c; o != null; o = o.getContainingClass()) if (REMOTE_CLASSES.contains(String.valueOf(o.getName()))) return true;
    return false;
  }

  /** 다른 서버를 부르는 문장 하나. 이어 부른 것(webClient.get().uri(…).retrieve())은 한 곳이다. */
  private void remoteCall(PsiMethod from, PsiClass client, PsiElement at, int depth) {
    PsiElement statement = PsiTreeUtil.getParentOfType(at, PsiStatement.class);
    if (statement == null) statement = at;
    List<String> urls = new ArrayList<>();
    for (PsiLiteralExpression l : PsiTreeUtil.findChildrenOfType(statement, PsiLiteralExpression.class)) {
      if (l.getValue() instanceof String s && s.contains("/") && !s.contains(" ")) urls.add(s);
    }
    PsiClass top = client;
    while (top.getContainingClass() != null) top = top.getContainingClass();
    add(key(statement), new FixSpot(Kind.REMOTE, name(from) + " · " + top.getName(), String.join(", ", urls), Side.NONE, null, statement.getText(), depth), run.nav(statement));
  }

  // ---------------------------------------------------------------- 매퍼 · 쿼리 · 리포지토리

  private void mapper(PsiClass mapper, PsiMethod m, int depth) {
    add(key(m), new FixSpot(Kind.MAPPER, mapper.getName() + "." + m.getName(), about(m), Side.NONE, null, m.getText(), depth), run.nav(m));
    for (PsiParameter p : m.getParameterList().getParameters()) dtos(p.getType(), Side.REQUEST, depth, new HashSet<>());
    dtos(m.getReturnType(), Side.RESPONSE, depth, new HashSet<>());
    statements(MapperIndex.find(project, mapper.getQualifiedName()), m.getName(), depth);
  }

  /** sqlSession.selectList("OrderDAO.selectOrders", vo) 처럼 문장 이름을 문자열로 부르는 것. */
  private void statementByName(PsiMethodCallExpression call, int depth) {
    PsiExpression[] args = call.getArgumentList().getExpressions();
    if (args.length == 0) return;
    Object v = JavaPsiFacade.getInstance(project).getConstantEvaluationHelper().computeConstantExpression(args[0]);
    if (!(v instanceof String s) || !s.matches("[\\w$]+(?:\\.[\\w$]+)+")) return;
    int dot = s.lastIndexOf('.');
    statements(MapperIndex.find(project, s.substring(0, dot)), s.substring(dot + 1), depth);
  }

  private void statements(List<MapperIndex.Entry> entries, String id, int depth) {
    for (MapperIndex.Entry e : run.sourceFirst(entries)) {
      CodeFlow.Xml x = run.xml(e.file());
      if (x == null) continue;
      for (MapperDoc.Node st : x.doc().statements) {
        if (!id.equals(st.attr("id"))) continue;
        String text = CodeFlow.textOf(x.text(), CodeFlow.ranges(x.doc(), st));
        Kind kind = switch (st.name) {
          case "insert" -> Kind.INSERT;
          case "update" -> Kind.UPDATE;
          case "delete" -> Kind.DELETE;
          default -> Kind.SELECT;
        };
        Set<String> fields = kind == Kind.SELECT ? selected(x, st, text) : FixRank.keys(text);
        Side side = kind == Kind.DELETE ? Side.NONE : kind == Kind.SELECT ? Side.RESPONSE : Side.REQUEST;
        FixRank.sqlLabels(text).forEach((l, f) -> labels.computeIfAbsent(l, k -> new LinkedHashSet<>()).addAll(f));
        add(x.file().getPath() + ":" + st.start,
            new FixSpot(kind, x.file().getName() + " · " + id, commentBefore(x.text(), st.start), related(side, kind == Kind.SELECT ? fields : FixRank.binds(text)), fields, text, depth),
            new OpenFileDescriptor(project, x.file(), st.start));
        for (String type : new String[]{st.attr("parameterType"), st.attr("resultType")}) {
          PsiClass c = DtoFields.find(project, type, x.file());
          if (c != null) dto(c, type.equals(st.attr("parameterType")) ? Side.REQUEST : Side.RESPONSE, depth, new HashSet<>());
        }
      }
    }
  }

  /** SELECT 가 돌려주는 이름들: 칼럼 이름 · 별칭, resultMap 이면 그 property 도. 「*」 처럼 알 수 없으면 null. */
  private static @Nullable Set<String> selected(CodeFlow.Xml x, MapperDoc.Node st, String text) {
    List<String> columns = ResultColumns.of(FlowRules.withoutTags(text));
    if (columns == null || columns.isEmpty()) return null;
    Set<String> out = new LinkedHashSet<>();
    for (String c : columns) out.add(FixRank.key(c));
    String map = st.attr("resultMap");
    if (map == null) return out;
    MapperDoc.Node mapper = CodeFlow.Run.mapperNode(x.doc());
    if (mapper != null) {
      for (MapperDoc.Node n : mapper.children) {
        if ("resultMap".equals(n.name) && map.trim().equals(n.attr("id"))) properties(n, out);
      }
    }
    return out;
  }

  private static void properties(MapperDoc.Node n, Set<String> out) {
    if (n.attr("property") != null) out.add(FixRank.key(n.attr("property")));
    for (MapperDoc.Node k : n.children) if (k.name != null) properties(k, out);
  }

  private static String commentBefore(CharSequence text, int at) {
    String before = text.subSequence(0, at).toString().stripTrailing();
    if (!before.endsWith(XML_COMMENT_END)) return "";
    int open = before.lastIndexOf(XML_COMMENT);
    return open < 0 ? "" : FrontSpots.firstLine(before.substring(open + XML_COMMENT.length(), before.length() - XML_COMMENT_END.length()));
  }

  private void repository(PsiClass repository, @Nullable PsiMethod m, int depth) {
    if (!run.inProject(repository)) return;
    String name = repository.getName() + (m == null ? "" : "." + m.getName());
    PsiElement at = m != null && run.inProject(m) ? m : repository;
    add(key(at) + "#" + name, new FixSpot(Kind.REPOSITORY, name, at instanceof PsiMethod own ? about(own) : about(repository), Side.NONE, null, at.getText(), depth), run.nav(at));
    PsiClass base = JavaPsiFacade.getInstance(project).findClass(REPOSITORY, repository.getResolveScope());
    if (base == null || base.getTypeParameters().length == 0) return;
    PsiSubstitutor s = TypeConversionUtil.getSuperClassSubstitutor(base, repository, PsiSubstitutor.EMPTY);
    dtos(s.substitute(base.getTypeParameters()[0]), Side.BOTH, depth, new HashSet<>());
  }

  // ---------------------------------------------------------------- DTO

  private static boolean fromScreen(PsiParameter p) {
    List<String> names = LayerNav.annotationNames(p);
    return names.isEmpty() || LayerRules.any(names, FROM_SCREEN);
  }

  /** 형식 안의 프로젝트 클래스들(List&lt;OrderDto&gt; · ApiResponse&lt;OrderDto&gt; · OrderDto[] 의 OrderDto). */
  private void dtos(@Nullable PsiType type, Side side, int depth, Set<PsiClass> seen) {
    if (type instanceof PsiArrayType a) dtos(a.getComponentType(), side, depth, seen);
    if (type instanceof PsiWildcardType w) dtos(w.getBound(), side, depth, seen);
    if (!(type instanceof PsiClassType t)) return;
    PsiClass c = resolved(t);
    if (isDto(c)) dto(c, side, depth, seen);
    for (PsiType p : t.getParameters()) dtos(p, side, depth, seen);
  }

  private @Nullable PsiClass resolved(PsiClassType t) {
    PsiClass c = t.resolve();
    return c == null ? null : run.source(c);
  }

  private boolean isDto(@Nullable PsiClass c) {
    return c != null && !(c instanceof PsiTypeParameter) && run.inProject(c) && !c.isInterface() && !c.isEnum() && !c.isAnnotationType() && !DtoFields.isMap(c)
        && !LayerRules.isBean(false, LayerNav.annotationNames(c));
  }

  private void dto(PsiClass c, Side side, int depth, Set<PsiClass> seen) {
    if (!isDto(c)) return;
    // ApiResponse<T> 처럼 감싸기만 하는 클래스는 고칠 곳이 아니다.
    if (c.getTypeParameters().length > 0) return;
    Set<String> all = new LinkedHashSet<>();
    family(c, all, new HashSet<>(), 0);
    if (depth == 0 && side == Side.REQUEST) request.addAll(all);
    if (depth == 0 && side == Side.RESPONSE) response.addAll(all);
    for (PsiField f : c.getAllFields()) label(f);
    String key = key(c);
    Place before = places.get(key);
    Side now = related(side, all);
    if (before != null) {
      places.put(key, new Place(key, before.spot().on(before.spot().side().with(now)), before.nav()));
    }
    else {
      add(key, new FixSpot(Kind.DTO, String.valueOf(c.getName()), about(c), now, all, c.getText(), depth), run.nav(c));
    }
    // 안에 든 DTO(주문 → 주문 상품)는 따로 고칠 수 있게 적되, 바깥 DTO 에 있는 필드가 없다고 하지는 않는다.
    if (seen.size() < MAX_NESTED && seen.add(c)) {
      for (PsiField f : c.getAllFields()) {
        if (!f.hasModifierProperty("static")) dtos(f.getType(), Side.NONE, depth, seen);
      }
    }
  }

  /** c 와 그 안에 든 DTO 들의 필드 이름. */
  private void family(PsiClass c, Set<String> out, Set<PsiClass> seen, int level) {
    if (level > MAX_DTO_LEVELS || !seen.add(c)) return;
    for (String p : DtoFields.properties(c)) out.add(FixRank.key(p));
    for (PsiField f : c.getAllFields()) {
      if (f.hasModifierProperty("static")) continue;
      for (PsiClass k : inside(f.getType(), new ArrayList<>())) family(k, out, seen, level + 1);
      String column = attribute(f, COLUMN, "name");
      if (column != null) out.add(FixRank.key(column));
    }
  }

  private List<PsiClass> inside(PsiType type, List<PsiClass> out) {
    if (type instanceof PsiArrayType a) return inside(a.getComponentType(), out);
    if (type instanceof PsiClassType t) {
      PsiClass c = resolved(t);
      if (isDto(c)) out.add(c);
      for (PsiType p : t.getParameters()) inside(p, out);
    }
    return out;
  }

  /** 담는 필드를 소스로 알 수 없는 타입들. */
  private static final Set<String> OPEN = Set.of("Object", "JSONObject", "JSONArray", "JsonNode", "ObjectNode", "ModelAndView", "Model", "ServletRequest", "HttpServletRequest", "MultipartRequest", "MultipartHttpServletRequest", "WebRequest", "NativeWebRequest", "HttpServletResponse", "InputStream", "Reader", "OutputStream", "Writer", "MultiValueMap");

  /** 컨트롤러 메서드가 화면과 주고받는 모든 필드({@link FixRank#key} → JSON 의 이름, 적은 그대로의 이름 → 그 이름). Map 처럼 무엇이 드는지 모르는 것이 있으면 null. opened 는 페이지나 파일을 여는 주소여서, 화면이 보내는 것 가운데 아는 것만 본다. */
  static @Nullable Map<String, String> fields(Project project, PsiMethod controller, boolean opened) {
    FixTrace t = new FixTrace(project);
    Map<String, String> out = new LinkedHashMap<>();
    for (PsiParameter p : controller.getParameterList().getParameters()) {
      if (fromScreen(p)) put(out, p.getName());
      for (String a : NAMED) for (String attr : List.of("value", "name")) {
        String given = attribute(p, a, attr);
        if (given != null) put(out, given);
      }
      if ((t.text(p.getType(), !LayerNav.annotationNames(p).contains("RequestBody")) || !t.fields(p.getType(), out, new HashSet<>())) && !opened) return null;
    }
    if (opened) return out;
    PsiType type = controller.getReturnType();
    return type == null || t.text(type, false) || !t.fields(type, out, new HashSet<>()) ? null : out;
  }

  /** 글로 주고받는 본문인가: String · ResponseEntity&lt;String&gt; · Mono&lt;String&gt;. 그 JSON 에 무엇이 들었는지 알 수 없다. one 이면 String 그대로는 값 하나다. */
  private boolean text(PsiType type, boolean one) {
    if (type.equalsToText("java.lang.String")) return !one;
    if (!(type instanceof PsiClassType t) || t.getParameterCount() != 1) return false;
    PsiClass c = resolved(t);
    if (c == null || run.inProject(c) || InheritanceUtil.isInheritor(c, "java.lang.Iterable") || one && !String.valueOf(c.getName()).endsWith("Entity")) return false;
    return text(t.getParameters()[0], false);
  }

  /** 화면이 보내는 이름을 적는 어노테이션들. */
  private static final List<String> NAMED = List.of("RequestParam", "PathVariable", "RequestPart", "ModelAttribute");
  /** 값 하나이거나, 담은 것의 형식을 파라미터로 적는 라이브러리들. */
  private static final Pattern KNOWN = Pattern.compile("(?:java|javax|jakarta|org\\.springframework|reactor)\\.(?!.*\\.(?:Page|Slice|PagedModel|EntityModel|RepresentationModel|CollectionModel|ProblemDetail)$).*");

  private boolean fields(PsiType type, Map<String, String> out, Set<PsiClass> seen) {
    if (type instanceof PsiArrayType a) return fields(a.getComponentType(), out, seen);
    if (type instanceof PsiWildcardType w) return w.getBound() != null && fields(w.getBound(), out, seen);
    if (!(type instanceof PsiClassType t)) return true;
    PsiClass c = resolved(t);
    if (c == null || c.getName() == null || OPEN.contains(c.getName()) || DtoFields.isMap(c)) return false;
    for (PsiType p : t.getParameters()) if (!fields(p, out, seen)) return false;
    if (c instanceof PsiTypeParameter) return false;
    PsiTypeParameter[] own = c.getTypeParameters();
    if (own.length != t.getParameters().length) return false;
    if (c.isEnum()) return true;
    if (!run.inProject(c)) return c.getQualifiedName() != null && KNOWN.matcher(c.getQualifiedName()).matches();
    if (!seen.add(c)) return true;
    // 상위 클래스를 찾지 못했거나 JSON 의 이름을 다른 규칙으로 바꾸는 DTO 는 필드를 다 알 수 없다.
    if (c.isInterface() || !whole(c)) return false;
    PsiSubstitutor with = PsiSubstitutor.EMPTY;
    for (int k = 0; k < own.length; k++) with = with.put(own[k], t.getParameters()[k]);
    for (String n : DtoFields.properties(c)) put(out, n);
    for (PsiMethod m : c.getAllMethods()) if (!named(m, out)) return false;
    for (PsiRecordComponent r : c.getRecordComponents()) if (!named(r, out)) return false;
    for (PsiField f : c.getAllFields()) {
      if (f.hasModifierProperty("static")) continue;
      if (!named(f, out)) return false;
      // ApiResult<T> 의 T data, 상속해서 받은 것도 실제 형식으로 본다.
      PsiType of = f.getContainingClass() == null ? f.getType() : TypeConversionUtil.getSuperClassSubstitutor(f.getContainingClass(), c, with).substitute(f.getType());
      if (of == null || !fields(of, out, seen)) return false;
    }
    return true;
  }

  /** 이름의 모양까지 견주게, 적은 그대로도 넣는다. 여러 DTO 가 같은 필드를 다르게 적어도 다 남는다. */
  private static void put(Map<String, String> out, String name) {
    out.put(FixRank.key(name), name);
    out.put(name, name);
  }

  /** JSON 의 이름을 적는 어노테이션과 그 속성들. */
  private static final Map<String, List<String>> JSON_NAMES = Map.of("JsonProperty", List.of("value"), "JsonGetter", List.of("value"), "JsonSetter", List.of("value"), "JsonAlias", List.of("value"), "SerializedName", List.of("value", "alternate"), "JSONField", List.of("name", "alternateNames"));
  /** 다른 객체의 필드를 펼치거나, 이름을 규칙으로 바꾸거나, 아무 이름이나 받는 어노테이션. */
  private static final Set<String> JSON_OPEN = Set.of("JsonUnwrapped", "JsonAnyGetter", "JsonAnySetter", "JsonNaming");

  /** 필드 · 게터 · 세터의 어노테이션에 적은 JSON 이름을 넣는다. 무엇이 드는지 알 수 없으면 false. */
  private static boolean named(PsiModifierListOwner f, Map<String, String> out) {
    for (PsiAnnotation a : f.getAnnotations()) {
      PsiJavaCodeReferenceElement ref = a.getNameReferenceElement();
      String name = ref == null ? null : ref.getReferenceName();
      if (name == null) continue;
      if (JSON_OPEN.contains(name)) return false;
      for (String attr : JSON_NAMES.getOrDefault(name, List.of())) {
        PsiAnnotationMemberValue v = a.findDeclaredAttributeValue(attr);
        if (v == null) continue;
        for (PsiAnnotationMemberValue one : v instanceof PsiArrayInitializerMemberValue all ? all.getInitializers() : new PsiAnnotationMemberValue[]{v}) {
          String json = text(one);
          if (json == null) return false;
          if (!json.isEmpty()) put(out, json);
        }
      }
    }
    return true;
  }

  /** 상위 클래스를 모두 찾았고 JSON 의 이름을 규칙으로 바꾸지 않는가. */
  private static boolean whole(PsiClass dto) {
    Set<PsiClass> seen = new HashSet<>();
    for (PsiClass c = dto; c != null && seen.add(c); c = c.getSuperClass()) {
      for (PsiClassType t : c.getExtendsListTypes()) if (t.resolve() == null) return false;
      for (PsiAnnotation a : c.getAnnotations()) {
        PsiJavaCodeReferenceElement ref = a.getNameReferenceElement();
        if (ref != null && ref.getReferenceName() != null && JSON_OPEN.contains(ref.getReferenceName())) return false;
      }
    }
    return true;
  }

  /** 컨트롤러가 주고받는 값과 상관없는 필드들이면 견주지 않는다. */
  private Side related(Side side, @Nullable Set<String> fields) {
    if (fields == null || side == Side.NONE) return side;
    boolean in = side != Side.RESPONSE && FixRank.related(fields, request);
    boolean out = side != Side.REQUEST && !returnsNoFields && FixRank.related(fields, response);
    return in && out ? Side.BOTH : in ? Side.REQUEST : out ? Side.RESPONSE : Side.NONE;
  }

  // ---------------------------------------------------------------- 설명

  private void label(PsiField f) {
    if (f.hasModifierProperty("static")) return;
    String about = about(f);
    if (!about.isEmpty()) FixRank.put(labels, about, f.getName());
  }

  /** Swagger 설명, 없으면 문서 주석 첫 줄, 필드면 옆 · 위의 한 줄 주석. 없으면 빈 글. */
  private static String about(PsiMember e) {
    for (PsiAnnotation a : e.getAnnotations()) {
      PsiJavaCodeReferenceElement ref = a.getNameReferenceElement();
      String name = ref == null ? null : ref.getReferenceName();
      if (name == null || !DESCRIBED.containsKey(name)) continue;
      for (String attr : DESCRIBED.get(name)) {
        String s = text(a.findDeclaredAttributeValue(attr));
        if (s != null && !s.isBlank()) return FrontSpots.firstLine(s);
      }
    }
    PsiDocComment doc = e instanceof PsiJavaDocumentedElement d ? d.getDocComment() : null;
    if (doc != null) {
      StringBuilder b = new StringBuilder();
      for (PsiElement el : doc.getDescriptionElements()) b.append(el.getText());
      String s = FrontSpots.firstLine(b.toString());
      if (!s.isEmpty()) return s;
    }
    return e instanceof PsiField ? beside(e) : "";
  }

  /** private String email; // 이메일 · 위 줄의 // 이메일. */
  private static String beside(PsiElement field) {
    for (PsiElement k = field.getLastChild(); k != null; k = k.getPrevSibling()) {
      if (k instanceof PsiComment c && !(c instanceof PsiDocComment)) return FrontSpots.firstLine(c.getText().replace("*/", ""));
      if (!(k instanceof PsiWhiteSpace)) break;
    }
    PsiElement next = field.getNextSibling();
    if (next instanceof PsiWhiteSpace && next.getText().indexOf('\n') < 0) next = next.getNextSibling();
    if (next instanceof PsiComment c && !(c instanceof PsiDocComment)) return FrontSpots.firstLine(c.getText().replace("*/", ""));
    PsiElement first = field.getFirstChild();
    return first instanceof PsiComment c && !(c instanceof PsiDocComment) ? FrontSpots.firstLine(c.getText().replace("*/", "")) : "";
  }

  private static @Nullable String attribute(PsiModifierListOwner f, String annotation, String attr) {
    for (PsiAnnotation a : f.getAnnotations()) {
      PsiJavaCodeReferenceElement ref = a.getNameReferenceElement();
      if (ref != null && annotation.equals(ref.getReferenceName())) return text(a.findDeclaredAttributeValue(attr));
    }
    return null;
  }

  private static @Nullable String text(@Nullable PsiAnnotationMemberValue v) {
    if (v == null) return null;
    Object c = JavaPsiFacade.getInstance(v.getProject()).getConstantEvaluationHelper().computeConstantExpression(v);
    return c instanceof String s ? s : null;
  }
}
