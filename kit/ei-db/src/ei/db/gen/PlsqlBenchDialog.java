package ei.db.gen;

import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.editor.ex.EditorEx;
import com.intellij.openapi.editor.highlighter.EditorHighlighterFactory;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.util.Disposer;
import com.intellij.testFramework.LightVirtualFile;
import com.intellij.ui.ClientProperty;
import com.intellij.ui.ColoredTreeCellRenderer;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.OnePixelSplitter;
import com.intellij.ui.ScrollPaneFactory;
import com.intellij.ui.SearchTextField;
import com.intellij.ui.SimpleListCellRenderer;
import com.intellij.ui.SimpleTextAttributes;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.render.RenderingHelper;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBTextArea;
import com.intellij.ui.components.JBTextField;
import com.intellij.ui.components.TextComponentEmptyText;
import com.intellij.ui.table.JBTable;
import com.intellij.ui.treeStructure.Tree;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import ei.db.DbConfig;
import ei.db.DbKind;
import ei.db.DbSessions;
import ei.db.DbSettings;
import ei.db.QueryResult;
import ei.db.SqlRunner;
import ei.db.console.ConsoleOpener;
import ei.db.plsql.PlsqlExamples;
import ei.db.plsql.PlsqlExamples.Example;
import ei.db.plsql.PlsqlExamples.Second;
import ei.db.plsql.PlsqlNames;
import ei.db.plsql.PlsqlRun;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.JButton;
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
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

/**
 * 「PL/SQL 작업대」(Oracle 전용). 모달이 아니라 에디터를 오가며 쓴다.
 * 왼쪽 예제 찾기 · 트리, 가운데 코드와 둘째 구역(실행해 보기 · 에러가 나는 코드 · 부르는 프로시저), 오른쪽 이름 바꾸기와 결과.
 * 결과는 처음에 예제 파일의 @out(Oracle 23ai 에서 돌린 것), 「실행」 뒤에는 고른 접속의 DBMS_OUTPUT · 컴파일 에러 · 조회 결과다.
 */
public final class PlsqlBenchDialog extends DialogWrapper {
  private static final String TITLE = "PL/SQL 작업대";
  private static final double FIRST_SIZE = 0.8;
  private static final String KEY = "ei.db.PlsqlBench";
  private static final String CONNECTION_KEY = KEY + ".connection";
  private static final float LEFT_SPLIT = 0.25f;
  private static final float CENTER_SPLIT = 0.6f;
  private static final float CODE_SPLIT = 0.62f;
  private static final float NAME_SPLIT = 0.42f;
  private static final int PADDING = 6;
  private static final int NEW_NAME = 2;
  private static final String COPY = "복사";
  private static final String RECORDED = "결과 (Oracle 23ai 에서 미리 돌린 것)";
  private static final String SETUP_HINT = "\n예제 테이블(EX_…)이 없어서 난 에러면 아래 「예제 테이블 만들기」 를 먼저 누르세요.";
  private static final String DROPPED = "예제 테이블을 지웠습니다.";
  /** 접속 id → 이 창에서 만든 PL/SQL 단위. 다시 덮어쓸 때 묻지 않고, 「예제 테이블 지우기」 가 같이 지운다. IDE 를 끌 때까지 기억한다. */
  private static final Map<String, Set<PlsqlRun.Unit>> CREATED = new ConcurrentHashMap<>();

  private final Project project;
  private final List<Example> examples;
  /** 예제마다 찾기에 쓰는 글(소문자). */
  private final List<String> haystacks = new ArrayList<>();
  private final ComboBox<DbConfig> connection = new ComboBox<>();
  private final SearchTextField search = new SearchTextField(false);
  private final Tree tree = new Tree(new DefaultMutableTreeNode());
  private final JBTextArea description = new JBTextArea();
  private final CodeBox code;
  private final CodeBox second;
  private final JBLabel codeTitle = GridBenchDialog.label("코드");
  private final JBLabel secondTitle = GridBenchDialog.label("");
  private final JBLabel resultTitle = GridBenchDialog.label("");
  private JComponent secondPanel;
  private OnePixelSplitter codeSplit;
  private Preview result;
  private final DefaultTableModel names = new DefaultTableModel(new Object[]{"종류", "예제 이름", "내 이름"}, 0) {
    @Override
    public boolean isCellEditable(int row, int column) { return column == NEW_NAME; }
  };
  private final JBTable nameTable = new JBTable(names);
  private final JBLabel status = new JBLabel();
  /** 이름 테이블 행마다 지금 코드에 들어 있는 이름. */
  private final List<String> currentNames = new ArrayList<>();
  private List<PlsqlNames.Name> exampleNames = List.of();
  private boolean filling;
  private boolean running;
  private @Nullable Example shown;

