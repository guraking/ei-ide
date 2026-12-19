package local.bootservers;

import java.util.List;

/** MoaAiText 자체 점검. 실패하면 예외로 끝난다. */
public final class MoaAiTextCheck {

    public static void main(String[] args) {
        eq(MoaAiText.regex("\\d{8}"), "\\d{8}");
        eq(MoaAiText.regex("```regex\nORD-\\d{8}\n```\n설명"), "ORD-\\d{8}");
        eq(MoaAiText.regex("<think>음</think>\n정규식: `ORD-\\d+`"), "ORD-\\d+");
        eq(MoaAiText.regex("/ab\\/c/gi"), "ab\\/c");
        eq(MoaAiText.regex("/^\\d+$/m"), "^\\d+$");
        // 플래그 없는 /경로/ 는 패턴 그대로
        eq(MoaAiText.regex("/users/"), "/users/");
        eq(MoaAiText.regex("\"\\\\d+\\\"x\""), "\\d+\"x");
        eq(MoaAiText.regex("   \n  "), null);
        eq(MoaAiText.regex(null), null);

        eq(MoaAiText.regexProblem(null, 3, false), null);
        eq(MoaAiText.regexProblem(null, 0, true), null);
        eq(MoaAiText.regexProblem(null, 0, false), "테스트 문자열에서 매치가 0개");
        eq(MoaAiText.regexProblem(" 문법 오류(x) ", 0, false), "문법 오류(x)");
        String q = MoaAiText.regexQuestion("숫자", "Java", "a1", "\\d", "0개");
        check(q.contains("지난 답 \\d") && q.contains("테스트 문자열") && q.contains("문법: Java"), q);
        check(!MoaAiText.regexQuestion("숫자", "Java", " ", null, null).contains("테스트 문자열"), "빈 시험 글");

        eq(MoaAiText.code("설명\n```javascript\nconsole.table(data);\n```\n끝"), "console.table(data);\n");
        eq(MoaAiText.code("console.log(1)"), "console.log(1)\n");
        eq(MoaAiText.code("```\n\n```"), null);
        String big = "x".repeat(MoaAiText.SAMPLE_LIMIT + 10);
        String js = MoaAiText.jsQuestion("묶기", true, List.of("A", "B"), big);
        check(js.contains("TypeScript") && js.contains("A, B") && js.contains("줄임") && js.length() < big.length() + 200, "js 질문");
        check(MoaAiText.jsQuestion("묶기", false, List.of(), "").contains("없음"), "빈 데이터");
        System.out.println("MoaAiTextCheck 통과");
    }

    private static void eq(Object actual, Object expected) {
        check(java.util.Objects.equals(actual, expected), "기대 " + expected + " 실제 " + actual);
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError(what);
        }
    }
}
