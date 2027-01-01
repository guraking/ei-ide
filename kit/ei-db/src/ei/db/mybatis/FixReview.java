package ei.db.mybatis;

import com.intellij.diff.DiffContentFactory;
import com.intellij.diff.DiffManager;
import com.intellij.diff.DiffRequestPanel;
import com.intellij.diff.contents.DiffContent;
import com.intellij.diff.requests.SimpleDiffRequest;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.application.WriteIntentReadAction;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.impl.LoadTextUtil;
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.fileTypes.FileTypeManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.ReadonlyStatusHandler;
import com.intellij.openapi.vfs.VfsUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.ui.ColoredTableCellRenderer;
import com.intellij.ui.JBSplitter;
import com.intellij.ui.ScrollPaneFactory;
import com.intellij.ui.SimpleListCellRenderer;
import com.intellij.ui.SimpleTextAttributes;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.JBUI;
import ei.db.DbSettings;
import ei.db.EiDbBundle;
import ei.db.Notify;
import ei.db.front.FileFormat;
import ei.db.gen.Ui;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.JComponent;
import javax.swing.JTable;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.table.AbstractTableModel;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

/**
 * 「AI 로 고치기」 의 결과: 파일마다 지금 소스와 고친 뒤를 나란히 보고(고친 뒤는 여기서 더 고칠 수 있다), 체크한 파일만 소스에 넣는다.
 * 「적용」 을 누르기 전에는 소스를 바꾸지 않는다.
 */
final class FixReview extends DialogWrapper {
  private static final String DIMENSION_KEY = "ei.db.codeflow.fix.review";
  private static final String SPLIT_KEY = DIMENSION_KEY + ".split";
  private static final float SPLIT_PROPORTION = 0.3f;
  private static final int WIDTH = 1200;
  private static final int HEIGHT = 760;
  private static final int CHECK = 0;
  private static final int FILE = 1;
  private static final int STATE = 2;
  private static final int FILE_WEIGHT = 400;
  private static final int STATE_WEIGHT = 600;

  /** AI 가 답한 파일 하나: 묻기 전의 글 · 답을 넣은 글 · 살펴본 결과. create 가 있으면 그 절대 경로에 새로 만들 파일이고, file 은 인코딩 · 줄바꿈을 따를 파일이다. */
  record Answer(VirtualFile file, String path, String before, String after, EditState state, @Nullable String create) {
    Answer(VirtualFile file, String path, String before, String after, EditState state) { this(file, path, before, after, state, null); }

    /** 같이 고친 파일들(all)까지 보고 다시 살펴본 것. */
    Answer checked(Project project, EditState first, List<String> all) { return new Answer(file, path, before, after, first.calls(project, file.getName(), before, after, all), create); }
  }

  /** 고친 파일 하나. before 는 AI 에게 보낸 글이다. */
  static final class Edited {
    final VirtualFile file;
    /** 새로 만들 파일의 절대 경로. 있는 파일이면 null. */
    final @Nullable String create;
    /** create 자리에 만든 파일. */
    @Nullable VirtualFile made;
    final String path;
    final String before;
    final Document after;
    String state;
    boolean bad;
    boolean on;
    boolean applied;
    /** 「CRLF · UTF-8」. */
    final String format;

    /** 살펴볼 것이 있는 파일은 사용자가 보고 체크하게 둔다. */
    Edited(Answer a) {
      file = a.file();
      create = a.create();
      path = a.path();
      before = a.before();
      after = EditorFactory.getInstance().createDocument(a.after());
      byte[] raw = raw();
      List<String> lines = FileFormat.lines(new String(raw, file.getCharset()));
      format = String.join(" + ", lines) + (lines.isEmpty() ? "" : " · ") + file.getCharset().displayName() + (file.getBOM() == null ? "" : " BOM");
      List<String> notes = new ArrayList<>(List.of(a.state().text()));
      if (create == null && lines.size() > 1) notes.add(EiDbBundle.message("codeflow.fix.review.mixed", String.join(" · ", lines)));
      if (create == null && FileFormat.misread(raw, file.getCharset())) notes.add(EiDbBundle.message("codeflow.fix.review.misread", file.getCharset().displayName()));
      if (!unsupported().isEmpty()) notes.add(EiDbBundle.message("codeflow.fix.review.charset", file.getCharset().displayName(), String.join(" ", unsupported())));
      state = String.join(" · ", notes);
      bad = a.state().bad() || notes.size() > 1;
      on = !bad && changed();
    }

