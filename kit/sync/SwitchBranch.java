package kinggura.sync;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionPlaces;
import com.intellij.openapi.actionSystem.ActionUiKind;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.ex.ActionUtil;
import com.intellij.openapi.actionSystem.impl.SimpleDataContext;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.openapi.vcs.VcsNotifier;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.wm.WindowManager;
import com.intellij.ui.CheckBoxList;
import com.intellij.ui.ColoredListCellRenderer;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.JBSplitter;
import com.intellij.ui.ScreenUtil;
import com.intellij.ui.ScrollingUtil;
import com.intellij.ui.SearchTextField;
import com.intellij.ui.SimpleTextAttributes;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBList;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.util.ui.FormBuilder;
import git4idea.GitLocalBranch;
import git4idea.GitUtil;
import git4idea.repo.GitRemote;
import git4idea.GitRemoteBranch;
import git4idea.branch.GitBrancher;
import git4idea.repo.GitRepository;
import git4idea.repo.GitRepositoryManager;
import git4idea.validators.GitRefNameValidator;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.DefaultListModel;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.ListSelectionModel;
import javax.swing.event.DocumentEvent;
import java.awt.Dimension;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * 「브랜치 바꾸기」: 상단 브랜치 단추(Moa 는 kit/git-widget 손질로 이 동작을 부른다) · Git 메뉴에서 연다.
 * 찾기 칸 + 브랜치 목록 하나(내 브랜치와 서버에만 있는 브랜치를 한 줄씩), 저장소가 둘 이상이면 아래에 바꿀 저장소 체크 목록.
 * 두 번 누르기 · Enter 는 「바꾸기」. 바꾸기는 IntelliJ GitBrancher.checkout 이 한다(서버에만 있는 브랜치는 같은 이름의 추적 브랜치를 만든다).
 * 그래서 브랜치마다 열린 편집기 탭을 기억했다 되살리는 IntelliJ 기능(VcsConfiguration.RELOAD_CONTEXT, BranchContextTracker)이 그대로 돈다.
 * 고른 저장소에 커밋 안 한 변경이 있으면 「넣어 두고 바꾸기(Stash) · 가지고 바꾸기 · 그만두기」를 묻는다.
 * 넣어 둔 변경은 STASH_PREFIX 이름표로 남고, 그 브랜치로 돌아오면 꺼낼지 묻는다.
 * 찾기 칸에 친 이름의 브랜치가 고른 저장소 어디에도 없으면 맨 위에 「새 브랜치 만들기」 줄이 생긴다(create).
 */
public class SwitchBranch extends AnAction implements DumbAware {
  private static final Logger LOG = Logger.getInstance(SwitchBranch.class);
  /** IntelliJ 원래 브랜치 목록 창(「전체 메뉴…」). */
  private static final String STOCK_BRANCHES_ACTION = "Git.Branches";
  // git stash push -m 이름표. git 이 앞에 「On <브랜치>: 」를 붙인다. 영어로 두어 명령줄 글자 변환을 타지 않는다.
  private static final String STASH_PREFIX = "Moa switch-branch [";
  private static final String STASH_SUFFIX = "]";
  private static final String CONFLICT_PREFIX = "Moa switch-branch conflict [";
  // Stash 이름(stash@{n}) 탭 이름표. %gs 는 stash 기록에 적힌 글이라 stash store -m 으로 바꾼 이름표가 보인다(%s 커밋 제목은 그대로다).
  private static final String STASH_LIST_FORMAT = "--format=%gd%x09%gs";
  private static final String REMOTE_HEAD = "HEAD";
  private static final int CHOICE_STASH = 0;
  private static final int CHOICE_CARRY = 1;
  /** 새 브랜치 출발점: 지금 커밋. 커밋 안 한 변경은 그대로 새 브랜치로 따라간다. */
  private static final String NEW_BRANCH_START = "HEAD";
  private static final String NOTIFICATION_ID = "kinggura.sync.newBranch";

  /** Git 메뉴 「새 브랜치…」: 같은 창을 연다. 찾기 칸에 새 이름을 치면 「새 브랜치 만들기」 줄이 생긴다. */
  public static final class New extends SwitchBranch {}

  @Override
  public @NotNull ActionUpdateThread getActionUpdateThread() {
    return ActionUpdateThread.BGT;
  }

  @Override
  public void update(@NotNull AnActionEvent e) {
    Project project = e.getProject();
    e.getPresentation().setEnabledAndVisible(project != null && !GitRepositoryManager.getInstance(project).getRepositories().isEmpty());
  }

  @Override
  public void actionPerformed(@NotNull AnActionEvent e) {
    Project project = e.getProject();
    if (project == null) return;
    List<GitRepository> repos = new ArrayList<>(GitRepositoryManager.getInstance(project).getRepositories());
    if (repos.isEmpty()) return;
    repos.sort(Comparator.comparing(r -> r.getRoot().getName(), String.CASE_INSENSITIVE_ORDER));
    Dialog dialog = new Dialog(project, repos, guess(project, e, repos));
    dialog.show();
    if (dialog.getExitCode() == Dialog.STOCK_EXIT_CODE) {
      AnAction stock = ActionManager.getInstance().getAction(STOCK_BRANCHES_ACTION);
      // 창을 닫은 직후라 포커스로 프로젝트를 못 찾을 수 있어 프로젝트를 직접 넘긴다.
      if (stock != null) ActionUtil.performAction(stock, AnActionEvent.createEvent(stock, SimpleDataContext.getProjectContext(project), null,
                                                                                     ActionPlaces.UNKNOWN, ActionUiKind.NONE, null));
      return;
    }
    if (!dialog.isOK() || dialog.branch() == null) return;
    if (dialog.creating()) create(project, dialog.branch(), dialog.chosen());
    else start(project, dialog.branch(), dialog.chosen());
  }

