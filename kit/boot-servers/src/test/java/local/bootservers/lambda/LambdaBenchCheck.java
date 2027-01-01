package local.bootservers.lambda;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * 「예제 찾기」 람다 점검: 예제 파일 모양, 세 칸 엮기 · 줄 번호 바꾸기, 출력 읽기, 단계로 만들기.
 * 이 점검을 돌리는 JDK 로 실제 실행도 한다: 단계 조합 전부와 예제 전부가 오류 없이 돌고 람다 · for 문 결과가 같아야 한다.
 */
public final class LambdaBenchCheck {

    private static final int WORKERS = 8;
    private static final String PARTS = """
            record Part(String partNo, String partName, String carType, int qty, long weight, double rate, BigDecimal unitPrice,
                        LocalDate regDate, Integer safetyQty, String useYn) {}
            List<Part> parts = List.of(
                    new Part("52910-P2000", "프런트 범퍼 브래킷", "NX4", 120, 350L, 0.25, new BigDecimal("3250.50"), LocalDate.of(2026, 3, 2), 100, "Y"),
                    new Part("52920-P2100", "리어 범퍼 브래킷", "NX4", 80, 340L, 0.1, new BigDecimal("2980"), LocalDate.of(2026, 5, 9), null, "Y"),
                    new Part("86511-N9000", "프런트 범퍼 커버", "CN7", 40, 2100L, 0.3, new BigDecimal("48500.00"), LocalDate.of(2025, 11, 1), 20, "N"),
                    new Part("91200-L1010", "메인 와이어링", "DN8", 15, 900L, 0.7, new BigDecimal("126000"), LocalDate.of(2026, 1, 15), 10, "Y"),
                    new Part("58101-P2A00", "프런트 브레이크 패드", "NX4", 300, 410L, 0.2, new BigDecimal("18700"), LocalDate.of(2026, 7, 7), 200, "Y"),
                    new Part("58302-L1A00", "리어 브레이크 패드", null, 0, 400L, 0.15, new BigDecimal("16900"), LocalDate.of(2024, 12, 31), null, " "),
                    new Part("52910-P2000", "프런트 범퍼 브래킷(재등록)", "NX4", 10, 350L, 0.33, new BigDecimal("3300"), LocalDate.of(2026, 8, 1), 5, "Y")
            );
            int result = 0;
            """;
    private static int failures;

    public static void main(String[] args) throws Exception {
        examplesShape();
        sourceLines();
        aiText();
        Path java = LambdaBench.javaIn(Path.of(System.getProperty("java.home")), System.getProperty("os.name").startsWith("Windows"));
        if (java == null || Runtime.version().feature() < LambdaBench.MIN_FEATURE) {
            System.out.println("이 JDK 로는 실행 점검을 못 해 건너뜀");
        } else {
            runs(java);
            examplesRun(java);
        }
        if (failures > 0) {
            System.out.println("LambdaBenchCheck 실패 " + failures + "건");
            System.exit(1);
        }
        System.out.println("LambdaBenchCheck 통과");
    }

    private static void examplesShape() {
        List<LambdaExamples.Example> list = LambdaExamples.parse("""
                #! 부품
                record Part(String partNo) {}
                List<Part> parts = List.of(new Part("52910-P2000"));
                ## 거르기
                ### 품번으로
                > 품번이 같은 줄
                > 둘째 줄
                --- 준비 부품
                String partNo = "52910-P2000";
                --- 람다
                show(parts);
                --- for 문
                show(parts);
                ### 준비 없음

                --- 람다

                show(1);

                """);
        check(list.size() == 2, "예제 두 개: " + list.size());
        LambdaExamples.Example first = list.get(0);
        check(first.description().equals("품번이 같은 줄 둘째 줄"), "설명 이어 붙임: " + first.description());
        check(first.prep().startsWith("record Part(String partNo) {}") && first.prep().endsWith("String partNo = \"52910-P2000\";"),
                "공유 준비 + 덧붙인 줄: " + first.prep());
        check(first.loop().equals("show(parts);"), "for 문 칸: " + first.loop());
        check(list.get(1).prep().isEmpty() && list.get(1).lambda().equals("show(1);") && list.get(1).loop().isEmpty(), "빈 줄 뗌");
        failsParse("### 제목\n--- 람다\nshow(1);\n", "묶음 없는 예제");
        failsParse("## 묶음\n### 제목\n--- for 문\nshow(1);\n", "람다 칸 없는 예제");
        failsParse("## 묶음\n### 제목\n--- 준비 없는이름\n--- 람다\nshow(1);\n", "없는 준비 이름");
        failsParse("## 묶음\n### 제목\nshow(1);\n--- 람다\nshow(1);\n", "칸 표시 앞 글");
        failsParse("#! 부품\nint a;\n#! 부품\nint b;\n", "겹친 준비 이름");
    }

