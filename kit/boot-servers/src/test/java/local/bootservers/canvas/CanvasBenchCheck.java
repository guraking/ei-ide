package local.bootservers.canvas;

import local.bootservers.canvas.CanvasExamples.Example;
import local.bootservers.canvas.CanvasExamples.Knob;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 캔버스 작업대 점검(main). 예제가 실제로 도는지는 canvasbench-verify 가 브라우저에서 본다. */
public final class CanvasBenchCheck {

    private static int failed;

    public static void main(String[] args) throws IOException {
        List<Example> all = CanvasExamples.load();
        examples(all);
        options();
        shapes(all.get(0));
        find(all);
        try (InputStream in = CanvasExamples.class.getResourceAsStream("/canvasbench/checked.txt")) {
            String checked = in == null ? "" : new String(in.readAllBytes(), StandardCharsets.UTF_8).strip();
            check(checked.equals(CanvasExamples.fingerprint(all)), "예제를 고쳤으면 canvasbench-verify 로 다시 확인(README.md)");
        }
        System.out.println(failed == 0 ? "CanvasBenchCheck 통과: 예제 " + all.size() + "개" : "실패 " + failed + "개");
        if (failed > 0) {
            System.exit(1);
        }
    }

    private static void examples(List<Example> all) {
        Set<String> titles = new HashSet<>();
        for (Example e : all) {
            String t = e.title();
            check(titles.add(t), "제목이 겹치지 않음: " + t);
            check(e.code().contains("const watcher = ") && e.code().contains("let frame = "), "Vue · React 에서 멈출 수 있음: " + t);
            check(!e.code().contains("document.body") && !e.code().contains("window.addEventListener") && !e.code().contains("position:fixed"),
                    "캔버스 밖을 건드리지 않음: " + t);
            check(!e.code().contains("http://") && !e.code().contains("https://"), "인터넷을 쓰지 않음: " + t);
            check(!e.code().contains("setInterval(") || e.code().contains("function cleanup("), "타이머를 정리함: " + t);
            for (Knob k : e.knobs()) {
                String value = CanvasExamples.valueOf(e.code(), k.key());
                check(value != null, "option 에 값이 있음: " + t + " " + k.key());
                if (value != null && k.isRange()) {
                    double v = Double.parseDouble(value);
                    check(v >= k.min() && v <= k.max(), "값이 범위 안: " + t + " " + k.key());
                    int step = (int) Math.round((v - k.min()) / k.step());
                    check(CanvasExamples.stepValue(k, step).equals(value), "슬라이더를 움직이지 않으면 값이 그대로: " + t + " " + k.key());
                }
            }
        }
    }

    private static void options() {
        String code = "const option = { text: 'a, size: 1} \\' b', size: 28, small: -0.5 };\nlet size = 3;\n";
        check("28".equals(CanvasExamples.valueOf(code, "size")), "글 안의 이름은 건너뜀");
        check("-0.5".equals(CanvasExamples.valueOf(code, "small")), "음수 · 소수");
        check("a, size: 1} ' b".equals(CanvasExamples.valueOf(code, "text")), "따옴표가 든 글");
        check(CanvasExamples.valueOf(code, "none") == null, "없는 이름");
        check(CanvasExamples.valueOf("let a = 1;", "a") == null, "option 줄을 지운 코드");
        for (String half : List.of("-", ".", "", "1.2.3", "4 * 10")) {
            check(CanvasExamples.valueOf("const option = { a: " + half + ", b: 2 };\n", "a") == null, "고치는 도중의 값: " + half);
        }
        int[] at = CanvasExamples.valueRange(code, "size");
        check(code.substring(at[0], at[1]).equals("28"), "값의 자리");
        for (String text : List.of("", "it's", "\\", "줄\n바꿈", "$1 \\d")) {
            String changed = code.substring(0, CanvasExamples.valueRange(code, "text")[0]) + CanvasExamples.quoted(text)
                    + code.substring(CanvasExamples.valueRange(code, "text")[1]);
            check(text.replace('\n', ' ').equals(CanvasExamples.valueOf(changed, "text")), "글을 바꿔도 다시 읽힘: " + text);
        }
        Knob k = new Knob("v", 0.1, 3.0, 0.1, "");
        check(CanvasExamples.stepValue(k, 2).equals("0.3"), "0.30000000000000004 가 아님");
        check(CanvasExamples.stepValue(new Knob("v", 0.0, 2000.0, 50.0, ""), 20).equals("1000"), "1E+3 이 아님");
        check(CanvasExamples.stepValue(new Knob("v", -50.0, 50.0, 1.0, ""), 50).equals("0"), "0");
    }

    private static void shapes(Example e) {
        String html = CanvasExamples.html("<b> & </script>", "const a = '</script>';\n");
        check(html.contains("&lt;b> &amp;") && html.indexOf("</script>") == html.lastIndexOf("</script>"), "HTML 이 중간에 끊기지 않음");
        String[] lines = CanvasExamples.html("t", "FIRST\n").split("\n");
        check(lines[CanvasExamples.htmlLinesBefore()].equals("FIRST"), "에러 줄 번호의 기준");
        check(CanvasExamples.forFile("html", true, "t", e.code()).startsWith("<!DOCTYPE"), "빈 HTML");
        check(CanvasExamples.forFile("JSP", false, "t", e.code()).startsWith("<div"), "JSP 에는 조각");
        check(CanvasExamples.forFile("vue", true, "t", e.code()).startsWith("<template>"), "빈 Vue");
        check(CanvasExamples.forFile("vue", false, "t", e.code()).startsWith(CanvasExamples.START_NOTE), "쓰던 Vue 에는 start 함수");
        check(CanvasExamples.forFile("tsx", true, "t", e.code()).startsWith("import { useEffect"), "빈 React");
        check(CanvasExamples.forFile("js", false, "t", e.code()).equals(e.code()), "js 는 그대로");
        check(CanvasExamples.forFile(null, false, "t", e.code()).equals(e.code()), "확장자 없음");
        check(!CanvasExamples.vue(e.code()).contains("getElementById"), "Vue 는 넘겨받은 캔버스를 씀");
    }

    private static void find(List<Example> all) {
        check(CanvasExamples.find(all, "").size() == all.size(), "빈 찾기는 모두");
        for (String word : List.of("간트", "드래그", "충돌", "웨이퍼", "차트", "결재선", "조직도", "지도", "정렬", "길 찾기", "좌석", "바코드", "순서도", "순서도 상태", "erd", "히트맵", "생키")) {
            check(!CanvasExamples.find(all, word).isEmpty(), "찾아짐: " + word);
        }
        check(CanvasExamples.find(all, "없는낱말").isEmpty(), "없는 말");
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            failed++;
            System.out.println("실패: " + what);
        }
    }
}
