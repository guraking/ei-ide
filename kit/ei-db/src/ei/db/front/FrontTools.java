package ei.db.front;

import ei.db.ai.Json;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 화면 프로젝트(package.json)에 깔린 도구로 타입 체크 · 빌드 · 테스트를 어떻게 돌릴지 정한다. npm 을 거치지 않고 node 로 바로 돌린다. IntelliJ 클래스를 쓰지 않는다. */
public final class FrontTools {
  private FrontTools() {}

  /** node 에 넘길 것(첫째가 도구의 js 파일)과 환경값. */
  public record Command(List<String> args, Map<String, String> env) {}

  private static final int DEPTH = 4;
  private static final Pattern ENV = Pattern.compile("([A-Za-z_]\\w*)=(.*)");
  /** node 로 바로 부르는 번들러의 js 파일. */
  private static final Pattern BUNDLER_JS = Pattern.compile("(?:.*[/\\\\])?node_modules[/\\\\].*?(vite|vue-cli-service|webpack|react-scripts)(?:\\.js)?");
  private static final Pattern WORD = Pattern.compile("(?:\"[^\"]*\"|'[^']*'|[^\\s\"'])+");
  private static final Pattern REFERENCES = Pattern.compile("\"references\"\\s*:\\s*\\[(.*?)]", Pattern.DOTALL);
  private static final Pattern REFERENCE = Pattern.compile("\"path\"\\s*:\\s*\"([^\"]+)\"");
  private static final Pattern NO_FILES = Pattern.compile("\"files\"\\s*:\\s*\\[\\s*]");
  /** 도구 설정 파일만 보는 tsconfig, 테스트만 보는 tsconfig. */
  private static final Pattern NODE_CONFIG = Pattern.compile("(?i).*tsconfig[.-](?:node|vite|config)\\.json");
  private static final Pattern TEST_CONFIG = Pattern.compile("(?i).*tsconfig[.-](?:vitest|jest|tests?|specs?|unit|e2e|cypress|playwright)\\.json");

  /** node_modules 들(가까운 것부터) 안의 파일. 없으면 null. */
  public static @Nullable Path module(List<Path> modules, String file) {
    for (Path m : modules) if (Files.isRegularFile(m.resolve(file))) return m.resolve(file);
    return null;
  }

  // ---------------------------------------------------------------- 타입 체크

  /** 타입 체크 명령들. tsconfig.json 이나 TypeScript 가 없으면 빈 목록. tests 면 테스트 파일도 본다. temp 는 이어서 돌릴 때 쓰는 파일을 둘 폴더. */
  public static List<Command> types(Path app, List<Path> modules, Path temp, boolean tests) throws IOException {
    Path tsc = module(modules, "vue-tsc/bin/vue-tsc.js");
    if (tsc == null) tsc = module(modules, "typescript/bin/tsc");
    Path main = app.resolve("tsconfig.json");
    if (tsc == null || !Files.isRegularFile(main)) return List.of();
    List<String> configs = new ArrayList<>();
    String text = Files.readString(main);
    Matcher refs = REFERENCES.matcher(text);
    if (NO_FILES.matcher(text).find() && refs.find()) {
      Matcher m = REFERENCE.matcher(refs.group(1));
      while (m.find()) {
        Path p = app.resolve(m.group(1)).normalize();
        if (Files.isDirectory(p)) p = p.resolve("tsconfig.json");
        String name = p.getFileName().toString();
        if (Files.isRegularFile(p) && !NODE_CONFIG.matcher(name).matches() && (tests || !TEST_CONFIG.matcher(name).matches())) configs.add(app.relativize(p).toString());
      }
    }
    else configs.add("tsconfig.json");
    Path ts = module(modules, "typescript/package.json");
    // TypeScript 4 부터 --noEmit 과 --incremental 을 같이 쓸 수 있다.
    boolean again = ts != null && major(Files.readString(ts)) >= 4;
    Map<String, String> env = new LinkedHashMap<>();
    for (String script : scripts(app).values()) {
      List<String> words = words(script);
      if (words.contains("vue-tsc") || words.contains("tsc")) env.putAll(env(words));
    }
    List<Command> out = new ArrayList<>();
    for (String c : configs) {
      List<String> args = new ArrayList<>(List.of(tsc.toString(), "--noEmit", "--pretty", "false", "--skipLibCheck", "-p", c));
      if (again) args.addAll(List.of("--incremental", "--tsBuildInfoFile", temp.resolve("types" + out.size() + ".tsbuildinfo").toString()));
      out.add(new Command(args, env));
    }
    return out;
  }

