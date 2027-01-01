package local.bootservers.example;

import local.bootservers.BootServersBundle;
import local.bootservers.ui.DialogSize;
import local.bootservers.MoaAi;
import local.bootservers.css.CssExamples;
import local.bootservers.example.ExampleIndex.Entry;
import local.bootservers.example.ExampleSource.Changed;
import local.bootservers.example.ExampleSource.Done;
import local.bootservers.example.ExampleSource.Job;
import local.bootservers.example.ExampleSource.Mark;
import local.bootservers.example.ExampleSource.Page;
import local.bootservers.example.ExampleSource.Pane;
import local.bootservers.example.ExampleSource.Problem;
import local.bootservers.example.ExampleSource.Result;
import local.bootservers.example.ExampleSource.Tool;
import local.bootservers.filebench.FileBench;
import local.bootservers.ui.BenchUi;
import local.bootservers.ui.PicturePanel;

import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.colors.CodeInsightColors;
import com.intellij.openapi.editor.markup.HighlighterLayer;
import com.intellij.openapi.editor.markup.HighlighterTargetArea;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vfs.ReadonlyStatusHandler;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.ui.ClientProperty;
import com.intellij.ui.ColoredTreeCellRenderer;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.EditorTextField;
import com.intellij.ui.JBColor;
import com.intellij.ui.OnePixelSplitter;
import com.intellij.ui.ScrollPaneFactory;
import com.intellij.ui.SearchTextField;
import com.intellij.ui.SimpleListCellRenderer;
import com.intellij.ui.SimpleTextAttributes;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBRadioButton;
import com.intellij.ui.components.JBTabbedPane;
import com.intellij.ui.components.JBTextArea;
import com.intellij.ui.components.JBTextField;
import com.intellij.ui.components.TextComponentEmptyText;
import com.intellij.ui.table.JBTable;
import com.intellij.ui.render.RenderingHelper;
import com.intellij.ui.treeStructure.Tree;
import com.intellij.util.Alarm;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBInsets;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import com.intellij.util.ui.WrapLayout;
import com.intellij.util.ui.tree.TreeUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JTable;
import javax.swing.ScrollPaneConstants;
import javax.swing.JScrollPane;
import javax.swing.JTree;
import javax.swing.KeyStroke;
import javax.swing.event.ChangeEvent;
import javax.swing.event.DocumentEvent;
import javax.swing.event.ListSelectionEvent;
import javax.swing.event.TableColumnModelEvent;
import javax.swing.event.TableColumnModelListener;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableColumnModel;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import javax.swing.tree.TreeSelectionModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;

/**
 * 「예제 찾기」. 왼쪽에서 모든 갈래의 예제를 한 번에 찾고, 오른쪽에서 코드를 보고 · 돌려 보고 · 복사한다.
 * 갈래마다 다른 것은 {@link ExampleSource} 가 맡고, 이 창은 모두 같은 모양으로 보인다.
 */
final class ExamplesDialog extends DialogWrapper {

    private static final Logger LOG = Logger.getInstance(ExamplesDialog.class);
    private static final String KEY = "moa.examples.";
    private static final String LAST_KEY = KEY + "last";
    private static final String PICK_KEY = KEY + "pick.";
    private static final String COLUMN_KEY = KEY + "column.";
    private static final float FIRST_SIZE = 0.8f;
    private static final float TREE_SPLIT = 0.25f;
    private static final float CODE_SPLIT = 0.6f;
    private static final float PICTURE_SPLIT = 0.5f;
    private static final String RUN_SHORTCUT = "control ENTER";
    private static final String JAVA = "java";
    /** 찾은 예제가 이보다 많으면 트리를 펴지 않는다. */
    private static final int EXPAND_LIMIT = 150;
    private static final int UNDO_LIMIT = 30;
    /** 목록을 훑는 동안에는 돌리지 않게, 예제를 고른 뒤 이만큼 머물면 돌린다. */
    private static final int AUTO_RUN_MS = 300;

    /** 되돌릴 한 단계. */
    private record Step(Entry entry, List<String> picks, List<String> texts) {
    }

