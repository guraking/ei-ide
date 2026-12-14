package local.bootservers.jsp;

import java.util.ArrayList;
import java.util.List;

/** JspScan 자체 점검. 실패하면 예외로 끝난다. */
public final class JspScanCheck {

    private static final String[] NAMES = {"HTML", "COMMENT", "<%@", "NAME", "ATTR", "=", "VALUE", "_", "%>", "<%", "<%=", "<%!",
            "JAVA", "${", "EL", "}", "BAD", "JS", "CSS"};

    public static void main(String[] args) {
        directives();
        scripting();
        el();
        comments();
        broken();
        split();
        wholePage();
        edits();
        System.out.println("JspScanCheck 통과");
    }

    private static void directives() {
        eq("[<%@][_][NAME:page][_][ATTR:language][=][VALUE:\"java\"][_][ATTR:pageEncoding][=][VALUE:\"UTF-8\"][%>][HTML:\n<p>]",
                scan("<%@ page language=\"java\" pageEncoding=\"UTF-8\"%>\n<p>"), "page 지시문");
        eq("[<%@][NAME:taglib][_][ATTR:prefix][=][VALUE:'c'][_][ATTR:uri][=][VALUE:\"http://java.sun.com/jsp/jstl/core\"][_][%>]",
                scan("<%@taglib prefix='c' uri=\"http://java.sun.com/jsp/jstl/core\" %>"), "붙여 쓴 taglib · 작은따옴표");
        eq("[<%@][_][NAME:include][_][ATTR:file][=][VALUE:\"/WEB-INF/a.jspf\"][_][%>]",
                scan("<%@ include\n  file=\"/WEB-INF/a.jspf\"\n%>"), "여러 줄 지시문");
        eq("[<%@][_][NAME:page][_][ATTR:contentType][=][VALUE:\"text/html; charset=UTF-8\"][%>]",
                scan("<%@ page contentType=\"text/html; charset=UTF-8\"%>"), "값 안의 빈칸 · 세미콜론");
        eq("[<%@][_][NAME:tag][_][ATTR:body-content][=][VALUE:\"scriptless\"][_][%>]",
                scan("<%@ tag body-content=\"scriptless\" %>"), "이름 안의 -");
    }

    private static void scripting() {
        eq("[<%][JAVA: int a = 1; ][%>]", scan("<% int a = 1; %>"), "스크립틀릿");
        eq("[HTML:<b>][<%=][JAVA: name ][%>][HTML:</b>]", scan("<b><%= name %></b>"), "식");
        eq("[<%!][JAVA: int f() { return 1; } ][%>]", scan("<%! int f() { return 1; } %>"), "선언");
        eq("[<%][%>]", scan("<%%>"), "빈 스크립틀릿");
        eq("[<%][JAVA: if (a > b) { ][%>][HTML:x][<%][JAVA: } ][%>]", scan("<% if (a > b) { %>x<% } %>"), "HTML 을 낀 if");
        eq("[<%][JAVA: String s = \"${x}\"; ][%>]", scan("<% String s = \"${x}\"; %>"), "스크립틀릿 안의 ${ 는 자바");
        eq("[HTML:<a href=\"][<%=][JAVA:url][%>][HTML:\">]", scan("<a href=\"<%=url%>\">"), "속성 값 안의 식");
    }

    private static void el() {
        eq("[HTML:<p>][${][EL:user.name][}][HTML:</p>]", scan("<p>${user.name}</p>"), "EL");
        eq("[HTML:<a href=\"][${][EL:ctx][}][HTML:/a.do\">]", scan("<a href=\"${ctx}/a.do\">"), "속성 값 안의 EL");
        eq("[${][EL:fn:replace(a, '}', \"{\")][}]", scan("${fn:replace(a, '}', \"{\")}"), "글 안의 } 는 닫지 않음");
        eq("[${][}]", scan("${}"), "빈 EL");
        eq("[HTML:\\${a}]", scan("\\${a}"), "\\${ 는 글");
        eq("[HTML:$ {a} $a #{a}]", scan("$ {a} $a #{a}"), "${ 가 아닌 것");
        eq("[${][EL:a ? 'x' : 'y'][}][${][EL:b][}]", scan("${a ? 'x' : 'y'}${b}"), "붙은 EL 둘");
        eq("[${][EL:empty\n list][}]", scan("${empty\n list}"), "여러 줄 EL");
    }

    private static void comments() {
        eq("[COMMENT:<%-- a <% b %> ${c} --%>][HTML:x]", scan("<%-- a <% b %> ${c} --%>x"), "JSP 주석 안은 모두 주석");
        eq("[HTML:<!-- ][${][EL:a][}][HTML: -->]", scan("<!-- ${a} -->"), "HTML 주석 안의 EL 은 EL");
        eq("[COMMENT:<%-- 끝 없음]", scan("<%-- 끝 없음"), "닫히지 않은 주석");
    }

