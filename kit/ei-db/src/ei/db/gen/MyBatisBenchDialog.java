package ei.db.gen;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.editor.event.DocumentEvent;
import com.intellij.openapi.editor.event.DocumentListener;
import com.intellij.openapi.editor.ex.EditorEx;
import com.intellij.openapi.editor.highlighter.EditorHighlighterFactory;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.util.Disposer;
import com.intellij.testFramework.LightVirtualFile;
import com.intellij.ui.ColoredTreeCellRenderer;
import com.intellij.ui.JBSplitter;
import com.intellij.ui.ScrollPaneFactory;
import com.intellij.ui.SimpleListCellRenderer;
import com.intellij.ui.SimpleTextAttributes;
import com.intellij.ui.TreeSpeedSearch;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBTabbedPane;
import com.intellij.ui.table.JBTable;
import com.intellij.ui.treeStructure.Tree;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.WrapLayout;
import ei.db.DbConfig;
import ei.db.DbKind;
import ei.db.DbSettings;
import ei.db.SqlRunner;
import ei.db.console.BackupSql;
import ei.db.mybatis.DynamicSql;
import ei.db.mybatis.MapperBenchImport;
import ei.db.mybatis.MapperDoc;
import ei.db.mybatis.SqlValues;
import ei.db.mybench.BenchExamples;
import ei.db.mybench.BenchRun;
import ei.db.mybench.BenchValues;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JTree;
import javax.swing.table.DefaultTableModel;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * 「MyBatis 작업대」: 매퍼 XML 문장과 파라미터 값으로 실제로 나갈 SQL 을 바로 보여 준다(풀기는 BenchRun · DynamicSql).
 * 왼쪽 예제 트리, 가운데 XML · 케이스 단추 · 파라미터 테이블, 오른쪽 실제 SQL · 탄 조건 · ? SQL 과 바인드. 매퍼에서 열면 커서 문장을 가져온다.
 */
public final class MyBatisBenchDialog extends DialogWrapper {
  private static final double FIRST_SIZE = 0.8;
  private static final String DIMENSION_KEY = "ei.db.MyBatisBench";
  private static final String KEY = "ei.db.mybench.";
  private static final String DB_KEY = KEY + "db";
  private static final float TREE_SPLIT = 0.24f;
  private static final float CENTER_SPLIT = 0.5f;
  private static final float XML_SPLIT = 0.6f;
  private static final float SQL_SPLIT = 0.6f;
  private static final String COPY_XML = "XML 복사";
  private static final int VALUE_COLUMN = 1;
  /** DB 콤보: 표시 이름 → _databaseId · 값을 넣을 때의 리터럴 규칙. */
  private record Db(String label, String id, DbKind kind) {
    @Override public String toString() { return label; }
  }
  private static final List<Db> DBS = List.of(new Db("Oracle", DynamicSql.ORACLE_ID, DbKind.ORACLE),
                                              new Db("PostgreSQL", DynamicSql.POSTGRESQL_ID, DbKind.POSTGRES),
                                              new Db("MySQL", DynamicSql.MYSQL_ID, DbKind.MYSQL));

  private final Project project;
  private final List<BenchExamples.Example> examples = BenchExamples.load();
  private final ComboBox<Db> db = new ComboBox<>(DBS.toArray(new Db[0]));
  private final ComboBox<DbConfig> connection = new ComboBox<>();
  private final Tree tree = new Tree();
  private final Document xmlDoc = EditorFactory.getInstance().createDocument("");
  private final Editor xmlEditor;
  private final JPanel cases = new JPanel(new WrapLayout(FlowLayout.LEFT, JBUI.scale(6), JBUI.scale(4)));
  private final JBLabel exampleDesc = new JBLabel();
  private final DefaultTableModel params = new DefaultTableModel(new Object[]{"파라미터", "값", "타입"}, 0) {
    @Override
    public boolean isCellEditable(int row, int column) { return column == VALUE_COLUMN; }
  };
  private final DefaultTableModel steps = new DefaultTableModel(new Object[]{"태그", "조건 · 컬렉션", "결과"}, 0) {
    @Override
    public boolean isCellEditable(int row, int column) { return false; }
  };
  private final JBLabel summary = new JBLabel();
  private final JBLabel treeTitle = new JBLabel();
  private JBTable paramTable;
  private final JBLabel status = new JBLabel();
  private Preview sql;
  private Preview binds;