  /** 처음 체크할 저장소: 지금 편집기 파일 · 고른 파일의 저장소. 모르면 전부. */
  private static Set<GitRepository> guess(Project project, AnActionEvent e, List<GitRepository> repos) {
    if (repos.size() == 1) return Set.copyOf(repos);
    GitRepositoryManager manager = GitRepositoryManager.getInstance(project);
    List<VirtualFile> files = new ArrayList<>(List.of(FileEditorManager.getInstance(project).getSelectedFiles()));
    VirtualFile picked = e.getData(CommonDataKeys.VIRTUAL_FILE);
    if (picked != null) files.add(0, picked);
    for (VirtualFile file : files) {
      GitRepository repo = manager.getRepositoryForFileQuick(file);
      if (repo != null) return Set.of(repo);
    }
    return Set.copyOf(repos);
  }

  /** 지금 그 브랜치가 아닌 저장소만 바꾼다. 커밋 안 한 변경은 git 으로 확인해 있으면 먼저 묻는다. EDT. */
  private static void start(Project project, String branch, List<GitRepository> chosen) {
    List<GitRepository> targets = new ArrayList<>();
    List<String> missing = new ArrayList<>();
    for (GitRepository repo : chosen) {
      Source source = source(repo, branch);
      if (source == null) missing.add(repo.getRoot().getName());
      else if (!source.name().equals(repo.getCurrentBranchName())) targets.add(repo);
    }
    if (!missing.isEmpty()) {
      Messages.showWarningDialog(project, SyncBundle.message("switchbranch.missing", branch, String.join(", ", missing)), SyncBundle.message("switchbranch.title"));
    }
    if (targets.isEmpty() || busy(project, targets)) return;
    // 편집기에만 있는 고친 내용도 변경으로 보이게 먼저 저장한다(IntelliJ 체크아웃도 처음에 저장한다).
    FileDocumentManager.getInstance().saveAllDocuments();
    // IntelliJ 변경 목록은 저장 직후 아직 새로 읽기 전일 수 있어 git 에 직접 묻는다.
    new Task.Backgroundable(project, SyncBundle.message("switchbranch.checking"), false) {
      private final List<GitRepository> dirty = new ArrayList<>();

      @Override
      public void run(@NotNull ProgressIndicator indicator) {
        for (GitRepository repo : targets) {
          try {
            if (!SyncPanel.git(VfsUtilCore.virtualToIoFile(repo.getRoot()), "status", "--porcelain", "--untracked-files=no").isBlank()) dirty.add(repo);
          }
          catch (IOException e) {
            // 모르면 변경이 있다고 보고 묻는다(넣어 두기 · 그만두기를 고를 수 있게).
            LOG.warn("브랜치 바꾸기 전 변경 확인 실패: " + repo.getRoot().getPath(), e);
            dirty.add(repo);
          }
          catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
          }
        }
      }

      @Override
      public void onSuccess() {
        if (!project.isDisposed()) choose(project, branch, targets, dirty);
      }
    }.queue();
  }

  /** 다른 일(동기화 · Merge Branches · IntelliJ 체크아웃 등)이 작업본을 바꾸는 중인 저장소가 있으면 알리고 true. EDT. */
  private static boolean busy(Project project, List<GitRepository> targets) {
    for (GitRepository repo : targets) {
      if (SyncPanel.changing(VfsUtilCore.virtualToIoFile(repo.getRoot()))) {
        Messages.showWarningDialog(project, SyncBundle.message("sync.repo.working", repo.getRoot().getName()), SyncBundle.message("switchbranch.title"));
        return true;
      }
    }
    return false;
  }

  /**
   * 고른 저장소마다 지금 커밋에서 새 브랜치를 만들어 바꾸고(IntelliJ GitBrancher, 커밋 안 한 변경은 따라감), 서버에 올린다(push -u).
   * 그 이름(대소문자 무시)의 브랜치가 내 PC 나 서버 목록에 이미 있는 저장소는 건너뛰고 알린다. EDT.
   */
  private static void create(Project project, String name, List<GitRepository> chosen) {
    List<GitRepository> targets = new ArrayList<>();
    List<String> exists = new ArrayList<>();
    for (GitRepository repo : chosen) {
      if (has(branchesOf(repo), name)) exists.add(repo.getRoot().getName());
      else targets.add(repo);
    }
    if (!exists.isEmpty()) {
      Messages.showWarningDialog(project, SyncBundle.message("newbranch.exists", name, String.join(", ", exists)), SyncBundle.message("switchbranch.title"));
    }
    if (targets.isEmpty() || busy(project, targets)) return;
    GitBrancher.getInstance(project).checkoutNewBranchStartingFrom(name, NEW_BRANCH_START, targets, () -> push(project, name, targets));
  }

  /**
   * 새 브랜치로 바뀐 저장소마다 서버에 올리고 추적을 건다(git push -u). 원격 명령이라 저장소마다 차례로 돈다.
   * 못 올린 저장소는 브랜치가 내 PC 에 남았다고 한 줄씩 알린다. EDT 에서 부른다.
   */
  private static void push(Project project, String name, List<GitRepository> targets) {
    if (project.isDisposed()) return;
    new Task.Backgroundable(project, SyncBundle.message("newbranch.pushing"), false) {
      private final List<String> pushed = new ArrayList<>();
      private final List<String> failed = new ArrayList<>();

      @Override
      public void run(@NotNull ProgressIndicator indicator) {
        for (GitRepository repo : targets) {
          // 체크아웃이 실패한 저장소(IntelliJ 가 이미 알렸다)는 올리지 않는다. 지금 브랜치는 .git 에서 다시 읽어 본다.
          repo.update();
          if (!name.equals(repo.getCurrentBranchName())) continue;
          String repoName = repo.getRoot().getName();
          GitRemote remote = GitUtil.getDefaultOrFirstRemote(repo.getRemotes());
          if (remote == null) {
            failed.add(repoName + ": " + SyncBundle.message("newbranch.noremote"));
            continue;
          }
          File root = VfsUtilCore.virtualToIoFile(repo.getRoot());
          try {
            GitRemoteAuth.run(root, SyncPanel.GIT_LONG_TIMEOUT_SEC, true, "push", "-u", remote.getName(), name);
            pushed.add(repoName);
          }
          catch (IOException e) {
            LOG.warn("새 브랜치를 서버에 올리지 못함: " + root, e);
            failed.add(repoName + ": " + pushReason(SyncPanel.messageOf(e)));
            continue;
          }
          catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
          }
          // 개인 브랜치만 받는 clone(fetch refspec 이 좁음)은 push 가 원격 추적 참조를 만들지 않아 IntelliJ 가 추적을 못 본다. 방금 올린 커밋으로 맞춘다.
          // 실패해도 올리기는 이미 됐으므로 기록만 남긴다(다음 fetch 가 맞춘다).
          try {
            SyncPanel.gitWith(root, SyncPanel.GIT_LONG_TIMEOUT_SEC, List.of(), "update-ref", ReverseMerge.remoteRef(remote.getName(), name), "HEAD");
          }
          catch (IOException e) {
            LOG.warn("새 브랜치 올린 뒤 원격 추적 참조를 맞추지 못함 " + root + ": " + e.getMessage());
          }
          catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
          }
          finally {
            repo.update();
          }
        }
      }

      @Override
      public void onFinished() {
        if (project.isDisposed()) return;
        if (!pushed.isEmpty()) {
          VcsNotifier.getInstance(project).notifyInfo(NOTIFICATION_ID, SyncBundle.message("switchbranch.title"),
                                                      SyncBundle.message("newbranch.pushed", name, String.join(", ", pushed)));
        }
        if (!failed.isEmpty()) {
          Messages.showWarningDialog(project, SyncBundle.message("newbranch.push.failed", name, String.join("\n", failed)), SyncBundle.message("switchbranch.title"));
        }
      }
    }.queue();
  }

  /**
   * 올리기 실패 원문 → 한국어 한 줄. 올릴 권한 없음(403) · 아는 실패(SyncPanel.reason) · 우리 한국어 오류는 그 글, 모르는 git 영어 원문은 idea.log 를 보라는 안내다.
   * 원문 전체는 부르는 쪽이 idea.log 에 남긴다.
   */
  static String pushReason(String raw) {
    if (MergeRequest.noUploadRight(raw)) return SyncBundle.message("newbranch.noright");
    String why = SyncPanel.reason(raw);
    // reason 은 모르는 실패면 원문 첫 줄을 낸다. 우리 오류(시간 초과 등)는 한국어라 그대로 두고, git 의 영어 원문만 바꾼다.
    return why.isEmpty() || why.equals(raw.strip().lines().findFirst().orElse("")) && !korean(why) ? SyncBundle.message("newbranch.push.unknown") : why;
  }

  private static boolean korean(String text) {
    for (int i = 0; i < text.length(); i++) {
      if (Character.UnicodeScript.of(text.codePointAt(i)) == Character.UnicodeScript.HANGUL) return true;
    }
    return false;
  }

  /** 새 브랜치로 쓸 수 있는 이름인가(git check-ref-format 규칙, 대소문자 무시 「HEAD」 아님: Windows 에서는 head 도 HEAD 와 같은 파일이다). */
  static boolean validName(String name) {
    return !name.isEmpty() && !name.equalsIgnoreCase(NEW_BRANCH_START) && GitRefNameValidator.getInstance().checkInput(name);
  }

  /** 변경이 없으면 바로 바꾸고, 있으면 넣어 두기 · 가지고 바꾸기 · 그만두기를 묻는다. EDT. */
  private static void choose(Project project, String branch, List<GitRepository> targets, List<GitRepository> dirty) {
    if (dirty.isEmpty()) {
      checkout(project, branch, targets, Map.of());
      return;
    }
    List<String> names = new ArrayList<>();
    for (GitRepository repo : dirty) names.add(repo.getRoot().getName());
    int choice = Messages.showDialog(project, SyncBundle.message("switchbranch.dirty", String.join(", ", names), branch),
                                     SyncBundle.message("switchbranch.title"),
                                     new String[]{SyncBundle.message("switchbranch.dirty.stash"), SyncBundle.message("switchbranch.dirty.carry"),
                                       SyncBundle.message("switchbranch.dirty.cancel")},
                                     CHOICE_STASH, Messages.getQuestionIcon());
    if (choice == CHOICE_CARRY) checkout(project, branch, targets, Map.of());
    else if (choice == CHOICE_STASH) stashThenCheckout(project, branch, targets, dirty);
  }

  /**
   * 한 저장소에서 바꿀 곳. name 은 바꾼 뒤 그 저장소의 브랜치 이름(내 브랜치 · 서버 브랜치의 그 저장소 철자), remote 는 서버에만 있을 때 만들 출발점(origin/x), 내 브랜치면 null.
   */
  record Source(String name, @Nullable String remote) {}

  /**
   * 그 저장소에서 branch 로 바꿀 곳. 철자가 같은 것을 먼저 찾고, 없으면 대소문자만 다른 것을 쓴다(윈도우 git 은 Feature/x 와 feature/x 를 같은 브랜치로 본다).
   * 내 브랜치 → 서버 브랜치 순. 둘 다 없으면 null.
   */
  private static @Nullable Source source(GitRepository repo, String branch) {
    List<String> local = new ArrayList<>();
    for (GitLocalBranch b : repo.getBranches().getLocalBranches()) local.add(b.getName());
    String mine = match(local, branch);
    if (mine != null) return new Source(mine, null);
    List<String> remote = new ArrayList<>();
    Map<String, String> starts = new LinkedHashMap<>();
    for (GitRemoteBranch b : repo.getBranches().getRemoteBranches()) {
      remote.add(b.getNameForRemoteOperations());
      starts.putIfAbsent(b.getNameForRemoteOperations(), b.getNameForLocalOperations());
    }
    String theirs = match(remote, branch);
    // 서버 철자 그대로 만든다. 목록 철자로 만들면 추적 이름과 달라 git push(push.default=simple)가 멈춘다.
    return theirs == null ? null : new Source(theirs, starts.get(theirs));
  }

  /** names 가운데 branch 와 철자가 같은 것, 없으면 대소문자만 다른 첫 것. 없으면 null. */
  static @Nullable String match(Collection<String> names, String branch) {
    String loose = null;
    for (String name : names) {
      if (name.equals(branch)) return name;
      if (loose == null && name.equalsIgnoreCase(branch)) loose = name;
    }
    return loose;
  }

  /**
   * 변경이 있는 저장소마다 「지금 브랜치」 이름표로 Stash 하고 바꾼다.
   * 하나라도 실패하면 바꾸지 않고, 이미 넣어 둔 저장소는 곧바로 꺼내 되돌린다(못 꺼내면 Stash 목록에 남았다고 알린다).
   */
  private static void stashThenCheckout(Project project, String branch, List<GitRepository> targets, List<GitRepository> dirty) {
    new Task.Backgroundable(project, SyncBundle.message("switchbranch.stashing"), false) {
      // 저장소 → 넣어 둘 때 이름표에 쓴 브랜치(돌아오면 이 이름으로 찾는다).
      private final Map<GitRepository, String> stashed = new LinkedHashMap<>();
      private final List<String> left = new ArrayList<>();
      private String failed;

      @Override
      public void run(@NotNull ProgressIndicator indicator) {
        for (GitRepository repo : dirty) {
          File root = VfsUtilCore.virtualToIoFile(repo.getRoot());
          String current = repo.getCurrentBranchName();
          // 브랜치가 아닌 곳(detached HEAD)은 커밋 번호를 이름표에 쓴다. 돌아올 브랜치 이름이 없어 꺼내기는 묻지 못하고 Stash 목록에 남는다.
          String from = current != null ? current : repo.getCurrentRevision();
          try {
            String work = SyncPanel.beginWork(root);
            try {
              SyncPanel.git(root, SyncPanel.GIT_LONG_TIMEOUT_SEC, "stash", "push", "-m", stashLabel(from));
            }
            finally {
              SyncPanel.endWork(work);
            }
            stashed.put(repo, from);
          }
          catch (IOException e) {
            LOG.warn("브랜치 바꾸기 전 Stash 실패: " + root, e);
            failed = repo.getRoot().getName() + ": " + SyncPanel.explained(SyncPanel.messageOf(e));
          }
          catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            failed = repo.getRoot().getName();
          }
          finally {
            refresh(repo);
          }
          if (failed != null) break;
        }
        if (failed == null) return;
        for (Map.Entry<GitRepository, String> entry : stashed.entrySet()) {
          String error = pop(entry.getKey(), entry.getValue());
          if (error != null) left.add(error);
        }
      }

      @Override
      public void onFinished() {
        if (project.isDisposed()) return;
        if (failed == null) {
          checkout(project, branch, targets, stashed);
          return;
        }
        String message = SyncBundle.message("switchbranch.stash.failed", failed);
        if (left.isEmpty()) {
          Messages.showErrorDialog(project, message, SyncBundle.message("switchbranch.title"));
          return;
        }
        message += "\n\n" + SyncBundle.message("switchbranch.unstash.failed", String.join("\n", left));
        ReverseMergeAction.showStashLink(project, SyncBundle.message("switchbranch.title"), message, Messages.getErrorIcon(), null);
      }
    }.queue();
  }

  /**
   * IntelliJ 체크아웃(충돌 나는 변경은 IntelliJ Smart Checkout 창이 묻는다). 내 브랜치가 있는 저장소는 그 브랜치로,
   * 서버에만 있는 저장소는 그 서버 브랜치에서 같은 이름의 브랜치를 만들어 바꾼다(git 기본 설정대로 추적이 걸린다).
   * 바꿀 곳(Source)이 같은 저장소끼리 묶어 한 묶음씩 차례로 돌린다(동시에 돌면 IntelliJ 묻는 창이 겹친다). 모두 끝나면 after. EDT.
   */
  private static void checkout(Project project, String branch, List<GitRepository> targets, Map<GitRepository, String> stashed) {
    Map<Source, List<GitRepository>> groups = new LinkedHashMap<>();
    Map<GitRepository, String> expected = new LinkedHashMap<>();
    for (GitRepository repo : targets) {
      // 고른 뒤 그 사이에 브랜치가 지워졌으면 IntelliJ 가 실패를 알리도록 그대로 넘긴다.
      Source source = Objects.requireNonNullElse(source(repo, branch), new Source(branch, null));
      groups.computeIfAbsent(source, key -> new ArrayList<>()).add(repo);
      expected.put(repo, source.name());
    }
    next(project, new ArrayList<>(groups.entrySet()), () -> after(project, branch, expected, stashed));
  }

  /** groups 의 첫 묶음을 바꾸고, 끝나면(성공 · 실패 모두) 나머지를 바꾼다. 다 바꾸면 done. EDT. */
  private static void next(Project project, List<Map.Entry<Source, List<GitRepository>>> groups, Runnable done) {
    if (groups.isEmpty() || project.isDisposed()) {
      if (!project.isDisposed()) done.run();
      return;
    }
    Map.Entry<Source, List<GitRepository>> group = groups.remove(0);
    Runnable rest = () -> next(project, groups, done);
    GitBrancher brancher = GitBrancher.getInstance(project);
    Source source = group.getKey();
    if (source.remote() == null) brancher.checkout(source.name(), false, group.getValue(), rest);
    else brancher.checkoutNewBranchStartingFrom(source.name(), source.remote(), group.getValue(), rest);
  }

  /**
   * 체크아웃 뒤(성공 · 실패 모두): 바꾸지 못한 저장소에 방금 넣어 둔 변경은 곧바로 꺼내 되돌리고,
   * 바뀐 저장소에 그 브랜치 이름표의 Stash 가 있으면 꺼낼지 묻는다. EDT 에서 부른다.
   */
  private static void after(Project project, String chosen, Map<GitRepository, String> expected, Map<GitRepository, String> stashed) {
    if (project.isDisposed()) return;
    new Task.Backgroundable(project, SyncBundle.message("switchbranch.title"), false) {
      private final Map<GitRepository, String> found = new LinkedHashMap<>();
      private final List<String> restored = new ArrayList<>();
      private final List<String> left = new ArrayList<>();

      @Override
      public void run(@NotNull ProgressIndicator indicator) {
        for (Map.Entry<GitRepository, String> target : expected.entrySet()) {
          GitRepository repo = target.getKey();
          String branch = target.getValue();
          if (!branch.equals(repo.getCurrentBranchName())) {
            String from = stashed.get(repo);
            if (from == null) continue;
            String error = pop(repo, from);
            if (error == null) restored.add(repo.getRoot().getName());
            else left.add(error);
            continue;
          }
          try {
            String ref = ourStash(SyncPanel.git(VfsUtilCore.virtualToIoFile(repo.getRoot()), "stash", "list", STASH_LIST_FORMAT), branch);
            if (ref != null) found.put(repo, branch);
          }
          catch (IOException e) {
            LOG.warn("Stash 목록을 읽지 못했습니다: " + repo.getRoot().getPath(), e);
          }
          catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
          }
        }
      }

      @Override
      public void onFinished() {
        if (project.isDisposed()) return;
        if (!restored.isEmpty() || !left.isEmpty()) {
          String message = restored.isEmpty() ? "" : SyncBundle.message("switchbranch.restored", String.join(", ", restored));
          if (left.isEmpty()) Messages.showWarningDialog(project, message, SyncBundle.message("switchbranch.title"));
          else {
            message += (message.isEmpty() ? "" : "\n\n") + SyncBundle.message("switchbranch.unstash.failed", String.join("\n", left));
            ReverseMergeAction.showStashLink(project, SyncBundle.message("switchbranch.title"), message, Messages.getWarningIcon(), null);
          }
        }
        if (found.isEmpty()) return;
        List<String> names = new ArrayList<>();
        for (GitRepository repo : found.keySet()) names.add(repo.getRoot().getName());
        int answer = Messages.showYesNoDialog(project, SyncBundle.message("switchbranch.unstash.ask", chosen, String.join(", ", names)),
                                              SyncBundle.message("switchbranch.title"), SyncBundle.message("switchbranch.unstash.yes"),
                                              SyncBundle.message("switchbranch.unstash.no"), Messages.getQuestionIcon());
        if (answer == Messages.YES) unstash(project, found);
      }
    }.queue();
  }

  /** 저장소 → 이름표 브랜치의 Stash 를 꺼낸다. 꺼내지 못한 것은 Stash 목록에 남고 그 이유를 알린다. */
  private static void unstash(Project project, Map<GitRepository, String> found) {
    new Task.Backgroundable(project, SyncBundle.message("switchbranch.unstashing"), false) {
      private final List<String> errors = new ArrayList<>();

      @Override
      public void run(@NotNull ProgressIndicator indicator) {
        for (Map.Entry<GitRepository, String> entry : found.entrySet()) {
          String error = pop(entry.getKey(), entry.getValue());
          if (error != null) errors.add(error);
        }
      }

      @Override
      public void onFinished() {
        if (errors.isEmpty() || project.isDisposed()) return;
        ReverseMergeAction.showStashLink(project, SyncBundle.message("switchbranch.title"),
                                         SyncBundle.message("switchbranch.unstash.failed", String.join("\n", errors)), Messages.getErrorIcon(), null);
      }
    }.queue();
  }

  /**
   * from 브랜치 이름표의 가장 최근 Stash 를 꺼낸다(git stash pop). 없으면 아무것도 하지 않는다. 백그라운드 스레드.
   * 실패하면 「저장소: 이유」, 성공 · 없음은 null. 꺼내다 충돌이 나면 git 은 변경을 파일에 풀고 Stash 를 남긴다.
   * 그때는 같은 변경을 다시 꺼내자고 묻지 않게 그 Stash 를 CONFLICT_LABEL 이름표로 옮겨 둔다(지우지 않고 남겨 되살릴 수 있게).
   */
  private static @Nullable String pop(GitRepository repo, String from) {
    File root = VfsUtilCore.virtualToIoFile(repo.getRoot());
    try {
      String ref = ourStash(SyncPanel.git(root, "stash", "list", STASH_LIST_FORMAT), from);
      if (ref == null) return null;
      String work = SyncPanel.beginWork(root);
      try {
        String commit = SyncPanel.git(root, "rev-parse", ref).trim();
        try {
          SyncPanel.git(root, SyncPanel.GIT_LONG_TIMEOUT_SEC, "stash", "pop", ref);
          return null;
        }
        catch (IOException e) {
          Set<String> conflicts = ReverseMerge.conflicts(root);
          if (conflicts.isEmpty()) throw e;
          LOG.warn("넣어 둔 변경을 꺼내다 충돌: " + root, e);
          // 지우고 새 이름표로 다시 넣는다(같은 커밋이 맨 위에 있으면 git 이 기록을 더하지 않아 넣고 지우기는 안 된다).
          // 다시 넣기가 실패해도 커밋은 남으므로 그 번호를 idea.log 에 남긴다.
          LOG.info("충돌 난 Stash 를 이름표 「" + conflictLabel(from) + "」 로 옮깁니다: " + root + " " + commit);
          SyncPanel.git(root, "stash", "drop", ref);
          SyncPanel.git(root, "stash", "store", "-m", conflictLabel(from), commit);
          return repo.getRoot().getName() + ": " + SyncBundle.message("switchbranch.unstash.conflict", conflictLabel(from),
                                                                     ReverseMerge.pathList(new ArrayList<>(conflicts)));
        }
      }
      finally {
        SyncPanel.endWork(work);
      }
    }
    catch (IOException e) {
      LOG.warn("넣어 둔 변경을 꺼내지 못했습니다: " + root, e);
      return repo.getRoot().getName() + ": " + SyncPanel.explained(SyncPanel.messageOf(e));
    }
    catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return repo.getRoot().getName();
    }
    finally {
      refresh(repo);
    }
  }

  /** git 으로 작업본을 바꾼 뒤 IntelliJ 파일 · 저장소 상태를 맞춘다. 백그라운드 스레드. */
  private static void refresh(GitRepository repo) {
    LocalFileSystem.getInstance().refreshIoFiles(List.of(VfsUtilCore.virtualToIoFile(repo.getRoot())), false, true, null);
    repo.update();
  }

  /** 그 브랜치를 떠나며 넣어 둔 Stash 의 이름표. */
  static String stashLabel(String branch) {
    return STASH_PREFIX + branch + STASH_SUFFIX;
  }

  /** 꺼내다 충돌 난 Stash 의 이름표. stashLabel 로 끝나지 않아 다시 꺼내자고 묻지 않는다. */
  static String conflictLabel(String branch) {
    return CONFLICT_PREFIX + branch + STASH_SUFFIX;
  }

  /** git stash list STASH_LIST_FORMAT 출력에서 branch 이름표(stashLabel)로 끝나는 가장 최근 Stash 이름(stash@{n}). 없으면 null. */
  static @Nullable String ourStash(String list, String branch) {
    String label = stashLabel(branch);
    for (String line : list.split("\n")) {
      int tab = line.indexOf('\t');
      if (tab > 0 && line.strip().endsWith(label)) return line.substring(0, tab);
    }
    return null;
  }

  /** 저장소 하나의 브랜치: 지금 브랜치(없으면 null), 내 브랜치 이름, 서버 브랜치 이름(원격 이름 뺌). */
  record Branches(@Nullable String current, Collection<String> local, Collection<String> remote) {}

  /**
   * 목록 한 줄. current 는 고른 저장소 가운데 하나라도 지금 그 브랜치, remoteOnly 는 고른 저장소 어디에도 내 브랜치로 없음,
   * create 는 「새 브랜치 만들기」 줄(name 은 찾기 칸 글).
   */
  record Entry(String name, boolean current, boolean remoteOnly, boolean create) {}

  /**
   * 고른 저장소들의 브랜치를 합친 목록: 지금 브랜치 → 내 브랜치 → 서버에만 있는 브랜치(각각 이름순, 대소문자 무시).
   * 서버의 HEAD 는 뺀다. filter 가 비어 있지 않으면 그 글이 들어간 것만(대소문자 무시).
   * 저장소를 하나 이상 골랐고 filter(앞뒤 빈칸 뺌)와 같은 이름(대소문자 무시)의 브랜치가 없으면 맨 위에 「새 브랜치 만들기」 줄을 둔다.
   * 대소문자만 다른 이름을 막는 것은 Windows 에서 git 이 브랜치를 파일로 두어 둘을 가르지 못하기 때문이다.
   * 새 브랜치 이름의 폴더 부분은 fitFolders 로 이미 있는 브랜치의 대소문자에 맞춘다.
   */
  static List<Entry> entries(Collection<Branches> repos, String filter) {
    Set<String> current = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
    Set<String> local = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
    Set<String> remote = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
    for (Branches repo : repos) {
      if (repo.current() != null) current.add(repo.current());
      local.addAll(repo.local());
      for (String name : repo.remote()) {
        if (!name.equals(REMOTE_HEAD)) remote.add(name);
      }
    }
    String key = filter.trim().toLowerCase(Locale.ROOT);
    String typed = fitFolders(repos, filter.trim());
    List<Entry> result = new ArrayList<>();
    if (!repos.isEmpty() && !typed.isEmpty() && !current.contains(typed) && !local.contains(typed) && !remote.contains(typed)) {
      result.add(new Entry(typed, false, false, true));
    }
    for (String name : current) add(result, key, new Entry(name, true, false, false));
    for (String name : local) {
      if (!current.contains(name)) add(result, key, new Entry(name, false, false, false));
    }
    for (String name : remote) {
      if (!current.contains(name) && !local.contains(name)) add(result, key, new Entry(name, false, true, false));
    }
    return result;
  }

  private static void add(List<Entry> result, String key, Entry entry) {
    if (key.isEmpty() || entry.name().toLowerCase(Locale.ROOT).contains(key)) result.add(entry);
  }

  /**
   * 새 브랜치 이름의 폴더 부분(마지막 「/」 앞의 각 단계)을 이미 있는 브랜치 폴더의 대소문자에 맞춘다(예: 서버에 feature/a 가 있으면 Feature/b → feature/b).
   * Windows 의 git 은 브랜치를 폴더 · 파일로 두어 Feature/ 와 feature/ 를 한 폴더로 합치고, 그러면 fetch 가 cannot lock ref 로 실패한다.
   * 같은 폴더의 철자가 여럿이면 서버 브랜치에서 가장 많이 쓰인 것(서버에 없으면 내 브랜치에서, 같으면 문자열 순 앞), 없으면 친 그대로다.
   */
  static String fitFolders(Collection<Branches> repos, String typed) {
    List<String> remote = new ArrayList<>();
    List<String> local = new ArrayList<>();
    for (Branches repo : repos) {
      remote.addAll(repo.remote());
      local.addAll(repo.local());
    }
    String[] parts = typed.split("/", -1);
    StringBuilder fitted = new StringBuilder();
    for (int depth = 0; depth < parts.length - 1; depth++) {
      String prefix = fitted + parts[depth] + "/";
      String best = mostUsedPrefix(remote, prefix);
      if (best == null) best = mostUsedPrefix(local, prefix);
      fitted.setLength(0);
      fitted.append(best != null ? best : prefix);
    }
    return fitted + parts[parts.length - 1];
  }

  /** names 가운데 prefix(대소문자 무시)로 시작하는 이름들의 그 앞부분 철자 중 가장 많은 것. 같으면 문자열 순 앞. 없으면 null. */
  private static @Nullable String mostUsedPrefix(List<String> names, String prefix) {
    Map<String, Integer> counts = new TreeMap<>();
    for (String name : names) {
      if (name.regionMatches(true, 0, prefix, 0, prefix.length())) counts.merge(name.substring(0, prefix.length()), 1, Integer::sum);
    }
    String best = null;
    for (Map.Entry<String, Integer> entry : counts.entrySet()) {
      if (best == null || entry.getValue() > counts.get(best)) best = entry.getKey();
    }
    return best;
  }

  /** 저장소에 그 이름(대소문자 무시)의 브랜치가 내 PC 나 서버 목록에 있는가. entries 의 「새 브랜치」 줄 조건과 같다. */
  static boolean has(Branches repo, String name) {
    for (String branch : repo.local()) {
      if (branch.equalsIgnoreCase(name)) return true;
    }
    for (String branch : repo.remote()) {
      if (branch.equalsIgnoreCase(name)) return true;
    }
    return false;
  }

  private static Branches branchesOf(GitRepository repo) {
    List<String> local = new ArrayList<>();
    for (GitLocalBranch branch : repo.getBranches().getLocalBranches()) local.add(branch.getName());
    List<String> remote = new ArrayList<>();
    for (GitRemoteBranch branch : repo.getBranches().getRemoteBranches()) remote.add(branch.getNameForRemoteOperations());
    return new Branches(repo.getCurrentBranchName(), local, remote);
  }

  /** 찾기 칸 + 브랜치 목록 + (저장소가 둘 이상이면) 바꿀 저장소 체크 목록. */
  private static final class Dialog extends DialogWrapper {
    static final int STOCK_EXIT_CODE = NEXT_USER_EXIT_CODE;
    // 처음 열 때 창 크기: IDE 가 뜬 화면 폭 · 높이에 대한 비율. 그 뒤는 사용자가 바꾼 크기를 기억한다(getDimensionServiceKey).
    private static final double FIRST_W = 0.35;
    private static final double FIRST_H = 0.6;
    // 저장소 체크 목록이 있을 때 브랜치 목록이 차지하는 위쪽 비율. 사용자가 끈 비율은 SPLIT_KEY 로 기억한다.
    private static final float BRANCHES_SHARE = 0.65f;
    private static final String SPLIT_KEY = "kinggura.sync.SwitchBranch.split";
    private final Project project;
    private final List<GitRepository> repos;
    private final SearchTextField search = new SearchTextField(false);
    private final DefaultListModel<Entry> model = new DefaultListModel<>();
    private final JBList<Entry> list = new JBList<>(model);
    private final CheckBoxList<GitRepository> repoList = new CheckBoxList<>();

    Dialog(Project project, List<GitRepository> repos, Set<GitRepository> checked) {
      super(project, true);
      this.project = project;
      this.repos = repos;
      setTitle(SyncBundle.message("switchbranch.title"));
      setOKButtonText(SyncBundle.message("switchbranch.ok"));
      list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
      list.setCellRenderer(new Renderer());
      list.addListSelectionListener(e -> {
        setOKActionEnabled(list.getSelectedValue() != null);
        getOKAction().putValue(Action.NAME, SyncBundle.message(creating() ? "newbranch.ok" : "switchbranch.ok"));
      });
      search.getTextEditor().getEmptyText().setText(SyncBundle.message("newbranch.hint"));
      list.addMouseListener(new MouseAdapter() {
        @Override
        public void mouseClicked(MouseEvent e) {
          if (e.getClickCount() == 2 && list.getSelectedValue() != null) doOKAction();
        }
      });
      for (GitRepository repo : repos) {
        String current = repo.getCurrentBranchName();
        repoList.addItem(repo, repo.getRoot().getName() + "   (" + (current != null ? current : SyncBundle.message("switchbranch.detached")) + ")",
                         checked.contains(repo));
      }
      repoList.setCheckBoxListListener((index, value) -> refill());
      search.addDocumentListener(new DocumentAdapter() {
        @Override
        protected void textChanged(@NotNull DocumentEvent e) {
          refill();
        }
      });
      // 찾기 칸에서 위 · 아래 화살표로 목록을 옮긴다.
      ScrollingUtil.installMoveUpAction(list, search.getTextEditor());
      ScrollingUtil.installMoveDownAction(list, search.getTextEditor());
      refill();
      init();
      initValidation();
    }

    private void refill() {
      Entry keep = list.getSelectedValue();
      List<Branches> branches = new ArrayList<>();
      for (GitRepository repo : chosen()) branches.add(branchesOf(repo));
      model.clear();
      for (Entry entry : entries(branches, search.getText())) model.addElement(entry);
      int at = -1;
      for (int i = 0; i < model.size(); i++) {
        if (keep != null && model.get(i).name().equals(keep.name())) at = i;
      }
      // 찾기 글이 없으면 아무것도 고르지 않는다(열자마자 Enter 로 엉뚱한 브랜치로 바뀌지 않게). 글을 치면 맞는 첫 브랜치를 고른다.
      // 「새 브랜치 만들기」 줄은 맞는 브랜치가 없을 때만 고른다. 찾던 이름 앞부분만 치고 Enter 를 눌러 브랜치가 만들어지지 않게 한다.
      if (at < 0 && !search.getText().isBlank() && !model.isEmpty()) at = model.size() > 1 && model.get(0).create() ? 1 : 0;
      if (at >= 0) ScrollingUtil.selectItem(list, at);
      else list.clearSelection();
      setOKActionEnabled(list.getSelectedValue() != null);
    }

    List<GitRepository> chosen() {
      if (repos.size() == 1) return repos;
      List<GitRepository> result = new ArrayList<>();
      for (GitRepository repo : repos) {
        if (repoList.isItemSelected(repo)) result.add(repo);
      }
      return result;
    }

    @Nullable String branch() {
      Entry entry = list.getSelectedValue();
      return entry == null ? null : entry.name();
    }

    boolean creating() {
      Entry entry = list.getSelectedValue();
      return entry != null && entry.create();
    }

    @Override
    protected @Nullable ValidationInfo doValidate() {
      return creating() && !validName(branch()) ? new ValidationInfo(SyncBundle.message("newbranch.invalid"), search) : null;
    }

    @Override
    protected Action @NotNull [] createLeftSideActions() {
      return new Action[]{new AbstractAction(SyncBundle.message("switchbranch.stock")) {
        @Override
        public void actionPerformed(ActionEvent e) {
          close(STOCK_EXIT_CODE);
        }
      }};
    }

    @Override
    protected @Nullable String getDimensionServiceKey() {
      return "kinggura.sync.SwitchBranch";
    }

    @Override
    public Dimension getInitialSize() {
      Window ide = WindowManager.getInstance().suggestParentWindow(project);
      Rectangle screen = ide != null ? ScreenUtil.getScreenRectangle(ide) : new Rectangle(Toolkit.getDefaultToolkit().getScreenSize());
      return new Dimension((int) (screen.width * FIRST_W), (int) (screen.height * FIRST_H));
    }

    @Override
    protected JComponent createCenterPanel() {
      JComponent branches = new JBScrollPane(list);
      if (repos.size() > 1) {
        JBSplitter split = new JBSplitter(true, SPLIT_KEY, BRANCHES_SHARE);
        split.setHonorComponentsMinimumSize(false);
        split.setFirstComponent(branches);
        split.setSecondComponent(FormBuilder.createFormBuilder()
                                   .addComponent(new JBLabel(SyncBundle.message("switchbranch.repos")))
                                   .addComponentFillVertically(new JBScrollPane(repoList), 0)
                                   .getPanel());
        branches = split;
      }
      return FormBuilder.createFormBuilder()
        .addComponent(search)
        .addComponentFillVertically(branches, 0)
        .getPanel();
    }

    @Override
    public @Nullable JComponent getPreferredFocusedComponent() {
      return search;
    }

    /** 브랜치 그림 + 이름, 지금 브랜치 · 서버에만 있음은 회색 꼬리표. */
    private final class Renderer extends ColoredListCellRenderer<Entry> {
      @Override
      protected void customizeCellRenderer(@NotNull JList<? extends Entry> list, Entry entry, int index, boolean selected, boolean focus) {
        if (entry.create()) {
          setIcon(AllIcons.General.Add);
          append(SyncBundle.message("newbranch.row") + " ");
          append(entry.name());
          if (!entry.name().equals(search.getText().trim())) append("   " + SyncBundle.message("newbranch.fitted"), SimpleTextAttributes.GRAYED_ATTRIBUTES);
          return;
        }
        setIcon(entry.remoteOnly() ? AllIcons.Vcs.BranchNode : AllIcons.Vcs.Branch);
        append(entry.name());
        if (entry.current()) append("   " + SyncBundle.message("switchbranch.tag.current"), SimpleTextAttributes.GRAYED_ATTRIBUTES);
        if (entry.remoteOnly()) append("   " + SyncBundle.message("switchbranch.tag.remote"), SimpleTextAttributes.GRAYED_ATTRIBUTES);
      }
    }
  }
}
