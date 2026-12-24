package ei.db.plsql;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.HashSet;
import java.util.Locale;

/**
 * PL/SQL 작업대 예제를 실제 Oracle 에서 돌려 결과(@out)를 예제 파일에 써 넣는다. 예제마다 스키마를 비우고 setup.sql 부터 다시 한다.
 * 쓰는 법은 kit/ei-db/plsqlbench-verify/README.md. 스키마의 객체를 모두 지우므로 시험용 사용자로만 돌린다.
 * 인자: 예제 txt 경로 [제목에 들어간 글]. 환경값: PLSQL_URL · PLSQL_USER · PLSQL_PASSWORD, 자바 예제는 PLSQL_JAVA_CP(Spring · MyBatis · 드라이버 jar).
 * 코드가 안 바뀐 예제는 건너뛴다(PLSQL_ALL=1 이면 모두 다시). 에러가 나면 안 되는 예제에서 에러가 나면 끝에 모아 알리고 실패로 끝난다.
 */
public class PlsqlBenchVerify {
  private static final String TEST_USER_PREFIX = "BENCH";
  private static final String CLEAN = """
      BEGIN
        FOR j IN (SELECT JOB_NAME FROM USER_SCHEDULER_JOBS) LOOP
          DBMS_SCHEDULER.DROP_JOB(j.JOB_NAME, TRUE);
        END LOOP;
        FOR r IN (SELECT OBJECT_TYPE, OBJECT_NAME FROM USER_OBJECTS
                   WHERE OBJECT_TYPE IN ('PROCEDURE', 'FUNCTION', 'PACKAGE', 'TYPE', 'VIEW', 'MATERIALIZED VIEW', 'SEQUENCE', 'SYNONYM', 'TABLE')
                     AND OBJECT_NAME NOT LIKE 'SYS\\_%' ESCAPE '\\'
                   ORDER BY DECODE(OBJECT_TYPE, 'MATERIALIZED VIEW', 0, 'TABLE', 1, 'TYPE', 3, 2)) LOOP
          BEGIN
            EXECUTE IMMEDIATE 'DROP ' || r.OBJECT_TYPE || ' "' || r.OBJECT_NAME || '"'
              || CASE r.OBJECT_TYPE WHEN 'TABLE' THEN ' CASCADE CONSTRAINTS PURGE' WHEN 'TYPE' THEN ' FORCE' END;
          EXCEPTION
            WHEN OTHERS THEN IF SQLCODE NOT IN (-942, -4043, -2289, -12003) THEN RAISE; END IF;
          END;
        END LOOP;
      END;""";

  private static Connection connect() throws SQLException {
    Connection c = DriverManager.getConnection(System.getenv("PLSQL_URL"), System.getenv("PLSQL_USER"), System.getenv("PLSQL_PASSWORD"));
    if (!c.getMetaData().getUserName().startsWith(TEST_USER_PREFIX)) throw new IllegalStateException("시험용 사용자(BENCH…)로만 돌립니다");
    c.setAutoCommit(false);
    return c;
  }

  public static void main(String[] args) throws Exception {
    Locale.setDefault(Locale.KOREA);
    Path file = Path.of(args[0]);
    String only = args.length > 1 ? args[1] : "";
    boolean all = System.getenv("PLSQL_ALL") != null;
    String text = Files.readString(file, StandardCharsets.UTF_8);
    List<PlsqlExamples.Example> examples = PlsqlExamples.parse(text, file.getFileName().toString());
    List<String> bad = new ArrayList<>();
    int ran = 0;
    for (PlsqlExamples.Example e : examples) {
      if (!e.title().contains(only) || !all && only.isEmpty() && e.outHash().equals(e.hash())) continue;
      List<String> problems = new ArrayList<>();
      String out;
      try {
        // 에러 글의 시험용 스키마 이름은 뗀다.
        out = run(e, problems).replaceAll("\"" + TEST_USER_PREFIX + "\\d+\"\\.|\\b" + TEST_USER_PREFIX + "\\d+\\.", "");
      } catch (Exception x) {
        out = PlsqlRun.error(x);
        problems.add("실행 못 함: " + x);
      }
      ran++;
      if (!only.isEmpty() || !problems.isEmpty()) System.out.println("=== " + e.title() + "\n" + out);
      if (!problems.isEmpty()) {
        bad.add(e.title() + "  →  " + problems);
        continue;
      }
      text = withOut(text, e, out);
    }
    Files.writeString(file, text, StandardCharsets.UTF_8);
    System.out.println(file.getFileName() + ": 예제 " + examples.size() + "개, 돌림 " + ran + "개, 문제 " + bad.size() + "개");
    for (String b : bad) System.out.println("  - " + b);
    if (!bad.isEmpty()) System.exit(1);
  }

