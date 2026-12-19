package local.bootservers.lambda;

import local.bootservers.BootServersBundle;

import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.util.text.HtmlChunk;
import com.intellij.ui.EditorNotificationPanel;
import com.intellij.ui.InlineBanner;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBRadioButton;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextArea;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.NamedColorUtil;
import com.intellij.util.ui.UIUtil;

import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.Scrollable;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingConstants;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * 「단계로 만들기」 탭: 준비 칸의 목록 · 칸을 고르면 LambdaSteps 로 람다 코드와 for 문 코드를 함께 만든다.
 * 목록 · 칸 이름은 준비 칸에서 읽고(setPrep), 맨 앞 NONE 을 고른 단계는 쓰지 않는다.
 */
final class LambdaStepsPanel {

    private static final String NONE = BootServersBundle.message("lambda.steps.none");
    private static final int LIMIT_MAX = 100_000;
    private static final int LIMIT_STEP = 10;
    private static final int UNIT_SCROLL = 16;
    private static final int PADDING = 8;

    private final ComboBox<LambdaSteps.Source> source = new ComboBox<>();
    private final ComboBox<String> filterField = fieldBox();
    private final ComboBox<LambdaSteps.Op> filterOp = new ComboBox<>(LambdaSteps.Op.values());
    private final JBTextField filterValue = new JBTextField();
    private final ComboBox<String> distinctField = fieldBox();
    private final ComboBox<String> groupField = fieldBox();
    private final ComboBox<Object> aggregate = new ComboBox<>();
    private final ComboBox<String> aggField = fieldBox();
    private final ComboBox<String> sortField = fieldBox();
    private final JBRadioButton ascending = new JBRadioButton(BootServersBundle.message("lambda.steps.ascending"), true);
    private final JBRadioButton descending = new JBRadioButton(BootServersBundle.message("lambda.steps.descending"));
    private final JSpinner limit = new JSpinner(new SpinnerNumberModel(0, 0, LIMIT_MAX, LIMIT_STEP));
    private final InlineBanner noSource = new InlineBanner(BootServersBundle.message("lambda.steps.no.source"), EditorNotificationPanel.Status.Warning);
    private final JBLabel problem = new JBLabel();
    private final JComponent root;
    private final Supplier<String> prep;
    private List<LambdaSteps.Source> sources = List.of();

    /** make 는 만든 코드를 받는다. sample 은 준비 칸에 보기 데이터를 넣는다. prep 은 지금 준비 칸 글. */
    LambdaStepsPanel(Consumer<LambdaSteps.Code> make, Runnable sample, Supplier<String> prep) {
        this.prep = prep;
        aggregate.addItem(NONE);
        for (LambdaSteps.Agg a : LambdaSteps.Agg.values()) {
            aggregate.addItem(a);
        }
        ButtonGroup order = new ButtonGroup();
        order.add(ascending);
        order.add(descending);
        JPanel orderRow = new JPanel(new GridLayout(1, 2));
        orderRow.add(ascending);
        orderRow.add(descending);
        filterOp.addActionListener(e -> filterValue.setEnabled(((LambdaSteps.Op) filterOp.getSelectedItem()).needsValue()));
        filterValue.getEmptyText().setText(BootServersBundle.message("lambda.steps.value.empty"));
        JBTextArea hint = new JBTextArea(BootServersBundle.message("lambda.steps.hint"));
        hint.setEditable(false);
        hint.setFont(JBFont.label());
        hint.setLineWrap(true);
        hint.setWrapStyleWord(true);
        hint.setOpaque(false);
        hint.setForeground(UIUtil.getContextHelpForeground());
        JButton makeButton = new JButton(BootServersBundle.message("lambda.steps.make"));
        makeButton.putClientProperty(com.intellij.ide.ui.laf.darcula.ui.DarculaButtonUI.DEFAULT_STYLE_KEY, true);
        makeButton.addActionListener(e -> {
            LambdaSteps.Spec spec = spec();
            List<String> problems = LambdaSteps.problems(spec);
            problem.setText(problems.isEmpty() ? "" : HtmlChunk.text(String.join("  ", problems)).wrapWith(HtmlChunk.html()).toString());
            if (problems.isEmpty()) {
                make.accept(LambdaSteps.generate(spec, prep.get()));
            }
        });
        problem.setForeground(NamedColorUtil.getErrorForeground());
        problem.setAllowAutoWrapping(true);
        source.addActionListener(e -> fillFields());
        groupField.addActionListener(e -> fillSort());
        noSource.showCloseButton(false);
        noSource.addAction(BootServersBundle.message("lambda.steps.sample"), sample);
        JPanel form = FormBuilder.createFormBuilder()
                .addComponent(noSource)
                .addComponent(hint)
                .addSeparator()
                .addLabeledComponent(BootServersBundle.message("lambda.steps.source"), wide(source))
                .addSeparator()
                .addLabeledComponent(BootServersBundle.message("lambda.steps.filter.field"), wide(filterField))
                .addLabeledComponent(BootServersBundle.message("lambda.steps.filter.op"), wide(filterOp))
                .addLabeledComponent(BootServersBundle.message("lambda.steps.filter.value"), filterValue)
                .addSeparator()
                .addLabeledComponent(BootServersBundle.message("lambda.steps.distinct"), wide(distinctField))
                .addSeparator()
                .addLabeledComponent(BootServersBundle.message("lambda.steps.group"), wide(groupField))
                .addLabeledComponent(BootServersBundle.message("lambda.steps.aggregate"), wide(aggregate))
                .addLabeledComponent(BootServersBundle.message("lambda.steps.agg.field"), wide(aggField))
                .addSeparator()
                .addLabeledComponent(BootServersBundle.message("lambda.steps.sort"), wide(sortField))
                .addLabeledComponent(BootServersBundle.message("lambda.steps.order"), orderRow)
                .addLabeledComponent(BootServersBundle.message("lambda.steps.limit"), limit)
                .addSeparator()
                .addComponent(problem)
                .addComponent(makeButton)
                .addComponentFillVertically(new JPanel(), 0)
                .getPanel();
        form.setBorder(JBUI.Borders.empty(PADDING));
        root = new JBScrollPane(new WidthTracking(form));
        root.setBorder(JBUI.Borders.empty());
        setPrep(prep.get());
    }

