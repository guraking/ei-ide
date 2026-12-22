package local.bootservers.jsp;

import com.intellij.lang.html.HTMLLanguage;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.util.CachedValueProvider;
import com.intellij.psi.util.CachedValuesManager;
import com.intellij.psi.util.PsiModificationTracker;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.xml.XmlTag;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * JSP 한 장의 스크립팅을 자바 클래스 하나로 보는 틀.
 * 선언은 클래스 몸통에, 스크립틀릿 · 식은 서비스 메서드 안에 문서 순서대로 놓인다.
 * {@code <%@ include file %>} 로 끼운 파일의 import · 선언 · 스크립틀릿도 그 자리에 든다(고칠 수 없는 글로).
 */
final class JspJavaPage {

    /** 스크립팅 하나. host 가 null 이면 include 한 파일의 것이다. */
    record Piece(@NotNull String code, boolean expression, boolean declaration, @Nullable JspScripting host) {
    }

    private static final String CLASS_OPEN = "class __MoaJsp";
    /** 스크립틀릿에서 getServletContext() · log() 처럼 서블릿의 메서드를 그냥 부를 수 있다. */
    private static final String CLASS_EXTENDS = " extends ";
    private static final String SERVLET_CLASS = ".http.HttpServlet";
    private static final String CLASS_BODY_OPEN = " {\n";
    static final String CLASS_CLOSE = "\n}";
    static final String EXPRESSION_OPEN = "out.print(";
    static final String EXPRESSION_CLOSE = ");\n";
    /** 조각 사이는 줄을 바꾼다(앞 조각 끝의 줄 주석이 다음 조각을 삼키지 않게). */
    static final String PIECE_END = "\n";

    private static final int MAX_INCLUDE_DEPTH = 8;
    private static final String IMPORT_ATTRIBUTE = "import";
    private static final String IMPORT_SEPARATOR = ",";
    private static final String IMPORT_OPEN = "import ";
    private static final String STATEMENT_END = ";\n";
    private static final String OBJECT = "Object";
    private static final String WRITER_FALLBACK = "java.io.PrintWriter";
    private static final String REQUEST_CLASS = ".http.HttpServletRequest";
    private static final String WRITER_CLASS = ".jsp.JspWriter";
    private static final String PAGE_CONTEXT_CLASS = ".jsp.PageContext";
    /** JSP 가 저절로 import 하는 묶음(서블릿 묶음 이름 뒤에 붙는다). */
    private static final List<String> IMPLICIT_IMPORTS = List.of(".*", ".http.*", ".jsp.*");
    /** 서비스 메서드의 파라미터: {이름, 서블릿 묶음 아래 클래스(없으면 그대로 쓰는 타입), 클래스가 없을 때 타입}. */
    private static final String[][] IMPLICIT_OBJECTS = {
            {"request", REQUEST_CLASS, OBJECT},
            {"response", ".http.HttpServletResponse", OBJECT},
            {"pageContext", PAGE_CONTEXT_CLASS, OBJECT},
            {"session", ".http.HttpSession", OBJECT},
            {"application", ".ServletContext", OBJECT},
            {"config", ".ServletConfig", OBJECT},
            {"out", WRITER_CLASS, WRITER_FALLBACK},
            {"jspContext", ".jsp.JspContext", OBJECT}};
    private static final String METHOD_OPEN = "void __service(";
    private static final String METHOD_PARAMETERS_END = "Object page, Throwable exception) throws Throwable {\n";
    private static final String METHOD_CLOSE = "\n}";
    private static final String USE_BEAN = "jsp:useBean";
    private static final String JSP_PREFIX = "jsp:";
    /** JSTL 의 uri 에 드는 글: {@code http://java.sun.com/jsp/jstl/core} · {@code jakarta.tags.core}. */
    private static final List<String> JSTL_URI_MARKS = List.of("/jstl/", "jakarta.tags.");
    private static final char PREFIX_SEPARATOR = ':';
    private static final String ID = "id";
    private static final String CLASS = "class";
    private static final String TYPE = "type";
    private static final String NULL_INIT = " = null;\n";
    private static final String FRAGMENT_EXTENSION = "jspf";

