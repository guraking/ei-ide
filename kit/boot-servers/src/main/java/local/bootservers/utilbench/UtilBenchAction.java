package local.bootservers.utilbench;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.JavaDirectoryService;
import com.intellij.psi.PsiDirectory;
import com.intellij.psi.PsiManager;
import com.intellij.psi.PsiPackage;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/** 주 메뉴 Moa · 에디터 우클릭 Moa ▸ 의 「Util 모음…」. 클래스는 마지막에 쓴 패키지에 만든다. */
public class UtilBenchAction extends DumbAwareAction {

    @Override
    public void update(@NotNull AnActionEvent e) {
        e.getPresentation().setEnabledAndVisible(e.getProject() != null);
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent e) {
        Project project = e.getProject();
        if (project != null) {
            UtilBenchDialog.open(project, null, null);
        }
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.BGT;
    }

    /** 프로젝트 창 자바 패키지 우클릭 Moa ▸ 「Util 클래스 만들기…」: 그 패키지에 만들게 열린다. 패키지 폴더에서만 보인다. */
    public static final class InPackage extends UtilBenchAction {

        @Override
        public void update(@NotNull AnActionEvent e) {
            Project project = e.getProject();
            e.getPresentation().setEnabledAndVisible(project != null && packageOf(project, e.getData(CommonDataKeys.VIRTUAL_FILE)) != null);
        }

        @Override
        public void actionPerformed(@NotNull AnActionEvent e) {
            Project project = e.getProject();
            VirtualFile dir = e.getData(CommonDataKeys.VIRTUAL_FILE);
            String pkg = project == null ? null : packageOf(project, dir);
            if (pkg != null) {
                UtilBenchDialog.open(project, dir, pkg);
            }
        }

        /** 소스 폴더 안 패키지 폴더의 패키지 이름. 소스 폴더 맨 위(기본 패키지) · 소스 밖 폴더면 null. */
        private static @Nullable String packageOf(Project project, @Nullable VirtualFile dir) {
            if (dir == null || !dir.isValid() || !dir.isDirectory()) {
                return null;
            }
            PsiDirectory psi = PsiManager.getInstance(project).findDirectory(dir);
            PsiPackage p = psi == null ? null : JavaDirectoryService.getInstance().getPackage(psi);
            return p == null || p.getQualifiedName().isEmpty() ? null : p.getQualifiedName();
        }
    }
}
