package ei.db.ai.ide;

import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import ei.db.EiDbBundle;
import ei.db.Notify;
import ei.db.ai.AiChat;
import ei.db.ai.AiEngine;
import ei.db.ai.AiGpus;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * 대화 창을 거치지 않고 한 번 묻고 답 글을 받는다(커밋 문구 · 작업대 예제 맞추기 · 주석 · Swagger · 정규식 · JS 작업대). 엔진이 꺼져 있으면 「AI 대화」 창에서 고른 모델로 켠다.
 * 진행 창의 취소를 누르면 답을 멈춘다. 답은 화면 스레드에서 done 으로, 실패는 알림으로.
 */
public final class AiIde {
  private AiIde() {}

  private static final long CANCEL_POLL_MILLIS = 200;

  /** system 은 지시문, user 는 보낼 글. 정해진 꼴(JSON · 커밋 문구)로 받는 일이라 규칙 파일은 붙이지 않는다. */
  public static void ask(Project project, String title, String system, String user, Consumer<String> done) {
    new Task.Backgroundable(project, title, true) {
      private String answer;

      @Override
      public void run(@NotNull ProgressIndicator indicator) {
        answer = answer(project, indicator, system, user);
      }

      @Override
      public void onSuccess() {
        if (answer != null && !answer.isEmpty()) done.accept(answer);
      }
    }.queue();
  }

  /**
   * 열린 대화상자 안에서 부르는 ask: 진행 창(취소 가능)을 띄우고 답을 기다려 돌려준다. 화면 스레드에서 부른다.
   * 취소 · 실패(알림을 띄움) · 빈 답이면 null.
   */
  public static String askModal(Project project, String title, String system, String user) {
    String text;
    try {
      text = ProgressManager.getInstance().run(new Task.WithResult<String, RuntimeException>(project, title, true) {
        @Override
        protected String compute(@NotNull ProgressIndicator indicator) {
          return answer(project, indicator, system, user);
        }
      });
    }
    catch (ProcessCanceledException e) {
      return null;
    }
    return text == null || text.isEmpty() ? null : text;
  }

  /** 엔진을 켜고(꺼져 있으면) 한 번 묻는다. 진행 창 취소면 멈추고 null, 실패는 알리고 null. 화면 스레드에서 부르지 않는다. */
  public static String answer(Project project, ProgressIndicator indicator, String system, String user) {
    return answer(project, indicator, system, user, List.of());
  }

  /** 그림(data:image/png;base64,…)도 같이 묻는다. 고른 모델에 그림 읽기 보조 파일이 없으면 알리고 null. */
  public static String answer(Project project, ProgressIndicator indicator, String system, String user, List<String> images) {
    return answer(project, indicator, List.of(AiChat.Message.system(system), AiChat.Message.user(user, images)));
  }

  /** 앞에 주고받은 것까지 넘겨 이어 묻는다. */
  public static String answer(Project project, ProgressIndicator indicator, List<AiChat.Message> messages) {
    AtomicBoolean stop = new AtomicBoolean();
    Thread watcher = Thread.ofVirtual().start(() -> {
      try {
        while (!stop.get()) {
          if (indicator.isCanceled()) stop.set(true);
          Thread.sleep(CANCEL_POLL_MILLIS);
        }
      }
      catch (InterruptedException e) {
        // 답을 다 받아 지켜보기를 끝낸다.
      }
    });
    try {
      AiEngine.Running engine = engine(project, indicator);
      if (engine == null) return null;
      for (AiChat.Message m : messages) if (!m.images().isEmpty() && !AiChatWindow.readsImages(engine)) throw new IOException(EiDbBundle.message("ai.image.none"));
      indicator.setText(EiDbBundle.message("ai.waiting"));
      String text = AiChat.send(engine.port(), messages, false, stop, piece -> {});
      return stop.get() ? null : text.strip();
    }
    catch (IOException | RuntimeException e) {
      Notify.error(project, EiDbBundle.message("ai.failed") + " " + e.getMessage());
      return null;
    }
    catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return null;
    }
    finally {
      stop.set(true);
      watcher.interrupt();
    }
  }

  /** 켜진 엔진, 꺼져 있으면 고른 모델로 켠다. 도우미 폴더 · 모델이 없거나 메모리 경고에서 그만두면 알리고 null. */
  private static AiEngine.Running engine(Project project, ProgressIndicator indicator) throws IOException, InterruptedException {
    AiEngine.Running running = AiEngine.running().orElse(null);
    if (running != null) return running;
    Path home = AiChatWindow.home();
    if (home == null) {
      Notify.error(project, EiDbBundle.message("ai.folder.none"));
      return null;
    }
    List<Path> models = AiEngine.models(home);
    if (models.isEmpty()) {
      Notify.error(project, EiDbBundle.message("ai.model.none"));
      return null;
    }
    Path model = models.get(0);
    String saved = PropertiesComponent.getInstance().getValue(AiChatWindow.MODEL_KEY);
    for (Path m : models) if (m.getFileName().toString().equals(saved)) model = m;
    String warn = AiEngine.memoryWarning(model);
    if (warn != null && !confirm(project, warn)) return null;
    AiEngine.Running r;
    try {
      r = AiEngine.start(home, model, indicator::setText);
    }
    catch (IOException e) {
      AiAvailability.afterStartFailed(project);
      throw e;
    }
    AiChatWindow.STARTED_HERE.set(true);
    String missing = AiGpus.missing(r);
    if (missing != null) Notify.warning(project, missing);
    return r;
  }

  private static boolean confirm(Project project, String text) {
    boolean[] yes = {false};
    ApplicationManager.getApplication().invokeAndWait(() -> yes[0] = Messages.showYesNoDialog(
      project, text + "\n\n" + EiDbBundle.message("ai.memory.go"), EiDbBundle.message("ai.title"), null) == Messages.YES);
    return yes[0];
  }
}
