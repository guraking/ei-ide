package ei.db.ai;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 통째로 보내기에 긴 소스에서 물어본 메서드와 그 메서드가 부르는 같은 파일의 메서드만 고른다.
 * 자바 · 코틀린 · JS · TS · Vue 는 중괄호 짝으로, 매퍼 XML 은 id 로 나눈다. 문법을 다 읽지는 않으므로 나누지 못하면 고르지 않는다.
 */
final class AiMethods {
  private AiMethods() {}

  /** 파일 첫머리(package · import · 필드)에서 보내는 글 길이(글자). */
  private static final int HEAD_LIMIT = 3_000;
  /** 이름 뒤에 괄호와 중괄호가 오지만 메서드가 아닌 말. */
  private static final Set<String> NOT_METHOD = Set.of("if", "for", "while", "switch", "catch", "synchronized", "try", "with", "return", "record");
  private static final Pattern AFTER_PARAMS = Pattern.compile("\\)\\s*(?:throws\\s+[\\w\\s.,$]+|:\\s*[^(){};=]+)$");
  private static final Pattern NAME_END = Pattern.compile("([\\w$]+)\\s*(?:<[^<>]*>\\s*)?$");
  private static final Pattern ASSIGNED = Pattern.compile("([\\w$]+)\\s*(?::[^=(){};]+)?[=:]\\s*(?:async\\s*)?$");
  private static final Pattern ANNOTATION_OPEN = Pattern.compile("@[\\w.]+\\s*\\([^()]*$");
  private static final Pattern PARAM_TAIL = Pattern.compile("[^(){};]*\\)\\s*(?::[^(){};=]+)?(?:=>\\s*)?\\{");
  private static final Pattern STATEMENT = Pattern.compile("<(select|insert|update|delete|sql|resultMap)\\b[^>]*?\\bid\\s*=\\s*\"([^\"]+)\"[^>]*>.*?</\\1>", Pattern.DOTALL);
  private static final Pattern XML_COMMENT = Pattern.compile("<!--.*?-->", Pattern.DOTALL);
  private static final Pattern XML_USES = Pattern.compile("\\b(?:refid|resultMap)\\s*=\\s*\"([^\"]+)\"");
  private static final Pattern CALL = Pattern.compile("([\\w$]+)\\s*\\(");

  /** 메서드 하나(문장 하나). from 은 앞에 붙은 주석 · 애너테이션부터, open 은 몸통의 { 자리(문장이면 -1), to 는 끝 다음 자리. */
  record Method(String name, int from, int open, int to) {}

  /** asked(소문자 이름) 에 든 메서드와 그것이 부르는 메서드를 파일 차례로 limit 글자까지. 물어본 메서드가 없으면 null. */
  static String pick(String text, Set<String> asked, int limit) {
    boolean xml = xml(text);
    List<Method> all = split(text, asked, limit);
    Set<Integer> chosen = new HashSet<>();
    Set<String> called = new HashSet<>();
    int head = all.isEmpty() ? 0 : Math.min(Math.min(HEAD_LIMIT, limit / 4), all.get(0).from());
    int used = head;
    int found = 0;
    for (int k = 0; k < all.size(); k++) {
      Method m = all.get(k);
      if (!asked.contains(m.name().toLowerCase(Locale.ROOT))) continue;
      found++;
      String body = text.substring(m.from(), m.to());
      Matcher uses = (xml ? XML_USES : CALL).matcher(body);
      while (uses.find()) called.add(uses.group(1));
      if (used + body.length() > limit) continue;
      chosen.add(k);
      used += body.length();
    }
    if (found == 0 || chosen.isEmpty()) return null;
    for (int k = 0; k < all.size(); k++) {
      Method m = all.get(k);
      int size = m.to() - m.from();
      if (chosen.contains(k) || !called.contains(m.name()) || used + size > limit) continue;
      chosen.add(k);
      used += size;
    }
    StringBuilder b = new StringBuilder(text.substring(0, head));
    int at = head;
    for (int k = 0; k < all.size(); k++) {
      if (!chosen.contains(k)) continue;
      Method m = all.get(k);
      gap(b, text, at, m.from());
      b.append(text, m.from(), m.to()).append('\n');
      at = m.to();
    }
    gap(b, text, at, text.length());
    return b.toString();
  }

  private static boolean xml(String text) { return text.stripLeading().startsWith("<") && (text.contains("<mapper") || text.contains("<sqlMap")); }

  /** 매퍼면 쿼리들, 아니면 메서드들. 파일 차례로. */
  static List<Method> all(String text) { return xml(text) ? statements(text) : methods(text); }

  /** {@link #all} 에서, 화면의 useOrder 처럼 함수들을 통째로 감싼 것은 안의 함수들로 바꾼 것. 안의 것을 물었거나 감싼 것이 limit 글자를 넘을 때만. */
  static List<Method> split(String text, Set<String> asked, int limit) {
    List<Method> out = new ArrayList<>();
    String code = null;
    for (Method m : all(text)) {
      boolean fits = m.to() - m.from() <= limit;
      List<Method> inner = List.of();
      if (m.open() >= 0 && !(fits && asked.contains(m.name().toLowerCase(Locale.ROOT)))) {
        if (code == null) code = mask(text);
        inner = methods(text, code, m.open() + 1, m.to() - 1);
      }
      if (inner.isEmpty() || fits && inner.stream().noneMatch(i -> asked.contains(i.name().toLowerCase(Locale.ROOT)))) out.add(m);
      else out.addAll(inner);
    }
    return out;
  }

