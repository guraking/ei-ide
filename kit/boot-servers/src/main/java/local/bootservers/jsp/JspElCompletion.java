package local.bootservers.jsp;

import com.intellij.codeInsight.completion.CompletionContributor;
import com.intellij.codeInsight.completion.CompletionParameters;
import com.intellij.codeInsight.completion.CompletionProvider;
import com.intellij.codeInsight.completion.CompletionResultSet;
import com.intellij.codeInsight.completion.CompletionType;
import com.intellij.codeInsight.lookup.LookupElementBuilder;
import com.intellij.openapi.project.DumbService;
import com.intellij.patterns.PlatformPatterns;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiType;
import com.intellij.util.ProcessingContext;
import local.bootservers.BootServersBundle;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Map;

/**
 * EL 완성: 첫 이름 자리에는 쓸 수 있는 이름(태그의 var · 컨트롤러가 모델에 넣은 값 · pageContext 등)과 키워드,
 * 점 뒤에는 앞 값의 타입이 가진 속성(getter).
 */
public final class JspElCompletion extends CompletionContributor {

    private static final List<String> KEYWORDS = List.of("empty", "not", "and", "or", "eq", "ne", "lt", "gt", "le", "ge", "true", "false", "null");

    public JspElCompletion() {
        extend(CompletionType.BASIC, PlatformPatterns.psiElement(JspTypes.EL_BODY), new CompletionProvider<>() {
            @Override
            protected void addCompletions(@NotNull CompletionParameters parameters, @NotNull ProcessingContext context,
                                          @NotNull CompletionResultSet result) {
                PsiElement position = parameters.getPosition();
                PsiFile file = parameters.getOriginalFile();
                int caretInBody = parameters.getOffset() - position.getTextRange().getStartOffset();
                if (caretInBody < 0 || caretInBody > position.getTextLength() || DumbService.isDumb(file.getProject())) return;
                ElScan.Caret caret = ElScan.caret(position.getText(), caretInBody);
                if (caret == null) return;
                CompletionResultSet matched = result.withPrefixMatcher(caret.prefix());
                if (JspElModel.variablePosition(caret.parts())) {
                    variables(file, caret.parts().isEmpty(), matched);
                } else {
                    properties(JspElModel.type(file, caret.parts(), caret.parts().size()), matched);
                }
                // 다른 완성(문서 안 낱말 등)이 EL 글 전체를 앞 글자로 삼아 엉뚱한 것을 내지 않게 여기서 끝낸다.
                result.stopHere();
            }
        });
    }

    private static void variables(PsiFile file, boolean withKeywords, CompletionResultSet result) {
        for (JspElModel.Variable variable : JspElModel.variables(file).values()) {
            // 범위 객체 뒤(requestScope.)에는 범위 객체 · 처음부터 주는 이름을 권하지 않는다.
            if (!withKeywords && variable.source() == JspElModel.Source.IMPLICIT) continue;
            PsiType type = JspElModel.variableType(file, variable);
            String typeText = type != null ? type.getPresentableText() : BootServersBundle.message(switch (variable.source()) {
                case IMPLICIT -> "jsp.el.source.implicit";
                case PAGE -> "jsp.el.source.page";
                case CONTROLLER -> "jsp.el.source.controller";
            });
            result.addElement(LookupElementBuilder.create(variable.name()).withTypeText(typeText));
        }
        if (!withKeywords) return;
        for (String keyword : KEYWORDS) {
            result.addElement(LookupElementBuilder.create(keyword).bold());
        }
    }

    private static void properties(PsiType type, CompletionResultSet result) {
        for (Map.Entry<String, PsiMethod> property : JspElModel.properties(type).entrySet()) {
            PsiType returned = property.getValue().getReturnType();
            result.addElement(LookupElementBuilder.create(property.getValue(), property.getKey())
                    .withTypeText(returned == null ? null : returned.getPresentableText()));
        }
    }
}
