package ei.db.mybatis;

import com.intellij.execution.ExecutionException;
import com.intellij.execution.configurations.GeneralCommandLine;
import com.intellij.execution.process.ProcessOutput;
import com.intellij.openapi.util.SystemInfo;
import ei.db.EiDbBundle;
import ei.db.front.JavacErrors;
import ei.db.front.TestErrors;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.jar.Attributes;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.stream.Stream;

/** {@link TryCompile} 이 컴파일해 둔 것으로 JUnit 테스트를 돌린다. Spring 을 띄우거나 DB 에 붙는 테스트는 돌리지 않는다. */
final class TryTests {
  private static final String MAIN = "MoaTests";
  private static final String ENGINE = "junit-platform-engine";
  private static final String LAUNCHER = "junit-platform-launcher";
  private static final int TIMEOUT_MILLIS = 300_000;
  private static final int SAID = 300;

  private TryTests() {}

  /** tests 는 돌려 볼 파일들(절대 경로), outs 는 컴파일한 폴더들(뒤 모듈부터). notes 에는 돌리지 못한 것을 더한다. */
  static TestErrors.Ran run(List<TryCompile.Unit> units, Set<String> tests, List<Path> outs, Path temp, List<String> notes, BooleanSupplier stop) throws IOException, ExecutionException {
    List<JavacErrors.Error> errors = new ArrayList<>();
    int count = 0;
    int heavy = 0;
    int broken = 0;
    for (int i = 0; i < units.size(); i++) {
      TryCompile.Unit u = units.get(i);
      if (!u.part().tests()) continue;
      Map<String, String> classes = new LinkedHashMap<>();
      // outs 는 units 의 거꾸로다.
      Path src = outs.get(units.size() - 1 - i).resolveSibling("src");
      for (Map.Entry<String, String> f : u.files().entrySet()) {
        Path copy = src.resolve(f.getValue());
        if (!tests.contains(f.getKey()) || !Files.isRegularFile(copy)) continue;
        String text = Files.readString(copy);
        if (!TestErrors.junitTest(text)) continue;
        // 전부터 컴파일이 안 되던 테스트 하나 때문에 나머지를 못 돌리면 안 된다.
        if (TestErrors.light(text) && !compiled(outs, f.getValue())) broken++;
        else if (TestErrors.light(text)) classes.put(f.getValue().replaceFirst("\\.java$", "").replace('/', '.'), f.getKey());
        else heavy++;
      }
      if (classes.isEmpty() || stop.getAsBoolean()) continue;
      List<String> classpath = new ArrayList<>();
      for (Path o : outs) classpath.add(o.toString());
      classpath.addAll(u.runtime());
      String runner = runner(classpath);
      if (runner == null) {
        notes.add(EiDbBundle.message("ai.act.junit.nolauncher"));
        continue;
      }
      Path at = Files.createDirectories(temp.resolve(String.valueOf(i)));
      TestErrors.Ran r = run(u, runner, classpath, List.copyOf(classes.keySet()), at, notes, stop);
      count += r.count();
      for (JavacErrors.Error e : r.errors()) errors.add(new JavacErrors.Error(classes.getOrDefault(e.file().replaceFirst("\\$.*", ""), e.file()), e.line(), e.message(), "", e.detail()));
    }
    if (broken > 0) notes.add(EiDbBundle.message("ai.act.junit.broken", broken));
    if (heavy > 0) notes.add(EiDbBundle.message("ai.act.junit.heavy", heavy));
    return new TestErrors.Ran(errors, count);
  }

  private static boolean compiled(List<Path> outs, String source) {
    for (Path o : outs) if (Files.isRegularFile(o.resolve(source.replaceFirst("\\.java$", ".class")))) return true;
    return false;
  }

  private static TestErrors.Ran run(TryCompile.Unit u, String runner, List<String> classpath, List<String> classes, Path at, List<String> notes, BooleanSupplier stop) throws IOException, ExecutionException {
    Path source = at.resolve(MAIN + ".java");
    Files.writeString(source, runner, StandardCharsets.UTF_8);
    Path jar = jar(at.resolve("classpath.jar"), classpath);
    ProcessOutput made = run(at, stop, u.javac().toString(), "-proc:none", "-encoding", "UTF-8", "-cp", jar.toString(), "-d", at.toString(), source.toString());
    if (made.getExitCode() != 0) return failed(made, notes);
    Path report = at.resolve("report");
    List<String> args = new ArrayList<>(List.of(u.javac().resolveSibling(SystemInfo.isWindows ? "java.exe" : "java").toString(), "-Dfile.encoding=UTF-8", "-Djava.awt.headless=true",
                                                "-cp", jar + File.pathSeparator + at, MAIN, report.toString()));
    args.addAll(classes);
    ProcessOutput ran = run(at, stop, args.toArray(String[]::new));
    if (stop.getAsBoolean()) return new TestErrors.Ran(List.of(), 0);
    if (ran.isTimeout()) notes.add(EiDbBundle.message("ai.act.junit.failed", EiDbBundle.message("ai.act.compile.timeout")));
    else if (!Files.isRegularFile(report)) return failed(ran, notes);
    else return TestErrors.junit(Files.readString(report));
    return new TestErrors.Ran(List.of(), 0);
  }

