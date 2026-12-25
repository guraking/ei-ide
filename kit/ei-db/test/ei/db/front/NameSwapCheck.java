package ei.db.front;

import java.util.List;

/** 새로 만들기의 이름 바꾸기 · AI 답 넣기 자체 점검: java -cp out:test-out ei.db.front.NameSwapCheck */
public class NameSwapCheck {
  static void eq(Object a, Object b) { FixRankCheck.eq(a, b); }

  static final NameSwap ONE = new NameSwap("Order", "DeliveryPlan", "주문", "배송 계획");

  static void swap(String from, String to) { eq(ONE.apply(from, false, List.of()), to); }

  static void names() {
    swap("class OrderSaveRequest { Long orderNo; List<Order> orders; }", "class DeliveryPlanSaveRequest { Long deliveryPlanNo; List<DeliveryPlan> deliveryPlans; }");
    swap("FROM TB_ORDER O WHERE O.ORDER_NO = #{orderNo}", "FROM TB_DELIVERY_PLAN O WHERE O.DELIVERY_PLAN_NO = #{deliveryPlanNo}");
    swap("axios.get('/api/orders/list')", "axios.get('/api/delivery-plans/list')");
    swap("class=\"order-list\" order_no", "class=\"delivery-plan-list\" delivery_plan_no");
    swap("return \"order/list\";", "return \"delivery-plan/list\";");
    // 낱말 안쪽 · 정렬 구문 · 스타일 속성은 두다
    swap("border reorder Border ordered", "border reorder Border ordered");
    swap("ORDER BY A.ORDER_NO", "ORDER BY A.DELIVERY_PLAN_NO");
    swap("order  by x; findAllByIdOrderByNo; @Order(1)", "order  by x; findAllByIdOrderByNo; @Order(1)");
    swap("<style>.a { order: 1; } .order-row {}</style>", "<style>.a { order: 1; } .delivery-plan-row {}</style>");
    swap("주문 목록 · 재주문 · 주문자 · 주문을", "배송 계획 목록 · 재주문 · 주문자 · 배송 계획을");
    eq(ONE.apply("package shop.order.service;\nimport shop.order.dto.OrderItem;", true, List.of()), "package shop.deliveryplan.service;\nimport shop.deliveryplan.dto.DeliveryPlanItem;");
    // 복사하지 않는 것을 가리키는 자리는 두다
    eq(ONE.apply("Order a; Order b;", true, List.of(new NameSwap.Keep(0, 5))), "Order a; DeliveryPlan b;");
    NameSwap two = new NameSwap("PurchaseOrder", "Delivery", "", "");
    eq(two.apply("purchaseOrderNo PURCHASE_ORDER purchase-orders shop.purchaseorder.X Order 주문", true, List.of()), "deliveryNo DELIVERY deliveries shop.delivery.X Order 주문");
  }

