package local.bootservers.web;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * 입력 검증 작업대 점검: 조건 · 예제 파일 모양, 인자 나누기, 만든 코드에 쓰인 함수만 들어가는지, 안내 바꾸기.
 * PATH 에 node 가 있으면 조건마다 · 예제마다 시험 값을 실제로 돌려 기대한 통과 · 실패와 같은지 본다(없으면 그 부분만 건너뜀).
 */
public final class ValidationBenchCheck {

    private static final int THREADS = 8;
    private static int failures;

    public static void main(String[] args) throws Exception {
        splitArgs();
        shapes();
        ValidationCatalog catalog = ValidationCatalog.load();
        List<ValidationCatalog.Preset> presets = ValidationCatalog.loadPresets();
        catalogShape(catalog, presets);
        codeShape(catalog);
        aiAnswers(catalog);
        mergeForm();
        Path node = WebTools.findNode(Path.of("없는-폴더"), System.getenv("PATH"), File.separatorChar == '\\');
        if (node == null) {
            System.out.println("node 가 PATH 에 없어 실행 점검은 건너뜀");
        } else {
            runAll(node, catalog, presets);
            messageOverride(node, catalog);
            brokenInput(node, catalog);
        }
        if (failures > 0) {
            System.out.println("ValidationBenchCheck 실패 " + failures + "건");
            System.exit(1);
        }
        System.out.println("ValidationBenchCheck 통과");
    }

    private static void splitArgs() {
        check(ValidationCatalog.splitArgs("").isEmpty(), "빈 인자");
        check(ValidationCatalog.splitArgs("200").equals(List.of("200")), "인자 하나");
        check(ValidationCatalog.splitArgs("'a, b', [1, 2], { x: 1, y: 2 }").equals(List.of("'a, b'", "[1, 2]", "{ x: 1, y: 2 }")), "괄호 · 글 안 쉼표");
        check(ValidationCatalog.splitArgs("/^\\d{1,3}[,.]$/, '예'").equals(List.of("/^\\d{1,3}[,.]$/", "'예'")), "정규식 안 쉼표: "
                + ValidationCatalog.splitArgs("/^\\d{1,3}[,.]$/, '예'"));
        check(ValidationCatalog.splitArgs("10 / 2, 3").equals(List.of("10 / 2", "3")), "나누기는 정규식 아님");
        check(ValidationCatalog.splitArgs("'it\\'s', 2").equals(List.of("'it\\'s'", "2")), "글 안 따옴표");
        check(ValidationCatalog.jsString("a'b\\c\n").equals("'a\\'b\\\\c\\n'"), "따옴표 글");
        check(ValidationCatalog.jsValue("=1 + 2").equals("(0, eval)(\"(1 + 2\\n)\")") && ValidationCatalog.jsValue("a\"b").equals("\"a\\\"b\"")
                && ValidationCatalog.jsValue("=").equals("undefined"), "시험 값 식 · 글: " + ValidationCatalog.jsValue("=1 + 2"));
        check(ValidationCatalog.fieldName("partNm").equals("partNm") && ValidationCatalog.fieldName("품 명").equals("value")
                && ValidationCatalog.fieldName("").equals("value") && ValidationCatalog.fieldName(null).equals("value"), "칸 이름");
        ValidationCatalog.Call call = ValidationCatalog.parseCall(" maxByte( 200 ) ");
        check(call != null && call.name().equals("maxByte") && call.args().equals("200"), "부르기 읽기");
        check(ValidationCatalog.parseCall("maxByte") == null && ValidationCatalog.parseCall("1x()") == null, "틀린 부르기");
    }

