package ei.db.front;

import java.util.ArrayList;
import java.util.List;

/** ResultAliases 점검: 별칭은 두고 칼럼만 바뀐 SQL 이 안팎으로 맞는지 본다. */
public final class ResultAliasesCheck {
  public static void main(String[] args) {
    // 안쪽에서 이름을 바꿔 내보낸 것
    eq("SELECT T.ORDER_NO FROM (SELECT A.ORD_NO AS ORDER_NO FROM TB_ORDER A) T ORDER BY T.ORDER_NO",
       "SELECT T.ORDER_NO FROM (SELECT A.ORD_NO AS ORDER_NO FROM TB_PLAN A) T ORDER BY T.ORDER_NO");
    // 안쪽은 칼럼 그대로, 바깥만 별칭
    eq("SELECT T.ORDER_NO AS ORDER_NO FROM (SELECT A.ORDER_NO FROM TB_ORDER A) T",
       "SELECT T.PLAN_NO AS ORDER_NO FROM (SELECT A.PLAN_NO FROM TB_PLAN A) T");
    eq("SELECT T.ORDER_NO FROM (SELECT A.ORDER_NO AS ORDER_NO FROM TB_ORDER A) T WHERE T.ORDER_NO = #{orderNo}",
       "SELECT T.ORDER_NO FROM (SELECT A.PLAN_NO AS ORDER_NO FROM TB_PLAN A) T WHERE T.ORDER_NO = #{planNo}");
    eq("WITH T AS (SELECT A.NO AS ORDER_NO FROM TB_ORDER A) SELECT T.ORDER_NO FROM T", "WITH T AS (SELECT A.NO AS ORDER_NO FROM TB_PLAN A) SELECT T.ORDER_NO FROM T");
    // 테이블 별칭 없이 적은 칼럼
    eq("SELECT ORDER_NO AS ORDER_NO FROM TB_ORDER WHERE ORDER_NO = 1", "SELECT PLAN_NO AS ORDER_NO FROM TB_PLAN WHERE PLAN_NO = 1");
    eq("SELECT A.NO AS ORDER_NO FROM TB_ORDER A ORDER BY ORDER_NO", "SELECT A.NO AS ORDER_NO FROM TB_PLAN A ORDER BY ORDER_NO");
    eq("<if test=\"orderNo > 1\"><![CDATA[ SELECT NVL(A.NO, 0) AS orderNo FROM TB_ORDER A WHERE A.NO <= #{orderNo} ]]></if>",
       "<if test=\"planNo > 1\"><![CDATA[ SELECT NVL(A.NO, 0) AS orderNo FROM TB_PLAN A WHERE A.NO <= #{planNo} ]]></if>");
    // 조각과 문장은 같은 별칭을 안다
    ResultAliases both = new ResultAliases();
    both.read("SELECT T.* FROM (SELECT A.ORDER_NO AS ORDER_NO FROM TB_ORDER A) T ORDER BY T.ORDER_NO");
    same(swap("A.ORDER_NO AS ORDER_NO", both), "A.PLAN_NO AS ORDER_NO");
    same(swap("SELECT T.* FROM (SELECT <include refid=\"cols\"/> FROM TB_ORDER A) T ORDER BY T.ORDER_NO", both), "SELECT T.* FROM (SELECT <include refid=\"cols\"/> FROM TB_PLAN A) T ORDER BY T.ORDER_NO");
    System.out.println("ResultAliasesCheck 통과");
  }

  private static void eq(String sql, String want) {
    ResultAliases a = new ResultAliases();
    a.read(sql);
    same(swap(sql, a), want);
  }

  private static String swap(String sql, ResultAliases a) {
    List<NameSwap.Keep> keep = new ArrayList<>();
    for (int[] r : a.keep(sql)) keep.add(new NameSwap.Keep(r[0], r[1]));
    return new NameSwap("Order", "Plan", "", "").apply(sql, true, keep);
  }

  private static void same(String now, String want) {
    if (!now.equals(want)) throw new AssertionError(now + "\n≠ " + want);
  }
}
