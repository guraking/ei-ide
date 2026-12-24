package local.bootservers.filebench;

import local.bootservers.BootServersBundle;
import local.bootservers.lambda.LambdaBench;
import local.bootservers.lambda.LambdaBenchDialog;
import local.bootservers.ui.DialogSize;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.editor.RangeMarker;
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
import com.intellij.ui.ColoredTreeCellRenderer;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.EditorTextField;
import com.intellij.ui.JBColor;
import com.intellij.ui.OnePixelSplitter;
import com.intellij.ui.ScrollPaneFactory;
import com.intellij.ui.SearchTextField;
import com.intellij.ui.SimpleTextAttributes;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBTextArea;
import com.intellij.ui.treeStructure.Tree;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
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
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 파일 처리 작업대. 모달이 아니라 에디터를 오가며 쓴다. 처음에는 화면의 FIRST_SIZE 비율로 열고, 바꾼 크기는 IntelliJ 가 기억한다.
 * 왼쪽: 찾기 · 그룹별 예제 트리 · 고른 예제 설명. 가운데: 메서드 · 사용 코드. 오른쪽: 샘플 파일 · 출력 · 실행 뒤 파일.
 * 예제를 고르면 미리 돌린 결과(FileResults)를 보이고, 「실행」 을 눌러야 돌린다. 라이브러리 · 서버가 필요한 예제는 돌리지 않는다.
 */
public final class FileBenchDialog extends DialogWrapper {

    private static final Logger LOG = Logger.getInstance(FileBenchDialog.class);
    private static final double FIRST_SIZE = 0.8;
    private static final String KEY = "KingGura.FileBench.";
    private static final float LEFT_SPLIT = 0.24f;
    private static final float CENTER_SPLIT = 0.56f;
    private static final float MEMBERS_SPLIT = 0.65f;
    private static final float SAMPLE_SPLIT = 0.33f;
    private static final float OUTPUT_SPLIT = 0.5f;
    private static final int PADDING = 6;
    private static final String JAVA_EXTENSION = "java";
    private static final String RUN_SHORTCUT = "control ENTER";
    /** 찾기 글이 이보다 길거나 여러 줄이면 에디터에서 고른 글을 찾기 칸에 넣지 않는다. */
    private static final int SEARCH_LIMIT = 40;
    private static final Color ERROR = JBColor.namedColor("Label.errorForeground", new JBColor(0xC7222D, 0xFF5261));
    private static final Color SUCCESS = JBColor.namedColor("Label.successForeground", new JBColor(0x208A3C, 0x5FB865));

    /** 샘플 영역의 한 항목. sample 이 null 이면 준비 코드. 글은 고친 대로 들고 있는다. */
    private static final class Input {
        final @Nullable FileExamples.Sample sample;
        String text;

        Input(@Nullable FileExamples.Sample sample, String text) {
            this.sample = sample;
            this.text = text;
        }

        @Override
        public String toString() {
            return sample == null ? BootServersBundle.message("filebench.setup") : sample.toString();
        }
    }

    private final Project project;
    private final @Nullable Editor source;
    private final @Nullable RangeMarker target;
    private final List<FileExamples.Example> examples;
    private final Map<String, FileResults.Saved> results;
    private final List<String> haystacks = new ArrayList<>();
    private final SearchTextField search = new SearchTextField(false);
    private final Tree tree = new Tree(new DefaultMutableTreeNode());
    private final JBTextArea description = new JBTextArea();
    private final EditorTextField members;
    private final EditorTextField usage;
    private final ComboBox<Input> inputs = new ComboBox<>();
    private final JBTextArea inputText = new JBTextArea();
    private final JBTextArea output = new JBTextArea();
    private final ComboBox<FileBench.OutFile> outFiles = new ComboBox<>();
    private final JBTextArea outText = new JBTextArea();
    private final JBLabel status = new JBLabel();
    private final ActionLink dependencyLink = new ActionLink(BootServersBundle.message("filebench.dependency.copy"), e -> {
        copyDependencies();
    });
    private final Action runAction = action(BootServersBundle.message("filebench.run"), this::run);
    private final Action stopAction = action(BootServersBundle.message("filebench.stop"), this::stop);
    private final Action copyAction = action(BootServersBundle.message("filebench.copy"), this::copy);
    private final Action insertAction = action(BootServersBundle.message("filebench.insert"), this::insert);
    private @Nullable FileExamples.Example shown;
    private @Nullable Input input;
    private @Nullable LambdaBench.Run running;

