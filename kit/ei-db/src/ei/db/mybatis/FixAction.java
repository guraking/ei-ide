package ei.db.mybatis;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/** 화면 파일 편집기 우클릭 「고칠 곳 찾기」: 글자 위치의 버튼 · 함수에서 시작한다. 결과는 코드 흐름 도구 창의 「고칠 곳 찾기」 탭에 보인다. */
public class FixAction extends AnAction {
  @Override
  public @NotNull ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.BGT; }

  @Override
  public void update(@NotNull AnActionEvent e) {
    e.getPresentation().setEnabledAndVisible(e.getProject() != null && file(e) != null);
  }

  @Override
  public void actionPerformed(@NotNull AnActionEvent e) {
    Project project = e.getProject();
    Editor editor = e.getData(CommonDataKeys.EDITOR);
    VirtualFile file = file(e);
    if (project != null && editor != null && file != null) open(project, file, editor.getCaretModel().getOffset());
  }

  void open(Project project, VirtualFile file, int offset) { CodeFlowView.showFix(project, file, offset); }

  /** 화면 파일 편집기 우클릭 「이 화면처럼 새로 만들기」. 결과는 코드 흐름 도구 창의 「새로 만들기」 탭에 보인다. */
  public static final class New extends FixAction {
    @Override
    void open(Project project, VirtualFile file, int offset) { CodeFlowView.show(project, NewTab.class, t -> t.start(file)); }
  }

  /** 편집기의 화면 파일. 아니면 null. */
  private static @Nullable VirtualFile file(AnActionEvent e) {
    Editor editor = e.getData(CommonDataKeys.EDITOR);
    VirtualFile f = editor == null ? null : FileDocumentManager.getInstance().getFile(editor.getDocument());
    return f != null && f.isInLocalFileSystem() && CodeFlow.isFront(f) ? f : null;
  }
}
