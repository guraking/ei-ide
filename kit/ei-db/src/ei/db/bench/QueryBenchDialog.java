package ei.db.bench;

import com.intellij.icons.AllIcons;
import com.intellij.ide.DataManager;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.actionSystem.Separator;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.DumbAwareToggleAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.testFramework.LightVirtualFile;
import com.intellij.ui.ClientProperty;
import com.intellij.ui.ColoredTreeCellRenderer;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.EditorTextField;
import com.intellij.ui.JBColor;
import com.intellij.ui.OnePixelSplitter;
import com.intellij.ui.ScrollPaneFactory;
import com.intellij.ui.SearchTextField;
import com.intellij.ui.SimpleListCellRenderer;
import com.intellij.ui.SimpleTextAttributes;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBTextArea;
import com.intellij.ui.components.JBTextField;
import com.intellij.ui.table.JBTable;
import com.intellij.ui.render.RenderingHelper;
import com.intellij.ui.treeStructure.Tree;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import com.intellij.util.ui.components.BorderLayoutPanel;
import ei.db.DbConfig;
import ei.db.DbKind;
import ei.db.DbSettings;
import ei.db.FileTypes;
import ei.db.Meta;
import ei.db.Notify;
import ei.db.QueryResult;
import ei.db.ai.ide.AiAvailability;
import ei.db.console.ConsoleOpener;
import ei.db.console.ConsoleRun;
import ei.db.console.ExplainPlan;
import ei.db.console.SqlParams;
import ei.db.gen.ErdView;
import ei.db.mybatis.InPasteAction;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.ScrollPaneConstants;
import javax.swing.JScrollPane;
import javax.swing.JTree;
import javax.swing.KeyStroke;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableColumn;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import javax.swing.tree.TreeSelectionModel;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/**
 * 쿼리 작업대. 왼쪽에서 예제를 찾아 누르면 오른쪽에 SQL 이 나오고, 그 옆 「내 이름으로 바꾸기」 에서 테이블 · 칼럼을 고르면 SQL 이 내 것으로 바뀐다.
 * 「실행」 은 앞 PREVIEW_ROWS 건을 아래에 보인다. 나머지 도구는 「SQL 다루기」 단추 하나에 있다.
 * 모달이 아니라 콘솔 · 결과 창을 오가며 쓴다. SQL 은 직접 고쳐도 되고, 고치면 그 안의 이름으로 오른쪽 줄을 다시 만든다.
 * 콘솔에서 SQL 을 들고 열면 그 문장과 쉬운 설명을 보인다. 접속 · JOIN 방식 · 바인드 변수 · 마지막 예제는 기억한다.
 */
public final class QueryBenchDialog extends DialogWrapper {
  private static final double FIRST_SIZE = 0.75;
  private static final String DIMENSION_KEY = "ei.db.QueryBench.3";
  private static final String SQL_FILE_NAME = "쿼리 작업대.sql";
  private static final int PADDING = 8;
  private static final float TREE_SPLIT = 0.28f;
  private static final float NAMES_SPLIT = 0.58f;
  private static final float RESULT_SPLIT = 0.66f;
  private static final int PREVIEW_ROWS = 20;
  private static final int UNDO_LIMIT = 30;
  /** 직접 고친 뒤 이 시간 동안 멈추면 이름 줄을 다시 만든다. */
  private static final int EDIT_DELAY_MS = 400;
  /** 찾은 예제가 이 줄 수를 넘으면 나머지 그룹은 접어 둔다. */
  private static final int EXPAND_ROWS = 300;
  private static final String RUN_KEY = "ctrl ENTER";
  private static final String KEY = "ei.db.bench.";
  private static final String STYLE_KEY = KEY + "joinStyle";
  private static final String BIND_KEY = KEY + "bind";
  private static final String CONFIG_KEY = KEY + "config";
  private static final String EXAMPLE_KEY = KEY + "example";

  private final Project project;
  private final VirtualFile console;
  private final Bench bench;
  private final ComboBox<DbConfig> connection = new ComboBox<>();
  private final SearchTextField search = new SearchTextField(false);
  private final Tree tree = new Tree(new DefaultTreeModel(new DefaultMutableTreeNode()));
  private final ExampleSearch examples = new ExampleSearch();
  private final JBLabel title = new JBLabel();
  private final JBTextArea about = sentence();
  private final EditorTextField sql;
  private final JBTextArea info = sentence();
  private final NamesPanel names;
  private final ToolsPanel tools;
  private final JPanel bottom = new JPanel(new BorderLayout());
  private final DefaultTableModel rows = new DefaultTableModel() {
    @Override
    public boolean isCellEditable(int row, int column) { return false; }
  };
  private final JBTable table = new JBTable(rows);
  private final Timer editTimer = new Timer(EDIT_DELAY_MS, e -> edited());
  private final Deque<String> undo = new ArrayDeque<>();
  private final Action undoAction = action("되돌리기", this::undo);
  private final Action insertAction = action("에디터에 넣기", this::insert);
  private final Action runAction = action("실행", this::run);
  private final Action toolsAction = action("SQL 다루기", this::showTools);
  private JButton toolsButton;
  /** 지금 보이는 예제. 콘솔에서 가져왔거나 새로 만든 SQL 이면 null. */
  private Examples.Example shown;
  /** 창이 채운 SQL. SQL 영역이 이것과 다르면 사람이 고친 것이다. */
  private String generated = "";
  /** 사람이 고쳤거나 도구로 바꾼 SQL 이면 참. 다른 예제를 고를 때 되돌리기에 남긴다. */
  private boolean mine;
  /** 아래 영역에 쉬운 설명이 나와 있으면 참. */
  private boolean explaining;

