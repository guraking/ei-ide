package ei.db.mybatis;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import ei.db.EiDbBundle;
import ei.db.ai.AiChat;
import ei.db.ai.AiCuts;
import ei.db.ai.AiLinks;
import ei.db.ai.AiMarkdown;
import ei.db.ai.AiMd;
import ei.db.ai.AiMemo;
import ei.db.ai.AiRetry;
import ei.db.ai.AiRules;
import ei.db.ai.AiSource;
import ei.db.ai.AiTalks;
import ei.db.ai.AiTools;
import ei.db.ai.ide.AiSourceService;
import ei.db.ai.ide.RealMethods;
import ei.db.front.AiEdits;
import ei.db.front.JavacErrors;
import ei.db.front.Plan;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 「AI 대화」 가 파일마다 받은 코드를 그때그때 메모리의 소스에 넣고, 맞지 않는 곳 · 없는 이름 · 컴파일 에러를 찾아 준다.
 * 프로젝트의 파일은 바꾸지 않는다. 넣는 것은 사용자가 {@link AnswerFiles} 에서 한다.
 */
public final class AnswerSteps implements AiMemo.Hands, AutoCloseable {
  private static final Logger LOG = Logger.getInstance(AnswerSteps.class);
  private static final int POLL_MILLIS = 200;
  /** 이름이 같은 파일이 이보다 많으면 어느 것을 말하는지 모른다. */
  private static final int SAME_NAME = 8;
  private static final int ERRORS_SHOWN = 8;
  private static final Pattern PACKAGE = Pattern.compile("(?m)^\\s*package\\s+([\\w.]+)\\s*;");

  /** 고치거나 새로 만드는 파일 하나. file 은 새 파일이면 null, sample 은 인코딩 · 줄바꿈을 따를 파일, before 는 지금 소스의 글(새 파일이면 빈 글). */
  public record Work(String path, @Nullable VirtualFile file, VirtualFile sample, String before, String after) {
    Work with(String text) { return new Work(path, file, sample, before, text); }
    public boolean changed() { return file == null || !before.equals(after); }
    public String name() { return AnswerSteps.name(path); }
  }

  /** 컴파일해 본 결과. tried 가 아니면 돌려 볼 것이 없었거나 다 돌리지 못했다. passed 는 통과한 것, errors 는 남은 에러, notes 는 돌리지 못한 까닭. */
  public record Built(boolean tried, List<String> passed, List<String> errors, List<String> notes) {}

  /** 다 받은 뒤의 결과. outside 는 works 가운데 수정 범위 밖이라 넣지 않는 것의 경로, loose 는 어느 파일에도 넣지 못한 코드(마크다운), notes 는 AI 가 무엇을 고쳤는지 적은 줄, check 는 사용자가 볼 것. */
  public record Done(List<Work> works, Set<String> outside, String loose, List<String> notes, List<String> check, Built built) {}

  /** 답이 고치는 원본이 될 수 있는 글들. 셋은 같은 차례이고, key 는 대화에 붙인 글에만 있다. */
  private record Originals(List<AnswerWhole.Source> sources, List<VirtualFile> files, List<String> keys) {
    void add(AnswerWhole.Source s, @Nullable VirtualFile file, @Nullable String key) {
      sources.add(s);
      files.add(file);
      keys.add(key);
    }
  }

  private final Project project;
  private final Disposable parent;
  private final BooleanSupplier stop;
  private final @Nullable VirtualFile current;
  private final String request;
  /** 질문 · 정리 · 앞에서 한 말. */
  private final String talk;
  private final boolean removes;
  private final List<AiChat.Message> earlier;
  private final List<String> editable;
  private final @Nullable AiTools tools;
  private final Supplier<Set<Path>> read;
  private final Function<String, ChatTables.@Nullable Checked> db;
  private final Supplier<@Nullable AiSource> index;
  private final Consumer<String> say;

  private final Map<String, Work> work = new LinkedHashMap<>();
  /** 이번에 AI 가 고친 파일들. 앞에서 고치고 아직 넣지 않은 것은 아니다. */
  private final Set<String> touched = new LinkedHashSet<>();
  /** 대화에 붙인 쿼리 → 고친 글. */
  private final Map<String, String> pasted = new LinkedHashMap<>();
  private final Set<String> loose = new LinkedHashSet<>();
  private final Set<String> notes = new LinkedHashSet<>();
  /** 방금 넣지 못한 묶음 · 코드와, 다시 물어도 넣지 못하고 넘어간 것. */
  private List<String> failed = List.of();
  private final List<String> missed = new ArrayList<>();
  /** 넣지 못한 묶음 → 바로 위에 적은 말. */
  private final Map<String, String> heads = new HashMap<>();
  /** 앞에서 고쳤지만 그 사이 소스가 바뀌어 잇지 않은 파일의 이름. */
  private final List<String> stale = new ArrayList<>();
  /** 깨져서 넣지 않은 파일의 이름. 고쳐 쓰면 빠진다. */
  private final Set<String> torn = new LinkedHashSet<>();
  /** AI 에게 이미 알린 것. */
  private final Set<String> told = new HashSet<>();
  /** 답이 쓴, DB 에 없는 이름들. */
  private final Set<String> unreal = new LinkedHashSet<>();
  /** 이번에 받은 답을 넣기 전의 글들. */
  private final Map<String, String> step = new LinkedHashMap<>();

