package ei.db.ai;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedDeque;

/**
 * Moa 가 고르고 · 자르고 · 가리고 · 건너뛴 것의 기록. 답이 틀렸을 때 어느 규칙이 무엇을 뺐는지 본다.
 * 찾는 코드가 그 자리에서 한 줄씩 적고, 대화 창이 주고받은 글을 기록 파일에 쓸 때 같이 꺼내 쓴다.
 */
public final class AiCuts {
  private AiCuts() {}

  /** 꺼내 가는 곳이 없을 때(따로 띄운 프로그램) 쌓아 두는 줄 수. 넘으면 옛것부터 버린다. */
  private static final int MOST = 2_000;
  private static final ConcurrentLinkedDeque<String> LINES = new ConcurrentLinkedDeque<>();

  /** rule: 어느 규칙(한도와 함께), what: 무엇을 뺐는가 · 몇 개가 남았는가. */
  public static void note(String rule, String what) {
    LINES.add("[" + rule + "] " + what.replaceAll("\\s*\\R\\s*", " ").strip());
    while (LINES.size() > MOST) LINES.poll();
  }

  /** all 의 앞에서 limit 개. 넘친 것은 이름을 적어 둔다. */
  public static <T> List<T> first(List<T> all, int limit, String rule) {
    if (all.size() <= limit) return all;
    left(rule + " " + limit + "개", all.subList(limit, all.size()));
    return List.copyOf(all.subList(0, limit));
  }

  /** 뺀 것들을 이름으로 적는다. 뺀 것이 없으면 적지 않는다. */
  public static void left(String rule, Collection<?> names) {
    if (names.isEmpty()) return;
    List<String> out = new ArrayList<>();
    for (Object n : names) out.add(String.valueOf(n));
    note(rule, "뺀 것 " + out.size() + "개: " + String.join(", ", out));
  }

  /** 쌓인 줄을 모두 꺼낸다. */
  public static List<String> drain() {
    List<String> out = new ArrayList<>();
    for (String l = LINES.poll(); l != null; l = LINES.poll()) out.add(l);
    return out;
  }
}
