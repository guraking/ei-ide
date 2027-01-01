package ei.db.ai.ide;

import com.intellij.openapi.application.WriteIntentReadAction;
import com.intellij.ui.ColorUtil;
import com.intellij.ui.JBColor;
import com.intellij.ui.components.panels.NonOpaquePanel;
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
import java.util.ArrayList;
import java.util.List;

/** 「AI 대화」 창의 작은 둥근 버튼. 켜고 끄는 것은 켜지면 강조색으로 차고, 붙이는 파일은 테두리만, 누르기만 하는 것은 마우스를 올리면 바탕이 찬다. */
final class AiChip extends JToggleButton {
  static final int ARC = 8;
  /** 글 옆에 더 두는 폭. */
  private static final int SPARE = 4;
  private static final int ICON = 16;
  /** 켜졌을 때 바탕색에 강조색을 섞는 정도. */
  private static final double ON = 0.30;
  /** 바탕색에 글자색을 섞는 정도: 마우스를 올림 · 테두리. */
  private static final double HOVER = 0.08;
  /** 붙이지 않는 파일의 진하기. */
  private static final float DIM = 0.6f;
  private static final double LINE = 0.18;

  private final boolean toggles;
  private boolean outlined;
  /** 대화에서 다음에 할 일 하나. 「보내기」 와 같은 파란 바탕. */
  private boolean primary;
  /** 바탕 없이 흐린 글자만 있다가 마우스를 올리면 진해진다. */
  private boolean quiet;
  /** 질문에 붙이는 파일. 켜면 붙고 끄면 흐려진다. */
  private boolean attachment;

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

  /** 질문에 붙이는 파일의 버튼. */
  static AiChip attachment(String tip, boolean on) {
    AiChip c = toggle("", tip, on);
    c.attachment = true;
    return c;
  }

  /** 누르는 버튼. text 가 비면 아이콘만. */
  static AiChip button(String text, Icon icon, String tip, Runnable run) {
    AiChip c = new AiChip(text, icon, tip, false);
    // 스윙 클릭에는 IDE 잠금이 없어, 파일을 찾거나 저장하는 일은 직접 잡아야 된다.
    c.addActionListener(e -> WriteIntentReadAction.run(run));
    return c;
  }

  /** 테두리가 늘 보이는 누르는 버튼. */
  static AiChip outlined(String text, Runnable run) {
    AiChip c = button(text, null, null, run);
    c.outlined = true;
    return c;
  }

  /** 다음에 할 일의 버튼. */
  static AiChip primary(String text, Runnable run) {
    AiChip c = button(text, null, null, run);
    c.primary = true;
    return c;
  }

  /** 접힌 글의 머리. */
  static AiChip quiet(String text, Icon icon, Runnable run) {
    AiChip c = button(text, icon, null, run);
    c.quiet = true;
    c.setHorizontalAlignment(LEFT);
    c.setHorizontalTextPosition(LEADING);
    c.setBorder(JBUI.Borders.empty(2, 0));
    return c;
  }

