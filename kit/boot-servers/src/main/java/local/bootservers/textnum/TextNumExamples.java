package local.bootservers.textnum;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Java 문자열 · 숫자 작업대 예제(jar 안 FILES 순서, IntelliJ 클래스 없음). 파일 모양(UTF-8):
 * <pre>
 * ## 그룹 이름
 * ### 예제 제목
 * &gt; 한 줄 설명(여러 줄이면 이어 붙인다)
 * @입력 Long v          ← 없으면 String v, 「@입력」 만 쓰면 파라미터 없음
 * @결과 result          ← 없으면 result
 * --- 코드
 * String result = String.format("%,d", v);
 * --- 값
 * 1234567
 * null
 * </pre>
 * 코드 영역은 꼭 있어야 하고, 파라미터가 있으면 값 영역도 있어야 한다. 영역 앞뒤 빈 줄은 뗀다.
 */
public final class TextNumExamples {

    static final int FILE_COUNT = 15;
    static final String FILE = "/textnumbench/g%02d.txt";
    static final String GROUP = "## ";
    static final String TITLE = "### ";
    static final String DESCRIPTION = "> ";
    static final String PARAMS = "@입력";
    static final String RESULTS = "@결과";
    static final String CODE = "--- 코드";
    static final String VALUES = "--- 값";

    public record Example(String group, String title, String description, String params, String results, String code, String values) {
        @Override
        public String toString() {
            return title;
        }
    }

    private TextNumExamples() {
    }

    /** jar 안 예제를 모두 읽는다. 파일이 없거나 모양이 틀리면 IOException · IllegalArgumentException. */
    public static List<Example> load() throws IOException {
        List<Example> out = new ArrayList<>();
        for (int i = 1; i <= FILE_COUNT; i++) {
            String name = String.format(FILE, i);
            try (InputStream in = TextNumExamples.class.getResourceAsStream(name)) {
                if (in == null) {
                    throw new IOException("jar 안에 " + name + " 가 없습니다.");
                }
                try {
                    out.addAll(parse(new String(in.readAllBytes(), StandardCharsets.UTF_8)));
                } catch (IllegalArgumentException e) {
                    throw new IllegalArgumentException(name + " " + e.getMessage(), e);
                }
            }
        }
        return out;
    }

    /** 예제 글을 읽는다. 모양이 틀리면 줄 번호와 함께 IllegalArgumentException. */
    static List<Example> parse(String text) {
        List<Example> out = new ArrayList<>();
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
                if (line.startsWith(GROUP)) {
                    group = line.substring(GROUP.length()).strip();
                    continue;
                }
                if (group == null) {
                    throw new IllegalArgumentException(lineNo + "줄: 그룹(## ) 없이 예제가 나왔습니다.");
                }
                draft = new Draft(group, line.substring(TITLE.length()).strip(), lineNo);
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
            out.add(draft.done());
        }
        return out;
    }

    private static final class Draft {
        final String group;
        final String title;
        final int line;
        final StringBuilder description = new StringBuilder();
        String params = TextNumBench.DEFAULT_PARAMS;
        String results = TextNumBench.DEFAULT_RESULTS;
        final StringBuilder code = new StringBuilder();
        final StringBuilder values = new StringBuilder();
        StringBuilder current;

        Draft(String group, String title, int line) {
            this.group = group;
            this.title = title;
            this.line = line;
        }

        void line(String text, int lineNo) {
            if (current == null && text.startsWith(DESCRIPTION)) {
                description.append(description.length() == 0 ? "" : " ").append(text.substring(DESCRIPTION.length()).strip());
                return;
            }
            if (current == null && text.startsWith(PARAMS)) {
                params = text.substring(PARAMS.length()).strip();
                return;
            }
            if (current == null && text.startsWith(RESULTS)) {
                results = text.substring(RESULTS.length()).strip();
                return;
            }
            if (text.strip().equals(CODE)) {
                current = code;
                return;
            }
            if (text.strip().equals(VALUES)) {
                current = values;
                return;
            }
            if (current == null) {
                if (text.isBlank()) {
                    return;
                }
                throw new IllegalArgumentException(lineNo + "줄: 「" + title + "」 에서 영역 표시(--- 코드 · --- 값) 앞에 텍스트가 있습니다.");
            }
            current.append(text).append('\n');
        }

        Example done() {
            String codeText = trimBlankLines(code.toString());
            String valuesText = trimBlankLines(values.toString());
            if (codeText.isEmpty()) {
                throw new IllegalArgumentException(line + "줄: 「" + title + "」 에 코드 영역이 없습니다.");
            }
            try {
                int count = TextNumBench.params(params).size();
                TextNumBench.results(results);
                TextNumBench.values(valuesText, count);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(line + "줄: 「" + title + "」 " + e.getMessage(), e);
            }
            return new Example(group, title, description.toString(), params, results, codeText, valuesText);
        }
    }

    /** 앞뒤 빈 줄만 뗀다(값 줄의 앞뒤 공백은 그대로 둔다). */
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
        return String.join("\n", java.util.Arrays.copyOfRange(lines, start, end));
    }
}
