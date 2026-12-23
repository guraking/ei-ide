package ei.db.mybatis;

import com.intellij.openapi.actionSystem.CommonShortcuts;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextArea;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBUI;
import com.intellij.ui.components.TextComponentEmptyText;
import ei.db.ai.AiImages;
import org.jetbrains.annotations.NotNull;

import javax.swing.AbstractAction;
import javax.swing.JComponent;
import javax.swing.KeyStroke;
import javax.swing.ScrollPaneConstants;
import javax.swing.event.DocumentEvent;
import javax.swing.text.DefaultEditorKit;
import java.awt.Dimension;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.io.IOException;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** 여러 줄 입력 칸: Enter 는 실행, Shift+Enter 는 줄 바꿈(「AI 대화」 창과 같다). 글이 늘면 탭 높이의 SHARE 까지 커진다. */
final class RequestBox extends JBScrollPane {
  private static final int ROWS = 2;
  private static final double SHARE = 0.3;
  private static final String RUN = "ei.db.request.run";
  private final JBTextArea area = new JBTextArea(ROWS, 1);
  private final JComponent tab;

  RequestBox(JComponent tab, String hint, Runnable run) {
    super(ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
    this.tab = tab;
    setViewportView(area);
    area.setFont(JBFont.label());
    area.getEmptyText().setText(hint);
    // 커서가 있어도 비어 있으면 안내문을 보인다(열자마자 커서가 온다).
    area.putClientProperty(TextComponentEmptyText.STATUS_VISIBLE_FUNCTION, (Predicate<JBTextArea>)a -> a.getText().isEmpty());
    area.setLineWrap(true);
    area.setWrapStyleWord(true);
    area.setMargin(JBUI.insets(3, 6));
    area.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), RUN);
    area.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, KeyEvent.SHIFT_DOWN_MASK), DefaultEditorKit.insertBreakAction);
    area.getActionMap().put(RUN, new AbstractAction() {
      @Override public void actionPerformed(ActionEvent e) { run.run(); }
    });
    // Tab 은 글에 들어가지 않고 다음 칸으로 간다.
    area.setFocusTraversalKeys(java.awt.KeyboardFocusManager.FORWARD_TRAVERSAL_KEYS, null);
    area.setFocusTraversalKeys(java.awt.KeyboardFocusManager.BACKWARD_TRAVERSAL_KEYS, null);
    area.getDocument().addDocumentListener(new DocumentAdapter() {
      @Override protected void textChanged(@NotNull DocumentEvent e) { revalidate(); }
    });
  }

  /** 클립보드에 그림이 있을 때의 붙여넣기. take 는 그림(data:image/png;base64,…), failed 는 그림을 못 읽은 까닭을 받는다. */
  void onImage(Consumer<String> take, Consumer<String> failed) {
    // IDE 의 붙여넣기보다 먼저 받아야 그림이 붙는다.
    DumbAwareAction.create(e -> {
      try {
        String image = AiImages.fromClipboard();
        if (image == null) area.paste();
        else take.accept(image);
      }
      catch (IOException ex) {
        failed.accept(ex.getMessage());
      }
    }).registerCustomShortcutSet(CommonShortcuts.getPaste(), area);
  }

  /** 적힌 글 뒤에 새 줄로 더한다. */
  void add(String more) { area.setText(text().isEmpty() ? more : area.getText().stripTrailing() + "\n" + more); }

  String text() { return area.getText().trim(); }

  void focus() { area.requestFocusInWindow(); }

  @Override
  public Dimension getPreferredSize() {
    int frame = getInsets().top + getInsets().bottom;
    int least = area.getFontMetrics(area.getFont()).getHeight() * ROWS + area.getInsets().top + area.getInsets().bottom;
    int height = Math.max(least, Math.min(area.getPreferredSize().height, (int)(tab.getHeight() * SHARE)));
    return new Dimension(super.getPreferredSize().width, height + frame);
  }

  @Override
  public Dimension getMinimumSize() { return new Dimension(0, getPreferredSize().height); }
}