    String name() { return path.substring(path.lastIndexOf('/') + 1); }

    FileType type() { return create == null ? file.getFileType() : FileTypeManager.getInstance().getFileTypeByFileName(name()); }

    private byte[] raw() {
      try {
        return file.contentsToByteArray();
      }
      catch (IOException e) {
        // 줄바꿈을 못 보여 줄 뿐이다.
        return new byte[0];
      }
    }

    /** 이 파일의 인코딩으로 저장할 수 없는 글자들. */
    List<String> unsupported() { return FileFormat.unsupported(after.getText(), file.getCharset()); }

    boolean changed() { return !before.contentEquals(after.getImmutableCharSequence()); }
  }

  private final Project project;
  private final List<Edited> rows;
  private final Runnable applied;
  /** 닫아도 rows 가 남아 다시 열 수 있고, 넣은 것과 되돌리기는 부른 쪽이 보인다. 되돌린 뒤에도 applied 를 부른다. */
  private final boolean kept;
  private final Model model = new Model();
  private final JBTable table = new JBTable(model);
  private final DiffRequestPanel diff;
  private final Action compare = new AbstractAction(EiDbBundle.message("mappercompare.button")) {
    @Override public void actionPerformed(ActionEvent e) { compare(); }
  };

  /** 넣은 것을 되돌리는 일들(사용자가 그만두면 false). 나중에 넣은 것이 뒤에 있다. */
  final List<BooleanSupplier> undos = new ArrayList<>();

  /** applied 는 소스에 넣은 뒤에 할 일. */
  FixReview(Project project, List<Edited> rows, Runnable applied) { this(project, rows, applied, false); }

  FixReview(Project project, List<Edited> rows, Runnable applied, boolean kept) {
    super(project, true, IdeModalityType.MODELESS);
    this.project = project;
    this.rows = rows;
    this.applied = applied;
    this.kept = kept;
    diff = DiffManager.getInstance().createRequestPanel(project, getDisposable(), null);
    setTitle(EiDbBundle.message("codeflow.fix.review.title"));
    setOKButtonText(EiDbBundle.message("codeflow.fix.review.apply"));
    setCancelButtonText(EiDbBundle.message("codeflow.fix.review.close"));
    init();
    table.setRowSelectionInterval(0, 0);
  }

