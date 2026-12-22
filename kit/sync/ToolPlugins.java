package kinggura.sync;

import com.intellij.execution.configurations.PathEnvironmentVariableUtil;
import com.intellij.ide.AppLifecycleListener;
import com.intellij.ide.plugins.IdeaPluginDescriptor;
import com.intellij.ide.plugins.PluginManagerCore;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.extensions.PluginId;
import com.intellij.openapi.util.SystemInfo;
import git4idea.config.GitExecutableManager;
import git4idea.config.GitVcsApplicationSettings;
import org.jetbrains.annotations.NotNull;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/**
 * IntelliJ 에 넣은 플러그인 판에서 도구 플러그인(kit/intellij/make_tool_zips.py 가 묶는 moa-git · moa-svn)의 git.exe · svn.exe 를 IntelliJ 설정에 넣는다.
 * 동기화 창은 그 설정을 먼저 읽으므로(SyncPanel.gitExecutable · svnExecutable) 같은 도구를 쓴다.
 * PC 에 깔린 Git · SVN 과 설정에서 고른 경로가 먼저다. 우리가 넣은 경로는 PC 에 도구가 깔리거나 도구 플러그인을 지우면 비운다.
 */
public final class ToolPlugins implements AppLifecycleListener {
  private static final Logger LOG = Logger.getInstance(ToolPlugins.class);
  // 플러그인 id · 폴더 이름 · 폴더 안 경로는 make_tool_zips.py 와 같아야 한다.
  private static final String GIT_ID = "moa.tools.git";
  private static final String GIT_EXE = "git/cmd/git.exe";
  static final String GIT_TAIL = "/moa-git/" + GIT_EXE;
  private static final String SVN_ID = "moa.tools.svn";
  private static final String SVN_EXE = "svn/bin/svn.exe";
  static final String SVN_TAIL = "/moa-svn/" + SVN_EXE;
  // IntelliJ Subversion 설정의 기본값(PATH 에서 찾음).
  private static final String SVN_DEFAULT = "svn";
  private static final String SVN_SETTINGS_CLASS = "org.jetbrains.idea.svn.SvnApplicationSettings";

  @Override
  public void appFrameCreated(@NotNull List<String> commandLineArgs) {
    if (MoaProduct.isMoa() || !SystemInfo.isWindows) return;
    ApplicationManager.getApplication().executeOnPooledThread(() -> {
      try {
        useGit();
      }
      catch (RuntimeException | LinkageError e) {
        LOG.warn("도구 플러그인의 Git 경로를 설정에 넣지 못했습니다", e);
      }
      try {
        useSvn();
      }
      catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
        LOG.warn("도구 플러그인의 SVN 경로를 설정에 넣지 못했습니다", e);
      }
    });
  }

  private static void useGit() {
    GitVcsApplicationSettings settings = GitVcsApplicationSettings.getInstance();
    String saved = settings.getSavedPathToGit();
    // 찾지 못하면 IntelliJ 는 경로 없는 「git.exe」 를 돌려준다.
    String detected = GitExecutableManager.getInstance().getDetectedExecutable(null, true);
    String path = pick(saved, toolFile(GIT_ID, GIT_EXE), detected != null && new File(detected).isAbsolute(), GIT_TAIL);
    if (!Objects.equals(path, saved)) settings.setPathToGit(path);
  }

  private static void useSvn() throws ReflectiveOperationException {
    Class<?> type;
    try {
      type = Class.forName(SVN_SETTINGS_CLASS);
    }
    catch (ClassNotFoundException e) {
      return; // Subversion 플러그인이 없다.
    }
    Object settings = type.getMethod("getInstance").invoke(null);
    String saved = (String)type.getMethod("getCommandLinePath").invoke(settings);
    String path = pick(SVN_DEFAULT.equals(saved) ? null : saved, toolFile(SVN_ID, SVN_EXE),
                       PathEnvironmentVariableUtil.findExecutableInPathOnAnyOS(SVN_DEFAULT) != null, SVN_TAIL);
    if (path == null) path = SVN_DEFAULT;
    if (!path.equals(saved)) type.getMethod("setCommandLinePath", String.class).invoke(settings, path);
  }

  /**
   * 설정에 둘 경로. null 은 IntelliJ 가 PC 에서 찾게 두라는 뜻이다.
   * saved 지금 설정(없으면 null), tool 도구 플러그인의 exe(없으면 null), installed PC 에 그 도구가 깔려 있는지, tail 우리가 넣는 경로의 끝.
   */
  static String pick(String saved, String tool, boolean installed, String tail) {
    boolean ours = saved != null && saved.replace('\\', '/').endsWith(tail);
    if (saved != null && !saved.isBlank() && !ours) return saved;
    return installed ? null : tool;
  }

  /** 켜져 있는 도구 플러그인의 폴더. 없거나 꺼져 있으면 null. */
  static Path toolDir(String id) {
    PluginId pluginId = PluginId.getId(id);
    IdeaPluginDescriptor plugin = PluginManagerCore.isLoaded(pluginId) ? PluginManagerCore.getPlugin(pluginId) : null;
    return plugin == null ? null : plugin.getPluginPath();
  }

  private static String toolFile(String id, String relative) {
    Path dir = toolDir(id);
    Path file = dir == null ? null : dir.resolve(relative);
    return file != null && Files.isRegularFile(file) ? file.toString() : null;
  }
}
