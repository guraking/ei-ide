package ei.db.bench;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 구문 분석 대신 쓰는 얕은 SQL 나누기. IntelliJ 에 기대지 않는다(자체 점검에서 바로 부른다).
 * 문자열 · 주석을 같은 길이의 공백으로 가린 글(mask)에서 키워드를 찾으므로, 찾은 위치는 원문에 그대로 맞는다.
 * 괄호 깊이 0 의 키워드만 절의 시작으로 본다(서브쿼리 · 함수 안은 한 덩어리).
 */
public final class SqlParts {
  private SqlParts() {}

  /** 절 하나. key 는 공백 하나로 줄인 대문자 키워드(「GROUP BY」), body 는 키워드 뒤부터 다음 절 앞까지의 원문(앞뒤 공백 뺌). */
  public record Part(String key, int start, int bodyStart, int end, String body) {}

  /** FROM 의 표 하나. join 은 첫 표 · 쉼표로 나열한 표면 null, 아니면 INNER · LEFT · RIGHT · FULL · CROSS. on 은 ON 뒤 조건(없으면 null). */
  private static final String LATERAL = "LATERAL";
  /** PostgreSQL 표 함수 뒤 WITH ORDINALITY(순번 칸 덧붙임). 별칭 앞에서 떼어 낸다. */
  private static final Pattern ORDINALITY = Pattern.compile("^WITH\\s+ORDINALITY\\b\\s*", Pattern.CASE_INSENSITIVE);

  public record Source(String name, String alias, String join, String on, boolean subquery, String text) {
    /** 조건에서 이 표를 부르는 이름(별칭, 없으면 표 이름). */
    public String ref() { return alias != null ? alias : simpleName(name); }
  }

  /**
   * 이름 하나: 맨 이름 · "따옴표 이름" · `백틱 이름`(MySQL). 정규식 조각이다(묶음 없음).
   * 가린 글(mask)에서는 따옴표 안이 이름 글자뿐이라 이 꼴로 잡힌다.
   */
  public static final String NAME = "(?:[A-Za-z_][\\w$#]*|\"[^\"]+\"|`[^`]+`)";
  /**
   * 키워드 앞에 오면 키워드가 아닌 글자. " · ` 는 따옴표 이름의 첫 낱말("FROM" · `order`)을 키워드로 보지 않게 한다.
   * 따옴표 안의 공백은 mask 가 QUOTED_FILL 로 바꾸므로 둘째 낱말부터는 이름 글자 뒤라 걸리지 않는다.
   */
  private static final String NOT_BEFORE_KEYWORD = "(?<![\\w$#.\"`])";

