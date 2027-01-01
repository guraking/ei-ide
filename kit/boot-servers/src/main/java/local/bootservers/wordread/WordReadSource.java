package local.bootservers.wordread;

import local.bootservers.BootServersBundle;
import local.bootservers.example.ExampleSource;
import local.bootservers.example.JavaRun;

import com.intellij.openapi.project.Project;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** 「예제 찾기」 의 로그 · txt 읽기. 적어 둔 결과를 보이고, 코드나 샘플 파일을 고쳐 다시 돌린다. */
public final class WordReadSource extends ExampleSource {

    @Override
    public String id() {
        return "wordread";
    }

    @Override
    public String name() {
        return BootServersBundle.message("wordread.name");
    }

    @Override
    public List<Item> load() throws IOException {
        List<Item> out = new ArrayList<>();
        for (WordReadExamples.Example e : WordReadExamples.load()) {
            out.add(new Item("", e.group(), e.title(), e.description(), e.code(), e));
        }
        return out;
    }

    @Override
    public Page page(Item item, List<String> picks) {
        WordReadExamples.Example e = (WordReadExamples.Example) item.data();
        List<Pane> panes = new ArrayList<>();
        panes.add(new Pane(BootServersBundle.message("example.code"), "java", e.code()));
        for (WordReadExamples.Sample s : e.samples()) {
            panes.add(new Pane(s.name(), "txt", s.text()));
        }
        return new Page(panes, "", List.of(new Text(BootServersBundle.message("example.result"), e.result())), BootServersBundle.message("example.stored"));
    }

    @Override
    public boolean runnable(Item item) {
        return true;
    }

    @Override
    public Job job(Project project, Item item, List<String> picks, List<String> texts) {
        if (texts.get(0).isBlank()) {
            throw new Problem(BootServersBundle.message("example.code.missing"));
        }
        List<WordReadExamples.Sample> samples = new ArrayList<>();
        for (WordReadExamples.Sample s : ((WordReadExamples.Example) item.data()).samples()) {
            samples.add(new WordReadExamples.Sample(s.name(), s.charset(), texts.get(samples.size() + 1)));
        }
        return JavaRun.job(project, (run, jdk) -> {
            WordReadBench.Output o = WordReadBench.run(run, jdk.java(), texts.get(0), samples);
            return JavaRun.done(List.of(new Text(BootServersBundle.message("example.result"), o.text())), 0, o.result(),
                    BootServersBundle.message("example.finished"), false, jdk);
        });
    }

    @Override
    public List<CopyLink> copyLinks(Item item, List<String> picks) {
        return List.of(new CopyLink(BootServersBundle.message("wordread.copy.class"), texts -> WordReadBench.classText(texts.get(0)),
                BootServersBundle.message("wordread.copied.class")));
    }
}
