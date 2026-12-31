package ei.db.ai;

import ei.db.mybatis.AnswerWhole;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * AI 대화를 창 없이 여러 차례 돌려 보는 대본. 켜져 있는 엔진과 창이 쓰는 지시문 · 도구 · 차례를 그대로 쓴다.
 * java -cp ei-db.jar;runner.jar ei.db.ai.AiMemoRun 프로젝트폴더 작업폴더 [생각 단계]
 * 작업폴더에 1.txt(질문), 2.txt(답) … 을 넣으면 1-답.md 처럼 답을 쓴다. 정리는 작업폴더\정리 에, 주고받은 글은 기록.log 에 남는다. 「끝.txt」 를 넣으면 끝난다.
 */
public final class AiMemoRun {
  private static final long WAIT = 1000;

  public static void main(String[] args) throws Exception {
    Path work = Files.createDirectories(Path.of(args[1]).toAbsolutePath());
    String effort = args.length > 2 ? args[2] : "high";
    AiEngine.Running engine = AiEngine.running().orElseThrow(() -> new IOException("켜져 있는 엔진이 없다"));
    int context = AiEngine.context(engine.port());
    AiSource source = new AiSource(List.of(Path.of(args[0]).toAbsolutePath()));
    source.refresh(() -> false, x -> {});
    say("모델 " + engine.model() + " · 길이 " + context + " · 생각 " + effort + " · 파일 " + source.all().size() + "개");
    String system = AiMd.SYSTEM + AiPrompt.sqlStyle(null) + "- 지금 답하는 모델은 " + AiEngine.shortName(engine.model()) + " 이다.";
    AtomicBoolean stop = new AtomicBoolean();
    List<AiChat.Message> live = new ArrayList<>();
    AiMemo.Paper paper = null;
    for (int n = 1; ; n++) {
      Path asked = work.resolve(n + ".txt");
      while (!Files.exists(asked)) {
        if (Files.exists(work.resolve("끝.txt"))) return;
        Thread.sleep(WAIT);
      }
      Thread.sleep(WAIT);
      String question = Files.readString(asked).replace("\uFEFF", "").strip();
      long from = System.currentTimeMillis();
      AiMemo.Paper was = paper;
      if (paper != null) paper = paper.fresh();
      AiMd.Go go = AiMd.go(question, paper != null && paper.done());
      if (paper != null && AiMd.alone(question) && (go == AiMd.Go.HOLD || go == AiMd.Go.UNSURE)) {
        write(work, n, "(AI 를 부르지 않음: " + go + ")", from);
        continue;
      }
      boolean code = paper != null && go == AiMd.Go.GO;
      boolean wants = AiMemo.wants(question, paper);
      AiTools tools = new AiTools(source.all(), Map.of(), null, context, stop::get);
      List<AiChat.Message> msgs = new ArrayList<>();
      msgs.add(AiChat.Message.system(system));
      msgs.addAll(live);
      String text = (paper == was || go == AiMd.Go.GO ? "" : AiMd.edited(paper.md())) + question;
      if (code && !AiMd.agreed(paper.md(), question).equals(paper.md())) paper = AiMemo.saved(paper, AiMd.agreed(paper.md(), question), question, work.resolve("정리"), LocalDate.now());
      if (code) text += AiMd.go(paper.md()) + AnswerWhole.CHANGE;
      else if ((paper == null || paper.done()) && !wants) text += AiPrompt.EXPLAIN;
      msgs.add(AiChat.Message.user(text));
      AiMemo line = new AiMemo(engine.port(), effort, context, tools, stop, view(work), msgs);
      StringBuilder out = new StringBuilder();
      try {
        if (code) {
          out.append(line.code(paper.md()).text());
          List<String> left = AiMemo.left(paper.md(), out.toString());
          if (!left.isEmpty()) out.append("\n\n[알림] 정리에 있는데 코드가 없는 파일: ").append(String.join(", ", left));
          paper = paper.finished();
        }
        else {
          AiMemo.Settled s = line.settle(question, wants, paper);
          out.append(s.said().text());
          if (s.md() != null) {
            paper = AiMemo.saved(paper, s.md(), question, work.resolve("정리"), LocalDate.now());
            out.append("\n\n[남은 질문 ").append(AiMd.questions(s.md())).append("개 · ").append(paper.file()).append("]");
          }
          for (String one : s.notices()) out.append("\n\n[알림] ").append(one);
        }
        live = new ArrayList<>(line.msgs().subList(1, line.msgs().size()));
      }
      catch (IOException e) {
        out.append("\n\n[실패] ").append(AiChat.why(e));
      }
      out.append("\n\n[읽은 파일 ").append(line.files().size()).append("개]");
      for (Path p : line.files()) out.append("\n- ").append(source.relative(p));
      write(work, n, out.toString(), from);
    }
  }

  private static void write(Path work, int n, String text, long from) throws IOException {
    long took = (System.currentTimeMillis() - from) / 1000;
    Files.writeString(work.resolve(n + "-답.md"), text + "\n\n[" + took + "초]\n");
    say(n + "번 답: " + took + "초");
  }

  private static AiMemo.View view(Path work) {
    return new AiMemo.View() {
      @Override public void piece(AiChat.Piece piece) {}
      @Override public void read(int percent) {}
      @Override public void timings(Object timings, List<AiChat.Message> sent) {}
      @Override public void found(List<String> labels) { say(String.join(" ", labels)); }
      @Override public void again(String why) { say(why); }

      @Override
      public void traced(String what, String sent, String received) {
        String cuts = String.join("\n", AiCuts.drain());
        try {
          Files.writeString(work.resolve("기록.log"), "\n===== " + LocalTime.now().withNano(0) + " " + what + (cuts.isEmpty() ? "" : "\n----- Moa 가 정한 것\n" + cuts) + "\n----- 보냄\n" + sent + "\n----- 받음\n" + received + "\n",
                            StandardCharsets.UTF_8, java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
        }
        catch (IOException e) {
          say("기록 실패: " + e);
        }
      }
    };
  }

  private static void say(String text) { System.out.println(LocalTime.now().withNano(0) + " " + text); }
}
