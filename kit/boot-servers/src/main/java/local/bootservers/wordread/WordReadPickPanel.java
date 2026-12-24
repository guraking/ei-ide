package local.bootservers.wordread;

import local.bootservers.BootServersBundle;
import local.bootservers.wordread.WordReadPick.Found;
import local.bootservers.wordread.WordReadPick.Mode;
import local.bootservers.wordread.WordReadPick.Spec;
import local.bootservers.wordread.WordReadPick.TimeSpot;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.TextFieldWithBrowseButton;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.EditorTextField;
import com.intellij.ui.JBColor;
import com.intellij.ui.JBIntSpinner;
import com.intellij.ui.ScrollPaneFactory;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBTextArea;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.Alarm;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.event.DocumentEvent;
import javax.swing.text.JTextComponent;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.datatransfer.StringSelection;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 「내 파일로 보기」 탭. 파일을 고르거나 붙여 넣고 날짜 범위 · 단어 · 읽을 것을 정하면 결과와 같은 일을 하는 자바 코드가 저절로 나온다.
 * 조건을 바꿀 때마다 WAIT_MS 뒤에 풀 스레드에서 다시 읽고, 읽는 중이던 것은 그만둔다.
 */
final class WordReadPickPanel {

    private static final Logger LOG = Logger.getInstance(WordReadPickPanel.class);
    private static final int WAIT_MS = 300;
    private static final float FORM_SPLIT = 0.36f;
    private static final float SOURCE_SPLIT = 0.6f;
    private static final float RESULT_SPLIT = 0.45f;
    private static final int PREVIEW_LINES = 200;
    /** 화면에 보이는 한 줄 길이. 복사는 줄 전체를 한다. */
    private static final int SHOWN_CHARS = 2000;
    private static final int MAX_AROUND = 1000;
    private static final int DEFAULT_AROUND = 2;
    private static final String GZIP = ".gz";
    private static final String PASTED_NAME = "app.log";
    private static final String DEFAULT_KEYS = "partNo= | qty=";
    private static final String DEFAULT_SAMPLE = """
            2026-12-24 01:59:58.120 INFO  [batch-1] c.e.PartBatch - 배치 시작 name=재고수신
            2026-12-24 02:00:01.004 INFO  [batch-1] c.e.PartBatch - 수신 partNo=BRK-1001, qty=120, plant=P100
            2026-12-24 02:00:03.551 ERROR [batch-1] c.e.PartBatch - 저장 실패 partNo=FLT-20, qty=35, plant=P100
            java.sql.SQLException: ORA-00001: unique constraint violated
                at com.example.PartDao.insert(PartDao.java:42)
            2026-12-24 02:00:04.310 INFO  [batch-1] c.e.PartBatch - 수신 partNo=PAD-3, qty=8, plant=P200
            2026-12-24 02:00:09.870 INFO  [batch-1] c.e.PartBatch - 배치 종료 name=재고수신
            """;

    private enum End { COMMA, SPACE, LINE, WORD }

    /** 읽은 결과 한 벌. preview 는 파일 앞부분(붙여 넣은 텍스트면 null). */
    private record Loaded(@Nullable String preview, @Nullable TimeSpot spot, @Nullable Found found, @Nullable String code, @Nullable String error) {
    }

    /** 화면에서 읽은 값. 풀 스레드에서는 이것만 본다. */
    private record Input(String path, String pasted, @Nullable String charset, String from, String to, List<String> words, boolean all, List<String> not,
                         boolean ignoreCase, Mode mode, List<String> keys, @Nullable String end, int before, int after, String start, String finish) {
    }

