package kinggura.sync;

import com.intellij.openapi.util.text.StringUtil;
import com.intellij.ui.ColorUtil;
import com.intellij.util.ui.NamedColorUtil;

import java.io.File;
import java.io.IOException;
import java.util.List;

/**
 * 동기화 창 우클릭 「Undo Last Git Action…」이 되돌릴 동작을 읽고 실행한다.
 *
 * 지금 브랜치의 reflog 맨 위 동작을 그 앞 위치로 돌린다. 커밋 · amend 는 커밋만 없애고 바뀐 파일은 색인에 남긴다(reset --soft).
 * 합치기 · 받기 · 리베이스 · reset · cherry-pick 은 앞 위치로 돌리되 커밋 안 한 내 변경은 지키고, 지킬 수 없으면 git 이 아무것도 바꾸지 않고 멈춘다(reset --keep).
 * HEAD reflog 맨 위가 지금 브랜치로 바꾼 체크아웃이면 앞 브랜치로 다시 바꾼다.
 * 되돌린 것도 reflog 에 남으므로 한 번 더 하면 되돌리기 전으로 돌아간다.
 * 합치기 · 리베이스 · cherry-pick · revert 가 진행 중이거나 브랜치가 없으면(detached HEAD) 하지 않는다.
 */
final class GitUndo {
  enum Mode { SOFT, KEEP, CHECKOUT }

  /**
   * 되돌릴 동작. subject 는 reflog 제목(「commit: 메시지」), when 은 그 시각, target 은 돌아갈 커밋 또는 브랜치,
   * onServer 는 없어질 커밋이 원격 추적 브랜치에 있고 서버에서 받아 온 것이 아닌지, head 는 읽을 때의 HEAD reflog 맨 위 줄(실행 직전에 같은지 본다, plan 만으로는 null).
   */
  record Plan(Mode mode, String subject, String when, String target, boolean onServer, String head) {
    Plan(Mode mode, String subject, String when, String target, boolean onServer) {
      this(mode, subject, when, target, onServer, null);
    }
  }

  // reflog 한 줄: 커밋 · 선택자(브랜치@{시각}) · 제목을 0x1f 로 나눈다(제목에 다른 문자는 다 올 수 있다).
  private static final String FIELD = "\u001f";
  private static final String REFLOG_FORMAT = "--format=%H%x1f%gd%x1f%gs";
  // git 의 상대 시각(「3 minutes ago」)은 영어라 날짜 · 시각으로 받는다.
  private static final String REFLOG_DATE = "--date=format:%Y-%m-%d %H:%M";
  private static final String[] HEAD_TOP = {"log", "-g", "-n", "1", REFLOG_DATE, REFLOG_FORMAT, "HEAD"};
  private static final String CHECKOUT_PREFIX = "checkout: moving from ";
  private static final String CHECKOUT_TO = " to ";
  private static final List<String> SOFT_PREFIXES = List.of("commit: ", "commit (amend): ");
  // 앞 위치가 없는 첫 줄(브랜치 만들기 · clone · 첫 커밋).
  private static final List<String> NO_UNDO_PREFIXES = List.of("branch: ", "clone: ", "commit (initial): ");
  // 진행 중인 합치기 · cherry-pick · revert · 리베이스를 나타내는 .git 안 파일 · 폴더.
  /** 끝나지 않은 합치기 · cherry-pick · revert · rebase · git am 이 .git 안에 남기는 파일 · 폴더. Merge Branches 도 쓴다. */
  static final List<String> IN_PROGRESS = List.of("MERGE_HEAD", "CHERRY_PICK_HEAD", "REVERT_HEAD", "rebase-merge", "rebase-apply");
  private static final int SHORT_HASH = 8;
  // 브랜치 reflog 를 위에서 몇 줄까지 읽는지. 커밋을 옮기지 않은 줄(stash 등)을 건너뛰고 앞 위치를 찾을 만큼.
  private static final int REFLOG_SCAN = 20;
  // 「rebase (finish): refs/heads/x onto <커밋>」. upstream 위로 다시 얹은(IntelliJ Update 의 rebase) 동작인지 가린다.
  private static final String REBASE_FINISH_PREFIX = "rebase (finish): ";
  private static final String ONTO = " onto ";
  // 서버에서 받아 온 동작의 reflog 제목 앞부분(pull · pull --ff-only · pull --rebase 등).
  private static final String PULL_PREFIX = "pull";
  // 「merge origin/main: Fast-forward」 · 「reset: moving to origin/main」 처럼 upstream 을 받아 들인 동작.
  private static final String MERGE_PREFIX = "merge ";
  private static final String RESET_TO_PREFIX = "reset: moving to ";
  // 작업본 바로 아래 .git 폴더 이름과 그 안에 git 이 남기는 색인 잠금 파일 이름.
  private static final String GIT_DIR = ".git";
  private static final String INDEX_LOCK = "index.lock";

