package kinggura.sync;

import com.intellij.notification.NotificationAction;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.project.Project;
import com.intellij.util.concurrency.AppExecutorUtil;
import git4idea.GitLocalBranch;
import git4idea.GitRemoteBranch;
import git4idea.repo.GitBranchTrackInfo;
import git4idea.repo.GitRepository;
import git4idea.repo.GitRepositoryChangeListener;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 브랜치가 이름이 다른 서버 브랜치를 따라가면(예: 내 브랜치 → origin/develop) 알리고 「바로잡기」를 준다.
 * IntelliJ 「New Branch from 'origin/develop'」 은 git checkout -b 이름 origin/develop 이라 git 이 origin/develop 을 따라가게 만들고,
 * IntelliJ Push 는 따라가는 브랜치로 올린다. 그래서 내 브랜치를 Push 하면 develop 으로 간다. develop 이 앞서 있으면 거절되고,
 * 받아 합치라는 창에서 develop 이 통째로 들어와 충돌이 난다. 앞서 있지 않으면 내 커밋이 develop 에 바로 올라간다.
 *
 * 저장소 정보가 바뀔 때마다(처음 읽을 때 · 브랜치 전환 · 설정 변경) IntelliJ 가 읽어 둔 정보로만 본다. git 을 띄우지 않는다.
 * 대소문자만 다른 이름(Feature/ ↔ feature/)은 같은 브랜치로 본다. 윈도우에서는 둘을 따로 둘 수 없다.
 * 로컬 브랜치를 따라가는 브랜치(원격 「.」)는 일부러 그렇게 둔 것이라 보지 않는다.
 * 같은 (저장소, 브랜치, 따라가는 브랜치)는 IDE 를 끌 때까지 한 번만 알린다. 켤 때 저장소마다 따로 오는 알림은 GATHER_MS 동안 모아 풍선 하나로 보인다.
 * 보이기 직전과 바로잡기 직전에 다시 읽어, 그 사이 맞춰진 브랜치는 뺀다(예: branch.autoSetupMerge=inherit 인 PC 에서 Moa 새 브랜치가 push -u 하기 전).
 * 저장소 설정 파일은 바로잡기를 누를 때만 바꾼다.
 */
public final class WrongUpstream implements GitRepositoryChangeListener {
  private static final Logger LOG = Logger.getInstance(WrongUpstream.class);
  private static final String REMOTES = "refs/remotes/";
  /** git 이 로컬 브랜치를 따라갈 때 적는 원격 이름. */
  private static final String LOCAL_REMOTE = ".";
  /** 저장소 알림을 모아 한 번에 보이기까지 기다리는 시간(ms). 켤 때 저장소 정보는 저장소마다 따로 읽힌다. */
  private static final long GATHER_MS = 2000;

  /** 알릴 저장소와 그때의 브랜치. 바로잡기는 지금 브랜치가 아니어도 이 브랜치를 고친다. */
  private record Item(GitRepository repository, String local) {}

  private final Project project;
  // 알린 저장소 경로 · 브랜치 · 따라가는 서버 브랜치. 알림은 작업 스레드에서 동시에 올 수 있다.
  private final Set<String> notified = ConcurrentHashMap.newKeySet();
  // 풍선에 모을 것. 열쇠는 notified 와 같다.
  private final Map<String, Item> pending = new ConcurrentHashMap<>();
  private final AtomicBoolean scheduled = new AtomicBoolean();

  public WrongUpstream(Project project) {
    this.project = project;
  }

  /** 내 브랜치와 따라가는 서버 브랜치(원격 이름을 뺀 것)의 이름이 대소문자를 무시하고도 다르면 true. */
  static boolean wrong(String local, String tracked) {
    return !local.equalsIgnoreCase(tracked);
  }

  /** 받아 둔 서버 브랜치(원격 이름을 뺀 것) 가운데 내 브랜치와 같은 이름. 철자가 같은 것 → 대소문자만 다른 것 → 없으면 null. */
  static String sameName(String local, List<String> remoteBranches) {
    String folded = null;
    for (String name : remoteBranches) {
      if (name.equals(local)) return name;
      if (folded == null && name.equalsIgnoreCase(local)) folded = name;
    }
    return folded;
  }

  /** local 이 이름이 다른 서버 브랜치를 따라가면 그 따라가기 정보, 아니면 null. IntelliJ 가 읽어 둔 정보만 본다. */
  private static @Nullable GitBranchTrackInfo wrongTrack(GitRepository repository, String local) {
    GitBranchTrackInfo track = repository.getBranchTrackInfo(local);
    if (track == null || LOCAL_REMOTE.equals(track.getRemote().getName())) return null;
    return wrong(local, track.getRemoteBranch().getNameForRemoteOperations()) ? track : null;
  }

