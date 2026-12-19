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
 * 입력 검증 작업대 점검: 조건 · 예제 파일 모양, 인자 나누기, 만든 코드가 고른 조건의 if 줄만 담는지, 안내 바꾸기.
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
            allInOne(node, catalog);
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
        expectFail("### a | b\n@매개 ()\n@검사\nif (!v) return '';\n", false);
        expectFail("## g\n### a\n@매개 ()\n@검사\nif (!v) return '';\n", false);
        expectFail("## g\n### a | b\n@검사\nif (!v) return '';\n", false);
        expectFail("## g\n### a | b\n@매개 ()\n", false);
        expectFail("## g\n### a | b\n@매개 (message = \"x\")\n@검사\nif (!v) return $안내;\n", false);
        expectFail("## g\n### a | b\n@매개 (message = 'x')\n@검사\nif (!v) return 'x';\n", false);
        expectFail("## g\n### a | b\n@매개 ()\n@검사\nif (!v) return '';\n@시험\n맞음 | 1\n", false);
        expectFail("## g\n### a | b\n@모름 1\n@매개 ()\n@검사\nif (!v) return '';\n", false);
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
                @매개 (label, list = [], message = 'it\\'s {0}')
                @안내값 $label
                @폼 {"x": 1}
                @검사
                if (isEmpty(v)) return $안내;
                @시험
                통과 | 값
                실패 |
                실패 | =' '
                """);
        ValidationCatalog.Rule r = small.rules().get(0);
        check(small.helpers().size() == 1 && r.name().equals("req") && r.title().equals("필수"), "작은 조건 파일");
        check(r.description().equals("설명 한 줄 둘째 줄") && r.args().equals("'a', [1, 2]") && r.form().equals("{\"x\": 1}"), "설명 · 인자 · 폼");
        check("it's {0}".equals(r.message()) && r.paramsBeforeMessage() == 2 && r.messageArgs().equals(List.of("$label"))
                && r.check().equals("if (isEmpty(v)) return $안내;"), "기본 안내 · 앞 매개변수 수 · 검사 줄: " + r.message() + " " + r.paramsBeforeMessage());
        check(small.code("x", List.of(new ValidationCatalog.Call("req", "'품명'", null))).equals("""
                function validateX(v, form = {}) {
                  const isEmpty = (v) => !v;
                  if (isEmpty(v)) return 'it\\'s 품명';
                  return true;
                }
                """), "작은 조건 코드: " + small.code("x", List.of(new ValidationCatalog.Call("req", "'품명'", null))));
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
        String code = catalog.code("partNm", List.of(new ValidationCatalog.Call("required", "", null),
                new ValidationCatalog.Call("maxByte", "200", null), new ValidationCatalog.Call("requiredItem", "'품명'", null)));
        check(code.equals("""
                function validatePartNm(v, form = {}) {
                  const str = String(v ?? '').trim();
                  const raw = String(v ?? '');
                  if (str === '') return '필수 항목입니다.';
                  if (new TextEncoder().encode(raw).length > 200) return '200바이트까지 입력할 수 있습니다. (한글 1자 3바이트)';
                  if (str === '') return '품명 항목을 입력해 주세요.';
                  return true;
                }
                """), "고른 조건만 if 줄로: " + code);
        check(!code.contains("const toDate") && !code.contains("const toNumber") && !code.contains("//"), "안 쓰는 함수 · 주석은 빠짐");
        String money = catalog.code("amt", List.of(new ValidationCatalog.Call("maxValue", "1000000", null)));
        check(money.contains("const num = toNumber(v);") && money.contains("const toNumber") && money.contains("1,000,000"),
                "숫자 조건은 toNumber 와 천 단위 안내: " + money);
        String nested = catalog.code("name", List.of(new ValidationCatalog.Call("when", "'mode', ['edit'], requiredItem('품명')", null)));
        check(nested.contains("if (['edit'].includes(form['mode'])) {\n    if (str === '') return '품명 항목을 입력해 주세요.';\n  }"),
                "안쪽 조건은 if 안에: " + nested);
        String rows = catalog.code("lines", List.of(new ValidationCatalog.Call("rowsEach", "'email', '이메일', email()", null)));
        check(rows.contains("const checkRow = (v, form) => {") && rows.contains("const rows = Array.isArray(v) ? v : [];")
                && rows.contains("`${i + 1}번째 줄 이메일: ${result}`"), "줄마다 조건: " + rows);
        String unique = catalog.code("rows", List.of(new ValidationCatalog.Call("rowsUnique", "[['partNo', '품번'], ['carType', '차종']]", null),
                new ValidationCatalog.Call("rowsRequired", "[['partNo', '품번']]", null)));
        check(unique.contains("줄 품번 + 차종이(가) 같습니다.`") && !unique.contains("false &&") && !unique.contains(".map(([, label])"),
                "짝 목록 이름 · 꺼진 인자는 줄 안에서 정리: " + unique);
        String tolerance = catalog.code("v", List.of(new ValidationCatalog.Call("withinTolerance", "'spec', 0.05", null)));
        check(tolerance.contains("± 0.05 ") && !tolerance.contains("${0.05}"), "소수 인자도 안내에 바로: " + tolerance);
        check(catalog.code("x", List.of()).equals("function validateX(v, form = {}) {\n  return true;\n}\n"), "조건 없음");
        check(catalog.code("x", List.of(), true).equals("const validateX = (v, form = {}) => {\n  return true;\n};\n"), "조건 없음(arrow)");
        check(catalog.code("x", List.of(new ValidationCatalog.Call("when", "'m', ['a'], madeUp(1)", null))).contains("throw new Error('모르는 조건: madeUp')"),
                "모르는 안쪽 조건은 오류 줄");
    }

    /** 조건 152개를 한 칸에 모두 걸어도 이름이 겹치지 않고 돌아간다. */
    private static void allInOne(Path node, ValidationCatalog catalog) throws Exception {
        List<ValidationCatalog.Call> calls = new ArrayList<>();
        for (ValidationCatalog.Rule r : catalog.rules()) {
            calls.add(new ValidationCatalog.Call(r.name(), r.args(), null));
        }
        String code = catalog.code("all", calls);
        List<ValidationCatalog.Outcome> got = outcomes(node, ValidationCatalog.script(code, "all", List.of("", "=[]", "=12", "2026-12-19"), "{}"), 4);
        boolean ran = got != null;
        if (ran) {
            for (ValidationCatalog.Outcome o : got) {
                ran &= o.pass() != null;
            }
        }
        check(ran, "조건 모두 한 칸에: " + got);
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
        String name = ValidationCatalog.functionName(field);
        String asArrow = "const " + name + " = (v, form = {}) => {" + code.substring(("function " + name + "(v, form = {}) {").length(), code.length() - 2) + "};\n";
        if (!asArrow.equals(catalog.code(field, calls, true))) {
            return what + ": arrow 펑션 코드의 몸이 function 코드와 다름\n" + catalog.code(field, calls, true);
        }
        // 몸이 같으므로 한쪽만 돌린다. 묶음이 고루 섞이게 이름 길이로 나눈다.
        if (what.length() % 2 == 0) {
            code = asArrow;
        }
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

    /** 안내를 바꾸면 모자란 인자는 기본값으로 채우고 바꾼 안내가 들어간다. */
    private static void messageOverride(Path node, ValidationCatalog catalog) throws Exception {
        ValidationCatalog.Call rows = new ValidationCatalog.Call("rowsRequired", "[['partNo', '품번']]", "{0}행 {1} 빠짐");
        String code = catalog.code("rows", List.of(rows));
        List<ValidationCatalog.Outcome> got = outcomes(node, ValidationCatalog.script(code, "rows", List.of("=[{ partNo: '' }]"), ""), 1);
        check(got != null && "1행 품번 빠짐".equals(got.get(0).text()), "바꾼 안내: " + got + "\n" + code);
        String extra = catalog.code("v", List.of(new ValidationCatalog.Call("maxByte", "200, '옛 안내'", "새 안내 {0}")));
        check(extra.contains("return '새 안내 200';") && !extra.contains("옛 안내"), "바꾼 안내가 인자 안내보다 앞: " + extra);
        String argMessage = catalog.code("v", List.of(new ValidationCatalog.Call("maxByte", "100, '{0}자 넘음'", null)));
        check(argMessage.contains("return '100자 넘음';"), "인자로 준 안내: " + argMessage);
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
