package local.bootservers.cron;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;

/**
 * 주 메뉴 Moa · 에디터 우클릭 Moa ▸ 의 「Cron 작업대…」. 커서가 @Scheduled(cron = "…") 줄(또는 바로 아래 메서드 줄)이나
 * application.yml · properties 의 cron 줄에 있으면 그 cron 값을 담아 열고, 「에디터에 넣기」 로 고친 식을 그 자리에 다시 넣는다.
 * 고른 글이 있으면 그 글을 cron 식으로 넣고, 「에디터에 넣기」 는 고른 자리를 바꾼다.
 */
public final class CronBenchAction extends DumbAwareAction {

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
        CronCode.Found found = null;
        if (editor != null) {
            String selected = editor.getSelectionModel().getSelectedText();
            found = selected != null && !selected.isBlank()
                    ? new CronCode.Found(selected.strip(), editor.getSelectionModel().getSelectionStart(), editor.getSelectionModel().getSelectionEnd(), "")
                    : CronCode.find(editor.getDocument().getText(), editor.getCaretModel().getOffset());
        }
        CronBenchDialog.open(project, editor, found);
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.BGT;
    }
}
