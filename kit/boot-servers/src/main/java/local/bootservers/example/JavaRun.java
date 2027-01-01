package local.bootservers.example;

import local.bootservers.BootServersBundle;
import local.bootservers.lambda.LambdaBench;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.projectRoots.JavaSdk;
import com.intellij.openapi.projectRoots.ProjectJdkTable;
import com.intellij.openapi.projectRoots.Sdk;
import com.intellij.openapi.roots.ProjectRootManager;
import com.intellij.openapi.util.SystemInfo;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/** 자바 예제를 돌리는 데 같이 쓰는 것: JDK 고르기 · 끝난 상태 글. */
public final class JavaRun {

    public record Jdk(Path java, String label) {
    }

    public interface Body {
        ExampleSource.Done run(LambdaBench.Run run, Jdk jdk) throws IOException;
    }

    private JavaRun() {
    }

    /** 돌릴 JDK 가 없으면 Problem. */
    public static ExampleSource.Job job(Project project, Body body) {
        Jdk jdk = findJdk(project);
        if (jdk == null) {
            throw new ExampleSource.Problem(BootServersBundle.message("example.jdk.missing", LambdaBench.MIN_FEATURE));
        }
        LambdaBench.Run run = new LambdaBench.Run();
        return new ExampleSource.Job() {
            @Override
            public ExampleSource.Done run() throws IOException {
                return body.run(run, jdk);
            }

            @Override
            public void stop() {
                run.stop();
            }
        };
    }

    /** ok 는 오류 없이 끝났을 때의 상태 글(걸린 시간 · JDK 는 여기서 붙인다). */
    public static ExampleSource.Done done(List<ExampleSource.Result> results, int selected, LambdaBench.Result r, String ok, boolean okFailed, Jdk jdk) {
        String seconds = String.format(Locale.ROOT, "%.2f", r.elapsedMs() / 1000.0);
        String status;
        boolean failed = true;
        if (r.timedOut()) {
            status = BootServersBundle.message("example.status.timeout", LambdaBench.TIMEOUT_MS / 1000);
        } else if (r.truncated()) {
            status = BootServersBundle.message("example.status.truncated");
        } else if (r.cancelled()) {
            status = BootServersBundle.message("example.status.stopped");
        } else if (!r.compiled()) {
            status = BootServersBundle.message("example.status.compile", seconds);
        } else if (r.failed()) {
            status = BootServersBundle.message("example.status.error", seconds);
        } else {
            status = BootServersBundle.message("example.status.ok", ok, seconds, jdk.label());
            failed = okFailed;
        }
        return new ExampleSource.Done(results, failed ? 0 : selected, status, failed, List.of());
    }

    /** 프로젝트 JDK, 아니면 등록된 JDK 중 가장 높은 버전, 그것도 없으면 컴파일러가 든 IDE 실행 환경. 모두 MIN_FEATURE 이상. */
    public static @Nullable Jdk findJdk(Project project) {
        Sdk projectSdk = ProjectRootManager.getInstance(project).getProjectSdk();
        Jdk jdk = usable(projectSdk, "example.jdk.project");
        if (jdk != null) {
            return jdk;
        }
        Sdk best = null;
        for (Sdk sdk : ProjectJdkTable.getInstance().getSdksOfType(JavaSdk.getInstance())) {
            if (usable(sdk, "example.jdk.registered") != null
                    && (best == null || LambdaBench.feature(sdk.getVersionString()) > LambdaBench.feature(best.getVersionString()))) {
                best = sdk;
            }
        }
        if (best != null) {
            return usable(best, "example.jdk.registered");
        }
        // IDE 실행 환경은 javac 가 든 모듈(jdk.compiler)이 있어야 소스 실행이 된다
        if (Runtime.version().feature() >= LambdaBench.MIN_FEATURE && ModuleLayer.boot().findModule("jdk.compiler").isPresent()) {
            Path java = LambdaBench.javaIn(Path.of(System.getProperty("java.home")), SystemInfo.isWindows);
            if (java != null) {
                return new Jdk(java, BootServersBundle.message("example.jdk.ide", Runtime.version().feature()));
            }
        }
        return null;
    }

    private static @Nullable Jdk usable(@Nullable Sdk sdk, String labelKey) {
        if (sdk == null || !(sdk.getSdkType() instanceof JavaSdk) || sdk.getHomePath() == null) {
            return null;
        }
        int feature = LambdaBench.feature(sdk.getVersionString());
        if (feature < LambdaBench.MIN_FEATURE) {
            return null;
        }
        Path java = LambdaBench.javaIn(Path.of(sdk.getHomePath()), SystemInfo.isWindows);
        return java == null ? null : new Jdk(java, BootServersBundle.message(labelKey, sdk.getName(), feature));
    }
}
