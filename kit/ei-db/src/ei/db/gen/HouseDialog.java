package ei.db.gen;

import com.intellij.icons.AllIcons;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.options.ShowSettingsUtil;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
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
  private final Targets.Roots roots;
  private final String base;
  private final String app;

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

  /** 설정(당사 기본 패키지 · 앱 이름)이 비었으면 설정 쪽을 먼저 연다. 그래도 비면 알리고 그만둔다. */
  public static void show(Project project, DbConfig c, String schema, String table) {
    if (!HouseSettings.ready()) {
      ShowSettingsUtil.getInstance().showSettingsDialog(project, HouseSettings.Page.class);
      if (!HouseSettings.ready()) {
        Notify.warning(project, EiDbBundle.message("house.settings.missing"));
        return;
      }
    }
    String base = HouseSettings.base();
    String app = HouseSettings.app();
    new Task.Backgroundable(project, EiDbBundle.message("validation.progress", table), true) {
      @Override
      public void run(@NotNull ProgressIndicator indicator) {
        try {
          Connection conn = DbSessions.get(project).connection(c);
          List<Meta.Column> cols = Meta.columns(conn, c, schema, table);
          Targets.Roots roots = ReadAction.compute(() -> Targets.find(project));
          ApplicationManager.getApplication().invokeLater(() -> {
            if (project.isDisposed()) return;
            if (cols.isEmpty()) {
              Notify.error(project, EiDbBundle.message("mapper.no.columns", schema + "." + table));
              return;
            }
            new HouseDialog(project, c, schema, table, cols, roots, base, app).show();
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

  private HouseDialog(Project project, DbConfig c, String schema, String table, List<Meta.Column> cols, Targets.Roots roots,
                      String base, String app) {
    super(project, true);
    this.project = project;
    this.table = table;
    this.cols = cols;
    this.roots = roots;
    this.base = base;
    this.app = app;
    PropertiesComponent props = PropertiesComponent.getInstance(project);
    String module = props.getValue(KEY_MODULE, base + "." + app);
    String core = HouseGen.coreName(table, app);
    moduleField.setText(module);
    nameField.setText(Names.pascal(core));
    urlField.setText("/" + Names.simple(module) + HouseGen.defaultUrl(core));
    menuField.getEmptyText().setText(EiDbBundle.message("house.menu.empty"));
    xmlField.setText(props.getValue(KEY_XML_DIR, roots.rel(roots.resources() + MAPPER_DIR + Names.simple(module))));
    setTitle(EiDbBundle.message("house.title", table, c.name, schema));
    setOKButtonText(EiDbBundle.message("common.generate"));
    setCancelButtonText(EiDbBundle.message("common.cancel"));
    refreshTimer.setRepeats(false);
    init();
    doRefresh();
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
    for (JBTextField f : List.of(moduleField, nameField, urlField, xmlField)) f.setFont(Ui.mono());
    for (JBTextField f : List.of(moduleField, nameField, urlField, menuField, xmlField)) Ui.onChange(f, this::refresh);

    FormBuilder form = FormBuilder.createFormBuilder()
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
    return sp;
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
    return new HouseGen(new HouseGen.Spec(table, cols, base, app, moduleField.getText().strip(), nameField.getText().strip(),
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
    if (!HouseSettings.PACKAGE.matcher(moduleField.getText().strip()).matches()) return new ValidationInfo(EiDbBundle.message("house.module.invalid"), moduleField);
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
    props.setValue(KEY_MODULE, moduleField.getText().strip());
    props.setValue(KEY_XML_DIR, xmlField.getText().strip());
    super.doOKAction();
    Targets.open(project, path(g, HouseGen.Out.CONTROLLER));
    Notify.info(project, String.join("\n", report));
  }
}
