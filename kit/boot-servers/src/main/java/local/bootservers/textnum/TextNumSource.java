package local.bootservers.textnum;

import local.bootservers.BootServersBundle;
import local.bootservers.MoaAi;
import local.bootservers.example.ExampleSource;
import local.bootservers.example.JavaRun;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 「예제 찾기」 의 Java 문자열 · 숫자. 입력 값 한 줄마다 코드를 돌려 결과 테이블로 보인다. */
public final class TextNumSource extends ExampleSource {

    private static final int CODE = 0;
    private static final int VALUES = 1;
    private static final int PARAMS = 2;
    private static final int RESULTS = 3;
    /** AI 답에서 파라미터가 없다는 말. */
    private static final String NO_PARAMS = "없음";

    @Override
    public String id() {
        return "textnum";
    }

    @Override
    public String name() {
        return BootServersBundle.message("textnum.name");
    }

    @Override
    public List<Item> load() throws IOException {
        List<Item> out = new ArrayList<>();
        for (TextNumExamples.Example e : TextNumExamples.load()) {
            out.add(new Item("", e.group(), e.title(), e.description(), e.code(), e));
        }
        return out;
    }

    @Override
    public Page page(Item item, List<String> picks) {
        TextNumExamples.Example e = (TextNumExamples.Example) item.data();
        return new Page(List.of(new Pane(BootServersBundle.message("example.code"), "java", e.code()),
                new Pane(BootServersBundle.message("textnum.values"), "txt", e.values()),
                new Pane(BootServersBundle.message("textnum.params"), "java", e.params()),
                new Pane(BootServersBundle.message("textnum.results"), "java", e.results())),
                BootServersBundle.message("textnum.values.note"), List.of(), "");
    }

    @Override
    public boolean runnable(Item item) {
        return true;
    }

    @Override
    public boolean autoRun(Item item) {
        return true;
    }

    @Override
    public Job job(Project project, Item item, List<String> picks, List<String> texts) {
        if (texts.get(CODE).isBlank()) {
            throw new Problem(BootServersBundle.message("example.code.missing"));
        }
        try {
            TextNumBench.values(texts.get(VALUES), TextNumBench.params(texts.get(PARAMS)).size());
            TextNumBench.results(texts.get(RESULTS));
        } catch (IllegalArgumentException e) {
            throw new Problem(e.getMessage());
        }
        return JavaRun.job(project, (run, jdk) -> show(
                TextNumBench.run(run, jdk.java(), texts.get(PARAMS), texts.get(RESULTS), texts.get(CODE), texts.get(VALUES)), jdk));
    }

    private static Done show(TextNumBench.Output o, JavaRun.Jdk jdk) {
        List<List<String>> rows = new ArrayList<>();
        Set<Integer> errors = new HashSet<>();
        for (TextNumBench.Row row : o.rows()) {
            if (row.error()) {
                errors.add(rows.size());
            }
            rows.add(row.cells());
        }
        List<Result> results = new ArrayList<>();
        results.add(new Text(BootServersBundle.message("js.tab.output"), o.output()));
        boolean table = !o.columns().isEmpty();
        if (table) {
            results.add(new Table(BootServersBundle.message("example.result"), o.columns(), rows, errors, ""));
        }
        return JavaRun.done(results, table ? 1 : 0, o.result(),
                BootServersBundle.message(table ? "textnum.status.rows" : "textnum.status.no.table", rows.size(), errors.size()), !table, jdk);
    }

    @Override
    public List<Tool> tools() {
        return List.of(new Tool(BootServersBundle.message("example.tool.make"), true, this::make),
                new Tool(BootServersBundle.message("textnum.ai.values"), true, this::moreValues));
    }

    private @Nullable Changed make(Project project, List<String> picks, List<String> texts) {
        String want = Messages.showMultilineInputDialog(project, BootServersBundle.message("textnum.ai.want"),
                BootServersBundle.message("example.tool.make"), "", null, null);
        if (want == null || want.isBlank()) {
            return null;
        }
        String answer = MoaAi.ask(project, BootServersBundle.message("example.ai.progress"), TextNumAiText.MAKE_SYSTEM, TextNumAiText.makeQuestion(want));
        if (answer == null) {
            return null;
        }
        TextNumAiText.Made made = TextNumAiText.made(answer);
        if (made == null) {
            throw new Problem(BootServersBundle.message("example.ai.none"));
        }
        String params = made.params() == null ? texts.get(PARAMS) : made.params().contains(NO_PARAMS) ? "" : made.params();
        return new Changed(List.of(made.code(), made.values().isEmpty() ? texts.get(VALUES) : made.values(), params,
                made.results() == null ? texts.get(RESULTS) : made.results()), null, true, "");
    }

    private @Nullable Changed moreValues(Project project, List<String> picks, List<String> texts) {
        if (texts.get(CODE).isBlank()) {
            throw new Problem(BootServersBundle.message("example.code.missing"));
        }
        int params;
        try {
            params = TextNumBench.params(texts.get(PARAMS)).size();
        } catch (IllegalArgumentException e) {
            throw new Problem(e.getMessage());
        }
        String answer = MoaAi.ask(project, BootServersBundle.message("example.ai.progress"), TextNumAiText.VALUES_SYSTEM,
                TextNumAiText.valuesQuestion(texts.get(PARAMS), texts.get(RESULTS), texts.get(CODE), texts.get(VALUES)));
        if (answer == null) {
            return null;
        }
        List<String> more = TextNumAiText.moreValues(answer, texts.get(VALUES), params);
        if (more.isEmpty()) {
            throw new Problem(BootServersBundle.message("textnum.ai.values.none"));
        }
        String old = texts.get(VALUES).stripTrailing();
        return new Changed(List.of(texts.get(CODE), (old.isEmpty() ? "" : old + "\n") + String.join("\n", more), texts.get(PARAMS), texts.get(RESULTS)),
                null, true, "");
    }
}