    /** 작업대를 연다. editor 는 열 때의 에디터(없으면 null), find 는 처음 찾기 글(없으면 null). */
    public static void open(Project project, @Nullable Editor editor, @Nullable String find) {
        List<FileExamples.Example> examples = List.of();
        Map<String, FileResults.Saved> results = Map.of();
        try {
            examples = FileExamples.load();
            results = FileResults.load();
        } catch (IOException | RuntimeException e) {
            LOG.warn(e);
        }
        new FileBenchDialog(project, editor, find, examples, results).show();
    }

    private FileBenchDialog(Project project, @Nullable Editor editor, @Nullable String find, List<FileExamples.Example> examples,
                            Map<String, FileResults.Saved> results) {
        super(project, null, true, IdeModalityType.MODELESS);
        this.project = project;
        this.examples = examples;
        this.results = results;
        this.source = editor;
        this.target = editor == null ? null : marker(editor);
        for (FileExamples.Example e : examples) {
            haystacks.add((e.group() + " " + e.title() + " " + e.description() + " " + e.needs() + " " + String.join(" ", e.dependencies()) + " "
                    + e.members() + " " + e.usage()).toLowerCase(Locale.ROOT));
        }
        members = codeField();
        usage = codeField();
        setTitle(BootServersBundle.message("filebench.title"));
        setModal(false);
        getCancelAction().putValue(Action.NAME, BootServersBundle.message("filebench.close"));
        insertAction.setEnabled(target != null);
        stopAction.setEnabled(false);
        init();
        if (examples.isEmpty()) {
            runAction.setEnabled(false);
            setStatus(BootServersBundle.message("filebench.examples.failed"), ERROR);
            return;
        }
        if (find != null && !find.isBlank() && find.length() <= SEARCH_LIMIT && !find.contains("\n")) {
            search.setText(find.strip());
        }
        showTree();
        if (tree.getModel().getChildCount(tree.getModel().getRoot()) == 0) {
            // 고른 글로 찾은 예제가 없으면 찾기를 비우고 전부 보인다
            search.setText("");
        }
        selectFirst();
    }

    private static RangeMarker marker(Editor editor) {
        RangeMarker m = editor.getDocument().createRangeMarker(editor.getSelectionModel().getSelectionStart(),
                editor.getSelectionModel().getSelectionEnd());
        m.setGreedyToLeft(true);
        m.setGreedyToRight(true);
        return m;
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
        return new Action[]{runAction, stopAction, copyAction};
    }

    @Override
    protected Action @NotNull [] createActions() {
        return new Action[]{insertAction, getCancelAction()};
    }

    /** 실행은 파란 단추로 보이되 Enter 기본 단추로 두지 않는다(코드 · 샘플 영역에서 Enter 가 줄바꿈이 되게). */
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
        dependencyLink.setVisible(false);
        OnePixelSplitter code = splitter(true, MEMBERS_SPLIT, "membersSplit",
                column(label(BootServersBundle.message("filebench.members")), dependencyLink, members),
                column(label(BootServersBundle.message("filebench.usage")), null, usage));

