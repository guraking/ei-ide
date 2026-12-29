package kinggura.sync;

import com.intellij.diff.DiffContentFactory;
import com.intellij.diff.DiffManager;
import com.intellij.diff.DiffRequestPanel;
import com.intellij.diff.requests.MessageDiffRequest;
import com.intellij.diff.requests.SimpleDiffRequest;
import com.intellij.ide.CommonActionsManager;
import com.intellij.ide.DefaultTreeExpander;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.notification.Notification;
import com.intellij.notification.NotificationAction;
import com.intellij.notification.NotificationType;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.ActionGroup;
import com.intellij.openapi.actionSystem.DataSink;
import com.intellij.openapi.actionSystem.Separator;
import com.intellij.openapi.actionSystem.UiDataProvider;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vcs.VcsNotifier;
import com.intellij.pom.Navigatable;
import com.intellij.ui.PopupHandler;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.ide.DataManager;
import com.intellij.ide.actions.RevealFileAction;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.actionSystem.impl.SimpleDataContext;
import com.intellij.openapi.actionSystem.ex.ActionUtil;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.execution.configurations.PathEnvironmentVariableUtil;
import com.intellij.openapi.application.PathManager;
import com.intellij.openapi.application.WriteIntentReadAction;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManager;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.vcs.ProjectLevelVcsManager;
import com.intellij.openapi.vcs.VcsDataKeys;
import com.intellij.openapi.vcs.VcsRoot;
import com.intellij.openapi.util.IconLoader;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.openapi.vcs.FileStatus;
import com.intellij.openapi.vcs.changes.ChangeListListener;
import com.intellij.openapi.vcs.changes.ChangeListManager;
import com.intellij.openapi.vcs.changes.ContentRevision;
import com.intellij.openapi.vcs.FilePath;
import com.intellij.openapi.vcs.changes.VcsDirtyScopeManager;
import com.intellij.vcsUtil.VcsUtil;
import com.intellij.openapi.vcs.update.UpdatedFiles;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.openapi.wm.ex.ToolWindowManagerListener;
import com.intellij.ide.ui.laf.darcula.ui.DarculaButtonUI;
import com.intellij.ui.ColoredTreeCellRenderer;
import com.intellij.ui.DoubleClickListener;
import com.intellij.openapi.vcs.changes.issueLinks.TreeLinkMouseListener;
import com.intellij.ui.TreeSpeedSearch;
import com.intellij.ui.SimpleColoredComponent;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.ActionToolbar;
import com.intellij.openapi.actionSystem.Presentation;
import com.intellij.openapi.actionSystem.ex.CustomComponentAction;
import com.intellij.openapi.actionSystem.impl.ActionButtonWithText;
import com.intellij.ide.ui.UISettings;
import com.intellij.util.ui.GraphicsUtil;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.CommonShortcuts;
import com.intellij.openapi.actionSystem.CompositeShortcutSet;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.DumbAwareToggleAction;
import com.intellij.openapi.ui.SimpleToolWindowPanel;
import com.intellij.ui.JBColor;
import com.intellij.openapi.actionSystem.CustomShortcutSet;
import com.intellij.ui.InplaceButton;
import com.intellij.util.IconUtil;
import com.intellij.util.ui.UIUtil;
import com.intellij.ui.OnePixelSplitter;
import com.intellij.ui.ScrollPaneFactory;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import com.intellij.ui.SimpleTextAttributes;
import com.intellij.ui.treeStructure.Tree;
import com.intellij.util.ui.tree.TreeUtil;
import com.intellij.util.concurrency.AppExecutorUtil;
import git4idea.config.GitVcsApplicationSettings;
import git4idea.config.GitVcsSettings;
import git4idea.update.GitUpdateProcess;
import git4idea.update.GitUpdateResult;
import git4idea.repo.GitRepository;
import git4idea.repo.GitRepositoryChangeListener;
import git4idea.repo.GitRepositoryManager;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

import javax.swing.*;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreeNode;
import javax.swing.tree.TreePath;
import javax.swing.tree.TreeSelectionModel;
import javax.xml.parsers.DocumentBuilderFactory;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.*;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 이클립스 Team › Synchronize Workspace 와 같은 창.
 *
 * 프로젝트에 등록된 모든 VCS 루트(Git · SVN)를 대상으로 한다. 루트가 둘 이상이면 저장소별로 묶어 보여 준다.
 * 새로고침하면 Git 은 원격을 받아만 오고(fetch) 현재 브랜치와 그 원격 추적 브랜치(@{u})를 비교하고,
 * SVN 은 svn status -u 로 서버의 최신 상태와 작업본을 비교해
 * 들어올 변경 · 나갈 변경 · 충돌(양쪽에서 같은 파일을 바꿈, 또는 미해결)로 나눠 보여 준다.
 * 나갈 변경에는 아직 커밋하지 않은 작업본 변경도 포함한다(이클립스와 같은 기준).
 * 파일을 고르면 오른쪽에 원격 버전과 내 작업본을 비교한다. 아래 단추는 IDE 의 기존 Git 동작을 그대로 부른다.
 * git · svn 명령은 모두 작업 스레드에서 돈다.
 *
 * git · svn 실행 파일은 설정 → 버전 관리의 Git · Subversion 경로를 따르고(「이 프로젝트에만」 경로가 먼저), 없으면 PATH · 설치본에 넣은 것을 쓴다
 * (gitExecutable · svnExecutable). SVN 은 CLI 만 쓰므로 svn4idea 플러그인이 없어도 동작한다.
 */
final class SyncPanel extends SimpleToolWindowPanel {
  /**
   * UNRESOLVED 는 git · svn 이 충돌 표시를 남긴 파일(지금 풀어야 함), BOTH 는 서버와 내가 같은 파일을 고쳐 받으면 충돌이 날 수 있는 파일이다.
   * ASSUMED 는 변경이 아니라 skip-worktree(예전 판은 assume-unchanged)로 모른 척 중인 Git 파일이다. 「모두 보기」에서만 맨 아래 묶음으로 보인다.
   * SECURED 는 SVN 의 수정(M) 문서 가운데 문서 보안(DRM) 프로그램이 암호화해 원래 형식이 아닌 것이다(securedDocument).
   * 나갈 변경이지만 위쪽 ↑ 수와 「커밋하고 푸시」에서 빼고, 「나갈」 보기에서는 나갈 변경 아래 따로 묶는다.
   */
  enum Kind { UNRESOLVED, BOTH, INCOMING, OUTGOING, SECURED, ASSUMED;
    /** 트리 묶음 줄에 보일 이름. */
    String label() {
      return switch (this) {
        case UNRESOLVED -> SyncBundle.message("sync.kind.unresolved");
        case BOTH -> SyncBundle.message("sync.kind.both");
        case INCOMING -> SyncBundle.message("sync.kind.incoming");
        case OUTGOING -> SyncBundle.message("sync.kind.outgoing");
        case SECURED -> SyncBundle.message("sync.kind.secured");
        case ASSUMED -> SyncBundle.message("sync.kind.assumed");
      };
    }
  }

  enum Vcs { GIT, SVN }

  /**
   * 비교 대상 저장소 하나. Git 은 branch ↔ upstream, SVN 은 branch 가 없고 upstream 자리에 작업본 리비전이 온다.
   * Git 에 추적 브랜치가 없으면(아직 Push 하지 않은 새 브랜치 · detached HEAD) upstream 은 null 이고, 원격 비교 없이 HEAD 와 작업본만 비교한다.
   */
  record Repo(File root, Vcs vcs, String branch, String upstream) {
    String label() { return vcs == Vcs.GIT ? branch + " ↔ " + upstreamLabel() : SyncBundle.message("sync.repo.svn.revision", upstream); }
    String upstreamLabel() { return upstream == null ? SyncBundle.message("sync.repo.no.upstream") : upstream; }
    String remoteName() { return vcs == Vcs.GIT ? (upstream == null ? GIT_HEAD : upstream) : "svn HEAD"; }
    @Override public String toString() { return root.getName() + " (" + label() + ")"; }
  }

  record Change(Kind kind, String status, String path, Repo repo) {
    @Override public String toString() { return "[" + status + "] " + path; }
  }

  /** 폴더별로 묶어 보기에서 묶음 줄 아래 폴더 줄. path 는 저장소 기준 상위 폴더(맨 위 폴더면 빈 글). */
  record Folder(String path) {
    @Override public String toString() { return path; }
  }

  /** 받기 한 번으로 들어온 커밋 수와 바뀐 파일 수. */
  record Pulled(int commits, int files) {}

  /** 트리 묶음 줄: 종류와 그 종류 파일 수. */
  record Group(Kind kind, int count) {
    @Override public String toString() { return kind.label() + " " + count; }
  }

  /** 파일 줄 앞 상태 글자(M · A · ?? 등). 폭은 width 로 고정해 이름 시작을 줄 맞춘다. */
  static final class StatusIcon implements Icon {
    private final String text;
    private final Color color;
    private final Font font;
    private final int width;
    private final int height;

    StatusIcon(String text, Color color, Font font, int width, int height) {
      this.text = text;
      this.color = color;
      this.font = font;
      this.width = width;
      this.height = height;
    }

    @Override
    public void paintIcon(Component c, Graphics g, int x, int y) {
      Graphics2D g2 = (Graphics2D) g.create();
      g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
      g2.setFont(font);
      g2.setColor(color);
      FontMetrics fm = g2.getFontMetrics();
      g2.drawString(text, x, y + (height + fm.getAscent() - fm.getDescent()) / 2);
      g2.dispose();
    }

    @Override public int getIconWidth() { return width; }
    @Override public int getIconHeight() { return height; }
  }

  /** 「내 변경 되돌리기」 메뉴에서 파일 하나에 할 일. UNSTAGE 는 파일 내용은 두고 스테이징만 푼다. */
  enum Undo { REVERT, UNSTAGE, NONE }

  static final long CMD_TIMEOUT_SEC = 120;
  // svn update 는 받을 양에 따라 오래 걸린다. 중간에 끊으면 작업본이 잠겨(E155037) svn cleanup 이 필요하므로 따로 길게 둔다.
  private static final long SVN_UPDATE_TIMEOUT_SEC = TimeUnit.MINUTES.toSeconds(30);
  // 서버에 닿는 git 명령(fetch · ls-remote · push)과 작업본을 바꾸는 merge · checkout 의 시간 제한.
  // 도중에 끊으면 .lock 파일이나 반쯤 바뀐 작업본이 남으므로 CMD_TIMEOUT_SEC 보다 길게 둔다.
  static final long GIT_LONG_TIMEOUT_SEC = TimeUnit.MINUTES.toSeconds(30);
  private static final int PATH_LIST_MAX = 10;
  private static final int REPO_CHANGE_DELAY_MS = 500;
  // git 이 작업본 · 색인을 바꾸는 동안(checkout · merge · pull · reset) 잡는 잠금 파일(.git 안).
  private static final String INDEX_LOCK = "index.lock";
  // 이보다 오래된 index.lock 은 끊긴 git 이 남긴 것으로 보고 비교를 미루지 않는다. 남은 잠금 때문에 목록이 멈추지 않게 한다.
  private static final long STALE_LOCK_MS = TimeUnit.MINUTES.toMillis(10);
  // 동시에 비교하는 저장소 수. 저장소마다 git 을 셋 넷 띄우므로, 저장소가 많은 작업 공간에서 git 수십 개가 한꺼번에 돌아 IDE 가 굼뜨지 않게 한다.
  private static final int MAX_PARALLEL_REPOS = 3;
  private static final Semaphore REPO_SLOTS = new Semaphore(MAX_PARALLEL_REPOS);
  // 한꺼번에 띄우는 로컬 git 명령(status · diff · log 등, 서버에 닿지 않는 것) 수. 저장소 수 제한은 처음 비교에만 걸리고 받아 온 뒤 비교 ·
  // 역머지 안내는 따로 돌므로, 저장소가 많으면 git 이 몰린다. 보안 프로그램이 git.exe 실행마다 검사하는 PC 에서 특히 느려진다.
  // 서버 명령(fetch · push 등)은 오래 걸려 이 자리를 붙잡으면 로컬 비교가 서버를 기다리게 되므로 세지 않는다.
  private static final int MAX_LOCAL_GIT_PROCESSES = 6;
  private static final Semaphore LOCAL_GIT_SLOTS = new Semaphore(MAX_LOCAL_GIT_PROCESSES);
  // 서버에 닿는 git(fetch · pull · push · ls-remote · clone)을 함께 띄우는 수. 회사 PC 보안 프로그램이 여럿이 함께 libcurl-4.dll 을 읽으면
  // 가끔 막는다(8개를 함께 받을 때 2개 실패). 회사 PC 에서 혼자 도는 fetch 는 1.8~2초라 저장소 8개는 둘씩이면 약 8초, 하나씩이면 약 15초다.
  private static final int MAX_REMOTE_GIT_PROCESSES = 2;
  private static final Semaphore REMOTE_GIT_SLOTS = new Semaphore(MAX_REMOTE_GIT_PROCESSES);
  // 우리가 띄운 git · svn 명령마다 걸린 시간을 적는다. Help › Diagnostic Tools › Debug Log Settings 에 「#kinggura.sync.time」을 넣으면 idea.log 에 보인다.
  static final Logger TIME_LOG = Logger.getInstance("#kinggura.sync.time");
  private static final String TOOLBAR_PLACE = "KingGuraSynchronizeToolbar";
  // 기본(강조색) 단추 위에 놓는 흰 받기 아이콘. 테마마다 기본 단추 바탕이 강조색이고 글자가 흰색이다.
  private static final String PULL_SELECTED_ICON = "/icons/ei/pullSelected.svg";
  // 색 바탕 단추 위에 쓰는 흰 화살표(IntelliJ 회색 MoveDown · MoveUp 은 색 바탕에서 보이지 않는다).
  private static final String PULL_ALL_ICON = "/icons/ei/pullAll.svg";
  private static final String PUSH_ICON = "/icons/ei/push.svg";
  // 도구줄 글 사이 · 아래 단추 사이 간격(JBUI.scale 전).
  private static final int GAP = 8;
  // 고른 저장소만 새로고침 아이콘. IntelliJ ForceRefresh 의 빨간 점을 빼고 다른 도구줄 아이콘과 같은 회색(새 UI 아이콘 색)으로 칠한다(시안).
  private static final Icon SELECTED_REFRESH_ICON = IconUtil.colorize(AllIcons.Actions.ForceRefresh, new JBColor(0x6C707E, 0xCED0D6));
  // 저장소 줄 우클릭 「이 저장소만 새로고침」과 목록에서 누르는 키(이클립스 새로고침 키).
  private static final String REFRESH_SHORTCUT = "F5";
  private static final String STOCK_PUSH = "Vcs.Push";
  // 파일 줄 앞 상태 글자 칸의 최소 폭(JBUI.scale 전). 「M」 · 「??」 · 「충돌」 뒤 파일 아이콘이 한 줄로 서게 한다.
  // 파일 줄 앞 상태 글자 칸 폭을 정하는 가장 넓은 두 글자 상태(git status 의 XY). 폭은 이 글자의 글꼴 폭에 간격 하나를 더한 것이다.
  private static final String STATUS_SAMPLE = "MM";
  // 왼쪽 목록이 처음 차지하는 폭 비율. 저장소 줄의 「develop 에서 받을 커밋 N개 · develop 으로 보낼 내 커밋 N개」 안내까지 한 줄에 들어가게 넓게 잡는다. 끌어 바꾼 값은 저장한다.
  private static final float TREE_PROPORTION = 0.45f;
  // 저장 키. 이 비율로 바꿀 때 키를 새로 해서, 앞 비율을 저장해 둔 PC 도 한 번은 새 비율로 연다.
  private static final String SPLITTER_KEY = "kinggura.sync.splitter.v2";
  // 파일 줄 옆 상위 폴더에서 앞에 남기는 단계 수와 줄임표.
  private static final int SHORT_DIR_KEEP = 3;
  private static final String SHORT_DIR_ELLIPSIS = "\u2026";
  // 위쪽 요약에서 종류별 숫자 앞에 붙는 표시.
  private static final String MARK_INCOMING = "↓";
  private static final String MARK_OUTGOING = "↑";
  private static final String MARK_UNRESOLVED = "⚠";
  private static final String MARK_BOTH = "↕";
  private static final String SUMMARY_SEP = " · ";
  // Pull Selected 글과 받을 파일 수 사이.
  private static final String COUNT_GAP = "  ";
  // 저장소 줄 · 위쪽 줄의 역머지 안내 끝에 붙여 눌러서 Merge Branches 를 연다는 것을 보인다.
  private static final String NOTE_LINK_MARK = " ›";
  private static final String NOTE_SEP = " · ";
  private static final Set<String> UNMERGED = Set.of("DD", "AU", "UD", "UA", "DU", "AA", "UU");
  private static final String STATUS_BRANCH_LINE = "## ";
  // git status -b 브랜치 줄 끝의 「[ahead 2, behind 3]」. 브랜치 이름에는 공백이 없어 이 꼴은 괄호 안에만 나온다.
  private static final Pattern TRACKING_COUNT = Pattern.compile("(ahead|behind) (\\d+)");
  private static final String TRACKING_AHEAD = "ahead";
  // rev-parse --abbrev-ref 가 짧은 이름이 겹칠 때 붙이는 앞말(unambiguous).
  static final String AMBIGUOUS_HEADS = "heads/";
  static final String AMBIGUOUS_REMOTES = "remotes/";
  // 추적 브랜치가 없는 Git 저장소의 비교 기준과 detached HEAD 의 브랜치 이름(rev-parse --abbrev-ref).
  private static final String GIT_HEAD = "HEAD";
  static final String GIT_DIR = ".git";
  static final String SVN_DIR = ".svn";
  // .git 안 기호 참조 파일(HEAD)의 머리와 묶은 참조 파일. refHash 가 git 을 띄우지 않고 커밋을 읽는다.
  private static final String SYMREF_PREFIX = "ref:";
  private static final String PACKED_REFS = "packed-refs";
  static final String REMOTES_PREFIX = "refs/remotes/";
  // 기호 참조를 따라가는 최대 횟수(git 의 한도와 같은 크기). 고리로 이어진 잘못된 참조에서 멈춘다.
  private static final int MAX_SYMREF_HOPS = 5;
  private static final Pattern OBJECT_ID = Pattern.compile("\\p{XDigit}{40}|\\p{XDigit}{64}");
  // 받기 뒤 셈(git log --format=%x01 --name-only): 커밋마다 이 글자 한 줄, 그 아래 바뀐 파일 경로.
  private static final String PULLED_COMMIT_MARK = "\u0001";
  // 알림 설정(Settings → Notifications)에서 이 창의 알림을 가려 끌 수 있게 붙이는 표시 ID.
  private static final String NOTIFICATION_ID = "kinggura.sync";
  private static final String POPUP_PLACE = "KingGuraSynchronizePopup";
  // 파일 줄 우클릭 아래쪽에 붙이는 IntelliJ 기본 동작(Jump to Source · Show History · Copy Absolute Path · Select in Project View).
  private static final List<String> STOCK_FILE_ACTIONS = List.of("EditSource", "Vcs.ShowTabbedFileHistory", "CopyPaths", "SelectInProjectView");
  // IntelliJ 비교 창의 「Compare Previous/Next File」. 이름 · 아이콘 · 단축키(Alt+← · Alt+→)를 그대로 쓴다.
  private static final String GROUP_BY_FOLDER_KEY = "kinggura.sync.groupByFolder";
  // 마지막 원격 확인에서 이만큼(분) 지나면 위쪽 줄에 「새로고침 필요」를 붙인다.
  private static final long STALE_MINUTES = 30;
  // 「N분 전」 표시와 자동 원격 확인을 살피는 간격.
  private static final int TICK_MS = (int) TimeUnit.MINUTES.toMillis(1);
  // 작업이 취소됐는지 살피는 간격(상태 표시줄 ✕).
  private static final long CANCEL_POLL_MS = 200;
  private static final Logger LOG = Logger.getInstance(SyncPanel.class);
  // ProjectLevelVcsManager 가 주는 AbstractVcs.getName() 값. GitVcs.NAME · SvnVcs.VCS_NAME 과 같다.
  private static final String VCS_NAME_GIT = "Git";
  private static final String GIT = "git";
  // 자격 증명이 없어 git 이 실패할 때 내는 문구(git 2.x 영어 기본 메시지와 한국어 번역). 이때 오류에 저장 방법 안내를 붙인다.
  private static final List<String> GIT_AUTH_ERRORS = List.of("could not read Username", "could not read Password", "Authentication failed",
                                                              "인증 실패", "인증이 실패", "인증에 실패");
  // 서버에 닿는 git 하위 명령. Git 로그인 머리글은 이 명령에만, 그 명령이 닿는 서버 것만 넘긴다(git 은 환경값을 훅에도 물려준다. 로컬 명령의 훅 · 다른 서버 비밀번호를 막는다).
  private static final String LS_REMOTE = "ls-remote";
  private static final Set<String> GIT_REMOTE_VERBS = Set.of("fetch", "pull", "push", LS_REMOTE, "clone");
  // 작업본을 바꾸는 일(받기 · Merge Branches · Undo)이 도는 저장소(정규 경로). 같은 저장소에서 둘이 겹치면 checkout · stash 가 엇갈린다.
  private static final Set<String> WORKING = ConcurrentHashMap.newKeySet();
  // 저장소(정규 경로)별 원격 명령 차례. 프로젝트 창이 여럿이어도 하나를 함께 쓴다.
  private static final Map<String, ReentrantLock> REMOTE_LOCKS = new ConcurrentHashMap<>();
  // 원격 추적 참조를 읽은 값과 잠글 때 값이 달라 fetch · pull 이 멈출 때 git 이 내는 문구(LANGUAGE=C 로 띄워 영어로 온다). 1번 묶음이 참조 이름.
  // 다른 git 과 겹친 경우와, 윈도우에서 대소문자만 다른 폴더(Feature/ · feature/)에 든 낱개 참조와 packed-refs 값이 어긋난 경우에 난다.
  private static final Pattern REF_RACE = Pattern.compile("cannot lock ref '(refs/remotes/[^']+)': is at \\p{XDigit}+ but expected \\p{XDigit}+");
  /** git 이 참조를 잠그지 못했을 때 내는 말머리(값 어긋남 · 참조 없음 · 파일 잠김 등 모두). */
  private static final String LOCK_REF_ERROR = "cannot lock ref";
  // 서버에서 지운 원격 추적 참조가 남아 대소문자만 다른 새 브랜치 폴더를 막을 때 git 이 내는 문구('…/Feature' exists; cannot create '…/feature/x'). 1번 묶음이 막는 참조.
  // git 이 DLL 을 읽지 못했을 때 내는 문구(윈도우 git: http.c · run-command). 보안 프로그램이 잠깐 막은 경우라 다시 실행한다(runBytes).
  private static final List<String> LIBRARY_LOAD_ERRORS = List.of("LoadLibraryExW() failed", "failed to load library");
  private static final int LIBRARY_RETRIES = 3;
  // 원격 쪽에 그 경로가 없을 때 git show · svn cat 이 내는 문구(LANGUAGE=C) · 오류 번호. 이때만 비교 창 왼쪽을 빈 내용으로 둔다.
  private static final List<String> NOT_ON_REMOTE = List.of("does not exist in", "exists on disk, but not in", "invalid object name", "bad revision",
                                                            "W160013", "E160013", "E195012", "E200009", "path not found");
  // 내 쪽에만 있는 파일의 상태 글자(git status · svn status): 원격에서 읽을 내용이 없다.
  private static final Set<String> NEW_STATUSES = Set.of("??", "?", "A");
  // 자주 나는 git · svn 실패 문구(LANGUAGE=C 영어, svn 오류 번호) → 사용자에게 보일 한 줄 안내 키(reason). 앞 것이 먼저 맞는다. 원문은 「자세히」 · idea.log 에 남는다.
  private static final List<Map.Entry<List<String>, String>> KNOWN_ERRORS = List.of(
    Map.entry(LIBRARY_LOAD_ERRORS, "sync.reason.blocked"),
    Map.entry(List.of("detected dubious ownership"), "sync.reason.ownership"),
    Map.entry(List.of("SSL certificate problem", "server certificate verification failed", "E230001"), "sync.reason.certificate"),
    Map.entry(List.of("Could not resolve host", "Failed to connect", "Connection timed out", "Connection refused", "Operation timed out",
                      "E170013", "E731001", "E731004", "E670008"), "sync.reason.offline"),
    Map.entry(List.of("index.lock", "E155004", "E155037"), "sync.reason.locked"),
    Map.entry(List.of("E155021"), "sync.reason.svn.old"),
    Map.entry(List.of("E215004", "E170001"), "sync.reason.svn.auth"));
  private static final Semaphore LIBRARY_RETRY_SLOT = new Semaphore(1);
  private static final long LIBRARY_RETRY_DELAY_MS = 1000;
  private static final Pattern REF_BLOCKED = Pattern.compile("'(refs/remotes/[^']+)' exists; cannot create 'refs/remotes/[^']+'");
  // 터미널에서 아이디 · 비밀번호를 묻지 않고 곧바로 실패하게 한다(표준 입력이 닫혀 있어 물어도 답할 수 없다).
  private static final String ENV_TERMINAL_PROMPT = "GIT_TERMINAL_PROMPT";
  // git 오류 문구 언어를 영어로 고정해 인증 실패(GIT_AUTH_ERRORS) · 받기 창으로 넘길 실패(PULL_DIALOG_ERRORS)를 알아보고 글자가 깨지지 않게 한다.
  // 메시지 번역만 바꾸고 파일 이름 출력은 그대로다. 모든 git 명령에 넘긴다.
  private static final String ENV_MESSAGE_LANGUAGE = "LANGUAGE";
  private static final String MESSAGE_LANGUAGE_UNTRANSLATED = "C";
  // 서버 명령이 LOW_SPEED_TIME_SEC 초 동안 초당 LOW_SPEED_LIMIT_BYTES 바이트 미만으로 받으면 git 이 끊는다. 반쯤 끊긴 연결이 서버 자리(REMOTE_GIT_SLOTS)를
  // 시간 제한(GIT_LONG_TIMEOUT_SEC)까지 붙잡지 않게 한다. 사용자가 환경 변수로 정해 두었으면 그 값을 쓴다.
  private static final String ENV_LOW_SPEED_LIMIT = "GIT_HTTP_LOW_SPEED_LIMIT";
  private static final String LOW_SPEED_LIMIT_BYTES = "1000";
  private static final String ENV_LOW_SPEED_TIME = "GIT_HTTP_LOW_SPEED_TIME";
  private static final String LOW_SPEED_TIME_SEC = "60";
  // git 설정 이름 http.lowSpeedLimit · http.lowSpeedTime 의 공통 부분(소문자, git 설정 이름은 대소문자를 가리지 않는다).
  private static final String LOW_SPEED_CONFIG = "lowspeed";
  // 한 번에 넘기는 경로 인자 글자 수 상한. 윈도우 명령줄 한도(32767자)에서 실행 파일 경로 · 앞 인자 몫을 넉넉히 남긴다.
  private static final int ARG_CHARS_MAX = 24_000;
  // 경로 인자 하나에 더해지는 글자: 앞 공백과 감싸는 따옴표 둘.
  private static final int ARG_QUOTE_CHARS = 3;
  // .gitignore 에서 글로브로 읽히는 글자와, 줄 맨 앞에서만 뜻이 있는 글자(주석 · 제외 취소). 이름 그대로 맞게 역슬래시를 붙인다.
  private static final String GITIGNORE_SPECIAL = "[]*?\\";
  private static final String GITIGNORE_LEADING = "#!";
  static final String VCS_NAME_SVN = "svn";
  private static final String ACTION_PULL = "Git.Pull";
  // 받기(pullFastForward) 실패 글(LANGUAGE=C 영어 문구)로 넘길 곳을 가른다(pullFallback). 앞의 것이 먼저다.
  // 풀지 않은 충돌 · 끝나지 않은 머지: 받기 전에 충돌부터 푼다.
  private static final List<String> PULL_RESOLVE_ERRORS = List.of("unmerged", "not concluded your merge", "unresolved conflict");
  // 커밋 안 한 변경과 겹침: Stash 하고 받는 IntelliJ Update Project 로.
  private static final List<String> PULL_UPDATE_ERRORS = List.of("would be overwritten");
  // 내 커밋과 갈라짐: IntelliJ 받기 창(ACTION_PULL)으로.
  private static final List<String> PULL_DIALOG_ERRORS = List.of("Not possible to fast-forward");
  // git 이 남은 잠금 파일 때문에 참조를 바꾸지 못했을 때의 글(refs.c: Unable to create '…lock': File exists).
  private static final String STALE_LOCK_ERROR = ".lock': File exists";
  // 받으려는 브랜치가 서버에 없을 때 git fetch 가 내는 글(fetch-pack: couldn't find remote ref).
  private static final String REMOTE_REF_GONE = "couldn't find remote ref";
  /** 추적 브랜치가 서버에 없다고 알게 된 「저장소 경로\n원격/브랜치」. IDE 를 끌 때까지 둔다. */
  private static final Set<String> GONE_UPSTREAMS = ConcurrentHashMap.newKeySet();
  private static final String ACTION_REVERSE_MERGE = "KingGura.ReverseMerge";
  private static final String ACTION_PUSH = "Vcs.Push";
  private static final String ACTION_COMMIT = "CheckinProject";
  // 고른 파일만 체크된 채로 커밋 창을 연다(CommonCheckinFilesAction, VcsDataKeys.FILE_PATHS 를 읽는다).
  private static final String ACTION_COMMIT_FILES = "CheckinFiles";
  // IDE 의 「Update Project」(Ctrl+T). 프로젝트의 모든 VCS 루트를 받는다(Git 은 받기 방식을 묻고, SVN 은 svn update).
  private static final String ACTION_UPDATE_ALL = "Vcs.UpdateProject";
  // 설치본에 같이 넣은 VisualSVN 명령줄 도구(apply_defaults 19 의 SVN 기본 경로와 같은 곳).
  private static final String BUNDLED_SVN = "plugins/kinggura-sync/svn/bin/svn.exe";
  // 윈도우 Git 은 PATH 에 cmd\git.exe 를 둔다. 이것은 설치 폴더의 mingw64\bin\git.exe 를 다시 띄우는 껍데기라 git 한 번에 프로세스가 둘 뜬다.
  private static final String GIT_EXE_NAME = "git.exe";
  private static final String WSL_PATH_PREFIX = "\\\\wsl";
  // 설치 폴더 안 실제 git.exe. 예전 판은 mingw64, 새 판(UCRT 빌드)은 ucrt64 아래에 있다. 앞의 것이 먼저다.
  private static final List<String> GIT_REAL_EXES = List.of("mingw64/bin/git.exe", "ucrt64/bin/git.exe");
  // 설치본에 같이 넣은 MinGit(kit/mingit). PC 에 Git 이 없을 때만 쓴다. 이 exe 는 cmd\git.exe 껍데기 없이 바로 돈다.
  private static final String BUNDLED_GIT = "plugins/kinggura-sync/git/ucrt64/bin/git.exe";
  /** runBytes 가 띄울 git. 처음 한 번 찾는다. */
  private static volatile String gitPath;
  // svn status --xml 의 item 값 가운데 변경으로 볼 것. 서버 쪽(repos-status)은 작업본에만 있는 값이 올 수 없다.
  private static final Set<String> SVN_CHANGED = Set.of("modified", "added", "deleted", "replaced");
  private static final Set<String> SVN_LOCAL_CHANGED = Set.of("modified", "added", "deleted", "replaced", "unversioned", "missing");
  private static final String SVN_ITEM_CONFLICTED = "conflicted";
  private static final String SVN_ITEM_UNVERSIONED = "unversioned";
  private static final String SVN_ITEM_MISSING = "missing";
  private static final String SVN_ITEM_MODIFIED = "modified";
  // 문서 형식별 파일 첫 바이트. Office Open XML · HWPX 는 ZIP(PKZIP 로컬 파일 머리), 옛 Office · HWP 5 는 OLE 복합 문서(MS-CFB), PDF 는 「%PDF」(ISO 32000).
  private static final byte[] ZIP_MAGIC = {'P', 'K', 3, 4};
  private static final byte[] OLE_MAGIC = {(byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0, (byte) 0xA1, (byte) 0xB1, 0x1A, (byte) 0xE1};
  private static final byte[] PDF_MAGIC = {'%', 'P', 'D', 'F'};
  private static final Map<String, byte[]> DOCUMENT_MAGIC = Map.ofEntries(
    Map.entry("docx", ZIP_MAGIC), Map.entry("xlsx", ZIP_MAGIC), Map.entry("pptx", ZIP_MAGIC),
    Map.entry("docm", ZIP_MAGIC), Map.entry("xlsm", ZIP_MAGIC), Map.entry("pptm", ZIP_MAGIC), Map.entry("hwpx", ZIP_MAGIC),
    Map.entry("doc", OLE_MAGIC), Map.entry("xls", OLE_MAGIC), Map.entry("ppt", OLE_MAGIC), Map.entry("hwp", OLE_MAGIC),
    Map.entry("pdf", PDF_MAGIC));
  // 새 파일 표시. Git 은 "??", SVN 은 "?"(svn 자체 표기). 되돌리기에서 제외하는 기준이다.
  private static final Set<String> UNTRACKED_STATUS = Set.of("??", "?");
  // Git 상태 글자 가운데 경로가 HEAD 에 없을 수 있는 것: 추가 · 이름 바꿈 · 복사. restore --worktree 를 하면 파일이 지워진다.
  private static final String GIT_NEW_PATH_LETTERS = "ARC";
  private static final String SVN_IGNORE_PROP = "svn:ignore";
  // 서버에 붙는 svn 명령은 인증서 · 로그인을 묻지 않고 바로 실패하게 한다. 숨은 콘솔에서 답을 기다리며 시간 제한까지 멈추지 않게 한다.
  private static final String SVN_NO_PROMPT = "--non-interactive";
  // svn update 가 낸 충돌은 표시만 하고 둔다(--accept postpone). --non-interactive 만 주면 svn 1.10 부터 「추천 해결」을 하며 트리 충돌의 내력을 서버에 묻는데,
  // svn 1.14 는 그 조회에서 assertion(libsvn_client/conflicts.c, start_rev > end_rev, E235000)으로 멈추는 경우가 있다. 충돌은 동기화 창 충돌 묶음에서 다룬다.
  private static final String SVN_ACCEPT = "--accept";
  private static final String SVN_POSTPONE = "postpone";
  // svn propget 이 속성이 없을 때 내는 경고 코드(svn 1.9 부터 종료 코드 1 과 함께 나온다).
  private static final String SVN_PROPERTY_NOT_FOUND = "W200017";
  // git ls-files -v 의 첫 글자: skip-worktree 는 'S', assume-unchanged 는 소문자(h · s 등).
  private static final char SKIP_WORKTREE_TAG = 'S';
  // svn 은 오류 문구를 운영체제 문자셋(한국어 윈도우는 CP949)으로 낸다. Java 18 부터 기본 문자셋은 UTF-8 이라 native.encoding 을 쓴다.
  private static final Charset NATIVE_CHARSET = Charset.forName(System.getProperty("native.encoding", Charset.defaultCharset().name()));

  private final Project project;
  private final Tree tree = new Tree(new DefaultTreeModel(new DefaultMutableTreeNode()));
  private final DiffRequestPanel diffPanel;
  private final SimpleColoredComponent title = new SimpleColoredComponent();
  /** 비교 칸 머리: 파일 이름 · 「원격 ↔ 내 작업본」. 파일을 고르지 않았으면 머리 줄째 숨긴다. */
  private final SimpleColoredComponent diffTitle = new SimpleColoredComponent();
  private final JPanel diffHead = new JPanel(new BorderLayout());
  private final JPanel diffSide = new JPanel(new BorderLayout());
  private final SimpleColoredComponent status = new SimpleColoredComponent();
  /** 원격을 받아 오는 동안 요약 뒤에 보이는 진행 막대와 글. 전체 새로고침은 끝난 저장소 수로 찬다. */
  private final Gauge gauge = new Gauge("");
  // 목록 우클릭 메뉴가 아래 단추와 같은 동작을 하도록 단추를 눌러 부른다.
  private JButton pullButton;
  private JButton pullAllButton;
  // 받기(git pull · svn update)가 도는 수(EDT 에서만 바꾸고, 도구줄은 작업 스레드에서 읽는다). 0 보다 크면 받기 단추 둘과 새로고침을 막는다(같은 작업본에 svn update · status 가 겹치면 잠금 오류).
  private volatile int pulling;
  private JButton pushButton;
  private JButton resolveButton;
  // 새로고침이 도는 동안 참(EDT 에서만 바꾸고, 도구줄은 작업 스레드에서 읽는다). 도구줄의 새로고침 동작은 이 값이 참이면 꺼진다.
  private volatile boolean busy;
  // 새로고침이 도는 동안 VCS 매핑이 바뀌었다(EDT 에서만). 끝나면 한 번만 다시 새로고침한다(fetch 가 겹치지 않게).
  private boolean refreshAgain;
  // 미뤄 둔 새로고침이 모두 자동 확인에서 왔는가(EDT 에서만). 자동이면 지난번에도 실패한 저장소의 풍선을 다시 띄우지 않는다.
  private boolean refreshAgainAuto;
  // 새로고침이 도는 동안 VCS 매핑이 바뀌었다(EDT 에서만). 끝나면 mappingChanged 를 한 번 한다.
  private boolean remapAgain;
  // 조회 뒤 매핑에 목록에 없는 저장소가 생겼다(EDT 에서만). 위쪽 줄에 「새로고침 필요」를 붙이고, 전체 새로고침이 끝나면 내린다.
  private boolean unlisted;
  // 위쪽 요약 끝의 회색 글(「원격 확인 HH:mm」 등, EDT 에서만). fetch 없는 다시 비교 뒤에도 같은 글로 요약을 다시 그린다.
  private String summaryTail = "";

  private volatile List<Repo> repos = List.of();
  private List<Change> changes = List.of();
  // 비교를 시작할 때마다 하나 올린다(EDT 에서만). 늦게 끝난 옛 비교가 새 결과를 덮지 않게 끝날 때 이 값과 맞춰 본다.
  private int compareSeq;
  // 저장소별 다시 비교 차례(EDT 에서만). 저장소 하나 비교가 겹치면 그 저장소에서 마지막에 시작한 비교 결과만 쓴다.
  private final Map<File, Integer> rootSeqs = new HashMap<>();
  private volatile Kind modeFilter;  // null 이면 전체. 도구줄은 작업 스레드에서 읽는다.
  // 알림을 모아 두었다가 다시 비교할 저장소(EDT 에서만). Git 알림이 온 루트, 변경 목록에서 경로가 달라진 곳(Git · SVN).
  private final Set<File> pendingRoots = new HashSet<>();
  private final Set<String> pendingPaths = new HashSet<>();
  // 알림 때 브랜치가 목록의 것과 달라진 Git 루트(EDT 에서만). 추적 브랜치도 바뀌므로 저장소 정보부터 다시 읽는다.
  private final Set<File> switchedRoots = new HashSet<>();
  // Git 루트별 마지막 알림 때의 브랜치(EDT 에서만).
  private final Map<File, String> lastBranch = new HashMap<>();
  // 이 창이 fetch 중인 Git 루트. 그동안 오는 저장소 알림은 fetch 가 낸 것이라 다시 비교하지 않는다.
  private final Set<File> fetching = ConcurrentHashMap.newKeySet();
  // fetch · pull 중에 저장소 알림이 온 Git 루트. 그 사이 끝난 IntelliJ Push 일 수 있어, 받기가 끝나면(unlockFetch) 한 번 다시 비교한다.
  private final Set<File> missedRoots = ConcurrentHashMap.newKeySet();
  // 알림을 모아 마지막 알림 뒤 REPO_CHANGE_DELAY_MS 에 한 번 비교하는 타이머(EDT 에서만).
  private javax.swing.Timer debounce;
  // SVN 루트별 마지막 서버 확인(svn status -u)의 들어올 변경(경로 → 상태 글자). 작업본만 다시 비교할 때 들어올 변경을 이것으로 가른다.
  // 서버 확인이 실패하면 지워 그때 목록(작업본만)과 맞춘다.
  private final Map<File, Map<String, String>> svnIncoming = new ConcurrentHashMap<>();
  // 창이 숨어 있는지(stateChanged 에서 갱신). 숨어 있는 동안 온 알림은 다시 비교하지 않고 stale 만 세워 두었다가 창이 보일 때 한 번 비교한다.
  private volatile boolean hidden;
  private volatile boolean stale;
  // 지난 변경 목록 알림 때 IDE 가 알던 작업본 변경 · 새 파일 경로. 다음 알림과 비교해 달라진 경로만 본다(알림 스레드에서만).
  private volatile Set<String> lastLocalPaths = Set.of();
  // Git 루트별 역머지 기준 브랜치와의 차이(「develop 에서 받을 커밋 3개 · 내 파일 2개 겹침」). 기준 브랜치를 고른 적 없거나 같으면 없다.
  private final Map<File, ReverseNote> reverseNotes = new ConcurrentHashMap<>();

  // Git 저장소가 합치기 · rebase · cherry-pick · revert 도중에 멈춰 있으면 그 안내(저장소 줄 끝 주황). compare 가 채운다.
  private final Map<File, String> repoStates = new ConcurrentHashMap<>();
  // 대소문자만 다른 경로가 둘 이상 커밋돼 있어 윈도우에서 한 파일로 겹친 경로들(저장소 줄 끝 주황, 풍선 도움말에 목록). ls-files 를 읽는 비교가 채운다.
  private final Map<File, List<String>> caseClashes = new ConcurrentHashMap<>();
  // 원격 확인(fetch · svn status -u)에 실패한 저장소와 그 오류. 저장소 줄 끝에 빨간 표시, 풍선 도움말에 오류 원문.
  private final Map<File, String> repoErrors = new ConcurrentHashMap<>();
  // 마지막 전체 원격 확인 시각(EDT 에서만). 0 이면 아직 없음.
  private long lastCheck;
  // 위쪽 상태 글이 요약(showSummary)인지(EDT 에서만). 진행 · 알림 글이면 「N분 전」을 다시 그리지 않는다.
  private boolean summaryShown;
  // 폴더별로 묶어 보기(도구줄 토글, IDE 를 다시 켜도 남는다).
  private volatile boolean byFolder = PropertiesComponent.getInstance().getBoolean(GROUP_BY_FOLDER_KEY);

  // 저장소별 마지막 git status -b 의 앞선 · 뒤진 커밋 수. Push 단추 숫자와 받을 저장소 고르기에 쓴다. compare 가 채운다.
  private final Map<File, Tracking> tracking = new ConcurrentHashMap<>();
  // 새로고침이 도는 동안 들어온 저장소 하나 새로고침(EDT 에서만). 끝나면 차례로 한다(같은 저장소 fetch · 목록 바꾸기가 겹치지 않게).
  private final Map<File, Queued> queuedRepos = new LinkedHashMap<>();

  /** 차례를 기다리는 저장소 하나 새로고침. fetch 가 거짓이면 서버에 묻지 않고 저장소 정보부터 다시 읽어 비교만 한다(브랜치 전환 뒤). */
  private record Queued(Vcs vcs, boolean fetch) {}

  /** 추적 브랜치보다 앞선(올릴) · 뒤진(받을) 커밋 수. */
  record Tracking(int ahead, int behind) {}

  /** 위쪽 줄 · 저장소 줄 끝에 붙는 역머지 안내. warn 이면 내 파일과 겹쳐 주황으로 보인다. error 는 세지 못했을 때 git 오류 원문(풍선 도움말), 아니면 null. */
  // text: 받을 커밋 · 겹침 조각(없으면 null), ahead: 기준 브랜치로 보낼 내 커밋 조각(없으면 null). 둘 다 null 이면 안내를 두지 않는다.
  record ReverseNote(String text, boolean warn, String error, String ahead) {}

  // 저장소별 마지막으로 센 역머지 안내와 그때 읽은 상태(updateReverseNote 의 key). note 가 null 이면 안내 없음.
  private record CachedNote(String key, ReverseNote note) {}
  private final Map<File, CachedNote> noteCache = new ConcurrentHashMap<>();

  // 저장소별 마지막 「들어올 · 나갈 커밋」 목록(diff HEAD...@{u} · log @{u}..HEAD 출력)과 그때의 HEAD · @{u} 커밋(remoteKey).
  // 두 출력은 그 두 커밋으로만 정해지므로, 파일 저장마다 하는 비교는 두 커밋이 같으면 git 을 띄우지 않고 이것을 쓴다.
  private record CachedLists(String key, String incoming, String outgoing) {}
  private final Map<File, CachedLists> listCache = new ConcurrentHashMap<>();

  // 아래 단추 줄의 바탕색(흰 글자). 같은 일은 같은 색: 받기는 IntelliJ 기본 단추 파랑, 올리기 초록, 충돌 붉은색, 브랜치 합치기 보라.
  private static final JBColor PUSH_BG = new JBColor(0x2F8F5B, 0x3A8F5E);
  static final JBColor RESOLVE_BG = new JBColor(0xD9534F, 0xC75450);
  private static final JBColor MERGE_BG = new JBColor(0x7A52C7, 0x8B6BD1);

  SyncPanel(Project project, Disposable parent) {
    super(true, true);
    this.project = project;
    this.diffPanel = DiffManager.getInstance().createRequestPanel(project, parent, null);
    diffPanel.setRequest(new MessageDiffRequest(SyncBundle.message("sync.diff.empty")));

    // IntelliJ 기본 창처럼 위쪽은 아이콘 도구줄(새로고침 · 보기 거르기), 그 오른쪽에 저장소 이름과 상태 글.
    // 창 머리 아래 선은 IntelliJ 가 그으므로 스크롤 상자는 테두리 없이, 칸막이는 1픽셀로 둔다.
    DefaultActionGroup actions = new DefaultActionGroup();
    actions.add(new RefreshAction("sync.refresh.all", AllIcons.Actions.Refresh, this::refresh));
    actions.add(new RefreshAction("sync.refresh.selected", SELECTED_REFRESH_ICON, this::refreshSelected));
    actions.addSeparator();
    // 보기 거르기는 아이콘 없이 글만(시안). 눌린 것은 도구줄 눌림 바탕으로 보인다.
    actions.add(new ModeAction("sync.mode.all", null));
    actions.add(new ModeAction("sync.mode.incoming", Kind.INCOMING));
    actions.add(new ModeAction("sync.mode.outgoing", Kind.OUTGOING));
    actions.add(new ModeAction("sync.mode.unresolved", Kind.UNRESOLVED));
    actions.add(new ModeAction("sync.mode.both", Kind.BOTH));
    // IntelliJ 변경 트리와 같은 모두 펼치기 · 모두 접기 · 폴더별 묶기.
    actions.addSeparator();
    DefaultTreeExpander expander = new DefaultTreeExpander(tree);
    actions.add(CommonActionsManager.getInstance().createExpandAllAction(expander, tree));
    actions.add(CommonActionsManager.getInstance().createCollapseAllAction(expander, tree));
    actions.add(new GroupByFolderAction());
    ActionToolbar toolbar = ActionManager.getInstance().createActionToolbar(TOOLBAR_PLACE, actions, true);
    toolbar.setTargetComponent(this);
    title.setOpaque(false);
    status.setOpaque(false);
    title.append(SyncBundle.message("sync.title"));
    // 위쪽 줄의 역머지 안내(「develop 에서 받을 커밋 3개」)를 누르면 Reverse Merge 창을 그 저장소로 연다.
    title.addMouseListener(new MouseAdapter() {
      @Override
      public void mouseClicked(MouseEvent e) {
        if (repos.size() == 1 && reverseNotes.containsKey(repos.get(0).root())) openReverseMerge(repos.get(0));
      }
    });
    JPanel labels = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(GAP), 0));
    labels.add(title);
    labels.add(status);
    labels.add(gauge);
    // FlowLayout 은 줄을 위에 붙이므로, 도구줄 높이에 맞춰 세로 가운데로 놓는다.
    JPanel middle = new JPanel(new GridBagLayout());
    GridBagConstraints left = new GridBagConstraints();
    left.weightx = 1;
    left.fill = GridBagConstraints.HORIZONTAL;
    middle.add(labels, left);
    JPanel top = new JPanel(new BorderLayout());
    top.add(toolbar.getComponent(), BorderLayout.WEST);
    top.add(middle, BorderLayout.CENTER);
    // 시안: 도구줄 아래에 창 너비 전체로 경계선 하나. 왼쪽 목록과 오른쪽 비교 칸이 그 아래에서 같은 높이로 시작한다.
    top.setBorder(JBUI.Borders.customLineBottom(JBColor.border()));
    JPanel head = new JPanel(new BorderLayout());
    head.add(top, BorderLayout.CENTER);
    head.add(gauge.line(), BorderLayout.SOUTH);
    setToolbar(head);

