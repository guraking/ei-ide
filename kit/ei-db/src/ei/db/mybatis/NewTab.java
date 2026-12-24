package ei.db.mybatis;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.command.undo.UndoUtil;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.editor.event.DocumentEvent;
import com.intellij.openapi.editor.event.DocumentListener;
import com.intellij.openapi.editor.ex.EditorEx;
import com.intellij.openapi.editor.highlighter.EditorHighlighterFactory;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.fileEditor.impl.LoadTextUtil;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VfsUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileManager;
import com.intellij.openapi.vfs.newvfs.BulkFileListener;
import com.intellij.openapi.vfs.newvfs.events.VFileEvent;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.testFramework.LightVirtualFile;
import com.intellij.ui.ColoredTableCellRenderer;
import com.intellij.ui.OnePixelSplitter;
import com.intellij.ui.SimpleTextAttributes;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBTextField;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBUI;
import ei.db.DbConfig;
import ei.db.EiDbBundle;
import ei.db.Notify;
import ei.db.ai.ide.AiAvailability;
import ei.db.ai.ide.AiIde;
import ei.db.ai.ide.RealMethods;
import ei.db.front.AiEdits;
import ei.db.front.FixRank;
import ei.db.front.NameSwap;
import ei.db.front.NewFile;
import ei.db.gen.Ui;
import ei.db.mybatis.NewTrace.Layer;
import ei.db.mybatis.NewTrace.Sample;
import ei.db.mybatis.NewTrace.Source;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JTable;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.table.AbstractTableModel;
import java.awt.BorderLayout;
import java.awt.GridLayout;
import java.awt.event.KeyEvent;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 코드 흐름 창의 「새로 만들기」 탭: 비슷한 화면부터 쿼리까지 한 벌을 본보기로 새 기능의 파일들을 만든다.
 * 먼저 이름만 바꾼 초안을 만들고(AI 없이도 쓴다), AI 는 만들 내용에 맞게 파일을 하나씩 고친다. 「체크한 파일 만들기」 를 누르기 전에는 아무 파일도 만들지 않는다.
 */
final class NewTab extends JPanel implements Disposable {
  private static final String SPLIT_KEY = "ei.db.codeflow.new.split";
  private static final float SPLIT_PROPORTION = 0.45f;
  private static final String COLUMNS_KEY = "codeflow.new";
  private static final int GAP = 8;
  private static final double MILLIS = 1000;
  private static final int CHECK = 0;
  private static final int FILE = 1;
  private static final int KIND = 2;
  private static final int STATE = 3;
  private static final int[] WEIGHTS = {0, 60, 14, 26};
  private static final int WEIGHT_UNIT = 10;

  /** 새 파일 하나. 화면 스레드에서만 읽고 쓴다. */
  private static final class Row {
    final Source source;
    final String target;
    final Document text = EditorFactory.getInstance().createDocument("");
    boolean on;
    /** 새 파일 자리에 이미 파일이 있다. 덮어쓰지 않는다. */
    boolean exists;
    /** 이름만 바꾼 초안에서 달라졌다(AI 나 사용자가 고침). 초안을 다시 만들지 않는다. */
    boolean changed;
    boolean bad;
    String state;

    Row(Source source, String target) {
      this.source = source;
      this.target = target;
    }

    String name() { return target.substring(source.root().length()); }
  }

  private final Project project;
  private final CodeFlowView.Runner runner;
  private final FixFind find;
  private final JBLabel sampleName = new JBLabel(" ");
  private final JBLabel time = new JBLabel(" ");
  private final RequestBox request = new RequestBox(this, EiDbBundle.message("codeflow.new.request.hint"), () -> listFiles());
  private final JBTextField from = field(null);
  private final JBTextField to = field("codeflow.new.name.hint");
  private final JBTextField koreanFrom = field("codeflow.new.korean.from.hint");
  private final JBTextField koreanTo = field("codeflow.new.korean.hint");
  private final JButton listButton = CodeFlowView.button(EiDbBundle.message("codeflow.new.list"), () -> listFiles());
  private final JButton makeButton = button("codeflow.new.make", AllIcons.Actions.AddFile, this::make);
  private final JButton aiButton = button("codeflow.new.ai", AllIcons.Actions.Lightning, this::ai);
  private final SpecReader spec;
  private final Model model = new Model();
  private final JBTable table = new JBTable(model);
  private final JPanel right = new JPanel(new BorderLayout());

