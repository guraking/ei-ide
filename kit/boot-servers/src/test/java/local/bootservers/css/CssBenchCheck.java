package local.bootservers.css;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.InputStream;
import java.net.URL;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;

/**
 * 「예제 찾기」 CSS 레이아웃 점검: 예제 파일 모양 · 그룹 · 수, 바꿀 값이 코드에 있는지, 예제마다 그림이 있는지, React 변환, 들여쓰기.
 * 예제가 크롬에서 넘치지 않는지는 kit/boot-servers/cssbench-verify/render.js 가 본다.
 */
public final class CssBenchCheck {

    private static final String[] GROUPS = {"배치 (flex · grid)", "가운데 정렬", "좌우 · 상하 분할", "테이블 (헤더 · 컬럼 고정)", "검색 조건 영역",
            "폼", "버튼 · 배지", "팝업", "글자 (말줄임 · 줄바꿈)", "스크롤 · 인쇄"};
    private static final int MIN_EXAMPLES = 300;
    private static final int MIN_PER_GROUP = 20;
    /** React 로 바꿀 수 없거나 뜻이 달라지는 것: 인라인 이벤트, 고른 option, 글이 든 textarea, 중괄호. */
    private static final Pattern NOT_REACT = Pattern.compile("\\son\\w+=|<option[^>]*\\sselected|<textarea[^>]*>[^<]|[{}]|<script|<style");

    public static void main(String[] args) throws Exception {
        List<CssExamples.Example> examples = CssExamples.load();
        Map<String, Integer> counts = new LinkedHashMap<>();
        Set<String> images = new HashSet<>();
        for (CssExamples.Example e : examples) {
            counts.merge(e.group(), 1, Integer::sum);
            check(!e.description().isBlank(), "설명 없음: " + e.title());
            check(!NOT_REACT.matcher(e.html()).find(), "React 로 바꿀 수 없는 HTML: " + e.title());
            for (CssExamples.Value v : e.values()) {
                check(e.html().contains(v.code()) || e.css().contains(v.code()), "코드에 없는 바꿀 값: " + e.title() + " / " + v.code());
            }
            images.add(e.imageName());
            try (InputStream in = CssExamples.class.getResourceAsStream(CssExamples.IMAGES + e.imageName())) {
                check(in != null, "그림 없음(cssbench-verify/render.js 로 다시 찍어야 함): " + e.title());
                BufferedImage image = ImageIO.read(in);
                check(image != null && image.getWidth() > 0, "읽지 못하는 그림: " + e.title());
            }
        }
        check(List.of(GROUPS).equals(List.copyOf(counts.keySet())), "그룹 순서: " + counts.keySet());
        for (Map.Entry<String, Integer> c : counts.entrySet()) {
            check(c.getValue() >= MIN_PER_GROUP, "예제가 적은 그룹: " + c);
        }
        check(examples.size() >= MIN_EXAMPLES, "예제 수: " + examples.size());
        URL first = CssExamples.class.getResource(CssExamples.IMAGES + examples.get(0).imageName());
        if ("file".equals(first.getProtocol())) {
            for (String name : new File(first.toURI()).getParentFile().list()) {
                check(images.contains(name), "쓰지 않는 그림: " + name);
            }
        }

        react("<div class=\"a\">글</div>", "<div className=\"a\">글</div>");
        react("<label for=\"x\">가</label>", "<label htmlFor=\"x\">가</label>");
        react("<input type=\"text\" value=\"1\" readonly>", "<input type=\"text\" defaultValue=\"1\" readOnly />");
        react("<input type=\"checkbox\" value=\"A\" checked>", "<input type=\"checkbox\" value=\"A\" defaultChecked />");
        react("<td colspan=\"2\"></td>", "<td colSpan={2}></td>");
        react("<i style=\"width: 70%; --rate: 1; margin-top: 2px\"></i>", "<i style={{ width: '70%', '--rate': '1', marginTop: '2px' }}></i>");
        react("<p>가<br>나<!-- 메모 --></p>", "<p>가<br />나{/* 메모 */}</p>");
        react("<a href=\"#\">가</a>\n<b>나</b>", "<>\n  <a href=\"#\">가</a>\n  <b>나</b>\n</>");
        react("글만", "글만");
        react("", "");

        check(CssExamples.indented("a\n  b\n\nc", "    ").equals("a\n      b\n\n    c"), "들여쓰기");
        check(CssExamples.indented("a\nb", "\t").equals("a\n\tb"), "탭 들여쓰기");
        check(CssExamples.indented("a\nb", "").equals("a\nb"), "줄 처음");
        check(CssExamples.indented("a\nb", "  x").equals("a\nb"), "글 뒤");

        String good = "## 그룹\n### 제목\n> 설명\n--- HTML\n<p>\n--- CSS\n.a {}\n--- 바꿀 값\n.a {} | 색\n";
        check(CssExamples.parse(good.replace("\n", "\r\n")).equals(CssExamples.parse(good)), "CRLF");
        expectFail(good.replace("--- CSS\n.a {}\n", ""), "CSS 없음");
        expectFail(good.replace("--- HTML\n<p>\n", ""), "HTML 없음");
        expectFail(good.replace(".a {} | 색", ""), "바꿀 값 없음");
        expectFail(good.replace(" | 색", ""), "효과 없음");
        expectFail(good + good.substring(good.indexOf("### ")), "제목 겹침");
        expectFail(good + "--- 모름\n", "모르는 영역");
        expectFail(good + "--- CSS\n", "영역 두 번");
        System.out.println("CssBenchCheck OK: " + examples.size() + "개 " + counts);
    }

    private static void react(String html, String expected) {
        String actual = ReactHtml.convert(html);
        check(actual.equals(expected), "React 변환: " + html + " → " + actual);
    }

    private static void expectFail(String text, String what) {
        try {
            CssExamples.parse(text);
        } catch (IllegalArgumentException e) {
            return;
        }
        throw new AssertionError("틀린 모양을 받아들임: " + what);
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError(what);
        }
    }
}
