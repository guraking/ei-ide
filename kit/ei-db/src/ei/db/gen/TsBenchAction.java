package ei.db.gen;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.LangDataKeys;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * 「Java → TS 타입 만들기…」(Moa ▸ 작업대 · 편집기 우클릭 Moa ▸ 작업대 · 프로젝트 창 우클릭 Moa ▸).
 * 자바 편집기에서 열면 커서가 있는 클래스를, 프로젝트 창에서 열면 고른 클래스 · 파일 · 패키지(하위까지)의 클래스를 넣고 연다. 그 밖에는 예제 탭으로 연다.
 */
public final class TsBenchAction extends DumbAwareAction {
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
    if (editor != null && file != null) {
      int offset = editor.getCaretModel().getOffset();
      String qn = ReadAction.compute(() -> {
        PsiClass c = TsRead.classAt(file, offset);
        return c == null ? null : c.getQualifiedName();
      });
      TsBenchDialog.open(project, qn == null ? List.of() : List.of(qn));
      return;
    }
    PsiElement[] picked = e.getData(LangDataKeys.PSI_ELEMENT_ARRAY);
    if (picked == null || picked.length == 0) {
      TsBenchDialog.open(project, List.of());
      return;
    }
    List<String> classes;
    try {
      classes = ProgressManager.getInstance().runProcessWithProgressSynchronously(
          () -> ReadAction.compute(() -> TsRead.collect(List.of(picked), TsRead.MAX_CLASSES)), "TS 로 만들 클래스를 찾는 중", true, project);
    } catch (ProcessCanceledException ex) {
      return;
    }
    if (classes != null) TsBenchDialog.open(project, classes);
  }
}
