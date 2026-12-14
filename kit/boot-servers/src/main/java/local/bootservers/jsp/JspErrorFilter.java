package local.bootservers.jsp;

import com.intellij.codeInsight.highlighting.HighlightErrorFilter;
import com.intellij.lang.html.HTMLLanguage;
import com.intellij.psi.PsiErrorElement;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;

/**
 * JSP 파일에서는 HTML 문법 오류를 보이지 않는다.
 * 머리말 · 꼬리말 조각처럼 태그가 다른 파일에서 닫히거나, 태그 안에 JSTL · 스크립틀릿이 끼면 HTML 만 보아서는 틀린 것처럼 보인다.
 * JSP 쪽 오류(닫지 않은 {@code <%} 등)는 그대로 보인다.
 */
public final class JspErrorFilter extends HighlightErrorFilter {

    @Override
    public boolean shouldHighlightErrorElement(@NotNull PsiErrorElement element) {
        PsiFile file = element.getContainingFile();
        return !(JspWeb.isJsp(file) && file.getLanguage().isKindOf(HTMLLanguage.INSTANCE));
    }
}
