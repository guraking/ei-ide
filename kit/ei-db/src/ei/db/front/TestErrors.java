package ei.db.front;

import ei.db.ai.Json;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 테스트 결과(Vitest · Jest 의 JSON, JUnit 을 돌린 글)에서 실패를 읽는다. IntelliJ 클래스를 쓰지 않는다. */
public final class TestErrors {
  private TestErrors() {}

  /** 실패들과 돌린 테스트 수. 에러의 file 은 테스트 파일, detail 은 테스트가 적은 글. */
  public record Ran(List<JavacErrors.Error> errors, int count) {}

  /** 실패 하나에서 AI 에게 보일 줄 수. */
  private static final int LINES = 12;
  /** {@link #RUNNER} 가 실패를 나누는 글자. */
  public static final char SPLIT = '\u0001';
  private static final Pattern TEST_NAME = Pattern.compile("(?i)[._-]?(?:tests?|specs?|it)$");

  /** Vitest · Jest 의 --reporter=json · --json 이 적은 글. app 은 돌린 폴더. 틀린 글이면 IllegalArgumentException. */
  public static Ran json(String text, Path app) {
    Object root = Json.parse(text);
    List<JavacErrors.Error> out = new ArrayList<>();
    int count = 0;
    if (!(Json.at(root, "testResults") instanceof List<?> files)) return new Ran(out, 0);
    for (Object f : files) {
      String name = Json.string(f, "name");
      String file = name == null ? null : BuildErrors.file(name, app);
      String at = file == null ? String.valueOf(name).replace('\\', '/') : file;
      boolean told = false;
      if (Json.at(f, "assertionResults") instanceof List<?> tests) {
        for (Object t : tests) {
          String status = String.valueOf(Json.string(t, "status"));
          if (status.equals("passed") || status.equals("failed")) count++;
          if (!status.equals("failed")) continue;
          told = true;
          StringBuilder why = new StringBuilder();
          if (Json.at(t, "failureMessages") instanceof List<?> all) for (Object one : all) why.append(one).append('\n');
          out.add(error(at, String.valueOf(Json.string(t, "fullName")), why.toString(), app));
        }
      }
      // 테스트 파일을 읽다가 죽었다(import 한 것이 없거나 문법 에러).
      if (!told && "failed".equals(Json.string(f, "status"))) out.add(error(at, "", String.valueOf(Json.string(f, "message")), app));
    }
    return new Ran(out, count);
  }

  private static JavacErrors.Error error(String file, String test, String why, Path app) {
    int line = 0;
    Matcher m = Pattern.compile(Pattern.quote(file.substring(file.lastIndexOf('/') + 1)) + ":(\\d+)").matcher(why);
    if (m.find()) line = Integer.parseInt(m.group(1));
    return new JavacErrors.Error(file, line, test, "", lines(BuildErrors.plain(why).replace(app.toString() + (app.toString().contains("\\") ? "\\" : "/"), "")));
  }

  /** 스택을 뺀 앞의 몇 줄. */
  private static String lines(String why) {
    List<String> out = new ArrayList<>();
    for (String l : why.split("\n")) if (!l.isBlank() && !l.stripLeading().startsWith("at ") && out.size() < LINES) out.add(l.stripTrailing());
    return String.join("\n", out);
  }

  /** {@link #RUNNER} 가 적은 글: 돌린 수, 그 뒤로 실패마다 클래스 · 테스트 이름 · 스택. */
  public static Ran junit(String text) {
    String[] p = text.split(String.valueOf(SPLIT), -1);
    List<JavacErrors.Error> out = new ArrayList<>();
    for (int i = 1; i + 2 < p.length; i += 3) {
      String simple = p[i].substring(p[i].lastIndexOf('.') + 1).replaceFirst("\\$.*", "");
      Matcher m = Pattern.compile("\\(" + Pattern.quote(simple) + "\\.java:(\\d+)\\)").matcher(p[i + 2]);
      out.add(new JavacErrors.Error(p[i], m.find() ? Integer.parseInt(m.group(1)) : 0, p[i + 1], "", lines(p[i + 2])));
    }
    return new Ran(out, Integer.parseInt(p[0].strip()));
  }

  /** 테스트가 실패했을 때 먼저 볼 파일: 이름이 짝인 고친 파일, 없으면 고친 테스트 자신, 없으면 처음 고친 파일. changed 는 고친 파일들(비어 있지 않다). */
  public static String target(String test, Collection<String> changed) {
    String own = TEST_NAME.matcher(base(test)).replaceFirst("").toLowerCase(Locale.ROOT);
    for (String c : changed) if (!c.equals(test) && base(c).toLowerCase(Locale.ROOT).equals(own)) return c;
    return changed.contains(test) ? test : changed.iterator().next();
  }

