package local.bootservers.vuereact;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 「예제 찾기」 Vue · React 예제 파일 읽기. 예제 하나는 같은 화면의 Vue 코드와 React 코드(TypeScript)다. 모양:
 * <pre>
 * ## 그룹
 * ### 제목
 * &gt; 설명
 * --- Vue 파일이름.vue      ← 파일이 여럿이면 이어서. 첫 파일이 화면
 * --- React 파일이름.tsx
 * --- CSS                  ← 두 쪽 공통(없어도 됨)
 * --- 서버 / --- 확인        ← kit/boot-servers/vuereact-verify 가 실제로 돌려 볼 때만 쓴다
 * </pre>
 * JavaScript 코드(js/키.txt)와 결과 그림(img/키.png)은 vuereact-verify/verify.js 가 만든다. 키는 예제 내용의 해시라 예제를 고치면 다시 만들어야 한다.
 */
public final class VueReactExamples {

    public static final String FOLDER = "/vuereact/";
    /** 「기본 문법」 으로 묶는 파일. 개념마다 하나씩인 00 이 맨 앞이다. */
    private static final List<String> BASIC_FILES = List.of("00-concept.txt", "01-basic-view.txt", "02-state-hook.txt", "03-component.txt");
    private static final List<String> PRACTICE_FILES = List.of("04-router-store.txt", "05-search.txt", "06-form.txt", "07-table-popup.txt",
            "08-dashboard.txt");
    private static final String GROUP = "## ";
    private static final String TITLE = "### ";
    private static final String DESCRIPTION = "> ";
    private static final String PART = "--- ";
    private static final String CSS = "CSS";
    private static final String TEST = "확인";
    private static final Set<String> PLAIN_PARTS = Set.of(CSS, "서버", TEST);
    private static final Pattern FILE_NAME = Pattern.compile("\\S+\\.\\w+");
    /** 제목에서 단어 사이. v-if · {{ }} · $attrs 같은 이름은 나누지 않는다. */
    private static final Pattern TITLE_WORD = Pattern.compile("[\\s·:,()]+");
    private static final int KEY_LENGTH = 12;
    private static final String API_IMPORT = "'@/api'";
    private static final String API_FILE = "api";
    private static final String VUE_EXTENSION = ".vue";
    private static final String IMPORT = "import ";

    public enum Framework {
        VUE("Vue"), REACT("React");

        public final String label;

        Framework(String label) {
            this.label = label;
        }
    }

    public record CodeFile(String name, String text) {
        String extension() {
            return name.substring(name.lastIndexOf('.') + 1);
        }
    }

    /** basic 은 「기본 문법」 이면 참, 「실무 예제」 면 거짓. vue · react 는 TypeScript 파일들, css 는 두 쪽 공통 스타일(없으면 빈 글), key 는 그림 · JavaScript 파일 이름, searchText 는 찾기에 쓰는 소문자 글. */
    public record Example(boolean basic, String group, String title, String description, List<CodeFile> vue, List<CodeFile> react,
                          String css, String key, String searchText) {

        List<CodeFile> own(Framework framework) {
            return framework == Framework.VUE ? vue : react;
        }

        public String image() {
            return FOLDER + "img/" + key + ".png";
        }
    }

    private VueReactExamples() {
    }

    public static List<Example> load() throws IOException {
        List<Example> out = new ArrayList<>();
        for (String name : BASIC_FILES) {
            out.addAll(parse(read(name), true));
        }
        for (String name : PRACTICE_FILES) {
            out.addAll(parse(read(name), false));
        }
        return out;
    }

    /** words(소문자)가 모두 들어간 예제를 찾는다. 제목에 그 단어가 따로 있는 것 → 제목에 들어 있는 것 → 나머지 순서이고, 같으면 파일 순서다. */
    public static List<Example> find(List<Example> examples, List<String> words) {
        List<Example> exact = new ArrayList<>();
        List<Example> inTitle = new ArrayList<>();
        List<Example> rest = new ArrayList<>();
        for (Example e : examples) {
            if (!containsAll(e.searchText(), words)) {
                continue;
            }
            String title = e.title().toLowerCase(Locale.ROOT);
            if (List.of(TITLE_WORD.split(title)).containsAll(words)) {
                exact.add(e);
            } else if (containsAll(title, words)) {
                inTitle.add(e);
            } else {
                rest.add(e);
            }
        }
        exact.addAll(inTitle);
        exact.addAll(rest);
        return exact;
    }

