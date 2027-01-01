package local.bootservers.wordread;

import local.bootservers.lambda.LambdaBench;
import local.bootservers.wordread.WordReadExamples.Sample;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 「예제 찾기」 로그 · txt 읽기의 실행(IntelliJ 클래스 없음). 「예제 찾기」 람다 실행기(LambdaBench)로 돌린다.
 * 샘플 파일을 실행 폴더(임시)에 만들고 코드를 한 번 돌린 뒤, 출력과 새로 만든 파일의 내용을 텍스트로 낸다.
 * 코드는 USAGE 줄(「// 사용」) 위가 static 메서드 · 상수, 아래가 그것을 부르는 코드다. USAGE 줄이 없으면 모두 부르는 코드로 본다.
 */
public final class WordReadBench {

    static final String HELPERS = "/wordread/helpers.txt";
    static final String CLASS_NAME = "WordRead";
    static final String IMPORTS = """
            import java.io.*;
            import java.nio.charset.*;
            import java.nio.file.*;
            import java.util.regex.*;
            import java.util.zip.GZIPInputStream;
            import java.util.zip.GZIPOutputStream;
            """;
    /** 자바 문자열 리터럴 한도(UTF-8 65,535 바이트) 안에 들어가는 글자 수. */
    private static final int LITERAL_CHARS = 20_000;
    private static final Pattern USAGE = Pattern.compile("(?m)^[ \\t]*//[ \\t]*사용.*$");
    private static final Pattern LINE = Pattern.compile("(준비|작업대) (\\d+)줄");
    private static final Pattern WORD = Pattern.compile("[A-Z][A-Za-z0-9]*");
    /** 「클래스로 복사」 가 import 줄을 만들 때 아는 클래스. java.lang 은 import 가 필요 없다. */
    private static final List<String> KNOWN = List.of(
            "java.io.BufferedReader", "java.io.BufferedWriter", "java.io.File", "java.io.IOException", "java.io.InputStream",
            "java.io.InputStreamReader", "java.io.OutputStream", "java.io.OutputStreamWriter", "java.io.PrintWriter", "java.io.RandomAccessFile",
            "java.io.Reader", "java.io.StringReader", "java.io.UncheckedIOException", "java.io.Writer", "java.io.ByteArrayOutputStream",
            "java.math.BigDecimal", "java.math.RoundingMode",
            "java.nio.charset.Charset", "java.nio.charset.StandardCharsets",
            "java.nio.file.DirectoryStream", "java.nio.file.Files", "java.nio.file.NoSuchFileException", "java.nio.file.Path", "java.nio.file.Paths",
            "java.nio.file.StandardCopyOption", "java.nio.file.StandardOpenOption",
            "java.time.DayOfWeek", "java.time.Duration", "java.time.Instant", "java.time.LocalDate", "java.time.LocalDateTime", "java.time.LocalTime",
            "java.time.OffsetDateTime", "java.time.YearMonth", "java.time.ZoneId", "java.time.ZoneOffset", "java.time.ZonedDateTime",
            "java.time.format.DateTimeFormatter", "java.time.format.DateTimeFormatterBuilder", "java.time.format.DateTimeParseException",
            "java.time.temporal.ChronoField", "java.time.temporal.ChronoUnit", "java.time.temporal.TemporalAdjusters",
            "java.util.ArrayDeque", "java.util.ArrayList", "java.util.Arrays", "java.util.Collections", "java.util.Comparator", "java.util.Deque",
            "java.util.HashMap", "java.util.HashSet", "java.util.Iterator", "java.util.LinkedHashMap", "java.util.LinkedHashSet", "java.util.List",
            "java.util.Locale", "java.util.Map", "java.util.Objects", "java.util.Optional", "java.util.Properties", "java.util.Set",
            "java.util.TreeMap", "java.util.TreeSet", "java.util.regex.Matcher", "java.util.regex.Pattern",
            "java.util.stream.Collectors", "java.util.stream.Stream",
            "java.util.zip.GZIPInputStream", "java.util.zip.GZIPOutputStream");

    /** 돌린 결과. text 는 코드가 찍은 출력 · 만든 파일 · 오류. */
    public record Output(String text, LambdaBench.Result result) {
    }

    /** 코드를 메서드 부분과 부르는 부분으로 나눈 것. usageStart 는 부르는 부분 첫 줄이 코드에서 몇째 줄인지(1부터). */
    record Parts(String members, String usage, int usageStart) {
    }

    /** 엮은 것. prepStart · memberStart 는 부르는 부분 · 메서드 부분의 첫 줄이 준비 영역 · 파일 전체에서 몇째 줄인지. */
    record Harness(String helpers, String prep, Parts parts, int prepStart, int memberStart) {
    }

    private WordReadBench() {
    }

    static Parts parts(String code) {
        String text = code.replace("\r\n", "\n").replace('\r', '\n');
        if (!text.endsWith("\n")) {
            text += "\n";
        }
        Matcher m = USAGE.matcher(text);
        if (!m.find()) {
            return new Parts("", text, 1);
        }
        int next = text.indexOf('\n', m.start()) + 1;
        return new Parts(text.substring(0, m.start()), text.substring(next), lines(text.substring(0, next)) + 1);
    }

    private static int lines(String text) {
        return (int) text.chars().filter(c -> c == '\n').count();
    }

    /** 샘플 파일 이름 검사: 실행 폴더 밖으로 나가거나 겹치면 IllegalArgumentException(화면에 그대로 보일 메시지). */
    static void checkSamples(List<Sample> samples) {
        Set<String> names = new HashSet<>();
        for (Sample s : samples) {
            boolean outside;
            try {
                Path path = Path.of(s.name());
                outside = path.isAbsolute() || path.normalize().startsWith("..") || path.normalize().toString().isEmpty();
            } catch (InvalidPathException e) {
                outside = true;
            }
            if (outside || s.name().startsWith("/") || s.name().contains("\\")) {
                throw new IllegalArgumentException("샘플 파일은 실행 폴더 안 이름으로 씁니다: " + s.name());
            }
            if (!names.add(s.name())) {
                throw new IllegalArgumentException("샘플 파일 이름이 겹칩니다: " + s.name());
            }
        }
    }

    static Harness harness(String code, List<Sample> samples) {
        checkSamples(samples);
        Parts parts = parts(code);
        StringBuilder prep = new StringBuilder();
        for (Sample s : samples) {
            prep.append("moaFile(").append(literal(s.name())).append(", ").append(literal(s.charset()));
            for (int at = 0; at < s.text().length(); at += LITERAL_CHARS) {
                prep.append(",\n    ").append(literal(s.text().substring(at, Math.min(s.text().length(), at + LITERAL_CHARS))));
            }
            prep.append(");\n");
        }
        prep.append("try {\n");
        int prepStart = lines(prep.toString()) + 1;
        prep.append(parts.usage()).append("} finally {\n    moaCreated();\n}\n");
        String helpers = helpers() + parts.members();
        String source = LambdaBench.source(IMPORTS, helpers, prep.toString(), "", "").text();
        int memberStart = lines(source.substring(0, source.indexOf(helpers) + helpers().length())) + 1;
        return new Harness(helpers, prep.toString(), parts, prepStart, memberStart);
    }

    /** 실행기로 돌린다. 입력이 틀리면 IllegalArgumentException, java 를 못 띄우면 IOException. */
    public static Output run(LambdaBench.Run run, Path java, String code, List<Sample> samples) throws IOException {
        if (code.isBlank()) {
            throw new IllegalArgumentException("코드가 비었습니다.");
        }
        Harness h = harness(code, samples);
        LambdaBench.Result r = run.execute(java, IMPORTS, h.helpers(), h.prep(), "", "");
        StringBuilder out = new StringBuilder();
        for (LambdaBench.Event e : r.events()) {
            out.append(e.kind() == LambdaBench.Kind.ERROR ? codeLines(e.text(), h) : e.text()).append('\n');
        }
        return new Output(out.toString(), r);
    }

    /** 실행기가 붙인 「준비 N줄」 · 「작업대 N줄」 을 코드 영역 줄로 바꾼다. */
    static String codeLines(String text, Harness h) {
        Matcher m = LINE.matcher(text);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            int line = Integer.parseInt(m.group(2));
            boolean usage = m.group(1).equals("준비");
            int at = line - (usage ? h.prepStart() : h.memberStart());
            int count = lines(usage ? h.parts().usage() : h.parts().members());
            boolean inside = at >= 0 && at < count;
            m.appendReplacement(out, inside ? "코드 " + (at + (usage ? h.parts().usageStart() : 1)) + "줄" : "작업대 코드");
        }
        m.appendTail(out);
        return out.toString();
    }

    /** 그대로 파일로 저장해 실행할 수 있는 클래스. 코드에 나온 클래스만 import 한다. */
    public static String classText(String code) {
        return classText(CLASS_NAME, code);
    }

    static String classText(String className, String code) {
        Parts parts = parts(code);
        Set<String> used = new HashSet<>();
        Matcher m = WORD.matcher(code);
        while (m.find()) {
            used.add(m.group());
        }
        Set<String> imports = new TreeSet<>();
        for (String name : KNOWN) {
            if (used.contains(name.substring(name.lastIndexOf('.') + 1))) {
                imports.add(name);
            }
        }
        StringBuilder out = new StringBuilder();
        for (String name : imports) {
            out.append("import ").append(name).append(";\n");
        }
        out.append(imports.isEmpty() ? "" : "\n").append("public class ").append(className).append(" {\n\n");
        if (!parts.members().isBlank()) {
            out.append(indent(parts.members().strip(), 4)).append('\n');
        }
        out.append("    public static void main(String[] args) throws Exception {\n");
        out.append(indent(parts.usage().stripTrailing(), 8));
        return out.append("    }\n}\n").toString();
    }

    private static String indent(String text, int spaces) {
        StringBuilder out = new StringBuilder();
        for (String line : text.split("\n", -1)) {
            out.append(line.isBlank() ? "" : " ".repeat(spaces) + line).append('\n');
        }
        return out.toString();
    }

    /** 자바 문자열 리터럴. */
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

    private static String helpers;

    static synchronized String helpers() {
        if (helpers == null) {
            try (InputStream in = WordReadBench.class.getResourceAsStream(HELPERS)) {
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
