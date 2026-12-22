package local.bootservers.css;

import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 작업대 예제 HTML 을 React(JSX) 로 바꾼다: class → className 같은 속성 이름, 닫는 태그 없는 태그의 「/&gt;」, style 글 → 객체,
 * 주석, 맨 바깥 태그가 여럿이면 &lt;&gt;…&lt;/&gt; 로 감싸기.
 */
final class ReactHtml {

    private static final Pattern PIECE = Pattern.compile("<!--(.*?)-->|<(/?)([a-zA-Z][\\w-]*)((?:\\s+[\\w:-]+(?:=\"[^\"]*\")?)*)\\s*/?>", Pattern.DOTALL);
    private static final Pattern ATTRIBUTE = Pattern.compile("(\\s+)([\\w:-]+)(?:=\"([^\"]*)\")?");
    private static final Set<String> VOID_TAGS = Set.of("area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta", "source", "track", "wbr");
    private static final Map<String, String> NAMES = Map.ofEntries(Map.entry("class", "className"), Map.entry("for", "htmlFor"),
            Map.entry("colspan", "colSpan"), Map.entry("rowspan", "rowSpan"), Map.entry("maxlength", "maxLength"),
            Map.entry("readonly", "readOnly"), Map.entry("tabindex", "tabIndex"), Map.entry("datetime", "dateTime"),
            Map.entry("inputmode", "inputMode"), Map.entry("autocomplete", "autoComplete"), Map.entry("novalidate", "noValidate"),
            Map.entry("popovertarget", "popoverTarget"));
    private static final Set<String> NUMBERS = Set.of("colSpan", "rowSpan", "maxLength", "tabIndex", "rows", "cols", "size");
    /** 값이 고정이 아닌 입력 칸. value 를 그대로 두면 React 가 입력을 막으므로 defaultValue 로 바꾼다. */
    private static final Pattern FIXED_VALUE_INPUT = Pattern.compile("\\btype=\"(checkbox|radio|button|submit|reset|hidden)\"");
    private static final String INDENT = "  ";

    private ReactHtml() {
    }

    static String convert(String html) {
        StringBuilder out = new StringBuilder();
        Matcher m = PIECE.matcher(html);
        int end = 0;
        int depth = 0;
        int roots = 0;
        while (m.find()) {
            out.append(html, end, m.start());
            end = m.end();
            if (m.group(1) != null) {
                out.append("{/*").append(m.group(1)).append("*/}");
                roots += depth == 0 ? 1 : 0;
                continue;
            }
            String tag = m.group(3);
            if (!m.group(2).isEmpty()) {
                depth--;
                out.append(m.group());
                continue;
            }
            roots += depth == 0 ? 1 : 0;
            boolean alone = VOID_TAGS.contains(tag.toLowerCase(Locale.ROOT));
            depth += alone ? 0 : 1;
            out.append('<').append(tag);
            attributes(tag, m.group(4), out);
            out.append(alone ? " />" : ">");
        }
        out.append(html, end, html.length());
        if (roots <= 1) {
            return out.toString();
        }
        return "<>\n" + INDENT + CssExamples.indented(out.toString(), INDENT) + "\n</>";
    }

    private static void attributes(String tag, String text, StringBuilder out) {
        Matcher a = ATTRIBUTE.matcher(text);
        while (a.find()) {
            String name = NAMES.getOrDefault(a.group(2), a.group(2));
            String value = a.group(3);
            if (name.equals("checked")) {
                name = "defaultChecked";
            } else if (name.equals("value") && tag.equals("input") && !FIXED_VALUE_INPUT.matcher(text).find()) {
                name = "defaultValue";
            }
            out.append(a.group(1)).append(name);
            if (value == null) {
                continue;
            }
            out.append('=');
            if (name.equals("style")) {
                out.append(style(value));
            } else if (NUMBERS.contains(name)) {
                out.append('{').append(value).append('}');
            } else {
                out.append('"').append(value).append('"');
            }
        }
    }

    /** 「width: 70%; --rate: 1」 → {{ width: '70%', '--rate': '1' }}. */
    private static String style(String text) {
        StringBuilder out = new StringBuilder();
        for (String one : text.split(";")) {
            int colon = one.indexOf(':');
            if (colon < 0) {
                continue;
            }
            String name = one.substring(0, colon).strip();
            out.append(out.isEmpty() ? "" : ", ");
            if (name.startsWith("--")) {
                out.append('\'').append(name).append('\'');
            } else {
                out.append(Pattern.compile("-([a-z])").matcher(name).replaceAll(r -> r.group(1).toUpperCase(Locale.ROOT)));
            }
            out.append(": '").append(one.substring(colon + 1).strip().replace("'", "\\'")).append('\'');
        }
        return "{{ " + out + " }}";
    }
}
