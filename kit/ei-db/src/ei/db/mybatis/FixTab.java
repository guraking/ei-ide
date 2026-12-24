package ei.db.mybatis;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.RangeMarker;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.pom.Navigatable;
import com.intellij.ui.CollectionListModel;
import com.intellij.ui.ColoredListCellRenderer;
import com.intellij.ui.ColoredTableCellRenderer;
import com.intellij.ui.DoubleClickListener;
import com.intellij.ui.OnePixelSplitter;
import com.intellij.ui.SimpleTextAttributes;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBList;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBUI;
import ei.db.DbConfig;
import ei.db.EiDbBundle;
import ei.db.Notify;
import ei.db.ai.ide.AiAvailability;
import ei.db.ai.ide.AiChatWindow;
import ei.db.ai.AiChat;
import ei.db.ai.ide.AiIde;
import ei.db.ai.ide.RealMethods;
import ei.db.front.AiEdits;
import ei.db.front.FixFile;
import ei.db.front.FixRank;
import ei.db.front.FixSpot;
import ei.db.front.FixTasks;
import ei.db.front.FrontFlow;
import ei.db.front.NewFile;
import ei.db.front.UrlMatch;
import ei.db.mybatis.FixFind.Link;
import ei.db.mybatis.FixFind.Traced;
import ei.db.gen.Ui;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JTable;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.table.AbstractTableModel;
import java.awt.BorderLayout;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.IntConsumer;

/**
 * 코드 흐름 창의 「고칠 곳 찾기」 탭: 화면의 버튼 · 함수가 부르는 API(왼쪽)와, 체크한 API 의 화면 · DTO · 서비스 · 매퍼 · 쿼리 가운데
 * 고칠 수 있는 곳들(오른쪽, 고칠 내용과 가까운 차례). AI 는 오른쪽 번호 가운데에서만 고르고, 마지막 체크는 사용자가 정한다.
 */
final class FixTab extends JPanel implements Disposable {
  private static final String SPLIT_KEY = "ei.db.codeflow.fix.split";
  private static final float SPLIT_PROPORTION = 0.3f;
  private static final String TASK_SPLIT_KEY = "ei.db.codeflow.fix.tasks.split";
  private static final float TASK_SPLIT_PROPORTION = 0.4f;
  private static final String COLUMNS_KEY = "codeflow.fix";
  /** 요청에 적은 클래스의 실제 메서드로 보내는 글 길이(글자). */
  static final int REAL_LIMIT = 3_000;
  /** 버튼이 아니라 화면 파일 전체에서 시작했을 때 처음에 체크하는 API 수. */
  private static final int FIRST_CHECKED = 3;
  private static final int BUTTON_GAP = 8;
  private static final double MILLIS = 1000;
  /** 대화 창의 내 질문 말풍선에 보이는 고칠 내용 길이. */
  private static final int SHOWN_TEXT = 200;
  private static final int CHECK = 0;
  private static final int NUMBER = 1;
  private static final int PLACE = 2;
  private static final int KIND = 3;
  private static final int FIELD = 4;
  private static final int ABOUT = 5;
  /** 번호 칸의 폭을 재는 글(머리 글의 안쪽 여백까지 들어가는 길이). */
  private static final String NUMBER_SAMPLE = "0000000";
  private static final int[] WEIGHTS = {0, 0, 37, 9, 20, 34};
  private static final int WEIGHT_UNIT = 10;

  /** 오른쪽 목록 한 벌. rows 는 모든 할 일을 합친 줄들, byTask 는 할 일마다 줄 세운 것(tasks 의 차례). */
  private record Ranked(String request, List<FixTrace.Place> places, List<FixRank.Row> rows, List<FixRank.Task> tasks, List<List<FixRank.Row>> byTask, boolean cut) {}

  private final Project project;
  private final CodeFlowView.Runner finder;
  private final FixFind find;
  private final JBLabel start = new JBLabel(" ");
  private final JBLabel time = new JBLabel(" ");
  private final RequestBox request = new RequestBox(this, EiDbBundle.message("codeflow.fix.request.hint"), () -> find(null));
  /** 할 일이 여럿일 때 왼쪽 위에 보이는 목록. 맨 위는 전체다. */
  private final CollectionListModel<String> tasks = new CollectionListModel<>();
  private final JBList<String> taskList = new JBList<>(tasks);
  private final JComponent taskPane = CodeFlowView.scroll(taskList);
  private final OnePixelSplitter left = new OnePixelSplitter(true, TASK_SPLIT_KEY, TASK_SPLIT_PROPORTION);
  private final LinkModel links = new LinkModel();
  private final PlaceModel places = new PlaceModel();
  private final JBTable linkTable = new JBTable(links);
  private final JBTable placeTable = new JBTable(places);
  private final JButton editButton = ai("codeflow.fix.edit", this::editWithAi);
  private final List<JButton> aiButtons = List.of(ai("codeflow.fix.ai", this::pickWithAi), editButton, ai("codeflow.fix.chat", this::sendToChat));
  private final SpecReader spec;
  /** AI 가 고치는 일. 그동안 다시 찾아도 멈추지 않는다. */
  private final CodeFlowView.Runner editor;

