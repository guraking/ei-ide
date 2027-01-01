package local.bootservers.lambda;

import local.bootservers.BootServersBundle;
import local.bootservers.MoaAi;
import local.bootservers.example.ExampleSource;
import local.bootservers.example.JavaRun;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** 「예제 찾기」 의 람다 · Stream. 같은 일을 하는 람다 코드와 for 문 코드를 함께 돌려 결과가 같은지 본다. */
public final class LambdaSource extends ExampleSource {

    private static final int LAMBDA = 0;
    private static final int LOOP = 1;
    private static final int PREP = 2;

    @Override
    public String id() {
        return "lambda";
    }

    @Override
    public String name() {
        return BootServersBundle.message("lambda.name");
    }

    @Override
    public List<Item> load() throws IOException {
        List<Item> out = new ArrayList<>();
        for (LambdaExamples.Example e : LambdaExamples.load()) {
            out.add(new Item("", e.group(), e.title(), e.description(), e.lambda() + "\n" + e.loop(), e));
        }
        return out;
    }

    @Override
    public Page page(Item item, List<String> picks) {
        LambdaExamples.Example e = (LambdaExamples.Example) item.data();
        return new Page(List.of(new Pane(LambdaBench.Part.LAMBDA.label(), "java", e.lambda()),
                new Pane(LambdaBench.Part.LOOP.label(), "java", e.loop()),
                new Pane(BootServersBundle.message("lambda.prep"), "java", e.prep())), "", List.of(), "");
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
        if (texts.get(LAMBDA).isBlank() && texts.get(LOOP).isBlank()) {
            throw new Problem(BootServersBundle.message("example.code.missing"));
        }
        return JavaRun.job(project, (run, jdk) ->
                show(run.execute(jdk.java(), texts.get(PREP), texts.get(LAMBDA), texts.get(LOOP)), jdk));
    }

    private static Done show(LambdaBench.Result result, JavaRun.Jdk jdk) {
        StringBuilder text = new StringBuilder();
        List<Result> tables = new ArrayList<>();
        int first = 0;
        boolean started = false;
        LambdaBench.Part part = null;
        for (LambdaBench.Event e : result.events()) {
            if (!started || e.part() != part) {
                started = true;
                part = e.part();
                String head = e.part() != null ? e.part().label()
                        : BootServersBundle.message(result.compiled() ? "lambda.output.warning" : "lambda.output.compile");
                text.append(text.length() == 0 ? "" : "\n").append(BootServersBundle.message("lambda.output.head", head)).append('\n');
            }
            String title = e.title() == null ? "" : e.title() + " ";
            switch (e.kind()) {
                case TABLE -> {
                    int rows = e.rows().size() + e.more();
                    tables.add(new Table((e.part() == null ? "" : e.part().label() + " · ") + title + BootServersBundle.message("lambda.table.rows", rows),
                            e.columns(), e.rows(), Set.of(), e.more() > 0 ? BootServersBundle.message("js.table.more", e.rows().size(), e.more()) : ""));
                    if (first == 0 && e.part() == LambdaBench.Part.LAMBDA) {
                        first = tables.size();
                    }
                    text.append(BootServersBundle.message("lambda.output.table", title, rows)).append('\n');
                }
                case VALUE -> text.append(title.isEmpty() ? "" : title.strip() + " = ").append(e.text()).append('\n');
                case ERROR -> text.append(e.part() == null ? "" : BootServersBundle.message("js.output.error") + " ").append(e.text()).append('\n');
                default -> text.append(e.text()).append('\n');
            }
        }
        List<Result> results = new ArrayList<>();
        results.add(new Text(BootServersBundle.message("js.tab.output"), text.toString()));
        results.addAll(tables);
        boolean different = Boolean.FALSE.equals(result.same());
        String ok = different ? "lambda.status.different" : Boolean.TRUE.equals(result.same()) ? "lambda.status.same" : "example.finished";
        return JavaRun.done(results, first == 0 && !tables.isEmpty() ? 1 : first, result, BootServersBundle.message(ok), different, jdk);
    }

    @Override
    public List<Tool> tools() {
        return List.of(new Tool(BootServersBundle.message("example.tool.make"), true, this::make),
                new Tool(BootServersBundle.message("lambda.ai.to.loop"), true, (project, picks, texts) -> convert(project, texts, true)),
                new Tool(BootServersBundle.message("lambda.ai.to.lambda"), true, (project, picks, texts) -> convert(project, texts, false)));
    }

    private @Nullable Changed make(Project project, List<String> picks, List<String> texts) {
        String want = Messages.showMultilineInputDialog(project, BootServersBundle.message("lambda.ai.empty"),
                BootServersBundle.message("example.tool.make"), "", null, null);
        if (want == null || want.isBlank()) {
            return null;
        }
        List<String> blocks = ask(project, LambdaAiText.MAKE_SYSTEM, LambdaAiText.makeQuestion(want, texts.get(PREP)));
        return blocks == null ? null
                : new Changed(List.of(blocks.get(0), blocks.size() > 1 ? blocks.get(1) : "", texts.get(PREP)), null, true, "");
    }

    private static @Nullable Changed convert(Project project, List<String> texts, boolean toLoop) {
        String code = texts.get(toLoop ? LAMBDA : LOOP);
        if (code.isBlank()) {
            throw new Problem(BootServersBundle.message(toLoop ? "lambda.ai.to.loop.empty" : "lambda.ai.to.lambda.empty"));
        }
        List<String> blocks = ask(project, LambdaAiText.CONVERT_SYSTEM, LambdaAiText.convertQuestion(code, toLoop, texts.get(PREP)));
        if (blocks == null) {
            return null;
        }
        return new Changed(toLoop ? List.of(code, blocks.get(0), texts.get(PREP)) : List.of(blocks.get(0), code, texts.get(PREP)), null, true, "");
    }

    /** 취소했거나 엔진 오류면 null(알림은 이미 떴다). */
    private static @Nullable List<String> ask(Project project, String system, String question) {
        String answer = MoaAi.ask(project, BootServersBundle.message("example.ai.progress"), system, question);
        if (answer == null) {
            return null;
        }
        List<String> blocks = LambdaAiText.blocks(answer);
        if (blocks.isEmpty()) {
            throw new Problem(BootServersBundle.message("example.ai.none"));
        }
        return blocks;
    }
}