        inputs.addActionListener(e -> {
            showInput((Input) inputs.getSelectedItem());
        });
        inputText.getEmptyText().setFont(JBFont.label());
        inputText.getEmptyText().setText(BootServersBundle.message("filebench.samples.empty"));
        output.setEditable(false);
        output.getEmptyText().setFont(JBFont.label());
        output.getEmptyText().setText(BootServersBundle.message("filebench.output.empty"));
        outFiles.addActionListener(e -> {
            FileBench.OutFile f = (FileBench.OutFile) outFiles.getSelectedItem();
            outText.setText(f == null ? "" : f.text());
            outText.setCaretPosition(0);
        });
        outText.setEditable(false);
        outText.getEmptyText().setFont(JBFont.label());
        outText.getEmptyText().setText(BootServersBundle.message("filebench.files.empty"));
        for (JBTextArea area : new JBTextArea[]{inputText, output, outText}) {
            area.setFont(UIUtil.getFontWithFallback(EditorColorsManager.getInstance().getGlobalScheme().getFont(EditorFontType.PLAIN)));
            area.setBorder(JBUI.Borders.empty(PADDING));
        }
        status.setAllowAutoWrapping(true);
        status.setBorder(JBUI.Borders.compound(JBUI.Borders.customLineTop(JBColor.border()), JBUI.Borders.empty(PADDING)));
        OnePixelSplitter outs = splitter(true, OUTPUT_SPLIT, "outputSplit",
                column(label(BootServersBundle.message("filebench.output")), null, ScrollPaneFactory.createScrollPane(output, true)),
                column(label(BootServersBundle.message("filebench.files")), null, chooser(outFiles, outText)));
        JPanel result = new JPanel(new BorderLayout());
        result.add(splitter(true, SAMPLE_SPLIT, "sampleSplit",
                column(label(BootServersBundle.message("filebench.samples")), null, chooser(inputs, inputText)), outs), BorderLayout.CENTER);
        result.add(status, BorderLayout.SOUTH);