  private @Nullable VirtualFile startFile;
  private int startOffset;
  /** 시작한 자리. 위쪽 글을 고쳐도 같은 자리를 가리킨다. */
  private @Nullable RangeMarker startMark;
  private @Nullable Traced traced;
  /** 사용자가 왼쪽 체크를 바꿨으면 다시 찾을 때 처음 체크로 돌리지 않는다. */
  private boolean linksTouched;
  private double findSeconds;
  private double aiSeconds;
  FixTab(Project project) {
    super(new BorderLayout());
    this.project = project;
    finder = new CodeFlowView.Runner(project);
    find = new FixFind(project);
    Disposer.register(this, finder);
    editor = new CodeFlowView.Runner(project);
    Disposer.register(this, editor);
    spec = new SpecReader(project, this, request, NewFile.fixSpec(), this::queries, time::setText);

    JPanel buttons = CodeFlowView.buttonRow(BUTTON_GAP);
    buttons.add(CodeFlowView.button(EiDbBundle.message("codeflow.fix.find"), () -> find(null)));
    buttons.add(spec.button);
    for (JButton b : aiButtons) buttons.add(b);
    buttons.add(spec.connection);
    showAiButtons();
    ActionLink names = new ActionLink(EiDbBundle.message("codeflow.fix.names"), (java.awt.event.ActionListener) e -> askCallNames());
    names.setToolTipText(EiDbBundle.message("codeflow.fix.names.tip"));
    buttons.add(names);
    time.setForeground(SimpleTextAttributes.GRAYED_ATTRIBUTES.getFgColor());
    buttons.add(time);
    add(CodeFlowView.topRow(FormBuilder.createFormBuilder()
        .addLabeledComponent(EiDbBundle.message("codeflow.fix.start"), start)
        .addLabeledComponent(EiDbBundle.message("codeflow.fix.request"), request)
        .addComponent(buttons)
        .getPanel()), BorderLayout.NORTH);

    taskList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
    taskList.setCellRenderer(new ColoredListCellRenderer<>() {
      @Override
      protected void customizeCellRenderer(@NotNull JList<? extends String> list, String text, int index, boolean selected, boolean hasFocus) {
        append(text);
        setToolTipText(text);
      }
    });
    taskList.addListSelectionListener(e -> {
      if (!e.getValueIsAdjusting()) places.view(taskList.getSelectedIndex() - 1);
    });
    linkTable.setTableHeader(null);
    CodeFlowView.say(linkTable, EiDbBundle.message("codeflow.fix.apis.empty"));
    CodeFlowView.say(placeTable, EiDbBundle.message("codeflow.fix.empty"));
    setUp(linkTable, row -> navigate(links.rows.get(row)), links::toggle);
    setUp(placeTable, row -> places.place(row).nav().navigate(true), places::toggle);
    linkTable.getColumnModel().getColumn(1).setCellRenderer(new LinkRenderer());
    PlaceRenderer renderer = new PlaceRenderer();
    for (int c = NUMBER; c <= ABOUT; c++) placeTable.getColumnModel().getColumn(c).setCellRenderer(renderer);
    for (int c = PLACE; c <= ABOUT; c++) placeTable.getColumnModel().getColumn(c).setPreferredWidth(JBUI.scale(WEIGHTS[c] * WEIGHT_UNIT));
    Ui.fitColumn(linkTable, CHECK, "");
    Ui.fitColumn(placeTable, CHECK, "");
    Ui.fitColumn(placeTable, NUMBER, NUMBER_SAMPLE);
    Ui.rememberColumns(placeTable, COLUMNS_KEY);
    placeTable.getTableHeader().setReorderingAllowed(false);

    OnePixelSplitter split = new OnePixelSplitter(false, SPLIT_KEY, SPLIT_PROPORTION);
    split.setHonorComponentsMinimumSize(false);
    left.setHonorComponentsMinimumSize(false);
    left.setSecondComponent(CodeFlowView.scroll(linkTable));
    split.setFirstComponent(left);
    split.setSecondComponent(CodeFlowView.scroll(placeTable));
    add(split, BorderLayout.CENTER);
  }

  /** 창을 만든 뒤에 엔진을 확인하기도 해 찾을 때마다 다시 본다. */
  private void showAiButtons() {
    for (JButton b : aiButtons) b.setVisible(AiAvailability.usable());
    spec.refresh();
  }

  private static JButton ai(String key, Runnable run) {
    JButton b = new JButton(EiDbBundle.message(key), AllIcons.Actions.Lightning);
    b.setToolTipText(EiDbBundle.message(key + ".tip"));
    b.addActionListener(e -> run.run());
    return b;
  }