  private static final Pattern KEYWORD = Pattern.compile(
      NOT_BEFORE_KEYWORD + "(GROUP\\s+BY|ORDER\\s+(?:SIBLINGS\\s+)?BY|CONNECT\\s+BY|START\\s+WITH|UNION\\s+ALL|UNION|MINUS|EXCEPT|INTERSECT"
      + "|FETCH|LIMIT|OFFSET|FOR\\s+UPDATE|WITH|SELECT|FROM|WHERE|HAVING|UPDATE|DELETE|INSERT|MERGE|SET|VALUES|INTO|USING)(?![\\w$#])");
  /** 문장 맨 앞에서만 절로 보는 키워드(START WITH · FOR UPDATE · DO UPDATE 와 가르려고). */
  private static final Set<String> LEADING = Set.of("WITH", "UPDATE", "DELETE", "INSERT", "MERGE");
  public static final Set<String> SET_OPERATORS = Set.of("UNION", "UNION ALL", "MINUS", "EXCEPT", "INTERSECT");
  private static final Pattern BLANKS = Pattern.compile("\\s+");
  private static final Pattern JOIN = Pattern.compile(
      NOT_BEFORE_KEYWORD + "(?:NATURAL\\s+)?(INNER\\s+|CROSS\\s+|(?:LEFT|RIGHT|FULL)(?:\\s+OUTER)?\\s+)?JOIN(?![\\w$#])");
  private static final Pattern ON = Pattern.compile(NOT_BEFORE_KEYWORD + "ON(?![\\w$#])");
  private static final Pattern AND = Pattern.compile(NOT_BEFORE_KEYWORD + "(AND|BETWEEN)(?![\\w$#])");
  private static final Pattern NESTED_SELECT = Pattern.compile("\\(\\s*(SELECT|WITH)\\b");
  private static final Pattern FUNCTION_CALL = Pattern.compile("(?:([A-Za-z_]+)\\s+)?(?<![\\w$#.\"])([A-Za-z_][\\w$#]*(?:\\s*\\.\\s*[A-Za-z_][\\w$#]*)*)\\s*\\(");
  private static final Set<String> NOT_FUNCTION = Set.of("IN", "EXISTS", "VALUES", "AS", "ON", "USING", "OVER", "AND", "OR", "NOT", "WHEN", "THEN",
      "ELSE", "FROM", "JOIN", "SELECT", "WHERE", "INTO", "TABLE", "ANY", "ALL", "SOME", "LATERAL", "FILTER", "WITHIN", "KEEP", "BY", "IS", "LIKE",
      "BETWEEN", "UNION", "MINUS", "EXCEPT", "INTERSECT", "RETURN", "RETURNING", "CASE", "END", "SET", "PIVOT", "UNPIVOT", "FOR", "WITH", "PRIOR");
  private static final Set<String> TABLE_BEFORE = Set.of("INTO", "TABLE", "VIEW", "INDEX", "REFERENCES", "ON");
  private static final Pattern COLUMN_REF = Pattern.compile("(?<![\\w$#.\"])[A-Za-z_][\\w$#]*\\s*\\.\\s*([A-Za-z_][\\w$#]*)(?![\\w$#])(?!\\s*\\()");
  private static final Pattern REF = Pattern.compile("(?<![\\w$#.\"`])(" + NAME + ")\\s*\\.\\s*(?=[A-Za-z_\"`*])");
  private static final Set<String> NOT_ALIAS = Set.of("ON", "WHERE", "USING", "LEFT", "RIGHT", "INNER", "OUTER", "FULL", "CROSS",
      "JOIN", "NATURAL", "GROUP", "ORDER", "CONNECT", "START", "UNION", "MINUS", "EXCEPT", "INTERSECT", "FETCH", "LIMIT", "OFFSET", "FOR",
      "SET", "PARTITION", "SAMPLE", "WITH", "HAVING", "WINDOW", "LATERAL", "PIVOT", "UNPIVOT");

  /** Oracle q'[ ]' 글의 여는 구분자와 짝인 닫는 구분자. 그 밖의 구분자는 자신이 닫는다. */
  private static final String Q_OPEN = "([{<";
  private static final String Q_CLOSE = ")]}>";
  /** 따옴표 이름 안에서 괄호 · 따옴표 · 주석 표시 · 공백 대신 놓는 글자(이름 글자로 보여 절 · 괄호 깊이를 바꾸지 않는다). */
  private static final char QUOTED_FILL = '_';
  private static final String QUOTED_SPECIAL = "()'-/*;,\"` \t\r";

  /**
   * 문자열('' 이스케이프 · Oracle q'[ ]') · 줄 주석 · 블록 주석을 공백으로 가린다. 따옴표 문자와 줄바꿈은 남겨 위치 · 줄이 같다.
   * 따옴표 이름("A(B") · MySQL 백틱 이름(`a(b`)은 이름 글자를 그대로 두되 안의 괄호 · 따옴표 · 주석 표시 · ; · , · 공백을 QUOTED_FILL 로 바꾼다.
   * 이름 안에 겹쳐 쓴 따옴표("A""B" · `a``b`)는 이름의 일부다. 줄바꿈은 남긴다.
   */
  public static String mask(String sql) {
    char[] out = sql.toCharArray();
    int n = out.length;
    int i = 0;
    while (i < n) {
      char ch = sql.charAt(i);
      char next = i + 1 < n ? sql.charAt(i + 1) : 0;
      if ((ch == 'q' || ch == 'Q') && next == '\'' && i + 2 < n && (i == 0 || !isWordChar(sql.charAt(i - 1)))) {
        int k = Q_OPEN.indexOf(sql.charAt(i + 2));
        char close = k >= 0 ? Q_CLOSE.charAt(k) : sql.charAt(i + 2);
        int end = sql.indexOf(close + "'", i + 3);
        int stop = end < 0 ? n : end + 1;
        for (i += 2; i < stop; i++) if (out[i] != '\n') out[i] = ' ';
        i++;
      } else if (ch == '"' || ch == '`') {
        i++;
        while (i < n) {
          if (sql.charAt(i) == ch) {
            if (i + 1 < n && sql.charAt(i + 1) == ch) { out[i] = QUOTED_FILL; out[i + 1] = QUOTED_FILL; i += 2; continue; }
            break;
          }
          if (QUOTED_SPECIAL.indexOf(out[i]) >= 0) out[i] = QUOTED_FILL;
          i++;
        }
        i++;
      } else if (ch == '-' && next == '-') {
        while (i < n && sql.charAt(i) != '\n') out[i++] = ' ';
      } else if (ch == '/' && next == '*') {
        int k = sql.indexOf("*/", i + 2);
        int stop = k < 0 ? n : k + 2;
        for (; i < stop; i++) if (out[i] != '\n') out[i] = ' ';
      } else if (ch == '\'') {
        i++;
        while (i < n) {
          if (sql.charAt(i) == '\'') {
            if (i + 1 < n && sql.charAt(i + 1) == '\'') { out[i] = ' '; out[i + 1] = ' '; i += 2; continue; }
            break;
          }
          if (out[i] != '\n') out[i] = ' ';
          i++;
        }
        i++;
      } else {
        i++;
      }
    }
    return new String(out);
  }

