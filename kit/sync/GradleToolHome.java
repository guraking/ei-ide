package kinggura.sync;

import com.intellij.openapi.diagnostic.Logger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.plugins.gradle.settings.DistributionType;
import org.jetbrains.plugins.gradle.settings.GradleProjectSettings;
import org.jetbrains.plugins.gradle.settings.GradleSettingsListener;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * IntelliJ 에 넣은 플러그인 판에서 Gradle 프로젝트를 도구 플러그인 moa-gradle 의 Gradle 로 돌린다(Moa 본체 손질 kit/defaults 35 와 같은 결과).
 * 프로젝트를 Gradle 로 연결할 때와, 연결된 프로젝트를 열 때마다 맞춘다. 사내망은 Wrapper 배포본 받기가 막힌다.
 * 설정에서 「지정 위치」로 고른 Gradle(폴더가 있을 때)은 그대로 둔다. 도구 플러그인을 지우면 우리가 넣은 것만 Wrapper 로 되돌린다.
 * Gradle 플러그인이 켜져 있을 때만 읽힌다(kinggura-sync-gradle.xml).
 */
public final class GradleToolHome implements GradleSettingsListener {
  private static final Logger LOG = Logger.getInstance(GradleToolHome.class);
  // 플러그인 id · 폴더 이름은 kit/intellij/make_tool_zips.py 와 같아야 한다.
  private static final String GRADLE_ID = "moa.tools.gradle";
  private static final String GRADLE_DIR = "gradle";
  private static final Path OUR_TAIL = Path.of("moa-gradle", GRADLE_DIR);
  // Gradle 9 가 없앤 API 를 부르는 옛 플러그인이 있어, wrapper 가 9 보다 낮은 판을 적은 프로젝트는 8 대로 돌린다.
  private static final int NEW_MAJOR = 9;
  private static final String NEW_PREFIX = "gradle-9.";
  private static final String OLD_PREFIX = "gradle-8.";
  private static final Path WRAPPER = Path.of("gradle", "wrapper", "gradle-wrapper.properties");
  // distributionUrl 줄에서 Gradle 판의 맨 앞 숫자(…/gradle-8.14.3-bin.zip 의 8).
  private static final Pattern WRAPPER_MAJOR = Pattern.compile("^\\s*distributionUrl\\s*[=:].*gradle-(\\d{1,3})\\.", Pattern.MULTILINE);

  @Override
  public void onProjectsLinked(@NotNull Collection<GradleProjectSettings> linked) {
    if (MoaProduct.isMoa()) return;
    Path dir = ToolPlugins.toolDir(GRADLE_ID);
    for (GradleProjectSettings settings : linked) {
      try {
        use(settings, dir == null ? null : dir.resolve(GRADLE_DIR));
      }
      catch (IOException | RuntimeException e) {
        LOG.warn("도구 플러그인의 Gradle 을 넣지 못했습니다: " + settings.getExternalProjectPath(), e);
      }
    }
  }

  private static void use(GradleProjectSettings settings, Path gradles) throws IOException {
    String project = settings.getExternalProjectPath();
    // WSL · 네트워크 폴더(\\wsl… · \\서버…) 프로젝트는 윈도우 쪽 Gradle 로 돌지 않을 수 있어 두고 간다.
    if (project == null || project.startsWith("//") || project.startsWith("\\\\")) return;
    // 종류를 적지 않은 옛 설정은 IntelliJ 도 「지정 위치」로 읽는다.
    boolean local = settings.getDistributionType() == null || settings.getDistributionType() == DistributionType.LOCAL;
    Path chosen = local ? settings.getGradleHomePath() : null;
    Path home = pick(chosen, gradles, Path.of(project));
    if (Objects.equals(home, chosen)) return;
    settings.setDistributionType(home == null ? DistributionType.DEFAULT_WRAPPED : DistributionType.LOCAL);
    settings.setGradleHomePath(home);
  }

  /**
   * 프로젝트가 쓸 Gradle 폴더. null 이면 Wrapper.
   * chosen 은 지금 「지정 위치」로 고른 폴더(아니면 null), gradles 는 도구 플러그인의 Gradle 들이 든 폴더(도구 플러그인이 없으면 null).
   */
  static Path pick(Path chosen, Path gradles, Path project) throws IOException {
    boolean ours = chosen != null && chosen.getParent() != null && chosen.getParent().endsWith(OUR_TAIL);
    if (chosen != null && !ours && isGradle(chosen)) return chosen;
    Path gradle = gradles == null ? null : choose(gradles, wrapperMajor(project));
    return gradle != null ? gradle : ours ? null : chosen;
  }

  /** major 가 1~8 이면 8 대, 그 밖(0 은 모름)에는 9 대. 고른 것이 없으면 다른 쪽, 둘 다 없으면 null. */
  static Path choose(Path gradles, int major) throws IOException {
    boolean old = major > 0 && major < NEW_MAJOR;
    Path first = find(gradles, old ? OLD_PREFIX : NEW_PREFIX);
    return first != null ? first : find(gradles, old ? NEW_PREFIX : OLD_PREFIX);
  }

  private static Path find(Path gradles, String prefix) throws IOException {
    if (!Files.isDirectory(gradles)) return null;
    try (DirectoryStream<Path> dirs = Files.newDirectoryStream(gradles, prefix + "*")) {
      for (Path dir : dirs) {
        if (isGradle(dir)) return dir;
      }
    }
    return null;
  }

  private static boolean isGradle(Path home) {
    return Files.isDirectory(home.resolve("lib"));
  }

  /** 프로젝트의 gradle-wrapper.properties 가 적은 Gradle 판의 맨 앞 숫자. 파일이 없거나 판을 못 찾으면 0. */
  static int wrapperMajor(Path project) throws IOException {
    Path wrapper = project.resolve(WRAPPER);
    if (!Files.isRegularFile(wrapper)) return 0;
    Matcher found = WRAPPER_MAJOR.matcher(Files.readString(wrapper));
    return found.find() ? Integer.parseInt(found.group(1)) : 0;
  }
}
