package ei.db.front;

import ei.db.front.FixSpot.Kind;
import ei.db.front.FixSpot.Side;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** 고칠 곳 줄 세우기 · AI 에게 묻는 글 · 답 읽기 자체 점검: java -cp out:test-out ei.db.front.FixRankCheck */
public class FixRankCheck {
  static void eq(Object a, Object b) { if (!Objects.equals(a, b)) throw new AssertionError("\n" + a + "\n!=\n" + b); }

  static final String PAGE = """
      <template>
        <form-item label="주문자"><el-input v-model="form.buyerName"/></form-item>
        <form-item :label="$t('order.email', '담당자 이메일')"><el-input v-model.trim="form.managerEmail"/></form-item>
        <label>배송 메모</label> <input name="deliveryMemo">
        <table><tr><th>금액</th></tr></table>
      </template>
      <script setup>
      const columns = [
        { headerName: "주문 번호", field: "orderNo", width: 100 },
        { field: 'status', headerName: t("order.status", "진행 상태"), cellRendererParams: { name: "x" } },
        { title: '합계', dataIndex: 'totalAmount' },
      ];
      </script>
      """;

  static void labels() {
    Map<String, Set<String>> l = FixRank.labels(FrontDoc.of("a/Order.vue", PAGE));
    eq(l.get("주문자"), Set.of("buyerName"));
    eq(l.get("담당자 이메일"), Set.of("managerEmail"));
    eq(l.get("배송 메모"), Set.of("deliveryMemo"));
    eq(l.get("주문 번호"), Set.of("orderNo"));
    eq(l.get("진행 상태"), Set.of("status"));
    eq(l.get("합계"), Set.of("totalAmount"));
    eq(l.get("금액"), null);
    eq(FixRank.labels(FrontDoc.of("a/x.vue", "<template><a label=\"x")).size(), 0);
    // 라벨 글을 같은 파일의 객체에 모아 둔 화면
    eq(FixRank.labels(FrontDoc.of("a/L.vue", "<template><form-item :label=\"label.reqNo\"><el-input v-model=\"form.requestNo\"/></form-item><form-item :label=\"label.none\"><el-input v-model=\"form.x\"/></form-item></template>\n"
        + "<script setup>\nconst label = { reqNo: $msg('a.b', '요청번호'), title: '제목' }\n</script>")), Map.of("요청번호", Set.of("requestNo")));
    eq(FixRank.labels(FrontDoc.of("a/V.vue", "<template><form-item label=\"요청번호\"><span>{{ formData?.requestNo }}</span></form-item><form-item label=\"설명\">{{ $t('a.b') }}</form-item></template>")),
        Map.of("요청번호", Set.of("requestNo")));
    eq(FixRank.labels(FrontDoc.of("a/v.jsp", "<table><tr><th>제목</th><td>${vo.title}</td><th>번호</th></tr><tr><td>${vo.no}</td></tr></table>")).get("제목"), Set.of("title"));
    Map<String, Set<String>> s = FixRank.sqlLabels("SELECT A.ORDER_NO /* 주문 번호 */\n     , A.MNGR_EML AS MANAGER_EMAIL, -- 담당자 이메일\n FROM T");
    eq(s.get("주문 번호"), Set.of("ORDER_NO"));
    eq(s.get("담당자 이메일"), Set.of("MANAGER_EMAIL"));
  }

  static void fields() {
    Map<String, Set<String>> l = new LinkedHashMap<>();
    FixRank.put(l, "이메일", "email");
    FixRank.put(l, "담당자 이메일 *", "form.managerEmail");
    FixRank.put(l, "담당자", "manager");
    // 긴 라벨이 맞은 자리의 짧은 라벨은 세지 않는다
    eq(FixRank.fields("담당자이메일도 저장해줘", l, Set.of()), List.of("managerEmail"));
    eq(FixRank.fields("담당자 이메일이랑 이메일 저장", l, Set.of()), List.of("managerEmail", "email"));
    eq(FixRank.fields("orderNo 랑 DLV_MEMO 를 조회에 추가", l, Set.of()), List.of("orderNo", "DLV_MEMO"));
    // 소스에 있는 소문자 이름만 필드로 본다
    // 쿼리 주석의 칼럼 이름은 화면 · DTO 의 필드를 모를 때만 쓴다
    eq(FixRank.fields("비고 추가", java.util.Map.of("비고", new java.util.LinkedHashSet<>(List.of("RMK_TXT", "remark"))), Set.of()), List.of("remark"));
    eq(FixRank.fields("비고 추가", java.util.Map.of("비고", Set.of("RMK_TXT")), Set.of()), List.of("RMK_TXT"));
    eq(FixRank.fields("remark 를 vue 에 보이게", l, Set.of("remark")), List.of("remark"));
    // 클래스 · 토픽 · 부르는 메서드는 필드가 아니다.
    eq(FixRank.fields("EventUtil.publishAll() 로 order.saved 토픽에 발행. 키는 IdMaker 로 만들어", l, Set.of("order", "idmaker")), List.of());
    eq(FixRank.fields("OrderVO.managerEmail(담당) 과 form.dlvMemo, orderNo(주문번호) 추가", l, Set.of()), List.of("managerEmail", "dlvMemo", "orderNo"));
    eq(FixRank.fields("ManagerEmail 컬럼 추가", l, Set.of()), List.of("ManagerEmail"));
    eq(FixRank.fields("", l, Set.of()), List.of());
    eq(FixRank.words("담당자를 저장할 때 이메일도 추가해줘"), List.of("담당자", "저장", "이메일", "추가해줘"));
  }

