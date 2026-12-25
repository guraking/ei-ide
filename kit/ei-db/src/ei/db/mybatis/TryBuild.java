package ei.db.mybatis;

import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.project.Project;
import ei.db.EiDbBundle;
import ei.db.front.JavacErrors;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/** 고친 소스를 프로젝트에 쓰지 않고 돌려 본다: 자바는 {@link TryCompile}, 화면은 {@link TryFront}. 다시 고친 뒤 이어서 돌릴 수 있고, 다 쓰면 닫는다. 작업 스레드에서 쓴다. */
final class TryBuild implements AutoCloseable {
  private static final Pattern FRONT = Pattern.compile(".*\\.(?:vue|[cm]?[jt]sx?|s?css|sass|less|styl)");

  /** passed 는 통과한 것마다 한 줄, notes 는 돌리지 못한 것과 까닭, steps 는 통과한 일의 수(타입 체크 · 빌드 · 테스트). errors 는 새로 생긴 에러(file 은 절대 경로), old 는 원래 있던 에러 수. */
  record Result(List<JavacErrors.Error> errors, int old, List<String> passed, List<String> notes, int steps) {
    /** 이만큼이 was 보다 나아졌는가. 앞에서 멈추던 것이 풀리면 뒤의 에러가 새로 보여 수가 늘 수 있다. */
    boolean better(Result was) {
      if (steps != was.steps) return steps > was.steps;
      if (errors.size() < was.errors.size()) return true;
      for (JavacErrors.Error e : errors) for (JavacErrors.Error o : was.errors) if (e.file().equals(o.file())) return false;
      return true;
    }
  }

  private final Project project;
  private final Map<Path, TryFront> fronts = new HashMap<>();
  /** 앞에 돌린 자바와 그 결과. 화면만 다시 고쳤으면 다시 돌리지 않는다. */
  private List<TryCompile.Source> java = List.of();
  private @Nullable TryCompile.Result javaRan;

  TryBuild(Project project) { this.project = project; }

  /** 돌려 볼 수 있는 파일인가. */
  static boolean covers(String path) { return path.endsWith(".java") || front(path) != null; }

  private static @Nullable Path front(String path) { return FRONT.matcher(path).matches() ? TryFront.root(path) : null; }

  /** sources 는 모두 {@link #covers} 인 파일. 멈췄으면 ProcessCanceledException. */
  Result run(List<TryCompile.Source> sources, Consumer<String> say, BooleanSupplier stop) {
    List<JavacErrors.Error> errors = new ArrayList<>();
    List<String> passed = new ArrayList<>();
    List<String> notes = new ArrayList<>();
    int old = 0;
    int steps = 0;
    List<TryCompile.Source> javas = new ArrayList<>();
    Map<Path, List<TryCompile.Source>> webs = new LinkedHashMap<>();
    for (TryCompile.Source s : sources) {
      if (s.path().endsWith(".java")) javas.add(s);
      else webs.computeIfAbsent(front(s.path()), k -> new ArrayList<>()).add(s);
    }
    if (!javas.isEmpty()) {
      if (javaRan == null || !java.equals(javas)) {
        say.accept(EiDbBundle.message("ai.act.compiling"));
        javaRan = TryCompile.run(project, javas, say, stop);
        java = List.copyOf(javas);
      }
      if (stop.getAsBoolean()) throw new ProcessCanceledException();
      TryCompile.Result r = javaRan;
      errors.addAll(r.errors());
      old += r.old();
      notes.addAll(r.notes());
      if (r.failed() != null) notes.add(EiDbBundle.message("ai.act.compile.failed", r.failed()));
      else if (r.errors().isEmpty() || r.tests() > 0) {
        steps += r.errors().isEmpty() ? 2 : 1;
        passed.add(EiDbBundle.message("ai.act.compile.ok", r.files()) + (r.tests() > 0 ? " " + EiDbBundle.message("ai.act.junit.ok", r.tests()) : ""));
      }
    }
    for (Map.Entry<Path, List<TryCompile.Source>> w : webs.entrySet()) {
      TryFront.Result r = fronts.computeIfAbsent(w.getKey(), TryFront::of).run(w.getValue(), say, stop);
      errors.addAll(r.errors());
      old += r.old();
      steps += r.passed().size();
      if (!r.passed().isEmpty()) passed.add(EiDbBundle.message("ai.act.front.ok", w.getKey().getFileName(), String.join(" · ", r.passed())));
      for (String n : r.notes()) notes.add(webs.size() > 1 ? w.getKey().getFileName() + ": " + n : n);
    }
    return new Result(errors, old, passed, notes, steps);
  }

  @Override
  public void close() { for (TryFront f : fronts.values()) f.close(); }
}
