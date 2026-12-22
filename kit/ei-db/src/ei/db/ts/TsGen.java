package ei.db.ts;

import ei.db.ts.TsModel.Cls;
import ei.db.ts.TsModel.Field;
import ei.db.ts.TsModel.JType;
import ei.db.ts.TsModel.Kind;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** 자바 클래스 모양(TsModel) → TypeScript interface · type 글. 화면에서 고르는 규칙은 Options 하나에 담는다. */
public final class TsGen {
  private TsGen() {}

  /** 「?」 붙이기: 모두 / 검증 주석(@NotNull 등)이 없는 필드만 / 붙이지 않음. */
  public enum Optional { ALL, VALIDATION, NONE }

  /** 설명 주석 자리: 줄 끝 // / 윗줄 /** *&#47; / 쓰지 않음. */
  public enum CommentStyle { TRAILING, ABOVE, NONE }

  public record Options(Optional optional, boolean nullable, boolean dateUnion, boolean decimalString, boolean genericArray,
                        boolean flatten, boolean enumString, CommentStyle comment, boolean export, List<String> stripSuffixes) {
    public static final Options DEFAULT =
        new Options(Optional.ALL, false, false, false, false, false, false, CommentStyle.TRAILING, true, List.of());
  }

  /** 비교에 쓰는 속성 하나: 이름 · TS 형식(| null 은 뺀 것) · ? 여부. */
  public record Prop(String name, String type, boolean optional) {}

  /** 만든 선언 하나. enum 을 글 묶음 type 으로 만들면 props 는 비고 alias 에 형식 글. */
  public record Iface(String name, String javaName, List<Prop> props, String alias) {}

  /** 만든 글, 선언들(부모 필드까지 풀어 넣은 속성), 읽지 못해 any 로 둔 형식 이름. */
  public record Output(String text, List<Iface> decls, List<String> unknown) {}

  private static final String INDENT = "  ";
  private static final String ANY = "any";
  private static final String STRING = "string";
  private static final String NUMBER = "number";
  private static final String BOOLEAN = "boolean";
  private static final String DATE_UNION = "string | number";
  private static final String NULL_SUFFIX = " | null";
  private static final Pattern IDENT = Pattern.compile("[A-Za-z_$][\\w$]*");

  private static final Set<String> STRINGS = Set.of("String", "CharSequence", "Character", "char", "UUID", "URI", "URL", "Locale",
      "Currency", "ZoneId", "ZoneOffset", "Duration", "Period", "DayOfWeek", "Month", "StringBuilder", "StringBuffer");
  private static final Set<String> DATES = Set.of("LocalDate", "LocalDateTime", "LocalTime", "OffsetDateTime", "OffsetTime",
      "ZonedDateTime", "Instant", "Date", "Timestamp", "Time", "Calendar", "GregorianCalendar", "XMLGregorianCalendar", "YearMonth", "MonthDay");
  private static final Set<String> NUMBERS = Set.of("Byte", "Short", "Integer", "Long", "Float", "Double", "Number", "AtomicInteger",
      "AtomicLong", "Year", "OptionalInt", "OptionalLong", "OptionalDouble", "LongAdder", "DoubleAdder");
  private static final Set<String> DECIMALS = Set.of("BigDecimal", "BigInteger");
  private static final Set<String> BOOLEANS = Set.of("Boolean", "AtomicBoolean");
  private static final Set<String> LISTS = Set.of("Collection", "List", "ArrayList", "LinkedList", "Set", "HashSet", "LinkedHashSet",
      "TreeSet", "SortedSet", "NavigableSet", "Iterable", "Queue", "Deque", "ArrayDeque", "Vector", "Stack", "CopyOnWriteArrayList",
      "EnumSet", "Stream", "Flux");
  private static final Set<String> MAPS = Set.of("Map", "HashMap", "LinkedHashMap", "TreeMap", "SortedMap", "NavigableMap",
      "ConcurrentHashMap", "ConcurrentMap", "Hashtable", "EnumMap", "Properties");
  /** 안의 형식 그대로 나가는 겉 형식(Optional<T> → T). */
  private static final Set<String> WRAPPERS = Set.of("Optional", "ResponseEntity", "HttpEntity", "AtomicReference", "Mono",
      "CompletableFuture", "Future", "JsonNullable", "Supplier");
  private static final Set<String> ANYS = Set.of("Object", "JsonNode", "ObjectNode", "ArrayNode", "Serializable", "Cloneable", "Void");
  private static final Set<String> FILES = Set.of("MultipartFile", "Part", "File", "Blob");
  /** 만든 글이 쓰는 TS 기본 형식 이름. 클래스 이름이 이것과 같으면 가려지므로 숫자를 붙인다. */
  private static final Set<String> TS_NAMES = Set.of("Array", "Record", "File", "Partial", "Readonly", "String", "Number", "Boolean",
      "Object", "Date", "Promise", "Map", "Set", "Function", "Symbol", "Error");

