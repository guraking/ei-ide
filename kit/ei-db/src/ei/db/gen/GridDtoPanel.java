package ei.db.gen;

import com.intellij.ide.highlighter.JavaFileType;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.ide.util.TreeClassChooser;
import com.intellij.ide.util.TreeClassChooserFactory;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.application.WriteIntentReadAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.event.DocumentEvent;
import com.intellij.openapi.editor.event.DocumentListener;
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.TextFieldWithBrowseButton;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiClass;
import com.intellij.testFramework.LightVirtualFile;
import com.intellij.ui.DoubleClickListener;
import com.intellij.ui.EditorTextField;
import com.intellij.ui.ScrollPaneFactory;
import com.intellij.ui.SimpleListCellRenderer;
import com.intellij.ui.ToolbarDecorator;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBTabbedPane;
import com.intellij.ui.table.JBTable;
import com.intellij.util.concurrency.AppExecutorUtil;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import ei.db.grid.DtoGrid;
import ei.db.grid.DtoGrid.Column;
import ei.db.grid.DtoGrid.Show;
import ei.db.grid.GridCompare;
import ei.db.grid.GridCompare.ColumnList;
import ei.db.grid.GridCompare.Diff;
import ei.db.grid.GridCompare.Row;
import ei.db.grid.GridSample;
import ei.db.ts.JavaDtoParser;
import ei.db.ts.TsModel.Cls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.DefaultCellEditor;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.datatransfer.StringSelection;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * AG Grid 작업대의 「DTO 로 컬럼 만들기」 탭. 왼쪽 위에서 DTO(프로젝트 클래스 · 붙여 넣은 자바 글)를 고르고 왼쪽 아래에서 컬럼을 고치면
 * 오른쪽에 columnDefs 가 나온다. 오른쪽 둘째 탭은 이미 있는 화면 파일의 columnDefs 와 DTO 비교. 처음에는 견본 DTO 로 채워 연다.
 */
final class GridDtoPanel {
  private static final String KEY = "ei.db.grid.";
  private static final String PATH_KEY = KEY + "path";
  private static final String COMPARE_KEY = KEY + "compareFile";
  private static final String PASTE_FILE_NAME = "AG Grid 작업대.java";
  private static final String CODE_EXTENSION = "js";
  private static final String[] PATHS = {DtoGrid.DEFAULT_PATH, "res.data.data", "res.data.content", "res.data.data.content", "res.data.list", "res"};
  private static final float LEFT_SPLIT = 0.5f;
  private static final float SOURCE_SPLIT = 0.38f;
  private static final int PADDING = 6;
  private static final int CLASS_TAB = 0;
  private static final int PASTE_TAB = 1;
  /** 표 칸 폭의 처음 비율. */
  private static final int[] COLUMN_SHARES = {5, 18, 20, 14, 6, 6, 14};
  private static final int[] ROW_SHARES = {22, 14, 18, 16, 24, 6};

  private final Project project;
  private final Disposable parent;
  private final BiConsumer<String, Boolean> status;
  private final Consumer<String> insert;

  private final JBTabbedPane source = new JBTabbedPane();
  private final TextFieldWithBrowseButton className = new TextFieldWithBrowseButton();
  private final JBLabel classNote = new JBLabel();
  private final EditorTextField paste;
  private final ComboBox<Cls> roots = new ComboBox<>();
  private final ComboBox<String> path = new ComboBox<>(PATHS);
  private final Columns columns = new Columns();
  private final JBTable columnTable = new JBTable(columns);
  private final Preview code;
  private String codeText = "";

  private final TextFieldWithBrowseButton compareFile = new TextFieldWithBrowseButton();
  private final ComboBox<ColumnList> lists = new ComboBox<>();
  private final JBLabel summary = new JBLabel();
  private final Rows rows = new Rows();
  private @Nullable VirtualFile compared;

  /** 함께 읽은 클래스들. */
  private List<Cls> model = List.of();
  /** 클래스 읽기 차례 번호. 늦게 끝난 옛 읽기의 결과는 버린다. */
  private int generation;
  /** 목록 상자를 채우는 중이면 고르기 신호를 무시한다. */
  private boolean filling;

