package ei.db.ai;

import java.nio.file.Path;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 앞 질문에 보낸 소스를 다시 쓰는 규칙 점검. */
public final class AiReuseCheck {
  private static final String GRID = "<template>\n  <grid />\n</template>\n" + "// 표\n".repeat(200);
  private static final String API = "export const list = () => get('/list')\n".repeat(30);

  public static void main(String[] args) {
    AiParts.Part grid = part("[현재 파일: Grid.vue]", "/w/order/Grid.vue", GRID);
    AiParts.Part api = part("[이어지는 파일: web/api/order.ts]", "/w/api/order.ts", API);
    AiParts.Fitted f = AiParts.fit(List.of(grid, api), Set.of(), 100_000);
    List<String> blocks = AiParts.blocks(f, List.of());
    eq(String.join("", blocks), f.text());
    eq(AiParts.blocks(f, List.of(grid)).get(0), AiParts.block(grid, true));

    AiChat.Message q = AiChat.Message.user("칼럼 넣어줘");
    AiChat.Message a = AiChat.Message.assistant("넣었습니다");
    Map<AiChat.Message, String> sent = new IdentityHashMap<>();
    List<AiChat.Message> before = List.of(q, a);
    eq(AiReuse.of(before, sent::get, f.text(), blocks, 100_000), null);
    sent.put(q, f.text() + "\n[질문]\n칼럼 넣어줘");

    // 그대로면 다시 붙이지 않는다.
    AiReuse.Result r = AiReuse.of(before, sent::get, f.text() + "[열어 둔 파일] a", blocks, 100_000);
    eq(r.before().get(0).content(), sent.get(q));
    eq(r.before().get(1), a);
    eq(r.text().contains("<grid />") || r.text().contains("export const"), false);
    eq(r.text().contains("- [현재 파일: Grid.vue]\n- [이어지는 파일: web/api/order.ts]\n") && r.text().endsWith("[열어 둔 파일] a"), true);
    eq(r.text().contains("고치기 전 것"), false);
    eq(r.places().get(blocks.get(1)), new AiReuse.Place(0, API + "\n\n"));

    // 앞에 보낸 것이 거의 다 바뀌었으면 새로 보낸다.
    AiParts.Part changed = part("[현재 파일: order.ts]", "/w/api/order.ts", API + "// 새 줄\n");
    AiParts.Part linked = part("[이어지는 파일: web/order/Grid.vue]", "/w/order/Grid.vue", GRID);
    f = AiParts.fit(List.of(changed, linked), Set.of(), 100_000);
    r = AiReuse.of(before, sent::get, f.text(), AiParts.blocks(f, List.of()), 100_000);
    eq(r == null, true);
    // 바뀐 파일과 새 파일만 붙인다. 보고 있는 파일이 바뀌어 머리글이 달라도 같은 파일이다.
    AiParts.Part more = part("[현재 파일: list.ts]", "/w/api/list.ts", "// 새 파일\n");
    AiParts.Part big = part("[이어지는 파일: web/order/Big.vue]", "/w/order/Big.vue", GRID.repeat(3));
    AiParts.Fitted first = AiParts.fit(List.of(big, api), Set.of(), 100_000);
    sent.put(q, first.text() + "\n[질문]\n칼럼 넣어줘");
    f = AiParts.fit(List.of(more, changed, big), Set.of(), 100_000);
    blocks = AiParts.blocks(f, List.of());
    r = AiReuse.of(before, sent::get, f.text(), blocks, 100_000);
    eq(r.text().contains("// 새 줄") && r.text().contains("// 새 파일") && r.text().contains("고치기 전 것"), true);
    eq(r.text().contains("<grid />"), false);
    eq(r.places().keySet(), Set.of(blocks.get(2)));

    // 같은 글이라도 다른 파일이면 쓰지 않는다. 자리가 모자라면 다 새로 보낸다.
    AiParts.Part other = part("[현재 파일: Other.vue]", "/w/order/Other.vue", GRID.repeat(3));
    AiParts.Fitted o = AiParts.fit(List.of(other), Set.of(), 100_000);
    eq(AiReuse.of(before, sent::get, o.text(), AiParts.blocks(o, List.of()), 100_000), null);
    eq(AiReuse.of(before, sent::get, f.text(), blocks, first.text().length()), null);

    // 줄여 보낸 파일도 줄인 모양이 같으면 다시 쓴다.
    AiParts.Part mapper = part("[현재 파일: Big.java]", "/w/Big.java", "class Big {\n" + "  void a() {}\n".repeat(5_000) + "}\n");
    AiParts.Fitted cut = AiParts.fit(List.of(mapper, api), Set.of(), 20_000);
    blocks = AiParts.blocks(cut, List.of());
    eq(cut.whole().contains(mapper.path()), false);
    eq(String.join("", blocks), cut.text());
    sent.put(q, cut.text() + "\n[질문]\n칼럼 넣어줘");
    eq(AiReuse.of(before, sent::get, cut.text(), blocks, 100_000).places().size(), blocks.size());
    System.out.println("AiReuseCheck 통과");
  }

  private static AiParts.Part part(String head, String path, String text) {
    Path p = Path.of(path);
    return new AiParts.Part(head, p.getFileName().toString(), p, text, Set.of(), head.startsWith("[현재") ? AiParts.Rank.CURRENT : AiParts.Rank.FLOW);
  }

  private static void eq(Object is, Object want) {
    if (!java.util.Objects.equals(is, want)) throw new AssertionError("나온 값: " + is + "\n바란 값: " + want);
  }
}
