package local.bootservers.wordread;

import local.bootservers.BootServersBundle;
import local.bootservers.lambda.LambdaBench;
import local.bootservers.lambda.LambdaBenchDialog;
import local.bootservers.ui.DialogSize;
import local.bootservers.ui.ListTitle;
import local.bootservers.wordread.WordReadExamples.Example;
import local.bootservers.wordread.WordReadExamples.Sample;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.editor.colors.EditorColorsManager;
import com.intellij.openapi.editor.colors.EditorFontType;
import com.intellij.openapi.editor.highlighter.EditorHighlighterFactory;
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.fileTypes.FileTypeManager;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.text.HtmlChunk;
import com.intellij.testFramework.LightVirtualFile;
import com.intellij.ui.ColoredListCellRenderer;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.EditorTextField;
import com.intellij.ui.JBColor;
import com.intellij.ui.OnePixelSplitter;
import com.intellij.ui.ScrollPaneFactory;
import com.intellij.ui.SearchTextField;
import com.intellij.ui.SimpleTextAttributes;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBList;
import com.intellij.ui.components.JBTabbedPane;
import com.intellij.ui.components.JBTextArea;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBInsets;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.KeyStroke;
import javax.swing.ScrollPaneConstants;
import javax.swing.event.DocumentEvent;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 단어로 읽기 작업대. 모달이 아니라 에디터를 오가며 쓴다. 처음에는 화면의 FIRST_SIZE 비율로 열고, 바꾼 크기는 IntelliJ 가 기억한다.
 * 「예제」 탭: 왼쪽 예제(그룹 · 찾기 · 설명), 가운데 코드, 오른쪽 샘플 파일 위 · 결과 아래. 예제를 고르면 적어 둔 결과를 바로 보이고, 고친 뒤 실행하면
 * 람다 작업대와 같은 JDK · 실행기로 돌린다. 「내 파일로 보기」 탭은 WordReadPickPanel.
 */
public final class WordReadBenchDialog extends DialogWrapper {

    private static final Logger LOG = Logger.getInstance(WordReadBenchDialog.class);
    private static final double FIRST_SIZE = 0.8;
    static final String KEY = "KingGura.WordReadBench.";
    private static final float LEFT_SPLIT = 0.24f;
    private static final float CENTER_SPLIT = 0.55f;
    private static final float SAMPLE_SPLIT = 0.45f;
    static final int PADDING = 6;
    private static final int EXAMPLE_TAB = 0;
    private static final int PICK_TAB = 1;
    private static final String JAVA_EXTENSION = "java";
    private static final String RUN_SHORTCUT = "control ENTER";
    static final Color ERROR_COLOR = JBColor.namedColor("Label.errorForeground", new JBColor(0xC7222D, 0xFF5261));
    static final Color SUCCESS = JBColor.namedColor("Label.successForeground", new JBColor(0x208A3C, 0x5FB865));

