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
    has(r.text(), "    <sql id=\"cond\">AND C = 333333</sql>\n    <!-- 목록 -->", "SET A = 22222</update>\n\n    <!-- 새로 -->\n    <select id=\"one\">\n      SELECT 1\n    </select>\n</mapper>\n");
    eq(MapperDoc.parse(r.text()).statements.size(), 4);

    // 매퍼 전체 · 이미 같은 것 · 끊긴 답 · 빈 매퍼
    eq(AnswerMerge.merge(NOW, NOW).text(), NOW);
    eq(AnswerMerge.merge("<mapper namespace=\"a\">\n\t<select id=\"list\">\n\t\tSELECT 1\n\t</select>\n</mapper>", "<!-- AMapper.xml -->\n<select id=\"cnt\">\n\tSELECT 2\n</select>").text(),
       "<mapper namespace=\"a\">\n\t<select id=\"list\">\n\t\tSELECT 1\n\t</select>\n\n\t<select id=\"cnt\">\n\t\tSELECT 2\n\t</select>\n</mapper>");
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
    for (String yes : List.of("private <T extends Comparable<T>> T max(List<T> list) {\n  return null;\n}", "<T> T one(Class<T> type);", "@Override public int a() {\n}", "public @ResponseBody Map<String, Object> list(@RequestParam(value = \"page\", required = false) String page) {\n}",
                              "String a(@Pattern(regexp = \"^(a|b)$\") String b);", "@Data public class A {}", "public @interface Log {\n}")) eq(AnswerMerge.applicable("java", yes), true);
    for (String no : List.of("log.info(\"<T> T one(a);\");", "// class 를 고칩니다.\na.b(c);", "boolean a = b < c && d(e);", "@Data", "return a.get(1);", "String a = b.c(1);", "a.b(c);", "if (a(1)) {\n}", "new Foo(1);")) eq(AnswerMerge.applicable("java", no), false);
    // 필드 · 상수만 적은 코드는 들어갈 파일을 적었을 때만.
    eq(AnswerMerge.applicable("java", "// OrderDto.java\n@NotBlank\nprivate String cancelReason;"), true);
    eq(AnswerMerge.applicable("java", "private String cancelReason;"), false);
    eq(AnswerMerge.applicable("java", "// OrderDto.java\nString a = b;"), false);
    for (String yes : List.of("private static final int MAX = 10;", "@Autowired\nprivate OrderMapper orderMapper;", "/** 사유 */\nprivate List<String> reasons = new ArrayList<>();")) eq(AnswerMerge.fields(yes), true);
    for (String no : List.of("String a = b.c(1);", "private int a;\n\npublic int getA() {\n  return a;\n}", "public class A {\n  private int a;\n}")) eq(AnswerMerge.fields(no), false);
    for (String yes : List.of("// OrderDto.java", "// com/a/b/OrderDto.java 에 추가", "/* OrderDto.java */", "// OrderDto 클래스에 추가", "// OrderDto 에 추가합니다", "// OrderDto 클래스", "// 파일: OrderDto.java", "// 1. OrderDto.java")) eq(AnswerMerge.named(yes + "\nprivate int a;"), "OrderDto");
    for (String no : List.of("// OrderDto.java 에서 쓴다", "// OrderDto 클래스에서 쓴다", "/** OrderDto */", "// OrderDto", "// 주문 OrderDto 를 넣는다", "private OrderDto dto;")) eq(AnswerMerge.named(no + "\nprivate int a;") == null, true);
    eq(AnswerMerge.typed("@Mapper\npublic interface OrderMapper {\n  int deleteOrder(OrderVO vo);\n}"), true);
    eq(AnswerMerge.typed("int deleteOrder(OrderVO vo);"), false);
    eq(AnswerMerge.applicable("xml", "<sql id=\"a\">A</sql>"), true);
    eq(AnswerMerge.applicable("xml", "<if test=\"a\">A</if>"), false);
    eq(AnswerMerge.applicable("vue", "<select id=\"a\"><option/></select>"), false);
    eq(AnswerMerge.applicable("sql", "<select id=\"a\">SELECT 1</select>"), true);
    eq(AnswerMerge.applicable("sql", "SELECT 1 FROM T WHERE A < 1"), false);

    // 자바 코드 견주기: 들여쓰기 · 줄 나눔은 같고, 문자열 안의 빈칸은 다르다.
    eq(AnswerMerge.bare("if (a) {\n    b( c );\n}"), AnswerMerge.bare("if (a) { b(c); }"));
    eq(AnswerMerge.bare("/**\n     * 저장\n     */\nint a;"), AnswerMerge.bare("/**\n * 저장\n */\nint a;"));
    eq(AnswerMerge.bare("String a = \"\"\"\n    x\n      y\n    \"\"\";"), AnswerMerge.bare("String a = \"\"\"\n  x\n    y\n  \"\"\";"));
    for (String[] two : new String[][]{{"a(\"저장 되었습니다\");", "a(\"저장되었습니다\");"}, {"a(' ');", "a('');"}, {"a();\n// b\nc();", "a();\n// b c();"}, {"return a;", "returna;"}, {"a(\"/* \");\nb();", "a(\"/*\");\nb();"}}) eq(AnswerMerge.bare(two[0]).equals(AnswerMerge.bare(two[1])), false);

    // import 는 맨 위의 마지막 import 뒤, 없으면 package 뒤, 그것도 없으면 맨 앞
    eq(AnswerMerge.withImports("package a;\n\nimport b.C;\nimport static d.E.f;\n\n/** import x.Y; */\nclass G {\n}\n", List.of("java.util.Map", "static h.I.j")), "package a;\n\nimport b.C;\nimport static d.E.f;\nimport java.util.Map;\nimport static h.I.j;\n\n/** import x.Y; */\nclass G {\n}\n");
    eq(AnswerMerge.withImports("/* 당사 */\npackage a;\n\nclass G {\n}\n", List.of("java.util.Map")), "/* 당사 */\npackage a;\n\nimport java.util.Map;\n\nclass G {\n}\n");
    eq(AnswerMerge.withImports("class G {\n  String a = \"\"\"\n  import x.Y;\n  \"\"\";\n}\n", List.of("java.util.Map")), "import java.util.Map;\n\nclass G {\n  String a = \"\"\"\n  import x.Y;\n  \"\"\";\n}\n");
    eq(AnswerMerge.withImports("class G {}", List.of()), "class G {}");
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
