package local.bootservers.textnum;

import local.bootservers.lambda.LambdaBench;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 「예제 찾기」 문자열 · 숫자의 실행(IntelliJ 클래스 없음). 「예제 찾기」 람다 실행기(LambdaBench)로 돌린다.
 * 입력 값 한 줄마다 입력 파라미터를 그 타입으로 바꿔 코드를 한 번씩 돌리고, 결과 변수 값과 타입을 결과 테이블 한 줄로 낸다.
 * 입력 값 한 줄: 파라미터가 둘 이상이면 「 | 」 로 나눈다. null 은 null, "..." 는 따옴표 안 문자열(앞뒤 공백 · 빈 문자열 · \t \n), 그 밖은 쓴 그대로.
 */
public final class TextNumBench {

    static final String HELPERS = "/textnumbench/helpers.txt";
    static final String IMPORTS = """
            import java.text.*;
            import java.nio.charset.*;
            import java.net.URLEncoder;
            import java.net.URLDecoder;
            import java.nio.ByteBuffer;
            import java.nio.ByteOrder;
            import java.io.ByteArrayInputStream;
            import java.io.ByteArrayOutputStream;
            import java.io.InputStream;
            import java.security.MessageDigest;
            import java.util.zip.CRC32;
            """;
    /** 결과 테이블 이름. 사용자 코드의 show 와 겹치지 않게 쓴다. */
    static final String TABLE_TITLE = "moaTextNumResult";
    static final String INPUT_COLUMN = "입력 값";
    static final String TYPE_COLUMN = "타입";
    static final String ERROR_COLUMN = "moaError";
    static final String ERROR_TYPE = "예외";
    public static final String VALUE_SEPARATOR = " | ";
    public static final String DEFAULT_PARAMS = "String v";
    public static final String DEFAULT_RESULTS = "result";
    /** 결과 테이블은 helpers 의 show 가 이만큼까지만 낸다. */
    public static final int MAX_VALUES = 500;
    /** 자바 문자열 리터럴 한도(약 65,535 바이트)보다 넉넉히 작게. */
    static final int MAX_LINE = 10_000;
    /** 입력 파라미터 타입: 작업대가 입력 값 문자열을 바꿀 수 있는 것만. */
    static final Map<String, String> TYPES = Map.ofEntries(
            Map.entry("String", "String"), Map.entry("int", "Integer"), Map.entry("Integer", "Integer"),
            Map.entry("long", "Long"), Map.entry("Long", "Long"), Map.entry("double", "Double"), Map.entry("Double", "Double"),
            Map.entry("float", "Float"), Map.entry("Float", "Float"), Map.entry("short", "Short"), Map.entry("Short", "Short"),
            Map.entry("byte", "Byte"), Map.entry("Byte", "Byte"), Map.entry("boolean", "Boolean"), Map.entry("Boolean", "Boolean"),
            Map.entry("char", "Character"), Map.entry("Character", "Character"), Map.entry("BigDecimal", "BigDecimal"),
            Map.entry("BigInteger", "BigInteger"), Map.entry("LocalDate", "LocalDate"), Map.entry("LocalDateTime", "LocalDateTime"),
            Map.entry("LocalTime", "LocalTime"));
    private static final Pattern NAME = Pattern.compile("[A-Za-z_$][A-Za-z0-9_$]*");
    private static final Pattern PART_LINE = Pattern.compile("준비 (\\d+)줄");
    private static final Pattern LOCAL_NAME = Pattern.compile("<local\\d+>");
    private static final Set<String> RESERVED = Set.of(INPUT_COLUMN, TYPE_COLUMN, ERROR_COLUMN);

    public record Param(String type, String name) {
    }

    /** 한 줄 결과. cells 는 입력 값 · 결과 변수들 · (결과가 하나면) 타입 순서. */
    public record Row(List<String> cells, boolean error) {
    }

    /** 돌린 결과. columns 가 비었으면 결과 테이블이 없다(컴파일 오류 등). output 은 결과 테이블 밖의 출력 · 오류 텍스트. */
    public record Output(List<String> columns, List<Row> rows, String output, LambdaBench.Result result) {
    }