    OnePixelSplitter splitter = new OnePixelSplitter(false, SPLITTER_KEY, TREE_PROPORTION);
    // 칸 안 글(긴 경로 · 비교 창 머리)의 최소 폭이 분할 비율을 이기지 않게 한다.
    splitter.setHonorComponentsMinimumSize(false);
    // 트리에서 고른 파일을 IDE 에 알려 우클릭의 IntelliJ 기본 동작(Jump to Source · Show History 등)이 그 파일로 돈다.
    splitter.setFirstComponent(new TreeData(ScrollPaneFactory.createScrollPane(tree, true)));
    // 비교 칸 머리(시안): 파일 이름 · 「원격 ↔ 내 작업본」.
    diffTitle.setOpaque(false);
    diffHead.add(diffTitle, BorderLayout.CENTER);
    // 닫기: 비교 칸을 접어 목록만 남긴다. 목록에서 파일을 다시 고르면 열린다.
    diffHead.add(new InplaceButton(SyncBundle.message("sync.diff.close"), AllIcons.Actions.Close, e -> diffSide.setVisible(false)), BorderLayout.EAST);
    diffHead.setBorder(JBUI.Borders.compound(JBUI.Borders.customLineBottom(JBColor.border()), JBUI.Borders.empty(GAP / 2, GAP)));
    diffHead.setVisible(false);
    diffSide.add(diffHead, BorderLayout.NORTH);
    diffSide.add(diffPanel.getComponent(), BorderLayout.CENTER);
    splitter.setSecondComponent(diffSide);

