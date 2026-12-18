package ei.db.gen;

import com.intellij.ide.util.PropertiesComponent;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.vfs.VirtualFile;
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
import ei.db.DbSessions;
import ei.db.EiDbBundle;
import ei.db.Meta;
import ei.db.Notify;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JTable;
import javax.swing.Timer;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Component;
import java.awt.FlowLayout;
import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** 표 하나로 매퍼 XML · 인터페이스 · DTO 뼈대를 만든다. 이미 있는 파일은 덮어쓰지 않고 없는 문장 · 메서드만 덧붙인다. */
public final class MapperDialog extends DialogWrapper {

  private static final Pattern FQN = Pattern.compile("[A-Za-z_$][\\w$]*(\\.[A-Za-z_$][\\w$]*)*");
  private static final String DTO_PACKAGE = "dto";
  /** 대화창 첫 폭과 왼쪽 칸 비율(칸 폭은 분할선으로 바꾼다). */
  /** 왼쪽 칸 처음 비율(끌어 바꾼 비율은 기억한다). */
  private static final float SPLIT = 0.41f;
  /** 처음 열 때 화면 폭 · 높이에 대한 창 크기 비율. 사용자가 바꾼 크기는 IntelliJ 가 기억한다. */
  private static final double FIRST_WIDTH_RATIO = 0.79;
  private static final double FIRST_HEIGHT_RATIO = 0.76;
  /** 꼬리표 칸 폭을 정할 때 재는 가장 넓은 꼬리표. */
  private static final String TAG_SAMPLE = "PK";
  private static final String DIMENSION_KEY = "ei.db.gen.MapperDialog";
  /** 입력이 멈춘 뒤 이만큼 지나서 미리보기를 다시 만든다(글자마다 디스크를 읽지 않게). */
  private static final int REFRESH_DELAY_MS = 300;

  private static final String MAPPER_SEGMENT = ".mapper";

  private final Project project;
  private final DbConfig config;
  private final String table;
  private final List<Meta.Column> cols;
  private final List<Targets.Backend> backends;
  private Targets.Roots roots;
  private final ComboBox<String> backendBox = new ComboBox<>();

  private final JBTextField mapperField = new JBTextField();
  private final JBCheckBox makeInterface = new JBCheckBox(EiDbBundle.message("mapper.make.interface"), true);
  private final JBTextField xmlField = new JBTextField();
  private final JBTextField dtoField = new JBTextField();
  private final JBCheckBox makeDto = new JBCheckBox(EiDbBundle.message("mapper.make.dto"), true);
  private final Map<MapperGen.Kind, JBCheckBox> kindBoxes = new EnumMap<>(MapperGen.Kind.class);
  /** resultMap 칸은 만들 문장 목록과 헷갈리지 않게 「결과 받기」 줄에 따로 둔다(statements() 가 채운다). */
  private final JPanel resultRow = new JPanel(new BorderLayout());
  private final JBCheckBox cdata = new JBCheckBox(EiDbBundle.message("mapper.cdata"), true);
  private final JBCheckBox where11 = new JBCheckBox(EiDbBundle.message("mapper.where11"), true);
  private final JBCheckBox sqlComments = new JBCheckBox(EiDbBundle.message("mapper.sql.comments"), true);
  private final JBCheckBox updateIf = new JBCheckBox(EiDbBundle.message("mapper.update.if"), true);

  private final JBTabbedPane tabs = new JBTabbedPane();
  private final JBLabel fileLabel = new JBLabel();
  private final JBLabel badge = new JBLabel();
  private Preview xmlPreview;
  private Preview interfacePreview;
  private Preview dtoPreview;
  private final Timer refreshTimer = new Timer(REFRESH_DELAY_MS, e -> startRefresh());
  /** 늦게 끝난 이전 계산이 새 결과를 덮지 않게 매번 올린다. 화면 스레드에서만 바꾼다. */
  private int refreshSeq;

  public static void show(Project project, DbConfig c, String schema, String table) {
    show(project, c, schema, table, null);
  }

