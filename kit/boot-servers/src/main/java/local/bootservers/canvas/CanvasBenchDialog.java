package local.bootservers.canvas;

import local.bootservers.BootServersBundle;
import local.bootservers.canvas.CanvasExamples.Example;
import local.bootservers.canvas.CanvasExamples.Knob;
import local.bootservers.css.CssExamples;
import local.bootservers.ui.BenchUi;
import local.bootservers.ui.DialogSize;

import com.intellij.ide.BrowserUtil;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.application.PathManager;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.colors.CodeInsightColors;
import com.intellij.openapi.editor.event.DocumentListener;
import com.intellij.openapi.editor.markup.HighlighterLayer;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.vfs.ReadonlyStatusHandler;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.ui.ClientProperty;
import com.intellij.ui.ColoredTreeCellRenderer;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.EditorTextField;
import com.intellij.ui.JBColor;
import com.intellij.ui.ScrollPaneFactory;
import com.intellij.ui.SearchTextField;
import com.intellij.ui.SimpleTextAttributes;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBTextArea;
import com.intellij.ui.components.JBTextField;
import com.intellij.ui.components.TextComponentEmptyText;
import com.intellij.ui.render.RenderingHelper;
import com.intellij.ui.treeStructure.Tree;
import com.intellij.util.Alarm;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import com.intellij.util.ui.WrapLayout;
import com.intellij.util.ui.tree.TreeUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.JTree;
import javax.swing.KeyStroke;
import javax.swing.ScrollPaneConstants;
import javax.swing.event.DocumentEvent;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import javax.swing.tree.TreeSelectionModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** 「캔버스 작업대」. 왼쪽에서 예제를 고르면 가운데에 코드, 오른쪽에 실제로 도는 화면이 나온다. 고른 예제 하나만 돈다. */
final class CanvasBenchDialog extends DialogWrapper {

    private static final Logger LOG = Logger.getInstance(CanvasBenchDialog.class);
    private static final String KEY = "moa.canvas.";
    private static final String LAST_KEY = KEY + "last";
    private static final String TEMP_FILE = "moa-canvas.html";
    private static final float FIRST_SIZE = 0.85f;
    private static final float TREE_SPLIT = 0.2f;
    private static final float CODE_SPLIT = 0.42f;
    private static final String RUN_SHORTCUT = "control ENTER";
    /** 목록을 훑는 동안에는 돌리지 않게, 고른 뒤 이만큼 머물면 돌린다. */
    private static final int SHOW_MS = 150;
    /** 코드를 고치다 이만큼 멈추면 다시 돌린다. */
    private static final int EDIT_MS = 700;

    private final Project project;
    private final Alarm alarm;
    private final SearchTextField search = new SearchTextField(false);
    private final Tree tree = new Tree(new DefaultTreeModel(new DefaultMutableTreeNode()));
    private final JBLabel count = BenchUi.label(" ");
    private final JBLabel title = new JBLabel();
    private final JBTextArea about = BenchUi.textArea(JBFont.label(), false);
    private final EditorTextField code;
    private final CanvasPreview preview;
    private final JPanel knobs = new JPanel(new GridBagLayout());
    private final JBLabel status = new JBLabel(" ");
    private final Action runAction = action("canvas.run", this::run);
    private final Action stopAction = action("canvas.stop", this::stop);
    private final Action resetAction = action("canvas.reset", this::reset);
    private final Action browseAction = action("canvas.browse", this::browse);
    private final Action insertAction = action("canvas.insert", this::insert);
    /** 고친 코드. 다른 예제를 보고 와도 남는다. */
    private final Map<Example, String> edited = new HashMap<>();

    private List<Example> examples = List.of();
    private @Nullable Example shown;
    private boolean selecting;
    /** 창이 코드를 바꾸는 중. 사용자가 고친 것과 가른다. */
    private boolean filling;

    CanvasBenchDialog(Project project) {
        super(project, null, true, IdeModalityType.MODELESS);
        this.project = project;
        alarm = new Alarm(Alarm.ThreadToUse.SWING_THREAD, getDisposable());
        code = BenchUi.codeField(project, "js", "");
        ModalityState modality = ModalityState.any();
        preview = new CanvasPreview(getDisposable(), (line, message) ->
                ApplicationManager.getApplication().invokeLater(() -> failed(line, message), modality),
                path -> ApplicationManager.getApplication().invokeLater(() ->
                        setStatus(BootServersBundle.message("canvas.saved", path), UIUtil.getContextHelpForeground()), modality));
        setTitle(BootServersBundle.message("canvas.title"));
        getCancelAction().putValue(Action.NAME, BootServersBundle.message("example.close"));
        init();
        enableActions(false);
        load();
    }

