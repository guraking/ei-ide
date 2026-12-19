package local.bootservers.web;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 입력 검증 작업대의 조건 목록 · 실무 예제 읽기와 코드 만들기(IntelliJ 클래스 없음).
 * 조건 하나는 「인자를 받아 규칙 함수를 돌려주는 함수」이고, 규칙 함수는 (값, form) 을 받아 통과면 true, 아니면 안내 문구를 돌려준다.
 * 만든 코드는 쓰인 도움 함수 · 조건만 담고, 칸 규칙 배열과 check · validate 묶음 함수를 붙인다.
 *
 * 조건 파일(RULES) 모양:
 * <pre>
 * ## 묶음                     「## @도움 함수」 묶음의 「### 이름」 은 조건이 쓰는 도움 함수
 * ### 함수이름 | 제목
 * > 설명
 * @인자 기본 인자(자바스크립트 그대로, 없으면 줄 없음)
 * 코드(const 함수이름 = (…, message = '기본 안내') => (v, form) => …)
 * @폼 시험할 때 다른 칸 값(JSON 객체, 없으면 줄 없음)
 * @시험
 * 통과 | 값                   값은 글 그대로, = 로 시작하면 자바스크립트 값
 * </pre>
 * 예제 파일(PRESETS) 모양: 「## 묶음」 「### 제목」 「> 설명」 「@칸 칸이름」 「@폼 …」, 조건 부르기 한 줄씩(maxByte(200)), 「@시험」.
 */
public final class ValidationCatalog {