  /** dto 는 처음에 읽을 클래스 전체 이름(없으면 견본을 붙여 넣은 채로 연다). status 는 아래 안내 줄(글, 오류인지), insert 는 에디터에 넣기. */
  GridDtoPanel(Project project, @Nullable String dto, Disposable parent, BiConsumer<String, Boolean> status, Consumer<String> insert) {
    this.project = project;
    this.parent = parent;
    this.status = status;
    this.insert = insert;
    this.code = new Preview(project, CODE_EXTENSION, parent);
    LightVirtualFile javaFile = new LightVirtualFile(PASTE_FILE_NAME, JavaFileType.INSTANCE, dto == null ? GridSample.DTO : "");
    this.paste = new EditorTextField(FileDocumentManager.getInstance().getDocument(javaFile), project, JavaFileType.INSTANCE, false, false);
    this.paste.setFontInheritedFromLAF(false);
    paste.addSettingsProvider(e -> {
      e.setVerticalScrollbarVisible(true);
      e.setHorizontalScrollbarVisible(true);
      e.getSettings().setLineNumbersShown(true);
      e.setBorder(JBUI.Borders.empty());
    });
    paste.setBorder(JBUI.Borders.empty());
    paste.setPlaceholder("DTO 클래스 코드를 붙여 넣으세요. 안쪽 클래스 · enum · 부모 클래스도 같이 넣으면 함께 읽습니다");
    // 견본으로 열 때는 견본끼리 비교해 보인다
    if (dto == null) return;
    className.setText(dto);
    compareFile.setText(PropertiesComponent.getInstance(project).getValue(COMPARE_KEY, ""));
  }

  JComponent component() {
    className.addActionListener(e -> chooseClass());
    Ui.onChange(className.getTextField(), this::readClass);
    classNote.setAllowAutoWrapping(true);
    classNote.setForeground(UIUtil.getContextHelpForeground());
    classNote.setText("응답 DTO 를 고르세요. 부모 클래스 · 안쪽 클래스 · enum 까지 따라가 읽습니다. 자바 에디터의 DTO 에 커서를 두고 작업대를 열면 그 클래스가 들어 있습니다.");
    JPanel classPanel = new JPanel(new BorderLayout());
    classPanel.add(FormBuilder.createFormBuilder().addLabeledComponent("클래스", className).addComponent(classNote).getPanel(), BorderLayout.NORTH);
    classPanel.setBorder(JBUI.Borders.empty(PADDING));
    paste.addDocumentListener(new DocumentListener() {
      @Override
      public void documentChanged(@NotNull DocumentEvent event) {
        if (source.getSelectedIndex() == PASTE_TAB) readPaste();
      }
    });
    source.setTabComponentInsets(JBUI.emptyInsets());
    source.addTab("프로젝트 클래스", classPanel);
    source.addTab("자바 붙여 넣기", paste);
    source.setSelectedIndex(className.getText().isBlank() ? PASTE_TAB : CLASS_TAB);
    source.addChangeListener(e -> read());

    JBTabbedPane right = new JBTabbedPane();
    right.setTabComponentInsets(JBUI.emptyInsets());
    right.addTab("만든 코드", codePanel());
    right.addTab("기존 columnDefs 와 비교", comparePanel());

    JComponent left = GridBenchDialog.splitter(true, SOURCE_SPLIT, "dtoSource", source, columnPanel());
    read();
    return GridBenchDialog.splitter(false, LEFT_SPLIT, "dtoLeft", left, right);
  }

  // ---- 화면 ----

