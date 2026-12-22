package local.bootservers;

import java.util.regex.Pattern;

/** 사용 설명서(docs/index.html)를 인터넷 없이 여는 모양으로 바꾼다. IntelliJ 클래스를 쓰지 않는다(점검 GuideTextCheck). */
final class GuideText {
    /** 웹 글꼴 줄. 막힌 PC 에서는 응답을 기다리느라 화면이 늦게 뜨므로 빼고 PC 글꼴을 쓴다. */
    private static final Pattern WEB_LINK = Pattern.compile("<link\\b[^>]*\\bhref=\"https?://[^>]*>\\s*");
    private static final String HTML_TAG = "<html lang=\"ko\">";

    private GuideText() {}

    /** version 은 설명서 머리의 「판」 에 보인다. 이 값이 있으면 설명서가 GitHub 에 마지막 판을 묻지 않는다. */
    static String offline(String html, String version, boolean dark) {
        String tag = "<html lang=\"ko\" data-app=\"" + version + "\" data-theme=\"" + (dark ? "dark" : "light") + "\">";
        return WEB_LINK.matcher(html).replaceAll("").replace(HTML_TAG, tag);
    }
}
