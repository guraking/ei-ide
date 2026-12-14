package local.bootservers.jsp;

/**
 * JSP 글을 조각으로 자른다: HTML 글, JSP 주석, 지시문(이름 · 속성 · 값), 스크립틀릿 · 식 · 선언, EL.
 * 조각 하나는 (글, 자리, 상태)만으로 정해지므로 아무 조각 처음에서나 그 상태로 다시 시작할 수 있다.
 * 인텔리제이 클래스를 쓰지 않는다(JspScanCheck 로 점검).
 */
public final class JspScan {

    public static final int END = -1;
    public static final int HTML = 0;
    /** {@code <%-- … --%>} */
    public static final int COMMENT = 1;
    /** {@code <%@} */
    public static final int DIRECTIVE_START = 2;
    public static final int DIRECTIVE_NAME = 3;
    public static final int ATTR_NAME = 4;
    public static final int ATTR_EQ = 5;
    /** 따옴표까지 든 속성 값. */
    public static final int ATTR_VALUE = 6;
    public static final int SPACE = 7;
    /** {@code %>} */
    public static final int CLOSE = 8;
    /** {@code <%} */
    public static final int SCRIPTLET_START = 9;
    /** {@code <%=} */
    public static final int EXPRESSION_START = 10;
    /** {@code <%!} */
    public static final int DECLARATION_START = 11;
    public static final int JAVA = 12;
    /** <code>${</code> */
    public static final int EL_START = 13;
    public static final int EL_BODY = 14;
    /** <code>}</code> */
    public static final int EL_END = 15;
    public static final int BAD = 16;
    /** script 태그 안 글 한 줄(색 칠하기용으로 나눌 때만 나온다). */
    public static final int SCRIPT_TEXT = 17;
    /** style 태그 안 글 한 줄(색 칠하기용으로 나눌 때만 나온다). */
    public static final int STYLE_TEXT = 18;

    private static final int MODE_MASK = 7;
    private static final int M_HTML = 0;
    private static final int M_DIRECTIVE_NAME = 1;
    private static final int M_DIRECTIVE = 2;
    private static final int M_JAVA = 3;
    private static final int M_EL = 4;

    private static final int CONTEXT_SHIFT = 3;
    private static final int C_NONE = 0;
    private static final int C_SCRIPT_TAG = 1;
    private static final int C_SCRIPT = 2;
    private static final int C_STYLE_TAG = 3;
    private static final int C_STYLE = 4;
    /**
     * 자바스크립트가 아닌 script(type="text/template" 등)의 여는 태그와 안 글. 안 글은 HTML 조각으로 낸다.
     * script 여는 태그는 C_SCRIPT_TAG 로 시작하고, 태그 안에서 자바스크립트가 아닌 type 을 읽은 자리에서 C_PLAIN_SCRIPT_TAG 가 된다.
     */
    private static final int C_PLAIN_SCRIPT_TAG = 5;
    private static final int C_PLAIN_SCRIPT = 6;
    private static final int C_HTML_COMMENT = 7;

    private static final String JSP_OPEN = "<%";
    private static final String JSP_CLOSE = "%>";
    private static final String COMMENT_OPEN = "<%--";
    private static final String COMMENT_CLOSE = "--%>";
    private static final String EL_OPEN = "${";
    private static final String HTML_COMMENT_OPEN = "<!--";
    private static final String HTML_COMMENT_CLOSE = "-->";
    private static final String SCRIPT = "script";
    private static final String STYLE = "style";
    private static final String TYPE = "type";
    /** script 의 type 값에 이 가운데 하나가 들면 자바스크립트로 본다. type 이 없어도 자바스크립트다. */
    private static final String[] JS_TYPES = {"javascript", "ecmascript", "module", "babel", "jsx"};

    private final boolean split;
    private CharSequence buffer;
    private int end;
    private int position;
    private int state;
    private int kind;
    private int tokenStart;
    private int tokenState;

    /** @param split script · style 안 글을 줄 단위 SCRIPT_TEXT · STYLE_TEXT 로 나눈다(색 칠하기용). */
    public JspScan(boolean split) {
        this.split = split;
    }

    public void start(CharSequence buffer, int start, int end, int state) {
        this.buffer = buffer;
        this.end = end;
        this.position = start;
        this.state = state;
        advance();
    }

    public int kind() {
        return kind;
    }

    public int tokenStart() {
        return tokenStart;
    }

    public int tokenEnd() {
        return position;
    }

    /** 지금 조각 처음의 상태. 이 값과 tokenStart 로 start 를 부르면 같은 조각부터 다시 나온다. */
    public int state() {
        return tokenState;
    }

    public void advance() {
        tokenStart = position;
        tokenState = state;
        if (position >= end) {
            kind = END;
            return;
        }
        switch (state & MODE_MASK) {
            case M_DIRECTIVE_NAME, M_DIRECTIVE -> directive();
            case M_JAVA -> java();
            case M_EL -> el();
            default -> html();
        }
    }