    /** AI 답 읽기: 목록에 없는 이름은 버리고, 목록 머리 · 코드 울타리 · 끝 쉼표를 떼고, 칸 이름 줄을 읽는다. */
    private static void aiAnswers(ValidationCatalog catalog) {
        ValidationAi.RulesAnswer a = ValidationAi.rules("""
                <think>고민</think>
                ```
                @칸 partNo
                1. required()
                - maxByte(30),
                upperCode();
                madeUp(3)
                설명 한 줄
                ```""", catalog);
        check(a != null && "partNo".equals(a.field()) && a.calls().size() == 3 && a.unknown().equals(List.of("madeUp")),
                "AI 조건 답 읽기: " + a);
        check(a != null && a.calls().get(1).name().equals("maxByte") && a.calls().get(1).args().equals("30"), "AI 조건 인자");
        ValidationAi.RulesAnswer badField = ValidationAi.rules("@칸 품 번\nrequired()", catalog);
        check(badField != null && badField.field() == null, "AI 칸 이름이 자바스크립트 이름이 아니면 버림");
        check(ValidationAi.rules("모르겠습니다", catalog) == null && ValidationAi.rules(null, catalog) == null, "AI 답에 조건 없음");
        String question = ValidationAi.rulesQuestion("품번 필수", catalog);
        check(question.contains("maxByte(") && !question.contains("message ="), "AI 질문에 안내 매개변수 없음");
        List<ValidationCatalog.Sample> samples = ValidationAi.samples("""
                통과 | ABC
                - 실패 |\s
                실패 | ABC
                실패 | =null
                모름 | x
                통과 | a | b""", List.of("기존"));
        check(samples.size() == 4 && samples.get(1).value().isEmpty() && !samples.get(1).pass()
                && samples.get(2).value().equals("=null") && samples.get(3).value().equals("a | b"), "AI 시험 값 읽기: " + samples);
        check(ValidationAi.samples("통과 | 기존", List.of("기존")).isEmpty(), "AI 시험 값: 있는 값은 뺌");
    }

    /** 다른 칸 값 합치기: 없는 이름만 더하고, 고치는 중인 깨진 글은 그대로 둔다. */
    private static void mergeForm() {
        check(ValidationCatalog.mergeForm("", "{\"a\": 1}").equals("{\"a\": 1}"), "빈 글에 합치기");
        check(ValidationCatalog.mergeForm("{\"a\": 2}", "{\"a\": 1, \"b\": \"x\"}").equals("{\"a\":2,\"b\":\"x\"}"), "없는 이름만 더함");
        check(ValidationCatalog.mergeForm("{\"a\": 2}", "{\"a\": 1}").equals("{\"a\": 2}"), "더할 것 없으면 그대로");
        check(ValidationCatalog.mergeForm("{a: ", "{\"a\": 1}").equals("{a: "), "깨진 글은 그대로");
        check(ValidationCatalog.mergeForm("{\"a\": 2}", "").equals("{\"a\": 2}"), "더할 글 없음");
    }

    private static void shapes() {
        expectFail("### a | b\nconst a = () => (v) => true;\n", false);
        expectFail("## g\n### a\nconst a = () => (v) => true;\n", false);
        expectFail("## g\n### a | b\nconst b = () => (v) => true;\n", false);
        expectFail("## g\n### a | b\nconst a = (message = \"x\") => (v) => true;\n", false);
        expectFail("## g\n### a | b\nconst a = () => (v) => true;\n@시험\n맞음 | 1\n", false);
        expectFail("## g\n### a | b\n@모름 1\nconst a = () => (v) => true;\n", false);
        expectFail("## g\n### 예제\n@칸 x\n", true);
        ValidationCatalog small = ValidationCatalog.parse("""
                ## @도움 함수
                ### isEmpty
                const isEmpty = (v) => !v;

                ## 필수
                ### req | 필수
                > 설명 한 줄
                > 둘째 줄
                @인자 'a', [1, 2]
                const req = (label, list = [], message = 'it\\'s {0}') => (v) => !isEmpty(v) || message;
                @폼 {"x": 1}
                @시험
                통과 | 값
                실패 |
                실패 | =' '
                """);
        ValidationCatalog.Rule r = small.rules().get(0);
        check(small.helpers().size() == 1 && r.name().equals("req") && r.title().equals("필수"), "작은 조건 파일");
        check(r.description().equals("설명 한 줄 둘째 줄") && r.args().equals("'a', [1, 2]") && r.form().equals("{\"x\": 1}"), "설명 · 인자 · 폼");
        check("it's {0}".equals(r.message()) && r.paramsBeforeMessage() == 2, "기본 안내 · 앞 매개변수 수: " + r.message() + " " + r.paramsBeforeMessage());
        check(r.samples().size() == 3 && r.samples().get(0).pass() && r.samples().get(1).value().isEmpty()
                && r.samples().get(2).value().equals("=' '"), "시험 값: " + r.samples());
    }

    private static void expectFail(String text, boolean presets) {
        try {
            if (presets) {
                ValidationCatalog.parsePresets(text);
            } else {
                ValidationCatalog.parse(text);
            }
            check(false, "틀린 모양을 받아들임: " + text);
        } catch (IllegalArgumentException expected) {
            // 맞는 동작
        }
    }