    private static boolean containsAll(String text, List<String> words) {
        for (String w : words) {
            if (!text.contains(w)) {
                return false;
            }
        }
        return true;
    }

    /** 복사해 갈 파일들. 공통 CSS 를 붙이고(Vue 는 style 블록, React 는 CSS 파일과 import), 공통 axios(@/api)를 쓰면 그 파일도 더한다. */
    public static List<CodeFile> files(Example e, Framework framework, boolean javaScript) throws IOException {
        List<CodeFile> out = new ArrayList<>(javaScript ? javaScript(e, framework) : e.own(framework));
        CodeFile first = out.get(0);
        if (!e.css().isEmpty() && framework == Framework.VUE) {
            int components = 0;
            for (CodeFile f : out) {
                components += f.name().endsWith(VUE_EXTENSION) ? 1 : 0;
            }
            // 스타일이 자식 컴포넌트에도 걸려야 하면 scoped 로 둘 수 없다
            out.set(0, new CodeFile(first.name(), first.text() + "\n\n<style" + (components == 1 ? " scoped" : "") + ">\n" + e.css() + "\n</style>"));
        } else if (!e.css().isEmpty()) {
            String css = first.name().substring(0, first.name().lastIndexOf('.')) + ".css";
            out.set(0, new CodeFile(first.name(), withImport(first.text(), css)));
            out.add(new CodeFile(css, e.css()));
        }
        for (CodeFile f : List.copyOf(out)) {
            if (f.text().contains(API_IMPORT)) {
                // 공통 axios 파일에는 타입이 없어 JavaScript 도 같은 글이다
                out.add(new CodeFile(API_FILE + (javaScript ? ".js" : ".ts"), trimBlankLines(read(API_FILE + ".ts"))));
                break;
            }
        }
        return out;
    }

    /** 여러 파일을 한 번에 복사할 때: 파일 이름 주석을 앞에 붙인 글. */
    static String named(CodeFile file, String text) {
        String name = file.name();
        String comment = name.endsWith(VUE_EXTENSION) ? "<!-- " + name + " -->" : name.endsWith(".css") ? "/* " + name + " */" : "// " + name;
        return comment + "\n" + text.stripTrailing() + "\n";
    }

    /** 마지막 import 문 뒤에 CSS import 를 넣는다. */
    private static String withImport(String text, String css) {
        int last = text.lastIndexOf("\n" + IMPORT) + 1;
        int end = last > 0 || text.startsWith(IMPORT) ? text.indexOf(";\n", last) + 2 : 0;
        return text.substring(0, end) + "import './" + css + "';\n" + (end == 0 ? "\n" : "") + text.substring(end);
    }

    private static List<CodeFile> javaScript(Example e, Framework framework) throws IOException {
        List<CodeFile> out = new ArrayList<>();
        for (Part p : parts(read("js/" + e.key() + ".txt").split("\n", -1))) {
            if (p.name.startsWith(framework.label + " ")) {
                out.add(new CodeFile(p.name.substring(framework.label.length() + 1), p.text()));
            }
        }
        if (out.isEmpty()) {
            throw new IOException("JavaScript 코드가 없습니다: " + e.title());
        }
        return out;
    }