    private int context() {
        return state >> CONTEXT_SHIFT;
    }

    private void set(int mode, int context) {
        state = mode | (context << CONTEXT_SHIFT);
    }

    private void html() {
        int context = context();
        if (startsWith(position, COMMENT_OPEN)) {
            int close = indexOf(COMMENT_CLOSE, position + COMMENT_OPEN.length());
            position = close < 0 ? end : close + COMMENT_CLOSE.length();
            kind = COMMENT;
            return;
        }
        if (startsWith(position, JSP_OPEN)) {
            position += JSP_OPEN.length();
            char next = position < end ? buffer.charAt(position) : 0;
            if (next == '@') {
                position++;
                kind = DIRECTIVE_START;
                set(M_DIRECTIVE_NAME, context);
                return;
            }
            if (next == '=') {
                position++;
                kind = EXPRESSION_START;
            } else if (next == '!') {
                position++;
                kind = DECLARATION_START;
            } else {
                kind = SCRIPTLET_START;
            }
            set(M_JAVA, context);
            return;
        }
        if (startsWith(position, EL_OPEN)) {
            position += EL_OPEN.length();
            kind = EL_START;
            set(M_EL, context);
            return;
        }
        text(context);
    }

    /** HTML 글 한 조각: 다음 JSP 조각 앞까지. 나눌 때는 script · style 경계와 그 안의 줄 끝에서도 끊는다. */
    private void text(int context) {
        kind = context == C_SCRIPT ? SCRIPT_TEXT : context == C_STYLE ? STYLE_TEXT : HTML;
        int i = position;
        while (i < end) {
            char c = buffer.charAt(i);
            if (c == '<') {
                if (startsWith(i, JSP_OPEN)) break;
                int next = split ? boundary(i, context) : -1;
                if (next >= 0) {
                    if (kind != HTML) {
                        // script · style 안 글은 닫는 태그 앞에서 끝난다. 닫는 태그는 다음 HTML 조각이다.
                        context = next;
                        if (i > position) break;
                        kind = HTML;
                    }
                    context = next;
                }
            } else if (context == C_SCRIPT_TAG && Character.isWhitespace(c) && plainType(i + 1)) {
                context = C_PLAIN_SCRIPT_TAG;
            } else if (c == '\\' && startsWith(i + 1, EL_OPEN)) {
                // \${ 는 EL 이 아니다.
                i += EL_OPEN.length();
            } else if (c == '$' && startsWith(i, EL_OPEN)) {
                break;
            } else if (c == '>' && (context == C_SCRIPT_TAG || context == C_STYLE_TAG || context == C_PLAIN_SCRIPT_TAG)) {
                context = context == C_SCRIPT_TAG ? C_SCRIPT : context == C_STYLE_TAG ? C_STYLE : C_PLAIN_SCRIPT;
                i++;
                break;
            } else if (c == '-' && context == C_HTML_COMMENT && startsWith(i, HTML_COMMENT_CLOSE)) {
                context = C_NONE;
                i += HTML_COMMENT_CLOSE.length() - 1;
            } else if (c == '\n' && kind != HTML) {
                i++;
                break;
            }
            i++;
        }
        position = Math.min(i, end);
        set(M_HTML, context);
    }

    /** i 자리의 「<」 가 문맥을 바꾸면 새 문맥, 아니면 -1. */
    private int boundary(int i, int context) {
        switch (context) {
            case C_NONE:
                if (startsWith(i, HTML_COMMENT_OPEN)) return C_HTML_COMMENT;
                if (opensTag(i + 1, SCRIPT)) return C_SCRIPT_TAG;
                if (opensTag(i + 1, STYLE)) return C_STYLE_TAG;
                return -1;
            case C_SCRIPT, C_PLAIN_SCRIPT:
                return closesTag(i, SCRIPT) ? C_NONE : -1;
            case C_STYLE:
                return closesTag(i, STYLE) ? C_NONE : -1;
            default:
                return -1;
        }
    }

    private boolean opensTag(int from, String name) {
        if (!regionMatches(from, name)) return false;
        int after = from + name.length();
        if (after >= end) return false;
        char c = buffer.charAt(after);
        return c == '>' || c == '/' || Character.isWhitespace(c);
    }

    private boolean closesTag(int i, String name) {
        return i + 1 < end && buffer.charAt(i + 1) == '/' && regionMatches(i + 2, name);
    }

