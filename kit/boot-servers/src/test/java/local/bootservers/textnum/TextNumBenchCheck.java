package local.bootservers.textnum;

import local.bootservers.lambda.LambdaBench;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Java 문자열 · 숫자 작업대 점검: 예제 파일 모양, 입력 값 · 파라미터 읽기, 코드 엮기 · 줄 번호, AI 답 읽기.
 * 이 점검을 돌리는 JDK 로 예제를 모두 실행한다: 컴파일되고, 입력 값마다 결과 줄이 하나씩 나오고, 예외 줄이 아닌 줄이 하나는 있어야 한다.
 * 아규먼트로 파일 번호(1~15)를 주면 그 파일 예제만 실행하고 결과 테이블을 찍는다(예제 쓸 때 확인용).
 */
public final class TextNumBenchCheck {

    private static final int WORKERS = 8;
    private static final int MIN_EXAMPLES = 300;
    private static int failures;

    public static void main(String[] args) throws Exception {
        shapes();
        harness();
        aiText();
        Path java = LambdaBench.javaIn(Path.of(System.getProperty("java.home")), System.getProperty("os.name").startsWith("Windows"));
        if (java == null || Runtime.version().feature() < LambdaBench.MIN_FEATURE) {
            System.out.println("이 JDK 로는 실행 점검을 못 해 건너뜀");
        } else {
            runs(java);
            examples(java, args.length > 0 ? Integer.parseInt(args[0]) : 0);
        }
        if (failures > 0) {
            System.out.println("TextNumBenchCheck 실패 " + failures + "건");
            System.exit(1);
        }
        System.out.println("TextNumBenchCheck 통과");
    }

    private static void shapes() {
        List<TextNumExamples.Example> list = TextNumExamples.parse("""
                ## 포맷
                ### 콤마
                > 첫 줄
                > 둘째 줄
                @입력 Long v
                --- 코드
                String result = String.format("%,d", v);
                --- 값
                1234
                "  x "

                ### 파라미터 없음
                @입력
                @결과 a, b
                --- 코드
                int a = 1;
                int b = 2;
                """);
        check(list.size() == 2, "예제 두 개: " + list.size());
        TextNumExamples.Example first = list.get(0);
        check(first.description().equals("첫 줄 둘째 줄"), "설명 이어 붙임: " + first.description());
        check(first.params().equals("Long v") && first.results().equals("result"), "기본 결과 변수: " + first.results());
        check(first.values().equals("1234\n\"  x \""), "값 영역 앞뒤 빈 줄만 뗌: " + first.values());
        check(list.get(1).params().isEmpty() && list.get(1).values().isEmpty(), "파라미터 없음");
        failsParse("### 제목\n--- 코드\nint a = 1;\n", "그룹 없는 예제");
        failsParse("## 그룹\n### 제목\n--- 값\n1\n", "코드 없는 예제");
        failsParse("## 그룹\n### 제목\n--- 코드\nString result = v;\n", "값 없는 예제");
        failsParse("## 그룹\n### 제목\n@입력 List<String> v\n--- 코드\nString result = \"\";\n--- 값\n1\n", "모르는 타입");
        failsParse("## 그룹\n### 제목\n@입력 int a, int b\n--- 코드\nint result = a;\n--- 값\n1\n", "값 개수 틀림");

        check(TextNumBench.params("BigDecimal v, int scale").size() == 2, "파라미터 둘");
        fails(() -> TextNumBench.params("int a, long a"), "파라미터 이름 겹침");
        fails(() -> TextNumBench.params("String moaRow"), "moa 로 시작하는 파라미터 이름");
        fails(() -> TextNumBench.values("x".repeat(TextNumBench.MAX_LINE + 1), 1), "너무 긴 입력 값");
        fails(() -> TextNumBench.results("타입"), "예약한 결과 이름");
        fails(() -> TextNumBench.results("moaRow"), "moa 로 시작하는 결과 이름");
        check(TextNumBench.values("\n1\n\n2\n", 1).size() == 2, "빈 줄 건너뜀");
        check(TextNumBench.values("", 0).size() == 1, "파라미터 없으면 한 번");
        fails(() -> TextNumBench.values(" \n", 1), "입력 값 없음");
        check(TextNumBench.values("a|b", 1).get(0).equals("a|b"), "파라미터 하나면 | 도 값");
        check(TextNumBench.literal("a\"b\\u0041\n").equals("\"a\\\"b\\\\u0041\\n\""), "리터럴: " + TextNumBench.literal("a\"b\\u0041\n"));
        check(TextNumBench.primitive("int result = 3;", "result").equals("int"), "기본 타입 선언");
        check(TextNumBench.primitive("Integer result = 3;", "result").isEmpty(), "박싱 타입 선언");
        check(TextNumBench.primitive("int result;\nresult = 3;", "result").equals("int"), "나중에 넣는 기본 타입 선언");
    }

