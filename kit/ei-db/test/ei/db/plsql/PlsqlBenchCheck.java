package ei.db.plsql;

import ei.db.DbKind;
import ei.db.SqlGuard;
import ei.db.bench.SqlLint;
import ei.db.console.SqlParams;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * PL/SQL 작업대 자체 점검: java -cp … ei.db.plsql.PlsqlBenchCheck
 * 예제 형식 · 이름 겹침 · 결과(@out)가 지금 코드의 것인지 · 19c 에 없는 문법 · 예제 테이블만 건드리는지, 문장 나누기 · 이름 바꾸기 · 결과 글.
 * Oracle 에서 실제로 돌리는 것은 PlsqlBenchVerify(kit/ei-db/plsqlbench-verify).
 */
public class PlsqlBenchCheck {
  static void eq(Object a, Object b) { if (!Objects.equals(a, b)) throw new AssertionError("\n" + a + "\n!=\n" + b); }

  private static final int MIN_EXAMPLES = 390;
  /** Oracle 19c 에 없거나 우리 SQL 모양이 아닌 것. */
  private static final Map<String, Pattern> BANNED = Map.of(
      "ANSI JOIN", Pattern.compile("\\b(INNER|LEFT|RIGHT|FULL|CROSS)\\s+(OUTER\\s+)?JOIN\\b"),
      "IF [NOT] EXISTS (23ai)", Pattern.compile("\\b(CREATE|DROP|ALTER)\\s+\\w+(\\s+\\w+)?\\s+IF\\s+(NOT\\s+)?EXISTS\\b"),
      "FOR 의 VALUES OF · PAIRS OF (21c)", Pattern.compile("\\bFOR\\s+[^;]*?\\bIN\\s+(VALUES|PAIRS|INDICES)\\s+OF\\b"),
      "FOR 의 BY · WHILE (21c)", Pattern.compile("\\bFOR\\s+\\w+\\s+IN\\s+[^;()]*?\\.\\.[^;()]*?\\b(BY|WHILE|WHEN)\\b[^;()]*?\\bLOOP\\b"),
      "여러 행 VALUES (23ai)", Pattern.compile("\\bINSERT\\s+INTO\\s+\\w+\\s*(\\([^)]*\\)\\s*)?VALUES\\s*\\([^;]*?\\)\\s*,\\s*\\("));
  private static final Pattern TOUCHED = Pattern.compile(
      "\\b(?:INSERT\\s+INTO|DELETE\\s+(?:FROM\\s+)?|MERGE\\s+INTO|TRUNCATE\\s+TABLE|(?:CREATE|DROP|ALTER)\\s+TABLE|(?<!FOR )(?<!THEN )\\bUPDATE)\\s+([A-Z][\\w$#]*)");
  /** TOUCHED 가 잡지만 테이블이 아닌 것: MERGE 의 UPDATE SET, FORALL 뒤 등. */
  private static final Set<String> NOT_TABLE = Set.of("SET", "OF", "ON", "OR", "TABLE", "FROM", "WHERE", "INSERT", "UPDATE", "DELETE", "INTO");
  private static final Pattern TRANSLATED = Pattern.compile("매개변수|색인|시험 값|외래 키|병합|저장소");
  private static final Pattern CREATED_TABLE = Pattern.compile("\\bCREATE\\s+(?:GLOBAL\\s+TEMPORARY\\s+)?(?:TABLE|SEQUENCE|(?:OR\\s+REPLACE\\s+)?VIEW)\\s+([A-Z][\\w$#]*)");

  public static void main(String[] args) {
    run();
    names();
    examples();
    System.out.println("OK");
  }

  static void run() {
    List<PlsqlRun.Stmt> s = PlsqlRun.split("CREATE OR REPLACE PROCEDURE PR_A IS\nBEGIN\n  NULL;\nEND;\n/\n\nBEGIN\n  PR_A;\nEND;\n/\nSELECT 1 FROM DUAL;\n");
    eq(s.stream().map(PlsqlRun.Stmt::line).toList(), List.of(1, 7, 11));
    eq(PlsqlRun.unit(s.get(0).text()), new PlsqlRun.Unit("PROCEDURE", "", "PR_A", true));
    eq(PlsqlRun.unit("create package  body scm.\"Pkg\" as"), new PlsqlRun.Unit("PACKAGE BODY", "SCM", "Pkg", false));
    eq(PlsqlRun.unit(s.get(1).text()), null);
    eq(PlsqlRun.unit("CREATE TABLE T (A NUMBER)"), null);
    eq(PlsqlRun.error(new RuntimeException("ORA-01403: 없음\n\nhttps://docs.oracle.com/error-help/db/ora-01403/")), "ORA-01403: 없음");
    eq(PlsqlRun.table(List.of("이름", "N"), List.of(Arrays.asList("홍길동", 1), Arrays.asList(null, java.sql.Timestamp.valueOf("2026-01-05 00:00:00")))),
       List.of("이름    N", "홍길동  1", "(null)  2026-01-05", "(2건)"));
    eq(PlsqlRun.dropIfExists(new PlsqlRun.Unit("PROCEDURE", "", "PR_A", true)).contains("'DROP PROCEDURE \"PR_A\"'"), true);
  }

