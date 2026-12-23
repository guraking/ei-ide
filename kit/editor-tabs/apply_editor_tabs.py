#!/usr/bin/env python3
"""에디터 탭을 끌어 옮기기 · 휠로 넘기기를 편하게 한다.

사용법: python kit\\editor-tabs\\apply_editor_tabs.py <intellij-community 폴더>

IntelliJ 원본
  - 탭을 끌다가 위아래로 탭 높이의 10%(약 4픽셀)만 벗어나도 순서 바꾸기가 아니라 떼어 내기로 바뀐다. 떼어 내면 옆 파일을 열고,
    놓을 때 끌던 파일을 닫았다 다시 열어 버벅인다. 왼쪽으로 길게 끌면 위아래로 안 벗어나도 떼어 낸다.
  - 마지막 탭 뒤 빈 자리나 오른쪽 단추 위에 놓으면 맨 뒤로 가지 않고 화면을 나눈다.
  - 끄는 동안 탭 줄이 넘어가지 않아 가려진 탭 쪽으로 옮길 수 없다.
  - 휠 한 칸에 글자 크기의 3배만 넘어간다.
손질
  - 위아래로 탭 높이보다 멀리(탭이 여러 줄이면 반 줄), 또는 옆으로 다른 에디터 탭 칸이나 창 밖까지 나가야 떼어 낸다.
  - 탭 줄 안의 빈 자리 · 오른쪽 단추 위에 놓으면 맨 뒤로 간다.
  - 탭 줄 양 끝에서는 탭 줄이 저절로 넘어간다. 끝에 가까울수록 빠르다.
  - 휠 한 칸에 탭 하나(평균 폭)를 넘긴다.
떼어 낸 뒤 화면 나누기 · 새 창으로 빼기, 옆으로 세운 탭(왼쪽 · 오른쪽), 도구 창 탭을 떼어 내는 거리는 원본 그대로다.

고칠 원문을 정확히 한 번 찾지 못하면 아무 파일도 바꾸지 않는다. 고치기 전 원본은
<intellij-community>/../backup/<시각>-before-editortabs/ 에 남긴다. 두 번 실행해도 같은 결과가 된다.
"""
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
import patchlib  # noqa: E402

TABS = "platform/platform-api/src/com/intellij/ui/tabs/impl/"
DRAG = TABS + "DragHelper.java"
IMPL = TABS + "JBTabsImpl.kt"
STRATEGY = TABS + "singleRow/SingleRowLayoutStrategy.java"
SINGLE = TABS + "singleRow/SingleRowLayout.java"
MULTI = TABS + "multiRow/MultiRowLayout.kt"


def before(anchor, added):
    return anchor, added + anchor


def after(anchor, added):
    return anchor, anchor + added