  private GitUndo() {}

  /**
   * root 의 되돌릴 동작을 읽는다. 할 수 없으면 사용자에게 보일 이유를 담은 IOException. 작업 스레드에서 부른다.
   * 서로 기다릴 필요 없는 명령(.git 위치 · 브랜치 · HEAD reflog · 추적 브랜치 · 갈라진 곳)은 동시에 돌리고, 브랜치 reflog · 마지막 확인만 이어서 돌린다
   * (회사 PC 는 git 하나에 0.5초 넘게 걸려 차례로 여덟 번 띄우면 확인 창이 4초 넘게 늦다).
   */
  static Plan read(File root) throws IOException, InterruptedException {
    List<String[]> first = List.of(new String[]{"rev-parse", "--absolute-git-dir"},
                                   new String[]{"symbolic-ref", "--short", "-q", "HEAD"},
                                   HEAD_TOP,
                                   // 추적 브랜치의 커밋과 이름(rev-parse 는 --abbrev-ref 뒤의 인자만 이름으로 낸다).
                                   new String[]{"rev-parse", "@{u}", "--abbrev-ref", "@{u}"},
                                   new String[]{"merge-base", "HEAD", "@{u}"});
    // 실패해도 되는 명령(브랜치 없음 · 추적 브랜치 없음 · 커밋 없는 저장소의 HEAD reflog)은 null 로 받고, .git 위치 실패만 그대로 던진다.
    List<String> out = SyncPanel.inParallel(first, args -> {
      try {
        return SyncPanel.git(root, args);
      }
      catch (IOException e) {
        if (args == first.get(0)) throw e;
        return null;
      }
    });
    File gitDir = new File(out.get(0).trim());
    for (String name : IN_PROGRESS) {
      if (new File(gitDir, name).exists()) throw new IOException(SyncBundle.message("undo.in.progress"));
    }
    if (out.get(1) == null) throw new IOException(SyncBundle.message("undo.detached"));
    String branch = out.get(1).trim();
    if (out.get(2) == null) {
      // 아직 커밋이 없는 저장소는 되돌릴 것이 없다. 커밋이 있는데 HEAD reflog 를 못 읽었으면 다시 읽어 그 오류를 보인다.
      try {
        SyncPanel.git(root, "rev-parse", "--verify", "-q", "HEAD");
      }
      catch (IOException noCommit) {
        throw new IOException(SyncBundle.message("undo.nothing", branch));
      }
    }
    String head = out.get(2) == null ? headTop(root) : out.get(2).trim();
    String log = SyncPanel.git(root, "log", "-g", "-n", String.valueOf(REFLOG_SCAN), REFLOG_DATE, REFLOG_FORMAT, "refs/heads/" + branch).trim();
    Plan plan = plan(head, log, branch);
    if (plan == null) throw new IOException(SyncBundle.message("undo.nothing", branch));
    if (plan.mode() == Mode.CHECKOUT) {
      try {
        SyncPanel.git(root, "show-ref", "--verify", "--quiet", "refs/heads/" + plan.target());
      }
      catch (IOException notBranch) {
        throw new IOException(SyncBundle.message("undo.checkout.not.branch", plan.target()));
      }
      return new Plan(plan.mode(), plan.subject(), plan.when(), plan.target(), false, head);
    }
    // 없어질 커밋(target..HEAD) 가운데 이미 서버(@{u})에 있는 것이 있으면 알린다. 서버에서 받아 온 동작(pull 등)을 되돌리는 것은 내 PC 에서만 빠진다.
    boolean onServer = false;
    String[] upstream = out.get(3) == null ? new String[0] : out.get(3).trim().split("\n");
    String base = out.get(4);
    if (upstream.length != 2) {
      // 일부 브랜치만 받는 저장소는 git 이 @{u} 를 풀지 못한다. 설정의 추적 브랜치 가운데 받아 둔 것으로 본다.
      String name = SyncPanel.configuredUpstream(root, branch);
      if (name != null) {
        String ref = SyncPanel.REMOTES_PREFIX + name;
        upstream = new String[]{SyncPanel.refHash(root, ref), name};
        try {
          base = SyncPanel.git(root, "merge-base", "HEAD", ref);
        }
        catch (IOException unrelated) {
          base = null;
        }
      }
    }
    if (upstream.length == 2 && base != null) {
      try {
        String shared = base.trim();
        int lost = Integer.parseInt(SyncPanel.git(root, "rev-list", "--count", plan.target() + ".." + shared).trim());
        onServer = lost > 0 && !fromUpstream(plan.subject(), upstream[1].trim(), upstream[0].trim());
      }
      catch (IOException | NumberFormatException noCount) {
        onServer = false;
      }
    }
    return new Plan(plan.mode(), plan.subject(), plan.when(), plan.target(), onServer, head);
  }

