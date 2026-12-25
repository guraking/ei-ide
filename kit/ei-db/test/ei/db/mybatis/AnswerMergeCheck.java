package ei.db.mybatis;

import java.util.List;

/** AnswerMerge 점검. */
public final class AnswerMergeCheck {
  private static final String NOW = "<?xml version=\"1.0\"?>\n<mapper namespace=\"a.OrderMapper\">\n    <sql id=\"cond\">AND C = 1</sql>\n    <!-- 목록 -->\n    <select id=\"list\">\n        SELECT A FROM T WHERE 1 = 1 <include refid=\"cond\"/>\n    </select>\n    <select id=\"count\">SELECT 1</select>\n    <update id=\"save\">UPDATE T SET A = 1</update>\n</mapper>\n";

  public static void main(String[] args) {
    // 같은 id 자리만, 그 파일의 들여쓰기로
    AnswerMerge.Result r = AnswerMerge.merge(NOW, "<!-- 고친 목록 -->\n<select id=\"list\">\n    SELECT B FROM T\n</select>");
    eq(r.text(), NOW.replace("        SELECT A FROM T WHERE 1 = 1 <include refid=\"cond\"/>\n", "        SELECT B FROM T\n"));
    eq(r.changed(), List.of("list"));
    eq(r.added(), List.of());

    // 여럿(위치가 밀리지 않게) · 새 문장은 주석과 함께 맨 뒤
    r = AnswerMerge.merge(NOW, "<update id=\"save\">UPDATE T SET A = 22222</update>\n<sql id=\"cond\">AND C = 333333</sql>\n<!-- 새로 -->\n<select id=\"one\">\n  SELECT 1\n</select>");
    eq(r.changed(), List.of("save", "cond"));
    eq(r.added(), List.of("one"));
    has(r.text(), "    <sql id=\"cond\">AND C = 333333</sql>\n    <!-- 목록 -->", "SET A = 22222</update>\n\n  <!-- 새로 -->\n  <select id=\"one\">\n    SELECT 1\n  </select>\n</mapper>\n");
    eq(MapperDoc.parse(r.text()).statements.size(), 4);

    // 매퍼 전체 · 이미 같은 것 · 끊긴 답 · 빈 매퍼
    eq(AnswerMerge.merge(NOW, NOW).text(), NOW);
    eq(AnswerMerge.merge(NOW, NOW.replace("SELECT 1", "SELECT 2")).changed(), List.of("count"));
    r = AnswerMerge.merge(NOW, "<select id=\"count\">SELECT 5</select><select id=\"list\">\n SELECT A FROM");
    eq(r.failed(), List.of("list"));
    eq(r.changed(), List.of("count"));
    has(r.text(), "WHERE 1 = 1");
    eq(AnswerMerge.merge("<mapper namespace=\"a\">\n</mapper>", "<select id=\"a\">SELECT 1</select>").text(), "<mapper namespace=\"a\">\n  <select id=\"a\">SELECT 1</select>\n</mapper>");

    // 달라진 조회: 글이 같아도 쓰는 sql 조각이 바뀌면 센다. update 는 빼고, 새로 만든 것도 뺀다.
    eq(ids(AnswerMerge.changedSelects(NOW, NOW)), List.of());
    eq(ids(AnswerMerge.changedSelects(NOW, NOW.replace("C = 1", "C = 2").replace("A = 1", "A = 2"))), List.of("list"));
    eq(ids(AnswerMerge.changedSelects(NOW, NOW.replace("id=\"count\"", "id=\"other\""))), List.of());

    // 버튼을 보일 답
    for (String yes : List.of("public A get(Long id) {\n  return x.y(id);\n}", "class A {}", "List<Map<String, Object>> list(String a, int b);", "@Override\npublic void a() throws IOException {}")) eq(AnswerMerge.applicable("java", yes), true);
    for (String no : List.of("return a.get(1);", "String a = b.c(1);", "a.b(c);", "if (a(1)) {\n}", "new Foo(1);")) eq(AnswerMerge.applicable("java", no), false);
    eq(AnswerMerge.applicable("xml", "<sql id=\"a\">A</sql>"), true);
    eq(AnswerMerge.applicable("xml", "<if test=\"a\">A</if>"), false);
    eq(AnswerMerge.applicable("vue", "<select id=\"a\"><option/></select>"), false);
    eq(AnswerMerge.applicable("sql", "<select id=\"a\">SELECT 1</select>"), true);
    eq(AnswerMerge.applicable("sql", "SELECT 1 FROM T WHERE A < 1"), false);
    System.out.println("AnswerMergeCheck 통과");
  }

  private static List<String> ids(List<MapperDoc.Node> nodes) { return nodes.stream().map(n -> n.attr("id")).toList(); }

  private static void has(String text, String... parts) {
    for (String p : parts) if (!text.contains(p)) throw new AssertionError(p + " 없음\n" + text);
  }

  private static void eq(Object now, Object want) {
    if (!now.equals(want)) throw new AssertionError(now + " ≠ " + want);
  }
}
