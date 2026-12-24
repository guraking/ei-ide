package ei.db.mybatis;

import com.intellij.icons.AllIcons;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.colors.EditorColorsManager;
import com.intellij.openapi.editor.colors.EditorFontType;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.openapi.vcs.VcsException;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiClass;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.JBColor;
import com.intellij.ui.SimpleListCellRenderer;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextArea;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import ei.db.DbConfig;
import ei.db.DbSettings;
import ei.db.EiDbBundle;
import ei.db.Notify;
import ei.db.SqlRunner;
import ei.db.console.ConsoleOpener;
import ei.db.console.ExplainPlan;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.event.DocumentEvent;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 매퍼 문장 하나를 매개변수 값과 함께 실행하는 창.
 * 값이 비었거나 「null」 을 고르면 null 이라 그 값에 걸린 &lt;if&gt; 가 빠진다. 미리보기는 값이 바뀔 때마다 다시 푼다.
 * 접속은 프로젝트마다, 값은 문장 · 매개변수마다 마지막 것을 기억한다.
 */
public final class MyBatisRunDialog extends DialogWrapper {
  /** 마지막에 고른 접속 id(프로젝트 단위). 로그 실행도 같은 값을 기본으로 쓴다. */
  public static final String CONNECTION_KEY = "ei.db.mybatis.connection";
  private static final String VALUE_KEY = "ei.db.mybatis.value.";
  private static final int PREVIEW_ROWS = 12;
  /** 미리보기 칸 처음 폭: 화면 폭에 대한 비율(긴 SQL 줄이 창을 넓히지 않게 묶는다). 창을 넓히면 함께 는다. */
  private static final double PREVIEW_WIDTH_RATIO = 0.4;
  /** 칼럼 · 필드 불일치 알림: 경고 글자색과 알림 띠(Banner)의 경고 바탕 · 테두리. 모두 테마 색. */
  private static final Color WARNING = JBUI.CurrentTheme.Label.warningForeground();
  private static final Color WARNING_BACKGROUND = JBUI.CurrentTheme.Banner.WARNING_BACKGROUND;
  private static final Color WARNING_BORDER = JBUI.CurrentTheme.Banner.WARNING_BORDER_COLOR;

  private final Project project;
  private final MapperDoc doc;
  private final MapperDoc.Node statement;
  private final Set<String> listNames;
  private final Map<String, Row> rows = new LinkedHashMap<>();
  private final ComboBox<DbConfig> connection;
  private final JBTextArea preview = new JBTextArea();
  private final JBLabel summary = new JBLabel();
  private final JPanel warning = new JPanel(new BorderLayout());
  private final PsiClass dto;
  private final List<String> dtoFields;
  private final Set<String> textParams;
  /** 다른 매퍼의 include 조각을 찾을 네임스페이스 → 매퍼 문서(창을 열기 전에 읽어 둔 것). */
  private final Map<String, MapperDoc> mappers;
  /** 참이면 「느린 곳 찾기」 창: 확인 단추가 실행 대신 실행 계획 분석(ExplainPlan.analyze)을 한다. */
  private final boolean findSlow;
  /** 문장이 든 매퍼 파일. 「고치기 전과 비교」 가 VCS 의 고치기 전 글을 찾는 데 쓴다(모르면 null, 단추를 두지 않음). */
  private final @Nullable VirtualFile file;
  /** 파일이 아니라 AI 답을 돌릴 때: 답(매퍼로 감싼 글)과, 답이 고친 매퍼의 지금 글(모르면 null). 아니면 null. */
  private final @Nullable Answer answer;
  private DynamicSql.Result result;

  private record Answer(String text, @Nullable String current) {}

  private static final class Row {
    final JBTextField value = new JBTextField();
    final JBCheckBox isNull = new JBCheckBox("null");
    final JBLabel type = new JBLabel();
  }

