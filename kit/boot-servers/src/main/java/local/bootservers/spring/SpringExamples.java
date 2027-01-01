package local.bootservers.spring;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 「예제 찾기」 Spring 어노테이션(EXAMPLES) · 「예제 찾기」 로그인 · 권한(SECURITY) 예제 모음(jar 안, IntelliJ 클래스 없음). 인터넷 없이 쓰도록 플러그인 안에 둔다.
 * 파일 모양(UTF-8):
 * <pre>
 * ## 그룹 이름
 * ### 예제 제목
 * &gt; 한 줄 설명(여러 줄이면 이어 붙인다)
 * --- 코드          ← 꼭 있어야 한다. import 부터 클래스 전체
 * --- 설정          ← application.properties 줄(없어도 된다)
 * --- 동작          ← 「요청 · 상황 | 결과 | 설명」 한 줄에 하나, 한 줄 이상
 * --- 코드 2.7      ← Spring Boot 2.7 코드가 boot27() 로 바꾼 것과 다를 때만
 * --- 동작 2.7      ← Spring Boot 2.7 동작이 다를 때만
 * --- 고치기 전     ← 에러가 나는 코드(「예제 찾기」 로그인 · 권한의 「401 · 403 원인」)
 * --- 확인          ← springbench-verify 가 돌리는 확인 코드. 작업대에는 보이지 않는다(없어도 된다)
 * </pre>
 * 같은 그룹 안에서 제목이 겹치면 안 된다. 영역 앞뒤 빈 줄은 뗀다.
 */
public final class SpringExamples {

    static final String EXAMPLES = "/springbench/examples.txt";
    static final String SECURITY = "/securitybench/examples.txt";
    static final String GROUP = "## ";
    static final String TITLE = "### ";
    static final String DESCRIPTION = "> ";
    static final String CODE = "--- 코드";
    static final String SETTINGS = "--- 설정";
    static final String BEHAVIOR = "--- 동작";
    static final String CHECK = "--- 확인";
    static final String CODE_27 = "--- 코드 2.7";
    static final String BEHAVIOR_27 = "--- 동작 2.7";
    static final String BEFORE = "--- 고치기 전";
    private static final Set<String> PARTS = Set.of(CODE, SETTINGS, BEHAVIOR, CHECK, CODE_27, BEHAVIOR_27, BEFORE);
    private static final String CELL = "|";
    private static final String JAKARTA_IMPORT = "import jakarta.";
    private static final String JAVAX_IMPORT = "import javax.";
    /** 주소 문자열 · HttpMethod · 주소 상수(대문자)를 받는 requestMatchers. RequestMatcher 를 받는 것은 2.7 에도 이름이 같다. */
    private static final Pattern REQUEST_MATCHERS = Pattern.compile("\\.requestMatchers\\((?=\\s*(?:\"|HttpMethod\\.|[A-Z][A-Z_]+[,)]))");
    private static final Pattern SECURITY_MATCHER = Pattern.compile("\\.securityMatcher\\((?=\\s*\")");

    public record Row(String when, String result, String note) {
    }

    public record Example(String group, String title, String description, String code, String settings, List<Row> rows, String check,
                          String ownCode27, List<Row> ownRows27, String before) {
        /** Spring Boot 2.7 프로젝트에 붙일 코드. */
        public String code27() {
            return ownCode27.isEmpty() ? boot27(code) : ownCode27;
        }

        public List<Row> rows27() {
            return ownRows27.isEmpty() ? rows : ownRows27;
        }

        @Override
        public String toString() {
            return title;
        }
    }

    private SpringExamples() {
    }

    public static List<Example> load() throws IOException {
        return load(EXAMPLES);
    }