  /** dir 은 프로젝트 창에서 고른 패키지 폴더(없으면 null): 그 폴더의 백엔드 · 패키지로 연다. */
  public static void show(Project project, DbConfig c, String schema, String table, @Nullable VirtualFile dir) {
    new Task.Backgroundable(project, EiDbBundle.message("validation.progress", table), true) {
      @Override
      public void run(@NotNull ProgressIndicator indicator) {
        try {
          Connection conn = DbSessions.get(project).connection(c);
          List<Meta.Column> cols = Meta.columns(conn, c, schema, table);
          Targets.Backends backends = ReadAction.compute(() -> Targets.backends(project, dir));
          String pkg = ReadAction.compute(() -> Targets.packageOf(project, dir));
          ApplicationManager.getApplication().invokeLater(() -> {
            if (project.isDisposed()) return;
            if (cols.isEmpty()) {
              Notify.error(project, EiDbBundle.message("mapper.no.columns", schema + "." + table));
              return;
            }
            new MapperDialog(project, c, schema, table, cols, backends, pkg).show();
          });
        } catch (ProcessCanceledException e) {
          throw e;
        } catch (Exception e) {
          Notify.error(project, EiDbBundle.message("validation.read.failed", table, e.getMessage()));
        } finally {
          // 자동 커밋 끔 PostgreSQL 에서 메타 읽기가 연 트랜잭션을 닫는다(idle in transaction 으로 남지 않게).
          DbSessions.get(project).endReadTransaction(c);
        }
      }
    }.queue();
  }

  private MapperDialog(Project project, DbConfig c, String schema, String table, List<Meta.Column> cols, Targets.Backends backends, @Nullable String pkg) {
    super(project, true);
    this.project = project;
    this.config = c;
    this.table = table;
    this.cols = cols;
    this.backends = backends.list();
    Targets.Backend first = Targets.pick(backends, PropertiesComponent.getInstance(project).getValue(Targets.KEY_BACKEND));
    String entity = Names.pascal(table);
    useBackend(first);
    if (pkg != null) mapperField.setText(mapperPackage(pkg) + "." + Names.simple(mapperField.getText().strip()));
    for (Targets.Backend b : this.backends) backendBox.addItem(b.name());
    backendBox.setSelectedItem(first.name());
    backendBox.addActionListener(e -> {
      int i = backendBox.getSelectedIndex();
      if (i >= 0 && !this.backends.get(i).roots().equals(roots)) useBackend(this.backends.get(i));
    });
    dtoField.setText(entity + "Dto");
    setTitle(EiDbBundle.message("mapper.title", table, c.name, schema));
    setOKButtonText(EiDbBundle.message("common.generate"));
    setCancelButtonText(EiDbBundle.message("common.cancel"));
    refreshTimer.setRepeats(false);
    init();
    startRefresh();
  }

  @Override
  protected @Nullable String getDimensionServiceKey() { return DIMENSION_KEY; }

  @Override
  public Dimension getInitialSize() { return Ui.firstSize(FIRST_WIDTH_RATIO, FIRST_HEIGHT_RATIO); }