    /** 엮은 코드. codeStart 는 준비 영역 안 코드 첫 줄(1부터), codeLines 는 코드 줄 수. */
    record Harness(String prep, int codeStart, int codeLines, LambdaBench.Source source) {
        Harness(String prep, int codeStart, int codeLines) {
            this(prep, codeStart, codeLines, LambdaBench.source(IMPORTS, helpers(), prep, "", ""));
        }
    }

    private TextNumBench() {
    }

    /** 「Long v, int scale」. 비었으면 파라미터 없음. 틀리면 IllegalArgumentException(화면에 그대로 보일 메시지). */
    public static List<Param> params(String text) {
        List<Param> out = new ArrayList<>();
        if (text.isBlank()) {
            return out;
        }
        Set<String> names = new HashSet<>();
        for (String part : text.split(",")) {
            String[] words = part.strip().split("\\s+");
            if (words.length != 2 || !TYPES.containsKey(words[0]) || !NAME.matcher(words[1]).matches()) {
                throw new IllegalArgumentException("입력 파라미터는 「타입 이름」 을 쉼표로 나눠 씁니다. 예: Long v, int scale. 쓸 수 있는 타입: "
                        + String.join(" · ", new java.util.TreeSet<>(TYPES.keySet())) + " — 틀린 곳: " + part.strip());
            }
            if (words[1].startsWith("moa")) {
                throw new IllegalArgumentException("moa 로 시작하는 이름은 작업대가 씁니다: " + words[1]);
            }
            if (!names.add(words[1])) {
                throw new IllegalArgumentException("입력 파라미터 이름이 겹칩니다: " + words[1]);
            }
            out.add(new Param(words[0], words[1]));
        }
        return out;
    }

    /** 「result」 · 「halfUp, halfEven」. 적어도 하나. */
    public static List<String> results(String text) {
        List<String> out = new ArrayList<>();
        for (String part : text.split(",")) {
            String name = part.strip();
            if (!NAME.matcher(name).matches() || RESERVED.contains(name) || name.startsWith("moa")) {
                throw new IllegalArgumentException("결과 변수는 코드에서 선언한 변수 이름을 쉼표로 나눠 씁니다. 예: result 또는 halfUp, halfEven — 틀린 곳: " + name);
            }
            if (out.contains(name)) {
                throw new IllegalArgumentException("결과 변수 이름이 겹칩니다: " + name);
            }
            out.add(name);
        }
        return out;
    }

    /** 입력 값 줄들. 빈 줄은 건너뛴다(빈 문자열은 ""). 파라미터가 없으면 한 번만 돈다. 줄마다 값 개수가 파라미터 수와 같아야 한다. */
    public static List<String> values(String text, int paramCount) {
        List<String> out = new ArrayList<>();
        if (paramCount == 0) {
            out.add("");
            return out;
        }
        String[] lines = text.replace("\r\n", "\n").replace('\r', '\n').split("\n");
        for (int i = 0; i < lines.length; i++) {
            if (lines[i].isBlank()) {
                continue;
            }
            int count = paramCount == 1 ? 1 : lines[i].split(Pattern.quote(VALUE_SEPARATOR), -1).length;
            if (lines[i].length() > MAX_LINE) {
                throw new IllegalArgumentException((i + 1) + "줄: 입력 값 한 줄은 " + MAX_LINE + "자까지입니다.");
            }
            if (count != paramCount) {
                throw new IllegalArgumentException((i + 1) + "줄: 입력 값이 " + count + "개입니다. 파라미터 " + paramCount
                        + "개를 「" + VALUE_SEPARATOR.strip() + "」 로 나눠 씁니다: " + lines[i]);
            }
            out.add(lines[i]);
        }
        if (out.isEmpty()) {
            throw new IllegalArgumentException("입력 값을 한 줄에 하나씩 넣어 주세요. 빈 문자열은 \"\", null 은 null 로 씁니다.");
        }
        if (out.size() > MAX_VALUES) {
            throw new IllegalArgumentException("입력 값은 " + MAX_VALUES + "줄까지 돌립니다. 지금 " + out.size() + "줄입니다.");
        }
        return out;
    }

