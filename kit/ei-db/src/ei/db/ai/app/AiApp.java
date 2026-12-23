package ei.db.ai.app;

import ei.db.DbConfig;
import ei.db.DbKind;
import ei.db.Meta;
import ei.db.SqlGuard;
import ei.db.ai.AiChat;
import ei.db.ai.AiEngine;
import ei.db.ai.AiImages;
import ei.db.ai.AiPrompt;
import ei.db.ai.AiRules;
import ei.db.ai.AiSource;
import ei.db.bench.Examples;

import javax.swing.*;
import javax.swing.border.AbstractBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.BadLocationException;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.table.DefaultTableModel;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeCellRenderer;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.Vector;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 회사 PC 용 AI 쿼리 도우미(Moa 의 jbr 로 따로 실행). 왼쪽 DB 테이블 나무(조회 전용), 가운데 대화 · 예제, 오른쪽 SQL 과 결과.
 * 「소스 폴더」를 고르고 「소스 찾아 보내기」를 켜면 그 폴더를 이 PC 안에서 인덱싱해 질문과 관련 있는 조각을 같이 보낸다(AiSource).
 * 규칙 파일(AiRules: 공통 · 소스 폴더의 것)은 대화마다 지시문 뒤에 붙인다.
 * 실행: java -Dmoa.ai.home=<도우미 폴더> -cp <Moa>\plugins\ei-db\lib\* ei.db.ai.app.AiApp
 */
public final class AiApp {
  /** 결과 표에 보여 줄 최대 줄 수. */
  private static final int MAX_ROWS = 1000;
  /** 조회 하나가 이 시간(초)을 넘으면 멈춘다. */
  private static final int QUERY_TIMEOUT = 60;
  /** 창 크기: 화면의 비율. */
  private static final double WINDOW_SHARE = 0.85;
  /** 대화 기록으로 다시 보내는 앞 대화 수(질문 + 답). 길면 엔진의 글 칸을 넘는다. */
  private static final int HISTORY = 6;
  private static final int GAP = 4;
  /** 칸 사이 빈 틈 분할선 굵기(테두리 있는 칸끼리는 선 없이 틈으로 나눈다). */
  private static final int SPLIT_GAP = 6;
  private static final int ARC = 6;
  private static final Color ME_LIGHT = new Color(0x2F65CA);
  private static final Color ME_DARK = new Color(0x6FA8FF);
  private static final Color AI_LIGHT = new Color(0x2E7D32);
  private static final Color AI_DARK = new Color(0x7BC67E);
  /** 고른 모양을 적어 두는 파일(~/.moa-ai 안): dark · light. */
  private static final String THEME_FILE = "app-theme.txt";
  private static final String THEME_DARK = "dark";
  private static final String THEME_LIGHT = "light";
  private static final String[] THEME_NAMES = {"어두운 모양", "밝은 모양"};
  /** SQL 칸 글꼴: 앞의 것부터 이 PC 에 있는 것. */
  private static final List<String> MONO_FONTS = List.of("Moa Mono", "D2Coding", "JetBrains Mono", "Consolas");
  /** 주된 단추(보내기 · 접속 · 실행): 모양의 기본 단추 색. */
  private static final String PRIMARY_STYLE =
    "background: $Button.default.background; foreground: $Button.default.foreground; " +
    "hoverBackground: $Button.default.hoverBackground; pressedBackground: $Button.default.pressedBackground; borderColor: $Button.default.borderColor";
  private static final String TOOL_BUTTON = "toolBarButton";
  /** 모양 라이브러리(FlatLaf, 도우미 폴더 lib 의 jar). 없으면(Moa 플러그인 jar 로만 띄울 때) 윈도우 기본 모양. */
  private static final String DARK_LAF = "com.formdev.flatlaf.FlatDarkLaf";
  private static final String LIGHT_LAF = "com.formdev.flatlaf.FlatIntelliJLaf";
  private static final String INPUT_HINT = "질문을 쓰고 Ctrl+Enter 로 보냅니다. 그림은 Ctrl+V 로 붙여 넣습니다.";
  /** 고른 소스 폴더를 적어 두는 파일(~/.moa-ai 안). */
  private static final String SOURCE_FILE = "app-source.txt";
  /** 찾아 보내는 소스 글 길이(글자), 소스 색인을 다시 훑는 간격. */
  private static final int SOURCE_LIMIT = 40_000;
  private static final long SOURCE_REFRESH_MILLIS = 60_000;
  private static final Color SOURCE_NOTE = Color.GRAY;
  /** .md 에 연결된 프로그램이 없을 때 규칙 파일을 여는 프로그램. */
  private static final String NOTEPAD = "notepad.exe";

  private final Path home;
  private final JFrame frame = new JFrame("Moa AI 쿼리 도우미");
  private final ExecutorService worker = Executors.newSingleThreadExecutor();
  private final ExecutorService db = Executors.newSingleThreadExecutor();

  private final JComboBox<Path> modelBox = new JComboBox<>();
  private final JCheckBox deep = new JCheckBox("깊게 생각");
  private final JCheckBox withSource = new JCheckBox("소스 찾아 보내기", true);
  private final JButton sourceButton = new JButton("소스 폴더…");
  private final JComboBox<String> themeBox = new JComboBox<>(THEME_NAMES);
  private static boolean dark = true;
  private final JButton rulesButton = new JButton("규칙 파일");
  /** 고른 소스 폴더의 색인. 폴더를 고르지 않았으면 null. */
  private volatile AiSource source;
  private final JButton engineOn = new JButton("엔진 켜기");
  private final JButton engineOff = new JButton("엔진 끄기");
  private final JLabel status = new JLabel(" ");

  private final JComboBox<DbConfig> connBox = new JComboBox<>();
  private final JTextField tableFilter = new JTextField();
  private final DefaultMutableTreeNode treeRoot = new DefaultMutableTreeNode("테이블");
  private final JTree tree = new JTree(new DefaultTreeModel(treeRoot));
  private final JLabel picked = new JLabel("테이블을 고르면 AI 에 같이 보냅니다");
  private final JLabel connState = new JLabel("접속 안 됨");
  private final JButton connectButton = new JButton("접속");
  private List<Meta.Table> allTables = List.of();

  private final JTextPane transcript = new JTextPane();
  private final JTextArea input = new JTextArea(4, 1) {
    @Override protected void paintComponent(Graphics g) {
      super.paintComponent(g);
      if (getDocument().getLength() > 0) return;
      Graphics2D g2 = (Graphics2D)g.create();
      if (Toolkit.getDefaultToolkit().getDesktopProperty("awt.font.desktophints") instanceof Map<?, ?> hints) g2.addRenderingHints(hints);
      g2.setColor(UIManager.getColor("textInactiveText"));
      Insets in = getInsets();
      g2.drawString(INPUT_HINT, in.left, in.top + g2.getFontMetrics().getAscent());
      g2.dispose();
    }
  };
  private final JButton send = new JButton("보내기");
  private final JButton stopButton = new JButton("멈춤");
  private final List<AiChat.Message> history = new ArrayList<>();
  /** 다음 질문에 붙일 그림. 보낸 뒤 비운다(대화 기록에는 글만 남긴다). */
  private final List<String> images = new ArrayList<>();
  private final JLabel imageInfo = new JLabel();
  private final AtomicBoolean stop = new AtomicBoolean();
  private volatile String lastAnswer = "";
  /** 이 대화에 마지막으로 적은 규칙 파일 알림. 같은 알림을 질문마다 되풀이하지 않는다. */
  private volatile List<String> rulesNotices = List.of();