    private static void catalogShape(ValidationCatalog catalog, List<ValidationCatalog.Preset> presets) {
        Set<String> names = new HashSet<>();
        Set<String> groups = new HashSet<>();
        for (ValidationCatalog.Helper h : catalog.helpers()) {
            check(names.add(h.name()), "같은 이름 두 번: " + h.name());
        }
        for (ValidationCatalog.Rule r : catalog.rules()) {
            check(names.add(r.name()), "같은 이름 두 번: " + r.name());
            check(!r.description().isBlank(), "설명 없음: " + r.name());
            check(r.samples().stream().anyMatch(ValidationCatalog.Sample::pass) && r.samples().stream().anyMatch(s -> !s.pass()),
                    "통과 · 실패 시험이 다 있어야 함: " + r.name());
            check(!r.name().equals("check") && !r.name().equals("validate"), "묶음 함수와 같은 이름: " + r.name());
            if (r.message() != null) {
                check(ValidationCatalog.splitArgs(r.args()).size() == r.paramsBeforeMessage(),
                        "기본 인자 수가 매개변수 수와 다름(안내를 바꾸면 자리가 어긋남): " + r.name());
            }
            groups.add(r.group());
        }
        Set<String> titles = new HashSet<>();
        for (ValidationCatalog.Preset p : presets) {
            check(titles.add(p.group() + " / " + p.title()), "같은 예제 제목: " + p.title());
            check(!p.description().isBlank(), "예제 설명 없음: " + p.title());
            check(ValidationCatalog.fieldName(p.field()).equals(p.field()), "예제 칸 이름이 자바스크립트 이름이 아님: " + p.title());
            check(p.samples().stream().anyMatch(ValidationCatalog.Sample::pass) && p.samples().stream().anyMatch(s -> !s.pass()),
                    "예제에 통과 · 실패 시험이 다 있어야 함: " + p.title());
            for (String c : p.calls()) {
                ValidationCatalog.Call call = ValidationCatalog.parseCall(c);
                check(call != null && catalog.rule(call.name()) != null, "예제가 없는 조건을 부름: " + p.title() + " → " + c);
            }
        }
        System.out.println("조건 " + catalog.rules().size() + "개(묶음 " + groups.size() + "개), 도움 함수 " + catalog.helpers().size()
                + "개, 실무 예제 " + presets.size() + "개");
    }

    private static void codeShape(ValidationCatalog catalog) {
        String code = catalog.code("partNm", List.of(new ValidationCatalog.Call("required", "", null), new ValidationCatalog.Call("maxByte", "200", null)));
        check(code.contains("const isEmpty") && code.contains("const byteLength") && code.contains("const text ") && code.contains("const msg"),
                "쓰는 도움 함수가 들어감");
        check(!code.contains("const toDate") && !code.contains("const toNumber") && !code.contains("const minLength"), "안 쓰는 함수는 빠짐");
        check(code.contains("const partNmRules = [\n  required(),\n  maxByte(200),\n];"), "칸 규칙 배열: " + code);
        String nested = catalog.code("name", List.of(new ValidationCatalog.Call("when", "'mode', ['edit'], requiredItem('품명')", null)));
        check(nested.contains("const requiredItem") && nested.contains("const when"), "인자 안에서 부른 조건도 들어감");
        check(catalog.code("x", List.of()).contains("const xRules = [];"), "조건 없음");
    }

