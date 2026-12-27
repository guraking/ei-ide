package ei.db.ai;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 점검: 자리가 모자랄 때 오래된 소스를 빼는 것(main 으로 돌린다). */
public final class AiKeepCheck {
  private static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }

  public static void main(String[] args) {
    String a = "[A]\n" + "a".repeat(1_000) + "\n\n";
    String b = "[B]\n" + "b".repeat(1_000) + "\n\n";
    String c = "[보낸 소스] " + "c".repeat(1_000);
    String d = "[보낸 소스] " + "d".repeat(1_000);
    List<AiChat.Message> msgs = new ArrayList<>(List.of(AiChat.Message.system("s"), AiChat.Message.user(a + b + "[질문] q", List.of("그림")),
                                                        AiChat.Message.assistant("필요: C"), AiChat.Message.user(c), AiChat.Message.assistant("필요: D"), AiChat.Message.user(d)));
    Set<String> already = new HashSet<>(Set.of("w/A.java", "w/B.java", "C\0c", "D\0d"));
    AiKeep keep = new AiKeep(1);
    keep.add(1, "B", b, Set.of("w/B.java"));
    keep.add(1, "A", a, Set.of("w/A.java"));
    keep.add(3, "C", c, Set.of("C\0c"));
    keep.add(5, "D", d, Set.of("D\0d"));
    check(keep.free(msgs, already, 500) > 500, "하나를 뺀다");
    check(msgs.get(1).content().startsWith(a) && !msgs.get(1).content().contains("bbb") && msgs.get(1).content().endsWith("[질문] q"), "먼저 넣은 B 만 빠진다");
    check(msgs.get(1).images().equals(List.of("그림")), "그림은 남는다");
    check(already.equals(Set.of("w/A.java", "C\0c", "D\0d")), "뺀 것은 다시 달라고 할 수 있다");
    int freed = keep.free(msgs, already, 1_000_000);
    check(freed > 1_500 && freed < 2_000, "A 와 C 를 뺀다: " + freed);
    check(msgs.get(5).content().equals(d) && already.equals(Set.of("D\0d")), "방금 보낸 것은 남는다");
    check(keep.free(msgs, already, 1_000) == 0, "더 뺄 것이 없다");
    AiKeep one = new AiKeep(0);
    List<AiChat.Message> first = new ArrayList<>(List.of(AiChat.Message.user(a + "q")));
    one.add(0, "A", a, Set.of());
    check(one.free(first, already, 10) > 900, "처음 질문에 붙인 것뿐이면 그것을 뺀다");
    // 뺀 파일을 다시 달라고 해 보낸 것은 남기고 다른 것을 뺀다.
    AiKeep twice = new AiKeep(0);
    String e = "[보낸 소스] " + "e".repeat(1_000);
    String f = "[보낸 소스] " + "f".repeat(1_000);
    List<AiChat.Message> talk = new ArrayList<>(List.of(AiChat.Message.user(a + "q"), AiChat.Message.user(e), AiChat.Message.user(f), AiChat.Message.user(d)));
    Set<String> had = new HashSet<>(Set.of("w/A.java"));
    twice.add(0, "A", a, Set.of("w/A.java"));
    check(twice.free(talk, had, 10) > 900, "A 를 뺀다");
    twice.add(1, "A", e, Set.of("w/A.java\0e", "w/A.java (1~20줄)"));
    twice.add(2, "F", f, Set.of("w/F.java\0f"));
    twice.add(3, "D", d, Set.of("w/D.java\0d"));
    check(twice.free(talk, had, 1_000_000) > 900 && talk.get(1).content().equals(e) && !talk.get(2).content().equals(f) && talk.get(3).content().equals(d), "다시 보낸 A 와 방금 보낸 D 는 남고 F 를 뺀다");
    System.out.println("AiKeepCheck ok");
  }
}
