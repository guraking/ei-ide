package local.bootservers.vuereact;

import local.bootservers.vuereact.VueReactExamples.CodeFile;
import local.bootservers.vuereact.VueReactExamples.Example;
import local.bootservers.vuereact.VueReactExamples.Framework;

import java.io.File;
import java.io.InputStream;
import java.net.URL;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;

/**
 * 「예제 찾기」 Vue · React 점검: 예제 파일 모양 · 수, 예제마다 그림과 JavaScript 코드가 있는지, 파일 묶기(CSS · api).
 * 코드가 실제로 돌고 Vue 와 React 화면이 같은지는 kit/boot-servers/vuereact-verify/verify.js 가 본다.
 */
public final class VueReactBenchCheck {

    private static final int MIN_EXAMPLES = 521;
    private static final int MIN_PER_GROUP = 6;
    private static final Pattern TYPESCRIPT = Pattern.compile("lang=\"ts\"|\\binterface \\w+ \\{|\\bas const\\b|^import type ", Pattern.MULTILINE);
    /** Vue 디렉티브는 하나도 빠지지 않는다. */
    private static final List<String> DIRECTIVES = List.of("v-if=", "v-else-if=", "v-else", "v-show=", "v-for=", "v-model=", "v-model.trim=",
            "v-model.number=", "v-model.lazy=", "v-bind=", "v-on=", "v-on:click=", ".exact=", ".middle=", ".prop=", "#[", "v-text=", "v-html=", "v-once", "v-memo=", "v-pre", "v-cloak", "v-slot", " #");

    /** 이름으로 찾으면 그 개념의 설명 예제가 맨 위에 나와야 하는 것들. 앞은 Vue, 뒤는 React. */
    private static final List<String> CONCEPTS = List.of("ref", "reactive", "computed", "watch", "watchEffect", "watchPostEffect", "readonly", "shallowRef",
            "triggerRef", "shallowReactive", "toRef", "toRefs", "toRaw", "customRef", "effectScope", "isRef", "unref", "nextTick", "onBeforeMount",
            "onMounted", "onUpdated", "onUnmounted", "onActivated", "onDeactivated", "useTemplateRef", "useId", "props", "defineProps", "emit", "defineEmits",
            "defineModel", "defineExpose", "slot", "useSlots", "useAttrs", "$attrs", "provide", "inject", "Teleport", "Transition", "KeepAlive", "Suspense",
            "defineAsyncComponent", "onErrorCaptured", "composable", "컴포넌트", "생명주기", "v-bind", "v-if", "v-else", "v-else-if", "v-show", "v-for", "v-on",
            "v-model", "v-html", "key",
            "useState", "useReducer", "useContext", "useRef", "useImperativeHandle", "useEffect", "useLayoutEffect", "useInsertionEffect", "useMemo",
            "useCallback", "useTransition", "startTransition", "useDeferredValue", "useSyncExternalStore", "useActionState", "useFormStatus", "useOptimistic",
            "use", "useEffectEvent", "useDebugValue", "memo", "lazy", "Fragment", "StrictMode", "Profiler", "createPortal", "forwardRef", "Activity",
            "flushSync", "createElement", "ErrorBoundary", "children", "hook");
    private static final String CONCEPT_GROUP = "개념 · ";

