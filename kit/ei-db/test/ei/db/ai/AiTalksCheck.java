package ei.db.ai;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 대화를 남기고 다시 읽는 것의 점검. main 으로 돌린다. */
public final class AiTalksCheck {
  private static void same(Object want, Object got) {
    if (!java.util.Objects.equals(want, got)) throw new AssertionError("기대: " + want + "\n실제: " + got);
  }

  public static void main(String[] args) throws Exception {
    Map<String, Object> odd = new HashMap<>();
    odd.put("none", null);
    odd.put("글 \"따옴표\"", Arrays.asList(1.0, -2.5, true, null, "\u0001줄\n바꿈\\", List.of(), Map.of()));
    same(odd, Json.parse(Json.write(odd)));
    same("{\"a\":3}", Json.write(Map.of("a", 3)));

    AiChat.Call call = new AiChat.Call("1", "read", Map.of("file", "A.java", "from", 3.0), "{\"file\":\"A.java\",\"from\":3}");
    AiChat.Call bad = new AiChat.Call("2", "read", null, "{}");
    List<AiChat.Message> live = List.of(AiChat.Message.user("질문"), AiChat.Message.answer(new AiChat.Answer("", "생각", List.of(call, bad))), AiChat.Message.result(call, "1| class A {}"),
                                        AiChat.Message.result(bad, "인자를 읽지 못했다"), AiChat.Message.more("이어서"), AiChat.Message.assistant("답"));
    List<AiChat.Message> shown = List.of(AiChat.Message.user("재고 화면: 저장이 안 됨?\n둘째 줄"), AiChat.Message.assistant("답\n```java\nint a;\n```"));
    Path dir = Files.createTempDirectory("talks");
    Path a = dir.resolve("A.java");
    AiMemo.Paper paper = new AiMemo.Paper("# 정리\n", dir.resolve("정리.md"), "# 정리\n원문", "요청", true);
    AiTalks.Made made = new AiTalks.Made(List.of(new AiTalks.Edit("/p/A.java", "/p/A.java", false, false, true, "a\r\n", "b"), new AiTalks.Edit("/p/B.java", "/p/A.java", true, true, false, "", "새 파일")),
                                         1, "남은 글", true, List.of("컴파일"), List.of("에러"), List.of(), List.of("고침"), List.of("볼 것"));
    AiTalks.Talk t = new AiTalks.Talk(shown, live, "요약", 1, paper, "멈춘 정리", Map.of(a, -7), made);
    same(t, AiTalks.read(AiTalks.write(t)));
    AiTalks.Talk bare = new AiTalks.Talk(shown, live, "", 0, null, "", Map.of(), null);
    same(bare, AiTalks.read(AiTalks.write(bare)));

    // 정리 파일을 남기지 못한 대화와 그림이 있는 질문.
    AiTalks.Talk pic = AiTalks.read(AiTalks.write(new AiTalks.Talk(List.of(AiChat.Message.user("봐줘", List.of("data:image/png;base64,AAAA"))), live, "", 0, new AiMemo.Paper("x", null, "", "", false), "", Map.of(), null)));
    same(null, pic.paper().file());
    same(true, pic.shown().get(0).images().isEmpty() && pic.shown().get(0).content().contains("그림 1장"));

    LocalDate day = LocalDate.of(2027, 1, 1);
    Path one = AiTalks.save(dir, day, t, null);
    same("2027-01-01-재고 화면 저장이 안 됨.json", one.getFileName().toString());
    same(one, AiTalks.save(dir, day, bare, one));
    same(bare, AiTalks.open(one));
    Path two = AiTalks.save(dir, day, t, null);
    same("2027-01-01-재고 화면 저장이 안 됨 (2).json", two.getFileName().toString());
    Files.setLastModifiedTime(one, java.nio.file.attribute.FileTime.fromMillis(1_000));
    List<AiMd.Saved> all = AiTalks.list(dir);
    same(List.of(two, one), List.of(all.get(0).file(), all.get(1).file()));
    same("재고 화면 저장이 안 됨", all.get(1).title());
    same(2, all.size());
    // 목록에서 지운 대화를 이어 가면 새로 남긴다.
    Files.delete(one);
    same(true, Files.exists(AiTalks.save(dir, day, t, one)));
    same(List.of(), AiTalks.list(dir.resolve("없는 폴더")));

    List<String> broken = new ArrayList<>(List.of("", "{", "{}", "[]", "{\"shown\":[],\"live\":[]}"));
    for (String b : broken) {
      Path f = Files.writeString(dir.resolve("깨짐.json"), b);
      try {
        AiTalks.open(f);
        throw new AssertionError("읽히면 안 됨: " + b);
      }
      catch (java.io.IOException e) {
        // 읽지 못했다고 알린다.
      }
    }
    System.out.println("AiTalksCheck 통과");
  }
}
