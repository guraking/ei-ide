package local.bootservers.jsp;

import java.util.List;
import java.util.Map;

/** 지시문 이름과 지시문마다 쓸 수 있는 속성(JSP 2.3 · 3.x 명세). */
public final class JspDirectiveNames {

    public static final String PAGE = "page";
    public static final String INCLUDE = "include";
    public static final String TAGLIB = "taglib";
    public static final String TAG = "tag";
    public static final String ATTRIBUTE = "attribute";
    public static final String VARIABLE = "variable";

    public static final String FILE = "file";
    public static final String URI = "uri";
    public static final String TAGDIR = "tagdir";
    public static final String PREFIX = "prefix";
    /** 한 지시문에 여러 번 쓸 수 있는 속성. */
    public static final String REPEATABLE = "import";
    /** JSP 표준 액션({@code <jsp:include>} 등)의 접두어. 선언 없이 쓴다. */
    public static final String JSP_PREFIX = "jsp";

    /** 지시문 이름 → 속성 이름. 순서는 자주 쓰는 것부터. */
    public static final Map<String, List<String>> ATTRIBUTES = Map.of(
            PAGE, List.of("language", "contentType", "pageEncoding", "import", "isELIgnored", "errorPage", "isErrorPage", "session",
                    "trimDirectiveWhitespaces", "buffer", "autoFlush", "extends", "info", "isThreadSafe",
                    "deferredSyntaxAllowedAsLiteral", "errorOnELNotFound"),
            INCLUDE, List.of(FILE),
            TAGLIB, List.of(PREFIX, URI, TAGDIR),
            TAG, List.of("pageEncoding", "body-content", "import", "isELIgnored", "trimDirectiveWhitespaces", "dynamic-attributes",
                    "display-name", "description", "language", "example", "small-icon", "large-icon",
                    "deferredSyntaxAllowedAsLiteral", "errorOnELNotFound"),
            ATTRIBUTE, List.of("name", "required", "type", "rtexprvalue", "fragment", "description",
                    "deferredValue", "deferredValueType", "deferredMethod", "deferredMethodSignature"),
            VARIABLE, List.of("name-given", "name-from-attribute", "alias", "variable-class", "declare", "scope", "description"));

    /** 값이 정해진 속성: 속성 이름 → 고를 수 있는 값. */
    public static final Map<String, List<String>> VALUES = Map.ofEntries(
            Map.entry("language", List.of("java")),
            Map.entry("contentType", List.of("text/html; charset=UTF-8", "application/json; charset=UTF-8", "text/xml; charset=UTF-8")),
            Map.entry("pageEncoding", List.of("UTF-8", "EUC-KR")),
            Map.entry("isELIgnored", List.of("false", "true")),
            Map.entry("isErrorPage", List.of("true", "false")),
            Map.entry("session", List.of("false", "true")),
            Map.entry("trimDirectiveWhitespaces", List.of("true", "false")),
            Map.entry("autoFlush", List.of("true", "false")),
            Map.entry("isThreadSafe", List.of("true", "false")),
            Map.entry("required", List.of("true", "false")),
            Map.entry("rtexprvalue", List.of("true", "false")),
            Map.entry("fragment", List.of("true", "false")),
            Map.entry("body-content", List.of("scriptless", "tagdependent", "empty")),
            Map.entry("scope", List.of("NESTED", "AT_BEGIN", "AT_END")));

    /** 파일 종류마다 쓸 수 있는 지시문. 태그 파일(.tag · .tagf)에는 page 대신 tag · attribute · variable 을 쓴다. */
    public static List<String> names(boolean tagFile) {
        return tagFile ? List.of(TAG, ATTRIBUTE, VARIABLE, INCLUDE, TAGLIB) : List.of(PAGE, INCLUDE, TAGLIB);
    }

    private JspDirectiveNames() {
    }
}