  private @Nullable TryBuild build;
  private TryBuild.@Nullable Result ran;
  private Map<String, Work> ranWork = Map.of();

  /**
   * start 는 앞 답에서 고치고 아직 넣지 않은 파일들, md 는 정리(없으면 빈 글), editable 은 수정 범위(없으면 빈 목록), read 는 AI 가 지금까지 읽은 파일들,
   * db 는 답의 쿼리를 DB 와 견주는 일(못 하면 null), index 는 소스 색인(없으면 null), say 는 지금 하는 일을 보이는 것.
   */
  public AnswerSteps(Project project, Disposable parent, BooleanSupplier stop, @Nullable VirtualFile current, String request, String md, List<AiChat.Message> earlier, Collection<Work> start, List<String> editable,
                     @Nullable AiTools tools, Supplier<Set<Path>> read, Function<String, ChatTables.@Nullable Checked> db, Supplier<@Nullable AiSource> index, Consumer<String> say) {
    this.project = project;
    this.parent = parent;
    this.stop = stop;
    this.current = current;
    this.request = request;
    this.earlier = List.copyOf(earlier);
    this.editable = editable;
    this.tools = tools;
    this.read = read;
    this.db = db;
    this.index = index;
    this.say = say;
    StringBuilder b = new StringBuilder(request);
    if (!md.isBlank()) b.append('\n').append(md);
    for (AiChat.Message m : earlier) if (m.role().equals("user")) b.append('\n').append(m.content());
    talk = b.toString();
    removes = Plan.removes(request) || AiMd.removes(md);
    for (Work w : start) {
      if (fresh(w)) keep(w);
      else {
        stale.add(w.name());
        AiCuts.note("앞 답", "그 사이 파일이 바뀌어 앞에서 고친 것을 잇지 않음: " + w.path());
      }
    }
  }

  /** 앞에서 멈춘 일을 잇는다: 그때 고친 파일과, 사용자가 이미 적용한 파일(applied)은 다 쓴 것이다. */
  public void resume(Collection<String> applied) {
    touched.addAll(work.keySet());
    touched.addAll(applied);
  }

  /** 지금까지 고친 것을 대화와 같이 남길 모양. */
  public List<AiTalks.Edit> edits() {
    List<AiTalks.Edit> out = new ArrayList<>();
    for (Work w : work.values()) if (w.changed()) out.add(new AiTalks.Edit(w.path(), w.sample().getPath(), w.file() == null, !inside(w.path()), false, w.before(), w.after()));
    return out;
  }

  /** 소스가 고치기 시작할 때 그대로인가. */
  public static boolean fresh(Work w) {
    if (w.file() == null) return LocalFileSystem.getInstance().findFileByPath(w.path()) == null;
    return ReadAction.compute(() -> w.file().isValid()) && MapperFiles.text(w.file()).equals(w.before());
  }

  /** stop 이 되면 기다리지 않고 ProcessCanceledException 을 던진다. */
  public static <T> T waited(Callable<T> job, BooleanSupplier stop) throws IOException, InterruptedException {
    Future<T> f = ApplicationManager.getApplication().executeOnPooledThread(job);
    while (true) {
      try {
        return f.get(POLL_MILLIS, TimeUnit.MILLISECONDS);
      }
      catch (TimeoutException e) {
        if (stop.getAsBoolean()) throw new ProcessCanceledException();
      }
      catch (ExecutionException e) {
        throw new IOException(String.valueOf(e.getCause().getMessage()), e.getCause());
      }
    }
  }

  // ── 넣어 보기 ──

  @Override
  public AiMemo.Put put(String answer, boolean fix) throws InterruptedException {
    try {
      return placed(answer, fix);
    }
    catch (ProcessCanceledException e) {
      // 멈춰도 그때까지 고친 것은 남는다.
      return new AiMemo.Put(paths(), "", "");
    }
    catch (IOException | RuntimeException e) {
      LOG.warn("답을 소스에 넣어 보지 못했습니다", e);
      AiCuts.note("실패", "답을 소스에 넣지 못해 받은 그대로 둠: " + AiChat.why(e));
      loose.add(AiEdits.unmarked(answer));
      return new AiMemo.Put(paths(), "", "");
    }
  }

