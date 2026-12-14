package local.bootservers.jsp;

import com.intellij.patterns.XmlPatterns;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiReference;
import com.intellij.psi.PsiReferenceContributor;
import com.intellij.psi.PsiReferenceProvider;
import com.intellij.psi.PsiReferenceRegistrar;
import com.intellij.psi.templateLanguages.OuterLanguageElement;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.xml.XmlAttribute;
import com.intellij.psi.xml.XmlAttributeValue;
import com.intellij.psi.xml.XmlTag;
import com.intellij.util.ProcessingContext;
import org.jetbrains.annotations.NotNull;

import java.util.Set;

/** {@code <jsp:include page="…">} · {@code <jsp:forward page="…">} 의 경로를 파일로 잇는다(완성 · Ctrl+클릭 · 이름 바꾸기). */
public final class JspPageReferenceContributor extends PsiReferenceContributor {

    private static final String PAGE = "page";
    private static final Set<String> TAGS = Set.of("jsp:include", "jsp:forward");

    @Override
    public void registerReferenceProviders(@NotNull PsiReferenceRegistrar registrar) {
        registrar.registerReferenceProvider(XmlPatterns.xmlAttributeValue().withLocalName(PAGE), new PsiReferenceProvider() {
            @Override
            public PsiReference @NotNull [] getReferencesByElement(@NotNull PsiElement element, @NotNull ProcessingContext context) {
                if (!(element instanceof XmlAttributeValue value) || !JspWeb.inJsp(element)) return PsiReference.EMPTY_ARRAY;
                XmlTag tag = value.getParent() instanceof XmlAttribute attribute ? attribute.getParent() : null;
                if (tag == null || !TAGS.contains(tag.getName())) return PsiReference.EMPTY_ARRAY;
                // 값에 EL · 식이 끼어 있으면 서버에서 정해지는 경로다.
                if (PsiTreeUtil.findChildOfType(value, OuterLanguageElement.class) != null) return PsiReference.EMPTY_ARRAY;
                int start = value.getValueTextRange().getStartOffset() - value.getTextRange().getStartOffset();
                // page 는 JSP 파일이 아니라 서블릿 주소(/common/top.do)일 수도 있어 못 찾아도 오류가 아니다.
                return JspReferences.paths(value, value.getValue(), start, true);
            }
        });
    }
}