  /** 작업대를 연다. c · initialSql 은 콘솔에서 열 때 그 접속 · 커서 문장, console 은 「에디터에 넣기」 를 받을 콘솔(없으면 null). */
  public static void open(Project project, @Nullable DbConfig c, @Nullable String initialSql, @Nullable VirtualFile console) {
    if (DbSettings.getInstance().connections().isEmpty()) {
      Notify.info(project, "등록한 DB 접속이 없습니다. 데이터베이스 창에서 접속을 먼저 만드세요.");
      return;
    }
    new QueryBenchDialog(project, c, initialSql, console).show();
  }

  private QueryBenchDialog(Project project, DbConfig c, String initialSql, VirtualFile console) {
    super(project, null, true, IdeModalityType.MODELESS);
    this.project = project;
    this.console = console;
    sql = sqlField(project);
    bench = new Bench(project, this::fill, this::failed);
    bench.onReplace(this::remember);
    names = new NamesPanel(bench, this::renamed);
    tools = new ToolsPanel(bench, sql::getText);
    editTimer.setRepeats(false);
    undoAction.setEnabled(false);
    setTitle("쿼리 작업대");
    getCancelAction().putValue(Action.NAME, "닫기");
    init();
    restore(c);
    fillTree();
    if (initialSql != null && !initialSql.isBlank()) {
      showOwn("콘솔에서 가져온 문장", "오른쪽에서 이름을 바꾸거나 「SQL 다루기」 로 바꿔 보세요.", initialSql.strip());
      explain();
    } else {
      showExample(lastExample());
    }
  }

  @Override
  protected @Nullable String getDimensionServiceKey() { return DIMENSION_KEY; }

  @Override
  public @Nullable JComponent getPreferredFocusedComponent() { return search.getTextEditor(); }

  /** 닫으면 작업대가 보낸 문장(실행 · 건수)을 멈춘다. */
  @Override
  protected void dispose() {
    editTimer.stop();
    bench.close();
    super.dispose();
  }

  @Override
  public Dimension getInitialSize() {
    Dimension screen = Toolkit.getDefaultToolkit().getScreenSize();
    return new Dimension((int) (screen.width * FIRST_SIZE), (int) (screen.height * FIRST_SIZE));
  }

  @Override
  protected Action @NotNull [] createLeftSideActions() {
    return new Action[]{runAction, action("복사", this::copy), toolsAction, undoAction};
  }

  @Override
  protected Action @NotNull [] createActions() { return new Action[]{insertAction, getCancelAction()}; }

  /** 「에디터에 넣기」 는 파란 단추로 보이되 Enter 기본 단추로 두지 않는다(칸에서 Enter 를 쳐도 콘솔에 들어가지 않게). */
  @Override
  protected JButton createJButtonForAction(Action action) {
    JButton b = super.createJButtonForAction(action);
    if (action == insertAction) ToolsPanel.blue(b);
    if (action == runAction) {
      b.setIcon(AllIcons.Actions.Execute);
      b.setToolTipText("앞 " + PREVIEW_ROWS + "건을 아래에 보입니다 (Ctrl+Enter)");
    }
    if (action == toolsAction) {
      b.setIcon(AllIcons.General.ArrowUp);
      b.setHorizontalTextPosition(JButton.LEADING);
      toolsButton = b;
    }
    return b;
  }

  // ---- 화면