  private JComponent columnPanel() {
    roots.setRenderer(SimpleListCellRenderer.create("", c -> c.comment().isEmpty() ? c.name() : c.name() + "  " + c.comment()));
    roots.addActionListener(e -> {
      if (!filling) rootChanged();
    });
    columnTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
    columnTable.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
    columnTable.getEmptyText().setText("DTO 를 고르면 필드마다 컬럼이 한 줄씩 나옵니다");
    columnTable.getColumnModel().getColumn(Columns.SHOW).setCellEditor(new DefaultCellEditor(new ComboBox<>(Show.values())));
    columnTable.getColumnModel().getColumn(Columns.HEADER).setCellRenderer(new DefaultTableCellRenderer() {
      @Override
      public Component getTableCellRendererComponent(JTable table, Object value, boolean selected, boolean focus, int row, int column) {
        Component c = super.getTableCellRendererComponent(table, value, selected, false, row, column);
        boolean described = columns.list.get(row).described();
        if (!selected) c.setForeground(described ? table.getForeground() : UIUtil.getErrorForeground());
        setToolTipText(described ? null : "DTO 에 설명(@Schema · 주석)이 없어 필드 이름을 넣었습니다");
        return c;
      }
    });
    shares(columnTable, COLUMN_SHARES);
    Ui.rememberColumns(columnTable, "gridcolumns");

    JPanel table = ToolbarDecorator.createDecorator(columnTable)
        .disableAddAction()
        .disableRemoveAction()
        .setMoveUpAction(b -> move(-1))
        .setMoveDownAction(b -> move(1))
        .setPanelBorder(JBUI.Borders.empty())
        .setScrollPaneBorder(JBUI.Borders.empty())
        .createPanel();

    JPanel top = FormBuilder.createFormBuilder()
        .addLabeledComponent("그리드 한 행의 클래스", roots)
        .addComponent(links(new ActionLink("모두 넣기", e -> { all(Columns.USE, true); }), new ActionLink("모두 빼기", e -> { all(Columns.USE, false); }),
                            new ActionLink("모두 편집", e -> { all(Columns.EDIT, true); }), new ActionLink("모두 편집 해제", e -> { all(Columns.EDIT, false); })))
        .getPanel();
    top.setBorder(JBUI.Borders.empty(PADDING));
    JPanel panel = new JPanel(new BorderLayout());
    panel.add(top, BorderLayout.NORTH);
    panel.add(table, BorderLayout.CENTER);
    return panel;
  }

  private JComponent codePanel() {
    path.setEditable(true);
    path.setSelectedItem(PropertiesComponent.getInstance().getValue(PATH_KEY, DtoGrid.DEFAULT_PATH));
    if (path.getEditor().getEditorComponent() instanceof javax.swing.JTextField field) {
      Ui.onChange(field, () -> {
        PropertiesComponent.getInstance().setValue(PATH_KEY, field.getText().strip());
        render();
      });
    }
    JPanel top = FormBuilder.createFormBuilder()
        .addLabeledComponent("응답에서 목록이 있는 곳", path)
        .addComponent(links(new ActionLink("복사", e -> {
          CopyPasteManager.getInstance().setContents(new StringSelection(codeText));
          status.accept(codeText.isEmpty() ? "복사할 코드가 없습니다." : "코드를 복사했습니다.", codeText.isEmpty());
        }), new ActionLink("에디터에 넣기", e -> { insert.accept(codeText); })))
        .getPanel();
    top.setBorder(JBUI.Borders.empty(PADDING));
    JPanel panel = new JPanel(new BorderLayout());
    panel.add(top, BorderLayout.NORTH);
    panel.add(code.component(), BorderLayout.CENTER);
    return panel;
  }

  private JComponent comparePanel() {
    compareFile.addBrowseFolderListener(project, FileChooserDescriptorFactory.createSingleFileDescriptor()
        .withTitle("비교할 화면 파일").withDescription("columnDefs 가 있는 vue · js · jsx · ts · tsx · jsp · html 파일을 고르세요"));
    Ui.onChange(compareFile.getTextField(), () -> readFile(false));
    lists.addActionListener(e -> {
      if (!filling) compare();
    });
    summary.setAllowAutoWrapping(true);
    JPanel top = FormBuilder.createFormBuilder()
        .addLabeledComponent("화면 파일", compareFile)
        .addComponent(links(new ActionLink("지금 에디터에 열린 파일", e -> { useOpenFile(); }), new ActionLink("다시 비교", e -> { WriteIntentReadAction.run(() -> readFile(true)); })))
        .addLabeledComponent("컬럼 목록", lists)
        .addComponent(summary)
        .getPanel();
    top.setBorder(JBUI.Borders.empty(PADDING));
    JBTable table = new JBTable(rows);
    table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
    table.getEmptyText().setText("다른 곳이 없습니다");
    shares(table, ROW_SHARES);
    Ui.rememberColumns(table, "gridcompare");
    new DoubleClickListener() {
      @Override
      protected boolean onDoubleClick(@NotNull MouseEvent e) {
        int row = table.rowAtPoint(e.getPoint());
        if (row < 0 || compared == null || rows.list.get(row).line() == 0) return false;
        new OpenFileDescriptor(project, compared, rows.list.get(row).line() - 1, 0).navigate(true);
        return true;
      }
    }.installOn(table);
    JPanel panel = new JPanel(new BorderLayout());
    panel.add(top, BorderLayout.NORTH);
    panel.add(ScrollPaneFactory.createScrollPane(table, true), BorderLayout.CENTER);
    return panel;
  }

