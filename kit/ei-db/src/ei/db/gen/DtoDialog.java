package ei.db.gen;

import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.ui.TextFieldWithBrowseButton;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTabbedPane;
import com.intellij.ui.components.JBTextField;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBUI;
import ei.db.DbConfig;
import ei.db.EiDbBundle;
import ei.db.Notify;
import ei.db.QueryResult;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.BoxLayout;
import javax.swing.DefaultCellEditor;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 조회 결과의 칼럼으로 DTO 를 만든다. 형식은 칼럼 형식과 결과 표본으로 짐작하고 사용자가 고친다. */
public final class DtoDialog extends DialogWrapper {

  private static final Pattern FROM_TABLE = Pattern.compile("\\bFROM\\s+([\\w.$#\"]+)", Pattern.CASE_INSENSITIVE);
  private static final Pattern IDENT = Pattern.compile("[A-Za-z_$][\\w$]*");
  private static final Pattern PACKAGE = Pattern.compile("([A-Za-z_$][\\w$]*(\\.[A-Za-z_$][\\w$]*)*)?");
  private static final String DEFAULT_CLASS = "ResultDto";
  private static final String DTO_SUFFIX = "Dto";
  private static final int COL_COLUMN = 0;
  private static final int COL_FIELD = 1;
  private static final int COL_TYPE = 2;
  private static final int COL_COMMENT = 3;
  /** 대화창 첫 폭과 왼쪽 칸 비율(칸 폭은 분할선으로 바꾼다). */
  /** 왼쪽 칸 처음 비율(끌어 바꾼 비율은 기억한다). */
  private static final float SPLIT = 0.41f;
  /** 처음 열 때 화면 폭 · 높이에 대한 창 크기 비율. 사용자가 바꾼 크기는 IntelliJ 가 기억한다. */
  private static final double FIRST_WIDTH_RATIO = 0.79;
  private static final double FIRST_HEIGHT_RATIO = 0.76;
  private static final String DIMENSION_KEY = "ei.db.gen.DtoDialog";

  private final Project project;
  private final QueryResult result;
  private final List<Targets.Backend> backends;
  private Targets.Roots roots;
  private final ComboBox<String> backendBox = new ComboBox<>();

  private final JBTextField classField = new JBTextField();
  private final JBTextField packageField = new JBTextField();
  private final TextFieldWithBrowseButton locationField = new TextFieldWithBrowseButton();
  private final DefaultTableModel model;
  private final JBCheckBox lombok = new JBCheckBox("Lombok @Getter @Setter", true);
  private final JBCheckBox javadoc = new JBCheckBox(EiDbBundle.message("dto.javadoc"), true);
  private final JBCheckBox makeResultMap = new JBCheckBox(EiDbBundle.message("dto.resultmap"), false);
  private final TextFieldWithBrowseButton xmlField = new TextFieldWithBrowseButton();
  private final JBCheckBox camel = new JBCheckBox(EiDbBundle.message("dto.camel"), true);
  private final JBTabbedPane tabs = new JBTabbedPane();
  private final JBLabel fileLabel = new JBLabel();
  private final JBLabel countLabel = new JBLabel();
  private Preview dtoPreview;
  private Preview mapPreview;

  public static void show(Project project, DbConfig c, QueryResult result) {
    show(project, c, result, null);
  }

  /** dir 은 프로젝트 창에서 고른 패키지 폴더(없으면 null): 그 폴더의 백엔드 · 패키지로 연다. */
  public static void show(Project project, DbConfig c, QueryResult result, @Nullable VirtualFile dir) {
    if (result == null || !result.isQuery()) {
      Notify.error(project, EiDbBundle.message("dto.no.result"));
      return;
    }
    new Task.Backgroundable(project, EiDbBundle.message("jsondto.progress.find.location"), true) {
      @Override
      public void run(@NotNull ProgressIndicator indicator) {
        Targets.Backends backends = ReadAction.compute(() -> Targets.backends(project, dir));
        String pkg = ReadAction.compute(() -> Targets.packageOf(project, dir));
        ApplicationManager.getApplication().invokeLater(() -> {
          if (!project.isDisposed()) new DtoDialog(project, result, backends, pkg, pkg == null ? null : dir.getPath()).show();
        });
      }
    }.queue();
  }

