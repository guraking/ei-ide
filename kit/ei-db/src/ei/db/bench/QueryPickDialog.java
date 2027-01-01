package ei.db.bench;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.editor.colors.EditorColorsManager;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.testFramework.LightVirtualFile;
import com.intellij.ui.*;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBTextArea;
import com.intellij.ui.table.JBTable;
import com.intellij.ui.treeStructure.Tree;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import ei.db.*;
import ei.db.console.ConsoleOpener;
import ei.db.console.ConsoleRun;
import ei.db.console.SqlParams;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.table.DefaultTableModel;
import javax.swing.tree.*;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.util.*;
import java.util.List;

/** 쿼리 작업대 새 화면 시안: 왼쪽에서 예제를 찾고, 오른쪽 「내 이름으로」 에서 테이블 · 칼럼을 고르면 SQL 이 내 것으로 바뀐다. */
public final class QueryPickDialog extends DialogWrapper {
  private static final int ROWS = 20;
  private final Project project;
  private final Bench bench;
  private final ComboBox<DbConfig> connection = new ComboBox<>();
  private final SearchTextField search = new SearchTextField(false);
  private final Tree tree = new Tree(new DefaultMutableTreeNode());
  private final JBTextArea about = new JBTextArea();
  private final JPanel names = new JPanel(new BorderLayout());
  private final EditorTextField sql;
  private final DefaultTableModel rows = new DefaultTableModel();
  private final JBLabel result = GridLabel("결과");
  private final Map<String, String> mine = new HashMap<>();
  private final List<String> tableItems = new ArrayList<>();
  private Examples.Example shown;

  public static void open(Project p) { new QueryPickDialog(p).show(); }

  private QueryPickDialog(Project project) {
    super(project, null, true, IdeModalityType.MODELESS);
    this.project = project;
    LightVirtualFile f = new LightVirtualFile("query.sql", FileTypes.byExtension("sql"), "");
    sql = new EditorTextField(FileDocumentManager.getInstance().getDocument(f), project, f.getFileType(), false, false);
    sql.setFontInheritedFromLAF(false);
    bench = new Bench(project, (s, n) -> sql.setText(s), m -> result.setText("읽지 못했습니다: " + m));
    setTitle("쿼리 작업대");
    getCancelAction().putValue(Action.NAME, "닫기");
    init();
    bench.setConfig((DbConfig) connection.getSelectedItem());
    bench.setStyle(QueryBuilder.JoinStyle.OLD);
    bench.tables(all -> { for (Meta.Table t : all) tableItems.add(t.name() + PickText.COMMENT_GAP + t.comment()); });
    fillTree();
  }

  private static JBLabel GridLabel(String t) {
    JBLabel l = new JBLabel(t);
    l.setForeground(UIUtil.getContextHelpForeground());
    l.setBorder(JBUI.Borders.empty(5, 8));
    return l;
  }

  @Override public Dimension getInitialSize() {
    Dimension s = Toolkit.getDefaultToolkit().getScreenSize();
    return new Dimension((int) (s.width * .75), (int) (s.height * .8));
  }

  @Override protected @Nullable String getDimensionServiceKey() { return "ei.db.QueryPick.draft"; }

  @Override protected void dispose() { bench.close(); super.dispose(); }

  private Action act(String n, Runnable r) { return new AbstractAction(n) { @Override public void actionPerformed(ActionEvent e) { r.run(); } }; }

  private final Action insert = act("에디터에 넣기", this::insert);
  private final Action run = act("실행 (" + ROWS + "건)", this::tryRun);

  private void insert() { if (bench.config() != null) ConsoleOpener.open(project, bench.config(), sqlText()); }
  private String sqlText() { return sql.getText().strip(); }

  @Override protected Action @NotNull [] createLeftSideActions() {
    return new Action[]{run, act("복사", () -> CopyPasteManager.getInstance().setContents(new StringSelection(sqlText()))), act("SQL 다루기 ▾", this::more)};
  }
  @Override protected Action @NotNull [] createActions() { return new Action[]{insert, getCancelAction()}; }
  @Override protected JButton createJButtonForAction(Action a) {
    JButton b = super.createJButtonForAction(a);
    if (a.getValue(Action.NAME).toString().startsWith("에디터")) ToolsPanel.blue(b);
    if (a.getValue(Action.NAME).toString().startsWith("SQL 다루기")) moreButton = b;
    return b;
  }
  private JButton moreButton;

