package bench;

import local.bootservers.apicall.ApiCallExamples;
import local.bootservers.apicall.ApiCallExamples.Client;
import local.bootservers.apicall.ApiCallExamples.Example;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ConfigurableApplicationContext;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.io.StringReader;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 작업대 예제를 실제 Spring Boot 로 돌려 본다(설치본에 안 들어감, run.sh 가 부른다). 예제 · 클라이언트마다 하나씩 띄운다.
 * gen  &lt;예제.txt...&gt; &lt;src 폴더&gt; [찾는 글] : 패키지 bench.exNNNN.클라이언트 로 코드 · BenchApp · BenchVerify 를 쓴다.
 * run  &lt;예제.txt...&gt; [찾는 글]  : 컴파일된 예제를 하나씩 띄워 동작 줄을 확인한다.
 */
public final class ApiCallVerify {

    private static final int BOOT = Integer.getInteger("apicall.boot");
    private static final int PORT = Integer.getInteger("apicall.port");
    private static final Path BASE = Path.of(System.getProperty("apicall.base"));
    private static final String PASSWORD = "changeit";
    private static final Pattern TYPE = Pattern.compile("(?m)^(?:public |final |abstract )*(?:class|record|interface|enum|@interface)\\s+(\\w+)");
    /** 예제가 쓰는 주소: self-signed 는 스스로 서명한 인증서의 https, 나머지는 http 가짜 서버로 바꾼다. */
    private static final Pattern SELF_SIGNED = Pattern.compile("https://self-signed\\.example\\.com");
    private static final Pattern HOST = Pattern.compile("https?://(?:[a-z0-9-]+\\.)?example\\.com");
    /** 예제가 쓰는 신뢰 저장소 경로 · 비밀번호는 이 값으로 적는다. */
    private static final String TRUST_STORE = "C:/certs/partner-trust.p12";

    private record Case(int index, Example example, Client client) {
        String pkg() {
            return String.format("bench.ex%04d.%s", index + 1, client.label().toLowerCase(java.util.Locale.ROOT));
        }

        String name() {
            return "[" + client.label() + "] " + example.group() + " / " + example.title();
        }
    }

    public static void main(String[] args) throws Exception {
        List<Example> examples = new ArrayList<>();
        int i = 1;
        while (i < args.length && args[i].endsWith(".txt")) {
            Path file = Path.of(args[i++]);
            try {
                examples.addAll(ApiCallExamples.parse(Files.readString(file)));
            } catch (IllegalArgumentException e) {
                System.out.println(file.getFileName() + ": " + e.getMessage());
                System.exit(1);
            }
        }
        boolean gen = args[0].equals("gen");
        Path src = gen ? Path.of(args[i++]) : null;
        String filter = i < args.length ? args[i] : "";
        List<Case> cases = new ArrayList<>();
        for (int n = 0; n < examples.size(); n++) {
            Example e = examples.get(n);
            if (e.title().endsWith(BOOT == 2 ? ApiCallExamples.BOOT3_ONLY : ApiCallExamples.BOOT2_ONLY) || !(e.group() + e.title()).contains(filter)) {
                continue;
            }
            for (Client c : e.codes().keySet()) {
                if (BOOT != 2 || c != Client.REST_CLIENT) {
                    cases.add(new Case(n, e, c));
                }
            }
        }
        if (gen) {
            for (Case c : cases) {
                gen(c, src);
            }
            System.out.println(cases.size() + "개 코드를 썼습니다.");
        } else {
            System.exit(run(cases));
        }
    }

    private static String local(String text) {
        String out = SELF_SIGNED.matcher(text).replaceAll("https://localhost:" + (PORT + 1));
        out = HOST.matcher(out).replaceAll("http://localhost:" + PORT);
        return out.replace(TRUST_STORE, BASE.resolve("trust.p12").toString());
    }