        OnePixelSplitter center = splitter(false, CENTER_SPLIT, "centerSplit", code, result);
        OnePixelSplitter main = splitter(false, LEFT_SPLIT, "leftSplit",
                column(label(BootServersBundle.message("filebench.examples", examples.size())), null, examplePanel()), center);
        JPanel root = new JPanel(new BorderLayout()) {
            @Override
            public Dimension getMinimumSize() {
                return new Dimension(0, 0);
            }
        };
        root.add(main, BorderLayout.CENTER);
        // 대화창에서는 IntelliJ 가 액션의 Ctrl+Enter 를 부르지 않아 Swing 키로 받는다
        root.registerKeyboardAction(e -> run(), KeyStroke.getKeyStroke(RUN_SHORTCUT), JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);
        Disposer.register(getDisposable(), () -> {
            stop();
            if (target != null) {
                target.dispose();
            }
        });
        return root;
    }

    /** 파일 고르기 목록 상자(폭을 다 채움) 아래에 그 내용. */
    private static JComponent chooser(ComboBox<?> files, JBTextArea text) {
        // 긴 경로가 있어도 칸이 넓어지지 않게 최소 폭만 갖고, 폭은 줄이 정한다
        files.setMinimumAndPreferredWidth(JBUI.scale(1));
        JPanel row = new JPanel(new BorderLayout());
        row.add(files, BorderLayout.CENTER);
        row.setBorder(JBUI.Borders.empty(PADDING / 2, PADDING, 0, PADDING));
        JPanel panel = new JPanel(new BorderLayout());
        panel.add(row, BorderLayout.NORTH);
        panel.add(ScrollPaneFactory.createScrollPane(text, true), BorderLayout.CENTER);
        return panel;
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
                if (o instanceof FileExamples.Example e) {
                    append(e.title());
                    setToolTipText(e.title());
                } else if (o instanceof String group) {
                    append(group);
                    append("  " + ((DefaultMutableTreeNode) value).getChildCount(), SimpleTextAttributes.GRAYED_ATTRIBUTES);
                    setToolTipText(null);
                }
            }
        });
        tree.getEmptyText().setText(BootServersBundle.message("filebench.examples.none"));
        tree.addTreeSelectionListener(e -> {
            DefaultMutableTreeNode node = (DefaultMutableTreeNode) tree.getLastSelectedPathComponent();
            if (node != null && node.getUserObject() instanceof FileExamples.Example example) {
                show(example);
            }
        });
        search.getTextEditor().getEmptyText().setText(BootServersBundle.message("filebench.search"));
        search.addDocumentListener(new DocumentAdapter() {
            @Override
            protected void textChanged(@NotNull DocumentEvent e) {
                showTree();
            }
        });
        description.setEditable(false);
        description.setFont(JBFont.label());
        description.setLineWrap(true);
        description.setWrapStyleWord(true);
        description.setOpaque(false);
        description.setBorder(JBUI.Borders.compound(JBUI.Borders.customLineTop(JBColor.border()), JBUI.Borders.empty(PADDING)));
        description.setText(BootServersBundle.message("filebench.intro"));
        JPanel panel = new JPanel(new BorderLayout(0, JBUI.scale(PADDING)));
        JPanel searchRow = new JPanel(new BorderLayout());
        searchRow.add(search, BorderLayout.CENTER);
        searchRow.setBorder(JBUI.Borders.empty(PADDING, PADDING, 0, PADDING));
        panel.add(searchRow, BorderLayout.NORTH);
        JScrollPane treeScroll = ScrollPaneFactory.createScrollPane(tree, true);
        treeScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        panel.add(treeScroll, BorderLayout.CENTER);
        panel.add(description, BorderLayout.SOUTH);
        return panel;
    }

    /** 찾기 글의 단어가 모두 들어간 예제만 그룹별로 보인다. 찾는 중이면 그룹을 다 펼치고, 아니면 고른 예제의 그룹만 펼친다. */
    private void showTree() {
        String[] words = search.getText().strip().toLowerCase(Locale.ROOT).split("\\s+");
        boolean searching = !search.getText().isBlank();
        Map<String, DefaultMutableTreeNode> groups = new LinkedHashMap<>();
        DefaultMutableTreeNode root = new DefaultMutableTreeNode();
        DefaultMutableTreeNode keep = null;
        for (int i = 0; i < examples.size(); i++) {
            boolean all = true;
            for (String w : words) {
                if (!w.isEmpty() && !haystacks.get(i).contains(w)) {
                    all = false;
                    break;
                }
            }
            if (!all) {
                continue;
            }
            FileExamples.Example e = examples.get(i);
            DefaultMutableTreeNode group = groups.computeIfAbsent(e.group(), DefaultMutableTreeNode::new);
            if (group.getParent() == null) {
                root.add(group);
            }
            DefaultMutableTreeNode node = new DefaultMutableTreeNode(e);
            group.add(node);
            if (e == shown) {
                keep = node;
            }
        }
        tree.setModel(new DefaultTreeModel(root));
        for (int i = 0; i < root.getChildCount(); i++) {
            DefaultMutableTreeNode group = (DefaultMutableTreeNode) root.getChildAt(i);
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

    /** 처음 열 때: 보이는 첫 예제를 골라 코드 · 샘플 · 결과를 채운다. */
    private void selectFirst() {
        DefaultMutableTreeNode root = (DefaultMutableTreeNode) tree.getModel().getRoot();
        if (root.getChildCount() == 0) {
            return;
        }
        DefaultMutableTreeNode group = (DefaultMutableTreeNode) root.getChildAt(0);
        TreePath path = new TreePath(((DefaultMutableTreeNode) group.getChildAt(0)).getPath());
        tree.expandPath(path.getParentPath());
        tree.setSelectionPath(path);
        tree.scrollPathToVisible(path);
    }

    private void show(FileExamples.Example e) {
        if (e == shown) {
            return;
        }
        // 돌고 있던 앞 예제의 결과가 새 예제에 나오지 않게 끊는다
        stop();
        running = null;
        stopAction.setEnabled(false);
        shown = e;
        String needs = needs(e);
        description.setText(e.title() + "\n" + e.description() + (needs.isEmpty() ? "" : "\n" + BootServersBundle.message("filebench.needs", needs)));
        description.setCaretPosition(0);
        members.setText(e.members());
        usage.setText(e.usage());
        dependencyLink.setVisible(!e.dependencies().isEmpty());
        input = null;
        inputs.removeAllItems();
        for (FileExamples.Sample s : e.samples()) {
            inputs.addItem(new Input(s, s.text()));
        }
        if (!e.setup().isEmpty()) {
            inputs.addItem(new Input(null, e.setup()));
        }
        showInput((Input) inputs.getSelectedItem());
        runAction.setEnabled(e.runnable());
        FileResults.Saved saved = results.get(FileResults.key(e));
        showOutput(saved == null ? "" : saved.text(), saved == null ? List.of() : saved.files());
        setStatus(BootServersBundle.message(e.runnable() ? "filebench.status.saved" : "filebench.status.saved.server", needs), UIUtil.getContextHelpForeground());
    }

    /** 실행에 필요한 라이브러리 이름 · 서버. 없으면 빈 글. */
    private static String needs(FileExamples.Example e) {
        List<String> names = new ArrayList<>(e.dependencies());
        if (!e.needs().isEmpty()) {
            names.add(e.needs());
        }
        return String.join(", ", names);
    }

    /** 고른 샘플을 보인다. 보고 있던 샘플에서 고친 글은 그 항목에 담아 둔다. */
    private void showInput(@Nullable Input next) {
        keepInput();
        input = next;
        inputText.setText(next == null ? "" : next.text);
        inputText.setCaretPosition(0);
        inputText.setEnabled(next != null);
        inputs.setVisible(next != null);
    }

    private void keepInput() {
        if (input != null) {
            input.text = inputText.getText();
        }
    }

    private void showOutput(String text, List<FileBench.OutFile> files) {
        output.setText(text);
        output.setCaretPosition(0);
        outFiles.removeAllItems();
        for (FileBench.OutFile f : files) {
            outFiles.addItem(f);
        }
        outFiles.setSelectedItem(firstMade(files));
        outFiles.setVisible(!files.isEmpty());
    }

    /** 처음에 보일 파일: 샘플이 아닌 것(실행해서 생긴 것) 가운데 첫 번째, 없으면 맨 앞. */
    private @Nullable FileBench.OutFile firstMade(List<FileBench.OutFile> files) {
        for (FileBench.OutFile f : files) {
            boolean sample = false;
            if (shown != null) {
                for (FileExamples.Sample s : shown.samples()) {
                    sample |= s.path().equals(f.path());
                }
            }
            if (!sample) {
                return f;
            }
        }
        return files.isEmpty() ? null : files.get(0);
    }

    /** 자바 색을 입힌 코드 영역. 문서에 PSI 가 없어 빨간 줄(오류 검사)은 없고 글자 색만 입힌다. */
    private EditorTextField codeField() {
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
                    new LightVirtualFile("File." + JAVA_EXTENSION, type, "")));
        });
        field.setBorder(JBUI.Borders.empty());
        return field;
    }

    /** 풀 스레드에서 돌리고 결과를 창에 놓는다. 창을 닫거나 다른 예제를 고르면 끊는다. */
    private void run() {
        if (running != null || !runAction.isEnabled()) {
            return;
        }
        LambdaBenchDialog.Jdk jdk = LambdaBenchDialog.findJdk(project);
        if (jdk == null) {
            setStatus(BootServersBundle.message("filebench.jdk.missing", LambdaBench.MIN_FEATURE), ERROR);
            return;
        }
        keepInput();
        List<FileExamples.Sample> samples = new ArrayList<>();
        StringBuilder setup = new StringBuilder();
        for (int i = 0; i < inputs.getItemCount(); i++) {
            Input in = inputs.getItemAt(i);
            if (in.sample == null) {
                setup.append(in.text);
            } else {
                samples.add(new FileExamples.Sample(in.sample.path(), in.sample.charset(), in.sample.crlf(), in.text));
            }
        }
        String membersText = members.getText();
        String usageText = usage.getText();
        LambdaBench.Run run = new LambdaBench.Run();
        running = run;
        runAction.setEnabled(false);
        stopAction.setEnabled(true);
        setStatus(BootServersBundle.message("filebench.running"), UIUtil.getContextHelpForeground());
        ModalityState modality = ModalityState.stateForComponent(getContentPanel());
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            FileBench.Output result = null;
            String failure = null;
            try {
                result = FileBench.run(run, jdk.java(), membersText, usageText, samples, setup.toString());
            } catch (IllegalArgumentException e) {
                failure = e.getMessage();
            } catch (IOException | RuntimeException e) {
                LOG.warn(e);
                failure = BootServersBundle.message("filebench.start.failed", e.getMessage() == null ? e.toString() : e.getMessage());
            }
            FileBench.Output done = result;
            String error = failure;
            ApplicationManager.getApplication().invokeLater(() -> finished(run, done, error, jdk.label()), modality);
        });
    }

    private void stop() {
        LambdaBench.Run run = running;
        if (run != null) {
            run.stop();
        }
    }

    private void finished(LambdaBench.Run run, @Nullable FileBench.Output o, @Nullable String failure, String jdk) {
        if (running != run || isDisposed()) {
            return;
        }
        running = null;
        runAction.setEnabled(true);
        stopAction.setEnabled(false);
        if (o == null) {
            setStatus(failure == null ? "" : failure, ERROR);
            return;
        }
        showOutput(o.text(), o.files());
        LambdaBench.Result r = o.result();
        String seconds = String.format(Locale.ROOT, "%.2f", r.elapsedMs() / 1000.0);
        if (r.timedOut()) {
            setStatus(BootServersBundle.message("filebench.status.timeout", LambdaBench.TIMEOUT_MS / 1000), ERROR);
        } else if (r.truncated()) {
            setStatus(BootServersBundle.message("filebench.status.truncated"), ERROR);
        } else if (r.cancelled()) {
            setStatus(BootServersBundle.message("filebench.status.stopped"), ERROR);
        } else if (!r.compiled()) {
            setStatus(BootServersBundle.message("filebench.status.compile", seconds), ERROR);
        } else if (r.failed()) {
            setStatus(BootServersBundle.message("filebench.status.error", seconds), ERROR);
        } else {
            setStatus(BootServersBundle.message("filebench.status.ok", seconds, jdk), SUCCESS);
        }
    }

    private void copy() {
        String m = members.getText().strip();
        CopyPasteManager.getInstance().setContents(new StringSelection((m.isEmpty() ? "" : m + "\n\n") + usage.getText()));
        setStatus(BootServersBundle.message("filebench.copied"), UIUtil.getContextHelpForeground());
    }

    /** pom.xml 에 붙여 넣는 dependency 태그로 복사한다. */
    private void copyDependencies() {
        if (shown == null) {
            return;
        }
        StringBuilder out = new StringBuilder();
        for (String d : shown.dependencies()) {
            String[] p = d.split(":");
            out.append("<dependency>\n    <groupId>").append(p[0]).append("</groupId>\n    <artifactId>").append(p[1])
                    .append("</artifactId>\n    <version>").append(p[2]).append("</version>\n</dependency>\n");
        }
        CopyPasteManager.getInstance().setContents(new StringSelection(out.toString()));
        setStatus(BootServersBundle.message("filebench.dependency.copied"), UIUtil.getContextHelpForeground());
    }

    /** 메서드를 커서 자리에 넣고, 파일에 없는 import 는 위쪽 import 줄에 더한다. 메서드가 없는 예제는 사용 코드를 넣는다. */
    private void insert() {
        if (target == null || source == null || source.isDisposed() || !target.isValid()) {
            setStatus(BootServersBundle.message("filebench.insert.gone"), ERROR);
            return;
        }
        Document document = target.getDocument();
        if (!document.isWritable()) {
            setStatus(BootServersBundle.message("filebench.insert.readonly"), ERROR);
            return;
        }
        FileBench.Members m = FileBench.members(members.getText());
        String body = m.body().strip();
        String text = body.isEmpty() ? usage.getText().strip() : body;
        // 고른 글은 지워지므로 그 안의 import 는 없는 것으로 본다
        String rest = new StringBuilder(document.getText()).delete(target.getStartOffset(), target.getEndOffset()).toString();
        List<String> imports = FileBench.missingImports(rest, m.imports());
        WriteCommandAction.runWriteCommandAction(project, BootServersBundle.message("filebench.insert"), null, () -> {
            document.replaceString(target.getStartOffset(), target.getEndOffset(), text);
            if (!imports.isEmpty()) {
                int at = Math.min(FileBench.importOffset(document.getText()), target.getStartOffset());
                String lines = String.join("\n", imports) + "\n";
                boolean midLine = at > 0 && document.getCharsSequence().charAt(at - 1) != '\n';
                document.insertString(at, (midLine ? "\n" : "") + lines);
            }
        });
        setStatus(BootServersBundle.message("filebench.inserted", imports.size()), UIUtil.getContextHelpForeground());
    }

    private void setStatus(String text, Color color) {
        status.setForeground(color);
        // 영역이 좁으면 줄을 바꿔 다 보이게(JBLabel 은 HTML 문자열만 접는다)
        status.setText(text.isEmpty() ? "" : HtmlChunk.text(text).wrapWith(HtmlChunk.html()).toString());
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