  private final JTextField exampleFilter = new JTextField();
  private final DefaultListModel<Examples.Example> exampleModel = new DefaultListModel<>();
  private final JList<Examples.Example> exampleList = new JList<>(exampleModel);
  private final JTextArea exampleText = new JTextArea();

  private final JTextArea sql = new JTextArea();
  private final DefaultTableModel resultModel = new DefaultTableModel();
  private final JTable result = new JTable(resultModel);
  private final JLabel resultInfo = new JLabel(" ");

  private List<DbConfig> configs = new ArrayList<>();
  private DbConfig current;
  private Connection conn;
  /** 칼럼을 읽어 둔 테이블(나무 · AI 설명에 같이 쓴다). */
  private final Map<String, List<Meta.Column>> columns = new java.util.concurrent.ConcurrentHashMap<>();

  private AiApp(Path home) {
    this.home = home;
  }

  public static void main(String[] args) {
    String prop = System.getProperty("moa.ai.home");
    Path home = Path.of(prop != null ? prop : ".").toAbsolutePath().normalize();
    // 회사 PC 는 서명 없는 DLL 을 막으므로 모양 라이브러리의 창틀 DLL 을 쓰지 않는다(창틀은 jbr 이 그린다).
    System.setProperty("flatlaf.useNativeLibrary", "false");
    SwingUtilities.invokeLater(() -> {
      applyTheme(!THEME_LIGHT.equals(savedTheme()));
      if (!AiEngine.isHome(home)) {
        JOptionPane.showMessageDialog(null, "도우미 폴더가 아닙니다(engine · models 가 없음):\n" + home, "Moa AI 쿼리 도우미",
                                      JOptionPane.ERROR_MESSAGE);
        System.exit(1);
      }
      new AiApp(home).show();
    });
  }

  private void show() {
    try {
      AiEngine.rememberHome(home);
    }
    catch (IOException e) {
      setStatus("도우미 폴더 위치를 적지 못했습니다(Moa 창에서 직접 고르세요): " + e.getMessage());
    }
    frame.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
    frame.addWindowListener(new WindowAdapter() {
      @Override public void windowClosing(WindowEvent e) { close(); }
    });
    frame.setLayout(new BorderLayout());
    frame.add(top(), BorderLayout.NORTH);
    JSplitPane right = split(JSplitPane.HORIZONTAL_SPLIT, center(), sqlPanel(), 0.5);
    JSplitPane main = split(JSplitPane.HORIZONTAL_SPLIT, dbPanel(), right, 0.2);
    main.setBorder(BorderFactory.createEmptyBorder(SPLIT_GAP, SPLIT_GAP, SPLIT_GAP, SPLIT_GAP));
    frame.add(main, BorderLayout.CENTER);
    status.setBorder(BorderFactory.createCompoundBorder(new Line(true), BorderFactory.createEmptyBorder(4, 10, 4, 10)));
    status.putClientProperty("FlatLaf.styleClass", "small");
    frame.add(status, BorderLayout.SOUTH);
    Dimension screen = Toolkit.getDefaultToolkit().getScreenSize();
    frame.setSize((int)(screen.width * WINDOW_SHARE), (int)(screen.height * WINDOW_SHARE));
    frame.setLocationRelativeTo(null);
    frame.setVisible(true);
    main.setDividerLocation(0.2);
    right.setDividerLocation(0.5);
    loadModels();
    loadSource();
    loadConnections();
    filterExamples();
    worker.submit(() -> AiEngine.running().ifPresent(r -> setStatus("켜져 있는 엔진을 씁니다: " + r.model() + " · " + AiEngine.label(r.variant()))));
  }

  private JComponent top() {
    JPanel p = new JPanel(new WrapFlow(FlowLayout.LEFT, 6, GAP));
    p.setBorder(BorderFactory.createCompoundBorder(new Line(false), BorderFactory.createEmptyBorder(2, 6, 2, 6)));
    deep.setToolTipText("켜면 답하기 전에 오래 생각합니다. 어려운 쿼리에 쓰고, 느립니다.");
    withSource.setToolTipText("고른 소스 폴더를 이 PC 안에서 인덱싱해 질문과 관련 있는 파일 조각을 같이 보냅니다. 소스는 밖으로 나가지 않습니다.");
    rulesButton.setToolTipText("AI 에게 매번 같이 보내는 회사 · 프로젝트 규칙 파일을 엽니다. 없으면 템플릿을 만듭니다.");
    themeBox.setToolTipText("화면 모양. 고른 것은 다음에도 씁니다.");
    themeBox.setSelectedIndex(dark ? 0 : 1);
    themeBox.setEnabled(UIManager.getLookAndFeel().getClass().getName().equals(dark ? DARK_LAF : LIGHT_LAF));
    for (JButton b : List.of(engineOn, engineOff, sourceButton, rulesButton)) b.putClientProperty("JButton.buttonType", TOOL_BUTTON);
    p.add(new JLabel("모델"));
    p.add(modelBox);
    p.add(engineOn);
    p.add(engineOff);
    p.add(bar());
    p.add(sourceButton);
    p.add(withSource);
    p.add(rulesButton);
    p.add(deep);
    p.add(bar());
    p.add(themeBox);
    sourceButton.addActionListener(e -> chooseSource());
    rulesButton.addActionListener(e -> openRules());
    themeBox.addActionListener(e -> switchTheme(themeBox.getSelectedIndex() == 0));
    engineOn.addActionListener(e -> startEngine(null));
    engineOff.addActionListener(e -> worker.submit(() -> {
      try {
        AiEngine.stop();
        setStatus("엔진을 껐습니다.");
      }
      catch (IOException ex) {
        setStatus("엔진을 끄지 못했습니다: " + ex.getMessage());
      }
    }));
    return p;
  }

  // ---------- 모양 ----------

  private static String savedTheme() {
    try {
      Path f = AiEngine.stateDir().resolve(THEME_FILE);
      return Files.exists(f) ? Files.readString(f, StandardCharsets.UTF_8).strip() : THEME_DARK;
    }
    catch (IOException e) {
      return THEME_DARK;
    }
  }

