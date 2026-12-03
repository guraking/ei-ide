package kinggura.sync;

import com.intellij.dvcs.repo.Repository;
import com.intellij.openapi.application.WriteIntentReadAction;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.util.registry.Registry;
import com.intellij.openapi.vcs.AbstractVcs;
import com.intellij.openapi.vcs.AbstractVcsHelper;
import com.intellij.openapi.vcs.ProjectLevelVcsManager;
import com.intellij.openapi.vcs.history.VcsRevisionNumber;
import com.intellij.openapi.vcs.merge.MergeDialogCustomizer;
import com.intellij.openapi.vcs.merge.MergeProvider;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import git4idea.GitVcs;
import git4idea.merge.GitMergeProvider;
import git4idea.repo.GitRepository;
import git4idea.repo.GitRepositoryManager;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.util.*;

/**
 * 풀지 않은 충돌을 IntelliJ 충돌 창(3-way)으로 연다. 동기화 창 「충돌 풀기」 · 브랜치 바꾸기 · Merge Branches 가 같이 쓴다.
 *
 * Git 저장소는 상태에 따라 나눠 연다.
 *  - 머지 · 리베이스 · 체리픽 · 되돌리기 중: IntelliJ 기본 창(GitVcs 의 충돌 처리, 좌우 이름은 브랜치 · 커밋 기준).
 *  - 그 밖(Stash 를 꺼내다 남은 충돌): git 은 지금 커밋을 ours, Stash 를 theirs 로 남기는데 IntelliJ 기본 창은 이를 뒤집지 않아
 *    내가 하던 변경이 오른쪽 「서버에서 온 변경」에 보인다. IntelliJ Unstash 처럼 좌우를 뒤집어 왼쪽에 내가 하던 변경(Stash),
 *    오른쪽에 커밋된 내용을 두고 이름을 그대로 붙인다(StashCustomizer).
 * 양쪽에서 모두 지운 파일(stage 1 만 남음)은 창에 넣을 내용이 없어 git rm 으로 지운 채 푼 것으로 표시한다.
 * 디스크에 없는데 한쪽은 남긴 파일은 창에 넣을 수 없어 이름을 알린다.
 * SVN 파일은 그 폴더에 등록된 VCS(Subversion)의 충돌 처리로 연다.
 */
final class ConflictResolve {
  private static final Logger LOG = Logger.getInstance(ConflictResolve.class);
  // IntelliJ 레지스트리 키. 켜져 있으면 GitMergeProvider 가 좌우를 뒤집지 않는다(GitMergeUtil.isReverseRoot 와 같은 키).
  private static final String NO_SWAP_KEY = "git.do.not.swap.merge.conflict.sides";
  // git ls-files -u 의 stage 번호: 1 기준, 2 ours, 3 theirs(gitrevisions(7) 「:stage:path」).
  private static final String BASE_STAGE = "1";

  private ConflictResolve() {
  }