  /** 문서 글자 text 에서 offset 을 감싸는 문장을 찾아 창을 연다. file 은 그 글의 파일(모르면 null). 화면 스레드에서 부른다. */
  public static void openAt(Project project, @Nullable VirtualFile file, CharSequence text, int offset) {
    openAt(project, file, text, offset, false);
  }

  /** findSlow 가 참이면 같은 창을 「느린 곳 찾기」로 연다. */
  public static void openAt(Project project, @Nullable VirtualFile file, CharSequence text, int offset, boolean findSlow) {
    open(project, file, null, text, offset, findSlow);
  }

  /** AI 답의 문장을 돌리는 창. current(답이 고친 매퍼의 지금 글)에 같은 id 의 문장이 있으면 「수정 전과 비교」 로 둘을 견준다. */
  public static void openAnswer(Project project, String text, @Nullable String current, int offset) {
    open(project, null, new Answer(text, current), text, offset, false);
  }

  private static void open(Project project, @Nullable VirtualFile file, @Nullable Answer answer, CharSequence text, int offset, boolean findSlow) {
    MapperDoc doc = MapperDoc.parse(text);
    MapperDoc.Node s = doc.statementAt(offset);
    if (s == null) {
      Notify.error(project, EiDbBundle.message("mybatisrun.no.statement"));
      return;
    }
    new Task.Backgroundable(project, EiDbBundle.message("mybatisrun.progress"), true) {
      @Override
      public void run(@NotNull ProgressIndicator indicator) {
        DtoFields.ForRun types = ReadAction.nonBlocking(() -> DtoFields.forRun(project, doc, s)).wrapProgress(indicator).executeSynchronously();
        ApplicationManager.getApplication().invokeLater(() -> new MyBatisRunDialog(project, file, answer, doc, s, types, findSlow).show(), project.getDisposed());
      }
    }.queue();
  }

  /** 값은 이 문장에서 지난번에 넣은 것으로 채운다. types 는 색인 · PSI 를 보는 일이라 화면 스레드 밖에서 DtoFields.forRun 으로 구해 넘긴다. */
  private MyBatisRunDialog(Project project, @Nullable VirtualFile file, @Nullable Answer answer, MapperDoc doc, MapperDoc.Node statement, DtoFields.ForRun types,
                           boolean findSlow) {
    super(project);
    this.findSlow = findSlow;
    this.file = file;
    this.answer = answer;
    this.project = project;
    this.doc = doc;
    this.statement = statement;
    this.mappers = types.mappers();
    this.listNames = DynamicSql.listNames(doc, statement, mappers::get);
    PropertiesComponent props = PropertiesComponent.getInstance(project);
    for (String name : DynamicSql.paramNames(doc, statement, mappers::get)) {
      Row row = new Row();
      String text = props.getValue(valueKey(doc.namespace, statement.attr("id"), name), "");
      row.value.setText(text);
      row.isNull.setSelected(text.isBlank());
      rows.put(name, row);
    }
    connection = new ComboBox<>(DbSettings.getInstance().connections().toArray(new DbConfig[0]));
    connection.setRenderer(SimpleListCellRenderer.create("", MyBatisRunDialog::connectionLabel));
    DbConfig last = DbSettings.getInstance().find(props.getValue(CONNECTION_KEY, ""));
    if (last != null) connection.setSelectedItem(last);
    dto = types.result();
    dtoFields = types.resultFields();
    textParams = types.textParams();
    setTitle(EiDbBundle.message(findSlow ? "action.EiDb.MyBatis.FindSlow.text" : "action.EiDb.MyBatis.Run.text"));
    setOKButtonText(findSlow ? EiDbBundle.message("plan.find.button") : EiDbBundle.message("common.run"));
    getOKAction().putValue(Action.SMALL_ICON, findSlow ? AllIcons.Actions.Preview : AllIcons.Actions.Execute);
    setCancelButtonText(EiDbBundle.message("common.cancel"));
    init();
    // _databaseId 가 접속 종류를 따르므로 접속을 바꾸면 미리보기를 다시 푼다.
    connection.addActionListener(e -> refresh());
    refresh();
  }

