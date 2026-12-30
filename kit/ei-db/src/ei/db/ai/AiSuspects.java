package ei.db.ai;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** DB 에러 번호로, 그 에러를 낼 수 있는 자리를 모든 매퍼에서 뽑는다. SQL 을 다 읽지는 않으므로 정말 나는지는 AI 가 판정한다. IntelliJ 클래스를 쓰지 않는다. */
public final class AiSuspects {
  private AiSuspects() {}

  /** 에러를 낼 수 있는 자리 하나. id: 든 쿼리, from ~ to: 줄, text: 그 자리의 글. */
  public record Suspect(String path, String id, int from, int to, String text) {}

  /** 에러를 내는 글의 {시작, 끝}과, 그 자리가 쓰는 테이블을 찾을 글의 {시작, 끝}. */
  private record Spot(int from, int to, int tablesFrom, int tablesTo) {}

  /** 자리 하나에서 보이는 글과, INSERT · UPDATE 뒤에서 테이블 이름을 찾는 글의 길이(글자). */
  private static final int TEXT = 500;
  private static final int TARGET = 120;

  /** DB 가 준 에러 번호 → 그 에러가 날 수 있는 자리들. */
  private static final Map<String, Function<String, List<Spot>>> ERRORS = Map.of(
    "ORA-01427", AiSuspects::manyRows,
    "ORA-00001", writes("\\b(?:INSERT|MERGE)\\s+INTO\\b"),
    "ORA-01400", writes("\\b(?:INSERT|MERGE)\\s+INTO\\b"),
    "ORA-12899", writes("\\b(?:INSERT|MERGE)\\s+INTO\\b|\\bUPDATE\\b"),
    "ORA-01722", holds("\\bTO_NUMBER\\s*\\("),
    "ORA-01476", holds("[\\w)]\\s*/\\s*[\\w(]"),
    "ORA-30926", writes("\\bMERGE\\s+INTO\\b"),
    "ORA-01489", holds("\\bLISTAGG\\s*\\("));
  private static final Pattern ORA = Pattern.compile("(?i)ORA-?\\s?(\\d{5})|(?<!\\d)(\\d{5})(?=\\s*(?:번\\s*)?(?:에러|오류))");
  private static final Pattern OPEN = Pattern.compile("(?i)\\(\\s*(?=SELECT\\s)");
  /** 이 말 바로 뒤의 조회는 여러 줄이어도 된다. */
  private static final Set<String> MANY = Set.of("IN", "EXISTS", "FROM", "JOIN", "UNION", "ALL", "ANY", "SOME", "AS", "INTO", "USING", "CURSOR", "MULTISET", "MINUS", "INTERSECT", "LATERAL");
  /** 쉼표 뒤의 조회가 어느 절에 있는지 정하는 말. */
  private static final Set<String> CLAUSES = Set.of("FROM", "JOIN", "INTO", "USING", "SELECT", "WHERE", "SET", "AND", "OR", "ON", "HAVING", "BY", "VALUES", "WHEN", "THEN", "ELSE", "CASE");
  /** 언제나 한 줄인 조회: 첫 칼럼이 집계이거나 ROWNUM 으로 자른 것. */
  private static final Pattern ONE_ROW = Pattern.compile("(?is)^SELECT\\s+(?:(?:NVL|NVL2|COALESCE|TO_CHAR|TO_NUMBER|TO_DATE|ROUND|DECODE|TRIM|RTRIM|LTRIM|SUBSTR|REPLACE|CASE\\s+WHEN)\\s*\\(?\\s*)*(?:MAX|MIN|COUNT|SUM|AVG|LISTAGG|WM_CONCAT|XMLAGG|JSON_ARRAYAGG|JSON_OBJECTAGG)\\s*\\(.*|.*\\bROWNUM\\b.*|.*\\bFETCH\\s+(?:FIRST|NEXT)\\s+(?:1\\s+)?ROWS?\\s+ONLY\\b.*|.*\\bFROM\\s+DUAL\\b.*");
  private static final Pattern SQL_NOTES = Pattern.compile("(?s)<!--.*?-->|/\\*.*?\\*/|--[^\n]*");
  private static final Pattern NAME = Pattern.compile("\\b[A-Za-z][A-Za-z0-9]*(?:_[A-Za-z0-9]+)+\\b");
  private static final Pattern TABLE = Pattern.compile("(?i)(?:\\b(?:FROM|JOIN|INTO|UPDATE|USING)|,)\\s+(?:\\w+\\.)?([A-Z]\\w*)\\b");

