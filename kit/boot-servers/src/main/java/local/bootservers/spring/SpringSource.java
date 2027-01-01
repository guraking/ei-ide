package local.bootservers.spring;

import local.bootservers.BootServersBundle;
import local.bootservers.example.ExampleSource;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** 「예제 찾기」 의 Spring 어노테이션 · 로그인 · 권한. 요청 · 상황마다 실제로 실행한 결과를 보인다. */
public final class SpringSource extends ExampleSource {

    private static final String BOOT3 = "Spring Boot 3";
    private static final String BOOT2 = "Spring Boot 2.7";

    private final boolean security;

    /** security 면 로그인 · 권한 예제. */
    public SpringSource(boolean security) {
        this.security = security;
    }

    @Override
    public String id() {
        return security ? "security" : "spring";
    }

    @Override
    public String name() {
        return BootServersBundle.message(security ? "security.name" : "spring.name");
    }

    @Override
    public List<Item> load() throws IOException {
        List<Item> out = new ArrayList<>();
        for (SpringExamples.Example e : SpringExamples.load(security ? SpringExamples.SECURITY : SpringExamples.EXAMPLES)) {
            StringBuilder text = new StringBuilder(e.code()).append('\n').append(e.settings()).append('\n').append(e.before());
            for (SpringExamples.Row r : e.rows()) {
                text.append('\n').append(r.when()).append(' ').append(r.result()).append(' ').append(r.note());
            }
            out.add(new Item("", e.group(), e.title(), e.description(), text.toString(), e));
        }
        return out;
    }

    @Override
    public List<List<String>> options(Item item) {
        return List.of(List.of(BOOT3, BOOT2));
    }

    @Override
    public Page page(Item item, List<String> picks) {
        SpringExamples.Example e = (SpringExamples.Example) item.data();
        boolean old = picks.contains(BOOT2);
        List<Pane> panes = new ArrayList<>();
        panes.add(new Pane(BootServersBundle.message("example.code"), "java", old ? e.code27() : e.code()));
        if (!e.settings().isEmpty()) {
            panes.add(new Pane(BootServersBundle.message("spring.settings"), "properties", e.settings()));
        }
        if (!e.before().isEmpty()) {
            panes.add(new Pane(BootServersBundle.message("security.before"), "java", withoutImports(old ? SpringExamples.boot27(e.before()) : e.before())));
        }
        List<List<String>> rows = new ArrayList<>();
        for (SpringExamples.Row r : old ? e.rows27() : e.rows()) {
            rows.add(List.of(r.when(), r.result(), r.note()));
        }
        return new Page(panes, "", List.of(new Table(BootServersBundle.message("spring.rows"),
                List.of(BootServersBundle.message("spring.col.when"), BootServersBundle.message("example.result"), BootServersBundle.message("spring.col.note")),
                rows, Set.of(), "")), "");
    }

    /** 고치기 전 코드는 비교해 보기만 하므로 import 줄을 빼고 보인다. */
    private static String withoutImports(String code) {
        StringBuilder out = new StringBuilder();
        for (String line : code.split("\n", -1)) {
            if (!line.startsWith("import ")) {
                out.append(line).append('\n');
            }
        }
        return out.toString().strip();
    }
}
