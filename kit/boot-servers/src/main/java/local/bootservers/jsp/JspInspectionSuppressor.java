package local.bootservers.jsp;

import com.intellij.codeInspection.InspectionSuppressor;
import com.intellij.codeInspection.SuppressQuickFix;
import com.intellij.psi.PsiElement;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Set;

/**
 * JSP 파일의 HTML 에서 맞지 않는 검사를 끈다.
 * 링크 · 앵커는 서버에서 정해지는 경로(컨텍스트 경로 · EL)라 파일로 찾을 수 없고,
 * 태그 접두어는 xmlns 가 아니라 taglib 지시문으로 선언하며,
 * 닫는 태그만 있는 조각(꼬리말)은 여는 태그가 다른 파일에 있다.
 */
public final class JspInspectionSuppressor implements InspectionSuppressor {

    private static final Set<String> SUPPRESSED = Set.of("HtmlUnknownTarget", "HtmlUnknownAnchorTarget", "XmlUnboundNsPrefix", "HtmlExtraClosingTag");

    @Override
    public boolean isSuppressedFor(@NotNull PsiElement element, @NotNull String toolId) {
        return SUPPRESSED.contains(toolId) && JspWeb.inJsp(element);
    }

    @Override
    public SuppressQuickFix @NotNull [] getSuppressActions(@Nullable PsiElement element, @NotNull String toolId) {
        return SuppressQuickFix.EMPTY_ARRAY;
    }
}