  private AiMemo.Put placed(String answer, boolean fix) throws IOException, InterruptedException {
    step.clear();
    Originals from = originals(answer);
    List<String> texts = new ArrayList<>();
    for (AnswerWhole.Source s : from.sources) texts.add(s.text());
    String plain = AiEdits.unnumbered(answer, texts);
    if (!plain.equals(answer)) AiCuts.note("줄 번호", "SEARCH 에 베껴 쓴 줄 번호를 뗌");
    answer = plain;
    for (Work w : work.values()) answer = AnswerWhole.unrepeated(answer, w.before(), source(w), from.sources);
    Map<String, String> names = AnswerNew.nameless(answer, request, from.sources);
    String text = names.isEmpty() ? answer : AnswerNew.named(answer, names, from.sources);
    Map<String, AnswerApply.Made> news = created(text, from);
    Set<String> nameless = AnswerNew.nameless(text, request, from.sources).keySet();
    Set<String> fresh = new HashSet<>(news.keySet());
    fresh.addAll(nameless);
    AnswerWhole.Result r = AnswerWhole.of(text, from.sources, talk, fresh);
    Set<String> bad = new LinkedHashSet<>();
    Set<String> left = new LinkedHashSet<>(r.failed());
    for (String f : left) heads.put(f, AnswerWhole.told(text, f));
    left.removeIf(this::had);
    left.addAll(nameless);
    Set<String> done = new HashSet<>(fresh);
    for (int n = 0; n < from.sources.size(); n++) {
      AnswerWhole.Source s = from.sources.get(n);
      String now = r.after().get(n);
      if (now == null) continue;
      if (s.path() != null) commit(s.path(), from.files.get(n), now, bad);
      else {
        step.put(from.keys.get(n), s.text());
        pasted.put(from.keys.get(n), now);
      }
    }
    for (AnswerWhole.Piece p : r.pieces()) {
      if (p.source() < 0 || r.after().get(p.source()) != null) continue;
      AnswerWhole.Source s = from.sources.get(p.source());
      // 파일을 처음부터 끝까지 다시 쓴 것이다.
      if (s.path() == null || !p.was().stripTrailing().equals(s.text().stripTrailing())) continue;
      commit(s.path(), from.files.get(p.source()), p.code().stripTrailing() + "\n", bad);
      done.add(p.code());
    }
    for (AnswerApply.Made m : news.values()) {
      String code = m.code().stripTrailing() + "\n";
      Work w = work.get(m.path());
      // 방금 만든 파일을 일부만 다시 썼으면 그 부분만 바꾼다.
      if (w != null && !AnswerLoss.of(w.name(), w.after(), code).isEmpty() && !w.after().equals(code)) {
        String part = MapperDoc.isMapperText(w.after()) || w.path().endsWith(".java") ? merged(w, m.code(), w.path().endsWith(".java")) : null;
        AiCuts.note("새 파일", m.path() + (part == null ? " 을(를) 줄여 다시 써서 넣지 않음" : " 에 다시 쓴 부분만 바꿈"));
        if (part == null) {
          left.add(m.code());
          continue;
        }
        code = part;
      }
      commit(m.path(), null, m.sample(), code, bad);
    }
    unmarked(text, done, left, bad);
    imports();

    // 짚은 묶음을 답이 말없이 빠뜨렸으면 아직 넣지 못한 것이다.
    if (!fix) missed.addAll(failed);
    else {
      boolean fewer = AiEdits.blocks(text).size() < failed.stream().filter(AiEdits::marked).count();
      for (String f : failed) {
        if (left.contains(f) || resent(f, text) || had(f)) continue;
        // 묶음마다 하나씩 다시 썼으면 다르게 고쳐 쓴 것이다.
        if (fewer || !AiEdits.marked(f)) left.add(f);
        else AiCuts.note("넣지 못한 묶음", "다르게 고쳐 쓴 것으로 보고 넘김: " + f);
      }
    }
    failed = List.copyOf(left);
    for (String path : step.keySet()) torn.remove(name(path));
    torn.addAll(bad);
    for (String l : said(text)) notes.add(l);

    Map<String, String> after = after();
    List<String> lost = new ArrayList<>(lost(step, text));
    Map<String, String> origin = origin(step.keySet());
    if (!origin.equals(step) && !lost.isEmpty()) lost = new ArrayList<>(AnswerLoss.real(lost, lost(origin, text), told));
    lost.removeIf(l -> !told.add(l) && !AnswerLoss.broken(l));
    StringBuilder wrong = new StringBuilder();
    if (!bad.isEmpty()) wrong.append("괄호나 태그가 깨졌거나 줄여 쓴 코드라 소스에 넣지 않았다: ").append(String.join(", ", bad)).append("\n이 파일에서 고칠 곳은 지금 소스를 기준으로 모두 다시 쓴다.\n");
    if (!failed.isEmpty() || !lost.isEmpty()) wrong.append(AnswerWhole.again(new AnswerWhole.Result("", List.of(), List.of(), lost, failed), now(from)));
    String real = unreal(AiEdits.unmarked(r.text()));
    if (!real.isEmpty()) wrong.append(wrong.isEmpty() ? "" : "\n").append(real);
    return new AiMemo.Put(paths(), wrong.toString(), later(after));
  }

