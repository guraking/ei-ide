package local.bootservers;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 실제 docs/index.html 을 Moa 안에서 여는 모양으로 바꿨을 때 열자마자 밖에서 받는 것이 없는지. 폴더는 compile_plugins.py 가 -Dmoa.kit 으로 준다. */
public final class GuideTextCheck {
    /** 화면을 그리면서 저절로 받는 것: link · script · img 등의 주소, CSS 의 url() · @import. 누르는 링크(a href)는 해당 없다. */
    private static final Pattern AUTO_LOAD = Pattern.compile(
            "<link\\b[^>]*https?://[^>]*>|\\bsrc=\"https?://[^\"]*\"|url\\(\\s*[\"']?https?://|@import[^;]*https?://");

    public static void main(String[] args) throws Exception {
        String page = Files.readString(Path.of(System.getProperty("moa.kit")).resolveSibling("docs").resolve("index.html"));
        check(AUTO_LOAD.matcher(page).find(), "점검 정규식이 원본의 웹 글꼴 줄을 찾아야 한다");
        String dark = GuideText.offline(page, "263.9005.1", true);
        Matcher left = AUTO_LOAD.matcher(dark);
        check(!left.find(), "밖에서 받는 줄이 남았다");
        check(dark.contains("<html lang=\"ko\" data-app=\"263.9005.1\" data-theme=\"dark\">"), "html 태그");
        check(GuideText.offline(page, "1", false).contains("data-theme=\"light\">"), "밝은 테마");
        int guard = dark.indexOf("if(root.dataset.app)");
        check(guard > 0 && guard < dark.indexOf("fetch("), "Moa 안에서는 판을 GitHub 에 묻기 전에 끝나야 한다");
        System.out.println("GuideTextCheck 통과");
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }
}
