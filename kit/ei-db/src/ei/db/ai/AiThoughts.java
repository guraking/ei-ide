package ei.db.ai;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 질문 하나에 답하는 동안 AI 가 생각한 글. 소스를 더 받고 이어 답할 때 처음부터 다시 생각하지 않게 같이 보낸다. IntelliJ 클래스를 쓰지 않는다. */
public final class AiThoughts {
  /** 생각 글은 우리말이 많아 소스보다 토큰을 더 쓴다. 남은 자리의 이만큼만 채운다. */
  private static final double SHARE = 0.6;

  private final AiParts.Room room;
  private final Map<String, String> byAnswer = new HashMap<>();

  public AiThoughts(AiParts.Room room) { this.room = room; }

  /** 그 답을 쓰기 전에 생각한 글. */
  public void put(String answer, CharSequence thought) {
    if (!answer.isBlank() && !thought.toString().isBlank()) byAnswer.put(answer, thought.toString());
  }

  /** 대화에 붙는 생각 글의 길이(글자). */
  public int length(List<AiChat.Message> messages) {
    int out = 0;
    for (AiChat.Message m : with(messages)) out += m.thought().length();
    return out;
  }

  /** 답마다 생각한 글을 붙인 대화. 자리가 모자라면 오래된 것부터 뺀다. */
  public List<AiChat.Message> with(List<AiChat.Message> messages) {
    List<AiChat.Message> out = new ArrayList<>(messages);
    int left = (int)(room.left(messages) * SHARE);
    for (int k = out.size() - 1; k >= 0; k--) {
      AiChat.Message m = out.get(k);
      String thought = m.role().equals("assistant") ? byAnswer.get(m.content()) : null;
      if (thought == null) continue;
      left -= thought.length();
      if (left < 0) break;
      out.set(k, m.thought(thought));
    }
    return out;
  }
}
