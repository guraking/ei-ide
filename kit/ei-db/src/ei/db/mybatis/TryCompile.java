package ei.db.mybatis;

import com.intellij.execution.configurations.GeneralCommandLine;
import com.intellij.execution.process.ProcessOutput;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.compiler.CompilerPaths;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.module.LanguageLevelUtil;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.module.ModuleManager;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.projectRoots.JavaSdk;
import com.intellij.openapi.projectRoots.JavaSdkVersion;
import com.intellij.openapi.projectRoots.ProjectJdkTable;
import com.intellij.openapi.projectRoots.Sdk;
import com.intellij.openapi.roots.ModuleRootManager;
import com.intellij.openapi.roots.OrderEnumerator;
import com.intellij.openapi.roots.ProjectFileIndex;
import com.intellij.openapi.util.SystemInfo;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.pom.java.LanguageLevel;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.search.PsiSearchHelper;
import com.intellij.psi.search.UsageSearchContext;
import com.intellij.util.PathsList;
import ei.db.EiDbBundle;
import ei.db.ai.AiCuts;
import ei.db.front.JavacErrors;
import ei.db.front.TestErrors;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * 고친 자바 글을 소스에 쓰지 않고 컴파일해 본다: 고친 파일 · 그 클래스를 쓰는 파일 · 아직 빌드하지 않은 파일을 임시 폴더에 두고
 * 모듈의 JDK 와 classpath 로 javac 를 돌린다. 에러가 없으면 고친 클래스를 쓰는 JUnit 테스트도 돌린다. 고치기 전 글도 같이 컴파일해 원래 있던 에러 · 실패는 뺀다. 작업 스레드에서 부른다.
 */
final class TryCompile {
  private static final Logger LOG = Logger.getInstance(TryCompile.class);
  /** 고친 클래스를 쓰는 파일은 이만큼까지 같이 컴파일한다. */
  private static final int USERS = 300;
  /** 빌드한 적이 없는 모듈의 파일도 이만큼까지는 같이 컴파일한다. */
  private static final int STALE = 3_000;
  private static final int TIMEOUT_MILLIS = 300_000;
  private static final String MODULE_INFO = "module-info.java";

  /** 고친 파일 하나. path 는 절대 경로, file 은 새 파일이면 null, dir 은 있는 폴더 가운데 가장 가까운 것, before 는 새 파일이면 빈 글. */
  record Source(String path, @Nullable VirtualFile file, VirtualFile dir, String before, String after) {}

  /** errors 는 새로 생긴 에러(file 은 절대 경로), old 는 원래 있던 에러 수, files 는 컴파일한 파일 수, tests 는 통과한 테스트 수, notes 는 돌리지 못한 테스트를 알리는 글, failed 는 컴파일해 보지 못한 까닭(해 봤으면 null). */
  record Result(List<JavacErrors.Error> errors, int old, int files, int tests, List<String> notes, @Nullable String failed) {
    static Result failed(String why) { return new Result(List.of(), 0, 0, 0, List.of(), why); }
  }

  /** 모듈 하나의 main 이나 test. */
  record Part(Module module, boolean tests) {}

  /** 컴파일할 것 하나: 파일(절대 경로) → 임시 폴더 안의 자리. runtime 은 돌릴 때의 classpath(테스트일 때만). */
  record Unit(Part part, Path javac, String level, List<String> classpath, List<String> runtime, List<String> processors, Map<String, String> files) {}

  private TryCompile() {}

