package ei.db.ai;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** AiNames · AiSource.has · AiSource.absent 자체 점검. */
public final class AiNamesCheck {
  public static void main(String[] args) throws Exception {
    // 계획의 할 일: 별칭 · 상수라고 적은 줄은 뺀다.
    eq(AiNames.stored("TB_STOCK 에서 EXPIRE_DATE 를 읽는다. REMAIN_DAYS 별칭을 붙인다."), Set.of("TB_STOCK", "EXPIRE_DATE"));
    eq(AiNames.stored("STATUS_DONE 상수를 쓴다\nDUE_DATE 칼럼을 조회한다"), Set.of("DUE_DATE"));
    eq(AiNames.stored("orderNo 와 OrderDto 를 쓴다"), Set.of());
    eq(AiNames.stored("SELECT DUE_DATE AS DUE_DT"), Set.of());

    // 화면이 새로 묶는 필드.
    String vue = "<td v-for=\"o in rows\" :key=\"o.orderNo\">{{ o.orderNo }} {{ fmt(o.dueDate) }}</td>";
    eq(AiNames.bound(vue, vue.replace("</td>", " {{ o.remainDays }} {{ 'a.txt' }} {{ rows.length }}</td>")), Set.of("remainDays"));
    eq(AiNames.bound(vue, vue + "<b :class=\"{ late: o.overdue }\" v-if=\"o.remain?.days > 0\">"), Set.of("overdue", "remain", "days"));
    eq(AiNames.bound("", "columns: [{ field: 'remainDays' }, { prop: \"x1\" }]"), Set.of("remainDays", "x1"));
    eq(AiNames.bound("", "<i>{{ form.memo }}</i><script>const form = reactive({ memo: '' })</script>"), Set.of());
    eq(AiNames.bound("", "{{ o.toFixed(2) }} {{ $t('a.b.c') }}"), Set.of());
    eq(AiNames.bound(vue, vue), Set.of());

    // 매퍼가 새로 쓰는 파라미터 · 필드.
    eq(AiNames.properties("#{p.orderNo}", "#{p.orderNo} AND A = #{p.dueFrom, jdbcType=DATE} <result property=\"remainDays\"/>"), Set.of("dueFrom", "remainDays"));
    eq(AiNames.properties("", "<foreach collection=\"ids\" item=\"id2\">#{id2}</foreach> #{0} #{param1} #{_parameter}"), Set.of());

    // 조회하던 칼럼 · 쿼리를 AI 가 지운 것. 조각으로 옮긴 것은 지운 것이 아니다.
    String q = "<mapper><select id=\"list\">SELECT a.ORDER_NO AS orderNo, a.DUE_DATE AS dueDate FROM TB_ORDER a WHERE a.USE_YN = 'Y'</select><select id=\"one\">SELECT 1</select></mapper>";
    eq(AiNames.dropped(q, q.replace(", a.DUE_DATE AS dueDate", "")), List.of("list: DUE_DATE", "list: dueDate"));
    eq(AiNames.dropped(q, q.replace("AS dueDate", "AS dueDate, a.MEMO AS memo")), List.of());
    eq(AiNames.dropped(q, q.replace("<select id=\"one\">SELECT 1</select>", "")), List.of("one"));
    eq(AiNames.dropped(q, q.replace("a.DUE_DATE AS dueDate", "<include refid=\"d\"/>").replace("<mapper>", "<mapper><sql id=\"d\">a.DUE_DATE AS dueDate</sql>")), List.of());
    // 소수의 끝자리는 칼럼이 아니다.
    String days = q.replace("a.USE_YN = 'Y'", "a.USE_YN = 'Y' AND a.DUE_DATE <= SYSDATE + 0.99999");
    eq(AiNames.dropped(days, days.replace("0.99999", "1")), List.of());
    // get · set 을 붙인 이름과 대소문자만 다른 이름은 남은 것이다.
    eq(AiNames.dropped(q, q.replace("AS dueDate", "AS getDueDate").replace("a.DUE_DATE", "a.due_date")), List.of());

    String dto = "class A {\n  private boolean isOverdue;\n  public boolean isOverdue() { return isOverdue; }\n}";
    eq(AiNames.isFields("class A {}", dto), List.of("isOverdue"));
    eq(AiNames.isFields("class A {}", dto.replace("private boolean isOverdue", "private boolean overdue")), List.of());
    eq(AiNames.isFields("class A {}", dto.replace("boolean isOverdue()", "boolean getIsOverdue()")), List.of());
    eq(AiNames.isFields("class A {\n  private boolean isUse;\n}", dto), List.of());
    eq(AiNames.isFields("", "@Data\nclass A {\n  private boolean isLate;\n}"), List.of("isLate"));

    Path dir = Files.createTempDirectory("ainames");
    Files.writeString(dir.resolve("OrderDto.java"), "class OrderDto { /** 납기일자 */ String dueDate; }");
    Files.writeString(dir.resolve("OrderMapper.xml"), "<mapper namespace=\"a\"><!-- 주문 목록 조회 화면에서 쓰는 쿼리이며 사용자 이름과 배송 날짜를 읽는다 --><select id=\"x\">SELECT USER_NM, SHIP_DATE FROM TB_ORDER</select></mapper>");
    AiSource s = new AiSource(List.of(dir));
    // 색인하기 전에는 없다고 하지 않는다.
    eq(s.has("TB_STOCK"), true);
    eq(s.absent("재고 목록").words(), List.of());
    s.refresh(() -> false, t -> {});
    eq(s.has("TB_ORDER"), true);
    eq(s.has("tb_order"), true);
    eq(s.has("TB_STOCK"), false);
    eq(s.absent("주문 목록에 유통기한이 지났는지 표시해줘").words(), List.of("유통기한"));
    eq(s.absent("재고 목록에 납기일자를 보여줘").words(), List.of("재고"));
    // 계산해서 보일 값 · 화면에 새로 만들 것은 소스에 없어도 묻지 않는다.
    eq(s.absent("주문 목록에 납기일이 지났는지와 남은 일수를 표시해줘. 지연여부는 빨간색 배지로.").words(), List.of());
    // 짧게 시킨 일은 소스에 없는 말로 보지 않는다.
    for (String ask : List.of("수정해줘 속도 개선", "속도 개선해줘", "성능 튜닝해줘", "에러 고쳐줘", "버그 고쳐줘", "컬럼 추가해줘", "분석해줘", "주석 달아줘", "주석도 달아줘", "필수 체크 추가해줘", "이거 왜 느려?", "쿼리 최적화", "중복 제거해줘", "리팩토링 해줘", "정리 좀 해줘", "원본 그대로 두고 속도만 개선"))
      eq(s.absent(ask).words(), List.of());
    // 하나도 안 나오면 다른 것을 묻는 질문일 수 있다.
    for (String ask : List.of("주문 목록에서 상세 팝업 열어줘", "주문 등록 화면에 저장 버튼 넣어줘", "주문 목록에 로딩 스피너 넣어줘", "주문 조회 조건 초기화 버튼 추가해줘", "주문 목록 인쇄 기능 넣어줘")) eq(s.absent(ask).words(), List.of());
    eq(s.absent("재고 목록에 유통기한이 지났는지 표시해줘"), new AiSource.Absent(List.of("재고", "유통기한"), true));
    eq(s.absent("주문 목록에 유통기한이 지났는지 표시해줘").all(), false);

    eq(AiNames.unknown(List.of("TB_ORDER", "TB_ORDER.REMAIN_DAYS", "TB_STOCK"), s::has, List.of("remainDays 필드")), List.of("TB_ORDER.REMAIN_DAYS", "TB_STOCK"));
    eq(AiNames.unknown(List.of("TB_STOCK"), s::has, List.of("새 테이블 tb_stock 을 만든다")), List.of());
    // 필드는 게터 · 칼럼 이름으로만 나와도 있는 것이다.
    eq(AiNames.unknown(List.of("userNm", "shipDate", "remainDays", "late"), s::has, List.of("int getRemainDays()", "boolean isLate()")), List.of());
    eq(AiNames.unknown(List.of("remainDays"), s::has, List.of("remainDaysText")), List.of("remainDays"));

    // 너무 커서 색인하지 않은 매퍼에만 있는 이름도 있는 이름이다.
    Files.writeString(dir.resolve("BigMapper.xml"), " ".repeat((int)AiSource.MAX_FILE_BYTES) + "TB_BIG ");
    s.refresh(() -> false, t -> {});
    eq(s.has("TB_BIG"), true);
    eq(s.has("TB_BI"), false);
    System.out.println("AiNamesCheck 통과");
  }

  private static void eq(Object got, Object want) {
    if (!Objects.equals(got, want)) throw new AssertionError("got " + got + "\nwant " + want);
  }
}
