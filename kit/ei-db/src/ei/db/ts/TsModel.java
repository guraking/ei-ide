package ei.db.ts;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * TS 작업대가 다루는 자바 클래스 모양. 프로젝트 클래스(TsRead, PSI)와 붙여 넣은 자바 글(JavaDtoParser)이 같은 모양을 만들고,
 * TsGen 이 이것만 보고 TypeScript 글을 만든다. IntelliJ 클래스에 기대지 않는다.
 */
public final class TsModel {
  private TsModel() {}

  public enum Kind { PRIMITIVE, CLASS, VAR, ANY }

  /**
   * 자바 형식. name 은 PRIMITIVE 면 int · boolean 같은 이름, CLASS 면 클래스 열쇠(프로젝트 클래스는 전체 이름, 붙여 넣은 글은 짧은 이름),
   * VAR 면 형식 변수 이름. dims 는 배열 겹 수.
   */
  public record JType(Kind kind, String name, List<JType> args, int dims) {
    public static final JType ANY_TYPE = new JType(Kind.ANY, "?", List.of(), 0);

    public JType withDims(int d) { return new JType(kind, name, args, d); }

    /** 점 뒤 마지막 토막(java.util.List → List). */
    public String simple() {
      int dot = name.lastIndexOf('.');
      return dot < 0 ? name : name.substring(dot + 1);
    }
  }

  /** 필드 하나. jsonName 은 JSON 에 나오는 이름(@JsonProperty · 이름 규칙 · boolean is 앞머리를 따진 뒤). */
  public record Field(String jsonName, JType type, boolean required, boolean asString, String comment) {}

  /**
   * 클래스 하나. key 는 JType.name 과 맞추는 열쇠, name 은 자바 짧은 이름. parent 는 부모 클래스(없거나 따라가지 않으면 null).
   * enum 이면 enumValues 에 상수 이름(@JsonValue 처럼 값을 알 수 없으면 null). root 는 사용자가 고른 클래스.
   */
  public record Cls(String key, String name, List<String> typeParams, JType parent, List<Field> fields, String comment,
                    boolean isEnum, List<String> enumValues, boolean root) {}

  /** 붙은 주석 하나. attrs 의 값은 글자 값이면 따옴표를 벗긴 글, 아니면 소스 글 그대로. 이름 없는 값은 "value". */
  public record Ann(String name, Map<String, String> attrs) {
    public String attr(String key) { return attrs.get(key); }
  }

  // ---- 필드 규칙(두 읽기가 같이 쓴다) ----

  private static final Set<String> REQUIRED_ANNS = Set.of("NotNull", "NotBlank", "NotEmpty", "NonNull");
  /** JSON 에 나오지 않는 필드: Jackson 제외 · 스프링 주입 · 설정값. */
  private static final Set<String> IGNORE_ANNS = Set.of("JsonIgnore", "JsonBackReference", "Autowired", "Resource", "Inject", "Value");
  /** 화면 응답 · 요청이 아닌 클래스(컨트롤러 · 서비스 · 매퍼 같은 스프링 부품). */
  private static final Set<String> BEAN_ANNS = Set.of("Controller", "RestController", "Service", "Component", "Repository", "Mapper",
      "Configuration", "SpringBootApplication", "RestControllerAdvice", "ControllerAdvice", "Aspect", "FeignClient");
  /** 설명이 아닌 도구 주석(포매터 · 검사기 지시). */
  private static final Pattern TOOL_COMMENT = Pattern.compile("^(@formatter:(on|off)|noinspection\\b|NOSONAR|CHECKSTYLE|language=|\\$NON-NLS).*", Pattern.CASE_INSENSITIVE);
  private static final String TRUE = "true";
  private static final Pattern IS_PREFIX = Pattern.compile("is([A-Z].*)");
  private static final Pattern HTML_TAG = Pattern.compile("<[^>]+>");
  private static final Pattern DOC_TAG = Pattern.compile("(^|\\s)@(param|return|throws|see|since|author|deprecated|apiNote)\\b.*$", Pattern.DOTALL);
  private static final Pattern INLINE_TAG = Pattern.compile("\\{@\\w+\\s+([^}]*)}");
  private static final Pattern SPACES = Pattern.compile("\\s+");

