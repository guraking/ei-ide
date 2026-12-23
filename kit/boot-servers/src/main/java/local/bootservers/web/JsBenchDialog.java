package local.bootservers.web;

import local.bootservers.BootServersBundle;
import local.bootservers.MoaAi;
import local.bootservers.MoaAiText;
import local.bootservers.ui.DialogSize;
import local.bootservers.ui.ListTitle;

import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.CustomShortcutSet;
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
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.fileTypes.FileTypeManager;
import com.intellij.openapi.fileTypes.FileTypeRegistry;
import com.intellij.openapi.fileTypes.UnknownFileType;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.openapi.util.SystemInfo;
import com.intellij.testFramework.LightVirtualFile;
import com.intellij.ui.ColoredListCellRenderer;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.EditorTextField;
import com.intellij.ui.JBColor;
import com.intellij.ui.OnePixelSplitter;
import com.intellij.ui.ScrollPaneFactory;
import com.intellij.ui.SearchTextField;
import com.intellij.ui.SimpleTextAttributes;
import com.intellij.ui.awt.RelativePoint;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBList;
import com.intellij.ui.components.JBRadioButton;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextArea;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.FormBuilder;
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
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import javax.swing.table.DefaultTableModel;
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
import java.util.List;
import java.util.Locale;

/**
 * JavaScript 작업대. 모달이 아니라 편집기를 오가며 쓴다. 처음에는 화면의 FIRST_SIZE 비율로 열고, 바꾼 크기는 IntelliJ 가 기억한다.
 * 왼쪽: 「예제」(찾기 · 목록 · 설명) · 「고르기로 만들기」 탭. 가운데: 코드 칸 위, 입력 데이터(data) 칸 아래. 오른쪽: 실행 결과(출력 · 표).
 * 칸 사이 분할선은 끌어 바꾸고 비율을 기억한다. 코드는 설치본 Node 로 돌린다(JsBench, 시간 제한 JsBench.TIMEOUT_MS).
 * 편집기에서 열었으면 「편집기에 넣기」 가 열 때 고른 자리(고른 글이 없으면 커서)를 코드로 바꾼다.
 */
public final class JsBenchDialog extends DialogWrapper {

    private static final Logger LOG = Logger.getInstance(JsBenchDialog.class);
    private static final double FIRST_SIZE = 0.7;
    private static final String KEY = "KingGura.JsBench.";
    private static final String DIMENSION_KEY = KEY + "size";
    private static final String TS_KEY = KEY + "typescript";
    private static final String ARROW_KEY = KEY + "arrow";
    private static final float LEFT_SPLIT = 0.25f;
    private static final float CENTER_SPLIT = 0.55f;
    private static final float CODE_SPLIT = 0.65f;
    private static final float RESULT_SPLIT = 0.5f;
    private static final int UNDO_LIMIT = 30;
    private static final int COLUMNS_DEBOUNCE_MS = 400;
    private static final int PADDING = 6;
    private static final int AI_ROWS = 4;
    private static final String JS_NAME = "작업대.js";
    private static final String TS_NAME = "작업대.ts";
    private static final String DATA_NAME = "data.json";
    private static final String RUN_SHORTCUT = "control ENTER";
    private static final int OUTPUT_TAB = 0;
    private static final int TABLE_TAB = 1;
    private static final Color ERROR = JBColor.namedColor("Label.errorForeground", new JBColor(0xC7222D, 0xFF5261));
    private static final Color SUCCESS = JBColor.namedColor("Label.successForeground", new JBColor(0x208A3C, 0x5FB865));

