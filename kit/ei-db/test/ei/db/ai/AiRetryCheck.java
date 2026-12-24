package ei.db.ai;

import java.util.List;

/** AiRetry 점검. */
public final class AiRetryCheck {
  public static void main(String[] args) {
    eq(AiRetry.ask("목록 쿼리", List.of(), List.of(), List.of(), List.of()), "");
    String sql = AiRetry.ask("건수 고쳐줘", List.of(), List.of(), List.of("TB_ITEM.STATUS_CD"), List.of("TB_ITEM: ITEM_ID, STEP_CD"));
    has(sql, "TB_ITEM.STATUS_CD", "TB_ITEM: ITEM_ID, STEP_CD");
    eq(sql.contains("메서드는 소스에 없다"), false);
    String code = AiRetry.ask("이벤트 발행해줘", List.of("fire"), List.of("EventUtil.fire → 실제: publish(String)"), List.of(), List.of());
    has(code, "EventUtil.fire → 실제: publish(String)");
    eq(code.contains("DB 에 없다"), false);

    // 사용자가 적은 이름은 새로 만들려는 것
    eq(AiRetry.ask("tb_item 에 remark칼럼 추가하고 조회", List.of(), List.of(), List.of("TB_ITEM.REMARK"), List.of()), "");
    eq(AiRetry.ask("EventUtil 에 fire() 만들어줘", List.of("fire"), List.of("x"), List.of(), List.of()), "");
    eq(AiRetry.ask("REMARK_CD 로 조회", List.of(), List.of(), List.of("TB_ITEM.REMARK"), List.of()).isEmpty(), false);
    has(AiRetry.ask("REMARK 추가", List.of(), List.of(), List.of("TB_ITEM.REMARK", "TB_NOPE"), List.of()), "TB_NOPE");
    eq(AiRetry.ask("REMARK 추가", List.of(), List.of(), List.of("TB_ITEM.REMARK", "TB_NOPE"), List.of()).contains("REMARK"), false);
    System.out.println("AiRetryCheck 통과");
  }

  private static void has(String text, String... parts) {
    for (String p : parts) if (!text.contains(p)) throw new AssertionError(p + " 없음\n" + text);
  }

  private static void eq(Object now, Object want) {
    if (!now.equals(want)) throw new AssertionError(now + " ≠ " + want);
  }
}
