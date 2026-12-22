package local.bootservers.jsp;

import com.intellij.lang.html.HTMLLanguage;
import com.intellij.openapi.util.RecursionManager;
import com.intellij.psi.CommonClassNames;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiArrayType;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiClassType;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiElementFactory;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiType;
import com.intellij.psi.util.CachedValueProvider;
import com.intellij.psi.util.CachedValuesManager;
import com.intellij.psi.util.InheritanceUtil;
import com.intellij.psi.util.PropertyUtilBase;
import com.intellij.psi.util.PsiModificationTracker;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.util.PsiUtil;
import com.intellij.psi.util.TypeConversionUtil;
import com.intellij.psi.xml.XmlAttribute;
import com.intellij.psi.xml.XmlAttributeValue;
import com.intellij.psi.xml.XmlTag;
import com.intellij.util.IncorrectOperationException;
import local.bootservers.ViewModelAttributes;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * EL 에서 쓸 수 있는 이름과 그 타입.
 * 이름은 세 곳에서 온다: JSP 가 처음부터 주는 것(pageContext · param …), 이 파일의 태그가 만든 것(var · varStatus · jsp:useBean 의 id),
 * 이 JSP 를 뷰로 돌려주는 컨트롤러 메서드가 모델에 넣은 것.
 */
final class JspElModel {

    /** 이름 하나. target 은 Ctrl+클릭으로 갈 곳(없으면 null). */
    record Variable(@NotNull String name, @Nullable PsiElement target, @NotNull Source source) {
    }

    enum Source {IMPLICIT, PAGE, CONTROLLER}

    /** 타입과, 그 타입을 준 선언(getter · 메서드). */
    private record Step(@Nullable PsiType type, @Nullable PsiElement target) {
    }

    static final String PAGE_CONTEXT = "pageContext";
    /** 뒤에 변수 이름이 오는 범위 객체: {@code requestScope.user} 는 {@code user} 와 같은 값이다. */
    static final Set<String> SCOPES = Set.of("pageScope", "requestScope", "sessionScope", "applicationScope");
    private static final List<String> IMPLICIT = List.of(PAGE_CONTEXT, "pageScope", "requestScope", "sessionScope", "applicationScope",
            "param", "paramValues", "header", "headerValues", "cookie", "initParam");
    /** jakarta 를 먼저 찾고 없으면 javax 를 찾는다. */
    static final List<String> SERVLET_PACKAGES = List.of("jakarta.servlet", "javax.servlet");
    private static final String PAGE_CONTEXT_CLASS = ".jsp.PageContext";
    private static final String PAGE_CONTEXT_SIMPLE_NAME = "PageContext";
    /** pageContext 의 request · response 는 선언은 ServletRequest · ServletResponse 지만 JSP 에서는 늘 HTTP 쪽이다(contextPath 등을 쓴다). */
    private static final Map<String, String> PAGE_CONTEXT_HTTP = Map.of(
            "getRequest", ".http.HttpServletRequest", "getResponse", ".http.HttpServletResponse");
    private static final String LOOP_STATUS_CLASS = ".jsp.jstl.core.LoopTagStatus";
    private static final String MAP_ENTRY = "java.util.Map.Entry";

    private static final String VAR = "var";
    private static final String VAR_STATUS = "varStatus";
    private static final String ITEMS = "items";
    private static final String VALUE = "value";
    private static final String USE_BEAN = "jsp:useBean";
    private static final String ID = "id";
    private static final String CLASS = "class";
    private static final String TYPE = "type";
    private static final String FOR_TOKENS = "forTokens";
    private static final char PREFIX_SEPARATOR = ':';
    private static final String EL_OPEN = "${";
    private static final char EL_CLOSE = '}';
    private static final String CLASS_PROPERTY = "class";

    private JspElModel() {
    }

