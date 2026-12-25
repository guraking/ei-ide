package ei.db.mybatis;

import com.intellij.execution.ExecutionException;
import com.intellij.execution.configurations.GeneralCommandLine;
import com.intellij.execution.configurations.PathEnvironmentVariableUtil;
import com.intellij.execution.process.ProcessOutput;
import com.intellij.ide.plugins.IdeaPluginDescriptor;
import com.intellij.ide.plugins.PluginManagerCore;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.extensions.PluginId;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.util.SystemInfo;
import com.intellij.openapi.vfs.VirtualFile;
import ei.db.EiDbBundle;
import ei.db.front.BuildErrors;
import ei.db.front.FrontTools;
import ei.db.front.JavacErrors;
import ei.db.front.TestErrors;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * 고친 화면 소스를 프로젝트에 쓰지 않고 돌려 본다: 화면 프로젝트를 임시 폴더에 베끼고 node_modules 는 이어 붙인 뒤,
 * 타입 체크 · 빌드 · 관련 테스트를 차례로 돌린다. 에러가 나면 고치기 전 소스로도 돌려 원래 있던 에러는 뺀다.
 * 여러 번 돌려도 베끼기와 고치기 전 결과는 한 번만 한다. 아무것도 내려받지 않는다. 작업 스레드에서 쓴다.
 */
final class TryFront implements AutoCloseable {
  private static final Logger LOG = Logger.getInstance(TryFront.class);
  private static final String MODULES = "node_modules";
  private static final String PACKAGE = "package.json";
  private static final PluginId SERVERS_PLUGIN = PluginId.getId("local.bootservers");
  /** 베끼지 않는 폴더: 어디에 있든, 그리고 프로젝트 바로 아래의 빌드 결과(더 안쪽의 dist 는 소스일 수 있다). */
  private static final Set<String> NEVER = Set.of(MODULES, ".git", ".svn");
  private static final Set<String> SKIP = Set.of(".idea", "dist", "coverage", "target", ".next", ".nuxt", ".output", ".vite", ".turbo");
  private static final int MAX_FILES = 40_000;
  private static final long MAX_BYTES = 1L << 30;
  private static final int COPIERS = 4;
  /** node_modules 를 찾아 올라가는 폴더 수(모노레포). */
  private static final int UP = 4;
  private static final int TIMEOUT_MILLIS = 600_000;
  private static final String OLD_SSL = "ERR_OSSL_EVP_UNSUPPORTED";
  private static final String OLD_SSL_OPTION = "--openssl-legacy-provider";
  private static final int SAID = 300;

  /** passed 는 통과한 것들의 이름, notes 는 돌리지 못한 것과 까닭. 나머지는 TryCompile.Result 와 같다. */
  record Result(List<JavacErrors.Error> errors, int old, List<String> passed, List<String> notes) {}

  private enum Stage { TYPES, BUILD, TESTS }

  /** 단계 하나를 돌린 결과. failed 는 도구 자체를 돌리지 못한 까닭. */
  private record Ran(List<JavacErrors.Error> errors, int count, @Nullable String failed) {}

  private final Path root;
  private Path temp;
  private Path app;
  private final List<Path> modules = new ArrayList<>();
  private String node;
  /** 임시 폴더에 지금 들어 있는 고친 글(app 기준 경로 → 글, 없는 파일이면 null). */
  private final Map<String, String> written = new HashMap<>();
  /** 고치기 전 소스로 돌린 결과. 고친 파일에 따라 돌리는 테스트가 달라져 명령으로 찾는다. */
  private final Map<List<FrontTools.Command>, Ran> had = new HashMap<>();
  private final Map<String, String> originals = new LinkedHashMap<>();
  private String extraOptions = "";

  private TryFront(Path root) { this.root = root; }

  /** 이 파일이 든 화면 프로젝트의 폴더(package.json 이 있는 가장 가까운 곳). 저장소 안에 없으면 null. */
  static @Nullable Path root(String path) {
    for (Path d = Path.of(path).getParent(); d != null; d = d.getParent()) {
      if (Files.isRegularFile(d.resolve(PACKAGE))) return d;
      if (repository(d)) return null;
    }
    return null;
  }

  private static boolean repository(Path dir) { return Files.exists(dir.resolve(".git")) || Files.exists(dir.resolve(".svn")); }

  static TryFront of(Path root) { return new TryFront(root); }