  /** question 에 적힌 에러가 날 수 있는 문장인가. 에러 번호가 없거나 모르는 번호면 null. */
  static Predicate<String> error(String question) {
    Function<String, List<Spot>> at = rule(question);
    return at == null ? null : sql -> !at.apply(plain(sql)).isEmpty();
  }

  private static Function<String, List<Spot>> rule(String question) {
    Matcher m = ORA.matcher(question);
    return m.find() ? ERRORS.get("ORA-" + (m.group(1) == null ? m.group(2) : m.group(1))) : null;
  }

  /**
   * question 의 에러를 낼 수 있는 자리 가운데, cause 에 적힌 테이블을 쓰는 것 모두. 적힌 테이블이 없으면 cause 에 적힌 쿼리가 쓰는 테이블로 찾는다.
   * under 가 있으면 그 폴더 안에서만.
   */
  public static List<Suspect> of(AiSource source, String question, String cause, List<Path> under) {
    Function<String, List<Spot>> rule = rule(question);
    if (rule == null) return List.of();
    Map<Suspect, Set<String>> all = new LinkedHashMap<>();
    for (Path p : source.with("mapper", List.of("xml"), Integer.MAX_VALUE)) {
      if (!under.isEmpty() && under.stream().noneMatch(p::startsWith)) continue;
      String text;
      try {
        text = AiSource.read(p);
      }
      catch (IOException e) {
        AiCuts.note("건너뜀", "읽지 못해 같은 에러를 찾지 않은 파일: " + p);
        continue;
      }
      String plain = plain(text);
      for (AiMethods.Method m : AiMethods.all(text)) {
        for (Spot s : rule.apply(plain.substring(m.from(), m.to()))) {
          Set<String> tables = new LinkedHashSet<>();
          for (Matcher t = TABLE.matcher(plain.substring(m.from() + s.tablesFrom(), m.from() + s.tablesTo())); t.find(); ) tables.add(t.group(1).toUpperCase(Locale.ROOT));
          int from = m.from() + s.from();
          int to = m.from() + s.to();
          int line = text.lastIndexOf('\n', from) + 1;
          String shown = text.substring(line, to).strip().replaceAll("[ \\t]*\\R\\s*", "\n");
          if (shown.length() > TEXT) AiCuts.note("같은 에러 자리의 글 " + TEXT + "자", p.getFileName() + "#" + m.name() + " 의 뒤 " + (shown.length() - TEXT) + "자를 적지 않음");
          all.put(new Suspect(source.relative(p), m.name(), AiLinks.line(text, from), AiLinks.line(text, to), shown.length() > TEXT ? shown.substring(0, TEXT) + " …" : shown), tables);
        }
      }
    }
    Set<String> named = new LinkedHashSet<>();
    for (Matcher m = NAME.matcher(cause); m.find(); ) named.add(m.group().toUpperCase(Locale.ROOT));
    List<Suspect> out = using(all, named);
    if (out.isEmpty()) {
      Set<String> from = new LinkedHashSet<>();
      all.forEach((s, tables) -> {
        if (mentions(cause, s)) from.addAll(tables);
      });
      out = using(all, from);
      named = from;
    }
    AiCuts.note("같은 에러가 날 수 있는 자리", "매퍼 전체 " + all.size() + "곳 가운데 원인에 적힌 테이블(" + String.join(", ", named) + ")을 쓰는 " + out.size() + "곳만 AI 에게 판정하게 함");
    return out;
  }

  private static List<Suspect> using(Map<Suspect, Set<String>> all, Set<String> tables) {
    List<Suspect> out = new ArrayList<>();
    for (Map.Entry<Suspect, Set<String>> e : all.entrySet()) if (e.getValue().stream().anyMatch(tables::contains)) out.add(e.getKey());
    return out;
  }

  /** text 에 이 쿼리의 이름이 적혀 있는가. */
  static boolean mentions(String text, Suspect s) { return Pattern.compile("(?<![\\w$])" + Pattern.quote(s.id()) + "(?![\\w$])").matcher(text).find(); }

  /** 주석을 같은 길이의 빈칸으로. 자리는 그대로다. */
  private static String plain(String sql) {
    return SQL_NOTES.matcher(sql).replaceAll(m -> m.group().replaceAll("[^\\n]", " "));
  }

