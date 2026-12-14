package local.bootservers.jsp;

import com.intellij.extapi.psi.ASTWrapperPsiElement;
import com.intellij.lang.ASTNode;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiReference;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/** 지시문의 속성 하나: {@code 이름="값"}. */
public final class JspDirectiveAttribute extends ASTWrapperPsiElement {

    JspDirectiveAttribute(@NotNull ASTNode node) {
        super(node);
    }

    @Override
    public @NotNull String getName() {
        ASTNode name = getNode().findChildByType(JspTypes.ATTR_NAME);
        return name == null ? "" : name.getText();
    }

    public @Nullable JspDirective directive() {
        return getParent() instanceof JspDirective directive ? directive : null;
    }

    /** 따옴표를 뗀 값. 값이 없으면 null. */
    public @Nullable String value() {
        ASTNode value = valueNode();
        return value == null ? null : Tld.unquote(value.getText());
    }

    /** 따옴표를 뗀 값이 이 속성 안에서 차지하는 자리. 값이 없으면 null. */
    public @Nullable TextRange valueRange() {
        ASTNode value = valueNode();
        if (value == null) return null;
        String text = value.getText();
        String unquoted = Tld.unquote(text);
        int start = value.getStartOffset() - getNode().getStartOffset() + (unquoted.length() == text.length() ? 0 : 1);
        return TextRange.from(start, unquoted.length());
    }

    @Nullable ASTNode valueNode() {
        return getNode().findChildByType(JspTypes.ATTR_VALUE);
    }

    @Override
    public PsiReference @NotNull [] getReferences() {
        return JspReferences.of(this);
    }

    @Override
    public PsiReference getReference() {
        PsiReference[] references = getReferences();
        return references.length == 0 ? null : references[references.length - 1];
    }
}
