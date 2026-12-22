package local.bootservers.jsp;

import java.util.List;

/** ElScan 자체 점검. 실패하면 예외로 끝난다. */
public final class ElScanCheck {

    private static final String[] NAMES = {"_", "ID", "KEY", "NUM", "STR", ".", "[", "]", "(", ")", ":", "OP"};

    public static void main(String[] args) {
        tokens();
        chains();
        caret();
        System.out.println("ElScanCheck 통과");
    }

    private static void tokens() {
        eq("[ID:user][.][ID:name]", scan("user.name"), "속성");
        eq("[KEY:not][_][KEY:empty][_][ID:list][_][KEY:and][_][ID:a][_][OP:>][OP:=][_][NUM:10]", scan("not empty list and a >= 10"), "키워드 · 연산자");
        eq("[ID:fn][:][ID:length][(][ID:list][)]", scan("fn:length(list)"), "함수");
        eq("[ID:list][[][NUM:0][]][.][ID:name]", scan("list[0].name"), "숫자 뒤의 점은 속성");
        eq("[NUM:1.5][_][OP:+][_][NUM:2]", scan("1.5 + 2"), "소수");
        eq("[ID:m][[][STR:'a b'][]][_][KEY:eq][_][STR:\"x\\\"y\"]", scan("m['a b'] eq \"x\\\"y\""), "글");
        eq("[ID:a][_][OP:=][OP:=][_][STR:'x][_][ID:b]", scan("a == 'x\n b"), "닫지 않은 글은 줄 끝까지");
        eq("[ID:a][_][OP:?][_][ID:b][_][:][_][ID:c]", scan("a ? b : c"), "삼항");
    }

    private static void chains() {
        eq("[[NAME:user@0-4, PROPERTY:name@5-9]]", ElScan.chains("user.name").toString().replace("Part[link=", "").replace(", name=", ":")
                .replace(", start=", "@").replace(", end=", "-").replace("]]", "]").replace("], ", ", "), "자리");
        eq("user.name", names("user.name"), "속성");
        eq("list[].name | i", names("list[i].name"), "대괄호 안 사슬은 따로");
        eq("m['key'].x", names("m['key'].x"), "글 키");
        eq("m['key'].x", names("m[\"key\"].x"), "큰따옴표 키");
        eq("user.getName().length() | a.b", names("user.getName().length() + a.b"), "메서드");
        eq("list | pageContext.request.contextPath", names("fn:length(list) > 0 and not empty pageContext.request.contextPath"),
                "함수 이름 · 키워드는 사슬이 아니다");
        eq("a | b", names("a.1 + b"), "점 뒤가 이름이 아니면 거기서 끝");
        eq("a | b", names("a[b"), "닫지 않은 대괄호");
        eq("", names("'user.name' 10"), "글 · 숫자뿐");
        eq("", names(""), "빈 글");
    }

    private static void caret() {
        eq(" ^", at("", 0), "빈 EL");
        eq(" ^us", at("us", 2), "첫 이름을 쓰는 중");
        eq("user ^", at("user.", 5), "점 뒤");
        eq("user ^na", at("user.name", 7), "속성을 쓰는 중(커서 뒤 글은 안 본다)");
        eq("list[].item ^", at("a + list[0].item.", 17), "앞에 다른 식");
        eq("m['k'] ^x", at("m['k'].x", 8), "키 뒤");
        eq("user.getName() ^", at("user.getName().", 15), "메서드 뒤");
        eq(" ^b", at("a eq b", 6), "연산자 뒤 새 이름");
        eq(" ^", at("list[", 5), "대괄호 안 새 이름");
        eq("null", at("a eq 'us", 8), "글 안");
        eq("null", at("a eq 12", 7), "숫자 안");
        eq("null", at("fn:len", 6), "함수 이름");
        eq("null", at("(a + b).", 8), "괄호 식 뒤는 알 수 없다");
        eq("null", at("'a'.", 4), "글 뒤의 점");
        eq(" ^", at("a eq 'x' ", 9), "닫힌 글 뒤");
    }

    private static String at(String text, int caret) {
        ElScan.Caret found = ElScan.caret(text, caret);
        return found == null ? "null" : join(found.parts()) + " ^" + found.prefix();
    }

    private static String names(String text) {
        StringBuilder out = new StringBuilder();
        for (List<ElScan.Part> chain : ElScan.chains(text)) {
            if (out.length() > 0) out.append(" | ");
            out.append(join(chain));
        }
        return out.toString();
    }

    private static String join(List<ElScan.Part> chain) {
        StringBuilder out = new StringBuilder();
        for (ElScan.Part part : chain) {
            switch (part.link()) {
                case NAME -> out.append(part.name());
                case PROPERTY -> out.append('.').append(part.name());
                case KEY -> out.append("['").append(part.name()).append("']");
                case INDEX -> out.append("[]");
                case CALL -> out.append('.').append(part.name()).append("()");
            }
        }
        return out.toString();
    }

    private static String scan(String text) {
        StringBuilder out = new StringBuilder();
        ElScan scan = new ElScan();
        scan.start(text, 0, text.length());
        int at = 0;
        while (scan.kind() != ElScan.END) {
            if (scan.tokenStart() != at || scan.tokenEnd() <= at) throw new AssertionError("조각이 이어지지 않음: " + text);
            at = scan.tokenEnd();
            int kind = scan.kind();
            String name = NAMES[kind];
            boolean bare = kind == ElScan.SPACE || kind >= ElScan.DOT && kind <= ElScan.COLON;
            out.append('[').append(name);
            if (!bare) out.append(':').append(text, scan.tokenStart(), scan.tokenEnd());
            out.append(']');
            scan.advance();
        }
        if (at != text.length()) throw new AssertionError("끝까지 읽지 않음: " + text);
        return out.toString();
    }

    private static void eq(String expected, String actual, String what) {
        if (!expected.equals(actual)) throw new AssertionError(what + "\n  기대: " + expected + "\n  실제: " + actual);
    }
}