    private static void harness() {
        TextNumBench.Harness h = TextNumBench.harness(TextNumBench.params("Long v"), List.of("result"), "String result = \"\" + v;\nint n = 1;",
                List.of("1"));
        String[] lines = h.prep().split("\n", -1);
        check(lines[h.codeStart() - 1].equals("String result = \"\" + v;") && h.codeLines() == 2, "코드 첫 줄 위치: " + h.codeStart());
        check(TextNumBench.codeLines("준비 " + (h.codeStart() + 1) + "줄: error", h).equals("코드 2줄: error"), "줄 번호 바꿈");
        check(TextNumBench.codeLines("준비 1줄: error", h).equals("작업대 코드: error"), "코드 밖 줄");
    }

    private static void aiText() {
        TextNumAiText.Made m = TextNumAiText.made("""
                <think>생각</think>
                입력: BigDecimal v, int scale
                결과: result
                ```java
                BigDecimal result = v.setScale(scale, RoundingMode.HALF_UP);
                ```
                ```text
                1.25 | 1
                null | 0
                ```
                """);
        check(m != null && m.params().equals("BigDecimal v, int scale") && m.results().equals("result")
                && m.code().startsWith("BigDecimal result") && m.values().equals("1.25 | 1\nnull | 0"), "AI 코드 답: " + m);
        check(TextNumAiText.made("코드 없음") == null, "코드 없는 답");
        check(TextNumAiText.moreValues("```text\n1\n2\n\n3\n2\n```", "1\n3", 1).equals(List.of("2")), "겹치지 않는 값만");
        check(TextNumAiText.moreValues("설명만 있는 답\n4", "", 1).isEmpty(), "코드 블록 없는 답은 버림");
        check(TextNumAiText.moreValues("```\n1 | 2\n3\n```", "", 2).equals(List.of("1 | 2")), "값 개수 틀린 줄은 버림");
        TextNumAiText.Made late = TextNumAiText.made("```text\n1\n```\n```java\nString result = v;\n```");
        check(late != null && late.code().equals("String result = v;") && late.values().equals("1"), "값 블록이 먼저 와도: " + late);
    }

    private static void runs(Path java) throws Exception {
        TextNumBench.Output o = TextNumBench.run(new LambdaBench.Run(), java, "Long v", "result", "String result = String.format(\"%,d\", v);",
                "0\n1234567\nnull\nabc\n\"  12 \"");
        check(o.columns().equals(List.of("입력 값", "result", "타입")), "결과 칼럼: " + o.columns());
        check(o.rows().size() == 5, "줄 수: " + o.rows().size());
        check(o.rows().get(1).cells().equals(List.of("1234567", "\"1,234,567\"", "String")), "콤마: " + o.rows().get(1));
        check(o.rows().get(2).cells().get(1).equals("\"null\"") && !o.rows().get(2).error(), "null 은 문자열 null");
        check(o.rows().get(3).error() && o.rows().get(3).cells().get(1).startsWith("입력 값 오류 NumberFormatException"), "입력 값 오류: " + o.rows().get(3));
        check(o.rows().get(4).error(), "따옴표 공백은 Long 이 못 받음");

        o = TextNumBench.run(new LambdaBench.Run(), java, "BigDecimal v, int scale", "up, even",
                "BigDecimal up = v.setScale(scale, RoundingMode.HALF_UP);\nBigDecimal even = v.setScale(scale, RoundingMode.HALF_EVEN);",
                "2.5 | 0\n1.005 | 2\n2.5 | null");
        check(o.columns().equals(List.of("입력 값", "up", "even")), "결과 둘이면 타입 칼럼 없음: " + o.columns());
        check(o.rows().get(0).cells().equals(List.of("2.5 | 0", "3", "2")), "반올림 둘: " + o.rows().get(0));
        check(o.rows().get(2).error() && o.rows().get(2).cells().get(1).contains("null 은 int"), "null 을 int 에: " + o.rows().get(2));

        o = TextNumBench.run(new LambdaBench.Run(), java, "String v", "parts", "String[] parts = v.split(\",\");\nSystem.out.println(parts.length);",
                "\"a,,b,\"\n\"\"\nnull");
        check(o.rows().get(0).cells().equals(List.of("\"a,,b,\"", "[\"a\", \"\", \"b\"]", "String[]")), "split 배열: " + o.rows().get(0));
        check(o.rows().get(2).error() && o.rows().get(2).cells().get(1).startsWith("NullPointerException")
                && o.rows().get(2).cells().get(1).endsWith("(코드 1줄)") && !o.rows().get(2).cells().get(1).contains("<local"), "null split: " + o.rows().get(2));
        check(o.output().equals("3\n1\n"), "출력: " + o.output());

        o = TextNumBench.run(new LambdaBench.Run(), java, "String v", "result", "String result = v\nint x = 1;", "1");
        check(o.columns().isEmpty() && !o.result().compiled() && o.output().contains("코드 1줄"), "컴파일 오류 줄: " + o.output());

        o = TextNumBench.run(new LambdaBench.Run(), java, "", "result", "DecimalFormat df = new DecimalFormat(\"#,##0\");\nString result = df.format(1234.5);",
                "");
        check(o.rows().size() == 1 && o.rows().get(0).cells().equals(List.of("(없음)", "\"1,234\"", "String")), "파라미터 없음 · java.text: " + o.rows());

        o = TextNumBench.run(new LambdaBench.Run(), java, "char c, boolean b", "result", "String result = c + \":\" + b;", "가 | true\nab | true\nx | yes");
        check(!o.rows().get(0).error() && o.rows().get(1).error() && o.rows().get(2).error(), "char · boolean 입력: " + o.rows());

        o = TextNumBench.run(new LambdaBench.Run(), java, "String v", "same", "boolean same = v == \"Y\";", "Y\n\"<local3>\"");
        check(o.rows().get(0).cells().get(1).equals("false"), "입력 문자열은 리터럴과 다른 객체: " + o.rows().get(0));
        check(o.rows().get(1).cells().get(0).equals("\"<local3>\""), "예외 아닌 줄은 그대로: " + o.rows().get(1));
    }

