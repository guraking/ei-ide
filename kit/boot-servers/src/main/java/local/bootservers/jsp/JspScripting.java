package local.bootservers.jsp;

import com.intellij.extapi.psi.ASTWrapperPsiElement;
import com.intellij.lang.ASTNode;
import com.intellij.psi.LiteralTextEscaper;
import com.intellij.psi.PsiLanguageInjectionHost;
import com.intellij.psi.impl.source.tree.LeafElement;
import com.intellij.psi.tree.IElementType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/** 스크립팅 하나: 스크립틀릿 {@code <% %>} · 식 {@code <%= %>} · 선언 {@code <%! %>}. 안 글은 자바로 읽힌다(JspJavaInjector). */
public final class JspScripting extends ASTWrapperPsiElement implements JspBody, PsiLanguageInjectionHost {

    private static final String CLOSE = "%>";

    JspScripting(@NotNull ASTNode node) {
        super(node);
    }

    @Override
    public @Nullable ASTNode bodyNode() {
        return getNode().findChildByType(JspTypes.JAVA_CODE);
    }

    /** {@code <%= %>} */
    public boolean isExpression() {
        return startType() == JspTypes.EXPRESSION_START;
    }

    /** {@code <%! %>} */
    public boolean isDeclaration() {
        return startType() == JspTypes.DECLARATION_START;
    }

    /** 안 글. 비어 있으면 빈 글. */
    public @NotNull String code() {
        ASTNode body = bodyNode();
        return body == null ? "" : body.getText();
    }

    private @Nullable IElementType startType() {
        ASTNode first = getNode().getFirstChildNode();
        return first == null ? null : first.getElementType();
    }

    /** 안 글이 있고 {@code %>} 로 닫혔을 때만 자바로 읽는다(쓰는 중인 {@code <%} 가 파일 끝까지를 자바로 삼키지 않게). */
    @Override
    public boolean isValidHost() {
        return bodyNode() != null && getNode().findChildByType(JspTypes.CLOSE) != null;
    }

    @Override
    public PsiLanguageInjectionHost updateText(@NotNull String text) {
        ASTNode body = bodyNode();
        ASTNode first = getNode().getFirstChildNode();
        if (!(body instanceof LeafElement leaf) || first == null) return this;
        String open = first.getText();
        boolean whole = text.startsWith(open) && text.endsWith(CLOSE) && text.length() >= open.length() + CLOSE.length();
        leaf.replaceWithText(whole ? text.substring(open.length(), text.length() - CLOSE.length()) : text);
        return this;
    }

    @Override
    public @NotNull LiteralTextEscaper<? extends PsiLanguageInjectionHost> createLiteralTextEscaper() {
        return LiteralTextEscaper.createSimple(this);
    }
}