  /** 테스트 파일인가. */
  public static boolean test(String path) { return path.matches(".*(?:\\.(?:test|spec)\\.[cm]?[jt]sx?|/__tests__/.*\\.[cm]?[jt]sx?)"); }

  private static String base(String path) { return path.substring(path.lastIndexOf('/') + 1).replaceFirst("\\.\\w+$", ""); }

  /** Spring 을 띄우거나 DB 에 붙는 테스트. 개발 DB 를 바꿀 수 있어 저절로 돌리지 않는다. */
  private static final Pattern HEAVY = Pattern.compile("@(?:SpringBootTest|SpringJUnit\\w*|ContextConfiguration|MybatisTest|Data\\w+Test|JdbcTest|Web\\w+Test|RestClientTest|Transactional|Testcontainers|Sql)\\b|SpringRunner|SpringJUnit4ClassRunner|SpringExtension|DriverManager|SqlSessionFactoryBuilder");
  private static final Pattern IS_TEST = Pattern.compile("@(?:Test|ParameterizedTest|RepeatedTest|TestFactory)\\b|\\bextends\\s+TestCase\\b");
  private static final Pattern EXTENDS = Pattern.compile("\\bclass\\s+\\w+(?:<[^>]*>)?\\s+extends\\s+(?!TestCase\\b)");

  /** 자바 글이 JUnit 테스트인가. */
  public static boolean junitTest(String java) { return IS_TEST.matcher(java).find(); }

  /** 저절로 돌려도 되는가. 무엇을 물려받는지 모르는 테스트도 돌리지 않는다. */
  public static boolean light(String java) { return !HEAVY.matcher(java).find() && !EXTENDS.matcher(java).find(); }

  /** 프로젝트의 JDK 로 컴파일해 돌리는 글(Java 8 문법). 파라미터: 결과를 적을 파일, 테스트 클래스들. */
  public static final String RUNNER = """
    import java.io.PrintWriter;
    import java.io.StringWriter;
    import org.junit.platform.engine.TestExecutionResult;
    import org.junit.platform.engine.discovery.DiscoverySelectors;
    import org.junit.platform.engine.support.descriptor.ClassSource;
    import org.junit.platform.engine.support.descriptor.MethodSource;
    import org.junit.platform.launcher.TestExecutionListener;
    import org.junit.platform.launcher.TestIdentifier;
    import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
    import org.junit.platform.launcher.core.LauncherFactory;

    public class MoaTests {
      public static void main(String[] args) throws Exception {
        LauncherDiscoveryRequestBuilder request = LauncherDiscoveryRequestBuilder.request();
        for (int i = 1; i < args.length; i++) request.selectors(DiscoverySelectors.selectClass(args[i]));
        final int[] count = {0};
        final StringBuilder failed = new StringBuilder();
        LauncherFactory.create().execute(request.build(), new TestExecutionListener() {
          @Override public void executionFinished(TestIdentifier id, TestExecutionResult result) {
            if (id.isTest()) count[0]++;
            if (result.getStatus() != TestExecutionResult.Status.FAILED) return;
            Object s = id.getSource().orElse(null);
            String type = s instanceof MethodSource ? ((MethodSource)s).getClassName() : s instanceof ClassSource ? ((ClassSource)s).getClassName() : "";
            StringWriter why = new StringWriter();
            if (result.getThrowable().isPresent()) result.getThrowable().get().printStackTrace(new PrintWriter(why, true));
            failed.append('\\u0001').append(type).append('\\u0001').append(id.getDisplayName()).append('\\u0001').append(why);
          }
        });
        java.nio.file.Files.write(java.nio.file.Paths.get(args[0]), (count[0] + failed.toString()).getBytes("UTF-8"));
        System.exit(0);
      }
    }
    """;

  /** JUnit 4 만 있는 프로젝트에서 {@link #RUNNER} 대신 쓰는 글. */
  public static final String RUNNER4 = """
    import org.junit.runner.JUnitCore;
    import org.junit.runner.Result;
    import org.junit.runner.notification.Failure;

    public class MoaTests {
      public static void main(String[] args) throws Exception {
        Class<?>[] all = new Class<?>[args.length - 1];
        for (int i = 1; i < args.length; i++) all[i - 1] = Class.forName(args[i]);
        Result result = JUnitCore.runClasses(all);
        StringBuilder out = new StringBuilder().append(result.getRunCount());
        for (Failure f : result.getFailures()) out.append('\\u0001').append(f.getDescription().getClassName()).append('\\u0001').append(f.getDescription().getDisplayName()).append('\\u0001').append(f.getTrace());
        java.nio.file.Files.write(java.nio.file.Paths.get(args[0]), out.toString().getBytes("UTF-8"));
        System.exit(0);
      }
    }
    """;
}
