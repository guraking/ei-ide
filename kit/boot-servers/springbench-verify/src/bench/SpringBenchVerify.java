package bench;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import local.bootservers.spring.SpringExamples;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.method.annotation.HandlerMethodValidationException;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 작업대 예제를 실제 Spring Boot 로 돌려 본다(설치본에 안 들어감, run.sh 가 부른다).
 * gen  &lt;examples.txt...&gt; &lt;src 폴더&gt; : 예제마다 bench.exNNNN 패키지로 코드 · App · Verify 를 쓴다.
 * run  &lt;examples.txt...&gt; [제목에 들어간 글]  : 컴파일된 예제를 하나씩 띄워 동작 줄을 확인한다.
 */
public final class SpringBenchVerify {

    private static final Pattern REQUEST = Pattern.compile("^(GET|POST|PUT|PATCH|DELETE) (\\S+)(?: (.+))?$");
    private static final Pattern STATUS = Pattern.compile("^(\\d{3})(?: (.+))?$");
    private static final Pattern EXCEPTION = Pattern.compile("^([A-Z]\\w*(?:Exception|Error))(?: (.+))?$");
    private static final Pattern TYPE = Pattern.compile("\\b(?:class|record|interface|enum|@interface)\\s+(\\w+)");
    private static final Pattern USE = Pattern.compile("c\\.(?:row|http)\\(\\s*(\\d+)");
    private static final ObjectMapper JSON = new ObjectMapper();

    public static void main(String[] args) throws Exception {
        List<Path> files = new ArrayList<>();
        int i = 1;
        while (i < args.length && args[i].endsWith(".txt")) {
            files.add(Path.of(args[i++]));
        }
        List<SpringExamples.Example> examples = new ArrayList<>();
        for (Path f : files) {
            examples.addAll(SpringExamples.parse(Files.readString(f)));
        }
        if (args[0].equals("gen")) {
            gen(examples, Path.of(args[i]));
        } else {
            System.exit(run(examples, i < args.length ? args[i] : null));
        }
    }

    static String pkg(int index) {
        return String.format("bench.ex%04d", index + 1);
    }

    private static void gen(List<SpringExamples.Example> examples, Path src) throws IOException {
        for (int n = 0; n < examples.size(); n++) {
            SpringExamples.Example e = examples.get(n);
            String pkg = pkg(n);
            Path dir = src.resolve(pkg.replace('.', '/'));
            Files.createDirectories(dir);
            StringBuilder imports = new StringBuilder();
            List<String> chunk = new ArrayList<>();
            List<List<String>> chunks = new ArrayList<>();
            boolean head = true;
            for (String line : e.code().split("\n", -1)) {
                if (head && (line.startsWith("import ") || line.isBlank())) {
                    imports.append(line).append('\n');
                    continue;
                }
                head = false;
                if (!line.isEmpty() && !Character.isWhitespace(line.charAt(0)) && !line.startsWith("}") && lastLine(chunk).startsWith("}")) {
                    chunks.add(chunk);
                    chunk = new ArrayList<>();
                }
                if (!(chunk.isEmpty() && line.isBlank())) {
                    chunk.add(line);
                }
            }
            if (!chunk.isEmpty()) {
                chunks.add(chunk);
            }
            String header = "package " + pkg + ";\n// " + e.group() + " / " + e.title() + "\nimport bench.support.*;\n" + imports;
            for (List<String> c : chunks) {
                Matcher m = TYPE.matcher(String.join("\n", c));
                if (!m.find()) {
                    throw new IllegalArgumentException("「" + e.title() + "」: 클래스 이름을 못 찾았습니다: " + c.get(0));
                }
                Files.writeString(dir.resolve(m.group(1) + ".java"), header + String.join("\n", c) + "\n");
            }
            Files.writeString(dir.resolve("BenchApp.java"), "package " + pkg + ";\n"
                    + "@org.springframework.boot.autoconfigure.SpringBootApplication(scanBasePackages = {\"" + pkg + "\", \"bench.support\"})\n"
                    + "@org.mybatis.spring.annotation.MapperScan(basePackages = {\"" + pkg + "\", \"bench.support\"}, annotationClass = org.apache.ibatis.annotations.Mapper.class)\n"
                    + "public class BenchApp {}\n");
            Files.writeString(dir.resolve("BenchVerify.java"), header + "import java.util.*;\nimport java.math.*;\nimport java.time.*;\n"
                    + "import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;\n"
                    + "public class BenchVerify {\n    public static void run(bench.Ctx c) throws Throwable {\n" + e.check() + "\n    }\n}\n");
        }
        System.out.println(examples.size() + "개 예제 코드를 썼습니다.");
    }