  @Override
  protected JComponent createCenterPanel() {
    xmlPreview = new Preview(project, "xml", getDisposable());
    interfacePreview = new Preview(project, "java", getDisposable());
    dtoPreview = new Preview(project, "java", getDisposable());
    tabs.addTab("XML", xmlPreview.component());
    tabs.addTab(EiDbBundle.message("mapper.tab.interface"), interfacePreview.component());
    tabs.addTab("DTO", dtoPreview.component());
    tabs.addChangeListener(e -> refresh());

    for (JBTextField f : List.of(mapperField, xmlField, dtoField)) {
      f.setFont(Ui.mono());
      Ui.onChange(f, this::refresh);
    }
    for (JBCheckBox b : List.of(makeInterface, makeDto, cdata, where11, sqlComments, updateIf)) b.addActionListener(e -> refresh());

    JPanel dtoRow = new JPanel(new BorderLayout(JBUI.scale(12), 0));
    dtoRow.add(dtoField, BorderLayout.CENTER);
    dtoRow.add(makeDto, BorderLayout.EAST);

    JPanel left = FormBuilder.createFormBuilder()
        .addLabeledComponent(EiDbBundle.message("feature.backend"), backendBox, true)
        .addLabeledComponent(EiDbBundle.message("mapper.interface"), mapperField, true)
        .addComponent(makeInterface)
        .addLabeledComponent(EiDbBundle.message("mapper.xml.location"), xmlField, true)
        .addLabeledComponent("DTO", dtoRow, true)
        .addLabeledComponent(EiDbBundle.message("mapper.result"), resultRow, true)
        .addLabeledComponent(EiDbBundle.message("mapper.statements"), statements(), true)
        .addLabeledComponent(EiDbBundle.message("mapper.style"), stack(cdata, where11, sqlComments, updateIf), true)
        .addLabeledComponentFillVertically(EiDbBundle.message("mapper.columns.label", table, cols.size()), columnTable())
        .getPanel();
    left.setBorder(JBUI.Borders.emptyRight(12));

    JPanel head = new JPanel(new FlowLayout(FlowLayout.RIGHT, JBUI.scale(8), 0));
    fileLabel.setFont(Ui.mono());
    fileLabel.setForeground(Ui.muted());
    head.add(fileLabel);
    head.add(badge);
    JPanel right = new JPanel(new BorderLayout(0, JBUI.scale(6)));
    right.add(head, BorderLayout.NORTH);
    right.add(tabs, BorderLayout.CENTER);
    right.setBorder(JBUI.Borders.emptyLeft(12));

    return Ui.split("mapper", SPLIT, left, right);
  }

  @Override
  protected JPanel createSouthAdditionalPanel() {
    JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
    JBLabel note = new JBLabel(EiDbBundle.message("mapper.append.note"), AllIcons.General.Information, JBLabel.LEFT);
    note.setForeground(Ui.muted());
    p.add(note);
    return p;
  }

  private JComponent statements() {
    MapperGen probe = gen();
    JPanel p = new JPanel();
    p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
    for (MapperGen.Kind k : MapperGen.Kind.values()) {
      JBCheckBox box = new JBCheckBox(k == MapperGen.Kind.RESULT_MAP ? "resultMap " + probe.id(k) : probe.id(k), k != MapperGen.Kind.DELETE && k != MapperGen.Kind.MERGE && k != MapperGen.Kind.RESULT_MAP);
      box.setFont(Ui.mono());
      String hint = switch (k) {
        case LIST -> EiDbBundle.message("mapper.hint.list");
        case ONE -> "PK";
        case INSERT -> EiDbBundle.message("mapper.hint.insert");
        case UPDATE -> EiDbBundle.message("mapper.hint.update");
        case DELETE -> EiDbBundle.message("mapper.hint.delete");
        case MERGE -> EiDbBundle.message("mapper.hint.merge");
        case RESULT_MAP -> EiDbBundle.message("mapper.hint.result.map");
      };
      if (!probe.possible(k)) {
        box.setSelected(false);
        box.setEnabled(false);
        hint = EiDbBundle.message(probe.hasPk() ? "mapper.hint.no.columns" : "mapper.hint.no.pk");
      }
      box.addActionListener(e -> refresh());
      kindBoxes.put(k, box);
      JBLabel h = new JBLabel(hint);
      h.setForeground(Ui.muted());
      JPanel row = new JPanel(new BorderLayout());
      row.add(box, BorderLayout.CENTER);
      row.add(h, BorderLayout.EAST);
      (k == MapperGen.Kind.RESULT_MAP ? resultRow : p).add(row);
    }
    return p;
  }

  private static JComponent stack(JComponent... items) {
    JPanel p = new JPanel();
    p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
    for (JComponent c : items) p.add(c);
    return p;
  }

