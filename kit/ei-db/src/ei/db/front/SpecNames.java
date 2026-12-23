package ei.db.front;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 「만들 내용」 글에 적힌 테이블 · 칼럼 이름을 DB 의 이름과 견준다. IntelliJ 클래스를 쓰지 않는다. */
public final class SpecNames {
  private SpecNames() {}

  /** DB 이름처럼 적은 낱말: 밑줄이 있거나(tb_dlv_plan) 모두 대문자(ORDERS). DATE · CHAR 같은 낱말은 견줄 때 걸러진다. */
  private static final Pattern NAME = Pattern.compile("(?<![A-Za-z0-9_$#])(?:[A-Z][A-Z0-9$#]+|[A-Za-z][A-Za-z0-9$#]*_[A-Za-z0-9_$#]*)(?![A-Za-z0-9_$#])");

  /** 글에 적힌 차례의 테이블들. known 에 있는 이름 그대로(대소문자는 가리지 않는다) 돌려준다. */
  public static List<String> tables(String text, Collection<String> known) {
    Map<String, String> byUpper = new HashMap<>();
    for (String k : known) byUpper.put(k.toUpperCase(Locale.ROOT), k);
    Set<String> out = new LinkedHashSet<>();
    Matcher m = NAME.matcher(text);
    while (m.find()) {
      String k = byUpper.get(m.group().toUpperCase(Locale.ROOT));
      if (k != null) out.add(k);
    }
    return new ArrayList<>(out);
  }

  /** 밑줄이 있는 대문자 이름 가운데 테이블(tables)에도 그 칼럼(columns)에도 없는 것. 잘못 읽었거나 잘못 적은 이름일 수 있다. */
  public static List<String> unknown(String text, Collection<String> tables, Collection<String> columns) {
    Set<String> known = new LinkedHashSet<>();
    for (String t : tables) known.add(t.toUpperCase(Locale.ROOT));
    for (String c : columns) known.add(c.toUpperCase(Locale.ROOT));
    Set<String> out = new LinkedHashSet<>();
    Matcher m = NAME.matcher(text);
    while (m.find()) {
      String n = m.group();
      if (n.indexOf('_') > 0 && n.equals(n.toUpperCase(Locale.ROOT)) && !known.contains(n)) out.add(n);
    }
    return new ArrayList<>(out);
  }
}
