package ei.db.mybatis;

import com.intellij.icons.AllIcons;
import com.intellij.lang.java.JavaLanguage;
import com.intellij.openapi.Disposable;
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
import com.intellij.psi.PsiMethod;
import com.intellij.psi.util.PsiModificationTracker;
import com.intellij.ui.ColoredTableCellRenderer;
import com.intellij.ui.DoubleClickListener;
import com.intellij.ui.OnePixelSplitter;
import com.intellij.ui.SimpleTextAttributes;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBTextField;
import com.intellij.ui.components.panels.HorizontalLayout;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBUI;
import ei.db.EiDbBundle;
import ei.db.Notify;
import ei.db.ai.ide.AiAvailability;
import ei.db.ai.ide.AiChatWindow;
import ei.db.ai.ide.AiIde;
import ei.db.front.FixRank;
import ei.db.front.FixSpot;
import ei.db.front.FrontFlow;
import ei.db.front.FrontSpots;
import ei.db.front.UrlMatch;
import ei.db.gen.Ui;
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
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntConsumer;

/**
 * 코드 흐름 창의 「고칠 곳 찾기」 탭: 화면의 버튼 · 함수가 부르는 API(왼쪽)와, 체크한 API 의 화면 · DTO · 서비스 · 매퍼 · 쿼리 가운데
 * 고칠 수 있는 곳들(오른쪽, 고칠 내용과 가까운 차례). AI 는 오른쪽 번호 가운데에서만 고르고, 마지막 체크는 사용자가 정한다.
 */
final class FixTab extends JPanel implements Disposable {
  private static final String SPLIT_KEY = "ei.db.codeflow.fix.split";
  private static final float SPLIT_PROPORTION = 0.3f;
  private static final String COLUMNS_KEY = "codeflow.fix";
  /** 버튼이 아니라 화면 파일 전체에서 시작했을 때 처음에 체크하는 API 수. */
  private static final int FIRST_CHECKED = 3;
  private static final int BUTTON_GAP = 8;
  private static final double MILLIS = 1000;
  private static final int CHECK = 0;
  private static final int NUMBER = 1;
  private static final int PLACE = 2;
  private static final int KIND = 3;
  private static final int FIELD = 4;
  private static final int ABOUT = 5;
  /** 번호 칸의 폭을 재는 글(머리 글의 안쪽 여백까지 들어가는 길이). */
  private static final String NUMBER_SAMPLE = "0000000";
  private static final int[] WEIGHTS = {0, 0, 42, 9, 15, 34};
  private static final int WEIGHT_UNIT = 10;

  /** 왼쪽 한 줄: 화면의 호출 하나와 그 컨트롤러 후보 하나. api 가 null 이면 맞는 컨트롤러가 없다. many 는 후보 수. */
  private record Link(FrontFlow.Call call, @Nullable CodeFlow.Api api, int many) {}

  /** 화면에서 찾은 것 한 벌. places 는 API 마다 모은 서버 쪽 곳들(체크할 때 채운다). */
  private record Traced(String start, boolean whole, List<Link> links, List<FixTrace.Place> screens,
                        Map<Link, List<FixTrace.Place>> screensOf, Map<String, Set<String>> labels, Map<String, FixTrace.Result> places, boolean cut) {}

  /** 오른쪽 목록 한 벌. */
  private record Ranked(String request, List<FixTrace.Place> places, List<FixRank.Row> rows, List<String> fields, boolean cut) {}

  private final Project project;
  private final CodeFlowView.Runner finder;
  private final JBLabel start = new JBLabel(" ");
  private final JBLabel time = new JBLabel(" ");
  private final JBTextField request = new JBTextField();
  private final LinkModel links = new LinkModel();
  private final PlaceModel places = new PlaceModel();
  private final JBTable linkTable = new JBTable(links);
  private final JBTable placeTable = new JBTable(places);
  private final List<JButton> aiButtons = List.of(ai("codeflow.fix.ai", this::pickWithAi), ai("codeflow.fix.chat", this::sendToChat));

