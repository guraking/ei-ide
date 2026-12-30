package ei.db.ai.ide;

import com.intellij.diff.DiffContentFactory;
import com.intellij.diff.DiffManager;
import com.intellij.diff.requests.SimpleDiffRequest;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonShortcuts;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.command.CommandProcessor;
import com.intellij.openapi.diff.DiffColors;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.editor.EditorSettings;
import com.intellij.openapi.editor.ex.EditorEx;
import com.intellij.openapi.editor.highlighter.EditorHighlighterFactory;
import com.intellij.openapi.editor.markup.HighlighterLayer;
import com.intellij.openapi.fileTypes.FileTypeManager;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.testFramework.LightVirtualFile;
import com.intellij.ui.AnimatedIcon;
import com.intellij.ui.BrowserHyperlinkListener;
import com.intellij.ui.ColorUtil;
import com.intellij.ui.JBColor;
import com.intellij.ui.PopupHandler;
import com.intellij.ui.ScrollPaneFactory;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBTextArea;
import com.intellij.ui.components.panels.NonOpaquePanel;
import com.intellij.util.ui.HTMLEditorKitBuilder;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.NamedColorUtil;
import com.intellij.util.ui.UIUtil;
import ei.db.DbSettings;
import ei.db.EiDbBundle;
import ei.db.ai.AiLines;
import ei.db.ai.AiLinks;
import ei.db.ai.AiMarkdown;
import ei.db.ai.AiSpeed;
import ei.db.ai.AiSql;
import ei.db.ai.app.WrapFlow;
import ei.db.front.AiEdits;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.LineNumberConverter;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import ei.db.front.Hunks;
import ei.db.mybatis.AnswerApply;
import ei.db.mybatis.AnswerMerge;
import ei.db.mybatis.MapperDoc;
import ei.db.mybatis.MapperPart;
import ei.db.mybatis.PlanRun;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.*;
import javax.swing.event.HyperlinkEvent;
import javax.swing.text.DefaultCaret;
import javax.swing.text.JTextComponent;
import javax.swing.text.html.HTMLEditorKit;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.MouseWheelEvent;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * 「AI 대화」 창의 대화 칸: 질문과 답을 한 차례씩 쌓는다. 답은 마크다운을 글과 코드로 나눠, 코드는 에디터로 보인다.
 * 맨 아래를 보고 있을 때만 새 글을 따라 내려간다. 모두 화면 스레드에서 부른다.
 */
final class AiTranscript extends JPanel implements Scrollable, Disposable {
  /** 답 조각을 모아 그리는 간격. */
  private static final int RENDER_MILLIS = 100;
  /** 「복사됨」 을 보이는 동안. */
  private static final int COPIED_MILLIS = 1_500;
  /** 바탕색에 글자색을 섞는 정도: 코드 머리 바탕, 질문 바탕, 테두리. */
  private static final double SHADE = 0.07;
  private static final double QUESTION = 0.10;
  private static final double LINE = 0.18;
  private static final int GAP = 8;
  /** 말풍선이 넓어질 수 있는 대화 폭의 비율. */
  private static final double BUBBLE = 0.85;
  /** 긴 질문은 이만큼만 보이고 접는다: 줄 수 · 글자 수. */
  private static final int QUESTION_LINES = 12;
  private static final int QUESTION_CHARS = 1_000;
  /** 접힌 글의 칸이 복사할 전체 글. */
  private static final Object FULL = new Object();
  private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm");
  private static final int MINUTE = 60;
  private static final String LINE_HEIGHT = "1.35";

  private final Project project;
  private final Putter putter;
  /** 조회 쿼리가 든 코드를 실행한다. 둘째는 누른 버튼. */
  private final BiConsumer<String, JComponent> run;
  private final JScrollPane scroll;
  private final List<Turn> turns = new ArrayList<>();
  private boolean disposed;
  /** 대화가 비었을 때 보이는 것. */
  private final JComponent empty;

  AiTranscript(Project project, Putter putter, BiConsumer<String, JComponent> run, JComponent empty) {
    super(new Stack(2 * GAP));
    this.empty = empty;
    this.project = project;
    this.putter = putter;
    this.run = run;
    setBackground(background());
    setBorder(JBUI.Borders.empty(GAP, 10));
    scroll = ScrollPaneFactory.createScrollPane(this, true);
    scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
    scroll.getViewport().setBackground(background());
    add(empty);
  }

  JComponent component() {
    return scroll;
  }

  /** 새 질문. shown 은 화면에 보일 질문. 보낸 사람은 늘 자기 질문을 보게 맨 아래로 간다. */
  Turn ask(String shown, List<String> pics) {
    Turn t = new Turn(question(shown, LocalTime.now()));
    AiPics row = new AiPics(FlowLayout.RIGHT);
    row.show(pics, null);
    t.add(row, 1);
    t.waiting(EiDbBundle.message("ai.preparing"));
    place(t);
    toBottom();
    return t;
  }

  /** Moa 가 이어서 다시 묻는 답. 질문은 보이지 않는다. */
  Turn again() {
    Turn t = new Turn(null);
    t.waiting(EiDbBundle.message("ai.again.waiting"));
    following(() -> place(t));
    return t;
  }

  /** 질문 없이 알리는 오류(엔진 켜기 실패). */
  void error(String text) {
    Turn t = new Turn(null);
    place(t);
    t.error(text);
  }

  void clear() {
    for (Turn t : turns) t.release();
    turns.clear();
    removeAll();
    add(empty);
    revalidate();
    repaint();
  }

  @Override
  public void dispose() {
    disposed = true;
    clear();
  }

  private void place(Turn t) {
    if (disposed) return;
    if (turns.isEmpty()) remove(empty);
    turns.add(t);
    add(t);
    revalidate();
  }

  /** 안에 든 것의 높이가 바뀌었다. */
  void grown() { following(() -> {}); }

  /** change 전에 맨 아래를 보고 있었으면 change 뒤에도 맨 아래를 보인다. */
  private void following(Runnable change) {
    JScrollBar bar = scroll.getVerticalScrollBar();
    boolean bottom = bar.getValue() + bar.getVisibleAmount() >= bar.getMaximum() - JBUI.scale(2 * GAP);
    change.run();
    revalidate();
    repaint();
    if (bottom) toBottom();
  }

