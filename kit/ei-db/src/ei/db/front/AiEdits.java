package ei.db.front;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * AI 가 고칠 곳만 적은 답(SEARCH / REPLACE 묶음)이나 파일 전체 답을 원래 글에 넣는다. 못 찾은 묶음은 넣지 않고 센다. IntelliJ 클래스를 쓰지 않는다.
 */
public final class AiEdits {
  private AiEdits() {}

  /** text 는 넣은 뒤의 글, applied 는 넣은 묶음 수(파일 전체 답이면 1), failed 는 자리를 못 찾거나 여러 곳이라 넣지 못한 묶음의 SEARCH 글들. */
  public record Result(String text, int applied, List<String> failed) {}

  /** AI 에게 알려 주는 답의 모양. */
  static final String FORMAT = """
      답은 [지금 글] 에서 고칠 곳만 아래 묶음으로 쓴다. 고칠 곳이 여럿이면 묶음을 여러 번 쓴다.
      <<<<<<< SEARCH
      지금 글에서 바꿀 줄들(빈칸까지 그대로, 그 자리를 찾을 만큼만)
      =======
      바꾼 줄들
      >>>>>>> REPLACE
      새로 넣을 때도 넣을 자리의 앞 줄을 SEARCH 에 적고 REPLACE 에 그 줄과 새 줄을 함께 쓴다.
      고칠 것이 없으면 「그대로」 라고만 쓴다. 설명은 쓰지 않는다.
      """;

  private static final Pattern THINK = Pattern.compile("(?s)<think>.*?(?:</think>|$)");
  /** 가운데 줄은 「=======」. 더 긴 것은 소스의 주석 줄이다. */
  private static final Pattern BLOCK = Pattern.compile("(?ms)^[ \\t]*<{5,}[ \\t]*SEARCH[^\\n]*\\n(.*?)^[ \\t]*={5,9}[ \\t]*\\n(.*?)^[ \\t]*>{5,}(?:[ \\t]*REPLACE)?[^\\n]*$");
  private static final Pattern FENCE = Pattern.compile("(?ms)^[ \\t]*```[^\\n]*\\n(.*?)^[ \\t]*```[ \\t]*$");
  /** 파일 전체로 보려면 원래 글의 이만큼은 되어야 한다. 조각만 보여 준 답으로 파일을 덮지 않는다. */
  private static final double WHOLE = 0.5;

  /** 고친 묶음 안에 또 있으면 앞 묶음의 끝을 빠뜨린 답이다. */
  private static final Pattern MARK = Pattern.compile("(?m)^[ \\t]*(?:<{5,}[ \\t]*SEARCH|>{5,}[ \\t]*REPLACE)");

  private static final Pattern OPEN = Pattern.compile("(?m)^[ \\t]*<{5,}");

  public static Result apply(String text, String answer) { return apply(text, answer, 1); }

  /** mayLose 는 파일 전체 답에서 줄어들어도 되는 줄의 비율. 음수면 전체 답을 받지 않는다(줄여 보낸 글에 대한 답). */
  static Result apply(String text, String answer, double mayLose) {
    String a = THINK.matcher(answer.replace("\r", "")).replaceAll("");
    String now = text;
    int applied = 0;
    List<String> failed = new ArrayList<>();
    Set<String> seen = new HashSet<>();
    Matcher m = BLOCK.matcher(a);
    int end = 0;
    while (m.find()) {
      end = m.end();
      if (MARK.matcher(m.group(1)).find() || MARK.matcher(m.group(2)).find()) {
        failed.add(m.group().strip());
        continue;
      }
      // 작은 모델은 같은 묶음을 되풀이하곤 한다. 한 번만 넣는다.
      if (seen.contains(m.group(1) + "\0" + m.group(2))) continue;
      String next = replace(now, m.group(1), m.group(2));
      if (next == null) failed.add(m.group(1));
      else if (!next.equals(now)) {
        now = next;
        applied++;
        seen.add(m.group(1) + "\0" + m.group(2));
      }
    }
    // 쓰다 끊긴 묶음.
    Matcher rest = OPEN.matcher(a).region(end, a.length());
    if (rest.find()) failed.add(a.substring(rest.start()).strip());
    if (end > 0 || !failed.isEmpty()) return new Result(now, applied, failed);
    Matcher f = FENCE.matcher(a);
    if (f.find()) {
      String all = f.group(1);
      if (mayLose >= 0 && !f.find() && !shortened(text, all, mayLose) && all.strip().length() >= text.strip().length() * WHOLE && sameHead(text, all)) return new Result(all.stripTrailing() + "\n", all.strip().equals(text.strip()) ? 0 : 1, List.of());
      return new Result(text, 0, List.of(all.strip()));
    }
    return new Result(text, 0, List.of());
  }

