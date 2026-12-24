package bench;

import local.bootservers.spring.SpringExamples;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.security.core.context.SecurityContextHolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 로그인 · 권한 작업대 예제를 실제 Spring Boot(Tomcat)로 돌려 본다(설치본에 안 들어감, run.sh 가 부른다).
 * gen 3|27 작업폴더 찾는글 예제파일... : 예제마다 bench.exNNNN(고치기 전 코드는 bench.exNNNNb) 패키지를 쓴다.
 * run 3|27 몇번째/몇개 찾는글 예제파일... : 나눠 맡은 예제를 하나씩 띄워 동작 줄을 확인한다.
 */
public final class SecurityBenchVerify {

    /** 「GET /api/parts {"a":1}  (kim · USER; Origin: http://a)」 */
    private static final Pattern REQUEST = Pattern.compile("^(?:" + Ctx.BEFORE + ")?(GET|POST|PUT|PATCH|DELETE|OPTIONS) (\\S+)(?: (\\S.*?))??(?:  \\((.+)\\))?$");
    private static final Pattern TYPE = Pattern.compile("\\b(?:class|record|interface|enum|@interface)\\s+(\\w+)");
    private static final Pattern USE = Pattern.compile("c\\.(?:row|http)\\(\\s*(\\d+)");
    private static final Pattern PROPERTY = Pattern.compile("^[\\w.\\[\\]-]+=.*$");

    public static void main(String[] args) throws Exception {
        boolean old = args[1].equals("27");
        List<SpringExamples.Example> examples = new ArrayList<>();
        for (int i = 4; i < args.length; i++) {
            examples.addAll(SpringExamples.parse(Files.readString(Path.of(args[i]))));
        }
        if (args[0].equals("gen")) {
            gen(examples, old, Path.of(args[2]), args[3]);
            System.exit(0);
        }
        String[] part = args[2].split("/");
        System.exit(run(examples, old, Integer.parseInt(part[0]), Integer.parseInt(part[1]), args[3]));
    }

    private static boolean picked(SpringExamples.Example e, String filter) {
        return filter.isEmpty() || e.title().contains(filter) || e.group().contains(filter);
    }

    private static void gen(List<SpringExamples.Example> examples, boolean old, Path work, String filter) throws IOException {
        for (int n = 0; n < examples.size(); n++) {
            SpringExamples.Example e = examples.get(n);
            if (!picked(e, filter)) {
                continue;
            }
            Map<String, String> code = split(e, old ? e.code27() : e.code());
            write(e, code, old, work, pkg(n));
            if (!e.before().isEmpty()) {
                Map<String, String> broken = new LinkedHashMap<>(code);
                broken.putAll(split(e, old ? SpringExamples.boot27(e.before()) : e.before()));
                write(e, broken, old, work, pkg(n) + "b");
            }
        }
    }

    private static String pkg(int index) {
        return String.format("bench.ex%04d", index + 1);
    }

    /** 한 글에 이어 쓴 최상위 클래스들을 클래스 이름 → 「import + 클래스」 로 나눈다. */
    private static Map<String, String> split(SpringExamples.Example e, String code) {
        StringBuilder imports = new StringBuilder();
        List<StringBuilder> chunks = new ArrayList<>();
        StringBuilder chunk = new StringBuilder();
        boolean closed = false;
        for (String line : code.split("\n", -1)) {
            if (line.startsWith("import ")) {
                imports.append(line).append('\n');
                continue;
            }
            if (closed && !line.isBlank()) {
                chunks.add(chunk);
                chunk = new StringBuilder();
                closed = false;
            }
            chunk.append(line).append('\n');
            closed |= line.equals("}");
        }
        chunks.add(chunk);
        Map<String, String> out = new LinkedHashMap<>();
        for (StringBuilder c : chunks) {
            Matcher m = TYPE.matcher(c.toString().replaceAll("(?m)^\\s*(//|\\*|/\\*).*$", ""));
            if (!m.find()) {
                throw new IllegalArgumentException("「" + e.title() + "」: 클래스 이름을 못 찾았습니다: " + c);
            }
            if (out.put(m.group(1), imports + c.toString()) != null) {
                throw new IllegalArgumentException("「" + e.title() + "」: 클래스가 두 번 나옵니다: " + m.group(1));
            }
        }
        return out;
    }

