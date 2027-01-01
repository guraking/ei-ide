package ei.db.bench;

import ei.db.ai.AiPrompt;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 예제 SQL 의 테이블 · 칼럼 이름을 찾고 내 이름으로 바꾼다. 칼럼은 「별칭.칼럼」 의 별칭으로, 별칭이 없으면 테이블이 하나일 때와 INSERT 의 칼럼 목록에서만 어느 테이블 것인지 안다. 문자열 · 주석 · 바인드 변수는 두고 단어 단위로 바꾼다. */
public final class ExampleNames {
  private ExampleNames() {}

  /** 예제 테이블 하나: 이름, 그 테이블을 가리키는 별칭(대문자), 쓰인 칼럼(나온 차례). */
  public record Table(String name, Set<String> aliases, Set<String> columns) {}

  private static final Pattern QUALIFIED = Pattern.compile("(?<![\\w$#.:{])([A-Za-z_][\\w$#]*)\\.([A-Za-z_][\\w$#]*)(?![\\w$#])(?!\\s*\\((?!\\+\\)))");
  private static final Pattern PLAIN = Pattern.compile("(?<![\\w$#.:{\"])([A-Za-z_][\\w$#]*)(?![\\w$#.])");

  private static final Pattern INTO_COLUMNS = Pattern.compile("(?i)(?<![\\w$#])INTO\\s+([\\w$#.\"]+)\\s*(?:[A-Za-z_]\\w*\\s*)?\\(([^()]*)\\)");
  /** 이 SQL 이 지어 붙인 이름: AS 이름, 이름 AS (, ) 이름. */
  private static final Pattern DEFINED = Pattern.compile("(?i)(?<![\\w$#])(?:AS\\s+([A-Za-z_][\\w$#]*)|([A-Za-z_][\\w$#]*)\\s+AS\\s*\\(|\\)\\s*(?!AS\\b)([A-Za-z_][\\w$#]*))");
  /** PL/SQL 블록 · DDL · 실행 계획 문장은 칼럼이 아닌 이름이 섞여 별칭 없는 칼럼을 찾지 않는다. */
  private static final Pattern NOT_QUERY = Pattern.compile("(?is)^\\s*(DECLARE|BEGIN|CREATE|ALTER|DROP|DO|EXPLAIN|ANALYZE|TRUNCATE)\\b.*");
  /** AiPrompt 의 SQL 낱말에 없는 것. */
  private static final Set<String> MORE_WORDS = Set.of("EPOCH", "ILIKE", "ISODOW", "DOW", "WEEK", "QUARTER", "LOCKED", "SKIP", "NOWAIT", "WAIT", "TIES", "SEARCH", "CYCLE", "DEPTH", "BREADTH",
      "MONTHS", "DAYS", "ARRAY", "GROUPING", "SETS", "CUBE", "ROLLUP", "CONNECT_BY_ROOT", "CONNECT_BY_ISLEAF", "CONNECT_BY_ISCYCLE", "LOCALTIMESTAMP", "CURRENT_USER", "USER", "KEEP", "DENSE_RANK",
      "ORDINALITY", "TABLESAMPLE", "OVERFLOW", "TRUNCATE", "TO", "JSON", "OF", "LOG", "ERRORS", "REJECT", "ROWID", "REPLACE", "UNIQUE", "TEMPORARY", "IF");

  public static List<Table> find(String sql) {
    Map<String, Table> out = new LinkedHashMap<>();
    String masked = SqlParts.mask(sql);
    for (SqlParts.TableRef r : SqlParts.tables(sql)) {
      String name = SqlParts.simpleName(r.name()).toUpperCase(Locale.ROOT);
      if (name.equals("DUAL") || Pattern.compile("(?i)(?<![\\w$#])" + Pattern.quote(name) + "\\s*(\\([^()]*\\)\\s*)?AS\\s*(NOT\\s+)?(MATERIALIZED\\s*)?\\(").matcher(masked).find()) continue;
      Table t = out.computeIfAbsent(name, k -> new Table(k, new LinkedHashSet<>(), new LinkedHashSet<>()));
      t.aliases().add((r.alias() == null || r.alias().isEmpty() ? name : r.alias()).toUpperCase(Locale.ROOT));
    }
    Matcher m = QUALIFIED.matcher(masked);
    while (m.find()) {
      for (Table t : out.values()) {
        if (t.aliases().contains(m.group(1).toUpperCase(Locale.ROOT))) t.columns().add(m.group(2).toUpperCase(Locale.ROOT));
      }
    }
    m = INTO_COLUMNS.matcher(masked);
    while (m.find()) {
      Table t = out.get(SqlParts.simpleName(m.group(1)).toUpperCase(Locale.ROOT));
      for (String c : m.group(2).split(",")) if (t != null && PLAIN.matcher(c.strip()).matches()) t.columns().add(c.strip().toUpperCase(Locale.ROOT));
    }
    if (out.size() == 1 && !NOT_QUERY.matcher(masked).matches()) {
      Table t = out.values().iterator().next();
      Set<String> not = new HashSet<>(t.aliases());
      not.add(t.name());
      m = DEFINED.matcher(masked);
      while (m.find()) for (int i = 1; i <= m.groupCount(); i++) if (m.group(i) != null) not.add(m.group(i).toUpperCase(Locale.ROOT));
      for (String c : AiPrompt.names(sql.toUpperCase(Locale.ROOT))) {
        if (!not.contains(c) && !MORE_WORDS.contains(c) && Pattern.compile("(?i)(?<![\\w$#.:{])" + Pattern.quote(c) + "(?![\\w$#.])").matcher(masked).find()) t.columns().add(c);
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
      // 별칭 없이 「테이블.칼럼」 으로 쓴 머리도 테이블 이름이다.
      String head = m == q ? mine.get(m.group(1).toUpperCase(Locale.ROOT)) : null;
      if (head != null && !head.isBlank() && headIsTable(tables, m.group(1))) sb.append(sql, at, m.start(1)).append(head).append(sql, m.end(1), m.start(group));
      else sb.append(sql, at, m.start(group));
      sb.append(to == null ? sql.substring(m.start(group), m.end(group)) : to);
      at = m.end(group);
    }
    return sb.append(sql.substring(at)).toString();
  }

  private static boolean headIsTable(List<Table> tables, String head) {
    String h = head.toUpperCase(Locale.ROOT);
    for (Table t : tables) if (t.name().equals(h)) return t.aliases().contains(h);
    return false;
  }

  private static void add(Map<String, Set<String>> map, String name, String to) {
    if (to != null && !to.isBlank()) map.computeIfAbsent(name, k -> new LinkedHashSet<>()).add(to);
  }
}