    /** 이 JSP 에서 쓸 수 있는 이름 모두(이름 → 값). 같은 이름은 태그가 만든 것이 컨트롤러 것보다 먼저다. */
    static @NotNull Map<String, Variable> variables(@NotNull PsiFile file) {
        PsiFile original = file.getOriginalFile();
        Map<String, Variable> result = new LinkedHashMap<>(pageVariables(original));
        MoaJspFile jsp = JspWeb.jspFile(original);
        if (jsp != null) {
            for (ViewModelAttributes.Attribute attribute : ViewModelAttributes.of(jsp)) {
                result.putIfAbsent(attribute.name(), new Variable(attribute.name(), attribute.target(), Source.CONTROLLER));
            }
        }
        for (String name : IMPLICIT) {
            result.putIfAbsent(name, new Variable(name, null, Source.IMPLICIT));
        }
        return result;
    }

    /** 사슬의 index 번째 마디가 가리키는 곳. 모르면 null. */
    static @Nullable PsiElement resolve(@NotNull PsiFile file, @NotNull List<ElScan.Part> chain, int index) {
        Step step = walk(file.getOriginalFile(), chain, index + 1);
        return step == null ? null : step.target();
    }

    /** 사슬의 앞 count 마디까지 읽은 값의 타입. 모르면 null. */
    static @Nullable PsiType type(@NotNull PsiFile file, @NotNull List<ElScan.Part> chain, int count) {
        Step step = walk(file.getOriginalFile(), chain, count);
        return step == null ? null : step.type();
    }

    /** 사슬이 범위 객체로 시작하면 그 다음 마디가 변수 이름이다. */
    static boolean variablePosition(@NotNull List<ElScan.Part> before) {
        return before.isEmpty() || before.size() == 1 && SCOPES.contains(before.get(0).name());
    }

    private static @Nullable Step walk(PsiFile file, List<ElScan.Part> chain, int count) {
        if (count <= 0 || count > chain.size()) return null;
        int first = SCOPES.contains(chain.get(0).name()) ? 1 : 0;
        if (count <= first) return new Step(null, null);
        ElScan.Part name = chain.get(first);
        if (name.link() == ElScan.Link.INDEX || name.link() == ElScan.Link.CALL) return null;
        Variable variable = variables(file).get(name.name());
        if (variable == null) return null;
        PsiType type = variableType(file, variable);
        PsiElement target = variable.target();
        if (target == null && type != null) target = PsiUtil.resolveClassInClassTypeOnly(type);
        Step step = new Step(type, target);
        for (int i = first + 1; i < count; i++) {
            if (step.type() == null) return null;
            step = step(file, step.type(), chain.get(i));
            if (step == null) return null;
        }
        return step;
    }

    private static @Nullable Step step(PsiFile file, PsiType type, ElScan.Part part) {
        ElScan.Link link = part.link();
        if (type instanceof PsiArrayType array) {
            return link == ElScan.Link.INDEX ? new Step(array.getComponentType(), null) : null;
        }
        if (!(type instanceof PsiClassType classType)) return null;
        PsiClassType.ClassResolveResult resolved = classType.resolveGenerics();
        PsiClass psiClass = resolved.getElement();
        if (psiClass == null) return null;
        if (link != ElScan.Link.CALL && InheritanceUtil.isInheritor(psiClass, CommonClassNames.JAVA_UTIL_MAP)) {
            return new Step(PsiUtil.substituteTypeParameter(type, CommonClassNames.JAVA_UTIL_MAP, 1, true), null);
        }
        if (link == ElScan.Link.INDEX) {
            return new Step(PsiUtil.extractIterableTypeParameter(type, false), null);
        }
        PsiMethod method;
        if (link == ElScan.Link.CALL) {
            PsiMethod[] methods = psiClass.findMethodsByName(part.name(), true);
            method = methods.length == 0 ? null : methods[0];
        } else {
            method = PropertyUtilBase.findPropertyGetter(psiClass, part.name(), false, true);
        }
        PsiClass owner = method == null ? null : method.getContainingClass();
        if (owner == null) return null;
        PsiType returned = method.getReturnType();
        if (returned != null && InheritanceUtil.isInheritorOrSelf(psiClass, owner, true)) {
            returned = TypeConversionUtil.getSuperClassSubstitutor(owner, psiClass, resolved.getSubstitutor()).substitute(returned);
        }
        String http = PAGE_CONTEXT_SIMPLE_NAME.equals(owner.getName()) ? PAGE_CONTEXT_HTTP.get(method.getName()) : null;
        PsiType httpType = http == null ? null : servletType(file, http);
        return new Step(httpType != null ? httpType : returned, method);
    }

