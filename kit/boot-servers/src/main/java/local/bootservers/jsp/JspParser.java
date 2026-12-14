package local.bootservers.jsp;

import com.intellij.lang.ASTNode;
import com.intellij.lang.PsiBuilder;
import com.intellij.lang.PsiParser;
import com.intellij.psi.tree.IElementType;
import local.bootservers.BootServersBundle;
import org.jetbrains.annotations.NotNull;

/**
 * JSP 나무: 파일 아래에 지시문(속성들) · 스크립팅(스크립틀릿 · 식 · 선언) · EL · 주석 · HTML 글이 나란히 놓인다.
 * 닫는 표시가 없으면 그 마디 끝에 오류를 남긴다.
 */
final class JspParser implements PsiParser {

    @Override
    public @NotNull ASTNode parse(@NotNull IElementType root, @NotNull PsiBuilder builder) {
        PsiBuilder.Marker file = builder.mark();
        while (!builder.eof()) {
            IElementType type = builder.getTokenType();
            if (type == JspTypes.DIRECTIVE_START) {
                directive(builder);
            } else if (JspTypes.SCRIPTING_STARTS.contains(type)) {
                block(builder, JspTypes.SCRIPTING, JspTypes.JAVA_CODE, JspTypes.CLOSE, "jsp.error.unclosed.scripting");
            } else if (type == JspTypes.EL_START) {
                block(builder, JspTypes.EL, JspTypes.EL_BODY, JspTypes.EL_END, "jsp.error.unclosed.el");
            } else {
                builder.advanceLexer();
            }
        }
        file.done(root);
        return builder.getTreeBuilt();
    }

    private static void directive(PsiBuilder builder) {
        PsiBuilder.Marker directive = builder.mark();
        builder.advanceLexer();
        if (builder.getTokenType() == JspTypes.DIRECTIVE_NAME) {
            builder.advanceLexer();
        } else {
            builder.error(BootServersBundle.message("jsp.error.directive.name"));
        }
        while (!builder.eof()) {
            IElementType type = builder.getTokenType();
            if (type == JspTypes.ATTR_NAME) {
                PsiBuilder.Marker attribute = builder.mark();
                builder.advanceLexer();
                if (builder.getTokenType() == JspTypes.ATTR_EQ) {
                    builder.advanceLexer();
                    if (builder.getTokenType() == JspTypes.ATTR_VALUE) {
                        builder.advanceLexer();
                    } else {
                        builder.error(BootServersBundle.message("jsp.error.attribute.value"));
                    }
                } else {
                    builder.error(BootServersBundle.message("jsp.error.attribute.value"));
                }
                attribute.done(JspTypes.ATTRIBUTE);
            } else if (type == JspTypes.ATTR_EQ || type == JspTypes.ATTR_VALUE) {
                builder.error(BootServersBundle.message("jsp.error.attribute.name"));
                builder.advanceLexer();
            } else if (type == com.intellij.psi.TokenType.BAD_CHARACTER) {
                builder.advanceLexer();
            } else {
                break;
            }
        }
        close(builder, JspTypes.CLOSE, "jsp.error.unclosed.directive");
        directive.done(JspTypes.DIRECTIVE);
    }

    private static void block(PsiBuilder builder, IElementType node, IElementType body, IElementType close, String errorKey) {
        PsiBuilder.Marker marker = builder.mark();
        builder.advanceLexer();
        if (builder.getTokenType() == body) {
            builder.advanceLexer();
        }
        close(builder, close, errorKey);
        marker.done(node);
    }

    private static void close(PsiBuilder builder, IElementType close, String errorKey) {
        if (builder.getTokenType() == close) {
            builder.advanceLexer();
        } else {
            builder.error(BootServersBundle.message(errorKey));
        }
    }
}