  static final List<FixSpot> SPOTS = List.of(
      new FixSpot(Kind.SCREEN, "Order.vue", "주문 등록", Side.BOTH, Set.of("manageremail", "buyername"), PAGE, 0),
      new FixSpot(Kind.CONTROLLER, "OrderController.save", "주문 저장", Side.NONE, null, "save(OrderSaveRequest r)", 0),
      new FixSpot(Kind.DTO, "OrderSaveRequest", "", Side.REQUEST, Set.of("buyername"), "class OrderSaveRequest { String buyerName; }", 0),
      new FixSpot(Kind.DTO, "OrderResponse", "", Side.RESPONSE, Set.of("buyername"), "class OrderResponse { String buyerName; }", 0),
      new FixSpot(Kind.SELECT, "OrderMapper.xml · selectOrder", "", Side.RESPONSE, Set.of("buyername"), "SELECT BUYER_NAME", 2),
      new FixSpot(Kind.INSERT, "OrderMapper.xml · insertOrder", "", Side.REQUEST, Set.of("buyername"), "INSERT INTO TB_ORDER (BUYER_NAME)", 2),
      new FixSpot(Kind.METHOD, "AuditLog.write", "감사 로그", Side.NONE, null, "write()", 4));

  static List<String> names(String request, List<String> fields) {
    List<String> out = new ArrayList<>();
    for (FixRank.Row r : FixRank.rank(request, SPOTS, fields)) out.add(SPOTS.get(r.spot()).name() + (r.missing().isEmpty() ? "" : " -" + r.missing()));
    return out;
  }

  static List<String> missing(String request, FixSpot... spots) {
    List<String> out = new ArrayList<>();
    for (FixRank.Row r : FixRank.rank(request, List.of(spots), List.of("managerEmail"))) if (r.lacks()) out.add(spots[r.spot()].name());
    return out;
  }

