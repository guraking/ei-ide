package ei.db.mybatis;

import com.intellij.diff.DiffContentFactory;
import com.intellij.diff.DiffManager;
import com.intellij.diff.DiffRequestPanel;
import com.intellij.diff.contents.DiffContent;
import com.intellij.diff.requests.SimpleDiffRequest;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.vfs.ReadonlyStatusHandler;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.ui.ColoredTableCellRenderer;
import com.intellij.ui.JBSplitter;
import com.intellij.ui.ScrollPaneFactory;
import com.intellij.ui.SimpleTextAttributes;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.JBUI;
import ei.db.EiDbBundle;
import ei.db.Notify;
import ei.db.gen.Ui;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;
import javax.swing.JTable;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.table.AbstractTableModel;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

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

  /** AI 가 답한 파일 하나: 묻기 전의 글 · 답을 넣은 글 · 살펴본 결과. */
  record Answer(VirtualFile file, String path, String before, String after, EditState state) {
    /** 같이 고친 파일들(all)까지 보고 다시 살펴본 것. */
    Answer checked(Project project, EditState first, List<String> all) { return new Answer(file, path, before, after, first.calls(project, file.getName(), before, after, all)); }
  }

  /** 고친 파일 하나. before 는 AI 에게 보낸 글이다. */
  static final class Edited {
    final VirtualFile file;
    final String path;
    final String before;
    final Document after;
    String state;
    boolean bad;
    boolean on;
    boolean applied;

    /** 살펴볼 것이 있는 파일은 사용자가 보고 체크하게 둔다. */
    Edited(Answer a) {
      file = a.file();
      path = a.path();
      before = a.before();
      after = EditorFactory.getInstance().createDocument(a.after());
      state = a.state().text();
      bad = a.state().bad();
      on = !bad && changed();
    }

    boolean changed() { return !before.contentEquals(after.getImmutableCharSequence()); }
  }

  private final Project project;
  private final List<Edited> rows;
  private final Runnable applied;
  private final Model model = new Model();
  private final JBTable table = new JBTable(model);
  private final DiffRequestPanel diff;

  /** applied 는 소스에 넣은 뒤에 할 일. */
  FixReview(Project project, List<Edited> rows, Runnable applied) {
    super(project, true, IdeModalityType.MODELESS);
    this.project = project;
    this.rows = rows;
    this.applied = applied;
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

  @Override protected String getDimensionServiceKey() { return DIMENSION_KEY; }
  @Override public @Nullable JComponent getPreferredFocusedComponent() { return table; }

  private void showSelected() {
    int row = table.getSelectedRow();
    if (row < 0) return;
    Edited r = rows.get(row);
    DiffContentFactory contents = DiffContentFactory.getInstance();
    DiffContent before = contents.create(project, r.before, r.file);
    diff.setRequest(new SimpleDiffRequest(r.path, before, contents.create(project, r.after, r.file), EiDbBundle.message("codeflow.fix.review.before"), EiDbBundle.message("codeflow.fix.review.after")), r);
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
    for (Edited r : picked) {
      int line = EditState.errorLine(project, r.file, r.after.getText());
      if (line == 0) continue;
      state(r, EiDbBundle.message("codeflow.new.state.error", line), true);
      errors.add(r.file.getName());
    }
    if (!errors.isEmpty() && Messages.showYesNoDialog(getContentPane(), EiDbBundle.message("codeflow.fix.review.errors", String.join(", ", errors)), getTitle(), Messages.getWarningIcon()) != Messages.YES) return;
    List<VirtualFile> files = new ArrayList<>();
    for (Edited r : picked) if (r.file.isValid()) files.add(r.file);
    if (ReadonlyStatusHandler.getInstance(project).ensureFilesWritable(files).hasReadonlyFiles()) return;
    Map<VirtualFile, String> from = new LinkedHashMap<>();
    Map<VirtualFile, String> to = new LinkedHashMap<>();
    for (Edited r : picked) {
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
    if (to.isEmpty()) return;
    write(project, to);
    Notify.info(project, EiDbBundle.message("codeflow.fix.review.done", to.size()), EiDbBundle.message("codeflow.fix.review.undo"), () -> {
      if (undo(project, from, to)) undone(from.keySet());
    });
    applied.run();
    // 아직 넣지 않은 것이 있으면 이어서 보게 창을 둔다.
    if (left() == 0) super.doOKAction();
  }

  private static @Nullable Document document(VirtualFile file) { return ReadAction.compute(() -> file.isValid() ? FileDocumentManager.getInstance().getDocument(file) : null); }

  /**
   * 파일마다 따로 명령을 준다. 한 명령으로 묶으면 저장할 때의 서식 맞춤 · import 정리로 한 파일만 바뀌어도 Ctrl+Z 가 모두 막힌다.
   * 한 번에 되돌리는 것은 {@link #undo} 가 한다.
   */
  private static void write(Project project, Map<VirtualFile, String> texts) {
    texts.forEach((file, text) -> WriteCommandAction.writeCommandAction(project).withName(EiDbBundle.message("codeflow.fix.edit")).run(() -> {
      Document d = document(file);
      if (d == null) return;
      d.setText(text);
      PsiDocumentManager.getInstance(project).commitDocument(d);
    }));
  }

  /** 넣은 파일들을 모두 고치기 전으로 돌리고 저장한다. 사용자가 그만두면 false. 넣은 뒤 더 고친 파일이 있으면(빈칸 · import 는 저장할 때 바뀌어 세지 않는다) 묻는다. */
  private static boolean undo(Project project, Map<VirtualFile, String> from, Map<VirtualFile, String> to) {
    Map<VirtualFile, String> back = new LinkedHashMap<>();
    List<String> more = new ArrayList<>();
    from.forEach((file, before) -> {
      Document d = document(file);
      if (d == null || d.getText().equals(before)) return;
      back.put(file, before);
      if (!bare(d.getText()).equals(bare(to.get(file)))) more.add(file.getName());
    });
    if (back.isEmpty()) return true;
    if (!more.isEmpty() && Messages.showYesNoDialog(project, EiDbBundle.message("codeflow.fix.review.undo.more", String.join(", ", more)), EiDbBundle.message("codeflow.fix.review.undo"), Messages.getWarningIcon()) != Messages.YES) return false;
    if (ReadonlyStatusHandler.getInstance(project).ensureFilesWritable(back.keySet()).hasReadonlyFiles()) return false;
    write(project, back);
    // 바로 저장해 두지 않으면 다음 저장 때 import 정리가 원래 글을 다시 바꾼다.
    for (VirtualFile file : back.keySet()) {
      Document d = document(file);
      if (d != null) FileDocumentManager.getInstance().saveDocumentAsIs(d);
    }
    return true;
  }

  /** 창이 아직 열려 있으면 되돌린 파일을 다시 넣을 수 있게 한다. */
  private void undone(Set<VirtualFile> files) {
    for (Edited r : rows) {
      if (!files.contains(r.file)) continue;
      r.applied = false;
      state(r, EiDbBundle.message("codeflow.fix.review.undone"), false);
    }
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
    if (left() == 0 || Messages.showYesNoDialog(getContentPane(), EiDbBundle.message("codeflow.fix.review.lose", left()), getTitle(), Messages.getQuestionIcon()) == Messages.YES) super.doCancelAction();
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
        setIcon(r.file.getFileType().getIcon());
        append(r.file.getName());
        int slash = r.path.lastIndexOf('/');
        if (slash > 0) append("  " + r.path.substring(0, slash), SimpleTextAttributes.GRAYED_ATTRIBUTES);
      }
      else append(r.state, r.bad ? SimpleTextAttributes.ERROR_ATTRIBUTES : SimpleTextAttributes.REGULAR_ATTRIBUTES);
      setToolTipText(column == FILE ? r.path : r.state);
    }
  }
}