  public static String connectionLabel(DbConfig c) {
    if (c == null) return "";
    String schema = c.effectiveSchema();
    return c.name + (schema.isEmpty() ? "" : " · " + schema) + (c.readOnly ? EiDbBundle.message("common.read.only.suffix") : "");
  }

  private static String valueKey(String namespace, String statementId, String name) {
    return VALUE_KEY + namespace + "." + statementId + "." + name;
  }

  /** 넣은 글을 풀 값으로. null 이면(빈 값 · 「null」 체크) 그 값에 걸린 &lt;if&gt; 가 빠진다. */
  private static Object value(String text, boolean isNull, boolean list, boolean asText) {
    return isNull ? null : SqlValues.parse(text, list, asText);
  }

  /**
   * 창을 열지 않고 namespace · statementId 문장에 기억된 값으로 names 를 채운다(빈 값은 null, 창의 「null」 체크와 같다).
   * listNames 는 foreach 로 쓰는 이름, textParams 는 문자열로 받을 이름. 「바꾼 것 다시 시험」의 매퍼 비교가 쓴다.
   */
  static Map<String, Object> rememberedValues(Project project, String namespace, String statementId, List<String> names,
                                              Set<String> listNames, Set<String> textParams) {
    PropertiesComponent props = PropertiesComponent.getInstance(project);
    Map<String, Object> out = new HashMap<>();
    for (String name : names) {
      String text = props.getValue(valueKey(namespace, statementId, name), "");
      out.put(name, value(text, text.isBlank(), listNames.contains(name), textParams.contains(name)));
    }
    return out;
  }

  @Override
  protected @Nullable JComponent createCenterPanel() {
    JBLabel id = new JBLabel(doc.shortNamespace() + "." + statement.attr("id"));
    id.setFont(monospace());
    id.setForeground(UIUtil.getContextHelpForeground());
    JBLabel note = new JBLabel(EiDbBundle.message("mybatisrun.note"));
    note.setForeground(UIUtil.getContextHelpForeground());
    return FormBuilder.createFormBuilder()
        .addComponent(id)
        .addLabeledComponent(EiDbBundle.message("common.connection"), connection, JBUI.scale(8))
        .addComponent(parameters(), JBUI.scale(10))
        .addComponent(note)
        .addComponent(previewBox(), JBUI.scale(8))
        .addComponent(warning, JBUI.scale(8))
        .getPanel();
  }

  private JComponent parameters() {
    JPanel p = new JPanel(new GridBagLayout());
    if (rows.isEmpty()) {
      p.add(new JBLabel(EiDbBundle.message("mybatisrun.no.params")));
      return p;
    }
    GridBagConstraints g = new GridBagConstraints();
    g.insets = JBUI.insets(2, 0, 2, 10);
    g.anchor = GridBagConstraints.WEST;
    g.gridy = 0;
    String[] heads = {EiDbBundle.message("mybatisrun.col.param"), EiDbBundle.message("common.col.type"), EiDbBundle.message("bind.col.value"), ""};
    for (int k = 0; k < heads.length; k++) {
      JBLabel h = new JBLabel(heads[k]);
      h.setForeground(UIUtil.getContextHelpForeground());
      g.gridx = k;
      g.weightx = k == 2 ? 1 : 0;
      g.fill = k == 2 ? GridBagConstraints.HORIZONTAL : GridBagConstraints.NONE;
      p.add(h, g);
    }
    for (Map.Entry<String, Row> e : rows.entrySet()) {
      Row row = e.getValue();
      g.gridy++;
      JBLabel name = new JBLabel(e.getKey());
      name.setFont(monospace());
      row.value.getEmptyText().setText(EiDbBundle.message("mybatisrun.empty.hint"));
      row.value.getDocument().addDocumentListener(new DocumentAdapter() {
        @Override
        protected void textChanged(@NotNull DocumentEvent ev) {
          row.isNull.setSelected(row.value.getText().isBlank());
          refresh();
        }
      });
      row.isNull.addActionListener(ev -> refresh());
      JComponent[] cells = {name, row.type, row.value, row.isNull};
      for (int k = 0; k < cells.length; k++) {
        g.gridx = k;
        g.weightx = k == 2 ? 1 : 0;
        g.fill = k == 2 ? GridBagConstraints.HORIZONTAL : GridBagConstraints.NONE;
        p.add(cells[k], g);
      }
    }
    return p;
  }