    /**
     * from 에서 type 속성이 시작하고 그 값이 자바스크립트가 아닌지. 값이 이 조각 안에서 끝나야 한다
     * (JSP 조각이 끼거나 닫는 따옴표가 없으면 정하지 않는다. 읽어 본 글자가 모두 이 조각에 들어야 편집기가 고친 곳부터만 다시 읽을 수 있다).
     */
    private boolean plainType(int from) {
        if (!regionMatches(from, TYPE)) return false;
        int i = skipSpace(from + TYPE.length());
        if (i >= end || buffer.charAt(i) != '=') return false;
        i = skipSpace(i + 1);
        if (i >= end) return false;
        char quote = buffer.charAt(i);
        boolean quoted = quote == '"' || quote == '\'';
        int start = quoted ? i + 1 : i;
        int stop = start;
        while (stop < end) {
            char c = buffer.charAt(stop);
            if (quoted ? c == quote : Character.isWhitespace(c) || c == '>') break;
            if (c == '>' || startsWith(stop, JSP_OPEN) || startsWith(stop, EL_OPEN)) return false;
            stop++;
        }
        if (quoted && stop >= end) return false;
        String value = buffer.subSequence(start, stop).toString().toLowerCase();
        if (value.isEmpty()) return false;
        for (String js : JS_TYPES) {
            if (value.contains(js)) return false;
        }
        return true;
    }

    private int skipSpace(int i) {
        while (i < end && Character.isWhitespace(buffer.charAt(i))) i++;
        return i;
    }

    private void directive() {
        int context = context();
        char c = buffer.charAt(position);
        if (Character.isWhitespace(c)) {
            while (position < end && Character.isWhitespace(buffer.charAt(position))) position++;
            kind = SPACE;
            return;
        }
        if (startsWith(position, JSP_CLOSE)) {
            position += JSP_CLOSE.length();
            kind = CLOSE;
            set(M_HTML, context);
            return;
        }
        if (c == '<') {
            // 닫히지 않은 지시문이 뒤의 글을 삼키지 않게 여기서 끝낸다.
            set(M_HTML, context);
            html();
            return;
        }
        if (nameStart(c)) {
            while (position < end && namePart(buffer.charAt(position))) position++;
            boolean first = (state & MODE_MASK) == M_DIRECTIVE_NAME;
            kind = first ? DIRECTIVE_NAME : ATTR_NAME;
            set(M_DIRECTIVE, context);
            return;
        }
        set(M_DIRECTIVE, context);
        if (c == '=') {
            position++;
            kind = ATTR_EQ;
            return;
        }
        if (c == '"' || c == '\'') {
            position++;
            while (position < end) {
                char d = buffer.charAt(position);
                if (d == '\n' || startsWith(position, JSP_CLOSE)) break;
                position++;
                if (d == c) break;
            }
            kind = ATTR_VALUE;
            return;
        }
        position++;
        kind = BAD;
    }

    private void java() {
        int context = context();
        if (startsWith(position, JSP_CLOSE)) {
            position += JSP_CLOSE.length();
            kind = CLOSE;
            set(M_HTML, context);
            return;
        }
        int close = indexOf(JSP_CLOSE, position);
        position = close < 0 ? end : close;
        kind = JAVA;
    }

    private void el() {
        int context = context();
        if (buffer.charAt(position) == '}') {
            position++;
            kind = EL_END;
            set(M_HTML, context);
            return;
        }
        boolean closed = false;
        while (position < end) {
            char c = buffer.charAt(position);
            if (c == '}') {
                closed = true;
                break;
            }
            if (startsWith(position, JSP_OPEN) || startsWith(position, EL_OPEN)) break;
            if (c == '"' || c == '\'') {
                position = stringEnd(position, c);
            } else {
                position++;
            }
        }
        kind = EL_BODY;
        if (!closed) {
            set(M_HTML, context);
        }
        if (position == tokenStart) {
            // 닫히지 않은 채 다른 JSP 조각이 바로 오면 HTML 로 돌아가 그 조각을 읽는다.
            html();
        }
    }

    /**
     * from 의 따옴표로 시작한 EL 글이 끝난 다음 자리. 같은 줄에서 닫히지 않으면 그 줄 끝까지를 글로 본다
     * (읽어 본 글자는 모두 이 조각에 든다. 뒤쪽 글이 바뀌어도 앞 조각이 달라지지 않아야 편집기가 고친 곳부터만 다시 읽을 수 있다).
     */
    private int stringEnd(int from, char quote) {
        int i = from + 1;
        while (i < end) {
            char c = buffer.charAt(i);
            if (c == '\n') return i;
            if (c == quote) return i + 1;
            i += c == '\\' ? 2 : 1;
        }
        return end;
    }

    private static boolean nameStart(char c) {
        return Character.isLetter(c) || c == '_';
    }

    private static boolean namePart(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '-' || c == ':' || c == '.';
    }

    private boolean startsWith(int from, String text) {
        if (from + text.length() > end) return false;
        for (int i = 0; i < text.length(); i++) {
            if (buffer.charAt(from + i) != text.charAt(i)) return false;
        }
        return true;
    }

    /** 영문 대소문자를 가리지 않고 from 에서 name 이 나오는지. */
    private boolean regionMatches(int from, String name) {
        if (from + name.length() > end) return false;
        for (int i = 0; i < name.length(); i++) {
            if (Character.toLowerCase(buffer.charAt(from + i)) != name.charAt(i)) return false;
        }
        return true;
    }

    private int indexOf(String text, int from) {
        for (int i = from; i + text.length() <= end; i++) {
            if (startsWith(i, text)) return i;
        }
        return -1;
    }
}