    /** jar 안 예제를 읽는다. 파일이 없거나 모양이 틀리면 IOException · IllegalArgumentException. */
    static List<Example> load(String resource) throws IOException {
        try (InputStream in = SpringExamples.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IOException("jar 안에 " + resource + " 가 없습니다.");
            }
            return parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    /** Spring Boot 2(javax) 프로젝트에 붙일 코드: import jakarta.* 줄을 import javax.* 로 바꾼다. */
    public static String javax(String code) {
        StringBuilder out = new StringBuilder();
        for (String line : code.split("\n", -1)) {
            if (out.length() > 0) {
                out.append('\n');
            }
            out.append(line.startsWith(JAKARTA_IMPORT) ? JAVAX_IMPORT + line.substring(JAKARTA_IMPORT.length()) : line);
        }
        return out.toString();
    }

    /** Spring Boot 2.7(Spring Security 5.7) 프로젝트에 붙일 코드: javax import, antMatchers · antMatcher. */
    public static String boot27(String code) {
        String c = REQUEST_MATCHERS.matcher(javax(code)).replaceAll(".antMatchers(");
        return SECURITY_MATCHER.matcher(c).replaceAll(".antMatcher(");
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
            if (line.startsWith(GROUP) || line.startsWith(TITLE)) {
                if (draft != null) {
                    out.add(draft.done());
                    draft = null;
                }
            }
            if (line.startsWith(GROUP)) {
                group = line.substring(GROUP.length()).strip();
                if (group.isEmpty()) {
                    throw new IllegalArgumentException(lineNo + "줄: 그룹 이름이 비었습니다.");
                }
                continue;
            }
            if (line.startsWith(TITLE)) {
                String title = line.substring(TITLE.length()).strip();
                if (group == null) {
                    throw new IllegalArgumentException(lineNo + "줄: 그룹(## ) 앞에 예제가 있습니다.");
                }
                if (title.isEmpty() || !titles.add(group + "\n" + title)) {
                    throw new IllegalArgumentException(lineNo + "줄: 예제 제목이 비었거나 같은 그룹에서 겹칩니다: " + title);
                }
                draft = new Draft(group, title, lineNo);
                continue;
            }
            if (draft == null) {
                if (!line.isBlank()) {
                    throw new IllegalArgumentException(lineNo + "줄: 예제(### ) 밖에 글이 있습니다.");
                }
                continue;
            }
            draft.add(line, lineNo);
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
        private final StringBuilder code = new StringBuilder();
        private final StringBuilder settings = new StringBuilder();
        private final StringBuilder check = new StringBuilder();
        private final StringBuilder code27 = new StringBuilder();
        private final StringBuilder before = new StringBuilder();
        private final List<Row> rows27 = new ArrayList<>();
        private final List<Row> rows = new ArrayList<>();
        private final Set<String> seen = new HashSet<>();
        private String part = "";

        Draft(String group, String title, int lineNo) {
            this.group = group;
            this.title = title;
            this.lineNo = lineNo;
        }

        void add(String line, int no) {
            if (line.startsWith("--- ")) {
                String name = line.strip();
                if (!PARTS.contains(name)) {
                    throw new IllegalArgumentException(no + "줄: 모르는 영역입니다: " + name);
                }
                if (!seen.add(name)) {
                    throw new IllegalArgumentException(no + "줄: 영역이 두 번 나옵니다: " + name);
                }
                part = name;
                return;
            }
            switch (part) {
                case "" -> {
                    if (line.startsWith(DESCRIPTION)) {
                        if (description.length() > 0) {
                            description.append(' ');
                        }
                        description.append(line.substring(DESCRIPTION.length()).strip());
                    } else if (!line.isBlank()) {
                        throw new IllegalArgumentException(no + "줄: 설명은 「> 」 로 시작해야 합니다.");
                    }
                }
                case CODE -> code.append(line).append('\n');
                case SETTINGS -> settings.append(line).append('\n');
                case CHECK -> check.append(line).append('\n');
                case CODE_27 -> code27.append(line).append('\n');
                case BEFORE -> before.append(line).append('\n');
                default -> {
                    if (line.isBlank()) {
                        return;
                    }
                    String[] cells = line.split("\\" + CELL, -1);
                    if (cells.length != 3 || cells[0].isBlank() || cells[1].isBlank()) {
                        throw new IllegalArgumentException(no + "줄: 동작 줄은 「요청 · 상황 | 결과 | 설명」 세 칸이어야 합니다.");
                    }
                    (part.equals(BEHAVIOR_27) ? rows27 : rows).add(new Row(cells[0].strip(), cells[1].strip(), cells[2].strip()));
                }
            }
        }

        Example done() {
            String body = trimBlankLines(code.toString());
            if (body.isEmpty()) {
                throw new IllegalArgumentException(lineNo + "줄 예제 「" + title + "」: 코드가 없습니다.");
            }
            if (rows.isEmpty()) {
                throw new IllegalArgumentException(lineNo + "줄 예제 「" + title + "」: 동작 줄이 없습니다.");
            }
            return new Example(group, title, description.toString(), body, trimBlankLines(settings.toString()), List.copyOf(rows),
                    trimBlankLines(check.toString()), trimBlankLines(code27.toString()), List.copyOf(rows27), trimBlankLines(before.toString()));
        }
    }

    static String trimBlankLines(String text) {
        String[] lines = text.split("\n", -1);
        int start = 0;
        int end = lines.length;
        while (start < end && lines[start].isBlank()) {
            start++;
        }
        while (end > start && lines[end - 1].isBlank()) {
            end--;
        }
        return String.join("\n", java.util.Arrays.asList(lines).subList(start, end));
    }
}
