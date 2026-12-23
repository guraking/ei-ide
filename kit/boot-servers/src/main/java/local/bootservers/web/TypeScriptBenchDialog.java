package local.bootservers.web;

import local.bootservers.BootServersBundle;
import local.bootservers.ui.DialogSize;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.actionSystem.CustomShortcutSet;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.editor.colors.CodeInsightColors;
import com.intellij.openapi.editor.colors.EditorColorsManager;
import com.intellij.openapi.editor.colors.EditorFontType;
import com.intellij.openapi.editor.highlighter.EditorHighlighterFactory;
import com.intellij.openapi.editor.markup.HighlighterLayer;
import com.intellij.openapi.editor.markup.HighlighterTargetArea;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.fileTypes.FileTypeManager;
import com.intellij.openapi.fileTypes.FileTypeRegistry;
import com.intellij.openapi.fileTypes.UnknownFileType;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.SystemInfo;
import com.intellij.openapi.vfs.ReadonlyStatusHandler;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.testFramework.LightVirtualFile;
import com.intellij.ui.ColoredTreeCellRenderer;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.EditorTextField;
import com.intellij.ui.JBColor;
import com.intellij.ui.OnePixelSplitter;
import com.intellij.ui.ScrollPaneFactory;
import com.intellij.ui.SearchTextField;
import com.intellij.ui.SimpleTextAttributes;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBRadioButton;
import com.intellij.ui.components.JBTextArea;
import com.intellij.ui.treeStructure.Tree;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTree;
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
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * TypeScript 작업대. 왼쪽: 예제(찾기 · 그룹 · 설명), 가운데: 코드, 오른쪽: 위 타입 체크 · 아래 실행 결과.
 * 「실행」 은 strict 로 타입을 체크하고 에러가 없으면 설치본 Node 로 돌린다(JsBench.Mode.CHECK_TS).
 * 타입 에러는 TS 번호 · 줄 · 영어 메시지(에디터 · 터미널에 나오는 글) · 한국어 메시지로 보이고 코드에 밑줄을 긋는다.
 * 타입 에러 예제는 코드 머리줄에서 「틀린 코드」 · 「고친 코드」 를 바꿔 본다. 모달이 아니라 에디터를 오가며 쓴다.
 */
public final class TypeScriptBenchDialog extends DialogWrapper {

    private static final Logger LOG = Logger.getInstance(TypeScriptBenchDialog.class);
    private static final double FIRST_SIZE = 0.7;
    private static final String KEY = "KingGura.TypeScriptBench.";
    private static final float LEFT_SPLIT = 0.27f;
    private static final float CENTER_SPLIT = 0.58f;
    private static final float DESCRIPTION_SPLIT = 0.78f;
    private static final float RESULT_SPLIT = 0.5f;
    private static final int UNDO_LIMIT = 30;
    private static final int PADDING = 6;
    /** 실행 결과에서 console.table 의 칼럼을 맞추는 탭 폭(문자 수). */
    private static final int TABLE_TAB_SIZE = 14;
    private static final String CODE_NAME = "작업대.ts";
    private static final String EXTENSION = "ts";
    private static final String RUN_SHORTCUT = "control ENTER";
    private static final Color ERROR = JBColor.namedColor("Label.errorForeground", new JBColor(0xC7222D, 0xFF5261));
    private static final Color SUCCESS = JBColor.namedColor("Label.successForeground", new JBColor(0x208A3C, 0x5FB865));

