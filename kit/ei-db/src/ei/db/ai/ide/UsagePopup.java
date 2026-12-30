package ei.db.ai.ide;

import com.intellij.openapi.ui.popup.JBPopup;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.openapi.ui.popup.util.PopupUtil;
import com.intellij.ui.JBColor;
import com.intellij.ui.ListUtil;
import com.intellij.ui.SeparatorComponent;
import com.intellij.ui.SeparatorOrientation;
import com.intellij.ui.awt.RelativePoint;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBList;
import com.intellij.ui.components.panels.VerticalLayout;
import com.intellij.ui.popup.list.SelectablePanel;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.NamedColorUtil;
import com.intellij.util.ui.UIUtil;
import ei.db.EiDbBundle;
import ei.db.ai.AiTokens;

import javax.swing.*;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;

/** 모델 · 쓴 토큰 · 설정을 보이는 작은 창. 토큰 동그라미에 마우스를 올리면 그 위에 뜨고, 동그라미와 창을 모두 벗어나면 닫힌다. */
final class UsagePopup {
  private static final int GAP = 4;
  /** 마우스가 벗어났는지 보는 간격(ms)과, 이만큼 이어서 벗어나 있으면 닫는 횟수. */
  private static final int LOOK = 100;
  private static final int AWAY = 3;

  /** 지금 떠 있는 창. */
  private static JBPopup shown;

  /** 창 아래의 메뉴 한 줄. */
  record Row(String text, Runnable run) {}

  private UsagePopup() {}

  /** engine 은 모델 이름 아래의 한 줄(생각 단계 · 엔진 상태), soon 은 다음 질문부터 앞 대화를 줄여 보내는가, keyboard 는 키보드로 열었는가. */
  static void show(JComponent at, String model, String engine, AiTokens tokens, boolean soon, List<Row> rows, boolean keyboard) {
    if (shown != null && shown.isVisible()) return;
    JPanel top = new JPanel(new VerticalLayout(JBUI.scale(GAP)));
    top.setOpaque(false);
    top.setBorder(JBUI.Borders.empty(10, 12, 8, 12));
    top.add(new JBLabel(model, AiIde.ICON, SwingConstants.LEADING));
    top.add(gray(engine));
    boolean known = tokens.used() > 0;
    JBLabel used = new JBLabel(!known ? EiDbBundle.message("ai.usage.none")
                               : tokens.limit() > 0 ? EiDbBundle.message("ai.tokens.tip", tokens.used(), tokens.limit(), tokens.percent())
                                 : EiDbBundle.message("ai.tokens.tip.unknown", tokens.used()));
    used.setFont(JBFont.label().asBold());
    used.setBorder(JBUI.Borders.emptyTop(GAP));
    top.add(used);
    if (known && tokens.limit() > 0) {
      JProgressBar bar = new JProgressBar(0, 100);
      bar.setValue(tokens.percent());
      bar.setOpaque(false);
      switch (tokens.level()) {
        case WARM -> bar.setForeground(JBColor.ORANGE);
        case HOT -> bar.setForeground(JBColor.RED);
        case NORMAL -> { }
      }
      top.add(bar);
    }
    if (known) for (String line : EiDbBundle.message("ai.tokens.parts", tokens.sent(), tokens.past(), tokens.rules(), tokens.answer()).strip().split("\n")) top.add(gray(line));
    if (soon) top.add(gray(EiDbBundle.message("ai.tokens.soon").strip()));

    JBList<Row> menu = new JBList<>(rows);
    menu.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
    if (keyboard) menu.setSelectedIndex(0);
    JBLabel text = new JBLabel();
    SelectablePanel line = SelectablePanel.wrap(text);
    PopupUtil.configListRendererFlexibleHeight(line);
    menu.setCellRenderer((list, row, index, selected, focus) -> {
      text.setText(row.text());
      text.setForeground(UIUtil.getListForeground(selected, true));
      line.setBackground(JBUI.CurrentTheme.Popup.BACKGROUND);
      line.setSelectionColor(selected ? UIUtil.getListBackground(true, true) : null);
      return line;
    });
    menu.setBorder(JBUI.Borders.empty(4, 0));
    menu.getAccessibleContext().setAccessibleName(EiDbBundle.message("ai.usage"));
    ListUtil.installAutoSelectOnMouseMove(menu);

    JPanel all = new JPanel(new BorderLayout());
    all.setBackground(JBUI.CurrentTheme.Popup.BACKGROUND);
    menu.setBackground(JBUI.CurrentTheme.Popup.BACKGROUND);
    all.add(top, BorderLayout.NORTH);
    all.add(new SeparatorComponent(JBUI.CurrentTheme.Popup.separatorColor(), SeparatorOrientation.HORIZONTAL), BorderLayout.CENTER);
    all.add(menu, BorderLayout.SOUTH);

    // 마우스를 올려 띄운 창은 질문 필드의 커서를 뺏지 않는다.
    JBPopup popup = JBPopupFactory.getInstance().createComponentPopupBuilder(all, menu).setRequestFocus(keyboard).setCancelOnClickOutside(keyboard).createPopup();
    shown = popup;
    menu.addMouseListener(new MouseAdapter() {
      @Override
      public void mouseReleased(MouseEvent e) {
        if (SwingUtilities.isLeftMouseButton(e) && menu.locationToIndex(e.getPoint()) >= 0) choose(popup, menu);
      }
    });
    menu.registerKeyboardAction(e -> choose(popup, menu), KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), JComponent.WHEN_FOCUSED);
    popup.show(new RelativePoint(at, new Point(0, -all.getPreferredSize().height - JBUI.scale(GAP))));
    if (!keyboard) closeWhenLeft(popup, at, all);
  }

  /** 마우스가 동그라미와 창(그 사이 틈까지)을 모두 벗어나면 닫는다. */
  private static void closeWhenLeft(JBPopup popup, JComponent at, JComponent all) {
    int[] away = {0};
    Timer look = new Timer(LOOK, null);
    look.addActionListener(e -> {
      if (popup.isDisposed()) {
        look.stop();
        return;
      }
      away[0] = over(at) || over(all) ? 0 : away[0] + 1;
      if (away[0] >= AWAY || !at.isShowing()) popup.cancel();
    });
    look.start();
  }

  private static boolean over(JComponent c) {
    PointerInfo mouse = MouseInfo.getPointerInfo();
    if (mouse == null || !c.isShowing()) return false;
    Rectangle r = new Rectangle(c.getLocationOnScreen(), c.getSize());
    r.grow(JBUI.scale(GAP), JBUI.scale(GAP));
    return r.contains(mouse.getLocation());
  }

  private static void choose(JBPopup popup, JBList<Row> menu) {
    Row row = menu.getSelectedValue();
    if (row == null) return;
    popup.setFinalRunnable(row.run());
    popup.closeOk(null);
  }

  private static JBLabel gray(String text) {
    JBLabel l = new JBLabel(text);
    l.setFont(JBFont.small());
    l.setForeground(NamedColorUtil.getInactiveTextColor());
    return l;
  }
}
