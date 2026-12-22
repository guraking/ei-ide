package local.bootservers.jsp;

import com.intellij.lang.ASTNode;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.AbstractElementManipulator;
import com.intellij.psi.impl.source.tree.LeafElement;
import com.intellij.util.IncorrectOperationException;
import org.jetbrains.annotations.NotNull;

/** EL · 스크립팅 마디의 안 글을 고친다(가리키는 이름을 바꿀 때 따라 바뀐다). */
public final class JspBodyManipulator extends AbstractElementManipulator<JspBody> {

    @Override
    public JspBody handleContentChange(@NotNull JspBody element, @NotNull TextRange range, String newContent)
            throws IncorrectOperationException {
        ASTNode body = element.bodyNode();
        if (!(body instanceof LeafElement leaf)) throw new IncorrectOperationException(element.getText());
        TextRange inBody = range.shiftLeft(body.getStartOffset() - element.getNode().getStartOffset());
        if (inBody.getStartOffset() < 0 || inBody.getEndOffset() > body.getTextLength()) {
            throw new IncorrectOperationException(element.getText());
        }
        leaf.replaceWithText(inBody.replace(body.getText(), newContent));
        return element;
    }

    @Override
    public @NotNull TextRange getRangeInElement(@NotNull JspBody element) {
        ASTNode body = element.bodyNode();
        if (body == null) return TextRange.EMPTY_RANGE;
        return TextRange.from(body.getStartOffset() - element.getNode().getStartOffset(), body.getTextLength());
    }
}
