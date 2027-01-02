package local.bootservers.canvas;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 캔버스 작업대 예제. 예제 파일에는 예제마다 다른 부분만 있고, 여기서 앞 · 뒤 공통 코드와 쓰인 도우미 함수를 붙여
 * 혼자 도는 JavaScript 로 만든다. IntelliJ 클래스를 쓰지 않는다.
 */
public final class CanvasExamples {

    private static final String DIR = "/canvasbench/";
    private static final String INDEX = "index.txt";
    private static final String HELPERS = "helpers.js";
    private static final String GROUP = "## ";
    private static final String TITLE = "### ";
    private static final String CODE = "---";
    private static final String RANGE = "@range ";
    private static final String TEXT = "@text ";
    /** 공통 코드를 붙이지 않는 예제. */
    private static final String RAW = "@raw";
    /** 예제 글에 이 낱말이 있으면 개발자가 부르는 이런 말로도 찾아진다. */
    private static final Map<String, String> ALSO = Map.ofEntries(Map.entry("끌", "드래그 앤 드롭 drag drop"), Map.entry("확대", "줌 zoom pan"),
            Map.entry("되돌리기", "undo redo"), Map.entry("입체", "3d isometric 아이소메트릭 iso"), Map.entry("충돌", "collision hit"), Map.entry("겹침", "충돌 collision hit"),
            Map.entry("흐름", "플로우 flow"), Map.entry("순서도", "플로우차트 flowchart"), Map.entry("그래프", "차트 chart"), Map.entry("길 찾기", "a* astar pathfinding"),
            Map.entry("간트", "gantt"), Map.entry("상세 창", "모달 팝업 modal popup"), Map.entry("풍선", "툴팁 tooltip hover"), Map.entry("열지도", "히트맵 heatmap"),
            Map.entry("넓이로", "트리맵 treemap"), Map.entry("흐름의 굵기", "생키 sankey"), Map.entry("두 값의 관계", "산점도 scatter"), Map.entry("깔때기", "퍼널 funnel"),
            Map.entry("폭포", "워터폴 waterfall"), Map.entry("스윔레인", "swimlane 공정 흐름도 프로세스"), Map.entry("웨이퍼", "wafer 반도체 다이 빈 맵"));
    private static final String CANVAS_LINE = "const canvas = document.getElementById('canvas');\n";
    private static final Pattern HELPER = Pattern.compile("(?m)^//# (\\w+)(?: (.*))?\n");
    private static final Pattern OPTION_LINE = Pattern.compile("^const option = \\{.*};\n");
    /** start(canvas) 로 감싼 코드의 첫 줄. */
    static final String START_NOTE = "// 캔버스에 그리기를 시작한다. 돌려준 함수를 부르면 멈춘다.";
    static final String NUMBER = "-?(?:\\d+(?:\\.\\d*)?|\\.\\d+)";
    private static final Set<String> HTML_FILES = Set.of("html", "htm", "jsp", "jspf", "php");
    private static final Set<String> REACT_FILES = Set.of("jsx", "tsx");
    private static final String VUE_FILE = "vue";
    private static final String CANVAS_STYLE = "flex: 1; min-height: 0; width: 100%; touch-action: none";

    /** 슬라이더(min 이 있음) 또는 글 입력(min 이 null). */
    public record Knob(String key, Double min, Double max, Double step, String label) {
        public boolean isRange() {
            return min != null;
        }
    }

    public record Example(String group, String title, String description, List<Knob> knobs, String code) {
        @Override
        public String toString() {
            return title;
        }
    }

    private record Helper(String code, List<String> needs) {
    }

    private CanvasExamples() {
    }

    /** jar 의 예제를 모두 읽는다. 모양이 틀리면 IOException. */
    public static List<Example> load() throws IOException {
        Map<String, Helper> helpers = helpers(read(HELPERS));
        List<Example> out = new ArrayList<>();
        for (String file : read(INDEX).split("\n")) {
            if (!file.isBlank()) {
                out.addAll(parse(read(file.strip()), helpers, file.strip()));
            }
        }
        return out;
    }