    /** 이 타입의 값 뒤에 점을 찍고 쓸 수 있는 속성 이름 → getter. Map · 배열 · 모르는 타입은 비어 있다. */
    static @NotNull Map<String, PsiMethod> properties(@Nullable PsiType type) {
        PsiClass psiClass = PsiUtil.resolveClassInClassTypeOnly(type);
        if (psiClass == null || InheritanceUtil.isInheritor(psiClass, CommonClassNames.JAVA_UTIL_MAP)) return Map.of();
        Map<String, PsiMethod> result = new LinkedHashMap<>(PropertyUtilBase.getAllProperties(psiClass, false, true, true));
        result.remove(CLASS_PROPERTY);
        return result;
    }

    static @Nullable PsiType variableType(@NotNull PsiFile file, @NotNull Variable variable) {
        PsiFile original = file.getOriginalFile();
        return switch (variable.source()) {
            case IMPLICIT -> PAGE_CONTEXT.equals(variable.name()) ? servletType(original, PAGE_CONTEXT_CLASS) : null;
            case CONTROLLER -> controllerType(original, variable.name());
            // 변수끼리 서로를 가리키면(var="a" value="${a}") 거기서 멈춘다.
            case PAGE -> variable.target() == null ? null
                    : RecursionManager.doPreventingRecursion(variable.target(), false, () -> pageType(original, variable.target()));
        };
    }

    private static @Nullable PsiType controllerType(PsiFile file, String name) {
        MoaJspFile jsp = JspWeb.jspFile(file);
        if (jsp == null) return null;
        for (ViewModelAttributes.Attribute attribute : ViewModelAttributes.of(jsp)) {
            if (name.equals(attribute.name()) && attribute.type() != null) return attribute.type();
        }
        return null;
    }

    /** 이 파일의 태그가 만든 이름. 값은 그 이름을 적은 속성 값이다. */
    private static Map<String, Variable> pageVariables(PsiFile file) {
        PsiFile html = file.getViewProvider().getPsi(HTMLLanguage.INSTANCE);
        if (html == null || !JspWeb.isJsp(file)) return Map.of();
        return CachedValuesManager.getCachedValue(html, () -> {
            Map<String, Variable> result = new LinkedHashMap<>();
            for (XmlTag tag : PsiTreeUtil.findChildrenOfType(html, XmlTag.class)) {
                String tagName = tag.getName();
                if (tagName.indexOf(PREFIX_SEPARATOR) < 0) continue;
                if (USE_BEAN.equals(tagName)) {
                    declare(result, tag.getAttribute(ID));
                } else {
                    declare(result, tag.getAttribute(VAR));
                    declare(result, tag.getAttribute(VAR_STATUS));
                }
            }
            return CachedValueProvider.Result.create(result, PsiModificationTracker.MODIFICATION_COUNT);
        });
    }

    private static void declare(Map<String, Variable> result, @Nullable XmlAttribute attribute) {
        XmlAttributeValue value = attribute == null ? null : attribute.getValueElement();
        String name = value == null ? null : Tld.unquote(value.getText());
        if (value == null || name == null || name.isBlank() || name.contains(EL_OPEN)) return;
        result.putIfAbsent(name.trim(), new Variable(name.trim(), value, Source.PAGE));
    }

    /** 태그 속성에 적힌 글(따옴표만 뗀 것, {@code ${…}} 도 그대로). 속성이 없으면 null. */
    static @Nullable String value(@NotNull XmlTag tag, @NotNull String name) {
        XmlAttribute attribute = tag.getAttribute(name);
        XmlAttributeValue value = attribute == null ? null : attribute.getValueElement();
        return value == null ? null : Tld.unquote(value.getText());
    }

