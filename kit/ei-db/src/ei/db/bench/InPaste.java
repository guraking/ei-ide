package ei.db.bench;

import ei.db.DbKind;
import ei.db.console.PasteRows;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 엑셀에서 복사한 값을 커서 앞 칼럼의 IN 조건으로. IntelliJ 에 기대지 않는다(InPasteCheck 로 점검).
 * 바꿀 수 없으면 IllegalArgumentException(화면에 보일 한국어 이유).
 */
public final class InPaste {
  private InPaste() {}

  /** 문서의 start 부터 end 까지를 text 로 바꾼다. blanks 는 빈 셀이 든 행 수, named 는 값의 칸 수만큼 칼럼 이름을 찾았는지. */
  public record Edit(int start, int end, String text, int count, int duplicates, int width, int blanks, boolean split, boolean named) {}

  private static final String NAME = "(?:\"[^\"\\s]+\"|[A-Za-z_][\\w$#]*)";
  private static final String COLUMN = NAME + "(?:\\." + NAME + ")*";
  private static final String LIST = COLUMN + "(?:[ \\t]*,[ \\t]*" + COLUMN + ")+";
  /** 줄 앞부터 커서까지의 끝에 있는 칼럼: (A, B) · A, B · TRIM(A) · A. 뒤에 NOT · IN · IN ( 이 와도 된다. */
  private static final Pattern HEAD = Pattern.compile("(?<![\\w$#.:{'\"@])(?:\\([ \\t]*(?<list>" + LIST + ")[ \\t]*\\)|(?<bare>" + LIST + ")|(?<one>" + COLUMN + "(?:\\([^()]*\\))?))"
      + "(?<not>[ \\t]+NOT)?(?:[ \\t]*(?<![\\w$#])(?<in>IN)[ \\t]*(?<open>\\()?)?[ \\t]*$", Pattern.CASE_INSENSITIVE);
  /** 칼럼이 아닌 낱말. 커서 앞이 이것이면 칼럼 이름이 없는 자리다. */
  private static final Pattern KEYWORD = Pattern.compile("(?i)(SELECT|DISTINCT|FROM|WHERE|AND|OR|ON|NOT|IN|IS|NULL|HAVING|WHEN|THEN|ELSE|CASE|END|BY|EXISTS|LIKE|BETWEEN)(\\(.*)?");
  /** 칼럼을 찾을 때 보는 커서 앞 글자 수. */
  private static final int HEAD_MAX = 500;
  private static final String CDATA_OPEN = "<![CDATA[";
  private static final String CDATA_CLOSE = "]]>";

  /**
   * 커서가 낱말 앞 · 안이면 그 낱말 끝에서 본다. 칼럼이 없으면 COL 로 넣는다. 값은 숫자여도 모두 따옴표를 붙인다
   * (문자 칼럼을 숫자와 비교하면 Oracle 은 ORA-01722, PostgreSQL 은 타입 오류가 난다. 숫자 칼럼은 따옴표가 있어도 맞는다).
   * xml 이면 CDATA 밖에서 값의 &amp; · &lt; 를 엔티티로 쓴다.
   */
  public static Edit edit(String doc, int caret, String pasted, DbKind kind, boolean xml) {
    List<List<String>> rows = new ArrayList<>();
    int blanks = 0;
    for (List<String> row : PasteRows.parse(pasted)) {
      List<String> cells = new ArrayList<>();
      for (String cell : row) cells.add(cell.replaceAll("^[\\s\\u00A0]+|[\\s\\u00A0]+$", "").replaceAll("\\R", " "));
      if (cells.stream().allMatch(String::isEmpty)) continue;
      if (cells.contains("")) blanks++;
      rows.add(cells);
    }
    if (rows.isEmpty()) throw new IllegalArgumentException("클립보드에 값이 없습니다. 엑셀에서 셀을 복사한 뒤 다시 해 주세요.");
    int width = PasteRows.width(rows);

    int end = caret;
    while (end < doc.length() && wordChar(doc.charAt(end))) end++;
    int lineStart = Math.max(doc.lastIndexOf('\n', end - 1) + 1, end - HEAD_MAX);
    Matcher m = HEAD.matcher(doc.substring(lineStart, end));
    int start = end;
    boolean not = false;
    List<String> columns = List.of();
    int from = 0;
    while (m.find(from)) {
      String list = m.group("list") != null ? m.group("list") : m.group("bare");
      // 쉼표로 이은 칼럼은 값이 여러 칸일 때만 짝이다. 한 칸이면 마지막 칼럼만 본다.
      if (m.group("bare") != null && width == 1) {
        from = m.start("bare") + list.lastIndexOf(',') + 1;
        continue;
      }
      String one = m.group("one");
      if (one != null && KEYWORD.matcher(one).matches()) break;
      columns = one != null ? List.of(one) : List.of(list.strip().split("[ \\t]*,[ \\t]*"));
      if (columns.size() > 1 && columns.size() != width) {
        throw new IllegalArgumentException("커서 앞의 칼럼은 " + columns.size() + "개인데 복사한 값은 " + width + "개 칼럼입니다. 개수를 맞춘 뒤 다시 해 주세요.");
      }
      start = lineStart + m.start();
      not = m.group("not") != null;
      if (m.group("open") != null) {
        int close = end;
        while (close < doc.length() && Character.isWhitespace(doc.charAt(close))) close++;
        if (close < doc.length() && doc.charAt(close) == ')') end = close + 1;
        else if (!doc.substring(end, lineEnd(doc, end)).isBlank()) throw new IllegalArgumentException("IN ( ) 안에 이미 값이 있습니다. 값을 지우거나 칼럼 이름 뒤에서 다시 해 주세요.");
      }
      break;
    }

    SqlTools.InResult r = SqlTools.condition(rows, columns, kind, true, not);
    String text = r.sql();
    if (xml && doc.lastIndexOf(CDATA_OPEN, start) <= doc.lastIndexOf(CDATA_CLOSE, start)) {
      text = text.replace("&", "&amp;").replace("<", "&lt;");
    }
    // 이어지는 줄은 조건이 시작하는 자리에 맞춘다.
    text = text.replace("\n", "\n" + doc.substring(doc.lastIndexOf('\n', start - 1) + 1, start).replaceAll("[^\t]", " "));
    if (columns.isEmpty() && start > 0 && !Character.isWhitespace(doc.charAt(start - 1)) && doc.charAt(start - 1) != '(') text = " " + text;
    boolean split = r.width() == 1 && kind == DbKind.ORACLE && r.count() > SqlTools.ORACLE_IN_LIMIT;
    return new Edit(start, end, text, r.count(), r.duplicates(), r.width(), blanks, split, columns.size() == r.width());
  }

  private static int lineEnd(String doc, int from) {
    int n = doc.indexOf('\n', from);
    return n < 0 ? doc.length() : n;
  }

  private static boolean wordChar(char c) {
    return Character.isLetterOrDigit(c) || c == '_' || c == '$' || c == '#' || c == '.';
  }
}
