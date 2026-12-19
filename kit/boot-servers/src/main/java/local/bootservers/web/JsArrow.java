package local.bootservers.web;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * JavaScript · TypeScript 코드의 function 선언을 arrow 펑션(const 이름 = (…) => { … };)으로 바꾼다. IntelliJ 클래스 없이 돈다.
 * 바꾸면 동작이 달라지는 선언은 그대로 둔다:
 * <ul>
 *   <li>몸에서 this · arguments · super · new.target 을 쓰는 선언, new 로 부르거나 prototype 을 쓰는 선언, 이름에 다시 값을 넣는 선언</li>
 *   <li>generator, export default function, 제네릭 · 객체 타입 반환처럼 선언 줄을 그대로 옮길 수 없는 것</li>
 * </ul>
 * 문자열 · 주석 · 괄호가 닫히지 않아 코드를 읽지 못해도 그대로 둔다.
 * 선언보다 앞에서 이름이 쓰이는 function 이 하나라도 있거나(호이스팅에 기대는 코드) 같은 이름 선언이 둘이면 아무것도 바꾸지 않는다.
 */
public final class JsArrow {

    /** code 는 바꾼 코드(바꾼 것이 없으면 받은 그대로), converted 는 바꾼 선언 수, kept 는 그대로 둔 function 선언 수. */
    public record Result(String code, int converted, int kept) {
    }

    private static final String NAME = "[A-Za-z_$][\\w$]*";
    /** 줄 머리의 function 선언: 들여쓰기, export, async, 이름, 여는 괄호. */
    private static final Pattern DECLARATION = Pattern.compile(
            "(?m)^([ \\t]*)(export[ \\t]+)?(async[ \\t]+)?function[ \\t]+(" + NAME + ")[ \\t]*\\(");
    /** 이름 있는 function 모두(generator · export default · 표현식 포함). 호이스팅 · 겹침을 볼 때 쓴다. */
    private static final Pattern ANY_FUNCTION = Pattern.compile("\\bfunction\\b\\s*\\*?\\s*(" + NAME + ")");
    /** 닫는 괄호 뒤: 타입스크립트 반환 타입(객체 타입은 못 옮기므로 중괄호가 없어야 한다)과 여는 중괄호. */
    private static final Pattern BODY_OPEN = Pattern.compile("\\G([ \\t]*:[ \\t]*[^\\s{};=][^{};=]*?)?[ \\t]*\\{");
    private static final Pattern OWN_THIS = Pattern.compile("\\b(?:this|arguments|super)\\b|\\bnew\\s*\\.\\s*target\\b");
    /** / 가 정규식 리터럴을 여는 자리인지 가르는 앞 글자 · 앞 단어. */
    private static final String BEFORE_REGEX = "(,=:[!&|?{;+-*%~^";
    private static final Pattern SCRIPT_BLOCK = Pattern.compile("(<script\\b[^>]*>)(.*?)(</script>)", Pattern.DOTALL);
    private static final Set<String> KEYWORDS_BEFORE_REGEX = Set.of("return", "typeof", "case", "in", "of", "void", "delete", "throw", "do", "else", "await", "yield");

    private JsArrow() {
    }

    /** .vue 처럼 script 블록이 있는 코드는 블록 안만, 아니면 코드 전체를 바꾼다. */
    public static Result convert(String code) {
        Matcher block = SCRIPT_BLOCK.matcher(code);
        if (!block.find()) {
            return convertScript(code);
        }
        StringBuilder out = new StringBuilder();
        int converted = 0;
        int kept = 0;
        int last = 0;
        do {
            Result r = convertScript(block.group(2));
            out.append(code, last, block.start(2)).append(r.code());
            converted += r.converted();
            kept += r.kept();
            last = block.end(2);
        } while (block.find());
        return new Result(out.append(code, last, code.length()).toString(), converted, kept);
    }

