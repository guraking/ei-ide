package local.bootservers.apicall;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 「예제 찾기」 외부 API 호출 점검: 예제 파일 모양 · 그룹 · 수, import 합치기.
 * 동작 줄이 실제 호출과 맞는지는 kit/boot-servers/apicall-verify/run.sh 가 본다.
 */
public final class ApiCallBenchCheck {

    private static final String[] GROUPS = {"기본 호출", "클라이언트 설정", "응답 받기", "실패 응답 처리", "재시도", "인증 · 토큰 갱신", "파일 전송",
            "여러 건 호출", "로그", "DB 저장과 함께", "테스트", "자주 나는 에러"};
    private static final int MIN_EXAMPLES = 140;
    private static final int MIN_PER_CLIENT = 110;
    private static final int MIN_PER_GROUP = 8;
    /** Java 8 · Spring Boot 2.7 에서도 되는 코드여야 한다(RestClient 제외). */
    private static final Pattern NEW_JAVA = Pattern.compile("(?m)\\bvar \\w+ =|^(?:public )?record |List\\.of\\(|Map\\.of\\(|\"\"\"");
    private static final Pattern REAL_HOST = Pattern.compile("https?://(?!(?:[a-z0-9-]+\\.)*example\\.com|localhost)[a-z]");

    public static void main(String[] args) throws Exception {
        List<ApiCallExamples.Example> examples = ApiCallExamples.load();
        Map<String, Integer> groups = new LinkedHashMap<>();
        Map<ApiCallExamples.Client, Integer> clients = new EnumMap<>(ApiCallExamples.Client.class);
        for (ApiCallExamples.Example e : examples) {
            groups.merge(e.group(), 1, Integer::sum);
            check(!e.description().isBlank(), "설명 없음: " + e.title());
            for (Map.Entry<ApiCallExamples.Client, String> c : e.codes().entrySet()) {
                String name = e.title() + " / " + c.getKey().label();
                clients.merge(c.getKey(), 1, Integer::sum);
                check(c.getValue().startsWith("import "), "import 없음: " + name);
                check(!REAL_HOST.matcher(c.getValue()).find(), "example.com 이 아닌 주소: " + name);
                check(c.getKey() == ApiCallExamples.Client.REST_CLIENT || e.title().endsWith(ApiCallExamples.BOOT3_ONLY)
                        || !NEW_JAVA.matcher(c.getValue()).find(), "Java 8 에서 안 되는 문법: " + name);
                check(!e.rows().get(c.getKey()).isEmpty(), "동작 없음: " + name);
                check(!e.checks().get(c.getKey()).isEmpty(), "확인 없음: " + name);
                for (ApiCallExamples.Row r : e.rows().get(c.getKey())) {
                    // Swing 테이블 셀은 <html> 로 시작하는 글을 태그로 그린다
                    check(!(r.when() + "\n" + r.result() + "\n" + r.note()).matches("(?is)(.*\\n)?<html.*"), "<html 로 시작하는 셀: " + name);
                }
            }
        }
        check(List.of(GROUPS).equals(List.copyOf(groups.keySet())), "그룹 순서: " + groups.keySet());
        for (Map.Entry<String, Integer> g : groups.entrySet()) {
            check(g.getValue() >= MIN_PER_GROUP, "예제가 적은 그룹: " + g);
        }
        check(examples.size() >= MIN_EXAMPLES, "예제 수: " + examples.size());
        for (ApiCallExamples.Client c : ApiCallExamples.Client.values()) {
            check(clients.getOrDefault(c, 0) >= MIN_PER_CLIENT, "예제가 적은 클라이언트: " + clients);
        }

        check(ApiCallExamples.join("import java.util.List;\nimport org.b.B;\n\nclass A {}\n", "import java.util.List;\nimport lombok.Getter;\n\nclass D {}")
                .equals("import lombok.Getter;\nimport org.b.B;\n\nimport java.util.List;\n\nclass A {}\n\nclass D {}"), "import 합치기");
        check(ApiCallExamples.join("import static a.B.c;\nclass A {}", "").equals("import static a.B.c;\n\nclass A {}"), "공통 없는 예제");

        String head = "## 그룹\n### 제목\n> 설명\n";
        ApiCallExamples.Example only = ApiCallExamples.parse(head + "--- WebClient\nimport a.B;\nclass A {}\n--- 동작\na | b | c\n--- 동작 WebClient\nx | y | z\n").get(0);
        check(only.codes().size() == 1 && only.rows().get(ApiCallExamples.Client.WEB_CLIENT).get(0).when().equals("x"), "클라이언트별 동작");
        expectFail(head + "--- WebClient\nclass A {}\n", "동작 없음");
        expectFail(head + "--- 동작\na | b | c\n", "코드 없음");
        expectFail(head + "--- WebClient\nclass A {}\n--- 동작\na | b\n", "두 칸");
        expectFail(head + "--- 모름\n", "모르는 영역");
        expectFail(head + "--- 동작\na | b | c\n--- 동작\na | b | c\n", "영역 두 번");
        expectFail("### 제목\n", "그룹 없음");
        System.out.println("ApiCallBenchCheck OK: " + examples.size() + "개 " + groups + " " + clients);
    }

    private static void expectFail(String text, String what) {
        try {
            ApiCallExamples.parse(text);
        } catch (IllegalArgumentException e) {
            return;
        }
        throw new AssertionError("틀린 모양을 받아들임: " + what);
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError(what);
        }
    }
}
