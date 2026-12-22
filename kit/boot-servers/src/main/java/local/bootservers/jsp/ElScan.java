package local.bootservers.jsp;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * EL({@code ${…}} 안 글)을 조각으로 자르고, 「이름.속성[키].메서드()」 로 이어진 사슬을 읽는다.
 * 인텔리제이 클래스를 쓰지 않는다(ElScanCheck 로 점검).
 */
public final class ElScan {

    public static final int END = -1;
    public static final int SPACE = 0;
    public static final int IDENT = 1;
    public static final int KEYWORD = 2;
    public static final int NUMBER = 3;
    public static final int STRING = 4;
    public static final int DOT = 5;
    public static final int LBRACKET = 6;
    public static final int RBRACKET = 7;
    public static final int LPAREN = 8;
    public static final int RPAREN = 9;
    /** 함수 이름의 「fn:length」 가운데 쌍점. */
    public static final int COLON = 10;
    public static final int OPERATOR = 11;

    private static final Set<String> KEYWORDS = Set.of("and", "or", "not", "empty", "eq", "ne", "lt", "gt", "le", "ge",
            "div", "mod", "true", "false", "null", "instanceof");

    /** 사슬의 한 마디가 앞 마디에 붙는 모양. */
    public enum Link {
        /** 사슬의 첫 이름. */
        NAME,
        /** {@code .이름} */
        PROPERTY,
        /** {@code ['이름']} · {@code ["이름"]} */
        KEY,
        /** {@code [0]} · {@code [다른 식]}: 이름을 알 수 없는 꺼내기. */
        INDEX,
        /** {@code .이름(…)} */
        CALL
    }

    /** 사슬의 한 마디. start · end 는 이름(따옴표 뺀 글)이 EL 글 안에서 차지하는 자리. INDEX 는 이름이 빈 글이다. */
    public record Part(Link link, String name, int start, int end) {
    }

    /** 커서 앞의 사슬. parts 는 커서가 놓인 마디 앞까지, prefix 는 그 마디에서 커서 앞까지 쓴 글. */
    public record Caret(List<Part> parts, String prefix) {
    }

    private CharSequence buffer;
    private int end;
    private int position;
    private int tokenStart;
    private int kind;

