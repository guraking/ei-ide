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
import ei.db.ai.AiRetry;
import ei.db.ai.AiRules;
import ei.db.ai.AiSource;
import ei.db.ai.AiSql;
import ei.db.ai.AiThoughts;
import ei.db.ai.AiTokens;
import ei.db.ai.AiTools;
import ei.db.ai.app.WrapFlow;
import ei.db.bench.DbErrors;
import ei.db.console.ConsoleRun;
import ei.db.front.AiEdits;
import ei.db.front.FixRank;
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
import ei.db.mybatis.ChatTables;
import ei.db.mybatis.MapperDoc;
import ei.db.mybatis.MapperFiles;
import ei.db.mybatis.MapperPart;
import ei.db.mybatis.MyBatisRunDialog;
import ei.db.mybatis.PlanRun;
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
  /** 원본과 다른 곳을 다시 물으려면 남아 있어야 하는 자리(글자). */
  private static final int AGAIN_LEAST = 2_000;
  /** 답에 적힌 이름의 파일이 이보다 많으면 원본으로 보지 않는다. */
  private static final int SAME_NAME = 5;
  /** 원본과 달라진 답을 다시 고치게 하는 수. */
  private static final int FIXES = 2;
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
  /** 앞 답으로 고쳤지만 아직 파일에 넣지 않은 글들. */
  private volatile List<Draft> drafts = List.of();
  /** 앞 답들이 새로 만든다고 한 파일들. */
  private volatile List<AnswerApply.Made> created = List.of();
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

  /** AUTO: 질문을 보고 정한다. EXPLAIN: 말로만 답한다. CODE: 정리 없이 바로 코드를 쓴다. */
  private enum Want { AUTO, EXPLAIN, CODE }

  /**
   * 질문 하나. given: 다른 화면에서 준 글(없으면 null), go: 정리대로 코드를 쓰라는 말인가, pics: 그림,
   * live · past · old: 앞에서 주고받은 글 · 화면에 보인 앞 대화 · 그보다 앞의 요약, aside: 먼저 알릴 것, paper: 이야기하는 정리(없으면 null).
   */
  private record Ask(String shown, String question, String given, Want want, boolean go, List<String> pics, List<AiChat.Message> live, List<AiChat.Message> past, String old, String aside,
                     AiMemo.Paper paper, Map<Path, Integer> read, String effort, DbConfig db, boolean aboutDb, boolean source) {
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
    input.getEmptyText().setText(EiDbBundle.message("ai.input.hint"));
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
    live = new ArrayList<>();
    paper = null;
    readFiles = Map.of();
    aside = "";
    memo = "";
    memoTo = 0;
    tokens.show(AiTokens.NONE);
    sentParts = List.of();
    drafts = List.of();
    created = List.of();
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
    start(question, question, null, Want.AUTO);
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
      if (paper != null && go != AiMd.Go.HOLD) t.action(goButton(paper.md()));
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
    tracedAt = 0;
    AiTranscript.Turn mine = transcript.ask(shown + (pics.isEmpty() ? "" : " " + EiDbBundle.message("ai.image.count", pics.size())), pics);
    turn = mine;
    Ask a = new Ask(shown, question, given, want, go, pics, List.copyOf(live), List.copyOf(history.subList(memoTo, history.size())), memo, aside, given == null ? paper : null, readFiles, effort(), db, aboutDb, source);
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
        onTurn(t -> {
          if (stop.get()) t.note(EiDbBundle.message("ai.stopped"));
          else t.error(EiDbBundle.message("ai.failed") + " " + AiChat.why(e));
        });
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
      String system = AiPrompt.withRules(AiMd.SYSTEM + AiPrompt.sqlStyle(a.db() == null ? null : a.db().kind) + "- 지금 답하는 모델은 " + AiEngine.shortName(engine.model()) + " 이다.", rules.text()) + AiRules.editableNote(AiRules.editable(rules.text()));
      phase = a.code() ? "코드" : a.want() == Want.EXPLAIN ? "설명" : "정리";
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
      AiMemo line = new AiMemo(port, a.effort(), context, tools, stop, view(context, msgs.size() - 2), msgs);
      Talk talk = new Talk(line, a.db(), attached.current(), a.past(), a.read());
      if (a.code()) coded(mine, a, talk);
      else settled(mine, a, talk);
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

  /** 사용자가 정리 파일을 고쳤으면 고친 글로 이어 간다. */
  private Ask fresh(Ask a) {
    AiMemo.Paper now = a.paper() == null ? null : a.paper().fresh();
    if (now == a.paper()) return a;
    onTurn(t -> t.notice(EiDbBundle.message("ai.md.edited", now.file().getFileName().toString())));
    return new Ask(a.shown(), a.question(), a.given(), a.want(), a.go(), a.pics(), a.live(), a.past(), a.old(),
                   a.aside() + (a.go() ? "" : AiMd.edited(now.md())), now, a.read(), a.effort(), a.db(), a.aboutDb(), a.source());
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
    if (tools != null) b.append(tools.changed(a.read()));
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
    b.append(files.text()).append(AiParts.left(files)).append(x.state()).append(x.real());
    PullChanges.Shared pulled = a.given() == null && PullLog.about(a.question()) ? pulled(a.question(), parts, current) : new PullChanges.Shared("", List.of());
    b.append(pulled.text());
    if (a.given() != null) b.append(a.given()).append('\n');
    if (tools == null && a.db() != null && a.aboutDb()) b.append(tables(a.db(), a.question(), a.given(), parts));
    List<String> sent = new ArrayList<>(AiParts.labels(files.sent()));
    sent.addAll(x.sent());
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
    if (a.go()) b.append(AiMd.go(AiMd.agreed(a.paper().md(), a.question()))).append(AnswerWhole.CHANGE);
    else if (a.want() == Want.CODE) b.append("\n\n[진행] 이 일은 정리 없이 바로 코드를 쓴다.").append(AnswerWhole.CHANGE);
    else if (explains(a)) b.append(AiPrompt.EXPLAIN).append(AiItems.of(a.question()).isEmpty() ? "" : AiPrompt.EACH);
    return b.toString();
  }

  /** 정리 없이 말로만 답할 질문인가. 정리를 두고 이야기하는 중에 되묻는 말은 정리를 고쳐 쓰게 될 수 있어 여기 들지 않는다. */
  private static boolean explains(Ask a) { return a.want() == Want.EXPLAIN || !a.code() && a.given() == null && (a.paper() == null || a.paper().done()) && !AiMemo.wants(a.question(), a.paper()); }

  /** 답이 오는 것을 화면과 기록에 남긴다. past 는 앞 대화의 글 수. */
  private AiMemo.View view(int context, int past) {
    int size = AiMemo.limit(context);
    return new AiMemo.View() {
      private boolean thinking;

      @Override
      public void piece(AiChat.Piece piece) {
        if (!piece.thinking()) onTurn(t -> t.append(piece.text()));
        else if (!thinking) onTurn(t -> t.waiting(EiDbBundle.message("ai.thinking")));
        thinking = piece.thinking();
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
        onTurn(t -> {
          t.restart(EiDbBundle.message("ai.need.reading"));
          t.more(labels);
        });
      }

      @Override public void again(String why) { onTurn(t -> t.restart(why)); }
      @Override public void hold(String why) { onTurn(t -> t.hold(why)); }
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
      show(mine, answer, a.db(), false, links);
      for (String one : notices) mine.error(one);
      if (made != null) paper = made;
      else if (a.paper() != null) paper = a.paper();
      commit(a, answer, now, k.seen());
      if (!answer.stopped() && a.want() == Want.AUTO && paper != null && !paper.done()) footer(mine, paper, made != null);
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
    t.said(left == 0 ? EiDbBundle.message(whole ? "ai.md.ready" : "ai.md.ready.still") : EiDbBundle.message(whole ? "ai.md.left" : "ai.md.left.still", left));
    List<AiChip> buttons = new ArrayList<>(List.of(goButton(p.md())));
    if (left > 0) buttons.add(AiChip.outlined(EiDbBundle.message("ai.md.copy"), () -> {
      CopyPasteManager.getInstance().setContents(new StringSelection(AiMd.copy(p.md())));
      setStatus(EiDbBundle.message("ai.md.copied", left));
    }));
    if (p.file() != null) {
      AiChip open = AiChip.outlined(EiDbBundle.message("ai.md.open"), () -> open(p.file()));
      open.setToolTipText(p.file().toString());
      buttons.add(open);
    }
    t.action(buttons.toArray(new AiChip[0]));
  }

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
    return AiChip.outlined(EiDbBundle.message("ai.md.go"), () -> {
      if (busy || switching) setStatus(EiDbBundle.message("ai.busy"));
      else if (paper == null || !paper.md().equals(md)) setStatus(EiDbBundle.message("ai.md.newer"));
      else start(EiDbBundle.message("ai.md.go"), "진행", null, Want.AUTO);
    });
  }

  /** 정리대로 고친 코드를 받아 원본에 끼워 보인다. */
  private void coded(AiTranscript.Turn mine, Ask a, Talk k) throws IOException, InterruptedException {
    List<String> notices = new ArrayList<>();
    // 진행하라며 덧붙인 말과 추천대로 하는 것도 정리 파일에 남긴다.
    String agreed = a.go() ? AiMd.agreed(a.paper().md(), a.question()) : "";
    AiMemo.Paper made = a.go() && !agreed.equals(a.paper().md()) ? kept(a.paper(), agreed, a.question(), notices) : a.paper();
    String md = a.go() ? made.md() : "";
    String request = a.go() ? made.request() : a.question();
    AiMemo.Said said = k.line().code(md);
    Fixed fixed = whole(k, new Reply(said.text(), said.stopped()), request, md);
    Reply answer = fixed.reply();
    if (!answer.stopped() && a.go()) notices.addAll(0, beside(a, md, said.text(), fixed));
    StringBuilder talk = new StringBuilder(request);
    for (AiChat.Message m : k.before()) if (m.role().equals("user")) talk.append('\n').append(m.content());
    String fix = answer.stopped() ? "" : AiRetry.ask(talk.toString(), answer.inventedNames(), answer.invented(), answer.wrong(), answer.columns());
    Set<Path> files = k.files();
    Links links = links(answer.text(), files, null);
    List<AiChat.Message> now = exchanged(k, answer);
    ApplicationManager.getApplication().invokeLater(() -> {
      if (turn != mine) return;
      mine.changed(fixed.shown());
      show(mine, answer, a.db(), !fix.isEmpty(), links);
      if (!fixed.left().isEmpty()) mine.error(fixed.left());
      if (!notices.isEmpty()) mine.said(String.join("\n", notices));
      kept(fixed);
      if (a.go()) paper = answer.stopped() ? made : made.finished();
      commit(a, answer, now, k.seen());
      if (!fix.isEmpty()) turn = transcript.again();
      else if (fixed.edited()) buildable(mine, request);
    });
    if (fix.isEmpty()) return;

    AiMemo.Said more = k.line().ask(fix);
    k.before().add(AiChat.Message.assistant(answer.text()));
    Fixed redone = whole(k, new Reply(AiEdits.headed(more.text()), more.stopped()), request, md);
    Reply second = redone.reply();
    Set<Path> all = k.files();
    Links relinked = links(second.text(), all, null);
    List<AiChat.Message> then = exchanged(k, second);
    ApplicationManager.getApplication().invokeLater(() -> {
      if (turn == null || turn == mine) return;
      turn.changed(redone.shown());
      show(turn, second, a.db(), false, relinked);
      if (!redone.left().isEmpty()) turn.error(redone.left());
      kept(redone);
      live = then;
      readFiles = k.seen();
      if (!second.text().isBlank()) history.set(history.size() - 1, AiChat.Message.assistant(answer.noted() + "\n\n" + second.noted()));
      if (fixed.edited() || redone.edited()) buildable(turn, request);
    });
  }

  /** 정리와 코드가 다른 곳: 코드가 없는 파일 · 정리에 없는데 고친 파일 · 답을 받지 못해 추천대로 한 질문. */
  private List<String> beside(Ask a, String md, String raw, Fixed fixed) {
    List<String> out = new ArrayList<>();
    List<String> left = AiMemo.left(md, raw);
    if (!left.isEmpty()) out.add(EiDbBundle.message("ai.md.missing", String.join(", ", left)));
    Set<String> extra = new LinkedHashSet<>();
    for (Draft d : fixed.drafts()) if (!md.contains(d.file().getName())) extra.add(d.file().getName());
    for (AnswerApply.Made m : fixed.created()) if (!md.contains(m.path().substring(m.path().lastIndexOf('/') + 1))) extra.add(m.path().substring(m.path().lastIndexOf('/') + 1));
    if (!extra.isEmpty()) out.add(EiDbBundle.message("ai.md.extra", String.join(", ", extra)));
    int asked = AiMd.questions(a.paper().md());
    if (asked > 0) out.add(EiDbBundle.message(AiMd.alone(a.question()) ? "ai.md.advised" : "ai.md.advised.rest", asked));
    return out;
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
    AiMdFiles list = new AiMdFiles(project);
    if (list.showAndGet() && list.chosen() != null) resume(list.chosen());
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

  /** 이어서 묻고, 답을 소스 · DB 와 견준다. */
  private Reply more(Talk k, String text) throws IOException, InterruptedException {
    AiMemo.Said s = k.line().ask(text);
    String answer = AiEdits.headed(s.text());
    // 고칠 곳만 적은 답은 원본에 끼운 뒤에 본다.
    return s.stopped() || AiEdits.marked(answer) ? new Reply(answer, s.stopped()) : checked(k, answer);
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

  /** 빌드해 본 결과와 AI 가 다시 고친 코드를 보이고, 이어지는 질문에 알린다. repaired 는 무엇을 고쳤는지, at 은 그 답의 차례. */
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
        kept(new Fixed(new Reply("", false), shown, "", made, all));
      }
      // 에러가 남았으면 다시 고친 코드에서 이어 간다.
      if (o.bad() && !code.isEmpty() && at == history.size() - 1) buildable(mine, question);
      if (o.stopped()) return;
      String told = "[Moa 확인] 앞에서 고친 소스를 빌드해 본 결과다.\n" + (repaired + "\n" + o.message()).strip() + (code.isEmpty() ? "" : "\n\n에러를 고친 코드:\n" + code);
      aside = told + "\n\n";
      if (at >= memoTo && at < history.size()) history.set(at, AiChat.Message.assistant(history.get(at).content() + "\n\n" + told));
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

  /** 원본에 끼운 답. 끼우지 못하거나 다시 묻다 끊겨도 받은 답은 그대로 보인다. question 은 요청, md 는 그 정리(없으면 빈 글). */
  private Fixed whole(Talk k, Reply first, String question, String md) throws IOException, InterruptedException {
    if (first.stopped()) return new Fixed(first);
    int size = k.line().msgs().size();
    try {
      Fixed out = fitted(k, first, question, md);
      // 사용자가 보는 답과 남은 알림. 받은 답과 다르다.
      traced("원본에 끼워 보인 답", "", out.reply().text() + (out.left().isEmpty() ? "" : "\n[알림]\n" + out.left()));
      return out;
    }
    catch (ProcessCanceledException e) {
      throw e;
    }
    catch (IOException | RuntimeException e) {
      if (stop.get()) throw e;
      LOG.warn("답을 원본과 견주지 못했습니다", e);
      AiCuts.note("실패", "답을 원본에 끼우지 못해 받은 그대로 보임: " + AiChat.why(e));
      k.line().back(size, first.text());
      return new Fixed(first.with(AiEdits.unmarked(first.text())), Map.of(), EiDbBundle.message("ai.lost.raw"), List.of(), List.of());
    }
  }

  /** 고칠 곳만 적은 답을 원본에 끼우고 빠진 것이 없는지 견준다. 있으면 다시 묻고, 덜 빠진 답을 쓴다. 나아졌는데도 깨진 곳이 남으면 한 번 더 묻는다. */
  private Fixed fitted(Talk k, Reply answer, String question, String md) throws IOException, InterruptedException {
    Originals from = originals(k, answer.text(), question);
    boolean removes = Plan.removes(question) || AiMd.removes(md);
    Reply first = named(k, answer, question, from);
    String talk = question;
    for (AiChat.Message m : k.before()) if (m.role().equals("user")) talk += "\n" + m.content();
    AnswerWhole.Result r = compared(k, first.text(), from, question, talk, removes);
    String said = first.text();
    Reply reply = first;
    List<String> dropped = new ArrayList<>();
    boolean more = true;
    for (int go = 0; go < FIXES && more; go++) {
      more = false;
      String fix = r.problems() == 0 || go > 0 && r.failed().isEmpty() && r.lost().stream().noneMatch(AnswerLoss::broken) ? "" : AnswerWhole.again(r, from.sources());
      if (fix.isEmpty() || k.line().left() - fix.length() <= AGAIN_LEAST) {
        if (!fix.isEmpty()) AiCuts.note("자리 모자람", "원본과 다른 곳을 다시 묻지 못함");
        break;
      }
      onTurn(t -> t.hold(EiDbBundle.message("ai.lost.again")));
      int size = k.line().msgs().size();
      Reply second = more(k, fix);
      AnswerWhole.Result better = second.stopped() ? null : compared(k, second.text(), from, question, talk, removes);
      String text = second.text();
      // 틀린 것만 다시 쓴 답이면 앞 답에서 넣은 묶음과 새 파일도 같이 넣는다.
      String both = better == null ? text : together(k, r, said, text, from);
      if (!both.equals(text)) {
        AnswerWhole.Result joined = compared(k, both, from, question, talk, removes);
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
      k.line().back(size, said);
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
    if (!asked.isEmpty() && k.line().left() - fix.length() > AGAIN_LEAST) {
      onTurn(t -> t.hold(EiDbBundle.message("ai.new.naming")));
      int size = k.line().msgs().size();
      Reply said = more(k, fix);
      k.line().back(size, first.text());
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

  private AnswerWhole.Result compared(Talk k, String answer, Originals from, String question, String talk, boolean removes) throws IOException, InterruptedException {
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
    if (removes) lost.removeIf(l -> !AnswerLoss.broken(l));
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

  /** 같은 이름의 다른 파일을 알리는 최대 개수. */
  private static final int SAME_ELSEWHERE = 2;

  /** files 는 sources 와 같은 차례(파일이 아니면 null), now 는 그 파일들의 지금 글. */
  private record Originals(List<AnswerWhole.Source> sources, List<VirtualFile> files, Map<VirtualFile, String> now) {}

  /** 답이 고치는 원본이 될 수 있는 글들: 질문에 붙인 쿼리, 앞 답으로 고친 파일, AI 가 읽은 파일, 답의 쿼리가 든 매퍼, 앞 대화의 쿼리. */
  private Originals originals(Talk k, String answer, String question) throws IOException, InterruptedException {
    List<Draft> before = drafts;
    List<AnswerApply.Made> news = created;
    Set<Path> read = k.files();
    return whileNotStopped(() -> ReadAction.nonBlocking(() -> {
      Set<VirtualFile> files = new LinkedHashSet<>();
      if (k.current() != null && k.current().isValid()) files.add(k.current());
      for (Path p : read) {
        VirtualFile f = LocalFileSystem.getInstance().findFileByNioFile(p);
        if (f != null) files.add(f);
      }
      for (AnswerApply.Made m : news) {
        VirtualFile f = LocalFileSystem.getInstance().findFileByPath(m.path());
        if (f != null) files.add(f);
      }
      SourceFinder finder = new SourceFinder(project, Map.of(), List.of());
      boolean dumb = DumbService.isDumb(project);
      // 읽지 않은 파일(라우터 등)을 이름만 적고 고치는 답도 있다. 이름이 같은 파일이 여럿이면 고칠 줄이 있는 것에 들어간다.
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
        if (at.file().isValid()) reveal(project, () -> new OpenFileDescriptor(project, at.file(), at.offset()).navigate(true));
      });
    }
    // 답이 길어 끊긴 것은 답 끝에 적혀 있다.
    if (r.stopped() && stop.get()) t.note(EiDbBundle.message("ai.stopped"));
    String next = EiDbBundle.message(again ? "ai.wrong.again" : "ai.wrong.ask");
    if (!r.invented().isEmpty()) t.error(EiDbBundle.message("ai.invented", next, String.join("\n", r.invented())));
    if (!r.wrong().isEmpty()) t.error(EiDbBundle.message("ai.db.wrong", db.name, next, String.join(", ", r.wrong())));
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
      updateButtons();
      // 답하다 꺼진 엔진을 버튼에 맞춘다.
      refreshEngine();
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
      out.state().append("\n[에디터에 표시된 에러: ").append(current.getName()).append("]\n").append(String.join("\n", errors)).append('\n');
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
      AnAction list = DumbAwareAction.create(e -> panel.showList());
      list.getTemplatePresentation().setText(EiDbBundle.message("ai.md.list"));
      list.getTemplatePresentation().setIcon(AllIcons.Vcs.History);
      toolWindow.setTitleActions(List.of(fresh, list));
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
