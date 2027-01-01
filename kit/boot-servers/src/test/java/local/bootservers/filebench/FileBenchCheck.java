package local.bootservers.filebench;

import local.bootservers.lambda.LambdaBench;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * 「예제 찾기」 파일 처리 점검(main 자체 점검). 예제 모양 · 미리 돌린 결과가 지금 예제의 것인지 · 라이브러리 없는 예제가 적힌 import 만으로 Java 8 로 컴파일되는지 보고,
 * 그룹마다 첫 예제는 실제로 돌린다. 예제 전부 · 라이브러리 · 서버 예제는 filebench-verify/run.sh 가 돌린다.
 */
public final class FileBenchCheck {

    private static final int WORKERS = 4;
    private static int checks;

    private FileBenchCheck() {
    }

    public static void main(String[] args) throws Exception {
        parsing();
        imports();
        Path java = LambdaBench.javaIn(Path.of(System.getProperty("java.home")), File.separatorChar == '\\');
        check(java != null, "점검을 돌리는 JDK 에 java 가 없음");
        running(java);
        List<FileExamples.Example> examples = FileExamples.load();
        contents(examples);
        firstOfGroups(java, examples);
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (FileExamples.Example e : examples) {
            counts.merge(e.group(), 1, Integer::sum);
        }
        System.out.println("FileBenchCheck OK: 점검 " + checks + "개, 예제 " + examples.size() + "개 " + counts);
        System.exit(0);
    }

    private static void parsing() {
        List<FileExamples.Example> list = FileExamples.parse("""
                ## 그룹
                ### 제목
                > 설명 하나
                > 둘
                @의존성 a:b:1
                @필요 DB
                @자바 17
                --- 메서드
                static int x;
                --- 사용
                x();
                --- 파일 in/한글 이름.txt MS949 CRLF

                가

                \\### 나
                --- 파일 in/empty.txt
                --- 준비
                y();
                """);
        FileExamples.Example e = list.get(0);
        check(list.size() == 1 && e.description().equals("설명 하나 둘") && e.dependencies().equals(List.of("a:b:1")) && e.needs().equals("DB")
                && e.java() == 17 && !e.runnable(), "머리: " + e);
        check(e.samples().get(0).equals(new FileExamples.Sample("in/한글 이름.txt", "MS949", true, "가\n\n### 나\n")), "샘플: " + e.samples());
        check(e.samples().get(1).text().isEmpty() && e.setup().equals("y();"), "빈 샘플 · 준비: " + e);
        for (String bad : new String[]{"### 제목\n> d\n--- 사용\nx", "## g\n### t\n> d\n--- 메서드\nx", "## g\n### t\n--- 사용\nx", "## g\n### t\n> d\n--- 모름\nx",
                "## g\n### t\n> d\n글\n--- 사용\nx", "## g\n### t\n> d\n--- 사용\nx\n--- 파일 ../a.txt\nx", "## g\n### t\n> d\n@의존성 a:b\n--- 사용\nx"}) {
            boolean thrown = false;
            try {
                FileExamples.parse(bad);
            } catch (IllegalArgumentException ex) {
                thrown = true;
            }
            check(thrown, "틀린 모양을 받음: " + bad);
        }
    }

    private static void imports() {
        FileBench.Members m = FileBench.members("import java.util.List;\r\n\r\nimport static java.lang.Math.max; // x\nstatic int a;\nimport b.C;");
        check(m.imports().equals(List.of("import java.util.List;", "import static java.lang.Math.max; // x")) && m.lines().equals(List.of(1, 3)), "import: " + m);
        check(m.body().equals("\n\n\nstatic int a;\nimport b.C;"), "줄 번호 유지: " + m.body());
        String doc = "package p;\n\nimport java.util.*;\nimport java.nio.file.Path;\n\npublic class A {\n}\n";
        check(FileBench.missingImports(doc, List.of("import java.util.List;", "import java.nio.file.Path;", "import java.nio.file.Paths;", "import x.Path;"))
                .equals(List.of("import java.nio.file.Paths;")), "빠진 import 만");
        check(doc.startsWith("\npublic class A", FileBench.importOffset(doc)), "마지막 import 다음");
        check(FileBench.importOffset("package p;\nclass A {}") == "package p;\n".length() && FileBench.importOffset("class A {}") == 0
                && FileBench.importOffset("") == 0 && FileBench.importOffset("package p;") == "package p;".length(), "import 가 없는 파일");
    }