  static void files() {
    eq(ONE.file("shop/order/OrderController.java"), "shop/deliveryplan/DeliveryPlanController.java");
    eq(ONE.file("views/order/OrderList.vue"), "views/delivery-plan/DeliveryPlanList.vue");
    eq(ONE.file("mapper/OrderMapper.xml"), "mapper/DeliveryPlanMapper.xml");
    eq(ONE.file("api/order.js"), "api/delivery-plan.js");
    eq(ONE.file("shop/common/CodeService.java"), "shop/common/CodeService.java");
    eq(NameSwap.guess(List.of("OrderList.vue", "order.js", "OrderController.java", "OrderServiceImpl.java", "CodeMapper.java")), "Order");
    eq(NameSwap.guess(List.of("PurchaseOrderList.vue", "PurchaseOrderController.java")), "PurchaseOrder");
    eq(NameSwap.guess(List.of("index.vue", "list.js")), "");
    eq(NameSwap.guess(List.of()), "");
    // 람다 · 나눗셈 · 감소 뒤의 이름은 주소 마디가 아니다
    swap("list.map(order->order.getNo()); total/order.getCount(); order--; \"/order/\"", "list.map(deliveryPlan->deliveryPlan.getNo()); total/deliveryPlan.getCount(); deliveryPlan--; \"/delivery-plan/\"");
    swap("page-order--active", "page-delivery-plan--active");
    eq(new NameSwap("Group", "Team", "", "").apply("LISTAGG(A.NM) WITHIN GROUP (ORDER BY 1), GROUP_CONCAT(A.NM), GROUP_ID(), A.GROUP_ID(+) FROM TB_GROUP GROUP BY 1", true, List.of()),
       "LISTAGG(A.NM) WITHIN GROUP (ORDER BY 1), GROUP_CONCAT(A.NM), GROUP_ID(), A.TEAM_ID(+) FROM TB_TEAM GROUP BY 1");
    // 줄임말 이름
    eq(NameSwap.guess(List.of("BOMList.vue", "BOMController.java", "BOMService.java", "bom.js")), "BOM");
    NameSwap bom = new NameSwap("BOM", "PartList", "", "");
    eq(bom.apply("class BOMController { BOMVo bomVo; String s = \"/boms/TB_BOM\"; void saveBOM() {} }", true, List.of()),
       "class PartListController { PartListVo partListVo; String s = \"/part-lists/TB_PART_LIST\"; void savePartList() {} }");
    eq(bom.apply("BOMVO BOMDTO getBOMs", true, List.of()), "PartListVO PartListDTO getPartLists");
    eq(bom.file("a/bom/BOMController.java"), "a/partlist/PartListController.java");
    eq(ONE.apply("ORDER SIBLINGS BY A.NM ORDER /* 순서 */ BY 1 FROM TB_ORDER", false, List.of()), "ORDER SIBLINGS BY A.NM ORDER /* 순서 */ BY 1 FROM TB_DELIVERY_PLAN");
    eq(ONE.apply("<div style=\"order: 1\" class=\"order-box\">", false, List.of()), "<div style=\"order: 1\" class=\"delivery-plan-box\">");
  }

  static String block(String search, String replace) { return "<<<<<<< SEARCH\n" + search + "=======\n" + replace + ">>>>>>> REPLACE\n"; }

