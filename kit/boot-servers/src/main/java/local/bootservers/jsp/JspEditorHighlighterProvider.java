package local.bootservers.jsp;

import com.intellij.lang.html.HTMLLanguage;
import com.intellij.lang.java.JavaLanguage;
import com.intellij.openapi.editor.JspHighlighterColors;
import com.intellij.openapi.editor.colors.EditorColorsScheme;
import com.intellij.openapi.editor.ex.util.LayerDescriptor;
import com.intellij.openapi.editor.ex.util.LayeredLexerEditorHighlighter;
import com.intellij.openapi.editor.highlighter.EditorHighlighter;
import com.intellij.openapi.fileTypes.EditorHighlighterProvider;
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.fileTypes.SyntaxHighlighter;
import com.intellij.openapi.fileTypes.SyntaxHighlighterFactory;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.tree.IElementType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * JSP 편집기의 색: JSP 조각 위에 HTML 글은 HTML 색, script · style 안 글은 JavaScript · CSS 색,
 * 스크립틀릿 안 글은 자바 색, EL 안 글은 키워드 · 글 · 숫자 색으로 덧칠한다.
 */
public final class JspEditorHighlighterProvider implements EditorHighlighterProvider {

    private static final String JOINED = "";
    /** 스크립틀릿끼리는 줄을 바꿔 잇는다(앞 조각 끝의 줄 주석이 다음 조각을 삼키지 않게). */
    private static final String JAVA_SEPARATOR = "\n";
    /** EL 끼리도 줄을 바꿔 잇는다(닫지 않은 글이 다음 EL 로 넘어가지 않게). */
    private static final String EL_SEPARATOR = "\n";

    @Override
    public EditorHighlighter getEditorHighlighter(@Nullable Project project, @NotNull FileType fileType, @Nullable VirtualFile file,
                                                  @NotNull EditorColorsScheme colors) {
        LayeredLexerEditorHighlighter highlighter = new LayeredLexerEditorHighlighter(new JspSyntaxHighlighter(), colors);
        layer(highlighter, JspTypes.HTML_TEXT, SyntaxHighlighterFactory.getSyntaxHighlighter(HTMLLanguage.INSTANCE, project, null),
                JOINED, null);
        layer(highlighter, JspTypes.SCRIPT_TEXT, JspTextMateLayer.of(project, JspTextMateLayer.SCRIPT_SAMPLE), JOINED, null);
        layer(highlighter, JspTypes.STYLE_TEXT, JspTextMateLayer.of(project, JspTextMateLayer.STYLE_SAMPLE), JOINED, null);
        layer(highlighter, JspTypes.JAVA_CODE, SyntaxHighlighterFactory.getSyntaxHighlighter(JavaLanguage.INSTANCE, project, null),
                JAVA_SEPARATOR, JspHighlighterColors.JSP_SCRIPTING_BACKGROUND);
        layer(highlighter, JspTypes.EL_BODY, new JspElHighlighter(), EL_SEPARATOR, null);
        return highlighter;
    }

    private static void layer(LayeredLexerEditorHighlighter highlighter, IElementType type, @Nullable SyntaxHighlighter layer,
                              String separator, @Nullable com.intellij.openapi.editor.colors.TextAttributesKey background) {
        if (layer != null) highlighter.registerLayer(type, new LayerDescriptor(layer, separator, background));
    }
}
