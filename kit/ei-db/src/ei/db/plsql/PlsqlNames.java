package ei.db.plsql;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * PL/SQL 작업대 「이름 바꾸기」: 예제 코드에 쓰인 테이블 · 칼럼 · 시퀀스 · 프로그램 이름을 찾고, 코드 전체(문자열 · 주석 포함)에서 단어 단위로 바꾼다. 순수 자바.
 * 테이블 · 칼럼 · 시퀀스 이름은 setup.sql 과 예제 안의 CREATE 문에서 읽는다.
 */
public final class PlsqlNames {
  private PlsqlNames() {}

  public enum Kind {
    TABLE("테이블"), COLUMN("칼럼"), SEQUENCE("시퀀스"), PROGRAM("프로그램");

    public final String label;

    Kind(String label) { this.label = label; }
  }

  public record Name(Kind kind, String name) {}

  /** 예제 테이블 · 시퀀스 이름의 앞 글. */
  public static final String PREFIX = "EX_";
  private static final String WORD = "[\\p{L}\\d_$#]";
  private static final Pattern IDENT = Pattern.compile("[\\p{L}]" + WORD + "*");
  private static final Pattern CREATE_TABLE = Pattern.compile("(?m)\\bCREATE\\s+(?:GLOBAL\\s+TEMPORARY\\s+)?TABLE\\s+(" + WORD + "+)");
  private static final Pattern CREATE_SEQUENCE = Pattern.compile("\\bCREATE\\s+SEQUENCE\\s+(" + WORD + "+)");
  private static final Pattern CREATE_VIEW = Pattern.compile("\\bCREATE\\s+(?:OR\\s+REPLACE\\s+)?VIEW\\s+(" + WORD + "+)");
  /** setup.sql 의 칼럼 줄: 두 칸이나 「  , 」 뒤 이름과 타입. */
  private static final Pattern COLUMN = Pattern.compile("(?m)^ {2}(?: {2}|, )(" + WORD + "+) +(?:VARCHAR2|NUMBER|CHAR|DATE|TIMESTAMP|CLOB)\\b");

  private static final Set<String> COLUMNS = find(COLUMN, PlsqlExamples.setup());
  private static final Set<String> TABLES = find(CREATE_TABLE, PlsqlExamples.setup());
  private static final Set<String> SEQUENCES = find(CREATE_SEQUENCE, PlsqlExamples.setup());

  /** 예제 테이블 이름(setup.sql 차례). */
  public static List<String> tables() { return List.copyOf(TABLES); }

  private static Set<String> find(Pattern p, String text) {
    Set<String> out = new LinkedHashSet<>();
    Matcher m = p.matcher(text);
    while (m.find()) out.add(m.group(1));
    return out;
  }

  /** 예제에서 바꿀 수 있는 이름. 종류 차례, 같은 종류는 코드에 나온 차례. */
  public static List<Name> of(PlsqlExamples.Example e) {
    String text = e.code() + "\n" + e.second();
    Map<String, Kind> known = new LinkedHashMap<>();
    for (String s : COLUMNS) known.put(s, Kind.COLUMN);
    for (String s : SEQUENCES) known.put(s, Kind.SEQUENCE);
    for (String s : find(CREATE_SEQUENCE, text)) known.put(s, Kind.SEQUENCE);
    for (String s : TABLES) known.put(s, Kind.TABLE);
    for (String s : find(CREATE_TABLE, text)) known.put(s, Kind.TABLE);
    for (String s : find(CREATE_VIEW, text)) known.put(s, Kind.TABLE);
    for (String sql : new String[]{e.sql() ? e.code() : "", e.second()}) {
      for (PlsqlRun.Stmt s : PlsqlRun.split(sql)) {
        PlsqlRun.Unit u = PlsqlRun.unit(s.text());
        if (u != null) known.put(u.name(), Kind.PROGRAM);
      }
    }
    Set<String> used = new LinkedHashSet<>();
    Matcher m = IDENT.matcher(text);
    while (m.find()) used.add(m.group());
    List<Name> out = new ArrayList<>();
    for (Kind k : Kind.values()) {
      for (String s : used) if (known.get(s) == k) out.add(new Name(k, s));
    }
    return out;
  }

  /** 새 이름으로 쓸 수 없으면 까닭, 쓸 수 있으면 null. now 는 지금 코드에 있는 이름, text 는 두 에디터의 글. */
  public static String problem(Kind kind, String now, String to, String text) {
    boolean dotted = kind == Kind.TABLE || kind == Kind.SEQUENCE;
    if (!to.matches(IDENT.pattern() + (dotted ? "(\\." + IDENT.pattern() + ")?" : ""))) {
      return "이름에는 문자 · 숫자 · _ · $ · # 만 쓸 수 있습니다" + (dotted ? "(스키마.이름도 됩니다)" : "") + ": " + to;
    }
    if (word(to).matcher(text).find()) return "코드에 이미 있는 이름이라 바꾸지 않았습니다: " + to;
    return word(now).matcher(text).find() ? null : "코드에서 " + now + " 을(를) 찾지 못했습니다";
  }

  public static String rename(String text, String from, String to) {
    return word(from).matcher(text).replaceAll(Matcher.quoteReplacement(to));
  }

  /** 앞뒤가 이름 글자가 아닌 곳만. P_ORDER_ID 안의 ORDER_ID 는 바꾸지 않는다. */
  private static Pattern word(String name) {
    return Pattern.compile("(?<!" + WORD + ")" + Pattern.quote(name) + "(?!" + WORD + ")");
  }
}