    private final Set<String> imports = new LinkedHashSet<>();
    private final List<Piece> pieces = new ArrayList<>();
    private final StringBuilder beans = new StringBuilder();
    private String servletPackage;
    private boolean apiComplete;
    private boolean selfContained = true;

    private JspJavaPage() {
    }

    static @NotNull JspJavaPage of(@NotNull MoaJspFile file) {
        return CachedValuesManager.getCachedValue(file, () -> {
            JspJavaPage page = new JspJavaPage();
            page.servletPackage = servletPackage(file);
            page.apiComplete = page.servletPackage != null && exists(file, page.servletPackage + WRITER_CLASS)
                    && exists(file, page.servletPackage + PAGE_CONTEXT_CLASS);
            VirtualFile virtualFile = JspWeb.virtualFile(file);
            if (virtualFile != null && FRAGMENT_EXTENSION.equalsIgnoreCase(virtualFile.getExtension())) page.selfContained = false;
            page.collect(file, true, new HashSet<>(), 0);
            return CachedValueProvider.Result.create(page, PsiModificationTracker.MODIFICATION_COUNT);
        });
    }

    @NotNull List<Piece> pieces() {
        return pieces;
    }

    /** 서블릿 · JSP API 가 프로젝트에 다 있어 request · out · pageContext 의 타입을 아는가. */
    boolean apiComplete() {
        return apiComplete;
    }

    /** 스크립틀릿이 쓰는 이름이 모두 이 파일과 include 한 파일 안에 있다고 볼 수 있는가(다른 JSP 에 끼워 쓰는 조각 파일 등은 아니다). */
    boolean selfContained() {
        return selfContained;
    }

    /** 클래스를 여는 데까지: import 와 클래스 머리. */
    @NotNull String header() {
        StringBuilder out = new StringBuilder();
        if (servletPackage != null) {
            for (String suffix : IMPLICIT_IMPORTS) {
                out.append(IMPORT_OPEN).append(servletPackage).append(suffix).append(STATEMENT_END);
            }
        }
        for (String name : imports) {
            out.append(IMPORT_OPEN).append(name).append(STATEMENT_END);
        }
        out.append(CLASS_OPEN);
        if (servletPackage != null) out.append(CLASS_EXTENDS).append(servletPackage).append(SERVLET_CLASS);
        return out.append(CLASS_BODY_OPEN).toString();
    }

    /** 서비스 메서드를 여는 데까지: JSP 가 처음부터 주는 객체(request · out …)와 jsp:useBean 이 만든 변수. */
    @NotNull String methodOpen(@NotNull PsiFile file) {
        StringBuilder out = new StringBuilder(METHOD_OPEN);
        for (String[] object : IMPLICIT_OBJECTS) {
            String className = servletPackage == null ? null : servletPackage + object[1];
            out.append(className != null && exists(file, className) ? className : object[2]).append(' ').append(object[0]).append(", ");
        }
        return out.append(METHOD_PARAMETERS_END).append(beans).toString();
    }

    static @NotNull String methodClose() {
        return METHOD_CLOSE;
    }