    private final Project project;
    private final @Nullable String find;
    private final Alarm alarm;
    private final SearchTextField search = new SearchTextField(false);
    private final Tree tree = new Tree(new DefaultTreeModel(new DefaultMutableTreeNode()));
    private final JBLabel count = BenchUi.label(" ");
    private final JBLabel title = new JBLabel();
    private final JBTextArea about = BenchUi.textArea(JBFont.label(), false);
    private final JPanel choices = new JPanel(new WrapLayout(FlowLayout.LEFT, JBUI.scale(BenchUi.PADDING * 2), JBUI.scale(BenchUi.PADDING / 2)));
    private final JBTabbedPane codeTabs = new JBTabbedPane();
    private final JPanel resultHolder = new JPanel(new BorderLayout());
    private final JBLabel status = new JBLabel();
    private final ActionLink fix = new ActionLink("", e -> {
        runFix();
    });
    private final ActionLink copyResultLink = new ActionLink(BootServersBundle.message("example.copy.result"), e -> {
        copyResult();
    });
    private final Action runAction = action("example.run", this::run);
    private final Action stopAction = action("example.stop", this::stop);
    private final Action copyAction = action("example.copy", this::copy);
    private final Action undoAction = action("example.undo", this::undo);
    private final Action toolAction = action("example.tools", this::tools);
    private final Action insertAction = action("example.insert", this::insert);
    private final Map<Action, JButton> buttons = new LinkedHashMap<>();
    private final Deque<Step> undo = new ArrayDeque<>();
    private final boolean ai = MoaAi.available();

    private List<Entry> entries = List.of();
    private List<EditorTextField> fields = List.of();
    private @Nullable Entry shown;
    private @Nullable Page page;
    private List<String> picks = List.of();
    private @Nullable JBTabbedPane resultTabs;
    private @Nullable Job running;
    private @Nullable Runnable fixRun;
    private boolean selecting;

    /** find 가 있으면 그 글로 찾은 채 연다. */
    ExamplesDialog(Project project, @Nullable String find) {
        super(project, null, true, IdeModalityType.MODELESS);
        this.project = project;
        this.find = find;
        alarm = new Alarm(Alarm.ThreadToUse.SWING_THREAD, getDisposable());
        setTitle(BootServersBundle.message("example.title"));
        getCancelAction().putValue(Action.NAME, BootServersBundle.message("example.close"));
        init();
        for (Action a : List.of(runAction, stopAction, copyAction, undoAction, toolAction, insertAction)) {
            a.setEnabled(false);
        }
        Disposer.register(getDisposable(), this::stop);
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
        return new Action[]{runAction, stopAction, copyAction, undoAction, toolAction};
    }

    @Override
    protected Action @NotNull [] createActions() {
        return new Action[]{insertAction, getCancelAction()};
    }

    /** 실행은 파란 버튼으로 보이되 Enter 기본 버튼으로 두지 않는다(찾기의 Enter 는 첫 예제를 고른다). */
    @Override
    protected JButton createJButtonForAction(Action action) {
        JButton b = super.createJButtonForAction(action);
        if (action == runAction) {
            b.putClientProperty(com.intellij.ide.ui.laf.darcula.ui.DarculaButtonUI.DEFAULT_STYLE_KEY, true);
        }
        buttons.put(action, b);
        return b;
    }

    @Override
    protected @NotNull JComponent createCenterPanel() {
        codeTabs.setTabComponentInsets(JBInsets.emptyInsets());
        OnePixelSplitter body = BenchUi.splitter(true, CODE_SPLIT, KEY + "codeSplit", codeTabs, resultHolder);
        JPanel right = new JPanel(new BorderLayout());
        right.add(headPanel(), BorderLayout.NORTH);
        right.add(body, BorderLayout.CENTER);
        right.add(statusPanel(), BorderLayout.SOUTH);
        OnePixelSplitter root = BenchUi.splitter(false, TREE_SPLIT, KEY + "treeSplit", treePanel(), right);
        // 대화창의 Ctrl+Enter 는 IntelliJ 가 액션 단축키로 넘기지 않아 Swing 키로 받는다
        root.registerKeyboardAction(e -> run(), KeyStroke.getKeyStroke(RUN_SHORTCUT), JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);
        return root;
    }

