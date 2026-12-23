package ei.db.ai.ide;

import com.intellij.ide.AppLifecycleListener;
import com.intellij.ide.DataManager;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.application.WriteIntentReadAction;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.SelectionModel;
import com.intellij.openapi.fileChooser.FileChooser;
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.IndexNotReadyException;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ProjectFileIndex;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.openapi.util.Disposer;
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
import com.intellij.ui.OnePixelSplitter;
import com.intellij.ui.ScrollPaneFactory;
import com.intellij.ui.SimpleListCellRenderer;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBTextArea;
import com.intellij.ui.content.Content;
import com.intellij.ui.content.ContentFactory;
import com.intellij.util.ThrowableRunnable;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBUI;
import com.intellij.ui.JBColor;
import ei.db.EiDbBundle;
import ei.db.ai.AiChat;
import ei.db.ai.AiEngine;
import ei.db.ai.AiImages;
import ei.db.ai.AiParts;
import ei.db.ai.AiPrompt;
import ei.db.ai.AiRules;
import ei.db.ai.AiSource;
import ei.db.ai.app.WrapFlow;
import ei.db.mybatis.MapperFiles;
import org.jetbrains.annotations.NotNull;

import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.KeyEvent;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * 「AI 대화」 도구 창: AI 도우미 폴더의 엔진(llama-server)과 대화한다. 엔진은 도우미 프로그램과 같이 쓴다.
 * 「현재 파일 같이 보내기」를 켜면 보고 있는 파일(고른 글이 있으면 그것)과, 자바면 import 한 프로젝트 클래스 · 짝 매퍼 XML,
 * Vue · JS · TS 면 import 한 프로젝트 안 파일을 질문에 붙인다.
 * 「소스 찾아 보내기」를 켜면 프로젝트 소스 색인(AiSourceService)에서 질문과 관련 있는 조각을 찾아 같이 보내고, 보낸 파일을 대화에 적는다.
 * 규칙 파일(AiRules: 공통 · 이 프로젝트)은 매번 지시문 뒤에 붙인다.
 * 다른 화면(오류 설명 · 충돌 설명 · 매퍼 점검)은 askExternal 로 정해진 글과 질문을 보낸다.
 * 창을 열어도 엔진을 켜지 않는다(보내기 · 켜기 단추를 눌렀을 때만).
 */
public final class AiChatWindow extends JPanel implements Disposable {
  public static final String ID = "ei.db.AiChat";
  static final String HOME_KEY = "ei.db.ai.home";
  private static final String[] RULES_EXTENSIONS = {"md", "txt"};
  static final String MODEL_KEY = "ei.db.ai.model";
  private static final String SOURCE_KEY = "ei.db.ai.source";
  /** 찾아 보내는 소스 글 길이(글자): 현재 파일 · 고른 글을 같이 보낼 때와 아닐 때. 엔진 글 칸(64k 토큰) 안에 들게. */
  private static final int SOURCE_LIMIT = 40_000;
  private static final int SOURCE_LIMIT_WITH_FILE = 20_000;
  /** 소스 찾기 낱말로 쓰는 붙인 글(오류 · 충돌)의 앞부분 길이(글자). */
  private static final int SEARCH_HEAD = 6_000;
  /** 소스 색인을 다시 훑는 간격(바뀐 파일만 다시 읽는다). */
  private static final long SOURCE_REFRESH_MILLIS = 60_000;
  /** 이름을 부르지 않은 파일의 글 길이(글자): 참조 클래스 · 참조 프런트 파일 하나, 매퍼 XML 하나. 이름을 부른 파일은 AiParts.WHOLE_LIMIT 까지. */
  private static final int CLASS_LIMIT = 6_000;
  private static final int XML_LIMIT = 12_000;
  private static final int CLASS_COUNT = 5;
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
  /** 다시 보내는 앞 대화 수(질문 + 답). */
  private static final int HISTORY = 6;
  /** 엔진을 이 IDE 가 켰는지. IDE 를 끌 때 그때만 끈다. */
  static final AtomicBoolean STARTED_HERE = new AtomicBoolean();

