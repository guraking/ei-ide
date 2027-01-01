package local.bootservers.web;

import local.bootservers.BootServersBundle;
import local.bootservers.example.ExampleSource;

import com.intellij.openapi.project.Project;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** 「예제 찾기」 의 TypeScript. 타입 체크를 하고, 에러가 없으면 실행한다. */
public final class TypeScriptSource extends ExampleSource {

    private final String wrong = BootServersBundle.message("tsb.wrong");
    private final String fixed = BootServersBundle.message("tsb.fixed");

    @Override
    public String id() {
        return "ts";
    }

    @Override
    public String name() {
        return "TypeScript";
    }

    @Override
    public List<Item> load() throws IOException {
        List<Item> out = new ArrayList<>();
        for (JsExamples.Example e : JsExamples.loadTypeScript()) {
            out.add(new Item("", e.group(), e.title(), e.description(), e.code() + "\n" + e.data(), e));
        }
        return out;
    }

    @Override
    public List<List<String>> options(Item item) {
        return ((JsExamples.Example) item.data()).data().isEmpty() ? List.of() : List.of(List.of(wrong, fixed));
    }

    @Override
    public Page page(Item item, List<String> picks) {
        JsExamples.Example e = (JsExamples.Example) item.data();
        return new Page(List.of(new Pane(BootServersBundle.message("example.code"), "ts", picks.contains(fixed) ? e.data() : e.code())), "", List.of(), "");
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
        JsExamples.Example e = (JsExamples.Example) item.data();
        String code = texts.get(0);
        if (code.isBlank()) {
            throw new Problem(BootServersBundle.message("example.code.missing"));
        }
        // 화면 전용 예제 그대로면 타입만 체크한다. 고쳐 쓴 코드는 돌리고, 브라우저에만 있는 이름이면 결과에서 알린다.
        boolean typesOnly = e.viewOnly() && (code.equals(e.code()) || code.equals(e.data()));
        JsBench.Mode mode = typesOnly ? JsBench.Mode.TYPES_TS : JsBench.Mode.CHECK_TS;
        JsSource.Node node = JsSource.node(project, true);
        JsBench.Run run = new JsBench.Run();
        return new Job() {
            @Override
            public Done run() throws IOException {
                return show(run.execute(node.node(), mode, code, "", node.tsLib()), typesOnly);
            }

            @Override
            public void stop() {
                run.stop();
            }
        };
    }

    private static Done show(JsBench.Result result, boolean typesOnly) {
        List<JsBench.TypeProblem> problems = new ArrayList<>();
        StringBuilder notes = new StringBuilder();
        StringBuilder out = new StringBuilder();
        for (JsBench.Event e : result.events()) {
            switch (e.kind()) {
                case TYPE -> problems.add(JsBench.TypeProblem.of(e));
                case OUT -> notes.append(e.text()).append('\n');
                case TABLE -> appendTable(out, e);
                case WARN -> out.append(BootServersBundle.message("js.output.warn")).append(' ').append(e.text()).append('\n');
                case ERROR -> {
                    out.append(BootServersBundle.message("js.output.error")).append(' ').append(e.text()).append('\n');
                    String browserName = JsBench.browserOnlyName(e.text());
                    if (browserName != null) {
                        out.append(BootServersBundle.message("js.output.browser", browserName)).append('\n');
                    }
                }
                default -> out.append(e.text()).append('\n');
            }
        }
        boolean complete = !result.timedOut() && !result.cancelled() && !result.truncated();
        if (!problems.isEmpty()) {
            out.append(BootServersBundle.message("tsb.output.blocked"));
        } else if (typesOnly) {
            out.append(BootServersBundle.message("tsb.output.view.only"));
        } else if (out.isEmpty() && notes.isEmpty() && complete) {
            out.append(BootServersBundle.message("tsb.output.none"));
        }
        List<Mark> marks = new ArrayList<>();
        for (JsBench.TypeProblem p : problems) {
            marks.add(new Mark(p.offset(), p.length()));
        }
        boolean types = complete && !problems.isEmpty();
        return new Done(List.of(new Text(BootServersBundle.message("tsb.output"), out.toString()),
                new Text(BootServersBundle.message("tsb.types"), typeText(problems, notes, complete))), types ? 1 : 0,
                types ? BootServersBundle.message("tsb.status.types", problems.size()) : JsSource.status(result, JsBench.CHECK_TIMEOUT_MS),
                types || result.failed() || !complete, marks);
    }

    private static String typeText(List<JsBench.TypeProblem> problems, StringBuilder notes, boolean complete) {
        StringBuilder out = new StringBuilder();
        for (JsBench.TypeProblem p : problems) {
            out.append(BootServersBundle.message("tsb.type.place", p.line(), p.column(), p.code())).append('\n').append(p.english()).append('\n');
            if (!p.korean().isEmpty() && !p.korean().equals(p.english())) {
                out.append(p.korean()).append('\n');
            }
            out.append('\n');
        }
        if (problems.isEmpty() && complete) {
            out.append(BootServersBundle.message("tsb.types.ok")).append('\n');
        }
        return out.append(notes).toString().stripTrailing();
    }

    /** console.table 은 칼럼을 탭으로 나눠 보인다(복사해 엑셀에 붙일 수 있다). */
    private static void appendTable(StringBuilder out, JsBench.Event table) {
        out.append(String.join("\t", table.columns())).append('\n');
        for (List<String> row : table.rows()) {
            out.append(String.join("\t", row)).append('\n');
        }
        if (table.more() > 0) {
            out.append(BootServersBundle.message("js.table.more", table.rows().size(), table.more())).append('\n');
        }
    }
}
