package local.bootservers.web;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 「예제 찾기」 TypeScript 점검: 예제 모양, 타입 체크 · 실행 · 에러 자리.
 * node 와 typescript(설치본에 넣는 bundled-plugins/boot-servers/web, 없으면 전역 모듈)가 있으면 예제를 모두 체크하고 돌린다.
 */
public final class TypeScriptBenchCheck {

    private static final int MIN_EXAMPLES = 450;
    private static final Pattern ERROR_NUMBER = Pattern.compile("^TS\\d+");
    /** kit 폴더(compile_plugins.py 가 넘긴다) 옆의 설치본용 웹 도구. */
    private static final Path BUNDLED = Path.of(System.getProperty("moa.kit", "kit")).toAbsolutePath()
            .resolveSibling("bundled-plugins/boot-servers/web");
    private static final String TS_LIB = "node_modules/typescript/lib";
    /** 점검할 typescript/lib 를 직접 정하는 환경 변수. */
    private static final String TS_LIB_ENV = "MOA_TS_LIB";
    private static int failures;

    /** 체크할 코드 하나. expected 는 나야 하는 TS 번호(에러가 없어야 하면 null). */
    private record Unit(JsExamples.Example example, String code, String expected, boolean runs) {
    }

    public static void main(String[] args) throws Exception {
        List<Unit> units = shape();
        boolean windows = File.separatorChar == '\\';
        Path node = WebTools.findNode(BUNDLED, System.getenv("PATH"), windows);
        Path tsLib = node == null ? null : tsLib(node);
        if (tsLib == null) {
            System.out.println("node 나 typescript 가 없어 체크 · 실행 점검은 건너뜀");
        } else {
            engine(node, tsLib);
            types(node, tsLib, units);
            runs(node, tsLib, units);
        }
        if (failures > 0) {
            System.out.println("TypeScriptBenchCheck 실패 " + failures + "건");
            System.exit(1);
        }
        System.out.println("TypeScriptBenchCheck 통과: 예제 " + JsExamples.loadTypeScript().size() + "개"
                + (tsLib == null ? "(모양만)" : ", 코드 " + units.size() + "개 타입 체크"));
    }

    private static List<Unit> shape() throws Exception {
        List<JsExamples.Example> all = JsExamples.loadTypeScript();
        check(all.size() >= MIN_EXAMPLES, "예제 수: " + all.size());
        Set<String> titles = new HashSet<>();
        List<Unit> units = new ArrayList<>();
        for (JsExamples.Example e : all) {
            check(titles.add(e.title()), "같은 제목: " + e.title());
            check(!e.description().isBlank(), "설명 없음: " + e.title());
            Matcher number = ERROR_NUMBER.matcher(e.title());
            boolean error = number.find();
            check(error != e.data().isEmpty(), "TS 번호 제목과 고친 코드는 같이 있어야 한다: " + e.title());
            units.add(new Unit(e, e.code(), error ? number.group() : null, !error && !e.viewOnly()));
            if (error) {
                units.add(new Unit(e, e.data(), null, !e.viewOnly()));
            }
        }
        return units;
    }

    private static void engine(Path node, Path tsLib) throws Exception {
        JsBench.Result r = run(node, tsLib, "const name: string = 'x';\nconst qty: number = '1';\nconsole.log(name);");
        check(r.events().size() == 1 && r.events().get(0).kind() == JsBench.Kind.TYPE, "타입 에러면 돌리지 않는다: " + r.events());
        JsBench.TypeProblem p = JsBench.TypeProblem.of(r.events().get(0));
        check(p.line() == 2 && p.column() == 7 && p.offset() == 32 && p.length() == 3 && p.code().equals("TS2322"), "에러 자리: " + p);
        check(p.english().startsWith("Type 'string' is not") && p.korean().contains("타입"), "두 말 메시지: " + p);
        r = run(node, tsLib, "interface A { x: number }\nconst a: A[] = [];\nconst n = await Promise.resolve(3);\nconsole.log(n);\nconsole.table([{ x: 1 }]);");
        check(!r.failed() && r.events().size() == 2 && r.events().get(0).text().equals("3")
                && r.events().get(1).kind() == JsBench.Kind.TABLE, "최상위 await · 테이블: " + r.events());
        r = run(node, tsLib, "interface A { x: number }\n\nconst a: A[] = [];\nthrow new Error('안 됨');");
        check(r.failed() && r.events().get(0).text().contains("작업대.ts:4:"), "실행 에러는 TypeScript 줄 번호: " + r.events());
        r = run(node, tsLib, "import type { Part } from './types';\nconst p: Part = { a: 1 };\nconsole.log(p.a);");
        check(!r.failed() && r.events().size() == 2 && r.events().get(0).kind() == JsBench.Kind.OUT, "타입만 import 하면 돌린다: " + r.events());
        r = run(node, tsLib, "import axios from 'axios';\nconst r = await axios.get<string>('/x');\nconsole.log(r.data.length);");
        check(!r.failed() && r.events().size() == 1 && r.events().get(0).kind() == JsBench.Kind.OUT, "import 한 모듈이 없으면 돌리지 않는다: " + r.events());
        r = run(node, tsLib, "declare module '*.vue' {\n  const component: object;\n  export default component;\n}\nconsole.log('ok');");
        check(!r.failed() && r.events().size() == 1 && r.events().get(0).text().equals("ok"), "declare module 은 에러로 보지 않는다: " + r.events());
        r = run(node, tsLib, "console.log(1);\nconst page = await import('./page');\nconsole.log(page);");
        check(r.failed() && r.events().size() == 3 && r.events().get(2).text().contains("(./page)이 작업대에 없습니다.")
                && r.events().get(2).text().contains("작업대.ts:2:") && !r.events().get(2).text().contains("harness"), "부른 때에 없는 모듈: " + r.events());
        r = run(node, tsLib, "function save(): number {\n}\nconst n: number = 3;\nn();");
        for (JsBench.Event e : r.events()) {
            check(e.kind() == JsBench.Kind.TYPE && !JsBench.TypeProblem.of(e).korean().contains("함수"), "한국어 메시지는 펑션: " + e);
        }
        check(r.events().stream().anyMatch(e -> JsBench.TypeProblem.of(e).korean().contains("펑션")), "한국어 메시지는 펑션: " + r.events());
        r = run(node, tsLib, "const a = {");
        check(r.events().size() == 1 && r.events().get(0).kind() == JsBench.Kind.TYPE, "문법 에러: " + r.events());
        r = run(node, tsLib, "const fixed = Object.freeze({ qty: 1 }) as { qty: number };\nfixed.qty = 2;");
        check(r.failed(), "모듈처럼 strict 로 돈다: " + r.events());
    }