    public void start(CharSequence buffer, int start, int end) {
        this.buffer = buffer;
        this.end = end;
        this.position = start;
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

    public void advance() {
        tokenStart = position;
        if (position >= end) {
            kind = END;
            return;
        }
        char c = buffer.charAt(position);
        if (Character.isWhitespace(c)) {
            while (position < end && Character.isWhitespace(buffer.charAt(position))) position++;
            kind = SPACE;
        } else if (Character.isJavaIdentifierStart(c)) {
            while (position < end && Character.isJavaIdentifierPart(buffer.charAt(position))) position++;
            kind = KEYWORDS.contains(buffer.subSequence(tokenStart, position).toString()) ? KEYWORD : IDENT;
        } else if (Character.isDigit(c)) {
            while (position < end && (Character.isLetterOrDigit(buffer.charAt(position)) || numberDot(position))) position++;
            kind = NUMBER;
        } else if (c == '"' || c == '\'') {
            position = stringEnd(position, c);
            kind = STRING;
        } else {
            position++;
            kind = switch (c) {
                case '.' -> DOT;
                case '[' -> LBRACKET;
                case ']' -> RBRACKET;
                case '(' -> LPAREN;
                case ')' -> RPAREN;
                case ':' -> COLON;
                default -> OPERATOR;
            };
        }
    }

    /** 숫자 안의 소수점: 바로 뒤가 숫자일 때만 숫자에 든다({@code list[0].name} 의 점은 숫자가 아니다). */
    private boolean numberDot(int at) {
        return buffer.charAt(at) == '.' && at + 1 < end && Character.isDigit(buffer.charAt(at + 1));
    }

    /** 같은 줄에서 닫히지 않은 글은 그 줄 끝까지다(JspScan 과 같은 규칙). */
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

    /** EL 글 안의 사슬 모두(대괄호 · 괄호 안에 든 사슬도 따로 나온다). 함수 이름(fn:length)과 키워드는 사슬이 아니다. */
    public static List<List<Part>> chains(CharSequence text) {
        List<int[]> tokens = tokens(text, text.length());
        List<List<Part>> result = new ArrayList<>();
        for (int i = 0; i < tokens.size(); i++) {
            if (tokens.get(i)[0] == IDENT && !functionName(tokens, i) && !afterDot(tokens, i)) {
                List<Part> chain = new ArrayList<>();
                chain(text, tokens, i, chain);
                result.add(chain);
            }
        }
        return result;
    }

    /** 커서(EL 글 안의 자리) 앞의 사슬. 커서가 글 · 숫자 안이거나 이름을 쓸 자리가 아니면 null. */
    public static Caret caret(CharSequence text, int caret) {
        List<int[]> tokens = tokens(text, caret);
        int last = tokens.size() - 1;
        String prefix = "";
        if (last >= 0 && (tokens.get(last)[0] == IDENT || tokens.get(last)[0] == KEYWORD) && tokens.get(last)[2] == caret) {
            prefix = text.subSequence(tokens.get(last)[1], caret).toString();
            last--;
        } else if (last >= 0 && (tokens.get(last)[0] == STRING || tokens.get(last)[0] == NUMBER) && inside(text, tokens.get(last), caret)) {
            return null;
        }
        if (last < 0 || tokens.get(last)[0] != DOT) {
            return last >= 0 && tokens.get(last)[0] == COLON ? null : new Caret(List.of(), prefix);
        }
        // 점 앞으로 거슬러 올라가 사슬이 시작한 이름을 찾고, 거기서부터 점까지를 사슬로 읽는다.
        int first = chainStart(tokens, last - 1);
        if (first < 0) return null;
        List<Part> chain = new ArrayList<>();
        int next = chain(text, tokens.subList(0, last + 1), first, chain);
        return next == last ? new Caret(chain, prefix) : null;
    }

    /** 닫히지 않은 글 · 방금 닫힌 글 바로 뒤(커서가 따옴표 뒤)인지: 닫힌 글 뒤면 글 밖이다. */
    private static boolean inside(CharSequence text, int[] token, int caret) {
        if (token[0] == NUMBER) return token[2] == caret;
        if (token[2] < caret) return false;
        char quote = text.charAt(token[1]);
        return token[2] - token[1] < 2 || text.charAt(token[2] - 1) != quote;
    }

    private static List<int[]> tokens(CharSequence text, int end) {
        List<int[]> tokens = new ArrayList<>();
        ElScan scan = new ElScan();
        scan.start(text, 0, end);
        while (scan.kind() != END) {
            if (scan.kind() != SPACE) tokens.add(new int[]{scan.kind(), scan.tokenStart(), scan.tokenEnd()});
            scan.advance();
        }
        return tokens;
    }

    private static boolean functionName(List<int[]> tokens, int i) {
        return i + 1 < tokens.size() && tokens.get(i + 1)[0] == COLON || i > 0 && tokens.get(i - 1)[0] == COLON;
    }

    private static boolean afterDot(List<int[]> tokens, int i) {
        return i > 0 && tokens.get(i - 1)[0] == DOT;
    }

    /** from 의 이름으로 시작하는 사슬을 chain 에 담고, 사슬 다음 조각의 번호를 돌려준다. */
    private static int chain(CharSequence text, List<int[]> tokens, int from, List<Part> chain) {
        chain.add(part(text, Link.NAME, tokens.get(from)));
        int i = from + 1;
        while (i < tokens.size()) {
            int kind = tokens.get(i)[0];
            if (kind == DOT && i + 1 < tokens.size() && tokens.get(i + 1)[0] == IDENT) {
                boolean call = i + 2 < tokens.size() && tokens.get(i + 2)[0] == LPAREN;
                chain.add(part(text, call ? Link.CALL : Link.PROPERTY, tokens.get(i + 1)));
                i += 2;
                if (call) {
                    int close = close(tokens, i, LPAREN, RPAREN);
                    if (close < 0) return i;
                    i = close + 1;
                }
            } else if (kind == LBRACKET) {
                int close = close(tokens, i, LBRACKET, RBRACKET);
                if (close < 0) return i;
                int[] key = tokens.get(i + 1);
                if (close == i + 2 && key[0] == STRING && key[2] - key[1] >= 2) {
                    chain.add(new Part(Link.KEY, text.subSequence(key[1] + 1, key[2] - 1).toString(), key[1] + 1, key[2] - 1));
                } else {
                    chain.add(new Part(Link.INDEX, "", tokens.get(i)[1], tokens.get(i)[1]));
                }
                i = close + 1;
            } else {
                break;
            }
        }
        return i;
    }

    /** open 번째 여는 괄호와 짝인 닫는 괄호의 번호. 없으면 -1. */
    private static int close(List<int[]> tokens, int open, int openKind, int closeKind) {
        int depth = 0;
        for (int i = open; i < tokens.size(); i++) {
            int kind = tokens.get(i)[0];
            if (kind == openKind) depth++;
            if (kind == closeKind && --depth == 0) return i;
        }
        return -1;
    }

    /** last(점 바로 앞 조각)에서 끝나는 사슬의 첫 이름 번호. 사슬이 아니면 -1. */
    private static int chainStart(List<int[]> tokens, int last) {
        int i = last;
        while (i >= 0) {
            int kind = tokens.get(i)[0];
            if (kind == RBRACKET || kind == RPAREN) {
                i = open(tokens, i, kind == RBRACKET ? LBRACKET : LPAREN, kind);
                if (i < 0) return -1;
                if (kind == RPAREN) {
                    // 괄호 앞은 메서드 이름이어야 한다.
                    if (i < 1 || tokens.get(i - 1)[0] != IDENT) return -1;
                }
                i--;
            } else if (kind == IDENT) {
                if (i > 0 && tokens.get(i - 1)[0] == DOT) {
                    i -= 2;
                } else {
                    return functionName(tokens, i) ? -1 : i;
                }
            } else {
                return -1;
            }
        }
        return -1;
    }

    private static int open(List<int[]> tokens, int close, int openKind, int closeKind) {
        int depth = 0;
        for (int i = close; i >= 0; i--) {
            int kind = tokens.get(i)[0];
            if (kind == closeKind) depth++;
            if (kind == openKind && --depth == 0) return i;
        }
        return -1;
    }

    private static Part part(CharSequence text, Link link, int[] token) {
        return new Part(link, text.subSequence(token[1], token[2]).toString(), token[1], token[2]);
    }
}
