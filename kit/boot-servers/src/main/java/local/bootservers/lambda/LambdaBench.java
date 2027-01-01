package local.bootservers.lambda;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * 「예제 찾기」 람다의 실행(IntelliJ 클래스 없음). 준비 · 람다 · for 문 세 칸을 한 파일(CLASS_NAME.java)의 main 으로 엮어
 * JDK 의 소스 실행(java 파일.java)으로 돌린다. 준비 칸의 변수 · record 는 두 칸이 같이 쓰고, 두 칸은 따로 블록이라 같은 이름을 다시 써도 된다.
 * 실행기 도우미(HELPERS)의 show() 는 한 줄에 사건 하나를 MARK + JSON 으로 내보내고, MARK 없는 줄은 코드 · javac 가 직접 쓴 글로 본다.
 * 한 번 실행은 TIMEOUT_MS 안에 끝나야 하고, 출력이 OUTPUT_LIMIT 글자를 넘으면 그 자리에서 멈춘다. 임시 폴더는 끝나면 지운다.
 */
public final class LambdaBench {

    static final String CLASS_NAME = "MoaLambda";
    static final String SOURCE_FILE = CLASS_NAME + ".java";
    static final String HELPERS = "/lambdabench/helpers.txt";
    static final String MARK = "\u001eLMB ";
    /** 소스 실행은 javac 를 먼저 돌리므로 Node 보다 넉넉히 준다. */
    public static final long TIMEOUT_MS = 15000;
    static final int OUTPUT_LIMIT = 2_000_000;
    /** 람다 · Stream.toList · record 가 다 있는 판. */
    public static final int MIN_FEATURE = 17;
    private static final String TEMP_PREFIX = "moa-lambdabench";
    private static final long DRAIN_MS = 1000;
    private static final int READ_CHUNK = 8192;
    /** 사용자 환경의 JVM 옵션(에이전트 · 디버거 · 메모리)이 작업대 실행에 섞이지 않게 뺀다. */
    private static final List<String> JVM_ENV = List.of("JAVA_TOOL_OPTIONS", "_JAVA_OPTIONS", "JDK_JAVA_OPTIONS");
    /** JDK 17 은 file.encoding 으로 소스 · 출력 글자를, 18 이상은 stdout.encoding 으로 출력 글자를 정한다. 둘 다 준다. */
    private static final List<String> JVM_OPTIONS = List.of("-Dfile.encoding=UTF-8", "-Dsun.stdout.encoding=UTF-8",
            "-Dsun.stderr.encoding=UTF-8", "-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8",
            "-XX:+UseSerialGC", "-XX:TieredStopAtLevel=1", "-Xshare:auto", "-Xmx512m");
    private static final Pattern LINE_REF = Pattern.compile(Pattern.quote(SOURCE_FILE) + ":(\\d+)");
    private static final String IMPORTS = """
            import java.math.*;
            import java.time.*;
            import java.time.format.*;
            import java.time.temporal.*;
            import java.util.*;
            import java.util.function.*;
            import java.util.stream.*;
            """;

    /** 칸. 이름은 출력 줄 번호 앞에 붙는다. */
    public enum Part {
        PREP("준비"), LAMBDA("람다"), LOOP("for 문");

        final String label;

