package local.bootservers.lambda;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 「예제 찾기」 람다의 AI(말로 만들기 · for 문 ↔ 람다 바꾸기)가 보내는 글과 답 읽기. IntelliJ 클래스 없이 둔다. */
public final class LambdaAiText {

    /** 준비 · 코드를 AI 에 보낼 때 앞에서부터 이만큼만. */
    static final int SAMPLE_LIMIT = 6_000;
    private static final Pattern FENCE = Pattern.compile("```[^\\n`]*\\n(.*?)```", Pattern.DOTALL);
    private static final Pattern THINK = Pattern.compile("<think>.*?</think>", Pattern.DOTALL);

    private static final String RULES = """
            작업대 규칙:
            - 코드는 main 메서드 안 문장들이다. class · 메서드 · import 를 쓰지 않는다. import 는 java.util.*, java.util.stream.*,
              java.util.function.*, java.time.*, java.time.format.*, java.time.temporal.*, java.math.* 가 이미 있다.
            - 준비 영역(record · 목록 변수)은 이미 있다. 그 이름을 다시 선언하지 않는다. 준비 영역의 목록은 바꾸지 않고 새 목록을 만든다.
            - 결과는 show(값) 또는 show("이름", 값) 로 보인다. 목록 · Map · record 는 테이블로 나온다.
            - Java 17 문법. Map 순서가 결과에 보이면 LinkedHashMap 이나 TreeMap 으로 순서를 고정한다.
            - for 문 코드는 향상된 for 문으로 쓰고 stream · forEach 를 쓰지 않는다(Comparator.comparing · Map.merge 처럼 함수를 받는 API 는 써도 된다).
            - 람다 코드와 for 문 코드는 show 순서 · 이름 · 값이 똑같아야 한다.
            """;

    public static final String MAKE_SYSTEM = """
            너는 자바 람다 작업대의 코드를 쓰는 도우미다. 사용자가 말로 설명한 일을 하는 코드를 두 벌 쓴다.
            """ + RULES + """
            답 모양: 코드 블록 두 개만. 첫째 ```java 블록은 Stream · 람다로 쓴 코드, 둘째 ```java 블록은 같은 일을 하는 for 문 코드. 설명은 코드 안 한 줄 주석으로만.
            """;

    public static final String CONVERT_SYSTEM = """
            너는 자바 코드를 같은 일을 하는 다른 모양으로 바꾸는 도우미다. 결과 값과 순서는 바꾸지 않는다.
            """ + RULES + """
            답 모양: 바꾼 코드 ```java 블록 하나만. 설명은 코드 안 한 줄 주석으로만.
            """;

    private LambdaAiText() {
    }

    public static String makeQuestion(String want, String prep) {
        StringBuilder sb = new StringBuilder();
        sb.append("할 일: ").append(want.strip()).append('\n');
        appendPrep(sb, prep);
        return sb.toString();
    }

    /** toLoop 가 true 면 람다 코드를 for 문으로, false 면 for 문 코드를 람다로 바꾸게 한다. */
    public static String convertQuestion(String code, boolean toLoop, String prep) {
        StringBuilder sb = new StringBuilder();
        sb.append(toLoop ? "아래 Stream · 람다 코드를 같은 일을 하는 향상된 for 문 코드로 바꿔 줘." : "아래 for 문 코드를 같은 일을 하는 Stream · 람다 코드로 바꿔 줘.")
                .append('\n');
        appendPrep(sb, prep);
        sb.append("\n바꿀 코드:\n```java\n").append(cut(code)).append("\n```\n");
        return sb.toString();
    }

    private static void appendPrep(StringBuilder sb, String prep) {
        if (prep.isBlank()) {
            sb.append("준비 영역: 없음\n");
        } else {
            sb.append("\n준비 영역(이미 있음):\n```java\n").append(cut(prep)).append("\n```\n");
        }
    }

    /** AI 답의 코드 블록들(생각 글은 뺌). 코드 블록이 없으면 답 전체를 한 블록으로. 비었으면 빈 목록. */
    public static List<String> blocks(String answer) {
        List<String> out = new ArrayList<>();
        if (answer == null) {
            return out;
        }
        String text = THINK.matcher(answer).replaceAll("");
        Matcher fence = FENCE.matcher(text);
        while (fence.find()) {
            if (!fence.group(1).isBlank()) {
                out.add(fence.group(1).strip() + "\n");
            }
        }
        if (out.isEmpty() && !text.isBlank()) {
            out.add(text.strip() + "\n");
        }
        return out;
    }

    private static String cut(String text) {
        return text.length() <= SAMPLE_LIMIT ? text : text.substring(0, SAMPLE_LIMIT) + "\n…(길어서 줄임)";
    }
}
