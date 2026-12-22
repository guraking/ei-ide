package kinggura.sync;

import java.nio.file.Files;
import java.nio.file.Path;

/** 자체 점검: 도구 플러그인의 Git · SVN 경로 고르기(ToolPlugins.pick)와 Gradle 고르기(GradleToolHome). */
public class ToolPluginsCheck {
  static void eq(Object a, Object b) { if (!java.util.Objects.equals(a, b)) throw new AssertionError(a + " != " + b); }

  public static void main(String[] args) throws Exception {
    String tool = "C:\\new\\plugins\\moa-git\\git\\cmd\\git.exe";
    String old = "C:\\old\\plugins\\moa-git\\git\\cmd\\git.exe";
    String tail = ToolPlugins.GIT_TAIL;
    eq(ToolPlugins.pick(null, tool, false, tail), tool);
    eq(ToolPlugins.pick("", tool, false, tail), tool);
    eq(ToolPlugins.pick(null, tool, true, tail), null);
    eq(ToolPlugins.pick(null, null, false, tail), null);
    eq(ToolPlugins.pick("D:\\Git\\cmd\\git.exe", tool, false, tail), "D:\\Git\\cmd\\git.exe");
    eq(ToolPlugins.pick("D:\\Git\\cmd\\git.exe", tool, true, tail), "D:\\Git\\cmd\\git.exe");
    // 우리가 넣은 경로: 새 폴더로 옮기고, PC 에 깔렸거나 도구 플러그인을 지웠으면 비운다.
    eq(ToolPlugins.pick(old, tool, false, tail), tool);
    eq(ToolPlugins.pick(old, tool, true, tail), null);
    eq(ToolPlugins.pick(old, null, false, tail), null);
    eq(ToolPlugins.pick("C:\\x\\moa-svn\\svn\\bin\\svn.exe", null, false, ToolPlugins.SVN_TAIL), null);

    Path base = Files.createTempDirectory("tool-plugins-check");
    try {
      Path gradles = base.resolve("moa-gradle/gradle");
      Path g9 = gradles.resolve("gradle-9.9.1");
      Path g8 = gradles.resolve("gradle-8.14.7");
      Path mine = base.resolve("mine/gradle-7.6");
      for (Path home : new Path[]{g9, g8, mine}) Files.createDirectories(home.resolve("lib"));

      eq(home(base, "없음", null, null, gradles), g9);
      eq(home(base, "p8", "8.5", null, gradles), g8);
      eq(home(base, "p7", "7.6.1", null, gradles), g8);
      eq(home(base, "p9", "9.0.0", null, gradles), g9);
      eq(home(base, "p10", "10.1", null, gradles), g9);
      // 고른 Gradle 은 그대로, 없어진 폴더면 우리 것.
      eq(home(base, "고름", "8.5", mine, gradles), mine);
      eq(home(base, "없어짐", "8.5", base.resolve("gone"), gradles), g8);
      // 우리가 넣은 뒤 wrapper 판이 바뀌면 따라가고, 도구 플러그인을 지우면 Wrapper 로 되돌린다.
      eq(home(base, "바뀜", "9.1.0", g8, gradles), g9);
      eq(home(base, "지움", "8.5", g8, null), null);
      eq(home(base, "그대로", "8.5", null, null), null);
      eq(home(base, "고름2", "8.5", mine, null), mine);

      eq(home(base, "없어짐2", "8.5", base.resolve("gone"), null), base.resolve("gone"));
      eq(GradleToolHome.choose(base.resolve("nothing"), 8), null);
    }
    finally {
      try (var files = Files.walk(base)) {
        for (Path file : files.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(file);
      }
    }
    System.out.println("ToolPluginsCheck 통과");
  }

  /** wrapper 판을 적은 프로젝트에 고른 Gradle 폴더(GradleToolHome.pick). */
  private static Path home(Path base, String name, String wrapper, Path chosen, Path gradles) throws Exception {
    Path project = base.resolve("projects").resolve(name);
    Files.createDirectories(project.resolve("gradle/wrapper"));
    if (wrapper != null) {
      Files.writeString(project.resolve("gradle/wrapper/gradle-wrapper.properties"),
                        "distributionBase=GRADLE_USER_HOME\ndistributionUrl=https\\://services.gradle.org/distributions/gradle-" + wrapper + "-bin.zip\n");
    }
    return GradleToolHome.pick(chosen, gradles, project);
  }
}
