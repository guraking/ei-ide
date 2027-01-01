package local.bootservers.spring;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 「예제 찾기」 로그인 · 권한 점검: 예제 파일 모양 · 그룹 · 수, Spring Boot 2.7 코드로 바꾸기, 새 영역(코드 2.7 · 동작 2.7 · 고치기 전) 읽기.
 * 동작 줄이 실제 Spring Boot 3 · 2.7 과 맞는지는 kit/boot-servers/securitybench-verify/run.sh 가 본다.
 */
public final class SecurityBenchCheck {

    private static final String[] GROUPS = {"기본 설정", "로그인 · 로그아웃", "비밀번호 · 계정 상태", "세션", "JWT", "URL별 권한", "메뉴별 권한",
            "메서드 · 데이터 권한", "로그인 사용자 꺼내기", "CORS · CSRF", "SSO · 외부 로그인", "401 · 403 원인"};
    /** 「고치기 전」 코드로 돌린 동작 줄의 앞 글. */
    private static final String BEFORE_ROW = "고치기 전 · ";
    private static final int MIN_EXAMPLES = 180;
    private static final int MIN_PER_GROUP = 8;

    public static void main(String[] args) throws Exception {
        List<SpringExamples.Example> examples = SpringExamples.load(SpringExamples.SECURITY);
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (SpringExamples.Example e : examples) {
            counts.merge(e.group(), 1, Integer::sum);
            String at = e.group() + " / " + e.title();
            check(!e.description().isBlank(), "설명 없음: " + at);
            check(!e.code().contains("import javax.servlet"), "Spring Boot 3 코드에 javax: " + at);
            check(!e.code27().contains("import jakarta."), "2.7 코드에 jakarta: " + at);
            check(!e.code27().contains(".requestMatchers(\"") && !e.code27().contains(".securityMatcher(\""), "2.7 에 없는 메서드: " + at);
            checkRows(at, e.rows(), !e.before().isEmpty());
            checkRows(at + " (2.7)", e.rows27(), !e.before().isEmpty());
        }
        check(List.of(GROUPS).equals(List.copyOf(counts.keySet())), "그룹 순서: " + counts.keySet());
        for (Map.Entry<String, Integer> c : counts.entrySet()) {
            check(c.getValue() >= MIN_PER_GROUP, "예제가 적은 그룹: " + c);
        }
        check(examples.size() >= MIN_EXAMPLES, "예제 수: " + examples.size());

        same("import javax.servlet.Filter;\na.antMatchers(\"/a\")", "import jakarta.servlet.Filter;\na.requestMatchers(\"/a\")");
        same("a.antMatchers(HttpMethod.GET, \"/a\")", "a.requestMatchers(HttpMethod.GET, \"/a\")");
        same("a.antMatchers(\n        \"/a\")", "a.requestMatchers(\n        \"/a\")");
        same("a.antMatchers(PUBLIC_URLS)", "a.requestMatchers(PUBLIC_URLS)");
        same("a.requestMatchers(matcher)", "a.requestMatchers(matcher)");
        same("a.requestMatchers(PathRequest.toStaticResources())", "a.requestMatchers(PathRequest.toStaticResources())");
        same("http.antMatcher(\"/api/**\")", "http.securityMatcher(\"/api/**\")");

        SpringExamples.Example e = SpringExamples.parse("## 그룹\n### 제목\n> 설명\n--- 코드\nclass A {}\n--- 코드 2.7\nclass B {}\n--- 고치기 전\nclass C {}\n"
                + "--- 동작\na | b | c\n--- 동작 2.7\nd | e | f\n").get(0);
        check(e.code27().equals("class B {}") && e.before().equals("class C {}"), "코드 2.7 · 고치기 전");
        check(e.rows().get(0).when().equals("a") && e.rows27().get(0).when().equals("d"), "동작 2.7");
        System.out.println("SecurityBenchCheck OK: " + examples.size() + "개 " + counts);
    }

    private static void checkRows(String at, List<SpringExamples.Row> rows, boolean hasBefore) {
        boolean before = false;
        for (SpringExamples.Row r : rows) {
            check(!r.note().isBlank(), "설명 칸 없음: " + at + " / " + r.when());
            before |= r.when().startsWith(BEFORE_ROW);
        }
        check(before == hasBefore, "「고치기 전」 코드와 동작 줄이 안 맞음: " + at);
    }

    private static void same(String want, String code) {
        check(want.equals(SpringExamples.boot27(code)), "2.7 로 바꾸기: " + SpringExamples.boot27(code));
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError(what);
        }
    }
}