  /** @JsonIgnore 같은 것이 붙어 JSON 에 나오지 않는 필드인가. */
  public static boolean ignored(List<Ann> anns) {
    for (Ann a : anns) {
      if (IGNORE_ANNS.contains(a.name())) return true;
    }
    return false;
  }

  /** 클래스 주석으로 보아 컨트롤러 · 서비스 · 매퍼 같은 스프링 부품인가(TS 로 만들지 않는다). */
  public static boolean bean(List<Ann> classAnns) {
    for (Ann a : classAnns) {
      if (BEAN_ANNS.contains(a.name())) return true;
    }
    return false;
  }

  /** 꼭 있어야 하는 필드인가(@NotNull · @NotBlank · @NotEmpty · @Schema(required) · @JsonProperty(required = true)). */
  public static boolean required(List<Ann> anns) {
    for (Ann a : anns) {
      if (REQUIRED_ANNS.contains(a.name())) return true;
      if (a.name().equals("Schema") && (TRUE.equals(a.attr("required")) || "REQUIRED".equals(tail(a.attr("requiredMode"))))) return true;
      if ((a.name().equals("JsonProperty") || a.name().equals("ApiModelProperty")) && TRUE.equals(a.attr("required"))) return true;
    }
    return false;
  }

  /** 숫자라도 JSON 에 글자로 나가는가(@JsonFormat(shape = STRING), @JsonSerialize(using = ToStringSerializer.class)). */
  public static boolean asString(List<Ann> anns) {
    for (Ann a : anns) {
      if (a.name().equals("JsonFormat") && "STRING".equals(tail(a.attr("shape")))) return true;
      if (a.name().equals("JsonSerialize") && a.attr("using") != null && a.attr("using").contains("ToStringSerializer")) return true;
    }
    return false;
  }

  /** 설명: @Schema(description) → @ApiModelProperty(value · notes) → 문서 주석 · 줄 주석 순. 없으면 "". */
  public static String comment(List<Ann> anns, String sourceComment) {
    for (Ann a : anns) {
      if (a.name().equals("Schema") && notBlank(a.attr("description"))) return clean(a.attr("description"));
      if (a.name().equals("Schema") && notBlank(a.attr("title"))) return clean(a.attr("title"));
    }
    for (Ann a : anns) {
      if (a.name().equals("ApiModelProperty") && notBlank(a.attr("value"))) return clean(a.attr("value"));
      if (a.name().equals("ApiModelProperty") && notBlank(a.attr("notes"))) return clean(a.attr("notes"));
      if (a.name().equals("ApiModel") && notBlank(a.attr("description"))) return clean(a.attr("description"));
      if (a.name().equals("ApiModel") && notBlank(a.attr("value"))) return clean(a.attr("value"));
    }
    return sourceComment == null ? "" : firstLine(sourceComment);
  }

  /** 소스 주석은 첫 줄만 설명으로 쓴다(이력 · 작성자 줄 빼기). 도구 주석 줄은 건너뛴다. */
  static String firstLine(String comment) {
    for (String line : comment.split("\\R")) {
      String t = clean(line);
      if (!t.isEmpty() && !TOOL_COMMENT.matcher(t).matches()) return t;
    }
    return "";
  }

  /**
   * JSON 이름. @JsonProperty(value) 가 있으면 그것, 없으면 getter 이름에서 Jackson 이 만드는 이름에 클래스의 @JsonNaming 규칙을 더한다.
   * 레코드가 아닌 클래스는 Lombok · getter(getPartNo · isUsed)로 나간다고 본다: boolean(기본형) isUsed → used,
   * 두 번째 글자가 대문자인 pNo → getPNo → pno, URL → url(Jackson 기본 이름 규칙).
   */
  public static String jsonName(String javaName, List<Ann> anns, String naming, boolean primitiveBoolean, boolean record) {
    for (Ann a : anns) {
      if (a.name().equals("JsonProperty") && notBlank(a.attr("value"))) return a.attr("value");
    }
    if (record || javaName.isEmpty()) return naming(javaName, naming);
    Matcher m = IS_PREFIX.matcher(javaName);
    String base = primitiveBoolean && m.matches() ? m.group(1) : Character.toUpperCase(javaName.charAt(0)) + javaName.substring(1);
    return naming(beanName(base), naming);
  }

