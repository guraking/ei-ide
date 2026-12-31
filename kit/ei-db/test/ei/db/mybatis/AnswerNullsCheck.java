package ei.db.mybatis;

import ei.db.ai.AiCuts;
import ei.db.ai.AiSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** AnswerNulls 점검. */
public final class AnswerNullsCheck {
  private static String mapper(String... queries) { return "<?xml version=\"1.0\"?>\n<!DOCTYPE mapper PUBLIC \"a\" \"b.dtd\">\n<mapper namespace=\"a.ShopMapper\">\n" + String.join("\n", queries) + "\n</mapper>\n"; }

  private static String query(String id, String where) { return "  <select id=\"" + id + "\" resultType=\"ShopDto\">\n    SELECT s.SHOP_NO\n      FROM TB_SHOP s\n     WHERE 1 = 1\n       " + where + "\n  </select>"; }

  private static final String NOT = "<![CDATA[<>]]>";
  private static final String CAREFUL = "AND (s.SHOP_ST IS NULL OR s.SHOP_ST " + NOT + " 'DELETE')";

  public static void main(String[] args) throws Exception {
    Path dir = Files.createTempDirectory("nulls");
    Files.writeString(dir.resolve("ShopMapper.xml"), mapper(query("list", CAREFUL), query("count", CAREFUL.replace(NOT, "!=")), query("page", "AND NVL(s.SHOP_ST, 'X') &lt;&gt; 'DELETE'"), query("odd", "AND s.SHOP_ST " + NOT + " 'DELETE'"),
                                                                 query("kind", "AND s.KIND_CD " + NOT + " 'A' <!-- s.KIND_CD IS NULL -->")));
    AiSource source = new AiSource(List.of(dir));
    AnswerNulls.Term one = new AnswerNulls.Term("a", "s.SHOP_ST", "SHOP_ST", "s.SHOP_ST <> 'DELETE'");
    eq(AnswerNulls.wrong(List.of(one), source), List.of());
    has(String.join("\n", AiCuts.drain()), "소스를 아직 찾아보지 못해");
    source.refresh(() -> false, t -> {});

    String was = mapper(query("one", "AND s.USE_YN = 'Y'"), query("two", CAREFUL));
    // 다른 쿼리들이 NULL 도 같이 보는 칼럼을 「<> 값」 으로만 거른 것
    for (String cond : List.of("s.SHOP_ST " + NOT + " 'DELETE'", "s.SHOP_ST &lt;&gt; 'DELETE'", "s.SHOP_ST != 'DELETE'", "s.shop_st NOT IN ('DELETE', 'STOP')", "s.SHOP_ST NOT IN <foreach collection=\"cds\" item=\"cd\" open=\"(\" close=\")\" separator=\",\">#{cd}</foreach>",
                               "s.SHOP_ST(+) " + NOT + " 'DELETE'", "s.SHOP_ST " + NOT + " #{st}")) {
      List<String> wrong = wrong(was, was.replace("AND s.USE_YN = 'Y'", "AND s.USE_YN = 'Y'\n       AND " + cond), source);
      eq(wrong.size(), 1);
      has(wrong.get(0), "ShopMapper.xml one ", " IS NULL OR ", "3곳", "ShopMapper.xml#list");
      if (!AnswerNulls.missing(wrong.get(0)) || !AnswerLoss.broken(wrong.get(0))) throw new AssertionError(wrong);
    }
    has(String.join("\n", AiCuts.drain()), "다른 쿼리 3곳은 NULL 도 같이 보고 1곳은 보지 않음 → 다시 고치게 함");
    // 서브쿼리 안에 쓴 것: 바깥 조회의 IS NULL 은 서브쿼리에 걸리지 않는다.
    eq(wrong(was, was.replace("SELECT s.SHOP_NO\n      FROM TB_SHOP s\n     WHERE 1 = 1\n       AND (s", "SELECT (SELECT MAX(s.NM) FROM TB_SHOP s WHERE s.SHOP_ST " + NOT + " 'DELETE') NM\n      FROM TB_SHOP s\n     WHERE 1 = 1\n       AND (s"), source).size(), 1);
    // 있던 IS NULL 을 뺀 것
    eq(wrong(was, was.replace("(s.SHOP_ST IS NULL OR s.SHOP_ST " + NOT + " 'DELETE')", "s.SHOP_ST " + NOT + " 'DELETE'"), source).size(), 1);
    // 새 쿼리
    has(wrong(was, was.replace("</mapper>", query("fresh", "AND s.SHOP_ST " + NOT + " 'DELETE'") + "\n</mapper>"), source).get(0), "ShopMapper.xml fresh ");

    // 틀리지 않은 것: NULL 도 보는 것, 일부러 NULL 을 빼는 것, 다른 쿼리도 NULL 을 보지 않는 칼럼, 원래 있던 것, 태그 · 주석 안의 것
    for (String cond : List.of("(s.SHOP_ST IS NULL OR s.SHOP_ST " + NOT + " 'DELETE')", "((s.SHOP_ST IS NULL) OR (s.SHOP_ST " + NOT + " 'DELETE'))", "s.SHOP_ST IS NOT NULL AND s.SHOP_ST " + NOT + " 'DELETE'", "NVL(s.SHOP_ST, 'X') " + NOT + " 'DELETE'", "s.KIND_CD " + NOT + " 'A'",
                               "s.SHOP_ST = 'OPEN'", "s.SHOP_ST " + NOT + " s.OLD_ST", "s.USE_YN = 'N' /* s.SHOP_ST <> 'DELETE' */", "s.USE_YN = 'N' <if test=\"SHOP_ST != 'DELETE'\">AND 1 = 1</if>"))
      eq(wrong(was, was.replace("AND s.USE_YN = 'Y'", "AND " + cond), source), List.of());
    String odd = mapper(query("one", "AND s.SHOP_ST " + NOT + " 'DELETE'"));
    eq(wrong(odd, odd.replace("SELECT s.SHOP_NO", "SELECT s.SHOP_NO, s.SHOP_NM"), source), List.of());

    // 묶음으로 고친 답, 통째로 쓴 답, 붙인 쿼리를 고친 답 모두에서 찾는다. 다시 묻는 글에는 고친 꼴이 있다.
    AnswerWhole.Source file = new AnswerWhole.Source("ShopMapper.xml", "/p/ShopMapper.xml", was, false);
    String bad = "       AND s.USE_YN = 'Y'\n       AND s.SHOP_ST " + NOT + " 'DELETE'";
    String block = "<<<<<<< SEARCH\n       AND s.USE_YN = 'Y'\n=======\n" + bad + "\n>>>>>>> REPLACE\n";
    String paste = "SELECT s.SHOP_NO\n  FROM TB_SHOP s\n WHERE 1 = 1\n       AND s.USE_YN = 'Y'";
    for (AnswerWhole.Result r : List.of(AnswerWhole.of("`ShopMapper.xml` 의 `one`: 삭제한 상점을 뺍니다.\n" + block, List.of(file), "고쳐줘"), AnswerWhole.of("고쳤습니다.\n```xml\n" + query("one", bad.strip()) + "\n```", List.of(file), "고쳐줘"),
                                         AnswerWhole.of(block, List.of(new AnswerWhole.Source("붙인 쿼리", null, paste, false)), "고쳐줘"))) {
      List<AnswerWhole.Source> from = r.after().get(0) != null && r.after().get(0).startsWith("SELECT") ? List.of(new AnswerWhole.Source("붙인 쿼리", null, paste, false)) : List.of(file);
      List<String> wrong = AnswerNulls.wrong(AnswerNulls.fresh(r, from), source);
      eq(wrong.size(), 1);
      String again = AnswerWhole.again(new AnswerWhole.Result(r.text(), r.pieces(), r.after(), wrong, r.failed()), from);
      has(again, "NULL 인 행까지 뺀다", "→ (s.SHOP_ST IS NULL OR s.SHOP_ST <> 'DELETE')");
      if (again.contains("원본에 있던 것이 빠지거나")) throw new AssertionError(again);
    }
    AiCuts.drain();
    System.out.println("AnswerNullsCheck OK");
  }

  private static List<String> wrong(String before, String after, AiSource source) {
    if (before.equals(after)) throw new AssertionError("바뀌지 않은 글");
    return AnswerNulls.wrong(AnswerNulls.fresh("ShopMapper.xml", before, after), source);
  }

  private static void has(String text, String... parts) {
    for (String p : parts) if (!text.contains(p)) throw new AssertionError("없음: " + p + "\n" + text);
  }

  private static void eq(Object a, Object b) {
    if (!a.equals(b)) throw new AssertionError(a + " != " + b);
  }
}
