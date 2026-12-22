package local.bootservers.jsp;

import com.intellij.codeInsight.AutoPopupController;
import com.intellij.codeInsight.editorActions.TypedHandlerDelegate;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;

/** EL 안에서 점을 치면 속성 완성 목록을 띄운다. */
public final class JspElTypedHandler extends TypedHandlerDelegate {

    private static final char DOT = '.';
    private static final String EL_OPEN = "${";
    private static final char EL_CLOSE = '}';

    @Override
    public @NotNull Result checkAutoPopup(char typed, @NotNull Project project, @NotNull Editor editor, @NotNull PsiFile file) {
        if (typed == DOT && JspWeb.isJsp(file) && inEl(editor)) {
            AutoPopupController.getInstance(project).scheduleAutoPopup(editor);
        }
        return Result.CONTINUE;
    }

    /** 커서 앞, 같은 줄에 아직 닫지 않은 {@code ${} 가 있는가. */
    private static boolean inEl(Editor editor) {
        Document document = editor.getDocument();
        int caret = editor.getCaretModel().getOffset();
        int lineStart = document.getLineStartOffset(document.getLineNumber(caret));
        String before = document.getCharsSequence().subSequence(lineStart, caret).toString();
        int open = before.lastIndexOf(EL_OPEN);
        return open >= 0 && before.indexOf(EL_CLOSE, open) < 0;
    }
}