  static String run(PlsqlExamples.Example e, List<String> problems) throws Exception {
    try (Connection c = connect()) {
      try (Statement st = c.createStatement()) {
        st.execute(CLEAN);
      }
      for (PlsqlRun.Stmt s : PlsqlRun.split(PlsqlExamples.setup())) step(c, s, new ArrayList<>());
      PlsqlRun.enableOutput(c);
      String first = once(c, e, problems);
      if (!e.sql()) {
        c.commit();
        return java(e, c).strip();
      }
      c.rollback();
      // 창에서 「실행」 을 두 번 이어 누른 것과 같게 한 번 더. 결과가 달라지면 안 된다.
      List<PlsqlRun.Stmt> stmts = new ArrayList<>();
      Set<PlsqlRun.Unit> units = new HashSet<>();
      for (PlsqlRun.Part p : PlsqlRun.parts(e, e.code(), e.second())) stmts.addAll(p.stmts());
      for (PlsqlRun.Stmt s : stmts) if (PlsqlRun.unit(s.text()) != null) units.add(PlsqlRun.unit(s.text()));
      PlsqlRun.resetTables(c);
      PlsqlRun.dropTypes(c, stmts, units);
      List<String> again = new ArrayList<>();
      String second = once(c, e, again);
      c.rollback();
      if (problems.isEmpty() && !again.isEmpty()) problems.add("두 번째 실행에서 에러가 났습니다\n" + second);
      else if (!first.equals(second)) System.out.println("  두 번째 결과가 다릅니다: " + e.title() + "\n" + second);
      return first;
    }
  }

  /** 예제의 모든 구역을 한 번 돌린 결과 글. */
  private static String once(Connection c, PlsqlExamples.Example e, List<String> problems) throws SQLException {
    StringBuilder out = new StringBuilder();
    for (PlsqlRun.Part p : PlsqlRun.parts(e, e.code(), e.second())) {
      List<String> lines = new ArrayList<>();
      if (!p.title().isEmpty()) lines.add(p.title());
      boolean failed = false;
      for (PlsqlRun.Stmt s : p.stmts()) {
        if (!step(c, s, lines)) {
          failed = true;
          break;
        }
      }
      if (failed != p.fails()) problems.add(p.fails() ? "틀린 코드인데 에러가 없습니다" : "에러가 났습니다");
      for (String l : lines) out.append(l.stripTrailing()).append('\n');
    }
    return out.toString().strip();
  }

  /** 한 문장을 돌려 결과 글을 lines 에 더한다. 실행 · 컴파일 에러면 false. */
  private static boolean step(Connection c, PlsqlRun.Stmt s, List<String> lines) throws SQLException {
    String text = ei.db.SqlGuard.trimStatement(s.text());
    try (Statement st = c.createStatement()) {
      st.setQueryTimeout(60);
      boolean query = st.execute(text);
      List<String> cols = new ArrayList<>();
      List<List<Object>> rows = new ArrayList<>();
      if (query) {
        try (ResultSet rs = st.getResultSet()) {
          ResultSetMetaData md = rs.getMetaData();
          for (int i = 1; i <= md.getColumnCount(); i++) cols.add(md.getColumnLabel(i));
          while (rs.next()) {
            List<Object> row = new ArrayList<>();
            for (int i = 1; i <= cols.size(); i++) {
              Object v = rs.getObject(i);
              row.add(v instanceof java.sql.Clob b ? b.getSubString(1, (int) b.length()) : v);
            }
            rows.add(row);
          }
        }
      }
      List<String> after = PlsqlRun.after(c, s, cols, rows, query ? -1 : st.getUpdateCount());
      lines.addAll(after);
      return after.stream().noneMatch(l -> l.endsWith(PlsqlRun.COMPILE_FAILED));
    } catch (SQLException x) {
      lines.addAll(PlsqlRun.output(c));
      lines.add(PlsqlRun.error(x));
      return false;
    }
  }