    private static void types(Path node, Path tsLib, List<Unit> units) throws Exception {
        List<String> codes = new ArrayList<>();
        for (Unit u : units) {
            codes.add(u.code());
        }
        JsBench.Result r = new JsBench.Run().execute(node, JsBench.Mode.TYPES_TS, String.join(JsBench.CODE_SPLIT, codes), "", tsLib);
        check(!r.failed(), "한꺼번에 타입 체크: " + r.exitCode() + (r.timedOut() ? " 시간 초과" : ""));
        List<Set<String>> found = new ArrayList<>();
        for (int i = 0; i < units.size(); i++) {
            found.add(new HashSet<>());
        }
        for (JsBench.Event e : r.events()) {
            if (e.kind() == JsBench.Kind.TYPE) {
                JsBench.TypeProblem p = JsBench.TypeProblem.of(e);
                found.get(p.index()).add(p.code());
            }
        }
        for (int i = 0; i < units.size(); i++) {
            Unit u = units.get(i);
            Set<String> expected = u.expected() == null ? Set.of() : Set.of(u.expected());
            check(found.get(i).equals(expected), u.example().title() + ": 나야 하는 에러 " + expected + ", 난 에러 " + found.get(i));
        }
    }

    private static void runs(Path node, Path tsLib, List<Unit> units) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(Math.max(2, Runtime.getRuntime().availableProcessors() / 2));
        try {
            List<Future<String>> results = new ArrayList<>();
            for (Unit u : units) {
                if (u.runs()) {
                    results.add(pool.submit(() -> {
                        // 타입은 types 에서 한꺼번에 체크했으므로 돌리기만 한다
                        JsBench.Result r = new JsBench.Run().execute(node, JsBench.Mode.EXEC_TS, u.code(), "", tsLib);
                        // 다른 점검과 같이 돌 때 PC 가 잠깐 바쁘면 제한 시간을 넘을 수 있어 한 번 더 돌린다
                        if (r.timedOut()) r = new JsBench.Run().execute(node, JsBench.Mode.EXEC_TS, u.code(), "", tsLib);
                        return !r.failed() && !r.events().isEmpty() ? null
                                : u.example().title() + " → " + (r.timedOut() ? "시간 초과" : r.events().toString());
                    }));
                }
            }
            for (Future<String> f : results) {
                String problem = f.get();
                check(problem == null, "예제 실행 실패: " + problem);
            }
            System.out.println("실행한 코드 " + results.size() + "개");
        } finally {
            pool.shutdownNow();
        }
    }

    private static JsBench.Result run(Path node, Path tsLib, String code) throws Exception {
        return new JsBench.Run().execute(node, JsBench.Mode.CHECK_TS, code, "", tsLib);
    }

    private static Path tsLib(Path node) throws Exception {
        Path bin = node.toRealPath().getParent();
        List<Path> candidates = new ArrayList<>(List.of(BUNDLED.resolve("servers").resolve(TS_LIB),
                bin.resolveSibling("lib").resolve(TS_LIB), bin.resolve(TS_LIB)));
        String own = System.getenv(TS_LIB_ENV);
        if (own != null && !own.isBlank()) {
            candidates.add(0, Path.of(own));
        }
        for (Path candidate : candidates) {
            if (Files.isRegularFile(candidate.resolve("typescript.js"))) {
                return candidate;
            }
        }
        return null;
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            failures++;
            System.out.println("실패: " + what);
        }
    }
}