  private JComponent previewBox() {
    JBLabel title = new JBLabel(EiDbBundle.message("mybatisrun.sql.label"));
    title.setFont(title.getFont().deriveFont(java.awt.Font.BOLD));
    summary.setForeground(UIUtil.getContextHelpForeground());
    ActionLink copy = new ActionLink(EiDbBundle.message("common.copy"), e -> {
      CopyPasteManager.getInstance().setContents(new StringSelection(preview.getText()));
    });
    JPanel head = new JPanel();
    head.setLayout(new BoxLayout(head, BoxLayout.X_AXIS));
    head.setBorder(JBUI.Borders.empty(6, 10));
    head.setOpaque(false);
    head.add(title);
    head.add(javax.swing.Box.createHorizontalStrut(JBUI.scale(10)));
    head.add(summary);
    head.add(javax.swing.Box.createHorizontalGlue());
    head.add(copy);
    preview.setRows(PREVIEW_ROWS);
    preview.setEditable(false);
    preview.setFont(monospace());
    preview.setBorder(JBUI.Borders.empty(6, 10));
    JPanel box = new JPanel(new BorderLayout());
    box.setBorder(JBUI.Borders.customLine(JBColor.border(), 1));
    box.add(head, BorderLayout.NORTH);
    JBScrollPane scroll = new JBScrollPane(preview);
    scroll.setBorder(JBUI.Borders.customLineTop(JBColor.border()));
    int width = (int) (Toolkit.getDefaultToolkit().getScreenSize().width * PREVIEW_WIDTH_RATIO);
    scroll.setPreferredSize(new Dimension(width, scroll.getPreferredSize().height));
    box.add(scroll, BorderLayout.CENTER);
    return box;
  }

  // 편집기 글꼴에 없는 글자(드문 한자, 이모지 등)는 IDE 가 다른 글꼴로 대신 그리게 한다.
  private static java.awt.Font monospace() {
    return UIUtil.getFontWithFallback(EditorColorsManager.getInstance().getGlobalScheme().getFont(EditorFontType.PLAIN));
  }

  private Map<String, Object> values() {
    Map<String, Object> out = new HashMap<>();
    for (Map.Entry<String, Row> e : rows.entrySet()) {
      Row row = e.getValue();
      String name = e.getKey();
      out.put(name, value(row.value.getText(), row.isNull.isSelected(), listNames.contains(name), textParams.contains(name)));
    }
    return out;
  }

  private void refresh() {
    Map<String, Object> values = values();
    for (Map.Entry<String, Row> e : rows.entrySet()) {
      e.getValue().type.setText(listNames.contains(e.getKey()) ? "List · foreach" : SqlValues.typeLabel(values.get(e.getKey())));
    }
    DbConfig c = selected();
    result = DynamicSql.resolve(doc, statement, values, c == null ? null : DynamicSql.databaseId(c.kind), mappers::get);
    preview.setText(result.inlined());
    preview.setCaretPosition(0);
    summary.setText(result.summary());
    summary.setIcon(result.hasWarnings() ? AllIcons.General.Warning : null);
    summary.setForeground(result.hasWarnings() ? WARNING : UIUtil.getContextHelpForeground());
    showWarnings();
  }