  /** 고칠 수 있는 코드 칸. */
  private static final class CodeBox {
    final Document doc = EditorFactory.getInstance().createDocument("");
    final Editor editor;
    final Project project;

    CodeBox(Project project, Disposable parent) {
      this.project = project;
      editor = EditorFactory.getInstance().createEditor(doc, project);
      editor.getSettings().setLineNumbersShown(true);
      editor.getSettings().setFoldingOutlineShown(false);
      editor.getSettings().setAdditionalLinesCount(0);
      Disposer.register(parent, () -> EditorFactory.getInstance().releaseEditor(editor));
    }

    void set(String text, String extension) {
      if (editor instanceof EditorEx ex) {
        ex.setHighlighter(EditorHighlighterFactory.getInstance().createEditorHighlighter(project, new LightVirtualFile("a." + extension, "")));
      }
      set(text);
      editor.getCaretModel().moveToOffset(0);
      editor.getScrollingModel().scrollToCaret(com.intellij.openapi.editor.ScrollType.RELATIVE);
    }

    void set(String text) {
      if (!text.equals(doc.getText())) ApplicationManager.getApplication().runWriteAction(() -> doc.setText(text));
    }

    String text() { return doc.getText(); }
  }

  public static void open(Project project) {
    new PlsqlBenchDialog(project).show();
  }

  private PlsqlBenchDialog(Project project) {
    super(project, null, true, IdeModalityType.MODELESS);
    this.project = project;
    examples = PlsqlExamples.load();
    for (Example e : examples) {
      haystacks.add((e.group() + " " + e.title() + " " + e.desc() + " " + e.code() + " " + e.second()).toLowerCase(Locale.ROOT));
    }
    code = new CodeBox(project, getDisposable());
    second = new CodeBox(project, getDisposable());
    setTitle(TITLE);
    setModal(false);
    getCancelAction().putValue(Action.NAME, "닫기");
    init();
    showTree();
    selectFirst();
  }

  @Override
  protected @Nullable String getDimensionServiceKey() { return KEY; }

  @Override
  public Dimension getInitialSize() { return Ui.firstSize(FIRST_SIZE, FIRST_SIZE); }

  @Override
  public @Nullable JComponent getPreferredFocusedComponent() { return search.getTextEditor(); }

  @Override
  protected Action @NotNull [] createLeftSideActions() {
    return new Action[]{action(COPY, () -> copy(code)), action("콘솔에 넣기", this::toConsole), action("실행", this::execute),
        action("예제 테이블 만들기", this::createTables), action("예제 테이블 지우기", this::dropTables)};
  }

  @Override
  protected Action @NotNull [] createActions() { return new Action[]{getCancelAction()}; }

  @Override
  protected JButton createJButtonForAction(Action action) {
    JButton b = super.createJButtonForAction(action);
    if (COPY.equals(action.getValue(Action.NAME))) b.putClientProperty(com.intellij.ide.ui.laf.darcula.ui.DarculaButtonUI.DEFAULT_STYLE_KEY, true);
    return b;
  }

  // ---- 화면 ----