  /** 「// ... 나머지는 그대로」 처럼 줄여 적은 자리. 자바스크립트의 ...펼침은 주석이 아니라 걸리지 않는다. */
  private static final Pattern ELIDED = Pattern.compile("(?m)^\\s*(?://|/\\*+|\\*|<!--|\\{/\\*|--|#)\\s*(?:\\.{3}|…|\\(?(?:기존 (?:코드|내용|필드|메서드)들?|(?:나머지|이하|기존)[^\\n]{0,20}?(?:그대로|동일|생략|같음|유지|\\.{3}|…)(?:함|합니다|한다|입니다)?)[ .)]*(?:\\*/}?|-->)?[ \\t]*$).*$");
  /** 이만큼까지는 정말 지워서 줄어든 것으로 본다. */
  private static final int LOST_LINES = 3;

  /** 파일 전체라면서 뒤를 줄였거나 줄 수가 많이 줄어든 답인가. */
  private static boolean shortened(String text, String all, double mayLose) {
    Set<String> now = new HashSet<>();
    for (String l : all.split("\n")) now.add(l.strip());
    int lines = 0;
    int lost = 0;
    for (String l : text.split("\n")) {
      if (l.isBlank()) continue;
      lines++;
      if (!now.contains(l.strip())) lost++;
    }
    Matcher m = ELIDED.matcher(all);
    while (lost > 0 && m.find()) if (!text.contains(m.group().strip())) return true;
    int less = lines - (int)all.lines().filter(l -> !l.isBlank()).count();
    return less > LOST_LINES && less > lines * mayLose;
  }

  /** 파일의 첫 줄(package · &lt;?xml · &lt;template · import)이 같은가. 메서드 하나만 준 답을 거른다. */
  private static boolean sameHead(String a, String b) { return head(a).equals(head(b)); }

  private static String head(String s) {
    String line = s.strip().lines().findFirst().orElse("");
    return line.replaceAll("^(\\S+).*", "$1");
  }

  /** search 가 한 곳에만 있으면 바꾼 글. 그대로 없으면 줄 앞뒤 빈칸을 무시하고 찾는다. 없거나 여러 곳이면 null. */
  private static String replace(String text, String search, String to) {
    if (search.isBlank()) return null;
    int at = line(text, search, 0);
    if (at >= 0) return line(text, search, at + 1) >= 0 ? null : text.substring(0, at) + to + text.substring(at + search.length());
    String[] want = search.stripTrailing().replaceFirst("^\\s*\\n", "").split("\n");
    List<int[]> lines = new ArrayList<>();
    for (int from = 0; from < text.length(); ) {
      int end = text.indexOf('\n', from);
      if (end < 0) end = text.length();
      lines.add(new int[]{from, end});
      from = end + 1;
    }
    int found = -1;
    for (int i = 0; i + want.length <= lines.size(); i++) {
      boolean same = true;
      for (int k = 0; same && k < want.length; k++) same = text.substring(lines.get(i + k)[0], lines.get(i + k)[1]).strip().equals(want[k].strip());
      if (!same) continue;
      if (found >= 0) return null;
      found = i;
    }
    if (found < 0) return null;
    // AI 가 줄 앞 빈칸을 빼거나 더했으면 원래 들여쓰기에 맞춘다.
    String has = indent(text.substring(lines.get(found)[0], lines.get(found)[1]));
    String said = indent(want[0]);
    // 첫 줄의 빈칸만 빠뜨린 답이면 나머지 줄은 적은 그대로 쓴다.
    boolean firstOnly = false;
    for (int k = 1; said.isEmpty() && k < want.length; k++) firstOnly |= !indent(want[k]).isEmpty() && indent(want[k]).equals(indent(text.substring(lines.get(found + k)[0], lines.get(found + k)[1])));
    StringBuilder b = new StringBuilder();
    for (String line : to.isEmpty() ? new String[0] : to.stripTrailing().split("\n", -1)) {
      b.append(line.isBlank() ? "" : firstOnly && !indent(line).isEmpty() ? line : line.startsWith(said) ? has + line.substring(said.length()) : line).append('\n');
    }
    int end = lines.get(found + want.length - 1)[1];
    return text.substring(0, lines.get(found)[0]) + b + (end < text.length() ? text.substring(end + 1) : "");
  }

  /** search 가 줄의 처음부터 있는 자리. 긴 줄의 끝부분만 같은 것은 세지 않는다. */
  private static int line(String text, String search, int from) {
    int at = text.indexOf(search, from);
    while (at > 0 && text.charAt(at - 1) != '\n') at = text.indexOf(search, at + 1);
    return at;
  }

  private static String indent(String line) { return line.substring(0, line.length() - line.stripLeading().length()); }
}