  static void rank() {
    List<String> save = names("담당자 이메일도 저장되게", List.of("managerEmail"));
    eq(Set.copyOf(save.subList(0, 2)), Set.of("OrderSaveRequest -[managerEmail]", "OrderMapper.xml · insertOrder -[managerEmail]"));
    // 저장하는 말이면 조회 쿼리는 맨 뒤
    eq(save.get(save.size() - 1), "OrderMapper.xml · selectOrder");
    // 저장하는 말이면 조회 쪽은 빠진 것으로 보지 않고, 조회하는 말이면 반대다
    eq(save.contains("OrderResponse"), true);
    List<String> read = names("목록에 담당자 이메일 보이게", List.of("managerEmail"));
    eq(Set.copyOf(read.subList(0, 2)), Set.of("OrderResponse -[managerEmail]", "OrderMapper.xml · selectOrder -[managerEmail]"));
    eq(read.contains("OrderSaveRequest"), true);
    // 저장하는 말이면 조회 조건은 빠진 것이 아니고, 조건을 고치는 말이면 조회 결과가 빠진 것이 아니다
    FixSpot condition = new FixSpot(Kind.DTO, "OrderSearch", "", Side.CONDITION, Set.of("buyername"), "", 0);
    FixSpot result = new FixSpot(Kind.DTO, "OrderResponse", "", Side.RESPONSE, Set.of("buyername"), "", 0);
    eq(missing("담당자 이메일도 저장", condition, result), List.of());
    eq(missing("담당자 이메일도 보이게", condition, result), List.of("OrderResponse"));
    eq(missing("검색 조건에 담당자 이메일 추가", condition, result), List.of("OrderSearch"));
    eq(missing("검색 조건에 담당자 이메일 추가", SPOTS.get(2)), List.of());
    // 검색 조건이면 조회 쿼리는 받는 이름을 본다: 같이 검색하는 조건이 있는 목록 쿼리만
    FixSpot list = new FixSpot(Kind.SELECT, "selectOrders", "", Side.RESPONSE, Set.of("buyername", "manageremail"), "SELECT A.MANAGER_EMAIL WHERE BUYER_NAME = #{buyerName}", 1);
    FixSpot one = new FixSpot(Kind.SELECT, "selectOrder", "", Side.RESPONSE, Set.of("buyername"), "SELECT A.BUYER_NAME WHERE NO = #{no}", 1);
    for (String said : List.of("검색 조건에 담당자 이메일 추가", "담당자 이메일로 검색되게 해줘", "담당자 이메일 검색 추가", "담당자 이메일로 조회되게 해줘", "주문 목록에서 담당자 이메일로 검색되게", "담당자 이메일 컬럼으로 검색할 수 있게", "담당자 이메일로 검색", "담당자 이메일 필터 넣어줘", "담당자 이메일로 찾을 수 있게", "담당자 이메일로 검색해주세요", "담당자 이메일로 검색이 가능하게", "담당자 이메일로 검색하고 싶어.", "등록자 담당자 이메일로 검색되게", "담당부서로 조회되게", "주문 목록에 담당자 이메일 검색 추가")) {
      eq(Set.copyOf(missing(said, SPOTS.get(0), condition, result, list, one)), Set.of("OrderSearch", "selectOrders"));
    }
    eq(Set.copyOf(missing("담당자 이메일로 검색한 결과에 표시", SPOTS.get(0), condition, result, list, one)), Set.of("OrderSearch", "OrderResponse", "selectOrder"));
    // 때를 말하는 「조회하면 · 새로 조회」 는 검색 조건이 아니다
    for (String said : List.of("주문번호로 조회하면 담당자 이메일도 나오게", "주문번호로 조회할 때 담당자 이메일 추가", "검색 가능한 목록에 담당자 이메일 추가", "목록에 담당자 이메일 컬럼 추가, 검색도 가능하게")) {
      eq(missing(said, SPOTS.get(0), result, one).containsAll(List.of("OrderResponse", "selectOrder")), true);
    }
    eq(missing("담당자 이메일도 저장한 뒤 새로 조회", SPOTS.get(2)), List.of("OrderSaveRequest"));
    // 파라미터와 결과가 같은 VO 는 검색 조건도 본다. 저장하는 말이면 아니다
    FixSpot vo = new FixSpot(Kind.DTO, "OrderVO", "", Side.READ, Set.of("buyername"), "", 0);
    eq(missing("담당자 이메일로 검색되게", vo), List.of("OrderVO"));
    eq(missing("담당자 이메일도 저장", vo), List.of());
    // 필드가 많은 VO 가 있어도 조건이 하나뿐인 목록 쿼리를 짚는다
    FixSpot wide = new FixSpot(Kind.DTO, "OrderVO", "", Side.READ, Set.of("buyername", "orderno", "totalamount", "x", "manageremail"), "buyerName orderNo totalAmount x managerEmail", 0);
    eq(missing("담당자 이메일로 검색되게", SPOTS.get(0), wide, list), List.of("selectOrders"));
    // 목록 쿼리가 이미 조건을 받으면 상세 쿼리를 대신 짚지 않는다
    FixSpot done = new FixSpot(Kind.SELECT, "selectOrders", "", Side.RESPONSE, Set.of("buyername"), "WHERE BUYER_NAME = #{buyerName} AND ORDER_NO = #{orderNo} AND A = #{totalAmount} AND MGR_EMAIL = #{managerEmail}", 1);
    FixSpot detail = new FixSpot(Kind.SELECT, "selectOrder", "", Side.RESPONSE, Set.of("buyername"), "WHERE ORDER_NO = #{orderNo}", 1);
    eq(missing("검색 조건에 담당자 이메일 추가", SPOTS.get(0), done, detail), List.of());
    eq(missing("결제조건 이메일 추가", result, SPOTS.get(2)), List.of("OrderResponse", "OrderSaveRequest"));
    // 지우라는 말이면 없는 것이 맞고, 지울 때 보내라는 말이면 빠진 것이다
    eq(missing("담당자 이메일 삭제", result, SPOTS.get(2)), List.of());
    eq(missing("삭제할 때 담당자 이메일도 넘겨줘", SPOTS.get(2)), List.of("OrderSaveRequest"));
    // 여러 테이블을 한 번에 저장하는 API: 같은 묶음의 필드를 가진 곳만 빠진 것이다
    FixSpot page = new FixSpot(Kind.SCREEN, "Order.vue", "", Side.NONE, null, "form.value.managerEmail; form.buyerName; form.value?.memo; form.dept; row.productCode; row.quantity", 0);
    FixSpot head = new FixSpot(Kind.INSERT, "insertOrder", "", Side.REQUEST, Set.of("buyername", "memo", "dept", "orderid"), "", 1);
    FixSpot line = new FixSpot(Kind.INSERT, "insertItem", "", Side.REQUEST, Set.of("productcode", "quantity", "orderid", "memo"), "", 1);
    eq(FixRank.siblings("managerEmail", List.of(page)), Set.of("buyername", "memo", "dept"));
    eq(missing("담당자 이메일도 저장", page, head, line), List.of("insertOrder"));
    eq(FixRank.siblings("status", List.of(new FixSpot(Kind.SCREEN, "a", "", Side.NONE, null, PAGE, 0))), Set.of("orderno", "x", "totalamount"));
    // 같이 다니는 필드를 모르면 고르지 않는다
    eq(missing("담당자 이메일도 저장", head, line).size(), 2);
    // 두 쪽에서 쓰는 곳
    eq(Side.CONDITION.with(Side.REQUEST), Side.REQUEST);
    eq(Side.REQUEST.with(Side.CONDITION), Side.REQUEST);
    eq(Side.REQUEST.with(Side.RESPONSE), Side.BOTH);
    eq(Side.BOTH.with(Side.RESPONSE), Side.BOTH);
    eq(Side.RESPONSE.with(Side.BOTH), Side.BOTH);
    eq(Side.NONE.with(Side.CONDITION), Side.CONDITION);
    eq(Side.RESPONSE.with(Side.NONE), Side.RESPONSE);
    eq(Side.CONDITION.with(Side.RESPONSE), Side.READ);
    eq(Side.READ.with(Side.REQUEST), Side.BOTH);
    // 옮겨 담는 코드
    eq(FixRank.copied("o.setBuyerName(r.getBuyerName()); o .setMemo(x)"), Set.of("buyername", "memo"));
    eq(FixRank.copied("Order.builder().buyerName(r.name()).memo(x).build()"), Set.of("buyername", "memo", "name", "build", "builder"));
    eq(FixRank.copied("return mapper.select(c)"), Set.of());
    eq(FixRank.javaNames("r.getManagerEmail()").contains("manageremail"), true);
    eq(FixRank.binds("VALUES (SQ.NEXTVAL, #{buyerName}, #{ dto.memo, jdbcType=VARCHAR}, ${tbl})"), Set.of("buyername", "memo", "tbl"));
    eq(FixRank.reads("OrderRepository.findByOrderNo") && !FixRank.reads("OrderRepository.save"), true);
    // 빈 문장이면 받은 차례
    eq(names("", List.of()).get(0), "Order.vue");
    eq(names("", List.of()).get(6), "AuditLog.write");
  }