  static void names() {
    eq(PlsqlNames.tables().size(), 13);
    PlsqlExamples.Example e = PlsqlExamples.parse("## g\n### t | d\nCREATE OR REPLACE PROCEDURE PR_A(P_ORDER_ID IN EX_ORDER.ORDER_ID%TYPE) IS\nBEGIN\n"
        + "  UPDATE EX_ORDER SET STATUS = 'X' WHERE ORDER_ID = P_ORDER_ID;\nEND;\n/\n@call\nBEGIN PR_A(1); END;\n/\n", "t").get(0);
    eq(PlsqlNames.of(e).stream().map(PlsqlNames.Name::name).toList(), List.of("EX_ORDER", "ORDER_ID", "STATUS", "PR_A"));
    eq(PlsqlNames.rename("P_ORDER_ID = ORDER_ID; 'ORDER_ID' EX_ORDER.ORDER_ID%TYPE", "ORDER_ID", "ORD_NO"), "P_ORDER_ID = ORD_NO; 'ORD_NO' EX_ORDER.ORD_NO%TYPE");
    eq(PlsqlNames.rename("EX_ORDER EX_ORDER_ITEM", "EX_ORDER", "SCM.TB_$O"), "SCM.TB_$O EX_ORDER_ITEM");
    eq(PlsqlNames.problem(PlsqlNames.Kind.TABLE, "EX_ORDER", "SCM.TB_ORDER", e.code()), null);
    for (String bad : new String[]{"1A", "A B", "A;", "A.B.C", "STATUS"}) {
      if (PlsqlNames.problem(PlsqlNames.Kind.TABLE, "EX_ORDER", bad, e.code()) == null) throw new AssertionError("받으면 안 되는 이름: " + bad);
    }
    if (PlsqlNames.problem(PlsqlNames.Kind.PROGRAM, "PR_A", "SCM.PR_B", e.code()) == null) throw new AssertionError("프로그램 이름에는 스키마를 못 붙인다(END 이름)");
  }

  static void examples() {
    List<PlsqlExamples.Example> all = PlsqlExamples.load();
    List<String> bad = new ArrayList<>();
    Set<String> titles = new HashSet<>();
    Map<String, Integer> groups = new TreeMap<>();
    for (PlsqlExamples.Example e : all) {
      groups.merge(e.group(), 1, Integer::sum);
      if (!titles.add(e.title())) bad.add(e.title() + ": 제목이 겹칩니다");
      if (e.desc().isBlank()) bad.add(e.title() + ": 설명이 없습니다");
      if (!e.outHash().equals(e.hash())) bad.add(e.title() + ": 코드를 고친 뒤 Oracle 에서 다시 돌리지 않았습니다(plsqlbench-verify)");
      if (!e.sql() && (e.kind() != PlsqlExamples.Second.PROC || e.test().isBlank())) bad.add(e.title() + ": 자바 · 매퍼 예제에는 @proc 와 @test 가 있어야 합니다");
      if (e.sql() && e.kind() == PlsqlExamples.Second.PROC) bad.add(e.title() + ": @proc 는 자바 · 매퍼 예제에만 씁니다");
      Matcher tr = TRANSLATED.matcher(e.title() + e.desc() + e.code() + e.second());
      if (tr.find()) bad.add(e.title() + ": 번역한 말 " + tr.group());
      if ((e.code() + e.second() + e.out()).contains("BENCH")) bad.add(e.title() + ": 시험용 스키마 이름이 남았습니다");
      for (PlsqlRun.Part p : PlsqlRun.parts(e, e.code(), e.second())) {
        for (PlsqlRun.Stmt s : p.stmts()) {
          String sql = SqlGuard.normalize(s.text());
          if (SqlGuard.hasSeveralStatements(s.text(), DbKind.ORACLE)) bad.add(e.title() + ": 창에서 실행할 수 없는 문장(여러 문장으로 봄)");
          if (!p.fails() && !SqlParams.find(s.text()).isEmpty()) bad.add(e.title() + ": 콘솔이 바인드 값을 묻는 자리가 있습니다 " + SqlParams.find(s.text()));
          if (!p.fails()) for (SqlLint.Issue issue : SqlLint.check(s.text())) bad.add(e.title() + ": 실행 전 점검에 걸립니다 " + issue.title());
          for (Map.Entry<String, Pattern> b : BANNED.entrySet()) {
            if (!p.fails() && b.getValue().matcher(sql).find()) bad.add(e.title() + ": " + b.getKey());
          }
          Matcher m = TOUCHED.matcher(sql);
          while (m.find()) {
            String t = m.group(1);
            if (!t.startsWith("EX_") && !NOT_TABLE.contains(t) && !t.startsWith("V_")) bad.add(e.title() + ": 예제 테이블이 아닌 것을 바꿉니다 " + t);
          }
          Matcher made = CREATED_TABLE.matcher(sql);
          while (made.find()) if (!made.group(1).startsWith("EX_TMP_")) bad.add(e.title() + ": 새로 만드는 이름은 EX_TMP_ 로 시작합니다 " + made.group(1));
        }
      }
      // 이름 바꾸기: 찾은 이름마다 바꾸면 옛 이름이 남지 않는다
      for (PlsqlNames.Name n : PlsqlNames.of(e)) {
        String text = e.code() + e.second();
        String why = PlsqlNames.problem(n.kind(), n.name(), "ZZ_MINE", text);
        if (why != null) bad.add(e.title() + ": 이름 바꾸기 " + why);
        else if (PlsqlNames.problem(n.kind(), n.name(), "ZZ_B", PlsqlNames.rename(text, n.name(), "ZZ_MINE")) == null) bad.add(e.title() + ": 옛 이름이 남습니다 " + n.name());
      }
    }
    System.out.println("예제 " + all.size() + "개 " + groups);
    if (all.size() < MIN_EXAMPLES) bad.add("예제가 " + MIN_EXAMPLES + "개보다 적습니다: " + all.size());
    if (!bad.isEmpty()) throw new AssertionError(bad.size() + "건\n" + String.join("\n", bad));
  }
}
