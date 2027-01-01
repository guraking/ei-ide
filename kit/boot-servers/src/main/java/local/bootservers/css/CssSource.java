package local.bootservers.css;

import local.bootservers.BootServersBundle;
import local.bootservers.example.ExampleSource;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** 「예제 찾기」 의 CSS 레이아웃. 예제 그대로 그린 그림과 바꿀 값을 보인다. */
public final class CssSource extends ExampleSource {

    private static final String HTML = "HTML";

    private final String react = BootServersBundle.message("css.react");

    @Override
    public String id() {
        return "css";
    }

    @Override
    public String name() {
        return BootServersBundle.message("css.name");
    }

    @Override
    public List<Item> load() throws IOException {
        List<Item> out = new ArrayList<>();
        for (CssExamples.Example e : CssExamples.load()) {
            out.add(new Item("", e.group(), e.title(), e.description(), e.html() + "\n" + e.css(), e));
        }
        return out;
    }

    @Override
    public List<List<String>> options(Item item) {
        return List.of(List.of(HTML, react));
    }

    @Override
    public Page page(Item item, List<String> picks) {
        CssExamples.Example e = (CssExamples.Example) item.data();
        boolean jsx = picks.contains(react);
        List<List<String>> rows = new ArrayList<>();
        for (CssExamples.Value v : e.values()) {
            rows.add(List.of(v.code(), v.effect()));
        }
        return new Page(List.of(new Pane("CSS", "css", e.css()),
                new Pane(jsx ? "JSX" : HTML, jsx ? "jsx" : "html", jsx ? ReactHtml.convert(e.html()) : e.html())), "",
                List.of(new Picture(CssExamples.IMAGES + e.imageName()),
                        new Table(BootServersBundle.message("css.values"), List.of(BootServersBundle.message("example.code"), BootServersBundle.message("css.col.effect")),
                                rows, Set.of(), "")), "");
    }
}
