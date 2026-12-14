package local.bootservers.jsp;

import com.intellij.extapi.psi.ASTWrapperPsiElement;
import com.intellij.lang.ASTNode;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/** 지시문 하나: {@code <%@ 이름 속성="값" … %>}. */
public final class JspDirective extends ASTWrapperPsiElement {

    JspDirective(@NotNull ASTNode node) {
        super(node);
    }

    /** 지시문 이름(page · include · taglib …). 아직 안 썼으면 빈 글. */
    @Override
    public @NotNull String getName() {
        ASTNode name = getNode().findChildByType(JspTypes.DIRECTIVE_NAME);
        return name == null ? "" : name.getText();
    }

    public @NotNull List<JspDirectiveAttribute> attributes() {
        return PsiTreeUtil.getChildrenOfTypeAsList(this, JspDirectiveAttribute.class);
    }

    public @Nullable JspDirectiveAttribute attribute(@NotNull String name) {
        for (JspDirectiveAttribute attribute : attributes()) {
            if (name.equals(attribute.getName())) return attribute;
        }
        return null;
    }

    /** 속성 값. 속성이 없거나 값이 없으면 null. */
    public @Nullable String value(@NotNull String name) {
        JspDirectiveAttribute attribute = attribute(name);
        return attribute == null ? null : attribute.value();
    }
}
