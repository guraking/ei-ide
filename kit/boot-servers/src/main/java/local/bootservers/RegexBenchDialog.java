package local.bootservers;

import local.bootservers.ui.ColumnShares;
import local.bootservers.ui.DialogSize;

import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.editor.colors.EditorColors;
import com.intellij.openapi.editor.colors.EditorColorsManager;
import com.intellij.openapi.editor.colors.EditorColorsScheme;
import com.intellij.openapi.editor.colors.EditorFontType;
import com.intellij.openapi.editor.markup.TextAttributes;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.MessageType;
import com.intellij.openapi.ui.popup.Balloon;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.JBColor;
import com.intellij.ui.JBSplitter;
import com.intellij.ui.SearchTextField;
import com.intellij.ui.SimpleListCellRenderer;
import com.intellij.ui.awt.RelativePoint;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTabbedPane;
import com.intellij.ui.components.JBTextArea;
import com.intellij.ui.components.JBTextField;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.NamedColorUtil;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.Action;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import javax.swing.table.DefaultTableModel;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultHighlighter;
import javax.swing.text.Highlighter;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.datatransfer.StringSelection;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Future;

/**
 * 정규식 작업대. 맨 위 「만들기」 탭(자주 쓰는 것 · 질문 따라가기 · 예시로 만들기 · 직접 만들기)에서 패턴을 만들고,
 * JavaScript(프론트) · Java(백엔드) 문법으로 시험한다. 플래그 · 그룹 표 · 바꾸기는 「자세히 보기」 를 켤 때만 보인다.
 * 입력이 바뀌면 DEBOUNCE_MS 뒤 풀 스레드에서 RegexBench 로 계산하고, 가장 마지막 입력의 결과만 화면에 놓는다.
 * 「확인할 글」 은 글 하나가 패턴에 통째로 맞는지 본다. 아래 「코드」 칸은 지금 패턴을 코드에 붙일 글로 보이고 「복사」 로 클립보드에 넣는다.
 * 창 글은 IDE 언어와 상관없이 한국어다(BootServersMessages).
 */
final class RegexBenchDialog extends DialogWrapper {

    private static final Logger LOG = Logger.getInstance(RegexBenchDialog.class);
    private static final int DEBOUNCE_MS = 150;
    private static final long TIMEOUT_MS = 1000;
    // 처음 열 때 창 크기: 화면의 비율(그 뒤 크기는 getDimensionServiceKey 로 기억)
    private static final double WIDTH_SCREEN_RATIO = 0.6;
    private static final double HEIGHT_SCREEN_RATIO = 0.8;
    private static final float TEXT_TABS_SPLIT = 0.3f;
    private static final String SPLIT_KEY = "KingGura.RegexBench.textTabsSplit";
    private static final int SAMPLE_ROWS = 5;
    private static final int RESULT_ROWS = 4;
    private static final int RESULT_MIN_HEIGHT = 120;
    private static final int COPIED_FADE_MS = 1500;
    private static final String FLAVOR_KEY = "KingGura.RegexBench.flavor";
    private static final String DETAILS_KEY = "KingGura.RegexBench.details";
    private static final int PRESET_COLUMNS = 3;
    private static final int MAKE_HEIGHT = 280;
    private static final int PRESET_DESCRIPTION_ROWS = 2;
    // 만들기 탭이 글 전체 패턴을 줄 때 켜는 플래그: 시험 글의 줄마다 따로 맞춘다
    private static final String LINE_FLAGS = "gm";
    // 그 가운데 줄마다 맞추기. 글 안에서 찾는 패턴으로 바뀌면 만들기 탭이 켠 것만 도로 끈다.
    private static final String MULTILINE_FLAG = "m";
    // 그룹 표 칸 수와 처음 칸 폭 비율(일치 · 그룹 · 이름 · 값 · 위치). 칸은 창 폭을 따라 늘고, 사용자가 끈 폭은 WIDTHS_KEY 에 기억한다.
    private static final int COLUMN_COUNT = 5;
    private static final double[] COLUMN_SHARES = {1 / 11.0, 1 / 11.0, 2 / 11.0, 5 / 11.0, 2 / 11.0};
    private static final String WIDTHS_KEY = "KingGura.RegexBench.groupWidths";
    private static final Color SUCCESS = JBColor.namedColor("Label.successForeground", new JBColor(0x208A3C, 0x5FB865));
    private static final Color WARNING = JBColor.namedColor("Label.warningForeground", new JBColor(0xA36200, 0xE0A040));

