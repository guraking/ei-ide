package local.bootservers.apicall;

import local.bootservers.BootServersBundle;
import local.bootservers.ui.ColumnShares;
import local.bootservers.ui.DialogSize;

import com.intellij.ide.util.PropertiesComponent;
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
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.text.HtmlChunk;
import com.intellij.testFramework.LightVirtualFile;
import com.intellij.ui.ClientProperty;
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
import com.intellij.ui.render.RenderingHelper;
import com.intellij.ui.table.JBTable;
import com.intellij.ui.treeStructure.Tree;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.Box;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTree;
import javax.swing.ScrollPaneConstants;
import javax.swing.event.DocumentEvent;
import javax.swing.table.DefaultTableModel;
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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 외부 API 호출 작업대. 모달이 아니라 에디터를 오가며 쓴다. 처음에는 화면의 FIRST_SIZE 비율로 열고, 바꾼 크기는 IntelliJ 가 기억한다.
 * 왼쪽: 찾기 · 그룹별 예제 트리 · 고른 예제 설명. 오른쪽 위: RestTemplate · WebClient · RestClient 를 바꿔 가며 보는 코드(고쳐 쓸 수 있음).
 * 오른쪽 아래: application.properties(있을 때) · 동작 테이블.
 * 동작 테이블은 예제마다 가짜 상대 서버를 실제로 불러 맞춘 결과다(kit/boot-servers/apicall-verify).
 */
public final class ApiCallDialog extends DialogWrapper {

    private static final Logger LOG = Logger.getInstance(ApiCallDialog.class);
    private static final double FIRST_SIZE = 0.75;
    private static final String KEY = "KingGura.ApiCallBench.";
    private static final String CLIENT_KEY = KEY + "client";
    private static final float LEFT_SPLIT = 0.26f;
    private static final float CODE_SPLIT = 0.6f;
    private static final int PADDING = 6;
    private static final int SETTINGS_ROWS = 3;
    private static final String JAVA_EXTENSION = "java";
    private static final double[] ROW_SHARES = {0.33, 0.29, 0.38};
    /** 찾기 글이 이보다 길거나 여러 줄이면 에디터에서 고른 글을 찾기 칸에 넣지 않는다. */
    private static final int SEARCH_LIMIT = 40;
    private static final Color ERROR = JBColor.namedColor("Label.errorForeground", new JBColor(0xC7222D, 0xFF5261));

