package ei.db.gen;

import ei.db.Meta;

import java.io.StringReader;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

/** 기능 묶음 만들기 (만도) 자체 점검: java -cp out:test-out ei.db.gen.HouseGenCheck (인자를 주면 만든 글을 찍는다) */
public class HouseGenCheck {
  static void eq(Object a, Object b) { if (!Objects.equals(a, b)) throw new AssertionError(a + " != " + b); }
  static void ok(boolean v, String what) { if (!v) throw new AssertionError(what); }
  static void no(String text, String part, String what) { ok(!text.contains(part), what + ": " + part); }
  static void has(String text, String part, String what) { ok(text.contains(part), what + ": " + part); }

  static Document parse(String xml) throws Exception {
    String noDoctype = xml.replaceAll("<!DOCTYPE[^>]*>", "");
    return DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new InputSource(new StringReader(noDoctype)));
  }

  /** 문자 PK 하나 · 감사 칼럼 넷 · 필수 칼럼 · 날짜 · 숫자 · 참거짓. */
  static final List<Meta.Column> ITEM = List.of(
      new Meta.Column("ITEM_ID", "VARCHAR2", 50, 0, true, false, false, "품목 ID"),
      new Meta.Column("ITEM_NAME", "VARCHAR2", 200, 0, false, false, false, "품목명"),
      new Meta.Column("QTY", "NUMBER", 8, 0, false, false, true, "수량"),
      new Meta.Column("BIG_QTY", "NUMBER", 12, 0, false, false, true, null),
      new Meta.Column("RATE", "NUMBER", 5, 2, false, false, true, "비율"),
      new Meta.Column("USE_YN", "NUMBER", 1, 0, false, false, true, "사용"),
      new Meta.Column("DUE_DATE", "DATE", 7, 0, false, false, true, "납기"),
      new Meta.Column("CREATE_USER_ID", "VARCHAR2", 50, 0, false, false, false, null),
      new Meta.Column("CREATE_DATE", "TIMESTAMP", 11, 0, false, false, false, null),
      new Meta.Column("UPDATE_USER_ID", "VARCHAR2", 50, 0, false, false, true, null),
      new Meta.Column("UPDATE_DATE", "TIMESTAMP", 11, 0, false, false, true, null));

  static HouseGen gen(List<Meta.Column> cols, Set<String> search) {
    return new HouseGen(new HouseGen.Spec("TB_ABC_ORDER_ITEM", cols, "com.example.plm", "abc", "com.example.plm.abc.order",
        "OrderItem", "/order/order-item", "주문 > 품목", search));
  }

  public static void main(String[] args) throws Exception {
    eq(HouseGen.coreName("TB_ABC_ORDER_ITEM", "abc"), "ORDER_ITEM");
    eq(HouseGen.defaultUrl("ORDER_ITEM"), "/order-item");

    HouseGen g = gen(ITEM, Set.of("ITEM_NAME", "DUE_DATE", "QTY"));
    ok(g.canMake(), "문자 PK 하나면 만든다");
    if (args.length > 0) {
      for (HouseGen.Out o : HouseGen.Out.values()) System.out.println("==== " + o + "\n" + g.file(o));
    }

    // 파일 자리
    eq(g.type(HouseGen.Out.CONTROLLER), "com.example.plm.abc.order.rest.ui.OrderItemController");
    eq(g.type(HouseGen.Out.MAPPER), "com.example.plm.abc.order.mapper.OrderItemMapper");

    // 당사 공통 클래스는 설정 두 값으로 만든다
    String ctl = g.file(HouseGen.Out.CONTROLLER);
    has(ctl, "package com.example.plm.abc.order.rest.ui;", "컨트롤러 패키지");
    has(ctl, "import com.example.plm.abc.core.consts.PlmAbcConstants;", "상수 import");
    has(ctl, "PlmAbcConstants.REST_ABC + \"/order/order-item\"", "REST 주소");
    has(ctl, "extends AbcBaseController", "기반 컨트롤러");
    has(ctl, "@PostMapping(\"/search\")", "목록은 POST /search");
    has(ctl, "@PutMapping(\"/{itemId}/delete\")", "삭제는 PUT");
    has(ctl, "주문 > 품목 > 목록 조회", "API 설명 메뉴 경로");
    no(ctl, "@DeleteMapping", "삭제에 DELETE 를 쓰지 않는다");
    for (HouseGen.Out o : HouseGen.Out.values()) {
      String text = g.file(o);
      no(text, "mando", "회사 이름이 박히지 않는다 " + o);
      no(text, "dxplm", "회사 패키지가 박히지 않는다 " + o);
      no(text, "gpm", "회사 앱 이름이 박히지 않는다 " + o);
      no(text, ".stream()", "람다 대신 반복문 " + o);
      if (o != HouseGen.Out.XML) {
        int open = text.length() - text.replace("{", "").length();
        int close = text.length() - text.replace("}", "").length();
        eq(open + " " + o, close + " " + o);
      }
    }

    // 엔티티 형
    String entity = g.file(HouseGen.Out.ENTITY);
    has(entity, "private String itemId;", "문자");
    has(entity, "private Integer qty;", "9자리 이하 정수");
    has(entity, "private Long bigQty;", "10자리 이상 정수");
    has(entity, "private BigDecimal rate;", "소수");
    has(entity, "private Boolean useYn;", "NUMBER(1)");
    has(entity, "private Instant dueDate;", "날짜");
    has(entity, "import java.math.BigDecimal;", "BigDecimal import");
    has(entity, "private String createUserId;", "엔티티는 감사 칼럼도 가진다(목록 · 상세에 내려 준다)");

    // 저장 인자 검증: PK · 감사 칼럼 · 널 허용은 빼고 NOT NULL 만
    String argsText = g.file(HouseGen.Out.SAVE_ARGS);
    has(argsText, "품목명을(를) 입력해 주세요.", "필수 칼럼");
    no(argsText, "품목 ID을(를)", "PK 는 필수 검사에서 뺀다");
    no(argsText, "createUserId", "감사 칼럼은 부모에 있다");

    // 저장은 키 유무로 등록/수정을 가른다
    String trx = g.file(HouseGen.Out.TRX_SERVICE);
    has(trx, "@Transactional", "트랜잭션");
    has(trx, "StringUtils.hasText(args.getItemId())", "키 유무 분기");
    has(trx, "IdGenUtil.getNewId()", "새 키");
    eq(trx.split("getUserId\\(\\)", -1).length - 1, 1);

    // 검색 조건: 날짜는 From/To
    String crit = g.file(HouseGen.Out.CRITERIA);
    has(crit, "dueDateFrom", "날짜 시작");
    has(crit, "dueDateTo", "날짜 끝");
    has(crit, "itemName", "문자 검색");

    // 매퍼 XML
    String xml = g.file(HouseGen.Out.XML);
    Document doc = parse(xml);
    Element root = doc.getDocumentElement();
    eq(root.getAttribute("namespace"), "com.example.plm.abc.order.mapper.OrderItemMapper");
    eq(doc.getElementsByTagName("select").getLength(), 3);
    eq(doc.getElementsByTagName("insert").getLength(), 1);
    eq(doc.getElementsByTagName("update").getLength(), 1);
    eq(doc.getElementsByTagName("delete").getLength(), 1);
    NodeList statements = root.getChildNodes();
    for (int i = 0; i < statements.getLength(); i++) {
      if (!(statements.item(i) instanceof Element e) || e.getTagName().equals("sql")) continue;
      has(e.getTextContent(), "/* OrderItemMapper." + e.getAttribute("id") + " */", "쿼리마다 매퍼 · id 주석");
    }
    has(xml, "<![CDATA[>=]]>", "부등호는 CDATA");
    has(xml, "<![CDATA[<]]>", "부등호는 CDATA");
    has(xml, "(CURRENT_TIMESTAMP AT TIME ZONE 'UTC')", "현재 시각은 UTC");
    no(xml, "SYSDATE", "SYSDATE 금지");
    no(xml, " JOIN ", "ANSI 조인 금지");
    has(xml, "Core.pagingSql", "서버 페이징");
    has(xml, "SELECT COUNT(1)", "건수 쿼리");
    has(xml, "DELETE FROM TB_ABC_ORDER_ITEM", "삭제");
    String update = ((Element) doc.getElementsByTagName("update").item(0)).getTextContent();
    no(update, "CREATE_USER_ID", "수정은 만든 사람을 건드리지 않는다");
    no(update, "CREATE_DATE", "수정은 만든 날을 건드리지 않는다");

    // 문자 PK 하나가 아니면 만들지 않는다
    ok(!gen(List.of(
        new Meta.Column("ORDER_ID", "VARCHAR2", 50, 0, true, false, false, null),
        new Meta.Column("LINE_NO", "NUMBER", 4, 0, true, false, false, null),
        new Meta.Column("ITEM_NAME", "VARCHAR2", 200, 0, false, false, true, null)), Set.of()).canMake(), "복합 PK");
    ok(!gen(List.of(
        new Meta.Column("ITEM_NO", "NUMBER", 12, 0, true, false, false, null),
        new Meta.Column("ITEM_NAME", "VARCHAR2", 200, 0, false, false, true, null)), Set.of()).canMake(), "숫자 PK");

    // 감사 칼럼이 없는 표, 검색 칸 없음
    HouseGen plain = gen(List.of(
        new Meta.Column("ITEM_ID", "VARCHAR2", 50, 0, true, false, false, null),
        new Meta.Column("ITEM_NAME", "VARCHAR2", 200, 0, false, false, true, null)), Set.of());
    Document plainDoc = parse(plain.file(HouseGen.Out.XML));
    eq(plainDoc.getElementsByTagName("select").getLength(), 3);
    for (HouseGen.Out o : HouseGen.Out.values()) ok(!plain.file(o).isBlank(), "빈 파일 " + o);

    System.out.println("HouseGenCheck OK");
  }
}
