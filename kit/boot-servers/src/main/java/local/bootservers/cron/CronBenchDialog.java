package local.bootservers.cron;

import local.bootservers.BootServersBundle;
import local.bootservers.ui.ColumnShares;
import local.bootservers.ui.DialogSize;
import local.bootservers.ui.ListTitle;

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
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.text.HtmlChunk;
import com.intellij.testFramework.LightVirtualFile;
import com.intellij.ui.ColoredListCellRenderer;
import com.intellij.ui.ComboboxSpeedSearch;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.EditorTextField;
import com.intellij.ui.JBColor;
import com.intellij.ui.JBIntSpinner;
import com.intellij.ui.OnePixelSplitter;
import com.intellij.ui.ScrollPaneFactory;
import com.intellij.ui.SearchTextField;
import com.intellij.ui.SimpleTextAttributes;
import com.intellij.ui.awt.RelativePoint;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBList;
import com.intellij.ui.components.JBRadioButton;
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
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.ListSelectionModel;
import javax.swing.ScrollPaneConstants;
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
import java.time.DateTimeException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;
import java.util.function.Consumer;

/**
 * Cron 작업대. 모달이 아니라 에디터를 오가며 쓴다. 처음에는 화면의 FIRST_SIZE 비율로 열고, 바꾼 크기는 IntelliJ 가 기억한다.
 * 왼쪽: 예제(찾기 · 그룹 · 설명). 오른쪽 위: cron 식 · 형식 · 타임존 · 기준 시각 · 개수, 그 아래 설명 · 주의할 점.
 * 오른쪽 아래: 「다음 실행」 · 「다른 형식」 · 「코드」. 식을 고치면 바로 다시 계산한다(무거운 일이 없어 「실행」 단추가 없다).
 * 에디터의 @Scheduled 에서 열었으면 「에디터에 넣기」 가 그 cron 값을 지금 식으로 바꾼다.
 */
public final class CronBenchDialog extends DialogWrapper {

    private static final Logger LOG = Logger.getInstance(CronBenchDialog.class);
    private static final double FIRST_SIZE = 0.7;
    private static final String KEY = "KingGura.CronBench.";
    private static final float LEFT_SPLIT = 0.3f;
    private static final int PADDING = 6;
    private static final int COUNT_DEFAULT = 10;
    private static final int COUNT_MAX = 200;
    private static final int RECALC_MS = 150;
    private static final String START_ZONE = "Asia/Seoul";
    /** 프로퍼티로 뺀 cron(「${batch.cron}」)은 값을 몰라 계산하지 않는다. */
    private static final String PLACEHOLDER = "${";
    /** Spring 의 「실행 안 함」 cron 값(Scheduled.CRON_DISABLED). */
    private static final String DISABLED = "-";
    /** 늘 앞에 두는 타임존. 나머지는 이름순으로 그 뒤에. */
    private static final List<String> COMMON_ZONES = List.of("Asia/Seoul", "UTC", "Asia/Tokyo", "Asia/Shanghai", "Asia/Singapore",
            "Asia/Ho_Chi_Minh", "Asia/Kolkata", "Europe/London", "Europe/Berlin", "America/New_York", "America/Chicago", "America/Los_Angeles");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter MINUTE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final String[] DAYS_KO = {"월", "화", "수", "목", "금", "토", "일"};
    private static final Color ERROR = JBColor.namedColor("Label.errorForeground", new JBColor(0xC7222D, 0xFF5261));
    private static final Color WARNING = JBColor.namedColor("Label.warningForeground", new JBColor(0xA86A00, 0xE5A43A));