    private final Project project;
    private final List<JsExamples.Example> examples;
    private final List<String> haystacks = new ArrayList<>();
    private final SearchTextField search = new SearchTextField(false);
    private final Tree tree = new Tree(new DefaultMutableTreeNode());
    private final JBTextArea description = textArea("");
    private final EditorTextField code;
    private final JBRadioButton wrongButton = new JBRadioButton(BootServersBundle.message("tsb.wrong"), true);
    private final JBRadioButton fixedButton = new JBRadioButton(BootServersBundle.message("tsb.fixed"));
    private final JPanel versionRow = new JPanel(new FlowLayout(FlowLayout.TRAILING, JBUI.scale(PADDING), 0));
    private final JBTextArea types = textArea(BootServersBundle.message("tsb.types.empty"));
    private final JBTextArea output = textArea(BootServersBundle.message("tsb.output.empty"));
    private final JBLabel status = new JBLabel();
    private final JButton nodeButton = new JButton(BootServersBundle.message("js.node.download"));
    private final Deque<String> undo = new ArrayDeque<>();
    private final Action runAction = action(BootServersBundle.message("js.run"), this::run);
    private final Action stopAction = action(BootServersBundle.message("js.stop"), this::stop);
    private final Action undoAction = action(BootServersBundle.message("js.undo"), this::undo);
    private final Action insertAction = action(BootServersBundle.message("js.insert"), this::insert);
    private @Nullable JsExamples.Example shown;
    /** 창을 열며 첫 예제를 채우는 동안은 돌리지 않는다. */
    private boolean opening;
    private @Nullable JsBench.Run running;
    /** 돌던 실행을 멈춘 뒤 새 예제를 돌려야 하면 true. */
    private boolean runAgain;

    /** 작업대를 연다. initialCode 는 에디터에서 고른 코드(없으면 null, 첫 예제를 채운다). */
    public static void open(Project project, @Nullable String initialCode) {
        List<JsExamples.Example> examples;
        try {
            examples = JsExamples.loadTypeScript();
        } catch (IOException | IllegalArgumentException e) {
            LOG.warn(e);
            examples = List.of();
        }
        new TypeScriptBenchDialog(project, initialCode, examples).show();
    }