  private static void gap(StringBuilder b, String text, int from, int to) {
    if (text.substring(from, to).isBlank()) return;
    b.append("\n…(줄 ").append(line(text, from)).append('~').append(line(text, to)).append(" 줄임)\n");
  }

  private static int line(String text, int at) {
    int n = 1;
    for (int k = 0; k < at; k++) if (text.charAt(k) == '\n') n++;
    return n;
  }

  static List<Method> statements(String text) {
    List<Method> out = new ArrayList<>();
    // 주석으로 남긴 옛 쿼리는 세지 않는다.
    Matcher m = STATEMENT.matcher(XML_COMMENT.matcher(text).replaceAll(c -> c.group().replaceAll("[^\n]", " ")));
    while (m.find()) out.add(new Method(m.group(2), m.start(), -1, m.end()));
    return out;
  }

  /** 가장 바깥 메서드들. 메서드 안은 다시 나누지 않는다. */
  static List<Method> methods(String text) { return methods(text, mask(text), 0, text.length()); }

  private static List<Method> methods(String text, String code, int first, int last) {
    List<Method> out = new ArrayList<>();
    int start = first;
    for (int k = first; k < last; k++) {
      char c = code.charAt(k);
      if (c == ';' || c == '}') start = k + 1;
      if (c != '{') continue;
      String header = code.substring(start, k);
      String name = name(header);
      int end = name != null || header.indexOf('(') >= 0 ? close(code, k) : -1;
      if (name != null && end > 0) {
        int from = start;
        while (from < k && Character.isWhitespace(text.charAt(from))) from++;
        out.add(new Method(name, from, k, end + 1));
        k = end;
        start = end + 1;
      }
      else if (end > 0 && (ANNOTATION_OPEN.matcher(header).find() || PARAM_TAIL.matcher(code).region(end + 1, code.length()).lookingAt())) {
        // @Mapping(value = {"a"}) · foo({ a, b }) { 의 중괄호는 머리글의 일부다.
        k = end;
      }
      else start = k + 1;
    }
    return out;
  }

  /** { 앞 글이 메서드 머리이면 그 이름, 아니면 null. */
  private static String name(String header) {
    String h = header.stripTrailing();
    boolean arrow = h.endsWith("=>");
    if (arrow) h = h.substring(0, h.length() - 2).stripTrailing();
    Matcher tail = AFTER_PARAMS.matcher(h);
    if (tail.find()) h = h.substring(0, tail.start() + 1);
    if (!h.endsWith(")")) {
      if (!arrow) return null;
      Matcher one = NAME_END.matcher(h);
      return one.find() ? assigned(h.substring(0, one.start())) : null;
    }
    int depth = 0;
    int open = h.length() - 1;
    for (; open >= 0; open--) {
      if (h.charAt(open) == ')') depth++;
      else if (h.charAt(open) == '(' && --depth == 0) break;
    }
    if (open < 0) return null;
    String before = h.substring(0, open);
    if (arrow) return assigned(before);
    Matcher m = NAME_END.matcher(before);
    if (!m.find()) return null;
    String name = m.group(1);
    String prefix = before.substring(0, m.start());
    if (name.equals("function")) return assigned(prefix);
    if (NOT_METHOD.contains(name) || prefix.stripTrailing().endsWith("@") || prefix.stripTrailing().endsWith(".")) return null;
    if (prefix.matches("(?s).*\\b(new|record|class)\\s+")) return null;
    return name;
  }

  private static String assigned(String before) {
    Matcher m = ASSIGNED.matcher(before);
    return m.find() ? m.group(1) : null;
  }

  /** open 의 { 와 짝인 } 자리. 없으면 -1. */
  private static int close(String code, int open) {
    int depth = 0;
    for (int k = open; k < code.length(); k++) {
      if (code.charAt(k) == '{') depth++;
      else if (code.charAt(k) == '}' && --depth == 0) return k;
    }
    return -1;
  }

  /** 주석 · 문자열 안의 글자를 빈칸으로 바꾼다(길이는 그대로). */
  static String mask(String text) {
    char[] c = text.toCharArray();
    int k = 0;
    while (k < c.length) {
      int end;
      if (text.startsWith("/*", k)) end = after(text, "*/", k + 2);
      else if (text.startsWith("<!--", k)) end = after(text, "-->", k + 4);
      else if (text.startsWith("//", k)) end = lineEnd(text, k);
      else if (text.startsWith("\"\"\"", k)) end = after(text, "\"\"\"", k + 3);
      else if (c[k] == '"' || c[k] == '\'' || c[k] == '`') end = quoted(text, k);
      else {
        k++;
        continue;
      }
      for (int i = k; i < end; i++) if (c[i] != '\n') c[i] = ' ';
      k = end;
    }
    return new String(c);
  }

  private static int after(String text, String mark, int from) {
    int at = text.indexOf(mark, from);
    return at < 0 ? text.length() : at + mark.length();
  }

  private static int lineEnd(String text, int from) {
    int at = text.indexOf('\n', from);
    return at < 0 ? text.length() : at;
  }

  /** ' " 는 줄을 넘지 않는다. ` 는 넘는다. */
  private static int quoted(String text, int from) {
    char q = text.charAt(from);
    for (int k = from + 1; k < text.length(); k++) {
      char c = text.charAt(k);
      if (c == '\\') k++;
      else if (c == q) return k + 1;
      else if (c == '\n' && q != '`') return k;
    }
    return text.length();
  }
}
