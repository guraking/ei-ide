package ei.db.ai;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * AI 엔진(llama-server)과 주고받는 JSON 을 읽고 쓴다. 객체는 Map, 배열은 List, 숫자는 Double, 나머지는 String · Boolean · null.
 * 틀린 글이면 IllegalArgumentException.
 */
public final class Json {
  private final String s;
  private int i;

  private Json(String s) {
    this.s = s;
  }

  public static Object parse(String text) {
    Json p = new Json(text);
    p.space();
    Object v = p.value();
    p.space();
    if (p.i != text.length()) throw p.error();
    return v;
  }

  /** JSON 문자열 글자(앞뒤 따옴표 포함). */
  public static String quote(String v) {
    StringBuilder b = new StringBuilder(v.length() + 2).append('"');
    for (int k = 0; k < v.length(); k++) {
      char c = v.charAt(k);
      switch (c) {
        case '"' -> b.append("\\\"");
        case '\\' -> b.append("\\\\");
        case '\n' -> b.append("\\n");
        case '\r' -> b.append("\\r");
        case '\t' -> b.append("\\t");
        default -> {
          if (c < 0x20) b.append(String.format("\\u%04x", (int)c));
          else b.append(c);
        }
      }
    }
    return b.append('"').toString();
  }

  /** parse 가 읽는 모양의 값을 글로. 숫자는 Integer · Long · Double. */
  public static String write(Object v) {
    StringBuilder b = new StringBuilder();
    write(v, b);
    return b.toString();
  }

  private static void write(Object v, StringBuilder b) {
    if (v instanceof Map<?, ?> m) {
      String sep = "{";
      for (Map.Entry<?, ?> e : m.entrySet()) {
        b.append(sep).append(quote((String)e.getKey())).append(':');
        write(e.getValue(), b);
        sep = ",";
      }
      b.append(m.isEmpty() ? "{}" : "}");
    }
    else if (v instanceof List<?> l) {
      b.append('[');
      for (int k = 0; k < l.size(); k++) {
        if (k > 0) b.append(',');
        write(l.get(k), b);
      }
      b.append(']');
    }
    else if (v instanceof String s) b.append(quote(s));
    else if (v == null || v instanceof Boolean || v instanceof Number) b.append(v);
    else throw new IllegalArgumentException("JSON 으로 쓸 수 없는 값: " + v.getClass());
  }

  /** 객체 안의 경로(키 또는 배열 칸 번호)를 따라간 값. 없으면 null. */
  public static Object at(Object root, Object... path) {
    Object cur = root;
    for (Object key : path) {
      if (key instanceof String k && cur instanceof Map<?, ?> m) cur = m.get(k);
      else if (key instanceof Integer n && cur instanceof List<?> l && n >= 0 && n < l.size()) cur = l.get(n);
      else return null;
    }
    return cur;
  }

  public static String string(Object root, Object... path) {
    return at(root, path) instanceof String v ? v : null;
  }

  private Object value() {
    if (i >= s.length()) throw error();
    char c = s.charAt(i);
    if (c == '{') return object();
    if (c == '[') return array();
    if (c == '"') return string();
    if (s.startsWith("true", i)) { i += 4; return Boolean.TRUE; }
    if (s.startsWith("false", i)) { i += 5; return Boolean.FALSE; }
    if (s.startsWith("null", i)) { i += 4; return null; }
    return number();
  }

  private Map<String, Object> object() {
    Map<String, Object> m = new LinkedHashMap<>();
    i++;
    space();
    if (peek('}')) { i++; return m; }
    while (true) {
      space();
      if (!peek('"')) throw error();
      String k = string();
      space();
      expect(':');
      space();
      m.put(k, value());
      space();
      if (peek(',')) { i++; continue; }
      expect('}');
      return m;
    }
  }

  private List<Object> array() {
    List<Object> l = new ArrayList<>();
    i++;
    space();
    if (peek(']')) { i++; return l; }
    while (true) {
      space();
      l.add(value());
      space();
      if (peek(',')) { i++; continue; }
      expect(']');
      return l;
    }
  }

  private String string() {
    i++;
    StringBuilder b = new StringBuilder();
    while (i < s.length()) {
      char c = s.charAt(i++);
      if (c == '"') return b.toString();
      if (c != '\\') { b.append(c); continue; }
      if (i >= s.length()) break;
      char e = s.charAt(i++);
      switch (e) {
        case 'n' -> b.append('\n');
        case 'r' -> b.append('\r');
        case 't' -> b.append('\t');
        case 'b' -> b.append('\b');
        case 'f' -> b.append('\f');
        case 'u' -> {
          if (i + 4 > s.length()) throw error();
          try {
            b.append((char)Integer.parseInt(s.substring(i, i + 4), 16));
          }
          catch (NumberFormatException ex) {
            throw error();
          }
          i += 4;
        }
        default -> b.append(e);
      }
    }
    throw error();
  }

  private Double number() {
    int start = i;
    while (i < s.length() && "+-0123456789.eE".indexOf(s.charAt(i)) >= 0) i++;
    if (start == i) throw error();
    try {
      return Double.valueOf(s.substring(start, i));
    }
    catch (NumberFormatException e) {
      throw error();
    }
  }

  private void space() {
    while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
  }

  private boolean peek(char c) {
    return i < s.length() && s.charAt(i) == c;
  }

  private void expect(char c) {
    if (!peek(c)) throw error();
    i++;
  }

  private IllegalArgumentException error() {
    return new IllegalArgumentException("JSON 을 읽지 못했습니다(" + i + "번째 문자)");
  }
}
