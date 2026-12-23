package ei.db.ai;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * AI 답(마크다운)을 화면 조각으로 나눈다: 글은 HTML, 코드 블록은 원문.
 * 받는 중인 답도 그대로 넣는다. 아직 닫히지 않은 코드 블록은 끝까지를 코드로 보고 closed 를 끈다.
 * 답에 섞인 태그(List&lt;String&gt;, &lt;if test&gt;)는 태그로 읽지 않고 글자로 보인다.
 */
public final class AiMarkdown {
  private AiMarkdown() {}

  /** code 면 text 는 코드 원문, 아니면 HTML(body 안쪽). lang 은 코드 블록에 적힌 언어(없으면 빈 글). */
  public record Block(boolean code, String lang, String text, boolean closed) {}

  private static final Pattern FENCE = Pattern.compile("^(\\s*)(`{3,}|~{3,})\\s*([^\\s`{]*)[^`]*$");
  private static final Pattern HEADING = Pattern.compile("^\\s{0,3}(#{1,6})\\s+(.*?)\\s*#*\\s*$");
  private static final Pattern RULE = Pattern.compile("^\\s*([-*_])(\\s*\\1){2,}\\s*$");
  private static final Pattern ITEM = Pattern.compile("^(\\s*)([-*+]|\\d{1,9}[.)])\\s+(.*)$");
  private static final Pattern QUOTE = Pattern.compile("^\\s*>\\s?(.*)$");
  private static final Pattern TABLE_LINE = Pattern.compile("^\\s*\\|.*\\|\\s*$");
  private static final Pattern TABLE_RULE = Pattern.compile("^\\s*\\|(\\s*:?-+:?\\s*\\|)+\\s*$");
  private static final Pattern CODE_SPAN = Pattern.compile("(`+)(.+?)(?<!`)\\1(?!`)");
  private static final Pattern BOLD = Pattern.compile("\\*\\*(?=\\S)(.+?)(?<=\\S)\\*\\*");
  /** COUNT(*) · a * b 를 기울임으로 읽지 않게 별표 바깥쪽이 낱말 · 괄호가 아닐 때만. */
  private static final Pattern ITALIC = Pattern.compile("(?<![\\w*(.])\\*(?=[^\\s*)])([^*]+?)(?<=[^\\s*(])\\*(?![\\w*)])");
  private static final Pattern LINK = Pattern.compile("\\[([^\\]]+)]\\((https?://[^)\\s]+)\\)");

  /** 코드 블록에 적히는 언어 이름 → 파일 확장자. 없는 이름은 그대로 확장자로 본다. */
  private static final Map<String, String> EXTENSIONS = Map.ofEntries(
    Map.entry("oracle", "sql"), Map.entry("plsql", "sql"), Map.entry("mysql", "sql"), Map.entry("postgresql", "sql"), Map.entry("postgres", "sql"),
    Map.entry("mybatis", "xml"), Map.entry("javascript", "js"), Map.entry("typescript", "ts"), Map.entry("kotlin", "kt"), Map.entry("python", "py"),
    Map.entry("bash", "sh"), Map.entry("shell", "sh"), Map.entry("yaml", "yml"), Map.entry("markdown", "md"));
  private static final String PLAIN = "txt";

  public static String extension(String lang) {
    String key = lang.toLowerCase(Locale.ROOT);
    return key.matches("\\w+") ? EXTENSIONS.getOrDefault(key, key) : PLAIN;
  }

  public static List<Block> parse(String answer) {
    List<Block> out = new ArrayList<>();
    List<String> text = new ArrayList<>();
    String[] lines = answer.replace("\r", "").split("\n", -1);
    int i = 0;
    while (i < lines.length) {
      Matcher fence = FENCE.matcher(lines[i]);
      if (!fence.matches()) {
        text.add(lines[i++]);
        continue;
      }
      flush(text, out);
      int indent = fence.group(1).length();
      String mark = fence.group(2);
      StringBuilder code = new StringBuilder();
      boolean closed = false;
      for (i++; i < lines.length && !closed; i++) {
        String line = lines[i].strip();
        closed = line.length() >= mark.length() && line.chars().allMatch(c -> c == mark.charAt(0));
        if (!closed) code.append(outdent(lines[i], indent)).append('\n');
      }
      out.add(new Block(true, fence.group(3), code.toString().stripTrailing(), closed));
    }
    flush(text, out);
    return out;
  }

  /** 목록 안에 들여 쓴 코드 블록은 그 들여쓰기만큼 당긴다. */
  private static String outdent(String line, int indent) {
    int k = 0;
    while (k < indent && k < line.length() && Character.isWhitespace(line.charAt(k))) k++;
    return line.substring(k);
  }

  private static void flush(List<String> lines, List<Block> out) {
    String html = html(lines);
    lines.clear();
    if (!html.isEmpty()) out.add(new Block(false, "", html, true));
  }

  private record Level(int indent, String tag) {}

