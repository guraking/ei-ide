package local.bootservers.apicall;

import local.bootservers.BootServersBundle;
import local.bootservers.example.ExampleSource;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** 「예제 찾기」 의 외부 API 호출. 같은 일을 하는 RestTemplate · WebClient · RestClient 코드를 고른다. */
public final class ApiCallSource extends ExampleSource {

    @Override
    public String id() {
        return "apicall";
    }

    @Override
    public String name() {
        return BootServersBundle.message("apicall.name");
    }

    @Override
    public List<Item> load() throws IOException {
        List<Item> out = new ArrayList<>();
        for (ApiCallExamples.Example e : ApiCallExamples.load()) {
            out.add(new Item("", e.group(), e.title(), e.description(), String.join("\n", e.codes().values()) + "\n" + e.settings(), e));
        }
        return out;
    }

    @Override
    public List<List<String>> options(Item item) {
        List<String> clients = new ArrayList<>();
        for (ApiCallExamples.Client c : ApiCallExamples.Client.values()) {
            if (((ApiCallExamples.Example) item.data()).codes().containsKey(c)) {
                clients.add(c.label());
            }
        }
        return List.of(clients);
    }

    @Override
    public Page page(Item item, List<String> picks) {
        ApiCallExamples.Example e = (ApiCallExamples.Example) item.data();
        ApiCallExamples.Client client = null;
        for (ApiCallExamples.Client c : ApiCallExamples.Client.values()) {
            if (e.codes().containsKey(c) && (client == null || picks.contains(c.label()))) {
                client = c;
            }
        }
        List<Pane> panes = new ArrayList<>();
        panes.add(new Pane(BootServersBundle.message("example.code"), "java", e.codes().get(client)));
        if (!e.settings().isEmpty()) {
            panes.add(new Pane(BootServersBundle.message("apicall.settings"), "properties", e.settings()));
        }
        List<List<String>> rows = new ArrayList<>();
        for (ApiCallExamples.Row r : e.rows().get(client)) {
            rows.add(List.of(r.when(), r.result(), r.note()));
        }
        return new Page(panes, BootServersBundle.message(versionKey(e, client)), List.of(new Table(BootServersBundle.message("apicall.rows"),
                List.of(BootServersBundle.message("apicall.col.when"), BootServersBundle.message("example.result"), BootServersBundle.message("spring.col.note")),
                rows, Set.of(), "")), "");
    }

    /** 이 코드가 되는 Spring Boot 버전. */
    private static String versionKey(ApiCallExamples.Example e, ApiCallExamples.Client client) {
        if (client == ApiCallExamples.Client.REST_CLIENT) {
            return "apicall.code.restClient";
        }
        if (e.title().endsWith(ApiCallExamples.BOOT2_ONLY)) {
            return "apicall.code.boot2";
        }
        return e.title().endsWith(ApiCallExamples.BOOT3_ONLY) ? "apicall.code.boot3" : "apicall.code";
    }
}
