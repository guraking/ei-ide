package ei.db.gen;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import ei.db.mybatis.MapperBenchImport;
import ei.db.mybatis.MapperDoc;
import org.jetbrains.annotations.NotNull;

/**
 * 「MyBatis 작업대…」(Moa 메뉴 · 에디터 우클릭 Moa ▸). 매퍼 XML 에서 커서가 문장 안에 있으면 그 문장(쓰는 sql 조각 포함)을 가져와 열고,
 * 그 밖에는 첫 예제로 연다.
 */
public final class MyBatisBenchAction extends DumbAwareAction {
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
    CharSequence text = editor == null ? null : editor.getDocument().getImmutableCharSequence();
    if (text == null || !MapperDoc.isMapperText(text)) {
      MyBatisBenchDialog.open(project, null);
      return;
    }
    int offset = editor.getCaretModel().getOffset();
    MapperBenchImport.Imported imported;
    try {
      // 다른 매퍼 조각 · parameterType 을 찾느라 색인을 보므로 진행 창에서 읽는다.
      imported = ProgressManager.getInstance().runProcessWithProgressSynchronously(
          () -> ReadAction.compute(() -> MapperBenchImport.read(project, text, offset)), "매퍼 문장을 읽는 중", true, project);
    } catch (ProcessCanceledException ex) {
      return;
    }
    MyBatisBenchDialog.open(project, imported);
  }
}
