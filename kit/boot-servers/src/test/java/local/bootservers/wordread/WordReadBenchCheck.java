package local.bootservers.wordread;

import local.bootservers.lambda.LambdaBench;
import local.bootservers.wordread.WordReadExamples.Example;
import local.bootservers.wordread.WordReadExamples.Sample;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * 「예제 찾기」 로그 · txt 읽기 점검: 예제 파일 모양, 코드 나누기 · 줄 번호, 예제 전부 Java 8 문법으로 컴파일 · 실행해 적어 둔 결과와 비교.
 * 예제는 「클래스로 복사」 모양 그대로 컴파일하고, 지역 · 시간대가 다른 JVM 두 개로 돌려 PC 설정에 따라 결과가 바뀌지 않는지 본다.
 * 아규먼트 「write 파일.txt」 는 그 예제 파일의 「--- 결과」 를 실제 실행 결과로 채운다. 「show 파일.txt」 는 실행 결과만 찍는다.
 */
public final class WordReadBenchCheck {

    private static final int MIN_EXAMPLES = 790;
    private static final long TIMEOUT_SECONDS = 300;
    private static final String MARK = "\u001eWRB ";
    /** 두 번째는 윈도우처럼 줄 끝을 CRLF 로 쓰게 한다(윈도우에서는 원래 CRLF 라 그대로 둔다). */
    private static final List<List<String>> PLACES = List.of(
            List.of("-Duser.language=ko", "-Duser.country=KR", "-Duser.timezone=Asia/Seoul"),
            List.of("-Duser.language=en", "-Duser.country=US", "-Duser.timezone=UTC",
                    "-Dline.separator=" + (System.lineSeparator().equals("\n") ? "\r\n" : System.lineSeparator())));
    private static int failures;

    public static void main(String[] args) throws Exception {
        if (args.length == 2) {
            author(args[0].equals("write"), Path.of(args[1]));
            return;
        }
        shapes();
        parts();
        pick();
        List<Example> all = WordReadExamples.load();
        catalog(all);
        for (List<String> place : PLACES) {
            compare(all, execute(all, place), place);
        }
        runner(all);
        if (failures > 0) {
            System.out.println("WordReadBenchCheck 실패 " + failures + "건");
            System.exit(1);
        }
        System.out.println("WordReadBenchCheck 통과 · 예제 " + all.size() + "개");
    }

    private static void shapes() {
        List<Example> list = WordReadExamples.parse("""
                ## 그룹
                --- 파일 app.log
                a

                b

                ### 하나
                > 첫 줄
                > 둘째 줄
                --- 코드
                // 사용
                int a = 1;
                --- 결과
                1
                ### 둘
                --- 코드
                int a = 1;
                --- 파일 logs/x.txt MS949
                --- 파일 y.txt
                값
                """);
        check(list.size() == 2, "예제 두 개: " + list.size());
        Example one = list.get(0);
        check(one.description().equals("첫 줄 둘째 줄") && one.result().equals("1\n"), "설명 · 결과: " + one);
        check(one.samples().equals(List.of(new Sample("app.log", "UTF-8", "a\n\nb\n"))), "그룹 공통 파일: " + one.samples());
        check(list.get(1).samples().equals(List.of(new Sample("logs/x.txt", "MS949", ""), new Sample("y.txt", "UTF-8", "값\n"))),
                "예제 파일: " + list.get(1).samples());
        fails(() -> WordReadExamples.parse("### 제목\n"), "그룹 없는 예제");
        fails(() -> WordReadExamples.parse("## 그룹\n--- 파일 a.log\nx\n### 제목\n> 설명\n"), "코드 없는 예제");
        fails(() -> WordReadExamples.parse("## 그룹\n### 제목\n--- 코드\nint a = 1;\n"), "파일 없는 예제");
        fails(() -> WordReadExamples.parse("## 그룹\n--- 파일 a.log 없는인코딩\nx\n"), "모르는 인코딩");
        for (String name : List.of("../a.log", "/a.log", "a\\b.log", ".")) {
            fails(() -> WordReadBench.checkSamples(List.of(new Sample(name, "UTF-8", ""))), "실행 폴더 밖 이름: " + name);
        }
    }