  private @Nullable VirtualFile screen;
  private @Nullable Sample sample;
  private @Nullable NameSwap swap;
  /** 목록을 만들 때의 네 이름. 그 뒤 고쳤으면 목록을 다시 만들어야 한다. */
  private List<String> listed = List.of();
  private @Nullable Editor editor;
  /** 프로그램이 글을 바꾸는 중(사용자가 고친 것으로 세지 않는다). */
  private boolean filling;
  /** AI 가 고치는 중인 파일. 그동안은 목록 · 만들기를 막는다. */
  private boolean busy;

  NewTab(Project project) {
    super(new BorderLayout());
    this.project = project;
    runner = new CodeFlowView.Runner(project);
    // 만든 파일을 Ctrl+Z 로 되돌리거나 지우면 다시 만들 수 있게 한다.
    project.getMessageBus().connect(this).subscribe(VirtualFileManager.VFS_CHANGES, new BulkFileListener() {
      @Override public void after(@NotNull List<? extends VFileEvent> events) { gone(); }
    });
    find = new FixFind(project);
    Disposer.register(this, runner);
    spec = new SpecReader(project, this, request, NewFile.spec(), List::of, time::setText);
    aiButton.setToolTipText(EiDbBundle.message("codeflow.new.ai.tip"));
    JPanel buttons = CodeFlowView.buttonRow(GAP);
    buttons.add(listButton);
    buttons.add(spec.button);
    buttons.add(aiButton);
    buttons.add(makeButton);
    buttons.add(spec.connection);
    showAiButtons();
    time.setForeground(SimpleTextAttributes.GRAYED_ATTRIBUTES.getFgColor());
    buttons.add(time);
    add(CodeFlowView.topRow(FormBuilder.createFormBuilder()
        .addLabeledComponent(EiDbBundle.message("codeflow.new.sample"), sampleName)
        .addLabeledComponent(EiDbBundle.message("codeflow.new.request"), request)
        .addLabeledComponent(EiDbBundle.message("codeflow.new.names"), pair(swap(null, from, to), swap(EiDbBundle.message("codeflow.new.korean"), koreanFrom, koreanTo)))
        .addComponent(buttons)
        .getPanel()), BorderLayout.NORTH);

    CodeFlowView.say(table, EiDbBundle.message("codeflow.new.empty"));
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
      table.getColumnModel().getColumn(c).setPreferredWidth(JBUI.scale(WEIGHTS[c] * WEIGHT_UNIT));
    }
    Ui.fitColumn(table, CHECK, "");
    Ui.rememberColumns(table, COLUMNS_KEY);
    table.getTableHeader().setReorderingAllowed(false);