  private static JPanel links(ActionLink... links) {
    JPanel p = new JPanel(new FlowLayout(FlowLayout.LEADING, JBUI.scale(PADDING * 2), 0));
    for (ActionLink l : links) p.add(l);
    return p;
  }

  /** 표 칸의 처음 폭 비율. 창 폭에 따라 이 비율로 늘고 준다. */
  private static void shares(JTable table, int[] shares) {
    for (int i = 0; i < shares.length; i++) table.getColumnModel().getColumn(i).setPreferredWidth(JBUI.scale(shares[i] * 10));
  }

  // ---- DTO 읽기 ----

  private void read() {
    if (source.getSelectedIndex() == CLASS_TAB) readClass();
    else readPaste();
  }

  private void chooseClass() {
    TreeClassChooser chooser = TreeClassChooserFactory.getInstance(project).createProjectScopeChooser("응답 DTO 클래스");
    chooser.showDialog();
    PsiClass c = chooser.getSelected();
    String name = c == null ? null : ReadAction.compute(c::getQualifiedName);
    if (name != null) className.setText(name);
  }

  private void readPaste() {
    generation++;
    String text = paste.getText();
    try {
      setModel(text.isBlank() ? List.of() : JavaDtoParser.parse(text), null);
      status.accept("", false);
    } catch (JavaDtoParser.ParseError e) {
      setModel(List.of(), null);
      status.accept("자바 코드를 읽지 못했습니다: " + e.getMessage(), true);
    }
  }

  private void readClass() {
    int gen = ++generation;
    String name = className.getText().strip();
    if (name.isEmpty()) {
      setModel(List.of(), null);
      status.accept("", false);
      return;
    }
    status.accept("클래스를 읽는 중…(인덱싱 중이면 끝난 뒤에 나옵니다)", false);
    ReadAction.nonBlocking(() -> TsRead.read(project, List.of(name)))
        .inSmartMode(project)
        .expireWith(parent)
        .finishOnUiThread(ModalityState.any(), r -> {
          if (gen != generation) return;
          setModel(r.classes(), name);
          if (!r.beans().isEmpty()) status.accept("컨트롤러 · 서비스 · 매퍼로는 컬럼을 만들 수 없습니다: " + r.beans().get(0), true);
          else if (r.classes().isEmpty()) status.accept("프로젝트에서 클래스를 찾지 못했습니다: " + name, true);
          else status.accept("", false);
        })
        .submit(AppExecutorUtil.getAppExecutorService())
        .onError(e -> {
          if (e instanceof CancellationException || e instanceof ProcessCanceledException) return;
          ApplicationManager.getApplication().invokeLater(() -> {
            if (gen == generation) status.accept("클래스를 읽지 못했습니다: " + e.getMessage(), true);
          }, ModalityState.any());
        });
  }

  /** key 는 처음에 고를 클래스(없으면 첫 클래스). */
  private void setModel(List<Cls> classes, @Nullable String key) {
    Cls before = (Cls) roots.getSelectedItem();
    model = classes;
    filling = true;
    DefaultComboBoxModel<Cls> m = new DefaultComboBoxModel<>();
    Cls pick = null;
    for (Cls c : classes) {
      if (c.isEnum()) continue;
      m.addElement(c);
      if (pick == null || c.key().equals(key) || key == null && before != null && c.key().equals(before.key())) pick = c;
    }
    m.setSelectedItem(pick);
    roots.setModel(m);
    filling = false;
    rootChanged();
  }

