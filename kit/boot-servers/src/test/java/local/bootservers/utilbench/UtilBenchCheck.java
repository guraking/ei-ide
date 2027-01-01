package local.bootservers.utilbench;

import local.bootservers.lambda.LambdaBench;
import local.bootservers.textnum.TextNumBench;

import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import java.io.File;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;

/**
 * Util 모음 점검.
 * 1. 파일 모양 · @쓰는 메서드 · @판 읽기.
 * 2. 클래스마다 전체 코드와 메서드 하나씩 고른 코드를 javac --release (8 또는 @자바) 로 경고 없이 컴파일한다.
 * 3. 실행할 수 있는 메서드는 이 JDK 로 「사용」 코드를 입력 값마다 돌린다: 결과 줄 수가 입력 값 수와 같고, @예외 값 있음 이 없으면 예외 줄이 없어야 한다.
 * 라이브러리 클래스는 -Dmoa.libs=폴더(폴더/키/*.jar) 를 줄 때만 컴파일한다. Jackson · Gson 실행까지 보려면 CLASSPATH 환경 값에 그 jar 를 넣고 띄운다.
 * 아규먼트로 파일 이름(예: StringUtil · JsonUtilGson)을 주면 그 파일만 읽어 결과 테이블을 찍는다(예제 쓸 때 확인용).
 */
public final class UtilBenchCheck {

    /** 실행마다 JVM 을 띄우므로 코어 절반만 쓴다(다른 점검과 같이 돌 때 15초 제한에 걸리지 않게). */
    private static final int WORKERS = Math.max(2, Runtime.getRuntime().availableProcessors() / 2);
    private static final int MIN_METHODS = 250;
    /** 작업대 실행으로 돌려 볼 수 있는 라이브러리(서버 · 서블릿 없이 도는 것). */
    private static final Set<String> RUN_LIBRARIES = Set.of("jackson", "gson");
    private static int failures;

    public static void main(String[] args) throws Exception {
        shapes();
        zones();
        String only = args.length > 0 ? args[0] : "";
        List<UtilCatalog.UtilClass> all = only.isEmpty() ? UtilCatalog.load() : one(only);
        int methods = 0;
        for (UtilCatalog.UtilClass c : all) {
            methods += c.methods().size();
        }
        System.out.println("클래스 " + all.size() + "개 · 메서드 " + methods + "개");
        if (only.isEmpty()) {
            check(methods >= MIN_METHODS, "메서드 " + MIN_METHODS + "개 이상: " + methods);
        }
        String libs = System.getProperty("moa.libs", "");
        compiles(all, libs, only);
        Path java = LambdaBench.javaIn(Path.of(System.getProperty("java.home")), System.getProperty("os.name").startsWith("Windows"));
        if (java == null || Runtime.version().feature() < LambdaBench.MIN_FEATURE) {
            System.out.println("이 JDK 로는 실행 점검을 못 해 건너뜀");
        } else {
            runs(all, java, System.getenv("CLASSPATH") != null, only);
        }
        if (failures > 0) {
            System.out.println("UtilBenchCheck 실패 " + failures + "건");
            System.exit(1);
        }
        System.out.println("UtilBenchCheck 통과");
    }

