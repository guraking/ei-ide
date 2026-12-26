package ei.db.front;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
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
      묶음마다 <<<<<<< SEARCH 줄로 시작하고, 지금 글의 줄을 먼저 적은 다음 ======= 를 쓴다.
      고칠 곳이 아닌 줄과 주석 · 태그 · 속성 · 조회 칼럼 · 별칭 · 값은 지금 글 그대로 둔다.
      고칠 것이 없으면 「그대로」 라고만 쓴다. 설명은 쓰지 않는다.
      """;

  private static final Pattern THINK = Pattern.compile("(?s)<think>.*?(?:</think>|$)");
  /** 가운데 줄은 「=======」. 더 긴 것은 소스의 주석 줄이다. */
  private static final Pattern BLOCK = Pattern.compile("(?ms)^[ \\t]*<{5,}[ \\t]*SEARCH[^\\n]*\\n(.*?)^[ \\t]*={5,9}[ \\t]*\\n(.*?)^[ \\t]*>{5,}(?:[ \\t]*REPLACE)?[^\\n]*$");
  /** 「=======」 로 바로 시작한 묶음. */
  private static final Pattern NO_SEARCH = Pattern.compile("(?ms)^[ \\t]*={5,9}[ \\t]*\\n(.*?)^(?:[ \\t]*={5,9}[ \\t]*\\n)?[ \\t]*>{5,}(?:[ \\t]*REPLACE)?[^\\n]*$");
  private static final Pattern LINE = Pattern.compile("(?m)^[ \\t]*={5,9}[ \\t]*\\n");
  /** 고칠 것이 없다는 답의 첫 줄. */
  private static final Pattern NOTHING = Pattern.compile("그대로|고칠 (?:것|곳|내용|필요)[이가은]? ?없");
  private static final Pattern FENCE = Pattern.compile("(?ms)^[ \\t]*```[^\\n]*\\n(.*?)^[ \\t]*```[ \\t]*$");
  /** 파일 전체로 보려면 원래 글의 이만큼은 되어야 한다. 조각만 보여 준 답으로 파일을 덮지 않는다. */
  private static final double WHOLE = 0.5;

  /** 고친 묶음 안에 또 있으면 앞 묶음의 끝을 빠뜨린 답이다. */
  private static final Pattern MARK = Pattern.compile("(?m)^[ \\t]*(?:<{5,}[ \\t]*SEARCH|>{5,}[ \\t]*REPLACE)");

  private static final Pattern OPEN = Pattern.compile("(?m)^[ \\t]*<{5,}");

  /** 답에 든 고친 묶음마다 [시작, 끝). 첫 줄과 끝 줄의 표시까지. */
  public static List<int[]> blocks(String answer) {
    List<int[]> out = new ArrayList<>();
    Matcher m = BLOCK.matcher(answer);
    while (m.find()) out.add(new int[]{m.start(), m.end()});
    return out;
  }

  /** 고친 묶음을 쓰려던 답인가. 모양이 깨진 것도 센다. */
  public static boolean marked(String answer) { return MARK.matcher(answer).find(); }

  /** 조각 하나를 넣는다. 파일 전체 답으로 보지 않는다. */
  public static Result piece(String text, String block) { return apply(text, block, -1); }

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
    // SEARCH 를 빠뜨리고 바꾼 줄만 적은 묶음들.
    m = NO_SEARCH.matcher(a);
    while (m.find()) {
      end = m.end();
      String[] two = LINE.split(m.group(1), 2);
      String next = two.length == 2 ? replace(now, two[0], two[1]) : widen(now, two[0]);
      if (next == null) failed.add(m.group(1));
      else if (!next.equals(now)) {
        now = next;
        applied++;
      }
    }
    if (end > 0) return new Result(now, applied, failed);
    Matcher f = FENCE.matcher(a);
    if (f.find()) {
      String all = f.group(1);
      if (mayLose >= 0 && !f.find() && !shortened(text, all, mayLose) && all.strip().length() >= text.strip().length() * WHOLE && sameHead(text, all)) return new Result(all.stripTrailing() + "\n", all.strip().equals(text.strip()) ? 0 : 1, List.of());
      return new Result(text, 0, List.of(all.strip()));
    }
    // 고칠 것이 없다는 말이 아니면 못 알아들은 답이다.
    return new Result(text, 0, NOTHING.matcher(a.strip().lines().findFirst().orElse("")).find() ? List.of() : List.of(a.strip()));
  }

  /**
   * 바꾼 줄들만 있을 때: 첫 줄과 끝 줄이 있는 자리를 찾아 그 사이를 바꾼다. 그 자리의 줄이 하나라도 사라지거나, 자리가 없거나 여럿이면 null.
   */
  private static String widen(String text, String to) {
    List<String> want = to.lines().filter(l -> !l.isBlank()).map(String::strip).toList();
    if (want.size() < 2) return null;
    String[] lines = text.split("\n", -1);
    int from = -1;
    int last = -1;
    for (int i = 0; i < lines.length; i++) {
      if (!lines[i].strip().equals(want.get(0))) continue;
      // want 를 앞에서부터 훑으며 소스의 줄이 차례로 다 들어 있는 동안만 넓힌다.
      int k = 1;
      for (int j = i + 1; j < lines.length; j++) {
        if (lines[j].isBlank()) continue;
        String line = lines[j].strip();
        if (line.equals(want.get(want.size() - 1))) {
          if (from >= 0) return null;
          from = i;
          last = j;
        }
        while (k < want.size() && !want.get(k).equals(line)) k++;
        if (k++ >= want.size()) break;
      }
    }
    if (from < 0) return null;
    List<String> out = new ArrayList<>(List.of(lines).subList(0, from));
    out.add(indent(lines[from]) + to.strip());
    out.addAll(List.of(lines).subList(last + 1, lines.length));
    return String.join("\n", out);
  }

  /** 「// ... 나머지는 그대로」 처럼 줄여 적은 자리. 자바스크립트의 ...펼침은 주석이 아니라 걸리지 않는다. */
  private static final Pattern ELIDED = Pattern.compile("(?m)^\\s*(?://|/\\*+|\\*|<!--|\\{/\\*|--|#)\\s*(?:\\.{3}|…|\\(?(?:기존 (?:코드|내용|필드|메서드)들?|(?:나머지|이하|기존)[^\\n]{0,20}?(?:그대로|동일|생략|같음|유지|\\.{3}|…)(?:함|합니다|한다|입니다)?)[ .)]*(?:\\*/}?|-->)?[ \\t]*$).*$");
  /** 줄임표만 있는 줄. */
  private static final Pattern DOTS = Pattern.compile("(?m)^[ \\t]*(\\.{3}|…)[,;]?[ \\t]*$");
  /** 원래 글에 없던 「나머지는 그대로」 같은 줄임이 있는 답인가. */
  public static boolean elided(String before, String after) {
    Matcher m = ELIDED.matcher(after);
    while (m.find()) if (!before.contains(m.group().strip())) return true;
    // 줄임표는 펼침(...a)에도 들어 있어 줄째로 견준다.
    return DOTS.matcher(after).find() && !DOTS.matcher(before).find();
  }

  /** 「기존 로직」 「(생략)」 처럼 줄임표 없이 적은 줄임일 수 있는 주석. 코드의 설명일 수도 있는 것은 group 1 이 비었다. */
  private static final Pattern OMITS = Pattern.compile("(?im)^[ \\t]*(?://|/\\*+|<!--|<%--|\\{/\\*)[ \\t]*\\(?(?:((?:여기에 )?(?:(?:기존|이전|나머지|기타|다른|이하)[^\\n]{0,25}?(?:로직|소스|구현)|(?:기존|나머지|이하) (?:코드|내용|부분))들?|생략|중략|위와 (?:동일|같음)|[^\\n(]{0,25}\\((?:동일|생략)|(?:the )?(?:rest of[^\\n]{0,25}|(?:existing|remaining|other)[^\\n]{0,15} (?:code|logic|implementation)))"
                                                        + "|(?:the )?(?:existing|remaining|other) [^\\n]{1,25}|(?:기존|이전|나머지|기타|다른)[^\\n]{0,25}?(?:코드|내용|부분|데이터|필드|메서드|함수|상태|변수|설정|옵션|처리|훅|템플릿|테이블|칼럼|컬럼|항목|버튼|영역|화면|라우트|리듀서|속성|파라미터|스타일|조건|목록|[a-z]+)들?)(?:[은는을를]? ?그대로[^\\n]{0,10})?[ .…)]*(?:\\*/}?|--%?>)?[ \\t]*$");
  /** 객체 · 배열을 여는 줄, 닫는 줄이나 빈 줄. 그 뒤 · 앞의 주석은 바로 아래 코드의 설명이 아니다. */
  private static final Pattern OPENS = Pattern.compile("(?:[\\[(]|(?:[=:,(\\[]|\\breturn)\\s*\\{)[ \\t]*\\n\\z");
  private static final Pattern CLOSES = Pattern.compile("\\s*\\z|\\n[ \\t]*(?:\\n|[})\\]]|</)");
  private static final Pattern NOTES = Pattern.compile("(?s)/\\*.*?\\*/|<!--.*?-->|(?<!:)//[^\\n]*");
  private static final Pattern NAME = Pattern.compile("[\\p{L}_$][\\p{L}\\p{N}_$]*");

  /** 고친 글이 was 의 코드를 주석으로 대신했는가. elided 가 아닌 것은 was 에 쓰던 낱말이 없어진 때만 그렇게 본다. */
  public static boolean omitted(String was, String now) {
    if (elided(was, now)) return true;
    Matcher m = OMITS.matcher(now);
    while (m.find()) {
      if (was.contains(m.group().strip())) continue;
      int line = m.start() == 0 ? 0 : now.lastIndexOf('\n', m.start() - 2) + 1;
      if (m.group(1) != null || OPENS.matcher(now.substring(line, m.start())).find() || CLOSES.matcher(now).region(m.end(), now.length()).lookingAt()) return !names(now).containsAll(names(was));
    }
    return false;
  }

  /** 주석 밖의 낱말들. */
  private static Set<String> names(String text) {
    Set<String> out = new HashSet<>();
    for (Matcher m = NAME.matcher(NOTES.matcher(text).replaceAll(" ")); m.find(); ) out.add(m.group());
    return out;
  }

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
    if (lost > 0 && omitted(text, all)) return true;
    int less = lines - (int)all.lines().filter(l -> !l.isBlank()).count();
    return less > LOST_LINES && less > lines * mayLose;
  }

  /** 파일의 첫 줄(package · &lt;?xml · &lt;template · import)이 같은가. 메서드 하나만 준 답을 거른다. */
  private static boolean sameHead(String a, String b) { return head(a).equals(head(b)); }

  private static String head(String s) {
    String line = s.strip().lines().findFirst().orElse("");
    return line.replaceAll("^(\\S+).*", "$1");
  }

  /** text 에서 was 가 있는 자리를 now 로 바꾼 글. 들여쓰기는 text 의 것을 따른다. 없거나 여러 곳이면 null. */
  public static String put(String text, String was, String now) { return was.isBlank() ? null : replace(text, was.strip() + "\n", now.strip() + "\n"); }

  /** search 가 한 곳에만 있으면 바꾼 글. 주석 안에도 있으면 주석이 아닌 곳을 고른다. 그대로 없으면 줄 앞뒤 빈칸을 무시하고 찾는다. 없거나 여러 곳이면 null. */
  private static String replace(String text, String search, String to) {
    if (search.isBlank()) return null;
    int at = line(text, search, 0);
    if (at >= 0 && line(text, search, at + 1) >= 0) {
      String live = live(text);
      at = line(live, search, 0);
      if (at < 0 || line(live, search, at + 1) >= 0) return null;
    }
    if (at >= 0) return text.substring(0, at) + to + text.substring(at + search.length());
    String[] want = search.stripTrailing().replaceFirst("^\\s*\\n", "").split("\n");
    List<int[]> lines = new ArrayList<>();
    for (int from = 0; from < text.length(); ) {
      int end = text.indexOf('\n', from);
      if (end < 0) end = text.length();
      lines.add(new int[]{from, end});
      from = end + 1;
    }
    int found = only(text, lines, want, false);
    if (found == NONE) {
      found = only(text, lines, want, true);
      if (found >= 0) to = typed(text.substring(lines.get(found)[0], lines.get(found + want.length - 1)[1]), to);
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

  /** 여러 줄을 감싼 주석. 문자열에 든 /* 를 세지 않게 줄 앞에서 시작한 것만 본다. */
  private static final Pattern COMMENT = Pattern.compile("(?s)<!--.*?-->|<%--.*?--%>|(?m:^)[ \\t]*/\\*.*?\\*/");

  /** 주석을 가린 글. 길이와 줄은 그대로다. 주석으로 남긴 기존 코드에도 같은 줄이 있을 때 쓴다. */
  private static String live(String text) { return COMMENT.matcher(text).replaceAll(m -> m.group().replaceAll("[^\n]", "\1")); }

  private static final int NONE = -1;
  private static final int MANY = -2;

  /** want 의 줄들이 이어서 있는 첫 줄의 차례. 없으면 NONE, 여러 곳이면 MANY. like 면 모양만 다른 따옴표 · 하이픈 · 빈칸을 같게 본다. */
  private static int only(String text, List<int[]> lines, String[] want, boolean like) {
    int found = first(text, lines, want, like);
    return found == MANY ? first(live(text), lines, want, like) : found;
  }

  private static int first(String text, List<int[]> lines, String[] want, boolean like) {
    int found = NONE;
    for (int i = 0; i + want.length <= lines.size(); i++) {
      boolean same = true;
      for (int k = 0; same && k < want.length; k++) {
        String line = text.substring(lines.get(i + k)[0], lines.get(i + k)[1]);
        same = like ? plain(line).strip().equals(plain(want[k]).strip()) : line.strip().equals(want[k].strip());
      }
      if (!same) continue;
      if (found >= 0) return MANY;
      found = i;
    }
    return found;
  }

  private static String plain(String s) {
    return s.replaceAll("[‘’‚‛]", "'").replaceAll("[“”„‟]", "\"").replaceAll("[‐‑‒–—―]", "-").replace('\u00a0', ' ');
  }

  /** AI 가 문자를 다르게 적은 답을 소스의 문자로 되돌린다: 안 바꾼 줄은 소스 그대로, 바꾼 줄은 소스에 그런 문자가 없을 때만 보통 문자로. */
  private static String typed(String source, String to) {
    boolean usual = plain(source).equals(source);
    List<String> out = new ArrayList<>();
    for (String line : to.split("\n", -1)) {
      String kept = usual ? plain(line) : line;
      for (String has : source.split("\n")) if (plain(has).strip().equals(plain(line).strip())) kept = indent(line) + has.strip();
      out.add(kept);
    }
    return String.join("\n", out);
  }

  private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}_]{3,}");
  /** 비슷한 줄로 보려면 첫 줄의 낱말이 이만큼은 들어 있어야 한다. */
  private static final double ALIKE = 0.5;
  /** 비슷한 줄의 앞뒤로 같이 보일 줄 수. */
  private static final int AROUND = 2;

  /** 자리를 찾지 못한 글의 첫 줄과 가장 비슷한 줄을, 줄 번호를 붙여 앞뒤 줄과 함께. 비슷한 줄이 없으면 빈 글. */
  public static String nearest(String text, String search) {
    String first = search.strip().lines().findFirst().orElse("");
    Set<String> words = new HashSet<>();
    for (Matcher m = WORD.matcher(first.toLowerCase(Locale.ROOT)); m.find(); ) words.add(m.group());
    if (words.isEmpty()) return "";
    String[] lines = text.split("\n", -1);
    int best = -1;
    int most = 0;
    for (int k = 0; k < lines.length; k++) {
      String line = lines[k].toLowerCase(Locale.ROOT);
      int n = 0;
      for (String w : words) if (line.contains(w)) n++;
      if (n > most) {
        most = n;
        best = k;
      }
    }
    if (most < words.size() * ALIKE || most == 0) return "";
    StringBuilder b = new StringBuilder();
    for (int k = Math.max(0, best - AROUND); k <= Math.min(lines.length - 1, best + AROUND); k++) b.append(k + 1).append(": ").append(lines[k]).append('\n');
    return b.toString();
  }

  /** search 가 줄의 처음부터 있는 자리. 긴 줄의 끝부분만 같은 것은 세지 않는다. */
  private static int line(String text, String search, int from) {
    int at = text.indexOf(search, from);
    while (at > 0 && text.charAt(at - 1) != '\n') at = text.indexOf(search, at + 1);
    return at;
  }

  /** 첫 줄 뒤의 줄들을 from 들여쓰기에서 to 들여쓰기로 옮긴 글. */
  public static String indented(String text, String from, String to) {
    if (from.equals(to)) return text;
    StringBuilder b = new StringBuilder();
    for (String line : text.split("\n", -1)) b.append(b.isEmpty() || line.isBlank() || !line.startsWith(from) ? line : to + line.substring(from.length())).append('\n');
    return b.substring(0, b.length() - 1);
  }

  /** at 이 있는 줄의 들여쓰기. */
  public static String indentAt(String text, int at) { return indent(text.substring(text.lastIndexOf('\n', at - 1) + 1, text.indexOf('\n', at) < 0 ? text.length() : text.indexOf('\n', at))); }

  private static String indent(String line) { return line.substring(0, line.length() - line.stripLeading().length()); }
}
