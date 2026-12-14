package local.bootservers.jsp;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 태그 라이브러리 설명(TLD) 하나에서 편집에 쓰는 것만: 줄임 이름 · uri · 태그와 속성. */
public record Tld(String shortName, List<String> uris, Map<String, Tag> tags) {

    /** @param dynamic 적히지 않은 속성도 받는 태그 */
    public record Tag(String name, Map<String, Attr> attributes, boolean dynamic) {
    }

    public record Attr(String name, boolean required) {
    }

    private static final String TRUE = "true";
    private static final String YES = "yes";

    /**
     * TLD 글을 읽는다. 옛 판(JSP 1.1 의 shortname)과 새 판(short-name)을 모두 받는다.
     * 밖의 DTD 는 받아 오지 않는다(인터넷 없는 PC).
     */
    public static Tld parse(InputStream in) throws IOException {
        Document document;
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(false);
            factory.setValidating(false);
            factory.setExpandEntityReferences(false);
            DocumentBuilder builder = factory.newDocumentBuilder();
            builder.setEntityResolver((publicId, systemId) -> new InputSource(new StringReader("")));
            builder.setErrorHandler(null);
            document = builder.parse(in);
        } catch (ParserConfigurationException | SAXException e) {
            throw new IOException(e);
        }
        Element root = document.getDocumentElement();
        String shortName = first(root, "short-name", "shortname");
        List<String> uris = new ArrayList<>();
        Map<String, Tag> tags = new LinkedHashMap<>();
        for (Element child : children(root)) {
            String tagName = child.getTagName();
            if ("uri".equals(tagName)) {
                String uri = child.getTextContent().trim();
                if (!uri.isEmpty()) uris.add(uri);
            } else if ("tag".equals(tagName)) {
                Tag tag = tag(child);
                if (tag != null) tags.put(tag.name(), tag);
            } else if ("tag-file".equals(tagName)) {
                // 태그 파일의 속성은 그 파일 안에 있다. 여기서는 이름만 알고 속성은 모두 받는다.
                String name = first(child, "name");
                if (!name.isEmpty()) tags.put(name, new Tag(name, Map.of(), true));
            }
        }
        return new Tld(shortName, List.copyOf(uris), tags);
    }

    /** 태그 파일(.tag) 글의 {@code <%@ attribute name="…" required="…" %>} 에서 속성을 읽는다. */
    public static Tag tagFile(String name, CharSequence text) {
        Map<String, Attr> attributes = new LinkedHashMap<>();
        boolean dynamic = false;
        JspScan scan = new JspScan(false);
        scan.start(text, 0, text.length(), 0);
        String directive = null;
        String attribute = null;
        String attrName = null;
        boolean required = false;
        while (scan.kind() != JspScan.END) {
            int kind = scan.kind();
            String token = text.subSequence(scan.tokenStart(), scan.tokenEnd()).toString();
            if (kind == JspScan.DIRECTIVE_NAME) {
                directive = token;
                attrName = null;
                required = false;
            } else if (kind == JspScan.ATTR_NAME) {
                attribute = token;
            } else if (kind == JspScan.ATTR_VALUE && directive != null && attribute != null) {
                String value = unquote(token);
                if (JspDirectiveNames.ATTRIBUTE.equals(directive)) {
                    if ("name".equals(attribute)) attrName = value;
                    if ("required".equals(attribute)) required = isTrue(value);
                } else if (JspDirectiveNames.TAG.equals(directive) && "dynamic-attributes".equals(attribute)) {
                    dynamic = true;
                }
                attribute = null;
            } else if (kind == JspScan.CLOSE || kind == JspScan.HTML) {
                if (attrName != null && !attrName.isEmpty()) attributes.put(attrName, new Attr(attrName, required));
                directive = null;
                attrName = null;
            }
            scan.advance();
        }
        if (attrName != null && !attrName.isEmpty()) attributes.put(attrName, new Attr(attrName, required));
        return new Tag(name, attributes, dynamic);
    }

    /** 따옴표를 뗀 속성 값. 닫는 따옴표가 없으면 여는 따옴표만 뗀다. */
    public static String unquote(String token) {
        if (token.isEmpty()) return token;
        char quote = token.charAt(0);
        if (quote != '"' && quote != '\'') return token;
        boolean closed = token.length() > 1 && token.charAt(token.length() - 1) == quote;
        return token.substring(1, closed ? token.length() - 1 : token.length());
    }

    private static Tag tag(Element element) {
        String name = first(element, "name");
        if (name.isEmpty()) return null;
        Map<String, Attr> attributes = new LinkedHashMap<>();
        for (Element child : children(element)) {
            if (!"attribute".equals(child.getTagName())) continue;
            String attrName = first(child, "name");
            if (!attrName.isEmpty()) attributes.put(attrName, new Attr(attrName, isTrue(first(child, "required"))));
        }
        return new Tag(name, attributes, isTrue(first(element, "dynamic-attributes")));
    }

    private static boolean isTrue(String value) {
        return TRUE.equalsIgnoreCase(value) || YES.equalsIgnoreCase(value);
    }

    private static String first(Element parent, String... names) {
        for (Element child : children(parent)) {
            for (String name : names) {
                if (name.equals(child.getTagName())) return child.getTextContent().trim();
            }
        }
        return "";
    }

    private static List<Element> children(Element parent) {
        List<Element> result = new ArrayList<>();
        for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element element) result.add(element);
        }
        return result;
    }
}