    private JComponent treePanel() {
        search.getTextEditor().getEmptyText().setText(BootServersBundle.message("example.search"));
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
                    if (shown != null && selected() == shown && !picks(shown).equals(picks)) {
                        show(shown, picks(shown), null, true);
                    }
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
                setToolTipText(String.valueOf(node.getUserObject()));
                if (!(node.getUserObject() instanceof Entry) && node.getParent() != null) {
                    append("  " + node.getLeafCount(), SimpleTextAttributes.GRAYED_ATTRIBUTES);
                }
            }
        });
        tree.addTreeSelectionListener(e -> {
            Entry entry = selected();
            if (!selecting && entry != null && entry != shown) {
                show(entry, picks(entry), null, true);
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
        JPanel text = new JPanel(new BorderLayout());
        text.add(title, BorderLayout.NORTH);
        text.add(about, BorderLayout.CENTER);
        text.setBorder(JBUI.Borders.empty(BenchUi.PADDING, BenchUi.PADDING * 2, 0, BenchUi.PADDING * 2));
        JPanel head = new JPanel(new BorderLayout());
        head.add(text, BorderLayout.CENTER);
        head.add(choices, BorderLayout.SOUTH);
        return head;
    }

    private JComponent statusPanel() {
        fix.setVisible(false);
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, JBUI.scale(BenchUi.PADDING * 2), 0));
        right.add(fix);
        right.add(copyResultLink);
        JPanel panel = new JPanel(new BorderLayout(JBUI.scale(BenchUi.PADDING), 0));
        panel.add(status, BorderLayout.CENTER);
        panel.add(right, BorderLayout.EAST);
        panel.setBorder(JBUI.Borders.compound(JBUI.Borders.customLineTop(JBColor.border()), JBUI.Borders.empty(BenchUi.PADDING)));
        return panel;
    }

    /** 예제 파일은 풀 스레드에서 읽는다. 읽지 못한 갈래가 있으면 나머지만 보이고 알린다. */
    private void load() {
        ModalityState modality = ModalityState.stateForComponent(getContentPanel());
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            List<Entry> all = new ArrayList<>();
            List<String> failed = new ArrayList<>();
            for (ExampleSource source : ExampleIndex.sources()) {
                try {
                    for (ExampleSource.Item item : source.load()) {
                        all.add(ExampleIndex.entry(source, item));
                    }
                } catch (IOException | RuntimeException e) {
                    LOG.warn(e);
                    failed.add(source.name());
                }
            }
            ApplicationManager.getApplication().invokeLater(() -> loaded(all, failed), modality);
        });
    }

    private void loaded(List<Entry> all, List<String> failed) {
        if (isDisposed()) {
            return;
        }
        entries = all;
        tree.getEmptyText().setText(BootServersBundle.message("example.none"));
        if (find != null && search.getText().isEmpty() && !ExampleIndex.find(entries, find).isEmpty()) {
            search.setText(find);
        }
        showTree();
        if (search.getText().isBlank()) {
            String last = PropertiesComponent.getInstance().getValue(LAST_KEY, "");
            Entry open = null;
            for (Entry e : entries) {
                if (open == null || e.key().equals(last)) {
                    open = e;
                }
            }
            if (open != null) {
                // 처음 쓸 때는 갈래 11개가 한눈에 보이게 트리를 접어 둔다
                if (!last.isEmpty()) {
                    select(open);
                }
                show(open, picks(open), null, false);
            }
        } else {
            selectFirst();
        }
        if (!failed.isEmpty()) {
            setStatus(BootServersBundle.message("example.load.failed", String.join(", ", failed)), BenchUi.ERROR);
        }
    }

    private void showTree() {
        List<Entry> found = ExampleIndex.find(entries, search.getText());
        Map<String, DefaultMutableTreeNode> parents = new LinkedHashMap<>();
        DefaultMutableTreeNode root = new DefaultMutableTreeNode();
        DefaultMutableTreeNode keep = null;
        for (Entry e : found) {
            DefaultMutableTreeNode parent = child(parents, root, e.source().id(), e.source().name());
            String path = e.source().id();
            if (!e.item().section().isEmpty()) {
                path += "\n" + e.item().section();
                parent = child(parents, parent, path, e.item().section());
            }
            parent = child(parents, parent, path + "\n" + e.item().group() + "\n", e.item().group());
            DefaultMutableTreeNode node = new DefaultMutableTreeNode(e);
            parent.add(node);
            if (e == shown) {
                keep = node;
            }
        }
        selecting = true;
        try {
            tree.setModel(new DefaultTreeModel(root));
            if (!search.getText().isBlank() && found.size() <= EXPAND_LIMIT) {
                TreeUtil.expandAll(tree);
            }
            if (keep != null) {
                select(keep);
            }
        } finally {
            selecting = false;
        }
        count.setText(entries.isEmpty() ? " " : BootServersBundle.message("example.count", found.size()));
    }

    private static DefaultMutableTreeNode child(Map<String, DefaultMutableTreeNode> parents, DefaultMutableTreeNode parent, String path, String name) {
        DefaultMutableTreeNode node = parents.get(path);
        if (node == null) {
            node = new DefaultMutableTreeNode(name);
            parents.put(path, node);
            parent.add(node);
        }
        return node;
    }

    private @Nullable Entry selected() {
        return tree.getLastSelectedPathComponent() instanceof DefaultMutableTreeNode n && n.getUserObject() instanceof Entry e ? e : null;
    }

    private void select(DefaultMutableTreeNode node) {
        TreePath path = new TreePath(node.getPath());
        tree.expandPath(path.getParentPath());
        tree.setSelectionPath(path);
        tree.scrollPathToVisible(path);
    }

    /** 트리에 보이면 고른다. 고르기만 하고 예제를 다시 채우지는 않는다. */
    private void select(Entry entry) {
        DefaultMutableTreeNode node = (DefaultMutableTreeNode) tree.getModel().getRoot();
        selecting = true;
        try {
            while ((node = node.getNextNode()) != null) {
                if (node.getUserObject() == entry) {
                    select(node);
                    return;
                }
            }
            tree.clearSelection();
        } finally {
            selecting = false;
        }
    }

    private void selectFirst() {
        DefaultMutableTreeNode node = (DefaultMutableTreeNode) tree.getModel().getRoot();
        while ((node = node.getNextNode()) != null) {
            if (node.getUserObject() instanceof Entry) {
                select(node);
                return;
            }
        }
    }

    /** 고르기 줄마다 찾는 글에 적힌 이름(「react 페이징」 이면 React), 없으면 지난번에 고른 이름, 그것도 없으면 첫 이름. */
    private List<String> picks(Entry entry) {
        List<String> words = List.of(search.getText().strip().toLowerCase(Locale.ROOT).split("\\s+"));
        List<String> out = new ArrayList<>();
        for (List<String> names : entry.source().options(entry.item())) {
            String last = PropertiesComponent.getInstance().getValue(PICK_KEY + entry.source().id() + "." + out.size(), "");
            String pick = names.contains(last) ? last : names.get(0);
            for (String name : names) {
                if (words.contains(name.toLowerCase(Locale.ROOT))) {
                    pick = name;
                }
            }
            out.add(pick);
        }
        return out;
    }

    /** texts 가 있으면 예제 글 대신 그 글로 채운다(되돌리기). 지금 글을 고쳤으면 되돌릴 수 있게 담아 둔다. */
    private void show(Entry entry, List<String> newPicks, @Nullable List<String> texts, boolean autoRun) {
        Page next;
        try {
            next = entry.source().page(entry.item(), newPicks);
        } catch (IOException | RuntimeException e) {
            LOG.warn(e);
            setStatus(BootServersBundle.message("example.load.failed", entry.item().title()), BenchUi.ERROR);
            return;
        }
        stop();
        if (texts == null) {
            keepEdited();
        }
        int tab = entry == shown ? codeTabs.getSelectedIndex() : 0;
        shown = entry;
        page = next;
        picks = newPicks;
        PropertiesComponent.getInstance().setValue(LAST_KEY, entry.key());
        title.setText(entry.item().title());
        about.setText(next.note().isEmpty() ? entry.item().description() : entry.item().description() + "\n" + next.note());
        showChoices();
        codeTabs.removeAll();
        List<EditorTextField> made = new ArrayList<>();
        for (Pane p : next.panes()) {
            EditorTextField field = BenchUi.codeField(project, p.extension(), StringUtil.convertLineSeparators(texts == null ? p.text() : texts.get(made.size())));
            field.addDocumentListener(new com.intellij.openapi.editor.event.DocumentListener() {
                @Override
                public void documentChanged(@NotNull com.intellij.openapi.editor.event.DocumentEvent e) {
                    undoAction.setEnabled(!undo.isEmpty() || edited());
                }
            });
            made.add(field);
            codeTabs.addTab(p.name(), field);
        }
        fields = made;
        codeTabs.setSelectedIndex(Math.clamp(tab, 0, made.size() - 1));
        showResults(next.results(), 0);
        boolean runnable = entry.source().runnable(entry.item());
        runAction.setEnabled(runnable);
        copyAction.setEnabled(true);
        insertAction.setEnabled(true);
        toolAction.setEnabled(!tools(entry).isEmpty());
        setStatus(next.status().isEmpty() && runnable ? BootServersBundle.message("example.ready") : next.status(), UIUtil.getContextHelpForeground());
        if (autoRun && entry.source().autoRun(entry.item())) {
            alarm.addRequest(this::run, AUTO_RUN_MS);
        }
    }

    private void showChoices() {
        choices.removeAll();
        Entry entry = shown;
        List<List<String>> options = entry.source().options(entry.item());
        for (int i = 0; i < options.size(); i++) {
            int row = i;
            ButtonGroup group = new ButtonGroup();
            JPanel radios = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(BenchUi.PADDING), 0));
            for (String name : options.get(i)) {
                JBRadioButton radio = new JBRadioButton(name, name.equals(picks.get(i)));
                radio.addActionListener(e -> {
                    PropertiesComponent.getInstance().setValue(PICK_KEY + entry.source().id() + "." + row, name);
                    List<String> changed = new ArrayList<>(picks);
                    changed.set(row, name);
                    show(entry, changed, null, true);
                });
                group.add(radio);
                radios.add(radio);
            }
            choices.add(radios);
        }
        for (ExampleSource.CopyLink link : entry.source().copyLinks(entry.item(), picks)) {
            choices.add(new ActionLink(link.name(), e -> {
                try {
                    copy(link.text().apply(texts()), link.copied());
                } catch (Problem p) {
                    showProblem(p);
                }
            }));
        }
        choices.revalidate();
        choices.repaint();
    }

    private List<String> texts() {
        List<String> out = new ArrayList<>();
        for (EditorTextField f : fields) {
            out.add(f.getText());
        }
        return out;
    }

    private void keepEdited() {
        if (edited()) {
            push(new Step(shown, picks, texts()));
        }
    }

    /** 지금 코드가 예제의 처음 코드와 다르면 참. */
    private boolean edited() {
        return page != null && !texts().equals(originals());
    }

    private List<String> originals() {
        List<String> out = new ArrayList<>();
        for (Pane p : page.panes()) {
            out.add(StringUtil.convertLineSeparators(p.text()));
        }
        return out;
    }

    private void push(Step step) {
        if (step.equals(undo.peek())) {
            return;
        }
        undo.push(step);
        while (undo.size() > UNDO_LIMIT) {
            undo.removeLast();
        }
        undoAction.setEnabled(true);
    }

    /** 이 예제를 고쳤으면 먼저 처음 코드로, 아니면 앞에 담아 둔 단계로 돌아간다. */
    private void undo() {
        Step step = undo.peek();
        if (edited() && (step == null || step.entry() != shown)) {
            show(shown, picks, originals(), false);
        } else if (step != null) {
            undo.poll();
            select(step.entry());
            show(step.entry(), step.picks(), step.texts(), false);
        }
        undoAction.setEnabled(!undo.isEmpty() || edited());
    }

    private void run() {
        alarm.cancelAllRequests();
        if (shown == null || !shown.source().runnable(shown.item())) {
            return;
        }
        stop();
        for (EditorTextField f : fields) {
            if (f.getEditor() != null) {
                f.getEditor().getMarkupModel().removeAllHighlighters();
            }
        }
        List<String> texts = texts();
        Job job;
        try {
            job = shown.source().job(project, shown.item(), picks, texts);
        } catch (Problem p) {
            showProblem(p);
            return;
        }
        running = job;
        stopAction.setEnabled(true);
        setStatus(BootServersBundle.message("example.running"), UIUtil.getContextHelpForeground());
        ModalityState modality = ModalityState.stateForComponent(getContentPanel());
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            Done done = null;
            String failure = null;
            try {
                done = job.run();
            } catch (IOException | RuntimeException e) {
                LOG.warn(e);
                failure = e.getMessage() == null ? e.toString() : e.getMessage();
            }
            Done result = done;
            String error = failure;
            ApplicationManager.getApplication().invokeLater(() -> finished(job, texts, result, error), modality);
        });
    }

    /** 다른 예제로 넘어갔거나 새로 돌렸으면 앞 실행의 결과는 버린다. */
    private void finished(Job job, List<String> ran, @Nullable Done done, @Nullable String failure) {
        if (running != job || isDisposed()) {
            return;
        }
        running = null;
        stopAction.setEnabled(false);
        if (done == null) {
            setStatus(BootServersBundle.message("example.start.failed", failure), BenchUi.ERROR);
            return;
        }
        showResults(done.results(), done.selected());
        setStatus(done.status(), done.failed() ? BenchUi.ERROR : BenchUi.SUCCESS);
        // 도는 동안 코드를 고쳤으면 자리가 어긋나므로 밑줄을 긋지 않는다
        if (ran.equals(texts())) {
            mark(done.marks());
        }
    }

    private void mark(List<Mark> marks) {
        Editor editor = fields.get(0).getEditor();
        if (editor == null) {
            return;
        }
        int length = editor.getDocument().getTextLength();
        for (Mark m : marks) {
            int start = Math.min(m.offset(), Math.max(0, length - 1));
            int end = Math.min(length, start + Math.max(1, m.length()));
            editor.getMarkupModel().addRangeHighlighter(CodeInsightColors.ERRORS_ATTRIBUTES, start, end, HighlighterLayer.ERROR,
                    HighlighterTargetArea.EXACT_RANGE);
        }
    }

    /** 돌고 있거나 곧 돌릴 것을 끊는다. 끊은 실행의 결과는 상태 줄로만 알린다. */
    private void stop() {
        alarm.cancelAllRequests();
        Job job = running;
        if (job != null) {
            running = null;
            job.stop();
            stopAction.setEnabled(false);
            setStatus(BootServersBundle.message("example.status.stopped"), UIUtil.getContextHelpForeground());
        }
    }

    /** 그림은 왼쪽, 글 · 테이블은 탭으로 오른쪽. */
    private void showResults(List<Result> results, int selected) {
        resultHolder.removeAll();
        PicturePanel picture = null;
        JBTabbedPane tabs = new JBTabbedPane();
        tabs.setTabComponentInsets(JBInsets.emptyInsets());
        for (Result r : results) {
            if (r instanceof ExampleSource.Text t) {
                JBTextArea area = BenchUi.textArea(BenchUi.editorFont(), false);
                area.setText(t.text());
                area.setCaretPosition(0);
                tabs.addTab(t.name(), ScrollPaneFactory.createScrollPane(area, true));
            } else if (r instanceof ExampleSource.Table t) {
                tabs.addTab(t.name(), tablePanel(t));
            } else if (r instanceof ExampleSource.Picture p) {
                picture = new PicturePanel(p.resource());
            }
        }
        resultTabs = tabs.getTabCount() == 0 ? null : tabs;
        copyResultLink.setVisible(resultTabs != null);
        if (resultTabs != null) {
            tabs.setSelectedIndex(Math.clamp(selected, 0, tabs.getTabCount() - 1));
        }
        if (picture != null && resultTabs != null) {
            resultHolder.add(BenchUi.splitter(false, PICTURE_SPLIT, KEY + "pictureSplit", picture, tabs), BorderLayout.CENTER);
        } else if (picture != null) {
            resultHolder.add(picture, BorderLayout.CENTER);
        } else if (resultTabs != null) {
            resultHolder.add(tabs, BorderLayout.CENTER);
        } else {
            JBTextArea empty = BenchUi.textArea(BenchUi.editorFont(), false);
            empty.getEmptyText().setText(BootServersBundle.message("example.result.empty"));
            resultHolder.add(ScrollPaneFactory.createScrollPane(empty, true), BorderLayout.CENTER);
        }
        resultHolder.revalidate();
        resultHolder.repaint();
    }

    private JComponent tablePanel(ExampleSource.Table data) {
        DefaultTableModel model = new DefaultTableModel(data.columns().toArray(), 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        for (List<String> row : data.rows()) {
            model.addRow(row.toArray());
        }
        JBTable table = new JBTable(model);
        table.setShowGrid(false);
        table.setIntercellSpacing(new Dimension(0, 0));
        table.setStriped(true);
        table.getEmptyText().setText(BootServersBundle.message("example.table.empty"));
        table.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable t, Object value, boolean selected, boolean focus, int row, int column) {
                Component c = super.getTableCellRendererComponent(t, value, selected, false, row, column);
                if (!selected) {
                    c.setForeground(data.errors().contains(t.convertRowIndexToModel(row)) ? BenchUi.ERROR : t.getForeground());
                }
                return c;
            }
        });
        keepColumns(table, COLUMN_KEY + String.join("|", data.columns()));
        JPanel panel = new JPanel(new BorderLayout());
        panel.add(ScrollPaneFactory.createScrollPane(table, true), BorderLayout.CENTER);
        if (!data.note().isEmpty()) {
            JBLabel note = BenchUi.label(data.note());
            note.setBorder(JBUI.Borders.empty(BenchUi.PADDING / 2, BenchUi.PADDING));
            panel.add(note, BorderLayout.SOUTH);
        }
        return panel;
    }

    /** 끌어 바꾼 칼럼 너비를 같은 칼럼 이름의 테이블에 다시 쓴다. 창 폭이 바뀌면 이 비율로 늘고 준다. */
    private static void keepColumns(JBTable table, String key) {
        TableColumnModel columns = table.getColumnModel();
        String[] widths = PropertiesComponent.getInstance().getValue(key, "").split(",");
        for (int c = 0; c < columns.getColumnCount() && widths.length == columns.getColumnCount(); c++) {
            columns.getColumn(c).setPreferredWidth(StringUtil.parseInt(widths[c], columns.getColumn(c).getPreferredWidth()));
        }
        columns.addColumnModelListener(new TableColumnModelListener() {
            @Override
            public void columnMarginChanged(ChangeEvent e) {
                if (table.getTableHeader().getResizingColumn() == null) {
                    return;
                }
                StringBuilder out = new StringBuilder();
                for (int c = 0; c < columns.getColumnCount(); c++) {
                    out.append(c == 0 ? "" : ",").append(columns.getColumn(c).getWidth());
                }
                PropertiesComponent.getInstance().setValue(key, out.toString());
            }

            @Override
            public void columnAdded(TableColumnModelEvent e) {
            }

            @Override
            public void columnRemoved(TableColumnModelEvent e) {
            }

            @Override
            public void columnMoved(TableColumnModelEvent e) {
            }

            @Override
            public void columnSelectionChanged(ListSelectionEvent e) {
            }
        });
    }

    private List<Tool> tools(Entry entry) {
        List<Tool> out = new ArrayList<>();
        for (Tool t : entry.source().tools()) {
            if (ai || !t.ai()) {
                out.add(t);
            }
        }
        return out;
    }

    private void tools() {
        JButton button = buttons.get(toolAction);
        if (shown == null || button == null) {
            return;
        }
        JBPopupFactory.getInstance().createPopupChooserBuilder(tools(shown))
                .setRenderer(SimpleListCellRenderer.create("", Tool::name))
                .setItemChosenCallback(this::apply)
                .createPopup()
                .showUnderneathOf(button);
    }

    private void apply(Tool tool) {
        if (shown == null) {
            return;
        }
        Entry entry = shown;
        List<String> before = texts();
        try {
            Changed changed = tool.apply().apply(project, picks, before);
            if (changed == null || isDisposed() || shown != entry) {
                return;
            }
            if (!changed.texts().equals(before)) {
                push(new Step(entry, picks, before));
                for (int i = 0; i < fields.size(); i++) {
                    fields.get(i).setText(StringUtil.convertLineSeparators(changed.texts().get(i)));
                }
            }
            if (changed.output() != null) {
                showResults(List.of(new ExampleSource.Text(BootServersBundle.message("example.result"), changed.output())), 0);
            }
            setStatus(changed.status(), UIUtil.getContextHelpForeground());
            if (changed.run()) {
                run();
            }
        } catch (Problem p) {
            showProblem(p);
        }
    }

    private void copy() {
        if (!fields.isEmpty()) {
            copy(fields.get(codeTabs.getSelectedIndex()).getText(), BootServersBundle.message("example.copied", codeTabs.getTitleAt(codeTabs.getSelectedIndex())));
        }
    }

    private void copy(String text, String done) {
        CopyPasteManager.getInstance().setContents(new StringSelection(text));
        setStatus(done, UIUtil.getContextHelpForeground());
    }

    /** 보고 있는 결과 탭. 테이블은 탭 문자로 나눠 엑셀에 붙일 수 있게 한다. */
    private void copyResult() {
        Component shownResult = resultTabs == null ? null : resultTabs.getSelectedComponent();
        JBTextArea area = UIUtil.findComponentOfType((JComponent) shownResult, JBTextArea.class);
        JBTable table = UIUtil.findComponentOfType((JComponent) shownResult, JBTable.class);
        StringBuilder out = new StringBuilder(area == null ? "" : area.getText());
        if (table != null) {
            for (int c = 0; c < table.getColumnCount(); c++) {
                out.append(c == 0 ? "" : "\t").append(table.getColumnName(c));
            }
            for (int r = 0; r < table.getRowCount(); r++) {
                for (int c = 0; c < table.getColumnCount(); c++) {
                    out.append(c == 0 ? "\n" : "\t").append(table.getValueAt(r, c));
                }
            }
        }
        if (out.isEmpty()) {
            setStatus(BootServersBundle.message("example.copy.result.none"), BenchUi.ERROR);
        } else {
            copy(out.toString(), BootServersBundle.message("example.copied", resultTabs.getTitleAt(resultTabs.getSelectedIndex())));
        }
    }

    /**
     * 보고 있는 코드 탭을 지금 열린 에디터의 커서 자리(고른 글이 있으면 그 글 대신)에 넣는다.
     * 자바 파일에 자바 코드를 넣으면 코드 맨 앞의 import 는 파일의 import 줄로 옮기고, 이미 있는 것은 뺀다.
     */
    private void insert() {
        if (fields.isEmpty() || page == null) {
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
        int tab = codeTabs.getSelectedIndex();
        String text = fields.get(tab).getText();
        List<String> imports = new ArrayList<>();
        int from = editor.getSelectionModel().getSelectionStart();
        int to = editor.getSelectionModel().getSelectionEnd();
        if (file != null && JAVA.equals(file.getExtension()) && JAVA.equals(page.panes().get(tab).extension()) && !document.getText().isBlank()) {
            FileBench.Members members = FileBench.members(text);
            if (!members.imports().isEmpty()) {
                text = members.body().strip();
                // 고른 글은 지워지므로 그 안의 import 는 없는 것으로 본다
                imports = FileBench.missingImports(new StringBuilder(document.getText()).delete(from, to).toString(), members.imports());
            }
        }
        int lineStart = document.getLineStartOffset(document.getLineNumber(from));
        String code = CssExamples.indented(text, document.getImmutableCharSequence().subSequence(lineStart, from).toString());
        List<String> added = imports;
        WriteCommandAction.runWriteCommandAction(project, BootServersBundle.message("example.insert"), null, () -> {
            document.replaceString(from, to, code);
            editor.getCaretModel().moveToOffset(from + code.length());
            editor.getSelectionModel().removeSelection();
            if (!added.isEmpty()) {
                int at = Math.min(FileBench.importOffset(document.getText()), from);
                boolean midLine = at > 0 && document.getCharsSequence().charAt(at - 1) != '\n';
                document.insertString(at, (midLine ? "\n" : "") + String.join("\n", added) + "\n");
            }
        });
        setStatus(BootServersBundle.message("css.inserted", file == null ? "" : file.getName()), UIUtil.getContextHelpForeground());
    }

    private void showProblem(Problem p) {
        setStatus(p.getMessage(), BenchUi.ERROR);
        fixRun = p.fix;
        fix.setText(p.fixName == null ? "" : p.fixName);
        fix.setVisible(p.fix != null);
    }

    private void runFix() {
        if (fixRun != null) {
            fixRun.run();
        }
    }

    private void setStatus(String text, Color color) {
        fix.setVisible(false);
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