  /** say 에는 테스트를 돌릴 때 하는 일을 적는다. */
  static Result run(Project project, List<Source> sources, Consumer<String> say, BooleanSupplier stop) {
    Path temp = null;
    try {
      List<Unit> units = new ArrayList<>();
      // 고친 클래스를 쓰는 테스트 파일들.
      Set<String> tests = new LinkedHashSet<>();
      String why = ReadAction.nonBlocking(() -> {
        units.clear();
        tests.clear();
        return plan(project, sources, units, tests);
      }).inSmartMode(project).expireWhen(() -> project.isDisposed() || stop.getAsBoolean()).executeSynchronously();
      if (why != null) return Result.failed(why);
      temp = Files.createTempDirectory("moa-ai-compile");
      Map<String, String> after = new LinkedHashMap<>();
      Map<String, String> before = new LinkedHashMap<>();
      for (Source s : sources) {
        after.put(s.path(), s.after());
        before.put(s.path(), s.file() == null ? null : s.before());
      }
      int files = 0;
      int old = 0;
      List<Path> outs = new ArrayList<>();
      List<Path> outsBefore = new ArrayList<>();
      // 고친 파일이 아직 안 나온 모듈은 고치기 전 · 후가 같아 한 번만 컴파일한다.
      boolean touched = false;
      for (int i = 0; i < units.size(); i++) {
        if (stop.getAsBoolean()) return Result.failed(EiDbBundle.message("ai.stopped"));
        Unit u = units.get(i);
        files += u.files().size();
        Path at = temp.resolve("a" + i);
        List<JavacErrors.Error> now = compile(project, u, after, at, outs, stop);
        outs.add(0, at.resolve("out"));
        for (Source s : sources) touched |= u.files().containsKey(s.path());
        if (!touched) {
          outsBefore.add(0, at.resolve("out"));
          old += now.size();
          continue;
        }
        if (now.isEmpty() && i == units.size() - 1) continue;
        // 에러가 있거나 뒤에 볼 모듈이 있으면 고치기 전 것도 컴파일해 견준다.
        Path was = temp.resolve("b" + i);
        List<JavacErrors.Error> had = compile(project, u, before, was, outsBefore, stop);
        outsBefore.add(0, was.resolve("out"));
        old += had.size();
        List<JavacErrors.Error> fresh = JavacErrors.fresh(had, now);
        if (!fresh.isEmpty()) return new Result(fresh, old, files, 0, List.of(), null);
      }
      if (tests.isEmpty() || stop.getAsBoolean()) return new Result(List.of(), old, files, 0, List.of(), null);
      say.accept(EiDbBundle.message("ai.act.front.running", EiDbBundle.message("ai.act.front.tests")));
      List<String> notes = new ArrayList<>();
      TestErrors.Ran ran = TryTests.run(units, tests, outs, temp.resolve("t"), notes, stop);
      List<JavacErrors.Error> failed = ran.errors();
      if (!failed.isEmpty()) {
        for (int i = outsBefore.size(); i < units.size(); i++) {
          Path was = temp.resolve("b" + i);
          compile(project, units.get(i), before, was, outsBefore, stop);
          outsBefore.add(0, was.resolve("out"));
        }
        failed = JavacErrors.fresh(TryTests.run(units, tests, outsBefore, temp.resolve("u"), new ArrayList<>(), stop).errors(), failed);
      }
      if (stop.getAsBoolean()) return Result.failed(EiDbBundle.message("ai.stopped"));
      int broken = ran.errors().size() - failed.size();
      return new Result(TryTests.real(failed, sources), old + broken, files, ran.count() - ran.errors().size(), notes, null);
    }
    catch (com.intellij.openapi.progress.ProcessCanceledException e) {
      return Result.failed(EiDbBundle.message("ai.stopped"));
    }
    catch (IOException | com.intellij.execution.ExecutionException e) {
      LOG.info("AI 가 고친 소스를 컴파일해 보지 못했습니다", e);
      return Result.failed(String.valueOf(e.getMessage()));
    }
    finally {
      if (temp != null) FileUtil.delete(temp.toFile());
    }
  }

  // ---------------------------------------------------------------- 무엇을 컴파일할지