  private JComponent columnTable() {
    DefaultTableModel model = new DefaultTableModel(new Object[] {"", EiDbBundle.message("common.col.column"), EiDbBundle.message("common.col.type"), EiDbBundle.message("common.col.comment")}, 0) {
      @Override
      public boolean isCellEditable(int row, int column) { return false; }
    };
    for (Meta.Column c : cols) model.addRow(new Object[] {c.pk() ? "PK" : c.fk() ? "FK" : "", c.name(), c.typeLabel(), c.comment()});
    JBTable t = new JBTable(model);
    t.setShowGrid(false);
    t.getTableHeader().setVisible(false);
    t.setTableHeader(null);
    Ui.fitColumn(t, 0, TAG_SAMPLE);
    t.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
      @Override
      public Component getTableCellRendererComponent(JTable table, Object value, boolean selected, boolean focus, int row, int column) {
        super.getTableCellRendererComponent(table, value, selected, false, row, column);
        setFont(column == 1 || column == 2 ? Ui.mono() : table.getFont());
        if (!selected) {
          setForeground(column == 0 ? ("PK".equals(value) ? Ui.PK : Ui.FK) : column == 1 ? table.getForeground() : Ui.muted());
        }
        return this;
      }
    });
    JBScrollPane sp = new JBScrollPane(t);
    sp.setBorder(JBUI.Borders.empty());
    return sp;
  }

  // ---- 생성 ----

  private Set<MapperGen.Kind> kinds() {
    Set<MapperGen.Kind> out = EnumSet.noneOf(MapperGen.Kind.class);
    for (Map.Entry<MapperGen.Kind, JBCheckBox> e : kindBoxes.entrySet()) if (e.getValue().isSelected()) out.add(e.getKey());
    return out;
  }

  /** DTO 칸에 점이 있으면 FQN 그대로, 아니면 매퍼 패키지의 층 마디(mapper 등)를 dto 로 바꾼 패키지. */
  private String dtoType() {
    String dto = dtoField.getText().strip();
    if (dto.contains(".")) return dto;
    String pkg = Names.packageOf(mapperField.getText().strip());
    String layer = Names.simple(pkg);
    String base = Targets.LAYER_SEGMENTS.contains(layer) ? Names.packageOf(pkg) : pkg;
    return base.isEmpty() ? DTO_PACKAGE + "." + dto : base + "." + DTO_PACKAGE + "." + dto;
  }

  private MapperGen gen() {
    MapperGen.Options o = new MapperGen.Options(cdata.isSelected(), where11.isSelected(),
                                                sqlComments.isSelected(), updateIf.isSelected(), config.kind);
    return new MapperGen(table, cols, mapperField.getText().strip(), dtoType(), o);
  }

  /** 고른 패키지가 매퍼 층 이름(mapper 등)으로 끝나면 그대로, 다른 층(service 등)이면 그 기능 패키지 아래 mapper. */
  static String mapperPackage(String pkg) {
    return Targets.LAYER_SEGMENTS.contains(Names.simple(pkg)) ? pkg : Targets.featurePackage(pkg) + MAPPER_SEGMENT;
  }

  /** 이 백엔드에 만든다: 매퍼 인터페이스 · XML 위치를 그 백엔드 기준으로 다시 채운다. */
  private void useBackend(Targets.Backend b) {
    roots = b.roots();
    String entity = Names.pascal(table);
    mapperField.setText(roots.basePackage() + ".mapper." + entity + "Mapper");
    xmlField.setText(roots.rel(roots.resources() + "/mapper/" + table.toLowerCase(Locale.ROOT) + "/" + entity + "Mapper.xml"));
  }

  private void refresh() {
    refreshTimer.restart();
  }

  private record Inputs(MapperGen gen, Set<MapperGen.Kind> kinds, String xml, String mapper, String dtoType,
                        boolean makeInterface, boolean makeDto, int tab) {}

  /** error 가 있으면 경로가 잘못돼 미리보기를 바꾸지 않는다. */
  private record Shown(String xml, String itf, String dto, String path, boolean exists, String error) {}

  /** 입력은 화면 스레드에서 모으고, 파일 읽기 · 합치기는 백그라운드에서 한 뒤 결과를 화면에 넣는다. */
  private void startRefresh() {
    if (xmlPreview == null || kindBoxes.isEmpty() || isDisposed()) return;
    Inputs in = new Inputs(gen(), kinds(), xmlField.getText(), mapperField.getText().strip(), dtoType(),
                           makeInterface.isSelected(), makeDto.isSelected(), tabs.getSelectedIndex());
    int seq = ++refreshSeq;
    ApplicationManager.getApplication().executeOnPooledThread(() -> {
      Shown shown = ReadAction.compute(() -> compute(in));
      ApplicationManager.getApplication().invokeLater(() -> {
        if (seq == refreshSeq && !isDisposed()) apply(shown);
      }, ModalityState.any());
    });
  }

  private Shown compute(Inputs in) {
    try {
      MapperGen g = in.gen();
      Set<MapperGen.Kind> kinds = in.kinds();
      String xmlPath = roots.abs(in.xml());
      String xmlExisting = readQuietly(xmlPath);
      String xml = xmlExisting == null ? g.xmlFile(kinds) : addedOnly(g.xmlBlocks(kinds), Merge.xml(xmlExisting, g.xmlBlocks(kinds)));
      String itfPath = roots.javaFile(in.mapper());
      String itfExisting = readQuietly(itfPath);
      String itf;
      if (!in.makeInterface()) {
        itf = EiDbBundle.message("mapper.preview.no.interface");
      } else if (itfExisting == null) {
        itf = g.interfaceFile(kinds);
      } else {
        itf = addedOnly(g.methods(kinds), Merge.java(itfExisting, g.methods(kinds), g.interfaceImports(kinds)));
      }
      String dtoPath = roots.javaFile(in.dtoType());
      boolean dtoExists = Targets.exists(dtoPath);
      String dto;
      if (!in.makeDto()) {
        dto = EiDbBundle.message("mapper.preview.no.dto");
      } else if (dtoExists) {
        dto = EiDbBundle.message("mapper.preview.dto.exists", roots.rel(dtoPath));
      } else {
        dto = g.dtoFile();
      }
      int tab = in.tab();
      String path = tab == 0 ? xmlPath : tab == 1 ? itfPath : dtoPath;
      boolean exists = tab == 0 ? xmlExisting != null : tab == 1 ? itfExisting != null : dtoExists;
      return new Shown(xml, itf, dto, path, exists, null);
    } catch (InvalidPathException e) {
      return new Shown(null, null, null, null, false, EiDbBundle.message("mapper.bad.path"));
    }
  }

  private void apply(Shown s) {
    if (s.error() != null) {
      fileLabel.setText(s.error());
      badge.setText("");
      return;
    }
    xmlPreview.setText(s.xml());
    interfacePreview.setText(s.itf());
    dtoPreview.setText(s.dto());
    fileLabel.setText(s.path().substring(s.path().lastIndexOf('/') + 1));
    badge.setText(EiDbBundle.message(s.exists() ? "mapper.badge.existing" : "mapper.badge.new"));
    badge.setForeground(s.exists() ? Ui.muted() : Ui.SUCCESS);
  }

  /** 운영체제가 받지 않는 글자(윈도의 < > : " | ? * 등)가 있으면 거짓. */
  private boolean validPath(String path) {
    try {
      Path.of(roots.abs(path));
      return true;
    } catch (InvalidPathException e) {
      return false;
    }
  }

  /** 있는 파일에는 덧붙을 블록만 보여 준다. */
  private static String addedOnly(List<MapperGen.Block> blocks, Merge.Result r) {
    if (r.text() == null) return EiDbBundle.message("mapper.preview.no.place");
    StringBuilder b = new StringBuilder();
    if (!r.skipped().isEmpty()) b.append(EiDbBundle.message("mapper.preview.skipped", String.join(", ", r.skipped()))).append('\n');
    for (MapperGen.Block bl : blocks) if (r.added().contains(bl.id())) b.append(bl.text()).append('\n');
    return r.added().isEmpty() ? b.append(EiDbBundle.message("mapper.preview.nothing") + "\n").toString() : b.toString();
  }

  /** 미리보기용. 못 읽으면 새 파일로 보이게 null(실제 쓰기 때 다시 읽어 실패를 알린다). */
  private static String readQuietly(String path) {
    try {
      return Targets.read(path);
    } catch (IOException e) {
      return null;
    }
  }

  @Override
  protected ValidationInfo doValidate() {
    if (!FQN.matcher(mapperField.getText().strip()).matches()) return new ValidationInfo(EiDbBundle.message("mapper.interface.invalid"), mapperField);
    if (!xmlField.getText().strip().endsWith(".xml")) return new ValidationInfo(EiDbBundle.message("mapper.xml.invalid"), xmlField);
    if (!validPath(xmlField.getText())) return new ValidationInfo(EiDbBundle.message("mapper.bad.path.sentence"), xmlField);
    if (!FQN.matcher(dtoField.getText().strip()).matches()) return new ValidationInfo(EiDbBundle.message("mapper.dto.invalid"), dtoField);
    if (kinds().isEmpty()) return new ValidationInfo(EiDbBundle.message("mapper.no.statements"));
    return null;
  }

  @Override
  protected void dispose() {
    refreshTimer.stop();
    super.dispose();
  }

  @Override
  protected void doOKAction() {
    MapperGen g = gen();
    Set<MapperGen.Kind> kinds = kinds();
    List<Targets.Job> jobs = new ArrayList<>();
    List<String> report = new ArrayList<>();
    String xmlPath = roots.abs(xmlField.getText());
    try {
      String xml = Targets.read(xmlPath);
      if (xml == null) {
        jobs.add(new Targets.Job(xmlPath, g.xmlFile(kinds), false));
        report.add(EiDbBundle.message("common.file.created", roots.rel(xmlPath)));
      } else {
        Merge.Result r = Merge.xml(xml, g.xmlBlocks(kinds));
        if (r.text() == null) {
          setErrorText(EiDbBundle.message("common.no.mapper.end", roots.rel(xmlPath)), xmlField);
          return;
        }
        jobs.add(new Targets.Job(xmlPath, r.text(), !r.added().isEmpty()));
        report.add(summary(roots.rel(xmlPath), r));
      }
      if (makeInterface.isSelected()) {
        String itfPath = roots.javaFile(mapperField.getText().strip());
        String itf = Targets.read(itfPath);
        if (itf == null) {
          jobs.add(new Targets.Job(itfPath, g.interfaceFile(kinds), false));
          report.add(EiDbBundle.message("common.file.created", roots.rel(itfPath)));
        } else {
          Merge.Result r = Merge.java(itf, g.methods(kinds), g.interfaceImports(kinds));
          if (r.text() == null) {
            setErrorText(EiDbBundle.message("mapper.no.closing.brace", roots.rel(itfPath)), mapperField);
            return;
          }
          jobs.add(new Targets.Job(itfPath, r.text(), !r.added().isEmpty()));
          report.add(summary(roots.rel(itfPath), r));
        }
      }
      if (makeDto.isSelected()) {
        String dtoPath = roots.javaFile(dtoType());
        if (!Targets.exists(dtoPath)) report.add(EiDbBundle.message("common.file.created", roots.rel(dtoPath)));
        jobs.add(new Targets.Job(dtoPath, g.dtoFile(), false));
      }
      Targets.write(project, EiDbBundle.message("mapper.command"), jobs);
      PropertiesComponent.getInstance(project).setValue(Targets.KEY_BACKEND, (String) backendBox.getSelectedItem());
      super.doOKAction();
      Targets.open(project, xmlPath);
      Notify.info(project, String.join("\n", report));
    } catch (IOException e) {
      setErrorText(EiDbBundle.message("common.write.failed", e.getMessage()));
    }
  }

  private static String summary(String file, Merge.Result r) {
    String s = EiDbBundle.message("mapper.summary", file, r.added().size());
    return r.skipped().isEmpty() ? s : s + EiDbBundle.message("mapper.summary.skipped", String.join(", ", r.skipped()));
  }
}
