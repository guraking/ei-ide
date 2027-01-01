package local.bootservers.filebench;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 「예제 찾기」 파일 처리 예제(jar 안 FILES 순서, IntelliJ 클래스 없음). 파일 모양(UTF-8):
 * <pre>
 * ## 그룹 이름
 * ### 예제 제목
 * &gt; 한 줄 설명(여러 줄이면 이어 붙인다)
 * @의존성 com.github.mwiede:jsch:2.28.0   ← 여러 줄 가능. 있으면 작업대에서 실행하지 않고 미리 돌린 결과만 보인다
 * @필요 SFTP 서버                         ← 실행에 필요한 것(DB · 서버). 있으면 의존성처럼 실행하지 않는다
 * @자바 17                                ← 없으면 8
 * --- 메서드
 * import java.nio.file.Files;
 * static ...
 * --- 사용
 * 메서드를 부르는 문장
 * --- 파일 in/parts.csv MS949 CRLF        ← 실행 전에 만들 샘플 파일. 문자셋은 없으면 UTF-8, 줄바꿈은 없으면 LF
 * 부품번호,부품명
 * --- 준비
 * 샘플 파일을 만든 뒤 · 사용 앞에 도는 문장(zip 만들기, 수정 시각 바꾸기)
 * </pre>
 * 사용 영역은 꼭 있어야 한다. 파일 내용에서 「## 」 「### 」 「--- 」 로 시작하는 줄은 앞에 \ 를 붙여 쓴다.
 */
public final class FileExamples {

    static final List<String> FILES = List.of("read", "csv", "large", "write", "fixed", "charset", "zip", "find", "move", "verify", "batch",
            "sftp", "ssh", "springbatch");
    static final String FILE = "/filebench/%s.txt";
    static final String DEFAULT_CHARSET = "UTF-8";
    static final String BOM_CHARSET = "UTF-8-BOM";
    static final int DEFAULT_JAVA = 8;
    private static final String GROUP = "## ";
    private static final String TITLE = "### ";
    private static final String DESCRIPTION = "> ";
    private static final String DEPENDENCY = "@의존성";
    private static final String NEEDS = "@필요";
    private static final String JAVA = "@자바";
    private static final String SECTION = "--- ";
    private static final String MEMBERS = "--- 메서드";
    private static final String USAGE = "--- 사용";
    private static final String SETUP = "--- 준비";
    private static final String SAMPLE = "--- 파일 ";
    private static final String CRLF = "CRLF";
    private static final String ESCAPE = "\\";

    /** 샘플 파일 하나. charset 은 UTF-8-BOM 도 된다. text 의 줄바꿈은 늘 \n 이고, 쓸 때 crlf 면 \r\n 으로 바꾼다. */
    public record Sample(String path, String charset, boolean crlf, String text) {
        @Override
        public String toString() {
            return path + " (" + charset + (crlf ? " · CRLF" : "") + ")";
        }
    }

    public record Example(String group, String title, String description, List<String> dependencies, String needs, int java, String members, String usage,
                          List<Sample> samples, String setup) {
        /** 작업대에서 바로 돌릴 수 있는지: 라이브러리 · 서버가 필요 없는 예제만. */
        public boolean runnable() {
            return dependencies.isEmpty() && needs.isEmpty();
        }

        @Override
        public String toString() {
            return title;
        }
    }

    private FileExamples() {
    }

    /** jar 안 예제를 모두 읽는다. 파일이 없거나 모양이 틀리면 IOException · IllegalArgumentException. */
    public static List<Example> load() throws IOException {
        List<Example> out = new ArrayList<>();
        for (String file : FILES) {
            String name = String.format(FILE, file);
            try {
                out.addAll(parse(resource(name)));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(name + " " + e.getMessage(), e);
            }
        }
        return out;
    }

