package local.bootservers.jsp;

import com.intellij.codeInsight.completion.XmlTagInsertHandler;
import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.codeInsight.lookup.LookupElementBuilder;
import com.intellij.icons.AllIcons;
import com.intellij.psi.PsiFile;
import com.intellij.psi.xml.XmlTag;
import com.intellij.xml.XmlTagNameProvider;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Map;

/**
 * JSP 파일에서 태그 이름을 완성할 때 태그 라이브러리의 태그를 더한다.
 * 접두어 없이 치면 {@code c:forEach} 처럼 접두어를 붙여 보이고, {@code <c:} 까지 쳤으면 그 라이브러리의 태그만 보인다.
 */
public final class JspTagNameProvider implements XmlTagNameProvider {

    private static final String PREFIX_SEPARATOR = ":";

    @Override
    public void addTagNameVariants(List<LookupElement> elements, @NotNull XmlTag tag, String prefix) {
        PsiFile file = tag.getContainingFile();
        if (!JspWeb.isJsp(file)) return;
        for (Map.Entry<String, JspTaglibs.Lib> entry : JspTaglibs.libs(file).entrySet()) {
            String libPrefix = entry.getKey();
            if (!prefix.isEmpty() && !prefix.equals(libPrefix)) continue;
            for (String name : entry.getValue().tld().tags().keySet()) {
                String qualified = libPrefix + PREFIX_SEPARATOR + name;
                LookupElementBuilder element = prefix.isEmpty()
                        ? LookupElementBuilder.create(qualified).withLookupString(name)
                        : LookupElementBuilder.create(name);
                elements.add(element.withIcon(AllIcons.Nodes.Tag).withTypeText(libPrefix).withInsertHandler(XmlTagInsertHandler.INSTANCE));
            }
        }
    }
}