    static final String RULES = "/valbench/rules.txt";
    static final String PRESETS = "/valbench/presets.txt";
    static final String HELPER_GROUP = "@도움 함수";
    /** 실행 결과 한 줄의 머리. 결과 JSON 이 이 뒤에 온다. */
    static final String RESULT_MARK = "VALBENCH_RESULT ";
    static final String DEFAULT_FIELD = "value";
    private static final String PASS = "통과";
    private static final String FAIL = "실패";
    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z_$][A-Za-z0-9_$]*");
    private static final Pattern MESSAGE = Pattern.compile("message = '((?:[^'\\\\]|\\\\.)*)'");
    private static final Pattern SIGNATURE = Pattern.compile("^const ([A-Za-z_$][\\w$]*) = \\((.*?)\\) =>", Pattern.DOTALL);
    private static final Gson GSON = new Gson();

    /** 도움 함수(조건 코드가 부르는 isEmpty · msg 등). */
    public record Helper(String name, String code) {
    }

    /** 시험 값 하나. pass 는 기대 결과. */
    public record Sample(boolean pass, String value) {
    }

    /**
     * 조건 하나. args 는 기본 인자 글, message 는 기본 안내 문구(안내를 받지 않는 조건이면 null),
     * paramsBeforeMessage 는 message 앞 매개변수 수, form 은 시험용 다른 칸 값(JSON, 없으면 빈 글).
     */
    public record Rule(String group, String name, String title, String description, String args, String code,
                       String message, int paramsBeforeMessage, String signature, String form, List<Sample> samples) {
        @Override
        public String toString() {
            return title;
        }
    }

    /** 실무 예제 하나: 칸 이름 · 조건 부르기 · 다른 칸 값 · 시험 값. */
    public record Preset(String group, String title, String description, String field, String form, List<String> calls,
                         List<Sample> samples) {
        @Override
        public String toString() {
            return title;
        }
    }

    /** 칸에 건 조건 하나. message 가 null 이면 기본 안내. */
    public record Call(String name, String args, String message) {
    }

    /** 시험 값 하나의 결과. pass 가 null 이면 돌리다 오류(text 가 오류 글). */
    public record Outcome(Boolean pass, String text) {
    }

    private final List<Helper> helpers;
    private final List<Rule> rules;

    ValidationCatalog(List<Helper> helpers, List<Rule> rules) {
        this.helpers = List.copyOf(helpers);
        this.rules = List.copyOf(rules);
    }

    public List<Rule> rules() {
        return rules;
    }

    public List<Helper> helpers() {
        return helpers;
    }

    public Rule rule(String name) {
        for (Rule r : rules) {
            if (r.name().equals(name)) {
                return r;
            }
        }
        return null;
    }

    /** jar 안 조건 파일을 읽는다. 없거나 모양이 틀리면 예외. */
    public static ValidationCatalog load() throws IOException {
        return parse(resource(RULES));
    }

    public static List<Preset> loadPresets() throws IOException {
        return parsePresets(resource(PRESETS));
    }

    private static String resource(String path) throws IOException {
        try (InputStream in = ValidationCatalog.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IOException("jar 안에 " + path + " 가 없습니다.");
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /** 조건 파일 읽기. 모양이 틀리면 IllegalArgumentException(줄 번호 포함). */
    static ValidationCatalog parse(String text) {
        List<Helper> helpers = new ArrayList<>();
        List<Rule> rules = new ArrayList<>();
        for (Block b : blocks(text)) {
            if (b.group.equals(HELPER_GROUP)) {
                helpers.add(new Helper(b.title, b.code()));
                continue;
            }
            int bar = b.title.indexOf('|');
            if (bar < 0) {
                throw new IllegalArgumentException(b.line + "번째 줄: 「### 함수이름 | 제목」 모양이 아닙니다.");
            }
            String name = b.title.substring(0, bar).strip();
            String title = b.title.substring(bar + 1).strip();
            String code = b.code();
            Matcher sig = SIGNATURE.matcher(code);
            if (!IDENTIFIER.matcher(name).matches() || !sig.find() || !sig.group(1).equals(name)) {
                throw new IllegalArgumentException(b.line + "번째 줄: 코드가 「const " + name + " = (…) =>」 로 시작하지 않습니다.");
            }
            List<String> params = splitArgs(sig.group(2));
            int before = params.size();
            String message = null;
            for (int i = 0; i < params.size(); i++) {
                if (params.get(i).startsWith("message")) {
                    before = i;
                    Matcher m = MESSAGE.matcher(params.get(i));
                    if (!m.find()) {
                        throw new IllegalArgumentException(b.line + "번째 줄: message 기본값이 작은따옴표 글이 아닙니다.");
                    }
                    message = unescape(m.group(1));
                }
            }
            rules.add(new Rule(b.group, name, title, b.description(), b.args == null ? "" : b.args, code, message, before,
                    "(" + sig.group(2).replaceAll("\\s+", " ").strip() + ")", b.form == null ? "" : b.form, b.samples));
        }
        return new ValidationCatalog(helpers, rules);
    }

    static List<Preset> parsePresets(String text) {
        List<Preset> presets = new ArrayList<>();
        for (Block b : blocks(text)) {
            List<String> calls = new ArrayList<>();
            for (String line : b.code) {
                if (!line.isBlank()) {
                    calls.add(line.strip());
                }
            }
            if (calls.isEmpty()) {
                throw new IllegalArgumentException(b.line + "번째 줄: 예제에 조건이 없습니다.");
            }
            presets.add(new Preset(b.group, b.title, b.description(), b.field == null ? DEFAULT_FIELD : b.field,
                    b.form == null ? "" : b.form, calls, b.samples));
        }
        return presets;
    }

    /** 파일을 「### 」 마디로 나눈다. */
    private static List<Block> blocks(String text) {
        List<Block> out = new ArrayList<>();
        String group = null;
        Block cur = null;
        boolean inSamples = false;
        String[] lines = text.split("\r?\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            int no = i + 1;
            if (line.startsWith("## ")) {
                group = line.substring(3).strip();
                cur = null;
                inSamples = false;
            } else if (line.startsWith("### ")) {
                if (group == null) {
                    throw new IllegalArgumentException(no + "번째 줄: 「## 묶음」 앞에 「### 」 가 있습니다.");
                }
                cur = new Block(group, line.substring(4).strip(), no);
                out.add(cur);
                inSamples = false;
            } else if (cur == null) {
                if (!line.isBlank()) {
                    throw new IllegalArgumentException(no + "번째 줄: 「### 」 밖에 글이 있습니다.");
                }
            } else if (line.equals("@시험")) {
                inSamples = true;
            } else if (inSamples) {
                if (line.isBlank()) {
                    continue;
                }
                int bar = line.indexOf('|');
                String kind = bar < 0 ? "" : line.substring(0, bar).strip();
                if (!kind.equals(PASS) && !kind.equals(FAIL)) {
                    throw new IllegalArgumentException(no + "번째 줄: 「통과 | 값」 또는 「실패 | 값」 이 아닙니다.");
                }
                String value = line.substring(bar + 1);
                cur.samples.add(new Sample(kind.equals(PASS), value.startsWith(" ") ? value.substring(1) : value));
            } else if (line.startsWith("> ")) {
                cur.description.add(line.substring(2).strip());
            } else if (line.startsWith("@인자 ")) {
                cur.args = line.substring("@인자 ".length()).strip();
            } else if (line.startsWith("@폼 ")) {
                cur.form = line.substring("@폼 ".length()).strip();
            } else if (line.startsWith("@칸 ")) {
                cur.field = line.substring("@칸 ".length()).strip();
            } else if (line.startsWith("@")) {
                throw new IllegalArgumentException(no + "번째 줄: 모르는 표시 " + line);
            } else {
                cur.code.add(line);
            }
        }
        return out;
    }

    private static final class Block {
        final String group;
        final String title;
        final int line;
        final List<String> description = new ArrayList<>();
        final List<String> code = new ArrayList<>();
        final List<Sample> samples = new ArrayList<>();
        String args;
        String form;
        String field;

        Block(String group, String title, int line) {
            this.group = group;
            this.title = title;
            this.line = line;
        }

        String code() {
            return String.join("\n", code).strip();
        }

        String description() {
            return String.join(" ", description);
        }
    }

    /** 「maxByte(200)」 을 Call 로. 모양이 틀리면 null. */
    static Call parseCall(String text) {
        String s = text.strip();
        int open = s.indexOf('(');
        if (open <= 0 || !s.endsWith(")") || !IDENTIFIER.matcher(s.substring(0, open)).matches()) {
            return null;
        }
        return new Call(s.substring(0, open), s.substring(open + 1, s.length() - 1).strip(), null);
    }

    /** 조건 부르기 글. 안내를 바꿨으면 모자란 인자를 undefined 로 채우고 끝에 안내 글을 붙인다. */
    String callText(Call call) {
        Rule r = rule(call.name());
        if (call.message() == null || r == null || r.message() == null) {
            return call.name() + "(" + call.args() + ")";
        }
        List<String> args = new ArrayList<>(splitArgs(call.args()));
        while (args.size() < r.paramsBeforeMessage()) {
            args.add("undefined");
        }
        while (args.size() > r.paramsBeforeMessage()) {
            args.remove(args.size() - 1);
        }
        args.add(jsString(call.message()));
        return call.name() + "(" + String.join(", ", args) + ")";
    }

    /**
     * 다른 칸 값 두 JSON 객체 글을 합친다(앞 글에 없는 이름만 뒤 글에서 더함). 어느 한쪽이 비었으면 다른 쪽,
     * 앞 글이 JSON 객체가 아니면(사용자가 고치는 중) 앞 글 그대로.
     */
    static String mergeForm(String current, String add) {
        if (add == null || add.isBlank()) {
            return current == null ? "" : current;
        }
        if (current == null || current.isBlank()) {
            return add.strip();
        }
        try {
            JsonObject base = JsonParser.parseString(current).getAsJsonObject();
            JsonObject more = JsonParser.parseString(add).getAsJsonObject();
            boolean changed = false;
            for (String key : more.keySet()) {
                if (!base.has(key)) {
                    base.add(key, more.get(key));
                    changed = true;
                }
            }
            return changed ? GSON.toJson(base) : current;
        } catch (RuntimeException e) {
            return current;
        }
    }

    /** 칸 이름을 자바스크립트 이름으로. 쓸 수 없는 이름이면 DEFAULT_FIELD. */
    static String fieldName(String field) {
        String f = field == null ? "" : field.strip();
        return IDENTIFIER.matcher(f).matches() ? f : DEFAULT_FIELD;
    }

    /** 복사해 쓸 코드: 쓰인 도움 함수 · 조건, 칸 규칙 배열, check · validate. */
    public String code(String field, List<Call> calls) {
        List<String> callTexts = new ArrayList<>();
        for (Call c : calls) {
            callTexts.add(callText(c));
        }
        Set<String> used = used(String.join("\n", callTexts));
        StringBuilder out = new StringBuilder();
        for (Helper h : helpers) {
            if (used.contains(h.name())) {
                out.append(h.code()).append("\n\n");
            }
        }
        for (Rule r : rules) {
            if (used.contains(r.name())) {
                out.append("// ").append(r.title()).append('\n').append(r.code()).append("\n\n");
            }
        }
        out.append("const ").append(fieldName(field)).append("Rules = [");
        if (callTexts.isEmpty()) {
            out.append("];\n");
        } else {
            out.append('\n');
            for (String c : callTexts) {
                out.append("  ").append(c).append(",\n");
            }
            out.append("];\n");
        }
        out.append("""

                // 칸 하나 검사: 처음 걸린 안내 문구, 모두 통과하면 true
                const check = (rules, v, form = {}) => {
                  for (const rule of rules) {
                    const result = rule(v, form);
                    if (result !== true) return result;
                  }
                  return true;
                };

                // 여러 칸 한 번에 검사: { 칸 이름: 안내 문구 } (빈 객체면 모두 통과)
                const validate = (form, rulesByField) => {
                  const errors = {};
                  for (const [field, rules] of Object.entries(rulesByField)) {
                    const result = check(rules, form[field], form);
                    if (result !== true) errors[field] = result;
                  }
                  return errors;
                };
                """);
        return out.toString();
    }

    /** 코드가 부르는 도움 함수 · 조건 이름(그 안에서 다시 부르는 것까지). */
    Set<String> used(String source) {
        Set<String> used = new LinkedHashSet<>();
        List<String> todo = new ArrayList<>(List.of(source));
        while (!todo.isEmpty()) {
            String s = todo.remove(todo.size() - 1);
            for (Helper h : helpers) {
                if (!used.contains(h.name()) && calls(s, h.name())) {
                    used.add(h.name());
                    todo.add(h.code());
                }
            }
            for (Rule r : rules) {
                if (!used.contains(r.name()) && calls(s, r.name())) {
                    used.add(r.name());
                    todo.add(r.code());
                }
            }
        }
        return used;
    }

    /** source 가 name(…) 을 부르는지(앞이 이름 글자거나 점 하나면 다른 것, 펼치기 ... 뒤는 부르는 것). */
    private static boolean calls(String source, String name) {
        return Pattern.compile("(?:^|[^\\w$.]|\\.\\.\\.)" + Pattern.quote(name) + "\\s*\\(").matcher(source).find();
    }

    /**
     * 돌려 볼 코드: 만든 코드 뒤에 시험 값마다 check 를 돌려 결과 한 줄(RESULT_MARK + JSON)을 찍는다.
     * form 은 다른 칸 값 JSON 객체 글(빈 글이면 {}). 값마다 따로 잡아 한 값의 오류가 다른 값 결과를 막지 않는다.
     */
    public static String script(String code, String field, List<String> values, String form) {
        StringBuilder s = new StringBuilder(code);
        s.append("\n;(() => {\nconst __form = ").append(form == null || form.isBlank() ? "{}" : form.strip()).append(";\n");
        s.append("const __values = [\n");
        for (String v : values) {
            s.append("  () => ").append(jsValue(v)).append(",\n");
        }
        s.append("];\nconst __out = [];\nfor (const get of __values) {\n  try {\n    const r = check(")
                .append(fieldName(field)).append("Rules, get(), { ...__form });\n")
                .append("    __out.push(r === true ? [true, ''] : [false, String(r)]);\n")
                .append("  } catch (e) {\n    __out.push([null, String(e && e.message ? e.message : e)]);\n  }\n}\n")
                .append("console.log('").append(RESULT_MARK).append("' + JSON.stringify(__out));\n})();\n");
        return s.toString();
    }

    /**
     * 시험 값 칸 글을 자바스크립트 식으로: 아니면 글 그대로, = 로 시작하면 그 뒤를 식으로 본다.
     * 식은 전역 eval 로 돌려 문법이 틀린 값 하나가 나머지 값까지 막지 않게 한다(= 만 있으면 undefined).
     */
    static String jsValue(String cell) {
        String v = cell == null ? "" : cell;
        if (!v.startsWith("=")) {
            return GSON.toJson(v);
        }
        String expr = v.substring(1);
        return expr.isBlank() ? "undefined" : "(0, eval)(" + GSON.toJson("(" + expr + "\n)") + ")";
    }

    /** 실행 결과 줄을 시험 값 수만큼의 결과로. 결과 줄이 없거나 깨졌으면 null. */
    public static List<Outcome> outcomes(List<String> logLines, int count) {
        for (int i = logLines.size() - 1; i >= 0; i--) {
            String line = logLines.get(i);
            if (!line.startsWith(RESULT_MARK)) {
                continue;
            }
            try {
                JsonArray all = JsonParser.parseString(line.substring(RESULT_MARK.length())).getAsJsonArray();
                if (all.size() != count) {
                    return null;
                }
                List<Outcome> out = new ArrayList<>();
                for (JsonElement e : all) {
                    JsonArray pair = e.getAsJsonArray();
                    Boolean pass = pair.get(0).isJsonNull() ? null : pair.get(0).getAsBoolean();
                    out.add(new Outcome(pass, pair.get(1).getAsString()));
                }
                return out;
            } catch (JsonParseException | IllegalStateException | UnsupportedOperationException e) {
                return null;
            }
        }
        return null;
    }

    /** 인자 글을 맨 바깥 쉼표로 나눈다(괄호 · 글 · 정규식 안의 쉼표는 그대로). 앞뒤 공백은 뗀다. */
    static List<String> splitArgs(String text) {
        List<String> out = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return out;
        }
        int depth = 0;
        int start = 0;
        char quote = 0;
        boolean regex = false;
        boolean regexClass = false;
        char prev = ',';
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quote != 0 || regex) {
                if (c == '\\') {
                    i++;
                    continue;
                }
                if (regex) {
                    if (c == '[') {
                        regexClass = true;
                    } else if (c == ']') {
                        regexClass = false;
                    } else if (c == '/' && !regexClass) {
                        regex = false;
                    }
                } else if (c == quote) {
                    quote = 0;
                }
                prev = c;
                continue;
            }
            switch (c) {
                case '\'', '"', '`' -> quote = c;
                case '/' -> regex = "(,=:[!&|?{};".indexOf(prev) >= 0;
                case '(', '[', '{' -> depth++;
                case ')', ']', '}' -> depth--;
                case ',' -> {
                    if (depth == 0) {
                        out.add(text.substring(start, i).strip());
                        start = i + 1;
                    }
                }
                default -> {
                }
            }
            if (!Character.isWhitespace(c)) {
                prev = c;
            }
        }
        out.add(text.substring(start).strip());
        return out;
    }

    /** 자바스크립트 작은따옴표 글. */
    static String jsString(String s) {
        StringBuilder b = new StringBuilder("'");
        for (char c : s.toCharArray()) {
            switch (c) {
                case '\\' -> b.append("\\\\");
                case '\'' -> b.append("\\'");
                case '\n' -> b.append("\\n");
                case '\r' -> b.append("\\r");
                default -> b.append(c);
            }
        }
        return b.append('\'').toString();
    }

    private static String unescape(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char n = s.charAt(++i);
                b.append(n == 'n' ? '\n' : n);
            } else {
                b.append(c);
            }
        }
        return b.toString();
    }
}
