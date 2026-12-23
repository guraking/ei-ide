package local.bootservers.textnum;

import local.bootservers.BootServersBundle;
import local.bootservers.MoaAi;
import local.bootservers.lambda.LambdaBench;
import local.bootservers.lambda.LambdaBenchDialog;
import local.bootservers.ui.DialogSize;
import local.bootservers.ui.ListTitle;

import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.actionSystem.CustomShortcutSet;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.editor.colors.EditorColorsManager;
import com.intellij.openapi.editor.colors.EditorFontType;
import com.intellij.openapi.editor.highlighter.EditorHighlighterFactory;
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.fileTypes.FileTypeManager;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.util.Disposer;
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
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBList;
import com.intellij.ui.components.JBTextArea;
import com.intellij.ui.components.JBTextField;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JTable;
import javax.swing.event.DocumentEvent;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Java 문자열 · 숫자 작업대. 모달이 아니라 에디터를 오가며 쓴다. 처음에는 화면의 FIRST_SIZE 비율로 열고, 바꾼 크기는 IntelliJ 가 기억한다.
 * 왼쪽: 예제(찾기 · 그룹 · 설명). 가운데: 입력 파라미터 · 결과 변수 · 코드. 오른쪽: 입력 값(한 줄에 하나) 위, 결과 테이블 · 출력 아래.
 * 람다 작업대와 같은 JDK(LambdaBenchDialog.findJdk) · 실행기(LambdaBench)로 돌린다.
 */
public final class TextNumBenchDialog extends DialogWrapper {

    private static final Logger LOG = Logger.getInstance(TextNumBenchDialog.class);
    private static final double FIRST_SIZE = 0.75;
    private static final String KEY = "KingGura.TextNumBench.";
    private static final float LEFT_SPLIT = 0.22f;
    private static final float CENTER_SPLIT = 0.45f;
    private static final float VALUES_SPLIT = 0.35f;
    private static final float OUTPUT_SPLIT = 0.75f;
    private static final int PADDING = 6;
    private static final String JAVA_EXTENSION = "java";
    private static final String RUN_SHORTCUT = "control ENTER";
    private static final String NO_PARAMS = "없음";
    private static final Color ERROR_COLOR = JBColor.namedColor("Label.errorForeground", new JBColor(0xC7222D, 0xFF5261));
    private static final Color SUCCESS = JBColor.namedColor("Label.successForeground", new JBColor(0x208A3C, 0x5FB865));