    private final Alarm alarm;
    private final AtomicInteger turn = new AtomicInteger();
    private final TextFieldWithBrowseButton file = new TextFieldWithBrowseButton();
    private final ComboBox<String> charset = combo("wordread.pick.charset.auto", "wordread.pick.charset.utf8", "wordread.pick.charset.ms949");
    private final JBTextField from = field("wordread.pick.from.empty");
    private final JBTextField to = field("wordread.pick.to.empty");
    private final JBLabel spotLabel = new JBLabel();
    private final JBTextField words = field("wordread.pick.words.empty");
    private final JBCheckBox all = new JBCheckBox(BootServersBundle.message("wordread.pick.all"));
    private final JBTextField not = field("wordread.pick.not.empty");
    private final JBCheckBox ignoreCase = new JBCheckBox(BootServersBundle.message("wordread.pick.ignore.case"));
    private final ComboBox<String> mode = combo("wordread.pick.mode.lines", "wordread.pick.mode.values", "wordread.pick.mode.around",
            "wordread.pick.mode.section", "wordread.pick.mode.entry");
    private final JBTextField keys = field("wordread.pick.keys.empty");
    private final ComboBox<String> end = combo("wordread.pick.end.comma", "wordread.pick.end.space", "wordread.pick.end.line", "wordread.pick.end.word");
    private final JBTextField endWord = field("wordread.pick.end.word.empty");
    private final JBIntSpinner before = new JBIntSpinner(DEFAULT_AROUND, 0, MAX_AROUND);
    private final JBIntSpinner after = new JBIntSpinner(DEFAULT_AROUND, 0, MAX_AROUND);
    private final JBTextField start = field("wordread.pick.start.empty");
    private final JBTextField finish = field("wordread.pick.finish.empty");
    private final Map<Mode, List<JComponent>> rows = new EnumMap<>(Mode.class);
    private final List<JComponent> endWordRow = new ArrayList<>();
    private final JBTextArea source = WordReadBenchDialog.textArea(WordReadBenchDialog.editorFont(), true);
    private final JBLabel sourceTitle = WordReadBenchDialog.label("");
    private final JBTextArea result = WordReadBenchDialog.textArea(WordReadBenchDialog.editorFont(), false);
    private final JBCheckBox numbered = new JBCheckBox(BootServersBundle.message("wordread.pick.numbered"), true);
    private final EditorTextField code;
    private final JBLabel status = new JBLabel();
    private final JComponent component;
    /** 파일을 고른 동안 잠시 치워 둔 붙여 넣은 텍스트. */
    private String pasted = DEFAULT_SAMPLE;
    private boolean previewing;
    private boolean filling;
    private @Nullable Found found;

    WordReadPickPanel(Project project, Disposable parent) {
        alarm = new Alarm(Alarm.ThreadToUse.SWING_THREAD, parent);
        com.intellij.openapi.util.Disposer.register(parent, turn::incrementAndGet);
        code = WordReadBenchDialog.javaField(project);
        file.addBrowseFolderListener(project, FileChooserDescriptorFactory.createSingleFileDescriptor()
                .withTitle(BootServersBundle.message("wordread.pick.file.chooser")));
        ((JBTextField) file.getTextField()).getEmptyText().setText(BootServersBundle.message("wordread.pick.file.empty"));
        component = build();
        source.setText(DEFAULT_SAMPLE);
        source.setCaretPosition(0);
        keys.setText(DEFAULT_KEYS);
        mode.setSelectedIndex(Mode.VALUES.ordinal());
        listen();
        showRows();
        refresh();
    }

    JComponent component() {
        return component;
    }

    String code() {
        return code.getText();
    }

    /** text 는 붙여 넣은 텍스트로, path 는 파일로 담는다(둘 중 하나만 준다). 단어 없이 줄 전체가 보이게 「단어가 있는 줄」 로 둔다. */
    void fill(@Nullable String text, @Nullable String path) {
        filling = true;
        try {
            keys.setText("");
            mode.setSelectedIndex(Mode.LINES.ordinal());
            if (text != null) {
                pasted = text;
                source.setText(text);
                source.setCaretPosition(0);
            }
            if (path != null) {
                file.setText(path);
            }
        } finally {
            filling = false;
        }
        showRows();
        refresh();
    }

    void setStatus(String text, Color color) {
        status.setForeground(color);
        status.setText(WordReadBenchDialog.wrapped(text));
    }