    @Override
    protected String getDimensionServiceKey() {
        return KEY + "size";
    }

    @Override
    public Dimension getInitialSize() {
        return DialogSize.ofScreen(FIRST_SIZE, FIRST_SIZE);
    }

    @Override
    public JComponent getPreferredFocusedComponent() {
        return search.getTextEditor();
    }

    @Override
    protected Action @NotNull [] createLeftSideActions() {
        return new Action[]{runAction, stopAction, resetAction, browseAction};
    }

    @Override
    protected Action @NotNull [] createActions() {
        return new Action[]{insertAction, getCancelAction()};
    }

    private void enableActions(boolean on) {
        runAction.setEnabled(on && preview.supported());
        stopAction.setEnabled(on && preview.supported());
        browseAction.setEnabled(on);
        insertAction.setEnabled(on);
        resetAction.setEnabled(on && !code.getText().equals(shown.code()));
    }

    @Override
    protected @NotNull JComponent createCenterPanel() {
        JPanel run = new JPanel(new BorderLayout());
        run.add(preview.component(), BorderLayout.CENTER);
        run.add(knobs, BorderLayout.SOUTH);
        JPanel right = new JPanel(new BorderLayout());
        right.add(headPanel(), BorderLayout.NORTH);
        right.add(BenchUi.splitter(false, CODE_SPLIT, KEY + "codeSplit", code, run), BorderLayout.CENTER);
        status.setBorder(JBUI.Borders.compound(JBUI.Borders.customLineTop(JBColor.border()), JBUI.Borders.empty(BenchUi.PADDING)));
        right.add(status, BorderLayout.SOUTH);
        code.addDocumentListener(new DocumentListener() {
            @Override
            public void documentChanged(@NotNull com.intellij.openapi.editor.event.DocumentEvent e) {
                changed();
            }
        });
        JComponent root = BenchUi.splitter(false, TREE_SPLIT, KEY + "treeSplit", treePanel(), right);
        // 대화창의 Ctrl+Enter 는 IntelliJ 가 액션 단축키로 넘기지 않아 Swing 키로 받는다
        root.registerKeyboardAction(e -> run(), KeyStroke.getKeyStroke(RUN_SHORTCUT), JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);
        // 칸마다의 최소 폭이 더해져 작은 화면보다 창이 넓어지지 않게 한다
        JPanel whole = new JPanel(new BorderLayout());
        whole.add(root, BorderLayout.CENTER);
        whole.setMinimumSize(JBUI.emptySize());
        return whole;
    }

