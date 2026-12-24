package ei.db.mybatis;

import java.util.ArrayList;
import java.util.List;

/** MapperPart 점검. */
public final class MapperPartCheck {
  private static final String OPEN = "<?xml version=\"1.0\"?>\n<!DOCTYPE mapper>\n<mapper namespace=\"a.OrderMapper\">\n<sql id=\"cols\">A, B</sql>\n<sql id=\"cond\">AND C = 1</sql>\n<select id=\"old\">SELECT 1</select>\n</mapper>";

  public static void main(String[] args) {
    String part = "<!-- 목록 -->\n<sql id=\"cond\">AND C = 2</sql>\n<select id=\"list\">\n SELECT <include refid=\"cols\"/>\n\n FROM T <where><if test=\"x != null\"><![CDATA[ D <= #{x} ]]></if><include refid=\"cond\"/></where>\n</select>";
    MapperDoc doc = MapperDoc.parse(MapperPart.whole(part, OPEN));
    eq(doc.namespace, "a.OrderMapper");
    eq(ids(doc), List.of("list"));
    String sql = doc.plainText(doc.statement("list"));
    eq(sql.contains("A, B") && sql.contains("C = 2") && !sql.contains("C = 1"), true);

    // 매퍼 전체를 준 답은 그대로, 열어 둔 매퍼가 없어도 된다
    eq(MapperPart.whole(OPEN, OPEN), OPEN);
    eq(ids(MapperDoc.parse(MapperPart.whole("<select id=\"a\">SELECT 1</select>\n<select id=\"b\">WITH X AS (SELECT 1) SELECT * FROM X</select>", null))), List.of("a", "b"));

    // 바꾼 문장만 넣은 매퍼 전체: 같은 매퍼면 빠진 조각을 채우고, 다른 매퍼면 그대로
    String only = "<mapper namespace=\"a.OrderMapper\">\n<select id=\"old\">SELECT <include refid=\"cols\"/> FROM T</select>\n</mapper>";
    MapperDoc filled = MapperDoc.parse(MapperPart.whole(only, OPEN));
    eq(filled.plainText(filled.statement("old")).contains("A, B"), true);
    eq(MapperPart.whole(only.replace("a.Order", "b.Order"), OPEN), only.replace("a.Order", "b.Order"));

    // 조회만
    eq(ids(MapperDoc.parse(MapperPart.whole("<update id=\"u\">UPDATE T SET A = 1</update><select id=\"s\">SELECT 1</select><select id=\"l\">SELECT A FROM T FOR UPDATE</select>"
                                            + "<select id=\"p\">{call P()}</select><select id=\"d\">DELETE FROM T</select>", null))), List.of("s"));
    for (String no : List.of("", "SELECT 1", "<if test=\"a\">AND A = 1</if>", "<template><div/></template>")) eq(ids(MapperDoc.parse(MapperPart.whole(no, null))), List.of());
    System.out.println("MapperPartCheck 통과");
  }

  private static List<String> ids(MapperDoc doc) {
    List<String> out = new ArrayList<>();
    for (MapperDoc.Node n : MapperPart.selects(doc)) out.add(n.attr("id"));
    return out;
  }

  private static void eq(Object now, Object want) {
    if (!now.equals(want)) throw new AssertionError(now + " ≠ " + want);
  }
}