    private JComponent build() {
        FormBuilder form = FormBuilder.createFormBuilder();
        row(form, "wordread.pick.file", file, null);
        row(form, "wordread.pick.charset", charset, null);
        row(form, "wordread.pick.from", from, null);
        row(form, "wordread.pick.to", to, null);
        spotLabel.setForeground(UIUtil.getContextHelpForeground());
        spotLabel.setAllowAutoWrapping(true);
        form.addLabeledComponent("", spotLabel);
        row(form, "wordread.pick.words", words, null);
        form.addLabeledComponent("", all);
        row(form, "wordread.pick.not", not, null);
        form.addLabeledComponent("", ignoreCase);
        row(form, "wordread.pick.mode", mode, null);
        row(form, "wordread.pick.keys", keys, rowsOf(Mode.VALUES));
        row(form, "wordread.pick.end", end, rowsOf(Mode.VALUES));
        row(form, "wordread.pick.end.word.label", endWord, endWordRow);
        row(form, "wordread.pick.before", before, rowsOf(Mode.AROUND));
        row(form, "wordread.pick.after", after, rowsOf(Mode.AROUND));
        row(form, "wordread.pick.start", start, rowsOf(Mode.SECTION));
        row(form, "wordread.pick.finish", finish, rowsOf(Mode.SECTION));
        JPanel formPanel = form.addComponentFillVertically(new JPanel(), 0).getPanel();
        formPanel.setBorder(JBUI.Borders.empty(WordReadBenchDialog.PADDING));
        JPanel formScrollBody = new WidthPanel(formPanel);
        source.getEmptyText().setText(BootServersBundle.message("wordread.pick.source.empty"));
        JComponent sourceColumn = WordReadBenchDialog.column(sourceTitle, null, ScrollPaneFactory.createScrollPane(source, true));
        JComponent left = WordReadBenchDialog.splitter(true, SOURCE_SPLIT, "sourceSplit",
                WordReadBenchDialog.column(WordReadBenchDialog.label(BootServersBundle.message("wordread.pick.title")), null,
                        ScrollPaneFactory.createScrollPane(formScrollBody, true)), sourceColumn);

        result.getEmptyText().setText(BootServersBundle.message("wordread.pick.result.empty"));
        JPanel tools = new JPanel(new BorderLayout(JBUI.scale(WordReadBenchDialog.PADDING), 0));
        tools.add(numbered, BorderLayout.WEST);
        tools.add(new ActionLink(BootServersBundle.message("wordread.pick.copy.result"), e -> {
            copyResult();
        }), BorderLayout.EAST);
        status.setAllowAutoWrapping(true);
        status.setBorder(JBUI.Borders.compound(JBUI.Borders.customLineTop(JBColor.border()), JBUI.Borders.empty(WordReadBenchDialog.PADDING)));
        JPanel resultBody = new JPanel(new BorderLayout());
        resultBody.add(ScrollPaneFactory.createScrollPane(result, true), BorderLayout.CENTER);
        resultBody.add(status, BorderLayout.SOUTH);
        JComponent right = WordReadBenchDialog.splitter(true, RESULT_SPLIT, "pickResultSplit",
                WordReadBenchDialog.column(WordReadBenchDialog.label(BootServersBundle.message("wordread.result")), tools, resultBody),
                WordReadBenchDialog.column(WordReadBenchDialog.label(BootServersBundle.message("wordread.pick.code")), null, code));
        return WordReadBenchDialog.splitter(false, FORM_SPLIT, "pickSplit", left, right);
    }

    /** 스크롤 안에서 폭은 화면에 맞추고 높이만 넘친다. */
    private static final class WidthPanel extends JPanel implements javax.swing.Scrollable {
        WidthPanel(JComponent body) {
            super(new BorderLayout());
            add(body, BorderLayout.CENTER);
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(java.awt.Rectangle visible, int orientation, int direction) {
            return JBUI.scale(16);
        }

        @Override
        public int getScrollableBlockIncrement(java.awt.Rectangle visible, int orientation, int direction) {
            return visible.height;
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return getParent() != null && getParent().getHeight() > getPreferredSize().height;
        }
    }

    private List<JComponent> rowsOf(Mode m) {
        return rows.computeIfAbsent(m, k -> new ArrayList<>());
    }

    /** 이름표와 입력을 한 줄로 넣고, group 이 있으면 같이 숨기고 보이게 담는다. */
    private static void row(FormBuilder form, String key, JComponent input, @Nullable List<JComponent> group) {
        JBLabel label = new JBLabel(BootServersBundle.message(key));
        JComponent wide = input;
        if (input instanceof ComboBox<?>) {
            // FormBuilder 는 콤보박스를 줄 폭만큼 늘리지 않는다
            wide = new JPanel(new BorderLayout());
            wide.add(input, BorderLayout.CENTER);
        }
        form.addLabeledComponent(label, wide);
        if (group != null) {
            group.add(label);
            group.add(wide);
        }
    }

