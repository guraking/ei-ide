package local.bootservers;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowManager;
import org.jetbrains.annotations.NotNull;

/**
 * 주 메뉴 「Moa › 서버」의 「… 창」 항목: 그 도구 창을 연다.
 * 프로젝트 창 밖에서는 꺼지고, 창이 아직 없으면 아무 일도 하지 않는다.
 */
public final class MoaMenu {
    /** plugin.xml 의 toolWindow id 와 같아야 한다. */
    private static final String SERVERS_ID = "Servers";
    private static final String MEMO_ID = "Secure Memo";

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

    public static final class ServersWindow extends Window {
        public ServersWindow() { super(SERVERS_ID); }
    }

    public static final class MemoWindow extends Window {
        public MemoWindow() { super(MEMO_ID); }
    }
}
