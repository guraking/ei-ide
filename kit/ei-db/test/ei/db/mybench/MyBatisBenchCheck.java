package ei.db.mybench;

import ei.db.DbKind;
import ei.db.mybatis.DynamicSql;
import ei.db.mybatis.MapperDoc;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * MyBatis 작업대 자체 점검: java -cp … ei.db.mybench.MyBatisBenchCheck [dump 폴더] [예제 파일 이름]
 * 값 읽기 · 탄 조건 · 경고를 확인하고, 예제마다 모든 케이스 × 보이는 DB 를 풀어 SQL 모양을 본다.
 * dump 폴더를 주면 DB 마다 「예제 번호 · 케이스 · 문장 종류 · 값을 넣은 SQL」 을 &lt;db&gt;.tsv 로 쓴다(세 DB 실제 실행용).
 */
public class MyBatisBenchCheck {
  static void eq(Object a, Object b) { if (!Objects.equals(a, b)) throw new AssertionError("\n" + a + "\n!=\n" + b); }
  static void ok(boolean v, String what) { if (!v) throw new AssertionError(what); }

  static final Function<String, MapperDoc> NONE = DynamicSql.NO_MAPPERS;
  static final Map<String, DbKind> KINDS = Map.of("oracle", DbKind.ORACLE, "postgresql", DbKind.POSTGRES, "mysql", DbKind.MYSQL);
  /** 풀린 SQL 에 남으면 안 되는 모양: 빈 WHERE 뒤 AND, 끝 쉼표, 빈 괄호 IN, 남은 #{ · ${ · 태그. */
  static final List<Pattern> BAD = List.of(
      Pattern.compile("(?i)\\bWHERE\\s+(AND|OR)\\b"),
      Pattern.compile("(?i),\\s*(FROM|WHERE|\\))\\b"),
      Pattern.compile("(?i),\\s*$"),
      Pattern.compile("(?i)\\bSET\\s*,"),
      Pattern.compile("(?i)\\bIN\\s*\\(\\s*\\)"),
      Pattern.compile("[#$]\\{"),
      Pattern.compile("</?(if|choose|when|otherwise|where|set|trim|foreach|bind|include)\\b"));

  static String sql(String xml, Map<String, String> texts) {
    BenchRun.Run first = BenchRun.run(xml, -1, Map.of(), null, NONE);
    List<String> errors = new ArrayList<>();
    BenchRun.Run r = BenchRun.run(xml, -1, BenchRun.values(texts, first.lists(), errors), null, NONE);
    ok(errors.isEmpty(), errors.toString());
    return r.inlined(null).replaceAll("\\s+", " ").trim();
  }

