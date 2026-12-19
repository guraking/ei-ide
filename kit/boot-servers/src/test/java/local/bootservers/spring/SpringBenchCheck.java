package local.bootservers.spring;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Spring 어노테이션 작업대 점검: 예제 파일 모양 · 그룹 · 수, javax 바꾸기, 커서 아래 어노테이션 찾기.
 * 동작 줄이 실제 Spring 과 맞는지는 kit/boot-servers/springbench-verify/run.sh 가 본다.
 */
public final class SpringBenchCheck {

    private static final String[] GROUPS = {"기본 (어노테이션 하나씩)", "요청 받기", "매핑 · 응답", "@Transactional", "검증", "JSON", "빈 · 설정",
            "스케줄 · 비동기 · 캐시"};
    /** Boot 3 에서 jakarta 로 옮겨 간 패키지. 예제는 jakarta 로 쓰고, 작업대 체크박스가 Boot 2 용으로 바꾼다. */
    private static final String[] JAVAX_ONLY = {"javax.validation.", "javax.annotation.", "javax.servlet.", "javax.persistence."};
    private static final int MIN_EXAMPLES = 300;
    private static final int MIN_PER_GROUP = 25;

    public static void main(String[] args) throws Exception {
        List<SpringExamples.Example> examples = SpringExamples.load();
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (SpringExamples.Example e : examples) {
            counts.merge(e.group(), 1, Integer::sum);
            check(!e.description().isBlank(), "설명 없음: " + e.title());
            check(e.code().contains("import "), "import 없음: " + e.title());
            for (String old : JAVAX_ONLY) {
                check(!e.code().contains("import " + old), "Boot 2 import(jakarta 로 써야 함): " + e.title());
            }
            for (SpringExamples.Row r : e.rows()) {
                check(!r.note().isBlank(), "설명 칸 없음: " + e.title() + " / " + r.when());
            }
        }
        check(List.of(GROUPS).equals(List.copyOf(counts.keySet())), "그룹 순서: " + counts.keySet());
        for (Map.Entry<String, Integer> c : counts.entrySet()) {
            check(c.getValue() >= MIN_PER_GROUP, "예제가 적은 그룹: " + c);
        }
        check(examples.size() >= MIN_EXAMPLES, "예제 수: " + examples.size());

        check(SpringExamples.javax("import jakarta.validation.Valid;\nimport java.util.List;\n// import jakarta.x;")
                .equals("import javax.validation.Valid;\nimport java.util.List;\n// import jakarta.x;"), "javax 바꾸기");

        String src = "    @Transactional(readOnly = true)\n    public void a() {}";
        check("@Transactional".equals(SpringBenchAction.annotationAt(src, src.indexOf('@'))), "@ 위");
        check("@Transactional".equals(SpringBenchAction.annotationAt(src, src.indexOf("Trans") + 3)), "이름 가운데");
        check("@Transactional".equals(SpringBenchAction.annotationAt(src, src.indexOf("("))), "이름 끝");
        check(SpringBenchAction.annotationAt(src, src.indexOf("readOnly") + 2) == null, "어노테이션 밖");
        check(SpringBenchAction.annotationAt(src, src.length()) == null, "글 끝");
        check(SpringBenchAction.annotationAt("", 0) == null, "빈 글");

        expectFail("## 그룹\n### 제목\n> 설명\n--- 코드\nimport a.B;\nclass A {}\n", "동작 없음");
        expectFail("## 그룹\n### 제목\n> 설명\n--- 동작\na | b | c\n", "코드 없음");
        expectFail("## 그룹\n### 제목\n> 설명\n--- 코드\nclass A {}\n--- 동작\na | b\n", "두 칸");
        expectFail("## 그룹\n### 제목\n--- 코드\nclass A {}\n--- 동작\na | b | c\n### 제목\n--- 코드\nclass A {}\n--- 동작\na | b | c\n", "제목 겹침");
        expectFail("## 그룹\n### 제목\n--- 코드\nclass A {}\n--- 모름\n", "모르는 영역");
        System.out.println("SpringBenchCheck OK: " + examples.size() + "개 " + counts);
    }

    private static void expectFail(String text, String what) {
        try {
            SpringExamples.parse(text);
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
