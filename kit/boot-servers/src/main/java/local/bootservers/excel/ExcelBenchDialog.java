package local.bootservers.excel;

import local.bootservers.BootServersBundle;
import local.bootservers.excel.ExcelSpec.Col;
import local.bootservers.excel.ExcelSpec.ColType;
import local.bootservers.excel.ExcelSpec.Format;
import local.bootservers.excel.ExcelSpec.Mode;
import local.bootservers.excel.ExcelSpec.Output;
import local.bootservers.excel.ExcelSpec.Poi;
import local.bootservers.excel.ExcelSpec.Result;
import local.bootservers.excel.ExcelSpec.Style;
import local.bootservers.excel.ExcelSpec.Width;
import local.bootservers.ui.ColumnShares;
import local.bootservers.ui.DialogSize;
import local.bootservers.ui.ListTitle;
import local.bootservers.web.JsBenchDialog;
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
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.util.text.HtmlChunk;
import com.intellij.testFramework.LightVirtualFile;
import com.intellij.ui.ColoredListCellRenderer;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.EditorTextField;
import com.intellij.ui.JBColor;
import com.intellij.ui.JBSplitter;
import com.intellij.ui.OnePixelSplitter;
import com.intellij.ui.ScrollPaneFactory;
import com.intellij.ui.SearchTextField;
import com.intellij.ui.SimpleTextAttributes;
import com.intellij.ui.TitledSeparator;
import com.intellij.ui.ToolbarDecorator;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBList;
import com.intellij.ui.components.JBRadioButton;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextArea;
import com.intellij.ui.components.JBTextField;
import com.intellij.ui.JBIntSpinner;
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
import javax.swing.DefaultCellEditor;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.ListSelectionModel;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import javax.swing.table.AbstractTableModel;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 엑셀 작업대: 왼쪽 「예제」 · 「만들기」, 오른쪽 만든 코드. 예제를 고르거나 옵션을 바꾸면 바로 오른쪽 코드가 바뀐다.
 * 코드는 Apache POI 5 기준이고 실행하지 않는다(POI 는 사용자 프로젝트의 의존성).
 */
public final class ExcelBenchDialog extends DialogWrapper {

    private static final Logger LOG = Logger.getInstance(ExcelBenchDialog.class);
    private static final double FIRST_SIZE = 0.75;
    private static final String KEY = "KingGura.ExcelBench.";
    private static final String JAVAX_KEY = KEY + "javax";
    private static final String POI_KEY = KEY + "poi";
    private static final float LEFT_SPLIT = 0.42f;
    private static final float SHEET_SPLIT = 0.25f;
    private static final int PADDING = 6;
    private static final int REGEN_DEBOUNCE_MS = 250;
    private static final int DTO_ROWS = 14;
    private static final int MAX_WINDOW = 100_000;
    private static final int MAX_HEADER_ROW = 1_000;
    private static final int MAX_LIMIT = 1_000_000;
    private static final int MAX_FILE_MB = 1_024;
    private static final String JAKARTA = "jakarta.servlet";
    private static final String JAVAX = "javax.servlet";
    private static final String NO_SPLIT = "";
    private static final String JS_FILE = ".js";
    private static final Color ERROR = JBColor.namedColor("Label.errorForeground", new JBColor(0xC7222D, 0xFF5261));

