package ei.db.ai.ide;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.command.CommandProcessor;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.editor.EditorSettings;
import com.intellij.openapi.editor.ex.EditorEx;
import com.intellij.openapi.editor.highlighter.EditorHighlighterFactory;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.testFramework.LightVirtualFile;
import com.intellij.ui.AnimatedIcon;
import com.intellij.ui.BrowserHyperlinkListener;
import com.intellij.ui.ColorUtil;
import com.intellij.ui.JBColor;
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
import ei.db.EiDbBundle;
import ei.db.ai.AiMarkdown;

import javax.swing.*;
import javax.swing.text.DefaultCaret;
import javax.swing.text.html.HTMLEditorKit;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.MouseWheelEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * 「AI 대화」 창의 대화 칸: 질문과 답을 한 차례씩 쌓는다. 답은 마크다운을 글과 코드로 나눠, 코드는 에디터로 보인다.
 * 맨 아래를 보고 있을 때만 새 글을 따라 내려간다. 모두 화면 스레드에서 부른다.
 */
final class AiTranscript extends JPanel implements Scrollable, Disposable {
  /** 답 조각을 모아 그리는 간격. */
  private static final int RENDER_MILLIS = 100;
  /** 「복사됨」 을 보이는 동안. */
  private static final int COPIED_MILLIS = 1_500;
  /** 바탕색에 글자색을 섞는 정도: 질문 · 코드 이름표 바탕, 테두리. */
  private static final double SHADE = 0.07;
  private static final double LINE = 0.18;
  private static final int GAP = 8;

  private final Project project;
  private final Consumer<String> insert;
  private final JScrollPane scroll;
  private final List<Turn> turns = new ArrayList<>();
  private boolean disposed;

  AiTranscript(Project project, Consumer<String> insert) {
    super(new Stack(2 * GAP));
    this.project = project;
    this.insert = insert;
    setBackground(background());
    setBorder(JBUI.Borders.empty(GAP, 10));
    scroll = ScrollPaneFactory.createScrollPane(this, true);
    scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
    scroll.getViewport().setBackground(background());
  }

  JComponent component() {
    return scroll;
  }

  /** 새 질문. shown 은 화면에 보일 질문. 보낸 사람은 늘 자기 질문을 보게 맨 아래로 간다. */
  Turn ask(String shown) {
    Turn t = new Turn(question(shown));
    t.waiting(EiDbBundle.message("ai.preparing"));
    place(t);
    toBottom();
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
    turns.add(t);
    add(t);
    revalidate();
  }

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

  private static Color mix(double amount) {
    return JBColor.lazy(() -> ColorUtil.mix(JBUI.CurrentTheme.ToolWindow.background(), UIUtil.getLabelForeground(), amount));
  }

  private static JComponent question(String text) {
    JBTextArea area = plain(text);
    area.setOpaque(true);
    area.setBackground(mix(SHADE));
    area.setBorder(JBUI.Borders.empty(GAP, 10));
    area.getAccessibleContext().setAccessibleName(EiDbBundle.message("ai.me"));
    return area;
  }

  /** 고를 수 있고 폭에 맞춰 줄이 바뀌는 글. */
  private static JBTextArea plain(String text) {
    JBTextArea area = new JBTextArea(text);
    area.setEditable(false);
    area.setLineWrap(true);
    area.setWrapStyleWord(true);
    area.setOpaque(false);
    area.setFont(JBFont.label());
    area.setBorder(JBUI.Borders.empty());
    keepScroll(area.getCaret());
    return area;
  }

  /** 글을 바꿀 때 커서를 따라 대화 칸이 움직이지 않게. */
  private static void keepScroll(javax.swing.text.Caret caret) {
    if (caret instanceof DefaultCaret c) c.setUpdatePolicy(DefaultCaret.NEVER_UPDATE);
  }

  private static void copy(String text) {
    CopyPasteManager.getInstance().setContents(new StringSelection(text));
  }

  /** 누르면 text 를 복사하고 잠깐 「복사됨」 으로 바뀌는 링크. */
  private static ActionLink copyLink(String label, Supplier<String> text) {
    ActionLink link = new ActionLink(label);
    Timer back = new Timer(COPIED_MILLIS, e -> link.setText(label));
    back.setRepeats(false);
    link.addActionListener(e -> {
      copy(text.get());
      link.setText(EiDbBundle.message("ai.copied"));
      back.restart();
    });
    return link;
  }

  /** 질문 하나와 그 답. */
  final class Turn extends NonOpaquePanel {
    private final StringBuilder answer = new StringBuilder();
    private final JPanel body = new NonOpaquePanel(new Stack(GAP));
    private final List<View> views = new ArrayList<>();
    private final JBLabel wait = new JBLabel("", AnimatedIcon.Default.INSTANCE, SwingConstants.LEFT);
    private final Timer render = new Timer(RENDER_MILLIS, e -> render());