  /** resultType 클래스를 찾았고 SELECT 칼럼을 알 수 있을 때만 맞지 않는 곳을 보인다. */
  private void showWarnings() {
    warning.removeAll();
    List<String> columns = dto == null ? null : ResultColumns.of(result.sql);
    List<ResultColumns.Issue> issues = columns == null ? List.of() : ResultColumns.compare(columns, dtoFields);
    warning.setVisible(!issues.isEmpty());
    if (issues.isEmpty()) return;
    JBLabel title = new JBLabel(EiDbBundle.message("mybatisrun.mismatch", dto.getName(), issues.size()), AllIcons.General.Warning, JBLabel.LEFT);
    title.setForeground(WARNING);
    title.setFont(title.getFont().deriveFont(java.awt.Font.BOLD));
    ActionLink open = new ActionLink(EiDbBundle.message("mybatisrun.open.dto"), e -> {
      close(CANCEL_EXIT_CODE);
      dto.navigate(true);
    });
    JPanel head = new JPanel(new BorderLayout());
    head.setOpaque(false);
    head.add(title, BorderLayout.CENTER);
    head.add(open, BorderLayout.EAST);
    JPanel lines = new JPanel();
    lines.setOpaque(false);
    lines.setLayout(new BoxLayout(lines, BoxLayout.Y_AXIS));
    lines.setBorder(JBUI.Borders.emptyLeft(22));
    for (ResultColumns.Issue i : issues) lines.add(new JBLabel(issueText(i)));
    warning.add(head, BorderLayout.NORTH);
    warning.add(lines, BorderLayout.CENTER);
    warning.setBackground(WARNING_BACKGROUND);
    warning.setBorder(JBUI.Borders.compound(JBUI.Borders.customLine(WARNING_BORDER, 1), JBUI.Borders.empty(8, 12)));
    warning.revalidate();
    warning.repaint();
  }

  private static String issueText(ResultColumns.Issue i) {
    if (!i.columnWithoutField) return EiDbBundle.message("mybatisrun.issue.field", i.field);
    String hint = i.similar == null ? "" : EiDbBundle.message("mybatisrun.issue.similar", i.similar);
    return EiDbBundle.message("mybatisrun.issue.column", i.column, i.field, hint);
  }

  @Override
  protected JPanel createSouthAdditionalPanel() {
    JPanel p = new JPanel(new BorderLayout());
    JBLabel hint = new JBLabel(EiDbBundle.message("mybatisrun.hint"));
    hint.setForeground(UIUtil.getContextHelpForeground());
    p.add(hint, BorderLayout.CENTER);
    return p;
  }

  @Override
  protected Action @NotNull [] createActions() {
    Action toConsole = new AbstractAction(EiDbBundle.message("querypick.send")) {
      @Override
      public void actionPerformed(ActionEvent e) {
        ValidationInfo invalid = doValidate();
        if (invalid != null) {
          setErrorText(invalid.message, invalid.component);
          return;
        }
        DbConfig c = selected();
        String sql = SqlValues.inline(result.sql, result.binds, c.kind);
        close(NEXT_USER_EXIT_CODE);
        ConsoleOpener.open(project, c, sql);
      }
    };
    String id = statement.attr("id");
    boolean comparable = answer == null ? file != null && file.isInLocalFileSystem()
                                        : answer.current != null && MapperDoc.parse(answer.current).statement(id) != null;
    if (findSlow || !comparable || id == null || id.isBlank() || !"select".equals(statement.name)) {
      return new Action[] {getCancelAction(), toConsole, getOKAction()};
    }
    Action compare = new AbstractAction(EiDbBundle.message("mappercompare.button")) {
      @Override
      public void actionPerformed(ActionEvent e) {
        ValidationInfo invalid = doValidate();
        if (invalid != null) {
          setErrorText(invalid.message, invalid.component);
          return;
        }
        // 창에 보이는 값 · 접속 그대로 돌린다(빈 글이지만 「null」 을 끈 값은 '' 이다). 실행과 같은 실행 전 점검을 먼저 받는다.
        DbConfig c = selected();
        Map<String, Object> values = values();
        if (!ei.db.bench.LintGate.confirm(project, result.sql)) return;
        close(NEXT_USER_EXIT_CODE);
        if (answer == null) compareWithBefore(project, file, id, c, values);
        else compareWithFile(project, answer, id, c, values);
      }
    };
    return new Action[] {getCancelAction(), compare, toConsole, getOKAction()};
  }

