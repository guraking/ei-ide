package local.moacomplete;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.options.Configurable;
import com.intellij.openapi.ui.panel.ComponentPanelBuilder;
import com.intellij.ui.JBIntSpinner;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.FormBuilder;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.Nullable;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import java.util.EnumMap;
import java.util.Map;

/** 설정 → 편집기 → Moa 코드 완성. */
public final class SettingsPage implements Configurable {
    private JBCheckBox enabled;
    private JBCheckBox auto;
    private JBCheckBox multiline;
    private JBIntSpinner delay;
    private final Map<Settings.Kind, JBCheckBox> kinds = new EnumMap<>(Settings.Kind.class);
    private JBLabel engineState;

    @Override
    public @Nls String getDisplayName() {
        return Texts.get("settings.title");
    }

    @Override
    public @Nullable JComponent createComponent() {
        enabled = new JBCheckBox(Texts.get("settings.enabled"));
        auto = new JBCheckBox(Texts.get("settings.auto"));
        multiline = new JBCheckBox(Texts.get("settings.multiline", MoaComplete.MULTILINE_LINES));
        delay = new JBIntSpinner(Settings.values().delayMs, Settings.MIN_DELAY_MS, Settings.MAX_DELAY_MS, 50);
        FormBuilder form = FormBuilder.createFormBuilder()
                .addComponent(enabled)
                .addComponentToRightColumn(ComponentPanelBuilder.createCommentComponent(Texts.get("settings.enabled.hint"), true))
                .addComponent(auto)
                .addComponentToRightColumn(ComponentPanelBuilder.createCommentComponent(Texts.get("settings.auto.hint"), true))
                .addComponent(multiline)
                .addLabeledComponent(Texts.get("settings.delay"), delay)
                .addSeparator()
                .addComponent(new JBLabel(Texts.get("settings.kinds")));
        for (Settings.Kind kind : Settings.Kind.values()) {
            JBCheckBox box = new JBCheckBox(Texts.get("settings.kind." + kind.name().toLowerCase(java.util.Locale.ROOT)));
            kinds.put(kind, box);
            form.addComponent(box);
        }
        engineState = new JBLabel();
        JButton retry = new JButton(Texts.get("settings.retry"));
        retry.addActionListener(e -> {
            Engine.get().resetFailures();
            showState();
        });
        form.addSeparator().addLabeledComponent(Texts.get("settings.state"), engineState).addComponentToRightColumn(retry);
        reset();
        JPanel panel = form.addComponentFillVertically(new JPanel(), 0).getPanel();
        return panel;
    }

    private void showState() {
        Engine engine = Engine.get();
        String reason = engine.unavailableReason();
        engineState.setText(switch (engine.state()) {
            case READY, BUSY -> Texts.get("settings.state.ready", engine.lastMs());
            case LOADING -> Texts.get("settings.state.loading");
            case UNAVAILABLE -> Texts.get("settings.state.unavailable", reason == null ? "" : reason);
            case NOT_STARTED -> Texts.get("settings.state.notStarted", Engine.IDLE_MINUTES);
        });
    }

    @Override
    public boolean isModified() {
        Settings.Values v = Settings.values();
        if (enabled.isSelected() != v.enabled || auto.isSelected() != v.auto || multiline.isSelected() != v.multiline
                || delay.getNumber() != v.delayMs) {
            return true;
        }
        for (Settings.Kind kind : Settings.Kind.values()) {
            if (kinds.get(kind).isSelected() != Settings.kindOn(kind)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void apply() {
        Settings.Values v = Settings.values();
        v.enabled = enabled.isSelected();
        v.auto = auto.isSelected();
        v.multiline = multiline.isSelected();
        v.delayMs = delay.getNumber();
        v.java = kinds.get(Settings.Kind.JAVA).isSelected();
        v.xml = kinds.get(Settings.Kind.XML).isSelected();
        v.sql = kinds.get(Settings.Kind.SQL).isSelected();
        v.web = kinds.get(Settings.Kind.WEB).isSelected();
        v.config = kinds.get(Settings.Kind.CONFIG).isSelected();
        v.other = kinds.get(Settings.Kind.OTHER).isSelected();
        if (!v.enabled) {
            // 끄기는 프로세스가 끝나기를 2초까지 기다리므로 화면 스레드에서 하지 않는다.
            ApplicationManager.getApplication().executeOnPooledThread(() -> Engine.get().stop());
        }
        StatusWidget.refreshAll();
    }

    @Override
    public void reset() {
        Settings.Values v = Settings.values();
        enabled.setSelected(v.enabled);
        auto.setSelected(v.auto);
        multiline.setSelected(v.multiline);
        delay.setNumber(Settings.delayMs());
        for (Settings.Kind kind : Settings.Kind.values()) {
            kinds.get(kind).setSelected(Settings.kindOn(kind));
        }
        showState();
    }
}
