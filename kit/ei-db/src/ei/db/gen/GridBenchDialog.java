package ei.db.gen;

import com.intellij.ide.ui.laf.darcula.ui.DarculaButtonUI;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.vfs.ReadonlyStatusHandler;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.ui.ColoredTreeCellRenderer;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.JBColor;
import com.intellij.ui.OnePixelSplitter;
import com.intellij.ui.ScrollPaneFactory;
import com.intellij.ui.SearchTextField;
import com.intellij.ui.SimpleTextAttributes;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBRadioButton;
import com.intellij.ui.components.JBTabbedPane;
import com.intellij.ui.components.JBTextArea;
import com.intellij.ui.components.JBTextField;
import com.intellij.ui.components.TextComponentEmptyText;
import com.intellij.ui.table.JBTable;
import com.intellij.ui.treeStructure.Tree;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import ei.db.grid.GridExamples;
import ei.db.grid.GridExamples.Example;
import ei.db.grid.GridExamples.Value;
import ei.db.grid.GridMount;
import ei.db.grid.GridMount.Target;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.imageio.ImageIO;
import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.JButton;
import javax.swing.ButtonGroup;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTree;
import javax.swing.ScrollPaneConstants;
import javax.swing.event.DocumentEvent;
import javax.swing.table.DefaultTableModel;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import javax.swing.tree.TreeSelectionModel;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;

/**
 * 「AG Grid 작업대」. 모달이 아니라 에디터를 오가며 쓴다. 「예제」 탭은 왼쪽에서 찾고 오른쪽 코드를 복사한다.
 * 「DTO 로 컬럼 만들기」 탭은 GridDtoPanel. 결과 그림은 플러그인에 든 PNG 다(kit/ei-db/gridbench-verify 가 찍음). 브라우저는 띄우지 않는다.
 */
public final class GridBenchDialog extends DialogWrapper {
  private static final Logger LOG = Logger.getInstance(GridBenchDialog.class);
  private static final double FIRST_SIZE = 0.75;
  private static final String KEY = "ei.db.GridBench";
  private static final String TARGET_KEY = KEY + ".target";
  private static final float LEFT_SPLIT = 0.36f;
  private static final float TREE_SPLIT = 0.55f;
  private static final float CODE_SPLIT = 0.76f;
  private static final int PADDING = 6;
  private static final int DTO_TAB = 1;
  private static final String COPY = "복사";

  private final Project project;
  private final List<Example> examples;
  /** 예제마다 찾기에 쓰는 글(소문자). */
  private final List<String> haystacks = new ArrayList<>();
  private final @Nullable String dto;
  private final SearchTextField search = new SearchTextField(false);
  private final Tree tree = new Tree(new DefaultMutableTreeNode());
  private final JBTextArea description = new JBTextArea();
  private final PicturePanel picture = new PicturePanel();
  private final DefaultTableModel values = new DefaultTableModel(new Object[]{"코드에서 찾을 곳", "바꾸면 달라지는 것"}, 0) {
    @Override
    public boolean isCellEditable(int row, int column) { return false; }
  };
  private final JBLabel status = new JBLabel();
  private final JBTabbedPane tabs = new JBTabbedPane();
  private GridDtoPanel dtoPanel;
  private Preview code;
  private Target target;
  private String codeText = "";
  private @Nullable Example shown;

  /** dto 는 처음에 읽을 클래스 전체 이름(없으면 예제 탭으로 연다). */
  public static void open(Project project, @Nullable String dto) {
    List<Example> examples;
    try {
      examples = GridExamples.load();
    } catch (IOException | IllegalArgumentException e) {
      LOG.warn(e);
      examples = List.of();
    }
    new GridBenchDialog(project, dto, examples).show();
  }

  private GridBenchDialog(Project project, @Nullable String dto, List<Example> examples) {
    super(project, null, true, IdeModalityType.MODELESS);
    this.project = project;
    this.dto = dto;
    this.examples = examples;
    this.target = savedTarget();
    for (Example e : examples) {
      haystacks.add((e.group() + " " + e.title() + " " + e.description() + " " + GridMount.text(e, Target.CODE)).toLowerCase(Locale.ROOT));
    }
    setTitle("AG Grid 작업대");
    setModal(false);
    getCancelAction().putValue(Action.NAME, "닫기");
    init();
    if (examples.isEmpty()) {
      setStatus("예제 파일을 읽지 못했습니다. Help ▸ Show Log 에 이유가 있습니다.", true);
      return;
    }
    showTree();
    selectFirst();
  }

  private static Target savedTarget() {
    String saved = PropertiesComponent.getInstance().getValue(TARGET_KEY, "");
    for (Target t : Target.values()) if (t.name().equals(saved)) return t;
    return Target.CODE;
  }