    private final Project project;
    private final @Nullable Editor source;
    private final @Nullable RangeMarker target;
    private final List<ApiCallExamples.Example> examples;
    private final SearchTextField search = new SearchTextField(false);
    private final Tree tree = new Tree(new DefaultMutableTreeNode());
    private final JBTextArea description = new JBTextArea();
    private final EditorTextField code;
    private final JBLabel exampleCount = label("");
    private final JBLabel codeTitle = label("");
    private final JBTextArea settings = new JBTextArea(SETTINGS_ROWS, 0);
    private final JPanel settingsPanel = new JPanel(new BorderLayout());
    private final DefaultTableModel rows = new DefaultTableModel(new Object[]{
            BootServersBundle.message("apicall.col.when"), BootServersBundle.message("apicall.col.result"),
            BootServersBundle.message("apicall.col.note")}, 0) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };
    private final JBLabel status = new JBLabel();
    private final Action copyAction = action(BootServersBundle.message("apicall.copy"), this::copy);
    private final Action insertAction = action(BootServersBundle.message("apicall.insert"), this::insert);
    private ApiCallExamples.Client client = savedClient();
    private @Nullable ApiCallExamples.Example shown;

    /** 작업대를 연다. editor 는 열 때의 에디터(없으면 null), find 는 처음 찾기 글(에디터에서 고른 글, 없으면 null). */
    public static void open(Project project, @Nullable Editor editor, @Nullable String find) {
        List<ApiCallExamples.Example> examples;
        try {
            examples = ApiCallExamples.load();
        } catch (IOException | IllegalArgumentException e) {
            LOG.warn(e);
            examples = List.of();
        }
        new ApiCallDialog(project, editor, find, examples).show();
    }

    private ApiCallDialog(Project project, @Nullable Editor editor, @Nullable String find, List<ApiCallExamples.Example> examples) {
        super(project, null, true, IdeModalityType.MODELESS);
        this.project = project;
        this.examples = examples;
        this.source = editor;
        this.target = editor == null ? null : marker(editor);
        code = codeField();
        setTitle(BootServersBundle.message("apicall.title"));
        setModal(false);
        getCancelAction().putValue(Action.NAME, BootServersBundle.message("apicall.close"));
        insertAction.setEnabled(target != null);
        init();
        if (examples.isEmpty()) {
            setStatus(BootServersBundle.message("apicall.examples.failed"), true);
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

    /** 마지막에 고른 클라이언트. 처음이거나 저장된 값이 이상하면 RestTemplate. */
    private static ApiCallExamples.Client savedClient() {
        String saved = PropertiesComponent.getInstance().getValue(CLIENT_KEY);
        for (ApiCallExamples.Client c : ApiCallExamples.Client.values()) {
            if (c.name().equals(saved)) {
                return c;
            }
        }
        return ApiCallExamples.Client.REST_TEMPLATE;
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
        return new Action[]{copyAction};
    }

    @Override
    protected Action @NotNull [] createActions() {
        return new Action[]{insertAction, getCancelAction()};
    }

    /** 넣기는 파란 단추로 보이되 Enter 기본 단추로 두지 않는다(코드 영역에서 Enter 가 줄바꿈이 되게). */
    @Override
    protected JButton createJButtonForAction(Action action) {
        JButton b = super.createJButtonForAction(action);
        if (action == insertAction) {
            b.putClientProperty(com.intellij.ide.ui.laf.darcula.ui.DarculaButtonUI.DEFAULT_STYLE_KEY, true);
        }
        return b;
    }

    @Override
    protected @NotNull JComponent createCenterPanel() {
        JComponent clients = clientButtons();
        JComponent codeColumn = column(codeTitle, clients, code);

        settings.setEditable(false);
        settings.setFont(EditorColorsManager.getInstance().getGlobalScheme().getFont(EditorFontType.PLAIN));
        settings.setBorder(JBUI.Borders.empty(PADDING));
        settingsPanel.add(column(label(BootServersBundle.message("apicall.settings")), null, settings), BorderLayout.CENTER);
        settingsPanel.setVisible(false);

        JBTable table = new JBTable(rows);
        table.setShowGrid(false);
        table.getEmptyText().setText(BootServersBundle.message("apicall.rows.none"));
        ColumnShares.remember(table, KEY + "rowWidths", ROW_SHARES);
        JPanel behavior = new JPanel(new BorderLayout());
        behavior.add(settingsPanel, BorderLayout.NORTH);
        behavior.add(column(label(BootServersBundle.message("apicall.rows")), null, ScrollPaneFactory.createScrollPane(table, true)), BorderLayout.CENTER);

        OnePixelSplitter right = splitter(true, CODE_SPLIT, "codeSplit", codeColumn, behavior);
        OnePixelSplitter main = splitter(false, LEFT_SPLIT, "leftSplit",
                column(exampleCount, (JComponent) Box.createVerticalStrut(clients.getPreferredSize().height), examplePanel()), right);

        JPanel root = new JPanel(new BorderLayout()) {
            @Override
            public Dimension getMinimumSize() {
                return new Dimension(0, 0);
            }
        };
        root.add(main, BorderLayout.CENTER);
        status.setBorder(JBUI.Borders.emptyTop(PADDING));
        root.add(status, BorderLayout.SOUTH);
        Disposer.register(getDisposable(), () -> {
            if (target != null) {
                target.dispose();
            }
        });
        return root;
    }

    private JComponent clientButtons() {
        JPanel panel = new JPanel(new FlowLayout(FlowLayout.RIGHT, JBUI.scale(PADDING), 0));
        ButtonGroup group = new ButtonGroup();
        for (ApiCallExamples.Client c : ApiCallExamples.Client.values()) {
            JBRadioButton button = new JBRadioButton(c.label(), c == client);
            button.addActionListener(e -> choose(c));
            group.add(button);
            panel.add(button);
        }
        return panel;
    }

    /** 클라이언트를 바꾼다. 보던 예제가 그 클라이언트에 없으면 보이는 첫 예제를 고른다. */
    private void choose(ApiCallExamples.Client picked) {
        if (picked == client) {
            return;
        }
        client = picked;
        PropertiesComponent.getInstance().setValue(CLIENT_KEY, picked.name());
        ApiCallExamples.Example before = shown;
        shown = null;
        if (before != null && before.codes().containsKey(picked)) {
            show(before);
        }
        showTree();
        if (shown == null) {
            if (tree.getModel().getChildCount(tree.getModel().getRoot()) == 0) {
                // 찾은 예제가 이 클라이언트에는 없으면 찾기를 비우고 전부 보인다
                search.setText("");
            }
            selectFirst();
        }
    }

    private JComponent examplePanel() {
        // 좁은 칸에서 긴 제목의 끝을 「...」 로 줄인다
        ClientProperty.put(tree, RenderingHelper.SHRINK_LONG_RENDERER, true);
        tree.setRootVisible(false);
        tree.setShowsRootHandles(true);
        tree.getSelectionModel().setSelectionMode(TreeSelectionModel.SINGLE_TREE_SELECTION);
        tree.setCellRenderer(new ColoredTreeCellRenderer() {
            @Override
            public void customizeCellRenderer(@NotNull JTree t, Object value, boolean selected, boolean expanded, boolean leaf, int row,
                                              boolean focus) {
                Object o = ((DefaultMutableTreeNode) value).getUserObject();
                if (o instanceof ApiCallExamples.Example e) {
                    appendWithClipping(e.title(), DefaultFragmentTextClipper.INSTANCE);
                    setToolTipText(e.title());
                } else if (o instanceof String group) {
                    append(group);
                    append("  " + ((DefaultMutableTreeNode) value).getChildCount(), SimpleTextAttributes.GRAYED_ATTRIBUTES);
                    setToolTipText(null);
                }
            }
        });
        tree.getEmptyText().setText(BootServersBundle.message("apicall.examples.none"));
        tree.addTreeSelectionListener(e -> {
            DefaultMutableTreeNode node = (DefaultMutableTreeNode) tree.getLastSelectedPathComponent();
            if (node != null && node.getUserObject() instanceof ApiCallExamples.Example example) {
                show(example);
            }
        });
        search.getTextEditor().getEmptyText().setText(BootServersBundle.message("apicall.search"));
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
        description.setText(BootServersBundle.message("apicall.intro"));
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

    /** 고른 클라이언트에 있고 찾기 글의 단어가 모두 들어간 예제만 그룹별로 보인다. 찾는 중이면 그룹을 다 펼치고, 아니면 고른 예제의 그룹만 펼친다. */
    private void showTree() {
        String[] words = search.getText().strip().toLowerCase(Locale.ROOT).split("\\s+");
        boolean searching = !search.getText().isBlank();
        Map<String, DefaultMutableTreeNode> groups = new LinkedHashMap<>();
        DefaultMutableTreeNode root = new DefaultMutableTreeNode();
        DefaultMutableTreeNode keep = null;
        int count = 0;
        for (ApiCallExamples.Example e : examples) {
            String code = e.codes().get(client);
            if (code == null) {
                continue;
            }
            String text = (e.group() + " " + e.title() + " " + e.description() + " " + code).toLowerCase(Locale.ROOT);
            boolean all = true;
            for (String w : words) {
                if (!text.contains(w)) {
                    all = false;
                    break;
                }
            }
            if (!all) {
                continue;
            }
            count++;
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
        exampleCount.setText(BootServersBundle.message("apicall.examples", count));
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

    /** 처음 열 때: 보이는 첫 예제를 골라 코드 · 동작을 채운다. */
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

    private void show(ApiCallExamples.Example e) {
        if (e == shown) {
            return;
        }
        shown = e;
        description.setText(e.title() + "\n" + e.description());
        description.setCaretPosition(0);
        String title = BootServersBundle.message(codeTitleKey(e));
        codeTitle.setText(title);
        codeTitle.setToolTipText(title);
        code.setText(e.codes().get(client));
        settings.setText(e.settings());
        settingsPanel.setVisible(!e.settings().isEmpty());
        rows.setRowCount(0);
        for (ApiCallExamples.Row r : e.rows().get(client)) {
            rows.addRow(new Object[]{r.when(), r.result(), r.note()});
        }
        setStatus("", false);
    }

    /** 코드 머리줄 글의 키: 이 코드가 되는 Spring Boot 판. */
    private String codeTitleKey(ApiCallExamples.Example e) {
        if (client == ApiCallExamples.Client.REST_CLIENT) {
            return "apicall.code.restClient";
        }
        if (e.title().endsWith(ApiCallExamples.BOOT2_ONLY)) {
            return "apicall.code.boot2";
        }
        return e.title().endsWith(ApiCallExamples.BOOT3_ONLY) ? "apicall.code.boot3" : "apicall.code";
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
                    new LightVirtualFile("ApiCall." + JAVA_EXTENSION, type, "")));
        });
        field.setBorder(JBUI.Borders.empty());
        return field;
    }

    private void copy() {
        CopyPasteManager.getInstance().setContents(new StringSelection(code.getText()));
        setStatus(BootServersBundle.message("apicall.copied"), false);
    }

    private void insert() {
        if (target == null || source == null || source.isDisposed() || !target.isValid()) {
            setStatus(BootServersBundle.message("apicall.insert.gone"), true);
            return;
        }
        Document document = target.getDocument();
        if (!document.isWritable()) {
            setStatus(BootServersBundle.message("apicall.insert.readonly"), true);
            return;
        }
        String text = code.getText();
        WriteCommandAction.runWriteCommandAction(project, BootServersBundle.message("apicall.insert"), null,
                () -> document.replaceString(target.getStartOffset(), target.getEndOffset(), text));
        setStatus(BootServersBundle.message("apicall.inserted"), false);
    }

    private void setStatus(String text, boolean error) {
        status.setForeground(error ? ERROR : UIUtil.getContextHelpForeground());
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