  /** pkg · dirPath 는 프로젝트 창에서 고른 패키지와 그 폴더(없으면 둘 다 null). */
  private DtoDialog(Project project, QueryResult result, Targets.Backends backends, @Nullable String pkg, @Nullable String dirPath) {
    super(project, true);
    this.project = project;
    this.result = result;
    this.backends = backends.list();
    Targets.Backend first = Targets.pick(backends, PropertiesComponent.getInstance(project).getValue(Targets.KEY_BACKEND));
    String table = sourceTable(result.sql());
    classField.setText(table == null ? DEFAULT_CLASS : Names.pascal(table) + DTO_SUFFIX);
    useBackend(first);
    if (pkg != null) {
      packageField.setText(pkg);
      locationField.setText(roots.rel(dirPath));
    }
    for (Targets.Backend b : this.backends) backendBox.addItem(b.name());
    backendBox.setSelectedItem(first.name());
    backendBox.addActionListener(e -> {
      int i = backendBox.getSelectedIndex();
      if (i >= 0 && !this.backends.get(i).roots().equals(roots)) useBackend(this.backends.get(i));
    });
    model = new DefaultTableModel(new Object[] {EiDbBundle.message("common.col.column"), EiDbBundle.message("common.col.field"), EiDbBundle.message("dto.col.java.type"), EiDbBundle.message("common.col.comment")}, 0) {
      @Override
      public boolean isCellEditable(int row, int column) { return column == COL_FIELD || column == COL_TYPE; }
    };
    for (int i = 0; i < result.columns().size(); i++) {
      String col = result.columns().get(i);
      String dbType = i < result.columnTypes().size() ? result.columnTypes().get(i) : "";
      String comment = result.comments() == null ? "" : result.comments().getOrDefault(col, "");
      model.addRow(new Object[] {col, fieldName(col), TypeMap.forResult(dbType, result.precision(i), result.scale(i), QueryResult.UNKNOWN, result.rows(), i), comment});
    }
    setTitle(EiDbBundle.message("dto.title", table == null ? EiDbBundle.message("dto.title.result") : table.toLowerCase(Locale.ROOT), result.columns().size()));
    setOKButtonText(EiDbBundle.message("common.generate"));
    setCancelButtonText(EiDbBundle.message("common.cancel"));
    init();
    refresh();
  }

  /** FROM 뒤 첫 표 이름(스키마 · 따옴표 뗌). 서브쿼리 등으로 못 찾으면 null. */
  static String sourceTable(String sql) {
    Matcher m = FROM_TABLE.matcher(sql == null ? "" : sql);
    if (!m.find()) return null;
    String t = Names.simple(m.group(1).replace("\"", ""));
    return t.isEmpty() ? null : t;
  }