    private static void running(Path java) throws Exception {
        List<FileExamples.Sample> samples = List.of(new FileExamples.Sample("in/a.csv", "MS949", true, "가,1\n나,2\n"),
                new FileExamples.Sample("in/b.txt", "UTF-8-BOM", false, "x\n"));
        FileBench.Output o = FileBench.run(new LambdaBench.Run(), java, "import java.nio.file.Paths;\n\nstatic long size(String p) throws Exception {\n    return Files.size(Paths.get(p));\n}",
                "System.out.println(size(\"in/a.csv\"));\nFiles.createDirectories(Paths.get(\"out\"));\nFiles.move(Paths.get(\"in/b.txt\"), Paths.get(\"done.txt\"));", samples,
                "Files.write(Paths.get(\"in/c.bin\"), new byte[]{0, 1, (byte) 0xFF});");
        check(!o.result().failed() && o.text().equals("12\n"), "출력: " + o.text());
        check(o.files().toString().equals("[done.txt (UTF-8(BOM) · 5 byte), in/a.csv (MS949 · CRLF · 12 byte), in/c.bin (바이너리 · 3 byte), out/ (빈 폴더)]"), "파일: " + o.files());
        check(o.files().get(1).text().equals("가,1\r\n나,2\r\n") && o.files().get(2).text().equals("00 01 ff"), "내용: " + o.files().get(1).text());

        o = FileBench.run(new LambdaBench.Run(), java, "import java.util.List;\n\nstatic void a() {\n    int x = \"\";\n}", "a();", List.of(), "");
        check(!o.result().compiled() && o.text().startsWith("메서드 4줄"), "메서드 컴파일 에러 줄: " + o.text());
        o = FileBench.run(new LambdaBench.Run(), java, "\nimport no.Such;\nstatic int a;", "a = 1;", List.of(), "");
        check(!o.result().compiled() && o.text().startsWith("메서드 2줄"), "import 에러 줄: " + o.text());
        o = FileBench.run(new LambdaBench.Run(), java, "", "int a = 1;\nint b = \"\";", List.of(), "int z = 1;");
        check(!o.result().compiled() && o.text().startsWith("사용 2줄"), "사용 에러 줄: " + o.text());
        o = FileBench.run(new LambdaBench.Run(), java, "", "int a = 1;", List.of(), "\nint z = \"\";");
        check(!o.result().compiled() && o.text().startsWith("준비 코드 2줄"), "준비 에러 줄: " + o.text());
        o = FileBench.run(new LambdaBench.Run(), java, "static void a() throws IOException {\n    Files.readAllBytes(Paths.get(\"no.txt\"));\n}", "Files.write(Paths.get(\"made.txt\"), new byte[1]);\na();", List.of(), "");
        check(o.result().failed() && o.result().compiled() && o.text().contains("NoSuchFileException") && o.text().contains("메서드 2줄"), "예외: " + o.text());
        check(o.files().size() == 1, "예외가 나도 남은 파일을 보임: " + o.files());
        o = FileBench.run(new LambdaBench.Run(), java, "", "System.out.println(Files.size(Paths.get(\"big.txt\")));",
                List.of(new FileExamples.Sample("big.txt", "UTF-8", false, "가\\\"\n".repeat(25_000))), "");
        check(o.text().equals("150000\n") && o.files().get(0).text().endsWith("…(앞부분만 보임)"), "긴 샘플: " + o.text());
        o = FileBench.run(new LambdaBench.Run(), java, "", "System.out.println(Files.size(Paths.get(\"emoji.txt\")));",
                List.of(new FileExamples.Sample("emoji.txt", "UTF-8", false, "a" + "😀".repeat(12_000))), "");
        check(o.text().equals("48001\n"), "잘라 넣는 자리에 걸친 이모지: " + o.text());
        boolean thrown = false;
        try {
            FileBench.run(new LambdaBench.Run(), java, "", " ", List.of(), "");
        } catch (IllegalArgumentException e) {
            thrown = true;
        }
        check(thrown, "빈 사용 코드");
    }

    private static void contents(List<FileExamples.Example> examples) throws Exception {
        Map<String, FileResults.Saved> results = FileResults.load();
        Set<String> keys = new HashSet<>();
        List<FileExamples.Example> plain = new ArrayList<>();
        for (FileExamples.Example e : examples) {
            String key = FileResults.key(e);
            check(keys.add(key), "제목이 겹침: " + key);
            FileResults.Saved saved = results.get(key);
            check(saved != null && saved.hash().equals(FileResults.hash(e)), "예제를 고친 뒤 결과를 다시 만들지 않음(filebench-verify/run.sh -w): " + key);
            check(!saved.text().isBlank() && saved.files() != null, "출력 없음: " + key);
            check(e.java() == FileExamples.DEFAULT_JAVA || !e.runnable(), "바로 돌리는 예제는 Java 8 문법으로: " + key);
            if (e.runnable()) {
                plain.add(e);
            }
        }
        check(results.size() == examples.size(), "지운 예제의 결과가 남음: " + (results.size() - examples.size()));
        List<String> errors = FileCompile.errors(plain, FileExamples.DEFAULT_JAVA, "");
        check(errors.isEmpty(), String.join("\n", errors));
    }

    private static void firstOfGroups(Path java, List<FileExamples.Example> examples) throws Exception {
        Map<String, FileExamples.Example> first = new HashMap<>();
        for (FileExamples.Example e : examples) {
            if (e.runnable()) {
                first.putIfAbsent(e.group(), e);
            }
        }
        ExecutorService pool = Executors.newFixedThreadPool(WORKERS);
        Map<FileExamples.Example, Future<FileBench.Output>> runs = new HashMap<>();
        for (FileExamples.Example e : first.values()) {
            runs.put(e, pool.submit(() -> FileBench.run(new LambdaBench.Run(), java, e.members(), e.usage(), e.samples(), e.setup())));
        }
        for (Map.Entry<FileExamples.Example, Future<FileBench.Output>> r : runs.entrySet()) {
            FileBench.Output o = r.getValue().get();
            check(!o.result().failed() && !o.text().isBlank(), FileResults.key(r.getKey()) + ": " + o.text());
        }
        pool.shutdown();
    }

    private static void check(boolean ok, String message) {
        checks++;
        if (!ok) {
            throw new AssertionError(message);
        }
    }
}