  @Override
  protected @NotNull JComponent createCenterPanel() {
    String saved = PropertiesComponent.getInstance(project).getValue(CONNECTION_KEY, "");
    for (DbConfig c : DbSettings.getInstance().connections()) {
      if (c.kind != DbKind.ORACLE) continue;
      connection.addItem(c);
      if (c.id.equals(saved)) connection.setSelectedItem(c);
    }
    connection.setRenderer(SimpleListCellRenderer.create("", c -> c == null ? "(Oracle 접속이 없습니다. 데이터베이스 창에서 추가하세요)" : c.name + "  (" + c.effectiveSchema() + ")"));
    connection.addActionListener(e -> {
      DbConfig c = selected();
      if (c != null) PropertiesComponent.getInstance(project).setValue(CONNECTION_KEY, c.id);
    });
    JPanel top = new JPanel(new BorderLayout(JBUI.scale(PADDING), 0));
    top.add(new JBLabel("실행할 접속"), BorderLayout.WEST);
    top.add(connection, BorderLayout.CENTER);
    top.setBorder(JBUI.Borders.emptyBottom(PADDING));

    description.setEditable(false);
    description.setFont(JBFont.label());
    description.setLineWrap(true);
    description.setWrapStyleWord(true);
    description.setOpaque(false);
    description.setBorder(JBUI.Borders.empty(PADDING));

    secondPanel = GridBenchDialog.column(secondTitle, new ActionLink(COPY, e -> { copy(second); }), second.editor.getComponent());
    flat(second.editor.getComponent());
    flat(code.editor.getComponent());
    codeSplit = splitter(true, CODE_SPLIT, "code", GridBenchDialog.column(codeTitle, null, code.editor.getComponent()), secondPanel);
    JPanel center = new JPanel(new BorderLayout());
    center.add(description, BorderLayout.NORTH);
    center.add(codeSplit, BorderLayout.CENTER);

    nameTable.setShowGrid(false);
    nameTable.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
    nameTable.setSurrendersFocusOnKeystroke(true);
    nameTable.getEmptyText().setText("바꿀 이름이 없는 예제입니다");
    Ui.fitColumn(nameTable, 0, PlsqlNames.Kind.PROGRAM.label);
    Ui.rememberColumns(nameTable, "plsqlnames");
    names.addTableModelListener(e -> {
      if (!filling && e.getColumn() == NEW_NAME) rename(e.getFirstRow());
    });
    result = new Preview(project, "txt", getDisposable());
    flat(result.component());
    JComponent namePanel = GridBenchDialog.column(GridBenchDialog.label("이름 바꾸기"), new ActionLink("예제로 되돌리기", e -> { if (shown != null) fill(shown); }),
                                                  ScrollPaneFactory.createScrollPane(nameTable, true));
    JComponent right = splitter(true, NAME_SPLIT, "names", namePanel, GridBenchDialog.column(resultTitle, null, result.component()));

    JPanel body = new JPanel(new BorderLayout());
    body.setBorder(JBUI.Borders.customLine(com.intellij.ui.JBColor.border()));
    body.add(splitter(false, LEFT_SPLIT, "left", examplePanel(), splitter(false, CENTER_SPLIT, "center", center, right)), BorderLayout.CENTER);
    JPanel root = new JPanel(new BorderLayout()) {
      @Override
      public Dimension getMinimumSize() { return new Dimension(0, 0); }
    };
    root.add(top, BorderLayout.NORTH);
    root.add(body, BorderLayout.CENTER);
    status.setAllowAutoWrapping(true);
    status.setBorder(JBUI.Borders.emptyTop(PADDING));
    root.add(status, BorderLayout.SOUTH);
    return root;
  }

  /** 에디터 스크롤 칸의 테두리를 없앤다. 칸 사이 선은 나누는 선 하나만 보인다. */
  private static void flat(JComponent editor) {
    JScrollPane scroll = UIUtil.findComponentOfType(editor, JScrollPane.class);
    if (scroll != null) scroll.setBorder(JBUI.Borders.empty());
  }

  private static OnePixelSplitter splitter(boolean vertical, float proportion, String key, JComponent first, JComponent second) {
    OnePixelSplitter s = GridBenchDialog.splitter(vertical, proportion, key, first, second);
    s.setSplitterProportionKey(KEY + "." + key);
    return s;
  }

