package local.bootservers.textnum;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Java 문자열 · 숫자 작업대의 AI(말로 코드 만들기 · 테스트 값 추가)가 보내는 글과 답 읽기. IntelliJ 클래스 없이 둔다. */
public final class TextNumAiText {

    /** 코드 · 값을 AI 에 보낼 때 앞에서부터 이만큼만. */
    static final int SAMPLE_LIMIT = 6_000;
    private static final Pattern FENCE = Pattern.compile("```([^\\n`]*)\\n(.*?)```", Pattern.DOTALL);
    private static final Pattern THINK = Pattern.compile("<think>.*?</think>", Pattern.DOTALL);
    private static final Pattern PARAMS_LINE = Pattern.compile("(?m)^\\s*입력\\s*:\\s*(.*)$");
    private static final Pattern RESULTS_LINE = Pattern.compile("(?m)^\\s*결과\\s*:\\s*(.*)$");
    private static final String JAVA = "java";

    private static final String RULES = """
            작업대 규칙:
            - 코드는 main 메서드 안 문장들이다. class · 메서드 · import 를 쓰지 않는다. java.util.*, java.util.stream.*, java.util.function.*,
              java.time.*, java.time.format.*, java.math.*, java.text.*, java.nio.charset.*, java.net.URLEncoder · URLDecoder,
              java.nio.ByteBuffer · ByteOrder, java.io.ByteArrayInputStream · ByteArrayOutputStream · InputStream, java.security.MessageDigest, java.util.zip.CRC32 가 이미 있다.
            - 입력 파라미터는 이미 선언되어 있다(다시 선언하지 않는다). 입력 값 한 줄마다 코드가 한 번 돈다.
            - 결과 변수는 코드 안에서 선언한다. 작업대가 그 값과 타입을 결과 테이블에 보인다.
            - 입력 파라미터 타입은 String, int, Integer, long, Long, double, Double, BigDecimal, BigInteger, boolean, Boolean, char,
              LocalDate, LocalDateTime, LocalTime 중에서 고른다.
            - 입력 값은 한 줄에 하나. 파라미터가 둘 이상이면 「 | 」 로 나눈다. null 은 null, 빈 문자열 · 앞뒤 공백은 "" · "  12 " 처럼 따옴표로 쓴다.
            - Java 17 문법. 실무에서 그대로 붙여 쓸 수 있는 짧은 코드.
            """;

    public static final String MAKE_SYSTEM = """
            너는 Java 문자열 · 숫자 작업대의 코드를 쓰는 도우미다. 사용자가 말로 설명한 변환 · 포맷 코드를 쓴다.
            """ + RULES + """
            답 모양(이 순서, 다른 설명 없이):
            입력: 타입 이름[, 타입 이름]
            결과: 변수 이름[, 변수 이름]
            ```java
            코드
            ```
            ```text
            입력 값(보통 값 · 빈 값 · null · 음수 · 아주 큰 값 · 틀린 값 같은 실무 케이스를 고루 8줄 안팎)
            ```
            """;

    public static final String VALUES_SYSTEM = """
            너는 Java 코드를 테스트할 입력 값을 더 만드는 도우미다. 이미 있는 값과 겹치지 않는 실무 케이스를 고른다
            (빈 값 · null · 공백 · 음수 · 0 · 소수 · 아주 큰 값 · 자릿수 경계 · 틀린 형식 · 한글 · 특수문자).
            """ + RULES + """
            답 모양: ```text 블록 하나에 새 입력 값만 한 줄에 하나(10줄 안팎). 설명은 쓰지 않는다.
            """;

    /** AI 가 만든 코드 한 벌. params · results 를 읽지 못했으면 null(화면의 값을 그대로 둔다). */
    public record Made(String params, String results, String code, String values) {
    }

    private TextNumAiText() {
    }

    public static String makeQuestion(String want) {
        return "할 일: " + want.strip() + "\n";
    }

    public static String valuesQuestion(String params, String results, String code, String values) {
        return "입력 파라미터: " + (params.isBlank() ? "없음" : params.strip()) + "\n결과 변수: " + results.strip()
                + "\n\n코드:\n```java\n" + cut(code) + "\n```\n\n이미 있는 입력 값:\n```text\n" + cut(values) + "\n```\n";
    }

    /** 코드 만들기 답. java 블록이 없으면(언어 표시 없는 첫 블록도 없으면) null. */
    public static Made made(String answer) {
        if (answer == null) {
            return null;
        }
        String text = THINK.matcher(answer).replaceAll("");
        String code = null;
        String values = "";
        Matcher fence = FENCE.matcher(text);
        while (fence.find()) {
            String lang = fence.group(1).strip();
            String body = fence.group(2).strip();
            if (code == null && (lang.equalsIgnoreCase(JAVA) || lang.isEmpty()) && !body.isEmpty()) {
                code = body;
            } else if (values.isEmpty()) {
                values = body;
            }
        }
        if (code == null) {
            return null;
        }
        return new Made(line(PARAMS_LINE, text), line(RESULTS_LINE, text), code, values);
    }

    /** 테스트 값 추가 답의 코드 블록에서 이미 있는 값과 겹치지 않고 값 개수가 파라미터 수와 맞는 줄만. 블록이 없으면 빈 목록. */
    public static List<String> moreValues(String answer, String existing, int paramCount) {
        List<String> out = new ArrayList<>();
        if (answer == null) {
            return out;
        }
        String text = THINK.matcher(answer).replaceAll("");
        Matcher fence = FENCE.matcher(text);
        if (!fence.find()) {
            return out;
        }
        String body = fence.group(2);
        List<String> have = List.of(existing.replace("\r\n", "\n").split("\n"));
        for (String line : body.replace("\r\n", "\n").split("\n")) {
            int count = paramCount <= 1 ? 1 : line.split(Pattern.quote(TextNumBench.VALUE_SEPARATOR), -1).length;
            if (!line.isBlank() && count == Math.max(paramCount, 1) && !have.contains(line) && !out.contains(line)) {
                out.add(line);
            }
        }
        return out;
    }

    private static String line(Pattern p, String text) {
        Matcher m = p.matcher(text);
        return m.find() ? m.group(1).strip() : null;
    }

    private static String cut(String text) {
        return text.length() <= SAMPLE_LIMIT ? text : text.substring(0, SAMPLE_LIMIT) + "\n…(길어서 줄임)";
    }
}
