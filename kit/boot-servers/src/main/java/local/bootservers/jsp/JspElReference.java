package local.bootservers.jsp;

import com.intellij.lang.ASTNode;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiReference;
import com.intellij.psi.PsiReferenceBase;
import com.intellij.psi.util.PropertyUtilBase;
import com.intellij.util.IncorrectOperationException;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * EL 안의 이름 하나가 가리키는 곳: 첫 이름은 그 값을 넣은 자리(태그의 var · 컨트롤러의 addAttribute), 속성은 그 클래스의 getter.
 * 못 찾아도 오류로 표시하지 않는다(값은 인터셉터 · 필터 · 다른 JSP 에서도 넣을 수 있다).
 */
final class JspElReference extends PsiReferenceBase<JspEl> {

    private final List<ElScan.Part> chain;
    private final int index;

    private JspElReference(JspEl element, TextRange range, List<ElScan.Part> chain, int index) {
        super(element, range, true);
        this.chain = chain;
        this.index = index;
    }

    static PsiReference @NotNull [] of(@NotNull JspEl el) {
        ASTNode body = el.bodyNode();
        if (body == null) return PsiReference.EMPTY_ARRAY;
        int offset = body.getStartOffset() - el.getNode().getStartOffset();
        List<PsiReference> result = new ArrayList<>();
        for (List<ElScan.Part> chain : ElScan.chains(body.getChars())) {
            for (int i = 0; i < chain.size(); i++) {
                ElScan.Part part = chain.get(i);
                if (part.link() == ElScan.Link.INDEX) continue;
                result.add(new JspElReference(el, new TextRange(part.start() + offset, part.end() + offset), chain, i));
            }
        }
        return result.toArray(PsiReference.EMPTY_ARRAY);
    }

    @Override
    public @Nullable PsiElement resolve() {
        return JspElModel.resolve(getElement().getContainingFile(), chain, index);
    }

    /** getter 이름이 바뀌면 EL 에는 속성 이름(getUserName → userName)을 쓴다. */
    @Override
    public PsiElement handleElementRename(@NotNull String newName) throws IncorrectOperationException {
        if (chain.get(index).link() != ElScan.Link.CALL && resolve() instanceof PsiMethod) {
            String property = PropertyUtilBase.getPropertyName(newName);
            if (property != null) return super.handleElementRename(property);
        }
        return super.handleElementRename(newName);
    }
}
