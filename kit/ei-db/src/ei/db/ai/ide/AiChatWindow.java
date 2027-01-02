package ei.db.ai.ide;

import com.intellij.codeInsight.daemon.impl.DaemonCodeAnalyzerEx;
import com.intellij.icons.AllIcons;
import com.intellij.ide.AppLifecycleListener;
import com.intellij.ide.DataManager;
import com.intellij.ide.actions.RevealFileAction;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.lang.annotation.HighlightSeverity;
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
import com.intellij.openapi.options.ShowSettingsUtil;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.IndexNotReadyException;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ProjectFileIndex;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.io.FileUtil;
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
import com.intellij.ui.JBColor;
import com.intellij.ui.awt.RelativePoint;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextArea;
import com.intellij.ui.components.TextComponentEmptyText;
import com.intellij.ui.components.panels.NonOpaquePanel;
import com.intellij.ui.content.Content;
import com.intellij.ui.content.ContentFactory;
import com.intellij.ui.scale.JBUIScale;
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
import ei.db.DbConfig;
import ei.db.DbKind;
import ei.db.DbSessions;
import ei.db.DbSettings;
import ei.db.EiDbBundle;
import ei.db.Notify;
import ei.db.ai.AiChat;
import ei.db.ai.AiCuts;
import ei.db.ai.AiEngine;
import ei.db.ai.AiGpus;
import ei.db.ai.AiImages;
import ei.db.ai.AiItems;
import ei.db.ai.AiLinks;
import ei.db.ai.AiMarkdown;
import ei.db.ai.AiMd;
import ei.db.ai.AiMemo;
import ei.db.ai.AiParts;
import ei.db.ai.AiPrompt;
import ei.db.ai.AiRules;
import ei.db.ai.AiSource;
import ei.db.ai.AiTalks;
import ei.db.ai.AiSql;
import ei.db.ai.AiTokens;
import ei.db.ai.AiTools;
import ei.db.ai.app.WrapFlow;
import ei.db.bench.DbErrors;
import ei.db.console.ConsoleRun;
import ei.db.front.AiEdits;
import ei.db.front.FixRank;
import ei.db.front.Plan;
import ei.db.front.PullLog;
import ei.db.mybatis.AnswerApply;
import ei.db.mybatis.AnswerFiles;
import ei.db.mybatis.AnswerSteps;
import ei.db.mybatis.AnswerWhole;
import ei.db.mybatis.ChatTables;
import ei.db.mybatis.MapperDoc;
import ei.db.mybatis.MapperFiles;
import ei.db.mybatis.MapperPart;
import ei.db.mybatis.MyBatisRunDialog;
import ei.db.mybatis.SourceFinder;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.concurrency.CancellablePromise;

import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import javax.swing.*;
import javax.swing.text.DefaultEditorKit;