  /** classes 로 TS 글을 만든다. */
  public static Output render(List<Cls> classes, Options o) {
    Map<String, Cls> byKey = new LinkedHashMap<>();
    for (Cls c : classes) byKey.putIfAbsent(c.key(), c);
    List<Cls> emit = reachable(classes, byKey, o);
    Map<String, String> names = names(emit, o.stripSuffixes());
    Ctx ctx = new Ctx(byKey, names, o);

    StringBuilder b = new StringBuilder();
    List<Iface> decls = new ArrayList<>();
    String export = o.export() ? "export " : "";
    for (Cls c : emit) {
      if (!b.isEmpty()) b.append('\n');
      String name = names.get(c.key());
      if (c.isEnum()) {
        String alias = enumAlias(c);
        classComment(b, c, o);
        b.append(export).append("type ").append(name).append(" = ").append(alias).append(";\n");
        decls.add(new Iface(name, c.name(), List.of(), alias));
        continue;
      }
      classComment(b, c, o);
      b.append(export).append("interface ").append(name);
      if (!c.typeParams().isEmpty()) b.append('<').append(String.join(", ", c.typeParams())).append('>');
      Set<String> vars = new HashSet<>(c.typeParams());
      List<Field> own = c.fields();
      List<Field> all = allFields(c, byKey, new HashSet<>());
      List<Field> shown = own;
      if (c.parent() != null && byKey.containsKey(c.parent().name()) && !byKey.get(c.parent().name()).isEnum()) {
        if (o.flatten()) shown = all;
        else b.append(" extends ").append(ctx.type(c.parent(), vars, false));
      } else if (c.parent() != null && !c.parent().simple().equals("Object")) {
        ctx.unknown.add(c.parent().simple());
      }
      b.append(" {\n");
      for (Field f : shown) field(b, f, ctx, vars);
      b.append("}\n");
      List<Prop> props = new ArrayList<>();
      for (Field f : all) props.add(new Prop(f.jsonName(), ctx.type(f.type(), vars, f.asString()), optional(f, o)));
      decls.add(new Iface(name, c.name(), props, null));
    }
    return new Output(b.toString(), decls, new ArrayList<>(ctx.unknown));
  }

  private static void classComment(StringBuilder b, Cls c, Options o) {
    if (o.comment() != CommentStyle.NONE && c.comment() != null && !c.comment().isBlank()) {
      b.append("/** ").append(c.comment()).append(" */\n");
    }
  }

  private static void field(StringBuilder b, Field f, Ctx ctx, Set<String> vars) {
    Options o = ctx.o;
    boolean hasComment = o.comment() != CommentStyle.NONE && f.comment() != null && !f.comment().isBlank();
    if (hasComment && o.comment() == CommentStyle.ABOVE) b.append(INDENT).append("/** ").append(f.comment()).append(" */\n");
    b.append(INDENT).append(key(f.jsonName()));
    if (optional(f, o)) b.append('?');
    b.append(": ").append(ctx.type(f.type(), vars, f.asString()));
    if (o.nullable() && !f.required()) b.append(NULL_SUFFIX);
    b.append(';');
    if (hasComment && o.comment() == CommentStyle.TRAILING) b.append(" // ").append(f.comment());
    b.append('\n');
  }

  private static boolean optional(Field f, Options o) {
    return switch (o.optional()) {
      case ALL -> true;
      case VALIDATION -> !f.required();
      case NONE -> false;
    };
  }

  /** TS 속성 이름: 이름 꼴이 아니면 따옴표로 감싼다. */
  static String key(String name) {
    if (IDENT.matcher(name).matches()) return name;
    return "'" + name.replace("\\", "\\\\").replace("'", "\\'") + "'";
  }

  private static String enumAlias(Cls c) {
    if (c.enumValues() == null || c.enumValues().isEmpty()) return STRING;
    List<String> quoted = new ArrayList<>();
    for (String v : c.enumValues()) quoted.add("'" + v.replace("'", "\\'") + "'");
    return String.join(" | ", quoted);
  }

