package local.bootservers.jsp;

import com.intellij.extapi.psi.ASTWrapperPsiElement;
import com.intellij.lang.ASTNode;
import com.intellij.lang.ParserDefinition;
import com.intellij.lang.PsiParser;
import com.intellij.lexer.Lexer;
import com.intellij.openapi.project.Project;
import com.intellij.psi.FileViewProvider;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.tree.IElementType;
import com.intellij.psi.tree.IFileElementType;
import com.intellij.psi.tree.TokenSet;
import org.jetbrains.annotations.NotNull;

/** JSP 나무를 만드는 규칙(렉서 · 파서 · 마디). */
public final class JspParserDefinition implements ParserDefinition {

    @Override
    public @NotNull Lexer createLexer(Project project) {
        return new JspLexer(false);
    }

    @Override
    public @NotNull PsiParser createParser(Project project) {
        return new JspParser();
    }

    @Override
    public @NotNull IFileElementType getFileNodeType() {
        return JspTypes.FILE;
    }

    @Override
    public @NotNull TokenSet getCommentTokens() {
        return JspTypes.COMMENTS;
    }

    @Override
    public @NotNull TokenSet getStringLiteralElements() {
        return JspTypes.STRINGS;
    }

    @Override
    public @NotNull PsiElement createElement(ASTNode node) {
        IElementType type = node.getElementType();
        if (type == JspTypes.DIRECTIVE) return new JspDirective(node);
        if (type == JspTypes.ATTRIBUTE) return new JspDirectiveAttribute(node);
        if (type == JspTypes.EL) return new JspEl(node);
        if (type == JspTypes.SCRIPTING) return new JspScripting(node);
        return new ASTWrapperPsiElement(node);
    }

    @Override
    public @NotNull PsiFile createFile(@NotNull FileViewProvider viewProvider) {
        return new MoaJspFile(viewProvider);
    }
}
