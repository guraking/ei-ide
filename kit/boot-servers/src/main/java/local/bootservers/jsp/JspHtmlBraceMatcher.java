package local.bootservers.jsp;

import com.intellij.openapi.fileTypes.FileType;
import com.intellij.xml.impl.XmlBraceMatcher;

/**
 * JSP 편집기의 괄호 짝: HTML 태그는 HTML 파일처럼(닫지 않는 br · img 등을 짝 없는 태그로 보지 않음),
 * JSP 표시는 JspBraceMatcher 의 짝으로 맞춘다.
 */
public final class JspHtmlBraceMatcher extends XmlBraceMatcher {

    @Override
    protected boolean isFileTypeWithSingleHtmlTags(FileType fileType) {
        return true;
    }
}
