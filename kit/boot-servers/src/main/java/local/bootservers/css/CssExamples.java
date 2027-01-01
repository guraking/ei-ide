package local.bootservers.css;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;

/**
 * 「예제 찾기」 CSS 레이아웃 예제 모음(jar 안 EXAMPLES, IntelliJ 클래스 없음). 인터넷 · 브라우저 없이 쓰도록 플러그인 안에 둔다.
 * 파일 모양(UTF-8):
 * <pre>
 * ## 그룹 이름
 * ### 예제 제목
 * &gt; 한 줄 설명(여러 줄이면 이어 붙인다)
 * --- HTML          ← 꼭 있어야 한다
 * --- CSS           ← 꼭 있어야 한다
 * --- 바꿀 값        ← 「HTML · CSS 에 있는 글 | 바꾸면 달라지는 것」 한 줄에 하나, 한 줄 이상
 * --- 그림          ← cssbench-verify 가 그림을 찍을 때 쓰는 설정. 작업대에는 보이지 않는다(없어도 된다)
 * </pre>
 * 같은 그룹 안에서 제목이 겹치면 안 된다. 영역 앞뒤 빈 줄은 뗀다.
 * 그림은 IMAGES 폴더의 imageName() 파일이다. 이름이 HTML · CSS · 그림 설정에서 나오므로, 예제를 고치면 그림을 다시 찍어야 한다.
 */
public final class CssExamples {

    static final String EXAMPLES = "/cssbench/examples.txt";
    static final String IMAGES = "/cssbench/img/";
    static final String GROUP = "## ";
    static final String TITLE = "### ";
    static final String DESCRIPTION = "> ";
    static final String HTML = "--- HTML";
    static final String CSS = "--- CSS";
    static final String VALUES = "--- 바꿀 값";
    static final String SHOT = "--- 그림";
    private static final Set<String> PARTS = Set.of(HTML, CSS, VALUES, SHOT);
    private static final String CELL = " | ";
    /** 그림 이름에 쓰는 SHA-256 앞자리 바이트 수. */
    private static final int NAME_BYTES = 6;

    /** 바꿀 값 한 줄: code 는 HTML · CSS 에 그대로 있는 글. */
    public record Value(String code, String effect) {
    }

    public record Example(String group, String title, String description, String html, String css, List<Value> values, String shot) {
        @Override
        public String toString() {
            return title;
        }

