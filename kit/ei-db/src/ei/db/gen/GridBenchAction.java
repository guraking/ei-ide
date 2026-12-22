package ei.db.gen;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * 「AG Grid 작업대…」(Moa · 에디터 우클릭 Moa ▸). 자바 DTO 에서 열면 커서가 있는 클래스로 「DTO 로 컬럼 만들기」를, 그 밖에는 예제를 연다.
 */
public final class GridBenchAction extends DumbAwareAction {
  @Override
  public @NotNull ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.BGT; }

  @Override
  public void update(@NotNull AnActionEvent e) {
    e.getPresentation().setEnabledAndVisible(e.getProject() != null);
  }

  @Override
  public void actionPerformed(@NotNull AnActionEvent e) {
    Project project = e.getProject();
    if (project == null) return;
    Editor editor = e.getData(CommonDataKeys.EDITOR);
    PsiFile file = e.getData(CommonDataKeys.PSI_FILE);
    String dto = null;
    if (editor != null && file != null) {
      int offset = editor.getCaretModel().getOffset();
      dto = ReadAction.compute(() -> {
        PsiClass c = TsRead.classAt(file, offset);
        List<String> names = c == null ? List.of() : TsRead.collect(List.of(c), 1);
        return names.isEmpty() ? null : names.get(0);
      });
    }
    GridBenchDialog.open(project, dto);
  }
}