    private static Result convertScript(String code) {
        boolean[] plain = plainCode(code);
        if (plain == null || !balanced(code, plain)) {
            return new Result(code, 0, countFunctions(code));
        }
        List<int[]> names = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        Matcher any = ANY_FUNCTION.matcher(code);
        while (any.find()) {
            if (!plain[any.start()]) {
                continue;
            }
            if (!seen.add(any.group(1))) {
                return new Result(code, 0, names.size() + 1);
            }
            names.add(new int[]{any.start(), any.start(1), any.end(1)});
        }
        for (int[] n : names) {
            if (usedIn(code, plain, code.substring(n[1], n[2]), 0, n[0])) {
                return new Result(code, 0, names.size());
            }
        }
        List<int[]> edits = new ArrayList<>();
        List<String> heads = new ArrayList<>();
        Matcher m = DECLARATION.matcher(code);
        while (m.find()) {
            if (!plain[m.start(4)]) {
                continue;
            }
            int open = m.end() - 1;
            int close = match(code, plain, open, '(', ')');
            if (close < 0) {
                continue;
            }
            Matcher body = BODY_OPEN.matcher(code);
            if (!body.find(close + 1)) {
                continue;
            }
            int bodyOpen = body.end() - 1;
            int bodyClose = match(code, plain, bodyOpen, '{', '}');
            if (bodyClose < 0) {
                continue;
            }
            String name = m.group(4);
            if (ownThis(code, plain, bodyOpen, bodyClose) || notPlainFunction(code, plain, name)) {
                continue;
            }
            String returns = body.group(1) == null ? "" : body.group(1).stripTrailing();
            heads.add(m.group(1) + (m.group(2) == null ? "" : "export ") + "const " + name + " = " + (m.group(3) == null ? "" : "async ")
                    + code.substring(open, close + 1) + returns + " => {");
            edits.add(new int[]{m.start(), bodyOpen + 1, bodyClose});
        }
        // 안쪽 선언이 바깥 선언의 자리를 밀지 않게 뒤에서부터 바꾼다(닫는 중괄호 뒤 ; → 선언 머리 순서).
        StringBuilder out = new StringBuilder(code);
        List<int[]> order = new ArrayList<>();
        for (int i = 0; i < edits.size(); i++) {
            order.add(new int[]{edits.get(i)[2] + 1, edits.get(i)[2] + 1, -1});
            order.add(new int[]{edits.get(i)[0], edits.get(i)[1], i});
        }
        order.sort((a, b) -> Integer.compare(b[0], a[0]));
        for (int[] e : order) {
            out.replace(e[0], e[1], e[2] < 0 ? ";" : heads.get(e[2]));
        }
        return new Result(out.toString(), edits.size(), names.size() - edits.size());
    }

    /** 코드 자리의 괄호 세 가지가 모두 짝이 맞는지. 안 맞으면 코드를 잘못 읽은 것이므로 바꾸지 않는다. */
    private static boolean balanced(String code, boolean[] plain) {
        List<Character> open = new ArrayList<>();
        for (int i = 0; i < code.length(); i++) {
            if (!plain[i]) {
                continue;
            }
            char c = code.charAt(i);
            if (c == '(' || c == '[' || c == '{') {
                open.add(c);
            } else if (c == ')' || c == ']' || c == '}') {
                char want = c == ')' ? '(' : c == ']' ? '[' : '{';
                if (open.isEmpty() || open.remove(open.size() - 1) != want) {
                    return false;
                }
            }
        }
        return open.isEmpty();
    }

    private static int countFunctions(String code) {
        int count = 0;
        Matcher m = ANY_FUNCTION.matcher(code);
        while (m.find()) {
            count++;
        }
        return count;
    }

    /** 몸(중괄호 안)의 코드 자리에서 this · arguments · super · new.target 을 쓰는지. 안쪽 function 의 것도 센다(그대로 두는 쪽으로). */
    private static boolean ownThis(String code, boolean[] plain, int from, int to) {
        Matcher m = OWN_THIS.matcher(code).region(from, to);
        while (m.find()) {
            if (plain[m.start()]) {
                return true;
            }
        }
        return false;
    }

    /** new 이름 · 이름.prototype · 이름 = 값 처럼 arrow 펑션이나 const 로는 못 하는 쓰임이 있는지. */
    private static boolean notPlainFunction(String code, boolean[] plain, String name) {
        String quoted = Pattern.quote(name);
        Matcher m = Pattern.compile("\\bnew\\s+" + quoted + "(?![\\w$])|(?<![\\w$.])" + quoted + "\\s*(?:\\.\\s*prototype\\b|=(?![=>]))").matcher(code);
        while (m.find()) {
            if (plain[m.start()]) {
                return true;
            }
        }
        return false;
    }

    /** from ~ to 의 코드 자리에 이름이 식별자로(프로퍼티 이름 .이름 은 빼고) 나오는지. */
    private static boolean usedIn(String code, boolean[] plain, String name, int from, int to) {
        Matcher m = Pattern.compile("(?<![\\w$.])" + Pattern.quote(name) + "(?![\\w$])").matcher(code).region(from, to);
        while (m.find()) {
            if (plain[m.start()]) {
                return true;
            }
        }
        return false;
    }

    /** open 자리의 여는 괄호와 짝인 닫는 괄호 자리. 문자열 · 주석 안의 괄호는 세지 않는다. 짝이 없으면 -1. */
    private static int match(String code, boolean[] plain, int open, char opener, char closer) {
        int depth = 0;
        for (int i = open; i < code.length(); i++) {
            if (!plain[i]) {
                continue;
            }
            char c = code.charAt(i);
            if (c == opener) {
                depth++;
            } else if (c == closer && --depth == 0) {
                return i;
            }
        }
        return -1;
    }

