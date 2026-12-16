package ei.db.ai;

import ei.db.DbKind;
import ei.db.bench.Examples;
import ei.db.bench.SqlParts;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * AI 에게 보낼 글을 만든다: 지시문, 테이블 설명, 비슷한 예제 찾기.
 * 예제를 내 테이블로 바꿀 때 AI 는 이름 짝(JSON)만 고르고, 바꿔 끼우기는 apply 가 글자 그대로 한다(AI 가 SQL 을 고쳐 쓰지 않게).
 */
public final class AiPrompt {
  private AiPrompt() {}

  /** 테이블 하나: 이름 · 주석 · 칼럼. */
  public record Table(String name, String comment, List<Column> columns) {}
  public record Column(String name, String type, boolean key, String comment) {}

  /** 짝을 바꿔 끼운 결과. skipped 는 내 테이블 · 칼럼에 없어 안 바꾼 짝(원래 이름 → AI 가 고른 이름). */
  public record Mapped(String sql, Map<String, String> applied, Map<String, String> skipped) {}

  /** 한 번에 넣는 테이블 설명 글 길이(글자). 넘으면 칼럼이 많은 테이블부터 줄인다. */
  public static final int SCHEMA_LIMIT = 12_000;
  /** 비슷한 예제를 몇 개 붙일지. */
  public static final int EXAMPLE_COUNT = 3;
  private static final Pattern FRONT_IMPORT =
    Pattern.compile("(?:\\bimport\\b[^'\"`;]*?\\bfrom\\s*|\\bimport\\s*\\(?\\s*|\\brequire\\s*\\(\\s*)['\"]([^'\"]+)['\"]");
  private static final Pattern WORD = Pattern.compile("[A-Za-z_][A-Za-z0-9_$#]*");
  /** 예제에 나오는 이름이 아닌 SQL 낱말 · 자주 쓰는 함수 · 사전 뷰 머리. */
  private static final Set<String> SQL_WORDS = Set.of(
    "SELECT", "FROM", "WHERE", "AND", "OR", "NOT", "IN", "IS", "NULL", "LIKE", "BETWEEN", "EXISTS", "AS", "ON", "JOIN", "LEFT", "RIGHT",
    "INNER", "OUTER", "FULL", "CROSS", "GROUP", "ORDER", "BY", "HAVING", "UNION", "ALL", "MINUS", "INTERSECT", "EXCEPT", "DISTINCT",
    "INSERT", "INTO", "VALUES", "UPDATE", "SET", "DELETE", "MERGE", "USING", "WHEN", "THEN", "ELSE", "END", "CASE", "MATCHED", "ASC",
    "DESC", "NULLS", "FIRST", "LAST", "WITH", "RECURSIVE", "CONNECT", "START", "PRIOR", "ESCAPE", "OVER", "PARTITION", "LIMIT", "OFFSET",
    "FETCH", "NEXT", "ROWS", "ROW", "ONLY", "SYSDATE", "SYSTIMESTAMP", "CURRENT_DATE", "CURRENT_TIMESTAMP", "LEVEL", "ROWNUM", "DUAL",
    "INTERVAL", "DAY", "MONTH", "YEAR", "HOUR", "MINUTE", "SECOND", "DATE", "TIMESTAMP", "TRUE", "FALSE", "RANGE", "UNBOUNDED",
    "PRECEDING", "FOLLOWING", "CURRENT", "LATERAL", "PIVOT", "UNPIVOT", "FOR", "SIBLINGS", "NOCYCLE", "TIME", "ZONE", "AT", "ANY",
    "SOME", "TABLE", "VIEW", "INDEX", "CREATE", "DROP", "ALTER", "PRIMARY", "KEY", "FOREIGN", "REFERENCES", "DEFAULT", "CONSTRAINT",
    "NUMBER", "VARCHAR", "VARCHAR2", "CHAR", "INTEGER", "INT", "BIGINT", "NUMERIC", "DECIMAL", "TEXT", "BOOLEAN", "SIGNED", "UNSIGNED",
    "WITHIN", "IGNORE", "RESPECT", "MATERIALIZED", "COLLATE", "SEPARATOR", "DUPLICATE", "CONFLICT", "DO", "NOTHING", "RETURNING");

  /** 질문이 들어가기 전에 늘 붙는 지시문. */
  public static String system(DbKind kind) {
    String db = kind == null ? "Oracle" : kind.label;
    return "너는 한국 회사 개발자를 돕는 SQL · 자바 · 프런트(Vue · JavaScript · TypeScript) 도우미다. 답은 한국어로 짧고 정확하게 한다.\n" +
           "- SQL 은 " + db + " 문법으로 쓴다. 주어진 테이블 · 칼럼만 쓰고, 없는 이름을 지어내지 않는다. 모르면 모른다고 한다.\n" +
           (kind == DbKind.ORACLE || kind == null
            ? "- Oracle 조인은 옛 방식: FROM 에 콤마로 나열하고 조인 조건은 WHERE 의 AND 로, 바깥 조인은 (+).\n" : "") +
           "- 쉼표는 줄 앞에 둔다(     , 칼럼). 테이블 · 칼럼은 대문자, 별칭은 소문자.\n" +
           "- 조회(SELECT)만 만든다. 데이터를 바꾸는 문장은 요청을 받았을 때만, 주의 문구와 함께 쓴다.\n" +
           "- 자바는 요청한 조각(DTO · 매퍼 인터페이스 · 매퍼 XML · 메서드)만. 향상된 for 문, stream.forEach 금지, MyBatis 부등호는 CDATA.\n" +
           "- 프런트는 주어진 파일의 방식(Vue 판 · 공통 컴포넌트 · 다국어 함수)을 따르고, 주어지지 않은 공통 컴포넌트 · 다국어 키는 지어내지 않는다.\n" +
           "- 코드는 ```sql · ```java · ```vue · ```js · ```ts 블록 하나에 담고, 설명은 블록 밖에 두세 줄로.";
  }

