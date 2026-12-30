package ei.db.ai;

import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 한 번에 못 보내는 긴 파일을 AI 가 줄 범위로 골라 읽게 한다. IntelliJ 클래스를 쓰지 않는다. */
public final class AiLines {
  private AiLines() {}

  /** 줄 번호는 1부터, to 도 들어간다. */
  public record Range(int from, int to) {
    @Override public String toString() { return from + "~" + to; }
  }

  /** AI 가 달라고 한 이름과 줄 범위. 범위를 적지 않았으면 lines 가 null. */
  public record Want(String name, Range lines) {
    @Override public String toString() { return lines == null ? name : name + ":" + lines; }
  }

  /**
   * 바뀐 줄들(changed, 0부터 · to 는 안 들어감) 사이에서 접어 둘 안 바뀐 줄 범위(0부터 · to 는 안 들어감).
   * 바뀐 줄 앞뒤 keep 줄과 맨 첫 줄은 남기고, least 줄보다 짧은 곳은 접지 않는다.
   */
  public static List<int[]> folds(List<int[]> changed, int lines, int keep, int least) {
    List<int[]> out = new java.util.ArrayList<>();
    if (changed.isEmpty()) return out;
    int from = 1;
    for (int k = 0; k <= changed.size(); k++) {
      int to = k < changed.size() ? changed.get(k)[0] - keep : lines;
      if (to - from >= least) out.add(new int[] {from, to});
      if (k < changed.size()) from = Math.max(from, changed.get(k)[1] + keep);
    }
    return out;
  }

  /** 함수들을 감싼 것(화면의 useOrder)이 이보다 길면(글자) 안의 함수들을 적는다. */
  private static final int WRAPPER = 6_000;
  /** 「120~260」 · 「L120-L260」 · 「120줄~260줄」 · 「120」. */
  private static final String RANGE = "(?:L|줄\\s*)?(\\d{1,6})\\s*줄?(?:\\s*[~∼～–-]\\s*L?(\\d{1,6})\\s*줄?)?";
  private static final Pattern AFTER_NAME = Pattern.compile("^\\s*:?\\s*" + RANGE + "\\s*$");
  private static final Pattern IN_PARENS = Pattern.compile("\\(\\s*(" + RANGE + ")\\s*\\)");
  private static final Pattern WANT = Pattern.compile("(.+):(\\d{1,6}~\\d{1,6})");

  /** 괄호 안에 적은 줄 범위를 괄호 밖으로. */
  public static String opened(String line) { return IN_PARENS.matcher(line).replaceAll(" $1"); }

  /** 이름 뒤에 남은 글이 줄 범위이면 그것, 아니면 null. */
  public static Range after(String rest) {
    Matcher m = AFTER_NAME.matcher(rest);
    if (!m.matches()) return null;
    int a = Integer.parseInt(m.group(1));
    int b = m.group(2) == null ? a : Integer.parseInt(m.group(2));
    return a == 0 && b == 0 ? null : new Range(Math.max(1, Math.min(a, b)), Math.max(a, b));
  }

  /** Want.toString 의 반대. */
  public static Want want(String text) {
    Matcher m = WANT.matcher(text);
    Range lines = m.matches() ? after(m.group(2)) : null;
    return lines == null ? new Want(text, null) : new Want(m.group(1), lines);
  }

  /** 그 줄들에 줄 번호를 붙인 글. limit 글자까지만 넣고 어디까지인지 적는다. name 은 이어서 달라고 할 때 쓸 이름. */
  public static String slice(String text, Range lines, String name, int limit) {
    String[] all = text.split("\n", -1);
    int from = lines.from();
    if (from > all.length) return "(전체 " + all.length + "줄이라 " + lines + "줄은 없다)\n";
    int last = Math.min(lines.to(), all.length);
    StringBuilder b = new StringBuilder();
    int k = from;
    for (; k <= last; k++) {
      String line = k + "\t" + all[k - 1] + "\n";
      if (b.length() + line.length() > limit) break;
      b.append(line);
    }
    // 한 줄이 자리보다 길면 그 줄의 앞부분만.
    if (k == from) {
      b.append(k).append('\t').append(all[k - 1], 0, Math.min(all[k - 1].length(), Math.max(0, limit))).append("…(줄이 길어 줄임)\n");
      k++;
    }
    String head = "(전체 " + all.length + "줄 가운데 " + new Range(from, k - 1) + "줄. 왼쪽 숫자는 줄 번호다)\n";
    return head + b + (k <= last ? "…(자리가 모자라 여기까지. 이어서 보려면 「필요: " + name + " " + new Range(k, last) + "」)\n" : "");
  }

  /** 일부만 보낸 파일의 메서드 · 쿼리가 있는 줄들과 이어서 읽는 법. limit 글자까지. */
  public static String map(String text, String name, int limit) {
    int[] at = {0, 1};
    StringBuilder b = new StringBuilder("[" + name + " 전체 " + line(text, at, text.length()) + "줄] 못 받은 곳은 「필요: " + name + " 120~260」 처럼 줄 범위로 달라고 한다.");
    at = new int[]{0, 1};
    List<AiMethods.Method> all = AiMethods.split(text, Set.of(), WRAPPER);
    String open = " 메서드 · 쿼리의 줄: ";
    for (AiMethods.Method m : all) {
      String one = open + m.name() + " " + new Range(line(text, at, m.from()), line(text, at, m.to() - 1));
      if (b.length() + one.length() > limit) {
        b.append(" …");
        break;
      }
      b.append(one);
      open = ", ";
    }
    return b.append('\n').toString();
  }

  /** to 가 있는 줄. at 은 앞에서 센 자리와 그 줄 번호라 처음부터 다시 세지 않는다. */
  private static int line(String text, int[] at, int to) {
    for (; at[0] < to; at[0]++) if (text.charAt(at[0]) == '\n') at[1]++;
    return at[1];
  }
}
