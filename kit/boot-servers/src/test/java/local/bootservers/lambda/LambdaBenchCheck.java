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
 * 람다 작업대 점검: 예제 파일 모양, 세 칸 엮기 · 줄 번호 바꾸기, 출력 읽기, 단계로 만들기.
 * 이 점검을 돌리는 JDK 로 실제 실행도 한다: 단계 조합 전부와 예제 전부가 오류 없이 돌고 람다 · for 문 결과가 같아야 한다.
 */
public final class LambdaBenchCheck {

    private static final int WORKERS = 8;
    private static final int BATCH = 15;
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
        sources();
        problems();
        aiText();
        Path java = LambdaBench.javaIn(Path.of(System.getProperty("java.home")), System.getProperty("os.name").startsWith("Windows"));
        if (java == null || Runtime.version().feature() < LambdaBench.MIN_FEATURE) {
            System.out.println("이 JDK 로는 실행 점검을 못 해 건너뜀");
        } else {
            runs(java);
            stepsRun(java);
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

    private static void sources() {
        List<LambdaSteps.Source> list = LambdaSteps.sources(PARTS + "\nrecord Box(Map<String, Integer> sizes, String id) {}\nList<Box> boxes = List.of();\nList<String> names = List.of();\n");
        check(list.size() == 2, "List 변수 둘(String 목록은 뺌): " + list);
        check(list.get(0).variable().equals("parts") && list.get(0).fields().size() == 10, "부품 칸 열: " + list.get(0).fields());
        LambdaSteps.Field sizes = list.get(1).fields().get(0);
        check(sizes.name().equals("sizes") && sizes.type().equals("Map<String, Integer>") && sizes.kind() == LambdaSteps.Kind.OTHER,
                "꺾쇠 안 쉼표: " + list.get(1).fields());
        check(LambdaSteps.fields("@NotNull String id, int qty").get(0).name().equals("id"), "애노테이션 뗌");
    }

    private static void problems() {
        LambdaSteps.Source parts = LambdaSteps.sources(PARTS).get(0);
        check(LambdaSteps.problems(spec(parts, "partNo", LambdaSteps.Op.GT, "1", null, null, null, null, null, false, 0)).isEmpty(),
                "글 칸 크기 비교는 됨");
        check(!LambdaSteps.problems(spec(parts, "qty", LambdaSteps.Op.CONTAINS, "1", null, null, null, null, null, false, 0)).isEmpty(), "숫자 칸 포함 막음");
        check(!LambdaSteps.problems(spec(parts, "qty", LambdaSteps.Op.EQ, "십", null, null, null, null, null, false, 0)).isEmpty(), "숫자 아닌 값 막음");
        check(!LambdaSteps.problems(spec(parts, "regDate", LambdaSteps.Op.GT, "2026/01/01", null, null, null, null, null, false, 0)).isEmpty(), "날짜 꼴 막음");
        check(!LambdaSteps.problems(spec(parts, "qty", LambdaSteps.Op.EMPTY, "", null, null, null, null, null, false, 0)).isEmpty(), "int 비었음 막음");
        check(!LambdaSteps.problems(spec(parts, null, null, null, null, "carType", LambdaSteps.Agg.SUM, "partName", null, false, 0)).isEmpty(), "글 합계 막음");
        check(!LambdaSteps.problems(spec(parts, null, null, null, null, null, LambdaSteps.Agg.SUM, "qty", "qty", false, 0)).isEmpty(), "전체 집계 + 정렬 막음");
        check(!LambdaSteps.problems(spec(parts, null, null, null, null, "carType", null, null, "qty", false, 0)).isEmpty(), "묶은 뒤 칸 정렬 막음");
        check(!LambdaSteps.problems(spec(parts, "없는칸", LambdaSteps.Op.EQ, "1", null, null, null, null, null, false, 0)).isEmpty(), "없는 칸 막음");
        check(!LambdaSteps.problems(new LambdaSteps.Spec(null, null, null, null, null, null, null, null, null, false, 0)).isEmpty(), "준비 없음 막음");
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

    private static LambdaSteps.Spec spec(LambdaSteps.Source src, String filter, LambdaSteps.Op op, String value, String distinct, String group,
                                         LambdaSteps.Agg agg, String aggField, String sort, boolean desc, int limit) {
        return new LambdaSteps.Spec(src, filter, op, value, distinct, group, agg, aggField, sort, desc, limit);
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
        check(LambdaSteps.literal(LambdaSteps.Kind.INT, "010").equals("10") && LambdaSteps.literal(LambdaSteps.Kind.LONG, "007").equals("7L"), "앞 0 은 8진수 아님");
        check(!LambdaSteps.problems(spec(LambdaSteps.sources(PARTS).get(0), "qty", LambdaSteps.Op.EQ, "99999999999", null, null, null, null, null, false, 0)).isEmpty(),
                "int 범위 밖 막음");
        String grades = "record Grade(String partNo, char grade, String line) {}\nList<Grade> grades = List.of(new Grade(\"A1\", 'A', \"L1\"), new Grade(\"A2\", 'B', null), new Grade(\"A3\", 'A', \"L1\"));\n";
        LambdaSteps.Source g = LambdaSteps.sources(grades).get(0);
        LambdaSteps.Code byChar = LambdaSteps.generate(spec(g, null, null, null, "grade", "grade", null, null, null, false, 0), grades);
        LambdaBench.Result charRun = new LambdaBench.Run().execute(java, grades, byChar.lambda(), byChar.loop());
        check(Boolean.TRUE.equals(charRun.same()), "char 칸 중복 · 묶기: " + charRun);
        LambdaSteps.Code nullKey = LambdaSteps.generate(spec(g, null, null, null, null, "line", null, null, null, false, 0), grades);
        LambdaBench.Result nullRun = new LambdaBench.Run().execute(java, grades, nullKey.lambda(), nullKey.loop());
        boolean lambdaNull = false;
        boolean loopNull = false;
        for (LambdaBench.Event e : nullRun.events()) {
            lambdaNull |= e.part() == LambdaBench.Part.LAMBDA && e.kind() == LambdaBench.Kind.ERROR && e.text().contains("null key");
            loopNull |= e.part() == LambdaBench.Part.LOOP && e.kind() == LambdaBench.Kind.ERROR && e.text().contains("null key");
        }
        check(lambdaNull && loopNull, "null 묶음 키는 두 칸 다 예외: " + nullRun.events());
        LambdaBench.Result many = new LambdaBench.Run().execute(java, "", "show(IntStream.range(0, 1500).boxed().toList());", "");
        check(many.events().get(0).rows().size() == 1000 && many.events().get(0).more() == 500, "1000줄만: " + many.events().get(0).more());
        LambdaBench.Run stopped = new LambdaBench.Run();
        stopped.stop();
        check(stopped.execute(java, "", "show(1);", "").cancelled(), "멈춘 실행");
    }

    /** 단계 조합 전부를 실제로 돌려 람다 · for 문 결과가 같은지 본다. */
    private static void stepsRun(Path java) throws Exception {
        LambdaSteps.Source parts = LambdaSteps.sources(PARTS).get(0);
        List<LambdaSteps.Spec> specs = new ArrayList<>();
        String[][] filters = {{null, null, null}, {"carType", "EQ", "NX4"}, {"carType", "NE", "NX4"}, {"partName", "CONTAINS", "범퍼"},
                {"partNo", "STARTS", "529"}, {"partName", "ENDS", "패드"}, {"qty", "GE", "40"}, {"weight", "LT", "500"}, {"rate", "GT", "0.2"},
                {"unitPrice", "EQ", "3250.5"}, {"unitPrice", "GE", "18700"}, {"regDate", "GE", "2026-01-01"}, {"safetyQty", "EMPTY", ""},
                {"safetyQty", "GT", "15"}, {"useYn", "NOT_EMPTY", ""}, {"carType", "EMPTY", ""}, {"partName", "EQ", "따옴\"표"}};
        for (String[] f : filters) {
            specs.add(spec(parts, f[0], f[1] == null ? null : LambdaSteps.Op.valueOf(f[1]), f[2], null, null, null, null, null, false, 0));
        }
        String[] sortFields = {"qty", "weight", "rate", "unitPrice", "regDate", "carType", "safetyQty", "partName"};
        for (String sort : sortFields) {
            specs.add(spec(parts, null, null, null, null, null, null, null, sort, false, 0));
            specs.add(spec(parts, null, null, null, null, null, null, null, sort, true, 3));
        }
        specs.add(spec(parts, "useYn", LambdaSteps.Op.EQ, "Y", "partNo", null, null, null, "qty", true, 2));
        String[] aggFields = {"qty", "weight", "rate", "unitPrice", "regDate", "partName", "safetyQty"};
        for (LambdaSteps.Agg agg : LambdaSteps.Agg.values()) {
            for (String field : agg == LambdaSteps.Agg.COUNT ? new String[]{null} : aggFields) {
                LambdaSteps.Spec grouped = spec(parts, null, null, null, null, "useYn", agg, field, null, false, 0);
                if (LambdaSteps.problems(grouped).isEmpty() && !"safetyQty".equals(field)) {
                    specs.add(grouped);
                    specs.add(spec(parts, "qty", LambdaSteps.Op.GT, "0", "partNo", "partNo", agg, field, LambdaSteps.VALUE, true, 2));
                    specs.add(spec(parts, null, null, null, null, "useYn", agg, field, LambdaSteps.KEY, false, 0));
                }
                LambdaSteps.Spec total = spec(parts, "carType", LambdaSteps.Op.NOT_EMPTY, "", null, null, agg, field, null, false, 0);
                boolean maxMin = agg == LambdaSteps.Agg.MAX || agg == LambdaSteps.Agg.MIN;
                if (LambdaSteps.problems(total).isEmpty() && (maxMin || !"safetyQty".equals(field))) {
                    specs.add(total);
                }
            }
        }
        specs.add(spec(parts, null, null, null, null, "regDate", null, null, LambdaSteps.KEY, true, 0));
        List<String> titles = new ArrayList<>();
        List<String[]> codes = new ArrayList<>();
        StringBuilder lambdas = new StringBuilder();
        StringBuilder loops = new StringBuilder();
        int inBatch = 0;
        for (LambdaSteps.Spec s : specs) {
            List<String> problems = LambdaSteps.problems(s);
            if (!problems.isEmpty()) {
                check(false, "단계에 문제가 없어야 함: " + s + " → " + problems);
                continue;
            }
            LambdaSteps.Code code = LambdaSteps.generate(s, PARTS);
            check(!code.loop().contains(".stream()") && !code.loop().contains("forEach"), "for 문 코드에 stream 없음: " + code.loop());
            // 한 번에 BATCH 개씩 블록으로 묶어 돌린다(실행 수를 줄여 점검을 빠르게)
            lambdas.append("{\n").append(code.lambda()).append("}\n");
            loops.append("{\n").append(code.loop()).append("}\n");
            titles.add(titles.size() + 1 + "번째 묶음 마지막: " + s);
            if (++inBatch == BATCH) {
                codes.add(new String[]{PARTS, lambdas.toString(), loops.toString()});
                lambdas.setLength(0);
                loops.setLength(0);
                inBatch = 0;
            } else {
                titles.remove(titles.size() - 1);
            }
        }
        if (inBatch > 0) {
            titles.add("마지막 묶음");
            codes.add(new String[]{PARTS, lambdas.toString(), loops.toString()});
        }
        runAll(java, titles, codes);
        System.out.println("단계 조합 " + specs.size() + "개 실행");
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
