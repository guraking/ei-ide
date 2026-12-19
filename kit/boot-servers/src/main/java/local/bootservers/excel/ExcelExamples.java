package local.bootservers.excel;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 엑셀 작업대 예제 모음(jar 안 EXAMPLES, IntelliJ 클래스 없음). 인터넷 없이 쓰도록 플러그인 안에 둔다.
 * 파일 모양(UTF-8):
 * <pre>
 * #! 부품               ← 여러 예제가 같이 쓰는 DTO · 준비 코드(다음 「#! 」 · 「## 」 까지)
 *                        ExcelUtil · ExcelColumn · ExcelColumnReader 는 lib 폴더 글(「만들기」 가 내주는 파일)을 준비 이름으로 쓴다
 * ## 묶음 이름
 * ### 예제 제목
 * &gt; 한 줄 설명(여러 줄이면 이어 붙인다)
 * --- 준비 부품, 협력사   ← 이름을 주면 그 준비 코드들을 앞에 붙이고, 아래 줄을 뒤에 붙인다
 * --- 코드               ← 복사할 자바 코드(import 포함)
 * --- js                 ← 자바 대신 프론트 코드(자바스크립트)
 * --- 실행               ← 점검만 쓰는 자바 문장(화면에 안 보임)
 * </pre>
 * 코드 · js 중 하나는 꼭 있어야 한다. 영역 앞뒤 빈 줄은 뗀다.
 */
public final class ExcelExamples {

    static final String EXAMPLES = "/excelbench/examples.txt";
    static final String SHARED = "#! ";
    static final String GROUP = "## ";
    static final String TITLE = "### ";
    static final String DESCRIPTION = "> ";
    static final String PREP = "--- 준비";
    static final String CODE = "--- 코드";
    static final String JS = "--- js";
    static final String RUN = "--- 실행";
    private static final String NAME_SEPARATOR = ",";
    static final String LIB_DIR = "/excelbench/lib/";
    static final String LIB_SUFFIX = ".java.txt";
    static final List<String> LIBS = List.of("ExcelUtil", "ExcelColumn", "ExcelColumnReader");

    /** js 가 true 면 code 는 자바스크립트. run 은 점검용 자바 문장(없으면 빈 값). */
    public record Example(String group, String title, String description, String prep, String code, boolean js, String run, int line) {
        @Override
        public String toString() {
            return title;
        }
    }

    private ExcelExamples() {
    }

    /** jar 안 예제를 읽는다. 파일이 없거나 모양이 틀리면 IOException · IllegalArgumentException. */
    public static List<Example> load() throws IOException {
        try (InputStream in = ExcelExamples.class.getResourceAsStream(EXAMPLES)) {
            if (in == null) {
                throw new IOException("jar 안에 " + EXAMPLES + " 가 없습니다.");
            }
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            Map<String, String> libs = new LinkedHashMap<>();
            for (String name : LIBS) {
                try (InputStream lib = ExcelExamples.class.getResourceAsStream(LIB_DIR + name + LIB_SUFFIX)) {
                    if (lib == null) {
                        throw new IOException("jar 안에 " + LIB_DIR + name + LIB_SUFFIX + " 가 없습니다.");
                    }
                    libs.put(name, new String(lib.readAllBytes(), StandardCharsets.UTF_8));
                }
            }
            return parse(text, libs);
        }
    }

    /** 예제 글을 읽는다. 모양이 틀리면 줄 번호와 함께 IllegalArgumentException. */
    static List<Example> parse(String text) {
        return parse(text, Map.of());
    }

