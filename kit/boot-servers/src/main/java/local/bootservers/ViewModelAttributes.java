package local.bootservers;

import com.intellij.codeInsight.AnnotationUtil;
import com.intellij.ide.highlighter.JavaFileType;
import com.intellij.lang.java.JavaLanguage;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ProjectRootManager;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileManager;
import com.intellij.psi.CommonClassNames;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.JavaRecursiveElementWalkingVisitor;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiExpression;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiLiteralExpression;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiMethodCallExpression;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.PsiReferenceExpression;
import com.intellij.psi.PsiType;
import com.intellij.psi.PsiTypes;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.search.PsiSearchHelper;
import com.intellij.psi.search.UsageSearchContext;
import com.intellij.psi.util.CachedValueProvider;
import com.intellij.psi.util.CachedValuesManager;
import com.intellij.psi.util.InheritanceUtil;
import com.intellij.psi.util.PsiModificationTracker;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.util.PsiUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.beans.Introspector;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * JSP 를 뷰로 돌려주는 컨트롤러 메서드가 모델에 넣은 값들.
 * {@code model.addAttribute("이름", 값)} · {@code mav.addObject("이름", 값)} · {@code request.setAttribute("이름", 값)} ·
 * 파라미터로 받은 Map 의 {@code put("이름", 값)} · {@code @ModelAttribute} 파라미터와 메서드를 읽는다.
 */
public final class ViewModelAttributes {

    /** 모델 값 하나. target 은 이름을 적은 자리, type 은 값의 타입(모르면 null). */
    public record Attribute(@NotNull String name, @NotNull PsiElement target, @Nullable PsiType type) {
    }

    private static final String MODEL_ATTRIBUTE = "org.springframework.web.bind.annotation.ModelAttribute";
    private static final Set<String> SETTERS = Set.of("addAttribute", "addObject", "setAttribute");
    private static final String PUT = "put";
    private static final String VALUE = "value";
    private static final String NAME = "name";
    private static final int NAME_AND_VALUE = 2;

    private ViewModelAttributes() {
    }

    /** 읽기 동작 안에서 부른다. 인덱싱 중이면 비어 있다. */
    public static @NotNull List<Attribute> of(@NotNull PsiFile jsp) {
        Project project = jsp.getProject();
        if (DumbService.isDumb(project)) return List.of();
        return CachedValuesManager.getCachedValue(jsp, () -> CachedValueProvider.Result.create(collect(jsp),
                PsiModificationTracker.getInstance(project).forLanguage(JavaLanguage.INSTANCE),
                VirtualFileManager.VFS_STRUCTURE_MODIFICATIONS,
                ProjectRootManager.getInstance(project),
                DumbService.getInstance(project)));
    }

    private static List<Attribute> collect(PsiFile jsp) {
        VirtualFile file = jsp.getViewProvider().getVirtualFile();
        Project project = jsp.getProject();
        List<Attribute> result = new ArrayList<>();
        Set<PsiClass> owners = new LinkedHashSet<>();
        for (PsiMethod method : handlers(project, file)) {
            for (PsiParameter parameter : method.getParameterList().getParameters()) {
                PsiAnnotation annotation = parameter.getAnnotation(MODEL_ATTRIBUTE);
                if (annotation != null) add(result, annotationName(annotation, parameter.getType()), parameter, parameter.getType());
            }
            if (method.getBody() != null) {
                method.getBody().accept(new JavaRecursiveElementWalkingVisitor() {
                    @Override
                    public void visitMethodCallExpression(@NotNull PsiMethodCallExpression call) {
                        super.visitMethodCallExpression(call);
                        modelCall(call, result);
                    }
                });
            }
            if (method.getContainingClass() != null) owners.add(method.getContainingClass());
        }
        // 클래스의 @ModelAttribute 메서드가 돌려주는 값은 그 클래스의 모든 뷰에 들어간다.
        for (PsiClass owner : owners) {
            for (PsiMethod method : owner.getAllMethods()) {
                PsiAnnotation annotation = method.getAnnotation(MODEL_ATTRIBUTE);
                PsiType type = method.getReturnType();
                if (annotation != null && type != null && !PsiTypes.voidType().equals(type)) {
                    add(result, annotationName(annotation, type), method, type);
                }
            }
        }
        return result;
    }