    /** 위에서부터 질문 · 참고한 소스 · 답 · 기다림 표시 · 오류나 복사 링크. */
    private Turn(JComponent question) {
      super(new Stack(GAP));
      render.setRepeats(false);
      wait.setForeground(NamedColorUtil.getInactiveTextColor());
      wait.setVisible(false);
      if (question != null) add(question);
      add(body);
      add(wait);
    }

    /** 답이 나오기 전까지 보이는 한 줄. */
    void waiting(String text) {
      if (!answer.isEmpty()) return;
      following(() -> {
        wait.setText(text);
        wait.setVisible(true);
      });
    }

    void append(String piece) {
      answer.append(piece);
      if (!render.isRunning()) render.start();
    }

    /** 같이 보낸 소스: 한 줄로 접어 두고 누르면 파일이 한 줄에 하나씩 펼쳐진다. */
    void sources(List<String> names) {
      JBTextArea list = plain(String.join("\n", names));
      list.setForeground(NamedColorUtil.getInactiveTextColor());
      list.setBorder(JBUI.Borders.emptyLeft(20));
      list.setVisible(false);
      ActionLink link = new ActionLink(EiDbBundle.message("ai.source.found", names.size()));
      link.setIcon(AllIcons.General.ArrowRight);
      link.addActionListener(e -> {
        list.setVisible(!list.isVisible());
        link.setIcon(list.isVisible() ? AllIcons.General.ArrowDown : AllIcons.General.ArrowRight);
        AiTranscript.this.revalidate();
      });
      JPanel p = new NonOpaquePanel(new Stack(4));
      p.add(left(link));
      p.add(list);
      following(() -> add(p, getComponentZOrder(body)));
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

    /** 답이 끝났다(실패 · 멈춤도). 남은 조각을 그리고 기다림 표시를 지운다. 두 번 불러도 된다. */
    void finish() {
      if (!wait.isVisible() && !render.isRunning() && !hasOpenView()) return;
      render.stop();
      wait.setVisible(false);
      render();
      for (View v : views) v.done();
    }

    /** 답을 다 받았다: 글과 코드가 섞인 답 전체를 복사하는 링크를 단다. */
    void copyable() {
      following(() -> add(left(copyLink(EiDbBundle.message("ai.copy.answer"), answer::toString))));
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
        if (!blocks.isEmpty()) wait.setVisible(false);
        for (int i = 0; i < blocks.size(); i++) {
          AiMarkdown.Block b = blocks.get(i);
          if (i < views.size() && views.get(i).accepts(b)) {
            views.get(i).show(b);
            continue;
          }
          cut(i);
          View v = b.code() ? new CodeView(b) : new TextView(b);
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
      for (View v : views) v.release();
      views.clear();
    }
  }

  private static JComponent left(JComponent c) {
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
    private final HtmlPane pane = new HtmlPane();
    private String html = "";

    TextView(AiMarkdown.Block b) {
      show(b);
    }

    @Override public JComponent component() { return pane; }
    @Override public boolean accepts(AiMarkdown.Block b) { return !b.code(); }

    @Override
    public void show(AiMarkdown.Block b) {
      if (b.text().equals(html)) return;
      html = b.text();
      pane.show(html);
    }
  }

  /** 테마 · 글꼴 크기를 바꾸면 그 색과 크기로 다시 그린다. */
  private static final class HtmlPane extends JEditorPane {
    private String body;

    HtmlPane() {
      setEditable(false);
      setOpaque(false);
      setBorder(JBUI.Borders.empty());
      addHyperlinkListener(BrowserHyperlinkListener.INSTANCE);
      keepScroll(getCaret());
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
        "p { margin: 0 0 " + size / 2 + "px 0 }",
        "h1, h2 { font-size: " + size * 5 / 4 + "pt; margin: " + size / 2 + "px 0 " + size / 2 + "px 0 }",
        "h3, h4, h5, h6 { font-size: " + size + "pt; margin: " + size / 2 + "px 0 " + size / 3 + "px 0 }",
        "ul, ol { margin: 0 0 " + size / 2 + "px " + size * 3 / 2 + "px }",
        "li ul, li ol { margin-bottom: 0 }",
        "li { margin: 0 0 " + size / 4 + "px 0 }",
        "code { font-family: '" + code + "'; font-size: " + size + "pt; background-color: " + ColorUtil.toHtmlColor(mix(SHADE)) + " }",
        "blockquote { margin: 0 0 " + size / 2 + "px " + size + "px; color: " + ColorUtil.toHtmlColor(NamedColorUtil.getInactiveTextColor()) + " }",
        "table { border-spacing: 0; margin: 0 0 " + size / 2 + "px 0 }",
        "th, td { text-align: left; padding: 3px " + size + "px 3px 0; border-bottom-width: 1px; border-bottom-style: solid; border-bottom-color: " + line + " }",
        "a { color: " + ColorUtil.toHtmlColor(JBUI.CurrentTheme.Link.Foreground.ENABLED) + " }")) {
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

  /** 「에디터에 넣기」 · 「복사」. */
  static JPanel codeLinks(Supplier<String> code, Consumer<String> insert) {
    JPanel links = new NonOpaquePanel(new FlowLayout(FlowLayout.RIGHT, JBUI.scale(12), 0));
    ActionLink put = new ActionLink(EiDbBundle.message("ai.insert"));
    put.addActionListener(e -> insert.accept(code.get()));
    links.add(put);
    links.add(copyLink(EiDbBundle.message("ai.copy"), code));
    return links;
  }

  /** 코드 위 한 줄: 왼쪽에 언어, 오른쪽에 링크. 아래에 code. */
  static JPanel codePanel(String lang, JPanel links, JComponent code) {
    JBLabel name = new JBLabel(lang);
    name.setForeground(NamedColorUtil.getInactiveTextColor());
    JPanel head = new JPanel(new BorderLayout());
    head.setBackground(mix(SHADE));
    head.setBorder(JBUI.Borders.empty(4, 10, 4, 0));
    head.add(name, BorderLayout.CENTER);
    head.add(links, BorderLayout.EAST);
    JPanel panel = new JPanel(new BorderLayout());
    panel.setBorder(JBUI.Borders.customLine(mix(LINE)));
    panel.add(head, BorderLayout.NORTH);
    panel.add(code, BorderLayout.CENTER);
    return panel;
  }

  /** 코드 하나: 위에 언어 · 「에디터에 넣기」 · 「복사」 · 「크게 보기」, 아래에 에디터. */
  private final class CodeView implements View {
    private final String lang;
    private final Document doc;
    private final EditorEx editor;
    private final JPanel panel;
    private final JPanel links;
    private boolean closed;

    CodeView(AiMarkdown.Block b) {
      lang = b.lang();
      editor = viewer(project, lang, "");
      doc = editor.getDocument();
      EditorSettings s = editor.getSettings();
      s.setLineNumbersShown(false);
      s.setCaretRowShown(false);
      editor.getGutterComponentEx().setPaintBackground(false);
      editor.setVerticalScrollbarVisible(false);
      editor.setHorizontalScrollbarVisible(true);
      // 코드 위에서 굴려도 대화가 움직이게. Shift 와 함께 굴리면 코드가 옆으로 움직인다.
      JScrollPane inner = editor.getScrollPane();
      inner.setWheelScrollingEnabled(false);
      for (var l : inner.getMouseWheelListeners()) inner.removeMouseWheelListener(l);
      inner.addMouseWheelListener(e -> {
        if (e.isShiftDown()) {
          JScrollBar bar = inner.getHorizontalScrollBar();
          bar.setValue(bar.getValue() + (int)Math.round(e.getPreciseWheelRotation() * e.getScrollAmount() * bar.getUnitIncrement(1)));
        }
        else {
          scroll.dispatchEvent(SwingUtilities.convertMouseEvent(inner, e, scroll) instanceof MouseWheelEvent w ? w : e);
        }
      });

      ActionLink big = new ActionLink(EiDbBundle.message("ai.code.big"));
      big.addActionListener(e -> {
        AiCodeDialog dialog = new AiCodeDialog(project, lang, doc.getText(), insert);
        Disposer.register(AiTranscript.this, dialog.getDisposable());
        dialog.show();
      });
      links = codeLinks(doc::getText, insert);
      links.add(big);
      links.setVisible(false);
      JPanel code = new JPanel(new BorderLayout()) {
        @Override
        public Dimension getPreferredSize() {
          JScrollBar bar = inner.getHorizontalScrollBar();
          Dimension content = editor.getContentComponent().getPreferredSize();
          Insets in = getInsets();
          boolean wide = getWidth() > 0 && content.width > getWidth() - in.left - in.right;
          return new Dimension(content.width, editor.getLineHeight() * Math.max(1, doc.getLineCount()) + in.top + in.bottom
                                              + (wide ? bar.getPreferredSize().height : 0));
        }
      };
      code.setBackground(JBColor.lazy(editor::getBackgroundColor));
      code.setBorder(JBUI.Borders.empty(6, 10));
      code.add(editor.getComponent(), BorderLayout.CENTER);
      panel = codePanel(lang, links, code);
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

    /** 다 받은 코드에만 링크를 보인다. */
    @Override
    public void done() {
      closed = true;
      links.setVisible(true);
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

  /** 위에서 아래로, 폭은 모두 채우고 높이는 그 폭에서 필요한 만큼. 안 보이는 것은 건너뛴다. */
  private record Stack(int gap) implements LayoutManager {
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
