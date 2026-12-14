package local.bootservers.jsp;

import com.intellij.psi.PsiElement;
import com.intellij.xml.impl.BasicXmlAttributeDescriptor;
import org.jetbrains.annotations.NotNull;

/** TLD 에 적힌 태그 속성 하나. 값은 무엇이든 받는다(EL · 식이 올 수 있다). */
final class JspAttributeDescriptor extends BasicXmlAttributeDescriptor {

    private final JspTagDescriptor owner;
    private final Tld.Attr attr;

    JspAttributeDescriptor(@NotNull JspTagDescriptor owner, @NotNull Tld.Attr attr) {
        this.owner = owner;
        this.attr = attr;
    }

    @Override
    public String getName() {
        return attr.name();
    }

    @Override
    public boolean isRequired() {
        return attr.required() && !owner.givenInBody(attr.name());
    }

    @Override
    public PsiElement getDeclaration() {
        return owner.attributeDeclaration(attr.name());
    }

    @Override
    public void init(PsiElement element) {
    }

    @Override
    public boolean isFixed() {
        return false;
    }

    @Override
    public boolean hasIdType() {
        return false;
    }

    @Override
    public boolean hasIdRefType() {
        return false;
    }

    @Override
    public String getDefaultValue() {
        return null;
    }

    @Override
    public boolean isEnumerated() {
        return false;
    }

    @Override
    public String[] getEnumeratedValues() {
        return null;
    }
}