  /**
   * 「별칭.칼럼」 자리(별칭부터 칼럼 끝까지) [시작, 끝) 목록. 문자열 · 주석 안과 함수 부르기(PKG.FUNC( )는 뺀다.
   * shortcut: 「스키마.표」 도 칼럼 자리로 잡는다. 표 이름 색을 따로 줄 때 FROM 절을 가려 뺀다.
   */
  public static List<int[]> columnSpans(String sql) {
    List<int[]> out = new ArrayList<>();
    Matcher m = COLUMN_REF.matcher(mask(sql));
    while (m.find()) out.add(new int[]{m.start(), m.end(1)});
    return out;
  }

  /**
   * 함수 부르기 이름(PKG.FUNC 처럼 점으로 이은 이름 전체) 자리 [시작, 끝) 목록. 문자열 · 주석 안은 뺀다.
   * IN · EXISTS · VALUES 같은 SQL 낱말과 INTO · TABLE 뒤의 표 이름(칼럼 목록 괄호)은 함수가 아니다.
   */
  public static List<int[]> functionSpans(String sql) {
    List<int[]> out = new ArrayList<>();
    Matcher m = FUNCTION_CALL.matcher(mask(sql));
    while (m.find()) {
      String name = m.group(2).toUpperCase(Locale.ROOT);
      String before = m.group(1) == null ? "" : m.group(1).toUpperCase(Locale.ROOT);
      if (NOT_FUNCTION.contains(name) || TABLE_BEFORE.contains(before)) continue;
      out.add(new int[]{m.start(2), m.end(2)});
    }
    return out;
  }

  /** 글자마다 괄호 깊이(여는 괄호 자신은 바깥 깊이). masked 를 받는다. */
  public static int[] depth(String masked) {
    int[] d = new int[masked.length()];
    int depth = 0;
    for (int i = 0; i < masked.length(); i++) {
      char ch = masked.charAt(i);
      if (ch == ')' && depth > 0) depth--;
      d[i] = depth;
      if (ch == '(') depth++;
    }
    return d;
  }

  /** 깊이 0 의 절들(앞에서부터). 맨 앞 키워드 앞의 글은 버린다. 끝의 ; 는 마지막 절에서 뺀다. */
  public static List<Part> split(String sql) {
    String masked = mask(sql);
    String upper = masked.toUpperCase(Locale.ROOT);
    int[] depth = depth(masked);
    int first = firstToken(masked);
    List<int[]> marks = new ArrayList<>();
    List<String> keys = new ArrayList<>();
    Matcher m = KEYWORD.matcher(upper);
    while (m.find()) {
      if (depth[m.start()] != 0) continue;
      String key = BLANKS.matcher(m.group(1)).replaceAll(" ");
      if (LEADING.contains(key) && m.start() != first) continue;
      String prev = keys.isEmpty() ? "" : keys.get(keys.size() - 1);
      if (key.equals("INTO") && !(prev.equals("INSERT") || prev.equals("MERGE"))) continue;
      if (key.equals("USING") && !prev.equals("INTO")) continue;
      if (key.equals("SET") && !prev.equals("UPDATE")) continue;
      if (key.equals("VALUES") && !(prev.equals("INTO") || prev.equals("INSERT"))) continue;
      marks.add(new int[]{m.start(), m.end()});
      keys.add(key);
    }
    int end = sql.length();
    while (end > 0 && (Character.isWhitespace(masked.charAt(end - 1)) || masked.charAt(end - 1) == ';')) end--;
    List<Part> out = new ArrayList<>();
    for (int i = 0; i < marks.size(); i++) {
      int stop = i + 1 < marks.size() ? marks.get(i + 1)[0] : Math.max(end, marks.get(i)[1]);
      int bodyStart = marks.get(i)[1];
      out.add(new Part(keys.get(i), marks.get(i)[0], bodyStart, stop, sql.substring(bodyStart, Math.max(bodyStart, stop)).strip()));
    }
    return out;
  }

