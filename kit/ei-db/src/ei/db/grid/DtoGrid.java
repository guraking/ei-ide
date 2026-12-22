package ei.db.grid;

import ei.db.ts.TsGen;
import ei.db.ts.TsGen.Shape;
import ei.db.ts.TsModel.Cls;
import ei.db.ts.TsModel.Field;
import ei.db.ts.TsModel.JType;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/** 자바 DTO 필드 → AG Grid columnDefs 코드. field 는 응답 JSON 이름 그대로라 rowData 를 옮겨 담지 않는다. IntelliJ 클래스에 기대지 않는다. */
public final class DtoGrid {
  private DtoGrid() {}

  /** 셀에 보이는 모양. */
  public enum Show {
    TEXT("글자"), NUMBER("숫자(쉼표)"), DATE("날짜"), DATETIME("날짜 · 시각"), CHECK("체크박스"), YN("Y/N 체크박스"), CODE("코드 → 이름"), COUNT("목록 개수");

    public final String label;

    Show(String label) { this.label = label; }

    @Override
    public String toString() { return label; }
  }

  /**
   * 컬럼 하나. use 는 넣을지, described 는 headerName 을 DTO 설명에서 가져왔는지(아니면 필드 이름), hide 는 숨긴 채 넣을지,
   * group 은 묶는 헤더(없으면 ""), codes 는 enum 상수(enum 이 아니면 빈 목록).
   */
  public record Column(boolean use, String field, String header, boolean described, Show show, boolean edit, boolean hide, String group, List<String> codes) {}

  public static final String DEFAULT_PATH = "res.data";

  private static final String INDENT = "  ";
  private static final Pattern IDENT = Pattern.compile("[A-Za-z_$][\\w$]*");
  /** 숫자라도 쉼표를 찍지 않는 이름. */
  private static final Pattern PLAIN_NUMBER = Pattern.compile("(?i)id|no|seq|year|month|code|.*(Id|No|Seq|Year|Yy|Month|Code|Cd|_id|_no|_seq|_year|_month|_code|_cd)");
  private static final Pattern KEY = Pattern.compile("id|.*(Id|_id|_ID)|ID");
  private static final Pattern YN = Pattern.compile(".*(Yn|YN|_yn)|yn");
  private static final Pattern TEXT_DATE = Pattern.compile(".*(Date|Ymd|Dt|_date|_ymd|_dt)|date|ymd");
  private static final Pattern TEXT_DATETIME = Pattern.compile(".*(Dtm|Dttm|DateTime|[a-z]At|_dtm|_dttm|_at)");
  private static final Set<String> TIMES = Set.of("LocalTime", "OffsetTime", "Time", "YearMonth", "MonthDay");
  private static final Set<String> DAYS = Set.of("LocalDate");

  // ---- DTO → 컬럼 ----

  /** root 의 필드마다 컬럼 하나. 안쪽 객체는 「vendor.name」 처럼 한 겹만 풀고, 목록과 함께 처음에는 빼 둔다. all 은 함께 읽은 클래스들. */
  public static List<Column> columns(Cls root, List<Cls> all) {
    Map<String, Cls> byKey = new LinkedHashMap<>();
    for (Cls c : all) byKey.put(c.key(), c);
    List<Column> out = new ArrayList<>();
    for (Field f : TsGen.fields(root, all)) {
      Cls inner = inner(f, byKey);
      if (inner == null) {
        out.add(column(f, f.jsonName(), byKey, "", true));
        continue;
      }
      String group = f.comment().isEmpty() ? f.jsonName() : f.comment();
      for (Field child : TsGen.fields(inner, all)) {
        if (inner(child, byKey) == null) out.add(column(child, f.jsonName() + "." + child.jsonName(), byKey, group, false));
      }
    }
    return out;
  }

  /** 필드 형식이 함께 읽은 클래스(enum 아님)면 그 클래스. */
  private static Cls inner(Field f, Map<String, Cls> byKey) {
    JType t = TsGen.unwrap(f.type());
    Cls c = t.dims() > 0 ? null : byKey.get(t.name());
    return c == null || c.isEnum() ? null : c;
  }

  private static Column column(Field f, String path, Map<String, Cls> byKey, String group, boolean use) {
    JType t = TsGen.unwrap(f.type());
    Cls type = t.dims() > 0 ? null : byKey.get(t.name());
    boolean isEnum = type != null && type.isEnum();
    List<String> codes = isEnum && type.enumValues() != null ? type.enumValues() : List.of();
    Show show = isEnum ? Show.CODE : show(f, t);
    boolean described = !f.comment().isEmpty();
    // 알 수 없는 형식(Object · Map)은 셀에 [object Object] 로 나오므로 빼 둔다
    boolean cell = isEnum || show != Show.COUNT && TsGen.shape(t) != Shape.OTHER;
    return new Column(use && cell, path, described ? f.comment() : f.jsonName(), described, show, false,
                      KEY.matcher(f.jsonName()).matches(), group, codes);
  }

