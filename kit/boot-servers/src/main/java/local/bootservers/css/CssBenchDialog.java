package local.bootservers.css;

import local.bootservers.BootServersBundle;
import local.bootservers.ui.ColumnShares;
import local.bootservers.ui.DialogSize;
import local.bootservers.web.JsBenchDialog;

import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.editor.highlighter.EditorHighlighterFactory;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.project.Project;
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
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBTextArea;
import com.intellij.ui.table.JBTable;
import com.intellij.ui.treeStructure.Tree;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.imageio.ImageIO;
import javax.swing.Action;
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
 * CSS 레이아웃 작업대. 모달이 아니라 에디터를 오가며 쓴다. 처음에는 화면의 FIRST_SIZE 비율로 열고, 바꾼 크기는 IntelliJ 가 기억한다.
 * 왼쪽 위: 찾기 · 그룹별 예제 트리. 왼쪽 아래: 고른 예제의 그림 · 설명. 오른쪽 위: HTML · CSS(고쳐 쓸 수 있음). 오른쪽 아래: 바꿀 값 테이블.
 * 그림은 플러그인에 든 PNG 다(kit/boot-servers/cssbench-verify 가 찍음). 회사 보안 프로그램에 걸리지 않게 브라우저는 띄우지 않는다.
 */
public final class CssBenchDialog extends DialogWrapper {

    private static final Logger LOG = Logger.getInstance(CssBenchDialog.class);
    private static final double FIRST_SIZE = 0.75;
    private static final String KEY = "KingGura.CssBench.";
    private static final String REACT_KEY = KEY + "react";
    private static final float LEFT_SPLIT = 0.34f;
    private static final float TREE_SPLIT = 0.5f;
    private static final float HTML_SPLIT = 0.5f;
    private static final float CODE_SPLIT = 0.7f;
    private static final int PADDING = 6;
    private static final String HTML_EXTENSION = "html";
    private static final String CSS_EXTENSION = "css";
    private static final double[] VALUE_SHARES = {0.45, 0.55};
    /** 찾기 글이 이보다 길거나 여러 줄이면 에디터에서 고른 글을 찾기 칸에 넣지 않는다. */
    private static final int SEARCH_LIMIT = 40;
    private static final Color ERROR = JBColor.namedColor("Label.errorForeground", new JBColor(0xC7222D, 0xFF5261));