  private void toBottom() {
    scroll.validate();
    JScrollBar bar = scroll.getVerticalScrollBar();
    bar.setValue(bar.getMaximum());
  }

  private static Color background() {
    return JBColor.lazy(JBUI.CurrentTheme.ToolWindow::background);
  }

  static Color mix(double amount) {
    return JBColor.lazy(() -> ColorUtil.mix(JBUI.CurrentTheme.ToolWindow.background(), UIUtil.getLabelForeground(), amount));
  }

  /** 오른쪽 둥근 말풍선. 짧으면 글 폭만큼, 길면 대화 폭의 BUBBLE 까지 넓어진다. */
  private static JComponent question(String text, LocalTime at) {
    String head = head(text);
    boolean folds = head.length() < text.stripTrailing().length();
    JBTextArea area = plain(folds ? head + "…" : text);
    area.putClientProperty(FULL, text);
    area.getAccessibleContext().setAccessibleName(EiDbBundle.message("ai.me"));
    JPanel bubble = new AiChip.Box(new BorderLayout(), mix(QUESTION));
    bubble.setBorder(JBUI.Borders.empty(GAP, 12));
    bubble.add(area, BorderLayout.CENTER);
    JPanel row = new NonOpaquePanel((LayoutManager)null) {
      private Dimension bubbleSize() {
        Insets in = bubble.getInsets();
        int side = in.left + in.right;
        FontMetrics fm = area.getFontMetrics(area.getFont());
        int natural = 0;
        for (String line : area.getText().split("\n")) natural = Math.max(natural, fm.stringWidth(line));
        // 줄 끝 커서 자리까지 있어야 마지막 글자가 다음 줄로 밀리지 않는다.
        int width = Math.min(natural + side + JBUI.scale(2), (int)(getWidth() * BUBBLE));
        area.setSize(Math.max(1, width - side), Short.MAX_VALUE);
        return new Dimension(width, area.getPreferredSize().height + in.top + in.bottom);
      }

      @Override
      public Dimension getPreferredSize() {
        return new Dimension(getWidth(), bubbleSize().height);
      }

      @Override
      public void doLayout() {
        Dimension d = bubbleSize();
        bubble.setBounds(getWidth() - d.width, 0, d.width, d.height);
      }
    };
    row.add(bubble);
    JPanel under = new NonOpaquePanel(new FlowLayout(FlowLayout.RIGHT, JBUI.scale(2), 0));
    if (folds) {
      String all = EiDbBundle.message("ai.question.all", text.lines().count());
      ActionLink[] link = new ActionLink[1];
      link[0] = new ActionLink(all, e -> {
        boolean open = link[0].getText().equals(all);
        area.setText(open ? text : head + "…");
        link[0].setText(open ? EiDbBundle.message("ai.question.fold") : all);
      });
      link[0].setFont(JBFont.small());
      under.add(link[0]);
    }
    under.add(gray(at.format(CLOCK)));
    under.add(copyButton(EiDbBundle.message("ai.copy.question"), () -> text));
    JPanel all = new NonOpaquePanel(new Stack(2));
    all.add(row);
    all.add(under);
    return all;
  }

  /** 접었을 때 보일 앞부분. 짧으면 그대로. */
  private static String head(String text) {
    int at = 0;
    for (int n = 0; n < QUESTION_LINES; n++) {
      at = text.indexOf('\n', at) + 1;
      if (at == 0) {
        at = text.length();
        break;
      }
    }
    return text.substring(0, Math.min(at, QUESTION_CHARS)).stripTrailing();
  }

  private static JBLabel gray(String text) {
    JBLabel l = new JBLabel(text);
    l.setFont(JBFont.small());
    l.setForeground(NamedColorUtil.getInactiveTextColor());
    return l;
  }

  /** 걸린 시간: 1분 32초. */
  static String took(long millis) {
    long s = Math.max(1, Math.round(millis / 1000.0));
    return s < MINUTE ? EiDbBundle.message("ai.took.seconds", s) : EiDbBundle.message("ai.took.minutes", s / MINUTE, s % MINUTE);
  }

  /** 끝난 시각 · 걸린 시간 · 답 쓰는 속도: 15:04 · 1분 32초 · 초당 62토큰 · 보조 모델 적중 71%. 엔진이 알려 주지 않은 것은 뺀다. */
  static String finished(long started, AiSpeed speed) {
    String s = LocalTime.now().format(CLOCK) + " · " + took(System.currentTimeMillis() - started);
    if (speed.perSecond() > 0) s += " · " + EiDbBundle.message("ai.speed", speed.perSecond());
    return speed.hit() < 0 ? s : s + " · " + EiDbBundle.message("ai.draft.hit", speed.hit());
  }

  static String speedTip(AiSpeed speed) { return speed.hit() < 0 ? null : EiDbBundle.message("ai.draft.hit.tip"); }

  /** 고를 수 있고 폭에 맞춰 줄이 바뀌는 글. */
  static JBTextArea plain(String text) {
    JBTextArea area = new JBTextArea(text);
    area.setEditable(false);
    area.setLineWrap(true);
    area.setWrapStyleWord(true);
    area.setOpaque(false);
    area.setFont(JBFont.label());
    area.setBorder(JBUI.Borders.empty());
    keepScroll(area.getCaret());
    copies(area);
    return area;
  }

  /** 끌어서 고른 글을 Ctrl+C 와 오른쪽 클릭으로 복사한다. 고른 것이 없으면 모두. */
  private static void copies(JTextComponent c) {
    DumbAwareAction action = new DumbAwareAction(EiDbBundle.message("ai.copy"), null, AllIcons.Actions.Copy) {
      @Override
      public void actionPerformed(@NotNull AnActionEvent e) {
        String some = c.getSelectedText();
        if ((some == null || some.isEmpty()) && c.getClientProperty(FULL) instanceof String full) {
          AiTranscript.copy(full);
          return;
        }
        if (some == null || some.isEmpty()) c.selectAll();
        c.copy();
      }
    };
    action.registerCustomShortcutSet(CommonShortcuts.getCopy(), c);
    PopupHandler.installPopupMenu(c, new DefaultActionGroup(action), "ei.db.AiChat");
  }

