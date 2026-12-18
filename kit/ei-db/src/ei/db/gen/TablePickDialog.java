package ei.db.gen;

import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.ui.CollectionListModel;
import com.intellij.ui.ColoredListCellRenderer;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.DoubleClickListener;
import com.intellij.ui.ScrollPaneFactory;
import com.intellij.ui.ScrollingUtil;
import com.intellij.ui.SearchTextField;
import com.intellij.ui.SimpleTextAttributes;
import com.intellij.ui.components.JBList;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.ui.FormBuilder;
import ei.db.DbConfig;
import ei.db.DbSessions;
import ei.db.DbSettings;
import ei.db.EiDbBundle;
import ei.db.Meta;
import ei.db.Notify;
import ei.db.SchemaCache;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.ListSelectionModel;
import javax.swing.event.DocumentEvent;
import java.awt.Dimension;
import java.awt.event.MouseEvent;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 프로젝트 창의 패키지에서 뼈대를 만들 때 테이블을 고르는 창: 접속 → 스키마 → 테이블.
 * 테이블 목록은 접속을 바꾸거나 스키마 칸에서 Enter 를 치면 읽고, 거르기 칸에 친 글이 이름 · 설명에 들어간 것만 보인다.
 * 마지막에 고른 접속과 접속마다의 스키마를 프로젝트에 기억한다.
 */
final class TablePickDialog extends DialogWrapper {

  record Picked(DbConfig c, String schema, String table) {}

  private static final String KEY_CONNECTION = "ei.db.gen.pick.connection";
  private static final String KEY_SCHEMA = "ei.db.gen.pick.schema.";
  private static final String DIMENSION_KEY = "ei.db.gen.TablePickDialog";
  private static final double FIRST_WIDTH_RATIO = 0.3;
  private static final double FIRST_HEIGHT_RATIO = 0.55;

  private final Project project;
  private final ComboBox<DbConfig> connectionBox;
  private final JBTextField schemaField = new JBTextField();
  private final SearchTextField filter = new SearchTextField(false);
  private final CollectionListModel<Meta.Table> model = new CollectionListModel<>();
  private final JBList<Meta.Table> list = new JBList<>(model);
  private List<Meta.Table> all = List.of();
  /** 지금 목록을 읽은 스키마(메타 이름): 스키마 칸을 고치고 Enter 를 안 쳐도 목록과 다른 스키마로 넘기지 않는다. */
  private String loadedSchema = "";
  /** 늦게 끝난 이전 읽기가 새 목록을 덮지 않게 매번 올린다. 화면 스레드에서만 바꾼다. */
  private int loadSeq;

  /** 테이블을 고르면 그 자리, 취소 · 접속 없음이면 null. 화면 스레드에서 부른다. */
  static @Nullable Picked pick(Project project, String title) {
    if (DbSettings.getInstance().connections().isEmpty()) {
      Notify.warning(project, EiDbBundle.message("common.no.connection"));
      return null;
    }
    TablePickDialog d = new TablePickDialog(project, title);
    return d.showAndGet() ? d.picked() : null;
  }

  private TablePickDialog(Project project, String title) {
    super(project, true);
    this.project = project;
    List<DbConfig> connections = DbSettings.getInstance().connections();
    connectionBox = new ComboBox<>(connections.toArray(new DbConfig[0]));
    DbConfig remembered = DbSettings.getInstance().find(PropertiesComponent.getInstance(project).getValue(KEY_CONNECTION, ""));
    connectionBox.setSelectedItem(remembered != null ? remembered : connections.get(0));
    list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
    list.setCellRenderer(new ColoredListCellRenderer<>() {
      @Override
      protected void customizeCellRenderer(@NotNull JList<? extends Meta.Table> l, Meta.Table t, int index, boolean selected, boolean focus) {
        append(t.name());
        if (!t.comment().isEmpty()) append("  " + t.comment(), SimpleTextAttributes.GRAYED_ATTRIBUTES);
      }
    });
    new DoubleClickListener() {
      @Override
      protected boolean onDoubleClick(@NotNull MouseEvent e) {
        if (list.getSelectedValue() == null) return false;
        clickDefaultButton();
        return true;
      }
    }.installOn(list);
    filter.addDocumentListener(new DocumentAdapter() {
      @Override
      protected void textChanged(@NotNull DocumentEvent e) { applyFilter(); }
    });
    ScrollingUtil.redirectExpandSelection(list, filter.getTextEditor());
    connectionBox.addActionListener(e -> useConnection());
    schemaField.addActionListener(e -> load());
    setTitle(EiDbBundle.message("pick.title", title));
    setOKButtonText(EiDbBundle.message("pick.ok"));
    setCancelButtonText(EiDbBundle.message("common.cancel"));
    init();
    useConnection();
  }

