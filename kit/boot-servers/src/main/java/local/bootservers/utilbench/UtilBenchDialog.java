package local.bootservers.utilbench;

import local.bootservers.BootServersBundle;
import local.bootservers.lambda.LambdaBench;
import local.bootservers.example.JavaRun;
import local.bootservers.textnum.TextNumBench;
import local.bootservers.ui.DialogSize;

import com.intellij.ide.highlighter.JavaFileType;
import com.intellij.ide.util.PackageChooserDialog;
import com.intellij.ide.util.PackageUtil;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.editor.colors.EditorColorsManager;
import com.intellij.openapi.editor.colors.EditorFontType;
import com.intellij.openapi.editor.highlighter.EditorHighlighterFactory;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.module.ModuleUtilCore;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.ui.TextFieldWithBrowseButton;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.text.HtmlChunk;
import com.intellij.openapi.vfs.ReadonlyStatusHandler;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiDirectory;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiFileFactory;
import com.intellij.psi.PsiManager;
import com.intellij.psi.PsiNameHelper;
import com.intellij.psi.PsiPackage;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.util.PsiUtil;
import com.intellij.testFramework.LightVirtualFile;
import com.intellij.ui.CheckBoxList;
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
import com.intellij.util.Alarm;
import com.intellij.util.IncorrectOperationException;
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
import javax.swing.KeyStroke;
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
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Util 모음. 모달이 아니라 에디터를 오가며 쓴다. 처음에는 화면의 FIRST_SIZE 비율로 열고, 바꾼 크기는 IntelliJ 가 기억한다.
 * 왼쪽: Util 클래스(찾기 · 설명). 가운데: 메서드 체크 목록. 오른쪽 위: 체크한 메서드만 담은 클래스 코드(패키지 포함),
 * 오른쪽 아래: 고른 메서드의 사용 코드 · 입력 값 · 결과 테이블. 실행은 「예제 찾기」 문자열 · 숫자 실행기(TextNumBench)로 한다.
 */
public final class UtilBenchDialog extends DialogWrapper {

    private static final Logger LOG = Logger.getInstance(UtilBenchDialog.class);
    private static final double FIRST_SIZE = 0.8;
    private static final String KEY = "KingGura.UtilBench.";
    private static final String PACKAGE_KEY = KEY + "package";
    private static final float LEFT_SPLIT = 0.16f;
    private static final float METHOD_SPLIT = 0.24f;
    private static final float CODE_SPLIT = 0.5f;
    private static final float USAGE_SPLIT = 0.45f;
    private static final float VALUES_SPLIT = 0.35f;
    private static final float OUTPUT_SPLIT = 0.75f;
    private static final int PADDING = 6;
    private static final String JAVA_EXTENSION = "java";
    private static final String RUN_SHORTCUT = "control ENTER";
    /** 메서드를 고른 뒤 이만큼 기다렸다가 실행한다. 그 사이 체크 상자를 누른 것이면 실행하지 않는다. */
    private static final int RUN_DELAY_MS = 300;
    /** 시간대를 받는 메서드는 테스트 값을 고치고 이만큼 멈추면 다시 실행한다. */
    private static final int VALUES_DELAY_MS = 700;
    /** 이 패키지로 시작하는 import 는 JDK 에 있어 프로젝트에서 찾지 않는다. */
    private static final String JDK_PACKAGE = "java.";
    private static final Color ERROR_COLOR = JBColor.namedColor("Label.errorForeground", new JBColor(0xC7222D, 0xFF5261));
    private static final Color SUCCESS = JBColor.namedColor("Label.successForeground", new JBColor(0x208A3C, 0x5FB865));