    private static void gen(Case c, Path src) throws IOException {
        Path dir = src.resolve(c.pkg().replace('.', '/'));
        Files.createDirectories(dir);
        StringBuilder imports = new StringBuilder();
        List<StringBuilder> chunks = new ArrayList<>();
        boolean closed = true;
        for (String line : local(c.example().codes().get(c.client())).split("\n", -1)) {
            if (line.startsWith("import ")) {
                imports.append(line).append('\n');
                continue;
            }
            // 줄 맨 앞의 } 뒤에 나오는 글은 다음 클래스다
            if (closed && !line.isBlank()) {
                chunks.add(new StringBuilder());
                closed = false;
            }
            if (!chunks.isEmpty()) {
                chunks.get(chunks.size() - 1).append(line).append('\n');
            }
            closed = closed || line.startsWith("}");
        }
        String header = "package " + c.pkg() + ";\n// " + c.name() + "\n" + imports;
        for (StringBuilder chunk : chunks) {
            Matcher m = TYPE.matcher(chunk);
            if (!m.find()) {
                throw new IllegalArgumentException(c.name() + ": 클래스 이름을 못 찾았습니다: " + chunk);
            }
            Files.writeString(dir.resolve(m.group(1) + ".java"), header + chunk);
        }
        boolean mapper = imports.indexOf("ibatis.annotations.Mapper;") >= 0;
        Files.writeString(dir.resolve("BenchApp.java"), "package " + c.pkg() + ";\n@org.springframework.boot.autoconfigure.SpringBootApplication\n"
                + (mapper ? "@org.mybatis.spring.annotation.MapperScan(annotationClass = org.apache.ibatis.annotations.Mapper.class)\n" : "")
                + "public class BenchApp {}\n");
        Files.writeString(dir.resolve("BenchVerify.java"), header + "import bench.FakeServer.*;\nimport java.util.*;\nimport java.math.*;\nimport java.time.*;\n"
                + "public class BenchVerify {\n    public static void run(bench.Ctx c) throws Throwable {\n" + local(c.example().checks().get(c.client()))
                + "\n    }\n}\n");
    }

    private static int run(List<Case> cases) throws Exception {
        FakeServer server = new FakeServer(PORT, BASE.resolve("server.p12"), PASSWORD);
        PrintStream console = System.out;
        int failed = 0;
        for (Case c : cases) {
            List<String> failures = new ArrayList<>();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            System.setOut(new PrintStream(out, true, StandardCharsets.UTF_8));
            try {
                runOne(c, server, out, failures);
            } catch (Throwable t) {
                failures.add("실행 실패: " + t);
                for (StackTraceElement s : t.getStackTrace()) {
                    if (s.getClassName().startsWith("bench.ex")) {
                        failures.add("    " + s);
                    }
                }
            } finally {
                System.setOut(console);
            }
            if (!failures.isEmpty()) {
                failed++;
                console.println("FAIL " + c.pkg() + " " + c.name());
                for (String f : failures) {
                    console.println("    " + f);
                }
            }
        }
        console.println("Boot " + BOOT + ": " + cases.size() + "개 중 " + failed + "개 실패");
        return failed == 0 && !cases.isEmpty() ? 0 : 1;
    }

    private static void runOne(Case c, FakeServer server, ByteArrayOutputStream out, List<String> failures) throws Throwable {
        Properties props = new Properties();
        props.put("spring.main.banner-mode", "off");
        props.put("spring.main.log-startup-info", "false");
        props.put("logging.level.root", "ERROR");
        props.put("logging.level.bench", "DEBUG");
        props.put("logging.pattern.console", "%level %msg%n");
        props.put("spring.datasource.url", "jdbc:h2:mem:" + c.pkg().replace('.', '_') + ";MODE=Oracle;DB_CLOSE_DELAY=-1");
        props.put("mybatis.configuration.map-underscore-to-camel-case", "true");
        if (BOOT == 3) {
            // 확인용 classpath 에는 Apache HttpClient 도 있다. 라이브러리를 더하지 않은 프로젝트와 같게 JDK 클라이언트를 쓴다
            props.put("spring.http.client.factory", "jdk");
        }
        server.reset(local(c.example().server()));
        SpringApplication app = new SpringApplication(Class.forName(c.pkg() + ".BenchApp"));
        app.setWebApplicationType(WebApplicationType.NONE);
        app.setDefaultProperties(props);
        Properties own = new Properties();
        own.load(new StringReader(local(c.example().settings())));
        List<String> argv = new ArrayList<>();
        for (String name : own.stringPropertyNames()) {
            argv.add("--" + name + "=" + own.getProperty(name));
        }
        try (ConfigurableApplicationContext context = app.run(argv.toArray(new String[0]))) {
            List<ApiCallExamples.Row> rows = c.example().rows().get(c.client());
            List<String> results = new ArrayList<>();
            for (ApiCallExamples.Row r : rows) {
                results.add(r.result());
            }
            Ctx ctx = new Ctx(context, server, out, results, failures);
            Method verify = Class.forName(c.pkg() + ".BenchVerify").getMethod("run", Ctx.class);
            try {
                verify.invoke(null, ctx);
            } catch (InvocationTargetException ex) {
                throw ex.getCause();
            }
            for (int i = 1; i <= rows.size(); i++) {
                if (!ctx.checked.contains(i)) {
                    failures.add(i + "번째 줄을 확인하지 않았습니다: " + rows.get(i - 1).when());
                }
            }
            if (!ctx.allowUnknown) {
                for (String u : server.unknown()) {
                    failures.add("가짜 서버에 없는 요청: " + u);
                }
            }
        }
    }
}