  /** 글을 바꿀 때 커서를 따라 대화 칸이 움직이지 않게. */
  private static void keepScroll(javax.swing.text.Caret caret) {
    if (caret instanceof DefaultCaret c) c.setUpdatePolicy(DefaultCaret.NEVER_UPDATE);
  }

  private static void copy(String text) {
    CopyPasteManager.getInstance().setContents(new StringSelection(text));
  }

  /** 누르면 text 를 복사하고 잠깐 체크 표시로 바뀌는 아이콘. */
  static AiChip copyButton(String tip, Supplier<String> text) {
    AiChip[] button = new AiChip[1];
    Timer back = new Timer(COPIED_MILLIS, e -> {
      button[0].setIcon(AllIcons.Actions.Copy);
      button[0].setToolTipText(tip);
    });
    back.setRepeats(false);
    button[0] = AiChip.button("", AllIcons.Actions.Copy, tip, () -> {
      copy(text.get());
      button[0].setIcon(AllIcons.Actions.Checked);
      button[0].setToolTipText(EiDbBundle.message("ai.copied"));
      back.restart();
    });
    return button[0];
  }

  /** 여러 건을 나눠 물을 때 기다리는 줄 앞에 붙이는 「2/5 · 」. */
  private String part = "";

  void part(String text) { part = text; }

  /** 질문 하나와 그 답. */
  final class Turn extends NonOpaquePanel {
    private final StringBuilder answer = new StringBuilder();
    /** 이어 쓰기 전부터 있던 글의 길이. 여기까지면 아직 기다리는 중이다. */
    private int kept;
    private final JPanel body = new NonOpaquePanel(new Stack(GAP));
    private final List<View> views = new ArrayList<>();
    private final JBLabel wait = new JBLabel("", AnimatedIcon.Default.INSTANCE, SwingConstants.LEFT);
    private final Timer render = new Timer(RENDER_MILLIS, e -> render());
    private final long started = System.currentTimeMillis();
    final AiSpeed speed = new AiSpeed();
    private String waitText = "";
    private final Timer clock = new Timer(1000, e -> tick());
    /** 답의 이름에 링크를 다는 일. 답이 끝나고 정해진다. */
    private @Nullable UnaryOperator<String> linker;
    private Consumer<String> go = to -> {};
    private @Nullable PlanCard card;
    private @Nullable JBTextArea memo;
    private ActionLink memoLink;
    /** 답의 코드 → 고치기 전 글과 넣는 일. */
    private Map<String, Shown> shown = Map.of();

    /** 위에서부터 질문 · 참고한 소스 · 답 · 기다림 표시 · 오류나 복사 아이콘. */
    private Turn(JComponent question) {
      super(new Stack(GAP));
      render.setRepeats(false);
      wait.setForeground(NamedColorUtil.getInactiveTextColor());
      wait.setVisible(false);
      if (question != null) add(question);
      add(body);
      add(wait);
    }

    /** 찾은 내용을 적은 메모. 답을 기다리는 동안 펼쳐 두고 글만 바꾼다. */
    void memo(String title, String text) {
      if (memo == null) {
        JBTextArea area = plain(text);
        memo = area;
        area.setForeground(NamedColorUtil.getInactiveTextColor());
        area.setBorder(JBUI.Borders.emptyLeft(20));
        memoLink = new ActionLink(title);
        memoLink.setIcon(AllIcons.General.ArrowDown);
        memoLink.addActionListener(e -> memoOpen(!area.isVisible()));
        JPanel p = new NonOpaquePanel(new Stack(4));
        JPanel head = new AiChip.Row(0);
        head.add(memoLink);
        p.add(head);
        p.add(area);
        following(() -> add(p, getComponentZOrder(body)));
      }
      else following(() -> {
        memo.setText(text);
        AiTranscript.this.revalidate();
      });
    }

    private void memoOpen(boolean open) {
      memo.setVisible(open);
      memoLink.setIcon(open ? AllIcons.General.ArrowDown : AllIcons.General.ArrowRight);
      AiTranscript.this.revalidate();
    }

    /** 답이 나오기 전까지 보이는 한 줄. */
    void waiting(String text) {
      if (answer.length() > kept) return;
      waitText = text;
      following(() -> {
        tick();
        wait.setVisible(true);
      });
      if (!clock.isRunning()) clock.start();
    }

    private void tick() { wait.setText(part + waitText + " · " + took(System.currentTimeMillis() - started)); }

    private void waited() {
      clock.stop();
      wait.setVisible(false);
    }

    void append(String piece) {
      answer.append(piece);
      if (!render.isRunning()) render.start();
    }

    /** 한 줄로 접어 두고 누르면 lines 가 한 줄에 하나씩 펼쳐진다. 답 위에 차례로 쌓인다. */
    void fold(String title, List<String> lines) { folded(title, lines); }

    private @Nullable JBTextArea moreList;
    private @Nullable ActionLink moreLink;
    private int moreCount;

    /** 찾는 동안 더 읽은 소스. 차례마다 줄이 늘지 않게 한 줄에 모으고 수만 고친다. */
    private final List<String> moreSent = new ArrayList<>();

    void more(List<String> lines) {
      if (lines.isEmpty()) return;
      moreSent.addAll(lines);
      String text = AiLinks.listed(moreSent);
      moreCount = (int)text.lines().filter(l -> !l.isBlank()).count();
      String title = EiDbBundle.message("ai.need.sent.all", moreCount);
      if (moreList == null || moreLink == null) {
        moreList = folded(title, List.of(text));
        return;
      }
      JBTextArea list = moreList;
      ActionLink link = moreLink;
      following(() -> {
        list.setText(text);
        link.setText(title);
        link.setToolTipText(title);
        AiTranscript.this.revalidate();
      });
    }