  /** 테이블 설명 글. 길면 뒤쪽 테이블의 칼럼부터 줄이고, 줄인 것을 적는다. */
  public static String schema(List<Table> tables) {
    if (tables.isEmpty()) return "";
    StringBuilder b = new StringBuilder("[테이블]\n");
    int cut = 0;
    for (Table t : tables) {
      StringBuilder one = new StringBuilder(t.name());
      if (t.comment() != null && !t.comment().isBlank()) one.append("  -- ").append(t.comment().strip());
      one.append('\n');
      for (Column c : t.columns()) {
        one.append("  ").append(c.name()).append(' ').append(c.type());
        if (c.key()) one.append(" PK");
        if (c.comment() != null && !c.comment().isBlank()) one.append("  -- ").append(c.comment().strip());
        one.append('\n');
      }
      if (b.length() + one.length() > SCHEMA_LIMIT) {
        cut++;
        continue;
      }
      b.append(one);
    }
    if (cut > 0) b.append("(글이 길어 테이블 ").append(cut).append("개는 뺐습니다)\n");
    return b.toString();
  }

  /** 질문과 비슷한 예제(제목 · 설명 · 묶음의 두 글자 조각이 많이 겹치는 순). */
  public static List<Examples.Example> similar(String question, List<Examples.Example> all, int count) {
    Set<String> q = grams(question);
    List<Examples.Example> best = new ArrayList<>();
    List<Integer> scores = new ArrayList<>();
    if (q.isEmpty()) return best;
    for (Examples.Example e : all) {
      Set<String> g = grams(e.group() + " " + e.title() + " " + e.description());
      int score = 0;
      for (String s : q) if (g.contains(s)) score++;
      if (score == 0) continue;
      int at = 0;
      while (at < scores.size() && scores.get(at) >= score) at++;
      if (at >= count) continue;
      best.add(at, e);
      scores.add(at, score);
      if (best.size() > count) {
        best.remove(count);
        scores.remove(count);
      }
    }
    return best;
  }

  /** 띄어쓰기 · 문장 부호를 뺀 두 글자 조각(한국어 낱말 끝이 달라도 겹치게). */
  static Set<String> grams(String text) {
    Set<String> out = new HashSet<>();
    for (String w : text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) {
      if (w.length() == 1) out.add(w);
      for (int k = 0; k + 2 <= w.length(); k++) out.add(w.substring(k, k + 2));
    }
    return out;
  }

  /** 대화 질문 하나: 테이블 · 비슷한 예제 · 질문. */
  public static String question(String question, String schema, List<Examples.Example> examples, DbKind kind) {
    StringBuilder b = new StringBuilder();
    if (!schema.isEmpty()) b.append(schema).append('\n');
    if (!examples.isEmpty()) {
      b.append("[참고 예제 — 이름은 내 테이블로 바꿔 쓴다]\n");
      for (Examples.Example e : examples) {
        b.append("-- ").append(e.title()).append(": ").append(e.description()).append('\n').append(e.sql(kind == null ? DbKind.ORACLE : kind).strip())
          .append("\n\n");
      }
    }
    return b.append("[질문]\n").append(question).toString();
  }

  /**
   * 예제 SQL 에서 바꿀 만한 이름(대문자 테이블 · 칼럼). 문자열 · 주석 · 함수 이름 · SQL 낱말 · 소문자 별칭은 뺀다. 나온 순서대로.
   */
  public static List<String> names(String sql) {
    String masked = SqlParts.mask(sql);
    Set<String> out = new LinkedHashSet<>();
    Matcher m = WORD.matcher(masked);
    while (m.find()) {
      String w = sql.substring(m.start(), m.end());
      if (!w.equals(w.toUpperCase(Locale.ROOT)) || SQL_WORDS.contains(w)) continue;
      if (isFunction(masked, m.end()) || isBind(masked, m.start())) continue;
      out.add(w);
    }
    return new ArrayList<>(out);
  }

  private static boolean isFunction(String masked, int end) {
    int k = end;
    while (k < masked.length() && masked.charAt(k) == ' ') k++;
    if (k >= masked.length() || masked.charAt(k) != '(') return false;
    // Oracle 바깥 조인 표시 칼럼(+) 는 함수가 아니다.
    return !masked.substring(k + 1).stripLeading().startsWith("+");
  }

