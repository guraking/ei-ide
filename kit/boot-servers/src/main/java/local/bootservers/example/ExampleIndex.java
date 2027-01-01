package local.bootservers.example;

import local.bootservers.apicall.ApiCallSource;
import local.bootservers.css.CssSource;
import local.bootservers.filebench.FileSource;
import local.bootservers.lambda.LambdaSource;
import local.bootservers.spring.SpringSource;
import local.bootservers.textnum.TextNumSource;
import local.bootservers.vuereact.VueReactSource;
import local.bootservers.web.JsSource;
import local.bootservers.web.TypeScriptSource;
import local.bootservers.wordread.WordReadSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** 「예제 찾기」 의 갈래 목록과 찾기. */
final class ExampleIndex {

    /** head 는 갈래 · 그룹 · 제목, all 은 거기에 설명 · 코드까지(둘 다 소문자). */
    record Entry(ExampleSource source, ExampleSource.Item item, String head, String all) {
        /** 마지막으로 본 예제를 기억하는 이름. */
        String key() {
            return source.id() + "|" + item.group() + "|" + item.title();
        }

        @Override
        public String toString() {
            return item.title();
        }
    }

    private ExampleIndex() {
    }

    static List<ExampleSource> sources() {
        return List.of(new JsSource(), new TypeScriptSource(), new VueReactSource(), new CssSource(), new LambdaSource(), new TextNumSource(),
                new SpringSource(false), new SpringSource(true), new ApiCallSource(), new FileSource(), new WordReadSource());
    }

    static Entry entry(ExampleSource source, ExampleSource.Item item) {
        String head = (source.name() + " " + item.section() + " " + item.group() + " " + item.title()).toLowerCase(Locale.ROOT);
        return new Entry(source, item, head, head + "\n" + (item.description() + "\n" + item.text()).toLowerCase(Locale.ROOT));
    }

    /** 단어가 모두 든 예제. 제목 · 그룹에 다 든 것이 먼저 오고, 나머지는 원래 순서다. 찾는 글이 비었으면 전부. */
    static List<Entry> find(List<Entry> entries, String text) {
        String[] words = text.strip().toLowerCase(Locale.ROOT).split("\\s+");
        List<Entry> first = new ArrayList<>();
        List<Entry> rest = new ArrayList<>();
        for (Entry e : entries) {
            if (containsAll(e.head(), words)) {
                first.add(e);
            } else if (containsAll(e.all(), words)) {
                rest.add(e);
            }
        }
        first.addAll(rest);
        return first;
    }

    private static boolean containsAll(String text, String[] words) {
        for (String w : words) {
            if (!text.contains(w)) {
                return false;
            }
        }
        return true;
    }
}
