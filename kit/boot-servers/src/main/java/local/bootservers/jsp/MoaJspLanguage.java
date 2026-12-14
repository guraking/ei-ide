package local.bootservers.jsp;

import com.intellij.lang.Language;
import com.intellij.psi.templateLanguages.TemplateLanguage;

/**
 * Moa 의 JSP 언어. HTML 을 바탕 글로 두고 그 사이에 지시문 · 스크립틀릿 · EL 이 끼는 템플릿 언어다.
 * IntelliJ 의 JspLanguage 는 구현하지 않는다(그 표시가 붙으면 자바 쪽 코드가 Ultimate 의 JSP 구현이 있다고 보고 들어온다).
 */
public final class MoaJspLanguage extends Language implements TemplateLanguage {

    public static final MoaJspLanguage INSTANCE = new MoaJspLanguage();

    private MoaJspLanguage() {
        super("MoaJSP");
    }

    @Override
    public String getDisplayName() {
        return "JSP";
    }
}