  /** Jackson 기본 getter 이름 규칙: 앞에 이어진 대문자를 모두 소문자로(PartNo → partNo, PNo → pno, URL → url). */
  static String beanName(String base) {
    StringBuilder b = new StringBuilder();
    int k = 0;
    while (k < base.length() && Character.isUpperCase(base.charAt(k))) b.append(Character.toLowerCase(base.charAt(k++)));
    return b.append(base, k, base.length()).toString();
  }

  /** 클래스 @JsonNaming(...Strategy) 에서 규칙 이름만(SnakeCase · UpperCamelCase · KebabCase · LowerCase · LowerDotCase). 없으면 null. */
  public static String naming(List<Ann> classAnns) {
    for (Ann a : classAnns) {
      if (!a.name().equals("JsonNaming") || a.attr("value") == null) continue;
      String v = a.attr("value").replace(".class", "");
      v = tail(v);
      return v.replace("Strategy", "");
    }
    return null;
  }

  static String naming(String name, String rule) {
    if (rule == null) return name;
    return switch (rule) {
      case "SnakeCase" -> words(name, "_", false);
      case "UpperSnakeCase" -> words(name, "_", true);
      case "KebabCase" -> words(name, "-", false);
      case "LowerDotCase" -> words(name, ".", false);
      case "LowerCase" -> name.toLowerCase(Locale.ROOT);
      case "UpperCamelCase" -> name.isEmpty() ? name : Character.toUpperCase(name.charAt(0)) + name.substring(1);
      default -> name;
    };
  }

  /** camelCase 를 글자 사이 구분자로 나눈다(Jackson 규칙처럼 대문자 앞에서 나누고 이어진 대문자는 한 덩어리). */
  private static String words(String name, String sep, boolean upper) {
    StringBuilder b = new StringBuilder();
    for (int i = 0; i < name.length(); i++) {
      char c = name.charAt(i);
      if (Character.isUpperCase(c)) {
        boolean prevLower = i > 0 && !Character.isUpperCase(name.charAt(i - 1)) && name.charAt(i - 1) != '_';
        if (i > 0 && prevLower) b.append(sep);
        b.append(Character.toLowerCase(c));
      } else {
        b.append(c);
      }
    }
    String s = b.toString();
    return upper ? s.toUpperCase(Locale.ROOT) : s;
  }

  /** 문서 주석 글을 한 줄 설명으로: 별표 · HTML · @param 같은 꼬리 태그를 걷고 빈칸을 하나로. */
  public static String clean(String text) {
    String s = text;
    List<String> lines = new ArrayList<>();
    for (String line : s.split("\\R")) {
      String t = line.strip();
      if (t.startsWith("/**")) t = t.substring(3);
      else if (t.startsWith("/*")) t = t.substring(2);
      else if (t.startsWith("//")) t = t.substring(2);
      if (t.endsWith("*/")) t = t.substring(0, t.length() - 2);
      while (t.startsWith("*")) t = t.substring(1);
      lines.add(t.strip());
    }
    s = String.join(" ", lines);
    s = DOC_TAG.matcher(s).replaceAll("");
    s = INLINE_TAG.matcher(s).replaceAll("$1");
    s = HTML_TAG.matcher(s).replaceAll(" ");
    s = s.replace("*/", "* /");
    return SPACES.matcher(s).replaceAll(" ").strip();
  }

  /** a.b.C.D → D (enum 상수 · 클래스 값의 끝 토막). null 이면 null. */
  static String tail(String v) {
    if (v == null) return null;
    String s = v.strip();
    int dot = s.lastIndexOf('.');
    return dot < 0 ? s : s.substring(dot + 1);
  }

  private static boolean notBlank(String s) { return s != null && !s.isBlank(); }
}