    private final Project project;
    private final List<TextNumExamples.Example> examples;
    private final EditorTextField code;
    private final JBTextField params = new JBTextField();
    private final JBTextField results = new JBTextField();
    private final JBTextArea values = new JBTextArea();
    private final SearchTextField search = new SearchTextField(false);
    private final JBList<TextNumExamples.Example> list = new JBList<>() {
        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }
    };
    private final JBTextArea description = new JBTextArea();
    private final DefaultTableModel tableModel = new DefaultTableModel() {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };
    private final List<Boolean> errorRows = new ArrayList<>();
    private final JBTextArea output = new JBTextArea();
    private final JBLabel status = new JBLabel();
    private final JBLabel jdkLabel = new JBLabel();
    private final Action runAction = action(BootServersBundle.message("textnum.run"), this::run);
    private final Action stopAction = action(BootServersBundle.message("textnum.stop"), () -> {
        afterStop = null;
        stop();
    });
    private final Action copyAction = action(BootServersBundle.message("textnum.copy"), this::copyCode);
    private final Action copyTableAction = action(BootServersBundle.message("textnum.copy.table"), this::copyTable);
    private @Nullable JBTable table;
    private boolean filtering;
    private @Nullable LambdaBench.Run running;
    private @Nullable Runnable afterStop;
    private @Nullable TextNumExamples.Example shownExample;

    /** 작업대를 연다. selected 는 에디터에서 고른 코드(없으면 null): 코드 영역에 넣는다. */
    public static void open(Project project, @Nullable String selected) {
        List<TextNumExamples.Example> examples;
        try {
            examples = TextNumExamples.load();
        } catch (IOException | IllegalArgumentException e) {
            LOG.warn(e);
            examples = List.of();
        }
        new TextNumBenchDialog(project, selected, examples).show();
    }

    private TextNumBenchDialog(Project project, @Nullable String selected, List<TextNumExamples.Example> examples) {
        super(project, null, true, IdeModalityType.MODELESS);
        this.project = project;
        this.examples = examples;
        code = editorField();
        setTitle(BootServersBundle.message("textnum.title"));
        setModal(false);
        getCancelAction().putValue(Action.NAME, BootServersBundle.message("textnum.close"));
        stopAction.setEnabled(false);
        init();
        if (examples.isEmpty()) {
            setStatus(BootServersBundle.message("textnum.examples.failed"), true);
        }
        if (selected != null && !selected.isBlank()) {
            fill(TextNumBench.DEFAULT_PARAMS, TextNumBench.DEFAULT_RESULTS, selected, "");
        } else if (!examples.isEmpty()) {
            // 열 때는 맨 앞 예제를 채워 두고 실행은 「실행」 단추로
            shownExample = examples.get(0);
            list.setSelectedIndex(0);
            showExample(examples.get(0));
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
        return new Action[]{runAction, stopAction, copyAction, copyTableAction};
    }

    @Override
    protected Action @NotNull [] createActions() {
        return new Action[]{getCancelAction()};
    }

    /** 실행은 파란 단추로 보이되 Enter 기본 단추로 두지 않는다(코드 · 입력 값 영역에서 Enter 가 줄바꿈이 되게). */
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
        boolean ai = MoaAi.available();
        params.getEmptyText().setText(BootServersBundle.message("textnum.params.empty"));
        results.getEmptyText().setText(BootServersBundle.message("textnum.results.empty"));
        JPanel form = FormBuilder.createFormBuilder()
                .addLabeledComponent(BootServersBundle.message("textnum.params"), params)
                .addLabeledComponent(BootServersBundle.message("textnum.results"), results)
                .getPanel();
        form.setBorder(JBUI.Borders.compound(JBUI.Borders.customLineBottom(JBColor.border()), JBUI.Borders.empty(PADDING)));
        JPanel codeBody = new JPanel(new BorderLayout());
        codeBody.add(form, BorderLayout.NORTH);
        codeBody.add(code, BorderLayout.CENTER);
        JComponent codeColumn = column(label(BootServersBundle.message("textnum.code")),
                ai ? new ActionLink(BootServersBundle.message("textnum.ai.make"), e -> {
                    aiMake();
                }) : null, codeBody);

        values.setFont(editorFont());
        values.setBorder(JBUI.Borders.empty(PADDING));
        values.getEmptyText().setFont(JBFont.label());
        values.getEmptyText().setText(BootServersBundle.message("textnum.values.empty"))
                .appendLine(BootServersBundle.message("textnum.values.empty.more"));
        JComponent valuesColumn = column(label(BootServersBundle.message("textnum.values")),
                ai ? new ActionLink(BootServersBundle.message("textnum.ai.values"), e -> {
                    aiValues();
                }) : null,
                ScrollPaneFactory.createScrollPane(values, true));

        OnePixelSplitter right = splitter(true, VALUES_SPLIT, "valuesSplit", valuesColumn, resultPanel());
        OnePixelSplitter center = splitter(false, CENTER_SPLIT, "centerSplit", codeColumn, right);
        OnePixelSplitter main = splitter(false, LEFT_SPLIT, "leftSplit",
                column(label(BootServersBundle.message("textnum.examples")), null, examplePanel()), center);
        JPanel root = new JPanel(new BorderLayout()) {
            @Override
            public Dimension getMinimumSize() {
                return new Dimension(0, 0);
            }
        };
        root.add(main, BorderLayout.CENTER);
        DumbAwareAction.create(e -> run()).registerCustomShortcutSet(CustomShortcutSet.fromString(RUN_SHORTCUT), root, getDisposable());
        Disposer.register(getDisposable(), this::stop);
        return root;
    }

    private JComponent examplePanel() {
        List<String> haystacks = new ArrayList<>(examples.size());
        for (TextNumExamples.Example e : examples) {
            haystacks.add((e.group() + " " + e.title() + " " + e.description() + " " + e.code()).toLowerCase(Locale.ROOT));
        }
        list.setListData(examples.toArray(new TextNumExamples.Example[0]));
        list.setCellRenderer(new ColoredListCellRenderer<>() {
            @Override
            protected void customizeCellRenderer(@NotNull JList<? extends TextNumExamples.Example> l, TextNumExamples.Example e, int index,
                                                 boolean selected, boolean focus) {
                append(e.group() + "  ", SimpleTextAttributes.GRAYED_ATTRIBUTES);
                append(ListTitle.fit(l, this, e.title(), ""));
                setToolTipText(e.title());
            }
        });
        list.getEmptyText().setText(BootServersBundle.message("textnum.examples.none"));
        list.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                useExample(list.getSelectedValue());
            }
        });
        search.getTextEditor().getEmptyText().setText(BootServersBundle.message("textnum.examples.search"));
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
        description.setText(BootServersBundle.message("textnum.examples.intro", examples.size()));
        JPanel panel = new JPanel(new BorderLayout(0, JBUI.scale(4)));
        panel.add(search, BorderLayout.NORTH);
        javax.swing.JScrollPane listScroll = ScrollPaneFactory.createScrollPane(list, true);
        listScroll.setHorizontalScrollBarPolicy(javax.swing.ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        panel.add(listScroll, BorderLayout.CENTER);
        panel.add(description, BorderLayout.SOUTH);
        panel.setBorder(JBUI.Borders.empty(PADDING));
        return panel;
    }

    /** 찾기: 그룹 · 제목 · 설명 · 코드에 띄어 쓴 단어를 모두 담은 예제만 남긴다(대소문자 무시). */
    private void filter(List<String> haystacks) {
        String[] words = search.getText().strip().toLowerCase(Locale.ROOT).split("\\s+");
        TextNumExamples.Example keep = list.getSelectedValue();
        List<TextNumExamples.Example> shown = new ArrayList<>();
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
        // 목록을 바꾸는 동안 선택이 풀렸다 다시 잡혀도 고친 코드를 예제로 덮지 않게 한다
        filtering = true;
        try {
            list.setListData(shown.toArray(new TextNumExamples.Example[0]));
            if (keep != null && shown.contains(keep)) {
                list.setSelectedValue(keep, true);
            }
        } finally {
            filtering = false;
        }
    }

    private JComponent resultPanel() {
        JBTable table = new JBTable(tableModel);
        this.table = table;
        // 칼럼은 예제마다 바뀌므로 칼럼 이름별로 사용자가 끌어 바꾼 폭을 기억한다
        table.getColumnModel().addColumnModelListener(new javax.swing.event.TableColumnModelListener() {
            @Override
            public void columnMarginChanged(javax.swing.event.ChangeEvent e) {
                javax.swing.table.TableColumn resized = table.getTableHeader().getResizingColumn();
                if (resized != null) {
                    for (int c = 0; c < table.getColumnCount(); c++) {
                        javax.swing.table.TableColumn column = table.getColumnModel().getColumn(c);
                        PropertiesComponent.getInstance().setValue(KEY + "column." + column.getHeaderValue(), column.getWidth(), 0);
                    }
                }
            }

            @Override
            public void columnAdded(javax.swing.event.TableColumnModelEvent e) {
            }

            @Override
            public void columnRemoved(javax.swing.event.TableColumnModelEvent e) {
            }

            @Override
            public void columnMoved(javax.swing.event.TableColumnModelEvent e) {
            }

            @Override
            public void columnSelectionChanged(javax.swing.event.ListSelectionEvent e) {
            }
        });
        table.setAutoResizeMode(JBTable.AUTO_RESIZE_ALL_COLUMNS);
        table.setShowGrid(false);
        table.setIntercellSpacing(new Dimension(0, 0));
        table.setStriped(true);
        table.getEmptyText().setText(BootServersBundle.message("textnum.table.empty"));
        table.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable t, Object value, boolean selected, boolean focus, int row, int column) {
                Component c = super.getTableCellRendererComponent(t, value, selected, focus, row, column);
                int model = t.convertRowIndexToModel(row);
                if (!selected) {
                    c.setForeground(model < errorRows.size() && errorRows.get(model) ? ERROR_COLOR : t.getForeground());
                }
                return c;
            }
        });
        output.setEditable(false);
        output.setFont(editorFont());
        output.setBorder(JBUI.Borders.empty(PADDING));
        output.getEmptyText().setFont(JBFont.label());
        output.getEmptyText().setText(BootServersBundle.message("textnum.output.empty"));
        JComponent outputColumn = column(label(BootServersBundle.message("textnum.output")), null, ScrollPaneFactory.createScrollPane(output, true));
        OnePixelSplitter body = splitter(true, OUTPUT_SPLIT, "outputSplit", ScrollPaneFactory.createScrollPane(table, true), outputColumn);
        jdkLabel.setForeground(UIUtil.getContextHelpForeground());
        status.setAllowAutoWrapping(true);
        jdkLabel.setAllowAutoWrapping(true);
        JPanel foot = new JPanel(new BorderLayout(0, JBUI.scale(2)));
        foot.add(status, BorderLayout.CENTER);
        foot.add(jdkLabel, BorderLayout.SOUTH);
        foot.setBorder(JBUI.Borders.compound(JBUI.Borders.customLineTop(JBColor.border()), JBUI.Borders.empty(PADDING)));
        JPanel panel = new JPanel(new BorderLayout());
        panel.add(body, BorderLayout.CENTER);
        panel.add(foot, BorderLayout.SOUTH);
        return column(label(BootServersBundle.message("textnum.result")), null, panel);
    }

    /** 영역 하나: 머리줄(왼쪽 west, 오른쪽 east) 아래 밑줄 한 줄, 그 아래 본문. 람다 작업대와 같은 모양이다. */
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

    private static java.awt.Font editorFont() {
        return EditorColorsManager.getInstance().getGlobalScheme().getFont(EditorFontType.PLAIN);
    }

    /** 자바 색을 입힌 코드 영역. 문서에 PSI 가 없어 빨간 줄(오류 검사)은 없고 문자 색만 입힌다. */
    private EditorTextField editorField() {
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
                    new LightVirtualFile("코드." + JAVA_EXTENSION, type, "")));
        });
        field.setBorder(JBUI.Borders.empty());
        field.setPlaceholder(BootServersBundle.message("textnum.code.empty"));
        field.setShowPlaceholderWhenFocused(true);
        return field;
    }

    /** 예제를 고르면 채우고 바로 돌린다. */
    private void useExample(@Nullable TextNumExamples.Example e) {
        if (filtering) {
            return;
        }
        if (e == null) {
            shownExample = null;
            return;
        }
        if (e == shownExample) {
            return;
        }
        shownExample = e;
        showExample(e);
        run();
    }

    private void showExample(TextNumExamples.Example e) {
        description.setText(e.title() + "\n" + e.description());
        fill(e.params(), e.results(), e.code(), e.values());
    }

    private void fill(String newParams, String newResults, String newCode, String newValues) {
        params.setText(newParams);
        results.setText(newResults);
        code.setText(newCode);
        values.setText(newValues);
        values.setCaretPosition(0);
    }

    /** 「AI 로 만들기」: 할 일을 말로 받아 이 PC 의 AI 가 파라미터 · 결과 변수 · 코드 · 입력 값을 함께 써서 바로 돌린다. */
    private void aiMake() {
        String want = Messages.showMultilineInputDialog(project, BootServersBundle.message("textnum.ai.want"),
                BootServersBundle.message("textnum.ai.make"), "", null, null);
        if (want == null || want.isBlank()) {
            return;
        }
        String answer = MoaAi.ask(project, BootServersBundle.message("textnum.ai.progress"), TextNumAiText.MAKE_SYSTEM,
                TextNumAiText.makeQuestion(want));
        if (answer == null) {
            // 취소했거나 엔진 오류(알림은 이미 떴다)
            return;
        }
        TextNumAiText.Made made = TextNumAiText.made(answer);
        if (made == null) {
            setStatus(BootServersBundle.message("textnum.ai.none"), true);
            return;
        }
        list.clearSelection();
        String madeParams = made.params() == null ? params.getText() : made.params().contains(NO_PARAMS) ? "" : made.params();
        fill(madeParams, made.results() == null ? results.getText() : made.results(), made.code(),
                made.values().isEmpty() ? values.getText() : made.values());
        run();
    }

    /** 「AI 로 테스트 값 추가」: 지금 코드에 넣어 볼 실무 케이스를 더 받아 입력 값 끝에 붙이고 돌린다. */
    private void aiValues() {
        if (code.getText().isBlank()) {
            setStatus(BootServersBundle.message("textnum.code.missing"), true);
            return;
        }
        String answer = MoaAi.ask(project, BootServersBundle.message("textnum.ai.progress"), TextNumAiText.VALUES_SYSTEM,
                TextNumAiText.valuesQuestion(params.getText(), results.getText(), code.getText(), values.getText()));
        if (answer == null) {
            return;
        }
        List<String> more = TextNumAiText.moreValues(answer, values.getText(), paramCount());
        if (more.isEmpty()) {
            setStatus(BootServersBundle.message("textnum.ai.values.none"), true);
            return;
        }
        String text = values.getText().stripTrailing();
        values.setText((text.isEmpty() ? "" : text + "\n") + String.join("\n", more));
        run();
    }

    /** 입력 파라미터 수. 틀리게 적었으면 1 로 보고(AI 값은 실행할 때 다시 검사된다). */
    private int paramCount() {
        try {
            return TextNumBench.params(params.getText()).size();
        } catch (IllegalArgumentException e) {
            return 1;
        }
    }

    /** 풀 스레드에서 돌리고 결과를 창에 놓는다. 돌고 있으면 끊고 끝난 뒤 새 코드로 다시 돌린다. 창을 닫으면 stop() 이 끊는다. */
    private void run() {
        if (running != null) {
            afterStop = this::run;
            stop();
            return;
        }
        LambdaBenchDialog.Jdk jdk = LambdaBenchDialog.findJdk(project);
        if (jdk == null) {
            jdkLabel.setText("");
            setStatus(BootServersBundle.message("textnum.jdk.missing", LambdaBench.MIN_FEATURE), true);
            return;
        }
        jdkLabel.setText(wrapped(jdk.label()));
        String paramsText = params.getText();
        String resultsText = results.getText();
        String codeText = code.getText();
        String valuesText = values.getText();
        try {
            // 입력 오류는 돌리기 전에 상태 줄로 알린다
            TextNumBench.values(valuesText, TextNumBench.params(paramsText).size());
            TextNumBench.results(resultsText);
            if (codeText.isBlank()) {
                throw new IllegalArgumentException(BootServersBundle.message("textnum.code.missing"));
            }
        } catch (IllegalArgumentException e) {
            setStatus(e.getMessage(), true);
            return;
        }
        LambdaBench.Run run = new LambdaBench.Run();
        running = run;
        runAction.setEnabled(false);
        stopAction.setEnabled(true);
        setStatus(BootServersBundle.message("textnum.running"), false);
        ModalityState modality = ModalityState.stateForComponent(getContentPanel());
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            TextNumBench.Output result = null;
            String failure = null;
            try {
                result = TextNumBench.run(run, jdk.java(), paramsText, resultsText, codeText, valuesText);
            } catch (IOException | RuntimeException e) {
                LOG.warn(e);
                failure = e.getMessage() == null ? e.toString() : e.getMessage();
            }
            TextNumBench.Output done = result;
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

    private void finished(LambdaBench.Run run, @Nullable TextNumBench.Output result, @Nullable String failure) {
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
            setStatus(BootServersBundle.message("textnum.start.failed", failure), true);
            return;
        }
        showResult(result);
    }

    private void showResult(TextNumBench.Output o) {
        errorRows.clear();
        tableModel.setRowCount(0);
        tableModel.setColumnIdentifiers(o.columns().toArray());
        if (table != null) {
            for (int c = 0; c < table.getColumnCount(); c++) {
                javax.swing.table.TableColumn column = table.getColumnModel().getColumn(c);
                int width = PropertiesComponent.getInstance().getInt(KEY + "column." + column.getHeaderValue(), 0);
                if (width > 0) {
                    column.setPreferredWidth(width);
                }
            }
        }
        int errors = 0;
        for (TextNumBench.Row row : o.rows()) {
            errorRows.add(row.error());
            tableModel.addRow(row.cells().toArray());
            errors += row.error() ? 1 : 0;
        }
        output.setText(o.output());
        output.setCaretPosition(0);
        LambdaBench.Result r = o.result();
        String seconds = String.format(Locale.ROOT, "%.2f", r.elapsedMs() / 1000.0);
        if (r.timedOut()) {
            setStatus(BootServersBundle.message("textnum.status.timeout", LambdaBench.TIMEOUT_MS / 1000), true);
        } else if (r.truncated()) {
            setStatus(BootServersBundle.message("textnum.status.truncated"), true);
        } else if (r.cancelled()) {
            setStatus(BootServersBundle.message("textnum.status.stopped"), true);
        } else if (!r.compiled()) {
            setStatus(BootServersBundle.message("textnum.status.compile", seconds), true);
        } else if (o.columns().isEmpty()) {
            setStatus(BootServersBundle.message("textnum.status.error", seconds), true);
        } else {
            status.setForeground(SUCCESS);
            status.setText(wrapped(BootServersBundle.message("textnum.status.ok", o.rows().size(), errors, seconds)));
        }
    }

    private void copyCode() {
        CopyPasteManager.getInstance().setContents(new StringSelection(code.getText()));
        setStatus(BootServersBundle.message("textnum.copied"), false);
    }

    /** 결과 테이블을 탭으로 나눈 텍스트로(엑셀 · 메신저에 붙여 넣기). */
    private void copyTable() {
        StringBuilder sb = new StringBuilder();
        for (int c = 0; c < tableModel.getColumnCount(); c++) {
            sb.append(c == 0 ? "" : "\t").append(tableModel.getColumnName(c));
        }
        for (int r = 0; r < tableModel.getRowCount(); r++) {
            sb.append('\n');
            for (int c = 0; c < tableModel.getColumnCount(); c++) {
                sb.append(c == 0 ? "" : "\t").append(tableModel.getValueAt(r, c));
            }
        }
        CopyPasteManager.getInstance().setContents(new StringSelection(sb.toString()));
        setStatus(BootServersBundle.message("textnum.copied.table"), false);
    }

    private void setStatus(String text, boolean error) {
        status.setForeground(error ? ERROR_COLOR : UIUtil.getContextHelpForeground());
        status.setText(wrapped(text));
    }

    /** 영역이 좁으면 줄을 바꿔 다 보이게(JBLabel 은 HTML 문자열만 접는다). */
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
