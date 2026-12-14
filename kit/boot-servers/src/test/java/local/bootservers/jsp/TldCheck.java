package local.bootservers.jsp;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** Tld(태그 라이브러리 설명 읽기) 자체 점검. 실패하면 예외로 끝난다. */
public final class TldCheck {

    private static final String[] BUNDLED = {"c", "fmt", "sql", "x", "jsp"};

    public static void main(String[] args) throws IOException {
        modern();
        old();
        tagFiles();
        unquote();
        bundled();
        System.out.println("TldCheck 통과");
    }

    private static void modern() throws IOException {
        Tld tld = parse("""
                <?xml version="1.0" encoding="UTF-8"?>
                <taglib xmlns="http://java.sun.com/xml/ns/javaee" version="2.1">
                  <description>설명 안의 <b>글</b></description>
                  <tlib-version>1.2</tlib-version>
                  <short-name>ui</short-name>
                  <uri>http://example.com/ui</uri>
                  <tag>
                    <description>쪽 번호</description>
                    <name>pagination</name>
                    <tag-class>a.b.PaginationTag</tag-class>
                    <body-content>empty</body-content>
                    <attribute><name>paginationInfo</name><required>true</required><rtexprvalue>true</rtexprvalue></attribute>
                    <attribute><name>type</name><required>false</required></attribute>
                    <attribute><name>jsFunction</name></attribute>
                  </tag>
                  <tag>
                    <name>any</name>
                    <dynamic-attributes>true</dynamic-attributes>
                  </tag>
                  <tag-file><name>box</name><path>/WEB-INF/tags/box.tag</path></tag-file>
                  <function><name>length</name></function>
                </taglib>
                """);
        eq("ui", tld.shortName(), "줄임 이름");
        eq(List.of("http://example.com/ui"), tld.uris(), "uri");
        eq(List.of("pagination", "any", "box"), List.copyOf(tld.tags().keySet()), "태그 이름(function 은 태그가 아니다)");
        Tld.Tag pagination = tld.tags().get("pagination");
        eq(List.of("paginationInfo", "type", "jsFunction"), List.copyOf(pagination.attributes().keySet()), "속성 순서");
        eq(true, pagination.attributes().get("paginationInfo").required(), "필수 속성");
        eq(false, pagination.attributes().get("type").required(), "필수 아님");
        eq(false, pagination.attributes().get("jsFunction").required(), "required 가 없으면 필수 아님");
        eq(false, pagination.dynamic(), "정해진 속성만");
        eq(true, tld.tags().get("any").dynamic(), "dynamic-attributes");
        eq(true, tld.tags().get("box").dynamic(), "태그 파일은 속성을 모두 받는다");
    }

    /** JSP 1.1 · 1.2 의 옛 TLD: 밖의 DTD 를 가리키고 이름이 shortname · yes 다. DTD 를 받으러 나가지 않아야 한다. */
    private static void old() throws IOException {
        Tld tld = parse("""
                <?xml version="1.0" encoding="ISO-8859-1" ?>
                <!DOCTYPE taglib PUBLIC "-//Sun Microsystems, Inc.//DTD JSP Tag Library 1.1//EN"
                  "http://unreachable.invalid/dtd/web-jsptaglibrary_1_1.dtd">
                <taglib>
                  <tlibversion>1.0</tlibversion>
                  <shortname>html</shortname>
                  <uri>http://struts.apache.org/tags-html</uri>
                  <tag>
                    <name>text</name>
                    <tagclass>a.TextTag</tagclass>
                    <attribute><name>property</name><required>yes</required></attribute>
                  </tag>
                </taglib>
                """);
        eq("html", tld.shortName(), "옛 shortname");
        eq(true, tld.tags().get("text").attributes().get("property").required(), "required=yes");

        Tld empty = parse("<taglib/>");
        eq("", empty.shortName(), "빈 TLD 의 줄임 이름");
        eq(0, empty.uris().size() + empty.tags().size(), "빈 TLD");

        boolean failed = false;
        try {
            parse("<taglib><tag>");
        } catch (IOException expected) {
            failed = true;
        }
        eq(true, failed, "깨진 TLD 는 IOException");
    }

    private static void tagFiles() {
        Tld.Tag tag = Tld.tagFile("box", """
                <%@ tag body-content="scriptless" pageEncoding="UTF-8" %>
                <%@ attribute name="title" required="true" %>
                <%@ attribute name="width" %>
                <%@ attribute required="true" name="height" rtexprvalue="true"%>
                <%@ taglib prefix="c" uri="http://java.sun.com/jsp/jstl/core" %>
                <%@ variable name-given="x" %>
                <div>${title}</div>
                """);
        eq("box", tag.name(), "태그 파일 이름");
        eq(List.of("title", "width", "height"), List.copyOf(tag.attributes().keySet()), "태그 파일 속성");
        eq(true, tag.attributes().get("title").required(), "필수");
        eq(false, tag.attributes().get("width").required(), "필수 아님");
        eq(true, tag.attributes().get("height").required(), "required 가 name 보다 먼저");
        eq(false, tag.dynamic(), "dynamic-attributes 없음");

        Tld.Tag dynamic = Tld.tagFile("d", "<%@ tag dynamic-attributes=\"attrs\" %><%@ attribute name=\"a\"");
        eq(true, dynamic.dynamic(), "dynamic-attributes 있음");
        eq(List.of("a"), List.copyOf(dynamic.attributes().keySet()), "닫지 않은 마지막 지시문");
        eq(0, Tld.tagFile("e", "").attributes().size(), "빈 태그 파일");
    }

    private static void unquote() {
        eq("a", Tld.unquote("\"a\""), "큰따옴표");
        eq("a", Tld.unquote("'a'"), "작은따옴표");
        eq("a", Tld.unquote("\"a"), "닫지 않음");
        eq("", Tld.unquote("\""), "따옴표 하나");
        eq("", Tld.unquote("\"\""), "빈 값");
        eq("a'", Tld.unquote("\"a'"), "다른 따옴표로 끝남");
        eq("", Tld.unquote(""), "빈 글");
    }

    /** 곁들인 설명은 모두 읽히고, 줄임 이름이 파일 이름과 같고, 자주 쓰는 태그가 들어 있어야 한다. */
    private static void bundled() throws IOException {
        for (String name : BUNDLED) {
            try (InputStream in = TldCheck.class.getResourceAsStream("/jsp/tld/" + name + ".tld")) {
                if (in == null) throw new IllegalStateException("곁들인 설명 없음: " + name);
                Tld tld = Tld.parse(in);
                eq(name, tld.shortName(), "곁들인 설명의 줄임 이름");
                eq(true, !tld.uris().isEmpty() && !tld.tags().isEmpty(), "곁들인 설명의 uri · 태그: " + name);
            }
        }
        try (InputStream in = TldCheck.class.getResourceAsStream("/jsp/tld/c.tld")) {
            Tld core = Tld.parse(in);
            eq(true, core.uris().contains("http://java.sun.com/jsp/jstl/core") && core.uris().contains("jakarta.tags.core"), "core 의 옛 · 새 uri");
            eq(List.of("items", "var", "varStatus", "begin", "end", "step"), List.copyOf(core.tags().get("forEach").attributes().keySet()), "forEach 속성");
            eq(true, core.tags().get("if").attributes().get("test").required(), "if 의 test 는 필수");
        }
    }

    private static Tld parse(String text) throws IOException {
        return Tld.parse(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));
    }

    private static void eq(Object expected, Object actual, String what) {
        if (!expected.equals(actual)) throw new IllegalStateException(what + ": 기대 " + expected + " 실제 " + actual);
    }
}