    /** 뷰 이름 글이 이 JSP 를 가리키는 컨트롤러 메서드들. */
    private static Set<PsiMethod> handlers(Project project, VirtualFile jsp) {
        Set<String> words = new LinkedHashSet<>();
        SpringWebConfig.ViewSettings settings = SpringWebConfig.viewSettings(project);
        for (VirtualFile root : settings.webRoots()) {
            String relative = root.isValid() ? VfsUtilCore.getRelativePath(jsp, root) : null;
            if (relative == null) continue;
            words.add(relative);
            for (String prefix : settings.prefixes()) {
                for (String suffix : settings.suffixes()) {
                    String name = ViewPath.viewName(prefix, suffix, relative);
                    if (name != null) words.add(name);
                }
            }
        }
        GlobalSearchScope scope = GlobalSearchScope.getScopeRestrictedByFileTypes(
                GlobalSearchScope.projectScope(project), JavaFileType.INSTANCE);
        PsiSearchHelper helper = PsiSearchHelper.getInstance(project);
        Set<PsiMethod> methods = new LinkedHashSet<>();
        for (String word : words) {
            helper.processElementsWithWord((element, offsetInElement) -> {
                ProgressManager.checkCanceled();
                PsiLiteralExpression literal = PsiTreeUtil.getParentOfType(element, PsiLiteralExpression.class, false);
                PsiMethod method = literal == null ? null : PsiTreeUtil.getParentOfType(literal, PsiMethod.class);
                if (method != null && !methods.contains(method) && literal.getValue() instanceof String viewName
                        && ViewNameGotoHandler.isViewLiteral(literal)
                        && ViewNameGotoHandler.resolve(project, viewName).contains(jsp)) {
                    methods.add(method);
                }
                return true;
            }, scope, word, UsageSearchContext.IN_STRINGS, true);
        }
        return methods;
    }

    private static void modelCall(PsiMethodCallExpression call, List<Attribute> result) {
        PsiExpression[] arguments = call.getArgumentList().getExpressions();
        if (arguments.length != NAME_AND_VALUE) return;
        PsiReferenceExpression method = call.getMethodExpression();
        String methodName = method.getReferenceName();
        if (PUT.equals(methodName)) {
            // put 은 메서드가 파라미터로 받은 Map(Map · ModelMap)에 넣을 때만 모델 값이다.
            PsiExpression qualifier = PsiUtil.skipParenthesizedExprDown(method.getQualifierExpression());
            if (!(qualifier instanceof PsiReferenceExpression reference) || !(reference.resolve() instanceof PsiParameter)
                    || !InheritanceUtil.isInheritor(qualifier.getType(), CommonClassNames.JAVA_UTIL_MAP)) {
                return;
            }
        } else if (methodName == null || !SETTERS.contains(methodName)) {
            return;
        }
        Object name = JavaPsiFacade.getInstance(call.getProject()).getConstantEvaluationHelper().computeConstantExpression(arguments[0]);
        if (name instanceof String text) add(result, text, arguments[0], arguments[1].getType());
    }

    private static void add(List<Attribute> result, @Nullable String name, PsiElement target, @Nullable PsiType type) {
        if (name != null && !name.isBlank()) result.add(new Attribute(name, target, type));
    }

    /** 어노테이션에 적은 이름. 안 적었으면 스프링 규칙대로 타입 이름의 첫 글자를 소문자로 한 것. */
    private static @Nullable String annotationName(PsiAnnotation annotation, PsiType type) {
        String name = AnnotationUtil.getStringAttributeValue(annotation, VALUE);
        if (name == null || name.isEmpty()) name = AnnotationUtil.getStringAttributeValue(annotation, NAME);
        if (name != null && !name.isEmpty()) return name;
        PsiClass psiClass = PsiUtil.resolveClassInClassTypeOnly(type);
        return psiClass == null || psiClass.getName() == null ? null : Introspector.decapitalize(psiClass.getName());
    }
}