  /** 고친 파일과 붙인 쿼리(열쇠가 곧 원본이다)의 처음 글. */
  private Map<String, String> origin(Collection<String> keys) {
    Map<String, String> out = new LinkedHashMap<>();
    for (String k : keys) out.put(k, work.containsKey(k) ? work.get(k).before() : k);
    return out;
  }

  private Set<String> paths() { return new LinkedHashSet<>(touched); }

  private Map<String, String> after() {
    Map<String, String> out = new LinkedHashMap<>();
    for (Work w : work.values()) out.put(w.path(), w.after());
    return out;
  }

  private static String name(String path) { return path.substring(path.lastIndexOf('/') + 1); }

  private void commit(String path, @Nullable VirtualFile file, String now, Set<String> bad) { commit(path, file, file, now, bad); }

  /** path 의 글을 now 로 바꾼다. 깨진 글이면 그대로 두고 bad 에 이름을 적는다. */
  private void commit(String path, @Nullable VirtualFile file, @Nullable VirtualFile sample, String now, Set<String> bad) {
    Work w = work.get(path);
    String was = w != null ? w.after() : file == null ? "" : MapperFiles.text(file);
    if (AnswerLoss.spoiled(name(path), was, now)) {
      bad.add(name(path));
      AiCuts.note("깨진 코드", "소스에 넣지 않음: " + path);
      return;
    }
    step.putIfAbsent(path, was);
    touched.add(path);
    keep(w == null ? new Work(path, file, sample, was, now) : w.with(now));
  }

  private void keep(Work w) {
    work.put(w.path(), w);
    if (tools != null) tools.put(AiSourceService.get(project).source().relative(Path.of(w.path())), Path.of(w.path()), w.after());
  }

  private static AnswerWhole.Source source(Work w) { return new AnswerWhole.Source(w.name(), w.path(), w.after(), false); }

  /** 자리를 찾지 못한 묶음이 바꿀 것이, 앞에서 고친 파일에 이미 들어 있는가. */
  private boolean had(String block) {
    for (Work w : work.values()) {
      if (!AnswerWhole.put(block, heads.getOrDefault(block, ""), w.before(), source(w))) continue;
      AiCuts.note("이미 넣은 묶음", w.name() + " 에 이미 들어 있어 넘김: " + block.strip());
      return true;
    }
    return false;
  }

  /** 넣지 못한 것을 answer 가 다시 썼는가. 묶음은 한 줄이라도, 통째로 적은 코드는 줄의 절반이 같으면 다시 쓴 것이다. */
  static boolean resent(String code, String answer) {
    Set<String> now = new HashSet<>();
    for (String l : answer.split("\n")) now.add(l.strip());
    int all = 0;
    int same = 0;
    for (String l : code.split("\n")) {
      if (!WORD.matcher(l).find() || AiEdits.marked(l)) continue;
      all++;
      if (now.contains(l.strip())) same++;
    }
    return same > 0 && (AiEdits.marked(code) || same * 2 >= all);
  }

  private static final Pattern WORD = Pattern.compile("[\\w가-힣]{3}");

  /** 묶음 표시 없이 통째로 적은 메서드 · 필드 · 쿼리를 넣는다. 넣을 곳을 모르면 left 에 더한다. done 은 이미 넣은 코드들. */
  private void unmarked(String text, Set<String> done, Set<String> left, Set<String> bad) throws IOException, InterruptedException {
    String above = "";
    for (AiMarkdown.Block b : AiMarkdown.parse(text)) {
      if (!b.code()) {
        above = b.text();
        continue;
      }
      String code = b.text();
      if (code.isBlank() || done.contains(code) || left.contains(code) || AiEdits.marked(code)) continue;
      if (AnswerWhole.old(above)) {
        AiCuts.note("고치기 전 코드", "고치기 전이라고 적은 코드라 넣지 않음: " + code.lines().findFirst().orElse(""));
        continue;
      }
      boolean java = b.lang().equalsIgnoreCase("java");
      if (!java && !AnswerMerge.applicable(b.lang(), code)) {
        // 어느 파일의 것도 아닌 SQL · 명령 · 보기는 답으로 보인다.
        if (pasted.values().stream().noneMatch(p -> p.strip().equals(code.strip())) && step.keySet().stream().map(work::get).noneMatch(w -> w != null && AnswerFront.has(w.after(), code))) loose.add("```" + b.lang() + "\n" + code.stripTrailing() + "\n```");
        continue;
      }
      String head = above;
      Work w = said(head, code, java);
      String now = w == null ? null : merged(w, code, java);
      if (now != null) {
        commit(w.path(), w.file(), now, bad);
        continue;
      }
      List<VirtualFile> near = new ArrayList<>();
      for (Work x : work.values()) if (x.file() != null) near.add(x.file());
      if (current != null) near.add(current);
      List<AnswerApply.Fields> put = waited(() -> ReadAction.nonBlocking(() -> {
        AnswerApply.Fields f = java ? AnswerApply.fields(project, code, head, near) : null;
        return f != null ? List.of(f) : AnswerApply.into(project, code, head, current);
      }).withDocumentsCommitted(project).inSmartMode(project).expireWith(parent).executeSynchronously(), stop);
      Map<VirtualFile, String> texts = new LinkedHashMap<>();
      for (AnswerApply.Fields f : put) {
        Work old = work.get(f.file().getPath());
        // 앞에서 이미 고친 파일이면 고친 글에 넣는다.
        texts.put(f.file(), old == null || old.after().equals(f.before()) ? f.after() : merged(old, code, java));
      }
      if (texts.isEmpty() || texts.containsValue(null)) left.add(code);
      else for (Map.Entry<VirtualFile, String> e : texts.entrySet()) commit(e.getKey().getPath(), e.getKey(), e.getValue(), bad);
    }
  }