    private static String read(String name) throws IOException {
        try (InputStream in = VueReactExamples.class.getResourceAsStream(FOLDER + name)) {
            if (in == null) {
                throw new IOException("예제 파일이 없습니다: " + FOLDER + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        }
    }

    static List<Example> parse(String text, boolean basic) {
        List<Example> out = new ArrayList<>();
        Set<String> titles = new HashSet<>();
        String group = "";
        String title = null;
        List<String> body = new ArrayList<>();
        for (String line : text.replace("\r\n", "\n").split("\n", -1)) {
            boolean newGroup = line.startsWith(GROUP);
            if (newGroup || line.startsWith(TITLE)) {
                if (title != null) {
                    out.add(example(basic, group, title, body));
                }
                body.clear();
                title = newGroup ? null : line.substring(TITLE.length()).strip();
                group = newGroup ? line.substring(GROUP.length()).strip() : group;
                if (group.isEmpty() || (title != null && (title.isEmpty() || !titles.add(group + "\n" + title)))) {
                    throw new IllegalArgumentException("그룹이 없거나 제목이 비었거나 같은 그룹에서 겹칩니다: " + line);
                }
            } else if (title != null) {
                body.add(line);
            } else if (!line.isBlank()) {
                throw new IllegalArgumentException("예제(### ) 밖에 글이 있습니다: " + line);
            }
        }
        if (title != null) {
            out.add(example(basic, group, title, body));
        }
        return out;
    }

    private static Example example(boolean basic, String group, String title, List<String> body) {
        StringBuilder description = new StringBuilder();
        int start = 0;
        while (start < body.size() && !body.get(start).startsWith(PART)) {
            String line = body.get(start++);
            if (line.startsWith(DESCRIPTION)) {
                description.append(description.isEmpty() ? "" : " ").append(line.substring(DESCRIPTION.length()).strip());
            } else if (!line.isBlank()) {
                throw new IllegalArgumentException("설명은 「> 」 로 시작해야 합니다: " + title + " / " + line);
            }
        }
        List<CodeFile> vue = new ArrayList<>();
        List<CodeFile> react = new ArrayList<>();
        String css = "";
        boolean tested = false;
        StringBuilder all = new StringBuilder();
        for (Part p : parts(body.subList(start, body.size()).toArray(new String[0]))) {
            String text = p.text();
            all.append(p.name).append('\0').append(text).append('\0');
            tested |= p.name.equals(TEST);
            if (p.name.equals(CSS)) {
                css = text;
            } else if (!PLAIN_PARTS.contains(p.name)) {
                int space = p.name.indexOf(' ');
                String name = p.name.substring(space + 1);
                if (!FILE_NAME.matcher(name).matches()) {
                    throw new IllegalArgumentException("모르는 영역입니다: " + title + " / " + p.name);
                }
                switch (p.name.substring(0, Math.max(0, space))) {
                    case "Vue" -> vue.add(new CodeFile(name, text));
                    case "React" -> react.add(new CodeFile(name, text));
                    default -> throw new IllegalArgumentException("모르는 영역입니다: " + title + " / " + p.name);
                }
            }
        }
        if (description.isEmpty() || vue.isEmpty() || react.isEmpty() || !tested) {
            throw new IllegalArgumentException("설명 · Vue · React · 확인이 모두 있어야 합니다: " + title);
        }
        StringBuilder searchText = new StringBuilder(group).append(' ').append(title).append(' ').append(description).append(' ').append(css);
        for (List<CodeFile> files : List.of(vue, react)) {
            for (CodeFile f : files) {
                searchText.append(' ').append(f.name()).append(' ').append(f.text());
            }
        }
        return new Example(basic, group, title, description.toString(), List.copyOf(vue), List.copyOf(react), css, key(all.toString()),
                searchText.toString().toLowerCase(Locale.ROOT));
    }

    private static final class Part {
        private final String name;
        private final List<String> lines = new ArrayList<>();

        Part(String name) {
            this.name = name;
        }

        String text() {
            return trimBlankLines(String.join("\n", lines));
        }
    }

    private static List<Part> parts(String[] lines) {
        List<Part> out = new ArrayList<>();
        for (String line : lines) {
            if (line.startsWith(PART)) {
                out.add(new Part(line.substring(PART.length()).strip()));
            } else if (!out.isEmpty()) {
                out.get(out.size() - 1).lines.add(line);
            }
        }
        return out;
    }

    private static String key(String content) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(content.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash).substring(0, KEY_LENGTH);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String trimBlankLines(String text) {
        return text.replaceFirst("^(?:[ \\t]*\\n)+", "").stripTrailing();
    }
}
