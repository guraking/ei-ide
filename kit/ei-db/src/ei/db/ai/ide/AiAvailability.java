package ei.db.ai.ide;

import com.intellij.ide.AppLifecycleListener;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManager;
import com.intellij.openapi.startup.StartupActivity;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowManager;
import ei.db.EiDbBundle;
import ei.db.Notify;
import ei.db.ai.AiEngine;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 이 PC 에서 AI 를 쓸 수 있는가. 도우미 폴더를 고르지 않았거나 보안 프로그램이 엔진 실행을 막으면 AI 메뉴 · 단추 · 창을 모두 숨긴다.
 * 막혔는지는 엔진을 --version 으로 한 번 실행해 보고(모델은 안 올림) 엔진 파일이 바뀔 때까지 기억한다.
 */
public final class AiAvailability {
  private AiAvailability() {}

  private static final Logger LOG = Logger.getInstance(AiAvailability.class);
  /** 시험한 엔진 파일(경로 · 크기 · 고친 시각)과 그 결과. */
  private static final String PROBE_KEY = "ei.db.ai.probe.key";
  private static final String PROBE_OK = "ei.db.ai.probe.ok";
  /** 설정 「AI 메뉴 숨기기」: 엔진이 되더라도 손으로 숨긴다. */
  static final String HIDE_KEY = "ei.db.ai.hidden";
  private static final long PROBE_WAIT_SECONDS = 30;
  private static final Object PROBE_LOCK = new Object();
  private static final AtomicBoolean PENDING = new AtomicBoolean();
  /** 메뉴 · 도구 모음은 자주 묻는다. 이 동안은 앞서 본 답을 쓴다. */
  private static final long CACHE_MILLIS = 3_000;
  private static volatile long cachedAt;
  private static volatile boolean cached;

  /** 화면 스레드에서 불러도 된다(폴더 · 파일 몇 개 · 기억값만 보고, 몇 초는 앞서 본 답을 쓴다). */
  public static boolean usable() {
    long now = System.currentTimeMillis();
    if (now - cachedAt < CACHE_MILLIS) return cached;
    boolean value = compute();
    cached = value;
    cachedAt = now;
    return value;
  }

  private static boolean compute() {
    State s = state();
    // 실행 중에 엔진 파일을 바꿔 넣었으면 다시 시험한다.
    if (s == State.NOT_CHECKED) checkLater();
    return s == State.USABLE;
  }

  /** 설정 화면에 보일 지금 상태. */
  enum State { HIDDEN, NO_FOLDER, NOT_CHECKED, BLOCKED, USABLE }

  static State state() {
    if (PropertiesComponent.getInstance().getBoolean(HIDE_KEY)) return State.HIDDEN;
    Path home = AiChatWindow.home();
    if (home == null) return State.NO_FOLDER;
    PropertiesComponent p = PropertiesComponent.getInstance();
    if (!key(home).equals(p.getValue(PROBE_KEY))) return State.NOT_CHECKED;
    return p.getBoolean(PROBE_OK) ? State.USABLE : State.BLOCKED;
  }

  /** 엔진 파일이 지난 시험 뒤로 바뀌었을 때만 백그라운드에서 다시 시험한다. */
  public static void checkLater() {
    // 손으로 숨겼으면 엔진을 실행해 보지도 않는다.
    if (PropertiesComponent.getInstance().getBoolean(HIDE_KEY)) return;
    if (!PENDING.compareAndSet(false, true)) return;
    ApplicationManager.getApplication().executeOnPooledThread(() -> {
      try {
        probe(false);
      }
      finally {
        PENDING.set(false);
      }
    });
  }

  /**
   * 엔진 파일이 바뀌지 않았어도 다시 시험한다(설정의 「다시 확인」 · 엔진 켜기 실패 뒤). 화면 스레드에서 부르지 않는다.
   * 쓸 수 있으면 true.
   */
  public static boolean recheck() {
    probe(true);
    return usable();
  }

  /** 엔진 켜기가 실패한 뒤: 보안 프로그램에 막힌 것이면 AI 를 숨기고 알린다. */
  public static void afterStartFailed(Project project) {
    ApplicationManager.getApplication().executeOnPooledThread(() -> {
      if (!recheck()) Notify.warning(project, EiDbBundle.message("ai.blocked.hidden"));
    });
  }

  /** 설정 「AI 메뉴 숨기기」를 바꾼 뒤: 열린 창을 바로 맞춘다. */
  static void hideChanged() {
    cachedAt = 0;
    refreshWindows();
  }

  /** 도우미 폴더를 바꾼 뒤: 앞서 본 답을 버리고 시험한다. */
  public static void folderChanged() {
    cachedAt = 0;
    checkLater();
  }