    private static void parts() {
        WordReadBench.Parts p = WordReadBench.parts("static int one() {\n    return 1;\n}\n\n// 사용\nint a = one();");
        check(p.members().equals("static int one() {\n    return 1;\n}\n\n") && p.usage().equals("int a = one();\n") && p.usageStart() == 6, "나누기: " + p);
        check(WordReadBench.parts("int a = 1;").members().isEmpty(), "사용 줄 없음");
        String text = WordReadBench.classText("static List<String> x() {\n    return new ArrayList<>();\n}\n\n// 사용\nx();");
        check(text.startsWith("import java.util.ArrayList;\nimport java.util.List;\n\npublic class WordRead {"), "import 줄: " + text);
    }

    /** 「내 파일로 보기」: 창이 보여 주는 결과와 만들어 주는 자바 코드의 결과가 조건 조합마다 같아야 한다. */
    private static void pick() throws Exception {
        String log = """
                머리글
                2026-12-24 01:59:59,001 INFO  배치 시작 name=수신
                2026-12-24 02:00:00,000 INFO  partNo=A-1, qty=10, partNo=A-2, qty=
                2026-12-24 02:00:01,000 ERROR 저장 실패 partNo=B-1
                java.sql.SQLException: ORA-00001
                    at com.example.PartDao.insert(PartDao.java:42)
                2026-12-24 02:00:02,000 info  다시 시도 PARTNO=B-1; QTY=3
                2026-12-24 02:00:03,000 INFO  배치 종료 name=수신
                2026-12-24 03:00:00,000 INFO  쉬는 중
                2026-12-25 00:00:00,000 INFO  배치 시작 name=송신
                2026-12-25 00:00:01,000 WARN  "따옴표" \\ 역슬래시 qty=7
                """;
        String access = """
                192.0.2.1 - - [24/Dec/2026:02:00:01 +0900] "GET /a HTTP/1.1" 200 12
                10.0.0.15 - - [24/Dec/2026:02:00:05 +0900] "GET /b HTTP/1.1" 500 -
                10.0.0.15 - - [25/Dec/2026:02:00:05 +0900] "GET /a HTTP/1.1" 200 3
                """;
        String clock = "02:00:01.123 [main] INFO  a\n  이어진 줄\n02:10:00.000 [main] ERROR b\n03:00:00.000 [main] INFO  c\n";
        String days = "입고일: 2026-12-23 A\n입고일: 2026-12-24 B\n비고 C\n입고일: 2026-12-25 D\n";
        String thread = "[exec-1] 2026/12/24 02:00:00 a\n[exec-2] 2026/12/24 03:00:00 b\n";
        spot(log, WordReadPick.TimeFormat.DASH, 0);
        spot(access, WordReadPick.TimeFormat.ACCESS, WordReadPick.AFTER_BRACKET);
        spot(clock, WordReadPick.TimeFormat.TIME, 0);
        spot(days, WordReadPick.TimeFormat.DASH_DATE, 5);
        spot(thread, WordReadPick.TimeFormat.SLASH, 9);
        spot("24-Dec-2026 02:00:00.123 x\n", WordReadPick.TimeFormat.TOMCAT, 0);
        spot("20261224020000 x\n", WordReadPick.TimeFormat.DIGITS, 0);
        spot("no=120261224020000\n", null, 0);
        spot("", null, 0);
        List<Example> cases = new ArrayList<>();
        List<List<String>> words = List.of(List.of(), List.of("partNo"), List.of("ERROR", "INFO"), List.of("\"따옴표\"", "\\"));
        for (boolean any : new boolean[]{true, false}) {
            for (boolean ignore : new boolean[]{true, false}) {
                for (List<String> w : words) {
                    for (List<String> not : List.of(List.<String>of(), List.of("배치"))) {
                        for (String[] range : new String[][]{{"", ""}, {"2026-12-24 02:00", "2026-12-24"}, {"", "2026-12-24 02:00:02"}, {"2026-12-25", ""}}) {
                            for (WordReadPick.Mode mode : WordReadPick.Mode.values()) {
                                if (mode == WordReadPick.Mode.AROUND && w.isEmpty()) {
                                    continue;
                                }
                                same(cases, log, range, mode, w, !any, not, ignore, List.of("partNo="), ",", cases.size() % 3, cases.size() % 4);
                            }
                        }
                    }
                }
                for (String end : new String[]{",", " ", null}) {
                    same(cases, log, new String[]{"", ""}, WordReadPick.Mode.VALUES, List.of(), any, List.of(), ignore, List.of("partNo=", "qty="), end, 0, 0);
                    same(cases, log, new String[]{"", ""}, WordReadPick.Mode.VALUES, List.of(), any, List.of(), ignore, List.of("qty="), end, 0, 0);
                }
            }
        }
        for (WordReadPick.Mode mode : WordReadPick.Mode.values()) {
            same(cases, access, new String[]{"2026-12-24 02:00:05", "2026-12-24"}, mode, List.of("GET"), true, List.of(), false, List.of("GET "), " ", 1, 1);
            same(cases, clock, new String[]{"02:05", "03:00"}, mode, List.of("main"), true, List.of(), false, List.of("main"), null, 1, 1);
            same(cases, days, new String[]{"2026-12-24", "2026-12-24"}, mode, List.of("B"), true, List.of(), false, List.of("2026-"), null, 0, 1);
            same(cases, thread, new String[]{"2026-12-24 02:30", ""}, mode, List.of("exec"), true, List.of(), false, List.of("["), "]", 0, 0);
        }
        compare(cases, execute(cases, PLACES.get(1)), PLACES.get(1));

        fails(() -> WordReadPick.bound("어제", null, false), "모르는 날짜");
        fails(() -> WordReadPick.bound("02:00", new WordReadPick.TimeSpot(WordReadPick.TimeFormat.DASH, 0), false), "날짜 없는 시각");
        fails(() -> WordReadPick.bound("2026-12-24", new WordReadPick.TimeSpot(WordReadPick.TimeFormat.TIME, 0), false), "시각만 있는 로그에 날짜");
        fails(() -> spec(null, new String[]{"2026-12-24", ""}, WordReadPick.Mode.LINES).check(), "날짜 없는 파일에 날짜 범위");
        fails(() -> spec(new WordReadPick.TimeSpot(WordReadPick.TimeFormat.DASH, 0), new String[]{"2026-12-25", "2026-12-24"}, WordReadPick.Mode.LINES).check(), "시작이 늦음");
        check(WordReadPick.words(" a | | b=1, c ").equals(List.of("a", "b=1, c")), "단어 나누기");
        WordReadPick.Found big = WordReadPick.read(new java.io.BufferedReader(new java.io.StringReader("x\n".repeat(WordReadPick.MAX_LINES * 2))),
                spec(null, new String[]{"", ""}, WordReadPick.Mode.LINES), () -> false);
        check(big.more() && big.count() == WordReadPick.MAX_LINES, "줄 수 한도: " + big.count());
        Path file = Files.createTempFile("moa-wordread", ".txt");
        try {
            Files.writeString(file, "한글", java.nio.charset.Charset.forName("MS949"));
            check(WordReadPick.charset(file).equals("MS949"), "MS949 알아냄");
            Files.writeString(file, "a".repeat((1 << 20) - 1) + "한글");
            check(WordReadPick.charset(file).equals("UTF-8"), "앞부분 끝에서 글자가 잘려도 UTF-8");
        } finally {
            Files.delete(file);
        }
    }