    private static void broken() {
        eq("[<%][JAVA: int a]", scan("<% int a"), "닫히지 않은 스크립틀릿");
        eq("[<%@][_][NAME:page][_][HTML:<div>]", scan("<%@ page <div>"), "닫히지 않은 지시문은 < 에서 끝");
        eq("[<%@][_][NAME:page][_][ATTR:a][=][VALUE:\"x][%>]", scan("<%@ page a=\"x%>"), "닫히지 않은 값");
        eq("[<%@][_][NAME:page][_][ATTR:a][=][VALUE:\"x][_][ATTR:b][=][VALUE:\"y\"][%>]", scan("<%@ page a=\"x\nb=\"y\"%>"),
                "닫히지 않은 값은 줄 끝에서 끝");
        eq("[<%@][_][BAD:?][ATTR:x][%>]", scan("<%@ ?x%>"), "지시문 안의 모르는 글자");
        eq("[${][EL:a ][<%][JAVA: b ][%>]", scan("${a <% b %>"), "닫히지 않은 EL 은 다음 JSP 조각 앞에서 끝");
        eq("[${][EL:a ][${][EL:b][}]", scan("${a ${b}"), "닫히지 않은 EL 뒤의 EL");
        eq("[${][<%][%>]", scan("${<%%>"), "${ 바로 뒤의 스크립틀릿");
        eq("[${][EL:a 'b]", scan("${a 'b"), "닫히지 않은 EL 안의 닫히지 않은 따옴표");
        eq("[HTML:<]", scan("<"), "< 하나");
        eq("[<%]", scan("<%"), "<% 만");
        eq("[<%@]", scan("<%@"), "<%@ 만");
        eq("[${]", scan("${"), "${ 만");
        eq("", scan(""), "빈 글");
    }

    private static void split() {
        eq("[HTML:<script>][JS:\n][JS:var a = '][${][EL:b][}][JS:';\n][HTML:</script>]",
                split("<script>\nvar a = '${b}';\n</script>"), "script 안 글은 줄 단위");
        eq("[HTML:<SCRIPT type=\"text/javascript\">][JS:a][HTML:</SCRIPT>]", split("<SCRIPT type=\"text/javascript\">a</SCRIPT>"),
                "대문자 태그 · type");
        eq("[HTML:<script src=\"][${][EL:c][}][HTML:/a.js\" type=\"text/template\">][HTML:<b>x</b></script>]",
                split("<script src=\"${c}/a.js\" type=\"text/template\"><b>x</b></script>"), "EL 뒤에 온 type");
        eq("[HTML:<script type=\"text/template\">][HTML:<b>x</b></script><i>]", split("<script type=\"text/template\"><b>x</b></script><i>"),
                "자바스크립트가 아닌 script 는 HTML");
        eq("[HTML:<script src=\"][${][EL:c][}][HTML:/a.js\">][HTML:</script>]", split("<script src=\"${c}/a.js\"></script>"),
                "여는 태그 안의 EL");
        eq("[HTML:<style>][CSS:.a { color: red }][HTML:</style>]", split("<style>.a { color: red }</style>"), "style");
        eq("[HTML:<!-- <script> -->x]", split("<!-- <script> -->x"), "HTML 주석 안의 script 는 글");
        eq("[HTML:<scripts>a</scripts>]", split("<scripts>a</scripts>"), "script 로 시작하는 다른 태그");
        eq("[HTML:<script>][JS:if (a) {][<%][JAVA: b ][%>][JS:}][HTML:</script>]", split("<script>if (a) {<% b %>}</script>"),
                "script 안의 스크립틀릿");
        eq("[HTML:<script>][JS:a]", split("<script>a"), "닫히지 않은 script");
        eq("[HTML:<script>x</script>]", scan("<script>x</script>"), "나누지 않을 때는 HTML 한 조각");
    }

    private static void wholePage() {
        String page = """
                <%@ page language="java" contentType="text/html; charset=UTF-8" pageEncoding="UTF-8"%>
                <%@ taglib prefix="c" uri="http://java.sun.com/jsp/jstl/core"%>
                <%-- 목록 화면 --%>
                <!DOCTYPE html>
                <html>
                <head>
                <title><spring:message code="title"/></title>
                <script type="text/javascript" src="${pageContext.request.contextPath}/js/a.js"></script>
                <script>
                  var url = '<c:url value="/list.do"/>';
                  function go(n) { location.href = url + '?page=' + n + '&q=${param.q}'; }
                </script>
                <style> .on { font-weight: bold; } </style>
                </head>
                <body>
                <% String user = (String) session.getAttribute("user"); %>
                <c:forEach var="row" items="${list}" varStatus="s">
                  <tr class="${s.index % 2 == 0 ? 'even' : 'odd'}"><td><%= user %></td><td>${row.name}</td></tr>
                </c:forEach>
                <jsp:include page="/WEB-INF/views/footer.jsp"/>
                </body>
                </html>
                """;
        for (boolean split : new boolean[] {false, true}) {
            List<int[]> tokens = tokens(page, split, 0, 0);
            int at = 0;
            for (int[] token : tokens) {
                check(token[1] == at && token[2] > token[1], "조각이 이어지지 않음: " + at);
                at = token[2];
            }
            check(at == page.length(), "끝까지 읽지 않음");
            // 어느 조각 처음에서 그 상태로 다시 시작해도 남은 조각이 같아야 한다(편집기는 고친 자리 앞 조각부터 다시 읽는다).
            for (int i = 0; i < tokens.size(); i++) {
                int[] from = tokens.get(i);
                List<int[]> again = tokens(page, split, from[1], from[3]);
                check(again.size() == tokens.size() - i, "다시 시작한 조각 수가 다름: " + from[1]);
                for (int j = 0; j < again.size(); j++) {
                    check(java.util.Arrays.equals(again.get(j), tokens.get(i + j)), "다시 시작한 조각이 다름: " + from[1]);
                }
            }
        }
        String text = split(page);
        check(text.contains("[JS:  var url = '<c:url value=\"/list.do\"/>';\n]"), "script 안 줄");
        check(text.contains("[CSS: .on { font-weight: bold; } ]"), "style 안 글");
        check(text.contains("[${][EL:s.index % 2 == 0 ? 'even' : 'odd'][}]"), "EL 안의 따옴표");
    }