  private final Project project;
  private final ComboBox<Path> modelBox = new ComboBox<>();
  private final JBCheckBox deep = new JBCheckBox(EiDbBundle.message("ai.deep"));
  private final JBCheckBox withFile = new JBCheckBox(EiDbBundle.message("ai.with.file"), true);
  private final JBCheckBox withSource = new JBCheckBox(EiDbBundle.message("ai.with.source"),
                                                       PropertiesComponent.getInstance().getBoolean(SOURCE_KEY, true));
  private final JBLabel status = new JBLabel(" ");
  private final AiTranscript transcript;
  private final JBTextArea input = new JBTextArea(4, 1);
  private final JButton send = new JButton(EiDbBundle.message("ai.send"));
  private final JButton stopButton = new JButton(EiDbBundle.message("ai.stop"));
  private final List<AiChat.Message> history = new ArrayList<>();
  /** 다음 질문에 붙일 그림. 보낸 뒤 비운다(대화 기록에는 글만 남긴다). */
  private final List<String> images = new ArrayList<>();
  private final JBLabel imageInfo = new JBLabel();
  private final AtomicBoolean stop = new AtomicBoolean();
  private volatile String lastAnswer = "";
  /** 이 대화에 마지막으로 적은 규칙 파일 알림. 같은 알림을 질문마다 되풀이하지 않는다. */
  private volatile List<String> rulesNotices = List.of();
  /** 답을 받는 중인 차례. 화면 스레드에서만 읽고 쓴다. 없으면 null. */
  private AiTranscript.Turn turn;

  private AiChatWindow(Project project) {
    super(new BorderLayout());
    this.project = project;
    add(top(), BorderLayout.NORTH);
    transcript = new AiTranscript(project, this::insertCode);
    Disposer.register(this, transcript);
    input.setFont(JBFont.label());
    input.getEmptyText().setText(EiDbBundle.message("ai.input.hint"));
    input.setLineWrap(true);
    input.setWrapStyleWord(true);
    input.setBorder(JBUI.Borders.empty(6));
    JPanel bottom = new JPanel(new BorderLayout());
    bottom.add(ScrollPaneFactory.createScrollPane(input, true), BorderLayout.CENTER);
    bottom.add(buttons(), BorderLayout.SOUTH);
    OnePixelSplitter split = new OnePixelSplitter(true, 0.75f);
    split.setHonorComponentsMinimumSize(false);
    split.setFirstComponent(transcript.component());
    split.setSecondComponent(bottom);
    add(split, BorderLayout.CENTER);
    loadModels();
  }

  private JComponent top() {
    JPanel p = new JPanel(new BorderLayout(JBUI.scale(6), JBUI.scale(4)));
    p.setBorder(JBUI.Borders.compound(JBUI.Borders.customLineBottom(JBColor.border()), JBUI.Borders.empty(4, 6)));
    p.add(new JBLabel(EiDbBundle.message("ai.model")), BorderLayout.WEST);
    p.add(modelBox, BorderLayout.CENTER);
    JButton folder = new JButton(EiDbBundle.message("ai.folder"));
    p.add(folder, BorderLayout.EAST);
    JPanel row = new JPanel(new WrapFlow(FlowLayout.LEFT, JBUI.scale(6), JBUI.scale(4)));
    JButton on = new JButton(EiDbBundle.message("ai.engine.on"));
    JButton off = new JButton(EiDbBundle.message("ai.engine.off"));
    JButton rules = new JButton(EiDbBundle.message("ai.rules"));
    rules.setToolTipText(EiDbBundle.message("ai.rules.tip"));
    withSource.setToolTipText(EiDbBundle.message("ai.with.source.tip"));
    row.add(on);
    row.add(off);
    row.add(deep);
    row.add(withFile);
    row.add(withSource);
    row.add(rules);
    row.add(status);
    withSource.addActionListener(e -> PropertiesComponent.getInstance().setValue(SOURCE_KEY, withSource.isSelected(), true));
    rules.addActionListener(e -> openRules(rules));
    p.add(row, BorderLayout.SOUTH);
    modelBox.setRenderer(SimpleListCellRenderer.create("", m -> m.getFileName().toString()));
    modelBox.addActionListener(e -> {
      if (modelBox.getSelectedItem() instanceof Path m) PropertiesComponent.getInstance().setValue(MODEL_KEY, m.getFileName().toString());
    });
    folder.addActionListener(e -> chooseHome());
    on.addActionListener(e -> startEngine(null));
    off.addActionListener(e -> ApplicationManager.getApplication().executeOnPooledThread(() -> {
      try {
        AiEngine.stop();
        STARTED_HERE.set(false);
        setStatus(EiDbBundle.message("ai.engine.stopped"));
      }
      catch (IOException ex) {
        setStatus(ex.getMessage());
      }
    }));
    return p;
  }