  @Override
  protected JComponent createCenterPanel() {
    table.setShowGrid(false);
    table.setStriped(false);
    table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
    table.getSelectionModel().addListSelectionListener(e -> {
      if (!e.getValueIsAdjusting()) showSelected();
    });
    table.registerKeyboardAction(e -> {
      if (table.getSelectedRow() >= 0) model.toggle(table.getSelectedRow());
    }, KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, 0), JComponent.WHEN_FOCUSED);
    Renderer renderer = new Renderer();
    for (int c = FILE; c <= STATE; c++) {
      table.getColumnModel().getColumn(c).setCellRenderer(renderer);
      table.getColumnModel().getColumn(c).setPreferredWidth(JBUI.scale(c == FILE ? FILE_WEIGHT : STATE_WEIGHT));
    }
    Ui.fitColumn(table, CHECK, "");
    table.getTableHeader().setReorderingAllowed(false);
    JBSplitter split = new JBSplitter(true, SPLIT_KEY, SPLIT_PROPORTION);
    split.setHonorComponentsMinimumSize(false);
    split.setFirstComponent(ScrollPaneFactory.createScrollPane(table));
    split.setSecondComponent(diff.getComponent());
    split.setPreferredSize(JBUI.size(WIDTH, HEIGHT));
    return split;
  }

  void select(String path) {
    for (int i = 0; i < rows.size(); i++) if (rows.get(i).path.equals(path)) table.setRowSelectionInterval(i, i);
  }

  @Override protected Action @NotNull [] createLeftSideActions() { return new Action[]{compare}; }

  /** 고른 매퍼에서 달라진 조회 쿼리를 골라, 고치기 전 · 후를 같은 값으로 돌려 견주는 창을 연다. */
  private void compare() {
    if (table.getSelectedRow() < 0) return;
    Edited r = rows.get(table.getSelectedRow());
    String after = r.after.getText();
    List<MapperDoc.Node> changed = AnswerMerge.changedSelects(r.before, after);
    if (changed.isEmpty()) Notify.info(project, EiDbBundle.message("codeflow.fix.review.no.query"));
    else if (changed.size() == 1) MyBatisRunDialog.openAnswer(project, after, r.before, changed.get(0).start);
    else JBPopupFactory.getInstance().createPopupChooserBuilder(changed)
      .setRenderer(SimpleListCellRenderer.create("", s -> s.attr("id")))
      .setItemChosenCallback(s -> MyBatisRunDialog.openAnswer(project, after, r.before, s.start))
      .createPopup().showUnderneathOf(getButton(compare));
  }

  @Override protected String getDimensionServiceKey() { return DIMENSION_KEY; }
  @Override public @Nullable JComponent getPreferredFocusedComponent() { return table; }

  private void showSelected() {
    int row = table.getSelectedRow();
    if (row < 0) return;
    Edited r = rows.get(row);
    compare.setEnabled(!DbSettings.getInstance().connections().isEmpty() && MapperDoc.isMapperText(r.before));
    DiffContentFactory contents = DiffContentFactory.getInstance();
    boolean made = r.create != null;
    DiffContent before = made ? contents.create(project, r.before, r.type()) : contents.create(project, r.before, r.file);
    DiffContent after = made ? contents.create(project, r.after, r.type()) : contents.create(project, r.after, r.file);
    diff.setRequest(new SimpleDiffRequest(r.path, before, after, EiDbBundle.message("codeflow.fix.review.before"), EiDbBundle.message("codeflow.fix.review.after")), r);
  }

  /** 체크한 파일들을 한 번에 넣는다. AI 가 고치는 동안 바뀐 파일은 넣지 않는다. */
  @Override
  protected void doOKAction() {
    List<Edited> picked = new ArrayList<>();
    for (Edited r : rows) if (r.on && !r.applied && r.changed()) picked.add(r);
    if (picked.isEmpty()) {
      Notify.warning(project, EiDbBundle.message("codeflow.fix.review.none"));
      return;
    }
    List<String> errors = new ArrayList<>();
    List<String> strange = new ArrayList<>();
    for (Edited r : picked) {
      if (!r.unsupported().isEmpty()) strange.add(r.name() + " (" + r.file.getCharset().displayName() + ": " + String.join(" ", r.unsupported()) + ")");
      int line = EditState.errorLine(project, r.name(), r.type(), r.after.getText());
      if (line == 0) continue;
      state(r, EiDbBundle.message("codeflow.new.state.error", line), true);
      errors.add(r.name());
    }
    if (!errors.isEmpty() && Messages.showYesNoDialog(getContentPane(), EiDbBundle.message("codeflow.fix.review.errors", String.join(", ", errors)), getTitle(), Messages.getWarningIcon()) != Messages.YES) return;
    if (!strange.isEmpty() && Messages.showYesNoDialog(getContentPane(), EiDbBundle.message("codeflow.fix.review.charset.ask", String.join(", ", strange)), getTitle(), Messages.getWarningIcon()) != Messages.YES) return;
    List<VirtualFile> files = new ArrayList<>();
    for (Edited r : picked) if (r.create == null && r.file.isValid()) files.add(r.file);
    if (!files.isEmpty() && ReadonlyStatusHandler.getInstance(project).ensureFilesWritable(files).hasReadonlyFiles()) return;
    Map<VirtualFile, String> from = new LinkedHashMap<>();
    Map<VirtualFile, String> to = new LinkedHashMap<>();
    List<Edited> made = new ArrayList<>();
    for (Edited r : picked) {
      if (r.create != null) {
        if (LocalFileSystem.getInstance().refreshAndFindFileByPath(r.create) != null) state(r, EiDbBundle.message("codeflow.new.state.exists"), true);
        else made.add(r);
        continue;
      }
      Document now = document(r.file);
      if (now == null || !now.getText().equals(r.before)) {
        state(r, EiDbBundle.message("codeflow.fix.review.changed"), true);
        continue;
      }
      from.put(r.file, r.before);
      to.put(r.file, r.after.getText());
      r.applied = true;
      r.on = false;
      state(r, EiDbBundle.message("codeflow.fix.review.applied"), false);
    }
    if (!make(made)) made.removeIf(r -> r.made == null);
    if (to.isEmpty() && made.isEmpty()) return;
    write(project, to);
    BooleanSupplier back = () -> {
      if (!undo(project, from, to, made)) return false;
      undone(from.keySet(), made);
      return true;
    };
    undos.add(back);
    if (!kept) Notify.info(project, made.isEmpty() ? EiDbBundle.message("codeflow.fix.review.done", to.size()) : EiDbBundle.message("codeflow.fix.review.done.made", to.size(), made.size()), EiDbBundle.message("codeflow.fix.review.undo"), back::getAsBoolean);
    applied.run();
    // 아직 넣지 않은 것이 있으면 이어서 보게 창을 둔다.
    if (left() == 0) super.doOKAction();
  }

  /** 창을 열지 않고 소스에 넣는다. 살펴볼 것이 있거나, 그 사이 바뀌었거나, 읽기 전용이면 넣지 않고 false. */
  static boolean put(Project project, Answer a) {
    Document now = document(a.file());
    if (now == null || !now.getText().equals(a.before()) || new Edited(a).bad) return false;
    if (ReadonlyStatusHandler.getInstance(project).ensureFilesWritable(List.of(a.file())).hasReadonlyFiles()) return false;
    write(project, Map.of(a.file(), a.after()));
    return true;
  }

  /** 새 파일들을 만든다. 하나라도 못 만들면 알리고 false(만든 것은 made 가 있다). */
  private boolean make(List<Edited> files) {
    if (files.isEmpty()) return true;
    try {
      WriteCommandAction.writeCommandAction(project).withName(EiDbBundle.message("codeflow.fix.edit")).withGlobalUndo().run(() -> {
        for (Edited r : files) {
          int slash = r.create.lastIndexOf('/');
          VirtualFile dir = VfsUtil.createDirectories(r.create.substring(0, slash));
          VirtualFile f = dir.createChildData(this, r.create.substring(slash + 1));
          f.setCharset(r.file.getCharset());
          String separator = LoadTextUtil.detectLineSeparator(r.file, true);
          VfsUtil.saveText(f, StringUtil.convertLineSeparators(r.after.getText(), separator == null ? "\n" : separator));
          r.made = f;
          r.applied = true;
          r.on = false;
          state(r, EiDbBundle.message("codeflow.new.state.made"), false);
        }
      });
      return true;
    }
    catch (IOException e) {
      Notify.error(project, EiDbBundle.message("codeflow.new.make.failed", String.valueOf(e.getMessage())));
      return false;
    }
  }

  private static @Nullable Document document(VirtualFile file) { return ReadAction.compute(() -> file.isValid() ? FileDocumentManager.getInstance().getDocument(file) : null); }

  /**
   * 파일마다 따로 명령을 준다. 한 명령으로 묶으면 그중 한 파일만 더 고쳐도 Ctrl+Z 가 모두 막힌다.
   * 한 번에 되돌리는 것은 {@link #undo} 가 한다.
   */
  private static void write(Project project, Map<VirtualFile, String> texts) {
    texts.forEach((file, text) -> WriteCommandAction.writeCommandAction(project).withName(EiDbBundle.message("codeflow.fix.edit")).run(() -> {
      Document d = document(file);
      if (d == null) return;
      d.setText(text);
      PsiDocumentManager.getInstance(project).commitDocument(d);
    }));
    // 창에서 본 그대로 저장한다. 미루면 저장할 때의 서식 맞춤 · import 정리가 고치지 않은 줄까지 바꾼다.
    for (VirtualFile file : texts.keySet()) {
      Document d = document(file);
      if (d != null) WriteIntentReadAction.run(() -> FileDocumentManager.getInstance().saveDocumentAsIs(d));
    }
  }

  /** 넣은 파일들을 모두 고치기 전으로 돌리고 저장한다. 사용자가 그만두면 false. 넣은 뒤 더 고친 파일이 있으면(빈칸 · import 는 저장할 때 바뀌어 세지 않는다) 묻는다. */
  private static boolean undo(Project project, Map<VirtualFile, String> from, Map<VirtualFile, String> to, List<Edited> made) {
    Map<VirtualFile, String> back = new LinkedHashMap<>();
    List<String> more = new ArrayList<>();
    from.forEach((file, before) -> {
      Document d = document(file);
      if (d == null || d.getText().equals(before)) return;
      back.put(file, before);
      if (!bare(d.getText()).equals(bare(to.get(file)))) more.add(file.getName());
    });
    List<VirtualFile> delete = new ArrayList<>();
    for (Edited r : made) {
      if (r.made == null || !r.made.isValid()) continue;
      delete.add(r.made);
      Document d = document(r.made);
      if (d != null && !bare(d.getText()).equals(bare(r.after.getText()))) more.add(r.name());
    }
    if (back.isEmpty() && delete.isEmpty()) return true;
    if (!more.isEmpty() && Messages.showYesNoDialog(project, EiDbBundle.message("codeflow.fix.review.undo.more", String.join(", ", more)), EiDbBundle.message("codeflow.fix.review.undo"), Messages.getWarningIcon()) != Messages.YES) return false;
    if (!back.isEmpty() && ReadonlyStatusHandler.getInstance(project).ensureFilesWritable(back.keySet()).hasReadonlyFiles()) return false;
    write(project, back);
    try {
      WriteCommandAction.writeCommandAction(project).withName(EiDbBundle.message("codeflow.fix.review.undo")).withGlobalUndo().run(() -> {
        for (VirtualFile f : delete) f.delete(FixReview.class);
      });
    }
    catch (IOException e) {
      Notify.error(project, String.valueOf(e.getMessage()));
      return false;
    }
    return true;
  }

  /** 창이 아직 열려 있으면 되돌린 파일을 다시 넣을 수 있게 한다. */
  private void undone(Set<VirtualFile> files, List<Edited> made) {
    for (Edited r : rows) {
      if (r.create == null ? !files.contains(r.file) : !made.contains(r)) continue;
      r.applied = false;
      r.made = null;
      state(r, EiDbBundle.message("codeflow.fix.review.undone"), false);
    }
    if (kept) applied.run();
  }

  private static String bare(String text) { return text.replaceAll("(?m)^import .*$|\\s|\\*", ""); }

  /** 고쳤지만 아직 소스에 넣지 않은 파일 수. */
  private int left() {
    int n = 0;
    for (Edited r : rows) if (!r.applied && r.changed()) n++;
    return n;
  }

  /** 몇 분 걸린 AI 답을 실수로 버리지 않게 묻는다. */
  @Override
  public void doCancelAction() {
    if (kept || left() == 0 || Messages.showYesNoDialog(getContentPane(), EiDbBundle.message("codeflow.fix.review.lose", left()), getTitle(), Messages.getQuestionIcon()) == Messages.YES) super.doCancelAction();
  }

  private void state(Edited r, String text, boolean bad) {
    r.state = text;
    r.bad = bad;
    model.fireTableRowsUpdated(rows.indexOf(r), rows.indexOf(r));
  }

  private final class Model extends AbstractTableModel {
    void toggle(int row) {
      if (!isCellEditable(row, CHECK)) return;
      rows.get(row).on = !rows.get(row).on;
      fireTableCellUpdated(row, CHECK);
    }

    @Override public int getRowCount() { return rows.size(); }
    @Override public int getColumnCount() { return STATE + 1; }
    @Override public Class<?> getColumnClass(int column) { return column == CHECK ? Boolean.class : Object.class; }
    @Override public boolean isCellEditable(int row, int column) { return column == CHECK && !rows.get(row).applied; }
    @Override public void setValueAt(Object value, int row, int column) { toggle(row); }
    @Override public String getColumnName(int column) { return column == CHECK ? "" : EiDbBundle.message(column == FILE ? "codeflow.fix.column.file" : "codeflow.new.column.state"); }

    @Override
    public Object getValueAt(int row, int column) {
      Edited r = rows.get(row);
      return column == CHECK ? r.on : column == FILE ? r.path : r.state;
    }
  }

  private final class Renderer extends ColoredTableCellRenderer {
    @Override
    protected void customizeCellRenderer(@NotNull JTable t, @Nullable Object value, boolean selected, boolean hasFocus, int row, int column) {
      setBorder(null);
      Edited r = rows.get(row);
      if (column == FILE) {
        setIcon(r.type().getIcon());
        append(r.name());
        int slash = r.path.lastIndexOf('/');
        append("  " + r.format + (slash > 0 ? "  " + r.path.substring(0, slash) : ""), SimpleTextAttributes.GRAYED_ATTRIBUTES);
      }
      else {
        // 고른 줄은 글자색이 한 가지라 아이콘으로도 알린다.
        if (r.bad) setIcon(AllIcons.General.Warning);
        append(r.state, r.bad ? SimpleTextAttributes.ERROR_ATTRIBUTES : SimpleTextAttributes.REGULAR_ATTRIBUTES);
      }
      setToolTipText(column == FILE ? r.path + " · " + r.format : r.state);
    }
  }
}
