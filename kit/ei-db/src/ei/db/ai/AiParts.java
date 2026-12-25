package ei.db.ai;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** 질문에 붙이는 파일들을 한 번에 보낼 글 길이 안에 맞춘다. 질문한 파일을 먼저 채우고 나머지를 줄인다. */
public final class AiParts {
  private AiParts() {}

  /** 통째로 보내는 파일 하나의 글 길이(글자). 「전체 소스 보여줘」 는 받은 만큼 답으로 다시 써야 해 엔진 글 칸(64k 토큰)의 셋 중 하나쯤. */
  public static final int WHOLE_LIMIT = 60_000;
  /** 앞 대화 · 질문 · 붙이는 파일을 더한 글 길이(글자). 나머지는 답을 쓸 자리. */
  public static final int TOTAL_LIMIT = 120_000;
  /** 앞 대화로 다시 보내는 글 길이(글자). */
  public static final int HISTORY_LIMIT = 40_000;
  /** 남은 자리가 이보다 적으면(글자) 그 파일은 보내지 않는다. */
  private static final int MIN = 500;

  /** 파일 한도를 이만큼까지 넘으면 통째로 보낸다. */
  private static final double SLACK = 1.2;

  /** 채우는 차례. */
  public enum Rank { ASKED, CURRENT, OTHER }

  /** 붙일 파일 하나: 머리글 · 알림에 쓰는 이름 · 글 · 이 파일의 한도(글자). */
  public record Part(String head, String name, String text, int limit, Rank rank) {}

  /** 붙일 글(없으면 빈 글)과 일부만 · 못 보낸 파일(이름과 보낸 글자 수). */
  public record Fitted(String text, List<String> cut) {}

  /** asked: 질문에 나온 이름(소문자). 한도를 넘는 파일은 그 이름의 메서드를 골라 보내고, 없으면 앞부분을 보낸다. */
  public static Fitted fit(List<Part> parts, Set<String> asked, int room) {
    List<Integer> order = new ArrayList<>();
    for (int k = 0; k < parts.size(); k++) order.add(k);
    order.sort(Comparator.comparing(k -> parts.get(k).rank()));
    String[] sent = new String[parts.size()];
    int left = room;
    for (int k : order) {
      Part p = parts.get(k);
      int limit = Math.min(p.limit(), left);
      if (p.text().length() > limit && limit < MIN) continue;
      // 조금 넘는 파일은 자르지 않는다. 줄임 표시를 붙이면 줄어들지도 않는다.
      if (p.text().length() <= left && whole(p.text(), p.limit())) limit = p.text().length();
      // 클래스 이름은 생성자 이름이기도 하다. 파일을 부른 말이지 메서드를 부른 말이 아니다.
      Set<String> methods = new HashSet<>(asked);
      methods.remove(p.name().replaceFirst("\\..*", "").toLowerCase(Locale.ROOT));
      sent[k] = shorten(p.text(), methods, limit);
      left -= sent[k].length();
    }
    StringBuilder b = new StringBuilder();
    List<String> cut = new ArrayList<>();
    for (int k = 0; k < sent.length; k++) {
      Part p = parts.get(k);
      if (sent[k] != null) b.append(p.head()).append('\n').append(sent[k]).append("\n\n");
      if (!p.text().equals(sent[k])) cut.add(String.format("%s (%,d / %,d자)", p.name(), sent[k] == null ? 0 : Math.min(sent[k].length(), p.text().length()), p.text().length()));
    }
    return new Fitted(b.toString(), cut);
  }

  /** 자리가 있으면 통째로 보내는 파일인가. */
  public static boolean whole(String text, int limit) { return text.length() <= limit * SLACK; }

  /** limit 글자가 넘으면 asked(소문자 이름)의 메서드 · 쿼리를 골라 보인다. 그런 것이 없으면 앞부분만. */
  public static String shorten(String text, Set<String> asked, int limit) {
    if (text.length() <= limit) return text;
    String picked = AiMethods.pick(text, asked, limit);
    return picked != null ? picked : text.substring(0, limit) + "\n…(길어서 " + (text.length() - limit) + "자 줄임)";
  }

  /** asked(소문자 이름)의 메서드 · 쿼리와 그것이 부르는 것만. 그런 것이 없으면 null. */
  public static String pick(String text, Set<String> asked, int limit) { return AiMethods.pick(text, asked, limit); }

  /** 앞 대화에서 HISTORY_LIMIT 에 드는 뒤쪽 것(질문 · 답 짝으로). */
  public static List<AiChat.Message> recent(List<AiChat.Message> history) {
    int used = 0;
    int from = history.size();
    while (from >= 2) {
      used += history.get(from - 1).content().length() + history.get(from - 2).content().length();
      if (used > HISTORY_LIMIT) break;
      from -= 2;
    }
    return List.copyOf(history.subList(from, history.size()));
  }

  /** 이번 질문에 이름이 없으면 앞에서 이름을 부른 가장 가까운 질문, 있으면 이번 질문. */
  public static String naming(String question, List<AiChat.Message> history) {
    if (!AiSource.names(question).isEmpty()) return question;
    for (int k = history.size() - 1; k >= 0; k--) {
      AiChat.Message m = history.get(k);
      if (m.role().equals("user") && !AiSource.names(m.content()).isEmpty()) return m.content();
    }
    return question;
  }
}
