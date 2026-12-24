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

    java.util.Map<String, String> db = new java.util.HashMap<>(java.util.Map.of("TB_VENDOR", "거래처 마스터", "TB_VENDOR_USER", "거래처 담당자", "TB_VENDOR_EVAL", "거래처 평가 결과(연 1회)",
      "TB_PART", "부품", "TB_PLAN_HEAD", "발주 헤더", "TB_PLAN_ITEM", "발주 품목", "TB_CODE", "코드", "T_ORDER_LINE", "주문 상세"));
    db.put("TB_NONE", null);
    eq(SpecNames.mentioned("거래처 테이블에서 사용 중인 것만", db), List.of("TB_VENDOR"));
    eq(SpecNames.mentioned("거래처 담당자별 건수", db), List.of("TB_VENDOR_USER", "TB_VENDOR"));
    eq(SpecNames.mentioned("vendor 를 조회", db), List.of("TB_VENDOR"));
    eq(SpecNames.mentioned("orderLine 목록", db), List.of("T_ORDER_LINE"));
    eq(SpecNames.mentioned("발주를 월별로 집계", db), List.of("TB_PLAN_HEAD"));
    eq(SpecNames.mentioned("평가가 낮은 업체 조회", db), List.of("TB_VENDOR_EVAL"));
    eq(SpecNames.mentioned("주문을 조회", db), List.of("T_ORDER_LINE"));
    eq(SpecNames.mentioned("이 코드 설명해줘", db), List.of());
    eq(SpecNames.mentioned("", db), List.of());

    eq(NewFile.lost("class A {\n  private LogMapper logMapper;\n  private final BMapper b;\n  void s() { logMapper.insert(); b.x(); }\n}",
                    "class A {\n  private final BMapper b;\n  void s() { b.x(); }\n}"), List.of("LogMapper"));
    eq(NewFile.lost("  private String orderNo;\n", "  private String planNo;\n"), List.of());
    System.out.println("SpecNamesCheck 통과");
  }

  private static void eq(Object now, Object want) {
    if (!now.equals(want)) throw new AssertionError(now + " ≠ " + want);
  }
}
