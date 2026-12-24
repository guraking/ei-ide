package local.bootservers.spring;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * 주 메뉴 Moa · 에디터 우클릭 Moa ▸ 의 「Spring 어노테이션 작업대…」.
 * 하위 클래스 Security 는 「로그인 · 권한 작업대…」.
 * 커서가 어노테이션 위에 있으면 그 어노테이션으로, 짧은 글을 골랐으면 그 글로 찾은 채 연다.
 */
public class SpringBenchAction extends DumbAwareAction {

    private final SpringBenchDialog.Kind kind;

    public SpringBenchAction() {
        this(SpringBenchDialog.Kind.SPRING);
    }

    private SpringBenchAction(SpringBenchDialog.Kind kind) {
        this.kind = kind;
    }

    public static final class Security extends SpringBenchAction {
        public Security() {
            super(SpringBenchDialog.Kind.SECURITY);
        }
    }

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
            find = selected != null ? selected : annotationAt(editor.getDocument().getCharsSequence(), editor.getCaretModel().getOffset());
        }
        SpringBenchDialog.open(project, editor, find, kind);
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