  static void edits() {
    String text = "a\n  b\nc\nd\n";
    eq(AiEdits.apply(text, block("  b\n", "  B\n  B2\n")), new AiEdits.Result("a\n  B\n  B2\nc\nd\n", 1, List.of()));
    // 들여쓰기가 다른 답 · CRLF · 생각 글 · 여러 묶음
    eq(AiEdits.apply(text, "<think>x</think>\r\n" + block("b\n", "B\n").replace("\n", "\r\n") + block("d\n", "")).text(), "a\n  B\nc\n");
    // 못 찾은 것 · 두 곳에 있는 것은 넣지 않는다
    eq(AiEdits.apply(text, block("zz\n", "B\n")).failed().size(), 1);
    // 원본 자리에 넣기: 들여쓰기는 소스의 것, 한 줄이어도 같다. 첫 줄 앞이 잘린 채 붙인 쿼리도 찾는다. 줄의 일부 · 여러 곳 · 없는 글은 넣지 않는다.
    eq(AiEdits.put("<m>\n    <s>\n      A\n    </s>\n</m>\n", "<s>\n  A\n</s>", "<s>\n  B\n  C\n</s>"), "<m>\n    <s>\n      B\n      C\n    </s>\n</m>\n");
    eq(AiEdits.put("{\n  const a = 1\n}\n", "const a = 1", "const a = {\n  b: 1\n}"), "{\n  const a = {\n    b: 1\n  }\n}\n");
    eq(AiEdits.put("<s>\n    SELECT A\n      FROM T\n</s>", "SELECT A\n      FROM T", "SELECT B\n      FROM T"), "<s>\n    SELECT B\n      FROM T\n</s>");
    eq(AiEdits.put("const a = 10\n", "const a = 1", "x") == null, true);
    eq(AiEdits.put("b\nb\n", "b", "c") == null, true);
    eq(AiEdits.put("b\n", "", "c") == null, true);
    eq(AiEdits.apply("x\nx\n", block("x\n", "y\n")), new AiEdits.Result("x\nx\n", 0, List.of("x\n")));
    // 같은 묶음을 되풀이한 답은 한 번만 넣는다.
    eq(AiEdits.apply(text, block("  b\n", "  b\n  n\n") + block("  b\n", "  b\n  n\n")), new AiEdits.Result("a\n  b\n  n\nc\nd\n", 1, List.of()));
    eq(AiEdits.apply(text, "그대로"), new AiEdits.Result(text, 0, List.of()));
    // SEARCH 를 빠뜨리고 바꾼 줄만 적은 답: 앞뒤 줄로 자리를 찾는다. 원래 줄이 사라지거나 자리가 여럿이면 넣지 않는다
    eq(AiEdits.apply(text, "=======\n  b\n  n\n\nc\n=======\n>>>>>>> REPLACE\n\n=======\nc\nd\n=======\n>>>>>>> REPLACE"), new AiEdits.Result("a\n  b\n  n\n\nc\nd\n", 1, List.of()));
    eq(AiEdits.apply(text, "=======\nb\nn\nc\n>>>>>>> REPLACE").text(), "a\n  b\nn\nc\nd\n");
    eq(AiEdits.apply(text, "=======\na\nn\nc\n=======\n>>>>>>> REPLACE"), new AiEdits.Result(text, 0, List.of("a\nn\nc\n")));
    eq(AiEdits.apply("a\nb\na\nb\n", "=======\na\nn\nb\n=======\n>>>>>>> REPLACE").applied(), 0);
    eq(AiEdits.apply(text, "=======\n  b\n=======\n  b\n  n\n>>>>>>> REPLACE").text(), "a\n  b\n  n\nc\nd\n");
    // 못 알아들은 답은 「고칠 것 없음」 이 아니다
    eq(AiEdits.apply(text, "이렇게 고치면 됩니다.\nn\n나머지는 그대로").failed().size() + AiEdits.apply(text, "").failed().size(), 2);
    eq(AiEdits.apply(text, "고칠 것이 없습니다.").failed(), List.of());
    // 쓰다 끊긴 답
    eq(AiEdits.apply(text, "<<<<<<< SEARCH\n  b\n=======\n  B").text(), text);
    // 끝 표시를 빠뜨린 묶음은 표시 줄까지 소스에 넣지 않는다. 끊긴 두 번째 묶음도 알린다
    AiEdits.Result broken = AiEdits.apply("a\nb\n", "<<<<<<< SEARCH\na\n=======\nA\n<<<<<<< SEARCH\nb\n=======\nB\n>>>>>>> REPLACE\n");
    eq(broken.text() + broken.applied() + broken.failed().size(), "a\nb\n01");
    AiEdits.Result half = AiEdits.apply("a\nb\n", block("a\n", "A\n") + "\n<<<<<<< SEARCH\nb\n=======\nB");
    eq(half.text() + half.applied() + half.failed().size(), "A\nb\n11");
    // 긴 줄의 끝부분에 넣지 않고, 빠뜨린 들여쓰기를 되살린다
    eq(AiEdits.apply("SELECT A.TOTAL_AMOUNT\n", block("AMOUNT\n", "AMOUNT, EMAIL\n")).applied(), 0);
    eq(AiEdits.apply("  private String name;\n", block("private String name;\n", "private String name;\nprivate String email;\n")).text(), "  private String name;\n  private String email;\n");
    eq(AiEdits.apply("  a = b;\nb;\n", block("b;\n", "c;\n")).text(), "  a = b;\nc;\n");
    eq(AiEdits.apply("    int a;\n    int b;\n", block("int a;\n    int b;\n", "int a;\n    int b;\n    int c;\n")).text(), "    int a;\n    int b;\n    int c;\n");
    // 주석의 줄 긋기는 묶음 표시가 아니다
    eq(AiEdits.apply("x\n", block("x\n", "<!--\n=====================\n이메일\n=====================\n-->\nx\n")).applied(), 1);
    // 뒤를 줄였거나 줄이 많이 사라진 전체 답은 넣지 않는다
    StringBuilder many = new StringBuilder("package a;\nclass A {\n");
    for (int i = 0; i < 40; i++) many.append("  void m").append(i).append("() {}\n");
    String cut = many.substring(0, many.indexOf("  void m30("));
    eq(AiEdits.apply(many + "}\n", "```java\n" + cut + "  // ... 나머지는 그대로\n}\n```").failed().size(), 1);
    eq(AiEdits.apply(many + "}\n", "```java\n" + cut + "}\n```", 0.2).failed().size(), 1);
    // 새로 만들 때는 본보기의 줄이 많이 바뀌어도 받는다. 「기존 주문 코드」 는 줄인 표시가 아니다
    eq(AiEdits.apply(many + "}\n", "```java\n" + cut + "  /** 기존 주문 코드 */ int a;\n}\n```").applied(), 1);
    for (String say : List.of("기존 코드", "나머지 메서드는 동일", "이하 생략", "기존 필드들 ...")) eq(AiEdits.apply(many + "}\n", "```java\n" + cut + "  // " + say + "\n}\n```").applied(), 0);
    eq(AiEdits.apply(many + "}\n", "```java\n" + many + "  ...a;\n}\n```").applied(), 1);
    // 사라진 줄이 없으면 「기존 필드」 는 구역 제목이다
    eq(AiEdits.apply("package a;\nclass A {\n}\n", "```java\npackage a;\nclass A {\n// 기존 필드\n}\n```").applied(), 1);
    // 여러 줄을 고친 전체 답은 줄 수가 줄지 않으면 받는다
    eq(AiEdits.apply("package a;\n1\n2\n3\n4\n5\n6\n", "```\npackage a;\n1a\n2a\n3a\n4a\n5\n6\n7\n```", 0.2).applied(), 1);
    // 파일 전체 답과 조각만 준 답
    eq(AiEdits.apply("package a;\nclass A {}\n", "```java\npackage a;\nclass A { int b; }\n```"), new AiEdits.Result("package a;\nclass A { int b; }\n", 1, List.of()));
    eq(AiEdits.apply("package a;\nclass A {}\n", "```java\nclass A { int b; int c; }\n```").applied(), 0);
  }

