package local.bootservers.filebench;

import local.bootservers.lambda.LambdaBench;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 「예제 찾기」 파일 처리의 실행(IntelliJ 클래스 없음). 「예제 찾기」 람다 실행기(LambdaBench)로 돌린다.
 * 실행기가 만든 임시 폴더가 작업 폴더라서, 샘플 파일을 거기에 쓰고 준비 → 사용 코드를 돌린 뒤 폴더에 남은 파일을 함께 돌려준다.
 */
public final class FileBench {

    static final String HELPERS = "/filebench/helpers.txt";
    private static final String FILE_EVENT = "moaFile";
    /** 자바 문자열 상수 한도(UTF-8 65,535 바이트)보다 넉넉히 작게. */
    private static final int LITERAL_CHUNK = 10_000;
    /** 샘플 파일 전체 글자 수 한도. javac 상수 풀 · 메서드 크기 한도 안쪽이다. */
    static final int SAMPLE_LIMIT = 500_000;
    private static final Pattern IMPORT = Pattern.compile("import\\s+(static\\s+)?[\\w.]+(\\.\\*)?\\s*;.*");
    private static final Pattern PLACE = Pattern.compile("(준비|작업대) (\\d+)줄");

    /** 실행 뒤 작업 폴더의 파일 하나. info 는 「UTF-8 · 123 byte」, 빈 폴더는 path 가 / 로 끝난다. */
    public record OutFile(String path, String info, String text) {
        @Override
        public String toString() {
            return path + " (" + info + ")";
        }
    }

    /** result 는 미리 돌린 결과를 읽어 온 것이면 null. */
    public record Output(String text, List<OutFile> files, LambdaBench.Result result) {
    }

    /** 메서드 영역 맨 앞의 import 줄과 나머지. body 는 import 줄을 빈 줄로 바꿔 줄 번호가 영역과 같다. lines 는 import 가 있던 줄 번호(1부터). */
    public record Members(List<String> imports, List<Integer> lines, String body) {
    }

    /** 엮은 코드와, 파일 줄 번호 · 준비 영역 줄 번호를 화면 영역의 줄로 돌리는 데 쓰는 첫 줄 번호들. */
    record Harness(String imports, String helpers, String prep, Members members, int importStart, int memberStart, int memberLines,
                   int setupStart, int setupLines, int usageStart, int usageLines) {
        String map(String text) {
            Matcher m = PLACE.matcher(text);
            StringBuilder out = new StringBuilder();
            while (m.find()) {
                m.appendReplacement(out, place(m.group(1).equals("준비"), Integer.parseInt(m.group(2))));
            }
            m.appendTail(out);
            return out.toString();
        }

        private String place(boolean prepLine, int line) {
            if (prepLine) {
                if (line >= usageStart && line < usageStart + usageLines) {
                    return "사용 " + (line - usageStart + 1) + "줄";
                }
                if (line >= setupStart && line < setupStart + setupLines) {
                    return "준비 코드 " + (line - setupStart + 1) + "줄";
                }
                return "작업대 코드";
            }
            if (line >= importStart && line < importStart + members.lines().size()) {
                return "메서드 " + members.lines().get(line - importStart) + "줄";
            }
            if (line >= memberStart && line < memberStart + memberLines) {
                return "메서드 " + (line - memberStart + 1) + "줄";
            }
            return "작업대 코드";
        }
    }

    private FileBench() {
    }

