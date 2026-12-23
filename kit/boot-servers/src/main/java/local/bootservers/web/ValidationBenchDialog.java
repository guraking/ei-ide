package local.bootservers.web;

import local.bootservers.BootServersBundle;
import local.bootservers.MoaAi;
import local.bootservers.ui.DialogSize;
import local.bootservers.ui.ListTitle;

import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.fileTypes.FileTypeManager;
import com.intellij.openapi.fileTypes.FileTypeRegistry;
import com.intellij.openapi.fileTypes.UnknownFileType;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.SystemInfo;
import com.intellij.testFramework.LightVirtualFile;
import com.intellij.ui.ColoredListCellRenderer;
import com.intellij.ui.ColoredTableCellRenderer;
import com.intellij.ui.ColoredTreeCellRenderer;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.EditorTextField;
import com.intellij.ui.JBColor;
import com.intellij.ui.OnePixelSplitter;
import com.intellij.ui.ScrollPaneFactory;
import com.intellij.ui.SearchTextField;
import com.intellij.ui.SimpleTextAttributes;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBList;
import com.intellij.ui.components.JBRadioButton;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextArea;
import com.intellij.ui.components.JBTextField;
import com.intellij.ui.table.JBTable;
import com.intellij.ui.treeStructure.Tree;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import com.intellij.util.ui.WrapLayout;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.ButtonGroup;
import javax.swing.DefaultCellEditor;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JTable;
import javax.swing.JTree;
import javax.swing.ListSelectionModel;
import javax.swing.ScrollPaneConstants;
import javax.swing.Timer;
import javax.swing.event.ChangeEvent;
import javax.swing.event.DocumentEvent;
import javax.swing.event.ListSelectionEvent;
import javax.swing.event.TableColumnModelEvent;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import javax.swing.tree.TreeSelectionModel;
import javax.swing.event.TableColumnModelListener;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableColumn;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;

/**
 * 입력 검증 작업대. 모달이 아니라 편집기를 오가며 쓴다. 처음에는 화면의 FIRST_SIZE 비율로 열고, 바꾼 크기는 IntelliJ 가 기억한다.
 * 왼쪽: 「조건」(찾기 · 목록 · 설명, 두 번 누르면 더함) · 「실무 예제」(고르면 칸 · 조건 · 시험 값을 채움) · 「AI」(이 PC 의 AI 가 있을 때만).
 * 가운데 위: 칸 이름 · 고른 조건 표(인자 · 안내 문구를 고침). 가운데 아래: 다른 칸 값(form) · 시험 값 표(값 · 기대 · 결과 · 안내).
 * 오른쪽: 만든 코드(복사). 무엇이든 바꾸면 코드를 다시 만들고 RUN_DELAY_MS 뒤 설치본 Node 로 시험 값을 모두 돌린다.
 * 칸 사이 분할선 · 표 칸 폭은 끌어 바꾸고 기억한다.
 */
public final class ValidationBenchDialog extends DialogWrapper {

    private static final Logger LOG = Logger.getInstance(ValidationBenchDialog.class);
    private static final double FIRST_SIZE = 0.75;
    private static final String KEY = "KingGura.ValidationBench.";
    private static final float LEFT_SPLIT = 0.25f;
    private static final float CENTER_SPLIT = 0.6f;
    private static final float TABLES_SPLIT = 0.45f;
    private static final int RUN_DELAY_MS = 300;
    private static final int UNDO_LIMIT = 30;
    private static final int PADDING = 6;
    private static final int AI_ROWS = 4;
    private static final String CODE_NAME = "검증.js";
    /** 처음 열 때 넣어 두는 룰과 테스트 값(값 · Pass 여부). */
    private static final String START_RULE = "required";
    private static final List<ValidationCatalog.Sample> START_VALUES = List.of(
            new ValidationCatalog.Sample(true, "ABC"), new ValidationCatalog.Sample(false, ""), new ValidationCatalog.Sample(false, "   "));
    /** 시험 값 칸에서 줄바꿈을 한 줄로 보이는 표시. */
    private static final String NEWLINE_MARK = "⏎";
    private static final int ARGS_COLUMN = 1;
    private static final int MESSAGE_COLUMN = 2;
    private static final int VALUE_COLUMN = 0;
    private static final int EXPECT_COLUMN = 1;
    private static final int RESULT_COLUMN = 2;
    private static final int RESULT_TEXT_COLUMN = 3;
    private static final Color ERROR_COLOR = JBColor.namedColor("Label.errorForeground", new JBColor(0xC7222D, 0xFF5261));
    private static final Color SUCCESS_COLOR = JBColor.namedColor("Label.successForeground", new JBColor(0x208A3C, 0x5FB865));