  /** 코드 위에 이름을 적었거나 같은 쿼리가 든, 앞에서 고친 파일. 하나로 정해지지 않으면 null. */
  private @Nullable Work said(String above, String code, boolean java) {
    List<String> names = AiLinks.files(above);
    List<Work> out = new ArrayList<>();
    for (Work w : work.values()) if (w.path().endsWith(java ? ".java" : ".xml") && names.stream().anyMatch(n -> ("/" + w.path()).endsWith("/" + n))) out.add(w);
    if (out.isEmpty() && !java) {
      Set<String> keys = AnswerMerge.parts(MapperDoc.parse(MapperPart.whole(code, null))).keySet();
      for (Work w : work.values()) if (MapperDoc.isMapperText(w.after()) && !Collections.disjoint(AnswerMerge.parts(MapperDoc.parse(w.after())).keySet(), keys)) out.add(w);
    }
    return out.size() == 1 ? out.get(0) : null;
  }

  /** w 의 고친 글에 code 를 넣은 글. 확실하지 않으면 null. */
  private @Nullable String merged(Work w, String code, boolean java) throws IOException, InterruptedException {
    if (java) return waited(() -> ReadAction.nonBlocking(() -> AnswerApply.put(project, w.after(), code)).withDocumentsCommitted(project).inSmartMode(project).expireWith(parent).executeSynchronously(), stop);
    AnswerMerge.Result r = AnswerMerge.merge(w.after(), code);
    return r.failed().isEmpty() ? r.text() : null;
  }

  /** 고친 자바 파일이 쓰는데 import 가 없는 타입 가운데 하나로 정해지는 것을 넣는다. */
  private void imports() throws IOException, InterruptedException {
    for (Work w : List.copyOf(work.values())) {
      List<String> types = unimported(w);
      if (types.isEmpty()) continue;
      List<String> full = new ArrayList<>();
      for (Work o : work.values()) {
        Matcher m = PACKAGE.matcher(o.after());
        if (o.file() == null && o.path().endsWith(".java") && types.contains(simple(o)) && m.find()) full.add(m.group(1) + "." + simple(o));
      }
      List<String> rest = new ArrayList<>(types);
      rest.removeIf(t -> full.stream().anyMatch(q -> q.endsWith("." + t)));
      if (!rest.isEmpty()) full.addAll(waited(() -> ReadAction.nonBlocking(() -> RealMethods.imports(project, w.after(), rest)).inSmartMode(project).expireWith(parent).executeSynchronously(), stop));
      if (full.isEmpty()) continue;
      AiCuts.note("import 넣음", w.name() + ": " + String.join(", ", full));
      keep(w.with(AnswerMerge.withImports(w.after(), full)));
    }
  }

  private static String simple(Work w) { return w.name().replaceFirst("\\.java$", ""); }

  /** 새로 썼는데 import 가 없고 같은 패키지에도 없는 타입들. */
  private List<String> unimported(Work w) {
    if (!w.path().endsWith(".java")) return List.of();
    String dir = w.path().substring(0, w.path().lastIndexOf('/') + 1);
    List<String> types = new ArrayList<>(AnswerLoss.unimported(w.before(), w.after()));
    types.removeIf(t -> work.containsKey(dir + t + ".java") || Files.exists(Path.of(dir + t + ".java")));
    return types;
  }

  /** 답에서 새로 만들 파일들(코드 → 파일). */
  private Map<String, AnswerApply.Made> created(String answer, Originals from) throws IOException, InterruptedException {
    List<VirtualFile> near = new ArrayList<>();
    if (current != null && current.isValid()) near.add(current);
    for (VirtualFile f : from.files) if (f != null && f.isValid()) near.add(f);
    return waited(() -> ReadAction.nonBlocking(() -> AnswerApply.made(project, answer, near)).inSmartMode(project).expireWith(parent).executeSynchronously(), stop);
  }

