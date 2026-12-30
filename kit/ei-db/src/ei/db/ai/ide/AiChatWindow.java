package ei.db.ai.ide;

import com.intellij.codeInsight.daemon.impl.DaemonCodeAnalyzerEx;
import com.intellij.icons.AllIcons;
import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.openapi.vcs.changes.ChangeListManager;
import com.intellij.ide.AppLifecycleListener;
import com.intellij.ide.DataManager;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.ActionGroup;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonShortcuts;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.application.WriteIntentReadAction;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.SelectionModel;
import com.intellij.openapi.fileChooser.FileChooser;
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.fileEditor.FileEditorManagerEvent;
import com.intellij.openapi.fileEditor.FileEditorManagerListener;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.IndexNotReadyException;
import com.intellij.openapi.options.ShowSettingsUtil;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ProjectFileIndex;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.openapi.util.Computable;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowFactory;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiImportStatementBase;
import com.intellij.psi.PsiJavaCodeReferenceElement;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiManager;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.ui.AnimatedIcon;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.awt.RelativePoint;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextArea;
import com.intellij.ui.components.TextComponentEmptyText;
import com.intellij.ui.components.panels.NonOpaquePanel;
import com.intellij.ui.content.Content;
import com.intellij.ui.content.ContentFactory;
import com.intellij.util.ThrowableRunnable;
import com.intellij.util.concurrency.AppExecutorUtil;
import com.intellij.util.ui.ColorIcon;
import com.intellij.util.ui.EmptyIcon;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.NamedColorUtil;
import com.intellij.util.ui.UIUtil;
import com.intellij.util.ui.update.Activatable;
import com.intellij.util.ui.update.UiNotifyConnector;
import com.intellij.ui.JBColor;
import com.intellij.ui.scale.JBUIScale;
import ei.db.DbConfig;
import ei.db.DbKind;
import ei.db.DbSessions;
import ei.db.DbSettings;
import ei.db.EiDbBundle;
import ei.db.Notify;
import ei.db.ai.AiChat;
import ei.db.ai.AiColumns;
import ei.db.ai.AiCuts;
import ei.db.ai.AiDig;
import ei.db.ai.AiEngine;
import ei.db.ai.AiGpus;
import ei.db.ai.AiGaps;
import ei.db.ai.AiItems;
import ei.db.ai.AiImages;
import ei.db.ai.AiLines;
import ei.db.ai.AiKeep;
import ei.db.ai.AiLinks;
import ei.db.ai.AiMarkdown;
import ei.db.ai.AiParts;
import ei.db.ai.AiPick;
import ei.db.ai.AiPrompt;
import ei.db.ai.AiRetry;
import ei.db.ai.AiReuse;
import ei.db.ai.AiRules;
import ei.db.ai.AiNames;
import ei.db.ai.AiNote;
import ei.db.ai.AiSource;
import ei.db.ai.AiSpots;
import ei.db.ai.AiSql;
import ei.db.ai.AiSuspects;
import ei.db.ai.AiThoughts;
import ei.db.ai.AiTokens;
import ei.db.ai.AiWork;
import ei.db.ai.app.WrapFlow;
import ei.db.bench.DbErrors;
import ei.db.console.ConsoleRun;
import ei.db.front.AiEdits;
import ei.db.front.FrontLinks;
import ei.db.front.Plan;
import ei.db.front.PullLog;
import ei.db.mybatis.AnswerApply;
import ei.db.mybatis.AnswerLinks;
import ei.db.mybatis.AnswerLoss;
import ei.db.mybatis.AnswerMerge;
import ei.db.mybatis.AnswerNew;
import ei.db.mybatis.AnswerNulls;
import ei.db.mybatis.AnswerWhole;
import ei.db.mybatis.ChatFlow;
import ei.db.mybatis.ChatTables;
import ei.db.mybatis.MapperDoc;
import ei.db.mybatis.MapperFiles;
import ei.db.mybatis.MapperPart;
import ei.db.mybatis.MyBatisRunDialog;
import ei.db.mybatis.PlanRun;
import ei.db.mybatis.SourceFinder;
import ei.db.mybatis.SourceShare;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.concurrency.CancellablePromise;

import javax.swing.*;
import javax.swing.text.DefaultEditorKit;
import java.awt.*;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * 「AI 대화」 도구 창: AI 도우미 폴더의 엔진(llama-server)과 대화한다. 엔진은 도우미 프로그램과 같이 쓴다.
 * 「현재 파일」을 켜면 보고 있는 파일(고른 글이 있으면 그것)과, 자바면 import 한 프로젝트 클래스 · 짝 매퍼 XML,
 * Vue · JS · TS 면 import 한 프로젝트 안 파일을 질문에 붙인다.
 * 「소스 찾기」를 켜면 프로젝트 소스 색인(AiSourceService)에서 질문과 관련 있는 조각을 찾아 같이 보내고, 보낸 파일을 대화에 적는다.
 * 규칙 파일(AiRules: 공통 · 이 프로젝트)은 매번 지시문 뒤에 붙인다.
 * 다른 화면(오류 설명 · 충돌 설명 · 매퍼 점검)은 askExternal 로 정해진 글과 질문을 보낸다.
 * 창을 열어도 엔진을 켜지 않는다(보내기 · ▶ 를 눌렀거나, 켜진 채 모델을 바꿨을 때만).
 */
public final class AiChatWindow extends JPanel implements Disposable {
  public static final String ID = "ei.db.AiChat";
  static final String HOME_KEY = "ei.db.ai.home";
  private static final int DOT = 8;
  private static final Icon DRAFT_ON = dot(JBUI.CurrentTheme.IconBadge.SUCCESS);
  private static final Icon DRAFT_OFF = dot(NamedColorUtil.getInactiveTextColor());
  private static final Logger LOG = Logger.getInstance(AiChatWindow.class);
  private static final String[] RULES_EXTENSIONS = {"md", "txt"};
  static final String MODEL_KEY = "ei.db.ai.model";
  private static final String SOURCE_KEY = "ei.db.ai.source";
  private static final String PLAN_KEY = "ei.db.ai.plan";
  /** 「지금 상태」 로 보내는 에러 · 파일 이름 수. */
  private static final int STATE_ERRORS = 10;
  private static final int STATE_FILES = 12;
  /** 계획을 세울 때 이름을 알려 주는 파일 수. */
  private static final int FAMILY = 30;
  /** 찾아 보내는 소스 글 길이(글자): 현재 파일 · 고른 글을 같이 보낼 때와 아닐 때. 엔진 글 칸(64k 토큰) 안에 들게. */
  private static final int SOURCE_LIMIT = 40_000;
  private static final int SOURCE_LIMIT_WITH_FILE = 20_000;
  /** 소스 찾기 낱말로 쓰는 붙인 글(오류 · 충돌)의 앞부분 길이(글자). */
  private static final int SEARCH_HEAD = 6_000;
  /** 없던 화면 · 기능을 만들어 달라는 말. */
  private static final String NEW_SCREEN = "(?:새|신규) (?:화면|기능|테이블|메뉴|API)|(?:화면|기능|메뉴|페이지|API|CRUD|게시판)(?:을|를|도)?\\s*(?:하나\\s*)?(?:만들|개발|생성)|CRUD";
  private static final Pattern NEW_FEATURE = Pattern.compile("새로(?!\\s*고침|\\s*\\S*지\\s*(?:말|않))|신규|" + NEW_SCREEN);
  private static final String PLAN_AGAIN = "계획에 맞지 않는 곳이 있다.";
  /** 소스 색인을 다시 훑는 간격(바뀐 파일만 다시 읽는다). */
  private static final long SOURCE_REFRESH_MILLIS = 60_000;
  /** 현재 파일이 import 한(같은 패키지에서 쓰는) 파일을 보내는 수. */
  private static final int CLASS_COUNT = 20;
  /** 자바 · 매퍼를 보며 물어도 화면까지 봐야 하는 말. */
  private static final Pattern SCREEN = Pattern.compile("(?i)화면|프론트|프런트|vue|react|칼럼|컬럼|필드|항목|추가|그리드|버튼|팝업|흐름|나오|보이|보여");
  /** 새 기능이 본뜰 것으로 따라가 보는 화면 수. */
  private static final int SAMPLES = 3;
  /** 답에 적힌 이름의 파일이 이보다 많으면 원본으로 보지 않는다. */
  private static final int SAME_NAME = 5;
  /** 이어지는 파일을 따라가는 물어본 파일 수. */
  private static final int FLOW_STARTS = 3;
  /** AI 가 고른 파일에서 따라가는 것의 수와, 거기서 이어지는 파일을 보내는 수. 나머지는 이름만 알려 AI 가 달라고 한다. */
  private static final int PICK_STARTS = 8;
  private static final int FLOW_FILES = 12;
  /** AI 가 고른 파일들을 처음 보낼 때 적어도 쓰는 자리(글자). */
  private static final int CHOSEN_LEAST = 50_000;
  /** 거기에 더해, 고른 화면이 쓰는 그리드 · 팝업을 보내는 수. */
  private static final int SCREEN_PARTS = 6;
  /** 원본과 달라진 답을 다시 고치게 하는 수. */
  private static final int FIXES = 2;
  /** 관련된 소스를 다 보라고 하면 요청이 이만큼인 것처럼 넉넉히 따라간다. */
  private static final int WIDE = 4;
  /** 알림에 이름을 적는 파일 수. */
  private static final int NOTICE_FILES = 3;
  /** 답의 이름을 프로젝트 전체에서 찾아보는 수. */
  private static final int LINK_LOOKUPS = 40;
  /** 같이 보낼 프런트 파일 확장자. 확장자 없는 import 경로에 이 차례로 붙여 본다. */
  private static final List<String> FRONT_EXTS = List.of("vue", "ts", "js", "tsx", "jsx", "mjs", "cjs");
  private static final String SRC_DIR = "src";
  /** 이 파일이면 include · 스크립트 · 태그 파일을 따라간다. */
  private static final List<String> PAGE_FILES = List.of("jsp", "jspf", "jspx", "tag", "tagx", "html", "htm");
  /** JSP · HTML 에서 따라가 같이 보낼 파일. */
  private static final List<String> PAGE_EXTS = List.of("jsp", "jspf", "jspx", "tag", "tagx", "html", "htm", "js", "mjs", "cjs");
  /** 웹 뿌리(/ 로 시작하는 경로의 시작): WEB-INF 를 가진 폴더, 또는 이 이름의 폴더. */
  private static final String WEB_INF = "WEB-INF";
  private static final List<String> WEB_ROOT_NAMES = List.of("webapp", "WebContent", "static", "public");
  private static final String STATIC_DIR = "static";
  /** 줄여 묶은 라이브러리 파일(jquery.min.js 따위)은 보내지 않는다. */
  private static final String MIN_MARK = ".min.";
  /** import 별칭(paths · baseUrl)을 읽는 설정 파일, 앞의 것부터. */
  private static final List<String> ALIAS_CONFIGS = List.of("jsconfig.json", "tsconfig.json");
  /** 질문 필드의 처음 줄 수와, 커질 수 있는 창 높이의 비율. */
  private static final int INPUT_ROWS = 2;
  private static final double INPUT_SHARE = 0.4;
  /** 엔진을 켜는 동안 쥐는 자물쇠. */
  private static final Object STARTING = new Object();
  private static final double GB = 1024.0 * 1024 * 1024;
  /** 앞 대화 요약의 길이(글자). */
  private static final int MEMO_LIMIT = 4_000;
  /** 엔진을 이 IDE 가 켰는지. IDE 를 끌 때 그때만 끈다. */
  static final AtomicBoolean STARTED_HERE = new AtomicBoolean();
  /** 남는 카드의 작은 AI 를 이 IDE 가 썼는지. */
  static final AtomicBoolean HELPER_HERE = new AtomicBoolean();

  private static final String EFFORT_KEY = "ei.db.ai.effort";
  /** 뒤에 모델 파일 이름을 붙인다. */
  private static final String EFFORTS_KEY = "ei.db.ai.levels.";
  private static final String DEFAULT_EFFORT = "high";
  /** 이 프로젝트에서 고른 접속 id. 「DB 안 씀」 이면 NO_DB, 고른 적이 없으면 빈 글. */
  private static final String DB_KEY = "ei.db.ai.connection";
  private static final String NO_DB = "none";
  /** 테이블과 견줄 답의 코드. */
  private static final Set<String> SQL_CODES = Set.of("xml", "sql");
  /** DB 를 읽는 동안 「멈추기」 를 다시 보는 간격. */
  private static final long DB_POLL_MILLIS = 200;

  private final Project project;
  private final AiChip effortButton = AiChip.button("", AllIcons.General.ChevronDown, EiDbBundle.message("ai.effort.tip"), this::pickEffort);
  private final AiChip withFile = AiChip.attachment(EiDbBundle.message("ai.with.file.tip"), true);
  private final AiChip withSource = AiChip.toggle(EiDbBundle.message("ai.with.source"), EiDbBundle.message("ai.with.source.tip"),
                                                  PropertiesComponent.getInstance().getBoolean(SOURCE_KEY, true));
  /** 모델이 한 번에 읽는 글에서 지금까지 쓴 양. 누르면 모델 · 토큰 · 설정 창이 뜬다. */
  private final TokenRing tokens = new TokenRing(this::showUsage);
  /** 마지막 질문에 보낸 파일들. */
  private List<AiParts.Part> sentParts = List.of();
  private final AiChip modelButton = AiChip.button("", AllIcons.General.ChevronDown, EiDbBundle.message("ai.model"), this::pickModel);
  private final AiChip dbButton = AiChip.button("", AllIcons.General.ChevronDown, EiDbBundle.message("ai.db.tip"), this::pickDb);
  /** 켜진 엔진의 보조 모델: 같이 켜졌으면 녹색 점, 빠졌으면 회색 점. */
  private final JBLabel draftInfo = new JBLabel(EiDbBundle.message("ai.draft"));
  private final AiChip engineButton = AiChip.button("", AllIcons.Actions.Execute, EiDbBundle.message("ai.engine.on"), this::switchEngine);
  private final AiChip.Send send = new AiChip.Send();
  private final AiChip planMode = AiChip.toggle(EiDbBundle.message("ai.with.plan"), EiDbBundle.message("ai.with.plan.tip"), PropertiesComponent.getInstance().getBoolean(PLAN_KEY));
  private final AiChip actMode = AiChip.toggle(EiDbBundle.message("ai.with.act"), EiDbBundle.message("ai.with.act.tip"), !planMode.isSelected());
  /** 상태 한 줄. 비었을 때도 자리를 지켜 질문 상자가 움직이지 않는다. */
  private final JBLabel status = new JBLabel(" ");
  private final AiTranscript transcript;
  private final JBTextArea input = new JBTextArea(INPUT_ROWS, 1);
  /** 고른 모델 파일. 없으면 null. 아래 넷은 화면 스레드에서만 읽고 쓴다. */
  private Path model;
  /** 켜져 있는 엔진의 모델 파일 이름. 꺼져 있으면 null. */
  private String runningModel;
  /** 켜져 있는 엔진의 보조 모델. 없거나 모르면 null. */
  private AiEngine.Drafted drafted;
  /** 엔진을 켜거나 끄는 중. */
  private boolean switching;
  /** 모델 메뉴를 열려고 그래픽 카드를 읽는 중(그동안 또 누르면 메뉴를 두 번 열지 않는다). */
  private boolean readingCards;
  /** 답을 받는 중. */
  private boolean busy;
  private final List<AiChat.Message> history = new ArrayList<>();
  /** history 의 질문 → 소스를 붙여 보낸 그대로의 글. */
  private final Map<AiChat.Message, String> withSources = Collections.synchronizedMap(new IdentityHashMap<>());
  /** 지금 묻는 질문을 보낸 그대로의 글. 끝에 붙이는 답하는 방법은 뺀다. */
  private volatile String asked = "";
  /** history 의 앞 memoTo 개를 요약한 글. */
  private String memo = "";
  private int memoTo;
  /** 앞 답의 쿼리가 쓴 테이블(쿼리가 없었으면 앞 질문에 보낸 것). 「거기에 납기일도」 처럼 테이블을 말하지 않은 다음 질문에 쓴다. 화면 스레드에서만 읽고 쓴다. */
  private List<String> lastTables = List.of();
  /** 앞 답으로 고쳤지만 아직 파일에 넣지 않은 글들. */
  private volatile List<Draft> drafts = List.of();
  /** 앞 답들이 새로 만든다고 한 파일들. */
  private volatile List<AnswerApply.Made> created = List.of();
  /** 다음 질문에 붙일 그림. 보낸 뒤 비운다(대화 기록에는 글만 남긴다). */
  private final List<String> images = new ArrayList<>();
  private final AiPics picsRow = new AiPics(FlowLayout.LEFT);
  private final AtomicBoolean stop = new AtomicBoolean();
  /** 질문에 붙일 것을 찾는 일. */
  private CancellablePromise<?> reading;
  /** 이 대화에 마지막으로 적은 규칙 파일 알림. 같은 알림을 질문마다 되풀이하지 않는다. */
  private volatile List<String> rulesNotices = List.of();
  /** 답을 받는 중인 차례. 화면 스레드에서만 읽고 쓴다. 없으면 null. */
  private AiTranscript.Turn turn;
  /** 실행할 수 있는 마지막 계획. 없으면 null. 아래 셋은 화면 스레드에서만 읽고 쓴다. */
  private PlanCard card;
  private final ChatFlow chatFlow;
  /** 그 계획이 history 에 있는 자리. */
  private int cardAt;
  /** 그 계획대로 고쳐 적용한 파일을 AI 에게 알리는 글. 적용한 것이 없으면 빈 글. */
  private String cardApplied = "";
  /** 계획을 실행하기 전에 끝났을 때(엔진을 못 켬) 카드를 돌려놓는 일. */
  private Runnable afterPlan;
  /** 답이 끝나면 이어서 바뀔 코드를 만들 카드. */
  private PlanCard autoRun;
  /** 계획을 세우며 주고받은 말. 계획을 실행할 때 같이 보낸다. */
  private final List<String> planTalk = new ArrayList<>();
  /** 앞 질문에서 고른 파일들과 찾은 차례. 「진행」 처럼 이어서 하는 말에 다시 쓴다. */
  private volatile AiPick.Result lastPick = AiPick.Result.NONE;
  /** lastPick 이 AI 가 직접 찾아 읽은 파일들인가. 그러면 이어지는 파일을 더 붙이지 않는다. */
  private volatile boolean dug;
  /** 「공통 …」 이라고 한 대화가 끝날 때까지 이 폴더들 안에서만 찾는다. 비었으면 모두. */
  private volatile List<Path> scope = List.of();
  /** 어느 화면인지 되물은 질문. 답을 받으면 비운다. */
  private volatile Choice choice;

  /** 한 건씩 나눠 묻고 있는 요청들과, 마지막으로 나눠 물은 것(「2번 다시」 · 「진행」 에 쓴다). */
  private volatile Batch batch;
  private Batch batched;

  /** picks: 건마다 고른 파일들, reviewed: 앞에서 검토한 것을 고치는 차례인가, end: 다 묻고 난 대화의 길이. */
  private static final class Batch {
    final List<AiItems.Ask> asks;
    final List<String> pics;
    final boolean source;
    final boolean planning;
    final boolean reviewed;
    final List<AiPick.Result> picks = new ArrayList<>();
    int at;
    /** 첫 건을 묻기 전의 대화 길이. */
    int from;
    /** 이번 건을 묻기 전의 대화 길이. 늘지 않았으면 답을 받지 못한 것이다. */
    int asked;
    int end = -1;

    Batch(List<AiItems.Ask> asks, List<String> pics, boolean source, boolean planning, boolean reviewed) {
      this.asks = asks;
      this.pics = pics;
      this.source = source;
      this.planning = planning;
      this.reviewed = reviewed;
    }
  }

  private record Choice(String question, List<AiPick.File> screens, List<String> pics, boolean planning) {}

  private AiChatWindow(Project project) {
    super(new BorderLayout());
    this.project = project;
    chatFlow = new ChatFlow(project);
    transcript = new AiTranscript(project, this::put, this::runSelects, suggestions());
    Disposer.register(this, transcript);
    add(transcript.component(), BorderLayout.CENTER);
    add(inputBox(), BorderLayout.SOUTH);
    project.getMessageBus().connect(this).subscribe(FileEditorManagerListener.FILE_EDITOR_MANAGER, new FileEditorManagerListener() {
      @Override public void selectionChanged(@NotNull FileEditorManagerEvent event) { updateFile(); }
    });
    updateFile();
    loadModels();
    updateButtons();
    new UiNotifyConnector.Once(this, new Activatable() {
      @Override public void showNotify() {
        refreshEngine();
        // 첫 질문이 기다리지 않게 미리 인덱싱한다.
        if (withSource.isSelected() && home() != null) ApplicationManager.getApplication().executeOnPooledThread(() -> warmUp());
      }
    });
  }

  /** 대화가 비었을 때: 열린 파일로 바로 묻는 질문들. */
  private JComponent suggestions() {
    JBLabel title = new JBLabel(EiDbBundle.message("ai.empty.title"), SwingConstants.CENTER);
    title.setFont(JBFont.h3());
    JPanel row = new NonOpaquePanel(new WrapFlow(FlowLayout.CENTER, JBUI.scale(6), JBUI.scale(6)));
    row.add(suggestion("ai.ask.explain", AiPrompt.FILE_EXPLAIN_QUESTION));
    row.add(suggestion("ai.ask.bug", AiPrompt.FILE_BUG_QUESTION));
    row.add(suggestion("ai.ask.query", AiPrompt.FILE_QUERY_QUESTION));
    row.add(suggestion("ai.ask.comment", AiPrompt.FILE_COMMENT_QUESTION));
    row.add(AiChip.outlined(EiDbBundle.message("ai.ask.pull"), () -> {
      if (!busy) start(EiDbBundle.message("ai.ask.pull"), AiPrompt.PULL_QUESTION, null, false, false);
    }));
    JPanel p = new NonOpaquePanel(new BorderLayout(0, JBUI.scale(10)));
    p.setBorder(JBUI.Borders.emptyTop(40));
    p.add(title, BorderLayout.NORTH);
    p.add(row, BorderLayout.CENTER);
    return p;
  }

  private AiChip suggestion(String key, String question) {
    String label = EiDbBundle.message(key);
    return AiChip.outlined(label, () -> {
      if (busy) return;
      if (FileEditorManager.getInstance(project).getSelectedTextEditor() == null) {
        setStatus(EiDbBundle.message("ai.no.file"));
        return;
      }
      withFile.setSelected(true);
      start(label, question, null, false, false);
    });
  }

  /** 질문 상자: 글이 늘면 창 높이의 INPUT_SHARE 까지 커지고, 아래 줄에 그림 · 모델 · 엔진 · 같이 보낼 것과 보내기. 상자 밑에 상태 한 줄. */
  private JComponent inputBox() {
    input.setFont(JBFont.label());
    // 커서가 있어도 글을 쓰기 전까지 안내를 보인다.
    TextComponentEmptyText.setupPlaceholderVisibility(input);
    input.setLineWrap(true);
    input.setWrapStyleWord(true);
    input.setOpaque(false);
    input.setBorder(JBUI.Borders.empty(4, 6));
    JBScrollPane scroll = new JBScrollPane(input) {
      @Override
      public Dimension getPreferredSize() {
        Dimension d = super.getPreferredSize();
        int rows = input.getFontMetrics(input.getFont()).getHeight() * INPUT_ROWS + JBUI.scale(8);
        d.height = Math.max(rows, Math.min(input.getPreferredSize().height, (int)(AiChatWindow.this.getHeight() * INPUT_SHARE)));
        return d;
      }
    };
    scroll.setBorder(JBUI.Borders.empty());
    scroll.setOpaque(false);
    scroll.getViewport().setOpaque(false);
    scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);

    modelButton.setHorizontalTextPosition(SwingConstants.LEADING);
    effortButton.setHorizontalTextPosition(SwingConstants.LEADING);
    dbButton.setHorizontalTextPosition(SwingConstants.LEADING);
    withSource.addActionListener(e -> PropertiesComponent.getInstance().setValue(SOURCE_KEY, withSource.isSelected(), true));
    ButtonGroup modes = new ButtonGroup();
    modes.add(planMode);
    modes.add(actMode);
    planMode.addActionListener(e -> modeChanged());
    actMode.addActionListener(e -> modeChanged());
    modeChanged();
    // 글이 자주 바뀌는 파일 이름을 뒤에 두어 앞의 버튼 자리가 움직이지 않는다.
    JPanel sends = new AiChip.Row(4);
    sends.add(AiChip.button("", AllIcons.General.Add, EiDbBundle.message("ai.image.tip"), this::pickImage));
    sends.add(withSource);
    sends.add(dbButton);
    sends.add(withFile);
    AiChip.Row runs = new AiChip.Row(4);
    runs.add(planMode);
    runs.add(actMode);
    runs.add(modelButton);
    runs.add(tokens.chip());
    draftInfo.setBorder(JBUI.Borders.emptyRight(4));
    runs.add(draftInfo);
    runs.add(engineButton);
    runs.add(effortButton);
    runs.last(send);
    updateImageInfo();
    JPanel bar = new NonOpaquePanel(new AiTranscript.Stack(3));
    bar.setBorder(JBUI.Borders.empty(3, 4));
    bar.add(picsRow);
    bar.add(sends);
    bar.add(runs);

    JPanel box = new AiChip.Box(new BorderLayout(), JBColor.lazy(UIUtil::getTextFieldBackground)) {
      @Override Color line() { return input.isFocusOwner() ? JBUI.CurrentTheme.Focus.focusColor() : JBColor.border(); }
    };
    box.setBorder(JBUI.Borders.empty(4));
    box.add(scroll, BorderLayout.CENTER);
    box.add(bar, BorderLayout.SOUTH);
    input.addFocusListener(new FocusAdapter() {
      @Override public void focusGained(FocusEvent e) {
        box.repaint();
        updateDb();
        refreshEngine();
      }
      @Override public void focusLost(FocusEvent e) { box.repaint(); }
    });
    input.getDocument().addDocumentListener(new DocumentAdapter() {
      @Override protected void textChanged(@NotNull javax.swing.event.DocumentEvent e) { box.revalidate(); }
    });

    status.setFont(JBFont.small());
    status.setForeground(NamedColorUtil.getInactiveTextColor());
    status.setBorder(JBUI.Borders.empty(4, 6, 0, 6));
    JPanel p = new NonOpaquePanel(new BorderLayout());
    p.setBorder(JBUI.Borders.empty(4, 10, 8, 10));
    p.add(box, BorderLayout.CENTER);
    p.add(status, BorderLayout.SOUTH);