        public String imageName() {
            try {
                byte[] hash = MessageDigest.getInstance("SHA-256")
                        .digest(String.join("\0", html, css, shot).getBytes(StandardCharsets.UTF_8));
                return HexFormat.of().formatHex(hash, 0, NAME_BYTES) + ".png";
            } catch (NoSuchAlgorithmException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    private CssExamples() {
    }

    /** jar 안 예제를 읽는다. 파일이 없거나 모양이 틀리면 IOException · IllegalArgumentException. */
    public static List<Example> load() throws IOException {
        try (InputStream in = CssExamples.class.getResourceAsStream(EXAMPLES)) {
            if (in == null) {
                throw new IOException("jar 안에 " + EXAMPLES + " 가 없습니다.");
            }
            return parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    /** 예제 글을 읽는다. 모양이 틀리면 줄 번호와 함께 IllegalArgumentException. */
    public static List<Example> parse(String text) {
        List<Example> out = new ArrayList<>();
        Set<String> titles = new HashSet<>();
        String group = null;
        Draft draft = null;
        String[] lines = text.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            int lineNo = i + 1;
            if ((line.startsWith(GROUP) || line.startsWith(TITLE)) && draft != null) {
                out.add(draft.done());
                draft = null;
            }
            if (line.startsWith(GROUP)) {
                group = line.substring(GROUP.length()).strip();
                if (group.isEmpty()) {
                    throw new IllegalArgumentException(lineNo + "줄: 그룹 이름이 비었습니다.");
                }
            } else if (line.startsWith(TITLE)) {
                String title = line.substring(TITLE.length()).strip();
                if (group == null) {
                    throw new IllegalArgumentException(lineNo + "줄: 그룹(## ) 앞에 예제가 있습니다.");
                }
                if (title.isEmpty() || !titles.add(group + "\n" + title)) {
                    throw new IllegalArgumentException(lineNo + "줄: 예제 제목이 비었거나 같은 그룹에서 겹칩니다: " + title);
                }
                draft = new Draft(group, title, lineNo);
            } else if (draft != null) {
                draft.add(line, lineNo);
            } else if (!line.isBlank()) {
                throw new IllegalArgumentException(lineNo + "줄: 예제(### ) 밖에 글이 있습니다.");
            }
        }
        if (draft != null) {
            out.add(draft.done());
        }
        return out;
    }

    private static final class Draft {
        private final String group;
        private final String title;
        private final int lineNo;
        private final StringBuilder description = new StringBuilder();
        private final StringBuilder html = new StringBuilder();
        private final StringBuilder css = new StringBuilder();
        private final StringBuilder shot = new StringBuilder();
        private final List<Value> values = new ArrayList<>();
        private final Set<String> seen = new HashSet<>();
        private String part = "";

        Draft(String group, String title, int lineNo) {
            this.group = group;
            this.title = title;
            this.lineNo = lineNo;
        }

        void add(String line, int no) {
            if (line.startsWith("--- ")) {
                part = line.strip();
                if (!PARTS.contains(part)) {
                    throw new IllegalArgumentException(no + "줄: 모르는 영역입니다: " + part);
                }
                if (!seen.add(part)) {
                    throw new IllegalArgumentException(no + "줄: 영역이 두 번 나옵니다: " + part);
                }
                return;
            }
            switch (part) {
                case HTML -> html.append(line).append('\n');
                case CSS -> css.append(line).append('\n');
                case SHOT -> shot.append(line).append('\n');
                case VALUES -> {
                    if (line.isBlank()) {
                        return;
                    }
                    int cut = line.lastIndexOf(CELL);
                    if (cut <= 0 || line.substring(cut + CELL.length()).isBlank()) {
                        throw new IllegalArgumentException(no + "줄: 바꿀 값 줄은 「코드 | 달라지는 것」 이어야 합니다.");
                    }
                    values.add(new Value(line.substring(0, cut).strip(), line.substring(cut + CELL.length()).strip()));
                }
                default -> {
                    if (line.startsWith(DESCRIPTION)) {
                        if (description.length() > 0) {
                            description.append(' ');
                        }
                        description.append(line.substring(DESCRIPTION.length()).strip());
                    } else if (!line.isBlank()) {
                        throw new IllegalArgumentException(no + "줄: 설명은 「> 」 로 시작해야 합니다.");
                    }
                }
            }
        }

        Example done() {
            Example e = new Example(group, title, description.toString(), trimBlankLines(html.toString()), trimBlankLines(css.toString()),
                    List.copyOf(values), trimBlankLines(shot.toString()));
            if (e.html().isEmpty() || e.css().isEmpty() || values.isEmpty()) {
                throw new IllegalArgumentException(lineNo + "줄 예제 「" + title + "」: HTML · CSS · 바꿀 값이 모두 있어야 합니다.");
            }
            return e;
        }
    }

    private static String trimBlankLines(String text) {
        String[] lines = text.split("\n", -1);
        int start = 0;
        int end = lines.length;
        while (start < end && lines[start].isBlank()) {
            start++;
        }
        while (end > start && lines[end - 1].isBlank()) {
            end--;
        }
        return String.join("\n", Arrays.asList(lines).subList(start, end));
    }

    /**
     * 커서 자리에 넣을 글. 커서 앞이 공백뿐이면 둘째 줄부터 그 공백만큼 들여쓴다(빈 줄은 그대로).
     * before 는 커서가 있는 줄의 처음부터 커서까지.
     */
    public static String indented(String code, String before) {
        return before.isBlank() && !before.isEmpty() ? code.replaceAll("\n(?!\n|$)", "\n" + before) : code;
    }
}