    private static void shapes() {
        List<UtilCatalog.UtilClass> list = UtilCatalog.parse("""
                # WebUtil
                > 웹 요청 도우미
                @표시 javax
                @import javax.servlet.http.HttpServletRequest
                @라이브러리 javax 서블릿 API(javax.servlet)
                @판 jakarta jakarta javax.servlet jakarta.servlet
                --- 공통
                private WebUtil() {
                }

                ## ip
                > 클라이언트 IP
                @쓰는 메서드 first
                @실행 안 함 요청이 있어야 합니다
                --- 메서드
                public static String ip(HttpServletRequest request) {
                    return first(request.getHeader("X-Forwarded-For"));
                }
                --- 사용
                String result = "";

                ## first
                @입력 String v
                --- 메서드
                static String first(String v) {
                    return v;
                }
                --- 사용
                String result = WebUtil.first(v);
                --- 값
                "a"
                """);
        check(list.size() == 2, "판 둘: " + list.size());
        UtilCatalog.UtilClass javax = list.get(0);
        UtilCatalog.UtilClass jakarta = list.get(1);
        check(javax.title().equals("WebUtil · javax") && jakarta.title().equals("WebUtil · jakarta"), "판 이름: " + jakarta.title());
        check(jakarta.library().key().equals("jakarta") && jakarta.library().name().contains("jakarta.servlet"), "판 라이브러리: " + jakarta.library());
        check(jakarta.imports().get(0).equals("jakarta.servlet.http.HttpServletRequest"), "판 import 바뀜");
        check(UtilCatalog.withUses(javax, List.of("ip")).equals(Set.of("ip", "first")), "쓰는 메서드 따라감");
        String code = UtilCatalog.code(javax, List.of("ip"), "com.example.common", false);
        check(code.startsWith("package com.example.common;\n\nimport javax.servlet.http.HttpServletRequest;\n\n/**\n * 웹 요청 도우미\n */\npublic final class WebUtil {\n    private WebUtil() {\n    }\n\n    /** 클라이언트 IP */\n    public static String ip("),
                "클래스 코드 모양:\n" + code);
        check(code.contains("\n    static String first(String v) {\n        return v;\n    }\n}\n"), "쓰는 메서드 들어감 · 들여쓰기:\n" + code);
        String only = UtilCatalog.code(javax, List.of("first"), "", false);
        check(!only.contains("ip(") && !only.startsWith("package"), "고른 것만 · package 없음:\n" + only);
        check(UtilCatalog.code(javax, List.of("first"), "", true).startsWith("static final class WebUtil {"), "실행용 static 클래스");
        failsParse("## a\n--- 메서드\nx\n--- 사용\ny\n", "클래스 없는 메서드");
        failsParse("# A\n## a\n@쓰는 메서드 b\n--- 메서드\nx\n--- 사용\nString result = \"\";\n", "없는 쓰는 메서드");
        failsParse("# A\n## a\n--- 메서드\nx\n--- 사용\nString result = \"\";\n## a\n--- 메서드\nx\n--- 사용\nString result = \"\";\n", "메서드 키 겹침");
        failsParse("# A\n## a\n@입력 String v\n--- 메서드\nx\n--- 사용\nString result = v;\n", "값 없는 메서드");
        failsParse("# A\n## a\n--- 사용\nString result = \"\";\n", "메서드 영역 없음");
        failsParse("# A\n@모름 x\n## a\n--- 메서드\nx\n--- 사용\nString result = \"\";\n", "모르는 머리 줄");
    }

    /** 지역 목록의 시간대가 모두 있는 이름이고, 나라마다 첫 줄이 DateUtil.zoneOfCountry 의 테이블과 같다. 고를 자리도 맞게 찾는다. */
    private static void zones() throws Exception {
        List<ZonePick.Zone> zones = ZonePick.load();
        Set<String> expected = new java.util.TreeSet<>();
        Set<String> seen = new java.util.HashSet<>();
        for (ZonePick.Zone z : zones) {
            java.time.ZoneId.of(z.id());
            check(seen.add(z.country() + z.id()), "지역이 겹침: " + z);
        }
        List<ZonePick.Zone> countries = ZonePick.countries(zones);
        for (ZonePick.Zone z : countries) {
            check(z.hasCountry() && expected.add(z.country() + "=" + z.id()), "나라 줄이 이어지지 않음: " + z);
        }
        Set<String> table = new java.util.TreeSet<>();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("[A-Z]{2}=[A-Z][A-Za-z_]+(?:/[A-Za-z_-]+)+")
                .matcher(one("DateUtil").get(0).method("zoneOfCountry").body());
        while (m.find()) {
            table.add(m.group());
        }
        check(table.size() > 200 && table.equals(expected), "zones.tsv 와 DateUtil.zoneOfCountry 가 다름");

        List<TextNumBench.Param> params = TextNumBench.params("LocalDateTime dt, String timeZone, String country");
        String values = "null | null | \"US\"\n2026-12-20T00:30 | \"UTC\" | null";
        check(ZonePick.pickable(params) && !ZonePick.pickable(TextNumBench.params("String v, LocalDateTime zone")), "고를 수 있는 파라미터");
        check(ZonePick.spot(params, values, 0).equals(new ZonePick.Spot(7, 11, "timeZone", false)), "커서가 일시에 있으면 그 줄의 첫 자리");
        check(ZonePick.spot(params, values, 16).equals(new ZonePick.Spot(14, 18, "country", true)), "커서가 국가에 있으면 국가");
        ZonePick.Spot second = ZonePick.spot(params, values, values.indexOf("UTC"));
        check(values.substring(second.start(), second.end()).equals("\"UTC\""), "둘째 줄 시간대: " + second);
        check(ZonePick.spot(params, "null | null", 0) == null, "값 수가 다른 줄");
    }

