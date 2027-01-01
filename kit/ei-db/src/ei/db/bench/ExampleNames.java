package ei.db.bench;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 예제 SQL 의 테이블 · 칼럼 이름을 찾고 내 이름으로 바꾼다. 칼럼은 「별칭.칼럼」 의 별칭으로 어느 테이블 것인지 안다. 문자열 · 주석 · 바인드 변수는 두고 단어 단위로 바꾼다. */
public final class ExampleNames {
  private ExampleNames() {}

  /** 예제 테이블 하나: 이름, 그 테이블을 가리키는 별칭(대문자), 쓰인 칼럼(나온 차례). */
  public record Table(String name, Set<String> aliases, Set<String> columns) {}

  private static final Pattern QUALIFIED = Pattern.compile("(?<![\\w$#.:{])([A-Za-z_][\\w$#]*)\\.([A-Za-z_][\\w$#]*)(?![\\w$#])(?!\\s*\\((?!\\+\\)))");
  private static final Pattern PLAIN = Pattern.compile("(?<![\\w$#.:{])([A-Za-z_][\\w$#]*)(?![\\w$#.])");

  public static List<Table> find(String sql) {
    Map<String, Table> out = new LinkedHashMap<>();
    String masked = SqlParts.mask(sql);
    for (SqlParts.TableRef r : SqlParts.tables(sql)) {
      if (r.name().equalsIgnoreCase("DUAL") || Pattern.compile("(?i)(?<![\\w$#])" + Pattern.quote(r.name()) + "\\s*(\\([^()]*\\)\\s*)?AS\\s*(NOT\\s+)?(MATERIALIZED\\s*)?\\(").matcher(masked).find()) continue;
      Table t = out.computeIfAbsent(r.name().toUpperCase(Locale.ROOT), k -> new Table(k, new LinkedHashSet<>(), new LinkedHashSet<>()));
      t.aliases().add((r.alias() == null || r.alias().isEmpty() ? r.name() : r.alias()).toUpperCase(Locale.ROOT));
    }
    Matcher m = QUALIFIED.matcher(masked);
    while (m.find()) {
      for (Table t : out.values()) {
        if (t.aliases().contains(m.group(1).toUpperCase(Locale.ROOT))) t.columns().add(m.group(2).toUpperCase(Locale.ROOT));
      }
    }
    return new ArrayList<>(out.values());
  }

  /** mine: 「예제테이블」 → 내 테이블, 「예제테이블.칼럼」 → 내 칼럼(모두 대문자). 없는 이름은 그대로 둔다. */
  public static String apply(String sql, List<Table> tables, Map<String, String> mine) {
    String masked = SqlParts.mask(sql);
    Map<String, Set<String>> plain = new LinkedHashMap<>();
    for (Table t : tables) {
      add(plain, t.name(), mine.get(t.name()));
      for (String c : t.columns()) add(plain, c, mine.get(t.name() + "." + c));
    }
    StringBuilder sb = new StringBuilder();
    int at = 0;
    Matcher q = QUALIFIED.matcher(masked);
    Matcher p = PLAIN.matcher(masked);
    while (at < sql.length()) {
      boolean hasQ = q.find(at);
      boolean hasP = p.find(at);
      if (!hasQ && !hasP) break;
      Matcher m = hasQ && (!hasP || q.start() <= p.start()) ? q : p;
      int group = m == q ? 2 : 1;
      String word = m.group(group).toUpperCase(Locale.ROOT);
      String to = null;
      if (m == q) {
        for (Table t : tables) if (t.aliases().contains(m.group(1).toUpperCase(Locale.ROOT))) to = mine.get(t.name() + "." + word);
      }
      // 서브쿼리를 거쳐 나온 이름은 어느 테이블 것인지 하나로 정해질 때만 따라 바꾼다.
      if (to == null && plain.containsKey(word) && plain.get(word).size() == 1) to = plain.get(word).iterator().next();
      sb.append(sql, at, m.start(group)).append(to == null ? sql.substring(m.start(group), m.end(group)) : to);
      at = m.end(group);
    }
    return sb.append(sql.substring(at)).toString();
  }

  private static void add(Map<String, Set<String>> map, String name, String to) {
    if (to != null && !to.isBlank()) map.computeIfAbsent(name, k -> new LinkedHashSet<>()).add(to);
  }
}