    private static void failsParse(String text, String what) {
        try {
            LambdaExamples.parse(text);
            check(false, what + " 을(를) 막아야 함");
        } catch (IllegalArgumentException expected) {
            // 기대한 오류
        }
    }

    private static void sourceLines() {
        LambdaBench.Source s = LambdaBench.source("int a = 1;\nint b = 2;", "show(a);", "\n");
        int prep = s.starts().get(LambdaBench.Part.PREP);
        int lambda = s.starts().get(LambdaBench.Part.LAMBDA);
        check(!s.starts().containsKey(LambdaBench.Part.LOOP), "빈 for 문 칸은 넣지 않음");
        check(s.where(prep + 1).equals("준비 2줄"), "준비 줄: " + s.where(prep + 1));
        check(s.where(lambda).equals("람다 1줄"), "람다 줄: " + s.where(lambda));
        check(s.map("MoaLambda.java:" + lambda + ": error: x").equals("람다 1줄: error: x"), "오류 줄 바꿈: " + s.map("MoaLambda.java:" + lambda + ": error: x"));
        check(s.where(1).equals("작업대 1줄"), "틀 줄: " + s.where(1));
        String[] lines = s.text().split("\n", -1);
        check(lines[prep - 1].equals("int a = 1;") && lines[lambda - 1].equals("show(a);"), "칸 글은 들여쓰지 않고 그 줄에");
        check(LambdaBench.feature("1.8.0_402") == 8 && LambdaBench.feature("17.0.9") == 17 && LambdaBench.feature("21") == 21
                && LambdaBench.feature("Java 25") == 25 && LambdaBench.feature(null) == 0, "판 번호 읽기");
    }

    private static void aiText() {
        List<String> two = LambdaAiText.blocks("<think>먼저 ```java\nx```</think>설명\n```java\nshow(a);\n```\n그리고\n```\nfor (int i : a) {}\n```");
        check(two.equals(List.of("show(a);\n", "for (int i : a) {}\n")), "코드 블록 둘(생각 글 뺌): " + two);
        check(LambdaAiText.blocks("show(1);").equals(List.of("show(1);\n")), "블록 없으면 답 전체");
        check(LambdaAiText.blocks(null).isEmpty() && LambdaAiText.blocks("  ").isEmpty(), "빈 답");
        String q = LambdaAiText.convertQuestion("show(1);", true, "");
        check(q.contains("for 문 코드로") && q.contains("준비 영역: 없음") && q.contains("show(1);"), "바꾸기 질문: " + q);
        check(LambdaAiText.makeQuestion("차종별 합", "record Part(String a) {}").contains("record Part"), "만들기 질문에 준비 칸");
    }