    /** 코드를 입력 값 반복문 안에 넣는다. 코드는 들여쓰지 않고 그대로 넣어 javac 오류 줄 · ^ 가 제자리에 오게 한다. */
    static Harness harness(List<Param> params, List<String> results, String code, List<String> lines) {
        StringBuilder out = new StringBuilder();
        out.append("String[][] moaInputs = {\n");
        for (String line : lines) {
            List<String> cells = new ArrayList<>();
            if (!params.isEmpty()) {
                for (String raw : params.size() == 1 ? new String[]{line} : line.split(Pattern.quote(VALUE_SEPARATOR), -1)) {
                    cells.add(raw);
                }
            }
            cells.add(params.isEmpty() ? "(없음)" : line);
            out.append("    {");
            for (int i = 0; i < cells.size(); i++) {
                out.append(i == 0 ? "" : ", ").append(literal(cells.get(i)));
            }
            out.append("},\n");
        }
        out.append("};\n");
        out.append("String[] moaColumns = {");
        for (int i = 0; i < results.size(); i++) {
            out.append(i == 0 ? "" : ", ").append(literal(results.get(i)));
        }
        out.append("};\n");
        out.append("List<Map<String, Object>> moaRows = new ArrayList<>();\n");
        out.append("for (String[] moaIn : moaInputs) {\n");
        out.append("    Map<String, Object> moaRow = new LinkedHashMap<>();\n");
        out.append("    moaRow.put(").append(literal(INPUT_COLUMN)).append(", moaIn[moaIn.length - 1]);\n");
        out.append("    Object[] moaParsed;\n");
        out.append("    try {\n        moaParsed = new Object[]{");
        for (int i = 0; i < params.size(); i++) {
            out.append(i == 0 ? "" : ", ").append("moaValue(").append(literal(params.get(i).type())).append(", moaIn[").append(i).append("])");
        }
        out.append("};\n");
        out.append("    } catch (RuntimeException moaBad) {\n");
        out.append("        moaFail(moaRow, moaColumns, \"입력 값 오류 \", moaBad);\n        moaRows.add(moaRow);\n        continue;\n    }\n");
        out.append("    try {\n");
        for (int i = 0; i < params.size(); i++) {
            Param p = params.get(i);
            out.append("    ").append(p.type()).append(' ').append(p.name()).append(" = (").append(TYPES.get(p.type())).append(") moaParsed[")
                    .append(i).append("];\n");
        }
        String body = code.replace("\r\n", "\n").replace('\r', '\n');
        if (!body.endsWith("\n")) {
            body += "\n";
        }
        int codeStart = (int) out.chars().filter(c -> c == '\n').count() + 1;
        int codeLines = (int) body.chars().filter(c -> c == '\n').count();
        out.append(body);
        for (String r : results) {
            out.append("    moaRow.put(").append(literal(r)).append(", moaText(").append(r).append("));\n");
        }
        if (results.size() == 1) {
            out.append("    moaRow.put(").append(literal(TYPE_COLUMN)).append(", moaType(").append(results.get(0)).append(", ")
                    .append(literal(primitive(code, results.get(0)))).append("));\n");
        }
        out.append("    moaRow.put(").append(literal(ERROR_COLUMN)).append(", \"\");\n");
        out.append("    } catch (Throwable moaError) {\n        moaFail(moaRow, moaColumns, \"\", moaError);\n    }\n");
        out.append("    moaRows.add(moaRow);\n}\n");
        out.append("show(").append(literal(TABLE_TITLE)).append(", moaRows);\n");
        return new Harness(out.toString(), codeStart, codeLines);
    }

    /** 코드가 결과 변수를 기본 타입(int 등)으로 선언했으면 그 타입 이름. 아니면 빈 문자열(값의 클래스로 보인다). */
    static String primitive(String code, String name) {
        Matcher m = Pattern.compile("\\b(int|long|double|float|short|byte|char|boolean)\\s+" + Pattern.quote(name) + "\\s*[=;]").matcher(code);
        return m.find() ? m.group(1) : "";
    }