    private static JBTextField field(String emptyKey) {
        JBTextField field = new JBTextField();
        field.getEmptyText().setText(BootServersBundle.message(emptyKey));
        return field;
    }

    private static ComboBox<String> combo(String... keys) {
        ComboBox<String> box = new ComboBox<>();
        box.setSwingPopup(false);
        for (String key : keys) {
            box.addItem(BootServersBundle.message(key));
        }
        return box;
    }

    private void listen() {
        DocumentAdapter typed = new DocumentAdapter() {
            @Override
            protected void textChanged(@NotNull DocumentEvent e) {
                later();
            }
        };
        for (JTextComponent c : List.of(file.getTextField(), from, to, words, not, keys, endWord, start, finish, source)) {
            c.getDocument().addDocumentListener(typed);
        }
        for (ComboBox<String> box : List.of(charset, mode, end)) {
            box.addActionListener(e -> {
                showRows();
                later();
            });
        }
        all.addActionListener(e -> later());
        ignoreCase.addActionListener(e -> later());
        numbered.addActionListener(e -> showFound());
        before.addChangeListener(e -> later());
        after.addChangeListener(e -> later());
    }

    private void later() {
        if (!filling) {
            alarm.cancelAllRequests();
            alarm.addRequest(this::refresh, WAIT_MS);
        }
    }

    private Mode mode() {
        return Mode.values()[mode.getSelectedIndex()];
    }

    private void showRows() {
        for (Map.Entry<Mode, List<JComponent>> e : rows.entrySet()) {
            for (JComponent c : e.getValue()) {
                c.setVisible(e.getKey() == mode());
            }
        }
        for (JComponent c : endWordRow) {
            c.setVisible(mode() == Mode.VALUES && End.values()[end.getSelectedIndex()] == End.WORD);
        }
    }

    private Input input() {
        String endText = switch (End.values()[end.getSelectedIndex()]) {
            case COMMA -> ",";
            case SPACE -> " ";
            case LINE -> null;
            case WORD -> endWord.getText();
        };
        String charsetName = switch (charset.getSelectedIndex()) {
            case 1 -> StandardCharsets.UTF_8.name();
            case 2 -> WordReadPick.MS949;
            default -> null;
        };
        return new Input(file.getText().strip(), previewing ? pasted : source.getText(), charsetName, from.getText(), to.getText(),
                WordReadPick.words(words.getText()), all.isSelected(), WordReadPick.words(not.getText()), ignoreCase.isSelected(), mode(),
                WordReadPick.words(keys.getText()), endText, before.getNumber(), after.getNumber(), start.getText().strip(), finish.getText().strip());
    }

