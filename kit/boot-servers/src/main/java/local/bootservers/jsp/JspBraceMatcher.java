package local.bootservers.jsp;

import com.intellij.lang.BracePair;
import com.intellij.lang.PairedBraceMatcher;
import com.intellij.psi.PsiFile;
import com.intellij.psi.tree.IElementType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/** 여는 표시와 닫는 표시의 짝: {@code <%@ <% <%= <%!} ↔ {@code %>}, {@code ${} ↔ {@code }}. */
public final class JspBraceMatcher implements PairedBraceMatcher {

    private static final BracePair[] PAIRS = {
            new BracePair(JspTypes.DIRECTIVE_START, JspTypes.CLOSE, false),
            new BracePair(JspTypes.SCRIPTLET_START, JspTypes.CLOSE, false),
            new BracePair(JspTypes.EXPRESSION_START, JspTypes.CLOSE, false),
            new BracePair(JspTypes.DECLARATION_START, JspTypes.CLOSE, false),
            new BracePair(JspTypes.EL_START, JspTypes.EL_END, false)};

    @Override
    public BracePair @NotNull [] getPairs() {
        return PAIRS;
    }

    @Override
    public boolean isPairedBracesAllowedBeforeType(@NotNull IElementType lbraceType, @Nullable IElementType contextType) {
        return false;
    }

    @Override
    public int getCodeConstructStart(PsiFile file, int openingBraceOffset) {
        return openingBraceOffset;
    }
}