  /** 첫 SELECT 묶음(UNION 등 집합 연산 앞까지). WITH 절은 앞에 그대로 둔다. */
  public static List<Part> mainBlock(List<Part> parts) {
    List<Part> out = new ArrayList<>();
    for (Part p : parts) {
      if (SET_OPERATORS.contains(p.key())) break;
      out.add(p);
    }
    return out;
  }

  /** key 인 첫 절. 없으면 null. */
  public static Part find(List<Part> parts, String key) {
    for (Part p : parts) if (p.key().equals(key)) return p;
    return null;
  }

  /** 깊이 0 의 쉼표로 나눈 조각(앞뒤 공백 뺌, 빈 조각 뺌). */
  public static List<String> splitCommas(String text) {
    String masked = mask(text);
    int[] depth = depth(masked);
    List<String> out = new ArrayList<>();
    int from = 0;
    for (int i = 0; i <= text.length(); i++) {
      if (i == text.length() || (masked.charAt(i) == ',' && depth[i] == 0)) {
        String piece = text.substring(from, i).strip();
        if (!piece.isEmpty()) out.add(piece);
        from = i + 1;
      }
    }
    return out;
  }

  /** 깊이 0 의 AND 로 나눈 조건들. BETWEEN a AND b 의 AND 는 나누지 않는다. 바깥을 감싼 괄호 하나는 그대로 둔다. */
  public static List<String> splitAnd(String text) {
    String masked = mask(text);
    String upper = masked.toUpperCase(Locale.ROOT);
    int[] depth = depth(masked);
    List<String> out = new ArrayList<>();
    int from = 0;
    boolean between = false;
    Matcher m = AND.matcher(upper);
    while (m.find()) {
      if (depth[m.start()] != 0) continue;
      if (m.group(1).equals("BETWEEN")) { between = true; continue; }
      if (between) { between = false; continue; }
      String piece = text.substring(from, m.start()).strip();
      if (!piece.isEmpty()) out.add(piece);
      from = m.end();
    }
    String last = text.substring(from).strip();
    if (!last.isEmpty()) out.add(last);
    return out;
  }

  /** FROM 절 본문을 표들로 나눈다(쉼표 · JOIN). 구분자는 깊이 0 의 것만 본다. */
  public static List<Source> sources(String from) {
    String masked = mask(from);
    String upper = masked.toUpperCase(Locale.ROOT);
    int[] depth = depth(masked);
    // 구분자마다 [시작, 끝]과 그 뒤 표의 조인 종류(쉼표면 null). 위치 순서로 모은다.
    java.util.TreeMap<Integer, Object[]> seps = new java.util.TreeMap<>();
    for (int i = 0; i < masked.length(); i++) {
      if (masked.charAt(i) == ',' && depth[i] == 0) seps.put(i, new Object[]{i + 1, null});
    }
    Matcher j = JOIN.matcher(upper);
    while (j.find()) {
      if (depth[j.start()] != 0) continue;
      String kind = j.group(1) == null ? "INNER" : BLANKS.matcher(j.group(1).strip()).replaceAll(" ").replace(" OUTER", "");
      seps.put(j.start(), new Object[]{j.end(), kind});
    }
    List<Source> out = new ArrayList<>();
    int start = 0;
    String join = null;
    for (java.util.Map.Entry<Integer, Object[]> e : seps.entrySet()) {
      add(out, from.substring(start, e.getKey()), join);
      start = (Integer) e.getValue()[0];
      join = (String) e.getValue()[1];
    }
    add(out, from.substring(start), join);
    return out;
  }