  /** 자바 · 매퍼 예제: 코드를 클래스로 감싸 컴파일하고 @test 를 돌려 화면에 찍힌 글을 결과로 쓴다. */
  private static String java(PlsqlExamples.Example e, Connection conn) throws Exception {
    if (e.test().isBlank()) throw new IllegalStateException("자바 · 매퍼 예제에는 @test 가 있어야 합니다");
    StringBuilder imports = new StringBuilder(), body = new StringBuilder();
    for (String line : (e.lang().equals("java") ? e.code() : "").split("\n")) (line.startsWith("import ") ? imports : body).append(line).append('\n');
    String src = "import java.sql.*;\nimport java.util.*;\nimport javax.sql.DataSource;\n" + imports + """
        public class Verify {
          static final String XML = %s;
        %s
          org.apache.ibatis.session.SqlSession mybatis(DataSource ds, String xml, Class<?>... mappers) {
            var cfg = new org.apache.ibatis.session.Configuration(new org.apache.ibatis.mapping.Environment("t", new org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory(), ds));
            cfg.setMapUnderscoreToCamelCase(true);
            if (xml != null) {
              String ns = mappers.length > 0 ? mappers[0].getName() : "test";
              String doc = "<?xml version=\\"1.0\\" encoding=\\"UTF-8\\"?><!DOCTYPE mapper PUBLIC \\"-//mybatis.org//DTD Mapper 3.0//EN\\" \\"https://mybatis.org/dtd/mybatis-3-mapper.dtd\\"><mapper namespace=\\"" + ns + "\\">" + xml + "</mapper>";
              new org.apache.ibatis.builder.xml.XMLMapperBuilder(new java.io.ByteArrayInputStream(doc.getBytes(java.nio.charset.StandardCharsets.UTF_8)), cfg, "test.xml", cfg.getSqlFragments()).parse();
            }
            for (Class<?> m : mappers) if (!cfg.hasMapper(m)) cfg.addMapper(m);
            return new org.apache.ibatis.session.defaults.DefaultSqlSessionFactory(cfg).openSession(true);
          }
          public void test(Connection conn, DataSource dataSource) throws Exception {
        %s
          }
        }
        """.formatted(quoted(e.lang().equals("xml") ? e.code() : ""), body, e.test());
    Path dir = Files.createTempDirectory("plsqlverify");
    Path source = dir.resolve("Verify.java");
    Files.writeString(source, src);
    String cp = System.getenv("PLSQL_JAVA_CP");
    JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
    ByteArrayOutputStream err = new ByteArrayOutputStream();
    if (javac.run(null, err, err, "-encoding", "UTF-8", "-parameters", "-proc:none", "-cp", cp, "-d", dir.toString(), source.toString()) != 0) {
      throw new IllegalStateException("컴파일 에러\n" + err.toString(StandardCharsets.UTF_8));
    }
    List<URL> urls = new ArrayList<>(List.of(dir.toUri().toURL()));
    for (String j : cp.split(java.io.File.pathSeparator)) urls.add(Path.of(j).toUri().toURL());
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    PrintStream old = System.out;
    ClassLoader context = Thread.currentThread().getContextClassLoader();
    try (URLClassLoader loader = new URLClassLoader(urls.toArray(new URL[0]), PlsqlBenchVerify.class.getClassLoader())) {
      Thread.currentThread().setContextClassLoader(loader);
      Class<?> ods = loader.loadClass("oracle.jdbc.pool.OracleDataSource");
      Object ds = ods.getConstructor().newInstance();
      ods.getMethod("setURL", String.class).invoke(ds, System.getenv("PLSQL_URL"));
      ods.getMethod("setUser", String.class).invoke(ds, System.getenv("PLSQL_USER"));
      ods.getMethod("setPassword", String.class).invoke(ds, System.getenv("PLSQL_PASSWORD"));
      Class<?> v = loader.loadClass("Verify");
      System.setOut(new PrintStream(bytes, true, StandardCharsets.UTF_8));
      try (Connection own = ((javax.sql.DataSource) ds).getConnection()) {
        v.getMethod("test", Connection.class, javax.sql.DataSource.class).invoke(v.getConstructor().newInstance(), own, ds);
      }
    } catch (InvocationTargetException x) {
      throw x.getCause() instanceof Exception real ? real : x;
    } finally {
      System.setOut(old);
      Thread.currentThread().setContextClassLoader(context);
    }
    return bytes.toString(StandardCharsets.UTF_8);
  }

  private static String quoted(String s) {
    return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\"";
  }

  /** 예제 파일 글에서 그 예제의 @out 구역을 바꾸거나 새로 넣는다. */
  static String withOut(String text, PlsqlExamples.Example e, String out) {
    List<String> lines = new ArrayList<>(List.of(text.split("\\R", -1)));
    int start = -1;
    String group = "";
    for (int i = 0; i < lines.size() && start < 0; i++) {
      if (lines.get(i).startsWith("## ")) group = lines.get(i).substring(3).strip();
      if (group.equals(e.group()) && lines.get(i).startsWith("### " + e.title() + " |")) start = i;
    }
    if (start < 0) throw new IllegalStateException("제목 줄을 못 찾았습니다(「### 제목 | 설명」): " + e.title());
    int end = start + 1;
    while (end < lines.size() && !lines.get(end).startsWith("### ") && !lines.get(end).startsWith("## ")) end++;
    int at = start + 1;
    while (at < end && !lines.get(at).startsWith(PlsqlExamples.OUT)) at++;
    while (at > start && lines.get(at - 1).isBlank()) at--;
    List<String> body = new ArrayList<>(List.of(PlsqlExamples.OUT + e.hash()));
    if (!out.isBlank()) body.addAll(List.of(out.split("\\R")));
    body.add("");
    lines.subList(at, end).clear();
    lines.addAll(at, body);
    return String.join("\n", lines);
  }
}