  private boolean hovered() { return isEnabled() && (getModel().isRollover() || getModel().isPressed()); }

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
    setBorder(JBUI.Borders.empty(quiet ? 2 : 3, quiet ? 0 : 6));
  }

  /** 글이 길어도 놓인 줄의 폭을 넘지 않는다(넘는 글은 … 로 줄어든다). Row 는 스스로 줄인다. */
  @Override
  public Dimension getPreferredSize() {
    Dimension d = super.getPreferredSize();
    // 아이콘이 있는 것과 없는 것의 높이가 같게.
    d.height = Math.max(d.height, JBUI.scale(ICON) + getInsets().top + getInsets().bottom);
    // 배율이 1.5 처럼 딱 떨어지지 않으면 그릴 때 글과 아이콘이 잰 것보다 조금 넓어, 자리가 남는데도 글 끝이 … 로 줄어든다.
    if (getText() != null && !getText().isEmpty()) d.width += JBUI.scale(SPARE);
    Container p = getParent();
    if (p != null && !(p instanceof Row) && p.getWidth() > 0) d.width = Math.min(d.width, p.getWidth() - JBUI.scale(2 * ARC));
    return d;
  }

  @Override
  public Color getForeground() {
    if (primary && isEnabled()) return Send.WHITE;
    if (quiet) return hovered() ? UIUtil.getLabelForeground() : NamedColorUtil.getInactiveTextColor();
    return !isEnabled() || toggles && !isSelected() ? NamedColorUtil.getInactiveTextColor() : UIUtil.getLabelForeground();
  }

  @Override
  protected void paintComponent(Graphics g) {
    Graphics2D g2 = (Graphics2D)g.create();
    GraphicsUtil.setupAAPainting(g2);
    boolean on = toggles && isSelected();
    boolean hover = hovered() && !quiet;
    boolean filled = on && !attachment;
    if (primary && isEnabled()) {
      g2.setColor(hover ? ColorUtil.mix(accent(), Send.WHITE, LINE) : accent());
      g2.fill(shape(this, 0));
    }
    else if (filled || hover) {
      g2.setColor(filled ? ColorUtil.mix(JBUI.CurrentTheme.ToolWindow.background(), accent(), ON) : AiTranscript.mix(HOVER));
      g2.fill(shape(this, 0));
    }
    if (toggles && (on || !attachment) || outlined || isFocusOwner()) {
      g2.setColor(isFocusOwner() ? JBUI.CurrentTheme.Focus.focusColor() : filled ? accent() : AiTranscript.mix(LINE));
      g2.draw(shape(this, 0.5));
    }
    if (attachment && !on) g2.setComposite(AlphaComposite.SrcOver.derive(DIM));
    super.paintComponent(g2);
    g2.dispose();
  }

  private static Color accent() { return JBUI.CurrentTheme.Button.defaultButtonColorStart(); }

  private static Shape shape(JComponent c, double inset) {
    double arc = JBUI.scale(ARC);
    return new RoundRectangle2D.Double(inset, inset, c.getWidth() - 2 * inset, c.getHeight() - 2 * inset, arc, arc);
  }

  /** 줄이 바뀌지 않는 한 줄. 좁으면 글이 있는 것 가운데 가장 긴 것부터 … 로 줄인다. last 는 오른쪽 끝에 붙는다. */
  static final class Row extends NonOpaquePanel implements LayoutManager {
    private static final int LEAST = 28;
    private final int gap;
    private Component last;
    private Component first;

    Row(int gap) {
      super((LayoutManager)null);
      this.gap = gap;
      setLayout(this);
    }

    Row last(Component c) {
      last = c;
      add(c);
      return this;
    }

    /** 자리가 모자라면 c 를 먼저 줄인다. */
    void yields(Component c) { first = c; }

    private static boolean shrinks(Component c) {
      String text = c instanceof AbstractButton b ? b.getText() : c instanceof JLabel l ? l.getText() : null;
      return text != null && !text.isEmpty();
    }

    @Override
    public void layoutContainer(Container p) {
      Insets in = p.getInsets();
      int g = JBUI.scale(gap);
      List<Component> shown = new ArrayList<>();
      for (Component c : p.getComponents()) if (c.isVisible()) shown.add(c);
      int[] widths = new int[shown.size()];
      int over = in.left + in.right + Math.max(0, shown.size() - 1) * g - p.getWidth();
      for (int i = 0; i < widths.length; i++) over += widths[i] = shown.get(i).getPreferredSize().width;
      int early = shown.indexOf(first);
      if (early >= 0 && over > 0) {
        int cut = Math.max(0, Math.min(over, widths[early] - JBUI.scale(LEAST)));
        widths[early] -= cut;
        over -= cut;
      }
      while (over > 0) {
        int longest = -1;
        int second = JBUI.scale(LEAST);
        for (int i = 0; i < widths.length; i++) {
          if (!shrinks(shown.get(i)) || widths[i] <= second) continue;
          if (longest < 0 || widths[i] > widths[longest]) {
            if (longest >= 0) second = widths[longest];
            longest = i;
          }
          else second = widths[i];
        }
        if (longest < 0) break;
        int cut = Math.min(over, Math.max(1, widths[longest] - second));
        widths[longest] -= cut;
        over -= cut;
      }
      int x = in.left;
      int height = p.getHeight() - in.top - in.bottom;
      for (int i = 0; i < widths.length; i++) {
        Component c = shown.get(i);
        int h = Math.min(height, c.getPreferredSize().height);
        int at = c == last ? Math.max(x, p.getWidth() - in.right - widths[i]) : x;
        c.setBounds(at, in.top + (height - h) / 2, widths[i], h);
        x += widths[i] + g;
      }
    }

    @Override
    public Dimension preferredLayoutSize(Container p) {
      Insets in = p.getInsets();
      int w = 0;
      int h = 0;
      for (Component c : p.getComponents()) {
        if (!c.isVisible()) continue;
        Dimension d = c.getPreferredSize();
        w += (w > 0 ? JBUI.scale(gap) : 0) + d.width;
        h = Math.max(h, d.height);
      }
      return new Dimension(w + in.left + in.right, h + in.top + in.bottom);
    }

    @Override public Dimension minimumLayoutSize(Container p) { return new Dimension(0, preferredLayoutSize(p).height); }
    @Override public void addLayoutComponent(String name, Component c) {}
    @Override public void removeLayoutComponent(Component c) {}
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
