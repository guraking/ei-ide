package local.bootservers.jsp;

import com.intellij.codeInspection.InspectionSuppressor;
import com.intellij.codeInspection.SuppressQuickFix;
import com.intellij.psi.PsiElement;
import com.intellij.psi.templateLanguages.OuterLanguageElement;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.xml.XmlAttributeValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Set;

/**
 * JSP 파일의 HTML 에서 맞지 않는 검사를 끈다.
 * 링크 · 앵커는 서버에서 정해지는 경로(컨텍스트 경로 · EL)라 파일로 찾을 수 없고,
 * 태그 접두어는 xmlns 가 아니라 taglib 지시문으로 선언하며,
 * 닫는 태그만 있는 조각(꼬리말)은 여는 태그가 다른 파일에 있다.
 * 값이 정해진 속성(type · method 등)에 EL · 식을 쓰면 값은 서버에서 정해지므로 「틀린 값」이 아니다.
 */
public final class JspInspectionSuppressor implements InspectionSuppressor {

    private static final Set<String> SUPPRESSED = Set.of("HtmlUnknownTarget", "HtmlUnknownAnchorTarget", "XmlUnboundNsPrefix", "HtmlExtraClosingTag");

    /** 속성 값에 JSP 조각이 끼었을 때만 끄는 검사. */
    private static final String WRONG_VALUE = "HtmlWrongAttributeValue";

    @Override
    public boolean isSuppressedFor(@NotNull PsiElement element, @NotNull String toolId) {
        if (SUPPRESSED.contains(toolId)) return JspWeb.inJsp(element);
        if (!WRONG_VALUE.equals(toolId) || !JspWeb.inJsp(element)) return false;
        XmlAttributeValue value = PsiTreeUtil.getParentOfType(element, XmlAttributeValue.class, false);
        return value != null && PsiTreeUtil.findChildOfType(value, OuterLanguageElement.class) != null;
    }

    @Override
    public SuppressQuickFix @NotNull [] getSuppressActions(@Nullable PsiElement element, @NotNull String toolId) {
        return SuppressQuickFix.EMPTY_ARRAY;
    }
}