  private static int major(String json) {
    Matcher m = Pattern.compile("\"version\"\\s*:\\s*\"(\\d+)").matcher(json);
    return m.find() ? Integer.parseInt(m.group(1)) : 0;
  }

  // ---------------------------------------------------------------- 빌드

  /** package.json 의 build 가 돌리는 번들러. 결과는 out 에 만든다. 모르는 번들러면 null. */
  public static @Nullable Command build(Path app, List<Path> modules, Path out) {
    Map<String, String> scripts = scripts(app);
    for (String name : List.of("build", "build:prod", "build:production", "build-only", "build:dev")) {
      Command c = scripts.containsKey(name) ? bundler(scripts, scripts.get(name), modules, out, app, 0) : null;
      if (c != null) return c;
    }
    // 스크립트 이름이 다르면 번들러를 부르는 첫 build 스크립트.
    for (Map.Entry<String, String> s : scripts.entrySet()) {
      Command c = s.getKey().contains("build") ? bundler(scripts, s.getValue(), modules, out, app, 0) : null;
      if (c != null) return c;
    }
    return null;
  }

  private static @Nullable Command bundler(Map<String, String> scripts, String script, List<Path> modules, Path out, Path app, int depth) {
    if (depth == DEPTH) return null;
    Map<String, String> env = new LinkedHashMap<>();
    for (String part : script.split("&&|\\|\\||[;|&]")) {
      List<String> words = words(part);
      env.putAll(env(words));
      int at = 0;
      while (at < words.size() && (ENV.matcher(words.get(at)).matches() || List.of("cross-env", "cross-env-shell", "set", "export", "npx", "env").contains(words.get(at)))) at++;
      words = words.subList(at, words.size());
      if (words.isEmpty()) continue;
      List<String> rest = words.subList(1, words.size());
      Command c = switch (words.get(0)) {
        case "vite" -> rest.contains("build") ? tool(modules, "vite/bin/vite.js", without(rest, "--outDir"), List.of("--outDir", out.toString(), "--emptyOutDir", "--minify", "false"), env) : null;
        case "vue-cli-service" -> rest.contains("build") ? tool(modules, "@vue/cli-service/bin/vue-cli-service.js", without(rest, "--dest"), List.of("--dest", out.toString()), env) : null;
        case "webpack" -> tool(modules, "webpack/bin/webpack.js", without(without(rest, "--output-path"), "-o"), List.of("--output-path", out.toString()), env);
        case "react-scripts" -> {
          Map<String, String> more = new LinkedHashMap<>(env);
          more.put("BUILD_PATH", out.toString());
          yield rest.contains("build") ? tool(modules, "react-scripts/bin/react-scripts.js", rest, List.of(), more) : null;
        }
        // Vue CLI 2 가 만든 프로젝트.
        case "node" -> {
          if (rest.contains("build/build.js") && Files.isRegularFile(app.resolve("build/build.js"))) yield new Command(List.copyOf(rest), Map.copyOf(env));
          int js = 0;
          while (js < rest.size() && rest.get(js).startsWith("-")) js++;
          Matcher m = js == rest.size() ? null : BUNDLER_JS.matcher(rest.get(js));
          if (m == null || !m.matches()) yield null;
          if (js > 0) env.merge("NODE_OPTIONS", String.join(" ", rest.subList(0, js)), (a, b) -> a + " " + b);
          yield with(env, bundler(scripts, m.group(1) + " " + String.join(" ", rest.subList(js + 1, rest.size())), modules, out, app, depth + 1));
        }
        case "npm", "yarn", "pnpm", "run-s", "run-p", "npm-run-all", "npm-run-all2" -> {
          // pnpm vite build 처럼 스크립트가 아니라 도구를 부르는 것이 먼저다.
          int tool = !rest.isEmpty() && List.of("exec", "dlx", "run").contains(rest.get(0)) ? 1 : 0;
          Command found = rest.size() <= tool || scripts.containsKey(rest.get(tool)) ? null
                                                                                      : bundler(scripts, String.join(" ", rest.subList(tool, rest.size())), modules, out, app, depth + 1);
          for (String w : rest) {
            String name = w.split("\\s")[0];
            if (found == null && scripts.containsKey(name)) found = bundler(scripts, scripts.get(name), modules, out, app, depth + 1);
          }
          yield with(env, found);
        }
        default -> null;
      };
      if (c != null) return c;
    }
    return null;
  }