  /** 매퍼에서 가져온 문장이면 그 매퍼 · 다른 매퍼 문서와 String 파라미터. 예제를 고르면 비운다. */
  private Map<String, MapperDoc> mappers = Map.of();
  private Set<String> textParams = Set.of();
  private BenchRun.Run run;
  /** 화면에 보이는 파라미터 값(이름 → 입력 문자열). XML 이 바뀌어도 같은 이름 값은 남긴다. */
  private final Map<String, String> values = new LinkedHashMap<>();
  /** 테이블 · 문서를 코드로 바꾸는 동안 다시 풀지 않는다. */
  private boolean filling;

  /** imported 가 있으면 그 문장으로, 없으면 첫 예제로 연다. */
  public static void open(Project project, @Nullable MapperBenchImport.Imported imported) {
    new MyBatisBenchDialog(project, imported).show();
  }

  private MyBatisBenchDialog(Project project, @Nullable MapperBenchImport.Imported imported) {
    super(project, null, true, IdeModalityType.MODELESS);
    this.project = project;
    xmlEditor = EditorFactory.getInstance().createEditor(xmlDoc, project);
    if (xmlEditor instanceof EditorEx ex) {
      ex.setHighlighter(EditorHighlighterFactory.getInstance().createEditorHighlighter(project, new LightVirtualFile("a.xml", "")));
    }
    xmlEditor.getSettings().setLineNumbersShown(true);
    xmlEditor.getSettings().setFoldingOutlineShown(false);
    xmlEditor.getSettings().setAdditionalLinesCount(0);
    Disposer.register(getDisposable(), () -> EditorFactory.getInstance().releaseEditor(xmlEditor));
    setTitle(imported == null ? "MyBatis 작업대" : "MyBatis 작업대 · " + imported.label());
    setModal(false);
    getCancelAction().putValue(Action.NAME, "닫기");
    init();
    String saved = com.intellij.ide.util.PropertiesComponent.getInstance().getValue(DB_KEY, DynamicSql.ORACLE_ID);
    for (Db d : DBS) {
      if (d.id().equals(saved)) db.setSelectedItem(d);
    }
    fillTree();
    if (imported != null) {
      mappers = imported.mappers();
      textParams = imported.textParams();
      setXml(imported.xml());
      exampleDesc.setText("매퍼에서 가져온 문장입니다. 파라미터 값을 넣으면 나갈 SQL 이 바로 바뀝니다.");
    } else {
      selectFirstExample();
    }
    refresh();
  }

  @Override
  protected @Nullable String getDimensionServiceKey() { return DIMENSION_KEY; }

  @Override
  public Dimension getInitialSize() { return Ui.firstSize(FIRST_SIZE, FIRST_SIZE); }

  @Override
  protected Action @NotNull [] createLeftSideActions() {
    return new Action[]{action(COPY_XML, this::copyXml), action("SQL 복사", this::copySql), action("실행", this::execute)};
  }

  @Override
  protected Action @NotNull [] createActions() { return new Action[]{getCancelAction()}; }

  @Override
  protected JButton createJButtonForAction(Action action) {
    JButton b = super.createJButtonForAction(action);
    if (COPY_XML.equals(action.getValue(Action.NAME))) b.putClientProperty(com.intellij.ide.ui.laf.darcula.ui.DarculaButtonUI.DEFAULT_STYLE_KEY, true);
    return b;
  }