  /** HEAD reflog 맨 위 한 줄. 커밋 · 체크아웃 · reset 등 HEAD 를 움직인 모든 동작이 한 줄을 더한다. */
  private static String headTop(File root) throws IOException, InterruptedException {
    return SyncPanel.git(root, HEAD_TOP).trim();
  }

  /** reflog 제목이 서버(upstream, 예: origin/main)에서 받아 온 동작인지. 그 커밋을 되돌려도 서버 커밋을 없애는 것이 아니다. */
  static boolean fromUpstream(String subject, String upstream, String upstreamHash) {
    return subject.startsWith(PULL_PREFIX)
           || subject.startsWith(MERGE_PREFIX + upstream + ":")
           || subject.startsWith(RESET_TO_PREFIX + upstream)
           || subject.startsWith(REBASE_FINISH_PREFIX) && subject.endsWith(ONTO + upstreamHash);
  }

  /**
   * headTop 은 HEAD reflog 맨 위 한 줄, branchLog 는 지금 브랜치 reflog 위 두 줄(REFLOG_FORMAT).
   * 체크아웃으로 이 브랜치에 막 왔으면 앞 브랜치로, 아니면 브랜치 reflog 두 번째 줄의 커밋으로 돌린다. 돌아갈 곳이 없으면 null. onServer 는 거짓으로 둔다.
   */
  static Plan plan(String headTop, String branchLog, String branch) {
    String[] head = headTop.split(FIELD, -1);
    if (head.length == 3 && head[2].startsWith(CHECKOUT_PREFIX) && head[2].endsWith(CHECKOUT_TO + branch)) {
      String from = head[2].substring(CHECKOUT_PREFIX.length(), head[2].length() - (CHECKOUT_TO + branch).length());
      if (from.isEmpty() || from.equals(branch)) return null;
      return new Plan(Mode.CHECKOUT, head[2], whenOf(head[1]), from, false);
    }
    String[] lines = branchLog.split("\n");
    // 커밋을 옮기지 않은 줄(stash · Shelve 가 남기는 「reset: moving to HEAD」 등)은 되돌릴 것이 없어 건너뛴다.
    int at = 0;
    while (at + 1 < lines.length && lines[at].split(FIELD, -1)[0].equals(lines[at + 1].split(FIELD, -1)[0])) at++;
    if (lines.length < at + 2) return null;
    String[] top = lines[at].split(FIELD, -1);
    String[] before = lines[at + 1].split(FIELD, -1);
    if (top.length != 3 || before.length != 3) return null;
    for (String prefix : NO_UNDO_PREFIXES) {
      if (top[2].startsWith(prefix)) return null;
    }
    Mode mode = Mode.KEEP;
    for (String prefix : SOFT_PREFIXES) {
      if (top[2].startsWith(prefix)) mode = Mode.SOFT;
    }
    return new Plan(mode, top[2], whenOf(top[1]), before[0], false);
  }

  /** 「main@{2026-10-28 22:10}」에서 시각. 형식이 다르면 그대로. */
  static String whenOf(String selector) {
    int open = selector.indexOf("@{");
    return open >= 0 && selector.endsWith("}") ? selector.substring(open + 2, selector.length() - 1) : selector;
  }