  static void prompt() {
    List<String> f = List.of("managerEmail");
    List<FixRank.Row> rows = FixRank.rank("담당자 이메일도 저장되게", SPOTS, f);
    FixRank.Prompt p = FixRank.prompt("담당자 이메일도 저장되게", "Order.vue · 저장", SPOTS, rows, List.of(new FixRank.Task("담당자 이메일도 저장되게", f)));
    eq(p.user().contains("[요청]\n담당자 이메일도 저장되게\n"), true);
    eq(p.user().contains("필드 managerEmail: 있음 "), true);
    eq(p.user().contains("없음 1, 2번"), true);
    eq(p.user().contains("── 7번 ──"), true);
    // 많고 길어도 한도를 넘지 않는다
    List<FixSpot> many = new ArrayList<>();
    for (int i = 0; i < 300; i++) many.add(new FixSpot(Kind.SERVICE, "S" + i, "", Side.NONE, null, i + "x".repeat(5000), 1));
    List<FixRank.Row> r = FixRank.rank("저장", many, List.of());
    String u = FixRank.prompt("저장", "s", many, r, List.of(new FixRank.Task("저장", List.of()))).user();
    eq(u.length() < FixRank.ASK_SOURCE + 3000, true);
    eq(FixRank.asked(r), FixRank.ASK_SPOTS);
    eq(u.contains("\n41. "), false);
  }