    private static String lastLine(List<String> chunk) {
        for (int i = chunk.size() - 1; i >= 0; i--) {
            if (!chunk.get(i).isBlank()) {
                return chunk.get(i);
            }
        }
        return "";
    }

    private static int run(List<SpringExamples.Example> examples, String filter) throws Exception {
        int failed = 0;
        int ran = 0;
        for (int n = 0; n < examples.size(); n++) {
            SpringExamples.Example e = examples.get(n);
            if (filter != null && !e.title().contains(filter) && !e.group().contains(filter)) {
                continue;
            }
            ran++;
            List<String> failures = new ArrayList<>();
            try {
                runOne(n, e, failures);
            } catch (Throwable t) {
                failures.add("실행 실패: " + t);
            }
            if (!failures.isEmpty()) {
                failed++;
                System.out.println("FAIL " + pkg(n) + " " + e.group() + " / " + e.title());
                for (String f : failures) {
                    System.out.println("    " + f);
                }
            }
        }
        System.out.println(ran + "개 중 " + failed + "개 실패");
        return failed == 0 ? 0 : 1;
    }

    private static void runOne(int n, SpringExamples.Example e, List<String> failures) throws Throwable {
        String pkg = pkg(n);
        Class<?> app = Class.forName(pkg + ".BenchApp");
        Properties props = new Properties();
        props.put("server.port", "0");
        props.put("spring.main.banner-mode", "off");
        props.put("logging.level.root", "ERROR");
        props.put("spring.datasource.url", "jdbc:h2:mem:" + pkg.replace('.', '_') + ";DB_CLOSE_DELAY=-1");
        props.put("spring.sql.init.mode", "always");
        props.put("spring.sql.init.schema-locations", "classpath:bench/schema.sql");
        props.put("spring.sql.init.data-locations", "classpath:bench/data.sql");
        props.put("mybatis.configuration.map-underscore-to-camel-case", "true");
        props.load(new java.io.StringReader(e.settings()));
        SpringApplication application = new SpringApplication(app);
        application.setDefaultProperties(props);
        // 설정 영역이 기본값보다 앞서야 하므로 명령줄 아규먼트로도 넘긴다
        List<String> argv = new ArrayList<>();
        for (String line : e.settings().split("\n")) {
            if (!line.isBlank() && !line.startsWith("#")) {
                argv.add("--" + line.strip());
            }
        }
        try (ConfigurableApplicationContext context = application.run(argv.toArray(new String[0]))) {
            MockMvc mvc = MockMvcBuilders.webAppContextSetup((WebApplicationContext) context).build();
            List<String> results = new ArrayList<>();
            for (SpringExamples.Row r : e.rows()) {
                results.add(r.result());
            }
            Ctx c = new Ctx(context, mvc, results, failures);
            TreeSet<Integer> custom = new TreeSet<>();
            Matcher use = USE.matcher(e.check());
            while (use.find()) {
                custom.add(Integer.parseInt(use.group(1)));
            }
            for (int i = 0; i < e.rows().size(); i++) {
                Matcher m = REQUEST.matcher(e.rows().get(i).when());
                if (m.matches() && !custom.contains(i + 1)) {
                    MockHttpServletRequestBuilder req = MockMvcRequestBuilders.request(m.group(1), java.net.URI.create(m.group(2)));
                    if (m.group(3) != null) {
                        req.contentType(MediaType.APPLICATION_JSON).content(m.group(3));
                    }
                    c.http(i + 1, req);
                }
            }
            Method verify = Class.forName(pkg + ".BenchVerify").getMethod("run", Ctx.class);
            try {
                verify.invoke(null, c);
            } catch (java.lang.reflect.InvocationTargetException ex) {
                throw ex.getCause();
            }
            for (int i = 1; i <= e.rows().size(); i++) {
                if (!c.checked.contains(i)) {
                    failures.add(i + "번째 줄을 확인하지 않았습니다: " + e.rows().get(i - 1).when());
                }
            }
        }
    }

