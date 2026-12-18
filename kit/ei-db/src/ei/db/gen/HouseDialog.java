package ei.db.gen;

import com.intellij.icons.AllIcons;
import com.intellij.ide.util.PropertiesComponent;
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
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTabbedPane;
import com.intellij.ui.components.JBTextField;
import com.intellij.ui.table.JBTable;
import com.intellij.util.concurrency.AppExecutorUtil;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBUI;
import ei.db.DbConfig;
import ei.db.DbSessions;
import ei.db.EiDbBundle;
import ei.db.Meta;
import ei.db.Notify;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JTable;
import javax.swing.Timer;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 표 하나로 당사 방식의 기능 묶음(HouseGen 의 10개 파일)을 만든다.
 * 이미 있는 파일은 건드리지 않고 건너뛴다. 모듈 패키지 · XML 폴더는 프로젝트마다 마지막 값을 기억한다.
 */
public final class HouseDialog extends DialogWrapper {

  private static final Pattern CLASS_NAME = Pattern.compile("[A-Z][A-Za-z0-9]*");
  private static final Pattern URL = Pattern.compile("(/[A-Za-z0-9_.\\-]+)+");
  /** 당사 기본 패키지(예: com.example.plm)와 앱 이름(예: abc). 당사 공통 클래스 import 를 이 두 값으로 만든다. */
  private static final Pattern PACKAGE = Pattern.compile("[a-z_][a-z0-9_]*(\\.[a-z_][a-z0-9_]*)*");
  private static final Pattern APP = Pattern.compile("[a-z][a-z0-9]*");
  /** 백엔드마다 기억하는 값(키 뒤에 「.백엔드 이름」). */
  private static final String KEY_BASE = "ei.db.house.base";
  private static final String KEY_APP = "ei.db.house.app";
  private static final String KEY_MODULE = "ei.db.house.module";
  private static final String KEY_XML_DIR = "ei.db.house.xmlDir";
  private static final String MAPPER_DIR = "/mapper/";
  private static final String XML_SUFFIX = "Mapper.xml";
  /** 왼쪽 칸 처음 비율(끌어 바꾼 비율은 기억한다). */
  private static final float SPLIT = 0.41f;
  private static final double FIRST_WIDTH_RATIO = 0.79;
  private static final double FIRST_HEIGHT_RATIO = 0.76;
  private static final String TAG_SAMPLE = "PK";
  private static final String DIMENSION_KEY = "ei.db.gen.HouseDialog";
  private static final int REFRESH_DELAY_MS = 300;
  private static final int COL_SEARCH = 0;
  private static final int COL_TAG = 1;
  private static final int COL_NAME = 2;
  private static final int COL_TYPE = 3;
  private static final HouseGen.Out[] OUTS = HouseGen.Out.values();

  private final Project project;
  private final String table;
  private final List<Meta.Column> cols;
  private final List<Targets.Backend> backends;
  private Targets.Roots roots;
  private final ComboBox<String> backendBox = new ComboBox<>();

  private final JBTextField baseField = new JBTextField();
  private final JBTextField appField = new JBTextField();
  /** 기본 패키지 · 앱 이름을 바꾸기 전 값. 패키지 · 이름 칸이 그 값으로 만든 기본값 그대로면 새 값으로 따라 바꾼다. */
  private String lastBase;
  private String lastApp;
  private final JBTextField moduleField = new JBTextField();
  private final JBTextField nameField = new JBTextField();
  private final JBTextField urlField = new JBTextField();
  private final JBTextField menuField = new JBTextField();
  private final JBTextField xmlField = new JBTextField();
  private DefaultTableModel columnModel;

  private final JBTabbedPane tabs = new JBTabbedPane();
  private final JBLabel fileLabel = new JBLabel();
  private final JBLabel badge = new JBLabel();
  private final Map<HouseGen.Out, Preview> previews = new EnumMap<>(HouseGen.Out.class);
  /** 출력마다 쓸 절대 경로와 이미 있는지. */
  private final Map<HouseGen.Out, Plan> shown = new EnumMap<>(HouseGen.Out.class);
  private final Timer refreshTimer = new Timer(REFRESH_DELAY_MS, e -> doRefresh());
  /** 늦게 끝난 이전 계산이 새 결과를 덮지 않게 매번 올린다. 화면 스레드에서만 바꾼다. */
  private int refreshSeq;