    private final Project project;
    private final @Nullable Editor source;
    private final @Nullable RangeMarker target;
    private final List<JsExamples.Example> examples;
    private final JBRadioButton jsButton = new JBRadioButton("JavaScript");
    private final JBRadioButton tsButton = new JBRadioButton("TypeScript");
    private final JBCheckBox arrowBox = new JBCheckBox(BootServersBundle.message("js.arrow"));
    /** 창을 열며 첫 예제를 채우는 동안은 돌리지 않는다. */
    private boolean opening;
    private final EditorTextField code;
    private final EditorTextField data;
    private final SearchTextField search = new SearchTextField(false);
    /** 예제 목록. 칸 폭을 따라가 가로 스크롤이 생기지 않는다(넘친 제목은 마우스를 올리면 IntelliJ 가 펼쳐 보인다). */
    private final JBList<JsExamples.Example> list = new JBList<>() {
        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }
    };
    private final JBTextArea description = new JBTextArea();
    private final JsPipelinePanel pipeline = new JsPipelinePanel(this::useGenerated);
    private final JBLabel status = new JBLabel();
    private final JBTextArea aiWant = new JBTextArea(AI_ROWS, 0);
    private final JBLabel aiStatus = new JBLabel();
    private final JButton nodeButton = new JButton(BootServersBundle.message("js.node.download"));
    private final JBTextArea output = new JBTextArea();
    private final ComboBox<String> tablePick = new ComboBox<>();
    private final DefaultTableModel tableModel = new DefaultTableModel() {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };
    private final JBLabel tableNote = new JBLabel();
    private final Switch resultTabs = new Switch();
    private final JPanel tableTop = new JPanel(new BorderLayout());
    private final Deque<String[]> undo = new ArrayDeque<>();
    private final Action runAction = action(BootServersBundle.message("js.run"), this::run);
    private final Action stopAction = action(BootServersBundle.message("js.stop"), this::stop);
    private final Action undoAction = action(BootServersBundle.message("js.undo"), this::undo);
    private final Action insertAction = action(BootServersBundle.message("js.insert"), this::insert);
    private final Timer columnsTimer = new Timer(COLUMNS_DEBOUNCE_MS, e -> pipeline.setColumns(JsBench.columns(dataText())));
    private final List<JsBench.Event> tables = new ArrayList<>();
    /** 코드 칸 파일 이름(언어에 따라 JS_NAME · TS_NAME). 색칠 문법을 고른다. */
    private String codeName;
    private @Nullable JsBench.Run running;
    /** 지금 코드 칸에 놓인 예제. 찾기로 목록을 다시 채울 때 같은 예제를 다시 돌리지 않게 한다. */
    private @Nullable JsExamples.Example shownExample;
    /** 돌던 실행을 멈춘 뒤 그 결과 대신 할 일(예제를 바꿔 고른 경우). null 이면 멈춘 결과를 그대로 보인다. */
    private @Nullable Runnable afterStop;

    /** 작업대를 연다. editor 는 열 때의 편집기(없으면 null), initialCode 는 고른 글, typescript 는 처음 언어(null 이면 지난번). */
    public static void open(Project project, @Nullable Editor editor, @Nullable String initialCode, @Nullable Boolean typescript) {
        List<JsExamples.Example> examples;
        try {
            examples = JsExamples.load();
        } catch (IOException | IllegalArgumentException e) {
            LOG.warn(e);
            examples = List.of();
        }
        new JsBenchDialog(project, editor, initialCode, typescript, examples).show();
    }

    private JsBenchDialog(Project project, @Nullable Editor editor, @Nullable String initialCode, @Nullable Boolean typescript,
                          List<JsExamples.Example> examples) {
        super(project, null, true, IdeModalityType.MODELESS);
        this.project = project;
        this.examples = examples;
        this.source = editor;
        this.target = editor == null ? null : marker(editor);
        boolean ts = typescript != null ? typescript : PropertiesComponent.getInstance().getBoolean(TS_KEY, false);
        codeName = ts ? TS_NAME : JS_NAME;
        code = editorField(() -> codeName, initialCode == null ? "" : initialCode, true);
        data = editorField(() -> DATA_NAME, "", false);
        (ts ? tsButton : jsButton).setSelected(true);
        setTitle(BootServersBundle.message("js.title"));
        setModal(false);
        getCancelAction().putValue(Action.NAME, BootServersBundle.message("js.close"));
        stopAction.setEnabled(false);
        undoAction.setEnabled(false);
        insertAction.setEnabled(target != null);
        init();
        if (examples.isEmpty()) {
            setStatus(BootServersBundle.message("js.examples.failed"), true);
        } else if (initialCode == null || initialCode.isBlank()) {
            opening = true;
            try {
                list.setSelectedIndex(0);
            } finally {
                opening = false;
            }
        }
    }

    /** 열 때 고른 자리. 바꾼 글이 다시 그 자리에 들어가도록 양쪽으로 늘어나게 둔다. */
    private static RangeMarker marker(Editor editor) {
        int start = editor.getSelectionModel().getSelectionStart();
        int end = editor.getSelectionModel().getSelectionEnd();
        RangeMarker m = editor.getDocument().createRangeMarker(start, end);
        m.setGreedyToLeft(true);
        m.setGreedyToRight(true);
        return m;
    }

    @Override
    protected @Nullable String getDimensionServiceKey() {
        return DIMENSION_KEY;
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

    /** 「편집기에 넣기」 는 파란 단추로 보이되 Enter 기본 단추로 두지 않는다(코드 칸에서 Enter 가 줄바꿈이 되게). */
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
        ButtonGroup languages = new ButtonGroup();
        languages.add(jsButton);
        languages.add(tsButton);
        jsButton.addActionListener(e -> languageChanged());
        tsButton.addActionListener(e -> languageChanged());
        arrowBox.setToolTipText(BootServersBundle.message("js.arrow.tip"));
        arrowBox.setSelected(PropertiesComponent.getInstance().getBoolean(ARROW_KEY, false));
        arrowBox.addActionListener(e -> arrowChanged());
        JPanel languageRow = new JPanel(new FlowLayout(FlowLayout.RIGHT, JBUI.scale(PADDING * 2), 0));
        languageRow.add(arrowBox);
        languageRow.add(radioRow(List.of(jsButton, tsButton)));

        Switch left = new Switch();
        left.add(BootServersBundle.message("js.tab.examples"), examplePanel());
        left.add(BootServersBundle.message("js.tab.pipeline"), pipeline.component());
        if (MoaAi.available()) {
            left.add(BootServersBundle.message("js.tab.ai"), aiPanel());
            // 왼쪽 칸이 좁아도 머리줄 라디오 셋이 한 줄에 들어가게 이름은 짧게, 뜻은 풍선 도움말로
            left.radios.get(left.radios.size() - 1).setToolTipText(BootServersBundle.message("js.tab.ai.tip"));
        }

        OnePixelSplitter codeAndData = splitter(true, CODE_SPLIT, "codeSplit",
                column(label(BootServersBundle.message("js.code")), languageRow, code),
                column(label(BootServersBundle.message("js.data")), convertButton(), data));
        OnePixelSplitter center = splitter(false, CENTER_SPLIT, "centerSplit", codeAndData, resultPanel());
        OnePixelSplitter main = splitter(false, LEFT_SPLIT, "leftSplit", column(left.buttons, null, left.cards), center);

        // 줄바꿈 글 칸이 좁을 때 높이가 커져 창이 스스로 늘어나지 않게 최소 크기를 0 으로 둔다.
        JPanel root = new JPanel(new BorderLayout()) {
            @Override
            public Dimension getMinimumSize() {
                return new Dimension(0, 0);
            }
        };
        root.add(main, BorderLayout.CENTER);

        DumbAwareAction.create(e -> run()).registerCustomShortcutSet(CustomShortcutSet.fromString(RUN_SHORTCUT), root, getDisposable());
        data.addDocumentListener(new com.intellij.openapi.editor.event.DocumentListener() {
            @Override
            public void documentChanged(@NotNull com.intellij.openapi.editor.event.DocumentEvent e) {
                columnsTimer.restart();
            }
        });
        columnsTimer.setRepeats(false);
        Disposable stopOnClose = () -> {
            columnsTimer.stop();
            stop();
            if (target != null) {
                target.dispose();
            }
        };
        com.intellij.openapi.util.Disposer.register(getDisposable(), stopOnClose);
        return root;
    }

    private JComponent examplePanel() {
        List<String> haystacks = new ArrayList<>(examples.size());
        for (JsExamples.Example e : examples) {
            haystacks.add((e.group() + " " + e.title() + " " + e.description() + " " + e.code()).toLowerCase(Locale.ROOT));
        }
        list.setListData(examples.toArray(new JsExamples.Example[0]));
        list.setCellRenderer(new ColoredListCellRenderer<>() {
            @Override
            protected void customizeCellRenderer(@NotNull JList<? extends JsExamples.Example> l, JsExamples.Example e, int index,
                                                 boolean selected, boolean focus) {
                append(e.group() + "  ", SimpleTextAttributes.GRAYED_ATTRIBUTES);
                String viewOnly = "  " + BootServersBundle.message("js.example.view.only");
                append(ListTitle.fit(l, this, e.title(), e.viewOnly() ? viewOnly : ""));
                setToolTipText(e.title());
                if (e.viewOnly()) {
                    append(viewOnly, SimpleTextAttributes.GRAYED_SMALL_ATTRIBUTES);
                }
            }
        });
        list.getEmptyText().setText(BootServersBundle.message("js.examples.none"));
        list.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                useExample(list.getSelectedValue());
            }
        });
        search.getTextEditor().getEmptyText().setText(BootServersBundle.message("js.examples.search"));
        search.addDocumentListener(new DocumentAdapter() {
            @Override
            protected void textChanged(@NotNull DocumentEvent e) {
                filter(haystacks);
            }
        });
        description.setEditable(false);
        description.setFont(JBFont.label());
        description.setLineWrap(true);
        description.setWrapStyleWord(true);
        description.setOpaque(false);
        description.setBorder(JBUI.Borders.compound(JBUI.Borders.customLineTop(JBColor.border()), JBUI.Borders.empty(PADDING)));
        description.setText(BootServersBundle.message("js.examples.intro", examples.size()));
        JPanel panel = new JPanel(new BorderLayout(0, JBUI.scale(4)));
        panel.add(search, BorderLayout.NORTH);
        javax.swing.JScrollPane listScroll = ScrollPaneFactory.createScrollPane(list, true);
        listScroll.setHorizontalScrollBarPolicy(javax.swing.ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        panel.add(listScroll, BorderLayout.CENTER);
        panel.add(description, BorderLayout.SOUTH);
        panel.setBorder(JBUI.Borders.empty(PADDING));
        return panel;
    }

    /** 「AI 로 만들기」: 할 일을 말로 적으면 이 PC 의 AI 가 입력 데이터 칼럼을 보고 코드를 써서 바로 돌린다. */
    private JComponent aiPanel() {
        aiWant.setLineWrap(true);
        aiWant.setWrapStyleWord(true);
        aiWant.setFont(JBFont.label());
        aiWant.getEmptyText().setText(BootServersBundle.message("js.ai.empty"));
        JButton make = new JButton(BootServersBundle.message("js.ai.make"));
        make.addActionListener(e -> aiMake());
        JPanel buttonRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        buttonRow.add(make);
        JBTextArea hint = new JBTextArea(BootServersBundle.message("js.ai.hint"));
        hint.setEditable(false);
        hint.setFont(JBFont.label());
        hint.setForeground(UIUtil.getContextHelpForeground());
        hint.setLineWrap(true);
        hint.setWrapStyleWord(true);
        hint.setOpaque(false);
        JPanel form = FormBuilder.createFormBuilder()
                .addLabeledComponent(BootServersBundle.message("js.ai.want"), new JBScrollPane(aiWant), true)
                .addComponent(buttonRow)
                .addComponent(aiStatus)
                .addComponent(hint)
                .getPanel();
        JPanel panel = new JPanel(new BorderLayout());
        panel.add(form, BorderLayout.NORTH);
        panel.setBorder(JBUI.Borders.empty(PADDING));
        return panel;
    }

    private void aiMake() {
        String want = aiWant.getText();
        if (want.isBlank()) {
            showAiStatus(BootServersBundle.message("js.ai.need"), true);
            return;
        }
        String question = MoaAiText.jsQuestion(want, tsButton.isSelected(), JsBench.columns(dataText()), dataText());
        String answer = MoaAi.ask(project, BootServersBundle.message("js.ai.progress"), MoaAiText.JS_SYSTEM, question);
        if (answer == null) {
            // 취소했거나 엔진 오류(알림은 이미 떴다)
            return;
        }
        String generated = MoaAiText.code(answer);
        if (generated == null) {
            showAiStatus(BootServersBundle.message("js.ai.none"), true);
            return;
        }
        useGenerated(generated);
        showAiStatus(BootServersBundle.message("js.ai.done"), false);
    }

    private void showAiStatus(String text, boolean error) {
        aiStatus.setForeground(error ? ERROR : UIUtil.getContextHelpForeground());
        aiStatus.setText(text);
    }

    /** 찾기: 묶음 · 제목 · 설명 · 코드에 띄어 쓴 낱말을 모두 담은 예제만 남긴다(대소문자 무시). */
    private void filter(List<String> haystacks) {
        String[] words = search.getText().strip().toLowerCase(Locale.ROOT).split("\\s+");
        JsExamples.Example keep = list.getSelectedValue();
        List<JsExamples.Example> shown = new ArrayList<>();
        for (int i = 0; i < examples.size(); i++) {
            boolean all = true;
            for (String w : words) {
                if (!w.isEmpty() && !haystacks.get(i).contains(w)) {
                    all = false;
                    break;
                }
            }
            if (all) {
                shown.add(examples.get(i));
            }
        }
        list.setListData(shown.toArray(new JsExamples.Example[0]));
        if (keep != null && shown.contains(keep)) {
            list.setSelectedValue(keep, true);
        }
    }

    private JComponent resultPanel() {
        output.setEditable(false);
        output.setFont(EditorColorsManager.getInstance().getGlobalScheme().getFont(EditorFontType.PLAIN));
        output.setBorder(JBUI.Borders.empty(PADDING));
        output.getEmptyText().setFont(JBFont.label());
        output.getEmptyText().setText(BootServersBundle.message("js.output.empty"))
                .appendLine(BootServersBundle.message("js.output.empty.more"));
        JBTable table = new JBTable(tableModel);
        table.setAutoResizeMode(JBTable.AUTO_RESIZE_ALL_COLUMNS);
        // IntelliJ 기본 표 모양: 칸 선 없이 줄 무늬로 나눈다(칸마다 선을 그리면 바깥 선과 겹쳐 두 줄로 보인다).
        table.setShowGrid(false);
        table.setIntercellSpacing(new Dimension(0, 0));
        table.setStriped(true);
        table.getEmptyText().setText(BootServersBundle.message("js.table.empty"));
        tablePick.addActionListener(e -> showTable(tablePick.getSelectedIndex()));
        tableNote.setForeground(UIUtil.getContextHelpForeground());
        JPanel tablePanel = new JPanel(new BorderLayout());
        JPanel pickRow = new JPanel(new BorderLayout());
        pickRow.add(tablePick, BorderLayout.CENTER);
        tableTop.add(FormBuilder.createFormBuilder()
                .addLabeledComponent(BootServersBundle.message("js.table.pick"), pickRow)
                .getPanel(), BorderLayout.CENTER);
        tableTop.setBorder(JBUI.Borders.empty(PADDING));
        tableTop.setVisible(false);
        tableNote.setBorder(JBUI.Borders.empty(PADDING));
        tablePanel.add(tableTop, BorderLayout.NORTH);
        tablePanel.add(tableNote, BorderLayout.SOUTH);
        tablePanel.add(ScrollPaneFactory.createScrollPane(table, true), BorderLayout.CENTER);
        resultTabs.add(BootServersBundle.message("js.tab.output"), ScrollPaneFactory.createScrollPane(output, true));
        resultTabs.add(BootServersBundle.message("js.tab.table"), tablePanel);
        nodeButton.setVisible(false);
        nodeButton.addActionListener(e -> WebInstaller.installNode(project));
        JPanel foot = new JPanel(new BorderLayout(JBUI.scale(PADDING), 0));
        foot.add(status, BorderLayout.CENTER);
        foot.add(nodeButton, BorderLayout.EAST);
        foot.setBorder(JBUI.Borders.empty(PADDING));
        JPanel body = new JPanel(new BorderLayout());
        body.add(resultTabs.cards, BorderLayout.CENTER);
        body.add(foot, BorderLayout.SOUTH);
        return column(resultTabs.buttons, null, body);
    }

    /** 입력 데이터 「바꾸기」: 앞 셋은 데이터 칸을 바꾸고, 뒤 둘은 만든 코드를 출력에 보인다. */
    private JButton convertButton() {
        JButton button = new JButton(BootServersBundle.message("js.convert"));
        button.addActionListener(e -> {
            List<JsBench.Mode> modes = List.of(JsBench.Mode.TSV, JsBench.Mode.CAMEL, JsBench.Mode.PRETTY, JsBench.Mode.TS, JsBench.Mode.PROPS);
            JBPopupFactory.getInstance().createPopupChooserBuilder(modes)
                    .setRenderer(new ColoredListCellRenderer<JsBench.Mode>() {
                        @Override
                        protected void customizeCellRenderer(@NotNull JList<? extends JsBench.Mode> l, JsBench.Mode m, int index,
                                                             boolean selected, boolean focus) {
                            append(BootServersBundle.message("js.convert." + m.arg));
                        }
                    })
                    .setItemChosenCallback(this::convert)
                    .createPopup()
                    .show(new RelativePoint(button, new java.awt.Point(0, button.getHeight())));
        });
        return button;
    }

    /**
     * 칸 하나: 머리줄(왼쪽 west, 오른쪽 east) 아래 밑줄 한 줄, 그 아래 본문.
     * 세 칸 머리줄이 모두 이 모양이라 높이 · 밑줄 위치가 같다.
     */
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

    /** 라디오 단추를 한 줄로(단추 사이만 띄움). 머리줄 높이를 라디오 높이로 맞추려고 라벨 칸에도 같은 높이를 준다. */
    private static JPanel radioRow(List<JBRadioButton> radios) {
        JPanel row = new JPanel(new java.awt.GridBagLayout());
        java.awt.GridBagConstraints c = new java.awt.GridBagConstraints();
        for (int i = 0; i < radios.size(); i++) {
            c.insets = JBUI.insetsLeft(i == 0 ? 0 : PADDING * 2);
            row.add(radios.get(i), c);
        }
        return row;
    }

    /** 탭 대신 머리줄 라디오로 고르는 판 묶음. 세 칸 머리줄을 같은 모양 · 높이로 두려고 JBTabbedPane 을 쓰지 않는다. */
    private static final class Switch {
        final List<JBRadioButton> radios = new ArrayList<>();
        final JPanel buttons = new JPanel(new BorderLayout());
        final JPanel cards = new JPanel(new java.awt.CardLayout());
        private final ButtonGroup group = new ButtonGroup();

        void add(String name, JComponent body) {
            int index = radios.size();
            JBRadioButton b = new JBRadioButton(name, index == 0);
            b.addActionListener(e -> show(index));
            group.add(b);
            radios.add(b);
            cards.add(body, String.valueOf(index));
            buttons.removeAll();
            buttons.add(radioRow(radios), BorderLayout.CENTER);
        }

        void setSelectedIndex(int index) {
            radios.get(index).setSelected(true);
            show(index);
        }

        private void show(int index) {
            ((java.awt.CardLayout) cards.getLayout()).show(cards, String.valueOf(index));
        }
    }

    private static OnePixelSplitter splitter(boolean vertical, float proportion, String key, JComponent first, JComponent second) {
        OnePixelSplitter s = new OnePixelSplitter(vertical, proportion);
        s.setSplitterProportionKey(KEY + key);
        s.setHonorComponentsMinimumSize(false);
        s.setFirstComponent(first);
        s.setSecondComponent(second);
        return s;
    }

    /**
     * 코드 · 데이터 칸. 이름(.js · .ts · .json)으로 TextMate 가 문법을 골라 색칠한다.
     * 편집기는 문서를 바꿀 때마다 새로 만들어지므로 이름은 그때그때 name 에서 읽는다.
     */
    private EditorTextField editorField(java.util.function.Supplier<String> name, String text, boolean lineNumbers) {
        Document document = EditorFactory.getInstance().createDocument(text);
        EditorTextField field = new EditorTextField(document, project, fileType(name.get()), false, false);
        field.setFontInheritedFromLAF(false);
        field.addSettingsProvider(e -> {
            e.setVerticalScrollbarVisible(true);
            e.setHorizontalScrollbarVisible(true);
            e.getSettings().setLineNumbersShown(lineNumbers);
            e.getSettings().setFoldingOutlineShown(false);
            e.getSettings().setAdditionalLinesCount(0);
            e.getContentComponent().setBorder(JBUI.Borders.empty(PADDING));
            e.setBorder(JBUI.Borders.empty());
            e.setHighlighter(com.intellij.openapi.editor.highlighter.EditorHighlighterFactory.getInstance()
                    .createEditorHighlighter(project, new LightVirtualFile(name.get(), fileType(name.get()), "")));
        });
        field.setBorder(JBUI.Borders.empty());
        field.setPlaceholder(BootServersBundle.message(lineNumbers ? "js.code.empty" : "js.data.empty"));
        field.setShowPlaceholderWhenFocused(true);
        return field;
    }

    /** 확장자 표에 없으면(TextMate 가 맡는 .js · .ts) 메모리 파일을 감지시켜 TextMate 종류를 받는다. 감지도 안 되면 색 없는 글. */
    public static FileType fileType(String name) {
        String extension = name.substring(name.lastIndexOf('.') + 1);
        FileType type = FileTypeManager.getInstance().getFileTypeByExtension(extension);
        if (type != UnknownFileType.INSTANCE) {
            return type;
        }
        return FileTypeRegistry.getInstance().getFileTypeByFile(new LightVirtualFile(name, ""));
    }

    private void languageChanged() {
        boolean ts = tsButton.isSelected();
        PropertiesComponent.getInstance().setValue(TS_KEY, ts, false);
        codeName = ts ? TS_NAME : JS_NAME;
        Document document = EditorFactory.getInstance().createDocument(code.getText());
        code.setNewDocumentAndFileType(fileType(codeName), document);
        if (code.getEditor() instanceof com.intellij.openapi.editor.ex.EditorEx ex) {
            ex.setHighlighter(com.intellij.openapi.editor.highlighter.EditorHighlighterFactory.getInstance()
                    .createEditorHighlighter(project, new LightVirtualFile(codeName, fileType(codeName), "")));
        }
    }

    /** 예제를 고르면 코드 · 데이터를 채우고 바로 돌려 결과를 보인다. 화면 전용 예제는 돌리지 않고 그렇다고 알린다. */
    private void useExample(@Nullable JsExamples.Example e) {
        if (e == null) {
            if (shownExample == null) {
                description.setText(BootServersBundle.message("js.examples.intro", examples.size()));
            }
            return;
        }
        if (e == shownExample) {
            return;
        }
        shownExample = e;
        description.setText(e.title() + "\n" + e.description());
        fill(shaped(e.code()), e.data());
        if (opening) {
            setStatus(BootServersBundle.message("js.opened.first"), false);
            return;
        }
        Runnable next = e.viewOnly() ? this::showViewOnly : this::run;
        if (running != null) {
            afterStop = next;
            stop();
            return;
        }
        next.run();
    }

    /** 화면 전용 예제: 출력 · 표를 비우고 돌리지 않는 까닭을 보인다. */
    private void showViewOnly() {
        tables.clear();
        tablePick.removeAllItems();
        showTable(-1);
        output.setText(BootServersBundle.message("js.example.view.only.output"));
        resultTabs.setSelectedIndex(OUTPUT_TAB);
        setStatus(BootServersBundle.message("js.example.view.only.note"), false);
    }

    private void useGenerated(String generated) {
        fill(shaped(generated), dataText());
        run();
    }

    /** 「arrow 펑션」 이 켜져 있으면 function 선언을 arrow 펑션으로 바꾼 코드, 아니면 그대로. */
    private String shaped(String text) {
        return arrowBox.isSelected() ? JsArrow.convert(text).code() : text;
    }

    /**
     * 「arrow 펑션」 을 켜고 끄면 지금 코드를 그 모양으로 바꾼다. 켜면 코드 영역의 function 선언을 바꾸고,
     * 끄면 보이는 예제를 손대지 않았을 때만 원래 예제 코드로 돌아간다(직접 수정한 코드는 되돌리기로).
     */
    private void arrowChanged() {
        PropertiesComponent.getInstance().setValue(ARROW_KEY, arrowBox.isSelected(), false);
        String now = code.getText();
        JsExamples.Example shown = shownExample;
        boolean untouched = shown != null && (now.equals(shown.code()) || now.equals(JsArrow.convert(shown.code()).code()));
        if (!arrowBox.isSelected()) {
            if (untouched) {
                fill(shown.code(), dataText());
            } else if (!now.isBlank()) {
                setStatus(BootServersBundle.message("js.arrow.off.edited"), false);
            }
            return;
        }
        JsArrow.Result r = JsArrow.convert(untouched ? shown.code() : now);
        fill(r.code(), dataText());
        if (r.kept() > 0) {
            setStatus(BootServersBundle.message("js.arrow.kept", r.converted(), r.kept()), false);
        } else if (r.converted() > 0) {
            setStatus(BootServersBundle.message("js.arrow.done", r.converted()), false);
        }
    }

    /** 코드 · 데이터를 바꾼다. 바꾸기 전 글은 되돌리기에 남긴다(같은 글이면 남기지 않는다). */
    private void fill(String newCode, String newData) {
        String oldCode = code.getText();
        String oldData = dataText();
        if (oldCode.equals(newCode) && oldData.equals(newData)) {
            return;
        }
        if (!oldCode.isBlank() || !oldData.isBlank()) {
            undo.push(new String[]{oldCode, oldData});
            while (undo.size() > UNDO_LIMIT) {
                undo.removeLast();
            }
            undoAction.setEnabled(true);
        }
        code.setText(newCode);
        data.setText(newData);
    }

    private void undo() {
        String[] last = undo.poll();
        if (last == null) {
            return;
        }
        code.setText(last[0]);
        data.setText(last[1]);
        undoAction.setEnabled(!undo.isEmpty());
    }

    private String dataText() {
        return data.getText();
    }

    private void run() {
        if (running != null) {
            return;
        }
        execute(tsButton.isSelected() ? JsBench.Mode.RUN_TS : JsBench.Mode.RUN_JS);
    }

    private void convert(JsBench.Mode mode) {
        if (running != null) {
            return;
        }
        if (dataText().isBlank()) {
            setStatus(BootServersBundle.message("js.convert.empty"), true);
            return;
        }
        execute(mode);
    }

    /** 풀 스레드에서 Node 로 돌리고 결과를 창에 놓는다. 창을 닫으면 stop() 이 끊는다. */
    private void execute(JsBench.Mode mode) {
        Path base = WebLspSupport.baseDir();
        Path node = WebTools.findNode(base, System.getenv("PATH"), SystemInfo.isWindows);
        nodeButton.setVisible(false);
        if (node == null) {
            setStatus(BootServersBundle.message("js.node.missing"), true);
            nodeButton.setVisible(SystemInfo.isWindows && NodeDist.arch(System.getProperty("os.arch")) != null);
            return;
        }
        Path tsLib = null;
        if (mode == JsBench.Mode.RUN_TS) {
            tsLib = WebTools.tsdk(null, base);
            if (!Files.isRegularFile(tsLib.resolve("typescript.js"))) {
                setStatus(BootServersBundle.message("js.ts.missing"), true);
                return;
            }
        }
        String codeText = code.getText();
        String dataValue = dataText();
        JsBench.Run run = new JsBench.Run();
        running = run;
        runAction.setEnabled(false);
        stopAction.setEnabled(true);
        setStatus(BootServersBundle.message(mode.runs() ? "js.running" : "js.converting"), false);
        Path tsPath = tsLib;
        ModalityState modality = ModalityState.stateForComponent(getContentPanel());
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            JsBench.Result result = null;
            String failure = null;
            try {
                result = run.execute(node, mode, codeText, dataValue, tsPath);
            } catch (IOException | RuntimeException e) {
                LOG.warn(e);
                failure = e.getMessage() == null ? e.toString() : e.getMessage();
            }
            JsBench.Result done = result;
            String error = failure;
            ApplicationManager.getApplication().invokeLater(() -> finished(run, mode, done, error), modality);
        });
    }

    private void stop() {
        JsBench.Run run = running;
        if (run != null) {
            run.stop();
        }
    }

    private void finished(JsBench.Run run, JsBench.Mode mode, @Nullable JsBench.Result result, @Nullable String failure) {
        if (running != run) {
            return;
        }
        running = null;
        runAction.setEnabled(true);
        stopAction.setEnabled(false);
        if (isDisposed()) {
            return;
        }
        if (afterStop != null) {
            Runnable next = afterStop;
            afterStop = null;
            next.run();
            return;
        }
        if (result == null) {
            setStatus(BootServersBundle.message("js.start.failed", failure), true);
            return;
        }
        if (!mode.runs()) {
            convertDone(mode, result);
            return;
        }
        show(result);
    }

    /** 바꾸기 결과: 데이터를 바꾸는 것은 데이터 칸에, 코드를 만드는 것은 출력에 놓는다. */
    private void convertDone(JsBench.Mode mode, JsBench.Result result) {
        String out = null;
        StringBuilder errors = new StringBuilder();
        for (JsBench.Event e : result.events()) {
            if (e.kind() == JsBench.Kind.OUT) {
                out = e.text();
            } else if (e.kind() == JsBench.Kind.ERROR || e.kind() == JsBench.Kind.TEXT) {
                errors.append(firstLine(e.text())).append(' ');
            }
        }
        if (out == null || result.failed()) {
            setStatus(BootServersBundle.message("js.convert.failed", errors.toString().strip()), true);
            return;
        }
        if (mode == JsBench.Mode.TS || mode == JsBench.Mode.PROPS) {
            output.setText(out);
            output.setCaretPosition(0);
            resultTabs.setSelectedIndex(OUTPUT_TAB);
            setStatus(BootServersBundle.message("js.convert.output"), false);
            return;
        }
        fill(code.getText(), out);
        setStatus(BootServersBundle.message("js.convert.done"), false);
    }

    private static String firstLine(String text) {
        int newline = text.indexOf('\n');
        return newline < 0 ? text : text.substring(0, newline);
    }

    private void show(JsBench.Result result) {
        StringBuilder text = new StringBuilder();
        tables.clear();
        String browserName = null;
        for (JsBench.Event e : result.events()) {
            switch (e.kind()) {
                case TABLE -> {
                    tables.add(e);
                    text.append(BootServersBundle.message("js.output.table", tables.size(), e.rows().size() + e.more())).append('\n');
                }
                case VALUE -> text.append(BootServersBundle.message("js.output.value")).append(' ').append(e.text()).append('\n');
                case WARN -> text.append(BootServersBundle.message("js.output.warn")).append(' ').append(e.text()).append('\n');
                case ERROR -> {
                    text.append(BootServersBundle.message("js.output.error")).append(' ').append(e.text()).append('\n');
                    if (browserName == null) {
                        browserName = JsBench.browserOnlyName(e.text());
                    }
                }
                default -> text.append(e.text()).append('\n');
            }
        }
        if (browserName != null) {
            text.append('\n').append(BootServersBundle.message("js.output.browser", browserName)).append('\n');
        }
        output.setText(text.toString());
        output.setCaretPosition(0);
        tablePick.removeAllItems();
        for (int i = 0; i < tables.size(); i++) {
            tablePick.addItem(BootServersBundle.message("js.table.name", i + 1, tables.get(i).rows().size() + tables.get(i).more()));
        }
        if (tables.isEmpty()) {
            showTable(-1);
        } else {
            tablePick.setSelectedIndex(tables.size() - 1);
        }
        boolean errors = result.failed();
        resultTabs.setSelectedIndex(!tables.isEmpty() && !errors ? TABLE_TAB : OUTPUT_TAB);
        String seconds = String.format(Locale.ROOT, "%.2f", result.elapsedMs() / 1000.0);
        if (result.timedOut()) {
            setStatus(BootServersBundle.message("js.status.timeout", JsBench.TIMEOUT_MS / 1000), true);
        } else if (result.truncated()) {
            setStatus(BootServersBundle.message("js.status.truncated"), true);
        } else if (result.cancelled()) {
            setStatus(BootServersBundle.message("js.status.stopped"), true);
        } else if (errors) {
            setStatus(BootServersBundle.message("js.status.error", seconds), true);
        } else {
            status.setForeground(SUCCESS);
            status.setText(BootServersBundle.message("js.status.ok", seconds));
        }
    }

    private void showTable(int index) {
        tableModel.setRowCount(0);
        tableModel.setColumnCount(0);
        tableNote.setText("");
        tableTop.setVisible(tables.size() > 1);
        if (index < 0 || index >= tables.size()) {
            return;
        }
        JsBench.Event t = tables.get(index);
        tableModel.setColumnIdentifiers(t.columns().toArray());
        for (List<String> row : t.rows()) {
            tableModel.addRow(row.toArray());
        }
        if (t.more() > 0) {
            tableNote.setText(BootServersBundle.message("js.table.more", t.rows().size(), t.more()));
        }
    }

    private void insert() {
        if (target == null || source == null || source.isDisposed() || !target.isValid()) {
            setStatus(BootServersBundle.message("js.insert.gone"), true);
            return;
        }
        Document document = target.getDocument();
        if (!document.isWritable()) {
            setStatus(BootServersBundle.message("js.insert.readonly"), true);
            return;
        }
        String text = code.getText();
        WriteCommandAction.runWriteCommandAction(project, BootServersBundle.message("js.insert"), null,
                () -> document.replaceString(target.getStartOffset(), target.getEndOffset(), text));
        setStatus(BootServersBundle.message("js.inserted"), false);
    }

    private void copy(String text, String doneKey) {
        CopyPasteManager.getInstance().setContents(new StringSelection(text));
        setStatus(BootServersBundle.message(doneKey), false);
    }

    private void setStatus(String text, boolean error) {
        status.setForeground(error ? ERROR : UIUtil.getContextHelpForeground());
        status.setText(text);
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
