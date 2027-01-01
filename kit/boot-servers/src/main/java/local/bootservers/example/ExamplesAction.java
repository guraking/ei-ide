package local.bootservers.example;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/** 주 메뉴 Moa · 에디터 우클릭 Moa ▸ 의 「예제 찾기…」. 고른 짧은 글이나 커서 아래 어노테이션으로 찾은 채 연다. */
public final class ExamplesAction extends DumbAwareAction {

    /** 이보다 길게 고른 글은 코드로 보고 찾기에 넣지 않는다. */
    private static final int FIND_LIMIT = 40;

    @Override
    public void update(@NotNull AnActionEvent e) {
        e.getPresentation().setEnabledAndVisible(e.getProject() != null);
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent e) {
        Project project = e.getProject();
        if (project == null) {
            return;
        }
        Editor editor = e.getData(CommonDataKeys.EDITOR);
        String find = null;
        if (editor != null) {
            String selected = editor.getSelectionModel().getSelectedText();
            find = selected != null ? shortText(selected) : annotationAt(editor.getDocument().getCharsSequence(), editor.getCaretModel().getOffset());
        }
        new ExamplesDialog(project, find).show();
    }

    /** 찾기에 넣을 만한 한 줄 글, 아니면 null. */
    static @Nullable String shortText(String selected) {
        String text = selected.strip();
        return text.isEmpty() || text.length() > FIND_LIMIT || text.contains("\n") ? null : text;
    }

    /** offset 이 「@이름」 위(@ 앞 포함)에 있으면 「@이름」, 아니면 null. */
    static @Nullable String annotationAt(CharSequence text, int offset) {
        int start = Math.min(offset, text.length());
        if (start < text.length() && text.charAt(start) == '@') {
            start++;
        }
        while (start > 0 && Character.isJavaIdentifierPart(text.charAt(start - 1))) {
            start--;
        }
        if (start == 0 || text.charAt(start - 1) != '@') {
            return null;
        }
        int end = start;
        while (end < text.length() && Character.isJavaIdentifierPart(text.charAt(end))) {
            end++;
        }
        return end > start ? "@" + text.subSequence(start, end) : null;
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.BGT;
    }
}