  private static void add(List<Source> out, String piece, String join) {
    if (!piece.isBlank()) out.add(source(piece.strip(), join));
  }

  private static Source source(String piece, String join) {
    String masked = mask(piece);
    int[] depth = depth(masked);
    String upper = masked.toUpperCase(Locale.ROOT);
    String item = piece;
    String on = null;
    Matcher m = ON.matcher(upper);
    while (m.find()) {
      if (depth[m.start()] == 0) {
        item = piece.substring(0, m.start()).strip();
        on = piece.substring(m.end()).strip();
        break;
      }
    }
    // LATERAL (…) 은 안쪽에서 바깥 표를 부르므로 잇는 조건이 안에 있다. 낱말을 떼고 괄호 칸으로 읽는다.
    if (item.regionMatches(true, 0, LATERAL, 0, LATERAL.length()) && item.length() > LATERAL.length()
        && !Character.isLetterOrDigit(item.charAt(LATERAL.length())) && item.charAt(LATERAL.length()) != '_') {
      item = item.substring(LATERAL.length()).strip();
    }
    if (item.startsWith("(")) {
      int close = matching(mask(item), 0);
      String rest = close < 0 ? "" : item.substring(close + 1).strip();
      return new Source(item.substring(0, close < 0 ? item.length() : close + 1), alias(rest.split("\\s+")), join, on, true, piece);
    }
    // 표 함수(GENERATE_SERIES(1, 10) AS g(N)): 이름은 닫는 괄호까지, 그 뒤가 별칭.
    int paren = item.indexOf('(');
    java.util.regex.Matcher space = BLANKS.matcher(item);
    if (paren > 0 && (!space.find() || paren < space.start())) {
      int close = matching(mask(item), paren);
      if (close > 0) {
        String rest = ORDINALITY.matcher(item.substring(close + 1).strip()).replaceFirst("");
        return new Source(item.substring(0, close + 1), alias(rest.split("\\s+")), join, on, false, piece);
      }
    }
    String[] words = item.split("\\s+");
    String name = words[0];
    String[] rest = new String[words.length - 1];
    System.arraycopy(words, 1, rest, 0, rest.length);
    return new Source(name, alias(rest), join, on, false, piece);
  }

  private static String alias(String[] words) {
    int k = 0;
    if (k < words.length && words[k].equalsIgnoreCase("AS")) k++;
    if (k >= words.length || words[k].isEmpty()) return null;
    String a = words[k].replaceFirst("\\(.*$", "");
    if (a.isEmpty()) return null;
    return NOT_ALIAS.contains(a.toUpperCase(Locale.ROOT)) ? null : a;
  }

  /** masked 의 open 위치 여는 괄호에 맞는 닫는 괄호 위치. 없으면 -1. */
  static int matching(String masked, int open) {
    int depth = 0;
    for (int i = open; i < masked.length(); i++) {
      if (masked.charAt(i) == '(') depth++;
      if (masked.charAt(i) == ')' && --depth == 0) return i;
    }
    return -1;
  }

  /** 조건에 나온 「이름.」 꼴의 표 별칭들(대문자, 따옴표 뺌). 괄호 안 서브쿼리는 보지 않는다. */
  public static Set<String> refs(String cond) {
    String masked = blankNested(mask(cond));
    Set<String> out = new java.util.LinkedHashSet<>();
    Matcher m = REF.matcher(masked);
    while (m.find()) out.add(unquote(m.group(1)).toUpperCase(Locale.ROOT));
    return out;
  }

  /** 서브쿼리 「(SELECT …)」 를 공백으로 가린 글. masked 를 받는다. */
  static String blankNested(String masked) {
    char[] out = masked.toCharArray();
    Matcher m = NESTED_SELECT.matcher(masked.toUpperCase(Locale.ROOT));
    while (m.find()) {
      int close = matching(masked, m.start());
      int stop = close < 0 ? out.length : close + 1;
      for (int i = m.start(); i < stop; i++) if (out[i] != '\n') out[i] = ' ';
    }
    return new String(out);
  }

  /** 문장에 나온 표 하나. schema 는 「스키마.표」 의 스키마(없으면 null), name 은 쓴 그대로(따옴표 포함), alias 는 별칭(없으면 null). */
  public record TableRef(String schema, String name, String alias) {
    /** 따옴표를 뗀 표 이름. */
    public String bare() { return unquote(name); }
  }