  private static TestErrors.Ran failed(ProcessOutput out, List<String> notes) {
    String said = out.getStdout().replaceAll("(?m)^Picked up .*\\R?", "").strip();
    notes.add(EiDbBundle.message("ai.act.junit.failed", said.length() <= SAID ? said : said.substring(0, SAID) + "…"));
    return new TestErrors.Ran(List.of(), 0);
  }

  private static ProcessOutput run(Path at, BooleanSupplier stop, String... command) throws ExecutionException {
    GeneralCommandLine line = new GeneralCommandLine(command).withCharset(StandardCharsets.UTF_8).withRedirectErrorStream(true).withWorkDirectory(at.toFile());
    line.withEnvironment("JAVA_TOOL_OPTIONS", "").withEnvironment("JDK_JAVAC_OPTIONS", "");
    return TryRun.run(line, TIMEOUT_MILLIS, stop);
  }

  /** 윈도우의 명령 길이 한도를 넘지 않게 classpath 를 jar 의 Class-Path 에 적는다. Java 8 에도 통한다. */
  private static Path jar(Path jar, List<String> classpath) throws IOException {
    StringBuilder b = new StringBuilder();
    for (String c : classpath) if (Files.exists(Path.of(c))) b.append(Path.of(c).toUri().toASCIIString()).append(' ');
    Manifest m = new Manifest();
    m.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
    m.getMainAttributes().put(Attributes.Name.CLASS_PATH, b.toString().strip());
    try (OutputStream out = Files.newOutputStream(jar); JarOutputStream made = new JarOutputStream(out, m)) {
      made.finish();
    }
    return jar;
  }

  /** 이 classpath 로 돌릴 수 있는 글. 필요한 launcher 가 PC 에 있으면 classpath 에 더한다. 없으면 null. */
  private static @Nullable String runner(List<String> classpath) throws IOException {
    boolean four = false;
    for (String c : List.copyOf(classpath)) {
      String name = new File(c).getName();
      if (name.startsWith(LAUNCHER)) return TestErrors.RUNNER;
      if (name.matches("junit-4.*\\.jar")) four = true;
      if (!name.startsWith(ENGINE)) continue;
      Path launcher = launcher(Path.of(c));
      if (launcher == null) return null;
      classpath.add(launcher.toString());
      return TestErrors.RUNNER;
    }
    return four ? TestErrors.RUNNER4 : null;
  }

  /** engine 과 같은 저장소(~/.m2 · Gradle 캐시)에 받아 둔 같은 판의 launcher. */
  private static @Nullable Path launcher(Path engine) throws IOException {
    String name = engine.getFileName().toString().replace(ENGINE, LAUNCHER);
    for (Path d = engine.getParent(); d != null && d.getFileName() != null; d = d.getParent()) {
      if (!d.getFileName().toString().equals(ENGINE)) continue;
      Path other = d.resolveSibling(LAUNCHER);
      if (!Files.isDirectory(other)) return null;
      try (Stream<Path> all = Files.walk(other, 3)) {
        return all.filter(p -> p.getFileName().toString().equals(name)).findFirst().orElse(null);
      }
    }
    return null;
  }

  /** 테스트 실패를 먼저 볼 소스에 달고, 어느 테스트인지 글에 적는다. */
  static List<JavacErrors.Error> real(List<JavacErrors.Error> errors, List<TryCompile.Source> sources) {
    List<String> changed = new ArrayList<>();
    for (TryCompile.Source s : sources) changed.add(s.path());
    List<JavacErrors.Error> out = new ArrayList<>();
    for (JavacErrors.Error e : errors) {
      String target = TestErrors.target(e.file(), changed);
      boolean own = target.equals(e.file());
      String where = e.file().substring(e.file().lastIndexOf('/') + 1) + (e.line() > 0 ? ":" + e.line() : "");
      out.add(new JavacErrors.Error(target, own ? e.line() : 0, EiDbBundle.message("ai.act.front.testfailed", e.message()), "", (own ? "" : where + "\n") + e.detail()));
    }
    return out;
  }
}