    /** 글을 고칠 때 넣어 보는 조각들. */
    private static final String[] EDIT_BITS = {"<%", "%>", "${", "}", "<%@ ", "<%-- ", " --%>", "<script>", "</script>", "<style>", "</style>",
            "\n", "\"", "'", "<", ">", "a", " ", "<c:if test=\"${x}\">", "</c:if>", "<!--", "-->", "=", "page", " type=\"text/template\"",
            "<script ", "type", "\\"};
    private static final int EDIT_ROUNDS = 20000;
    private static final long EDIT_SEED = 20261214L;
    /** 편집기는 고친 자리가 든 조각에서 이만큼 앞 조각부터 다시 읽는다(LexerEditorHighlighter). */
    private static final int EDITOR_BACK = 2;

    /**
     * 편집기가 글을 고칠 때 하는 대로: 고친 자리 앞 조각에서 그 상태로 다시 읽은 것이 처음부터 읽은 것과 같아야 한다.
     * 조각을 정할 때 그 조각 밖의 먼 글자를 미리 보면 여기서 걸린다(뒤를 고쳐도 앞 조각의 색이 안 바뀜).
     */
    private static void edits() {
        java.util.Random random = new java.util.Random(EDIT_SEED);
        StringBuilder text = new StringBuilder("<%@ page pageEncoding=\"UTF-8\"%>\n<script>var a = '${x}';</script>\n<p>${a.b}</p>\n");
        for (int round = 0; round < EDIT_ROUNDS; round++) {
            String before = text.toString();
            List<int[]> old = tokens(before, true, 0, 0);
            int offset = random.nextInt(before.length() + 1);
            int delete = random.nextInt(4) == 0 ? Math.min(before.length() - offset, random.nextInt(12)) : 0;
            String insert = random.nextInt(5) == 0 ? "" : EDIT_BITS[random.nextInt(EDIT_BITS.length)];
            text.replace(offset, offset + delete, insert);
            String after = text.toString();
            int index = 0;
            while (index < old.size() - 1 && old.get(index)[2] <= offset) index++;
            int[] from = old.isEmpty() ? new int[] {0, 0, 0, 0} : old.get(Math.max(0, index - EDITOR_BACK));
            List<int[]> again = tokens(after, true, from[1], from[3]);
            List<int[]> fresh = tokens(after, true, 0, 0);
            int skip = 0;
            while (skip < fresh.size() && fresh.get(skip)[1] < from[1]) skip++;
            boolean same = again.size() == fresh.size() - skip;
            for (int i = 0; same && i < again.size(); i++) {
                same = java.util.Arrays.equals(again.get(i), fresh.get(skip + i));
            }
            check(same, "고친 뒤 다시 읽은 조각이 다름: " + round + "번째, 자리 " + offset + ", 넣은 글 " + insert);
            if (text.length() > 4000) text.setLength(2000);
        }
    }

    private static String scan(String text) {
        return print(text, tokens(text, false, 0, 0));
    }

    private static String split(String text) {
        return print(text, tokens(text, true, 0, 0));
    }

    /** {종류, 처음, 끝, 상태} 들. */
    private static List<int[]> tokens(String text, boolean split, int start, int state) {
        JspScan scan = new JspScan(split);
        scan.start(text, start, text.length(), state);
        List<int[]> result = new ArrayList<>();
        while (scan.kind() != JspScan.END) {
            result.add(new int[] {scan.kind(), scan.tokenStart(), scan.tokenEnd(), scan.state()});
            check(result.size() <= text.length(), "끝나지 않음");
            scan.advance();
        }
        return result;
    }

    private static String print(String text, List<int[]> tokens) {
        StringBuilder out = new StringBuilder();
        for (int[] token : tokens) {
            String name = NAMES[token[0]];
            String body = text.substring(token[1], token[2]);
            boolean fixed = name.equals(body) || name.equals("_");
            out.append('[').append(name);
            if (!fixed) out.append(':').append(body);
            out.append(']');
        }
        return out.toString();
    }

    private static void eq(String expected, String actual, String what) {
        check(expected.equals(actual), what + "\n  기대: " + expected + "\n  실제: " + actual);
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }
}