  /**
   * 문장에 나온 표들: FROM · JOIN · USING(MERGE) 의 표와 UPDATE · INSERT INTO · MERGE INTO 의 대상 표.
   * 바깥 문장부터, 그다음 괄호 안 서브쿼리(「(SELECT」 · 「(WITH」)를 앞에서부터 본다. 서브쿼리 · 표 함수 자리는 빠지고 같은 표가 거듭 나오면 거듭 넣는다.
   * 문자열 · 주석 안은 보지 않는다. 결과 주석 · 자동완성 별칭이 같이 쓴다.
   */
  public static List<TableRef> tables(String sql) {
    // 가린 글로 나눠 주석 · 문자열 조각이 표 이름 · 별칭으로 잡히지 않게 한다(이름 글자는 원문과 같다).
    String masked = mask(sql);
    List<TableRef> out = new ArrayList<>();
    collectTables(masked, out);
    Matcher m = NESTED_SELECT.matcher(masked.toUpperCase(Locale.ROOT));
    while (m.find()) {
      int close = matching(masked, m.start());
      collectTables(masked.substring(m.start() + 1, close < 0 ? masked.length() : close), out);
    }
    return out;
  }

  /** 깊이 0 의 절만 본다(서브쿼리는 tables 가 따로 본다). */
  private static void collectTables(String sql, List<TableRef> out) {
    for (Part p : split(sql)) {
      switch (p.key()) {
        case "FROM", "USING" -> {
          for (Source s : sources(p.body())) {
            if (!s.subquery() && s.name().indexOf('(') < 0) addTable(out, s.name(), s.alias());
          }
        }
        case "UPDATE", "INTO" -> {
          String[] words = p.body().split("\\s+|(?=\\()", 2);
          if (words[0].isEmpty() || words[0].startsWith("(")) break;
          String rest = words.length > 1 ? words[1].strip() : "";
          addTable(out, words[0], rest.startsWith("(") ? null : alias(rest.split("\\s+")));
        }
        default -> { }
      }
    }
  }

  private static void addTable(List<TableRef> out, String written, String alias) {
    int dot = written.lastIndexOf('.');
    String name = written.substring(dot + 1);
    if (name.isEmpty()) return;
    out.add(new TableRef(dot < 0 ? null : written.substring(0, dot), name, alias));
  }

  /**
   * 바깥 문장의 첫 FROM 첫 표(스키마 제외, 따옴표는 쓴 그대로). 첫 표가 인라인 뷰(쪽 나누기 감싸기 등)면 그 안 문장을 같은 방법으로 본다.
   * 함수 안의 FROM(EXTRACT(YEAR FROM d) · TRIM(… FROM c))과 문자열 · 주석 안은 보지 않는다. 표 함수면 함수 이름. 없으면 null.
   */
  public static String firstTable(String sql) {
    Part from = find(mainBlock(split(mask(sql))), "FROM");
    if (from == null) return null;
    List<Source> sources = sources(from.body());
    if (sources.isEmpty()) return null;
    Source s = sources.get(0);
    String name = s.name();
    if (s.subquery()) {
      int end = name.endsWith(")") ? name.length() - 1 : name.length();
      return firstTable(name.substring(1, Math.max(1, end)));
    }
    int paren = name.indexOf('(');
    if (paren >= 0) name = name.substring(0, paren);
    name = name.substring(name.lastIndexOf('.') + 1);
    return name.isEmpty() ? null : name;
  }

  /** 스키마 · 따옴표를 뗀 이름. */
  public static String simpleName(String name) {
    String n = unquote(name);
    return n.substring(n.lastIndexOf('.') + 1);
  }

  /** 따옴표 · 백틱을 뗀 이름. */
  public static String unquote(String name) {
    return name.replace("\"", "").replace("`", "");
  }

  private static boolean isWordChar(char c) { return Character.isLetterOrDigit(c) || c == '_' || c == '$' || c == '#'; }

  private static int firstToken(String masked) {
    for (int i = 0; i < masked.length(); i++) if (!Character.isWhitespace(masked.charAt(i))) return i;
    return 0;
  }

  /** 공백 · 줄바꿈을 한 칸으로 줄인 한 줄 글(설명 · 경고에 SQL 을 보일 때). */
  public static String oneLine(String text) {
    return BLANKS.matcher(text.strip()).replaceAll(" ");
  }
}
