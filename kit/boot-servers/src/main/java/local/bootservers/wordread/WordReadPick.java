package local.bootservers.wordread;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;

/**
 * 「내 파일로 보기」 의 읽기와 자바 코드 만들기(IntelliJ 클래스 없음). read 와 code 는 같은 결과를 내야 한다(점검 WordReadBenchCheck).
 * 날짜 범위를 먼저 거르고(날짜 없는 줄은 바로 위 로그를 따라간다) 남은 줄에서 방식(Mode)대로 뽑는다.
 */
public final class WordReadPick {

    /** 한 번에 보여 주는 줄 수. 넘으면 거기서 멈춘다. */
    public static final int MAX_LINES = 5000;
    public static final String MS949 = "MS949";
    private static final int DETECT_LINES = 300;
    private static final int DETECT_COLUMNS = 80;
    private static final int DETECT_BYTES = 1 << 20;
    private static final String GAP = "--";
    /** 여러 단어 값을 한 줄에 붙일 때 쓰는 구분자. */
    private static final String JOIN = "\t";
    /** timeStart 가 이 값이면 줄의 첫 [ 바로 뒤에서 날짜를 읽는다(접속 로그). */
    static final int AFTER_BRACKET = -1;

    public enum Mode { LINES, VALUES, AROUND, SECTION, ENTRY }

    enum Kind { DATE_TIME, DATE, TIME }

    /** 아는 날짜 형식. length 는 글자 수. */
    public enum TimeFormat {
        DASH("yyyy-MM-dd HH:mm:ss", 19, Kind.DATE_TIME),
        ISO("yyyy-MM-dd'T'HH:mm:ss", 19, Kind.DATE_TIME),
        SLASH("yyyy/MM/dd HH:mm:ss", 19, Kind.DATE_TIME),
        DOT("yyyy.MM.dd HH:mm:ss", 19, Kind.DATE_TIME),
        COMPACT("yyyyMMdd HH:mm:ss", 17, Kind.DATE_TIME),
        DIGITS("yyyyMMddHHmmss", 14, Kind.DATE_TIME),
        ACCESS("dd/MMM/yyyy:HH:mm:ss", 20, Kind.DATE_TIME),
        TOMCAT("dd-MMM-yyyy HH:mm:ss", 20, Kind.DATE_TIME),
        DASH_DATE("yyyy-MM-dd", 10, Kind.DATE),
        SLASH_DATE("yyyy/MM/dd", 10, Kind.DATE),
        DOT_DATE("yyyy.MM.dd", 10, Kind.DATE),
        TIME("HH:mm:ss", 8, Kind.TIME);

        final String pattern;
        final int length;
        final Kind kind;
        final DateTimeFormatter formatter;

        TimeFormat(String pattern, int length, Kind kind) {
            this.pattern = pattern;
            this.length = length;
            this.kind = kind;
            this.formatter = DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH);
        }

        public String pattern() {
            return pattern;
        }