    /** 클래스마다 javac 한 번: 전체 코드 + 메서드 하나씩(쓰는 메서드 포함)을 다른 패키지로 함께 컴파일한다. */
    private static void compiles(List<UtilCatalog.UtilClass> all, String libs, String only) throws Exception {
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        if (javac == null) {
            check(false, "javac 가 없는 JDK 입니다");
            return;
        }
        ExecutorService pool = Executors.newFixedThreadPool(WORKERS);
        List<Future<String>> jobs = new ArrayList<>();
        for (int i = 0; i < all.size(); i++) {
            UtilCatalog.UtilClass c = all.get(i);
            List<String> classpath = new ArrayList<>();
            if (!c.library().none()) {
                if (libs.isEmpty()) {
                    System.out.println("라이브러리 폴더가 없어 컴파일 건너뜀: " + c.title());
                    continue;
                }
                try (Stream<Path> jars = Files.list(Path.of(libs, c.library().key()))) {
                    jars.filter(p -> p.toString().endsWith(".jar")).forEach(p -> classpath.add(p.toString()));
                }
            }
            int index = i;
            jobs.add(pool.submit(() -> compile(javac, c, index, classpath)));
        }
        try {
            for (Future<String> job : jobs) {
                String error = job.get();
                check(error.isEmpty(), error);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    private static String compile(JavaCompiler javac, UtilCatalog.UtilClass c, int index, List<String> classpath) throws Exception {
        List<JavaFileObject> units = new ArrayList<>();
        List<String> keys = new ArrayList<>();
        for (UtilCatalog.Method m : c.methods()) {
            keys.add(m.key());
        }
        units.add(source("moa.c" + index + ".all", c.name(), UtilCatalog.code(c, keys, "moa.c" + index + ".all", false)));
        for (int j = 0; j < c.methods().size(); j++) {
            String pkg = "moa.c" + index + ".m" + j;
            units.add(source(pkg, c.name(), UtilCatalog.code(c, List.of(c.methods().get(j).key()), pkg, false)));
        }
        Path out = Files.createTempDirectory("moa-utilcheck");
        try {
            DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
            List<String> options = new ArrayList<>(List.of("--release", String.valueOf(Math.max(8, c.java())), "-Xlint:all,-options,-serial",
                    "-encoding", "UTF-8", "-d", out.toString(), "-proc:none"));
            if (!classpath.isEmpty()) {
                options.add("-cp");
                options.add(String.join(File.pathSeparator, classpath));
            }
            try (StandardJavaFileManager files = javac.getStandardFileManager(diagnostics, null, java.nio.charset.StandardCharsets.UTF_8)) {
                javac.getTask(null, files, diagnostics, options, null, units).call();
            }
            StringBuilder errors = new StringBuilder();
            for (Diagnostic<? extends JavaFileObject> d : diagnostics.getDiagnostics()) {
                if (d.getKind() == Diagnostic.Kind.NOTE) {
                    continue;
                }
                String where = d.getSource() == null ? "" : d.getSource().getName() + ":" + d.getLineNumber() + " ";
                errors.append("\n  ").append(d.getKind()).append(' ').append(where).append(d.getMessage(null));
            }
            return errors.length() == 0 ? "" : c.title() + " 컴파일" + errors;
        } finally {
            try (Stream<Path> walk = Files.walk(out)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            }
        }
    }

    private static JavaFileObject source(String pkg, String name, String code) {
        return new SimpleJavaFileObject(URI.create("string:///" + pkg.replace('.', '/') + "/" + name + ".java"), JavaFileObject.Kind.SOURCE) {
            @Override
            public CharSequence getCharContent(boolean ignoreEncodingErrors) {
                return code;
            }
        };
    }

    private static void runs(List<UtilCatalog.UtilClass> all, Path java, boolean libsOnClasspath, String only) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(WORKERS);
        List<Future<String>> jobs = new ArrayList<>();
        int skipped = 0;
        for (UtilCatalog.UtilClass c : all) {
            boolean library = !c.library().none();
            if (library && !(libsOnClasspath && RUN_LIBRARIES.contains(c.library().key()))) {
                skipped += c.methods().size();
                continue;
            }
            String imports = UtilCatalog.importLines(c);
            String helper = UtilCatalog.code(c, keysOf(c), "", true);
            for (UtilCatalog.Method m : c.methods()) {
                if (!m.runnable()) {
                    skipped++;
                    continue;
                }
                jobs.add(pool.submit(() -> run(java, c, m, imports, helper, !only.isEmpty())));
            }
        }
        try {
            for (Future<String> job : jobs) {
                String error = job.get();
                check(error.isEmpty(), error);
            }
        } finally {
            pool.shutdownNow();
        }
        System.out.println("실행 " + jobs.size() + "개 · 실행 안 함 " + skipped + "개");
    }

    private static String run(Path java, UtilCatalog.UtilClass c, UtilCatalog.Method m, String imports, String helper, boolean dump)
            throws Exception {
        String name = c.title() + "." + m.key();
        TextNumBench.Output o = TextNumBench.run(new LambdaBench.Run(), java, imports, helper, m.params(), m.results(), m.usage(), m.values());
        // 다른 점검과 같이 돌아 PC 가 바쁘면 오래 걸리는 해시(PBKDF2)가 시간을 넘길 수 있어 한 번 더 돌린다.
        if (o.result().timedOut()) {
            o = TextNumBench.run(new LambdaBench.Run(), java, imports, helper, m.params(), m.results(), m.usage(), m.values());
        }
        if (dump) {
            StringBuilder sb = new StringBuilder("\n=== " + name + " " + o.columns() + "\n");
            for (TextNumBench.Row r : o.rows()) {
                sb.append(r.error() ? "  ! " : "    ").append(r.cells()).append('\n');
            }
            if (!o.output().isBlank()) {
                sb.append("  출력: ").append(o.output().strip()).append('\n');
            }
            System.out.print(sb);
        }
        if (!o.result().compiled() || o.columns().isEmpty()) {
            return name + " 실행 실패" + (o.result().timedOut() ? "(시간 초과)" : "") + ": " + o.output();
        }
        int expected = TextNumBench.values(m.values(), TextNumBench.params(m.params()).size()).size();
        if (o.rows().size() != expected) {
            return name + " 결과 줄 수 " + o.rows().size() + " (입력 값 " + expected + ")";
        }
        int errors = 0;
        for (TextNumBench.Row r : o.rows()) {
            if (r.error()) {
                errors++;
                if (!m.errorsOk()) {
                    return name + " 예외 줄: " + r.cells();
                }
            }
        }
        if (errors == o.rows().size()) {
            return name + " 모든 줄이 예외";
        }
        return "";
    }

    private static List<UtilCatalog.UtilClass> one(String file) throws Exception {
        try (java.io.InputStream in = UtilCatalog.class.getResourceAsStream(UtilCatalog.DIR + file + ".txt")) {
            if (in == null) {
                throw new IllegalArgumentException("파일이 없습니다: " + file);
            }
            return UtilCatalog.parse(new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
        }
    }

    private static List<String> keysOf(UtilCatalog.UtilClass c) {
        List<String> keys = new ArrayList<>();
        for (UtilCatalog.Method m : c.methods()) {
            keys.add(m.key());
        }
        return keys;
    }

    private static void failsParse(String text, String what) {
        try {
            UtilCatalog.parse(text);
            check(false, "틀린 모양을 받아들임: " + what);
        } catch (IllegalArgumentException expected) {
            // 기대한 대로
        }
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            failures++;
            System.out.println("실패: " + what);
        }
    }
}
