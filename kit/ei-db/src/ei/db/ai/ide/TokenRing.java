package ei.db.ai.ide;

import com.intellij.ui.JBColor;
import com.intellij.util.ui.GraphicsUtil;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.NamedColorUtil;
import ei.db.EiDbBundle;
import ei.db.ai.AiTokens;

import javax.swing.*;
import java.awt.*;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;

/** 모델이 한 번에 읽는 글을 얼마나 썼는지 보이는 동그라미. 많이 차면 색이 바뀌고, 마우스를 올리면 무엇이 얼마나 썼는지 적힌다. */
final class TokenRing {
  private static final int SIZE = 16;
  private static final int LINE = 2;
  private static final double TRACK = 0.18;

  private final AiChip chip;
  private AiTokens tokens = AiTokens.NONE;
  /** 다음 질문부터 앞 대화를 줄여 보내는가. */
  private boolean soon;

  TokenRing(Runnable clicked) {
    chip = AiChip.button("", new Ring(), EiDbBundle.message("ai.tokens.none"), clicked);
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
    chip.setToolTipText("<html>" + tip.replace("\n", "<br>") + "</html>");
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
