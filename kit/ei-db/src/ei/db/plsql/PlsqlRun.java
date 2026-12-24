package ei.db.plsql;

import ei.db.SqlGuard;
import ei.db.console.SqlSplitter;

import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * PL/SQL 작업대의 실행 결과 글: DBMS_OUTPUT 내용 · 컴파일 에러 줄 · 조회 결과. IntelliJ 없이 JDBC 만 쓴다.
 * 창(PlsqlBenchDialog)과 점검(PlsqlBenchVerify)이 같은 글을 만든다. 화면 스레드에서 부르지 않는다.
 */
public final class PlsqlRun {
  private PlsqlRun() {}

  /** 실행할 문장과 그 문장이 시작하는 에디터 줄(1부터). */
  public record Stmt(String text, int line) {}

  /** CREATE 로 만드는 PL/SQL 단위. owner 는 적지 않았으면 빈 문자열. 이름은 데이터 사전에 저장되는 대소문자. */
  public record Unit(String type, String owner, String name, boolean replace) {
    public String label() { return type + " " + (owner.isEmpty() ? "" : owner + ".") + name; }
  }

  /** 예제에서 차례로 돌릴 한 구역. title 은 결과에 먼저 적는 줄(없으면 빈 문자열), fails 는 에러가 나야 하는 구역. */
  public record Part(String title, List<Stmt> stmts, boolean second, boolean fails) {}

  /** 컴파일 에러가 난 단위 줄의 끝 글. */
  static final String COMPILE_FAILED = " 컴파일 에러";
  public static final String FIXED = "고친 코드";

  /** code · second 는 에디터에 지금 있는 글. 틀린 코드는 에러를 먼저 보고 고친 코드를 돌린다. 자바 · 매퍼 코드는 돌리지 않는다. */
  public static List<Part> parts(PlsqlExamples.Example e, String code, String second) {
    List<Part> out = new ArrayList<>();
    boolean wrong = e.kind() == PlsqlExamples.Second.WRONG;
    if (e.kind() == PlsqlExamples.Second.PROC) out.add(new Part("", split(second), true, false));
    if (wrong) out.add(new Part("[" + e.kind().label + "]", split(second), true, true));
    if (e.sql()) out.add(new Part(wrong ? "[" + FIXED + "]" : "", split(code), false, false));
    if (e.kind() == PlsqlExamples.Second.CALL) out.add(new Part("", split(second), true, false));
    return out;
  }

  private static final String IDENT = "(\"[^\"]+\"|[\\p{L}][\\p{L}\\d_$#]*)";
  private static final Pattern UNIT = Pattern.compile(
      "^CREATE\\s+(OR\\s+REPLACE\\s+)?(?:(?:NON)?EDITIONABLE\\s+)?(PACKAGE\\s+BODY|TYPE\\s+BODY|PROCEDURE|FUNCTION|PACKAGE|TRIGGER|TYPE)\\s+(?:"
          + IDENT + "\\s*\\.\\s*)?" + IDENT, Pattern.CASE_INSENSITIVE);
  /** DBMS_OUTPUT 에서 읽는 줄 수 한도. 남은 줄은 버린다. */
  static final int MAX_LINES = 2_000;
  /** 조회 결과를 글로 보일 행 수. */
  static final int MAX_ROWS = 100;
  private static final int NO_MORE_LINES = 1;
  private static final String COLUMN_GAP = "  ";
  /** 새 드라이버가 에러 글 끝에 붙이는 도움말 주소 줄. */
  private static final Pattern HELP_LINK = Pattern.compile("\\R+https://docs\\.oracle\\.com/\\S*\\s*$");

  /** 시각이 없는 날짜 끝의 00:00:00.0, 소수 초가 없는 시각 끝의 .0. */
  private static final Pattern MIDNIGHT = Pattern.compile("( 00:00:00)?\\.0$");

  private static final String OUTPUT_ON = "BEGIN DBMS_OUTPUT.ENABLE(NULL); END;";
  private static final String GET_LINE = "BEGIN DBMS_OUTPUT.GET_LINE(?, ?); END;";
  /** 바인드: 1 = 소유자(비면 지금 스키마), 2 = 이름, 3 = 타입. 경고(PLW)는 뺀다. */
  private static final String ERRORS = """
      SELECT
             e.LINE
           , e.TEXT
        FROM ALL_ERRORS e
       WHERE e.OWNER = NVL(?, SYS_CONTEXT('USERENV', 'CURRENT_SCHEMA'))
         AND e.NAME = ?
         AND e.TYPE = ?
         AND e.ATTRIBUTE = 'ERROR'
       ORDER BY e.SEQUENCE""";
  /** 바인드: 1 = 소유자(비면 지금 스키마), 2 = 이름, 3 = 타입. */
  private static final String EXISTS = """
      SELECT
             1
        FROM ALL_OBJECTS o
       WHERE o.OWNER = NVL(?, SYS_CONTEXT('USERENV', 'CURRENT_SCHEMA'))
         AND o.OBJECT_NAME = ?
         AND o.OBJECT_TYPE = ?""";