  public static void main(String[] args) throws Exception {
    // 값 읽기
    eq(BenchValues.parse("", false), null);
    eq(BenchValues.parse("null", false), null);
    eq(BenchValues.parse("''", false), "");
    eq(BenchValues.parse("A,B", true), List.of("A", "B"));
    eq(BenchValues.parse("[]", true), List.of());
    eq(BenchValues.parse("[1, 'x,y', true]", true), List.of(1L, "x,y", true));
    Object objs = BenchValues.parse("[{name: 홍길동, age: 30}, {\"name\": 'O''Neil', age: null}]", true);
    Map<String, Object> second = new LinkedHashMap<>();
    second.put("name", "O'Neil");
    second.put("age", null);
    eq(objs, List.of(Map.of("name", "홍길동", "age", 30L), second));
    eq(BenchValues.typeLabel(objs), "List (2개, 객체)");
    eq(BenchValues.parse("007", false), "007");
    try {
      BenchValues.parse("[1, 2", true);
      throw new AssertionError("닫히지 않은 [ 를 받았습니다");
    } catch (IllegalArgumentException expected) { }

    // if · where · foreach · 탄 조건
    String xml = """
        <select id="list">
          SELECT * FROM TB_USER
          <where>
            <if test="name != null and name != ''">AND USER_NM LIKE '%' || #{name} || '%'</if>
            <if test="ids != null and ids.size() > 0">AND USER_ID IN <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach></if>
          </where>
        </select>
        """;
    eq(sql(xml, Map.of()), "SELECT * FROM TB_USER");
    eq(sql(xml, Map.of("name", "홍", "ids", "1,2")), "SELECT * FROM TB_USER WHERE USER_NM LIKE '%' || '홍' || '%' AND USER_ID IN (1, 2)");
    eq(sql(xml, Map.of("ids", "[]")), "SELECT * FROM TB_USER");
    BenchRun.Run run = BenchRun.run(xml, -1, Map.of("ids", List.of(1L)), null, NONE);
    eq(run.names(), List.of("name", "ids"));
    eq(run.lists(), Set.of("ids"));
    eq(run.result().steps.size(), 3);
    eq(run.result().steps.get(0).taken(), false);
    eq(run.result().steps.get(2).tag(), "foreach");
    eq(run.result().steps.get(2).detail(), "1개");

    // 다건 INSERT: 객체 리스트
    eq(sql("""
        <insert id="ins">INSERT INTO TB_A (NM, AGE) VALUES
        <foreach collection="list" item="r" separator=",">(#{r.name}, #{r.age})</foreach></insert>
        """, Map.of("list", "[{name: A, age: 1}, {name: B, age: 2}]")), "INSERT INTO TB_A (NM, AGE) VALUES ('A', 1), ('B', 2)");

    // choose 는 when 을 차례로 보고, 탄 것을 남긴다
    BenchRun.Run choose = BenchRun.run("""
        <select id="s">SELECT 1 FROM DUAL <choose><when test="t == 'A'">WHERE 1=1</when><when test="t == 'BB'">WHERE 2=2</when>
        <otherwise>WHERE 3=3</otherwise></choose></select>""", -1, Map.of("t", "BB"), null, NONE);
    eq(choose.result().steps.size(), 2);
    eq(choose.result().steps.get(1).detail(), "선택");
    ok(choose.warnings().size() == 1 && choose.warnings().get(0).contains("NumberFormatException"), choose.warnings().toString());

    // 문장이 여럿이면 커서가 있는 문장, &lt;mapper&gt; 를 직접 써도 된다
    String two = "<select id=\"a\">SELECT 1</select>\n<select id=\"b\">SELECT 2</select>";
    eq(BenchRun.run(two, two.indexOf("SELECT 2"), Map.of(), null, NONE).statementId(), "b");
    eq(BenchRun.run(two, -1, Map.of(), null, NONE).statementId(), "a");
    eq(BenchRun.run("<mapper namespace=\"x\"><sql id=\"c\">C</sql><select id=\"q\">SELECT <include refid=\"c\"/></select></mapper>", 0,
                    Map.of(), null, NONE).result().sql, "SELECT C");
    try {
      BenchRun.run("SELECT 1", -1, Map.of(), null, NONE);
      throw new AssertionError("문장 없는 글을 받았습니다");
    } catch (IllegalArgumentException expected) { }
    ok(BenchRun.run("<select id=\"o\">SELECT * FROM T ORDER BY ${col}</select>", -1, Map.of("col", "NM"), null, NONE)
           .warnings().get(0).contains("인젝션"), "${} 경고");
    eq(BenchRun.run("<sql id=\"t\">SELECT * FROM ${tbl}</sql><select id=\"o\"><include refid=\"t\"><property name=\"tbl\" value=\"TB_USER\"/></include></select>",
                    -1, Map.of(), null, NONE).warnings(), List.of());

    // 예제 전부
    Path dump = args.length > 0 && !args[0].equals("-") ? Path.of(args[0]) : null;
    Map<String, StringBuilder> rows = new LinkedHashMap<>();
    for (String db : KINDS.keySet()) rows.put(db, new StringBuilder());
    List<BenchExamples.Example> all = args.length > 1 ? BenchExamples.load(args[1]) : BenchExamples.load();
    Set<String> titles = new HashSet<>();
    int caseRuns = 0;
    for (int n = 0; n < all.size(); n++) {
      BenchExamples.Example e = all.get(n);
      String where = e.group() + " / " + e.title();
      ok(titles.add(e.title()), "제목이 겹칩니다: " + where);
      ok(e.cases().size() >= 2, "케이스가 둘 이상이어야 합니다: " + where);
      ok(!e.desc().isEmpty(), "설명이 없습니다: " + where);
      for (String db : KINDS.keySet()) {
        if (!e.shows(db)) continue;
        BenchRun.Run shape = BenchRun.run(e.xml(), -1, Map.of(), db, NONE);
        Set<String> sqls = new HashSet<>();
        for (BenchExamples.Case c : e.cases()) {
          String at = where + " [" + c.name() + "] " + db;
          for (String k : c.values().keySet()) ok(shape.names().contains(k), "문장에 없는 파라미터 " + k + ": " + at + " " + shape.names());
          List<String> errors = new ArrayList<>();
          BenchRun.Run r = BenchRun.run(e.xml(), -1, BenchRun.values(c.values(), shape.lists(), errors), db, NONE);
          ok(errors.isEmpty(), "값을 읽지 못했습니다 " + errors + ": " + at);
          ok(r.result().missingIncludes.isEmpty() && r.result().badExpressions == 0, "풀기 경고 " + r.result().summary() + ": " + at);
          String sql = r.inlined(KINDS.get(db));
          for (Pattern p : BAD) ok(!p.matcher(sql).find(), "SQL 모양이 틀렸습니다(" + p + "): " + at + "\n" + sql);
          sqls.add(sql);
          caseRuns++;
          rows.get(db).append(n).append('\t').append(c.name().replace('\t', ' ')).append('\t').append(r.statementTag()).append('\t')
              .append(sql.replace("\\", "\\\\").replace("\n", "\\n").replace("\t", " ")).append('\n');
        }
        ok(sqls.size() >= 2, "케이스마다 나가는 SQL 이 같습니다(케이스로 달라지는 것을 보여야 합니다): " + where + " " + db);
      }
    }
    ok(all.size() >= 1, "예제가 없습니다");
    if (dump != null) {
      Files.createDirectories(dump);
      for (Map.Entry<String, StringBuilder> e : rows.entrySet()) {
        Files.writeString(dump.resolve(e.getKey() + ".tsv"), e.getValue(), StandardCharsets.UTF_8);
      }
    }
    System.out.println("MyBatisBenchCheck 통과: 예제 " + all.size() + "개, 케이스 실행 " + caseRuns + "번");
  }
}
