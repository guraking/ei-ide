package local.bootservers.vuereact;

import local.bootservers.BootServersBundle;
import local.bootservers.ui.DialogSize;
import local.bootservers.web.JsBenchDialog;
import local.bootservers.vuereact.VueReactExamples.CodeFile;
import local.bootservers.vuereact.VueReactExamples.Example;
import local.bootservers.vuereact.VueReactExamples.Framework;

import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.editor.ex.EditorEx;
import com.intellij.openapi.editor.highlighter.EditorHighlighter;
import com.intellij.openapi.editor.highlighter.EditorHighlighterFactory;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.util.text.HtmlChunk;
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
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBRadioButton;
import com.intellij.ui.components.JBTextArea;
import com.intellij.ui.components.panels.HorizontalLayout;
import com.intellij.ui.treeStructure.Tree;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.imageio.ImageIO;
import javax.swing.Action;
import javax.swing.ButtonGroup;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTree;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingConstants;
import javax.swing.event.DocumentEvent;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import javax.swing.tree.TreeSelectionModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.datatransfer.StringSelection;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Vue · React 작업대. 모달이 아니라 에디터를 오가며 쓴다. 처음에는 화면의 FIRST_SIZE 비율로 열고, 바꾼 크기는 IntelliJ 가 기억한다.
 * 왼쪽 위: 찾기 · 그룹별 예제 트리. 왼쪽 아래: 결과 그림 · 설명. 오른쪽: 코드(고쳐 쓸 수 있음). Vue ↔ React, TypeScript ↔ JavaScript 를 바꾸고
 * 파일이 여럿이면 콤보에서 고른다. 그림은 플러그인에 든 PNG 다(kit/boot-servers/vuereact-verify 가 찍음). 브라우저는 띄우지 않는다.
 */
public final class VueReactBenchDialog extends DialogWrapper {

    private static final Logger LOG = Logger.getInstance(VueReactBenchDialog.class);
    private static final double FIRST_SIZE = 0.75;
    private static final String KEY = "KingGura.VueReactBench.";
    private static final String REACT_KEY = KEY + "react";
    private static final String JS_KEY = KEY + "javaScript";
    private static final float LEFT_SPLIT = 0.36f;
    private static final float TREE_SPLIT = 0.55f;
    private static final int PADDING = 6;
    /** 찾기 글이 이보다 길거나 여러 줄이면 에디터에서 고른 글을 찾기 칸에 넣지 않는다. */
    private static final int SEARCH_LIMIT = 40;
    private static final Color ERROR = JBColor.namedColor("Label.errorForeground", new JBColor(0xC7222D, 0xFF5261));

    private final Project project;
    private final List<Example> examples;
    private final List<String> haystacks = new ArrayList<>();
    private final SearchTextField search = new SearchTextField(false);
    private final Tree tree = new Tree(new DefaultMutableTreeNode());
    private final JBTextArea description = new JBTextArea();
    private final PicturePanel picture = new PicturePanel();
    private final ComboBox<String> fileBox = new ComboBox<>();
    private final EditorTextField code;
    private Framework framework;
    private boolean javaScript;
    /** 지금 보이는 예제의 파일들. */
    private List<CodeFile> files = List.of();
    private String extension = "vue";
    private boolean filling;
    private final JBLabel status = new JBLabel();
    private @Nullable Example shown;

    /** 작업대를 연다. find 는 처음 찾기 글(에디터에서 고른 글, 없으면 null). */
    public static void open(Project project, @Nullable String find) {
        List<Example> examples;
        try {
            examples = VueReactExamples.load();
        } catch (IOException | IllegalArgumentException e) {
            LOG.warn(e);
            examples = List.of();
        }
        new VueReactBenchDialog(project, find, examples).show();
    }

