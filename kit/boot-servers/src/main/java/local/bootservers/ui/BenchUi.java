package local.bootservers.ui;

import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.editor.colors.EditorColorsManager;
import com.intellij.openapi.editor.colors.EditorFontType;
import com.intellij.openapi.editor.highlighter.EditorHighlighterFactory;
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.fileTypes.FileTypeManager;
import com.intellij.openapi.fileTypes.FileTypeRegistry;
import com.intellij.openapi.fileTypes.UnknownFileType;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.text.HtmlChunk;
import com.intellij.testFramework.LightVirtualFile;
import com.intellij.ui.EditorTextField;
import com.intellij.ui.JBColor;
import com.intellij.ui.OnePixelSplitter;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBTextArea;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Font;

/** 예제 찾기 · 내 파일로 보기 창이 같이 쓰는 화면 조각. */
public final class BenchUi {

    public static final int PADDING = 6;
    public static final Color ERROR = JBColor.namedColor("Label.errorForeground", new JBColor(0xC7222D, 0xFF5261));
    public static final Color SUCCESS = JBColor.namedColor("Label.successForeground", new JBColor(0x208A3C, 0x5FB865));

    private BenchUi() {
    }

    /** 영역 하나: 머리줄(왼쪽 west, 오른쪽 east) 아래 밑줄 한 줄, 그 아래 본문. */
    public static JComponent column(JComponent west, @Nullable JComponent east, JComponent body) {
        JPanel head = new JPanel(new BorderLayout(JBUI.scale(PADDING), 0));
        head.add(west, east == null ? BorderLayout.WEST : BorderLayout.CENTER);
        if (east != null) {
            head.add(east, BorderLayout.EAST);
        }
        head.setBorder(JBUI.Borders.compound(JBUI.Borders.customLineBottom(JBColor.border()), JBUI.Borders.empty(PADDING / 2, PADDING)));
        JPanel panel = new JPanel(new BorderLayout());
        panel.add(head, BorderLayout.NORTH);
        panel.add(body, BorderLayout.CENTER);
        return panel;
    }

    public static JBLabel label(String text) {
        JBLabel label = new JBLabel(text);
        label.setToolTipText(text);
        label.setForeground(UIUtil.getContextHelpForeground());
        return label;
    }

    /** key 는 분할 비율을 기억하는 이름. */
    public static OnePixelSplitter splitter(boolean vertical, float proportion, String key, JComponent first, JComponent second) {
        OnePixelSplitter s = new OnePixelSplitter(vertical, proportion);
        s.setSplitterProportionKey(key);
        s.setHonorComponentsMinimumSize(false);
        s.setFirstComponent(first);
        s.setSecondComponent(second);
        return s;
    }

    public static Font editorFont() {
        return UIUtil.getFontWithFallback(EditorColorsManager.getInstance().getGlobalScheme().getFont(EditorFontType.PLAIN));
    }

    /** 문장이면 줄을 접고, 로그 · 결과(에디터 글꼴)는 접지 않는다. */
    public static JBTextArea textArea(Font font, boolean editable) {
        JBTextArea area = new JBTextArea();
        area.setFont(font);
        area.setEditable(editable);
        boolean sentence = font.equals(JBFont.label());
        area.setLineWrap(sentence);
        area.setWrapStyleWord(sentence);
        area.setBorder(JBUI.Borders.empty(PADDING));
        area.getEmptyText().setFont(JBFont.label());
        return area;
    }

    /** 확장자 테이블에 없으면(TextMate 가 맡는 .js · .ts · .vue) 메모리 파일을 감지시켜 TextMate 타입을 받는다. 감지도 안 되면 색 없는 텍스트. */
    public static FileType fileType(String name) {
        FileType type = FileTypeManager.getInstance().getFileTypeByExtension(name.substring(name.lastIndexOf('.') + 1));
        return type != UnknownFileType.INSTANCE ? type : FileTypeRegistry.getInstance().getFileTypeByFile(new LightVirtualFile(name, ""));
    }

    /** extension 에 맞는 색을 입힌 코드 영역. 문서에 PSI 가 없어 오류 검사는 없고 글자 색만 입힌다. */
    public static EditorTextField codeField(Project project, String extension, String text) {
        String name = "Example." + extension;
        FileType type = fileType(name);
        Document document = EditorFactory.getInstance().createDocument(text);
        EditorTextField field = new EditorTextField(document, project, type, false, false);
        field.setFontInheritedFromLAF(false);
        field.addSettingsProvider(e -> {
            e.setVerticalScrollbarVisible(true);
            e.setHorizontalScrollbarVisible(true);
            e.getSettings().setLineNumbersShown(true);
            e.getSettings().setFoldingOutlineShown(false);
            e.getSettings().setAdditionalLinesCount(0);
            e.getContentComponent().setBorder(JBUI.Borders.empty(PADDING));
            e.setBorder(JBUI.Borders.empty());
            e.setHighlighter(EditorHighlighterFactory.getInstance().createEditorHighlighter(project, new LightVirtualFile(name, type, "")));
        });
        field.setBorder(JBUI.Borders.empty());
        return field;
    }

    /** 영역이 좁으면 줄을 바꿔 다 보이게(JBLabel 은 HTML 문자열만 접는다). */
    public static String wrapped(String text) {
        return text.isEmpty() ? "" : HtmlChunk.text(text).wrapWith(HtmlChunk.html()).toString();
    }
}