  private record Plan(String path, boolean exists) {}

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
            new HouseDialog(project, c, schema, table, cols, backends, pkg).show();
          });
        } catch (ProcessCanceledException e) {
          throw e;
        } catch (Exception e) {
          Notify.error(project, EiDbBundle.message("validation.read.failed", table, e.getMessage()));
        } finally {
          // 자동 커밋 끔 PostgreSQL 에서 메타 읽기가 연 트랜잭션을 닫는다.
          DbSessions.get(project).endReadTransaction(c);
        }
      }
    }.queue();
  }

  private HouseDialog(Project project, DbConfig c, String schema, String table, List<Meta.Column> cols, Targets.Backends backends, @Nullable String pkg) {
    super(project, true);
    this.project = project;
    this.table = table;
    this.cols = cols;
    this.backends = backends.list();
    Targets.Backend first = Targets.pick(backends, PropertiesComponent.getInstance(project).getValue(Targets.KEY_BACKEND));
    for (Targets.Backend b : this.backends) backendBox.addItem(b.name());
    backendBox.setSelectedItem(first.name());
    useBackend(first);
    if (pkg != null) {
      String module = Targets.featurePackage(pkg);
      moduleField.setText(module);
      xmlField.setText(roots.rel(roots.resources() + MAPPER_DIR + Names.simple(module)));
    }
    String core = HouseGen.coreName(table, appField.getText().strip());
    nameField.setText(Names.pascal(core));
    urlField.setText("/" + Names.simple(moduleField.getText().strip()) + HouseGen.defaultUrl(core));
    menuField.getEmptyText().setText(EiDbBundle.message("house.menu.empty"));
    backendBox.addActionListener(e -> {
      int i = backendBox.getSelectedIndex();
      if (i >= 0 && !this.backends.get(i).roots().equals(roots)) useBackend(this.backends.get(i));
    });
    setTitle(EiDbBundle.message("house.title", table, c.name, schema));
    setOKButtonText(EiDbBundle.message("common.generate"));
    setCancelButtonText(EiDbBundle.message("common.cancel"));
    refreshTimer.setRepeats(false);
    init();
    doRefresh();
  }

  /**
   * 이 백엔드에 만든다: 기본 패키지 · 앱 이름 · 패키지 · XML 폴더를 이 백엔드에 기억한 값으로 다시 채운다.
   * 기억한 값이 없으면 기본 패키지는 IDE 전체에 남은 값(옛 설정 화면), 그것도 없으면 소스 폴더에서 짐작한 패키지.
   */
  private void useBackend(Targets.Backend b) {
    roots = b.roots();
    PropertiesComponent props = PropertiesComponent.getInstance(project);
    PropertiesComponent ide = PropertiesComponent.getInstance();
    String suffix = "." + b.name();
    String base = props.getValue(KEY_BASE + suffix, ide.getValue(KEY_BASE, roots.basePackage()));
    String app = props.getValue(KEY_APP + suffix, ide.getValue(KEY_APP, ""));
    baseField.setText(base);
    appField.setText(app);
    lastBase = base;
    lastApp = app;
    String module = props.getValue(KEY_MODULE + suffix, moduleOf(base, app));
    moduleField.setText(module);
    xmlField.setText(props.getValue(KEY_XML_DIR + suffix, roots.rel(roots.resources() + MAPPER_DIR + Names.simple(module))));
    refresh();
  }

  private static String moduleOf(String base, String app) {
    return app.isEmpty() ? base : base + "." + app;
  }

  /** 패키지 칸이 옛 기본 패키지 · 앱 이름으로 시작하면 새 값으로, 이름 칸이 옛 앱 이름으로 짐작한 그대로면 새 짐작으로 바꾼다. */
  private void followBase() {
    String base = baseField.getText().strip();
    String app = appField.getText().strip();
    String oldHead = moduleOf(lastBase, lastApp);
    String module = moduleField.getText().strip();
    if (module.equals(oldHead) || module.startsWith(oldHead + ".")) {
      moduleField.setText(moduleOf(base, app) + module.substring(oldHead.length()));
    }
    if (nameField.getText().strip().equals(Names.pascal(HouseGen.coreName(table, lastApp)))) {
      nameField.setText(Names.pascal(HouseGen.coreName(table, app)));
    }
    lastBase = base;
    lastApp = app;
  }

  @Override
  protected @Nullable String getDimensionServiceKey() { return DIMENSION_KEY; }

  @Override
  public Dimension getInitialSize() { return Ui.firstSize(FIRST_WIDTH_RATIO, FIRST_HEIGHT_RATIO); }

  @Override
  protected JComponent createCenterPanel() {
    for (HouseGen.Out o : OUTS) {
      Preview p = new Preview(project, o == HouseGen.Out.XML ? "xml" : "java", getDisposable());
      previews.put(o, p);
      tabs.addTab(tabTitle(o), p.component());
    }
    tabs.addChangeListener(e -> showHead());
    baseField.getEmptyText().setText(EiDbBundle.message("house.settings.base.empty"));
    appField.getEmptyText().setText(EiDbBundle.message("house.settings.app.empty"));
    for (JBTextField f : List.of(baseField, appField, moduleField, nameField, urlField, xmlField)) f.setFont(Ui.mono());
    for (JBTextField f : List.of(baseField, appField, moduleField, nameField, urlField, menuField, xmlField)) Ui.onChange(f, this::refresh);
    Ui.onChange(baseField, this::followBase);
    Ui.onChange(appField, this::followBase);

    FormBuilder form = FormBuilder.createFormBuilder()
        .addLabeledComponent(EiDbBundle.message("feature.backend"), backendBox, true)
        .addLabeledComponent(EiDbBundle.message("house.settings.base"), baseField, true)
        .addLabeledComponent(EiDbBundle.message("house.settings.app"), appField, true)
        .addLabeledComponent(EiDbBundle.message("house.module"), moduleField, true)
        .addLabeledComponent(EiDbBundle.message("house.name"), nameField, true)
        .addLabeledComponent(EiDbBundle.message("feature.base.url"), urlField, true)
        .addLabeledComponent(EiDbBundle.message("house.menu"), menuField, true)
        .addLabeledComponent(EiDbBundle.message("house.xml.dir"), xmlField, true);
    if (!gen().canMake()) {
      JBLabel warn = new JBLabel(EiDbBundle.message("house.cannot.make"), AllIcons.General.Warning, JBLabel.LEFT);
      warn.setForeground(Ui.muted());
      form.addComponent(warn);
    }
    JPanel left = form
        .addLabeledComponentFillVertically(EiDbBundle.message("feature.columns.label", table, cols.size()), columnTable())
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
    return Ui.split("house", SPLIT, left, right);
  }

  private static String tabTitle(HouseGen.Out o) {
    return switch (o) {
      case CONTROLLER -> "Controller";
      case VIEW_MODEL -> "ViewModel";
      case SAVE_REQUEST -> "SaveRequest";
      case SERVICE -> "Service";
      case TRX_SERVICE -> "TrxService";
      case SAVE_ARGS -> "SaveArgs";
      case ENTITY -> "Entity";
      case CRITERIA -> "SearchCriteria";
      case MAPPER -> "Mapper";
      case XML -> "XML";
    };
  }

  @Override
  protected JPanel createSouthAdditionalPanel() {
    JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
    JBLabel note = new JBLabel(EiDbBundle.message("house.skip.note"), AllIcons.General.Information, JBLabel.LEFT);
    note.setForeground(Ui.muted());
    p.add(note);
    return p;
  }

  private JComponent columnTable() {
    columnModel = new DefaultTableModel(new Object[] {EiDbBundle.message("feature.col.search"), "", EiDbBundle.message("common.col.column"), EiDbBundle.message("common.col.type")}, 0) {
      @Override
      public boolean isCellEditable(int row, int column) { return column == COL_SEARCH; }

      @Override
      public Class<?> getColumnClass(int column) { return column == COL_SEARCH ? Boolean.class : Object.class; }
    };
    for (Meta.Column c : cols) columnModel.addRow(new Object[] {false, c.pk() ? "PK" : c.fk() ? "FK" : "", c.name(), c.typeLabel()});
    columnModel.addTableModelListener(e -> refresh());
    JBTable t = new JBTable(columnModel);
    t.setShowGrid(false);
    Ui.fitColumn(t, COL_SEARCH, "");
    Ui.fitColumn(t, COL_TAG, TAG_SAMPLE);
    Ui.rememberColumns(t, DIMENSION_KEY);
    t.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
      @Override
      public Component getTableCellRendererComponent(JTable table, Object value, boolean selected, boolean focus, int row, int column) {
        super.getTableCellRendererComponent(table, value, selected, false, row, column);
        setFont(column == COL_NAME || column == COL_TYPE ? Ui.mono() : table.getFont());
        if (!selected) {
          setForeground(column == COL_TAG ? ("PK".equals(value) ? Ui.PK : Ui.FK) : column == COL_NAME ? table.getForeground() : Ui.muted());
        }
        return this;
      }
    });
    JBScrollPane sp = new JBScrollPane(t);
    sp.setBorder(JBUI.Borders.empty());
    return Ui.withCheckAll(columnModel, COL_SEARCH, sp);
  }

  // ---- 생성 ----

  private Set<String> searchColumns() {
    Set<String> out = new HashSet<>();
    if (columnModel == null) return out;
    for (int i = 0; i < columnModel.getRowCount(); i++) {
      if (Boolean.TRUE.equals(columnModel.getValueAt(i, COL_SEARCH))) out.add((String) columnModel.getValueAt(i, COL_NAME));
    }
    return out;
  }

  private String url() {
    String u = urlField.getText().strip();
    while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
    return u;
  }

  private HouseGen gen() {
    return new HouseGen(new HouseGen.Spec(table, cols, baseField.getText().strip(), appField.getText().strip(), moduleField.getText().strip(), nameField.getText().strip(),
                                          url(), menuField.getText().strip(), searchColumns()));
  }

  private String path(HouseGen g, HouseGen.Out o) {
    if (o == HouseGen.Out.XML) return roots.abs(xmlField.getText().strip() + "/" + nameField.getText().strip() + XML_SUFFIX);
    return roots.javaFile(g.type(o));
  }

  private void refresh() {
    refreshTimer.restart();
  }

  /** 미리보기를 다시 만든다. 경로는 화면 스레드에서, 파일이 있는지는 백그라운드 읽기 동작에서 본다. */
  private void doRefresh() {
    if (previews.isEmpty() || isDisposed()) return;
    int seq = ++refreshSeq;
    HouseGen g = gen();
    if (!g.canMake()) {
      for (HouseGen.Out o : OUTS) previews.get(o).setText("// " + EiDbBundle.message("house.cannot.make"));
      shown.clear();
      showHead();
      return;
    }
    Map<HouseGen.Out, String> paths = new EnumMap<>(HouseGen.Out.class);
    Map<HouseGen.Out, String> texts = new EnumMap<>(HouseGen.Out.class);
    try {
      for (HouseGen.Out o : OUTS) {
        paths.put(o, path(g, o));
        texts.put(o, g.file(o));
      }
    } catch (InvalidPathException e) {
      shown.clear();
      fileLabel.setText(EiDbBundle.message("mapper.bad.path"));
      badge.setText("");
      return;
    }
    ReadAction.nonBlocking(() -> {
          Map<HouseGen.Out, Plan> out = new EnumMap<>(HouseGen.Out.class);
          for (HouseGen.Out o : OUTS) out.put(o, new Plan(paths.get(o), Targets.exists(paths.get(o))));
          return out;
        })
        .expireWith(getDisposable())
        .finishOnUiThread(ModalityState.any(), plans -> {
          if (seq != refreshSeq) return;
          shown.clear();
          shown.putAll(plans);
          for (HouseGen.Out o : OUTS) {
            previews.get(o).setText(plans.get(o).exists() ? "// " + EiDbBundle.message("house.exists.skipped", roots.rel(paths.get(o))) : texts.get(o));
          }
          showHead();
        })
        .submit(AppExecutorUtil.getAppExecutorService());
  }

  private void showHead() {
    Plan p = shown.get(OUTS[tabs.getSelectedIndex()]);
    if (p == null) {
      fileLabel.setText("");
      badge.setText("");
      return;
    }
    fileLabel.setText(p.path().substring(p.path().lastIndexOf('/') + 1));
    badge.setText(EiDbBundle.message(p.exists() ? "feature.badge.existing.skipped" : "mapper.badge.new"));
    badge.setForeground(p.exists() ? Ui.muted() : Ui.SUCCESS);
  }

  @Override
  protected ValidationInfo doValidate() {
    HouseGen g = gen();
    if (!g.canMake()) return new ValidationInfo(EiDbBundle.message("house.cannot.make"));
    if (!PACKAGE.matcher(baseField.getText().strip()).matches()) return new ValidationInfo(EiDbBundle.message("house.settings.base.invalid"), baseField);
    if (!APP.matcher(appField.getText().strip()).matches()) return new ValidationInfo(EiDbBundle.message("house.settings.app.invalid"), appField);
    if (!PACKAGE.matcher(moduleField.getText().strip()).matches()) return new ValidationInfo(EiDbBundle.message("house.module.invalid"), moduleField);
    if (!CLASS_NAME.matcher(nameField.getText().strip()).matches()) return new ValidationInfo(EiDbBundle.message("house.name.invalid"), nameField);
    if (!URL.matcher(url()).matches()) return new ValidationInfo(EiDbBundle.message("feature.url.invalid"), urlField);
    if (xmlField.getText().strip().isEmpty() || !roots.valid(xmlField.getText().strip() + "/" + XML_SUFFIX)) {
      return new ValidationInfo(EiDbBundle.message("mapper.bad.path.sentence"), xmlField);
    }
    return null;
  }

  @Override
  protected void dispose() {
    refreshTimer.stop();
    super.dispose();
  }

  /** 없는 파일만 한 번에 만든다. 있는 파일은 건너뛰고 알린다. */
  @Override
  protected void doOKAction() {
    HouseGen g = gen();
    List<Targets.Job> jobs = new ArrayList<>();
    List<String> report = new ArrayList<>();
    try {
      for (HouseGen.Out o : OUTS) {
        String path = path(g, o);
        String rel = roots.rel(path);
        if (Targets.exists(path)) {
          report.add(EiDbBundle.message("house.exists.skipped", rel));
          continue;
        }
        jobs.add(new Targets.Job(path, g.file(o), false));
        report.add(EiDbBundle.message("common.file.created", rel));
      }
      Targets.write(project, EiDbBundle.message("house.command"), jobs);
    } catch (IOException | InvalidPathException e) {
      Notify.error(project, EiDbBundle.message("common.write.failed", e.getMessage()));
      return;
    }
    PropertiesComponent props = PropertiesComponent.getInstance(project);
    String suffix = "." + backendBox.getSelectedItem();
    props.setValue(Targets.KEY_BACKEND, (String) backendBox.getSelectedItem());
    props.setValue(KEY_BASE + suffix, baseField.getText().strip());
    props.setValue(KEY_APP + suffix, appField.getText().strip());
    props.setValue(KEY_MODULE + suffix, moduleField.getText().strip());
    props.setValue(KEY_XML_DIR + suffix, xmlField.getText().strip());
    super.doOKAction();
    Targets.open(project, path(g, HouseGen.Out.CONTROLLER));
    Notify.info(project, String.join("\n", report));
  }
}
