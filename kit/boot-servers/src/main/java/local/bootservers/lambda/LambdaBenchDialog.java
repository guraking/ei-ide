package local.bootservers.lambda;

import local.bootservers.BootServersBundle;
import local.bootservers.MoaAi;
import local.bootservers.ui.DialogSize;
import local.bootservers.ui.ListTitle;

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
import com.intellij.openapi.editor.event.DocumentListener;
import com.intellij.openapi.editor.highlighter.EditorHighlighterFactory;
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.fileTypes.FileTypeManager;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.projectRoots.JavaSdk;
import com.intellij.openapi.projectRoots.ProjectJdkTable;
import com.intellij.openapi.projectRoots.Sdk;
import com.intellij.openapi.roots.ProjectRootManager;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.SystemInfo;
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
import com.intellij.ui.awt.RelativePoint;
import com.intellij.ui.components.ActionLink;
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
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Point;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

/**
 * 람다 작업대. 모달이 아니라 편집기를 오가며 쓴다. 처음에는 화면의 FIRST_SIZE 비율로 열고, 바꾼 크기는 IntelliJ 가 기억한다.
 * 왼쪽: 「예제」 · 「단계로 만들기」 · 「AI」(이 PC 에 AI 가 있을 때). 가운데: 준비 칸 위, 람다 · for 문 칸 아래 나란히. 오른쪽: 결과(출력 · 표).
 * 세 칸은 프로젝트 JDK(없으면 등록된 JDK, 그것도 없으면 IDE 실행 환경)로 돌리고(LambdaBench), 람다 · for 문 결과가 같은지 상태 줄에 보인다.
 * 편집기에서 열었으면 「에디터에 넣기」 가 열 때 고른 자리(고른 글이 없으면 커서)를 람다 칸이나 for 문 칸 코드로 바꾼다.
 */
public final class LambdaBenchDialog extends DialogWrapper {

    private static final Logger LOG = Logger.getInstance(LambdaBenchDialog.class);
    private static final double FIRST_SIZE = 0.75;
    private static final String KEY = "KingGura.LambdaBench.";
    private static final float LEFT_SPLIT = 0.22f;
    private static final float CENTER_SPLIT = 0.62f;
    private static final float PREP_SPLIT = 0.4f;
    private static final float CODE_SPLIT = 0.5f;
    private static final int UNDO_LIMIT = 30;
    private static final int PREP_DEBOUNCE_MS = 400;
    private static final int PADDING = 6;
    private static final int AI_ROWS = 4;
    private static final String JAVA_EXTENSION = "java";
    private static final String SAMPLE_PREP = "부품";
    private static final String RUN_SHORTCUT = "control ENTER";
    /** 편집기에서 고른 글이 이것을 담고 STREAM 을 담지 않으면 for 문 칸에 넣는다. */
    private static final String LOOP_MARK = "for (";
    private static final String STREAM_MARK = ".stream()";
    private static final int OUTPUT_TAB = 0;
    private static final int TABLE_TAB = 1;
    private static final Color ERROR = JBColor.namedColor("Label.errorForeground", new JBColor(0xC7222D, 0xFF5261));
    private static final Color SUCCESS = JBColor.namedColor("Label.successForeground", new JBColor(0x208A3C, 0x5FB865));

