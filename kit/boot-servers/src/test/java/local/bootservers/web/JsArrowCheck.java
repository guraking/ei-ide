package local.bootservers.web;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * arrow 펑션 바꾸기 점검: 바꾸는 모양, 그대로 두는 경우, 그리고 예제 전부.
 * PATH 에 node 가 있으면 바뀐 예제 중 실행할 수 있는 것을 원래 코드와 바꾼 코드로 모두 돌려 출력이 같은지 본다(없으면 그 부분만 건너뜀).
 */
public final class JsArrowCheck {

    private static int failures;

    public static void main(String[] args) throws Exception {
        shapes();
        kept();
        examples();
        if (failures > 0) {
            System.out.println("JsArrowCheck 실패 " + failures + "건");
            System.exit(1);
        }
        System.out.println("JsArrowCheck 통과");
    }

    private static void shapes() {
        eq("const search = () => {\n  load();\n};\n", JsArrow.convert("function search() {\n  load();\n}\n").code(), "기본");
        eq("const save = async (rows, opt = {}) => {\n  await post(rows);\n};", JsArrow.convert("async function save(rows, opt = {}) {\n  await post(rows);\n}").code(), "async · 기본값");
        eq("export const sum = (a, b) => {\n  return a + b;\n};", JsArrow.convert("export function sum(a, b) {\n  return a + b;\n}").code(), "export");
        eq("const f = (a: string): Promise<void> => {\n};", JsArrow.convert("function f(a: string): Promise<void> {\n}").code(), "타입스크립트 반환 타입");
        eq("const outer = () => {\n  const inner = (x) => {\n    return x;\n  };\n  return inner(1);\n};",
                JsArrow.convert("function outer() {\n  function inner(x) {\n    return x;\n  }\n  return inner(1);\n}").code(), "안쪽 선언");
        eq("const f = ({ a, b }, [c]) => {\n  return `${a}}` + '}' + /[}]/.source; // }\n};",
                JsArrow.convert("function f({ a, b }, [c]) {\n  return `${a}}` + '}' + /[}]/.source; // }\n}").code(), "문자열 · 템플릿 · 정규식 · 주석 안 중괄호");
        eq("const f = () => {\n  return list.filter(s => /^\\d{2}'$/.test(s));\n};\n(() => f())();",
                JsArrow.convert("function f() {\n  return list.filter(s => /^\\d{2}'$/.test(s));\n}\n(() => f())();").code(), "화살표 뒤 정규식, 닫는 중괄호 뒤 ;");
        String vue = "<script setup>\nfunction search() {\n  load();\n}\n</script>\n<template>\n  <button @click=\"search\">조회</button>\n  <p>it's</p>\n</template>\n";
        eq(vue.replace("function search() {", "const search = () => {").replace("}\n</script>", "};\n</script>"), JsArrow.convert(vue).code(), "script 블록 안만");
        String jsx = "function onPick(row) {\n  setPicked(row);\n}\nreturn <div className=\"box\">{rows.map(r => <p key={r.id}>{r.name}</p>)}</div>;";
        eq(jsx.replace("function onPick(row) {", "const onPick = (row) => {").replace("}\nreturn", "};\nreturn"), JsArrow.convert(jsx).code(), "JSX 닫는 태그");
        check(JsArrow.convert("function a() {\n}\nfunction b() {\n}").converted() == 2, "선언 둘");
    }

