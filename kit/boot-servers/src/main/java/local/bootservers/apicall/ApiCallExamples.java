package local.bootservers.apicall;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * 「예제 찾기」 외부 API 호출 예제 모음(jar 안 FILES, IntelliJ 클래스 없음). 인터넷 없이 쓰도록 플러그인 안에 둔다.
 * 파일 하나가 그룹 하나다. 파일 모양(UTF-8):
 * <pre>
 * ## 그룹 이름
 * ### 예제 제목
 * &gt; 한 줄 설명(여러 줄이면 이어 붙인다)
 * --- 설정                 ← application.properties 줄(없어도 된다)
 * --- RestTemplate         ← 클라이언트마다 import 부터 클래스 전체. 하나 이상. 없는 클라이언트에서는 예제가 보이지 않는다
 * --- WebClient
 * --- RestClient
 * --- 공통                 ← 세 코드 뒤에 똑같이 붙는 DTO 등(없어도 된다). import 는 합쳐서 맨 위로 간다
 * --- 동작                 ← 「상황 | 결과 | 설명」 한 줄에 하나
 * --- 동작 WebClient       ← 그 클라이언트만 동작이 다르면 「--- 동작」 대신 쓰인다(없어도 된다)
 * --- 서버                 ← apicall-verify 의 가짜 상대 서버 응답. 작업대에는 보이지 않는다(없어도 된다)
 * --- 확인                 ← apicall-verify 가 돌리는 확인 코드. 작업대에는 보이지 않는다(없어도 된다)
 * --- 확인 WebClient       ← 그 클라이언트만 확인 코드가 다르면 「--- 확인」 대신 쓰인다(없어도 된다)
 * </pre>
 * 같은 그룹 안에서 제목이 겹치면 안 된다. 영역 앞뒤 빈 줄은 뗀다.
 */
public final class ApiCallExamples {

    static final String FOLDER = "/apicall/";
    /** 작업대에 보이는 그룹 순서. */
    static final String[] FILES = {"basic.txt", "setup.txt", "response.txt", "failure.txt", "retry.txt", "auth.txt", "file.txt", "many.txt",
            "log.txt", "db.txt", "test.txt", "error.txt"};
    /** 제목 끝에 이 글이 있으면 그 Spring Boot 판에서만 되는 코드다. */
    public static final String BOOT2_ONLY = "(Boot 2)";
    public static final String BOOT3_ONLY = "(Boot 3)";
    private static final String GROUP = "## ";
    private static final String TITLE = "### ";
    private static final String DESCRIPTION = "> ";
    private static final String SECTION = "--- ";
    private static final String SETTINGS = "설정";
    private static final String COMMON = "공통";
    private static final String BEHAVIOR = "동작";
    private static final String SERVER = "서버";
    private static final String CHECK = "확인";
    private static final String IMPORT = "import ";
    private static final int CELLS = 3;

    public enum Client {
        REST_TEMPLATE("RestTemplate"), WEB_CLIENT("WebClient"), REST_CLIENT("RestClient");

        private final String label;

