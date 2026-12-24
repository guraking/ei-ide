package bench;

import org.junit.platform.engine.discovery.DiscoverySelectors;
import org.junit.platform.launcher.Launcher;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;
import org.junit.platform.launcher.listeners.SummaryGeneratingListener;
import org.junit.platform.launcher.listeners.TestExecutionSummary;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** 「--- 확인」 코드가 받는 도구. 줄 번호 n 은 동작 줄 순서(1 부터). */
public final class Ctx {

    /** 예외 없이 끝났을 때 error() 가 돌려주는 말. */
    public static final String OK = "정상";

    public interface Body {
        void run() throws Throwable;
    }

    private final ConfigurableApplicationContext context;
    private final FakeServer server;
    private final ByteArrayOutputStream out;
    private final List<String> results;
    final Set<Integer> checked = new TreeSet<>();
    final List<String> failures;

    Ctx(ConfigurableApplicationContext context, FakeServer server, ByteArrayOutputStream out, List<String> results, List<String> failures) {
        this.context = context;
        this.server = server;
        this.out = out;
        this.results = results;
        this.failures = failures;
    }

    public <T> T bean(Class<T> type) {
        return context.getBean(type);
    }

    public JdbcTemplate jdbc() {
        return context.getBean(JdbcTemplate.class);
    }

    public int count(String table) {
        Integer n = jdbc().queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
        return n == null ? 0 : n;
    }

    /** 가짜 상대 서버. */
    public FakeServer server() {
        return server;
    }

    /** 이 예제를 띄운 뒤 콘솔에 찍힌 글 전부(로그는 메시지만). */
    public String log() {
        return out.toString(StandardCharsets.UTF_8);
    }

    /** body 를 돌려 던진 예외의 「클래스 이름」, 예외가 없으면 「정상」. */
    public String error(Body body) {
        Throwable t = thrown(body);
        return t == null ? OK : t.getClass().getSimpleName();
    }

    /** body 를 돌려 던진 예외의 「클래스 이름: 메시지」, 예외가 없으면 「정상」. */
    public String errorMessage(Body body) {
        Throwable t = thrown(body);
        return t == null ? OK : t.getClass().getSimpleName() + ": " + t.getMessage();
    }

    /** body 가 던진 예외, 없으면 null. */
    public Throwable thrown(Body body) {
        try {
            body.run();
            return null;
        } catch (Throwable t) {
            return t;
        }
    }

    /** JUnit 테스트 클래스를 돌려 「N개 통과」 또는 「N개 통과, M개 실패」. */
    public String junit(Class<?> test) {
        SummaryGeneratingListener listener = new SummaryGeneratingListener();
        Launcher launcher = LauncherFactory.create();
        launcher.execute(LauncherDiscoveryRequestBuilder.request().selectors(DiscoverySelectors.selectClass(test)).build(), listener);
        TestExecutionSummary s = listener.getSummary();
        for (TestExecutionSummary.Failure f : s.getFailures()) {
            failures.add("테스트 " + f.getTestIdentifier().getDisplayName() + ": " + f.getException());
        }
        return s.getTestsSucceededCount() + "개 통과" + (s.getTestsFailedCount() > 0 ? ", " + s.getTestsFailedCount() + "개 실패" : "");
    }

    /** 동작 n 번째 줄의 결과가 actual 과 같거나 「actual 」 로 시작하는지 본다. */
    public void row(int n, Object actual) {
        if (n < 1 || n > results.size()) {
            failures.add(n + "번째 동작 줄이 없습니다.");
            return;
        }
        if (!checked.add(n)) {
            failures.add(n + "번째 줄을 두 번 확인합니다.");
            return;
        }
        String expected = results.get(n - 1);
        String a = String.valueOf(actual);
        if (a.isEmpty() || !expected.equals(a) && !expected.startsWith(a + " ")) {
            failures.add(n + "번째 줄: 결과 「" + expected + "」, 실제 「" + a + "」");
        }
    }

    /** 동작 줄로 적지 않은 것을 더 본다. */
    public void check(boolean ok, String what) {
        if (!ok) {
            failures.add(what);
        }
    }

    /** 가짜 서버에 없는 요청이 나가는 것이 정상인 예제에서 부른다. */
    boolean allowUnknown;

    public void allowUnknown() {
        allowUnknown = true;
    }
}