  private JComponent examplePanel() {
    // 좁은 칸에서 긴 제목을 … 로 줄인다
    ClientProperty.put(tree, RenderingHelper.SHRINK_LONG_RENDERER, true);
    tree.setRootVisible(false);
    tree.setShowsRootHandles(true);
    tree.getSelectionModel().setSelectionMode(TreeSelectionModel.SINGLE_TREE_SELECTION);
    tree.setCellRenderer(new ColoredTreeCellRenderer() {
      @Override
      public void customizeCellRenderer(@NotNull JTree t, Object value, boolean selected, boolean expanded, boolean leaf, int row, boolean focus) {
        Object o = ((DefaultMutableTreeNode) value).getUserObject();
        if (o instanceof Example e) {
          appendWithClipping(e.title(), DefaultFragmentTextClipper.INSTANCE);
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
      if (node != null && node.getUserObject() instanceof Example example && example != shown) fill(example);
    });
    search.getTextEditor().getEmptyText().setText("예제 " + examples.size() + "개에서 찾기  예: 커서, 이력, ORA-01403");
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

  /** 예제를 처음 모습으로 채운다. */
  private void fill(Example e) {
    if (nameTable.isEditing()) nameTable.getCellEditor().cancelCellEditing();
    shown = e;
    description.setText(e.title() + "\n" + e.desc());
    description.setCaretPosition(0);
    codeTitle.setText(switch (e.lang()) {
      case "java" -> "Java 코드";
      case "xml" -> "매퍼 XML";
      default -> e.kind() == Second.WRONG ? PlsqlRun.FIXED : "코드";
    });
    code.set(e.code(), e.lang());
    second.set(e.second(), PlsqlExamples.SQL);
    secondTitle.setText(e.kind().label);
    codeSplit.setSecondComponent(e.kind() == Second.NONE ? null : secondPanel);
    exampleNames = PlsqlNames.of(e);
    currentNames.clear();
    filling = true;
    try {
      names.setRowCount(0);
      for (PlsqlNames.Name n : exampleNames) {
        currentNames.add(n.name());
        names.addRow(new Object[]{n.kind().label, n.name(), n.name()});
      }
    } finally {
      filling = false;
    }
    resultTitle.setText(RECORDED);
    result.setText(e.out().isBlank() ? "(출력 없음)" : e.out());
    if (!running) setStatus("", false);
  }

  /** 이름 테이블 row 의 새 이름을 두 코드 칸 전체에 넣는다. 비우면 예제 이름으로 돌린다. 쓸 수 없는 이름이면 칸을 되돌리고 알린다. */
  private void rename(int row) {
    PlsqlNames.Name n = exampleNames.get(row);
    String now = currentNames.get(row);
    String to = String.valueOf(names.getValueAt(row, NEW_NAME)).strip();
    if (to.isEmpty()) to = n.name();
    String problem = to.equals(now) ? null : PlsqlNames.problem(n.kind(), now, to, code.text() + "\n" + second.text());
    if (problem != null) to = now;
    if (!to.equals(now)) {
      code.set(PlsqlNames.rename(code.text(), now, to));
      second.set(PlsqlNames.rename(second.text(), now, to));
      currentNames.set(row, to);
    }
    filling = true;
    try {
      names.setValueAt(to, row, NEW_NAME);
    } finally {
      filling = false;
    }
    setStatus(problem != null ? problem : now.equals(to) ? "" : now + " 을(를) " + to + " (으)로 바꿨습니다.", problem != null);
  }

  // ---- 복사 · 콘솔 ----

  private void commitNames() {
    if (nameTable.isEditing()) nameTable.getCellEditor().stopCellEditing();
  }

  private void copy(CodeBox box) {
    commitNames();
    CopyPasteManager.getInstance().setContents(new StringSelection(box.text()));
    setStatus("코드를 복사했습니다.", false);
  }

  private @Nullable DbConfig selected() { return (DbConfig) connection.getSelectedItem(); }

  /** 고른 접속. 없으면 알리고 null. */
  private @Nullable DbConfig requireConnection() {
    DbConfig c = selected();
    if (c == null) setStatus("Oracle 접속이 없습니다. 데이터베이스 창에서 접속을 추가한 뒤 이 창을 다시 여세요.", true);
    return c;
  }

  /** 콘솔에는 SQL 만 넣는다: 코드와 실행해 보기, 에러 예제는 고친 코드, 자바 · 매퍼 예제는 부르는 프로시저. */
  private void toConsole() {
    commitNames();
    DbConfig c = requireConnection();
    if (c == null || shown == null) return;
    String text = shown.sql() ? code.text() + (shown.kind() == Second.CALL ? "\n" + second.text() : "") : second.text();
    ConsoleOpener.open(project, c, text);
    setStatus(c.name + " 콘솔에 넣었습니다." + (shown.sql() ? "" : " Java · 매퍼 코드는 「복사」 로 가져가세요."), false);
  }

  // ---- 실행 ----

  private record Step(PlsqlRun.Part part, PlsqlRun.Stmt stmt) {}

  private void execute() {
    commitNames();
    DbConfig c = requireConnection();
    if (c == null || shown == null) return;
    List<PlsqlRun.Part> parts = PlsqlRun.parts(shown, code.text(), second.text());
    run(c, parts, shown.sql() ? "" : "\nJava · 매퍼 코드는 여기서 실행하지 않습니다.\n부르는 프로시저만 만들었습니다.", null);
  }

  private void createTables() {
    DbConfig c = requireConnection();
    if (c == null) return;
    int ok = Messages.showOkCancelDialog(getContentPanel(), c.name + " 접속의 " + c.effectiveSchema() + " 스키마에 예제 테이블과 데이터를 만듭니다.\n\n"
                                             + String.join(", ", PlsqlNames.tables()) + "\n\n같은 이름의 테이블이 있으면 데이터까지 지우고 다시 만듭니다. 만든 뒤에는 「실행」 할 때마다 처음 데이터로 되돌립니다.",
                                         "예제 테이블 만들기", "만들기", "취소", Messages.getWarningIcon());
    if (ok != Messages.OK) return;
    run(c, List.of(new PlsqlRun.Part("", PlsqlRun.split(PlsqlExamples.setup()), true, false)), "", "예제 테이블을 만들었습니다. 「실행」 할 때마다 처음 데이터로 되돌리고 돌립니다.");
  }

  private void dropTables() {
    DbConfig c = requireConnection();
    if (c == null) return;
    Set<PlsqlRun.Unit> made = CREATED.getOrDefault(c.id, Set.of());
    List<PlsqlRun.Stmt> stmts = new ArrayList<>();
    List<String> labels = new ArrayList<>();
    for (PlsqlRun.Unit u : made) {
      if (u.type().endsWith(" BODY")) continue;
      stmts.add(new PlsqlRun.Stmt(PlsqlRun.dropIfExists(u), 1));
      labels.add(u.label());
    }
    stmts.add(new PlsqlRun.Stmt(PlsqlExamples.drop(), 1));
    int ok = Messages.showOkCancelDialog(getContentPanel(), c.name + " 접속의 " + c.effectiveSchema() + " 스키마에서 예제 테이블을 데이터까지 지웁니다.\n\n"
                                             + String.join(", ", PlsqlNames.tables()) + ", EX_TMP_ 로 시작하는 것"
                                             + (labels.isEmpty() ? "" : "\n\n이 창에서 만든 것도 지웁니다: " + String.join(", ", labels)),
                                         "예제 테이블 지우기", "지우기", "취소", Messages.getWarningIcon());
    if (ok != Messages.OK) return;
    run(c, List.of(new PlsqlRun.Part("", stmts, true, false)), "", DROPPED);
  }

  /** parts 를 차례로 실행해 결과 칸을 채운다. note 는 결과 끝에 붙일 글, okStatus 가 있으면(테이블 만들기 · 지우기) 성공했을 때 결과 대신 상태 줄에만 알린다. */
  private void run(DbConfig c, List<PlsqlRun.Part> parts, String note, @Nullable String okStatus) {
    if (running) {
      setStatus("앞 실행이 끝난 뒤 다시 누르세요. 멈추려면 아래 진행 막대의 취소를 누르세요.", true);
      return;
    }
    List<Step> steps = new ArrayList<>();
    List<String> sqls = new ArrayList<>();
    for (PlsqlRun.Part p : parts) {
      for (PlsqlRun.Stmt s : p.stmts()) {
        steps.add(new Step(p, s));
        sqls.add(s.text());
      }
    }
    if (sqls.isEmpty()) {
      setStatus("실행할 코드가 없습니다.", true);
      return;
    }
    Example target = shown;
    List<String> lines = new ArrayList<>();
    AtomicBoolean failed = new AtomicBoolean();
    AtomicBoolean refused = new AtomicBoolean();
    boolean started = SqlRunner.runScript(project, c, sqls, new SqlRunner.Script() {
      @Override
      public boolean before(Connection conn) throws SQLException {
        PlsqlRun.enableOutput(conn);
        if (okStatus != null) return true;
        if (!confirmReplace(c, conn, steps)) {
          refused.set(true);
          return false;
        }
        prepare(c, conn, steps);
        return true;
      }

      @Override
      public int after(Connection conn, int i, QueryResult r, SQLException error) throws SQLException {
        Step step = steps.get(i);
        if (!step.part().title().isEmpty() && (i == 0 || steps.get(i - 1).part() != step.part())) lines.add(step.part().title());
        boolean ok;
        if (error == null) {
          PlsqlRun.Unit u = PlsqlRun.unit(step.stmt().text());
          if (u != null) CREATED.computeIfAbsent(c.id, k -> ConcurrentHashMap.newKeySet()).add(u);
          List<String> out = PlsqlRun.after(conn, step.stmt(), r.columns(), r.rows(), r.updateCount());
          lines.addAll(out);
          ok = !PlsqlRun.compileFailed(out);
        } else {
          lines.addAll(PlsqlRun.output(conn));
          lines.add(PlsqlRun.error(error));
          ok = false;
        }
        if (ok) return i + 1;
        if (!step.part().fails()) {
          failed.set(true);
          return steps.size();
        }
        int next = i + 1;
        while (next < steps.size() && steps.get(next).part() == step.part()) next++;
        return next;
      }

      @Override
      public void done(String error, boolean undone) {
        running = false;
        if (DROPPED.equals(okStatus) && error == null && !failed.get()) CREATED.remove(c.id);
        if (isDisposed()) return;
        if (refused.get()) {
          setStatus("실행하지 않았습니다.", false);
          return;
        }
        if (error != null) lines.add(error);
        boolean bad = error != null || failed.get();
        if (okStatus != null && !bad) {
          setStatus(okStatus, false);
          return;
        }
        String text = String.join("\n", lines);
        if (bad && text.contains("ORA-00942")) text += SETUP_HINT;
        if (shown == target) {
          resultTitle.setText("결과 (" + c.name + ")");
          result.setText(text.isEmpty() && note.isEmpty() ? "(출력 없음)" : (text + note).strip());
        }
        int pending = DbSessions.get(project).pending(c.id);
        setStatus((bad ? "에러가 났습니다. 오른쪽 결과를 보세요." : "실행했습니다.")
                      + (undone ? " 실행하면서 바뀐 값이 있으면 되돌렸습니다." : "")
                      + (pending > 0 ? " 커밋하지 않은 변경 " + pending + "건이 있습니다. 이 접속의 콘솔에서 「커밋」 이나 「롤백」 을 누르세요." : ""), bad);
      }
    });
    if (!started) return;
    running = true;
    setStatus("실행 중입니다…", false);
  }

  /**
   * 앞 실행이 바꾼 것이 남지 않게 예제 테이블을 처음 데이터로 돌리고 이 창에서 만든 타입을 지운다. 백그라운드에서 불린다.
   * 예제 테이블을 쓰지 않는 코드, 읽기 전용 · 운영 접속, 커밋하지 않은 변경이 있는 접속(DDL 이 커밋해 버린다)에서는 하지 않는다.
   */
  private void prepare(DbConfig c, Connection conn, List<Step> steps) throws SQLException {
    DbConfig now = DbSettings.getInstance().latest(c);
    if (now.readOnly || now.production || DbSessions.get(project).pending(c.id) > 0) return;
    List<PlsqlRun.Stmt> stmts = new ArrayList<>();
    boolean usesTables = false;
    for (Step s : steps) {
      stmts.add(s.stmt());
      usesTables |= s.stmt().text().toUpperCase(Locale.ROOT).contains(PlsqlNames.PREFIX);
    }
    if (usesTables) PlsqlRun.resetTables(conn);
    PlsqlRun.dropTypes(conn, stmts, CREATED.getOrDefault(c.id, Set.of()));
  }

  /** 이 창에서 만들지 않은 프로그램을 덮어쓰게 되면 묻는다. 백그라운드에서 불린다. */
  private boolean confirmReplace(DbConfig c, Connection conn, List<Step> steps) throws SQLException {
    Set<PlsqlRun.Unit> mine = CREATED.getOrDefault(c.id, Set.of());
    Set<String> existing = new LinkedHashSet<>();
    for (Step s : steps) {
      PlsqlRun.Unit u = PlsqlRun.unit(s.stmt().text());
      if (u != null && !mine.contains(u) && PlsqlRun.replacesExisting(conn, u)) existing.add(u.label());
    }
    if (existing.isEmpty()) return true;
    AtomicBoolean yes = new AtomicBoolean();
    ApplicationManager.getApplication().invokeAndWait(() -> {
      if (project.isDisposed() || isDisposed()) return;
      yes.set(Messages.showOkCancelDialog(getContentPanel(), "이미 있는 프로그램을 예제 코드로 덮어씁니다. 원래 소스는 되돌릴 수 없습니다.\n\n" + String.join("\n", existing)
                                              + "\n\n예제로 만든 것이 아니면 「취소」 를 누르고 「이름 바꾸기」 에서 다른 이름을 쓰세요.",
                                          TITLE, "덮어쓰기", "취소", Messages.getWarningIcon()) == Messages.OK);
    });
    return yes.get();
  }

  private void setStatus(String text, boolean error) {
    status.setForeground(error ? UIUtil.getErrorForeground() : UIUtil.getContextHelpForeground());
    status.setText(text.isEmpty() ? " " : text);
  }

  private static Action action(String name, Runnable r) {
    return new AbstractAction(name) {
      @Override
      public void actionPerformed(ActionEvent e) { r.run(); }
    };
  }
}