  @Override
  protected @NotNull JComponent createCenterPanel() {
    Disposable parent = getDisposable();
    sql = new Preview(project, "sql", parent);
    binds = new Preview(project, "sql", parent);

    connection.addItem(null);
    for (DbConfig c : DbSettings.getInstance().connections()) connection.addItem(c);
    connection.setRenderer(SimpleListCellRenderer.create("", c -> c == null ? "(실행할 때 고름)" : c.name + "  (" + c.kind.label + ")"));
    connection.addActionListener(e -> {
      DbConfig c = (DbConfig) connection.getSelectedItem();
      if (c == null) return;
      for (Db d : DBS) {
        if (d.kind() == c.kind) db.setSelectedItem(d);
      }
    });
    db.addActionListener(e -> {
      com.intellij.ide.util.PropertiesComponent.getInstance().setValue(DB_KEY, selectedDb().id());
      fillTree();
      refresh();
    });
    JPanel top = FormBuilder.createFormBuilder()
        .addLabeledComponent("DB (_databaseId)", db)
        .addLabeledComponent("실행할 접속", connection)
        .getPanel();
    top.setBorder(JBUI.Borders.emptyBottom(6));

    // 왼쪽: 예제 트리
    tree.setRootVisible(false);
    tree.setShowsRootHandles(true);
    tree.getEmptyText().setText("이 DB 에서 보일 예제가 없습니다");
    tree.setCellRenderer(new ColoredTreeCellRenderer() {
      @Override
      public void customizeCellRenderer(@NotNull JTree t, Object value, boolean selected, boolean expanded, boolean leaf, int row, boolean focus) {
        Object o = value instanceof DefaultMutableTreeNode n ? n.getUserObject() : value;
        if (o instanceof BenchExamples.Example e) {
          append(e.title());
        } else if (o != null) {
          append(String.valueOf(o), SimpleTextAttributes.REGULAR_BOLD_ATTRIBUTES);
        }
      }
    });
    tree.addTreeSelectionListener(e -> {
      BenchExamples.Example ex = selectedExample();
      if (ex != null && !filling) pick(ex);
    });
    TreeSpeedSearch.installOn(tree, true, path -> {
      Object o = ((DefaultMutableTreeNode) path.getLastPathComponent()).getUserObject();
      return o instanceof BenchExamples.Example e ? e.group() + " " + e.title() + " " + e.desc() : String.valueOf(o);
    });

    // 가운데: XML · 케이스 · 파라미터
    xmlDoc.addDocumentListener(new DocumentListener() {
      @Override
      public void documentChanged(@NotNull DocumentEvent event) {
        if (!filling) refresh();
      }
    }, parent);
    xmlEditor.getCaretModel().addCaretListener(new com.intellij.openapi.editor.event.CaretListener() {
      @Override
      public void caretPositionChanged(@NotNull com.intellij.openapi.editor.event.CaretEvent event) {
        if (!filling) refresh();
      }
    }, parent);
    paramTable = new JBTable(params);
    paramTable.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
    paramTable.setSurrendersFocusOnKeystroke(true);
    paramTable.getEmptyText().setText("이 문장에는 파라미터가 없습니다");
    Ui.rememberColumns(paramTable, "mybench.params");
    params.addTableModelListener(e -> {
      if (filling || e.getColumn() != VALUE_COLUMN) return;
      for (int r = 0; r < params.getRowCount(); r++) values.put((String) params.getValueAt(r, 0), String.valueOf(params.getValueAt(r, VALUE_COLUMN)));
      refresh();
    });
    exampleDesc.setAllowAutoWrapping(true);
    JBLabel hint = new JBLabel("값: 빈칸 = null · '' = 빈 문자열 · A,B,C 또는 [1, 2] = 리스트 · [] = 빈 리스트 · [{itemCd: A, qty: 1}] = 객체 리스트 · 2026-01-31 = 날짜");
    hint.setForeground(Ui.muted());
    hint.setAllowAutoWrapping(true);
    JPanel caseHead = new JPanel(new BorderLayout());
    caseHead.add(exampleDesc, BorderLayout.NORTH);
    caseHead.add(cases, BorderLayout.CENTER);
    caseHead.add(hint, BorderLayout.SOUTH);
    caseHead.setBorder(JBUI.Borders.empty(6, 2, 4, 2));
    JPanel paramPanel = new JPanel(new BorderLayout());
    paramPanel.add(caseHead, BorderLayout.NORTH);
    paramPanel.add(ScrollPaneFactory.createScrollPane(paramTable), BorderLayout.CENTER);
    JComponent center = vertical("mybench.xml", XML_SPLIT, xmlEditor.getComponent(), paramPanel);

    // 오른쪽: 실제 SQL · 탄 조건 · ? SQL 과 바인드
    summary.setAllowAutoWrapping(true);
    JPanel sqlPanel = new JPanel(new BorderLayout());
    JBLabel sqlTitle = new JBLabel("실제로 나가는 SQL (값을 넣은 것)");
    sqlTitle.setBorder(JBUI.Borders.empty(0, 2, 4, 2));
    JPanel sqlHead = new JPanel(new BorderLayout());
    sqlHead.add(sqlTitle, BorderLayout.NORTH);
    sqlHead.add(summary, BorderLayout.SOUTH);
    sqlHead.setBorder(JBUI.Borders.emptyBottom(4));
    sqlPanel.add(sqlHead, BorderLayout.NORTH);
    sqlPanel.add(sql.component(), BorderLayout.CENTER);
    JBTable stepTable = new JBTable(steps);
    stepTable.getEmptyText().setText("if · choose · foreach · bind 가 없습니다");
    Ui.rememberColumns(stepTable, "mybench.steps");
    JBTabbedPane tabs = new JBTabbedPane();
    tabs.setTabComponentInsets(JBUI.emptyInsets());
    tabs.addTab("탄 조건", ScrollPaneFactory.createScrollPane(stepTable, true));
    tabs.addTab("? SQL · 바인드", binds.component());
    JComponent right = vertical("mybench.sql", SQL_SPLIT, sqlPanel, tabs);

    JComponent work = Ui.split("mybench.center", CENTER_SPLIT, padded(center, JBUI.Borders.emptyRight(8)), padded(right, JBUI.Borders.emptyLeft(8)));
    JPanel left = new JPanel(new BorderLayout());
    treeTitle.setBorder(JBUI.Borders.empty(0, 2, 4, 2));
    left.add(treeTitle, BorderLayout.NORTH);
    left.add(ScrollPaneFactory.createScrollPane(tree), BorderLayout.CENTER);
    JPanel root = new JPanel(new BorderLayout());
    root.add(top, BorderLayout.NORTH);
    root.add(Ui.split("mybench.tree", TREE_SPLIT, padded(left, JBUI.Borders.emptyRight(8)), padded(work, JBUI.Borders.emptyLeft(8))), BorderLayout.CENTER);
    status.setAllowAutoWrapping(true);
    status.setBorder(JBUI.Borders.emptyTop(6));
    root.add(status, BorderLayout.SOUTH);
    return root;
  }

