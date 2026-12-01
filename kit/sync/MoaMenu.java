package kinggura.sync;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.options.Configurable;
import com.intellij.openapi.options.ShowSettingsUtil;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowManager;
import org.jetbrains.annotations.NotNull;

/**
 * 주 메뉴 「Moa › Git · SVN」의 「… 창」 · 「… 설정」 항목.
 * 창 항목은 그 도구 창을 열고(프로젝트 창 밖에서는 꺼짐, 창이 아직 없으면 아무 일도 안 함), 설정 항목은 설정 창의 그 쪽을 연다.
 */
public final class MoaMenu {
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

  public static final class HistoryWindow extends Window {
    public HistoryWindow() { super(ProjectHistoryPanel.ID); }
  }

  public static final class GitLoginPage extends Settings {
    public GitLoginPage() { super(GitLoginConfigurable.class); }
  }

  public static final class SyncPage extends Settings {
    public SyncPage() { super(SyncSettings.class); }
  }

  public static final class CommitNamesPage extends Settings {
    public CommitNamesPage() { super(CommitSummarySettings.class); }
  }
}