    /** 지금 조건으로 다시 읽는다. */
    void refresh() {
        alarm.cancelAllRequests();
        Input in = input();
        int mine = turn.incrementAndGet();
        setStatus(BootServersBundle.message("wordread.pick.reading"), UIUtil.getContextHelpForeground());
        ModalityState modality = ModalityState.stateForComponent(component);
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            Loaded loaded = load(in, mine);
            ApplicationManager.getApplication().invokeLater(() -> {
                if (turn.get() == mine) {
                    show(in, loaded);
                }
            }, modality);
        });
    }

    private Loaded load(Input in, int mine) {
        String preview = null;
        TimeSpot spot = null;
        try {
            Path path = in.path().isEmpty() ? null : file(in.path());
            String name = in.charset() != null ? in.charset() : path == null ? StandardCharsets.UTF_8.name() : WordReadPick.charset(path);
            if (path != null) {
                preview = preview(path, name);
            }
            try (BufferedReader reader = open(path, in, name)) {
                spot = WordReadPick.detect(reader);
            }
            Spec spec = new Spec(in.mode(), name, spot, WordReadPick.bound(in.from(), spot, false), WordReadPick.bound(in.to(), spot, true),
                    in.words(), in.all(), in.not(), in.ignoreCase(), in.keys(), in.end(), in.before(), in.after(), in.start(), in.finish());
            String text = WordReadPick.code(spec, path == null ? PASTED_NAME : in.path());
            try (BufferedReader reader = open(path, in, name)) {
                return new Loaded(preview, spot, WordReadPick.read(reader, spec, () -> turn.get() != mine), text, null);
            }
        } catch (IllegalArgumentException e) {
            return new Loaded(preview, spot, null, null, e.getMessage());
        } catch (IOException | RuntimeException e) {
            LOG.warn(e);
            return new Loaded(preview, spot, null, null, BootServersBundle.message("wordread.pick.failed", e.getMessage() == null ? e.toString() : e.getMessage()));
        }
    }

    private static BufferedReader open(@Nullable Path path, Input in, String charset) throws IOException {
        return path == null ? new BufferedReader(new StringReader(in.pasted())) : WordReadPick.open(path, charset);
    }

    private static Path file(String text) {
        try {
            Path path = Path.of(text);
            if (Files.isRegularFile(path) && !text.toLowerCase(Locale.ROOT).endsWith(GZIP)) {
                return path;
            }
        } catch (InvalidPathException e) {
            // 아래 메시지로 알린다
        }
        throw new IllegalArgumentException(BootServersBundle.message(text.toLowerCase(Locale.ROOT).endsWith(GZIP) ? "wordread.pick.file.gzip" : "wordread.pick.file.missing"));
    }

    private static String preview(Path path, String charset) throws IOException {
        StringBuilder out = new StringBuilder();
        try (BufferedReader reader = WordReadPick.open(path, charset)) {
            String line;
            for (int i = 0; i < PREVIEW_LINES && (line = reader.readLine()) != null; i++) {
                out.append(cut(line)).append('\n');
            }
        }
        return out.toString();
    }

    private static String cut(String line) {
        return line.length() > SHOWN_CHARS ? line.substring(0, SHOWN_CHARS) + "…" : line;
    }

    private void show(Input in, Loaded loaded) {
        showSource(in, loaded.preview());
        TimeSpot spot = loaded.spot();
        spotLabel.setText(WordReadBenchDialog.wrapped(spot == null ? BootServersBundle.message("wordread.pick.spot.none")
                : BootServersBundle.message("wordread.pick.spot", spot.format().pattern())));
        found = loaded.found();
        code.setText(loaded.code() == null ? "" : loaded.code().stripTrailing());
        showFound();
        if (loaded.error() != null) {
            setStatus(loaded.error(), WordReadBenchDialog.ERROR_COLOR);
        } else if (found != null && found.more()) {
            setStatus(BootServersBundle.message("wordread.pick.status.more", WordReadPick.MAX_LINES, found.lines()), WordReadBenchDialog.ERROR_COLOR);
        } else if (found != null) {
            setStatus(BootServersBundle.message("wordread.pick.status.ok", found.lines(), found.count()), WordReadBenchDialog.SUCCESS);
        }
    }

    /** 파일을 골랐으면 아래 영역에 파일 앞부분을 읽기 전용으로, 아니면 붙여 넣은 텍스트를 보인다. */
    private void showSource(Input in, @Nullable String preview) {
        boolean fromFile = !in.path().isEmpty();
        sourceTitle.setText(BootServersBundle.message(fromFile ? "wordread.pick.source.file" : "wordread.pick.source"));
        filling = true;
        try {
            if (fromFile) {
                if (!previewing) {
                    pasted = source.getText();
                }
                String text = preview == null ? "" : preview;
                if (!text.equals(source.getText())) {
                    source.setText(text);
                    source.setCaretPosition(0);
                }
            } else if (previewing) {
                source.setText(pasted);
                source.setCaretPosition(0);
            }
            previewing = fromFile;
            source.setEditable(!fromFile);
        } finally {
            filling = false;
        }
    }

    private void showFound() {
        StringBuilder out = new StringBuilder();
        if (found != null) {
            for (String line : found.text(numbered.isSelected()).split("\n", -1)) {
                out.append(cut(line)).append('\n');
            }
            out.setLength(out.length() - 1);
        }
        result.setText(out.toString());
        result.setCaretPosition(0);
    }

    private void copyResult() {
        if (found == null || found.count() == 0) {
            setStatus(BootServersBundle.message("wordread.pick.copy.none"), WordReadBenchDialog.ERROR_COLOR);
            return;
        }
        CopyPasteManager.getInstance().setContents(new StringSelection(found.text(numbered.isSelected())));
        setStatus(BootServersBundle.message("wordread.pick.copied.result", found.count()), UIUtil.getContextHelpForeground());
    }
}
