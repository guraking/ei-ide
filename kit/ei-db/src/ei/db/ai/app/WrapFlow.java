package ei.db.ai.app;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Insets;

/**
 * 폭이 모자라면 다음 줄로 넘기는 FlowLayout(단추가 창 밖으로 잘리지 않게). 원하는 높이를 지금 폭으로 셈한다.
 * 처음 배치 때는 폭을 몰라 한 줄 높이를 받을 수 있어, 배치한 뒤 받은 높이가 모자라면 한 번 더 배치하게 한다.
 * 도우미 프로그램(IntelliJ 클래스 없이 돎)과 Moa 「AI 대화」 창이 같이 쓴다.
 */
public final class WrapFlow extends FlowLayout {
  public WrapFlow(int align, int hgap, int vgap) {
    super(align, hgap, vgap);
  }

  @Override
  public void layoutContainer(Container target) {
    super.layoutContainer(target);
    if (target.getWidth() > 0 && target.getHeight() < preferredLayoutSize(target).height) {
      javax.swing.SwingUtilities.invokeLater(() -> {
        if (target instanceof javax.swing.JComponent j) j.revalidate();
        else target.invalidate();
      });
    }
  }

  @Override
  public Dimension preferredLayoutSize(Container target) {
    return size(target, true);
  }

  @Override
  public Dimension minimumLayoutSize(Container target) {
    Dimension d = size(target, false);
    d.width -= getHgap() + 1;
    return d;
  }

  /** 이 폭으로 놓을 때의 크기. */
  public Dimension sizeAt(Container target, int width) {
    return size(target, true, width);
  }

  private Dimension size(Container target, boolean preferred) {
    synchronized (target.getTreeLock()) {
      int width = target.getSize().width;
      Container c = target;
      while (width == 0 && c.getParent() != null) {
        c = c.getParent();
        width = c.getSize().width;
      }
      return size(target, preferred, width == 0 ? Integer.MAX_VALUE : width);
    }
  }

  private Dimension size(Container target, boolean preferred, int width) {
    synchronized (target.getTreeLock()) {
      Insets in = target.getInsets();
      int max = width - in.left - in.right - getHgap() * 2;
      int rowWidth = 0;
      int rowHeight = 0;
      int totalWidth = 0;
      int totalHeight = 0;
      for (Component m : target.getComponents()) {
        if (!m.isVisible()) continue;
        Dimension d = preferred ? m.getPreferredSize() : m.getMinimumSize();
        if (rowWidth > 0 && rowWidth + getHgap() + d.width > max) {
          totalWidth = Math.max(totalWidth, rowWidth);
          totalHeight += rowHeight + getVgap();
          rowWidth = 0;
          rowHeight = 0;
        }
        rowWidth += (rowWidth > 0 ? getHgap() : 0) + d.width;
        rowHeight = Math.max(rowHeight, d.height);
      }
      totalWidth = Math.max(totalWidth, rowWidth);
      totalHeight += rowHeight;
      return new Dimension(totalWidth + in.left + in.right + getHgap() * 2, totalHeight + in.top + in.bottom + getVgap() * 2);
    }
  }
}
