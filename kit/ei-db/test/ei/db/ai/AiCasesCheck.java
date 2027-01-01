package ei.db.ai;

import java.util.List;

/** AiCases 점검: 모델마다 달리 적는 표를 읽고, 문제로 적은 경우가 정리에 옮겨졌는지 본다. */
public final class AiCasesCheck {
  private static int bad;

  public static void main(String[] args) {
    String table = """
        되짚어 본 경우입니다.
        | 경우 | 마지막에 남는 것 | 판단 |
        |---|:--|--|
        | 1. 저장을 두 번 누른다 | 두 건이 남는다 (`OrderService.save`) | **문제** |
        | 목록이 비어 있다 | 아무 것도 하지 않는다 | 괜찮음 (문제 없음) |
        """;
    List<AiCases.Row> rows = AiCases.rows(table);
    eq("표", rows, List.of(new AiCases.Row("저장을 두 번 누른다", "두 건이 남는다 (OrderService.save)", true, false), new AiCases.Row("목록이 비어 있다", "아무 것도 하지 않는다", false, false)));
    eq("목록", AiCases.rows("- 취소한 주문 | `a || b` 라 지나간다 | 문제다\n2) 메일 | 보낸다 | 괜찮다\n"), List.of(new AiCases.Row("취소한 주문", "a || b 라 지나간다", true, false), new AiCases.Row("메일", "보낸다", false, false)));
    eq("괜찮지만 문제", AiCases.rows("가 | 나 | 괜찮음, 다만 마감 뒤에는 문제").get(0).bad(), true);
    eq("문제 될 것이 없다", AiCases.rows("가 | 나 | 문제가 될 것이 없음").get(0).bad(), false);
    eq("모르는 것을 괜찮다고 함", AiCases.rows("가 | 배치가 읽는지 확인하지 못했다 | 괜찮음").get(0).bad(), true);
    eq("글", AiCases.rows("더 볼 것이 없다.\n"), List.of());
    // 빈 칸: 남는 것이 없거나 판단이 없다.
    List<AiCases.Row> holes = AiCases.rows("주문이 여럿이다 | - | 괜찮음\n재고가 없다 | 저장된다\n담당자가 없다 | 저장을 막는다 | 괜찮음\n");
    eq("빈 칸", holes.stream().map(AiCases.Row::blank).toList(), List.of(true, true, false));
    List<AiCases.Row> full = AiCases.filled(holes, AiCases.rows("주문이 여럿이다 | 마지막 것만 남는다 | 문제"));
    eq("다시 받은 줄", full, List.of(new AiCases.Row("재고가 없다", "저장된다", true, false), holes.get(2), new AiCases.Row("주문이 여럿이다", "마지막 것만 남는다", true, false)));

    List<AiCases.Row> four = AiCases.rows("가나다 | 1 | 문제\n라마바 | 2 | 문제\n사아자 | 3 | 문제\n차카타 | 4 | 문제\n");
    String md = "- 막는다 [경우 1, 3]\n1. 어떻게 할까요? (경우 4)\n   - 추천: 둔다\n- 경우 2 를 본다\n";
    eq("옮기지 않음", AiCases.missing(four, md), List.of(four.get(1)));
    eq("묶은 번호", AiCases.missing(four, "- a [경우 1~3]\n- b [경우 2번, 경우 4번]"), List.of());
    eq("표시를 뺌", AiCases.bare(md), "- 막는다\n1. 어떻게 할까요?\n   - 추천: 둔다\n- 경우 2 를 본다\n");
    eq("표시 없이 옮김", AiCases.missing(four, "- 라마바 이면 막는다\n"), List.of(four.get(0), four.get(2), four.get(3)));
    eq("늘어놓음", AiCases.listed(List.of(four.get(1)), four), "[경우 2] 라마바 → 2");
    eq("물음", AiCases.asked(List.of(rows.get(0))), List.of("저장을 두 번 누른다: 두 건이 남는다 (OrderService.save). 이대로 두어도 되나요?"));
    if (bad > 0) throw new AssertionError(bad + "개 실패");
    System.out.println("AiCasesCheck OK");
  }

  private static void eq(String what, Object got, Object want) {
    if (want.equals(got)) return;
    bad++;
    System.out.println("실패 " + what + "\n  받음: " + got + "\n  바람: " + want);
  }
}
