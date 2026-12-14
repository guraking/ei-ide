package local.bootservers.jsp;

import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.xml.XmlAttribute;
import com.intellij.psi.xml.XmlDocument;
import com.intellij.psi.xml.XmlFile;
import com.intellij.psi.xml.XmlTag;
import com.intellij.xml.XmlAttributeDescriptor;
import com.intellij.xml.XmlElementDescriptor;
import com.intellij.xml.XmlElementsGroup;
import com.intellij.xml.XmlNSDescriptor;
import com.intellij.xml.impl.schema.AnyXmlAttributeDescriptor;
import com.intellij.xml.util.XmlUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * JSP 파일 안 {@code <접두어:태그>} 하나의 설명.
 * 라이브러리를 모르는 태그(definition 이 null)는 어떤 속성이든 받고 아무 표시도 하지 않는다.
 */
final class JspTagDescriptor implements XmlElementDescriptor {

    private static final String TLD_TAG = "tag";
    private static final String TLD_TAG_FILE = "tag-file";
    private static final String TLD_NAME = "name";
    private static final String TLD_ATTRIBUTE = "attribute";
    private static final String JSP_ATTRIBUTE = "jsp:attribute";

    private final XmlTag tag;
    private final String qualifiedName;
    private final @Nullable Tld.Tag definition;
    private final @Nullable VirtualFile tldFile;

    JspTagDescriptor(@NotNull XmlTag tag, @NotNull String qualifiedName, @Nullable Tld.Tag definition, @Nullable VirtualFile tldFile) {
        this.tag = tag;
        this.qualifiedName = qualifiedName;
        this.definition = definition;
        this.tldFile = tldFile;
    }

    @Override
    public String getQualifiedName() {
        return qualifiedName;
    }

    @Override
    public String getDefaultName() {
        return qualifiedName;
    }

    @Override
    public String getName(PsiElement context) {
        return qualifiedName;
    }

    @Override
    public String getName() {
        return qualifiedName;
    }

    /** 태그 안에는 HTML 태그가 올 수 있다(완성 목록에 HTML 태그를 그대로 보인다). */
    @Override
    public XmlElementDescriptor[] getElementsDescriptors(XmlTag context) {
        XmlNSDescriptor html = context.getNSDescriptor(XmlUtil.XHTML_URI, false);
        XmlDocument document = context.getContainingFile() instanceof XmlFile file ? file.getDocument() : null;
        return html == null ? EMPTY_ARRAY : html.getRootElementsDescriptors(document);
    }

    /** 안쪽 태그는 저마다 스스로 설명을 찾는다(HTML 태그는 HTML 에서, 접두어 태그는 그 라이브러리에서). */
    @Override
    public @Nullable XmlElementDescriptor getElementDescriptor(XmlTag childTag, XmlTag contextTag) {
        return null;
    }

    @Override
    public XmlAttributeDescriptor[] getAttributesDescriptors(@Nullable XmlTag context) {
        if (definition == null) return XmlAttributeDescriptor.EMPTY;
        List<XmlAttributeDescriptor> result = new ArrayList<>();
        for (Tld.Attr attr : definition.attributes().values()) {
            result.add(new JspAttributeDescriptor(this, attr));
        }
        return result.toArray(XmlAttributeDescriptor.EMPTY);
    }

    @Override
    public @Nullable XmlAttributeDescriptor getAttributeDescriptor(String attributeName, @Nullable XmlTag context) {
        if (definition == null) return new AnyXmlAttributeDescriptor(attributeName);
        Tld.Attr attr = definition.attributes().get(attributeName);
        if (attr != null) return new JspAttributeDescriptor(this, attr);
        return definition.dynamic() ? new AnyXmlAttributeDescriptor(attributeName) : null;
    }

    @Override
    public @Nullable XmlAttributeDescriptor getAttributeDescriptor(XmlAttribute attribute) {
        return getAttributeDescriptor(attribute.getName(), attribute.getParent());
    }

    @Override
    public @Nullable XmlNSDescriptor getNSDescriptor() {
        return null;
    }

    @Override
    public @Nullable XmlElementsGroup getTopGroup() {
        return null;
    }

    @Override
    public int getContentType() {
        return CONTENT_TYPE_ANY;
    }

    @Override
    public @Nullable String getDefaultValue() {
        return null;
    }

    /**
     * 태그를 정의한 곳: TLD 파일의 그 {@code <tag>}. TLD 파일이 없으면(곁들인 설명 · 태그 폴더 · 모르는 라이브러리) 이 태그 자신.
     * null 을 주면 IntelliJ 가 태그 이름을 「찾을 수 없는 기호」로 칠하므로 항상 무언가를 준다.
     */
    @Override
    public PsiElement getDeclaration() {
        PsiElement declared = definition == null ? null : tldTag();
        return declared == null ? tag : declared;
    }

    /** 속성을 정의한 곳: TLD 의 그 {@code <attribute>}. 없으면 태그를 정의한 곳. */
    PsiElement attributeDeclaration(@NotNull String attributeName) {
        PsiElement declared = definition == null ? null : tldTag();
        if (declared instanceof XmlTag tldTag) {
            for (XmlTag attribute : tldTag.findSubTags(TLD_ATTRIBUTE)) {
                if (attributeName.equals(attribute.getSubTagText(TLD_NAME))) return attribute;
            }
        }
        return getDeclaration();
    }

    /** 속성을 태그 안의 {@code <jsp:attribute name="…">} 로 주었는가(그러면 여는 태그에 없어도 빠진 것이 아니다). */
    boolean givenInBody(@NotNull String attributeName) {
        if (!tag.isValid()) return false;
        for (XmlTag child : tag.getSubTags()) {
            if (JSP_ATTRIBUTE.equals(child.getName()) && attributeName.equals(child.getAttributeValue(TLD_NAME))) return true;
        }
        return false;
    }

    private @Nullable PsiElement tldTag() {
        if (tldFile == null || !tldFile.isValid() || definition == null || !tag.isValid()) return null;
        PsiFile file = tag.getManager().findFile(tldFile);
        XmlTag root = file instanceof XmlFile xml ? xml.getRootTag() : null;
        if (root == null) return null;
        for (XmlTag each : root.getSubTags()) {
            String name = each.getName();
            if ((TLD_TAG.equals(name) || TLD_TAG_FILE.equals(name)) && definition.name().equals(each.getSubTagText(TLD_NAME))) return each;
        }
        return file;
    }

    @Override
    public void init(PsiElement element) {
    }

    @Override
    public Object @NotNull [] getDependencies() {
        return new Object[]{tag.getContainingFile()};
    }
}
