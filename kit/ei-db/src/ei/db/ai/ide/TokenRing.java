package ei.db.ai.ide;

import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.ui.JBColor;
import com.intellij.util.ui.GraphicsUtil;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.NamedColorUtil;
import ei.db.EiDbBundle;
import ei.db.ai.AiTokens;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.util.function.Consumer;

/** 모델이 한 번에 읽는 글을 얼마나 썼는지 보이는 동그라미. 많이 차면 색이 바뀌고, 마우스를 올리면 UsagePopup 이 뜬다. */
final class TokenRing {
  private static final int SIZE = 16;
  private static final int LINE = 2;
  private static final double TRACK = 0.18;
  /** 마우스를 올리고 작은 창이 뜰 때까지(ms). */
  private static final int DELAY = 300;

  private final AiChip chip;
  private final Consumer<Boolean> open;
  private AiTokens tokens = AiTokens.NONE;
  /** 다음 질문부터 앞 대화를 줄여 보내는가. */
  private boolean soon;

  /** open 은 작은 창을 띄운다. 키보드(Tab 으로 와서 Enter · Space)로 열면 true 를 받는다. */
  TokenRing(Consumer<Boolean> open) {
    chip = AiChip.button("", new Ring(), null, this::keyed);
    chip.getAccessibleContext().setAccessibleName(EiDbBundle.message("ai.tokens.none"));
    this.open = open;
    Timer wait = new Timer(DELAY, e -> hovered());
    wait.setRepeats(false);
    chip.addMouseListener(new MouseAdapter() {
      @Override
      public void mouseEntered(MouseEvent e) { wait.restart(); }

      @Override
      public void mouseExited(MouseEvent e) { wait.stop(); }
    });
  }

  /** 마우스로 누르는 것은 받지 않는다(버튼은 마우스로 눌러도 포커스를 얻지 않는다). */
  private void keyed() {
    if (chip.isFocusOwner()) open.accept(true);
  }

  private void hovered() {
    Window window = SwingUtilities.getWindowAncestor(chip);
    // 열어 둔 메뉴 위에 겹쳐 뜨지 않는다.
    if (chip.isShowing() && window != null && window.isActive() && !JBPopupFactory.getInstance().isPopupActive()) open.accept(false);
  }

  AiChip chip() { return chip; }

  AiTokens now() { return tokens; }

  boolean soon() { return soon; }

  void show(AiTokens now) {
    tokens = now;
    soon = false;
    update();
  }

  void soon(boolean on) {
    soon = on;
    update();
  }

  private void update() {
    String tip = tokens.used() == 0 ? EiDbBundle.message("ai.tokens.none")
                 : (tokens.limit() > 0 ? EiDbBundle.message("ai.tokens.tip", tokens.used(), tokens.limit(), tokens.percent()) : EiDbBundle.message("ai.tokens.tip.unknown", tokens.used()))
                   + EiDbBundle.message("ai.tokens.parts", tokens.sent(), tokens.past(), tokens.rules(), tokens.answer()) + (soon ? EiDbBundle.message("ai.tokens.soon") : "");
    chip.getAccessibleContext().setAccessibleName(tip);
    chip.repaint();
  }

  private final class Ring implements Icon {
    @Override
    public void paintIcon(Component c, Graphics g, int x, int y) {
      Graphics2D g2 = (Graphics2D)g.create();
      GraphicsUtil.setupAAPainting(g2);
      float line = JBUI.scale((float)LINE);
      double d = getIconWidth() - line * 2;
      g2.setStroke(new BasicStroke(line, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
      g2.setColor(AiTranscript.mix(TRACK));
      g2.draw(new Ellipse2D.Double(x + line, y + line, d, d));
      g2.setColor(switch (tokens.level()) {
        case NORMAL -> soon ? JBColor.ORANGE : NamedColorUtil.getInactiveTextColor();
        case WARM -> JBColor.ORANGE;
        case HOT -> JBColor.RED;
      });
      g2.draw(new Arc2D.Double(x + line, y + line, d, d, 90, -360 * tokens.percent() / 100.0, Arc2D.OPEN));
      g2.dispose();
    }

    @Override
    public int getIconWidth() { return JBUI.scale(SIZE); }

    @Override
    public int getIconHeight() { return JBUI.scale(SIZE); }
  }
}