    private final Project project;
    private final @Nullable ValidationCatalog catalog;
    private final List<ValidationCatalog.Preset> presets;
    private final JBTextField fieldName = new JBTextField();
    private final JBTextField form = new JBTextField();
    /** 고른 조건. 조건 칸은 이름(Rule), 인자 · 안내 칸은 글. */
    private final DefaultTableModel callModel = new DefaultTableModel(new Object[]{
            BootServersBundle.message("val.col.rule"), BootServersBundle.message("val.col.args"), BootServersBundle.message("val.col.message")}, 0) {
        @Override
        public boolean isCellEditable(int row, int column) {
            if (column == ARGS_COLUMN) {
                return true;
            }
            return column == MESSAGE_COLUMN && getValueAt(row, 0) instanceof ValidationCatalog.Rule r && r.message() != null;
        }
    };
    private final JBTable callTable = new JBTable(callModel);
    private final DefaultTableModel valueModel = new DefaultTableModel(new Object[]{
            BootServersBundle.message("val.col.value"), BootServersBundle.message("val.col.expect"),
            BootServersBundle.message("val.col.result"), BootServersBundle.message("val.col.result.text")}, 0) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return column == VALUE_COLUMN || column == EXPECT_COLUMN;
        }
    };
    private final JBTable valueTable = new JBTable(valueModel);
    private final EditorTextField code;
    private final SearchTextField ruleSearch = new SearchTextField(false);
    private final SearchTextField presetSearch = new SearchTextField(false);
    private final Tree ruleTree = new Tree(new DefaultMutableTreeNode());
    private final JBList<ValidationCatalog.Preset> presetList = wideList();
    private final JBTextArea ruleDescription = description();
    private final JBTextArea presetDescription = description();
    private final JBTextArea aiWant = new JBTextArea(AI_ROWS, 0);
    private final JBTextArea aiStatus = description();
    private final JBLabel status = new JBLabel();
    private final JButton nodeButton = new JButton(BootServersBundle.message("js.node.download"));
    private final Deque<State> undo = new ArrayDeque<>();
    private final Action undoAction = action(BootServersBundle.message("val.undo"), this::undo);
    private final Action resetAction = action(BootServersBundle.message("val.reset"), this::reset);
    private final JBCheckBox arrowBox = new JBCheckBox(BootServersBundle.message("val.arrow"));
    private final Timer runTimer = new Timer(RUN_DELAY_MS, e -> run());
    /** 시험 값 · 조건을 코드로 채우는 동안 표 바뀜 알림으로 다시 돌리지 않게 한다. */
    private boolean filling;
    private @Nullable JsBench.Run running;
    /** 돌던 실행이 끝나면 한 번 더 돌린다(도는 동안 무엇이 바뀐 경우). */
    private boolean runAgain;
    /** 결과를 놓을 때의 시험 값 수 · 순서가 실행할 때와 같은지 보는 번호. 표를 바꿀 때마다 오른다. */
    private int valuesVersion;

    /** 창 하나 상태(되돌리기용). */
    private record State(String field, String form, List<ValidationCatalog.Call> calls, List<String[]> values) {
    }

    /** 작업대를 연다. initialValue 는 편집기에서 고른 글(없으면 null) — 첫 시험 값이 된다. */
    public static void open(Project project, @Nullable String initialValue) {
        ValidationCatalog catalog = null;
        List<ValidationCatalog.Preset> presets = List.of();
        try {
            catalog = ValidationCatalog.load();
            presets = ValidationCatalog.loadPresets();
        } catch (IOException | IllegalArgumentException e) {
            LOG.warn(e);
        }
        new ValidationBenchDialog(project, catalog, presets, initialValue).show();
    }

    private ValidationBenchDialog(Project project, @Nullable ValidationCatalog catalog, List<ValidationCatalog.Preset> presets,
                                  @Nullable String initialValue) {
        super(project, null, true, IdeModalityType.MODELESS);
        this.project = project;
        this.catalog = catalog;
        this.presets = presets;
        code = codeField();
        setTitle(BootServersBundle.message("val.title"));
        setModal(false);
        getCancelAction().putValue(Action.NAME, BootServersBundle.message("js.close"));
        undoAction.setEnabled(false);
        runTimer.setRepeats(false);
        init();
        if (catalog == null) {
            fieldName.setText(ValidationCatalog.DEFAULT_FIELD);
            resetAction.setEnabled(false);
            setStatus(BootServersBundle.message("val.catalog.failed"), true);
        } else {
            apply(startState(initialValue));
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
        return new Action[]{undoAction, resetAction};
    }

    @Override
    protected Action @NotNull [] createActions() {
        return new Action[]{getCancelAction()};
    }

    @Override
    protected @NotNull JComponent createCenterPanel() {
        Switch left = new Switch();
        left.add(BootServersBundle.message("val.tab.rules"), rulePanel());
        left.add(BootServersBundle.message("val.tab.presets"), presetPanel());
        if (MoaAi.available()) {
            left.add(BootServersBundle.message("js.tab.ai"), aiPanel());
        }

        OnePixelSplitter tables = splitter(true, TABLES_SPLIT, "tablesSplit", callPanel(), valuePanel());
        JButton copy = new JButton(BootServersBundle.message("val.copy"));
        copy.addActionListener(e -> {
            CopyPasteManager.getInstance().setContents(new StringSelection(code.getText()));
            setStatus(BootServersBundle.message("js.copied.code"), false);
        });
        OnePixelSplitter center = splitter(false, CENTER_SPLIT, "centerSplit", tables,
                column(label(BootServersBundle.message("val.code"), "val.code.tip"), codeOptions(copy), codePanel()));
        OnePixelSplitter main = splitter(false, LEFT_SPLIT, "leftSplit", column(left.buttons, null, left.cards), center);

        JPanel root = new JPanel(new BorderLayout()) {
            @Override
            public Dimension getMinimumSize() {
                return new Dimension(0, 0);
            }
        };
        root.add(main, BorderLayout.CENTER);
        Disposable stopOnClose = () -> {
            runTimer.stop();
            JsBench.Run run = running;
            if (run != null) {
                run.stop();
            }
        };
        Disposer.register(getDisposable(), stopOnClose);
        return root;
    }

    // ---------- 왼쪽 ----------

    private JComponent rulePanel() {
        List<ValidationCatalog.Rule> rules = catalog == null ? List.of() : catalog.rules();
        ruleTree.setRootVisible(false);
        ruleTree.setShowsRootHandles(true);
        ruleTree.getSelectionModel().setSelectionMode(TreeSelectionModel.SINGLE_TREE_SELECTION);
        ruleTree.setCellRenderer(new ColoredTreeCellRenderer() {
            @Override
            public void customizeCellRenderer(@NotNull JTree t, Object value, boolean selected, boolean expanded, boolean leaf, int row,
                                              boolean focus) {
                Object o = ((DefaultMutableTreeNode) value).getUserObject();
                if (o instanceof ValidationCatalog.Rule r) {
                    append(r.title());
                    setToolTipText(r.title());
                } else if (o instanceof String group) {
                    append(group);
                    append("  " + ((DefaultMutableTreeNode) value).getChildCount(), SimpleTextAttributes.GRAYED_ATTRIBUTES);
                    setToolTipText(null);
                }
            }
        });
        ruleTree.getEmptyText().setText(BootServersBundle.message("val.rules.none"));
        ruleTree.addTreeSelectionListener(e -> {
            ValidationCatalog.Rule r = selectedRule();
            ruleDescription.setText(r == null ? BootServersBundle.message("val.rules.intro", rules.size())
                    : r.title() + "\n" + r.description() + "\n\n" + r.name() + r.signature());
            ruleDescription.setCaretPosition(0);
        });
        ruleTree.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && selectedRule() != null) {
                    addRule(selectedRule());
                }
            }
        });
        ruleTree.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_ENTER && selectedRule() != null) {
                    addRule(selectedRule());
                    e.consume();
                }
            }
        });
        showRules(rules, false);
        List<String> haystacks = new ArrayList<>();
        for (ValidationCatalog.Rule r : rules) {
            haystacks.add((r.group() + " " + r.title() + " " + r.description() + " " + r.name()).toLowerCase(Locale.ROOT));
        }
        ruleSearch.getTextEditor().getEmptyText().setText(BootServersBundle.message("val.rules.search"));
        ruleSearch.addDocumentListener(new DocumentAdapter() {
            @Override
            protected void textChanged(@NotNull DocumentEvent e) {
                showRules(filter(rules, haystacks, ruleSearch.getText()), !ruleSearch.getText().isBlank());
            }
        });
        ruleDescription.setText(BootServersBundle.message("val.rules.intro", rules.size()));
        JButton add = new JButton(BootServersBundle.message("val.rules.add"));
        add.addActionListener(e -> addRule(selectedRule()));
        JPanel foot = new JPanel(new BorderLayout());
        foot.add(ruleDescription, BorderLayout.CENTER);
        JPanel buttonRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        buttonRow.add(add);
        buttonRow.setBorder(JBUI.Borders.empty(0, PADDING, PADDING, PADDING));
        foot.add(buttonRow, BorderLayout.SOUTH);
        foot.setBorder(JBUI.Borders.customLineTop(JBColor.border()));
        return listPanel(ruleSearch, ruleTree, foot);
    }

    private JComponent presetPanel() {
        presetList.setListData(presets.toArray(new ValidationCatalog.Preset[0]));
        presetList.setCellRenderer(new ColoredListCellRenderer<>() {
            @Override
            protected void customizeCellRenderer(@NotNull JList<? extends ValidationCatalog.Preset> l, ValidationCatalog.Preset p, int index,
                                                 boolean selected, boolean focus) {
                append(p.group() + "  ", SimpleTextAttributes.GRAYED_ATTRIBUTES);
                append(ListTitle.fit(l, this, p.title(), ""));
                setToolTipText(p.title());
            }
        });
        presetList.getEmptyText().setText(BootServersBundle.message("val.rules.none"));
        presetList.addListSelectionListener((ListSelectionEvent e) -> {
            if (!e.getValueIsAdjusting()) {
                usePreset(presetList.getSelectedValue());
            }
        });
        List<String> haystacks = new ArrayList<>();
        for (ValidationCatalog.Preset p : presets) {
            haystacks.add((p.group() + " " + p.title() + " " + p.description() + " " + p.field() + " " + String.join(" ", p.calls()))
                    .toLowerCase(Locale.ROOT));
        }
        presetSearch.getTextEditor().getEmptyText().setText(BootServersBundle.message("val.presets.search"));
        presetSearch.addDocumentListener(new DocumentAdapter() {
            @Override
            protected void textChanged(@NotNull DocumentEvent e) {
                presetList.setListData(filter(presets, haystacks, presetSearch.getText()).toArray(new ValidationCatalog.Preset[0]));
            }
        });
        presetDescription.setText(BootServersBundle.message("val.presets.intro", presets.size()));
        JPanel foot = new JPanel(new BorderLayout());
        foot.add(presetDescription, BorderLayout.CENTER);
        foot.setBorder(JBUI.Borders.customLineTop(JBColor.border()));
        return listPanel(presetSearch, presetList, foot);
    }

    private JComponent aiPanel() {
        aiWant.setLineWrap(true);
        aiWant.setWrapStyleWord(true);
        aiWant.setFont(JBFont.label());
        aiWant.getEmptyText().setText(BootServersBundle.message("val.ai.empty"));
        JButton make = new JButton(BootServersBundle.message("val.ai.make"));
        make.addActionListener(e -> aiRules());
        JButton samples = new JButton(BootServersBundle.message("val.ai.samples"));
        samples.addActionListener(e -> aiSamples());
        JPanel buttonRow = new JPanel(new WrapLayout(FlowLayout.LEFT, 0, JBUI.scale(PADDING / 2)));
        buttonRow.add(make);
        buttonRow.add(javax.swing.Box.createHorizontalStrut(JBUI.scale(PADDING)));
        buttonRow.add(samples);
        aiStatus.setBorder(JBUI.Borders.empty(PADDING / 2, 0));
        JBTextArea hint = description();
        hint.setBorder(JBUI.Borders.empty());
        hint.setForeground(UIUtil.getContextHelpForeground());
        hint.setText(BootServersBundle.message("val.ai.hint"));
        JPanel want = FormBuilder.createFormBuilder()
                .addLabeledComponent(BootServersBundle.message("val.ai.want"), new JBScrollPane(aiWant), true)
                .getPanel();
        JPanel notes = new JPanel(new BorderLayout());
        notes.add(aiStatus, BorderLayout.NORTH);
        notes.add(hint, BorderLayout.CENTER);
        JPanel lower = new JPanel(new BorderLayout());
        lower.add(buttonRow, BorderLayout.NORTH);
        lower.add(notes, BorderLayout.CENTER);
        JPanel panel = new JPanel(new BorderLayout());
        panel.add(want, BorderLayout.NORTH);
        panel.add(lower, BorderLayout.CENTER);
        panel.setBorder(JBUI.Borders.empty(PADDING));
        return panel;
    }

    /** 룰 나무: 묶음 → 룰. 찾는 중이면 모두 펴고, 아니면 첫 묶음만 편다. */
    private void showRules(List<ValidationCatalog.Rule> rules, boolean expandAll) {
        DefaultMutableTreeNode root = new DefaultMutableTreeNode();
        DefaultMutableTreeNode group = null;
        for (ValidationCatalog.Rule r : rules) {
            if (group == null || !group.getUserObject().equals(r.group())) {
                group = new DefaultMutableTreeNode(r.group());
                root.add(group);
            }
            group.add(new DefaultMutableTreeNode(r));
        }
        ruleTree.setModel(new DefaultTreeModel(root));
        for (int i = 0; i < root.getChildCount() && (expandAll || i == 0); i++) {
            ruleTree.expandPath(new TreePath(((DefaultMutableTreeNode) root.getChildAt(i)).getPath()));
        }
    }

    private @Nullable ValidationCatalog.Rule selectedRule() {
        TreePath path = ruleTree.getSelectionPath();
        Object o = path == null ? null : ((DefaultMutableTreeNode) path.getLastPathComponent()).getUserObject();
        return o instanceof ValidationCatalog.Rule r ? r : null;
    }

    private static JComponent listPanel(SearchTextField search, JComponent list, JComponent foot) {
        JPanel top = new JPanel(new BorderLayout());
        top.add(search, BorderLayout.CENTER);
        top.setBorder(JBUI.Borders.empty(PADDING));
        javax.swing.JScrollPane scroll = ScrollPaneFactory.createScrollPane(list, true);
        scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        JPanel panel = new JPanel(new BorderLayout());
        panel.add(top, BorderLayout.NORTH);
        panel.add(scroll, BorderLayout.CENTER);
        panel.add(foot, BorderLayout.SOUTH);
        return panel;
    }

    /** 찾기: 띄어 쓴 낱말을 모두 담은 것만(대소문자 무시). */
    private static <T> List<T> filter(List<T> all, List<String> haystacks, String query) {
        String[] words = query.strip().toLowerCase(Locale.ROOT).split("\\s+");
        List<T> shown = new ArrayList<>();
        for (int i = 0; i < all.size(); i++) {
            boolean ok = true;
            for (String w : words) {
                if (!w.isEmpty() && !haystacks.get(i).contains(w)) {
                    ok = false;
                    break;
                }
            }
            if (ok) {
                shown.add(all.get(i));
            }
        }
        return shown;
    }

    // ---------- 가운데 ----------

    private JComponent callPanel() {
        fieldName.getEmptyText().setText(BootServersBundle.message("val.field.empty"));
        fieldName.getDocument().addDocumentListener(new DocumentAdapter() {
            @Override
            protected void textChanged(@NotNull DocumentEvent e) {
                if (!filling) {
                    changed();
                }
            }
        });
        callTable.setShowGrid(false);
        callTable.setIntercellSpacing(new Dimension(0, 0));
        callTable.setStriped(true);
        callTable.setAutoResizeMode(JTable.AUTO_RESIZE_ALL_COLUMNS);
        callTable.getSelectionModel().setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        callTable.getEmptyText().setText(BootServersBundle.message("val.calls.empty"));
        callTable.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        callTable.getColumnModel().getColumn(0).setCellRenderer(new ColoredTableCellRenderer() {
            @Override
            protected void customizeCellRenderer(@NotNull JTable t, @Nullable Object value, boolean selected, boolean focus, int row, int col) {
                if (value instanceof ValidationCatalog.Rule r) {
                    append(r.title());
                    setToolTipText(r.name() + r.signature());
                }
            }
        });
        callTable.getColumnModel().getColumn(MESSAGE_COLUMN).setCellRenderer(new ColoredTableCellRenderer() {
            @Override
            protected void customizeCellRenderer(@NotNull JTable t, @Nullable Object value, boolean selected, boolean focus, int row, int col) {
                String text = value == null ? "" : value.toString();
                Object rule = callModel.getValueAt(row, 0);
                if (!text.isEmpty()) {
                    append(text);
                } else if (rule instanceof ValidationCatalog.Rule r && r.message() != null) {
                    append(r.message(), SimpleTextAttributes.GRAYED_ATTRIBUTES);
                }
                setToolTipText(text.isEmpty() ? BootServersBundle.message("val.message.default") : text);
            }
        });
        callModel.addTableModelListener(e -> {
            if (!filling) {
                changed();
            }
        });
        rememberWidths(callTable, "callColumns");
        JButton up = new JButton(BootServersBundle.message("val.calls.up"));
        up.addActionListener(e -> moveCall(-1));
        JButton down = new JButton(BootServersBundle.message("val.calls.down"));
        down.addActionListener(e -> moveCall(1));
        JButton remove = new JButton(BootServersBundle.message("val.calls.remove"));
        remove.addActionListener(e -> removeSelected(callTable, callModel));
        JPanel buttons = buttonRow(up, down, remove);

        JPanel fieldRow = FormBuilder.createFormBuilder()
                .addLabeledComponent(BootServersBundle.message("val.field"), fieldName)
                .getPanel();
        fieldRow.setBorder(JBUI.Borders.empty(PADDING));
        JPanel body = new JPanel(new BorderLayout());
        body.add(fieldRow, BorderLayout.NORTH);
        body.add(ScrollPaneFactory.createScrollPane(callTable, true), BorderLayout.CENTER);
        return column(label(BootServersBundle.message("val.calls"), "val.calls.tip"), buttons, body);
    }

    private JComponent valuePanel() {
        form.getEmptyText().setText(BootServersBundle.message("val.form.empty"));
        form.getDocument().addDocumentListener(new DocumentAdapter() {
            @Override
            protected void textChanged(@NotNull DocumentEvent e) {
                if (!filling) {
                    changed();
                }
            }
        });
        valueTable.setShowGrid(false);
        valueTable.setIntercellSpacing(new Dimension(0, 0));
        valueTable.setStriped(true);
        valueTable.setAutoResizeMode(JTable.AUTO_RESIZE_ALL_COLUMNS);
        valueTable.getSelectionModel().setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        valueTable.getEmptyText().setText(BootServersBundle.message("val.values.empty"))
                .appendLine(BootServersBundle.message("val.values.empty.more"));
        valueTable.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        ComboBox<String> expect = new ComboBox<>(new String[]{"", BootServersBundle.message("val.pass"), BootServersBundle.message("val.fail")});
        valueTable.getColumnModel().getColumn(EXPECT_COLUMN).setCellEditor(new DefaultCellEditor(expect));
        valueTable.getColumnModel().getColumn(RESULT_COLUMN).setCellRenderer(new ColoredTableCellRenderer() {
            @Override
            protected void customizeCellRenderer(@NotNull JTable t, @Nullable Object value, boolean selected, boolean focus, int row, int col) {
                String text = value == null ? "" : value.toString();
                String expected = String.valueOf(valueModel.getValueAt(row, EXPECT_COLUMN));
                boolean error = text.equals(BootServersBundle.message("val.error"));
                boolean differs = !text.isEmpty() && !error && !expected.isEmpty() && !expected.equals(text);
                if (error || differs) {
                    append(differs ? text + "  " + BootServersBundle.message("val.differs") : text,
                            new SimpleTextAttributes(SimpleTextAttributes.STYLE_PLAIN, ERROR_COLOR));
                } else {
                    append(text);
                }
            }
        });
        valueTable.getColumnModel().getColumn(VALUE_COLUMN).setCellRenderer(new ColoredTableCellRenderer() {
            @Override
            protected void customizeCellRenderer(@NotNull JTable t, @Nullable Object value, boolean selected, boolean focus, int row, int col) {
                String text = value == null ? "" : value.toString();
                if (text.isEmpty()) {
                    append(BootServersBundle.message("val.value.blank"), SimpleTextAttributes.GRAYED_ATTRIBUTES);
                } else if (text.isBlank()) {
                    append(BootServersBundle.message("val.value.spaces", text.length()), SimpleTextAttributes.GRAYED_ATTRIBUTES);
                } else {
                    append(text.replace("\n", NEWLINE_MARK));
                }
                setToolTipText(BootServersBundle.message("val.value.tip"));
            }
        });
        valueModel.addTableModelListener(e -> {
            if (!filling && (e.getColumn() == VALUE_COLUMN || e.getColumn() == javax.swing.event.TableModelEvent.ALL_COLUMNS)) {
                changed();
            } else if (!filling && e.getColumn() == EXPECT_COLUMN) {
                valueTable.repaint();
                showSummary();
            }
        });
        rememberWidths(valueTable, "valueColumns");
        JButton add = new JButton(BootServersBundle.message("val.values.add"));
        add.addActionListener(e -> {
            valueModel.addRow(new Object[]{"", "", "", ""});
            int row = valueModel.getRowCount() - 1;
            valueTable.changeSelection(row, VALUE_COLUMN, false, false);
            valueTable.editCellAt(row, VALUE_COLUMN);
        });
        JButton remove = new JButton(BootServersBundle.message("val.values.remove"));
        remove.addActionListener(e -> removeSelected(valueTable, valueModel));
        JPanel formRow = FormBuilder.createFormBuilder()
                .addLabeledComponent(BootServersBundle.message("val.form"), form)
                .getPanel();
        formRow.setBorder(JBUI.Borders.empty(PADDING));
        JPanel foot = new JPanel(new BorderLayout(JBUI.scale(PADDING), 0));
        foot.add(status, BorderLayout.CENTER);
        nodeButton.setVisible(false);
        nodeButton.addActionListener(e -> WebInstaller.installNode(project));
        foot.add(nodeButton, BorderLayout.EAST);
        foot.setBorder(JBUI.Borders.compound(JBUI.Borders.customLineTop(JBColor.border()), JBUI.Borders.empty(PADDING)));
        JPanel body = new JPanel(new BorderLayout());
        body.add(formRow, BorderLayout.NORTH);
        body.add(ScrollPaneFactory.createScrollPane(valueTable, true), BorderLayout.CENTER);
        body.add(foot, BorderLayout.SOUTH);
        return column(label(BootServersBundle.message("val.values"), "val.values.tip"), buttonRow(add, remove), body);
    }

    private JComponent codePanel() {
        JPanel panel = new JPanel(new BorderLayout());
        panel.add(code, BorderLayout.CENTER);
        return panel;
    }

    private EditorTextField codeField() {
        Document document = EditorFactory.getInstance().createDocument("");
        FileType type = fileType(CODE_NAME);
        EditorTextField field = new EditorTextField(document, project, type, true, false);
        field.setFontInheritedFromLAF(false);
        field.addSettingsProvider(e -> {
            e.setVerticalScrollbarVisible(true);
            e.setHorizontalScrollbarVisible(true);
            e.getSettings().setLineNumbersShown(true);
            e.getSettings().setFoldingOutlineShown(false);
            e.getSettings().setAdditionalLinesCount(0);
            e.getContentComponent().setBorder(JBUI.Borders.empty(PADDING));
            e.setBorder(JBUI.Borders.empty());
            e.setHighlighter(com.intellij.openapi.editor.highlighter.EditorHighlighterFactory.getInstance()
                    .createEditorHighlighter(project, new LightVirtualFile(CODE_NAME, type, "")));
        });
        field.setBorder(JBUI.Borders.empty());
        return field;
    }

    /** 확장자 표에 없으면(TextMate 가 맡는 .js) 메모리 파일을 감지시켜 종류를 받는다. */
    private static FileType fileType(String name) {
        String extension = name.substring(name.lastIndexOf('.') + 1);
        FileType type = FileTypeManager.getInstance().getFileTypeByExtension(extension);
        if (type != UnknownFileType.INSTANCE) {
            return type;
        }
        return FileTypeRegistry.getInstance().getFileTypeByFile(new LightVirtualFile(name, ""));
    }

    // ---------- 바꾸기 ----------

    private void addRule(@Nullable ValidationCatalog.Rule r) {
        if (r == null) {
            return;
        }
        stopEditing();
        pushUndo();
        filling = true;
        try {
            boolean first = callModel.getRowCount() == 0;
            callModel.addRow(new Object[]{r, r.args(), ""});
            form.setText(ValidationCatalog.mergeForm(form.getText(), r.form()));
            addSamples(r.samples(), first);
        } finally {
            filling = false;
        }
        changed();
        setStatus(BootServersBundle.message("val.rules.added", r.title()), false);
    }

    /** 실무 예제: 칸 이름 · 조건 · 다른 칸 값 · 시험 값을 모두 바꾼다(앞 상태는 되돌리기로). */
    private void usePreset(@Nullable ValidationCatalog.Preset p) {
        if (p == null || catalog == null) {
            return;
        }
        presetDescription.setText(p.title() + "\n" + p.description());
        presetDescription.setCaretPosition(0);
        List<ValidationCatalog.Call> calls = new ArrayList<>();
        for (String c : p.calls()) {
            ValidationCatalog.Call call = ValidationCatalog.parseCall(c);
            if (call != null) {
                calls.add(call);
            }
        }
        List<String[]> values = new ArrayList<>();
        for (ValidationCatalog.Sample s : p.samples()) {
            values.add(new String[]{s.value(), expectText(s.pass())});
        }
        stopEditing();
        pushUndo();
        apply(new State(p.field(), p.form(), calls, values));
    }

    /** 없는 값만 더한다. withExpect 가 거짓이면 기대를 비운다(조건 하나의 기대가 다른 조건과 합치면 맞지 않을 수 있어서). */
    private void addSamples(List<ValidationCatalog.Sample> samples, boolean withExpect) {
        List<String> have = currentValues();
        for (ValidationCatalog.Sample s : samples) {
            if (!have.contains(s.value())) {
                valueModel.addRow(new Object[]{s.value(), withExpect ? expectText(s.pass()) : "", "", ""});
                have.add(s.value());
            }
        }
    }

    private static String expectText(boolean pass) {
        return BootServersBundle.message(pass ? "val.pass" : "val.fail");
    }

    private void moveCall(int step) {
        stopEditing();
        int row = callTable.getSelectedRow();
        int target = row + step;
        if (row < 0 || target < 0 || target >= callModel.getRowCount() || callTable.getSelectedRowCount() != 1) {
            return;
        }
        pushUndo();
        callModel.moveRow(row, row, target);
        callTable.getSelectionModel().setSelectionInterval(target, target);
    }

    private void removeSelected(JBTable table, DefaultTableModel model) {
        stopEditing();
        int[] rows = table.getSelectedRows();
        if (rows.length == 0) {
            setStatus(BootServersBundle.message("val.select.rows"), true);
            return;
        }
        pushUndo();
        filling = true;
        try {
            for (int i = rows.length - 1; i >= 0; i--) {
                model.removeRow(table.convertRowIndexToModel(rows[i]));
            }
        } finally {
            filling = false;
        }
        changed();
    }

    private void stopEditing() {
        for (JBTable t : List.of(callTable, valueTable)) {
            if (t.isEditing() && t.getCellEditor() != null) {
                t.getCellEditor().stopCellEditing();
            }
        }
    }

    private State state() {
        List<String[]> values = new ArrayList<>();
        for (int i = 0; i < valueModel.getRowCount(); i++) {
            values.add(new String[]{cell(valueModel, i, VALUE_COLUMN), cell(valueModel, i, EXPECT_COLUMN)});
        }
        return new State(fieldName.getText(), form.getText(), calls(), values);
    }

    private void apply(State s) {
        filling = true;
        try {
            fieldName.setText(s.field());
            form.setText(s.form());
            callModel.setRowCount(0);
            for (ValidationCatalog.Call c : s.calls()) {
                ValidationCatalog.Rule r = catalog == null ? null : catalog.rule(c.name());
                if (r != null) {
                    callModel.addRow(new Object[]{r, c.args(), c.message() == null ? "" : c.message()});
                }
            }
            valueModel.setRowCount(0);
            for (String[] v : s.values()) {
                valueModel.addRow(new Object[]{v[0], v[1], "", ""});
            }
        } finally {
            filling = false;
        }
        changed();
    }

    /** 처음 열 때의 상태: 기본 필드 이름, START_RULE 하나, START_VALUES. first 는 에디터에서 고른 문자열(있으면 맨 앞 테스트 값). */
    private State startState(@Nullable String first) {
        ValidationCatalog.Rule start = catalog == null ? null : catalog.rule(START_RULE);
        List<ValidationCatalog.Call> calls = new ArrayList<>();
        List<String[]> values = new ArrayList<>();
        if (first != null && !first.isEmpty()) {
            values.add(new String[]{first, ""});
        }
        if (start != null) {
            calls.add(new ValidationCatalog.Call(start.name(), start.args(), null));
            for (ValidationCatalog.Sample s : START_VALUES) {
                if (!s.value().equals(first)) {
                    values.add(new String[]{s.value(), expectText(s.pass())});
                }
            }
        }
        return new State(ValidationCatalog.DEFAULT_FIELD, "", calls, values);
    }

    /** 초기화: 추가한 룰 · 테스트 값 · 필드 이름 · 다른 필드 값을 버리고 처음 열 때 상태로. 앞 상태는 되돌리기로 돌아간다. */
    private void reset() {
        if (catalog == null) {
            return;
        }
        stopEditing();
        pushUndo();
        apply(startState(null));
        // 선택이 남아 있으면 같은 프리셋을 다시 눌러도 선택 알림이 오지 않는다.
        presetList.clearSelection();
        setStatus(BootServersBundle.message("val.reset.done"), false);
    }

    /** 생성 코드 머리줄 오른쪽: arrow 펑션 옵션과 복사 단추. 옵션은 다음에 열 때도 그대로다. */
    private JComponent codeOptions(JButton copy) {
        arrowBox.setToolTipText(BootServersBundle.message("val.arrow.tip"));
        arrowBox.setSelected(PropertiesComponent.getInstance().getBoolean(KEY + "arrow", false));
        arrowBox.addActionListener(e -> {
            PropertiesComponent.getInstance().setValue(KEY + "arrow", arrowBox.isSelected(), false);
            changed();
        });
        JPanel row = new JPanel(new FlowLayout(FlowLayout.RIGHT, JBUI.scale(PADDING), 0));
        row.add(arrowBox);
        row.add(copy);
        return row;
    }

    private void pushUndo() {
        undo.push(state());
        while (undo.size() > UNDO_LIMIT) {
            undo.removeLast();
        }
        undoAction.setEnabled(true);
    }

    private void undo() {
        State last = undo.poll();
        if (last == null) {
            return;
        }
        stopEditing();
        apply(last);
        undoAction.setEnabled(!undo.isEmpty());
    }

    private List<ValidationCatalog.Call> calls() {
        List<ValidationCatalog.Call> out = new ArrayList<>();
        for (int i = 0; i < callModel.getRowCount(); i++) {
            if (callModel.getValueAt(i, 0) instanceof ValidationCatalog.Rule r) {
                String message = cell(callModel, i, MESSAGE_COLUMN);
                out.add(new ValidationCatalog.Call(r.name(), cell(callModel, i, ARGS_COLUMN).strip(), message.isEmpty() ? null : message));
            }
        }
        return out;
    }

    private List<String> currentValues() {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < valueModel.getRowCount(); i++) {
            out.add(cell(valueModel, i, VALUE_COLUMN));
        }
        return out;
    }

    private static String cell(DefaultTableModel model, int row, int column) {
        Object v = model.getValueAt(row, column);
        return v == null ? "" : v.toString();
    }

    /** 무엇이 바뀌면: 코드를 다시 만들고, 지난 결과를 지우고, 잠시 뒤 돌린다. */
    private void changed() {
        if (catalog == null) {
            return;
        }
        valuesVersion++;
        code.setText(catalog.code(fieldName.getText(), calls(), arrowBox.isSelected()));
        filling = true;
        try {
            for (int i = 0; i < valueModel.getRowCount(); i++) {
                valueModel.setValueAt("", i, RESULT_COLUMN);
                valueModel.setValueAt("", i, RESULT_TEXT_COLUMN);
            }
        } finally {
            filling = false;
        }
        runTimer.restart();
    }

    // ---------- 실행 ----------

    private void run() {
        if (catalog == null || isDisposed()) {
            return;
        }
        if (running != null) {
            runAgain = true;
            running.stop();
            return;
        }
        List<String> values = currentValues();
        if (values.isEmpty()) {
            setStatus(BootServersBundle.message("val.status.no.values"), false);
            return;
        }
        Path node = WebTools.findNode(WebLspSupport.baseDir(), System.getenv("PATH"), SystemInfo.isWindows);
        nodeButton.setVisible(false);
        if (node == null) {
            setStatus(BootServersBundle.message("js.node.missing"), true);
            nodeButton.setVisible(SystemInfo.isWindows && NodeDist.arch(System.getProperty("os.arch")) != null);
            return;
        }
        String script = ValidationCatalog.script(code.getText(), fieldName.getText(), values, form.getText());
        int version = valuesVersion;
        JsBench.Run run = new JsBench.Run();
        running = run;
        setStatus(BootServersBundle.message("val.status.running"), false);
        ModalityState modality = ModalityState.stateForComponent(getContentPanel());
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            JsBench.Result result = null;
            String failure = null;
            try {
                result = run.execute(node, JsBench.Mode.RUN_JS, script, "", null);
            } catch (IOException | RuntimeException e) {
                LOG.warn(e);
                failure = e.getMessage() == null ? e.toString() : e.getMessage();
            }
            JsBench.Result done = result;
            String error = failure;
            ApplicationManager.getApplication().invokeLater(() -> finished(run, version, values.size(), done, error), modality);
        });
    }

    private void finished(JsBench.Run run, int version, int count, @Nullable JsBench.Result result, @Nullable String failure) {
        if (running != run) {
            return;
        }
        running = null;
        if (isDisposed()) {
            return;
        }
        if (runAgain) {
            runAgain = false;
            run();
            return;
        }
        if (version != valuesVersion) {
            return;
        }
        if (result == null) {
            setStatus(BootServersBundle.message("js.start.failed", failure), true);
            return;
        }
        if (result.timedOut()) {
            setStatus(BootServersBundle.message("js.status.timeout", JsBench.TIMEOUT_MS / 1000), true);
            return;
        }
        List<String> logs = new ArrayList<>();
        String error = null;
        for (JsBench.Event e : result.events()) {
            if (e.kind() == JsBench.Kind.LOG) {
                logs.add(e.text());
            } else if ((e.kind() == JsBench.Kind.ERROR || e.kind() == JsBench.Kind.TEXT) && error == null) {
                error = firstLine(e.text());
            }
        }
        List<ValidationCatalog.Outcome> outcomes = ValidationCatalog.outcomes(logs, count);
        if (outcomes == null) {
            setStatus(BootServersBundle.message("val.status.code.error", error == null ? "" : error), true);
            return;
        }
        filling = true;
        try {
            for (int i = 0; i < outcomes.size() && i < valueModel.getRowCount(); i++) {
                ValidationCatalog.Outcome o = outcomes.get(i);
                String resultText = o.pass() == null ? BootServersBundle.message("val.error")
                        : BootServersBundle.message(o.pass() ? "val.pass" : "val.fail");
                valueModel.setValueAt(resultText, i, RESULT_COLUMN);
                valueModel.setValueAt(o.text(), i, RESULT_TEXT_COLUMN);
            }
        } finally {
            filling = false;
        }
        showSummary();
    }

    /** 아래 줄: 통과 · 막힘 · 기대와 다름 · 오류 수. */
    private void showSummary() {
        int pass = 0;
        int fail = 0;
        int differs = 0;
        int errors = 0;
        String passText = BootServersBundle.message("val.pass");
        String failText = BootServersBundle.message("val.fail");
        for (int i = 0; i < valueModel.getRowCount(); i++) {
            String result = cell(valueModel, i, RESULT_COLUMN);
            String expected = cell(valueModel, i, EXPECT_COLUMN);
            if (result.equals(passText)) {
                pass++;
            } else if (result.equals(failText)) {
                fail++;
            } else if (!result.isEmpty()) {
                errors++;
                continue;
            } else {
                continue;
            }
            if (!expected.isEmpty() && !expected.equals(result)) {
                differs++;
            }
        }
        if (pass + fail + errors == 0) {
            return;
        }
        boolean badField = !ValidationCatalog.fieldName(fieldName.getText()).equals(fieldName.getText().strip());
        boolean bad = differs > 0 || errors > 0 || badField;
        status.setForeground(bad ? ERROR_COLOR : SUCCESS_COLOR);
        String text = BootServersBundle.message("val.status.summary", pass, fail, differs, errors);
        status.setText(badField ? text + "  " + BootServersBundle.message("val.field.bad", ValidationCatalog.DEFAULT_FIELD) : text);
        status.setToolTipText(status.getText());
    }

    private static String firstLine(String text) {
        int newline = text.indexOf('\n');
        return newline < 0 ? text : text.substring(0, newline);
    }

    // ---------- AI ----------

    private void aiRules() {
        if (catalog == null) {
            return;
        }
        String want = aiWant.getText();
        if (want.isBlank()) {
            showAiStatus(BootServersBundle.message("val.ai.need"), true);
            return;
        }
        String answer = MoaAi.ask(project, BootServersBundle.message("val.ai.progress"), ValidationAi.RULES_SYSTEM,
                ValidationAi.rulesQuestion(want, catalog));
        if (answer == null || isDisposed()) {
            return;
        }
        ValidationAi.RulesAnswer parsed = ValidationAi.rules(answer, catalog);
        if (parsed == null) {
            showAiStatus(BootServersBundle.message("val.ai.none"), true);
            return;
        }
        stopEditing();
        pushUndo();
        List<String[]> values = new ArrayList<>(state().values());
        String formText = form.getText();
        boolean noValues = values.isEmpty();
        List<String> have = new ArrayList<>();
        for (ValidationCatalog.Call c : parsed.calls()) {
            ValidationCatalog.Rule r = catalog.rule(c.name());
            formText = ValidationCatalog.mergeForm(formText, r.form());
            for (ValidationCatalog.Sample s : noValues ? r.samples() : List.<ValidationCatalog.Sample>of()) {
                if (!have.contains(s.value())) {
                    have.add(s.value());
                    values.add(new String[]{s.value(), ""});
                }
            }
        }
        String field = parsed.field() != null ? parsed.field() : fieldName.getText();
        apply(new State(field, formText, parsed.calls(), values));
        if (parsed.unknown().isEmpty()) {
            showAiStatus(BootServersBundle.message("val.ai.done", parsed.calls().size()), false);
        } else {
            showAiStatus(BootServersBundle.message("val.ai.unknown", String.join(", ", parsed.unknown())), true);
        }
    }

    private void aiSamples() {
        if (catalog == null) {
            return;
        }
        if (calls().isEmpty()) {
            showAiStatus(BootServersBundle.message("val.ai.samples.need"), true);
            return;
        }
        stopEditing();
        List<String> existing = currentValues();
        String answer = MoaAi.ask(project, BootServersBundle.message("val.ai.samples.progress"), ValidationAi.SAMPLES_SYSTEM,
                ValidationAi.samplesQuestion(code.getText(), fieldName.getText(), existing, form.getText()));
        if (answer == null || isDisposed()) {
            return;
        }
        List<ValidationCatalog.Sample> samples = ValidationAi.samples(answer, currentValues());
        if (samples.isEmpty()) {
            showAiStatus(BootServersBundle.message("val.ai.samples.none"), true);
            return;
        }
        pushUndo();
        filling = true;
        try {
            addSamples(samples, true);
        } finally {
            filling = false;
        }
        changed();
        showAiStatus(BootServersBundle.message("val.ai.samples.done", samples.size()), false);
    }

    private void showAiStatus(String text, boolean error) {
        aiStatus.setForeground(error ? ERROR_COLOR : UIUtil.getContextHelpForeground());
        aiStatus.setText(text);
    }

    // ---------- 모양 ----------

    private void setStatus(String text, boolean error) {
        status.setForeground(error ? ERROR_COLOR : UIUtil.getContextHelpForeground());
        status.setText(text);
        status.setToolTipText(text);
    }

    /** 칸 하나: 머리줄(왼쪽 west, 오른쪽 east) 아래 밑줄 한 줄, 그 아래 본문. 자바스크립트 작업대와 같은 모양. */
    private static JComponent column(JComponent west, @Nullable JComponent east, JComponent body) {
        JPanel head = new JPanel(new BorderLayout(JBUI.scale(PADDING), 0));
        head.add(west, BorderLayout.CENTER);
        if (east != null) {
            head.add(east, BorderLayout.EAST);
        }
        head.setBorder(JBUI.Borders.compound(JBUI.Borders.customLineBottom(JBColor.border()), JBUI.Borders.empty(PADDING / 2, PADDING)));
        JPanel panel = new JPanel(new BorderLayout());
        panel.add(head, BorderLayout.NORTH);
        panel.add(body, BorderLayout.CENTER);
        return panel;
    }

    private static JPanel buttonRow(JButton... buttons) {
        JPanel row = new JPanel(new FlowLayout(FlowLayout.RIGHT, JBUI.scale(PADDING / 2), 0));
        for (JButton b : buttons) {
            row.add(b);
        }
        return row;
    }

    /** 머리줄 글. 좁으면 … 로 잘리니 tipKey 의 설명을 마우스를 올리면 보인다. */
    private static JBLabel label(String text, String tipKey) {
        JBLabel label = new JBLabel(text);
        label.setForeground(UIUtil.getContextHelpForeground());
        label.setToolTipText(BootServersBundle.message(tipKey));
        return label;
    }

    private static JBTextArea description() {
        JBTextArea area = new JBTextArea();
        area.setEditable(false);
        area.setFont(JBFont.label());
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setOpaque(false);
        area.setBorder(JBUI.Borders.empty(PADDING));
        return area;
    }

    /** 칸 폭을 따라가 가로 스크롤이 생기지 않는 목록(넘친 제목은 마우스를 올리면 IntelliJ 가 펼쳐 보인다). */
    private static <T> JBList<T> wideList() {
        return new JBList<>() {
            @Override
            public boolean getScrollableTracksViewportWidth() {
                return true;
            }
        };
    }

    private static OnePixelSplitter splitter(boolean vertical, float proportion, String key, JComponent first, JComponent second) {
        OnePixelSplitter s = new OnePixelSplitter(vertical, proportion);
        s.setSplitterProportionKey(KEY + key);
        s.setHonorComponentsMinimumSize(false);
        s.setFirstComponent(first);
        s.setSecondComponent(second);
        return s;
    }

    /** 표 칸 폭: 지난번 끈 비율로 열고(창 폭에 따라 늘어남), 끌어 바꾸면 기억한다. */
    private static void rememberWidths(JBTable table, String key) {
        String saved = PropertiesComponent.getInstance().getValue(KEY + key);
        if (saved != null) {
            String[] parts = saved.split(",");
            if (parts.length == table.getColumnCount()) {
                for (int i = 0; i < parts.length; i++) {
                    try {
                        table.getColumnModel().getColumn(i).setPreferredWidth(Integer.parseInt(parts[i]));
                    } catch (NumberFormatException ignored) {
                        // 깨진 값이면 기본 폭
                    }
                }
            }
        }
        table.getColumnModel().addColumnModelListener(new TableColumnModelListener() {
            @Override
            public void columnMarginChanged(ChangeEvent e) {
                if (table.getTableHeader() == null || table.getTableHeader().getResizingColumn() == null) {
                    return;
                }
                List<String> widths = new ArrayList<>();
                for (int i = 0; i < table.getColumnCount(); i++) {
                    TableColumn c = table.getColumnModel().getColumn(i);
                    widths.add(String.valueOf(c.getWidth()));
                }
                PropertiesComponent.getInstance().setValue(KEY + key, String.join(",", widths));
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

    private static Action action(String name, Runnable body) {
        return new AbstractAction(name) {
            @Override
            public void actionPerformed(ActionEvent e) {
                body.run();
            }
        };
    }

    /** 탭 대신 머리줄 라디오로 고르는 판 묶음(자바스크립트 작업대와 같은 모양). */
    private static final class Switch {
        final List<JBRadioButton> radios = new ArrayList<>();
        final JPanel buttons = new JPanel(new BorderLayout());
        final JPanel cards = new JPanel(new CardLayout());
        private final ButtonGroup group = new ButtonGroup();

        void add(String name, JComponent body) {
            int index = radios.size();
            JBRadioButton b = new JBRadioButton(name, index == 0);
            b.addActionListener(e -> ((CardLayout) cards.getLayout()).show(cards, String.valueOf(index)));
            group.add(b);
            radios.add(b);
            cards.add(body, String.valueOf(index));
            JPanel row = new JPanel(new GridBagLayout());
            GridBagConstraints c = new GridBagConstraints();
            for (int i = 0; i < radios.size(); i++) {
                c.insets = JBUI.insetsLeft(i == 0 ? 0 : PADDING * 2);
                row.add(radios.get(i), c);
            }
            buttons.removeAll();
            buttons.add(row, BorderLayout.WEST);
        }
    }
}
