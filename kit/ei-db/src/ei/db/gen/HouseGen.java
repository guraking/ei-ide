package ei.db.gen;

import ei.db.Meta;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * 당사 방식의 기능 한 벌: 컨트롤러 · 화면 모델 · 저장 요청 · 조회 서비스 · 트랜잭션 서비스 · 저장 인자 · 엔티티 · 검색 조건 · 매퍼 · 매퍼 XML.
 * 화면과 떨어진 순수 논리라 자체 점검에서 바로 부른다.
 * 공통 클래스의 패키지는 당사 기본 패키지(base)와 앱 이름(app)으로 만든다. base 의 끝 마디가 공통 클래스 이름의 머리(Plm…),
 * app 이 앱 클래스 이름의 머리(Abc…)와 REST 상수(REST_ABC)다.
 * 목록은 서버 페이징(건수 쿼리 + 목록 쿼리가 본문 조각 하나를 같이 쓴다), 등록 · 수정은 저장 메서드 하나에서 가르고, 삭제는 PUT 이다.
 * PK 가 문자 칼럼 하나면 키가 없을 때 새 키(IdGenUtil)로 등록한다. 그 밖의 PK(여러 칼럼 · 숫자)는 키를 화면이 넣고,
 * 같은 키의 행이 없으면 등록 · 있으면 수정한다. 상세 · 수정 · 삭제 주소에는 키를 칼럼 차례로 넣는다(/{키1}/{키2}).
 */
public final class HouseGen {

  public enum Out { CONTROLLER, VIEW_MODEL, SAVE_REQUEST, SERVICE, TRX_SERVICE, SAVE_ARGS, ENTITY, CRITERIA, MAPPER, XML }

  /**
   * base 는 당사 기본 패키지, app 은 앱 이름(소문자), pkg 는 이 기능의 모듈 패키지, name 은 클래스 이름 머리(Pascal),
   * url 은 REST 상수 뒤에 붙는 주소(「/」 로 시작, 「/」 로 끝나지 않음), menu 는 API 설명 앞에 붙는 메뉴 경로(비어도 된다),
   * searchColumns 는 목록 검색에 쓸 DB 칼럼 이름.
   */
  public record Spec(String table, List<Meta.Column> cols, String base, String app, String pkg, String name,
                     String url, String menu, Set<String> searchColumns) {}

  private static final String TABLE_PREFIX = "TB_";
  private static final String IND = "    ";
  private static final String IND2 = IND + IND;
  private static final String IND3 = IND2 + IND;
  private static final String T1 = "\t";
  private static final String T2 = "\t\t";
  private static final String T3 = "\t\t\t";
  private static final String RANGE_FROM = "From";
  private static final String RANGE_TO = "To";
  private static final String ROW_ALIAS = "T";
  private static final String NOW_UTC = "(CURRENT_TIMESTAMP AT TIME ZONE 'UTC')";
  private static final String NOT_FOUND = "데이터를 찾을 수 없습니다.";
  private static final String PARAM = "@Param";
  private static final String PATH_VARIABLE = "@PathVariable";
  /**
   * 등록 · 수정 칼럼: 표에 있는 칼럼 이름으로 알아본다(대소문자 무시). 첫 이름은 앱 공통 저장 인자 · 화면 모델이 이미 가진 칼럼이라
   * 화면 모델 · 저장 인자 · 저장 요청에 따로 두지 않고 부모의 setter 로 넣는다. 그 밖의 이름은 저장 인자 · 화면 모델에 필드로 두고 저장 때 직접 넣는다.
   * 등록자 · 수정자는 로그인 사용자, 등록 · 수정 시각은 UTC 현재 시각이다. 저장 요청(화면 입력)에는 넣지 않고, 수정 때 등록자 · 등록 시각은 바꾸지 않는다.
   */
  enum Audit {
    CREATE_USER("setCreateUserId", "CREATE_USER_ID", "SYS_FRST_REG_USERID"),
    CREATE_TIME(null, "CREATE_DATE", "SYS_FRST_REG_TS"),
    UPDATE_USER("setUpdateUserId", "UPDATE_USER_ID", "SYS_LAST_CHG_USERID"),
    UPDATE_TIME(null, "UPDATE_DATE", "SYS_LAST_CHG_TS");

    /** 부모 클래스의 setter(사용자 칼럼만). */
    final String inheritedSetter;
    final List<String> names;

    Audit(String inheritedSetter, String... names) {
      this.inheritedSetter = inheritedSetter;
      this.names = List.of(names);
    }

    static Audit of(Meta.Column c) {
      for (Audit a : values()) {
        for (String n : a.names) if (c.name().equalsIgnoreCase(n)) return a;
      }
      return null;
    }
  }
  /** 회사 코드의 숫자 칼럼: 한 자리는 0/1 여부(Boolean), 아홉 자리까지는 Integer, 그보다 길면 Long. */
  private static final int FLAG_DIGITS = 1;
  private static final int INT_DIGITS = 9;
  private static final String INSTANT = "Instant";

  private static final String J_SERIAL = "java.io.Serial";
  private static final String J_DECIMAL = "java.math.BigDecimal";
  private static final String J_INSTANT = "java.time.Instant";
  private static final String J_ARRAY_LIST = "java.util.ArrayList";
  private static final String J_LIST = "java.util.List";
  private static final String S_PAGE = "org.springframework.data.domain.Page";
  private static final String S_PAGE_IMPL = "org.springframework.data.domain.PageImpl";
  private static final String S_PAGEABLE = "org.springframework.data.domain.Pageable";
  private static final String S_SERVICE = "org.springframework.stereotype.Service";
  private static final String S_TRANSACTIONAL = "org.springframework.transaction.annotation.Transactional";
  private static final String S_STRING_UTILS = "org.springframework.util.StringUtils";
  private static final String S_VALIDATED = "org.springframework.validation.annotation.Validated";
  private static final String S_WEB = "org.springframework.web.bind.annotation.";
  private static final String M_MAPPER = "org.apache.ibatis.annotations.Mapper";
  private static final String M_PARAM = "org.apache.ibatis.annotations.Param";
  private static final String OPERATION = "io.swagger.v3.oas.annotations.Operation";
  private static final String L_GETTER = "lombok.Getter";
  private static final String L_SETTER = "lombok.Setter";
  private static final String L_REQUIRED_ARGS = "lombok.RequiredArgsConstructor";
  private static final String L_SLF4J = "lombok.extern.slf4j.Slf4j";