  @Override
  protected @Nullable String getDimensionServiceKey() { return DIMENSION_KEY; }

  @Override
  public Dimension getInitialSize() { return Ui.firstSize(FIRST_WIDTH_RATIO, FIRST_HEIGHT_RATIO); }

  @Override
  public @Nullable JComponent getPreferredFocusedComponent() { return filter.getTextEditor(); }

  @Override
  protected JComponent createCenterPanel() {
    filter.getTextEditor().getEmptyText().setText(EiDbBundle.message("pick.filter.empty"));
    schemaField.getEmptyText().setText(EiDbBundle.message("pick.schema.empty"));
    return FormBuilder.createFormBuilder()
        .addLabeledComponent(EiDbBundle.message("common.connection"), connectionBox, true)
        .addLabeledComponent(EiDbBundle.message("common.schema"), schemaField, true)
        .addLabeledComponent(EiDbBundle.message("pick.table"), filter, true)
        .addComponentFillVertically(ScrollPaneFactory.createScrollPane(list), 0)
        .getPanel();
  }

  private @Nullable DbConfig connection() {
    return (DbConfig) connectionBox.getSelectedItem();
  }

  /** 접속을 바꾸면 그 접속에 기억한 스키마(없으면 접속의 기본 스키마)로 목록을 다시 읽는다. */
  private void useConnection() {
    DbConfig c = connection();
    if (c == null) return;
    schemaField.setText(PropertiesComponent.getInstance(project).getValue(KEY_SCHEMA + c.id, Meta.schemaOf(c)));
    load();
  }

  private void load() {
    DbConfig c = connection();
    String written = schemaField.getText().strip();
    String schema = c == null || written.isEmpty() ? written : Meta.storedName(c, written);
    int seq = ++loadSeq;
    loadedSchema = schema;
    all = List.of();
    model.removeAll();
    if (c == null || schema.isEmpty()) {
      list.getEmptyText().setText(EiDbBundle.message("pick.schema.empty"));
      return;
    }
    list.getEmptyText().setText(EiDbBundle.message("pick.loading"));
    ModalityState modality = ModalityState.stateForComponent(list);
    ApplicationManager.getApplication().executeOnPooledThread(() -> {
      List<Meta.Table> tables = List.of();
      String error = null;
      try {
        Connection conn = DbSessions.get(project).connection(c);
        tables = SchemaCache.tables(conn, c, schema);
      } catch (Exception ex) {
        error = String.valueOf(ex.getMessage());
      } finally {
        // 자동 커밋 끔 PostgreSQL 에서 메타 읽기가 연 트랜잭션을 닫는다.
        DbSessions.get(project).endReadTransaction(c);
      }
      List<Meta.Table> read = tables;
      String failed = error;
      ApplicationManager.getApplication().invokeLater(() -> {
        if (seq != loadSeq) return;
        all = read;
        list.getEmptyText().setText(failed != null ? EiDbBundle.message("pick.load.failed", failed) : EiDbBundle.message("pick.empty"));
        applyFilter();
      }, modality);
    });
  }

  private void applyFilter() {
    String q = filter.getText().strip().toLowerCase(Locale.ROOT);
    List<Meta.Table> shown = new ArrayList<>();
    for (Meta.Table t : all) {
      if (q.isEmpty() || t.name().toLowerCase(Locale.ROOT).contains(q) || t.comment().toLowerCase(Locale.ROOT).contains(q)) shown.add(t);
    }
    model.replaceAll(shown);
    if (!shown.isEmpty()) list.setSelectedIndex(0);
  }

  @Override
  protected @Nullable ValidationInfo doValidate() {
    if (connection() == null) return new ValidationInfo(EiDbBundle.message("common.connection.empty"), connectionBox);
    if (loadedSchema.isEmpty()) return new ValidationInfo(EiDbBundle.message("common.schema.empty"), schemaField);
    if (list.getSelectedValue() == null) return new ValidationInfo(EiDbBundle.message("pick.no.table"), list);
    return null;
  }

  @Override
  protected void doOKAction() {
    DbConfig c = connection();
    PropertiesComponent props = PropertiesComponent.getInstance(project);
    props.setValue(KEY_CONNECTION, c.id);
    props.setValue(KEY_SCHEMA + c.id, loadedSchema);
    super.doOKAction();
  }

  private Picked picked() {
    return new Picked(connection(), loadedSchema, list.getSelectedValue().name());
  }
}