    private static String read(String name) throws IOException {
        try (InputStream in = CanvasExamples.class.getResourceAsStream(DIR + name)) {
            if (in == null) {
                throw new IOException("캔버스 예제 파일이 없습니다: " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        }
    }

    private static Map<String, Helper> helpers(String text) {
        Map<String, Helper> out = new LinkedHashMap<>();
        Matcher m = HELPER.matcher(text);
        boolean more = m.find();
        while (more) {
            String name = m.group(1);
            List<String> needs = m.group(2) == null ? List.of() : List.of(m.group(2).split(" "));
            int from = m.end();
            more = m.find();
            out.put(name, new Helper(text.substring(from, more ? m.start() : text.length()).strip() + "\n", needs));
        }
        return out;
    }

    private static List<Example> parse(String text, Map<String, Helper> helpers, String file) throws IOException {
        List<Example> out = new ArrayList<>();
        String group = "";
        String[] lines = text.split("\n", -1);
        int i = 0;
        while (i < lines.length) {
            if (lines[i].startsWith(GROUP)) {
                group = lines[i].substring(GROUP.length()).strip();
            }
            if (!lines[i].startsWith(TITLE)) {
                i++;
                continue;
            }
            String title = lines[i++].substring(TITLE.length()).strip();
            StringBuilder about = new StringBuilder();
            List<Knob> knobs = new ArrayList<>();
            boolean raw = false;
            while (i < lines.length && !lines[i].equals(CODE)) {
                String line = lines[i++].strip();
                if (line.startsWith(RANGE)) {
                    String[] p = line.substring(RANGE.length()).split(" ", 5);
                    knobs.add(new Knob(p[0], Double.valueOf(p[1]), Double.valueOf(p[2]), Double.valueOf(p[3]), p[4]));
                } else if (line.startsWith(TEXT)) {
                    String[] p = line.substring(TEXT.length()).split(" ", 2);
                    knobs.add(new Knob(p[0], null, null, null, p[1]));
                } else if (line.equals(RAW)) {
                    raw = true;
                } else if (!line.isEmpty()) {
                    about.append(about.isEmpty() ? "" : " ").append(line);
                }
            }
            StringBuilder body = new StringBuilder();
            i++;
            while (i < lines.length && !lines[i].startsWith(TITLE) && !lines[i].startsWith(GROUP)) {
                body.append(lines[i++]).append('\n');
            }
            if (group.isEmpty() || about.isEmpty() || body.toString().isBlank()) {
                throw new IOException(file + " 의 「" + title + "」 예제 모양이 틀립니다");
            }
            String code = body.toString().strip() + "\n";
            out.add(new Example(group, title, about.toString(), List.copyOf(knobs), raw ? code : assemble(code, helpers)));
        }
        return out;
    }

    /** 첫 줄의 option, 공통 머리, 쓰인 도우미, 예제, 공통 꼬리 순서. */
    private static String assemble(String body, Map<String, Helper> helpers) {
        Matcher option = OPTION_LINE.matcher(body);
        boolean hasOption = option.find();
        String first = hasOption ? option.group() + "\n" : "";
        String rest = hasOption ? body.substring(option.end()).strip() + "\n" : body;
        StringBuilder out = new StringBuilder(first);
        out.append(helpers.get("head").code()).append('\n');
        List<String> used = new ArrayList<>();
        for (String name : helpers.keySet()) {
            if (Pattern.compile("(?<![.\\w])" + name + "[(.]").matcher(rest).find()) {
                add(name, helpers, used);
            }
        }
        for (String name : helpers.keySet()) {
            if (used.contains(name)) {
                out.append(helpers.get(name).code()).append('\n');
            }
        }
        out.append(rest).append('\n');
        String tail = helpers.get("tail").code();
        return out.append(rest.contains("function layout(") ? tail : tail.replace("  layout();\n", "")).toString();
    }

    private static void add(String name, Map<String, Helper> helpers, List<String> used) {
        if (!used.contains(name) && !name.equals("head") && !name.equals("tail")) {
            used.add(name);
            for (String need : helpers.get(name).needs()) {
                add(need, helpers, used);
            }
        }
    }

    /** 예제와 바꾸는 코드의 지문. canvasbench-verify 로 확인한 것과 같은지 견준다. */
    static String fingerprint(List<Example> all) {
        StringBuilder text = new StringBuilder(html("", "")).append(vue("")).append(react(""));
        for (Example e : all) {
            text.append(e.title()).append('\n').append(e.knobs()).append('\n').append(e.code());
        }
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** 제목 · 묶음 · 설명 · 코드에 낱말이 모두 있는 예제. 제목에 있는 것이 먼저다. */
    public static List<Example> find(List<Example> all, String query) {
        String[] words = query.strip().toLowerCase(Locale.ROOT).split("\\s+");
        List<Example> inTitle = new ArrayList<>();
        List<Example> other = new ArrayList<>();
        for (Example e : all) {
            String title = (e.group() + " " + e.title()).toLowerCase(Locale.ROOT);
            String text = title + " " + e.description().toLowerCase(Locale.ROOT);
            for (Map.Entry<String, String> also : ALSO.entrySet()) {
                text += text.contains(also.getKey()) ? " " + also.getValue() : "";
            }
            if (hasAll(title, words)) {
                inTitle.add(e);
            } else if (hasAll(text, words)) {
                other.add(e);
            }
        }
        inTitle.addAll(other);
        return inTitle;
    }

    private static boolean hasAll(String text, String[] words) {
        for (String w : words) {
            if (!text.contains(w)) {
                return false;
            }
        }
        return true;
    }

    /* ---------- option 값 ---------- */

    private static Matcher value(String code, String key) {
        return Pattern.compile("(?m)^const option = \\{(?:[^}'\n]|'(?:[^'\\\\\n]|\\\\.)*')*?\\b" + Pattern.quote(key)
                + ": ('(?:[^'\\\\\n]|\\\\.)*'|" + NUMBER + ")(?=\\s*[,}])").matcher(code);
    }

    /** 코드의 option 에 적힌 값. 줄을 지웠거나 모양을 바꿨으면 null. */
    public static String valueOf(String code, String key) {
        Matcher m = value(code, key);
        if (!m.find()) {
            return null;
        }
        String v = m.group(1);
        return v.startsWith("'") ? v.substring(1, v.length() - 1).replaceAll("\\\\(.)", "$1") : v;
    }

    /** option 값의 자리 {시작, 끝}. 없으면 null. */
    public static int[] valueRange(String code, String key) {
        Matcher m = value(code, key);
        return m.find() ? new int[]{m.start(1), m.end(1)} : null;
    }

    /** 글 값을 JavaScript 문자열로. */
    public static String quoted(String text) {
        StringBuilder out = new StringBuilder("'");
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\'' || c == '\\') {
                out.append('\\');
            }
            out.append(c == '\n' || c == '\r' || c == '\u2028' || c == '\u2029' ? ' ' : c);
        }
        return out.append('\'').toString();
    }

    /* ---------- 다른 모양으로 ---------- */

    private static final String HTML_HEAD = """
            <!DOCTYPE html>
            <html lang="ko">
            <head>
            <meta charset="utf-8">
            <title>%s</title>
            <style>
            html, body { margin: 0; height: 100%%; }
            .box { position: relative; display: flex; flex-direction: column; height: 100%%; }
            canvas { %s; }
            </style>
            </head>
            <body>
            <div class="box"><canvas id="canvas"></canvas></div>
            <script>
            """;

    /** 저장해서 바로 여는 HTML 파일. 미리 보기도 이것을 그대로 띄운다. */
    public static String html(String title, String code) {
        return HTML_HEAD.formatted(title.replace("&", "&amp;").replace("<", "&lt;"), CANVAS_STYLE) + code.replace("</script", "<\\/script")
                + (code.endsWith("\n") ? "" : "\n") + "</script>\n</body>\n</html>\n";
    }

    /** html() 에서 예제 코드 앞에 있는 줄 수. 브라우저가 알리는 오류 줄에서 뺀다. */
    public static int htmlLinesBefore() {
        return (int) HTML_HEAD.chars().filter(c -> c == '\n').count();
    }

    public static String vue(String code) {
        return """
                <template>
                  <div ref="box" style="position: relative; display: flex; flex-direction: column; height: 600px"></div>
                </template>

                <script setup>
                import { onBeforeUnmount, onMounted, ref } from 'vue';

                const box = ref(null);
                let stop = null;

                onMounted(() => {
                  const canvas = document.createElement('canvas');
                  canvas.style.cssText = '%s';
                  box.value.append(canvas);
                  stop = start(canvas);
                });
                onBeforeUnmount(() => stop?.());

                """.formatted(CANVAS_STYLE) + start(code) + "</script>\n";
    }

    public static String react(String code) {
        return """
                import { useEffect, useRef } from 'react';

                export default function CanvasExample() {
                  const box = useRef(null);

                  useEffect(() => {
                    const parent = box.current;
                    const canvas = document.createElement('canvas');
                    canvas.style.cssText = '%s';
                    parent.append(canvas);
                    const stop = start(canvas);
                    return () => {
                      stop();
                      parent.replaceChildren();
                    };
                  }, []);

                  return <div ref={box} style={{ position: 'relative', display: 'flex', flexDirection: 'column', height: 600 }} />;
                }

                """.formatted(CANVAS_STYLE) + start(code);
    }

    /**
     * 그 확장자의 파일에 넣을 모양. 빈 파일이면 통째로 쓸 수 있는 파일 내용, 아니면 끼워 넣을 조각
     * (HTML 은 canvas 와 script, Vue · React 는 start(canvas) 함수).
     */
    public static String forFile(String extension, boolean empty, String title, String code) {
        String ext = extension == null ? "" : extension.toLowerCase(Locale.ROOT);
        if (HTML_FILES.contains(ext)) {
            return empty ? html(title, code) : "<div style=\"position: relative; display: flex; flex-direction: column; height: 600px\"><canvas id=\"canvas\" style=\""
                    + CANVAS_STYLE + "\"></canvas></div>\n<script>\n" + code.replace("</script", "<\\/script").strip() + "\n</script>\n";
        }
        if (ext.equals(VUE_FILE)) {
            return empty ? vue(code) : start(code);
        }
        if (REACT_FILES.contains(ext)) {
            return empty ? react(code) : start(code);
        }
        return code;
    }

    /** 슬라이더의 step 번째 값. 0.30000000000000004 같은 꼬리 없이. */
    public static String stepValue(Knob k, int step) {
        BigDecimal unit = BigDecimal.valueOf(k.step());
        BigDecimal v = BigDecimal.valueOf(k.min()).add(unit.multiply(BigDecimal.valueOf(step))).stripTrailingZeros();
        return v.toPlainString();
    }

    /** 코드를 start(canvas) 함수로 감싼다. 돌려주는 함수를 부르면 멈춘다. */
    private static String start(String code) {
        StringBuilder out = new StringBuilder(START_NOTE).append("\nfunction start(canvas) {\n");
        for (String line : code.replace(CANVAS_LINE, "").strip().split("\n", -1)) {
            out.append(line.isEmpty() ? "" : "  ").append(line).append('\n');
        }
        out.append("\n  return () => {\n    cancelAnimationFrame(frame);\n    watcher.disconnect();\n");
        if (code.contains("function cleanup(")) {
            out.append("    cleanup();\n");
        }
        return out.append("  };\n}\n").toString();
    }
}