  /** 어두운 · 밝은 모양을 깔고, 둘 다에 같은 둥글기 · 분할선 · 스크롤 막대를 준다. 창을 만들기 전 · 바꿀 때 부른다. */
  private static void applyTheme(boolean useDark) {
    try {
      UIManager.setLookAndFeel(useDark ? DARK_LAF : LIGHT_LAF);
      dark = useDark;
    }
    catch (ReflectiveOperationException | UnsupportedLookAndFeelException e) {
      dark = false;
      try {
        UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
      }
      catch (ReflectiveOperationException | UnsupportedLookAndFeelException ignored) {
        // 기본 모양으로 그린다.
      }
    }
    UIManager.put("SplitPaneDivider.style", "plain");
    UIManager.put("SplitPane.dividerSize", SPLIT_GAP);
    UIManager.put("Component.arc", ARC);
    UIManager.put("Button.arc", ARC);
    UIManager.put("TextComponent.arc", ARC);
    UIManager.put("ScrollBar.showButtons", false);
    UIManager.put("TabbedPane.showTabSeparators", false);
    UIManager.put("Tree.showDefaultIcons", false);
    UIManager.put("OptionPane.okButtonText", "확인");
    UIManager.put("OptionPane.cancelButtonText", "취소");
    UIManager.put("OptionPane.yesButtonText", "예");
    UIManager.put("OptionPane.noButtonText", "아니요");
  }

  private void switchTheme(boolean useDark) {
    if (useDark == dark) return;
    applyTheme(useDark);
    for (Window w : Window.getWindows()) SwingUtilities.updateComponentTreeUI(w);
    try {
      Files.createDirectories(AiEngine.stateDir());
      Files.writeString(AiEngine.stateDir().resolve(THEME_FILE), useDark ? THEME_DARK : THEME_LIGHT, StandardCharsets.UTF_8);
    }
    catch (IOException e) {
      setStatus("모양을 기록하지 못했습니다(이번에만 씁니다): " + e.getMessage());
    }
  }

  private static Color me() { return dark ? ME_DARK : ME_LIGHT; }

  private static Color ai() { return dark ? AI_DARK : AI_LIGHT; }

  private static Color dim() { return orGray(UIManager.getColor("Label.disabledForeground")); }

  private static Color orGray(Color c) { return c == null ? Color.GRAY : c; }

  private static String hex(Color c) { return String.format("#%06x", c.getRGB() & 0xFFFFFF); }

  /** SQL 칸 글꼴: MONO_FONTS 중 이 PC 에 있는 첫 것, 없으면 기본 고정폭. 크기는 화면 글꼴 크기 + 1. */
  private static Font monoFont() {
    Set<String> have = new HashSet<>(List.of(GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()));
    int size = UIManager.getFont("Label.font").getSize() + 1;
    for (String f : MONO_FONTS) if (have.contains(f)) return new Font(f, Font.PLAIN, size);
    return new Font(Font.MONOSPACED, Font.PLAIN, size);
  }

  private static JSplitPane split(int orientation, Component a, Component b, double share) {
    JSplitPane sp = new JSplitPane(orientation, a, b);
    sp.setResizeWeight(share);
    sp.setBorder(null);
    sp.setContinuousLayout(true);
    return sp;
  }

  /** 위 단추 줄의 세로 가름선(단추 높이). */
  private JComponent bar() {
    JSeparator sep = new JSeparator(SwingConstants.VERTICAL);
    sep.setPreferredSize(new Dimension(1, modelBox.getPreferredSize().height));
    return sep;
  }

  private static void primary(JButton b) {
    b.putClientProperty("FlatLaf.style", PRIMARY_STYLE);
  }

  /** 한 줄 선(위 또는 아래). 모양을 바꿔도 따라가게 그릴 때마다 색을 읽는다. */
  private static final class Line extends AbstractBorder {
    private final boolean top;

    Line(boolean top) { this.top = top; }

    @Override public void paintBorder(Component c, Graphics g, int x, int y, int w, int h) {
      g.setColor(orGray(UIManager.getColor("Component.borderColor")));
      g.fillRect(x, top ? y : y + h - 1, w, 1);
    }

    @Override public Insets getBorderInsets(Component c, Insets in) {
      in.set(top ? 1 : 0, 0, top ? 0 : 1, 0);
      return in;
    }
  }