  /** 두 번 누르기 · Enter 는 그 자리로, Space 는 고른 줄의 체크. */
  private static void setUp(JBTable table, IntConsumer open, java.util.function.Consumer<int[]> toggle) {
    table.setShowGrid(false);
    table.setStriped(false);
    table.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
    new DoubleClickListener() {
      @Override
      protected boolean onDoubleClick(@NotNull MouseEvent e) {
        int row = table.rowAtPoint(e.getPoint());
        if (row < 0 || table.columnAtPoint(e.getPoint()) == CHECK) return false;
        open.accept(row);
        return true;
      }
    }.installOn(table);
    table.registerKeyboardAction(e -> {
      if (table.getSelectedRow() >= 0) open.accept(table.getSelectedRow());
    }, KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), JComponent.WHEN_FOCUSED);
    table.registerKeyboardAction(e -> toggle.accept(table.getSelectedRows()), KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, 0), JComponent.WHEN_FOCUSED);
  }

  // ---------------------------------------------------------------- 찾기

  /** 우클릭한 자리에서 새로 찾는다. */
  void start(VirtualFile file, int offset) {
    startFile = file;
    startOffset = offset;
    if (startMark != null) startMark.dispose();
    Document doc = ReadAction.compute(() -> FileDocumentManager.getInstance().getDocument(file));
    startMark = doc == null || offset > doc.getTextLength() ? null : doc.createRangeMarker(offset, offset);
    start.setText(file.getName());
    linksTouched = false;
    links.set(List.of());
    find(null);
    request.focus();
  }

  /** 「찾기」 · Enter: 지금 소스를 다시 읽고 고칠 내용에 맞춰 줄 세운다. 사용자가 바꾼 왼쪽 체크는 그대로 둔다. then 은 다 찾은 뒤에 할 일. */
  private void find(@Nullable Runnable then) {
    VirtualFile file = startFile;
    if (file == null || !file.isValid()) {
      Notify.warning(project, EiDbBundle.message("codeflow.fix.need.start"));
      return;
    }
    int offset = startMark != null && startMark.isValid() ? startMark.getStartOffset() : startOffset;
    showAiButtons();
    Set<String> keep = linksTouched ? links.checkedKeys() : null;
    traced = null;
    show(null);
    String text = request.text();
    findSeconds = 0;
    aiSeconds = 0;
    showTime(false);
    CodeFlowView.say(linkTable, EiDbBundle.message("codeflow.searching"));
    CodeFlowView.say(placeTable, EiDbBundle.message("codeflow.searching"));
    long began = System.currentTimeMillis();
    finder.start(EiDbBundle.message("codeflow.progress"), "화면에서 부르는 API", indicator -> find.trace(indicator, file, offset, FixTasks.split(text).size() > 1), t -> {
      double seconds = (System.currentTimeMillis() - began) / MILLIS;
      if (t == null) {
        links.set(List.of());
        stopped("codeflow.gone");
        return;
      }
      traced = t;
      start.setText(t.start());
      start.setToolTipText(t.start());
      CodeFlowView.say(linkTable, EiDbBundle.message("codeflow.fix.apis.none"));
      links.set(t.links());
      if (keep == null) links.firstChecks(t, request.text());
      else links.check(keep);
      collect(t, seconds, then);
    }, () -> stopped("codeflow.stopped"));
  }

  private void stopped(String key) {
    CodeFlowView.say(linkTable, EiDbBundle.message(key));
    CodeFlowView.say(placeTable, EiDbBundle.message(key));
  }

  /** 체크한 API 들의 서버 쪽을 모으고(앞에 모은 것은 다시 쓴다) 줄 세워 오른쪽에 보인다. before 는 화면을 읽는 데 이미 걸린 시간(초). */
  private void collect(Traced t, double before, @Nullable Runnable then) {
    List<Link> checked = links.checked();
    String text = request.text();
    show(null);
    aiSeconds = 0;
    CodeFlowView.say(placeTable, EiDbBundle.message("codeflow.searching"));
    long began = System.currentTimeMillis();
    finder.start(EiDbBundle.message("codeflow.progress"), "고칠 곳", indicator -> rank(indicator, t, checked, text), r -> {
      findSeconds = before + (System.currentTimeMillis() - began) / MILLIS;
      CodeFlowView.say(placeTable, EiDbBundle.message("codeflow.fix.places.none"));
      show(r);
      showTime(r.cut());
      if (then != null) then.run();
    }, () -> CodeFlowView.say(placeTable, EiDbBundle.message("codeflow.stopped")));
  }

  private Ranked rank(ProgressIndicator indicator, Traced t, List<Link> checked, String text) {
    Map<String, FixTrace.Place> all = new LinkedHashMap<>();
    Map<String, Set<String>> labels = new LinkedHashMap<>(t.labels());
    boolean cut = t.cut();
    for (FixTrace.Place p : t.screens()) all.put(p.key(), p);
    for (Link l : checked) for (FixTrace.Place p : t.screensOf().getOrDefault(l, List.of())) all.putIfAbsent(p.key(), p);
    for (Link l : checked) {
      if (l.api() == null) continue;
      indicator.setText(EiDbBundle.message("codeflow.fix.step.server", l.api().label()));
      FixTrace.Result r = find.server(t, l.api());
      cut |= r.cut();
      for (FixTrace.Place p : r.places()) all.merge(p.key(), p, FixTab::wider);
      for (Map.Entry<String, Set<String>> e : r.labels().entrySet()) {
        Set<String> both = new LinkedHashSet<>(labels.getOrDefault(e.getKey(), Set.of()));
        both.addAll(e.getValue());
        labels.put(e.getKey(), both);
      }
    }
    List<FixTrace.Place> list = new ArrayList<>(all.values());
    List<FixSpot> spots = new ArrayList<>();
    Set<String> known = new HashSet<>();
    for (FixTrace.Place p : list) {
      ProgressManager.checkCanceled();
      spots.add(p.spot());
      known.addAll(p.spot().fields() != null ? p.spot().fields() : FixRank.keys(p.spot().source()));
    }
    List<FixRank.Task> tasks = FixRank.tasks(text, labels, known);
    List<List<FixRank.Row>> byTask = new ArrayList<>();
    for (FixRank.Task one : tasks) byTask.add(FixRank.rank(one.text(), spots, one.fields()));
    return new Ranked(text, list, FixRank.merge(byTask), tasks, byTask, cut);
  }

  /** 오른쪽 목록과, 할 일이 여럿이면 왼쪽 위의 할 일 목록을 보인다. null 이면 비운다. */
  private void show(@Nullable Ranked r) {
    places.set(r);
    boolean many = r != null && r.tasks().size() > 1;
    List<String> names = new ArrayList<>();
    if (many) {
      names.add(EiDbBundle.message("codeflow.fix.tasks.all", r.tasks().size()));
      for (int i = 0; i < r.tasks().size(); i++) names.add((i + 1) + ". " + r.tasks().get(i).text());
    }
    tasks.replaceAll(names);
    left.setFirstComponent(many ? taskPane : null);
    if (many) taskList.setSelectedIndex(0);
  }

  /** 두 API 가 같이 쓰는 곳: 한쪽에서만 견주면 그쪽을, 양쪽에서 다르게 견주면 둘 다 견준다. */
  private static FixTrace.Place wider(FixTrace.Place a, FixTrace.Place b) {
    FixSpot from = a.spot().fields() == null ? b.spot() : a.spot();
    return new FixTrace.Place(a.key(), from.on(a.spot().side().with(b.spot().side())), a.nav());
  }

  private void showTime(boolean cut) {
    List<String> parts = new ArrayList<>();
    if (findSeconds > 0) parts.add(EiDbBundle.message("codeflow.fix.time.find", seconds(findSeconds)));
    if (aiSeconds > 0) parts.add(EiDbBundle.message("codeflow.fix.time.ai", seconds(aiSeconds)));
    if (cut) parts.add(EiDbBundle.message("codeflow.fix.cut"));
    time.setText(parts.isEmpty() ? " " : String.join(" · ", parts));
  }

  private static String seconds(double s) { return String.format(Locale.ROOT, "%.1f", s); }

  private void navigate(Link l) {
    FrontFlow.Site s = l.call().trail().get(l.call().trail().size() - 1);
    VirtualFile f = LocalFileSystem.getInstance().findFileByPath(s.path());
    if (f != null) new OpenFileDescriptor(project, f, s.offset()).navigate(true);
  }

  private void askCallNames() {
    String now = Messages.showInputDialog(project, EiDbBundle.message("codeflow.fix.names.text"), EiDbBundle.message("codeflow.fix.names.title"), null,
        FrontSource.callNames(project), null);
    if (now == null || now.trim().equals(FrontSource.callNames(project))) return;
    FrontSource.setCallNames(project, now);
    if (startFile != null) find(null);
  }

  // ---------------------------------------------------------------- AI

  /** 목록과 가까운 곳의 소스를 보내 번호로 고르게 한다. */
  private void pickWithAi() {
    if (spec.reading()) return;
    Ranked r = ready();
    if (r == null) return;
    // 고칠 내용을 바꾸고 바로 눌렀으면 그 글로 다시 줄 세운 뒤에 묻는다.
    if (!r.request().equals(request.text())) {
      find(this::pickWithAi);
      return;
    }
    List<FixSpot> spots = new ArrayList<>();
    for (FixTrace.Place p : r.places()) spots.add(p.spot());
    FixRank.Prompt p = FixRank.prompt(r.request(), traced == null ? "" : traced.start(), spots, r.rows(), r.tasks());
    long began = System.currentTimeMillis();
    AiIde.ask(project, EiDbBundle.message("codeflow.fix.ai.title"), p.system(), p.user(), answer -> {
      if (project.isDisposed()) return;
      if (places.ranked != r) {
        Notify.warning(project, EiDbBundle.message("codeflow.fix.ai.old"));
        return;
      }
      aiSeconds = (System.currentTimeMillis() - began) / MILLIS;
      showTime(r.cut());
      List<FixRank.Pick> picks = FixRank.picks(answer, FixRank.asked(r.rows()));
      if (picks.isEmpty()) Notify.warning(project, EiDbBundle.message("codeflow.fix.ai.none", StringUtil.escapeXmlEntities(StringUtil.shortenTextWithEllipsis(answer, 200, 0))));
      else places.picked(picks);
    });
  }

  private void sendToChat() {
    if (spec.reading() || stale()) return;
    List<FixSpot> spots = new ArrayList<>();
    List<String> whys = new ArrayList<>();
    places.checked(spots, whys);
    if (spots.isEmpty()) {
      Notify.warning(project, EiDbBundle.message("codeflow.fix.need.checked"));
      return;
    }
    String text = request.text();
    AiChatWindow.send(project, EiDbBundle.message("codeflow.fix.chat.shown", spots.size(), StringUtil.shortenTextWithEllipsis(text, SHOWN_TEXT, 0)), FixRank.FIX_QUESTION,
        FixRank.chat(text, traced == null ? "" : traced.start(), spots, whys), false);
  }

  /** 체크한 곳을 파일로 묶어 DTO 부터 화면까지 하나씩 고치고, 전 · 후를 나란히 보인다. 멈추면 그때까지 고친 것만 보인다. */
  private void editWithAi() {
    if (spec.reading() || stale()) return;
    Map<VirtualFile, List<FixFile.Point>> byFile = new LinkedHashMap<>();
    for (Map.Entry<FixTrace.Place, FixFile.Point> e : places.points().entrySet()) {
      VirtualFile f = file(e.getKey().nav());
      if (f != null && f.isInLocalFileSystem()) byFile.computeIfAbsent(f, k -> new ArrayList<>()).add(e.getValue());
    }
    if (byFile.isEmpty()) {
      Notify.warning(project, EiDbBundle.message("codeflow.fix.need.checked"));
      return;
    }
    Map<String, VirtualFile> files = new LinkedHashMap<>();
    List<FixFile> all = new ArrayList<>();
    List<String> mappers = new ArrayList<>();
    byFile.forEach((f, points) -> {
      Document d = ReadAction.compute(() -> FileDocumentManager.getInstance().getDocument(f));
      if (d == null) return;
      String path = shownPath(f);
      files.put(path, f);
      all.add(new FixFile(path, d.getText(), points));
      // 테이블은 파일 전체가 아니라 체크한 쿼리의 것만 읽는다.
      for (FixFile.Point p : points) if (f.getName().endsWith(".xml")) mappers.add(mapper(p.spot()));
    });
    List<FixFile> sorted = FixFile.sorted(all);
    String text = request.text();
    String from = traced == null ? "" : traced.start();
    DbConfig db = spec.db();
    List<FixReview.Answer> done = Collections.synchronizedList(new ArrayList<>());
    long began = System.currentTimeMillis();
    editing(true);
    editor.start(EiDbBundle.message("codeflow.fix.edit.title"), "AI 로 고치기", indicator -> {
      NewTables tables = NewTables.read(project, indicator, db, text, mappers);
      onScreen(() -> spec.tell(tables));
      String known = tables.schema() + RealMethods.read(project, text, REAL_LIMIT);
      List<NewFile> before = new ArrayList<>();
      List<EditState> states = new ArrayList<>();
      for (int i = 0; i < sorted.size(); i++) {
        ProgressManager.checkCanceled();
        FixFile f = sorted.get(i);
        VirtualFile at = files.get(f.path());
        String step = EiDbBundle.message("codeflow.new.ai.step", i + 1, sorted.size(), at.getName());
        indicator.setText2(step);
        onScreen(() -> time.setText(EiDbBundle.message("codeflow.fix.time.ai", seconds((System.currentTimeMillis() - began) / MILLIS)) + " · " + step
            + (tables.names().isEmpty() ? "" : " · DB: " + String.join(", ", tables.names()))));
        if (f.shown().length() > NewFile.MAX_FILE) {
          states.add(new EditState(EiDbBundle.message("codeflow.new.state.long"), true));
          done.add(new FixReview.Answer(at, f.path(), f.text(), f.text(), states.get(i)));
          continue;
        }
        FixRank.Prompt p = FixFile.prompt(text, from, known, sorted, before, f);
        String answer = AiIde.answer(project, indicator, p.system(), p.user());
        ProgressManager.checkCanceled();
        // 엔진이 꺼졌거나 실패했다(까닭은 알림에 있다). 나머지도 물을 수 없다.
        if (answer == null) return false;
        AiEdits.Result e = f.apply(answer);
        List<String> soFar = new ArrayList<>();
        for (FixReview.Answer d : done) soFar.add(d.after());
        List<String> unused = f.callsUtils(sorted) ? FixFile.unused(text, known, with(soFar, e.text())) : List.of();
        List<String> invented = invented(f, e.text(), known, soFar);
        List<String> strange = strange(f, e.text(), tables);
        if (!unused.isEmpty() || !invented.isEmpty() || !strange.isEmpty()) {
          String second = AiIde.answer(project, indicator, List.of(AiChat.Message.system(p.system()), AiChat.Message.user(p.user()), AiChat.Message.assistant(answer), AiChat.Message.user(FixFile.again(unused, invented, strange))));
          ProgressManager.checkCanceled();
          AiEdits.Result better = second == null ? e : f.apply(e, second);
          // 더 나아졌을 때만 바꾼다. 아니면 첫 답을 두고 상태 칸에 알린다.
          if (better.applied() > 0 && better.failed().size() <= e.failed().size() && f.stillMissing(better.text()).size() <= f.stillMissing(e.text()).size()
              && (unused.isEmpty() ? 0 : FixFile.unused(text, known, with(soFar, better.text())).size()) + invented(f, better.text(), known, soFar).size() + strange(f, better.text(), tables).size()
                 < unused.size() + invented.size() + strange.size()) {
            answer = second;
            e = better;
          }
        }
        EditState state = EditState.of(at.getName(), f.text(), e, EditState.errorLine(project, at, e.text()), tables, f.stillMissing(e.text()));
        if (e.applied() > 0) before.add(new NewFile(f.path(), answer));
        done.add(new FixReview.Answer(at, f.path(), f.text(), e.text(), state));
        states.add(state);
        List<String> texts = new ArrayList<>();
        for (FixReview.Answer d : done) texts.add(d.after());
        for (int k = 0; k < states.size(); k++) done.set(k, done.get(k).checked(project, states.get(k), texts));
      }
      // 요청에 적은 유틸을 아무 데서도 안 썼으면 마지막으로 고친 자바 파일에 알린다.
      List<String> now = new ArrayList<>();
      for (FixReview.Answer d : done) now.add(d.after());
      List<String> utils = FixFile.unused(text, known, now);
      for (int k = done.size() - 1; k >= 0; k--) {
        FixReview.Answer d = done.get(k);
        if (!d.path().endsWith(".java") || d.after().equals(d.before())) continue;
        done.set(k, new FixReview.Answer(d.file(), d.path(), d.before(), d.after(), d.state().unused(utils)));
        break;
      }
      return true;
    }, ok -> review(done, began), () -> review(done, began));
  }

  private static List<String> with(List<String> texts, String one) {
    List<String> out = new ArrayList<>(texts);
    out.add(one);
    return out;
  }

  /** 고친 글이 부르는, 요청에 적은 클래스에 없는 메서드들. 다른 클래스의 것은 뒤 파일이 만들 수 있어 여기서 묻지 않는다. */
  private List<String> invented(FixFile f, String after, String known, List<String> before) {
    if (!f.path().endsWith(".java") || after.equals(f.text())) return List.of();
    Set<String> listed = FixFile.listed(known);
    List<String> out = new ArrayList<>();
    for (RealMethods.Invented i : RealMethods.inFile(project, f.text(), after, with(before, after))) if (!Collections.disjoint(i.owners(), listed)) out.add(i.call());
    return out;
  }

  /** 고친 쿼리가 새로 쓴, DB 에 없는 칼럼들. 요청에 적은 이름은 새로 만들 칼럼일 수 있어 묻지 않는다. */
  private static List<String> strange(FixFile f, String after, NewTables tables) {
    if (!f.path().endsWith(".xml")) return List.of();
    List<String> out = new ArrayList<>(MapperSqlScan.missing(f.text(), after, tables.columns()));
    out.removeIf(c -> tables.unknown().contains(c.substring(c.indexOf('.') + 1)));
    return out;
  }

  private static String mapper(FixSpot s) { return "<mapper>" + s.source() + "</mapper>"; }

  /** 찾은 쿼리들. 고칠 내용에는 테이블 없이 칼럼만 적는 일이 많아, 찾은 쿼리의 테이블과 견준다. 쿼리가 없으면 null. */
  private @Nullable List<String> queries() {
    List<String> out = new ArrayList<>();
    if (places.ranked != null) for (FixTrace.Place p : places.ranked.places()) if (p.spot().name().contains(".xml · ")) out.add(mapper(p.spot()));
    return out.isEmpty() ? null : out;
  }

  private void review(List<FixReview.Answer> done, long began) {
    editing(false);
    aiSeconds = (System.currentTimeMillis() - began) / MILLIS;
    showTime(places.ranked != null && places.ranked.cut());
    List<FixReview.Edited> rows = new ArrayList<>();
    for (FixReview.Answer a : done) rows.add(new FixReview.Edited(a));
    if (!rows.isEmpty()) new FixReview(project, rows, () -> find(null)).show();
  }

  private void editing(boolean now) {
    editButton.setEnabled(!now);
    spec.button.setEnabled(!now);
  }

  private void onScreen(Runnable run) { ApplicationManager.getApplication().invokeLater(run, x -> project.isDisposed()); }

  private static @Nullable VirtualFile file(Navigatable nav) {
    return nav instanceof OpenFileDescriptor d ? d.getFile() : nav instanceof CodeFlow.PsiNav p ? p.file() : null;
  }

  /** 프로젝트 폴더 아래면 그 아래 경로. */
  private String shownPath(VirtualFile f) {
    String base = project.getBasePath();
    return base != null && f.getPath().startsWith(base + "/") ? f.getPath().substring(base.length() + 1) : f.getPath();
  }

  /** 쓸 목록이 없거나, 찾은 뒤 고칠 내용이 바뀌었으면(체크 · 없는 필드가 앞의 것이다) 알리고 다시 찾는다. */
  private boolean stale() {
    Ranked r = ready();
    if (r == null) return true;
    if (r.request().equals(request.text())) return false;
    Notify.info(project, EiDbBundle.message("codeflow.fix.edit.again"));
    find(null);
    return true;
  }

  /** 보이는 목록. 목록이나 고칠 내용이 없으면 알리고 null. */
  private @Nullable Ranked ready() {
    Ranked r = places.ranked;
    if (traced == null || r == null || r.rows().isEmpty()) {
      Notify.warning(project, EiDbBundle.message("codeflow.fix.need.start"));
      return null;
    }
    if (request.text().isEmpty()) {
      Notify.warning(project, EiDbBundle.message("codeflow.fix.need.request"));
      request.focus();
      return null;
    }
    return r;
  }

  @Override
  public void dispose() {
    if (startMark != null) startMark.dispose();
  }

  // ---------------------------------------------------------------- 왼쪽 API

  private final class LinkModel extends AbstractTableModel {
    private List<Link> rows = List.of();
    private final Set<Link> on = new LinkedHashSet<>();

    void set(List<Link> links) {
      rows = links;
      on.clear();
      fireTableDataChanged();
    }

    List<Link> checked() {
      List<Link> out = new ArrayList<>();
      for (Link l : rows) if (on.contains(l)) out.add(l);
      return out;
    }

    Set<String> checkedKeys() {
      Set<String> out = new HashSet<>();
      for (Link l : on) out.add(l.api().key());
      return out;
    }

    void check(Set<String> keys) {
      for (Link l : rows) if (l.api() != null && keys.contains(l.api().key())) on.add(l);
      fireTableDataChanged();
    }

    /** 처음 체크: 버튼 · 함수에서 시작했으면 그것이 부르는 것 모두, 파일 전체면 고칠 내용과 가까운 FIRST_CHECKED 개, 할 일이 여럿이면 할 일마다 가장 가까운 것도. */
    void firstChecks(Traced t, String text) {
      on.clear();
      List<Link> sure = new ArrayList<>();
      for (Link l : rows) if (l.api() != null && l.many() == 1) sure.add(l);
      if (t.whole() && (sure.size() > FIRST_CHECKED || !t.own().isEmpty() && !sure.isEmpty())) {
        List<FixSpot> spots = new ArrayList<>();
        for (Link l : sure) {
          StringBuilder b = new StringBuilder();
          for (FixTrace.Place p : t.screensOf().getOrDefault(l, List.of())) b.append(p.spot().name()).append(' ').append(p.spot().about()).append('\n');
          spots.add(new FixSpot(FixSpot.Kind.CONTROLLER, l.api().where(), b + " " + l.api().url(), FixSpot.Side.NONE, null, "", 0));
        }
        for (Link l : sure) if (t.own().contains(l.api().key())) on.add(l);
        List<FixTasks.Task> tasks = FixTasks.split(text);
        for (FixTasks.Task task : tasks) {
          FixRank.Row best = FixRank.rank(task.text(), spots, List.of()).get(0);
          if (tasks.size() > 1 && best.score() > 0) on.add(sure.get(best.spot()));
        }
        if (t.own().isEmpty()) {
          List<FixRank.Row> ranked = FixRank.rank(text, spots, List.of());
          for (int i = 0; i < ranked.size() && on.size() < FIRST_CHECKED; i++) on.add(sure.get(ranked.get(i).spot()));
        }
      }
      else on.addAll(sure);
      fireTableDataChanged();
    }

    void toggle(int[] picked) {
      boolean changed = false;
      for (int row : picked) {
        if (!isCellEditable(row, CHECK)) continue;
        Link l = rows.get(row);
        if (!on.remove(l)) on.add(l);
        fireTableCellUpdated(row, CHECK);
        changed = true;
      }
      if (changed && traced != null) {
        linksTouched = true;
        collect(traced, 0, null);
      }
    }

    @Override public int getRowCount() { return rows.size(); }
    @Override public int getColumnCount() { return 2; }
    @Override public String getColumnName(int column) { return ""; }
    @Override public Class<?> getColumnClass(int column) { return column == CHECK ? Boolean.class : Link.class; }
    @Override public boolean isCellEditable(int row, int column) { return column == CHECK && rows.get(row).api() != null; }
    @Override public Object getValueAt(int row, int column) { return column == CHECK ? on.contains(rows.get(row)) : rows.get(row); }
    @Override public void setValueAt(Object value, int row, int column) { toggle(new int[]{row}); }
  }

  private static final class LinkRenderer extends ColoredTableCellRenderer {
    @Override
    protected void customizeCellRenderer(@NotNull JTable table, @Nullable Object value, boolean selected, boolean hasFocus, int row, int column) {
      setBorder(null);
      if (!(value instanceof Link l)) return;
      CodeFlow.Api a = l.api();
      if (a == null) {
        List<String> urls = new ArrayList<>();
        for (String u : l.call().urls()) urls.add(UrlMatch.display(u));
        append((l.call().http().isEmpty() ? "" : l.call().http() + " ") + String.join(" | ", urls), SimpleTextAttributes.GRAYED_ATTRIBUTES);
        append("  " + EiDbBundle.message("codeflow.fix.no.controller"), SimpleTextAttributes.GRAYED_ATTRIBUTES);
      }
      else {
        append(a.label());
        append("  " + a.where(), SimpleTextAttributes.GRAYED_ATTRIBUTES);
        if (l.many() > 1) append("  " + EiDbBundle.message("codeflow.fix.many", l.many()), SimpleTextAttributes.GRAYED_ATTRIBUTES);
      }
      setToolTipText(getCharSequence(false).toString());
    }
  }

  // ---------------------------------------------------------------- 오른쪽 고칠 곳

  private static final class PlaceModel extends AbstractTableModel {
    private @Nullable Ranked ranked;
    /** 보이는 차례(ranked.rows 의 자리). AI 가 고르면 고른 것이 앞으로 온다. */
    private final List<Integer> order = new ArrayList<>();
    private final Set<Integer> on = new HashSet<>();
    /** AI 가 고른 것(고칠 차례)과 무엇을 고칠지. */
    private final Map<Integer, String> whys = new LinkedHashMap<>();
    /** 고른 할 일의 자리. 전체면 -1. */
    private int task = -1;

    void set(@Nullable Ranked r) {
      ranked = r;
      on.clear();
      whys.clear();
      for (int i = 0; r != null && i < r.rows().size(); i++) if (r.rows().get(i).lacks()) on.add(i);
      view(-1);
    }

    /** 할 일 하나의 차례로(전체면 -1) 보인다. 체크는 그대로다. */
    void view(int one) {
      task = ranked != null && one >= 0 && one < ranked.byTask().size() ? one : -1;
      Set<Integer> next = new LinkedHashSet<>();
      if (task < 0) next.addAll(whys.keySet());
      else for (FixRank.Row r : ranked.byTask().get(task)) next.add(rowOf(r.spot()));
      for (int i = 0; ranked != null && i < ranked.rows().size(); i++) next.add(i);
      order.clear();
      order.addAll(next);
      fireTableDataChanged();
    }

    private int rowOf(int spot) {
      for (int i = 0; i < ranked.rows().size(); i++) if (ranked.rows().get(i).spot() == spot) return i;
      throw new IllegalStateException("고칠 곳 " + spot);
    }

    void picked(List<FixRank.Pick> picks) {
      on.clear();
      whys.clear();
      for (FixRank.Pick p : picks) {
        on.add(p.number() - 1);
        whys.put(p.number() - 1, p.why());
      }
      view(task);
    }

    FixTrace.Place place(int row) { return ranked.places().get(ranked.rows().get(order.get(row)).spot()); }

    /** 체크한 것 모두. 할 일 하나만 보고 있어도 전체 차례로 준다. */
    void checked(Collection<FixSpot> spots, Collection<String> why) {
      Set<Integer> all = new LinkedHashSet<>(whys.keySet());
      for (int i = 0; i < ranked.rows().size(); i++) all.add(i);
      for (int i : all) {
        if (!on.contains(i)) continue;
        spots.add(ranked.places().get(ranked.rows().get(i).spot()).spot());
        why.add(whys.getOrDefault(i, ""));
      }
    }

    /** 체크한 것들과 AI 에게 줄 것(고칠 까닭 · 없는 필드). */
    Map<FixTrace.Place, FixFile.Point> points() {
      Map<FixTrace.Place, FixFile.Point> out = new LinkedHashMap<>();
      for (int i = 0; i < ranked.rows().size(); i++) {
        if (!on.contains(i)) continue;
        FixTrace.Place p = ranked.places().get(ranked.rows().get(i).spot());
        out.put(p, new FixFile.Point(p.spot(), whys.getOrDefault(i, ""), ranked.rows().get(i).missing(), ranked.rows().get(i).conditions()));
      }
      return out;
    }

    void toggle(int[] picked) {
      for (int row : picked) {
        int i = order.get(row);
        if (!on.remove(i)) on.add(i);
        fireTableCellUpdated(row, CHECK);
      }
    }

    @Override public int getRowCount() { return order.size(); }
    @Override public int getColumnCount() { return WEIGHTS.length; }
    @Override public Class<?> getColumnClass(int column) { return column == CHECK ? Boolean.class : Object.class; }
    @Override public boolean isCellEditable(int row, int column) { return column == CHECK; }
    @Override public void setValueAt(Object value, int row, int column) { toggle(new int[]{row}); }

    @Override
    public String getColumnName(int column) {
      return switch (column) {
        case NUMBER -> EiDbBundle.message("codeflow.fix.column.number");
        case PLACE -> EiDbBundle.message("codeflow.fix.column.place");
        case KIND -> EiDbBundle.message("codeflow.fix.column.kind");
        case FIELD -> EiDbBundle.message("codeflow.fix.column.field");
        case ABOUT -> EiDbBundle.message("codeflow.fix.column.about");
        default -> "";
      };
    }

    @Override
    public Object getValueAt(int row, int column) {
      int i = order.get(row);
      FixSpot s = place(row).spot();
      return switch (column) {
        case CHECK -> on.contains(i);
        case NUMBER -> row + 1;
        case PLACE -> s.name();
        case KIND -> kind(s.kind());
        case FIELD -> field(i);
        default -> whys.getOrDefault(i, "").isEmpty() ? s.about() : whys.get(i);
      };
    }

    boolean missing(int row) { return shown(order.get(row)).lacks(); }

    /** 고른 할 일에서 본 줄(전체면 합친 줄). */
    private FixRank.Row shown(int i) {
      FixRank.Row r = ranked.rows().get(i);
      if (task >= 0) for (FixRank.Row one : ranked.byTask().get(task)) if (one.spot() == r.spot()) return one;
      return r;
    }

    private String field(int i) {
      FixRank.Row r = shown(i);
      List<String> out = new ArrayList<>();
      if (!r.missing().isEmpty()) out.add(EiDbBundle.message("codeflow.fix.missing", String.join(", ", r.missing())));
      if (!r.conditions().isEmpty()) out.add(EiDbBundle.message("codeflow.fix.condition", String.join(", ", r.conditions())));
      if (!r.present().isEmpty()) out.add(EiDbBundle.message("codeflow.fix.present", String.join(", ", r.present())));
      List<String> of = new ArrayList<>();
      for (int t = 0; task < 0 && ranked.byTask().size() > 1 && t < ranked.byTask().size(); t++) {
        for (FixRank.Row one : ranked.byTask().get(t)) if (one.spot() == r.spot() && one.lacks()) of.add(String.valueOf(t + 1));
      }
      if (!of.isEmpty()) out.add(EiDbBundle.message("codeflow.fix.of.tasks", String.join(", ", of)));
      return String.join(" · ", out);
    }
  }

  static String kind(FixSpot.Kind k) {
    return EiDbBundle.message(switch (k) {
      case SCREEN -> "codeflow.fix.kind.screen";
      case SCRIPT -> "codeflow.fix.kind.script";
      case CONTROLLER -> "codeflow.kind.controller";
      case SERVICE -> "codeflow.kind.service";
      case METHOD -> "codeflow.kind.method";
      case MAPPER -> "codeflow.kind.mapper";
      case SELECT -> "codeflow.kind.select";
      case INSERT -> "codeflow.kind.insert";
      case UPDATE -> "codeflow.kind.update";
      case DELETE -> "codeflow.kind.delete";
      case REPOSITORY -> "codeflow.fix.kind.repository";
      case DTO -> "codeflow.fix.kind.dto";
      case REMOTE -> "codeflow.fix.kind.remote";
    });
  }

  private static Icon icon(FixSpot.Kind k) {
    return switch (k) {
      case SCREEN -> AllIcons.FileTypes.Html;
      case SCRIPT -> AllIcons.Nodes.Function;
      case MAPPER, REPOSITORY -> AllIcons.Nodes.Interface;
      case SELECT, INSERT, UPDATE, DELETE -> AllIcons.FileTypes.Xml;
      case DTO -> AllIcons.Nodes.Class;
      case REMOTE -> AllIcons.Nodes.PpWeb;
      default -> AllIcons.Nodes.Method;
    };
  }

  private final class PlaceRenderer extends ColoredTableCellRenderer {
    @Override
    protected void customizeCellRenderer(@NotNull JTable table, @Nullable Object value, boolean selected, boolean hasFocus, int row, int column) {
      setBorder(null);
      if (value == null) return;
      if (column == PLACE) setIcon(icon(places.place(row).spot().kind()));
      append(value.toString(), column == FIELD && places.missing(row) ? SimpleTextAttributes.ERROR_ATTRIBUTES
          : column == KIND || column == NUMBER ? SimpleTextAttributes.GRAYED_ATTRIBUTES : SimpleTextAttributes.REGULAR_ATTRIBUTES);
      setToolTipText(value.toString().isEmpty() ? null : value.toString());
    }
  }
}
