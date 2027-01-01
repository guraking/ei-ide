package ei.db.mybatis;

import com.intellij.diff.DiffContentFactory;
import com.intellij.diff.DiffManager;
import com.intellij.diff.requests.SimpleDiffRequest;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.WriteIntentReadAction;
import com.intellij.openapi.command.CommandProcessor;
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.fileTypes.FileTypeManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.util.Disposer;
import ei.db.EiDbBundle;
import ei.db.ai.AiCuts;
import ei.db.ai.AiTalks;
import ei.db.front.Hunks;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

/** 「AI 대화」 의 답 하나가 고친 파일들: Diff 로 보고, 한 번에 넣고, 되돌린다. 화면 스레드에서 쓴다. */
public final class AnswerFiles {
  /** 대화에 보일 한 줄. more · less 는 더한 줄과 뺀 줄의 수, fresh 는 새 파일, outside 는 수정 범위 밖이라 넣지 않는 파일. */
  public record Row(String path, String name, String shown, int more, int less, boolean fresh, boolean outside, boolean applied) {}

  private final Project project;
  private final Set<String> outside;
  private final Runnable changed;
  private final Map<String, AnswerSteps.Work> works = new LinkedHashMap<>();
  private final Map<String, FixReview.Edited> rows = new HashMap<>();
  private final List<FixReview.Edited> inside = new ArrayList<>();
  private final List<BooleanSupplier> undos = new ArrayList<>();
  /** 「기존 코드 주석 처리」 를 한 파일 → 주석을 남기기 전과 남긴 뒤의 글. */
  private final Map<FixReview.Edited, String[]> kept = new HashMap<>();
  private @Nullable FixReview open;
  /** 이어서 고치는 중이라 여기서는 보기만 한다. */
  private boolean locked;
  /** 새 목록이 나왔거나 새 대화를 열었다. 이미 넣은 것을 되돌리는 일만 된다. */
  private boolean retired;

  /** applied 는 앞서 이미 넣은 파일의 경로(되돌리기는 없다), changed 는 넣거나 되돌린 뒤에 할 일. */
  public AnswerFiles(Project project, List<AnswerSteps.Work> all, Set<String> outside, Set<String> applied, Runnable changed) {
    this.project = project;
    this.outside = Set.copyOf(outside);
    this.changed = changed;
    for (AnswerSteps.Work w : all) {
      works.put(w.path(), w);
      if (outside.contains(w.path())) continue;
      int[] n = count(w.before(), w.after());
      EditState state = new EditState(EiDbBundle.message("ai.files.count", n[0], n[1]), false);
      int line = EditState.errorLine(project, w.name(), type(w), w.after());
      if (line > 0) state = new EditState(EiDbBundle.message("codeflow.new.state.error", line), true);
      FixReview.Edited e = new FixReview.Edited(new FixReview.Answer(w.sample(), SourceFinder.path(project, w.path()), w.before(), w.after(), state, w.file() == null ? w.path() : null));
      e.applied = applied.contains(w.path());
      rows.put(w.path(), e);
      inside.add(e);
    }
  }

  private static FileType type(AnswerSteps.Work w) { return w.file() == null ? FileTypeManager.getInstance().getFileTypeByFileName(w.name()) : w.file().getFileType(); }

  /** 더한 줄과 뺀 줄의 수. 줄 끝 빈칸이 다른 것도 센다. */
  public static int[] count(String before, String after) {
    int more = 0;
    int less = 0;
    if (before.isEmpty()) return new int[]{(int)after.lines().count(), 0};
    for (Hunks.Change c : AnswerWhole.changes(before, after)) {
      less += c.toA() - c.fromA();
      more += c.toB() - c.fromB();
    }
    return new int[]{more, less};
  }

  public List<Row> rows() {
    List<Row> out = new ArrayList<>();
    for (AnswerSteps.Work w : works.values()) {
      FixReview.Edited e = rows.get(w.path());
      int[] n = count(w.before(), e == null ? w.after() : e.after.getText());
      out.add(new Row(w.path(), w.name(), SourceFinder.path(project, w.path()), n[0], n[1], w.file() == null, e == null, e != null && e.applied));
    }
    return out;
  }

  /** 아직 넣지 않은 파일들. 비교 창에서 사용자가 더 고쳤으면 그 글이다. */
  public List<AnswerSteps.Work> left() {
    List<AnswerSteps.Work> out = new ArrayList<>();
    for (AiTalks.Edit e : edits()) if (!e.applied()) out.add(works.get(e.path()).with(e.after()));
    return out;
  }

  /** 대화와 같이 남길 모양. 주석으로 남긴 기존 코드는 넣은 파일에만 있다. */
  public List<AiTalks.Edit> edits() {
    List<AiTalks.Edit> out = new ArrayList<>();
    for (AnswerSteps.Work w : works.values()) {
      FixReview.Edited e = rows.get(w.path());
      out.add(new AiTalks.Edit(w.path(), w.sample().getPath(), w.file() == null, e == null, e != null && e.applied, w.before(), e == null ? w.after() : said(e)));
    }
    return out;
  }

  private String said(FixReview.Edited e) {
    String now = e.after.getText();
    String[] both = e.applied ? null : kept.get(e);
    return both != null && now.equals(both[1]) ? both[0] : now;
  }