    private final Project project;
    private final @Nullable Editor source;
    private final @Nullable RangeMarker target;
    private final List<LambdaExamples.Example> examples;
    private final EditorTextField prep;
    private final EditorTextField lambda;
    private final EditorTextField loop;
    private final SearchTextField search = new SearchTextField(false);
    private final JBList<LambdaExamples.Example> list = new JBList<>() {
        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }
    };
    private final JBTextArea description = new JBTextArea();
    private final LambdaStepsPanel steps;
    private final JBLabel status = new JBLabel();
    private final JBLabel jdkLabel = new JBLabel();
    private final JBTextArea aiWant = new JBTextArea(AI_ROWS, 0);
    private final JBLabel aiStatus = new JBLabel();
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
    private final Action runAction = action(BootServersBundle.message("lambda.run"), this::run);
    private final Action stopAction = action(BootServersBundle.message("lambda.stop"), () -> {
        afterStop = null;
        stop();
    });
    private final Action undoAction = action(BootServersBundle.message("lambda.undo"), this::undo);
    private final Action insertAction = popupAction(BootServersBundle.message("lambda.insert.pick"), List.of("lambda.pick.lambda", "lambda.pick.loop"),
            key -> insert(key.equals("lambda.pick.lambda")));
    private final Action copyAction = popupAction(BootServersBundle.message("lambda.copy"),
            List.of("lambda.pick.lambda", "lambda.pick.loop", "lambda.pick.output"), this::copy);
    private final Timer prepTimer;
    private final List<LambdaBench.Event> tables = new ArrayList<>();
    private @Nullable LambdaBench.Run running;
    private @Nullable LambdaExamples.Example shownExample;
    private @Nullable Runnable afterStop;

    /** 작업대를 연다. editor 는 열 때의 편집기(없으면 null), selected 는 고른 글. */
    public static void open(Project project, @Nullable Editor editor, @Nullable String selected) {
        List<LambdaExamples.Example> examples;
        try {
            examples = LambdaExamples.load();
        } catch (IOException | IllegalArgumentException e) {
            LOG.warn(e);
            examples = List.of();
        }
        new LambdaBenchDialog(project, editor, selected, examples).show();
    }

    private LambdaBenchDialog(Project project, @Nullable Editor editor, @Nullable String selected, List<LambdaExamples.Example> examples) {
        super(project, null, true, IdeModalityType.MODELESS);
        this.project = project;
        this.examples = examples;
        this.source = editor;
        this.target = editor == null ? null : marker(editor);
        String text = selected == null ? "" : selected;
        boolean selectedLoop = text.contains(LOOP_MARK) && !text.contains(STREAM_MARK);
        prep = editorField("준비", "", "lambda.prep.empty");
        lambda = editorField("람다", selectedLoop ? "" : text, "lambda.lambda.empty");
        loop = editorField("for문", selectedLoop ? text : "", "lambda.loop.empty");
        steps = new LambdaStepsPanel(this::useGenerated, this::useSample, prep::getText);
        prepTimer = new Timer(PREP_DEBOUNCE_MS, e -> steps.setPrep(prep.getText()));
        prepTimer.setRepeats(false);
        setTitle(BootServersBundle.message("lambda.title"));
        setModal(false);
        getCancelAction().putValue(Action.NAME, BootServersBundle.message("lambda.close"));
        stopAction.setEnabled(false);
        undoAction.setEnabled(false);
        insertAction.setEnabled(target != null);
        init();
        if (examples.isEmpty()) {
            setStatus(BootServersBundle.message("lambda.examples.failed"), true);
        } else if (text.isBlank()) {
            // 선택한 코드 없이 열면 맨 앞 예제(기본 그룹 첫 예제)를 코드 영역에 넣어 두고, 실행은 「실행」 단추로
            LambdaExamples.Example first = examples.get(0);
            shownExample = first;
            description.setText(first.title() + "\n" + first.description());
            fill(first.prep(), first.lambda(), first.loop());
            list.setSelectedIndex(0);
        }
    }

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
        return KEY + "size";
    }

    @Override
    public Dimension getInitialSize() {
        return DialogSize.ofScreen(FIRST_SIZE, FIRST_SIZE);
    }

    @Override
    protected Action @NotNull [] createLeftSideActions() {
        return new Action[]{runAction, stopAction, copyAction, undoAction};
    }

    @Override
    protected Action @NotNull [] createActions() {
        return new Action[]{insertAction, getCancelAction()};
    }

    /** 실행 · 넣기는 파란 단추로 보이되 Enter 기본 단추로 두지 않는다(코드 칸에서 Enter 가 줄바꿈이 되게). */
    @Override
    protected JButton createJButtonForAction(Action action) {
        JButton b = super.createJButtonForAction(action);
        if (action == insertAction || action == runAction) {
            b.putClientProperty(com.intellij.ide.ui.laf.darcula.ui.DarculaButtonUI.DEFAULT_STYLE_KEY, true);
        }
        return b;
    }

    /** 누르면 단추 아래에 고를 목록(글 열쇠)을 띄우는 동작(「복사…」 · 「에디터에 넣기…」). */
    private static Action popupAction(String name, List<String> keys, java.util.function.Consumer<String> picked) {
        return new AbstractAction(name) {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (e.getSource() instanceof JComponent b) {
                    choose(b, keys, picked);
                }
            }
        };
    }

    private static void choose(JComponent b, List<String> keys, java.util.function.Consumer<String> picked) {
        JBPopupFactory.getInstance().createPopupChooserBuilder(keys)
                .setRenderer(new ColoredListCellRenderer<String>() {
                    @Override
                    protected void customizeCellRenderer(@NotNull JList<? extends String> l, String key, int index, boolean selected, boolean focus) {
                        append(BootServersBundle.message(key));
                    }
                })
                .setItemChosenCallback(picked::accept)
                .createPopup()
                .show(new RelativePoint(b, new Point(0, b.getHeight())));
    }

    @Override
    protected @NotNull JComponent createCenterPanel() {
        Switch left = new Switch();
        left.add(BootServersBundle.message("lambda.tab.examples"), examplePanel());
        left.add(BootServersBundle.message("lambda.tab.steps"), steps.component());
        boolean ai = MoaAi.available();
        if (ai) {
            left.add(BootServersBundle.message("lambda.tab.ai"), aiPanel());
            left.radios.get(left.radios.size() - 1).setToolTipText(BootServersBundle.message("lambda.tab.ai.tip"));
        }

        JComponent lambdaColumn = column(label(BootServersBundle.message("lambda.lambda")), ai ? convertButton(true) : null, lambda);
        JComponent loopColumn = column(label(BootServersBundle.message("lambda.loop")), ai ? convertButton(false) : null, loop);
        OnePixelSplitter codes = splitter(false, CODE_SPLIT, "codeSplit", lambdaColumn, loopColumn);
        OnePixelSplitter prepAndCodes = splitter(true, PREP_SPLIT, "prepSplit",
                column(label(BootServersBundle.message("lambda.prep")), null, prep), codes);
        OnePixelSplitter center = splitter(false, CENTER_SPLIT, "centerSplit", prepAndCodes, resultPanel());
        OnePixelSplitter main = splitter(false, LEFT_SPLIT, "leftSplit", column(left.buttons, null, left.cards), center);

        JPanel root = new JPanel(new BorderLayout()) {
            @Override
            public Dimension getMinimumSize() {
                return new Dimension(0, 0);
            }
        };
        root.add(main, BorderLayout.CENTER);

        DumbAwareAction.create(e -> run()).registerCustomShortcutSet(CustomShortcutSet.fromString(RUN_SHORTCUT), root, getDisposable());
        prep.addDocumentListener(new DocumentListener() {
            @Override
            public void documentChanged(@NotNull com.intellij.openapi.editor.event.DocumentEvent e) {
                prepTimer.restart();
            }
        });
        Disposable stopOnClose = () -> {
            prepTimer.stop();
            stop();
            if (target != null) {
                target.dispose();
            }
        };
        Disposer.register(getDisposable(), stopOnClose);
        return root;
    }

    private JComponent examplePanel() {
        List<String> haystacks = new ArrayList<>(examples.size());
        for (LambdaExamples.Example e : examples) {
            haystacks.add((e.group() + " " + e.title() + " " + e.description() + " " + e.lambda()).toLowerCase(Locale.ROOT));
        }
        list.setListData(examples.toArray(new LambdaExamples.Example[0]));
        list.setCellRenderer(new ColoredListCellRenderer<>() {
            @Override
            protected void customizeCellRenderer(@NotNull JList<? extends LambdaExamples.Example> l, LambdaExamples.Example e, int index,
                                                 boolean selected, boolean focus) {
                append(e.group() + "  ", SimpleTextAttributes.GRAYED_ATTRIBUTES);
                append(ListTitle.fit(l, this, e.title(), ""));
                setToolTipText(e.title());
            }
        });
        list.getEmptyText().setText(BootServersBundle.message("lambda.examples.none"));
        list.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                useExample(list.getSelectedValue());
            }
        });
        search.getTextEditor().getEmptyText().setText(BootServersBundle.message("lambda.examples.search"));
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
        description.setText(BootServersBundle.message("lambda.examples.intro", examples.size()));
        JPanel panel = new JPanel(new BorderLayout(0, JBUI.scale(4)));
        panel.add(search, BorderLayout.NORTH);
        javax.swing.JScrollPane listScroll = ScrollPaneFactory.createScrollPane(list, true);
        listScroll.setHorizontalScrollBarPolicy(javax.swing.ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        panel.add(listScroll, BorderLayout.CENTER);
        panel.add(description, BorderLayout.SOUTH);
        panel.setBorder(JBUI.Borders.empty(PADDING));
        return panel;
    }

    /** 「AI」 탭: 할 일을 말로 적으면 이 PC 의 AI 가 준비 칸을 보고 람다 코드와 for 문 코드를 써서 바로 돌린다. */
    private JComponent aiPanel() {
        aiWant.setLineWrap(true);
        aiStatus.setAllowAutoWrapping(true);
        aiWant.setWrapStyleWord(true);
        aiWant.setFont(JBFont.label());
        aiWant.getEmptyText().setText(BootServersBundle.message("lambda.ai.empty"));
        JButton make = new JButton(BootServersBundle.message("lambda.ai.make"));
        make.addActionListener(e -> aiMake());
        JPanel buttonRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        buttonRow.add(make);
        JBTextArea hint = new JBTextArea(BootServersBundle.message("lambda.ai.hint"));
        hint.setEditable(false);
        hint.setFont(JBFont.label());
        hint.setForeground(UIUtil.getContextHelpForeground());
        hint.setLineWrap(true);
        hint.setWrapStyleWord(true);
        hint.setOpaque(false);
        JPanel form = FormBuilder.createFormBuilder()
                .addLabeledComponent(BootServersBundle.message("lambda.ai.want"), new JBScrollPane(aiWant), true)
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
            showAiStatus(BootServersBundle.message("lambda.ai.need"), true);
            return;
        }
        String answer = MoaAi.ask(project, BootServersBundle.message("lambda.ai.progress"), LambdaAiText.MAKE_SYSTEM,
                LambdaAiText.makeQuestion(want, prep.getText()));
        if (answer == null) {
            // 취소했거나 엔진 오류(알림은 이미 떴다)
            return;
        }
        List<String> blocks = LambdaAiText.blocks(answer);
        if (blocks.isEmpty()) {
            showAiStatus(BootServersBundle.message("lambda.ai.none"), true);
            return;
        }
        list.clearSelection();
        fill(prep.getText(), blocks.get(0), blocks.size() > 1 ? blocks.get(1) : "");
        run();
        showAiStatus(BootServersBundle.message(blocks.size() > 1 ? "lambda.ai.done" : "lambda.ai.one"), false);
    }

    /** 람다 칸 · for 문 칸 머리줄의 「AI 로 바꾸기」: 이 칸 코드를 반대 모양으로 바꿔 반대 칸에 넣고 돌린다. */
    private JComponent convertButton(boolean toLoop) {
        // 머리줄 높이가 다른 칸과 같도록 단추 대신 글 링크로 둔다
        return new ActionLink(BootServersBundle.message(toLoop ? "lambda.ai.to.loop" : "lambda.ai.to.lambda"), e -> {
            String code = (toLoop ? lambda : loop).getText();
            if (code.isBlank()) {
                setStatus(BootServersBundle.message(toLoop ? "lambda.ai.to.loop.empty" : "lambda.ai.to.lambda.empty"), true);
                return;
            }
            String answer = MoaAi.ask(project, BootServersBundle.message("lambda.ai.progress"), LambdaAiText.CONVERT_SYSTEM,
                    LambdaAiText.convertQuestion(code, toLoop, prep.getText()));
            if (answer == null) {
                return;
            }
            List<String> blocks = LambdaAiText.blocks(answer);
            if (blocks.isEmpty()) {
                setStatus(BootServersBundle.message("lambda.ai.none"), true);
                return;
            }
            list.clearSelection();
            fill(prep.getText(), toLoop ? lambda.getText() : blocks.get(0), toLoop ? blocks.get(0) : loop.getText());
            run();
        });
    }

    private void showAiStatus(String text, boolean error) {
        aiStatus.setForeground(error ? ERROR : UIUtil.getContextHelpForeground());
        aiStatus.setText(wrapped(text));
    }

    /** 찾기: 묶음 · 제목 · 설명 · 람다 코드에 띄어 쓴 낱말을 모두 담은 예제만 남긴다(대소문자 무시). */
    private void filter(List<String> haystacks) {
        String[] words = search.getText().strip().toLowerCase(Locale.ROOT).split("\\s+");
        LambdaExamples.Example keep = list.getSelectedValue();
        List<LambdaExamples.Example> shown = new ArrayList<>();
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
        list.setListData(shown.toArray(new LambdaExamples.Example[0]));
        if (keep != null && shown.contains(keep)) {
            list.setSelectedValue(keep, true);
        }
    }

    private JComponent resultPanel() {
        output.setEditable(false);
        output.setFont(EditorColorsManager.getInstance().getGlobalScheme().getFont(EditorFontType.PLAIN));
        output.setBorder(JBUI.Borders.empty(PADDING));
        output.getEmptyText().setFont(JBFont.label());
        output.getEmptyText().setText(BootServersBundle.message("lambda.output.empty"))
                .appendLine(BootServersBundle.message("lambda.output.empty.more"));
        JBTable table = new JBTable(tableModel);
        table.setAutoResizeMode(JBTable.AUTO_RESIZE_ALL_COLUMNS);
        table.setShowGrid(false);
        table.setIntercellSpacing(new Dimension(0, 0));
        table.setStriped(true);
        table.getEmptyText().setText(BootServersBundle.message("lambda.table.empty"));
        tablePick.addActionListener(e -> showTable(tablePick.getSelectedIndex()));
        tableNote.setForeground(UIUtil.getContextHelpForeground());
        JPanel pickRow = new JPanel(new BorderLayout());
        pickRow.add(tablePick, BorderLayout.CENTER);
        tableTop.add(FormBuilder.createFormBuilder()
                .addLabeledComponent(BootServersBundle.message("lambda.table.pick"), pickRow)
                .getPanel(), BorderLayout.CENTER);
        tableTop.setBorder(JBUI.Borders.empty(PADDING));
        tableTop.setVisible(false);
        tableNote.setBorder(JBUI.Borders.empty(PADDING));
        JPanel tablePanel = new JPanel(new BorderLayout());
        tablePanel.add(tableTop, BorderLayout.NORTH);
        tablePanel.add(tableNote, BorderLayout.SOUTH);
        tablePanel.add(ScrollPaneFactory.createScrollPane(table, true), BorderLayout.CENTER);
        resultTabs.add(BootServersBundle.message("lambda.tab.output"), ScrollPaneFactory.createScrollPane(output, true));
        resultTabs.add(BootServersBundle.message("lambda.tab.table"), tablePanel);
        jdkLabel.setForeground(UIUtil.getContextHelpForeground());
        status.setAllowAutoWrapping(true);
        jdkLabel.setAllowAutoWrapping(true);
        JPanel foot = new JPanel(new BorderLayout(0, JBUI.scale(2)));
        foot.add(status, BorderLayout.CENTER);
        foot.add(jdkLabel, BorderLayout.SOUTH);
        foot.setBorder(JBUI.Borders.compound(JBUI.Borders.customLineTop(JBColor.border()), JBUI.Borders.empty(PADDING)));
        JPanel body = new JPanel(new BorderLayout());
        body.add(resultTabs.cards, BorderLayout.CENTER);
        body.add(foot, BorderLayout.SOUTH);
        return column(resultTabs.buttons, null, body);
    }

    /** 칸 하나: 머리줄(왼쪽 west, 오른쪽 east) 아래 밑줄 한 줄, 그 아래 본문. 모든 칸 머리줄이 이 모양이라 높이 · 밑줄 위치가 같다. */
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

    private static JPanel radioRow(List<JBRadioButton> radios) {
        JPanel row = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        for (int i = 0; i < radios.size(); i++) {
            c.insets = JBUI.insetsLeft(i == 0 ? 0 : PADDING * 2);
            row.add(radios.get(i), c);
        }
        return row;
    }

    /** 탭 대신 머리줄 라디오로 고르는 판 묶음. 칸 머리줄을 같은 모양 · 높이로 두려고 JBTabbedPane 을 쓰지 않는다. */
    private static final class Switch {
        final List<JBRadioButton> radios = new ArrayList<>();
        final JPanel buttons = new JPanel(new BorderLayout());
        final JPanel cards = new JPanel(new CardLayout());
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
            ((CardLayout) cards.getLayout()).show(cards, String.valueOf(index));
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

    /** 자바 색을 입힌 코드 칸. 문서에 PSI 가 없어 빨간 줄(오류 검사)은 없고 글자 색만 입힌다. */
    private EditorTextField editorField(String name, String text, String placeholderKey) {
        FileType type = FileTypeManager.getInstance().getFileTypeByExtension(JAVA_EXTENSION);
        Document document = EditorFactory.getInstance().createDocument(text);
        EditorTextField field = new EditorTextField(document, project, type, false, false);
        field.setFontInheritedFromLAF(false);
        Supplier<LightVirtualFile> file = () -> new LightVirtualFile(name + "." + JAVA_EXTENSION, type, "");
        field.addSettingsProvider(e -> {
            e.setVerticalScrollbarVisible(true);
            e.setHorizontalScrollbarVisible(true);
            e.getSettings().setLineNumbersShown(true);
            e.getSettings().setFoldingOutlineShown(false);
            e.getSettings().setAdditionalLinesCount(0);
            e.getContentComponent().setBorder(JBUI.Borders.empty(PADDING));
            e.setBorder(JBUI.Borders.empty());
            e.setHighlighter(EditorHighlighterFactory.getInstance().createEditorHighlighter(project, file.get()));
        });
        field.setBorder(JBUI.Borders.empty());
        field.setPlaceholder(BootServersBundle.message(placeholderKey));
        field.setShowPlaceholderWhenFocused(true);
        return field;
    }

    /** 예제를 고르면 세 칸을 채우고 바로 돌려 결과를 보인다. */
    private void useExample(@Nullable LambdaExamples.Example e) {
        if (e == null) {
            // 찾기로 가려졌거나 다른 곳에서 칸을 채웠으면 같은 예제를 다시 골라 불러올 수 있게
            shownExample = null;
            return;
        }
        if (e == shownExample) {
            return;
        }
        shownExample = e;
        description.setText(e.title() + "\n" + e.description());
        fill(e.prep(), e.lambda(), e.loop());
        run();
    }

    private void useGenerated(LambdaSteps.Code code) {
        list.clearSelection();
        fill(prep.getText(), code.lambda(), code.loop());
        run();
    }

    /** 단계로 만들기의 「보기 데이터 넣기」: 예제 파일의 부품 준비 글을 준비 칸에 넣는다. */
    private void useSample() {
        try {
            String sample = LambdaExamples.shared(SAMPLE_PREP);
            list.clearSelection();
            fill(sample, lambda.getText(), loop.getText());
            steps.setPrep(sample);
        } catch (IOException e) {
            LOG.warn(e);
            setStatus(BootServersBundle.message("lambda.examples.failed"), true);
        }
    }

    /** 세 칸을 바꾼다. 바꾸기 전 글은 되돌리기에 남긴다(같은 글이면 남기지 않는다). */
    private void fill(String newPrep, String newLambda, String newLoop) {
        String[] old = {prep.getText(), lambda.getText(), loop.getText()};
        if (old[0].equals(newPrep) && old[1].equals(newLambda) && old[2].equals(newLoop)) {
            return;
        }
        if (!old[0].isBlank() || !old[1].isBlank() || !old[2].isBlank()) {
            undo.push(old);
            while (undo.size() > UNDO_LIMIT) {
                undo.removeLast();
            }
            undoAction.setEnabled(true);
        }
        prep.setText(newPrep);
        lambda.setText(newLambda);
        loop.setText(newLoop);
    }

    private void undo() {
        String[] last = undo.poll();
        if (last == null) {
            return;
        }
        list.clearSelection();
        prep.setText(last[0]);
        lambda.setText(last[1]);
        loop.setText(last[2]);
        undoAction.setEnabled(!undo.isEmpty());
    }

    /** 돌릴 JDK: 프로젝트 JDK, 아니면 등록된 JDK 중 가장 높은 판, 그것도 없으면 컴파일러가 든 IDE 실행 환경. 모두 MIN_FEATURE 이상. */
    public record Jdk(Path java, String label) {
    }

    private @Nullable Jdk findJdk() {
        return findJdk(project);
    }

    /** 다른 작업대도 같은 순서로 JDK 를 고른다. */
    public static @Nullable Jdk findJdk(Project project) {
        Sdk projectSdk = ProjectRootManager.getInstance(project).getProjectSdk();
        Jdk jdk = usable(projectSdk, "lambda.jdk.project");
        if (jdk != null) {
            return jdk;
        }
        Sdk best = null;
        for (Sdk sdk : ProjectJdkTable.getInstance().getSdksOfType(JavaSdk.getInstance())) {
            if (usable(sdk, "lambda.jdk.registered") != null
                    && (best == null || LambdaBench.feature(sdk.getVersionString()) > LambdaBench.feature(best.getVersionString()))) {
                best = sdk;
            }
        }
        if (best != null) {
            return usable(best, "lambda.jdk.registered");
        }
        // IDE 실행 환경은 javac 가 든 모듈(jdk.compiler)이 있어야 소스 실행이 된다
        if (Runtime.version().feature() >= LambdaBench.MIN_FEATURE && ModuleLayer.boot().findModule("jdk.compiler").isPresent()) {
            Path java = LambdaBench.javaIn(Path.of(System.getProperty("java.home")), SystemInfo.isWindows);
            if (java != null) {
                return new Jdk(java, BootServersBundle.message("lambda.jdk.ide", Runtime.version().feature()));
            }
        }
        return null;
    }

    private static @Nullable Jdk usable(@Nullable Sdk sdk, String labelKey) {
        if (sdk == null || !(sdk.getSdkType() instanceof JavaSdk) || sdk.getHomePath() == null) {
            return null;
        }
        int feature = LambdaBench.feature(sdk.getVersionString());
        if (feature < LambdaBench.MIN_FEATURE) {
            return null;
        }
        Path java = LambdaBench.javaIn(Path.of(sdk.getHomePath()), SystemInfo.isWindows);
        return java == null ? null : new Jdk(java, BootServersBundle.message(labelKey, sdk.getName(), feature));
    }

    /** 풀 스레드에서 돌리고 결과를 창에 놓는다. 돌고 있으면 끊고 끝난 뒤 새 글로 다시 돌린다. 창을 닫으면 stop() 이 끊는다. */
    private void run() {
        if (running != null) {
            afterStop = this::run;
            stop();
            return;
        }
        if (lambda.getText().isBlank() && loop.getText().isBlank()) {
            setStatus(BootServersBundle.message("lambda.nothing"), true);
            return;
        }
        Jdk jdk = findJdk();
        if (jdk == null) {
            jdkLabel.setText("");
            setStatus(BootServersBundle.message("lambda.jdk.missing", LambdaBench.MIN_FEATURE), true);
            return;
        }
        jdkLabel.setText(wrapped(jdk.label()));
        String prepText = prep.getText();
        String lambdaText = lambda.getText();
        String loopText = loop.getText();
        LambdaBench.Run run = new LambdaBench.Run();
        running = run;
        runAction.setEnabled(false);
        stopAction.setEnabled(true);
        setStatus(BootServersBundle.message("lambda.running"), false);
        ModalityState modality = ModalityState.stateForComponent(getContentPanel());
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            LambdaBench.Result result = null;
            String failure = null;
            try {
                result = run.execute(jdk.java(), prepText, lambdaText, loopText);
            } catch (IOException | RuntimeException e) {
                LOG.warn(e);
                failure = e.getMessage() == null ? e.toString() : e.getMessage();
            }
            LambdaBench.Result done = result;
            String error = failure;
            ApplicationManager.getApplication().invokeLater(() -> finished(run, done, error), modality);
        });
    }

    private void stop() {
        LambdaBench.Run run = running;
        if (run != null) {
            run.stop();
        }
    }

    private void finished(LambdaBench.Run run, @Nullable LambdaBench.Result result, @Nullable String failure) {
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
            setStatus(BootServersBundle.message("lambda.start.failed", failure), true);
            return;
        }
        show(result);
    }

    /** 결과: 출력 탭에는 칸마다 머리줄을 두고 글 · 값 · 표 자리를 적고, 표는 표 탭의 고르기 목록에 칸 이름을 붙여 넣는다. */
    private void show(LambdaBench.Result result) {
        StringBuilder text = new StringBuilder();
        tables.clear();
        List<String> tableNames = new ArrayList<>();
        boolean started = false;
        LambdaBench.Part part = null;
        for (LambdaBench.Event e : result.events()) {
            if (!started || e.part() != part) {
                started = true;
                part = e.part();
                String head = e.part() != null ? e.part().label()
                        : BootServersBundle.message(result.compiled() ? "lambda.output.warning" : "lambda.output.compile");
                text.append(text.length() == 0 ? "" : "\n").append(BootServersBundle.message("lambda.output.head", head)).append('\n');
            }
            String title = e.title() == null ? "" : e.title() + " ";
            switch (e.kind()) {
                case TABLE -> {
                    tables.add(e);
                    String name = (e.part() == null ? "" : e.part().label() + " · ") + title
                            + BootServersBundle.message("lambda.table.rows", e.rows().size() + e.more());
                    tableNames.add(name);
                    text.append(BootServersBundle.message("lambda.output.table", title, e.rows().size() + e.more())).append('\n');
                }
                case VALUE -> text.append(title.isEmpty() ? "" : title.strip() + " = ").append(e.text()).append('\n');
                case ERROR -> text.append(e.part() == null ? "" : BootServersBundle.message("lambda.output.error") + " ").append(e.text()).append('\n');
                default -> text.append(e.text()).append('\n');
            }
        }
        output.setText(text.toString());
        output.setCaretPosition(0);
        tablePick.removeAllItems();
        for (String name : tableNames) {
            tablePick.addItem(name);
        }
        if (tables.isEmpty()) {
            showTable(-1);
        } else {
            tablePick.setSelectedIndex(firstLambdaTable());
        }
        boolean errors = result.failed();
        resultTabs.setSelectedIndex(!tables.isEmpty() && !errors && !Boolean.FALSE.equals(result.same()) ? TABLE_TAB : OUTPUT_TAB);
        String seconds = String.format(Locale.ROOT, "%.2f", result.elapsedMs() / 1000.0);
        if (result.timedOut()) {
            setStatus(BootServersBundle.message("lambda.status.timeout", LambdaBench.TIMEOUT_MS / 1000), true);
        } else if (result.truncated()) {
            setStatus(BootServersBundle.message("lambda.status.truncated"), true);
        } else if (result.cancelled()) {
            setStatus(BootServersBundle.message("lambda.status.stopped"), true);
        } else if (!result.compiled()) {
            setStatus(BootServersBundle.message("lambda.status.compile", seconds), true);
        } else if (errors) {
            setStatus(BootServersBundle.message("lambda.status.error", seconds), true);
        } else if (Boolean.FALSE.equals(result.same())) {
            setStatus(BootServersBundle.message("lambda.status.different", seconds), true);
        } else {
            status.setForeground(SUCCESS);
            status.setText(wrapped(BootServersBundle.message(Boolean.TRUE.equals(result.same()) ? "lambda.status.same" : "lambda.status.ok", seconds)));
        }
    }

    /** 표 탭에 먼저 보일 표: 람다 칸의 첫 표, 없으면 첫 표. */
    private int firstLambdaTable() {
        for (int i = 0; i < tables.size(); i++) {
            if (tables.get(i).part() == LambdaBench.Part.LAMBDA) {
                return i;
            }
        }
        return 0;
    }

    private void showTable(int index) {
        tableModel.setRowCount(0);
        tableModel.setColumnCount(0);
        tableNote.setText("");
        tableTop.setVisible(tables.size() > 1);
        if (index < 0 || index >= tables.size()) {
            return;
        }
        LambdaBench.Event t = tables.get(index);
        tableModel.setColumnIdentifiers(t.columns().toArray());
        for (List<String> row : t.rows()) {
            tableModel.addRow(row.toArray());
        }
        if (t.more() > 0) {
            tableNote.setText(BootServersBundle.message("lambda.table.more", t.rows().size(), t.more()));
        }
    }

    private void insert(boolean lambdaPart) {
        if (target == null || source == null || source.isDisposed() || !target.isValid()) {
            setStatus(BootServersBundle.message("lambda.insert.gone"), true);
            return;
        }
        Document document = target.getDocument();
        if (!document.isWritable()) {
            setStatus(BootServersBundle.message("lambda.insert.readonly"), true);
            return;
        }
        String text = (lambdaPart ? lambda : loop).getText();
        WriteCommandAction.runWriteCommandAction(project, BootServersBundle.message("lambda.insert"), null,
                () -> document.replaceString(target.getStartOffset(), target.getEndOffset(), text));
        setStatus(BootServersBundle.message("lambda.inserted"), false);
    }

    private void copy(String key) {
        String text = switch (key) {
            case "lambda.pick.lambda" -> lambda.getText();
            case "lambda.pick.loop" -> loop.getText();
            default -> output.getText();
        };
        CopyPasteManager.getInstance().setContents(new StringSelection(text));
        setStatus(BootServersBundle.message("lambda.copied", BootServersBundle.message(key)), false);
    }

    private void setStatus(String text, boolean error) {
        status.setForeground(error ? ERROR : UIUtil.getContextHelpForeground());
        status.setText(wrapped(text));
    }

    /** 칸이 좁으면 줄을 바꿔 다 보이게(JBLabel 은 HTML 글만 접는다). */
    private static String wrapped(String text) {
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