  /** say 에는 지금 하는 일을 적는다. 돌려 볼 수 없으면 notes 에 까닭만 있다. 멈췄으면 ProcessCanceledException. */
  Result run(List<TryCompile.Source> sources, Consumer<String> say, BooleanSupplier stop) {
    List<String> passed = new ArrayList<>();
    List<String> notes = new ArrayList<>();
    try {
      if (app == null) {
        say.accept(EiDbBundle.message("ai.act.front.copying"));
        String why;
        try {
          why = prepare(stop);
        }
        catch (IOException | ExecutionException e) {
          close();
          throw e;
        }
        if (why != null) return new Result(List.of(), 0, passed, List.of(why));
      }
      Map<String, String> after = new LinkedHashMap<>();
      for (TryCompile.Source s : sources) {
        String rel = root.relativize(Path.of(s.path())).toString().replace('\\', '/');
        after.put(rel, s.after());
        originals.putIfAbsent(rel, s.file() == null ? null : s.before());
      }
      int old = 0;
      for (Stage stage : Stage.values()) {
        List<FrontTools.Command> commands = commands(stage, after.keySet());
        if (commands.isEmpty()) {
          if (stage == Stage.BUILD) notes.add(EiDbBundle.message("ai.act.front.nobuild"));
          continue;
        }
        String name = EiDbBundle.message("ai.act.front." + stage.name().toLowerCase(java.util.Locale.ROOT));
        say.accept(EiDbBundle.message("ai.act.front.running", name));
        write(after);
        Ran now = ran(stage, commands, stop);
        if (now.failed != null) {
          notes.add(EiDbBundle.message("ai.act.front.failed", name, now.failed));
          continue;
        }
        List<JavacErrors.Error> fresh = now.errors;
        if (!fresh.isEmpty()) {
          if (!had.containsKey(commands)) {
            say.accept(EiDbBundle.message("ai.act.front.before", name));
            write(originals);
            had.put(commands, ran(stage, commands, stop));
          }
          Ran was = had.get(commands);
          if (was.failed != null) {
            notes.add(EiDbBundle.message("ai.act.front.failed", name, was.failed));
            continue;
          }
          fresh = JavacErrors.fresh(was.errors, now.errors);
          old += now.errors.size() - fresh.size();
        }
        if (!fresh.isEmpty()) return new Result(real(stage, fresh, after), old, passed, notes);
        // 원래 빌드가 안 되던 소스면 뒤에 가려진 에러가 있을 수 있다.
        if (stage == Stage.BUILD && !now.errors.isEmpty()) notes.add(EiDbBundle.message("ai.act.front.wasbroken", now.errors.get(0).text()));
        else if (stage != Stage.TESTS) passed.add(name);
        else if (now.count > now.errors.size()) passed.add(EiDbBundle.message("ai.act.front.tested", now.count - now.errors.size()));
      }
      return new Result(List.of(), old, passed, notes);
    }
    catch (IOException | ExecutionException e) {
      LOG.info("고친 화면 소스를 돌려 보지 못했습니다", e);
      notes.add(EiDbBundle.message("ai.act.compile.failed", String.valueOf(e.getMessage())));
      return new Result(List.of(), 0, passed, notes);
    }
  }

  // ---------------------------------------------------------------- 돌리기

  private List<FrontTools.Command> commands(Stage stage, Set<String> changed) throws IOException {
    boolean tests = false;
    for (String c : changed) tests |= TestErrors.test(c);
    if (stage == Stage.TYPES) return FrontTools.types(app, modules, temp, tests);
    FrontTools.Command c = stage == Stage.BUILD ? FrontTools.build(app, modules, temp.resolve("out")) : FrontTools.tests(app, modules, List.copyOf(changed), report());
    return c == null ? List.of() : List.of(c);
  }

  private Path report() { return temp.resolve("tests.json"); }