    public static void main(String[] args) throws Exception {
        List<Example> examples = VueReactExamples.load();
        Map<String, Integer> counts = new LinkedHashMap<>();
        Set<String> keys = new HashSet<>();
        StringBuilder allVue = new StringBuilder();
        for (Example e : examples) {
            counts.merge(e.group(), 1, Integer::sum);
            check(keys.add(e.key()), "내용이 같은 예제: " + e.title());
            try (InputStream in = VueReactExamples.class.getResourceAsStream(e.image())) {
                check(in != null, "그림 없음(vuereact-verify/verify.js --write 로 다시 찍어야 함): " + e.title());
                check(ImageIO.read(in) != null, "읽지 못하는 그림: " + e.title());
            }
            for (Framework f : Framework.values()) {
                List<CodeFile> ts = VueReactExamples.files(e, f, false);
                List<CodeFile> js = VueReactExamples.files(e, f, true);
                // 타입만 있는 파일은 JavaScript 쪽에 없다
                check(js.size() <= ts.size() && js.get(0).name().replace(".js", ".ts").equals(ts.get(0).name()), "TypeScript 와 JavaScript 파일이 다름: " + e.title() + " " + ts.size() + " / " + js.size());
                for (CodeFile file : js) {
                    check(!TYPESCRIPT.matcher(file.text()).find(), "JavaScript 에 타입이 남음: " + e.title() + " / " + file.name());
                    check(!file.name().endsWith(".ts") && !file.name().endsWith(".tsx"), "JavaScript 파일 이름: " + file.name());
                }
                Set<String> names = new HashSet<>();
                for (CodeFile file : ts) {
                    // 윈도우는 대소문자만 다른 이름을 같은 파일로 본다
                    check(names.add(file.name().substring(0, file.name().lastIndexOf('.')).toLowerCase(Locale.ROOT) + (file.name().endsWith(".css") ? ".css" : "")),
                            "대소문자만 다르거나 겹치는 파일 이름: " + e.title() + " / " + file.name());
                    check(!file.text().isBlank(), "빈 파일: " + e.title() + " / " + file.name());
                    if (f == Framework.VUE) {
                        allVue.append(file.text()).append('\n');
                    }
                }
            }
        }
        for (Map.Entry<String, Integer> c : counts.entrySet()) {
            check(c.getValue() >= MIN_PER_GROUP, "예제가 적은 그룹: " + c);
        }
        check(examples.size() >= MIN_EXAMPLES, "예제 수: " + examples.size());
        check(examples.get(0).basic() && examples.get(0).group().startsWith(CONCEPT_GROUP), "맨 앞은 기본 문법의 개념 예제");
        check(!examples.get(examples.size() - 1).basic(), "맨 뒤는 실무 예제");
        for (String c : CONCEPTS) {
            List<Example> found = VueReactExamples.find(examples, List.of(c.toLowerCase(Locale.ROOT)));
            check(!found.isEmpty() && found.get(0).group().startsWith(CONCEPT_GROUP) && found.get(0).title().toLowerCase(Locale.ROOT).contains(c.toLowerCase(Locale.ROOT)),
                    "개념 이름으로 찾았을 때 설명 예제가 맨 위가 아님: " + c + " → " + (found.isEmpty() ? "없음" : found.get(0).title()));
            System.out.println("  " + c + " → " + found.get(0).title());
        }
        check(VueReactExamples.find(examples, List.of("computed", "없는단어")).isEmpty(), "단어가 모두 든 예제만 찾아야 함");
        check(VueReactExamples.find(examples, List.of("페이징")).stream().anyMatch(e -> !e.basic()), "실무 예제도 찾아야 함");
        for (String d : DIRECTIVES) {
            check(allVue.indexOf(d) >= 0, "예제가 없는 Vue 디렉티브: " + d);
        }
        URL folder = VueReactExamples.class.getResource(VueReactExamples.FOLDER + "img");
        if (folder != null && "file".equals(folder.getProtocol())) {
            File root = new File(folder.toURI()).getParentFile();
            for (String sub : List.of("img", "js")) {
                for (String name : new File(root, sub).list()) {
                    check(keys.contains(name.substring(0, name.lastIndexOf('.'))), "쓰지 않는 파일: " + sub + "/" + name);
                }
            }
        }

        String good = """
                ## 그룹
                ### 제목
                > 설명
                > 둘째 줄
                --- Vue A.vue
                <template />
                --- React A.tsx
                import x from 'x';
                import {
                  y,
                } from 'y';

                x(y);
                --- CSS
                .a {}
                --- 확인
                await see('a');
                """;
        Example one = VueReactExamples.parse(good, false).get(0);
        check(one.description().equals("설명 둘째 줄"), "설명: " + one.description());
        check(VueReactExamples.parse(good.replace("\n", "\r\n"), false).get(0).equals(one), "CRLF");
        check(VueReactExamples.files(one, Framework.VUE, false).get(0).text().endsWith("<style scoped>\n.a {}\n</style>"), "Vue CSS");
        List<CodeFile> react = VueReactExamples.files(one, Framework.REACT, false);
        check(react.size() == 2 && react.get(1).name().equals("A.css"), "React CSS 파일");
        check(react.get(0).text().contains("} from 'y';\nimport './A.css';\n\nx(y);"), "React CSS import: " + react.get(0).text());
        Example noImport = VueReactExamples.parse(good.replaceAll("(?s)import x.*?'y';\n", ""), false).get(0);
        check(VueReactExamples.files(noImport, Framework.REACT, false).get(0).text().startsWith("import './A.css';\n\nx(y);"), "import 가 없는 파일");
        Example two = VueReactExamples.parse(good.replace("--- React A", "--- Vue B.vue\n<p />'@/api'\n--- React A"), false).get(0);
        List<CodeFile> vue = VueReactExamples.files(two, Framework.VUE, false);
        check(vue.get(0).text().contains("<style>") && vue.get(2).name().equals("api.ts"), "컴포넌트 둘 · api");
        expectFail(good.replace("--- React A.tsx", "--- 리액트 A.tsx"), "모르는 영역");
        expectFail(good.replace("--- 확인\nawait see('a');\n", ""), "확인 없음");
        expectFail(good.replace("> 설명\n> 둘째 줄\n", ""), "설명 없음");
        expectFail(good + good.substring(good.indexOf("### ")), "제목 겹침");
        System.out.println("VueReactBenchCheck OK: " + examples.size() + "개 " + counts);
    }

    private static void expectFail(String text, String what) {
        try {
            VueReactExamples.parse(text, false);
        } catch (IllegalArgumentException e) {
            return;
        }
        throw new AssertionError("틀린 모양을 받아들임: " + what);
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError(what);
        }
    }
}