  private String fieldName(String column) {
    return camel.isSelected() ? Names.camel(column) : column.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_$]", "_");
  }

  @Override
  protected @Nullable String getDimensionServiceKey() { return DIMENSION_KEY; }

  @Override
  public Dimension getInitialSize() { return Ui.firstSize(FIRST_WIDTH_RATIO, FIRST_HEIGHT_RATIO); }

  @Override
  protected JComponent createCenterPanel() {
    dtoPreview = new Preview(project, "java", getDisposable());
    mapPreview = new Preview(project, "xml", getDisposable());
    tabs.addTab("DTO", dtoPreview.component());
    tabs.addTab("resultMap", mapPreview.component());
    tabs.addChangeListener(e -> refresh());

    locationField.addBrowseFolderListener(project, FileChooserDescriptorFactory.createSingleFolderDescriptor().withTitle(EiDbBundle.message("jsondto.location.title")));
    xmlField.addBrowseFolderListener(project, FileChooserDescriptorFactory.createSingleFileDescriptor("xml").withTitle(EiDbBundle.message("dto.xml.title")));
    Ui.onChange(classField, this::refresh);
    Ui.onChange(packageField, () -> {
      locationField.setText(roots.rel(roots.java() + "/" + packageField.getText().strip().replace('.', '/')));
      refresh();
    });
    Ui.onChange(xmlField.getTextField(), this::refresh);
    for (JBCheckBox b : List.of(lombok, javadoc, makeResultMap)) b.addActionListener(e -> refresh());
    camel.addActionListener(e -> {
      for (int r = 0; r < model.getRowCount(); r++) model.setValueAt(fieldName((String) model.getValueAt(r, COL_COLUMN)), r, COL_FIELD);
    });
    model.addTableModelListener(e -> refresh());

    JPanel top = new JPanel(new GridLayout(1, 4, JBUI.scale(16), 0));
    top.add(labeled(EiDbBundle.message("feature.backend"), backendBox));
    top.add(labeled(EiDbBundle.message("common.class.name"), classField));
    top.add(labeled(EiDbBundle.message("common.package"), packageField));
    top.add(labeled(EiDbBundle.message("common.location"), locationField));

    JBTable table = new JBTable(model);
    table.setShowGrid(false);
    ComboBox<String> typeBox = new ComboBox<>(TypeMap.CHOICES.toArray(new String[0]));
    typeBox.setEditable(true);
    table.getColumnModel().getColumn(COL_TYPE).setCellEditor(new DefaultCellEditor(typeBox));
    JBScrollPane tableScroll = new JBScrollPane(table);

    JPanel resultMapRow = new JPanel(new BorderLayout(JBUI.scale(8), 0));
    resultMapRow.add(makeResultMap, BorderLayout.WEST);
    resultMapRow.add(xmlField, BorderLayout.CENTER);
    JPanel options = new JPanel();
    options.setLayout(new BoxLayout(options, BoxLayout.Y_AXIS));
    for (JComponent c : List.of(lombok, javadoc, resultMapRow, camel)) {
      c.setAlignmentX(0f);
      options.add(c);
    }

    JPanel left = new JPanel(new BorderLayout(0, JBUI.scale(12)));
    left.add(tableScroll, BorderLayout.CENTER);
    left.add(options, BorderLayout.SOUTH);
    left.setBorder(JBUI.Borders.emptyRight(10));

    JPanel head = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
    fileLabel.setFont(Ui.mono());
    fileLabel.setForeground(Ui.muted());
    head.add(fileLabel);
    JPanel right = new JPanel(new BorderLayout(0, JBUI.scale(6)));
    right.add(head, BorderLayout.NORTH);
    right.add(tabs, BorderLayout.CENTER);
    right.setBorder(JBUI.Borders.emptyLeft(10));
    JComponent body = Ui.split("dto", SPLIT, left, right);

    JPanel root = new JPanel(new BorderLayout(0, JBUI.scale(12)));
    root.add(top, BorderLayout.NORTH);
    root.add(body, BorderLayout.CENTER);
    return root;
  }

  /** 이 백엔드에 만든다: 패키지 · 위치와 (있으면) resultMap 을 넣을 매퍼 XML 을 그 백엔드 기준으로 다시 채운다. */
  private void useBackend(Targets.Backend b) {
    roots = b.roots();
    packageField.setText(roots.basePackage() + ".dto");
    locationField.setText(roots.rel(roots.java() + "/" + packageField.getText().replace('.', '/')));
    String table = sourceTable(result.sql());
    String xml = table == null ? null : roots.resources() + "/mapper/" + table.toLowerCase(Locale.ROOT) + "/" + Names.pascal(table) + "Mapper.xml";
    boolean found = xml != null && Targets.exists(xml);
    xmlField.setText(found ? roots.rel(xml) : "");
    makeResultMap.setSelected(found);
  }

  private static JComponent labeled(String label, JComponent field) {
    return FormBuilder.createFormBuilder().addLabeledComponent(label, field, true).getPanel();
  }

  @Override
  protected JPanel createSouthAdditionalPanel() {
    JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
    countLabel.setForeground(Ui.muted());
    p.add(countLabel);
    return p;
  }

  // ---- 생성 ----

  private List<DtoGen.Field> fields() {
    List<DtoGen.Field> out = new ArrayList<>();
    for (int r = 0; r < model.getRowCount(); r++) {
      out.add(new DtoGen.Field(str(r, COL_COLUMN), str(r, COL_FIELD).strip(), str(r, COL_TYPE).strip(), str(r, COL_COMMENT)));
    }
    return out;
  }

  private String str(int row, int col) {
    Object v = model.getValueAt(row, col);
    return v == null ? "" : v.toString();
  }

  private String cls() { return classField.getText().strip(); }

  private String pkg() { return packageField.getText().strip(); }

  private String typeFqn() { return pkg().isEmpty() ? cls() : pkg() + "." + cls(); }

  /** OrderItemDto → orderItemMap. */
  private String resultMapId() {
    String c = cls();
    String base = c.endsWith(DTO_SUFFIX) && c.length() > DTO_SUFFIX.length() ? c.substring(0, c.length() - DTO_SUFFIX.length()) : c;
    return Names.lowerFirst(base) + "Map";
  }

  private String dtoText() {
    return DtoGen.dto(pkg(), cls(), fields(), lombok.isSelected(), javadoc.isSelected());
  }

  private String mapText() {
    return DtoGen.resultMap(resultMapId(), typeFqn(), fields(), Set.of());
  }

  private String dtoPath() {
    return roots.abs(locationField.getText()) + "/" + cls() + ".java";
  }

  private void refresh() {
    if (dtoPreview == null) return;
    dtoPreview.setText(dtoText());
    mapPreview.setText(makeResultMap.isSelected() ? mapText() : EiDbBundle.message("dto.no.resultmap.preview"));
    xmlField.setEnabled(makeResultMap.isSelected());
    String xml = xmlField.getText().strip();
    makeResultMap.setText(makeResultMap.isSelected() && !xml.isEmpty()
                          ? EiDbBundle.message("dto.resultmap.into", xml.substring(xml.lastIndexOf('/') + 1))
                          : EiDbBundle.message("dto.resultmap"));
    fileLabel.setText(tabs.getSelectedIndex() == 0 ? cls() + ".java" : xml.isEmpty() ? "" : xml.substring(xml.lastIndexOf('/') + 1));
    countLabel.setText(EiDbBundle.message("dto.count", model.getRowCount(), makeResultMap.isSelected() ? 1 : 0));
  }

  @Override
  protected ValidationInfo doValidate() {
    if (!IDENT.matcher(cls()).matches()) return new ValidationInfo(EiDbBundle.message("common.class.name.invalid"), classField);
    if (!PACKAGE.matcher(pkg()).matches()) return new ValidationInfo(EiDbBundle.message("common.package.invalid"), packageField);
    if (locationField.getText().isBlank()) return new ValidationInfo(EiDbBundle.message("common.location.empty"), locationField);
    if (!roots.valid(locationField.getText())) return new ValidationInfo(EiDbBundle.message("mapper.bad.path.sentence"), locationField);
    Set<String> seen = new HashSet<>();
    for (DtoGen.Field f : fields()) {
      if (!IDENT.matcher(f.name()).matches()) return new ValidationInfo(EiDbBundle.message("dto.field.invalid", f.column()));
      if (!seen.add(f.name())) return new ValidationInfo(EiDbBundle.message("dto.field.duplicate", f.name()));
      if (f.type().isEmpty()) return new ValidationInfo(EiDbBundle.message("dto.type.empty", f.column()));
    }
    if (makeResultMap.isSelected() && !xmlField.getText().strip().endsWith(".xml")) {
      return new ValidationInfo(EiDbBundle.message("dto.xml.empty"), xmlField);
    }
    if (makeResultMap.isSelected() && !roots.valid(xmlField.getText())) return new ValidationInfo(EiDbBundle.message("mapper.bad.path.sentence"), xmlField);
    return null;
  }

  @Override
  protected void doOKAction() {
    String dtoPath = dtoPath();
    if (Targets.exists(dtoPath)) {
      setErrorText(EiDbBundle.message("common.exists.no.overwrite", roots.rel(dtoPath)), classField);
      return;
    }
    List<Targets.Job> jobs = new ArrayList<>();
    jobs.add(new Targets.Job(dtoPath, dtoText(), false));
    String note = EiDbBundle.message("common.file.created", roots.rel(dtoPath));
    try {
      if (makeResultMap.isSelected()) {
        String xmlPath = roots.abs(xmlField.getText());
        String xml = Targets.read(xmlPath);
        if (xml == null) {
          setErrorText(EiDbBundle.message("common.file.missing", roots.rel(xmlPath)), xmlField);
          return;
        }
        Merge.Result r = Merge.xml(xml, List.of(new MapperGen.Block(resultMapId(), mapText())));
        if (r.text() == null) {
          setErrorText(EiDbBundle.message("common.no.mapper.end", roots.rel(xmlPath)), xmlField);
          return;
        }
        jobs.add(new Targets.Job(xmlPath, r.text(), !r.added().isEmpty()));
        note += r.added().isEmpty()
                ? "\n" + EiDbBundle.message("dto.resultmap.skipped", resultMapId())
                : "\n" + EiDbBundle.message("dto.resultmap.appended", roots.rel(xmlPath), resultMapId());
      }
      Targets.write(project, EiDbBundle.message("dto.command"), jobs);
      PropertiesComponent.getInstance(project).setValue(Targets.KEY_BACKEND, (String) backendBox.getSelectedItem());
      super.doOKAction();
      Targets.open(project, dtoPath);
      Notify.info(project, note);
    } catch (IOException e) {
      setErrorText(EiDbBundle.message("common.write.failed", e.getMessage()));
    }
  }
}