  private static Show show(Field f, JType t) {
    String name = f.jsonName();
    return switch (TsGen.shape(t)) {
      case NUMBER -> f.asString() || PLAIN_NUMBER.matcher(name).matches() ? Show.TEXT : Show.NUMBER;
      case BOOLEAN -> Show.CHECK;
      case LIST -> Show.COUNT;
      case DATE -> TIMES.contains(t.simple()) ? Show.TEXT : DAYS.contains(t.simple()) || !t.simple().contains("Time") && TEXT_DATE.matcher(name).matches()
                   ? Show.DATE : Show.DATETIME;
      case OTHER -> Show.TEXT;
      case TEXT -> YN.matcher(name).matches() ? Show.YN
                   : TEXT_DATETIME.matcher(name).matches() ? Show.DATETIME
                   : TEXT_DATE.matcher(name).matches() ? Show.DATE : Show.TEXT;
    };
  }

  // ---- 컬럼 → 코드 ----

  /** 고른 컬럼으로 만든 코드. 넣을 컬럼이 없으면 "". path 는 응답에서 목록이 있는 자리(비우면 DEFAULT_PATH). */
  public static String code(List<Column> all, String path) {
    List<Column> columns = new ArrayList<>();
    for (Column c : all) if (c.use()) columns.add(c);
    if (columns.isEmpty()) return "";
    StringBuilder s = new StringBuilder();
    functions(s, columns);
    s.append("const columnDefs = [\n");
    // 같은 이름으로 묶은 컬럼은 첫 컬럼 자리에 모은다
    Map<String, List<Column>> groups = new LinkedHashMap<>();
    for (Column c : columns) groups.computeIfAbsent(c.group().isEmpty() ? "\0" + c.field() : c.group(), k -> new ArrayList<>()).add(c);
    for (List<Column> g : groups.values()) {
      String group = g.get(0).group();
      if (group.isEmpty()) {
        columnDef(s, g.get(0), INDENT);
        continue;
      }
      s.append(INDENT).append("{\n").append(INDENT.repeat(2)).append("headerName: ").append(quoted(group)).append(",\n")
          .append(INDENT.repeat(2)).append("children: [\n");
      for (Column c : g) columnDef(s, c, INDENT.repeat(3));
      s.append(INDENT.repeat(2)).append("],\n").append(INDENT).append("},\n");
    }
    s.append("];\n\n");
    s.append("const gridOptions = {\n  defaultColDef: { flex: 1, minWidth: 120 },\n};\n\n");
    s.append("// field 가 응답 JSON 의 이름과 같아 목록을 그대로 넣는다\n");
    s.append("const rowData = ").append(path.isBlank() ? DEFAULT_PATH : path.strip()).append(" ?? [];\n");
    return s.toString();
  }

  private static void functions(StringBuilder s, List<Column> columns) {
    Set<Show> used = new TreeSet<>();
    for (Column c : columns) used.add(c.show());
    if (used.contains(Show.CODE)) {
      s.append("const codeNames = {\n");
      for (Column c : columns) {
        if (c.show() != Show.CODE) continue;
        s.append(INDENT).append(key(c.field())).append(": {");
        if (c.codes().isEmpty()) {
          s.append("}, // { 코드: '이름' } 으로 채운다\n");
          continue;
        }
        s.append(" // 오른쪽을 화면에 보일 이름으로 바꾼다\n");
        for (String code : c.codes()) s.append(INDENT.repeat(2)).append(key(code)).append(": ").append(quoted(code)).append(",\n");
        s.append(INDENT).append("},\n");
      }
      s.append("};\n\n");
    }
    if (used.contains(Show.NUMBER)) {
      s.append("""
          const formatNumber = (value) => {
            if (value == null || value === '') return '';
            const number = Number(value);
            return Number.isNaN(number) ? String(value) : number.toLocaleString('ko-KR', { maximumFractionDigits: 20 });
          };

          """);
    }
    if (used.contains(Show.DATE) || used.contains(Show.DATETIME)) {
      s.append("""
          // 20261222 · 20261222093000 · 2026-12-22T09:30:00 은 글자만 다듬고, 밀리초와 Z · +09:00 이 붙은 시각은 PC 시간대로 바꾼다
          const formatDateTime = (value) => {
            if (value == null || value === '') return '';
            const text = String(value);
            const digits = text.match(/^(\\d{4})(\\d{2})(\\d{2})(?:(\\d{2})(\\d{2})\\d{2})?$/);
            if (digits) {
              const day = digits.slice(1, 4).join('-');
              return digits[4] ? day + ' ' + digits[4] + ':' + digits[5] : day;
            }
            if (typeof value !== 'number' && !/T.*(Z|[+-]\\d{2}:?\\d{2})$/.test(text)) {
              return /^\\d{4}-\\d{2}-\\d{2}/.test(text) ? text.slice(0, 16).replace('T', ' ') : text;
            }
            const date = new Date(value);
            if (Number.isNaN(date.getTime())) return text;
            const two = (number) => String(number).padStart(2, '0');
            return date.getFullYear() + '-' + two(date.getMonth() + 1) + '-' + two(date.getDate()) + ' ' + two(date.getHours()) + ':' + two(date.getMinutes());
          };

          """);
    }
    if (used.contains(Show.DATE)) {
      s.append("""
          const formatDate = (value) => {
            const text = formatDateTime(value);
            return /^\\d{4}-\\d{2}-\\d{2} /.test(text) ? text.slice(0, 10) : text;
          };

          """);
    }
  }