  /** 앞에서 정한 환경값을 더한다. 안쪽 스크립트가 정한 것이 먼저다. */
  private static @Nullable Command with(Map<String, String> env, @Nullable Command c) {
    if (c == null) return null;
    Map<String, String> all = new LinkedHashMap<>(env);
    all.putAll(c.env());
    return new Command(c.args(), all);
  }

  private static @Nullable Command tool(List<Path> modules, String file, List<String> given, List<String> ours, Map<String, String> env) {
    Path js = module(modules, file);
    if (js == null) return null;
    List<String> args = new ArrayList<>(List.of(js.toString()));
    for (String g : given) if (!g.equals("--watch") && !g.equals("-w")) args.add(g);
    args.addAll(ours);
    return new Command(args, new LinkedHashMap<>(env));
  }

  /** option 과 그 값을 뺀다. */
  private static List<String> without(List<String> args, String option) {
    List<String> out = new ArrayList<>();
    for (int i = 0; i < args.size(); i++) {
      if (args.get(i).equals(option)) i++;
      else if (!args.get(i).startsWith(option + "=")) out.add(args.get(i));
    }
    return out;
  }

  // ---------------------------------------------------------------- 테스트

  /** files(app 기준 경로)와 관련된 테스트를 돌려 report 에 JSON 을 쓰는 명령. 테스트 도구가 없으면 null. */
  public static @Nullable Command tests(Path app, List<Path> modules, List<String> files, Path report) {
    Path vitest = module(modules, "vitest/vitest.mjs");
    Path cli = module(modules, "@vue/cli-plugin-unit-jest/package.json") == null ? null : module(modules, "@vue/cli-service/bin/vue-cli-service.js");
    Path cra = module(modules, "react-scripts/bin/react-scripts.js");
    Path jest = module(modules, "jest/bin/jest.js");
    List<String> args = new ArrayList<>();
    if (vitest != null) {
      args.addAll(List.of(vitest.toString(), "related"));
      args.addAll(files);
      args.addAll(List.of("--run", "--passWithNoTests", "--reporter=json", "--outputFile=" + report));
      return new Command(args, Map.of());
    }
    if (cli != null) args.addAll(List.of(cli.toString(), "test:unit"));
    else if (cra != null) args.addAll(List.of(cra.toString(), "test", "--watchAll=false"));
    else if (jest != null) args.add(jest.toString());
    else return null;
    args.add("--findRelatedTests");
    args.addAll(files);
    args.addAll(List.of("--passWithNoTests", "--ci", "--json", "--outputFile=" + report));
    return new Command(args, Map.of());
  }

  // ---------------------------------------------------------------- package.json

  private static Map<String, String> scripts(Path app) {
    Map<String, String> out = new LinkedHashMap<>();
    try {
      if (Json.at(Json.parse(Files.readString(app.resolve("package.json")).replace("\uFEFF", "")), "scripts") instanceof Map<?, ?> m)
        for (Map.Entry<?, ?> e : m.entrySet()) if (e.getValue() instanceof String s) out.put(String.valueOf(e.getKey()), s);
    }
    catch (IOException | IllegalArgumentException e) {
      return Map.of();
    }
    return out;
  }

  private static List<String> words(String script) {
    List<String> out = new ArrayList<>();
    Matcher m = WORD.matcher(script);
    while (m.find()) out.add(m.group().replaceAll("[\"']", ""));
    return out;
  }

  private static Map<String, String> env(List<String> words) {
    Map<String, String> out = new LinkedHashMap<>();
    for (String w : words) {
      Matcher m = ENV.matcher(w);
      if (m.matches()) out.put(m.group(1), m.group(2));
    }
    return out;
  }
}
