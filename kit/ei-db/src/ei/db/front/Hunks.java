package ei.db.front;

import ei.db.ai.AiLinks;

import java.util.ArrayList;
import java.util.List;

/** 고친 파일에서 바뀐 곳들: 메서드 이름 · 줄 번호 · 지금 코드 · 바뀔 코드. IntelliJ 클래스를 쓰지 않는다. */
public final class Hunks {
  private Hunks() {}

  /** 바뀐 곳 하나. method 는 그 자리의 메서드 · 쿼리(없으면 빈 글), line 은 지금 파일의 줄(1부터). whole 이면 앞뒤 줄이 아니라 완성된 쿼리다. */
  public record Hunk(String method, int line, Side before, Side after, boolean whole) {
    Hunk(String method, int line, Side before, Side after) { this(method, line, before, after, false); }
  }

  /** 앞뒤 줄을 붙인 코드. [from, to) 는 그 안에서 바뀐 줄(0부터, 바뀐 줄이 없는 쪽이면 from == to). */
  public record Side(String text, int from, int to) {}

  /** before 에서 after 로 바뀐 줄 묶음: [fromA, toA) 가 [fromB, toB) 로. 줄은 0부터. */
  public record Change(int fromA, int toA, int fromB, int toB) {}

  /** 바뀐 줄의 앞뒤로 같이 보이는 줄 수. 이만큼 가까운 묶음은 하나로 잇는다. */
  private static final int AROUND = 2;

  /** changes 는 앞에서부터. */
  public static List<Hunk> of(String before, String after, List<Change> changes) {
    String[] a = before.split("\n", -1);
    String[] b = after.split("\n", -1);
    List<Change> joined = new ArrayList<>();
    for (Change c : changes) {
      Change last = joined.isEmpty() ? null : joined.get(joined.size() - 1);
      if (last != null && c.fromA() - last.toA() <= 2 * AROUND) joined.set(joined.size() - 1, new Change(last.fromA(), c.toA(), last.fromB(), c.toB()));
      else joined.add(c);
    }
    List<Hunk> out = new ArrayList<>();
    for (Change c : joined) {
      if (blank(a, c.fromA(), c.toA()) && blank(b, c.fromB(), c.toB())) continue;
      int line = Math.min(c.fromA(), a.length - 1) + 1;
      String method = before.isEmpty() ? "" : AiLinks.method(before, AiLinks.offset(before, line));
      // 새로 더한 메서드는 바뀔 글에서 이름을 찾는다.
      if (method.isEmpty()) method = AiLinks.method(after, AiLinks.offset(after, Math.min(first(b, c.fromB(), c.toB()), b.length - 1) + 1));
      out.add(new Hunk(method, line, code(a, c.fromA(), c.toA()), code(b, c.fromB(), c.toB())));
    }
    return out;
  }

  private static int first(String[] lines, int from, int to) {
    for (int k = from; k < to; k++) if (!lines[k].isBlank()) return k;
    return from;
  }

  private static boolean blank(String[] lines, int from, int to) {
    for (int k = from; k < to; k++) if (!lines[k].isBlank()) return false;
    return true;
  }

  /** 바뀐 줄과 앞뒤 AROUND 줄. 같은 들여쓰기만큼 당긴다. */
  private static Side code(String[] lines, int from, int to) {
    int start = Math.max(0, from - AROUND);
    int end = Math.min(lines.length, to + AROUND);
    while (start < from && lines[start].isBlank()) start++;
    while (end > to && lines[end - 1].isBlank()) end--;
    int indent = Integer.MAX_VALUE;
    for (int k = start; k < end; k++) if (!lines[k].isBlank()) indent = Math.min(indent, lines[k].length() - lines[k].stripLeading().length());
    StringBuilder b = new StringBuilder();
    for (int k = start; k < end; k++) b.append(lines[k].length() >= indent ? lines[k].substring(indent) : "").append('\n');
    return new Side(b.toString().stripTrailing(), from - start, to - start);
  }
}