  /** 화면에 어떤 모양으로 보일 형식인가(AG Grid 작업대가 쓴다). LIST 는 배열도, OTHER 는 프로젝트 클래스와 알 수 없는 형식. */
  public enum Shape { TEXT, NUMBER, BOOLEAN, DATE, LIST, OTHER }

  public static Shape shape(JType t) {
    if (t.dims() > 0) return Shape.LIST;
    if (t.kind() == Kind.PRIMITIVE) {
      return switch (t.name()) {
        case "boolean" -> Shape.BOOLEAN;
        case "char" -> Shape.TEXT;
        case "void" -> Shape.OTHER;
        default -> Shape.NUMBER;
      };
    }
    if (t.kind() != Kind.CLASS) return Shape.OTHER;
    String s = t.simple();
    if (STRINGS.contains(s)) return Shape.TEXT;
    if (DATES.contains(s)) return Shape.DATE;
    if (NUMBERS.contains(s) || DECIMALS.contains(s)) return Shape.NUMBER;
    if (BOOLEANS.contains(s)) return Shape.BOOLEAN;
    return LISTS.contains(s) ? Shape.LIST : Shape.OTHER;
  }

  /** Optional&lt;T&gt; 처럼 안의 값 그대로 나가는 형식이면 T, 아니면 그대로. */
  public static JType unwrap(JType t) {
    JType r = t;
    while (r.kind() == Kind.CLASS && r.dims() == 0 && WRAPPERS.contains(r.simple()) && !r.args().isEmpty()) r = r.args().get(0);
    return r;
  }

  /** 부모 클래스 것까지 합친 필드. all 은 함께 읽은 클래스들. */
  public static List<Field> fields(Cls c, List<Cls> all) {
    Map<String, Cls> byKey = new HashMap<>();
    for (Cls x : all) byKey.put(x.key(), x);
    return allFields(c, byKey, new HashSet<>());
  }

  /** 부모(따라간 것)의 필드부터 차례로, 형식 변수는 부모에 준 형식으로 바꾸고, 같은 JSON 이름은 자식 것을 남긴다. */
  private static List<Field> allFields(Cls c, Map<String, Cls> byKey, Set<String> seen) {
    List<Field> r = new ArrayList<>();
    if (!seen.add(c.key())) return r;
    JType p = c.parent();
    Cls parent = p == null ? null : byKey.get(p.name());
    if (parent != null && !parent.isEnum()) {
      Map<String, JType> sub = new HashMap<>();
      for (int k = 0; k < parent.typeParams().size(); k++) {
        sub.put(parent.typeParams().get(k), k < p.args().size() ? p.args().get(k) : JType.ANY_TYPE);
      }
      for (Field f : allFields(parent, byKey, seen)) {
        r.add(new Field(f.jsonName(), subst(f.type(), sub), f.required(), f.asString(), f.comment()));
      }
    }
    for (Field f : c.fields()) {
      r.removeIf(x -> x.jsonName().equals(f.jsonName()));
      r.add(f);
    }
    return r;
  }

  static JType subst(JType t, Map<String, JType> sub) {
    if (t.kind() == Kind.VAR && sub.containsKey(t.name())) {
      JType s = sub.get(t.name());
      return t.dims() == 0 ? s : s.withDims(s.dims() + t.dims());
    }
    if (t.args().isEmpty()) return t;
    List<JType> args = new ArrayList<>();
    for (JType a : t.args()) args.add(subst(a, sub));
    return new JType(t.kind(), t.name(), args, t.dims());
  }

  /** 고른 클래스(root)에서 필드 형식 · 형식 인자 · 부모(extends 일 때)로 닿는 선언만, 받은 차례대로. */
  private static List<Cls> reachable(List<Cls> classes, Map<String, Cls> byKey, Options o) {
    Set<String> keep = new LinkedHashSet<>();
    Deque<Cls> work = new ArrayDeque<>();
    for (Cls c : classes) if (c.root() && keep.add(c.key())) work.add(c);
    while (!work.isEmpty()) {
      Cls c = work.poll();
      List<JType> refs = new ArrayList<>();
      if (o.flatten()) {
        for (Field f : allFields(c, byKey, new HashSet<>())) refs.add(f.type());
      } else {
        for (Field f : c.fields()) refs.add(f.type());
        if (c.parent() != null) refs.add(c.parent());
      }
      for (JType t : refs) {
        for (String k : keys(t)) {
          Cls d = byKey.get(k);
          if (d == null || (d.isEnum() && o.enumString())) continue;
          if (keep.add(k)) work.add(d);
        }
      }
    }
    List<Cls> r = new ArrayList<>();
    for (Cls c : byKey.values()) if (keep.contains(c.key())) r.add(c);
    return r;
  }