  private Db selectedDb() {
    Db d = (Db) db.getSelectedItem();
    return d == null ? DBS.get(0) : d;
  }

  /** 지금 DB 에서 보일 예제로 트리를 다시 만든다. 고른 예제가 남아 있으면 다시 고른다. */
  private void fillTree() {
    BenchExamples.Example keep = selectedExample();
    DefaultMutableTreeNode root = new DefaultMutableTreeNode();
    DefaultMutableTreeNode group = null;
    DefaultMutableTreeNode keepNode = null;
    int count = 0;
    for (BenchExamples.Example e : examples) {
      if (!e.shows(selectedDb().id())) continue;
      if (group == null || !group.getUserObject().equals(e.group())) {
        group = new DefaultMutableTreeNode(e.group());
        root.add(group);
      }
      DefaultMutableTreeNode leaf = new DefaultMutableTreeNode(e);
      group.add(leaf);
      if (e == keep) keepNode = leaf;
      count++;
    }
    filling = true;
    try {
      tree.setModel(new DefaultTreeModel(root));
      if (keepNode != null) {
        TreePath p = new TreePath(keepNode.getPath());
        tree.setSelectionPath(p);
        tree.scrollPathToVisible(p);
      }
    } finally {
      filling = false;
    }
    treeTitle.setText("예제 " + count + "개 · " + selectedDb().label() + " (찾기: 트리에서 바로 입력)");
  }

