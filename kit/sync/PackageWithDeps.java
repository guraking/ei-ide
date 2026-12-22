package kinggura.sync;

import com.intellij.execution.process.ProcessEvent;
import com.intellij.execution.process.ProcessHandler;
import com.intellij.execution.process.ProcessListener;
import com.intellij.execution.runners.ProgramRunner;
import com.intellij.execution.ui.RunContentDescriptor;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.idea.maven.execution.MavenRunConfigurationType;
import org.jetbrains.idea.maven.execution.MavenRunner;
import org.jetbrains.idea.maven.execution.MavenRunnerParameters;
import org.jetbrains.idea.maven.execution.MavenRunnerSettings;
import org.jetbrains.idea.maven.model.MavenArtifact;
import org.jetbrains.idea.maven.model.MavenExplicitProfiles;
import org.jetbrains.idea.maven.project.MavenProject;
import org.jetbrains.idea.maven.project.MavenProjectsManager;
import org.jetbrains.idea.maven.utils.actions.MavenActionUtil;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

/**
 * 「의존 저장소까지 패키지」: 고른 Maven 프로젝트가 소스로 붙여 쓰는 워크스페이스 Maven 프로젝트(Maven 창에 올라와 무시되지 않은 것)를
 * 쓰이는 순서대로 하나씩 install(테스트 건너뜀)하고, 마지막에 고른 프로젝트를 package 한다.
 * Maven 은 IntelliJ 의 소스 모듈 연결을 모르고 로컬 저장소 jar 를 쓰므로, 먼저 install 해야 package 가 최신 소스로 컴파일된다.
 * 각 단계는 Maven 창에서 단계를 두 번 누른 것과 같은 IntelliJ Maven 실행이다. 하나라도 실패하면 거기서 멈추고 알린다.
 * Maven 플러그인이 있을 때만 등록한다(kinggura-sync-maven.xml).
 */
public final class PackageWithDeps extends DumbAwareAction {
  private static final String GOAL_INSTALL = "install";
  private static final String GOAL_PACKAGE = "package";
  private static final int EXIT_OK = 0;
  private static final int EXIT_UNKNOWN = -1;

  @Override
  public @NotNull ActionUpdateThread getActionUpdateThread() {
    return ActionUpdateThread.BGT;
  }

  @Override
  public void update(@NotNull AnActionEvent e) {
    e.getPresentation().setEnabledAndVisible(MavenActionUtil.getMavenProject(e.getDataContext()) != null);
  }

  @Override
  public void actionPerformed(@NotNull AnActionEvent e) {
    Project project = e.getProject();
    MavenProject target = MavenActionUtil.getMavenProject(e.getDataContext());
    if (project == null || target == null) return;
    MavenProjectsManager manager = MavenProjectsManager.getInstance(project);
    List<MavenProject> deps = buildOrder(target, maven -> workspaceDeps(manager, maven));
    List<Step> steps = new ArrayList<>();
    for (MavenProject dep : deps) steps.add(new Step(dep, GOAL_INSTALL, true));
    steps.add(new Step(target, GOAL_PACKAGE, false));
    run(project, manager, steps, 0);
  }

  /**
   * 이 프로젝트의 디펜던시 가운데 Maven 창에 올라와 있고 무시되지 않은 프로젝트(IntelliJ 가 소스 모듈로 붙이는 것과 같은 기준: groupId · artifactId · version 일치).
   * 닫은 저장소는 Maven 에서 무시되므로 install 하지 않는다(그 jar 를 쓰기로 한 것).
   * shortcut: 의존 프로젝트의 부모 pom 은 따로 install 하지 않는다. 워크스페이스 부모 pom 을 고치는 일이 생기면 부모도 순서에 넣는다.
   */
  private static List<MavenProject> workspaceDeps(MavenProjectsManager manager, MavenProject maven) {
    List<MavenProject> result = new ArrayList<>();
    for (MavenArtifact artifact : maven.getDependencies()) {
      MavenProject dep = manager.findProject(artifact);
      if (dep != null && dep != maven && !manager.isIgnored(dep) && !result.contains(dep)) result.add(dep);
    }
    return result;
  }

  /**
   * target 이 쓰는 것들을 쓰이는 쪽보다 먼저 오게 늘어놓는다(target 은 빼고). 서로 쓰는 고리가 있어도 한 번씩만 넣고 멈춘다.
   */
  static <T> List<T> buildOrder(T target, Function<T, List<T>> deps) {
    List<T> order = new ArrayList<>();
    Set<T> seen = new HashSet<>();
    seen.add(target);
    visit(target, deps, seen, order);
    return order;
  }

  private static <T> void visit(T node, Function<T, List<T>> deps, Set<T> seen, List<T> order) {
    for (T dep : deps.apply(node)) {
      if (!seen.add(dep)) continue;
      visit(dep, deps, seen, order);
      order.add(dep);
    }
  }

  private record Step(MavenProject maven, String goal, boolean skipTests) {}

  /** steps[index] 를 돌리고, 끝나 성공이면 다음 단계를 돌린다. EDT 에서 부른다. */
  private static void run(Project project, MavenProjectsManager manager, List<Step> steps, int index) {
    if (project.isDisposed() || index >= steps.size()) return;
    Step step = steps.get(index);
    MavenExplicitProfiles profiles = manager.getExplicitProfiles();
    MavenRunnerParameters params = new MavenRunnerParameters(true, step.maven().getDirectory(), step.maven().getFile().getName(),
                                                             List.of(step.goal()), profiles.getEnabledProfiles(),
                                                             profiles.getDisabledProfiles());
    MavenRunnerSettings settings = MavenRunner.getInstance(project).getState().clone();
    if (step.skipTests()) settings.setSkipTests(true);
    MavenRunConfigurationType.runConfiguration(project, params, null, settings, new ProgramRunner.Callback() {
      @Override
      public void processStarted(RunContentDescriptor descriptor) {
        ProcessHandler handler = descriptor == null ? null : descriptor.getProcessHandler();
        if (handler == null) return;
        // 끝난 뒤 다음 단계를 한 번만 부른다(붙이는 사이에 끝나면 알림과 아래 확인이 둘 다 볼 수 있다).
        AtomicBoolean done = new AtomicBoolean();
        handler.addProcessListener(new ProcessListener() {
          @Override
          public void processTerminated(@NotNull ProcessEvent event) {
            finished(project, manager, steps, index, done, event.getExitCode());
          }
        });
        // 붙이기 전에 이미 끝났으면 processTerminated 가 오지 않는다. 끝 코드를 모르면 실패로 본다.
        if (handler.isProcessTerminated()) {
          Integer code = handler.getExitCode();
          finished(project, manager, steps, index, done, code == null ? EXIT_UNKNOWN : code);
        }
      }
    });
  }

  private static void finished(Project project, MavenProjectsManager manager, List<Step> steps, int index, AtomicBoolean done, int exitCode) {
    if (!done.compareAndSet(false, true)) return;
    ApplicationManager.getApplication().invokeLater(() -> next(project, manager, steps, index, exitCode), project.getDisposed());
  }

  private static void next(Project project, MavenProjectsManager manager, List<Step> steps, int index, int exitCode) {
    if (exitCode == EXIT_OK) {
      run(project, manager, steps, index + 1);
      return;
    }
    Step step = steps.get(index);
    SyncPanel.balloon(project, true, SyncBundle.message("package.deps.failed.title"),
                      SyncBundle.message("package.deps.failed", step.maven().getDisplayName(), step.goal()));
  }
}