  /** units 를 채운다. 컴파일해 볼 수 없으면 까닭. 읽기 동작 안에서 부른다. */
  private static @Nullable String plan(Project project, List<Source> sources, List<Unit> units, Set<String> tests) {
    ProjectFileIndex index = ProjectFileIndex.getInstance(project);
    Map<Part, Map<String, String>> files = new LinkedHashMap<>();
    Set<String> names = new LinkedHashSet<>();
    for (Source s : sources) {
      VirtualFile near = s.file() != null ? s.file() : s.dir();
      Module m = index.getModuleForFile(near);
      VirtualFile root = index.getSourceRootForFile(near);
      if (m == null || root == null) return EiDbBundle.message("ai.act.compile.nomodule", s.path().substring(s.path().lastIndexOf('/') + 1));
      files.computeIfAbsent(new Part(m, index.isInTestSourceContent(near)), k -> new TreeMap<>()).put(s.path(), s.path().substring(root.getPath().length() + 1));
      if (s.file() != null) names.add(s.file().getNameWithoutExtension());
      if (index.isInTestSourceContent(near)) tests.add(s.path());
    }
    Set<Part> changed = new LinkedHashSet<>(files.keySet());
    // 고친 클래스를 쓰는 파일. 메서드를 없애거나 파라미터를 바꾸면 거기서 에러가 난다.
    int[] left = {USERS};
    for (String name : names) {
      PsiSearchHelper.getInstance(project).processCandidateFilesForText(GlobalSearchScope.projectScope(project), UsageSearchContext.IN_CODE, true, name, f -> {
        if (left[0] == 0) return false;
        VirtualFile root = "java".equals(f.getExtension()) ? index.getSourceRootForFile(f) : null;
        Module m = root == null ? null : index.getModuleForFile(f);
        if (m != null && index.isInTestSourceContent(f)) tests.add(f.getPath());
        if (m != null && files.computeIfAbsent(new Part(m, index.isInTestSourceContent(f)), k -> new TreeMap<>()).putIfAbsent(f.getPath(), VfsUtilCore.getRelativePath(f, root)) == null) left[0]--;
        return true;
      });
    }
    // 기대는 모듈부터 차례로. 아직 빌드하지 않은 파일은 classpath 에 없으므로 같이 컴파일한다.
    List<Part> order = new ArrayList<>();
    for (Module m : ModuleManager.getInstance(project).getSortedModules()) {
      order.add(new Part(m, false));
      order.add(new Part(m, true));
    }
    Set<Part> wanted = new LinkedHashSet<>(files.keySet());
    for (Part p : files.keySet()) {
      Set<Module> uses = new LinkedHashSet<>();
      ModuleRootManager.getInstance(p.module()).orderEntries().recursively().forEachModule(uses::add);
      for (Module m : uses) wanted.add(new Part(m, false));
      if (p.tests()) for (Module m : uses) if (files.containsKey(new Part(m, true))) wanted.add(new Part(m, true));
    }
    int[] stale = {STALE};
    for (Part p : order) {
      if (!wanted.contains(p)) continue;
      Map<String, String> all = files.computeIfAbsent(p, k -> new TreeMap<>());
      stale(index, p, all, stale);
      all.values().removeIf(rel -> rel.endsWith(MODULE_INFO));
      if (all.isEmpty()) continue;
      String why = unit(p, all, units);
      if (why != null && changed.contains(p)) return why;
    }
    return units.isEmpty() ? EiDbBundle.message("ai.act.compile.nothing") : null;
  }

  /** 소스보다 오래됐거나 없는 class 파일의 소스를 더한다. */
  private static void stale(ProjectFileIndex index, Part p, Map<String, String> all, int[] left) {
    String out = CompilerPaths.getModuleOutputPath(p.module(), p.tests());
    for (VirtualFile root : ModuleRootManager.getInstance(p.module()).getSourceRoots(p.tests())) {
      if (index.isInTestSourceContent(root) != p.tests()) continue;
      VfsUtilCore.iterateChildrenRecursively(root, f -> f.isDirectory() ? !index.isExcluded(f) : "java".equals(f.getExtension()), f -> {
        if (f.isDirectory()) return true;
        com.intellij.openapi.progress.ProgressManager.checkCanceled();
        String rel = VfsUtilCore.getRelativePath(f, root);
        if (rel == null || rel.endsWith("package-info.java")) return true;
        File built = out == null ? null : new File(out, rel.substring(0, rel.length() - "java".length()) + "class");
        if (built != null && built.lastModified() >= f.getTimeStamp()) return true;
        if (left[0] == 0) return false;
        if (all.putIfAbsent(f.getPath(), rel) == null) left[0]--;
        return true;
      });
    }
  }

