package local.bootservers.vuereact;

import local.bootservers.BootServersBundle;
import local.bootservers.example.ExampleSource;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** 「예제 찾기」 의 Vue · React. 같은 화면의 Vue 코드와 React 코드, 결과 그림을 보인다. */
public final class VueReactSource extends ExampleSource {

    private static final String TS = "TypeScript";
    private static final String JS = "JavaScript";

    @Override
    public String id() {
        return "vuereact";
    }

    @Override
    public String name() {
        return "Vue · React";
    }

    @Override
    public List<Item> load() throws IOException {
        List<Item> out = new ArrayList<>();
        for (VueReactExamples.Example e : VueReactExamples.load()) {
            out.add(new Item(BootServersBundle.message(e.basic() ? "vuereact.basic" : "vuereact.practice"), e.group(), e.title(), e.description(),
                    e.searchText(), e));
        }
        return out;
    }

    @Override
    public List<List<String>> options(Item item) {
        return List.of(List.of(VueReactExamples.Framework.VUE.label, VueReactExamples.Framework.REACT.label), List.of(TS, JS));
    }

    @Override
    public Page page(Item item, List<String> picks) throws IOException {
        VueReactExamples.Example e = (VueReactExamples.Example) item.data();
        List<Pane> panes = new ArrayList<>();
        for (VueReactExamples.CodeFile f : files(e, picks)) {
            panes.add(new Pane(f.name(), f.extension(), f.text()));
        }
        return new Page(panes, "", List.of(new Picture(e.image())), "");
    }

    private static List<VueReactExamples.CodeFile> files(VueReactExamples.Example e, List<String> picks) throws IOException {
        return VueReactExamples.files(e, picks.contains(VueReactExamples.Framework.REACT.label) ? VueReactExamples.Framework.REACT
                : VueReactExamples.Framework.VUE, picks.contains(JS));
    }

    @Override
    public List<CopyLink> copyLinks(Item item, List<String> picks) {
        return List.of(new CopyLink(BootServersBundle.message("vuereact.copyAll"), texts -> {
            StringBuilder out = new StringBuilder();
            try {
                List<VueReactExamples.CodeFile> files = files((VueReactExamples.Example) item.data(), picks);
                for (int i = 0; i < files.size(); i++) {
                    out.append(i == 0 ? "" : "\n").append(VueReactExamples.named(files.get(i), texts.get(i)));
                }
            } catch (IOException e) {
                throw new Problem(BootServersBundle.message("example.load.failed"));
            }
            return out.toString();
        }, BootServersBundle.message("vuereact.copiedAll")));
    }
}