    private static void kept() {
        same("search();\nfunction search() {\n}", "선언보다 먼저 부름");
        same("run();\nfunction x() {\n}\nfunction run() {\n  x();\n}", "먼저 불린 펑션이 뒤 선언을 씀");
        same("function a() {\n  return b();\n}\nfunction b() {\n}", "뒤 선언을 앞 선언이 씀");
        same("function a() {\n}\nfunction a() {\n}", "같은 이름 둘");
        same("function* gen() {\n  yield 1;\n}", "generator");
        same("export default function PartList() {\n  return null;\n}", "export default");
        same("function first<T>(list: T[]): T {\n  return list[0];\n}", "제네릭");
        same("function f(): { a: string } {\n  return { a: '' };\n}", "객체 타입 반환");
        same("function Part(no) {\n  this.no = no;\n}", "this");
        same("function f() {\n  return arguments.length;\n}", "arguments");
        same("function Part() {\n}\nconst p = new Part();", "new 로 부름");
        same("function f() {\n}\nf = null;", "이름에 다시 값을 넣음");
        same("function f() {\n  return 'it's';\n}", "닫히지 않은 문자열");
        same("function f() {\n  if (a) {\n}", "짝이 안 맞는 중괄호");
        same("const f = function () {\n};\nconst s = 'function g() {}';", "선언이 없음");
        JsArrow.Result mixed = JsArrow.convert("function a() {\n  return this;\n}\nfunction b() {\n}");
        check(mixed.converted() == 1 && mixed.kept() == 1 && mixed.code().contains("function a()") && mixed.code().contains("const b = () => {"),
                "this 를 쓰는 선언만 그대로: " + mixed);
    }

    /** 예제 전부: 바꾼 뒤에도 괄호 짝이 맞고, 실행할 수 있는 예제는 출력이 원래와 같다. */
    private static void examples() throws Exception {
        Path node = WebTools.findNode(Path.of("없는-폴더"), System.getenv("PATH"), File.separatorChar == '\\');
        List<JsExamples.Example> changed = new ArrayList<>();
        int converted = 0;
        int withFunction = 0;
        for (JsExamples.Example e : JsExamples.load()) {
            if (!e.code().contains("function")) {
                continue;
            }
            withFunction++;
            JsArrow.Result r = JsArrow.convert(e.code());
            check(JsArrow.convert(r.code()).code().equals(r.code()) || r.kept() > 0, "두 번 바꾸면 달라짐: " + e.title());
            if (r.converted() > 0) {
                converted++;
                boolean[] plain = JsArrow.plainCode(r.code().replaceAll("(?s)<template>.*</template>", ""));
                check(plain != null || e.code().contains("<script"), "바꾼 코드를 읽지 못함: " + e.title() + "\n" + r.code());
                if (!e.viewOnly()) {
                    changed.add(e);
                }
            }
        }
        System.out.println("function 이 있는 예제 " + withFunction + "개 중 바뀐 예제 " + converted + "개");
        if (node == null) {
            System.out.println("node 가 PATH 에 없어 실행 비교는 건너뜀");
            return;
        }
        ExecutorService pool = Executors.newFixedThreadPool(Math.max(2, Runtime.getRuntime().availableProcessors()));
        try {
            List<Future<String>> results = new ArrayList<>();
            for (JsExamples.Example e : changed) {
                results.add(pool.submit(() -> {
                    JsBench.Result before = new JsBench.Run().execute(node, JsBench.Mode.RUN_JS, e.code(), e.data(), null);
                    JsBench.Result after = new JsBench.Run().execute(node, JsBench.Mode.RUN_JS, JsArrow.convert(e.code()).code(), e.data(), null);
                    return !after.failed() && before.events().equals(after.events()) ? null
                            : e.group() + " / " + e.title() + "\n  전: " + before.events() + "\n  후: " + after.events();
                }));
            }
            for (Future<String> f : results) {
                String problem = f.get();
                check(problem == null, "바꾼 예제 출력이 다름: " + problem);
            }
        } finally {
            pool.shutdownNow();
        }
        System.out.println("원래 코드와 출력을 비교한 예제 " + changed.size() + "개");
    }

    private static void same(String code, String what) {
        JsArrow.Result r = JsArrow.convert(code);
        check(r.code().equals(code) && r.converted() == 0, "그대로 둬야 함(" + what + "): " + r.code());
    }

    private static void eq(String expected, String actual, String what) {
        check(expected.equals(actual), what + "\n  기대: " + expected + "\n  결과: " + actual);
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            failures++;
            System.out.println("실패: " + what);
        }
    }
}