  private void rootChanged() {
    Cls root = (Cls) roots.getSelectedItem();
    if (columnTable.isEditing()) columnTable.getCellEditor().cancelCellEditing();
    columns.list = root == null ? new ArrayList<>() : new ArrayList<>(DtoGrid.columns(root, model));
    columns.fireTableDataChanged();
    render();
    readFile(false);
  }

  private void render() {
    Object typed = path.getEditor().getItem();
    codeText = DtoGrid.code(columns.list, typed == null ? "" : typed.toString());
    code.setText(codeText.isEmpty() ? "// 왼쪽에서 DTO 를 고르고 넣을 컬럼을 체크하세요\n" : codeText);
  }

  private void move(int by) {
    int row = columnTable.getSelectedRow();
    int to = row + by;
    if (row < 0 || to < 0 || to >= columns.list.size()) return;
    if (columnTable.isEditing()) columnTable.getCellEditor().stopCellEditing();
    columns.list.add(to, columns.list.remove(row));
    columns.fireTableDataChanged();
    columnTable.setRowSelectionInterval(to, to);
    columnTable.scrollRectToVisible(columnTable.getCellRect(to, 0, true));
    render();
  }

  private void all(int column, boolean on) {
    if (columnTable.isEditing()) columnTable.getCellEditor().stopCellEditing();
    for (int i = 0; i < columns.list.size(); i++) columns.list.set(i, columns.changed(columns.list.get(i), column, on));
    columns.fireTableRowsUpdated(0, Math.max(0, columns.list.size() - 1));
    render();
  }

  // ---- 비교 ----

  private void useOpenFile() {
    VirtualFile[] open = FileEditorManager.getInstance(project).getSelectedFiles();
    if (open.length == 0) {
      status.accept("열려 있는 파일이 없습니다.", true);
      return;
    }
    String now = open[0].getPath();
    if (now.equals(compareFile.getText())) readFile(false);
    else compareFile.setText(now);
  }

  /** 화면 파일을 읽어 컬럼 목록을 채우고 비교한다. refresh 면 IDE 밖에서 바뀐 것까지 읽는다. 파일을 안 골랐으면 견본 columnDefs 로 견본 DTO 와 비교해 보인다. */
  private void readFile(boolean refresh) {
    String name = compareFile.getText().strip();
    String text;
    compared = null;
    if (name.isEmpty()) {
      boolean sample = source.getSelectedIndex() == PASTE_TAB && paste.getText().equals(GridSample.DTO);
      text = sample ? GridSample.COLUMNS : "";
    } else {
      VirtualFile f = refresh ? LocalFileSystem.getInstance().refreshAndFindFileByPath(name) : LocalFileSystem.getInstance().findFileByPath(name);
      Document doc = f == null || f.isDirectory() ? null : FileDocumentManager.getInstance().getDocument(f);
      text = doc == null ? null : doc.getText();
      if (doc != null) {
        compared = f;
        PropertiesComponent.getInstance(project).setValue(COMPARE_KEY, name);
      }
    }
    List<ColumnList> found = text == null ? List.of() : GridCompare.scan(text);
    Cls root = (Cls) roots.getSelectedItem();
    filling = true;
    lists.setModel(new DefaultComboBoxModel<>(found.toArray(new ColumnList[0])));
    if (root != null && !found.isEmpty()) lists.setSelectedIndex(GridCompare.best(found, root, model));
    filling = false;
    if (found.isEmpty()) {
      rows.set(List.of());
      summary.setText(name.isEmpty() ? "화면 파일을 고르면 DTO 에 없는 field 를 찾습니다."
                      : text == null ? "파일을 읽지 못했습니다: " + name
                      : "이 파일에서 { field: …, headerName: … } 모양의 컬럼을 찾지 못했습니다. 함수로 만드는 컬럼은 읽지 못합니다.");
      return;
    }
    compare();
  }

