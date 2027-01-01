package local.bootservers.example;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 「예제 찾기」 자체 점검: 갈래마다 예제가 다 읽히고, 고르기를 어떻게 바꿔도 코드 · 그림이 나오는지, 찾기 순서. 실행: java local.bootservers.example.ExamplesCheck */
public final class ExamplesCheck {

    /** 갈래마다 이보다 적으면 예제 파일을 빠뜨린 것이다. */
    private static final Map<String, Integer> AT_LEAST = Map.ofEntries(Map.entry("js", 300), Map.entry("ts", 600), Map.entry("vuereact", 480),
            Map.entry("css", 300), Map.entry("lambda", 100), Map.entry("textnum", 490), Map.entry("spring", 450), Map.entry("security", 100),
            Map.entry("apicall", 100), Map.entry("file", 100), Map.entry("wordread", 700));
    private static int failures;

    public static void main(String[] args) throws Exception {
        List<ExampleIndex.Entry> entries = new ArrayList<>();
        Set<String> keys = new HashSet<>();
        int pages = 0;
        for (ExampleSource source : ExampleIndex.sources()) {
            List<ExampleSource.Item> items = source.load();
            System.out.println(source.name() + " " + items.size() + "개");
            check(items.size() >= AT_LEAST.get(source.id()), source.id() + " 예제 수: " + items.size());
            for (ExampleSource.Item item : items) {
                ExampleIndex.Entry entry = ExampleIndex.entry(source, item);
                entries.add(entry);
                check(keys.add(entry.key()), "이름이 겹침: " + entry.key());
                for (List<String> picks : combinations(source.options(item))) {
                    page(entry, picks);
                    pages++;
                }
            }
        }
        System.out.println("예제 " + entries.size() + "개, 화면 " + pages + "개");

        List<ExampleIndex.Entry> found = ExampleIndex.find(entries, " react  페이징 ");
        check(!found.isEmpty() && found.get(0).head().contains("react") && found.get(0).head().contains("페이징"), "제목에 든 것이 먼저");
        check(ExampleIndex.find(entries, "").size() == entries.size(), "빈 글이면 전부");
        check(ExampleIndex.find(entries, "없는말없는말").isEmpty(), "없는 말");
        check(!ExampleIndex.find(entries, "@Transactional").isEmpty(), "어노테이션");

        String src = "class A {\n    @Transactional(readOnly = true)\n}";
        check("@Transactional".equals(ExamplesAction.annotationAt(src, src.indexOf('@'))), "@ 위");
        check("@Transactional".equals(ExamplesAction.annotationAt(src, src.indexOf("Trans") + 3)), "이름 가운데");
        check("@Transactional".equals(ExamplesAction.annotationAt(src, src.indexOf("("))), "이름 끝");
        check(ExamplesAction.annotationAt(src, src.indexOf("readOnly") + 2) == null, "어노테이션 밖");
        check(ExamplesAction.annotationAt(src, src.length()) == null, "글 끝");
        check(ExamplesAction.annotationAt("", 0) == null, "빈 글");
        check("flex".equals(ExamplesAction.shortText(" flex ")) && ExamplesAction.shortText("a\nb") == null && ExamplesAction.shortText("  ") == null, "고른 글");
        if (failures > 0) {
            System.out.println("ExamplesCheck 실패 " + failures + "건");
            System.exit(1);
        }
        System.out.println("ExamplesCheck 통과");
    }

    private static void page(ExampleIndex.Entry entry, List<String> picks) throws Exception {
        String where = entry.key() + " " + picks;
        ExampleSource.Page page = entry.source().page(entry.item(), picks);
        check(!page.panes().isEmpty() && !page.panes().get(0).text().isBlank(), "코드 없음: " + where);
        List<String> texts = new ArrayList<>();
        for (ExampleSource.Pane p : page.panes()) {
            check(!p.name().isBlank() && !p.extension().isBlank() && p.text() != null, "탭 모양: " + where + " " + p.name());
            texts.add(p.text());
        }
        for (ExampleSource.Result r : page.results()) {
            if (r instanceof ExampleSource.Picture p) {
                check(ExamplesCheck.class.getResource(p.resource()) != null, "그림 없음: " + where + " " + p.resource());
            } else if (r instanceof ExampleSource.Table t) {
                for (List<String> row : t.rows()) {
                    check(row.size() == t.columns().size(), "칼럼 수: " + where);
                }
            }
        }
        for (ExampleSource.CopyLink link : entry.source().copyLinks(entry.item(), picks)) {
            check(!link.text().apply(texts).isBlank(), "복사할 글 없음: " + where + " " + link.name());
        }
    }

    private static List<List<String>> combinations(List<List<String>> options) {
        List<List<String>> out = List.of(List.of());
        for (List<String> names : options) {
            List<List<String>> next = new ArrayList<>();
            for (List<String> head : out) {
                for (String name : names) {
                    List<String> picks = new ArrayList<>(head);
                    picks.add(name);
                    next.add(picks);
                }
            }
            out = next;
        }
        return out;
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            failures++;
            System.out.println("실패: " + what);
        }
    }
}