  private static String html(List<String> lines) {
    StringBuilder b = new StringBuilder();
    List<String> para = new ArrayList<>();
    Deque<Level> lists = new ArrayDeque<>();
    int i = 0;
    while (i < lines.size()) {
      String line = lines.get(i);
      Matcher item = ITEM.matcher(line);
      boolean rule = RULE.matcher(line).matches();
      if (!rule && item.matches()) {
        paragraph(para, b);
        item(item, lists, b);
        i++;
        continue;
      }
      if (line.isBlank()) {
        paragraph(para, b);
        i++;
        continue;
      }
      // 항목 아래 들여 쓴 줄은 그 항목에 이어진다.
      if (!lists.isEmpty() && Character.isWhitespace(line.charAt(0)) && !TABLE_LINE.matcher(line).matches()) {
        b.append("<br>").append(inline(line.strip()));
        i++;
        continue;
      }
      closeLists(lists, b);
      Matcher heading = HEADING.matcher(line);
      Matcher quote = QUOTE.matcher(line);
      if (rule) {
        paragraph(para, b);
        b.append("<hr>");
      }
      else if (heading.matches()) {
        paragraph(para, b);
        int level = heading.group(1).length();
        b.append("<h").append(level).append('>').append(inline(heading.group(2))).append("</h").append(level).append('>');
      }
      else if (quote.matches()) {
        paragraph(para, b);
        b.append("<blockquote>").append(inline(quote.group(1)));
        while (i + 1 < lines.size() && (quote = QUOTE.matcher(lines.get(i + 1))).matches()) {
          b.append("<br>").append(inline(quote.group(1)));
          i++;
        }
        b.append("</blockquote>");
      }
      else if (TABLE_LINE.matcher(line).matches() && i + 1 < lines.size() && TABLE_RULE.matcher(lines.get(i + 1)).matches()) {
        paragraph(para, b);
        b.append("<table>");
        row(line, "th", b);
        for (i += 2; i < lines.size() && TABLE_LINE.matcher(lines.get(i)).matches(); i++) row(lines.get(i), "td", b);
        b.append("</table>");
        continue;
      }
      else {
        para.add(inline(line.strip()));
      }
      i++;
    }
    paragraph(para, b);
    closeLists(lists, b);
    return b.toString();
  }

  private static void paragraph(List<String> para, StringBuilder b) {
    if (para.isEmpty()) return;
    b.append("<p>").append(String.join("<br>", para)).append("</p>");
    para.clear();
  }

  private static void item(Matcher item, Deque<Level> lists, StringBuilder b) {
    int indent = item.group(1).length();
    boolean ordered = Character.isDigit(item.group(2).charAt(0));
    String tag = ordered ? "ol" : "ul";
    while (!lists.isEmpty() && (lists.peek().indent() > indent || lists.peek().indent() == indent && !lists.peek().tag().equals(tag))) {
      b.append("</li></").append(lists.pop().tag()).append('>');
    }
    if (!lists.isEmpty() && lists.peek().indent() == indent) b.append("</li>");
    else {
      lists.push(new Level(indent, tag));
      b.append('<').append(tag);
      // 코드 블록으로 끊긴 번호 목록이 1 부터 다시 시작하지 않게.
      if (ordered) b.append(" start=\"").append(item.group(2), 0, item.group(2).length() - 1).append('"');
      b.append('>');
    }
    b.append("<li>").append(inline(item.group(3)));
  }

  private static void closeLists(Deque<Level> lists, StringBuilder b) {
    while (!lists.isEmpty()) b.append("</li></").append(lists.pop().tag()).append('>');
  }

  private static void row(String line, String tag, StringBuilder b) {
    String body = line.strip();
    b.append("<tr>");
    // 셀 안의 \| 는 나누는 자리가 아니다.
    for (String cell : body.substring(1, body.length() - 1).split("(?<!\\\\)\\|", -1)) {
      b.append('<').append(tag).append('>').append(inline(cell.strip().replace("\\|", "|"))).append("</").append(tag).append('>');
    }
    b.append("</tr>");
  }

  /** 한 줄 안의 `코드` · **굵게** · *기울임* · [글](주소). 나머지는 글자 그대로. */
  static String inline(String s) {
    StringBuilder b = new StringBuilder();
    Matcher m = CODE_SPAN.matcher(s);
    List<String> codes = new ArrayList<>();
    int last = 0;
    // 굵게 안에 코드가 든 **`a` 값** 도 되게, 코드는 자리만 남겨 두고 끝에 되돌린다.
    while (m.find()) {
      b.append(s, last, m.start()).append(HOLD).append((char)(HOLD_BASE + codes.size())).append(HOLD);
      codes.add("<code>" + escape(m.group(2).strip()) + "</code>");
      last = m.end();
    }
    String html = escape(b.append(s.substring(last)).toString());
    html = LINK.matcher(html).replaceAll("<a href=\"$2\">$1</a>");
    html = BOLD.matcher(html).replaceAll("<b>$1</b>");
    html = ITALIC.matcher(html).replaceAll("<i>$1</i>");
    for (int k = 0; k < codes.size(); k++) html = html.replace("" + HOLD + (char)(HOLD_BASE + k) + HOLD, codes.get(k));
    return html;
  }

  private static final char HOLD = '\uE000';
  private static final char HOLD_BASE = '\uE001';

  public static String escape(String s) {
    return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
  }
}