    /** libs 는 준비 이름으로 쓸 라이브러리 글(이름 → 글). 예제 글의 「#! 」 이름과 겹치면 IllegalArgumentException. */
    static List<Example> parse(String text, Map<String, String> libs) {
        Map<String, StringBuilder> shared = new LinkedHashMap<>();
        for (Map.Entry<String, String> lib : libs.entrySet()) {
            shared.put(lib.getKey(), new StringBuilder(lib.getValue()));
        }
        List<Example> out = new ArrayList<>();
        StringBuilder sharedBody = null;
        String group = null;
        Draft draft = null;
        String[] lines = text.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            int lineNo = i + 1;
            boolean newShared = line.startsWith(SHARED);
            boolean newGroup = line.startsWith(GROUP);
            boolean newTitle = line.startsWith(TITLE);
            if (newShared || newGroup || newTitle) {
                if (draft != null) {
                    out.add(draft.done(shared));
                    draft = null;
                }
                sharedBody = null;
            }
            if (newShared) {
                String name = line.substring(SHARED.length()).strip();
                if (name.isEmpty() || shared.containsKey(name)) {
                    throw new IllegalArgumentException(lineNo + "줄: 준비 블록 이름이 비었거나 겹칩니다: " + name);
                }
                sharedBody = new StringBuilder();
                shared.put(name, sharedBody);
                continue;
            }
            if (newGroup) {
                group = line.substring(GROUP.length()).strip();
                continue;
            }
            if (newTitle) {
                if (group == null) {
                    throw new IllegalArgumentException(lineNo + "줄: 그룹(## ) 없이 예제가 나왔습니다.");
                }
                draft = new Draft(group, line.substring(TITLE.length()).strip(), lineNo);
                continue;
            }
            if (sharedBody != null) {
                sharedBody.append(line).append('\n');
                continue;
            }
            if (draft == null) {
                if (!line.isBlank()) {
                    throw new IllegalArgumentException(lineNo + "줄: 제목(### ) 없는 텍스트입니다.");
                }
                continue;
            }
            draft.line(line, lineNo);
        }
        if (draft != null) {
            out.add(draft.done(shared));
        }
        return out;
    }

    /** 읽는 중인 예제 하나. */
    private static final class Draft {
        final String group;
        final String title;
        final int line;
        final StringBuilder description = new StringBuilder();
        final List<String> uses = new ArrayList<>();
        final StringBuilder prep = new StringBuilder();
        final StringBuilder code = new StringBuilder();
        final StringBuilder run = new StringBuilder();
        StringBuilder current;
        boolean head = true;
        boolean sawCode;
        boolean js;

        Draft(String group, String title, int line) {
            this.group = group;
            this.title = title;
            this.line = line;
        }

        void line(String text, int lineNo) {
            if (head && text.startsWith(DESCRIPTION)) {
                if (description.length() > 0) {
                    description.append(' ');
                }
                description.append(text.substring(DESCRIPTION.length()).strip());
                return;
            }
            String marker = text.strip();
            if (marker.startsWith(PREP) && current != code) {
                head = false;
                current = prep;
                for (String name : marker.substring(PREP.length()).split(NAME_SEPARATOR)) {
                    if (!name.isBlank()) {
                        uses.add(name.strip());
                    }
                }
                return;
            }
            if (marker.equals(CODE) || marker.equals(JS)) {
                if (sawCode) {
                    throw new IllegalArgumentException(lineNo + "줄: 「" + title + "」 에 코드 영역이 두 번 나옵니다.");
                }
                head = false;
                sawCode = true;
                js = marker.equals(JS);
                current = code;
                return;
            }
            if (marker.equals(RUN)) {
                head = false;
                current = run;
                return;
            }
            if (current == null) {
                if (text.isBlank()) {
                    return;
                }
                throw new IllegalArgumentException(lineNo + "줄: 「" + title + "」 에서 영역 표시(--- 준비 · --- 코드 · --- js · --- 실행) 앞에 텍스트가 있습니다.");
            }
            current.append(text).append('\n');
        }

        Example done(Map<String, StringBuilder> shared) {
            String codeText = trimBlankLines(code.toString());
            if (!sawCode || codeText.isEmpty()) {
                throw new IllegalArgumentException(line + "줄: 「" + title + "」 에 코드 영역이 없습니다.");
            }
            if (js && !run.isEmpty()) {
                throw new IllegalArgumentException(line + "줄: 「" + title + "」 js 예제에는 실행 영역을 둘 수 없습니다.");
            }
            StringBuilder prepText = new StringBuilder();
            for (String name : uses) {
                StringBuilder body = shared.get(name);
                if (body == null) {
                    throw new IllegalArgumentException(line + "줄: 「" + title + "」 의 준비 블록 「" + name + "」 이 없습니다.");
                }
                append(prepText, trimBlankLines(body.toString()));
            }
            append(prepText, trimBlankLines(prep.toString()));
            return new Example(group, title, description.toString(), prepText.toString(), codeText, js, trimBlankLines(run.toString()), line);
        }

        private static void append(StringBuilder out, String block) {
            if (block.isEmpty()) {
                return;
            }
            if (out.length() > 0) {
                out.append("\n\n");
            }
            out.append(block);
        }
    }

    /** 앞뒤 빈 줄만 뗀다(줄 안 들여쓰기는 둔다). */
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
        StringBuilder out = new StringBuilder();
        for (int i = start; i < end; i++) {
            if (i > start) {
                out.append('\n');
            }
            out.append(lines[i].stripTrailing());
        }
        return out.toString();
    }
}
