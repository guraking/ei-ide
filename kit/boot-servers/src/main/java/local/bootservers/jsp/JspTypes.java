package local.bootservers.jsp;

import com.intellij.psi.TokenType;
import com.intellij.psi.templateLanguages.TemplateDataElementType;
import com.intellij.psi.tree.IElementType;
import com.intellij.psi.tree.IFileElementType;
import com.intellij.psi.tree.OuterLanguageElementType;
import com.intellij.psi.tree.TokenSet;

/** JSP 조각(토큰)과 나무 마디 종류. */
public final class JspTypes {

    public static final IElementType HTML_TEXT = type("HTML_TEXT");
    public static final IElementType COMMENT = type("COMMENT");
    public static final IElementType DIRECTIVE_START = type("DIRECTIVE_START");
    public static final IElementType DIRECTIVE_NAME = type("DIRECTIVE_NAME");
    public static final IElementType ATTR_NAME = type("ATTR_NAME");
    public static final IElementType ATTR_EQ = type("ATTR_EQ");
    public static final IElementType ATTR_VALUE = type("ATTR_VALUE");
    public static final IElementType CLOSE = type("CLOSE");
    public static final IElementType SCRIPTLET_START = type("SCRIPTLET_START");
    public static final IElementType EXPRESSION_START = type("EXPRESSION_START");
    public static final IElementType DECLARATION_START = type("DECLARATION_START");
    public static final IElementType JAVA_CODE = type("JAVA_CODE");
    public static final IElementType EL_START = type("EL_START");
    public static final IElementType EL_BODY = type("EL_BODY");
    public static final IElementType EL_END = type("EL_END");
    /** script · style 안 글. 색 칠하기 렉서에서만 나온다. */
    public static final IElementType SCRIPT_TEXT = type("SCRIPT_TEXT");
    public static final IElementType STYLE_TEXT = type("STYLE_TEXT");

    public static final IElementType DIRECTIVE = type("DIRECTIVE");
    public static final IElementType ATTRIBUTE = type("ATTRIBUTE");
    public static final IElementType SCRIPTING = type("SCRIPTING");
    public static final IElementType EL = type("EL");

    public static final IFileElementType FILE = new IFileElementType("MOA_JSP_FILE", MoaJspLanguage.INSTANCE);
    /** HTML 나무 안에서 JSP 조각이 차지하는 자리. */
    public static final IElementType OUTER = new OuterLanguageElementType("MOA_JSP_OUTER", MoaJspLanguage.INSTANCE);
    /** HTML 나무의 내용: HTML_TEXT 만 이어 HTML 로 읽고, 나머지 조각은 OUTER 로 끼운다. */
    public static final IElementType TEMPLATE_DATA =
            new TemplateDataElementType("MOA_JSP_TEMPLATE_DATA", MoaJspLanguage.INSTANCE, HTML_TEXT, OUTER);

    public static final TokenSet COMMENTS = TokenSet.create(COMMENT);
    public static final TokenSet STRINGS = TokenSet.create(ATTR_VALUE);
    public static final TokenSet SCRIPTING_STARTS = TokenSet.create(SCRIPTLET_START, EXPRESSION_START, DECLARATION_START);

    /** JspScan 의 조각 종류 번호 → 토큰 종류. */
    private static final IElementType[] BY_KIND = {HTML_TEXT, COMMENT, DIRECTIVE_START, DIRECTIVE_NAME, ATTR_NAME, ATTR_EQ, ATTR_VALUE,
            TokenType.WHITE_SPACE, CLOSE, SCRIPTLET_START, EXPRESSION_START, DECLARATION_START, JAVA_CODE, EL_START, EL_BODY, EL_END,
            TokenType.BAD_CHARACTER, SCRIPT_TEXT, STYLE_TEXT};

    private JspTypes() {
    }

    static IElementType byKind(int kind) {
        return kind == JspScan.END ? null : BY_KIND[kind];
    }

    private static IElementType type(String name) {
        return new IElementType("MOA_JSP_" + name, MoaJspLanguage.INSTANCE);
    }
}