EDITS = [
    # 1) 떼어 내는 거리
    (STRATEGY, *before(
        "      if (bounds.x + bounds.width + deltaX < 0 || bounds.x + bounds.width > tabLabel.getParent().getWidth()) return true;\n",
        "      // Moa: 에디터 탭은 위아래로 탭 높이보다 멀리 나가야 떼어 낸다.\n"
        "      if (myTabs.isEditorTabs()) return Math.abs(deltaY) > tabLabel.getHeight();\n")),
    (MULTI, *before(
        "    return abs(deltaY) > data.tabsRectangle.height * getDragOutMultiplier()\n",
        "    // Moa: 에디터 탭은 위아래로 탭 높이보다 멀리 나가야 떼어 낸다. 여러 줄이면 반 줄을 넘어 다른 줄로 갈 때 떼어 낸다.\n"
        "    if (tabs.isEditorTabs) return abs(deltaY) > if (data.rowCount > 1) data.rowHeight / 2 else data.rowHeight\n")),
    (DRAG,
     "    return tabs.isDragOut(label, dX, dY);\n"
     "  }\n",
     "    return tabs.isDragOut(label, dX, dY) || isOutsideSideways(dragToScreenPoint, label.getHeight());\n"
     "  }\n"
     "\n"
     "  // Moa: 옆으로 다른 에디터 탭 칸이나 창 밖까지 나갔는지. 탭 높이만큼은 지나쳐도 된다.\n"
     "  private boolean isOutsideSideways(@NotNull Point screenPoint, int tolerance) {\n"
     "    if (!tabs.isEditorTabs() || !tabs.isHorizontalTabs()) return false;\n"
     "    Point point = new Point(screenPoint);\n"
     "    SwingUtilities.convertPointFromScreen(point, tabs);\n"
     "    if (point.x >= -tolerance && point.x <= tabs.getWidth() + tolerance) return false;\n"
     "    JRootPane rootPane = SwingUtilities.getRootPane(tabs);\n"
     "    if (rootPane == null) return false;\n"
     "    point = SwingUtilities.convertPoint(tabs, point, rootPane.getContentPane());\n"
     "    if (point.x < -tolerance || point.x > rootPane.getContentPane().getWidth() + tolerance) return true;\n"
     "    Component under = SwingUtilities.getDeepestComponentAt(rootPane.getContentPane(), point.x, point.y);\n"
     "    JBTabsImpl other = UIUtil.getParentOfType(JBTabsImpl.class, under);\n"
     "    return other != null && other != tabs && other.isEditorTabs();\n"
     "  }\n"),
    (DRAG, *before("import javax.swing.SwingUtilities;\n", "import javax.swing.JRootPane;\n")),

    # 2) 탭 줄의 빈 자리 · 오른쪽 단추에 놓으면 맨 뒤
    (SINGLE, *before(
        "    return result;\n",
        "    // Moa: 에디터 탭 줄의 빈 자리나 오른쪽 단추 위에 놓으면 화면을 나누지 않고 맨 뒤(첫 탭 앞이면 맨 앞)로 간다.\n"
        "    if (result == -1 && tabs.isEditorTabs() && tabs.isHorizontalTabs() && !(c instanceof TabLabel)) {\n"
        "      Rectangle row = lastSingRowLayout.getHeaderRectangle();\n"
        "      if (adjustedPoint.y >= row.y && adjustedPoint.y < row.y + row.height) {\n"
        "        int count = 0;\n"
        "        for (TabInfo info : lastSingRowLayout.visibleInfos) {\n"
        "          if (!tabs.isDropTarget(info)) count++;\n"
        "        }\n"
        "        if (count > 0) return adjustedPoint.x < row.x ? 0 : count;\n"
        "      }\n"
        "    }\n\n")),
    (MULTI, *before(
        "    return result\n",
        "    // Moa: 에디터 탭 마지막 줄의 빈 자리나 오른쪽 단추 위에 놓으면 화면을 나누지 않고 맨 뒤로 간다.\n"
        "    if (result == -1 && tabs.isEditorTabs && component !is TabLabel) {\n"
        "      val lastRow = data.rows.lastOrNull() ?: return -1\n"
        "      val lastLabel = lastRow.infos.lastOrNull()?.let { tabs.getTabLabel(it) } ?: return -1\n"
        "      val rowBounds = lastLabel.bounds\n"
        "      if (point.y >= rowBounds.y && point.y < rowBounds.y + data.rowHeight && point.x >= min(rowBounds.maxX.toInt(), data.scrollExtent)) {\n"
        "        return data.visibleInfos.count { !tabs.isDropTarget(it) }\n"
        "      }\n"
        "    }\n")),
    (MULTI, *after("import kotlin.math.abs\n", "import kotlin.math.min\n")),

    # 3) 양 끝에서 저절로 넘기기
    (IMPL, *after(
        "private const val MINIMUM_SIZE_LOG_PREFIX = \"[JBTABS_MIN_SIZE]\"\n",
        "// Moa: 끄는 동안 탭 줄을 저절로 넘기는 간격(ms)과 한 번에 넘길 가장 짧은 · 긴 거리.\n"
        "private const val DRAG_SCROLL_DELAY = 25\n"
        "private const val DRAG_SCROLL_MIN_STEP = 3\n"
        "private const val DRAG_SCROLL_MAX_STEP = 24\n"
        "// Moa: 휠 한 칸이 보내는 줄 수(윈도우 기본값).\n"
        "private const val WHEEL_UNITS = 3\n")),
    (IMPL,
     "    get() = scrollBarActivityTracker.isRecentlyActive\n",
     "    // Moa: 끄는 동안에는 고른 탭 쪽으로 되돌아가지 않는다.\n"
     "    get() = scrollBarActivityTracker.isRecentlyActive || dragHelper?.dragSource != null\n"),
    (IMPL, *before(
        "  fun reallocate(source: TabInfo?, target: TabInfo?) {\n",
        "  private var dragScrollTimer: Timer? = null\n"
        "  private var dragScrollStep = 0\n"
        "  private var dragScrolled: IntConsumer? = null\n"
        "\n"
        "  /** Moa: 끄는 위치 [x] 가 탭 줄 양 끝이면 탭 줄을 저절로 넘기고, 넘긴 거리를 [onScrolled] 에 알린다. */\n"
        "  @Internal\n"
        "  fun updateDragScroll(x: Int, onScrolled: IntConsumer) {\n"
        "    val pass = lastLayoutPass\n"
        "    val zone = headerFitSize?.height ?: 0\n"
        "    if (pass == null || zone <= 0 || !isEditorTabs || !isHorizontalTabs || !effectiveLayout.isScrollable) {\n"
        "      stopDragScroll()\n"
        "      return\n"
        "    }\n"
        "\n"
        "    val depth = if (x < zone) x - zone else max(0, x - (pass.scrollExtent - zone))\n"
        "    if (depth == 0) {\n"
        "      stopDragScroll()\n"
        "      return\n"
        "    }\n"
        "\n"
        "    val step = JBUI.scale(DRAG_SCROLL_MIN_STEP + (DRAG_SCROLL_MAX_STEP - DRAG_SCROLL_MIN_STEP) * min(abs(depth), zone) / zone)\n"
        "    dragScrollStep = if (depth < 0) -step else step\n"
        "    dragScrolled = onScrolled\n"
        "    if (dragScrollTimer == null) {\n"
        "      dragScrollTimer = TimerUtil.createNamedTimer(\"Editor tabs drag scroll\", DRAG_SCROLL_DELAY) { scrollWhileDragging() }.also { it.start() }\n"
        "    }\n"
        "  }\n"
        "\n"
        "  @Internal\n"
        "  fun stopDragScroll() {\n"
        "    dragScrollTimer?.stop()\n"
        "    dragScrollTimer = null\n"
        "    dragScrolled = null\n"
        "  }\n"
        "\n"
        "  private fun scrollWhileDragging() {\n"
        "    if (!isShowing || (dragHelper?.dragSource == null && dropInfo == null)) {\n"
        "      stopDragScroll()\n"
        "      return\n"
        "    }\n"
        "\n"
        "    val oldOffset = effectiveLayout.scrollOffset\n"
        "    scrollBarModel.value = oldOffset + dragScrollStep\n"
        "    relayout(forced = true, layoutNow = true)\n"
        "    val scrolled = effectiveLayout.scrollOffset - oldOffset\n"
        "    if (scrolled != 0) {\n"
        "      dragScrolled?.accept(scrolled)\n"
        "    }\n"
        "  }\n"
        "\n")),
    (IMPL,
     "  override fun resetDropOver(tabInfo: TabInfo) {\n",
     "  override fun resetDropOver(tabInfo: TabInfo) {\n"
     "    stopDragScroll()\n"),
    (IMPL,
     "      relayout(forced = true, layoutNow = false)\n"
     "    }\n"
     "    if (side != dropSide) {\n",
     "      relayout(forced = true, layoutNow = false)\n"
     "    }\n"
     "    if (index == -1) stopDragScroll() else updateDragScroll(pointInMySpace.x) { processDropOver(over, point) }\n"
     "    if (side != dropSide) {\n"),
    (IMPL, *before("import com.intellij.util.ui.UIUtil\n", "import com.intellij.util.ui.TimerUtil\n")),
    (IMPL, *before("import java.util.function.Predicate\n", "import java.util.function.IntConsumer\n")),
    (IMPL, *after("import javax.swing.SwingUtilities\n", "import javax.swing.Timer\n")),
    (IMPL, *before("import kotlin.math.max\n", "import kotlin.math.abs\n")),

    (IMPL,
     "          selectedLabel.setBounds(dragHelper.dragRec.x, bounds.y, bounds.width, bounds.height)\n",
     "          // Moa: 놓일 자리가 반쯤 가려져 있어도 끄는 탭은 온전히 보인다.\n"
     "          val width = if (isEditorTabs) max(bounds.width, dragHelper.dragRec.width) else bounds.width\n"
     "          selectedLabel.setBounds(dragHelper.dragRec.x, bounds.y, width, bounds.height)\n"),
    (DRAG,
     "      myHoldDelta = new Dimension(startPointScreen.x - labelBounds.x, startPointScreen.y - labelBounds.y);\n",
     "      // Moa: 반쯤 가려진 탭을 누르면 탭 줄이 넘어가 탭이 마우스에서 벗어나므로 잡은 자리를 탭 안으로 맞춘다.\n"
     "      myHoldDelta = new Dimension(Math.max(0, Math.min(startPointScreen.x - labelBounds.x, labelBounds.width)), startPointScreen.y - labelBounds.y);\n"),
    (DRAG,
     "    final Rectangle headerRec = tabs.getLastLayoutPass().getHeaderRectangle();\n"
     "    ScreenUtil.moveToFit(dragRec, headerRec, null);\n",
     "    moveDraggedTab();\n"
     "\n"
     "    // Moa: 잡은 자리에서 움직인 쪽 끝에서만 탭 줄을 넘긴다.\n"
     "    int x = SwingUtilities.convertPoint(event.getComponent(), event.getPoint(), tabs).x;\n"
     "    if (tabs.isEditorTabs() && x != startPointScreen.x && x < startPointScreen.x == x < tabs.getWidth() / 2) {\n"
     "      tabs.updateDragScroll(x, scrolled -> {\n"
     "        if (dragRec == null) return;\n"
     "        dragOriginalRec.x -= scrolled;\n"
     "        moveDraggedTab();\n"
     "      });\n"
     "    }\n"
     "    else {\n"
     "      tabs.stopDragScroll();\n"
     "    }\n"
     "    event.consume();\n"
     "  }\n"
     "\n"
     "  private void moveDraggedTab() {\n"
     "    final Rectangle headerRec = tabs.getLastLayoutPass().getHeaderRectangle();\n"
     "    Rectangle fitRec = headerRec;\n"
     "    if (tabs.isEditorTabs() && tabs.isHorizontalTabs()) {\n"
     "      // Moa: 끄는 탭은 보이는 탭 줄 안에만 둔다.\n"
     "      fitRec = headerRec.intersection(new Rectangle(0, headerRec.y, tabs.getLastLayoutPass().getScrollExtent(), headerRec.height));\n"
     "    }\n"
     "    ScreenUtil.moveToFit(dragRec, fitRec, null);\n"),
    (DRAG,
     "      tabs.repaint(headerRec);\n"
     "    }\n"
     "    event.consume();\n"
     "  }\n",
     "      tabs.repaint(headerRec);\n"
     "    }\n"
     "  }\n"),
    (DRAG,
     "    int deadZoneX = 0;\n",
     "    int deadZoneX = tabs.isEditorTabs() ? 1 : 0; // Moa: 끝에 붙여도 마지막 탭과 겹친 것으로 본다.\n"),
    (DRAG, *before(
        "    final Component at = tabs.findComponentAt(dragPoint);\n",
        "    // Moa: 끄는 탭이 위에 겹쳐 있어도 그 아래 탭을 찾는다.\n"
        "    if (dragSource != null && tabs.isEditorTabs()) {\n"
        "      for (TabInfo info : tabs.getTabs()) {\n"
        "        TabLabel label = info == dragSource ? null : tabs.getTabLabel(info);\n"
        "        if (label != null && label.getParent() == tabs && label.getBounds().contains(dragPoint)) return label;\n"
        "      }\n"
        "      return null;\n"
        "    }\n")),
    (DRAG,
     "  private void endDrag(boolean willDragOutStart) {\n",
     "  private void endDrag(boolean willDragOutStart) {\n"
     "    tabs.stopDragScroll();\n"),

    # 4) 휠 한 칸에 탭 하나
    (IMPL, *after(
        "    scrollBarModel.extent = if (extent == 0) value + maximum else extent\n",
        "\n"
        "    // Moa: 휠 한 칸에 에디터 탭 하나(평균 폭)를 넘긴다.\n"
        "    if (isEditorTabs && isHorizontalTabs && visibleInfos.isNotEmpty()) {\n"
        "      val averageTab = maximum / visibleInfos.size\n"
        "      val fontSize = JBFont.labelFontSize()\n"
        "      scrollBar.unitIncrement = max(fontSize, averageTab / WHEEL_UNITS)\n"
        "      scrollBar.blockIncrement = max(fontSize * 10, averageTab)\n"
        "    }\n")),
]


def main():
    if len(sys.argv) != 2:
        raise SystemExit(__doc__)
    patchlib.apply_edits(Path(sys.argv[1]).resolve(), EDITS, tag="editortabs")


if __name__ == "__main__":
    main()