    /** 태그 속성 값(var · varStatus · id)이 만든 이름의 타입. */
    private static @Nullable PsiType pageType(PsiFile file, PsiElement target) {
        if (!(target.getParent() instanceof XmlAttribute attribute)) return null;
        XmlTag tag = attribute.getParent();
        if (tag == null) return null;
        String attributeName = attribute.getName();
        if (VAR_STATUS.equals(attributeName)) return servletType(file, LOOP_STATUS_CLASS);
        if (ID.equals(attributeName)) {
            String className = value(tag, TYPE) != null ? value(tag, TYPE) : value(tag, CLASS);
            return className == null || className.isBlank() ? null : classType(file, className.trim());
        }
        String items = value(tag, ITEMS);
        if (items != null) {
            if (tag.getLocalName().equals(FOR_TOKENS)) return classType(file, CommonClassNames.JAVA_LANG_STRING);
            return itemType(file, expressionType(file, items));
        }
        String value = value(tag, VALUE);
        return value == null ? null : expressionType(file, value);
    }

    /** 값 전체가 {@code ${사슬}} 하나일 때 그 타입. */
    private static @Nullable PsiType expressionType(PsiFile file, String value) {
        String text = value.trim();
        if (!text.startsWith(EL_OPEN) || text.isEmpty() || text.charAt(text.length() - 1) != EL_CLOSE) return null;
        String body = text.substring(EL_OPEN.length(), text.length() - 1).trim();
        List<List<ElScan.Part>> chains = ElScan.chains(body);
        // 사슬 하나가 식 전체일 때만: 뒤에 점을 붙여 읽은 사슬이 글 처음에서 시작하는지로 확인한다.
        ElScan.Caret whole = ElScan.caret(body + '.', body.length() + 1);
        if (chains.isEmpty() || whole == null || whole.parts().isEmpty() || whole.parts().get(0).start() != 0) return null;
        return type(file, whole.parts(), whole.parts().size());
    }

    /** forEach 가 items 를 돌 때 var 에 담기는 값의 타입. */
    private static @Nullable PsiType itemType(PsiFile file, @Nullable PsiType items) {
        if (items instanceof PsiArrayType array) return array.getComponentType();
        PsiClass psiClass = PsiUtil.resolveClassInClassTypeOnly(items);
        if (psiClass == null) return null;
        if (InheritanceUtil.isInheritor(psiClass, CommonClassNames.JAVA_UTIL_MAP)) {
            PsiType key = PsiUtil.substituteTypeParameter(items, CommonClassNames.JAVA_UTIL_MAP, 0, true);
            PsiType value = PsiUtil.substituteTypeParameter(items, CommonClassNames.JAVA_UTIL_MAP, 1, true);
            if (key == null || value == null) return classType(file, MAP_ENTRY);
            PsiElementFactory factory = JavaPsiFacade.getElementFactory(file.getProject());
            try {
                return factory.createTypeFromText(MAP_ENTRY + '<' + key.getCanonicalText() + ',' + value.getCanonicalText() + '>', file);
            } catch (IncorrectOperationException e) {
                // 글로 다시 적을 수 없는 타입(캡처된 와일드카드 등)이면 타입 인자 없이 둔다.
                return classType(file, MAP_ENTRY);
            }
        }
        return PsiUtil.extractIterableTypeParameter(items, false);
    }

    /** 서블릿 묶음(jakarta · javax) 아래의 클래스. 프로젝트에 없으면 null. */
    static @Nullable PsiClassType servletType(PsiFile file, String suffix) {
        for (String servletPackage : SERVLET_PACKAGES) {
            PsiClassType type = classType(file, servletPackage + suffix);
            if (type != null) return type;
        }
        return null;
    }

    private static @Nullable PsiClassType classType(PsiFile file, String className) {
        PsiClass psiClass = JavaPsiFacade.getInstance(file.getProject()).findClass(className, file.getResolveScope());
        return psiClass == null ? null : JavaPsiFacade.getElementFactory(file.getProject()).createType(psiClass);
    }
}