  private static Path javac(String home) { return Path.of(home, "bin", SystemInfo.isWindows ? "javac.exe" : "javac"); }

  /** IDE 에 등록된 JDK 가운데 level 을 컴파일할 수 있는 가장 낮은 판의 폴더. 없으면 null. */
  private static @Nullable String fit(LanguageLevel level) {
    String best = null;
    JavaSdkVersion low = null;
    for (Sdk s : ProjectJdkTable.getInstance().getSdksOfType(JavaSdk.getInstance())) {
      JavaSdkVersion v = JavaSdk.getInstance().getVersion(s);
      String home = s.getHomePath();
      if (v == null || home == null || !v.getMaxLanguageLevel().isAtLeast(level) || low != null && v.compareTo(low) >= 0 || !Files.isRegularFile(javac(home))) continue;
      best = home;
      low = v;
    }
    return best;
  }

  private static @Nullable String unit(Part p, Map<String, String> files, List<Unit> units) {
    Sdk sdk = ModuleRootManager.getInstance(p.module()).getSdk();
    String home = sdk == null ? null : sdk.getHomePath();
    if (home == null) return EiDbBundle.message("ai.act.compile.nosdk", p.module().getName());
    LanguageLevel level = LanguageLevelUtil.getEffectiveLanguageLevel(p.module());
    // 모듈의 JDK 가 소스의 자바 판보다 낮으면 그 javac 는 시작도 못 한다. IDE 에 등록된 것 가운데 되는 것을 쓴다.
    if (!level.isPreview() && JavaSdk.getInstance().getVersion(sdk) instanceof JavaSdkVersion own && !own.getMaxLanguageLevel().isAtLeast(level)) {
      String fit = fit(level);
      if (fit == null) return EiDbBundle.message("ai.act.compile.oldjdk", p.module().getName(), level.feature(), own.getDescription());
      AiCuts.note("컴파일", p.module().getName() + " 의 JDK " + own.getDescription() + " 로는 자바 " + level.feature() + " 을 컴파일할 수 없어 대신 씀: " + fit);
      home = fit;
    }
    Path javac = javac(home);
    if (!Files.isRegularFile(javac)) return EiDbBundle.message("ai.act.compile.nojavac", home);
    OrderEnumerator entries = OrderEnumerator.orderEntries(p.module()).recursively().exportedOnly().withoutSdk();
    if (!p.tests()) entries = entries.compileOnly().productionOnly();
    PathsList paths = entries.classes().usingCache().getPathsList();
    List<String> processors = new ArrayList<>();
    for (String jar : paths.getPathList()) if (new File(jar).getName().toLowerCase(Locale.ROOT).matches("lombok-?\\d.*\\.jar|lombok\\.jar")) processors.add(jar);
    List<String> runtime = p.tests() ? OrderEnumerator.orderEntries(p.module()).recursively().withoutSdk().classes().usingCache().getPathsList().getPathList() : List.of();
    units.add(new Unit(p, javac, level.isPreview() ? "" : String.valueOf(level.feature()), paths.getPathList(), runtime, processors, files));
    return null;
  }

  // ---------------------------------------------------------------- javac