  private void selectFirstExample() {
    DefaultMutableTreeNode root = (DefaultMutableTreeNode) tree.getModel().getRoot();
    if (root.getChildCount() > 0 && root.getChildAt(0).getChildCount() > 0) {
      tree.setSelectionPath(new TreePath(((DefaultMutableTreeNode) root.getChildAt(0).getChildAt(0)).getPath()));
    }
  }

  private @Nullable BenchExamples.Example selectedExample() {
    TreePath p = tree.getSelectionPath();
    Object o = p == null ? null : ((DefaultMutableTreeNode) p.getLastPathComponent()).getUserObject();
    return o instanceof BenchExamples.Example e ? e : null;
  }

  /** 예제를 고르면 XML 을 넣고 첫 케이스 값을 넣는다. 매퍼에서 가져온 문장 정보는 버린다. */
  private void pick(BenchExamples.Example e) {
    mappers = Map.of();
    textParams = Set.of();
    setXml(e.xml());
    exampleDesc.setText(e.desc());
    cases.removeAll();
    for (BenchExamples.Case c : e.cases()) {
      JButton b = new JButton(c.name());
      b.setToolTipText(caseTip(c));
      b.addActionListener(ev -> applyCase(c));
      cases.add(b);
    }
    cases.revalidate();
    cases.repaint();
    applyCase(e.cases().get(0));
  }

  private static String caseTip(BenchExamples.Case c) {
    if (c.values().isEmpty()) return "모든 파라미터 빈 값(null)";
    List<String> parts = new ArrayList<>();
    for (Map.Entry<String, String> v : c.values().entrySet()) parts.add(v.getKey() + " = " + v.getValue());
    return String.join("\n", parts);
  }

  /** 케이스에 없는 파라미터는 비운다. */
  private void applyCase(BenchExamples.Case c) {
    // 편집 중인 셀이 끝날 때 옛 값으로 덮지 않게 먼저 편집을 버린다.
    if (paramTable != null && paramTable.isEditing()) paramTable.getCellEditor().cancelCellEditing();
    values.clear();
    values.putAll(c.values());
    refresh();
  }

  private void setXml(String text) {
    filling = true;
    try {
      com.intellij.openapi.application.ApplicationManager.getApplication().runWriteAction(() -> xmlDoc.setText(text.replace("\r", "")));
      xmlEditor.getCaretModel().moveToOffset(0);
    } finally {
      filling = false;
    }
  }

  /** XML · 값 · DB 로 다시 풀어 오른쪽을 채운다. 테이블은 값을 남긴 채 파라미터 이름에 맞춘다. */
  private void refresh() {
    if (sql == null) return;
    Db d = selectedDb();
    Function<String, MapperDoc> lookup = mappers::get;
    BenchRun.Run shape;
    try {
      shape = BenchRun.run(xmlDoc.getText(), xmlEditor.getCaretModel().getOffset(), Map.of(), d.id(), lookup);
    } catch (IllegalArgumentException ex) {
      run = null;
      fillParams(List.of());
      sql.setText("");
      binds.setText("");
      steps.setRowCount(0);
      summary.setText("");
      status.setText(ex.getMessage());
      return;
    }
    Map<String, String> texts = new LinkedHashMap<>();
    for (String n : shape.names()) texts.put(n, values.getOrDefault(n, ""));
    List<String> errors = new ArrayList<>();
    Map<String, Object> parsed = BenchRun.values(texts, shape.lists(), textParams, errors);
    run = BenchRun.run(xmlDoc.getText(), xmlEditor.getCaretModel().getOffset(), parsed, d.id(), lookup);
    fillParams(shape.names(), parsed, errors);
    sql.setText(run.inlined(d.kind()));
    StringBuilder b = new StringBuilder(run.result().sql);
    b.append("\n\n-- 바인드 값 (? 차례)");
    for (int k = 0; k < run.result().binds.size(); k++) {
      Object v = run.result().binds.get(k);
      b.append("\n-- ").append(k + 1).append(". ").append(SqlValues.literal(v, d.kind())).append("  (").append(BenchValues.typeLabel(v)).append(')');
    }
    binds.setText(b.toString());
    steps.setRowCount(0);
    for (DynamicSql.Step s : run.result().steps) steps.addRow(new Object[]{"<" + s.tag() + ">", s.expr(), s.detail()});
    String sum = run.statementTag() + " · " + run.statementId() + " · 바인드 " + run.result().binds.size() + "개";
    String tags = run.result().summary();
    summary.setText(tags.isEmpty() ? sum : sum + " · " + tags);
    List<String> notes = new ArrayList<>(errors);
    notes.addAll(run.warnings());
    status.setText(notes.isEmpty() ? " " : "<html>" + String.join("<br>", escape(notes)) + "</html>");
  }