    private TypeScriptBenchDialog(Project project, @Nullable String initialCode, List<JsExamples.Example> examples) {
        super(project, null, true, IdeModalityType.MODELESS);
        this.project = project;
        this.examples = examples;
        for (JsExamples.Example e : examples) {
            haystacks.add((e.group() + " " + e.title() + " " + e.description() + " " + e.code() + " " + e.data()).toLowerCase(Locale.ROOT));
        }
        boolean given = initialCode != null && !initialCode.isBlank();
        code = codeField(given ? initialCode : "");
        setTitle(BootServersBundle.message("tsb.title"));
        setModal(false);
        getCancelAction().putValue(Action.NAME, BootServersBundle.message("js.close"));
        stopAction.setEnabled(false);
        undoAction.setEnabled(false);
        init();
        showTree();
        if (examples.isEmpty()) {
            setStatus(BootServersBundle.message("js.examples.failed"), true);
        } else if (given) {
            setStatus(BootServersBundle.message("tsb.opened.code"), false);
        } else {
            opening = true;
            try {
                selectFirst();
            } finally {
                opening = false;
            }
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
        return new Action[]{runAction, stopAction,
                action(BootServersBundle.message("js.copy.code"), () -> copy(code.getText(), "js.copied.code")),
                action(BootServersBundle.message("js.copy.output"), () -> copy(output.getText(), "js.copied.output")),
                undoAction};
    }

    @Override
    protected Action @NotNull [] createActions() {
        return new Action[]{insertAction, getCancelAction()};
    }

    /** 「실행」 · 「에디터에 넣기」 는 파란 단추로 보이되 Enter 기본 단추로 두지 않는다(코드 영역에서 Enter 가 줄바꿈이 되게). */
    @Override
    protected JButton createJButtonForAction(Action action) {
        JButton b = super.createJButtonForAction(action);
        if (action == insertAction || action == runAction) {
            b.putClientProperty(com.intellij.ide.ui.laf.darcula.ui.DarculaButtonUI.DEFAULT_STYLE_KEY, true);
        }
        return b;
    }

    @Override
    protected @NotNull JComponent createCenterPanel() {
        ButtonGroup versions = new ButtonGroup();
        versions.add(wrongButton);
        versions.add(fixedButton);
        wrongButton.addActionListener(e -> showVersion());
        fixedButton.addActionListener(e -> showVersion());
        versionRow.add(wrongButton);
        versionRow.add(fixedButton);
        versionRow.setVisible(false);

        description.setText(BootServersBundle.message("tsb.intro"));
        output.setLineWrap(false);
        output.setTabSize(TABLE_TAB_SIZE);
        output.setFont(EditorColorsManager.getInstance().getGlobalScheme().getFont(EditorFontType.PLAIN));

        OnePixelSplitter left = splitter(true, DESCRIPTION_SPLIT, "descriptionSplit",
                column(label(BootServersBundle.message("tsb.examples", examples.size())), null, examplePanel()),
                ScrollPaneFactory.createScrollPane(description, true));
        OnePixelSplitter result = splitter(true, RESULT_SPLIT, "resultSplit",
                column(label(BootServersBundle.message("tsb.types")), null, ScrollPaneFactory.createScrollPane(types, true)),
                column(label(BootServersBundle.message("tsb.output")), null, ScrollPaneFactory.createScrollPane(output, true)));
        OnePixelSplitter right = splitter(false, CENTER_SPLIT, "centerSplit",
                column(label(BootServersBundle.message("js.code")), versionRow, code), result);
        OnePixelSplitter main = splitter(false, LEFT_SPLIT, "leftSplit", left, right);

        nodeButton.setVisible(false);
        nodeButton.addActionListener(e -> WebInstaller.installNode(project));
        JPanel foot = new JPanel(new BorderLayout(JBUI.scale(PADDING), 0));
        foot.setBorder(JBUI.Borders.emptyTop(PADDING));
        foot.add(status, BorderLayout.CENTER);
        foot.add(nodeButton, BorderLayout.EAST);

        // 줄바꿈 텍스트 영역이 좁을 때 높이가 커져 창이 스스로 늘어나지 않게 최소 크기를 0 으로 둔다.
        JPanel root = new JPanel(new BorderLayout()) {
            @Override
            public Dimension getMinimumSize() {
                return new Dimension(0, 0);
            }
        };
        root.add(main, BorderLayout.CENTER);
        root.add(foot, BorderLayout.SOUTH);
        DumbAwareAction.create(e -> run()).registerCustomShortcutSet(CustomShortcutSet.fromString(RUN_SHORTCUT), root, getDisposable());
        Disposer.register(getDisposable(), this::stop);
        return root;
    }

    private JComponent examplePanel() {
        tree.setRootVisible(false);
        tree.setShowsRootHandles(true);
        tree.getSelectionModel().setSelectionMode(TreeSelectionModel.SINGLE_TREE_SELECTION);
        tree.setCellRenderer(new ColoredTreeCellRenderer() {
            @Override
            public void customizeCellRenderer(@NotNull JTree t, Object value, boolean selected, boolean expanded, boolean leaf, int row,
                                              boolean focus) {
                Object o = ((DefaultMutableTreeNode) value).getUserObject();
                if (o instanceof JsExamples.Example e) {
                    append(e.title());
                    setToolTipText(e.title());
                } else if (o instanceof String group) {
                    append(group);
                    append("  " + ((DefaultMutableTreeNode) value).getChildCount(), SimpleTextAttributes.GRAYED_ATTRIBUTES);
                    setToolTipText(null);
                }
            }
        });
        tree.getEmptyText().setText(BootServersBundle.message("js.examples.none"));
        tree.addTreeSelectionListener(e -> {
            if (tree.getLastSelectedPathComponent() instanceof DefaultMutableTreeNode node
                    && node.getUserObject() instanceof JsExamples.Example example) {
                use(example);
            }
        });
        search.getTextEditor().getEmptyText().setText(BootServersBundle.message("tsb.search"));
        search.addDocumentListener(new DocumentAdapter() {
            @Override
            protected void textChanged(@NotNull DocumentEvent e) {
                showTree();
            }
        });
        JPanel searchRow = new JPanel(new BorderLayout());
        searchRow.add(search, BorderLayout.CENTER);
        searchRow.setBorder(JBUI.Borders.empty(PADDING, PADDING, 0, PADDING));
        JPanel panel = new JPanel(new BorderLayout(0, JBUI.scale(PADDING)));
        panel.add(searchRow, BorderLayout.NORTH);
        JScrollPane treeScroll = ScrollPaneFactory.createScrollPane(tree, true);
        treeScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        panel.add(treeScroll, BorderLayout.CENTER);
        return panel;
    }

    /** 찾기 문자열의 단어가 모두 들어간 예제만 그룹별로 보인다. 찾는 중이면 그룹을 다 펼치고, 아니면 고른 예제의 그룹만 펼친다. */
    private void showTree() {
        String[] words = search.getText().strip().toLowerCase(Locale.ROOT).split("\\s+");
        boolean searching = !search.getText().isBlank();
        Map<String, DefaultMutableTreeNode> groups = new LinkedHashMap<>();
        DefaultMutableTreeNode root = new DefaultMutableTreeNode();
        DefaultMutableTreeNode keep = null;
        for (int i = 0; i < examples.size(); i++) {
            boolean all = true;
            for (String w : words) {
                if (!haystacks.get(i).contains(w)) {
                    all = false;
                    break;
                }
            }
            if (!all) {
                continue;
            }
            JsExamples.Example e = examples.get(i);
            DefaultMutableTreeNode group = groups.get(e.group());
            if (group == null) {
                group = new DefaultMutableTreeNode(e.group());
                groups.put(e.group(), group);
                root.add(group);
            }
            DefaultMutableTreeNode node = new DefaultMutableTreeNode(e);
            group.add(node);
            if (e == shown) {
                keep = node;
            }
        }
        tree.setModel(new DefaultTreeModel(root));
        for (DefaultMutableTreeNode group : groups.values()) {
            if (searching || (keep != null && keep.getParent() == group)) {
                tree.expandPath(new TreePath(group.getPath()));
            }
        }
        if (keep != null) {
            TreePath path = new TreePath(keep.getPath());
            tree.setSelectionPath(path);
            tree.scrollPathToVisible(path);
        }
    }

    private void selectFirst() {
        DefaultMutableTreeNode root = (DefaultMutableTreeNode) tree.getModel().getRoot();
        TreePath path = new TreePath(((DefaultMutableTreeNode) root.getChildAt(0).getChildAt(0)).getPath());
        tree.expandPath(path.getParentPath());
        tree.setSelectionPath(path);
    }

    /** 예제를 고르면 코드를 채우고 바로 체크 · 실행한다. 타입 에러 예제는 틀린 코드부터 보인다. */
    private void use(JsExamples.Example e) {
        if (e == shown) {
            return;
        }
        shown = e;
        description.setText(e.title() + "\n" + e.description());
        description.setCaretPosition(0);
        versionRow.setVisible(!e.data().isEmpty());
        wrongButton.setSelected(true);
        fill(e.code());
        if (opening) {
            setStatus(BootServersBundle.message("js.opened.first"), false);
        } else {
            restart();
        }
    }

    /** 「틀린 코드」 · 「고친 코드」 를 바꿔 고르면 그 코드를 채우고 다시 체크한다. */
    private void showVersion() {
        if (shown != null) {
            fill(fixedButton.isSelected() ? shown.data() : shown.code());
            restart();
        }
    }

    private void fill(String text) {
        String old = code.getText();
        if (old.equals(text)) {
            return;
        }
        if (!old.isBlank()) {
            undo.push(old);
            while (undo.size() > UNDO_LIMIT) {
                undo.removeLast();
            }
            undoAction.setEnabled(true);
        }
        setCode(text);
    }

    private void undo() {
        String last = undo.poll();
        if (last != null) {
            setCode(last);
        }
        undoAction.setEnabled(!undo.isEmpty());
    }

    private void setCode(String text) {
        clearMarks();
        code.setText(text);
        code.setCaretPosition(0);
        types.setText("");
        output.setText("");
    }

    private void restart() {
        if (running != null) {
            runAgain = true;
            stop();
        } else {
            run();
        }
    }

    /** 풀 스레드에서 체크 · 실행하고 결과를 창에 놓는다. 창을 닫으면 stop() 이 끊는다. */
    private void run() {
        if (running != null) {
            return;
        }
        clearMarks();
        types.setText("");
        output.setText("");
        nodeButton.setVisible(false);
        if (code.getText().isBlank()) {
            setStatus(BootServersBundle.message("tsb.code.none"), true);
            return;
        }
        Path base = WebLspSupport.baseDir();
        Path node = WebTools.findNode(base, System.getenv("PATH"), SystemInfo.isWindows);
        if (node == null) {
            setStatus(BootServersBundle.message("js.node.missing"), true);
            nodeButton.setVisible(SystemInfo.isWindows && NodeDist.arch(System.getProperty("os.arch")) != null);
            return;
        }
        Path tsLib = WebTools.tsdk(null, base);
        if (!Files.isRegularFile(tsLib.resolve("typescript.js"))) {
            setStatus(BootServersBundle.message("js.ts.missing"), true);
            return;
        }
        String text = code.getText();
        // 화면 전용 예제 그대로면 타입만 체크한다. 고쳐 쓴 코드는 돌리고, 브라우저에만 있는 이름이면 결과에서 알린다.
        boolean viewOnly = shown != null && shown.viewOnly() && (text.equals(shown.code()) || text.equals(shown.data()));
        JsBench.Mode mode = viewOnly ? JsBench.Mode.TYPES_TS : JsBench.Mode.CHECK_TS;
        JsBench.Run run = new JsBench.Run();
        running = run;
        runAction.setEnabled(false);
        stopAction.setEnabled(true);
        setStatus(BootServersBundle.message("tsb.running"), false);
        ModalityState modality = ModalityState.stateForComponent(getContentPanel());
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            JsBench.Result result = null;
            String failure = null;
            try {
                result = run.execute(node, mode, text, "", tsLib);
            } catch (IOException | RuntimeException e) {
                LOG.warn(e);
                failure = e.getMessage() == null ? e.toString() : e.getMessage();
            }
            JsBench.Result done = result;
            String error = failure;
            ApplicationManager.getApplication().invokeLater(() -> finished(mode, text, done, error), modality);
        });
    }

    private void stop() {
        JsBench.Run run = running;
        if (run != null) {
            run.stop();
        }
    }

    private void finished(JsBench.Mode mode, String checked, @Nullable JsBench.Result result, @Nullable String failure) {
        running = null;
        runAction.setEnabled(true);
        stopAction.setEnabled(false);
        if (isDisposed()) {
            return;
        }
        if (runAgain) {
            runAgain = false;
            run();
            return;
        }
        if (result == null) {
            setStatus(BootServersBundle.message("js.start.failed", failure), true);
            return;
        }
        List<JsBench.TypeProblem> problems = new ArrayList<>();
        StringBuilder notes = new StringBuilder();
        StringBuilder out = new StringBuilder();
        for (JsBench.Event e : result.events()) {
            switch (e.kind()) {
                case TYPE -> problems.add(JsBench.TypeProblem.of(e));
                case OUT -> notes.append(e.text()).append('\n');
                case TABLE -> appendTable(out, e);
                case WARN -> out.append(BootServersBundle.message("js.output.warn")).append(' ').append(e.text()).append('\n');
                case ERROR -> {
                    out.append(BootServersBundle.message("js.output.error")).append(' ').append(e.text()).append('\n');
                    String browserName = JsBench.browserOnlyName(e.text());
                    if (browserName != null) {
                        out.append(BootServersBundle.message("js.output.browser", browserName)).append('\n');
                    }
                }
                default -> out.append(e.text()).append('\n');
            }
        }
        boolean complete = !result.timedOut() && !result.cancelled() && !result.truncated();
        types.setText(typeText(problems, notes, complete));
        types.setCaretPosition(0);
        // 도는 동안 코드를 고쳤으면 자리가 어긋나므로 밑줄을 긋지 않는다.
        if (checked.equals(code.getText())) {
            mark(problems);
        }
        if (!problems.isEmpty()) {
            out.append(BootServersBundle.message("tsb.output.blocked"));
        } else if (mode == JsBench.Mode.TYPES_TS) {
            out.append(BootServersBundle.message("tsb.output.view.only"));
        } else if (out.isEmpty() && notes.isEmpty() && complete) {
            out.append(BootServersBundle.message("tsb.output.none"));
        }
        output.setText(out.toString());
        output.setCaretPosition(0);
        showStatus(result, problems.size());
    }

    private void showStatus(JsBench.Result result, int problems) {
        String seconds = String.format(Locale.ROOT, "%.2f", result.elapsedMs() / 1000.0);
        if (result.timedOut()) {
            setStatus(BootServersBundle.message("js.status.timeout", JsBench.CHECK_TIMEOUT_MS / 1000), true);
        } else if (result.truncated()) {
            setStatus(BootServersBundle.message("js.status.truncated"), true);
        } else if (result.cancelled()) {
            setStatus(BootServersBundle.message("js.status.stopped"), true);
        } else if (problems > 0) {
            setStatus(BootServersBundle.message("tsb.status.types", problems, seconds), true);
        } else if (result.failed()) {
            setStatus(BootServersBundle.message("tsb.status.error", seconds), true);
        } else {
            setStatus(BootServersBundle.message("js.status.ok", seconds), false);
            status.setForeground(SUCCESS);
        }
    }

    private static String typeText(List<JsBench.TypeProblem> problems, StringBuilder notes, boolean complete) {
        StringBuilder out = new StringBuilder();
        for (JsBench.TypeProblem p : problems) {
            out.append(BootServersBundle.message("tsb.type.place", p.line(), p.column(), p.code())).append('\n').append(p.english()).append('\n');
            if (!p.korean().isEmpty() && !p.korean().equals(p.english())) {
                out.append(p.korean()).append('\n');
            }
            out.append('\n');
        }
        if (problems.isEmpty() && complete) {
            out.append(BootServersBundle.message("tsb.types.ok")).append('\n');
        }
        return out.append(notes).toString().stripTrailing();
    }

    /** console.table 은 칼럼을 탭으로 나눠 보인다(복사해 엑셀에 붙일 수 있다). */
    private static void appendTable(StringBuilder out, JsBench.Event table) {
        out.append(String.join("\t", table.columns())).append('\n');
        for (List<String> row : table.rows()) {
            out.append(String.join("\t", row)).append('\n');
        }
        if (table.more() > 0) {
            out.append(BootServersBundle.message("js.table.more", table.rows().size(), table.more())).append('\n');
        }
    }

    private void mark(List<JsBench.TypeProblem> problems) {
        Editor editor = code.getEditor();
        if (editor == null) {
            return;
        }
        int length = editor.getDocument().getTextLength();
        for (JsBench.TypeProblem p : problems) {
            int start = Math.min(p.offset(), Math.max(0, length - 1));
            int end = Math.min(length, start + Math.max(1, p.length()));
            editor.getMarkupModel().addRangeHighlighter(CodeInsightColors.ERRORS_ATTRIBUTES, start, end, HighlighterLayer.ERROR,
                    HighlighterTargetArea.EXACT_RANGE);
        }
    }

    private void clearMarks() {
        Editor editor = code.getEditor();
        if (editor != null) {
            editor.getMarkupModel().removeAllHighlighters();
        }
    }

    /** 지금 열려 있는 에디터의 커서 자리(고른 코드가 있으면 그 코드 대신)에 넣고 커서를 그 뒤로 옮긴다. */
    private void insert() {
        Editor editor = FileEditorManager.getInstance(project).getSelectedTextEditor();
        if (editor == null || editor.isDisposed()) {
            setStatus(BootServersBundle.message("css.insert.none"), true);
            return;
        }
        Document document = editor.getDocument();
        if (editor.isViewer() || !ReadonlyStatusHandler.ensureDocumentWritable(project, document)) {
            setStatus(BootServersBundle.message("css.insert.readonly"), true);
            return;
        }
        String text = code.getText();
        WriteCommandAction.runWriteCommandAction(project, BootServersBundle.message("js.insert"), null, () -> {
            int start = editor.getSelectionModel().getSelectionStart();
            document.replaceString(start, editor.getSelectionModel().getSelectionEnd(), text);
            editor.getCaretModel().moveToOffset(start + text.length());
            editor.getSelectionModel().removeSelection();
        });
        VirtualFile file = FileDocumentManager.getInstance().getFile(document);
        setStatus(BootServersBundle.message("css.inserted", file == null ? "" : file.getName()), false);
    }

    private void copy(String text, String doneKey) {
        CopyPasteManager.getInstance().setContents(new StringSelection(text));
        setStatus(BootServersBundle.message(doneKey), false);
    }

    private void setStatus(String text, boolean error) {
        status.setForeground(error ? ERROR : UIUtil.getContextHelpForeground());
        status.setText(text);
    }

    /** 코드 영역. 확장자 테이블에 .ts 가 없으면(TextMate 가 맡음) 메모리 파일을 감지시켜 TextMate 타입을 받는다. */
    private EditorTextField codeField(String text) {
        FileType byExtension = FileTypeManager.getInstance().getFileTypeByExtension(EXTENSION);
        FileType type = byExtension != UnknownFileType.INSTANCE ? byExtension
                : FileTypeRegistry.getInstance().getFileTypeByFile(new LightVirtualFile(CODE_NAME, ""));
        EditorTextField field = new EditorTextField(EditorFactory.getInstance().createDocument(text), project, type, false, false);
        field.setFontInheritedFromLAF(false);
        field.addSettingsProvider(e -> {
            e.setVerticalScrollbarVisible(true);
            e.setHorizontalScrollbarVisible(true);
            e.getSettings().setLineNumbersShown(true);
            e.getSettings().setFoldingOutlineShown(false);
            e.getSettings().setAdditionalLinesCount(0);
            e.getContentComponent().setBorder(JBUI.Borders.empty(PADDING));
            e.setBorder(JBUI.Borders.empty());
            e.setHighlighter(EditorHighlighterFactory.getInstance()
                    .createEditorHighlighter(project, new LightVirtualFile(CODE_NAME, type, "")));
        });
        field.setBorder(JBUI.Borders.empty());
        field.setPlaceholder(BootServersBundle.message("js.code.empty"));
        field.setShowPlaceholderWhenFocused(true);
        return field;
    }

    /** 읽기 전용 텍스트 영역(줄바꿈). empty 는 비었을 때 보이는 안내. */
    private static JBTextArea textArea(String empty) {
        JBTextArea area = new JBTextArea();
        area.setEditable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setBorder(JBUI.Borders.empty(PADDING));
        area.setFont(JBFont.label());
        area.getEmptyText().setFont(JBFont.label());
        area.getEmptyText().setText(empty);
        return area;
    }

    /** 영역 하나: 머리줄(왼쪽 west, 오른쪽 east) 아래 밑줄 한 줄, 그 아래 본문. */
    private static JComponent column(JComponent west, @Nullable JComponent east, JComponent body) {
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

    private static JBLabel label(String text) {
        JBLabel label = new JBLabel(text);
        label.setToolTipText(text);
        label.setForeground(UIUtil.getContextHelpForeground());
        return label;
    }

    private static OnePixelSplitter splitter(boolean vertical, float proportion, String key, JComponent first, JComponent second) {
        OnePixelSplitter s = new OnePixelSplitter(vertical, proportion);
        s.setSplitterProportionKey(KEY + key);
        s.setHonorComponentsMinimumSize(false);
        s.setFirstComponent(first);
        s.setSecondComponent(second);
        return s;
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