    private static void runs(Path java) throws Exception {
        LambdaBench.Result ok = new LambdaBench.Run().execute(java, PARTS, "show(\"합\", parts.stream().mapToInt(Part::qty).sum());",
                "int sum = 0;\nfor (Part p : parts) {\n    sum += p.qty();\n}\nshow(\"합\", sum);");
        check(ok.compiled() && !ok.failed() && Boolean.TRUE.equals(ok.same()), "합 같음: " + ok);
        LambdaBench.Result diff = new LambdaBench.Run().execute(java, PARTS, "show(1);", "show(2);");
        check(Boolean.FALSE.equals(diff.same()) && !diff.failed(), "다른 결과: " + diff.same());
        LambdaBench.Result compile = new LambdaBench.Run().execute(java, "", "show(notThere);", "");
        check(!compile.compiled() && compile.failed() && compile.same() == null, "컴파일 오류");
        boolean mapped = false;
        for (LambdaBench.Event e : compile.events()) {
            mapped |= e.text().contains("람다 1줄");
        }
        check(mapped, "컴파일 오류 줄을 칸 기준으로: " + compile.events());
        LambdaBench.Result thrown = new LambdaBench.Run().execute(java, "", "Object o = List.of(1).get(3);", "show(\"for 문은 돈다\");");
        check(thrown.compiled() && thrown.failed() && Boolean.FALSE.equals(thrown.same()), "람다 칸 예외에도 for 문 칸은 돈다");
        boolean loopRan = false;
        boolean errorLine = false;
        for (LambdaBench.Event e : thrown.events()) {
            loopRan |= e.part() == LambdaBench.Part.LOOP && e.kind() == LambdaBench.Kind.VALUE;
            errorLine |= e.kind() == LambdaBench.Kind.ERROR && e.text().contains("람다 1줄");
        }
        check(loopRan && errorLine, "예외 줄 · for 문 실행: " + thrown.events());
        LambdaBench.Result table = new LambdaBench.Run().execute(java, PARTS,
                "show(\"사전\", Map.of(\"NX4\", List.of(1, 2)));\nshow(new int[]{3, 4});\nshow(parts.get(0));\nSystem.out.println(\"글 \\\"따옴\\\"\");", "");
        List<LambdaBench.Event> events = table.events();
        check(events.size() == 4 && events.get(0).title().equals("사전") && events.get(0).rows().get(0).equals(List.of("NX4", "[1, 2]")),
                "Map 표: " + events);
        check(events.get(1).columns().equals(List.of("값")) && events.get(1).rows().size() == 2, "배열 표: " + events);
        check(events.get(2).rows().get(0).get(6).equals("3250.50"), "record 한 줄 · BigDecimal 그대로: " + events);
        check(events.get(3).kind() == LambdaBench.Kind.TEXT && events.get(3).text().equals("글 \"따옴\""), "println 글: " + events);
        LambdaBench.Result printed = new LambdaBench.Run().execute(java, "", "System.out.print(\"앞 글 \");\nshow(\"값\", 7);", "");
        check(printed.events().size() == 2 && printed.events().get(0).text().equals("앞 글 ") && printed.events().get(1).kind() == LambdaBench.Kind.VALUE,
                "print 뒤 show 나눔: " + printed.events());
        String raw = "List raw = new ArrayList();\nraw.add(1);\nshow(raw.size());";
        LambdaBench.Result warned = new LambdaBench.Run().execute(java, "", raw, raw);
        check(!warned.failed() && Boolean.TRUE.equals(warned.same()), "javac 경고는 오류가 아님: " + warned);
        LambdaBench.Result longLine = new LambdaBench.Run().execute(java, "", "String chunk = \"x\".repeat(1000);\nfor (int i = 0; i < 3_000; i++) {\n    System.out.print(chunk);\n}", "");
        check(longLine.truncated(), "줄바꿈 없는 긴 출력도 끊음: " + longLine.truncated());
        LambdaBench.Result many = new LambdaBench.Run().execute(java, "", "show(IntStream.range(0, 1500).boxed().toList());", "");
        check(many.events().get(0).rows().size() == 1000 && many.events().get(0).more() == 500, "1000줄만: " + many.events().get(0).more());
        LambdaBench.Run stopped = new LambdaBench.Run();
        stopped.stop();
        check(stopped.execute(java, "", "show(1);", "").cancelled(), "멈춘 실행");
    }

    private static void examplesRun(Path java) throws Exception {
        List<LambdaExamples.Example> examples = LambdaExamples.load();
        check(examples.size() >= 100, "예제 수: " + examples.size());
        Set<String> titles = new HashSet<>();
        List<String> names = new ArrayList<>();
        List<String[]> codes = new ArrayList<>();
        for (LambdaExamples.Example e : examples) {
            check(titles.add(e.title()), "제목 겹침: " + e.title());
            check(!e.loop().isEmpty(), "for 문 칸 없음: " + e.title());
            check(!e.description().isEmpty(), "설명 없음: " + e.title());
            check(!e.loop().contains("forEach(") && !e.loop().contains(".stream()"), "for 문 칸에 stream · forEach: " + e.title());
            names.add("[" + e.group() + "] " + e.title());
            codes.add(new String[]{e.prep(), e.lambda(), e.loop()});
        }
        runAll(java, names, codes);
        System.out.println("예제 " + examples.size() + "개 실행");
    }

    private static void runAll(Path java, List<String> names, List<String[]> codes) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(WORKERS);
        try {
            List<Future<LambdaBench.Result>> futures = new ArrayList<>();
            for (String[] c : codes) {
                futures.add(pool.submit(() -> new LambdaBench.Run().execute(java, c[0], c[1], c[2])));
            }
            for (int i = 0; i < futures.size(); i++) {
                LambdaBench.Result r = futures.get(i).get();
                if (r.timedOut()) {
                    // 점검 PC 가 바쁘면 시간 제한에 걸릴 수 있어 혼자 한 번 더 돌린다
                    r = new LambdaBench.Run().execute(java, codes.get(i)[0], codes.get(i)[1], codes.get(i)[2]);
                }
                if (r.failed() || !Boolean.TRUE.equals(r.same())) {
                    check(false, names.get(i) + " same=" + r.same() + " timeout=" + r.timedOut() + "\n" + codes.get(i)[1] + "\n--\n" + codes.get(i)[2]
                            + "\n" + r.events());
                }
            }
        } finally {
            pool.shutdown();
        }
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            failures++;
            System.out.println("실패: " + what);
        }
    }
}