  static void picks() {
    eq(FixRank.picks("2: DTO 에 필드 추가\n1: 쿼리에 칼럼 추가", 5), List.of(new FixRank.Pick(2, "DTO 에 필드 추가"), new FixRank.Pick(1, "쿼리에 칼럼 추가")));
    eq(FixRank.picks("<think>1: 아님</think>\n- **3번**: `email` 추가\n4) 옮겨 담기\n9: 없는 번호\n3: 또", 5),
        List.of(new FixRank.Pick(3, "email 추가"), new FixRank.Pick(4, "옮겨 담기")));
    eq(FixRank.picks("1, 3번", 5), List.of(new FixRank.Pick(1, ""), new FixRank.Pick(3, "")));
    eq(FixRank.picks("없음", 5), List.of());
    eq(FixRank.picks("필드 2개를 추가해야 합니다.", 5), List.of());
    eq(FixRank.picks("<think>끝나지 않은 생각 1: x", 5), List.of());
    eq(FixRank.picks("", 5), List.of());
  }

  static void spots() {
    Map<String, String> f = Map.of(
        "w/src/views/Order.vue", """
            <template><order-form ref="f"/><button @click="onSave">저장</button></template>
            <script setup>
            import OrderForm from './OrderForm.vue'
            import { saveOrder } from '../api/order'
            // 주문을 저장한다
            const onSave = async () => { await saveOrder({}) }
            </script>
            """,
        "w/src/views/OrderForm.vue", "<template><label>주문자</label><input v-model=\"form.buyerName\"/></template>",
        "w/src/api/order.js", """
            import axios from 'axios'
            /**
             * 주문 저장 API
             * @param o 주문
             */
            export function saveOrder(o) {
              return axios.post('/api/orders', o)
            }
            """);
    FrontFlow flow = new FrontFlow(new FrontFlow.Files() {
      public String text(String p) { return f.get(p); }
      public java.util.Collection<String> all() { return f.keySet(); }
      public java.util.Collection<String> withWord(String w) { return f.keySet(); }
      public List<String> aliases(String from, String spec) { return List.of(); }
      public void check() {}
    }, List.of());
    String start = "w/src/views/Order.vue";
    Map<String, Set<String>> labels = new LinkedHashMap<>();
    List<FrontSpots.Spot> s = FrontSpots.of(flow, start, flow.from(start, f.get(start).indexOf("저장")).calls(), labels);
    List<String> names = new ArrayList<>();
    for (FrontSpots.Spot x : s) names.add(x.spot().name() + "|" + x.spot().about());
    eq(names, List.of("Order.vue|", "OrderForm.vue|", "Order.vue · onSave|주문을 저장한다", "order.js · saveOrder|주문 저장 API"));
    eq(labels, Map.of("주문자", Set.of("buyerName")));
    eq(s.get(3).spot().source().strip().startsWith("export function saveOrder(o) {"), true);
    eq(s.get(3).spot().source().strip().endsWith("}"), true);
    eq(FixRank.related(Set.of("a", "b"), Set.of("a", "b", "c", "d")), true);
    eq(FixRank.related(Set.of("userid", "action", "logtime", "ip"), Set.of("buyername", "orderno", "userid", "x", "y")), false);
    eq(FixRank.related(Set.of("a"), Set.of()), true);
  }

  static void chat() {
    String c = FixRank.chat("담당자 이메일 저장", "Order.vue · 저장", List.of(SPOTS.get(2), SPOTS.get(5)), List.of("필드 추가", ""));
    eq(c.contains("[DTO] OrderSaveRequest\n고칠 것: 필드 추가\nclass OrderSaveRequest"), true);
    eq(c.contains("[등록 쿼리] OrderMapper.xml · insertOrder\nINSERT"), true);
    // 화면 파일 안의 함수는 소스를 두 번 보내지 않는다
    FixSpot page = new FixSpot(Kind.SCREEN, "Order.vue", "", Side.NONE, null, "<script>\nfunction onSave() {}\n</script>", 0);
    FixSpot inside = new FixSpot(Kind.SCRIPT, "Order.vue · onSave", "", Side.NONE, null, "function onSave() {}", 0);
    eq(FixRank.chat("a", "b", List.of(page, inside), List.of("", "")).endsWith("[화면 함수] Order.vue · onSave\n(소스는 위에 있음)\n\n"), true);
    List<FixSpot> many = new ArrayList<>();
    List<String> why = new ArrayList<>();
    for (int i = 0; i < 30; i++) {
      many.add(new FixSpot(Kind.SERVICE, "S" + i, "", Side.NONE, null, i + "x".repeat(20_000), 1));
      why.add("");
    }
    eq(FixRank.chat("a", "b", many, why).length() < 43_000, true);
  }

  public static void main(String[] args) {
    labels();
    fields();
    rank();
    prompt();
    picks();
    spots();
    chat();
    System.out.println("FixRankCheck OK");
  }
}
