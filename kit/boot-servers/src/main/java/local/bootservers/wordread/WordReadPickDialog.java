package local.bootservers.wordread;

import local.bootservers.BootServersBundle;
import local.bootservers.ui.BenchUi;
import local.bootservers.ui.DialogSize;

import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.JComponent;
import javax.swing.KeyStroke;
import java.awt.Dimension;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;

/** 「로그 · txt 읽기」. 내 파일이나 붙여 넣은 글에서 날짜와 단어로 필요한 부분만 보고, 같은 일을 하는 자바 코드를 가져간다. */
final class WordReadPickDialog extends DialogWrapper {

    static final String KEY = "KingGura.WordReadBench.";
    private static final float FIRST_SIZE = 0.8f;
    private static final String RUN_SHORTCUT = "control ENTER";

    private final WordReadPickPanel pick;

    /** selected(고른 글)나 file(연 로그 · txt) 이 있으면 담아 연다. 둘 다 있으면 고른 글이다. */
    WordReadPickDialog(Project project, @Nullable String selected, @Nullable String file) {
        super(project, null, true, IdeModalityType.MODELESS);
        pick = new WordReadPickPanel(project, getDisposable());
        setTitle(BootServersBundle.message("wordread.title"));
        getCancelAction().putValue(Action.NAME, BootServersBundle.message("example.close"));
        init();
        boolean picked = selected != null && !selected.isBlank();
        if (picked || file != null) {
            pick.fill(picked ? selected : null, picked ? null : file);
        }
    }

    @Override
    protected String getDimensionServiceKey() {
        return KEY + "size";
    }

    @Override
    public Dimension getInitialSize() {
        return DialogSize.ofScreen(FIRST_SIZE, FIRST_SIZE);
    }

    @Override
    protected Action @NotNull [] createLeftSideActions() {
        return new Action[]{action("wordread.refresh", pick::refresh), action("wordread.copy", () -> copy(false)),
                action("wordread.copy.class", () -> copy(true))};
    }

    @Override
    protected Action @NotNull [] createActions() {
        return new Action[]{getCancelAction()};
    }

    @Override
    protected @NotNull JComponent createCenterPanel() {
        JComponent root = pick.component();
        // 대화창의 Ctrl+Enter 는 IntelliJ 가 액션 단축키로 넘기지 않아 Swing 키로 받는다
        root.registerKeyboardAction(e -> pick.refresh(), KeyStroke.getKeyStroke(RUN_SHORTCUT), JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);
        return root;
    }

    /** whole 이면 import 와 main 까지 넣은 클래스로 복사한다. */
    private void copy(boolean whole) {
        String text = pick.code();
        if (text.isBlank()) {
            pick.setStatus(BootServersBundle.message("example.code.missing"), BenchUi.ERROR);
            return;
        }
        CopyPasteManager.getInstance().setContents(new StringSelection(whole ? WordReadBench.classText(text) : text));
        pick.setStatus(BootServersBundle.message(whole ? "wordread.copied.class" : "wordread.copied"), UIUtil.getContextHelpForeground());
    }

    private static Action action(String key, Runnable body) {
        return new AbstractAction(BootServersBundle.message(key)) {
            @Override
            public void actionPerformed(ActionEvent e) {
                body.run();
            }
        };
    }
}
