package ei.db.front;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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

  /** 줄 앞이나 여는 괄호 바로 뒤에서 시작하는 주석. 코드 끝에 붙은 주석은 그 줄의 설명이라 보지 않는다. */
  private static final Pattern NOTE = Pattern.compile("(?m)(?:^|[{(\\[>])[ \\t]*+((?://++|/\\*++(?!/)|<!--|<%--|\\*(?=[ \\t])|#(?=[ \\t])|--(?=[ \\t(\\[.…가-힣]))([^\\n]*+))$");
  private static final Pattern NOTE_END = Pattern.compile("\\*/}?|--%?>");
  /** 문자열(주석이 아니다)이나 주석. */
  private static final Pattern NOTES = Pattern.compile("(?s)\"(?:\\\\.|[^\"\\\\\\n])*+\"|'(?:\\\\.|[^'\\\\\\n])*+'|\\{/\\*.*?\\*/}|/\\*.*?\\*/|<!--.*?-->|<%--.*?--%>|(?<!:)//[^\\n]*+|(?<![^\\s])--(?=[ \\t(\\[.…가-힣])[^\\n]*+");
  private static final Pattern NAME = Pattern.compile("[\\p{L}_$][\\p{L}\\p{N}_$]*");
  private static final Set<String> KEYWORDS = Set.of("const", "let", "var", "function", "async", "await", "return", "if", "else", "for", "of", "in", "new", "this", "try", "catch", "finally", "break", "continue");
  /** 줄임표만 있는 줄. */
  private static final Pattern DOTS = Pattern.compile("(?m)^[ \\t]*(\\.{3}|…)[,;]?[ \\t]*$");

  /** 있던 것을 그대로 둔다는 말. */
  private static final String KEEPS = "동일|같음|같습|생략|중략|그대로|유지|나머지|(?:변경|수정)(?: ?사항| ?내용| ?된 ?것)?[은는이가]? ?(?:없|하지|되지|안 )|\\b(?:existing|unchanged|remaining|omitted|same|no changes?|rest of|keep|as[- ]is)\\b";
  private static final Pattern KEPT = Pattern.compile("(?i)" + KEEPS);
  /** 있던 것을 가리키는 말. */
  private static final String OLD = KEEPS + "|기존|이전|원래|원본|기타|다른|이하|위와|\\b(?:previous|original|other)\\b|\\.{3}|…";
  private static final Pattern HINT = Pattern.compile("(?i)" + OLD);
  /** 있던 것을 바꾸거나 없앴다는 말. */
  private static final Pattern CHANGED = Pattern.compile("(?i)제거|삭제|대신|교체|대체|옮|이동|분리|개선|변경|수정|remov|replac|instead|moved|delet");
  /** 데이터 · 화면이 아니라 코드를 가리키는 말이거나, 가리키는 것 없이 그대로라는 말뿐이면 바로 아래 줄의 설명이 아니다. */
  private static final String CODE = "(?:코드|로직|소스|구현|함수|메서드|필드|처리|내용|본문|부분|\\b(?:code|logic|implementation|functions?|methods?)\\b)";
  private static final Pattern STANDS = Pattern.compile("(?i).*" + CODE + ".*|(?>" + OLD + "|합니다|한다|입니다|둡니다|둔다|둠|않습니다|않음|중간|이후|아래|여기|before|above|as|[위과와은는을를이가도음함됨\\s\\p{P}\\p{S}]++)++");
  /** 그 말로 끝나는 주석. */
  private static final Pattern LAST = Pattern.compile("(?i).*(?:" + CODE + "들?|" + KEEPS + ")(?>수행|실행|합니다|한다|입니다|둡니다|둔다|둠|않습니다|않음|[을를은는함음됨\\s\\p{P}\\p{S}]++)*+");
  /** 원래 글과 견주지 않아도 줄인 것이 분명한 말. */
  private static final Pattern SURELY = Pattern.compile("(?:\\.{3}|…).*|\\(?(?:나머지|이하).{0,20}?(?:그대로|동일|생략|같음|유지)(?:함|합니다|한다|입니다)?[\\s.)]*|\\(?(?:기존|나머지|이하).{0,20}(?:생략|\\.{3}|…)[\\s.)]*");
  /** 아래 줄의 설명일 수 없게, 그 줄 말고도 있던 것을 가리키는 말. 「검색 조건을 그대로 넘긴다」 · 「다른 조건은 서버에서 처리」 · 「조회 중...」 은 아니다. */
  private static final Pattern REST = Pattern.compile("(?i)기존|이전|원래|원본|기타|이하|위와|생략|중략|나머지(?![은는])|다른\\s*" + CODE + "|\\b(?:existing|remaining|previous|original|omitted|rest|other|same|keep)\\b|(?<![\\s중다요]|ing)\\s*(?:\\.{3}|…)$");
  /** 객체 · 배열을 여는 줄. 그 뒤의 주석은 바로 아래 줄만의 설명이 아니다. */
  private static final Pattern OPENS = Pattern.compile("(?:[\\[(]|(?:[=:,(\\[]|\\breturn)\\s*\\{)\\s*\\z");
  private static final Pattern CLOSES = Pattern.compile("[})\\]]|</");
  /** 줄 수의 곱이 이보다 크면 맞추지 않고 한 덩어리로 견준다. */
  private static final long MATCHED = 9_000_000;

  /** 주석 한 줄. mark 는 표시까지의 글, said 는 그 안의 말, [from, to) 는 자리. */
  private record Note(String mark, String said, int from, int to) {}

  /** now 에 새로 적은, 있던 코드를 가리키는 주석들. */
  private static List<Note> notes(String was, String now) {
    List<Note> out = new ArrayList<>();
    for (Matcher m = NOTE.matcher(now); m.find(); ) {
      String said = m.group(2);
      int to = m.end();
      Matcher end = NOTE_END.matcher(said);
      if (end.find()) {
        String rest = said.substring(end.end()).strip();
        if (!rest.isEmpty() && !CLOSES.matcher(rest).lookingAt()) continue;
        to = m.start(2) + end.end();
        said = said.substring(0, end.start());
      }
      String mark = now.substring(m.start(1), to);
      if (HINT.matcher(said).find() && (KEPT.matcher(said).find() || !CHANGED.matcher(said).find()) && !was.contains(mark.strip())) out.add(new Note(mark, said.strip(), m.start(1), to));
    }
    return out;
  }

  /** 주석 바로 아래의 코드 줄. 블록이 끝나거나 빈 줄이면 null. code 는 주석을 비운 text. */
  private static String below(String code, String text, Note n) {
    for (int from = n.to; from < code.length(); ) {
      int end = code.indexOf('\n', from);
      if (end < 0) end = code.length();
      String line = code.substring(from, end).strip();
      if (!line.isEmpty()) return CLOSES.matcher(line).lookingAt() ? null : line;
      if (from > n.to && text.substring(from, end).isBlank()) return null;
      from = end + 1;
    }
    return null;
  }

  /** 원래 글에 없던 「나머지는 그대로」 같은 줄임이 있는 답인가. 무엇이 없어졌는지는 보지 않는다. */
  public static boolean elided(String before, String after) {
    List<Note> notes = notes(before, after);
    String code = notes.isEmpty() ? "" : code(after);
    for (Note n : notes) if (SURELY.matcher(n.said).matches() || STANDS.matcher(n.said).matches() && LAST.matcher(n.said).matches() && below(code, after, n) == null) return true;
    // 줄임표는 펼침(...a)에도 들어 있어 줄째로 견준다.
    return DOTS.matcher(after).find() && !DOTS.matcher(before).find();
  }

  /** 고친 글이 was 의 코드를 주석으로 대신했는가: 줄임표를 새로 적었거나, 있던 것을 가리키는 새 주석의 자리에서 was 의 코드가 없어졌다. */
  public static boolean omitted(String was, String now) {
    if (was.isBlank()) return elided(was, now);
    if (DOTS.matcher(now).find() && !DOTS.matcher(was).find()) return true;
    List<Note> notes = notes(was, now);
    if (notes.isEmpty()) return false;
    String code = code(now);
    Lines a = Lines.of(code(was));
    Lines b = Lines.of(code);
    int[] same = same(a.text, b.text);
    int line = 0;
    int read = 0;
    for (Note n : notes) {
      for (; read < n.to; read++) if (now.charAt(read) == '\n') line++;
      // 있던 줄을 주석으로 남긴 것이다.
      if (a.count.containsKey(n.said)) continue;
      if (n.said.startsWith("...") || n.said.startsWith("…")) return true;
      boolean stands = STANDS.matcher(n.said).matches();
      String next = below(code, now, n);
      boolean opens = !stands && next != null && !next.startsWith("...") && OPENS.matcher(now.substring(now.lastIndexOf('\n', now.lastIndexOf('\n', n.from) - 1) + 1, n.from)).find();
      // 데이터 · 화면을 가리키는 주석이 새로 쓴 줄 위에 있으면 그 줄의 설명이다. 이름이 없어진 줄(rest 가 아니면 이름의 절반이 없어진 줄)이 새 줄보다 많을 때만 줄인 것으로 본다.
      boolean tells = !stands && !opens && next != null && !a.count.containsKey(next);
      boolean rest = REST.matcher(n.said).find() || KEPT.matcher(n.said).find() && LAST.matcher(n.said).matches();
      int to = 0;
      while (to < same.length && b.at.get(to) <= line) to++;
      int from = to - 1;
      while (from >= 0 && same[from] < 0) from--;
      while (to < same.length && same[to] < 0) to++;
      Set<String> left = new HashSet<>();
      for (Set<String> l : b.has.subList(from + 1, to)) left.addAll(l);
      int less = to - from - 1;
      for (int k = from < 0 ? 0 : same[from] + 1; k < (to < same.length ? same[to] : a.text.size()); k++) {
        String l = a.text.get(k);
        Set<String> names = a.has.get(k);
        long gone = names.stream().filter(x -> !left.contains(x) && b.names.getOrDefault(x, 0) < a.names.get(x)).count();
        boolean most = gone * 2 >= names.size();
        if (gone > 0 && (next == null || opens || !tells && most || (rest || most) && less-- <= 0) || stands && next == null && b.count.getOrDefault(l, 0) < a.count.get(l)) return true;
      }
    }
    return false;
  }

  /** 이름이 있는 코드 줄들. has 는 줄마다의 이름, at 은 줄 번호, count · names 는 줄과 이름이 나온 횟수. */
  private record Lines(List<String> text, List<Set<String>> has, List<Integer> at, Map<String, Integer> count, Map<String, Integer> names) {
    static Lines of(String code) {
      Lines out = new Lines(new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), new HashMap<>(), new HashMap<>());
      int at = 0;
      for (String l : code.split("\n", -1)) {
        String line = l.strip();
        Set<String> names = line.startsWith("</") ? Set.of() : AiEdits.names(line);
        if (!names.isEmpty()) {
          out.text.add(line);
          out.has.add(names);
          out.at.add(at);
          for (String n : names) out.names.merge(n, 1, Integer::sum);
        }
        out.count.merge(line, 1, Integer::sum);
        at++;
      }
      return out;
    }
  }

  /** b 의 줄마다 짝이 되는 a 의 줄. 없으면 -1. */
  private static int[] same(List<String> a, List<String> b) {
    int[] out = new int[b.size()];
    java.util.Arrays.fill(out, -1);
    int head = 0;
    int n = a.size();
    int m = b.size();
    while (head < n && head < m && a.get(head).equals(b.get(head))) out[head] = head++;
    while (n > head && m > head && a.get(n - 1).equals(b.get(m - 1))) out[--m] = --n;
    if ((long)(n - head) * (m - head) > MATCHED) return out;
    int[][] most = new int[n - head + 1][m - head + 1];
    for (int i = n - head - 1; i >= 0; i--) for (int k = m - head - 1; k >= 0; k--) most[i][k] = a.get(head + i).equals(b.get(head + k)) ? most[i + 1][k + 1] + 1 : Math.max(most[i + 1][k], most[i][k + 1]);
    for (int i = 0, k = 0; i < n - head && k < m - head; ) {
      if (a.get(head + i).equals(b.get(head + k))) out[head + k++] = head + i++;
      else if (most[i + 1][k] >= most[i][k + 1]) i++;
      else k++;
    }
    return out;
  }

  /** 주석을 빈칸으로 바꾼 글. 길이와 줄은 그대로다. */
  private static String code(String text) { return NOTES.matcher(text).replaceAll(m -> "\"'".indexOf(m.group().charAt(0)) >= 0 ? Matcher.quoteReplacement(m.group()) : m.group().replaceAll("[^\n]", " ")); }

  /** 예약어를 뺀 이름들. */
  private static Set<String> names(String code) {
    Set<String> out = new HashSet<>();
    for (Matcher m = NAME.matcher(code); m.find(); ) if (!KEYWORDS.contains(m.group())) out.add(m.group());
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