    /** 요청을 보내 「상태[ 본문 · 예외 이름[ 필드들]]」 결과와 맞는지 본다. 맞으면 null. */
    static String compare(MockMvc mvc, RequestBuilder request, String expected) {
        Matcher s = STATUS.matcher(expected);
        if (!s.matches()) {
            return "결과는 상태 코드로 시작해야 합니다: " + expected;
        }
        int status;
        String body;
        Throwable thrown = null;
        try {
            MvcResult r = mvc.perform(request).andReturn();
            status = r.getResponse().getStatus();
            body = r.getResponse().getContentAsString(StandardCharsets.UTF_8);
            thrown = r.getResolvedException();
        } catch (Exception ex) {
            status = 500;
            body = "";
            thrown = ex.getCause() != null ? ex.getCause() : ex;
        }
        String actual = status + (body.isEmpty() ? "" : " " + body) + (thrown == null ? "" : " (" + thrown.getClass().getSimpleName() + ")");
        if (status != Integer.parseInt(s.group(1))) {
            return "결과 「" + expected + "」, 실제 「" + actual + "」";
        }
        String rest = s.group(2);
        if (rest == null) {
            return null;
        }
        Matcher ex = EXCEPTION.matcher(rest);
        if (ex.matches() && !rest.startsWith("{")) {
            String name = thrown == null ? "(예외 없음)" : thrown.getClass().getSimpleName();
            if (!name.equals(ex.group(1))) {
                return "예외 「" + ex.group(1) + "」, 실제 「" + actual + "」";
            }
            if (ex.group(2) != null) {
                TreeSet<String> want = new TreeSet<>();
                for (String f : ex.group(2).split(",")) {
                    want.add(f.strip());
                }
                TreeSet<String> got = fields(thrown);
                if (!want.equals(got)) {
                    return "필드 " + want + ", 실제 " + got;
                }
            }
            return null;
        }
        String first = rest.substring(0, 1);
        if ("{[\"".contains(first)) {
            try {
                JsonNode w = JSON.readTree(rest);
                JsonNode g = JSON.readTree(body);
                return w.equals(g) ? null : "본문 「" + rest + "」, 실제 「" + body + "」";
            } catch (IOException io) {
                return "본문이 JSON 이 아닙니다: " + body;
            }
        }
        return rest.equals(body) ? null : "본문 「" + rest + "」, 실제 「" + body + "」";
    }

    private static TreeSet<String> fields(Throwable t) {
        TreeSet<String> out = new TreeSet<>();
        if (t instanceof BindException b) {
            for (FieldError f : b.getFieldErrors()) {
                out.add(f.getField());
            }
            for (org.springframework.validation.ObjectError g : b.getGlobalErrors()) {
                out.add(g.getObjectName());
            }
        } else if (t instanceof HandlerMethodValidationException h) {
            for (org.springframework.validation.method.ParameterValidationResult r : h.getParameterValidationResults()) {
                out.add(r.getMethodParameter().getParameterName());
            }
        } else if (t instanceof ConstraintViolationException c) {
            for (ConstraintViolation<?> v : c.getConstraintViolations()) {
                String last = null;
                for (jakarta.validation.Path.Node node : v.getPropertyPath()) {
                    last = node.getName();
                }
                out.add(last);
            }
        }
        return out;
    }
}