    static String resource(String name) throws IOException {
        try (InputStream in = FileExamples.class.getResourceAsStream(name)) {
            if (in == null) {
                throw new IOException("jar 안에 " + name + " 가 없습니다.");
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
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
                } else if (group == null) {
                    throw new IllegalArgumentException(lineNo + "줄: 그룹(## ) 없이 예제가 나왔습니다.");
                } else {
                    draft = new Draft(group, line.substring(TITLE.length()).strip(), lineNo);
                }
            } else if (draft != null) {
                draft.line(line, lineNo);
            } else if (!line.isBlank()) {
                throw new IllegalArgumentException(lineNo + "줄: 제목(### ) 없는 텍스트입니다.");
            }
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
        final List<String> dependencies = new ArrayList<>();
        String needs = "";
        int java = DEFAULT_JAVA;
        final StringBuilder members = new StringBuilder();
        final StringBuilder usage = new StringBuilder();
        final StringBuilder setup = new StringBuilder();
        final List<Sample> heads = new ArrayList<>();
        final List<StringBuilder> bodies = new ArrayList<>();
        StringBuilder current;

        Draft(String group, String title, int line) {
            this.group = group;
            this.title = title;
            this.line = line;
        }

        void line(String text, int lineNo) {
            if (text.startsWith(SECTION)) {
                String head = text.strip();
                if (head.equals(MEMBERS)) {
                    current = members;
                } else if (head.equals(USAGE)) {
                    current = usage;
                } else if (head.equals(SETUP)) {
                    current = setup;
                } else if (head.startsWith(SAMPLE)) {
                    heads.add(sample(head.substring(SAMPLE.length()).strip(), lineNo));
                    current = new StringBuilder();
                    bodies.add(current);
                } else {
                    throw new IllegalArgumentException(lineNo + "줄: 모르는 영역 「" + head + "」. 메서드 · 사용 · 파일 · 준비만 씁니다.");
                }
                return;
            }
            if (current != null) {
                current.append(text.startsWith(ESCAPE + "#") || text.startsWith(ESCAPE + SECTION) ? text.substring(1) : text).append('\n');
                return;
            }
            if (text.startsWith(DESCRIPTION)) {
                description.append(description.length() == 0 ? "" : " ").append(text.substring(DESCRIPTION.length()).strip());
            } else if (text.startsWith(DEPENDENCY)) {
                String dependency = text.substring(DEPENDENCY.length()).strip();
                if (dependency.split(":", -1).length != 3) {
                    throw new IllegalArgumentException(lineNo + "줄: 의존성은 그룹:이름:판 으로 씁니다: " + dependency);
                }
                dependencies.add(dependency);
            } else if (text.startsWith(NEEDS)) {
                needs = text.substring(NEEDS.length()).strip();
            } else if (text.startsWith(JAVA)) {
                java = Integer.parseInt(text.substring(JAVA.length()).strip());
            } else if (!text.isBlank()) {
                throw new IllegalArgumentException(lineNo + "줄: 「" + title + "」 에서 영역 표시(--- ) 앞에 텍스트가 있습니다.");
            }
        }

        private static Sample sample(String head, int lineNo) {
            List<String> words = new ArrayList<>(Arrays.asList(head.split("\\s+")));
            boolean crlf = words.size() > 1 && words.get(words.size() - 1).equals(CRLF);
            if (crlf) {
                words.remove(words.size() - 1);
            }
            String charset = DEFAULT_CHARSET;
            if (words.size() > 1) {
                String last = words.get(words.size() - 1);
                boolean known;
                try {
                    known = last.equals(BOM_CHARSET) || Charset.isSupported(last);
                } catch (IllegalArgumentException e) {
                    known = false;
                }
                if (known) {
                    charset = last;
                    words.remove(words.size() - 1);
                }
            }
            String path = String.join(" ", words);
            if (path.isEmpty() || path.startsWith("/") || path.contains("..") || path.contains(":")) {
                throw new IllegalArgumentException(lineNo + "줄: 샘플 파일은 작업 폴더 아래 경로로 씁니다: " + head);
            }
            return new Sample(path, charset, crlf, "");
        }

        Example done() {
            String usageText = trimBlankLines(usage.toString());
            if (usageText.isEmpty()) {
                throw new IllegalArgumentException(line + "줄: 「" + title + "」 에 사용 영역이 없습니다.");
            }
            if (description.length() == 0) {
                throw new IllegalArgumentException(line + "줄: 「" + title + "」 에 설명(> )이 없습니다.");
            }
            List<Sample> samples = new ArrayList<>();
            for (int i = 0; i < heads.size(); i++) {
                Sample h = heads.get(i);
                String body = trimBlankLines(bodies.get(i).toString());
                samples.add(new Sample(h.path(), h.charset(), h.crlf(), body.isEmpty() ? "" : body + "\n"));
            }
            return new Example(group, title, description.toString(), List.copyOf(dependencies), needs, java, trimBlankLines(members.toString()),
                    usageText, List.copyOf(samples), trimBlankLines(setup.toString()));
        }
    }

    /** 앞뒤 빈 줄만 뗀다(줄 안의 앞뒤 공백은 그대로 둔다). */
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
        return String.join("\n", Arrays.copyOfRange(lines, start, end));
    }
}