  /** texts 에 있는 파일은 그 글로(null 이면 없는 파일), 나머지는 에디터의 지금 글로 컴파일한다. */
  private static List<JavacErrors.Error> compile(Project project, Unit u, Map<String, String> texts, Path at, List<Path> outs, BooleanSupplier stop) throws IOException, com.intellij.execution.ExecutionException {
    Path src = at.resolve("src");
    Path out = at.resolve("out");
    Files.createDirectories(out);
    Files.createDirectories(src);
    Map<String, String> real = new LinkedHashMap<>();
    // -Xmaxerrs 0 은 에러를 모두 적으라는 말이다. 일부만 적으면 고치기 전 것과 견줄 수 없다.
    List<String> args = new ArrayList<>(List.of("-d", slash(out.toString()), "-encoding", "UTF-8", "-nowarn", "-g:source,lines", "-Xmaxerrs", "0",
                                                "-XDshould-stop.ifError=FLOW", "-XDshouldStopPolicyIfError=FLOW"));
    if (!u.level().isEmpty()) args.addAll(List.of("-source", u.level(), "-target", u.level()));
    if (u.processors().isEmpty()) args.add("-proc:none");
    else args.addAll(List.of("-processorpath", slash(String.join(File.pathSeparator, u.processors()))));
    List<String> cp = new ArrayList<>();
    for (Path o : outs) cp.add(o.toString());
    cp.addAll(u.classpath());
    args.addAll(List.of("-classpath", slash(String.join(File.pathSeparator, cp))));
    // 소스 폴더를 뒤지지 않게 비운다. 같이 컴파일할 것은 모두 적는다.
    args.addAll(List.of("-sourcepath", slash(at.resolve("none").toString())));
    for (Map.Entry<String, String> f : u.files().entrySet()) {
      if (stop.getAsBoolean()) return List.of();
      String text = texts.containsKey(f.getKey()) ? texts.get(f.getKey()) : text(project, f.getKey());
      if (text == null) continue;
      Path to = src.resolve(f.getValue());
      Files.createDirectories(to.getParent());
      Files.writeString(to, text, StandardCharsets.UTF_8);
      real.put(slash(to.toString()), f.getKey());
      args.add(slash(to.toString()));
    }
    if (real.isEmpty()) return List.of();
    StringBuilder b = new StringBuilder();
    for (String a : args) b.append('"').append(a).append("\"\n");
    Path file = at.resolve("args");
    Files.writeString(file, b, StandardCharsets.UTF_8);
    GeneralCommandLine line = new GeneralCommandLine(u.javac().toString(), "-J-Duser.language=en", "-J-Duser.country=US", "-J-Dfile.encoding=UTF-8", "-J-Dstderr.encoding=UTF-8", "-J-Dstdout.encoding=UTF-8", "@" + file)
        .withCharset(StandardCharsets.UTF_8).withRedirectErrorStream(true).withWorkDirectory(at.toFile());
    // 회사 PC 의 JAVA_TOOL_OPTIONS 가 언어를 바꾸거나 글을 더하지 않게.
    line.withEnvironment("JAVA_TOOL_OPTIONS", "").withEnvironment("JDK_JAVAC_OPTIONS", "");
    ProcessOutput output = TryRun.run(line, TIMEOUT_MILLIS, stop);
    if (output.isTimeout()) throw new IOException(EiDbBundle.message("ai.act.compile.timeout"));
    List<JavacErrors.Error> errors = new ArrayList<>();
    for (JavacErrors.Error e : JavacErrors.parse(output.getStdout())) errors.add(new JavacErrors.Error(real.getOrDefault(e.file(), e.file()), e.line(), e.message(), e.code(), e.detail()));
    // 파일을 적은 에러가 하나도 없으면 javac 자체가 실패한 것이다(옵션 · 판을 모름 · 메모리 부족).
    if (output.getExitCode() != 0 && errors.stream().allMatch(e -> e.file().isEmpty()) && !stop.getAsBoolean()) throw new IOException(cut(output.getStdout().replaceAll("(?m)^Picked up .*\\R", "").strip()));
    return errors;
  }

  private static String cut(String s) { return s.length() <= 300 ? s : s.substring(0, 300) + "…"; }

  private static @Nullable String text(Project project, String path) {
    return ReadAction.compute(() -> {
      if (project.isDisposed()) return null;
      VirtualFile f = com.intellij.openapi.vfs.LocalFileSystem.getInstance().findFileByPath(path);
      return f == null ? null : MapperFiles.text(f);
    });
  }

  /** 인자 파일에서 \ 는 이스케이프다. */
  private static String slash(String path) { return path.replace('\\', '/'); }
}
