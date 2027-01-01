package ei.db.gen;

import com.intellij.ui.ClientProperty;
import com.intellij.ui.ColoredTreeCellRenderer;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.JBColor;
import com.intellij.ui.ScrollPaneFactory;
import com.intellij.ui.SearchTextField;
import com.intellij.ui.SimpleTextAttributes;
import com.intellij.ui.components.JBTextArea;
import com.intellij.ui.components.JBTextField;
import com.intellij.ui.components.TextComponentEmptyText;
import com.intellij.ui.render.RenderingHelper;
import com.intellij.ui.treeStructure.Tree;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.JTree;
import javax.swing.ScrollPaneConstants;
import javax.swing.event.DocumentEvent;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import javax.swing.tree.TreeSelectionModel;
import java.awt.BorderLayout;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** 예제를 그룹으로 묶은 트리. 위는 검색, 아래는 고른 예제의 설명. 검색한 단어가 모두 든 예제만 남고 그룹이 펼쳐진다. */
final class ExampleTree<T> extends JPanel {

  /**
   * 트리의 예제 하나.
   *
   * @param after 제목 뒤에 흐리게 붙일 글(없으면 빈 문자열)
   * @param words 제목 · 그룹 · 설명 말고 더 찾을 글(없으면 빈 문자열)
   * @param wrong 잘못 쓴 예제면 true(빨간 글자)
   */
  record Row<T>(T item, String group, String title, String after, String description, String words, boolean wrong) {
  }

  private static final int PADDING = 6;

  private List<Row<T>> rows = List.of();
  private final List<String> haystacks = new ArrayList<>();
  private final SearchTextField search = new SearchTextField(false);
  private final Tree tree = new Tree(new DefaultTreeModel(new DefaultMutableTreeNode()));
  private final JBTextArea note = new JBTextArea();
  /** 트리를 다시 채우는 동안에는 고른 것으로 보지 않는다. */
  private boolean filling;

  /** 예제는 setRows 로 넣는다. picked 는 예제를 고를 때마다 불린다. */
  ExampleTree(String hint, String none, Consumer<T> picked) {
    super(new BorderLayout());
    JBTextField field = search.getTextEditor();
    field.getEmptyText().setText(hint);
    field.putClientProperty(TextComponentEmptyText.STATUS_VISIBLE_FUNCTION, (Predicate<JBTextField>) f -> f.getText().isEmpty());
    search.addDocumentListener(new DocumentAdapter() {
      @Override
      protected void textChanged(@NotNull DocumentEvent e) {
        fill();
      }
    });
    field.addKeyListener(new KeyAdapter() {
      @Override
      public void keyPressed(KeyEvent e) {
        if (e.getKeyCode() == KeyEvent.VK_DOWN && tree.getRowCount() > 0) {
          tree.requestFocusInWindow();
          if (tree.isSelectionEmpty()) {
            tree.setSelectionRow(0);
          }
          e.consume();
        } else if (e.getKeyCode() == KeyEvent.VK_ENTER) {
          selectFirst();
          e.consume();
        }
      }
    });
    ClientProperty.put(tree, RenderingHelper.SHRINK_LONG_RENDERER, true);
    tree.setRootVisible(false);
    tree.setShowsRootHandles(true);
    tree.getSelectionModel().setSelectionMode(TreeSelectionModel.SINGLE_TREE_SELECTION);
    tree.getEmptyText().setText(none);
    tree.setCellRenderer(new ColoredTreeCellRenderer() {
      @Override
      public void customizeCellRenderer(@NotNull JTree t, Object value, boolean selected, boolean expanded, boolean leaf, int row, boolean focus) {
        DefaultMutableTreeNode node = (DefaultMutableTreeNode) value;
        if (node.getUserObject() instanceof Row<?> r) {
          append(r.title(), r.wrong() ? SimpleTextAttributes.ERROR_ATTRIBUTES : SimpleTextAttributes.REGULAR_ATTRIBUTES);
          if (!r.after().isEmpty()) {
            append("  " + r.after(), SimpleTextAttributes.GRAYED_ATTRIBUTES);
          }
          setToolTipText(r.after().isEmpty() ? r.title() : r.title() + "  " + r.after());
        } else if (node.getUserObject() != null) {
          append(String.valueOf(node.getUserObject()));
          append("  " + node.getChildCount(), SimpleTextAttributes.GRAYED_ATTRIBUTES);
        }
      }
    });
    tree.addTreeSelectionListener(e -> {
      Row<T> r = selectedRow();
      if (!filling && r != null) {
        note.setText(r.description().isEmpty() ? r.title() : r.title() + "\n" + r.description());
        note.setCaretPosition(0);
        picked.accept(r.item());
      }
    });
    note.setEditable(false);
    note.setFont(JBFont.label());
    note.setLineWrap(true);
    note.setWrapStyleWord(true);
    note.setOpaque(false);
    note.setBorder(JBUI.Borders.empty(PADDING));

    JPanel top = new JPanel(new BorderLayout());
    top.add(search, BorderLayout.CENTER);
    top.setBorder(JBUI.Borders.empty(PADDING));
    JScrollPane scroll = ScrollPaneFactory.createScrollPane(tree, true);
    scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
    JPanel bottom = new JPanel(new BorderLayout());
    bottom.setBorder(JBUI.Borders.customLineTop(JBColor.border()));
    bottom.add(note, BorderLayout.CENTER);
    add(top, BorderLayout.NORTH);
    add(scroll, BorderLayout.CENTER);
    add(bottom, BorderLayout.SOUTH);
  }