  private void fillParams(List<String> names) { fillParams(names, Map.of(), List.of()); }

  private void fillParams(List<String> names, Map<String, Object> parsed, List<String> errors) {
    filling = true;
    try {
      if (params.getRowCount() != names.size()) params.setRowCount(names.size());
      for (int r = 0; r < names.size(); r++) {
        String n = names.get(r);
        boolean bad = false;
        for (String err : errors) bad |= err.startsWith(n + ": ");
        setCell(r, 0, n);
        setCell(r, VALUE_COLUMN, values.getOrDefault(n, ""));
        setCell(r, 2, bad ? "값 오류" : BenchValues.typeLabel(parsed.get(n)));
      }
    } finally {
      filling = false;
    }
  }

  private void setCell(int r, int c, Object v) {
    if (!v.equals(params.getValueAt(r, c))) params.setValueAt(v, r, c);
  }

  private static List<String> escape(List<String> lines) {
    List<String> out = new ArrayList<>();
    for (String l : lines) out.add(l.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"));
    return out;
  }

  private void copyXml() {
    CopyPasteManager.getInstance().setContents(new StringSelection(xmlDoc.getText()));
    status.setText("XML 을 복사했습니다.");
  }

  private void copySql() {
    if (run == null) return;
    CopyPasteManager.getInstance().setContents(new StringSelection(run.inlined(selectedDb().kind())));
    status.setText("값을 넣은 SQL 을 복사했습니다.");
  }

  /** 고른 접속에서 ? 와 바인드 값으로 실행한다(쿼리 실행 창과 같은 SqlRunner · 백업). 접속이 DB 콤보와 다르면 묻는다. */
  private void execute() {
    if (run == null) return;
    DbConfig c = (DbConfig) connection.getSelectedItem();
    if (c == null) {
      Messages.showWarningDialog(getContentPanel(), "위 「실행할 접속」 에서 DB 접속을 고르세요.", "MyBatis 작업대");
      return;
    }
    if (c.kind != selectedDb().kind()) {
      int ok = Messages.showOkCancelDialog(getContentPanel(), "접속은 " + c.kind.label + " 인데 SQL 은 " + selectedDb().label() + " 기준으로 풀었습니다. 그래도 실행할까요?",
                                           "MyBatis 작업대", "실행", "취소", Messages.getWarningIcon());
      if (ok != Messages.OK) return;
    }
    SqlRunner.run(project, c, run.result().sql, new ArrayList<>(run.result().binds), null, BackupSql.Origin.MAPPER);
  }

  private static JComponent vertical(String key, float proportion, JComponent top, JComponent bottom) {
    JBSplitter s = new JBSplitter(true, proportion);
    s.setSplitterProportionKey(KEY + key);
    s.setHonorComponentsMinimumSize(false);
    s.setFirstComponent(top);
    s.setSecondComponent(bottom);
    return s;
  }

  private static JComponent padded(JComponent c, javax.swing.border.Border border) {
    JPanel p = new JPanel(new BorderLayout());
    p.setBorder(border);
    p.add(c, BorderLayout.CENTER);
    return p;
  }

  private static Action action(String name, Runnable r) {
    return new AbstractAction(name) {
      @Override
      public void actionPerformed(ActionEvent e) { r.run(); }
    };
  }
}
