package local.bootservers.jsp;

import com.intellij.lexer.Lexer;
import com.intellij.openapi.editor.DefaultLanguageHighlighterColors;
import com.intellij.openapi.editor.HighlighterColors;
import com.intellij.openapi.editor.JspHighlighterColors;
import com.intellij.openapi.editor.colors.TextAttributesKey;
import com.intellij.openapi.fileTypes.SyntaxHighlighterBase;
import com.intellij.psi.TokenType;
import com.intellij.psi.tree.IElementType;
import org.jetbrains.annotations.NotNull;

import java.util.HashMap;
import java.util.Map;

/**
 * JSP 조각의 색. HTML · script · style · 자바 글은 여기서 칠하지 않고 JspEditorHighlighter 가 그 언어의 색으로 덧칠한다.
 * 색 이름은 IntelliJ 의 JSP 색(Settings ▸ Editor ▸ Color Scheme)과 같아서 테마가 정한 색을 그대로 쓴다.
 */
public final class JspSyntaxHighlighter extends SyntaxHighlighterBase {

    /** {@code ${…}} 안 글. */
    public static final TextAttributesKey EL =
            TextAttributesKey.createTextAttributesKey("MOA_JSP_EL", DefaultLanguageHighlighterColors.TEMPLATE_LANGUAGE_COLOR);

    private static final Map<IElementType, TextAttributesKey> KEYS = new HashMap<>();

    static {
        KEYS.put(JspTypes.COMMENT, JspHighlighterColors.JSP_COMMENT);
        KEYS.put(JspTypes.DIRECTIVE_START, JspHighlighterColors.JSP_DIRECTIVE_STAT_END_MARKER);
        KEYS.put(JspTypes.SCRIPTLET_START, JspHighlighterColors.JSP_DIRECTIVE_STAT_END_MARKER);
        KEYS.put(JspTypes.EXPRESSION_START, JspHighlighterColors.JSP_DIRECTIVE_STAT_END_MARKER);
        KEYS.put(JspTypes.DECLARATION_START, JspHighlighterColors.JSP_DIRECTIVE_STAT_END_MARKER);
        KEYS.put(JspTypes.CLOSE, JspHighlighterColors.JSP_DIRECTIVE_STAT_END_MARKER);
        KEYS.put(JspTypes.EL_START, JspHighlighterColors.JSP_DIRECTIVE_STAT_END_MARKER);
        KEYS.put(JspTypes.EL_END, JspHighlighterColors.JSP_DIRECTIVE_STAT_END_MARKER);
        KEYS.put(JspTypes.DIRECTIVE_NAME, JspHighlighterColors.JSP_ACTION_AND_DIRECTIVE_NAME);
        KEYS.put(JspTypes.ATTR_NAME, JspHighlighterColors.JSP_ATTRIBUTE_NAME);
        KEYS.put(JspTypes.ATTR_VALUE, JspHighlighterColors.JSP_ATTRIBUTE_VALUE);
        KEYS.put(JspTypes.EL_BODY, EL);
        KEYS.put(TokenType.BAD_CHARACTER, HighlighterColors.BAD_CHARACTER);
    }

    @Override
    public @NotNull Lexer getHighlightingLexer() {
        return new JspLexer(true);
    }

    @Override
    public TextAttributesKey @NotNull [] getTokenHighlights(IElementType type) {
        return pack(KEYS.get(type));
    }
}