    /**
     * 글자마다 코드 자리인지(문자열 · 템플릿 문자열의 글 · 주석 · 정규식 리터럴이 아닌지). 템플릿 문자열의 ${ } 안은 코드다.
     * 문자열 · 주석 · 템플릿이 닫히지 않으면 null.
     */
    static boolean[] plainCode(String code) {
        boolean[] plain = new boolean[code.length()];
        boolean[] comment = new boolean[code.length()];
        // 템플릿 문자열 안 ${ 를 연 중괄호 깊이. 그 깊이의 } 를 만나면 다시 템플릿 글로 돌아간다.
        List<Integer> templates = new ArrayList<>();
        int depth = 0;
        int i = 0;
        while (i < code.length()) {
            char c = code.charAt(i);
            char next = i + 1 < code.length() ? code.charAt(i + 1) : '\0';
            if (c == '/' && next == '/') {
                int end = code.indexOf('\n', i);
                end = end < 0 ? code.length() : end;
                Arrays.fill(comment, i, end, true);
                i = end;
            } else if (c == '/' && next == '*') {
                int end = code.indexOf("*/", i + 2);
                if (end < 0) {
                    return null;
                }
                Arrays.fill(comment, i, end + 2, true);
                i = end + 2;
            } else if (c == '\'' || c == '"') {
                i = quoted(code, i, c);
                if (i < 0) {
                    return null;
                }
            } else if (c == '`' || (c == '}' && !templates.isEmpty() && templates.get(templates.size() - 1) == depth)) {
                if (c == '}') {
                    templates.remove(templates.size() - 1);
                }
                int at = i + 1;
                boolean closed = false;
                while (at < code.length() && !closed) {
                    char t = code.charAt(at);
                    if (t == '\\') {
                        at += 2;
                    } else if (t == '`') {
                        at++;
                        closed = true;
                    } else if (t == '$' && at + 1 < code.length() && code.charAt(at + 1) == '{') {
                        templates.add(depth);
                        at += 2;
                        closed = true;
                    } else {
                        at++;
                    }
                }
                if (!closed) {
                    return null;
                }
                i = at;
            } else if (c == '/' && regexStart(code, plain, comment, i)) {
                i = regex(code, i);
                if (i < 0) {
                    return null;
                }
            } else {
                if (c == '{') {
                    depth++;
                } else if (c == '}') {
                    depth--;
                }
                plain[i] = true;
                i++;
            }
        }
        return templates.isEmpty() ? plain : null;
    }

    /** 따옴표 문자열의 끝 다음 자리. 줄 안에서 닫히지 않으면 -1. */
    private static int quoted(String code, int start, char quote) {
        for (int i = start + 1; i < code.length(); i++) {
            char c = code.charAt(i);
            if (c == '\\') {
                i++;
            } else if (c == quote) {
                return i + 1;
            } else if (c == '\n') {
                return -1;
            }
        }
        return -1;
    }

    /** 정규식 리터럴(플래그 포함)의 끝 다음 자리. 줄 안에서 닫히지 않으면 -1. */
    private static int regex(String code, int start) {
        boolean inClass = false;
        for (int i = start + 1; i < code.length(); i++) {
            char c = code.charAt(i);
            if (c == '\\') {
                i++;
            } else if (c == '\n') {
                return -1;
            } else if (c == '[') {
                inClass = true;
            } else if (c == ']') {
                inClass = false;
            } else if (c == '/' && !inClass) {
                int end = i + 1;
                while (end < code.length() && Character.isLetter(code.charAt(end))) {
                    end++;
                }
                return end;
            }
        }
        return -1;
    }

    /** at 의 / 가 나눗셈이 아니라 정규식 리터럴을 여는지: 앞의 코드 글자가 연산자 · 여는 괄호거나 return 같은 단어일 때. */
    private static boolean regexStart(String code, boolean[] plain, boolean[] comment, int at) {
        int i = at - 1;
        while (i >= 0 && (Character.isWhitespace(code.charAt(i)) || comment[i])) {
            i--;
        }
        if (i < 0) {
            return true;
        }
        if (!plain[i]) {
            // 앞이 문자열 · 템플릿 · 정규식이면 값 뒤이므로 나눗셈이다.
            return false;
        }
        char c = code.charAt(i);
        if (BEFORE_REGEX.indexOf(c) >= 0 || (c == '>' && i > 0 && code.charAt(i - 1) == '=')) {
            return true;
        }
        if (!Character.isLetter(c)) {
            return false;
        }
        int end = i + 1;
        while (i >= 0 && (Character.isLetterOrDigit(code.charAt(i)) || code.charAt(i) == '_' || code.charAt(i) == '$')) {
            i--;
        }
        return KEYWORDS_BEFORE_REGEX.contains(code.substring(i + 1, end));
    }
}