  @Override
  protected @Nullable String getDimensionServiceKey() { return KEY; }

  @Override
  public Dimension getInitialSize() { return Ui.firstSize(FIRST_SIZE, FIRST_SIZE); }

  @Override
  public @Nullable JComponent getPreferredFocusedComponent() { return search.getTextEditor(); }

  @Override
  protected Action @NotNull [] createLeftSideActions() {
    return new Action[]{action(COPY, this::copy), action("에디터에 넣기", () -> insert(shownCode()))};
  }

  @Override
  protected JButton createJButtonForAction(Action action) {
    JButton b = super.createJButtonForAction(action);
    if (COPY.equals(action.getValue(Action.NAME))) b.putClientProperty(DarculaButtonUI.DEFAULT_STYLE_KEY, true);
    return b;
  }

  private static Action action(String name, Runnable r) {
    return new AbstractAction(name) {
      @Override
      public void actionPerformed(ActionEvent e) { r.run(); }
    };
  }

  /** 지금 탭의 코드. */
  private String shownCode() { return tabs.getSelectedIndex() == DTO_TAB ? dtoPanel.code() : codeText; }

  private void copy() {
    String text = shownCode();
    if (!text.isEmpty()) CopyPasteManager.getInstance().setContents(new StringSelection(text));
    setStatus(text.isEmpty() ? "복사할 코드가 없습니다." : "코드를 복사했습니다.", text.isEmpty());
  }

  @Override
  protected Action @NotNull [] createActions() { return new Action[]{getCancelAction()}; }

  @Override
  protected @NotNull JComponent createCenterPanel() {
    dtoPanel = new GridDtoPanel(project, dto, getDisposable(), this::setStatus);
    tabs.setTabComponentInsets(JBUI.emptyInsets());
    tabs.addTab("예제 (" + examples.size() + ")", examplesTab());
    tabs.addTab("DTO 로 컬럼 만들기", dtoPanel.component());
    if (dto != null) tabs.setSelectedIndex(DTO_TAB);
    tabs.addChangeListener(e -> setStatus("", false));

    JPanel root = new JPanel(new BorderLayout()) {
      @Override
      public Dimension getMinimumSize() { return new Dimension(0, 0); }
    };
    root.add(tabs, BorderLayout.CENTER);
    status.setAllowAutoWrapping(true);
    status.setBorder(JBUI.Borders.emptyTop(PADDING));
    root.add(status, BorderLayout.SOUTH);
    return root;
  }

  // ---- 예제 탭 ----

  private JComponent examplesTab() {
    code = new Preview(project, target.extension, getDisposable());
    JPanel targets = new JPanel(new FlowLayout(FlowLayout.LEADING, JBUI.scale(PADDING), 0));
    ButtonGroup group = new ButtonGroup();
    for (Target t : Target.values()) {
      JBRadioButton b = new JBRadioButton(t.label, t == target);
      b.addActionListener(e -> {
        target = t;
        PropertiesComponent.getInstance().setValue(TARGET_KEY, t.name());
        code.setExtension(t.extension);
        showCode();
      });
      group.add(b);
      targets.add(b);
    }
    JBTable table = new JBTable(values);
    table.setShowGrid(false);
    Ui.rememberColumns(table, "gridvalues");

    OnePixelSplitter right = splitter(true, CODE_SPLIT, "code", column(targets, null, code.component()),
                                      column(label("바꿀 값"), null, ScrollPaneFactory.createScrollPane(table, true)));
    OnePixelSplitter left = splitter(true, TREE_SPLIT, "tree", examplePanel(), picturePanel());
    return splitter(false, LEFT_SPLIT, "left", left, right);
  }

  private JComponent picturePanel() {
    description.setEditable(false);
    description.setFont(JBFont.label());
    description.setLineWrap(true);
    description.setWrapStyleWord(true);
    description.setOpaque(false);
    description.setBorder(JBUI.Borders.empty(PADDING));
    JPanel body = new JPanel(new BorderLayout());
    body.add(picture, BorderLayout.CENTER);
    body.add(description, BorderLayout.SOUTH);
    return column(label("화면에 나오는 모양"), null, body);
  }