  /** 여기서 넣을 수 있는 것이 남았는가. */
  public boolean ready() { return !locked && !retired && inside.stream().anyMatch(e -> !e.applied && e.changed()); }

  /** 아직 넣지 않은 파일에 바꾸거나 빼는 줄, 곧 주석으로 남길 기존 코드가 있는가. */
  public boolean replaces() { return ready() && inside.stream().anyMatch(e -> !e.applied && e.create == null && count(e.before, e.after.getText())[1] > 0); }

  /** 여기서 되돌릴 수 있는 것이 있는가. */
  public boolean applied() { return !locked && (!undos.isEmpty() || open != null && !open.undos.isEmpty()); }

  /** 고치기 전과 후를 나란히 연다. */
  public void diff(String path) {
    WriteIntentReadAction.run(() -> {
      if (!locked && !retired && rows.containsKey(path)) {
        review().select(rows.get(path).path);
        show(review());
        return;
      }
      AnswerSteps.Work w = works.get(path);
      String after = rows.containsKey(path) ? rows.get(path).after.getText() : w.after();
      DiffContentFactory f = DiffContentFactory.getInstance();
      DiffManager.getInstance().showDiff(project, new SimpleDiffRequest(SourceFinder.path(project, path), f.create(project, w.before(), type(w)), f.create(project, after, type(w)),
                                                                        EiDbBundle.message("codeflow.fix.review.before"), EiDbBundle.message("codeflow.fix.review.after")));
    });
  }

  /** 모두 소스에 넣는다. keep 이면 기존 코드를 주석으로 남긴다. 살펴볼 것이 있거나 넣지 못한 파일이 있으면 비교 창을 열어 보인다. */
  public void apply(boolean keep) {
    WriteIntentReadAction.run(() -> {
      plain();
      List<String> bare = keep ? keep() : List.of();
      if (!bare.isEmpty() && Messages.showYesNoDialog(project, EiDbBundle.message("ai.files.bare", String.join(", ", bare)), EiDbBundle.message("ai.put.keep"), Messages.getWarningIcon()) != Messages.YES) {
        plain();
        return;
      }
      FixReview r = review();
      boolean look = false;
      for (FixReview.Edited e : inside) {
        look |= !e.applied && e.bad;
        e.on = !e.applied && !e.bad && e.changed();
      }
      if (!look) {
        r.doOKAction();
        for (FixReview.Edited e : inside) look |= !e.applied && e.changed();
      }
      if (look && r == open) show(r);
    });
  }

  /** 이미 열려 있으면 자리와 크기를 그대로 둔다. */
  private static void show(FixReview r) {
    if (r.isVisible()) r.toFront();
    else r.show();
  }

  /** 기존 코드를 주석으로 남긴다. 돌려주는 것은 바꾸는 줄이 있는데 주석을 넣을 수 없는 파일의 이름들. */
  private List<String> keep() {
    List<String> bare = new ArrayList<>();
    for (FixReview.Edited e : inside) {
      // 남은 것은 주석을 남긴 뒤에 사용자가 더 고친 글이다.
      if (e.applied || e.create != null || kept.containsKey(e)) continue;
      String now = e.after.getText();
      String text = AnswerKeep.of(e.name(), e.before, now);
      if (text == null) {
        AiCuts.note("기존 코드 주석", "주석을 넣을 수 없는 자리라 남기지 못함: " + e.path);
        if (count(e.before, now)[1] > 0) bare.add(e.name());
      }
      else if (!text.equals(now)) {
        kept.put(e, new String[]{now, text});
        set(e, text);
      }
    }
    return bare;
  }

  /** 아직 넣지 않은 파일에서 주석으로 남긴 기존 코드를 뺀다. 그 뒤 사용자가 더 고친 글은 그대로 둔다. */
  private void plain() {
    for (FixReview.Edited e : inside) {
      if (e.applied) continue;
      String[] both = kept.get(e);
      if (both == null || !e.after.getText().equals(both[1])) continue;
      kept.remove(e);
      set(e, both[0]);
    }
  }

  private static void set(FixReview.Edited e, String text) {
    CommandProcessor.getInstance().runUndoTransparentAction(() -> ApplicationManager.getApplication().runWriteAction(() -> e.after.setText(text)));
  }

  /** 넣은 것을 모두 고치기 전으로 돌린다. */
  public void undo() {
    WriteIntentReadAction.run(() -> {
      if (open != null) undos.addAll(open.undos);
      if (open != null) open.undos.clear();
      while (!undos.isEmpty() && undos.getLast().getAsBoolean()) undos.removeLast();
      plain();
      changed.run();
    });
  }

  /** locked 면 여기서는 보기만 한다. 열린 비교 창은 닫는다. */
  public void lock(boolean locked) {
    this.locked = locked;
    if (locked && open != null) open.close(FixReview.CANCEL_EXIT_CODE);
  }

  /** 새 목록이 나왔거나 새 대화를 열었다. */
  public void retire() {
    retired = true;
    lock(true);
    locked = false;
  }

  private FixReview review() {
    if (open != null) return open;
    FixReview r = new FixReview(project, inside, changed, true);
    open = r;
    Disposer.register(r.getDisposable(), () -> {
      undos.addAll(r.undos);
      if (open == r) open = null;
      // 창에서 더 고치고 넣지 않은 것도 대화와 같이 남긴다.
      if (!project.isDisposed()) changed.run();
    });
    return r;
  }
}
