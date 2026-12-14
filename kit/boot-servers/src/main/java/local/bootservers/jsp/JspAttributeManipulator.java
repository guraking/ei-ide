package local.bootservers.jsp;

import com.intellij.lang.ASTNode;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.AbstractElementManipulator;
import com.intellij.psi.impl.source.tree.LeafElement;
import com.intellij.util.IncorrectOperationException;
import org.jetbrains.annotations.NotNull;

/** 지시문 속성 값을 고친다(가리키는 파일의 이름을 바꾸거나 옮길 때 경로가 따라 바뀐다). */
public final class JspAttributeManipulator extends AbstractElementManipulator<JspDirectiveAttribute> {

    @Override
    public JspDirectiveAttribute handleContentChange(@NotNull JspDirectiveAttribute element, @NotNull TextRange range, String newContent)
            throws IncorrectOperationException {
        ASTNode value = element.valueNode();
        if (!(value instanceof LeafElement leaf)) throw new IncorrectOperationException(element.getText());
        TextRange inValue = range.shiftLeft(value.getStartOffset() - element.getNode().getStartOffset());
        leaf.replaceWithText(inValue.replace(value.getText(), newContent));
        return element;
    }

    @Override
    public @NotNull TextRange getRangeInElement(@NotNull JspDirectiveAttribute element) {
        TextRange range = element.valueRange();
        return range == null ? TextRange.EMPTY_RANGE : range;
    }
}