    // 아래 단추 줄: 위쪽 1픽셀 선으로 목록과 가르고, 단추 사이 · 가장자리는 IntelliJ 기본 간격.
    JPanel bottom = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(GAP), JBUI.scale(GAP / 2)));
    bottom.setBorder(JBUI.Borders.customLineTop(JBColor.border()));
    // 받기(Pull)는 이 창의 주된 동작이라 기본 단추 모양으로 둔다.
    JButton pull = actionButton(SyncBundle.message("sync.button.pull"), IconLoader.getIcon(PULL_SELECTED_ICON, SyncPanel.class), ACTION_PULL, true);
    pullButton = pull;
    pull.putClientProperty(DarculaButtonUI.DEFAULT_STYLE_KEY, Boolean.TRUE);
    JButton pullAll = actionButton(SyncBundle.message("sync.button.update.all"), IconLoader.getIcon(PULL_ALL_ICON, SyncPanel.class), ACTION_UPDATE_ALL, false);
    pullAll.putClientProperty(DarculaButtonUI.DEFAULT_STYLE_KEY, Boolean.TRUE);
    pullAllButton = pullAll;
    bottom.add(pullAll);
    bottom.add(pull);
    // 올리기: 고른 저장소(없으면 전부)로 IntelliJ Push 창. 커밋하고 올리기: 커밋 창을 연다(그 창의 Commit and Push 로 한 번에).
    pushButton = actionButton(SyncBundle.message("sync.button.push"), IconLoader.getIcon(PUSH_ICON, SyncPanel.class), ACTION_PUSH, true);
    bottom.add(tint(pushButton, PUSH_BG));
    bottom.add(tint(actionButton(SyncBundle.message("sync.button.commit.push"), null, ACTION_COMMIT, false), PUSH_BG));
    // 충돌 풀기는 IntelliJ Resolve Conflicts 대신 ConflictResolve 로 연다(Stash 충돌의 좌우 · SVN 충돌).
    resolveButton = new JButton(SyncBundle.message("sync.button.resolve"));
    resolveButton.setFocusable(false);
    resolveButton.addActionListener(e -> resolveConflicts());
    bottom.add(tint(resolveButton, RESOLVE_BG));
    // 고른 저장소(없으면 지금 저장소)로 Merge Branches 창을 연다.
    bottom.add(tint(actionButton(SyncBundle.message("sync.button.reverse"), null, ACTION_REVERSE_MERGE, true), MERGE_BG));
    JPanel content = new JPanel(new BorderLayout());
    content.add(splitter, BorderLayout.CENTER);
    content.add(bottom, BorderLayout.SOUTH);
    setContent(content);

    tree.setRootVisible(false);
    updateEmptyText();
    // 묶음 줄과 파일 줄은 종류별로 IDE 의 파일 상태 색(테마를 따름)으로 그린다. 충돌 빨강 · 들어올 파랑(수정됨) · 나갈 보라(병합됨).
    // 묶음 줄: 굵은 이름 · 회색 개수. 파일 줄: 회색 상태 글자 · 이름 · 회색 상위 폴더(길면 가운데를 … 로 줄임), 풍선 도움말은 전체 경로.
    ColoredTreeCellRenderer renderer = new ColoredTreeCellRenderer() {
      @Override
      public void customizeCellRenderer(JTree t, Object value, boolean selected, boolean expanded, boolean leaf, int row, boolean hasFocus) {
        DefaultMutableTreeNode node = (DefaultMutableTreeNode) value;
        Color color = colorOf(kindOf(node));
        Object item = node.getUserObject();
        setToolTipText(null);
        if (item instanceof Folder folder) {
          setIcon(AllIcons.Nodes.Folder);
          append(folder.path().isEmpty() ? "/" : folder.path(), SimpleTextAttributes.GRAYED_ATTRIBUTES);
        }
        else if (item instanceof Group group) {
          append(group.kind().label(), new SimpleTextAttributes(SimpleTextAttributes.STYLE_BOLD, color));
          append(" " + group.count(), SimpleTextAttributes.GRAYED_ATTRIBUTES);
        }
        else if (item instanceof Change change) {
          String path = change.path();
          int slash = nameSlash(path);
          String name = path.substring(slash + 1);
          Font label = JBUI.Fonts.label();
          FontMetrics metrics = getFontMetrics(label);
          // 상태 글이 견본보다 길어도(「Assume Unchanged」) 파일 이름과 붙지 않게 틈은 늘 더한다.
          int statusWidth = Math.max(metrics.stringWidth(STATUS_SAMPLE), metrics.stringWidth(change.status())) + JBUI.scale(GAP / 2);
          setIcon(new StatusIcon(change.status(), SimpleTextAttributes.GRAYED_ATTRIBUTES.getFgColor(), label, statusWidth, metrics.getHeight()));
          append(name, new SimpleTextAttributes(SimpleTextAttributes.STYLE_PLAIN, color));
          if (slash > 0 && !byFolder) append("  " + shortDir(path.substring(0, slash)), SimpleTextAttributes.GRAYED_ATTRIBUTES);
          setToolTipText(path);
        }
        else {
          if (item instanceof Repo repo) {
            // 시안 모양: 저장소 이름은 굵게, 옆에 브랜치만 흐리게(Git). 원격 브랜치는 풍선 도움말로.
            // 원격 확인에 실패한 저장소 줄은 글 뒤를 붉은 바탕으로 칠한다(시안). 고른 줄은 선택 색을 그대로 둔다.
            String error = repoErrors.get(repo.root());
            Color errorBg = error != null && !selected ? JBUI.CurrentTheme.Banner.ERROR_BACKGROUND : null;
            append(repo.root().getName(), new SimpleTextAttributes(errorBg, null, null, SimpleTextAttributes.STYLE_BOLD));
            append("  " + (repo.vcs() == Vcs.GIT ? repo.branch() : repo.label()),
                   new SimpleTextAttributes(errorBg, SimpleTextAttributes.GRAYED_ATTRIBUTES.getFgColor(), null, SimpleTextAttributes.STYLE_PLAIN));
            setToolTipText(repo.label());
            appendReverseNote(this, repo, (Runnable) () -> openReverseMerge(repo));
            appendRepoWarnings(this, repo);
            if (error != null) {
              append("   " + SyncBundle.message("sync.repo.failed"),
                     new SimpleTextAttributes(errorBg, SimpleTextAttributes.ERROR_ATTRIBUTES.getFgColor(), null, SimpleTextAttributes.STYLE_PLAIN));
              setToolTipText(error);
            }
          }
          else append(Objects.toString(item, ""));
        }
      }
    };
    tree.setCellRenderer(renderer);
    // 저장소 줄의 역머지 안내는 링크처럼 눌러 그 저장소로 Merge Branches 를 연다(조각의 tag 가 Runnable).
    new TreeLinkMouseListener(renderer).installOn(tree);
    ToolTipManager.sharedInstance().registerComponent(tree);
    tree.getSelectionModel().setSelectionMode(TreeSelectionModel.DISCONTIGUOUS_TREE_SELECTION);
    tree.addTreeSelectionListener(e -> {
      showSelectedDiff();
      updateButtons();
    });
    // IntelliJ 변경 트리처럼 글자를 치면 이름으로 찾고, 파일 줄을 두 번 누르거나 F4(Edit Source) · Enter 로 편집기에 연다.
    TreeSpeedSearch.installOn(tree, false, SyncPanel::speedSearchText);
    new DoubleClickListener() {
      @Override protected boolean onDoubleClick(@NotNull MouseEvent e) { return openSelectedFiles(); }
    }.installOn(tree);
    DumbAwareAction.create(e -> openSelectedFiles())
      .registerCustomShortcutSet(new CompositeShortcutSet(CommonShortcuts.getEditSource(), CommonShortcuts.ENTER), tree, parent);
    DumbAwareAction.create(e -> refreshSelected())
      .registerCustomShortcutSet(CustomShortcutSet.fromString(REFRESH_SHORTCUT), tree, parent);
    // 우클릭한 줄이 고른 줄이 아니면 그 줄을 고른 뒤 메뉴를 띄운다(메뉴 내용은 고른 줄로 정한다). 메뉴 키 · Shift+F10 도 같은 메뉴.
    tree.addMouseListener(new MouseAdapter() {
      @Override public void mousePressed(MouseEvent e) { selectClicked(e); }
      @Override public void mouseReleased(MouseEvent e) { selectClicked(e); }
    });
    PopupHandler.installPopupMenu(tree, new PopupGroup(), POPUP_PLACE);

    // 커밋 · Push · Pull · 브랜치 전환으로 Git 상태가 바뀌면 그 저장소만 fetch 없이 다시 비교한다.
    // 변경 목록이 갱신되면(편집 · 저장마다 온다) 변경 · 새 파일 경로가 달라진 저장소(Git · SVN)만 다시 비교한다.
    // 이 알림으로 하는 비교는 서버에 묻지 않는다. SVN 의 들어올 변경은 마지막 서버 확인 결과를 쓴다.
    // 한 동작에 알림이 여러 번 오므로 마지막 알림 뒤 잠깐 기다렸다가 한 번만 비교한다.
    debounce = new javax.swing.Timer(REPO_CHANGE_DELAY_MS, e -> recomparePending());
    debounce.setRepeats(false);
    Disposer.register(parent, debounce::stop);
    project.getMessageBus().connect(parent).subscribe(GitRepository.GIT_REPO_CHANGE,
      (GitRepositoryChangeListener) repository -> {
        File root = new File(repository.getRoot().getPath());
        if (fetching.contains(root)) {
          missedRoots.add(root);
          return;
        }
        // 브랜치가 없는(detached) HEAD 는 rev-parse --abbrev-ref 처럼 "HEAD" 로 본다.
        String branch = Objects.requireNonNullElse(repository.getCurrentBranchName(), "HEAD");
        // 추적 브랜치가 생겼는지는 IntelliJ 가 방금 읽은 저장소 정보로 본다(알림마다 git 을 띄우지 않는다).
        // 설정만 있고 받아 둔 원격 브랜치가 없으면(서버에서 지운 브랜치, @{u} 실패) 생긴 것으로 보지 않는다. 알림마다 저장소 정보를 다시 읽지 않게 한다.
        git4idea.GitLocalBranch local = repository.getCurrentBranch();
        git4idea.repo.GitBranchTrackInfo trackInfo = local == null ? null : repository.getBranchTrackInfo(local.getName());
        boolean tracked = trackInfo != null && repository.getBranches().getHash(trackInfo.getRemoteBranch()) != null;
        SwingUtilities.invokeLater(() -> {
          // 브랜치가 바뀌었거나 (Push 로) 추적 브랜치가 생긴 저장소는 저장소 정보부터 다시 읽는다(recomparePending, 서버에 묻지 않는다).
          boolean moved = !branch.equals(lastBranch.put(root, branch));
          for (Repo repo : repos) {
            if (repo.vcs() != Vcs.GIT || !repo.root().equals(root)) continue;
            if ((moved && !branch.equals(repo.branch())) || (repo.upstream() == null && tracked)) switchedRoots.add(root);
          }
          pendingRoots.add(root);
          debounce.restart();
        });
      });
    project.getMessageBus().connect(parent).subscribe(ChangeListListener.TOPIC, new ChangeListListener() {
      @Override public void changeListUpdateDone() {
        // 창이 숨어 있으면 경로를 모으지 않는다. 창이 보일 때 모든 저장소를 다시 비교한다.
        if (hidden) {
          stale = true;
          return;
        }
        Set<String> now = localChangePaths();
        Set<String> moved = new HashSet<>(now);
        moved.removeAll(lastLocalPaths);
        for (String path : lastLocalPaths) {
          if (!now.contains(path)) moved.add(path);
        }
        lastLocalPaths = now;
        SwingUtilities.invokeLater(() -> { pendingPaths.addAll(moved); debounce.restart(); });
      }
    });
    project.getMessageBus().connect(parent).subscribe(ToolWindowManagerListener.TOPIC, new ToolWindowManagerListener() {
      @Override public void stateChanged(@org.jetbrains.annotations.NotNull ToolWindowManager manager) {
        ToolWindow window = manager.getToolWindow(SyncToolWindowFactory.ID);
        hidden = window != null && !window.isVisible();
        if (!hidden && stale) {
          stale = false;
          // 숨어 있는 동안 브랜치가 바뀐 저장소는 옛 브랜치 정보로 비교하지 않고 recomparePending 이 정보부터 다시 읽는다.
          List<Repo> same = new ArrayList<>();
          for (Repo repo : repos) {
            if (!switchedRoots.contains(repo.root())) same.add(repo);
          }
          recompare(same, false, true);
          if (!switchedRoots.isEmpty() || refreshAgain || !queuedRepos.isEmpty()) debounce.restart();
        }
      }
    });
    // 매핑이 바뀌어도(IDE 시작 · 저장소 열기 · 닫기) 서버에 묻지 않는다. 조회는 사용자가 누를 때만 한다.
    project.getMessageBus().connect(parent).subscribe(ProjectLevelVcsManager.VCS_CONFIGURATION_CHANGED,
      (com.intellij.openapi.vcs.VcsMappingListener) () -> SwingUtilities.invokeLater(this::mappingChanged));
    javax.swing.Timer tick = new javax.swing.Timer(TICK_MS, e -> tick());
    tick.start();
    Disposer.register(parent, tick::stop);
  }

  /** 1분마다: 위쪽 「원격 확인 N분 전」을 다시 그리고, 설정의 자동 원격 확인 간격이 지났으면 새로고침한다. 창이 숨어 있거나 도는 중이면 하지 않는다. */
  private void tick() {
    if (busy || hidden) return;
    if (summaryShown && summaryTail == null) showSummary(changes, null);
    long every = TimeUnit.MINUTES.toMillis(SyncSettings.autoMinutes());
    // 받기 · Merge Branches · 체크아웃이 도는 저장소가 있으면 이번 회차는 건너뛴다(lastCheck 를 두어 1분 뒤 다시 본다). 도중의 작업본을 읽지 않게 한다.
    if (every > 0 && lastCheck > 0 && System.currentTimeMillis() - lastCheck >= every && !anyChanging()) refresh(true);
  }

  /** 트리 줄을 감싸 고른 파일 · 저장소를 IDE 동작에 알린다(VIRTUAL_FILE · NAVIGATABLE · FILE_PATH 등). */
  private final class TreeData extends JPanel implements UiDataProvider {
    TreeData(JComponent content) {
      super(new BorderLayout());
      add(content, BorderLayout.CENTER);
    }

    @Override
    public void uiDataSnapshot(@NotNull DataSink sink) {
      List<VirtualFile> files = new ArrayList<>();
      List<FilePath> paths = new ArrayList<>();
      List<Navigatable> targets = new ArrayList<>();
      for (Change c : selectedChanges()) {
        File file = new File(c.repo().root(), c.path());
        paths.add(VcsUtil.getFilePath(file, false));
        VirtualFile vf = LocalFileSystem.getInstance().findFileByIoFile(file);
        if (vf == null || vf.isDirectory()) continue;
        files.add(vf);
        targets.add(new OpenFileDescriptor(project, vf));
      }
      Repo repo = selectedRepo();
      if (files.isEmpty() && repo != null && selectedChanges().isEmpty()) {
        VirtualFile root = LocalFileSystem.getInstance().findFileByIoFile(repo.root());
        if (root != null) files.add(root);
      }
      if (!files.isEmpty()) {
        sink.set(CommonDataKeys.VIRTUAL_FILE, files.get(0));
        sink.set(CommonDataKeys.VIRTUAL_FILE_ARRAY, files.toArray(VirtualFile[]::new));
      }
      if (!targets.isEmpty()) sink.set(CommonDataKeys.NAVIGATABLE_ARRAY, targets.toArray(Navigatable[]::new));
      if (!paths.isEmpty()) {
        sink.set(VcsDataKeys.FILE_PATH, paths.get(0));
        sink.set(VcsDataKeys.FILE_PATHS, paths);
      }
    }
  }

  /** 트리 우클릭 메뉴. 고른 줄에 따라 내용이 바뀐다(popupActions). */
  private final class PopupGroup extends ActionGroup implements DumbAware {
    @Override public @NotNull ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.EDT; }
    @Override public AnAction @NotNull [] getChildren(AnActionEvent e) { return popupActions().toArray(AnAction.EMPTY_ARRAY); }
  }

  private void selectClicked(MouseEvent e) {
    if (!e.isPopupTrigger()) return;
    TreePath clicked = tree.getPathForLocation(e.getX(), e.getY());
    if (clicked != null && !tree.isPathSelected(clicked)) tree.setSelectionPath(clicked);
  }

  /** 메뉴 항목 하나. 누르면 run 을 부른다. */
  private static AnAction item(String text, Icon icon, Runnable run) {
    return DumbAwareAction.create(text, icon, e -> run.run());
  }

  /** IntelliJ 기본 동작을 메뉴에 붙인다. 이 판에 없는 동작이면 건너뛴다. */
  private static void addStock(List<AnAction> items, List<String> ids) {
    for (String id : ids) {
      AnAction action = ActionManager.getInstance().getAction(id);
      if (action != null) items.add(action);
    }
  }

  /**
   * 이클립스 Synchronize 의 우클릭 메뉴. 여러 파일(여러 저장소)을 골라도 된다.
   * 파일 줄: 받기 · 커밋 · 올리기 · 충돌 해결, 무시 목록에 넣기 · 변경 되돌리기, 아래에 IntelliJ 기본 동작.
   * 묶음 · 폴더 줄: 그 아래 파일 전부로 받기 · 커밋 · 올리기 · 충돌 해결 · 변경 되돌리기.
   * 저장소 줄: repoActions.
   */
  private List<AnAction> popupActions() {
    List<AnAction> items = new ArrayList<>();
    List<Change> all = selectedChanges();
    List<Change> grouped = selectedGroupChanges();
    if (all.isEmpty() && grouped.isEmpty()) {
      if (tree.getLastSelectedPathComponent() instanceof DefaultMutableTreeNode node && node.getUserObject() instanceof Repo repo) {
        return repoActions(repo);
      }
      return items;
    }
    addSyncItems(items, grouped.isEmpty() ? all : grouped);
    // 묶음 줄만 골랐으면 무시 목록 · 모른 척하기 없이 되돌리기만 둔다(수십 개 파일을 한 번에 무시하지 않게).
    if (all.isEmpty()) {
      List<Change> revertable = grouped.stream().filter(c -> undoOf(c) == Undo.REVERT).toList();
      if (!revertable.isEmpty()) {
        int skipped = (int) grouped.stream().filter(c -> undoOf(c) == Undo.UNSTAGE).count();
        items.add(Separator.getInstance());
        items.add(item(SyncBundle.message("sync.menu.revert", revertable.size()), null, () -> revert(revertable, skipped)));
      }
      return items;
    }
    items.add(Separator.getInstance());
    // 모른 척 중인 파일은 변경이 아니므로 무시 · 되돌리기 대신 풀기만 둔다.
    List<Change> assumed = all.stream().filter(c -> c.kind() == Kind.ASSUMED).toList();
    if (!assumed.isEmpty()) {
      items.add(item(SyncBundle.message("sync.menu.unassume", assumed.size()), null, () -> assumeUnchanged(assumed, false)));
    }
    List<Change> selected = all.stream().filter(c -> c.kind() != Kind.ASSUMED).toList();
    if (!selected.isEmpty()) {
      items.add(Separator.getInstance());
      // 무시 목록은 아직 추적하지 않는 새 파일에만 듣는다. 이미 추적 중인 파일은 아래 모른 척하기로 뺀다.
      List<Change> ignorable = selected.stream().filter(c -> UNTRACKED_STATUS.contains(c.status())).toList();
      if (!ignorable.isEmpty()) {
        boolean allGit = ignorable.stream().allMatch(c -> c.repo().vcs() == Vcs.GIT);
        String ignoreName = allGit ? ".gitignore" : SyncBundle.message("sync.ignore.list");
        items.add(item(SyncBundle.message("sync.menu.ignore", ignoreName, ignorable.size()), null, () -> ignore(ignorable, false)));
        // .idea/misc.xml 처럼 폴더째 무시하는 경우가 많아 상위 폴더 단위도 둔다.
        List<String> folders = ignorable.stream().map(Change::path).filter(p -> p.contains("/"))
          .map(p -> "/" + p.substring(0, p.lastIndexOf('/') + 1)).distinct().toList();
        if (!folders.isEmpty()) {
          items.add(item(SyncBundle.message("sync.menu.ignore.folders", ignoreName, String.join(", ", folders)), null, () -> ignore(ignorable, true)));
        }
        // 저장소에 올라가는 .gitignore 대신 이 PC 의 .git/info/exclude 에 적어 나만 뺀다. SVN 에는 대응 기능이 없다.
        List<Change> excludable = ignorable.stream().filter(c -> c.repo().vcs() == Vcs.GIT).toList();
        if (!excludable.isEmpty()) {
          items.add(item(SyncBundle.message("sync.menu.exclude", excludable.size()), null, () -> excludeLocal(excludable)));
        }
      }
      // 되돌리기는 HEAD 에 있는 파일의 내 변경만 대상이다. 새 파일 · 이름 바꾼 파일 · 복사한 파일은 지우지 않고 스테이징만 풀 수 있다.
      List<Change> revertable = selected.stream().filter(c -> undoOf(c) == Undo.REVERT).toList();
      List<Change> unstageable = selected.stream().filter(c -> undoOf(c) == Undo.UNSTAGE).toList();
      items.add(Separator.getInstance());
      if (!revertable.isEmpty()) {
        items.add(item(SyncBundle.message("sync.menu.revert", revertable.size()), null, () -> revert(revertable, unstageable.size())));
      }
      if (!unstageable.isEmpty()) {
        items.add(item(SyncBundle.message("sync.menu.unstage", unstageable.size()), null, () -> unstage(unstageable)));
      }
      // 이미 추적 중이라 무시 목록으로는 못 빼는 파일(.iml 등)은 git update-index --skip-worktree 로 변경을 모른 척한다.
      // 내 작업본에만 적용된다. SVN 에는 대응 기능이 없다.
      List<Change> assumable = revertable.stream().filter(c -> c.repo().vcs() == Vcs.GIT).toList();
      if (!assumable.isEmpty()) {
        items.add(item(SyncBundle.message("sync.menu.assume", assumable.size()), null, () -> assumeUnchanged(assumable, true)));
      }
    }
    items.add(Separator.getInstance());
    addStock(items, STOCK_FILE_ACTIONS);
    return items;
  }

  /**
   * 나갈 변경 하나에 「내 변경 되돌리기」로 할 일. 새 파일(?)은 아무것도 하지 않는다.
   * Git 에서 상태에 A · R · C 가 있으면 경로가 HEAD 에 없을 수 있어 스테이징만 푼다. SVN 의 revert 는 추가한 파일도 디스크에 남기므로 그대로 되돌린다.
   */
  static Undo undoOf(Change c) {
    if (c.kind() != Kind.OUTGOING || UNTRACKED_STATUS.contains(c.status())) return Undo.NONE;
    if (c.repo().vcs() != Vcs.GIT) return Undo.REVERT;
    for (char letter : c.status().toCharArray()) {
      if (GIT_NEW_PATH_LETTERS.indexOf(letter) >= 0) return Undo.UNSTAGE;
    }
    return Undo.REVERT;
  }

  /**
   * 받기 · 커밋 · 올리기 · 충돌 해결 항목. 받기 · 올리기 · 충돌 해결은 아래 단추를 눌러 같은 코드로 한다(고른 줄의 저장소가 대상).
   * SVN 은 들어올 파일만 svn update 할 수 있고, 커밋하면 바로 서버라 올리기가 없다. Git 은 파일 단위 받기가 없다.
   */
  private void addSyncItems(List<AnAction> items, List<Change> targets) {
    List<Change> incoming = targets.stream().filter(c -> c.kind() == Kind.INCOMING).toList();
    // 문서 보안으로 바뀐 문서도 골라서는 커밋할 수 있다(정말 고친 문서).
    List<Change> outgoing = targets.stream().filter(c -> c.kind() == Kind.OUTGOING || c.kind() == Kind.SECURED).toList();
    boolean conflict = targets.stream().anyMatch(c -> c.kind() == Kind.UNRESOLVED);
    boolean both = targets.stream().anyMatch(c -> c.kind() == Kind.BOTH);
    if (!incoming.isEmpty() || both) items.add(item(SyncBundle.message("sync.menu.pull"), pullButton.getIcon(), pullButton::doClick));
    List<Change> svnIncoming = incoming.stream().filter(c -> c.repo().vcs() == Vcs.SVN).toList();
    if (!svnIncoming.isEmpty()) {
      items.add(item(SyncBundle.message("sync.menu.update.files", svnIncoming.size()), null,
                     () -> {
                       // 받을 파일에 편집기의 저장 안 한 내용이 있으면 받기 전에 디스크에 쓴다(메모리 · 디스크 내용 다름 창이 뜨지 않게).
                       saveAllDocuments();
                       runOnRepos(svnIncoming, repo -> List.of("update", SVN_NO_PROMPT, SVN_ACCEPT, SVN_POSTPONE, "--"),
                                  done -> SyncBundle.message("sync.update.files.done", done));
                     }));
    }
    if (!outgoing.isEmpty()) {
      String text = SyncBundle.message("sync.menu.commit", outgoing.size());
      items.add(item(text, AllIcons.Actions.Commit, () -> commitFiles(text, outgoing)));
    }
    if (outgoing.stream().anyMatch(c -> c.repo().vcs() == Vcs.GIT)) {
      items.add(item(SyncBundle.message("sync.menu.push"), AllIcons.Actions.MoveUp, pushButton::doClick));
    }
    if (conflict) items.add(item(SyncBundle.message("sync.menu.resolve"), resolveButton.getIcon(), resolveButton::doClick));
    Set<Repo> repoSet = byRepo(targets).keySet();
    if (repoSet.size() == 1 && repoSet.iterator().next().vcs() == Vcs.GIT) {
      items.add(Separator.getInstance());
      items.add(undoItem(repoSet.iterator().next()));
    }
  }

  /**
   * 저장소 줄 우클릭 메뉴. 받기 · 올리기는 아래 단추와 같은 코드로(고른 저장소가 대상), 그 밖에는 이 저장소 하나로 한다.
   * SVN 은 올리기 · Merge Branches · 되돌리기가 없다.
   */
  private List<AnAction> repoActions(Repo repo) {
    boolean git = repo.vcs() == Vcs.GIT;
    List<AnAction> items = new ArrayList<>();
    items.add(item(SyncBundle.message("sync.menu.pull"), pullButton.getIcon(), pullButton::doClick));
    if (git) {
      // 메뉴 옆에 IntelliJ Push 단축키를 보인다(시안 「Push… Ctrl+Shift+K」).
      AnAction push = item(SyncBundle.message("sync.menu.repo.push"), AllIcons.Actions.MoveUp, pushButton::doClick);
      AnAction stockPush = ActionManager.getInstance().getAction(STOCK_PUSH);
      if (stockPush != null) push.setShortcutSet(stockPush.getShortcutSet());
      items.add(push);
    }
    AnAction refresh = item(SyncBundle.message("sync.menu.repo.refresh"), SELECTED_REFRESH_ICON, () -> refreshRepo(repo.root(), repo.vcs()));
    refresh.setShortcutSet(CustomShortcutSet.fromString(REFRESH_SHORTCUT));
    refresh.getTemplatePresentation().setEnabled(!busy);
    items.add(refresh);
    if (git) {
      items.add(Separator.getInstance());
      items.add(item(SyncBundle.message("sync.menu.merge"), AllIcons.Vcs.Branch, () -> openReverseMerge(repo)));
      addStock(items, List.of(MergeRequest.ID));
      items.add(undoItem(repo));
    }
    items.add(Separator.getInstance());
    if (git) items.add(item(SyncBundle.message("sync.menu.repo.log"), AllIcons.Vcs.History, () -> showGitLog(project)));
    items.add(item(SyncBundle.message("sync.menu.reveal"), null, () -> RevealFileAction.openDirectory(repo.root())));
    return items;
  }

  private AnAction undoItem(Repo repo) {
    return item(SyncBundle.message("sync.menu.undo"), AllIcons.Actions.Undo, () -> undoLastGitAction(repo));
  }

  /** Git Log 창(ProjectHistoryPanel)을 연다. */
  static void showGitLog(Project project) {
    ToolWindow window = ToolWindowManager.getInstance(project).getToolWindow(ProjectHistoryPanel.ID);
    if (window != null) window.activate(null);
  }

  /** 알림 풍선의 「커밋 보기」: Git Log 창을 연다. */
  static AnAction showCommitsAction(Project project) {
    return NotificationAction.createSimpleExpiring(SyncBundle.message("sync.notify.show.commits"), () -> showGitLog(project));
  }

  /** IntelliJ VCS 알림 풍선. 글은 HTML 로 보이므로 이스케이프하고 줄바꿈은 줄로 바꾼다. 알림 설정에서 NOTIFICATION_ID 로 끌 수 있다. */
  static void balloon(Project project, boolean error, String title, String content, AnAction... actions) {
    Notification notification = VcsNotifier.standardNotification()
      .createNotification(StringUtil.escapeXmlEntities(title), StringUtil.escapeXmlEntities(content).replace("\n", "<br>"),
                          error ? NotificationType.ERROR : NotificationType.INFORMATION)
      .setDisplayId(NOTIFICATION_ID);
    for (AnAction action : actions) notification.addAction(action);
    notification.notify(project);
  }

  /** 저장소의 마지막 Git 동작을 읽어 확인 창에 보이고, 확인하면 되돌린다(GitUndo). 되돌릴 수 없으면 그 이유를 알림 창으로 보인다. */
  private void undoLastGitAction(Repo repo) {
    String title = SyncBundle.message("undo.title");
    ApplicationManager.getApplication().executeOnPooledThread(() -> {
      GitUndo.Plan plan = null;
      String reason = null;
      try {
        plan = GitUndo.read(repo.root());
      }
      catch (IOException e) {
        reason = messageOf(e);
      }
      catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        return;
      }
      GitUndo.Plan found = plan;
      String why = reason;
      ApplicationManager.getApplication().invokeLater(() -> {
        if (found == null) {
          Messages.showInfoMessage(project, why, title);
          return;
        }
        if (Messages.showOkCancelDialog(project, GitUndo.confirmText(repo.root().getName(), found), title, SyncBundle.message("undo.ok"),
                                        Messages.getCancelButton(), Messages.getWarningIcon()) != Messages.OK) {
          return;
        }
        // reset --keep · checkout 은 디스크 파일을 보고 판단하므로 저장 안 한 편집 내용을 먼저 쓴다.
        saveAllDocuments();
        runUndo(repo, found, title);
      }, ModalityState.nonModal(), project.getDisposed());
    });
  }

  /** plan 을 작업 스레드에서 실행하고, 파일 보기 · IDE 의 저장소 상태를 새로 읽은 뒤 다시 비교한다. 실패하면 오류 창(작업본은 git 이 그대로 둔다). */
  private void runUndo(Repo repo, GitUndo.Plan plan, String title) {
    ApplicationManager.getApplication().executeOnPooledThread(() -> {
      String message;
      String error = null;
      try {
        String work = beginWork(repo.root());
        try {
          message = GitUndo.run(repo.root(), plan);
        }
        finally {
          endWork(work);
        }
      }
      catch (IOException e) {
        message = null;
        error = messageOf(e);
      }
      catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        return;
      }
      LocalFileSystem.getInstance().refreshIoFiles(List.of(repo.root()), true, true, null);
      VirtualFile root = LocalFileSystem.getInstance().findFileByIoFile(repo.root());
      GitRepository repository = root == null ? null : GitRepositoryManager.getInstance(project).getRepositoryForRootQuick(root);
      if (repository != null) repository.update();
      String done = message;
      String failed = error;
      ApplicationManager.getApplication().invokeLater(() -> {
        if (failed != null) {
          Messages.showErrorDialog(project, explained(failed), title);
          return;
        }
        showStatus(done);
        recompareRoots(Set.of(repo.root()));
      }, ModalityState.nonModal(), project.getDisposed());
    });
  }

  /** 저장소 하나로 Merge Branches 창을 연다. */
  private void openReverseMerge(Repo repo) {
    VirtualFile root = LocalFileSystem.getInstance().findFileByIoFile(repo.root());
    if (root == null) return;
    DataContext context = SimpleDataContext.builder().setParent(DataManager.getInstance().getDataContext(this))
      .add(CommonDataKeys.VIRTUAL_FILE, root).build();
    runAction(SyncBundle.message("rmerge.title"), ACTION_REVERSE_MERGE, context);
  }

  /** 글자 찾기에 쓸 줄 이름: 파일 줄은 파일 이름, 저장소 줄은 폴더 이름, 폴더 줄은 경로, 묶음 줄은 묶음 이름. */
  private static String speedSearchText(TreePath path) {
    Object value = ((DefaultMutableTreeNode) path.getLastPathComponent()).getUserObject();
    if (value instanceof Change c) return c.path().substring(nameSlash(c.path()) + 1);
    if (value instanceof Repo r) return r.root().getName();
    if (value instanceof Folder f) return f.path();
    return value instanceof Group g ? g.kind().label() : "";
  }

  /** 고른 파일 줄의 파일을 편집기로 연다. 디스크에 없는 파일(서버에만 새로 생김 · 내가 지움)은 건너뛴다. 하나라도 열었으면 true. */
  private boolean openSelectedFiles() {
    boolean opened = false;
    for (Change c : selectedChanges()) {
      VirtualFile file = LocalFileSystem.getInstance().findFileByIoFile(new File(c.repo().root(), c.path()));
      if (file == null || file.isDirectory()) continue;
      WriteIntentReadAction.run((Runnable) () -> FileEditorManager.getInstance(project).openFile(file, true));
      opened = true;
    }
    return opened;
  }

  /**
   * 아래 단추를 지금 목록에 맞춘다: Pull Selected 끝에 받을 파일 수, Push 끝에 올릴 커밋 수(고른 저장소, 없으면 전부. 커밋 안 한 파일은 세지 않는다),
   * 충돌이 없으면 Resolve Conflicts 를 끈다. EDT 에서 부른다.
   */
  /** 이름 앞 / 의 위치(없으면 -1). 새 폴더("src/a/tooling/")는 끝 / 를 건너뛰어 "tooling/" 이 이름, "src/a" 가 상위 폴더가 된다. */
  static int nameSlash(String path) {
    return path.lastIndexOf('/', path.length() - 2);
  }

  /** 파일 줄 옆 상위 폴더. 다섯 단계 이상이면 앞 셋과 마지막만 남기고 가운데를 … 로 줄인다(src/main/java/…/order). */
  static String shortDir(String dir) {
    String[] parts = dir.split("/");
    if (parts.length <= SHORT_DIR_KEEP + 1) return dir;
    return String.join("/", parts[0], parts[1], parts[2], SHORT_DIR_ELLIPSIS, parts[parts.length - 1]);
  }

  private void updateButtons() {
    List<Repo> targets = buttonTargets();
    int incoming = 0;
    int outgoing = 0;
    boolean conflict = false;
    for (Change c : changes) {
      if (c.kind() == Kind.UNRESOLVED) conflict = true;
      if (!targets.contains(c.repo())) continue;
      if (c.kind() == Kind.INCOMING || c.kind() == Kind.BOTH) incoming++;
    }
    for (Repo repo : targets) {
      Tracking counts = tracking.get(repo.root());
      if (repo.vcs() == Vcs.GIT && counts != null) outgoing += counts.ahead();
    }
    String pull = SyncBundle.message("sync.button.pull");
    pullButton.setText(incoming == 0 ? pull : pull + COUNT_GAP + incoming);
    String push = SyncBundle.message("sync.button.push");
    pushButton.setText(outgoing == 0 ? push : push + COUNT_GAP + outgoing);
    resolveButton.setEnabled(conflict);
    resolveButton.setToolTipText(conflict ? null : SyncBundle.message("sync.resolve.none"));
  }

  /** 고른 파일만 체크된 채로 IDE 커밋 창을 연다. 지운 파일도 넘기도록 VirtualFile 대신 FilePath 로 넘긴다. */
  private void commitFiles(String text, List<Change> targets) {
    List<FilePath> paths = new ArrayList<>();
    for (Change c : targets) paths.add(VcsUtil.getFilePath(new File(c.repo().root(), c.path()), false));
    DataContext context = SimpleDataContext.builder().setParent(DataManager.getInstance().getDataContext(this))
      .add(VcsDataKeys.FILE_PATHS, paths)
      .build();
    runAction(text, ACTION_COMMIT_FILES, context);
  }

  /** 고른 묶음 줄(들어올 · 나갈 · 충돌) · 폴더 줄 아래 파일 전부(겹치지 않게). */
  private List<Change> selectedGroupChanges() {
    Set<Change> result = new LinkedHashSet<>();
    TreePath[] paths = tree.getSelectionPaths();
    if (paths == null) return new ArrayList<>(result);
    for (TreePath path : paths) {
      if (path.getLastPathComponent() instanceof DefaultMutableTreeNode node && (node.getUserObject() instanceof Group || node.getUserObject() instanceof Folder)) {
        for (TreeNode child : Collections.list(node.preorderEnumeration())) {
          if (((DefaultMutableTreeNode) child).getUserObject() instanceof Change c) result.add(c);
        }
      }
    }
    return new ArrayList<>(result);
  }

  private List<Change> selectedChanges() {
    List<Change> result = new ArrayList<>();
    TreePath[] paths = tree.getSelectionPaths();
    if (paths == null) return result;
    for (TreePath path : paths) {
      if (path.getLastPathComponent() instanceof DefaultMutableTreeNode node && node.getUserObject() instanceof Change c) {
        result.add(c);
      }
    }
    return result;
  }

  /**
   * 저장소별로 나눠 각 저장소의 무시 목록에 넣는다. 패턴은 저장소 기준 "/경로" 또는 폴더면 "/경로/".
   * 파일 쓰기 · svn 실행이 있어 작업 스레드에서 돌고, 한 저장소가 실패하면 거기서 멈추고 그때까지 넣은 것을 함께 알린다.
   */
  private void ignore(List<Change> selected, boolean folders) {
    // 열린 .gitignore 의 저장 안 한 내용과 디스크에 쓴 줄이 서로 덮지 않게 먼저 저장하고, 쓴 뒤 IDE 가 다시 읽게 한다.
    saveAllDocuments();
    ApplicationManager.getApplication().executeOnPooledThread(() -> {
      List<String> done = new ArrayList<>();
      List<File> written = new ArrayList<>();
      String message;
      try {
        for (Map.Entry<Repo, List<Change>> entry : byRepo(selected).entrySet()) {
          List<String> patterns = ignorePatterns(entry.getValue(), folders);
          if (patterns.isEmpty()) continue;
          File root = entry.getKey().root();
          // svn propset 이 받기(svn update)와 같은 작업본에서 겹치면 잠금 오류가 난다.
          String work = beginWork(root);
          try {
            if (entry.getKey().vcs() == Vcs.GIT) {
              addToGitignore(root, patterns);
              written.add(new File(root, ".gitignore"));
            }
            else addToSvnIgnore(root, patterns);
          }
          finally {
            endWork(work);
          }
          done.addAll(patterns);
        }
        message = SyncBundle.message("sync.ignore.done", String.join(", ", done));
      }
      catch (IOException ex) {
        LOG.warn("무시 목록에 넣기 실패: " + ex.getMessage());
        message = SyncBundle.message("sync.ignore.failed", reason(messageOf(ex)))
                  + (done.isEmpty() ? "" : " " + SyncBundle.message("sync.ignore.failed.partial", String.join(", ", done)));
      }
      catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
        return;
      }
      LocalFileSystem.getInstance().refreshIoFiles(written, true, false, null);
      String m = message;
      ApplicationManager.getApplication().invokeLater(() -> { showStatus(m); recompareRoots(rootsOf(selected)); }, ModalityState.nonModal(), project.getDisposed());
    });
  }

  /**
   * 새 파일 · 폴더를 저장소별 .git/info/exclude 에 넣는다(LocalExcludeAction.add). 파일 쓰기라 작업 스레드에서 돌고,
   * 한 저장소가 실패해도 나머지는 하고 실패한 저장소를 함께 알린다.
   */
  private void excludeLocal(List<Change> selected) {
    ApplicationManager.getApplication().executeOnPooledThread(() -> {
      Map<File, String> failed = new LinkedHashMap<>();
      int done = 0;
      for (Map.Entry<Repo, List<Change>> entry : byRepo(selected).entrySet()) {
        File root = entry.getKey().root();
        try {
          done += LocalExcludeAction.add(root, ignorePatterns(entry.getValue(), false));
        }
        catch (IOException ex) {
          LOG.warn("이 PC 에서만 무시 실패 [" + root.getName() + "] " + ex.getMessage());
          failed.put(root, messageOf(ex));
        }
      }
      LocalExcludeAction.refresh(rootsOf(selected));
      String m = withFailures(LocalExcludeAction.message(done, true), failed);
      ApplicationManager.getApplication().invokeLater(() -> {
        showStatus(m);
        notifyFailures(failed);
        recompareRoots(rootsOf(selected));
      }, ModalityState.nonModal(), project.getDisposed());
    });
  }

  /** 편집기에 저장 안 한 내용을 디스크에 쓴다. 단추 · 메뉴 클릭은 쓰기 락 없이 오므로 락을 잡는다. EDT 에서 부른다. */
  private static void saveAllDocuments() {
    WriteIntentReadAction.run((Runnable) () -> FileDocumentManager.getInstance().saveAllDocuments());
  }

  private static List<String> ignorePatterns(List<Change> changes, boolean folders) {
    List<String> patterns = new ArrayList<>();
    for (Change c : changes) {
      String p = c.path();
      if (folders) {
        if (!p.contains("/")) continue;
        p = p.substring(0, p.lastIndexOf('/') + 1);
      }
      if (!patterns.contains("/" + p)) patterns.add("/" + p);
    }
    return patterns;
  }

  /** 저장소 맨 위 .gitignore 끝에 패턴을 이스케이프해 더한다. */
  static void addToGitignore(File root, List<String> patterns) throws IOException {
    appendIgnoreLines(new File(root, ".gitignore"), patterns);
  }

  /** gitignore 형식 파일(.gitignore · .git/info/exclude) 끝에 패턴을 이스케이프해 더한다. 이미 있는 줄은 다시 넣지 않고, 줄 끝은 파일이 쓰던 것(CRLF · LF)을 따른다. */
  static void appendIgnoreLines(File gitignore, List<String> patterns) throws IOException {
    String text = gitignore.isFile() ? Files.readString(gitignore.toPath(), StandardCharsets.UTF_8) : "";
    String eol = text.contains("\r\n") ? "\r\n" : "\n";
    Set<String> existing = new HashSet<>(Arrays.asList(text.replace("\r\n", "\n").split("\n")));
    StringBuilder add = new StringBuilder(text.isEmpty() || text.endsWith("\n") ? "" : eol);
    for (String p : patterns) {
      String line = gitignoreEscape(p);
      if (existing.add(line)) add.append(line).append(eol);
    }
    Files.writeString(gitignore.toPath(), text + add, StandardCharsets.UTF_8);
  }

  /** 경로를 그 이름 하나만 맞는 .gitignore 줄로: 글로브 글자 · 줄 맨 앞의 # · ! · 끝 공백 앞에 역슬래시를 붙인다. */
  static String gitignoreEscape(String path) {
    int end = path.length();
    while (end > 0 && path.charAt(end - 1) == ' ') end--;
    StringBuilder line = new StringBuilder();
    for (int i = 0; i < path.length(); i++) {
      char c = path.charAt(i);
      if (GITIGNORE_SPECIAL.indexOf(c) >= 0 || (i == 0 && GITIGNORE_LEADING.indexOf(c) >= 0) || i >= end) line.append('\\');
      line.append(c);
    }
    return line.toString();
  }

  /**
   * SVN 은 폴더마다 svn:ignore 속성에 그 폴더 바로 아래 이름을 적는다.
   * "/a/b/c.txt" 는 a/b 폴더에 "c.txt", "/a/b/" 는 a 폴더에 "b" 로 넣는다. 이미 있는 이름은 다시 넣지 않는다.
   * 속성 변경은 작업본에만 남으므로 커밋해야 다른 사람에게도 적용된다(.gitignore 와 같은 조건).
   */
  static void addToSvnIgnore(File root, List<String> patterns) throws IOException, InterruptedException {
    Map<String, List<String>> byDir = new LinkedHashMap<>();
    for (String pattern : patterns) {
      String p = pattern.substring(1);
      if (p.endsWith("/")) p = p.substring(0, p.length() - 1);
      int slash = p.lastIndexOf('/');
      String dir = slash < 0 ? "." : p.substring(0, slash);
      byDir.computeIfAbsent(dir, k -> new ArrayList<>()).add(p.substring(slash + 1));
    }
    for (Map.Entry<String, List<String>> entry : byDir.entrySet()) {
      String old = parseSvnProperty(svnPropget(root, entry.getKey()));
      Set<String> existing = new LinkedHashSet<>(Arrays.asList(old.replace("\r\n", "\n").split("\n")));
      existing.remove("");
      existing.addAll(entry.getValue());
      run(root, "svn", "propset", SVN_IGNORE_PROP, String.join("\n", existing), entry.getKey());
    }
  }

  /**
   * 폴더의 svn:ignore 를 --xml 로 읽는다. 속성이 없다는 경고만 빈 값으로 보고,
   * 그 밖의 실패(작업본 아님 · 잠김 · svn 없음)는 그대로 던져 덮어쓰지 않게 한다.
   */
  private static String svnPropget(File root, String dir) throws IOException, InterruptedException {
    try {
      return run(root, "svn", "propget", SVN_IGNORE_PROP, "--xml", dir);
    }
    catch (IOException e) {
      if (e.getMessage() != null && e.getMessage().contains(SVN_PROPERTY_NOT_FOUND)) return "";
      throw e;
    }
  }

  /** svn propget --xml 결과에서 첫 property 값을 꺼낸다. 빈 글 · property 없음은 빈 값. */
  static String parseSvnProperty(String xml) throws IOException {
    if (xml.isBlank()) return "";
    NodeList props = xmlElements(xml, "property", "svn propget");
    return props.getLength() == 0 ? "" : props.item(0).getTextContent();
  }

  /**
   * HEAD 에 있는 파일의 작업본 · 스테이징 변경을 마지막 커밋 상태로 되돌린다. 되돌린 내용은 복구할 수 없어 먼저 확인받는다.
   * skipped 는 같이 골랐지만 새 경로라 대상에서 뺀 파일 수다(확인창에 알린다).
   */
  private void revert(List<Change> targets, int skipped) {
    int answer = Messages.showYesNoDialog(project,
      SyncBundle.message("sync.revert.confirm") + "\n\n" + pathList(targets)
        + (skipped > 0 ? "\n\n" + SyncBundle.message("sync.revert.skipped", skipped) : ""),
      SyncBundle.message("sync.revert.title"), Messages.getWarningIcon());
    if (answer != Messages.YES) return;
    // 저장 안 한 편집 내용이 되돌린 뒤 자동 저장으로 다시 디스크에 쓰이지 않게 먼저 저장한다(되돌리면 그 내용도 같이 지워진다).
    saveAllDocuments();
    runOnRepos(targets, repo -> repo.vcs() == Vcs.GIT
                                ? List.of("restore", "--staged", "--worktree", "--")
                                : List.of("revert", "--"),
               done -> SyncBundle.message("sync.revert.done", done)
                       + (done < targets.size() ? " " + SyncBundle.message("sync.revert.committed", targets.size() - done) : ""));
  }

  /** 스테이징(색인)에서만 빼고 파일 내용은 그대로 둔다. 디스크를 바꾸지 않으므로 확인받지 않는다. */
  private void unstage(List<Change> targets) {
    runOnRepos(targets, repo -> List.of("restore", "--staged", "--"),
               done -> SyncBundle.message("sync.unstage.done", done));
  }

  private static String pathList(List<Change> targets) {
    String list = String.join("\n", targets.stream().map(Change::path).limit(PATH_LIST_MAX).toList());
    return targets.size() > PATH_LIST_MAX ? list + "\n" + SyncBundle.message("sync.path.more", targets.size() - PATH_LIST_MAX) : list;
  }

  /**
   * 저장소마다 앞 인자(head) 뒤에 경로를 붙여 git 또는 svn 을 작업 스레드에서 돌리고, 결과를 상태 줄에 적은 뒤 다시 비교한다.
   * Git 은 HEAD 와 다른 경로만 넘긴다. 커밋했지만 아직 올리지 않은 파일도 나갈 변경이지만 되돌릴 작업본 변경이 없다.
   * success 는 실제로 넘긴 파일 수로 알림 글을 만든다. 끝나면 바뀐 파일을 IDE 가 다시 읽게 한다.
   */
  private void runOnRepos(List<Change> targets, java.util.function.Function<Repo, List<String>> head,
                          java.util.function.IntFunction<String> success) {
    ApplicationManager.getApplication().executeOnPooledThread(() -> {
      List<File> touched = new ArrayList<>();
      Map<File, String> failed = new LinkedHashMap<>();
      int done = 0;
      try {
        for (Map.Entry<Repo, List<Change>> entry : byRepo(targets).entrySet()) {
          Repo repo = entry.getKey();
          // 한 저장소가 실패해도 나머지 저장소는 한다. 받기 · Merge Branches 가 도는 저장소는 index.lock · svn 잠금이 겹치지 않게 건너뛴다.
          String work;
          try {
            work = beginWork(repo.root());
          }
          catch (IOException running) {
            failed.put(repo.root(), messageOf(running));
            continue;
          }
          try {
            List<String> paths = new ArrayList<>();
            for (Change c : entry.getValue()) paths.add(c.path());
            if (repo.vcs() == Vcs.GIT) paths.retainAll(changedFromHead(repo.root(), paths));
            // 파일이 많으면 명령줄 한도를 넘지 않게 나눠 돌린다. 작업본을 바꾸는 명령이라 도중에 끊기지 않게 시간 제한을 길게 둔다.
            for (List<String> part : chunks(paths)) {
              List<String> args = new ArrayList<>(head.apply(repo));
              if (repo.vcs() == Vcs.GIT) {
                args.addAll(part);
                git(repo.root(), GIT_LONG_TIMEOUT_SEC, args.toArray(String[]::new));
              }
              else {
                for (String path : part) args.add(svnPath(path));
                run(repo.root(), SVN_UPDATE_TIMEOUT_SEC, "svn", args.toArray(String[]::new));
              }
              done += part.size();
              for (String path : part) touched.add(new File(repo.root(), path));
            }
          }
          catch (IOException ex) {
            LOG.warn("리포지토리 작업 실패 [" + repo.root().getName() + "] " + ex.getMessage());
            failed.put(repo.root(), messageOf(ex));
          }
          finally {
            endWork(work);
          }
        }
      }
      catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
        return;
      }
      finally {
        LocalFileSystem.getInstance().refreshIoFiles(touched, true, false, null);
      }
      String m = withFailures(success.apply(done), failed);
      ApplicationManager.getApplication().invokeLater(() -> {
        showStatus(m);
        notifyFailures(failed);
        recompareRoots(rootsOf(targets));
      }, ModalityState.nonModal(), project.getDisposed());
    });
  }

  /** done 뒤에 실패한 저장소 이름과 한 줄 안내(reason)를 붙인다. 실패가 없으면 done 그대로. */
  private static String withFailures(String done, Map<File, String> failed) {
    if (failed.isEmpty()) return done;
    List<String> names = new ArrayList<>();
    for (Map.Entry<File, String> failure : failed.entrySet()) {
      String name = failure.getKey().getName();
      String why = reason(failure.getValue());
      // 「다른 작업이 도는 중」(sync.repo.working) 처럼 저장소 이름으로 시작하는 안내는 이름을 또 붙이지 않는다.
      names.add(why.startsWith(name + ":") ? why : name + ": " + why);
    }
    return done + " " + SyncBundle.message("sync.repos.failed", String.join(" · ", names));
  }

  /** 저장소별 실패를 알림 하나로 보인다(첫 줄은 안내, 「자세히」는 원문). 실패가 없으면 아무것도 하지 않는다. EDT. */
  private void notifyFailures(Map<File, String> failed) {
    if (failed.isEmpty()) return;
    if (failed.size() == 1) {
      Map.Entry<File, String> only = failed.entrySet().iterator().next();
      notifyRepoError(only.getKey(), null, only.getValue());
      return;
    }
    List<String> details = new ArrayList<>();
    for (Map.Entry<File, String> failure : failed.entrySet()) details.add(failure.getKey().getName() + "\n" + failure.getValue());
    String title = SyncBundle.message("sync.repos.failed.title", failed.size());
    String all = String.join("\n\n", details);
    balloon(project, true, title, withFailures("", failed).strip(),
            NotificationAction.createSimple(SyncBundle.message("sync.notify.details"), () -> Messages.showErrorDialog(project, all, title)));
  }

  /**
   * paths 가운데 HEAD 와 내용이 다른(스테이징 · 작업본) 경로. 경로는 NUL 로 나눠 받아 이스케이프가 없다.
   * --no-optional-locks: index.lock 을 잡지 않아 IntelliJ 의 커밋 · 체크아웃과 부딪치지 않는다.
   */
  private static Set<String> changedFromHead(File root, List<String> paths) throws IOException, InterruptedException {
    Set<String> result = new HashSet<>();
    for (List<String> part : chunks(paths)) {
      List<String> args = new ArrayList<>(List.of("--no-optional-locks", "diff", "--name-only", "-z", "HEAD", "--"));
      args.addAll(part);
      result.addAll(Arrays.asList(git(root, args.toArray(String[]::new)).split("\0")));
    }
    return result;
  }

  /** 경로들을 한 번에 넘길 수 있는 묶음으로 나눈다(윈도우 명령줄 한도). 경로 하나가 한도보다 길면 그 하나로 한 묶음이다. */
  static List<List<String>> chunks(List<String> paths) {
    List<List<String>> result = new ArrayList<>();
    List<String> part = new ArrayList<>();
    int chars = 0;
    for (String path : paths) {
      int size = path.length() + ARG_QUOTE_CHARS;
      if (!part.isEmpty() && chars + size > ARG_CHARS_MAX) {
        result.add(part);
        part = new ArrayList<>();
        chars = 0;
      }
      part.add(path);
      chars += size;
    }
    if (!part.isEmpty()) result.add(part);
    return result;
  }

  /** svn 은 경로의 마지막 @ 뒤를 고정 리비전으로 읽는다. 이름에 @ 가 있으면 끝에 @ 를 하나 붙여 이름 그대로 읽게 한다. */
  static String svnPath(String path) {
    return path.indexOf('@') >= 0 ? path + "@" : path;
  }

  /** 모른 척하기 · 풀기 뒤 알림 문구. 프로젝트 트리 메뉴(AssumeUnchangedAction)와 같이 쓴다. */
  static String hideMessage(int count, boolean on) {
    return on ? SyncBundle.message("sync.assume.done", count) : SyncBundle.message("sync.unassume.done", count);
  }

  /**
   * on 이면 파일 내용은 그대로 두고 git 이 변경을 보고하지 않게 한다(skip-worktree). 받기 · 브랜치 전환으로 git 이 이 파일을 바꿔야 하면
   * git 은 표시를 그대로 둔 채 그 동작을 멈추므로 먼저 풀어야 한다.
   * on 이 아니면 skip-worktree 와 예전 방식인 assume-unchanged 표시를 모두 풀어 내 변경이 다시 나갈 변경으로 보이게 한다. 파일 내용은 어느 쪽도 바꾸지 않는다.
   */
  private void assumeUnchanged(List<Change> targets, boolean on) {
    ApplicationManager.getApplication().executeOnPooledThread(() -> {
      Map<File, String> failed = new LinkedHashMap<>();
      int done = 0;
      try {
        for (Map.Entry<Repo, List<Change>> entry : byRepo(targets).entrySet()) {
          File root = entry.getKey().root();
          // update-index 는 index.lock 을 잡는다. 받기 · Merge Branches 가 도는 저장소는 건너뛰고, 한 저장소가 실패해도 나머지는 한다.
          String work;
          try {
            work = beginWork(root);
          }
          catch (IOException running) {
            failed.put(root, messageOf(running));
            continue;
          }
          try {
            List<String> paths = new ArrayList<>();
            for (Change c : entry.getValue()) paths.add(c.path());
            setHidden(root, paths, on);
            done += paths.size();
          }
          catch (IOException ex) {
            LOG.warn("Assume Unchanged 실패 [" + root.getName() + "] " + ex.getMessage());
            failed.put(root, messageOf(ex));
          }
          finally {
            endWork(work);
          }
        }
      }
      catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
        return;
      }
      String m = withFailures(hideMessage(done, on), failed);
      ApplicationManager.getApplication().invokeLater(() -> {
        showStatus(m);
        notifyFailures(failed);
        recompareRoots(rootsOf(targets));
      }, ModalityState.nonModal(), project.getDisposed());
    });
  }

  /**
   * 루트 기준 경로들에 skip-worktree 를 걸거나 푼다. 풀 때는 assume-unchanged 도 푼다.
   * git update-index 는 한 번에 표시 하나만 바꾸므로(--no-assume-unchanged 와 함께 주면 skip-worktree 는 그대로) 따로 부른다.
   */
  static void setHidden(File root, List<String> paths, boolean on) throws IOException, InterruptedException {
    List<String> flags = on ? List.of("--skip-worktree") : List.of("--no-skip-worktree", "--no-assume-unchanged");
    for (List<String> part : chunks(paths)) {
      for (String flag : flags) {
        List<String> args = new ArrayList<>(List.of("update-index", flag, "--"));
        args.addAll(part);
        git(root, args.toArray(String[]::new));
      }
    }
  }

  /** 명령은 저장소마다 따로 실행해야 하므로 고른 파일을 저장소별로 나눈다. 순서는 고른 순서를 지킨다. */
  static Map<Repo, List<Change>> byRepo(List<Change> changes) {
    Map<Repo, List<Change>> result = new LinkedHashMap<>();
    for (Change c : changes) result.computeIfAbsent(c.repo(), k -> new ArrayList<>()).add(c);
    return result;
  }

  /** 한 저장소의 작업본 상태: git status --porcelain -b 출력과 ls-files -v 출력(읽지 않았으면 null). */
  private record LocalOut(String status, String lsFiles) {}

  /** 저장소 하나를 처음 읽은 결과. remote 는 같이 출발시킨 원격 확인(fetch · svn status -u 뒤 비교)이고, 저장소 정보를 읽지 못했으면 null. */
  private record Scanned(Repo repo, List<Change> changes, Future<List<Change>> remote) {}

  /** 저장소 하나에 할 일. 결과는 입력 순서대로 모인다. */
  interface RepoWork<T, R> {
    R run(T item) throws IOException, InterruptedException;
  }

  /**
   * items 마다 work 를 작업 스레드에서 동시에 돌리고 입력 순서대로 결과를 돌려준다(저장소가 많아도 가장 느린 하나만큼 걸린다).
   * 하나가 실패하면 그 예외를 그대로 던지고, 아직 도는 나머지는 중단한다.
   * Application.executeOnPooledThread(Callable) 는 예외를 기록만 하고 null 을 돌려주므로, 예외를 Future 로 넘기는 AppExecutorUtil 을 쓴다.
   */
  static <T, R> List<R> inParallel(List<T> items, RepoWork<T, R> work) throws IOException, InterruptedException {
    List<Future<R>> futures = new ArrayList<>();
    for (T item : items) {
      futures.add(AppExecutorUtil.getAppExecutorService().submit(() -> work.run(item)));
    }
    List<R> results = new ArrayList<>();
    try {
      for (Future<R> future : futures) results.add(await(future));
    }
    finally {
      for (Future<R> future : futures) future.cancel(true);
    }
    return results;
  }

  /** IDE 가 아는 작업본 변경(변경 목록)과 새 파일의 절대 경로. */
  private Set<String> localChangePaths() {
    ChangeListManager manager = ChangeListManager.getInstance(project);
    Set<String> result = new HashSet<>();
    for (com.intellij.openapi.vcs.changes.Change change : manager.getAllChanges()) {
      ContentRevision revision = change.getAfterRevision() != null ? change.getAfterRevision() : change.getBeforeRevision();
      if (revision != null) result.add(revision.getFile().getPath());
    }
    for (FilePath path : manager.getUnversionedFilesPaths()) result.add(path.getPath());
    return result;
  }

  /**
   * 모아 둔 알림에 해당하는 저장소만 서버에 묻지 않고 다시 비교하고 모은 것을 비운다. 브랜치가 바뀐 저장소(switchedRoots)는 저장소 정보부터 다시 읽는다(fetch 없음).
   * 창이 숨어 있으면 비교하지 않고 stale 만 세운다(브랜치가 바뀐 저장소는 남겨 두어 창이 보일 때 정보부터 읽는다).
   */
  private void recomparePending() {
    // 프로젝트를 닫은 뒤 늦게 온 알림(받기가 끝난 unlockFetch 등)은 무시한다.
    if (project.isDisposed()) return;
    // 전체 새로고침이 끝날 때 그 결과로 목록을 덮으므로, 그 사이 비교는 덮여 옛 상태가 남는다. 끝난 뒤(endBusy) 한다.
    if (busy) return;
    if (hidden) {
      stale = true;
      pendingRoots.clear();
      pendingPaths.clear();
      return;
    }
    // 작업이 끝나길 기다리던 새로고침(refresh · refreshRepo). 전체 새로고침은 모든 저장소를 다시 읽으므로 모아 둔 알림 · 저장소 하나 새로고침은 버린다.
    // 작업이 하나라도 도는 동안은 기다린다. 하나씩 꺼내고, 나머지는 그 새로고침이 끝날 때 endBusy 가 꺼낸다.
    if (refreshAgain || !queuedRepos.isEmpty()) {
      if (anyChanging()) {
        debounce.restart();
        return;
      }
      if (refreshAgain) {
        refreshAgain = false;
        queuedRepos.clear();
        pendingRoots.clear();
        pendingPaths.clear();
        switchedRoots.clear();
        refresh(refreshAgainAuto);
        return;
      }
      Iterator<Map.Entry<File, Queued>> waiting = queuedRepos.entrySet().iterator();
      Map.Entry<File, Queued> queued = waiting.next();
      waiting.remove();
      refreshRepo(queued.getKey(), queued.getValue().vcs(), queued.getValue().fetch());
      return;
    }
    // 작업본을 바꾸는 중인 저장소는 남겨 두고 끝난 뒤 정보부터 읽는다. 도중에 읽으면 Merge Branches 가 잠깐 옮겨 간 브랜치의 목록이 보였다 사라진다.
    Iterator<File> switched = switchedRoots.iterator();
    while (switched.hasNext()) {
      File root = switched.next();
      // 옛 브랜치 정보로 비교하지 않게 모아 둔 알림에서도 뺀다. 끝난 뒤 refreshRepo 가 정보부터 읽어 비교한다.
      pendingRoots.remove(root);
      if (changing(root)) {
        debounce.restart();
        continue;
      }
      switched.remove();
      refreshRepo(root, Vcs.GIT, false);
    }
    // 커밋 · 브랜치 전환이 온 저장소는 역머지 안내도 다시 세고, 파일 저장만 온 저장소는 비교만 한다(안내 세기는 git 을 여섯 번 더 띄운다).
    List<Repo> changed = new ArrayList<>();
    List<Repo> saved = new ArrayList<>();
    for (Repo repo : repos) {
      if (pendingRoots.contains(repo.root())) {
        changed.add(repo);
        continue;
      }
      for (String path : pendingPaths) {
        if (FileUtil.isAncestor(repo.root(), new File(path), false)) {
          saved.add(repo);
          break;
        }
      }
    }
    pendingRoots.clear();
    pendingPaths.clear();
    recompare(changed, false, false, true);
    recompare(saved, false, false, false);
  }

  /** 작업 스레드의 결과를 기다린다. 작업이 던진 IOException · InterruptedException 은 그대로 다시 던진다. */
  static <R> R await(Future<R> future) throws IOException, InterruptedException {
    try {
      return future.get();
    }
    catch (ExecutionException e) {
      if (e.getCause() instanceof IOException io) throw io;
      if (e.getCause() instanceof InterruptedException ie) throw ie;
      throw new IOException(e.getCause());
    }
  }

  /**
   * 무시 · 되돌리기 · 스테이징 풀기 · 모른 척 · Undo 뒤 그 일을 한 저장소(roots)만 서버에 묻지 않고 다시 비교한다(모른 척 목록 포함).
   * 목록에 roots 의 저장소가 하나도 없으면(매핑 폴더와 저장소 맨 위가 다름 등) 모든 저장소를 비교한다. 창이 숨어 있으면 보일 때 한다. EDT 에서 부른다.
   */
  void recompareRoots(Set<File> roots) {
    if (hidden) {
      stale = true;
      return;
    }
    List<Repo> targets = new ArrayList<>();
    for (Repo repo : repos) {
      if (roots.contains(repo.root())) targets.add(repo);
    }
    recompare(targets.isEmpty() ? repos : targets, false, true);
  }

  /** 고른 항목들의 저장소 루트. */
  private static Set<File> rootsOf(List<Change> changes) {
    Set<File> roots = new HashSet<>();
    for (Change c : changes) roots.add(c.repo().root());
    return roots;
  }

  /**
   * fetch 없이 targets 만 다시 비교하고 목록에서 그 저장소 것만 바꾼다.
   * full 이면 새 비교 차례를 잡아 그보다 늦게 끝난 옛 비교를 버리고, SVN 은 서버에 묻는다(닿지 못하면 작업본만).
   * 아니면 차례를 잡지 않아 저장소별 비교끼리 서로 버리지 않고 도중에 전체 비교가 새로 시작됐을 때만 결과를 버리며,
   * SVN 은 작업본만 읽고 들어올 변경은 마지막 서버 확인 결과(svnIncoming)를 쓴다.
   * assumed 가 거짓이면 git ls-files -v 를 건너뛰고 지금 목록에 있던 그 저장소의 모른 척 중 항목을 그대로 둔다.
   */
  private void recompare(List<Repo> targets, boolean full, boolean assumed) {
    recompare(targets, full, assumed, true);
  }

  /** recompare 와 같고, note 가 거짓이면 저장소 줄의 역머지 안내(「develop 에서 받을 커밋 N개」)를 다시 세지 않고 지난 것을 둔다. */
  private void recompare(List<Repo> requested, boolean full, boolean assumed, boolean note) {
    // 작업본을 바꾸는 중인 저장소는 지금 비교하지 않고 모아 둔 알림으로 넘겨 끝난 뒤 비교한다(지난 목록을 둔다).
    List<Repo> targets = new ArrayList<>();
    for (Repo repo : requested) {
      if (changing(repo.root())) pendingRoots.add(repo.root());
      else targets.add(repo);
    }
    if (targets.size() < requested.size()) debounce.restart();
    if (targets.isEmpty()) return;
    int seq = full ? ++compareSeq : compareSeq;
    Map<File, Integer> started = new HashMap<>();
    for (Repo repo : targets) started.put(repo.root(), rootSeqs.merge(repo.root(), 1, Integer::sum));
    ApplicationManager.getApplication().executeOnPooledThread(() -> {
      List<Change> result = new ArrayList<>();
      AtomicReference<String> error = new AtomicReference<>();
      // 비교에 실패한 저장소. 그 저장소 줄은 지난 결과를 두고, 다른 저장소의 결과는 그대로 바꾼다.
      Set<File> failedRoots = ConcurrentHashMap.newKeySet();
      // 비교하는 사이 작업본을 바꾸는 일이 시작된 저장소. 읽은 것이 도중 상태일 수 있어 지난 결과를 두고 끝난 뒤 다시 비교한다.
      Set<File> deferred = ConcurrentHashMap.newKeySet();
      try {
        for (List<Change> part : inParallel(targets, repo -> {
          REPO_SLOTS.acquire();
          try {
            if (repo.vcs() == Vcs.GIT) return compare(repo, assumed);
            if (!full) return compareSvnLocal(repo);
            try {
              return compareSvnRemote(repo);
            }
            catch (IOException offline) {
              error.set(messageOf(offline));
              svnIncoming.remove(repo.root());
              return compareSvn(repo, false);
            }
          }
          catch (IOException failed) {
            LOG.warn("리포지토리 다시 비교 실패 [" + repo.root().getName() + "] " + failed.getMessage());
            error.set(messageOf(failed));
            failedRoots.add(repo.root());
            return List.<Change>of();
          }
          finally {
            REPO_SLOTS.release();
          }
        })) {
          result.addAll(part);
        }
        for (Repo repo : targets) {
          if (changing(repo.root())) deferred.add(repo.root());
        }
      }
      catch (IOException ex) {
        error.set(messageOf(ex));
      }
      catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
        return;
      }
      String message = error.get();
      SwingUtilities.invokeLater(() -> {
        if (seq != compareSeq || project.isDisposed()) return;
        if (!deferred.isEmpty()) {
          pendingRoots.addAll(deferred);
          debounce.restart();
        }
        // 그사이 저장소 하나 새로고침이 저장소 정보(브랜치 · 추적 브랜치)를 바꿨으면 옛 정보로 한 그 저장소 비교는 버리고 지금 목록을 둔다.
        // 그 저장소의 더 늦은 비교 · 새로고침이 시작됐어도 이 결과는 버린다.
        Set<File> roots = new HashSet<>();
        for (Repo repo : targets) {
          File root = repo.root();
          if (repos.contains(repo) && !failedRoots.contains(root) && !deferred.contains(root) && started.get(root).equals(rootSeqs.get(root))) roots.add(root);
        }
        List<Change> next = new ArrayList<>();
        for (Change c : changes) {
          if (!roots.contains(c.repo().root()) || (!assumed && c.kind() == Kind.ASSUMED)) next.add(c);
        }
        for (Change c : result) {
          if (roots.contains(c.repo().root())) next.add(c);
        }
        showTitle(repos);
        // 새로고침 중이면 위쪽 상태 글은 그쪽 진행 글을 둔다.
        if (message != null) showStatus(message);
        else if (!busy) showSummary(next, summaryTail);
        // 저장소 순서만 달라졌을 뿐 항목이 같으면 트리를 다시 만들지 않는다. 다시 만들면 고른 줄과 비교 화면이 비워진다.
        if (next.size() == changes.size() && new HashSet<>(next).equals(new HashSet<>(changes))) {
          TreeUtil.invalidateCacheAndRepaint(tree.getUI());  // 저장소 줄 끝의 역머지 안내만 바뀌었을 수 있다.
          updateButtons();  // 커밋 · 푸시 뒤 올릴 커밋 수만 바뀌었을 수 있다.
          return;
        }
        changes = next;
        rebuildTree();
      });
      // 커밋 · 브랜치 전환 뒤 위쪽 줄의 「develop 에서 받을 커밋 N개 · 내 파일 N개 겹침」도 마지막으로 받아 둔 서버 상태로 다시 센다.
      // git 을 저장소마다 여러 번 띄우므로 목록을 먼저 보인 뒤에 센다.
      if (note) updateReverseNotes(targets);
    });
  }

  /** targets 가운데 Git 저장소의 역머지 안내를 받아 두지 않고 다시 세어 위쪽 줄 · 저장소 줄을 다시 그린다. 작업 스레드에서 부른다. */
  private void updateReverseNotes(List<Repo> targets) {
    List<Repo> git = new ArrayList<>();
    for (Repo repo : targets) {
      if (repo.vcs() == Vcs.GIT) git.add(repo);
    }
    if (git.isEmpty()) return;
    try {
      inParallel(git, repo -> {
        REPO_SLOTS.acquire();
        try {
          updateReverseNote(repo, false);
        }
        finally {
          REPO_SLOTS.release();
        }
        return null;
      });
    }
    catch (IOException unreachable) {
      // updateReverseNote 는 실패를 안내 지우기로 처리하고 던지지 않는다.
    }
    catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return;
    }
    SwingUtilities.invokeLater(() -> {
      showTitle(repos);
      // 안내 글이 길어진 만큼 줄 폭도 다시 재야 그 글이 눌린다.
      TreeUtil.invalidateCacheAndRepaint(tree.getUI());
    });
  }

  /** 도구줄 새로고침 동작. 새로고침이 도는 동안(busy) 꺼진다. 글은 풍선 도움말로 보인다. */
  private final class RefreshAction extends DumbAwareAction {
    private final Runnable run;

    RefreshAction(String key, Icon icon, Runnable run) {
      super(SyncBundle.message(key), null, icon);
      this.run = run;
    }

    @Override public @NotNull ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.BGT; }
    @Override public void update(@NotNull AnActionEvent e) { e.getPresentation().setEnabled(!busy && pulling == 0); }
    @Override public void actionPerformed(@NotNull AnActionEvent e) { run.run(); }
  }

  /** 도구줄 보기 거르기. 넷 중 하나만 눌린 상태(라디오)이고, kind 가 null 이면 전체. 아이콘 없이 글만 보인다. */
  private final class ModeAction extends DumbAwareToggleAction implements CustomComponentAction {
    private final Kind kind;

    ModeAction(String key, Kind kind) {
      super(SyncBundle.message(key), null, null);
      this.kind = kind;
      getTemplatePresentation().putClientProperty(ActionUtil.SHOW_TEXT_IN_TOOLBAR, true);
    }

    @Override public @NotNull ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.BGT; }
    @Override public boolean isSelected(@NotNull AnActionEvent e) { return modeFilter == kind; }

    /**
     * 도구줄 기본 글 단추와 같되, 글 폭을 실제로 그리는 그래픽(화면 배율 · 글꼴 다듬기 포함)의 글꼴 치수로 잰다.
     * 기본 단추는 컴포넌트 글꼴 치수로 재는데, 윈도우에서 Moa Mono 한글은 그 치수(영문 1.5칸)보다 넓게(영문 2칸) 그려져
     * 글이 단추를 넘쳐 옆 단추 글과 겹친다. 그릴 때와 같은 그래픽에서 재면 그린 폭과 같다.
     * 화면에 붙기 전에는 그래픽이 없어 기본 치수로 재고, 붙을 때 다시 잰다.
     */
    @Override
    public @NotNull JComponent createCustomComponent(@NotNull Presentation presentation, @NotNull String place) {
      return new ActionButtonWithText(this, presentation, place, ActionToolbar.DEFAULT_MINIMUM_BUTTON_SIZE) {
        @Override
        public FontMetrics getFontMetrics(Font font) {
          Graphics g = GraphicsUtil.safelyGetGraphics(this);
          if (g == null) return super.getFontMetrics(font);
          try {
            UISettings.setupAntialiasing(g);
            return g.getFontMetrics(font);
          }
          finally {
            g.dispose();
          }
        }

        @Override
        public void addNotify() {
          super.addNotify();
          revalidate();
        }
      };
    }

    @Override
    public void setSelected(@NotNull AnActionEvent e, boolean state) {
      if (!state) return;  // 눌린 것을 다시 눌러도 거르기는 풀리지 않는다.
      modeFilter = kind;
      rebuildTree();
    }
  }

  /** 도구줄 「Group by Directory」: 묶음 줄 아래를 상위 폴더별로 한 번 더 묶는다. 고른 값은 IDE 를 다시 켜도 남는다. */
  private final class GroupByFolderAction extends DumbAwareToggleAction {
    GroupByFolderAction() {
      super(SyncBundle.message("sync.group.folder"), null, AllIcons.Actions.GroupByPackage);
    }

    @Override public @NotNull ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.BGT; }
    @Override public boolean isSelected(@NotNull AnActionEvent e) { return byFolder; }

    @Override
    public void setSelected(@NotNull AnActionEvent e, boolean state) {
      byFolder = state;
      PropertiesComponent.getInstance().setValue(GROUP_BY_FOLDER_KEY, state);
      rebuildTree();
    }
  }

  /**
   * work 를 IDE 아래 상태 표시줄의 진행 막대(title, ✕ 로 취소)와 함께 작업 스레드에서 돌린다.
   * killable 이면 ✕ 를 누를 때 work 를 도는 스레드를 중단(interrupt)한다. run 이 그때 git · svn 프로세스를 끝내고, work 는 InterruptedException 을 받아 스스로 마무리한다.
   * 아니면(pull · fetch 처럼 저장소를 바꾸는 work) 진행 막대만 내리고 work 는 끝까지 둔다. 도중에 죽인 git 은 .lock 파일 · 반쯤 바뀐 작업본을 남긴다.
   */
  private void inBackground(String title, boolean killable, Runnable work) {
    ProgressManager.getInstance().run(new Task.Backgroundable(project, title, true) {
      @Override
      public void run(@NotNull ProgressIndicator indicator) {
        indicator.setIndeterminate(true);
        Future<?> job = ApplicationManager.getApplication().executeOnPooledThread(work);
        while (true) {
          try {
            job.get(CANCEL_POLL_MS, TimeUnit.MILLISECONDS);
            return;
          }
          catch (TimeoutException running) {
            if (indicator.isCanceled()) {
              if (killable) job.cancel(true);
              return;
            }
          }
          catch (CancellationException cancelled) {
            return;
          }
          catch (ExecutionException e) {
            LOG.warn(e.getCause());
            return;
          }
          catch (InterruptedException e) {
            if (killable) job.cancel(true);
            Thread.currentThread().interrupt();
            return;
          }
        }
      }
    });
  }

  /**
   * IDE 동작을 부르는 단추. forSelectedRepo 면 트리에서 고른 저장소들의 루트를 VIRTUAL_FILE(_ARRAY) 로 넘겨
   * 받기 창은 첫 저장소로 열린다(DvcsUtil.guessRepositoryForOperation 이 VIRTUAL_FILE 을 먼저 본다).
   * 고른 저장소가 없으면 IDE 기본(마지막 편집 파일의 저장소)을 따른다.
   */
  /** 단추 바탕과 테두리를 color 로 채우고 글자는 흰색으로 쓴다(Pull All 처럼 채운 모양, 테두리는 바탕과 같은 색이라 보이지 않는다). */
  static JButton tint(JButton button, Color color) {
    button.putClientProperty("JButton.backgroundColor", color);
    button.putClientProperty("JButton.borderColor", color);
    button.putClientProperty("JButton.focusedBorderColor", color);
    button.putClientProperty("JButton.textColor", Color.WHITE);
    // 기본 단추(Pull All · Pull Selected)와 같은 굵은 글자로 맞춘다.
    button.setFont(button.getFont().deriveFont(Font.BOLD));
    return button;
  }

  private JButton actionButton(String text, Icon icon, String actionId, boolean forSelectedRepo) {
    JButton button = new JButton(text, icon);
    // 누른 단추가 일하는 동안 꺼지면 초점이 옆 단추로 넘어가 테두리가 생긴다. 아래 단추 줄은 마우스로만 쓰므로 초점을 받지 않는다.
    button.setFocusable(false);
    button.addActionListener(e -> {
      // Git.Pull 은 Git 전용이라 SVN 저장소에서는 꺼져 있다. SVN 은 svn update 로 받는다.
      // Git 과 SVN 이 섞여 있으면 받기는 SVN 저장소를 svn update 로 받고 Git 저장소는 Git.Pull 로 이어 받는다.
      List<Repo> targets = forSelectedRepo ? buttonTargets() : List.of();
      if ((ACTION_PULL.equals(actionId) || ACTION_UPDATE_ALL.equals(actionId)) && !repos.isEmpty()) {
        // 새로고침이 도는 동안 받으면 받기 뒤 다시 비교가 새로고침 결과를 버리고, SVN 은 같은 작업본에 update · status 가 겹친다.
        if (busy) {
          showStatus(SyncBundle.message("sync.pull.wait"));
          return;
        }
        // 받기는 IntelliJ 받기 창을 거치지 않고 저장소마다 직접 받는다. SVN 은 svn update, Git 은 git pull --ff-only(그냥 못 받는 저장소만 IntelliJ 받기 창).
        // 마지막 원격 확인 결과로 들어올 변경 · 충돌이 있는 저장소만 받고, 하나도 없으면 알림 창만 띄운다.
        List<Repo> svnRepos = new ArrayList<>();
        List<Repo> gitRepos = new ArrayList<>();
        for (Repo repo : forSelectedRepo ? targets : repos) {
          if (!hasIncoming(List.of(repo))) continue;
          (repo.vcs() == Vcs.SVN ? svnRepos : gitRepos).add(repo);
        }
        if (svnRepos.isEmpty() && gitRepos.isEmpty()) {
          Messages.showInfoMessage(project, SyncBundle.message("sync.nothing.to.pull"), text);
          return;
        }
        // 들어올 파일에 편집기의 저장 안 한 내용이 있으면 받기 전에 디스크에 쓴다(메모리 · 디스크 내용 다름 창이 뜨지 않게).
        saveAllDocuments();
        if (!svnRepos.isEmpty()) svnUpdate(text, svnRepos);
        if (!gitRepos.isEmpty()) gitPull(text, gitRepos);
        return;
      }
      if (ACTION_PUSH.equals(actionId)) {
        pushIfAhead(button, text, targets);
        return;
      }
      // 문서 보안으로 바뀐 문서가 있으면 그것을 뺀 나갈 변경만 체크된 커밋 창을 연다. 암호화된 문서가 서버에 올라가지 않게 한다.
      int secured = (int) changes.stream().filter(c -> c.kind() == Kind.SECURED).count();
      if (ACTION_COMMIT.equals(actionId) && secured > 0) {
        List<Change> outgoing = changes.stream().filter(c -> c.kind() == Kind.OUTGOING && !UNTRACKED_STATUS.contains(c.status())).toList();
        if (outgoing.isEmpty()) {
          showStatus(SyncBundle.message("sync.commit.only.secured", secured));
          return;
        }
        commitFiles(text, outgoing);
        showStatus(SyncBundle.message("sync.commit.secured.left", secured));
        return;
      }
      runAction(text, actionId, forSelectedRepo ? selectedGitRootsContext() : DataManager.getInstance().getDataContext(this));
    });
    return button;
  }

  /** 받기를 시작한다: 받기 단추 둘을 끈다. endPull 과 짝. EDT. */
  private void startPull() {
    pulling++;
    setPullEnabled(false);
  }

  /** 받기 하나가 끝났다. 모두 끝났으면 단추를 켜고, 받는 동안 미뤄 둔 새로고침을 한다(endBusy). EDT. */
  private void endPull() {
    if (--pulling > 0) return;
    if (!busy) endBusy();
  }

  /** 받기 단추 둘을 켜거나 끈다. EDT. */
  private void setPullEnabled(boolean on) {
    pullButton.setEnabled(on);
    pullAllButton.setEnabled(on);
  }

  /**
   * Git 저장소마다 git pull --ff-only 를 작업 스레드에서 동시에 돌린다(상태 표시줄 진행 막대, ✕ 로 취소).
   * IntelliJ Update Project 는 저장소마다 확인 명령을 차례로 띄워 저장소 7개면 40초가 넘지만, 이렇게 하면 가장 느린 fetch 하나만큼 걸린다.
   * 그냥 받지 못하는 저장소(내 커밋과 갈라짐 · 저장 안 한 변경과 겹침 · 충돌 중)는 전처럼 IntelliJ 받기 창(Git.Pull)으로 넘긴다.
   * 받는 동안 그 루트를 fetching 에 두어 저장소 알림으로 따로 다시 비교하지 않게 하고(그 저장소에 fetch 가 돌고 있으면 끝나기를 기다린다),
   * 끝나면 파일 보기를 새로 읽고 한 번 다시 비교한다. ✕ 로 취소해도 돌던 pull 은 끝까지 둔다.
   * 받은 저장소가 있으면 받은 커밋 · 파일 수를 알림 풍선으로 알린다(「커밋 보기」로 Git Log 창).
   */
  private void gitPull(String text, List<Repo> targets) {
    List<File> roots = new ArrayList<>();
    for (Repo repo : targets) roots.add(repo.root());
    startPull();
    String progress = SyncBundle.message("sync.git.pulling", text, roots.size());
    showStatus("");
    showGauge(progress, 0, 0);
    inBackground(progress, false, () -> {
      try {
        Map<File, String> failed = Collections.synchronizedMap(new LinkedHashMap<>());
        // 다른 작업(Merge Branches · Undo)이 도는 중이라 받지 않은 저장소. 받기 창으로 넘기지 않고 알리기만 한다.
        Map<File, String> busyRoots = Collections.synchronizedMap(new LinkedHashMap<>());
        Map<File, String> befores = new ConcurrentHashMap<>();
        // 받은 커밋이 바꾼 파일(저장소 기준). 받기가 끝난 저장소만 있고, 없는 저장소는 차이를 다시 구해 새로 읽힌다(refreshChanged).
        Map<File, Set<String>> touchedFiles = new ConcurrentHashMap<>();
        List<Pulled> pulled = Collections.synchronizedList(new ArrayList<>());
        try {
          inParallel(roots, root -> {
            String work;
            try {
              work = beginWork(root);
            }
            catch (IOException running) {
              busyRoots.put(root, messageOf(running));
              return null;
            }
            boolean locked = false;
            try {
              lockFetch(root);
              locked = true;
              // 받기 전 커밋은 .git 안 파일로 읽고, 못 읽는 저장소(worktree 등)만 git 으로 읽는다.
              String before = refHash(root, GIT_HEAD);
              if (before == null) before = git(root, "rev-parse", GIT_HEAD).trim();
              befores.put(root, before);
              pullFastForward(root);
              // 받은 커밋 수 · 파일 수(알림)와 새로 읽을 파일을 git log 한 번으로 얻는다(PULLED_FORMAT).
              String log = git(root, "log", PULLED_FORMAT, "--name-only", "--no-renames", "-m", before + "..HEAD");
              pulled.add(countPulled(log));
              touchedFiles.put(root, pulledPaths(log));
            }
            catch (IOException e) {
              LOG.warn("받기 실패 [" + root.getName() + "] " + e.getMessage());
              failed.put(root, messageOf(e));
            }
            finally {
              if (locked) unlockFetch(root);
              endWork(work);
            }
            return null;
          });
        }
        catch (IOException unreachable) {
          // 저장소별 실패는 failed 에 담겼다.
        }
        catch (InterruptedException e) {
          Thread.currentThread().interrupt();
          for (File root : roots) refreshPulled(root, befores.get(root), touchedFiles.get(root));
          SwingUtilities.invokeLater(() -> {
            showStatus(SyncBundle.message("sync.interrupted"));
            recompare(targets, true, true);
          });
          return;
        }
        // 받은 저장소는 받은 커밋의 파일 목록으로 바로 새로 읽는다. 목록이 없는 저장소(받기 실패)만 git diff 를 띄우므로 동시에 돌린다.
        try {
          inParallel(roots, root -> {
            refreshPulled(root, befores.get(root), touchedFiles.get(root));
            return null;
          });
        }
        catch (IOException unreachable) {
          // refreshChanged 는 차이를 구하지 못하면 저장소 전체를 다시 읽고 예외를 내지 않는다.
        }
        catch (InterruptedException e) {
          // 끊기면 남은 저장소가 빠지지 않게 차례로 다시 읽는다(git 이 끊겨 실패하면 저장소 전체를 다시 읽는다).
          Thread.currentThread().interrupt();
          for (File root : roots) refreshPulled(root, befores.get(root), touchedFiles.get(root));
        }
        // 그냥 받지 못하는 저장소는 까닭에 따라 넘긴다(pullFallback): 풀지 않은 충돌은 충돌 창부터, 커밋 안 한 변경과 겹치면 Stash 하고 받는
        // IntelliJ Update Project(updateWithStash), 내 커밋과 갈라졌으면 IntelliJ 받기 창. 다른 실패(서버 연결 · 인증 등)는 이유를 보인다.
        List<File> toDialog = new ArrayList<>();
        List<File> toUpdate = new ArrayList<>();
        List<File> toResolve = new ArrayList<>();
        List<String> names = new ArrayList<>();
        List<String> reasons = new ArrayList<>();
        List<String> details = new ArrayList<>();
        for (Map.Entry<File, String> failure : failed.entrySet()) {
          File root = failure.getKey();
          PullFallback fallback = pullFallback(failure.getValue());
          // 갈라졌는데 커밋 안 한 변경도 있으면 IntelliJ 받기 창은 Stash 하지 않아 「덮어써진다」로 멈출 수 있다. Stash 하는 쪽으로 받는다.
          if (fallback == PullFallback.DIALOG && hasUncommitted(root)) fallback = PullFallback.UPDATE;
          switch (fallback) {
            case DIALOG -> toDialog.add(root);
            case UPDATE -> toUpdate.add(root);
            case RESOLVE -> toResolve.add(root);
            case NONE -> {
              reasons.add(root.getName() + ": " + reason(failure.getValue()));
              details.add(root.getName() + "\n" + failure.getValue());
            }
          }
          if (fallback != PullFallback.NONE && fallback != PullFallback.RESOLVE) names.add(root.getName());
        }
        int skipped = failed.size() + busyRoots.size();
        String summary = skipped == 0 ? SyncBundle.message("sync.git.pulled", text, roots.size())
                         : !names.isEmpty() ? SyncBundle.message("sync.git.pulled.partly", text, roots.size() - skipped, String.join(", ", names))
                         : SyncBundle.message("sync.git.pulled.failed", text, roots.size() - skipped, skipped);
        List<String> lines = new ArrayList<>(busyRoots.values());
        lines.addAll(reasons);
        String message = lines.isEmpty() ? summary : summary + "\n" + String.join("\n", lines);
        int repoCount = 0;
        int commits = 0;
        int files = 0;
        for (Pulled one : pulled) {
          if (one.commits() == 0) continue;
          repoCount++;
          commits += one.commits();
          files += one.files();
        }
        String done = SyncBundle.message("sync.notify.pulled", repoCount, commits, files);
        boolean any = repoCount > 0;
        // IDE 의 invokeLater 로 연다(SwingUtilities 로 연 받기 창은 쓰기 안전하지 않은 문맥이 된다. pushIfAhead 와 같다).
        ApplicationManager.getApplication().invokeLater(() -> {
          showStatus(message);
          if (any) balloon(project, false, text, done, showCommitsAction(project));
          recompare(targets, true, true);
          if (!reasons.isEmpty()) {
            String all = String.join("\n\n", details);
            balloon(project, true, text, String.join("\n", reasons),
                    NotificationAction.createSimple(SyncBundle.message("sync.notify.details"), () -> Messages.showErrorDialog(project, all, text)));
          }
          if (!toResolve.isEmpty()) askResolveFirst(text, toResolve);
          if (!toUpdate.isEmpty()) updateWithStash(text, toUpdate);
          if (!toDialog.isEmpty()) runAction(text, ACTION_PULL, rootsContext(toDialog));
        }, ModalityState.nonModal(), project.getDisposed());
      }
      finally {
        // 실패 · 중단 · 예외 어느 쪽이든 받기 단추를 다시 켠다.
        SwingUtilities.invokeLater(this::endPull);
      }
    });
  }

  /** root 에 커밋 안 한 변경(추적 중인 파일)이 있는가. 작업 스레드에서 부른다. 읽지 못하면 거짓(지금처럼 받기 창으로 넘긴다). */
  private static boolean hasUncommitted(File root) {
    try {
      return !git(root, "status", "--porcelain", "--untracked-files=no").isBlank();
    }
    catch (IOException e) {
      LOG.info("커밋 안 한 변경 확인 실패: " + root, e);
      return false;
    }
    catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return false;
    }
  }

  /** 풀지 않은 충돌이 있어 받지 못한 저장소: 충돌 창부터 열지 묻고, 열면 창을 닫은 뒤 그 저장소들을 다시 비교한다. EDT. */
  private void askResolveFirst(String text, List<File> roots) {
    List<String> names = new ArrayList<>();
    for (File root : roots) names.add(root.getName());
    int answer = Messages.showYesNoDialog(project, SyncBundle.message("sync.pull.resolve.first", String.join(", ", names)), text,
                                          SyncBundle.message("sync.button.resolve"), Messages.getCancelButton(), Messages.getWarningIcon());
    if (answer == Messages.YES) ConflictResolve.open(project, roots, List.of(), () -> recompare(reposOf(roots), false, false));
  }

  /**
   * 커밋 안 한 변경과 겹쳐 그냥 받지 못한 Git 저장소를 IntelliJ Update Project 와 같은 방법(GitUpdateProcess)으로 받는다:
   * 변경을 Stash 해 두고 설정의 받기 방법(머지 · 리베이스)으로 받은 뒤 되살린다. 받다가 · 되살리다 충돌이 나면 IntelliJ 가 충돌 창을 연다
   * (되살리기 충돌은 왼쪽이 커밋하지 않은 내 변경). 실패는 IntelliJ 가 알림으로 알린다. 끝나면 바뀐 파일을 다시 읽고 그 저장소들을 다시 비교한다. EDT.
   */
  private void updateWithStash(String text, List<File> roots) {
    GitRepositoryManager manager = GitRepositoryManager.getInstance(project);
    List<GitRepository> repositories = new ArrayList<>();
    for (File root : roots) {
      VirtualFile vRoot = LocalFileSystem.getInstance().findFileByIoFile(root);
      GitRepository repo = vRoot == null ? null : manager.getRepositoryForRootQuick(vRoot);
      if (repo != null) repositories.add(repo);
      else LOG.warn("IntelliJ 에 등록되지 않은 Git 저장소라 Stash 하고 받지 못함: " + root);
    }
    if (repositories.isEmpty()) {
      showStatus(SyncBundle.message("sync.update.stash.unregistered", text));
      return;
    }
    new Task.Backgroundable(project, SyncBundle.message("sync.update.stash", text), true) {
      private GitUpdateResult result;

      @Override
      public void run(@NotNull ProgressIndicator indicator) {
        Map<File, String> befores = new LinkedHashMap<>();
        Map<File, Set<String>> dirty = new LinkedHashMap<>();
        for (GitRepository repo : repositories) {
          File root = VfsUtilCore.virtualToIoFile(repo.getRoot());
          befores.put(root, headOrNull(root));
          dirty.put(root, dirtyOrEmpty(root));
        }
        try {
          result = new GitUpdateProcess(project, indicator, repositories, UpdatedFiles.create(), null, true, true)
            .update(GitVcsSettings.getInstance(project).getUpdateMethod());
        }
        finally {
          // Stash · 되살리기로 커밋 안 한 내 파일도 디스크에서 바뀌었으므로 함께 다시 읽는다.
          for (Map.Entry<File, String> before : befores.entrySet()) {
            refreshChanged(project, before.getKey(), before.getValue(), dirty.get(before.getKey()));
          }
        }
      }

      @Override
      public void onFinished() {
        if (project.isDisposed()) return;
        if (result != null) {
          showStatus(SyncBundle.message(result.isSuccess() ? "sync.update.stash.done" : "sync.update.stash.left", text,
                                        repoNames(repositories)));
        }
        recompare(reposOf(roots), false, false);
      }
    }.queue();
  }

  private static String repoNames(List<GitRepository> repositories) {
    List<String> names = new ArrayList<>();
    for (GitRepository repo : repositories) names.add(repo.getRoot().getName());
    return String.join(", ", names);
  }

  /** roots 에 해당하는 지금 목록의 저장소(목록에 없는 것은 뺀다). */
  private List<Repo> reposOf(Collection<File> roots) {
    List<Repo> result = new ArrayList<>();
    for (Repo repo : repos) {
      if (roots.contains(repo.root())) result.add(repo);
    }
    return result;
  }

  /** root 의 HEAD 커밋. 읽지 못하면 null(refreshChanged 가 저장소 전체를 다시 읽는다). 작업 스레드. */
  private static @Nullable String headOrNull(File root) {
    try {
      return git(root, "rev-parse", "HEAD").trim();
    }
    catch (IOException e) {
      return null;
    }
    catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return null;
    }
  }

  /** root 의 커밋 안 한 변경이 있는 파일(Stash 로 치우면 디스크에서 바뀐다). 읽지 못하면 빈 집합. 작업 스레드. */
  private static Set<String> dirtyOrEmpty(File root) {
    try {
      return ReverseMerge.lines(git(root, "diff", "--name-only", "--no-renames", "HEAD"));
    }
    catch (IOException e) {
      return Set.of();
    }
    catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return Set.of();
    }
  }

  /**
   * 「충돌 풀기」: 목록에 풀지 않은 충돌이 있는 저장소 전부를 충돌 창으로 연다(ConflictResolve). 단추가 어느 저장소의 충돌로든 켜지므로 고른 저장소로 좁히지 않는다.
   * Git 은 열 때 git 으로 다시 읽고, SVN 은 목록의 충돌 파일을 넘긴다. 창을 닫으면 그 저장소들을 다시 비교한다. EDT.
   * SVN 의 충돌 문서(isDocument)는 합칠 수 없어 충돌 창에 넣지 않고 서버 것으로 받는다(takeServerDocs, 확인을 받음).
   */
  private void resolveConflicts() {
    Set<File> gitRoots = new LinkedHashSet<>();
    List<File> svnFiles = new ArrayList<>();
    List<Change> svnDocs = new ArrayList<>();
    Set<File> touched = new LinkedHashSet<>();
    for (Change c : changes) {
      if (c.kind() != Kind.UNRESOLVED) continue;
      if (c.repo().vcs() == Vcs.SVN && isDocument(c.path())) {
        svnDocs.add(c);
        continue;
      }
      touched.add(c.repo().root());
      if (c.repo().vcs() == Vcs.GIT) gitRoots.add(c.repo().root());
      else svnFiles.add(new File(c.repo().root(), c.path()));
    }
    if (!svnDocs.isEmpty()) takeServerDocs(SyncBundle.message("sync.button.resolve"), svnDocs);
    if (gitRoots.isEmpty() && svnFiles.isEmpty()) {
      if (svnDocs.isEmpty()) showStatus(SyncBundle.message("sync.resolve.none"));
      return;
    }
    saveAllDocuments();
    ConflictResolve.open(project, gitRoots, svnFiles, () -> recompare(reposOf(touched), false, false));
  }

  /**
   * before 커밋 이후 작업본에서 달라진 파일만 IDE 에 다시 읽히고 변경 목록에 알린다(Pull · Merge Branches 뒤). 저장소 전체를 훑으면 파일이 많을수록 느리다.
   * 파일과 그 폴더(새로 생기거나 지워진 파일을 알게)를 다시 읽고, 폴더째 새로 생겼으면 IDE 가 아는 가장 가까운 위 폴더를 통째로 읽는다.
   * also 는 before 와 같아졌어도 디스크에서 바뀐 파일이다(합치기 전에 Stash 로 치운 내 수정).
   * before 가 없거나 차이를 구하지 못하면 저장소 전체를 다시 읽는다. 작업 스레드에서 부른다.
   */
  static void refreshChanged(Project project, File root, @Nullable String before) {
    refreshChanged(project, root, before, Set.of());
  }

  static void refreshChanged(Project project, File root, @Nullable String before, Set<String> also) {
    if (before == null) {
      refreshAll(LocalFileSystem.getInstance(), VcsDirtyScopeManager.getInstance(project), root);
      return;
    }
    Set<String> changed;
    try {
      changed = ReverseMerge.lines(git(root, "diff", "--name-only", "--no-renames", before));
    }
    catch (IOException | InterruptedException e) {
      if (e instanceof InterruptedException) Thread.currentThread().interrupt();
      refreshAll(LocalFileSystem.getInstance(), VcsDirtyScopeManager.getInstance(project), root);
      return;
    }
    changed.addAll(also);
    refreshPaths(project, root, changed);
  }

  /** 받기 뒤 새로 읽기: 받은 커밋의 파일 목록(touched)이 있으면 그것으로, 없으면(받기 실패 · 중단) before 와의 차이로(refreshChanged). 작업 스레드에서 부른다. */
  private void refreshPulled(File root, @Nullable String before, @Nullable Set<String> touched) {
    // before 가 없으면 받기를 시작하지 않은 저장소(다른 작업이 도는 중 · 받기 전 실패 · 중단)라 바뀐 파일이 없다. 저장소 전체를 다시 읽지 않는다.
    if (before == null) return;
    if (touched != null) refreshPaths(project, root, touched);
    else refreshChanged(project, root, before);
  }

  /** root 기준 경로들(changed)을 IDE 가 다시 읽고 변경 목록에 알린다. 폴더째 새로 생긴 곳은 IDE 가 아는 가장 가까운 위 폴더를 통째로 읽는다. */
  static void refreshPaths(Project project, File root, Set<String> changed) {
    LocalFileSystem fs = LocalFileSystem.getInstance();
    VcsDirtyScopeManager dirty = VcsDirtyScopeManager.getInstance(project);
    Set<File> files = new LinkedHashSet<>();
    Set<File> dirs = new LinkedHashSet<>();
    List<FilePath> paths = new ArrayList<>();
    for (String path : changed) {
      File file = new File(root, path);
      files.add(file);
      paths.add(VcsUtil.getFilePath(file, false));
      File dir = file.getParentFile();
      if (fs.findFileByIoFile(dir) != null) {
        files.add(dir);
        continue;
      }
      while (!dir.equals(root) && fs.findFileByIoFile(dir) == null) dir = dir.getParentFile();
      dirs.add(dir);
    }
    if (!files.isEmpty()) fs.refreshIoFiles(files, true, false, null);
    if (!dirs.isEmpty()) fs.refreshIoFiles(dirs, true, true, null);
    if (!paths.isEmpty()) dirty.filePathsDirty(paths, null);
  }

  private static void refreshAll(LocalFileSystem fs, VcsDirtyScopeManager dirty, File root) {
    fs.refreshIoFiles(List.of(root), true, true, null);
    dirty.filePathsDirty(null, List.of(VcsUtil.getFilePath(root, true)));
  }

  /**
   * 받은 커밋 목록 형식: 커밋마다 「PULLED_COMMIT_MARK 해시 부모들」 머리 줄 뒤에 바꾼 파일. -m 이면 합치기 커밋은 부모마다 머리 줄과 그 부모와의 차이가 한 번씩 나온다.
   * 그래서 받은 뒤 바뀐 파일은 모두 나오고(합치기에서 고친 것 포함), 커밋 · 파일 수는 countPulled 가 합치기를 빼고 센다.
   */
  static final String PULLED_FORMAT = "--format=%x01%H %P";

  /** PULLED_FORMAT 출력에서 받은 커밋 수(같은 해시는 한 번)와, 합치기가 아닌 커밋이 바꾼 겹치지 않는 파일 수(알림에 보일 수). */
  static Pulled countPulled(String log) {
    Set<String> commits = new HashSet<>();
    Set<String> files = new HashSet<>();
    boolean merge = false;
    for (String line : log.split("\n")) {
      if (line.startsWith(PULLED_COMMIT_MARK)) {
        String[] head = line.substring(PULLED_COMMIT_MARK.length()).trim().split(" ");
        commits.add(head[0]);
        merge = head.length > 2;
      }
      else if (!line.isBlank() && !merge) files.add(line);
    }
    return new Pulled(commits.size(), files.size());
  }

  /** PULLED_FORMAT 출력에서 다시 읽을 파일: 합치기 커밋이 바꾼 것까지 모두. */
  static Set<String> pulledPaths(String log) {
    Set<String> files = new LinkedHashSet<>();
    for (String line : log.split("\n")) {
      if (!line.startsWith(PULLED_COMMIT_MARK) && !line.isBlank()) files.add(line);
    }
    return files;
  }

  /** repos 가운데 들어올 변경 · 충돌이 하나라도 있거나, 받을 커밋이 있는(파일 차이는 없어도) Git 저장소가 있는가. */
  private boolean hasIncoming(List<Repo> targets) {
    for (Repo repo : targets) {
      Tracking counts = tracking.get(repo.root());
      if (repo.vcs() == Vcs.GIT && counts != null && counts.behind() > 0) return true;
    }
    for (Change c : changes) {
      if ((c.kind() == Kind.INCOMING || c.kind() == Kind.BOTH) && targets.contains(c.repo())) return true;
    }
    return false;
  }

  /**
   * 고른 Git 저장소(없으면 전부)에 원격보다 앞선 커밋이 있을 때만 IntelliJ Push 창을 연다. 없으면 Push 창 대신 알림 창을 띄운다.
   * 마지막 비교가 센 앞선 커밋 수(Push 단추 숫자, tracking)가 있거나 추적 브랜치가 없는 저장소가 있으면 git 없이 바로 연다.
   * 앞선 것이 없다고 센 저장소만 그 사이 커밋했을 수 있어 작업 스레드에서 저장소마다 동시에 git rev-list 로 다시 센다.
   * 세지 못한 저장소는 Push 창이 다루도록 앞선 것으로 본다.
   */
  private void pushIfAhead(JButton button, String text, List<Repo> targets) {
    List<Repo> unsure = new ArrayList<>();
    boolean known = false;
    for (Repo repo : targets) {
      if (repo.vcs() != Vcs.GIT) continue;
      Tracking counts = tracking.get(repo.root());
      if (repo.upstream() == null || (counts != null && counts.ahead() > 0)) known = true;
      else unsure.add(repo);
    }
    if (known || unsure.isEmpty()) {
      runPush(text);
      return;
    }
    button.setEnabled(false);
    ApplicationManager.getApplication().executeOnPooledThread(() -> {
      boolean ahead = false;
      try {
        for (Boolean one : inParallel(unsure, repo -> {
          try {
            return Integer.parseInt(git(repo.root(), "rev-list", "--count", upstreamRef(repo) + "..HEAD").trim()) > 0;
          }
          catch (IOException | NumberFormatException e) {
            return true;
          }
        })) {
          ahead |= one;
        }
      }
      catch (IOException e) {
        ahead = true;
      }
      catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        return;
      }
      finally {
        SwingUtilities.invokeLater(() -> button.setEnabled(true));
      }
      boolean found = ahead;
      // IDE 의 invokeLater 로 연다. SwingUtilities.invokeLater 로 연 Push 창은 쓰기 안전하지 않은 문맥이 되어,
      // 창의 Push 단추가 파일을 저장할 때 「Write-unsafe context」 오류가 난다.
      ApplicationManager.getApplication().invokeLater(() -> {
        if (found) runPush(text);
        else Messages.showInfoMessage(project, SyncBundle.message("sync.nothing.to.push"), text);
      }, ModalityState.nonModal(), project.getDisposed());
    });
  }

  /** 고른 Git 저장소들의 루트를 넘겨 IntelliJ Push 창을 연다. */
  private void runPush(String text) {
    runAction(text, ACTION_PUSH, selectedGitRootsContext());
  }

  /** 트리에서 고른 Git 저장소 루트를 VIRTUAL_FILE(_ARRAY) 로 담은 동작 문맥. 고른 것이 없으면 이 창의 기본 문맥. */
  private DataContext selectedGitRootsContext() {
    List<File> files = new ArrayList<>();
    for (Repo repo : selectedRepos()) {
      // Git 동작에 SVN 루트를 넘기면 첫 루트가 SVN 일 때 받기 창이 저장소를 고르지 못한다.
      if (repo.vcs() == Vcs.GIT) files.add(repo.root());
    }
    return rootsContext(files);
  }

  /** files 의 Git 루트를 VIRTUAL_FILE(_ARRAY) 로 담은 동작 문맥. 비어 있으면 이 창의 기본 문맥. */
  private DataContext rootsContext(List<File> files) {
    DataContext context = DataManager.getInstance().getDataContext(this);
    List<VirtualFile> roots = new ArrayList<>();
    for (File file : files) {
      VirtualFile root = LocalFileSystem.getInstance().findFileByIoFile(file);
      if (root != null) roots.add(root);
    }
    if (roots.isEmpty()) return context;
    return SimpleDataContext.builder().setParent(context)
      .add(CommonDataKeys.VIRTUAL_FILE, roots.get(0))
      .add(CommonDataKeys.VIRTUAL_FILE_ARRAY, roots.toArray(VirtualFile[]::new))
      .build();
  }

  /** 단추가 다룰 저장소: 트리에서 고른 것, 없으면 전부. */
  private List<Repo> buttonTargets() {
    List<Repo> targets = selectedRepos();
    return targets.isEmpty() ? repos : targets;
  }

  /**
   * SVN 저장소마다 svn update 를 작업 스레드에서 차례로 돌리고, 파일 보기를 새로 읽은 뒤 다시 비교한다.
   * 한 저장소가 실패해도 나머지는 받고, 실패한 저장소 이름과 오류를 상태 줄 · 알림에 적는다.
   * 같은 작업본에 update 가 겹쳐 돌면 잠금 오류가 나므로 끝날 때까지(실패 · 중단 포함) 단추를 꺼 둔다.
   */
  private void svnUpdate(String text, List<Repo> targets) {
    startPull();
    showStatus("");
    showGauge(SyncBundle.message("sync.svn.updating", text), 0, 0);
    ApplicationManager.getApplication().executeOnPooledThread(() -> {
      try {
        Map<File, String> failed = new LinkedHashMap<>();
        List<File> roots = new ArrayList<>();
        for (Repo repo : targets) {
          roots.add(repo.root());
          // 같은 작업본에 다른 svn update(파일 받기 · 두 번째 받기)가 겹치면 작업본 잠금 오류가 난다.
          String work;
          try {
            work = beginWork(repo.root());
          }
          catch (IOException running) {
            failed.put(repo.root(), messageOf(running));
            continue;
          }
          try {
            run(repo.root(), SVN_UPDATE_TIMEOUT_SEC, "svn", "update", SVN_NO_PROMPT, SVN_ACCEPT, SVN_POSTPONE);
          }
          catch (IOException ex) {
            LOG.warn("svn update 실패 [" + repo.root().getName() + "] " + ex.getMessage());
            failed.put(repo.root(), messageOf(ex));
          }
          catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return;
          }
          finally {
            endWork(work);
          }
        }
        boolean ok = failed.isEmpty();
        String message = ok ? SyncBundle.message("sync.svn.updated", text, targets.size())
                            : withFailures(SyncBundle.message("sync.svn.updated.partly", text, targets.size() - failed.size(), failed.size()), failed);
        // 일부만 받고 실패했어도 바뀐 파일이 있을 수 있어 받은 저장소는 모두 새로 읽는다.
        LocalFileSystem.getInstance().refreshIoFiles(roots, true, true, null);
        ApplicationManager.getApplication().invokeLater(() -> {
          showStatus(message);
          if (ok) balloon(project, false, text, message);
          else notifyFailures(failed);
          recompare(targets, true, true);
        }, ModalityState.nonModal(), project.getDisposed());
      }
      finally {
        SwingUtilities.invokeLater(this::endPull);
      }
    });
  }

  /**
   * SVN 충돌 문서를 서버 것으로 받는다: 확인을 받은 뒤 저장소마다 svn revert 로 내 변경 · 충돌 표시를 지우고 svn update --accept theirs-full 로 받는다.
   * revert 뒤 문서 보안 프로그램이 파일을 다시 암호화해도 update 가 서버 것을 고른다. 한 저장소가 실패해도 나머지는 받고, 끝나면 서버에 물어 다시 비교한다.
   */
  private void takeServerDocs(String text, List<Change> docs) {
    int answer = Messages.showYesNoDialog(project, SyncBundle.message("sync.take.server.confirm") + "\n\n" + pathList(docs),
                                          text, Messages.getWarningIcon());
    if (answer != Messages.YES) return;
    startPull();
    showStatus("");
    showGauge(SyncBundle.message("sync.take.server.running", text), 0, 0);
    ApplicationManager.getApplication().executeOnPooledThread(() -> {
      try {
        Map<File, String> failed = new LinkedHashMap<>();
        List<File> touched = new ArrayList<>();
        int done = 0;
        for (Map.Entry<Repo, List<Change>> entry : byRepo(docs).entrySet()) {
          File root = entry.getKey().root();
          String work;
          try {
            work = beginWork(root);
          }
          catch (IOException running) {
            failed.put(root, messageOf(running));
            continue;
          }
          try {
            List<String> paths = new ArrayList<>();
            for (Change c : entry.getValue()) paths.add(c.path());
            for (List<String> part : chunks(paths)) {
              List<String> revert = new ArrayList<>(List.of("revert", "--"));
              List<String> update = new ArrayList<>(List.of("update", SVN_NO_PROMPT, "--accept", "theirs-full", "--"));
              for (String path : part) {
                revert.add(svnPath(path));
                update.add(svnPath(path));
              }
              run(root, SVN_UPDATE_TIMEOUT_SEC, "svn", revert.toArray(String[]::new));
              run(root, SVN_UPDATE_TIMEOUT_SEC, "svn", update.toArray(String[]::new));
              done += part.size();
              for (String path : part) touched.add(new File(root, path));
            }
          }
          catch (IOException ex) {
            LOG.warn("서버 것으로 받기 실패 [" + root.getName() + "] " + ex.getMessage());
            failed.put(root, messageOf(ex));
          }
          catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return;
          }
          finally {
            endWork(work);
          }
        }
        String message = withFailures(SyncBundle.message("sync.take.server.done", done), failed);
        LocalFileSystem.getInstance().refreshIoFiles(touched, true, false, null);
        List<Repo> targets = new ArrayList<>(byRepo(docs).keySet());
        ApplicationManager.getApplication().invokeLater(() -> {
          showStatus(message);
          notifyFailures(failed);
          recompare(targets, true, true);
        }, ModalityState.nonModal(), project.getDisposed());
      }
      finally {
        SwingUtilities.invokeLater(this::endPull);
      }
    });
  }

  /** IDE 동작 하나를 context 로 부른다. 동작이 꺼져 있으면 아무 일도 없이 끝나므로 이유를 상태줄에 적는다. */
  private void runAction(String text, String actionId, DataContext context) {
    AnAction action = ActionManager.getInstance().getAction(actionId);
    if (action == null) {
      showStatus(SyncBundle.message("sync.action.missing", text, actionId));
      return;
    }
    AnActionEvent event = AnActionEvent.createFromAnAction(action, null, "KingGuraSynchronize", context);
    ActionUtil.updateAction(action, event);
    if (!event.getPresentation().isEnabled()) {
      showStatus(SyncBundle.message("sync.action.disabled", text));
      return;
    }
    ActionUtil.performActionDumbAwareWithCallbacks(action, event);
  }

  /** 파일 줄이면 그 종류, 묶음 줄이면 첫 자식 파일의 종류(묶음은 같은 종류 파일만 담는다). 저장소 줄은 null. */
  private static Kind kindOf(DefaultMutableTreeNode node) {
    Object value = node.getUserObject();
    if (value instanceof Group g) return g.kind();
    return value instanceof Change c ? c.kind() : null;
  }

  /** 진행 막대를 보인다. total 이 0 이면 끝을 모르는 움직임, 아니면 done/total 만큼 찬다. text 는 막대 옆 글. */
  private void showGauge(String text, int done, int total) {
    gauge.setProgress(done, total);
    gauge.setString(text);
    gauge.setVisible(true);
  }

  /** 위쪽 상태 글: 진행 · 오류 · 알림은 회색 글 한 조각. 빈 글이 아니면 진행 막대를 숨긴다(진행 막대는 showGauge 뒤 다음 상태 글까지만 보인다). */
  private void showStatus(String text) {
    if (!Objects.toString(text, "").isEmpty()) gauge.setVisible(false);
    summaryShown = false;
    status.clear();
    status.setToolTipText(null);
    status.append(Objects.toString(text, ""), SimpleTextAttributes.GRAYED_ATTRIBUTES);
  }

  /**
   * 위쪽 상태 글: 종류 색 숫자(↓ 들어올 · ↑ 나갈 · ⚠ 충돌, 0 은 뺀다) 뒤에 회색 tail. 풍선 도움말은 글로 쓴 요약.
   * tail 이 null 이면 마지막 원격 확인이 얼마 전인지(「원격 확인 3분 전」), STALE_MINUTES 가 지났으면 주황 「새로고침 필요」.
   * 원격 확인에 실패한 저장소가 있으면 끝에 빨간 「저장소 N개 원격 확인 실패」, 풍선 도움말에 오류 원문. 이때 「원격과 같습니다」 는 보이지 않는다.
   */
  private void showSummary(List<Change> list, String tail) {
    if (!"".equals(tail)) gauge.setVisible(false);
    Map<Kind, Integer> count = new EnumMap<>(Kind.class);
    for (Change c : list) count.merge(c.kind(), 1, Integer::sum);
    int assumed = count.getOrDefault(Kind.ASSUMED, 0);
    int secured = count.getOrDefault(Kind.SECURED, 0);
    String text = summary(list, !repoErrors.isEmpty());
    status.clear();
    if (list.size() == assumed + secured) {
      if (!text.isEmpty()) status.append(text, SimpleTextAttributes.GRAYED_ATTRIBUTES);
    }
    else {
      String lead = "";
      for (Map.Entry<Kind, String> mark : List.of(Map.entry(Kind.INCOMING, MARK_INCOMING), Map.entry(Kind.OUTGOING, MARK_OUTGOING),
                                                  Map.entry(Kind.BOTH, MARK_BOTH), Map.entry(Kind.UNRESOLVED, MARK_UNRESOLVED))) {
        int n = count.getOrDefault(mark.getKey(), 0);
        if (n == 0) continue;
        status.append(lead + mark.getValue() + n, new SimpleTextAttributes(SimpleTextAttributes.STYLE_PLAIN, colorOf(mark.getKey())));
        lead = " ";
      }
      if (secured > 0) status.append(SUMMARY_SEP + Kind.SECURED.label() + " " + secured, SimpleTextAttributes.GRAYED_ATTRIBUTES);
      if (assumed > 0) status.append(SUMMARY_SEP + Kind.ASSUMED.label() + " " + assumed, SimpleTextAttributes.GRAYED_ATTRIBUTES);
    }
    if (tail != null) {
      if (!tail.isEmpty()) status.append(statusSep() + tail, SimpleTextAttributes.GRAYED_ATTRIBUTES);
    }
    else if (lastCheck > 0) {
      long minutes = TimeUnit.MILLISECONDS.toMinutes(System.currentTimeMillis() - lastCheck);
      status.append(statusSep() + (minutes == 0 ? SyncBundle.message("sync.checked.now") : SyncBundle.message("sync.checked.ago", minutes)),
                    SimpleTextAttributes.GRAYED_ATTRIBUTES);
      if (minutes >= STALE_MINUTES || unlisted) {
        status.append(SUMMARY_SEP + SyncBundle.message("sync.checked.stale"),
                      new SimpleTextAttributes(SimpleTextAttributes.STYLE_PLAIN, ReverseMergeAction.MINE_COLOR));
      }
    }
    String tip = text;
    if (!repoErrors.isEmpty()) {
      status.append(statusSep() + SyncBundle.message("sync.remote.failed", repoErrors.size()), SimpleTextAttributes.ERROR_ATTRIBUTES);
      tip += (tip.isEmpty() ? "" : "\n\n") + String.join("\n", repoErrors.values());
    }
    status.setToolTipText(tip);
    summaryTail = tail;
    summaryShown = true;
  }

  private String statusSep() {
    return status.getFragmentCount() == 0 ? "" : SUMMARY_SEP;
  }

  /** 위쪽 저장소 글: Git 저장소 하나면 브랜치 아이콘 · 굵은 브랜치 · 회색 「↔ upstream」, 그 밖에는 글 한 조각. */
  private void showTitle(List<Repo> list) {
    title.clear();
    title.setIcon(null);
    title.setCursor(null);
    if (list.size() == 1 && list.get(0).vcs() == Vcs.GIT) {
      Repo repo = list.get(0);
      title.setIcon(AllIcons.Vcs.Branch);
      title.append(repo.root().getName() + "  ", SimpleTextAttributes.REGULAR_BOLD_ATTRIBUTES);
      title.append(repo.branch(), SimpleTextAttributes.REGULAR_ATTRIBUTES);
      title.append(" ↔ " + repo.upstreamLabel(), SimpleTextAttributes.GRAYED_ATTRIBUTES);
      appendReverseNote(title, repo, null);
      title.setCursor(Cursor.getPredefinedCursor(reverseNotes.containsKey(repo.root()) ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
      return;
    }
    title.append(list.size() == 1 ? list.get(0).toString() : SyncBundle.message("sync.repo.count", list.size()));
  }

  /**
   * 종류별 글자색. 풀지 않은 충돌 · 들어올 · 나갈은 IDE 파일 상태 색(테마를 따름), 둘 다 고침은 「주의」 주황(받기 전 경고라 충돌 빨강과 가른다).
   * 모른 척 중 · 저장소 줄은 기본 글자색(null).
   */
  private static Color colorOf(Kind kind) {
    if (kind == null) return null;
    return switch (kind) {
      case UNRESOLVED -> FileStatus.MERGED_WITH_CONFLICTS.getColor();
      case BOTH -> ReverseMergeAction.MINE_COLOR;
      case INCOMING -> FileStatus.MODIFIED.getColor();
      case OUTGOING -> FileStatus.MERGE.getColor();
      case SECURED, ASSUMED -> null;
    };
  }

  /** 트리에서 고른 모든 줄이 속한 저장소(겹치지 않게, 고른 순서). */
  private List<Repo> selectedRepos() {
    Set<Repo> result = new LinkedHashSet<>();
    TreePath[] paths = tree.getSelectionPaths();
    if (paths == null) return new ArrayList<>(result);
    for (TreePath path : paths) {
      Repo repo = repoOf(path);
      if (repo != null) result.add(repo);
    }
    return new ArrayList<>(result);
  }

  /** 트리에서 고른 줄(저장소 줄 · 묶음 줄 · 파일 줄)이 속한 저장소. 고른 줄이 없거나 저장소를 알 수 없는 줄이면 null. */
  private Repo selectedRepo() {
    TreePath path = tree.getSelectionPath();
    return path == null ? null : repoOf(path);
  }

  /** 줄 하나가 속한 저장소. 저장소 줄 · 그 아래 묶음 줄 · 파일 줄이면 그 저장소, 아니면 null. */
  private static Repo repoOf(TreePath path) {
    for (Object part : path.getPath()) {
      Object value = ((DefaultMutableTreeNode) part).getUserObject();
      if (value instanceof Repo r) return r;
      if (value instanceof Change c) return c.repo();
    }
    return null;
  }

  /**
   * 프로젝트에 등록된 VCS 루트(Git · SVN). 하나도 없으면 프로젝트 폴더를 unmappedVcs 가 고른 종류로 본다(등록 전 프로젝트도 쓸 수 있게).
   * 프로젝트 폴더와 그 위에 .git · .svn 이 없으면(워크스페이스 폴더) 넣지 않는다. 저장소가 아니라 비교가 실패한다.
   */
  private List<Map.Entry<File, Vcs>> vcsRoots() {
    List<Map.Entry<File, Vcs>> result = new ArrayList<>();
    for (VcsRoot root : ProjectLevelVcsManager.getInstance(project).getAllVcsRoots()) {
      if (root.getVcs() == null) continue;
      String name = root.getVcs().getName();
      File dir = new File(root.getPath().getPath());
      if (VCS_NAME_GIT.equals(name)) result.add(Map.entry(dir, Vcs.GIT));
      else if (VCS_NAME_SVN.equals(name)) result.add(Map.entry(dir, Vcs.SVN));
    }
    if (result.isEmpty() && project.getBasePath() != null) {
      File base = new File(project.getBasePath());
      if (underVcs(base)) result.add(Map.entry(base, unmappedVcs(base)));
    }
    return result;
  }

  /** dir 이나 그 위 폴더에 .svn 폴더 또는 .git 이 있으면 true(vcsDirsAbove). */
  static boolean underVcs(File dir) {
    return !vcsDirsAbove(dir.toPath()).isEmpty();
  }

  /**
   * VCS 루트가 등록되지 않은 폴더의 종류. dir 부터 위로 올라가며 가장 가까운 .svn 또는 .git 을 따른다(같은 폴더에 둘 다 있으면 SVN).
   * SVN 1.7 부터는 작업본 맨 위에만 .svn 이 있어 프로젝트 폴더가 작업본 안쪽이면 위에서 찾아야 한다. 둘 다 없으면 Git.
   */
  static Vcs unmappedVcs(File dir) {
    List<Path> found = vcsDirsAbove(dir.toPath());
    return !found.isEmpty() && Files.isDirectory(found.get(0).resolve(SVN_DIR)) ? Vcs.SVN : Vcs.GIT;
  }

  /**
   * dir 부터 위로 올라가며 .git(폴더 · worktree 의 파일) 또는 .svn 폴더가 있는 폴더들, 가까운 것부터. 저장소 찾기는 모두 이것을 쓴다.
   * 사용자 폴더 · 그 위 · 드라이브 맨 위는 보지 않는다(aboveWorkspaces). 거기 우연히 있는 .git · .svn 을 저장소로 보면
   * 그 아래 모든 폴더가 저장소 안으로 보여 워크스페이스 자동 연결 · 동기화 창 · Git Log 가 엉뚱하게 동작한다.
   */
  static List<Path> vcsDirsAbove(Path dir) {
    List<Path> found = new ArrayList<>();
    for (Path d = dir.toAbsolutePath(); d != null && !aboveWorkspaces(d); d = d.getParent()) {
      if (Files.exists(d.resolve(GIT_DIR)) || Files.isDirectory(d.resolve(SVN_DIR))) found.add(d);
    }
    return found;
  }

  /** 사용자 폴더이거나 그 위, 또는 드라이브 맨 위면 true. 여기 우연히 있는 .git · .svn 은 저장소로 보지 않는다. */
  static boolean aboveWorkspaces(Path dir) {
    return dir.getParent() == null || Path.of(System.getProperty("user.home")).startsWith(dir);
  }

  /**
   * 비교 결과를 다시 만든다. git · svn 은 백그라운드에서 돈다.
   * 마지막으로 받아 둔 원격 상태로 바로 비교해 보여 주고, 원격을 받아 와(fetch · svn status -u) 한 번 더 비교한다.
   * 원격 확인은 저장소 정보를 읽자마자 따로 출발시켜 지금 상태 비교와 동시에 돈다(다른 저장소의 지금 상태 비교를 기다리지 않는다).
   * 원격 작업은 네트워크에 따라 오래 걸릴 수 있어 그동안 목록을 비워 두지 않는다.
   * 저장소 하나가 실패해도(원격 추적 브랜치 없음 · 서버 연결 불가) 나머지는 계속 비교하고 오류는 상태 줄에 모아 보인다.
   */
  void refresh() {
    refresh(false);
  }

  /**
   * refresh 와 같고, auto 면 자동 원격 확인(설정의 간격)이다. 자동 확인은 지난번에도 실패한 저장소의 알림 풍선을 다시 띄우지 않는다
   * (VPN 이 끊긴 동안 간격마다 저장소 수만큼 풍선이 쌓이지 않게). 저장소 줄의 빨간 표시 · 위쪽 줄 오류는 그대로 보인다.
   */
  private void refresh(boolean auto) {
    // 새로고침 · 받기가 도는 동안 또 부르면(프로젝트 트리에서 창 열기 등) 끝난 뒤 한 번 한다. 같은 저장소 fetch 가 겹치지 않게 한다.
    // 작업본을 바꾸는 중인 저장소가 있으면(Merge Branches · 체크아웃 등) 끝난 뒤 한다(recomparePending). 도중에 읽으면 파일이 잠깐 보였다 사라진다.
    boolean changingNow = !busy && pulling == 0 && anyChanging();
    if (busy || pulling > 0 || changingNow) {
      refreshAgainAuto = refreshAgain ? refreshAgainAuto && auto : auto;
      refreshAgain = true;
      if (changingNow) {
        showStatus(SyncBundle.message("sync.wait.work"));
        debounce.restart();
      }
      return;
    }
    List<Map.Entry<File, Vcs>> roots = vcsRoots();
    if (roots.isEmpty()) {
      // 워크스페이스 폴더는 VCS 매핑이 잡히기 전이거나 받은 저장소가 없으면 루트가 비어 있다. 오류가 아니라 저장소 0개로 보인다.
      showStatus(project.getBasePath() == null ? SyncBundle.message("sync.no.project") : SyncBundle.message("sync.repo.count", 0));
      return;
    }
    busy = true;
    // 새로고침 동안 받으면 받기 뒤 다시 비교가 새로고침 결과를 버린다. 끝나면 endBusy 가 다시 켠다.
    setPullEnabled(false);
    tree.setPaintBusy(true);
    String progress = SyncBundle.message("sync.comparing");
    showStatus("");
    showGauge(progress, 0, 0);
    int seq = ++compareSeq;
    Map<File, Vcs> vcsOf = new HashMap<>();
    for (Map.Entry<File, Vcs> entry : roots) vcsOf.put(entry.getKey(), entry.getValue());
    List<Repo> reposBefore = repos;
    List<Change> changesBefore = changes;
    long refreshStarted = System.currentTimeMillis();
    inBackground(progress, true, () -> {
      // 저장소별 실패(저장소 정보 읽기 · 원격 확인). 끝나면 저장소마다 알림 풍선 하나, 실패한 저장소 줄은 빨간 표시.
      Map<File, String> failures = Collections.synchronizedMap(new LinkedHashMap<>());
      boolean interrupted = false;
      List<Repo> found = new ArrayList<>();
      List<Change> result = new ArrayList<>();
      List<Scanned> scannedAll = new ArrayList<>();
      List<Future<List<Change>>> remotes = Collections.synchronizedList(new ArrayList<>());
      try {
        for (Scanned scanned : inParallel(roots, entry -> {
          REPO_SLOTS.acquire();
          // 처음 비교의 작업본 상태(status · ls-files)를 받아 온 뒤 비교가 다시 쓴다. 비교가 실패하면 null 로 채워 받아 온 뒤 비교가 기다리지 않게 한다.
          CompletableFuture<LocalOut> local = new CompletableFuture<>();
          Repo repo = null;
          Future<List<Change>> remote = null;
          try {
            repo = entry.getValue() == Vcs.GIT ? gitRepoQuick(entry.getKey()) : svnRepo(entry.getKey());
            Repo read = repo;
            // 원격 비교가 실패하면 그 예외가 await 로 와야 한다(inParallel 과 같은 까닭으로 AppExecutorUtil).
            remote = AppExecutorUtil.getAppExecutorService().submit(() -> remoteCompare(read, failures, local));
            remotes.add(remote);
            return new Scanned(repo, repo.vcs() == Vcs.GIT ? compare(repo, true, local) : compareSvn(repo, false), remote);
          }
          catch (IOException e) {
            LOG.warn("리포지토리 읽기 실패 [" + entry.getKey().getName() + "] " + e.getMessage());
            // 실패해도 목록에서 빼지 않고 지난 결과를 둔다. 원격 확인이 이미 출발했으면 처음부터 다시 비교하므로(localOf 가 null) 성공 · 실패는 그 결과를 따른다.
            if (remote == null) failures.put(entry.getKey(), messageOf(e));
            Repo kept = repo != null ? repo : lastKnown(reposBefore, entry.getKey(), entry.getValue());
            return new Scanned(kept, changesBefore.stream().filter(c -> c.repo().root().equals(kept.root())).toList(), remote);
          }
          finally {
            local.complete(null);
            REPO_SLOTS.release();
          }
        })) {
          // 매핑이 저장소 안쪽 폴더를 가리키거나(지우고 다시 받은 뒤 남은 매핑 등) 정션 · 링크로 연 경로면 맨 위 저장소가 한 번 더 온다. 한 줄만 둔다.
          if (found.stream().anyMatch(r -> sameDir(r.root(), scanned.repo().root()))) {
            LOG.info("같은 리포지토리를 가리키는 VCS 매핑이 둘 이상입니다: " + scanned.repo().root());
            continue;
          }
          scannedAll.add(scanned);
          found.add(scanned.repo());
          result.addAll(scanned.changes());
        }
        repos = List.copyOf(found);
        List<Change> local = List.copyOf(result);
        SwingUtilities.invokeLater(() -> {
          if (project.isDisposed()) return;
          showTitle(found);
          if (seq != compareSeq) return;
          changes = local;
          rebuildTree();
          showSummary(local, "");
          showGauge(SyncBundle.message("sync.fetching.gauge", 0, scannedAll.size()), 0, scannedAll.size());
        });
        List<Change> fetched = new ArrayList<>();
        int total = scannedAll.size();
        int done = 0;
        for (Scanned scanned : scannedAll) {
          try {
            fetched.addAll(scanned.remote() == null ? scanned.changes() : await(scanned.remote()));
          }
          catch (IOException e) {
            // 한 저장소의 원격 비교 실패는 그 저장소 실패로 적고 처음 비교 결과를 둔다. 다른 저장소의 결과는 그대로 쓴다.
            LOG.warn("원격 비교 실패 [" + scanned.repo().root().getName() + "] " + e.getMessage());
            failures.putIfAbsent(scanned.repo().root(), messageOf(e));
            fetched.addAll(scanned.changes());
          }
          int finished = ++done;
          SwingUtilities.invokeLater(() -> { if (busy) showGauge(SyncBundle.message("sync.fetching.gauge", finished, total), finished, total); });
        }
        result = fetched;
      }
      catch (IOException e) {
        failures.put(new File(project.getBasePath() == null ? "" : project.getBasePath()), messageOf(e));
      }
      catch (RuntimeException e) {
        // 예상 못 한 오류도 새로고침을 끝낸다. 여기서 빠져나가면 busy 가 풀리지 않아 다시 새로고침할 수 없다.
        LOG.warn("새로고침 실패", e);
        failures.put(new File(project.getBasePath() == null ? "" : project.getBasePath()), String.valueOf(e));
      }
      catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        interrupted = true;
        // 새로고침 자체가 중단돼도(상태 표시줄 ✕) 이미 돌고 있는 원격 확인(fetch)은 죽이지 않고 결과만 버린다.
        // 도중에 죽인 git fetch 는 .lock 파일을 남겨 다음 fetch · IntelliJ 커밋을 막을 수 있다.
        for (Future<List<Change>> remote : remotes) remote.cancel(false);
      }
      List<Change> finalResult = result;
      boolean stopped = interrupted;
      Map<File, String> failed = new LinkedHashMap<>(failures);
      if (TIME_LOG.isDebugEnabled()) {
        TIME_LOG.debug("새로고침 전체 " + (System.currentTimeMillis() - refreshStarted) + " ms, 리포지토리 " + roots.size() + "개");
      }
      SwingUtilities.invokeLater(() -> {
        if (project.isDisposed()) return;
        endBusy();
        showTitle(repos);
        if (stopped) {
          showStatus(SyncBundle.message("sync.interrupted"));
          return;
        }
        Set<File> failedBefore = new HashSet<>(repoErrors.keySet());
        repoErrors.clear();
        repoErrors.putAll(failed);
        lastCheck = System.currentTimeMillis();
        unlisted = false;
        // 그사이 다시 비교(recompare)가 시작됐으면 목록 · 위쪽 숫자는 그쪽 결과를 따르고, 원격 확인 오류는 그대로 알린다.
        Map<File, String> notify = new LinkedHashMap<>();
        for (Map.Entry<File, String> failure : failed.entrySet()) {
          if (!auto || !failedBefore.contains(failure.getKey())) notify.put(failure.getKey(), failure.getValue());
        }
        notifyRepoErrors(notify, vcsOf);
        if (seq != compareSeq) {
          showSummary(changes, null);
          rebuildTree();
          return;
        }
        showSummary(finalResult, null);
        changes = finalResult;
        rebuildTree();
      });
    });
  }

  /** 정보를 읽지 못한 저장소의 줄: 지난 목록(before)의 것, 처음이면 브랜치 · 리비전을 비운 것. */
  static Repo lastKnown(List<Repo> before, File root, Vcs vcs) {
    for (Repo repo : before) {
      if (repo.root().equals(root)) return repo;
    }
    return vcs == Vcs.GIT ? new Repo(root, vcs, "", null) : new Repo(root, vcs, null, "");
  }

  /**
   * 트리에서 고른 저장소 하나만 원격을 받아 와(fetch · svn status -u) 다시 비교하고, 목록에서 그 저장소 줄만 바꾼다.
   * 저장소가 하나뿐이면 고르지 않아도 그 저장소를 쓴다. 실패하면 그 저장소의 이전 목록을 그대로 두고 오류를 상태 줄에 보인다.
   */
  private void refreshSelected() {
    Repo selected = selectedRepo();
    if (selected == null && repos.size() == 1) selected = repos.get(0);
    if (selected == null) {
      showStatus(SyncBundle.message("sync.select.repo"));
      return;
    }
    refreshRepo(selected.root(), selected.vcs());
  }

  /** file 이 속한 VCS 루트 하나만 비교한다(프로젝트 트리 우클릭으로 창을 열 때). 가장 안쪽 루트를 고르고, 없으면 전체를 비교한다. */
  void refreshFor(VirtualFile file) {
    File target = new File(file.getPath());
    Map.Entry<File, Vcs> best = null;
    for (Map.Entry<File, Vcs> entry : vcsRoots()) {
      if (FileUtil.isAncestor(entry.getKey(), target, false)
          && (best == null || entry.getKey().getPath().length() > best.getKey().getPath().length())) {
        best = entry;
      }
    }
    if (best == null) refresh();
    else refreshRepo(best.getKey(), best.getValue());
  }

  /**
   * 저장소 하나만 원격을 받아 와 다시 비교하고 목록에서 그 저장소 것만 바꾼다. 목록에 없던 저장소면 더한다.
   * 새로고침이 도는 중이면 끝난 뒤 차례로 한다(endBusy). ✕ 로 취소해도 돌던 fetch 는 끝까지 둔다.
   */
  private void refreshRepo(File root, Vcs vcs) {
    refreshRepo(root, vcs, true);
  }

  /** refreshRepo 와 같고, fetch 가 거짓이면 서버에 묻지 않는다(Git 은 받아 둔 원격 추적 브랜치, SVN 은 마지막 서버 확인 결과로 비교). */
  private void refreshRepo(File root, Vcs vcs, boolean fetch) {
    // 작업본을 바꾸는 중인 저장소는 끝난 뒤 한다(recomparePending 이 기다린 것을 꺼낸다).
    boolean changingNow = !busy && pulling == 0 && changing(root);
    if (busy || pulling > 0 || changingNow) {
      // 같은 저장소가 이미 기다리면 한 번만 하고, 둘 중 하나라도 서버에 물어야 하면 묻는다.
      Queued before = queuedRepos.get(root);
      queuedRepos.put(root, new Queued(vcs, fetch || (before != null && before.fetch())));
      if (changingNow) {
        showStatus(SyncBundle.message("sync.wait.work"));
        debounce.restart();
      }
      return;
    }
    String name = root.getName();
    busy = true;
    // 이 저장소의 앞서 시작한 다시 비교가 늦게 끝나도 이 새로고침 결과를 덮지 않게 한다.
    rootSeqs.merge(root, 1, Integer::sum);
    // 새로고침 동안 받으면 받기 뒤 다시 비교가 새로고침 결과를 버린다. 끝나면 endBusy 가 다시 켠다.
    setPullEnabled(false);
    tree.setPaintBusy(true);
    String progress = SyncBundle.message(fetch ? "sync.repo.fetching" : "sync.comparing", name);
    showStatus("");
    showGauge(progress, 0, 0);
    inBackground(progress, false, () -> {
      Repo updated = null;
      List<Change> fresh = List.of();
      String error = null;
      try {
        // 브랜치를 바꿨을 수 있어 저장소 정보부터 다시 읽는다.
        updated = vcs == Vcs.GIT ? gitRepo(root) : svnRepo(root);
        if (updated.vcs() == Vcs.GIT) {
          if (fetch) updated = withUpstream(updated);
          if (fetch && updated.upstream() != null) updated = fetch(updated);
          // 바로 앞 fetch 가 기본 refspec 이면 기준 브랜치도 받았으므로 또 받지 않는다(서버에 닿는 git 하나를 아낀다).
          updateReverseNote(updated, fetch, fetch && updated.upstream() != null);
          fresh = compare(updated);
        }
        else {
          fresh = fetch ? compareSvnRemote(updated) : compareSvnLocal(updated);
        }
      }
      catch (IOException e) {
        LOG.warn("리포지토리 새로고침 실패 [" + name + "] " + e.getMessage());
        error = messageOf(e);
      }
      catch (RuntimeException e) {
        // 예상 못 한 오류도 그 저장소 실패로 보이고 busy 를 푼다. 빠져나가면 다시 새로고침할 수 없다.
        LOG.warn("리포지토리 새로고침 실패 " + root, e);
        error = String.valueOf(e);
      }
      catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        error = SyncBundle.message("sync.interrupted");
      }
      Repo finalRepo = updated;
      List<Change> finalFresh = fresh;
      String finalError = error;
      boolean stopped = Thread.currentThread().isInterrupted();
      SwingUtilities.invokeLater(() -> {
        if (project.isDisposed()) return;
        endBusy();
        if (stopped) {
          showStatus(name + ": " + finalError);
          return;
        }
        if (finalError != null) {
          repoErrors.put(root, finalError);
          Repo row = lastKnown(repos, root, vcs);
          if (!repos.contains(row)) {
            List<Repo> withFailed = new ArrayList<>(repos);
            withFailed.add(row);
            repos = List.copyOf(withFailed);
            showTitle(repos);
          }
          rebuildTree();
          showStatus(name + ": " + finalError);
          notifyRepoError(root, vcs, finalError);
          return;
        }
        repoErrors.remove(root);
        List<Repo> nextRepos = new ArrayList<>();
        boolean known = false;
        for (Repo r : repos) {
          boolean same = r.root().equals(finalRepo.root());
          known |= same;
          nextRepos.add(same ? finalRepo : r);
        }
        if (!known) nextRepos.add(finalRepo);
        repos = List.copyOf(nextRepos);
        List<Change> next = new ArrayList<>();
        for (Change c : changes) {
          if (!c.repo().root().equals(finalRepo.root())) next.add(c);
        }
        next.addAll(finalFresh);
        changes = next;
        showTitle(repos);
        rebuildTree();
        showSummary(next, fetch ? SyncBundle.message("sync.repo.checked.tail", name) : summaryTail);
      });
    });
  }

  /**
   * 저장소 하나의 원격 확인 실패 알림 풍선: 첫 줄만 보이고 「다시 시도」(그 저장소만 새로고침) · 「자세히」(오류 원문 창).
   * vcs 를 모르면(목록 밖 폴더) 다시 시도 없이 보인다.
   */
  private void notifyRepoError(File root, Vcs vcs, String error) {
    String first = reason(error);
    List<AnAction> actions = new ArrayList<>();
    if (vcs != null) actions.add(NotificationAction.createSimpleExpiring(SyncBundle.message("sync.notify.retry"), () -> refreshRepo(root, vcs)));
    actions.add(NotificationAction.createSimple(SyncBundle.message("sync.notify.details"),
                                                () -> Messages.showErrorDialog(project, error, SyncBundle.message("sync.notify.failed.title", root.getName()))));
    balloon(project, true, SyncBundle.message("sync.notify.failed.title", root.getName()), first, actions.toArray(AnAction.EMPTY_ARRAY));
  }

  /**
   * 새로고침의 원격 확인 실패 알림. 하나면 notifyRepoError, 여럿이면(인터넷 · VPN 끊김 등) 풍선 하나에 저장소 이름과 오류 첫 줄을 모으고
   * 「다시 시도」(실패한 저장소를 차례로 새로고침) · 「자세히」(오류 원문 창).
   */
  private void notifyRepoErrors(Map<File, String> failed, Map<File, Vcs> vcsOf) {
    if (failed.isEmpty()) return;
    if (failed.size() == 1) {
      Map.Entry<File, String> only = failed.entrySet().iterator().next();
      notifyRepoError(only.getKey(), vcsOf.get(only.getKey()), only.getValue());
      return;
    }
    List<String> firsts = new ArrayList<>();
    List<String> details = new ArrayList<>();
    for (Map.Entry<File, String> failure : failed.entrySet()) {
      String name = failure.getKey().getName();
      firsts.add(name + ": " + reason(failure.getValue()));
      details.add(name + "\n" + failure.getValue());
    }
    String title = SyncBundle.message("sync.remote.failed", failed.size());
    String all = String.join("\n\n", details);
    List<AnAction> actions = new ArrayList<>();
    // 저장소마다 다시 하면 또 실패할 때 풍선이 저장소 수만큼 뜬다. 전체 새로고침은 실패를 이 풍선 하나로 모은다(도는 중이면 끝난 뒤 한다).
    actions.add(NotificationAction.createSimpleExpiring(SyncBundle.message("sync.notify.retry"), this::refresh));
    actions.add(NotificationAction.createSimple(SyncBundle.message("sync.notify.details"), () -> Messages.showErrorDialog(project, all, title)));
    balloon(project, true, title, String.join("\n", firsts), actions.toArray(AnAction.EMPTY_ARRAY));
  }

  /** 새로고침이 끝났다. 도는 동안 매핑이 바뀌었으면 이제 한 번 새로고침한다. EDT 에서 부른다. */
  private void endBusy() {
    if (project.isDisposed()) return;
    busy = false;
    if (pulling == 0) setPullEnabled(true);
    tree.setPaintBusy(false);
    gauge.setVisible(false);
    if (!pendingRoots.isEmpty() || !pendingPaths.isEmpty() || !switchedRoots.isEmpty()) debounce.restart();
    if (refreshAgain) {
      // 전체 새로고침이 저장소마다 정보를 다시 읽으므로 기다리던 저장소 하나 새로고침은 따로 하지 않는다.
      refreshAgain = false;
      queuedRepos.clear();
      refresh(refreshAgainAuto);
      return;
    }
    if (remapAgain) {
      remapAgain = false;
      // 끝난 새로고침이 목록을 바꾼 뒤에 맞춘다.
      SwingUtilities.invokeLater(this::mappingChanged);
    }
    Iterator<Map.Entry<File, Queued>> next = queuedRepos.entrySet().iterator();
    if (next.hasNext()) {
      Map.Entry<File, Queued> queued = next.next();
      next.remove();
      // 끝난 새로고침이 목록 · 상태 글을 다 그린 뒤에 시작한다.
      SwingUtilities.invokeLater(() -> refreshRepo(queued.getKey(), queued.getValue().vcs(), queued.getValue().fetch()));
    }
  }

  /**
   * VCS 매핑이 바뀌었을 때 서버에 묻지 않고 목록만 맞춘다. 조회한 저장소가 없으면 아무것도 하지 않는다.
   * 매핑에서 빠진 저장소(닫은 저장소 등)의 줄 · 오류 표시를 지우고, 목록에 없는 저장소가 매핑에 생겼으면 위쪽 줄에 「새로고침 필요」를 붙인다.
   */
  private void mappingChanged() {
    if (busy) {
      remapAgain = true;
      return;
    }
    if (repos.isEmpty()) return;
    Set<File> mapped = new HashSet<>();
    for (Map.Entry<File, Vcs> entry : vcsRoots()) mapped.add(entry.getKey());
    Set<File> listed = new HashSet<>();
    List<Repo> kept = new ArrayList<>();
    for (Repo repo : repos) {
      listed.add(repo.root());
      if (mapped.contains(repo.root())) kept.add(repo);
      else repoErrors.remove(repo.root());
    }
    List<Change> next = new ArrayList<>();
    for (Change c : changes) {
      if (mapped.contains(c.repo().root())) next.add(c);
    }
    unlisted = !listed.containsAll(mapped);
    repos = List.copyOf(kept);
    changes = List.copyOf(next);
    showTitle(repos);
    rebuildTree();
    showSummary(changes, null);
  }

  /** 목록이 비었을 때 가운데 글. 조회한 저장소가 없으면 「아직 조회하지 않았습니다 · 조회」, 있으면 「원격과 같습니다 · 다시 비교」. 링크는 전체 조회. */
  private void updateEmptyText() {
    boolean queried = !repos.isEmpty();
    tree.getEmptyText().setText(SyncBundle.message(queried ? "sync.empty" : "sync.not.queried"))
      .appendSecondaryText(SyncBundle.message(queried ? "sync.empty.link" : "sync.query.link"), SimpleTextAttributes.LINK_PLAIN_ATTRIBUTES,
                           e -> { if (!busy) refresh(); });
  }

  /** 원격을 받아 와 다시 비교한다. 원격 실패는 failures 에 저장소별로 적고 지금 상태 비교 결과를 돌려준다. */
  private List<Change> remoteCompare(Repo scanned, Map<File, String> failures, CompletableFuture<LocalOut> local) throws IOException, InterruptedException {
    Repo repo = scanned;
    try {
      if (repo.vcs() == Vcs.GIT) {
        repo = withUpstream(repo);
        // 추적 브랜치가 없으면 받아 와도 비교할 원격이 없다(원격이 아예 없는 저장소는 fetch 가 실패한다).
        if (repo.upstream() != null) repo = fetch(repo);
        else fetchGone(repo);
        // 방금 fetch 가 그 원격의 브랜치를 다 받았으면(fetchedAll) 역머지 안내는 기준 브랜치를 다시 받지 않는다.
        updateReverseNote(repo, true, repo.upstream() != null);
        return compareFetched(repo, localOf(local));
      }
      return compareSvnRemote(repo);
    }
    catch (IOException e) {
      LOG.warn("원격 확인 실패 [" + repo.root().getName() + "] " + e.getMessage());
      failures.put(repo.root(), messageOf(e));
      if (repo.vcs() == Vcs.GIT) {
        try {
          return compareFetched(repo, localOf(local));
        }
        catch (IOException again) {
          // 받아 둔 원격 추적 브랜치로도 비교하지 못하면(@{u} 실패 등) 원격 없이 작업본 변경만 보인다.
          LOG.warn("받아 둔 원격과 비교 실패 [" + repo.root().getName() + "] " + again.getMessage());
          return compareFetched(new Repo(repo.root(), repo.vcs(), repo.branch(), null), localOf(local));
        }
      }
      svnIncoming.remove(repo.root());
      return compareSvn(repo, false);
    }
  }

  /**
   * git fetch. 도는 동안 그 루트를 fetching 에 두어 fetch 가 낸 저장소 알림으로 다시 비교하지 않게 한다.
   * 그 저장소에 다른 fetch · pull 이 돌고 있으면 끝나기를 기다린다(같은 참조를 동시에 바꾸면 cannot lock ref 로 실패한다).
   * 비교에 쓸 저장소 정보를 돌려준다. 다시 받아도 추적 브랜치 사본이 없으면(서버에서 지운 브랜치) upstream 을 비워 @{u} 없이 비교하게 한다.
   */
  private Repo fetch(Repo repo) throws IOException, InterruptedException {
    File root = repo.root();
    lockFetch(root);
    try {
      try {
        // --prune: 서버에서 지운 브랜치의 원격 추적 참조를 지운다. 남으면 Merge Branches 목록에 보이고, 윈도우에서 대소문자만 다른 새 브랜치 폴더를 막는다.
        GitRemoteAuth.run(root, GIT_LONG_TIMEOUT_SEC, false, "fetch", "--quiet", "--prune");
      }
      catch (IOException e) {
        // 참조를 잠그지 못한 오류(다시 해도 안 된 것)는 대개 대소문자만 다른 서버 브랜치 때문이다.
        if (refRace(messageOf(e)) == null && !messageOf(e).contains(LOCK_REF_ERROR)) throw e;
        LOG.warn("원격 받기 실패, 대소문자만 다른 서버 브랜치를 확인 [" + root.getName() + "] " + e.getMessage());
        // 막을 것이 없거나 막지 못하면(git 2.29 미만) 추적 브랜치만 받는다. 그것도 안 되면 원래 오류를 낸다.
        // 남은 잠금 파일(.lock)이 막은 것이면 추적 브랜치만 받아 넘기지 않는다(다른 원격 브랜치가 말없이 옛것으로 남는다).
        if (!blockCaseClashes(repo) && (messageOf(e).contains(STALE_LOCK_ERROR) || !fetchTracked(repo))) throw e;
      }
      if (!fetchesAll(root, repo.upstream())) fetchNarrow(repo);
      // 받은 뒤 추적 브랜치 사본이 없으면 --prune 이 대소문자만 다른 철자로 보고 지운 것이다(윈도우).
      if (!upstreamMissing(root, repo.upstream())) return repo;
      refetchUpstream(repo);
      return upstreamMissing(root, repo.upstream()) ? new Repo(root, repo.vcs(), repo.branch(), null) : repo;
    }
    finally {
      unlockFetch(root);
    }
  }

  /**
   * 추적 브랜치의 원격이 모든 브랜치를 받는 설정(git clone 기본)이면 true. .git/config 글을 바로 읽어 git 을 띄우지 않는다.
   * 읽지 못하거나 다른 모양이면 false 이고 부르는 쪽이 설정을 git 으로 읽어 가린다.
   */
  static boolean fetchesAll(File root, String upstream) {
    String remote = upstream.substring(0, Math.max(0, upstream.indexOf('/')));
    try {
      return Files.readString(new File(new File(root, GIT_DIR), "config").toPath(), StandardCharsets.UTF_8)
        .contains(ReverseMerge.HEADS + "*:" + REMOTES_PREFIX + remote + "/*");
    }
    catch (IOException e) {
      return false;
    }
  }

  /**
   * 일부 브랜치만 받는 저장소는 인자 없는 fetch 가 추적 브랜치를 받지 않아 옛 사본과 비교하게 된다. 그 브랜치만 따로 받는다.
   * 서버에서 지운 브랜치면(머지 뒤 지움) 기록만 남기고 받아 둔 사본을 둔다.
   */
  static void fetchNarrow(Repo repo) throws IOException, InterruptedException {
    File root = repo.root();
    Map<String, String> cfg = ReverseMerge.configs(root);
    String branch = trackedBranch(cfg, repo.branch());
    String remote = ReverseMerge.remoteOf(cfg, repo.branch());
    if (branch == null || remote.equals(".") || ReverseMerge.fetches(cfg, remote, branch)) return;
    try {
      ReverseMerge.fetchQuietly(root, remote, branch);
    }
    catch (IOException e) {
      if (!messageOf(e).contains(REMOTE_REF_GONE)) throw e;
      LOG.info("추적 브랜치가 서버에 없음 [" + root.getName() + "] " + remote + "/" + branch);
    }
  }

  /**
   * 추적 브랜치가 서버에서 지워진 저장소(goneUpstream)는 원격 전체를 받아 다른 원격 브랜치를 새로 둔다. 그 브랜치가 다시 생겨 받아 왔으면
   * 지운 목록에서 빼 다음 새로고침이 추적 브랜치와 비교하게 한다.
   */
  private void fetchGone(Repo repo) throws IOException, InterruptedException {
    String upstream = goneUpstream(repo);
    if (upstream == null) return;
    File root = repo.root();
    lockFetch(root);
    try {
      GitRemoteAuth.run(root, GIT_LONG_TIMEOUT_SEC, false, "fetch", "--quiet", "--prune");
      if (!upstreamMissing(root, upstream)) GONE_UPSTREAMS.remove(goneKey(root, upstream));
    }
    finally {
      unlockFetch(root);
    }
  }

  /** 추적 브랜치 하나만 받는다. 받았으면 true, 추적 브랜치 설정이 없거나 받지 못하면 로그만 남기고 false. */
  private static boolean fetchTracked(Repo repo) throws InterruptedException {
    File root = repo.root();
    try {
      Map<String, String> cfg = ReverseMerge.configs(root);
      String branch = trackedBranch(cfg, repo.branch());
      if (branch == null) return false;
      ReverseMerge.fetchQuietly(root, ReverseMerge.remoteOf(cfg, repo.branch()), branch);
      return true;
    }
    catch (IOException e) {
      LOG.warn("추적 브랜치만 받기 실패 [" + root.getName() + "] " + e.getMessage());
      return false;
    }
  }

  /**
   * 받아 둔 추적 브랜치(upstream, 원격/브랜치) 사본이 없으면 true. 로컬 브랜치를 추적하면(원격 「.」) 그 브랜치를 본다.
   * .git 이 파일인 저장소(worktree · 하위 모듈)는 참조를 읽지 못해 있는 것으로 본다.
   */
  private static boolean upstreamMissing(File root, String upstream) {
    return new File(root, ".git").isDirectory() && refHash(root, REMOTES_PREFIX + upstream) == null && refHash(root, ReverseMerge.HEADS + upstream) == null;
  }

  /**
   * git pull --ff-only --quiet 과 같은 받기. 서버에서 받는 것은 추적 브랜치 하나를 fetch(JGitRead 가 맡을 수 있어 git 의 libcurl 을 읽지 않는다)로,
   * 합치기는 git merge --ff-only 로 한다. merge 에 원격/브랜치 이름을 넘겨 reflog 가 「merge 원격/브랜치: Fast-forward」가 되게 한다(GitUndo.fromUpstream).
   * 떨어진 HEAD · 추적 브랜치 없음 · 로컬 원격 · 설정의 fetch refspec 이 그 브랜치를 refs/remotes/원격/브랜치 로 받지 않고 받아 둔 사본도 없는 저장소 ·
   * 하위 모듈이 있는 저장소는 git pull 그대로 한다.
   */
  static void pullFastForward(File root) throws IOException, InterruptedException {
    String branch;
    try {
      branch = git(root, "symbolic-ref", "--short", "-q", GIT_HEAD).trim();
    }
    catch (IOException detached) {
      branch = null;
    }
    Map<String, String> cfg = branch == null ? Map.of() : ReverseMerge.configs(root);
    String remote = cfg.get("branch." + branch + ".remote");
    String tracked = trackedBranch(cfg, branch);
    String upstream = remote + "/" + tracked;
    // 같은 이름의 태그 · 로컬 브랜치가 있으면 merge 가 그쪽을 먼저 읽는다(git 이름 풀기 차례).
    boolean shadowed = refHash(root, "refs/" + upstream) != null || refHash(root, "refs/tags/" + upstream) != null || refHash(root, ReverseMerge.HEADS + upstream) != null;
    if (remote == null || tracked == null || remote.equals(".") || shadowed || !ReverseMerge.fetches(cfg, remote, tracked) && refHash(root, REMOTES_PREFIX + upstream) == null || new File(root, ".gitmodules").exists()) {
      GitRemoteAuth.run(root, GIT_LONG_TIMEOUT_SEC, true, "pull", "--ff-only", "--quiet");
      return;
    }
    ReverseMerge.fetch(root, remote, tracked);
    git(root, GIT_LONG_TIMEOUT_SEC, "merge", "--ff-only", "--quiet", upstream);
  }

  /** ReverseMerge.blockCaseClashes 를 이 저장소의 원격 · 남길 브랜치(추적 브랜치 · 지금 브랜치 · 역머지 From 순)로 부른다. */
  private static boolean blockCaseClashes(Repo repo) throws IOException, InterruptedException {
    Map<String, String> cfg = ReverseMerge.configs(repo.root());
    String remote = ReverseMerge.remoteOf(cfg, repo.branch());
    return ReverseMerge.blockCaseClashes(repo.root(), cfg, remote, Arrays.asList(trackedBranch(cfg, repo.branch()), repo.branch(), cfg.get(ReverseMerge.CONFIG_FROM)));
  }

  /** branch.<branch>.merge 가 가리키는 서버 브랜치 이름(refs/heads/ 뺀 것). 설정이 없거나 브랜치가 아니면 null. */
  private static String trackedBranch(Map<String, String> cfg, String branch) {
    String merge = cfg.get("branch." + branch + ".merge");
    return merge != null && merge.startsWith(ReverseMerge.HEADS) ? merge.substring(ReverseMerge.HEADS.length()) : null;
  }

  /**
   * 추적 브랜치가 설정에는 있는데 받아 둔 사본이 없을 때: 대소문자만 다른 서버 브랜치를 막고 다시 받으며, 막을 것이 없으면 그 브랜치만 받는다.
   * 사본이 있으면 true. 서버에서 지운 브랜치 등으로 받지 못하면 로그만 남기고 false.
   */
  private static boolean refetchUpstream(Repo repo) throws InterruptedException {
    File root = repo.root();
    Map<String, String> cfg = ReverseMerge.configs(root);
    String branch = trackedBranch(cfg, repo.branch());
    if (branch == null) return false;
    String remote = ReverseMerge.remoteOf(cfg, repo.branch());
    LOG.warn("추적 브랜치 사본이 없음 [" + root.getName() + "] " + remote + "/" + branch);
    try {
      // 막고 다시 받아도 사본이 없으면(남길 브랜치를 막는 규칙 등) 그 브랜치만 받는다.
      if (!ReverseMerge.blockCaseClashes(root, cfg, remote, Arrays.asList(branch, repo.branch(), cfg.get(ReverseMerge.CONFIG_FROM)))
          || upstreamMissing(root, remote + "/" + branch)) {
        ReverseMerge.fetchQuietly(root, remote, branch);
      }
      return true;
    }
    catch (IOException e) {
      LOG.warn("추적 브랜치를 다시 받지 못함 [" + root.getName() + "] " + e.getMessage());
      // 서버에 그 브랜치가 없으면(머지 뒤 지움) 다음 새로고침부터 다시 받으려 하지 않는다(goneUpstream).
      if (messageOf(e).contains(REMOTE_REF_GONE)) GONE_UPSTREAMS.add(goneKey(root, remote + "/" + branch));
      return false;
    }
  }

  /** upstream 이 null 인데 추적 브랜치 설정이 있으면(받아 둔 사본이 지워짐) refetchUpstream 뒤 저장소 정보를 다시 읽는다. detached HEAD 는 그대로. */
  private static Repo withUpstream(Repo repo) throws IOException, InterruptedException {
    if (repo.upstream() != null || GIT_HEAD.equals(repo.branch()) || goneUpstream(repo) != null) return repo;
    return refetchUpstream(repo) ? gitRepo(repo.root()) : repo;
  }

  /**
   * 추적 브랜치가 서버에 없다고 알게 된 저장소면 그 원격/브랜치, 아니면 null. 이 저장소는 추적 브랜치를 다시 받으려 하지 않고(서버 브랜치 목록 읽기 ·
   * 실패하는 받기를 새로고침마다 하지 않게) remoteCompare 가 원격 전체를 받는다. 서버에 그 브랜치가 다시 생겨 받아 오면 목록에서 뺀다.
   */
  private static String goneUpstream(Repo repo) {
    if (GONE_UPSTREAMS.isEmpty()) return null;
    try {
      Map<String, String> cfg = ReverseMerge.configs(repo.root());
      String branch = trackedBranch(cfg, repo.branch());
      if (branch == null) return null;
      String upstream = ReverseMerge.remoteOf(cfg, repo.branch()) + "/" + branch;
      return GONE_UPSTREAMS.contains(goneKey(repo.root(), upstream)) ? upstream : null;
    }
    catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return null;
    }
  }

  private static String goneKey(File root, String upstream) {
    return root.getAbsolutePath() + "\n" + upstream;
  }

  /** root 를 fetching 에 넣는다. 이미 있으면(그 저장소에 fetch · pull 이 도는 중) 빠질 때까지 기다린다. 놓을 때는 unlockFetch. */
  private void lockFetch(File root) throws InterruptedException {
    while (!fetching.add(root)) Thread.sleep(CANCEL_POLL_MS);
  }

  /** lockFetch 를 놓는다. 그동안 저장소 알림이 왔으면 그 저장소를 다시 비교할 차례에 넣는다. */
  private void unlockFetch(File root) {
    fetching.remove(root);
    if (missedRoots.remove(root)) SwingUtilities.invokeLater(() -> { pendingRoots.add(root); debounce.restart(); });
  }

  /**
   * 역머지 기준 브랜치(Git 메뉴 Merge Branches 에서 고른 From)가 있으면 지금 브랜치와의 차이를 reverseNotes 에 남긴다:
   * From 보다 뒤진 커밋 수(역머지할 것)와, 내 브랜치에만 있고 From 에 아직 안 합쳐진 내 커밋 수(GitLab 머지 요청할 것).
   * fetch 면 그 브랜치만 먼저 받아 오고, 아니면 마지막으로 받아 둔 것으로 센다.
   * 실패해도(서버에서 지워짐 · 아직 받은 적 없음 등) 동기화 비교는 계속하고 안내만 지운다.
   */
  private void updateReverseNote(Repo repo, boolean fetch) throws InterruptedException {
    updateReverseNote(repo, fetch, false);
  }

  /**
   * updateReverseNote 와 같고, fetchedAll 이면 바로 앞에서 그 저장소를 인자 없이 fetch 한 것이다. 인자 없는 fetch 는 branch.<이름>.remote 원격의
   * remote.<원격>.fetch 대로 받으므로, 그것이 기본(+refs/heads/*:refs/remotes/<원격>/*)일 때만 기준 브랜치도 받은 것으로 보고 다시 받지 않는다.
   * 한 브랜치만 받게 좁힌 저장소(--single-branch 등)는 기준 브랜치를 따로 받는다.
   */
  private void updateReverseNote(Repo repo, boolean fetch, boolean fetchedAll) throws InterruptedException {
    File root = repo.root();
    // detached HEAD 는 합칠 브랜치가 없어 안내하지 않는다.
    if (GIT_HEAD.equals(repo.branch())) {
      reverseNotes.remove(root);
      noteCache.remove(root);
      return;
    }
    // fetching 은 우리 fetch 가 바꾼 원격 참조 알림을 거르는 표시다. 받지 않고 세기만 할 때 넣으면, 그동안 끝난 합치기 · 푸시의
    // 저장소 알림이 버려져 합치는 도중 읽은 목록(나갈 파일)이 새로고침까지 남는다.
    // 그 저장소에 다른 fetch · pull 이 돌고 있으면 끝나기를 기다린다.
    if (fetch) lockFetch(root);
    String from = null;
    try {
      // 안내가 기대는 것(설정 · 받아 둔 원격 브랜치 커밋 · 지금 커밋 · 고친 파일)을 동시에 읽는다. 지난번과 모두 같으면 센 결과도 같아 그대로 쓴다.
      // 설정은 git 한 번으로 다 읽는다(From · 원격 이름 · 내 이름 · 이메일). 지금 커밋은 .git 안 파일로 읽고(refHash), 못 읽으면 rev-parse 를 함께 돌린다.
      // 참조 이름으로 찾지 않는다: 윈도우는 Feature/x 와 feature/x 가 같은 파일이라 git 이 내는 참조 이름과 브랜치 이름의 대소문자가 다를 수 있다.
      Future<Map<String, String>> configs = AppExecutorUtil.getAppExecutorService().submit(() -> ReverseMerge.configs(root));
      String[] diffHead = {"--no-optional-locks", "diff", "--name-only", GIT_HEAD};
      String[] revParseHead = {"rev-parse", "--verify", "-q", GIT_HEAD};
      String knownHead = refHash(root, GIT_HEAD);
      List<String[]> commands = new ArrayList<>(List.of(new String[]{"for-each-ref", "--format=%(objectname) %(refname)", REMOTES_PREFIX}, diffHead));
      if (knownHead == null) commands.add(revParseHead);
      // 아직 커밋이 없는 저장소는 diff HEAD · rev-parse HEAD 가 실패한다. HEAD 커밋이 없으면(첫 커밋 전) 안내 없이 끝내고, 있으면 diff 오류를 던진다.
      AtomicReference<IOException> diffFailed = new AtomicReference<>();
      List<String> state = inParallel(commands, args -> {
        try {
          return git(root, args);
        }
        catch (IOException e) {
          if (args == revParseHead) return "";
          if (args != diffHead) throw e;
          diffFailed.set(e);
          return "";
        }
      });
      Map<String, String> cfg = await(configs);
      Map<String, String> tips = ReverseMerge.parseRefTips(state.get(0));
      String headTip = knownHead != null ? knownHead : state.get(2).trim();
      if (headTip.isEmpty()) {
        reverseNotes.remove(root);
        noteCache.remove(root);
        return;
      }
      if (diffFailed.get() != null) throw diffFailed.get();
      String savedFrom = cfg.get(ReverseMerge.CONFIG_FROM);
      String savedInto = cfg.get(ReverseMerge.CONFIG_INTO);
      // 기억된 합치기가 지금 브랜치와 관련 있을 때만 그 기준을 쓴다: develop → 내 브랜치였으면 From, 내 브랜치 → develop 이었으면 Into.
      // 다른 개인 브랜치의 기억(featureA → develop)이면 featureA 를 기준으로 삼지 않고 아래 기본(develop 등)을 쓴다.
      // 윈도우는 대소문자만 다른 이름을 같은 브랜치로 본다(Merge Branches 는 서버 철자를 기억한다).
      boolean folded = ReverseMerge.folded(cfg);
      from = ReverseMerge.rememberedFor(savedInto, repo.branch(), folded) ? savedFrom
             : ReverseMerge.rememberedFor(savedFrom, repo.branch(), folded) ? savedInto : null;
      String remote = ReverseMerge.remoteOf(cfg, repo.branch());
      // Merge Branches 로 합친 적이 없어 기억된 기준이 없으면 Merge Branches 창과 같은 기본(develop 등 받아 둔 첫 후보)을 쓴다.
      if (from == null) from = ReverseMerge.pick(ReverseMerge.parseRefs(String.join("\n", tips.keySet()), remote), null, ReverseMerge.FROM_CANDIDATES);
      if (from == null || ReverseMerge.rememberedFor(from, repo.branch(), folded)) {
        reverseNotes.remove(root);
        noteCache.remove(root);
        return;
      }
      String fromRef = ReverseMerge.remoteRef(remote, from);
      String tip = ReverseMerge.tipOf(tips, fromRef, folded);
      if (fetch && !(fetchedAll && ReverseMerge.fetches(cfg, remote, from))) {
        // 받기 설정이 기준 브랜치를 받지 않아 서버에 한 번 더 묻는다. 조회가 느릴 때 idea.log 에서 까닭(설정 줄)을 볼 수 있게 남긴다.
        if (fetchedAll) LOG.info("역머지 기준 " + from + " 을(를) 따로 받음 [" + root.getName() + "] remote." + remote + ".fetch=" + cfg.get("remote." + remote + ".fetch"));
        ReverseMerge.fetchQuietly(root, remote, from);
        tip = git(root, "rev-parse", fromRef).trim();
      }
      // --since 로 세는 내 최근 커밋이 날이 바뀌면 달라져 날짜도 넣는다. 기준 브랜치를 아직 받은 적이 없으면(tip 없음) 다시 쓰지 않는다.
      String key = String.join("\n", repo.branch(), new TreeMap<>(cfg).toString(), from, String.valueOf(tip), headTip, state.get(1),
                               LocalDate.now().toString());
      CachedNote last = noteCache.get(root);
      if (tip != null && last != null && last.key().equals(key)) {
        if (last.note() == null) reverseNotes.remove(root);
        else reverseNotes.put(root, last.note());
        return;
      }
      ReverseMerge.Preview preview = ReverseMerge.preview(root, cfg, remote, from, repo.branch(), repo.branch());
      int mine = preview.mineCount();
      // 합치기 커밋은 세지 않는다. develop 을 내 브랜치로 합친 뒤 Push 하지 않은 합치기 커밋은 내용이 이미 develop 에 있어 머지 요청할 것이 아니다.
      // 「받을 커밋 N개」도 합치기 커밋은 세지 않는다. 내 브랜치를 develop 에 합친 GitLab 머지 커밋만 있으면 받을 내용이 없다. 앞선 · 뒤진 수는 git 한 번으로 센다.
      Tracking counts = parseLeftRight(git(root, "rev-list", "--left-right", "--count", "--no-merges", "HEAD..." + ReverseMerge.remoteRef(remote, from)));
      int ahead = counts.ahead();
      int behind = counts.behind();
      String behindText = behind <= 0 ? null : mine > 0 ? SyncBundle.message("rmerge.note.mine", from, behind, mine)
                                                         : SyncBundle.message("rmerge.note", from, behind);
      String aheadText = ahead > 0 ? SyncBundle.message("rmerge.note.ahead", from, ahead) : null;
      ReverseNote note = behindText == null && aheadText == null ? null : new ReverseNote(behindText, mine > 0, null, aheadText);
      if (note == null) reverseNotes.remove(root);
      else reverseNotes.put(root, note);
      if (tip != null) noteCache.put(root, new CachedNote(key, note));
    }
    catch (IOException e) {
      noteCache.remove(root);
      // 세지 못한 이유를 숨기지 않는다: 줄 끝에 「기준 비교 실패」, 풍선 도움말에 git 오류 원문.
      LOG.warn("역머지 안내를 세지 못함 " + root + ": " + e.getMessage());
      reverseNotes.put(root, new ReverseNote(SyncBundle.message("rmerge.note.failed", from == null ? "" : from), false, messageOf(e), null));
    }
    finally {
      if (fetch) unlockFetch(root);
    }
  }

  /**
   * 역머지 안내가 있으면 component 끝에 밑줄 친 링크 모양으로 붙인다. 받을 커밋 조각은 겹침이 있으면 주황, 없으면 회색,
   * 보낼 내 커밋 조각은 받을 커밋과 헷갈리지 않게 IDE 링크 색으로 그린다.
   * tag 는 그 조각에 거는 값이다(트리 줄은 누르면 Merge Branches 를 여는 Runnable, 위쪽 줄은 자체 클릭 처리라 null).
   */
  private void appendReverseNote(SimpleColoredComponent component, Repo repo, Object tag) {
    ReverseNote note = reverseNotes.get(repo.root());
    if (note == null) return;
    SimpleTextAttributes grey = new SimpleTextAttributes(SimpleTextAttributes.STYLE_UNDERLINE, SimpleTextAttributes.GRAYED_ATTRIBUTES.getFgColor());
    SimpleTextAttributes main = note.warn() ? new SimpleTextAttributes(SimpleTextAttributes.STYLE_UNDERLINE, ReverseMergeAction.MINE_COLOR) : grey;
    SimpleTextAttributes link = new SimpleTextAttributes(SimpleTextAttributes.STYLE_UNDERLINE, JBUI.CurrentTheme.Link.Foreground.ENABLED);
    component.append("   ");
    if (note.ahead() == null) {
      component.append(note.text() + NOTE_LINK_MARK, main, tag);
    }
    else {
      if (note.text() != null) {
        component.append(note.text(), main, tag);
        component.append(NOTE_SEP, grey, tag);
      }
      component.append(note.ahead() + NOTE_LINK_MARK, link, tag);
    }
    if (note.error() != null) component.setToolTipText(note.error());
  }

  /** 저장소 줄 끝에 멈춘 합치기 · 대소문자 겹침 안내를 주황으로 붙인다. 겹침이 있으면 풍선 도움말에 그 경로들. */
  private void appendRepoWarnings(SimpleColoredComponent component, Repo repo) {
    SimpleTextAttributes warn = new SimpleTextAttributes(SimpleTextAttributes.STYLE_PLAIN, ReverseMergeAction.MINE_COLOR);
    String state = repoStates.get(repo.root());
    if (state != null) component.append("   " + state, warn);
    List<String> clashes = caseClashes.get(repo.root());
    if (clashes != null) {
      component.append("   " + SyncBundle.message("sync.case.clash", clashes.size()), warn);
      // 일반 글 풍선은 줄을 바꾸지 않으므로 HTML 로 쓰고, 앞서 넣은 풍선 글(역머지 안내 실패 등)은 위에 남긴다.
      List<String> lines = new ArrayList<>();
      String before = component.getToolTipText();
      if (before != null) lines.add(before);
      lines.add(SyncBundle.message("sync.case.clash.tip"));
      lines.addAll(clashes);
      List<String> escaped = new ArrayList<>();
      for (String line : lines) escaped.add(StringUtil.escapeXmlEntities(line).replace("\n", "<br>"));
      component.setToolTipText("<html>" + String.join("<br>", escaped) + "</html>");
    }
  }

  /**
   * 저장소가 멈춰 있는 Git 동작의 안내. .git 폴더 안 표시 파일(MERGE_HEAD · rebase-merge 등)로 가린다. 없으면 null.
   * shortcut: .git 이 파일인 저장소(worktree · 하위 모듈)는 보지 않는다, 그런 저장소를 쓰게 되면 rev-parse --git-dir 로 찾는다.
   */
  static String gitState(File root) {
    File dir = new File(root, ".git");
    if (!dir.isDirectory()) return null;
    if (new File(dir, "rebase-merge").isDirectory() || new File(dir, "rebase-apply").isDirectory()) return SyncBundle.message("sync.state.rebase");
    if (new File(dir, "MERGE_HEAD").isFile()) return SyncBundle.message("sync.state.merge");
    if (new File(dir, "CHERRY_PICK_HEAD").isFile()) return SyncBundle.message("sync.state.cherry");
    if (new File(dir, "REVERT_HEAD").isFile()) return SyncBundle.message("sync.state.revert");
    return null;
  }

  /** 대소문자를 가리지 않으면 같아지는 경로들(정렬). 대소문자를 가리는 파일 시스템이면 늘 빈 목록이다. */
  static List<String> caseClashes(List<String> paths, boolean caseSensitiveFs) {
    if (caseSensitiveFs) return List.of();
    Map<String, List<String>> byKey = new HashMap<>();
    // 충돌 중인 경로는 ls-files 에 단계(1 · 2 · 3)마다 한 줄씩 나오므로 같은 글자는 한 번만 센다.
    for (String path : new LinkedHashSet<>(paths)) byKey.computeIfAbsent(path.toLowerCase(Locale.ROOT), k -> new ArrayList<>()).add(path);
    List<String> result = new ArrayList<>();
    for (List<String> same : byKey.values()) {
      if (same.size() > 1) result.addAll(same);
    }
    Collections.sort(result);
    return result;
  }

  /** git ls-files -v 출력의 경로들(앞 표시 글자와 공백을 뺀다). */
  static List<String> lsFilesPaths(String output) {
    List<String> result = new ArrayList<>();
    for (String line : output.split("\n")) {
      if (line.length() >= 3 && line.charAt(1) == ' ') result.add(unquote(line.substring(2)));
    }
    return result;
  }

  /** 서버에 물어 SVN 저장소를 비교하고, 받은 들어올 변경을 svnIncoming 에 남긴다. 서버에 닿지 못하면 IOException(남긴 것은 그대로). */
  private List<Change> compareSvnRemote(Repo repo) throws IOException, InterruptedException {
    Map<String, String> incoming = new LinkedHashMap<>();
    List<Change> result = compareSvn(repo, true, incoming);
    svnIncoming.put(repo.root(), incoming);
    return result;
  }

  /** 서버에 묻지 않고 SVN 작업본만 다시 비교한다. 들어올 변경은 마지막 서버 확인 결과(svnIncoming)로 가르고, 없으면 작업본 변경만 나온다. */
  private List<Change> compareSvnLocal(Repo repo) throws IOException, InterruptedException {
    return compareSvn(repo, false, new LinkedHashMap<>(svnIncoming.getOrDefault(repo.root(), Map.of())));
  }

  /**
   * gitRepo 와 같고, IntelliJ 가 이 폴더를 저장소 맨 위로 알고 지금 브랜치와 그 추적 브랜치를 들고 있으면 git 을 띄우지 않고 그 값을 쓴다.
   * IntelliJ 가 모르거나 그 값으로 가릴 수 없으면(아직 읽기 전 · detached HEAD · 추적 브랜치 없음 · 받아 둔 추적 브랜치 사본 없음 · 합치기 · rebase 중)
   * gitRepo 로 읽는다. 사본이 없는 추적 브랜치(서버에서 지운 브랜치)는 @{u} 를 쓰는 비교가 실패하므로 그대로 쓰지 않는다.
   */
  private Repo gitRepoQuick(File dir) throws IOException, InterruptedException {
    VirtualFile file = LocalFileSystem.getInstance().findFileByIoFile(dir);
    GitRepository known = file == null ? null : GitRepositoryManager.getInstance(project).getRepositoryForRootQuick(file);
    if (known != null && known.getState() == com.intellij.dvcs.repo.Repository.State.NORMAL) {
      git4idea.GitLocalBranch branch = known.getCurrentBranch();
      git4idea.repo.GitBranchTrackInfo track = branch == null ? null : known.getBranchTrackInfo(branch.getName());
      if (track != null && known.getBranches().getHash(track.getRemoteBranch()) != null) {
        return new Repo(dir, Vcs.GIT, branch.getName(), track.getRemoteBranch().getNameForLocalOperations());
      }
    }
    return gitRepo(dir);
  }

  /** Git 루트의 실제 최상위 폴더 · 브랜치 · 원격 추적 브랜치를 알아낸다. 추적 브랜치가 없으면 upstream 이 null 이다. */
  static Repo gitRepo(File dir) throws IOException, InterruptedException {
    // 보통은 한 번에 읽는다(최상위 폴더 · 브랜치 · 추적 브랜치 세 줄). 실패하면 어느 것이 없는지 가리려고 하나씩 읽는다.
    try {
      String[] lines = git(dir, "rev-parse", "--show-toplevel", "--abbrev-ref", "HEAD", "@{u}").trim().split("\n");
      if (lines.length == 3) {
        File top = topLevel(dir, lines[0]);
        return new Repo(top, Vcs.GIT, unambiguous(top, lines[1].trim(), AMBIGUOUS_HEADS), unambiguous(top, lines[2].trim(), AMBIGUOUS_REMOTES));
      }
    }
    catch (IOException oneShotFailed) {
      // 아래에서 하나씩 다시 읽어 알맞은 오류를 낸다.
    }
    File root = topLevel(dir, git(dir, "rev-parse", "--show-toplevel"));
    String branch;
    try {
      branch = unambiguous(root, git(root, "rev-parse", "--abbrev-ref", "HEAD").trim(), AMBIGUOUS_HEADS);
    }
    catch (IOException noCommit) {
      // 아직 커밋이 없는 새 저장소는 HEAD 커밋이 없어 rev-parse 가 실패한다. 브랜치 이름은 기호 참조로 읽고 첫 커밋할 파일을 보인다.
      try {
        branch = git(root, "symbolic-ref", "--short", GIT_HEAD).trim();
      }
      catch (IOException notUnborn) {
        throw noCommit;
      }
    }
    try {
      return new Repo(root, Vcs.GIT, branch, unambiguous(root, git(root, "rev-parse", "--abbrev-ref", "--symbolic-full-name", "@{u}").trim(), AMBIGUOUS_REMOTES));
    }
    catch (IOException noUpstream) {
      // 아직 Push 하지 않은 새 브랜치 · detached HEAD 도 목록에 두고 작업본 변경을 보인다.
      return new Repo(root, Vcs.GIT, branch, configuredUpstream(root, branch));
    }
  }

  /** 브랜치 설정(branch.<이름>.remote · merge)의 추적 브랜치(원격/브랜치) 가운데 받아 둔 참조가 있는 것. 없으면 null. git 이 @{u} 를 풀지 못할 때 쓴다(upstreamRef). */
  static String configuredUpstream(File root, String branch) throws InterruptedException {
    Map<String, String> cfg = ReverseMerge.configs(root);
    String tracked = trackedBranch(cfg, branch);
    if (tracked == null) return null;
    String upstream = ReverseMerge.remoteOf(cfg, branch) + "/" + tracked;
    return refHash(root, REMOTES_PREFIX + upstream) != null ? upstream : null;
  }

  /**
   * rev-parse --abbrev-ref 의 짧은 이름을 브랜치 · 원격 브랜치 이름으로. 같은 짧은 이름의 태그 등이 있으면 git 은 「heads/이름」 · 「remotes/원격/이름」으로
   * 낸다. kind 는 그 앞말(heads/ · remotes/)이고, 그 앞말까지 든 참조(refs/heads/heads/…)가 실제로 없을 때만 떼어 낸다.
   */
  static String unambiguous(File root, String name, String kind) {
    if (!name.startsWith(kind) || refHash(root, "refs/" + kind + name) != null) return name;
    return name.substring(kind.length());
  }

  /**
   * git 이 알려 준 맨 위 폴더. 매핑 폴더(dir)와 실제로 같은 폴더면(정션 · 심볼릭 링크로 연 경로) IntelliJ 가 쓰는 dir 경로를 그대로 쓴다.
   * 그래야 저장소 알림 · 변경 목록 경로와 저장소 줄이 같은 경로로 맞는다. 다르면(매핑이 저장소 안쪽 폴더) git 의 맨 위 폴더다.
   */
  /** 같은 폴더면 true. 정션 · 링크 · 대소문자가 달라도 실제 경로로 비교하고, 실제 경로를 못 읽으면 적힌 경로로 비교한다. */
  static boolean sameDir(File a, File b) {
    try {
      return a.getCanonicalFile().equals(b.getCanonicalFile());
    }
    catch (IOException e) {
      return a.equals(b);
    }
  }

  static File topLevel(File dir, String gitTop) throws IOException {
    File top = new File(gitTop.trim());
    return top.getCanonicalFile().equals(dir.getCanonicalFile()) ? dir : top;
  }

  /** SVN 작업본의 리비전은 서버 없이 svn info 로 읽는다(표시용). */
  static Repo svnRepo(File root) throws IOException, InterruptedException {
    return new Repo(root, Vcs.SVN, null, run(root, "svn", "info", "--show-item", "revision").trim());
  }

  /** 들어올 · 나갈 · 충돌로 나눈다. 같은 경로가 양쪽에 있으면 충돌로만 보인다. */
  private List<Change> compare(Repo repo) throws IOException, InterruptedException {
    return compare(repo, true);
  }

  /**
   * assumed 가 거짓이면 git ls-files -v 를 건너뛰어 모른 척 중(ASSUMED) 항목 없이 돌려준다. 그 항목은 부르는 쪽이 지난 결과의 것을 쓴다.
   * 추적 브랜치가 없으면 원격과 비교하지 않고 작업본 변경만 나갈 변경으로 보인다. 앞선 · 뒤진 커밋 수는 tracking 에 남긴다.
   */
  private List<Change> compare(Repo repo, boolean assumed) throws IOException, InterruptedException {
    return compare(repo, assumed, null);
  }

  /** compare 와 같고, share 가 있으면 읽은 작업본 상태(status · ls-files 출력)를 거기에 넘긴다(compareFetched 가 다시 쓴다). */
  private List<Change> compare(Repo repo, boolean assumed, CompletableFuture<LocalOut> share) throws IOException, InterruptedException {
    File root = repo.root();
    // 받아 둔 추적 브랜치 사본이 없으면(서버에서 지워 --prune 이 지움, IntelliJ 가 아직 옛 정보) @{u} 가 실패하므로 추적 브랜치가 없는 것처럼 비교한다.
    boolean tracked = repo.upstream() != null && !upstreamMissing(root, repo.upstream());
    // 들어올 · 나갈 커밋 목록은 HEAD · @{u} 커밋이 지난번과 같으면 다시 읽지 않는다(파일 저장마다 오는 비교는 대개 커밋이 그대로다).
    String key = tracked ? remoteKey(repo) : null;
    CachedLists cached = key == null ? null : listCache.get(root);
    boolean reuse = cached != null && cached.key().equals(key);
    boolean lists = tracked && !reuse;
    // 명령들은 서로 기다릴 필요가 없어 동시에 돌린다. 윈도우는 git 을 띄우는 비용이 커서 차례로 돌리면 그만큼 늦다.
    // --no-optional-locks: 저장할 때마다 도는 비교가 index.lock 을 잡아 IntelliJ 의 커밋 · 체크아웃을 막지 않게 한다.
    List<String[]> commands = new ArrayList<>();
    commands.add(new String[]{"--no-optional-locks", "-c", "core.untrackedCache=true", "status", "--porcelain=v1", "-b", "-unormal"});
    if (lists) {
      commands.add(incomingList(upstreamRef(repo)));
      commands.add(outgoingList(upstreamRef(repo)));
    }
    if (assumed) commands.add(new String[]{"ls-files", "-v"});
    List<String> out = inParallel(commands, args -> git(root, args));
    LocalOut local = new LocalOut(out.get(0), assumed ? out.get(out.size() - 1) : null);
    if (share != null) share.complete(local);
    String incoming = "";
    String outgoing = "";
    if (reuse) {
      incoming = cached.incoming();
      outgoing = cached.outgoing();
    }
    else if (lists) {
      incoming = out.get(1);
      outgoing = out.get(2);
      remember(repo, key, incoming, outgoing);
    }
    // git 이 추적 브랜치를 풀지 못하는 저장소(upstreamRef)는 status 의 브랜치 줄에 앞선 · 뒤진 수가 없어 따로 센다.
    Tracking counts = tracked && !namesUpstream(out.get(0)) ? parseLeftRight(git(root, leftRight(upstreamRef(repo)))) : parseTracking(out.get(0));
    return changesOf(repo, local, incoming, outgoing, counts);
  }

  /** git status -b 의 브랜치 줄에 추적 브랜치가 있으면(「## 브랜치...원격/브랜치」) true. */
  static boolean namesUpstream(String status) {
    return status.startsWith(STATUS_BRANCH_LINE) && status.lines().findFirst().orElse("").contains("...");
  }

  /** 들어올 커밋이 바꾼 파일: 갈라진 곳에서 추적 브랜치(upstreamRef)까지. */
  private static String[] incomingList(String upstream) { return new String[]{"diff", "--name-status", "HEAD..." + upstream}; }
  // 나갈 변경은 내 브랜치 줄기(첫 부모)에서 직접 만든 커밋만 본다. Merge Branches 로 합쳐 들어온 남의 develop 커밋은 Push 전까지도 내 변경이 아니다.
  private static String[] outgoingList(String upstream) {
    return new String[]{"log", "--first-parent", "--no-merges", "--format=", "--name-status", upstream + "..HEAD"};
  }

  private static String[] leftRight(String upstream) { return new String[]{"rev-list", "--left-right", "--count", "HEAD..." + upstream}; }

  /**
   * 추적 브랜치를 가리키는 이름. 받아 둔 참조(refs/remotes/원격/브랜치, 로컬 브랜치를 추적하면 refs/heads/브랜치)의 전체 이름이고, 참조를 파일로 읽지 못하면
   * (worktree · 하위 모듈) @{u}. 일부 브랜치만 받는 저장소(fetch 설정에 지금 브랜치가 없음)는 참조가 있어도 git 이 @{u} 를 풀지 못한다.
   */
  static String upstreamRef(Repo repo) {
    for (String prefix : List.of(REMOTES_PREFIX, ReverseMerge.HEADS)) {
      if (refHash(repo.root(), prefix + repo.upstream()) != null) return prefix + repo.upstream();
    }
    return "@{u}";
  }

  /**
   * 방금 읽은 들어올 · 나갈 목록을 기억한다. 읽기 전 열쇠(key)와 지금 열쇠가 같을 때만 남긴다(읽는 사이 커밋 · fetch 가 끼면 어느 커밋의 목록인지 몰라 버린다).
   * key 가 null(읽을 수 없는 저장소)이면 기억하지 않는다.
   */
  private void remember(Repo repo, String key, String incoming, String outgoing) {
    if (key != null && key.equals(remoteKey(repo))) listCache.put(repo.root(), new CachedLists(key, incoming, outgoing));
    else listCache.remove(repo.root());
  }

  /**
   * 들어올 · 나갈 목록의 열쇠: 추적 브랜치 이름과 HEAD · @{u} 커밋. .git 안 파일을 바로 읽어 git 을 띄우지 않는다.
   * 읽을 수 없으면(.git 이 파일인 worktree · 하위 모듈, reftable, 로컬 브랜치를 추적, 아직 커밋 없음) null 이고 그때는 늘 git 으로 읽는다.
   */
  private static String remoteKey(Repo repo) {
    if (repo.upstream() == null) return null;
    String head = refHash(repo.root(), GIT_HEAD);
    String upstream = refHash(repo.root(), REMOTES_PREFIX + repo.upstream());
    return head == null || upstream == null ? null : String.join("\n", repo.branch(), repo.upstream(), head, upstream);
  }

  /**
   * 저장소 맨 위 폴더(root)의 .git 에서 참조 ref(HEAD · refs/remotes/origin/main 등)가 가리키는 커밋을 git 없이 읽는다.
   * 기호 참조(ref: …)는 따라가고, 낱 참조 파일이 없으면 packed-refs 에서 찾는다(git 과 같이 낱 파일이 먼저).
   * .git 이 폴더가 아니거나 참조를 찾지 못하거나 커밋 모양이 아니면 null. git 은 참조 파일을 잠금 파일에 쓴 뒤 이름을 바꿔 넣으므로 반쯤 쓴 파일을 읽지 않는다.
   */
  static String refHash(File root, String ref) {
    File gitDir = new File(root, ".git");
    if (!gitDir.isDirectory()) return null;
    String name = ref;
    try {
      for (int hop = 0; hop < MAX_SYMREF_HOPS; hop++) {
        File loose = new File(gitDir, name);
        String text = loose.isFile() ? Files.readString(loose.toPath(), StandardCharsets.UTF_8).trim() : null;
        if (text == null) return packedRef(gitDir, name);
        if (!text.startsWith(SYMREF_PREFIX)) return OBJECT_ID.matcher(text).matches() ? text : null;
        name = text.substring(SYMREF_PREFIX.length()).trim();
      }
    }
    catch (IOException e) {
      return null;
    }
    return null;
  }

  /** packed-refs 에서 ref 의 커밋. 파일 · 줄이 없으면 null. 주석(#) · 벗긴 태그(^) 줄은 건너뛴다. */
  private static String packedRef(File gitDir, String ref) throws IOException {
    File packed = new File(gitDir, PACKED_REFS);
    if (!packed.isFile()) return null;
    for (String line : Files.readAllLines(packed.toPath(), StandardCharsets.UTF_8)) {
      int space = line.indexOf(' ');
      if (space <= 0 || line.startsWith("#") || line.startsWith("^")) continue;
      if (line.substring(space + 1).trim().equals(ref)) {
        String hash = line.substring(0, space);
        return OBJECT_ID.matcher(hash).matches() ? hash : null;
      }
    }
    return null;
  }

  /**
   * 받아 온(fetch) 뒤의 비교. 받기는 작업본을 바꾸지 않으므로 같은 새로고침에서 읽은 작업본 상태(local)를 다시 쓰고,
   * 원격 추적 브랜치에 기대는 명령(들어올 · 나갈 커밋, 앞선 · 뒤진 수)만 다시 돌린다. 회사 PC 처럼 git 을 띄울 때마다 보안 검사가 붙는 곳에서
   * 가장 무거운 status(작업본 전체 훑기)를 저장소마다 한 번 줄인다. local 이 없으면(처음 비교 실패) 전부 다시 읽는다.
   */
  private List<Change> compareFetched(Repo repo, LocalOut local) throws IOException, InterruptedException {
    if (local == null) return compare(repo);
    File root = repo.root();
    if (repo.upstream() == null) return changesOf(repo, local, "", "", parseTracking(local.status()));
    // 받아 와도 @{u} 가 그대로면(새 커밋 없음) 처음 비교가 기억한 목록을 쓴다. 앞선 · 뒤진 수는 작업본 상태를 읽은 뒤 바뀌었을 수 있어 늘 다시 센다.
    String key = remoteKey(repo);
    CachedLists cached = key == null ? null : listCache.get(root);
    if (cached != null && cached.key().equals(key)) {
      return changesOf(repo, local, cached.incoming(), cached.outgoing(), parseLeftRight(git(root, leftRight(upstreamRef(repo)))));
    }
    List<String> out = inParallel(List.of(incomingList(upstreamRef(repo)), outgoingList(upstreamRef(repo)), leftRight(upstreamRef(repo))),
                                  args -> git(root, args));
    remember(repo, key, out.get(0), out.get(1));
    return changesOf(repo, local, out.get(0), out.get(1), parseLeftRight(out.get(2)));
  }

  /** compareFetched 가 기다릴 처음 비교의 작업본 상태. 처음 비교가 실패했으면 null. */
  private static LocalOut localOf(CompletableFuture<LocalOut> local) throws InterruptedException {
    try {
      return local.get();
    }
    catch (ExecutionException e) {
      return null;
    }
  }

  /** git rev-list --left-right --count HEAD...@{u} 출력("앞선\t뒤진") → 앞선 · 뒤진 수. 읽지 못하면 IOException. */
  static Tracking parseLeftRight(String output) throws IOException {
    String[] parts = output.trim().split("\\s+");
    try {
      if (parts.length == 2) return new Tracking(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]));
    }
    catch (NumberFormatException ignored) {
      // 아래에서 원문과 함께 알린다.
    }
    throw new IOException("git rev-list 결과를 읽지 못했습니다: " + output.trim());
  }

  /** status · ls-files 출력(local)과 들어올 · 나갈 커밋의 --name-status 출력으로 변경 목록을 만들고 앞선 · 뒤진 수를 tracking 에 남긴다. */
  private List<Change> changesOf(Repo repo, LocalOut local, String incomingOut, String outgoingOut, Tracking counts) {
    File root = repo.root();
    boolean assumed = local.lsFiles() != null;
    Map<String, String> incoming = parseNameStatus(incomingOut);
    Map<String, String> outgoing = parseNameStatus(outgoingOut);
    tracking.put(root, counts);
    Set<String> unmerged = new TreeSet<>();
    // 새 파일은 폴더 단위로만 받는다(-unormal). 무시되지 않은 큰 폴더 속을 다 훑으면 느려진다.
    // 폴더는 ".idea/" 처럼 끝이 / 인 한 줄로 나오며, 그대로 .gitignore 에 넣을 수 있다.
    for (String line : local.status().split("\n")) {
      if (line.startsWith(STATUS_BRANCH_LINE)) continue;  // 첫 줄은 브랜치 줄(-b).
      if (line.length() < 4) continue;
      String xy = line.substring(0, 2);
      String path = statusPath(line.substring(3));
      // 저장소 안의 다른 저장소(회사 supp-backend 안의 basic 등)는 바깥 저장소의 새 파일이 아니다. 무시 목록에 넣으면 팀 .gitignore 가 바뀐다.
      if (UNTRACKED_STATUS.contains(xy) && isNestedRepo(new File(root, path))) continue;
      // 작업본 상태가 커밋된 상태보다 우선한다. 첫 글자(HEAD ↔ 색인)가 A · R · C 인지로 되돌리기 대상을 가르기 때문이다(undoOf).
      if (UNMERGED.contains(xy)) unmerged.add(path);
      else outgoing.put(path, xy.trim().isEmpty() ? "M" : xy.trim());
    }
    String state = gitState(root);
    if (state == null) repoStates.remove(root);
    else repoStates.put(root, state);
    List<Change> result = merge(repo, incoming, outgoing, unmerged);
    if (!assumed) return result;
    List<String> clashes = caseClashes(lsFilesPaths(local.lsFiles()), com.intellij.openapi.util.SystemInfo.isFileSystemCaseSensitive);
    if (clashes.isEmpty()) caseClashes.remove(root);
    else caseClashes.put(root, clashes);
    // 부분 체크아웃(sparse checkout)이 밖으로 뺀 파일도 skip-worktree 지만 디스크에 없으므로, 디스크에 있는 것만 모른 척 중으로 본다.
    for (String path : parseAssumed(local.lsFiles(), p -> new File(root, p).exists())) {
      result.add(new Change(Kind.ASSUMED, "Assume Unchanged", path, repo));
    }
    return result;
  }

  /** git status --porcelain -b 출력의 브랜치 줄에서 앞선 · 뒤진 커밋 수를 읽는다. 추적 브랜치가 없거나 같으면 0. */
  static Tracking parseTracking(String status) {
    int ahead = 0;
    int behind = 0;
    for (String line : status.split("\n")) {
      if (!line.startsWith(STATUS_BRANCH_LINE)) continue;
      Matcher m = TRACKING_COUNT.matcher(line);
      while (m.find()) {
        int n = Integer.parseInt(m.group(2));
        if (TRACKING_AHEAD.equals(m.group(1))) ahead = n;
        else behind = n;
      }
      break;
    }
    return new Tracking(ahead, behind);
  }

  /**
   * git ls-files -v 출력에서 모른 척 중인 파일 경로를 꺼낸다. 첫 글자가 소문자면 assume-unchanged, 'S' 면 skip-worktree 다.
   * 'S' 는 부분 체크아웃에서도 붙으므로 onDisk 가 참인 경로만 넣는다. 대문자 H 등은 보통 파일.
   */
  static List<String> parseAssumed(String output, java.util.function.Predicate<String> onDisk) {
    List<String> result = new ArrayList<>();
    for (String line : output.split("\n")) {
      if (line.length() < 3 || line.charAt(1) != ' ') continue;
      char tag = line.charAt(0);
      String path = unquote(line.substring(2));
      if (Character.isLowerCase(tag) || (tag == SKIP_WORKTREE_TAG && onDisk.test(path))) result.add(path);
    }
    return result;
  }

  /**
   * SVN 은 svn status --xml 한 번으로 작업본(wc-status)과 서버(repos-status, -u 일 때만) 상태를 같이 받는다.
   * remote 가 true 면 서버에 물어보므로 네트워크가 필요하고, 실패하면 IOException 이다.
   */
  static List<Change> compareSvn(Repo repo, boolean remote) throws IOException, InterruptedException {
    return compareSvn(repo, remote, new LinkedHashMap<>());
  }

  /** incoming 에 미리 넣어 둔 서버 쪽 변경도 들어올 변경으로 보고, 이번에 받은 서버 쪽 변경은 incoming 에 더한다. */
  static List<Change> compareSvn(Repo repo, boolean remote, Map<String, String> incoming) throws IOException, InterruptedException {
    String xml = remote ? run(repo.root(), "svn", "status", "-u", SVN_NO_PROMPT, "--xml") : run(repo.root(), "svn", "status", "--xml");
    return markSecured(parseSvnStatus(repo, xml, incoming));
  }

  /** 나갈 변경 가운데 수정(M)이고 문서 보안으로 암호화된 문서(securedDocument)를 SECURED 로 바꾼다. 파일 첫 바이트를 읽으므로 작업 스레드에서 부른다. */
  static List<Change> markSecured(List<Change> changes) {
    String modified = svnStatusLetter(SVN_ITEM_MODIFIED);
    List<Change> result = new ArrayList<>(changes.size());
    for (Change c : changes) {
      boolean secured = c.kind() == Kind.OUTGOING && modified.equals(c.status()) && securedDocument(new File(c.repo().root(), c.path()));
      result.add(secured ? new Change(Kind.SECURED, c.status(), c.path(), c.repo()) : c);
    }
    return result;
  }

  /** 확장자로 본 문서 파일(DOCUMENT_MAGIC 에 있는 형식)이면 true. */
  static boolean isDocument(String path) {
    return DOCUMENT_MAGIC.containsKey(extensionOf(path));
  }

  /**
   * 문서 파일인데 첫 바이트가 그 형식의 시작(DOCUMENT_MAGIC)과 다르면 true. 문서 보안 프로그램이 암호화한 파일이다.
   * 형식을 모르는 파일 · 그 길이보다 짧은 파일 · 읽지 못한 파일은 false 라 보통 나갈 변경으로 남는다.
   */
  static boolean securedDocument(File file) {
    byte[] magic = DOCUMENT_MAGIC.get(extensionOf(file.getName()));
    if (magic == null) return false;
    byte[] head = new byte[magic.length];
    try (java.io.InputStream in = Files.newInputStream(file.toPath())) {
      return in.readNBytes(head, 0, head.length) == head.length && !Arrays.equals(head, magic);
    }
    catch (IOException e) {
      return false;
    }
  }

  /** 마지막 . 뒤 확장자(소문자). 없으면 빈 글. */
  private static String extensionOf(String path) {
    String name = path.substring(path.lastIndexOf('/') + 1);
    int dot = name.lastIndexOf('.');
    return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
  }

  /**
   * svn status --xml 을 들어올 · 나갈 · 충돌로 나눈다.
   * entry 마다 wc-status(작업본) 와, -u 로 받았을 때만 repos-status(서버) 가 있다.
   * 서버 쪽이 바뀌면 들어올 변경, 작업본이 바뀌면 나갈 변경, 둘 다거나 작업본이 conflicted 면 충돌.
   * 경로는 루트 기준 상대 경로로 바꾸고 구분자는 / 로 통일한다(윈도우 svn 은 \ 를 준다).
   * incoming 은 미리 들어 있는 것(지난 서버 확인 결과)에 이번 서버 쪽 변경을 더해 쓴다.
   */
  static List<Change> parseSvnStatus(Repo repo, String xml, Map<String, String> incoming) throws IOException {
    Map<String, String> outgoing = new LinkedHashMap<>();
    Set<String> unmerged = new TreeSet<>();
    NodeList entries = xmlElements(xml, "entry", "svn status");
    for (int i = 0; i < entries.getLength(); i++) {
      Element entry = (Element)entries.item(i);
      String path = entry.getAttribute("path").replace('\\', '/');
      if (path.startsWith("./")) path = path.substring(2);
      if (path.isEmpty() || path.equals(".")) continue;
      String local = childItem(entry, "wc-status");
      // Moa 가 만드는 .idea · .iml 은 Git 처럼(ExcludeIdeFiles) 이 PC 에서만 뺀다. 서버의 svn:ignore 는 건드리지 않는다.
      if (SVN_ITEM_UNVERSIONED.equals(local) && (isNestedRepo(new File(repo.root(), path)) || ExcludeIdeFiles.isIdeFile(path))) continue;
      String server = childItem(entry, "repos-status");
      if (SVN_ITEM_CONFLICTED.equals(local)) unmerged.add(path);
      else if (SVN_LOCAL_CHANGED.contains(local)) outgoing.put(path, svnStatusLetter(local));
      if (SVN_CHANGED.contains(server)) incoming.put(path, svnStatusLetter(server));
    }
    return merge(repo, incoming, outgoing, unmerged);
  }

  /** svn --xml 출력에서 tag 요소를 모두 찾는다. 읽지 못하면 어느 명령의 결과인지(what) 담아 IOException. */
  private static NodeList xmlElements(String xml, String tag, String what) throws IOException {
    try {
      javax.xml.parsers.DocumentBuilder builder = DocumentBuilderFactory.newDefaultInstance().newDocumentBuilder();
      builder.setErrorHandler(new org.xml.sax.helpers.DefaultHandler());  // 기본 처리기는 표준 오류에 따로 찍는다. 이 처리기는 예외만 던진다.
      return builder.parse(new InputSource(new StringReader(xml))).getElementsByTagName(tag);
    }
    catch (Exception e) {
      throw new IOException(what + " 결과를 읽지 못했습니다: " + e.getMessage());
    }
  }

  private static String childItem(Element entry, String tag) {
    NodeList list = entry.getElementsByTagName(tag);
    return list.getLength() == 0 ? "" : ((Element)list.item(0)).getAttribute("item");
  }

  /** svn 명령줄과 같은 한 글자 표시: M · A · D · R, 새 파일 ?, 없어진 파일 !. */
  static String svnStatusLetter(String item) {
    if (SVN_ITEM_UNVERSIONED.equals(item)) return "?";
    if (SVN_ITEM_MISSING.equals(item)) return "!";
    return item.substring(0, 1).toUpperCase(Locale.ROOT);
  }

  private static List<Change> merge(Repo repo, Map<String, String> incoming, Map<String, String> outgoing, Set<String> unmerged) {
    return merge(repo, incoming, outgoing, unmerged, com.intellij.openapi.util.SystemInfo.isFileSystemCaseSensitive);
  }

  /**
   * caseSensitiveFs 가 거짓이면(윈도우) 대소문자만 다른 두 경로를 같은 파일로 본다. 서버가 Foo.vue 를 고쳤는데 내가 foo.vue 로 이름을 바꾼 경우도 충돌이다.
   */
  static List<Change> merge(Repo repo, Map<String, String> incoming, Map<String, String> outgoing, Set<String> unmerged, boolean caseSensitiveFs) {
    Set<String> outKeys = pathKeys(outgoing.keySet(), caseSensitiveFs);
    Set<String> unmergedKeys = pathKeys(unmerged, caseSensitiveFs);
    Set<String> inKeys = pathKeys(incoming.keySet(), caseSensitiveFs);
    List<Change> result = new ArrayList<>();
    for (String path : new TreeSet<>(incoming.keySet())) {
      String key = pathKey(path, caseSensitiveFs);
      // 충돌 표시가 남은 파일은 풀지 않은 충돌, 서버와 내가 같이 고친 파일은 둘 다 고침(받으면 충돌이 날 수 있음).
      if (unmergedKeys.contains(key)) result.add(new Change(Kind.UNRESOLVED, SyncBundle.message("sync.status.unresolved"), path, repo));
      else if (outKeys.contains(key)) result.add(new Change(Kind.BOTH, SyncBundle.message("sync.status.both"), path, repo));
      else result.add(new Change(Kind.INCOMING, incoming.get(path), path, repo));
    }
    for (String path : unmerged) {
      if (!inKeys.contains(pathKey(path, caseSensitiveFs))) result.add(new Change(Kind.UNRESOLVED, SyncBundle.message("sync.status.unresolved"), path, repo));
    }
    for (String path : new TreeSet<>(outgoing.keySet())) {
      String key = pathKey(path, caseSensitiveFs);
      if (!inKeys.contains(key) && !unmergedKeys.contains(key)) result.add(new Change(Kind.OUTGOING, outgoing.get(path), path, repo));
    }
    return result;
  }

  private static String pathKey(String path, boolean caseSensitiveFs) {
    return caseSensitiveFs ? path : path.toLowerCase(Locale.ROOT);
  }

  private static Set<String> pathKeys(Collection<String> paths, boolean caseSensitiveFs) {
    Set<String> keys = new HashSet<>();
    for (String path : paths) keys.add(pathKey(path, caseSensitiveFs));
    return keys;
  }

  /** "M\tpath", "R100\told\tnew" 형식에서 상태와 최종 경로를 꺼낸다. git log 처럼 같은 경로가 여러 번 나오면 먼저 나온(최신) 상태를 쓴다. */
  static Map<String, String> parseNameStatus(String output) {
    Map<String, String> result = new LinkedHashMap<>();
    for (String line : output.split("\n")) {
      String[] parts = line.split("\t");
      if (parts.length < 2) continue;
      result.putIfAbsent(unquote(parts[parts.length - 1]), parts[0].substring(0, 1));
    }
    return result;
  }

  /** 폴더가 그 자체로 Git · SVN 저장소의 맨 위인가. */
  static boolean isNestedRepo(File dir) {
    return new File(dir, ".git").exists() || new File(dir, ".svn").isDirectory();
  }

  /**
   * git 이 큰따옴표로 감싼 경로를 푼다(따옴표 · 역슬래시 · 제어 문자가 든 이름). \" \\ \t \n 과 \세자리8진수(바이트)를 되돌린다.
   * core.quotepath=false 라 한글은 감싸지 않지만, 감쌀 때는 8진수 바이트가 UTF-8 로 나오므로 바이트로 모아 UTF-8 로 읽는다.
   */
  static String unquote(String path) {
    if (path.length() < 2 || !path.startsWith("\"") || !path.endsWith("\"")) return path;
    java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
    for (int i = 1; i < path.length() - 1; i++) {
      char c = path.charAt(i);
      if (c != '\\' || i + 1 >= path.length() - 1) {
        // 이모지 같은 보충 문자는 두 char(서로게이트 쌍)를 함께 UTF-8 로 바꾼다. 하나씩 바꾸면 각각 '?' 가 된다.
        int end = Character.isHighSurrogate(c) && i + 1 < path.length() - 1 && Character.isLowSurrogate(path.charAt(i + 1)) ? i + 2 : i + 1;
        bytes.writeBytes(path.substring(i, end).getBytes(StandardCharsets.UTF_8));
        i = end - 1;
        continue;
      }
      char next = path.charAt(++i);
      if (next >= '0' && next <= '7' && i + 2 < path.length() - 1) {
        bytes.write(Integer.parseInt(path.substring(i, i + 3), 8));
        i += 2;
      }
      else bytes.write(switch (next) {
        case 't' -> '\t';
        case 'n' -> '\n';
        case 'r' -> '\r';
        default -> next;  // \" · \\
      });
    }
    return bytes.toString(StandardCharsets.UTF_8);
  }

  /**
   * git status --porcelain=v1 줄에서 상태 두 글자와 공백을 뺀 나머지 → 지금 경로. 이름 바꿈(옛 -> 새)이면 새 경로다.
   * 감싼 경로 안의 " -> "(파일 이름의 일부)는 화살표로 보지 않는다. 감싸지 않은 경로에는 공백이 없으므로 첫 " -> " 가 화살표다.
   */
  static String statusPath(String rest) {
    int from = 0;
    if (rest.startsWith("\"")) {
      from = rest.length();
      for (int i = 1; i < rest.length(); i++) {
        char c = rest.charAt(i);
        if (c == '\\') i++;
        else if (c == '"') {
          from = i + 1;
          break;
        }
      }
    }
    int arrow = rest.indexOf(" -> ", from);
    return unquote(arrow >= 0 ? rest.substring(arrow + 4) : rest);
  }

  /** --name-only 같은 경로 한 줄 → 실제 경로. 앞뒤 공백도 이름의 일부이므로 자르지 않고 줄 끝 \r 만 뗀다. */
  static String pathLine(String line) {
    return unquote(line.endsWith("\r") ? line.substring(0, line.length() - 1) : line);
  }

  /** 종류별 개수 글. 보일 변경이 없으면 「원격과 같습니다」, 원격 확인에 실패한 저장소가 있으면(failed) 같은지 알 수 없어 그 말을 뺀다(남는 것이 없으면 빈 글). */
  static String summary(List<Change> changes, boolean failed) {
    Map<Kind, Integer> count = new EnumMap<>(Kind.class);
    for (Change c : changes) count.merge(c.kind(), 1, Integer::sum);
    int assumed = count.getOrDefault(Kind.ASSUMED, 0);
    int secured = count.getOrDefault(Kind.SECURED, 0);
    String tail = (secured > 0 ? " · 문서 보안 " + secured : "") + (assumed > 0 ? " · Assume Unchanged " + assumed : "");
    if (changes.size() == assumed + secured) return failed ? tail.replaceFirst("^ · ", "") : "원격과 같습니다" + tail;
    return "들어올 " + count.getOrDefault(Kind.INCOMING, 0) + " · 나갈 " + count.getOrDefault(Kind.OUTGOING, 0)
           + " · 둘 다 수정 " + count.getOrDefault(Kind.BOTH, 0) + " · 풀지 않은 충돌 " + count.getOrDefault(Kind.UNRESOLVED, 0) + tail;
  }

  /** 저장소가 하나면 종류별 묶음만, 둘 이상이면 저장소 → 종류별 묶음으로 보인다. */
  private void rebuildTree() {
    updateEmptyText();
    // IntelliJ 변경 트리처럼 다시 만들어도 고른 줄과 접어 둔 줄을 그대로 둔다. 줄은 저장소 · 묶음 · 파일 이름으로 이어 붙인 열쇠로 맞춘다.
    Set<String> selected = new HashSet<>();
    TreePath[] oldSelection = tree.getSelectionPaths();
    if (oldSelection != null) {
      for (TreePath path : oldSelection) selected.add(rowKey(path));
    }
    Set<String> collapsed = new HashSet<>();
    for (int row = 0; row < tree.getRowCount(); row++) {
      TreePath path = tree.getPathForRow(row);
      if (!tree.getModel().isLeaf(path.getLastPathComponent()) && !tree.isExpanded(path)) collapsed.add(rowKey(path));
    }
    DefaultMutableTreeNode root = new DefaultMutableTreeNode();
    // 저장소가 하나여도 저장소 줄을 두어 파일이 어느 저장소 것인지 보이게 한다.
    // 하나뿐인 저장소에 변경이 없으면 빈 트리로 두어 「변경 없음」 안내가 보이게 한다. 원격 확인에 실패했으면 빨간 줄을 보인다.
    // 원격 비교가 추적 브랜치를 비운 Repo 로 결과를 낼 수 있어(remoteCompare) 변경은 저장소 폴더로 맞춘다.
    for (Repo repo : repos) {
      DefaultMutableTreeNode repoNode = new DefaultMutableTreeNode(repo);
      addKindGroups(repoNode, changes.stream().filter(c -> c.repo().root().equals(repo.root())).toList());
      if (repos.size() == 1 && repoNode.getChildCount() == 0 && !repoErrors.containsKey(repo.root())) continue;
      root.add(repoNode);
    }
    tree.setModel(new DefaultTreeModel(root));
    TreeUtil.expandAll(tree);
    List<TreePath> reselect = new ArrayList<>();
    for (TreeNode node : Collections.list(root.preorderEnumeration())) {
      TreePath path = new TreePath(((DefaultMutableTreeNode) node).getPath());
      String key = rowKey(path);
      if (collapsed.contains(key)) tree.collapsePath(path);
      if (selected.contains(key)) reselect.add(path);
    }
    // 고른 파일이 남아 있으면 다시 고르고, 선택 알림이 비교 화면을 그 파일의 지금 내용으로 다시 그린다.
    // 고른 것이 없으면 첫 파일을 골라 비교 칸이 비지 않게 하고(시안), 파일이 하나도 없을 때만 안내 글을 둔다.
    if (reselect.isEmpty()) {
      TreePath first = firstChangePath(root);
      if (first != null) reselect.add(first);
    }
    if (reselect.isEmpty()) {
      diffPanel.setRequest(new MessageDiffRequest(SyncBundle.message("sync.diff.empty")));
      diffHead.setVisible(false);
    }
    else tree.setSelectionPaths(reselect.toArray(TreePath[]::new));
    updateButtons();
  }

  /** 트리에서 맨 위 파일 줄. 파일이 없으면 null. */
  private static TreePath firstChangePath(DefaultMutableTreeNode root) {
    for (TreeNode node : Collections.list(root.preorderEnumeration())) {
      DefaultMutableTreeNode n = (DefaultMutableTreeNode) node;
      if (n.getUserObject() instanceof Change) return new TreePath(n.getPath());
    }
    return null;
  }

  /** 트리 줄 하나의 열쇠: 맨 위부터 저장소 폴더 · 묶음 종류 · 「종류:경로」를 이어 붙인다. 다시 만든 트리에서 같은 줄을 찾는 데 쓴다. */
  private static String rowKey(TreePath path) {
    StringBuilder key = new StringBuilder();
    for (Object part : path.getPath()) {
      Object value = ((DefaultMutableTreeNode) part).getUserObject();
      if (value instanceof Repo r) key.append(r.root().getPath());
      else if (value instanceof Group g) key.append(g.kind());
      else if (value instanceof Folder f) key.append("dir:").append(f.path());
      else if (value instanceof Change c) key.append(c.kind()).append(':').append(c.path());
      key.append('\n');
    }
    return key.toString();
  }

  private void addKindGroups(DefaultMutableTreeNode parent, List<Change> source) {
    for (Kind kind : Kind.values()) {
      // 「나갈」 보기는 문서 보안으로 바뀐 파일도 나갈 변경 아래 따로 묶어 보인다.
      if (modeFilter != null && modeFilter != kind && !(modeFilter == Kind.OUTGOING && kind == Kind.SECURED)) continue;
      List<Change> ofKind = source.stream().filter(c -> c.kind() == kind).toList();
      if (ofKind.isEmpty()) continue;
      DefaultMutableTreeNode group = new DefaultMutableTreeNode(new Group(kind, ofKind.size()));
      if (byFolder) {
        // 상위 폴더별로 한 번 더 묶는다(폴더 이름 차례). 저장소 맨 위 파일은 「/」 줄 아래.
        Map<String, List<Change>> folders = new TreeMap<>();
        for (Change c : ofKind) {
          int slash = nameSlash(c.path());
          folders.computeIfAbsent(slash < 0 ? "" : c.path().substring(0, slash), k -> new ArrayList<>()).add(c);
        }
        for (Map.Entry<String, List<Change>> folder : folders.entrySet()) {
          DefaultMutableTreeNode folderNode = new DefaultMutableTreeNode(new Folder(folder.getKey()));
          for (Change c : folder.getValue()) folderNode.add(new DefaultMutableTreeNode(c));
          group.add(folderNode);
        }
      }
      else {
        for (Change c : ofKind) group.add(new DefaultMutableTreeNode(c));
      }
      parent.add(group);
    }
  }

  /** 고른 파일의 원격 버전(Git @{u} · SVN HEAD)과 내 작업본을 비교해 보여 준다. 한쪽에 없으면 빈 내용으로 비교한다. */
  private void showSelectedDiff() {
    if (!(tree.getLastSelectedPathComponent() instanceof DefaultMutableTreeNode node)
        || !(node.getUserObject() instanceof Change change)) {
      // 파일이 아닌 줄(저장소 · 묶음)은 마지막 비교를 그대로 두되, 그 저장소에 파일이 하나도 없으면(다 받았거나 올린 뒤) 지난 비교를 지운다.
      Object item = tree.getLastSelectedPathComponent() instanceof DefaultMutableTreeNode n ? n.getUserObject() : null;
      boolean anyLeft = false;
      for (Change c : changes) {
        if (!(item instanceof Repo repo) || c.repo().root().equals(repo.root())) anyLeft = true;
      }
      if (!anyLeft) {
        diffPanel.setRequest(new MessageDiffRequest(SyncBundle.message("sync.diff.empty")));
        diffHead.setVisible(false);
      }
      return;
    }
    Repo repo = change.repo();
    ApplicationManager.getApplication().executeOnPooledThread(() -> {
      byte[] remote;
      // 내가 새로 만든 파일 · 폴더 줄은 원격에 없으므로 묻지 않는다(git show 가 반드시 실패하고, svn cat 은 서버까지 간다).
      boolean onlyMine = change.path().endsWith("/") || change.kind() == Kind.OUTGOING && NEW_STATUSES.contains(change.status().trim());
      try {
        remote = onlyMine ? new byte[0]
                 : repo.vcs() == Vcs.GIT
                 ? gitBytes(repo.root(), "show", repo.remoteName() + ":" + change.path())
                 : runBytes(repo.root(), CMD_TIMEOUT_SEC, "svn", "cat", SVN_NO_PROMPT, "-r", "HEAD", svnPath(change.path()));
      }
      catch (IOException e) {
        // 원격에 없는 파일(원격에서 지운 파일)이면 빈 내용과 견준다. 다른 실패(서버 연결 · 시간 초과)를 「모두 새 파일」로 보이지 않게 안내만 한다.
        if (!containsAny(messageOf(e), NOT_ON_REMOTE)) {
          LOG.warn("비교할 원격 내용을 읽지 못함 [" + repo.root().getName() + "] " + change.path() + ": " + e.getMessage());
          String why = reason(messageOf(e));
          ApplicationManager.getApplication().invokeLater(() -> {
            if (tree.getLastSelectedPathComponent() instanceof DefaultMutableTreeNode now && change.equals(now.getUserObject())) {
              diffPanel.setRequest(new MessageDiffRequest(why));
              // 머리 줄이 앞서 고른 파일 이름으로 남지 않게 숨기고, 닫아 둔 비교 칸이면 안내가 보이게 연다.
              diffHead.setVisible(false);
              diffSide.setVisible(true);
            }
          }, ModalityState.nonModal(), project.getDisposed());
          return;
        }
        remote = new byte[0];
      }
      catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        return;
      }
      File local = new File(repo.root(), change.path());
      byte[] mine;
      try {
        mine = local.isFile() ? Files.readAllBytes(local.toPath()) : new byte[0];
      }
      catch (IOException e) {
        mine = new byte[0];
      }
      byte[] remoteBytes = remote;
      byte[] mineBytes = mine;
      ApplicationManager.getApplication().invokeLater(() -> {
        // 읽는 동안 다른 줄로 옮겼으면 늦게 온 이 파일 내용은 버린다(지금 고른 파일의 비교가 따로 온다).
        if (!(tree.getLastSelectedPathComponent() instanceof DefaultMutableTreeNode now) || !change.equals(now.getUserObject())) return;
        // 바이트로 넘겨 IDE 가 파일 인코딩(프로젝트 설정 · BOM)으로 읽게 한다. MS949 파일의 한글이 깨지지 않는다.
        FilePath path = VcsUtil.getFilePath(local, false);
        DiffContentFactory factory = DiffContentFactory.getInstance();
        try {
          // 머리 줄의 「파일 · 원격 ↔ 내 작업본」에 더해 양쪽 편집기 위에도 제목을 둔다. 왼쪽이 원격, 오른쪽이 내 작업본.
          diffPanel.setRequest(new SimpleDiffRequest(change.path(),
                                                     factory.createFromBytes(project, remoteBytes, path),
                                                     factory.createFromBytes(project, mineBytes, path),
                                                     SyncBundle.message("sync.diff.remote", repo.remoteName()),
                                                     SyncBundle.message("sync.diff.local")));
          diffTitle.clear();
          diffTitle.append(local.getName());
          diffTitle.append("   " + SyncBundle.message("sync.diff.title", repo.remoteName()), SimpleTextAttributes.GRAYED_ATTRIBUTES);
          diffHead.setVisible(true);
          diffSide.setVisible(true);
        }
        catch (IOException e) {
          diffPanel.setRequest(new MessageDiffRequest(messageOf(e)));
        }
      }, ModalityState.nonModal(), project.getDisposed());
    });
  }

  /** git 을 실행한다. 경로는 항상 따옴표 없이 UTF-8 그대로 받는다. */
  static String git(File dir, String... args) throws IOException, InterruptedException {
    return git(dir, CMD_TIMEOUT_SEC, args);
  }

  /** git 과 같고 시간 제한(초)만 따로 준다. 서버 · 작업본을 바꾸는 명령은 GIT_LONG_TIMEOUT_SEC 를 쓴다. */
  static String git(File dir, long timeoutSec, String... args) throws IOException, InterruptedException {
    return run(dir, timeoutSec, GIT, gitArgs(args));
  }

  /** git 과 같고 logins 의 인증을 더 넘긴다(GitRemoteAuth). logins 는 부른 쪽이 고른 값이다(빈 목록이면 넘길 값 없음, runBytes 참고). */
  static String gitWith(File dir, long timeoutSec, List<GitLogins.Login> logins, String... args) throws IOException, InterruptedException {
    // 같은 저장소의 원격 명령은 창 · 기능(동기화 · Merge Branches)이 달라도 하나씩 돌린다. 겹치면 같은 원격 추적 참조를 두고 cannot lock ref 로 실패한다.
    // ls-remote 는 참조를 바꾸지 않아 줄 세우지 않는다. 서버가 느릴 때 Merge Branches 의 목록 받기가 fetch 를 붙잡지 않게 한다.
    ReentrantLock lock = LS_REMOTE.equals(verb(args)) ? new ReentrantLock() : REMOTE_LOCKS.computeIfAbsent(dir.getCanonicalPath(), key -> new ReentrantLock());
    lock.lockInterruptibly();
    try {
      try {
        return new String(runBytes(dir, timeoutSec, logins, GIT, gitArgs(args)), StandardCharsets.UTF_8).replace("\r\n", "\n");
      }
      catch (IOException e) {
        // 어긋난 원격 추적 참조 하나만 지우고 한 번 더 한다. 원격 추적 참조는 서버 브랜치의 사본이라 다음 fetch 가 다시 만든다.
        String ref = refRace(messageOf(e));
        if (ref == null) throw e;
        LOG.info("어긋난 원격 추적 참조를 지우고 다시 실행: " + e.getMessage());
        runBytes(dir, CMD_TIMEOUT_SEC, List.of(), GIT, gitArgs("update-ref", "-d", ref));
        return new String(runBytes(dir, timeoutSec, logins, GIT, gitArgs(args)), StandardCharsets.UTF_8).replace("\r\n", "\n");
      }
    }
    finally {
      lock.unlock();
    }
  }

  /** root 에서 작업본을 바꾸는 일을 시작한다. 이미 그 저장소에서 다른 일이 돌면 IOException. 돌려준 열쇠로 endWork 를 꼭 부른다. */
  static String beginWork(File root) throws IOException {
    String key = root.getCanonicalPath();
    if (!WORKING.add(key)) throw new IOException(SyncBundle.message("sync.repo.working", root.getName()));
    return key;
  }

  static void endWork(String key) {
    WORKING.remove(key);
  }

  /**
   * root 의 작업본이 바뀌는 중인가: 이 창의 받기 · Merge Branches · Undo 등(beginWork)이 돌거나, git 이 색인을 잡고 있다(.git/index.lock,
   * IntelliJ 의 체크아웃 · 합치기 · 업데이트 포함). STALE_LOCK_MS 보다 오래된 잠금은 끊긴 git 이 남긴 것으로 보고 세지 않는다. EDT 에서도 부른다(파일 하나 확인).
   */
  static boolean changing(File root) {
    File lock = new File(new File(root, GIT_DIR), INDEX_LOCK);
    if (lock.isFile() && System.currentTimeMillis() - lock.lastModified() < STALE_LOCK_MS) return true;
    try {
      return WORKING.contains(root.getCanonicalPath());
    }
    catch (IOException e) {
      return false;
    }
  }

  /** 목록의 저장소 가운데 작업본이 바뀌는 중인 것이 있는가(changing). */
  private boolean anyChanging() {
    for (Repo repo : repos) {
      if (changing(repo.root())) return true;
    }
    return false;
  }

  /** git 오류가 지워도 되는 원격 추적 참조 때문이면(값 어긋남 · 대소문자만 다른 폴더를 막는 옛 참조) 지울 참조 이름, 아니면 null. */
  static String refRace(String message) {
    if (message == null) return null;
    for (Pattern pattern : List.of(REF_RACE, REF_BLOCKED)) {
      Matcher m = pattern.matcher(message);
      if (m.find()) return m.group(1);
    }
    return null;
  }

  /**
   * 오류 출력을 글로. svn 은 시스템 문자 집합(한글 윈도우는 CP949)으로 낸다. git 은 UTF-8 이지만 윈도우 시스템 오류 문구(FormatMessage,
   * 예: LoadLibraryExW() failed with: …)는 시스템 문자 집합으로 섞여 나온다. UTF-8 로 읽어 깨지는 바이트가 있으면 시스템 문자 집합으로 읽는다.
   */
  static String decodeError(byte[] bytes, String exe) {
    if (!GIT.equals(exe)) return new String(bytes, NATIVE_CHARSET);
    try {
      return StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString();
    }
    catch (java.nio.charset.CharacterCodingException notUtf8) {
      return new String(bytes, NATIVE_CHARSET);
    }
  }

  static boolean isGitAuthError(String message) {
    return message != null && containsAny(message, GIT_AUTH_ERRORS);
  }

  /** git 과 같고 표준 출력을 바이트 그대로 돌려준다. */
  static byte[] gitBytes(File dir, String... args) throws IOException, InterruptedException {
    return runBytes(dir, CMD_TIMEOUT_SEC, GIT, gitArgs(args));
  }

  private static String[] gitArgs(String... args) {
    // 전역 i18n.logOutputEncoding(예: cp949)이 있어도 커밋 메시지 · 작성자를 UTF-8 로 받는다.
    List<String> full = new ArrayList<>(List.of("-c", "core.quotepath=false", "-c", "i18n.logOutputEncoding=UTF-8"));
    full.addAll(List.of(args));
    return full.toArray(String[]::new);
  }

  /**
   * 띄울 git 의 경로. 윈도우에서 PATH 의 git.exe 가 Git 설치 폴더 안(cmd 등)에 있고 그 설치 폴더에 mingw64\bin\git.exe 가 있으면 그것을 바로 부른다.
   * 껍데기를 건너뛰면 git 을 띄울 때마다 프로세스 하나가 줄어든다(백신 검사가 있는 PC 에서 한 번에 0.5초 안팎).
   * PATH 에 git 이 없으면 설치본의 MinGit, 그것도 없으면 PATH 의 「git」(실행할 때 찾지 못했다는 오류가 난다).
   */
  static String gitExecutable(File dir) {
    // 설정 → 버전 관리 → Git 에서 고른 경로가 있으면 IntelliJ Git 과 같은 실행 파일을 쓴다. 「이 프로젝트에만」 경로가 먼저다.
    // 그 파일이 없어졌으면 다음 것으로 넘어간다.
    for (String saved : new String[]{projectGitPath(dir), savedGitPath()}) {
      // WSL 안의 git(\\wsl…)은 윈도우 프로세스로 띄울 수 없어 건너뛴다.
      if (saved == null || saved.isBlank() || saved.startsWith(WSL_PATH_PREFIX) || !new File(saved).isFile()) continue;
      if (!com.intellij.openapi.util.SystemInfo.isWindows) return saved;
      String real = realGitNextTo(new File(saved).getParentFile());
      return real != null ? real : saved;
    }
    String found = gitPath;
    if (found != null) return found;
    found = com.intellij.openapi.util.SystemInfo.isWindows
            ? findWindowsGit(System.getenv("PATH"), new File(PathManager.getHomePath(), BUNDLED_GIT))
            : GIT;
    gitPath = found;
    return found;
  }

  /** gitExecutable 의 윈도우 판단. path 는 null 일 수 있다. */
  static String findWindowsGit(String path, File bundled) {
    if (path != null) {
      for (String dir : path.split(File.pathSeparator)) {
        if (!new File(dir, GIT_EXE_NAME).isFile()) continue;
        String real = realGitNextTo(new File(dir));
        return real != null ? real : GIT;
      }
    }
    return bundled.isFile() ? bundled.getPath() : GIT;
  }

  /**
   * dir 이 든 저장소(dir 이 저장소 맨 위든 그 안쪽 폴더든, Git Log 의 모듈 폴더 등)를 가진 열린 프로젝트의 설정 → Git 「이 프로젝트에만」 경로.
   * 그런 프로젝트 · 경로가 없거나 IDE 밖(점검 main) · 닫는 중이라 못 읽으면 null.
   */
  private static String projectGitPath(File dir) {
    if (dir == null || ApplicationManager.getApplication() == null) return null;
    try {
      VirtualFile root = LocalFileSystem.getInstance().findFileByIoFile(dir);
      if (root == null) return null;
      for (Project open : ProjectManager.getInstance().getOpenProjects()) {
        if (open.isDisposed() || GitRepositoryManager.getInstance(open).getRepositoryForFileQuick(root) == null) continue;
        return GitVcsSettings.getInstance(open).getPathToGit();
      }
    }
    catch (RuntimeException e) {
      LOG.debug("프로젝트 Git 경로 설정 읽기 실패", e);
    }
    return null;
  }

  /** 설정 → Git 에서 고른 경로. IDE 밖(점검 main)이거나 IDE 를 닫는 중이라 설정을 못 읽으면 null. */
  private static String savedGitPath() {
    if (ApplicationManager.getApplication() == null) return null;
    try {
      return GitVcsApplicationSettings.getInstance().getSavedPathToGit();
    }
    catch (RuntimeException e) {
      LOG.debug("Git 경로 설정 읽기 실패", e);
      return null;
    }
  }

  /** git.exe 껍데기가 든 폴더(cmd · bin) 옆의 mingw64 · ucrt64 아래 진짜 git.exe 경로. dir 이 null 이거나 없으면 null. */
  static String realGitNextTo(File dir) {
    File parent = dir == null ? null : dir.getParentFile();
    if (parent == null) return null;
    for (String name : GIT_REAL_EXES) {
      File real = new File(parent, name);
      if (real.isFile()) return real.getPath();
    }
    return null;
  }

  /**
   * 설정 → 버전 관리 → Subversion 에서 고른 svn 파일이 있으면 그것, 없으면 설치본에 같이 넣은 svn.exe, 그것도 없으면 PATH 에서 찾을 「svn」.
   */
  static String svnExecutable() {
    String saved = savedSvnPath();
    if (saved != null && !saved.isBlank() && new File(saved).isFile()) return saved;
    // 이름만 적었으면(svn) IntelliJ 처럼 PATH 에서 찾는다. PATH 에 없을 때만 설치본 svn 을 쓴다(옛 설정에 남은 기본값 「svn」).
    if (saved != null && !saved.isBlank() && saved.indexOf('/') < 0 && saved.indexOf('\\') < 0) {
      File onPath = PathEnvironmentVariableUtil.findExecutableInPathOnAnyOS(saved);
      if (onPath != null) return onPath.getPath();
    }
    File bundled = new File(PathManager.getHomePath(), BUNDLED_SVN);
    return bundled.isFile() ? bundled.getPath() : VCS_NAME_SVN;
  }

  private static final String SVN_SETTINGS_CLASS = "org.jetbrains.idea.svn.SvnApplicationSettings";

  /**
   * 설정 → Subversion 의 명령줄 경로. Subversion 플러그인이 꺼져 있으면 그 클래스가 없어(선택 의존) null.
   * IDE 밖(점검 main) · 닫는 중이라 못 읽어도 null.
   */
  private static String savedSvnPath() {
    if (ApplicationManager.getApplication() == null) return null;
    try {
      // Subversion 플러그인 jar 없이도 컴파일되도록 이름으로 부른다(플랫폼 배포본에 svn4idea 가 없는 판이 있다).
      Class<?> settings = Class.forName(SVN_SETTINGS_CLASS);
      Object instance = settings.getMethod("getInstance").invoke(null);
      return (String) settings.getMethod("getCommandLinePath").invoke(instance);
    }
    catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
      LOG.debug("SVN 경로 설정 읽기 실패", e);
      return null;
    }
  }

  /**
   * 명령을 실행해 표준 출력(UTF-8)을 돌려준다. 0 이 아닌 종료 코드 · 시간 초과는 오류 메시지를 담은 IOException 으로 바꾼다.
   * 출력 · 오류를 모두 파일로 받아 버퍼가 차서 멈추지 않게 하고, 그래서 waitFor 의 시간 제한이 실제로 걸린다.
   * 시간 초과 · 중단(interrupt) 때는 프로세스와 그 자식(git 의 원격 연결 등)을 강제로 끝낸다.
   * 오류 출력은 git 은 UTF-8, svn 은 운영체제 문자셋으로 읽는다. svn 의 표준 출력이 필요한 곳은 --xml(UTF-8)로 받는다.
   */
  static String run(File dir, String exe, String... args) throws IOException, InterruptedException {
    return run(dir, CMD_TIMEOUT_SEC, exe, args);
  }

  /** run 과 같고 시간 제한(초)만 따로 준다. */
  static String run(File dir, long timeoutSec, String exe, String... args) throws IOException, InterruptedException {
    // 깨진 바이트가 있어도(이진 파일 · 다른 인코딩) 예외 대신 대체 문자로 읽는다.
    return new String(runBytes(dir, timeoutSec, exe, args), StandardCharsets.UTF_8).replace("\r\n", "\n");
  }

  /**
   * run 과 같고 표준 출력을 바이트 그대로 돌려준다(비교 창이 파일 인코딩으로 읽게).
   * 표준 입력은 바로 닫아, 자격 증명을 묻는 git 이 입력을 기다리며 시간 제한까지 멈추지 않고 곧바로 실패하게 한다.
   */
  static byte[] runBytes(File dir, long timeoutSec, String exe, String... args) throws IOException, InterruptedException {
    return runBytes(dir, timeoutSec, null, exe, args);
  }

  /**
   * runBytes 와 같고 git 에 logins 의 인증을 더 넘긴다. logins 가 null 이면 이 명령이 닿는 서버의 등록 값을 여기서 고르고(원격 주소를 git 으로 읽는다),
   * null 이 아니면 부른 쪽이 이미 고른 것이라 그대로 쓴다(빈 목록이면 넘길 값이 없다). 회사 PC 는 git 하나에 0.4초 안팎이라 같은 읽기를 두 번 하지 않는다.
   */
  private static byte[] runBytes(File dir, long timeoutSec, List<GitLogins.Login> logins, String exe, String... args) throws IOException, InterruptedException {
    // 읽기 · 조회는 JGit 으로 먼저 한다(git 을 띄우지 않아 보안 프로그램 검사 · libcurl 읽기가 없다). 맡지 않거나 실패하면 null 이라 아래 git 으로 간다.
    if (GIT.equals(exe)) {
      byte[] out = JGitRead.run(dir, timeoutSec, logins, args);
      if (out != null) return out;
    }
    // 서버에 닿는 git 은 git-remote-https 가 libcurl-4.dll 을 읽는다. 회사 PC 의 보안 프로그램(응용 프로그램 제어)이 여러 git 이 함께 뜰 때
    // 그 읽기를 가끔 막는다(LoadLibraryExW() failed). 서버에 닿기 전에 끝난 실패라 조금 쉬었다가 다시 해도 안전하다.
    // 다시 하는 실행은 한 번에 하나씩(LIBRARY_RETRY_SLOT), 서버 자리를 모두 잡고 혼자 돌려 여럿이 함께 DLL 을 읽다 또 막히지 않게 한다.
    for (int attempt = 1; ; attempt++) {
      boolean retry = attempt > 1;
      if (retry) LIBRARY_RETRY_SLOT.acquire();
      try {
        return runOnce(dir, timeoutSec, logins, retry, exe, args);
      }
      catch (IOException e) {
        if (attempt > LIBRARY_RETRIES || e.getMessage() == null || !GIT.equals(exe) || !GIT_REMOTE_VERBS.contains(verb(args)) || !containsAny(e.getMessage(), LIBRARY_LOAD_ERRORS)) throw e;
        LOG.warn("git 이 라이브러리를 읽지 못해 다시 실행(" + attempt + "/" + LIBRARY_RETRIES + ") [" + dir.getName() + "] " + e.getMessage());
        Thread.sleep(LIBRARY_RETRY_DELAY_MS * attempt);
      }
      finally {
        if (retry) LIBRARY_RETRY_SLOT.release();
      }
    }
  }

  /** runBytes 의 한 번 실행. alone 이면 서버 명령이 서버 자리(REMOTE_GIT_SLOTS)를 모두 잡아 다른 서버 명령과 함께 돌지 않는다. */
  private static byte[] runOnce(File dir, long timeoutSec, List<GitLogins.Login> logins, boolean alone, String exe, String... args)
    throws IOException, InterruptedException {
    List<String> command = new ArrayList<>(List.of(VCS_NAME_SVN.equals(exe) ? svnExecutable() : GIT.equals(exe) ? gitExecutable(dir) : exe));
    command.addAll(List.of(args));
    String label = exe + " " + verb(args);
    boolean limited = GIT.equals(exe) && !GIT_REMOTE_VERBS.contains(verb(args));
    long queued = System.currentTimeMillis();
    boolean remote = GIT.equals(exe) && GIT_REMOTE_VERBS.contains(verb(args));
    int remoteSlots = alone ? MAX_REMOTE_GIT_PROCESSES : 1;
    if (limited) LOCAL_GIT_SLOTS.acquire();
    if (remote) REMOTE_GIT_SLOTS.acquire(remoteSlots);
    long started = System.currentTimeMillis();
    long ran = -1;
    File outFile = null;
    File errFile = null;
    try {
      outFile = File.createTempFile("kinggura-sync", ".out");
      errFile = File.createTempFile("kinggura-sync", ".err");
      long launched = System.currentTimeMillis();
      ProcessBuilder builder = new ProcessBuilder(command).directory(dir).redirectOutput(outFile).redirectError(errFile);
      if (GIT.equals(exe)) {
        builder.environment().put(ENV_TERMINAL_PROMPT, "0");
        builder.environment().put(ENV_MESSAGE_LANGUAGE, MESSAGE_LANGUAGE_UNTRANSLATED);
        // 설정 → Git 로그인에 넣은 서버는 git 이 비밀번호 도우미를 띄우지 않게 인증을 미리 넘긴다. 서버에 닿는 명령에만 넘긴다.
        if (remote) {
          if (!lowSpeedConfigured(dir)) {
            builder.environment().putIfAbsent(ENV_LOW_SPEED_LIMIT, LOW_SPEED_LIMIT_BYTES);
            builder.environment().putIfAbsent(ENV_LOW_SPEED_TIME, LOW_SPEED_TIME_SEC);
          }
          // GitRemoteAuth 가 이 저장소 서버의 값을 골라 넘겼으면 그것만, 아니면(저장소를 모를 때 · Clone) 이 명령이 닿는 서버의 등록 값만 넘긴다.
          // Git 로그인을 하나도 등록하지 않았으면 넘길 값이 없어 원격 주소를 읽지 않는다(git config 하나를 아낀다).
          if (logins != null) builder.environment().putAll(GitLogins.env(logins, builder.environment()));
          else if (GitLogins.any()) builder.environment().putAll(GitLogins.env(GitRemoteAuth.configServers(dir, args).keySet(), builder.environment()));
        }
      }
      Process process = builder.start();
      process.getOutputStream().close();
      try {
        if (!process.waitFor(timeoutSec, TimeUnit.SECONDS)) {
          kill(process);
          throw new IOException(label + " 이(가) " + timeoutSec + "초 안에 끝나지 않아 멈췄습니다.");
        }
      }
      catch (InterruptedException e) {
        kill(process);
        throw e;
      }
      ran = System.currentTimeMillis() - launched;
      if (process.exitValue() != 0) {
        String err = decodeError(Files.readAllBytes(errFile.toPath()), exe).trim();
        String hint = GIT.equals(exe) && containsAny(err, GIT_AUTH_ERRORS) ? "\n" + SyncBundle.message("sync.git.auth") : "";
        throw new IOException(label + " 실패: " + (err.isEmpty() ? "종료 코드 " + process.exitValue() : err) + hint);
      }
      return Files.readAllBytes(outFile.toPath());
    }
    finally {
      // 강제로 끝낸 프로세스가 윈도우에서 아직 파일을 쥐고 있을 수 있다. 원래 예외를 덮지 않게 지우기 실패는 IDE 종료 때로 미룬다.
      if (outFile != null && !outFile.delete()) outFile.deleteOnExit();
      if (errFile != null && !errFile.delete()) errFile.deleteOnExit();
      if (limited) LOCAL_GIT_SLOTS.release();
      if (remote) REMOTE_GIT_SLOTS.release(remoteSlots);
      // 전체 = 임시 파일 만들기 · 실행 · 출력 읽기 · 지우기, 실행 = 프로세스만, 대기 = 로컬 git 자리 기다린 시간.
      if (TIME_LOG.isDebugEnabled()) {
        TIME_LOG.debug("[" + dir.getName() + "] " + label + " 전체 " + (System.currentTimeMillis() - started) + " ms, 실행 " + ran + " ms, 대기 "
                       + (started - queued) + " ms: " + String.join(" ", command));
      }
    }
  }

  /** 그냥 받지 못한 저장소를 넘길 곳: 받기 창 · Stash 하고 받기 · 충돌 창부터 · 넘기지 않고 이유만 보임. */
  enum PullFallback { DIALOG, UPDATE, RESOLVE, NONE }

  /** 받기 실패 글(error)로 넘길 곳을 고른다. 풀지 않은 충돌 → 덮어쓰기 → 갈라짐 차례로 보고, 어느 것도 아니면(서버 연결 · 인증 등) NONE. */
  static PullFallback pullFallback(String error) {
    if (containsAny(error, PULL_RESOLVE_ERRORS)) return PullFallback.RESOLVE;
    if (containsAny(error, PULL_UPDATE_ERRORS)) return PullFallback.UPDATE;
    if (containsAny(error, PULL_DIALOG_ERRORS)) return PullFallback.DIALOG;
    return PullFallback.NONE;
  }

  /** 예외의 메시지. 메시지가 없으면(null) 예외 이름을 돌려 오류 표시 · 맵에 null 이 들어가지 않게 한다. */
  static String messageOf(Throwable e) {
    return e.getMessage() != null ? e.getMessage() : e.toString();
  }

  /**
   * git · svn 오류 원문 → 한 줄 안내. 아는 실패(KNOWN_ERRORS · 로그인 필요)면 그 안내, 모르면 원문 첫 줄이다(우리 한국어 오류도 그대로 첫 줄).
   * 상태 줄 · 알림 첫 줄에 쓰고, 원문 전체는 「자세히」 창이나 idea.log 로 남긴다.
   */
  static String reason(String raw) {
    if (raw == null || raw.isBlank()) return "";
    if (containsAny(raw, GIT_AUTH_ERRORS)) return SyncBundle.message("sync.git.auth");
    for (Map.Entry<List<String>, String> known : KNOWN_ERRORS) {
      if (containsAny(raw, known.getKey())) return SyncBundle.message(known.getValue());
    }
    return raw.strip().lines().findFirst().orElse("");
  }

  /** 오류 창에 보일 글: 아는 실패면 안내(reason)를 위에 두고 원문을 아래에 붙인다. 모르는 실패는 원문 그대로. */
  static String explained(String raw) {
    String why = reason(raw);
    return raw == null || why.equals(raw.strip().lines().findFirst().orElse("")) ? String.valueOf(raw) : why + "\n\n" + raw;
  }

  /**
   * 사용자가 git 설정(http.lowSpeedLimit · http.lowSpeedTime)에 느린 연결 기준을 정해 두었는가. 환경값은 설정보다 앞서므로 정해 두었으면 넘기지 않는다.
   * git 을 띄우지 않고 사용자 설정 파일(~/.gitconfig · XDG)과 dir 의 .git/config 글에서 찾는다. 읽지 못한 파일은 없는 것으로 본다.
   */
  static boolean lowSpeedConfigured(File dir) {
    String home = System.getProperty("user.home");
    String xdg = System.getenv("XDG_CONFIG_HOME");
    List<File> files = new ArrayList<>();
    if (home != null) {
      files.add(new File(home, ".gitconfig"));
      files.add(new File(home, ".config/git/config"));
    }
    if (xdg != null && !xdg.isEmpty()) files.add(new File(xdg, "git/config"));
    files.add(new File(dir, ".git/config"));
    for (File file : files) {
      try {
        if (file.isFile() && Files.readString(file.toPath(), StandardCharsets.UTF_8).toLowerCase(Locale.ROOT).contains(LOW_SPEED_CONFIG)) return true;
      }
      catch (IOException | RuntimeException unreadable) {
        LOG.debug("git 설정 파일을 읽지 못함: " + file, unreadable);
      }
    }
    return false;
  }

  private static boolean containsAny(String text, List<String> parts) {
    for (String part : parts) if (text.contains(part)) return true;
    return false;
  }

  private static void kill(Process process) {
    for (ProcessHandle child : process.descendants().toList()) child.destroyForcibly();
    process.destroyForcibly();
  }

  /** 오류 메시지에 쓸 하위 명령 이름. git 의 "-c 키=값" · "--no-optional-locks" 같은 앞 옵션은 건너뛴다. */
  private static String verb(String[] args) {
    for (int i = 0; i < args.length; i++) {
      if (args[i].equals("-c")) i++;
      else if (!args[i].startsWith("-")) return args[i];
    }
    return "";
  }
}