    /** 조건마다 · 예제마다 시험 값을 돌려 기대와 같은지. 한 번에 THREADS 개씩 node 를 띄운다. */
    private static void runAll(Path node, ValidationCatalog catalog, List<ValidationCatalog.Preset> presets) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        List<Future<String>> jobs = new ArrayList<>();
        for (ValidationCatalog.Rule r : catalog.rules()) {
            List<ValidationCatalog.Call> calls = List.of(new ValidationCatalog.Call(r.name(), r.args(), null));
            jobs.add(pool.submit(() -> compare("조건 " + r.name(), node, catalog, r.name(), calls, r.form(), r.samples())));
        }
        for (ValidationCatalog.Preset p : presets) {
            List<ValidationCatalog.Call> calls = new ArrayList<>();
            for (String c : p.calls()) {
                calls.add(ValidationCatalog.parseCall(c));
            }
            jobs.add(pool.submit(() -> compare("예제 " + p.group() + " / " + p.title(), node, catalog, p.field(), calls, p.form(), p.samples())));
        }
        int count = 0;
        for (Future<String> f : jobs) {
            String problem = f.get();
            check(problem == null, problem);
            count++;
        }
        pool.shutdown();
        System.out.println("node 로 돌린 조건 · 예제 " + count + "개");
    }

    private static String compare(String what, Path node, ValidationCatalog catalog, String field, List<ValidationCatalog.Call> calls,
                                  String form, List<ValidationCatalog.Sample> samples) throws Exception {
        List<String> values = new ArrayList<>();
        for (ValidationCatalog.Sample s : samples) {
            values.add(s.value());
        }
        String code = catalog.code(field, calls);
        List<ValidationCatalog.Outcome> got = outcomes(node, ValidationCatalog.script(code, field, values, form), values.size());
        if (got == null) {
            return what + ": 결과 줄이 없음\n" + code;
        }
        StringBuilder bad = new StringBuilder();
        for (int i = 0; i < samples.size(); i++) {
            ValidationCatalog.Outcome o = got.get(i);
            if (o.pass() == null || o.pass() != samples.get(i).pass() || (!o.pass() && o.text().isBlank())) {
                bad.append("\n  [").append(samples.get(i).value()).append("] 기대 ").append(samples.get(i).pass() ? "통과" : "실패")
                        .append(", 결과 ").append(o.pass() == null ? "오류" : o.pass() ? "통과" : "실패").append(' ').append(o.text());
            }
        }
        return bad.isEmpty() ? null : what + ":" + bad;
    }

    private static List<ValidationCatalog.Outcome> outcomes(Path node, String script, int count) throws Exception {
        JsBench.Result r = new JsBench.Run().execute(node, JsBench.Mode.RUN_JS, script, "", null);
        List<String> logs = new ArrayList<>();
        for (JsBench.Event e : r.events()) {
            if (e.kind() == JsBench.Kind.LOG) {
                logs.add(e.text());
            } else if (e.kind() == JsBench.Kind.ERROR) {
                System.out.println("실행 오류: " + e.text());
            }
        }
        return ValidationCatalog.outcomes(logs, count);
    }

    /** 안내를 바꾸면 모자란 인자를 undefined 로 채워 안내가 제자리에 간다. */
    private static void messageOverride(Path node, ValidationCatalog catalog) throws Exception {
        ValidationCatalog.Call rows = new ValidationCatalog.Call("rowsRequired", "[['partNo', '품번']]", "{0}행 {1} 빠짐");
        check(catalog.callText(rows).equals("rowsRequired([['partNo', '품번']], undefined, '{0}행 {1} 빠짐')"), "모자란 인자 채움: " + catalog.callText(rows));
        String code = catalog.code("rows", List.of(rows));
        List<ValidationCatalog.Outcome> got = outcomes(node, ValidationCatalog.script(code, "rows", List.of("=[{ partNo: '' }]"), ""), 1);
        check(got != null && "1행 품번 빠짐".equals(got.get(0).text()), "바꾼 안내: " + got);
        ValidationCatalog.Call extra = new ValidationCatalog.Call("maxByte", "200, '옛 안내'", "새 안내 {0}");
        check(catalog.callText(extra).equals("maxByte(200, '새 안내 {0}')"), "남는 인자는 뺌: " + catalog.callText(extra));
        ValidationCatalog.Call noMessage = new ValidationCatalog.Call("when", "'mode', ['edit'], required()", "무시");
        check(catalog.callText(noMessage).equals("when('mode', ['edit'], required())"), "안내 없는 조건은 그대로");
    }

    /** 틀린 시험 값 · 틀린 인자는 그 값만 오류로 보이고 다른 값 결과는 나온다. */
    private static void brokenInput(Path node, ValidationCatalog catalog) throws Exception {
        String code = catalog.code("v", List.of(new ValidationCatalog.Call("required", "", null)));
        List<ValidationCatalog.Outcome> got = outcomes(node, ValidationCatalog.script(code, "v", List.of("=foo.bar", "값", "="), ""), 3);
        check(got != null && got.get(0).pass() == null && Boolean.TRUE.equals(got.get(1).pass()), "틀린 시험 값: " + got);
        String broken = catalog.code("v", List.of(new ValidationCatalog.Call("maxByte", "'많이'", null)));
        got = outcomes(node, ValidationCatalog.script(broken, "v", List.of("가"), ""), 1);
        check(got != null && got.size() == 1, "틀린 인자도 결과 줄은 나옴: " + got);
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            failures++;
            System.out.println("실패: " + what);
        }
    }
}