  @Override
  protected @NotNull JComponent createCenterPanel() {
    for (DbConfig c : DbSettings.getInstance().connections()) connection.addItem(c);
    connection.setRenderer(SimpleListCellRenderer.create("", c -> c.name + "  (" + c.kind + ")"));
    JButton settings = new JButton("설정", AllIcons.General.GearPlain);
    settings.addActionListener(e -> popup(settingsGroup(), settings));
    JPanel line = new JPanel(new BorderLayout(JBUI.scale(PADDING), 0));
    line.add(connection, BorderLayout.CENTER);
    line.add(settings, BorderLayout.EAST);
    JPanel top = FormBuilder.createFormBuilder().addLabeledComponent("접속", line).getPanel();
    top.setBorder(JBUI.Borders.compound(JBUI.Borders.customLineBottom(JBColor.border()), JBUI.Borders.empty(0, PADDING, PADDING, PADDING)));

    title.setFont(JBFont.h4());
    JPanel head = new JPanel(new BorderLayout());
    head.add(title, BorderLayout.NORTH);
    head.add(about, BorderLayout.CENTER);
    head.setBorder(JBUI.Borders.compound(JBUI.Borders.customLineBottom(JBColor.border()), JBUI.Borders.empty(PADDING)));

    info.setVisible(false);
    info.setBorder(JBUI.Borders.compound(JBUI.Borders.customLineTop(JBColor.border()), JBUI.Borders.empty(PADDING / 2, PADDING)));
    JPanel code = new JPanel(new BorderLayout());
    code.add(sql, BorderLayout.CENTER);
    code.add(info, BorderLayout.SOUTH);

    JPanel links = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.RIGHT, JBUI.scale(PADDING), 0));
    links.add(names.leftLabel());
    if (AiAvailability.usable()) {
      ActionLink ai = new ActionLink("AI 로 맞추기", e -> { AiNames.ask(bench, title.getText(), sql.getText()); });
      ai.setToolTipText("내 테이블을 고르면 AI 가 SQL 의 이름을 내 것으로 바꿉니다(이 PC 의 AI 도우미, 밖으로 안 나감).");
      links.add(ai);
    }
    links.add(new ActionLink("모두 비우기", e -> {
      names.clear();
      renamed();
    }));

    table.getEmptyText().setText("결과가 0건입니다");
    JPanel right = new JPanel(new BorderLayout());
    right.add(head, BorderLayout.NORTH);
    right.add(splitter(true, RESULT_SPLIT, "pick.resultSplit",
        splitter(false, NAMES_SPLIT, "pick.namesSplit",
            column(label("SQL (직접 고쳐도 됩니다)"), null, code),
            column(label("내 이름으로 바꾸기"), links, names.component())),
        bottom), BorderLayout.CENTER);
    resetBottom();

    // 대화창은 내용의 최소 크기를 창 최소 크기로 삼는다. 줄바꿈 글 칸은 좁을 때 높이가 커져 창이 스스로 늘어나므로 0 으로 둔다.
    JPanel root = new JPanel(new BorderLayout()) {
      @Override
      public Dimension getMinimumSize() { return new Dimension(0, 0); }
    };
    root.add(top, BorderLayout.NORTH);
    root.add(splitter(false, TREE_SPLIT, "pick.treeSplit", treePanel(), right), BorderLayout.CENTER);
    // 대화창의 Ctrl+Enter 는 IntelliJ 가 액션 단축키로 넘기지 않아 Swing 키로 받는다
    root.registerKeyboardAction(e -> run(), KeyStroke.getKeyStroke(RUN_KEY), JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);
    connection.addActionListener(e -> connectionChanged());
    sql.addDocumentListener(new com.intellij.openapi.editor.event.DocumentListener() {
      @Override
      public void documentChanged(@NotNull com.intellij.openapi.editor.event.DocumentEvent e) {
        if (sql.getText().equals(generated)) return;
        say("", false);
        editTimer.restart();
      }
    });
    return root;
  }

  private JComponent treePanel() {
    search.getTextEditor().getEmptyText().setText("하고 싶은 것을 쓰세요 (예: 중복, 최신 1건, 월별 합계)");
    search.getTextEditor().putClientProperty(com.intellij.ui.components.TextComponentEmptyText.STATUS_VISIBLE_FUNCTION, (Predicate<JBTextField>) f -> f.getText().isEmpty());
    search.addDocumentListener(new DocumentAdapter() {
      @Override
      protected void textChanged(@NotNull DocumentEvent e) { fillTree(); }
    });
    search.getTextEditor().addKeyListener(new KeyAdapter() {
      @Override
      public void keyPressed(KeyEvent e) {
        boolean down = e.getKeyCode() == KeyEvent.VK_DOWN;
        if (!down && (e.getKeyCode() != KeyEvent.VK_ENTER || e.isControlDown())) return;
        if (down) tree.requestFocusInWindow();
        selectFirst();
        e.consume();
      }
    });
    ClientProperty.put(tree, RenderingHelper.SHRINK_LONG_RENDERER, true);
    tree.setRootVisible(false);
    tree.setShowsRootHandles(true);
    tree.getSelectionModel().setSelectionMode(TreeSelectionModel.SINGLE_TREE_SELECTION);
    tree.getEmptyText().setText("맞는 예제가 없습니다");
    tree.setCellRenderer(new ColoredTreeCellRenderer() {
      @Override
      public void customizeCellRenderer(@NotNull JTree t, Object value, boolean selected, boolean expanded, boolean leaf, int row, boolean focus) {
        DefaultMutableTreeNode n = (DefaultMutableTreeNode) value;
        append(String.valueOf(n.getUserObject()));
        setToolTipText(String.valueOf(n.getUserObject()));
        if (!(n.getUserObject() instanceof Examples.Example)) append("  " + n.getChildCount(), SimpleTextAttributes.GRAYED_ATTRIBUTES);
      }
    });
    tree.addTreeSelectionListener(e -> {
      if (tree.getLastSelectedPathComponent() instanceof DefaultMutableTreeNode n && n.getUserObject() instanceof Examples.Example x && x != shown) showExample(x);
    });
    JPanel find = new JPanel(new BorderLayout());
    find.add(search, BorderLayout.CENTER);
    find.setBorder(JBUI.Borders.customLineBottom(JBColor.border()));
    JPanel p = new JPanel(new BorderLayout());
    p.add(find, BorderLayout.NORTH);
    JScrollPane scroll = ScrollPaneFactory.createScrollPane(tree, true);
    scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
    p.add(scroll, BorderLayout.CENTER);
    return p;
  }

  /** SQL 을 쓰는 에디터 칸. 콘솔과 같은 글꼴 · SQL 색칠이 나온다. */
  static EditorTextField sqlField(Project project) {
    // 문서를 .sql 메모리 파일에 붙여야 TextMate 가 SQL 문법을 고르고 ColumnColors 가 칼럼 색을 입힌다.
    LightVirtualFile file = new LightVirtualFile(SQL_FILE_NAME, FileTypes.byExtension("sql"), "");
    EditorTextField f = new EditorTextField(FileDocumentManager.getInstance().getDocument(file), project, file.getFileType(), false, false);
    f.setFontInheritedFromLAF(false);
    f.addSettingsProvider(e -> {
      e.setVerticalScrollbarVisible(true);
      e.setHorizontalScrollbarVisible(true);
      e.getSettings().setLineNumbersShown(true);
      e.getSettings().setFoldingOutlineShown(false);
      e.getSettings().setAdditionalLinesCount(0);
      e.setBorder(JBUI.Borders.empty());
      e.getContentComponent().setBorder(JBUI.Borders.empty(PADDING / 2));
    });
    f.setBorder(JBUI.Borders.empty());
    return f;
  }

  /** 영역 하나: 머리줄(왼쪽 이름, 오른쪽 east) 아래 선 하나, 그 아래 본문. */
  static JComponent column(JComponent name, @Nullable JComponent east, JComponent body) {
    BorderLayoutPanel head = new BorderLayoutPanel(JBUI.scale(PADDING), 0);
    head.addToCenter(name);
    if (east != null) head.addToRight(east);
    head.setBorder(JBUI.Borders.compound(JBUI.Borders.customLineBottom(JBColor.border()), JBUI.Borders.empty(PADDING / 2, PADDING)));
    return new BorderLayoutPanel().addToTop(head).addToCenter(body);
  }

  static JBLabel label(String text) {
    JBLabel l = new JBLabel(text);
    l.setForeground(UIUtil.getContextHelpForeground());
    return l;
  }

  /** 좁으면 줄을 바꾸는 읽기 전용 문장 칸. */
  static JBTextArea sentence() {
    JBTextArea a = new JBTextArea();
    a.setEditable(false);
    a.setFont(JBFont.label());
    a.setLineWrap(true);
    a.setWrapStyleWord(true);
    a.setOpaque(false);
    a.setBorder(JBUI.Borders.empty(PADDING / 2, 0));
    return a;
  }

  static JBTextArea sentence(String text) {
    JBTextArea a = sentence();
    a.setText(text);
    return a;
  }

  /** 분할 비율은 key 로 기억한다. */
  static OnePixelSplitter splitter(boolean vertical, float proportion, String key, JComponent first, JComponent second) {
    OnePixelSplitter s = new OnePixelSplitter(vertical, proportion);
    s.setSplitterProportionKey(KEY + key);
    s.setHonorComponentsMinimumSize(false);
    s.setFirstComponent(first);
    s.setSecondComponent(second);
    return s;
  }

  // ---- 예제

  private void fillTree() {
    DefaultMutableTreeNode root = new DefaultMutableTreeNode();
    Map<String, DefaultMutableTreeNode> groups = new LinkedHashMap<>();
    for (Examples.Example e : examples.find(search.getText())) {
      DefaultMutableTreeNode g = groups.get(e.group());
      if (g == null) {
        g = new DefaultMutableTreeNode(e.group());
        groups.put(e.group(), g);
        root.add(g);
      }
      g.add(new DefaultMutableTreeNode(e));
    }
    tree.setModel(new DefaultTreeModel(root));
    if (!search.getText().isBlank()) for (int i = 0; i < tree.getRowCount() && i < EXPAND_ROWS; i++) tree.expandRow(i);
  }

  private void selectFirst() {
    DefaultMutableTreeNode root = (DefaultMutableTreeNode) tree.getModel().getRoot();
    if (root.getChildCount() == 0) return;
    TreePath p = new TreePath(root.getFirstLeaf().getPath());
    tree.setSelectionPath(p);
    tree.scrollPathToVisible(p);
  }

  private Examples.Example lastExample() {
    String last = BenchSettings.get(project, EXAMPLE_KEY, "");
    for (Examples.Example e : Examples.ALL) if (last.equals(e.group() + "/" + e.title())) return e;
    return Examples.ALL.get(0);
  }

  private void showExample(Examples.Example e) {
    if (touched() || mine) remember();
    mine = false;
    shown = e;
    BenchSettings.set(project, EXAMPLE_KEY, e.group() + "/" + e.title());
    title.setText(e.title());
    about.setText(e.description());
    List<String> notes = new ArrayList<>();
    String text = e.sql(bench.kind());
    if (bench.style() == QueryBuilder.JoinStyle.OLD) {
      JoinStyleConvert.Result old = JoinStyleConvert.toOldOrSame(text, bench.kind() == DbKind.ORACLE);
      text = old.sql();
      notes.addAll(old.notes());
    }
    names.show(text);
    put(names.apply());
    sql.setCaretPosition(0);
    resetBottom();
    say(String.join("\n", notes), false);
  }

  /** 예제가 아닌 SQL(콘솔에서 가져온 것 · 새로 만든 것)을 놓는다. */
  private void showOwn(String name, String description, String text) {
    remember();
    shown = null;
    tree.clearSelection();
    title.setText(name);
    about.setText(description);
    names.show(text);
    put(names.apply());
    sql.setCaretPosition(0);
    resetBottom();
    say("", false);
  }

  // ---- SQL 영역

  /** 사람이 SQL 을 고쳤고 아직 이름 줄에 반영하지 않았으면 참. */
  private boolean touched() { return !sql.getText().equals(generated); }

  private void put(String text) {
    editTimer.stop();
    generated = text.replace("\r", "");
    if (touched()) sql.setText(generated);
    if (explaining) explain();
  }

  private void edited() {
    if (!touched()) return;
    Set<String> before = tableNames(generated);
    if (!mine) remember(generated);
    generated = sql.getText();
    mine = true;
    leaveExample(before);
    names.edited(generated);
    renamed();
  }

  /** 앞 SQL 의 테이블(before)이 하나도 안 남았으면 더는 그 예제가 아니다. */
  private void leaveExample(Set<String> before) {
    Set<String> after = tableNames(generated);
    if (shown == null || before.isEmpty() || after.isEmpty() || !Collections.disjoint(before, after)) return;
    shown = null;
    tree.clearSelection();
    title.setText("직접 쓴 SQL");
    about.setText("");
  }

  private static Set<String> tableNames(String text) {
    Set<String> r = new HashSet<>();
    for (ExampleNames.Table t : ExampleNames.find(text)) r.add(t.name());
    return r;
  }

  /** 고른 이름이 바뀌었다. 고치던 SQL 이 있으면 그것부터 이름 줄에 반영한 뒤(edited)에 바꾼다. */
  private void renamed() {
    if (!touched()) put(names.apply());
  }

  /** 도구가 만든 SQL 과 알림을 놓는다. 빈 SQL 이 오면 SQL 은 그대로 두고 알림만 바꾼다. */
  private void fill(String text, List<String> lines) {
    if (!text.isEmpty() && !text.equals(sql.getText())) {
      put(text);
      mine = true;
      names.edited(text);
    }
    say(String.join("\n", lines), false);
  }

  /** SQL 아래 알림. 비면 숨긴다. */
  private void say(String text, boolean error) {
    info.setForeground(error ? UIUtil.getErrorForeground() : UIUtil.getContextHelpForeground());
    info.setText(text);
    info.setVisible(!text.isEmpty());
    info.revalidate();
  }

  /** DB 에러는 안 고른 이름(그 때문일 때) · 쉬운 설명 · 고칠 법을 먼저, 원문을 그 아래에 보인다. */
  private void failed(String message) {
    DbErrors.Help help = DbErrors.explain(bench.kind(), 0, null, message, sql.getText());
    String text = help == null ? "읽지 못했습니다: " + message : help.title() + "\n" + help.fix() + "\n" + message;
    say(names.blankIn(message) ? "아직 안 고른 이름이 있습니다. 오른쪽에서 내 테이블 · 칼럼을 먼저 고르세요.\n" + text : text, true);
  }

  /** 지금 문장을 되돌리기에 남긴다(빈 칸 · 같은 문장은 남기지 않는다). */
  private void remember() { remember(sql.getText()); }

  private void remember(String now) {
    if (now.isBlank() || now.equals(undo.peek())) return;
    undo.push(now);
    while (undo.size() > UNDO_LIMIT) undo.removeLast();
    undoAction.setEnabled(true);
  }

  private void undo() {
    String last = undo.poll();
    undoAction.setEnabled(!undo.isEmpty());
    if (last == null) return;
    Set<String> before = tableNames(sql.getText());
    put(last);
    mine = true;
    leaveExample(before);
    names.edited(last);
    say("바꾸기 전 문장으로 되돌렸습니다.", false);
  }

  private void copy() {
    CopyPasteManager.getInstance().setContents(new StringSelection(sql.getText()));
    say("복사했습니다.", false);
  }

  /** 콘솔에서 열었으면 그 콘솔 끝에 붙이고, 아니면 고른 접속의 새 콘솔을 연다. */
  private void insert() {
    String text = sql.getText().strip();
    DbConfig c = bench.config();
    if (text.isEmpty() || c == null) return;
    if (console != null && ConsoleOpener.append(project, console, text)) {
      say("콘솔 끝에 넣었습니다.", false);
      return;
    }
    ConsoleOpener.open(project, c, text);
    say("콘솔을 열고 넣었습니다.", false);
  }

  // ---- 실행

  /** SELECT · WITH 는 앞 PREVIEW_ROWS 건을 아래에 보인다. 바꾸는 문장은 위험 문장 · 운영 확인을 거치는 콘솔 실행으로 넘긴다. */
  private void run() {
    String text = ready();
    if (text == null) return;
    DbConfig c = bench.config();
    if (!ExplainPlan.isQuery(text)) {
      ConsoleRun.runSql(project, c, text);
      return;
    }
    SqlParams.Bound b = ConsoleRun.bind(project, text);
    if (b == null) return;
    say("읽는 중…", false);
    bench.load(() -> bench.run(c, b.sql(), b.binds(), PREVIEW_ROWS), this::showResult);
  }

  private void runInConsole() {
    String text = ready();
    if (text != null) ConsoleRun.runSql(project, bench.config(), text);
  }

  /** 실행할 문장. 비었거나 접속이 없거나 문장이 둘 이상이면 까닭을 알리고 null. */
  private String ready() {
    String text = sql.getText().strip();
    DbConfig c = bench.config();
    if (text.isEmpty() || c == null) return null;
    if (!Bench.manyStatements(text, c.kind)) return text;
    say(Bench.MANY_STATEMENTS, true);
    return null;
  }

  private void showResult(QueryResult r) {
    Object[][] data = new Object[r.rows().size()][];
    for (int i = 0; i < data.length; i++) data[i] = r.rows().get(i).toArray();
    rows.setDataVector(data, r.columns().toArray());
    showBottom(String.format(Locale.ROOT, "결과  앞 %d건%s · %d ms", data.length, r.truncated() ? " (더 있음)" : "", r.millis()),
        ScrollPaneFactory.createScrollPane(table, true));
    fitColumns();
    say("", false);
  }

  /** 칼럼을 머리와 값이 보이는 폭으로 맞춘다. 다 합쳐 창보다 넓으면 옆으로 넘겨 본다. */
  private void fitColumns() {
    int total = 0;
    int limit = bottom.getWidth() / 2;
    for (int i = 0; i < table.getColumnCount(); i++) {
      TableColumn column = table.getColumnModel().getColumn(i);
      int width = table.getTableHeader().getDefaultRenderer()
          .getTableCellRendererComponent(table, column.getHeaderValue(), false, false, -1, i).getPreferredSize().width;
      for (int row = 0; row < table.getRowCount(); row++) {
        width = Math.max(width, table.prepareRenderer(table.getCellRenderer(row, i), row, i).getPreferredSize().width);
      }
      width = Math.min(width + JBUI.scale(PADDING), limit);
      column.setPreferredWidth(width);
      total += width;
    }
    table.setAutoResizeMode(total > bottom.getWidth() ? JBTable.AUTO_RESIZE_OFF : JBTable.AUTO_RESIZE_SUBSEQUENT_COLUMNS);
  }

  /** SQL 이 다른 것으로 바뀌면 앞 SQL 의 결과는 치우고, 설명을 보던 중이면 새 SQL 의 설명을 보인다. */
  private void resetBottom() {
    if (explaining) return; // put 이 새 SQL 의 설명으로 바꿔 둔다
    JBLabel hint = label("「실행」 을 누르면 앞 " + PREVIEW_ROWS + "건이 여기에 나옵니다");
    hint.setHorizontalAlignment(JBLabel.CENTER);
    bottom.removeAll();
    bottom.add(hint, BorderLayout.CENTER);
    bottom.revalidate();
    bottom.repaint();
  }

  private void showBottom(String name, JComponent body) {
    explaining = false;
    bottom.removeAll();
    bottom.add(column(label(name), null, body), BorderLayout.CENTER);
    bottom.revalidate();
    bottom.repaint();
  }

  // ---- SQL 다루기

  private void showTools() {
    DefaultActionGroup g = new DefaultActionGroup();
    g.add(Separator.create("살펴보기"));
    g.add(item("쉬운 말로 설명", this::explain));
    g.add(item("건수 보기", this::count));
    g.add(item("조인 그림", this::diagram));
    g.add(item("콘솔에서 전체 실행", this::runInConsole));
    g.add(Separator.create("바꾸기"));
    g.add(item("엑셀에서 복사한 값으로 IN 넣기", this::pasteIn));
    g.add(item("SELECT → UPDATE · DELETE", () -> showBottom("SELECT → UPDATE · DELETE", tools.dmlTab())));
    g.add(item("WITH 단계마다 실행", () -> showBottom("WITH 단계마다 실행", tools.cteTab())));
    g.add(item("표준 JOIN ON 으로", () -> convert(() -> {
      JoinStyleConvert.Result r = JoinStyleConvert.toAnsi(sql.getText());
      return new DialectConvert.Result(r.sql(), r.notes());
    })));
    g.add(item("옛 방식 조인 (+) 으로", () -> convert(() -> {
      JoinStyleConvert.Result r = JoinStyleConvert.toOld(sql.getText());
      return new DialectConvert.Result(r.sql(), r.notes());
    })));
    g.add(item("Oracle → PostgreSQL 문법으로", () -> convert(() -> DialectConvert.convert(sql.getText(), DbKind.ORACLE, DbKind.POSTGRES))));
    g.add(item("PostgreSQL → Oracle 문법으로", () -> convert(() -> DialectConvert.convert(sql.getText(), DbKind.POSTGRES, DbKind.ORACLE))));
    g.add(Separator.create("새로 만들기"));
    g.add(item("하고 싶은 일로 만들기…", () -> build(false)));
    g.add(item("테이블 골라 처음부터 만들기…", () -> build(true)));
    popup(g, toolsButton);
  }

  private interface Convert { DialectConvert.Result run(); }

  private void convert(Convert c) {
    if (sql.getText().isBlank()) return;
    try {
      DialectConvert.Result r = c.run();
      bench.replace(r.sql(), r.notes().isEmpty() && r.sql().strip().equals(sql.getText().strip()) ? List.of("바꿀 곳이 없었습니다.") : r.notes());
    } catch (IllegalArgumentException e) {
      say(e.getMessage(), true);
    }
  }

  private void explain() {
    JBTextArea text = sentence(sql.getText().isBlank() ? "SQL 이 비어 있습니다." : SqlExplain.text(sql.getText()));
    text.setBorder(JBUI.Borders.empty(PADDING));
    text.setCaretPosition(0);
    showBottom("쉬운 말로 설명", ScrollPaneFactory.createScrollPane(text, true));
    explaining = true;
  }

  private void count() {
    if (sql.getText().isBlank()) return;
    bench.count(sql.getText(), t -> say("건수: " + t, false));
  }

  /** 복사해 둔 값을 커서 앞 칼럼의 IN 조건으로 넣는다. */
  private void pasteIn() {
    String pasted = CopyPasteManager.getInstance().getContents(DataFlavor.stringFlavor);
    String text = sql.getText();
    try {
      InPaste.Edit in = InPaste.edit(text, Math.min(text.length(), sql.getCaretModel().getOffset()), pasted == null ? "" : pasted, bench.kind(), false);
      bench.replace(text.substring(0, in.start()) + in.text() + text.substring(in.end()), List.of(InPasteAction.message(in)));
    } catch (IllegalArgumentException e) {
      say(e.getMessage(), true);
    }
  }

  private void build(boolean byTable) {
    BuildDialog d = new BuildDialog(project, getRootPane(), bench, byTable);
    if (d.showAndGet()) showOwn("새로 만든 SQL", "「실행」 으로 확인한 뒤 「에디터에 넣기」 를 누르세요.", d.sql());
  }

  /** SQL 칸의 FROM 표와 연결 조건을 ERD 창에 그린다. 연결이 없는 표는 빨간 테두리. */
  private void diagram() {
    DbConfig c = bench.config();
    String text = sql.getText();
    if (c == null || text.isBlank()) return;
    SqlLint.Graph g;
    try {
      g = SqlLint.graph(text);
    } catch (RuntimeException e) {
      say("FROM 을 읽지 못했습니다.", true);
      return;
    }
    Map<String, String> tableOf = new HashMap<>();
    Set<String> tables = new LinkedHashSet<>();
    for (SqlParts.Source s : g.sources()) {
      if (s.subquery()) continue;
      String name = metaName(c.kind, s.name());
      tableOf.put(s.ref().toUpperCase(Locale.ROOT), name);
      tables.add(name);
    }
    if (tables.isEmpty()) {
      say("FROM 에 테이블이 없습니다.", true);
      return;
    }
    List<Meta.ForeignKey> links = new ArrayList<>();
    for (SqlLint.Link l : g.links()) {
      String left = tableOf.get(l.leftRef().toUpperCase(Locale.ROOT));
      String right = tableOf.get(l.rightRef().toUpperCase(Locale.ROOT));
      if (left == null || right == null || l.leftColumn().isEmpty()) continue;
      links.add(new Meta.ForeignKey("조인", right, metaName(c.kind, l.rightColumn()), left, metaName(c.kind, l.leftColumn())));
    }
    Set<String> unlinked = new java.util.HashSet<>();
    for (String ref : SqlLint.unlinked(g)) {
      String name = tableOf.get(ref.toUpperCase(Locale.ROOT));
      if (name != null) unlinked.add(name.toUpperCase(Locale.ROOT));
    }
    ErdView.openQuery(project, c, bench.schema(), new ArrayList<>(tables), links, unlinked);
    say(unlinked.isEmpty() ? "ERD 창에 그렸습니다." : "조인 조건이 없는 테이블(빨간 테두리): " + String.join(", ", unlinked), !unlinked.isEmpty());
  }

  /** 쿼리 속 이름 → 메타 이름. 따옴표로 감싼 이름은 그대로, 아니면 Oracle 대문자 · 그 밖은 소문자(DB 가 접어 두는 꼴). */
  private static String metaName(DbKind kind, String name) {
    String n = SqlParts.simpleName(name);
    if (n.startsWith("\"") && n.endsWith("\"") && n.length() > 1) return n.substring(1, n.length() - 1);
    return kind == DbKind.ORACLE ? n.toUpperCase(Locale.ROOT) : n.toLowerCase(Locale.ROOT);
  }

  // ---- 접속 · 설정

  /** 기억한 선택을 되살린다. 콘솔에서 열었으면 그 접속을 먼저 고른다. */
  private void restore(DbConfig preferred) {
    for (QueryBuilder.JoinStyle s : QueryBuilder.JoinStyle.values()) if (s.name().equals(BenchSettings.get(project, STYLE_KEY, ""))) bench.setStyle(s);
    for (QueryBuilder.Bind b : QueryBuilder.Bind.values()) if (b.name().equals(BenchSettings.get(project, BIND_KEY, ""))) bench.setBind(b);
    DbConfig pick = preferred != null ? preferred : DbSettings.getInstance().find(BenchSettings.get(project, CONFIG_KEY, ""));
    for (int i = 0; pick != null && i < connection.getItemCount(); i++) {
      if (connection.getItemAt(i).id.equals(pick.id)) connection.setSelectedIndex(i);
    }
    connectionChanged();
  }

  private void connectionChanged() {
    DbConfig c = (DbConfig) connection.getSelectedItem();
    if (c == null || c == bench.config()) return;
    BenchSettings.set(project, CONFIG_KEY, c.id);
    bench.setConfig(c);
    say("", false);
    names.connectionChanged();
    refreshExample();
  }

  /** DB · JOIN 방식이 바뀌면 예제를 그 모양으로 다시 보인다. 직접 고친 SQL 은 그대로 둔다. */
  private void refreshExample() {
    if (shown != null && !touched() && !mine) showExample(shown);
    else names.edited(sql.getText());
  }

  private DefaultActionGroup settingsGroup() {
    DefaultActionGroup g = new DefaultActionGroup();
    g.add(Separator.create("JOIN 방식"));
    g.add(choice("옛 방식 (+)", () -> bench.style() == QueryBuilder.JoinStyle.OLD, () -> style(QueryBuilder.JoinStyle.OLD)));
    g.add(choice("표준 JOIN ON", () -> bench.style() == QueryBuilder.JoinStyle.ANSI, () -> style(QueryBuilder.JoinStyle.ANSI)));
    g.add(Separator.create("새로 만들 때 바인드 변수"));
    g.add(choice(":이름", () -> bench.bind() == QueryBuilder.Bind.COLON, () -> bind(QueryBuilder.Bind.COLON)));
    g.add(choice("#{이름}  (MyBatis)", () -> bench.bind() == QueryBuilder.Bind.MYBATIS, () -> bind(QueryBuilder.Bind.MYBATIS)));
    g.add(choice("값 그대로", () -> bench.bind() == QueryBuilder.Bind.VALUE, () -> bind(QueryBuilder.Bind.VALUE)));
    g.add(Separator.create("콘솔"));
    g.add(choice("실행할 때마다 쿼리 점검", () -> LintGate.enabled(project), () -> LintGate.setEnabled(project, !LintGate.enabled(project))));
    return g;
  }

  private void style(QueryBuilder.JoinStyle s) {
    BenchSettings.set(project, STYLE_KEY, s.name());
    bench.setStyle(s);
    refreshExample();
  }

  private void bind(QueryBuilder.Bind b) {
    BenchSettings.set(project, BIND_KEY, b.name());
    bench.setBind(b);
  }

  // ---- 조각

  private void popup(DefaultActionGroup g, JComponent at) {
    JBPopupFactory.getInstance()
        .createActionGroupPopup(null, g, DataManager.getInstance().getDataContext(at), JBPopupFactory.ActionSelectionAid.SPEEDSEARCH, true)
        .showUnderneathOf(at);
  }

  private static AnAction item(String text, Runnable r) {
    return new DumbAwareAction(text) {
      @Override
      public void actionPerformed(@NotNull AnActionEvent e) { r.run(); }
    };
  }

  private static AnAction choice(String text, BooleanSupplier on, Runnable r) {
    return new DumbAwareToggleAction(text) {
      @Override
      public @NotNull ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.EDT; }
      @Override
      public boolean isSelected(@NotNull AnActionEvent e) { return on.getAsBoolean(); }
      @Override
      public void setSelected(@NotNull AnActionEvent e, boolean state) { r.run(); }
    };
  }

  private static Action action(String name, Runnable r) {
    return new AbstractAction(name) {
      @Override
      public void actionPerformed(ActionEvent e) { r.run(); }
    };
  }
}