    /** 자바 문자열 리터럴. \\u 로 시작하는 글도 그대로 남게 역슬래시부터 바꾼다. */
    static String literal(String text) {
        StringBuilder out = new StringBuilder("\"");
        for (char c : text.toCharArray()) {
            switch (c) {
                case '\\' -> out.append("\\\\");
                case '"' -> out.append("\\\"");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < ' ') {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.append('"').toString();
    }

    /** 실행기로 돌린다. 입력이 틀리면 IllegalArgumentException, java 를 못 띄우면 IOException. */
    public static Output run(LambdaBench.Run run, Path java, String paramsText, String resultsText, String code, String valuesText)
            throws IOException {
        List<Param> params = params(paramsText);
        List<String> results = results(resultsText);
        if (code.isBlank()) {
            throw new IllegalArgumentException("코드가 비었습니다.");
        }
        Harness h = harness(params, results, code, values(valuesText, params.size()));
        LambdaBench.Result r = run.execute(java, IMPORTS, helpers(), h.prep(), "", "");
        return read(r, h);
    }

    /** 다른 작업대(Util 모음)가 import 줄 · 도우미 클래스를 더 넣어 돌린다. moreHelpers 는 실행 클래스 안에 들어간다. */
    public static Output run(LambdaBench.Run run, Path java, String moreImports, String moreHelpers, String paramsText, String resultsText,
                             String code, String valuesText) throws IOException {
        List<Param> params = params(paramsText);
        List<String> results = results(resultsText);
        if (code.isBlank()) {
            throw new IllegalArgumentException("코드가 비었습니다.");
        }
        Harness base = harness(params, results, code, values(valuesText, params.size()));
        String imports = IMPORTS + moreImports;
        String helpers = helpers() + moreHelpers;
        Harness h = new Harness(base.prep(), base.codeStart(), base.codeLines(), LambdaBench.source(imports, helpers, base.prep(), "", ""));
        return read(run.execute(java, imports, helpers, h.prep(), "", ""), h);
    }

    /** 결과 테이블을 꺼내고 나머지는 출력 텍스트로. 「준비 N줄」 은 코드 영역 줄로 바꾼다. */
    static Output read(LambdaBench.Result r, Harness h) {
        List<String> columns = new ArrayList<>();
        List<Row> rows = new ArrayList<>();
        StringBuilder text = new StringBuilder();
        for (LambdaBench.Event e : r.events()) {
            if (e.kind() == LambdaBench.Kind.TABLE && TABLE_TITLE.equals(e.title()) && columns.isEmpty()) {
                int errorAt = e.columns().indexOf(ERROR_COLUMN);
                for (int i = 0; i < e.columns().size(); i++) {
                    if (i != errorAt) {
                        columns.add(e.columns().get(i));
                    }
                }
                for (List<String> row : e.rows()) {
                    boolean error = errorAt >= 0 && errorAt < row.size() && !row.get(errorAt).isEmpty();
                    List<String> cells = new ArrayList<>();
                    for (int i = 0; i < row.size(); i++) {
                        if (i != errorAt) {
                            // 소스 실행은 지역 변수 이름 없이 컴파일돼 NullPointerException 메시지에 「<local7>」 처럼 나온다
                            cells.add(error ? codeLines(h.source().map(LOCAL_NAME.matcher(row.get(i)).replaceAll("변수")), h) : row.get(i));
                        }
                    }
                    rows.add(new Row(cells, error));
                }
                continue;
            }
            String line = switch (e.kind()) {
                case TABLE -> (e.title() == null ? "" : e.title() + " ") + e.columns() + " " + e.rows();
                case VALUE -> (e.title() == null ? "" : e.title() + " = ") + e.text();
                default -> e.text();
            };
            text.append(codeLines(line, h)).append('\n');
        }
        return new Output(columns, rows, text.toString(), r);
    }

    static String codeLines(String text, Harness h) {
        Matcher m = PART_LINE.matcher(text);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            int line = Integer.parseInt(m.group(1)) - h.codeStart() + 1;
            m.appendReplacement(out, line >= 1 && line <= h.codeLines() ? "코드 " + line + "줄" : "작업대 코드");
        }
        m.appendTail(out);
        return out.toString();
    }

    private static String helpers;

    static synchronized String helpers() {
        if (helpers == null) {
            try (InputStream in = TextNumBench.class.getResourceAsStream(HELPERS)) {
                if (in == null) {
                    throw new IllegalStateException("jar 안에 " + HELPERS + " 가 없습니다.");
                }
                helpers = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        }
        return helpers;
    }
}
