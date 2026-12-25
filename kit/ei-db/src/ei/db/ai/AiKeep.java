package ei.db.ai;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** 엔진에 보낸 소스 가운데, 자리가 모자라면 뺄 수 있는 것들. 덜 중요한 것부터 빼고 AI 가 파일을 이어서 읽게 한다. IntelliJ 클래스를 쓰지 않는다. */
public final class AiKeep {
  /** 뺄 수 있는 글 하나. at 은 든 글의 차례, keys 는 다시 보낼 수 있게 「이미 보낸 것」 에서 지울 이름들. */
  private record Block(int at, String name, String text, Set<String> keys) {}

  private final List<Block> blocks = new ArrayList<>();

  /** 처음 질문의 차례. 처음 질문에 붙인 것은 이어 보낸 것이 없어도 뺀다. */
  private final int first;

  public AiKeep(int first) { this.first = first; }

  /** 먼저 넣은 것을 먼저 뺀다. */
  public void add(int at, String name, String text, Set<String> keys) { blocks.add(new Block(at, name, text, Set.copyOf(keys))); }

  /** want 글자가 넘게 비울 때까지 빼고 already 에서도 지운다. 마지막으로 보낸 글은 아직 읽는 중이라 남긴다. 뺀 글자 수를 돌려준다. */
  public int free(List<AiChat.Message> msgs, Set<String> already, int want) {
    int freed = 0;
    int last = -1;
    for (Block b : blocks) last = Math.max(last, b.at());
    for (int k = 0; k < blocks.size() && freed < want; ) {
      Block b = blocks.get(k);
      if (b.at() == last && b.at() > first) {
        k++;
        continue;
      }
      blocks.remove(k);
      AiChat.Message m = msgs.get(b.at());
      int from = m.content().indexOf(b.text());
      if (from < 0) continue;
      String left = "[" + b.name() + "] 읽은 뒤 자리를 비우려고 뺐다. 적어 둔 「메모:」 를 쓰고, 다시 봐야 하면 「필요:」 로 달라고 한다.\n\n";
      if (left.length() >= b.text().length()) continue;
      msgs.set(b.at(), new AiChat.Message(m.role(), m.content().substring(0, from) + left + m.content().substring(from + b.text().length()), m.images()));
      already.removeAll(b.keys());
      freed += b.text().length() - left.length();
    }
    return freed;
  }
}
