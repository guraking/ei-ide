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

    // 복합 PK(문자 + 숫자 둘): 키는 화면이 넣고, 같은 키의 행이 있으면 수정 · 없으면 등록
    HouseGen multi = gen(List.of(
        new Meta.Column("BID_ANC_NO", "VARCHAR2", 20, 0, true, false, false, "공고 번호"),
        new Meta.Column("BID_ANC_RND", "NUMBER", 2, 0, true, false, false, null),
        new Meta.Column("BID_RND", "NUMBER", 2, 0, true, false, false, null),
        new Meta.Column("OPEN_DTM", "VARCHAR2", 14, 0, false, false, true, null),
        new Meta.Column("CREATE_USER_ID", "VARCHAR2", 50, 0, false, false, false, null),
        new Meta.Column("CREATE_DATE", "TIMESTAMP", 11, 0, false, false, false, null),
        new Meta.Column("UPDATE_USER_ID", "VARCHAR2", 50, 0, false, false, true, null),
        new Meta.Column("UPDATE_DATE", "TIMESTAMP", 11, 0, false, false, true, null)), Set.of("BID_ANC_NO"));
    ok(multi.canMake(), "복합 PK 도 만든다");
    String mc = multi.file(HouseGen.Out.CONTROLLER);
    has(mc, "@GetMapping(\"/{bidAncNo}/{bidAncRnd}/{bidRnd}\")", "상세 주소에 키 셋");
    has(mc, "@PutMapping(\"/{bidAncNo}/{bidAncRnd}/{bidRnd}/delete\")", "삭제 주소에 키 셋");
    has(mc, "@PathVariable String bidAncNo, @PathVariable Integer bidAncRnd, @PathVariable Integer bidRnd", "키 형식");
    has(mc, "args.setBidRnd(bidRnd);", "수정은 주소의 키로");
    no(mc, "IdOnlyResponse", "새 키가 없으면 키 응답도 없다");
    no(mc, "(null);", "본문 키를 지우지 않는다");
    String mt = multi.file(HouseGen.Out.TRX_SERVICE);
    has(mt, "public void saveOrderItem(", "복합 PK 저장");
    has(mt, "orderItemMapper.selectOrderItem(args.getBidAncNo(), args.getBidAncRnd(), args.getBidRnd()) == null", "있는지 보고 가른다");
    no(mt, "IdGenUtil", "새 키를 만들지 않는다");
    no(mt, "StringUtils", "쓰지 않는 import");
    has(mt, "public void deleteOrderItem(String bidAncNo, Integer bidAncRnd, Integer bidRnd)", "삭제 인자");
    String mm = multi.file(HouseGen.Out.MAPPER);
    has(mm, "selectOrderItem(@Param(\"bidAncNo\") String bidAncNo, @Param(\"bidAncRnd\") Integer bidAncRnd, @Param(\"bidRnd\") Integer bidRnd)", "매퍼 키 인자");
    String ma = multi.file(HouseGen.Out.SAVE_ARGS);
    has(ma, "!StringUtils.hasText(bidAncNo)", "문자 키 필수");
    has(ma, "bidRnd == null", "숫자 키 필수");
    has(ma, "import org.springframework.util.StringUtils;", "필수 검사 import");
    Document md = parse(multi.file(HouseGen.Out.XML));
    String mdel = md.getElementsByTagName("delete").item(0).getTextContent();
    has(mdel, "WHERE BID_ANC_NO = #{bidAncNo}", "삭제 첫 키");
    has(mdel, "AND BID_RND = #{bidRnd}", "삭제 셋째 키");
    String mup = ((Element) md.getElementsByTagName("update").item(0)).getTextContent();
    has(mup, "AND BID_ANC_RND = #{vo.bidAncRnd}", "수정 키");
    no(mup, "SET BID_ANC_NO", "키는 바꾸지 않는다");
    no(mup, ", BID_RND =", "키는 바꾸지 않는다");
    String mone = ((Element) md.getElementsByTagName("select").item(2)).getTextContent();
    has(mone, "AND " + Names.alias("TB_ABC_ORDER_ITEM") + ".BID_RND = #{bidRnd}", "상세 키");

    // 숫자 PK 하나도 화면이 넣는 키로 만든다
    HouseGen num = gen(List.of(
        new Meta.Column("ITEM_NO", "NUMBER", 12, 0, true, false, false, null),
        new Meta.Column("ITEM_NAME", "VARCHAR2", 200, 0, false, false, true, null)), Set.of());
    ok(num.canMake(), "숫자 PK");
    has(num.file(HouseGen.Out.CONTROLLER), "@PathVariable Long itemNo", "숫자 키 형식");
    // 문자 PK 하나는 그대로 새 키
    has(g.file(HouseGen.Out.TRX_SERVICE), "IdGenUtil.getNewId()", "문자 PK 하나는 새 키");
    has(g.file(HouseGen.Out.CONTROLLER), "args.setItemId(null);", "등록은 새 키");
    // PK 없는 표 · 키 말고 수정할 칼럼이 없는 표는 만들지 않는다
    ok(!gen(List.of(new Meta.Column("ITEM_NAME", "VARCHAR2", 200, 0, false, false, true, null)), Set.of()).canMake(), "PK 없음");
    ok(!gen(List.of(new Meta.Column("A_ID", "VARCHAR2", 20, 0, true, false, false, null),
        new Meta.Column("B_ID", "VARCHAR2", 20, 0, true, false, false, null)), Set.of()).canMake(), "키뿐인 표");

    // 다른 이름의 등록 · 수정 칼럼(SYS_FRST_REG_* · SYS_LAST_CHG_*)도 표 기준으로 알아본다
    HouseGen sys = gen(List.of(
        new Meta.Column("BID_ANC_NO", "VARCHAR2", 20, 0, true, false, false, null),
        new Meta.Column("OPEN_DTM", "VARCHAR2", 14, 0, false, false, true, null),
        new Meta.Column("sys_frst_reg_ts", "TIMESTAMP", 29, 6, false, false, false, null),
        new Meta.Column("sys_frst_reg_userid", "VARCHAR2", 20, 0, false, false, false, null),
        new Meta.Column("sys_last_chg_ts", "TIMESTAMP", 29, 6, false, false, false, null),
        new Meta.Column("sys_last_chg_userid", "VARCHAR2", 20, 0, false, false, false, null)), Set.of());
    String st = sys.file(HouseGen.Out.TRX_SERVICE);
    has(st, "args.setSysLastChgUserid(userId);", "수정자는 그 칼럼에");
    has(st, "args.setSysFrstRegUserid(userId);", "등록자는 그 칼럼에");
    no(st, "setCreateUserId", "부모 setter 를 쓰지 않는다");
    no(st, "setUpdateUserId", "부모 setter 를 쓰지 않는다");
    String sr = sys.file(HouseGen.Out.SAVE_REQUEST);
    no(sr, "sysFrstReg", "화면 입력에 등록 칼럼 없음");
    no(sr, "sysLastChg", "화면 입력에 수정 칼럼 없음");
    String sa = sys.file(HouseGen.Out.SAVE_ARGS);
    has(sa, "private String sysFrstRegUserid;", "저장 인자에 등록자 필드");
    has(sa, "private Instant sysLastChgTs;", "저장 인자에 수정 시각 필드");
    no(sa, "sysFrstRegUserid ==", "등록자는 필수 검사 안 함");
    no(sa, "hasText(sysFrstRegUserid)", "등록자는 필수 검사 안 함");
    has(sys.file(HouseGen.Out.VIEW_MODEL), "sysLastChgTs", "화면 모델에는 보인다");
    Document sd = parse(sys.file(HouseGen.Out.XML));
    String sup = ((Element) sd.getElementsByTagName("update").item(0)).getTextContent();
    no(sup, "SYS_FRST_REG", "수정은 등록 칼럼을 건드리지 않는다");
    has(sup, "SYS_LAST_CHG_TS = (CURRENT_TIMESTAMP AT TIME ZONE 'UTC')", "수정 시각은 UTC 현재");
    has(sup, "SYS_LAST_CHG_USERID = #{vo.sysLastChgUserid}", "수정자");
    String sin = ((Element) sd.getElementsByTagName("insert").item(0)).getTextContent();
    has(sin, "(CURRENT_TIMESTAMP AT TIME ZONE 'UTC')", "등록 시각은 UTC 현재");
    has(sin, "#{vo.sysFrstRegUserid}", "등록자");
    has(sys.file(HouseGen.Out.XML), "ORDER BY T.SYS_FRST_REG_TS DESC", "등록 시각 역순");
    // 앱 공통 이름 표는 전처럼 부모 setter
    has(g.file(HouseGen.Out.TRX_SERVICE), "args.setUpdateUserId(userId);", "앱 공통 수정자");
    no(g.file(HouseGen.Out.SAVE_ARGS), "createUserId", "앱 공통 등록자는 부모가 가진다");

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
