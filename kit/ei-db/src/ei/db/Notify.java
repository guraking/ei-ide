package ei.db;

import com.intellij.notification.NotificationAction;
import com.intellij.notification.NotificationGroupManager;
import com.intellij.notification.NotificationType;
import com.intellij.openapi.project.Project;

public final class Notify {
  private static final String GROUP = "EI Database";

  private Notify() {}

  public static void info(Project project, String text) {
    send(project, text, NotificationType.INFORMATION);
  }

  /** 누르면 run 을 하고 사라지는 링크가 붙은 알림. */
  public static void info(Project project, String text, String link, Runnable run) {
    NotificationGroupManager.getInstance().getNotificationGroup(GROUP).createNotification(text, NotificationType.INFORMATION)
        .addAction(NotificationAction.createSimpleExpiring(link, run)).notify(project);
  }

  public static void warning(Project project, String text) {
    send(project, text, NotificationType.WARNING);
  }

  public static void error(Project project, String text) {
    send(project, text, NotificationType.ERROR);
  }

  private static void send(Project project, String text, NotificationType type) {
    NotificationGroupManager.getInstance().getNotificationGroup(GROUP).createNotification(text, type).notify(project);
  }
}