/**
 * 「AI 대화」 도구 창: AI 도우미 폴더의 엔진(llama-server)과 대화한다. 엔진은 도우미 프로그램과 같이 쓴다.
 * 「메모리식 설계」(AiMemo): AI 가 도구로 소스를 찾아 읽고 정리(md)를 먼저 쓴다. 정할 것을 하나씩 정하고, 「진행」 · 「착수」 라고 한 뒤에만 코드를 쓴다.
 * 「소스 찾기」를 끄면 도구 없이 보고 있는 파일과, 자바면 import 한 프로젝트 클래스 · 짝 매퍼 XML, Vue · JS · TS 면 import 한 파일만 붙여 묻는다.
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
  /** 「지금 상태」 로 보내는 에러 · 파일 이름 수. */
  private static final int STATE_ERRORS = 10;
  /** 소스 색인을 다시 훑는 간격(바뀐 파일만 다시 읽는다). */
  private static final long SOURCE_REFRESH_MILLIS = 60_000;
  /** 현재 파일이 import 한(같은 패키지에서 쓰는) 파일을 보내는 수. */
  private static final int CLASS_COUNT = 20;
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

  private static final String TALKS = "대화";
  private static final String EFFORT_KEY = "ei.db.ai.effort";
  /** 뒤에 모델 파일 이름을 붙인다. */
  private static final String EFFORTS_KEY = "ei.db.ai.levels.";
  private static final String DEFAULT_EFFORT = "high";
  /** 이 프로젝트에서 고른 접속 id. 「DB 안 씀」 이면 NO_DB, 고른 적이 없으면 빈 글. */
  private static final String DB_KEY = "ei.db.ai.connection";
  private static final String NO_DB = "none";
  /** 테이블과 견줄 답의 코드. */
  private static final Set<String> SQL_CODES = Set.of("xml", "sql");

  private final Project project;
  private final ExecutorService saver = AppExecutorUtil.createBoundedApplicationPoolExecutor("Moa AI talks", 1);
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
  /** 지시문을 뺀, 엔진과 주고받은 글 모두(질문 · 도구 호출과 결과 · 답). 다음 질문이 그대로 잇는다. 화면 스레드에서만 읽고 쓴다. */
  private List<AiChat.Message> live = new ArrayList<>();
  /** 지금 이야기하는 정리. 없으면 null. 화면 스레드에서만 읽고 쓴다. */
  private AiMemo.Paper paper;
  /** 이 대화에서 AI 가 읽은 파일들. */
  private Map<Path, Integer> readFiles = Map.of();
  /** 다음 질문 앞에 붙여 AI 에게 알릴 것(빌드해 본 결과). */
  private String aside = "";
  /** history 의 앞 memoTo 개를 요약한 글. */
  private String memo = "";
  private int memoTo;
  /** 마지막으로 고친 파일들의 목록. 없으면 null. 화면 스레드에서만 읽고 쓴다. */
  private AiFilesPanel panel;
  /** 코드를 쓰다 멈춘 정리. 다시 진행하면 남은 파일부터 쓴다. */
  private volatile String halted = "";
  /** halted 의 파일 가운데 이미 소스에 적용한 것의 경로. */
  private Set<String> done = Set.of();
  /** 이번에 지금까지 고친 파일 수. */
  private volatile int fixed;
  /** 답을 받지 못하고 끝났다. 적어 둔 다음 말을 보내지 않는다. */
  private volatile boolean broken;
  /** 답을 받는 동안 적은 다음 말들. 답이 끝나면 차례로 보낸다. 화면 스레드에서만 읽고 쓴다. */
  private final List<Later> later = new ArrayList<>();
  private final JPanel laterRow = new NonOpaquePanel(new AiTranscript.Stack(2));
  /** 이 대화를 남긴 파일. 「새 대화」 마다 새로 만든다. */
  private AtomicReference<Path> talkFile = new AtomicReference<>();
  /** 다음 질문에 붙일 그림. 보낸 뒤 비운다. */
  private final List<String> images = new ArrayList<>();
  private final AiPics picsRow = new AiPics(FlowLayout.LEFT);
  private final AtomicBoolean stop = new AtomicBoolean();
  /** 질문에 붙일 것을 찾는 일. */
  private CancellablePromise<?> reading;
  /** 이 대화에 마지막으로 적은 규칙 파일 알림. 같은 알림을 질문마다 되풀이하지 않는다. */
  private volatile List<String> rulesNotices = List.of();
  /** 답을 받는 중인 차례. 화면 스레드에서만 읽고 쓴다. 없으면 null. */
  private AiTranscript.Turn turn;

  private record Later(String text, List<String> pics) {}

  /** AUTO: 질문을 보고 정한다. EXPLAIN: 말로만 답한다. CODE: 정리 없이 바로 코드를 쓴다. */
  private enum Want { AUTO, EXPLAIN, CODE }

  /**
   * 질문 하나. given: 다른 화면에서 준 글(없으면 null), go: 정리대로 코드를 쓰라는 말인가, pics: 그림,
   * live · past · old: 앞에서 주고받은 글 · 화면에 보인 앞 대화 · 그보다 앞의 요약, aside: 먼저 알릴 것, paper: 이야기하는 정리(없으면 null), works: 앞에서 고치고 아직 적용하지 않은 파일들, done: 멈춘 일을 이을 때 이미 적용한 파일들의 경로.
   */
  private record Ask(String shown, String question, String given, Want want, boolean go, List<String> pics, List<AiChat.Message> live, List<AiChat.Message> past, String old, String aside,
                     AiMemo.Paper paper, Map<Path, Integer> read, String effort, DbConfig db, boolean aboutDb, boolean source, List<AnswerSteps.Work> works, List<String> done) {
    /** 코드를 받는 차례인가. */
    boolean code() { return go || want == Want.CODE; }
    /** 정리 파일에 남길 요청 글. */
    String asked() { return given == null ? question : shown; }
  }

  private AiChatWindow(Project project) {
    super(new BorderLayout());
    this.project = project;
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
    row.add(suggestion("ai.ask.explain", AiPrompt.FILE_EXPLAIN_QUESTION, Want.EXPLAIN));
    row.add(suggestion("ai.ask.bug", AiPrompt.FILE_BUG_QUESTION, Want.EXPLAIN));
    row.add(suggestion("ai.ask.query", AiPrompt.FILE_QUERY_QUESTION, Want.AUTO));
    row.add(suggestion("ai.ask.comment", AiPrompt.FILE_COMMENT_QUESTION, Want.CODE));
    row.add(AiChip.outlined(EiDbBundle.message("ai.ask.pull"), () -> {
      if (!busy) start(EiDbBundle.message("ai.ask.pull"), AiPrompt.PULL_QUESTION, null, Want.EXPLAIN);
    }));
    JPanel p = new NonOpaquePanel(new BorderLayout(0, JBUI.scale(10)));
    p.setBorder(JBUI.Borders.emptyTop(40));
    p.add(title, BorderLayout.NORTH);
    p.add(row, BorderLayout.CENTER);
    return p;
  }

  private AiChip suggestion(String key, String question, Want want) {
    String label = EiDbBundle.message(key);
    return AiChip.outlined(label, () -> {
      if (busy) return;
      if (FileEditorManager.getInstance(project).getSelectedTextEditor() == null) {
        setStatus(EiDbBundle.message("ai.no.file"));
        return;
      }
      withFile.setSelected(true);
      start(label, question, null, want);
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
    // 글이 자주 바뀌는 파일 이름을 뒤에 두어 앞의 버튼 자리가 움직이지 않는다.
    JPanel sends = new AiChip.Row(4);
    sends.add(AiChip.button("", AllIcons.General.Add, EiDbBundle.message("ai.image.tip"), this::pickImage));
    sends.add(withSource);
    sends.add(dbButton);
    sends.add(withFile);
    AiChip.Row runs = new AiChip.Row(4);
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
    laterRow.setVisible(false);
    box.add(laterRow, BorderLayout.NORTH);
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
    p.setBorder(JBUI.Borders.empty(4, AiTranscript.SIDE, 8, AiTranscript.SIDE));
    p.add(box, BorderLayout.CENTER);
    p.add(status, BorderLayout.SOUTH);

    // IDE 의 붙여넣기보다 먼저 받아야 그림이 붙는다.
    DumbAwareAction.create(e -> paste()).registerCustomShortcutSet(CommonShortcuts.getPaste(), input);
    bind(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "ai.send", this::ask);
    bind(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, KeyEvent.CTRL_DOWN_MASK), "ai.send", this::ask);
    input.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, KeyEvent.SHIFT_DOWN_MASK), DefaultEditorKit.insertBreakAction);
    send.addActionListener(e -> {
      if (busy) {
        halt();
        giveBackAll();
      }
      else ask();
    });
    return p;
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
    giveBackAll();
    // 비교 창에서 고친 것은 지금 대화에 남긴다.
    if (panel != null) panel.retire();
    panel = null;
    turn = null;
    history.clear();
    live = new ArrayList<>();
    paper = null;
    readFiles = Map.of();
    aside = "";
    memo = "";
    memoTo = 0;
    tokens.show(AiTokens.NONE);
    sentParts = List.of();
    halted = "";
    done = Set.of();
    talkFile = new AtomicReference<>();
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
    input.getEmptyText().setText(EiDbBundle.message(busy ? "ai.input.next" : "ai.input.hint"));
    send.showStop(busy, EiDbBundle.message(busy ? "ai.stop" : "ai.send"));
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
    if (busy) {
      halt();
      giveBackAll();
    }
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
      broken = true;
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
                broken = true;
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
          broken = true;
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
          broken = true;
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
    if (question.isEmpty()) return;
    input.setText("");
    if (busy) {
      later.add(new Later(question, List.copyOf(images)));
      images.clear();
      updateImageInfo();
      showLater();
    }
    else start(question, question, null, Want.AUTO);
  }

  /** 적어 둔 다음 말들. 누르면 입력 필드로 가져오고, ✕ 로 뺀다. */
  private void showLater() {
    laterRow.removeAll();
    for (Later one : later) {
      String text = one.text().lines().findFirst().orElse("") + (one.pics().isEmpty() ? "" : " " + EiDbBundle.message("ai.image.count", one.pics().size()));
      JPanel row = new AiChip.Row(2);
      row.add(AiChip.button(text, AllIcons.Vcs.History, EiDbBundle.message("ai.later.tip"), () -> {
        if (later.remove(one)) giveBack(List.of(one));
      }));
      row.add(AiChip.button("", AllIcons.Actions.Close, EiDbBundle.message("ai.later.remove"), () -> {
        later.remove(one);
        showLater();
      }));
      laterRow.add(row);
    }
    laterRow.setVisible(!later.isEmpty());
    revalidate();
    repaint();
  }

  /** 보내지 않은 말을 입력 필드의 글 앞에 돌려놓는다. */
  private void giveBack(List<Later> some) {
    List<String> texts = new ArrayList<>();
    List<String> pics = new ArrayList<>();
    for (Later one : some) {
      texts.add(one.text());
      pics.addAll(one.pics());
    }
    if (!input.getText().isBlank()) texts.add(input.getText());
    input.setText(String.join("\n", texts));
    images.addAll(0, pics);
    updateImageInfo();
    showLater();
  }

  /** 적어 둔 다음 말을 모두 입력 필드에 돌려놓는다. */
  private void giveBackAll() {
    if (later.isEmpty()) return;
    List<Later> all = List.copyOf(later);
    later.clear();
    giveBack(all);
  }

  /** 답이 끝난 뒤: 적어 둔 다음 말을 보낸다. 답을 받지 못했으면 입력 필드에 돌려놓는다. 멈춘 뒤에 남은 것은 멈추고 나서 적은 말이라 보낸다. */
  private void sendLater() {
    if (later.isEmpty() || busy) return;
    if (broken && !stop.get()) {
      giveBackAll();
      return;
    }
    Later one = later.remove(0);
    // 그사이 붙인 그림은 다음 말의 것이다.
    List<String> mine = List.copyOf(images);
    images.clear();
    images.addAll(one.pics());
    start(one.text(), one.text(), null, Want.AUTO);
    images.clear();
    images.addAll(mine);
    updateImageInfo();
    showLater();
    // AI 를 부르지 않고 답한 말이면 기다릴 것이 없다.
    sendLater();
  }

  /**
   * 다른 화면에서 정해진 글(context)과 질문을 보낸다. shown 은 대화에 질문으로 보이는 짧은 글.
   * 이미 답을 받는 중이면 보내지 않고 알린다. 화면 스레드에서 부른다.
   */
  void askExternal(String shown, String question, String context) {
    if (busy) {
      setStatus(EiDbBundle.message("ai.busy"));
      return;
    }
    start(shown, question, context, question.equals(FixRank.FIX_QUESTION) ? Want.AUTO : Want.EXPLAIN);
  }

  /** 정리가 있을 때 「진행」 · 「착수」 라고 하면 코드를 쓴다. 기다리라는 말 · 진행하라는 말인지 알 수 없는 말에는 AI 에게 묻지 않고 답한다. */
  private void start(String shown, String question, String given, Want want) {
    boolean talking = want == Want.AUTO && given == null;
    AiMd.Go go = talking ? AiMd.go(question, paper != null && paper.done()) : AiMd.Go.NONE;
    String said = !talking || !images.isEmpty() ? "" : held(question, go);
    if (said.isEmpty()) begin(shown, question, given, want, paper != null && go == AiMd.Go.GO);
    else {
      AiCuts.note("진행 여부", go + ": 「" + question + "」 에 AI 를 부르지 않고 Moa 가 답함");
      AiTranscript.Turn t = transcript.ask(shown, List.of());
      t.settle(said);
      t.finish();
      if (paper != null && go != AiMd.Go.HOLD) t.action(List.of(goButton(paper.md())), null);
      told(question, said);
    }
  }

  /** 진행 · 멈춤 말고 다른 이야기가 없는 글에 Moa 가 바로 할 답. AI 에게 물을 말이면 빈 글. */
  private String held(String question, AiMd.Go go) {
    if (!AiMd.alone(question)) return "";
    // 앞에서 한 이야기가 있으면 그것을 진행하라는 말일 수 있다.
    if (paper == null) return go == AiMd.Go.GO && history.isEmpty() ? EiDbBundle.message("ai.md.none") : "";
    if (go == AiMd.Go.GO) return "";
    int left = AiMd.questions(paper.md());
    return switch (go) {
      case HOLD -> EiDbBundle.message("ai.md.hold");
      case UNSURE -> EiDbBundle.message("ai.md.unsure");
      default -> left == 0 && !paper.done() ? EiDbBundle.message("ai.md.word") : "";
    };
  }

  /** AI 를 거치지 않은 말과 답을 대화에 남긴다. */
  private void told(String question, String answer) {
    for (AiChat.Message m : List.of(AiChat.Message.user(question), AiChat.Message.assistant(answer))) {
      history.add(m);
      live.add(m);
    }
    keepTalk();
  }

  /** given 이 null 이면 「현재 파일」 버튼에 따라 보고 있는 파일을 알리고, 아니면 given 을 붙인다. go 면 정리대로 코드를 쓴다. */
  private void begin(String shown, String question, String given, Want want, boolean go) {
    boolean attach = given == null && withFile.isSelected();
    boolean source = withSource.isSelected();
    boolean aboutDb = AiSql.aboutDb(question) || attach && sqlOpen();
    DbConfig db = aboutDb && dbUndecided() ? askDb(true) : db();
    WriteIntentReadAction.run(this::saveRules);
    List<String> pics = List.copyOf(images);
    images.clear();
    updateImageInfo();
    busy = true;
    updateButtons();
    stop.set(false);
    broken = false;
    tracedAt = 0;
    fixed = 0;
    // 이어서 고치는 동안 앞의 것을 적용하면 서로 어긋난다.
    if (panel != null && (go || want == Want.CODE)) panel.lock(true);
    AiTranscript.Turn mine = transcript.ask(shown + (pics.isEmpty() ? "" : " " + EiDbBundle.message("ai.image.count", pics.size())), pics);
    turn = mine;
    Set<String> applied = new LinkedHashSet<>();
    if (go && paper.md().equals(halted)) {
      applied.addAll(done);
      applied.addAll(applied());
      done = applied;
    }
    Ask a = new Ask(shown, question, given, want, go, pics, List.copyOf(live), List.copyOf(history.subList(memoTo, history.size())), memo, aside, given == null ? paper : null, readFiles, effort(), db, aboutDb, source, panel == null ? List.of() : panel.files().left(), List.copyOf(applied));
    CancellablePromise<Attached> read = ReadAction.nonBlocking(() -> {
        Attached x = new Attached(new ArrayList<>(), new StringBuilder(), new StringBuilder(), new ArrayList<>(), currentFile());
        try {
          // 도구로 소스를 읽을 수 있으면 보고 있는 파일이 어느 것인지와 고른 부분만 알린다.
          if (attach) context(!source, AiSource.names(question), x);
          if (attach) state(x);
        }
        catch (IndexNotReadyException e) {
          // 인덱싱이 막 시작됐으면 그때까지 붙인 것만 보낸다.
          AiCuts.note("건너뜀", "인덱싱 중이라 소스를 일부만 붙임");
        }
        if (!source && given == null) x.real().append(RealMethods.describe(project, attach ? x.current() : null, question, x.surelyWhole(), RealMethods.LIMIT));
        return x;
      })
      .expireWith(this)
      .finishOnUiThread(ModalityState.any(), attached -> startEngine(() -> chat(mine, a, attached, attach)))
      .submit(AppExecutorUtil.getAppExecutorService());
    reading = read;
    read.onError(e -> {
        failed(e);
        finishAsk();
      });
  }

  /** 백그라운드에서: AI 가 도구로 소스를 찾아 읽게 하고, 정리나 말로 답을 받는다. 진행하라는 말이면 코드를 받는다. */
  private void chat(AiTranscript.Turn mine, Ask asked, Attached attached, boolean attach) {
    try {
      AiEngine.Running engine = AiEngine.running().orElseThrow(() -> new IOException(EiDbBundle.message("ai.engine.off.status")));
      boolean eyes = readsImages(engine);
      if (!asked.pics().isEmpty() && !eyes) throw new IOException(EiDbBundle.message("ai.image.none"));
      Ask a = fresh(asked);
      int port = engine.port();
      int context = AiEngine.context(port);
      AiSource src = a.source() && indexed() ? AiSourceService.get(project).source() : null;
      Map<String, Path> all = src == null ? Map.of() : src.all();
      AiTools tools = src == null ? null : new AiTools(all, unsaved(), a.db() == null ? null : name -> table(a.db(), name), context, stop::get);
      AiRules.Loaded rules = AiRules.load(AiSourceService.baseDir(project));
      if (!rules.notices().isEmpty() && !rules.notices().equals(rulesNotices)) onTurn(t -> t.notice(String.join("\n", rules.notices())));
      rulesNotices = rules.notices();
      // 이름을 적어 주지 않으면 생각을 덜 하는 모델이 있다.
      List<String> editable = AiRules.editable(rules.text());
      String system = AiPrompt.withRules(AiMd.SYSTEM + AiPrompt.sqlStyle(a.db() == null ? null : a.db().kind) + "- 지금 답하는 모델은 " + AiEngine.shortName(engine.model()) + " 이다.", rules.text()) + AiRules.editableNote(editable);
      phase = a.code() ? "코드" : explains(a) ? "설명" : open(a) ? "정리나 설명" : "정리";
      List<AiChat.Message> msgs = new ArrayList<>();
      msgs.add(AiChat.Message.system(system));
      msgs.addAll(a.live());
      int size = AiMemo.limit(context);
      msgs.add(AiChat.Message.user(message(a, attached, attach, all, tools, size), a.pics()));
      if (!a.live().isEmpty() && AiTools.forget(msgs, 1, AiTools.tokens(msgs), size) > AiTools.brim(size)) {
        // 도구 결과를 비워도 넘치면 앞 대화를 줄여 새로 잇는다.
        AiCuts.note("앞 대화", "비워도 넘쳐서 앞 대화를 요약과 최근 글로 바꿈");
        AiChat.Message last = msgs.get(msgs.size() - 1);
        msgs.clear();
        msgs.add(AiChat.Message.system(system));
        msgs.addAll(remembered(mine, port, a.past(), a.old()));
        msgs.add(last);
      }
      if (!eyes) msgs.replaceAll(AiChat.Message::bare);
      AiMemo line = new AiMemo(port, a.effort(), context, tools, stop, view(a, context, msgs.size() - 2), msgs);
      Talk talk = new Talk(line, a.db(), attached.current(), a.past(), a.read());
      if (a.code()) coded(mine, a, talk, tools, editable);
      else settled(mine, a, talk);
    }
    catch (IOException | RuntimeException | StackOverflowError e) {
      if (!(e instanceof IOException || e instanceof ProcessCanceledException)) LOG.warn("AI 에게 묻지 못했습니다", e);
      failed(e);
    }
    catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
    finally {
      finishAsk();
    }
  }

  /** 답을 받지 못했다. ■ 로 엔진을 꺼서 끊긴 것이면 멈춤이다. 정리가 있으면 이어서 진행할 수 있다. */
  private void failed(Throwable e) {
    broken = true;
    onTurn(t -> {
      if (stop.get()) t.note(EiDbBundle.message("ai.stopped"));
      else t.error(EiDbBundle.message("ai.failed") + " " + AiChat.why(e));
      ready(t);
    });
  }

  /** 사용자가 정리 파일을 고쳤으면 고친 글로 이어 간다. */
  private Ask fresh(Ask a) {
    AiMemo.Paper now = a.paper() == null ? null : a.paper().fresh();
    if (now == a.paper()) return a;
    return new Ask(a.shown(), a.question(), a.given(), a.want(), a.go(), a.pics(), a.live(), a.past(), a.old(),
                   a.aside() + (a.go() ? "" : AiMd.edited(now.md())), now, a.read(), a.effort(), a.db(), a.aboutDb(), a.source(), a.works(), a.done());
  }

  /** 에디터에서 고치고 아직 저장하지 않은 파일의 지금 글. */
  private static Map<Path, String> unsaved() {
    return ReadAction.compute(() -> {
      Map<Path, String> out = new HashMap<>();
      FileDocumentManager files = FileDocumentManager.getInstance();
      for (Document d : files.getUnsavedDocuments()) {
        VirtualFile f = files.getFile(d);
        if (f != null && f.isInLocalFileSystem()) out.put(f.toNioPath(), d.getText());
      }
      return out;
    });
  }

  /** AI 가 부른 테이블의 구조. 읽지 못하면 까닭을 AI 와 사용자에게 알린다. */
  private String table(DbConfig db, String name) {
    ProgressIndicator indicator = new EmptyProgressIndicator();
    String why;
    try {
      ChatTables.Found f = whileNotStopped(() -> ChatTables.read(project, indicator, db, name, List.of(), List.of()));
      if (f.error() == null) return f.schema();
      why = f.error();
    }
    catch (IOException e) {
      why = AiChat.why(e);
    }
    catch (ProcessCanceledException e) {
      indicator.cancel();
      return "멈췄다.";
    }
    catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return "멈췄다.";
    }
    String said = why;
    onTurn(t -> t.notice(EiDbBundle.message("ai.db.failed", db.name, said)));
    return "DB 를 읽지 못했다(" + said + "). 이 도구를 다시 부르지 말고 소스로 확인한다.";
  }

  /** 엔진에 보내는 이번 질문의 글. 질문마다 달라지는 것만 담는다. */
  private String message(Ask a, Attached x, boolean attach, Map<String, Path> all, AiTools tools, int limit) throws IOException, InterruptedException {
    StringBuilder b = new StringBuilder(a.aside());
    if (tools != null) {
      List<String> waiting = new ArrayList<>();
      List<String> stale = new ArrayList<>();
      for (AnswerSteps.Work w : a.works()) {
        String name = AiSourceService.get(project).source().relative(Path.of(w.path()));
        if (!AnswerSteps.fresh(w)) {
          AiCuts.note("앞 답", "그 사이 파일이 바뀌어 앞에서 고친 것을 보이지 않음: " + name);
          stale.add(name);
          continue;
        }
        tools.put(name, Path.of(w.path()), w.after());
        waiting.add(name);
      }
      if (!waiting.isEmpty()) b.append("[앞에서 고쳤지만 사용자가 아직 적용하지 않은 파일] 도구로 읽으면 고친 글이 보인다: ").append(String.join(", ", waiting)).append('\n');
      if (!stale.isEmpty()) b.append("[앞에서 고쳤지만 그 사이 소스가 바뀌어 버린 파일] 앞에서 고친 것은 없던 일이다. 지금 소스를 다시 읽는다: ").append(String.join(", ", stale)).append('\n');
      if (!a.done().isEmpty()) b.append("[앞에서 멈춘 일] 이 파일들은 이미 고쳐 소스에 들어 있다. 다시 쓰지 않는다: ").append(String.join(", ", a.done().stream().map(p -> AiSourceService.get(project).source().relative(Path.of(p))).toList())).append('\n');
      b.append(tools.changed(a.read()));
    }
    VirtualFile current = attach ? x.current() : null;
    List<AiParts.Part> parts = new ArrayList<>(x.parts());
    Path open = current == null || !current.isInLocalFileSystem() ? null : current.toNioPath();
    boolean known = tools != null && open != null && all.containsValue(open);
    if (known) {
      // 도구로 읽을 수 있는 파일은 글을 붙이지 않는다.
      parts.removeIf(p -> !AiParts.selection(p));
      b.append("[사용자가 보고 있는 파일. 질문과 상관없는 파일일 수 있다] ").append(AiSourceService.get(project).source().relative(open)).append('\n');
    }
    int room = (int)(AiTools.full(limit) * AiTools.PER_TOKEN / 2);
    AiParts.Fitted files = AiParts.fit(parts, AiSource.names(a.question()), a.question(), room);
    if (!files.cut().isEmpty() || !files.dropped().isEmpty()) AiCuts.note("보내는 길이 " + room + "자", "일부만 보냄: " + String.join(", ", files.cut()) + " / 보내지 못함: " + String.join(", ", files.dropped()));
    b.append(files.text()).append(AiParts.left(files));
    // 앞의 글이 대화에 남아 있으면 같은 에러를 되풀이해 보내지 않는다.
    String state = x.state().toString();
    boolean told = !state.isEmpty() && a.live().stream().anyMatch(m -> m.content().contains(state));
    if (told) AiCuts.note("에디터 에러", "앞에서 보낸 것과 같아 다시 보내지 않음");
    else b.append(state);
    b.append(x.real());
    PullChanges.Shared pulled = a.given() == null && PullLog.about(a.question()) ? pulled(a.question(), parts, current) : new PullChanges.Shared("", List.of());
    b.append(pulled.text());
    if (a.given() != null) b.append(a.given()).append('\n');
    if (tools == null && a.db() != null && a.aboutDb()) b.append(tables(a.db(), a.question(), a.given(), parts));
    List<String> sent = new ArrayList<>(AiParts.labels(files.sent()));
    if (!told) sent.addAll(x.sent());
    sent.addAll(pulled.sent());
    List<String> cut = new ArrayList<>(files.cut());
    cut.addAll(files.dropped());
    if (!cut.isEmpty()) sent.add(EiDbBundle.message("ai.files.cut", String.join(", ", cut)));
    onTurn(t -> {
      if (!sent.isEmpty()) t.fold(EiDbBundle.message("ai.sent.files", sent.size()), sent);
      sentParts = files.sent();
    });
    b.append(meaning(a.question()));
    if (!b.isEmpty()) b.append("\n[질문]\n");
    b.append(a.question());
    if (a.go()) b.append(AiMd.go(AiMd.agreed(a.paper().md(), a.question()))).append(AnswerWhole.CHANGE).append(AiMd.STEP);
    else if (a.want() == Want.CODE) b.append("\n\n[진행] 이 일은 정리 없이 바로 코드를 쓴다.").append(AnswerWhole.CHANGE).append(AiMd.STEP);
    else if (explains(a) || open(a)) {
      if (open(a)) AiCuts.note("뜻 정하기", "말만 보고는 몰라 AI 가 정하게 함");
      b.append(a.want() == Want.EXPLAIN ? AiPrompt.EXPLAIN : AiMemo.meant(a.question(), a.paper()));
      if ((a.paper() == null || a.paper().done()) && !AiItems.of(a.question()).isEmpty()) b.append(AiPrompt.EACH);
    }
    return b.toString();
  }

  /** 정리 없이 말로만 답할 질문인가: 설명 단추를 눌렀거나, 고치지 말고 보기만 하라고 했다. */
  private static boolean explains(Ask a) { return a.want() == Want.EXPLAIN || talks(a) && (a.paper() == null || a.paper().done()) && Plan.onlyLook(a.question()); }

  /** 정리를 쓸 말인지 AI 가 뜻을 읽고 정할 질문인가. */
  private static boolean open(Ask a) { return talks(a) && !explains(a) && !AiMemo.meant(a.question(), a.paper()).isEmpty(); }

  private static boolean talks(Ask a) { return a.want() == Want.AUTO && !a.code() && a.given() == null; }

  /** 답이 오는 것을 화면과 기록에 남긴다. past 는 앞 대화의 글 수. */
  private AiMemo.View view(Ask a, int context, int past) {
    int size = AiMemo.limit(context);
    boolean said = explains(a);
    return new AiMemo.View() {
      private boolean thinking = true;

      /** 쓰는 중인 글은 보이지 않고 무엇을 하는지만 알린다. 뒤에 도구를 부르거나 다시 물으면 답이 아니게 된다. */
      @Override
      public void piece(AiChat.Piece piece) {
        if (piece.thinking()) {
          if (!thinking) doing("ai.thinking");
          thinking = true;
          return;
        }
        if (thinking) doing(a.code() ? "ai.files.writing" : said ? "ai.writing" : "ai.files.settling");
        thinking = false;
      }

      private void doing(String key) {
        String text = EiDbBundle.message(key) + (fixed == 0 ? "" : " · " + EiDbBundle.message("ai.files.fixed", fixed));
        onTurn(t -> t.waiting(text));
      }

      private void next(String why) {
        thinking = true;
        onTurn(t -> t.waiting(why));
      }

      @Override public void read(int percent) { onTurn(t -> t.waiting(EiDbBundle.message(percent < 100 ? "ai.reading" : "ai.thinking", percent))); }

      @Override
      public void timings(Object timings, List<AiChat.Message> sent) {
        AiTokens now = AiTokens.of(timings, size, sent, past);
        if (now != null) tracedTokens = now;
        onTurn(t -> {
          t.speed.add(timings);
          if (now == null) return;
          tokens.show(now);
          tokens.soon(now.used() > AiTools.full(size));
        });
      }

      @Override
      public void found(List<String> labels) {
        next(EiDbBundle.message("ai.need.reading"));
        onTurn(t -> t.more(labels));
      }

      @Override public void again(String why) { next(why); }
      @Override public void traced(String what, String sent, String received) { AiChatWindow.this.traced(what, sent, received); }
    };
  }

  /** 정리나 말로 답을 받아 보인다. 정리는 파일로 남긴다. */
  private void settled(AiTranscript.Turn mine, Ask a, Talk k) throws IOException, InterruptedException {
    boolean wants = a.want() == Want.AUTO && (a.given() != null || AiMemo.wants(a.question(), a.paper()));
    AiMemo.Settled s = k.line().settle(a.question(), wants, a.paper());
    List<String> notices = new ArrayList<>(s.notices());
    AiMemo.Paper made = s.md() == null ? null : kept(a.paper(), s.md(), a.asked(), notices);
    Reply answer = s.md() != null || s.said().stopped() ? new Reply(s.said().text(), s.said().stopped()) : checked(k, s.said().text());
    traced("보인 답", "", answer.text() + (notices.isEmpty() ? "" : "\n[알림]\n" + String.join("\n", notices)));
    Set<Path> files = k.files();
    Links links = links(answer.text(), files, main(a, k, files));
    List<AiChat.Message> now = exchanged(k, answer);
    ApplicationManager.getApplication().invokeLater(() -> {
      // 「새 대화」 로 지웠으면 남기지 않는다.
      if (turn != mine) return;
      show(mine, answer, a.db(), links);
      if (answer.stopped() && stop.get()) mine.note(EiDbBundle.message("ai.stopped"));
      if (!answer.text().isBlank()) mine.copyable(answer.text());
      for (String one : notices) mine.error(one);
      if (made != null) paper = made;
      else if (a.paper() != null) paper = a.paper();
      commit(a, answer, now, k.seen());
      if (answer.stopped()) ready(mine);
      else if (a.want() == Want.AUTO && paper != null && !paper.done()) footer(mine, paper, made != null);
    });
  }

  /** 정리를 파일로 남긴다. 남기지 못하면 까닭을 notices 에 더하고 대화는 이어 간다. */
  private AiMemo.Paper kept(AiMemo.Paper was, String md, String question, List<String> notices) {
    Path dir = AiMdFiles.dir(project);
    try {
      return AiMemo.saved(was, md, question, dir, LocalDate.now());
    }
    catch (IOException | RuntimeException e) {
      LOG.warn("정리를 저장하지 못했습니다: " + dir, e);
      AiCuts.note("실패", "정리를 저장하지 못함: " + dir + " " + AiChat.why(e));
      notices.add(EiDbBundle.message("ai.md.unsaved", dir.toString(), AiChat.why(e)));
      return AiMemo.unsaved(was, md, question);
    }
  }

  /** 답 아래에 무엇을 하면 되는지와 단추를 단다. whole 이면 방금 보인 답이 그 정리다. */
  private void footer(AiTranscript.Turn t, AiMemo.Paper p, boolean whole) {
    int left = AiMd.questions(p.md());
    t.hint(p.md().equals(halted) ? EiDbBundle.message("ai.md.rest") : left == 0 ? EiDbBundle.message(whole ? "ai.md.ready" : "ai.md.ready.still") : EiDbBundle.message(whole ? "ai.md.left" : "ai.md.left.still", left));
    List<AiChip> buttons = new ArrayList<>(List.of(goButton(p.md())));
    if (left > 0) buttons.add(AiChip.outlined(EiDbBundle.message("ai.md.copy"), () -> {
      CopyPasteManager.getInstance().setContents(new StringSelection(AiMd.copy(p.md())));
      setStatus(EiDbBundle.message("ai.md.copied", left));
    }));
    AiChip open = null;
    if (p.file() != null) {
      open = AiChip.outlined(EiDbBundle.message("ai.md.open"), () -> open(p.file()));
      open.setToolTipText(p.file().toString());
    }
    t.action(buttons, open);
  }

  /** 아직 코드로 옮기지 않은 정리가 있으면 답 아래에 「진행」 을 단다. */
  private void ready(AiTranscript.Turn t) { if (paper != null && !paper.done()) t.action(List.of(goButton(paper.md())), null); }

  private void open(Path md) {
    VirtualFile f = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(md);
    if (f == null) Notify.warning(project, EiDbBundle.message("ai.md.gone", md.toString()));
    else reveal(project, () -> FileEditorManager.getInstance(project).openFile(f, true));
  }

  /** 대화에서 누른 파일을 연다. 대화 창이 최대화돼 에디터를 덮고 있으면 먼저 줄인다. 스윙 클릭에는 IDE 잠금이 없어 여기서 잡는다. */
  static void reveal(Project project, Runnable open) {
    WriteIntentReadAction.run(() -> {
      ToolWindowManager windows = ToolWindowManager.getInstance(project);
      ToolWindow w = windows.getToolWindow(ID);
      if (w != null && windows.isMaximized(w)) windows.setMaximized(w, false);
      open.run();
    });
  }

  /** 「진행」: 이 정리가 지금 이야기하는 것일 때만 코드를 쓴다. */
  private AiChip goButton(String md) {
    return AiChip.primary(EiDbBundle.message("ai.md.go"), () -> {
      if (busy || switching) setStatus(EiDbBundle.message("ai.busy"));
      else if (paper == null || !paper.md().equals(md)) setStatus(EiDbBundle.message("ai.md.newer"));
      else start(EiDbBundle.message("ai.md.go"), "진행", null, Want.AUTO);
    });
  }

  /** 정리대로 파일을 하나씩 고치게 하고, 다 고친 뒤 파일 목록으로 보인다. 소스는 사용자가 「전부 적용」 을 눌러야 바뀐다. */
  private void coded(AiTranscript.Turn mine, Ask a, Talk k, AiTools tools, List<String> editable) throws IOException, InterruptedException {
    List<String> notices = new ArrayList<>();
    // 진행하라며 덧붙인 말과 추천대로 하는 것도 정리 파일에 남긴다.
    String agreed = a.go() ? AiMd.agreed(a.paper().md(), a.question()) : "";
    AiMemo.Paper made = a.go() && !agreed.equals(a.paper().md()) ? kept(a.paper(), agreed, a.question(), notices) : a.paper();
    String md = a.go() ? made.md() : "";
    AiMemo.Coded c;
    AnswerSteps.Done d;
    try (AnswerSteps steps = new AnswerSteps(project, this, stop::get, k.current(), a.go() ? made.request() : a.question(), md, k.before(), a.works(), editable, tools, k::files,
                                             code -> a.db() == null ? null : checked(a.db(), code), () -> indexed() ? AiSourceService.get(project).source() : null, text -> onTurn(t -> t.waiting(text)))) {
      if (a.go() && a.paper().md().equals(halted)) steps.resume(a.done());
      c = k.line().code(md, new AiMemo.Hands() {
        @Override
        public AiMemo.Put put(String answer, boolean fix) throws InterruptedException {
          onTurn(t -> t.waiting(EiDbBundle.message("ai.files.checking")));
          AiMemo.Put p = steps.put(answer, fix);
          fixed = p.files().size();
          List<AiTalks.Edit> now = steps.edits();
          ApplicationManager.getApplication().invokeLater(() -> {
            if (turn == mine) keepPart(a, made, md, now);
          });
          return p;
        }

        @Override public String built() throws InterruptedException { return steps.built(); }
      });
      onTurn(t -> t.waiting(EiDbBundle.message("ai.files.checking")));
      d = steps.finish();
    }
    boolean same = d.loose().isEmpty() && d.works().equals(a.works());
    boolean unfinished = stop.get() || !c.failed().isEmpty();
    List<String> check = new ArrayList<>();
    if (!same) {
      c.left().forEach((file, why) -> check.add(why.isBlank() ? EiDbBundle.message("ai.md.missing", file) : EiDbBundle.message("ai.files.left", file, why)));
      if (!c.half().isEmpty()) check.add(EiDbBundle.message("ai.files.half", String.join(", ", c.half().stream().map(f -> f.substring(f.lastIndexOf('/') + 1)).toList())));
      List<String> extra = new ArrayList<>();
      for (AnswerSteps.Work w : d.works()) if (a.go() && !a.works().contains(w) && !md.contains(w.name())) extra.add(w.name());
      if (!extra.isEmpty()) check.add(EiDbBundle.message("ai.md.extra", String.join(", ", extra)));
      check.addAll(d.check());
    }
    if (!c.failed().isEmpty()) broken = true;
    Reply answer = new Reply(same ? AiEdits.unmarked(c.said().text()) : d.loose(), stop.get());
    Set<Path> read = k.files();
    Links links = links(answer.text(), read, null);
    boolean listed = !same && !d.works().isEmpty();
    String told = listed ? (summary(d, check) + "\n\n" + answer.text()).strip() : answer.text();
    traced("보인 답", "", told);
    ApplicationManager.getApplication().invokeLater(() -> {
      if (turn != mine || project.isDisposed()) return;
      show(mine, answer, a.db(), links);
      if (listed) {
        Set<String> all = new LinkedHashSet<>(done);
        all.addAll(applied());
        done = all;
        if (panel != null) panel.retire();
        AnswerSteps.Built b = d.built();
        mine.files(panel = panel(d.works(), d.outside(), Set.of(), new AiTalks.Made(List.of(), history.size() + 1, answer.text(), b.tried(), b.passed(), b.errors(), b.notes(), d.notes(), check)));
      }
      else if (!check.isEmpty()) mine.error(String.join("\n", check));
      for (String one : notices) mine.error(one);
      if (!c.failed().isEmpty()) mine.error(c.failed());
      if (stop.get()) mine.note(EiDbBundle.message("ai.stopped"));
      if (!told.isBlank()) mine.copyable(told);
      if (a.go()) {
        paper = unfinished ? made : made.finished();
        halted = unfinished ? md : "";
        if (!unfinished) done = Set.of();
        if (unfinished) ready(mine);
      }
      List<AiChat.Message> now = exchanged(k, answer);
      if (!same) now.set(now.size() - 1, now.get(now.size() - 1).content(now.get(now.size() - 1).content() + "\n\n[Moa 확인] 지금까지 고친 결과다.\n" + told));
      history.add(AiChat.Message.user(a.shown()));
      history.add(AiChat.Message.assistant(told.isBlank() ? now.get(now.size() - 1).content() : told));
      live = now;
      readFiles = k.seen();
    });
  }

  private AiFilesPanel panel(List<AnswerSteps.Work> works, Set<String> outside, Set<String> applied, AiTalks.Made made) {
    AiFilesPanel[] one = {null};
    AnswerFiles files = new AnswerFiles(project, works, outside, applied, () -> {
      one[0].refresh();
      if (panel == one[0]) keepTalk();
    });
    return one[0] = new AiFilesPanel(files, made);
  }

  /** 대화 기록과 다음 질문에 남길 글: 고친 파일 · 내용 · 컴파일 결과 · 확인할 것. */
  private String summary(AnswerSteps.Done d, List<String> check) {
    StringBuilder b = new StringBuilder("고친 파일(아직 소스에 적용하지 않음):");
    for (AnswerSteps.Work w : d.works()) {
      int[] n = AnswerFiles.count(w.before(), w.after());
      b.append("\n- ").append(SourceFinder.path(project, w.path())).append(w.file() == null ? " (새 파일)" : "").append(" +").append(n[0]).append(" -").append(n[1]);
    }
    if (!d.notes().isEmpty()) b.append("\n\n고친 내용:\n- ").append(String.join("\n- ", d.notes()));
    List<String> run = new ArrayList<>(d.built().errors());
    run.addAll(d.built().passed());
    run.addAll(d.built().notes());
    if (!run.isEmpty()) b.append("\n\n컴파일:\n- ").append(String.join("\n- ", run));
    if (!check.isEmpty()) b.append("\n\n확인할 것:\n- ").append(String.join("\n- ", check));
    return b.toString();
  }

  /** 지시문을 뺀, 이번까지 주고받은 글. 마지막 답에는 Moa 가 확인한 것을 붙인다. */
  private static List<AiChat.Message> exchanged(Talk k, Reply answer) {
    List<AiChat.Message> out = new ArrayList<>(k.line().msgs().subList(1, k.line().msgs().size()));
    AiChat.Message last = out.get(out.size() - 1);
    if (!answer.checks().isEmpty() && last.role().equals("assistant")) out.set(out.size() - 1, last.content(last.content() + answer.checks()));
    return out;
  }

  /** 질문과 답을 대화에 남긴다. */
  private void commit(Ask a, Reply answer, List<AiChat.Message> now, Map<Path, Integer> seen) {
    history.add(AiChat.Message.user(a.shown()));
    // 글이 나오기 전에 멈췄어도 빈 답을 남기지 않는다.
    history.add(AiChat.Message.assistant(answer.noted().isBlank() ? now.get(now.size() - 1).content() : answer.noted()));
    live = now;
    readFiles = seen;
    aside = "";
  }

  /** 줄 번호(L12)만 적은 답이 가리키는 파일: 질문이 이름을 부른, 읽은 파일 하나. 없으면 보고 있는 파일. */
  private static Path main(Ask a, Talk k, Set<Path> files) {
    if (a.given() != null) return null;
    Set<String> names = AiSource.names(a.question());
    List<Path> named = new ArrayList<>();
    for (Path p : files) if (AiSource.named(p, names)) named.add(p);
    if (!named.isEmpty()) return named.size() == 1 ? named.get(0) : null;
    return k.current() != null && k.current().isInLocalFileSystem() && files.contains(k.current().toNioPath()) ? k.current().toNioPath() : null;
  }

  /** 저장해 둔 정리로 새 대화를 열어 이어 간다. */
  private void resume(Path file) {
    if (busy || switching) {
      setStatus(EiDbBundle.message("ai.busy"));
      return;
    }
    AiMemo.Paper p;
    try {
      p = AiMemo.opened(file);
    }
    catch (IOException e) {
      setStatus(EiDbBundle.message("ai.md.gone", file.toString()));
      return;
    }
    clear();
    paper = p;
    AiTranscript.Turn t = transcript.ask(EiDbBundle.message("ai.md.resumed", AiMd.title(p.md())), List.of());
    t.settle(p.md());
    t.finish();
    footer(t, p, true);
    told(p.request().isBlank() ? AiMd.title(p.md()) : p.request(), p.md());
  }

  private void showList() {
    AiMdFiles list = new AiMdFiles(project, EiDbBundle.message("ai.md.list"), AiMdFiles.dir(project), AiMd::list);
    if (list.showAndGet() && list.chosen() != null) resume(list.chosen());
  }

  /** 지금 목록에서 이미 소스에 적용한 파일들의 경로. */
  private List<String> applied() {
    List<String> out = new ArrayList<>();
    if (panel != null) for (AiTalks.Edit e : panel.files().edits()) if (e.applied()) out.add(e.path());
    return out;
  }

  /** 이 프로젝트의 대화를 남기는 폴더. */
  private Path talks() { return AiEngine.stateDir().resolve(TALKS).resolve(FileUtil.sanitizeFileName(project.getName()) + "-" + project.getLocationHash()); }

  private void showTalks() {
    AiMdFiles list = new AiMdFiles(project, EiDbBundle.message("ai.talks"), talks(), AiTalks::list);
    if (list.showAndGet() && list.chosen() != null) reopen(list.chosen());
  }

  /** 지금까지의 대화를 파일로 남긴다. 화면 스레드에서 부르고, 쓰기는 차례로 백그라운드에서 한다. */
  private void keepTalk() {
    if (!history.isEmpty()) keepTalk(List.copyOf(history), paper, halted, panel == null ? null : panel.made());
  }

  /** 코드를 쓰는 동안 그때까지 고친 파일을 남긴다. 다 쓰기 전에 IDE 를 닫아도 이어서 할 수 있다. */
  private void keepPart(Ask a, AiMemo.Paper now, String md, List<AiTalks.Edit> files) {
    List<AiChat.Message> shown = new ArrayList<>(history);
    shown.add(AiChat.Message.user(a.shown()));
    String said = EiDbBundle.message("ai.talk.part");
    shown.add(AiChat.Message.assistant(said));
    AiTalks.Made part = new AiTalks.Made(files, history.size() + 1, said, false, List.of(), List.of(), List.of(), List.of(), List.of());
    keepTalk(shown, now, a.go() ? md : halted, part);
  }

  private void keepTalk(List<AiChat.Message> shown, AiMemo.Paper now, String half, AiTalks.Made made) {
    AiTalks.Talk t = new AiTalks.Talk(shown, List.copyOf(live), memo, memoTo, now, half, readFiles, made);
    Path dir = talks();
    AtomicReference<Path> file = talkFile;
    saver.execute(() -> {
      try {
        file.set(AiTalks.save(dir, LocalDate.now(), t, file.get()));
      }
      catch (IOException | RuntimeException e) {
        LOG.warn("대화를 저장하지 못했습니다: " + dir, e);
        setStatus(EiDbBundle.message("ai.talk.unsaved", AiChat.why(e)));
      }
    });
  }

  /** 남겨 둔 대화를 다시 열어 그대로 이어 간다. */
  private void reopen(Path file) {
    if (busy || switching) {
      setStatus(EiDbBundle.message("ai.busy"));
      return;
    }
    AiTalks.Talk t;
    try {
      t = AiTalks.open(file);
    }
    catch (IOException e) {
      setStatus(AiChat.why(e));
      return;
    }
    clear();
    talkFile.set(file);
    history.addAll(t.shown());
    live = new ArrayList<>(t.live());
    memo = t.memo();
    memoTo = t.memoTo();
    paper = t.paper();
    halted = t.halted();
    readFiles = t.read();
    AiTranscript.Turn last = null;
    for (int k = 0; k + 1 < history.size(); k += 2) {
      boolean made = t.made() != null && t.made().at() == k + 1;
      String answer = history.get(k + 1).content();
      last = transcript.past(history.get(k).content(), made ? t.made().rest() : answer);
      if (made) last.files(panel = panel(t.made()));
      last.copyable(answer, null);
    }
    if (last != null && paper != null && !paper.done()) footer(last, paper, false);
  }

  /** 남겨 둔 파일 목록. 이제 없는 파일은 빼고 알린다. */
  private AiFilesPanel panel(AiTalks.Made made) {
    List<AnswerSteps.Work> works = new ArrayList<>();
    Set<String> outside = new HashSet<>();
    Set<String> applied = new HashSet<>();
    List<AiTalks.Edit> lost = new ArrayList<>();
    for (AiTalks.Edit e : made.files()) {
      VirtualFile file = LocalFileSystem.getInstance().refreshAndFindFileByPath(e.path());
      VirtualFile sample = file != null ? file : LocalFileSystem.getInstance().refreshAndFindFileByPath(e.sample());
      if (sample == null || file == null && !e.fresh()) {
        AiCuts.note("지난 대화", "찾지 못한 파일이라 목록에서 뺌: " + e.path());
        lost.add(e);
        continue;
      }
      works.add(new AnswerSteps.Work(e.path(), e.fresh() ? null : file, sample, e.before(), e.after()));
      if (e.outside()) outside.add(e.path());
      if (e.applied()) applied.add(e.path());
    }
    return panel(works, outside, applied, new AiTalks.Made(lost, made.at(), made.rest(), made.tried(), made.passed(), made.errors(), made.untried(), made.notes(), made.check()));
  }

  /** 질문에 적힌 DB 에러 번호의 뜻. AI 가 뜻을 지어내지 않게 한다. 없으면 빈 글. */
  private static String meaning(String question) {
    DbErrors.Help help = DbErrors.explain(DbKind.ORACLE, 0, null, question, null);
    return help == null || help.code() == null ? "" : "\n[에러 뜻] " + help.code() + ": " + help.title() + ". " + help.cause() + "\n";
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
      catch (IOException e) {
        // 되풀이하거나 끊긴 요약은 앞 대화를 잘못 전하므로 쓰지 않는다.
        AiCuts.note("실패", "앞 대화를 요약하지 못해 최근 글만 보냄: " + AiChat.why(e));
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

  /** 질문 하나로 엔진과 주고받는 것. before: 화면에 보인 앞 대화, read: 이 대화에서 앞서 읽은 파일들. */
  private record Talk(AiMemo line, DbConfig db, VirtualFile current, List<AiChat.Message> before, Map<Path, Integer> read) {
    Talk { before = new ArrayList<>(before); }
    /** 이 대화에서 읽은 파일 모두. */
    Set<Path> files() {
      Set<Path> out = new LinkedHashSet<>(read.keySet());
      out.addAll(line.files());
      return Collections.unmodifiableSet(out);
    }
    /** 읽은 파일 → 마지막으로 읽을 때 글의 해시. */
    Map<Path, Integer> seen() {
      Map<Path, Integer> out = new LinkedHashMap<>(read);
      out.putAll(line.seen());
      return out;
    }
  }

  /** 답에 나온 이름마다 소스의 자리. */
  private record Links(Map<String, Integer> index, List<Target> targets) {
    static final Links NONE = new Links(Map.of(), List.of());
    String href(String name) { return index.containsKey(name) ? AiTranscript.HtmlPane.SOURCE + index.get(name) : null; }
  }
  private record Target(VirtualFile file, int offset) {}

  /** 답의 파일 · 클래스 · 메서드 · 쿼리 이름과 줄 번호가 가리키는 자리. 읽은 소스에서 먼저, 없으면 프로젝트에서 하나뿐일 때만 찾는다. 찾다 실패해도 답은 남긴다. */
  private Links links(String answer, Set<Path> read, Path main) {
    Set<String> names = new LinkedHashSet<>();
    for (AiMarkdown.Block b : AiMarkdown.parse(answer)) if (!b.code()) names.addAll(AiLinks.names(b.text()));
    names.remove("null");
    if (names.isEmpty()) return Links.NONE;
    try {
      return ReadAction.nonBlocking(() -> {
        SourceFinder finder = new SourceFinder(project, Map.of(), List.of());
        Map<String, VirtualFile> files = new LinkedHashMap<>();
        for (Path p : read) {
          VirtualFile f = LocalFileSystem.getInstance().findFileByNioFile(p);
          if (f != null) files.putIfAbsent(f.getPath(), f);
        }
        boolean dumb = DumbService.isDumb(project);
        List<AiLinks.Source> sources = new ArrayList<>();
        for (VirtualFile f : files.values()) sources.add(new AiLinks.Source(f.getPath(), MapperFiles.text(f)));
        VirtualFile lines = main == null ? null : LocalFileSystem.getInstance().findFileByNioFile(main);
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

  /** 답 하나와, 견줘 본 것. invented: 소스에 없는 메서드(실제 메서드도 같이 적은 줄들), wrong · columns: ChatTables.Checked. */
  private record Reply(String text, boolean stopped, List<String> inventedNames, List<String> invented, List<String> wrong, List<String> columns) {
    Reply(String text, boolean stopped) { this(text, stopped, List.of(), List.of(), List.of(), List.of()); }
    Reply with(String changed) { return new Reply(changed, stopped, inventedNames, invented, wrong, columns); }
    /** 끝까지 받지 못한 답으로. */
    Reply cut() { return new Reply(text, true, inventedNames, invented, wrong, columns); }
    /** 답을 소스 · DB 와 견준 결과. 맞으면 빈 글. */
    String checks() {
      return (invented.isEmpty() ? "" : "\n\n[Moa 확인] 위 답의 이 메서드는 소스에 없다. 실제 메서드로 고쳐야 한다.\n" + String.join("\n", invented))
             + (wrong.isEmpty() ? "" : "\n\n[Moa 확인] 위 쿼리의 이 테이블 · 칼럼은 DB 에 없다. 실제 이름으로 고쳐야 한다.\n" + String.join(", ", wrong));
    }
    /** 대화 기록에 남길 글. */
    String noted() { return text + checks(); }
  }

  /** 주고받은 글을 남기는 파일(~/.moa-ai 안)과, 이 크기를 넘으면 새로 쓰는 한도. 답이 이상할 때 어느 차례에 무엇을 보내고 받았는지 본다. */
  private static final String TRACE_FILE = "chat-trace.log";
  private static final long TRACE_MOST = 16L << 20;
  private static final String PLUGIN = "ei.database";
  /** 앞 기록을 쓴 때. 한 차례가 얼마나 걸렸는지 본다. */
  private volatile long tracedAt;
  /** 엔진이 마지막으로 알려 준 토큰 수. */
  private volatile AiTokens tracedTokens;
  /** 지금 하는 일: 정리 · 코드 · 설명. */
  private volatile String phase = "";

  /** 보낸 글과 받은 답을 기록 파일에 덧붙인다. 못 써도 대화는 이어 간다. */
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
      String text = "\n===== " + java.time.LocalDateTime.now().withNano(0) + " " + what +
                    "\n----- 판 " + (plugin == null ? "?" : plugin.getVersion()) + " · 모델 " + AiEngine.running().map(r -> r.model()).orElse("?") + " · " + phase + " · 생각 " + effort() + took + (stop.get() ? " · 사용자가 멈춤" : "") +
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
    return new Reply(answer, stop.get(), names, lines, real == null ? List.of() : real.wrong(), real == null ? List.of() : real.columns());
  }

  /** 다 받은 답을 마무리하고 견준 결과를 적는다. */
  private void show(AiTranscript.Turn t, Reply r, DbConfig db, Links links) {
    t.settle(r.text());
    t.finish();
    if (!links.targets().isEmpty()) {
      t.links(html -> AiLinks.link(html, links::href), to -> {
        Target at = links.targets().get(Integer.parseInt(to));
        if (at.file().isValid()) reveal(project, () -> new OpenFileDescriptor(project, at.file(), at.offset()).navigate(true));
      });
    }
    String next = EiDbBundle.message("ai.wrong.ask");
    if (!r.invented().isEmpty()) t.error(EiDbBundle.message("ai.invented", next, String.join("\n", r.invented())));
    if (!r.wrong().isEmpty()) t.error(EiDbBundle.message("ai.db.wrong", db.name, next, String.join(", ", r.wrong())));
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

  /** 지난번 Pull 로 들어온 변경. 읽지 못해도 질문은 보낸다. */
  private PullChanges.Shared pulled(String question, List<AiParts.Part> parts, VirtualFile current) throws IOException, InterruptedException {
    StringBuilder text = new StringBuilder();
    for (AiParts.Part p : parts) if (p.rank() == AiParts.Rank.ASKED || p.rank() == AiParts.Rank.CURRENT) text.append(p.text()).append('\n');
    onTurn(t -> t.waiting(EiDbBundle.message("ai.pull.reading")));
    try {
      PullChanges.Shared s = whileNotStopped(() -> PullChanges.share(project, question, text.toString(), current, true));
      onTurn(t -> t.waiting(EiDbBundle.message("ai.waiting")));
      if (s.sent().isEmpty()) onTurn(t -> t.notice(EiDbBundle.message("ai.pull.none")));
      return s;
    }
    catch (IOException e) {
      onTurn(t -> t.notice(EiDbBundle.message("ai.pull.failed", e.getMessage())));
      return new PullChanges.Shared("", List.of());
    }
  }

  /** 질문 · 붙인 글이 쓰는 테이블을 db 에서 읽고 무엇을 읽었는지 대화에 적는다. 읽지 못해도 질문은 보낸다. */
  private String tables(DbConfig db, String question, String given, List<AiParts.Part> parts) throws IOException, InterruptedException {
    onTurn(t -> t.waiting(EiDbBundle.message("codeflow.new.db.reading")));
    List<String> files = new ArrayList<>();
    for (AiParts.Part p : parts) if (p.rank() != AiParts.Rank.IMPORT) files.add(p.text());
    for (AiParts.Part p : parts) if (p.rank() == AiParts.Rank.IMPORT) files.add(p.text());
    if (given != null) files.add(given);
    ProgressIndicator indicator = new EmptyProgressIndicator();
    ChatTables.Found f;
    try {
      f = whileNotStopped(() -> ChatTables.read(project, indicator, db, question, List.of(), files));
    }
    catch (ProcessCanceledException e) {
      indicator.cancel();
      throw e;
    }
    if (f.error() != null) onTurn(t -> t.notice(EiDbBundle.message("ai.db.failed", db.name, f.error())));
    onTurn(t -> t.waiting(EiDbBundle.message("ai.waiting")));
    return f.schema();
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
  private <T> T whileNotStopped(Callable<T> work) throws IOException, InterruptedException { return AnswerSteps.waited(work, stop::get); }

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

  /** ⋮ 메뉴의 「정리 저장 폴더」: 지금 폴더를 열거나, 이 프로젝트만 다른 폴더로 정하거나, 공통으로 돌린다. */
  private final class FolderMenu extends ActionGroup implements DumbAware {
    FolderMenu() { super(EiDbBundle.message("ai.md.dir"), true); }

    @Override
    public AnAction @NotNull [] getChildren(AnActionEvent e) {
      Path now = AiMdFiles.dir(project);
      boolean own = AiMdFiles.chosen(project);
      List<AnAction> menu = new ArrayList<>();
      menu.add(rulesItem(EiDbBundle.message(own ? "ai.md.dir.project" : "ai.md.dir.common", now.toString()), () -> {
        Files.createDirectories(now);
        RevealFileAction.openDirectory(now);
      }));
      menu.add(rulesItem(EiDbBundle.message("ai.md.dir.choose"), () -> {
        VirtualFile f = FileChooser.chooseFile(FileChooserDescriptorFactory.createSingleFolderDescriptor(), project, LocalFileSystem.getInstance().refreshAndFindFileByNioFile(now));
        if (f == null) return;
        AiMdFiles.choose(project, f.toNioPath());
        setStatus(EiDbBundle.message("ai.md.dir.project", f.getPresentableUrl()));
      }));
      if (own) menu.add(rulesItem(EiDbBundle.message("ai.md.dir.reset"), () -> {
        AiMdFiles.choose(project, null);
        setStatus(EiDbBundle.message("ai.md.dir.common", AiMdFiles.common().toString()));
      }));
      return menu.toArray(AnAction.EMPTY_ARRAY);
    }
  }

  private void finishAsk() {
    ApplicationManager.getApplication().invokeLater(() -> {
      if (turn != null) turn.finish();
      turn = null;
      busy = false;
      if (panel != null) panel.lock(false);
      updateButtons();
      // 답하다 꺼진 엔진을 버튼에 맞춘다.
      refreshEngine();
      keepTalk();
      sendLater();
    });
  }

  /** 질문에 붙일 파일들. real: 실제 메서드 목록과 사용 예, state: 보고 있는 파일의 에러, sent: state 에 든 것을 화면에 적는 글, current: 보고 있던 파일(없으면 null). */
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

    /** 자리가 모자라도 통째로 갈 파일들. 잘릴 수 있으면 메서드 목록이라도 가야 한다. */
    Set<Path> surelyWhole() { return AiParts.fit(parts, Set.of(), AiParts.TOTAL_LIMIT / 2).whole(); }
  }

  /** 읽기 동작 안에서 Moa 가 아는 지금 상태를 out 에 더한다: 보고 있는 파일의 에러. */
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
      out.state().append("\n[에디터에 표시된 에러: ").append(current.getName()).append(". 참고로 같이 보낸다. 요청에서 말하지 않았으면 고칠 곳에 넣지 않는다]\n").append(String.join("\n", errors)).append('\n');
      out.sent().add(EiDbBundle.message("ai.sent.errors", current.getName(), errors.size()));
    }
  }

  /** 읽기 동작 안에서 out 에 더한다: 보고 있는 파일 · import 하거나 같은 패키지에서 쓰는 프로젝트 클래스 · 짝 매퍼 XML · 프런트 import · JSP/HTML 이 붙인 파일. names 에 이름이 있는 파일은 통째로. 쓰는 매퍼의 XML 도. whole 이 아니면 보고 있는 파일만. */
  private void context(boolean whole, Set<String> names, Attached out) {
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
    if (!whole) return;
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

  /** 말로 한 답의 코드를 넣는다. */
  private void put(AiTranscript.Put how, String code) {
    if (how == AiTranscript.Put.CARET) {
      atCaret(code);
      return;
    }
    boolean keep = how == AiTranscript.Put.KEEP;
    AnswerApply.replace(project, code, above(code), currentFile(), pending(), keep, f -> setStatus(EiDbBundle.message(keep ? "ai.put.kept" : "ai.put.replaced", f.getName())), () -> {
      VirtualFile at = currentFile();
      String message = EiDbBundle.message("ai.put.nowhere", at == null ? "" : at.getName());
      // 새 클래스를 보고 있는 파일 가운데에 넣지 않게 「아니요」 를 먼저 고른다.
      if (at == null) setStatus(EiDbBundle.message("ai.no.editor"));
      else if (Messages.showDialog(project, message, EiDbBundle.message("ai.put.caret"), new String[]{Messages.getYesButton(), Messages.getNoButton()}, 1, Messages.getQuestionIcon()) == 0) atCaret(code);
    });
  }

  /** 고쳤지만 아직 적용하지 않은 파일의 경로 → 글. */
  private Map<String, String> pending() {
    Map<String, String> out = new HashMap<>();
    if (panel != null) for (AnswerSteps.Work w : panel.files().left()) out.put(w.path(), w.after());
    return out;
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
    // 비교 창에서 고치던 글까지 남긴다. 코드를 쓰던 중이면 파일마다 이미 남겼다.
    if (!busy) keepTalk();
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
      AnAction list = DumbAwareAction.create(e -> panel.showList());
      list.getTemplatePresentation().setText(EiDbBundle.message("ai.md.list"));
      list.getTemplatePresentation().setIcon(AllIcons.Actions.ListFiles);
      AnAction talks = DumbAwareAction.create(e -> panel.showTalks());
      talks.getTemplatePresentation().setText(EiDbBundle.message("ai.talks"));
      talks.getTemplatePresentation().setIcon(AllIcons.Vcs.History);
      toolWindow.setTitleActions(List.of(fresh, talks, list));
      AnAction folder = DumbAwareAction.create(e -> panel.chooseHome());
      folder.getTemplatePresentation().setText(EiDbBundle.message("ai.folder"));
      toolWindow.setAdditionalGearActions(new DefaultActionGroup(folder, panel.new RulesMenu(), panel.new FolderMenu()));
    }
  }

  /** 「AI 대화」 창을 열고 정해진 글과 질문을 보낸다(오류 · 충돌 설명, 매퍼 점검). */
  public static void send(Project project, String shown, String question, String context) {
    ToolWindow w = ToolWindowManager.getInstance(project).getToolWindow(ID);
    if (w == null) return;
    w.activate(() -> {
      Content c = w.getContentManager().getContent(0);
      if (c != null && c.getComponent() instanceof AiChatWindow panel) panel.askExternal(shown, question, context);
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
