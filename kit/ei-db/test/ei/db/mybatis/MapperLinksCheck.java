package ei.db.mybatis;

import ei.db.front.FrontLinks;

import java.util.List;

/** 매퍼 XML · 인터페이스 · DTO 를 견줄 때 쿼리가 내보내는 이름과, 답의 다른 코드에 적은 이름을 가리는 규칙 점검. */
public final class MapperLinksCheck {
  public static void main(String[] args) {
    outputs("SELECT A.ITEM_NO, B.CUST_NM AS custNm, NVL(A.QTY, 0) QTY, A.DT \"itemDt\" FROM TB_ITEM A", "ITEM_NO", "custNm", "QTY", "itemDt");
    outputs("select distinct a.item_no from tb_item a", "item_no");
    // 이름을 알 수 없는 식과 순번은 내지 않는다.
    outputs("SELECT COUNT(*), CASE WHEN A.X = 'Y' THEN 1 ELSE 0 END, 'A, B', SYSDATE, ROWNUM AS RN, ROW_NUMBER() OVER (ORDER BY A.NO) AS NO FROM TB_ITEM A");
    outputs("SELECT CASE WHEN A.X = 'Y' THEN 'FROM' ELSE 'N' END AS X_NM, (SELECT C.NM FROM TB_CODE C WHERE C.CD = A.CD) AS CD_NM FROM TB_ITEM A", "X_NM", "CD_NM");
    // 페이징으로 감싸면 안쪽 쿼리의 것이고, 테이블의 * 는 무엇이 나오는지 모른다.
    outputs("SELECT * FROM (SELECT ROWNUM AS RN, X.* FROM (SELECT A.ITEM_NO, A.ITEM_NM FROM TB_ITEM A ORDER BY A.ITEM_NO) X WHERE ROWNUM <= 10) WHERE RN > 0", "ITEM_NO", "ITEM_NM");
    outputs("SELECT * FROM TB_ITEM");
    outputs("WITH T AS (SELECT A.ITEM_NO FROM TB_ITEM A) SELECT T.ITEM_NO AS NO FROM T", "NO");
    outputs("SELECT A.ITEM_NO FROM TB_ITEM A UNION ALL SELECT B.OLD_NO FROM TB_OLD B", "ITEM_NO");
    outputs("");
    // FROM 이 include 조각에 있으면 정렬의 낱말을 칼럼으로 보지 않는다.
    outputs("SELECT A.ITEM_NO, A.ITEM_NM ORDER BY A.ITEM_NO DESC");

    String column = MapperLinks.NO_RESULT + "DLV_DT [selectItemList] (ItemDto)";
    eq(MapperLinks.said("private String dlvDt;", column), true);
    eq(MapperLinks.said("private String dlvDate;", column), false);
    eq(MapperLinks.said("", column), false);
    eq(MapperLinks.said("int selectItemCount(ItemCond cond);", MapperLinks.NO_METHOD + "selectItemCount (ItemMapper)"), true);
    eq(MapperLinks.said("private String custNm;", MapperLinks.NO_PARAM + "cond.custName [selectItemList] (ItemCond)"), false);
    // 지우라고 한 일이어도 알리고, 한 줄에 든 수를 센다.
    for (String head : List.of(MapperLinks.NO_METHOD, MapperLinks.NO_STATEMENT, MapperLinks.NO_PARAM, MapperLinks.NO_RESULT, MapperLinks.NO_SUPER)) {
      String line = "ItemMapper.xml " + head + "a [x] (Y), b [x] (Y)";
      eq(FrontLinks.broken(line) && !FrontLinks.soft(line), true);
      eq(FrontLinks.count(line), 2);
    }
    System.out.println("MapperLinksCheck 통과");
  }

  private static void outputs(String sql, String... names) { eq(MapperLinks.outputs(sql), List.of(names)); }

  private static void eq(Object actual, Object expected) {
    if (!String.valueOf(expected).equals(String.valueOf(actual))) throw new AssertionError("기대: " + expected + "\n실제: " + actual);
  }
}