    private static WordReadPick.Spec spec(WordReadPick.TimeSpot spot, String[] range, WordReadPick.Mode mode) {
        return new WordReadPick.Spec(mode, "UTF-8", spot, WordReadPick.bound(range[0], spot, false), WordReadPick.bound(range[1], spot, true),
                List.of(), true, List.of(), false, List.of("a"), null, 0, 0, "a", "b");
    }

    private static WordReadPick.TimeSpot detect(String text) throws IOException {
        return WordReadPick.detect(new java.io.BufferedReader(new java.io.StringReader(text)));
    }

    private static void spot(String text, WordReadPick.TimeFormat format, int start) throws IOException {
        WordReadPick.TimeSpot found = detect(text);
        check(format == null ? found == null : found != null && found.format() == format && found.start() == start, "날짜 형식 " + format + ": " + found);
    }

    private static void same(List<Example> cases, String text, String[] range, WordReadPick.Mode mode, List<String> words, boolean all, List<String> not,
                             boolean ignoreCase, List<String> keys, String end, int before, int after) throws IOException {
        WordReadPick.TimeSpot spot = detect(text);
        String charset = cases.size() % 2 == 0 ? "UTF-8" : "MS949";
        WordReadPick.Spec s = new WordReadPick.Spec(mode, charset, spot, WordReadPick.bound(range[0], spot, false), WordReadPick.bound(range[1], spot, true),
                words, all, not, ignoreCase, keys, end, before, after, "배치 시작", "배치 종료");
        WordReadPick.Found found = WordReadPick.read(new java.io.BufferedReader(new java.io.StringReader(text)), s, () -> false);
        cases.add(new Example("", "조건 " + cases.size() + " " + s, "", WordReadPick.code(s, "app.log"), List.of(new Sample("app.log", charset, text)),
                WordReadExamples.trimEnd(found.text(false))));
    }

