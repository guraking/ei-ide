package local.moacomplete;

import java.util.List;

/**
 * 계산기에 보낼 글(Qwen2.5-Coder 저장소 FIM 형식)을 만들고, 받은 글을 커서 자리에 맞게 다듬는다. IntelliJ 클래스를 쓰지 않는다.
 *
 * <pre>
 * &lt;|repo_name|&gt;프로젝트
 * &lt;|file_sep|&gt;다른 파일 경로
 * 다른 파일 앞부분
 * &lt;|file_sep|&gt;지금 파일 경로
 * &lt;|fim_prefix|&gt;커서 앞&lt;|fim_suffix|&gt;커서 뒤&lt;|fim_middle|&gt;
 * </pre>
 * 계산기는 앞 요청과 글 앞부분이 같으면 그만큼을 다시 계산하지 않는다. 그래서 커서 앞 글은 커서에서 일정 길이 앞이 아니라
 * {@link #PREFIX_STEP} 칸 격자에 맞춘 줄 머리에서 시작한다. 커서가 한 칸 안에서 움직이는 동안 시작 자리가 그대로라 캐시가 맞는다.
 */
final class Prompt {
    static final String REPO = "<|repo_name|>";
    static final String FILE_SEP = "<|file_sep|>";
    static final String FIM_PREFIX = "<|fim_prefix|>";
    static final String FIM_SUFFIX = "<|fim_suffix|>";
    static final String FIM_MIDDLE = "<|fim_middle|>";
    /** 커서 앞 글 최대 길이(글자). 1.5B 를 CPU 로 돌리면 처음 읽기가 1000 토큰에 몇 초라 이보다 늘리지 않는다. */
    static final int PREFIX_CHARS = 2400;
    /** 커서 앞 글 시작 자리를 맞추는 격자. 시작 자리는 커서가 이만큼 움직일 때마다 한 번 바뀐다. */
    static final int PREFIX_STEP = 600;
    /** 커서 뒤 글 최대 길이(글자). 커서 뒤는 타자마다 다시 계산하므로 짧게 둔다. */
    static final int SUFFIX_CHARS = 400;
    /** 다른 파일 하나에서 넣는 최대 길이(글자, 파일 머리부터: 패키지 · 필드 · 메서드 이름이 앞에 있다). */
    static final int CONTEXT_FILE_CHARS = 1200;
    /** 다른 파일 모두 합친 최대 길이(글자). */
    static final int CONTEXT_TOTAL_CHARS = 2400;
    /** 남은 한도가 이보다 작으면 다른 파일을 더 넣지 않는다(파일 머리 몇 글자는 도움이 안 된다). */
    static final int CONTEXT_MIN_CHARS = 200;

    private Prompt() {
    }

    /** 다른 파일 하나: 프로젝트 안 상대 경로와 글. */
    record ContextFile(String path, String text) {
    }

    /** 계산기에 보낼 글. lineSuffix 는 커서 뒤 같은 줄의 글(받은 글 다듬기에 쓴다). */
    record Built(String prompt, String lineSuffix, boolean multiline) {
    }

    /**
     * text 의 offset 자리(커서)에 들어갈 글을 묻는 프롬프트.
     * multilineAllowed 가 참이고 커서 줄이 빈 줄이거나 커서 앞이 여는 괄호로 끝나며 커서 뒤가 비었으면 여러 줄로 묻는다.
     */
    static Built build(String project, String path, String text, int offset, List<ContextFile> context, boolean multilineAllowed) {
        if (offset < 0 || offset > text.length()) {
            throw new IllegalArgumentException("커서 자리가 글 밖입니다: " + offset + " / " + text.length());
        }
        int prefixStart = prefixStart(text, offset);
        String prefix = text.substring(prefixStart, offset);
        String suffix = text.substring(offset, suffixEnd(text, offset));

        int lineStart = text.lastIndexOf('\n', offset - 1) + 1;
        int lineEnd = text.indexOf('\n', offset);
        String lineBefore = text.substring(lineStart, offset);
        String lineSuffix = text.substring(offset, lineEnd < 0 ? text.length() : lineEnd);
        boolean multiline = multilineAllowed && lineSuffix.isBlank()
                && (lineBefore.isBlank() || endsWithOpener(lineBefore));

        StringBuilder sb = new StringBuilder();
        sb.append(REPO).append(clean(project)).append('\n');
        int budget = CONTEXT_TOTAL_CHARS;
        for (ContextFile file : context) {
            if (budget < CONTEXT_MIN_CHARS) {
                break;
            }
            String body = head(clean(file.text()), Math.min(CONTEXT_FILE_CHARS, budget));
            if (body.isBlank()) {
                continue;
            }
            budget -= body.length();
            sb.append(FILE_SEP).append(clean(file.path())).append('\n').append(body);
            if (!body.endsWith("\n")) {
                sb.append('\n');
            }
        }
        sb.append(FILE_SEP).append(clean(path)).append('\n');
        sb.append(FIM_PREFIX).append(clean(prefix)).append(FIM_SUFFIX).append(clean(suffix)).append(FIM_MIDDLE);
        return new Built(sb.toString(), lineSuffix, multiline);
    }