    private final Project project;
    private final List<UtilCatalog.UtilClass> classes;
    private final List<String> haystacks = new ArrayList<>();
    /** 클래스마다 체크한 메서드 키. 판(Jackson · Gson 등)은 따로 기억한다. */
    private final Map<UtilCatalog.UtilClass, Set<String>> picked = new IdentityHashMap<>();
    private @Nullable VirtualFile targetDir;
    private final SearchTextField search = new SearchTextField(false);
    private final JBList<UtilCatalog.UtilClass> classList = new JBList<>() {
        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }
    };
    private final JBTextArea classDescription = area();
    private final CheckBoxList<UtilCatalog.Method> methodList = new CheckBoxList<>();
    private final JBTextArea methodDescription = area();
    private final JBTextField packageText = new JBTextField();
    private final TextFieldWithBrowseButton packageField = new TextFieldWithBrowseButton(packageText);
    private final JBLabel needs = new JBLabel();
    private final EditorTextField classCode;
    private final EditorTextField usage;
    private final JBTextField params = new JBTextField();
    private final JBTextField results = new JBTextField();
    private final JBTextArea values = new JBTextArea();
    private final ActionLink zoneLink = new ActionLink(BootServersBundle.message("utilbench.zone.pick"), e -> {
        pickZone();
    });
    private @Nullable List<ZonePick.Zone> zones;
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
    private final Action runAction = action(BootServersBundle.message("utilbench.run"), this::run);
    private final Action stopAction = action(BootServersBundle.message("utilbench.stop"), () -> {
        afterStop = null;
        stop();
    });
    private final Action copyAction = action(BootServersBundle.message("utilbench.copy"), this::copyClass);
    private final Action createAction = action(BootServersBundle.message("utilbench.create"), this::createClass);
    private @Nullable JBTable table;
    private boolean filling;
    /** 창을 여는 동안은 메서드를 골라도 돌리지 않는다. */
    private boolean opening;
    private @Nullable UtilCatalog.UtilClass shownClass;
    private @Nullable UtilCatalog.Method shownMethod;
    private @Nullable LambdaBench.Run running;
    private @Nullable Runnable afterStop;
    private final Alarm runAlarm;

    /** 창을 연다. dir 는 프로젝트 창에서 우클릭한 패키지 폴더(없으면 null): 그 패키지에 클래스를 만든다. */
    public static void open(Project project, @Nullable VirtualFile dir, @Nullable String pkg) {
        List<UtilCatalog.UtilClass> classes;
        try {
            classes = UtilCatalog.load();
        } catch (IOException | IllegalArgumentException e) {
            LOG.warn(e);
            classes = List.of();
        }
        new UtilBenchDialog(project, classes, dir, pkg).show();
    }

    private UtilBenchDialog(Project project, List<UtilCatalog.UtilClass> classes, @Nullable VirtualFile dir, @Nullable String pkg) {
        super(project, null, true, IdeModalityType.MODELESS);
        this.project = project;
        this.classes = classes;
        this.targetDir = dir;
        classCode = editorField(true, BootServersBundle.message("utilbench.code.empty"));
        usage = editorField(false, BootServersBundle.message("utilbench.usage.empty"));
        setTitle(BootServersBundle.message("utilbench.title"));
        setModal(false);
        getCancelAction().putValue(Action.NAME, BootServersBundle.message("utilbench.close"));
        stopAction.setEnabled(false);
        runAlarm = new Alarm(Alarm.ThreadToUse.SWING_THREAD, getDisposable());
        packageField.setText(pkg != null ? pkg : PropertiesComponent.getInstance(project).getValue(PACKAGE_KEY, ""));
        init();
        if (classes.isEmpty()) {
            setStatus(BootServersBundle.message("utilbench.load.failed"), true);
        } else {
            // 열 때는 맨 앞 클래스 · 메서드를 채워 두고 실행은 「실행」 단추로
            opening = true;
            try {
                classList.setSelectedIndex(0);
            } finally {
                opening = false;
            }
            int methods = 0;
            for (UtilCatalog.UtilClass c : classes) {
                methods += c.methods().size();
            }
            setStatus(BootServersBundle.message("utilbench.intro", classes.size(), methods), false);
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
        return new Action[]{runAction, stopAction, copyAction, createAction};
    }

    @Override
    protected Action @NotNull [] createActions() {
        return new Action[]{getCancelAction()};
    }

    /** 「패키지에 클래스 만들기」 를 파란 단추로. Enter 기본 단추로 두지 않는다(코드 · 입력 값 영역에서 Enter 가 줄바꿈이 되게). */
    @Override
    protected JButton createJButtonForAction(Action action) {
        JButton b = super.createJButtonForAction(action);
        if (action == createAction) {
            b.putClientProperty(com.intellij.ide.ui.laf.darcula.ui.DarculaButtonUI.DEFAULT_STYLE_KEY, true);
        }
        return b;
    }

    @Override
    protected @NotNull JComponent createCenterPanel() {
        JComponent classColumn = column(label(BootServersBundle.message("utilbench.classes")), null, classPanel());
        JComponent methodColumn = column(label(BootServersBundle.message("utilbench.methods")), checkLinks(), methodPanel());
        OnePixelSplitter test = splitter(false, USAGE_SPLIT, "usageSplit", usagePanel(), resultPanel());
        OnePixelSplitter right = splitter(true, CODE_SPLIT, "codeSplit", codePanel(), test);
        OnePixelSplitter center = splitter(false, METHOD_SPLIT, "methodSplit", methodColumn, right);
        OnePixelSplitter main = splitter(false, LEFT_SPLIT, "leftSplit", classColumn, center);
        JPanel root = new JPanel(new BorderLayout()) {
            @Override
            public Dimension getMinimumSize() {
                return new Dimension(0, 0);
            }
        };
        root.add(main, BorderLayout.CENTER);
        // 대화창의 Ctrl+Enter 는 IntelliJ 가 액션 단축키로 넘기지 않아 Swing 키로 받는다
        root.registerKeyboardAction(e -> run(), KeyStroke.getKeyStroke(RUN_SHORTCUT), JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);
        Disposer.register(getDisposable(), this::stop);
        return root;
    }

    private JComponent classPanel() {
        for (UtilCatalog.UtilClass c : classes) {
            StringBuilder text = new StringBuilder(c.title()).append(' ').append(c.description());
            for (UtilCatalog.Method m : c.methods()) {
                text.append(' ').append(haystack(m));
            }
            haystacks.add(text.toString().toLowerCase(Locale.ROOT));
        }
        classList.setListData(classes.toArray(new UtilCatalog.UtilClass[0]));
        classList.setCellRenderer(new ColoredListCellRenderer<>() {
            @Override
            protected void customizeCellRenderer(@NotNull JList<? extends UtilCatalog.UtilClass> l, UtilCatalog.UtilClass c, int index,
                                                 boolean selected, boolean focus) {
                append(c.name());
                if (!c.label().isEmpty()) {
                    append("  " + c.label(), SimpleTextAttributes.GRAYED_ATTRIBUTES);
                }
                append("  " + c.methods().size(), SimpleTextAttributes.GRAYED_ATTRIBUTES);
            }
        });
        classList.getEmptyText().setText(BootServersBundle.message("utilbench.classes.none"));
        classList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && !filling) {
                showClass(classList.getSelectedValue());
            }
        });
        search.getTextEditor().getEmptyText().setText(BootServersBundle.message("utilbench.search"));
        search.addDocumentListener(new DocumentAdapter() {
            @Override
            protected void textChanged(@NotNull DocumentEvent e) {
                filter();
            }
        });
        JPanel top = new JPanel(new BorderLayout());
        top.add(search, BorderLayout.CENTER);
        top.setBorder(JBUI.Borders.empty(PADDING));
        JPanel panel = new JPanel(new BorderLayout());
        panel.add(top, BorderLayout.NORTH);
        javax.swing.JScrollPane scroll = ScrollPaneFactory.createScrollPane(classList, true);
        scroll.setHorizontalScrollBarPolicy(javax.swing.ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        panel.add(scroll, BorderLayout.CENTER);
        panel.add(classDescription, BorderLayout.SOUTH);
        return panel;
    }

    private JComponent checkLinks() {
        JPanel links = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.RIGHT, JBUI.scale(PADDING), 0));
        links.add(new ActionLink(BootServersBundle.message("utilbench.check.all"), e -> {
            checkAll(true);
        }));
        links.add(new ActionLink(BootServersBundle.message("utilbench.check.none"), e -> {
            checkAll(false);
        }));
        return links;
    }

    private JComponent methodPanel() {
        methodList.getEmptyText().setText(BootServersBundle.message("utilbench.methods.none"));
        methodList.setCheckBoxListListener((index, checked) -> {
            UtilCatalog.Method m = methodList.getItemAt(index);
            if (shownClass == null || m == null || filling) {
                return;
            }
            if (m == shownMethod) {
                runAlarm.cancelAllRequests();
            }
            Set<String> keys = picked.get(shownClass);
            if (checked) {
                keys.add(m.key());
            } else {
                keys.remove(m.key());
            }
            showCode();
        });
        methodList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && !filling) {
                int index = methodList.getSelectedIndex();
                showMethod(index < 0 ? null : methodList.getItemAt(index), !opening);
            }
        });
        JPanel panel = new JPanel(new BorderLayout());
        javax.swing.JScrollPane scroll = ScrollPaneFactory.createScrollPane(methodList, true);
        scroll.setHorizontalScrollBarPolicy(javax.swing.ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        panel.add(scroll, BorderLayout.CENTER);
        panel.add(methodDescription, BorderLayout.SOUTH);
        return panel;
    }

    private JComponent codePanel() {
        packageText.getEmptyText().setText(BootServersBundle.message("utilbench.package.empty"));
        packageField.addActionListener(e -> choosePackage());
        packageField.getTextField().getDocument().addDocumentListener(new DocumentAdapter() {
            @Override
            protected void textChanged(@NotNull DocumentEvent e) {
                showCode();
            }
        });
        needs.setForeground(UIUtil.getContextHelpForeground());
        needs.setAllowAutoWrapping(true);
        JPanel form = FormBuilder.createFormBuilder()
                .addLabeledComponent(BootServersBundle.message("utilbench.package"), packageField)
                .addComponent(needs)
                .getPanel();
        form.setBorder(JBUI.Borders.compound(JBUI.Borders.customLineBottom(JBColor.border()), JBUI.Borders.empty(PADDING)));
        JPanel body = new JPanel(new BorderLayout());
        body.add(form, BorderLayout.NORTH);
        body.add(classCode, BorderLayout.CENTER);
        return column(label(BootServersBundle.message("utilbench.code")), null, body);
    }

    private JComponent usagePanel() {
        params.getEmptyText().setText(BootServersBundle.message("utilbench.params.empty"));
        results.getEmptyText().setText(BootServersBundle.message("utilbench.results.empty"));
        JPanel form = FormBuilder.createFormBuilder()
                .addLabeledComponent(BootServersBundle.message("utilbench.params"), params)
                .addLabeledComponent(BootServersBundle.message("utilbench.results"), results)
                .getPanel();
        form.setBorder(JBUI.Borders.compound(JBUI.Borders.customLineBottom(JBColor.border()), JBUI.Borders.empty(PADDING)));
        JPanel body = new JPanel(new BorderLayout());
        body.add(form, BorderLayout.NORTH);
        body.add(usage, BorderLayout.CENTER);
        return column(label(BootServersBundle.message("utilbench.usage")), null, body);
    }

    private JComponent resultPanel() {
        values.setFont(editorFont());
        values.setBorder(JBUI.Borders.empty(PADDING));
        values.getEmptyText().setFont(JBFont.label());
        values.getEmptyText().setText(BootServersBundle.message("utilbench.values.empty"));
        values.getDocument().addDocumentListener(new DocumentAdapter() {
            @Override
            protected void textChanged(@NotNull DocumentEvent e) {
                if (!filling && zoneLink.isVisible() && notRunnable() == null) {
                    runAlarm.cancelAllRequests();
                    runAlarm.addRequest(UtilBenchDialog.this::run, VALUES_DELAY_MS);
                }
            }
        });
        zoneLink.setVisible(false);
        JComponent valuesColumn = column(label(BootServersBundle.message("utilbench.values")), zoneLink,
                ScrollPaneFactory.createScrollPane(values, true));
        JBTable table = new JBTable(tableModel);
        this.table = table;
        // 칼럼은 메서드마다 바뀌므로 칼럼 이름별로 사용자가 끌어 바꾼 폭을 기억한다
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
        table.getEmptyText().setText(BootServersBundle.message("utilbench.table.empty"));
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
        output.getEmptyText().setText(BootServersBundle.message("utilbench.output.empty"));
        OnePixelSplitter body = splitter(true, OUTPUT_SPLIT, "outputSplit", ScrollPaneFactory.createScrollPane(table, true),
                column(label(BootServersBundle.message("utilbench.output")), null, ScrollPaneFactory.createScrollPane(output, true)));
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
        return splitter(true, VALUES_SPLIT, "valuesSplit", valuesColumn, column(label(BootServersBundle.message("utilbench.result")), null, panel));
    }

    /** 찾기: 띄어 쓴 단어를 모두 담은 클래스만 남기고, 메서드 목록도 맞는 메서드만 보인다(대소문자 무시). */
    private void filter() {
        UtilCatalog.UtilClass keep = classList.getSelectedValue();
        List<UtilCatalog.UtilClass> shown = new ArrayList<>();
        for (int i = 0; i < classes.size(); i++) {
            if (matches(haystacks.get(i))) {
                shown.add(classes.get(i));
            }
        }
        filling = true;
        try {
            classList.setListData(shown.toArray(new UtilCatalog.UtilClass[0]));
            if (keep != null && shown.contains(keep)) {
                classList.setSelectedValue(keep, true);
            }
        } finally {
            filling = false;
        }
        UtilCatalog.UtilClass now = classList.getSelectedValue();
        // 찾기 글을 칠 때마다 실행하지 않는다. 메서드를 직접 골라야 돌린다
        opening = true;
        try {
            if (now == null && !shown.isEmpty()) {
                classList.setSelectedIndex(0);
            } else if (now == null) {
                showClass(null);
            } else {
                fillMethods(now);
            }
        } finally {
            opening = false;
        }
    }

    private boolean matches(String haystack) {
        for (String w : search.getText().strip().toLowerCase(Locale.ROOT).split("\\s+")) {
            if (!w.isEmpty() && !haystack.contains(w)) {
                return false;
            }
        }
        return true;
    }

    private static String haystack(UtilCatalog.Method m) {
        return (m.key() + " " + m.description() + " " + m.body()).toLowerCase(Locale.ROOT);
    }

    private void showClass(@Nullable UtilCatalog.UtilClass c) {
        if (c == shownClass) {
            return;
        }
        shownClass = c;
        if (c == null) {
            classDescription.setText("");
            needs.setText("");
            fillMethods(null);
            return;
        }
        // 처음 여는 클래스는 메서드를 모두 체크해 둔다
        picked.computeIfAbsent(c, k -> {
            Set<String> all = new LinkedHashSet<>();
            for (UtilCatalog.Method m : k.methods()) {
                all.add(m.key());
            }
            return all;
        });
        classDescription.setText(c.title() + "\n" + c.description());
        needs.setText(wrapped(needsText(c)));
        fillMethods(c);
    }

    /** 이 클래스가 바라는 Java 판 · 라이브러리. */
    private static String needsText(UtilCatalog.UtilClass c) {
        String java = BootServersBundle.message("utilbench.needs.java", c.java());
        return c.library().none() ? BootServersBundle.message("utilbench.needs.jdk", java)
                : BootServersBundle.message("utilbench.needs.library", java, c.library().name());
    }

    /** 메서드 목록을 지금 클래스 · 찾기 글로 다시 채운다. 체크 상태는 클래스마다 기억한 것을 쓴다. */
    private void fillMethods(@Nullable UtilCatalog.UtilClass c) {
        UtilCatalog.Method keep = shownMethod;
        filling = true;
        try {
            methodList.clear();
            if (c != null) {
                Set<String> keys = picked.get(c);
                String classText = (c.title() + " " + c.description()).toLowerCase(Locale.ROOT);
                for (UtilCatalog.Method m : c.methods()) {
                    if (matches(haystack(m) + " " + classText)) {
                        methodList.addItem(m, m.key(), keys.contains(m.key()));
                    }
                }
            }
        } finally {
            filling = false;
        }
        showCode();
        int index = -1;
        for (int i = 0; i < methodList.getItemsCount(); i++) {
            if (methodList.getItemAt(i) == keep) {
                index = i;
            }
        }
        if (index < 0 && methodList.getItemsCount() > 0) {
            index = 0;
        }
        if (index >= 0) {
            methodList.setSelectedIndex(index);
        } else {
            showMethod(null, false);
        }
    }

    private void checkAll(boolean checked) {
        if (shownClass == null) {
            return;
        }
        // 찾기로 가려진 메서드까지 클래스 전체를 바꾼다
        Set<String> keys = picked.get(shownClass);
        keys.clear();
        if (checked) {
            for (UtilCatalog.Method m : shownClass.methods()) {
                keys.add(m.key());
            }
        }
        filling = true;
        try {
            for (int i = 0; i < methodList.getItemsCount(); i++) {
                methodList.setItemSelected(methodList.getItemAt(i), checked);
            }
        } finally {
            filling = false;
        }
        methodList.repaint();
        showCode();
    }

    /** 체크한 메서드(쓰는 메서드 포함)만 담은 클래스 코드. 체크가 없으면 비운다. */
    private void showCode() {
        if (shownClass == null || picked.get(shownClass).isEmpty()) {
            classCode.setText("");
            return;
        }
        classCode.setText(UtilCatalog.code(shownClass, picked.get(shownClass), packageName(), false));
        classCode.setCaretPosition(0);
    }

    private String packageName() {
        return packageField.getText().strip();
    }

    /** 메서드를 고르면 사용 코드 · 입력 값을 채우고, 실행할 수 있으면 돌린다. */
    private void showMethod(@Nullable UtilCatalog.Method m, boolean runNow) {
        if (m == shownMethod) {
            return;
        }
        shownMethod = m;
        abandonRun();
        if (m == null) {
            methodDescription.setText("");
            fill("", TextNumBench.DEFAULT_RESULTS, "", "");
            setStatus("", false);
            return;
        }
        methodDescription.setText(m.key() + "\n" + m.description());
        fill(m.params(), m.results(), m.usage(), m.values());
        String why = notRunnable();
        if (why != null) {
            setStatus(why, false);
        } else if (runNow) {
            runAlarm.addRequest(this::run, RUN_DELAY_MS);
        } else {
            setStatus("", false);
        }
    }

    /** 앞 메서드의 실행 · 결과를 버린다. 돌던 것은 끊고, 끝나도 창에 놓지 않는다. */
    private void abandonRun() {
        runAlarm.cancelAllRequests();
        afterStop = null;
        LambdaBench.Run run = running;
        if (run != null) {
            running = null;
            run.stop();
            runAction.setEnabled(true);
            stopAction.setEnabled(false);
        }
        clearResult();
    }

    /** 작업대에서 돌리지 않는 까닭. 돌릴 수 있으면 null. */
    private @Nullable String notRunnable() {
        if (shownClass == null || shownMethod == null) {
            return BootServersBundle.message("utilbench.pick");
        }
        if (!shownClass.library().none()) {
            return BootServersBundle.message("utilbench.library.norun", shownClass.library().name());
        }
        return shownMethod.runnable() ? null : shownMethod.noRun();
    }

    private void fill(String newParams, String newResults, String newUsage, String newValues) {
        filling = true;
        try {
            params.setText(newParams);
            results.setText(newResults);
            usage.setText(newUsage);
            values.setText(newValues);
            values.setCaretPosition(0);
        } finally {
            filling = false;
        }
        zoneLink.setVisible(ZonePick.pickable(TextNumBench.params(newParams)));
    }

    /** 커서가 있는 줄의 시간대 · 국가 자리를 전 세계 지역 목록에서 찾아 바꾼다. 나라 · 도시 · 시간대 이름으로 찾는다. */
    private void pickZone() {
        ZonePick.Spot spot;
        try {
            if (zones == null) {
                zones = ZonePick.load();
            }
            spot = ZonePick.spot(TextNumBench.params(params.getText()), values.getText(), values.getCaretPosition());
        } catch (IOException | IllegalArgumentException e) {
            LOG.warn(e);
            setStatus(e.getMessage(), true);
            return;
        }
        if (spot == null) {
            setStatus(BootServersBundle.message("utilbench.zone.line"), true);
            return;
        }
        String before = values.getText();
        Instant now = Instant.now();
        JBPopupFactory.getInstance().createPopupChooserBuilder(spot.country() ? ZonePick.countries(zones) : zones)
                .setTitle(BootServersBundle.message("utilbench.zone.title", spot.param()))
                .setRenderer(new ColoredListCellRenderer<ZonePick.Zone>() {
                    @Override
                    protected void customizeCellRenderer(@NotNull JList<? extends ZonePick.Zone> l, ZonePick.Zone z, int index,
                                                         boolean selected, boolean focus) {
                        append(z.countryName() + (spot.country() ? "" : " · " + z.city()));
                        append("  " + (spot.country() ? z.country() + " · " : "") + z.id() + " · " + offset(z, now),
                                SimpleTextAttributes.GRAYED_ATTRIBUTES);
                    }
                })
                .setNamerForFiltering(z -> z.countryName() + " " + z.city() + " " + z.country() + " " + z.id())
                .setItemChosenCallback(z -> {
                    if (isDisposed() || !values.getText().equals(before)) {
                        return;
                    }
                    values.replaceRange("\"" + (spot.country() ? z.country() : z.id()) + "\"", spot.start(), spot.end());
                    values.setCaretPosition(spot.start());
                    run();
                })
                .createPopup()
                .showUnderneathOf(zoneLink);
    }

    /** 지금 GMT 와의 차이(서머타임 중이면 그 값). */
    private static String offset(ZonePick.Zone z, Instant now) {
        String offset = ZoneId.of(z.id()).getRules().getOffset(now).getId();
        return "GMT" + (offset.equals("Z") ? "" : offset);
    }

    /** 풀 스레드에서 돌리고 결과를 창에 놓는다. 돌고 있으면 끊고 끝난 뒤 다시 돌린다. 창을 닫으면 stop() 이 끊는다. */
    private void run() {
        runAlarm.cancelAllRequests();
        if (running != null) {
            afterStop = this::run;
            stop();
            return;
        }
        String why = notRunnable();
        if (why != null) {
            setStatus(why, true);
            return;
        }
        JavaRun.Jdk jdk = JavaRun.findJdk(project);
        if (jdk == null) {
            jdkLabel.setText("");
            setStatus(BootServersBundle.message("utilbench.jdk.missing", LambdaBench.MIN_FEATURE), true);
            return;
        }
        jdkLabel.setText(wrapped(jdk.label()));
        UtilCatalog.UtilClass cls = shownClass;
        List<String> all = new ArrayList<>();
        for (UtilCatalog.Method m : cls.methods()) {
            all.add(m.key());
        }
        String imports = UtilCatalog.importLines(cls);
        String helper = UtilCatalog.code(cls, all, "", true);
        String paramsText = params.getText();
        String resultsText = results.getText();
        String usageText = usage.getText();
        String valuesText = values.getText();
        try {
            // 입력 오류는 돌리기 전에 상태 줄로 알린다
            TextNumBench.values(valuesText, TextNumBench.params(paramsText).size());
            TextNumBench.results(resultsText);
            if (usageText.isBlank()) {
                throw new IllegalArgumentException(BootServersBundle.message("utilbench.usage.missing"));
            }
        } catch (IllegalArgumentException e) {
            setStatus(e.getMessage(), true);
            return;
        }
        LambdaBench.Run run = new LambdaBench.Run();
        running = run;
        runAction.setEnabled(false);
        stopAction.setEnabled(true);
        setStatus(BootServersBundle.message("utilbench.running"), false);
        ModalityState modality = ModalityState.stateForComponent(getContentPanel());
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            TextNumBench.Output result = null;
            String failure = null;
            try {
                result = TextNumBench.run(run, jdk.java(), imports, helper, paramsText, resultsText, usageText, valuesText);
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
            setStatus(BootServersBundle.message("utilbench.start.failed", failure), true);
            return;
        }
        showResult(result);
    }

    private void clearResult() {
        errorRows.clear();
        tableModel.setRowCount(0);
        tableModel.setColumnCount(0);
        output.setText("");
    }

    private void showResult(TextNumBench.Output o) {
        clearResult();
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
            setStatus(BootServersBundle.message("utilbench.status.timeout", LambdaBench.TIMEOUT_MS / 1000), true);
        } else if (r.truncated()) {
            setStatus(BootServersBundle.message("utilbench.status.truncated"), true);
        } else if (r.cancelled()) {
            setStatus(BootServersBundle.message("utilbench.status.stopped"), true);
        } else if (!r.compiled()) {
            setStatus(BootServersBundle.message("utilbench.status.compile", seconds), true);
        } else if (o.columns().isEmpty()) {
            setStatus(BootServersBundle.message("utilbench.status.error", seconds), true);
        } else {
            status.setForeground(SUCCESS);
            status.setText(wrapped(BootServersBundle.message("utilbench.status.ok", o.rows().size(), errors, seconds)));
        }
    }

    private void copyClass() {
        String text = classCode.getText();
        if (text.isEmpty()) {
            setStatus(BootServersBundle.message("utilbench.nothing.checked"), true);
            return;
        }
        CopyPasteManager.getInstance().setContents(new StringSelection(text));
        setStatus(BootServersBundle.message("utilbench.copied"), false);
    }

    private void choosePackage() {
        PackageChooserDialog chooser = new PackageChooserDialog(BootServersBundle.message("utilbench.package.choose"), project);
        chooser.selectPackage(packageName());
        if (chooser.showAndGet() && chooser.getSelectedPackage() != null) {
            packageField.setText(chooser.getSelectedPackage().getQualifiedName());
        }
    }

    /**
     * 체크한 메서드만 담은 클래스를 패키지 폴더에 만들고 에디터로 연다. 같은 이름 파일이 있으면 덮어쓸지 묻는다.
     * 프로젝트에서 찾지 못한 import(라이브러리)가 있으면 그래도 만들지 묻는다.
     */
    private void createClass() {
        UtilCatalog.UtilClass cls = shownClass;
        if (cls == null || picked.get(cls).isEmpty()) {
            setStatus(BootServersBundle.message("utilbench.nothing.checked"), true);
            return;
        }
        String pkg = packageName();
        if (pkg.isEmpty() || !PsiNameHelper.getInstance(project).isQualifiedName(pkg)) {
            setStatus(BootServersBundle.message("utilbench.package.bad", pkg), true);
            return;
        }
        Set<VirtualFile> before = packageDirectories(pkg);
        PsiDirectory dir = directory(pkg);
        if (dir == null) {
            return;
        }
        // 그 모듈에서 쓸 수 없으면 묻고, 만들지 않기로 하면 이번에 새로 만든 패키지 폴더를 지운다
        List<String> missing = missingImports(cls, dir);
        int level = PsiUtil.getLanguageLevel(dir).toJavaVersion().feature;
        if (!missing.isEmpty() && Messages.showYesNoDialog(project,
                BootServersBundle.message("utilbench.library.missing", cls.library().name(), String.join("\n", missing)),
                BootServersBundle.message("utilbench.create"), Messages.getWarningIcon()) != Messages.YES
                || level < cls.java() && Messages.showYesNoDialog(project, BootServersBundle.message("utilbench.java.low", level, cls.java()),
                BootServersBundle.message("utilbench.create"), Messages.getWarningIcon()) != Messages.YES) {
            removeNewDirectories(dir, before);
            return;
        }
        String fileName = cls.name() + "." + JAVA_EXTENSION;
        PsiFile existing = dir.findFile(fileName);
        if (existing != null && Messages.showYesNoDialog(project,
                BootServersBundle.message("utilbench.exists", pkg + "." + cls.name()),
                BootServersBundle.message("utilbench.create"), Messages.getWarningIcon()) != Messages.YES) {
            return;
        }
        if (existing != null && existing.getVirtualFile() != null
                && ReadonlyStatusHandler.getInstance(project).ensureFilesWritable(List.of(existing.getVirtualFile())).hasReadonlyFiles()) {
            setStatus(BootServersBundle.message("utilbench.read.only", fileName), true);
            return;
        }
        String text = UtilCatalog.code(cls, picked.get(cls), pkg, false);
        PsiFile[] made = new PsiFile[1];
        try {
            WriteCommandAction.writeCommandAction(project).withName(BootServersBundle.message("utilbench.create")).run(() -> {
                if (existing != null) {
                    Document document = PsiDocumentManager.getInstance(project).getDocument(existing);
                    if (document == null || !document.isWritable()) {
                        throw new IncorrectOperationException(BootServersBundle.message("utilbench.read.only", fileName));
                    }
                    document.setText(text);
                    PsiDocumentManager.getInstance(project).commitDocument(document);
                    made[0] = existing;
                } else {
                    made[0] = (PsiFile) dir.add(PsiFileFactory.getInstance(project).createFileFromText(fileName, JavaFileType.INSTANCE, text));
                }
            });
        } catch (IncorrectOperationException e) {
            LOG.warn("Util 클래스 만들기 실패: " + pkg + "." + cls.name(), e);
            setStatus(BootServersBundle.message("utilbench.create.failed", String.valueOf(e.getMessage())), true);
            return;
        }
        PropertiesComponent.getInstance(project).setValue(PACKAGE_KEY, pkg);
        VirtualFile file = made[0].getVirtualFile();
        if (file != null) {
            new OpenFileDescriptor(project, file).navigate(true);
        }
        setStatus(BootServersBundle.message("utilbench.created", pkg + "." + cls.name(), UtilCatalog.withUses(cls, picked.get(cls)).size()), false);
    }

    /** 우클릭한 폴더가 그 패키지면 거기, 아니면 IntelliJ 가 패키지 폴더를 찾거나(소스 폴더가 여럿이면 묻는다) 만든다. 취소하면 null. */
    private @Nullable PsiDirectory directory(String pkg) {
        if (targetDir != null && targetDir.isValid()) {
            PsiDirectory dir = PsiManager.getInstance(project).findDirectory(targetDir);
            PsiPackage p = dir == null ? null : com.intellij.psi.JavaDirectoryService.getInstance().getPackage(dir);
            if (p != null && p.getQualifiedName().equals(pkg)) {
                return dir;
            }
        }
        try {
            return PackageUtil.findOrCreateDirectoryForPackage(project, pkg, null, true);
        } catch (IncorrectOperationException e) {
            LOG.warn("패키지 폴더를 만들지 못함: " + pkg, e);
            setStatus(BootServersBundle.message("utilbench.create.failed", String.valueOf(e.getMessage())), true);
            return null;
        }
    }

    /** 패키지 이름 앞부분마다(a · a.b · a.b.c) 지금 있는 폴더. 새로 만든 폴더를 가려낼 때 쓴다. 인덱싱 중이면 null. */
    private @Nullable Set<VirtualFile> packageDirectories(String pkg) {
        if (DumbService.isDumb(project)) {
            return null;
        }
        Set<VirtualFile> dirs = new java.util.HashSet<>();
        JavaPsiFacade facade = JavaPsiFacade.getInstance(project);
        int dot = 0;
        while (dot >= 0) {
            dot = pkg.indexOf('.', dot + 1);
            PsiPackage p = facade.findPackage(dot < 0 ? pkg : pkg.substring(0, dot));
            if (p != null) {
                for (PsiDirectory d : p.getDirectories()) {
                    dirs.add(d.getVirtualFile());
                }
            }
        }
        return dirs;
    }

    /** 만들지 않기로 했을 때 이번에 새로 생긴 빈 패키지 폴더를 가장 위 것부터 통째로 지운다. 전에 있던 폴더는 건드리지 않는다. */
    private void removeNewDirectories(PsiDirectory dir, @Nullable Set<VirtualFile> before) {
        if (before == null || before.contains(dir.getVirtualFile()) || dir.getChildren().length > 0) {
            return;
        }
        PsiDirectory top = dir;
        PsiDirectory parent = top.getParentDirectory();
        while (parent != null && !before.contains(parent.getVirtualFile()) && parent.getChildren().length == 1 && inPackage(parent)) {
            top = parent;
            parent = top.getParentDirectory();
        }
        PsiDirectory gone = top;
        try {
            WriteCommandAction.writeCommandAction(project).withName(BootServersBundle.message("utilbench.create")).run(gone::delete);
        } catch (IncorrectOperationException e) {
            LOG.warn("새로 만든 패키지 폴더를 지우지 못함: " + gone.getVirtualFile().getPath(), e);
        }
    }

    /** 소스 폴더 아래 패키지 폴더인가(소스 폴더 자체 · 소스 밖은 아님). */
    private static boolean inPackage(PsiDirectory dir) {
        PsiPackage p = com.intellij.psi.JavaDirectoryService.getInstance().getPackage(dir);
        return p != null && !p.getQualifiedName().isEmpty();
    }

    /** 고른 메서드의 import 중 JDK 밖인데 만들 폴더의 모듈(의존 라이브러리 포함)에서 찾지 못한 클래스. 인덱싱 중이면 묻지 않는다. */
    private List<String> missingImports(UtilCatalog.UtilClass cls, PsiDirectory dir) {
        List<String> missing = new ArrayList<>();
        if (cls.library().none() || DumbService.isDumb(project)) {
            return missing;
        }
        JavaPsiFacade facade = JavaPsiFacade.getInstance(project);
        Module module = ModuleUtilCore.findModuleForPsiElement(dir);
        GlobalSearchScope scope = module != null ? GlobalSearchScope.moduleWithDependenciesAndLibrariesScope(module)
                : GlobalSearchScope.allScope(project);
        for (String imp : UtilCatalog.imports(cls, picked.get(cls))) {
            if (!imp.startsWith(JDK_PACKAGE) && !imp.endsWith(".*") && facade.findClass(imp, scope) == null) {
                missing.add(imp);
            }
        }
        return missing;
    }

    /** 영역 하나: 머리줄(왼쪽 west, 오른쪽 east) 아래 밑줄 한 줄, 그 아래 본문. 다른 작업대와 같은 모양이다. */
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

    private static JBLabel label(String text) {
        JBLabel label = new JBLabel(text);
        label.setToolTipText(text);
        label.setForeground(UIUtil.getContextHelpForeground());
        return label;
    }

    private static JBTextArea area() {
        JBTextArea area = new JBTextArea();
        area.setEditable(false);
        area.setFont(JBFont.label());
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setOpaque(false);
        area.setBorder(JBUI.Borders.compound(JBUI.Borders.customLineTop(JBColor.border()), JBUI.Borders.empty(PADDING)));
        return area;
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

    /** 자바 색을 입힌 코드 영역. viewer 면 읽기만 한다(클래스 코드는 체크 · 패키지로만 바뀐다). */
    private EditorTextField editorField(boolean viewer, String placeholder) {
        Document document = EditorFactory.getInstance().createDocument("");
        EditorTextField field = new EditorTextField(document, project, JavaFileType.INSTANCE, viewer, false);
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
                    new LightVirtualFile("코드." + JAVA_EXTENSION, JavaFileType.INSTANCE, "")));
        });
        field.setBorder(JBUI.Borders.empty());
        field.setPlaceholder(placeholder);
        field.setShowPlaceholderWhenFocused(true);
        return field;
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