    private static void catalog(List<Example> all) {
        Set<String> titles = new HashSet<>();
        Set<String> groups = new HashSet<>();
        Set<String> codes = new HashSet<>();
        for (Example e : all) {
            check(titles.add(e.title()), "제목 겹침: " + e.title());
            check(codes.add(e.code()), "코드 겹침: " + e.title());
            check(!e.description().isBlank(), "설명 없음: " + e.title());
            check(!e.result().isBlank(), "결과 없음: " + e.title());
            groups.add(e.group());
        }
        check(all.size() >= MIN_EXAMPLES, "예제 수: " + all.size());
        check(groups.size() == WordReadExamples.FILE_COUNT, "그룹 수: " + groups.size());
    }

    private static void compare(List<Example> all, List<String> results, List<String> place) {
        for (int i = 0; i < all.size(); i++) {
            check(all.get(i).result().equals(results.get(i)), "[" + all.get(i).title() + "] " + place + " 결과가 다름:\n" + results.get(i));
        }
    }

    /** 창이 쓰는 실행기로도 같은 결과가 나오는지 그룹마다 하나씩, 오류 줄 번호가 코드 줄인지 본다. */
    private static void runner(List<Example> all) throws Exception {
        Path java = LambdaBench.javaIn(Path.of(System.getProperty("java.home")), System.getProperty("os.name").startsWith("Windows"));
        if (java == null || Runtime.version().feature() < LambdaBench.MIN_FEATURE) {
            System.out.println("이 JDK 로는 실행기 점검을 못 해 건너뜀");
            return;
        }
        Set<String> groups = new HashSet<>();
        for (Example e : all) {
            if (groups.add(e.group())) {
                WordReadBench.Output o = WordReadBench.run(new LambdaBench.Run(), java, e.code(), e.samples());
                check(o.text().equals(e.result()), "실행기 [" + e.title() + "]: " + o.text());
            }
        }
        List<Sample> samples = List.of(new Sample("a.log", "UTF-8", "x\n"));
        String bad = WordReadBench.run(new LambdaBench.Run(), java, "static int one() {\n    return \"\";\n}\n// 사용\none();\nint a = b;", samples).text();
        check(bad.contains("코드 2줄") && bad.contains("코드 6줄"), "컴파일 오류 줄: " + bad);
        String thrown = WordReadBench.run(new LambdaBench.Run(), java, "// 사용\nSystem.out.println(1);\nInteger.parseInt(\"a\");", samples).text();
        check(thrown.startsWith("1\n") && thrown.contains("NumberFormatException"), "실행 중 예외: " + thrown);
        String big = "가나다\n".repeat(30_000);
        String count = WordReadBench.run(new LambdaBench.Run(), java, "// 사용\nSystem.out.println(Files.readAllLines(Paths.get(\"a.log\")).size());",
                List.of(new Sample("a.log", "UTF-8", big))).text();
        check(count.equals("30000\n"), "긴 샘플 파일: " + count);
    }