  /** 쓰는 문장: 테이블은 그 바로 뒤에 온다. */
  private static Function<String, List<Spot>> writes(String regex) {
    Pattern p = Pattern.compile("(?i)" + regex);
    return sql -> {
      List<Spot> out = new ArrayList<>();
      for (Matcher m = p.matcher(sql); m.find(); ) out.add(new Spot(m.start(), Math.min(sql.length(), m.start() + TEXT), m.start(), Math.min(sql.length(), m.end() + TARGET)));
      return out;
    };
  }

  /** 식 하나가 든 줄: 테이블은 문장 전체에서 찾는다. */
  private static Function<String, List<Spot>> holds(String regex) {
    Pattern p = Pattern.compile("(?i)" + regex);
    return sql -> {
      List<Spot> out = new ArrayList<>();
      int past = 0;
      for (Matcher m = p.matcher(sql); m.find(); ) {
        if (m.start() < past) continue;
        int end = sql.indexOf('\n', m.start());
        past = end < 0 ? sql.length() : end;
        out.add(new Spot(m.start(), past, 0, sql.length()));
      }
      return out;
    };
  }

  /** 값 하나를 쓰는 자리에 여러 줄이 나올 수 있는 조회들. */
  private static List<Spot> manyRows(String sql) {
    List<Spot> out = new ArrayList<>();
    for (Matcher m = OPEN.matcher(sql); m.find(); ) {
      if (!single(sql, m.start())) continue;
      int end = close(sql, m.start());
      String inner = sql.substring(m.end(), Math.max(m.end(), end - 1));
      if (!ONE_ROW.matcher(inner).matches() || grouped(inner)) out.add(new Spot(m.start(), end, m.end(), end));
    }
    return out;
  }

  /** at 의 「(」 와 짝인 「)」 다음 자리. 짝이 없으면 끝. */
  private static int close(String sql, int at) {
    int depth = 0;
    for (int k = at; k < sql.length(); k++) {
      if (sql.charAt(k) == '(') depth++;
      if (sql.charAt(k) == ')' && --depth == 0) return k + 1;
    }
    return sql.length();
  }

  /** 묶어서 집계하면 묶음마다 한 줄이다. */
  private static boolean grouped(String select) {
    int depth = 0;
    for (int k = 0; k < select.length(); k++) {
      if (select.charAt(k) == '(') depth++;
      if (select.charAt(k) == ')') depth--;
      if (depth == 0 && select.regionMatches(true, k, "GROUP BY", 0, 8) && !select.toUpperCase(Locale.ROOT).contains("ROWNUM")) return true;
    }
    return false;
  }

  /** open 의 「(」 로 여는 조회가 값 하나를 쓰는 자리인가. FROM 절의 조회나 IN 뒤의 조회는 아니다. */
  private static boolean single(String sql, int open) {
    int depth = 0;
    boolean first = true;
    for (int k = open - 1; k >= 0; k--) {
      char c = sql.charAt(k);
      if (c == ')') depth++;
      else if (c == '(') {
        if (depth > 0) {
          depth--;
          continue;
        }
        String before = word(sql, k);
        if (MANY.contains(before)) return false;
        // 함수의 인자는 값이고, 그냥 묶은 괄호면 그 바깥을 본다.
        if (!before.isEmpty() && !CLAUSES.contains(before)) return true;
      }
      else if (depth == 0 && Character.isLetter(c)) {
        String word = word(sql, k + 1);
        if (first && MANY.contains(word)) return false;
        if (CLAUSES.contains(word)) return !Arrays.asList("FROM", "JOIN", "INTO", "USING").contains(word);
        k -= word.length() - 1;
      }
      if (!Character.isWhitespace(c) && c != '(') first = false;
    }
    // 앞에 아무 절도 없으면(WITH · 조각 쿼리) 값을 쓰는 자리로 본다. 놓치는 것보다 한 번 더 따지는 편이 낫다.
    return !first;
  }

  /** end 바로 앞(빈칸은 건너뛴다)의 낱말. 대문자로. */
  private static String word(String sql, int end) {
    int to = end;
    while (to > 0 && Character.isWhitespace(sql.charAt(to - 1))) to--;
    int from = to;
    while (from > 0 && (Character.isLetterOrDigit(sql.charAt(from - 1)) || sql.charAt(from - 1) == '_')) from--;
    return sql.substring(from, to).toUpperCase(Locale.ROOT);
  }
}