    private JComponent treePanel() {
        search.getTextEditor().getEmptyText().setText(BootServersBundle.message("canvas.search"));
        search.getTextEditor().putClientProperty(TextComponentEmptyText.STATUS_VISIBLE_FUNCTION, (Predicate<JBTextField>) f -> f.getText().isEmpty());
        search.addDocumentListener(new DocumentAdapter() {
            @Override
            protected void textChanged(@NotNull DocumentEvent e) {
                showTree();
            }
        });
        search.getTextEditor().addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_ENTER && !e.isControlDown()) {
                    selectFirst();
                    e.consume();
                } else if (e.getKeyCode() == KeyEvent.VK_DOWN) {
                    tree.requestFocusInWindow();
                    if (tree.isSelectionEmpty()) {
                        tree.setSelectionRow(0);
                    }
                    e.consume();
                }
            }
        });
        ClientProperty.put(tree, RenderingHelper.SHRINK_LONG_RENDERER, true);
        tree.setRootVisible(false);
        tree.setShowsRootHandles(true);
        tree.getSelectionModel().setSelectionMode(TreeSelectionModel.SINGLE_TREE_SELECTION);
        tree.getEmptyText().setText(BootServersBundle.message("example.loading"));
        tree.setCellRenderer(new ColoredTreeCellRenderer() {
            @Override
            public void customizeCellRenderer(@NotNull JTree t, Object value, boolean selected, boolean expanded, boolean leaf, int row, boolean focus) {
                DefaultMutableTreeNode node = (DefaultMutableTreeNode) value;
                append(String.valueOf(node.getUserObject()));
                setToolTipText(node.getUserObject() instanceof Example e ? e.description() : null);
                if (!(node.getUserObject() instanceof Example) && node.getParent() != null) {
                    append("  " + node.getChildCount(), SimpleTextAttributes.GRAYED_ATTRIBUTES);
                }
            }
        });
        tree.addTreeSelectionListener(e -> {
            if (!selecting && tree.getLastSelectedPathComponent() instanceof DefaultMutableTreeNode n
                    && n.getUserObject() instanceof Example example && example != shown) {
                show(example);
            }
        });
        JPanel top = new JPanel(new BorderLayout());
        top.add(search, BorderLayout.CENTER);
        top.add(count, BorderLayout.EAST);
        count.setBorder(JBUI.Borders.emptyRight(BenchUi.PADDING));
        top.setBorder(JBUI.Borders.customLineBottom(JBColor.border()));
        JPanel panel = new JPanel(new BorderLayout());
        panel.add(top, BorderLayout.NORTH);
        JScrollPane scroll = ScrollPaneFactory.createScrollPane(tree, true);
        scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        panel.add(scroll, BorderLayout.CENTER);
        return panel;
    }

    private JComponent headPanel() {
        title.setFont(JBFont.h4());
        about.setOpaque(false);
        about.setBorder(JBUI.Borders.emptyTop(BenchUi.PADDING / 2));
        JPanel copies = new JPanel(new WrapLayout(FlowLayout.LEFT, JBUI.scale(BenchUi.PADDING * 2), JBUI.scale(BenchUi.PADDING / 2)));
        copies.add(BenchUi.label(BootServersBundle.message("canvas.copy")));
        copies.add(copyLink("JavaScript", () -> code.getText()));
        copies.add(copyLink("HTML", () -> CanvasExamples.html(shown.title(), code.getText())));
        copies.add(copyLink("Vue", () -> CanvasExamples.vue(code.getText())));
        copies.add(copyLink("React", () -> CanvasExamples.react(code.getText())));
        JPanel text = new JPanel(new BorderLayout());
        text.add(title, BorderLayout.NORTH);
        text.add(about, BorderLayout.CENTER);
        text.setBorder(JBUI.Borders.empty(BenchUi.PADDING, BenchUi.PADDING * 2, 0, BenchUi.PADDING * 2));
        JPanel head = new JPanel(new BorderLayout());
        head.add(text, BorderLayout.CENTER);
        head.add(copies, BorderLayout.SOUTH);
        head.setBorder(JBUI.Borders.customLineBottom(JBColor.border()));
        return head;
    }

    private ActionLink copyLink(String name, Supplier<String> text) {
        return new ActionLink(name, e -> {
            if (shown != null) {
                CopyPasteManager.getInstance().setContents(new StringSelection(text.get()));
                setStatus(BootServersBundle.message("example.copied", name), UIUtil.getContextHelpForeground());
            }
        });
    }

    /** 예제 파일은 풀 스레드에서 읽는다. */
    private void load() {
        ModalityState modality = ModalityState.stateForComponent(getContentPanel());
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            try {
                List<Example> all = CanvasExamples.load();
                ApplicationManager.getApplication().invokeLater(() -> loaded(all), modality);
            } catch (IOException | RuntimeException e) {
                LOG.warn(e);
                ApplicationManager.getApplication().invokeLater(() ->
                        setStatus(BootServersBundle.message("example.load.failed", String.valueOf(e.getMessage())), BenchUi.ERROR), modality);
            }
        });
    }

    private void loaded(List<Example> all) {
        if (isDisposed()) {
            return;
        }
        examples = all;
        tree.getEmptyText().setText(BootServersBundle.message("example.none"));
        showTree();
        if (!search.getText().isBlank()) {
            selectFirst();
            return;
        }
        String last = PropertiesComponent.getInstance().getValue(LAST_KEY, "");
        DefaultMutableTreeNode open = null;
        DefaultMutableTreeNode node = root();
        while ((node = node.getNextNode()) != null) {
            if (node.getUserObject() instanceof Example e && (open == null || e.title().equals(last))) {
                open = node;
            }
        }
        if (open != null) {
            select(open);
        }
    }

    private DefaultMutableTreeNode root() {
        return (DefaultMutableTreeNode) tree.getModel().getRoot();
    }

    private void showTree() {
        List<Example> found = CanvasExamples.find(examples, search.getText());
        Map<String, DefaultMutableTreeNode> groups = new HashMap<>();
        DefaultMutableTreeNode root = new DefaultMutableTreeNode();
        DefaultMutableTreeNode keep = null;
        for (Example e : found) {
            DefaultMutableTreeNode group = groups.get(e.group());
            if (group == null) {
                group = new DefaultMutableTreeNode(e.group());
                groups.put(e.group(), group);
                root.add(group);
            }
            DefaultMutableTreeNode node = new DefaultMutableTreeNode(e);
            group.add(node);
            keep = e == shown ? node : keep;
        }
        selecting = true;
        try {
            tree.setModel(new DefaultTreeModel(root));
            if (!search.getText().isBlank()) {
                TreeUtil.expandAll(tree);
            }
            if (keep != null) {
                select(keep);
            }
        } finally {
            selecting = false;
        }
        count.setText(examples.isEmpty() ? " " : BootServersBundle.message("example.count", found.size()));
    }

    private void select(DefaultMutableTreeNode node) {
        TreePath path = new TreePath(node.getPath());
        tree.expandPath(path.getParentPath());
        tree.setSelectionPath(path);
        tree.scrollPathToVisible(path);
    }

    private void selectFirst() {
        DefaultMutableTreeNode node = root();
        while ((node = node.getNextNode()) != null) {
            if (node.getUserObject() instanceof Example) {
                select(node);
                return;
            }
        }
    }

    private void show(Example example) {
        shown = example;
        PropertiesComponent.getInstance().setValue(LAST_KEY, example.title());
        title.setText(example.title());
        about.setText(example.description());
        fill(edited.getOrDefault(example, example.code()));
        showKnobs();
        later(SHOW_MS);
    }

    private void fill(String text) {
        filling = true;
        try {
            code.setText(text);
        } finally {
            filling = false;
        }
        code.setCaretPosition(0);
        Editor editor = code.getEditor();
        if (editor != null) {
            editor.getScrollingModel().scrollVertically(0);
        }
        enableActions(true);
    }

    /** 코드가 바뀔 때마다. 사용자가 고친 것이면 슬라이더를 코드에 맞추고 잠시 뒤 다시 돌린다. */
    private void changed() {
        if (shown == null || filling) {
            return;
        }
        remember();
        showKnobs();
        later(EDIT_MS);
    }

    private void remember() {
        if (code.getText().equals(shown.code())) {
            edited.remove(shown);
        } else {
            edited.put(shown, code.getText());
        }
        enableActions(true);
    }

    private void later(int ms) {
        alarm.cancelAllRequests();
        alarm.addRequest(this::run, ms);
    }

    private void run() {
        alarm.cancelAllRequests();
        if (shown == null) {
            return;
        }
        if (code.getEditor() != null) {
            code.getEditor().getMarkupModel().removeAllHighlighters();
        }
        setStatus(BootServersBundle.message(preview.supported() ? "canvas.ready" : "canvas.no.jcef"), UIUtil.getContextHelpForeground());
        preview.show(CanvasExamples.html(shown.title(), code.getText()));
    }

    private void stop() {
        alarm.cancelAllRequests();
        preview.stop();
        setStatus(BootServersBundle.message("canvas.stopped"), UIUtil.getContextHelpForeground());
    }

    private void failed(int line, String message) {
        if (isDisposed()) {
            return;
        }
        Editor editor = code.getEditor();
        boolean inCode = editor != null && line >= 0 && line < editor.getDocument().getLineCount();
        setStatus(inCode ? BootServersBundle.message("canvas.error.line", line + 1, message) : message, BenchUi.ERROR);
        if (inCode) {
            editor.getMarkupModel().removeAllHighlighters();
            editor.getMarkupModel().addLineHighlighter(CodeInsightColors.ERRORS_ATTRIBUTES, line, HighlighterLayer.ERROR);
        }
    }

    private void reset() {
        if (shown != null) {
            edited.remove(shown);
            fill(shown.code());
            showKnobs();
            run();
        }
    }

    /* ---------- 슬라이더 ---------- */

    private void showKnobs() {
        knobs.removeAll();
        GridBagConstraints c = new GridBagConstraints();
        c.gridy = 0;
        c.insets = JBUI.insets(1, BenchUi.PADDING);
        for (Knob k : shown.knobs()) {
            String value = CanvasExamples.valueOf(code.getText(), k.key());
            if (value == null || k.isRange() && !value.matches(CanvasExamples.NUMBER)) {
                continue;
            }
            JBLabel now = new JBLabel(k.isRange() ? value : "");
            JComponent field = k.isRange() ? slider(k, value, now) : textField(k, value);
            JBLabel label = BenchUi.label(k.label());
            label.setLabelFor(field);
            add(label, c, 0, 0);
            add(field, c, 1, 1);
            add(now, c, 2, 0);
            c.gridy++;
        }
        knobs.setBorder(knobs.getComponentCount() == 0 ? null
                : JBUI.Borders.compound(JBUI.Borders.customLineTop(JBColor.border()), JBUI.Borders.empty(BenchUi.PADDING / 2, BenchUi.PADDING)));
        knobs.revalidate();
        knobs.repaint();
    }

    private void add(JComponent component, GridBagConstraints c, int column, double weight) {
        c.gridx = column;
        c.weightx = weight;
        c.fill = weight > 0 ? GridBagConstraints.HORIZONTAL : GridBagConstraints.NONE;
        c.anchor = column == 2 ? GridBagConstraints.EAST : GridBagConstraints.WEST;
        knobs.add(component, c);
    }

    private JComponent slider(Knob k, String value, JBLabel now) {
        int steps = (int) Math.round((k.max() - k.min()) / k.step());
        JSlider slider = new JSlider(0, steps, Math.clamp(Math.round((Double.parseDouble(value) - k.min()) / k.step()), 0, steps));
        slider.addChangeListener(e -> {
            String text = CanvasExamples.stepValue(k, slider.getValue());
            now.setText(text);
            put(k.key(), text);
        });
        return slider;
    }

    private JComponent textField(Knob k, String value) {
        JBTextField field = new JBTextField(value);
        field.getDocument().addDocumentListener(new DocumentAdapter() {
            @Override
            protected void textChanged(@NotNull DocumentEvent e) {
                put(k.key(), CanvasExamples.quoted(field.getText()));
            }
        });
        return field;
    }

    /** 도는 화면과 코드의 option 값을 함께 바꾼다. 예제를 처음부터 다시 돌리지는 않는다. */
    private void put(String key, String value) {
        int[] at = CanvasExamples.valueRange(code.getText(), key);
        if (at == null) {
            return;
        }
        Document document = code.getDocument();
        filling = true;
        try {
            WriteCommandAction.runWriteCommandAction(project, () -> document.replaceString(at[0], at[1], value));
        } finally {
            filling = false;
        }
        remember();
        preview.set(key, value);
    }

    /* ---------- 가져가기 ---------- */

    private void browse() {
        if (shown == null) {
            return;
        }
        String html = CanvasExamples.html(shown.title(), code.getText());
        ModalityState modality = ModalityState.stateForComponent(getContentPanel());
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            try {
                Path file = Path.of(PathManager.getTempPath(), TEMP_FILE);
                Files.createDirectories(file.getParent());
                Files.writeString(file, html);
                BrowserUtil.browse(file);
            } catch (IOException e) {
                LOG.warn(e);
                ApplicationManager.getApplication().invokeLater(() ->
                        setStatus(BootServersBundle.message("canvas.browse.failed", String.valueOf(e.getMessage())), BenchUi.ERROR), modality);
            }
        });
    }

    /** 열린 파일의 확장자에 맞는 모양으로 커서 자리(고른 글이 있으면 그 글 대신)에 넣는다. */
    private void insert() {
        if (shown == null) {
            return;
        }
        Editor editor = FileEditorManager.getInstance(project).getSelectedTextEditor();
        if (editor == null || editor.isDisposed()) {
            setStatus(BootServersBundle.message("css.insert.none"), BenchUi.ERROR);
            return;
        }
        Document document = editor.getDocument();
        if (editor.isViewer() || !ReadonlyStatusHandler.ensureDocumentWritable(project, document)) {
            setStatus(BootServersBundle.message("css.insert.readonly"), BenchUi.ERROR);
            return;
        }
        VirtualFile file = FileDocumentManager.getInstance().getFile(document);
        int from = editor.getSelectionModel().getSelectionStart();
        int to = editor.getSelectionModel().getSelectionEnd();
        boolean empty = new StringBuilder(document.getCharsSequence()).delete(from, to).toString().isBlank();
        String text = CanvasExamples.forFile(file == null ? "" : file.getExtension(), empty, shown.title(), code.getText());
        int lineStart = document.getLineStartOffset(document.getLineNumber(from));
        String indented = CssExamples.indented(text, document.getImmutableCharSequence().subSequence(lineStart, from).toString());
        WriteCommandAction.runWriteCommandAction(project, BootServersBundle.message("canvas.insert"), null, () -> {
            document.replaceString(from, to, indented);
            editor.getCaretModel().moveToOffset(from + indented.length());
            editor.getSelectionModel().removeSelection();
        });
        setStatus(BootServersBundle.message(text.startsWith(CanvasExamples.START_NOTE) ? "canvas.inserted.start" : "css.inserted",
                file == null ? "" : file.getName()), UIUtil.getContextHelpForeground());
    }

    private void setStatus(String text, Color color) {
        status.setForeground(color);
        status.setText(BenchUi.wrapped(text));
    }

    private static Action action(String key, Runnable body) {
        return new AbstractAction(BootServersBundle.message(key)) {
            @Override
            public void actionPerformed(ActionEvent e) {
                body.run();
            }
        };
    }
}
