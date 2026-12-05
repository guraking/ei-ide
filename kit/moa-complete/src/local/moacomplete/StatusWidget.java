package local.moacomplete;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.options.ShowSettingsUtil;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManager;
import com.intellij.openapi.wm.StatusBar;
import com.intellij.openapi.wm.StatusBarWidget;
import com.intellij.openapi.wm.StatusBarWidgetFactory;
import com.intellij.openapi.wm.WindowManager;
import com.intellij.util.Consumer;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.awt.Component;
import java.awt.event.MouseEvent;

/** 아래 상태 줄의 「완성 켜짐 · 계산 중 · 꺼짐 · 쓸 수 없음」. 누르면 켜고 끈다(쓸 수 없으면 설정을 연다). */
public final class StatusWidget implements StatusBarWidget, StatusBarWidget.TextPresentation {
    static final String ID = "MoaCompleteStatus";
    private final Project project;
    private final Runnable listener = this::refreshLater;

    StatusWidget(Project project) {
        this.project = project;
        Engine.get().addListener(listener);
    }

    /** 모든 창의 상태 줄을 다시 그린다. */
    static void refreshAll() {
        for (Project p : ProjectManager.getInstance().getOpenProjects()) {
            StatusBar bar = WindowManager.getInstance().getStatusBar(p);
            if (bar != null) {
                bar.updateWidget(ID);
            }
        }
    }

    private void refreshLater() {
        ApplicationManager.getApplication().invokeLater(() -> {
            StatusBar bar = WindowManager.getInstance().getStatusBar(project);
            if (bar != null) {
                bar.updateWidget(ID);
            }
        }, project.getDisposed());
    }

    @Override
    public @NotNull String ID() {
        return ID;
    }

    @Override
    public @Nullable WidgetPresentation getPresentation() {
        return this;
    }

    @Override
    public @NotNull @Nls String getText() {
        if (!Settings.values().enabled) {
            return Texts.get("widget.off");
        }
        return switch (Engine.get().state()) {
            case BUSY -> Texts.get("widget.busy");
            case LOADING -> Texts.get("widget.loading");
            case UNAVAILABLE -> Texts.get("widget.unavailable");
            case READY, NOT_STARTED -> Texts.get("widget.on");
        };
    }

    @Override
    public float getAlignment() {
        return Component.CENTER_ALIGNMENT;
    }

    @Override
    public @Nullable String getTooltipText() {
        String reason = Engine.get().unavailableReason();
        return reason != null ? Texts.get("widget.tooltip.unavailable", reason) : Texts.get("widget.tooltip.toggle");
    }

    @Override
    public @Nullable Consumer<MouseEvent> getClickConsumer() {
        return e -> {
            if (Engine.get().unavailableReason() != null) {
                ShowSettingsUtil.getInstance().showSettingsDialog(project, SettingsPage.class);
                return;
            }
            Settings.Values v = Settings.values();
            v.enabled = !v.enabled;
            if (!v.enabled) {
                ApplicationManager.getApplication().executeOnPooledThread(() -> Engine.get().stop());
            }
            refreshAll();
        };
    }

    @Override
    public void install(@NotNull StatusBar statusBar) {
    }

    @Override
    public void dispose() {
        Engine.get().removeListener(listener);
    }

    /** plugin.xml 의 statusBarWidgetFactory. */
    public static final class Factory implements StatusBarWidgetFactory {
        @Override
        public @NotNull String getId() {
            return ID;
        }

        @Override
        public @Nls @NotNull String getDisplayName() {
            return Texts.get("widget.name");
        }

        @Override
        public @NotNull StatusBarWidget createWidget(@NotNull Project project) {
            return new StatusWidget(project);
        }
    }
}