  private static final String HAS_TABLE = """
      SELECT
             1
        FROM ALL_TABLES t
       WHERE t.OWNER = SYS_CONTEXT('USERENV', 'CURRENT_SCHEMA')
         AND t.TABLE_NAME = ?""";

  /** 예제 테이블이 모두 있을 때만 처음 데이터로 다시 만든다. DDL 이라 그 접속의 커밋하지 않은 변경이 커밋된다. */
  public static void resetTables(Connection conn) throws SQLException {
    for (String t : PlsqlNames.tables()) {
      try (PreparedStatement ps = conn.prepareStatement(HAS_TABLE)) {
        ps.setString(1, t);
        try (ResultSet rs = ps.executeQuery()) {
          if (!rs.next()) return;
        }
      }
    }
    try (Statement st = conn.createStatement()) {
      for (Stmt s : split(PlsqlExamples.setup())) st.execute(SqlGuard.trimStatement(s.text()));
    }
  }

  /** 예제를 다시 돌리기 전에 이 창에서 만든 타입을 지운다. 다른 타입이 쓰고 있으면 OR REPLACE 가 ORA-02303 으로 막힌다. */
  public static void dropTypes(Connection conn, List<Stmt> stmts, Set<Unit> mine) throws SQLException {
    for (Stmt s : stmts) {
      Unit u = unit(s.text());
      if (u == null || !u.type().equals("TYPE") || !mine.contains(u)) continue;
      try (Statement st = conn.createStatement()) {
        st.execute(dropIfExists(u));
      }
    }
  }

  /** 콘솔과 같은 규칙(; · / 줄)으로 나눈다. */
  public static List<Stmt> split(String text) {
    List<Stmt> out = new ArrayList<>();
    for (SqlSplitter.Stmt s : SqlSplitter.split(text)) {
      int line = 1;
      for (int i = 0; i < s.start(); i++) if (text.charAt(i) == '\n') line++;
      out.add(new Stmt(s.text(), line));
    }
    return out;
  }

  /** PL/SQL 단위를 만드는 문장이 아니면 null. */
  public static Unit unit(String sql) {
    Matcher m = UNIT.matcher(sql.strip());
    if (!m.find()) return null;
    return new Unit(m.group(2).toUpperCase(Locale.ROOT).replaceAll("\\s+", " "), m.group(3) == null ? "" : stored(m.group(3)), stored(m.group(4)),
                    m.group(1) != null);
  }

  private static String stored(String ident) {
    return ident.startsWith("\"") ? ident.substring(1, ident.length() - 1) : ident.toUpperCase(Locale.ROOT);
  }

  public static boolean compileFailed(List<String> after) {
    for (String l : after) if (l.endsWith(COMPILE_FAILED)) return true;
    return false;
  }

  /** 없으면(ORA-04043 · ORA-04080) 그냥 지나가는 DROP 블록. */
  public static String dropIfExists(Unit u) {
    String name = (u.owner().isEmpty() ? "" : "\"" + u.owner() + "\".") + "\"" + u.name() + "\"";
    return """
        BEGIN
          EXECUTE IMMEDIATE 'DROP %s %s%s';
        EXCEPTION
          WHEN OTHERS THEN
            IF SQLCODE NOT IN (-4043, -4080) THEN RAISE; END IF;
        END;""".formatted(u.type(), name, u.type().equals("TYPE") ? " FORCE" : "");
  }

  public static void enableOutput(Connection conn) throws SQLException {
    try (Statement st = conn.createStatement()) {
      st.execute(OUTPUT_ON);
    }
  }