    private final Project project;
    private final JBTextField aiField = new JBTextField();
    private final JBLabel aiStatus = new JBLabel();
    private final ComboBox<RegexBench.Flavor> flavorBox = new ComboBox<>(RegexBench.Flavor.values());
    /** 만들기 탭이 켠 줄마다 맞추기 플래그(사용자가 직접 켠 것은 들어가지 않는다). */
    private final Set<RegexBench.Flag> autoMultiline = EnumSet.noneOf(RegexBench.Flag.class);
    private final RegexComposer composer = new RegexComposer(this::composed);
    private final RegexWizard wizard = new RegexWizard(this::use);
    private final RegexExamples examples = new RegexExamples(this::use);
    private final JBTabbedPane makeTabs = new JBTabbedPane();
    private final JBLabel flagsLabel = new JBLabel(BootServersBundle.message("regex.flags"));
    private final JPanel flagRow = row();
    private final JBCheckBox detailsBox = new JBCheckBox(BootServersBundle.message("regex.details"));
    private final JBTextField patternField = new JBTextField();
    private final Map<RegexBench.Flag, JBCheckBox> flagBoxes = new EnumMap<>(RegexBench.Flag.class);
    private final JBTextField checkField = new JBTextField();
    private final JBLabel checkResult = new JBLabel();
    private final JBLabel status = new JBLabel();
    private final JBTextArea sampleArea = new JBTextArea(SAMPLE_ROWS, 0);
    private final DefaultTableModel groupModel = new DefaultTableModel(new Object[]{
            BootServersBundle.message("regex.column.match"), BootServersBundle.message("regex.column.group"),
            BootServersBundle.message("regex.column.name"), BootServersBundle.message("regex.column.value"),
            BootServersBundle.message("regex.column.range")}, 0) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };
    private final JBTable groupTable = new JBTable(groupModel);
    private final JBTabbedPane tabs = new JBTabbedPane();
    private final JBTextField replacementField = new JBTextField();
    private final JBLabel replacementHint = new JBLabel();
    private final JBLabel replacementError = new JBLabel();
    private final JBTextArea replacedArea = new JBTextArea(RESULT_ROWS, 0);
    private final JBTextField codeField = new JBTextField();
    private final JButton copyButton = new JButton(BootServersBundle.message("regex.code.copy"));
    private final Timer debounce = new Timer(DEBOUNCE_MS, e -> run());
    private final Highlighter.HighlightPainter matchPainter;
    private final Highlighter.HighlightPainter selectedPainter;

    // 표의 줄마다 [시작, 끝]. 끼지 않은 그룹은 null.
    private final List<int[]> rowRanges = new ArrayList<>();
    private Object selectedHighlight;
    // 입력이 바뀔 때마다 오른다. 계산이 끝났을 때 값이 다르면 그 결과는 버린다.
    private int generation;
    // 돌고 있는 계산. 새 입력이 오면 끊어(스레드 끊기 → RegexBench 가 멈춤) 폭주 패턴이 CPU 를 여럿 잡지 않게 한다.
    private Future<?> running;
    // 만들기 탭이 마지막으로 채운 시험 글. 사용자가 고친 글은 다른 것을 골라도 덮지 않는다.
    private String filledSample = "";
    private final List<RegexBench.Preset> presetList = presets();
    // 고른 프리셋의 이름 · 설명. 긴 설명은 두 줄까지 줄바꿈해 보인다.
    private final JBTextArea presetDescription = new JBTextArea(PRESET_DESCRIPTION_ROWS, 0);
    // 문법 상자가 바뀌기 전 값. 바꿀 글의 이름 그룹 표기를 옮길 때 쓴다.
    private RegexBench.Flavor previousFlavor;

    /** sample 은 시험 글 처음 내용, flavor 가 null 이면 지난번 문법. */
    RegexBenchDialog(Project project, @Nullable RegexBench.Flavor flavor, String sample) {
        super(project, false);
        this.project = project;
        setModal(false);
        setTitle(BootServersBundle.message("regex.title"));
        getCancelAction().putValue(Action.NAME, BootServersBundle.message("regex.close"));
        EditorColorsScheme scheme = EditorColorsManager.getInstance().getGlobalScheme();
        matchPainter = new DefaultHighlighter.DefaultHighlightPainter(matchColor(scheme));
        Color selection = scheme.getColor(EditorColors.SELECTION_BACKGROUND_COLOR);
        selectedPainter = new DefaultHighlighter.DefaultHighlightPainter(selection != null ? selection : sampleArea.getSelectionColor());
        debounce.setRepeats(false);
        flavorBox.setSelectedItem(flavor != null ? flavor : savedFlavor());
        sampleArea.setText(sample);
        init();
        flavorChanged(null);
        // 고른 문자열 없이 열면 첫 프리셋을 채워 바로 결과가 보이게 한다.
        if (sample.isEmpty() && !presetList.isEmpty()) {
            applyPreset(presetList.get(0));
        }
    }

    private static Color matchColor(EditorColorsScheme scheme) {
        TextAttributes attributes = scheme.getAttributes(EditorColors.SEARCH_RESULT_ATTRIBUTES);
        Color color = attributes != null ? attributes.getBackgroundColor() : null;
        return color != null ? color : JBColor.YELLOW;
    }

    private static RegexBench.Flavor savedFlavor() {
        String saved = PropertiesComponent.getInstance().getValue(FLAVOR_KEY, RegexBench.Flavor.JAVA.name());
        for (RegexBench.Flavor flavor : RegexBench.Flavor.values()) {
            if (flavor.name().equals(saved)) {
                return flavor;
            }
        }
        return RegexBench.Flavor.JAVA;
    }

    @Override
    protected @Nullable JComponent createCenterPanel() {
        Font mono = EditorColorsManager.getInstance().getGlobalScheme().getFont(EditorFontType.PLAIN);
        flavorBox.setRenderer(SimpleListCellRenderer.create("", f -> BootServersBundle.message("regex.flavor." + f.name())));
        makeTabs.addTab(BootServersBundle.message("regex.make.presets"), presetsPanel());
        makeTabs.addTab(BootServersBundle.message("regex.make.ask"), wizard.component());
        makeTabs.addTab(BootServersBundle.message("regex.make.examples"), examples.component());
        makeTabs.addTab(BootServersBundle.message("regex.make.compose"), composer.component());
        if (MoaAi.available()) {
            makeTabs.addTab(BootServersBundle.message("regex.make.ai"), aiPanel());
        }

        patternField.setFont(mono);
        patternField.getEmptyText().setText(BootServersBundle.message("regex.pattern.empty"));
        JBLabel patternHint = new JBLabel(BootServersBundle.message("regex.pattern.hint"));
        patternHint.setForeground(NamedColorUtil.getInactiveTextColor());

        for (RegexBench.Flag flag : RegexBench.Flag.values()) {
            JBCheckBox box = new JBCheckBox(BootServersBundle.message("regex.flag." + flag.name()));
            box.setToolTipText(flag.label);
            box.addActionListener(e -> changed());
            flagBoxes.put(flag, box);
            flagRow.add(box);
        }

        checkField.getEmptyText().setText(BootServersBundle.message("regex.check.empty"));
        // 확인할 글 칸은 줄 폭을 다 쓰고 결과는 오른쪽에 붙인다
        JPanel checkRow = new JPanel(new BorderLayout(JBUI.scale(UIUtil.DEFAULT_HGAP), 0));
        checkRow.add(checkField, BorderLayout.CENTER);
        checkRow.add(checkResult, BorderLayout.EAST);

        detailsBox.setSelected(PropertiesComponent.getInstance().getBoolean(DETAILS_KEY, false));
        detailsBox.addActionListener(e -> showDetails());
        JPanel statusRow = new JPanel(new BorderLayout(JBUI.scale(UIUtil.DEFAULT_HGAP), 0));
        statusRow.add(status, BorderLayout.CENTER);
        statusRow.add(detailsBox, BorderLayout.EAST);

        JPanel top = FormBuilder.createFormBuilder()
                .addComponent(makeTabs)
                .addLabeledComponent(BootServersBundle.message("regex.flavor"), flavorBox)
                .addLabeledComponent(BootServersBundle.message("regex.pattern"), patternField)
                .addComponentToRightColumn(patternHint)
                .addLabeledComponent(flagsLabel, flagRow)
                .addLabeledComponent(BootServersBundle.message("regex.check"), checkRow)
                .addComponent(statusRow)
                .getPanel();

        sampleArea.setFont(mono);
        JPanel samplePanel = new JPanel(new BorderLayout(0, JBUI.scale(UIUtil.DEFAULT_VGAP)));
        samplePanel.add(new JBLabel(BootServersBundle.message("regex.sample")), BorderLayout.NORTH);
        samplePanel.add(new JBScrollPane(sampleArea), BorderLayout.CENTER);

        groupTable.getEmptyText().setText(BootServersBundle.message("regex.groups.empty"));
        ColumnShares.remember(groupTable, WIDTHS_KEY, COLUMN_SHARES);
        groupTable.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                showSelectedRow();
            }
        });
        replacementField.setFont(mono);
        replacementHint.setForeground(NamedColorUtil.getInactiveTextColor());
        replacementHint.setAllowAutoWrapping(true);
        replacementError.setForeground(NamedColorUtil.getErrorForeground());
        replacedArea.setFont(mono);
        replacedArea.setEditable(false);
        JPanel replacePanel = FormBuilder.createFormBuilder()
                .addLabeledComponent(BootServersBundle.message("regex.replacement"), replacementField)
                .addComponentToRightColumn(replacementHint)
                .addComponentToRightColumn(replacementError)
                .addLabeledComponentFillVertically(BootServersBundle.message("regex.replaced"), resultScroll(replacedArea))
                .getPanel();
        tabs.addTab(BootServersBundle.message("regex.tab.groups"), resultScroll(groupTable));
        tabs.addTab(BootServersBundle.message("regex.tab.replace"), replacePanel);

        // 시험 글 · 결과 탭 사이는 끌 수 있는 분할선이고 비율을 기억한다
        JBSplitter split = new JBSplitter(true, SPLIT_KEY, TEXT_TABS_SPLIT);
        split.setFirstComponent(samplePanel);
        split.setSecondComponent(tabs);

        codeField.setFont(mono);
        codeField.setEditable(false);
        copyButton.addActionListener(e -> copyCode());
        JPanel codeRow = new JPanel(new BorderLayout(JBUI.scale(UIUtil.DEFAULT_HGAP), 0));
        codeRow.add(new JBLabel(BootServersBundle.message("regex.code")), BorderLayout.WEST);
        codeRow.add(codeField, BorderLayout.CENTER);
        codeRow.add(copyButton, BorderLayout.EAST);

        flavorBox.addActionListener(e -> flavorChanged(previousFlavor));
        patternField.getDocument().addDocumentListener(listener(this::changed));
        checkField.getDocument().addDocumentListener(listener(this::changed));
        sampleArea.getDocument().addDocumentListener(listener(this::changed));
        replacementField.getDocument().addDocumentListener(listener(this::changed));

        JPanel panel = new JPanel(new BorderLayout(0, JBUI.scale(UIUtil.DEFAULT_VGAP)));
        panel.add(top, BorderLayout.NORTH);
        panel.add(split, BorderLayout.CENTER);
        panel.add(codeRow, BorderLayout.SOUTH);
        panel.setPreferredSize(DialogSize.ofScreen(WIDTH_SCREEN_RATIO, HEIGHT_SCREEN_RATIO));
        showDetails();
        return panel;
    }

    /** 분류 하나의 화면 조각: 레이블, 단추 격자, 그 분류의 단추와 단추마다의 찾기용 소문자 문자열. */
    private record PresetGroup(JBLabel label, JPanel grid, List<JButton> buttons, List<String> haystacks) {
    }

    /**
     * 자주 쓰는 정규식을 분류마다 단추로. 누르면 패턴 · 플래그 · 바꿀 문자열 · 예시 문자열을 채우고 아래에 설명을 보인다.
     * 위 찾기 필드에 단어를 치면 이름 · 패턴 · 설명 · 분류에 그 단어가 모두 든 단추만 남는다.
     */
    private JComponent presetsPanel() {
        Map<String, List<RegexBench.Preset>> byCategory = new LinkedHashMap<>();
        for (RegexBench.Preset preset : presetList) {
            byCategory.computeIfAbsent(preset.category(), k -> new ArrayList<>()).add(preset);
        }
        FormBuilder form = FormBuilder.createFormBuilder();
        List<PresetGroup> groups = new ArrayList<>();
        for (Map.Entry<String, List<RegexBench.Preset>> e : byCategory.entrySet()) {
            JPanel grid = new JPanel(new GridLayout(0, PRESET_COLUMNS, JBUI.scale(UIUtil.DEFAULT_HGAP), JBUI.scale(UIUtil.DEFAULT_VGAP)));
            List<JButton> buttons = new ArrayList<>();
            List<String> haystacks = new ArrayList<>();
            for (RegexBench.Preset preset : e.getValue()) {
                JButton button = new JButton(preset.name());
                button.setToolTipText(preset.name() + "  " + preset.pattern() + (preset.description().isEmpty() ? "" : "  —  " + preset.description()));
                button.addActionListener(event -> applyPreset(preset));
                grid.add(button);
                buttons.add(button);
                haystacks.add((preset.category() + " " + preset.name() + " " + preset.pattern() + " " + preset.description()).toLowerCase(Locale.ROOT));
            }
            JBLabel label = new JBLabel(e.getKey());
            form.addLabeledComponent(label, grid, true);
            groups.add(new PresetGroup(label, grid, buttons, haystacks));
        }
        // 높이만 정하고 폭은 창을 따른다
        JBScrollPane scroll = new JBScrollPane(form.getPanel()) {
            @Override
            public Dimension getPreferredSize() {
                return new Dimension(super.getPreferredSize().width, JBUI.scale(MAKE_HEIGHT));
            }
        };
        scroll.setBorder(JBUI.Borders.empty());
        SearchTextField search = new SearchTextField(false);
        search.getTextEditor().getEmptyText().setText(BootServersBundle.message("regex.presets.search"));
        search.addDocumentListener(new DocumentAdapter() {
            @Override
            protected void textChanged(@NotNull DocumentEvent e) {
                filterPresets(groups, search.getText());
            }
        });
        presetDescription.setText(BootServersBundle.message("regex.presets.intro", presetList.size()));
        presetDescription.setEditable(false);
        presetDescription.setLineWrap(true);
        presetDescription.setWrapStyleWord(true);
        presetDescription.setOpaque(false);
        presetDescription.setFont(UIUtil.getLabelFont());
        JPanel panel = new JPanel(new BorderLayout(0, JBUI.scale(UIUtil.DEFAULT_VGAP)));
        panel.add(search, BorderLayout.NORTH);
        panel.add(scroll, BorderLayout.CENTER);
        panel.add(presetDescription, BorderLayout.SOUTH);
        return panel;
    }

    /** 찾는 단어(띄어 쓴 것 모두, 대소문자 무시)가 든 단추만 격자에 다시 넣고, 남는 단추가 없는 분류는 숨긴다. */
    private static void filterPresets(List<PresetGroup> groups, String text) {
        String[] words = text.strip().toLowerCase(Locale.ROOT).split("\\s+");
        for (PresetGroup g : groups) {
            g.grid().removeAll();
            for (int i = 0; i < g.buttons().size(); i++) {
                boolean all = true;
                for (String w : words) {
                    if (!w.isEmpty() && !g.haystacks().get(i).contains(w)) {
                        all = false;
                        break;
                    }
                }
                if (all) {
                    g.grid().add(g.buttons().get(i));
                }
            }
            boolean any = g.grid().getComponentCount() > 0;
            g.label().setVisible(any);
            g.grid().setVisible(any);
            g.grid().revalidate();
            g.grid().repaint();
        }
    }

    /** 「AI 로 만들기」: 말로 적으면 이 PC 의 AI 가 정규식을 만든다. 시험 글에서 문법 오류 · 0개면 결과를 알려 한 번 더 만들게 한다. */
    private JComponent aiPanel() {
        aiField.getEmptyText().setText(BootServersBundle.message("regex.ai.empty"));
        aiField.addActionListener(e -> aiMake());
        JButton make = new JButton(BootServersBundle.message("regex.ai.make"));
        make.addActionListener(e -> aiMake());
        JPanel buttonRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        buttonRow.add(make);
        JBLabel hint = new JBLabel(BootServersBundle.message("regex.ai.hint"));
        hint.setForeground(NamedColorUtil.getInactiveTextColor());
        hint.setAllowAutoWrapping(true);
        JPanel form = FormBuilder.createFormBuilder()
                .addLabeledComponent(BootServersBundle.message("regex.ai.want"), aiField)
                .addComponentToRightColumn(hint)
                .addComponentToRightColumn(buttonRow)
                .addComponentToRightColumn(aiStatus)
                .getPanel();
        JPanel panel = new JPanel(new BorderLayout());
        panel.setBorder(JBUI.Borders.empty(UIUtil.DEFAULT_VGAP, UIUtil.DEFAULT_HGAP));
        panel.add(form, BorderLayout.NORTH);
        return panel;
    }

    private void aiMake() {
        String want = aiField.getText();
        if (want.isBlank()) {
            showAiStatus(BootServersBundle.message("regex.ai.need"), true);
            return;
        }
        String flavor = BootServersBundle.message("regex.flavor." + flavor().name());
        String sample = sampleArea.getText();
        String title = BootServersBundle.message("regex.ai.progress");
        String answer = MoaAi.ask(project, title, MoaAiText.REGEX_SYSTEM, MoaAiText.regexQuestion(want, flavor, sample, null, null));
        if (answer == null) {
            // 취소했거나 엔진 오류(알림은 이미 떴다)
            return;
        }
        String pattern = MoaAiText.regex(answer);
        if (pattern == null) {
            showAiStatus(BootServersBundle.message("regex.ai.none"), true);
            return;
        }
        String problem = aiProblem(pattern, sample);
        if (problem != null) {
            String again = MoaAiText.regex(MoaAi.ask(project, title, MoaAiText.REGEX_SYSTEM, MoaAiText.regexQuestion(want, flavor, sample, pattern, problem)));
            if (again != null) {
                pattern = again;
                problem = aiProblem(pattern, sample);
            }
        }
        use(pattern, false, null);
        showAiStatus(problem == null ? BootServersBundle.message("regex.ai.done") : BootServersBundle.message("regex.ai.still", problem), problem != null);
    }

    /** 지금 문법 · 플래그로 시험 글에 돌려 본 결과. 괜찮으면 null. */
    private @Nullable String aiProblem(String pattern, String sample) {
        RegexBench.Result r = RegexBench.run(flavor(), pattern, flags(), sample, "", TIMEOUT_MS);
        String error = switch (r.problem()) {
            case SYNTAX -> BootServersBundle.message("regex.ai.syntax", r.detail());
            case TIMEOUT, TOO_DEEP -> BootServersBundle.message("regex.ai.slow");
            default -> null;
        };
        return MoaAiText.regexProblem(error, r.matches().size(), sample.isBlank());
    }

    private void showAiStatus(String text, boolean warn) {
        aiStatus.setText(text);
        aiStatus.setForeground(warn ? WARNING : SUCCESS);
    }

    /** 플래그 · 그룹 표 · 바꾸기는 「자세히 보기」 일 때만. 선택은 다음에 열 때도 이어진다. */
    private void showDetails() {
        boolean details = detailsBox.isSelected();
        flagsLabel.setVisible(details);
        flagRow.setVisible(details);
        tabs.setVisible(details);
        PropertiesComponent.getInstance().setValue(DETAILS_KEY, details, false);
    }

    /** 만들기 탭이 만든 패턴을 넣는 곳. */
    interface Use {
        /** lines 면 글 전체 패턴이라 줄마다 맞추는 플래그를 켠다. sample 이 null 이 아니면 시험 글로 채운다(사용자가 고친 글은 덮지 않음). */
        void use(String pattern, boolean lines, @Nullable String sample);
    }

    private void use(String pattern, boolean lines, @Nullable String sample) {
        if (lines) {
            Set<RegexBench.Flag> flags = RegexBench.flagsOf(LINE_FLAGS);
            Set<RegexBench.Flag> multiline = RegexBench.flagsOf(MULTILINE_FLAG);
            for (Map.Entry<RegexBench.Flag, JBCheckBox> e : flagBoxes.entrySet()) {
                if (flags.contains(e.getKey())) {
                    if (!e.getValue().isSelected() && multiline.contains(e.getKey())) {
                        autoMultiline.add(e.getKey());
                    }
                    e.getValue().setSelected(true);
                }
            }
        } else {
            for (RegexBench.Flag flag : autoMultiline) {
                flagBoxes.get(flag).setSelected(false);
            }
            autoMultiline.clear();
        }
        patternField.setText(pattern);
        if (sample != null) {
            fillSample(sample);
        }
        changed();
    }

    private void fillSample(String sample) {
        String current = sampleArea.getText();
        if (current.isEmpty() || current.equals(filledSample)) {
            sampleArea.setText(sample);
            filledSample = sample;
        }
        sampleArea.setCaretPosition(0);
    }

    /** 결과 칸은 창이 낮아져도 RESULT_ROWS 줄은 보이게 최소 높이를 둔다. */
    private static JBScrollPane resultScroll(JComponent view) {
        JBScrollPane scroll = new JBScrollPane(view);
        scroll.setMinimumSize(JBUI.size(0, RESULT_MIN_HEIGHT));
        return scroll;
    }

    private static List<RegexBench.Preset> presets() {
        try {
            return RegexBench.loadPresets();
        } catch (RuntimeException e) {
            LOG.warn("자주 쓰는 정규식을 읽지 못했습니다", e);
            return List.of();
        }
    }

    private static JPanel row(JComponent... components) {
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(UIUtil.DEFAULT_HGAP), 0));
        for (JComponent c : components) {
            row.add(c);
        }
        return row;
    }

    private static DocumentAdapter listener(Runnable onChange) {
        return new DocumentAdapter() {
            @Override
            protected void textChanged(@NotNull DocumentEvent e) {
                onChange.run();
            }
        };
    }

    @Override
    protected Action @NotNull [] createActions() {
        return new Action[]{getCancelAction()};
    }

    @Override
    protected @Nullable String getDimensionServiceKey() {
        // 판마다 기본 크기를 바꿀 때 이름을 바꿔 지난 크기 기억을 버린다
        return "KingGura.RegexBench.4";
    }

    @Override
    public @Nullable JComponent getPreferredFocusedComponent() {
        return patternField;
    }

    @Override
    protected void dispose() {
        debounce.stop();
        cancelRunning();
        super.dispose();
    }

    /** 조합이 바뀌었다. 고칠 점이 없고 비어 있지 않으면 패턴 칸을 조합 결과로 바꾼다. */
    private void composed() {
        String pattern = composer.pattern();
        if (pattern != null && !composer.isEmpty() && !pattern.equals(patternField.getText())) {
            patternField.setText(pattern);
        }
    }

    private RegexBench.Flavor flavor() {
        RegexBench.Flavor flavor = (RegexBench.Flavor) flavorBox.getSelectedItem();
        return flavor != null ? flavor : RegexBench.Flavor.JAVA;
    }

    /** 문법에 맞는 플래그만 보이고, 바꿀 글의 이름 그룹 표기를 새 문법으로 옮긴다. */
    private void flavorChanged(@Nullable RegexBench.Flavor previous) {
        RegexBench.Flavor flavor = flavor();
        for (Map.Entry<RegexBench.Flag, JBCheckBox> e : flagBoxes.entrySet()) {
            e.getValue().setVisible(e.getKey().flavor == flavor);
        }
        if (previous != null && previous != flavor) {
            replacementField.setText(RegexBench.convertReplacement(flavor, replacementField.getText()));
        }
        previousFlavor = flavor;
        replacementHint.setText(BootServersBundle.message("regex.replacement.hint." + flavor.name()));
        PropertiesComponent.getInstance().setValue(FLAVOR_KEY, flavor.name());
        changed();
    }

    private void applyPreset(RegexBench.Preset preset) {
        Set<RegexBench.Flag> flags = RegexBench.flagsOf(preset.flags());
        autoMultiline.clear();
        for (Map.Entry<RegexBench.Flag, JBCheckBox> e : flagBoxes.entrySet()) {
            e.getValue().setSelected(flags.contains(e.getKey()));
        }
        patternField.setText(preset.pattern());
        replacementField.setText(RegexBench.convertReplacement(flavor(), preset.replacement()));
        fillSample(preset.sample());
        String described = preset.description().isEmpty() ? preset.name() : preset.name() + "  —  " + preset.description();
        presetDescription.setText(described);
        presetDescription.setCaretPosition(0);
        // 바꿀 글이 있는 것은 바꾸기 결과를 보여야 뜻이 있다
        if (!preset.replacement().isEmpty()) {
            detailsBox.setSelected(true);
            showDetails();
            tabs.setSelectedIndex(1);
        }
    }

    private Set<RegexBench.Flag> flags() {
        Set<RegexBench.Flag> flags = EnumSet.noneOf(RegexBench.Flag.class);
        RegexBench.Flavor flavor = flavor();
        for (Map.Entry<RegexBench.Flag, JBCheckBox> e : flagBoxes.entrySet()) {
            if (e.getKey().flavor == flavor && e.getValue().isSelected()) {
                flags.add(e.getKey());
            }
        }
        return flags;
    }

    /** 입력이 바뀌었다. 코드 칸은 바로, 일치 계산은 DEBOUNCE_MS 뒤. */
    private void changed() {
        generation++;
        codeField.setText(RegexBench.toCode(flavor(), patternField.getText(), flags()));
        debounce.restart();
    }

    private void cancelRunning() {
        if (running != null) {
            running.cancel(true);
            running = null;
        }
    }

    private void run() {
        cancelRunning();
        String pattern = patternField.getText();
        if (pattern.isEmpty()) {
            clearResult();
            checkResult.setText("");
            status.setForeground(NamedColorUtil.getInactiveTextColor());
            status.setText(BootServersBundle.message("regex.status.empty"));
            return;
        }
        int mine = generation;
        RegexBench.Flavor flavor = flavor();
        Set<RegexBench.Flag> flags = flags();
        String text = sampleArea.getText();
        String replacement = replacementField.getText();
        String input = checkField.getText();
        running = ApplicationManager.getApplication().executeOnPooledThread(() -> {
            RegexBench.Result result;
            RegexBench.Check check;
            try {
                result = RegexBench.run(flavor, pattern, flags, text, replacement, TIMEOUT_MS);
                check = input.isEmpty() ? null : RegexBench.check(flavor, pattern, flags, input, TIMEOUT_MS);
            } catch (RuntimeException e) {
                // 풀 스레드는 예외를 삼키므로 여기서 기록한다
                LOG.warn("정규식 계산 실패: " + pattern, e);
                return;
            }
            ApplicationManager.getApplication().invokeLater(() -> {
                if (mine == generation && !isDisposed()) {
                    show(result);
                    showCheck(check);
                }
            }, ModalityState.any());
        });
    }

    /** 확인할 글 결과. 칸이 비었으면 null. 패턴 오류 · 시간 넘김은 위 상태 줄이 알리므로 여기서는 비운다. */
    private void showCheck(@Nullable RegexBench.Check check) {
        if (check == null || check.verdict() == null) {
            checkResult.setText("");
            return;
        }
        switch (check.verdict()) {
            case FULL -> {
                checkResult.setForeground(SUCCESS);
                checkResult.setText(BootServersBundle.message("regex.check.full"));
            }
            case PARTIAL -> {
                checkResult.setForeground(WARNING);
                checkResult.setText(BootServersBundle.message("regex.check.partial", check.part()));
            }
            case NONE -> {
                checkResult.setForeground(NamedColorUtil.getErrorForeground());
                checkResult.setText(BootServersBundle.message("regex.check.none"));
            }
        }
    }

    private void clearResult() {
        sampleArea.getHighlighter().removeAllHighlights();
        selectedHighlight = null;
        groupModel.setRowCount(0);
        rowRanges.clear();
        replacedArea.setText("");
        replacementError.setText("");
        tabs.setTitleAt(0, BootServersBundle.message("regex.tab.groups"));
    }

    private void show(RegexBench.Result result) {
        clearResult();
        status.setForeground(UIUtil.getLabelForeground());
        switch (result.problem()) {
            case SYNTAX -> {
                status.setForeground(NamedColorUtil.getErrorForeground());
                status.setText(result.errorIndex() >= 0
                        ? BootServersBundle.message("regex.status.syntax.at", result.detail(), result.errorIndex() + 1)
                        : BootServersBundle.message("regex.status.syntax", result.detail()));
                return;
            }
            case TIMEOUT -> {
                status.setForeground(NamedColorUtil.getErrorForeground());
                status.setText(BootServersBundle.message("regex.status.timeout", TIMEOUT_MS / 1000.0));
                return;
            }
            case TOO_DEEP -> {
                status.setForeground(NamedColorUtil.getErrorForeground());
                status.setText(BootServersBundle.message("regex.status.deep"));
                return;
            }
            case REPLACEMENT -> replacementError.setText(BootServersBundle.message("regex.replacement.error", result.detail()));
            case NONE -> replacedArea.setText(result.replaced());
        }
        List<RegexBench.Match> matches = result.matches();
        status.setText(matches.isEmpty() ? BootServersBundle.message("regex.status.none")
                : result.truncated() ? BootServersBundle.message("regex.status.truncated", matches.size())
                : BootServersBundle.message("regex.status.count", matches.size()));
        Highlighter highlighter = sampleArea.getHighlighter();
        for (int i = 0; i < matches.size(); i++) {
            RegexBench.Match match = matches.get(i);
            try {
                highlighter.addHighlight(match.start(), match.end(), matchPainter);
            } catch (BadLocationException e) {
                // 계산 뒤 글이 바뀌면 generation 이 달라 여기 오지 않는다
                LOG.warn(e);
            }
            for (RegexBench.Group group : match.groups()) {
                Object[] row = new Object[COLUMN_COUNT];
                row[0] = i + 1;
                row[1] = group.index();
                row[2] = group.index() == 0 ? BootServersBundle.message("regex.group.whole") : group.name() != null ? group.name() : "";
                row[3] = group.value() != null ? group.value() : BootServersBundle.message("regex.group.unmatched");
                row[4] = group.start() >= 0 ? BootServersBundle.message("regex.group.range", group.start(), group.end()) : "";
                groupModel.addRow(row);
                rowRanges.add(group.start() >= 0 ? new int[]{group.start(), group.end()} : null);
            }
        }
        tabs.setTitleAt(0, BootServersBundle.message("regex.tab.groups.count", groupModel.getRowCount()));
    }

    /** 표에서 고른 줄의 범위를 시험 글에 다른 색으로 칠하고 그 자리로 굴린다. */
    private void showSelectedRow() {
        Highlighter highlighter = sampleArea.getHighlighter();
        if (selectedHighlight != null) {
            highlighter.removeHighlight(selectedHighlight);
            selectedHighlight = null;
        }
        int row = groupTable.getSelectedRow();
        if (row < 0 || row >= rowRanges.size() || rowRanges.get(row) == null) {
            return;
        }
        int[] range = rowRanges.get(row);
        try {
            selectedHighlight = highlighter.addHighlight(range[0], range[1], selectedPainter);
            Rectangle at = sampleArea.modelToView2D(range[0]).getBounds();
            sampleArea.scrollRectToVisible(at);
        } catch (BadLocationException e) {
            LOG.warn(e);
        }
    }

    private void copyCode() {
        CopyPasteManager.getInstance().setContents(new StringSelection(codeField.getText()));
        JBPopupFactory.getInstance()
                .createHtmlTextBalloonBuilder(BootServersBundle.message("regex.code.copied"), MessageType.INFO, null)
                .setFadeoutTime(COPIED_FADE_MS)
                .createBalloon()
                .show(new RelativePoint(copyButton, new Point(copyButton.getWidth() / 2, 0)), Balloon.Position.above);
    }
}
