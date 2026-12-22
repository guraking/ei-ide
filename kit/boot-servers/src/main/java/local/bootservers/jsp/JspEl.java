package local.bootservers.jsp;

import com.intellij.extapi.psi.ASTWrapperPsiElement;
import com.intellij.lang.ASTNode;
import com.intellij.psi.PsiReference;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/** EL 하나: {@code ${식}}. 식 안의 이름 · 속성마다 참조가 붙는다. */
public final class JspEl extends ASTWrapperPsiElement implements JspBody {

    JspEl(@NotNull ASTNode node) {
        super(node);
    }

    @Override
    public @Nullable ASTNode bodyNode() {
        return getNode().findChildByType(JspTypes.EL_BODY);
    }

    @Override
    public PsiReference @NotNull [] getReferences() {
        return JspElReference.of(this);
    }
}
