package bench;

import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;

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
    private final MockMvc mvc;
    private final List<String> results;
    final Set<Integer> checked = new TreeSet<>();
    final List<String> failures;

    Ctx(ConfigurableApplicationContext context, MockMvc mvc, List<String> results, List<String> failures) {
        this.context = context;
        this.mvc = mvc;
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

    public MockMvc mvc() {
        return mvc;
    }

    /** body 를 돌려 던진 예외의 클래스 이름(원인까지 풀지 않음), 예외가 없으면 「정상」. */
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

    /** 동작 n 번째 줄의 결과가 actual 과 같거나 「actual 」 로 시작하는지 본다. */
    public void row(int n, Object actual) {
        String expected = expected(n);
        if (expected == null) {
            return;
        }
        String a = String.valueOf(actual);
        if (!expected.equals(a) && !expected.startsWith(a + " ")) {
            failures.add(n + "번째 줄: 결과 「" + expected + "」, 실제 「" + a + "」");
        }
    }

    /** 동작 n 번째 줄을 이 요청으로 확인한다(헤더 · 쿠키 · 파일처럼 줄에 다 못 적는 요청). */
    public void http(int n, RequestBuilder request) {
        String expected = expected(n);
        if (expected != null) {
            String failure = SpringBenchVerify.compare(mvc, request, expected);
            if (failure != null) {
                failures.add(n + "번째 줄: " + failure);
            }
        }
    }

    private String expected(int n) {
        if (n < 1 || n > results.size()) {
            failures.add(n + "번째 동작 줄이 없습니다.");
            return null;
        }
        if (!checked.add(n)) {
            failures.add(n + "번째 줄을 두 번 확인합니다.");
            return null;
        }
        return results.get(n - 1);
    }
}