  /** 답이 고치는 원본이 될 수 있는 글들: 질문에 붙인 쿼리, 앞에서 고친 파일, AI 가 읽은 파일, 답에 이름을 적은 파일, 답의 쿼리가 든 매퍼, 앞 대화의 쿼리. */
  private Originals originals(String answer) throws IOException, InterruptedException {
    Set<Path> seen = read.get();
    return waited(() -> ReadAction.nonBlocking(() -> {
      Originals out = new Originals(new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
      paste(out, AnswerWhole.pasted(request));
      for (Work w : work.values()) out.add(new AnswerWhole.Source(w.name(), w.path(), w.after(), false), w.file(), null);
      Set<VirtualFile> files = new LinkedHashSet<>();
      if (current != null && current.isValid()) files.add(current);
      for (Path p : seen) {
        VirtualFile f = LocalFileSystem.getInstance().findFileByNioFile(p);
        if (f != null) files.add(f);
      }
      // 읽지 않은 파일(라우터 등)을 이름만 적고 고치는 답도 있다. 이름이 같은 파일이 여럿이면 고칠 줄이 있는 것에 들어간다.
      if (!DumbService.isDumb(project)) {
        SourceFinder finder = new SourceFinder(project, Map.of(), List.of());
        for (String path : AiLinks.files(answer)) {
          List<VirtualFile> found = finder.files(path);
          if (found.size() <= SAME_NAME) files.addAll(found);
          else AiCuts.note("이름이 같은 파일", path + " 이(가) " + found.size() + "개라 원본으로 보지 않음");
        }
        for (AiMarkdown.Block b : AiMarkdown.parse(answer)) {
          VirtualFile f = b.code() && !AiEdits.marked(b.text()) && b.text().stripLeading().startsWith("<") && AnswerMerge.applicable(b.lang(), b.text()) ? MapperFiles.of(project, b.text(), current) : null;
          if (f != null) files.add(f);
        }
      }
      for (VirtualFile f : MapperFiles.originals(project, files)) {
        String now = MapperFiles.text(f);
        if (!now.isEmpty() && !work.containsKey(f.getPath())) out.add(new AnswerWhole.Source(f.getName(), f.getPath(), now, false), f, null);
      }
      for (int n = earlier.size() - 1; n >= 0; n--) {
        AiChat.Message m = earlier.get(n);
        boolean user = m.role().equals("user");
        StringBuilder code = new StringBuilder(user ? m.content() : "");
        if (!user) for (AiMarkdown.Block b : AiMarkdown.parse(m.content())) if (b.code()) code.append(b.text()).append('\n');
        paste(out, AnswerWhole.pasted(code.toString()));
      }
      return out;
    }).expireWith(parent).executeSynchronously(), stop);
  }

  private void paste(Originals out, String query) {
    if (!query.isEmpty() && !out.keys.contains(query)) out.add(new AnswerWhole.Source(EiDbBundle.message("ai.lost.paste"), null, pasted.getOrDefault(query, query), false), null, query);
  }

  /** from 을 지금 글로. */
  private List<AnswerWhole.Source> now(Originals from) {
    List<AnswerWhole.Source> out = new ArrayList<>();
    for (int n = 0; n < from.sources.size(); n++) {
      AnswerWhole.Source s = from.sources.get(n);
      String text = s.path() == null ? pasted.getOrDefault(from.keys.get(n), s.text()) : work.containsKey(s.path()) ? work.get(s.path()).after() : s.text();
      out.add(new AnswerWhole.Source(s.name(), s.path(), text, false));
    }
    return out;
  }

  // ── 견주기 ──

  /** before(경로나 붙인 쿼리 → 글)에 있던 것 가운데 지금 글에서 빠졌거나 틀린 것들. answer 는 방금 받은 답. */
  private List<String> lost(Map<String, String> before, String answer) throws IOException, InterruptedException {
    Map<String, String> after = after();
    List<AnswerWhole.Source> was = new ArrayList<>();
    List<String> is = new ArrayList<>();
    before.forEach((key, text) -> {
      boolean file = after.containsKey(key);
      was.add(new AnswerWhole.Source(file ? name(key) : EiDbBundle.message("ai.lost.paste"), file ? key : null, text, false));
      is.add(file ? after.get(key) : pasted.get(key));
    });
    List<String> out = new ArrayList<>();
    List<AnswerNulls.Term> terms = new ArrayList<>();
    for (int n = 0; n < was.size(); n++) {
      AnswerWhole.Source s = was.get(n);
      List<String> lines = AnswerWhole.lost(n, was, is, talk + "\n" + answer);
      for (String l : s.path() == null ? lines : watched(() -> AnswerLinks.unsupplied(project, after, s.path(), lines))) out.add(s.name() + " " + l);
      if (s.path() == null || MapperDoc.isMapperText(is.get(n))) terms.addAll(AnswerNulls.fresh(s.name(), s.text(), is.get(n)));
    }
    // 지우라고 한 것은 빠진 것이 아니다.
    if (removes) out.removeIf(l -> !AnswerLoss.broken(l));
    AiSource source = terms.isEmpty() ? null : index.get();
    if (source != null) out.addAll(AnswerNulls.wrong(terms, source));
    return out;
  }

  /** 답의 쿼리가 쓴, DB 에 없는 이름을 짚어 다시 물을 글. 없거나 이미 물었으면 빈 글. */
  private String unreal(String answer) {
    ChatTables.Checked real = db.apply(answer);
    if (real == null) return "";
    unreal.removeAll(real.used());
    List<String> wrong = new ArrayList<>(real.wrong());
    unreal.addAll(wrong);
    wrong.removeIf(w -> !told.add("DB " + w));
    return AiRetry.ask(talk, List.of(), List.of(), wrong, real.columns());
  }

  /** 고친 파일끼리, 또는 고치지 않은 소스와 맞지 않는 것들. 남은 파일을 고치면 맞을 수 있다. */
  private List<String> apart(Map<String, String> after) throws IOException, InterruptedException {
    Map<String, String> before = new LinkedHashMap<>();
    for (Work w : work.values()) if (w.file() != null) before.put(w.path(), w.before());
    List<String> out = new ArrayList<>();
    watched(() -> AnswerLinks.of(project, after, after.keySet(), List.of(), talk, Map.of())).forEach((path, lines) -> {
      for (String l : lines) out.add(name(path) + " " + l);
    });
    watched(() -> AnswerLinks.mappers(project, before, after, "", current)).forEach((path, lines) -> {
      for (String l : lines) out.add(name(path) + " " + l);
    });
    if (removes) out.removeIf(l -> !AnswerLoss.broken(l));
    for (Work w : work.values()) {
      if (!w.path().endsWith(".java")) continue;
      List<String> types = unimported(w);
      if (!types.isEmpty()) out.add(w.name() + " " + AnswerLoss.NO_IMPORT + String.join(", ", types));
      for (RealMethods.Invented i : watched(() -> RealMethods.inFile(project, w.before(), w.after(), List.copyOf(after.values())))) out.add(w.name() + " 소스에 없는 메서드: " + i);
    }
    return out;
  }

  private String later(Map<String, String> after) throws IOException, InterruptedException {
    List<String> lines = apart(after);
    return lines.isEmpty() ? "" : "고친 소스끼리, 또는 프로젝트의 소스와 맞지 않는다. 이름을 지어내지 말고 있는 이름으로 고친다. 새로 필요한 것이면 그 파일에 만든다.\n- " + String.join("\n- ", lines);
  }

  /** 멈추면 하던 일도 그만두게 한다. */
  private <T> T watched(Supplier<T> job) throws IOException, InterruptedException {
    EmptyProgressIndicator watch = new EmptyProgressIndicator();
    try {
      return waited(() -> ProgressManager.getInstance().runProcess(job::get, watch), stop);
    }
    finally {
      watch.cancel();
    }
  }

  // ── 컴파일 ──

  @Override
  public String built() throws InterruptedException {
    List<TryCompile.Source> sources = sources();
    if (sources.isEmpty()) {
      // 고친 자바를 모두 되돌렸으면 앞의 에러도 없던 것이다.
      ran = null;
      ranWork = Map.of();
      return "";
    }
    try {
      if (build == null) build = new TryBuild(project);
      TryBuild.Result r = waited(() -> build.run(sources, say, stop), stop);
      boolean better = ran == null || r.better(ran) || r.steps() == ran.steps() && r.errors().size() == ran.errors().size();
      AiCuts.note("컴파일", (r.steps() == 0 && r.errors().isEmpty() ? "돌려 보지 못함" : "에러 " + r.errors().size() + "개") + (r.passed().isEmpty() ? "" : " · " + String.join(" · ", r.passed())) + (r.notes().isEmpty() ? "" : " · " + String.join(" · ", r.notes())) + (better ? "" : " · 앞의 글보다 나빠짐"));
      if (better) {
        ran = r;
        ranWork = new LinkedHashMap<>(work);
      }
      return String.join("\n", texts(r.errors()));
    }
    catch (ProcessCanceledException e) {
      return "";
    }
    catch (IOException | RuntimeException e) {
      LOG.warn("컴파일해 보지 못했습니다", e);
      AiCuts.note("실패", "컴파일해 보지 못함: " + AiChat.why(e));
      ran = new TryBuild.Result(List.of(), 0, List.of(), List.of(EiDbBundle.message("ai.act.compile.failed", AiChat.why(e))), 0);
      ranWork = new LinkedHashMap<>(work);
      return "";
    }
  }

  private static List<String> texts(List<JavacErrors.Error> errors) {
    List<String> out = new ArrayList<>();
    for (JavacErrors.Error e : errors.subList(0, Math.min(errors.size(), ERRORS_SHOWN))) out.add(e.text());
    if (errors.size() > ERRORS_SHOWN) out.add("그 밖에 " + (errors.size() - ERRORS_SHOWN) + "개");
    return out;
  }

  private boolean inside(String path) { return editable.isEmpty() || AiRules.under(path, editable); }

  private List<TryCompile.Source> sources() {
    List<TryCompile.Source> out = new ArrayList<>();
    for (Work w : work.values()) {
      if (!w.changed() || w.after().isEmpty() || !inside(w.path()) || !TryBuild.covers(w.path())) continue;
      VirtualFile dir = w.sample().getParent();
      for (String at = w.path().substring(0, w.path().lastIndexOf('/')); at.contains("/"); at = at.substring(0, at.lastIndexOf('/'))) {
        VirtualFile d = LocalFileSystem.getInstance().findFileByPath(at);
        if (d == null) continue;
        dir = d;
        break;
      }
      out.add(new TryCompile.Source(w.path(), w.file(), dir, w.before(), w.after()));
    }
    return out;
  }

  // ── 마무리 ──

  /** 지금까지 고친 것과 사용자가 볼 것. 멈춘 뒤에도 부른다. */
  public Done finish() {
    Built built = new Built(false, List.of(), List.of(), List.of());
    if (ran != null) {
      boolean same = ranWork.equals(work);
      // 마지막에 고친 글이 더 나빠졌으면 에러가 가장 적던 글로 돌린다.
      if (!same && !stop.getAsBoolean()) {
        AiCuts.note("컴파일", "에러가 가장 적던 글로 돌림");
        work.clear();
        work.putAll(ranWork);
        same = true;
      }
      built = new Built(same && ran.steps() > 0 || !ran.errors().isEmpty(), ran.passed(), texts(ran.errors()), ran.notes());
      if (!same) built = new Built(false, List.of(), List.of(), List.of());
    }
    List<Work> works = new ArrayList<>();
    Set<String> outside = new LinkedHashSet<>();
    for (Work w : work.values()) {
      if (!w.changed()) continue;
      works.add(w);
      if (!inside(w.path())) outside.add(w.path());
    }
    missed.addAll(failed);
    failed = List.of();
    missed.removeIf(this::had);
    StringBuilder rest = new StringBuilder();
    pasted.values().forEach(q -> rest.append("```").append(q.stripLeading().startsWith("<") ? "xml" : "sql").append('\n').append(q.stripTrailing()).append("\n```\n\n"));
    for (String l : loose) rest.append(l).append("\n\n");
    List<String> check = new ArrayList<>();
    Set<String> codes = new LinkedHashSet<>(missed);
    if (!codes.isEmpty()) {
      check.add(EiDbBundle.message("ai.files.missed", codes.size()));
      rest.append("**").append(EiDbBundle.message("ai.files.missed", codes.size())).append("**\n");
      for (String f : codes) rest.append('\n').append(AiEdits.marked(f) ? AnswerWhole.shown(f, "") : "```\n" + f.stripTrailing() + "\n```\n");
    }
    if (!stale.isEmpty()) check.add(EiDbBundle.message("ai.files.stale", String.join(", ", stale)));
    if (!torn.isEmpty()) check.add(EiDbBundle.message("ai.files.torn", String.join(", ", torn)));
    if (!outside.isEmpty()) check.add(EiDbBundle.message("ai.files.outside", String.join(", ", editable), String.join(", ", outside.stream().map(AnswerSteps::name).toList())));
    try {
      if (!stop.getAsBoolean()) {
        List<String> keys = new ArrayList<>(touched.stream().filter(work::containsKey).toList());
        keys.addAll(pasted.keySet());
        Map<String, String> before = origin(keys);
        check.addAll(lost(before, String.join("\n", notes)));
        check.addAll(apart(after()));
      }
    }
    catch (IOException | RuntimeException e) {
      LOG.warn("고친 소스를 견주지 못했습니다", e);
      AiCuts.note("실패", "마지막에 고친 소스를 견주지 못함: " + AiChat.why(e));
    }
    catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
    if (!unreal.isEmpty()) check.add(EiDbBundle.message("ai.files.unreal", String.join(", ", unreal)));
    return new Done(works, outside, rest.toString().strip(), List.copyOf(notes), check, built);
  }

  /** 답에서 코드 · 파일 이름만 적은 줄 · 제목을 뺀, 무엇을 고쳤는지 적은 줄들. */
  static List<String> said(String answer) {
    List<String> out = new ArrayList<>();
    for (String l : AnswerWhole.prose(answer).split("\n")) {
      String line = MARK.matcher(l.strip()).replaceFirst("").strip();
      if (line.isEmpty() || l.strip().startsWith("#") || ONLY_FILE.matcher(line).matches()) continue;
      out.add(line);
    }
    return out;
  }

  private static final Pattern MARK = Pattern.compile("^(?:[-*•]|\\d{1,2}[.)])\\s+");
  private static final Pattern ONLY_FILE = Pattern.compile("(?:\\W*(?:새 )?파일\\s*[:：]\\s*)?[`*\\s]*[^\\s`*]+\\.\\w{1,10}[`*:：\\s]*");

  @Override
  public void close() { if (build != null) build.close(); }
}