  private void more() {
    JPopupMenu m = new JPopupMenu();
    for (String s : new String[]{"쉬운 말로 설명", "건수 보기", "조인 그림", null, "엑셀 값으로 IN 만들기…", "SELECT → UPDATE · DELETE", "WITH 단계마다 실행", null, "다른 DB 문법으로", "조인 방식 바꾸기", null, "테이블 골라 처음부터 만들기…"}) {
      if (s == null) m.addSeparator(); else m.add(s);
    }
    m.show(moreButton, 0, -m.getPreferredSize().height);
  }

  @Override protected @NotNull JComponent createCenterPanel() {
    for (DbConfig c : DbSettings.getInstance().connections()) connection.addItem(c);
    connection.setRenderer(SimpleListCellRenderer.create("", c -> c.name + "  (" + c.kind + ")"));
    search.getTextEditor().getEmptyText().setText("하고 싶은 것을 쓰세요 (예: 중복, 최신 1건, 월별 합계)");
    search.addDocumentListener(new DocumentAdapter() { @Override protected void textChanged(@NotNull DocumentEvent e) { fillTree(); } });
    tree.setRootVisible(false);
    tree.setShowsRootHandles(true);
    tree.setCellRenderer(new ColoredTreeCellRenderer() {
      @Override public void customizeCellRenderer(@NotNull JTree t, Object v, boolean s, boolean ex, boolean leaf, int row, boolean f) {
        Object o = ((DefaultMutableTreeNode) v).getUserObject();
        if (o instanceof Examples.Example e) append(e.title());
        else if (o != null) { append(o.toString()); append("  " + ((DefaultMutableTreeNode) v).getChildCount(), SimpleTextAttributes.GRAYED_ATTRIBUTES); }
      }
    });
    tree.addTreeSelectionListener(e -> {
      if (tree.getLastSelectedPathComponent() instanceof DefaultMutableTreeNode n && n.getUserObject() instanceof Examples.Example x) show(x);
    });
    about.setEditable(false); about.setFont(JBFont.label()); about.setLineWrap(true); about.setWrapStyleWord(true); about.setOpaque(false);
    about.setBorder(JBUI.Borders.empty(8));
    sql.addSettingsProvider(e -> { e.setVerticalScrollbarVisible(true); e.setHorizontalScrollbarVisible(true); e.setBorder(JBUI.Borders.empty());
      e.getSettings().setLineNumbersShown(true); e.getSettings().setAdditionalLinesCount(0); });
    sql.setBorder(JBUI.Borders.empty());

    JPanel left = new JPanel(new BorderLayout());
    JPanel find = new JPanel(new BorderLayout()); find.setBorder(JBUI.Borders.empty(0, 0, 6, 8)); find.add(search);
    left.add(find, BorderLayout.NORTH);
    left.add(ScrollPaneFactory.createScrollPane(tree, true), BorderLayout.CENTER);

    JPanel head = new JPanel(new BorderLayout());
    head.add(about, BorderLayout.NORTH);
    JPanel nameHead = new JPanel(new BorderLayout());
    nameHead.add(GridLabel("내 이름으로 바꾸기"), BorderLayout.WEST);
    ActionLink reset = new ActionLink("예제 이름으로", e -> { mine.clear(); showNames(); change(); });
    reset.setBorder(JBUI.Borders.emptyRight(8));
    nameHead.add(reset, BorderLayout.EAST);
    JPanel namePart = new JPanel(new BorderLayout());
    namePart.add(nameHead, BorderLayout.NORTH);
    namePart.add(ScrollPaneFactory.createScrollPane(names, true), BorderLayout.CENTER);

    JPanel code = new JPanel(new BorderLayout());
    code.add(GridLabel("SQL (직접 고쳐도 됩니다)"), BorderLayout.NORTH);
    code.add(sql);
    JPanel res = new JPanel(new BorderLayout());
    res.add(result, BorderLayout.NORTH);
    JBTable t = new JBTable(rows); t.getEmptyText().setText("「실행」 을 누르면 앞 " + ROWS + "건이 여기에 나옵니다");
    res.add(ScrollPaneFactory.createScrollPane(t, true));
    JPanel right = new JPanel(new BorderLayout());
    right.add(about, BorderLayout.NORTH);
    right.add(split(true, .7f, split(false, .58f, code, namePart), res));
    JPanel root = new JPanel(new BorderLayout());
    JPanel top = FormBuilder.createFormBuilder().addLabeledComponent("접속", PatternPanel.full(connection)).getPanel();
    top.setBorder(JBUI.Borders.emptyBottom(8));
    root.add(top, BorderLayout.NORTH);
    root.add(split(false, .28f, left, right));
    return root;
  }

  private static OnePixelSplitter split(boolean v, float p, JComponent a, JComponent b) {
    OnePixelSplitter s = new OnePixelSplitter(v, p); s.setHonorComponentsMinimumSize(false); s.setFirstComponent(a); s.setSecondComponent(b); return s;
  }