    private final Project project;
    private final List<Example> examples;
    private final WordReadPickPanel pick;
    private final JBTabbedPane tabs = new JBTabbedPane();
    private final EditorTextField code;
    private final ComboBox<String> groupBox = new ComboBox<>();
    private final SearchTextField search = new SearchTextField(false);
    private final JBList<Example> list = new JBList<>() {
        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }
    };
    private final JBTextArea description = textArea(JBFont.label(), false);
    private final ComboBox<String> sampleBox = new ComboBox<>();
    private final JBTextArea sampleText = textArea(editorFont(), true);
    private final JBTextArea output = textArea(editorFont(), false);
    private final JBLabel status = new JBLabel();
    /** 화면의 샘플 파일(고친 내용 포함). 이름 순서는 예제에 적힌 순서. */
    private final Map<String, Sample> samples = new LinkedHashMap<>();
    private final Action runAction = action(BootServersBundle.message("wordread.run"), this::runTab);
    private final Action stopAction = action(BootServersBundle.message("wordread.stop"), this::stop);
    private final Action copyAction = action(BootServersBundle.message("wordread.copy"), () -> copy(false));
    private final Action copyClassAction = action(BootServersBundle.message("wordread.copy.class"), () -> copy(true));
    private @Nullable String shownSample;
    private boolean filling;
    private @Nullable Example shownExample;
    private @Nullable LambdaBench.Run running;
    /** 도는 동안 예제를 바꿨으면 끝난 결과를 버린다. */
    private boolean stale;

    /** 작업대를 연다. selected 는 에디터에서 고른 텍스트, file 은 열어 둔 로그 · txt 경로(없으면 null). 있으면 「내 파일로 보기」 로 연다. */
    public static void open(Project project, @Nullable String selected, @Nullable String file) {
        List<Example> examples;
        try {
            examples = WordReadExamples.load();
        } catch (IOException | IllegalArgumentException e) {
            LOG.warn(e);
            examples = List.of();
        }
        new WordReadBenchDialog(project, examples, selected, file).show();
    }

    private WordReadBenchDialog(Project project, List<Example> examples, @Nullable String selected, @Nullable String file) {
        super(project, null, true, IdeModalityType.MODELESS);
        this.project = project;
        this.examples = examples;
        code = javaField(project);
        code.setPlaceholder(BootServersBundle.message("wordread.code.empty"));
        code.setShowPlaceholderWhenFocused(true);
        pick = new WordReadPickPanel(project, getDisposable());
        setTitle(BootServersBundle.message("wordread.title"));
        setModal(false);
        getCancelAction().putValue(Action.NAME, BootServersBundle.message("wordread.close"));
        stopAction.setEnabled(false);
        init();
        if (examples.isEmpty()) {
            setStatus(BootServersBundle.message("wordread.examples.failed"), ERROR_COLOR);
        } else {
            list.setSelectedIndex(0);
        }
        boolean picked = selected != null && !selected.isBlank();
        if (picked || file != null) {
            pick.fill(picked ? selected : null, picked ? null : file);
            tabs.setSelectedIndex(PICK_TAB);
        }
    }

    @Override
    protected @Nullable String getDimensionServiceKey() {
        return KEY + "size";
    }

    @Override
    public Dimension getInitialSize() {
        return DialogSize.ofScreen(FIRST_SIZE, FIRST_SIZE);
    }

    @Override
    protected Action @NotNull [] createLeftSideActions() {
        return new Action[]{runAction, stopAction, copyAction, copyClassAction};
    }

    @Override
    protected Action @NotNull [] createActions() {
        return new Action[]{getCancelAction()};
    }

    /** 실행은 파란 버튼으로 보이되 Enter 기본 버튼으로 두지 않는다(코드 · 샘플 파일 영역에서 Enter 가 줄바꿈이 되게). */
    @Override
    protected JButton createJButtonForAction(Action action) {
        JButton b = super.createJButtonForAction(action);
        if (action == runAction) {
            b.putClientProperty(com.intellij.ide.ui.laf.darcula.ui.DarculaButtonUI.DEFAULT_STYLE_KEY, true);
        }
        return b;
    }

    @Override
    protected @NotNull JComponent createCenterPanel() {
        OnePixelSplitter right = splitter(true, SAMPLE_SPLIT, "sampleSplit", samplePanel(), resultPanel());
        OnePixelSplitter center = splitter(false, CENTER_SPLIT, "centerSplit",
                column(label(BootServersBundle.message("wordread.code")), null, code), right);
        OnePixelSplitter main = splitter(false, LEFT_SPLIT, "leftSplit",
                column(label(BootServersBundle.message("wordread.examples")), null, examplePanel()), center);
        tabs.setTabComponentInsets(JBInsets.emptyInsets());
        tabs.addTab(BootServersBundle.message("wordread.tab.examples"), main);
        tabs.addTab(BootServersBundle.message("wordread.tab.pick"), pick.component());
        tabs.addChangeListener(e -> stopAction.setEnabled(running != null && tabs.getSelectedIndex() == EXAMPLE_TAB));
        JPanel root = new JPanel(new BorderLayout()) {
            @Override
            public Dimension getMinimumSize() {
                return new Dimension(0, 0);
            }
        };
        root.add(tabs, BorderLayout.CENTER);
        // 대화창의 Ctrl+Enter 는 IntelliJ 가 액션 단축키로 넘기지 않아 Swing 키로 받는다
        root.registerKeyboardAction(e -> runTab(), KeyStroke.getKeyStroke(RUN_SHORTCUT), JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);
        Disposer.register(getDisposable(), this::stop);
        return root;
    }

    private JComponent examplePanel() {
        String all = BootServersBundle.message("wordread.groups.all", examples.size());
        Map<String, Integer> counts = new LinkedHashMap<>();
        Map<Example, String> haystacks = new java.util.IdentityHashMap<>();
        for (Example e : examples) {
            counts.merge(e.group(), 1, Integer::sum);
            haystacks.put(e, (e.group() + " " + e.title() + " " + e.description() + " " + e.code()).toLowerCase(Locale.ROOT));
        }
        List<String> groups = new ArrayList<>(counts.keySet());
        groupBox.addItem(all);
        for (Map.Entry<String, Integer> e : counts.entrySet()) {
            groupBox.addItem(e.getKey() + " (" + e.getValue() + ")");
        }
        groupBox.setSwingPopup(false);
        groupBox.addActionListener(e -> filter(groups, haystacks));
        list.setListData(examples.toArray(new Example[0]));
        list.setCellRenderer(new ColoredListCellRenderer<>() {
            @Override
            protected void customizeCellRenderer(@NotNull JList<? extends Example> l, Example e, int index, boolean selected, boolean focus) {
                append(ListTitle.fit(l, this, e.title(), ""));
                if (groupBox.getSelectedIndex() <= 0) {
                    append("  " + e.group(), SimpleTextAttributes.GRAYED_ATTRIBUTES);
                }
                setToolTipText(e.title());
            }
        });
        list.getEmptyText().setText(BootServersBundle.message("wordread.examples.none"));
        list.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && !filling) {
                useExample(list.getSelectedValue());
            }
        });
        search.getTextEditor().getEmptyText().setText(BootServersBundle.message("wordread.examples.search"));
        search.addDocumentListener(new DocumentAdapter() {
            @Override
            protected void textChanged(@NotNull DocumentEvent e) {
                filter(groups, haystacks);
            }
        });
        description.setBorder(JBUI.Borders.compound(JBUI.Borders.customLineTop(JBColor.border()), JBUI.Borders.empty(PADDING)));
        description.setOpaque(false);
        JPanel north = new JPanel(new BorderLayout(0, JBUI.scale(4)));
        north.add(groupBox, BorderLayout.NORTH);
        north.add(search, BorderLayout.SOUTH);
        JPanel panel = new JPanel(new BorderLayout(0, JBUI.scale(4)));
        panel.add(north, BorderLayout.NORTH);
        JScrollPane scroll = ScrollPaneFactory.createScrollPane(list, true);
        scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        panel.add(scroll, BorderLayout.CENTER);
        panel.add(description, BorderLayout.SOUTH);
        panel.setBorder(JBUI.Borders.empty(PADDING));
        return panel;
    }

    /** 고른 그룹에서, 띄어 쓴 단어를 모두 담은 예제만 남긴다(대소문자 무시). */
    private void filter(List<String> groups, Map<Example, String> haystacks) {
        String[] words = search.getText().strip().toLowerCase(Locale.ROOT).split("\\s+");
        int group = groupBox.getSelectedIndex() - 1;
        Example keep = list.getSelectedValue();
        List<Example> shown = new ArrayList<>();
        for (Example e : examples) {
            boolean match = group < 0 || groups.get(group).equals(e.group());
            for (String w : words) {
                match &= haystacks.get(e).contains(w);
            }
            if (match) {
                shown.add(e);
            }
        }
        // 목록을 바꾸는 동안 선택이 풀렸다 다시 잡혀도 고친 코드를 예제로 덮지 않게 한다
        filling = true;
        try {
            list.setListData(shown.toArray(new Example[0]));
            if (keep != null && shown.contains(keep)) {
                list.setSelectedValue(keep, true);
            }
        } finally {
            filling = false;
        }
    }

    private JComponent samplePanel() {
        sampleBox.setSwingPopup(false);
        sampleBox.addActionListener(e -> {
            if (!filling) {
                keepSample();
                showSample((String) sampleBox.getSelectedItem());
            }
        });
        JPanel panel = new JPanel(new BorderLayout());
        panel.add(sampleBox, BorderLayout.NORTH);
        panel.add(ScrollPaneFactory.createScrollPane(sampleText, true), BorderLayout.CENTER);
        return column(label(BootServersBundle.message("wordread.samples")), null, panel);
    }

    private JComponent resultPanel() {
        output.getEmptyText().setText(BootServersBundle.message("wordread.output.empty"));
        status.setAllowAutoWrapping(true);
        status.setBorder(JBUI.Borders.compound(JBUI.Borders.customLineTop(JBColor.border()), JBUI.Borders.empty(PADDING)));
        JPanel panel = new JPanel(new BorderLayout());
        panel.add(ScrollPaneFactory.createScrollPane(output, true), BorderLayout.CENTER);
        panel.add(status, BorderLayout.SOUTH);
        return column(label(BootServersBundle.message("wordread.result")), null, panel);
    }

    /** 영역 하나: 머리줄(왼쪽 west, 오른쪽 east) 아래 밑줄 한 줄, 그 아래 본문. 다른 작업대와 같은 모양이다. */
    static JComponent column(JComponent west, @Nullable JComponent east, JComponent body) {
        JPanel head = new JPanel(new BorderLayout(JBUI.scale(PADDING), 0));
        head.add(west, east == null ? BorderLayout.WEST : BorderLayout.CENTER);
        if (east != null) {
            head.add(east, BorderLayout.EAST);
        }
        head.setBorder(JBUI.Borders.compound(JBUI.Borders.customLineBottom(JBColor.border()), JBUI.Borders.empty(PADDING / 2, PADDING)));
        JPanel panel = new JPanel(new BorderLayout());
        panel.add(head, BorderLayout.NORTH);
        panel.add(body, BorderLayout.CENTER);
        return panel;
    }

    static JBLabel label(String text) {
        JBLabel label = new JBLabel(text);
        label.setToolTipText(text);
        label.setForeground(UIUtil.getContextHelpForeground());
        return label;
    }

    static OnePixelSplitter splitter(boolean vertical, float proportion, String key, JComponent first, JComponent second) {
        OnePixelSplitter s = new OnePixelSplitter(vertical, proportion);
        s.setSplitterProportionKey(KEY + key);
        s.setHonorComponentsMinimumSize(false);
        s.setFirstComponent(first);
        s.setSecondComponent(second);
        return s;
    }

    static Font editorFont() {
        return UIUtil.getFontWithFallback(EditorColorsManager.getInstance().getGlobalScheme().getFont(EditorFontType.PLAIN));
    }

    /** 문장이면 줄을 접고, 로그 · 결과(에디터 글꼴)는 접지 않는다. */
    static JBTextArea textArea(Font font, boolean editable) {
        JBTextArea area = new JBTextArea();
        area.setFont(font);
        area.setEditable(editable);
        boolean sentence = font.equals(JBFont.label());
        area.setLineWrap(sentence);
        area.setWrapStyleWord(sentence);
        area.setBorder(JBUI.Borders.empty(PADDING));
        area.getEmptyText().setFont(JBFont.label());
        return area;
    }

    /** 자바 색을 입힌 코드 영역. 문서에 PSI 가 없어 빨간 줄(오류 검사)은 없고 문자 색만 입힌다. */
    static EditorTextField javaField(Project project) {
        FileType type = FileTypeManager.getInstance().getFileTypeByExtension(JAVA_EXTENSION);
        Document document = EditorFactory.getInstance().createDocument("");
        EditorTextField field = new EditorTextField(document, project, type, false, false);
        field.setFontInheritedFromLAF(false);
        field.addSettingsProvider(e -> {
            e.setVerticalScrollbarVisible(true);
            e.setHorizontalScrollbarVisible(true);
            e.getSettings().setLineNumbersShown(true);
            e.getSettings().setFoldingOutlineShown(false);
            e.getSettings().setAdditionalLinesCount(0);
            e.getContentComponent().setBorder(JBUI.Borders.empty(PADDING));
            e.setBorder(JBUI.Borders.empty());
            e.setHighlighter(EditorHighlighterFactory.getInstance().createEditorHighlighter(project,
                    new LightVirtualFile("코드." + JAVA_EXTENSION, type, "")));
        });
        field.setBorder(JBUI.Borders.empty());
        return field;
    }

    /** 예제를 고르면 채우고 적어 둔 결과를 보인다(점검에서 실제로 돌려 확인한 결과라 다시 돌리지 않는다). */
    private void useExample(@Nullable Example e) {
        if (e == null || e == shownExample) {
            return;
        }
        shownExample = e;
        if (running != null) {
            stale = true;
            stop();
        }
        description.setText(e.title() + "\n" + e.description());
        code.setText(e.code());
        samples.clear();
        for (Sample s : e.samples()) {
            samples.put(s.name(), s);
        }
        filling = true;
        try {
            sampleBox.removeAllItems();
            for (String name : samples.keySet()) {
                sampleBox.addItem(name);
            }
        } finally {
            filling = false;
        }
        showSample(e.samples().get(0).name());
        output.setText(e.result());
        output.setCaretPosition(0);
        setStatus(BootServersBundle.message("wordread.status.stored"), UIUtil.getContextHelpForeground());
    }

    /** 고친 샘플 내용을 담아 둔다. */
    private void keepSample() {
        if (shownSample != null && samples.containsKey(shownSample)) {
            Sample old = samples.get(shownSample);
            samples.put(shownSample, new Sample(old.name(), old.charset(), sampleText.getText()));
        }
    }

    private void showSample(@Nullable String name) {
        shownSample = name;
        sampleText.setText(name == null ? "" : samples.get(name).text());
        sampleText.setCaretPosition(0);
    }

    private void runTab() {
        if (tabs.getSelectedIndex() == PICK_TAB) {
            pick.refresh();
        } else {
            run();
        }
    }

    /** 풀 스레드에서 돌리고 결과를 창에 놓는다. 창을 닫으면 stop() 이 끊는다. */
    private void run() {
        if (running != null) {
            return;
        }
        String codeText = code.getText();
        if (codeText.isBlank()) {
            setStatus(BootServersBundle.message("wordread.code.missing"), ERROR_COLOR);
            return;
        }
        LambdaBenchDialog.Jdk jdk = LambdaBenchDialog.findJdk(project);
        if (jdk == null) {
            setStatus(BootServersBundle.message("wordread.jdk.missing", LambdaBench.MIN_FEATURE), ERROR_COLOR);
            return;
        }
        keepSample();
        List<Sample> files = List.copyOf(samples.values());
        LambdaBench.Run run = new LambdaBench.Run();
        running = run;
        stale = false;
        runAction.setEnabled(false);
        stopAction.setEnabled(true);
        setStatus(BootServersBundle.message("wordread.running"), UIUtil.getContextHelpForeground());
        ModalityState modality = ModalityState.stateForComponent(getContentPanel());
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            WordReadBench.Output result = null;
            String failure = null;
            try {
                result = WordReadBench.run(run, jdk.java(), codeText, files);
            } catch (IOException | RuntimeException e) {
                LOG.warn(e);
                failure = e.getMessage() == null ? e.toString() : e.getMessage();
            }
            WordReadBench.Output done = result;
            String error = failure;
            ApplicationManager.getApplication().invokeLater(() -> finished(done, error), modality);
        });
    }

    private void stop() {
        LambdaBench.Run run = running;
        if (run != null) {
            run.stop();
        }
    }

    private void finished(@Nullable WordReadBench.Output o, @Nullable String failure) {
        running = null;
        if (isDisposed()) {
            return;
        }
        runAction.setEnabled(true);
        stopAction.setEnabled(false);
        if (stale) {
            return;
        }
        if (o == null) {
            setStatus(BootServersBundle.message("wordread.start.failed", failure), ERROR_COLOR);
            return;
        }
        output.setText(o.text());
        output.setCaretPosition(0);
        LambdaBench.Result r = o.result();
        String seconds = String.format(Locale.ROOT, "%.2f", r.elapsedMs() / 1000.0);
        if (r.timedOut()) {
            setStatus(BootServersBundle.message("wordread.status.timeout", LambdaBench.TIMEOUT_MS / 1000), ERROR_COLOR);
        } else if (r.truncated()) {
            setStatus(BootServersBundle.message("wordread.status.truncated"), ERROR_COLOR);
        } else if (r.cancelled()) {
            setStatus(BootServersBundle.message("wordread.status.stopped"), ERROR_COLOR);
        } else if (!r.compiled()) {
            setStatus(BootServersBundle.message("wordread.status.compile", seconds), ERROR_COLOR);
        } else if (r.failed()) {
            setStatus(BootServersBundle.message("wordread.status.error", seconds), ERROR_COLOR);
        } else {
            setStatus(BootServersBundle.message("wordread.status.ok", seconds), SUCCESS);
        }
    }

    /** 지금 탭의 코드를 복사한다. whole 이면 import 와 main 까지 넣은 클래스로. */
    private void copy(boolean whole) {
        boolean picking = tabs.getSelectedIndex() == PICK_TAB;
        String text = picking ? pick.code() : code.getText();
        if (text.isBlank()) {
            String missing = BootServersBundle.message("wordread.code.missing");
            if (picking) {
                pick.setStatus(missing, ERROR_COLOR);
            } else {
                setStatus(missing, ERROR_COLOR);
            }
            return;
        }
        CopyPasteManager.getInstance().setContents(new StringSelection(whole ? WordReadBench.classText(text) : text));
        String copied = BootServersBundle.message(whole ? "wordread.copied.class" : "wordread.copied");
        if (picking) {
            pick.setStatus(copied, UIUtil.getContextHelpForeground());
        } else {
            setStatus(copied, UIUtil.getContextHelpForeground());
        }
    }

    private void setStatus(String text, Color color) {
        status.setForeground(color);
        status.setText(wrapped(text));
    }

    /** 영역이 좁으면 줄을 바꿔 다 보이게(JBLabel 은 HTML 문자열만 접는다). */
    static String wrapped(String text) {
        return HtmlChunk.text(text).wrapWith(HtmlChunk.html()).toString();
    }

    private static Action action(String name, Runnable body) {
        return new AbstractAction(name) {
            @Override
            public void actionPerformed(ActionEvent e) {
                body.run();
            }
        };
    }
}
