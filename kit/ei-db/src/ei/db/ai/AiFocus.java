package ei.db.ai;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 통째로 보낼 자리가 없는 파일에서 질문이 말한 줄 둘레를 고른다. IntelliJ 클래스를 쓰지 않는다. */
final class AiFocus {
  private AiFocus() {}

  /** 맞은 줄의 앞뒤로 같이 보내는 줄 수. */
  private static final int AROUND = 12;
  /** 파일에 이보다 여러 줄 나오는 말은 자리를 고르지 못한다. */
  private static final int COMMON = 40;
  /** 「…(줄 a~b 줄임)」 이 쓰는 길이(글자). */
  private static final int GAP = 30;
  private static final Pattern NUMBER = Pattern.compile("(?<![\\w.])\\d{2,}(?![\\w.]\\d)");
  private static final Pattern HANGUL = Pattern.compile("[가-힣]{2,}");
  private static final Pattern JOSA = Pattern.compile("(?<=[가-힣]{2})(?:에서는|에서|으로|에는|까지|부터|처럼|하고|[이가을를은는의에도로만과와])$");

  /** name 파일을 말한 문단(없으면 질문 전체)의 이름 · 숫자 · 낱말이 나오는 줄 둘레를 limit 글자까지, 파일 차례로. 나오는 것이 없으면 null. */
  static String pick(String text, String name, String question, int limit) {
    if (question.isEmpty()) return null;
    Set<String> terms = terms(name, question);
    String[] lines = text.split("\n", -1);
    double[] score = new double[lines.length];
    Map<String, List<Integer>> at = new HashMap<>();
    for (int k = 0; k < lines.length; k++) {
      String low = lines[k].toLowerCase(Locale.ROOT);
      for (String t : terms) if (has(low, t)) at.computeIfAbsent(t, x -> new ArrayList<>()).add(k);
    }
    for (List<Integer> in : at.values()) if (in.size() <= COMMON) for (int k : in) score[k] += 1.0 / in.size();
    Integer[] order = new Integer[lines.length];
    for (int k = 0; k < order.length; k++) order[k] = k;
    Arrays.sort(order, Comparator.comparingDouble((Integer k) -> -score[k]));
    BitSet kept = new BitSet();
    int used = 0;
    for (int k : order) {
      if (score[k] == 0) break;
      int from = Math.max(0, k - AROUND);
      int to = Math.min(lines.length - 1, k + AROUND);
      int more = 2 * GAP;
      for (int n = from; n <= to; n++) if (!kept.get(n)) more += lines[n].length() + 1;
      if (used + more > limit) continue;
      kept.set(from, to + 1);
      used += more;
    }
    if (kept.isEmpty()) return null;
    StringBuilder b = new StringBuilder();
    int next = 0;
    for (int from = kept.nextSetBit(0); from >= 0; from = kept.nextSetBit(next)) {
      gap(b, next, from);
      next = kept.nextClearBit(from);
      for (int n = from; n < next; n++) b.append(lines[n]).append('\n');
    }
    gap(b, next, lines.length);
    return b.toString();
  }

  private static void gap(StringBuilder b, int from, int to) {
    if (from < to) b.append("…(줄 ").append(from + 1).append('~').append(to).append(" 줄임)\n");
  }

  private static boolean has(String line, String term) {
    for (int at = line.indexOf(term); at >= 0; at = line.indexOf(term, at + 1)) {
      if (HANGUL.matcher(term).lookingAt()) return true;
      int end = at + term.length();
      if ((at == 0 || !Character.isJavaIdentifierPart(line.charAt(at - 1))) && (end == line.length() || !Character.isJavaIdentifierPart(line.charAt(end)))) return true;
    }
    return false;
  }

  private static Set<String> terms(String name, String question) {
    String base = name.replaceFirst("\\..*", "").toLowerCase(Locale.ROOT);
    List<String> blocks = new ArrayList<>();
    for (String b : AiMention.blocks(question)) if (b.toLowerCase(Locale.ROOT).contains(base)) blocks.add(b);
    if (blocks.isEmpty()) blocks.add(question);
    Set<String> out = new LinkedHashSet<>();
    Set<String> files = new HashSet<>();
    for (String b : blocks) {
      for (AiMention.Mention f : AiMention.of(b).files()) files.add(f.name().toLowerCase(Locale.ROOT).replaceFirst("\\..*", ""));
      Matcher m = AiMention.NAME.matcher(b);
      while (m.find()) if (AiSource.askable(m.group())) out.add(m.group().toLowerCase(Locale.ROOT));
      m = NUMBER.matcher(b);
      while (m.find()) out.add(m.group());
      m = HANGUL.matcher(b);
      while (m.find()) out.add(JOSA.matcher(m.group()).replaceFirst(""));
    }
    out.removeAll(files);
    return out;
  }
}