        LocalDateTime parse(String text) {
            try {
                return switch (kind) {
                    case DATE_TIME -> LocalDateTime.parse(text, formatter);
                    case DATE -> LocalDate.parse(text, formatter).atStartOfDay();
                    case TIME -> LocalDate.EPOCH.atTime(LocalTime.parse(text, formatter));
                };
            } catch (DateTimeParseException e) {
                return null;
            }
        }
    }

    /** 줄에서 날짜가 있는 자리. */
    public record TimeSpot(TimeFormat format, int start) {
        LocalDateTime of(String line) {
            int at = start == AFTER_BRACKET ? line.indexOf('[') + 1 : start;
            if (start == AFTER_BRACKET && at == 0 || line.length() < at + format.length) {
                return null;
            }
            return format.parse(line.substring(at, at + format.length));
        }
    }

    /**
     * 고른 조건. from 은 그 시각부터, to 는 그 시각 전까지(없으면 null). words 는 줄에 있어야 할 단어(all 이면 모두), not 은 없어야 할 단어.
     * keys · end 는 VALUES(end 가 null 이면 줄 끝까지), before · after 는 AROUND, start · finish 는 SECTION 에서만 본다.
     */
    public record Spec(Mode mode, String charset, TimeSpot spot, LocalDateTime from, LocalDateTime to, List<String> words, boolean all,
                       List<String> not, boolean ignoreCase, List<String> keys, String end, int before, int after, String start, String finish) {
        boolean ranged() {
            return from != null || to != null;
        }

        boolean dated() {
            return ranged() || mode == Mode.ENTRY;
        }

        /** 빠진 것이 있으면 화면에 그대로 보일 메시지로 IllegalArgumentException. */
        public void check() {
            if (dated() && spot == null) {
                throw new IllegalArgumentException("이 파일에서 아는 날짜 형식을 찾지 못했습니다. 날짜 범위와 「로그 한 건 통째로」 는 날짜가 있는 파일에서만 됩니다.");
            }
            if (from != null && to != null && !from.isBefore(to)) {
                throw new IllegalArgumentException("날짜 범위의 시작이 끝보다 늦거나 같습니다.");
            }
            if (mode == Mode.VALUES && keys.isEmpty()) {
                throw new IllegalArgumentException("값 앞에 있는 단어를 적으세요. 예: partNo=");
            }
            if (mode == Mode.VALUES && end != null && end.isEmpty()) {
                throw new IllegalArgumentException("값이 끝나는 단어를 적으세요.");
            }
            if (mode == Mode.AROUND && words.isEmpty()) {
                throw new IllegalArgumentException("찾을 단어를 적으세요. 그 줄의 앞뒤를 같이 읽습니다.");
            }
            if (mode == Mode.SECTION && (start.isEmpty() || finish.isEmpty())) {
                throw new IllegalArgumentException("구간의 시작 단어와 끝 단어를 적으세요. 예: 배치 시작 · 배치 종료");
            }
        }
    }

    /** 결과 한 줄. line 은 파일의 줄 번호(구분선은 0). */
    public record Hit(int line, String text) {
    }

    /** groups 는 묶음마다 나눈 것(LINES · VALUES · AROUND 는 묶음 하나). lines 는 읽은 줄 수, more 는 MAX_LINES 에서 멈췄는지. */
    public record Found(List<List<Hit>> groups, int lines, boolean more) {
        public int count() {
            int count = 0;
            for (List<Hit> group : groups) {
                for (Hit hit : group) {
                    count += hit.line() > 0 ? 1 : 0;
                }
            }
            return count;
        }

        /** numbered 면 줄 번호를 앞에 붙인다. 묶음 사이는 빈 줄. */
        public String text(boolean numbered) {
            StringBuilder out = new StringBuilder();
            for (List<Hit> group : groups) {
                if (out.length() > 0) {
                    out.append('\n');
                }
                for (Hit hit : group) {
                    out.append(numbered && hit.line() > 0 ? hit.line() + ": " : "").append(hit.text()).append('\n');
                }
            }
            return out.toString();
        }
    }

    private WordReadPick() {
    }

    /** 파일 앞부분이 UTF-8 이면 UTF-8, 아니면 MS949. */
    public static String charset(Path file) throws IOException {
        byte[] head;
        try (InputStream in = Files.newInputStream(file)) {
            head = in.readNBytes(DETECT_BYTES);
        }
        boolean utf8 = !StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(head), CharBuffer.allocate(head.length + 1), false).isError();
        return utf8 ? StandardCharsets.UTF_8.name() : MS949;
    }

    /** 앞쪽 줄에서 날짜가 가장 많이 나오는 형식과 자리. 없으면 null. 날짜 + 시각 형식이 있으면 날짜만 있는 형식보다 먼저 고른다. */
    public static TimeSpot detect(BufferedReader reader) throws IOException {
        List<String> lines = new ArrayList<>();
        String line;
        while (lines.size() < DETECT_LINES && (line = reader.readLine()) != null) {
            lines.add(line);
        }
        TimeSpot best = null;
        int bestCount = 0;
        for (TimeFormat format : TimeFormat.values()) {
            if (best != null && format.kind != Kind.DATE_TIME && best.format().kind != format.kind) {
                break;
            }
            for (int start = AFTER_BRACKET; start < DETECT_COLUMNS; start++) {
                TimeSpot spot = new TimeSpot(format, start);
                int count = 0;
                for (String l : lines) {
                    count += startsNumber(l, start) && spot.of(l) != null ? 1 : 0;
                }
                if (count > bestCount) {
                    best = spot;
                    bestCount = count;
                }
            }
        }
        return best;
    }

    /** 숫자가 시작되는 자리인지(긴 숫자의 중간을 날짜로 읽지 않게). */
    private static boolean startsNumber(String line, int start) {
        if (start == AFTER_BRACKET) {
            return true;
        }
        return start < line.length() && Character.isDigit(line.charAt(start)) && (start == 0 || !Character.isLetterOrDigit(line.charAt(start - 1)));
    }

    /**
     * 날짜 범위 입력: 「2026-12-24」 · 「2026-12-24 02:00」 · 「2026-12-24 02:00:30」, 시각만 있는 로그는 「02:00」. 비었으면 null.
     * 끝(end)을 날짜만 쓰면 그날 끝까지다.
     */
    public static LocalDateTime bound(String text, TimeSpot spot, boolean end) {
        String value = text.strip().replace('/', '-').replace('.', '-').replace('T', ' ');
        if (value.isEmpty()) {
            return null;
        }
        Kind kind = spot == null ? Kind.DATE_TIME : spot.format().kind;
        String[] parts = value.split("\\s+");
        try {
            if (kind == Kind.TIME) {
                if (parts.length != 1 || !parts[0].contains(":")) {
                    throw new IllegalArgumentException("이 로그에는 시각만 있습니다. 02:00 처럼 적으세요: " + text.strip());
                }
                return LocalDate.EPOCH.atTime(LocalTime.parse(parts[0]));
            }
            LocalDate date = LocalDate.parse(parts[0]);
            if (parts.length == 1) {
                return end ? date.plusDays(1).atStartOfDay() : date.atStartOfDay();
            }
            if (kind == Kind.DATE) {
                throw new IllegalArgumentException("이 파일에는 날짜만 있습니다. 2026-12-24 처럼 적으세요: " + text.strip());
            }
            if (parts.length == 2) {
                return date.atTime(LocalTime.parse(parts[1]));
            }
        } catch (DateTimeParseException e) {
            // 아래 메시지로 알린다
        }
        throw new IllegalArgumentException("날짜는 2026-12-24 나 2026-12-24 02:00 처럼 적으세요: " + text.strip());
    }

    /** 「 | 」 로 나눈 단어들. 앞뒤 공백은 뗀다. */
    public static List<String> words(String text) {
        List<String> out = new ArrayList<>();
        for (String part : text.split("\\|")) {
            if (!part.isBlank()) {
                out.add(part.strip());
            }
        }
        return out;
    }

    private static boolean has(Spec s, String text, String word) {
        return s.ignoreCase() ? text.toLowerCase(Locale.ROOT).contains(word.toLowerCase(Locale.ROOT)) : text.contains(word);
    }

    private static boolean matches(Spec s, String text) {
        for (String word : s.not()) {
            if (has(s, text, word)) {
                return false;
            }
        }
        boolean any = s.words().isEmpty();
        for (String word : s.words()) {
            boolean found = has(s, text, word);
            if (s.all() && !found) {
                return false;
            }
            any |= found;
        }
        return any;
    }

    public static BufferedReader open(Path file, String charset) throws IOException {
        return new BufferedReader(new InputStreamReader(Files.newInputStream(file), Charset.forName(charset)));
    }

    /** 조건대로 읽는다. cancelled 가 true 가 되면 그때까지 읽은 것을 준다. */
    public static Found read(BufferedReader reader, Spec s, BooleanSupplier cancelled) throws IOException {
        s.check();
        boolean grouped = s.mode() == Mode.SECTION || s.mode() == Mode.ENTRY;
        List<List<Hit>> groups = new ArrayList<>();
        List<Hit> group = new ArrayList<>();
        Deque<Hit> before = new ArrayDeque<>();
        boolean skipped = false;
        boolean open = false;
        boolean inRange = !s.dated();
        int left = 0;
        int total = 0;
        int no = 0;
        String line;
        while ((line = reader.readLine()) != null && !cancelled.getAsBoolean()) {
            no++;
            Hit hit = new Hit(no, line);
            LocalDateTime time = s.dated() ? s.spot().of(line) : null;
            if (time != null) {
                if (s.mode() == Mode.ENTRY) {
                    total += close(s, groups, group);
                    group = new ArrayList<>();
                }
                inRange = (s.from() == null || !time.isBefore(s.from())) && (s.to() == null || time.isBefore(s.to()));
            }
            if (total + group.size() >= MAX_LINES) {
                total += grouped ? close(s, groups, group) : 0;
                return new Found(grouped ? groups : List.of(group), no, true);
            }
            if (!inRange) {
                continue;
            }
            switch (s.mode()) {
                case LINES -> {
                    if (matches(s, line)) {
                        group.add(hit);
                    }
                }
                case VALUES -> {
                    if (matches(s, line)) {
                        for (String value : values(s, line)) {
                            group.add(new Hit(no, value));
                        }
                    }
                }
                case AROUND -> {
                    if (matches(s, line)) {
                        if (skipped && !group.isEmpty()) {
                            group.add(new Hit(0, GAP));
                        }
                        group.addAll(before);
                        before.clear();
                        group.add(hit);
                        left = s.after();
                        skipped = false;
                    } else if (left > 0) {
                        group.add(hit);
                        left--;
                    } else {
                        before.addLast(hit);
                        if (before.size() > s.before()) {
                            before.removeFirst();
                            skipped = true;
                        }
                    }
                }
                case SECTION -> {
                    if (open) {
                        group.add(hit);
                        if (has(s, line, s.finish())) {
                            total += close(s, groups, group);
                            group = new ArrayList<>();
                            open = false;
                        }
                    } else if (has(s, line, s.start())) {
                        group.add(hit);
                        open = true;
                    }
                }
                case ENTRY -> group.add(hit);
            }
        }
        if (grouped) {
            close(s, groups, group);
        }
        return new Found(grouped ? groups : List.of(group), no, false);
    }

    /** 묶음이 단어 조건에 맞으면 담고 줄 수를 돌려준다. */
    private static int close(Spec s, List<List<Hit>> groups, List<Hit> group) {
        StringBuilder text = new StringBuilder();
        for (Hit hit : group) {
            text.append(hit.text()).append('\n');
        }
        if (group.isEmpty() || !matches(s, text.toString())) {
            return 0;
        }
        groups.add(group);
        return group.size();
    }

    private static List<String> values(Spec s, String line) {
        List<String> out = new ArrayList<>();
        if (s.keys().size() == 1) {
            int at = find(s, line, s.keys().get(0), 0);
            while (at >= 0) {
                int start = at + s.keys().get(0).length();
                out.add(until(s, line, start));
                at = s.end() == null ? -1 : find(s, line, s.keys().get(0), start);
            }
            return out;
        }
        List<String> row = new ArrayList<>();
        boolean found = false;
        for (String key : s.keys()) {
            int at = find(s, line, key, 0);
            found |= at >= 0;
            row.add(at < 0 ? "" : until(s, line, at + key.length()));
        }
        if (found) {
            out.add(String.join(JOIN, row));
        }
        return out;
    }

    private static int find(Spec s, String line, String word, int from) {
        return s.ignoreCase() ? line.toLowerCase(Locale.ROOT).indexOf(word.toLowerCase(Locale.ROOT), from) : line.indexOf(word, from);
    }

    private static String until(Spec s, String line, int start) {
        int stop = s.end() == null ? -1 : find(s, line, s.end(), start);
        return (stop < 0 ? line.substring(start) : line.substring(start, stop)).trim();
    }

    /** 같은 조건으로 읽는 자바 코드(Java 8). path 는 코드에 적을 파일 경로. 고른 조건에 필요한 줄만 넣는다. */
    public static String code(Spec s, String path) {
        s.check();
        String type = s.spot() == null ? "" : switch (s.spot().format().kind) {
            case DATE_TIME -> "LocalDateTime";
            case DATE -> "LocalDate";
            case TIME -> "LocalTime";
        };
        boolean filtered = !s.words().isEmpty() || !s.not().isEmpty();
        boolean grouped = s.mode() == Mode.SECTION || s.mode() == Mode.ENTRY;
        StringBuilder out = new StringBuilder();
        out.append("static final Charset CHARSET = ").append(s.charset().equals(MS949) ? "Charset.forName(\"MS949\")" : "StandardCharsets.UTF_8").append(";\n");
        if (s.dated()) {
            timeCode(out, s.spot(), type);
        }
        if (filtered) {
            out.append("\n/** ").append(s.words().isEmpty() ? "빼는 단어가 없으면" : s.all() || s.words().size() == 1 ? "찾는 단어가 있으면" : "찾는 단어가 하나라도 있으면").append(" true. */\n");
            out.append("static boolean matches(String text) {\n    return ").append(condition(s)).append(";\n}\n");
        }
        if (s.mode() == Mode.VALUES && s.keys().size() > 1) {
            out.append("\n/** key 뒤의 값. key 가 없으면 null. */\nstatic String after(String line, String key) {\n");
            out.append("    int at = ").append(indexOf(s, "key", null)).append(";\n    if (at < 0) {\n        return null;\n    }\n");
            out.append("    int start = at + key.length();\n");
            if (s.end() == null) {
                out.append("    return line.substring(start).trim();\n}\n");
            } else {
                out.append("    int stop = ").append(indexOf(s, literal(s, s.end()), "start")).append(";\n");
                out.append("    return (stop < 0 ? line.substring(start) : line.substring(start, stop)).trim();\n}\n");
            }
        }
        StringBuilder params = new StringBuilder("Path path");
        StringBuilder args = new StringBuilder("path");
        if (s.from() != null) {
            params.append(", ").append(type).append(" from");
            args.append(", from");
        }
        if (s.to() != null) {
            params.append(", ").append(type).append(" to");
            args.append(", to");
        }
        out.append("\nstatic List<String> read(").append(params).append(") throws IOException {\n");
        out.append("    List<String> result = new ArrayList<>();\n");
        if (s.dated()) {
            out.append("    boolean inRange = false;\n");
        }
        out.append(switch (s.mode()) {
            case AROUND -> "    Deque<String> before = new ArrayDeque<>();\n    boolean skipped = false;\n    int left = 0;\n";
            case SECTION -> "    StringBuilder section = null;\n";
            case ENTRY -> "    StringBuilder entry = new StringBuilder();\n";
            default -> "";
        });
        out.append("    try (BufferedReader reader = new BufferedReader(new InputStreamReader(Files.newInputStream(path), CHARSET))) {\n");
        out.append("        String line;\n        while ((line = reader.readLine()) != null) {\n");
        if (s.dated()) {
            out.append("            ").append(type).append(" time = timeOf(line);\n            if (time != null) {\n");
            if (s.mode() == Mode.ENTRY) {
                addGroup(out, "                ", "entry", filtered, true);
                out.append("                entry.setLength(0);\n");
            }
            out.append("                inRange = ").append(range(s)).append(";\n            }\n");
            out.append("            if (!inRange) {\n                continue;\n            }\n");
        }
        lineCode(out, s, filtered);
        out.append("        }\n    }\n");
        if (s.mode() == Mode.ENTRY) {
            addGroup(out, "    ", "entry", filtered, true);
        } else if (s.mode() == Mode.SECTION) {
            out.append("    if (section != null").append(filtered ? " && matches(section.toString())" : "").append(") {\n        result.add(section.toString());\n    }\n");
        }
        out.append("    return result;\n}\n\n// 사용\n");
        out.append("Path path = Paths.get(").append(WordReadBench.literal(path.replace('\\', '/'))).append(");\n");
        if (s.from() != null) {
            out.append(type).append(" from = ").append(value(s.from(), s.spot())).append(";\n");
        }
        if (s.to() != null) {
            out.append(type).append(" to = ").append(value(s.to(), s.spot())).append(";\n");
        }
        String item = grouped ? "text" : s.mode() == Mode.VALUES ? "value" : "line";
        out.append("for (String ").append(item).append(" : read(").append(args).append(")) {\n    System.out.println(").append(item).append(");\n}\n");
        return out.toString();
    }

    private static void timeCode(StringBuilder out, TimeSpot spot, String type) {
        TimeFormat f = spot.format();
        out.append("static final DateTimeFormatter LOG_TIME = DateTimeFormatter.ofPattern(").append(WordReadBench.literal(f.pattern))
                .append(f.pattern.contains("MMM") ? ", Locale.ENGLISH" : "").append(");\n");
        out.append("static final int TIME_LENGTH = ").append(f.length).append(";\n");
        boolean fixed = spot.start() > 0;
        if (fixed) {
            out.append("static final int TIME_START = ").append(spot.start()).append(";\n");
        }
        out.append("\n/** 줄에 적힌 ").append(f.kind == Kind.DATE ? "날짜" : f.kind == Kind.TIME ? "시각" : "날짜 · 시각").append(". 없으면 null. */\n");
        out.append("static ").append(type).append(" timeOf(String line) {\n");
        String start = "0";
        if (spot.start() == AFTER_BRACKET) {
            out.append("    int start = line.indexOf('[') + 1;\n");
            start = "start";
        } else if (fixed) {
            start = "TIME_START";
        }
        String end = start.equals("0") ? "TIME_LENGTH" : start + " + TIME_LENGTH";
        out.append("    if (").append(spot.start() == AFTER_BRACKET ? "start == 0 || " : "").append("line.length() < ").append(end).append(") {\n        return null;\n    }\n");
        out.append("    try {\n        return ").append(type).append(".parse(line.substring(").append(start).append(", ").append(end).append("), LOG_TIME);\n");
        out.append("    } catch (DateTimeParseException e) {\n        return null;\n    }\n}\n");
    }

    private static void lineCode(StringBuilder out, Spec s, boolean filtered) {
        String in = "            ";
        switch (s.mode()) {
            case LINES -> {
                if (filtered) {
                    out.append(in).append("if (matches(line)) {\n").append(in).append("    result.add(line);\n").append(in).append("}\n");
                } else {
                    out.append(in).append("result.add(line);\n");
                }
            }
            case VALUES -> {
                if (filtered) {
                    out.append(in).append("if (!matches(line)) {\n").append(in).append("    continue;\n").append(in).append("}\n");
                }
                valueCode(out, s, in);
            }
            case AROUND -> out.append("""
                                if (matches(line)) {
                                    if (skipped && !result.isEmpty()) {
                                        result.add("%s");
                                    }
                                    result.addAll(before);
                                    before.clear();
                                    result.add(line);
                                    left = %d;
                                    skipped = false;
                                } else if (left > 0) {
                                    result.add(line);
                                    left--;
                                } else {
                                    before.addLast(line);
                                    if (before.size() > %d) {
                                        before.removeFirst();
                                        skipped = true;
                                    }
                                }
                    """.formatted(GAP, s.after(), s.before()));
            case SECTION -> {
                out.append(in).append("if (section != null) {\n");
                out.append(in).append("    section.append(line).append('\\n');\n");
                out.append(in).append("    if (").append(contains(s, "line", s.finish())).append(") {\n");
                addGroup(out, in + "        ", "section", filtered, false);
                out.append(in).append("        section = null;\n").append(in).append("    }\n");
                out.append(in).append("} else if (").append(contains(s, "line", s.start())).append(") {\n");
                out.append(in).append("    section = new StringBuilder(line).append('\\n');\n").append(in).append("}\n");
            }
            case ENTRY -> out.append(in).append("entry.append(line).append('\\n');\n");
        }
    }

    private static void valueCode(StringBuilder out, Spec s, String in) {
        if (s.keys().size() > 1) {
            List<String> keys = new ArrayList<>();
            for (String key : s.keys()) {
                keys.add(literal(s, key));
            }
            out.append(in).append("List<String> values = new ArrayList<>();\n").append(in).append("boolean found = false;\n");
            out.append(in).append("for (String key : Arrays.asList(").append(String.join(", ", keys)).append(")) {\n");
            out.append(in).append("    String value = after(line, key);\n").append(in).append("    found |= value != null;\n");
            out.append(in).append("    values.add(value == null ? \"\" : value);\n").append(in).append("}\n");
            out.append(in).append("if (found) {\n").append(in).append("    result.add(String.join(\"\\t\", values));\n").append(in).append("}\n");
            return;
        }
        String key = literal(s, s.keys().get(0));
        out.append(in).append("String key = ").append(key).append(";\n");
        out.append(in).append("int at = ").append(indexOf(s, "key", null)).append(";\n");
        if (s.end() == null) {
            out.append(in).append("if (at >= 0) {\n").append(in).append("    result.add(line.substring(at + key.length()).trim());\n").append(in).append("}\n");
            return;
        }
        out.append(in).append("while (at >= 0) {\n").append(in).append("    int start = at + key.length();\n");
        out.append(in).append("    int stop = ").append(indexOf(s, literal(s, s.end()), "start")).append(";\n");
        out.append(in).append("    result.add((stop < 0 ? line.substring(start) : line.substring(start, stop)).trim());\n");
        out.append(in).append("    at = ").append(indexOf(s, "key", "start")).append(";\n").append(in).append("}\n");
    }

    private static void addGroup(StringBuilder out, String in, String name, boolean filtered, boolean maybeEmpty) {
        String condition = (maybeEmpty ? name + ".length() > 0" : "") + (maybeEmpty && filtered ? " && " : "") + (filtered ? "matches(" + name + ".toString())" : "");
        if (condition.isEmpty()) {
            out.append(in).append("result.add(").append(name).append(".toString());\n");
        } else {
            out.append(in).append("if (").append(condition).append(") {\n").append(in).append("    result.add(").append(name).append(".toString());\n").append(in).append("}\n");
        }
    }

    private static String range(Spec s) {
        List<String> parts = new ArrayList<>();
        if (s.from() != null) {
            parts.add("!time.isBefore(from)");
        }
        if (s.to() != null) {
            parts.add("time.isBefore(to)");
        }
        return parts.isEmpty() ? "true" : String.join(" && ", parts);
    }

    private static String condition(Spec s) {
        List<String> parts = new ArrayList<>();
        List<String> words = new ArrayList<>();
        for (String word : s.words()) {
            words.add(contains(s, "text", word));
        }
        if (!words.isEmpty()) {
            boolean or = !s.all() && words.size() > 1;
            String joined = String.join(or ? " || " : " && ", words);
            parts.add(or && !s.not().isEmpty() ? "(" + joined + ")" : joined);
        }
        for (String word : s.not()) {
            parts.add("!" + contains(s, "text", word));
        }
        return String.join("\n            && ", parts);
    }

    private static String contains(Spec s, String name, String word) {
        return name + (s.ignoreCase() ? ".toLowerCase(Locale.ROOT)" : "") + ".contains(" + literal(s, word) + ")";
    }

    private static String indexOf(Spec s, String word, String from) {
        return "line" + (s.ignoreCase() ? ".toLowerCase(Locale.ROOT)" : "") + ".indexOf(" + word + (from == null ? "" : ", " + from) + ")";
    }

    /** 대소문자를 무시하면 줄을 소문자로 바꿔 찾으므로 단어도 소문자로 적는다. */
    private static String literal(Spec s, String word) {
        return WordReadBench.literal(s.ignoreCase() ? word.toLowerCase(Locale.ROOT) : word);
    }

    private static String value(LocalDateTime time, TimeSpot spot) {
        String date = time.getYear() + ", " + time.getMonthValue() + ", " + time.getDayOfMonth();
        String clock = time.getHour() + ", " + time.getMinute() + (time.getSecond() == 0 ? "" : ", " + time.getSecond());
        return switch (spot.format().kind) {
            case DATE_TIME -> "LocalDateTime.of(" + date + ", " + clock + ")";
            case DATE -> "LocalDate.of(" + date + ")";
            case TIME -> "LocalTime.of(" + clock + ")";
        };
    }
}