    private @Nullable JBTextArea folded(String title, List<String> lines) {
      if (lines.isEmpty()) return null;
      JBTextArea list = plain(String.join("\n", lines));
      list.setForeground(NamedColorUtil.getInactiveTextColor());
      list.setBorder(JBUI.Borders.emptyLeft(20));
      list.setVisible(false);
      ActionLink link = new ActionLink(title);
      moreLink = link;
      link.setToolTipText(title);
      link.setIcon(AllIcons.General.ArrowRight);
      link.addActionListener(e -> {
        list.setVisible(!list.isVisible());
        link.setIcon(list.isVisible() ? AllIcons.General.ArrowDown : AllIcons.General.ArrowRight);
        AiTranscript.this.revalidate();
      });
      JPanel p = new NonOpaquePanel(new Stack(4));
      JPanel head = new AiChip.Row(0);
      head.add(link);
      p.add(head);
      p.add(list);
      following(() -> add(p, getComponentZOrder(body)));
      return list;
    }

    /** 지금까지 받은 답을 지우고 다시 기다린다(소스를 더 달라고 한 답 · 계획을 다시 쓰게 할 때). */
    void restart(String text) { restart("", text); }

    /** 받은 답을 keep 으로 바꿔 두고, 이어 쓸 답을 기다린다. */
    void restart(String keep, String text) {
      render.stop();
      answer.setLength(0);
      answer.append(keep);
      kept = keep.length();
      if (keep.isEmpty()) following(() -> cut(0));
      else render();
      waiting(text);
    }

    /** 답을 마무리하기 전에, 완성된 코드들이 고치기 전에 어땠는지 알린다. 글이 그대로면 다시 그리지 않으므로 이미 다 받은 코드에도 버튼 · 바뀐 줄을 단다. */
    void changed(Map<String, Shown> shown) {
      this.shown = shown;
      for (View v : views) if (!v.open()) v.done();
    }

    /** 받은 답을 다듬은 글로 바꾼다. */
    void settle(String text) {
      if (text.contentEquals(answer)) return;
      render.stop();
      answer.setLength(0);
      answer.append(text);
      render();
    }

    /** 답의 글 대신 계획 카드를 보인다. 답을 마친 뒤에 부른다. */
    void card(PlanCard card) {
      this.card = card;
      following(() -> {
        body.setVisible(false);
        add(card, getComponentZOrder(body));
      });
    }

    /** 답 위에 적는 알림(규칙 파일을 못 읽음 · 잘림). */
    void notice(String text) {
      JBTextArea area = plain(text);
      area.setForeground(NamedColorUtil.getInactiveTextColor());
      following(() -> add(area, getComponentZOrder(body)));
    }

    void error(String text) {
      JBTextArea area = plain(text);
      area.setForeground(NamedColorUtil.getErrorForeground());
      following(() -> add(area));
    }

    void note(String text) {
      JBLabel label = new JBLabel(text);
      label.setForeground(NamedColorUtil.getInactiveTextColor());
      following(() -> add(label));
    }

    /** 답 아래에 적는 여러 줄 결과. */
    void said(String text) {
      JBTextArea area = plain(text);
      following(() -> add(area));
    }

    /** 답 아래의 단추. */
    void action(AiChip button) {
      JPanel row = new NonOpaquePanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
      row.add(button);
      following(() -> add(row));
    }

    /** 답이 끝났다(실패 · 멈춤도). 남은 조각을 그리고 기다림 표시를 지운다. 두 번 불러도 된다. */
    void finish() {
      if (!wait.isVisible() && !render.isRunning() && !hasOpenView()) return;
      render.stop();
      waited();
      render();
      for (View v : views) v.done();
      if (memo != null) memoOpen(false);
    }

