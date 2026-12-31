package ei.db.ai;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * 정규식 검색 하나를 여러 줄에 걸쳐 찾는 모양. 「(SELECT.*FROM 테이블」 처럼 한 줄에 다 적히지 않은 식을 찾는다.
 * 쿼리 · 메서드 하나(그 밖의 자리는 「;」 로 끝나는 문장 하나)를 넘어가지 않고, 맞은 곳이 여럿이면 가장 짧은 것들을 고른다.
 */
record AiSpans(Pattern pattern, List<String> must) {
  /** 파일에서 먼저 확인하는 낱말의 가장 짧은 길이. 더 짧은 것은 어느 파일에나 있다. */
  private static final int WORD = 3;
  /** 맞은 곳 하나를 줄여 보는 횟수. */
  private static final int TIGHTER = 200;
  /** 파일 하나에서 정규식이 읽는 글자 수의 한도. 넘으면 그 파일은 여러 줄로 찾기를 그만둔다. */
  private static final long STEPS = 20_000_000;

  /** 「a | b」 를 나눈다. 괄호 · 대괄호 안의 「|」 와 「\\|」 에서는 나누지 않는다. 짝이 안 맞는 괄호는 글자로 본다. */
  static List<String> parts(String word) {
    List<String> out = split(word, true);
    return out != null ? out : split(word, false);
  }

  private static List<String> split(String word, boolean nested) {
    List<String> out = new ArrayList<>();
    int depth = 0;
    boolean set = false;
    int from = 0;
    for (int k = 0; k < word.length(); k++) {
      char c = word.charAt(k);
      if (c == '\\') k++;
      else if (nested && set) set = c != ']';
      else if (nested && c == '[') set = true;
      else if (nested && c == '(') depth++;
      else if (nested && c == ')' && --depth < 0) return null;
      else if (c == '|' && depth == 0) {
        if (!word.substring(from, k).isBlank()) out.add(word.substring(from, k).strip());
        from = k + 1;
      }
    }
    if (depth != 0 || set) return null;
    if (!word.substring(from).isBlank()) out.add(word.substring(from).strip());
    return out;
  }

  /** 정규식 part 를 여러 줄로 찾는 모양을 out 에 더한다. 줄을 넘어갈 자리가 없으면 더하지 않는다. */
  static void of(String part, List<AiSpans> out) {
    // 앞뒤의 「.*」 는 어디까지 볼지 정하지 못해 쿼리 전체로 늘어난다.
    String text = part.replaceAll("^(?:\\^|\\.[*+]\\??)+", "").replaceAll("(?<!\\\\)(?:\\.[*+]\\??|\\$)+$", "");
    StringBuilder b = new StringBuilder();
    List<String> must = new ArrayList<>();
    StringBuilder word = new StringBuilder();
    boolean set = false;
    int depth = 0;
    boolean crosses = false;
    for (int k = 0; k < text.length(); k++) {
      char c = text.charAt(k);
      if (!set && depth == 0 && (Character.isLetterOrDigit(c) || c == '_')) word.append(c);
      else {
        // 「ab?」 의 b 는 없어도 된다.
        if ("?*{".indexOf(c) >= 0 && !word.isEmpty()) word.setLength(word.length() - 1);
        flush(word, must);
      }
      if (c == '\\' && k + 1 < text.length()) {
        crosses |= !set && text.charAt(k + 1) == 's';
        b.append(c).append(text.charAt(++k));
      }
      else if (set) {
        set = c != ']';
        b.append(c);
      }
      else if (c == '[') {
        set = true;
        b.append(c);
      }
      else if (c == '{' && text.indexOf('}', k) > 0) {
        b.append(text, k, text.indexOf('}', k) + 1);
        k = text.indexOf('}', k);
      }
      else if (c == ' ') {
        while (k + 1 < text.length() && text.charAt(k + 1) == ' ') k++;
        crosses = true;
        b.append("\\s+");
      }
      else if (c == '.' && k + 1 < text.length() && "*+".indexOf(text.charAt(k + 1)) >= 0) {
        crosses = true;
        b.append(c).append(text.charAt(++k)).append('?');
        if (k + 1 < text.length() && "?+".indexOf(text.charAt(k + 1)) >= 0) k++;
      }
      else {
        if (c == '(') depth++;
        if (c == ')') depth--;
        b.append(c);
      }
    }
    flush(word, must);
    if (!crosses) return;
    try {
      out.add(new AiSpans(Pattern.compile("(?is)" + b), List.copyOf(must)));
    }
    catch (PatternSyntaxException e) {
      AiCuts.note("대신함", "「" + part + "」 은 한 줄 안에서만 찾음: " + e.getDescription());
    }
  }

  private static void flush(StringBuilder word, List<String> must) {
    if (word.length() >= WORD) must.add(word.toString().toLowerCase(Locale.ROOT));
    word.setLength(0);
  }

  /** text 의 쿼리 · 메서드마다 맞은 {시작, 끝}. 앞에서부터. */
  static List<int[]> find(List<AiSpans> all, String text, String name) {
    List<int[]> out = new ArrayList<>();
    if (all.isEmpty()) return out;
    String low = null;
    List<int[]> regions = null;
    long[] left = {STEPS};
    try {
      for (AiSpans s : all) {
        if (low == null) low = text.toLowerCase(Locale.ROOT);
        if (low.length() != text.length() || !s.in(low)) continue;
        if (regions == null) regions = regions(text);
        for (int[] r : regions) if (s.in(low.substring(r[0], r[1]))) s.find(text.substring(r[0], r[1]), r[0], left, out);
      }
    }
    catch (Slow e) {
      AiCuts.note("검색 시간", name + " 은 정규식이 너무 오래 걸려 여러 줄로 찾기를 그만둠");
    }
    out.sort(Comparator.comparingInt(x -> x[0]));
    return out;
  }

  /** 쿼리 · 메서드들과 그 사이의 문장들. */
  private static List<int[]> regions(String text) {
    List<int[]> out = new ArrayList<>();
    int at = 0;
    for (AiMethods.Method m : AiMethods.all(text)) {
      statements(text, at, m.from(), out);
      out.add(new int[] {m.from(), m.to()});
      at = Math.max(at, m.to());
    }
    statements(text, at, text.length(), out);
    return out;
  }

  private static void statements(String text, int from, int to, List<int[]> out) {
    for (int at = from; at < to; ) {
      int end = text.indexOf(';', at);
      end = end < 0 || end >= to ? to : end + 1;
      out.add(new int[] {at, end});
      at = end;
    }
  }

  private boolean in(String low) {
    for (String w : must) if (!low.contains(w)) return false;
    return true;
  }

  private void find(String body, int base, long[] left, List<int[]> out) {
    Matcher m = pattern.matcher(new Counted(body, left));
    for (int at = 0; at < body.length() && m.find(at); ) {
      int from = m.start();
      int to = m.end();
      // 「(SELECT … (SELECT … FROM A」 는 안쪽 것이 찾던 것이다. 같은 끝까지 더 짧게 맞는 시작을 찾는다.
      Matcher inner = pattern.matcher(new Counted(body, left));
      for (int n = 0; n < TIGHTER && from + 1 < to && inner.region(from + 1, to).find() && inner.end() == to; n++) from = inner.start();
      if (body.substring(from, to).indexOf('\n') >= 0) out.add(new int[] {base + from, base + to});
      at = Math.max(to, at + 1);
    }
  }

  private static final class Slow extends RuntimeException {
    Slow() { super(null, null, false, false); }
  }

  /** 읽은 글자 수를 세다가 한도를 넘으면 멈추는 글. */
  private record Counted(CharSequence text, long[] left) implements CharSequence {
    @Override public char charAt(int k) {
      if (--left[0] < 0) throw new Slow();
      return text.charAt(k);
    }
    @Override public int length() { return text.length(); }
    @Override public CharSequence subSequence(int from, int to) { return new Counted(text.subSequence(from, to), left); }
    @Override public String toString() { return text.toString(); }
  }
}
