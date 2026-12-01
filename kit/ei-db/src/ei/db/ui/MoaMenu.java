package ei.db.ui;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.options.Configurable;
import com.intellij.openapi.options.ShowSettingsUtil;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowManager;
import ei.db.console.Backups;
import ei.db.mybatis.DocCommentSettings;
import org.jetbrains.annotations.NotNull;

/**
 * 주 메뉴 「Moa › 데이터베이스 · 코드 만들기」의 「… 창」 · 「… 설정」 항목.
 * 창 항목은 그 도구 창을 열고(프로젝트 창 밖에서는 꺼짐, 창이 아직 없으면 아무 일도 안 함), 설정 항목은 설정 창의 그 쪽을 연다.
 */
public final class MoaMenu {
  /** plugin.xml 의 toolWindow id 와 같아야 한다. */
  private static final String DATABASE_ID = "EI Database";
  private static final String RESULT_ID = "EI Database Result";
  private static final String CODE_FLOW_ID = "ei.db.CodeFlow";

  private MoaMenu() {}

  abstract static class Window extends AnAction implements DumbAware {
    private final String toolWindowId;

    Window(String toolWindowId) { this.toolWindowId = toolWindowId; }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.BGT; }

    @Override
    public void update(@NotNull AnActionEvent e) { e.getPresentation().setEnabled(e.getProject() != null); }

    @Override
    public void actionPerformed(@NotNull AnActionEvent e) {
      Project project = e.getProject();
      if (project == null) return;
      ToolWindow window = ToolWindowManager.getInstance(project).getToolWindow(toolWindowId);
      if (window != null) window.activate(null);
    }
  }

  abstract static class Settings extends AnAction implements DumbAware {
    private final Class<? extends Configurable> page;

    Settings(Class<? extends Configurable> page) { this.page = page; }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.BGT; }

    @Override
    public void actionPerformed(@NotNull AnActionEvent e) {
      ShowSettingsUtil.getInstance().showSettingsDialog(e.getProject(), page);
    }
  }

  public static final class DatabaseWindow extends Window {
    public DatabaseWindow() { super(DATABASE_ID); }
  }

  public static final class ResultWindow extends Window {
    public ResultWindow() { super(RESULT_ID); }
  }

  public static final class CodeFlowWindow extends Window {
    public CodeFlowWindow() { super(CODE_FLOW_ID); }
  }

  public static final class DocCommentPage extends Settings {
    public DocCommentPage() { super(DocCommentSettings.Page.class); }
  }

  public static final class BackupPage extends Settings {
    public BackupPage() { super(Backups.Page.class); }
  }
}
