package local.bootservers.wordread;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NotNull;

import java.util.Locale;
import java.util.Set;

/**
 * 주 메뉴 Moa · 에디터 우클릭 Moa ▸ 의 「단어로 읽기 작업대…」.
 * 에디터에서 고른 텍스트가 있으면 그 텍스트를, 로그 · txt 를 열어 두었으면 그 파일을 「내 파일로 보기」 에 담아 연다.
 */
public final class WordReadBenchAction extends DumbAwareAction {

    private static final Set<String> TEXT_EXTENSIONS = Set.of("log", "txt", "out");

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
        VirtualFile file = e.getData(CommonDataKeys.VIRTUAL_FILE);
        String selected = editor != null ? editor.getSelectionModel().getSelectedText() : null;
        boolean readable = file != null && file.isInLocalFileSystem() && file.getExtension() != null
                && TEXT_EXTENSIONS.contains(file.getExtension().toLowerCase(Locale.ROOT));
        WordReadBenchDialog.open(project, selected, readable ? file.getPath() : null);
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.BGT;
    }
}