    /** 답을 다 받았다: 글과 코드가 섞인 답 전체를 복사하는 아이콘을 단다. */
    void copyable() {
      JPanel row = new NonOpaquePanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(2), 0));
      row.add(copyButton(EiDbBundle.message("ai.copy.answer"), answer::toString));
      JBLabel time = gray(finished(started, speed));
      time.setToolTipText(speedTip(speed));
      row.add(time);
      following(() -> add(row));
    }

    /** 답의 이름을 누르면 소스로 간다. linker 는 HTML 에 링크를 달고, go 는 누른 링크의 주소를 받는다. 답이 끝난 뒤에 부른다. */
    void links(UnaryOperator<String> linker, Consumer<String> go) {
      this.linker = linker;
      this.go = go;
      following(() -> {
        for (View v : views) if (v instanceof TextView t) t.link();
      });
    }

    private boolean hasOpenView() {
      for (View v : views) {
        if (v.open()) return true;
      }
      return false;
    }

    /** 앞에서 그린 조각은 두고 달라진 조각만 고친다. */
    private void render() {
      if (disposed || getParent() == null) return;
      List<AiMarkdown.Block> blocks = AiMarkdown.parse(answer.toString());
      following(() -> {
        if (!blocks.isEmpty() && answer.length() > kept) waited();
        for (int i = 0; i < blocks.size(); i++) {
          AiMarkdown.Block b = blocks.get(i);
          if (i < views.size() && views.get(i).accepts(b)) {
            views.get(i).show(b);
            continue;
          }
          cut(i);
          View v = b.code() ? new CodeView(this, b) : new TextView(this, b);
          views.add(v);
          body.add(v.component());
        }
        cut(blocks.size());
      });
    }

    private void cut(int from) {
      while (views.size() > from) {
        View v = views.removeLast();
        body.remove(v.component());
        v.release();
      }
    }

    private void release() {
      render.stop();
      clock.stop();
      if (card != null) card.release();
      for (View v : views) v.release();
      views.clear();
    }
  }

  static JComponent left(JComponent c) {
    JPanel p = new NonOpaquePanel(new BorderLayout());
    p.add(c, BorderLayout.WEST);
    return p;
  }

  private interface View {
    JComponent component();
    boolean accepts(AiMarkdown.Block b);
    void show(AiMarkdown.Block b);
    default boolean open() { return false; }
    default void done() {}
    default void release() {}
  }

  private static final class TextView implements View {
    private final HtmlPane pane;
    private final Turn turn;
    private String html = "";

    TextView(Turn turn, AiMarkdown.Block b) {
      this.turn = turn;
      pane = new HtmlPane(to -> turn.go.accept(to));
      show(b);
    }

    // 긴 경로는 줄 끝에서 잘려 파일 이름이 안 보인다. 링크를 단 뒤에 이름만 남긴다.
    private void link() { pane.show(AiLinks.brief(turn.linker == null ? html : turn.linker.apply(html))); }

    @Override public JComponent component() { return pane; }
    @Override public boolean accepts(AiMarkdown.Block b) { return !b.code(); }

    @Override
    public void show(AiMarkdown.Block b) {
      if (b.text().equals(html)) return;
      html = b.text();
      link();
    }
  }

  /** 테마 · 글꼴 크기를 바꾸면 그 색과 크기로 다시 그린다. */
  static final class HtmlPane extends JEditorPane {
    /** 이 앞글자의 링크는 소스의 자리다. */
    static final String SOURCE = "moa:";
    private String body;

    HtmlPane() { this(to -> {}); }

    /** go 는 SOURCE 링크를 누르면 그 뒤의 글을 받는다. */
    HtmlPane(Consumer<String> go) {
      setEditable(false);
      setOpaque(false);
      setBorder(JBUI.Borders.empty());
      addHyperlinkListener(e -> {
        String to = e.getDescription();
        if (to == null || !to.startsWith(SOURCE)) BrowserHyperlinkListener.INSTANCE.hyperlinkUpdate(e);
        else if (e.getEventType() == HyperlinkEvent.EventType.ACTIVATED) go.accept(to.substring(SOURCE.length()));
      });
      keepScroll(getCaret());
      copies(this);
      show("");
    }

    void show(String html) {
      body = html;
      HTMLEditorKit kit = new HTMLEditorKitBuilder().withWordWrapViewFactory().build();
      Font font = JBFont.label();
      int size = font.getSize();
      String line = ColorUtil.toHtmlColor(mix(LINE));
      String code = com.intellij.openapi.editor.colors.EditorColorsManager.getInstance().getGlobalScheme().getEditorFontName();
      for (String rule : List.of(
        "body { margin: 0; font-family: '" + font.getFamily() + "'; font-size: " + size + "pt; color: " + ColorUtil.toHtmlColor(UIUtil.getLabelForeground()) + " }",
        "p { margin: 0 0 " + size * 3 / 4 + "px 0; line-height: " + LINE_HEIGHT + " }",
        "h1, h2 { font-size: " + size * 3 / 2 + "pt; margin: " + size * 5 / 4 + "px 0 " + size * 3 / 4 + "px 0 }",
        "h3, h4, h5, h6 { font-size: " + size * 5 / 4 + "pt; margin: " + size * 5 / 4 + "px 0 " + size * 2 / 3 + "px 0 }",
        "ul, ol { margin: 0 0 " + size * 3 / 4 + "px " + size * 3 / 2 + "px }",
        "li ul, li ol { margin-top: " + size / 3 + "px; margin-bottom: 0 }",
        "li { margin: 0 0 " + size / 2 + "px 0; line-height: " + LINE_HEIGHT + " }",
        "code { font-family: '" + code + "'; font-size: " + size + "pt }",
        "blockquote { margin: 0 0 " + size / 2 + "px " + size + "px; color: " + ColorUtil.toHtmlColor(NamedColorUtil.getInactiveTextColor()) + " }",
        "table { border-spacing: 0; margin: 0 0 " + size / 2 + "px 0 }",
        "th, td { text-align: left; padding: 3px " + size + "px 3px 0; border-bottom-width: 1px; border-bottom-style: solid; border-bottom-color: " + line + " }",
        "a { text-decoration: none; color: " + ColorUtil.toHtmlColor(JBUI.CurrentTheme.Link.Foreground.ENABLED) + " }")) {
        kit.getStyleSheet().addRule(rule);
      }
      setEditorKit(kit);
      setText("<html><body>" + html + "</body></html>");
    }

    @Override
    public void updateUI() {
      super.updateUI();
      if (body != null) show(body);
    }
  }

  /** 코드 블록이 없는 짧은 마크다운의 HTML. */
  static String html(String markdown) {
    StringBuilder b = new StringBuilder();
    for (AiMarkdown.Block k : AiMarkdown.parse(markdown)) if (!k.code()) b.append(k.text());
    return b.toString();
  }

  /** 언어에 맞게 칠한 읽기 전용 에디터. 부른 쪽이 releaseEditor 로 놓는다. */
  static EditorEx viewer(Project project, String lang, String text) {
    EditorFactory factory = EditorFactory.getInstance();
    EditorEx editor = (EditorEx)factory.createViewer(factory.createDocument(text), project);
    editor.setHighlighter(EditorHighlighterFactory.getInstance()
                            .createEditorHighlighter(project, new LightVirtualFile("a." + AiMarkdown.extension(lang), "")));
    EditorSettings s = editor.getSettings();
    s.setGutterIconsShown(false);
    s.setLineMarkerAreaShown(false);
    s.setFoldingOutlineShown(false);
    s.setRightMarginShown(false);
    s.setIndentGuidesShown(false);
    s.setAdditionalLinesCount(0);
    s.setAdditionalColumnsCount(1);
    s.setAdditionalPageAtBottom(false);
    editor.setBorder(JBUI.Borders.empty());
    return editor;
  }

  /** 대화에 놓는 코드 칸: 줄 수만큼 커지고, 굴리면 대화가 움직인다. */
  static JPanel codeArea(EditorEx editor) {
    EditorSettings s = editor.getSettings();
    s.setLineNumbersShown(false);
    s.setCaretRowShown(false);
    editor.getGutterComponentEx().setPaintBackground(false);
    editor.setVerticalScrollbarVisible(false);
    editor.setHorizontalScrollbarVisible(true);
    // 코드 위에서 굴려도 대화가 움직이게. Shift 와 함께 굴리면 코드가 옆으로 움직인다.
    JScrollPane inner = editor.getScrollPane();
    inner.setWheelScrollingEnabled(false);
    JPanel code = new JPanel(new BorderLayout()) {
      @Override
      public Dimension getPreferredSize() {
        JScrollBar bar = inner.getHorizontalScrollBar();
        Dimension content = editor.getContentComponent().getPreferredSize();
        Insets in = getInsets();
        boolean wide = getWidth() > 0 && content.width > getWidth() - in.left - in.right;
        return new Dimension(content.width, editor.getLineHeight() * Math.max(1, editor.offsetToVisualPosition(editor.getDocument().getTextLength()).line + 1) + in.top + in.bottom
                                            + (wide ? bar.getPreferredSize().height : 0));
      }
    };
    for (var l : inner.getMouseWheelListeners()) inner.removeMouseWheelListener(l);
    inner.addMouseWheelListener(e -> {
      if (e.isShiftDown()) {
        JScrollBar bar = inner.getHorizontalScrollBar();
        bar.setValue(bar.getValue() + (int)Math.round(e.getPreciseWheelRotation() * e.getScrollAmount() * bar.getUnitIncrement(1)));
      }
      else if (SwingUtilities.getAncestorOfClass(JScrollPane.class, code) instanceof JScrollPane talk) {
        talk.dispatchEvent(SwingUtilities.convertMouseEvent(inner, e, talk) instanceof MouseWheelEvent w ? w : e);
      }
    });
    code.setBackground(JBColor.lazy(editor::getBackgroundColor));
    code.setBorder(JBUI.Borders.empty(6, 10));
    code.add(editor.getComponent(), BorderLayout.CENTER);
    return code;
  }

  /** 답의 코드를 넣는 방법. 이름과 설명은 ai.put.* 메시지. */
  enum Put {
    REPLACE("ai.put.replace", AllIcons.Actions.Checked), KEEP("ai.put.keep", null), ADD("ai.put.add", AllIcons.Actions.Checked), CREATE("ai.apply.new", AllIcons.Actions.Checked), CARET("ai.put.caret", null);

    final String key;
    final @Nullable Icon icon;

    Put(String key, @Nullable Icon icon) {
      this.key = key;
      this.icon = icon;
    }

    /** 이 코드에 보일 버튼들. 원본이 없는 조각만 커서 자리에 넣는다. */
    static List<Put> of(String lang, String code, @Nullable Shown s) {
      // 자리를 찾지 못해 바꿀 줄만 보인 것 · 원본에 끼우지 않은 SEARCH/REPLACE 는 넣을 수 있는 코드가 아니다.
      if (lang.equals("diff") || AiEdits.marked(code) || AiEdits.signed(code) || s != null && s.spoiled) return List.of();
      if (s != null && s.created != null) return List.of(CREATE);
      if (s != null && s.was.isBlank() && s.apply != null) return List.of(ADD);
      if (s != null ? s.was.isBlank() : !AnswerMerge.applicable(lang, code)) return List.of(CARET);
      return AnswerApply.keeps(s != null && s.file != null ? s.file.getName() : "a." + AiMarkdown.extension(lang)) ? List.of(REPLACE, KEEP) : List.of(REPLACE);
    }
  }

  interface Putter { void put(Put how, String code, @Nullable Shown shown); }

  /** 코드를 넣는 버튼들 · 「복사」. */
  static JPanel codeLinks(String lang, Supplier<String> code, @Nullable Shown shown, Putter putter) {
    JPanel links = new NonOpaquePanel(new FlowLayout(FlowLayout.RIGHT, JBUI.scale(2), 0));
    for (Put how : Put.of(lang, code.get(), shown)) links.add(AiChip.button(EiDbBundle.message(how.key), how.icon, EiDbBundle.message(how.key + ".tip"), () -> putter.put(how, code.get(), shown)));
    links.add(copyButton(EiDbBundle.message("ai.copy"), code));
    return links;
  }

  /** 코드 위 한 줄: 왼쪽에 언어, 오른쪽에 아이콘. 아래에 code. */
  static JPanel codePanel(String lang, JPanel links, JComponent code) { return codePanel(new JBLabel(lang), links, code); }

  private static JPanel codePanel(JBLabel name, JPanel links, JComponent code) {
    name.setForeground(NamedColorUtil.getInactiveTextColor());
    WrapFlow flow = new WrapFlow(FlowLayout.RIGHT, JBUI.scale(2), 0);
    links.setLayout(flow);
    JPanel head = new JPanel(new Head(name, links, flow));
    head.setBackground(mix(SHADE));
    head.setBorder(JBUI.Borders.empty(3, 10, 3, 4));
    head.add(name);
    head.add(links);
    JPanel panel = new AiChip.Box(new BorderLayout(), mix(SHADE)) {
      @Override Color line() { return mix(LINE); }
    };
    panel.setBorder(JBUI.Borders.empty(1));
    panel.add(head, BorderLayout.NORTH);
    panel.add(code, BorderLayout.CENTER);
    return panel;
  }

  /** 바뀐 줄에 색을 넣고, 바뀐 줄 수를 적은 글을 돌려준다. 들여쓰기만 다른 줄은 세지 않는다. */
  private static String mark(EditorEx editor, String lang, String was) {
    String now = editor.getDocument().getText();
    List<Hunks.Change> all = PlanRun.changes(stripped(was), stripped(now));
    int plus = 0;
    int minus = 0;
    for (Hunks.Change c : all) {
      plus += c.toB() - c.fromB();
      minus += c.toA() - c.fromA();
      for (int k = c.fromB(); k < Math.min(c.toB(), editor.getDocument().getLineCount()); k++) editor.getMarkupModel().addLineHighlighter(DiffColors.DIFF_INSERTED, k, HighlighterLayer.CARET_ROW - 1);
    }
    return was.isBlank() || all.isEmpty() ? lang : EiDbBundle.message("ai.code.changed", lang, plus, minus);
  }

  /** 바뀐 줄 앞뒤로 남길 줄 수, 이보다 짧은 안 바뀐 곳은 접지 않는다. */
  private static final int FOLD_KEEP = 3;
  private static final int FOLD_LEAST = 6;

  /** 대화의 코드 카드에서 안 바뀐 줄을 접어 바뀐 줄이 바로 보이게 한다. 접힌 곳을 누르면 펴진다. 「복사」 · 「교체」 는 전체 코드 그대로다. */
  private static void fold(EditorEx editor, String was, JComponent card) {
    if (was.isBlank() || editor.getFoldingModel().getAllFoldRegions().length > 0) return;
    Document doc = editor.getDocument();
    List<int[]> changed = new ArrayList<>();
    for (Hunks.Change c : PlanRun.changes(stripped(was), stripped(doc.getText()))) changed.add(new int[] {c.fromB(), Math.max(c.toB(), c.fromB() + 1)});
    List<int[]> folds = AiLines.folds(changed, doc.getLineCount(), FOLD_KEEP, FOLD_LEAST);
    if (folds.isEmpty()) return;
    editor.getFoldingModel().runBatchFoldingOperation(() -> {
      for (int[] f : folds) {
        var region = editor.getFoldingModel().addFoldRegion(doc.getLineStartOffset(f[0]), doc.getLineEndOffset(f[1] - 1), EiDbBundle.message("ai.code.same", f[1] - f[0]));
        if (region != null) region.setExpanded(false);
      }
    });
    // 접고 펴면 카드 높이가 달라진다.
    editor.getFoldingModel().addListener(new com.intellij.openapi.editor.ex.FoldingListener() {
      @Override public void onFoldProcessingEnd() { card.revalidate(); }
    }, ((com.intellij.openapi.editor.impl.EditorImpl)editor).getDisposable());
    card.revalidate();
  }

  private static String stripped(String text) {
    StringBuilder b = new StringBuilder();
    for (String line : text.split("\n", -1)) b.append(line.strip()).append('\n');
    return b.toString();
  }

  private static void diff(Project project, String lang, String was, String now) {
    var type = FileTypeManager.getInstance().getFileTypeByExtension(AiMarkdown.extension(lang));
    DiffContentFactory f = DiffContentFactory.getInstance();
    DiffManager.getInstance().showDiff(project, new SimpleDiffRequest(EiDbBundle.message("ai.plan.look"), f.create(project, was, type), f.create(project, now, type), EiDbBundle.message("codeflow.fix.review.before"), EiDbBundle.message("ai.code.after")));
  }

  private static AiChip diffButton(Runnable run) { return AiChip.button("", AllIcons.Actions.Diff, EiDbBundle.message("ai.code.diff"), run); }

  /** 완성된 코드와 바뀐 줄. editor 는 부른 쪽이 놓는다. */
  static final class Changed {
    final EditorEx editor;
    final JPanel panel;

    Changed(Project project, String lang, String code, String was) {
      editor = viewer(project, lang, code);
      JPanel links = new NonOpaquePanel(new FlowLayout(FlowLayout.RIGHT, JBUI.scale(2), 0));
      links.add(diffButton(() -> diff(project, lang, was, code)));
      links.add(copyButton(EiDbBundle.message("ai.copy"), () -> code));
      panel = codePanel(mark(editor, lang, was), links, codeArea(editor));
    }
  }

  /**
   * 답의 완성된 코드가 고치기 전에 어땠는지와, 그 파일의 전 · 후 창을 여는 일(할 수 없으면 null, true 면 기존 코드를 주석으로 남긴다).
   * file 은 원본이 든 파일(모르거나 새로 만들 파일이면 null), created 는 새로 만들 파일의 경로. spoiled 면 깨진 코드라 넣는 버튼을 보이지 않는다.
   */
  record Shown(String was, @Nullable VirtualFile file, @Nullable Consumer<Boolean> apply, @Nullable String created, boolean spoiled) {
    Shown(String was, @Nullable VirtualFile file, @Nullable Consumer<Boolean> apply, @Nullable String created) { this(was, file, apply, created, false); }
  }

  /** 코드 하나: 위에 언어 · 넣는 버튼들 · 「복사」 · 「크게 보기」, 아래에 에디터. */
  private final class CodeView implements View {
    private final Turn turn;
    private final String lang;
    private final Document doc;
    private final EditorEx editor;
    private final JPanel panel;
    private final JPanel links = new NonOpaquePanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
    private final JBLabel name = new JBLabel();
    private boolean closed;

    CodeView(Turn turn, AiMarkdown.Block b) {
      this.turn = turn;
      lang = b.lang();
      editor = viewer(project, lang, "");
      doc = editor.getDocument();
      JPanel code = codeArea(editor);

      links.setVisible(false);
      name.setText(lang);
      panel = codePanel(name, links, code);
      show(b);
    }

    @Override public JComponent component() { return panel; }
    @Override public boolean accepts(AiMarkdown.Block b) { return b.code() && b.lang().equals(lang); }

    @Override
    public void show(AiMarkdown.Block b) {
      String now = doc.getText();
      if (!b.text().equals(now)) {
        CommandProcessor.getInstance().runUndoTransparentAction(() -> ApplicationManager.getApplication().runWriteAction(() -> {
          if (b.text().startsWith(now)) doc.insertString(now.length(), b.text().substring(now.length()));
          else doc.setText(b.text());
        }));
      }
      if (b.closed()) done();
    }

    @Override public boolean open() { return !closed; }

    /** 「실행」 할 조회 쿼리(SQL 이나 매퍼 XML 의 select)가 있다. */
    private boolean runnable() {
      String code = doc.getText();
      return !DbSettings.getInstance().connections().isEmpty()
             && (!AiSql.selects(code).isEmpty() || code.contains("<select") && !MapperPart.selects(MapperDoc.parse(MapperPart.whole(code, null))).isEmpty());
    }

    /** 다 받은 코드에만 아이콘을 보인다. 「실행」 은 조회 쿼리이고 등록한 접속이 있을 때만. */
    @Override
    public void done() {
      closed = true;
      Shown s = turn.shown.get(doc.getText());
      JPanel all = codeLinks(lang, doc::getText, s, putter);
      if (runnable()) {
        AiChip[] runButton = {null};
        runButton[0] = AiChip.button(EiDbBundle.message("common.run"), AllIcons.Actions.Execute, EiDbBundle.message("ai.run.tip"), () -> run.accept(doc.getText(), runButton[0]));
        all.add(runButton[0], 0);
      }
      if (s != null && !s.was.isBlank()) all.add(diffButton(() -> diff(project, lang, s.was, doc.getText())), all.getComponentCount() - 1);
      all.add(AiChip.button("", AllIcons.General.ExpandComponent, EiDbBundle.message("ai.code.big"), () -> {
        AiCodeDialog dialog = new AiCodeDialog(project, lang, doc.getText(), s, putter);
        Disposer.register(AiTranscript.this, dialog.getDisposable());
        dialog.show();
      }));
      links.removeAll();
      for (Component c : all.getComponents()) links.add(c);
      editor.getMarkupModel().removeAllHighlighters();
      boolean fresh = s != null && s.created != null;
      name.setText(s == null ? lang : fresh && s.was.isBlank() ? s.created : mark(editor, fresh ? s.created : lang, s.was));
      if (s != null) fold(editor, s.was, panel);
      if (s != null) numbered(s);
      links.setVisible(true);
      links.revalidate();
      links.repaint();
    }

    /** 원본 파일의 줄 번호를 코드 왼쪽과 제목에 보인다. 새로 넣거나 바꾼 줄은 「+」. 원본에서 자리를 못 찾으면 번호 없이 둔다. */
    private void numbered(Shown s) {
      Document real = s.file == null || s.was.isBlank() ? null : FileDocumentManager.getInstance().getDocument(s.file);
      int start = real == null ? -1 : AiLines.at(real.getText(), s.was);
      if (start < 0) return;
      List<int[]> changes = new ArrayList<>();
      for (Hunks.Change c : PlanRun.changes(stripped(s.was), stripped(doc.getText()))) changes.add(new int[] {c.fromA(), c.toA(), c.fromB(), c.toB()});
      int[] numbers = AiLines.numbers(changes, doc.getLineCount(), start);
      int first = AiLines.first(changes, start);
      editor.getGutter().setLineNumberConverter(new LineNumberConverter() {
        @Override public Integer convert(Editor e, int line) { return line >= 1 && line <= numbers.length && numbers[line - 1] > 0 ? numbers[line - 1] : null; }
        @Override public String convertLineNumberToString(Editor e, int line) { Integer n = convert(e, line); return n == null ? "+" : String.valueOf(n); }
        @Override public Integer getMaxLineNumber(Editor e) { return start + numbers.length; }
      });
      editor.getSettings().setLineNumbersShown(true);
      name.setText(EiDbBundle.message("ai.code.line", name.getText(), first));
      name.setToolTipText(EiDbBundle.message("ai.code.line.tip"));
      name.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      name.addMouseListener(new MouseAdapter() {
        @Override public void mouseClicked(MouseEvent e) { new OpenFileDescriptor(project, s.file, first - 1, 0).navigate(true); }
      });
      panel.revalidate();
    }

    @Override
    public void release() {
      if (!editor.isDisposed()) EditorFactory.getInstance().releaseEditor(editor);
    }
  }

  @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
  @Override public int getScrollableUnitIncrement(Rectangle r, int orientation, int direction) { return UIUtil.getLabelFont().getSize() * 2; }
  @Override public int getScrollableBlockIncrement(Rectangle r, int orientation, int direction) { return r.height * 9 / 10; }
  @Override public boolean getScrollableTracksViewportWidth() { return true; }
  @Override public boolean getScrollableTracksViewportHeight() { return false; }

  /** 폭이 바뀌면 줄이 다시 접혀 높이가 달라진다. */
  @Override
  public void setBounds(int x, int y, int w, int h) {
    boolean changed = w != getWidth();
    super.setBounds(x, y, w, h);
    if (changed) SwingUtilities.invokeLater(() -> following(() -> {}));
  }

  /** 코드 위의 한 줄: 오른쪽에 버튼들, 남는 폭에 이름. 버튼이 다 안 들어가면 다음 줄로 넘긴다. */
  private record Head(JBLabel name, JPanel links, WrapFlow flow) implements LayoutManager {
    @Override public void addLayoutComponent(String id, Component c) {}
    @Override public void removeLayoutComponent(Component c) {}
    @Override public Dimension minimumLayoutSize(Container p) { return new Dimension(); }

    @Override
    public Dimension preferredLayoutSize(Container p) {
      Container box = p.getParent();
      Insets in = p.getInsets();
      Insets out = box == null ? new Insets(0, 0, 0, 0) : box.getInsets();
      int width = box == null || box.getWidth() == 0 ? Integer.MAX_VALUE : box.getWidth() - out.left - out.right - in.left - in.right;
      Dimension buttons = buttons(width);
      Dimension label = name.getPreferredSize();
      return new Dimension(label.width + buttons.width + in.left + in.right, Math.max(label.height, buttons.height) + in.top + in.bottom);
    }

    @Override
    public void layoutContainer(Container p) {
      Insets in = p.getInsets();
      int width = p.getWidth() - in.left - in.right;
      int height = p.getHeight() - in.top - in.bottom;
      int taken = Math.min(width, buttons(width).width);
      name.setBounds(in.left, in.top, width - taken, height);
      links.setBounds(in.left + width - taken, in.top, taken, height);
    }

    private Dimension buttons(int width) { return links.isVisible() ? flow.sizeAt(links, width) : new Dimension(); }
  }

  /** 위에서 아래로, 폭은 모두 채우고 높이는 그 폭에서 필요한 만큼. 안 보이는 것은 건너뛴다. */
  record Stack(int gap) implements LayoutManager {
    @Override public void addLayoutComponent(String name, Component c) {}
    @Override public void removeLayoutComponent(Component c) {}
    @Override public Dimension minimumLayoutSize(Container p) { return new Dimension(); }

    @Override
    public Dimension preferredLayoutSize(Container p) {
      return new Dimension(p.getWidth(), walk(p, false));
    }

    @Override
    public void layoutContainer(Container p) {
      walk(p, true);
    }

    private int walk(Container p, boolean place) {
      Insets in = p.getInsets();
      int width = Math.max(1, p.getWidth() - in.left - in.right);
      int y = in.top;
      boolean first = true;
      for (Component c : p.getComponents()) {
        if (!c.isVisible()) continue;
        // 글은 지금 폭에서의 높이를 돌려준다.
        if (c.getWidth() != width) c.setSize(width, Math.max(1, c.getHeight()));
        int h = c.getPreferredSize().height;
        if (h == 0) continue;
        if (!first) y += JBUI.scale(gap);
        first = false;
        if (place) c.setBounds(in.left, y, width, h);
        y += h;
      }
      return y + in.bottom;
    }
  }
}
