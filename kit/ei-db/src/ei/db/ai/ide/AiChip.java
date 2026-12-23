package ei.db.ai.ide;

import com.intellij.ui.JBColor;
import com.intellij.util.ui.GraphicsUtil;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.NamedColorUtil;
import com.intellij.util.ui.UIUtil;

import javax.swing.*;
import javax.swing.plaf.basic.BasicGraphicsUtils;
import javax.swing.plaf.basic.BasicToggleButtonUI;
import java.awt.*;
import java.awt.geom.RoundRectangle2D;

/** 「AI 대화」 창의 작은 둥근 버튼. 켜고 끄는 것은 켜지면 바탕이 차고, 누르기만 하는 것은 마우스를 올리면 바탕이 찬다. */
final class AiChip extends JToggleButton {
  static final int ARC = 8;
  private static final int ICON = 16;
  /** 바탕색에 글자색을 섞는 정도: 켜짐 · 마우스를 올림 · 테두리. */
  private static final double ON = 0.14;
  private static final double HOVER = 0.08;
  private static final double LINE = 0.18;

  private final boolean toggles;
  private boolean outlined;

  private AiChip(String text, Icon icon, String tip, boolean toggles) {
    super(text, icon);
    this.toggles = toggles;
    if (!toggles) setModel(new DefaultButtonModel());
    setToolTipText(tip);
    getAccessibleContext().setAccessibleName(text == null || text.isEmpty() ? tip : text);
    setOpaque(false);
    setContentAreaFilled(false);
    setRolloverEnabled(true);
    // 눌러도 질문 필드의 커서를 뺏지 않는다(Tab 으로는 갈 수 있다).
    setRequestFocusEnabled(false);
    setIconTextGap(JBUI.scale(4));
  }

  /** 켜고 끄는 버튼. */
  static AiChip toggle(String text, String tip, boolean on) {
    AiChip c = new AiChip(text, null, tip, true);
    c.setSelected(on);
    return c;
  }

  /** 누르는 버튼. text 가 비면 아이콘만. */
  static AiChip button(String text, Icon icon, String tip, Runnable run) {
    AiChip c = new AiChip(text, icon, tip, false);
    c.addActionListener(e -> run.run());
    return c;
  }

  /** 테두리가 늘 보이는 누르는 버튼. */
  static AiChip outlined(String text, Runnable run) {
    AiChip c = button(text, null, null, run);
    c.outlined = true;
    return c;
  }

  @Override
  public void updateUI() {
    setUI(new BasicToggleButtonUI() {
      /** 못 누를 때도 그림자 없이 흐린 글자로. */
      @Override
      protected void paintText(Graphics g, AbstractButton b, Rectangle r, String text) {
        g.setColor(b.getForeground());
        // 바로 그리면 IDE 의 글자 다듬기(안티에일리어싱)가 빠져 윈도우에서 글자가 깨져 보인다.
        BasicGraphicsUtils.drawString(b, (Graphics2D)g, text, r.x, r.y + g.getFontMetrics().getAscent());
      }
    });
    setFont(JBFont.label());
    setBorder(JBUI.Borders.empty(3, 6));
  }

  /** 글이 길어도 놓인 줄의 폭을 넘지 않는다(넘는 글은 … 로 줄어든다). */
  @Override
  public Dimension getPreferredSize() {
    Dimension d = super.getPreferredSize();
    // 아이콘이 있는 것과 없는 것의 높이가 같게.
    d.height = Math.max(d.height, JBUI.scale(ICON) + getInsets().top + getInsets().bottom);
    Container p = getParent();
    if (p != null && p.getWidth() > 0) d.width = Math.min(d.width, p.getWidth() - JBUI.scale(2 * ARC));
    return d;
  }

  @Override
  public Color getForeground() {
    return !isEnabled() || toggles && !isSelected() ? NamedColorUtil.getInactiveTextColor() : UIUtil.getLabelForeground();
  }

  @Override
  protected void paintComponent(Graphics g) {
    Graphics2D g2 = (Graphics2D)g.create();
    GraphicsUtil.setupAAPainting(g2);
    boolean on = toggles && isSelected();
    boolean hover = isEnabled() && (getModel().isRollover() || getModel().isPressed());
    if (on || hover) {
      g2.setColor(AiTranscript.mix(on ? ON : HOVER));
      g2.fill(shape(this, 0));
    }
    if (toggles || outlined || isFocusOwner()) {
      g2.setColor(isFocusOwner() ? JBUI.CurrentTheme.Focus.focusColor() : AiTranscript.mix(LINE));
      g2.draw(shape(this, 0.5));
    }
    super.paintComponent(g2);
    g2.dispose();
  }