    private final Project project;
    private final List<CssExamples.Example> examples;
    private final List<String> haystacks = new ArrayList<>();
    private final SearchTextField search = new SearchTextField(false);
    private final Tree tree = new Tree(new DefaultMutableTreeNode());
    private final JBTextArea description = new JBTextArea();
    private final PicturePanel picture = new PicturePanel();
    private final EditorTextField html;
    private final EditorTextField css;
    private final JBCheckBox reactBox = new JBCheckBox(BootServersBundle.message("css.react"),
            PropertiesComponent.getInstance().getBoolean(REACT_KEY));
    private final DefaultTableModel values = new DefaultTableModel(new Object[]{
            BootServersBundle.message("css.col.code"), BootServersBundle.message("css.col.effect")}, 0) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };
    private final JBLabel status = new JBLabel();
    private @Nullable CssExamples.Example shown;

    /** 작업대를 연다. find 는 처음 찾기 글(에디터에서 고른 글, 없으면 null). */
    public static void open(Project project, @Nullable String find) {
        List<CssExamples.Example> examples;
        try {
            examples = CssExamples.load();
        } catch (IOException | IllegalArgumentException e) {
            LOG.warn(e);
            examples = List.of();
        }
        new CssBenchDialog(project, find, examples).show();
    }

    private CssBenchDialog(Project project, @Nullable String find, List<CssExamples.Example> examples) {
        super(project, null, true, IdeModalityType.MODELESS);
        this.project = project;
        this.examples = examples;
        for (CssExamples.Example e : examples) {
            haystacks.add((e.group() + " " + e.title() + " " + e.description() + " " + e.html() + " " + e.css()).toLowerCase(Locale.ROOT));
        }
        html = codeField(HTML_EXTENSION);
        css = codeField(CSS_EXTENSION);
        setTitle(BootServersBundle.message("css.title"));
        setModal(false);
        getCancelAction().putValue(Action.NAME, BootServersBundle.message("css.close"));
        init();
        if (examples.isEmpty()) {
            setStatus(BootServersBundle.message("css.examples.failed"), true);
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
        reactBox.addActionListener(e -> {
            PropertiesComponent.getInstance().setValue(REACT_KEY, reactBox.isSelected());
            if (shown != null) {
                // 켤 때는 고쳐 쓰던 HTML 을 그대로 바꾸고, 끌 때는 예제로 돌아간다
                html.setText(reactBox.isSelected() ? ReactHtml.convert(html.getText()) : shown.html());
            }
        });
        JComponent htmlColumn = column(label(BootServersBundle.message("css.html")), links(html, reactBox), html);
        JComponent cssColumn = column(label(BootServersBundle.message("css.css")), links(css, null), css);

        JBTable table = new JBTable(values);
        table.setShowGrid(false);
        table.getEmptyText().setText(BootServersBundle.message("css.values.none"));
        ColumnShares.remember(table, KEY + "valueWidths", VALUE_SHARES);
        JComponent valueColumn = column(label(BootServersBundle.message("css.values")), null, ScrollPaneFactory.createScrollPane(table, true));

        OnePixelSplitter codes = splitter(false, HTML_SPLIT, "htmlSplit", htmlColumn, cssColumn);
        OnePixelSplitter right = splitter(true, CODE_SPLIT, "codeSplit", codes, valueColumn);
        OnePixelSplitter left = splitter(true, TREE_SPLIT, "treeSplit",
                column(label(BootServersBundle.message("css.examples", examples.size())), null, examplePanel()), shapePanel());
        OnePixelSplitter main = splitter(false, LEFT_SPLIT, "leftSplit", left, right);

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

    /** 코드 영역 머리줄 오른쪽: (React 체크) 복사 · 에디터에 넣기. */
    private JComponent links(EditorTextField field, @Nullable JBCheckBox box) {
        JPanel panel = new JPanel(new FlowLayout(FlowLayout.TRAILING, JBUI.scale(PADDING), 0));
        if (box != null) {
            panel.add(box);
        }
        panel.add(new ActionLink(BootServersBundle.message("css.copy"), e -> {
            CopyPasteManager.getInstance().setContents(new StringSelection(field.getText()));
            setStatus(BootServersBundle.message("css.copied"), false);
        }));
        panel.add(new ActionLink(BootServersBundle.message("css.insert"), e -> {
            insert(field.getText());
        }));
        return panel;
    }

    /** 고른 예제의 그림과 그 아래 설명. */
    private JComponent shapePanel() {
        description.setEditable(false);
        description.setFont(JBFont.label());
        description.setLineWrap(true);
        description.setWrapStyleWord(true);
        description.setOpaque(false);
        description.setBorder(JBUI.Borders.empty(PADDING));
        description.setText(BootServersBundle.message("css.intro"));
        JPanel body = new JPanel(new BorderLayout());
        body.add(picture, BorderLayout.CENTER);
        body.add(description, BorderLayout.SOUTH);
        return column(label(BootServersBundle.message("css.shape")), null, body);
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
                if (o instanceof CssExamples.Example e) {
                    append(e.title());
                    setToolTipText(e.title());
                } else if (o instanceof String group) {
                    append(group);
                    append("  " + ((DefaultMutableTreeNode) value).getChildCount(), SimpleTextAttributes.GRAYED_ATTRIBUTES);
                    setToolTipText(null);
                }
            }
        });
        tree.getEmptyText().setText(BootServersBundle.message("css.examples.none"));
        tree.addTreeSelectionListener(e -> {
            DefaultMutableTreeNode node = (DefaultMutableTreeNode) tree.getLastSelectedPathComponent();
            if (node != null && node.getUserObject() instanceof CssExamples.Example example) {
                show(example);
            }
        });
        search.getTextEditor().getEmptyText().setText(BootServersBundle.message("css.search"));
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
            CssExamples.Example e = examples.get(i);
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

    /** 처음 열 때: 보이는 첫 예제를 골라 그림 · 코드 · 바꿀 값을 채운다. */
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

    private void show(CssExamples.Example e) {
        if (e == shown) {
            return;
        }
        shown = e;
        description.setText(e.title() + "\n" + e.description());
        description.setCaretPosition(0);
        picture.show(CssExamples.IMAGES + e.imageName());
        html.setText(htmlOf(e));
        css.setText(e.css());
        values.setRowCount(0);
        for (CssExamples.Value v : e.values()) {
            values.addRow(new Object[]{v.code(), v.effect()});
        }
        setStatus("", false);
    }

    private String htmlOf(CssExamples.Example e) {
        return reactBox.isSelected() ? ReactHtml.convert(e.html()) : e.html();
    }

    /** 글자 색을 입힌 코드 영역. 문서에 PSI 가 없어 오류 검사는 없다. */
    private EditorTextField codeField(String extension) {
        String name = "Css." + extension;
        FileType type = JsBenchDialog.fileType(name);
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
                    new LightVirtualFile(name, type, "")));
        });
        field.setBorder(JBUI.Borders.empty());
        return field;
    }

    /** 지금 열려 있는 에디터의 커서 자리(고른 글이 있으면 그 글 대신)에 넣고 커서를 그 뒤로 옮긴다. */
    private void insert(String text) {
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
        WriteCommandAction.runWriteCommandAction(project, BootServersBundle.message("css.insert"), null, () -> {
            int start = editor.getSelectionModel().getSelectionStart();
            int lineStart = document.getLineStartOffset(document.getLineNumber(start));
            String code = CssExamples.indented(text, document.getImmutableCharSequence().subSequence(lineStart, start).toString());
            document.replaceString(start, editor.getSelectionModel().getSelectionEnd(), code);
            editor.getCaretModel().moveToOffset(start + code.length());
            editor.getSelectionModel().removeSelection();
        });
        VirtualFile file = FileDocumentManager.getInstance().getFile(document);
        setStatus(BootServersBundle.message("css.inserted", file == null ? "" : file.getName()), false);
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

    /** 예제 그림. 영역에 맞춰 비율대로 줄여 가운데 위에 그리고, 찍은 크기(SHOT_SCALE 배로 찍음)보다 크게 늘리지 않는다. */
    private static final class PicturePanel extends JComponent {
        private static final double SHOT_SCALE = 2;
        private @Nullable BufferedImage image;
        /** 가로세로 반으로 줄인 그림. 반보다 작게 그릴 때 써서 얇은 테두리가 사라지지 않게 한다. */
        private @Nullable BufferedImage half;

        void show(String path) {
            image = null;
            try (InputStream in = CssBenchDialog.class.getResourceAsStream(path)) {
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