    JComponent component() {
        return root;
    }

    /** 준비 칸이 바뀌면 목록을 다시 읽는다. 고른 목록 · 칸이 새 글에도 있으면 그대로 둔다. */
    void setPrep(String text) {
        List<LambdaSteps.Source> found = LambdaSteps.sources(text);
        noSource.setVisible(found.isEmpty());
        if (found.equals(sources)) {
            return;
        }
        LambdaSteps.Source kept = (LambdaSteps.Source) source.getSelectedItem();
        sources = found;
        source.removeAllItems();
        LambdaSteps.Source pick = null;
        for (LambdaSteps.Source s : found) {
            source.addItem(s);
            if (kept != null && s.variable().equals(kept.variable())) {
                pick = s;
            }
        }
        if (pick != null) {
            source.setSelectedItem(pick);
        }
        fillFields();
    }

    private void fillFields() {
        LambdaSteps.Source s = (LambdaSteps.Source) source.getSelectedItem();
        List<String> names = new ArrayList<>();
        if (s != null) {
            for (LambdaSteps.Field f : s.fields()) {
                names.add(f.name());
            }
        }
        for (ComboBox<String> box : List.of(filterField, distinctField, groupField, aggField)) {
            fill(box, names);
        }
        fillSort();
    }

    /** 정렬 칸 목록: 묶었으면 키 · 값, 아니면 목록의 칸. */
    private void fillSort() {
        if (picked(groupField) != null) {
            fill(sortField, List.of(LambdaSteps.KEY, LambdaSteps.VALUE));
            return;
        }
        LambdaSteps.Source s = (LambdaSteps.Source) source.getSelectedItem();
        List<String> names = new ArrayList<>();
        if (s != null) {
            for (LambdaSteps.Field f : s.fields()) {
                names.add(f.name());
            }
        }
        fill(sortField, names);
    }

    /** 목록을 choices 로 바꾼다. 고른 값은 choices 에 있으면 남긴다. */
    private static void fill(ComboBox<String> box, List<String> choices) {
        String kept = picked(box);
        List<String> now = new ArrayList<>();
        for (int i = 1; i < box.getItemCount(); i++) {
            now.add(box.getItemAt(i));
        }
        boolean keep = kept != null && choices.contains(kept);
        if (now.equals(choices) && (keep || kept == null)) {
            return;
        }
        box.removeAllItems();
        box.addItem(NONE);
        for (String c : choices) {
            box.addItem(c);
        }
        box.setSelectedItem(keep ? kept : NONE);
    }

    private LambdaSteps.Spec spec() {
        LambdaSteps.Agg agg = aggregate.getSelectedItem() instanceof LambdaSteps.Agg a ? a : null;
        return new LambdaSteps.Spec((LambdaSteps.Source) source.getSelectedItem(), picked(filterField), (LambdaSteps.Op) filterOp.getSelectedItem(),
                filterValue.getText(), picked(distinctField), picked(groupField), agg, picked(aggField), picked(sortField),
                descending.isSelected(), (Integer) limit.getValue());
    }

    private static String picked(ComboBox<String> box) {
        Object item = box.getSelectedItem();
        return item == null || item.equals(NONE) ? null : item.toString();
    }

    /** 스크롤 칸 폭을 따라가는 판. 줄바꿈 글이 칸 폭에서 접힌다. */
    private static final class WidthTracking extends JPanel implements Scrollable {
        WidthTracking(JComponent body) {
            super(new BorderLayout());
            add(body, BorderLayout.CENTER);
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction) {
            return JBUI.scale(UNIT_SCROLL);
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction) {
            return orientation == SwingConstants.VERTICAL ? visible.height : visible.width;
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return false;
        }
    }

    /** FormBuilder 는 콤보 상자를 늘리지 않으므로 판에 담아 줄 폭을 다 채운다. */
    private static JComponent wide(JComponent box) {
        JPanel row = new JPanel(new BorderLayout());
        row.add(box, BorderLayout.CENTER);
        return row;
    }

    private static ComboBox<String> fieldBox() {
        ComboBox<String> box = new ComboBox<>();
        box.addItem(NONE);
        return box;
    }
}