  @Override
  public void repositoryChanged(@NotNull GitRepository repository) {
    if (project.isDisposed()) return;
    GitLocalBranch local = repository.getCurrentBranch();
    if (local == null) return;
    GitBranchTrackInfo track = wrongTrack(repository, local.getName());
    if (track == null) return;
    String key = repository.getRoot().getPath() + "\n" + local.getName() + "\n" + track.getRemoteBranch().getName();
    if (!notified.add(key)) return;
    pending.put(key, new Item(repository, local.getName()));
    if (scheduled.compareAndSet(false, true)) {
      AppExecutorUtil.getAppScheduledExecutorService().schedule(this::show, GATHER_MS, TimeUnit.MILLISECONDS);
    }
  }

  /** 모은 것을 풍선 하나로 보인다. 작업 스레드에서 돈다. */
  private void show() {
    // 먼저 풀어 둔다. 이 뒤에 온 것은 새로 예약되거나 이번에 함께 보인다.
    scheduled.set(false);
    List<Item> items = new ArrayList<>();
    List<String> lines = new ArrayList<>();
    for (String key : new ArrayList<>(pending.keySet())) {
      Item item = pending.remove(key);
      if (item == null) continue;
      GitBranchTrackInfo track = wrongTrack(item.repository(), item.local());
      if (track == null) continue;
      items.add(item);
      lines.add(SyncBundle.message("upstream.line", item.repository().getRoot().getName(), item.local(), track.getRemoteBranch().getName()));
    }
    if (items.isEmpty() || project.isDisposed()) return;
    SyncPanel.balloon(project, false, SyncBundle.message("upstream.wrong.title"), SyncBundle.message("upstream.wrong", String.join("\n", lines)),
                      NotificationAction.createSimpleExpiring(SyncBundle.message("upstream.fix"),
                                                              () -> ApplicationManager.getApplication().executeOnPooledThread(() -> fix(items))));
  }

  /**
   * 작업 스레드에서 부른다. 같은 원격에 받아 둔 같은 이름 브랜치가 있으면 그것을 따라가게 하고, 없으면 따라가기를 푼다.
   * 푼 브랜치는 다음 Push 때 IntelliJ 가 같은 이름 새 브랜치로 올리며 따라가기를 다시 맞춘다(GitPushTarget.shouldSetUpstream).
   * 누르기 전에 이미 맞춰진 브랜치는 건너뛴다. 결과는 풍선 하나(실패가 있으면 오류 풍선 하나 더)로 알린다.
   */
  private void fix(List<Item> items) {
    List<String> done = new ArrayList<>();
    List<String> failed = new ArrayList<>();
    for (Item item : items) {
      GitRepository repository = item.repository();
      String local = item.local();
      File root = new File(repository.getRoot().getPath());
      try {
        GitBranchTrackInfo track = wrongTrack(repository, local);
        if (track == null) continue;
        String remote = track.getRemote().getName();
        List<String> names = new ArrayList<>();
        for (GitRemoteBranch branch : repository.getBranches().getRemoteBranches()) {
          if (branch.getRemote().getName().equals(remote)) names.add(branch.getNameForRemoteOperations());
        }
        String target = sameName(local, names);
        // 전체 참조 이름으로 준다. 「origin/x」 라는 내 브랜치가 따로 있어도 헷갈리지 않는다.
        if (target != null) SyncPanel.git(root, "branch", "--set-upstream-to=" + REMOTES + remote + "/" + target, local);
        else SyncPanel.git(root, "branch", "--unset-upstream", local);
        repository.update();
        done.add(target != null ? SyncBundle.message("upstream.line", root.getName(), local, remote + "/" + target)
                                : SyncBundle.message("upstream.unset.line", root.getName(), local));
      }
      catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        return;
      }
      catch (IOException | RuntimeException e) {
        LOG.warn("따라가는 브랜치 바로잡기 실패 [" + root.getName() + "] " + local, e);
        failed.add(SyncBundle.message("upstream.failed.line", root.getName(), local, String.valueOf(e.getMessage())));
      }
    }
    if (project.isDisposed()) return;
    String title = SyncBundle.message("upstream.wrong.title");
    if (!failed.isEmpty()) SyncPanel.balloon(project, true, title, SyncBundle.message("upstream.failed", String.join("\n", failed)));
    if (!done.isEmpty()) SyncPanel.balloon(project, false, title, SyncBundle.message("upstream.fixed", String.join("\n", done)));
    else if (failed.isEmpty()) SyncPanel.balloon(project, false, title, SyncBundle.message("upstream.nothing"));
  }
}