    /** 예제를 모두 한 번에 Java 8 문법으로 컴파일하고 JVM 하나에서 차례로 돌린다. 예제마다 폴더를 비우고 샘플 파일을 새로 만든다. */
    private static List<String> execute(List<Example> all, List<String> options) throws IOException, InterruptedException {
        Path dir = Files.createTempDirectory("moa-wordread-check");
        try {
            Path src = Files.createDirectories(dir.resolve("src"));
            Path out = Files.createDirectories(dir.resolve("out"));
            Path work = Files.createDirectories(dir.resolve("work"));
            List<String> compile = new ArrayList<>(List.of("--release", "8", "-Xlint:-options", "-encoding", "UTF-8", "-Xmaxerrs", "1000", "-d", out.toString()));
            StringBuilder driver = new StringBuilder("import java.io.*;\nimport java.nio.charset.*;\nimport java.nio.file.*;\nimport java.util.*;\n"
                    + "import java.util.stream.*;\npublic class MoaDriver {\n    public static void main(String[] args) throws Exception {\n");
            StringBuilder methods = new StringBuilder();
            for (int i = 0; i < all.size(); i++) {
                Example e = all.get(i);
                Path file = src.resolve("W" + i + ".java");
                Files.writeString(file, WordReadBench.classText("W" + i, e.code()));
                compile.add(file.toString());
                driver.append("        run").append(i).append("();\n");
                methods.append("    static void run").append(i).append("() throws Exception {\n        clean(").append(i).append(");\n");
                for (Sample s : e.samples()) {
                    methods.append("        moaFile(").append(WordReadBench.literal(s.name())).append(", ").append(WordReadBench.literal(s.charset()))
                            .append(", ").append(WordReadBench.literal(s.text())).append(");\n");
                }
                methods.append("        try {\n            W").append(i).append(".main(new String[0]);\n        } catch (Throwable e) {\n")
                        .append("            System.out.println(\"예외: \" + e);\n        }\n        moaCreated();\n    }\n");
            }
            driver.append("    }\n").append(methods).append("""
                        static void clean(int index) throws IOException {
                            MOA_FILES.clear();
                            List<Path> old;
                            try (Stream<Path> walk = Files.walk(Paths.get(""))) {
                                old = walk.sorted(Comparator.reverseOrder()).collect(Collectors.toList());
                            }
                            for (Path path : old) {
                                if (!path.toString().isEmpty()) {
                                    Files.delete(path);
                                }
                            }
                            System.out.println();
                            System.out.println("\\u001eWRB " + index);
                        }
                    """).append(WordReadBench.helpers()).append("}\n");
            Path driverFile = src.resolve("MoaDriver.java");
            Files.writeString(driverFile, driver.toString());
            Path bin = Path.of(System.getProperty("java.home"), "bin");
            Path args = dir.resolve("args.txt");
            Files.writeString(args, quoted(compile));
            String errors = process(dir, List.of(bin.resolve("javac").toString(), "@" + args));
            if (errors.contains("error:") || errors.contains("오류:")) {
                throw new IllegalStateException("예제 컴파일 오류(W번호는 예제 순서 0부터)\n" + titles(errors, all));
            }
            errors = process(dir, List.of(bin.resolve("javac").toString(), "-encoding", "UTF-8", "-cp", out.toString(), "-d", out.toString(), driverFile.toString()));
            if (errors.contains("error:") || errors.contains("오류:")) {
                throw new IllegalStateException("점검 코드 컴파일 오류\n" + errors);
            }
            List<String> command = new ArrayList<>(List.of(bin.resolve("java").toString(), "-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8", "-Xmx512m"));
            command.addAll(options);
            command.addAll(List.of("-cp", out.toString(), "MoaDriver"));
            return results(process(work, command), all.size());
        } finally {
            try (Stream<Path> walk = Files.walk(dir)) {
                for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
                    Files.delete(p);
                }
            }
        }
    }

    private static List<String> results(String text, int count) {
        String[] blocks = text.replace("\r\n", "\n").split("\n" + MARK, -1);
        if (blocks.length != count + 1) {
            throw new IllegalStateException("예제 " + count + "개 중 " + (blocks.length - 1) + "번째에서 멈춤:\n" + blocks[blocks.length - 1]);
        }
        List<String> out = new ArrayList<>();
        for (int i = 1; i < blocks.length; i++) {
            out.add(WordReadExamples.trimEnd(blocks[i].substring(blocks[i].indexOf('\n') + 1)));
        }
        return out;
    }

    private static String titles(String errors, List<Example> all) {
        for (int i = all.size() - 1; i >= 0; i--) {
            errors = errors.replace("W" + i + ".java", "W" + i + "[" + all.get(i).title() + "]");
        }
        return errors;
    }

    private static String quoted(List<String> args) {
        StringBuilder out = new StringBuilder();
        for (String a : args) {
            out.append('"').append(a.replace("\\", "\\\\")).append("\"\n");
        }
        return out.toString();
    }

    private static String process(Path dir, List<String> command) throws IOException, InterruptedException {
        Path log = Files.createTempFile("moa-wordread-check", ".txt");
        try {
            ProcessBuilder builder = new ProcessBuilder(command).directory(dir.toFile()).redirectErrorStream(true).redirectOutput(log.toFile());
            builder.environment().keySet().removeAll(List.of("JAVA_TOOL_OPTIONS", "_JAVA_OPTIONS", "JDK_JAVA_OPTIONS"));
            Process p = builder.start();
            if (!p.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                p.destroyForcibly().waitFor();
            }
            return new String(Files.readAllBytes(log), StandardCharsets.UTF_8);
        } finally {
            Files.deleteIfExists(log);
        }
    }

    /** 예제 쓸 때: 파일 하나를 두 지역으로 돌려 보고, write 면 결과 영역을 채운다. */
    private static void author(boolean write, Path file) throws Exception {
        List<Example> list = WordReadExamples.parse(Files.readString(file));
        List<String> results = execute(list, PLACES.get(0));
        List<String> other = execute(list, PLACES.get(1));
        for (int i = 0; i < list.size(); i++) {
            System.out.println("=== " + list.get(i).title() + "\n" + results.get(i));
            check(results.get(i).equals(other.get(i)), "PC 설정에 따라 결과가 바뀜: " + list.get(i).title() + "\n" + other.get(i));
            check(!results.get(i).isBlank(), "결과가 비었음: " + list.get(i).title());
            check(!results.get(i).contains("예외: "), "예외로 끝남: " + list.get(i).title());
        }
        if (write) {
            Files.writeString(file, filled(Files.readString(file), results));
        }
        System.out.println("예제 " + list.size() + "개 · 문제 " + failures + "건");
    }

    static String filled(String text, List<String> results) {
        StringBuilder out = new StringBuilder();
        int index = -1;
        boolean skipping = false;
        for (String line : WordReadExamples.trimEnd(text).split("\n")) {
            boolean title = line.startsWith(WordReadExamples.TITLE);
            if (title || line.startsWith(WordReadExamples.GROUP)) {
                append(out, index, results);
                index += title ? 1 : 0;
                skipping = false;
            } else if (line.strip().equals(WordReadExamples.RESULT)) {
                skipping = true;
            }
            if (!skipping) {
                out.append(line).append('\n');
            }
        }
        append(out, index, results);
        return out.toString();
    }

    private static void append(StringBuilder out, int index, List<String> results) {
        if (index >= 0) {
            out.setLength(out.toString().stripTrailing().length());
            out.append('\n').append(WordReadExamples.RESULT).append('\n').append(results.get(index));
        }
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