    public static Members members(String text) {
        List<String> imports = new ArrayList<>();
        List<Integer> at = new ArrayList<>();
        String[] lines = normalize(text).split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            if (lines[i].isBlank()) {
                continue;
            }
            if (!IMPORT.matcher(lines[i].strip()).matches()) {
                break;
            }
            imports.add(lines[i].strip());
            at.add(i + 1);
            lines[i] = "";
        }
        return new Members(imports, at, String.join("\n", lines));
    }

    private static String normalize(String text) {
        return text.replace("\r\n", "\n").replace('\r', '\n');
    }

    static Harness harness(String membersText, String usage, List<FileExamples.Sample> samples, String setup) throws IOException {
        Members members = members(membersText);
        StringBuilder prep = new StringBuilder("{\n");
        int total = 0;
        for (FileExamples.Sample s : samples) {
            total += s.text().length();
            if (total > SAMPLE_LIMIT) {
                throw new IllegalArgumentException("샘플 파일은 모두 합쳐 " + String.format("%,d", SAMPLE_LIMIT) + "자까지입니다. 큰 파일은 코드에서 그 파일 경로를 바로 읽으세요.");
            }
            String text = normalize(s.text());
            if (s.crlf()) {
                text = text.replace("\n", "\r\n");
            }
            prep.append("moaWrite(").append(literal(s.path())).append(", ").append(literal(s.charset()));
            int from = 0;
            while (from < text.length()) {
                int to = Math.min(text.length(), from + LITERAL_CHUNK);
                if (to < text.length() && Character.isHighSurrogate(text.charAt(to - 1))) {
                    to--;
                }
                prep.append(", ").append(literal(text.substring(from, to)));
                from = to;
            }
            prep.append(");\n");
        }
        prep.append("}\n{\n");
        int setupStart = lines(prep) + 1;
        String setupText = ended(setup);
        prep.append(setupText).append("}\ntry {\n");
        int usageStart = lines(prep) + 1;
        String usageText = ended(usage);
        prep.append(usageText).append("} finally {\nmoaFiles();\n}\n");

        String imports = "import java.io.*;\nimport java.nio.file.*;\nimport java.nio.charset.*;\n"
                + (members.imports().isEmpty() ? "" : String.join("\n", members.imports()) + "\n");
        String body = ended(members.body());
        String helpers = FileExamples.resource(HELPERS) + body;
        // LambdaBench 는 도우미를 맨 뒤(닫는 } 앞)에, import 를 public class 앞에 둔다
        String source = LambdaBench.source(imports, helpers, prep.toString(), "", "").text();
        int memberLines = lines(body);
        int memberStart = lines(source) - memberLines;
        int importStart = lines(source.substring(0, source.indexOf("\npublic class "))) - members.imports().size() + 1;
        return new Harness(imports, helpers, prep.toString(), members, importStart, memberStart, memberLines,
                setupStart, lines(setupText), usageStart, lines(usageText));
    }

    private static String ended(String text) {
        String t = normalize(text);
        return t.isEmpty() || t.endsWith("\n") ? t : t + "\n";
    }

    private static int lines(CharSequence text) {
        return (int) text.chars().filter(c -> c == '\n').count();
    }

    /** 실행기로 돌린다. 코드가 비었거나 샘플이 너무 크면 IllegalArgumentException, java 를 못 띄우면 IOException. */
    public static Output run(LambdaBench.Run run, Path java, String members, String usage, List<FileExamples.Sample> samples, String setup)
            throws IOException {
        if (usage.isBlank()) {
            throw new IllegalArgumentException("사용 코드가 비었습니다. 메서드를 부르는 문장을 넣어 주세요.");
        }
        Harness h = harness(members, usage, samples, setup);
        LambdaBench.Result r = run.execute(java, h.imports(), h.helpers(), h.prep(), "", "");
        List<OutFile> files = new ArrayList<>();
        StringBuilder text = new StringBuilder();
        for (LambdaBench.Event e : r.events()) {
            if (e.kind() == LambdaBench.Kind.VALUE && FILE_EVENT.equals(e.title())) {
                String[] parts = e.text().split("\n", 3);
                files.add(new OutFile(parts[0], parts[1], parts[2]));
                continue;
            }
            if (e.part() == null && r.compiled()) {
                // 컴파일이 됐는데 첫 영역 앞에 나온 글은 javac 경고(사용 중지 API 등)라 결과가 아니다
                continue;
            }
            String line = switch (e.kind()) {
                case TABLE -> (e.title() == null ? "" : e.title() + " ") + e.columns() + " " + e.rows();
                case VALUE -> (e.title() == null ? "" : e.title() + " = ") + e.text();
                default -> e.text();
            };
            text.append(h.map(line)).append('\n');
        }
        return new Output(text.toString(), files, r);
    }

    /** 자바 문자열 리터럴. */
    static String literal(String text) {
        StringBuilder out = new StringBuilder("\"");
        for (char c : text.toCharArray()) {
            switch (c) {
                case '\\' -> out.append("\\\\");
                case '"' -> out.append("\\\"");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < ' ') {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.append('"').toString();
    }

    /**
     * 에디터에 메서드를 넣을 때 파일에 없는 import 만 고른다. 같은 줄 · 같은 패키지의 * 가 있거나,
     * 같은 이름을 다른 패키지에서 이미 import 했으면(더하면 파일이 깨진다) 뺀다.
     */
    public static List<String> missingImports(String document, List<String> imports) {
        List<String> have = new ArrayList<>();
        for (String line : normalize(document).split("\n")) {
            if (IMPORT.matcher(line.strip()).matches()) {
                have.add(importName(line));
            }
        }
        List<String> out = new ArrayList<>();
        for (String line : imports) {
            String name = importName(line);
            int dot = name.lastIndexOf('.');
            boolean known = have.contains(name) || have.contains(name.substring(0, dot) + ".*");
            if (!name.endsWith(".*")) {
                for (String h : have) {
                    known |= h.endsWith(name.substring(dot));
                }
            }
            if (!known && !out.contains(line)) {
                out.add(line);
            }
        }
        return out;
    }

    private static String importName(String line) {
        String name = line.strip().substring("import".length());
        return name.substring(0, name.indexOf(';')).strip().replaceAll("\\s+", " ");
    }

    /** import 를 넣을 자리: 마지막 import 줄 다음, 없으면 package 줄 다음, 그것도 없으면 맨 앞. document 의 줄바꿈은 \n. */
    public static int importOffset(String document) {
        int offset = 0;
        int out = 0;
        for (String line : document.split("\n", -1)) {
            offset += line.length() + 1;
            String s = line.strip();
            if (s.startsWith("package ") || IMPORT.matcher(s).matches()) {
                out = Math.min(offset, document.length());
            } else if (s.startsWith("public class ") || s.startsWith("class ") || s.startsWith("@")) {
                break;
            }
        }
        return out;
    }
}