  static void prompt() {
    NewFile a = new NewFile("A.java", "class A {}");
    NewFile b = new NewFile("B.java", "class B {}");
    String first = NewFile.prompt("배송 계획", "Order → Plan", "", List.of("A.java", "B.java"), List.of(), a).user();
    String second = NewFile.prompt("배송 계획", "Order → Plan", "", List.of("A.java", "B.java"), List.of(a), b).user();
    eq(NewFile.prompt("배송 계획", "Order → Plan", "[테이블]\nTB_PLAN\n", List.of("A.java"), List.of(), a).user().contains("[테이블]\nTB_PLAN\n\n[만들 파일]\n- A.java"), true);
    // 엔진이 앞에서 읽은 것을 다시 쓰려면 앞부분이 글자까지 같아야 한다
    String shared = first.substring(0, first.indexOf("[이번 파일]"));
    eq(second.startsWith(shared), true);
    eq(second.contains("── A.java ──\nclass A {}"), true);
    NewFile big = new NewFile("Big.java", "x".repeat(NewFile.BEFORE_ONE * 2));
    eq(NewFile.prompt("r", "n", "", List.of(), List.of(big, big, big, big, big), b).user().length() < NewFile.BEFORE_TOTAL + 1_000, true);
  }

  public static void main(String[] args) {
    names();
    files();
    edits();
    prompt();
    System.out.println("NameSwapCheck OK");
  }
}
