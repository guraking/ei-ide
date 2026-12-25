package ei.db.front;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/** 화면 타입 체크 · 빌드 · 테스트의 명령과 에러 읽기. 글은 Vite 5 · 8, Vue CLI 5, vue-tsc 3, Vitest, Jest 가 실제로 적은 모양이다. */
public final class FrontBuildCheck {
  public static void main(String[] args) throws IOException {
    Path app = Files.createTempDirectory("front-check").toRealPath();
    try {
      for (String f : List.of("src/views/StockList.vue", "src/api/stock.js", "src/stores/counter.ts", "src/router/index.ts", "tests/unit/stock.spec.js", "node_modules/vue/index.js")) write(app, f, "");
      types(app);
      vite(app);
      webpack(app);
      tests(app);
      tools(app);
      java();
    }
    finally {
      try (var all = Files.walk(app)) { for (Path p : all.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(p); }
    }
    System.out.println("FrontBuildCheck 통과");
  }

  private static void types(Path app) {
    List<JavacErrors.Error> e = BuildErrors.types("""
      src/stores/counter.ts(8,5): error TS2322: Type 'string' is not assignable to type 'number'.
      src/views/StockList.vue(11,12): error TS2345: Argument of type '{ a: string; }' is not assignable.
        Types of property 'a' are incompatible.
          Type 'string' is not assignable to type 'number'.
      error TS5023: Unknown compiler option 'x'.
      """, app);
    eq(e.size(), 3);
    eq(e.get(0), new JavacErrors.Error("src/stores/counter.ts", 8, "TS2322: Type 'string' is not assignable to type 'number'.", "", ""));
    eq(e.get(1).detail(), "Types of property 'a' are incompatible.\nType 'string' is not assignable to type 'number'.");
    eq(e.get(2).file(), "");
    eq(e.get(2).text(), "TS5023: Unknown compiler option 'x'.");
    // 줄이 밀려도 원래 있던 에러는 뺀다.
    eq(JavacErrors.fresh(BuildErrors.types("src/stores/counter.ts(2,5): error TS2322: Type 'string' is not assignable to type 'number'.", app), e).size(), 2);
    eq(BuildErrors.types("Found 0 errors.", app), List.of());
  }

  private static void vite(Path app) {
    // Vite 5: 태그를 안 닫음.
    List<JavacErrors.Error> e = BuildErrors.build("""
      vite v5.4.21 building for production...
      transforming...
      ✓ 3 modules transformed.
      x Build failed in 73ms
      error during build:
      [vite:vue] [plugin vite:vue] src/views/StockList.vue (4:5): Element is missing end tag.
      file: APP/src/views/StockList.vue:4:5
      SyntaxError: [plugin vite:vue] src/views/StockList.vue (4:5): Element is missing end tag.
          at createCompilerError (APP/node_modules/@vue/compiler-core/dist/compiler-core.cjs.prod.js:1375:17)
          at Object.onclosetag (APP/node_modules/@vue/compiler-core/dist/compiler-core.cjs.prod.js:2401:13)
      """.replace("APP", app.toString()), app, true);
    eq(e.size(), 1);
    eq(e.get(0).file(), "src/views/StockList.vue");
    eq(e.get(0).line(), 4);
    has(e.get(0).message(), "Element is missing end tag.");
    hasNot(e.get(0).text(), "node_modules", app.toString());
    // Vite 5: script 문법. 원본의 줄은 코드 조각에 적힌 10 이다.
    e = BuildErrors.build("""
      error during build:
      [vite:vue] [vue/compiler-sfc] Unexpected token (4:28)

      APP/src/views/StockList.vue
      8  |  import { fetchStock, total } from '@/api/stock'
      9  |  export default {
      10 |    data() { return { rows: [ } },
         |                              ^
      11 |    computed: { sum() { return total(this.rows) } },
      file: APP/src/views/StockList.vue:4:28
          at constructor (APP/node_modules/@babel/parser/lib/index.js:369:19)
      """.replace("APP", app.toString()), app, true);
    eq(e.size(), 1);
    eq(e.get(0).line(), 10);
    eq(e.get(0).code(), "data() { return { rows: [ } },");
    has(e.get(0).message(), "Unexpected token");
    // Vite 5: 없는 파일. 고칠 곳은 import 한 파일이다.
    e = BuildErrors.build("""
      error during build:
      [vite:load-fallback] Could not load APP/src/api/stocks (imported by src/views/StockList.vue): ENOENT: no such file or directory, open 'APP/src/api/stocks'
          at async open (node:internal/fs/promises:639:25)
      """.replace("APP", app.toString()), app, true);
    eq(e.get(0).file(), "src/views/StockList.vue");
    has(e.get(0).message(), "Could not load src/api/stocks");
    // 없는 export 는 경고만 하고 빌드가 끝나도 에러로 본다.
    e = BuildErrors.build("""
      src/views/StockList.vue (2:9): Error when using sourcemap for reporting an error: Can't resolve original location of error.
      src/views/StockList.vue (2:9): "fetchStocks" is not exported by "src/api/stock.js", imported by "src/views/StockList.vue".
      ✓ built in 586ms
      """, app, false);
    eq(e.size(), 1);
    eq(e.get(0), new JavacErrors.Error("src/views/StockList.vue", 0, "\"fetchStocks\" is not exported by \"src/api/stock.js\", imported by \"src/views/StockList.vue\"", "", ""));
    eq(e.get(0).text().startsWith("StockList.vue: \"fetchStocks\""), true);
    // Vite 8: 에러가 둘. .vue 의 일부에서 센 줄 번호는 쓰지 않는다.
    e = BuildErrors.build("""
      ✗ Build failed in 132ms
      error during build:
        Build failed with 2 errors:
       \s
        [MISSING_EXPORT] "useCounter" is not exported by "src/stores/counter.ts".
           ╭─[ src/views/StockList.vue?vue&type=script&setup=true&lang.ts:3:10 ]
           │
         3 │ import { useCounter } from "@/stores/counter";
           │          ─────┬──── \s
           │               ╰────── Missing export
        ───╯
       \s
        [UNRESOLVED_IMPORT] Could not resolve '../views/None.vue' in src/router/index.ts
           ╭─[ src/router/index.ts:7:24 ]
           │
         7 │ import None from '../views/None.vue'
           │                  ───────────────┬── \s
           │                                 ╰──────────────── Module not found.
        ───╯
            at aggregateBindingErrorsIntoJsError (file://APP/node_modules/rolldown/dist/shared/error.mjs:142:18)
          errors: [Getter/Setter]
        }
      """.replace("APP", app.toString()), app, true);
    eq(e.size(), 2);
    eq(e.get(0).file(), "src/views/StockList.vue");
    eq(e.get(0).line(), 0);
    eq(e.get(0).code(), "import { useCounter } from \"@/stores/counter\";");
    has(e.get(0).message(), "\"useCounter\" is not exported by \"src/stores/counter.ts\"");
    eq(e.get(1).file(), "src/router/index.ts");
    eq(e.get(1).line(), 7);
    // Vite 8: 템플릿.
    e = BuildErrors.build("""
      error during build:
        Build failed with 1 error:
       \s
        [plugin vite:vue] APP/src/views/StockList.vue:6:3
        RolldownError: Element is missing end tag.
        SyntaxError: Element is missing end tag.
            at createCompilerError (APP/node_modules/@vue/compiler-core/dist/compiler-core.cjs.prod.js:1375:17)
      """.replace("APP", app.toString()), app, true);
    eq(e.size(), 1);
    eq(e.get(0).line(), 6);
    has(e.get(0).text(), "Element is missing end tag.");
    // 읽을 에러가 없는 실패도 놓치지 않는다.
    e = BuildErrors.build("failed to load config from vite.config.js\nError: Cannot find module 'x'\n", app, true);
    eq(e.size(), 1);
    has(e.get(0).text(), "failed to load config", "Cannot find module 'x'");
    eq(BuildErrors.build("✓ built in 165ms\n", app, false), List.of());
  }

  private static void webpack(Path app) {
    List<JavacErrors.Error> e = BuildErrors.build("""
      -  Building for production...
       ERROR  Failed to compile with 2 errors12:11:12 PM

       error  in ./src/views/StockList.vue

      Module Error (from ./node_modules/vue-loader/dist/index.js):

      VueCompilerError: Element is missing end tag.
      at APP/src/views/StockList.vue:4:5
      2  |    <div>
      3  |      <button @click="search">조회</button>
      4  |      <span class="total">{{ sum }}
         |      ^
      5  |    </div>

       error  in ./src/api/stock.js

      Syntax Error: Thread Loader (Worker 0)
      APP/src/api/stock.js: Unexpected token (6:0)

        4 | export const total = (rows) => rows.reduce((sum, r) => sum + r.qty, 0)
        5 | export const x = (
      > 6 |
          | ^
          at parser.next (<anonymous>)


       ERROR  Error: Build failed with errors.
      Error: Build failed with errors.
          at APP/node_modules/@vue/cli-service/lib/commands/build/index.js:207:23
      """.replace("APP", app.toString()), app, true);
    eq(e.size(), 2);
    eq(e.get(0).file(), "src/views/StockList.vue");
    eq(e.get(0).line(), 4);
    eq(e.get(0).code(), "<span class=\"total\">{{ sum }}");
    has(e.get(0).message(), "Element is missing end tag.");
    eq(e.get(1).file(), "src/api/stock.js");
    eq(e.get(1).line(), 6);
    has(e.get(1).text(), "Unexpected token");
    e = BuildErrors.build("""
       WARNING  Compiled with 2 warnings12:11:15 PM

       warning  in ./src/views/StockList.vue?vue&type=script&lang=js

      export 'fetchStocks' (imported as 'fetchStocks') was not found in '@/api/stock' (possible exports: fetchStock, total)

       warning

      asset size limit: The following asset(s) exceed the recommended size limit (244 KiB).

        File                                      Size             Gzipped
       DONE  Build complete. The dist directory is ready to be deployed.
      """, app, false);
    eq(e.size(), 1);
    eq(e.get(0).file(), "src/views/StockList.vue");
    has(e.get(0).message(), "export 'fetchStocks'", "possible exports: fetchStock, total");
    e = BuildErrors.build("""
      ERROR in ./src/views/StockList.vue?vue&type=script&lang=js 8:0-48
      Module not found: Error: Can't resolve '@/api/stocks' in 'APP/src/views'

      webpack 5.101.0 compiled with 1 error in 2097 ms
      """.replace("APP", app.toString()), app, true);
    eq(e.size(), 1);
    eq(e.get(0).message(), "Module not found: Error: Can't resolve '@/api/stocks' in 'src/views'");
  }

  private static void tests(Path app) {
    TestErrors.Ran r = TestErrors.json("""
      {"numTotalTests":3,"success":false,"testResults":[{"assertionResults":[
        {"ancestorTitles":["재고 합계"],"fullName":"재고 합계 수량을 더한다","status":"failed","title":"수량을 더한다","failureMessages":["AssertionError: expected 4 to be 3 // Object.is equality\\n    at APP/tests/unit/stock.spec.js:4:65\\n    at file://APP/node_modules/@vitest/runner/dist/index.js:146:14"]},
        {"ancestorTitles":[],"fullName":"빈 목록은 0","status":"passed","title":"빈 목록은 0","failureMessages":[]},
        {"ancestorTitles":[],"fullName":"나중에","status":"pending","title":"나중에","failureMessages":[]}],
        "status":"failed","message":"","name":"APP/tests/unit/stock.spec.js"},
       {"assertionResults":[],"status":"failed","message":"Error: Failed to resolve import \\"@/api/none\\"","name":"APP/src/none.spec.js"}]}
      """.replace("APP", app.toString().replace("\\", "\\\\")), app);
    eq(r.count(), 2);
    eq(r.errors().size(), 2);
    eq(r.errors().get(0), new JavacErrors.Error("tests/unit/stock.spec.js", 4, "재고 합계 수량을 더한다", "", "AssertionError: expected 4 to be 3 // Object.is equality"));
    has(r.errors().get(1).detail(), "Failed to resolve import");
    eq(TestErrors.json("{\"testResults\":[]}", app).count(), 0);
    eq(TestErrors.target("tests/unit/stock.spec.js", List.of("src/views/StockList.vue", "src/api/stock.js")), "src/api/stock.js");
    eq(TestErrors.target("src/a/__tests__/x.spec.ts", List.of("src/b.ts", "src/a/__tests__/x.spec.ts")), "src/a/__tests__/x.spec.ts");
    eq(TestErrors.target("src/a/__tests__/x.spec.ts", List.of("src/b.ts")), "src/b.ts");
    eq(TestErrors.target("/p/StockServiceTest.java", List.of("/p/StockDto.java", "/p/StockService.java")), "/p/StockService.java");
    eq(TestErrors.test("src/a.spec.ts") && TestErrors.test("src/__tests__/a.js") && !TestErrors.test("src/latest.ts"), true);
  }

  private static void java() {
    char s = TestErrors.SPLIT;
    TestErrors.Ran r = TestErrors.junit("3" + s + "com.a.StockServiceTest" + s + "합계()" + s + "org.opentest4j.AssertionFailedError: expected: <3> but was: <4>\n\tat org.junit.X.y(X.java:1)\n\tat com.a.StockServiceTest.sum(StockServiceTest.java:21)\n");
    eq(r.count(), 3);
    eq(r.errors(), List.of(new JavacErrors.Error("com.a.StockServiceTest", 21, "합계()", "", "org.opentest4j.AssertionFailedError: expected: <3> but was: <4>")));
    eq(TestErrors.junitTest("import org.junit.Test;\nclass A { @Test public void a() {} }"), true);
    eq(TestErrors.junitTest("class Tester {}"), false);
    eq(TestErrors.light("@ExtendWith(MockitoExtension.class) class A { @Test void a() {} }"), true);
    eq(TestErrors.light("@SpringBootTest class A { @Test void a() {} }"), false);
    eq(TestErrors.light("class A extends BaseTest { @Test void a() {} }"), false);
  }

  private static void tools(Path app) throws IOException {
    List<Path> modules = List.of(app.resolve("node_modules"));
    Path out = app.resolve("out");
    write(app, "package.json", "{\"scripts\":{}}");
    eq(FrontTools.types(app, modules, out, false), List.of());
    eq(FrontTools.build(app, modules, out), null);
    eq(FrontTools.tests(app, modules, List.of("src/a.js"), out), null);
    for (String f : List.of("vue-tsc/bin/vue-tsc.js", "vite/bin/vite.js", "@vue/cli-service/bin/vue-cli-service.js", "webpack/bin/webpack.js", "vitest/vitest.mjs")) write(app, "node_modules/" + f, "");
    write(app, "node_modules/typescript/package.json", "{\"name\":\"typescript\",\"version\":\"5.6.2\"}");
    write(app, "tsconfig.json", "{\n  \"files\": [],\n  \"references\": [{ \"path\": \"./tsconfig.node.json\" }, { \"path\": \"./tsconfig.app.json\" }, { \"path\": \"./tsconfig.vitest.json\" }]\n}");
    for (String c : List.of("node", "app", "vitest")) write(app, "tsconfig." + c + ".json", "{}");
    List<FrontTools.Command> t = FrontTools.types(app, modules, out, false);
    eq(t.size(), 1);
    has(t.get(0).args().toString(), "vue-tsc.js, --noEmit", "-p, tsconfig.app.json", "--incremental");
    eq(FrontTools.types(app, modules, out, true).size(), 2);
    write(app, "tsconfig.json", "{ \"include\": [\"src\"] }");
    has(FrontTools.types(app, modules, out, false).get(0).args().toString(), "-p, tsconfig.json");

    // create-vue 의 build 는 타입 체크와 번들러를 같이 부른다. 번들러만 돌린다.
    write(app, "package.json", "{\"scripts\":{\"build\":\"run-p type-check \\\"build-only {@}\\\" --\",\"build-only\":\"vite build --mode stg --outDir ../api/static\",\"type-check\":\"vue-tsc --build\"}}");
    FrontTools.Command b = FrontTools.build(app, modules, out);
    eq(b.args(), List.of(modules.get(0).resolve("vite/bin/vite.js").toString(), "build", "--mode", "stg", "--outDir", out.toString(), "--emptyOutDir", "--minify", "false"));
    write(app, "package.json", "{\"scripts\":{\"build\":\"set NODE_OPTIONS=--openssl-legacy-provider && vue-cli-service build --mode production --dest=dist && node deploy.js\"}}");
    b = FrontTools.build(app, modules, out);
    eq(b.args(), List.of(modules.get(0).resolve("@vue/cli-service/bin/vue-cli-service.js").toString(), "build", "--mode", "production", "--dest", out.toString()));
    eq(b.env(), Map.of("NODE_OPTIONS", "--openssl-legacy-provider"));
    write(app, "package.json", "{\"scripts\":{\"build\":\"cross-env NODE_ENV=production NODE_OPTIONS=\\\"--max-old-space-size=8192 --no-warnings\\\" webpack --config build/prod.js\"}}");
    b = FrontTools.build(app, modules, out);
    eq(b.args().subList(1, b.args().size()), List.of("--config", "build/prod.js", "--output-path", out.toString()));
    eq(b.env().get("NODE_OPTIONS"), "--max-old-space-size=8192 --no-warnings");
    // 배포 대본 · 끝없이 도는 스크립트는 돌리지 않는다.
    // node 로 번들러를 바로 부르거나 pnpm 으로 도구를 부른다.
    write(app, "package.json", "{\"scripts\":{\"build\":\"node --max_old_space_size=8192 ./node_modules/vite/bin/vite.js build --mode stg\"}}");
    b = FrontTools.build(app, modules, out);
    eq(b.args().subList(0, 4), List.of(modules.get(0).resolve("vite/bin/vite.js").toString(), "build", "--mode", "stg"));
    eq(b.env().get("NODE_OPTIONS"), "--max_old_space_size=8192");
    write(app, "package.json", "{\"scripts\":{\"build\":\"cross-env NODE_ENV=production pnpm vite build --mode prod\"}}");
    b = FrontTools.build(app, modules, out);
    eq(b.args().subList(0, 4), List.of(modules.get(0).resolve("vite/bin/vite.js").toString(), "build", "--mode", "prod"));
    eq(b.env().get("NODE_ENV"), "production");
    write(app, "package.json", "{\"scripts\":{\"build\":\"cross-env NODE_ENV=production npm run build-only\",\"build-only\":\"vite build\"}}");
    eq(FrontTools.build(app, modules, out).env().get("NODE_ENV"), "production");
    write(app, "package.json", "{\"scripts\":{\"build\":\"npm run build\",\"build:x\":\"node scripts/deploy.js\"}}");
    eq(FrontTools.build(app, modules, out), null);
    eq(FrontTools.tests(app, modules, List.of("src/a.js"), out).args().subList(1, 4), List.of("related", "src/a.js", "--run"));
  }

  private static void write(Path app, String file, String text) throws IOException {
    Path p = app.resolve(file);
    Files.createDirectories(p.getParent());
    Files.writeString(p, text);
  }

  private static void eq(Object a, Object b) { if (!java.util.Objects.equals(a, b)) throw new AssertionError("다름:\n" + a + "\n---\n" + b); }
  private static void has(String s, String... parts) { for (String p : parts) if (!s.contains(p)) throw new AssertionError("없음: " + p + "\n---\n" + s); }
  private static void hasNot(String s, String... parts) { for (String p : parts) if (s.contains(p)) throw new AssertionError("있음: " + p + "\n---\n" + s); }
}
