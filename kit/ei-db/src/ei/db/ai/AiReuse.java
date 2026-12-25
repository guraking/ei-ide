package ei.db.ai;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** 앞 질문에 붙여 보낸 소스를 대화에 그대로 두고, 이번에는 바뀐 파일만 붙인다. 엔진은 앞에서부터 같은 글을 다시 읽지 않는다. IntelliJ 클래스를 쓰지 않는다. */
public final class AiReuse {
  private AiReuse() {}

  /** 앞 대화에 있는 소스 하나: before 의 차례와 글. */
  public record Place(int at, String text) {}

  /** before: 소스가 든 앞 대화, text: 이번에 붙일 글, places: 다시 쓰는 파일(blocks 의 글) → 있는 곳. */
  public record Result(List<AiChat.Message> before, String text, Map<String, Place> places) {}

  /**
   * sent 는 앞 질문을 보낸 그대로의 글(없으면 null), blocks 는 text 에 든 파일들({@link AiParts#blocks}).
   * 앞에 보낸 글의 반도 다시 쓰지 못하거나 더한 글이 room 글자를 넘으면 null: 앞 소스는 빼고 다 새로 보낸다.
   */
  public static @Nullable Result of(List<AiChat.Message> before, Function<AiChat.Message, String> sent, String text, List<String> blocks, int room) {
    List<AiChat.Message> all = new ArrayList<>();
    int old = 0;
    int total = 0;
    for (AiChat.Message m : before) {
      String s = sent.apply(m);
      if (s != null) old += s.length();
      all.add(s == null ? m : m.content(s));
      total += all.get(all.size() - 1).content().length();
    }
    if (old == 0) return null;
    Map<String, Place> places = new HashMap<>();
    StringBuilder same = new StringBuilder();
    String left = text;
    int used = 0;
    for (String b : blocks) {
      int line = b.indexOf('\n');
      String body = b.substring(line + 1);
      int at = body.isBlank() ? -1 : last(all, before, sent, name(b.substring(0, line)), body);
      if (at < 0) continue;
      places.put(b, new Place(at, body));
      used += body.length();
      same.append("- ").append(b, 0, line).append('\n');
      left = left.replace(b, "");
    }
    if (used * 2 < old || total + left.length() > room) return null;
    return new Result(all, "[앞에서 보낸 소스] 아래 파일은 위 대화에 붙인 글이 지금 소스 그대로다. 그것을 보고 답하고 다시 달라고 하지 않는다.\n" + same
                           + (places.size() < blocks.size() ? "여기에 새로 붙인 파일이 위 대화에도 있으면 위의 글은 고치기 전 것이다. 여기 붙인 글이 지금 소스다.\n" : "") + "\n" + left, places);
  }

  /** 이 파일을 같은 글로 보낸 마지막 질문의 차례. 없으면 -1. */
  private static int last(List<AiChat.Message> all, List<AiChat.Message> before, Function<AiChat.Message, String> sent, String name, String body) {
    for (int k = all.size() - 1; k >= 0; k--) {
      if (sent.apply(before.get(k)) == null) continue;
      String s = all.get(k).content();
      for (int at = s.indexOf("\n" + body); at >= 0; at = s.indexOf("\n" + body, at + 1)) if (s.substring(s.lastIndexOf('\n', at - 1) + 1, at).contains(name + "]")) return k;
    }
    return -1;
  }

  /** 머리글의 파일 이름. 폴더는 뺀다. */
  private static String name(String head) {
    int end = head.indexOf(']');
    String in = end < 0 ? head : head.substring(0, end);
    return in.substring(Math.max(in.lastIndexOf('/'), in.lastIndexOf(' ')) + 1);
  }
}
