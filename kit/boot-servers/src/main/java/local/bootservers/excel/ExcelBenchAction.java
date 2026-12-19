package local.bootservers.excel;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;

/** 주 메뉴 Moa · 에디터 우클릭 Moa ▸ 의 「엑셀 작업대…」. 에디터에서 열면 「에디터에 넣기」 가 그 커서 · 선택 자리에 넣는다. */
public final class ExcelBenchAction extends DumbAwareAction {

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
        ExcelBenchDialog.open(project, e.getData(CommonDataKeys.EDITOR));
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.BGT;
    }
}