    private final Project project;
    private final @Nullable Editor source;
    private final @Nullable RangeMarker target;
    private final List<CronExamples.Example> examples;
    private final JBTextField cronField = new JBTextField();
    private final ComboBox<Cron.Dialect> dialectBox = new ComboBox<>(Cron.Dialect.values());
    private final ComboBox<String> zoneBox = new ComboBox<>();
    private final JBTextField fromField = new JBTextField();
    private final JBIntSpinner countBox = new JBIntSpinner(COUNT_DEFAULT, 1, COUNT_MAX);
    private final JBLabel fieldsLabel = new JBLabel();
    private final JBLabel describeLabel = new JBLabel();
    private final JBLabel messageLabel = new JBLabel();
    private final SearchTextField search = new SearchTextField(false);
    private final JBList<CronExamples.Example> list = new JBList<>() {
        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }
    };
    private final JBTextArea exampleNote = new JBTextArea();
    private final DefaultTableModel runsModel = readOnlyModel("cron.col.no", "cron.col.time", "cron.col.day", "cron.col.gap", "cron.col.utc");
    private final DefaultTableModel otherModel = readOnlyModel("cron.col.dialect", "cron.col.cron", "cron.col.note");
    private final JBTable runsTable = new JBTable(runsModel);
    private final JBTable otherTable = new JBTable(otherModel);
    private final ComboBox<CronCode.Snippet> snippetBox = new ComboBox<>();
    private final EditorTextField codeView;
    private final Switch tabs = new Switch();
    private final Timer recalcTimer;
    private final List<Cron.Converted> others = new ArrayList<>();
    private final Action copyAction = popupAction(BootServersBundle.message("cron.copy"),
            List.of("cron.pick.cron", "cron.pick.annotation", "cron.pick.code"), this::copy);
    private final Action insertAction = new AbstractAction(BootServersBundle.message("cron.insert")) {
        @Override
        public void actionPerformed(ActionEvent e) {
            insert();
        }
    };
    private @Nullable Cron current;
    private String codeExtension = "java";
    private boolean filling;

    /** 작업대를 연다. editor 는 열 때의 에디터(없으면 null), found 는 그 에디터에서 고른 글이나 찾은 @Scheduled cron(없으면 null). */
    public static void open(Project project, @Nullable Editor editor, CronCode.@Nullable Found found) {
        List<CronExamples.Example> examples;
        try {
            examples = CronExamples.load();
        } catch (IOException | IllegalArgumentException e) {
            LOG.warn(e);
            examples = List.of();
        }
        new CronBenchDialog(project, editor, found, examples).show();
    }

    private CronBenchDialog(Project project, @Nullable Editor editor, CronCode.@Nullable Found found, List<CronExamples.Example> examples) {
        super(project, null, true, IdeModalityType.MODELESS);
        this.project = project;
        this.examples = examples;
        this.source = found != null ? editor : null;
        this.target = found != null && editor != null ? marker(editor, found) : null;
        codeView = codeEditor();
        recalcTimer = new Timer(RECALC_MS, e -> recalc());
        recalcTimer.setRepeats(false);
        setTitle(BootServersBundle.message("cron.title"));
        setModal(false);
        getCancelAction().putValue(Action.NAME, BootServersBundle.message("cron.close"));
        insertAction.setEnabled(target != null);
        init();
        String zone = found != null && !found.zone().isBlank() ? found.zone() : START_ZONE;
        zoneBox.setSelectedItem(zoneItems().contains(zone) ? zone : START_ZONE);
        if (found != null) {
            fill(found.cron(), Cron.guess(found.cron(), Cron.Dialect.SPRING));
        } else if (!examples.isEmpty()) {
            // 고른 글 없이 열면 맨 앞 예제를 넣어 두어 바로 결과가 보이게 한다
            list.setSelectedIndex(0);
        }
        recalc();
    }

    private static RangeMarker marker(Editor editor, CronCode.Found found) {
        RangeMarker m = editor.getDocument().createRangeMarker(found.start(), found.end());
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
        return target != null ? new Action[]{insertAction, getCancelAction()} : new Action[]{getCancelAction()};
    }

    /** 「에디터에 넣기」 는 파란 단추로 보이되 Enter 기본 단추로 두지 않는다(cron 필드에서 Enter 로 창이 닫히지 않게). */
    @Override
    protected JButton createJButtonForAction(Action action) {
        JButton b = super.createJButtonForAction(action);
        if (action == insertAction) {
            b.putClientProperty(com.intellij.ide.ui.laf.darcula.ui.DarculaButtonUI.DEFAULT_STYLE_KEY, true);
        }
        return b;
    }

    @Override
    public @Nullable JComponent getPreferredFocusedComponent() {
        return cronField;
    }

    @Override
    protected @NotNull JComponent createCenterPanel() {
        tabs.add(BootServersBundle.message("cron.tab.runs"), runsPanel());
        tabs.add(BootServersBundle.message("cron.tab.other"), otherPanel());
        tabs.add(BootServersBundle.message("cron.tab.code"), codePanel());

        JPanel right = new JPanel(new BorderLayout());
        right.add(inputPanel(), BorderLayout.NORTH);
        right.add(column(tabs.buttons, tabs.cards), BorderLayout.CENTER);

        OnePixelSplitter main = new OnePixelSplitter(false, LEFT_SPLIT);
        main.setSplitterProportionKey(KEY + "leftSplit");
        main.setHonorComponentsMinimumSize(false);
        main.setFirstComponent(column(label(BootServersBundle.message("cron.examples")), examplePanel()));
        main.setSecondComponent(right);

        JPanel root = new JPanel(new BorderLayout()) {
            @Override
            public Dimension getMinimumSize() {
                return new Dimension(0, 0);
            }
        };
        root.add(main, BorderLayout.CENTER);
        Disposer.register(getDisposable(), () -> {
            recalcTimer.stop();
            if (target != null) {
                target.dispose();
            }
        });
        return root;
    }

    private JComponent inputPanel() {
        cronField.setFont(EditorColorsManager.getInstance().getGlobalScheme().getFont(EditorFontType.PLAIN));
        cronField.getEmptyText().setText(BootServersBundle.message("cron.input.empty"));
        cronField.getDocument().addDocumentListener(new DocumentAdapter() {
            @Override
            protected void textChanged(@NotNull DocumentEvent e) {
                if (filling) {
                    return;
                }
                Cron.Dialect guessed = Cron.guess(cronField.getText(), (Cron.Dialect) dialectBox.getSelectedItem());
                if (guessed != dialectBox.getSelectedItem()) {
                    filling = true;
                    dialectBox.setSelectedItem(guessed);
                    filling = false;
                }
                recalcTimer.restart();
            }
        });
        dialectBox.addActionListener(e -> {
            if (!filling) {
                recalc();
            }
        });
        for (String z : zoneItems()) {
            zoneBox.addItem(z);
        }
        ComboboxSpeedSearch.installOn(zoneBox);
        zoneBox.addActionListener(e -> {
            if (!filling) {
                recalc();
            }
        });
        fromField.setText(LocalDateTime.now().withNano(0).format(TIME));
        fromField.getEmptyText().setText(BootServersBundle.message("cron.from.empty"));
        fromField.getDocument().addDocumentListener(new DocumentAdapter() {
            @Override
            protected void textChanged(@NotNull DocumentEvent e) {
                recalcTimer.restart();
            }
        });
        ActionLink now = new ActionLink(BootServersBundle.message("cron.from.now"), e -> {
            fromField.setText(LocalDateTime.now().withNano(0).format(TIME));
        });
        JPanel fromRow = new JPanel(new BorderLayout(JBUI.scale(PADDING), 0));
        fromRow.add(fromField, BorderLayout.CENTER);
        fromRow.add(now, BorderLayout.EAST);
        countBox.addChangeListener(e -> recalc());
        JPanel countRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        countRow.add(countBox);

        fieldsLabel.setForeground(UIUtil.getContextHelpForeground());
        fieldsLabel.setFont(EditorColorsManager.getInstance().getGlobalScheme().getFont(EditorFontType.PLAIN));
        describeLabel.setAllowAutoWrapping(true);
        messageLabel.setAllowAutoWrapping(true);
        JPanel form = FormBuilder.createFormBuilder()
                .addLabeledComponent(BootServersBundle.message("cron.input"), cronField)
                .addComponentToRightColumn(fieldsLabel)
                .addLabeledComponent(BootServersBundle.message("cron.dialect"), dialectBox)
                .addLabeledComponent(BootServersBundle.message("cron.zone"), zoneBox)
                .addLabeledComponent(BootServersBundle.message("cron.from"), fromRow)
                .addLabeledComponent(BootServersBundle.message("cron.count"), countRow)
                .addLabeledComponent(BootServersBundle.message("cron.describe"), describeLabel)
                .addComponentToRightColumn(messageLabel)
                .getPanel();
        form.setBorder(JBUI.Borders.compound(JBUI.Borders.customLineBottom(JBColor.border()), JBUI.Borders.empty(PADDING)));
        return form;
    }

    private static List<String> zoneItems() {
        List<String> zones = new ArrayList<>(COMMON_ZONES);
        for (String z : new TreeSet<>(ZoneId.getAvailableZoneIds())) {
            if (!zones.contains(z)) {
                zones.add(z);
            }
        }
        return zones;
    }

    private JComponent examplePanel() {
        List<String> haystacks = new ArrayList<>(examples.size());
        for (CronExamples.Example e : examples) {
            haystacks.add((e.group() + " " + e.title() + " " + e.description() + " " + e.cron()).toLowerCase(Locale.ROOT));
        }
        list.setListData(examples.toArray(new CronExamples.Example[0]));
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setCellRenderer(new ColoredListCellRenderer<>() {
            @Override
            protected void customizeCellRenderer(@NotNull JList<? extends CronExamples.Example> l, CronExamples.Example e, int index,
                                                 boolean selected, boolean focus) {
                append(e.group() + "  ", SimpleTextAttributes.GRAYED_ATTRIBUTES);
                String cron = "  " + e.cron();
                append(ListTitle.fit(l, this, e.title(), cron), e.wrong() ? SimpleTextAttributes.ERROR_ATTRIBUTES : SimpleTextAttributes.REGULAR_ATTRIBUTES);
                append(cron, SimpleTextAttributes.GRAYED_ATTRIBUTES);
                setToolTipText(e.title() + "  " + e.cron());
            }
        });
        list.getEmptyText().setText(BootServersBundle.message(examples.isEmpty() ? "cron.examples.failed" : "cron.examples.none"));
        list.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                useExample(list.getSelectedValue());
            }
        });
        search.getTextEditor().getEmptyText().setText(BootServersBundle.message("cron.examples.search"));
        search.addDocumentListener(new DocumentAdapter() {
            @Override
            protected void textChanged(@NotNull DocumentEvent e) {
                filter(haystacks);
            }
        });
        exampleNote.setEditable(false);
        exampleNote.setFont(JBFont.label());
        exampleNote.setLineWrap(true);
        exampleNote.setWrapStyleWord(true);
        exampleNote.setOpaque(false);
        exampleNote.setBorder(JBUI.Borders.compound(JBUI.Borders.customLineTop(JBColor.border()), JBUI.Borders.empty(PADDING)));
        exampleNote.setText(BootServersBundle.message("cron.examples.intro", examples.size()));
        JPanel panel = new JPanel(new BorderLayout(0, JBUI.scale(4)));
        JPanel top = new JPanel(new BorderLayout());
        top.add(search, BorderLayout.CENTER);
        top.setBorder(JBUI.Borders.empty(PADDING, PADDING, 0, PADDING));
        panel.add(top, BorderLayout.NORTH);
        javax.swing.JScrollPane scroll = ScrollPaneFactory.createScrollPane(list, true);
        scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        panel.add(scroll, BorderLayout.CENTER);
        panel.add(exampleNote, BorderLayout.SOUTH);
        return panel;
    }

    /** 찾기: 그룹 · 제목 · 설명 · cron 식에 띄어 쓴 단어를 모두 담은 예제만 남긴다(대소문자 무시). */
    private void filter(List<String> haystacks) {
        String[] words = search.getText().strip().toLowerCase(Locale.ROOT).split("\\s+");
        CronExamples.Example keep = list.getSelectedValue();
        List<CronExamples.Example> shown = new ArrayList<>();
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
        list.setListData(shown.toArray(new CronExamples.Example[0]));
        if (keep != null && shown.contains(keep)) {
            list.setSelectedValue(keep, true);
        }
    }

    private void useExample(@Nullable CronExamples.Example e) {
        if (e == null) {
            return;
        }
        String note = e.title() + "\n" + (e.description().isEmpty() ? "" : e.description());
        exampleNote.setText(note.strip());
        fill(e.cron(), e.dialect());
        recalc();
    }

    private void fill(String cron, Cron.Dialect dialect) {
        filling = true;
        try {
            cronField.setText(cron);
            dialectBox.setSelectedItem(dialect);
        } finally {
            filling = false;
        }
    }

    private JComponent runsPanel() {
        runsTable.setAutoResizeMode(JBTable.AUTO_RESIZE_ALL_COLUMNS);
        runsTable.setShowGrid(false);
        runsTable.setIntercellSpacing(new Dimension(0, 0));
        runsTable.setStriped(true);
        runsTable.getEmptyText().setText(BootServersBundle.message("cron.runs.empty"));
        ColumnShares.remember(runsTable, KEY + "runsColumns", new double[]{0.06, 0.30, 0.08, 0.26, 0.30});
        return ScrollPaneFactory.createScrollPane(runsTable, true);
    }

    private JComponent otherPanel() {
        otherTable.setAutoResizeMode(JBTable.AUTO_RESIZE_ALL_COLUMNS);
        otherTable.setShowGrid(false);
        otherTable.setIntercellSpacing(new Dimension(0, 0));
        otherTable.setStriped(true);
        otherTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        otherTable.getEmptyText().setText(BootServersBundle.message("cron.other.empty"));
        ColumnShares.remember(otherTable, KEY + "otherColumns", new double[]{0.22, 0.28, 0.50});
        ActionLink copy = new ActionLink(BootServersBundle.message("cron.other.copy"), e -> {
            Cron.Converted c = pickedOther();
            if (c != null) {
                CopyPasteManager.getInstance().setContents(new StringSelection(c.text()));
            }
        });
        ActionLink use = new ActionLink(BootServersBundle.message("cron.other.use"), e -> {
            Cron.Converted c = pickedOther();
            if (c != null) {
                list.clearSelection();
                fill(c.text(), c.dialect());
                recalc();
            }
        });
        JPanel links = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(PADDING * 2), 0));
        links.add(copy);
        links.add(use);
        links.setBorder(JBUI.Borders.compound(JBUI.Borders.customLineTop(JBColor.border()), JBUI.Borders.empty(PADDING)));
        JPanel panel = new JPanel(new BorderLayout());
        panel.add(ScrollPaneFactory.createScrollPane(otherTable, true), BorderLayout.CENTER);
        panel.add(links, BorderLayout.SOUTH);
        return panel;
    }

    /** 「다른 형식」 에서 고른 줄(고른 줄이 없으면 바꿀 수 있는 첫 줄). 바꿀 수 없는 줄이면 null. */
    private Cron.@Nullable Converted pickedOther() {
        int row = otherTable.getSelectedRow();
        if (row < 0) {
            for (Cron.Converted c : others) {
                if (c.text() != null) {
                    return c;
                }
            }
            return null;
        }
        Cron.Converted c = others.get(otherTable.convertRowIndexToModel(row));
        return c.text() != null ? c : null;
    }

    private JComponent codePanel() {
        snippetBox.addActionListener(e -> showSnippet());
        JPanel pick = FormBuilder.createFormBuilder()
                .addLabeledComponent(BootServersBundle.message("cron.code.pick"), snippetBox)
                .getPanel();
        pick.setBorder(JBUI.Borders.compound(JBUI.Borders.customLineBottom(JBColor.border()), JBUI.Borders.empty(PADDING)));
        JPanel panel = new JPanel(new BorderLayout());
        panel.add(pick, BorderLayout.NORTH);
        panel.add(codeView, BorderLayout.CENTER);
        return panel;
    }

    private EditorTextField codeEditor() {
        Document document = EditorFactory.getInstance().createDocument("");
        EditorTextField field = new EditorTextField(document, project, type(codeExtension), true, false);
        field.setFontInheritedFromLAF(false);
        field.addSettingsProvider(e -> {
            e.setVerticalScrollbarVisible(true);
            e.setHorizontalScrollbarVisible(true);
            e.getSettings().setLineNumbersShown(true);
            e.getSettings().setFoldingOutlineShown(false);
            e.getSettings().setAdditionalLinesCount(0);
            e.getContentComponent().setBorder(JBUI.Borders.empty(PADDING));
            e.setBorder(JBUI.Borders.empty());
            FileType type = type(codeExtension);
            e.setHighlighter(EditorHighlighterFactory.getInstance().createEditorHighlighter(project,
                    new LightVirtualFile("cron." + codeExtension, type, "")));
        });
        field.setBorder(JBUI.Borders.empty());
        return field;
    }

    private static FileType type(String extension) {
        return FileTypeManager.getInstance().getFileTypeByExtension(extension);
    }

    private void showSnippet() {
        CronCode.Snippet s = (CronCode.Snippet) snippetBox.getSelectedItem();
        if (s == null) {
            codeView.setText("");
            return;
        }
        if (!s.language().equals(codeExtension)) {
            codeExtension = s.language();
            codeView.setNewDocumentAndFileType(type(codeExtension), EditorFactory.getInstance().createDocument(s.code()));
        } else {
            codeView.setText(s.code());
        }
    }

    /** 지금 입력으로 다시 계산해 설명 · 주의할 점 · 다음 실행 · 다른 형식 · 코드를 채운다. */
    private void recalc() {
        recalcTimer.stop();
        Cron.Dialect dialect = (Cron.Dialect) dialectBox.getSelectedItem();
        if (dialect == null) {
            return;
        }
        fieldsLabel.setText(String.join("  ", Cron.fieldNames(dialect)));
        runsModel.setRowCount(0);
        otherModel.setRowCount(0);
        others.clear();
        String text = cronField.getText();
        if (text.strip().startsWith(PLACEHOLDER) || text.strip().equals(DISABLED)) {
            current = null;
            describeLabel.setText("");
            showMessage(BootServersBundle.message(text.strip().equals(DISABLED) ? "cron.disabled" : "cron.placeholder"), WARNING);
            fillSnippets(null);
            return;
        }
        Cron cron;
        try {
            cron = Cron.parse(text, dialect);
        } catch (Cron.CronException e) {
            current = null;
            describeLabel.setText("");
            String where = e.field >= 0 ? BootServersBundle.message("cron.error.field", e.field + 1, Cron.fieldNames(dialect)[e.field]) + " " : "";
            showMessage(where + e.getMessage(), ERROR);
            fillSnippets(null);
            return;
        }
        current = cron;
        describeLabel.setText(wrapped(cron.describe()));
        List<String> warnings = cron.warnings();
        showMessage(String.join("\n", warnings), WARNING);

        ZoneId zone = selectedZone();
        ZonedDateTime from = parseFrom(zone);
        if (from == null) {
            showMessage(BootServersBundle.message("cron.from.bad") + (warnings.isEmpty() ? "" : "\n" + String.join("\n", warnings)), ERROR);
        } else {
            List<ZonedDateTime> runs = cron.next(from, countBox.getNumber());
            ZonedDateTime previous = from;
            for (int i = 0; i < runs.size(); i++) {
                ZonedDateTime t = runs.get(i);
                runsModel.addRow(new Object[]{i + 1, t.format(TIME), DAYS_KO[t.getDayOfWeek().getValue() - 1],
                        gap(previous, t, i == 0), t.withZoneSameInstant(ZoneOffset.UTC).format(TIME)});
                previous = t;
            }
            runsTable.getEmptyText().setText(BootServersBundle.message(runs.isEmpty() ? "cron.runs.never" : "cron.runs.empty"));
        }
        for (Cron.Dialect d : Cron.Dialect.values()) {
            if (d == dialect) {
                continue;
            }
            Cron.Converted c = cron.convert(d);
            others.add(c);
            otherModel.addRow(new Object[]{d.label, c.text() != null ? c.text() : BootServersBundle.message("cron.other.cannot"), c.note()});
        }
        fillSnippets(cron);
    }

    private void fillSnippets(@Nullable Cron cron) {
        String spring = null;
        String crontab = null;
        String quartz = null;
        if (cron != null) {
            spring = cron.convert(Cron.Dialect.SPRING).text();
            crontab = cron.convert(Cron.Dialect.CRONTAB).text();
            quartz = cron.convert(Cron.Dialect.QUARTZ).text();
        }
        int keep = Math.max(0, snippetBox.getSelectedIndex());
        snippetBox.removeAllItems();
        if (cron == null) {
            codeView.setText("");
            return;
        }
        for (CronCode.Snippet s : CronCode.snippets(spring, crontab, quartz, String.valueOf(zoneBox.getSelectedItem()))) {
            snippetBox.addItem(s);
        }
        snippetBox.setSelectedIndex(Math.min(keep, snippetBox.getItemCount() - 1));
        showSnippet();
    }

    private ZoneId selectedZone() {
        Object z = zoneBox.getSelectedItem();
        try {
            return ZoneId.of(z == null ? START_ZONE : z.toString());
        } catch (DateTimeException e) {
            return ZoneId.of(START_ZONE);
        }
    }

    /** 기준 시각 필드(yyyy-MM-dd HH:mm:ss · yyyy-MM-dd HH:mm · yyyy-MM-dd, 비우면 지금). 못 읽으면 null. */
    private @Nullable ZonedDateTime parseFrom(ZoneId zone) {
        String t = fromField.getText().strip();
        if (t.isEmpty()) {
            return ZonedDateTime.now(zone).withNano(0);
        }
        try {
            return LocalDateTime.parse(t, TIME).atZone(zone);
        } catch (DateTimeParseException ignored) {
            // 아래 짧은 모양으로 다시 읽는다
        }
        try {
            return LocalDateTime.parse(t, MINUTE).atZone(zone);
        } catch (DateTimeParseException ignored) {
            // 날짜만 적었을 수 있다
        }
        try {
            return LocalDate.parse(t).atStartOfDay(zone);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /** 앞 실행(첫 줄은 기준 시각)부터의 간격: 「1일 2시간 30분」. */
    private static String gap(ZonedDateTime before, ZonedDateTime after, boolean first) {
        Duration d = Duration.between(before, after);
        StringBuilder b = new StringBuilder();
        if (d.toDaysPart() > 0) {
            b.append(d.toDaysPart()).append("일 ");
        }
        if (d.toHoursPart() > 0) {
            b.append(d.toHoursPart()).append("시간 ");
        }
        if (d.toMinutesPart() > 0) {
            b.append(d.toMinutesPart()).append("분 ");
        }
        if (d.toSecondsPart() > 0 || b.isEmpty()) {
            b.append(d.toSecondsPart()).append("초 ");
        }
        return (first ? BootServersBundle.message("cron.gap.first") + " " : "") + b.toString().strip();
    }

    private void showMessage(String text, Color color) {
        messageLabel.setForeground(color);
        messageLabel.setText(text.isEmpty() ? "" : wrapped(text));
        messageLabel.setVisible(!text.isEmpty());
    }

    private void copy(String key) {
        String text = switch (key) {
            case "cron.pick.cron" -> cronField.getText().strip();
            case "cron.pick.annotation" -> {
                Cron.Converted c = current != null ? current.convert(Cron.Dialect.SPRING) : null;
                yield c != null && c.text() != null
                        ? "@Scheduled(cron = \"" + c.text() + "\", zone = \"" + zoneBox.getSelectedItem() + "\")" : null;
            }
            default -> codeView.getText();
        };
        if (text == null || text.isEmpty()) {
            showMessage(BootServersBundle.message("cron.copy.none"), ERROR);
            return;
        }
        CopyPasteManager.getInstance().setContents(new StringSelection(text));
    }

    /** 열 때 찾은 @Scheduled(또는 프로퍼티 줄)의 cron 값을 지금 식(Spring 형식)으로 바꾼다. */
    private void insert() {
        if (target == null || source == null || source.isDisposed() || !target.isValid()) {
            showMessage(BootServersBundle.message("cron.insert.gone"), ERROR);
            return;
        }
        Document document = target.getDocument();
        if (!document.isWritable()) {
            showMessage(BootServersBundle.message("cron.insert.readonly"), ERROR);
            return;
        }
        Cron.Converted spring = current != null ? current.convert(Cron.Dialect.SPRING) : null;
        if (spring == null || spring.text() == null) {
            showMessage(BootServersBundle.message("cron.insert.bad"), ERROR);
            return;
        }
        WriteCommandAction.runWriteCommandAction(project, BootServersBundle.message("cron.insert"), null,
                () -> document.replaceString(target.getStartOffset(), target.getEndOffset(), spring.text()));
        showMessage(BootServersBundle.message("cron.inserted", spring.text()), UIUtil.getContextHelpForeground());
    }

    private static DefaultTableModel readOnlyModel(String... keys) {
        Object[] names = new Object[keys.length];
        for (int i = 0; i < keys.length; i++) {
            names[i] = BootServersBundle.message(keys[i]);
        }
        return new DefaultTableModel(names, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
    }

    /** 영역 하나: 머리줄 아래 밑줄 한 줄, 그 아래 본문(람다 작업대와 같은 모양). */
    private static JComponent column(JComponent head, JComponent body) {
        JPanel top = new JPanel(new BorderLayout());
        top.add(head, BorderLayout.WEST);
        top.setBorder(JBUI.Borders.compound(JBUI.Borders.customLineBottom(JBColor.border()), JBUI.Borders.empty(PADDING / 2, PADDING)));
        JPanel panel = new JPanel(new BorderLayout());
        panel.add(top, BorderLayout.NORTH);
        panel.add(body, BorderLayout.CENTER);
        return panel;
    }

    private static JBLabel label(String text) {
        JBLabel label = new JBLabel(text);
        label.setForeground(UIUtil.getContextHelpForeground());
        return label;
    }

    /** 영역이 좁으면 줄을 바꿔 다 보이게(JBLabel 은 HTML 글만 접는다). 줄바꿈은 줄로 둔다. */
    private static String wrapped(String text) {
        List<HtmlChunk> lines = new ArrayList<>();
        for (String line : text.split("\n")) {
            if (!lines.isEmpty()) {
                lines.add(HtmlChunk.br());
            }
            lines.add(HtmlChunk.text(line));
        }
        return HtmlChunk.html().children(lines).toString();
    }

    private static Action popupAction(String name, List<String> keys, Consumer<String> picked) {
        return new AbstractAction(name) {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (e.getSource() instanceof JComponent b) {
                    JBPopupFactory.getInstance().createPopupChooserBuilder(keys)
                            .setRenderer(new ColoredListCellRenderer<String>() {
                                @Override
                                protected void customizeCellRenderer(@NotNull JList<? extends String> l, String key, int index, boolean selected,
                                                                     boolean focus) {
                                    append(BootServersBundle.message(key));
                                }
                            })
                            .setItemChosenCallback(picked::accept)
                            .createPopup()
                            .show(new RelativePoint(b, new Point(0, b.getHeight())));
                }
            }
        };
    }

    /** 탭 대신 머리줄 라디오로 고르는 판 묶음(람다 작업대와 같은 모양 · 높이). */
    private static final class Switch {
        final List<JBRadioButton> radios = new ArrayList<>();
        final JPanel buttons = new JPanel(new GridBagLayout());
        final JPanel cards = new JPanel(new CardLayout());
        private final ButtonGroup group = new ButtonGroup();

        void add(String name, JComponent body) {
            int index = radios.size();
            JBRadioButton b = new JBRadioButton(name, index == 0);
            b.addActionListener(e -> ((CardLayout) cards.getLayout()).show(cards, String.valueOf(index)));
            group.add(b);
            radios.add(b);
            cards.add(body, String.valueOf(index));
            GridBagConstraints c = new GridBagConstraints();
            c.insets = JBUI.insetsLeft(index == 0 ? 0 : PADDING * 2);
            buttons.add(b, c);
        }
    }
}