    // IDE 의 붙여넣기보다 먼저 받아야 그림이 붙는다.
    DumbAwareAction.create(e -> paste()).registerCustomShortcutSet(CommonShortcuts.getPaste(), input);
    bind(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "ai.send", this::ask);
    bind(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, KeyEvent.CTRL_DOWN_MASK), "ai.send", this::ask);
    input.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, KeyEvent.SHIFT_DOWN_MASK), DefaultEditorKit.insertBreakAction);
    send.addActionListener(e -> {
      if (busy) halt();
      else ask();
    });
    return p;
  }

  private void modeChanged() {
    PropertiesComponent.getInstance().setValue(PLAN_KEY, planMode.isSelected());
    input.getEmptyText().setText(EiDbBundle.message(planMode.isSelected() ? "ai.input.hint.plan" : "ai.input.hint"));
    input.repaint();
  }

  private void bind(KeyStroke key, String name, Runnable run) {
    input.getInputMap().put(key, name);
    input.getActionMap().put(name, new AbstractAction() {
      @Override public void actionPerformed(java.awt.event.ActionEvent e) { run.run(); }
    });
  }

  private void paste() {
    try {
      String img = AiImages.fromClipboard();
      if (img == null) input.paste();
      else addImage(img);
    }
    catch (IOException ex) {
      setStatus(ex.getMessage());
    }
  }

  /** 새 대화: 받는 중인 답은 멈추고, 새 대화의 기록에 넣지 않는다. */
  private void clear() {
    halt();
    turn = null;
    history.clear();
    withSources.clear();
    memo = "";
    memoTo = 0;
    if (card != null) card.retire();
    card = null;
    planTalk.clear();
    tokens.show(AiTokens.NONE);
    sentParts = List.of();
    lastPick = AiPick.Result.NONE;
    batch = null;
    transcript.part("");
    batched = null;
    dug = false;
    scope = List.of();
    choice = null;
    drafts = List.of();
    created = List.of();
    lastTables = List.of();
    images.clear();
    updateImageInfo();
    transcript.clear();
    rulesNotices = List.of();
    input.requestFocusInWindow();
  }

  /** 「현재 파일」 버튼에 에디터에 열린 파일 이름을 보인다. */
  private void updateFile() {
    Editor editor = project.isDisposed() ? null : FileEditorManager.getInstance(project).getSelectedTextEditor();
    VirtualFile f = editor == null ? null : FileDocumentManager.getInstance().getFile(editor.getDocument());
    withFile.setText(f == null ? EiDbBundle.message("ai.with.file") : f.getName());
    withFile.setIcon(f == null ? null : f.getFileType().getIcon());
  }

  /** 모델 · 엔진 · 보내기 버튼을 지금 상태에 맞춘다. */
  private void updateButtons() {
    modelButton.setText(home() == null ? EiDbBundle.message("ai.folder")
                                       : model == null ? EiDbBundle.message("ai.model.empty") : AiEngine.shortName(model.getFileName().toString()));
    modelButton.setEnabled(!busy && !switching);
    effortButton.setText(EiDbBundle.message("ai.effort", effortLabel(effort())));
    boolean on = runningModel != null;
    draftInfo.setVisible(on && !switching && drafted != null);
    if (drafted != null) {
      boolean used = drafted.why() == null;
      draftInfo.setIcon(used ? DRAFT_ON : DRAFT_OFF);
      draftInfo.setForeground(used ? UIUtil.getLabelForeground() : NamedColorUtil.getInactiveTextColor());
      String tip = used ? EiDbBundle.message(drafted.card().isEmpty() ? "ai.draft.on" : "ai.draft.on.card", drafted.file(), drafted.card()) : EiDbBundle.message("ai.draft.off", drafted.file(), drafted.why());
      draftInfo.setToolTipText("<html>" + StringUtil.escapeXmlEntities(tip).replace("\n", "<br>") + "</html>");
      draftInfo.getAccessibleContext().setAccessibleName(tip);
    }
    Icon icon = switching ? AnimatedIcon.Default.INSTANCE : on ? AllIcons.Actions.Suspend : AllIcons.Actions.Execute;
    engineButton.setIcon(icon);
    engineButton.setDisabledIcon(switching ? icon : null);
    engineButton.setToolTipText(switching ? EiDbBundle.message("ai.engine.starting") : EiDbBundle.message(on ? "ai.engine.off" : "ai.engine.on"));
    engineButton.setEnabled(!switching && (on || !busy && model != null));
    updateDb();
    send.showStop(busy, EiDbBundle.message(busy ? "ai.stop" : "ai.send"));
    if (card != null) card.refresh();
    revalidate();
  }

  /** 모델 · 그래픽 카드 목록을 열고, 고르면 바로 바꾼다. 엔진이 켜져 있으면 고른 모델로 다시 켠다. 폴더를 정하지 않았으면 폴더부터 고른다. */
  private void pickModel() {
    if (home() == null) {
      chooseHome();
      return;
    }
    List<Path> models = loadModels();
    if (models.isEmpty() || readingCards) return;
    readingCards = true;
    ApplicationManager.getApplication().executeOnPooledThread(() -> {
      List<AiGpus.Gpu> cards = AiGpus.cards();
      AiGpus.Choice choice = AiGpus.choice();
      String helper = helperText(cards);
      ApplicationManager.getApplication().invokeLater(() -> {
        readingCards = false;
        if (modelButton.isShowing() && modelButton.isEnabled()) showModels(models, cards, choice, helper);
      });
    });
  }

  /** 남는 카드에서 커밋 문구 · 주석을 맡는 작은 AI. 남는 카드가 없으면 null. */
  private String helperText(List<AiGpus.Gpu> cards) {
    try {
      Path home = home();
      AiEngine.Running running = AiEngine.running().orElse(null);
      Path big = home == null ? null : running == null ? model : home.resolve(AiEngine.MODELS).resolve(running.model());
      AiGpus.Gpu card = big == null ? null : AiGpus.spare(cards, running == null ? AiGpus.plan(cards, big, null) : AiGpus.usedCards(cards, running));
      if (card == null) return null;
      AiEngine.Running on = AiEngine.runningHelper().orElse(null);
      Path small = on == null ? AiEngine.helperModel(home, big, card) : null;
      return on != null ? EiDbBundle.message("ai.helper.on", AiEngine.shortName(on.model()), card.name())
           : small != null ? EiDbBundle.message("ai.helper.ready", AiEngine.shortName(small.getFileName().toString()), card.name())
           : EiDbBundle.message("ai.helper.none", card.name());
    }
    catch (IOException e) {
      return null;
    }
  }

  /** 모델 · 쓴 토큰을 보이는 작은 창. 모델 바꾸기 · 보낸 소스 · 설정으로 이어진다. */
  private void showUsage(boolean keyboard) {
    List<UsagePopup.Row> rows = new ArrayList<>();
    if (modelButton.isEnabled()) rows.add(new UsagePopup.Row(EiDbBundle.message(home() == null ? "ai.usage.folder" : "ai.usage.model"), this::pickModel));
    if (sentParts.stream().anyMatch(p -> p.path() != null)) rows.add(new UsagePopup.Row(EiDbBundle.message("ai.usage.sent"), this::showSent));
    rows.add(new UsagePopup.Row(EiDbBundle.message("ai.usage.settings"), () -> {
      ShowSettingsUtil.getInstance().showSettingsDialog(project, AiSettings.Page.class);
      if (!busy && !switching) loadModels();
    }));
    String engine = effortButton.getText() + " · " + EiDbBundle.message(switching ? "ai.usage.starting" : runningModel == null ? "ai.usage.off" : "ai.usage.on");
    UsagePopup.show(tokens.chip(), modelButton.getText(), engine, tokens.now(), tokens.soon(), rows, keyboard);
  }

  /** 마지막 질문에 보낸 소스를 큰 것부터 보이고, 고르면 연다. */
  private void showSent() {
    List<AiParts.Part> parts = new ArrayList<>(sentParts);
    if (parts.isEmpty()) return;
    List<String> labels = AiParts.labels(parts);
    Map<AiParts.Part, String> names = new IdentityHashMap<>();
    for (int k = 0; k < parts.size(); k++) names.put(parts.get(k), labels.get(k));
    parts.sort(Comparator.comparingInt((AiParts.Part p) -> p.text().length()).reversed());
    DefaultActionGroup menu = new DefaultActionGroup();
    menu.addSeparator(EiDbBundle.message("ai.tokens.sent"));
    for (AiParts.Part p : parts) {
      if (p.path() == null) continue;
      AnAction item = DumbAwareAction.create(e -> {
        VirtualFile f = LocalFileSystem.getInstance().findFileByNioFile(p.path());
        if (f != null) FileEditorManager.getInstance(project).openFile(f, true);
      });
      item.getTemplatePresentation().setText(EiDbBundle.message("ai.tokens.file", names.get(p), p.text().length()), false);
      menu.add(item);
    }
    popup(menu, tokens.chip());
  }

  private void showModels(List<Path> models, List<AiGpus.Gpu> cards, AiGpus.Choice choice, String helper) {
    DefaultActionGroup menu = new DefaultActionGroup();
    for (Path m : models) {
      AnAction item = DumbAwareAction.create(e -> useModel(m));
      item.getTemplatePresentation().setText(AiEngine.shortName(m.getFileName().toString()), false);
      item.getTemplatePresentation().setIcon(m.equals(model) ? AllIcons.Actions.Checked : EmptyIcon.ICON_16);
      menu.add(item);
    }
    addCards(menu, cards, choice);
    if (helper != null) {
      menu.addSeparator(EiDbBundle.message("ai.helper"));
      menu.add(cardItem(helper, false, null));
    }
    popup(menu, modelButton);
  }

  /** 그래픽 카드마다 쓰는 메모리. 카드가 둘 이상이거나 고른 카드가 있으면 어느 카드를 쓸지 고른다. */
  private void addCards(DefaultActionGroup menu, List<AiGpus.Gpu> cards, AiGpus.Choice choice) {
    if (cards.isEmpty()) return;
    menu.addSeparator(EiDbBundle.message("ai.gpu"));
    if (cards.size() == 1 && choice.id().equals(AiGpus.AUTO)) {
      menu.add(cardItem(cardText("ai.gpu.info", cards.get(0)), false, null));
      return;
    }
    menu.add(cardItem(EiDbBundle.message("ai.gpu.auto"), choice.id().equals(AiGpus.AUTO), new AiGpus.Choice(AiGpus.AUTO, "")));
    boolean found = choice.id().equals(AiGpus.AUTO) || choice.id().equals(AiGpus.ALL);
    for (AiGpus.Gpu g : cards) {
      boolean on = g.uuid().equals(choice.id());
      found |= on;
      menu.add(cardItem(cardText("ai.gpu.only", g), on, new AiGpus.Choice(g.uuid(), g.name())));
    }
    if (!found) menu.add(cardItem(EiDbBundle.message("ai.gpu.gone", choice.name()), true, null));
    menu.add(cardItem(EiDbBundle.message("ai.gpu.all", cards.size()), choice.id().equals(AiGpus.ALL), new AiGpus.Choice(AiGpus.ALL, "")));
  }

  private static String cardText(String key, AiGpus.Gpu g) {
    return EiDbBundle.message(key, g.name(), g.used() / GB, g.total() / GB);
  }

  /** choice 가 null 이면 보이기만 하는 줄. */
  private AnAction cardItem(String text, boolean on, AiGpus.Choice choice) {
    AnAction item = new DumbAwareAction() {
      @Override public void actionPerformed(@NotNull AnActionEvent e) { useCards(choice); }
      @Override public void update(@NotNull AnActionEvent e) { e.getPresentation().setEnabled(choice != null); }
      @Override public @NotNull ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.BGT; }
    };
    item.getTemplatePresentation().setText(text, false);
    item.getTemplatePresentation().setIcon(on ? AllIcons.Actions.Checked : EmptyIcon.ICON_16);
    return item;
  }

  /** 고른 카드를 기억하고, 켜져 있는 엔진이 다른 카드를 쓰고 있으면 다시 켠다. */
  private void useCards(AiGpus.Choice choice) {
    if (busy || switching) return;
    input.requestFocusInWindow();
    switching = true;
    updateButtons();
    ApplicationManager.getApplication().executeOnPooledThread(() -> {
      boolean restart = false;
      String failed = null;
      AiEngine.Running running = AiEngine.running().orElse(null);
      try {
        AiGpus.choose(choice);
        Path home = home();
        restart = running != null && home != null && AiGpus.needsRestart(home.resolve(AiEngine.MODELS).resolve(running.model()), running);
      }
      catch (IOException e) {
        failed = e.getMessage();
      }
      boolean again = restart;
      String text = failed;
      ApplicationManager.getApplication().invokeLater(() -> {
        switching = false;
        showEngine(running, text);
        if (again) startEngine(true, null);
      });
    });
  }

  private void useModel(Path m) {
    if (busy || switching) return;
    input.requestFocusInWindow();
    model = m;
    PropertiesComponent.getInstance().setValue(MODEL_KEY, m.getFileName().toString());
    updateButtons();
    if (runningModel != null && !runningModel.equals(m.getFileName().toString())) startEngine(null);
  }

  private String savedDb() { return PropertiesComponent.getInstance(project).getValue(DB_KEY, ""); }

  private void saveDb(DbConfig c) {
    PropertiesComponent.getInstance(project).setValue(DB_KEY, c == null ? NO_DB : c.id);
    updateDb();
  }

  /** 고른 접속. 고른 적이 없고 등록한 접속이 운영이 아닌 것 하나뿐이면 그것. 정할 수 없으면 null. */
  private DbConfig db() {
    String saved = savedDb();
    if (saved.equals(NO_DB)) return null;
    DbConfig c = DbSettings.getInstance().find(saved);
    List<DbConfig> all = DbSettings.getInstance().connections();
    return c != null ? c : all.size() == 1 && !all.get(0).production ? all.get(0) : null;
  }

  /** 등록한 접속이 있는데 아직 고른 적이 없다(고른 접속을 지웠을 때도). */
  private boolean dbUndecided() { return db() == null && !savedDb().equals(NO_DB) && !DbSettings.getInstance().connections().isEmpty(); }

  /** 접속 버튼을 지금 상태에 맞춘다. 등록한 접속이 없으면 숨긴다. */
  private void updateDb() {
    DbConfig c = db();
    dbButton.setText(c != null ? c.name : EiDbBundle.message(dbUndecided() ? "ai.db.pick" : "ai.db.none"));
    dbButton.setVisible(!DbSettings.getInstance().connections().isEmpty());
  }

  private void pickDb() {
    DefaultActionGroup menu = new DefaultActionGroup();
    DbConfig now = db();
    for (DbConfig c : DbSettings.getInstance().connections()) menu.add(dbItem(MyBatisRunDialog.connectionLabel(c), c, now != null && now.id.equals(c.id)));
    menu.addSeparator();
    menu.add(dbItem(EiDbBundle.message("ai.db.none"), null, savedDb().equals(NO_DB)));
    popup(menu, dbButton);
  }

  private AnAction dbItem(String text, DbConfig c, boolean on) {
    AnAction item = DumbAwareAction.create(e -> {
      saveDb(c);
      input.requestFocusInWindow();
    });
    item.getTemplatePresentation().setText(text, false);
    item.getTemplatePresentation().setIcon(on ? AllIcons.Actions.Checked : EmptyIcon.ICON_16);
    return item;
  }

  /** 어느 접속을 쓸지 묻고 기억한다. withNone 이면 「DB 안 씀」 도 고를 수 있다. 취소했거나 「DB 안 씀」 이면 null. */
  private DbConfig askDb(boolean withNone) {
    List<DbConfig> all = DbSettings.getInstance().connections();
    if (all.isEmpty()) return null;
    List<String> names = new ArrayList<>();
    if (withNone) names.add(EiDbBundle.message("ai.db.none"));
    // 처음 골라 둘 것: 운영이 아닌 첫 접속.
    int first = -1;
    for (DbConfig c : all) {
      if (first < 0 && !c.production) first = names.size();
      names.add(MyBatisRunDialog.connectionLabel(c));
    }
    int i = Messages.showChooseDialog(project, EiDbBundle.message(withNone ? "ai.db.ask" : "ai.db.ask.run"), EiDbBundle.message("ai.title"), null, names.toArray(new String[0]), names.get(Math.max(first, 0)));
    if (i < 0) return null;
    DbConfig c = withNone ? i == 0 ? null : all.get(i - 1) : all.get(i);
    saveDb(c);
    return c;
  }

  /** 답의 조회 쿼리를 고른 접속에서 실행해 결과 창에 보인다. 매퍼 XML 이면 「쿼리 실행」 창을 연다(select 가 여럿이면 고르게 한다). */
  private void runSelects(String code, JComponent button) {
    DbConfig c = db();
    if (c == null) c = askDb(false);
    if (c == null) return;
    List<String> sqls = AiSql.selects(code);
    if (!sqls.isEmpty()) {
      ConsoleRun.runSelects(project, c, sqls);
      return;
    }
    PropertiesComponent.getInstance(project).setValue(MyBatisRunDialog.CONNECTION_KEY, c.id);
    VirtualFile open = currentFile();
    ReadAction.nonBlocking(() -> {
        VirtualFile f = MapperFiles.of(project, code, open);
        return f == null ? "" : MapperFiles.text(f);
      })
      .expireWith(this)
      .finishOnUiThread(ModalityState.defaultModalityState(), current -> runMapper(code, current.isEmpty() ? null : current, button))
      .submit(AppExecutorUtil.getAppExecutorService());
  }

  /** current: 답이 고친 매퍼의 지금 글. 있으면 창에서 답의 쿼리와 견줄 수 있다. */
  private void runMapper(String code, String current, JComponent button) {
    String mapper = MapperPart.whole(code, current);
    List<MapperDoc.Node> selects = MapperPart.selects(MapperDoc.parse(mapper));
    if (selects.size() == 1) MyBatisRunDialog.openAnswer(project, mapper, current, selects.get(0).start);
    if (selects.size() < 2) return;
    DefaultActionGroup menu = new DefaultActionGroup();
    for (MapperDoc.Node s : selects) {
      AnAction item = DumbAwareAction.create(e -> MyBatisRunDialog.openAnswer(project, mapper, current, s.start));
      item.getTemplatePresentation().setText(s.attr("id"), false);
      menu.add(item);
    }
    popup(menu, button);
  }

  /** 고른 모델이 받는 생각 단계들. 엔진을 켠 적이 없는 모델이면 켜고 끄기만. */
  private List<String> efforts() {
    String levels = model == null ? "" : PropertiesComponent.getInstance().getValue(EFFORTS_KEY + model.getFileName(), "");
    return levels.isEmpty() ? List.of(AiChat.OFF, AiChat.ON) : List.of(levels.split(","));
  }

  /** 저장해 둔 단계. 이 모델이 받지 않는 단계면 가장 가까운 것(끔이면 가장 얕은 단계, 켬이면 high, 단계가 없으면 ON). */
  private String effort() {
    String saved = PropertiesComponent.getInstance().getValue(EFFORT_KEY, AiChat.OFF);
    List<String> all = efforts();
    if (all.contains(saved)) return saved;
    if (saved.equals(AiChat.OFF)) return all.get(0);
    return all.contains(DEFAULT_EFFORT) ? DEFAULT_EFFORT : all.get(all.size() - 1);
  }

  private static String effortLabel(String effort) {
    return effort.equals(AiChat.OFF) ? EiDbBundle.message("ai.effort.off") : effort.equals(AiChat.ON) ? EiDbBundle.message("ai.effort.on") : effort;
  }

  private void pickEffort() {
    DefaultActionGroup menu = new DefaultActionGroup();
    String now = effort();
    for (String one : efforts()) {
      AnAction item = DumbAwareAction.create(e -> {
        PropertiesComponent.getInstance().setValue(EFFORT_KEY, one, AiChat.OFF);
        updateButtons();
        input.requestFocusInWindow();
      });
      item.getTemplatePresentation().setText(effortLabel(one), false);
      item.getTemplatePresentation().setIcon(one.equals(now) ? AllIcons.Actions.Checked : EmptyIcon.ICON_16);
      menu.add(item);
    }
    popup(menu, effortButton);
  }

  /** 켜진 모델이 받는 생각 단계를 읽어 둔다. */
  private void readEfforts(AiEngine.Running r) {
    ApplicationManager.getApplication().executeOnPooledThread(() -> {
      String levels = String.join(",", AiEngine.efforts(r.port()));
      if (levels.isEmpty()) return;
      ApplicationManager.getApplication().invokeLater(() -> {
        PropertiesComponent.getInstance().setValue(EFFORTS_KEY + r.model(), levels);
        updateButtons();
      });
    });
  }

  private static void popup(DefaultActionGroup menu, JComponent at) {
    JBPopupFactory.getInstance()
      .createActionGroupPopup(null, menu, DataManager.getInstance().getDataContext(at), JBPopupFactory.ActionSelectionAid.SPEEDSEARCH, true)
      .show(new RelativePoint(at, new Point(0, 0)));
  }

  private void switchEngine() {
    if (switching) return;
    if (runningModel == null) {
      startEngine(null);
      return;
    }
    if (busy) halt();
    switching = true;
    updateButtons();
    ApplicationManager.getApplication().executeOnPooledThread(() -> {
      try {
        AiEngine.stop();
        STARTED_HERE.set(false);
        engineIs(null, EiDbBundle.message("ai.engine.stopped"));
      }
      catch (IOException ex) {
        setStatus(ex.getMessage());
        engineIs(AiEngine.running().orElse(null), null);
      }
    });
  }

  /** 엔진을 켜거나 끄는 일이 끝났다. running 이 null 이면 꺼진 상태, text 가 null 이면 상태 줄은 그대로. */
  private void engineIs(AiEngine.Running running, String text) {
    ApplicationManager.getApplication().invokeLater(() -> {
      switching = false;
      showEngine(running, text);
    });
  }

  private void showEngine(AiEngine.Running running, String text) {
    runningModel = running == null ? null : running.model();
    drafted = running == null ? null : AiEngine.drafted(running);
    Path home = home();
    if (running != null && home != null) {
      Path file = home.resolve(AiEngine.MODELS).resolve(running.model());
      if (Files.isRegularFile(file)) model = file;
    }
    if (text != null) showStatus(text);
    if (running != null) readEfforts(running);
    updateButtons();
  }

  private static Icon dot(Color color) { return JBUIScale.scaleIcon(new ColorIcon(DOT, DOT, DOT, DOT, color, false, DOT)); }

  private static String on(AiEngine.Running r) {
    AiEngine.Drafted d = AiEngine.drafted(r);
    return EiDbBundle.message("ai.engine.on.status", AiGpus.label(r)) + (d == null || d.why() != null ? "" : " · " + EiDbBundle.message("ai.engine.draft") + (d.card().isEmpty() ? "" : " (" + d.card() + ")"));
  }

  /** 도우미 프로그램이나 다른 프로젝트 창이 켜고 끈 엔진을 버튼에 맞춘다. */
  private void refreshEngine() {
    if (busy || switching) return;
    ApplicationManager.getApplication().executeOnPooledThread(() -> {
      AiEngine.Running r = AiEngine.running().orElse(null);
      ApplicationManager.getApplication().invokeLater(() -> {
        if (busy || switching || (r == null ? runningModel == null : r.model().equals(runningModel) && Objects.equals(AiEngine.drafted(r), drafted))) return;
        showEngine(r, r == null ? EiDbBundle.message("ai.engine.off.status") : on(r));
      });
    });
  }

  private void pickImage() {
    VirtualFile f = FileChooser.chooseFile(FileChooserDescriptorFactory.createSingleFileDescriptor()
                                             .withExtensionFilter(EiDbBundle.message("ai.image"), "png", "jpg", "jpeg", "gif", "bmp"), project, null);
    if (f == null) return;
    try {
      addImage(AiImages.fromFile(f.toNioPath()));
    }
    catch (IOException | UnsupportedOperationException e) {
      setStatus(e.getMessage());
    }
  }

  /** 켜진 엔진의 모델에 그림 읽기 보조 파일이 있는가. */
  static boolean readsImages(AiEngine.Running engine) throws IOException {
    Path home = home();
    return home != null && AiEngine.visionFile(home.resolve(AiEngine.MODELS).resolve(engine.model())) != null;
  }

  private void addImage(String dataUrl) {
    images.add(dataUrl);
    updateImageInfo();
  }

  private void updateImageInfo() {
    picsRow.show(images, at -> {
      images.remove(at);
      updateImageInfo();
    });
  }

  static Path home() {
    String saved = PropertiesComponent.getInstance().getValue(HOME_KEY);
    if (saved != null && AiEngine.isHome(Path.of(saved))) return Path.of(saved);
    return AiEngine.rememberedHome();
  }

  private void chooseHome() {
    VirtualFile dir = FileChooser.chooseFile(FileChooserDescriptorFactory.createSingleFolderDescriptor(), project, null);
    if (dir == null) return;
    Path p = dir.toNioPath();
    if (!AiEngine.isHome(p)) {
      Messages.showErrorDialog(project, EiDbBundle.message("ai.folder.invalid", p.toString()), EiDbBundle.message("ai.title"));
      return;
    }
    PropertiesComponent.getInstance().setValue(HOME_KEY, p.toString());
    AiAvailability.folderChanged();
    loadModels();
  }

  /** models 폴더를 다시 읽고, 고른 모델이 없어졌으면 저장해 둔 것이나 첫 모델로 바꾼다. */
  private List<Path> loadModels() {
    Path home = home();
    List<Path> models = List.of();
    if (home == null) showStatus(EiDbBundle.message("ai.folder.none"));
    else {
      try {
        models = AiEngine.models(home);
        if (models.isEmpty()) showStatus(EiDbBundle.message("ai.model.none"));
      }
      catch (IOException e) {
        showStatus(e.getMessage());
      }
    }
    if (!models.contains(model)) {
      model = models.isEmpty() ? null : models.get(0);
      String saved = PropertiesComponent.getInstance().getValue(MODEL_KEY);
      for (Path m : models) if (m.getFileName().toString().equals(saved)) model = m;
    }
    updateButtons();
    return models;
  }

  /** 엔진을 켜고(켜져 있으면 그대로) then 을 백그라운드에서 잇는다. 화면 스레드에서 부른다. */
  private void startEngine(Runnable then) {
    startEngine(false, then);
  }

  /** restart 면 같은 모델이 켜져 있어도 끄고 다시 켠다. */
  private void startEngine(boolean restart, Runnable then) {
    Path home = home();
    Path chosen = model;
    if (home == null || chosen == null) {
      String why = EiDbBundle.message(home == null ? "ai.folder.none" : "ai.model.none");
      setStatus(why);
      onTurn(t -> t.error(why));
      finishAsk();
      return;
    }
    String name = chosen.getFileName().toString();
    switching = restart || !name.equals(runningModel);
    updateButtons();
    new Task.Backgroundable(project, EiDbBundle.message("ai.engine.starting"), true) {
      @Override public void run(@NotNull ProgressIndicator indicator) {
        try {
          // ▶ 를 누르고 바로 질문을 보내도 엔진을 두 번 켜지 않는다.
          synchronized (STARTING) {
            boolean already = !restart && AiEngine.running().filter(r -> r.model().equals(name)).isPresent();
            if (!already) {
              String warn = AiEngine.memoryWarning(chosen);
              if (warn != null && !confirm(warn)) {
                onTurn(t -> t.note(EiDbBundle.message("ai.stopped")));
                engineIs(AiEngine.running().orElse(null), null);
                finishAsk();
                return;
              }
            }
            AiEngine.Running r = AiEngine.start(home, chosen, restart, text -> {
              indicator.setText(text);
              setStatus(text);
            });
            if (!already) {
              STARTED_HERE.set(true);
              String missing = AiGpus.missing(r);
              if (missing != null) Notify.warning(project, missing);
            }
            engineIs(r, on(r));
          }
          // 답을 받는 동안까지 「엔진 켜는 중」 이 남지 않게 따로 돌린다.
          if (then != null) ApplicationManager.getApplication().executeOnPooledThread(then);
        }
        catch (IOException | RuntimeException e) {
          if (e instanceof RuntimeException) LOG.warn("엔진을 켜지 못했습니다", e);
          engineIs(AiEngine.running().orElse(null), EiDbBundle.message("ai.engine.failed"));
          ApplicationManager.getApplication().invokeLater(() -> {
            if (turn != null) turn.error(AiChat.why(e));
            else transcript.error(AiChat.why(e));
          });
          finishAsk();
          AiAvailability.afterStartFailed(project);
        }
        catch (InterruptedException e) {
          Thread.currentThread().interrupt();
          engineIs(null, EiDbBundle.message("ai.engine.off.status"));
          finishAsk();
        }
      }
    }.queue();
  }

  private boolean confirm(String text) {
    boolean[] yes = {false};
    ApplicationManager.getApplication().invokeAndWait(() -> yes[0] = Messages.showYesNoDialog(
      project, text + "\n\n" + EiDbBundle.message("ai.memory.go"), EiDbBundle.message("ai.title"), null) == Messages.YES);
    return yes[0];
  }

  private void ask() {
    String question = input.getText().strip();
    if (question.isEmpty() || busy) return;
    input.setText("");
    start(question, question, null, withSource.isSelected(), planMode.isSelected());
  }

  /**
   * 다른 화면에서 정해진 글(context)과 질문을 보낸다. shown 은 대화에 질문으로 보이는 짧은 글.
   * search 가 false 면 context 에 소스가 다 들어 있어 「소스 찾기」가 켜져 있어도 더 찾지 않는다.
   * 이미 답을 받는 중이면 보내지 않고 알린다. 화면 스레드에서 부른다.
   */
  void askExternal(String shown, String question, String context, boolean search) {
    if (busy) {
      setStatus(EiDbBundle.message("ai.busy"));
      return;
    }
    start(shown, question, context, search && withSource.isSelected(), false);
  }

  /** given 이 null 이면 「현재 파일」 버튼에 따라 편집기 글을 붙이고, 아니면 given 을 붙인다. planning 이면 고쳐 달라는 말에 코드를 쓰지 않고 계획을 세운다. */
  private void start(String shown, String question, String given, boolean source, boolean planning) {
    Choice asked = choice;
    choice = null;
    List<AiPick.File> screens = asked == null || given != null ? List.of() : AiPick.answered(question, asked.screens);
    if (!screens.isEmpty()) {
      List<String> paths = new ArrayList<>();
      for (AiPick.File f : screens) paths.add(f.relative());
      if (images.isEmpty()) images.addAll(asked.pics);
      // 고른 화면을 파일 이름으로 적은 질문이 된다.
      begin(shown, asked.question + "\n대상 화면: " + String.join(", ", paths), null, source, asked.planning);
    }
    else if (given != null || !source || !batched(question, planning)) begin(shown, question, given, source, planning);
  }

  /** 저마다 다른 잘못을 여러 건 적었으면 한 건씩 묻기 시작한다. 한 번에 물을 질문이면 false. */
  private boolean batched(String question, boolean planning) {
    // 질문에 번호로 답한 글을 여러 건의 요청으로 나누지 않는다.
    if (answering(history)) return false;
    Batch old = batched != null && batched.end <= history.size() ? batched : null;
    if (old != null && Plan.goes(question) && old.end == history.size()) {
      boolean reviewed = true;
      for (AiItems.Ask a : old.asks) reviewed &= Plan.explains(a.question(), true);
      if (reviewed && !planning) {
        List<AiItems.Ask> fixes = new ArrayList<>();
        for (AiItems.Ask a : old.asks) fixes.add(new AiItems.Ask(a.no(), a.text(), a.text() + "\n" + REVIEWED));
        batch = new Batch(List.copyOf(fixes), old.pics, old.source, false, true);
        batch.picks.addAll(old.picks);
      }
      else lastPick = joined(old.picks);
    }
    else {
      List<AiItems.Ask> asks = planning && !Plan.explains(question, false) ? List.of() : AiItems.apart(question);
      if (!asks.isEmpty()) batch = new Batch(asks, List.copyOf(images), true, planning, false);
      else if (old != null) {
        List<AiPick.Result> told = new ArrayList<>();
        for (int no : AiItems.told(question)) if (no >= 1 && no <= old.picks.size()) told.add(old.picks.get(no - 1));
        if (!told.isEmpty()) lastPick = joined(told);
      }
    }
    if (batch == null) return false;
    next();
    return true;
  }

  private static final String REVIEWED = "앞에서 검토한 대로 고쳐줘";

  /** 나눠 물을 다음 한 건을 묻는다. 앞 건의 소스는 자리를 비우려고 뺀다. */
  private void next() {
    Batch b = batch;
    AiItems.Ask a = b.asks.get(b.at);
    b.asked = history.size();
    if (b.at == 0) b.from = history.size();
    lastPick = b.reviewed ? b.picks.get(b.at) : AiPick.Result.NONE;
    withSources.clear();
    // 답을 기다리며 새로 붙인 사진은 다음 질문의 것이다.
    List<String> mine = List.copyOf(images);
    images.clear();
    images.addAll(b.pics);
    transcript.part(EiDbBundle.message("ai.batch.part", b.at + 1, b.asks.size()));
    begin(EiDbBundle.message("ai.batch", b.at + 1, b.asks.size(), a.text()), a.question(), null, b.source, b.planning);
    if (b.at > 0) images.addAll(mine);
    updateImageInfo();
  }

  /** 한 건이 끝났다. 멈췄거나 답을 받지 못했으면 남은 것을 입력 칸에 돌려놓는다. */
  private void stepped() {
    Batch b = batch;
    if (b == null) return;
    if (history.size() > b.asked) {
      if (b.reviewed) b.picks.set(b.at, lastPick);
      else b.picks.add(lastPick);
      b.at++;
    }
    boolean go = history.size() > b.asked && !stop.get();
    if (go && b.at < b.asks.size()) {
      next();
      return;
    }
    batch = null;
    transcript.part("");
    b.end = history.size();
    if (b.at == b.asks.size()) batched = b;
    else if (input.getText().isBlank()) {
      input.setText(AiItems.joined(b.asks.subList(b.at, b.asks.size())));
      setStatus(EiDbBundle.message("ai.batch.left", b.asks.size() - b.at));
    }
  }

  private static AiPick.Result joined(List<AiPick.Result> picks) {
    Map<Path, AiPick.File> files = new LinkedHashMap<>();
    List<AiWork.Found> found = List.of();
    for (AiPick.Result p : picks) {
      for (AiPick.File f : p.files()) files.putIfAbsent(f.path(), f);
      found = AiPick.merged(found, p.found());
    }
    return new AiPick.Result(List.copyOf(files.values()), List.of(), false, "", found);
  }

  private void begin(String shown, String question, String given, boolean source, boolean planning) {
    // 사용자가 카드에서 고친 계획을 두고 이야기한다.
    if (card != null && cardAt < history.size()) history.set(cardAt, AiChat.Message.assistant(card.plan.text() + cardApplied));
    // 고쳐 달라는 말이 없으면 Plan 이어도 글로만 답한다.
    boolean explain = given == null && Plan.explains(question, !planning || !planTalk.isEmpty());
    boolean plan = planning && !explain;
    if (!planning || explain && Plan.onlyLook(question)) {
      planTalk.clear();
      if (explain && card != null) card.retire();
    }
    String request = plan ? String.join("\n", planTalk) + (planTalk.isEmpty() ? "" : "\n") + question : "";
    boolean attach = given == null && withFile.isSelected();
    boolean aboutDb = AiSql.aboutDb(question) || given == null && !lastTables.isEmpty() || attach && sqlOpen();
    DbConfig db = aboutDb && dbUndecided() ? askDb(true) : db();
    List<String> tables = given == null ? lastTables : List.of();
    WriteIntentReadAction.run(this::saveRules);
    List<String> pics = List.copyOf(images);
    images.clear();
    updateImageInfo();
    busy = true;
    updateButtons();
    stop.set(false);
    String effort = effort();
    // 「전체 소스 보여줘」 처럼 이름이 없으면 앞에서 부른 이름을 따른다. 다른 화면에서 온 질문은 붙인 글만 본다.
    String naming = given == null ? AiParts.naming(question, history) : "";
    Set<String> names = AiSource.names(naming);
    AiTranscript.Turn mine = transcript.ask(shown + (pics.isEmpty() ? "" : " " + EiDbBundle.message("ai.image.count", pics.size())), pics);
    turn = mine;
    CancellablePromise<Attached> read = ReadAction.nonBlocking(() -> {
        Attached a = new Attached(new ArrayList<>(), new StringBuilder(), new StringBuilder(), new ArrayList<>(), currentFile());
        try {
          if (attach) {
            context(names, a);
            state(a);
          }
        }
        catch (IndexNotReadyException e) {
          // 인덱싱이 막 시작됐으면 그때까지 붙인 것만 보낸다.
          AiCuts.note("건너뜀", "인덱싱 중이라 소스를 일부만 붙임");
        }
        // 유틸 · 빌더의 메서드를 지어내지 않게, 소스가 라이브러리(jar)에 있어도 실제 메서드를 보낸다.
        if (given == null) a.real().append(RealMethods.describe(project, attach ? a.current() : null, naming.equals(question) ? question : naming + "\n" + question, a.surelyWhole(), RealMethods.LIMIT));
        return a;
      })
      .expireWith(this)
      .finishOnUiThread(com.intellij.openapi.application.ModalityState.any(), attached -> {
        String search = given == null ? question : question + "\n" + cut(given, SEARCH_HEAD);
        // 나눠 묻는 건은 앞 건의 답을 끌고 가지 않는다.
        int to = batch == null ? history.size() : Math.max(memoTo, Math.min(batch.from, history.size()));
        List<AiChat.Message> past = List.copyOf(history.subList(memoTo, to));
        String old = memo;
        boolean trace = given == null && withSource.isSelected();
        startEngine(() -> chat(mine, shown, question, given, attached, pics, past, old, effort, source ? search : null, naming, db, aboutDb, tables, plan ? request : null, plan || trace, trace, explain, explain && planning));
      })
      .submit(com.intellij.util.concurrency.AppExecutorUtil.getAppExecutorService());
    reading = read;
    read.onError(e -> {
        onTurn(t -> {
          if (stop.get()) t.note(EiDbBundle.message("ai.stopped"));
          else t.error(EiDbBundle.message("ai.failed") + " " + AiChat.why(e));
        });
        finishAsk();
      });
  }

  /**
   * 백그라운드에서: 엔진에 묻고 (past: 화면 스레드에서 떠 둔 앞 대화, old: 그보다 앞 대화의 요약) 답을 조각마다 붙인다.
   * request 가 있으면 계획을 세우는 질문이다(지금까지의 요청). share 면 AI 가 달라고 한 소스를 찾아 이어 보내고, trace 면 이어지는 파일을 따라간다.
   * explain 이면 분석 · 설명만 하는 질문이고, hint 면 답 뒤에 고치는 법을 알린다.
   * 질문 앞에 붙이는 것: 소스 색인에서 찾은 조각(search 가 있을 때) · 이름을 부른 파일과 현재 파일(attached) · 다른 화면에서 준 글(given) · 실제 테이블(aboutDb 일 때 db 에서).
   */
  private void chat(AiTranscript.Turn mine, String shown, String question, String given, Attached opened, List<String> pics,
                    List<AiChat.Message> past, String old, String effort, String search, String naming, DbConfig db, boolean aboutDb, List<String> tables, String request, boolean share, boolean trace, boolean explain, boolean hint) {
    try {
      AiEngine.Running engine = AiEngine.running().orElseThrow(() -> new IOException(EiDbBundle.message("ai.engine.off.status")));
      int port = engine.port();
      if (!pics.isEmpty() && !readsImages(engine)) {
        throw new IOException(EiDbBundle.message("ai.image.none"));
      }
      List<AiChat.Message> before = remembered(mine, port, past, old);
      List<String> folded = new ArrayList<>();
      Gathered gathered = (search != null || trace) && indexed() ? gather(port, effort, question, given, naming, opened, pics, past, trace, explain, request != null, db) : new Gathered(opened, "", false, List.of(), false, null, "");
      if (!gathered.screens().isEmpty()) {
        String which = AiPick.which(gathered.screens());
        ApplicationManager.getApplication().invokeLater(() -> {
          if (turn != mine) return;
          mine.settle(which);
          mine.finish();
          choice = new Choice(question, gathered.screens(), pics, request != null);
          history.add(AiChat.Message.user(shown));
          history.add(AiChat.Message.assistant(which));
        });
        return;
      }
      Attached attached = gathered.attached();
      String broken = gathered.notes();
      boolean picked = gathered.picked();
      AiRules.Loaded rules = AiRules.load(AiSourceService.baseDir(project));
      StringBuilder texts = new StringBuilder();
      for (AiParts.Part p : attached.parts()) texts.append(p.text());
      AiParts.Room whole = AiEngine.room(port, rules.text() + texts);
      boolean dig = gathered.dig();
      AiParts.Part main = explain && !dig ? main(attached) : null;
      // 자리가 넉넉하면 모든 파일에, 아니면 물어본 파일에만 줄 번호를 붙인다.
      List<AiParts.Part> numbered = new ArrayList<>();
      if (explain && !dig) for (AiParts.Part p : attached.parts()) if (p == main || wholeFile(p)) numbered.add(p);
      int numbers = 0;
      for (AiParts.Part p : numbered) numbers += AiParts.numbers(p.text());
      if (texts.length() + numbers > whole.total() / 2) {
        numbered = main == null ? List.of() : List.of(main);
        numbers = main == null ? 0 : AiParts.numbers(main.text());
      }
      int room = whole.total() - rules.text().length() - question.length() - numbers - (given == null ? 0 : given.length());
      for (AiChat.Message m : before) room -= m.content().length();
      // 사용자가 적은 파일이 아니면 반만 채운다. 나머지는 AI 가 읽어 보고 필요한 곳을 달라고 할 자리다.
      if (gathered.chosen()) room = Math.min(room, dig ? AiDig.first(whole.total()) : Math.max(whole.total() / 2, CHOSEN_LEAST));
      room -= attached.real().length() + attached.state().length();
      ChatTables.Found schema = db == null || !aboutDb ? null : tables(db, question, tables, given, attached);
      if (schema != null) room -= schema.schema().length();
      List<String> sent = new ArrayList<>();
      PullChanges.Shared pulled = given == null ? pulled(question, attached) : new PullChanges.Shared("", List.of());
      room -= pulled.text().length();
      Set<String> names = AiSource.names(naming);
      String found = "";
      // 고른 파일이 있으면 낱말이 스치기만 한 조각은 보내지 않는다.
      if (search != null && !picked && !dig && (given != null || attached.parts().stream().noneMatch(p -> p.rank() == AiParts.Rank.ASKED) && scope.isEmpty())) {
        // 통째로 보낼 파일은 또 찾지 않는다.
        int limit = Math.min(given != null || !attached.parts().isEmpty() ? SOURCE_LIMIT_WITH_FILE : SOURCE_LIMIT, room);
        found = sources(search, naming, given != null, limit, AiParts.fit(attached.parts(), names, naming, room - limit).whole(), AiRules.first(rules.text()), sent);
      }
      // 찾아 읽을 때 처음에는 위 후보부터 통째로 들어가는 만큼만 보낸다. 나머지는 이름만 메모에 남긴다.
      List<AiParts.Part> lead = dig ? AiParts.wholeOnly(attached.parts(), room - found.length()) : attached.parts();
      if (dig) {
        for (AiParts.Part p : attached.parts()) {
          if (lead.contains(p) || p.path() == null) continue;
          String path = AiSourceService.get(project).source().relative(p.path());
          gathered.note().candidate(path, "고른 파일인데 길어서 아직 보내지 않았다. 먼저 read_file 로 읽는다", Set.of());
          gathered.note().unread(path, "고른 파일인데 길어서 보내지 못함");
          AiCuts.note("처음 보내는 길이 " + (room - found.length()) + "자", "고른 파일이 다 들어가지 않아 이름만 알림: " + path + " " + p.text().length() + "자");
        }
      }
      AiParts.Fitted files = AiParts.fit(lead, names, naming, room - found.length());
      if (!files.cut().isEmpty() || !files.dropped().isEmpty()) AiCuts.note("보내는 길이 " + (room - found.length()) + "자", "일부만 보냄: " + String.join(", ", files.cut()) + " / 보내지 못함: " + String.join(", ", files.dropped()));
      List<String> title = new ArrayList<>();
      int pieces = sent.size();
      if (!attached.real().isEmpty()) sent.add(EiDbBundle.message("ai.sent.real"));
      sent.addAll(attached.sent());
      sent.addAll(pulled.sent());
      folded.addAll(sent);
      if (schema != null && !schema.names().isEmpty()) {
        title.add(EiDbBundle.message("ai.sent.tables", schema.names().size()));
        folded.add(EiDbBundle.message("ai.db.sent", db.name, String.join(", ", schema.names())));
      }
      if (!files.cut().isEmpty()) {
        title.add(EiDbBundle.message("ai.sent.cut", files.cut().size()));
        folded.add(EiDbBundle.message("ai.files.cut", String.join(", ", files.cut())));
      }
      if (!files.dropped().isEmpty()) {
        title.add(EiDbBundle.message("ai.sent.dropped", files.dropped().size()));
        folded.add(EiDbBundle.message("ai.files.dropped", String.join(", ", files.dropped())));
      }
      String family = request == null ? "" : family(attached.current());
      // 질문마다 달라지는 것은 뒤에 둔다. 엔진은 앞에서부터 같은 글을 다시 읽지 않는다.
      String ctx = family + AiParts.numbered(files, numbered) + found + (share ? AiParts.left(files) + broken : "") + attached.state() + pulled.text() + attached.real() + (given == null ? "" : given) + (schema == null || schema.schema().isEmpty() ? "" : "\n" + schema.schema());
      List<AiSpots.Spot> spots = given == null && !dig && AiSpots.wanted(question) ? spots(files.sent()) : List.of();
      String lines = main == null ? null : main.path().toString().replace('\\', '/');
      ctx += AiSpots.text(spots, lines);
      // 소스를 비운 뒤에도 남는 글.
      // 찾아 읽을 때 사진은 한 번만 읽는다. 뒤에는 사진에서 읽은 글만 보낸다.
      String seen = dig && !gathered.photo().isBlank() ? AiDig.photo(gathered.photo()) : "";
      String lean = broken + attached.state() + pulled.text() + (schema == null || schema.schema().isEmpty() ? "" : "\n" + schema.schema()) + meaning(question) + seen + "\n[질문]\n" + question;
      AiSource.Absent none = request == null ? new AiSource.Absent(List.of(), false) : AiSourceService.get(project).source().absent(question);
      List<String> absent = new ArrayList<>(none.words());
      absent.removeIf(ctx::contains);
      boolean other = none.all() && absent.size() == none.words().size();
      List<AiChat.Message> msgs = new ArrayList<>();
      if (!rules.notices().isEmpty() && !rules.notices().equals(rulesNotices)) onTurn(t -> t.notice(String.join("\n", rules.notices())));
      rulesNotices = rules.notices();
      // 이름을 적어 주지 않으면 생각을 덜 하는 모델이 있다.
      String named = runningModel == null ? "" : "\n- 지금 답하는 모델은 " + AiEngine.shortName(runningModel) + " 이다.";
      msgs.add(AiChat.Message.system(AiPrompt.withRules(AiPrompt.system(db == null ? null : db.kind) + named, rules.text())));
      List<String> blocks = AiParts.blocks(files, numbered);
      AiReuse.Result reuse = dig ? null : AiReuse.of(before, withSources::get, ctx, blocks, whole.total() - rules.text().length() - question.length());
      if (reuse == null) withSources.clear();
      else ctx = reuse.text();
      msgs.addAll(reuse == null ? before : reuse.before());
      List<String> labels = AiParts.labels(files.sent());
      List<String> again = new ArrayList<>();
      List<String> added = new ArrayList<>();
      for (int k = 0; k < labels.size(); k++) (reuse != null && reuse.places().containsKey(blocks.get(k)) ? again : added).add(labels.get(k));
      folded.addAll(0, added);
      if (added.size() + pieces > 0) title.add(0, EiDbBundle.message("ai.sent.files", added.size() + pieces));
      onTurn(t -> {
        t.fold(EiDbBundle.message("ai.sent.again", again.size()), again);
        t.fold(String.join(" · ", title), folded);
        sentParts = files.sent();
      });
      boolean change = request == null && !explain && given == null;
      // 찾아 읽는 질문의 소스는 다음 질문에 끌고 가지 않는다. 답에 쓴 파일은 dug 가 다시 붙인다.
      asked = dig ? shown : ctx.isEmpty() ? question : ctx + "\n[질문]\n" + question;
      String form = (request != null ? Plan.ASK : explain ? AiPrompt.EXPLAIN + (AiItems.of(question).isEmpty() ? "" : AiPrompt.EACH) : change ? AnswerWhole.CHANGE : "") + (share ? "\n" + Plan.NEED_RULE : "");
      AiNote note = gathered.note();
      if (dig) for (String path : sentPaths(files)) note.whole(path);
      msgs.add(AiChat.Message.user(dig ? AiParts.numbered(files, numbered) + found + AiParts.left(files) + lean + note.candidates() + AiDig.FIND : asked + form, seen.isEmpty() ? pics : List.of()));
      Talk talk = new Talk(port, msgs, effort, db, attached.current(), before, whole, sentPaths(files), request != null, new ArrayList<>(), new AiKeep(msgs.size() - 1), new AiThoughts(whole), near(attached), change, given == null ? scope : List.of(), dig);
      // 자리가 모자라면 import 한 것부터, 흐름은 뒤의 것부터 뺀다. 물어본 파일은 남긴다.
      List<AiParts.Part> last = new ArrayList<>(files.sent());
      Collections.reverse(last);
      last.sort(Comparator.comparing(AiParts.Part::rank).reversed());
      for (AiParts.Part p : last) {
        if (p.rank().compareTo(AiParts.Rank.CURRENT) <= 0 || p.path() == null || !files.whole().contains(p.path())) continue;
        String block = AiParts.block(p, numbered.contains(p));
        AiReuse.Place place = reuse == null ? null : reuse.places().get(block);
        // 앞 대화에 있는 것은 시스템 글 다음부터 센 차례다.
        talk.keep().add(place == null ? msgs.size() - 1 : place.at() + 1, p.name(), place == null ? block : place.text(), Set.of(SourceFinder.path(project, p.path().toString().replace('\\', '/'))));
      }
      Reply cause = dig ? dig(talk, note, lean) : null;
      if (cause != null && !cause.stopped()) {
        onTurn(t -> t.restart(EiDbBundle.message("ai.dig.write")));
        // 고칠 곳의 소스만 새로 읽고 처음부터 시작한다.
        talk.already().clear();
        int most = Math.min(AiDig.PLACES, whole.total() / 2);
        SourceShare.Shared places = whileNotStopped(() -> SourceShare.places(project, AiDig.places(cause.text()), AiSource.names(cause.text()), talk.near(), talk.already(), most, talk.scope()));
        read(talk, places);
        renew(talk, AiDig.write(lean, note, places.text(), change) + AiRules.editableNote(AiRules.editable(rules.text())) + form);
      }
      Reply first = cause != null && cause.stopped() ? cause : share ? shared(talk) : reply(talk);
      if (request != null && !first.stopped()) {
        plan(mine, talk, first, question, request, absent, other, note);
        return;
      }
      if (change && !first.stopped()) first = items(talk, first, Plan.goes(question) ? listed(past, question) : question, false);
      if (change && dig && !first.stopped()) first = missed(talk, first, note);
      if (change && !first.stopped()) first = matched(talk, first, question);
      if (explain && !first.stopped()) first = items(talk, first, question, true);
      if (explain && AiSpots.sweep(question) && !first.stopped()) first = rest(talk, first, spots, lines);
      if (lines != null) first = first.with(AiSpots.placed(first.text(), spots, lines));
      // 설명만 달라는 질문에도 고칠 묶음을 적는 AI 가 있다.
      Fixed fixed = change || explain && AiEdits.marked(first.text()) ? whole(talk, first, question, files.sent()) : new Fixed(first);
      // 끝내 확인하지 못한 것은 AI 가 적지 않아도 답 끝에 그대로 보인다.
      Reply answer = dig && !fixed.reply().stopped() ? fixed.reply().with(fixed.reply().text().stripTrailing() + note.left(fixed.reply().text(), first.text(), change)) : fixed.reply();
      if (dig && !answer.stopped()) dug(talk.read(), cause.text() + "\n" + first.text());
      Links links = links(answer.text(), files.sent(), talk.read(), main);
      StringBuilder said = new StringBuilder(question);
      for (AiChat.Message m : before) if (m.role().equals("user")) said.append('\n').append(m.content());
      String fix = answer.stopped() ? "" : AiRetry.ask(said.toString(), answer.inventedNames(), answer.invented(), answer.wrong(), answer.columns());
      ApplicationManager.getApplication().invokeLater(() -> {
        // 「새 대화」 로 지웠으면 남기지 않는다.
        if (turn != mine) return;
        mine.changed(fixed.shown());
        show(mine, answer, db, !fix.isEmpty(), links);
        if (!fixed.left().isEmpty()) mine.error(fixed.left());
        kept(fixed);
        if (hint && !answer.stopped()) mine.note(EiDbBundle.message("ai.explain.hint"));
        if (answer.used().isEmpty() && schema != null && !schema.names().isEmpty()) lastTables = schema.names();
        remember(shown);
        history.add(AiChat.Message.assistant(answer.noted()));
        // 계획 대신 되묻고 멈췄으면 그 요청을 이어 받는다. 사용자의 다음 글은 대답이다.
        if (request != null && dig && answer.stopped() && !stop.get()) planTalk.add(question);
        tokens.soon(AiParts.old(history.subList(memoTo, history.size())) > 0);
        if (!fix.isEmpty()) turn = transcript.again();
        else if (fixed.edited()) buildable(mine, question);
      });
      if (fix.isEmpty()) return;

      // 앞에 보낸 것을 그대로 두고 이어 물어, 엔진이 소스 · 테이블을 다시 읽지 않는다.
      msgs.add(AiChat.Message.assistant(answer.text()));
      msgs.add(AiChat.Message.user(fix));
      before.add(AiChat.Message.assistant(answer.text()));
      Fixed redone = change ? whole(talk, reply(talk), question, files.sent()) : new Fixed(reply(talk));
      Reply second = redone.reply();
      Links relinked = links(second.text(), files.sent(), talk.read(), main);
      ApplicationManager.getApplication().invokeLater(() -> {
        if (turn == null) return;
        turn.changed(redone.shown());
        show(turn, second, db, false, relinked);
        if (!redone.left().isEmpty()) turn.error(redone.left());
        kept(redone);
        if (!second.text().isBlank()) history.set(history.size() - 1, AiChat.Message.assistant(answer.noted() + "\n\n" + second.noted()));
        if (fixed.edited() || redone.edited()) buildable(turn, question);
      });
    }
    catch (IOException | RuntimeException | StackOverflowError e) {
      if (!(e instanceof IOException || e instanceof ProcessCanceledException)) LOG.warn("AI 에게 묻지 못했습니다", e);
      // ■ 로 엔진을 끄면 받던 답이 끊긴다.
      if (stop.get()) onTurn(t -> t.note(EiDbBundle.message("ai.stopped")));
      else onTurn(t -> t.error(EiDbBundle.message("ai.failed") + " " + AiChat.why(e)));
    }
    catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
    finally {
      finishAsk();
    }
  }

  /** AI 가 검색하고 읽으며 원인을 찾게 한다. 처음 말한 원인은 한 번 되짚게 한다. msgs 의 마지막은 찾은 원인이다. 답이 멈췄으면 stopped 다. */
  private Reply dig(Talk k, AiNote note, String base) throws IOException, InterruptedException {
    finding = true;
    try {
      return found(k, note, base);
    }
    finally {
      finding = false;
    }
  }

  /** 원인을 찾는 차례인가. 이때의 답은 짧아야 한다. */
  private volatile boolean finding;
  /** 메모를 고쳐 쓰는 차례인가. */
  private volatile boolean tidying;
  /** 엔진이 도구 호출 요청을 거절했는가. */
  private volatile boolean noTools;

  private Reply found(Talk k, AiNote note, String base) throws IOException, InterruptedException {
    boolean checked = false;
    boolean told = false;
    // 새로 나오는 소스가 없어 원인을 쓰라고 한 번 말했는가.
    boolean enough = false;
    // 바로 앞 답이 Moa 의 질문이었으면 지금 글이 그 대답이다. 다시 묻지 않는다.
    boolean answered = answering(k.before());
    int idle = 0;
    int pushed = 0;
    // 판정하라고 다시 물은 횟수와, 그때 남아 있던 수. 하나라도 판정했으면 다시 센다.
    int judged = 0;
    int waiting = 0;
    int low = Math.min(SourceShare.LOW, AiDig.read(k.room().more()));
    // 마지막으로 원인을 적은 답. 되짚은 뒤 원인을 다시 적지 않고 끝내면 이것으로 답한다.
    Reply caused = null;
    int start = used(k);
    noted(note);
    for (int round = 0; ; round++) {
      Reply r = reply(k, true);
      if (r.stopped()) return r;
      r = r.with(AiDig.heads(r.text()));
      k.msgs().add(AiChat.Message.assistant(r.text()));
      note.said(r.text());
      noted(note);
      Set<String> wanted = new LinkedHashSet<>();
      for (String n : Plan.needs(r.text())) wanted.add(AiDig.wider(n));
      List<String> names = new ArrayList<>(wanted);
      List<String> searches = new ArrayList<>(Plan.searches(r.text(), !noTools));
      boolean asks = !names.isEmpty() || !searches.isEmpty();
      if (r.text().contains(AiDig.CAUSE_HEAD)) caused = r;
      String wonder = asks ? "" : AiDig.question(r.text());
      if (!wonder.isEmpty() && !answered) {
        // 소스로 정할 수 없는 것은 사용자에게 한 번 묻고 멈춘다. 찾은 것은 답에 남겨 다음 질문이 이어 받는다.
        // 답할 것이 눈에 띄게, 찾은 것을 먼저 적고 질문은 맨 끝에 둔다.
        return r.with((note.asking() + "\n\n").stripLeading() + EiDbBundle.message("ai.dig.ask", wonder.startsWith("\n") ? wonder : "\n" + wonder)).cut();
      }
      if (!wonder.isEmpty() && !told) {
        told = true;
        k.msgs().add(AiChat.Message.more(AiDig.NO_MORE_QUESTIONS));
        continue;
      }
      if (AiDig.full(used(k), start, k.room().more()) && (asks || !checked)) {
        onTurn(t -> t.restart(EiDbBundle.message("ai.dig.tidy")));
        int talked = k.msgs().size();
        k.msgs().add(AiChat.Message.more(AiDig.tidy(note)));
        Reply tidied;
        tidying = true;
        try {
          tidied = reply(k, true);
        }
        finally {
          tidying = false;
        }
        if (stop.get()) return tidied;
        if (!tidied.stopped() && !AiDig.memo(tidied.text())) {
          // 절이 빠진 메모는 한 번만 다시 쓰게 한다. 그래도 빠지면 적어 둔 것에 덧붙이거나 그대로 둔다.
          k.msgs().add(AiChat.Message.assistant(tidied.text()));
          k.msgs().add(AiChat.Message.more(AiDig.MEMO_AGAIN));
          tidying = true;
          try {
            Reply again = reply(k, true);
            if (stop.get()) return again;
            if (!again.stopped() && AiDig.memo(again.text())) tidied = again;
          }
          finally {
            tidying = false;
          }
        }
        if (!tidied.stopped() && AiDig.memo(tidied.text())) {
          // 고쳐 쓰며 말없이 빠뜨린 「다음에 볼 곳」 도 남긴다.
          note.follow(AiSourceService.get(project).source(), k.scope(), note.found());
          note.follow(AiSourceService.get(project).source(), k.scope(), tidied.text());
          note.rewrite(tidied.text());
        }
        else AiCuts.note("메모 정리", "고쳐 쓴 메모에 「확인한 사실」 절이 없거나 끊겨, 적어 둔 메모를 그대로 씀");
        List<AiChat.Message> tail = AiDig.tail(k.msgs().subList(0, talked), 1 + k.before().size(), k.room().more());
        AiCuts.note("메모 정리", "주고받은 글 " + (talked - 2 - k.before().size()) + "개 가운데 맨 뒤 " + tail.size() + "개만 남기고 " + used(k) + "자에서 비움");
        String seen = tail.stream().map(AiChat.Message::content).collect(java.util.stream.Collectors.joining("\n"));
        note.cleared();
        note.sent(seen);
        noted(note);
        k.already().removeIf(a -> a.indexOf('\0') < 0 || !seen.contains(a.substring(a.indexOf('\0') + 1).stripTrailing()));
        // 메모의 「확인한 사실」 에 적힌 파일은 그 메서드 · 쿼리를 다시 붙여, 같은 곳을 또 달라고 하지 않게 한다.
        String facts = AiDig.facts(note.text());
        int most = AiDig.asked(0, k.room().more()) / 2;
        SourceShare.Shared kept = facts.isEmpty() ? new SourceShare.Shared("", List.of()) : whileNotStopped(() -> SourceShare.places(project, AiDig.places(facts), AiSource.names(facts), k.near(), k.already(), most, k.scope()));
        note.sent(kept.text());
        read(k, kept);
        renew(k, AiDig.resume(base, note, kept.text()));
        k.msgs().addAll(tail);
        start = used(k);
      }
      int left = k.room().left(k.msgs());
      if (left < low) {
        left += k.keep().free(k.msgs(), k.already(), low);
        note.cleared(k.keep().freed());
      }
      boolean full = round >= AiDig.ROUNDS || idle >= AiDig.IDLE || left < SourceShare.LEAST;
      if (full && (asks || checked || left < SourceShare.LEAST)) {
        AiCuts.note("그만 찾기", "차례 " + round + "/" + AiDig.ROUNDS + " · 새로 보낸 것이 없는 차례 " + idle + "/" + AiDig.IDLE + " · 남은 자리 " + left + "자");
        if (!asks) return settled(k, r.text().contains(AiDig.CAUSE_HEAD) || caused == null ? r : caused, note, base, checked);
        // 되짚지 않은 채 끝내지 않는다. 자리와 차례가 남았으면 원인을 쓰게 한 뒤 되짚기로 넘어간다.
        boolean on = !checked && !enough && round < AiDig.ROUNDS && left >= SourceShare.LEAST;
        // 마지막으로 달라고 한 것은 자리가 있으면 주고 끝낸다.
        int room = left < SourceShare.LEAST ? 0 : Math.min(left, AiDig.asked(used(k), k.room().more()));
        SourceShare.Shared asked = room == 0 ? new SourceShare.Shared("", List.of()) : whileNotStopped(() -> SourceShare.share(project, names, searches, Map.of(), k.near(), Set.of(), k.already(), k.db(), room, k.scope(), true));
        note.sent(asked.text());
        unsent(k, note, names);
        read(k, asked);
        k.msgs().add(AiChat.Message.more(asked.text() + SourceShare.ENOUGH + " 지금까지 읽은 것으로 「원인:」 과 「고칠 곳:」 을 쓴다."));
        if (on) {
          enough = true;
          idle = 0;
          for (String s : searches) note.searched(s);
          noted(note);
          continue;
        }
        onTurn(t -> t.restart(EiDbBundle.message("ai.waiting")));
        Reply last = reply(k, true);
        if (!last.stopped()) {
          last = last.with(AiDig.heads(last.text()));
          k.msgs().add(AiChat.Message.assistant(last.text()));
          note.said(last.text());
          noted(note);
        }
        // 끝내라고 한 답에 원인이 없으면 앞에서 적은 원인으로 답한다.
        return settled(k, last.stopped() || caused == null || last.text().contains(AiDig.CAUSE_HEAD) ? unfinished(last, note) : caused, note, base, checked);
      }
      // 되짚은 뒤에는 하나씩 판정하기 전에 끝내지 못한다. 판정이 하나도 늘지 않은 채 거듭 끝내려 하면 남은 것은 답에 「확인 안 된 것」 으로 보인다.
      if (!asks && wonder.isEmpty() && checked) {
        // 되짚으며 원인을 바꿨으면 바뀐 원인의 자리도 판정하게 한다.
        suspects(k, note, base, r);
        if (note.waiting() < waiting) judged = 0;
        waiting = note.waiting();
        if (waiting > 0 && judged < AiDig.PUSHES) {
          judged++;
          k.msgs().add(AiChat.Message.more(note.judging() + (caused == null ? AiDig.GO_ON : AiDig.JUDGED)));
          noted(note);
          continue;
        }
      }
      // 도구로 받는 차례는 원인을 적어야만 끝난다. 메모만 남긴 답은 끝이 아니다.
      if (!asks && wonder.isEmpty() && !noTools && !r.text().contains(AiDig.CAUSE_HEAD) && pushed < AiDig.PUSHES) {
        pushed++;
        k.msgs().add(AiChat.Message.more(caused == null ? AiDig.GO_ON : AiDig.GO_ON_KNOWN));
        continue;
      }
      if (!asks) {
        // 이어 가라고 해도 원인을 적지 못했으면 찾은 것만 보이고 끝낸다. 원인 없이 코드를 쓰게 하지 않는다.
        if (!noTools && wonder.isEmpty() && !r.text().contains(AiDig.CAUSE_HEAD) && caused != null) return settled(k, caused, note, base, checked);
        // 설명 · 검토만 바라는 질문은 코드를 쓰지 않으니 읽은 것으로 답한다.
        if (!noTools && wonder.isEmpty() && !r.text().contains(AiDig.CAUSE_HEAD) && !k.change() && !k.planning() && !note.told().isBlank()) return settled(k, r.with(note.told()), note, base, true);
        if (!noTools && wonder.isEmpty() && !r.text().contains(AiDig.CAUSE_HEAD)) return r.with(EiDbBundle.message("ai.dig.nocause") + "\n\n" + note.told() + note.left("", "", false)).cut();
        // 글로 받는 모델이 판정만 적고 끝냈으면 앞에서 적은 원인으로 답한다.
        if (checked) return settled(k, r.text().contains(AiDig.CAUSE_HEAD) || caused == null ? r : caused, note, base, checked);
        checked = true;
        idle = 0;
        onTurn(t -> t.restart(EiDbBundle.message("ai.dig.check")));
        Set<String> had = Set.copyOf(k.already());
        AiSource src = AiSourceService.get(project).source();
        note.follow(src, k.scope(), note.found());
        suspects(k, note, base, r);
        waiting = note.waiting();
        List<String> alike = AiDig.alike(r.text(), note.searches(), src::spread);
        int most = Math.min(left, AiDig.asked(used(k), k.room().more()));
        SourceShare.Shared found = alike.isEmpty() ? new SourceShare.Shared("", List.of()) : whileNotStopped(() -> SourceShare.share(project, List.of(), alike, Map.of(), k.near(), Set.of(), k.already(), k.db(), most, k.scope(), true));
        for (String s : alike) note.searched(s);
        note.sent(found.text());
        read(k, found);
        SourceShare.Shared seen = found.text().isEmpty() ? found : new SourceShare.Shared(AiDig.ALIKE_HEAD + found.text() + "\n", found.sent());
        k.msgs().add(AiChat.Message.more(seen.text() + note.judging() + AiDig.CHECK));
        keep(k, seen, had);
        noted(note);
        continue;
      }
      onTurn(t -> t.restart(EiDbBundle.message("ai.need.finding", Plan.wanted(names, searches))));
      // 앞에 결과가 남아 있는 검색을 되풀이하면 같은 글로 자리를 채우지 않는다.
      searches.removeIf(s -> k.msgs().stream().anyMatch(m -> m.content().contains(SourceShare.searched(s))));
      List<String> again = new ArrayList<>(names);
      again.removeIf(n -> !note.known(n));
      names.removeAll(again);
      names.replaceAll(note::rest);
      int each = AiDig.asked(used(k), k.room().more()) / Math.max(1, names.size());
      names.replaceAll(n -> widened(n, note, each));
      boolean none = names.isEmpty() && searches.isEmpty();
      Set<String> had = Set.copyOf(k.already());
      int room = Math.min(left, AiDig.asked(used(k), k.room().more()));
      SourceShare.Shared more = none ? new SourceShare.Shared("", List.of()) : whileNotStopped(() -> SourceShare.share(project, names, searches, Map.of(), k.near(), Set.of(), k.already(), k.db(), room, k.scope(), true));
      StringBuilder text = new StringBuilder(more.text());
      if (!again.isEmpty()) text.append(AiDig.known(again));
      if (more.sent().isEmpty() && none) text.append(AiDig.AGAIN);
      SourceShare.Shared sent = new SourceShare.Shared(text.toString(), more.sent());
      idle = sent.sent().isEmpty() ? idle + 1 : 0;
      // 새 소스를 받았으면 「더 찾아라」 를 다시 두 번까지 시킬 수 있다.
      if (!sent.sent().isEmpty()) pushed = 0;
      note.sent(more.text());
      unsent(k, note, names);
      for (String s : searches) note.searched(s);
      noted(note);
      read(k, more);
      k.msgs().add(AiChat.Message.more(sent.text() + (left - sent.text().length() < low ? SourceShare.NOTE : "") + (names.size() + again.size() + searches.size() == 1 ? AiDig.TOGETHER : "")));
      keep(k, sent, had);
      onTurn(t -> t.waiting(EiDbBundle.message("ai.waiting")));
    }
  }

  /** 달라고 했지만 자리가 모자라 하나도 보내지 못한 파일을 읽을 것으로 남긴다. */
  private void unsent(Talk k, AiNote note, List<String> names) {
    AiSource src = AiSourceService.get(project).source();
    for (String n : names) for (Path p : src.asked(AiLines.want(n).name(), null).files().keySet()) if (SourceShare.inside(p, k.scope()) && !note.had(src.relative(p))) note.unread(src.relative(p), "달라고 했지만 자리가 모자라 보내지 못함");
  }

  /** 원인을 적은 답이면, 같은 에러가 날 수 있는 자리들을 판정할 것에 더한다. */
  private void suspects(Talk k, AiNote note, String base, Reply r) {
    if (r.text().contains(AiDig.CAUSE_HEAD)) note.doubt(AiSuspects.of(AiSourceService.get(project).source(), base, r.text(), k.scope()));
  }

  /**
   * 찾기를 끝낸다. 고쳐야 한다고 판정했는데 원인의 「고칠 곳」 에 빠진 자리를 더한다.
   *
   * @param checked 되짚었는가. 되짚지 못한 채 끝났으면 같은 에러가 날 수 있는 자리들이 「확인 안 된 것」 으로 남는다
   */
  private Reply settled(Talk k, Reply r, AiNote note, String base, boolean checked) {
    if (r.stopped()) return r;
    note.said(r.text());
    if (!checked) suspects(k, note, base, r);
    note.doubt(List.of());
    String more = note.forgotten(r.text());
    if (more.isEmpty()) return r;
    AiCuts.note("고칠 곳 더하기", "맞음으로 판정했는데 AI 가 고칠 곳에 적지 않아 Moa 가 더함: " + more);
    Reply out = r.with(r.text().stripTrailing() + (r.text().contains("고칠 곳") ? "\n" : "\n\n고칠 곳:\n") + more);
    note.said(out.text());
    noted(note);
    return out;
  }

  /** 그만 찾으라고 한 뒤에도 소스를 더 달라고만 한 답은 답이 아니다. 못 끝냈다는 말과 그때까지 찾은 것(note, 없으면 null)으로 바꾼다. */
  private static Reply unfinished(Reply r, AiNote note) {
    List<String> names = Plan.needs(r.text());
    List<String> searches = Plan.searches(r.text());
    if (r.stopped() || names.isEmpty() && searches.isEmpty()) return r;
    return r.with(EiDbBundle.message("ai.dig.unfinished", Plan.wanted(names, searches)) + (note == null ? "" : "\n\n" + note.told()));
  }

  /** 주고받은 글과 생각 글이 쓴 길이(글자). */
  private static int used(Talk k) { return k.room().more() - k.room().left(k.msgs()) + k.thoughts().length(k.msgs()); }

  /** 앞 대화와 질문의 사진만 두고, 읽은 소스와 주고받은 글을 모두 버린 뒤 text 로 새로 시작한다. */
  private static void renew(Talk k, String text) {
    List<AiChat.Message> fresh = new ArrayList<>();
    fresh.add(k.msgs().get(0));
    fresh.addAll(k.before());
    fresh.add(AiChat.Message.user(text, k.msgs().get(1 + k.before().size()).images()));
    k.msgs().clear();
    k.msgs().addAll(fresh);
    k.keep().clear();
  }

  /** 메모를 답 위에 보인다. */
  private void noted(AiNote note) {
    String text = note.shown();
    onTurn(t -> t.memo(EiDbBundle.message("ai.dig.memo"), text));
  }

  /** 질문에 적힌 DB 에러 번호의 뜻. AI 가 뜻을 지어내지 않게 한다. 없으면 빈 글. */
  private static String meaning(String question) {
    DbErrors.Help help = DbErrors.explain(DbKind.ORACLE, 0, null, question, null);
    return help == null || help.code() == null ? "" : "\n[에러 뜻] " + help.code() + ": " + help.title() + ". " + help.cause() + "\n";
  }

  /** 찾는 동안 읽은 파일 가운데 답에 쓴 것을 다음 질문에서도 쓴다. */
  private void dug(List<String> read, String said) {
    AiSource src = AiSourceService.get(project).source();
    List<AiPick.File> files = new ArrayList<>();
    for (Path p : ReadAction.compute(() -> {
      List<Path> out = new ArrayList<>();
      if (DumbService.isDumb(project)) return out;
      SourceFinder finder = new SourceFinder(project, Map.of(), List.of());
      for (String path : new LinkedHashSet<>(read)) {
        List<VirtualFile> at = finder.files(path);
        if (at.size() == 1) out.add(at.get(0).toNioPath());
      }
      return out;
    })) files.add(new AiPick.File(p, src.relative(p), "", List.of(), 0));
    AiPick.Result was = lastPick;
    lastPick = new AiPick.Result(AiDig.kept(was.files(), files, said), List.of(), was.open(), was.photo(), was.found());
    dug = true;
  }

  /** 질문을 앞 대화에 남긴다. 소스를 붙여 보냈으면 다음 질문에서 다시 쓰게 그 글도 적어 둔다. */
  private void remember(String shown) {
    AiChat.Message m = AiChat.Message.user(shown);
    if (!asked.equals(shown)) withSources.put(m, asked);
    history.add(m);
  }

  /** 앞 대화. 길어졌으면 앞부분을 AI 에게 요약하게 해, 요약과 뒷부분만 보낸다. 요약하지 못하면 뒷부분만. */
  private List<AiChat.Message> remembered(AiTranscript.Turn mine, int port, List<AiChat.Message> past, String old) throws InterruptedException {
    int n = AiParts.old(past);
    String text = old;
    List<AiChat.Message> rest = past;
    if (n > 0) {
      onTurn(t -> t.waiting(EiDbBundle.message("ai.memo")));
      String made = "";
      try {
        made = AiChat.send(port, AiPrompt.memo(old, past.subList(0, n)), AiChat.OFF, stop, piece -> {});
      }
      catch (AiChat.Cut e) {
        made = e.text;
      }
      catch (IOException e) {
        LOG.info("앞 대화를 요약하지 못했습니다: " + AiChat.why(e));
      }
      if (stop.get() || made.isBlank()) rest = AiParts.recent(past);
      else {
        text = cut(made.strip(), MEMO_LIMIT);
        rest = past.subList(n, past.size());
        String now = text;
        ApplicationManager.getApplication().invokeLater(() -> {
          if (turn != mine) return;
          memo = now;
          memoTo += n;
        });
      }
      onTurn(t -> t.waiting(EiDbBundle.message("ai.waiting")));
    }
    List<AiChat.Message> out = new ArrayList<>();
    if (!text.isEmpty()) {
      out.add(AiChat.Message.user(AiPrompt.MEMO_HEAD + text));
      out.add(AiChat.Message.assistant(AiPrompt.MEMO_KNOWN));
    }
    out.addAll(rest);
    return out;
  }

  /** 질문 하나로 엔진과 주고받는 것. already: 이미 보낸 파일(SourceShare.share), read: 답하는 동안 더 보낸 파일의 경로, keep: 자리가 모자라면 뺄 소스, thoughts: 답마다 생각한 글, near: 이름이 같은 파일이 여럿일 때 가까운 것을 고를 파일들, change: 고치는 코드를 받는 질문인가, scope: 이 폴더들 안에서만 더 보낸다(비었으면 모두). */
  private record Talk(int port, List<AiChat.Message> msgs, String effort, DbConfig db, VirtualFile current, List<AiChat.Message> before, AiParts.Room room, Set<String> already, boolean planning, List<String> read, AiKeep keep, AiThoughts thoughts, List<VirtualFile> near, boolean change, List<Path> scope, boolean quiet) {}

  /** 이름을 부른 파일들과 보고 있는 파일. */
  private static List<VirtualFile> near(Attached attached) {
    Set<VirtualFile> out = new LinkedHashSet<>();
    for (AiParts.Part p : attached.parts()) {
      VirtualFile f = p.rank() != AiParts.Rank.ASKED || p.path() == null ? null : LocalFileSystem.getInstance().findFileByNioFile(p.path());
      if (f != null) out.add(f);
    }
    if (attached.current() != null) out.add(attached.current());
    return List.copyOf(out);
  }

  private Set<String> sentPaths(AiParts.Fitted files) {
    Set<String> out = new HashSet<>();
    for (Path p : files.whole()) out.add(SourceFinder.path(project, p.toString().replace('\\', '/')));
    return out;
  }

  /**
   * 답이 소스를 더 달라고만 하면 찾아 보내고 이어 묻는다. 받지 못해 모른다고 했거나 읽지 않은 파일을 고치겠다고 하면, 그 파일이 있을 때 보내고 한 번 다시 묻는다.
   * msgs 에 주고받은 것이 더해진다.
   */
  private Reply shared(Talk k) throws IOException, InterruptedException {
    List<VirtualFile> near = k.near();
    boolean checked = false;
    boolean enough = false;
    Reply planned = null;
    // 부르는 함수의 소스를 보내고 맞는지 다시 물은 답.
    Reply told = null;
    for (int round = 0; ; round++) {
      Reply r = reply(k);
      // 다시 본 답이 끊겨도 앞 답은 남는다.
      if (r.stopped() && told != null) return stop.get() ? told.cut() : told;
      if (r.stopped()) return r;
      if (told != null && !Plan.onlyNeeds(r.text())) return rechecked(told, r);
      if (told != null && enough) return told;
      // 소스를 더 받고 「그대로 하면 된다」 고만 답하면 앞의 계획이 맞다.
      if (planned != null && (enough || !Plan.onlyNeeds(r.text())) && Plan.parse(r.text()).steps().isEmpty() && Plan.parse(r.text()).questions().isEmpty()) return planned;
      if (enough) return unfinished(r, null);
      int left = k.room().left(k.msgs()) - r.text().length();
      if (!Plan.onlyNeeds(r.text())) {
        if (checked || left < SourceShare.LEAST) return r;
        checked = true;
        List<String> names = new ArrayList<>(AiGaps.doubted(r.text()));
        // 코드를 쓰면서 소스를 더 달라고도 한 답.
        names.addAll(Plan.needs(r.text()));
        if (k.planning()) for (Plan.Step s : Plan.parse(r.text()).steps()) if (!s.fresh() && !partly(k, s.path())) names.add(s.path());
        Set<String> had = Set.copyOf(k.already());
        // 찾아 읽은 답에는 부르는 함수의 정의 파일을 따로 보내지 않는다. 이름만 같은 엉뚱한 파일이 걸린다.
        Map<String, List<Path>> unread = (k.planning() || k.change()) && !k.quiet() ? called(k, r.text()) : Map.of();
        List<String> all = new ArrayList<>(names);
        for (List<Path> in : unread.values()) for (Path p : in) all.add(AiSourceService.get(project).source().relative(p));
        SourceShare.Shared fresh = all.isEmpty() ? null : whileNotStopped(() -> SourceShare.unsent(project, all, unread.keySet(), near, k.already(), left, k.scope()));
        // 일부만 받은 파일의 다른 줄을 「필요:」 로 달라고 한 답은 그 줄을 보내고 이어 쓰게 한다.
        List<String> wants = Plan.needs(r.text());
        SourceShare.Shared gap = (fresh == null || fresh.sent().isEmpty()) && !wants.isEmpty()
                                 ? whileNotStopped(() -> SourceShare.share(project, wants, List.of(), Map.of(), near, Set.of(), k.already(), k.db(), left, k.scope())) : fresh;
        if (gap == null || gap.sent().isEmpty()) return r;
        List<String> read = new ArrayList<>();
        for (String name : unread.keySet()) if (gap.text().contains(name)) read.add(name);
        if (names.isEmpty() && read.isEmpty()) return r;
        // 모른다고 한 것의 소스가 아니라 부르는 함수의 소스만 찾았으면, 답을 다시 쓰지 않고 맞는지만 본다.
        boolean only = !read.isEmpty() && gap.sent().stream().allMatch(s -> s.path() != null && unread.values().stream().flatMap(List::stream).anyMatch(p -> p.toString().replace('\\', '/').endsWith("/" + s.path())));
        if (only && !k.planning()) told = r;
        if (k.planning() && !Plan.parse(r.text()).steps().isEmpty()) planned = r;
        onTurn(t -> t.restart(only ? EiDbBundle.message("ai.gap.calls", some(read)) : EiDbBundle.message("ai.gap.reading")));
        read(k, gap);
        k.msgs().add(AiChat.Message.assistant(r.text()));
        k.msgs().add(AiChat.Message.more(gap.text() + "\n" + (only ? AiGaps.check(read, k.planning()) : AiGaps.AGAIN)));
        keep(k, gap, had);
        continue;
      }
      List<String> names = Plan.needs(r.text());
      List<String> searches = Plan.searches(r.text());
      onTurn(t -> t.restart(EiDbBundle.message("ai.need.finding", Plan.wanted(names, searches))));
      k.msgs().add(AiChat.Message.assistant(r.text()));
      int now = left < SourceShare.LOW ? left + k.keep().free(k.msgs(), k.already(), SourceShare.LOW) : left;
      if (round == SourceShare.ROUNDS || now < SourceShare.LEAST) {
        enough = true;
        k.msgs().add(AiChat.Message.more(SourceShare.ENOUGH));
        continue;
      }
      Set<String> had = Set.copyOf(k.already());
      SourceShare.Shared more = whileNotStopped(() -> SourceShare.share(project, names, searches, Map.of(), near, Set.of(), k.already(), k.db(), now, k.scope()));
      read(k, more);
      k.msgs().add(AiChat.Message.more(more.text() + (now - more.text().length() < SourceShare.LOW ? SourceShare.NOTE : "")));
      keep(k, more, had);
      onTurn(t -> t.waiting(EiDbBundle.message("ai.waiting")));
    }
  }

  /** 질문에 맞는 곳을 골라 이미 보낸 파일인가. 더 볼 곳은 AI 가 줄 범위로 달라고 한다. */
  private static boolean partly(Talk k, String path) {
    for (AiChat.Message m : k.msgs()) if (m.role().equals("user") && (m.content().contains(": " + path + "]") || m.content().contains("/" + path + "]"))) return true;
    return false;
  }

  /** 답이 부르는 함수 가운데 프로젝트에 있는데 보내지 않은 것: 이름 → 정의한 파일들. */
  private Map<String, List<Path>> called(Talk k, String answer) {
    StringBuilder seen = new StringBuilder();
    for (AiChat.Message m : k.msgs()) if (m.role().equals("user")) seen.append(m.content()).append('\n');
    Map<String, List<Path>> out = new LinkedHashMap<>(AiSourceService.get(project).source().definitions(AiGaps.called(answer, seen.toString(), k.planning())));
    if (!k.scope().isEmpty()) out.values().removeIf(in -> in.stream().noneMatch(p -> SourceShare.inside(p, k.scope())));
    return out;
  }

  /** 앞 답과, 부르는 함수를 읽고 다시 본 답을 하나로. */
  private static Reply rechecked(Reply first, Reply second) {
    if (second.text().isBlank() || AiGaps.same(second.text())) return first;
    return merged(first, second, AiEdits.once(AiEdits.replaced(first.text(), second.text())));
  }

  private static Reply merged(Reply first, Reply second, String text) {
    return new Reply(text, second.stopped(), joined(first.inventedNames(), second.inventedNames()), joined(first.invented(), second.invented()), joined(first.wrong(), second.wrong()),
                     joined(first.used(), second.used()), joined(first.columns(), second.columns()));
  }

  /** 「진행」 이라고만 했으면, 앞 답이 코드 없이 설명한 요청(번호를 매긴 것). 앞 답이 이미 고쳤으면 이번 말 그대로다. */
  private static String listed(List<AiChat.Message> past, String question) {
    if (past.isEmpty() || AiEdits.marked(past.get(past.size() - 1).content())) return question;
    boolean code = past.get(past.size() - 1).content().contains("```");
    for (int k = past.size() - 1; k >= 0; k--) {
      String said = past.get(k).content();
      // 검토만 해 달라고 한 답의 코드는 보여 준 것일 뿐이다.
      if (past.get(k).role().equals("user") && !AiItems.of(said).isEmpty()) return code && !Plan.explains(said, false) ? question : said;
    }
    return question;
  }

  /** 바로 앞 답이 Moa 의 질문이었는가. 그러면 지금 글은 번호를 매긴 요청이 아니라 그 질문의 대답이다. */
  private static boolean answering(List<AiChat.Message> past) {
    boolean asked = false;
    for (AiChat.Message m : past) if (m.role().equals("assistant")) asked = m.content().contains(EiDbBundle.message("ai.dig.ask", "").strip());
    return asked;
  }

  /** 코드가 요청 · 사용자 답의 조건과 같은지 한 번 견주게 하고, 다르게 쓴 묶음만 바꾼다. */
  private Reply matched(Talk k, Reply first, String question) throws IOException, InterruptedException {
    StringBuilder said = new StringBuilder();
    for (AiChat.Message m : k.before()) if (m.role().equals("user")) said.append(m.content().strip()).append("\n\n");
    said.append(question);
    if (!AiDig.conditional(said.toString()) || !AiEdits.marked(first.text()) || k.room().left(k.msgs()) - first.text().length() < SourceShare.LEAST) return first;
    onTurn(t -> t.restart(EiDbBundle.message("ai.match.checking")));
    k.msgs().add(AiChat.Message.assistant(first.text()));
    k.msgs().add(AiChat.Message.user(AiDig.match(said.toString())));
    Reply more = reply(k);
    List<String> differs = AiDig.differs(more.text());
    k.msgs().remove(k.msgs().size() - 1);
    k.msgs().remove(k.msgs().size() - 1);
    if (more.stopped() || differs.isEmpty()) return first;
    String text = AiEdits.marked(more.text()) ? AiEdits.swapped(first.text(), more.text()) : first.text();
    String head = EiDbBundle.message(text.equals(first.text()) ? "ai.match.left" : "ai.match.fixed");
    return merged(first, more, text + "\n\n## " + head + "\n- " + String.join("\n- ", differs));
  }

  /** 고쳐야 한다고 판정한 자리 가운데 답이 코드를 빠뜨린 것만 한 번 더 물어 답 뒤에 잇는다. */
  private Reply missed(Talk k, Reply first, AiNote note) throws IOException, InterruptedException {
    List<String> places = note.missed(first.text());
    if (places.isEmpty() || !AiEdits.marked(first.text()) || k.room().left(k.msgs()) - first.text().length() < SourceShare.LEAST) return first;
    onTurn(t -> t.restart(EiDbBundle.message("ai.dig.missed", places.size())));
    k.msgs().add(AiChat.Message.assistant(first.text()));
    k.msgs().add(AiChat.Message.user(AiDig.missed(places)));
    Reply more = shared(k);
    Reply all = more.text().isBlank() || Plan.onlyNeeds(more.text()) ? first : merged(first, more, AiEdits.once(note.listed(first.text(), more.text()) + "\n\n" + more.text()));
    return more.stopped() ? all.cut() : all;
  }

  /** 번호를 매긴 요청에서 답이 빠뜨린 항목만 한 번 더 물어 답 뒤에 잇는다. */
  private Reply items(Talk k, Reply first, String question, boolean told) throws IOException, InterruptedException {
    if (answering(k.before())) return first;
    // 코드 없이 되물은 답은 빠뜨린 것이 아니다. told 면 코드 없이 설명하는 답이다.
    List<AiItems.Missing> missing = !told && !AiEdits.marked(first.text()) && !first.text().contains("```") ? List.of() : AiItems.missing(question, first.text());
    if (missing.isEmpty()) return first;
    Reply all = first;
    if (k.room().left(k.msgs()) - first.text().length() >= SourceShare.LEAST) {
      onTurn(t -> t.restart(EiDbBundle.message("ai.items.again", missing.size())));
      k.msgs().add(AiChat.Message.assistant(first.text()));
      k.msgs().add(AiChat.Message.user(AiItems.again(missing)));
      Reply more = shared(k);
      if (!more.text().isBlank() && !Plan.onlyNeeds(more.text())) all = merged(first, more, AiEdits.once(first.text() + "\n\n" + more.text()));
      if (more.stopped()) return all.cut();
    }
    List<AiItems.Missing> left = AiItems.missing(question, all.text());
    return left.isEmpty() ? all : all.with(all.text() + "\n\n**" + EiDbBundle.message("ai.items.left") + "**\n- " + String.join("\n- ", AiItems.lines(left)));
  }

  /** 방금 이어 보낸 글을, 나중에 자리가 모자라면 뺄 것으로 적어 둔다. had 는 보내기 전에 이미 보낸 것들. */
  private static void keep(Talk k, SourceShare.Shared sent, Set<String> had) {
    Set<String> keys = new HashSet<>(k.already());
    keys.removeAll(had);
    List<String> names = new ArrayList<>();
    for (SourceShare.Sent s : sent.sent()) names.add(s.label());
    if (!names.isEmpty()) k.keep().add(k.msgs().size() - 1, String.join(", ", names), sent.text(), keys);
  }

  /** 더 보낸 것을 답 위에 한 줄로 쌓는다. */
  /** 줄 범위로 달라고 한, 아직 읽지 않은 파일이 most 글자 안에 통째로 들어가면 범위를 뗀다. 여러 곳에 있는 이름은 그대로 둔다. */
  private String widened(String want, AiNote note, int most) {
    AiLines.Want w = AiLines.want(want);
    String name = w.name().replace('\\', '/');
    if (w.lines() == null || note.touched(name)) return want;
    AiSource src = AiSourceService.get(project).source();
    List<String> at = src.names(name, 2);
    Path file = at.size() == 1 ? src.file(at.get(0)) : null;
    try {
      return file != null && Files.size(file) <= most ? w.name() : want;
    }
    catch (IOException e) {
      return want;
    }
  }

  private void read(Talk k, SourceShare.Shared s) {
    List<String> labels = new ArrayList<>();
    List<String> names = new ArrayList<>();
    for (SourceShare.Sent one : s.sent()) {
      labels.add(one.label());
      String name = one.label().substring(one.label().lastIndexOf('/') + 1);
      String file = name.replaceAll("\\s*\\(.*$", "");
      // 같은 이름 파일이 다른 폴더에도 있으면 맨 앞 폴더를 붙인다.
      boolean twin = one.path() != null && s.sent().stream().anyMatch(o -> o.path() != null && !o.path().equals(one.path()) && o.path().endsWith("/" + file));
      names.add(twin && one.path().contains("/") ? one.path().substring(0, one.path().indexOf('/')) + "/…/" + name : name);
      if (one.path() != null) k.read().add(one.path());
    }
    if (!labels.isEmpty()) onTurn(t -> t.more(labels));
  }

  /** 분석하는 답이 줄 번호로 말할 파일: 이름을 부른 파일 하나, 없으면 통째로 붙인 현재 파일. 없으면 null. */
  private AiParts.Part main(Attached attached) {
    AiParts.Part out = null;
    for (AiParts.Part p : attached.parts()) {
      if (p.rank() != AiParts.Rank.ASKED || p.path() == null) continue;
      if (out != null) return null;
      out = p;
    }
    if (out == null) for (AiParts.Part p : attached.parts()) if (p.rank() == AiParts.Rank.CURRENT && p.path() != null) out = p;
    VirtualFile f = out == null ? null : LocalFileSystem.getInstance().findFileByNioFile(out.path());
    return f != null && wholeFile(out) ? out : null;
  }

  /** 파일의 글 그대로인가. 고른 부분만 붙였으면 줄 번호가 파일과 다르다. */
  private static boolean wholeFile(AiParts.Part p) {
    VirtualFile f = p.path() == null ? null : LocalFileSystem.getInstance().findFileByNioFile(p.path());
    return f != null && ReadAction.compute(() -> MapperFiles.text(f)).equals(p.text());
  }

  /** 보낸 파일에서 문제가 되기 쉬운 자리. 이름을 부른 파일이 있으면 보고 있는 파일은 보지 않는다. */
  private static List<AiSpots.Spot> spots(List<AiParts.Part> sent) {
    List<AiLinks.Source> all = new ArrayList<>();
    List<AiSpots.Look> looks = new ArrayList<>();
    boolean asked = sent.stream().anyMatch(p -> p.rank() == AiParts.Rank.ASKED);
    List<AiParts.Part> order = new ArrayList<>(sent);
    order.sort(Comparator.comparing(AiParts.Part::rank));
    for (AiParts.Part p : order) {
      if (p.path() == null || !wholeFile(p)) continue;
      AiLinks.Source s = new AiLinks.Source(p.path().toString().replace('\\', '/'), p.text());
      all.add(s);
      if (p.rank() == AiParts.Rank.IMPORT || p.rank() == AiParts.Rank.CURRENT && asked) continue;
      looks.add(new AiSpots.Look(s, p.uses()));
    }
    return AiSpots.find(looks, all);
  }

  /** 답에 안 나온 자리가 있으면 한 번 더 물어 답 뒤에 잇는다. */
  private Reply rest(Talk k, Reply first, List<AiSpots.Spot> spots, String main) throws IOException, InterruptedException {
    List<AiSpots.Spot> missed = AiSpots.missed(spots, first.text());
    if (missed.isEmpty()) return first;
    if (k.room().left(k.msgs()) - first.text().length() < SourceShare.LEAST) return first.with(first.text() + AiSpots.left(missed, EiDbBundle.message("ai.rest.left"), main));
    k.msgs().add(AiChat.Message.assistant(first.text()));
    k.msgs().add(AiChat.Message.user(AiSpots.again(missed, first.text(), main)));
    String open = AiSpots.open(first.text()) + "\n\n";
    onTurn(t -> t.restart(open, EiDbBundle.message("ai.rest", missed.size())));
    Reply more = reply(k);
    if (more.text().isBlank()) return new Reply(first.text() + AiSpots.left(missed, EiDbBundle.message("ai.rest.left"), main), more.stopped(), first.inventedNames(), first.invented(), first.wrong(), first.used(), first.columns());
    String text = AiSpots.joined(first.text(), more.text(), missed);
    if (!more.stopped()) text += AiSpots.left(AiSpots.missed(spots, text), EiDbBundle.message("ai.rest.left"), main);
    return new Reply(text, more.stopped(), joined(first.inventedNames(), more.inventedNames()), joined(first.invented(), more.invented()), joined(first.wrong(), more.wrong()),
                     joined(first.used(), more.used()), joined(first.columns(), more.columns()));
  }

  private static List<String> joined(List<String> a, List<String> b) {
    Set<String> out = new LinkedHashSet<>(a);
    out.addAll(b);
    return List.copyOf(out);
  }

  /** 답에 나온 이름마다 소스의 자리. */
  private record Links(Map<String, Integer> index, List<Target> targets) {
    static final Links NONE = new Links(Map.of(), List.of());
    String href(String name) { return index.containsKey(name) ? AiTranscript.HtmlPane.SOURCE + index.get(name) : null; }
  }
  private record Target(VirtualFile file, int offset) {}

  /** 답의 파일 · 클래스 · 메서드 · 쿼리 이름과 줄 번호가 가리키는 자리. 보낸 소스에서 먼저, 없으면 프로젝트에서 하나뿐일 때만 찾는다. 찾다 실패해도 답은 남긴다. */
  private Links links(String answer, List<AiParts.Part> sent, List<String> read, AiParts.Part main) {
    Set<String> names = new LinkedHashSet<>();
    for (AiMarkdown.Block b : AiMarkdown.parse(answer)) if (!b.code()) names.addAll(AiLinks.names(b.text()));
    names.remove("null");
    if (names.isEmpty()) return Links.NONE;
    try {
      return ReadAction.nonBlocking(() -> {
        SourceFinder finder = new SourceFinder(project, Map.of(), List.of());
        Map<String, VirtualFile> files = new LinkedHashMap<>();
        List<AiParts.Part> order = new ArrayList<>(sent);
        order.sort(Comparator.comparing(AiParts.Part::rank));
        for (AiParts.Part p : order) {
          VirtualFile f = p.path() == null ? null : LocalFileSystem.getInstance().findFileByNioFile(p.path());
          if (f != null) files.putIfAbsent(f.getPath(), f);
        }
        boolean dumb = DumbService.isDumb(project);
        for (String path : read) {
          List<VirtualFile> found = dumb ? List.of() : finder.files(path);
          if (found.size() == 1) files.putIfAbsent(found.get(0).getPath(), found.get(0));
        }
        List<AiLinks.Source> sources = new ArrayList<>();
        for (VirtualFile f : files.values()) sources.add(new AiLinks.Source(f.getPath(), MapperFiles.text(f)));
        VirtualFile lines = main == null ? null : LocalFileSystem.getInstance().findFileByNioFile(main.path());
        Map<String, Integer> index = new HashMap<>();
        List<Target> targets = new ArrayList<>();
        int looked = 0;
        for (String name : names) {
          ProgressManager.checkCanceled();
          Target t = null;
          if (name.matches("L\\d+")) {
            int line = Integer.parseInt(name.substring(1));
            String text = lines == null ? "" : MapperFiles.text(lines);
            if (line > 0 && line <= text.lines().count()) t = new Target(lines, AiLinks.offset(text, line));
          }
          else {
            AiLinks.Spot s = AiLinks.find(name, sources);
            if (s != null) t = new Target(files.get(s.path()), s.offset());
            else if (!dumb && looked < LINK_LOOKUPS && name.matches("[\\w$./-]{4,}(?:\\(\\))?")) {
              looked++;
              t = only(finder, name.replace("()", ""));
            }
          }
          if (t == null) continue;
          index.put(name, targets.size());
          targets.add(t);
        }
        return new Links(index, targets);
      }).expireWith(this).executeSynchronously();
    }
    catch (ProcessCanceledException e) {
      return Links.NONE;
    }
    catch (RuntimeException e) {
      LOG.warn("답의 이름을 소스에 잇지 못했습니다", e);
      return Links.NONE;
    }
  }

  /** 프로젝트에 하나뿐인 이름의 자리. */
  private static Target only(SourceFinder finder, String name) {
    Set<VirtualFile> files = new LinkedHashSet<>();
    for (SourceFinder.Source s : finder.find(List.of(name), Set.of()).sources()) if (s.file() != null && files.stream().noneMatch(f -> f.getNameWithoutExtension().equals(s.file().getNameWithoutExtension()))) files.add(s.file());
    if (files.size() != 1) return null;
    VirtualFile f = files.iterator().next();
    AiLinks.Spot at = AiLinks.find(name, List.of(new AiLinks.Source(f.getPath(), MapperFiles.text(f))));
    return at == null ? null : new Target(f, at.offset());
  }

  /** 계획으로 답한 글을 카드로 보인다. 없는 파일을 적었거나 요청에 적은 클래스를 빠뜨렸으면 한 번만 다시 묻는다. */
  private void plan(AiTranscript.Turn mine, Talk k, Reply first, String question, String request, List<String> absent, boolean other, AiNote note) throws IOException, InterruptedException {
    List<AiChat.Message> msgs = k.msgs();
    DbConfig db = k.db();
    VirtualFile current = k.current();
    Reply r = first;
    Plan plan = Plan.parse(r.text());
    if (plan.steps().isEmpty() && !plan.questions().isEmpty() && request.equals(question)) {
      onTurn(t -> t.restart(EiDbBundle.message("ai.plan.decide")));
      msgs.add(AiChat.Message.assistant(r.text()));
      msgs.add(AiChat.Message.user(Plan.decide(absent)));
      Reply second = shared(k);
      Plan again = Plan.parse(second.text());
      if (!again.steps().isEmpty() || !again.questions().isEmpty()) {
        r = second;
        plan = again;
      }
      if (second.stopped()) r = second;
    }
    List<String> missing = new ArrayList<>();
    List<PlanRun.Step> steps = steps(plan, request, current, missing, msgs, db);
    // 새로 만드는 기능이면 소스에 없는 것이 맞다.
    if (other && !steps.isEmpty() && request.equals(question) && !NEW_FEATURE.matcher(question).find()) missing.add(Plan.swapped(absent));
    if (!steps.isEmpty() && request.equals(question)) for (String line : AiItems.lines(AiItems.missing(request, r.text()))) missing.add("요청의 " + line + " 을(를) 하는 단계가 없다. 정말 고칠 것이 없으면 앞뒤 단계의 수정 이유에 그 번호와 까닭을 적는다.");
    if (note != null && !steps.isEmpty()) for (String place : note.missed(r.text())) missing.add("고쳐야 한다고 판정한 " + place + " 을(를) 고치는 단계가 없다. 정말 고칠 필요가 없으면 쿼리 이름과 까닭을 수정 이유에 적는다.");
    if (!missing.isEmpty() && !r.stopped()) {
      onTurn(t -> t.restart(EiDbBundle.message("ai.plan.again")));
      msgs.add(AiChat.Message.assistant(r.text()));
      msgs.add(AiChat.Message.user(PLAN_AGAIN + " 바로잡아 계획을 처음부터 다시 쓴다. 파일은 실제로 있는 것만, 새로 만들 파일이면 「새 파일:」 로 적는다.\n- " + String.join("\n- ", missing)));
      Reply second = shared(k);
      Plan again = Plan.parse(second.text());
      if (!again.steps().isEmpty() || !again.questions().isEmpty()) {
        r = second;
        plan = again;
        missing.clear();
        steps = steps(plan, request, current, missing, msgs, db);
      }
    }
    // 계획 대신 고칠 묶음을 적은 답도 표시 글자 없이 보인다.
    if (steps.isEmpty() && !r.stopped()) r = r.with(AiEdits.unmarked(r.text()));
    Reply answer = note == null || r.stopped() ? r : r.with(r.text().stripTrailing() + note.left(r.text(), r.text(), true));
    Links links = steps.isEmpty() ? links(r.text(), List.of(), k.read(), null) : Links.NONE;
    Plan made = plan;
    List<PlanRun.Step> all = steps;
    ApplicationManager.getApplication().invokeLater(() -> {
      if (turn != mine) return;
      show(mine, answer, db, false, links);
      remember(question);
      history.add(AiChat.Message.assistant(answer.noted()));
      if (other && !made.steps().isEmpty()) mine.notice(EiDbBundle.message("ai.plan.absent", String.join(", ", absent)));
      if (!missing.isEmpty()) mine.notice(EiDbBundle.message("ai.plan.left", String.join("\n", missing)));
      planTalk.add(question);
      for (String q : made.questions()) planTalk.add("(되물은 것) " + q);
      if (all.isEmpty()) return;
      if (card != null) card.retire();
      cardAt = history.size() - 1;
      cardApplied = "";
      card = new PlanCard(project, all, made.questions(), request, new Runner());
      Disposer.register(this, card::release);
      mine.card(card);
      if (made.questions().isEmpty() && missing.isEmpty() && !other && !answer.stopped()) autoRun = card;
    });
  }

  private List<PlanRun.Step> steps(Plan plan, String request, VirtualFile current, List<String> missing, List<AiChat.Message> msgs, DbConfig db) {
    if (plan.steps().isEmpty()) return List.of();
    // AI 가 받은 소스 · 테이블과 사용자가 한 말. AI 가 앞에서 지어낸 이름은 근거가 아니다.
    List<String> said = new ArrayList<>();
    for (AiChat.Message m : msgs) if (m.role().equals("user") && !m.content().startsWith(PLAN_AGAIN)) said.add(m.content());
    Set<String> stored = new LinkedHashSet<>();
    Set<String> targets = new HashSet<>();
    for (Plan.Step s : plan.steps()) {
      targets.add(s.path().substring(s.path().lastIndexOf('/') + 1).replaceFirst("\\.\\w+$", ""));
      if (!s.path().endsWith(".sql")) stored.addAll(AiNames.stored(s.task()));
    }
    List<String> unknown = AiNames.unknown(stored, AiSourceService.get(project).source()::has, said);
    return ReadAction.nonBlocking(() -> {
      missing.clear();
      SourceFinder finder = new SourceFinder(project, Map.of(), current == null ? List.of() : List.of(current));
      for (String name : plan.leftOut(request)) if (!finder.files(name).isEmpty()) missing.add("요청에 적은 " + name + " 을(를) 쓰는 단계가 없다. 어느 단계에서 어느 메서드를 쓰는지 수정 내용에 적는다.");
      for (String name : plan.forgotten()) missing.add(name + " 에 새 필드가 생긴다고 했는데 그 파일을 고치는 단계가 없다. 필드를 더하는 단계를 맨 앞에 넣고 필드 이름과 타입을 적는다.");
      for (String name : plan.misplaced(request)) {
        boolean java = false;
        boolean front = false;
        for (VirtualFile f : finder.files(name)) if ("java".equals(f.getExtension())) java = true; else front = true;
        if (java && !front) missing.add(name + " 은(는) 자바 클래스라 SQL · 화면에서 부를 수 없다. 자바 파일(서비스 등) 단계에서 부르고, 그 결과를 담아 넘긴다.");
      }
      for (String name : unknown) missing.add(name + ": 소스" + (db == null ? "" : " · 받은 테이블") + " 에 없는 이름이다. 있는 테이블 · 칼럼 이름으로 바꾼다. SQL 의 별칭이면 「별칭」 이라고 적는다. 필요한 칼럼이 없으면 지어내지 말고 「물어볼 것」 에 적는다.");
      Set<String> strangers = new LinkedHashSet<>();
      for (Plan.Step s : plan.steps()) strangers.addAll(finder.strangers(s.task(), targets));
      for (String name : strangers) missing.add(finder.lacks(name));
      return PlanRun.resolve(project, plan, current, missing);
    }).expireWith(this).executeSynchronously();
  }

  /** 코드를 만드는 동안 엔진에 묻는 일. */
  private PlanRun.Chat chat(int port, String effort, AiThoughts thoughts, Consumer<Object> onTimings) {
    return (messages, length) -> {
      int[] n = {0};
      StringBuilder thought = new StringBuilder();
      String a = AiChat.send(port, thoughts.with(messages), effort, stop, piece -> {
        if (piece.thinking()) thought.append(piece.text());
        else length.accept(n[0] += piece.text().length());
      }, onTimings, percent -> {});
      thoughts.put(a, thought);
      return stop.get() ? null : a;
    };
  }

  /** 계획 카드의 실행을 이 창의 엔진 · 멈추기로 한다. */
  private final class Runner implements PlanCard.Host {
    @Override public boolean busy() { return busy || switching; }
    @Override public void grown() { transcript.grown(); }

    @Override
    public void run(PlanCard c, int to) {
      WriteIntentReadAction.run(AiChatWindow.this::saveRules);
      busy = true;
      stop.set(false);
      updateButtons();
      String effort = effort();
      PlanRun.Job job = c.plan.prepare(to, c.request, db(), currentFile());
      boolean[] started = {false};
      afterPlan = () -> {
        if (!started[0]) c.done(null);
      };
      startEngine(() -> {
        started[0] = true;
        PlanRun.Outcome[] out = {null};
        try {
          int port = AiEngine.running().orElseThrow(() -> new IOException(EiDbBundle.message("ai.engine.off.status"))).port();
          AiParts.Room room = AiEngine.room(port, "");
          out[0] = c.plan.work(job, AiRules.load(AiSourceService.baseDir(project)).text(), room, chat(port, effort, new AiThoughts(room), c.speed::add), stop::get);
        }
        catch (IOException | RuntimeException e) {
          out[0] = new PlanRun.Outcome(EiDbBundle.message("ai.failed") + " " + AiChat.why(e), true, false, true);
        }
        finally {
          finishAsk();
          ApplicationManager.getApplication().invokeLater(() -> c.done(out[0]), ModalityState.any(), x -> project.isDisposed());
        }
      });
    }

    /** 다음 질문에서 AI 가 무엇이 바뀌었는지 안다. */
    @Override
    public void applied(PlanCard c, List<String> files) {
      if (c != card || cardAt >= history.size()) return;
      cardApplied = files.isEmpty() ? "" : "\n\n[Moa 확인] 이 계획대로 고쳐 적용한 파일: " + String.join(", ", files);
      history.set(cardAt, AiChat.Message.assistant(c.plan.text() + cardApplied));
      if (cardAt < memoTo) memo += cardApplied;
      planTalk.clear();
    }
  }

  /** 답 하나와, 견줘 본 것. invented: 소스에 없는 메서드(실제 메서드도 같이 적은 줄들), wrong · used · columns: ChatTables.Checked. */
  private record Reply(String text, boolean stopped, List<String> inventedNames, List<String> invented, List<String> wrong, List<String> used, List<String> columns) {
    Reply with(String changed) { return new Reply(changed, stopped, inventedNames, invented, wrong, used, columns); }
    /** 끝까지 받지 못한 답으로. */
    Reply cut() { return new Reply(text, true, inventedNames, invented, wrong, used, columns); }
    /** 대화 기록에 남길 글. */
    String noted() {
      return text + (invented.isEmpty() ? "" : "\n\n[Moa 확인] 위 답의 이 메서드는 소스에 없다. 실제 메서드로 고쳐야 한다.\n" + String.join("\n", invented))
             + (wrong.isEmpty() ? "" : "\n\n[Moa 확인] 위 쿼리의 이 테이블 · 칼럼은 DB 에 없다. 실제 이름으로 고쳐야 한다.\n" + String.join(", ", wrong));
    }
  }

  /** 엔진에 묻고 답을 조각마다 붙인 뒤, 소스 · DB 와 견준다. */
  private Reply reply(Talk k) throws IOException, InterruptedException { return reply(k, k.quiet()); }

  /** @param quiet 찾는 동안의 글이라 답 자리에 붙이지 않는다 */
  private Reply reply(Talk k, boolean quiet) throws IOException, InterruptedException { return reply(k, quiet, false); }

  /** @param again 한도를 넘겨 다시 묻는 중이다 */
  private Reply reply(Talk k, boolean quiet, boolean again) throws IOException, InterruptedException {
    boolean[] thinkingShown = {false};
    StringBuilder thought = new StringBuilder();
    String answer;
    int most = finding ? AiDig.ROUND_MOST : AiDig.ANSWER_MOST;
    // 원인을 찾는 차례는 도구 호출로만 받는다. 메모를 고쳐 쓰는 차례와 도구를 못 받는 모델은 글로 받는다.
    AiChat.Tools tools = finding && !tidying && !noTools ? AiDig.TOOLS : null;
    try {
      answer = AiChat.send(k.port(), k.thoughts().with(k.msgs()), k.effort(), most, tools, stop, piece -> {
        if (piece.thinking()) {
          thought.append(piece.text());
          if (!thinkingShown[0]) onTurn(t -> t.waiting(EiDbBundle.message("ai.thinking")));
          thinkingShown[0] = true;
          return;
        }
        if (!quiet) onTurn(t -> t.append(piece.text()));
      }, timings -> {
        AiTokens now = AiTokens.of(timings, AiEngine.context(k.port()), k.msgs(), k.before().size());
        if (now != null) tracedTokens = now;
        onTurn(t -> {
          t.speed.add(timings);
          if (now != null) tokens.show(now);
        });
      }, percent -> onTurn(t -> t.waiting(EiDbBundle.message(percent < 100 ? "ai.reading" : "ai.thinking", percent))));
    }
    catch (AiChat.Cut e) {
      traced(k, "한도를 넘겨 끊긴 답\n" + e.text + "\n[생각]\n" + thought);
      // 찾는 차례가 한도를 넘기면 그 답은 버리고 한 번만 다시 묻는다. 또 넘기면 멈춘다.
      if (finding && !again) {
        k.msgs().add(AiChat.Message.assistant(AiDig.CUT_REPLY));
        k.msgs().add(AiChat.Message.more(e.looped ? AiDig.LOOPED : AiDig.SHORTER));
        onTurn(t -> t.waiting(EiDbBundle.message("ai.runaway.again")));
        return reply(k, quiet, true);
      }
      if (finding) return new Reply(EiDbBundle.message("ai.runaway", most), true, List.of(), List.of(), List.of(), List.of(), List.of());
      return new Reply((e.text + "\n\n" + e.getMessage()).strip(), true, List.of(), List.of(), List.of(), List.of(), List.of());
    }
    catch (IOException e) {
      if (tools == null || stop.get() || !String.valueOf(e.getMessage()).startsWith(AiChat.REFUSED)) throw e;
      // shortcut: 한 번 거절되면 이 창에서는 끝까지 글로 받는다, 거절 까닭(도구를 모르는 모델 · 그 밖의 오류)을 가려야 하면 그때 나눈다.
      LOG.warn("엔진이 도구 호출 요청을 받지 않아 글로 받습니다: " + e.getMessage());
      noTools = true;
      return reply(k, quiet, again);
    }
    traced(k, answer);
    answer = AiEdits.headed(answer);
    k.thoughts().put(answer, thought);
    // 고칠 곳만 적은 답은 원본에 끼운 뒤에 본다.
    if (stop.get() || AiEdits.marked(answer)) return new Reply(answer, stop.get(), List.of(), List.of(), List.of(), List.of(), List.of());
    return checked(k, answer);
  }

  /** 주고받은 글을 남기는 파일(~/.moa-ai 안)과, 이 크기를 넘으면 새로 쓰는 한도. 답이 이상할 때 어느 차례에 무엇을 보내고 받았는지 본다. */
  private static final String TRACE_FILE = "chat-trace.log";
  private static final long TRACE_MOST = 16L << 20;

  /** 방금 보낸 글과 받은 답을 기록 파일에 덧붙인다. 못 써도 대화는 이어 간다. */
  private void traced(Talk k, String answer) {
    AiChat.Message sent = k.msgs().get(k.msgs().size() - 1);
    traced("글 " + k.msgs().size() + "개 " + sent.role(), sent.content(), answer);
  }

  private static final String PLUGIN = "ei.database";
  /** 앞 기록을 쓴 때. 한 차례가 얼마나 걸렸는지 본다. */
  private volatile long tracedAt;
  /** 엔진이 마지막으로 알려 준 토큰 수. */
  private volatile AiTokens tracedTokens;

  private void traced(String what, String sent, String answer) {
    try {
      Path file = Path.of(System.getProperty("user.home"), AiRules.DIR, TRACE_FILE);
      Files.createDirectories(file.getParent());
      if (Files.exists(file) && Files.size(file) > TRACE_MOST) Files.delete(file);
      // 이 글을 만드는 동안 Moa 가 고르고 · 자르고 · 건너뛴 것도 같이 남긴다.
      List<String> cuts = AiCuts.drain();
      long now = System.currentTimeMillis();
      String took = tracedAt == 0 ? "" : " · 앞 기록 뒤 " + (now - tracedAt) / 1000 + "초";
      tracedAt = now;
      var plugin = com.intellij.ide.plugins.PluginManagerCore.getPlugin(com.intellij.openapi.extensions.PluginId.getId(PLUGIN));
      String text = "\n===== " + java.time.LocalDateTime.now().withNano(0) + " " + what + (finding ? " 찾기" : "") + (tidying ? " 메모 정리" : "") + (noTools ? " 도구 없음" : "") +
                    "\n----- 판 " + (plugin == null ? "?" : plugin.getVersion()) + " · 모델 " + AiEngine.running().map(r -> r.model()).orElse("?") + " · " + (planMode.isSelected() ? "Plan" : "Act") + " · 생각 " + effort() + took + (stop.get() ? " · 사용자가 멈춤" : "") +
                    (tracedTokens == null ? "" : " · 토큰 보냄 " + tracedTokens.sent() + " · 답 " + tracedTokens.answer() + " · 한도 " + tracedTokens.limit()) +
                    (cuts.isEmpty() ? "" : "\n----- Moa 가 정한 것 · 자른 것\n" + String.join("\n", cuts)) +
                    "\n----- 보냄\n" + sent + "\n----- 받음\n" + answer + "\n";
      Files.writeString(file, text, java.nio.charset.StandardCharsets.UTF_8, java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
    }
    catch (IOException | RuntimeException e) {
      LOG.info("대화 기록을 쓰지 못했습니다: " + AiChat.why(e));
    }
  }

  /** 답의 메서드 · 테이블 · 칼럼이 실제로 있는지 본다. */
  private Reply checked(Talk k, String answer) throws IOException, InterruptedException {
    List<String> names = new ArrayList<>();
    List<String> lines = new ArrayList<>();
    for (RealMethods.Invented i : invented(k.current(), answer, k.before())) {
      names.add(i.name());
      lines.add(i.toString());
    }
    ChatTables.Checked real = k.db() == null ? null : checked(k.db(), answer);
    return new Reply(answer, stop.get(), names, lines, real == null ? List.of() : real.wrong(), real == null ? List.of() : real.used(), real == null ? List.of() : real.columns());
  }

  /** 앞 답으로 고친 파일. 아직 적용하지 않았으면 이어서 고칠 때 여기에 더한다. */
  private record Draft(VirtualFile file, String before, String after) {}

  /** 고친 파일을 적어 둔다. 앞에 고친 다른 파일은 남긴다. */
  private void kept(Fixed fixed) {
    created = merged(fixed.created(), created);
    List<Draft> all = new ArrayList<>(fixed.drafts());
    for (Draft d : drafts) {
      boolean again = false;
      for (Draft m : fixed.drafts()) again |= m.file.equals(d.file);
      if (!again) all.add(d);
    }
    drafts = List.copyOf(all);
  }

  /** 답으로 고쳤거나 새로 만들 파일들의 경로 → 글. */
  private Map<String, String> pending() {
    Map<String, String> out = new HashMap<>();
    for (Draft d : drafts) out.put(d.file.getPath(), d.after);
    for (AnswerApply.Made m : created) out.put(m.path(), m.code());
    return out;
  }

  /** 고친 파일이 있으면 답 아래에 「빌드해 보기」 를 단다. 앞 답에서 고치고 아직 적용하지 않은 것도 같이 돌려야 서로 맞는다. */
  private void buildable(AiTranscript.Turn t, String question) {
    List<Draft> edited = drafts;
    List<AnswerApply.Made> news = created;
    boolean any = false;
    for (Draft d : edited) any |= PlanRun.buildable(d.file.getPath());
    for (AnswerApply.Made m : news) any |= PlanRun.buildable(m.path());
    int at = history.size() - 1;
    if (any) t.action(AiChip.button(EiDbBundle.message("ai.build"), AllIcons.Actions.Compile, EiDbBundle.message("ai.build.tip"), () -> build(question, edited, news, at)));
  }

  /** 고친 소스를 임시 폴더에서 돌려 보고, 새로 생긴 에러는 AI 가 고치게 한다. 다시 고친 것이 있으면 완성된 코드로 이어서 보인다. */
  private void build(String question, List<Draft> edited, List<AnswerApply.Made> news, int at) {
    if (busy || switching) {
      setStatus(EiDbBundle.message("ai.busy"));
      return;
    }
    List<PlanRun.Edit> edits = new ArrayList<>();
    List<String> moved = new ArrayList<>();
    for (Draft d : edited) {
      if (!d.file.isValid()) continue;
      String now = MapperFiles.text(d.file);
      if (!now.equals(d.before) && !now.stripTrailing().equals(d.after.stripTrailing())) moved.add(d.file.getName());
      // 적용한 뒤 사용자가 더 고쳤으면 지금 글을, 적용하지 않았으면 고친 글을 돌린다.
      edits.add(new PlanRun.Edit(d.file.getPath(), d.file, d.file, d.before, now, now.equals(d.before) ? d.after : now));
    }
    for (AnswerApply.Made m : news) {
      VirtualFile f = LocalFileSystem.getInstance().findFileByPath(m.path());
      String now = f == null ? "" : MapperFiles.text(f);
      edits.add(new PlanRun.Edit(m.path(), f, m.sample(), null, now, f == null ? m.code().stripTrailing() + "\n" : now));
    }
    WriteIntentReadAction.run(this::saveRules);
    busy = true;
    stop.set(false);
    updateButtons();
    AiTranscript.Turn mine = transcript.again();
    turn = mine;
    String effort = effort();
    DbConfig db = db();
    if (!moved.isEmpty()) mine.notice(EiDbBundle.message("ai.build.moved", String.join(", ", moved)));
    mine.waiting(EiDbBundle.message("ai.build.start"));
    startEngine(() -> {
      try {
        int port = AiEngine.running().orElseThrow(() -> new IOException(EiDbBundle.message("ai.engine.off.status"))).port();
        AiParts.Room room = AiEngine.room(port, "");
        PlanRun[] run = {null};
        run[0] = new PlanRun(project, () -> onTurn(t -> t.waiting(run[0].doing)));
        List<PlanRun.Edit> fixed = new ArrayList<>();
        PlanRun.Outcome o = run[0].check(question, edits, db, AiRules.load(AiSourceService.baseDir(project)).text(), room, chat(port, effort, new AiThoughts(room), t -> onTurn(x -> x.speed.add(t))), fixed, stop::get);
        built(mine, question, run[0].repaired, o, edits, fixed, at);
      }
      catch (IOException | RuntimeException e) {
        if (e instanceof RuntimeException && !(e instanceof ProcessCanceledException)) LOG.warn("빌드해 보지 못했습니다", e);
        onTurn(t -> t.error(EiDbBundle.message("ai.failed") + " " + AiChat.why(e)));
      }
      finally {
        finishAsk();
      }
    });
  }

  /** 빌드해 본 결과와 AI 가 다시 고친 코드를 보이고, 이어지는 질문이 알게 앞 답에 적는다. repaired 는 무엇을 고쳤는지, at 은 그 답의 차례. */
  private void built(AiTranscript.Turn mine, String question, String repaired, PlanRun.Outcome o, List<PlanRun.Edit> edits, List<PlanRun.Edit> fixed, int at) {
    List<AnswerWhole.Source> originals = new ArrayList<>();
    List<String> was = new ArrayList<>();
    List<String> now = new ArrayList<>();
    List<PlanRun.Edit> changed = new ArrayList<>();
    List<Draft> made = new ArrayList<>();
    Map<String, AnswerApply.Made> news = new LinkedHashMap<>();
    StringBuilder text = new StringBuilder();
    Map<String, AiTranscript.Shown> shown = new HashMap<>();
    for (PlanRun.Edit e : fixed) {
      String name = e.path().substring(e.path().lastIndexOf('/') + 1);
      if (e.file() == null) {
        news.put(e.path(), new AnswerApply.Made(e.path(), e.sample(), e.after()));
        continue;
      }
      String before = e.after();
      for (PlanRun.Edit x : edits) if (x.path().equals(e.path())) before = x.after();
      originals.add(new AnswerWhole.Source(name, e.path(), e.now(), false));
      was.add(before.equals(e.after()) ? e.now() : before);
      now.add(e.after());
      changed.add(e);
      made.add(new Draft(e.file(), e.now(), e.after()));
    }
    List<AnswerApply.Made> all = List.copyOf(news.values());
    for (AnswerApply.Made m : all) {
      String path = SourceFinder.path(project, m.path());
      text.append("\n`").append(path).append("`\n```").append(path.substring(path.lastIndexOf('.') + 1)).append('\n').append(m.code().stripTrailing()).append("\n```\n");
      shown.put(m.code().stripTrailing(), new AiTranscript.Shown("", null, keep -> AnswerApply.create(project, merged(all, created), m), path));
    }
    AnswerWhole.Result r = AnswerWhole.more(originals, was, now);
    for (AnswerWhole.Piece p : r.pieces()) {
      PlanRun.Edit e = changed.get(p.source());
      shown.put(p.code(), new AiTranscript.Shown(p.was(), e.file(), keep -> AnswerApply.open(project, e.file(), e.now(), e.after(), p.was(), p.code(), pending(), keep), null));
    }
    String code = (r.text() + "\n" + text).strip();
    ApplicationManager.getApplication().invokeLater(() -> {
      if (turn != mine) return;
      if (!repaired.isEmpty()) mine.notice(repaired);
      mine.changed(shown);
      mine.settle(code);
      mine.finish();
      if (o.stopped()) mine.note(EiDbBundle.message("ai.stopped"));
      else if (o.bad()) mine.error(o.message());
      else mine.said(o.message());
      if (!code.isEmpty()) {
        mine.copyable();
        kept(new Fixed(new Reply("", false, List.of(), List.of(), List.of(), List.of(), List.of()), shown, "", made, all));
      }
      // 에러가 남았으면 다시 고친 코드에서 이어 간다.
      if (o.bad() && !code.isEmpty() && at == history.size() - 1) buildable(mine, question);
      if (o.stopped() || at < memoTo || at >= history.size()) return;
      history.set(at, AiChat.Message.assistant(history.get(at).content() + "\n\n[Moa 확인] 위에서 고친 소스를 빌드해 본 결과다.\n" + (repaired + "\n" + o.message()).strip() + (code.isEmpty() ? "" : "\n\n에러를 고친 코드:\n" + code)));
    });
  }

  /** 원본에 끼워 완성한 답. shown: 완성된 코드 → 고치기 전 글, left: 다시 물어도 남은 차이(없으면 빈 글). */
  private record Fixed(Reply reply, Map<String, AiTranscript.Shown> shown, String left, List<Draft> drafts, List<AnswerApply.Made> created) {
    Fixed(Reply reply) { this(reply, Map.of(), "", List.of(), List.of()); }

    boolean edited() { return !drafts.isEmpty() || !created.isEmpty(); }
  }

  /** 같은 경로면 fresh 의 것. */
  private static List<AnswerApply.Made> merged(List<AnswerApply.Made> fresh, List<AnswerApply.Made> old) {
    Map<String, AnswerApply.Made> out = new LinkedHashMap<>();
    for (AnswerApply.Made m : old) out.put(m.path(), m);
    for (AnswerApply.Made m : fresh) out.put(m.path(), m);
    return List.copyOf(out.values());
  }

  /** 원본에 끼운 답. 끼우지 못하는 에러가 나도 받은 답은 그대로 보인다. */
  private Fixed whole(Talk k, Reply first, String question, List<AiParts.Part> sent) throws IOException, InterruptedException {
    if (first.stopped()) return new Fixed(first);
    int size = k.msgs().size();
    try {
      Fixed out = fitted(k, first, question, sent);
      // 사용자가 보는 답과 남은 알림. 받은 답과 다르다.
      traced("원본에 끼워 보인 답", "", out.reply().text() + (out.left().isEmpty() ? "" : "\n[알림]\n" + out.left()));
      return out;
    }
    catch (ProcessCanceledException e) {
      throw e;
    }
    catch (RuntimeException e) {
      LOG.warn("답을 원본과 견주지 못했습니다", e);
      k.msgs().subList(size, k.msgs().size()).clear();
      return new Fixed(first.with(AiEdits.unmarked(first.text())), Map.of(), EiDbBundle.message("ai.lost.raw"), List.of(), List.of());
    }
  }

  /** 고칠 곳만 적은 답을 원본에 끼우고 빠진 것이 없는지 견준다. 있으면 다시 묻고, 덜 빠진 답을 쓴다. 나아졌는데도 깨진 곳이 남으면 한 번 더 묻는다. */
  private Fixed fitted(Talk k, Reply answer, String question, List<AiParts.Part> sent) throws IOException, InterruptedException {
    Originals from = originals(k, answer.text(), question, sent);
    Reply first = named(k, answer, question, from);
    String talk = question;
    for (AiChat.Message m : k.before()) if (m.role().equals("user")) talk += "\n" + m.content();
    AnswerWhole.Result r = compared(k, first.text(), from, question, talk);
    String said = first.text();
    Reply reply = first;
    List<String> dropped = new ArrayList<>();
    boolean more = true;
    for (int go = 0; go < FIXES && more; go++) {
      more = false;
      String fix = r.problems() == 0 || go > 0 && r.failed().isEmpty() && r.lost().stream().noneMatch(AnswerLoss::broken) ? "" : AnswerWhole.again(r, from.sources());
      if (fix.isEmpty() || k.room().left(k.msgs()) - said.length() - fix.length() <= SourceShare.LEAST) break;
      onTurn(t -> t.restart(EiDbBundle.message("ai.lost.again")));
      k.msgs().add(AiChat.Message.assistant(said));
      k.msgs().add(AiChat.Message.user(fix));
      Reply second = reply(k);
      AnswerWhole.Result better = second.stopped() ? null : compared(k, second.text(), from, question, talk);
      String text = second.text();
      // 틀린 것만 다시 쓴 답이면 앞 답에서 넣은 묶음과 새 파일도 같이 넣는다.
      String both = better == null ? text : together(k, r, said, text, from);
      if (!both.equals(text)) {
        AnswerWhole.Result joined = compared(k, both, from, question, talk);
        boolean drops = false;
        for (int n = 0; n < r.after().size(); n++) drops |= r.after().get(n) != null && better.after().get(n) == null;
        if (joined.problems() <= better.problems() || drops && joined.problems() < r.problems()) {
          better = joined;
          text = both;
        }
      }
      boolean code = better != null && !better.pieces().isEmpty();
      if (better != null) for (AiMarkdown.Block b : AiMarkdown.parse(second.text())) code |= b.code();
      if (code && better.problems() < r.problems()) {
        // 앞 답이 고친 파일을 다시 쓴 답이 말없이 뺐으면 알린다.
        for (int n = 0; n < r.after().size(); n++) if (r.after().get(n) != null && better.after().get(n) == null && !text.contains(from.sources().get(n).name())) dropped.add(from.sources().get(n).name());
        r = better;
        reply = second;
        said = text;
        more = true;
      }
      // 이어지는 질문은 고른 답만 보고 답한다.
      k.msgs().subList(k.msgs().size() - 2, k.msgs().size()).clear();
      if (stop.get()) {
        reply = reply.cut();
        break;
      }
    }
    for (int n = 0; n < r.after().size(); n++) if (r.after().get(n) != null) dropped.remove(from.sources().get(n).name());
    if (!reply.stopped()) reply = AiEdits.marked(reply.text()) ? checked(k, AiEdits.unmarked(r.text())) : reply.with(r.text());
    Map<String, AiTranscript.Shown> shown = new HashMap<>();
    List<Draft> made = new ArrayList<>();
    List<String> at = r.after();
    // 이 답의 새 파일들과, 아직 만들지 않은 앞 답의 새 파일을 고친 것.
    Map<String, AnswerApply.Made> news = new LinkedHashMap<>(created(k, said, from));
    for (int n = 0; n < from.sources().size(); n++) {
      AnswerWhole.Source s = from.sources().get(n);
      // 그 사이 만든 파일은 있는 파일로 고친다.
      if (r.after().get(n) == null || from.files().get(n) != null) continue;
      for (AnswerApply.Made m : created) if (m.path().equals(s.path())) news.put(m.path(), new AnswerApply.Made(m.path(), m.sample(), r.after().get(n)));
    }
    // 깨진 새 파일은 만들지도 빌드에 넣지도 않는다.
    List<AnswerApply.Made> sound = new ArrayList<>(news.values());
    sound.removeIf(m -> AnswerLoss.spoiled(m.path(), "", m.code()));
    List<AnswerApply.Made> all = List.copyOf(sound);
    // package 를 더한 새 파일은 답에 적힌 코드와 글이 다르다.
    Set<String> spoiled = new LinkedHashSet<>();
    news.forEach((code, m) -> {
      boolean bad = !all.contains(m);
      if (bad) spoiled.add(m.path().substring(m.path().lastIndexOf('/') + 1));
      AiTranscript.Shown one = bad ? new AiTranscript.Shown("", null, null, null, true) : new AiTranscript.Shown("", null, keep -> AnswerApply.create(project, merged(all, created), m), SourceFinder.path(project, m.path()));
      shown.put(code, one);
      shown.put(m.code(), one);
    });
    Map<Integer, Boolean> bad = new HashMap<>();
    for (AnswerWhole.Piece p : r.pieces()) {
      if (p.source() >= 0 && r.after().get(p.source()) != null && bad.computeIfAbsent(p.source(), n -> spoiled(from.sources(), n, at))) {
        spoiled.add(from.sources().get(p.source()).name());
        shown.put(p.code(), new AiTranscript.Shown(p.was(), from.files().get(p.source()), null, null, true));
        continue;
      }
      AnswerApply.Made changed = p.source() < 0 ? null : news.get(from.sources().get(p.source()).path());
      if (changed != null) {
        shown.put(p.code(), new AiTranscript.Shown(p.was(), null, keep -> AnswerApply.create(project, merged(all, created), changed), SourceFinder.path(project, changed.path())));
        continue;
      }
      VirtualFile file = p.source() < 0 ? null : from.files().get(p.source());
      if (file == null) {
        shown.put(p.code(), new AiTranscript.Shown(p.was(), null, null, null));
        continue;
      }
      String before = from.now().get(file);
      String after = r.after().get(p.source()) == null ? p.code() + "\n" : r.after().get(p.source());
      shown.put(p.code(), new AiTranscript.Shown(p.was(), file, keep -> AnswerApply.open(project, file, before, after, p.was(), p.code(), pending(), keep), null));
      Draft d = new Draft(file, before, after);
      if (!made.contains(d)) made.add(d);
    }
    // 통째로 적은 자바 메서드도 지금 메서드와 견줘 보인다. 넣는 일은 「교체」 가 그때의 파일로 다시 한다.
    Map<VirtualFile, Draft> methods = new LinkedHashMap<>();
    for (Draft d : made) methods.put(d.file(), d);
    boolean known = true;
    String above = "";
    for (AiMarkdown.Block b : AiMarkdown.parse(reply.text())) {
      if (!b.code()) above = b.text();
      String told = above;
      if (!b.code() || !b.lang().equalsIgnoreCase("java") || shown.containsKey(b.text())) continue;
      if (AnswerNew.homeless(b.text(), told, question)) {
        shown.put(b.text(), new AiTranscript.Shown("", null, null, null));
        known = false;
        continue;
      }
      AnswerApply.Old old = whileNotStopped(() -> ReadAction.nonBlocking(() -> AnswerApply.old(project, b.text(), told, k.current())).withDocumentsCommitted(project).inSmartMode(project).expireWith(this).executeSynchronously());
      known &= old != null;
      if (old == null) continue;
      // 답이 적지도, 보내지도 않은 파일은 이름만으로 찾은 것이라 「교체」 가 창에서 보인다.
      if (from.files().contains(old.file()) || reply.text().contains(old.file().getNameWithoutExtension())) shown.put(b.text(), new AiTranscript.Shown(old.was(), old.file(), null, null));
      Draft d = methods.get(old.file());
      String after = d == null ? old.after() : whileNotStopped(() -> ReadAction.nonBlocking(() -> AnswerApply.put(project, d.after(), b.text())).inSmartMode(project).expireWith(this).executeSynchronously());
      known &= after != null;
      if (after != null) methods.put(old.file(), new Draft(old.file(), d == null ? old.before() : d.before(), after));
    }
    known &= AnswerNew.nameless(said, question, from.sources()).isEmpty();
    // 넣을 곳을 모르는 코드가 하나라도 있으면 빌드에 없는 메서드로 나온다.
    if (known) made = new ArrayList<>(methods.values());
    List<String> left = new ArrayList<>();
    if (!r.failed().isEmpty()) left.add(EiDbBundle.message("ai.lost.failed", r.failed().size()));
    if (!spoiled.isEmpty()) left.add(EiDbBundle.message("ai.lost.spoiled", String.join(", ", spoiled)));
    if (!dropped.isEmpty()) left.add(EiDbBundle.message("ai.lost.dropped", String.join(", ", dropped)));
    if (!AnswerNew.nameless(said, question, from.sources()).isEmpty()) left.add(EiDbBundle.message("ai.new.nameless"));
    List<String> wrong = new ArrayList<>(r.lost());
    wrong.removeIf(l -> !FrontLinks.broken(l));
    List<String> lost = new ArrayList<>(r.lost());
    lost.removeAll(wrong);
    List<String> nulls = new ArrayList<>(lost);
    nulls.removeIf(l -> !AnswerNulls.missing(l));
    lost.removeAll(nulls);
    if (!nulls.isEmpty()) left.add(EiDbBundle.message("ai.lost.nulls", String.join("\n", nulls)));
    if (!lost.isEmpty()) left.add(EiDbBundle.message("ai.lost.left", String.join("\n", lost)));
    if (!wrong.isEmpty()) left.add(EiDbBundle.message("ai.links.left", String.join("\n", wrong)));
    // 다른 모듈에 같은 이름의 파일이 한두 개 있고 답이 고치지 않았으면 알린다. 더 많으면 흔한 이름이다.
    AiSource src = AiSourceService.get(project).source();
    Set<String> changed = new HashSet<>();
    for (int n = 0; n < from.sources().size(); n++) if (r.after().get(n) != null && from.sources().get(n).path() != null) changed.add(src.relative(Path.of(from.sources().get(n).path())));
    Set<String> twins = new LinkedHashSet<>();
    for (String one : changed) {
      String name = one.substring(one.lastIndexOf('/') + 1);
      List<String> same = new ArrayList<>(src.names(name, SAME_ELSEWHERE + 2));
      same.removeIf(o -> !o.substring(o.lastIndexOf('/') + 1).equalsIgnoreCase(name) || changed.contains(o));
      if (same.size() <= SAME_ELSEWHERE) twins.addAll(same);
    }
    if (!twins.isEmpty()) left.add(EiDbBundle.message("ai.same.elsewhere", String.join(", ", twins)));
    // 규칙 파일의 「수정 범위」 밖 파일을 고친 코드는 넣는 버튼 없이 보이고, 빌드에도 넣지 않는다.
    List<String> editable = AiRules.editable(AiRules.load(AiSourceService.baseDir(project)).text());
    if (editable.isEmpty()) return new Fixed(reply, shown, String.join("\n", left), made, all);
    Set<String> outside = new LinkedHashSet<>();
    for (Map.Entry<String, AiTranscript.Shown> e : shown.entrySet()) {
      AiTranscript.Shown s = e.getValue();
      String path = s.file() != null ? s.file().getPath() : s.created();
      if (path == null || AiRules.under(path, editable)) continue;
      outside.add(SourceFinder.path(project, path.replace('\\', '/')));
      e.setValue(new AiTranscript.Shown(s.was(), s.file(), null, null, true));
    }
    made.removeIf(d -> !AiRules.under(d.file().getPath(), editable));
    List<AnswerApply.Made> inside = new ArrayList<>(all);
    inside.removeIf(m -> !AiRules.under(m.path(), editable));
    if (!outside.isEmpty()) left.add(EiDbBundle.message("ai.scope.outside", String.join(", ", editable), String.join("\n", outside)));
    return new Fixed(reply, shown, String.join("\n", left), made, inside);
  }

  /** n 번째 원본을 고친 글이 깨졌는가. 앞 답으로 고친 것이면 파일의 글과 견준다. */
  private static boolean spoiled(List<AnswerWhole.Source> sources, int n, List<String> after) {
    AnswerWhole.Source s = sources.get(n);
    String was = s.text();
    for (AnswerWhole.Source o : sources) if (!o.answer() && s.path() != null && s.path().equals(o.path())) was = o.text();
    return AnswerLoss.spoiled(s.name(), was, after.get(n));
  }

  /** 파일 이름이 없는 새 파일의 코드에 이름을 적은 답. 코드에서 알 수 없으면 AI 에게 이름만 한 번 묻는다. */
  private Reply named(Talk k, Reply first, String question, Originals from) throws IOException, InterruptedException {
    Map<String, String> names = AnswerNew.nameless(first.text(), question, from.sources());
    if (names.isEmpty()) return first;
    Set<String> made = created(k, AnswerNew.named(first.text(), names, from.sources()), from).keySet();
    List<String> asked = new ArrayList<>(names.keySet());
    asked.removeAll(made);
    names.keySet().removeAll(asked);
    String fix = AnswerNew.ask(asked);
    if (!asked.isEmpty() && k.room().left(k.msgs()) - first.text().length() - fix.length() > SourceShare.LEAST) {
      onTurn(t -> t.restart(EiDbBundle.message("ai.new.naming")));
      k.msgs().add(AiChat.Message.assistant(first.text()));
      k.msgs().add(AiChat.Message.user(fix));
      Reply said = reply(k);
      k.msgs().subList(k.msgs().size() - 2, k.msgs().size()).clear();
      List<String> paths = said.stopped() ? List.of() : AnswerNew.paths(said.text(), asked.size());
      for (int n = 0; n < paths.size(); n++) names.put(asked.get(n), paths.get(n));
    }
    return first.with(AnswerNew.named(first.text(), names, from.sources()));
  }

  /** second 가 다시 쓰지 않은, first 에서 자리를 찾은 묶음과 새 파일을 더한 답. r 은 first 를 넣어 본 것이다. */
  private String together(Talk k, AnswerWhole.Result r, String first, String second, Originals from) throws IOException, InterruptedException {
    Collection<AnswerApply.Made> made = created(k, first, from).values();
    String both = AiEdits.together(first, second, r.failed());
    Set<String> has = new HashSet<>();
    for (AnswerApply.Made m : created(k, both, from).values()) has.add(m.path());
    StringBuilder out = new StringBuilder(both);
    for (AnswerApply.Made m : made) if (has.add(m.path())) out.append("\n\n새 파일: ").append(SourceFinder.path(project, m.path())).append("\n```").append(m.path().substring(m.path().lastIndexOf('.') + 1)).append('\n').append(m.code().stripTrailing()).append("\n```\n");
    return out.toString();
  }

  /** 답에서 새로 만들 파일들(코드 → 파일). */
  private Map<String, AnswerApply.Made> created(Talk k, String answer, Originals from) throws IOException, InterruptedException {
    List<VirtualFile> near = new ArrayList<>();
    if (k.current() != null && k.current().isValid()) near.add(k.current());
    for (VirtualFile f : from.files()) if (f != null && f.isValid()) near.add(f);
    return whileNotStopped(() -> ReadAction.nonBlocking(() -> AnswerApply.made(project, answer, near)).inSmartMode(project).expireWith(this).executeSynchronously());
  }

  /** 멈추면 하던 일도 그만두게 한다. */
  private <T> T watched(Computable<T> work) throws IOException, InterruptedException {
    EmptyProgressIndicator watch = new EmptyProgressIndicator();
    try {
      return whileNotStopped(() -> ProgressManager.getInstance().runProcess(work, watch));
    }
    finally {
      watch.cancel();
    }
  }

  private AnswerWhole.Result compared(Talk k, String answer, Originals from, String question, String talk) throws IOException, InterruptedException {
    Map<String, AnswerApply.Made> news = created(k, answer, from);
    // 이름을 끝내 모르는 새 파일도 비슷한 원본을 고친 것으로 보지 않는다.
    Set<String> fresh = new HashSet<>(news.keySet());
    fresh.addAll(AnswerNew.nameless(answer, question, from.sources()).keySet());
    AnswerWhole.Result r = fields(answer, AnswerWhole.of(answer, from.sources(), talk, fresh), from, question);
    Map<String, String> mine = new LinkedHashMap<>();
    for (int n = 0; n < from.sources().size(); n++) if (r.after().get(n) != null && from.sources().get(n).path() != null) mine.put(from.sources().get(n).path(), r.after().get(n));
    for (AnswerApply.Made m : news.values()) mine.put(m.path(), m.code());
    // 파일을 통째로 다시 쓴 답도 고친 것이다.
    for (AnswerWhole.Piece p : r.pieces()) if (p.source() >= 0 && r.after().get(p.source()) == null && p.was().stripTrailing().equals(from.sources().get(p.source()).text().stripTrailing())) mine.putIfAbsent(from.sources().get(p.source()).path(), p.code());
    mine.remove(null);
    // 앞 답으로 고쳤지만 아직 파일에 넣지 않은 것도 있는 것이다.
    Map<String, String> after = new LinkedHashMap<>();
    for (AnswerApply.Made m : created) if (LocalFileSystem.getInstance().findFileByPath(m.path()) == null) after.put(m.path(), m.code());
    for (AnswerWhole.Source s : from.sources()) if (s.answer() && s.path() != null) after.put(s.path(), s.text());
    after.putAll(mine);
    List<String> lost = new ArrayList<>(watched(() -> AnswerLinks.unsupplied(project, after, "", r.lost())));
    for (AnswerApply.Made m : news.values()) {
      String name = m.path().substring(m.path().lastIndexOf('/') + 1);
      for (String one : watched(() -> AnswerLinks.unsupplied(project, after, m.path(), AnswerLoss.of(name, "", m.code())))) lost.add(name + " " + one);
    }
    if (!AiEdits.marked(answer)) {
      String head = "";
      for (AiMarkdown.Block b : AiMarkdown.parse(answer)) {
        if (!b.code()) head = b.text();
        String said = head;
        if (!b.code() || !b.lang().equalsIgnoreCase("java") || !AnswerMerge.applicable(b.lang(), b.text()) || news.containsKey(b.text()) || AnswerNew.homeless(b.text(), said, question)) continue;
        for (String one : whileNotStopped(() -> ReadAction.nonBlocking(() -> AnswerApply.lost(project, b.text(), said, k.current())).withDocumentsCommitted(project).inSmartMode(project).expireWith(this).executeSynchronously())) if (!lost.contains(one)) lost.add(one);
      }
    }
    List<String> written = new ArrayList<>();
    for (AiMarkdown.Block b : AiMarkdown.parse(answer)) if (b.code() && !b.lang().isEmpty() && !ei.db.front.FrontCheck.reads("a." + AiMarkdown.extension(b.lang()))) written.add(b.text());
    Map<String, List<String>> links = mine.isEmpty() ? Map.of() : watched(() -> AnswerLinks.of(project, after, mine.keySet(), written, talk, Map.of()));
    for (Map.Entry<String, List<String>> e : links.entrySet()) {
      for (String one : e.getValue()) lost.add(e.getKey().substring(e.getKey().lastIndexOf('/') + 1) + " " + one);
    }
    // 답이 새로 쓴 타입은 그 파일에 import 가 있어야 컴파일된다. 같은 패키지의 것은 없어도 된다.
    for (int n = 0; n < from.sources().size(); n++) {
      AnswerWhole.Source s = from.sources().get(n);
      if (r.after().get(n) == null || s.path() == null || !s.path().endsWith(".java")) continue;
      String dir = s.path().substring(0, s.path().lastIndexOf('/') + 1);
      List<String> types = new ArrayList<>(AnswerLoss.unimported(s.text(), r.after().get(n)));
      types.removeIf(t -> after.containsKey(dir + t + ".java") || Files.exists(Path.of(dir + t + ".java")));
      if (!types.isEmpty()) lost.add(s.name() + " " + AnswerLoss.NO_IMPORT + String.join(", ", types));
    }
    Map<String, String> before = new LinkedHashMap<>();
    for (AnswerWhole.Source s : from.sources()) if (after.containsKey(s.path())) before.putIfAbsent(s.path(), s.text());
    for (Map.Entry<String, List<String>> e : watched(() -> AnswerLinks.mappers(project, before, after, answer, k.current())).entrySet()) {
      for (String one : e.getValue()) lost.add(e.getKey().substring(e.getKey().lastIndexOf('/') + 1) + " " + one);
    }
    // 지우라고 한 것은 빠진 것이 아니다.
    if (Plan.removes(question)) lost.removeIf(l -> !AnswerLoss.broken(l));
    List<AnswerNulls.Term> terms = AnswerNulls.fresh(r, from.sources());
    for (AnswerApply.Made m : news.values()) if (MapperDoc.isMapperText(m.code())) terms.addAll(AnswerNulls.fresh(m.path().substring(m.path().lastIndexOf('/') + 1), "", m.code()));
    if (!terms.isEmpty() && indexed()) lost.addAll(AnswerNulls.wrong(terms, AiSourceService.get(project).source()));
    return new AnswerWhole.Result(r.text(), r.pieces(), r.after(), lost, r.failed());
  }

  /** 필드 · 상수만 적은 코드 블록을 보낸 자바 파일에 넣은 결과. 어느 파일인지 모르면 그대로 둔다. */
  private AnswerWhole.Result fields(String answer, AnswerWhole.Result r, Originals from, String question) throws IOException, InterruptedException {
    List<AnswerWhole.Piece> pieces = new ArrayList<>(r.pieces());
    List<String> after = new ArrayList<>(r.after());
    List<String> lost = new ArrayList<>(r.lost());
    List<String> failed = new ArrayList<>(r.failed());
    List<VirtualFile> near = new ArrayList<>();
    for (VirtualFile f : from.files()) if (f != null) near.add(f);
    String head = "";
    for (AiMarkdown.Block b : AiMarkdown.parse(answer)) {
      if (!b.code()) head = b.text();
      if (!b.code() || !b.lang().equalsIgnoreCase("java") || AiEdits.marked(b.text())) continue;
      String said = head;
      if (AnswerNew.homeless(b.text(), said, question)) {
        if (!failed.contains(b.text())) failed.add(b.text());
        continue;
      }
      AnswerApply.Fields put = whileNotStopped(() -> ReadAction.nonBlocking(() -> AnswerApply.fields(project, b.text(), said, near)).withDocumentsCommitted(project).inSmartMode(project).expireWith(this).executeSynchronously());
      int n = put == null ? -1 : from.files().indexOf(put.file());
      if (n < 0 || !put.before().equals(from.now().get(put.file()))) continue;
      // 그 파일을 앞 답이나 다른 조각이 이미 고쳤으면 고친 글에 넣는다.
      String was = after.get(n) == null ? from.sources().get(n).text() : after.get(n);
      String now = was.equals(put.before()) ? put.after() : whileNotStopped(() -> ReadAction.nonBlocking(() -> AnswerApply.put(project, was, b.text())).withDocumentsCommitted(project).inSmartMode(project).expireWith(this).executeSynchronously());
      if (now == null) continue;
      pieces.add(new AnswerWhole.Piece(b.text(), "", n));
      after.set(n, now);
      lost.addAll(AnswerLoss.of(put.file().getName(), was, now));
      failed.remove(b.text());
    }
    return new AnswerWhole.Result(r.text(), pieces, after, lost, failed);
  }

  /** files 는 sources 와 같은 차례(파일이 아니면 null), now 는 그 파일들의 지금 글. */
  /** 같은 이름의 다른 파일을 알리는 최대 개수. */
  private static final int SAME_ELSEWHERE = 2;

  private record Originals(List<AnswerWhole.Source> sources, List<VirtualFile> files, Map<VirtualFile, String> now) {}

  /** 답이 고치는 원본이 될 수 있는 글들: 질문에 붙인 쿼리, 앞 답으로 고친 파일, 보낸 파일, 답의 쿼리가 든 매퍼, 앞 대화의 쿼리. */
  private Originals originals(Talk k, String answer, String question, List<AiParts.Part> sent) throws IOException, InterruptedException {
    List<Draft> before = drafts;
    List<AnswerApply.Made> news = created;
    return whileNotStopped(() -> ReadAction.nonBlocking(() -> {
      Set<VirtualFile> files = new LinkedHashSet<>();
      if (k.current() != null && k.current().isValid()) files.add(k.current());
      for (AiParts.Part p : sent) {
        VirtualFile f = p.path() == null ? null : LocalFileSystem.getInstance().findFileByNioFile(p.path());
        if (f != null) files.add(f);
      }
      for (AnswerApply.Made m : news) {
        VirtualFile f = LocalFileSystem.getInstance().findFileByPath(m.path());
        if (f != null) files.add(f);
      }
      SourceFinder finder = new SourceFinder(project, Map.of(), List.of());
      boolean dumb = DumbService.isDumb(project);
      if (!dumb) for (String path : k.read()) {
        List<VirtualFile> found = finder.files(path);
        if (found.size() == 1) files.add(found.get(0));
      }
      // 보내지 않은 파일(라우터 등)을 이름만 적고 고치는 답도 있다. 이름이 같은 파일이 여럿이면 고칠 줄이 있는 것에 들어간다.
      if (!dumb) for (String path : AiLinks.files(answer)) {
        List<VirtualFile> found = finder.files(path);
        if (found.size() <= SAME_NAME) files.addAll(found);
      }
      if (!dumb && !AiEdits.marked(answer)) for (AiMarkdown.Block b : AiMarkdown.parse(answer)) {
        VirtualFile f = b.code() && b.text().stripLeading().startsWith("<") && AnswerMerge.applicable(b.lang(), b.text()) ? MapperFiles.of(project, b.text(), k.current()) : null;
        if (f != null) files.add(f);
      }
      List<AnswerWhole.Source> sources = new ArrayList<>();
      List<VirtualFile> at = new ArrayList<>();
      Map<VirtualFile, String> now = new HashMap<>();
      String paste = AnswerWhole.pasted(question);
      if (!paste.isEmpty()) {
        sources.add(new AnswerWhole.Source(EiDbBundle.message("ai.lost.paste"), null, paste, false));
        at.add(null);
      }
      files = new LinkedHashSet<>(MapperFiles.originals(project, files));
      for (VirtualFile f : files) now.put(f, MapperFiles.text(f));
      for (Draft d : before) {
        if (!d.file.isValid() || !MapperFiles.text(d.file).equals(d.before)) continue;
        files.add(d.file);
        now.put(d.file, d.before);
        sources.add(new AnswerWhole.Source(d.file.getName(), d.file.getPath(), d.after, true));
        at.add(d.file);
      }
      for (AnswerApply.Made m : news) {
        if (LocalFileSystem.getInstance().findFileByPath(m.path()) != null) continue;
        sources.add(new AnswerWhole.Source(m.path().substring(m.path().lastIndexOf('/') + 1), m.path(), m.code() + "\n", true));
        at.add(null);
      }
      for (VirtualFile f : files) {
        if (now.get(f).isEmpty()) continue;
        sources.add(new AnswerWhole.Source(f.getName(), f.getPath(), now.get(f), false));
        at.add(f);
      }
      for (int n = k.before().size() - 1; n >= 0; n--) {
        AiChat.Message m = k.before().get(n);
        boolean user = m.role().equals("user");
        StringBuilder code = new StringBuilder(user ? m.content() : "");
        if (!user) for (AiMarkdown.Block b : AiMarkdown.parse(m.content())) if (b.code()) code.append(b.text()).append('\n');
        String query = AnswerWhole.pasted(code.toString());
        if (query.isEmpty()) continue;
        sources.add(new AnswerWhole.Source(EiDbBundle.message("ai.lost.paste"), null, query, !user));
        at.add(null);
      }
      return new Originals(sources, at, now);
    }).expireWith(this).executeSynchronously());
  }

  /** 다 받은 답을 마무리하고 견준 결과를 적는다. again 이면 Moa 가 이어서 다시 묻는다. */
  private void show(AiTranscript.Turn t, Reply r, DbConfig db, boolean again, Links links) {
    t.settle(r.text());
    t.finish();
    if (!links.targets().isEmpty()) {
      t.links(html -> AiLinks.link(html, links::href), to -> {
        Target at = links.targets().get(Integer.parseInt(to));
        if (at.file().isValid()) new OpenFileDescriptor(project, at.file(), at.offset()).navigate(true);
      });
    }
    // 답이 길어 끊긴 것은 답 끝에 적혀 있다.
    if (r.stopped() && stop.get()) t.note(EiDbBundle.message("ai.stopped"));
    String next = EiDbBundle.message(again ? "ai.wrong.again" : "ai.wrong.ask");
    if (!r.invented().isEmpty()) t.error(EiDbBundle.message("ai.invented", next, String.join("\n", r.invented())));
    if (!r.wrong().isEmpty()) t.error(EiDbBundle.message("ai.db.wrong", db.name, next, String.join(", ", r.wrong())));
    // 이야기가 다른 테이블로 넘어가면 앞의 것은 놓는다.
    if (!r.used().isEmpty()) lastTables = r.used();
    if (!r.text().isBlank()) t.copyable();
  }

  private void warmUp() {
    if (project.isDisposed()) return;
    try {
      AiSourceService.get(project).source().refreshIfOlder(SOURCE_REFRESH_MILLIS, project::isDisposed, text -> {});
    }
    catch (IOException e) {
      LOG.info("미리 인덱싱하지 못했습니다: " + AiChat.why(e));
    }
  }

  /** 소스 색인을 (오래됐으면) 다시 훑는다. 못 하면 알리고 false. */
  private boolean indexed() {
    try {
      AiSource src = AiSourceService.get(project).source();
      boolean fresh = !src.built();
      if (fresh) setStatus(EiDbBundle.message("ai.source.indexing"));
      AiSource.Stats st = src.refreshIfOlder(SOURCE_REFRESH_MILLIS, stop::get, this::setStatus);
      if (fresh && src.built()) setStatus(EiDbBundle.message(st.skipped() > 0 ? "ai.source.built.skipped" : "ai.source.built", st.files(), st.skipped()));
      return true;
    }
    catch (IOException e) {
      setStatus(EiDbBundle.message("ai.source.failed", e.getMessage()));
      return false;
    }
  }

  /** naming 에 이름이 나온 파일을 attached 에 더한다. 파일을 분명히 말했으면 말하지 않은 현재 파일이 import 한 것은 뺀다. */
  private AiSource.Asked named(String naming, Attached attached) {
    AiSource src = AiSourceService.get(project).source();
    VirtualFile open = attached.current();
    Path current = open == null || !open.isInLocalFileSystem() ? null : open.toNioPath();
    AiSource.Asked asked = src.asked(naming, current);
    if (asked.certain() && !asked.files().isEmpty() && !asked.files().containsKey(current)) attached.only(asked.files().keySet(), current);
    asked.files().forEach((p, uses) -> {
      try {
        attached.add("[물어본 파일: " + src.relative(p) + "]", p.getFileName().toString(), p, AiSource.read(p), uses, AiParts.Rank.ASKED);
      }
      catch (IOException e) {
        // 색인한 뒤 지워진 파일.
        AiCuts.note("건너뜀", "질문에 적힌 파일을 읽지 못함: " + p);
      }
    });
    return asked;
  }

  /** 「4M 목록처럼」 이라고 한 본보기 파일을 attached 에 더한다. 찾았으면 AI 에게 알릴 글. */
  private String likes(String question, Attached attached, boolean explain) {
    AiSource src = AiSourceService.get(project).source();
    Set<Path> has = new HashSet<>();
    for (AiParts.Part p : attached.parts()) if (p.path() != null && p.rank() == AiParts.Rank.ASKED) has.add(p.path());
    List<String> found = new ArrayList<>();
    src.likes(question, has).forEach((p, uses) -> {
      try {
        attached.add("[본보기로 말한 것 같은 파일: " + src.relative(p) + "]", p.getFileName().toString(), p, AiSource.read(p), uses, explain ? AiParts.Rank.FLOW : AiParts.Rank.ASKED);
        found.add(src.relative(p));
      }
      catch (IOException e) {
        // 색인한 뒤 지워진 파일.
        AiCuts.note("건너뜀", "질문에 적힌 파일을 읽지 못함: " + p);
      }
    });
    return found.isEmpty() ? "" : "\n[본보기] 요청의 「…처럼」 이 가리키는 소스로 찾은 것이다: " + String.join(", ", found) + "\n맞으면 그 방식을 그대로 따른다(여러 값 · 빈 값을 다루는 법까지). 다른 기능이면 「검색:」 으로 찾는다. 요청에 없으면 이 파일은 고치지 않는다.\n";
  }

  /** 이름이 같은 파일이 여럿이라 고르지 못한 것을 AI 에게 알리는 글. */
  private String unclear(AiSource.Asked asked) {
    if (asked.unclear().isEmpty()) return "";
    StringBuilder b = new StringBuilder("\n[이름이 같은 파일이 여럿이라 보내지 않은 것] 답에 필요하면 「필요: 경로」 로 달라고 한다.\n");
    asked.unclear().forEach((name, paths) -> b.append("- ").append(name).append(": ").append(String.join(", ", paths)).append('\n'));
    onTurn(t -> t.notice(EiDbBundle.message("ai.files.unclear", String.join(", ", asked.unclear().keySet()))));
    return b.toString();
  }

  /** 컨트롤러까지 이어졌는가. */
  private static boolean served(List<VirtualFile> starts, ChatFlow.Flow flow) {
    for (VirtualFile f : starts) if (f.getName().endsWith("Controller.java")) return true;
    for (ChatFlow.Stop s : flow.stops()) if (s.file().getName().endsWith("Controller.java")) return true;
    return false;
  }

  /** 질문에 붙인 소스와 AI 에게 알릴 글. picked: 고칠 파일을 하나하나 적은 질문, chosen: AI 가 고른 파일을 붙였는가, note: AI 가 직접 찾아 읽으며 원인을 확인한 뒤에 답할 질문이면 그동안 적을 메모(아니면 null), screens: 어느 화면인지 사용자에게 물을 것들. */
  private record Gathered(Attached attached, String notes, boolean picked, List<AiPick.File> screens, boolean chosen, AiNote note, String photo) {
    boolean dig() { return note != null; }
  }

  /** 질문이 말한 파일을 붙인다. 이름이 없으면 후보를 AI 에게 보내 고르게 하고, 거기서 이어지는 파일을 더한다. */
  private Gathered gather(int port, String effort, String question, String given, String naming, Attached opened, List<String> pics, List<AiChat.Message> past, boolean trace, boolean explain, boolean plan, DbConfig db) throws IOException, InterruptedException {
    // 새 질문의 첫 기록에는 쉬던 시간을 적지 않는다.
    tracedAt = 0;
    AiSource src = AiSourceService.get(project).source();
    AiSource.Asked files = named(naming, opened);
    // 고칠 파일을 하나하나 적은 질문이면 그 파일들이 먼저다. 이어지는 파일은 AI 가 필요한 만큼 달라고 한다.
    boolean picked = files.certain() && files.files().size() > FLOW_STARTS;
    if (given != null) return new Gathered(opened, unclear(files), picked, List.of(), false, null, "");
    AiSource.Asked now = naming.equals(question) ? files : src.asked(question, null);
    scoped(src, question, now);
    if (!scope.isEmpty()) opened.parts().removeIf(p -> p.rank() != AiParts.Rank.ASKED && !SourceShare.inside(p.path(), scope));
    Attached attached = opened;
    Batch asking = batch;
    // Moa 가 물은 것에 답하는 차례는 앞 차례에서 고른 파일로 이어 간다. 답 글(「추천대로」)로 후보를 다시 고르지 않는다.
    boolean resumed = trace && answering(past) && !lastPick.files().isEmpty();
    AiPick.Result pick = resumed ? lastPick : trace && (asking == null || !asking.reviewed || lastPick.files().isEmpty()) ? pick(src, port, effort, question, now, opened, pics, past, db) : null;
    // 나눠 묻는 중에는 되묻지 않고 후보 화면을 모두 보낸다.
    if (pick != null && !pick.screens().isEmpty() && batch != null) pick = new AiPick.Result(pick.screens(), List.of(), pick.open(), pick.photo(), pick.found());
    if (pick != null && !pick.screens().isEmpty()) return new Gathered(opened, "", false, pick.screens(), false, null, "");
    // 고쳐 달라는 요청 · 새 기능 · 설명과 검토 모두 AI 가 검색하고 읽은 뒤에 답한다.
    boolean dig = pick != null;
    AiPick.Result looked = pick;
    String photo = pick == null ? "" : pick.photo();
    AiPick.Result before = lastPick;
    boolean follows = now.files().isEmpty() && !before.files().isEmpty() && !AiPick.here(question);
    if (pick != null && !pick.files().isEmpty()) {
      // 고르지 않은 열린 파일은 이 질문과 상관없다.
      if (!pick.open()) attached = bare(opened);
      attach(src, attached, pick.files(), AiParts.Rank.ASKED);
      if (follows) attach(src, attached, before.files(), AiParts.Rank.FLOW);
      if (!dig) real(attached, question);
      dug = false;
      Map<Path, AiPick.File> all = new LinkedHashMap<>();
      for (AiPick.File f : pick.files()) all.put(f.path(), f);
      if (follows) for (AiPick.File f : before.files()) all.putIfAbsent(f.path(), f);
      lastPick = new AiPick.Result(List.copyOf(all.values()), List.of(), pick.open(), pick.photo(), AiPick.merged(pick.found(), before.found()));
      pick = new AiPick.Result(pick.files(), List.of(), pick.open(), pick.photo(), lastPick.found());
    }
    else if (follows && (pick == null || !pick.open())) {
      if (!before.open()) attached = bare(opened);
      attach(src, attached, before.files(), AiParts.Rank.ASKED);
      real(attached, question);
      pick = before;
    }
    else pick = null;
    String notes = "";
    if (!picked || Pattern.compile(NEW_SCREEN).matcher(question).find()) notes = flow(AiSource.names(naming), Plan.goes(question) ? listed(past, question) : question, attached, pick, dig || dug);
    AiNote note = dig ? new AiNote(question) : null;
    if (dig) {
      attached.real().setLength(0);
      // 열어 둔 파일도 후보 하나일 뿐이다. 그 파일에서 이어지는 것은 붙이지 않고 AI 가 찾아 읽게 한다.
      List<String> led = new ArrayList<>();
      List<AiNote.Candidate> near = new ArrayList<>();
      for (AiParts.Part p : attached.parts()) {
        if (p.rank().compareTo(AiParts.Rank.CURRENT) <= 0) continue;
        led.add(p.name());
        if (p.path() != null) near.add(new AiNote.Candidate(src.relative(p.path()), "보고 있는 파일에서 이어지는 파일", Set.of()));
      }
      attached.parts().removeIf(p -> p.rank().compareTo(AiParts.Rank.CURRENT) > 0);
      if (!led.isEmpty()) AiCuts.note("이어지는 파일", "붙이지 않고 AI 가 찾아 읽게 한 것: " + String.join(", ", led));
      AiDig.others(src, pick != null ? pick : looked, note);
      for (AiNote.Candidate c : near) note.candidate(c.path(), c.label(), c.members());
    }
    notes += likes(question, attached, explain) + unclear(files);
    return new Gathered(attached, notes + columns(src, attached), picked, List.of(), dig || pick != null, note, photo);
  }

  /** 「공통 …」 이라고 했으면 이 대화가 끝날 때까지 공통 소스만 본다. 다른 소스까지 보라고 하거나 밖의 파일을 적으면 그만둔다. */
  private void scoped(AiSource src, String question, AiSource.Asked now) {
    List<Path> own = AiWork.scope(src, question);
    if (AiWork.widens(question)) scope = List.of();
    else if (!own.isEmpty()) scope = own;
    else if (now.certain()) for (Path p : now.files().keySet()) if (!SourceShare.inside(p, scope)) scope = List.of();
  }

  /** 후보를 보내 AI 가 고르게 한다. 고를 것이 없는 질문이면 null. */
  private AiPick.Result pick(AiSource src, int port, String effort, String question, AiSource.Asked now, Attached opened, List<String> pics, List<AiChat.Message> past, DbConfig db) throws IOException, InterruptedException {
    if (Plan.goes(question) || opened.current() != null && AiPick.here(question)) return null;
    List<AiItems.Item> items = AiItems.of(question);
    boolean named = !items.isEmpty() ? items.stream().allMatch(i -> AiPick.named(src, i.text())) : now.certain() && !now.files().isEmpty();
    if (named) return null;
    boolean first = lastPick.files().isEmpty();
    if (!first && pics.isEmpty() && !AiWork.topical(src, question)) return null;
    String before = "";
    for (AiChat.Message m : past) if (m.role().equals("user") && !Plan.goes(m.content())) before = m.content();
    Set<Path> has = new LinkedHashSet<>(now.files().keySet());
    for (AiPick.File f : lastPick.files()) has.add(f.path());
    String open = opened.parts().stream().noneMatch(p -> p.rank() == AiParts.Rank.CURRENT) || opened.current() == null ? "" : SourceFinder.path(project, opened.current());
    onTurn(t -> t.waiting(EiDbBundle.message("ai.pick.finding")));
    AiPick.Result out = AiPick.run(src, new AiPick.Request(question, first ? "" : before, scope, has, open, pics), described(db), (text, pictures) -> {
      onTurn(t -> t.waiting(EiDbBundle.message(pictures.isEmpty() ? "ai.pick.choosing" : "ai.pick.photo")));
      long from = System.currentTimeMillis();
      double[] engine = new double[2];
      try {
        String said;
        try {
          said = AiChat.send(port, List.of(AiChat.Message.user(text, pictures)), effort, pictures.isEmpty() ? AiDig.PICK_FIRST : AiDig.PICK_MOST, stop, piece -> {}, timings -> {
            engine[1] += ei.db.ai.Json.at(timings, "predicted_ms") instanceof Number n ? n.doubleValue() : 0;
            onTurn(t -> t.speed.add(timings));
          }, percent -> {});
        }
        catch (AiChat.Cut e) {
          if (!pictures.isEmpty()) throw e;
          // 번호만 고르면 되는 차례가 생각만 하다 끊기면, 점수 차례로 넘기기 전에 생각을 줄여 한 번 더 고르게 한다.
          traced("후보 고르기", text, "한도를 넘겨 끊긴 답\n" + e.text);
          said = AiChat.send(port, List.of(AiChat.Message.user(text + AiDig.PICK_AGAIN, pictures)), AiChat.OFF, AiDig.PICK_MOST, stop, piece -> {}, timings -> onTurn(t -> t.speed.add(timings)), percent -> {});
        }
        if (!pictures.isEmpty()) {
          long all = System.currentTimeMillis() - from;
          // 엔진은 그림을 숫자로 바꾸는 시간을 읽기에 넣어 센다.
          String line = EiDbBundle.message("ai.pick.photo.took", pictures.size(), AiTranscript.took(all), AiTranscript.took(Math.max(0, all - (long)engine[1])), AiTranscript.took((long)engine[1]));
          onTurn(t -> t.note(line));
        }
        traced("후보 고르기", text, said);
        return stop.get() ? null : said;
      }
      catch (AiChat.Cut e) {
        traced("후보 고르기", text, "한도를 넘겨 끊긴 답\n" + e.text);
        // 끝내지 못한 사진 읽기는 쓰지 않는다. 되풀이한 글이 뒤의 요청마다 실린다.
        if (!pictures.isEmpty()) onTurn(t -> t.notice(EiDbBundle.message("ai.runaway.photo")));
        return pictures.isEmpty() ? e.text : "";
      }
    });
    if (out == null || stop.get()) throw new ProcessCanceledException();
    if (out.files().isEmpty() && out.screens().isEmpty() && first && !out.open()) onTurn(t -> t.notice(EiDbBundle.message("ai.pick.none")));
    onTurn(t -> t.waiting(EiDbBundle.message("ai.waiting")));
    return out;
  }

  /** 고른 접속의 테이블 · 칼럼 설명. 업무 말을 칼럼 이름으로 바꿔 찾는 데 쓴다. 없거나 늦으면 설명 없이 찾는다. */
  private Map<String, String> described(DbConfig db) throws InterruptedException {
    if (db == null || db.id.equals(undescribed)) return Map.of();
    Future<Map<String, String>> f = ApplicationManager.getApplication().executeOnPooledThread(() -> ChatTables.described(project, db));
    long end = System.currentTimeMillis() + DESCRIBE_MILLIS;
    while (System.currentTimeMillis() < end) {
      try {
        return f.get(DB_POLL_MILLIS, TimeUnit.MILLISECONDS);
      }
      catch (TimeoutException e) {
        if (stop.get()) throw new ProcessCanceledException();
      }
      catch (ExecutionException e) {
        undescribed = db.id;
        onTurn(t -> t.notice(EiDbBundle.message("ai.db.failed", db.name, String.valueOf(e.getCause().getMessage()))));
        return Map.of();
      }
    }
    // 읽던 것은 뒤에서 끝나 다음 질문부터 쓰인다.
    return Map.of();
  }

  /** 설명을 읽는 데 실패한 접속. 질문마다 다시 기다리지 않는다. */
  private volatile String undescribed;
  private static final int DESCRIBE_MILLIS = 10_000;

  /** 열린 파일에서 온 것을 뺀 것. 이름을 부른 파일은 남는다. */
  private static Attached bare(Attached opened) {
    List<AiParts.Part> asked = new ArrayList<>(opened.parts());
    asked.removeIf(p -> p.rank() != AiParts.Rank.ASKED);
    return new Attached(asked, new StringBuilder(), new StringBuilder(), new ArrayList<>(), null);
  }

  private static void attach(AiSource src, Attached attached, List<AiPick.File> files, AiParts.Rank rank) {
    for (AiPick.File f : files) {
      Set<String> uses = new LinkedHashSet<>();
      for (AiWork.Found m : f.members()) uses.add(m.member().toLowerCase(Locale.ROOT));
      try {
        attached.add("[" + (rank == AiParts.Rank.ASKED ? "고른 파일: " : "앞에서 고른 파일: ") + src.relative(f.path()) + "]", f.path().getFileName().toString(), f.path(), AiSource.read(f.path()), uses, rank);
      }
      catch (IOException e) {
        // 색인한 뒤 지워진 파일.
      }
    }
  }

  /** 고른 파일들이 쓰는 라이브러리의 실제 메서드. */
  private void real(Attached attached, String question) {
    if (!attached.real().isEmpty()) return;
    VirtualFile java = null;
    for (AiParts.Part p : attached.parts()) if (java == null && p.rank() == AiParts.Rank.ASKED && p.name().endsWith(".java")) java = LocalFileSystem.getInstance().findFileByNioFile(p.path());
    VirtualFile from = java;
    Set<Path> whole = attached.surelyWhole();
    attached.real().append(ReadAction.nonBlocking(() -> RealMethods.describe(project, from, question, whole, RealMethods.LIMIT)).expireWith(this).executeSynchronously());
  }

  /** 이어지는 파일 가운데 질문과 가까운 것부터 FLOW_FILES 개까지, scope 안의 것만. 고른 화면이 쓰는 그리드 · 팝업은 SCREEN_PARTS 개까지 따로 센다. */
  private List<ChatFlow.Stop> closest(ChatFlow.Flow flow, AiPick.Result pick, Attached attached, int items) {
    Set<Path> has = new HashSet<>();
    for (AiParts.Part p : attached.parts()) has.add(p.path());
    Map<Path, Integer> order = new HashMap<>();
    if (pick != null) for (AiWork.Found f : pick.found()) order.putIfAbsent(f.path(), order.size());
    List<ChatFlow.Stop> out = new ArrayList<>(flow.stops());
    out.removeIf(s -> !SourceShare.inside(s.file().toNioPath(), scope));
    if (pick == null) return out;
    // 이미 붙인 파일은 자리를 쓰지 않는다. 지나가는 메서드만 더한다.
    out.sort(Comparator.comparing((ChatFlow.Stop s) -> !has.contains(s.file().toNioPath())).thenComparing(s -> order.getOrDefault(s.file().toNioPath(), Integer.MAX_VALUE)));
    int own = 0;
    List<ChatFlow.Stop> parts = new ArrayList<>();
    for (ChatFlow.Stop s : out) {
      if (has.contains(s.file().toNioPath())) own++;
      else if (flow.parts().contains(s.file()) && parts.size() < Math.max(SCREEN_PARTS, SCREEN_PARTS / 2 * items)) parts.add(s);
    }
    out.removeAll(parts);
    List<ChatFlow.Stop> near = new ArrayList<>(out.subList(0, Math.min(out.size(), own + Math.max(FLOW_FILES, FLOW_FILES / 2 * items))));
    near.addAll(own, parts);
    List<String> far = new ArrayList<>();
    for (ChatFlow.Stop s : flow.stops()) if (!near.contains(s)) far.add(s.file().getName());
    if (!far.isEmpty()) AiCuts.note("이어지는 파일 " + FLOW_FILES + "개", "질문과 멀어 보내지 않은 것: " + String.join(", ", far));
    return List.copyOf(near);
  }

  /** 이름을 다 적지 못했을 때 AI 에게 알리는 수. */
  private static String more(int left) { return left > 0 ? " 외 " + left + "개" : ""; }

  /** 이어지지만 보내지 않은 파일들의 이름. */
  private String others(List<ChatFlow.Stop> all, List<ChatFlow.Stop> sent, Attached attached) {
    Set<Path> has = new HashSet<>();
    for (AiParts.Part p : attached.parts()) has.add(p.path());
    for (ChatFlow.Stop s : sent) has.add(s.file().toNioPath());
    Set<String> left = new LinkedHashSet<>();
    for (ChatFlow.Stop s : all) if (!has.contains(s.file().toNioPath()) && SourceShare.inside(s.file().toNioPath(), scope)) left.add(SourceFinder.path(project, s.file()));
    List<String> told = AiCuts.first(List.copyOf(left), FAMILY, "이어지지만 보내지 않은 파일 이름");
    return told.isEmpty() ? "" : "\n[이어지지만 보내지 않은 파일] 답에 필요하면 「필요: 경로」 로 달라고 한다. " + String.join(", ", told) + more(left.size() - told.size()) + "\n";
  }

  /** 보내는 쿼리가 「=」 로 찾는 칼럼을 다른 쿼리는 여러 값으로 보고 찾는가. */
  private String columns(AiSource src, Attached attached) {
    List<AiColumns.Mapper> sent = new ArrayList<>();
    for (AiParts.Part p : attached.parts()) if (p.path() != null && p.name().endsWith(".xml") && p.rank().compareTo(AiParts.Rank.FLOW) <= 0) sent.add(new AiColumns.Mapper(p.path(), src.relative(p.path()), p.text()));
    if (sent.isEmpty()) return "";
    List<AiColumns.Mapper> all = new ArrayList<>();
    for (Path p : src.with("mapper", List.of("xml"), Integer.MAX_VALUE)) {
      if (!SourceShare.inside(p, scope)) continue;
      try {
        all.add(new AiColumns.Mapper(p, src.relative(p), AiSource.read(p)));
      }
      catch (IOException e) {
        // 색인한 뒤 지워진 파일.
      }
    }
    return AiColumns.text(sent, all);
  }

  /** 물어본 파일(없으면 보고 있는 파일)에서 이어지는 컨트롤러 · 서비스 · 매퍼 · 쿼리 파일을 attached 에 더한다. 따라가지 못해도 질문은 보낸다. 서버 쪽을 못 찾은 API 가 있으면 AI 에게 알릴 글을 돌려준다. listed 면 더하지 않고 이름만 알린다. */
  private String flow(Set<String> names, String question, Attached attached, AiPick.Result pick, boolean listed) throws InterruptedException {
    List<VirtualFile> starts = new ArrayList<>();
    for (AiParts.Rank rank : List.of(AiParts.Rank.ASKED, AiParts.Rank.CURRENT)) {
      if (!starts.isEmpty()) break;
      for (AiParts.Part p : attached.parts()) {
        VirtualFile f = p.rank() != rank || p.path() == null ? null : LocalFileSystem.getInstance().findFileByNioFile(p.path());
        if (f != null && starts.size() < (pick == null ? FLOW_STARTS : Math.max(PICK_STARTS, PICK_STARTS / 2 * (AiPick.wide(question) ? WIDE : AiItems.of(question).size())))) starts.add(f);
      }
    }
    boolean fresh = NEW_FEATURE.matcher(question).find();
    if (starts.isEmpty() && !fresh) return "";
    if (DumbService.isDumb(project)) {
      onTurn(t -> t.notice(EiDbBundle.message("ai.flow.indexing")));
      return "";
    }
    onTurn(t -> t.waiting(EiDbBundle.message("ai.flow.reading")));
    ProgressIndicator indicator = new EmptyProgressIndicator();
    String broken = "";
    try {
      ChatFlow.Flow flow = starts.isEmpty() ? new ChatFlow.Flow(List.of(), List.of(), Set.of())
                                            : whileNotStopped(() -> chatFlow.follow(indicator, starts, names, fresh || SCREEN.matcher(question).find(), fresh));
      // 새 기능인데 보고 있는 파일에서 서버까지 이어지지 않으면 비슷한 화면을 하나 골라 본뜨게 한다.
      if (fresh && !served(starts, flow)) {
        for (VirtualFile f : whileNotStopped(() -> chatFlow.samples(indicator, question, SAMPLES))) {
          ChatFlow.Flow like = whileNotStopped(() -> chatFlow.follow(indicator, List.of(f), names, true, true));
          if (!served(List.of(f), like)) continue;
          attached.add("[본뜰 비슷한 기능: " + SourceFinder.path(project, f) + "]", f.getName(), f.toNioPath(), ReadAction.compute(() -> MapperFiles.text(f)), Set.of(), AiParts.Rank.FLOW);
          List<ChatFlow.Stop> both = new ArrayList<>(flow.stops());
          both.addAll(like.stops());
          flow = new ChatFlow.Flow(both, flow.broken(), flow.parts());
          break;
        }
      }
      // 파일 이름 없이 찾을 때는 AI 가 검색으로 직접 따라가므로 알리지 않는다.
      if (!flow.broken().isEmpty() && pick == null) {
        String apis = String.join(", ", flow.broken());
        onTurn(t -> t.notice(EiDbBundle.message("ai.flow.broken", apis)));
        broken = "\n[서버 쪽을 찾지 못한 API] " + apis + "\n답에 필요하면 「검색:」 으로 주소나 이름의 일부를 찾아 달라고 한다.\n";
      }
      List<ChatFlow.Stop> stops = pick == null && scope.isEmpty() ? flow.stops() : closest(flow, pick, attached, AiPick.wide(question) ? WIDE : AiItems.of(question).size());
      if (listed) {
        broken += others(stops, List.of(), attached);
        stops = List.of();
      }
      else if (stops.size() < flow.stops().size()) broken += others(flow.stops(), stops, attached);
      for (ChatFlow.Stop s : stops) {
        // 골라낸 규칙들이라 파일을 통째로 보낸 것으로 치지 않는다.
        if (s.part()) attached.add("[퍼블리싱 스타일 " + SourceFinder.path(project, s.file()) + " 에서 이 화면이 쓰는 class 의 규칙만]", s.file().getName(), null, s.text(), s.uses(), AiParts.Rank.FLOW);
        else attached.add("[이어지는 파일: " + SourceFinder.path(project, s.file()) + "]", s.file().getName(), s.file().toNioPath(), s.text(), s.uses(), AiParts.Rank.FLOW);
      }
    }
    catch (ProcessCanceledException e) {
      indicator.cancel();
      throw e;
    }
    catch (IOException e) {
      onTurn(t -> t.notice(EiDbBundle.message("ai.flow.failed", e.getMessage())));
    }
    onTurn(t -> t.waiting(EiDbBundle.message("ai.waiting")));
    return broken;
  }

  private static String some(List<String> names) {
    return String.join(", ", names.subList(0, Math.min(names.size(), NOTICE_FILES))) + (names.size() > NOTICE_FILES ? " " + EiDbBundle.message("ai.files.more", names.size() - NOTICE_FILES) : "");
  }

  /** search 로 찾은, whole(통째로 보내는 파일)이 아닌 파일의 조각. 찾은 파일 이름을 sent 에 더한다. */
  private String sources(String search, String naming, boolean external, int limit, Set<Path> whole, List<String> first, List<String> sent) {
    if (limit <= 0) return "";
    AiSource src = AiSourceService.get(project).source();
    List<AiSource.Hit> hits = src.search(search, limit, whole, first);
    if (hits.isEmpty() && !external) hits = src.search(naming, limit, whole, first);
    for (AiSource.Hit h : hits) sent.add(h.path() + " (" + h.fromLine() + "~" + h.toLine() + ")");
    return hits.isEmpty() ? "" : AiSource.format(hits);
  }

  /** 계획에 넣을 파일을 AI 가 고르게, 보고 있는 파일과 이름이 이어진 파일들의 경로. */
  private String family(VirtualFile current) {
    if (current == null || !current.isInLocalFileSystem()) return "";
    List<String> names = AiSourceService.get(project).source().family(current.toNioPath(), FAMILY);
    return names.isEmpty() ? "" : "\n[이름이 이어진 파일] " + current.getName() + " 과 이름이 이어진 파일들이다. 고칠 것 같은데 받지 못한 파일은 「필요: 경로」 로 달라고 한 뒤 계획을 세운다.\n" + String.join("\n", names) + "\n";
  }

  /** 지난번 Pull 로 들어온 변경 가운데 이 질문에 걸린 것. 읽지 못해도 질문은 보낸다. */
  private PullChanges.Shared pulled(String question, Attached attached) throws IOException, InterruptedException {
    boolean all = PullLog.about(question);
    VirtualFile current = attached.current();
    StringBuilder text = new StringBuilder();
    for (AiParts.Part p : attached.parts()) if (p.rank() == AiParts.Rank.ASKED || p.rank() == AiParts.Rank.CURRENT) text.append(p.text()).append('\n');
    if (all) onTurn(t -> t.waiting(EiDbBundle.message("ai.pull.reading")));
    try {
      PullChanges.Shared s = whileNotStopped(() -> PullChanges.share(project, question, text.toString(), attached.parts().isEmpty() ? null : current, all));
      if (all && s.sent().isEmpty()) onTurn(t -> t.notice(EiDbBundle.message("ai.pull.none")));
      return s;
    }
    catch (IOException e) {
      if (all) onTurn(t -> t.notice(EiDbBundle.message("ai.pull.failed", e.getMessage())));
      return new PullChanges.Shared("", List.of());
    }
  }

  /** 질문 · 붙인 글이 쓰는 테이블을 db 에서 읽고 무엇을 읽었는지 대화에 적는다. 읽지 못해도 질문은 보낸다. */
  private ChatTables.Found tables(DbConfig db, String question, List<String> before, String given, Attached attached) throws IOException, InterruptedException {
    onTurn(t -> t.waiting(EiDbBundle.message("codeflow.new.db.reading")));
    List<String> files = new ArrayList<>();
    for (AiParts.Part p : attached.parts()) if (p.rank() != AiParts.Rank.IMPORT) files.add(p.text());
    for (AiParts.Part p : attached.parts()) if (p.rank() == AiParts.Rank.IMPORT) files.add(p.text());
    if (given != null) files.add(given);
    ProgressIndicator indicator = new EmptyProgressIndicator();
    ChatTables.Found f;
    try {
      f = whileNotStopped(() -> ChatTables.read(project, indicator, db, question, before, files));
    }
    catch (ProcessCanceledException e) {
      indicator.cancel();
      throw e;
    }
    if (f.error() != null) onTurn(t -> t.notice(EiDbBundle.message("ai.db.failed", db.name, f.error())));
    onTurn(t -> t.waiting(EiDbBundle.message("ai.waiting")));
    return f;
  }

  /** 답의 쿼리를 이미 붙은 접속의 테이블과 견준다. 견줄 수 없으면 null. 실패해도 답은 남긴다. */
  private ChatTables.Checked checked(DbConfig db, String answer) {
    List<String> codes = new ArrayList<>();
    for (AiMarkdown.Block b : AiMarkdown.parse(answer)) if (b.code() && SQL_CODES.contains(AiMarkdown.extension(b.lang()))) codes.add(b.text());
    if (codes.isEmpty() || !DbSessions.get(project).isOpen(db.id)) return null;
    try {
      return whileNotStopped(() -> ChatTables.check(project, db, codes));
    }
    catch (IOException | RuntimeException e) {
      return null;
    }
    catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return null;
    }
  }

  /** 접속이 막혀 있어도 「멈추기」 를 누르면 기다리지 않는다. */
  private <T> T whileNotStopped(Callable<T> work) throws IOException, InterruptedException {
    Future<T> f = ApplicationManager.getApplication().executeOnPooledThread(work);
    while (true) {
      try {
        return f.get(DB_POLL_MILLIS, TimeUnit.MILLISECONDS);
      }
      catch (TimeoutException e) {
        if (stop.get()) throw new ProcessCanceledException();
      }
      catch (ExecutionException e) {
        throw new IOException(String.valueOf(e.getCause().getMessage()), e.getCause());
      }
    }
  }

  /** 매퍼 XML 이나 SQL 파일을 보고 있다. */
  private boolean sqlOpen() {
    Editor editor = FileEditorManager.getInstance(project).getSelectedTextEditor();
    VirtualFile f = editor == null ? null : FileDocumentManager.getInstance().getFile(editor.getDocument());
    return f != null && ("sql".equalsIgnoreCase(f.getExtension()) || "xml".equalsIgnoreCase(f.getExtension()) && MapperDoc.isMapperText(editor.getDocument().getText()));
  }

  /** 답을 멈춘다. 질문에 붙일 것을 찾는 중이면 그것도. */
  private void halt() {
    stop.set(true);
    if (reading != null) reading.cancel();
  }

  private VirtualFile currentFile() {
    Editor editor = FileEditorManager.getInstance(project).getSelectedTextEditor();
    return editor == null ? null : FileDocumentManager.getInstance().getFile(editor.getDocument());
  }

  /** 답의 코드가 부르는, 소스에 없는 메서드들. 견주다 실패해도 답은 남긴다. */
  private List<RealMethods.Invented> invented(VirtualFile current, String answer, List<AiChat.Message> before) {
    List<AiMarkdown.Block> earlier = new ArrayList<>();
    for (AiChat.Message m : before) if (m.role().equals("assistant")) earlier.addAll(AiMarkdown.parse(m.content()));
    try {
      return RealMethods.inAnswer(project, current, AiMarkdown.parse(answer), earlier);
    }
    catch (ProcessCanceledException e) {
      return List.of();
    }
  }

  /** 에디터에서 고치고 아직 저장하지 않은 규칙도 이번 질문부터 쓰게 저장한다. */
  private void saveRules() {
    Path base = AiSourceService.baseDir(project);
    Path common = AiRules.common();
    Path own = base == null ? null : AiRules.project(base);
    FileDocumentManager files = FileDocumentManager.getInstance();
    for (Document d : files.getUnsavedDocuments()) {
      VirtualFile f = files.getFile(d);
      if (f == null || !f.isInLocalFileSystem()) continue;
      Path p = f.toNioPath();
      if (p.equals(common) || p.equals(own)) files.saveDocument(d);
    }
  }

  /** ⋮ 메뉴의 「규칙 파일」: 공통 · 이 프로젝트 규칙을 열거나, 다른 파일로 정하거나, 기본 자리로 돌린다. */
  private final class RulesMenu extends ActionGroup implements DumbAware {
    RulesMenu() {
      super(EiDbBundle.message("ai.rules"), true);
      getTemplatePresentation().setDescription(EiDbBundle.message("ai.rules.tip"));
    }

    @Override
    public AnAction @NotNull [] getChildren(AnActionEvent e) {
      Path base = AiSourceService.baseDir(project);
      DefaultActionGroup menu = new DefaultActionGroup();
      addRules(menu, AiRules.common(), "ai.rules.common", AiRules::chooseCommon);
      if (base != null) {
        menu.addSeparator();
        addRules(menu, AiRules.project(base), "ai.rules.project", f -> AiRules.chooseProject(base, f));
      }
      return menu.getChildren(e);
    }
  }

  /** 규칙 파일 자리를 정한다. null 이면 기본 자리. */
  private interface RulesChooser {
    void choose(Path file) throws IOException;
  }

  /** key: 파일 줄 글. 고르기 · 되돌리기 줄은 key.choose · key.reset. */
  private void addRules(DefaultActionGroup menu, Path now, String key, RulesChooser chooser) {
    menu.add(rulesItem(EiDbBundle.message(key, now.toString()), () -> {
      VirtualFile vf = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(AiRules.ensure(now));
      if (vf != null) FileEditorManager.getInstance(project).openFile(vf, true);
    }));
    menu.add(rulesItem(EiDbBundle.message(key + ".choose"), () -> {
      VirtualFile f = FileChooser.chooseFile(
        FileChooserDescriptorFactory.createSingleFileDescriptor().withExtensionFilter(EiDbBundle.message("ai.rules.filter"), RULES_EXTENSIONS),
        project, LocalFileSystem.getInstance().refreshAndFindFileByNioFile(now));
      if (f == null) return;
      chooser.choose(f.toNioPath());
      setStatus(EiDbBundle.message(key, f.getPresentableUrl()));
    }));
    if (!AiRules.isChosen(now)) return;
    menu.add(rulesItem(EiDbBundle.message(key + ".reset"), () -> {
      chooser.choose(null);
      setStatus(EiDbBundle.message(key + ".reset"));
    }));
  }

  private AnAction rulesItem(String text, ThrowableRunnable<IOException> run) {
    AnAction item = DumbAwareAction.create(e -> {
      try {
        run.run();
      }
      catch (IOException ex) {
        setStatus(ex.getMessage());
      }
    });
    // 경로의 밑줄을 단축 글자로 읽지 않게.
    item.getTemplatePresentation().setText(text, false);
    return item;
  }

  private void finishAsk() {
    ApplicationManager.getApplication().invokeLater(() -> {
      if (turn != null) turn.finish();
      turn = null;
      busy = false;
      Runnable after = afterPlan;
      afterPlan = null;
      updateButtons();
      if (after != null) after.run();
      PlanCard made = autoRun;
      autoRun = null;
      if (made != null && made == card && !stop.get()) made.auto();
      stepped();
      // 답하다 꺼진 엔진을 버튼에 맞춘다.
      refreshEngine();
    });
  }

  /** 질문에 붙일 파일들. real: 실제 메서드 목록과 사용 예, state: 에러 · 열린 파일 따위 지금 상태, sent: state 에 든 것을 화면에 적는 글, current: 보고 있던 파일(없으면 null). */
  private record Attached(List<AiParts.Part> parts, StringBuilder real, StringBuilder state, List<String> sent, VirtualFile current) {
    void add(String kind, VirtualFile f, String text, AiParts.Rank rank, Set<String> names) {
      Path path = f.isInLocalFileSystem() ? f.toNioPath() : null;
      add("[" + kind + ": " + f.getName() + "]", f.getName(), path, text, Set.of(), path != null && AiSource.named(path, names) ? AiParts.Rank.ASKED : rank);
    }

    /** 이미 있는 파일이면 흐름이 지나가는 이름만 더하고, 먼저 채울 차례면 앞당긴다. */
    void add(String head, String name, Path path, String text, Set<String> uses, AiParts.Rank rank) {
      for (int k = 0; path != null && k < parts.size(); k++) {
        AiParts.Part p = parts.get(k);
        if (!path.equals(p.path()) || AiParts.selection(p) != head.startsWith("[" + AiParts.SELECTION)) continue;
        Set<String> all = new LinkedHashSet<>(p.uses());
        all.addAll(uses);
        parts.set(k, new AiParts.Part(p.head(), p.name(), path, p.text(), all, rank.compareTo(p.rank()) < 0 ? rank : p.rank()));
        return;
      }
      parts.add(new AiParts.Part(head, name, path, text, uses, rank));
    }

    /** 질문이 말한 files 와 현재 파일만 남긴다. */
    void only(Set<Path> files, Path current) {
      parts.removeIf(p -> p.path() != null && !files.contains(p.path()) && !p.path().equals(current));
      parts.replaceAll(p -> p.path() == null || !p.path().equals(current) || p.rank() != AiParts.Rank.ASKED ? p : new AiParts.Part(p.head(), p.name(), p.path(), p.text(), p.uses(), AiParts.Rank.CURRENT));
    }

    /** 대화 · 찾은 소스가 자리를 다 써도 통째로 갈 파일들. 잘릴 수 있으면 메서드 목록이라도 가야 한다. */
    Set<Path> surelyWhole() { return AiParts.fit(parts, Set.of(), AiParts.TOTAL_LIMIT - AiParts.HISTORY_LIMIT - SOURCE_LIMIT - 2 * RealMethods.LIMIT).whole(); }
  }

  /** 읽기 동작 안에서 Moa 가 아는 지금 상태를 out 에 더한다: 보고 있는 파일의 에러 · 열린 파일 · 커밋하지 않은 파일. */
  private void state(Attached out) {
    VirtualFile current = out.current();
    if (current == null) return;
    Document doc = FileDocumentManager.getInstance().getDocument(current);
    List<String> errors = new ArrayList<>();
    if (doc != null) {
      DaemonCodeAnalyzerEx.processHighlights(doc, project, HighlightSeverity.ERROR, 0, doc.getTextLength(), h -> {
        if (h.getDescription() != null) errors.add(doc.getLineNumber(Math.min(h.getActualStartOffset(), doc.getTextLength())) + 1 + "번째 줄: " + h.getDescription());
        return errors.size() < STATE_ERRORS;
      });
    }
    if (errors.size() >= STATE_ERRORS) AiCuts.note("에디터 에러 " + STATE_ERRORS + "개", current.getName() + " 의 에러를 여기까지만 보냄");
    if (!errors.isEmpty()) {
      out.state().append("\n[에디터에 표시된 에러: ").append(current.getName()).append("]\n").append(String.join("\n", errors)).append('\n');
      out.sent().add(EiDbBundle.message("ai.sent.errors", current.getName(), errors.size()));
    }
    files("ai.sent.open", "열어 둔 파일", List.of(FileEditorManager.getInstance(project).getOpenFiles()), out);
    files("ai.sent.changed", "고치고 커밋하지 않은 파일", ChangeListManager.getInstance(project).getAffectedFiles(), out);
  }

  private void files(String key, String head, List<VirtualFile> files, Attached out) {
    List<String> paths = new ArrayList<>();
    for (VirtualFile f : files) if (!f.equals(out.current()) && SourceFinder.source(f)) paths.add(SourceFinder.path(project, f));
    if (paths.isEmpty()) return;
    List<String> told = AiCuts.first(paths, STATE_FILES, head);
    out.state().append("\n[").append(head).append("] ").append(String.join(", ", told)).append(more(paths.size() - told.size())).append('\n');
    out.sent().add(EiDbBundle.message(key, paths.size()));
  }

  /** 읽기 동작 안에서 out 에 더한다: 보고 있는 파일 · import 하거나 같은 패키지에서 쓰는 프로젝트 클래스 · 짝 매퍼 XML · 프런트 import · JSP/HTML 이 붙인 파일. names 에 이름이 있는 파일은 통째로. 쓰는 매퍼의 XML 도. */
  private void context(Set<String> names, Attached out) {
    Editor editor = FileEditorManager.getInstance(project).getSelectedTextEditor();
    if (editor == null) return;
    Document doc = editor.getDocument();
    VirtualFile vf = FileDocumentManager.getInstance().getFile(doc);
    if (vf == null) return;
    SelectionModel sel = editor.getSelectionModel();
    // 이름을 부르면 고른 부분이 있어도 파일을 통째로 보낸다.
    boolean named = vf.isInLocalFileSystem() && AiSource.named(vf.toNioPath(), names);
    // 고른 글만으로는 흐름을 알 수 없으니 파일도 같이 보낸다. 이름을 부른 파일이면 고른 글은 그 안에 있다.
    if (sel.hasSelection() && !named) out.add(AiParts.SELECTION, vf, String.valueOf(sel.getSelectedText()), AiParts.Rank.CURRENT, names);
    out.add("현재 파일", vf, doc.getText(), AiParts.Rank.CURRENT, names);
    PsiFile psi = PsiManager.getInstance(project).findFile(vf);
    // 인덱싱 중에는 참조를 풀 수 없어 현재 파일만 보낸다.
    if (psi instanceof PsiJavaFile java && !DumbService.isDumb(project)) {
      ProjectFileIndex index = ProjectFileIndex.getInstance(project);
      int added = 0;
      Set<PsiClass> used = new LinkedHashSet<>();
      if (java.getImportList() != null) {
        List<PsiImportStatementBase> imports = new ArrayList<>(List.of(java.getImportList().getAllImportStatements()));
        // 이름을 부른 클래스가 개수 한도에 밀리지 않게 앞으로.
        imports.sort(Comparator.comparing(i -> !namedImport(i, names)));
        for (PsiImportStatementBase imp : imports) {
          if (added >= CLASS_COUNT) {
            AiCuts.note("참조 클래스 " + CLASS_COUNT + "개", vf.getName() + " 의 import 를 " + imp.getText() + " 부터 붙이지 않음");
            break;
          }
          if (!(imp.resolve() instanceof PsiClass cls) || cls.getContainingFile() == null) continue;
          VirtualFile f = cls.getContainingFile().getVirtualFile();
          if (f == null || !index.isInSourceContent(f)) continue;
          out.add("참조 클래스", f, cls.getContainingFile().getText(), AiParts.Rank.IMPORT, names);
          used.add(cls);
          added++;
        }
      }
      // 같은 패키지의 클래스는 import 에 나오지 않는다.
      Set<String> seen = new HashSet<>();
      int near = 0;
      for (PsiJavaCodeReferenceElement ref : PsiTreeUtil.findChildrenOfType(java, PsiJavaCodeReferenceElement.class)) {
        if (near >= CLASS_COUNT) {
          AiCuts.note("참조 클래스 " + CLASS_COUNT + "개", vf.getName() + " 이 쓰는 같은 패키지 클래스를 " + ref.getReferenceName() + " 부터 붙이지 않음");
          break;
        }
        if (ref.isQualified() || ref.getReferenceName() == null || !seen.add(ref.getReferenceName())) continue;
        if (!(ref.resolve() instanceof PsiClass cls) || cls.getContainingFile() == null || cls.getContainingFile().equals(java)) continue;
        VirtualFile f = cls.getContainingFile().getVirtualFile();
        if (f == null || !f.getParent().equals(vf.getParent()) || !index.isInSourceContent(f)) continue;
        out.add("참조 클래스", f, cls.getContainingFile().getText(), AiParts.Rank.IMPORT, names);
        used.add(cls);
        near++;
      }
      used.addAll(List.of(java.getClasses()));
      for (PsiClass cls : used) {
        if (!cls.isInterface() || cls.getQualifiedName() == null) continue;
        for (VirtualFile xml : MapperFiles.xmlFor(project, cls.getQualifiedName())) {
          Document xd = FileDocumentManager.getInstance().getDocument(xml);
          if (xd == null) continue;
          out.add("매퍼 XML", xml, xd.getText(), AiParts.Rank.IMPORT, names);
        }
      }
    }
    else if (FRONT_EXTS.contains(vf.getExtension()) || PAGE_FILES.contains(vf.getExtension())) {
      boolean page = PAGE_FILES.contains(vf.getExtension());
      VirtualFile config = page ? null : aliasConfig(vf);
      Document configDoc = config == null ? null : FileDocumentManager.getInstance().getDocument(config);
      String configText = configDoc == null ? "" : configDoc.getText();
      int added = 0;
      for (String spec : page ? AiPrompt.pageRefs(doc.getText()) : AiPrompt.frontImports(doc.getText())) {
        if (added >= CLASS_COUNT) {
          AiCuts.note("참조 파일 " + CLASS_COUNT + "개", vf.getName() + " 의 import 를 " + spec + " 부터 붙이지 않음");
          break;
        }
        VirtualFile f = page ? pageFile(vf, spec) : frontFile(vf, spec, config, configText);
        if (f == null || f.equals(vf) || f.getName().contains(MIN_MARK)) continue;
        Document fd = FileDocumentManager.getInstance().getDocument(f);
        if (fd == null) continue;
        out.add("참조 파일", f, fd.getText(), AiParts.Rank.IMPORT, names);
        added++;
      }
    }
  }

  private static boolean namedImport(PsiImportStatementBase imp, Set<String> names) {
    PsiJavaCodeReferenceElement ref = imp.getImportReference();
    return ref != null && ref.getReferenceName() != null && names.contains(ref.getReferenceName().toLowerCase(Locale.ROOT));
  }

  /**
   * 프런트 import 경로를 파일로: ./ · ../ 는 현재 파일 폴더에서. 그 밖은 jsconfig · tsconfig 의 paths · baseUrl 로 먼저 풀고,
   * 안 풀린 @/ · ~/ 는 위로 올라가 처음 만나는 src 폴더에서. 꾸러미 이름처럼 파일로 풀리지 않으면 null.
   */
  private static VirtualFile frontFile(VirtualFile from, String spec, VirtualFile config, String configText) {
    if (spec.startsWith("./") || spec.startsWith("../")) return pick(from.getParent(), spec);
    if (config != null) {
      for (String rel : AiPrompt.aliasTargets(configText, spec)) {
        VirtualFile f = pick(config.getParent(), rel);
        if (f != null) return f;
      }
    }
    if (!spec.startsWith("@/") && !spec.startsWith("~/")) return null;
    VirtualFile base = from.getParent();
    while (base != null && !base.getName().equals(SRC_DIR)) base = base.getParent();
    return pick(base, spec.substring(2));
  }

  /** 확장자를 뺀 경로는 FRONT_EXTS 차례로 붙여 보고, 폴더면 그 안의 index 를 찾는다. Vue · JS · TS 가 아니면 null. */
  private static VirtualFile pick(VirtualFile base, String rest) {
    if (base == null) return null;
    VirtualFile exact = base.findFileByRelativePath(rest);
    if (exact != null && !exact.isDirectory()) return FRONT_EXTS.contains(exact.getExtension()) ? exact : null;
    for (String ext : FRONT_EXTS) {
      VirtualFile f = base.findFileByRelativePath(rest + "." + ext);
      if (f != null && !f.isDirectory()) return f;
    }
    for (String ext : FRONT_EXTS) {
      VirtualFile f = base.findFileByRelativePath(rest + "/index." + ext);
      if (f != null && !f.isDirectory()) return f;
    }
    return null;
  }

  /** 위로 올라가 처음 만나는 jsconfig.json · tsconfig.json. 없으면 null. */
  private static VirtualFile aliasConfig(VirtualFile from) {
    for (VirtualFile d = from.getParent(); d != null; d = d.getParent()) {
      for (String name : ALIAS_CONFIGS) {
        VirtualFile f = d.findChild(name);
        if (f != null && !f.isDirectory()) return f;
      }
    }
    return null;
  }

  /**
   * JSP · HTML 이 붙인 경로를 파일로: / 로 시작하면 웹 뿌리에서(못 찾으면 맨 앞 칸을 컨텍스트 경로로 보고 떼고 다시), 아니면 현재 파일 폴더에서.
   * .tag 가 없으면 .tagx 도 본다. PAGE_EXTS 가 아니면 null.
   */
  private static VirtualFile pageFile(VirtualFile from, String spec) {
    boolean absolute = spec.startsWith("/");
    VirtualFile base = absolute ? webRoot(from) : from.getParent();
    if (base == null) return null;
    String rest = absolute ? spec.substring(1) : spec;
    VirtualFile f = pageAt(base, rest);
    int slash = rest.indexOf('/');
    if (f == null && absolute && slash > 0) f = pageAt(base, rest.substring(slash + 1));
    return f;
  }

  private static VirtualFile pageAt(VirtualFile base, String rest) {
    VirtualFile f = base.findFileByRelativePath(rest);
    if (f == null && rest.endsWith(".tag")) f = base.findFileByRelativePath(rest + "x");
    return f == null || f.isDirectory() || !PAGE_EXTS.contains(f.getExtension()) ? null : f;
  }

  /** 위로 올라가며: WEB-INF 를 가진 폴더, webapp · WebContent · static · public 폴더, static 폴더를 가진 곳이면 그 static. */
  private static VirtualFile webRoot(VirtualFile from) {
    for (VirtualFile d = from.getParent(); d != null; d = d.getParent()) {
      if (d.findChild(WEB_INF) != null || WEB_ROOT_NAMES.contains(d.getName())) return d;
      VirtualFile statics = d.findChild(STATIC_DIR);
      if (statics != null && statics.isDirectory()) return statics;
    }
    return null;
  }

  private static String cut(String text, int limit) {
    if (text.length() <= limit) return text;
    AiCuts.note("글 길이 " + limit + "자", (text.length() - limit) + "자를 줄임. 줄인 곳의 첫머리: " + text.substring(limit, Math.min(text.length(), limit + 80)));
    return text.substring(0, limit) + "\n…(길어서 " + (text.length() - limit) + "자 줄임)";
  }

  /** 답의 코드를 넣는다. shown 은 원본과 견준 것(없으면 null). */
  private void put(AiTranscript.Put how, String code, AiTranscript.Shown shown) {
    switch (how) {
      case CARET -> atCaret(code);
      // 새 파일이나 새로 더하는 코드는 넣을 곳을 창에서 보인다.
      case ADD, CREATE -> shown.apply().accept(false);
      case REPLACE, KEEP -> {
        boolean keep = how == AiTranscript.Put.KEEP;
        VirtualFile file = shown == null || shown.file() == null ? currentFile() : shown.file();
        AnswerApply.replace(project, code, shown == null || shown.file() != null && shown.apply() == null ? "" : shown.was(), above(code), file, pending(), shown == null || shown.apply() == null ? null : () -> shown.apply().accept(keep), keep,
                            f -> setStatus(EiDbBundle.message(keep ? "ai.put.kept" : "ai.put.replaced", f.getName())), () -> {
          VirtualFile at = currentFile();
          String message = EiDbBundle.message("ai.put.nowhere", at == null ? "" : at.getName());
          // 새 클래스를 보고 있는 파일 가운데에 넣지 않게 「아니요」 를 먼저 고른다.
          if (at == null) setStatus(EiDbBundle.message("ai.no.editor"));
          else if (Messages.showDialog(project, message, EiDbBundle.message("ai.put.caret"), new String[]{Messages.getYesButton(), Messages.getNoButton()}, 1, Messages.getQuestionIcon()) == 0) atCaret(code);
        });
      }
    }
  }

  /** 답에서 code 바로 위에 적은 말(HTML). 모르거나 같은 코드가 다른 말 아래에 또 있으면 빈 글. */
  private String above(String code) {
    for (int k = history.size() - 1; k >= 0; k--) {
      if (!history.get(k).role().equals("assistant")) continue;
      String head = "";
      Set<String> found = new HashSet<>();
      for (AiMarkdown.Block b : AiMarkdown.parse(history.get(k).content())) {
        if (!b.code()) head = b.text();
        else if (b.text().equals(code)) found.add(head);
      }
      if (!found.isEmpty()) return found.size() == 1 ? found.iterator().next() : "";
    }
    return "";
  }

  /** 코드를 에디터 커서 자리(고른 글이 있으면 그 자리)에 넣는다. */
  private void atCaret(String code) {
    Editor editor = FileEditorManager.getInstance(project).getSelectedTextEditor();
    if (editor == null) {
      setStatus(EiDbBundle.message("ai.no.editor"));
      return;
    }
    Document doc = editor.getDocument();
    if (!doc.isWritable()) {
      setStatus(EiDbBundle.message("ai.no.editor"));
      return;
    }
    WriteCommandAction.runWriteCommandAction(project, EiDbBundle.message("ai.put.caret"), null, () -> {
      SelectionModel sel = editor.getSelectionModel();
      int start = sel.hasSelection() ? sel.getSelectionStart() : editor.getCaretModel().getOffset();
      int end = sel.hasSelection() ? sel.getSelectionEnd() : start;
      doc.replaceString(start, end, code);
      editor.getCaretModel().moveToOffset(start + code.length());
      sel.removeSelection();
    });
  }

  /** 받는 중인 차례에 화면 스레드에서 적는다. 「새 대화」 로 지웠으면 버린다. */
  private void onTurn(Consumer<AiTranscript.Turn> change) {
    ApplicationManager.getApplication().invokeLater(() -> {
      if (turn != null) change.accept(turn);
    });
  }

  private void setStatus(String text) {
    ApplicationManager.getApplication().invokeLater(() -> showStatus(text));
  }

  /** 상자 밑 한 줄. 넘치는 글은 … 로 줄고 마우스를 올리면 다 보인다. */
  private void showStatus(String text) {
    status.setText(text);
    status.setToolTipText(text);
  }

  @Override
  public void dispose() {
    halt();
  }

  public static final class Factory implements ToolWindowFactory, DumbAware {
    @Override
    public void init(@NotNull ToolWindow toolWindow) {
      toolWindow.setStripeTitle(EiDbBundle.message("toolwindow.stripe.ei.db.AiChat"));
    }

    @Override
    public boolean shouldBeAvailable(@NotNull Project project) {
      return AiAvailability.usable();
    }

    @Override
    public void createToolWindowContent(@NotNull Project project, @NotNull ToolWindow toolWindow) {
      AiChatWindow panel = new AiChatWindow(project);
      Content c = ContentFactory.getInstance().createContent(panel, "", false);
      c.setDisposer(panel);
      c.setPreferredFocusableComponent(panel.input);
      toolWindow.getContentManager().addContent(c);
      AnAction fresh = DumbAwareAction.create(e -> panel.clear());
      fresh.getTemplatePresentation().setText(EiDbBundle.message("ai.new"));
      fresh.getTemplatePresentation().setIcon(AllIcons.General.Add);
      toolWindow.setTitleActions(List.of(fresh));
      AnAction folder = DumbAwareAction.create(e -> panel.chooseHome());
      folder.getTemplatePresentation().setText(EiDbBundle.message("ai.folder"));
      toolWindow.setAdditionalGearActions(new DefaultActionGroup(folder, panel.new RulesMenu()));
    }
  }

  /** 「AI 대화」 창을 열고 정해진 글과 질문을 보낸다(오류 · 충돌 설명, 매퍼 점검). */
  public static void send(Project project, String shown, String question, String context) { send(project, shown, question, context, true); }

  /** search 가 false 면 context 의 소스만 보낸다. */
  public static void send(Project project, String shown, String question, String context, boolean search) {
    ToolWindow w = ToolWindowManager.getInstance(project).getToolWindow(ID);
    if (w == null) return;
    w.activate(() -> {
      Content c = w.getContentManager().getContent(0);
      if (c != null && c.getComponent() instanceof AiChatWindow panel) panel.askExternal(shown, question, context, search);
    });
  }

  /** 「AI 에게 물어보기」: 창을 열고 「현재 파일」을 켠 뒤 입력 칸으로 간다(고른 글이 같이 간다). */
  public static void focusInput(Project project) {
    ToolWindow w = ToolWindowManager.getInstance(project).getToolWindow(ID);
    if (w == null) return;
    w.activate(() -> {
      Content c = w.getContentManager().getContent(0);
      if (c != null && c.getComponent() instanceof AiChatWindow panel) {
        panel.withFile.setSelected(true);
        panel.input.requestFocusInWindow();
      }
    });
  }

  /** IDE 를 끌 때 이 IDE 가 켠 엔진만 끈다(도우미 프로그램이 켠 엔진은 그대로). */
  public static final class Shutdown implements AppLifecycleListener {
    @Override
    public void appWillBeClosed(boolean isRestart) {
      try {
        if (STARTED_HERE.get()) AiEngine.stop();
        else if (HELPER_HERE.get()) AiEngine.stopHelper();
      }
      catch (IOException e) {
        // IDE 가 꺼지는 중이라 알릴 곳이 없다. 엔진은 다음에 켤 때 기록을 보고 다시 쓴다.
      }
    }
  }

  /** Moa 메뉴: 「AI 대화」 창 열기. */
  public static final class Open extends AnAction implements DumbAware {
    @Override
    public void actionPerformed(@NotNull AnActionEvent e) {
      Project project = e.getProject();
      if (project == null) return;
      ToolWindow w = ToolWindowManager.getInstance(project).getToolWindow(ID);
      if (w != null) w.activate(null);
    }

    @Override
    public void update(@NotNull AnActionEvent e) {
      e.getPresentation().setEnabledAndVisible(e.getProject() != null && AiAvailability.usable());
    }

    @Override
    public @NotNull com.intellij.openapi.actionSystem.ActionUpdateThread getActionUpdateThread() {
      return com.intellij.openapi.actionSystem.ActionUpdateThread.BGT;
    }
  }
}
