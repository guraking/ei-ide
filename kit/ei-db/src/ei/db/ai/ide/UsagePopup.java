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

/** 모델 · 쓴 토큰 · 설정을 보이는 작은 창. 토큰 동그라미를 누르면 그 위에 뜬다. */
final class UsagePopup {
  private static final int GAP = 4;

  /** 창 아래의 메뉴 한 줄. */
  record Row(String text, Runnable run) {}

  private UsagePopup() {}

  /** engine 은 모델 이름 아래의 한 줄(생각 단계 · 엔진 상태), soon 은 다음 질문부터 앞 대화를 줄여 보내는가. */
  static void show(JComponent at, String model, String engine, AiTokens tokens, boolean soon, List<Row> rows) {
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
    menu.setSelectedIndex(0);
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

    JBPopup popup = JBPopupFactory.getInstance().createComponentPopupBuilder(all, menu).setRequestFocus(true).createPopup();
    menu.addMouseListener(new MouseAdapter() {
      @Override
      public void mouseReleased(MouseEvent e) {
        if (SwingUtilities.isLeftMouseButton(e) && menu.locationToIndex(e.getPoint()) >= 0) choose(popup, menu);
      }
    });
    menu.registerKeyboardAction(e -> choose(popup, menu), KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), JComponent.WHEN_FOCUSED);
    popup.show(new RelativePoint(at, new Point(0, -all.getPreferredSize().height - JBUI.scale(GAP))));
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