  private final Spec s;
  private final String brand;
  private final String appClass;
  private final String alias;
  /** 칼럼 이름 → 필드 이름. */
  private final Map<String, String> fields;
  /** PK 칼럼들(표 칼럼 차례). */
  private final List<Meta.Column> keys = new ArrayList<>();
  /** PK 가 문자 칼럼 하나라 등록 때 새 키를 만든다. */
  private final boolean newKey;

  public HouseGen(Spec s) {
    this.s = s;
    this.brand = Names.pascal(Names.simple(s.base()));
    this.appClass = Names.pascal(s.app());
    this.alias = Names.alias(s.table());
    List<String> names = new ArrayList<>();
    for (Meta.Column c : s.cols()) names.add(c.name());
    this.fields = Names.uniqueCamel(names);
    for (Meta.Column c : s.cols()) if (c.pk()) keys.add(c);
    this.newKey = singleStringPk(s.cols()) != null;
  }

  /** PK 가 문자 칼럼 하나면 그 칼럼, 아니면 null. */
  static Meta.Column singleStringPk(List<Meta.Column> cols) {
    Meta.Column found = null;
    for (Meta.Column c : cols) {
      if (!c.pk()) continue;
      if (found != null) return null;
      found = c;
    }
    return found != null && TypeMap.STRING.equals(TypeMap.javaType(found.type(), false)) ? found : null;
  }

  /** PK 가 있고 수정할 칼럼이 하나라도 있는 표만 만들 수 있다(없으면 UPDATE 의 SET 이 빈다). */
  public boolean canMake() {
    if (keys.isEmpty()) return false;
    for (Meta.Column c : s.cols()) if (updatable(c)) return true;
    return false;
  }

  /** TB_ABC_ORDER_ITEM → ORDER_ITEM(앞의 TB_ 와 앱 이름을 뗀다). */
  public static String coreName(String table, String app) {
    String t = table.toUpperCase(Locale.ROOT);
    if (t.startsWith(TABLE_PREFIX)) t = t.substring(TABLE_PREFIX.length());
    String appHead = app.toUpperCase(Locale.ROOT) + "_";
    if (t.startsWith(appHead)) t = t.substring(appHead.length());
    return t.isEmpty() ? table : t;
  }

  /** ORDER_ITEM → /order-item. */
  public static String defaultUrl(String table) {
    return FeatureGen.defaultBaseUrl(table);
  }

  // ---- 이름 ----

  /** 출력의 FQN. XML 은 매퍼 인터페이스와 같은 이름(파일 이름에 쓴다). */
  public String type(Out o) {
    String n = s.name();
    return switch (o) {
      case CONTROLLER -> s.pkg() + ".rest.ui." + n + "Controller";
      case VIEW_MODEL -> s.pkg() + ".rest.ui.model." + n + "ViewModel";
      case SAVE_REQUEST -> s.pkg() + ".rest.ui.model." + n + "SaveRequest";
      case SERVICE -> s.pkg() + ".app." + n + "Service";
      case TRX_SERVICE -> s.pkg() + ".app." + n + "TrxService";
      case SAVE_ARGS -> s.pkg() + ".app.model." + n + "SaveArgs";
      case ENTITY -> s.pkg() + ".entity." + n + "Entity";
      case CRITERIA -> s.pkg() + ".entity." + n + "SearchCriteria";
      case MAPPER, XML -> s.pkg() + ".mapper." + n + "Mapper";
    };
  }

  private String simple(Out o) {
    return Names.simple(type(o));
  }

  private String var(Out o) {
    return Names.lowerFirst(simple(o));
  }

  private String core(String rest) {
    return s.base() + ".core." + rest;
  }

  private String cmm(String rest) {
    return s.base() + ".cmm." + rest;
  }

  private String appPkg(String rest) {
    return s.base() + "." + s.app() + "." + rest;
  }

  private String uiResponse() { return core("rest.ui." + brand + "UIResponse"); }
  private String uiRequest() { return core("rest.ui." + brand + "UIRequest"); }
  private String idOnly() { return core("rest.IdOnlyResponse"); }
  private String okResponse() { return core("rest.OkResponse"); }
  private String copier() { return core("util.PlmObjectCopier"); }
  private String baseEntity() { return core("entity." + brand + "Entity"); }
  private String findCriteria() { return core("entity." + brand + "FindCriteria"); }
  private String exception() { return cmm("exception.entity." + brand + "Exception"); }
  private String authUtils() { return cmm("util." + brand + "AuthUtils"); }
  private String idGen() { return cmm("util.IdGenUtil"); }
  private String baseController() { return appPkg("cmm.rest.ui." + appClass + "BaseController"); }
  private String warning() { return appPkg("cmm.exception." + appClass + "WarningException"); }
  private String viewModelBase() { return appPkg("core.app.model." + appClass + "ViewModel"); }
  private String argsBase() { return appPkg("core.app.model." + appClass + "ServiceArgs"); }
  private String constants() { return appPkg("core.consts." + brand + appClass + "Constants"); }

  private String restConstant() {
    return Names.simple(constants()) + ".REST_" + s.app().toUpperCase(Locale.ROOT);
  }

  // ---- 칼럼 ----

  private String field(Meta.Column c) {
    return fields.get(c.name());
  }