  private static void columnDef(StringBuilder s, Column c, String indent) {
    List<String> p = new ArrayList<>();
    p.add((c.show() == Show.COUNT ? "colId: " : "field: ") + quoted(c.field()));
    p.add("headerName: " + quoted(c.header()));
    if (c.hide()) p.add("hide: true");
    boolean edit = c.edit();
    switch (c.show()) {
      case TEXT -> { }
      case NUMBER -> {
        p.add("type: 'rightAligned'");
        p.add("valueFormatter: (params) => formatNumber(params.value)");
        if (edit) p.add("cellEditor: 'agNumberCellEditor'");
      }
      case DATE -> {
        p.add("valueFormatter: (params) => formatDate(params.value)");
        if (edit) p.add("cellEditor: 'agDateStringCellEditor'");
      }
      case DATETIME -> p.add("valueFormatter: (params) => formatDateTime(params.value)");
      case CHECK -> p.add("cellDataType: 'boolean'");
      case YN -> {
        p.add("cellDataType: 'boolean'");
        p.add("valueGetter: (params) => " + value(c.field()) + " === 'Y'");
        if (edit) {
          int dot = c.field().lastIndexOf('.');
          String guard = dot < 0 ? "" : indent + INDENT.repeat(2) + "if (!" + value(c.field().substring(0, dot)) + ") return false;\n";
          p.add("valueSetter: (params) => {\n" + guard + indent + INDENT.repeat(2) + "params.data" + path(c.field(), false) + " = params.newValue ? 'Y' : 'N';\n"
                + indent + INDENT.repeat(2) + "return true;\n" + indent + INDENT + "}");
        }
      }
      case CODE -> {
        String names = "codeNames" + (IDENT.matcher(c.field()).matches() ? "." + c.field() : "[" + quoted(c.field()) + "]");
        p.add("valueFormatter: (params) => " + names + "[params.value] ?? params.value");
        if (edit) {
          p.add("cellEditor: 'agSelectCellEditor'");
          p.add("cellEditorParams: { values: Object.keys(" + names + ") }");
        }
      }
      case COUNT -> {
        p.add("type: 'rightAligned'");
        p.add("valueGetter: (params) => " + value(c.field()) + "?.length ?? 0");
        edit = false;
      }
    }
    if (edit) p.add("editable: true");
    if (p.size() == 2) {
      s.append(indent).append("{ ").append(String.join(", ", p)).append(" },\n");
      return;
    }
    s.append(indent).append("{\n");
    for (String x : p) s.append(indent).append(INDENT).append(x).append(",\n");
    s.append(indent).append("},\n");
  }

  private static String value(String field) { return "params.data" + path(field, true); }

  /** vendor.name → ?.vendor?.name(optional) · .vendor.name. 이름에 하이픈 같은 글자가 있으면 ['…'] 로 쓴다. */
  private static String path(String field, boolean optional) {
    StringBuilder s = new StringBuilder();
    for (String part : field.split("\\.")) {
      boolean plain = IDENT.matcher(part).matches();
      s.append(optional ? "?." : plain ? "." : "").append(plain ? part : "[" + quoted(part) + "]");
    }
    return s.toString();
  }

  private static String key(String name) { return IDENT.matcher(name).matches() ? name : quoted(name); }

  private static String quoted(String text) {
    return "'" + text.replace("\\", "\\\\").replace("'", "\\'").replace("\n", " ") + "'";
  }
}
