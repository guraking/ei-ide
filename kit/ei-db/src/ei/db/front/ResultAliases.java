package ei.db.front;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 매퍼 문장에서 결과 별칭(AS ORDER_NO)과 그 별칭을 다시 적은 자리를 칼럼 이름과 가린다. 새로 만들기에서 별칭은 두고 칼럼만 바꾼다. IntelliJ 클래스를 쓰지 않는다.
 */
public final class ResultAliases {
  private static final Pattern SKIP = Pattern.compile("</?[A-Za-z][^>]*>|[#$]\\{[^}]*}");
  private static final Pattern TOKEN = Pattern.compile("(?i)([()])|(?:\\b(\\w+)\\s+)?\\bAS\\s+\"?(\\w+)");
  /** 안쪽 SELECT 의 이름: (SELECT …) T · WITH T AS (. */
  private static final Pattern VIEW = Pattern.compile("(?i)\\)\\s*(?:AS\\s+)?(\\w+)|\\b(\\w+)\\s+AS\\s*\\(");

  /** 별칭들. */
  private final Set<String> names = new HashSet<>();
  /** 안쪽 SELECT 가 내보내는 별칭. T.이름 으로 다시 적는다. */
  private final Set<String> inner = new HashSet<>();
  /** 앞에 아무것도 없이 다시 적으면 칼럼이 아니라 별칭인 것. */
  private final Set<String> bare = new HashSet<>();
  private final Set<String> views = new HashSet<>();

  /** 문장 하나를 읽는다. include 한 조각은 끼운 글이어야 한다. */
  public void read(String statement) {
    String sql = SKIP.matcher(statement).replaceAll(" ");
    int depth = 0;
    Matcher m = TOKEN.matcher(sql);
    while (m.find()) {
      if (m.group(1) != null) {
        depth += m.group(1).equals("(") ? 1 : -1;
        continue;
      }
      String name = m.group(3);
      names.add(name);
      if (depth > 0) inner.add(name);
      if (depth > 0 || !name.equalsIgnoreCase(m.group(2))) bare.add(name);
    }
    Matcher v = VIEW.matcher(sql);
    while (v.find()) views.add(v.group(1) != null ? v.group(1) : v.group(2));
  }

  public void add(ResultAliases other) {
    names.addAll(other.names);
    inner.addAll(other.inner);
    bare.addAll(other.bare);
    views.addAll(other.views);
  }

  /** 문장(또는 조각)에서 별칭이라 두어야 하는 자리들 [from, to). */
  public List<int[]> keep(String text) {
    List<int[]> out = new ArrayList<>();
    for (String name : names) {
      String q = Pattern.quote(name);
      Matcher m = Pattern.compile(SKIP.pattern() + "|(?i:\\bAS)\\s+\"?(" + q + ")\\b|\\b(\\w+)\\.(" + q + ")\\b|\\b(" + q + ")\\b").matcher(text);
      while (m.find()) {
        int g = m.group(1) != null ? 1
            : m.group(3) != null && inner.contains(name) && views.contains(m.group(2)) ? 3
            : m.group(4) != null && bare.contains(name) ? 4 : 0;
        if (g > 0) out.add(new int[]{m.start(g), m.end(g)});
      }
    }
    return out;
  }
}