  private Ran ran(Stage stage, List<FrontTools.Command> commands, BooleanSupplier stop) throws IOException, ExecutionException {
    List<JavacErrors.Error> errors = new ArrayList<>();
    int count = 0;
    Files.deleteIfExists(report());
    for (FrontTools.Command c : commands) {
      ProcessOutput out = node(c, stop);
      String text = out.getStdout();
      if (extraOptions.isEmpty() && text.contains(OLD_SSL)) {
        // 옛 webpack 은 Node 17 부터 이 옵션이 있어야 돈다.
        extraOptions = OLD_SSL_OPTION;
        out = node(c, stop);
        text = out.getStdout();
      }
      if (out.isTimeout()) return new Ran(List.of(), 0, EiDbBundle.message("ai.act.compile.timeout"));
      switch (stage) {
        case TYPES -> {
          List<JavacErrors.Error> found = BuildErrors.types(text, app);
          if (found.isEmpty() && out.getExitCode() != 0) return new Ran(List.of(), 0, said(text));
          errors.addAll(found);
        }
        case BUILD -> errors.addAll(BuildErrors.build(text, app, out.getExitCode() != 0));
        case TESTS -> {
          if (!Files.isRegularFile(report())) return out.getExitCode() == 0 ? new Ran(List.of(), 0, null) : new Ran(List.of(), 0, said(text));
          try {
            TestErrors.Ran r = TestErrors.json(Files.readString(report()), app);
            errors.addAll(r.errors());
            count += r.count();
          }
          catch (IllegalArgumentException e) {
            return new Ran(List.of(), 0, said(text));
          }
        }
      }
    }
    List<JavacErrors.Error> out = new ArrayList<>();
    for (JavacErrors.Error e : errors) out.add(e.code().isEmpty() && e.line() > 0 ? new JavacErrors.Error(e.file(), e.line(), e.message(), line(e), e.detail()) : e);
    return new Ran(out, count, null);
  }

  private String line(JavacErrors.Error e) throws IOException {
    Path p = app.resolve(e.file());
    if (!Files.isRegularFile(p)) return "";
    List<String> lines = new String(Files.readAllBytes(p), StandardCharsets.UTF_8).lines().toList();
    return e.line() <= lines.size() ? lines.get(e.line() - 1).strip() : "";
  }

  /** 도구가 적은 글의 앞부분. */
  private static String said(String text) {
    String s = BuildErrors.plain(text).strip();
    return s.length() <= SAID ? s : s.substring(0, SAID) + "…";
  }

  private ProcessOutput node(FrontTools.Command c, BooleanSupplier stop) throws ExecutionException {
    GeneralCommandLine line = new GeneralCommandLine(node).withParameters(c.args()).withWorkDirectory(app.toFile()).withCharset(StandardCharsets.UTF_8).withRedirectErrorStream(true);
    line.withEnvironment(c.env());
    String options = (c.env().getOrDefault("NODE_OPTIONS", "") + " " + extraOptions).strip();
    line.withEnvironment("NODE_OPTIONS", options).withEnvironment("NO_COLOR", "1").withEnvironment("FORCE_COLOR", "0").withEnvironment("BROWSERSLIST_IGNORE_OLD_DATA", "1");
    String path = System.getenv("PATH");
    line.withEnvironment("PATH", Path.of(node).getParent() + (path == null ? "" : File.pathSeparator + path));
    ProcessOutput out = TryRun.run(line, TIMEOUT_MILLIS, stop);
    if (stop.getAsBoolean()) throw new ProcessCanceledException();
    return out;
  }

  /** 임시 폴더의 에러를 프로젝트의 파일로. 테스트 실패는 먼저 볼 소스에 달고 어느 테스트인지 글에 적는다. */
  private List<JavacErrors.Error> real(Stage stage, List<JavacErrors.Error> errors, Map<String, String> after) throws IOException {
    List<JavacErrors.Error> out = new ArrayList<>();
    for (JavacErrors.Error e : errors) {
      String file = e.file();
      if (stage == Stage.TESTS) {
        String target = TestErrors.target(file, after.keySet());
        if (!target.equals(file)) {
          String where = file + (e.line() > 0 ? ":" + e.line() : "") + (e.code().isEmpty() ? "" : "  " + e.code());
          out.add(new JavacErrors.Error(real(target), 0, EiDbBundle.message("ai.act.front.testfailed", e.message().isEmpty() ? file : e.message()), "", where + "\n" + e.detail()));
          continue;
        }
      }
      // 파일을 알 수 없는 에러는 고친 파일에서 찾게 한다.
      out.add(new JavacErrors.Error(real(file.isEmpty() ? after.keySet().iterator().next() : file), e.line(), stage == Stage.TESTS ? EiDbBundle.message("ai.act.front.testfailed", e.message()) : e.message(), e.code(), e.detail()));
    }
    return out;
  }

  private String real(String rel) { return root.resolve(rel).toString().replace('\\', '/'); }

  // ---------------------------------------------------------------- 임시 폴더

  /** texts 의 글로 바꾸고, 앞에 바꾼 다른 파일은 고치기 전으로 되돌린다. null 은 없는 파일. */
  private void write(Map<String, String> texts) throws IOException {
    Map<String, String> want = new LinkedHashMap<>(originals);
    want.putAll(texts);
    for (Map.Entry<String, String> e : want.entrySet()) {
      if (written.containsKey(e.getKey()) && java.util.Objects.equals(written.get(e.getKey()), e.getValue())) continue;
      Path to = app.resolve(e.getKey());
      if (e.getValue() == null) Files.deleteIfExists(to);
      else {
        Files.createDirectories(to.getParent());
        Files.writeString(to, e.getValue(), StandardCharsets.UTF_8);
      }
      written.put(e.getKey(), e.getValue());
    }
  }