  private void loadModels() {
    try {
      List<Path> models = AiEngine.models(home);
      for (Path m : models) modelBox.addItem(m);
      if (models.isEmpty()) setStatus("models 폴더에 모델(.gguf)이 없습니다. 모델 조각 zip 을 풀어 넣으세요.");
    }
    catch (IOException e) {
      setStatus("models 폴더를 읽지 못했습니다: " + e.getMessage());
    }
    modelBox.setRenderer(new DefaultListCellRenderer() {
      @Override public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean s, boolean f) {
        return super.getListCellRendererComponent(l, v instanceof Path p ? p.getFileName().toString() : v, i, s, f);
      }
    });
  }

  /** 엔진을 켜고(이미 켜져 있으면 그대로) then 을 일꾼 스레드에서 이어 한다. */
  private void startEngine(Runnable then) {
    Path model = (Path)modelBox.getSelectedItem();
    if (model == null) {
      setStatus("모델을 먼저 고르세요(models 폴더에 .gguf).");
      finishAsk();
      return;
    }
    worker.submit(() -> {
      try {
        if (AiEngine.running().filter(r -> r.model().equals(model.getFileName().toString())).isEmpty()) {
          String warn = AiEngine.memoryWarning(model);
          if (warn != null && !confirm(warn + "\n\n그래도 켤까요?")) {
            finishAsk();
            return;
          }
        }
        AiEngine.Running r = AiEngine.start(home, model, this::setStatus);
        setStatus("엔진: " + r.model() + " · " + AiEngine.label(r.variant()));
        if (then != null) then.run();
      }
      catch (IOException ex) {
        setStatus("엔진을 켜지 못했습니다.");
        showError(ex.getMessage());
        finishAsk();
      }
      catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
        finishAsk();
      }
    });
  }

  /** 묻기를 끝낸 뒤(실패 · 취소 포함) 보내기 단추를 되살린다. */
  private void finishAsk() {
    SwingUtilities.invokeLater(() -> {
      send.setEnabled(true);
      stopButton.setEnabled(false);
    });
  }

  // ---------- 소스 · 규칙 ----------

  private void loadSource() {
    Path file = AiEngine.stateDir().resolve(SOURCE_FILE);
    try {
      if (!Files.exists(file)) return;
      Path dir = Path.of(Files.readString(file, StandardCharsets.UTF_8).strip());
      if (Files.isDirectory(dir)) useSource(dir);
    }
    catch (IOException | java.nio.file.InvalidPathException e) {
      setStatus("소스 폴더 기록을 읽지 못했습니다: " + e.getMessage());
    }
  }

  private void chooseSource() {
    JFileChooser fc = new JFileChooser(source == null ? null : source.roots().get(0).toFile());
    fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
    fc.setDialogTitle("소스 폴더 고르기 (리포지토리들이 든 폴더)");
    if (fc.showOpenDialog(frame) != JFileChooser.APPROVE_OPTION) return;
    Path dir = fc.getSelectedFile().toPath();
    try {
      Files.createDirectories(AiEngine.stateDir());
      Files.writeString(AiEngine.stateDir().resolve(SOURCE_FILE), dir.toString(), StandardCharsets.UTF_8);
    }
    catch (IOException e) {
      setStatus("소스 폴더를 기록하지 못했습니다(이번에만 씁니다): " + e.getMessage());
    }
    useSource(dir);
  }

  private void useSource(Path dir) {
    source = new AiSource(List.of(dir));
    sourceButton.setText("소스: " + dir.getFileName());
    sourceButton.setToolTipText(dir.toString());
  }

  /** 프로젝트 규칙 파일을 찾는 폴더: 고른 소스 폴더(「소스 찾아 보내기」를 꺼도). 고르지 않았으면 null. */
  private Path rulesRoot() {
    AiSource s = source;
    return s == null ? null : s.roots().get(0);
  }

  /** 일꾼 스레드에서: 색인을 (오래됐으면) 다시 훑고 질문으로 찾은 조각. 찾은 파일을 대화에 적는다. 실패하면 빈 글. */
  private String sources(AiSource src, String question) {
    try {
      boolean first = !src.built();
      if (first) setStatus("소스 인덱스를 처음 만드는 중… (처음 한 번만 오래 걸립니다)");
      AiSource.Stats st = src.refreshIfOlder(SOURCE_REFRESH_MILLIS, stop::get, this::setStatus);
      if (first && src.built()) setStatus("소스 인덱스를 만들었습니다: 파일 " + st.files() + "개" + (st.skipped() > 0 ? " (한도를 넘어 " + st.skipped() + "개는 뺌)" : ""));
      List<AiSource.Hit> hits = src.search(question, SOURCE_LIMIT);
      if (hits.isEmpty()) return "";
      List<String> names = new ArrayList<>();
      for (AiSource.Hit h : hits) names.add(h.path() + " (" + h.fromLine() + "~" + h.toLine() + ")");
      append("(찾아 보낸 소스: " + String.join(", ", names) + ")\n", SOURCE_NOTE);
      return AiSource.format(hits);
    }
    catch (IOException e) {
      setStatus("소스를 찾지 못했습니다: " + e.getMessage());
      return "";
    }
  }

  /** 공통 · 소스 폴더의 규칙 파일 중 골라, 없으면 틀을 만들어 연다(.md 에 연결된 프로그램이 없으면 메모장). */
  private void openRules() {
    JPopupMenu menu = new JPopupMenu();
    List<Path> files = new ArrayList<>(List.of(AiRules.common()));
    if (source != null) files.add(AiRules.project(source.roots().get(0)));
    for (Path f : files) {
      JMenuItem item = new JMenuItem((f.equals(AiRules.common()) ? "공통 규칙 (" : "이 소스 폴더 규칙 (") + f + ")");
      item.addActionListener(e -> {
        try {
          Path file = AiRules.ensure(f);
          try {
            Desktop.getDesktop().open(file.toFile());
          }
          catch (IOException | UnsupportedOperationException ex) {
            new ProcessBuilder(NOTEPAD, file.toString()).start();
          }
        }
        catch (IOException ex) {
          showError("규칙 파일을 열지 못했습니다: " + ex.getMessage());
        }
      });
      menu.add(item);
    }
    menu.show(rulesButton, 0, rulesButton.getHeight());
  }

  // ---------- DB ----------

  private JComponent dbPanel() {
    JPanel p = new JPanel(new BorderLayout(0, GAP));
    JPanel head = new JPanel(new GridBagLayout());
    GridBagConstraints g = new GridBagConstraints();
    g.gridx = 0;
    g.gridy = 0;
    g.weightx = 1;
    g.fill = GridBagConstraints.HORIZONTAL;
    g.insets = new Insets(0, 0, GAP, GAP);
    head.add(connBox, g);
    g.gridx = 1;
    g.weightx = 0;
    g.insets = new Insets(0, 0, GAP, 0);
    head.add(connectButton, g);
    JPanel tools = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
    JButton add = new JButton("추가");
    JButton edit = new JButton("수정");
    JButton remove = new JButton("삭제");
    for (JButton b : List.of(add, edit, remove)) {
      b.putClientProperty("JButton.buttonType", TOOL_BUTTON);
      tools.add(b);
    }
    g.gridx = 0;
    g.gridy = 1;
    g.gridwidth = 2;
    head.add(tools, g);
    g.gridy = 2;
    connState.putClientProperty("FlatLaf.styleClass", "small");
    connState.setForeground(dim());
    head.add(connState, g);
    g.gridy = 3;
    tableFilter.putClientProperty("JTextField.placeholderText", "테이블 · 주석 찾기");
    tableFilter.putClientProperty("JTextField.showClearButton", true);
    head.add(tableFilter, g);
    p.add(head, BorderLayout.NORTH);
    primary(connectButton);
    connBox.setRenderer(new DefaultListCellRenderer() {
      @Override public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean s, boolean f) {
        Object shown = v instanceof DbConfig c ? c.name + "  ·  " + c.kind.label + " " + c.host : v;
        return super.getListCellRendererComponent(l, shown, i, s, f);
      }
    });
    tree.setRootVisible(false);
    tree.setShowsRootHandles(true);
    tree.setCellRenderer(new TreeRenderer());
    p.add(new JScrollPane(tree), BorderLayout.CENTER);
    picked.putClientProperty("FlatLaf.styleClass", "small");
    p.add(picked, BorderLayout.SOUTH);
    JButton connect = connectButton;
    connect.addActionListener(e -> connect());
    add.addActionListener(e -> editConnection(null));
    edit.addActionListener(e -> {
      if (connBox.getSelectedItem() instanceof DbConfig c) editConnection(c);
    });
    remove.addActionListener(e -> {
      if (connBox.getSelectedItem() instanceof DbConfig c && confirm("「" + c.name + "」 접속을 지울까요?")) {
        configs.remove(c);
        saveConnections();
      }
    });
    tableFilter.getDocument().addDocumentListener(onChange(this::fillTree));
    tree.addTreeSelectionListener(e -> updatePicked());
    tree.addTreeWillExpandListener(new javax.swing.event.TreeWillExpandListener() {
      @Override public void treeWillExpand(javax.swing.event.TreeExpansionEvent e) {
        if (e.getPath().getLastPathComponent() instanceof DefaultMutableTreeNode n && n.getUserObject() instanceof Meta.Table t) loadColumns(n, t);
      }
      @Override public void treeWillCollapse(javax.swing.event.TreeExpansionEvent e) {}
    });
    return p;
  }

  private void loadConnections() {
    try {
      configs = Connections.load();
    }
    catch (IOException e) {
      setStatus("접속 목록을 읽지 못했습니다: " + e.getMessage());
    }
    connBox.removeAllItems();
    for (DbConfig c : configs) connBox.addItem(c);
  }

  private void saveConnections() {
    try {
      Connections.save(configs);
    }
    catch (IOException e) {
      showError("접속 목록을 저장하지 못했습니다: " + e.getMessage());
    }
    loadConnections();
  }

  private void editConnection(DbConfig existing) {
    DbConfig c = existing == null ? new DbConfig() : existing;
    JTextField name = new JTextField(c.name);
    JComboBox<DbKind> kind = new JComboBox<>(DbKind.values());
    kind.setSelectedItem(c.kind);
    JTextField host = new JTextField(c.host);
    JTextField port = new JTextField(String.valueOf(c.port));
    JTextField service = new JTextField(c.service);
    JCheckBox sid = new JCheckBox("Oracle SID 로 접속", c.sid);
    JTextField user = new JTextField(c.user);
    JTextField schema = new JTextField(c.schema);
    sid.setVisible(c.kind == DbKind.ORACLE);
    kind.addActionListener(e -> {
      if (kind.getSelectedItem() instanceof DbKind k) {
        port.setText(String.valueOf(k.defaultPort));
        sid.setVisible(k == DbKind.ORACLE);
      }
    });
    focusWhenShown(name);
    JPanel form = new JPanel(new GridBagLayout());
    GridBagConstraints l = new GridBagConstraints();
    l.anchor = GridBagConstraints.WEST;
    l.insets = new Insets(4, 0, 4, 12);
    GridBagConstraints f = new GridBagConstraints();
    f.fill = GridBagConstraints.HORIZONTAL;
    f.weightx = 1;
    f.gridwidth = GridBagConstraints.REMAINDER;
    f.insets = new Insets(4, 0, 4, 0);
    String[] labels = {"이름", "DB 종류", "서버", "포트", "서비스 이름 · DB 이름", "", "사용자", "스키마(비우면 기본)"};
    JComponent[] fields = {name, kind, host, port, service, sid, user, schema};
    for (int k = 0; k < labels.length; k++) {
      form.add(new JLabel(labels[k]), l);
      form.add(fields[k], f);
    }
    form.setPreferredSize(new Dimension(frame.getWidth() / 3, form.getPreferredSize().height));
    if (JOptionPane.showConfirmDialog(frame, form, existing == null ? "접속 추가" : "접속 수정", JOptionPane.OK_CANCEL_OPTION,
                                      JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
    int portNo;
    try {
      portNo = Integer.parseInt(port.getText().trim());
    }
    catch (NumberFormatException e) {
      showError("포트는 숫자로 적어 주세요.");
      return;
    }
    if (name.getText().isBlank() || host.getText().isBlank() || service.getText().isBlank() || user.getText().isBlank()) {
      showError("이름 · 서버 · 서비스 이름 · 사용자는 꼭 적어 주세요.");
      return;
    }
    c.name = name.getText().strip();
    c.kind = (DbKind)kind.getSelectedItem();
    c.host = host.getText().strip();
    c.port = portNo;
    c.service = service.getText().strip();
    c.sid = sid.isSelected();
    c.user = user.getText().strip();
    c.schema = schema.getText().strip();
    if (existing == null) configs.add(c);
    saveConnections();
    connBox.setSelectedItem(c);
  }

  private void connect() {
    if (!(connBox.getSelectedItem() instanceof DbConfig c)) {
      setStatus("접속을 먼저 추가하세요.");
      return;
    }
    JPasswordField pw = new JPasswordField();
    pw.putClientProperty("JTextField.placeholderText", "비밀번호 (저장하지 않음)");
    JPanel form = new JPanel(new BorderLayout(0, GAP * 2));
    JLabel where = new JLabel(c.kind.label + " · " + c.host + ":" + c.port + "/" + c.service + " · " + c.user);
    where.setForeground(dim());
    form.add(where, BorderLayout.NORTH);
    form.add(pw, BorderLayout.CENTER);
    form.setPreferredSize(new Dimension(frame.getWidth() / 4, form.getPreferredSize().height));
    focusWhenShown(pw);
    if (JOptionPane.showConfirmDialog(frame, form, c.name + " 에 접속", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE)
        != JOptionPane.OK_OPTION) return;
    String password = new String(pw.getPassword());
    setStatus(c.name + " 에 접속하는 중…");
    db.submit(() -> {
      try {
        closeConnection();
        conn = Connections.open(home, c, password);
        current = c;
        columns.clear();
        List<Meta.Table> tables = new ArrayList<>(Meta.tables(conn, c, Meta.schemaOf(c), Meta.tableAndViewTypes(c)));
        tables.sort((a, b) -> a.name().compareToIgnoreCase(b.name()));
        allTables = tables;
        SwingUtilities.invokeLater(() -> {
          fillTree();
          filterExamples();
        });
        setStatus(c.name + " 접속(조회 전용) · 테이블 " + tables.size() + "개");
        SwingUtilities.invokeLater(() -> {
          connState.setText("접속됨 · " + c.name + " · 조회 전용 · 테이블 " + tables.size() + "개");
          connState.setForeground(ai());
        });
      }
      catch (SQLException e) {
        setStatus("접속하지 못했습니다.");
        SwingUtilities.invokeLater(() -> {
          connState.setText("접속 안 됨");
          connState.setForeground(dim());
        });
        showError(c.name + " 접속 실패: " + e.getMessage());
      }
    });
  }

  /** 대화상자가 뜨면 이 칸에 글자를 바로 칠 수 있게. */
  private static void focusWhenShown(JComponent field) {
    field.addAncestorListener(new javax.swing.event.AncestorListener() {
      @Override public void ancestorAdded(javax.swing.event.AncestorEvent e) {
        SwingUtilities.invokeLater(field::requestFocusInWindow);
        field.removeAncestorListener(this);
      }
      @Override public void ancestorRemoved(javax.swing.event.AncestorEvent e) {}
      @Override public void ancestorMoved(javax.swing.event.AncestorEvent e) {}
    });
  }

  private void fillTree() {
    String q = tableFilter.getText().strip().toUpperCase(Locale.ROOT);
    treeRoot.removeAllChildren();
    for (Meta.Table t : allTables) {
      if (!q.isEmpty() && !t.name().toUpperCase(Locale.ROOT).contains(q) && !t.comment().toUpperCase(Locale.ROOT).contains(q)) continue;
      DefaultMutableTreeNode n = new DefaultMutableTreeNode(t) {
        @Override public String toString() { return t.comment().isBlank() ? t.name() : t.name() + "  " + t.comment(); }
      };
      n.add(new DefaultMutableTreeNode("읽는 중…"));
      treeRoot.add(n);
    }
    ((DefaultTreeModel)tree.getModel()).reload();
    updatePicked();
  }

  private void loadColumns(DefaultMutableTreeNode node, Meta.Table t) {
    if (columns.containsKey(t.name())) return;
    DbConfig c = current;
    db.submit(() -> {
      try {
        List<Meta.Column> cols = Meta.columns(conn, c, Meta.schemaOf(c), t.name());
        columns.put(t.name(), cols);
        SwingUtilities.invokeLater(() -> {
          node.removeAllChildren();
          for (Meta.Column col : cols) node.add(new DefaultMutableTreeNode(col));
          ((DefaultTreeModel)tree.getModel()).nodeStructureChanged(node);
        });
      }
      catch (SQLException e) {
        setStatus(t.name() + " 칼럼을 읽지 못했습니다: " + e.getMessage());
      }
    });
  }

  /** 나무 한 줄: 테이블은 이름 + 흐린 주석, 칼럼은 이름 + 흐린 형식 · 주석, 키는 색으로. 아이콘 없음. */
  private static final class TreeRenderer extends DefaultTreeCellRenderer {
    @Override public Component getTreeCellRendererComponent(JTree t, Object value, boolean sel, boolean exp, boolean leaf, int row, boolean focus) {
      Object v = value instanceof DefaultMutableTreeNode n ? n.getUserObject() : value;
      String text = String.valueOf(v);
      String gray = hex(dim());
      if (v instanceof Meta.Table tb) {
        text = "<html>" + esc(tb.name()) + (tb.comment().isBlank() ? "" : "&nbsp;&nbsp;<font color='" + gray + "'>" + esc(tb.comment()) + "</font>") + "</html>";
      }
      else if (v instanceof Meta.Column c) {
        text = "<html>" + (c.pk() ? "<font color='" + hex(me()) + "'>" + esc(c.name()) + " 키</font>" : esc(c.name())) +
               "&nbsp;&nbsp;<font color='" + gray + "'>" + esc(c.type()) + (c.comment().isBlank() ? "" : "&nbsp;&nbsp;" + esc(c.comment())) +
               "</font></html>";
      }
      super.getTreeCellRendererComponent(t, text, sel, exp, leaf, row, focus);
      setIcon(null);
      return this;
    }

  }

  private static String esc(String s) {
    return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
  }

  private List<Meta.Table> pickedTables() {
    List<Meta.Table> out = new ArrayList<>();
    TreePath[] paths = tree.getSelectionPaths();
    if (paths == null) return out;
    for (TreePath p : paths) {
      for (Object o : p.getPath()) {
        if (o instanceof DefaultMutableTreeNode n && n.getUserObject() instanceof Meta.Table t && !out.contains(t)) out.add(t);
      }
    }
    return out;
  }

  private void updatePicked() {
    int n = pickedTables().size();
    picked.setText(n == 0 ? "테이블을 고르면 AI 에 같이 보냅니다(Ctrl 로 여러 개)" : "고른 테이블 " + n + "개를 AI 에 같이 보냅니다");
  }

  /** 고른 테이블의 칼럼까지 읽어 AI 설명용으로. db 스레드에서 부른다. */
  private List<AiPrompt.Table> describePicked(List<Meta.Table> tables) throws SQLException {
    List<AiPrompt.Table> out = new ArrayList<>();
    for (Meta.Table t : tables) {
      List<Meta.Column> cols = columns.get(t.name());
      if (cols == null) {
        cols = Meta.columns(conn, current, Meta.schemaOf(current), t.name());
        columns.put(t.name(), cols);
      }
      List<AiPrompt.Column> cs = new ArrayList<>();
      for (Meta.Column c : cols) cs.add(new AiPrompt.Column(c.name(), c.type(), c.pk(), c.comment()));
      out.add(new AiPrompt.Table(t.name(), t.comment(), cs));
    }
    return out;
  }

  // ---------- 대화 · 예제 ----------

  private JComponent center() {
    JTabbedPane tabs = new JTabbedPane();
    tabs.addTab("대화", chatPanel());
    tabs.addTab("예제", examplePanel());
    return tabs;
  }

  private JComponent chatPanel() {
    transcript.setEditable(false);
    transcript.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, true);
    transcript.setFont(UIManager.getFont("Label.font"));
    transcript.setMargin(new Insets(8, 10, 8, 10));
    input.setFont(UIManager.getFont("Label.font"));
    input.setMargin(new Insets(6, 8, 6, 8));
    primary(send);
    input.setLineWrap(true);
    input.setWrapStyleWord(true);
    JPanel bottom = new JPanel(new BorderLayout(0, 4));
    bottom.add(new JScrollPane(input), BorderLayout.CENTER);
    JPanel buttons = new JPanel(new GridLayout(0, 1, 0, 4));
    JPanel askRow = new JPanel(new WrapFlow(FlowLayout.LEFT, 6, 4));
    JPanel makeRow = new JPanel(new WrapFlow(FlowLayout.LEFT, 6, 4));
    buttons.add(askRow);
    buttons.add(makeRow);
    JButton fresh = new JButton("새 대화 (지우기)");
    JButton toSql = new JButton("SQL 영역으로");
    JButton dto = new JButton("DTO 만들기");
    JButton mapper = new JButton("매퍼 XML 만들기");
    JButton picture = new JButton("그림 넣기");
    for (JButton b : List.of(toSql, dto, mapper)) b.putClientProperty("JButton.buttonType", TOOL_BUTTON);
    picture.setToolTipText("스크린샷 · 그림 파일을 질문과 같이 보냅니다. 입력 필드에서 Ctrl+V 로 붙여 넣어도 됩니다.");
    askRow.add(send);
    askRow.add(stopButton);
    askRow.add(fresh);
    askRow.add(picture);
    askRow.add(imageInfo);
    makeRow.add(toSql);
    makeRow.add(dto);
    makeRow.add(mapper);
    bottom.add(buttons, BorderLayout.SOUTH);
    picture.addActionListener(e -> pickImage());
    input.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_V, KeyEvent.CTRL_DOWN_MASK), "paste-image");
    input.getActionMap().put("paste-image", new AbstractAction() {
      @Override public void actionPerformed(java.awt.event.ActionEvent e) {
        try {
          String img = AiImages.fromClipboard();
          if (img == null) input.paste();
          else addImage(img);
        }
        catch (IOException ex) {
          showError("그림을 붙이지 못했습니다: " + ex.getMessage());
        }
      }
    });
    stopButton.setEnabled(false);
    send.addActionListener(e -> ask(input.getText()));
    stopButton.addActionListener(e -> stop.set(true));
    fresh.addActionListener(e -> {
      history.clear();
      images.clear();
      updateImageInfo();
      transcript.setText("");
      lastAnswer = "";
      rulesNotices = List.of();
    });
    toSql.addActionListener(e -> {
      String code = AiPrompt.lastCode(lastAnswer);
      if (code == null) setStatus("마지막 답에 코드 블록이 없습니다.");
      else sql.setText(code);
    });
    dto.addActionListener(e -> ask("고른 테이블로 자바 DTO 클래스를 만들어 줘. 필드는 카멜 표기, 칼럼 주석은 필드 주석으로."));
    mapper.addActionListener(e -> ask("고른 테이블로 MyBatis 매퍼 XML 의 조회 문장(select)과 resultMap 을 만들어 줘."));
    input.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, KeyEvent.CTRL_DOWN_MASK), "send");
    input.getActionMap().put("send", new AbstractAction() {
      @Override public void actionPerformed(java.awt.event.ActionEvent e) { ask(input.getText()); }
    });
    return split(JSplitPane.VERTICAL_SPLIT, new JScrollPane(transcript), bottom, 0.8);
  }

  private void pickImage() {
    JFileChooser fc = new JFileChooser();
    fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("그림 (png, jpg, gif, bmp)", "png", "jpg", "jpeg", "gif", "bmp"));
    if (fc.showOpenDialog(frame) != JFileChooser.APPROVE_OPTION) return;
    try {
      addImage(AiImages.fromFile(fc.getSelectedFile().toPath()));
    }
    catch (IOException e) {
      showError("그림을 읽지 못했습니다: " + e.getMessage());
    }
  }

  private void addImage(String dataUrl) {
    images.add(dataUrl);
    updateImageInfo();
  }

  private void updateImageInfo() {
    imageInfo.setText(images.isEmpty() ? "" : "그림 " + images.size() + "장 붙임");
  }

  private void ask(String text) {
    String question = text.strip();
    if (question.isEmpty() || !send.isEnabled()) return;
    input.setText("");
    List<String> pics = List.copyOf(images);
    images.clear();
    updateImageInfo();
    List<Meta.Table> tables = pickedTables();
    DbKind kind = current == null ? DbKind.ORACLE : current.kind;
    boolean thinking = deep.isSelected();
    AiSource src = withSource.isSelected() ? source : null;
    if (withSource.isSelected() && source == null) setStatus("「소스 폴더…」로 리포지토리들이 든 폴더를 고르면 질문과 관련 있는 소스를 찾아 같이 보냅니다.");
    send.setEnabled(false);
    stopButton.setEnabled(true);
    stop.set(false);
    List<AiChat.Message> before = List.copyOf(history.subList(Math.max(0, history.size() - HISTORY), history.size()));
    append("\n", null);
    append("나", me());
    append(": " + question + (pics.isEmpty() ? "" : " (그림 " + pics.size() + "장)") + "\n");
    db.submit(() -> {
      String schema;
      try {
        schema = conn == null ? "" : AiPrompt.schema(describePicked(tables));
      }
      catch (SQLException e) {
        schema = "";
        setStatus("테이블 칼럼을 읽지 못해 테이블 설명 없이 묻습니다: " + e.getMessage());
      }
      String full = AiPrompt.question(question, schema, AiPrompt.similar(question, Examples.ALL, AiPrompt.EXAMPLE_COUNT), kind);
      startEngine(() -> chat(question, full, pics, before, kind, thinking, src));
    });
  }

  /** 일꾼 스레드에서(before: 화면 스레드에서 떠 둔 앞 대화): 엔진에 묻고 답을 대화 칸에 조각마다 붙인다. */
  private void chat(String question, String full, List<String> pics, List<AiChat.Message> before, DbKind kind, boolean thinking, AiSource src) {
    try {
      AiEngine.Running engine = AiEngine.running().orElseThrow(() -> new IOException("엔진이 꺼져 있습니다."));
      int port = engine.port();
      if (!pics.isEmpty() && AiEngine.visionFile(home.resolve(AiEngine.MODELS).resolve(engine.model())) == null) {
        throw new IOException("이 모델에는 그림 읽기 보조 파일(mmproj-…gguf)이 없어 그림을 볼 수 없습니다. models 폴더에 넣고 엔진을 다시 켜세요.");
      }
      String found = src == null ? "" : sources(src, question);
      List<AiChat.Message> msgs = new ArrayList<>();
      AiRules.Loaded rules = AiRules.load(rulesRoot());
      if (!rules.notices().equals(rulesNotices)) {
        for (String n : rules.notices()) append("(" + n + ")\n", SOURCE_NOTE);
      }
      rulesNotices = rules.notices();
      msgs.add(AiChat.Message.system(AiPrompt.withRules(AiPrompt.system(kind), rules.text())));
      msgs.addAll(before);
      msgs.add(AiChat.Message.user(found + full, pics));
      append("AI", ai());
      append(": ");
      boolean[] thinkingShown = {false};
      String answer = AiChat.send(port, msgs, thinking, stop, piece -> {
        if (piece.thinking()) {
          if (!thinkingShown[0]) append("(생각 중…) ");
          thinkingShown[0] = true;
          return;
        }
        append(piece.text());
      });
      append("\n");
      SwingUtilities.invokeLater(() -> {
        history.add(AiChat.Message.user(question));
        history.add(AiChat.Message.assistant(answer));
      });
      lastAnswer = answer;
      if (stop.get()) append("(멈춤)\n");
    }
    catch (IOException e) {
      append("\n(실패) " + e.getMessage() + "\n");
    }
    catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
    catch (RuntimeException e) {
      append("\n(엔진 답을 읽지 못했습니다) " + e.getMessage() + "\n");
    }
    finally {
      finishAsk();
    }
  }

  private JComponent examplePanel() {
    JPanel p = new JPanel(new BorderLayout(0, 4));
    exampleFilter.putClientProperty("JTextField.placeholderText", "예제 찾기 (단어)");
    exampleFilter.putClientProperty("JTextField.showClearButton", true);
    p.add(exampleFilter, BorderLayout.NORTH);
    exampleText.setEditable(false);
    exampleText.setMargin(new Insets(6, 8, 6, 8));
    exampleText.setFont(monoFont());
    exampleList.setCellRenderer(new DefaultListCellRenderer() {
      @Override public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean s, boolean f) {
        Object shown = v instanceof Examples.Example e
                       ? "<html>" + esc(e.title()) + "&nbsp;&nbsp;<font color='" + hex(dim()) + "'>" + esc(e.group()) + "</font></html>" : v;
        return super.getListCellRendererComponent(l, shown, i, s, f);
      }
    });
    p.add(split(JSplitPane.VERTICAL_SPLIT, new JScrollPane(exampleList), new JScrollPane(exampleText), 0.4), BorderLayout.CENTER);
    JPanel buttons = new JPanel(new WrapFlow(FlowLayout.LEFT, 6, GAP));
    JButton map = new JButton("내 테이블로 맞추기");
    primary(map);
    map.setToolTipText("고른 테이블에 맞게 AI 가 이름 매핑을 고르고, 바꿔 끼우기는 프로그램이 정확히 합니다.");
    JButton copy = new JButton("그대로 SQL 영역으로");
    buttons.add(map);
    buttons.add(copy);
    p.add(buttons, BorderLayout.SOUTH);
    exampleFilter.getDocument().addDocumentListener(onChange(this::filterExamples));
    exampleList.addListSelectionListener(e -> {
      Examples.Example ex = exampleList.getSelectedValue();
      exampleText.setText(ex == null ? "" : ex.description() + "\n\n" + ex.sql(kind()));
      exampleText.setCaretPosition(0);
    });
    copy.addActionListener(e -> {
      Examples.Example ex = exampleList.getSelectedValue();
      if (ex != null) sql.setText(ex.sql(kind()));
    });
    map.addActionListener(e -> mapExample());
    return p;
  }

  private DbKind kind() {
    return current == null ? DbKind.ORACLE : current.kind;
  }

  private void filterExamples() {
    String q = exampleFilter.getText().strip().toLowerCase(Locale.ROOT);
    exampleModel.clear();
    for (Examples.Example e : Examples.ALL) {
      if (q.isEmpty() || (e.group() + " " + e.title() + " " + e.description()).toLowerCase(Locale.ROOT).contains(q)) exampleModel.addElement(e);
    }
  }

  private void mapExample() {
    Examples.Example ex = exampleList.getSelectedValue();
    List<Meta.Table> tables = pickedTables();
    if (ex == null || tables.isEmpty() || conn == null) {
      setStatus("예제 하나와 왼쪽 테이블(하나 이상)을 고르세요.");
      return;
    }
    DbKind kind = kind();
    String exSql = ex.sql(kind);
    List<String> names = AiPrompt.names(exSql);
    setStatus("AI 가 이름 매핑을 고르는 중…");
    db.submit(() -> {
      List<AiPrompt.Table> described;
      try {
        described = describePicked(tables);
      }
      catch (SQLException e) {
        showError("테이블 칼럼을 읽지 못했습니다: " + e.getMessage());
        return;
      }
      Set<String> known = new HashSet<>();
      for (AiPrompt.Table t : described) {
        known.add(t.name());
        for (AiPrompt.Column c : t.columns()) known.add(c.name());
      }
      String question = AiPrompt.mapQuestion(ex.title(), exSql, names, AiPrompt.schema(described));
      startEngine(() -> {
        try {
          int port = AiEngine.running().orElseThrow(() -> new IOException("엔진이 꺼져 있습니다.")).port();
          String answer = AiChat.send(port, List.of(AiChat.Message.system(AiPrompt.system(kind)), AiChat.Message.user(question)), false,
                                      new AtomicBoolean(), piece -> {});
          AiPrompt.Mapped m = AiPrompt.apply(exSql, AiPrompt.parseMap(answer), known);
          SwingUtilities.invokeLater(() -> sql.setText(m.sql()));
          setStatus("바꾼 이름 " + m.applied().size() + "개" + (m.skipped().isEmpty() ? "" : " · 내 테이블에 없어 안 바꾼 것: " + m.skipped()));
        }
        catch (IOException e) {
          showError("AI 에 묻지 못했습니다: " + e.getMessage());
        }
        catch (InterruptedException e) {
          Thread.currentThread().interrupt();
        }
      });
    });
  }

  // ---------- SQL · 결과 ----------

  private JComponent sqlPanel() {
    sql.setFont(monoFont());
    sql.setMargin(new Insets(6, 8, 6, 8));
    JPanel top = new JPanel(new BorderLayout(0, 4));
    top.add(new JScrollPane(sql), BorderLayout.CENTER);
    JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
    JButton run = new JButton("실행 (Ctrl+Enter)");
    primary(run);
    buttons.add(run);
    buttons.add(resultInfo);
    top.add(buttons, BorderLayout.SOUTH);
    run.addActionListener(e -> runSql());
    sql.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, KeyEvent.CTRL_DOWN_MASK), "run");
    sql.getActionMap().put("run", new AbstractAction() {
      @Override public void actionPerformed(java.awt.event.ActionEvent e) { runSql(); }
    });
    result.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
    return split(JSplitPane.VERTICAL_SPLIT, top, new JScrollPane(result), 0.4);
  }

  private void runSql() {
    String text = SqlGuard.trimStatement(sql.getSelectedText() != null ? sql.getSelectedText() : sql.getText());
    if (text.isBlank()) return;
    if (conn == null) {
      setStatus("DB 에 먼저 접속하세요.");
      return;
    }
    if (SqlGuard.isWrite(text) || SqlGuard.isPlsql(text) || SqlGuard.hasSeveralStatements(text, current.kind)) {
      showError("이 도우미는 조회(SELECT) 한 문장만 실행합니다. 바꾸는 문장은 Moa 의 SQL 콘솔에서 하세요.");
      return;
    }
    resultInfo.setText("실행 중…");
    db.submit(() -> {
      long t0 = System.nanoTime();
      try (Statement st = conn.createStatement()) {
        st.setQueryTimeout(QUERY_TIMEOUT);
        st.setMaxRows(MAX_ROWS + 1);
        try (ResultSet rs = st.executeQuery(text)) {
          ResultSetMetaData md = rs.getMetaData();
          Vector<String> heads = new Vector<>();
          for (int k = 1; k <= md.getColumnCount(); k++) heads.add(md.getColumnLabel(k));
          Vector<Vector<Object>> rows = new Vector<>();
          while (rs.next() && rows.size() < MAX_ROWS) {
            Vector<Object> row = new Vector<>();
            for (int k = 1; k <= md.getColumnCount(); k++) row.add(rs.getString(k));
            rows.add(row);
          }
          boolean more = rows.size() == MAX_ROWS && rs.next();
          long ms = (System.nanoTime() - t0) / 1_000_000;
          SwingUtilities.invokeLater(() -> {
            resultModel.setDataVector(rows, heads);
            resultInfo.setText(rows.size() + "줄" + (more ? "(앞 " + MAX_ROWS + "줄만)" : "") + " · " + ms + "ms");
          });
        }
      }
      catch (SQLException e) {
        SwingUtilities.invokeLater(() -> resultInfo.setText("실패"));
        showError(e.getMessage());
      }
    });
  }

  // ---------- 공통 ----------

  private void append(String text) {
    append(text, null);
  }

  /** who: 「나」 · 「AI」 이름 글자색, 그 밖의 글은 null. */
  private void append(String text, Color who) {
    SwingUtilities.invokeLater(() -> {
      SimpleAttributeSet style = new SimpleAttributeSet();
      if (who != null) StyleConstants.setForeground(style, who);
      javax.swing.text.Document doc = transcript.getDocument();
      try {
        doc.insertString(doc.getLength(), text, style);
      }
      catch (BadLocationException e) {
        throw new IllegalStateException(e);
      }
      transcript.setCaretPosition(doc.getLength());
    });
  }

  private void setStatus(String text) {
    SwingUtilities.invokeLater(() -> status.setText(text));
  }

  private void showError(String text) {
    SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(frame, text, "Moa AI 쿼리 도우미", JOptionPane.ERROR_MESSAGE));
  }

  /** 어느 스레드에서든 예/아니요를 묻는다. */
  private boolean confirm(String text) {
    if (SwingUtilities.isEventDispatchThread()) {
      return JOptionPane.showConfirmDialog(frame, text, "Moa AI 쿼리 도우미", JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION;
    }
    boolean[] yes = {false};
    try {
      SwingUtilities.invokeAndWait(() -> yes[0] = confirm(text));
    }
    catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
    catch (java.lang.reflect.InvocationTargetException e) {
      return false;
    }
    return yes[0];
  }

  private static DocumentListener onChange(Runnable r) {
    return new DocumentListener() {
      @Override public void insertUpdate(DocumentEvent e) { r.run(); }
      @Override public void removeUpdate(DocumentEvent e) { r.run(); }
      @Override public void changedUpdate(DocumentEvent e) { r.run(); }
    };
  }

  private void closeConnection() {
    if (conn == null) return;
    try {
      conn.close();
    }
    catch (SQLException e) {
      // 닫다가 실패해도 새 접속 · 프로그램 끄기를 막지 않는다.
    }
    conn = null;
  }

  /** 끌 때 엔진은 묻고 끈다(Moa 창이 같이 쓰고 있을 수 있다). */
  private void close() {
    boolean running = AiEngine.running().isPresent();
    if (running) {
      int a = JOptionPane.showConfirmDialog(frame, "AI 엔진도 끌까요?\n(Moa 「AI 대화」 창에서 쓰고 있으면 「아니요」)", "Moa AI 쿼리 도우미",
                                            JOptionPane.YES_NO_CANCEL_OPTION);
      if (a == JOptionPane.CANCEL_OPTION || a == JOptionPane.CLOSED_OPTION) return;
      if (a == JOptionPane.YES_OPTION) {
        try {
          AiEngine.stop();
        }
        catch (IOException e) {
          showError("엔진을 끄지 못했습니다: " + e.getMessage());
        }
      }
    }
    stop.set(true);
    db.submit(this::closeConnection);
    db.shutdown();
    worker.shutdownNow();
    frame.dispose();
    System.exit(0);
  }
}