  private static Shape shape(JComponent c, double inset) {
    double arc = JBUI.scale(ARC);
    return new RoundRectangle2D.Double(inset, inset, c.getWidth() - 2 * inset, c.getHeight() - 2 * inset, arc, arc);
  }

  /** 모서리가 둥근 상자. line 이 null 이면 테두리가 없다. 안에 든 것도 모서리에서 잘린다. */
  static class Box extends JPanel {
    private static final int BOX_ARC = 12;
    private final Color fill;

    Box(LayoutManager layout, Color fill) {
      super(layout);
      this.fill = fill;
      setOpaque(false);
    }

    Color line() {
      return null;
    }

    private Shape round(double inset) {
      double arc = JBUI.scale(BOX_ARC);
      return new RoundRectangle2D.Double(inset, inset, getWidth() - 2 * inset, getHeight() - 2 * inset, arc, arc);
    }

    @Override
    protected void paintComponent(Graphics g) {
      Graphics2D g2 = (Graphics2D)g.create();
      GraphicsUtil.setupAAPainting(g2);
      g2.setColor(fill);
      g2.fill(round(0.5));
      g2.dispose();
    }

    @Override
    protected void paintChildren(Graphics g) {
      Graphics2D g2 = (Graphics2D)g.create();
      g2.clip(round(0.5));
      super.paintChildren(g2);
      g2.dispose();
      Color line = line();
      if (line == null) return;
      Graphics2D border = (Graphics2D)g.create();
      GraphicsUtil.setupAAPainting(border);
      border.setColor(line);
      border.draw(round(0.5));
      border.dispose();
    }
  }

  /** 보내기(파란 바탕에 흰 화살표). 답을 받는 동안에는 멈춤(흰 네모). */
  static final class Send extends JButton {
    private static final int SIZE = 26;
    private static final Color WHITE = new JBColor(0xFFFFFF, 0xFFFFFF);
    private boolean stop;

    Send() {
      setOpaque(false);
      setContentAreaFilled(false);
      setBorderPainted(false);
      setRequestFocusEnabled(false);
      setRolloverEnabled(true);
    }

    void showStop(boolean stop, String tip) {
      this.stop = stop;
      setToolTipText(tip);
      getAccessibleContext().setAccessibleName(tip);
      repaint();
    }

    @Override
    public Dimension getPreferredSize() {
      return new Dimension(JBUI.scale(SIZE), JBUI.scale(SIZE));
    }

    @Override
    protected void paintComponent(Graphics g) {
      Graphics2D g2 = (Graphics2D)g.create();
      GraphicsUtil.setupAAPainting(g2);
      int s = Math.min(getWidth(), getHeight());
      g2.translate((getWidth() - s) / 2.0, (getHeight() - s) / 2.0);
      Color blue = JBUI.CurrentTheme.Button.defaultButtonColorStart();
      g2.setColor(getModel().isRollover() ? com.intellij.ui.ColorUtil.mix(blue, WHITE, LINE) : blue);
      g2.fill(new RoundRectangle2D.Double(0, 0, s, s, JBUI.scale(ARC), JBUI.scale(ARC)));
      if (isFocusOwner()) {
        g2.setColor(JBUI.CurrentTheme.Focus.focusColor());
        g2.draw(new RoundRectangle2D.Double(0.5, 0.5, s - 1, s - 1, JBUI.scale(ARC), JBUI.scale(ARC)));
      }
      g2.setColor(WHITE);
      double u = s / 26.0;
      if (stop) {
        g2.fill(new RoundRectangle2D.Double(8 * u, 8 * u, 10 * u, 10 * u, 3 * u, 3 * u));
      }
      else {
        g2.setStroke(new BasicStroke((float)(1.8 * u), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        java.awt.geom.Path2D arrow = new java.awt.geom.Path2D.Double();
        arrow.moveTo(13 * u, 19 * u);
        arrow.lineTo(13 * u, 7.5 * u);
        arrow.moveTo(8 * u, 12.5 * u);
        arrow.lineTo(13 * u, 7.5 * u);
        arrow.lineTo(18 * u, 12.5 * u);
        g2.draw(arrow);
      }
      g2.dispose();
    }
  }
}