  /** 예제를 바꾼다. 고른 예제가 남아 있으면 고른 채로 둔다. */
  void setRows(List<Row<T>> rows) {
    this.rows = rows;
    haystacks.clear();
    for (Row<T> r : rows) {
      haystacks.add((r.group() + " " + r.title() + " " + r.after() + " " + r.description() + " " + r.words()).toLowerCase(Locale.ROOT));
    }
    fill();
  }

  JTextField searchField() { return search.getTextEditor(); }

  /** 보이는 첫 예제를 고른다. 없으면 그대로 둔다. */
  void selectFirst() {
    DefaultMutableTreeNode root = (DefaultMutableTreeNode) tree.getModel().getRoot();
    if (root.getChildCount() > 0) {
      select(root.getFirstLeaf());
    }
  }

  private void fill() {
    Row<T> keep = selectedRow();
    List<String> words = List.of(search.getText().strip().toLowerCase(Locale.ROOT).split("\\s+"));
    Map<String, DefaultMutableTreeNode> groups = new LinkedHashMap<>();
    DefaultMutableTreeNode root = new DefaultMutableTreeNode();
    DefaultMutableTreeNode kept = null;
    for (int i = 0; i < rows.size(); i++) {
      if (!containsAll(haystacks.get(i), words)) {
        continue;
      }
      Row<T> r = rows.get(i);
      DefaultMutableTreeNode group = groups.get(r.group());
      if (group == null) {
        group = new DefaultMutableTreeNode(r.group());
        groups.put(r.group(), group);
        root.add(group);
      }
      DefaultMutableTreeNode node = new DefaultMutableTreeNode(r);
      group.add(node);
      if (keep != null && r.item() == keep.item()) {
        kept = node;
      }
    }
    filling = true;
    try {
      tree.setModel(new DefaultTreeModel(root));
      if (!search.getText().isBlank()) {
        for (DefaultMutableTreeNode group : groups.values()) {
          tree.expandPath(new TreePath(group.getPath()));
        }
      }
      if (kept != null) {
        select(kept);
      }
    } finally {
      filling = false;
    }
  }

  private static boolean containsAll(String text, List<String> words) {
    for (String w : words) {
      if (!text.contains(w)) {
        return false;
      }
    }
    return true;
  }

  private void select(DefaultMutableTreeNode node) {
    TreePath path = new TreePath(node.getPath());
    tree.expandPath(path.getParentPath());
    tree.setSelectionPath(path);
    tree.scrollPathToVisible(path);
  }

  @SuppressWarnings("unchecked")
  private @Nullable Row<T> selectedRow() {
    return tree.getLastSelectedPathComponent() instanceof DefaultMutableTreeNode n && n.getUserObject() instanceof Row<?> r ? (Row<T>) r : null;
  }
}