  /**
   * 고치기 전(VCS 마지막 커밋) · 지금 글로 같은 문장을 c · values 로 돌려 결과 비교 창을 연다. 지금 글은 편집기 문서(저장 전 포함).
   * VCS 읽기 · DB 실행은 백그라운드에서 한다. 화면 스레드에서 부른다.
   */
  private static void compareWithBefore(Project project, VirtualFile file, String statementId, DbConfig c, Map<String, Object> values) {
    new Task.Backgroundable(project, EiDbBundle.message("mappercompare.progress"), true) {
      @Override
      public void run(@NotNull ProgressIndicator indicator) {
        String before;
        try {
          MapperCompare.Before got = MapperCompare.beforeText(project, file);
          if (got.stale()) Notify.warning(project, MapperCompare.staleMessage());
          before = got.text();
        } catch (VcsException ex) {
          Notify.error(project, EiDbBundle.message("mappercompare.vcs.failed", String.valueOf(ex.getMessage())));
          return;
        }
        if (before == null) {
          Notify.info(project, MapperCompare.noChangeMessage(project, file));
          return;
        }
        if (before.isEmpty()) {
          Notify.info(project, EiDbBundle.message("mappercompare.new.file"));
          return;
        }
        CharSequence now = ReadAction.compute(() -> {
          Document d = FileDocumentManager.getInstance().getDocument(file);
          return d != null ? d.getImmutableCharSequence() : null;
        });
        if (now == null) {
          Notify.error(project, EiDbBundle.message("mappercompare.no.file"));
          return;
        }
        MapperCompare.Outcome outcome = MapperCompare.run(project, before, now, statementId, c, values, indicator);
        ApplicationManager.getApplication().invokeLater(() -> MapperCompare.show(project, outcome), project.getDisposed());
      }
    }.queue();
  }

  /** AI 답과 매퍼의 지금 글로 같은 문장을 돌려 결과 비교 창을 연다. */
  private static void compareWithFile(Project project, Answer answer, String statementId, DbConfig c, Map<String, Object> values) {
    new Task.Backgroundable(project, EiDbBundle.message("mappercompare.answer.progress"), true) {
      @Override
      public void run(@NotNull ProgressIndicator indicator) {
        MapperCompare.Outcome outcome = MapperCompare.runAnswer(project, answer.current, answer.text, statementId, c, values, indicator);
        ApplicationManager.getApplication().invokeLater(
          () -> MapperCompare.show(project, outcome, EiDbBundle.message("mappercompare.file"), EiDbBundle.message("mappercompare.answer")), project.getDisposed());
      }
    }.queue();
  }

  @Override
  protected @Nullable ValidationInfo doValidate() {
    return selected() == null ? new ValidationInfo(EiDbBundle.message("common.no.connection"), connection) : null;
  }

  private DbConfig selected() { return (DbConfig) connection.getSelectedItem(); }

  @Override
  protected void doOKAction() {
    DbConfig c = selected();
    DynamicSql.Result r = result;
    super.doOKAction();
    if (findSlow) ExplainPlan.analyze(project, c, r.sql, new ArrayList<>(r.binds), r.inlined());
    else SqlRunner.run(project, c, r.sql, new ArrayList<>(r.binds), null, ei.db.console.BackupSql.Origin.MAPPER);
  }

  /** 어떤 단추로 닫든 넣은 값과 고른 접속을 기억한다. */
  @Override
  protected void dispose() {
    PropertiesComponent props = PropertiesComponent.getInstance(project);
    for (Map.Entry<String, Row> e : rows.entrySet()) {
      Row row = e.getValue();
      props.setValue(valueKey(doc.namespace, statement.attr("id"), e.getKey()), row.isNull.isSelected() ? "" : row.value.getText(), "");
    }
    if (selected() != null) props.setValue(CONNECTION_KEY, selected().id);
    super.dispose();
  }
}