    private static void write(SpringExamples.Example e, Map<String, String> code, boolean old, Path work, String pkg) throws IOException {
        Path dir = Files.createDirectories(work.resolve("src").resolve(pkg.replace('.', '/')));
        String head = "package " + pkg + ";\n// " + e.group() + " / " + e.title() + "\nimport bench.support.*;\n";
        StringBuilder imports = new StringBuilder();
        for (Map.Entry<String, String> c : code.entrySet()) {
            Files.writeString(dir.resolve(c.getKey() + ".java"), head + c.getValue());
            for (String line : c.getValue().split("\n")) {
                if (line.startsWith("import ") && imports.indexOf(line) < 0) {
                    imports.append(line).append('\n');
                }
            }
        }
        // 매퍼만 전체 이름으로 등록한다. 예제가 같은 이름의 매퍼를 직접 만들어도 겹치지 않는다
        Files.writeString(dir.resolve("BenchApp.java"), "package " + pkg + ";\n"
                + "@org.springframework.boot.autoconfigure.SpringBootApplication\n"
                + "@org.springframework.context.annotation.Import(bench.Harness.class)\n"
                + "@org.mybatis.spring.annotation.MapperScan(basePackages = {\"" + pkg + "\", \"bench.support\"}, annotationClass = org.apache.ibatis.annotations.Mapper.class,\n"
                + "        nameGenerator = org.springframework.context.annotation.FullyQualifiedAnnotationBeanNameGenerator.class)\n"
                + "public class BenchApp {}\n");
        Path verify = Files.createDirectories(work.resolve("verify").resolve(pkg.replace('.', '/')));
        Files.writeString(verify.resolve("BenchVerify.java"), head + imports + "import java.util.*;\nimport java.time.*;\nimport bench.*;\n"
                + "public class BenchVerify {\n    public static void run(bench.Ctx c) throws Throwable {\n" + (old ? SpringExamples.boot27(e.check()) : e.check())
                + "\n    }\n}\n");
    }

    private static int run(List<SpringExamples.Example> examples, boolean old, int part, int parts, String filter) {
        int failed = 0;
        int ran = 0;
        for (int n = 0; n < examples.size(); n++) {
            SpringExamples.Example e = examples.get(n);
            if (!picked(e, filter) || n % parts != part) {
                continue;
            }
            ran++;
            List<String> failures = new ArrayList<>();
            TreeSet<Integer> checked = new TreeSet<>();
            runApp(pkg(n), e, old, false, failures, checked);
            if (!e.before().isEmpty()) {
                runApp(pkg(n) + "b", e, old, true, failures, checked);
            }
            List<SpringExamples.Row> rows = old ? e.rows27() : e.rows();
            for (int i = 1; i <= rows.size(); i++) {
                if (!checked.contains(i)) {
                    failures.add(i + "번째 줄을 확인하지 않았습니다: " + rows.get(i - 1).when());
                }
            }
            if (!failures.isEmpty()) {
                failed++;
                System.out.println("FAIL " + pkg(n) + " " + e.group() + " / " + e.title());
                for (String f : failures) {
                    System.out.println("    " + f);
                }
            }
        }
        System.out.println("Boot " + (old ? "2.7" : "3") + ": " + ran + "개 중 " + failed + "개 실패");
        return failed == 0 ? 0 : 1;
    }

    /** 설정 영역에서 프로퍼티 줄과 SQL 을 가른다. 디펜던시 줄(implementation …) · # 주석은 건너뛴다. */
    private static List<String> settings(SpringExamples.Example e, StringBuilder sql) {
        List<String> out = new ArrayList<>();
        boolean inSql = false;
        for (String line : e.settings().split("\n")) {
            String t = line.strip();
            if (t.startsWith("--") || t.isEmpty()) {
                continue;
            }
            inSql |= t.matches("(?i)(CREATE|INSERT|UPDATE|ALTER) .*");
            if (t.startsWith("#")) {
                inSql = false;
            } else if (inSql) {
                sql.append(line).append('\n');
            } else if (PROPERTY.matcher(t).matches()) {
                out.add("--" + FakeSso.replace(t));
            }
        }
        return out;
    }