        Part(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public enum Kind { TABLE, VALUE, TEXT, ERROR }

    /** 사건 하나. TABLE 은 title · columns · rows · more(보이지 않은 줄 수), 나머지는 text. part 는 그 사건이 나온 칸(컴파일 오류는 null). */
    public record Event(Part part, Kind kind, String title, String text, List<String> columns, List<List<String>> rows, int more) {
        static Event text(Part part, Kind kind, String text) {
            return new Event(part, kind, null, text, List.of(), List.of(), 0);
        }

        /** 두 칸 결과 견주기용: 칸 이름은 빼고 모양만. */
        String shape() {
            return kind + "|" + title + "|" + text + "|" + columns + "|" + rows + "|" + more;
        }
    }

    /**
     * 실행 결과. exitCode 는 끊었으면 -1. compiled 는 준비 칸까지 들어갔는지(아니면 javac 오류).
     * same 은 람다 · for 문 두 칸이 모두 있고 오류 없이 같은 결과를 냈으면 TRUE, 다르면 FALSE, 견줄 수 없으면 null.
     */
    public record Result(List<Event> events, int exitCode, boolean compiled, boolean timedOut, boolean truncated, boolean cancelled,
                         long elapsedMs, Boolean same) {
        public boolean failed() {
            if (exitCode != 0 || !compiled || timedOut || truncated) {
                return true;
            }
            for (Event e : events) {
                if (e.kind() == Kind.ERROR) {
                    return true;
                }
            }
            return false;
        }
    }

    /** 세 칸 글을 한 파일로 엮은 결과. starts 는 칸마다 파일 안 첫 줄 번호(1부터), 빈 칸은 없다. */
    public record Source(String text, Map<Part, Integer> starts, Map<Part, Integer> lengths) {
        /** 파일 줄 번호를 「람다 3줄」 처럼 칸 기준으로. 어느 칸에도 없으면(도우미 · 틀) 「작업대 N줄」. */
        String where(int line) {
            for (Map.Entry<Part, Integer> e : starts.entrySet()) {
                int first = e.getValue();
                if (line >= first && line < first + lengths.get(e.getKey())) {
                    return e.getKey().label + " " + (line - first + 1) + "줄";
                }
            }
            return "작업대 " + line + "줄";
        }

        /** 글 안의 「MoaLambda.java:N」 을 칸 기준 줄로 바꾼다. */
        public String map(String text) {
            Matcher m = LINE_REF.matcher(text);
            StringBuilder out = new StringBuilder();
            while (m.find()) {
                m.appendReplacement(out, Matcher.quoteReplacement(where(Integer.parseInt(m.group(1)))));
            }
            m.appendTail(out);
            return out.toString();
        }
    }

    /** 실행 하나. 다른 스레드에서 stop() 으로 끊을 수 있다. */
    public static final class Run {
        private volatile Process process;
        private volatile boolean stopped;

        public void stop() {
            stopped = true;
            kill();
        }

        private void kill() {
            Process p = process;
            if (p != null) {
                for (ProcessHandle child : p.descendants().toList()) {
                    child.destroyForcibly();
                }
                p.destroyForcibly();
            }
        }

        /** java 실행 파일로 세 칸을 돌린다. 임시 파일을 못 쓰거나 java 를 못 띄우면 IOException. */
        public Result execute(Path java, String prep, String lambda, String loop) throws IOException {
            return execute(java, "", "", prep, lambda, loop);
        }

        /** imports · extraHelpers 는 기본 import · 도우미 뒤에 덧붙인다(다른 작업대가 같은 실행기를 쓸 때). */
        public Result execute(Path java, String imports, String extraHelpers, String prep, String lambda, String loop) throws IOException {
            long start = System.nanoTime();
            Source source = source(imports, extraHelpers, prep, lambda, loop);
            List<String> lines = new ArrayList<>();
            boolean[] truncated = {false};
            Path dir = Files.createTempDirectory(TEMP_PREFIX);
            try {
                Files.writeString(dir.resolve(SOURCE_FILE), source.text(), StandardCharsets.UTF_8);
                ProcessBuilder builder = new ProcessBuilder(command(java)).directory(dir.toFile()).redirectErrorStream(true);
                for (String name : JVM_ENV) {
                    builder.environment().remove(name);
                }
                if (stopped) {
                    return new Result(List.of(), -1, false, false, false, true, 0, null);
                }
                Process p = builder.start();
                process = p;
                if (stopped) {
                    kill();
                }
                Thread reader;
                try {
                    p.getOutputStream().close();
                    reader = new Thread(() -> read(p.getInputStream(), lines, truncated, this::kill), "Moa 람다 작업대 출력");
                    reader.setDaemon(true);
                    reader.start();
                } catch (IOException | RuntimeException e) {
                    kill();
                    throw e;
                }
                boolean finished;
                try {
                    finished = p.waitFor(TIMEOUT_MS, TimeUnit.MILLISECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    finished = false;
                }
                if (!finished) {
                    kill();
                    // 윈도우는 끝나지 않은 프로세스의 작업 폴더를 지우지 못한다
                    try {
                        p.waitFor(DRAIN_MS, TimeUnit.MILLISECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }
                try {
                    reader.join(DRAIN_MS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                boolean ended = finished && !stopped && !truncated[0];
                List<String> copy;
                synchronized (lines) {
                    copy = List.copyOf(lines);
                }
                return result(source, copy, ended ? p.exitValue() : -1, !finished && !stopped && !truncated[0], truncated[0], stopped,
                        (System.nanoTime() - start) / 1_000_000, !lambda.isBlank() && !loop.isBlank());
            } finally {
                deleteQuietly(dir);
            }
        }
    }

    private LambdaBench() {
    }

    static List<String> command(Path java) {
        List<String> command = new ArrayList<>();
        command.add(java.toString());
        command.addAll(JVM_OPTIONS);
        command.add(SOURCE_FILE);
        return command;
    }

    /** JDK 폴더 안 java 실행 파일(윈도우는 java.exe). 없으면 null. */
    public static Path javaIn(Path home, boolean windows) {
        Path java = home.resolve("bin").resolve(windows ? "java.exe" : "java");
        return Files.isRegularFile(java) ? java : null;
    }

    /**
     * 세 칸을 한 파일로 엮는다. 칸 글은 들여쓰지 않고 그대로 넣어 javac 오류의 ^ 표시가 제자리에 오게 한다.
     * 람다 · for 문 칸은 따로 try 블록이라 한 칸에서 예외가 나도 다른 칸은 돈다. 준비 칸에서 난 예외는 바깥 try 가 잡는다.
     */
    public static Source source(String prep, String lambda, String loop) {
        return source("", "", prep, lambda, loop);
    }

    public static Source source(String imports, String extraHelpers, String prep, String lambda, String loop) {
        StringBuilder out = new StringBuilder(IMPORTS).append(imports);
        out.append("\npublic class ").append(CLASS_NAME).append(" {\n");
        out.append("    public static void main(String[] moaArgs) throws Exception {\n");
        out.append("        try {\n");
        Map<Part, Integer> starts = new java.util.LinkedHashMap<>();
        Map<Part, Integer> lengths = new java.util.LinkedHashMap<>();
        out.append("        moaSection(\"").append(Part.PREP.name()).append("\");\n");
        append(out, Part.PREP, prep, starts, lengths);
        for (Part part : List.of(Part.LAMBDA, Part.LOOP)) {
            String body = part == Part.LAMBDA ? lambda : loop;
            if (body.isBlank()) {
                continue;
            }
            out.append("        moaSection(\"").append(part.name()).append("\");\n");
            out.append("        try {\n");
            append(out, part, body, starts, lengths);
            out.append("        } catch (Throwable moaError) {\n            moaError(moaError);\n        }\n");
        }
        out.append("        } catch (Throwable moaError) {\n            moaError(moaError);\n        }\n");
        out.append("        System.out.flush();\n    }\n\n");
        out.append(helpers()).append(extraHelpers).append("}\n");
        return new Source(out.toString(), starts, lengths);
    }

    private static void append(StringBuilder out, Part part, String body, Map<Part, Integer> starts, Map<Part, Integer> lengths) {
        if (body.isBlank()) {
            return;
        }
        String text = body.replace("\r\n", "\n").replace('\r', '\n');
        if (!text.endsWith("\n")) {
            text += "\n";
        }
        starts.put(part, (int) out.chars().filter(c -> c == '\n').count() + 1);
        lengths.put(part, (int) text.chars().filter(c -> c == '\n').count());
        out.append(text);
    }

    private static String helpers;

    static synchronized String helpers() {
        if (helpers == null) {
            try (InputStream in = LambdaBench.class.getResourceAsStream(HELPERS)) {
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

    /** 줄바꿈 없이 길게 쓰는 코드도 OUTPUT_LIMIT 를 넘기 전에 끊도록 조각으로 읽는다. */
    private static void read(InputStream in, List<String> lines, boolean[] truncated, Runnable kill) {
        long total = 0;
        char[] buffer = new char[READ_CHUNK];
        StringBuilder line = new StringBuilder();
        boolean afterCr = false;
        try (Reader r = new InputStreamReader(in, StandardCharsets.UTF_8)) {
            int count;
            while ((count = r.read(buffer)) > 0) {
                total += count;
                if (total > OUTPUT_LIMIT) {
                    truncated[0] = true;
                    kill.run();
                    return;
                }
                for (int i = 0; i < count; i++) {
                    char ch = buffer[i];
                    if (ch == '\n' && afterCr) {
                        afterCr = false;
                        continue;
                    }
                    afterCr = ch == '\r';
                    if (ch == '\n' || ch == '\r') {
                        synchronized (lines) {
                            lines.add(line.toString());
                        }
                        line.setLength(0);
                    } else {
                        line.append(ch);
                    }
                }
            }
            if (!line.isEmpty()) {
                synchronized (lines) {
                    lines.add(line.toString());
                }
            }
        } catch (IOException ignored) {
            // 끊은 프로세스의 출력은 중간에 닫힌다. 그때까지 읽은 줄만 보인다.
        }
    }

    /**
     * 출력 줄을 사건으로 나눈다. 첫 칸 표시(준비) 앞의 글은 javac 가 쓴 것이라 컴파일 오류로 본다.
     * compare 가 true 면 람다 · for 문 두 칸의 사건을 견준다.
     */
    static Result result(Source source, List<String> lines, int exitCode, boolean timedOut, boolean truncated, boolean cancelled,
                         long elapsedMs, boolean compare) {
        List<Event> events = new ArrayList<>();
        Part part = null;
        boolean compiled = false;
        for (String line : lines) {
            int mark = line.indexOf(MARK);
            if (mark > 0) {
                // 코드가 줄을 끝내지 않고(print) 남긴 글 뒤에 show 가 붙은 줄: 앞 글과 사건을 나눈다
                events.add(Event.text(part, part == null ? Kind.ERROR : Kind.TEXT, source.map(line.substring(0, mark))));
                line = line.substring(mark);
            }
            if (!line.startsWith(MARK)) {
                events.add(Event.text(part, part == null ? Kind.ERROR : Kind.TEXT, source.map(line)));
                continue;
            }
            Event e = parse(part, line.substring(MARK.length()), source);
            if (e == null) {
                continue;
            }
            if (e.kind() == null) {
                part = Part.valueOf(e.text());
                compiled = true;
                continue;
            }
            events.add(e);
        }
        if (compiled) {
            // 컴파일이 됐으면 첫 칸 앞 글은 javac 경고(-Xlint)라 오류로 치지 않는다
            for (int i = 0; i < events.size(); i++) {
                Event e = events.get(i);
                if (e.part() == null && e.kind() == Kind.ERROR) {
                    events.set(i, Event.text(null, Kind.TEXT, e.text()));
                }
            }
        }
        Boolean same = null;
        if (compare && compiled && exitCode == 0 && !timedOut && !truncated && !cancelled) {
            same = shapes(events, Part.LAMBDA).equals(shapes(events, Part.LOOP)) && !hasError(events);
        }
        return new Result(List.copyOf(events), exitCode, compiled, timedOut, truncated, cancelled, elapsedMs, same);
    }

    private static boolean hasError(List<Event> events) {
        for (Event e : events) {
            if (e.kind() == Kind.ERROR) {
                return true;
            }
        }
        return false;
    }

    static List<String> shapes(List<Event> events, Part part) {
        List<String> out = new ArrayList<>();
        for (Event e : events) {
            if (e.part() == part) {
                out.add(e.shape());
            }
        }
        return out;
    }

    /** MARK 뒤 JSON 하나. 칸 표시는 kind 가 null 이고 text 가 칸 이름인 사건으로 돌려준다. 깨졌으면 글 그대로. */
    static Event parse(Part part, String json, Source source) {
        try {
            JsonObject o = JsonParser.parseString(json).getAsJsonObject();
            String kind = o.get("kind").getAsString();
            String title = o.has("title") && !o.get("title").isJsonNull() ? o.get("title").getAsString() : null;
            String text = o.has("text") && !o.get("text").isJsonNull() ? o.get("text").getAsString() : "";
            switch (kind) {
                case "section":
                    return new Event(null, null, null, text, List.of(), List.of(), 0);
                case "error":
                    return new Event(part, Kind.ERROR, null, source.map(text), List.of(), List.of(), 0);
                case "value":
                    return new Event(part, Kind.VALUE, title, text, List.of(), List.of(), 0);
                case "table":
                    List<String> columns = strings(o.getAsJsonArray("columns"));
                    List<List<String>> rows = new ArrayList<>();
                    for (JsonElement row : o.getAsJsonArray("rows")) {
                        rows.add(strings(row.getAsJsonArray()));
                    }
                    return new Event(part, Kind.TABLE, title, "", columns, rows, o.has("more") ? o.get("more").getAsInt() : 0);
                default:
                    return Event.text(part, Kind.TEXT, json);
            }
        } catch (RuntimeException e) {
            return Event.text(part, Kind.TEXT, json);
        }
    }

    private static List<String> strings(JsonArray array) {
        List<String> out = new ArrayList<>(array.size());
        for (JsonElement e : array) {
            out.add(e.isJsonNull() ? "" : e.getAsString());
        }
        return out;
    }

    /** 판 글(「17.0.9」 · 「21」 · 「1.8.0_402」)의 큰 번호. 읽지 못하면 0. */
    public static int feature(String version) {
        if (version == null) {
            return 0;
        }
        Matcher m = Pattern.compile("(\\d+)(?:\\.(\\d+))?").matcher(version);
        if (!m.find()) {
            return 0;
        }
        int first = Integer.parseInt(m.group(1));
        return first == 1 && m.group(2) != null ? Integer.parseInt(m.group(2)) : first;
    }

    private static void deleteQuietly(Path dir) {
        try (Stream<Path> walk = Files.walk(dir)) {
            for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(p);
            }
        } catch (IOException ignored) {
            // 임시 폴더 지우기 실패는 결과에 영향이 없다. OS 가 나중에 치운다.
        }
    }
}
