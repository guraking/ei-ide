package bench;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.platform.engine.discovery.DiscoverySelectors;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;
import org.junit.platform.launcher.listeners.SummaryGeneratingListener;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 「--- 확인」 코드가 받는 도구. 줄 번호 n 은 동작 줄 순서(1 부터). */
public final class Ctx {

    public static final String OK = "정상";
    static final String BEFORE = "고치기 전 · ";
    private static final Pattern STATUS = Pattern.compile("^(\\d{3})(?: → (\\S+))?(?: (.+))?$");
    private static final Pattern HEADER = Pattern.compile("^(.*?)(?:^| )· ([A-Za-z][A-Za-z-]+): (.*)$");
    private static final ObjectMapper JSON = new ObjectMapper();

    public interface Body {
        void run() throws Throwable;
    }

    private final ConfigurableApplicationContext context;
    private final int port;
    private final boolean before;
    private final List<local.bootservers.spring.SpringExamples.Row> rows;
    final Set<Integer> checked = new TreeSet<>();
    final List<String> failures;
    Function<String, String> tokens = id -> {
        throw new IllegalStateException("「토큰」 줄이 있으면 확인 코드에서 c.tokens(id -> 토큰) 을 부르세요.");
    };

    Ctx(ConfigurableApplicationContext context, int port, boolean before, List<local.bootservers.spring.SpringExamples.Row> rows, List<String> failures) {
        this.context = context;
        this.port = port;
        this.before = before;
        this.rows = rows;
        this.failures = failures;
    }

    public <T> T bean(Class<T> type) {
        return context.getBean(type);
    }

    org.springframework.beans.factory.ObjectProvider<org.springframework.security.core.userdetails.UserDetailsService> services() {
        return context.getBeanProvider(org.springframework.security.core.userdetails.UserDetailsService.class);
    }

    public JdbcTemplate jdbc() {
        return context.getBean(JdbcTemplate.class);
    }

    /** SELECT 한 값. */
    public String sql(String select) {
        return jdbc().queryForObject(select, String.class);
    }

    /** 새 브라우저. */
    public Client client() {
        return new Client(port);
    }

    public int port() {
        return port;
    }

    public boolean boot3() {
        return org.springframework.boot.SpringBootVersion.getVersion().startsWith("3");
    }

    /** 고치기 전 코드로 띄운 앱인가. */
    public boolean before() {
        return before;
    }

    /** 「(kim 토큰)」 줄이 쓸 토큰을 만드는 법. */
    public void tokens(Function<String, String> make) {
        tokens = make;
    }

    public String error(Body body) {
        try {
            body.run();
            return OK;
        } catch (Throwable t) {
            return t.getClass().getSimpleName();
        }
    }

    public void sleep(long ms) throws InterruptedException {
        Thread.sleep(ms);
    }

    /** JUnit 테스트 클래스를 돌린 결과: 「통과 3개」 또는 실패 내용. */
    public String junit(Class<?> test) {
        SummaryGeneratingListener l = new SummaryGeneratingListener();
        LauncherFactory.create().execute(LauncherDiscoveryRequestBuilder.request().selectors(DiscoverySelectors.selectClass(test)).build(), l);
        if (l.getSummary().getTotalFailureCount() > 0) {
            return "실패 " + l.getSummary().getFailures().get(0).getTestIdentifier().getDisplayName() + ": " + l.getSummary().getFailures().get(0).getException();
        }
        return "통과 " + l.getSummary().getTestsSucceededCount() + "개";
    }

    /** 동작 n 번째 줄의 결과가 actual 과 같은지 본다. */
    public void row(int n, Object actual) {
        String expected = expected(n);
        if (expected != null && !expected.equals(String.valueOf(actual))) {
            failures.add(n + "번째 줄: 결과 「" + expected + "」, 실제 「" + actual + "」");
        }
    }

    /** 동작 n 번째 줄의 결과를 이 응답과 견준다. 줄의 요청 글에 메서드와 주소가 들어 있어야 한다. */
    public void http(int n, Res r) {
        String expected = expected(n);
        if (expected == null) {
            return;
        }
        if (!rows.get(n - 1).when().contains(r.request)) {
            failures.add(n + "번째 줄: 글 「" + rows.get(n - 1).when() + "」 에 보낸 요청 「" + r.request + "」 이 없습니다.");
        }
        String f = compare(expected, r);
        if (f != null) {
            failures.add(n + "번째 줄: " + f);
        }
    }

    static String compare(String expected, Res r) {
        String left = expected;
        String wrong = "결과 「" + expected + "」, 실제 「" + r + "」";
        for (Matcher h = HEADER.matcher(left); h.matches(); h = HEADER.matcher(left)) {
            // 뒤쪽 헤더부터 하나씩 뗀다
            int last = left.lastIndexOf("· " + lastHeader(left));
            String[] pair = left.substring(last + 2).split(": ", 2);
            left = left.substring(0, last).stripTrailing();
            String got = r.header(pair[0]);
            if (pair[1].equals("없음") ? got != null : !pair[1].equals(got)) {
                return "헤더 「" + pair[0] + ": " + pair[1] + "」, 실제 「" + got + "」 (" + r.status + ")";
            }
        }
        Matcher s = STATUS.matcher(left);
        if (!s.matches()) {
            return "결과는 상태 코드로 시작해야 합니다: " + expected;
        }
        if (r.status != Integer.parseInt(s.group(1)) || (s.group(2) != null && !s.group(2).equals(r.location()))) {
            return wrong;
        }
        String body = s.group(3);
        if (body == null) {
            return null;
        }
        if (body.startsWith("{") || body.startsWith("[")) {
            try {
                return JSON.readTree(body).equals(JSON.readTree(r.body)) ? null : wrong;
            } catch (IOException e) {
                return wrong;
            }
        }
        return body.equals(r.body) ? null : wrong;
    }

    private static String lastHeader(String text) {
        Matcher m = Pattern.compile("· ([A-Za-z][A-Za-z-]+: )").matcher(text);
        String last = null;
        while (m.find()) {
            last = m.group(1);
        }
        return last;
    }

    /** 이 앱(고치기 전 · 고친 뒤)이 맡은 줄이면 결과 글, 아니면 null. */
    private String expected(int n) {
        if (n < 1 || n > rows.size()) {
            failures.add(n + "번째 동작 줄이 없습니다.");
            return null;
        }
        if (rows.get(n - 1).when().startsWith(BEFORE) != before) {
            return null;
        }
        if (!checked.add(n)) {
            failures.add(n + "번째 줄을 두 번 확인합니다.");
            return null;
        }
        return rows.get(n - 1).result();
    }
}
