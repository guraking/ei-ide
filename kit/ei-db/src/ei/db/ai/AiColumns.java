package ei.db.ai;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 보내는 쿼리가 「=」 로 찾는 칼럼을 다른 쿼리는 여러 값으로 보고 찾는지(INSTR · REGEXP), 그 칼럼을 어디서 저장하는지 찾아 AI 에게 알린다. IntelliJ 클래스를 쓰지 않는다. */
public final class AiColumns {
  private AiColumns() {}

  /** 매퍼 XML 하나. */
  public record Mapper(Path path, String relative, String text) {}

  private static final int COLUMNS = 6;
  private static final int PLACES = 2;
  private static final int SNIPPET = 160;
  /** 어느 테이블에나 있어, 이름이 같다고 같은 값은 아닌 칼럼. */
  private static final Pattern PLAIN = Pattern.compile("ID|CODE|NAME|TYPE|STATUS|SEQ|NO|USE_YN|DEL_YN|REMARK|TITLE|CONTENT");
  private static final Pattern EQUAL = Pattern.compile("(?i)(?:\\b\\w+\\.)?\\b([A-Z][A-Z0-9]*_[A-Z0-9_]+)\\s*=\\s*[#$]\\{");
  private static final Pattern SPLIT = Pattern.compile("(?i)\\b(?:INSTR|REGEXP_LIKE|REGEXP_SUBSTR|REGEXP_COUNT)\\s*\\(\\s*(?:'[^']*'\\s*\\|\\|\\s*)?(?:REPLACE\\s*\\(\\s*)?(?:\\w+\\.)?([A-Z][A-Z0-9]*_[A-Z0-9_]+)\\b");
  private static final Pattern NOTES = Pattern.compile("(?s)<!--.*?-->|/\\*.*?\\*/|--[^\\n]*");
  private static final Pattern INSERT = Pattern.compile("(?is)\\bINSERT\\s+INTO\\s+[\\w.$#{}]+\\s*\\(([^()]*)\\)");
  private static final Pattern SET = Pattern.compile("(?i)(?:\\bSET|,)\\s*(?:\\w+\\.)?([A-Z][A-Z0-9]*_[A-Z0-9_]+)\\s*=\\s*(?:NVL\\s*\\(\\s*)?[#$]\\{");

  /** sent 의 쿼리에 걸린 것. 없으면 빈 글. */
  public static String text(List<Mapper> sent, List<Mapper> all) {
    Map<String, String> equal = new LinkedHashMap<>();
    for (Mapper m : sent) each(EQUAL, m, (column, at) -> equal.putIfAbsent(column, at));
    equal.keySet().removeIf(c -> PLAIN.matcher(c).matches());
    if (equal.isEmpty()) return "";
    Map<String, Set<String>> split = new LinkedHashMap<>();
    for (Mapper m : all) each(SPLIT, m, (column, at) -> { if (equal.containsKey(column)) split.computeIfAbsent(column, k -> new LinkedHashSet<>()).add(at); });
    StringBuilder b = new StringBuilder();
    for (Map.Entry<String, Set<String>> e : AiCuts.first(List.copyOf(split.entrySet()), COLUMNS, "다르게 찾는 칼럼")) {
      b.append("- ").append(e.getKey()).append("\n  = 로 찾는 곳: ").append(equal.get(e.getKey())).append('\n');
      for (String at : AiCuts.first(List.copyOf(e.getValue()), PLACES, "칼럼 " + e.getKey() + " 을 찾는 곳")) b.append("  여러 값으로 보고 찾는 곳: ").append(at).append('\n');
      List<String> saved = saved(e.getKey(), all);
      if (!saved.isEmpty()) b.append("  저장하는 곳: ").append(String.join(", ", saved)).append('\n');
    }
    return b.isEmpty() ? "" : "\n[같은 칼럼을 다르게 찾는 쿼리] 한쪽이 여러 값을 이어 저장한 칼럼으로 다루면 「=」 로는 안 나온다. 요청과 상관있을 때만 쓴다. 저장하는 곳의 소스는 「필요:」 로 받을 수 있다.\n" + b;
  }

  private interface Seen { void at(String column, String place); }

  private static void each(Pattern p, Mapper m, Seen seen) {
    // 주석은 자리를 남기고 지운다.
    String code = blank(m.text());
    List<AiMethods.Method> all = null;
    Matcher f = p.matcher(code);
    while (f.find()) {
      if (all == null) all = AiMethods.statements(m.text());
      int from = m.text().lastIndexOf('\n', f.start()) + 1;
      int end = m.text().indexOf('\n', f.end());
      String line = m.text().substring(from, end < 0 ? m.text().length() : end).strip();
      seen.at(f.group(1).toUpperCase(Locale.ROOT), place(m, all, f.start()) + " `" + (line.length() > SNIPPET ? line.substring(0, SNIPPET) + "…" : line) + "`");
    }
  }

  private static String blank(String text) {
    Matcher n = NOTES.matcher(text);
    return n.replaceAll(r -> r.group().replaceAll("[^\\n]", " "));
  }

  private static String place(Mapper m, List<AiMethods.Method> all, int at) {
    String id = "";
    for (AiMethods.Method one : all) if (one.from() <= at && at < one.to()) id = one.name();
    return m.relative() + (id.isEmpty() ? "" : "#" + id) + " " + AiLinks.line(m.text(), at) + "줄";
  }

  private static List<String> saved(String column, List<Mapper> all) {
    Pattern word = Pattern.compile("(?i)\\b" + column + "\\b");
    List<String> out = new ArrayList<>();
    for (Mapper m : all) {
      if (out.size() >= PLACES) break;
      if (!word.matcher(m.text()).find()) continue;
      String code = blank(m.text());
      int at = -1;
      Matcher i = INSERT.matcher(code);
      while (at < 0 && i.find()) if (word.matcher(i.group(1)).find()) at = i.start();
      Matcher s = SET.matcher(code);
      while (at < 0 && s.find()) if (s.group(1).equalsIgnoreCase(column)) at = s.start();
      if (at >= 0) out.add(place(m, AiMethods.statements(m.text()), at));
    }
    return out;
  }
}
