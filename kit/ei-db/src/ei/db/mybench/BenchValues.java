package ei.db.mybench;

import ei.db.mybatis.SqlValues;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * MyBatis 작업대 파라미터 값 입력을 값으로 바꾼다.
 * 빈 값 · null → null, '' → 빈 문자열, true · false → Boolean, [..] → List, {..} → Map(다건 INSERT 의 객체 리스트),
 * foreach 로 쓰는 이름은 쉼표로 나눈 List(A,B,C). 그 밖의 값은 쿼리 실행 창과 같은 규칙(SqlValues.parse).
 * [..] · {..} 안에서는 키 · 문자열에 따옴표가 없어도 된다: [{name: 홍길동, age: 30}, {name: '김, 철수'}].
 */
public final class BenchValues {
  private BenchValues() {}

  private static final String NULL = "null";
  private static final String TRUE = "true";
  private static final String FALSE = "false";

  /** list 는 foreach collection 으로 쓰는 이름인지. 읽을 수 없는 [..] · {..} 는 IllegalArgumentException. */
  public static Object parse(String text, boolean list) { return parse(text, list, false); }

  /** asText 면(받는 쪽이 String 필드) 숫자 · 날짜처럼 보여도 문자열로 둔다. [..] · {..} 안은 늘 같은 규칙. */
  public static Object parse(String text, boolean list, boolean asText) {
    if (text == null) return null;
    String t = text.trim();
    if (t.isEmpty() || t.equals(NULL)) return null;
    if (t.equals(TRUE)) return Boolean.TRUE;
    if (t.equals(FALSE)) return Boolean.FALSE;
    if (t.startsWith("[") || t.startsWith("{")) {
      Reader r = new Reader(t);
      Object v = r.value();
      r.skipSpace();
      if (r.i != t.length()) throw new IllegalArgumentException("값 끝에 남은 문자열이 있습니다: " + t.substring(r.i));
      return v;
    }
    return SqlValues.parse(t, list, asText);
  }

  /** 화면 「타입」 칼럼. */
  public static String typeLabel(Object v) {
    if (v == null) return "null";
    if (v instanceof List<?> l) {
      if (l.isEmpty()) return "List (빈 리스트)";
      return "List (" + l.size() + "개" + (l.get(0) instanceof Map<?, ?> ? ", 객체" : "") + ")";
    }
    if (v instanceof Map<?, ?> m) return "Map (" + m.size() + "개)";
    if (v instanceof String s && s.isEmpty()) return "String (빈 문자열)";
    return SqlValues.typeLabel(v);
  }

  private static final class Reader {
    final String s;
    int i;

    Reader(String s) { this.s = s; }

    void skipSpace() {
      while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
    }

    Object value() {
      skipSpace();
      if (i >= s.length()) throw new IllegalArgumentException("값이 끝났습니다");
      char c = s.charAt(i);
      if (c == '[') return list();
      if (c == '{') return map();
      if (c == '\'' || c == '"') return quoted();
      String bare = bare();
      if (bare.isEmpty()) throw new IllegalArgumentException(i + "번째 문자 '" + c + "' 를 읽을 수 없습니다");
      return parse(bare, false);
    }

    List<Object> list() {
      List<Object> out = new ArrayList<>();
      i++;
      skipSpace();
      if (peek(']')) return out;
      while (true) {
        out.add(value());
        skipSpace();
        if (peek(']')) return out;
        expect(',');
      }
    }

    Map<String, Object> map() {
      Map<String, Object> out = new LinkedHashMap<>();
      i++;
      skipSpace();
      if (peek('}')) return out;
      while (true) {
        skipSpace();
        String key = i < s.length() && (s.charAt(i) == '\'' || s.charAt(i) == '"') ? quoted() : bare();
        if (key.isEmpty()) throw new IllegalArgumentException("{ } 안에 키가 없습니다");
        skipSpace();
        expect(':');
        out.put(key, value());
        skipSpace();
        if (peek('}')) return out;
        expect(',');
      }
    }

    /** 따옴표 안의 문자열(같은 따옴표 두 개는 하나로). 늘 String. */
    String quoted() {
      char q = s.charAt(i);
      int start = i++;
      while (i < s.length()) {
        if (s.charAt(i) == q) {
          if (i + 1 < s.length() && s.charAt(i + 1) == q) {
            i += 2;
            continue;
          }
          i++;
          return s.substring(start + 1, i - 1).replace(String.valueOf(q) + q, String.valueOf(q));
        }
        i++;
      }
      throw new IllegalArgumentException("따옴표가 닫히지 않았습니다");
    }

    String bare() {
      int start = i;
      while (i < s.length() && ",:]}".indexOf(s.charAt(i)) < 0) i++;
      return s.substring(start, i).trim();
    }

    boolean peek(char c) {
      if (i < s.length() && s.charAt(i) == c) {
        i++;
        return true;
      }
      return false;
    }

    void expect(char c) {
      skipSpace();
      if (!peek(c)) throw new IllegalArgumentException("'" + c + "' 가 있어야 합니다(" + (i + 1) + "번째 문자)");
    }
  }
}