  /** 확인 창 글(HTML). 이미 서버에 있는 커밋을 없애면 오류 색으로 알린다. */
  static String confirmText(String repoName, Plan plan) {
    String target = StringUtil.escapeXmlEntities(plan.mode() == Mode.CHECKOUT ? plan.target() : StringUtil.first(plan.target(), SHORT_HASH, false));
    String key = switch (plan.mode()) {
      case SOFT -> "undo.confirm.soft";
      case KEEP -> "undo.confirm.keep";
      case CHECKOUT -> "undo.confirm.checkout";
    };
    StringBuilder text = new StringBuilder("<html>")
      .append(SyncBundle.message("undo.confirm.last", StringUtil.escapeXmlEntities(repoName), StringUtil.escapeXmlEntities(plan.subject()),
                                 StringUtil.escapeXmlEntities(plan.when())))
      .append("<br><br>").append(SyncBundle.message(key, target));
    if (plan.onServer()) {
      text.append("<br><br><font color=\"").append(ColorUtil.toHtmlColor(NamedColorUtil.getErrorForeground())).append("\">")
        .append(SyncBundle.message("undo.confirm.server")).append("</font>");
    }
    return text.append("</html>").toString();
  }

  /** plan 을 실행하고 알림 글을 돌려준다. reset --keep 이 내 변경과 겹쳐 멈추면 이유를 붙인 IOException(작업본은 그대로). 작업 스레드에서 부른다. */
  static String run(File root, Plan plan) throws IOException, InterruptedException {
    // 확인 창이 떠 있는 동안 커밋 · 받기 · 체크아웃이 있었으면 그 동작까지 되돌리지 않게 멈춘다.
    if (plan.head() != null && !plan.head().equals(headTop(root))) throw new IOException(SyncBundle.message("undo.changed", root.getName()));
    switch (plan.mode()) {
      case SOFT -> SyncPanel.git(root, "reset", "--soft", plan.target());
      // 커밋 되돌리기(reset --soft)를 다시 되돌릴 때처럼 색인 · 작업본이 이미 target 과 같으면 --soft 로 충분하다.
      // --keep 은 이때도 target 과 HEAD 사이에 바뀐 파일을 내 변경으로 보고 멈춘다.
      case KEEP -> {
        if (matches(root, plan.target())) SyncPanel.git(root, "reset", "--soft", plan.target());
        else keep(root, plan.target());
      }
      case CHECKOUT -> withLockHint(root, () -> SyncPanel.git(root, SyncPanel.GIT_LONG_TIMEOUT_SEC, "checkout", plan.target()));
    }
    return SyncBundle.message("undo.done", root.getName(), plan.subject());
  }

  /** reset --keep. 내 변경과 겹쳐 git 이 멈추면 이유를 앞에 붙인다(작업본은 그대로). */
  private static void keep(File root, String target) throws IOException, InterruptedException {
    try {
      SyncPanel.git(root, SyncPanel.GIT_LONG_TIMEOUT_SEC, "reset", "--keep", target);
    }
    catch (IOException e) {
      throw new IOException(SyncBundle.message("undo.keep.failed") + "\n\n" + lockHint(root, e.getMessage()));
    }
  }

  private interface GitStep {
    String run() throws IOException, InterruptedException;
  }

  /** step 이 실패하면 남은 .git/index.lock 안내를 붙여 다시 던진다. */
  private static void withLockHint(File root, GitStep step) throws IOException, InterruptedException {
    try {
      step.run();
    }
    catch (IOException e) {
      throw new IOException(lockHint(root, e.getMessage()), e);
    }
  }

  /**
   * 시간 초과로 끊긴 git 은 .git 폴더의 index.lock 을 남겨 다음 git 이 모두 멈춘다. 그 파일이 남았으면 지우는 법을 오류 끝에 붙인다.
   * .git 폴더는 git 에 물어 연결 작업본(worktree) · 하위 모듈도 맞게 찾는다. 물을 수 없으면 root/.git 을 본다.
   * 다른 git 이 아직 쓰고 있을 수 있어 직접 지우지 않는다.
   */
  static String lockHint(File root, String message) throws InterruptedException {
    File gitDir;
    try {
      gitDir = new File(SyncPanel.git(root, "rev-parse", "--absolute-git-dir").trim());
    }
    catch (IOException notRepo) {
      gitDir = new File(root, GIT_DIR);
    }
    File lock = new File(gitDir, INDEX_LOCK);
    return lock.isFile() ? message + "\n\n" + SyncBundle.message("undo.index.lock", lock.getPath()) : message;
  }

  /** 색인과 작업본(추적 중인 파일)이 커밋 target 과 같은가. */
  private static boolean matches(File root, String target) throws InterruptedException {
    try {
      SyncPanel.git(root, "diff", "--cached", "--quiet", target);
      SyncPanel.git(root, "diff", "--quiet");
      return true;
    }
    catch (IOException different) {
      return false;
    }
  }
}
