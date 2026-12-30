package ei.db.mybatis;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ProjectFileIndex;
import com.intellij.openapi.util.Computable;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.util.concurrency.AppExecutorUtil;
import com.intellij.util.diff.Diff;
import com.intellij.util.diff.FilesTooBigForDiffException;
import ei.db.DbConfig;
import ei.db.DbKind;
import ei.db.EiDbBundle;
import ei.db.ai.AiChat;
import ei.db.ai.AiLinks;
import ei.db.ai.AiMarkdown;
import ei.db.ai.AiParts;
import ei.db.ai.AiNames;
import ei.db.ai.AiSource;
import ei.db.ai.AiSql;
import ei.db.ai.ide.AiSourceService;
import ei.db.ai.ide.RealMethods;
import ei.db.front.AiEdits;
import ei.db.front.JavacErrors;
import ei.db.front.NewFile;
import ei.db.front.FrontLinks;
import ei.db.front.Hunks;
import ei.db.front.Plan;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BinaryOperator;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 「AI 대화」 의 계획 하나를 코드로 만든다: 단계마다 필요한 소스 · 메서드 · 테이블을 Moa 가 찾아 AI 에게 주고, 답을 임시 글에 넣고,
 * 끝나면 컴파일해 에러를 AI 에게 돌려준다. 소스는 사용자가 {@link #review} 창에서 적용할 때만 바뀐다. 커밋 · 명령 실행은 하지 않는다.
 * Step 의 값은 화면 스레드에서만 읽고 쓴다.
 */
public final class PlanRun {
  private static final Logger LOG = Logger.getInstance(PlanRun.class);

  public enum State { READY, WORKING, MADE, WARN, FAILED, APPLIED }

  /** 계획의 단계 하나와 지금 상태. */
  public static final class Step {
    /** 고칠 파일. 새 파일이거나 못 찾았으면 null. */
    public @Nullable VirtualFile file;
    public final String title;
    public String path;
    public boolean fresh;
    public String task;
    public String why;
    public boolean on = true;
    public State state = State.READY;
    public String note = "";
    /** AI 에게 보낸 소스들. */
    public final List<SourceShare.Sent> sent = new ArrayList<>();
    /** 사용자가 보내지 않기로 한 소스와 더 보내라고 한 소스(프로젝트 기준 경로). */
    public final Set<String> removed = new LinkedHashSet<>();
    public final Set<String> added = new LinkedHashSet<>();
    /** 계획을 세울 때 정한 새 파일의 절대 경로. 사용자가 path 를 바꿨으면 쓰지 않는다. */
    private @Nullable String at;
    /** 이 단계를 하기 전의 글들. 여기부터 다시 할 때 쓴다. */
    private @Nullable Map<String, Work> base;
    /** AI 가 답한 고친 묶음이나 새 파일 글. 뒤 단계에 보낸다. */
    private @Nullable NewFile answer;
    /** hunks 를 만든 글과 그 결과. */
    private @Nullable Work shown;
    private List<Hunks.Hunk> hunks = List.of();

    public Step(@Nullable VirtualFile file, String title, String path, boolean fresh, String task, String why) {
      this.title = title;
      this.file = file;
      this.path = path;
      this.fresh = fresh;
      this.task = task;
      this.why = why;
    }

    /** 실행할 수 있는가: 고칠 파일을 찾았거나 새 파일이다. */
    public boolean ready() { return !path.isBlank() && (fresh || file != null && file.isValid()); }
  }

  /** 엔진에 묻는다. 받는 동안 글자 수를 알린다. 멈췄으면 null. */
  public interface Chat {
    @Nullable String ask(List<AiChat.Message> messages, IntConsumer length) throws IOException, InterruptedException;
  }

  /** 고치는 중인 파일 하나. origin 은 이번 계획에서 처음 볼 때의 글(새 파일이면 null), before 는 지금 소스의 글, after 는 고친 글. sample 은 새 파일이 인코딩을 따를 파일. */
  record Work(String path, @Nullable VirtualFile file, VirtualFile sample, @Nullable String origin, String before, String after) {
    Work with(String text) { return new Work(path, file, sample, origin, before, text); }
    boolean changed() { return !before.equals(after); }
  }

  /** 한 번 실행할 때의 단계. 화면에서 뜬 것이라 실행하는 동안 바뀌지 않는다. */
  private record In(int index, @Nullable Step step, @Nullable VirtualFile file, String title, String path, boolean fresh, String task, String why, Set<String> removed, Set<String> added) {
    Plan.Step plan() { return new Plan.Step(title, path, fresh, task, why); }
  }

  /** 실행할 것들. last 면 이 뒤에 남은 단계가 없어 빌드해 본다. */
  public static final class Job {
    private final String request;
    private final List<In> steps = new ArrayList<>();
    /** 켜 두었지만 이번에는 하지 않는 뒤 단계들. */
    private final List<In> rest = new ArrayList<>();
    private final List<Plan.Step> all = new ArrayList<>();
    private final List<NewFile> before = new ArrayList<>();
    private final List<VirtualFile> near = new ArrayList<>();
    private final @Nullable DbConfig db;
    private String rules = "";
    private AiParts.Room room = AiParts.Room.BASE;
    private Map<String, Work> base = Map.of();
    private boolean last;
    private BooleanSupplier stop = () -> false;

    private Job(String request, @Nullable DbConfig db) {
      this.request = request;
      this.db = db;
    }
  }

  /** message 는 카드에 보일 결과 한 줄, bad 면 사용자가 볼 것이 있다. made 는 볼 변경이 있는가. */
  public record Outcome(String message, boolean bad, boolean made, boolean stopped) {}

  /** 빌드 에러를 AI 에게 돌려주는 횟수와, 한 번에 고치게 하는 파일 수. */
  private static final int FIX_ROUNDS = 3;
  private static final int FIX_FILES = 4;
  private static final int ERRORS_SHOWN = 8;
  /** 이보다 긴 자바 · 매퍼 XML 은 수정 내용에 나온 메서드 · 쿼리만 보낸다. */
  private static final int WHOLE = NewFile.MAX_FILE;
  /** 수정 내용에 이름이 나온 관련 소스를 미리 보내는 길이(글자)와 이름 수. 한 번에 보낼 글 길이 안에서. */
  private static final int RELATED = 60_000;
  private static final int MENTIONED = 8;
  /** 관련 소스의 머리글 · 패키지 줄이 쓰는 길이(글자). */
  private static final int HEADS = 2_000;
  /** 화면에 글자 수를 다시 적는 간격(글자). */
  private static final int TICK = 200;
  private static final long SOURCE_AGE = 10_000;
  /** 컴파일해 볼 수 없는 화면 파일. */
  private static final Pattern FRONT = Pattern.compile(".*\\.(?:vue|[jt]sx?|mjs|jspf?|html?)");
  private static final Pattern MENTION = Pattern.compile("(?<![\\w$./])(?:[\\w-]+/)*[A-Za-z_][\\w-]*\\.(?:java|xml|vue|[jt]sx?|jsp|sql)(?![\\w])|(?<![\\w$.])[A-Z][A-Za-z0-9_]*[a-z][A-Za-z0-9_]*(?:\\.[a-z]\\w*)?");
  private static final Pattern PACKAGE = Pattern.compile("(?m)^\\s*package\\s+[\\w.]+\\s*;");

  private final Project project;
  private final Runnable changed;
  public final List<Step> steps = new ArrayList<>();
  /** 지금까지 고친 글들(단계마다 바뀐다)과 살펴본 결과(실행이 끝날 때 바뀐다). 화면 스레드에서 바뀐다. */
  private Map<String, Work> works = new LinkedHashMap<>();
  private Map<String, EditState> states = new HashMap<>();
  /** 고친 파일마다 다른 파일 · DTO 와 맞지 않는 것들. 뒤 단계가 맞춰 고치면 없어지므로 states 와 따로 둔다. */
  private Map<String, List<String>> ties = new HashMap<>();
  private List<FixReview.Edited> rows = List.of();
  private @Nullable FixReview open;

  /** changed 는 단계의 상태가 바뀔 때마다 화면 스레드에서 부른다. */
  public PlanRun(Project project, Runnable changed) {
    this.project = project;
    this.changed = changed;
  }

  /** 계획의 파일을 실제 파일에 맞춘 단계들. 읽기 동작 안에서 부른다. missing 에는 못 찾은 파일마다 AI 에게 알릴 글을 더한다. */
  public static List<Step> resolve(Project project, Plan plan, @Nullable VirtualFile current, List<String> missing) {
    List<VirtualFile> near = new ArrayList<>();
    if (current != null) near.add(current);
    for (Plan.Step s : plan.steps()) {
      List<VirtualFile> f = new SourceFinder(project, Map.of(), near).files(s.path());
      if (f.size() == 1) near.add(f.get(0));
    }
    SourceFinder finder = new SourceFinder(project, Map.of(), near);
    List<Step> out = new ArrayList<>();
    for (Plan.Step s : plan.steps()) {
      List<VirtualFile> found = finder.files(s.path());
      boolean wrong = s.fresh() && !found.isEmpty() && s.path().contains("/") && !SourceFinder.path(project, found.get(0)).endsWith(s.path());
      if (found.size() == 1 && !wrong) out.add(new Step(found.get(0), s.title(), SourceFinder.path(project, found.get(0)), false, s.task(), s.why()));
      else if (s.fresh()) {
        String at = finder.newPath(s.path());
        Step step = new Step(null, s.title(), at == null ? s.path() : SourceFinder.path(project, at), true, s.task(), s.why());
        step.at = at;
        out.add(step);
      }
      else {
        out.add(new Step(null, s.title(), s.path(), false, s.task(), s.why()));
        if (found.isEmpty()) missing.add(finder.missing(s.path()));
        else {
          List<String> paths = new ArrayList<>();
          for (VirtualFile f : found) if (paths.size() < FIX_FILES) paths.add(SourceFinder.path(project, f));
          missing.add(s.path() + ": 같은 이름이 " + found.size() + "개다. 경로까지 적는다: " + String.join(", ", paths));
        }
      }
    }
    List<String> paths = new ArrayList<>();
    // 확인만 하는 단계는 고칠 것이 없다.
    if (out.stream().anyMatch(s -> !Plan.idle(s.task))) out.removeIf(s -> Plan.idle(s.task));
    for (Step s : out) {
      s.on = !Plan.idle(s.task);
      paths.add(s.path);
      if (s.file == null || !s.path.endsWith(".java")) continue;
      VirtualFile instead = finder.instead(s.file);
      if (instead != null) missing.add(s.path + ": 같이 고치는 파일들이 쓰는 것은 이 파일이 아니라 " + SourceFinder.path(project, instead) + " 이다. 그 파일로 바꾼다.");
      String text = MapperFiles.text(s.file);
      for (String n : Plan.added(s.task)) {
        if (Pattern.compile("[\\w>\\]]\\s+" + Pattern.quote(n) + "\\s*[;=(]").matcher(text).find()) missing.add(s.path + ": " + n + " 은(는) 이미 있다. 새로 넣지 말고 있는 것을 쓴다. 더 할 일이 없으면 이 단계를 뺀다.");
      }
    }
    List<String> twins = Plan.twins(paths);
    if (!twins.isEmpty()) missing.add("이름이 같은 파일을 여러 개 고친다고 했다: " + String.join(", ", twins) + ". 요청한 기능이 실제로 쓰는(import 하는) 것만 남긴다.");
    return out;
  }

  /** 지금 화면에 적힌 계획을 AI 에게 보일 글. 뺀 단계는 적지 않는다. */
  public String text() {
    List<Plan.Step> out = new ArrayList<>();
    for (Step s : steps) if (s.on) out.add(new Plan.Step(s.title, s.path, s.fresh, s.task, s.why));
    return new Plan(List.of(), out).text();
  }

  /** 바뀐 줄 묶음들. 너무 커서 견주지 못하면 빈 목록. */
  public static List<Hunks.Change> changes(String before, String after) {
    List<Hunks.Change> out = new ArrayList<>();
    try {
      for (Diff.Change c = Diff.buildChanges(before, after); c != null; c = c.link) out.add(new Hunks.Change(c.line0, c.line0 + c.deleted, c.line1, c.line1 + c.inserted));
    }
    catch (FilesTooBigForDiffException e) {
      return List.of();
    }
    return out;
  }

  /** 이 단계의 파일에서 바뀐 곳들. 아직 만들지 않았거나 바뀐 것이 없으면 빈 목록. 화면 스레드에서 부른다. */
  public List<Hunks.Hunk> hunks(Step s) {
    for (Work w : works.values()) {
      if (!w.changed() || !SourceFinder.path(project, w.path).equals(s.path)) continue;
      if (w == s.shown) return s.hunks;
      List<Hunks.Hunk> queries = AnswerWhole.statements(w.before, w.after);
      s.shown = w;
      s.hunks = queries == null || queries.isEmpty() ? Hunks.of(w.before, w.after, changes(w.before, w.after)) : queries;
      return s.hunks;
    }
    return List.of();
  }

  /** 고친 것이 하나라도 있다. */
  public boolean made() {
    for (Work w : works.values()) if (w.changed()) return true;
    return false;
  }

  public boolean applied() {
    for (Step s : steps) if (s.state == State.APPLIED) return true;
    return false;
  }

  /** from 부터 처음으로 할 단계의 자리. 없으면 -1. */
  public int next(int from) {
    for (int i = from; i < steps.size(); i++) if (steps.get(i).on && steps.get(i).state == State.READY) return i;
    return -1;
  }

  /** 여기부터 다시 할 수 있는가. */
  public boolean canRedo(Step s) { return s.base != null && s.on && !applied(); }

  /** 사용자가 비교 창에서 더 고친 글을 works 에 옮긴다. 옮긴 파일마다 고치기 전 글을 돌려준다. */
  private Map<String, String> keepEdits() {
    Map<String, String> out = new HashMap<>();
    for (FixReview.Edited r : rows) {
      for (Work w : List.copyOf(works.values())) {
        String text = r.after.getText();
        if (r.applied || !SourceFinder.path(project, w.path).equals(r.path) || text.equals(w.after)) continue;
        out.put(w.path, w.after);
        works.put(w.path, w.with(text));
      }
    }
    return out;
  }

  /** from 단계부터 다시 하게 그 뒤의 결과를 지운다. */
  public void reset(int from) {
    Map<String, String> edited = keepEdits();
    Map<String, Work> base = from == 0 ? null : steps.get(from).base;
    if (base != null) {
      // 앞 단계에서 고친 파일은 사용자가 비교 창에서 더 고친 글을 그대로 둔다.
      base = new LinkedHashMap<>(base);
      base.replaceAll((path, w) -> w.after.equals(edited.get(path)) ? works.get(path) : w);
    }
    works = base == null ? new LinkedHashMap<>() : new LinkedHashMap<>(base);
    states.keySet().removeIf(p -> !works.containsKey(p));
    ties.keySet().removeIf(p -> !works.containsKey(p));
    rows = List.of();
    close();
    for (int i = from; i < steps.size(); i++) {
      Step s = steps.get(i);
      s.state = State.READY;
      s.note = "";
      s.sent.clear();
      s.base = null;
      s.answer = null;
    }
  }

  /**
   * 수정 내용을 떠 둔다. 화면 스레드에서 부른다.
   *
   * @param to      이 자리의 단계까지. 앞의 남은 단계도 같이 한다
   * @param request 요청과, 계획을 세우며 주고받은 말
   * @param current 보고 있는 파일. 없으면 null
   */
  public Job prepare(int to, String request, @Nullable DbConfig db, @Nullable VirtualFile current) {
    keepEdits();
    close();
    doing = "";
    Job j = new Job(request, db);
    if (current != null) j.near.add(current);
    for (int i = 0; i < steps.size(); i++) {
      Step s = steps.get(i);
      if (!s.on) continue;
      In in = new In(i, s, s.file, s.title, s.path, s.fresh, s.task, s.why, Set.copyOf(s.removed), Set.copyOf(s.added));
      j.all.add(in.plan());
      if (s.file != null) j.near.add(s.file);
      if (s.answer != null) j.before.add(s.answer);
      if (s.state == State.READY) (i <= to ? j.steps : j.rest).add(in);
    }
    j.base = new LinkedHashMap<>(works);
    j.last = next(to + 1) < 0;
    return j;
  }

  /** 단계들을 코드로 만든다. 작업 스레드에서 부른다. 멈추거나 실패해도 그때까지 만든 것은 남긴다. rules 는 프로젝트 규칙 파일의 글, room 은 엔진에 한 번에 보낼 수 있는 길이. */
  public Outcome work(Job job, String rules, AiParts.Room room, Chat chat, BooleanSupplier stop) {
    job.rules = rules;
    job.room = new AiParts.Room(room.total() - rules.length(), room.more());
    Map<String, Work> now = refreshed(job.base);
    Map<String, EditState> found = new HashMap<>(states);
    Map<String, List<String>> links = new HashMap<>(ties);
    Map<String, EditState> was = new HashMap<>();
    Map<String, List<String>> tied = new HashMap<>();
    job.stop = stop;
    Outcome out = ran(() -> {
      // 그 사이 사용자가 더한 이름을 없다고 하지 않게 색인을 새로 읽는다.
      AiSource source = AiSourceService.get(project).source();
      if (source.built()) source.refreshIfOlder(SOURCE_AGE, stop, s -> {});
      NewTables tables = tables(job, now);
      say(null, tables.error() == null ? "" : EiDbBundle.message("ai.db.failed", job.db.name, tables.error()));
      for (In in : job.steps) {
        if (stop.getAsBoolean()) throw new ProcessCanceledException();
        Map<String, Work> base = new LinkedHashMap<>(now);
        onScreen(() -> {
          in.step.base = base;
          in.step.sent.clear();
          state(in.step, State.WORKING, EiDbBundle.message("ai.act.working"));
        });
        try {
          step(job, in, now, found, links, tables, chat, stop);
        }
        catch (IOException | InterruptedException | RuntimeException e) {
          onScreen(() -> state(in.step, State.READY, ""));
          throw e;
        }
      }
      if (!job.last) return new Outcome("", false, true, false);
      was.putAll(found);
      tied.putAll(links);
      // 빌드해 보다가 멈춰도 남게 먼저 견주고, 빌드하며 고쳤으면 다시 견준다.
      linked(job, now, links);
      Set<String> texts = Set.copyOf(texts(now));
      Outcome o = built(job, now, found, chat, stop);
      if (!texts.equals(Set.copyOf(texts(now)))) linked(job, now, links);
      return o;
    }, stop);
    onScreen(() -> {
      if (!was.isEmpty()) told(now, found, was, links, tied);
      works = now;
      states = found;
      ties = links;
      rows = List.of();
    });
    return out;
  }

  /** 빌드하거나 견주고 달라진 파일은 단계에 적힌 것도 바꾼다. was · tied 는 그 전의 found · links. */
  void told(Map<String, Work> now, Map<String, EditState> found, Map<String, EditState> was, Map<String, List<String>> links, Map<String, List<String>> tied) {
    for (Step s : steps) for (Work w : now.values()) {
      EditState e = found.get(w.path);
      List<String> left = links.get(w.path);
      if (e == null || !SourceFinder.path(project, w.path).equals(s.path) || e.equals(was.get(w.path)) && Objects.equals(left, tied.get(w.path))) continue;
      if (s.state == State.APPLIED) s.note = tied(new EditState(EiDbBundle.message("codeflow.fix.review.applied"), false), left).text();
      // 고친 것을 버린 파일은 그렇게 적힌 것을 둔다.
      if (!w.changed() || s.state != State.MADE && s.state != State.WARN) continue;
      EditState n = tied(e, left);
      state(s, n.bad() ? State.WARN : State.MADE, n.text());
    }
  }

  /** 남은 단계를 모두 껐으면, 거기서 할 것으로 보고 미룬 것을 지금 견줘 알린다. 화면 스레드에서 부른다. */
  public void settle(String request) {
    if (putOff.isEmpty() || next(0) >= 0) return;
    Job job = new Job(request, null);
    job.stop = project::isDisposed;
    Map<String, Work> base = works;
    Map<String, List<String>> tied = ties;
    ApplicationManager.getApplication().executeOnPooledThread(() -> ran(() -> {
      Map<String, Work> now = refreshed(new LinkedHashMap<>(base));
      Map<String, List<String>> links = new HashMap<>(tied);
      linked(job, now, links);
      onScreen(() -> {
        // 그 사이 다시 실행했으면 그 끝에서 견준다.
        if (works != base || next(0) >= 0) return;
        told(now, states, states, links, tied);
        ties = links;
        if (open != null && open.isVisible() || !left(works, now)) return;
        keepEdits();
        rows = List.of();
      });
      return new Outcome("", false, false, false);
    }, job.stop));
  }

  /** 지금 소스와 견준 now 에 아직 넣지 않은 것이 남았는가. 남았으면 이미 적용한 파일은 works 에서도 고친 것이 아니게 한다. */
  static boolean left(Map<String, Work> works, Map<String, Work> now) {
    if (now.values().stream().noneMatch(Work::changed)) return false;
    for (Work w : now.values()) if (!w.changed() && w.after.equals(works.get(w.path).after)) works.put(w.path, w);
    return true;
  }

  private interface Doing { Outcome run() throws IOException, InterruptedException; }

  /** 멈추거나 실패해도 결과로 돌려준다. */
  private static Outcome ran(Doing doing, BooleanSupplier stop) {
    try {
      return doing.run();
    }
    catch (ProcessCanceledException e) {
      return new Outcome(EiDbBundle.message("ai.act.stopped"), false, false, true);
    }
    catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return new Outcome(EiDbBundle.message("ai.act.stopped"), false, false, true);
    }
    catch (IOException | RuntimeException e) {
      LOG.info("계획을 코드로 만들지 못했습니다", e);
      return stop.getAsBoolean() ? new Outcome(EiDbBundle.message("ai.act.stopped"), false, false, true)
                                   : new Outcome(EiDbBundle.message("ai.failed") + " " + AiChat.why(e), true, false, true);
    }
  }

  // ---------------------------------------------------------------- 단계 하나

  private void step(Job job, In in, Map<String, Work> now, Map<String, EditState> found, Map<String, List<String>> links, NewTables tables, Chat chat, BooleanSupplier stop) throws IOException, InterruptedException {
    Map<VirtualFile, String> working = working(now);
    Work w = target(job, in, now, working);
    if (w == null) {
      onScreen(() -> state(in.step, State.FAILED, EiDbBundle.message(in.fresh ? "ai.act.nopath" : "ai.act.nofile")));
      return;
    }
    String shownPath = SourceFinder.path(project, w.path);
    // 사용자가 적은 새 파일은 실제로 만들 자리를 보인다.
    if (!shownPath.equals(in.path)) onScreen(() -> in.step.path = shownPath);
    // 새 파일을 만든 뒤 또 고치는 단계는 있는 파일처럼 고친다.
    boolean fresh = w.after.isEmpty();
    String text = w.after;
    String shown = fresh ? "" : shown(text, shownPath, in.task + "\n" + in.why + "\n" + job.request);
    if (shown == null) {
      onScreen(() -> state(in.step, State.FAILED, EiDbBundle.message("codeflow.new.state.long")));
      return;
    }
    Set<String> already = new HashSet<>();
    List<SourceShare.Sent> sent = new ArrayList<>();
    Plan.Step plan = new Plan.Step(in.title, shownPath, fresh, in.task, in.why);
    int used = Plan.user(job.request, job.all, tables.schema(), job.before, "", plan, shown).length() + RealMethods.LIMIT;
    String known = known(job, in, w, working, already, sent, fresh, job.room.total() - used - HEADS);
    show(in.step, sent);
    String user = Plan.user(job.request, job.all, tables.schema(), job.before, known, plan, shown);
    if (user.length() > job.room.total()) {
      user = Plan.user(job.request, job.all, tables.schema(), job.before, "", plan, shown);
      // 보내지 않았으니 AI 가 달라고 하면 다시 보낸다.
      already.clear();
      sent.clear();
      show(in.step, sent);
    }
    List<AiChat.Message> messages = new ArrayList<>(List.of(AiChat.Message.system(Plan.system(fresh, job.rules, kind(job))), AiChat.Message.user(user)));
    say(in.step, EiDbBundle.message("ai.waiting"));
    String answer = talk(job, in.step, in.removed, messages, working, already, sent, chat, stop);

    boolean whole = shown.equals(text);
    List<String[]> other = new ArrayList<>();
    String about = in.title + "\n" + in.task;
    answer = mine(job, w, now, answer, other);
    AiEdits.Result e = result(text, whole, fresh, answer, w, about);
    Problems p = problems(job, in, w, e, tables, now);
    // 이미 되어 있는 일이면 억지로 고치게 하지 않는다.
    if (p.count() > 0 && !(p.nothing && !fresh && Plan.noNeed(answer))) {
      say(in.step, EiDbBundle.message("ai.act.again"));
      messages.add(AiChat.Message.assistant(answer));
      messages.add(AiChat.Message.user(fresh && e.applied() == 0 ? FRESH_AGAIN : Plan.again(shown, e.failed(), p.invented, p.strange, p.absent, p.said(), p.line)));
      String second = talk(job, in.step, in.removed, messages, working, already, sent, chat, stop);
      List<String[]> others = new ArrayList<>();
      second = mine(job, w, now, second, others);
      AiEdits.Result better = result(text, whole, fresh, second, w, about);
      Problems q = problems(job, in, w, better, tables, now);
      if (!fresh && e.applied() > 0) {
        // 넣지 못한 것만 다시 쓴 답이면 앞 답에서 넣은 것도 같이 넣는다. 안 되면 앞 답을 넣은 글에 넣어 본다.
        String both = AiEdits.together(answer, second, e.failed());
        AiEdits.Result joined = both.equals(second) ? better : result(text, whole, false, both, w, about);
        boolean all = joined.applied() > 0 && joined.failed().isEmpty();
        boolean over = !all && !better.failed().isEmpty();
        if (over) {
          AiEdits.Result top = result(e.text(), false, false, second, w, about);
          joined = new AiEdits.Result(top.text(), e.applied() + top.applied(), top.failed());
          all = top.applied() > 0 && top.failed().isEmpty();
          both = answer + "\n" + second;
        }
        Problems j = all && !joined.text().equals(better.text()) ? problems(job, in, w, joined, tables, now) : q;
        if (all && (over && !BACK.matcher(w.path).matches() || better.applied() == 0 || j.count() <= q.count())) {
          better = joined;
          q = j;
          second = both;
          others.addAll(other);
        }
      }
      // 더 나아졌을 때만 바꾼다. 아니면 첫 답을 두고 무엇이 문제인지 알린다.
      if (better.applied() > 0 && (e.applied() == 0 || q.count() < p.count())) {
        e = better;
        answer = second;
        other = others;
      }
    }
    EditState state = look(job, in, w, e, EditState.of(name(w.path), w.before, e, line(w, e.text()), tables, List.of()), now);
    now.put(w.path, w.with(e.text()));
    links.put(w.path, e.applied() > 0 ? links(job, in, w, e.text(), now) : List.of());
    List<String> texts = texts(now);
    List<String> dropped = dropped(job, in, now, other);
    if (!dropped.isEmpty()) state = state.doubts(List.of(EiDbBundle.message("ai.act.doubt.other", String.join(", ", dropped))));
    found.put(w.path, state);
    EditState checked = tied(state, links.get(w.path)).calls(project, name(w.path), w.before, e.text(), texts);
    boolean nothing = e.applied() == 0;
    boolean done = nothing && !fresh && e.failed().isEmpty() && Plan.noNeed(answer);
    NewFile made = nothing ? null : new NewFile(shownPath, answer);
    if (made != null) job.before.add(made);
    Map<String, Work> sofar = new LinkedHashMap<>(now);
    onScreen(() -> {
      works = sofar;
      in.step.answer = made;
      state(in.step, nothing && !done ? State.FAILED : checked.bad() ? State.WARN : State.MADE, checked.text());
    });
  }

  private static final String FRESH_AGAIN = "새 파일의 글 전체를 줄이지 말고 ``` 코드 블록 하나에 처음부터 끝까지 다시 쓴다.";

  /** 답에서 다른 파일의 묶음을 뺀 것. left 에는 뺀 것을 [파일 이름, 묶음] 으로 더한다. */
  private String mine(Job job, Work w, Map<String, Work> now, String answer, List<String[]> left) {
    if (!BACK.matcher(w.path).matches()) return answer;
    Map<String, List<String>> texts = new HashMap<>();
    texts.put(name(w.path), List.of(w.after));
    return Plan.mine(answer, name(w.path), (file, block) -> {
      List<String> all = texts.computeIfAbsent(file, k -> texts(job, now, k));
      return all.isEmpty() ? null : all.stream().anyMatch(t -> AiEdits.piece(t, block, true).failed().isEmpty());
    }, left);
  }

  /** 이름이 file 인 파일들의 지금 글. */
  private List<String> texts(Job job, Map<String, Work> now, String file) {
    List<String> out = new ArrayList<>();
    for (Work x : now.values()) if (name(x.path).equals(file)) out.add(x.after);
    if (out.isEmpty()) for (VirtualFile f : ReadAction.nonBlocking(() -> new SourceFinder(project, Map.of(), job.near).files(file)).expireWhen(project::isDisposed).executeSynchronously()) out.add(ReadAction.compute(() -> MapperFiles.text(f)));
    return out;
  }

  /** 넣지 않은 다른 파일의 묶음 가운데, 뒤 단계에서 할 파일의 것도 이미 되어 있는 것도 아닌 것의 파일 이름들. */
  private List<String> dropped(Job job, In in, Map<String, Work> now, List<String[]> other) {
    Set<String> out = new LinkedHashSet<>();
    for (String[] o : other) {
      if (later(job, in).stream().anyMatch(x -> name(x.path).equals(o[0]))) continue;
      if (texts(job, now, o[0]).stream().noneMatch(t -> done(t, o[1]))) out.add(o[0]);
    }
    return List.copyOf(out);
  }

  /** 묶음에서 바꾼 줄이 모두 text 에 이미 있는가. */
  static boolean done(String text, String block) {
    Set<String> has = new HashSet<>();
    for (String l : text.split("\n")) has.add(l.strip());
    String[] two = block.split("(?m)^[ \\t]*={5,9}[ \\t]*$", 2);
    return two.length == 2 && two[1].lines().map(String::strip).allMatch(l -> l.isEmpty() || l.startsWith(">>>>>") || has.contains(l));
  }

  /** 이 단계가 고칠 파일. 못 정하면 null. */
  private @Nullable Work target(Job job, In in, Map<String, Work> now, Map<VirtualFile, String> working) {
    if (in.file != null) {
      Work w = now.get(in.file.getPath());
      return w != null ? w : work(in.file);
    }
    if (!in.fresh) return null;
    return ReadAction.nonBlocking(() -> {
      SourceFinder finder = new SourceFinder(project, working, job.near);
      String at = in.step.at;
      String path = at != null && SourceFinder.path(project, at).equals(in.path) ? at : finder.newPath(in.path);
      if (path == null) return null;
      Work w = now.get(path);
      if (w != null) return w;
      VirtualFile there = LocalFileSystem.getInstance().findFileByPath(path);
      if (there != null) return there.isDirectory() ? null : work(there);
      VirtualFile sample = finder.sample(parent(path), path);
      if (sample == null) sample = job.near.isEmpty() ? null : job.near.get(0);
      return sample == null ? null : new Work(path, null, sample, null, "", "");
    }).expireWhen(project::isDisposed).executeSynchronously();
  }

  private Work work(VirtualFile f) {
    String text = ReadAction.compute(() -> MapperFiles.text(f));
    return new Work(f.getPath(), f, f, text, text, text);
  }

  /** 있는 폴더일 때만. */
  private static @Nullable VirtualFile parent(String path) { return LocalFileSystem.getInstance().findFileByPath(path.substring(0, path.lastIndexOf('/'))); }

  private static String name(String path) { return path.substring(path.lastIndexOf('/') + 1); }

  /** AI 에게 보일 지금 글. 긴 자바 · 매퍼는 about 에 이름이 나온 메서드 · 쿼리만. 너무 길어 보낼 수 없으면 null. */
  private static @Nullable String shown(String text, String path, String about) {
    if (text.length() <= WHOLE) return text;
    String part = BACK.matcher(path).matches() ? AiParts.pick(text, AiSource.names(about), WHOLE) : null;
    // 새로 넣을 이름뿐이면 맨 끝 메서드 · 쿼리를 보여 그 뒤에 넣게 한다.
    List<String> names = part == null && BACK.matcher(path).matches() ? AiLinks.methods(text) : List.of();
    if (!names.isEmpty()) part = AiParts.pick(text, Set.of(names.get(names.size() - 1).toLowerCase(Locale.ROOT)), WHOLE);
    return part != null ? part : text.length() <= NewFile.MAX_FILE ? text : null;
  }

  /** 이 단계에 미리 보낼 것: 이 파일이 쓰는 클래스의 실제 메서드, 수정 내용에 이름이 나온 파일 · 짝 매퍼, 새 파일의 본보기, 사용자가 더한 소스. */
  private String known(Job job, In in, Work w, Map<VirtualFile, String> working, Set<String> already, List<SourceShare.Sent> sent, boolean fresh, int room) {
    Set<String> names = new LinkedHashSet<>(in.added);
    Matcher m = MENTION.matcher(in.task + "\n" + in.why);
    while (m.find() && names.size() < MENTIONED) names.add(m.group());
    String own = name(w.path).replaceFirst("\\.\\w+$", "");
    names.removeIf(n -> n.equals(own) || n.startsWith(own + ".") && !in.added.contains(n));
    // 매퍼 인터페이스 ↔ XML 은 서로 맞아야 한다. 이름으로 부르면 짝까지 온다.
    if (own.matches(".*(?:Mapper|Dao|DAO)")) names.add(own);
    List<String> notes = new ArrayList<>();
    List<SourceFinder.Source> sources = SourceShare.mentioned(project, List.copyOf(names), working, job.near, in.removed, w.file);
    if (fresh && !in.removed.contains(SourceFinder.path(project, w.sample))) {
      String text = working.containsKey(w.sample) ? working.get(w.sample) : ReadAction.compute(() -> MapperFiles.text(w.sample));
      if (name(w.path).endsWith("." + w.sample.getExtension())) {
        sources.add(0, new SourceFinder.Source("본보기", SourceFinder.path(project, w.sample), w.sample, text, Set.of()));
        // 화면은 그 화면이 쓰는 표 · 검색 조건 파일까지 있어야 같은 모양으로 만든다.
        if (CodeFlow.isFront(w.sample)) {
          FrontSource front = FrontSource.read(project);
          int at = 1;
          for (String p : front.flow().parts(w.sample.getPath())) {
            VirtualFile f = front.front(p).file();
            String path = SourceFinder.path(project, f);
            if (!in.removed.contains(path)) sources.add(at++, new SourceFinder.Source("본보기", path, f, front.front(p).text().toString(), Set.of()));
          }
        }
      }
    }
    StringBuilder b = new StringBuilder();
    SourceShare.sources(b, sources, sent, notes, already, Math.min(RELATED, room));
    Set<Path> whole = new HashSet<>();
    for (SourceFinder.Source s : sources) if (s.file() != null && s.file().isInLocalFileSystem()) whole.add(s.file().toNioPath());
    String real = w.path.endsWith(".java")
        ? ReadAction.nonBlocking(() -> RealMethods.describe(project, w.file, in.task + "\n" + in.why + "\n" + job.request, whole, RealMethods.LIMIT)).expireWhen(project::isDisposed).executeSynchronously() : "";
    String pack = fresh && w.path.endsWith(".java") ? packageOf(w.path) : null;
    return real + (b.isEmpty() ? "" : "[관련 소스] 프로젝트에 있는 소스다. 모양과 이름을 따른다.\n" + b) + (pack == null || pack.isEmpty() ? "" : "[패키지] " + pack + "\n");
  }

  /** 새 자바 파일의 패키지. 소스 폴더 밖이면 null. */
  private @Nullable String packageOf(String path) {
    return ReadAction.compute(() -> {
      String rest = "";
      for (String dir = path.substring(0, path.lastIndexOf('/')); dir.contains("/"); dir = dir.substring(0, dir.lastIndexOf('/'))) {
        VirtualFile d = LocalFileSystem.getInstance().findFileByPath(dir);
        if (d == null) {
          rest = "." + dir.substring(dir.lastIndexOf('/') + 1) + rest;
          continue;
        }
        String pack = ProjectFileIndex.getInstance(project).getPackageNameByDirectory(d);
        return pack == null ? null : pack.isEmpty() ? rest.isEmpty() ? "" : rest.substring(1) : pack + rest;
      }
      return null;
    });
  }

  /** AI 에게 묻고, 소스를 달라고 하면 찾아 주고 다시 묻는다. */
  private String talk(Job job, @Nullable Step step, Set<String> removed, List<AiChat.Message> messages, Map<VirtualFile, String> working, Set<String> already, List<SourceShare.Sent> sent, Chat chat, BooleanSupplier stop) throws IOException, InterruptedException {
    boolean enough = false;
    for (int round = 0; ; round++) {
      int[] shown = {0};
      String answer = chat.ask(messages, n -> {
        if (n - shown[0] < TICK) return;
        shown[0] = n;
        say(step, EiDbBundle.message("ai.act.writing", n));
      });
      if (answer == null || stop.getAsBoolean()) throw new ProcessCanceledException();
      if (!Plan.onlyNeeds(answer) || enough) return answer;
      messages.add(AiChat.Message.assistant(answer));
      List<String> names = Plan.needs(answer);
      List<String> searches = Plan.searches(answer);
      say(step, EiDbBundle.message("ai.need.finding", Plan.wanted(names, searches)));
      int room = job.room.left(messages);
      if (round == SourceShare.ROUNDS || room < SourceShare.LEAST) {
        enough = true;
        messages.add(AiChat.Message.more(SourceShare.ENOUGH));
        continue;
      }
      SourceShare.Shared more = SourceShare.share(project, names, searches, working, job.near, removed, already, job.db, room, List.of());
      for (SourceShare.Sent s : more.sent()) if (!sent.contains(s)) sent.add(s);
      if (step != null) show(step, sent);
      messages.add(AiChat.Message.more(more.text()));
      say(step, EiDbBundle.message("ai.waiting"));
    }
  }

  /** 자바 · 매퍼 XML. */
  private static final Pattern BACK = Pattern.compile(".*\\.(?:java|xml)");
  private static final Pattern BACK_FILE = Pattern.compile("[\\w$]++\\.(?:java|xml)\\b");
  private static final Pattern NAMESPACE = Pattern.compile("<mapper\\b[^>]*?\\bnamespace\\s*=\\s*\"([^\"]*)\"");

  /**
   * 답을 text 에 넣는다. 여러 곳에 있는 줄은 묶음 바로 위나 about(이 단계에서 할 일)에 이름이 나온 쿼리 · 메서드에,
   * 묶음 없이 통째로 쓴 쿼리 · 메서드는 이름이 같은 것의 자리에 넣는다.
   */
  static AiEdits.Result applied(String name, String text, boolean whole, String answer, String about) {
    List<int[]> blocks = BACK.matcher(name).matches() ? AiEdits.blocks(answer) : List.of();
    if (blocks.isEmpty()) {
      AiEdits.Result r = Plan.apply(text, whole, answer);
      String put = r.applied() > 0 || r.failed().isEmpty() || !BACK.matcher(name).matches() || AiEdits.marked(answer) ? null : units(name, text, answer, PlanRun::methods);
      return put == null ? r : new AiEdits.Result(put, 1, List.of());
    }
    String now = text;
    int applied = 0;
    List<String> failed = new ArrayList<>();
    // 묶음마다 이미 넣은 쿼리 · 메서드. 작은 모델은 같은 묶음을 되풀이하곤 해, 다른 쿼리 · 메서드를 말했을 때만 또 넣는다.
    Map<String, Set<String>> seen = new HashMap<>();
    StringBuilder rest = new StringBuilder();
    int from = 0;
    for (int[] b : blocks) {
      String block = answer.substring(b[0], b[1]);
      String told = answer.substring(from, b[0]);
      rest.append(told);
      from = b[1];
      List<String> above = told.lines().filter(l -> !l.isBlank() && !l.strip().startsWith("```")).toList();
      String put = above.isEmpty() ? null : AnswerWhole.inside(now, block, above.get(above.size() - 1));
      if (put == null) {
        AiEdits.Result r = AiEdits.piece(now, block, true);
        put = r.failed().isEmpty() ? r.text() : listed(now, block, about);
        if (put == null) {
          if (!seen.containsKey(block)) failed.addAll(r.failed());
          continue;
        }
      }
      int at = Arrays.mismatch(now.toCharArray(), put.toCharArray());
      if (at < 0 || !seen.computeIfAbsent(block, k -> new HashSet<>()).add(AiLinks.method(put, at))) continue;
      now = put;
      applied++;
    }
    String tail = answer.substring(from);
    // 쓰다 끊긴 묶음.
    if (AiEdits.marked(tail)) failed.addAll(AiEdits.piece(now, tail).failed());
    else rest.append(tail);
    // 묶음과 함께 코드 블록에 통째로 쓴 새 쿼리. 있는 쿼리면 고친 뒤의 모습을 보인 것이다.
    if (name.endsWith(".xml")) for (AiMarkdown.Block b : AiMarkdown.parse(rest.toString())) {
      if (!b.code() || !AnswerMerge.applicable("xml", b.text()) || !same(now, b.text())) continue;
      AnswerMerge.Result r = AnswerMerge.merge(now, b.text());
      if (!r.changed().isEmpty() || !r.failed().isEmpty() || r.added().isEmpty() || AiEdits.elided("", b.text())) continue;
      now = r.text();
      applied++;
    }
    return new AiEdits.Result(now, applied, failed);
  }

  /** about 의 줄마다 이름이 나온 쿼리 · 메서드 가운데 한 곳에만 들어가면 거기에 넣은 글. */
  private static @Nullable String listed(String text, String block, String about) {
    Set<String> out = new HashSet<>();
    for (String line : about.split("\n")) out.add(AnswerWhole.inside(text, block, line));
    out.remove(null);
    return out.size() == 1 ? out.iterator().next() : null;
  }

  /** code 가 다른 매퍼의 것이 아닌가. */
  private static boolean same(String mapper, String code) {
    Matcher a = NAMESPACE.matcher(mapper);
    Matcher b = NAMESPACE.matcher(code);
    return !b.find() || a.find() && a.group(1).equals(b.group(1));
  }

  /** 코드 블록마다 통째로 쓴 쿼리 · 메서드를 넣은 글. java 는 글에 자바 코드를 넣는 것. 하나라도 넣을 자리를 모르거나 줄여 적었으면 null. */
  static @Nullable String units(String name, String text, String answer, BinaryOperator<String> java) {
    String now = text;
    String file = name;
    for (AiMarkdown.Block b : AiMarkdown.parse(answer)) {
      if (!b.code()) {
        file = name;
        for (Matcher m = BACK_FILE.matcher(b.text()); m.find(); ) file = m.group();
        continue;
      }
      if (!b.closed() || !file.equals(name) || !AnswerMerge.applicable(name.endsWith(".xml") ? "xml" : "java", b.text()) && !(name.endsWith(".java") && AnswerMerge.fields(b.text()))) return null;
      if (name.endsWith(".xml")) {
        AnswerMerge.Result r = AnswerMerge.merge(now, b.text());
        if (!r.failed().isEmpty() || !same(now, b.text())) return null;
        now = r.text();
      }
      else now = java.apply(now, b.text());
      if (now == null) return null;
    }
    return now.equals(text) || AiEdits.omitted(text, now) ? null : now;
  }

  /** 자바 코드의 메서드들을 text 의 이름 · 파라미터 타입이 같은 메서드와 바꾸고, 그 이름이 없으면 마지막 메서드 뒤에 넣는다. 메서드 말고 text 에 없는 줄이 있거나 자리를 정할 수 없으면 null. */
  static @Nullable String methods(String text, String code) {
    Set<String> has = new HashSet<>();
    for (String l : text.split("\n")) has.add(l.strip());
    List<String> names = AiLinks.methods(code);
    List<int[]> units = AiLinks.units(code, false);
    int at = 0;
    StringBuilder out = new StringBuilder();
    for (int[] u : units) {
      out.append(code, at, u[0]);
      at = u[1];
    }
    out.append(code.substring(at));
    if (units.isEmpty() || !out.toString().lines().map(String::strip).allMatch(l -> l.isEmpty() || l.equals("}") || l.startsWith("//") || has.contains(l))) return null;
    String now = text;
    for (int k = 0; k < units.size(); k++) {
      String unit = code.substring(units.get(k)[0], units.get(k)[1]);
      List<String> all = AiLinks.methods(now);
      List<int[]> places = AiLinks.units(now, false);
      if (places.isEmpty()) return null;
      int found = -1;
      // 안쪽 클래스의 메서드 뒤에 넣지 않게 가장 덜 들여 쓴 것 가운데 마지막.
      int last = 0;
      for (int n = 0; n < all.size(); n++) {
        if (AiEdits.indentAt(now, places.get(n)[0]).length() <= AiEdits.indentAt(now, places.get(last)[0]).length()) last = n;
        if (!all.get(n).equals(names.get(k)) || !types(now.substring(places.get(n)[0], places.get(n)[1]), names.get(k)).equals(types(unit, names.get(k)))) continue;
        if (found >= 0) return null;
        found = n;
      }
      if (found < 0 && all.contains(names.get(k))) return null;
      int[] p = places.get(found < 0 ? last : found);
      String to = AiEdits.indented(unit, AiEdits.indentAt(code, units.get(k)[0]), AiEdits.indentAt(now, p[0]));
      if (found < 0) now = now.substring(0, p[1]) + "\n\n" + AiEdits.indentAt(now, p[0]) + to + now.substring(p[1]);
      else {
        // 주석이나 어노테이션 없이 쓴 메서드면 원래 것을 남긴다.
        String old = now.substring(p[0], p[1]);
        int head = 0;
        if (to.startsWith("@")) for (Matcher m = LEAD.matcher(old); m.lookingAt(); m.region(head, old.length())) head = m.end();
        else if (!to.startsWith("/")) head = head(old, names.get(k));
        now = now.substring(0, p[0]) + old.substring(0, head) + to + now.substring(p[1]);
      }
    }
    return now;
  }

  private static final Pattern LEAD = Pattern.compile("(?s)(?:/\\*.*?\\*/|//[^\\n]*+)\\s*");

  /** 메서드 글에서 주석 · 어노테이션 줄 뒤, 이름이 있는 줄이 시작하는 자리(들여쓰기 뒤). */
  private static int head(String unit, String name) {
    int line = unit.lastIndexOf('\n', declared(unit, name)) + 1;
    while (Character.isWhitespace(unit.charAt(line))) line++;
    return unit.charAt(line) == '@' ? 0 : line;
  }

  private static final Pattern NOT_CODE = Pattern.compile("(?s)/\\*.*?\\*/|//[^\\n]*+|\"(?:\\\\.|[^\"\\\\\\n])*+\"");

  /** unit 에서 선언한 메서드의 여는 괄호 바로 뒤. 주석 · 문자열 안은 보지 않는다. */
  private static int declared(String unit, String name) {
    Matcher m = Pattern.compile("(?<![\\w$.@])" + Pattern.quote(name) + "\\s*\\(").matcher(NOT_CODE.matcher(unit).replaceAll(c -> c.group().replaceAll("[^\n]", " ")));
    return m.find() ? m.end() : 0;
  }

  /** 메서드의 파라미터 타입들(패키지 · 어노테이션 · 이름을 뺀 것). */
  private static List<String> types(String unit, String name) {
    List<String> out = new ArrayList<>();
    int depth = 0;
    StringBuilder one = new StringBuilder();
    for (int k = declared(unit, name); k < unit.length(); k++) {
      char c = unit.charAt(k);
      if (c == ')' && depth == 0 || c == ',' && depth == 0) {
        String type = one.toString().replaceAll("@[\\w.]+(?:\\s*\\([^)]*\\))?|\\bfinal\\b", " ").strip().replaceFirst("\\s*\\b[\\w$]+$", "").replaceAll("\\s|\\b[a-z]\\w*\\.", "");
        if (!one.toString().isBlank()) out.add(type);
        if (c == ')') break;
        one.setLength(0);
        continue;
      }
      if (c == '<' || c == '(') depth++;
      if (c == '>' || c == ')') depth--;
      one.append(c);
    }
    return out;
  }

  private AiEdits.Result result(String text, boolean whole, boolean fresh, String answer, Work w, String about) {
    if (!fresh) {
      AiEdits.Result r = applied(name(w.path), text, whole, answer, about);
      if (r.applied() > 0 || r.failed().isEmpty() || !w.path.endsWith(".java") || AiEdits.marked(answer)) return r;
      // 필드 · import · 본문 없는 메서드가 섞인 코드.
      String put = units(name(w.path), text, answer, (now, code) -> ReadAction.nonBlocking(() -> AnswerApply.put(project, now, code)).inSmartMode(project).expireWhen(project::isDisposed).executeSynchronously());
      return put == null ? r : new AiEdits.Result(put, 1, List.of());
    }
    String code = Plan.fresh(answer, name(w.path));
    if (code == null) return new AiEdits.Result("", 0, List.of(answer.strip()));
    String pack = w.path.endsWith(".java") ? packageOf(w.path) : null;
    if (pack != null && !pack.isEmpty()) {
      Matcher m = PACKAGE.matcher(code);
      code = m.find() ? code.substring(0, m.start()) + "package " + pack + ";" + code.substring(m.end()) : "package " + pack + ";\n\n" + code;
    }
    return new AiEdits.Result(code, 1, List.of());
  }

  /** 답을 넣은 글에서 다시 물어야 할 것들. doubts 는 한 줄에 여러 가지를 적어, 몇 가지인지는 wrong 이다. */
  private record Problems(List<String> failed, List<String> invented, List<String> strange, List<String> absent, List<String> doubts, int wrong, List<String> links, int line, boolean nothing) {
    int count() { return wrong + counted(links) + failed.size() + invented.size() + strange.size() + absent.size() + (line > 0 ? 1 : 0) + (nothing ? 1 : 0); }

    /** 다시 물을 때 적을 것들. */
    List<String> said() {
      List<String> out = new ArrayList<>(doubts);
      if (!links.isEmpty()) out.add(EiDbBundle.message("ai.act.doubt.links", String.join(" / ", links)));
      return out;
    }
  }

  /** lines 에 적힌 것이 모두 몇 가지인가. */
  static int counted(List<String> lines) {
    int out = 0;
    for (String l : lines) out += FrontLinks.count(l);
    return out;
  }

  private Problems problems(Job job, In in, Work w, AiEdits.Result e, NewTables tables, Map<String, Work> now) {
    List<String> invented = new ArrayList<>();
    List<String> strange = new ArrayList<>();
    if (e.applied() > 0 && w.path.endsWith(".java")) {
      List<String> all = texts(now);
      all.add(e.text());
      for (RealMethods.Invented i : RealMethods.inFile(project, w.after, e.text(), all)) invented.add(i.toString());
    }
    Unknown u = e.applied() > 0 ? unknown(job, in, w, w.after, e.text(), now) : Unknown.NONE;
    if (e.applied() > 0 && w.path.endsWith(".xml")) {
      strange.addAll(MapperSqlScan.missing(w.after, e.text(), tables.columns()));
      for (String n : u.db) if (!strange.contains(n)) strange.add(n);
      strange.addAll(AiSql.foreign(w.after, e.text(), kind(job)));
    }
    List<String> links = new ArrayList<>(e.applied() > 0 ? links(job, in, w, e.text(), now) : List.of());
    links.removeIf(FrontLinks::soft);
    List<String> lost = e.applied() > 0 ? lost(job, in, w, w.after, e.text(), now) : List.of();
    List<String> is = e.applied() > 0 ? isFields(w, e.text()) : List.of();
    return new Problems(e.failed(), invented, strange, u.source, doubts(is, w.after, lost), is.size() + counted(lost), links, line(w, e.text()), e.applied() == 0 && e.failed().isEmpty());
  }

  private static List<String> isFields(Work w, String after) {
    List<String> out = new ArrayList<>();
    if (w.path.endsWith(".java")) for (String n : AiNames.isFields(w.before, after)) out.add(EiDbBundle.message("ai.act.doubt.is", n, Character.toLowerCase(n.charAt(2)) + n.substring(3)));
    return out;
  }

  /** 앞의 links 가 본 파일과 글, 그 결과. 같은 글을 물을 때와 보일 때 두 번 본다. */
  private record Seen(In in, String path, String text, List<String> lines) {}
  private Seen seen;
  /** 뒤 단계에서 할 것으로 보고 미룬 것이 있는 파일들과 그것을 만든 파일들. 그 사이 적용했어도 끝에 다시 본다. */
  private final Set<String> putOff = new HashSet<>();

  private static EditState tied(EditState s, @Nullable List<String> links) { return links == null || links.isEmpty() ? s : s.doubts(List.of(EiDbBundle.message("ai.act.doubt.links", String.join(" / ", links)))); }

  /** 멈춤을 다시 보는 간격(밀리초). */
  private static final int STOP_LOOK = 100;

  /** 멈추면 바로 그만둔다. */
  private static <T> T watched(Job job, Computable<T> work) {
    if (job.stop.getAsBoolean()) throw new ProcessCanceledException();
    EmptyProgressIndicator watch = new EmptyProgressIndicator();
    ScheduledFuture<?> look = AppExecutorUtil.getAppScheduledExecutorService().scheduleWithFixedDelay(() -> {
      if (job.stop.getAsBoolean()) watch.cancel();
    }, STOP_LOOK, STOP_LOOK, TimeUnit.MILLISECONDS);
    try {
      return ProgressManager.getInstance().runProcess(work, watch);
    }
    finally {
      look.cancel(false);
    }
  }

  /** 아직 소스에 넣지 않은 글들: 경로 → 고친 글. */
  private static Map<String, String> changed(Map<String, Work> now) {
    Map<String, String> out = new LinkedHashMap<>();
    for (Work w : now.values()) if (w.changed()) out.put(w.path, w.after);
    return out;
  }

  private Map<String, List<String>> compared(Job job, Map<String, String> all, Set<String> mine, Map<String, String> origins) {
    return watched(job, () -> AnswerLinks.of(project, all, mine, List.of(), job.request, origins));
  }

  /** in 뒤에 할 단계들. */
  private static List<In> later(Job job, In in) {
    List<In> out = new ArrayList<>();
    for (In x : job.steps) if (x.index > in.index) out.add(x);
    out.addAll(job.rest);
    return out;
  }

  /** 이 단계 때문에 다른 파일 · DTO 와 맞지 않게 된 곳. 뒤 단계에서 할 일에 나온 것은 뺀다. */
  private List<String> links(Job job, In in, Work w, String after, Map<String, Work> now) {
    if (!FRONT.matcher(w.path).matches()) return List.of();
    if (seen != null && seen.in == in && seen.path.equals(w.path) && seen.text.equals(after)) return seen.lines;
    Map<String, String> all = changed(now);
    all.put(w.path, after);
    StringBuilder later = new StringBuilder();
    for (In x : later(job, in)) later.append(x.step.path).append(' ').append(x.title).append(' ').append(x.task).append('\n');
    List<String> out = new ArrayList<>();
    for (Map.Entry<String, List<String>> e : compared(job, all, Set.of(w.path), Map.of()).entrySet()) {
      boolean own = e.getKey().equals(w.path);
      if (!own && later.indexOf(name(e.getKey())) >= 0) {
        putOff.addAll(List.of(w.path, e.getKey()));
        continue;
      }
      for (String line : e.getValue()) {
        String left = FrontLinks.without(line, later.toString());
        if (!line.equals(left)) putOff.addAll(List.of(w.path, e.getKey()));
        if (left != null) out.add(own ? left : name(e.getKey()) + " " + left);
      }
    }
    seen = new Seen(in, w.path, after, out);
    return out;
  }

  /** 모든 단계를 마친 뒤의 파일들이 서로 맞는지 다시 보고 links 를 바꾼다. 뒤 단계에서 할 것으로 보고 미룬 것도 여기서 본다. */
  private void linked(Job job, Map<String, Work> now, Map<String, List<String>> links) {
    Map<String, String> changed = changed(now);
    Map<String, String> all = new LinkedHashMap<>(changed);
    Map<String, String> origins = origins(now, putOff);
    for (String p : origins.keySet()) all.put(p, now.get(p).after);
    Map<String, List<String>> left = new HashMap<>();
    for (Map.Entry<String, List<String>> e : compared(job, all, all.keySet(), origins).entrySet()) {
      for (String one : e.getValue()) {
        String line = changed.containsKey(e.getKey()) ? one : name(e.getKey()) + " " + one;
        String to = changed.containsKey(e.getKey()) ? e.getKey() : cause(e.getKey(), line, changed.keySet(), origins.keySet(), links);
        // 아직 넣지 않은 파일이 없으면 적용한 그 파일의 것이다.
        if (to == null) left.computeIfAbsent(e.getKey(), k -> new ArrayList<>()).add(one);
        else left.computeIfAbsent(to, k -> new ArrayList<>()).add(line);
      }
    }
    // 계획을 세울 때의 글과 견줘, 단계마다 적용한 것도 본다.
    Map<String, String> before = new LinkedHashMap<>();
    Map<String, String> after = new LinkedHashMap<>();
    for (Work w : now.values()) {
      if (!BACK.matcher(w.path).matches() || w.after.isEmpty() || w.after.equals(w.origin)) continue;
      if (w.origin != null) before.put(w.path, w.origin);
      after.put(w.path, w.after);
    }
    watched(job, () -> AnswerLinks.mappers(project, before, after, "", null)).forEach((path, lines) -> left.computeIfAbsent(path, k -> new ArrayList<>()).addAll(lines));
    for (Work w : now.values()) links.put(w.path, left.getOrDefault(w.path, List.of()));
  }

  /** putOff 가운데 이미 적용해 지금 소스에 들어 있는 파일과 견줄, 계획을 세울 때의 글(새 파일이었으면 빈 글). */
  static Map<String, String> origins(Map<String, Work> now, Set<String> putOff) {
    Map<String, String> out = new LinkedHashMap<>();
    for (Work w : now.values()) if (!w.changed() && putOff.contains(w.path) && !w.after.equals(w.origin)) out.put(w.path, w.origin == null ? "" : w.origin);
    return out;
  }

  /** 찾은 한 줄의 괄호 안에 적힌 파일. */
  private static final Pattern LINKED = Pattern.compile("\\((?:[^()\\s]*/)?([^()\\s/]+)\\)");

  /** 다른 파일 path 에 난 line 을 적을 파일. path 를 고치지도 적용하지도 않았으면 이미 적용한 파일 때문일 수도 있다. */
  static @Nullable String cause(String path, String line, Set<String> changed, Set<String> applied, Map<String, List<String>> links) {
    if (applied.contains(path)) return cause(line, changed, links);
    Set<String> made = new LinkedHashSet<>(applied);
    made.addAll(changed);
    return cause(line, made, links);
  }

  /** 다른 파일에 난 line 을 만든 고친 파일: 앞에서도 그 줄이 적힌 것, 괄호 안에 적힌 것, 마지막으로 고친 화면, 마지막으로 고친 것. 고친 것이 없으면 null. */
  static @Nullable String cause(String line, Set<String> changed, Map<String, List<String>> links) {
    String last = null;
    for (String p : changed) {
      if (links.getOrDefault(p, List.of()).contains(line)) return p;
      if (last == null || FRONT.matcher(p).matches() || !FRONT.matcher(last).matches()) last = p;
    }
    Matcher m = LINKED.matcher(line);
    while (m.find()) {
      // import 경로는 확장자와 /index 를 적지 않는다.
      for (String p : changed) if (name(p).equals(m.group(1)) || p.replaceFirst("(?:/index)?\\.\\w+$", "").endsWith("/" + m.group(1))) return p;
    }
    return last;
  }

  /** 문법도 컴파일도 맞지만 값이 안 나오게 되는 것들. before 가 비었으면 새 파일이다. */
  private static List<String> doubts(List<String> is, String before, List<String> lost) {
    List<String> out = new ArrayList<>(is);
    lost = new ArrayList<>(lost);
    List<String> nulls = new ArrayList<>(lost);
    nulls.removeIf(l -> !AnswerNulls.missing(l));
    lost.removeAll(nulls);
    if (!nulls.isEmpty()) out.add(EiDbBundle.message("ai.act.doubt.nulls", String.join(" / ", nulls)));
    if (before.isEmpty()) out.addAll(lost);
    else if (!lost.isEmpty()) out.add(EiDbBundle.message("ai.act.doubt.lost", String.join(" / ", lost)));
    return out;
  }

  /** before 에서 after 로 고치며 빠지거나 틀린 것들. 한 줄에 한 가지. */
  private List<String> lost(Job job, In in, Work w, String before, String after, Map<String, Work> now) {
    // 쿼리는 「칼럼에 씌운 함수를 뺀다」 는 단계가 흔해, 사용자가 쓴 말만 본다.
    String told = w.path.endsWith(".xml") ? job.request : job.request + "\n" + in.task;
    List<String> lost = new ArrayList<>(watched(job, () -> AnswerLinks.unsupplied(project, changed(now), w.path, AnswerLoss.of(name(w.path), before, after, told, Set.of()))));
    if (before.isEmpty()) return lost;
    if (FRONT.matcher(w.path).matches()) lost.addAll(AiNames.bound(after, before));
    // 지우라고 한 것은 빠진 것이 아니다.
    if (Plan.removes(told)) lost.removeIf(l -> !AnswerLoss.broken(l));
    if (MapperDoc.isMapperText(before)) lost.addAll(AnswerNulls.wrong(AnswerNulls.fresh(name(w.path), before, after), AiSourceService.get(project).source()));
    return lost;
  }

  /** db: DB 에 없는 테이블 · 칼럼, source: 소스 어디에도 없는 이름. */
  private record Unknown(List<String> db, List<String> source) {
    static final Unknown NONE = new Unknown(List.of(), List.of());
  }

  /** before 에서 after 로 고치며 새로 쓴 이름 가운데 실제로 없는 것. 자바는 컴파일로 본다. */
  private Unknown unknown(Job job, In in, Work w, String before, String after, Map<String, Work> now) {
    AiSource source = AiSourceService.get(project).source();
    List<String> said = texts(now);
    said.add(job.request);
    said.add(before);
    // 뒤 단계에서 만들 이름일 수 있다.
    for (In x : later(job, in)) said.add(x.task);
    if (!w.path.endsWith(".xml")) return FRONT.matcher(w.path).matches() ? new Unknown(List.of(), AiNames.unknown(AiNames.bound(before, after), source::has, said)) : Unknown.NONE;
    if (!MapperDoc.isMapperText(after)) return Unknown.NONE;
    List<String> names = new ArrayList<>(MapperSqlScan.fresh(before, after));
    List<String> db = List.of();
    boolean read = false;
    if (job.db != null && !names.isEmpty()) {
      try {
        ChatTables.Checked c = ChatTables.check(project, job.db, List.of(MapperSqlScan.changed(before, after)));
        read = !c.used().isEmpty() || !c.wrong().isEmpty();
        db = new ArrayList<>(c.wrong());
        db.retainAll(names);
      }
      catch (SQLException e) {
        LOG.info("고친 쿼리를 DB 와 견주지 못했습니다: " + e.getMessage());
      }
    }
    List<String> absent = new ArrayList<>(read ? List.of() : AiNames.unknown(names, source::has, said));
    absent.addAll(AiNames.unknown(AiNames.properties(before, after), source::has, said));
    return new Unknown(db, absent);
  }

  private int line(Work w, String text) {
    if (text.isEmpty()) return 0;
    // 원래 문법 에러가 있던 파일이면 새로 생긴 것인지 알 수 없다.
    int was = w.origin == null || w.origin.isEmpty() ? 0 : EditState.errorLine(project, name(w.path), type(w), w.origin);
    return was > 0 ? 0 : EditState.errorLine(project, name(w.path), type(w), text);
  }

  private static com.intellij.openapi.fileTypes.FileType type(Work w) { return com.intellij.openapi.fileTypes.FileTypeManager.getInstance().getFileTypeByFileName(name(w.path)); }

  /** state 에, 계획을 세울 때의 글과 견줘 찾은 것을 더한 결과. */
  private EditState look(Job job, In in, Work w, AiEdits.Result e, EditState state, Map<String, Work> now) {
    if (e.applied() > 0) state = state.doubts(doubts(isFields(w, e.text()), w.before, lost(job, in, w, w.before, e.text(), now)));
    Unknown u = e.applied() > 0 ? unknown(job, in, w, w.before, e.text(), now) : Unknown.NONE;
    if (!w.path.endsWith(".xml")) return state.absent(u.source);
    List<String> strange = AiSql.foreign(w.before, e.text(), kind(job));
    // 읽어 둔 테이블의 칼럼은 state 에 이미 적혔다.
    for (String n : u.db) if (!state.text().contains(n)) strange.add(n);
    return state.foreign(strange).absent(u.source);
  }

  private static @Nullable DbKind kind(Job job) { return job.db == null ? null : job.db.kind; }

  private static List<String> texts(Map<String, Work> now) {
    List<String> out = new ArrayList<>();
    for (Work w : now.values()) if (w.changed()) out.add(w.after);
    return out;
  }

  private static Map<VirtualFile, String> working(Map<String, Work> now) {
    Map<VirtualFile, String> out = new HashMap<>();
    for (Work w : now.values()) if (w.file != null) out.put(w.file, w.after);
    return out;
  }

  private NewTables tables(Job job, Map<String, Work> now) {
    if (job.db == null || job.steps.isEmpty()) return NewTables.NONE;
    StringBuilder about = new StringBuilder(job.request);
    List<String> mappers = new ArrayList<>();
    boolean sql = false;
    for (Plan.Step s : job.all) {
      about.append('\n').append(s.task());
      sql |= s.path().endsWith(".xml") || s.path().endsWith(".sql");
    }
    Set<String> names = AiSource.names(about.toString());
    for (VirtualFile f : new LinkedHashSet<>(job.near)) {
      if (!"xml".equals(f.getExtension())) continue;
      Work w = now.get(f.getPath());
      String text = w != null ? w.after : ReadAction.compute(() -> MapperFiles.text(f));
      if (!MapperDoc.isMapperText(text)) continue;
      // 큰 매퍼의 모든 테이블이 아니라 수정 내용에 나온 쿼리의 테이블만. 못 고르면 전부.
      StringBuilder some = new StringBuilder();
      MapperDoc doc = MapperDoc.parse(text);
      for (MapperDoc.Node n : doc.statements) if (names.contains(String.valueOf(n.attr("id")).toLowerCase(java.util.Locale.ROOT))) some.append(text, n.start, n.end).append('\n');
      mappers.add(some.isEmpty() ? text : MapperPart.whole(some.toString(), text));
    }
    if (!sql && !ei.db.ai.AiSql.aboutDb(about.toString())) return NewTables.NONE;
    say(null, EiDbBundle.message("codeflow.new.db.reading"));
    return NewTables.read(project, new EmptyProgressIndicator(), job.db, about.toString(), mappers);
  }

  // ---------------------------------------------------------------- 빌드해 보기

  /** 고친 소스를 컴파일 · 빌드 · 테스트해 보고, 새로 생긴 에러를 AI 에게 돌려준다. 에러가 가장 적은 글을 남긴다. */
  private Outcome built(Job job, Map<String, Work> now, Map<String, EditState> found, Chat chat, BooleanSupplier stop) throws IOException, InterruptedException {
    repaired = "";
    String others = others(now);
    if (sources(now).isEmpty()) return new Outcome(others, false, true, false);
    java.util.function.Consumer<String> say = text -> say(null, text);
    TryBuild.Result r;
    List<JavacErrors.Error> first = List.of();
    try (TryBuild build = new TryBuild(project)) {
      r = build.run(sources(now), say, stop);
      // 고친 글에 남은 에러로 이어 묻고, now 에는 에러가 가장 적은 글을 둔다.
      Map<String, Work> tried = new LinkedHashMap<>(now);
      Map<String, EditState> triedStates = new HashMap<>(found);
      TryBuild.Result last = r;
      for (int round = 1; round <= FIX_ROUNDS && !last.errors().isEmpty(); round++) {
        if (stop.getAsBoolean()) throw new ProcessCanceledException();
        say(null, EiDbBundle.message("ai.act.fixing", last.errors().size(), round, FIX_ROUNDS));
        if (!fix(job, last.errors(), tried, triedStates, chat, stop)) break;
        last = build.run(sources(tried), say, stop);
        if (!last.better(r)) continue;
        now.clear();
        now.putAll(tried);
        found.clear();
        found.putAll(triedStates);
        if (first.isEmpty()) first = r.errors();
        r = last;
      }
    }
    if (stop.getAsBoolean()) throw new ProcessCanceledException();
    List<String> lines = new ArrayList<>(r.passed());
    lines.addAll(r.notes());
    if (r.old() > 0) lines.add(EiDbBundle.message("ai.act.compile.old", r.old()));
    if (!others.isEmpty()) lines.add(others);
    if (!first.isEmpty()) repaired = EiDbBundle.message("ai.act.build.fixed", String.join("\n", texts(first)));
    if (r.errors().isEmpty()) return new Outcome(String.join("\n", lines), !r.notes().isEmpty() && r.passed().isEmpty(), true, false);
    Map<String, List<String>> left = new LinkedHashMap<>();
    List<String> shown = new ArrayList<>(List.of(EiDbBundle.message("ai.act.compile.left", r.errors().size())));
    for (JavacErrors.Error e : r.errors()) left.computeIfAbsent(e.file(), k -> new ArrayList<>()).add((e.line() > 0 ? e.line() + ": " : "") + e.message());
    shown.addAll(texts(r.errors()));
    left.forEach((path, errors) -> found.computeIfPresent(path, (k, s) -> s.compile(errors)));
    shown.addAll(lines);
    return new Outcome(String.join("\n", shown), true, true, false);
  }

  private static List<String> texts(List<JavacErrors.Error> errors) {
    List<String> out = new ArrayList<>();
    for (JavacErrors.Error e : errors.subList(0, Math.min(errors.size(), ERRORS_SHOWN))) out.add(e.text());
    return out;
  }

  /** 빌드해 보고 AI 가 다시 고쳤으면 어떤 에러였는지. 고칠 것이 없었으면 빈 글. */
  public volatile String repaired = "";

  /** 「AI 대화」 답으로 고친 파일 하나. file 은 아직 없는 파일이면 null, sample 은 새 파일이 인코딩을 따를 파일. origin 은 고치기 전 글(새 파일이면 null), now 는 지금 소스의 글, after 는 고친 글. */
  public record Edit(String path, @Nullable VirtualFile file, VirtualFile sample, @Nullable String origin, String now, String after) {}

  /** 계획 없이 고친 파일들을 돌려 보고, 새로 생긴 에러를 AI 에게 고치게 한다. 작업 스레드에서 부른다. out 에는 다시 고친 파일들이 담긴다. */
  public Outcome check(String request, List<Edit> edits, @Nullable DbConfig db, String rules, AiParts.Room room, Chat chat, List<Edit> out, BooleanSupplier stop) {
    Job job = new Job(request, db);
    job.rules = rules;
    job.room = new AiParts.Room(room.total() - rules.length(), room.more());
    job.stop = stop;
    Map<String, Work> now = new LinkedHashMap<>();
    Map<String, EditState> found = new HashMap<>();
    for (Edit e : edits) {
      now.put(e.path, new Work(e.path, e.file, e.sample, e.origin, e.now, e.after));
      found.put(e.path, new EditState("", false));
      if (e.file != null) job.near.add(e.file);
    }
    Map<String, Work> first = Map.copyOf(now);
    Outcome o = ran(() -> built(job, now, found, chat, stop), stop);
    for (Work w : now.values()) {
      Work was = first.get(w.path);
      if (was == null || !was.after.equals(w.after)) out.add(new Edit(w.path, w.file, w.sample, w.origin, w.before, w.after));
    }
    return o;
  }

  /** 돌려 볼 수 있는 파일인가(자바, package.json 이 있는 화면 프로젝트의 파일). */
  public static boolean buildable(String path) { return TryBuild.covers(path); }

  /** 돌려 보지 않은 파일을 알리는 글. */
  private String others(Map<String, Work> now) {
    List<String> out = new ArrayList<>();
    for (Work w : now.values()) if (w.changed() && !TryBuild.covers(w.path)) out.add(name(w.path));
    return out.isEmpty() ? "" : EiDbBundle.message("ai.act.compile.others", String.join(", ", out));
  }

  /** 고친 파일 가운데 돌려 볼 수 있는 것들. 단계마다 적용했으면 이미 넣은 것도 처음 글과 견준다. */
  private List<TryCompile.Source> sources(Map<String, Work> now) {
    List<TryCompile.Source> out = new ArrayList<>();
    for (Work w : now.values()) {
      if (!TryBuild.covers(w.path) || w.after.equals(w.origin) || w.after.isEmpty()) continue;
      VirtualFile dir = w.sample.getParent();
      for (String at = w.path.substring(0, w.path.lastIndexOf('/')); at.contains("/"); at = at.substring(0, at.lastIndexOf('/'))) {
        VirtualFile d = LocalFileSystem.getInstance().findFileByPath(at);
        if (d == null) continue;
        dir = d;
        break;
      }
      out.add(new TryCompile.Source(w.path, w.origin == null ? null : w.file, dir, w.origin == null ? "" : w.origin, w.after));
    }
    return out;
  }

  /** 에러가 난 파일마다 한 번씩 고치게 한다. 하나라도 고쳤으면 true. */
  private boolean fix(Job job, List<JavacErrors.Error> errors, Map<String, Work> now, Map<String, EditState> found, Chat chat, BooleanSupplier stop) throws IOException, InterruptedException {
    Map<String, List<JavacErrors.Error>> byFile = new LinkedHashMap<>();
    for (JavacErrors.Error e : errors) if (!e.file().isEmpty()) byFile.computeIfAbsent(e.file(), k -> new ArrayList<>()).add(e);
    boolean any = false;
    int n = 0;
    for (Map.Entry<String, List<JavacErrors.Error>> e : byFile.entrySet()) {
      if (n++ == FIX_FILES) break;
      Work w = now.get(e.getKey());
      if (w == null) {
        VirtualFile f = LocalFileSystem.getInstance().findFileByPath(e.getKey());
        if (f == null) continue;
        w = work(f);
      }
      List<String> lines = new ArrayList<>();
      for (JavacErrors.Error one : e.getValue()) if (lines.size() < ERRORS_SHOWN) lines.add(one.text());
      any |= fix(job, w, String.join("\n", lines), e.getValue(), now, found, chat, stop, true);
    }
    return any;
  }

  /** follow 면 AI 가 원인이 다른 파일에 있다고 할 때 그 파일을 한 번 고치게 한다. */
  private boolean fix(Job job, Work w, String errors, List<JavacErrors.Error> where, Map<String, Work> now, Map<String, EditState> found, Chat chat, BooleanSupplier stop, boolean follow) throws IOException, InterruptedException {
    String shownPath = SourceFinder.path(project, w.path);
    String shown = shown(w.after, shownPath, errors + "\n" + around(w.after, where));
    if (shown == null) return false;
    Map<VirtualFile, String> working = working(now);
    String known = w.path.endsWith(".java") ? ReadAction.nonBlocking(() -> RealMethods.describe(project, w.file, errors, Set.of(), RealMethods.LIMIT)).expireWhen(project::isDisposed).executeSynchronously() : "";
    List<Plan.Step> all = job.all;
    String head = Plan.user(job.request, all, "", job.before, known, new Plan.Step("", shownPath, false, "아래 [빌드 에러] 를 고친다.", ""), "");
    List<AiChat.Message> messages = new ArrayList<>(List.of(AiChat.Message.system(Plan.system(false, job.rules, kind(job))), AiChat.Message.user(head + "\n" + Plan.errors(shownPath, errors, shown))));
    List<SourceShare.Sent> sent = new ArrayList<>();
    String answer = talk(job, null, Set.of(), messages, working, new HashSet<>(), sent, chat, stop);
    String other = Plan.other(answer);
    if (!other.isEmpty() && follow) {
      List<VirtualFile> f = ReadAction.nonBlocking(() -> new SourceFinder(project, working, job.near).files(other)).expireWhen(project::isDisposed).executeSynchronously();
      Work there = null;
      for (Work x : now.values()) if (x.path.endsWith("/" + other) || name(x.path).equals(name(other))) there = x;
      if (there == null && f.size() == 1) there = work(f.get(0));
      return there != null && !there.path.equals(w.path) && fix(job, there, errors, List.of(), now, found, chat, stop, false);
    }
    AiEdits.Result e = result(w.after, shown.equals(w.after), false, mine(job, w, now, answer, new ArrayList<>()), w, around(w.after, where));
    if (e.applied() == 0 || line(w, e.text()) > 0) return false;
    boolean planned = now.containsKey(w.path);
    Work next = w.with(e.text());
    now.put(w.path, next);
    EditState s = EditState.of(name(w.path), w.before, e, 0, NewTables.NONE, List.of());
    StringBuilder task = new StringBuilder();
    for (Plan.Step x : all) if (x.path().equals(shownPath)) task.append(x.task()).append('\n');
    In in = new In(Integer.MAX_VALUE, null, w.file, "", shownPath, false, task.toString(), "", Set.of(), Set.of());
    // 계획에 없던 파일은 사용자가 보고 체크하게 둔다.
    found.put(w.path, look(job, in, w, e, planned && !e.failed().isEmpty() || !planned ? new EditState((planned ? "" : EiDbBundle.message("ai.act.unplanned") + " · ") + s.text(), true) : new EditState(EiDbBundle.message("ai.act.fixed"), false), now));
    return true;
  }

  /** 에러가 난 줄 둘레의 글. 긴 파일에서 어느 메서드를 보일지 고른다. */
  private static String around(String text, List<JavacErrors.Error> where) {
    String[] lines = text.split("\n", -1);
    StringBuilder b = new StringBuilder();
    for (JavacErrors.Error e : where) {
      // 그 줄을 감싸는 메서드의 머리까지 거슬러 올라간다.
      for (int i = Math.min(e.line(), lines.length) - 1; i >= 0; i--) {
        if (!lines[i].matches("^(?: {2,4}|\\t)(?![\\s}@/*]).*\\(.*")) continue;
        b.append(lines[i]).append('\n');
        break;
      }
    }
    return b.toString();
  }

  // ---------------------------------------------------------------- 보여 주고 적용

  /** 그 사이 적용했거나 사용자가 고친 파일은 지금 글에서 잇는다. */
  private Map<String, Work> refreshed(Map<String, Work> base) {
    Map<String, Work> out = new LinkedHashMap<>();
    for (Work w : base.values()) {
      VirtualFile f = w.file != null ? w.file : LocalFileSystem.getInstance().findFileByPath(w.path);
      if (f == null || !f.isValid()) {
        out.put(w.path, w.file == null ? w : new Work(w.path, null, w.sample, w.origin, "", w.after));
        continue;
      }
      String text = ReadAction.compute(() -> MapperFiles.text(f));
      if (w.changed() && !text.equals(w.before) && !text.equals(w.after)) {
        String path = SourceFinder.path(project, w.path);
        onScreen(() -> {
          for (Step s : steps) if (s.path.equals(path) && s.state != State.READY && s.state != State.APPLIED) state(s, State.WARN, EiDbBundle.message("ai.act.changed"));
        });
      }
      out.put(w.path, new Work(w.path, f, w.sample, w.origin, text, text.equals(w.before) ? w.after : text));
    }
    return out;
  }

  /** 고친 파일들을 한 번에 보여 준다. at 이 있으면 그 단계의 파일을 고른 채로, 그 파일에 바뀐 것이 없으면 열지 않고 false. 사용자가 적용해야 소스가 바뀐다. done 은 적용하거나 되돌린 뒤에(남은 변경이 없으면 true). 화면 스레드에서 부른다. */
  public boolean review(@Nullable Step at, java.util.function.Consumer<Boolean> done) {
    if (open != null && open.isVisible()) {
      if (at != null && !has(rows, at.path)) return false;
      if (at != null) open.select(at.path);
      open.toFront();
      return true;
    }
    if (rows.isEmpty()) {
      List<FixReview.Edited> out = new ArrayList<>();
      List<String> texts = texts(works);
      for (Work w : works.values()) {
        if (!w.changed()) continue;
        EditState s = tied(states.getOrDefault(w.path, new EditState("", false)), ties.get(w.path)).calls(project, name(w.path), w.before, w.after, texts);
        out.add(new FixReview.Edited(new FixReview.Answer(w.file == null ? w.sample : w.file, SourceFinder.path(project, w.path), w.before, w.after, s, w.file == null ? w.path : null)));
      }
      rows = out;
    }
    if (rows.isEmpty() || at != null && !has(rows, at.path)) return false;
    List<FixReview.Edited> shown = rows;
    open = new FixReview(project, shown, () -> {
      Set<String> on = new HashSet<>();
      boolean left = false;
      for (FixReview.Edited r : shown) {
        if (r.applied) on.add(r.path);
        else left |= r.changed();
      }
      for (Step s : steps) {
        if (on.contains(s.path)) {
          s.state = State.APPLIED;
          s.note = EiDbBundle.message("codeflow.fix.review.applied");
        }
        else if (s.state == State.APPLIED && has(shown, s.path)) {
          s.state = State.MADE;
          s.note = EiDbBundle.message("ai.act.undone");
        }
      }
      changed.run();
      done.accept(!left && !on.isEmpty());
    }, true);
    if (at != null) open.select(at.path);
    open.show();
    return true;
  }

  private static boolean has(List<FixReview.Edited> rows, String path) {
    for (FixReview.Edited r : rows) if (r.path.equals(path)) return true;
    return false;
  }

  /** 적용한 파일 이름들. */
  public List<String> appliedFiles() {
    List<String> out = new ArrayList<>();
    for (FixReview.Edited r : rows) if (r.applied) out.add(r.path);
    return out;
  }

  public void close() {
    if (open != null && open.isVisible()) open.close(com.intellij.openapi.ui.DialogWrapper.CANCEL_EXIT_CODE);
    open = null;
  }

  // ---------------------------------------------------------------- 화면

  private void onScreen(Runnable r) {
    ApplicationManager.getApplication().invokeLater(() -> {
      r.run();
      changed.run();
    }, com.intellij.openapi.application.ModalityState.any(), x -> project.isDisposed());
  }

  /** 지금 하는 일. step 이 null 이면 계획 전체의 일이다. */
  public String doing = "";

  private void say(@Nullable Step step, String text) {
    onScreen(() -> {
      if (step == null) doing = text;
      else if (step.state == State.WORKING) step.note = text;
    });
  }

  private void show(Step step, List<SourceShare.Sent> sent) {
    List<SourceShare.Sent> copy = List.copyOf(sent);
    onScreen(() -> {
      step.sent.clear();
      step.sent.addAll(copy);
    });
  }

  private static void state(Step s, State state, String note) {
    s.state = state;
    s.note = note;
  }
}
