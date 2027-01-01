package ei.db.ai;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 정리를 보이기 전에 AI 가 적는 「잘못될 수 있는 경우」 표. 한 줄이 「경우 | 마지막에 남는 것 | 괜찮음 또는 문제」 다.
 * 사용자에게는 보이지 않는다. 문제로 적은 것이 정리에 옮겨졌는지 Moa 가 본다. IntelliJ 클래스를 쓰지 않는다.
 */
final class AiCases {
  private AiCases() {}

  /** 경우 하나. end: 마지막에 남는 것, bad: 문제인가, blank: 남는 것이나 판단을 적지 않았는가. */
  record Row(String when, String end, boolean bad, boolean blank) {
    @Override public String toString() { return when + (end.isEmpty() ? "" : " → " + end); }
  }

  private static final Pattern BAR = Pattern.compile("(?<!\\|)\\|(?!\\|)");
  private static final Pattern LEAD = Pattern.compile("^(?:[-*•]|\\d{1,3}[.)])\\s+");
  private static final Pattern EMPTY = Pattern.compile("[\\s\\-–—?？….~/*`]*");
  private static final Pattern RULE = Pattern.compile("[\\s:\\-|]+");
  private static final Pattern FINE = Pattern.compile("문제\\s*(?:가|는)?\\s*(?:될\\s*것(?:은|이)?\\s*)?(?:없|아니|아님|안\\s*됨)\\S*|괜찮\\S*|정상");
  private static final Pattern WRONG = Pattern.compile("문제|모름|모른|알\\s*수\\s*없");
  /** 끝까지 따라가지 못했다는 말. 판단이 괜찮음이어도 문제로 본다. */
  private static final Pattern UNKNOWN = Pattern.compile("알\\s*수\\s*없|모른다|모름|확인하지\\s*못|확인\\s*(?:필요|안\\s*됨)|확인이\\s*필요");

  /** 표의 줄들. 머리줄과 글은 빼고, 모양이 아닌 글이면 빈 목록. */
  static List<Row> rows(String text) {
    List<Row> out = new ArrayList<>();
    for (String l : text.split("\\R")) {
      String s = LEAD.matcher(l.strip()).replaceFirst("").strip();
      if (RULE.matcher(s).matches()) continue;
      if (s.startsWith("|")) s = s.substring(1);
      if (s.endsWith("|") && !s.endsWith("||")) s = s.substring(0, s.length() - 1);
      String[] cells = BAR.split(s, -1);
      String when = plain(LEAD.matcher(cells[0].strip()).replaceFirst(""));
      if (cells.length < 2 || EMPTY.matcher(when).matches() || when.equals("경우") || when.equals("번호")) continue;
      String last = plain(cells[cells.length - 1]);
      boolean fine = FINE.matcher(last).find();
      boolean wrong = WRONG.matcher(FINE.matcher(last).replaceAll("")).find();
      boolean judged = fine || wrong;
      // 판단을 적지 않았으면 마지막 칸도 남는 것이다.
      String end = plain(String.join(" | ", List.of(cells).subList(1, judged ? cells.length - 1 : cells.length)));
      if (EMPTY.matcher(end).matches()) end = "";
      out.add(new Row(when, end, wrong || UNKNOWN.matcher(end).find(), !judged || end.isEmpty()));
    }
    return out;
  }

  private static String plain(String cell) { return cell.replaceAll("\\*\\*|`", "").strip(); }

  /** 빈 칸이 있던 줄을 다시 받은 줄로 바꾼다. 다시 받지 못한 줄은 결과를 모르는 것이라 문제로 둔다. */
  static List<Row> filled(List<Row> was, List<Row> more) {
    List<Row> out = new ArrayList<>();
    List<Row> full = new ArrayList<>(more);
    full.removeIf(Row::blank);
    for (Row r : was) {
      if (!r.blank()) out.add(r);
      else if (full.stream().noneMatch(f -> covers(f.when(), r.when()))) out.add(new Row(r.when(), r.end(), true, false));
    }
    out.addAll(full);
    return out;
  }

  /** 정리의 줄 끝에 붙이게 한 표시: [경우 2], [경우 1, 3], [경우 1~3]. */
  private static final Pattern MARK = Pattern.compile("[ \\t]*[\\[(（【]\\s*경우\\s*(\\d{1,3}(?:\\s*(?:번|[,·/&~\\-–]|경우|와|과|및)\\s*(?:경우\\s*)?\\d{0,3})*)\\s*[])）】]");
  private static final Pattern NUMBERS = Pattern.compile("(\\d{1,3})(?:\\s*번?\\s*[~\\-–]\\s*(\\d{1,3}))?");

  /** 표시를 뺀 정리. */
  static String bare(String md) { return MARK.matcher(md).replaceAll(""); }

  /** bad 가운데 정리 md 에 옮기지 않은 것. 표시가 하나라도 있으면 표시로, 하나도 없으면 글이 겹치는 줄이 있는지로 본다. */
  static List<Row> missing(List<Row> bad, String md) {
    Set<Integer> told = new HashSet<>();
    for (Matcher m = MARK.matcher(md); m.find(); ) {
      for (Matcher n = NUMBERS.matcher(m.group(1)); n.find(); ) {
        int from = Integer.parseInt(n.group(1));
        int to = n.group(2) == null ? from : Integer.parseInt(n.group(2));
        for (int k = from; k <= to; k++) told.add(k);
      }
    }
    List<Row> out = new ArrayList<>();
    for (int k = 0; k < bad.size(); k++) {
      String when = bad.get(k).when();
      if (told.isEmpty() ? md.lines().noneMatch(l -> covers(l, when)) : !told.contains(k + 1)) out.add(bad.get(k));
    }
    return out;
  }

  /** line 이 when 의 글자 쌍을 반 넘게 담고 있는가. */
  private static boolean covers(String line, String when) {
    Set<String> mine = AiPrompt.grams(when);
    Set<String> both = new HashSet<>(AiPrompt.grams(line));
    both.retainAll(mine);
    return !mine.isEmpty() && both.size() * 2 >= mine.size();
  }

  /** 번호를 붙여 늘어놓은 글. 번호는 all 에서의 차례다. */
  static String listed(List<Row> some, List<Row> all) {
    StringBuilder b = new StringBuilder();
    for (Row r : new LinkedHashSet<>(some)) b.append("[경우 ").append(all.indexOf(r) + 1).append("] ").append(r).append('\n');
    return b.toString().stripTrailing();
  }

  /** 정리에 옮기지 않은 경우를 요청한 사람에게 묻는 글. */
  static List<String> asked(List<Row> rows) {
    List<String> out = new ArrayList<>();
    for (Row r : rows) out.add(r.when() + ": " + (r.end().isEmpty() ? "" : r.end().replaceFirst("[.。]+$", "") + ". ") + "이대로 두어도 되나요?");
    return out;
  }
}