  /** /{a}/{b} */
  private String keyPath() {
    StringBuilder b = new StringBuilder();
    for (Meta.Column c : keys) b.append("/{").append(field(c)).append('}');
    return b.toString();
  }

  /** 키 인자 선언. annotation 이 있으면 각 인자 앞에 붙인다(@PathVariable, @Param). */
  private String keyParams(String annotation) {
    StringBuilder b = new StringBuilder();
    for (Meta.Column c : keys) {
      if (b.length() > 0) b.append(", ");
      if (annotation.equals(PARAM)) b.append("@Param(\"").append(field(c)).append("\") ");
      else if (!annotation.isEmpty()) b.append(annotation).append(' ');
      b.append(javaType(c)).append(' ').append(field(c));
    }
    return b.toString();
  }

  /** 키 인자 넘기기: a, b */
  private String keyArgs() {
    StringBuilder b = new StringBuilder();
    for (Meta.Column c : keys) {
      if (b.length() > 0) b.append(", ");
      b.append(field(c));
    }
    return b.toString();
  }

  /** args.getA(), args.getB() */
  private String keyGetters(String target) {
    StringBuilder b = new StringBuilder();
    for (Meta.Column c : keys) {
      if (b.length() > 0) b.append(", ");
      b.append(target).append(".get").append(Names.upperFirst(field(c))).append("()");
    }
    return b.toString();
  }

  private void keyImports(Set<String> imp) {
    typeImports(imp, keys);
  }

  /** 부모 클래스가 가진 등록 · 수정 칼럼(앱 공통 이름). */
  private static boolean inherited(Meta.Column c) {
    Audit a = Audit.of(c);
    return a != null && c.name().equalsIgnoreCase(a.names.get(0));
  }

  /** 이 역할의 표 칼럼(없으면 null). */
  private Meta.Column auditColumn(Audit role) {
    for (Meta.Column c : s.cols()) if (Audit.of(c) == role) return c;
    return null;
  }

  /** 로그인 사용자를 넣는 setter: 앱 공통 이름이거나 표에 칼럼이 없으면 부모의 setter, 다른 이름이면 그 칼럼의 setter. */
  private String userSetter(Audit role) {
    Meta.Column c = auditColumn(role);
    return c == null || inherited(c) ? role.inheritedSetter : "set" + Names.upperFirst(field(c));
  }

  private static boolean named(Meta.Column c, String name) {
    return c.name().equalsIgnoreCase(name);
  }

  /** 회사 코드의 자바 형식: 날짜는 Instant, 숫자는 자리수로 Boolean · Integer · Long, 소수는 BigDecimal. */
  static String javaType(Meta.Column c) {
    if (MapperGen.isDate(c.type())) return INSTANT;
    String t = TypeMap.forColumn(c.type(), c.size(), c.scale());
    if (!TypeMap.LONG.equals(t) || c.size() <= 0) return t;
    if (c.size() == FLAG_DIGITS) return TypeMap.BOOLEAN;
    return c.size() <= INT_DIGITS ? TypeMap.INTEGER : TypeMap.LONG;
  }

  private static String importOf(String javaType) {
    return switch (javaType) {
      case INSTANT -> J_INSTANT;
      case TypeMap.DECIMAL -> J_DECIMAL;
      default -> TypeMap.IMPORTS.get(javaType);
    };
  }

  /** 화면 모델 · 저장 인자의 칼럼: 앱 공통 이름의 등록 · 수정 칼럼은 부모 클래스가 가진다. */
  private List<Meta.Column> ownCols() {
    List<Meta.Column> out = new ArrayList<>();
    for (Meta.Column c : s.cols()) if (!inherited(c)) out.add(c);
    return out;
  }

  /** 저장 요청(화면 입력)의 칼럼: 등록 · 수정 칼럼은 서버가 넣는다. */
  private List<Meta.Column> inputCols() {
    List<Meta.Column> out = new ArrayList<>();
    for (Meta.Column c : s.cols()) if (Audit.of(c) == null) out.add(c);
    return out;
  }

  private List<Meta.Column> searchCols() {
    List<Meta.Column> out = new ArrayList<>();
    for (Meta.Column c : s.cols()) if (s.searchColumns().contains(c.name())) out.add(c);
    return out;
  }

  private boolean has(String column) {
    for (Meta.Column c : s.cols()) if (named(c, column)) return true;
    return false;
  }

  private String label(Meta.Column c) {
    String comment = c.comment() == null ? "" : c.comment().strip();
    return comment.isEmpty() ? c.name() : comment;
  }

  private String summary(String action) {
    String menu = s.menu() == null ? "" : s.menu().strip();
    return javaString(menu.isEmpty() ? action : menu + " > " + action);
  }

  private static String javaString(String v) {
    return v.replace("\\", "\\\\").replace("\"", "\\\"");
  }

  /** 클래스마다 다른 값이 되도록 FQN 으로 정한다. */
  private static String serial(String fqn) {
    return Long.toString((long) fqn.hashCode() * 31L + fqn.length()) + "L";
  }

  // ---- 파일 ----

  public String file(Out o) {
    return switch (o) {
      case CONTROLLER -> controller();
      case VIEW_MODEL -> viewModel();
      case SAVE_REQUEST -> saveRequest();
      case SERVICE -> service();
      case TRX_SERVICE -> trxService();
      case SAVE_ARGS -> saveArgs();
      case ENTITY -> entity();
      case CRITERIA -> criteria();
      case MAPPER -> mapper();
      case XML -> xml();
    };
  }