    private void collect(MoaJspFile jsp, boolean own, Set<VirtualFile> visited, int depth) {
        VirtualFile file = JspWeb.virtualFile(jsp);
        if (file == null || !visited.add(file) || depth > MAX_INCLUDE_DEPTH) {
            selfContained = false;
            return;
        }
        for (PsiElement child = jsp.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof JspScripting scripting) {
                if (scripting.isValidHost()) {
                    pieces.add(new Piece(scripting.code(), scripting.isExpression(), scripting.isDeclaration(), own ? scripting : null));
                }
            } else if (child instanceof JspDirective directive) {
                directive(jsp, file, directive, visited, depth);
            }
        }
        beans(jsp);
    }

    private void directive(MoaJspFile jsp, VirtualFile file, JspDirective directive, Set<VirtualFile> visited, int depth) {
        String name = directive.getName();
        if (JspDirectiveNames.INCLUDE.equals(name)) {
            String path = directive.value(JspDirectiveNames.FILE);
            VirtualFile included = path == null ? null : JspWeb.find(file, path);
            PsiFile psi = included == null || included.isDirectory() ? null : jsp.getManager().findFile(included);
            MoaJspFile includedJsp = JspWeb.jspFile(psi);
            if (includedJsp == null) {
                selfContained = false;
            } else {
                collect(includedJsp, false, visited, depth + 1);
            }
            return;
        }
        for (JspDirectiveAttribute attribute : directive.attributes()) {
            String value = attribute.value();
            if (!IMPORT_ATTRIBUTE.equals(attribute.getName()) || value == null) continue;
            for (String imported : value.split(IMPORT_SEPARATOR)) {
                if (!imported.isBlank()) imports.add(imported.trim());
            }
        }
    }

    /**
     * jsp:useBean 의 id 는 스크립틀릿에서 변수로 쓸 수 있다.
     * JSP 표준 액션 · JSTL 이 아닌 태그는 스크립틀릿 변수를 만들 수 있고(bean:define · portlet:defineObjects 등) 그 이름 · 타입은 알 수 없다.
     */
    private void beans(MoaJspFile jsp) {
        PsiFile html = jsp.getViewProvider().getPsi(HTMLLanguage.INSTANCE);
        if (html == null) return;
        Set<String> checked = new HashSet<>();
        for (XmlTag tag : PsiTreeUtil.findChildrenOfType(html, XmlTag.class)) {
            String tagName = tag.getName();
            int separator = tagName.indexOf(PREFIX_SEPARATOR);
            if (separator < 0) continue;
            if (!tagName.startsWith(JSP_PREFIX)) {
                String prefix = tagName.substring(0, separator);
                if (checked.add(prefix) && !standard(jsp, prefix)) selfContained = false;
                continue;
            }
            String id = JspElModel.value(tag, ID);
            if (!USE_BEAN.equals(tagName) || id == null) continue;
            String type = JspElModel.value(tag, TYPE) != null ? JspElModel.value(tag, TYPE) : JspElModel.value(tag, CLASS);
            if (!javaName(id) || type == null || !javaType(type)) {
                selfContained = false;
                continue;
            }
            beans.append(type.trim()).append(' ').append(id).append(NULL_INIT);
        }
    }

    /** 이 접두어가 JSTL 인가(uri 로 본다). */
    private static boolean standard(MoaJspFile jsp, String prefix) {
        JspTaglibs.Lib lib = JspTaglibs.lib(jsp, prefix);
        if (lib == null) return false;
        for (String uri : lib.tld().uris()) {
            for (String mark : JSTL_URI_MARKS) {
                if (uri.contains(mark)) return true;
            }
        }
        return false;
    }

    private static boolean javaName(String text) {
        if (text.isEmpty() || !Character.isJavaIdentifierStart(text.charAt(0))) return false;
        for (int i = 1; i < text.length(); i++) {
            if (!Character.isJavaIdentifierPart(text.charAt(i))) return false;
        }
        return true;
    }

    /** 점으로 이은 이름만(자바 글에 그대로 끼워도 다른 문장이 되지 않게). */
    private static boolean javaType(String text) {
        for (String part : text.trim().split("\\.", -1)) {
            if (!javaName(part)) return false;
        }
        return true;
    }

    private static @Nullable String servletPackage(PsiFile file) {
        for (String candidate : JspElModel.SERVLET_PACKAGES) {
            if (exists(file, candidate + REQUEST_CLASS)) return candidate;
        }
        return null;
    }

    private static boolean exists(PsiFile file, String className) {
        return JavaPsiFacade.getInstance(file.getProject()).findClass(className, file.getResolveScope()) != null;
    }
}
