package local.bootservers;

import com.intellij.ide.AppLifecycleListener;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.notification.NotificationDisplayType;
import com.intellij.notification.NotificationsConfiguration;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * 「이 디펜던시 · 파일을 지원하는 플러그인」 추천 알림을 IDE 설정마다 한 번 끈다.
 * Moa 에 없는 유료 기능(JSP 등)의 플러그인을 켜거나 받으라는 알림이라 따를 수 없다.
 * 그 뒤 사용자가 Settings ▸ Appearance &amp; Behavior ▸ Notifications 에서 다시 켜면 그대로 둔다.
 */
public final class PluginSuggestionOff implements AppLifecycleListener {

    /** 적용했다는 표시. 앱 수준 PropertiesComponent(other.xml)에 남는다. */
    private static final String APPLIED_KEY = "moaide.pluginSuggestion.off.applied";
    /** IntelliJ 의 플러그인 추천 알림 묶음 이름(PluginAdvertiserService). */
    private static final String NOTIFICATION_GROUP = "Plugins Suggestion";

    @Override
    public void appFrameCreated(@NotNull List<String> commandLineArgs) {
        // IntelliJ 에서는 추천받은 플러그인을 실제로 쓸 수 있으므로 건드리지 않는다.
        if (!MoaProduct.isMoa()) return;
        PropertiesComponent properties = PropertiesComponent.getInstance();
        if (properties.getBoolean(APPLIED_KEY)) return;
        properties.setValue(APPLIED_KEY, true);
        NotificationsConfiguration.getNotificationsConfiguration().changeSettings(NOTIFICATION_GROUP, NotificationDisplayType.NONE, false, false);
    }
}