  /** import 를 java · org · 당사 · 그 밖 · lombok 묶음으로 나눠 쓴다. 같은 패키지 형식은 뺀다. */
  private String header(Out o, Set<String> imports) {
    String pkg = Names.packageOf(type(o));
    List<List<String>> groups = List.of(new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
    for (String imp : new TreeSet<>(imports)) {
      if (imp == null || Names.packageOf(imp).equals(pkg)) continue;
      int g = imp.startsWith("java.") ? 0 : imp.startsWith("org.") ? 1 : imp.startsWith(s.base() + ".") ? 2 : imp.startsWith("lombok.") ? 4 : 3;
      groups.get(g).add(imp);
    }
    StringBuilder b = new StringBuilder("package ").append(pkg).append(";\n");
    for (List<String> g : groups) {
      if (g.isEmpty()) continue;
      b.append('\n');
      for (String imp : g) b.append("import ").append(imp).append(";\n");
    }
    return b.append('\n').toString();
  }

  private String controller() {
    Set<String> imp = new TreeSet<>(List.of(uiResponse(), okResponse(), baseController(), constants(),
        type(Out.SERVICE), type(Out.TRX_SERVICE), type(Out.VIEW_MODEL), type(Out.SAVE_REQUEST), type(Out.SAVE_ARGS),
        type(Out.ENTITY), type(Out.CRITERIA), S_PAGE, S_PAGEABLE, OPERATION, L_REQUIRED_ARGS, L_SLF4J,
        S_WEB + "GetMapping", S_WEB + "PathVariable", S_WEB + "PostMapping", S_WEB + "PutMapping",
        S_WEB + "RequestBody", S_WEB + "RequestMapping", S_WEB + "RestController"));
    if (newKey) imp.add(idOnly());
    keyImports(imp);
    String svc = var(Out.SERVICE);
    String trx = var(Out.TRX_SERVICE);
    String vm = simple(Out.VIEW_MODEL);
    String entity = simple(Out.ENTITY);
    String req = simple(Out.SAVE_REQUEST);
    String args = simple(Out.SAVE_ARGS);
    String n = s.name();
    String toArgs = "request.to" + args + "()";
    String saved = newKey ? "IdOnlyResponse" : Names.simple(okResponse());
    StringBuilder b = new StringBuilder(header(Out.CONTROLLER, imp));
    b.append("@Slf4j\n@RestController\n@RequiredArgsConstructor\n");
    b.append("@RequestMapping(").append(restConstant()).append(" + \"").append(javaString(s.url())).append("\")\n");
    b.append("public class ").append(simple(Out.CONTROLLER)).append(" extends ").append(Names.simple(baseController())).append(" {\n\n");
    b.append(IND).append("private final ").append(simple(Out.SERVICE)).append(' ').append(svc).append(";\n\n");
    b.append(IND).append("private final ").append(simple(Out.TRX_SERVICE)).append(' ').append(trx).append(";\n\n");

    b.append(IND).append("@PostMapping(\"/search\")\n");
    b.append(IND).append("@Operation(summary = \"").append(summary("목록 조회")).append("\")\n");
    b.append(IND).append("public ").append(Names.simple(uiResponse())).append("<Page<").append(vm).append(">> get").append(n)
     .append("List(@RequestBody ").append(simple(Out.CRITERIA)).append(" criteria, Pageable pageable) {\n");
    b.append(IND2).append("criteria.setPageable(pageable);\n");
    b.append(IND2).append("Page<").append(entity).append("> page = ").append(svc).append(".get").append(n).append("List(criteria);\n");
    b.append(IND2).append("return ").append(Names.simple(uiResponse())).append(".of(").append(vm).append(".fromPageList(page));\n");
    b.append(IND).append("}\n\n");

    b.append(IND).append("@GetMapping(\"").append(keyPath()).append("\")\n");
    b.append(IND).append("@Operation(summary = \"").append(summary("상세 조회")).append("\")\n");
    b.append(IND).append("public ").append(Names.simple(uiResponse())).append('<').append(vm).append("> get").append(n)
     .append('(').append(keyParams(PATH_VARIABLE)).append(") {\n");
    b.append(IND2).append(entity).append(" entity = ").append(svc).append(".get").append(n).append('(').append(keyArgs()).append(");\n");
    b.append(IND2).append("return ").append(Names.simple(uiResponse())).append(".of(").append(vm).append(".from(entity));\n");
    b.append(IND).append("}\n\n");

    // 새 키를 만드는 표는 본문에 키가 와도 새 키로 등록한다. 그 밖의 표는 본문의 키로 등록한다
    b.append(IND).append("@PostMapping\n");
    b.append(IND).append("@Operation(summary = \"").append(summary("등록")).append("\")\n");
    b.append(IND).append("public ").append(saved).append(" create").append(n).append("(@RequestBody ").append(req).append(" request) {\n");
    b.append(IND2).append(args).append(" args = ").append(toArgs).append(";\n");
    if (newKey) {
      b.append(IND2).append("args.set").append(Names.upperFirst(field(keys.get(0)))).append("(null);\n");
      b.append(IND2).append("return IdOnlyResponse.of(").append(trx).append(".save").append(n).append("(args));\n");
    } else {
      b.append(IND2).append(trx).append(".save").append(n).append("(args);\n");
      b.append(IND2).append("return new ").append(saved).append("();\n");
    }
    b.append(IND).append("}\n\n");

    b.append(IND).append("@PutMapping(\"").append(keyPath()).append("\")\n");
    b.append(IND).append("@Operation(summary = \"").append(summary("수정")).append("\")\n");
    b.append(IND).append("public ").append(saved).append(" update").append(n).append('(').append(keyParams(PATH_VARIABLE))
     .append(", @RequestBody ").append(req).append(" request) {\n");
    b.append(IND2).append(args).append(" args = ").append(toArgs).append(";\n");
    for (Meta.Column c : keys) b.append(IND2).append("args.set").append(Names.upperFirst(field(c))).append('(').append(field(c)).append(");\n");
    if (newKey) {
      b.append(IND2).append("return IdOnlyResponse.of(").append(trx).append(".save").append(n).append("(args));\n");
    } else {
      b.append(IND2).append(trx).append(".save").append(n).append("(args);\n");
      b.append(IND2).append("return new ").append(saved).append("();\n");
    }
    b.append(IND).append("}\n\n");

    b.append(IND).append("@PutMapping(\"").append(keyPath()).append("/delete\")\n");
    b.append(IND).append("@Operation(summary = \"").append(summary("삭제")).append("\")\n");
    b.append(IND).append("public OkResponse delete").append(n).append('(').append(keyParams(PATH_VARIABLE)).append(") {\n");
    b.append(IND2).append(trx).append(".delete").append(n).append('(').append(keyArgs()).append(");\n");
    b.append(IND2).append("return new OkResponse();\n");
    b.append(IND).append("}\n\n");
    return b.append("}\n").toString();
  }

  /** 칼럼 필드 줄. 칼럼 설명이 있으면 문서 주석으로 단다. */
  private void fieldLines(StringBuilder b, List<Meta.Column> cols) {
    for (Meta.Column c : cols) {
      String comment = c.comment() == null ? "" : c.comment().strip();
      if (!comment.isEmpty()) b.append(IND).append("/** ").append(comment.replace("*/", "* /")).append(" */\n");
      b.append(IND).append("private ").append(javaType(c)).append(' ').append(field(c)).append(";\n");
    }
  }

  private void typeImports(Set<String> imp, List<Meta.Column> cols) {
    for (Meta.Column c : cols) {
      String i = importOf(javaType(c));
      if (i != null) imp.add(i);
    }
  }

  private void classHead(StringBuilder b, Out o, String parent) {
    b.append("@Getter\n@Setter\n");
    b.append("public class ").append(simple(o)).append(" extends ").append(Names.simple(parent)).append(" {\n\n");
    b.append(IND).append("@Serial private static final long serialVersionUID = ").append(serial(type(o))).append(";\n\n");
  }

  private String viewModel() {
    List<Meta.Column> cols = ownCols();
    Set<String> imp = new TreeSet<>(List.of(J_SERIAL, J_ARRAY_LIST, J_LIST, S_PAGE, S_PAGE_IMPL, copier(), viewModelBase(),
        type(Out.ENTITY), L_GETTER, L_SETTER));
    typeImports(imp, cols);
    String vm = simple(Out.VIEW_MODEL);
    String entity = simple(Out.ENTITY);
    StringBuilder b = new StringBuilder(header(Out.VIEW_MODEL, imp));
    classHead(b, Out.VIEW_MODEL, viewModelBase());
    fieldLines(b, cols);
    b.append('\n');
    b.append(IND).append("public static ").append(vm).append(" from(").append(entity).append(" entity) {\n");
    b.append(IND2).append("if (entity == null) {\n").append(IND3).append("return null;\n").append(IND2).append("}\n");
    b.append(IND2).append(vm).append(" view = new ").append(vm).append("();\n");
    b.append(IND2).append("PlmObjectCopier.copy(entity, view);\n");
    b.append(IND2).append("return view;\n");
    b.append(IND).append("}\n\n");
    b.append(IND).append("public static Page<").append(vm).append("> fromPageList(Page<").append(entity).append("> page) {\n");
    b.append(IND2).append("List<").append(vm).append("> list = new ArrayList<>();\n");
    b.append(IND2).append("for (").append(entity).append(" entity : page.getContent()) {\n");
    b.append(IND3).append("list.add(from(entity));\n");
    b.append(IND2).append("}\n");
    b.append(IND2).append("return new PageImpl<>(list, page.getPageable(), page.getTotalElements());\n");
    b.append(IND).append("}\n\n");
    return b.append("}\n").toString();
  }

  private String saveRequest() {
    List<Meta.Column> cols = inputCols();
    Set<String> imp = new TreeSet<>(List.of(J_SERIAL, uiRequest(), copier(), type(Out.SAVE_ARGS), L_GETTER, L_SETTER));
    typeImports(imp, cols);
    String args = simple(Out.SAVE_ARGS);
    StringBuilder b = new StringBuilder(header(Out.SAVE_REQUEST, imp));
    classHead(b, Out.SAVE_REQUEST, uiRequest());
    fieldLines(b, cols);
    b.append('\n');
    b.append(IND).append("public ").append(args).append(" to").append(args).append("() {\n");
    b.append(IND2).append(args).append(" args = new ").append(args).append("();\n");
    b.append(IND2).append("PlmObjectCopier.copy(this, args);\n");
    b.append(IND2).append("return args;\n");
    b.append(IND).append("}\n\n");
    return b.append("}\n").toString();
  }

  private String service() {
    Set<String> imp = new TreeSet<>(List.of(J_ARRAY_LIST, J_LIST, S_PAGE, S_PAGE_IMPL, S_SERVICE, exception(),
        type(Out.ENTITY), type(Out.CRITERIA), type(Out.MAPPER), L_REQUIRED_ARGS, L_SLF4J));
    keyImports(imp);
    String mapper = var(Out.MAPPER);
    String entity = simple(Out.ENTITY);
    String n = s.name();
    StringBuilder b = new StringBuilder(header(Out.SERVICE, imp));
    b.append("@Slf4j\n@Service\n@RequiredArgsConstructor\n");
    b.append("public class ").append(simple(Out.SERVICE)).append(" {\n\n");
    b.append(IND).append("private final ").append(simple(Out.MAPPER)).append(' ').append(mapper).append(";\n\n");

    b.append(IND).append("public Page<").append(entity).append("> get").append(n).append("List(").append(simple(Out.CRITERIA)).append(" criteria) {\n");
    b.append(IND2).append("int total = ").append(mapper).append(".select").append(n).append("ListTotal(criteria);\n");
    b.append(IND2).append("if (total == 0) {\n");
    b.append(IND3).append("return new PageImpl<>(new ArrayList<>(), criteria.getPageable(), 0);\n");
    b.append(IND2).append("}\n\n");
    b.append(IND2).append("List<").append(entity).append("> list = ").append(mapper).append(".select").append(n).append("List(criteria);\n");
    b.append(IND2).append("return new PageImpl<>(list, criteria.getPageable(), total);\n");
    b.append(IND).append("}\n\n");

    b.append(IND).append("public ").append(entity).append(" get").append(n).append('(').append(keyParams("")).append(") {\n");
    b.append(IND2).append(entity).append(" entity = ").append(mapper).append(".select").append(n).append('(').append(keyArgs()).append(");\n");
    b.append(IND2).append("if (entity == null) {\n");
    b.append(IND3).append("throw ").append(Names.simple(exception())).append(".badRequest(\"").append(NOT_FOUND).append("\");\n");
    b.append(IND2).append("}\n");
    b.append(IND2).append("return entity;\n");
    b.append(IND).append("}\n\n");
    return b.append("}\n").toString();
  }

  private String trxService() {
    Set<String> imp = new TreeSet<>(List.of(S_SERVICE, S_TRANSACTIONAL, S_VALIDATED, authUtils(),
        type(Out.SAVE_ARGS), type(Out.MAPPER), L_REQUIRED_ARGS, L_SLF4J));
    if (newKey) {
      imp.add(S_STRING_UTILS);
      imp.add(idGen());
    }
    keyImports(imp);
    String mapper = var(Out.MAPPER);
    String n = s.name();
    String id = field(keys.get(0));
    String getId = "args.get" + Names.upperFirst(id) + "()";
    StringBuilder b = new StringBuilder(header(Out.TRX_SERVICE, imp));
    b.append("@Slf4j\n@Service\n@RequiredArgsConstructor\n@Validated\n@Transactional\n");
    b.append("public class ").append(simple(Out.TRX_SERVICE)).append(" {\n\n");
    b.append(IND).append("private final ").append(simple(Out.MAPPER)).append(' ').append(mapper).append(";\n\n");

    b.append(IND).append(newKey ? "//키가 없으면 등록, 있으면 수정이다\n" : "//같은 키의 행이 없으면 등록, 있으면 수정이다\n");
    b.append(IND).append("public ").append(newKey ? "String" : "void").append(" save").append(n).append('(').append(simple(Out.SAVE_ARGS)).append(" args) {\n");
    b.append(IND2).append("args.validate();\n");
    b.append(IND2).append("String userId = ").append(Names.simple(authUtils())).append(".getUserId();\n");
    b.append(IND2).append("args.").append(userSetter(Audit.UPDATE_USER)).append("(userId);\n\n");
    if (newKey) {
      b.append(IND2).append("if (!StringUtils.hasText(").append(getId).append(")) {\n");
      b.append(IND3).append("args.set").append(Names.upperFirst(id)).append("(IdGenUtil.getNewId());\n");
    } else {
      b.append(IND2).append("if (").append(mapper).append(".select").append(n).append('(').append(keyGetters("args")).append(") == null) {\n");
    }
    b.append(IND3).append("args.").append(userSetter(Audit.CREATE_USER)).append("(userId);\n");
    b.append(IND3).append(mapper).append(".insert").append(n).append("(args);\n");
    b.append(IND2).append("} else {\n");
    b.append(IND3).append(mapper).append(".update").append(n).append("(args);\n");
    b.append(IND2).append("}\n");
    if (newKey) b.append(IND2).append("return ").append(getId).append(";\n");
    b.append(IND).append("}\n\n");

    b.append(IND).append("public void delete").append(n).append('(').append(keyParams("")).append(") {\n");
    b.append(IND2).append(mapper).append(".delete").append(n).append('(').append(keyArgs()).append(");\n");
    b.append(IND).append("}\n\n");
    return b.append("}\n").toString();
  }

  /** NOT NULL 이고 등록 · 수정 칼럼이 아닌 것을 필수로 본다. 키는 화면이 넣는 표에서만 필수다(새 키를 만드는 표는 저장 때 채운다). */
  private List<Meta.Column> requiredCols() {
    List<Meta.Column> out = new ArrayList<>();
    for (Meta.Column c : inputCols()) if (c.pk() ? !newKey : !c.nullable()) out.add(c);
    return out;
  }

  private String saveArgs() {
    List<Meta.Column> cols = ownCols();
    List<Meta.Column> required = requiredCols();
    Set<String> imp = new TreeSet<>(List.of(J_SERIAL, argsBase(), L_GETTER, L_SETTER));
    typeImports(imp, cols);
    boolean anyText = false;
    for (Meta.Column c : required) anyText |= TypeMap.STRING.equals(javaType(c));
    if (!required.isEmpty()) imp.add(warning());
    if (anyText) imp.add(S_STRING_UTILS);
    StringBuilder b = new StringBuilder(header(Out.SAVE_ARGS, imp));
    classHead(b, Out.SAVE_ARGS, argsBase());
    fieldLines(b, cols);
    if (!required.isEmpty()) {
      b.append('\n');
      b.append(IND).append("@Override\n");
      b.append(IND).append("public void validate() {\n");
      for (Meta.Column c : required) {
        String f = field(c);
        String test = TypeMap.STRING.equals(javaType(c)) ? "!StringUtils.hasText(" + f + ")" : f + " == null";
        b.append(IND2).append("if (").append(test).append(") {\n");
        b.append(IND3).append("throw new ").append(Names.simple(warning())).append("(\"\", \"")
         .append(javaString(label(c))).append("을(를) 입력해 주세요.\");\n");
        b.append(IND2).append("}\n");
      }
      b.append(IND).append("}\n");
    }
    b.append('\n');
    return b.append("}\n").toString();
  }

  private String entity() {
    Set<String> imp = new TreeSet<>(List.of(J_SERIAL, baseEntity(), L_GETTER, L_SETTER));
    typeImports(imp, s.cols());
    StringBuilder b = new StringBuilder(header(Out.ENTITY, imp));
    classHead(b, Out.ENTITY, baseEntity());
    fieldLines(b, s.cols());
    b.append('\n');
    return b.append("}\n").toString();
  }

  private String criteria() {
    Set<String> imp = new TreeSet<>(List.of(J_SERIAL, findCriteria(), L_GETTER, L_SETTER));
    StringBuilder fieldsText = new StringBuilder();
    for (Meta.Column c : searchCols()) {
      String t = javaType(c);
      String i = importOf(t);
      if (i != null) imp.add(i);
      String comment = label(c).replace("*/", "* /");
      if (MapperGen.isDate(c.type())) {
        fieldsText.append(IND).append("/** ").append(comment).append(" 시작 */\n");
        fieldsText.append(IND).append("private ").append(t).append(' ').append(field(c)).append(RANGE_FROM).append(";\n");
        fieldsText.append(IND).append("/** ").append(comment).append(" 끝(이 시각은 빼고) */\n");
        fieldsText.append(IND).append("private ").append(t).append(' ').append(field(c)).append(RANGE_TO).append(";\n");
      } else {
        fieldsText.append(IND).append("/** ").append(comment).append(" */\n");
        fieldsText.append(IND).append("private ").append(t).append(' ').append(field(c)).append(";\n");
      }
    }
    StringBuilder b = new StringBuilder(header(Out.CRITERIA, imp));
    classHead(b, Out.CRITERIA, findCriteria());
    b.append(fieldsText);
    if (fieldsText.length() > 0) b.append('\n');
    b.append(IND).append("@Override\n");
    b.append(IND).append("public void validate() {\n");
    b.append(IND2).append("//검색 조건은 모두 선택이다\n");
    b.append(IND).append("}\n\n");
    return b.append("}\n").toString();
  }

  private String mapper() {
    Set<String> imp = new TreeSet<>(List.of(J_LIST, M_MAPPER, M_PARAM, type(Out.ENTITY), type(Out.CRITERIA), type(Out.SAVE_ARGS)));
    String n = s.name();
    String entity = simple(Out.ENTITY);
    String criteria = simple(Out.CRITERIA);
    String args = simple(Out.SAVE_ARGS);
    keyImports(imp);
    StringBuilder b = new StringBuilder(header(Out.MAPPER, imp));
    b.append("@Mapper\npublic interface ").append(simple(Out.MAPPER)).append(" {\n\n");
    b.append(IND).append("List<").append(entity).append("> select").append(n).append("List(@Param(\"criteria\") ").append(criteria).append(" criteria);\n\n");
    b.append(IND).append("int select").append(n).append("ListTotal(@Param(\"criteria\") ").append(criteria).append(" criteria);\n\n");
    b.append(IND).append(entity).append(" select").append(n).append('(').append(keyParams(PARAM)).append(");\n\n");
    b.append(IND).append("int insert").append(n).append("(@Param(\"vo\") ").append(args).append(' ').append(Names.lowerFirst(args)).append(");\n\n");
    b.append(IND).append("int update").append(n).append("(@Param(\"vo\") ").append(args).append(' ').append(Names.lowerFirst(args)).append(");\n\n");
    b.append(IND).append("int delete").append(n).append('(').append(keyParams(PARAM)).append(");\n\n");
    return b.append("}\n").toString();
  }

  // ---- XML ----

  private String col(Meta.Column c) {
    return c.name().toUpperCase(Locale.ROOT);
  }

  private String tableName() {
    return s.table().toUpperCase(Locale.ROOT);
  }

  private static String cdata(String op) {
    return "<![CDATA[" + op + "]]>";
  }

  private String baseSqlId() {
    return Names.lowerFirst(s.name()) + "Base";
  }

  private String statementComment(String id) {
    return T2 + "/* " + simple(Out.MAPPER) + "." + id + " */\n";
  }

  private String xml() {
    String n = s.name();
    StringBuilder b = new StringBuilder();
    b.append("<?xml version = \"1.0\" encoding = \"UTF-8\" ?>\n");
    b.append("<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\">\n\n");
    b.append("<mapper namespace=\"").append(Xml.attr(type(Out.MAPPER))).append("\">\n\n");

    // 목록 · 건수가 같이 쓰는 본문
    b.append(T1).append("<sql id=\"").append(baseSqlId()).append("\">\n");
    selectColumns(b);
    b.append(T2).append("FROM ").append(tableName()).append(' ').append(alias).append('\n');
    b.append(T2).append("WHERE 1 = 1\n");
    for (Meta.Column c : searchCols()) searchCondition(b, c);
    b.append(T1).append("</sql>\n\n");

    String entityType = Xml.attr(type(Out.ENTITY));
    String listId = "select" + n + "List";
    b.append(T1).append("<select id=\"").append(listId).append("\" resultType=\"").append(entityType).append("\">\n");
    b.append(statementComment(listId));
    b.append(T2).append("SELECT ").append(ROW_ALIAS).append(".*\n");
    b.append(T2).append("FROM (\n");
    b.append(T3).append("<include refid=\"").append(baseSqlId()).append("\"/>\n");
    b.append(T2).append(") ").append(ROW_ALIAS).append("\n\n");
    b.append(T2).append("<if test=\"criteria.pageable.getSort().isEmpty()\">\n");
    b.append(T3).append("ORDER BY ").append(defaultOrder()).append('\n');
    b.append(T2).append("</if>\n\n");
    b.append(T2).append("<include refid=\"Core.sortingSql\"/>\n");
    b.append(T2).append("<include refid=\"Core.pagingSql\"/>\n");
    b.append(T1).append("</select>\n\n");

    String totalId = listId + "Total";
    b.append(T1).append("<select id=\"").append(totalId).append("\" resultType=\"Integer\">\n");
    b.append(statementComment(totalId));
    b.append(T2).append("SELECT COUNT(1)\n");
    b.append(T2).append("FROM (\n");
    b.append(T3).append("<include refid=\"").append(baseSqlId()).append("\"/>\n");
    b.append(T2).append(")\n");
    b.append(T1).append("</select>\n\n");

    String oneId = "select" + n;
    b.append(T1).append("<select id=\"").append(oneId).append("\" resultType=\"").append(entityType).append("\">\n");
    b.append(statementComment(oneId));
    selectColumns(b);
    b.append(T2).append("FROM ").append(tableName()).append(' ').append(alias).append('\n');
    b.append(T2).append("WHERE 1 = 1\n");
    for (Meta.Column c : keys) b.append(T2).append("AND ").append(alias).append('.').append(col(c)).append(" = #{").append(field(c)).append("}\n");
    b.append(T1).append("</select>\n\n");

    insert(b, "insert" + n);
    update(b, "update" + n);

    String deleteId = "delete" + n;
    b.append(T1).append("<delete id=\"").append(deleteId).append("\">\n");
    b.append(statementComment(deleteId));
    b.append(T2).append("DELETE FROM ").append(tableName()).append('\n');
    keyWhere(b, "");
    b.append(T1).append("</delete>\n\n");

    b.append("</mapper>\n");
    return b.toString();
  }

  private void selectColumns(StringBuilder b) {
    b.append(T2).append("SELECT\n");
    boolean first = true;
    for (Meta.Column c : s.cols()) {
      b.append(T3).append(first ? "  " : ", ").append(alias).append('.').append(col(c)).append(" AS ").append(col(c)).append('\n');
      first = false;
    }
  }

  private String defaultOrder() {
    Meta.Column created = auditColumn(Audit.CREATE_TIME);
    if (created != null) return ROW_ALIAS + "." + col(created) + " DESC";
    StringBuilder b = new StringBuilder();
    for (Meta.Column c : keys) b.append(b.length() > 0 ? ", " : "").append(ROW_ALIAS).append('.').append(col(c));
    return b.toString();
  }

  /** WHERE 키1 = #{키1} 줄과 AND 키2 = #{키2} 줄들. prefix 는 vo. 처럼 값 앞에 붙는다. */
  private void keyWhere(StringBuilder b, String prefix) {
    boolean first = true;
    for (Meta.Column c : keys) {
      b.append(T2).append(first ? "WHERE " : "AND ").append(col(c)).append(" = #{").append(prefix).append(field(c)).append("}\n");
      first = false;
    }
  }

  /** 문자는 대소문자 없이 부분 일치, 날짜는 시작 이상 · 끝 미만, 나머지는 같음. */
  private void searchCondition(StringBuilder b, Meta.Column c) {
    String f = "criteria." + field(c);
    String column = alias + "." + col(c);
    if (MapperGen.isDate(c.type())) {
      b.append(T2).append("<if test=\"").append(f).append(RANGE_FROM).append(" != null\">\n");
      b.append(T2).append("AND ").append(column).append(' ').append(cdata(">=")).append(" #{").append(f).append(RANGE_FROM).append("}\n");
      b.append(T2).append("</if>\n");
      b.append(T2).append("<if test=\"").append(f).append(RANGE_TO).append(" != null\">\n");
      b.append(T2).append("AND ").append(column).append(' ').append(cdata("<")).append(" #{").append(f).append(RANGE_TO).append("}\n");
      b.append(T2).append("</if>\n");
    } else if (TypeMap.STRING.equals(javaType(c))) {
      b.append(T2).append("<if test='@org.springframework.util.StringUtils@hasText(").append(f).append(")'>\n");
      b.append(T2).append("AND LOWER(").append(column).append(") LIKE '%' || LOWER(#{").append(f).append("}) || '%'\n");
      b.append(T2).append("</if>\n");
    } else {
      b.append(T2).append("<if test=\"").append(f).append(" != null\">\n");
      b.append(T2).append("AND ").append(column).append(" = #{").append(f).append("}\n");
      b.append(T2).append("</if>\n");
    }
  }

  /** 등록 · 수정 시각은 UTC 현재 시각, 나머지는 저장 인자 값. */
  private String value(Meta.Column c) {
    Audit a = Audit.of(c);
    if (a == Audit.CREATE_TIME || a == Audit.UPDATE_TIME) return NOW_UTC;
    return "#{vo." + field(c) + "}";
  }

  private void insert(StringBuilder b, String id) {
    b.append(T1).append("<insert id=\"").append(id).append("\">\n");
    b.append(statementComment(id));
    b.append(T2).append("INSERT INTO ").append(tableName()).append(" (\n");
    boolean first = true;
    for (Meta.Column c : s.cols()) {
      b.append(T3).append(first ? "  " : ", ").append(col(c)).append('\n');
      first = false;
    }
    b.append(T2).append(") VALUES (\n");
    first = true;
    for (Meta.Column c : s.cols()) {
      b.append(T3).append(first ? "  " : ", ").append(value(c)).append('\n');
      first = false;
    }
    b.append(T2).append(")\n");
    b.append(T1).append("</insert>\n\n");
  }

  /** 키 · 등록자 · 등록 시각은 바꾸지 않는다. */
  private static boolean updatable(Meta.Column c) {
    Audit a = Audit.of(c);
    return !c.pk() && a != Audit.CREATE_USER && a != Audit.CREATE_TIME;
  }

  private void update(StringBuilder b, String id) {
    b.append(T1).append("<update id=\"").append(id).append("\">\n");
    b.append(statementComment(id));
    b.append(T2).append("UPDATE ").append(tableName()).append('\n');
    boolean first = true;
    for (Meta.Column c : s.cols()) {
      if (!updatable(c)) continue;
      b.append(T2).append(first ? "SET " : "\t, ").append(col(c)).append(" = ").append(value(c)).append('\n');
      first = false;
    }
    keyWhere(b, "vo.");
    b.append(T1).append("</update>\n\n");
  }
}
