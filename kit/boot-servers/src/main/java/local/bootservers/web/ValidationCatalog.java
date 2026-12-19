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
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 입력 검증 작업대의 조건 목록 · 실무 예제 읽기와 코드 만들기(IntelliJ 클래스 없음).
 * 만든 코드는 칸마다 함수 하나(validate칸이름(v, form))이고, 고른 조건마다 검사 줄이 들어가 걸리면 안내 문구,
 * 모두 통과하면 true 를 돌려준다. 인자 · 안내 문구는 줄 안에 바로 넣고, 쓰인 도움 함수만 함수 안에 넣는다.
 *
 * 조건 파일(RULES) 모양:
 * <pre>
 * ## 묶음                     「## @도움 함수」 묶음의 「### 이름」 은 조건이 쓰는 도움 함수
 * ### 함수이름 | 제목
 * > 설명
 * @인자 기본 인자(자바스크립트 그대로, 없으면 줄 없음)
 * @매개 (매개변수…, message = '기본 안내 {0}')   …규칙 은 안쪽 조건 여럿
 * @안내문 고정 안내(message 매개변수가 없을 때, 없으면 줄 없음)
 * @안내값 안내 {0} · {1} 자리에 넣을 식(쉼표로 나눔, 없으면 줄 없음)
 * @검사
 * 검사 줄 틀: $매개변수 는 인자, $안내 는 안내 문구, $규칙 · $규칙몸 줄은 안쪽 조건, str · raw · num · rows 는 앞머리 값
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
    /** 검사 줄 틀에서 안내 문구가 들어갈 자리. */
    static final String MESSAGE_SLOT = "$안내";
    /** 검사 줄 틀에서 안쪽 조건(when)이 같은 자리에 들어갈 줄. */
    static final String RULES_SLOT = "$규칙";
    /** 검사 줄 틀에서 안쪽 조건(rowsEach)이 제 함수 몸으로 들어갈 줄. */
    static final String RULES_BODY_SLOT = "$규칙몸";
    /** 만든 함수 앞머리에서 한 번 만드는 값: 이름 → 만드는 줄. 검사 줄이 쓸 때만 넣는다. */
    private static final Map<String, String> PREAMBLE = new LinkedHashMap<>();

    static {
        PREAMBLE.put("str", "const str = String(v ?? '').trim();");
        PREAMBLE.put("raw", "const raw = String(v ?? '');");
        PREAMBLE.put("num", "const num = toNumber(v);");
        PREAMBLE.put("rows", "const rows = Array.isArray(v) ? v : [];");
    }

    private static final String INDENT = "  ";
    /** 안쪽 함수 몸 줄 표시(바깥 앞머리 값을 셀 때 뺀다). 끝에 지운다. */
    private static final char NESTED = '\u0000';
    private static final Pattern PARAM = Pattern.compile("\\$([A-Za-z_][A-Za-z0-9_]*)");
    private static final Pattern DECLARED = Pattern.compile("^(?:const|let) ([A-Za-z_$][\\w$]*)");
    private static final Pattern NUMBER = Pattern.compile("-?\\d+(\\.\\d+)?");
    private static final Pattern STRING = Pattern.compile("'((?:[^'\\\\]|\\\\.)*)'");
    private static final Pattern JOIN = Pattern.compile("^\\[(.*)\\]\\.join\\('((?:[^'\\\\]|\\\\.)*)'\\)$", Pattern.DOTALL);
    /** [[칸, 이름], …].map(([, label]) => label).join('…'): 짝 목록의 이름만 이어 붙인 것. */
    private static final Pattern LABELS = Pattern.compile("^\\[(.*)\\]\\.map\\(\\(\\[, label\\]\\) => label\\)\\.join\\('((?:[^'\\\\]|\\\\.)*)'\\)$", Pattern.DOTALL);
    private static final Pattern LOCALE = Pattern.compile("^\\(?(-?\\d+(?:\\.\\d+)?)\\)?\\.toLocaleString\\('ko-KR'\\)$");
    /** 켜고 끄는 인자를 넣은 뒤 남는 「 || (false && …)」 는 빼고 「(true && …)」 는 「(…)」 로. */
    private static final Pattern OR_FALSE = Pattern.compile(" \\|\\| \\(false && [^()]*\\)");
    private static final Pattern AND_TRUE = Pattern.compile("\\(true && ([^()]*)\\)");
    private static final Pattern SLOT_INDEX = Pattern.compile("\\{(\\d+)}");
    private static final int JS_LOCALE_FRACTION_DIGITS = 3;
    private static final String PASS = "통과";
    private static final String FAIL = "실패";
    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z_$][A-Za-z0-9_$]*");
    private static final Pattern MESSAGE = Pattern.compile("message = '((?:[^'\\\\]|\\\\.)*)'");
    private static final Gson GSON = new Gson();

    /** 도움 함수(검사 줄이 부르는 toDate · toNumber 등). 쓰일 때만 만든 함수 안에 넣는다. */
    public record Helper(String name, String code) {
    }

    /** 시험 값 하나. pass 는 기대 결과. */
    public record Sample(boolean pass, String value) {
    }

    /**
     * 조건 하나. args 는 기본 인자 글, check 는 검사 줄 틀($매개변수 · $안내 · $규칙 자리),
     * message 는 기본 안내 문구(안내를 받지 않는 조건이면 null), fixedMessage 는 바꿀 수 없는 안내(@안내문, 없으면 null),
     * messageArgs 는 안내 {0} · {1} 자리에 넣을 식,
     * paramsBeforeMessage 는 message 앞 매개변수 수, form 은 시험용 다른 칸 값(JSON, 없으면 빈 글).
     */
    public record Rule(String group, String name, String title, String description, String args, String check,
                       String message, String fixedMessage, List<String> messageArgs, int paramsBeforeMessage, String signature, String form,
                       List<Sample> samples) {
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
            if (!IDENTIFIER.matcher(name).matches() || b.signature == null || !b.signature.startsWith("(") || !b.signature.endsWith(")")
                    || b.check.isEmpty()) {
                throw new IllegalArgumentException(b.line + "번째 줄: 「@매개 (…)」 와 「@검사」 가 있어야 합니다.");
            }
            List<String> params = splitArgs(b.signature.substring(1, b.signature.length() - 1));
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
            String check = String.join("\n", b.check).strip();
            if ((message != null || b.fixedMessage != null) && !check.contains(MESSAGE_SLOT)) {
                throw new IllegalArgumentException(b.line + "번째 줄: 검사 줄에 " + MESSAGE_SLOT + " 이 없습니다.");
            }
            rules.add(new Rule(b.group, name, title, b.description(), b.args == null ? "" : b.args, check, message, b.fixedMessage,
                    b.messageArgs == null ? List.of() : splitArgs(b.messageArgs), before, b.signature, b.form == null ? "" : b.form,
                    b.samples));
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
            } else if (line.startsWith("@매개 ")) {
                cur.signature = line.substring("@매개 ".length()).strip();
            } else if (line.startsWith("@안내값 ")) {
                cur.messageArgs = line.substring("@안내값 ".length()).strip();
            } else if (line.startsWith("@안내문 ")) {
                cur.fixedMessage = line.substring("@안내문 ".length()).strip();
            } else if (line.equals("@검사")) {
                cur.inCheck = true;
            } else if (cur.inCheck) {
                cur.check.add(line);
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
        final List<String> check = new ArrayList<>();
        String args;
        String form;
        String field;
        String signature;
        String messageArgs;
        String fixedMessage;
        boolean inCheck;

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

    /** 함수 이름: validate + 칸 이름(첫 글자 대문자). */
    static String functionName(String field) {
        String f = fieldName(field);
        return "validate" + Character.toUpperCase(f.charAt(0)) + f.substring(1);
    }

    /** 복사해 쓸 코드: 칸 하나 검사 함수. 고른 조건마다 검사 줄이 들어가고, 걸리면 안내 문구, 모두 통과하면 true. */
    public String code(String field, List<Call> calls) {
        return code(field, calls, false);
    }

    /** arrow 가 참이면 「const 이름 = (v, form = {}) => { … };」 모양, 아니면 function 선언. 몸은 같다. */
    public String code(String field, List<Call> calls, boolean arrow) {
        List<String> lines = withPreamble(render(calls, new HashSet<>()));
        Set<String> used = used(String.join("\n", lines));
        StringBuilder head = new StringBuilder();
        for (Helper h : helpers) {
            if (used.contains(h.name())) {
                for (String line : h.code().split("\n")) {
                    if (!line.startsWith("//")) {
                        head.append(INDENT).append(line).append('\n');
                    }
                }
            }
        }
        StringBuilder out = new StringBuilder(arrow ? "const " : "function ").append(functionName(field))
                .append(arrow ? " = (v, form = {}) => {\n" : "(v, form = {}) {\n").append(head);
        for (String line : lines) {
            String plain = line.replace(String.valueOf(NESTED), "");
            out.append(plain.isEmpty() ? "" : INDENT + plain).append('\n');
        }
        return out.append(INDENT).append(arrow ? "return true;\n};\n" : "return true;\n}\n").toString();
    }

    /** 앞머리 값(str · raw 등) 중 이 줄들이 쓰는 것을 앞에 붙인다. 안쪽 함수 몸 줄은 세지 않는다. */
    private static List<String> withPreamble(List<String> lines) {
        StringBuilder own = new StringBuilder();
        for (String line : lines) {
            if (line.isEmpty() || line.charAt(0) != NESTED) {
                own.append(line).append('\n');
            }
        }
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, String> e : PREAMBLE.entrySet()) {
            if (Pattern.compile("(?:(?<=\\.\\.\\.)|(?<![\\w$.\\\\]))" + e.getKey() + "(?![\\w$])").matcher(own).find()) {
                out.add(e.getValue());
            }
        }
        out.addAll(lines);
        return out;
    }

    /** 조건들을 검사 줄로. declared 는 같은 자리에서 이미 만든 이름(겹치면 그 조건을 { } 로 감싼다). */
    private List<String> render(List<Call> calls, Set<String> declared) {
        List<String> out = new ArrayList<>();
        for (Call call : calls) {
            Rule r = rule(call.name());
            if (r == null) {
                out.add("throw new Error(" + jsString("모르는 조건: " + call.name()) + ");");
                continue;
            }
            List<String> lines = renderOne(r, call);
            Set<String> names = new HashSet<>();
            for (String line : lines) {
                Matcher m = DECLARED.matcher(line);
                if (m.find()) {
                    names.add(m.group(1));
                }
            }
            boolean clash = false;
            for (String n : names) {
                clash |= declared.contains(n);
            }
            if (clash) {
                out.add("{");
                out.addAll(indent(lines, INDENT));
                out.add("}");
            } else {
                declared.addAll(names);
                out.addAll(lines);
            }
        }
        return out;
    }

    /** 조건 하나: 검사 줄 틀에 인자 · 안내 문구 · 안쪽 조건을 넣는다. */
    private List<String> renderOne(Rule r, Call call) {
        List<String> params = splitArgs(r.signature().substring(1, r.signature().length() - 1));
        List<String> args = splitArgs(call.args());
        Map<String, String> bound = new HashMap<>();
        List<Call> inner = new ArrayList<>();
        int at = 0;
        for (String p : params) {
            if (p.startsWith("message")) {
                continue;
            }
            if (p.startsWith("...")) {
                for (; at < args.size(); at++) {
                    Call c = parseCall(args.get(at));
                    inner.add(c != null ? c : new Call(args.get(at), "", null));
                }
                continue;
            }
            int eq = p.indexOf('=');
            String name = (eq < 0 ? p : p.substring(0, eq)).strip();
            bound.put(name, at < args.size() ? args.get(at) : eq < 0 ? "undefined" : p.substring(eq + 1).strip());
            at++;
        }
        String message = r.message() != null ? r.message() : r.fixedMessage();
        if (r.message() != null && call.message() != null) {
            message = call.message();
        } else if (r.message() != null && at < args.size() && STRING.matcher(args.get(at)).matches()) {
            Matcher m = STRING.matcher(args.get(at));
            m.matches();
            message = unescape(m.group(1));
        }
        String messageExpr = message == null ? "undefined" : messageExpr(message, r.messageArgs(), bound);
        List<String> out = new ArrayList<>();
        for (String line : r.check().split("\n")) {
            String ind = line.substring(0, line.length() - line.stripLeading().length());
            if (line.strip().equals(RULES_SLOT)) {
                out.addAll(indent(render(inner, new HashSet<>()), ind));
            } else if (line.strip().equals(RULES_BODY_SLOT)) {
                List<String> body = withPreamble(render(inner, new HashSet<>()));
                body.add("return true;");
                for (String b : indent(body, ind)) {
                    out.add(NESTED + b);
                }
            } else {
                String filled = substitute(line, bound);
                filled = OR_FALSE.matcher(filled).replaceAll("");
                filled = AND_TRUE.matcher(filled).replaceAll("($1)");
                out.add(filled.replace(MESSAGE_SLOT, messageExpr));
            }
        }
        return out;
    }

    /** $이름 을 인자 글로. 숫자 바로 뒤에 점이 오면 괄호로 감싼다(200.toLocaleString 은 문법 오류). */
    private static String substitute(String text, Map<String, String> bound) {
        Matcher m = PARAM.matcher(text);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String v = bound.get(m.group(1));
            if (v == null) {
                v = m.group();
            } else if (NUMBER.matcher(v).matches() && m.end() < text.length() && text.charAt(m.end()) == '.') {
                v = "(" + v + ")";
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(v));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /** 안내 문구 식: {n} 자리를 값으로. 모두 미리 셀 수 있으면 '글', 아니면 `…${식}…`. */
    private static String messageExpr(String message, List<String> messageArgs, Map<String, String> bound) {
        StringBuilder plain = new StringBuilder();
        StringBuilder template = new StringBuilder();
        boolean folded = true;
        Matcher m = SLOT_INDEX.matcher(message);
        int last = 0;
        while (m.find()) {
            String text = message.substring(last, m.start());
            plain.append(text);
            template.append(templateText(text));
            int n = Integer.parseInt(m.group(1));
            if (n < messageArgs.size()) {
                String expr = substitute(messageArgs.get(n), bound);
                String value = fold(expr);
                if (value == null) {
                    folded = false;
                    template.append("${").append(expr).append('}');
                } else {
                    plain.append(value);
                    template.append(templateText(value));
                }
            } else {
                plain.append(m.group());
                template.append(templateText(m.group()));
            }
            last = m.end();
        }
        plain.append(message.substring(last));
        template.append(templateText(message.substring(last)));
        return folded ? jsString(plain.toString()) : "`" + template + "`";
    }

    private static String templateText(String s) {
        return s.replace("\\", "\\\\").replace("`", "\\`").replace("${", "\\${");
    }

    /** 미리 셀 수 있는 식(글 · 숫자 · [글].join · 짝 목록 이름 join · 숫자.toLocaleString · A || B)의 값. 못 세면 null. */
    static String fold(String expr) {
        String e = expr.strip();
        int or = e.indexOf(" || ");
        if (or > 0 && e.indexOf(" || ", or + 1) < 0) {
            String a = fold(e.substring(0, or));
            String b = fold(e.substring(or + 4));
            if (a == null || b == null) {
                return null;
            }
            boolean falsy = a.isEmpty() || (NUMBER.matcher(e.substring(0, or).strip()).matches() && Double.parseDouble(a) == 0);
            return falsy ? b : a;
        }
        Matcher s = STRING.matcher(e);
        if (s.matches()) {
            return unescape(s.group(1));
        }
        if (e.matches("-?(0|[1-9]\\d*)(\\.\\d*[1-9])?")) {
            return e;
        }
        Matcher loc = LOCALE.matcher(e);
        if (loc.matches()) {
            NumberFormat f = NumberFormat.getInstance(Locale.KOREA);
            f.setMaximumFractionDigits(JS_LOCALE_FRACTION_DIGITS);
            f.setRoundingMode(RoundingMode.HALF_UP);
            return f.format(new BigDecimal(loc.group(1)));
        }
        Matcher labels = LABELS.matcher(e);
        if (labels.matches()) {
            List<String> parts = new ArrayList<>();
            for (String pair : splitArgs(labels.group(1))) {
                List<String> kv = pair.startsWith("[") && pair.endsWith("]") ? splitArgs(pair.substring(1, pair.length() - 1)) : List.of();
                String v = kv.size() == 2 ? fold(kv.get(1)) : null;
                if (v == null) {
                    return null;
                }
                parts.add(v);
            }
            return String.join(unescape(labels.group(2)), parts);
        }
        Matcher j = JOIN.matcher(e);
        if (j.matches()) {
            List<String> parts = new ArrayList<>();
            for (String item : splitArgs(j.group(1))) {
                String v = fold(item);
                if (v == null) {
                    return null;
                }
                parts.add(v);
            }
            return String.join(unescape(j.group(2)), parts);
        }
        return null;
    }

    private static List<String> indent(List<String> lines, String ind) {
        List<String> out = new ArrayList<>();
        for (String line : lines) {
            int marks = 0;
            while (marks < line.length() && line.charAt(marks) == NESTED) {
                marks++;
            }
            out.add(line.length() == marks ? line : line.substring(0, marks) + ind + line.substring(marks));
        }
        return out;
    }

    /** 코드가 부르는 도움 함수 이름(그 안에서 다시 부르는 것까지). */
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
        }
        return used;
    }

    /** source 가 name(…) 을 부르는지(앞이 이름 글자거나 점 하나면 다른 것). */
    private static boolean calls(String source, String name) {
        return Pattern.compile("(?:^|[^\\w$.]|\\.\\.\\.)" + Pattern.quote(name) + "\\s*\\(").matcher(source).find();
    }

    /**
     * 돌려 볼 코드: 만든 코드 뒤에 시험 값마다 만든 함수를 돌려 결과 한 줄(RESULT_MARK + JSON)을 찍는다.
     * form 은 다른 칸 값 JSON 객체 글(빈 글이면 {}). 값마다 따로 잡아 한 값의 오류가 다른 값 결과를 막지 않는다.
     */
    public static String script(String code, String field, List<String> values, String form) {
        StringBuilder s = new StringBuilder(code);
        s.append("\n;(() => {\nconst __form = ").append(form == null || form.isBlank() ? "{}" : form.strip()).append(";\n");
        s.append("const __values = [\n");
        for (String v : values) {
            s.append("  () => ").append(jsValue(v)).append(",\n");
        }
        s.append("];\nconst __out = [];\nfor (const get of __values) {\n  try {\n    const r = ")
                .append(functionName(field)).append("(get(), { ...__form });\n")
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