  private @Nullable VirtualFile startFile;
  private int startOffset;
  /** 시작한 자리. 위쪽 글을 고쳐도 같은 자리를 가리킨다. */
  private @Nullable RangeMarker startMark;
  private @Nullable Traced traced;
  /** 사용자가 왼쪽 체크를 바꿨으면 다시 찾을 때 처음 체크로 돌리지 않는다. */
  private boolean linksTouched;
  private double findSeconds;
  private double aiSeconds;
  /** 컨트롤러 URL 들과 그것을 읽을 때의 자바 수정 표시. */
  private volatile List<CodeFlow.Api> apis = List.of();
  private volatile long apisStamp = -1;

  FixTab(Project project) {
    super(new BorderLayout());
    this.project = project;
    finder = new CodeFlowView.Runner(project);
    Disposer.register(this, finder);

    request.getEmptyText().setText(EiDbBundle.message("codeflow.fix.request.hint"));
    request.addActionListener(e -> find(null));
    JPanel buttons = new JPanel(new HorizontalLayout(JBUI.scale(BUTTON_GAP)));
    buttons.add(CodeFlowView.button(EiDbBundle.message("codeflow.fix.find"), () -> find(null)));
    for (JButton b : aiButtons) buttons.add(b);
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

    linkTable.setTableHeader(null);
    linkTable.getEmptyText().setText(EiDbBundle.message("codeflow.fix.apis.empty"));
    placeTable.getEmptyText().setText(EiDbBundle.message("codeflow.fix.empty"));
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
    split.setFirstComponent(CodeFlowView.scroll(linkTable));
    split.setSecondComponent(CodeFlowView.scroll(placeTable));
    add(split, BorderLayout.CENTER);
  }

