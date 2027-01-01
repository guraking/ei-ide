package local.bootservers.web;

import local.bootservers.BootServersBundle;
import local.bootservers.MoaAi;
import local.bootservers.MoaAiText;
import local.bootservers.example.ExampleSource;

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.util.SystemInfo;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** 「예제 찾기」 의 JavaScript. 코드와 입력 데이터(data)를 이 PC 의 Node 로 돌린다. */
public final class JsSource extends ExampleSource {

    private static final String JS = "JavaScript";
    private static final String TS = "TypeScript";
    private static final String FUNCTION = "function";

    private final String arrow = BootServersBundle.message("js.arrow");

    /** Node 로 한 번 돌릴 때 필요한 것. tsLib 은 TypeScript 를 안 쓰면 null. */
    record Node(Path node, @Nullable Path tsLib) {
    }

    @Override
    public String id() {
        return "js";
    }

    @Override
    public String name() {
        return JS;
    }

    @Override
    public List<Item> load() throws IOException {
        List<Item> out = new ArrayList<>();
        for (JsExamples.Example e : JsExamples.load()) {
            out.add(new Item("", e.group(), e.title(), e.description(), e.code(), e));
        }
        return out;
    }

    @Override
    public List<List<String>> options(Item item) {
        return List.of(List.of(JS, TS), List.of(FUNCTION, arrow));
    }

    @Override
    public Page page(Item item, List<String> picks) {
        JsExamples.Example e = (JsExamples.Example) item.data();
        String code = picks.contains(arrow) ? JsArrow.convert(e.code()).code() : e.code();
        List<Result> results = e.viewOnly()
                ? List.of(new Text(BootServersBundle.message("js.tab.output"), BootServersBundle.message("js.example.view.only.output"))) : List.of();
        return new Page(List.of(new Pane(BootServersBundle.message("example.code"), picks.contains(TS) ? "ts" : "js", code),
                new Pane(BootServersBundle.message("js.data"), "json", e.data())), "", results,
                e.viewOnly() ? BootServersBundle.message("js.example.view.only.note") : "");
    }

    @Override
    public boolean runnable(Item item) {
        return true;
    }

    @Override
    public boolean autoRun(Item item) {
        return !((JsExamples.Example) item.data()).viewOnly();
    }

    @Override
    public Job job(Project project, Item item, List<String> picks, List<String> texts) {
        JsBench.Mode mode = picks.contains(TS) ? JsBench.Mode.RUN_TS : JsBench.Mode.RUN_JS;
        Node node = node(project, mode == JsBench.Mode.RUN_TS);
        JsBench.Run run = new JsBench.Run();
        return new Job() {
            @Override
            public Done run() throws IOException {
                return show(run.execute(node.node(), mode, texts.get(0), texts.get(1), node.tsLib()));
            }

            @Override
            public void stop() {
                run.stop();
            }
        };
    }

    static Node node(Project project, boolean typescript) {
        Path base = WebLspSupport.baseDir();
        Path node = WebTools.findNode(base, System.getenv("PATH"), SystemInfo.isWindows);
        if (node == null) {
            boolean download = SystemInfo.isWindows && NodeDist.arch(System.getProperty("os.arch")) != null;
            throw new Problem(BootServersBundle.message("js.node.missing"), download ? BootServersBundle.message("js.node.download") : null,
                    download ? () -> WebInstaller.installNode(project) : null);
        }
        Path tsLib = typescript ? WebTools.tsdk(null, base) : null;
        if (tsLib != null && !Files.isRegularFile(tsLib.resolve("typescript.js"))) {
            throw new Problem(BootServersBundle.message("js.ts.missing"));
        }
        return new Node(node, tsLib);
    }

    private static Done show(JsBench.Result result) {
        StringBuilder text = new StringBuilder();
        List<Result> tables = new ArrayList<>();
        String browserName = null;
        for (JsBench.Event e : result.events()) {
            switch (e.kind()) {
                case TABLE -> {
                    int rows = e.rows().size() + e.more();
                    tables.add(new Table(BootServersBundle.message("js.table.name", tables.size() + 1, rows), e.columns(), e.rows(), Set.of(),
                            e.more() > 0 ? BootServersBundle.message("js.table.more", e.rows().size(), e.more()) : ""));
                    text.append(BootServersBundle.message("js.output.table", tables.size(), rows)).append('\n');
                }
                case VALUE -> text.append(BootServersBundle.message("js.output.value")).append(' ').append(e.text()).append('\n');
                case WARN -> text.append(BootServersBundle.message("js.output.warn")).append(' ').append(e.text()).append('\n');
                case ERROR -> {
                    text.append(BootServersBundle.message("js.output.error")).append(' ').append(e.text()).append('\n');
                    if (browserName == null) {
                        browserName = JsBench.browserOnlyName(e.text());
                    }
                }
                default -> text.append(e.text()).append('\n');
            }
        }
        if (browserName != null) {
            text.append('\n').append(BootServersBundle.message("js.output.browser", browserName)).append('\n');
        }
        List<Result> results = new ArrayList<>();
        results.add(new Text(BootServersBundle.message("js.tab.output"), text.toString()));
        results.addAll(tables);
        boolean failed = result.failed() || result.cancelled();
        return new Done(results, failed ? 0 : tables.size(), status(result, JsBench.TIMEOUT_MS), failed, List.of());
    }

