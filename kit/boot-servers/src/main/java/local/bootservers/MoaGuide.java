package local.bootservers;

import com.intellij.ide.BrowserUtil;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.application.ApplicationInfo;
import com.intellij.openapi.application.PathManager;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.fileEditor.impl.HTMLEditorProvider;
import com.intellij.openapi.fileEditor.impl.HTMLVirtualFile;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.ui.JBColor;
import com.intellij.ui.jcef.JBCefApp;
import org.jetbrains.annotations.NotNull;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 주 메뉴 「Moa › 사용 설명서」: jar 에 든 설명서를 에디터 탭에 연다. 이미 열려 있으면 그 탭으로 간다.
 * 연 프로젝트가 없거나 내장 브라우저를 못 쓰면 임시 파일로 만들어 PC 의 브라우저로 연다.
 */
public final class MoaGuide extends AnAction implements DumbAware {
    /** kit/compile_plugins.py 의 EXTRA_FILES 가 docs/index.html 을 넣는 자리. */
    private static final String RESOURCE = "/guide/index.html";
    private static final String TEMP_FILE = "moa-guide.html";

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.BGT; }

    @Override
    public void actionPerformed(@NotNull AnActionEvent e) {
        Project project = e.getProject();
        String title = BootServersBundle.message("guide.title");
        try {
            if (project == null || !JBCefApp.isSupported()) {
                Path file = Path.of(PathManager.getTempPath(), TEMP_FILE);
                Files.createDirectories(file.getParent());
                Files.writeString(file, html());
                BrowserUtil.browse(file);
                return;
            }
            FileEditorManager editors = FileEditorManager.getInstance(project);
            for (VirtualFile open : editors.getOpenFiles()) {
                if (open instanceof HTMLVirtualFile && open.getName().equals(title)) {
                    editors.openFile(open, true);
                    return;
                }
            }
            HTMLEditorProvider.openEditor(project, title, html());
        } catch (IOException ex) {
            Messages.showErrorDialog(project, BootServersBundle.message("guide.failed", ex.getMessage()), title);
        }
    }

    private static String html() throws IOException {
        try (InputStream in = MoaGuide.class.getResourceAsStream(RESOURCE)) {
            if (in == null) throw new FileNotFoundException(RESOURCE);
            return GuideText.offline(new String(in.readAllBytes(), StandardCharsets.UTF_8),
                    ApplicationInfo.getInstance().getBuild().asStringWithoutProductCode(), !JBColor.isBright());
        }
    }
}