  private static void probe(boolean force) {
    synchronized (PROBE_LOCK) {
      cachedAt = 0;
      boolean before = usable();
      Path home = AiChatWindow.home();
      if (home != null) {
        String key = key(home);
        PropertiesComponent p = PropertiesComponent.getInstance();
        if (force || !key.equals(p.getValue(PROBE_KEY))) {
          boolean ok = runs(home);
          p.setValue(PROBE_OK, ok);
          p.setValue(PROBE_KEY, key);
          LOG.info("AI 엔진 테스트: " + (ok ? "실행됨" : "막힘") + " (" + home + ")");
        }
      }
      cachedAt = 0;
      boolean after = usable();
      if (after != before) refreshWindows();
    }
  }

  /** 그래픽 카드 · CPU 엔진 중 하나라도 실행되면 true. */
  private static boolean runs(Path home) {
    for (String variant : AiEngine.VARIANTS) {
      Path exe = AiEngine.serverExe(home, variant);
      if (!Files.isRegularFile(exe)) continue;
      Process process;
      try {
        process = new ProcessBuilder(List.of(exe.toString(), "--version")).directory(exe.getParent().toFile())
          .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
      }
      catch (IOException e) {
        LOG.info("AI 엔진 실행 막힘(" + variant + "): " + e.getMessage());
        continue;
      }
      try {
        if (!process.waitFor(PROBE_WAIT_SECONDS, TimeUnit.SECONDS)) {
          // 떠서 돌고 있으면 막힌 것은 아니다.
          process.destroyForcibly();
          return true;
        }
        int code = process.exitValue();
        if (AiEngine.blockedExit(code)) {
          LOG.info("AI 엔진 시작 실패(" + variant + "): 0x" + Integer.toHexString(code));
          continue;
        }
        return true;
      }
      catch (InterruptedException e) {
        process.destroyForcibly();
        Thread.currentThread().interrupt();
        return false;
      }
    }
    return false;
  }

  /** 도우미 폴더와 엔진 실행 파일의 크기 · 고친 시각. 엔진을 바꿔 넣으면 달라진다. */
  static String key(Path home) {
    StringBuilder b = new StringBuilder(home.toAbsolutePath().toString());
    for (String variant : AiEngine.VARIANTS) {
      Path exe = AiEngine.serverExe(home, variant);
      b.append('|').append(variant);
      try {
        if (Files.isRegularFile(exe)) b.append(':').append(Files.size(exe)).append(':').append(Files.getLastModifiedTime(exe).toMillis());
      }
      catch (IOException e) {
        b.append(":?");
      }
    }
    return b.toString();
  }

  /** 열린 프로젝트마다 「AI 대화」 창을 보이거나 숨긴다. 메뉴 · 단추는 열 때 다시 묻는다. */
  private static void refreshWindows() {
    for (Project project : ProjectManager.getInstance().getOpenProjects()) refreshWindow(project);
  }

  /** 프로젝트를 여는 중이면 도구 창이 모두 만들어진 뒤에 맞춘다. */
  private static void refreshWindow(Project project) {
    if (project.isDisposed()) return;
    ToolWindowManager windows = ToolWindowManager.getInstance(project);
    windows.invokeLater(() -> {
      if (project.isDisposed()) return;
      ToolWindow w = windows.getToolWindow(AiChatWindow.ID);
      if (w != null) w.setAvailable(state() == State.USABLE);
    });
  }

  /** 프로젝트를 여는 사이에 엔진 시험이 끝났으면 창이 옛 답으로 숨어 있다. 연 뒤에 한 번 맞춘다. */
  public static final class Opened implements StartupActivity.DumbAware {
    @Override
    public void runActivity(@NotNull Project project) {
      refreshWindow(project);
    }
  }

  /** IDE 가 뜬 뒤 한 번, 엔진 파일이 바뀌었으면 시험한다. 켜는 것을 기다리게 하지 않는다. */
  public static final class Startup implements AppLifecycleListener {
    @Override
    public void appStarted() {
      checkLater();
    }
  }

  /**
   * 서버 창 플러그인이 이 플러그인 클래스를 모른 채 AI 를 쓸 수 있는지 묻는 길(MoaAi.available). 메뉴에는 없다.
   * update 뒤 켜져(enabled) 있으면 쓸 수 있다.
   */
  public static final class Probe extends DumbAwareAction {
    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.BGT; }

    @Override
    public void update(@NotNull AnActionEvent e) {
      e.getPresentation().setEnabledAndVisible(usable());
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent e) {
    }
  }
}
