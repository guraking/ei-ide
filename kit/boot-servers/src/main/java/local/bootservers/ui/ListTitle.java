package local.bootservers.ui;

import com.intellij.ui.SimpleColoredComponent;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;

import java.awt.FontMetrics;
import java.awt.Rectangle;
import javax.swing.JList;
import javax.swing.JViewport;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;

/** 가로 막대가 없는 목록에서 폭을 넘는 제목의 끝을 「...」 로 줄인다. */
public final class ListTitle {

    /** 새 UI 목록이 줄 양 끝에 두는 여백. */
    private static final int ROW_MARGIN = 24;

    private ListTitle() {
    }

    /**
     * 목록 폭에 맞춘 제목.
     *
     * @param row   앞 글(그룹 이름)까지 넣은 줄
     * @param after 제목 뒤에 이어 붙일 글. 이 글이 들어갈 자리는 남긴다
     */
    public static @NotNull String fit(@NotNull JList<?> list, @NotNull SimpleColoredComponent row, @NotNull String title, @NotNull String after) {
        int width = list.getParent() instanceof JViewport view ? view.getWidth() : 0;
        if (width <= 0) {
            return title;
        }
        FontMetrics metrics = list.getFontMetrics(list.getFont());
        int room = width - row.getPreferredSize().width - metrics.stringWidth(after) - JBUI.scale(ROW_MARGIN);
        return SwingUtilities.layoutCompoundLabel(metrics, title, null, SwingConstants.CENTER, SwingConstants.LEFT, SwingConstants.CENTER,
                SwingConstants.TRAILING, new Rectangle(0, 0, Math.max(0, room), metrics.getHeight()), new Rectangle(), new Rectangle(), 0);
    }
}