  /**
   * gitRoots 저장소의 풀지 않은 충돌과 svnFiles(SVN 충돌 파일)를 충돌 창으로 연다. EDT 에서 부른다.
   * 파일은 작업 스레드에서 git 으로 다시 읽는다(목록이 지난 새로고침 것이어도 된다). 창은 머지 중 · Stash 충돌 · SVN 차례로 하나씩 뜬다.
   * after 는 창을 모두 닫은 뒤(열 파일이 없었어도) EDT 에서 한 번 부른다.
   */
  static void open(@NotNull Project project, @NotNull Collection<File> gitRoots, @NotNull Collection<File> svnFiles, @Nullable Runnable after) {
    new Task.Backgroundable(project, SyncBundle.message("conflict.reading"), false) {
      private final List<VirtualFile> operation = new ArrayList<>();
      private final List<VirtualFile> stash = new ArrayList<>();
      private final List<VirtualFile> svn = new ArrayList<>();
      private final List<String> removed = new ArrayList<>();
      private final List<String> problems = new ArrayList<>();

      @Override
      public void run(@NotNull ProgressIndicator indicator) {
        for (File root : gitRoots) {
          try {
            collectGit(project, root, operation, stash, removed, problems);
          }
          catch (IOException e) {
            LOG.warn("충돌 파일을 읽지 못함: " + root, e);
            problems.add(root.getName() + ": " + SyncPanel.explained(SyncPanel.messageOf(e)));
          }
          catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
          }
        }
        for (File file : svnFiles) {
          VirtualFile found = LocalFileSystem.getInstance().refreshAndFindFileByIoFile(file);
          if (found != null) svn.add(found);
          else problems.add(SyncBundle.message("conflict.missing", file.getPath()));
        }
      }

      @Override
      public void onFinished() {
        if (project.isDisposed()) return;
        try {
          show(project, operation, stash, svn, removed, problems);
        }
        finally {
          if (after != null) after.run();
        }
      }
    }.queue();
  }

  /** 한 저장소의 풀지 않은 충돌을 operation(머지 등 진행 중) · stash(그 밖) 로 나눈다. 양쪽 다 지운 파일은 git rm 한다. 작업 스레드. */
  private static void collectGit(Project project, File root, List<VirtualFile> operation, List<VirtualFile> stash,
                                 List<String> removed, List<String> problems) throws IOException, InterruptedException {
    Set<String> paths = ReverseMerge.conflicts(root);
    if (paths.isEmpty()) return;
    VirtualFile vRoot = LocalFileSystem.getInstance().refreshAndFindFileByIoFile(root);
    GitRepository repo = vRoot == null ? null : GitRepositoryManager.getInstance(project).getRepositoryForRootQuick(vRoot);
    // 명령줄 git 으로 바뀐 상태(머지 시작 · stash pop)를 IntelliJ 가 아직 모를 수 있어 먼저 다시 읽는다.
    if (repo != null) repo.update();
    boolean inOperation = repo != null ? inOperation(repo.getState()) : SyncPanel.gitState(root) != null;
    for (String path : paths) {
      File file = new File(root, path);
      if (!file.exists()) {
        if (bothDeleted(SyncPanel.git(root, "ls-files", "-u", "--", path))) {
          String work = SyncPanel.beginWork(root);
          try {
            SyncPanel.git(root, "rm", "--quiet", "--", path);
          }
          finally {
            SyncPanel.endWork(work);
          }
          removed.add(root.getName() + "/" + path);
        }
        else problems.add(SyncBundle.message("conflict.missing", root.getName() + "/" + path));
        continue;
      }
      VirtualFile found = LocalFileSystem.getInstance().refreshAndFindFileByIoFile(file);
      if (found == null) problems.add(SyncBundle.message("conflict.missing", root.getName() + "/" + path));
      else (inOperation ? operation : stash).add(found);
    }
  }

  /** 머지 · 리베이스 · 체리픽 · 되돌리기 중이면 참. 보통 · 떨어진 HEAD 에서 남은 충돌은 Stash 를 꺼내다 난 것이다. */
  static boolean inOperation(Repository.State state) {
    return state != Repository.State.NORMAL && state != Repository.State.DETACHED;
  }

  /** git ls-files -u -- 경로 출력이 기준(stage 1)만 있으면 참: 양쪽에서 모두 지운 파일이다. 줄이 없으면 거짓. */
  static boolean bothDeleted(String lsFilesU) {
    boolean any = false;
    for (String line : lsFilesU.split("\n")) {
      int tab = line.indexOf('\t');
      if (tab < 0) continue;
      String[] fields = line.substring(0, tab).trim().split(" ");
      if (fields.length != 3 || !BASE_STAGE.equals(fields[2])) return false;
      any = true;
    }
    return any;
  }

  /** 모은 충돌을 창으로 연다. EDT. 아무 파일도 없으면 그 이유를 알린다. */
  private static void show(Project project, List<VirtualFile> operation, List<VirtualFile> stash, List<VirtualFile> svn,
                           List<String> removed, List<String> problems) {
    AbstractVcsHelper helper = AbstractVcsHelper.getInstance(project);
    // 충돌 창은 받기 · 저장 때 문서를 고치므로 쓰기 의도 잠금 안에서 연다.
    if (!operation.isEmpty()) {
      WriteIntentReadAction.run((Runnable) () -> helper.showMergeDialog(operation, GitVcs.getInstance(project).getMergeProvider()));
    }
    // 좌우를 뒤집은 provider 는 모든 저장소에 뒤집기가 걸리므로 Stash 충돌 파일만 넘긴다.
    if (!stash.isEmpty()) {
      WriteIntentReadAction.run((Runnable) () -> helper.showMergeDialogWithResult(stash, new GitMergeProvider(project, true), new StashCustomizer(project)));
    }
    if (!svn.isEmpty()) {
      MergeProvider provider = providerOf(project, svn.get(0));
      if (provider != null) WriteIntentReadAction.run((Runnable) () -> helper.showMergeDialog(svn, provider));
      else problems.add(SyncBundle.message("conflict.svn.unmapped", svn.get(0).getPath()));
    }
    List<String> notes = new ArrayList<>();
    if (!removed.isEmpty()) notes.add(SyncBundle.message("conflict.removed", String.join("\n", removed)));
    if (!problems.isEmpty()) notes.add(String.join("\n", problems));
    boolean none = operation.isEmpty() && stash.isEmpty() && svn.isEmpty();
    if (none && notes.isEmpty()) notes.add(SyncBundle.message("conflict.none"));
    if (!notes.isEmpty()) Messages.showWarningDialog(project, String.join("\n\n", notes), SyncBundle.message("conflict.title"));
  }

  /** file 이 든 폴더에 등록된 VCS 의 충돌 처리. 등록이 없으면 null. */
  private static @Nullable MergeProvider providerOf(Project project, VirtualFile file) {
    AbstractVcs vcs = ProjectLevelVcsManager.getInstance(project).getVcsFor(file);
    return vcs == null ? null : vcs.getMergeProvider();
  }

  /**
   * Stash 를 꺼내다 난 충돌 창의 이름. GitMergeProvider 를 뒤집어 쓰면 왼쪽이 Stash(theirs), 오른쪽이 지금 커밋(ours)이다.
   * 레지스트리로 뒤집기를 꺼 두었으면 반대이므로 이름도 바꿔 붙인다.
   */
  private static final class StashCustomizer extends MergeDialogCustomizer {
    private final Project project;
    private final boolean swapped = !Registry.is(NO_SWAP_KEY);

    StashCustomizer(Project project) {
      this.project = project;
    }

    @Override
    public @NotNull String getMultipleFileMergeDescription(@NotNull Collection<? extends VirtualFile> files) {
      return SyncBundle.message(swapped ? "conflict.stash.description" : "conflict.stash.description.noswap");
    }

    @Override
    public @NotNull String getLeftPanelTitle(@NotNull VirtualFile file) {
      return swapped ? mine() : committed(file);
    }

    @Override
    public @NotNull String getRightPanelTitle(@NotNull VirtualFile file, @Nullable VcsRevisionNumber revisionNumber) {
      return swapped ? committed(file) : mine();
    }

    private static String mine() {
      return SyncBundle.message("conflict.stash.mine");
    }

    private String committed(VirtualFile file) {
      GitRepository repo = GitRepositoryManager.getInstance(project).getRepositoryForFileQuick(file);
      String branch = repo == null ? null : repo.getCurrentBranchName();
      return branch == null ? SyncBundle.message("conflict.stash.committed") : SyncBundle.message("conflict.stash.committed.branch", branch);
    }
  }
}