  private JComponent examplePanel() {
    tree.setRootVisible(false);
    tree.setShowsRootHandles(true);
    tree.getSelectionModel().setSelectionMode(TreeSelectionModel.SINGLE_TREE_SELECTION);
    tree.setCellRenderer(new ColoredTreeCellRenderer() {
      @Override
      public void customizeCellRenderer(@NotNull JTree t, Object value, boolean selected, boolean expanded, boolean leaf, int row, boolean focus) {
        Object o = ((DefaultMutableTreeNode) value).getUserObject();
        if (o instanceof Example e) {
          append(e.title());
          if (e.paid()) append("  유료", SimpleTextAttributes.GRAYED_ATTRIBUTES);
          setToolTipText(e.title());
        } else if (o instanceof String group) {
          append(group);
          append("  " + ((DefaultMutableTreeNode) value).getChildCount(), SimpleTextAttributes.GRAYED_ATTRIBUTES);
          setToolTipText(null);
        }
      }
    });
    tree.getEmptyText().setText("찾는 예제가 없습니다");
    tree.addTreeSelectionListener(e -> {
      DefaultMutableTreeNode node = (DefaultMutableTreeNode) tree.getLastSelectedPathComponent();
      if (node != null && node.getUserObject() instanceof Example example) show(example);
    });
    search.getTextEditor().getEmptyText().setText("예제 찾기  예: 합계, 체크박스, 병합, valueFormatter");
    search.getTextEditor().putClientProperty(TextComponentEmptyText.STATUS_VISIBLE_FUNCTION, (Predicate<JBTextField>) f -> f.getText().isEmpty());
    search.addDocumentListener(new DocumentAdapter() {
      @Override
      protected void textChanged(@NotNull DocumentEvent e) { showTree(); }
    });
    JPanel searchRow = new JPanel(new BorderLayout());
    searchRow.add(search, BorderLayout.CENTER);
    searchRow.setBorder(JBUI.Borders.empty(PADDING));
    JScrollPane scroll = ScrollPaneFactory.createScrollPane(tree, true);
    scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
    JPanel panel = new JPanel(new BorderLayout());
    panel.add(searchRow, BorderLayout.NORTH);
    panel.add(scroll, BorderLayout.CENTER);
    return panel;
  }

  /** 찾기 글의 단어가 모두 들어간 예제만 그룹별로 보인다. 찾는 중이면 그룹을 다 펼치고, 아니면 고른 예제의 그룹만 펼친다. */
  private void showTree() {
    String[] words = search.getText().strip().toLowerCase(Locale.ROOT).split("\\s+");
    boolean searching = !search.getText().isBlank();
    Map<String, DefaultMutableTreeNode> groups = new LinkedHashMap<>();
    DefaultMutableTreeNode root = new DefaultMutableTreeNode();
    DefaultMutableTreeNode keep = null;
    for (int i = 0; i < examples.size(); i++) {
      boolean all = true;
      for (String w : words) all &= haystacks.get(i).contains(w);
      if (!all) continue;
      Example e = examples.get(i);
      DefaultMutableTreeNode group = groups.computeIfAbsent(e.group(), DefaultMutableTreeNode::new);
      if (group.getParent() == null) root.add(group);
      DefaultMutableTreeNode node = new DefaultMutableTreeNode(e);
      group.add(node);
      if (e == shown) keep = node;
    }
    tree.setModel(new DefaultTreeModel(root));
    for (int i = 0; i < root.getChildCount(); i++) {
      DefaultMutableTreeNode group = (DefaultMutableTreeNode) root.getChildAt(i);
      if (searching || keep != null && keep.getParent() == group) tree.expandPath(new TreePath(group.getPath()));
    }
    if (keep != null) select(keep);
  }

  private void selectFirst() {
    DefaultMutableTreeNode group = (DefaultMutableTreeNode) ((DefaultMutableTreeNode) tree.getModel().getRoot()).getChildAt(0);
    tree.expandPath(new TreePath(group.getPath()));
    select((DefaultMutableTreeNode) group.getChildAt(0));
  }

  private void select(DefaultMutableTreeNode node) {
    TreePath path = new TreePath(node.getPath());
    tree.setSelectionPath(path);
    tree.scrollPathToVisible(path);
  }

  private void show(Example e) {
    if (e == shown) return;
    shown = e;
    description.setText(e.title() + (e.paid() ? "  (유료: AG Grid Enterprise 라이선스가 있어야 합니다)" : "") + "\n" + e.description());
    description.setCaretPosition(0);
    picture.show(GridExamples.IMAGES + e.imageName());
    values.setRowCount(0);
    for (Value v : e.values()) values.addRow(new Object[]{v.code(), v.effect()});
    showCode();
    setStatus("", false);
  }

  private void showCode() {
    if (shown == null) return;
    codeText = GridMount.text(shown, target).strip() + "\n";
    code.setText(codeText);
  }

  // ---- 같이 쓰는 것 ----