  /** 이미 있는 PL/SQL 단위를 OR REPLACE 로 덮어쓰는지. */
  public static boolean replacesExisting(Connection conn, Unit u) throws SQLException {
    if (!u.replace()) return false;
    try (PreparedStatement ps = conn.prepareStatement(EXISTS)) {
      bind(ps, u);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next();
      }
    }
  }

  /** 문장 하나가 끝난 뒤의 결과 글: DBMS_OUTPUT 내용, 그다음 문장 종류에 맞는 한 줄(컴파일 결과 · 조회 결과 · 건수). cols 가 비면 조회가 아니다. */
  public static List<String> after(Connection conn, Stmt stmt, List<String> cols, List<List<Object>> rows, int updateCount) throws SQLException {
    List<String> out = output(conn);
    Unit u = unit(stmt.text());
    if (u != null) {
      List<String> errors = compileErrors(conn, u, stmt.line());
      out.add(u.label() + (errors.isEmpty() ? " 컴파일 완료" : COMPILE_FAILED));
      out.addAll(errors);
    } else if (!cols.isEmpty()) {
      out.addAll(table(cols, rows));
    } else {
      String word = stmt.text().strip().split("[\\s(;]+", 2)[0].toUpperCase(Locale.ROOT);
      switch (word) {
        case "INSERT", "UPDATE", "DELETE", "MERGE" -> out.add(word + " " + Math.max(updateCount, 0) + "건");
        case "BEGIN", "DECLARE" -> { }
        default -> out.add(word + " 완료");
      }
    }
    return out;
  }

  /** 버퍼에 쌓인 DBMS_OUTPUT 줄을 꺼낸다. 꺼낸 줄은 버퍼에서 없어진다. */
  public static List<String> output(Connection conn) throws SQLException {
    List<String> out = new ArrayList<>();
    try (CallableStatement cs = conn.prepareCall(GET_LINE)) {
      cs.registerOutParameter(1, Types.VARCHAR);
      cs.registerOutParameter(2, Types.INTEGER);
      while (true) {
        cs.execute();
        if (cs.getInt(2) == NO_MORE_LINES) return out;
        if (out.size() == MAX_LINES) {
          out.add("… 출력이 " + MAX_LINES + "줄을 넘어 나머지는 버렸습니다");
          clear(conn);
          return out;
        }
        String line = cs.getString(1);
        out.add(line == null ? "" : line);
      }
    }
  }

  private static void clear(Connection conn) throws SQLException {
    try (Statement st = conn.createStatement()) {
      st.execute("BEGIN DBMS_OUTPUT.DISABLE; DBMS_OUTPUT.ENABLE(NULL); END;");
    }
  }

  private static List<String> compileErrors(Connection conn, Unit u, int startLine) throws SQLException {
    List<String> out = new ArrayList<>();
    try (PreparedStatement ps = conn.prepareStatement(ERRORS)) {
      bind(ps, u);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) out.add("  " + (startLine + Math.max(rs.getInt(1), 1) - 1) + "행: " + rs.getString(2).strip());
      }
    }
    return out;
  }

  private static void bind(PreparedStatement ps, Unit u) throws SQLException {
    ps.setString(1, u.owner());
    ps.setString(2, u.name());
    ps.setString(3, u.type());
  }

  /** 드라이버가 붙인 도움말 주소를 뗀 에러 글. */
  public static String error(Throwable e) {
    String m = e.getMessage() == null ? e.toString() : e.getMessage();
    return HELP_LINK.matcher(m).replaceFirst("").strip();
  }

  /** 조회 결과를 칸을 맞춘 글로. 한글은 두 칸으로 센다. */
  static List<String> table(List<String> cols, List<List<Object>> rows) {
    List<List<String>> all = new ArrayList<>();
    all.add(cols);
    int shown = Math.min(rows.size(), MAX_ROWS);
    for (int r = 0; r < shown; r++) {
      List<String> cells = new ArrayList<>();
      for (Object v : rows.get(r)) cells.add(cell(v));
      all.add(cells);
    }
    int[] widths = new int[cols.size()];
    for (List<String> row : all) {
      for (int i = 0; i < widths.length; i++) widths[i] = Math.max(widths[i], width(row.get(i)));
    }
    List<String> out = new ArrayList<>();
    for (List<String> row : all) {
      StringBuilder b = new StringBuilder();
      for (int i = 0; i < widths.length; i++) {
        b.append(row.get(i)).append(" ".repeat(widths[i] - width(row.get(i)))).append(COLUMN_GAP);
      }
      out.add(b.toString().stripTrailing());
    }
    out.add(rows.size() > shown ? "(" + rows.size() + "건 중 앞 " + shown + "건)" : "(" + rows.size() + "건)");
    return out;
  }

  private static String cell(Object v) {
    if (v == null) return "(null)";
    String s = String.valueOf(v).replaceAll("\\R", " ");
    return v instanceof Timestamp ? MIDNIGHT.matcher(s).replaceFirst("") : s;
  }

  private static int width(String s) {
    int w = 0;
    for (int i = 0; i < s.length(); i++) w += s.charAt(i) >= '\u1100' ? 2 : 1;
    return w;
  }
}
