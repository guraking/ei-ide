package ei.db.front;

import java.util.List;

/** SpecNames 점검. */
public final class SpecNamesCheck {
  public static void main(String[] args) {
    List<String> known = List.of("TB_DLV_PLAN", "tb_customer", "ORDERS", "DATE");
    String text = "목록: 계획 번호(TB_DLV_PLAN.PLAN_NO, VARCHAR2(20)), 고객명(TB_CUSTOMER.CUST_NM), orders 화면, ORDERS, TB_DLV_PLAN 콤보(DLV_ST)";
    eq(SpecNames.tables(text, known), List.of("TB_DLV_PLAN", "tb_customer", "ORDERS"));
    eq(SpecNames.tables("tb_dlv_plan_hist 와 배송계획", known), List.of());
    eq(SpecNames.tables("", known), List.of());
    eq(SpecNames.unknown(text, known, List.of("plan_no", "CUST_NM")), List.of("DLV_ST"));
    eq(SpecNames.unknown("order_no 필드", known, List.of()), List.of());

    eq(NewFile.lost("class A {\n  private LogMapper logMapper;\n  private final BMapper b;\n  void s() { logMapper.insert(); b.x(); }\n}",
                    "class A {\n  private final BMapper b;\n  void s() { b.x(); }\n}"), List.of("LogMapper"));
    eq(NewFile.lost("  private String orderNo;\n", "  private String planNo;\n"), List.of());
    System.out.println("SpecNamesCheck 통과");
  }

  private static void eq(Object now, Object want) {
    if (!now.equals(want)) throw new AssertionError(now + " ≠ " + want);
  }
}
