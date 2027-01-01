package local.bootservers.filebench;

import local.bootservers.BootServersBundle;
import local.bootservers.example.ExampleSource;
import local.bootservers.example.JavaRun;

import com.intellij.openapi.project.Project;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 「예제 찾기」 의 파일 처리. 미리 돌린 결과를 보이고, 라이브러리 · 서버가 필요 없는 예제는 고쳐서 다시 돌린다. */
public final class FileSource extends ExampleSource {

    private Map<String, FileResults.Saved> saved = Map.of();

    @Override
    public String id() {
        return "file";
    }

    @Override
    public String name() {
        return BootServersBundle.message("filebench.name");
    }

    @Override
    public List<Item> load() throws IOException {
        saved = FileResults.load();
        List<Item> out = new ArrayList<>();
        for (FileExamples.Example e : FileExamples.load()) {
            out.add(new Item("", e.group(), e.title(), e.description(),
                    e.members() + "\n" + e.usage() + "\n" + String.join(" ", e.dependencies()) + " " + e.needs(), e));
        }
        return out;
    }

    /** 탭 순서: 메서드(있으면) · 사용 · 샘플 파일들 · 준비 코드(있으면). job 이 같은 순서로 읽는다. */
    @Override
    public Page page(Item item, List<String> picks) {
        FileExamples.Example e = (FileExamples.Example) item.data();
        List<Pane> panes = new ArrayList<>();
        if (!e.members().isBlank()) {
            panes.add(new Pane(BootServersBundle.message("filebench.members"), "java", e.members()));
        }
        panes.add(new Pane(BootServersBundle.message("filebench.usage"), "java", e.usage()));
        for (FileExamples.Sample s : e.samples()) {
            panes.add(new Pane(s.toString(), "txt", s.text()));
        }
        if (!e.setup().isEmpty()) {
            panes.add(new Pane(BootServersBundle.message("filebench.setup"), "java", e.setup()));
        }
        List<String> names = new ArrayList<>(e.dependencies());
        if (!e.needs().isEmpty()) {
            names.add(e.needs());
        }
        String needs = String.join(", ", names);
        FileResults.Saved result = saved.get(FileResults.key(e));
        return new Page(panes, needs.isEmpty() ? "" : BootServersBundle.message("filebench.needs", needs),
                result == null ? List.of() : results(result.text(), result.files()),
                BootServersBundle.message(e.runnable() ? "example.stored" : "filebench.status.saved.server", needs));
    }

    private static List<Result> results(String text, List<FileBench.OutFile> files) {
        List<Result> out = new ArrayList<>();
        out.add(new Text(BootServersBundle.message("js.tab.output"), text));
        for (FileBench.OutFile f : files) {
            out.add(new Text(f.toString(), f.text()));
        }
        return out;
    }

    @Override
    public boolean runnable(Item item) {
        return ((FileExamples.Example) item.data()).runnable();
    }

    @Override
    public Job job(Project project, Item item, List<String> picks, List<String> texts) {
        FileExamples.Example e = (FileExamples.Example) item.data();
        int at = 0;
        String members = e.members().isBlank() ? "" : texts.get(at++);
        String usage = texts.get(at++);
        List<FileExamples.Sample> samples = new ArrayList<>();
        for (FileExamples.Sample s : e.samples()) {
            samples.add(new FileExamples.Sample(s.path(), s.charset(), s.crlf(), texts.get(at++)));
        }
        String setup = e.setup().isEmpty() ? "" : texts.get(at);
        return JavaRun.job(project, (run, jdk) -> {
            FileBench.Output o = FileBench.run(run, jdk.java(), members, usage, samples, setup);
            return JavaRun.done(results(o.text(), o.files()), 0, o.result(), BootServersBundle.message("example.finished"), false, jdk);
        });
    }

    @Override
    public List<CopyLink> copyLinks(Item item, List<String> picks) {
        FileExamples.Example e = (FileExamples.Example) item.data();
        List<CopyLink> out = new ArrayList<>();
        if (!e.members().isBlank()) {
            out.add(new CopyLink(BootServersBundle.message("filebench.copy.both"), texts -> texts.get(0).strip() + "\n\n" + texts.get(1),
                    BootServersBundle.message("filebench.copied")));
        }
        if (!e.dependencies().isEmpty()) {
            out.add(new CopyLink(BootServersBundle.message("filebench.dependency.copy"), texts -> dependencies(e.dependencies()),
                    BootServersBundle.message("filebench.dependency.copied")));
        }
        return out;
    }

    /** pom.xml 에 붙여 넣는 dependency 태그. */
    private static String dependencies(List<String> dependencies) {
        StringBuilder out = new StringBuilder();
        for (String d : dependencies) {
            String[] p = d.split(":");
            out.append("<dependency>\n    <groupId>").append(p[0]).append("</groupId>\n    <artifactId>").append(p[1])
                    .append("</artifactId>\n    <version>").append(p[2]).append("</version>\n</dependency>\n");
        }
        return out.toString();
    }
}
