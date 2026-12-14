package local.bootservers.jsp;

import com.intellij.psi.PsiFile;
import com.intellij.psi.impl.source.xml.XmlElementDescriptorProvider;
import com.intellij.psi.xml.XmlTag;
import com.intellij.xml.XmlElementDescriptor;
import org.jetbrains.annotations.Nullable;

/**
 * JSP 파일의 {@code <접두어:태그>} 에 설명을 붙인다.
 * 라이브러리를 알고 그 안에 태그가 있으면 TLD 의 속성을 따르고, 라이브러리를 모르면 아무 표시도 하지 않는다.
 * 라이브러리는 아는데 그런 태그가 없으면 설명을 주지 않아 「알 수 없는 태그」로 보인다.
 */
public final class JspTagDescriptorProvider implements XmlElementDescriptorProvider {

    private static final char PREFIX_SEPARATOR = ':';

    @Override
    public @Nullable XmlElementDescriptor getDescriptor(XmlTag tag) {
        String name = tag.getName();
        int colon = name.indexOf(PREFIX_SEPARATOR);
        if (colon <= 0 || colon == name.length() - 1) return null;
        PsiFile file = tag.getContainingFile();
        if (!JspWeb.isJsp(file)) return null;
        JspTaglibs.Lib lib = JspTaglibs.lib(file, name.substring(0, colon));
        if (lib == null) return new JspTagDescriptor(tag, name, null, null);
        Tld.Tag definition = lib.tag(name.substring(colon + 1));
        return definition == null ? null : new JspTagDescriptor(tag, name, definition, lib.file());
    }
}