  private void compare() {
    ColumnList list = (ColumnList) lists.getSelectedItem();
    Cls root = (Cls) roots.getSelectedItem();
    if (list == null || root == null) {
      rows.set(List.of());
      summary.setText("왼쪽에서 DTO 를 고르세요.");
      return;
    }
    List<Row> r = GridCompare.compare(list.columns(), root, model);
    rows.set(r);
    int wrong = 0;
    int check = 0;
    int unused = 0;
    for (Row row : r) {
      if (row.diff() == Diff.UNUSED) unused++;
      else if (row.diff() == Diff.CHECK) check++;
      else wrong++;
    }
    summary.setText((compared == null ? "예시 columnDefs 와 비교한 결과입니다. 화면 파일을 고르면 바뀝니다. " : "")
                    + "컬럼 " + list.columns().size() + "개 가운데 DTO 와 맞지 않는 곳 " + wrong + "개 · 확인 필요 " + check + "개 · 컬럼에 없는 DTO 필드 " + unused + "개"
                    + (compared == null ? "" : ". 줄을 두 번 누르면 그 자리를 엽니다."));
  }

  // ---- 표 ----

  /** 컬럼 표. 고치면 바로 코드를 다시 만든다. */
  private final class Columns extends AbstractTableModel {
    static final int USE = 0;
    static final int FIELD = 1;
    static final int HEADER = 2;
    static final int SHOW = 3;
    static final int EDIT = 4;
    static final int HIDE = 5;
    static final int GROUP = 6;
    private static final String[] NAMES = {"넣기", "field", "headerName", "보이는 모양", "편집", "숨김", "묶는 헤더"};
    private List<Column> list = new ArrayList<>();

    @Override
    public int getRowCount() { return list.size(); }

    @Override
    public int getColumnCount() { return NAMES.length; }

    @Override
    public String getColumnName(int column) { return NAMES[column]; }

    @Override
    public Class<?> getColumnClass(int column) { return column == USE || column == EDIT || column == HIDE ? Boolean.class : column == SHOW ? Show.class : String.class; }

    @Override
    public boolean isCellEditable(int row, int column) { return column != FIELD && !(column == EDIT && list.get(row).show() == Show.COUNT); }

    @Override
    public Object getValueAt(int row, int column) {
      Column c = list.get(row);
      return switch (column) {
        case USE -> c.use();
        case FIELD -> c.field();
        case HEADER -> c.header();
        case SHOW -> c.show();
        case EDIT -> c.edit();
        case HIDE -> c.hide();
        default -> c.group();
      };
    }

    @Override
    public void setValueAt(Object value, int row, int column) {
      if (value == null || value.equals(getValueAt(row, column))) return;
      list.set(row, changed(list.get(row), column, value));
      fireTableRowsUpdated(row, row);
      render();
    }

    Column changed(Column c, int column, Object v) {
      boolean header = column == HEADER;
      return new Column(column == USE ? (Boolean) v : c.use(), c.field(), header ? v.toString().strip() : c.header(), header || c.described(),
                        column == SHOW ? (Show) v : c.show(), column == EDIT ? (Boolean) v && c.show() != Show.COUNT : c.edit(),
                        column == HIDE ? (Boolean) v : c.hide(), column == GROUP ? v.toString().strip() : c.group(), c.codes());
    }
  }

  private static final class Rows extends AbstractTableModel {
    private static final String[] NAMES = {"다른 점", "headerName", "columnDefs", "DTO 필드", "설명", "줄"};
    private List<Row> list = List.of();

    void set(List<Row> rows) {
      list = rows;
      fireTableDataChanged();
    }

    @Override
    public int getRowCount() { return list.size(); }

    @Override
    public int getColumnCount() { return NAMES.length; }

    @Override
    public String getColumnName(int column) { return NAMES[column]; }

    @Override
    public Object getValueAt(int row, int column) {
      Row r = list.get(row);
      return switch (column) {
        case 0 -> r.diff().label;
        case 1 -> r.header();
        case 2 -> r.field();
        case 3 -> r.dto();
        case 4 -> r.note();
        default -> r.line() == 0 ? "" : String.valueOf(r.line());
      };
    }
  }
}