  /** :이름 · #{이름} · ${이름} 은 값 자리라 바꾸지 않는다. */
  private static boolean isBind(String masked, int start) {
    if (start == 0) return false;
    char c = masked.charAt(start - 1);
    return c == ':' || c == '{';
  }

  /** 짝 고르기 질문: AI 는 바꿀 이름을 키로 둔 빈 JSON 을 채워 답한다(작은 모델이 보기 예를 그대로 베끼지 않게 키를 미리 준다). */
  public static String mapQuestion(String title, String sql, List<String> names, String schema) {
    StringBuilder blank = new StringBuilder("{");
    for (int k = 0; k < names.size(); k++) {
      if (k > 0) blank.append(", ");
      blank.append(Json.quote(names.get(k))).append(": \"\"");
    }
    blank.append('}');
    return schema + "\n[예제] " + title + "\n" + sql.strip() + "\n\n" +
           "[할 일]\n예제의 테이블 · 칼럼 이름을 위 [테이블] 의 이름으로 바꾸려 한다. 아래 JSON 의 빈 값에 뜻이 맞는 위 테이블 · 칼럼 이름을 채워라.\n" +
           blank + "\n" +
           "맞는 것이 없으면 빈 글로 둔다. 키는 바꾸지 않는다. JSON 하나만 답하고 설명은 쓰지 않는다.";
  }

  /** 답 글에서 첫 JSON 객체를 꺼내 이름 짝으로. 못 읽으면 빈 짝. */
  public static Map<String, String> parseMap(String answer) {
    Map<String, String> out = new LinkedHashMap<>();
    int start = answer.indexOf('{');
    int end = answer.lastIndexOf('}');
    if (start < 0 || end <= start) return out;
    try {
      if (Json.parse(answer.substring(start, end + 1)) instanceof Map<?, ?> m) {
        for (Map.Entry<?, ?> e : m.entrySet()) {
          if (e.getKey() instanceof String k && e.getValue() instanceof String v && !v.isBlank()) out.put(k.strip(), v.strip());
        }
      }
    }
    catch (IllegalArgumentException e) {
      // 답이 JSON 이 아니면 바꿀 짝이 없는 것으로 본다(화면에 「바꾼 것 없음」으로 나온다).
    }
    return out;
  }

  /**
   * 짝대로 이름을 바꾼다. 내 테이블 · 칼럼(known, 대소문자 무시)에 있는 이름으로만 바꾸고, 문자열 · 주석 · 함수 · 값 자리는 건드리지 않는다.
   * 바꾼 이름은 known 에 적힌 모양 그대로 쓴다.
   */
  public static Mapped apply(String sql, Map<String, String> pairs, Set<String> known) {
    Map<String, String> knownByUpper = new HashMap<>();
    for (String k : known) knownByUpper.put(k.toUpperCase(Locale.ROOT), k);
    Map<String, String> use = new LinkedHashMap<>();
    Map<String, String> skipped = new LinkedHashMap<>();
    Set<String> candidates = new HashSet<>(names(sql));
    for (Map.Entry<String, String> e : pairs.entrySet()) {
      String target = knownByUpper.get(e.getValue().toUpperCase(Locale.ROOT));
      if (target != null && candidates.contains(e.getKey())) use.put(e.getKey(), target);
      else skipped.put(e.getKey(), e.getValue());
    }
    String masked = SqlParts.mask(sql);
    StringBuilder out = new StringBuilder(sql.length());
    Matcher m = WORD.matcher(masked);
    int last = 0;
    while (m.find()) {
      String w = sql.substring(m.start(), m.end());
      String to = use.get(w);
      if (to == null || isFunction(masked, m.end()) || isBind(masked, m.start())) continue;
      out.append(sql, last, m.start()).append(to);
      last = m.end();
    }
    out.append(sql.substring(last));
    return new Mapped(out.toString(), use, skipped);
  }

  /**
   * 프런트 파일(Vue · JS · TS)이 가져오는 프로젝트 안 파일의 경로 글: import … from '…', import '…', import('…'), require('…') 중
   * ./ · ../ · @/ · ~/ 로 시작하는 것만(node_modules 의 꾸러미는 뺀다). 처음 나온 차례, 같은 것은 한 번.
   */
  public static List<String> frontImports(String text) {
    Set<String> out = new LinkedHashSet<>();
    Matcher m = FRONT_IMPORT.matcher(text);
    while (m.find()) {
      String spec = m.group(1);
      if (spec.startsWith("./") || spec.startsWith("../") || spec.startsWith("@/") || spec.startsWith("~/")) out.add(spec);
    }
    return new ArrayList<>(out);
  }

  /** 답 글의 마지막 코드 블록(``` 안). 없으면 null. */
  public static String lastCode(String answer) {
    int end = answer.lastIndexOf("```");
    if (end < 0) return null;
    int start = answer.lastIndexOf("```", end - 1);
    if (start < 0) return null;
    int body = answer.indexOf('\n', start);
    if (body < 0 || body > end) return null;
    return answer.substring(body + 1, end).stripTrailing();
  }
}