    private static void examples(Path java, int only) throws Exception {
        List<TextNumExamples.Example> all = TextNumExamples.load();
        List<TextNumExamples.Example> list = new ArrayList<>();
        Set<String> titles = new HashSet<>();
        Set<String> groups = new HashSet<>();
        for (TextNumExamples.Example e : all) {
            check(titles.add(e.group() + "/" + e.title()), "제목 겹침: " + e.title());
            check(!e.description().isEmpty(), "설명 없음: " + e.title());
            groups.add(e.group());
            if (only == 0 || only == fileOf(e, all)) {
                list.add(e);
            }
        }
        if (only == 0) {
            check(all.size() >= MIN_EXAMPLES, "예제 수: " + all.size());
            check(groups.size() == TextNumExamples.FILE_COUNT, "그룹 수: " + groups.size());
        }
        ExecutorService pool = Executors.newFixedThreadPool(WORKERS);
        try {
            List<Future<TextNumBench.Output>> futures = new ArrayList<>();
            for (TextNumExamples.Example e : list) {
                futures.add(pool.submit(() -> TextNumBench.run(new LambdaBench.Run(), java, e.params(), e.results(), e.code(), e.values())));
            }
            for (int i = 0; i < futures.size(); i++) {
                TextNumExamples.Example e = list.get(i);
                TextNumBench.Output o = futures.get(i).get();
                String name = "[" + e.group() + "] " + e.title();
                int expected = TextNumBench.values(e.values(), TextNumBench.params(e.params()).size()).size();
                boolean ok = o.result().compiled() && o.result().exitCode() == 0 && o.rows().size() == expected;
                boolean someOk = false;
                for (TextNumBench.Row r : o.rows()) {
                    someOk |= !r.error();
                }
                check(ok, name + " 실행 실패: " + o.output());
                check(someOk, name + " 모든 줄이 예외");
                if (only != 0) {
                    System.out.println("== " + name + " | " + o.columns());
                    for (TextNumBench.Row r : o.rows()) {
                        System.out.println((r.error() ? "  ✗ " : "    ") + String.join(" ‖ ", r.cells()));
                    }
                    if (!o.output().isBlank()) {
                        System.out.println("  출력: " + o.output().strip());
                    }
                }
            }
        } finally {
            pool.shutdownNow();
        }
        System.out.println("예제 " + list.size() + "개 실행" + (only == 0 ? "" : " (파일 " + only + ")"));
    }

    /** 예제가 든 파일 번호: 그룹 순서대로 파일 하나에 그룹 하나다. */
    private static int fileOf(TextNumExamples.Example e, List<TextNumExamples.Example> all) {
        List<String> order = new ArrayList<>();
        for (TextNumExamples.Example x : all) {
            if (!order.contains(x.group())) {
                order.add(x.group());
            }
        }
        return order.indexOf(e.group()) + 1;
    }

    private static void failsParse(String text, String what) {
        fails(() -> TextNumExamples.parse(text), what);
    }

    private static void fails(Runnable r, String what) {
        try {
            r.run();
            check(false, what + ": 예외가 나야 함");
        } catch (IllegalArgumentException expected) {
            // 기대한 오류
        }
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            failures++;
            System.out.println("실패: " + what);
        }
    }
}