  private JComponent buttons() {
    JPanel row = new JPanel(new WrapFlow(FlowLayout.LEFT, JBUI.scale(6), JBUI.scale(4)));
    row.setBorder(JBUI.Borders.customLineTop(JBColor.border()));
    JButton insert = new JButton(EiDbBundle.message("ai.insert"));
    JButton copy = new JButton(EiDbBundle.message("ai.copy"));
    JButton fresh = new JButton(EiDbBundle.message("ai.new"));
    JButton picture = new JButton(EiDbBundle.message("ai.image"));
    picture.setToolTipText(EiDbBundle.message("ai.image.tip"));
    row.add(send);
    row.add(stopButton);
    row.add(insert);
    row.add(copy);
    row.add(fresh);
    row.add(picture);
    row.add(imageInfo);
    picture.addActionListener(e -> pickImage());
    input.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_V, KeyEvent.CTRL_DOWN_MASK), "ai.paste");
    input.getActionMap().put("ai.paste", new AbstractAction() {
      @Override public void actionPerformed(java.awt.event.ActionEvent e) {
        try {
          String img = AiImages.fromClipboard();
          if (img == null) input.paste();
          else addImage(img);
        }
        catch (IOException ex) {
          setStatus(ex.getMessage());
        }
      }
    });
    stopButton.setEnabled(false);
    send.addActionListener(e -> ask());
    stopButton.addActionListener(e -> stop.set(true));
    insert.addActionListener(e -> insertCode(AiPrompt.lastCode(lastAnswer)));
    copy.addActionListener(e -> {
      String code = AiPrompt.lastCode(lastAnswer);
      CopyPasteManager.getInstance().setContents(new StringSelection(code != null ? code : lastAnswer));
    });
    fresh.addActionListener(e -> {
      // 받는 중인 답은 멈추고, 새 대화의 기록에 넣지 않는다.
      stop.set(true);
      turn = null;
      history.clear();
      images.clear();
      updateImageInfo();
      transcript.clear();
      lastAnswer = "";
      rulesNotices = List.of();
    });
    input.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, KeyEvent.CTRL_DOWN_MASK), "ai.send");
    input.getActionMap().put("ai.send", new AbstractAction() {
      @Override public void actionPerformed(java.awt.event.ActionEvent e) { ask(); }
    });
    return row;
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

  private void addImage(String dataUrl) {
    images.add(dataUrl);
    updateImageInfo();
  }

  private void updateImageInfo() {
    imageInfo.setText(images.isEmpty() ? "" : EiDbBundle.message("ai.image.count", images.size()));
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

  private void loadModels() {
    modelBox.removeAllItems();
    Path home = home();
    if (home == null) {
      setStatus(EiDbBundle.message("ai.folder.none"));
      return;
    }
    try {
      String saved = PropertiesComponent.getInstance().getValue(MODEL_KEY);
      for (Path m : AiEngine.models(home)) {
        modelBox.addItem(m);
        if (m.getFileName().toString().equals(saved)) modelBox.setSelectedItem(m);
      }
      setStatus(modelBox.getItemCount() == 0 ? EiDbBundle.message("ai.model.none") : " ");
    }
    catch (IOException e) {
      setStatus(e.getMessage());
    }
  }

  /** 엔진을 켜고(켜져 있으면 그대로) then 을 백그라운드에서 잇는다. */
  private void startEngine(Runnable then) {
    Path home = home();
    if (home == null || !(modelBox.getSelectedItem() instanceof Path model)) {
      String why = EiDbBundle.message(home == null ? "ai.folder.none" : "ai.model.none");
      setStatus(why);
      onTurn(t -> t.error(why));
      finishAsk();
      return;
    }
    new Task.Backgroundable(project, EiDbBundle.message("ai.engine.starting"), true) {
      @Override public void run(@NotNull ProgressIndicator indicator) {
        try {
          boolean already = AiEngine.running().filter(r -> r.model().equals(model.getFileName().toString())).isPresent();
          if (!already) {
            String warn = AiEngine.memoryWarning(model);
            if (warn != null && !confirm(warn)) {
              onTurn(t -> t.note(EiDbBundle.message("ai.stopped")));
              finishAsk();
              return;
            }
          }
          AiEngine.Running r = AiEngine.start(home, model, text -> {
            indicator.setText(text);
            setStatus(text);
          });
          if (!already) STARTED_HERE.set(true);
          setStatus(EiDbBundle.message("ai.engine.on.status", r.model(), AiEngine.label(r.variant())));
          if (then != null) then.run();
        }
        catch (IOException e) {
          setStatus(EiDbBundle.message("ai.engine.failed"));
          ApplicationManager.getApplication().invokeLater(() -> {
            if (turn != null) turn.error(e.getMessage());
            else transcript.error(e.getMessage());
          });
          finishAsk();
          AiAvailability.afterStartFailed(project);
        }
        catch (InterruptedException e) {
          Thread.currentThread().interrupt();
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
    if (question.isEmpty() || !send.isEnabled()) return;
    input.setText("");
    start(question, question, null);
  }

  /**
   * 다른 화면에서 정해진 글(context)과 질문을 보낸다. shown 은 대화에 질문으로 보이는 짧은 글.
   * 이미 답을 받는 중이면 보내지 않고 알린다. 화면 스레드에서 부른다.
   */
  void askExternal(String shown, String question, String context) {
    if (!send.isEnabled()) {
      setStatus(EiDbBundle.message("ai.busy"));
      return;
    }
    start(shown, question, context);
  }

  /** given 이 null 이면 「현재 파일 같이 보내기」 에 따라 편집기 글을 붙이고, 아니면 given 을 붙인다. */
  private void start(String shown, String question, String given) {
    WriteIntentReadAction.run(this::saveRules);
    List<String> pics = List.copyOf(images);
    images.clear();
    updateImageInfo();
    send.setEnabled(false);
    stopButton.setEnabled(true);
    stop.set(false);
    boolean thinking = deep.isSelected();
    boolean attach = given == null && withFile.isSelected();
    boolean source = withSource.isSelected();
    // 「전체 소스 보여줘」 처럼 이름이 없으면 앞에서 부른 이름을 따른다. 다른 화면에서 온 질문은 붙인 글만 본다.
    String naming = given == null ? AiParts.naming(question, history) : "";
    Set<String> names = AiSource.names(naming);
    AiTranscript.Turn mine = transcript.ask(shown + (pics.isEmpty() ? "" : " " + EiDbBundle.message("ai.image.count", pics.size())));
    turn = mine;
    ReadAction.nonBlocking(() -> {
        Attached a = new Attached(new ArrayList<>(), new HashSet<>(), new HashSet<>());
        if (!attach) return a;
        try {
          context(names, a);
        }
        catch (IndexNotReadyException e) {
          // 인덱싱이 막 시작됐으면 그때까지 붙인 것만 보낸다.
        }
        return a;
      })
      .finishOnUiThread(com.intellij.openapi.application.ModalityState.any(), attached -> {
        String search = given == null ? question : question + "\n" + cut(given, SEARCH_HEAD);
        List<AiChat.Message> before = AiParts.recent(history.subList(Math.max(0, history.size() - HISTORY), history.size()));
        startEngine(() -> chat(mine, shown, question, given, attached, pics, before, thinking, source ? search : null, naming));
      })
      .submit(com.intellij.util.concurrency.AppExecutorUtil.getAppExecutorService())
      .onError(e -> {
        onTurn(t -> t.error(EiDbBundle.message("ai.failed") + " " + e.getMessage()));
        finishAsk();
      });
  }

  /**
   * 백그라운드에서: 엔진에 묻고 (before: 화면 스레드에서 떠 둔 앞 대화) 답을 조각마다 붙인다.
   * 질문 앞에 붙이는 것: 소스 색인에서 찾은 조각(search 가 있을 때) · 이름을 부른 파일과 현재 파일(attached) · 다른 화면에서 준 글(given).
   */
  private void chat(AiTranscript.Turn mine, String shown, String question, String given, Attached attached, List<String> pics,
                    List<AiChat.Message> before, boolean thinking, String search, String naming) {
    try {
      AiEngine.Running engine = AiEngine.running().orElseThrow(() -> new IOException(EiDbBundle.message("ai.engine.off.status")));
      int port = engine.port();
      Path home = home();
      if (!pics.isEmpty() && (home == null || AiEngine.visionFile(home.resolve(AiEngine.MODELS).resolve(engine.model())) == null)) {
        throw new IOException(EiDbBundle.message("ai.image.none"));
      }
      int room = AiParts.TOTAL_LIMIT - question.length() - (given == null ? 0 : given.length());
      for (AiChat.Message m : before) room -= m.content().length();
      String found = search == null ? "" : sources(search, naming, given != null, attached, room);
      AiParts.Fitted files = AiParts.fit(attached.parts(), AiSource.names(naming), room - found.length());
      if (!files.cut().isEmpty()) onTurn(t -> t.notice(EiDbBundle.message("ai.files.cut", String.join(", ", files.cut()))));
      String ctx = found + files.text() + (given == null ? "" : given);
      List<AiChat.Message> msgs = new ArrayList<>();
      AiRules.Loaded rules = AiRules.load(AiSourceService.baseDir(project));
      if (!rules.notices().isEmpty() && !rules.notices().equals(rulesNotices)) onTurn(t -> t.notice(String.join("\n", rules.notices())));
      rulesNotices = rules.notices();
      msgs.add(AiChat.Message.system(AiPrompt.withRules(AiPrompt.system(null), rules.text())));
      msgs.addAll(before);
      msgs.add(AiChat.Message.user(ctx.isEmpty() ? question : ctx + "\n[질문]\n" + question, pics));
      boolean[] thinkingShown = {false};
      String answer = AiChat.send(port, msgs, thinking, stop, piece -> {
        if (piece.thinking()) {
          if (!thinkingShown[0]) onTurn(t -> t.waiting(EiDbBundle.message("ai.thinking")));
          thinkingShown[0] = true;
          return;
        }
        onTurn(t -> t.append(piece.text()));
      });
      boolean stopped = stop.get();
      ApplicationManager.getApplication().invokeLater(() -> {
        // 「새 대화」 로 지웠으면 남기지 않는다.
        if (turn != mine) return;
        mine.finish();
        if (stopped) mine.note(EiDbBundle.message("ai.stopped"));
        if (!answer.isBlank()) mine.copyable();
        history.add(AiChat.Message.user(shown));
        history.add(AiChat.Message.assistant(answer));
        lastAnswer = answer;
      });
    }
    catch (IOException | RuntimeException e) {
      onTurn(t -> t.error(EiDbBundle.message("ai.failed") + " " + e.getMessage()));
    }
    catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
    finally {
      finishAsk();
    }
  }

  /**
   * 소스 색인을 (오래됐으면) 다시 훑어 naming 에 이름이 나온 파일은 attached 에 통째로 더하고, search 로 찾은 다른 파일의 조각을 돌려준다.
   * 찾은 파일 이름을 대화에 적는다. 조각은 이름을 부른 파일이 들어가고 남는 자리만 쓴다. 실패하면 빈 글.
   */
  private String sources(String search, String naming, boolean external, Attached attached, int room) {
    try {
      AiSource src = AiSourceService.get(project).source();
      boolean first = !src.built();
      if (first) setStatus(EiDbBundle.message("ai.source.indexing"));
      AiSource.Stats st = src.refreshIfOlder(SOURCE_REFRESH_MILLIS, stop::get, this::setStatus);
      if (first && src.built()) setStatus(EiDbBundle.message(st.skipped() > 0 ? "ai.source.built.skipped" : "ai.source.built", st.files(), st.skipped()));
      List<String> names = new ArrayList<>();
      int limit = external || !attached.parts().isEmpty() ? SOURCE_LIMIT_WITH_FILE : SOURCE_LIMIT;
      for (Path p : src.named(naming)) {
        if (attached.named().contains(p)) continue;
        String text;
        try {
          text = AiSource.read(p);
        }
        catch (IOException e) {
          continue;
        }
        attached.add("[물어본 파일: " + src.relative(p) + "]", p.getFileName().toString(), p, text, AiParts.WHOLE_LIMIT, AiParts.Rank.ASKED);
        names.add(src.relative(p));
      }
      limit = Math.min(limit, room - attached.asked());
      List<AiSource.Hit> hits = limit <= 0 ? List.of() : src.search(search, limit, attached.whole());
      if (hits.isEmpty() && limit > 0 && !external) hits = src.search(naming, limit, attached.whole());
      if (names.isEmpty() && hits.isEmpty()) return "";
      for (AiSource.Hit h : hits) if (!names.contains(h.path())) names.add(h.path() + " (" + h.fromLine() + "~" + h.toLine() + ")");
      onTurn(t -> t.sources(names));
      return AiSource.format(hits);
    }
    catch (IOException e) {
      setStatus(EiDbBundle.message("ai.source.failed", e.getMessage()));
      return "";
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

  /** 「규칙 파일」: 공통 · 이 프로젝트 규칙을 열거나, 다른 파일로 정하거나, 기본 자리로 돌린다. */
  private void openRules(JComponent anchor) {
    Path base = AiSourceService.baseDir(project);
    DefaultActionGroup menu = new DefaultActionGroup();
    addRules(menu, AiRules.common(), "ai.rules.common", AiRules::chooseCommon);
    if (base != null) {
      menu.addSeparator();
      addRules(menu, AiRules.project(base), "ai.rules.project", f -> AiRules.chooseProject(base, f));
    }
    JBPopupFactory.getInstance()
      .createActionGroupPopup(null, menu, DataManager.getInstance().getDataContext(anchor), JBPopupFactory.ActionSelectionAid.SPEEDSEARCH, false)
      .showUnderneathOf(anchor);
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
      send.setEnabled(true);
      stopButton.setEnabled(false);
    });
  }

  /** 질문에 붙일 파일들. whole: 소스 찾기에서 또 찾지 않을 파일(한도를 넘어 잘리는 파일은 넣지 않는다), named: 이름을 불러 붙인 파일. */
  private record Attached(List<AiParts.Part> parts, Set<Path> whole, Set<Path> named) {
    void add(String kind, VirtualFile f, String text, int limit, AiParts.Rank rank, Set<String> names) {
      Path path = f.isInLocalFileSystem() ? f.toNioPath() : null;
      boolean asked = path != null && AiSource.named(path, names);
      add("[" + kind + ": " + f.getName() + "]", f.getName(), path, text, asked ? AiParts.WHOLE_LIMIT : limit, asked ? AiParts.Rank.ASKED : rank);
    }

    void add(String head, String name, Path path, String text, int limit, AiParts.Rank rank) {
      parts.add(new AiParts.Part(head, name, text, limit, rank));
      if (path == null) return;
      if (rank == AiParts.Rank.ASKED) named.add(path);
      if (text.length() <= limit) whole.add(path);
    }

    /** 이름을 부른 파일들이 쓸 글 길이. */
    int asked() {
      int n = 0;
      for (AiParts.Part p : parts) if (p.rank() == AiParts.Rank.ASKED) n += Math.min(p.text().length(), p.limit());
      return n;
    }
  }

  /** 읽기 동작 안에서 out 에 더한다: 보고 있는 파일 · import 한 프로젝트 클래스 · 짝 매퍼 XML · 프런트 import · JSP/HTML 이 붙인 파일. names 에 이름이 있는 파일은 통째로. */
  private void context(Set<String> names, Attached out) {
    Editor editor = FileEditorManager.getInstance(project).getSelectedTextEditor();
    if (editor == null) return;
    Document doc = editor.getDocument();
    VirtualFile vf = FileDocumentManager.getInstance().getFile(doc);
    if (vf == null) return;
    SelectionModel sel = editor.getSelectionModel();
    // 이름을 부르면 고른 부분이 있어도 파일을 통째로 보낸다.
    if (sel.hasSelection() && !(vf.isInLocalFileSystem() && AiSource.named(vf.toNioPath(), names))) {
      out.add("현재 파일의 고른 부분", vf, String.valueOf(sel.getSelectedText()), AiParts.WHOLE_LIMIT, AiParts.Rank.CURRENT, names);
    }
    else out.add("현재 파일", vf, doc.getText(), AiParts.WHOLE_LIMIT, AiParts.Rank.CURRENT, names);
    PsiFile psi = PsiManager.getInstance(project).findFile(vf);
    // 인덱싱 중에는 참조를 풀 수 없어 현재 파일만 보낸다.
    if (psi instanceof PsiJavaFile java && !DumbService.isDumb(project)) {
      ProjectFileIndex index = ProjectFileIndex.getInstance(project);
      int added = 0;
      if (java.getImportList() != null) {
        List<PsiImportStatementBase> imports = new ArrayList<>(List.of(java.getImportList().getAllImportStatements()));
        // 이름을 부른 클래스가 개수 한도에 밀리지 않게 앞으로.
        imports.sort(Comparator.comparing(i -> !namedImport(i, names)));
        for (PsiImportStatementBase imp : imports) {
          if (added >= CLASS_COUNT) break;
          if (!(imp.resolve() instanceof PsiClass cls) || cls.getContainingFile() == null) continue;
          VirtualFile f = cls.getContainingFile().getVirtualFile();
          if (f == null || !index.isInSourceContent(f)) continue;
          out.add("참조 클래스", f, cls.getContainingFile().getText(), CLASS_LIMIT, AiParts.Rank.OTHER, names);
          added++;
        }
      }
      for (PsiClass cls : java.getClasses()) {
        if (!cls.isInterface() || cls.getQualifiedName() == null) continue;
        for (VirtualFile xml : MapperFiles.xmlFor(project, cls.getQualifiedName())) {
          Document xd = FileDocumentManager.getInstance().getDocument(xml);
          if (xd == null) continue;
          out.add("매퍼 XML", xml, xd.getText(), XML_LIMIT, AiParts.Rank.OTHER, names);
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
        if (added >= CLASS_COUNT) break;
        VirtualFile f = page ? pageFile(vf, spec) : frontFile(vf, spec, config, configText);
        if (f == null || f.equals(vf) || f.getName().contains(MIN_MARK)) continue;
        Document fd = FileDocumentManager.getInstance().getDocument(f);
        if (fd == null) continue;
        out.add("참조 파일", f, fd.getText(), CLASS_LIMIT, AiParts.Rank.OTHER, names);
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
    return text.length() <= limit ? text : text.substring(0, limit) + "\n…(길어서 " + (text.length() - limit) + "자 줄임)";
  }

  /** 코드를 편집기 커서 자리(고른 글이 있으면 그 자리)에 넣는다. code 가 null 이면 넣을 코드가 없다고 알린다. */
  private void insertCode(String code) {
    Editor editor = FileEditorManager.getInstance(project).getSelectedTextEditor();
    if (code == null || editor == null) {
      setStatus(EiDbBundle.message(code == null ? "ai.no.code" : "ai.no.editor"));
      return;
    }
    Document doc = editor.getDocument();
    if (!doc.isWritable()) {
      setStatus(EiDbBundle.message("ai.no.editor"));
      return;
    }
    WriteCommandAction.runWriteCommandAction(project, EiDbBundle.message("ai.insert"), null, () -> {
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
    ApplicationManager.getApplication().invokeLater(() -> status.setText(text));
  }

  @Override
  public void dispose() {
    stop.set(true);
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
      toolWindow.getContentManager().addContent(c);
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

  /** 「AI 에게 물어보기」: 창을 열고 「현재 파일 같이 보내기」를 켠 뒤 입력 칸으로 간다(고른 글이 같이 간다). */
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
      if (!STARTED_HERE.get()) return;
      try {
        AiEngine.stop();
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