    /** 커서 앞 글 시작 자리: offset - PREFIX_CHARS 를 PREFIX_STEP 격자 위로 올린 뒤 그다음 줄 머리. */
    static int prefixStart(String text, int offset) {
        if (offset <= PREFIX_CHARS) {
            return 0;
        }
        int grid = ((offset - PREFIX_CHARS) / PREFIX_STEP + 1) * PREFIX_STEP;
        int nextLine = text.indexOf('\n', grid);
        return nextLine < 0 || nextLine >= offset ? grid : nextLine + 1;
    }

    /** 커서 뒤 글 끝: 최대 SUFFIX_CHARS 글자, 마지막 줄은 줄 끝까지 넣지 않고 그 앞 줄 끝에서 자른다. */
    static int suffixEnd(String text, int offset) {
        int end = Math.min(text.length(), offset + SUFFIX_CHARS);
        if (end == text.length()) {
            return end;
        }
        int lastLine = text.lastIndexOf('\n', end - 1);
        return lastLine > offset ? lastLine + 1 : end;
    }

    private static boolean endsWithOpener(String lineBefore) {
        String t = lineBefore.stripTrailing();
        return t.endsWith("{") || t.endsWith("(") || t.endsWith("[") || t.endsWith(">") || t.endsWith(":");
    }

    /** 글 머리 max 글자. 줄 가운데서 끊기지 않게 마지막 줄 끝에서 자른다(한 줄이 max 보다 길면 그대로 자른다). */
    static String head(String text, int max) {
        if (text.length() <= max) {
            return text;
        }
        int lastLine = text.lastIndexOf('\n', max - 1);
        return lastLine > 0 ? text.substring(0, lastLine + 1) : text.substring(0, max);
    }

    /** 사용자 글 안의 특수 토큰 모양(「<|…|>」)을 깨 계산기가 형식 표시로 읽지 않게 한다. */
    static String clean(String s) {
        return s.replace("<|", "< |");
    }

    /**
     * 계산기가 돌려준 글을 커서 자리에 넣을 모양으로 다듬는다. 넣을 것이 없으면 빈 글.
     * <ul>
     *   <li>한 줄로 물었거나 커서 뒤 같은 줄에 글이 있으면 첫 줄만 남긴다(줄바꿈부터 버림).</li>
     *   <li>끝의 공백 · 빈 줄을 지운다.</li>
     *   <li>커서 뒤 같은 줄 글과 겹치는 꼬리(예: 「foo(|)」에서 받은 「x)」의 「)」)를 지운다.</li>
     * </ul>
     */
    static String tidy(String raw, Built built) {
        String text = raw.replace("\r\n", "\n");
        boolean single = !built.multiline() || !built.lineSuffix().isBlank();
        if (single) {
            int nl = text.indexOf('\n');
            if (nl >= 0) {
                text = text.substring(0, nl);
            }
        }
        text = text.stripTrailing();
        String lineSuffix = built.lineSuffix().stripTrailing();
        if (!lineSuffix.isEmpty()) {
            text = text.substring(0, text.length() - overlap(text, lineSuffix));
        }
        return text.isBlank() ? "" : text;
    }

    /** text 의 꼬리가 suffix 의 머리와 같은 가장 긴 길이. */
    static int overlap(String text, String suffix) {
        for (int len = Math.min(text.length(), suffix.length()); len > 0; len--) {
            if (text.endsWith(suffix.substring(0, len))) {
                return len;
            }
        }
        return 0;
    }
}
