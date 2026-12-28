package ei.db.ai.ide;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.ui.ScrollPaneFactory;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.panels.NonOpaquePanel;
import com.intellij.util.ui.JBUI;
import ei.db.EiDbBundle;
import ei.db.ai.app.WrapFlow;

import javax.imageio.ImageIO;
import javax.swing.ImageIcon;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import java.awt.BorderLayout;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Image;
import java.awt.Toolkit;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.List;
import java.util.function.IntConsumer;

/** 질문에 붙인 그림을 작은 그림으로 한 장씩 보이는 줄. 누르면 크게 보고, remove 가 있으면 한 장씩 뺀다. */
final class AiPics extends NonOpaquePanel {
  /** 작은 그림의 높이. */
  private static final int SIDE = 44;
  /** 크게 볼 때 화면에서 차지할 수 있는 몫. */
  private static final double SCREEN = 0.8;

  AiPics(int align) {
    super(new WrapFlow(align, JBUI.scale(4), JBUI.scale(2)));
    setVisible(false);
  }

  /** pics: data:image/png;base64,… 글들. remove: 한 장을 뺄 때 그 차례를 받는다(null 이면 빼는 단추 없음). */
  void show(List<String> pics, IntConsumer remove) {
    removeAll();
    for (int k = 0; k < pics.size(); k++) {
      BufferedImage img = decode(pics.get(k));
      if (img == null) continue;
      int at = k;
      JBLabel small = new JBLabel(new ImageIcon(img.getScaledInstance(-1, JBUI.scale(SIDE), Image.SCALE_SMOOTH)));
      small.setToolTipText(EiDbBundle.message("ai.image.open"));
      small.getAccessibleContext().setAccessibleName(EiDbBundle.message("ai.image.count", at + 1));
      small.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      small.setBorder(JBUI.Borders.customLine(JBUI.CurrentTheme.CustomFrameDecorations.separatorForeground()));
      small.addMouseListener(new MouseAdapter() {
        @Override public void mouseClicked(MouseEvent e) { open(img, small); }
      });
      JPanel one = new NonOpaquePanel(new BorderLayout());
      one.add(small, BorderLayout.CENTER);
      if (remove != null) one.add(AiChip.button("", AllIcons.Actions.Close, EiDbBundle.message("ai.image.clear"), () -> remove.accept(at)), BorderLayout.EAST);
      add(one);
    }
    setVisible(getComponentCount() > 0);
    revalidate();
    repaint();
  }

  private static void open(BufferedImage img, JBLabel from) {
    JScrollPane scroll = ScrollPaneFactory.createScrollPane(new JBLabel(new ImageIcon(img)), true);
    Dimension screen = Toolkit.getDefaultToolkit().getScreenSize();
    scroll.setPreferredSize(new Dimension((int)Math.min(img.getWidth() + JBUI.scale(20), screen.width * SCREEN), (int)Math.min(img.getHeight() + JBUI.scale(20), screen.height * SCREEN)));
    JBPopupFactory.getInstance().createComponentPopupBuilder(scroll, scroll).setResizable(true).setMovable(true).setRequestFocus(true).createPopup().showInCenterOf(from.getRootPane());
  }

  /** 그림으로 못 읽으면 null. */
  static BufferedImage decode(String dataUrl) {
    try {
      return ImageIO.read(new ByteArrayInputStream(Base64.getDecoder().decode(dataUrl.substring(dataUrl.indexOf(',') + 1))));
    }
    catch (IOException | IllegalArgumentException e) {
      return null;
    }
  }
}