    private VueReactBenchDialog(Project project, @Nullable String find, List<Example> examples) {
        super(project, null, true, IdeModalityType.MODELESS);
        this.project = project;
        this.examples = examples;
        for (Example e : examples) {
            haystacks.add(haystack(e));
        }
        framework = PropertiesComponent.getInstance().getBoolean(REACT_KEY) ? Framework.REACT : Framework.VUE;
        javaScript = PropertiesComponent.getInstance().getBoolean(JS_KEY);
        code = codeField();
        setTitle(BootServersBundle.message("vuereact.title"));
        setModal(false);
        getCancelAction().putValue(Action.NAME, BootServersBundle.message("vuereact.close"));
        init();
        if (examples.isEmpty()) {
            setStatus(BootServersBundle.message("vuereact.examples.failed"), true);
            return;
        }
        if (find != null && !find.isBlank() && find.length() <= SEARCH_LIMIT && !find.contains("\n")) {
            search.setText(find.strip());
        }
        showTree();
        if (tree.getModel().getChildCount(tree.getModel().getRoot()) == 0) {
            // 에디터에서 고른 글로 찾은 예제가 없으면 찾기를 비우고 전부 보인다
            search.setText("");
        }
        selectFirst();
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
    protected Action @NotNull [] createActions() {
        return new Action[]{getCancelAction()};
    }

    @Override
    protected @NotNull JComponent createCenterPanel() {
        fileBox.addActionListener(e -> {
            if (!filling) {
                showFile();
            }
        });
        OnePixelSplitter left = splitter(true, TREE_SPLIT, "treeSplit",
                column(label(BootServersBundle.message("vuereact.examples", examples.size())), examplePanel()), shapePanel());
        OnePixelSplitter main = splitter(false, LEFT_SPLIT, "leftSplit", left, codePanel());

        JPanel root = new JPanel(new BorderLayout()) {
            @Override
            public Dimension getMinimumSize() {
                return new Dimension(0, 0);
            }
        };
        root.add(main, BorderLayout.CENTER);
        status.setBorder(JBUI.Borders.emptyTop(PADDING));
        root.add(status, BorderLayout.SOUTH);
        return root;
    }

    /** 코드 영역. 머리줄 둘: Vue · React 와 TypeScript · JavaScript 고르기 / 파일 콤보와 복사 · 에디터에 넣기. */
    private JComponent codePanel() {
        JPanel kinds = new JPanel(new FlowLayout(FlowLayout.LEADING, JBUI.scale(PADDING), 0));
        ButtonGroup frameworks = new ButtonGroup();
        for (Framework f : Framework.values()) {
            radio(kinds, frameworks, f.label, f == framework, () -> {
                framework = f;
                PropertiesComponent.getInstance().setValue(REACT_KEY, f == Framework.REACT);
            });
        }
        JPanel languages = new JPanel(new FlowLayout(FlowLayout.TRAILING, JBUI.scale(PADDING), 0));
        ButtonGroup languageGroup = new ButtonGroup();
        for (boolean js : new boolean[]{false, true}) {
            radio(languages, languageGroup, BootServersBundle.message(js ? "vuereact.js" : "vuereact.ts"), js == javaScript, () -> {
                javaScript = js;
                PropertiesComponent.getInstance().setValue(JS_KEY, js);
            });
        }
        JPanel links = new JPanel(new HorizontalLayout(JBUI.scale(PADDING), SwingConstants.CENTER));
        links.setBorder(JBUI.Borders.emptyRight(PADDING));
        links.add(new ActionLink(BootServersBundle.message("vuereact.copy"), e -> {
            CopyPasteManager.getInstance().setContents(new StringSelection(code.getText()));
            setStatus(BootServersBundle.message("vuereact.copied"), false);
        }));
        links.add(new ActionLink(BootServersBundle.message("vuereact.copyAll"), e -> {
            copyAll();
        }));
        links.add(new ActionLink(BootServersBundle.message("vuereact.insert"), e -> {
            insert(code.getText());
        }));
        JPanel kindRow = new JPanel(new BorderLayout(JBUI.scale(PADDING), 0));
        kindRow.add(kinds, BorderLayout.WEST);
        kindRow.add(languages, BorderLayout.EAST);
        JPanel fileRow = new JPanel(new BorderLayout(JBUI.scale(PADDING), 0));
        fileRow.add(fileBox, BorderLayout.CENTER);
        fileRow.add(links, BorderLayout.EAST);
        JPanel head = new JPanel(new BorderLayout(0, JBUI.scale(PADDING / 2)));
        head.add(kindRow, BorderLayout.NORTH);
        head.add(fileRow, BorderLayout.CENTER);
        head.setBorder(JBUI.Borders.compound(JBUI.Borders.customLineBottom(JBColor.border()), JBUI.Borders.empty(PADDING / 2, PADDING)));
        JPanel panel = new JPanel(new BorderLayout());
        panel.add(head, BorderLayout.NORTH);
        panel.add(code, BorderLayout.CENTER);
        return panel;
    }

    private void radio(JPanel row, ButtonGroup group, String text, boolean selected, Runnable pick) {
        JBRadioButton button = new JBRadioButton(text, selected);
        button.addActionListener(e -> {
            pick.run();
            showFiles((String) fileBox.getSelectedItem());
        });
        group.add(button);
        row.add(button);
    }

    /** 파일이 여럿이면 파일마다 이름 주석을 앞에 붙여 한 번에 복사한다. 보고 있는 파일은 고친 글로 담는다. */
    private void copyAll() {
        StringBuilder all = new StringBuilder();
        for (int i = 0; i < files.size(); i++) {
            CodeFile f = files.get(i);
            all.append(all.isEmpty() ? "" : "\n");
            all.append(f.name().endsWith(".vue") ? "<!-- " + f.name() + " -->" : f.name().endsWith(".css") ? "/* " + f.name() + " */" : "// " + f.name());
            all.append('\n').append((i == fileBox.getSelectedIndex() ? code.getText() : f.text()).stripTrailing()).append('\n');
        }
        CopyPasteManager.getInstance().setContents(new StringSelection(all.toString()));
        setStatus(BootServersBundle.message("vuereact.copiedAll", files.size()), false);
    }

    /** 고른 예제의 그림과 그 아래 설명. */
    private JComponent shapePanel() {
        description.setEditable(false);
        description.setFont(JBFont.label());
        description.setLineWrap(true);
        description.setWrapStyleWord(true);
        description.setOpaque(false);
        description.setBorder(JBUI.Borders.empty(PADDING));
        description.setText(BootServersBundle.message("vuereact.intro"));
        JPanel body = new JPanel(new BorderLayout());
        body.add(picture, BorderLayout.CENTER);
        body.add(description, BorderLayout.SOUTH);
        return column(label(BootServersBundle.message("vuereact.shape")), body);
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
                if (o instanceof Example e) {
                    append(e.title());
                    setToolTipText(e.title());
                } else if (o instanceof String group) {
                    append(group);
                    append("  " + ((DefaultMutableTreeNode) value).getChildCount(), SimpleTextAttributes.GRAYED_ATTRIBUTES);
                    setToolTipText(null);
                }
            }
        });
        tree.getEmptyText().setText(BootServersBundle.message("vuereact.examples.none"));
        tree.addTreeSelectionListener(e -> {
            DefaultMutableTreeNode node = (DefaultMutableTreeNode) tree.getLastSelectedPathComponent();
            if (node != null && node.getUserObject() instanceof Example example) {
                show(example);
            }
        });
        search.getTextEditor().getEmptyText().setText(BootServersBundle.message("vuereact.search"));
        search.addDocumentListener(new DocumentAdapter() {
            @Override
            protected void textChanged(@NotNull DocumentEvent e) {
                showTree();
            }
        });
        JPanel panel = new JPanel(new BorderLayout(0, JBUI.scale(PADDING)));
        JPanel searchRow = new JPanel(new BorderLayout());
        searchRow.add(search, BorderLayout.CENTER);
        searchRow.setBorder(JBUI.Borders.empty(PADDING, PADDING, 0, PADDING));
        panel.add(searchRow, BorderLayout.NORTH);
        JScrollPane treeScroll = ScrollPaneFactory.createScrollPane(tree, true);
        treeScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        panel.add(treeScroll, BorderLayout.CENTER);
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
            Example e = examples.get(i);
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

    /** 처음 열 때: 보이는 첫 예제를 골라 그림 · 코드를 채운다. */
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

    private static String haystack(Example e) {
        StringBuilder all = new StringBuilder(e.group()).append(' ').append(e.title()).append(' ').append(e.description()).append(' ').append(e.css());
        for (Framework f : Framework.values()) {
            for (CodeFile file : e.own(f)) {
                all.append(' ').append(file.name()).append(' ').append(file.text());
            }
        }
        return all.toString().toLowerCase(Locale.ROOT);
    }

    private void show(Example e) {
        if (e == shown) {
            return;
        }
        shown = e;
        description.setText(e.title() + "\n" + e.description());
        description.setCaretPosition(0);
        picture.show(e.image());
        setStatus("", false);
        showFiles(null);
    }

    /** 고른 예제를 고른 프레임워크 · 언어의 파일 목록으로 채운다. keep 과 확장자만 다른 파일이 있으면 그 파일을, 없으면 첫 파일을 보인다. */
    private void showFiles(@Nullable String keep) {
        if (shown == null) {
            return;
        }
        try {
            files = VueReactExamples.files(shown, framework, javaScript);
        } catch (IOException e) {
            LOG.warn(e);
            files = List.of();
            setStatus(BootServersBundle.message("vuereact.examples.failed"), true);
        }
        filling = true;
        fileBox.removeAllItems();
        for (CodeFile f : files) {
            fileBox.addItem(f.name());
        }
        for (int i = 0; i < files.size(); i++) {
            if (keep != null && sameFile(files.get(i).name(), keep)) {
                fileBox.setSelectedIndex(i);
            }
        }
        filling = false;
        fileBox.setEnabled(files.size() > 1);
        showFile();
    }

    /** useList.ts 와 useList.js 는 같은 파일로 본다. PartList.tsx 와 PartList.css 는 다르다. */
    private static boolean sameFile(String a, String b) {
        return a.endsWith(".css") == b.endsWith(".css") && a.substring(0, a.lastIndexOf('.')).equals(b.substring(0, b.lastIndexOf('.')));
    }

    private void showFile() {
        int index = fileBox.getSelectedIndex();
        CodeFile file = index < 0 ? null : files.get(index);
        if (file != null && !file.extension().equals(extension)) {
            extension = file.extension();
            if (code.getEditor() instanceof EditorEx editor) {
                editor.setHighlighter(highlighter());
            }
        }
        code.setText(file == null ? "" : file.text() + "\n");
        code.setCaretPosition(0);
        if (code.getEditor() != null) {
            code.getEditor().getScrollingModel().scrollVertically(0);
        }
    }

    private EditorHighlighter highlighter() {
        String name = "Example." + extension;
        return EditorHighlighterFactory.getInstance().createEditorHighlighter(project, new LightVirtualFile(name, JsBenchDialog.fileType(name), ""));
    }

    /** 글자 색을 입힌 코드 영역. 문서에 PSI 가 없어 오류 검사는 없다. */
    private EditorTextField codeField() {
        Document document = EditorFactory.getInstance().createDocument("");
        EditorTextField field = new EditorTextField(document, project, JsBenchDialog.fileType("Example." + extension), false, false);
        field.addSettingsProvider(e -> {
            e.setVerticalScrollbarVisible(true);
            e.setHorizontalScrollbarVisible(true);
            e.getSettings().setLineNumbersShown(true);
            e.getSettings().setFoldingOutlineShown(false);
            e.getSettings().setAdditionalLinesCount(0);
            e.getContentComponent().setBorder(JBUI.Borders.empty(PADDING));
            e.setBorder(JBUI.Borders.empty());
            e.setHighlighter(highlighter());
        });
        field.setBorder(JBUI.Borders.empty());
        return field;
    }

    /** 지금 열려 있는 에디터의 커서 자리(고른 글이 있으면 그 글 대신)에 넣고 커서를 그 뒤로 옮긴다. */
    private void insert(String text) {
        Editor editor = FileEditorManager.getInstance(project).getSelectedTextEditor();
        if (editor == null || editor.isDisposed()) {
            setStatus(BootServersBundle.message("vuereact.insert.none"), true);
            return;
        }
        Document document = editor.getDocument();
        if (editor.isViewer() || !ReadonlyStatusHandler.ensureDocumentWritable(project, document)) {
            setStatus(BootServersBundle.message("vuereact.insert.readonly"), true);
            return;
        }
        WriteCommandAction.runWriteCommandAction(project, BootServersBundle.message("vuereact.insert"), null, () -> {
            int start = editor.getSelectionModel().getSelectionStart();
            String before = document.getImmutableCharSequence().subSequence(document.getLineStartOffset(document.getLineNumber(start)), start).toString();
            // 들여 쓴 줄에 넣으면 다음 줄들도 같은 만큼 들여 쓴다
            String indented = before.isBlank() ? text.replaceAll("\n(?!\n|$)", "\n" + before) : text;
            document.replaceString(start, editor.getSelectionModel().getSelectionEnd(), indented);
            editor.getCaretModel().moveToOffset(start + indented.length());
            editor.getSelectionModel().removeSelection();
        });
        VirtualFile file = FileDocumentManager.getInstance().getFile(document);
        setStatus(BootServersBundle.message("vuereact.inserted", file == null ? "" : file.getName()), false);
    }

    private void setStatus(String text, boolean error) {
        status.setForeground(error ? ERROR : UIUtil.getContextHelpForeground());
        status.setText(text.isEmpty() ? "" : HtmlChunk.text(text).wrapWith(HtmlChunk.html()).toString());
    }

    /** 영역 하나: 머리줄 아래 밑줄 한 줄, 그 아래 본문. */
    private static JComponent column(JComponent west, JComponent body) {
        JPanel head = new JPanel(new BorderLayout(JBUI.scale(PADDING), 0));
        head.add(west, BorderLayout.WEST);
        head.setBorder(JBUI.Borders.compound(JBUI.Borders.customLineBottom(JBColor.border()), JBUI.Borders.empty(PADDING / 2, PADDING)));
        JPanel panel = new JPanel(new BorderLayout());
        panel.add(head, BorderLayout.NORTH);
        panel.add(body, BorderLayout.CENTER);
        return panel;
    }

    private static JBLabel label(String text) {
        JBLabel label = new JBLabel(text);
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

    /** 예제 그림. 영역에 맞춰 비율대로 줄여 가운데 위에 그리고, 찍은 크기(SHOT_SCALE 배로 찍음)보다 크게 늘리지 않는다. */
    private static final class PicturePanel extends JComponent {
        private static final double SHOT_SCALE = 2;
        private @Nullable BufferedImage image;
        /** 가로세로 반으로 줄인 그림. 반보다 작게 그릴 때 써서 얇은 테두리가 사라지지 않게 한다. */
        private @Nullable BufferedImage half;

        void show(String path) {
            image = null;
            try (InputStream in = VueReactBenchDialog.class.getResourceAsStream(path)) {
                image = in == null ? null : ImageIO.read(in);
            } catch (IOException e) {
                LOG.warn(e);
            }
            half = image == null ? null : halved(image);
            repaint();
        }

        private static BufferedImage halved(BufferedImage source) {
            int width = Math.max(1, source.getWidth() / 2);
            int height = Math.max(1, source.getHeight() / 2);
            BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = out.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(source, 0, 0, width, height, null);
            g.dispose();
            return out;
        }

        @Override
        protected void paintComponent(Graphics g) {
            int gap = JBUI.scale(PADDING);
            int width = getWidth() - gap * 2;
            int height = getHeight() - gap * 2;
            if (image == null || width <= 0 || height <= 0) {
                return;
            }
            double natural = JBUI.scale(1f) / SHOT_SCALE;
            double scale = Math.min(natural, Math.min((double) width / image.getWidth(), (double) height / image.getHeight()));
            int w = (int) Math.round(image.getWidth() * scale);
            int h = (int) Math.round(image.getHeight() * scale);
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
                g2.drawImage(w * g2.getTransform().getScaleX() * 2 <= image.getWidth() ? half : image, gap + (width - w) / 2, gap, w, h, null);
            } finally {
                g2.dispose();
            }
        }
    }
}
