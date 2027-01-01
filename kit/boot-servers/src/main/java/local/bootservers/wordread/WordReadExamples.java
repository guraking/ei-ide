package local.bootservers.wordread;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * 「예제 찾기」 로그 · txt 읽기 예제(jar 안 FILES 순서, 파일 하나에 그룹 하나, IntelliJ 클래스 없음). 파일 모양(UTF-8):
 * <pre>
 * ## 그룹 이름
 * --- 파일 app.log            ← 그룹 공통 샘플 파일(없어도 된다). 인코딩을 붙일 수 있다: 「--- 파일 app.log MS949」
 * 샘플 내용
 * ### 예제 제목
 * &gt; 한 줄 설명(여러 줄이면 이어 붙인다)
 * --- 코드
 * static 메서드
 * // 사용
 * 메서드를 부르는 코드
 * --- 파일 app.log            ← 있으면 그룹 공통 파일 대신 이 예제의 파일만 쓴다
 * --- 결과
 * 실행하면 나오는 출력
 * </pre>
 */
public final class WordReadExamples {

    static final int FILE_COUNT = 20;
    static final String FILE = "/wordread/g%02d.txt";
    static final String GROUP = "## ";
    static final String TITLE = "### ";
    static final String DESCRIPTION = "> ";
    static final String CODE = "--- 코드";
    static final String SAMPLE = "--- 파일 ";
    static final String RESULT = "--- 결과";

    /** 샘플 파일 하나. name 은 폴더를 넣을 수 있다(logs/app.log). */
    public record Sample(String name, String charset, String text) {
        @Override
        public String toString() {
            return name;
        }
    }

    public record Example(String group, String title, String description, String code, List<Sample> samples, String result) {
        @Override
        public String toString() {
            return title;
        }
    }

    private WordReadExamples() {
    }

    /** jar 안 예제를 모두 읽는다. 파일이 없거나 모양이 틀리면 IOException · IllegalArgumentException. */
    public static List<Example> load() throws IOException {
        List<Example> out = new ArrayList<>();
        for (int i = 1; i <= FILE_COUNT; i++) {
            out.addAll(load(i));
        }
        return out;
    }

    static List<Example> load(int file) throws IOException {
        String name = String.format(FILE, file);
        try (InputStream in = WordReadExamples.class.getResourceAsStream(name)) {
            if (in == null) {
                throw new IOException("jar 안에 " + name + " 가 없습니다.");
            }
            try {
                return parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(name + " " + e.getMessage(), e);
            }
        }
    }

    /** 예제 글을 읽는다. 모양이 틀리면 줄 번호와 함께 IllegalArgumentException. */
    static List<Example> parse(String text) {
        List<Example> out = new ArrayList<>();
        Draft common = null;
        Draft draft = null;
        String[] lines = text.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            int lineNo = i + 1;
            if (line.startsWith(GROUP)) {
                if (draft != null) {
                    out.add(draft.done(common));
                    draft = null;
                }
                common = new Draft(line.substring(GROUP.length()).strip(), null, lineNo);
            } else if (line.startsWith(TITLE)) {
                if (common == null) {
                    throw new IllegalArgumentException(lineNo + "줄: 그룹(## ) 없이 예제가 나왔습니다.");
                }
                if (draft != null) {
                    out.add(draft.done(common));
                }
                draft = new Draft(common.group, line.substring(TITLE.length()).strip(), lineNo);
            } else if (draft != null) {
                draft.line(line, lineNo);
            } else if (common != null) {
                common.line(line, lineNo);
            } else if (!line.isBlank()) {
                throw new IllegalArgumentException(lineNo + "줄: 그룹(## ) 없는 텍스트입니다.");
            }
        }
        if (draft != null) {
            out.add(draft.done(common));
        }
        return out;
    }

    private static final class Draft {
        final String group;
        /** 그룹 공통 파일만 담는 자리면 null. */
        final String title;
        final int line;
        final StringBuilder description = new StringBuilder();
        final StringBuilder code = new StringBuilder();
        final StringBuilder result = new StringBuilder();
        final List<Sample> samples = new ArrayList<>();
        private String sampleName;
        private String sampleCharset;
        private StringBuilder sampleText;
        private StringBuilder current;

        Draft(String group, String title, int line) {
            this.group = group;
            this.title = title;
            this.line = line;
        }

        void line(String text, int lineNo) {
            if (text.startsWith(SAMPLE)) {
                closeSample();
                String[] words = text.substring(SAMPLE.length()).strip().split("\\s+");
                sampleName = words[0];
                sampleCharset = words.length > 1 ? words[1] : StandardCharsets.UTF_8.name();
                if (words.length > 2 || sampleName.isEmpty() || !Charset.isSupported(sampleCharset)) {
                    throw new IllegalArgumentException(lineNo + "줄: 파일은 「--- 파일 이름」 이나 「--- 파일 이름 인코딩」 으로 씁니다: " + text);
                }
                sampleText = new StringBuilder();
                current = sampleText;
                return;
            }
            if (title != null && (text.strip().equals(CODE) || text.strip().equals(RESULT))) {
                closeSample();
                current = text.strip().equals(CODE) ? code : result;
                return;
            }
            if (current == null && title != null && text.startsWith(DESCRIPTION)) {
                description.append(description.length() == 0 ? "" : " ").append(text.substring(DESCRIPTION.length()).strip());
                return;
            }
            if (current == null) {
                if (text.isBlank()) {
                    return;
                }
                throw new IllegalArgumentException(lineNo + "줄: 영역 표시(--- 코드 · --- 파일 · --- 결과) 앞에 텍스트가 있습니다.");
            }
            current.append(text).append('\n');
        }

        private void closeSample() {
            if (sampleText != null) {
                samples.add(new Sample(sampleName, sampleCharset, trimEnd(sampleText.toString())));
                sampleText = null;
            }
        }

        Example done(Draft common) {
            closeSample();
            common.closeSample();
            String codeText = trimEnd(code.toString());
            if (codeText.isBlank()) {
                throw new IllegalArgumentException(line + "줄: 「" + title + "」 에 코드 영역이 없습니다.");
            }
            List<Sample> files = samples.isEmpty() ? common.samples : samples;
            if (files.isEmpty()) {
                throw new IllegalArgumentException(line + "줄: 「" + title + "」 에 샘플 파일이 없습니다.");
            }
            return new Example(group, title, description.toString(), codeText.stripTrailing(), List.copyOf(files), trimEnd(result.toString()));
        }
    }

    /** 끝의 빈 줄만 뗀다. 내용이 있으면 마지막 줄바꿈 하나는 남긴다. */
    static String trimEnd(String text) {
        int end = text.length();
        while (end > 0 && (text.charAt(end - 1) == '\n')) {
            end--;
        }
        return end == 0 ? "" : text.substring(0, end) + "\n";
    }
}