  /** 베끼고 이어 붙인다. 돌려 볼 수 없으면 까닭. */
  private @Nullable String prepare(BooleanSupplier stop) throws IOException, ExecutionException {
    Path top = null;
    modules.clear();
    Path at = root;
    for (int i = 0; i <= UP && at != null; i++, at = at.getParent()) {
      if (Files.isDirectory(at.resolve(MODULES))) {
        top = at;
        modules.add(at.resolve(MODULES));
      }
      // 저장소 밖의 node_modules 는 이 프로젝트의 것이 아니다.
      if (repository(at)) break;
    }
    if (top == null) return EiDbBundle.message("ai.act.front.nomodules", root.getFileName());
    node = findNode();
    if (node == null) return EiDbBundle.message("ai.act.front.nonode");
    // 자리가 늘 같아야 번들러가 node_modules/.cache 에 두는 것이 쌓이지 않는다.
    temp = Files.createDirectories(Path.of(System.getProperty("java.io.tmpdir"))).toRealPath().resolve("moa-ai-front-" + Integer.toHexString(root.toString().hashCode()));
    delete(temp);
    app = temp.resolve("w").resolve(top.relativize(root).toString()).normalize();
    Files.createDirectories(app);
    List<Path> files = new ArrayList<>();
    long[] bytes = {0};
    Files.walkFileTree(root, new SimpleFileVisitor<>() {
      @Override public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes a) throws IOException {
        if (stop.getAsBoolean()) throw new ProcessCanceledException();
        String name = dir.getFileName().toString();
        if (!dir.equals(root) && (NEVER.contains(name) || dir.getParent().equals(root) && SKIP.contains(name) || a.isOther())) return FileVisitResult.SKIP_SUBTREE;
        Files.createDirectories(app.resolve(root.relativize(dir).toString()));
        return FileVisitResult.CONTINUE;
      }
      @Override public FileVisitResult visitFile(Path f, BasicFileAttributes a) {
        if (!Files.isRegularFile(f)) return FileVisitResult.CONTINUE;
        files.add(f);
        bytes[0] += a.size();
        return files.size() > MAX_FILES || bytes[0] > MAX_BYTES ? FileVisitResult.TERMINATE : FileVisitResult.CONTINUE;
      }
      @Override public FileVisitResult visitFileFailed(Path f, IOException e) { return FileVisitResult.CONTINUE; }
    });
    if (files.size() > MAX_FILES || bytes[0] > MAX_BYTES) {
      close();
      return EiDbBundle.message("ai.act.front.big", root.getFileName());
    }
    copy(files, stop);
    // 모노레포면 위 폴더의 설정 파일(tsconfig.base.json 등)도 있어야 한다.
    for (Path d = root.getParent(); !root.equals(top) && d != null && d.startsWith(top); d = d.getParent()) {
      Path to = temp.resolve("w").resolve(top.relativize(d).toString()).normalize();
      try (var all = Files.newDirectoryStream(d)) {
        for (Path f : all) if (Files.isRegularFile(f) && f.toString().matches(".*\\.(?:json|[cm]?[jt]s|ya?ml)|.*[/\\\\]\\.[^/\\\\]+")) Files.copy(f, to.resolve(f.getFileName().toString()), StandardCopyOption.REPLACE_EXISTING);
      }
    }
    for (Path m : modules) link(temp.resolve("w").resolve(top.relativize(m).toString()), m);
    unsaved();
    return null;
  }

  /** 여러 개를 같이 베낀다. 고친 시각은 그대로 둬야 번들러가 앞에 만든 것을 다시 쓴다. */
  private void copy(List<Path> files, BooleanSupplier stop) throws IOException {
    AtomicInteger next = new AtomicInteger();
    AtomicReference<IOException> failed = new AtomicReference<>();
    List<Thread> threads = new ArrayList<>();
    for (int i = 0; i < COPIERS; i++) threads.add(Thread.ofPlatform().daemon().name("moa-ai-front-copy").start(() -> {
      for (int k = next.getAndIncrement(); k < files.size() && failed.get() == null && !stop.getAsBoolean(); k = next.getAndIncrement()) {
        Path f = files.get(k);
        Path to = app.resolve(root.relativize(f).toString());
        try {
          Files.copy(f, to, StandardCopyOption.REPLACE_EXISTING);
          // 읽기 전용 파일이면 베낀 것도 읽기 전용이라 고치고 지울 수 없다.
          if (!to.toFile().canWrite()) to.toFile().setWritable(true);
          Files.setLastModifiedTime(to, Files.getLastModifiedTime(f));
        }
        catch (IOException e) {
          failed.compareAndSet(null, e);
        }
      }
    }));
    try {
      for (Thread t : threads) t.join();
    }
    catch (InterruptedException e) {
      failed.compareAndSet(null, new IOException(e));
      Thread.currentThread().interrupt();
    }
    if (stop.getAsBoolean()) throw new ProcessCanceledException();
    if (failed.get() != null) throw failed.get();
  }

  /** 에디터에서 아직 저장하지 않은 글. */
  private void unsaved() throws IOException {
    Map<Path, String> texts = ReadAction.compute(() -> {
      Map<Path, String> out = new HashMap<>();
      FileDocumentManager m = FileDocumentManager.getInstance();
      for (Document d : m.getUnsavedDocuments()) {
        VirtualFile f = m.getFile(d);
        if (f != null && f.isValid() && f.isInLocalFileSystem() && f.toNioPath().startsWith(root)) out.put(f.toNioPath(), d.getText());
      }
      return out;
    });
    for (Map.Entry<Path, String> e : texts.entrySet()) {
      Path to = app.resolve(root.relativize(e.getKey()).toString());
      if (Files.exists(to)) Files.writeString(to, e.getValue(), StandardCharsets.UTF_8);
    }
  }

  /** PC 에 깔린 Node, 없으면 설치본에 든 Node. */
  private static @Nullable String findNode() {
    String exe = SystemInfo.isWindows ? "node.exe" : "node";
    File own = PathEnvironmentVariableUtil.findInPath(exe);
    if (own != null) return own.getPath();
    IdeaPluginDescriptor servers = PluginManagerCore.getPlugin(SERVERS_PLUGIN);
    if (servers == null) return null;
    Path dir = servers.getPluginPath().resolve("web").resolve("node");
    Path bundled = SystemInfo.isWindows ? dir.resolve(exe) : dir.resolve("bin").resolve(exe);
    return Files.isRegularFile(bundled) ? bundled.toString() : null;
  }

  /** 윈도우의 심볼릭 링크는 관리자 권한이 있어야 해 정션을 쓴다. */
  private static void link(Path link, Path target) throws IOException, ExecutionException {
    if (!SystemInfo.isWindows) {
      Files.createSymbolicLink(link, target);
      return;
    }
    ProcessOutput out = TryRun.run(new GeneralCommandLine("cmd.exe", "/c", "mklink", "/J", link.toString(), target.toString()).withRedirectErrorStream(true), TIMEOUT_MILLIS, () -> false);
    if (!Files.isDirectory(link)) throw new IOException(EiDbBundle.message("ai.act.front.nolink", out.getStdout().strip()));
  }

  @Override
  public void close() {
    if (temp == null) return;
    try {
      delete(temp);
    }
    catch (IOException e) {
      LOG.info("임시 폴더를 다 지우지 못했습니다. 다음에 돌릴 때 지웁니다: " + temp, e);
    }
    temp = null;
    app = null;
  }

  /** 이어 붙인 폴더는 이음만 끊고 안으로 들어가지 않는다. 프로젝트의 node_modules 를 지우면 안 된다. */
  static void delete(Path dir) throws IOException {
    if (!Files.exists(dir, LinkOption.NOFOLLOW_LINKS)) return;
    Path real = dir.toRealPath();
    Files.walkFileTree(dir, new SimpleFileVisitor<>() {
      @Override public FileVisitResult preVisitDirectory(Path d, BasicFileAttributes a) throws IOException {
        // 정션은 폴더이면서 other 이다.
        boolean link = a.isOther() || a.isSymbolicLink() || d.endsWith(MODULES) && !d.toRealPath().startsWith(real);
        if (!link) return FileVisitResult.CONTINUE;
        Files.delete(d);
        return FileVisitResult.SKIP_SUBTREE;
      }
      @Override public FileVisitResult visitFile(Path f, BasicFileAttributes a) throws IOException {
        Files.delete(f);
        return FileVisitResult.CONTINUE;
      }
      @Override public FileVisitResult postVisitDirectory(Path d, IOException e) throws IOException {
        if (e != null) throw e;
        Files.delete(d);
        return FileVisitResult.CONTINUE;
      }
    });
  }
}