  /** 창을 만든 뒤에 엔진을 확인하기도 해 찾을 때마다 다시 본다. */
  private void showAiButtons() { for (JButton b : aiButtons) b.setVisible(AiAvailability.usable()); }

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
    Document doc = FileDocumentManager.getInstance().getDocument(file);
    startMark = doc == null || offset > doc.getTextLength() ? null : doc.createRangeMarker(offset, offset);
    start.setText(file.getName());
    linksTouched = false;
    links.set(List.of());
    find(null);
    request.requestFocusInWindow();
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
    places.set(null);
    findSeconds = 0;
    aiSeconds = 0;
    showTime(false);
    linkTable.getEmptyText().setText(EiDbBundle.message("codeflow.searching"));
    placeTable.getEmptyText().setText(EiDbBundle.message("codeflow.searching"));
    long began = System.currentTimeMillis();
    finder.start(EiDbBundle.message("codeflow.progress"), "화면에서 부르는 API", indicator -> trace(indicator, file, offset), t -> {
      double seconds = (System.currentTimeMillis() - began) / MILLIS;
      if (t == null) {
        links.set(List.of());
        stopped("codeflow.gone");
        return;
      }
      traced = t;
      start.setText(t.start());
      start.setToolTipText(t.start());
      linkTable.getEmptyText().setText(EiDbBundle.message("codeflow.fix.apis.none"));
      links.set(t.links());
      if (keep == null) links.firstChecks(t, request.getText());
      else links.check(keep);
      collect(t, seconds, then);
    }, () -> stopped("codeflow.stopped"));
  }

  private void stopped(String key) {
    linkTable.getEmptyText().setText(EiDbBundle.message(key));
    placeTable.getEmptyText().setText(EiDbBundle.message(key));
  }

  private @Nullable Traced trace(ProgressIndicator indicator, VirtualFile file, int offset) {
    indicator.setText(EiDbBundle.message("codeflow.fix.step.screen"));
    FrontSource source = FrontSource.read(project);
    String path = file.getPath();
    if (source.front(path) == null) return null;
    List<CodeFlow.Api> all = apis();
    List<UrlMatch.Endpoint> endpoints = new ArrayList<>();
    for (CodeFlow.Api a : all) endpoints.add(new UrlMatch.Endpoint(a.http(), a.url()));

    FrontFlow flow = source.flow();
    FrontFlow.Found found = flow.from(path, offset);
    if (found == null) return null;
    List<Link> out = new ArrayList<>();
    Set<String> seen = new HashSet<>();
    for (FrontFlow.Call c : found.calls()) {
      FrontFlow.Match m = flow.match(c, endpoints);
      if (m.hits().isEmpty()) {
        if (c.sure() && !c.urls().isEmpty() && seen.add(c.http() + c.urls())) out.add(new Link(c, null, 0));
        continue;
      }
      // 주소가 조건에 따라 갈리는 호출은 후보가 여럿이어도 모두 실제로 부르는 것이다.
      int many = m.decided() ? 1 : m.hits().size();
      for (UrlMatch.Hit h : m.hits()) {
        CodeFlow.Api a = all.get(h.index());
        if (seen.add(a.key())) out.add(new Link(c, a, many));
      }
    }
    Map<String, Set<String>> labels = new LinkedHashMap<>();
    Map<String, FixTrace.Place> screens = new LinkedHashMap<>();
    List<FrontFlow.Call> calls = new ArrayList<>();
    for (Link l : out) calls.add(l.call());
    for (FrontSpots.Spot s : FrontSpots.of(flow, path, calls, labels)) {
      String key = s.path() + ":" + s.offset();
      CodeFlow.Front f = source.front(s.path());
      if (f != null) screens.put(key, new FixTrace.Place(key, s.spot(), new OpenFileDescriptor(project, f.file(), s.offset())));
    }
    // 거쳐 간 함수는 체크한 API 의 것만 보인다.
    Map<Link, List<FixTrace.Place>> of = new HashMap<>();
    for (Link l : out) {
      List<FixTrace.Place> mine = new ArrayList<>();
      for (FrontFlow.Site s : l.call().trail()) {
        FixTrace.Place p = screens.get(s.path() + ":" + s.offset());
        if (p != null && !mine.contains(p)) mine.add(p);
      }
      of.put(l, mine);
    }
    List<FixTrace.Place> files = new ArrayList<>();
    for (FixTrace.Place p : screens.values()) if (p.spot().kind() == FixSpot.Kind.SCREEN) files.add(p);
    String name = found.whole() ? EiDbBundle.message("codeflow.fix.whole", found.name()) : file.getName() + " · " + found.name();
    return new Traced(name, found.whole(), out, files, of, labels, new ConcurrentHashMap<>(), found.cut());
  }

  /** 컨트롤러 URL 들. 자바 소스가 그대로면 앞에 읽은 것을 쓴다. */
  private List<CodeFlow.Api> apis() {
    long now = PsiModificationTracker.getInstance(project).forLanguage(JavaLanguage.INSTANCE).getModificationCount();
    if (apisStamp == now) return apis;
    List<CodeFlow.Api> read = CodeFlow.read(project, () -> CodeFlow.apis(project));
    apis = read;
    apisStamp = now;
    return read;
  }

  /** 체크한 API 들의 서버 쪽을 모으고(앞에 모은 것은 다시 쓴다) 줄 세워 오른쪽에 보인다. before 는 화면을 읽는 데 이미 걸린 시간(초). */
  private void collect(Traced t, double before, @Nullable Runnable then) {
    List<Link> checked = links.checked();
    String text = request.getText().trim();
    places.set(null);
    aiSeconds = 0;
    placeTable.getEmptyText().setText(EiDbBundle.message("codeflow.searching"));
    long began = System.currentTimeMillis();
    finder.start(EiDbBundle.message("codeflow.progress"), "고칠 곳", indicator -> rank(indicator, t, checked, text), r -> {
      findSeconds = before + (System.currentTimeMillis() - began) / MILLIS;
      placeTable.getEmptyText().setText(EiDbBundle.message("codeflow.fix.places.none"));
      places.set(r);
      showTime(r.cut());
      if (then != null) then.run();
    }, () -> placeTable.getEmptyText().setText(EiDbBundle.message("codeflow.stopped")));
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
      FixTrace.Result r = t.places().get(l.api().key());
      if (r == null) {
        r = CodeFlow.read(project, () -> {
          PsiMethod m = l.api().method().getElement();
          return m == null ? new FixTrace.Result(List.of(), Map.of(), false) : FixTrace.of(project, m);
        });
        t.places().put(l.api().key(), r);
      }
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
    List<String> fields = FixRank.fields(text, labels, known);
    return new Ranked(text, list, FixRank.rank(text, spots, fields), fields, cut);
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
    Ranked r = ready();
    if (r == null) return;
    // 고칠 내용을 바꾸고 바로 눌렀으면 그 글로 다시 줄 세운 뒤에 묻는다.
    if (!r.request().equals(request.getText().trim())) {
      find(this::pickWithAi);
      return;
    }
    List<FixSpot> spots = new ArrayList<>();
    for (FixTrace.Place p : r.places()) spots.add(p.spot());
    FixRank.Prompt p = FixRank.prompt(r.request(), traced == null ? "" : traced.start(), spots, r.rows(), r.fields());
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
    if (ready() == null) return;
    List<FixSpot> spots = new ArrayList<>();
    List<String> whys = new ArrayList<>();
    places.checked(spots, whys);
    if (spots.isEmpty()) {
      Notify.warning(project, EiDbBundle.message("codeflow.fix.need.checked"));
      return;
    }
    String text = request.getText().trim();
    AiChatWindow.send(project, EiDbBundle.message("codeflow.fix.chat.shown", spots.size(), text), FixRank.FIX_QUESTION,
        FixRank.chat(text, traced == null ? "" : traced.start(), spots, whys), false);
  }

  /** 보이는 목록. 목록이나 고칠 내용이 없으면 알리고 null. */
  private @Nullable Ranked ready() {
    Ranked r = places.ranked;
    if (traced == null || r == null || r.rows().isEmpty()) {
      Notify.warning(project, EiDbBundle.message("codeflow.fix.need.start"));
      return null;
    }
    if (request.getText().isBlank()) {
      Notify.warning(project, EiDbBundle.message("codeflow.fix.need.request"));
      request.requestFocusInWindow();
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

    /** 처음 체크: 버튼 · 함수에서 시작했으면 하나로 정해진 것 모두, 파일 전체면 고칠 내용과 가까운 FIRST_CHECKED 개. */
    void firstChecks(Traced t, String text) {
      on.clear();
      List<Link> sure = new ArrayList<>();
      for (Link l : rows) if (l.api() != null && l.many() == 1) sure.add(l);
      if (t.whole() && sure.size() > FIRST_CHECKED) {
        List<FixSpot> spots = new ArrayList<>();
        for (Link l : sure) {
          StringBuilder b = new StringBuilder();
          for (FixTrace.Place p : t.screensOf().getOrDefault(l, List.of())) b.append(p.spot().name()).append(' ').append(p.spot().about()).append('\n');
          spots.add(new FixSpot(FixSpot.Kind.CONTROLLER, l.api().where(), b + " " + l.api().url(), FixSpot.Side.NONE, null, "", 0));
        }
        List<FixRank.Row> ranked = FixRank.rank(text, spots, List.of());
        for (int i = 0; i < FIRST_CHECKED; i++) on.add(sure.get(ranked.get(i).spot()));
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
    private final Map<Integer, String> whys = new HashMap<>();

    void set(@Nullable Ranked r) {
      ranked = r;
      order.clear();
      on.clear();
      whys.clear();
      for (int i = 0; r != null && i < r.rows().size(); i++) {
        order.add(i);
        if (!r.rows().get(i).missing().isEmpty()) on.add(i);
      }
      fireTableDataChanged();
    }

    void picked(List<FixRank.Pick> picks) {
      List<Integer> first = new ArrayList<>();
      on.clear();
      whys.clear();
      for (FixRank.Pick p : picks) {
        int row = p.number() - 1;
        first.add(row);
        on.add(row);
        whys.put(row, p.why());
      }
      List<Integer> rest = new ArrayList<>();
      for (int i = 0; i < order.size(); i++) if (!on.contains(i)) rest.add(i);
      order.clear();
      order.addAll(first);
      order.addAll(rest);
      fireTableDataChanged();
    }

    FixTrace.Place place(int row) { return ranked.places().get(ranked.rows().get(order.get(row)).spot()); }

    void checked(Collection<FixSpot> spots, Collection<String> why) {
      for (int row = 0; row < order.size(); row++) {
        if (!on.contains(order.get(row))) continue;
        spots.add(place(row).spot());
        why.add(whys.getOrDefault(order.get(row), ""));
      }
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
        case FIELD -> field(ranked.rows().get(i));
        default -> whys.getOrDefault(i, "").isEmpty() ? s.about() : whys.get(i);
      };
    }

    boolean missing(int row) { return !ranked.rows().get(order.get(row)).missing().isEmpty(); }

    private static String field(FixRank.Row r) {
      List<String> out = new ArrayList<>();
      if (!r.missing().isEmpty()) out.add(EiDbBundle.message("codeflow.fix.missing", String.join(", ", r.missing())));
      if (!r.present().isEmpty()) out.add(EiDbBundle.message("codeflow.fix.present", String.join(", ", r.present())));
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
