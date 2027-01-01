package ei.db.bench;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 예제 이름 바꾸기 · 예제 찾기 자체 점검: java -cp out:test-out ei.db.bench.ExampleNamesCheck */
public class ExampleNamesCheck {
  static void eq(Object a, Object b) { if (!java.util.Objects.equals(a, b)) throw new AssertionError("\n" + a + "\n!=\n" + b); }

  static String swap(String sql, Map<String, String> mine) { return ExampleNames.apply(sql, ExampleNames.find(sql), mine); }

  static String found(String sql) {
    List<String> out = new ArrayList<>();
    for (ExampleNames.Table t : ExampleNames.find(sql)) out.add(t.name() + t.columns());
    return String.join(" ", out);
  }

  public static void main(String[] args) {
    Map<String, String> mine = Map.of("ORDERS", "TB_REQ", "ORDERS.QTY", "REQ_QTY", "ORDERS.CUST_ID", "VENDOR_ID", "CUSTOMER", "TB_VENDOR", "CUSTOMER.CUST_ID", "ID");
    eq(swap("SELECT o.QTY, c.NAME FROM ORDERS o, CUSTOMER c WHERE o.CUST_ID = c.CUST_ID(+) AND o.QTY > :QTY -- ORDERS 'QTY'", mine),
        "SELECT o.REQ_QTY, c.NAME FROM TB_REQ o, TB_VENDOR c WHERE o.VENDOR_ID = c.ID(+) AND o.REQ_QTY > :QTY -- ORDERS 'QTY'");
    eq(swap("SELECT 'QTY', \"QTY\" FROM ORDERS o WHERE o.QTY = #{qty}", mine), "SELECT 'QTY', \"QTY\" FROM TB_REQ o WHERE o.REQ_QTY = #{qty}");
    // 서브쿼리 밖으로 나온 칼럼은 한 테이블의 것일 때만 따라 바꾼다
    eq(swap("SELECT x.QTY FROM (SELECT o.QTY FROM ORDERS o) x", mine), "SELECT x.REQ_QTY FROM (SELECT o.REQ_QTY FROM TB_REQ o) x");
    eq(swap("SELECT x.CUST_ID FROM (SELECT o.CUST_ID FROM ORDERS o, CUSTOMER c WHERE o.CUST_ID = c.CUST_ID) x", mine),
        "SELECT x.CUST_ID FROM (SELECT o.VENDOR_ID FROM TB_REQ o, TB_VENDOR c WHERE o.VENDOR_ID = c.ID) x");
    // 별칭이 없을 때 · 스키마가 붙었을 때
    eq(swap("SELECT QTY, COUNT(*) AS CNT FROM ORDERS WHERE CUST_ID = 1 GROUP BY QTY", mine), "SELECT REQ_QTY, COUNT(*) AS CNT FROM TB_REQ WHERE VENDOR_ID = 1 GROUP BY REQ_QTY");
    eq(swap("SELECT ORDERS.QTY FROM ORDERS", mine), "SELECT TB_REQ.REQ_QTY FROM TB_REQ");
    eq(swap("SELECT o.QTY FROM SCOTT.ORDERS o", mine), "SELECT o.REQ_QTY FROM SCOTT.TB_REQ o");
    eq(swap("INSERT INTO ORDERS (ORD_ID, QTY) SELECT c.CUST_ID, 1 FROM CUSTOMER c", mine), "INSERT INTO TB_REQ (ORD_ID, REQ_QTY) SELECT c.ID, 1 FROM TB_VENDOR c");
    eq(swap("UPDATE ORDERS SET QTY = 1 WHERE ORD_ID = :id", mine), "UPDATE TB_REQ SET REQ_QTY = 1 WHERE ORD_ID = :id");

    eq(found("SELECT QTY, SUM(QTY) OVER (ORDER BY ORD_DT) AS ACC FROM ORDERS"), "ORDERS[QTY, ORD_DT]");
    eq(found("WITH T AS (SELECT o.QTY FROM ORDERS o) SELECT T.QTY FROM T"), "ORDERS[QTY]");
    eq(found("SELECT 1 FROM DUAL"), "");
    eq(found(""), "");

    for (Examples.Example e : Examples.ALL) {
      for (String sql : List.of(e.oracle(), e.postgres())) eq(swap(sql, Map.of()), sql);
    }

    ExampleSearch search = new ExampleSearch();
    eq(search.find(" ").size(), Examples.ALL.size());
    eq(search.find("ㅁㄴㅇㄹ").size(), 0);
    for (String q : List.of("중복", "최신 1건", "월별 합계", "중복 제거", "상위 10", "페이징", "누적", "일괄 등록", "트리", "null")) {
      if (search.find(q).isEmpty()) throw new AssertionError("예제를 못 찾는다: " + q);
    }
    String first = search.find("최신 1건").get(0).title();
    if (!first.contains("최근") && !first.contains("최신") && !first.contains("마지막")) throw new AssertionError(first);
    System.out.println("ExampleNamesCheck 통과");
  }
}