  private static List<String> keys(JType t) {
    List<String> r = new ArrayList<>();
    if (t.kind() == Kind.CLASS) r.add(t.name());
    for (JType a : t.args()) r.addAll(keys(a));
    return r;
  }

  /** TS 이름: 끝 떼기(긴 것 먼저, 다 떼면 남기지 않음) 뒤 겹치면 2, 3 … 을 붙인다. */
  private static Map<String, String> names(List<Cls> emit, List<String> suffixes) {
    List<String> sorted = new ArrayList<>(suffixes);
    sorted.removeIf(String::isBlank);
    sorted.sort(Comparator.comparingInt(String::length).reversed());
    Map<String, String> r = new HashMap<>();
    Set<String> used = new HashSet<>(TS_NAMES);
    for (Cls c : emit) {
      String n = c.name();
      for (String s : sorted) {
        if (n.endsWith(s) && n.length() > s.length()) {
          n = n.substring(0, n.length() - s.length());
          break;
        }
      }
      String unique = n;
      for (int k = 2; !used.add(unique); k++) unique = n + k;
      r.put(c.key(), unique);
    }
    return r;
  }

  private static final class Ctx {
    final Map<String, Cls> byKey;
    final Map<String, String> names;
    final Options o;
    final Set<String> unknown = new LinkedHashSet<>();

    Ctx(Map<String, Cls> byKey, Map<String, String> names, Options o) {
      this.byKey = byKey;
      this.names = names;
      this.o = o;
    }

    /** 자바 형식 → TS 형식. vars 는 지금 클래스의 형식 변수, numberAsString 은 @JsonFormat(STRING) 같은 필드. */
    String type(JType t, Set<String> vars, boolean numberAsString) {
      if (t.dims() > 0) {
        if (t.dims() == 1 && t.kind() == Kind.PRIMITIVE && t.name().equals("byte")) return STRING;
        if (t.dims() == 1 && t.kind() == Kind.CLASS && t.simple().equals("Byte")) return STRING;
        return array(type(t.withDims(t.dims() - 1), vars, numberAsString));
      }
      String r = switch (t.kind()) {
        case ANY -> ANY;
        case VAR -> vars.contains(t.name()) ? t.name() : ANY;
        case PRIMITIVE -> switch (t.name()) {
          case "boolean" -> BOOLEAN;
          case "char" -> STRING;
          case "void" -> ANY;
          default -> NUMBER;
        };
        case CLASS -> cls(t, vars, numberAsString);
      };
      return numberAsString && r.equals(NUMBER) ? STRING : r;
    }

    private String cls(JType t, Set<String> vars, boolean numberAsString) {
      Cls d = byKey.get(t.name());
      if (d != null) {
        if (d.isEnum() && o.enumString()) return STRING;
        String n = names.get(t.name());
        if (n == null) return ANY;
        if (d.typeParams().isEmpty()) return n;
        List<String> args = new ArrayList<>();
        for (int k = 0; k < d.typeParams().size(); k++) {
          args.add(k < t.args().size() ? type(t.args().get(k), vars, numberAsString) : ANY);
        }
        return n + "<" + String.join(", ", args) + ">";
      }
      String s = t.simple();
      if (STRINGS.contains(s)) return STRING;
      if (DATES.contains(s)) return o.dateUnion() ? DATE_UNION : STRING;
      if (DECIMALS.contains(s)) return o.decimalString() ? STRING : NUMBER;
      if (NUMBERS.contains(s)) return NUMBER;
      if (BOOLEANS.contains(s)) return BOOLEAN;
      if (ANYS.contains(s)) return ANY;
      if (FILES.contains(s)) return "File";
      if (LISTS.contains(s)) return array(t.args().isEmpty() ? ANY : type(t.args().get(0), vars, numberAsString));
      if (MAPS.contains(s)) {
        if (s.equals("Properties")) return "Record<string, string>";
        String v = t.args().size() < 2 ? ANY : type(t.args().get(1), vars, numberAsString);
        return "Record<string, " + v + ">";
      }
      if (WRAPPERS.contains(s)) return t.args().isEmpty() ? ANY : type(t.args().get(0), vars, numberAsString);
      unknown.add(s);
      return ANY;
    }

    private String array(String element) {
      if (o.genericArray()) return "Array<" + element + ">";
      return element.contains(" ") ? "(" + element + ")[]" : element + "[]";
    }
  }
}