    OnePixelSplitter split = new OnePixelSplitter(false, SPLIT_KEY, SPLIT_PROPORTION);
    split.setHonorComponentsMinimumSize(false);
    split.setFirstComponent(CodeFlowView.scroll(table));
    split.setSecondComponent(right);
    add(split, BorderLayout.CENTER);
  }

  private JBTextField field(@Nullable String hint) {
    JBTextField f = new JBTextField();
    if (hint != null) f.getEmptyText().setText(EiDbBundle.message(hint));
    f.addActionListener(e -> listFiles());
    return f;
  }

  /** 「본보기 이름 → 새 이름」. */
  private static JComponent swap(@Nullable String label, JComponent a, JComponent b) {
    JPanel right = new JPanel(new BorderLayout(JBUI.scale(GAP), 0));
    right.add(new JBLabel("→"), BorderLayout.WEST);
    right.add(b, BorderLayout.CENTER);
    JPanel p = new JPanel(new BorderLayout(JBUI.scale(GAP), 0));
    if (label != null) p.add(new JBLabel(label), BorderLayout.WEST);
    p.add(pair(a, right), BorderLayout.CENTER);
    return p;
  }

  /** 두 칸이 줄 폭을 반씩 채운다. */
  private static JComponent pair(JComponent a, JComponent b) {
    JPanel p = new JPanel(new GridLayout(1, 2, JBUI.scale(GAP), 0));
    p.add(a);
    p.add(b);
    return p;
  }

  private static JButton button(String key, Icon icon, Runnable run) {
    JButton b = new JButton(EiDbBundle.message(key), icon);
    b.addActionListener(e -> run.run());
    return b;
  }

  // ---------------------------------------------------------------- 목록

  /** 우클릭한 화면을 본보기로 시작한다: 본보기 이름을 짐작해 넣고, 새 이름을 적기를 기다린다. */
  void start(VirtualFile file) {
    if (busy || !file.equals(screen) && !mayLose()) return;
    if (!file.equals(screen)) {
      screen = file;
      from.setText("");
      to.setText("");
      koreanFrom.setText("");
      koreanTo.setText("");
      rows(List.of(), null, null);
    }
    sampleName.setText(file.getName());
    sampleName.setToolTipText(file.getPresentableUrl());
    showAiButtons();
    if (from.getText().isBlank()) read();
    request.focus();
  }

  /** 본보기를 읽어 이름을 채우고 새 이름이 있으면 목록까지 만든다. */
  private void read() {
    VirtualFile file = screen;
    if (file == null || !file.isValid()) {
      Notify.warning(project, EiDbBundle.message("codeflow.new.need.start"));
      return;
    }
    PsiDocumentManager.getInstance(project).commitAllDocuments();
    String name = from.getText().trim();
    CodeFlowView.say(table, EiDbBundle.message("codeflow.searching"));
    long began = System.currentTimeMillis();
    runner.start(EiDbBundle.message("codeflow.progress"), "새로 만들기 본보기", indicator -> new NewTrace(project, find).of(indicator, file, name), s -> {
      if (s == null) {
        CodeFlowView.say(table, EiDbBundle.message("codeflow.gone"));
        return;
      }
      sample = s;
      if (from.getText().isBlank()) from.setText(s.name());
      time.setText(EiDbBundle.message("codeflow.fix.time.find", seconds(began)) + (s.cut() ? " · " + EiDbBundle.message("codeflow.fix.cut") : ""));
      CodeFlowView.say(table, EiDbBundle.message(s.sources().isEmpty() ? "codeflow.new.none" : "codeflow.new.need.name", StringUtil.notNullize(from.getText())));
      if (!to.getText().isBlank()) fill(s);
    }, () -> CodeFlowView.say(table, EiDbBundle.message("codeflow.stopped")));
  }

  /** 「파일 목록 만들기」 · Enter. 소스를 다시 읽는다. */
  private void listFiles() {
    if (busy) return;
    if (screen == null) {
      Notify.warning(project, EiDbBundle.message("codeflow.new.need.start"));
      return;
    }
    if (NAME.matcher(to.getText().trim()).matches()) {
      if (to.getText().trim().equalsIgnoreCase(from.getText().trim())) warn("codeflow.new.need.other", to);
      else if (mayLose()) read();
    }
    else warn("codeflow.new.need.name", to);
  }

  private static final Pattern NAME = Pattern.compile("[A-Za-z][A-Za-z0-9]*(?:[ _-][A-Za-z0-9]+)*");

  private void warn(String key, JComponent at) {
    Notify.warning(project, EiDbBundle.message(key));
    at.requestFocusInWindow();
  }

  /** AI 나 사용자가 고친 글이 있으면 버려도 되는지 묻는다. 이미 만든 파일은 세지 않는다. */
  private boolean mayLose() {
    for (Row r : model.rows) {
      if (r.changed && !r.exists) return Messages.showYesNoDialog(project, EiDbBundle.message("codeflow.new.lost"), EiDbBundle.message("codeflow.tab.new"), Messages.getQuestionIcon()) == Messages.YES;
    }
    return true;
  }

  private List<String> names() { return List.of(from.getText().trim(), to.getText().trim(), koreanFrom.getText().trim(), koreanTo.getText().trim()); }

  private void fill(Sample s) {
    List<String> n = names();
    // 본보기를 읽는 사이에 이름을 고쳤을 수 있다.
    if (!NAME.matcher(n.get(0)).matches() || !NAME.matcher(n.get(1)).matches() || n.get(0).equalsIgnoreCase(n.get(1))) return;
    // 소문자로 적은 이름(deliveryPlan)도 받는다.
    NameSwap now = new NameSwap(StringUtil.capitalize(n.get(0)), StringUtil.capitalize(n.get(1)), n.get(2), n.get(3));
    List<Row> rows = new ArrayList<>();
    for (Source one : s.sources()) {
      Row r = new Row(one, NewTrace.target(one, now));
      r.exists = LocalFileSystem.getInstance().refreshAndFindFileByPath(r.target) != null;
      r.on = one.mine() && !r.exists;
      r.state = EiDbBundle.message(r.exists ? "codeflow.new.state.exists" : "codeflow.new.state.named");
      rows.add(r);
    }
    listed = n;
    rows(rows, now, s);
  }

  private void rows(List<Row> rows, @Nullable NameSwap now, @Nullable Sample s) {
    swap = now;
    sample = s;
    model.rows = rows;
    drafts();
    for (Row r : rows) r.text.addDocumentListener(new DocumentListener() {
      @Override
      public void documentChanged(@NotNull DocumentEvent e) {
        if (filling || r.changed && !r.bad) return;
        r.changed = true;
        r.bad = false;
        r.state = EiDbBundle.message("codeflow.new.state.edited");
        model.changed(r);
      }
    });
    model.fireTableDataChanged();
    if (rows.isEmpty()) showSelected();
    else table.setRowSelectionInterval(0, 0);
  }

  /** 아직 고치지 않은 초안들을 지금 체크에 맞춰 다시 만든다(체크를 뺀 파일을 가리키는 이름은 본보기 이름 그대로다). */
  private void drafts() {
    if (swap == null) return;
    List<Source> copied = new ArrayList<>();
    for (Row r : model.rows) if (r.on || r.exists) copied.add(r.source);
    for (Row r : model.rows) if (!r.changed) UndoUtil.disableUndoIn(r.text, () -> set(r, NewTrace.draft(r.source, swap, copied)));
  }

  private void gone() {
    for (Row r : model.rows) {
      if (!r.exists || LocalFileSystem.getInstance().findFileByPath(r.target) != null) continue;
      r.exists = false;
      r.on = true;
      state(r, r.changed ? "codeflow.new.state.edited" : "codeflow.new.state.named");
    }
  }

  private void set(Row r, String text) {
    filling = true;
    try {
      WriteCommandAction.runWriteCommandAction(project, () -> r.text.setText(StringUtil.convertLineSeparators(text)));
    }
    finally {
      filling = false;
    }
  }

  private void showSelected() {
    int row = table.getSelectedRow();
    Row r = row < 0 || row >= model.rows.size() ? null : model.rows.get(row);
    if (editor != null && r != null && editor.getDocument() == r.text) return;
    release();
    if (r != null) {
      editor = EditorFactory.getInstance().createEditor(r.text, project);
      if (editor instanceof EditorEx ex) {
        ex.setHighlighter(EditorHighlighterFactory.getInstance().createEditorHighlighter(project, new LightVirtualFile(r.source.file().getName(), "")));
      }
      editor.getSettings().setFoldingOutlineShown(false);
      editor.setBorder(JBUI.Borders.empty());
      right.add(editor.getComponent(), BorderLayout.CENTER);
    }
    right.revalidate();
    right.repaint();
  }

  private void release() {
    right.removeAll();
    if (editor != null) EditorFactory.getInstance().releaseEditor(editor);
    editor = null;
  }

  // ---------------------------------------------------------------- AI

  private void showAiButtons() {
    aiButton.setVisible(AiAvailability.usable());
    spec.refresh();
  }

  /** 체크한 파일들을 만드는 차례로 하나씩 고친다. 멈추면 그때까지 고친 것은 남는다. */
  private void ai() {
    if (busy || !ready() || spec.reading()) return;
    if (request.text().isEmpty()) {
      Notify.warning(project, EiDbBundle.message("codeflow.new.need.request"));
      request.focus();
      return;
    }
    String text = request.text();
    List<Row> rows = checked();
    List<String> all = new ArrayList<>();
    for (Row r : rows) {
      all.add(r.name());
      state(r, "codeflow.new.state.waiting");
    }
    String names = listed.get(0) + (listed.get(2).isEmpty() ? "" : "(" + listed.get(2) + ")") + " → " + listed.get(1) + (listed.get(3).isEmpty() ? "" : "(" + listed.get(3) + ")");
    long began = System.currentTimeMillis();
    List<NewFile> now = new ArrayList<>();
    for (Row r : rows) now.add(new NewFile(r.name(), r.text.getText()));
    List<String> mappers = new ArrayList<>();
    for (Row r : rows) if (r.source.layer() == Layer.QUERY) mappers.add(r.text.getText());
    DbConfig db = spec.db();
    busy(true);
    runner.start(EiDbBundle.message("codeflow.new.ai.title"), "새로 만들기 AI", indicator -> {
      NewTables tables = NewTables.read(project, indicator, db, text, mappers);
      onScreen(() -> spec.tell(tables));
      String known = tables.schema() + RealMethods.read(project, text, FixTab.REAL_LIMIT);
      List<NewFile> before = new ArrayList<>();
      List<Answer> answers = Collections.synchronizedList(new ArrayList<>());
      for (int i = 0; i < rows.size(); i++) {
        ProgressManager.checkCanceled();
        Row r = rows.get(i);
        NewFile f = now.get(i);
        if (f.text().length() > NewFile.MAX_FILE) {
          onScreen(() -> state(r, "codeflow.new.state.long"));
          continue;
        }
        String step = EiDbBundle.message("codeflow.new.ai.step", i + 1, rows.size(), f.path().substring(f.path().lastIndexOf('/') + 1));
        onScreen(() -> state(r, "codeflow.new.state.working"));
        FixRank.Prompt p = NewFile.prompt(text, names, known, all, before, f);
        indicator.setText2(step);
        String answer = AiIde.answer(project, indicator, p.system(), p.user());
        ProgressManager.checkCanceled();
        // 엔진이 꺼졌거나 실패했다(까닭은 알림에 있다). 나머지도 물을 수 없다.
        if (answer == null) return false;
        AiEdits.Result e = AiEdits.apply(f.text(), answer);
        int line = EditState.errorLine(project, r.source.file(), e.text());
        before.add(new NewFile(f.path(), e.text()));
        Answer one = new Answer(r, f.text(), e.text(), EditState.of(r.source.file().getName(), f.text(), e, line, tables.unknown(), List.of()));
        answers.add(one);
        onScreen(() -> {
          answered(r, f.text(), e);
          state(one, one.state());
          time.setText(EiDbBundle.message("codeflow.fix.time.ai", seconds(began)) + " · " + step + (tables.names().isEmpty() ? "" : " · DB: " + String.join(", ", tables.names())));
        });
        List<String> texts = new ArrayList<>();
        // 아직 묻지 않았거나 길어서 건너뛴 파일은 초안을 본다.
        for (int k = 0; k < rows.size(); k++) {
          String shown = now.get(k).text();
          for (Answer a : answers) if (a.row() == rows.get(k)) shown = a.after();
          texts.add(shown);
        }
        List<EditState> states = new ArrayList<>();
        for (Answer a : answers) states.add(a.state().calls(project, a.row().source.file().getName(), a.before(), a.after(), texts));
        onScreen(() -> {
          for (int k = 0; k < states.size(); k++) state(answers.get(k), states.get(k));
        });
      }
      return true;
    }, done -> stopped(rows), () -> stopped(rows));
  }

  private void onScreen(Runnable run) {
    ApplicationManager.getApplication().invokeLater(run, x -> project.isDisposed());
  }

  private void answered(Row r, String asked, AiEdits.Result now) {
    // 기다리는 동안 사용자가 고쳤으면 사용자의 글을 둔다.
    if (!r.text.getText().equals(asked)) {
      state(r, "codeflow.new.state.edited");
      return;
    }
    if (now.applied() > 0) {
      set(r, now.text());
      r.changed = true;
    }
  }

  /** AI 가 답한 파일 하나: 묻기 전의 글 · 답을 넣은 글 · 살펴본 결과. */
  private record Answer(Row row, String before, String after, EditState state) {}

  private void state(Answer a, EditState state) {
    // 그 사이 사용자가 고친 파일은 살펴본 글이 아니다.
    if (!a.row().text.getText().equals(a.after())) return;
    a.row().state = state.text();
    a.row().bad = state.bad();
    model.changed(a.row());
  }

  private void stopped(List<Row> rows) {
    busy(false);
    String waiting = EiDbBundle.message("codeflow.new.state.waiting");
    String working = EiDbBundle.message("codeflow.new.state.working");
    for (Row r : rows) if (r.state.equals(waiting) || r.state.equals(working)) state(r, r.changed ? "codeflow.new.state.edited" : "codeflow.new.state.named");
  }

  private void busy(boolean now) {
    busy = now;
    for (JButton b : List.of(listButton, spec.button, aiButton, makeButton)) b.setEnabled(!now);
  }

  private void state(Row r, String key) {
    r.state = EiDbBundle.message(key);
    model.changed(r);
  }

  // ---------------------------------------------------------------- 만들기

  private List<Row> checked() {
    List<Row> out = new ArrayList<>();
    for (Row r : model.rows) if (r.on && !r.exists) out.add(r);
    return out;
  }

  private boolean ready() {
    if (model.rows.isEmpty()) {
      listFiles();
      return false;
    }
    if (!names().equals(listed)) {
      Notify.warning(project, EiDbBundle.message("codeflow.new.need.list"));
      return false;
    }
    if (checked().isEmpty()) {
      Notify.warning(project, EiDbBundle.message("codeflow.new.need.checked"));
      return false;
    }
    return true;
  }

  /** 만들 파일의 글에 체크하지 않은 새 파일(클래스 · 컴포넌트)의 이름이 있으면 「만들 파일 → 없는 이름」. AI 가 고친 뒤에 체크를 빼면 생긴다. */
  private List<String> pointing(List<Row> rows) {
    List<String> out = new ArrayList<>();
    for (Row skipped : model.rows) {
      String name = simpleName(skipped.target);
      if (skipped.on || skipped.exists || name.equals(simpleName(skipped.source.path()))) continue;
      // 소문자 이름(delivery-plan.js)은 변수와 헷갈리므로 import 경로의 끝일 때만 센다.
      Pattern word = Pattern.compile(Character.isUpperCase(name.charAt(0)) ? "\\b" + Pattern.quote(name) + "\\b" : "\\b(?:from|import|require)\\s*\\(?\\s*['\"`][^'\"`]*/" + Pattern.quote(name) + "(?:\\.\\w+)?['\"`]");
      for (Row r : rows) if (word.matcher(r.text.getImmutableCharSequence()).find()) out.add(simpleName(r.target) + " → " + name);
    }
    return out;
  }

  private static String simpleName(String path) { return path.substring(path.lastIndexOf('/') + 1).replaceFirst("\\.\\w+$", ""); }

  /** 체크한 파일들을 만든다. 그 사이 생긴 파일은 덮어쓰지 않는다. */
  private void make() {
    if (busy || !ready()) return;
    List<Row> rows = checked();
    List<String> bad = new ArrayList<>();
    for (Row r : rows) {
      int line = EditState.errorLine(project, r.source.file(), r.text.getText());
      if (line == 0) continue;
      r.bad = true;
      r.state = EiDbBundle.message("codeflow.new.state.error", line);
      model.changed(r);
      bad.add(r.target.substring(r.target.lastIndexOf('/') + 1));
    }
    if (!bad.isEmpty() && Messages.showYesNoDialog(project, EiDbBundle.message("codeflow.new.errors", String.join(", ", bad)), EiDbBundle.message("codeflow.tab.new"), Messages.getWarningIcon()) != Messages.YES) return;
    List<String> pointing = pointing(rows);
    if (!pointing.isEmpty() && Messages.showYesNoDialog(project, EiDbBundle.message("codeflow.new.pointing", String.join(", ", pointing)), EiDbBundle.message("codeflow.tab.new"), Messages.getWarningIcon()) != Messages.YES) return;
    List<VirtualFile> made = new ArrayList<>();
    try {
      WriteCommandAction.writeCommandAction(project).withName(EiDbBundle.message("codeflow.tab.new")).withGlobalUndo().run(() -> {
        for (Row r : rows) {
          int slash = r.target.lastIndexOf('/');
          VirtualFile dir = VfsUtil.createDirectories(r.target.substring(0, slash));
          String name = r.target.substring(slash + 1);
          if (dir.findChild(name) != null) {
            r.exists = true;
            state(r, "codeflow.new.state.exists");
            continue;
          }
          VirtualFile f = dir.createChildData(this, name);
          f.setCharset(r.source.file().getCharset());
          String separator = LoadTextUtil.detectLineSeparator(r.source.file(), true);
          VfsUtil.saveText(f, StringUtil.convertLineSeparators(r.text.getText(), separator == null ? "\n" : separator));
          made.add(f);
          r.exists = true;
          r.bad = false;
          state(r, "codeflow.new.state.made");
        }
      });
    }
    catch (IOException e) {
      Notify.error(project, EiDbBundle.message("codeflow.new.make.failed", String.valueOf(e.getMessage())));
    }
    if (made.isEmpty()) return;
    FileEditorManager.getInstance(project).openFile(made.get(made.size() - 1), true);
    List<String> where = new ArrayList<>();
    if (sample != null) for (String p : sample.elsewhere()) where.add(p.substring(p.lastIndexOf('/', p.lastIndexOf('/') - 1) + 1));
    Notify.info(project, EiDbBundle.message("codeflow.new.made", made.size()) + "<br>"
        + (where.isEmpty() ? EiDbBundle.message("codeflow.new.made.menu") : EiDbBundle.message("codeflow.new.made.register", StringUtil.escapeXmlEntities(String.join(", ", where)))));
  }

  private static String seconds(long began) { return String.format(Locale.ROOT, "%.1f", (System.currentTimeMillis() - began) / MILLIS); }

  @Override
  public void dispose() { release(); }

  // ---------------------------------------------------------------- 표

  private final class Model extends AbstractTableModel {
    private List<Row> rows = List.of();

    void changed(Row r) {
      int i = rows.indexOf(r);
      if (i >= 0) fireTableRowsUpdated(i, i);
    }

    void toggle(int row) {
      Row r = rows.get(row);
      if (r.exists || busy) return;
      r.on = !r.on;
      drafts();
      fireTableRowsUpdated(0, rows.size() - 1);
    }

    @Override public int getRowCount() { return rows.size(); }
    @Override public int getColumnCount() { return WEIGHTS.length; }
    @Override public Class<?> getColumnClass(int column) { return column == CHECK ? Boolean.class : Object.class; }
    @Override public boolean isCellEditable(int row, int column) { return column == CHECK && !rows.get(row).exists && !busy; }
    @Override public void setValueAt(Object value, int row, int column) { toggle(row); }

    @Override
    public String getColumnName(int column) {
      return switch (column) {
        case FILE -> EiDbBundle.message("codeflow.new.column.file");
        case KIND -> EiDbBundle.message("codeflow.new.column.kind");
        case STATE -> EiDbBundle.message("codeflow.new.column.state");
        default -> "";
      };
    }

    @Override
    public Object getValueAt(int row, int column) {
      Row r = rows.get(row);
      return switch (column) {
        case CHECK -> r.on;
        case FILE -> r.name();
        case KIND -> kind(r.source.layer());
        default -> r.state;
      };
    }
  }

  private static String kind(Layer l) {
    return EiDbBundle.message(switch (l) {
      case DTO -> "codeflow.fix.kind.dto";
      case QUERY -> "codeflow.group.sql";
      case MAPPER -> "codeflow.kind.mapper";
      case SERVICE -> "codeflow.kind.service";
      case CONTROLLER -> "codeflow.kind.controller";
      case SCRIPT -> "codeflow.new.kind.script";
      case SCREEN -> "codeflow.fix.kind.screen";
    });
  }

  private final class Renderer extends ColoredTableCellRenderer {
    @Override
    protected void customizeCellRenderer(@NotNull JTable t, @Nullable Object value, boolean selected, boolean hasFocus, int row, int column) {
      setBorder(null);
      if (value == null) return;
      Row r = model.rows.get(row);
      String s = value.toString();
      if (column == FILE) {
        setIcon(r.source.file().getFileType().getIcon());
        // 좁은 칸에서도 파일 이름이 먼저 보이게 폴더는 뒤에 흐리게.
        int slash = s.lastIndexOf('/') + 1;
        append(s.substring(slash), r.exists ? SimpleTextAttributes.GRAYED_ATTRIBUTES : SimpleTextAttributes.REGULAR_ATTRIBUTES);
        if (slash > 0) append("  " + s.substring(0, slash - 1), SimpleTextAttributes.GRAYED_ATTRIBUTES);
      }
      else append(s, column == STATE && r.bad ? SimpleTextAttributes.ERROR_ATTRIBUTES : column == KIND ? SimpleTextAttributes.GRAYED_ATTRIBUTES : SimpleTextAttributes.REGULAR_ATTRIBUTES);
      setToolTipText(column == FILE ? r.target : s);
    }
  }
}
