package local.bootservers;

import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 정규식 · JS 작업대의 「AI 로 만들기」 가 AI 에 보내는 글과 답 읽기. IntelliJ 클래스 없이 둔다. */
public final class MoaAiText {

    /** 시험 글 · 입력 데이터를 AI 에 보낼 때 앞에서부터 이만큼만. */
    static final int SAMPLE_LIMIT = 4_000;
    private static final Pattern FENCE = Pattern.compile("```[^\\n`]*\\n(.*?)```", Pattern.DOTALL);
    private static final Pattern THINK = Pattern.compile("<think>.*?</think>", Pattern.DOTALL);
    // /패턴/플래그 리터럴. 플래그가 붙었거나 안에 \/ 가 있을 때만 리터럴로 본다(/users/ 같은 경로 패턴은 그대로)
    private static final Pattern JS_LITERAL = Pattern.compile("^/(.+)/([dgimsuvy]*)$");

    public static final String REGEX_SYSTEM = """
            너는 정규식을 만드는 도우미다. 사용자가 말로 설명한 것을 맞추는 정규식 하나만 답한다.
            규칙:
            - 답은 정규식 한 줄만. 설명 · 따옴표 · 코드 블록 · /…/ 리터럴 표기 없이 패턴 문자열만 쓴다.
            - 문자열 리터럴용 이스케이프(\\\\d 처럼 두 번 쓰기)를 하지 않는다. 정규식 그대로(\\d) 쓴다.
            - 플래그는 사용자가 따로 고른다. 패턴 안에 (?i) 같은 플래그를 넣지 않는다.
            - 주어진 문법(JavaScript 또는 Java)에서 쓸 수 있는 문법만 쓴다.
            - 테스트 문자열이 있으면 그 문자열에서 사용자가 원하는 부분만 매치되도록 만든다.
            """;

    public static final String JS_SYSTEM = """
            너는 JavaScript 작업대의 코드를 쓰는 도우미다. 사용자가 말로 설명한 일을 하는 코드를 쓴다.
            작업대 규칙:
            - 입력 데이터는 전역 변수 data 에 이미 들어 있다(JSON 이면 객체 · 배열, 탭으로 나눈 테이블이면 줄마다 객체 배열, 아니면 문자열).
            - 결과는 console.table(배열) 또는 console.log(값) 로 보인다. 마지막 줄의 값도 보인다.
            - Node 에서 실행된다. 화면(DOM) · fetch · 파일 쓰기 · 외부 패키지를 쓰지 않는다. data 를 수정하지 말고 새 값을 만든다.
            - 칼럼 이름은 데이터에 있는 그대로 쓴다.
            답 모양: 코드 블록 하나만(```javascript 또는 ```typescript). 설명은 코드 안 한 줄 주석으로만.
            """;

    private MoaAiText() {
    }

    /** lastPattern · problem 이 있으면 지난 답이 시험에서 어땠는지 알려 다시 만들게 한다. */
    public static String regexQuestion(String want, String flavor, String sample, @Nullable String lastPattern, @Nullable String problem) {
        StringBuilder sb = new StringBuilder();
        sb.append("문법: ").append(flavor).append('\n');
        sb.append("만들 것: ").append(want.strip()).append('\n');
        if (!sample.isBlank()) {
            sb.append("\n테스트 문자열:\n```\n").append(cut(sample)).append("\n```\n");
        }
        if (lastPattern != null && problem != null) {
            sb.append("\n지난 답 ").append(lastPattern).append(" 은 테스트 결과가 이랬다: ").append(problem)
                    .append("\n수정한 정규식 한 줄만 다시 답해 줘.\n");
        }
        return sb.toString();
    }

    /** 시험 결과가 고칠 만하면 그 설명, 괜찮으면 null. error 는 돌리다 난 문제(문법 오류 · 시간 초과). 시험 글이 비었으면 0개는 문제로 보지 않는다. */
    public static @Nullable String regexProblem(@Nullable String error, int matches, boolean sampleBlank) {
        if (error != null) {
            return error.strip();
        }
        if (matches == 0 && !sampleBlank) {
            return "테스트 문자열에서 매치가 0개";
        }
        return null;
    }

    /** AI 답에서 정규식 한 줄. 코드 블록 · 따옴표 · /…/플래그 · 「정규식:」 머리를 벗긴다. 못 읽으면 null. */
    public static @Nullable String regex(@Nullable String answer) {
        String body = body(answer);
        if (body == null) {
            return null;
        }
        String line = null;
        for (String l : body.split("\\R")) {
            if (!l.isBlank()) {
                line = l.strip();
                break;
            }
        }
        if (line == null) {
            return null;
        }
        for (String head : new String[]{"정규식:", "패턴:", "Regex:", "regex:", "Pattern:"}) {
            if (line.startsWith(head)) {
                line = line.substring(head.length()).strip();
            }
        }
        if (line.length() >= 2 && line.startsWith("`") && line.endsWith("`")) {
            line = line.substring(1, line.length() - 1);
        }
        if (line.length() >= 2 && line.startsWith("\"") && line.endsWith("\"")) {
            line = unescapeJava(line.substring(1, line.length() - 1));
        }
        Matcher literal = JS_LITERAL.matcher(line);
        if (literal.matches() && (!literal.group(2).isEmpty() || literal.group(1).contains("\\/"))) {
            line = literal.group(1);
        }
        return line.isEmpty() ? null : line;
    }

    public static String jsQuestion(String want, boolean typescript, List<String> columns, String data) {
        StringBuilder sb = new StringBuilder();
        sb.append("언어: ").append(typescript ? "TypeScript" : "JavaScript").append('\n');
        sb.append("할 일: ").append(want.strip()).append('\n');
        if (!columns.isEmpty()) {
            sb.append("data 칼럼: ").append(String.join(", ", columns)).append('\n');
        }
        if (data.isBlank()) {
            sb.append("입력 데이터: 없음(data 는 null)\n");
        } else {
            sb.append("\n입력 데이터(앞부분):\n```\n").append(cut(data)).append("\n```\n");
        }
        return sb.toString();
    }

    /** AI 답에서 코드. 코드 블록이 있으면 첫 블록, 없으면 답 전체. 비었으면 null. */
    public static @Nullable String code(@Nullable String answer) {
        String body = body(answer);
        return body == null || body.isBlank() ? null : body.strip() + "\n";
    }

    /** 생각 글을 빼고, 코드 블록이 있으면 첫 블록 안, 없으면 전체. */
    private static @Nullable String body(@Nullable String answer) {
        if (answer == null) {
            return null;
        }
        String text = THINK.matcher(answer).replaceAll("");
        Matcher fence = FENCE.matcher(text);
        return fence.find() ? fence.group(1) : text;
    }

    private static String cut(String text) {
        return text.length() <= SAMPLE_LIMIT ? text : text.substring(0, SAMPLE_LIMIT) + "\n…(길어서 줄임)";
    }

    /** 자바 문자열 리터럴 안의 \\ · \" 만 푼다(정규식 이스케이프 \d 등은 그대로). */
    private static String unescapeJava(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length() && (s.charAt(i + 1) == '\\' || s.charAt(i + 1) == '"')) {
                sb.append(s.charAt(i + 1));
                i++;
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }
}