        Client(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public record Row(String when, String result, String note) {
    }

    /** codes · rows · checks 의 키는 이 예제가 있는 클라이언트뿐이다. codes 는 공통까지 붙인 전체 코드다. */
    public record Example(String group, String title, String description, String settings, Map<Client, String> codes,
                          Map<Client, List<Row>> rows, String server, Map<Client, String> checks) {
        @Override
        public String toString() {
            return title;
        }
    }

    private ApiCallExamples() {
    }

    /** jar 안 예제를 읽는다. 파일이 없거나 모양이 틀리면 IOException · IllegalArgumentException. */
    public static List<Example> load() throws IOException {
        List<Example> out = new ArrayList<>();
        for (String file : FILES) {
            try (InputStream in = ApiCallExamples.class.getResourceAsStream(FOLDER + file)) {
                if (in == null) {
                    throw new IOException("jar 안에 " + FOLDER + file + " 가 없습니다.");
                }
                out.addAll(parse(new String(in.readAllBytes(), StandardCharsets.UTF_8)));
            }
        }
        return out;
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
            boolean head = line.startsWith(GROUP) || line.startsWith(TITLE);
            if (head && draft != null) {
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

    private static Set<String> sectionNames() {
        Set<String> names = new HashSet<>(List.of(SETTINGS, COMMON, BEHAVIOR, SERVER, CHECK));
        for (Client c : Client.values()) {
            names.add(c.label());
            names.add(BEHAVIOR + " " + c.label());
            names.add(CHECK + " " + c.label());
        }
        return names;
    }

    private static final class Draft {
        private static final Set<String> NAMES = sectionNames();

        private final String group;
        private final String title;
        private final int lineNo;
        private final StringBuilder description = new StringBuilder();
        private final Map<String, StringBuilder> sections = new HashMap<>();
        private final Map<String, List<Row>> rows = new HashMap<>();
        private String part;

        Draft(String group, String title, int lineNo) {
            this.group = group;
            this.title = title;
            this.lineNo = lineNo;
        }

        void add(String line, int no) {
            if (line.startsWith(SECTION)) {
                part = line.substring(SECTION.length()).strip();
                if (!NAMES.contains(part)) {
                    throw new IllegalArgumentException(no + "줄: 모르는 영역입니다: " + part);
                }
                if (sections.put(part, new StringBuilder()) != null) {
                    throw new IllegalArgumentException(no + "줄: 영역이 두 번 나옵니다: " + part);
                }
                return;
            }
            if (part == null) {
                if (line.startsWith(DESCRIPTION)) {
                    description.append(description.isEmpty() ? "" : " ").append(line.substring(DESCRIPTION.length()).strip());
                } else if (!line.isBlank()) {
                    throw new IllegalArgumentException(no + "줄: 설명은 「> 」 로 시작해야 합니다.");
                }
                return;
            }
            sections.get(part).append(line).append('\n');
            if (part.startsWith(BEHAVIOR) && !line.isBlank()) {
                String[] cells = line.split("\\|", -1);
                if (cells.length != CELLS || cells[0].isBlank() || cells[1].isBlank()) {
                    throw new IllegalArgumentException(no + "줄: 동작 줄은 「상황 | 결과 | 설명」 세 칸이어야 합니다.");
                }
                rows.computeIfAbsent(part, k -> new ArrayList<>()).add(new Row(cells[0].strip(), cells[1].strip(), cells[2].strip()));
            }
        }

        Example done() {
            Map<Client, String> codes = new EnumMap<>(Client.class);
            Map<Client, List<Row>> clientRows = new EnumMap<>(Client.class);
            Map<Client, String> checks = new EnumMap<>(Client.class);
            for (Client c : Client.values()) {
                String own = section(c.label());
                if (own.isEmpty()) {
                    continue;
                }
                List<Row> behavior = rows.getOrDefault(BEHAVIOR + " " + c.label(), rows.get(BEHAVIOR));
                if (behavior == null) {
                    throw new IllegalArgumentException(lineNo + "줄 예제 「" + title + "」: " + c.label() + " 의 동작 줄이 없습니다.");
                }
                codes.put(c, join(own, section(COMMON)));
                clientRows.put(c, List.copyOf(behavior));
                String check = section(CHECK + " " + c.label());
                checks.put(c, check.isEmpty() ? section(CHECK) : check);
            }
            if (codes.isEmpty()) {
                throw new IllegalArgumentException(lineNo + "줄 예제 「" + title + "」: 코드가 없습니다.");
            }
            return new Example(group, title, description.toString(), section(SETTINGS), Collections.unmodifiableMap(codes),
                    Collections.unmodifiableMap(clientRows), section(SERVER), Collections.unmodifiableMap(checks));
        }

        private String section(String name) {
            StringBuilder text = sections.get(name);
            return text == null ? "" : trimBlankLines(text.toString());
        }
    }

    /** 두 코드를 잇는다. import 는 합쳐 맨 위로: static → 라이브러리 → java · javax 순서, 묶음마다 이름순. */
    static String join(String code, String common) {
        Set<String> statics = new TreeSet<>();
        Set<String> libraries = new TreeSet<>();
        Set<String> jdk = new TreeSet<>();
        List<String> parts = new ArrayList<>();
        for (String source : List.of(code, common)) {
            StringBuilder body = new StringBuilder();
            for (String line : source.split("\n", -1)) {
                if (line.startsWith("import static ")) {
                    statics.add(line.strip());
                } else if (line.startsWith("import java.") || line.startsWith("import javax.")) {
                    jdk.add(line.strip());
                } else if (line.startsWith(IMPORT)) {
                    libraries.add(line.strip());
                } else {
                    body.append(line).append('\n');
                }
            }
            parts.add(trimBlankLines(body.toString()));
        }
        StringBuilder out = new StringBuilder();
        for (Set<String> imports : List.of(statics, libraries, jdk)) {
            if (!imports.isEmpty()) {
                out.append(String.join("\n", imports)).append("\n\n");
            }
        }
        out.append(parts.get(0));
        if (!parts.get(1).isEmpty()) {
            out.append("\n\n").append(parts.get(1));
        }
        return out.toString();
    }

    private static String trimBlankLines(String text) {
        List<String> lines = List.of(text.split("\n", -1));
        int start = 0;
        int end = lines.size();
        while (start < end && lines.get(start).isBlank()) {
            start++;
        }
        while (end > start && lines.get(end - 1).isBlank()) {
            end--;
        }
        return String.join("\n", lines.subList(start, end));
    }
}