    private static void runApp(String pkg, SpringExamples.Example e, boolean old, boolean before, List<String> failures, TreeSet<Integer> checked) {
        String mark = before ? "(고치기 전) " : "";
        List<String> mine = new ArrayList<>();
        SecurityContextHolder.setStrategyName(SecurityContextHolder.MODE_THREADLOCAL);
        try {
            StringBuilder sql = new StringBuilder();
            List<String> argv = settings(e, sql);
            argv.add("--bench.db=" + pkg.replace('.', '_'));
            if (e.check().contains("// DB 사용자")) {
                argv.add("--bench.users=true");
            }
            if (e.check().contains("// 없는 주소는 404")) {
                argv.add("--bench.fallback=false");
            }
            try (ConfigurableApplicationContext context = SpringApplication.run(Class.forName(pkg + ".BenchApp"), argv.toArray(new String[0]))) {
                int port = Integer.parseInt(context.getEnvironment().getProperty("local.server.port"));
                List<SpringExamples.Row> rows = old ? e.rows27() : e.rows();
                Ctx c = new Ctx(context, port, before, rows, mine);
                for (String s : sql.toString().split(";\\s*\\n")) {
                    if (!s.isBlank()) {
                        c.jdbc().execute(s.strip().replaceFirst(";$", ""));
                    }
                }
                try {
                    Class.forName(pkg + ".BenchVerify").getMethod("run", Ctx.class).invoke(null, c);
                } catch (java.lang.reflect.InvocationTargetException ex) {
                    throw ex.getCause();
                }
                TreeSet<Integer> custom = new TreeSet<>();
                Matcher use = USE.matcher(e.check());
                while (use.find()) {
                    custom.add(Integer.parseInt(use.group(1)));
                }
                for (int i = 1; i <= rows.size(); i++) {
                    if (!custom.contains(i) && rows.get(i - 1).when().startsWith(Ctx.BEFORE) == before) {
                        auto(c, i, rows.get(i - 1).when());
                    }
                }
                checked.addAll(c.checked);
            }
        } catch (Throwable t) {
            Throwable root = t;
            while (root.getCause() != null) {
                root = root.getCause();
            }
            mine.add("실행 실패: " + t + (root == t ? "" : "\n        원인: " + root));
        }
        for (String f : mine) {
            failures.add(mark + f);
        }
    }

    /** 줄에 적힌 그대로 보낸다. 괄호 안: 로그인 안 함 · 사용자(kim · USER) · kim 토큰 · CSRF 토큰 · 헤더(이름: 값), 「; 」 로 나눈다. */
    private static void auto(Ctx c, int n, String when) {
        Matcher m = REQUEST.matcher(when);
        if (!m.matches()) {
            return;
        }
        Client client = c.client();
        if (m.group(4) != null) {
            for (String p : m.group(4).split("; ")) {
                if (p.equals("로그인 안 함")) {
                    continue;
                }
                if (p.equals("CSRF 토큰")) {
                    client.csrf();
                } else if (p.endsWith(" 토큰")) {
                    client.bearer(c.tokens.apply(p.substring(0, p.length() - " 토큰".length())));
                } else if (p.contains(": ")) {
                    String[] h = p.split(": ", 2);
                    client.header(h[0], h[1]);
                } else {
                    String[] who = p.split(" · ", 2);
                    if (!who[0].matches("\\w+")) {
                        throw new IllegalArgumentException(n + "번째 줄: 모르는 조건입니다: " + p);
                    }
                    if (who.length == 2) {
                        String authorities = String.valueOf(Harness.find(c.services(), who[0]).getAuthorities());
                        for (String role : who[1].split(", ")) {
                            if (!authorities.contains(role)) {
                                c.failures.add(n + "번째 줄: " + who[0] + " 의 권한은 " + authorities + " 입니다.");
                            }
                        }
                    }
                    client.user(who[0]);
                }
            }
        }
        c.http(n, client.send(m.group(1), m.group(2), m.group(3)));
    }
}