    private final Project project;
    private final @Nullable RangeMarker target;
    private final List<ExcelExamples.Example> examples;
    private final SearchTextField search = new SearchTextField(false);
    private final JBList<ExcelExamples.Example> list = new JBList<>() {
        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }
    };
    private final JBTextArea description = new JBTextArea();
    private final EditorTextField javaView;
    private final EditorTextField jsView;
    private final JPanel views = new JPanel(new CardLayout());
    private final ComboBox<String> filePick = new ComboBox<>();
    private final JBCheckBox javaxBox = new JBCheckBox(BootServersBundle.message("excel.javax"));
    private final JBLabel status = new JBLabel();
    private List<ExcelGen.GenFile> files = List.of();
    private boolean jsShown;

    // 만들기
    private final JBRadioButton downloadMode = new JBRadioButton(BootServersBundle.message("excel.mode.download"), true);
    private final JBRadioButton uploadMode = new JBRadioButton(BootServersBundle.message("excel.mode.upload"));
    private final JBRadioButton bothMode = new JBRadioButton(BootServersBundle.message("excel.mode.both"));
    private final DefaultListModel<SheetRow> sheets = new DefaultListModel<>();
    private final JBList<SheetRow> sheetList = new JBList<>(sheets);
    private final JBTextField sheetName = new JBTextField();
    private final JBTextField dtoName = new JBTextField();
    private final ColsModel downModel = new ColsModel(ColsModel.DOWNLOAD);
    private final ColsModel upModel = new ColsModel(ColsModel.UPLOAD);
    private final ColsModel bothModel = new ColsModel(ColsModel.BOTH);
    private final JBTable downTable = new JBTable(downModel);
    private final JBTable upTable = new JBTable(upModel);
    private final JBTable bothTable = new JBTable(bothModel);
    private final JPanel colsCards = new JPanel(new CardLayout());
    private final ComboBox<Format> format = new ComboBox<>(Format.values());
    private final ComboBox<Output> output = new ComboBox<>(Output.values());
    private final JBTextField fileName = new JBTextField(BootServersBundle.message("excel.default.file"));
    private final JBIntSpinner window = new JBIntSpinner(100, 1, MAX_WINDOW);
    private final JBCheckBox headerStyle = new JBCheckBox(BootServersBundle.message("excel.opt.headerStyle"), true);
    private final JBCheckBox freeze = new JBCheckBox(BootServersBundle.message("excel.opt.freeze"), true);
    private final JBCheckBox filter = new JBCheckBox(BootServersBundle.message("excel.opt.filter"), true);
    private final JBCheckBox sumRow = new JBCheckBox(BootServersBundle.message("excel.opt.sum"));
    private final JBCheckBox overflow = new JBCheckBox(BootServersBundle.message("excel.opt.overflow"));
    private final JBCheckBox listBox = new JBCheckBox(BootServersBundle.message("excel.opt.list"), true);
    private final JBCheckBox templateBox = new JBCheckBox(BootServersBundle.message("excel.opt.template"));
    private final ComboBox<Width> width = new ComboBox<>(Width.values());
    private final ComboBox<String> splitField = new ComboBox<>();
    private final JBIntSpinner headerRow = new JBIntSpinner(1, 1, MAX_HEADER_ROW);
    private final JBCheckBox headerCheck = new JBCheckBox(BootServersBundle.message("excel.opt.headerCheck"), true);
    private final JBCheckBox skipBlank = new JBCheckBox(BootServersBundle.message("excel.opt.skipBlank"), true);
    private final JBIntSpinner maxRows = new JBIntSpinner(5_000, 0, MAX_LIMIT);
    private final JBIntSpinner maxErrors = new JBIntSpinner(1_000, 0, MAX_LIMIT);
    private final JBIntSpinner maxFileMb = new JBIntSpinner(10, 0, MAX_FILE_MB);
    private final ComboBox<Result> result = new ComboBox<>(Result.values());
    private final JBCheckBox crossBox = new JBCheckBox(BootServersBundle.message("excel.opt.cross"));
    private final JBCheckBox nextBox = new JBCheckBox(BootServersBundle.message("excel.opt.nextSheets"));
    private final JBCheckBox streamBox = new JBCheckBox(BootServersBundle.message("excel.opt.streaming"));
    private final ComboBox<Poi> poi = new ComboBox<>(Poi.values());
    private final ComboBox<Style> style = new ComboBox<>(Style.values());
    private final JBCheckBox serviceBox = new JBCheckBox(BootServersBundle.message("excel.opt.service"));
    private final JBCheckBox frontBox = new JBCheckBox(BootServersBundle.message("excel.opt.front"));
    private final JBCheckBox controller = new JBCheckBox(BootServersBundle.message("excel.opt.controller"), true);
    private final JBCheckBox dto = new JBCheckBox(BootServersBundle.message("excel.opt.dto"));
    private final JBTextField basePath = new JBTextField();
    private JComponent downOptions;
    private JComponent upOptions;
    private final Timer regen;
    private final Switch left = new Switch();
    private boolean filling;

    /** 작업대를 연다. editor 는 열 때의 에디터(없으면 null) — 「에디터에 넣기」 가 그 커서 · 선택 자리에 넣는다. */
    public static void open(Project project, @Nullable Editor editor) {
        List<ExcelExamples.Example> examples;
        try {
            examples = ExcelExamples.load();
        } catch (IOException | IllegalArgumentException e) {
            LOG.warn(e);
            examples = List.of();
        }
        new ExcelBenchDialog(project, editor, examples).show();
    }

    private ExcelBenchDialog(Project project, @Nullable Editor editor, List<ExcelExamples.Example> examples) {
        super(project, null, true, IdeModalityType.MODELESS);
        this.project = project;
        this.examples = examples;
        this.target = editor == null ? null : marker(editor);
        javaView = view("java");
        jsView = view("js");
        regen = new Timer(REGEN_DEBOUNCE_MS, e -> generate());
        regen.setRepeats(false);
        javaxBox.setSelected(PropertiesComponent.getInstance().getBoolean(JAVAX_KEY, false));
        String savedPoi = PropertiesComponent.getInstance().getValue(POI_KEY, Poi.V5.name());
        for (Poi p : Poi.values()) {
            if (p.name().equals(savedPoi)) {
                poi.setSelectedItem(p);
            }
        }
        poi.addActionListener(e -> PropertiesComponent.getInstance().setValue(POI_KEY, poi.getItem().name(), Poi.V5.name()));
        setTitle(BootServersBundle.message("excel.title"));
        setModal(false);
        getCancelAction().putValue(Action.NAME, BootServersBundle.message("excel.close"));
        insertAction.setEnabled(target != null);
        init();
        defaultSheet();
        if (examples.isEmpty()) {
            setStatus(BootServersBundle.message("excel.examples.failed"), true);
        } else {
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

    private final Action copyAction = new AbstractAction(BootServersBundle.message("excel.copy")) {
        @Override
        public void actionPerformed(ActionEvent e) {
            String text = shownText();
            if (text.isEmpty()) {
                return;
            }
            CopyPasteManager.getInstance().setContents(new StringSelection(text));
            setStatus(BootServersBundle.message("excel.copied", String.valueOf(filePick.getSelectedItem())), false);
        }
    };

    private final Action copyAllAction = new AbstractAction(BootServersBundle.message("excel.copyAll")) {
        @Override
        public void actionPerformed(ActionEvent e) {
            if (files.isEmpty()) {
                return;
            }
            StringBuilder b = new StringBuilder();
            for (ExcelGen.GenFile f : files) {
                b.append(b.isEmpty() ? "" : "\n").append("// ").append(f.name()).append('\n').append(servlet(f.text()));
            }
            CopyPasteManager.getInstance().setContents(new StringSelection(b.toString()));
            setStatus(BootServersBundle.message("excel.copiedAll", files.size()), false);
        }
    };

    private final Action insertAction = new AbstractAction(BootServersBundle.message("excel.insert")) {
        @Override
        public void actionPerformed(ActionEvent e) {
            insert();
        }
    };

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
        return new Action[]{copyAction, copyAllAction};
    }

    @Override
    protected Action @NotNull [] createActions() {
        return new Action[]{insertAction, getCancelAction()};
    }

    @Override
    protected JButton createJButtonForAction(Action action) {
        JButton b = super.createJButtonForAction(action);
        if (action == copyAction) {
            b.putClientProperty(com.intellij.ide.ui.laf.darcula.ui.DarculaButtonUI.DEFAULT_STYLE_KEY, true);
        }
        return b;
    }

    @Override
    public @Nullable JComponent getPreferredFocusedComponent() {
        return search;
    }

    @Override
    protected @NotNull JComponent createCenterPanel() {
        left.add(BootServersBundle.message("excel.tab.examples"), examplePanel());
        left.add(BootServersBundle.message("excel.tab.make"), makePanel());
        left.onShow = index -> {
            if (index == 0) {
                ExcelExamples.Example e = list.getSelectedValue();
                if (e != null) {
                    showExample(e);
                }
            } else {
                generate();
            }
        };

        views.add(javaView, "java");
        views.add(jsView, "js");
        filePick.addActionListener(e -> showFile());
        javaxBox.addActionListener(e -> {
            PropertiesComponent.getInstance().setValue(JAVAX_KEY, javaxBox.isSelected(), false);
            showFile();
        });
        JPanel headRight = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.insets = JBUI.insetsLeft(PADDING * 2);
        headRight.add(javaxBox, c);
        JPanel head = new JPanel(new BorderLayout(JBUI.scale(PADDING), 0));
        head.add(label(BootServersBundle.message("excel.file")), BorderLayout.WEST);
        head.add(filePick, BorderLayout.CENTER);
        head.add(headRight, BorderLayout.EAST);
        head.setBorder(JBUI.Borders.compound(JBUI.Borders.customLineBottom(JBColor.border()), JBUI.Borders.empty(PADDING / 2, PADDING)));
        status.setAllowAutoWrapping(true);
        JPanel foot = new JPanel(new BorderLayout());
        foot.add(status, BorderLayout.CENTER);
        foot.setBorder(JBUI.Borders.compound(JBUI.Borders.customLineTop(JBColor.border()), JBUI.Borders.empty(PADDING)));
        JPanel right = new JPanel(new BorderLayout());
        right.add(head, BorderLayout.NORTH);
        right.add(views, BorderLayout.CENTER);
        right.add(foot, BorderLayout.SOUTH);

        JPanel leftPanel = new JPanel(new BorderLayout());
        JPanel leftHead = new JPanel(new BorderLayout());
        leftHead.add(left.buttons, BorderLayout.WEST);
        leftHead.setBorder(JBUI.Borders.compound(JBUI.Borders.customLineBottom(JBColor.border()), JBUI.Borders.empty(PADDING / 2, PADDING)));
        leftPanel.add(leftHead, BorderLayout.NORTH);
        leftPanel.add(left.cards, BorderLayout.CENTER);

        OnePixelSplitter main = new OnePixelSplitter(false, LEFT_SPLIT);
        main.setSplitterProportionKey(KEY + "leftSplit");
        main.setHonorComponentsMinimumSize(false);
        main.setFirstComponent(leftPanel);
        main.setSecondComponent(right);
        JPanel root = new JPanel(new BorderLayout()) {
            @Override
            public Dimension getMinimumSize() {
                return new Dimension(0, 0);
            }
        };
        root.add(main, BorderLayout.CENTER);
        com.intellij.openapi.util.Disposer.register(getDisposable(), () -> {
            regen.stop();
            if (target != null) {
                target.dispose();
            }
        });
        return root;
    }

    // ---------------------------------------------------------------- 예제

    private JComponent examplePanel() {
        List<String> haystacks = new ArrayList<>(examples.size());
        for (ExcelExamples.Example e : examples) {
            haystacks.add((e.group() + " " + e.title() + " " + e.description() + " " + e.code()).toLowerCase(Locale.ROOT));
        }
        list.setListData(examples.toArray(new ExcelExamples.Example[0]));
        list.getSelectionModel().setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setCellRenderer(new ColoredListCellRenderer<>() {
            @Override
            protected void customizeCellRenderer(@NotNull JList<? extends ExcelExamples.Example> l, ExcelExamples.Example e, int index,
                                                 boolean selected, boolean focus) {
                append(e.group() + "  ", SimpleTextAttributes.GRAYED_ATTRIBUTES);
                append(ListTitle.fit(l, this, e.title(), ""));
                setToolTipText(e.title());
            }
        });
        list.getEmptyText().setText(BootServersBundle.message("excel.examples.none"));
        list.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && list.getSelectedValue() != null) {
                showExample(list.getSelectedValue());
            }
        });
        search.getTextEditor().getEmptyText().setText(BootServersBundle.message("excel.examples.search"));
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
        JPanel panel = new JPanel(new BorderLayout(0, JBUI.scale(4)));
        panel.add(search, BorderLayout.NORTH);
        javax.swing.JScrollPane listScroll = ScrollPaneFactory.createScrollPane(list, true);
        listScroll.setHorizontalScrollBarPolicy(javax.swing.ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        panel.add(listScroll, BorderLayout.CENTER);
        panel.add(description, BorderLayout.SOUTH);
        panel.setBorder(JBUI.Borders.empty(PADDING));
        return panel;
    }

    private void filter(List<String> haystacks) {
        String[] words = search.getText().toLowerCase(Locale.ROOT).strip().split("\\s+");
        List<ExcelExamples.Example> shown = new ArrayList<>();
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
        ExcelExamples.Example selected = list.getSelectedValue();
        list.setListData(shown.toArray(new ExcelExamples.Example[0]));
        if (selected != null && shown.contains(selected)) {
            list.setSelectedValue(selected, true);
        }
    }

    private void showExample(ExcelExamples.Example e) {
        description.setText(e.title() + "\n" + e.description());
        List<ExcelGen.GenFile> out = new ArrayList<>();
        out.add(new ExcelGen.GenFile(BootServersBundle.message(e.js() ? "excel.file.js" : "excel.file.code"), e.code()));
        if (!e.prep().isEmpty()) {
            out.add(new ExcelGen.GenFile(BootServersBundle.message("excel.file.prep"), e.prep()));
        }
        showFiles(out, e.js());
        setStatus(BootServersBundle.message("excel.example.status", e.group()), false);
    }

    // ---------------------------------------------------------------- 만들기

    /** 시트 하나(화면에서 고치는 값). */
    private static final class SheetRow {
        String name;
        String dto;
        final List<ColRow> cols = new ArrayList<>();

        SheetRow(String name, String dto) {
            this.name = name;
            this.dto = dto;
        }

        @Override
        public String toString() {
            return name + "  (" + dto + ")";
        }
    }

    /** 컬럼 하나(화면에서 고치는 값). */
    private static final class ColRow {
        String field;
        String header;
        ColType type;
        String group = "";
        boolean required;
        int maxBytes;
        boolean code;
        boolean unique;
        boolean merge;

        ColRow(String field, String header, ColType type) {
            this.field = field;
            this.header = header;
            this.type = type;
        }

        Col toCol() {
            return new Col(field.strip(), header, type, group, required, maxBytes, code, unique, merge);
        }
    }

    /** 컬럼 테이블. 다운로드 · 업로드 테이블이 따로 있고 그 모드에서 쓰는 컬럼만 보인다(같은 컬럼 목록을 고친다). */
    private final class ColsModel extends AbstractTableModel {
        private static final int FIELD = 0;
        private static final int HEADER = 1;
        private static final int TYPE = 2;
        private static final int GROUP = 3;
        private static final int MERGE = 4;
        private static final int REQUIRED = 5;
        private static final int BYTES = 6;
        private static final int CODE = 7;
        private static final int UNIQUE = 8;
        private static final String[] KEYS = {"excel.col.field", "excel.col.header", "excel.col.type", "excel.col.group", "excel.col.merge",
                "excel.col.required", "excel.col.bytes", "excel.col.code", "excel.col.unique"};
        static final int[] DOWNLOAD = {FIELD, HEADER, TYPE, GROUP, MERGE};
        static final int[] UPLOAD = {FIELD, HEADER, TYPE, REQUIRED, BYTES, CODE, UNIQUE};
        static final int[] BOTH = {FIELD, HEADER, TYPE, GROUP, MERGE, REQUIRED, BYTES, CODE, UNIQUE};
        List<ColRow> rows = new ArrayList<>();
        final int[] shown;

        ColsModel(int[] shown) {
            this.shown = shown;
        }

        void setRows(List<ColRow> rows) {
            this.rows = rows;
            fireTableDataChanged();
        }

        int kind(int column) {
            return shown[column];
        }

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return shown.length;
        }

        @Override
        public String getColumnName(int column) {
            return BootServersBundle.message(KEYS[shown[column]]);
        }

        @Override
        public Class<?> getColumnClass(int column) {
            return switch (shown[column]) {
                case MERGE, REQUIRED, CODE, UNIQUE -> Boolean.class;
                case BYTES -> Integer.class;
                case TYPE -> ColType.class;
                default -> String.class;
            };
        }

        @Override
        public boolean isCellEditable(int row, int column) {
            return true;
        }

        @Override
        public Object getValueAt(int row, int column) {
            ColRow r = rows.get(row);
            return switch (shown[column]) {
                case FIELD -> r.field;
                case HEADER -> r.header;
                case TYPE -> r.type;
                case GROUP -> r.group;
                case MERGE -> r.merge;
                case REQUIRED -> r.required;
                case BYTES -> r.maxBytes;
                case CODE -> r.code;
                default -> r.unique;
            };
        }

        @Override
        public void setValueAt(Object value, int row, int column) {
            ColRow r = rows.get(row);
            switch (shown[column]) {
                case FIELD -> r.field = String.valueOf(value).strip();
                case HEADER -> r.header = String.valueOf(value);
                case TYPE -> r.type = (ColType) value;
                case GROUP -> r.group = String.valueOf(value);
                case MERGE -> r.merge = Boolean.TRUE.equals(value);
                case REQUIRED -> r.required = Boolean.TRUE.equals(value);
                case BYTES -> r.maxBytes = value instanceof Integer i ? Math.max(0, i) : 0;
                case CODE -> r.code = Boolean.TRUE.equals(value);
                default -> r.unique = Boolean.TRUE.equals(value);
            }
            fireTableCellUpdated(row, column);
            if (shown[column] == FIELD) {
                refreshSplitFields();
            } else {
                changed();
            }
        }
    }

    private Mode mode() {
        return bothMode.isSelected() ? Mode.BOTH : uploadMode.isSelected() ? Mode.UPLOAD : Mode.DOWNLOAD;
    }

    private ColsModel model() {
        return (ColsModel) table().getModel();
    }

    private JBTable table() {
        return switch (mode()) {
            case DOWNLOAD -> downTable;
            case UPLOAD -> upTable;
            case BOTH -> bothTable;
        };
    }

    private JPanel colsPanel(JBTable table, ColsModel model, String widthKey) {
        table.setShowGrid(false);
        table.getTableHeader().setReorderingAllowed(false);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        for (int i = 0; i < model.getColumnCount(); i++) {
            if (model.kind(i) == ColsModel.TYPE) {
                table.getColumnModel().getColumn(i).setCellEditor(new DefaultCellEditor(new ComboBox<>(ColType.values())));
            }
        }
        ColumnShares.remember(table, KEY + widthKey);
        return ToolbarDecorator.createDecorator(table)
                .setAddAction(b -> addCol())
                .setRemoveAction(b -> removeCol())
                .setMoveUpAction(b -> moveCol(-1))
                .setMoveDownAction(b -> moveCol(1))
                .createPanel();
    }

    private void stopEditing() {
        for (JBTable t : List.of(downTable, upTable, bothTable)) {
            if (t.isEditing()) {
                t.getCellEditor().stopCellEditing();
            }
        }
    }

    private void defaultSheet() {
        SheetRow s = new SheetRow(BootServersBundle.message("excel.default.sheet"), "Part");
        s.cols.add(new ColRow("partNo", "부품번호", ColType.STRING));
        s.cols.add(new ColRow("partNm", "부품명", ColType.STRING));
        s.cols.add(new ColRow("carType", "차종", ColType.STRING));
        s.cols.add(new ColRow("qty", "수량", ColType.INT));
        s.cols.add(new ColRow("unitPrice", "단가", ColType.MONEY));
        s.cols.add(new ColRow("dueDate", "납기일", ColType.DATE));
        s.cols.add(new ColRow("useYn", "사용여부", ColType.YN));
        s.cols.get(0).required = true;
        s.cols.get(0).maxBytes = 20;
        s.cols.get(0).unique = true;
        s.cols.get(1).required = true;
        s.cols.get(1).maxBytes = 200;
        sheets.addElement(s);
        sheetList.setSelectedIndex(0);
    }

    private JComponent makePanel() {
        ButtonGroup modes = new ButtonGroup();
        modes.add(downloadMode);
        modes.add(uploadMode);
        modes.add(bothMode);
        downloadMode.addActionListener(e -> modeChanged());
        uploadMode.addActionListener(e -> modeChanged());
        bothMode.addActionListener(e -> modeChanged());
        JPanel modeRow = new JPanel(new GridBagLayout());
        GridBagConstraints gc = new GridBagConstraints();
        modeRow.add(downloadMode, gc);
        gc.insets = JBUI.insetsLeft(PADDING * 2);
        modeRow.add(uploadMode, gc);
        modeRow.add(bothMode, gc);

        sheetList.getSelectionModel().setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        sheetList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                sheetSelected();
            }
        });
        JPanel sheetPanel = ToolbarDecorator.createDecorator(sheetList)
                .setAddAction(b -> addSheet())
                .setRemoveAction(b -> removeSheet())
                .setRemoveActionUpdater(e -> sheets.size() > 1)
                .setMoveUpAction(b -> moveSheet(-1))
                .setMoveDownAction(b -> moveSheet(1))
                .createPanel();
        sheetName.getDocument().addDocumentListener(new DocumentAdapter() {
            @Override
            protected void textChanged(@NotNull DocumentEvent e) {
                SheetRow s = sheetList.getSelectedValue();
                if (!filling && s != null) {
                    s.name = sheetName.getText();
                    sheetList.repaint();
                    changed();
                }
            }
        });
        dtoName.getDocument().addDocumentListener(new DocumentAdapter() {
            @Override
            protected void textChanged(@NotNull DocumentEvent e) {
                SheetRow s = sheetList.getSelectedValue();
                if (!filling && s != null) {
                    s.dto = dtoName.getText().strip();
                    sheetList.repaint();
                    changed();
                }
            }
        });
        colsCards.add(colsPanel(downTable, downModel, "downCols"), "download");
        colsCards.add(colsPanel(upTable, upModel, "upCols"), "upload");
        colsCards.add(colsPanel(bothTable, bothModel, "bothCols"), "both");
        JButton paste = new JButton(BootServersBundle.message("excel.dto.paste"));
        paste.addActionListener(e -> pasteDto());

        JPanel sheetForm = FormBuilder.createFormBuilder()
                .addLabeledComponent(BootServersBundle.message("excel.sheet.name"), sheetName)
                .addLabeledComponent(BootServersBundle.message("excel.sheet.dto"), dtoName)
                .addComponent(paste)
                .getPanel();
        JPanel sheetBody = new JPanel(new BorderLayout(0, JBUI.scale(PADDING)));
        sheetBody.add(sheetForm, BorderLayout.NORTH);
        sheetBody.add(colsCards, BorderLayout.CENTER);
        JBSplitter sheetSplit = new JBSplitter(true, SHEET_SPLIT);
        sheetSplit.setSplitterProportionKey(KEY + "sheetSplit");
        sheetSplit.setHonorComponentsMinimumSize(false);
        sheetSplit.setFirstComponent(sheetPanel);
        sheetSplit.setSecondComponent(sheetBody);

        downOptions = downloadOptions();
        upOptions = uploadOptions();
        upOptions.setVisible(false);
        JPanel common = FormBuilder.createFormBuilder()
                .addLabeledComponent(BootServersBundle.message("excel.opt.poi"), poi)
                .addLabeledComponent(BootServersBundle.message("excel.opt.style"), style)
                .addComponent(controller)
                .addComponent(dto)
                .addComponent(serviceBox)
                .addComponent(frontBox)
                .addLabeledComponent(BootServersBundle.message("excel.opt.path"), basePath)
                .getPanel();
        basePath.getEmptyText().setText(BootServersBundle.message("excel.opt.path.empty"));
        listen(poi);
        listen(style);
        listen(controller);
        listen(dto);
        listen(serviceBox);
        listen(frontBox);
        listen(basePath);
        JPanel modeOptions = new JPanel(new BorderLayout(0, JBUI.scale(PADDING)));
        modeOptions.add(downOptions, BorderLayout.NORTH);
        modeOptions.add(upOptions, BorderLayout.CENTER);
        JPanel options = new JPanel(new BorderLayout(0, JBUI.scale(PADDING)));
        options.add(modeOptions, BorderLayout.NORTH);
        options.add(common, BorderLayout.CENTER);
        JBScrollPane optionScroll = new JBScrollPane(options);
        optionScroll.setBorder(JBUI.Borders.empty());

        JPanel top = new JPanel(new BorderLayout(0, JBUI.scale(PADDING)));
        top.add(modeRow, BorderLayout.NORTH);
        top.add(sheetSplit, BorderLayout.CENTER);
        JBSplitter split = new JBSplitter(true, 0.6f);
        split.setSplitterProportionKey(KEY + "makeSplit");
        split.setHonorComponentsMinimumSize(false);
        split.setFirstComponent(top);
        split.setSecondComponent(optionScroll);
        JPanel panel = new JPanel(new BorderLayout());
        panel.add(split, BorderLayout.CENTER);
        panel.setBorder(JBUI.Borders.empty(PADDING));
        return panel;
    }

    private JComponent downloadOptions() {
        listen(format);
        listen(output);
        listen(fileName);
        listen(window);
        listen(headerStyle);
        listen(freeze);
        listen(filter);
        listen(sumRow);
        listen(overflow);
        listen(width);
        listen(splitField);
        listen(listBox);
        listen(templateBox);
        format.addActionListener(e -> window.setEnabled(format.getItem() == Format.SXSSF));
        overflow.addActionListener(e -> followOverflow());
        window.setEnabled(false);
        return FormBuilder.createFormBuilder()
                .addComponent(new TitledSeparator(BootServersBundle.message("excel.opt.download.title")))
                .addComponent(listBox)
                .addComponent(templateBox)
                .addLabeledComponent(BootServersBundle.message("excel.opt.format"), format)
                .addLabeledComponent(BootServersBundle.message("excel.opt.output"), output)
                .addLabeledComponent(BootServersBundle.message("excel.opt.fileName"), fileName)
                .addLabeledComponent(BootServersBundle.message("excel.opt.window"), window)
                .addLabeledComponent(BootServersBundle.message("excel.opt.width"), width)
                .addLabeledComponent(BootServersBundle.message("excel.opt.split"), splitField)
                .addComponent(headerStyle)
                .addComponent(freeze)
                .addComponent(filter)
                .addComponent(sumRow)
                .addComponent(overflow)
                .getPanel();
    }

    private JComponent uploadOptions() {
        listen(headerRow);
        listen(headerCheck);
        listen(skipBlank);
        listen(maxRows);
        listen(maxErrors);
        listen(maxFileMb);
        listen(result);
        listen(crossBox);
        listen(nextBox);
        listen(streamBox);
        result.setSelectedItem(Result.SPLIT);
        return FormBuilder.createFormBuilder()
                .addComponent(new TitledSeparator(BootServersBundle.message("excel.opt.upload.title")))
                .addLabeledComponent(BootServersBundle.message("excel.opt.result"), result)
                .addLabeledComponent(BootServersBundle.message("excel.opt.headerRow"), headerRow)
                .addLabeledComponent(BootServersBundle.message("excel.opt.maxRows"), maxRows)
                .addLabeledComponent(BootServersBundle.message("excel.opt.maxErrors"), maxErrors)
                .addLabeledComponent(BootServersBundle.message("excel.opt.maxFileMb"), maxFileMb)
                .addComponent(headerCheck)
                .addComponent(skipBlank)
                .addComponent(crossBox)
                .addComponent(nextBox)
                .addComponent(streamBox)
                .getPanel();
    }

    /** 통합에서 다운로드가 다음 시트로 이어 쓰면 업로드도 이어진 시트를 같이 읽는다. */
    private void followOverflow() {
        if (mode() == Mode.BOTH && overflow.isSelected()) {
            nextBox.setSelected(true);
        }
    }

    private void listen(JComponent c) {
        if (c instanceof JBCheckBox box) {
            box.addActionListener(e -> changed());
        } else if (c instanceof ComboBox<?> combo) {
            combo.addActionListener(e -> changed());
        } else if (c instanceof JBIntSpinner spinner) {
            spinner.addChangeListener(e -> changed());
        } else if (c instanceof JBTextField field) {
            field.getDocument().addDocumentListener(new DocumentAdapter() {
                @Override
                protected void textChanged(@NotNull DocumentEvent e) {
                    changed();
                }
            });
        }
    }

    private void changed() {
        if (!filling) {
            regen.restart();
        }
    }

    private void modeChanged() {
        stopEditing();
        Mode mode = mode();
        downOptions.setVisible(mode != Mode.UPLOAD);
        upOptions.setVisible(mode != Mode.DOWNLOAD);
        followOverflow();
        ((CardLayout) colsCards.getLayout()).show(colsCards, switch (mode) {
            case DOWNLOAD -> "download";
            case UPLOAD -> "upload";
            case BOTH -> "both";
        });
        model().fireTableDataChanged();
        changed();
    }

    private void sheetSelected() {
        stopEditing();
        SheetRow s = sheetList.getSelectedValue();
        filling = true;
        try {
            sheetName.setText(s == null ? "" : s.name);
            dtoName.setText(s == null ? "" : s.dto);
            List<ColRow> rows = s == null ? new ArrayList<>() : s.cols;
            downModel.setRows(rows);
            upModel.setRows(rows);
            bothModel.setRows(rows);
        } finally {
            filling = false;
        }
        refreshSplitFields();
    }

    private void refreshSplitFields() {
        Object selected = splitField.getSelectedItem();
        filling = true;
        try {
            splitField.removeAllItems();
            splitField.addItem(NO_SPLIT);
            if (sheets.size() == 1) {
                for (ColRow c : sheets.get(0).cols) {
                    splitField.addItem(c.field);
                }
            }
            splitField.setSelectedItem(selected);
            if (splitField.getSelectedIndex() < 0) {
                splitField.setSelectedIndex(0);
            }
        } finally {
            filling = false;
        }
        splitField.setEnabled(sheets.size() == 1);
        changed();
    }

    private void addSheet() {
        int no = sheets.size() + 1;
        SheetRow s = new SheetRow(BootServersBundle.message("excel.new.sheet", no), "Row" + no);
        s.cols.add(new ColRow("code", "코드", ColType.STRING));
        s.cols.add(new ColRow("name", "이름", ColType.STRING));
        sheets.addElement(s);
        sheetList.setSelectedIndex(sheets.size() - 1);
        refreshSplitFields();
    }

    private void removeSheet() {
        int i = sheetList.getSelectedIndex();
        if (i < 0 || sheets.size() <= 1) {
            return;
        }
        sheets.remove(i);
        sheetList.setSelectedIndex(Math.min(i, sheets.size() - 1));
        refreshSplitFields();
    }

    private void moveSheet(int delta) {
        int i = sheetList.getSelectedIndex();
        int j = i + delta;
        if (i < 0 || j < 0 || j >= sheets.size()) {
            return;
        }
        SheetRow s = sheets.remove(i);
        sheets.add(j, s);
        sheetList.setSelectedIndex(j);
        changed();
    }

    private void addCol() {
        SheetRow s = sheetList.getSelectedValue();
        if (s == null) {
            return;
        }
        stopEditing();
        s.cols.add(new ColRow("field" + (s.cols.size() + 1), BootServersBundle.message("excel.new.col"), ColType.STRING));
        model().fireTableDataChanged();
        table().getSelectionModel().setSelectionInterval(s.cols.size() - 1, s.cols.size() - 1);
        refreshSplitFields();
    }

    private void removeCol() {
        SheetRow s = sheetList.getSelectedValue();
        JBTable t = table();
        int i = t.getSelectedRow();
        if (s == null || i < 0) {
            return;
        }
        if (t.isEditing()) {
            t.getCellEditor().cancelCellEditing();
        }
        s.cols.remove(i);
        model().fireTableDataChanged();
        if (!s.cols.isEmpty()) {
            int next = Math.min(i, s.cols.size() - 1);
            t.getSelectionModel().setSelectionInterval(next, next);
        }
        refreshSplitFields();
    }

    private void moveCol(int delta) {
        SheetRow s = sheetList.getSelectedValue();
        stopEditing();
        int i = table().getSelectedRow();
        int j = i + delta;
        if (s == null || i < 0 || j < 0 || j >= s.cols.size()) {
            return;
        }
        s.cols.add(j, s.cols.remove(i));
        model().fireTableDataChanged();
        table().getSelectionModel().setSelectionInterval(j, j);
        changed();
    }

    /** DTO 코드를 붙여 넣으면 지금 시트의 DTO 이름 · 컬럼을 그 필드로 바꾼다. */
    private void pasteDto() {
        SheetRow s = sheetList.getSelectedValue();
        if (s == null) {
            return;
        }
        JBTextArea area = new JBTextArea(DTO_ROWS, 0);
        area.setFont(UIUtil.getFontWithFallback(EditorColorsManager.getInstance().getGlobalScheme().getFont(EditorFontType.PLAIN)));
        area.getEmptyText().setFont(JBFont.label());
        area.getEmptyText().setText(BootServersBundle.message("excel.dto.empty"));
        DialogWrapper d = new DialogWrapper(project, true) {
            {
                setTitle(BootServersBundle.message("excel.dto.title"));
                init();
            }

            @Override
            protected @NotNull JComponent createCenterPanel() {
                JPanel p = new JPanel(new BorderLayout(0, JBUI.scale(PADDING)));
                p.add(new JBLabel(BootServersBundle.message("excel.dto.hint")), BorderLayout.NORTH);
                p.add(new JBScrollPane(area), BorderLayout.CENTER);
                p.setPreferredSize(DialogSize.ofScreen(0.4, 0.4));
                return p;
            }

            @Override
            public @Nullable JComponent getPreferredFocusedComponent() {
                return area;
            }
        };
        if (!d.showAndGet()) {
            return;
        }
        ExcelDto.Parsed parsed = ExcelDto.parse(area.getText());
        if (parsed.cols().isEmpty()) {
            setStatus(BootServersBundle.message("excel.dto.none"), true);
            return;
        }
        stopEditing();
        s.cols.clear();
        for (Col c : parsed.cols()) {
            s.cols.add(new ColRow(c.field(), c.header(), c.type()));
        }
        if (!parsed.className().isEmpty()) {
            s.dto = parsed.className();
        }
        sheetSelected();
        sheetList.repaint();
        generate();
        String note = parsed.notes().isEmpty() ? "" : " " + String.join(" ", parsed.notes());
        setStatus(BootServersBundle.message("excel.dto.done", parsed.cols().size()) + note, false);
    }

    private ExcelSpec.Spec spec() {
        List<ExcelSpec.Sheet> out = new ArrayList<>();
        for (int i = 0; i < sheets.size(); i++) {
            SheetRow s = sheets.get(i);
            List<Col> cols = new ArrayList<>();
            for (ColRow c : s.cols) {
                cols.add(c.toCol());
            }
            out.add(new ExcelSpec.Sheet(s.name, s.dto, cols));
        }
        Object split = splitField.getSelectedItem();
        ExcelSpec.Download down = new ExcelSpec.Download(format.getItem(), output.getItem(), fileName.getText(), window.getNumber(),
                headerStyle.isSelected(), freeze.isSelected(), filter.isSelected(), width.getItem(), sumRow.isSelected(), overflow.isSelected(),
                split == null ? NO_SPLIT : split.toString(), listBox.isSelected(), templateBox.isSelected());
        ExcelSpec.Upload up = new ExcelSpec.Upload(headerRow.getNumber(), headerCheck.isSelected(), skipBlank.isSelected(), maxRows.getNumber(),
                maxErrors.getNumber(), maxFileMb.getNumber(), result.getItem(), crossBox.isSelected(), nextBox.isSelected(), streamBox.isSelected());
        return new ExcelSpec.Spec(mode(), style.getItem(), out, down, up, controller.isSelected(), dto.isSelected(), serviceBox.isSelected(),
                frontBox.isSelected(), basePath.getText(), poi.getItem());
    }

    private void generate() {
        regen.stop();
        if (left.selected != 1) {
            return;
        }
        try {
            showFiles(ExcelGen.generate(spec()), false);
            setStatus(BootServersBundle.message("excel.made", files.size()), false);
        } catch (IllegalArgumentException e) {
            setStatus(e.getMessage(), true);
        }
    }

    // ---------------------------------------------------------------- 오른쪽 코드

    private void showFiles(List<ExcelGen.GenFile> next, boolean js) {
        Object before = filePick.getSelectedItem();
        files = next;
        jsShown = js;
        filePick.removeAllItems();
        for (ExcelGen.GenFile f : next) {
            filePick.addItem(f.name());
        }
        if (before != null) {
            filePick.setSelectedItem(before);
        }
        if (filePick.getSelectedIndex() < 0 && !next.isEmpty()) {
            filePick.setSelectedIndex(0);
        }
        showFile();
    }

    private void showFile() {
        int i = filePick.getSelectedIndex();
        boolean js = i >= 0 && i < files.size() && (jsShown && i == 0 || files.get(i).name().endsWith(JS_FILE));
        ((CardLayout) views.getLayout()).show(views, js ? "js" : "java");
        (js ? jsView : javaView).setText(i < 0 || i >= files.size() ? "" : servlet(files.get(i).text()));
        (js ? jsView : javaView).setCaretPosition(0);
    }

    private String shownText() {
        int i = filePick.getSelectedIndex();
        return i < 0 || i >= files.size() ? "" : servlet(files.get(i).text());
    }

    /** 「javax.servlet 으로」 를 켜면 jakarta.servlet 을 javax.servlet 으로 바꿔 보인다(Spring Boot 2 · 톰캣 9 이하). */
    private String servlet(String text) {
        return javaxBox.isSelected() ? text.replace(JAKARTA, JAVAX) : text;
    }

    private EditorTextField view(String extension) {
        String name = "a." + extension;
        FileType type = JsBenchDialog.fileType(name);
        Document document = EditorFactory.getInstance().createDocument("");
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
            e.setHighlighter(EditorHighlighterFactory.getInstance().createEditorHighlighter(project, new LightVirtualFile(name, type, "")));
        });
        field.setBorder(JBUI.Borders.empty());
        return field;
    }

    private void insert() {
        if (target == null || !target.isValid()) {
            setStatus(BootServersBundle.message("excel.insert.gone"), true);
            return;
        }
        Document document = target.getDocument();
        if (!document.isWritable()) {
            setStatus(BootServersBundle.message("excel.insert.readonly"), true);
            return;
        }
        String text = shownText();
        if (text.isEmpty()) {
            return;
        }
        WriteCommandAction.runWriteCommandAction(project, BootServersBundle.message("excel.insert"), null,
                () -> document.replaceString(target.getStartOffset(), target.getEndOffset(), text));
        setStatus(BootServersBundle.message("excel.inserted"), false);
    }

    private void setStatus(String text, boolean error) {
        status.setForeground(error ? ERROR : UIUtil.getContextHelpForeground());
        status.setText(HtmlChunk.text(text).wrapWith(HtmlChunk.html()).toString());
    }

    private static JBLabel label(String text) {
        JBLabel label = new JBLabel(text);
        label.setForeground(UIUtil.getContextHelpForeground());
        return label;
    }

    /** 탭 대신 머리줄 라디오로 고르는 판 묶음(람다 작업대와 같은 모양). */
    private static final class Switch {
        final List<JBRadioButton> radios = new ArrayList<>();
        final JPanel buttons = new JPanel(new GridBagLayout());
        final JPanel cards = new JPanel(new CardLayout());
        private final ButtonGroup group = new ButtonGroup();
        java.util.function.IntConsumer onShow = i -> {
        };
        int selected;

        void add(String name, JComponent body) {
            int index = radios.size();
            JBRadioButton b = new JBRadioButton(name, index == 0);
            b.addActionListener(e -> show(index));
            group.add(b);
            radios.add(b);
            cards.add(body, String.valueOf(index));
            GridBagConstraints c = new GridBagConstraints();
            c.insets = JBUI.insetsLeft(index == 0 ? 0 : PADDING * 2);
            buttons.add(b, c);
        }

        private void show(int index) {
            selected = index;
            ((CardLayout) cards.getLayout()).show(cards, String.valueOf(index));
            onShow.accept(index);
        }
    }
}