  /** 지금 열려 있는 에디터의 커서 자리(고른 글이 있으면 그 글 대신)에 넣고 커서를 그 뒤로 옮긴다. */
  private void insert(String text) {
    if (text.isEmpty()) {
      setStatus("넣을 코드가 없습니다.", true);
      return;
    }
    Editor editor = FileEditorManager.getInstance(project).getSelectedTextEditor();
    if (editor == null || editor.isDisposed()) {
      setStatus("열려 있는 에디터가 없습니다. 넣을 파일을 먼저 여세요.", true);
      return;
    }
    Document document = editor.getDocument();
    if (editor.isViewer() || !ReadonlyStatusHandler.ensureDocumentWritable(project, document)) {
      setStatus("읽기 전용 파일이라 넣지 못했습니다.", true);
      return;
    }
    WriteCommandAction.runWriteCommandAction(project, "AG Grid 코드 넣기", null, () -> {
      int start = editor.getSelectionModel().getSelectionStart();
      String before = document.getImmutableCharSequence().subSequence(document.getLineStartOffset(document.getLineNumber(start)), start).toString();
      // 들여 쓴 줄에 넣으면 다음 줄들도 같은 만큼 들여 쓴다
      String indented = before.isBlank() ? text.replaceAll("\n(?!\n|$)", "\n" + before) : text;
      document.replaceString(start, editor.getSelectionModel().getSelectionEnd(), indented);
      editor.getCaretModel().moveToOffset(start + indented.length());
      editor.getSelectionModel().removeSelection();
    });
    VirtualFile file = FileDocumentManager.getInstance().getFile(document);
    setStatus((file == null ? "에디터" : file.getName()) + "에 넣었습니다.", false);
  }

  private void setStatus(String text, boolean error) {
    status.setForeground(error ? UIUtil.getErrorForeground() : UIUtil.getContextHelpForeground());
    status.setText(text);
  }

  /** 영역 하나: 머리줄(왼쪽 west, 오른쪽 east) 아래 밑줄 한 줄, 그 아래 본문. */
  static JComponent column(JComponent west, @Nullable JComponent east, JComponent body) {
    JPanel head = new JPanel(new BorderLayout(JBUI.scale(PADDING), 0));
    head.add(west, BorderLayout.WEST);
    if (east != null) head.add(east, BorderLayout.EAST);
    head.setBorder(JBUI.Borders.compound(JBUI.Borders.customLineBottom(JBColor.border()), JBUI.Borders.empty(PADDING / 2, PADDING)));
    JPanel panel = new JPanel(new BorderLayout());
    panel.add(head, BorderLayout.NORTH);
    panel.add(body, BorderLayout.CENTER);
    return panel;
  }

  static JBLabel label(String text) {
    JBLabel label = new JBLabel(text);
    label.setForeground(UIUtil.getContextHelpForeground());
    return label;
  }

  static OnePixelSplitter splitter(boolean vertical, float proportion, String key, JComponent first, JComponent second) {
    OnePixelSplitter s = new OnePixelSplitter(vertical, proportion);
    s.setSplitterProportionKey(KEY + "." + key);
    s.setHonorComponentsMinimumSize(false);
    s.setFirstComponent(first);
    s.setSecondComponent(second);
    return s;
  }

  /** 예제 그림. 영역에 맞춰 비율대로 줄여 가운데 위에 그리고, 찍은 크기(SHOT_SCALE 배로 찍음)보다 크게 늘리지 않는다. */
  private static final class PicturePanel extends JComponent {
    private static final double SHOT_SCALE = 2;
    private @Nullable BufferedImage image;
    /** 가로세로 반으로 줄인 그림. 반보다 작게 그릴 때 써서 얇은 테두리가 사라지지 않게 한다. */
    private @Nullable BufferedImage half;

    void show(String path) {
      image = null;
      try (InputStream in = GridBenchDialog.class.getResourceAsStream(path)) {
        image = in == null ? null : ImageIO.read(in);
      } catch (IOException e) {
        LOG.warn(e);
      }
      half = image == null ? null : halved(image);
      repaint();
    }

    private static BufferedImage halved(BufferedImage source) {
      int width = Math.max(1, source.getWidth() / 2);
      int height = Math.max(1, source.getHeight() / 2);
      BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
      Graphics2D g = out.createGraphics();
      g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
      g.drawImage(source, 0, 0, width, height, null);
      g.dispose();
      return out;
    }

    @Override
    protected void paintComponent(Graphics g) {
      int gap = JBUI.scale(PADDING);
      int width = getWidth() - gap * 2;
      int height = getHeight() - gap * 2;
      if (image == null || width <= 0 || height <= 0) return;
      double natural = JBUI.scale(1f) / SHOT_SCALE;
      double scale = Math.min(natural, Math.min((double) width / image.getWidth(), (double) height / image.getHeight()));
      int w = (int) Math.round(image.getWidth() * scale);
      int h = (int) Math.round(image.getHeight() * scale);
      Graphics2D g2 = (Graphics2D) g.create();
      try {
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g2.drawImage(w * g2.getTransform().getScaleX() * 2 <= image.getWidth() ? half : image, gap + (width - w) / 2, gap, w, h, null);
      } finally {
        g2.dispose();
      }
    }
  }
}