    static String status(JsBench.Result result, long timeoutMs) {
        String seconds = String.format(Locale.ROOT, "%.2f", result.elapsedMs() / 1000.0);
        if (result.timedOut()) {
            return BootServersBundle.message("js.status.timeout", timeoutMs / 1000);
        } else if (result.truncated()) {
            return BootServersBundle.message("js.status.truncated");
        } else if (result.cancelled()) {
            return BootServersBundle.message("js.status.stopped");
        }
        return BootServersBundle.message(result.failed() ? "js.status.error" : "js.status.ok", seconds);
    }

    @Override
    public List<Tool> tools() {
        List<Tool> out = new ArrayList<>();
        out.add(new Tool(BootServersBundle.message("example.tool.make"), true, this::make));
        for (JsBench.Mode mode : List.of(JsBench.Mode.TSV, JsBench.Mode.CAMEL, JsBench.Mode.PRETTY, JsBench.Mode.TS, JsBench.Mode.PROPS)) {
            out.add(new Tool(BootServersBundle.message("js.convert." + mode.name().toLowerCase(Locale.ROOT)), false,
                    (project, picks, texts) -> convert(project, mode, texts)));
        }
        return out;
    }

    private @Nullable Changed make(Project project, List<String> picks, List<String> texts) {
        String want = Messages.showMultilineInputDialog(project, BootServersBundle.message("js.ai.empty"),
                BootServersBundle.message("example.tool.make"), "", null, null);
        if (want == null || want.isBlank()) {
            return null;
        }
        String answer = MoaAi.ask(project, BootServersBundle.message("example.ai.progress"), MoaAiText.JS_SYSTEM,
                MoaAiText.jsQuestion(want, picks.contains(TS), JsBench.columns(texts.get(1)), texts.get(1)));
        if (answer == null) {
            return null;
        }
        String code = MoaAiText.code(answer);
        if (code == null) {
            throw new Problem(BootServersBundle.message("example.ai.none"));
        }
        return new Changed(List.of(picks.contains(arrow) ? JsArrow.convert(code).code() : code, texts.get(1)), null, true, "");
    }

    /** 입력 데이터를 바꾸는 것은 data 탭에, 코드를 만드는 것은 결과에 놓는다. */
    private static @Nullable Changed convert(Project project, JsBench.Mode mode, List<String> texts) {
        if (texts.get(1).isBlank()) {
            throw new Problem(BootServersBundle.message("js.convert.empty"));
        }
        Node node = node(project, false);
        JsBench.Result result;
        try {
            result = ProgressManager.getInstance().runProcessWithProgressSynchronously(
                    () -> new JsBench.Run().execute(node.node(), mode, texts.get(0), texts.get(1), null),
                    BootServersBundle.message("js.converting"), false, project);
        } catch (IOException e) {
            throw new Problem(BootServersBundle.message("js.start.failed", e.getMessage()));
        }
        String out = null;
        StringBuilder errors = new StringBuilder();
        for (JsBench.Event e : result.events()) {
            if (e.kind() == JsBench.Kind.OUT) {
                out = e.text();
            } else if (e.kind() == JsBench.Kind.ERROR || e.kind() == JsBench.Kind.TEXT) {
                errors.append(e.text().lines().findFirst().orElse("")).append(' ');
            }
        }
        if (out == null || result.failed()) {
            throw new Problem(BootServersBundle.message("js.convert.failed", errors.toString().strip()));
        }
        return mode == JsBench.Mode.TS || mode == JsBench.Mode.PROPS
                ? new Changed(texts, out, false, BootServersBundle.message("js.convert.output"))
                : new Changed(List.of(texts.get(0), out), null, false, BootServersBundle.message("js.convert.done"));
    }
}
