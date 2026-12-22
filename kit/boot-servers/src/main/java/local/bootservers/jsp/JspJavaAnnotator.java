package local.bootservers.jsp;

import com.intellij.codeInspection.ProblemHighlightType;
import com.intellij.lang.annotation.AnnotationHolder;
import com.intellij.lang.annotation.Annotator;
import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.lang.injection.InjectedLanguageManager;
import com.intellij.openapi.project.DumbService;
import com.intellij.psi.PsiArrayType;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiExpression;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiImportStatementBase;
import com.intellij.psi.PsiJavaCodeReferenceElement;
import com.intellij.psi.PsiMethodReferenceExpression;
import com.intellij.psi.PsiPackage;
import com.intellij.psi.PsiPackageStatement;
import com.intellij.psi.PsiType;
import com.intellij.psi.util.CachedValueProvider;
import com.intellij.psi.util.CachedValuesManager;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.util.PsiUtil;
import local.bootservers.BootServersBundle;
import org.jetbrains.annotations.NotNull;

/**
 * 스크립팅 안 자바에서 찾을 수 없는 이름(없는 메서드 · 필드 · 클래스 · 변수)을 빨갛게 표시한다.
 * IntelliJ 는 다른 파일 안에 끼운 자바에는 이 검사를 돌리지 않으므로 여기서 한다.
 * 틀렸다고 확신할 수 있을 때만 표시한다: 서블릿 · JSP API 가 프로젝트에 다 있고,
 * 앞에 점이 붙은 이름은 앞의 값 · 클래스를 알 때, 혼자 쓴 이름은 이 파일과 include 한 파일만으로 이름이 다 정해질 때.
 */
public final class JspJavaAnnotator implements Annotator {

    @Override
    public void annotate(@NotNull PsiElement element, @NotNull AnnotationHolder holder) {
        if (!(element instanceof PsiJavaCodeReferenceElement reference)) return;
        InjectedLanguageManager manager = InjectedLanguageManager.getInstance(element.getProject());
        PsiFile injected = element.getContainingFile();
        if (injected == null || !manager.isInjectedFragment(injected)) return;
        MoaJspFile jsp = JspWeb.jspFile(manager.getTopLevelFile(element));
        PsiElement name = reference.getReferenceNameElement();
        if (jsp == null || name == null || DumbService.isDumb(element.getProject())) return;
        if (PsiTreeUtil.getParentOfType(reference, PsiImportStatementBase.class, PsiPackageStatement.class) != null) return;
        // 메서드 참조(Foo::bar)는 받는 쪽 타입을 몰라도 못 찾으므로 보지 않는다. 문법 오류가 있으면 그 오류만 보인다(그 뒤 이름은 믿을 수 없다).
        if (reference instanceof PsiMethodReferenceExpression || broken(injected)) return;
        if (reference.multiResolve(true).length > 0) return;
        JspJavaPage page = JspJavaPage.of(jsp);
        if (!page.apiComplete() || !known(reference, page)) return;
        holder.newAnnotation(HighlightSeverity.ERROR, BootServersBundle.message("jsp.java.unresolved", name.getText()))
                .range(name)
                .highlightType(ProblemHighlightType.LIKE_UNKNOWN_SYMBOL)
                .create();
    }

    private static boolean broken(PsiFile injected) {
        return CachedValuesManager.getCachedValue(injected,
                () -> CachedValueProvider.Result.create(PsiTreeUtil.hasErrorElements(injected), injected));
    }

    /** 이 이름을 찾지 못한 것이 틀린 코드라고 볼 수 있는가. */
    private static boolean known(PsiJavaCodeReferenceElement reference, JspJavaPage page) {
        PsiElement qualifier = reference.getQualifier();
        if (qualifier == null) return page.selfContained();
        if (qualifier instanceof PsiExpression expression) {
            PsiType type = expression.getType();
            if (type != null) return type instanceof PsiArrayType || PsiUtil.resolveClassInClassTypeOnly(type) != null;
        }
        // 클래스 · 패키지 이름 뒤.
        PsiElement target = qualifier instanceof PsiJavaCodeReferenceElement qualifierReference ? qualifierReference.resolve() : null;
        return target instanceof PsiClass || target instanceof PsiPackage;
    }
}