  private void fillTree() {
    String[] words = search.getText().strip().toLowerCase(Locale.ROOT).split("\\s+");
    DefaultMutableTreeNode root = new DefaultMutableTreeNode();
    Map<String, DefaultMutableTreeNode> groups = new LinkedHashMap<>();
    DefaultMutableTreeNode first = null;
    for (Examples.Example e : Examples.ALL) {
      String hay = (e.group() + " " + e.title() + " " + e.description()).toLowerCase(Locale.ROOT);
      boolean ok = true;
      for (String w : words) ok &= hay.contains(w);
      if (!ok) continue;
      DefaultMutableTreeNode g = groups.computeIfAbsent(e.group(), k -> { DefaultMutableTreeNode n = new DefaultMutableTreeNode(k); root.add(n); return n; });
      DefaultMutableTreeNode n = new DefaultMutableTreeNode(e);
      g.add(n);
      if (first == null) first = n;
    }
    tree.setModel(new DefaultTreeModel(root));
    if (!search.getText().isBlank()) for (int i = 0; i < tree.getRowCount() && i < 300; i++) tree.expandRow(i);
    if (first != null) { TreePath p = new TreePath(first.getPath()); tree.setSelectionPath(p); tree.scrollPathToVisible(p); }
  }

  private String base = "";
  private List<ExampleNames.Table> found = List.of();

  private void show(Examples.Example e) {
    shown = e;
    about.setText(e.title() + "\n" + e.description());
    base = JoinStyleConvert.toOldOrSame(e.sql(bench.kind()), bench.kind() == DbKind.ORACLE).sql();
    found = ExampleNames.find(base);
    showNames();
    change();
  }

  private final Map<String, List<Meta.Column>> cols = new HashMap<>();

  private void showNames() {
    FormBuilder fb = FormBuilder.createFormBuilder();
    for (ExampleNames.Table t : found) {
      JBLabel tl = new JBLabel(t.name()); tl.setIcon(AllIcons.Nodes.DataTables);
      fb.addLabeledComponent(tl, PatternPanel.full(pick(t.name(), () -> tableItems, () -> loadColumns(t))));
      for (String c : t.columns()) {
        JBLabel cl = new JBLabel(c); cl.setBorder(JBUI.Borders.emptyLeft(20));
        fb.addLabeledComponent(cl, PatternPanel.full(pick(t.name() + "." + c, () -> columnItems(t.name()), () -> { })));
      }
    }
    JPanel p = fb.getPanel(); p.setBorder(JBUI.Borders.empty(0, 8, 8, 8));
    names.removeAll(); names.add(p, BorderLayout.NORTH); names.revalidate(); names.repaint();
  }

  private JComponent pick(String key, java.util.function.Supplier<List<String>> items, Runnable then) {
    PickField f = new PickField(() -> false, items, "위에서 테이블을 먼저 고르세요");
    f.field.setText(mine.getOrDefault(key, ""));
    f.field.getEmptyText().setText(key.contains(".") ? "칼럼 고르기" : "내 테이블 고르기");
    f.field.getDocument().addDocumentListener(new DocumentAdapter() {
      @Override protected void textChanged(@NotNull DocumentEvent e) { mine.put(key, f.field.getText().strip().toUpperCase(Locale.ROOT)); change(); then.run(); }
    });
    return f.field;
  }

  private void loadColumns(ExampleNames.Table t) {
    String name = mine.getOrDefault(t.name(), "");
    for (String i : tableItems) {
      String real = i.split(PickText.COMMENT_GAP)[0];
      if (real.equalsIgnoreCase(name)) bench.columns(real, list -> cols.put(name, list));
    }
  }

  private List<String> columnItems(String table) {
    List<String> out = new ArrayList<>();
    for (Meta.Column c : cols.getOrDefault(mine.getOrDefault(table, ""), List.of())) out.add(c.name() + PickText.COMMENT_GAP + (c.comment() == null || c.comment().isBlank() ? c.typeLabel() : c.comment()));
    return out;
  }

  private void change() { sql.setText(ExampleNames.apply(base, found, mine)); }

  private void tryRun() {
    DbConfig c = bench.config();
    SqlParams.Bound b = ConsoleRun.bind(project, sqlText());
    if (c == null || b == null) return;
    bench.load(() -> bench.run(c, b.sql(), b.binds(), ROWS), r -> {
      Object[][] d = new Object[r.rows().size()][];
      for (int i = 0; i < d.length; i++) d[i] = r.rows().get(i).toArray();
      rows.setDataVector(d, r.columns().toArray());
      result.setText("결과  앞 " + d.length + "건 · " + r.millis() + " ms");
    });
  }
}
