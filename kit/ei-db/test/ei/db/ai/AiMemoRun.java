package ei.db.ai;

import ei.db.front.AiEdits;
import ei.db.mybatis.AnswerLoss;
import ei.db.mybatis.AnswerWhole;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * AI 대화를 창 없이 여러 차례 돌려 보는 대본. 켜져 있는 엔진과 창이 쓰는 지시문 · 도구 · 차례를 그대로 쓴다.
 * java -cp ei-db.jar;runner.jar;IDE폴더\lib\*;IDE폴더\lib\modules\* ei.db.ai.AiMemoRun 프로젝트폴더 작업폴더 [생각 단계]
 * 작업폴더에 1.txt(질문), 2.txt(답) … 을 넣으면 1-답.md 처럼 답을 쓴다. 정리는 작업폴더\정리 에, 고친 파일은 작업폴더\결과 에, 주고받은 글은 기록.log 에 남는다. 「끝.txt」 를 넣으면 끝난다.
 * 창과 다른 점: 빠지거나 틀린 것은 고친 파일 안에서만 보고, 프로젝트의 메서드 · 테이블과 견주지 않고 컴파일하지 않는다. 묶음 표시 없이 일부만 적은 코드는 넣지 못한 것으로 친다.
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
      if (code) text += AiMd.go(paper.md()) + AnswerWhole.CHANGE + AiMd.STEP;
      else if ((paper == null || paper.done()) && !wants) text += AiPrompt.EXPLAIN;
      msgs.add(AiChat.Message.user(text));
      AiMemo line = new AiMemo(engine.port(), effort, context, tools, stop, view(work), msgs);
      StringBuilder out = new StringBuilder();
      try {
        if (code) {
          Fixing hands = new Fixing(source, tools, line, paper.request() + "\n" + paper.md());
          AiMemo.Coded c = line.code(paper.md(), hands);
          out.append(String.join("\n\n---\n\n", hands.got)).append("\n\n[고친 파일 ").append(hands.now.size()).append("개]");
          for (Map.Entry<Path, String> e : hands.now.entrySet()) {
            Path to = work.resolve("결과").resolve(source.relative(e.getKey()));
            Files.createDirectories(to.getParent());
            Files.writeString(to, e.getValue());
            out.append("\n- ").append(source.relative(e.getKey())).append(Files.exists(e.getKey()) ? "" : " (새 파일)");
          }
          c.left().forEach((file, why) -> out.append("\n\n[알림] 정리에 있는데 고치지 않은 파일: ").append(file).append(why.isBlank() ? "" : " - " + why));
          if (!c.half().isEmpty()) out.append("\n\n[알림] 답이 끊겨 일부만 고쳤을 수 있는 파일: ").append(String.join(", ", c.half()));
          for (String f : hands.lost(String.join("\n", hands.got))) out.append("\n\n[짚은 것] ").append(f);
          for (String f : hands.failed) out.append("\n\n[넣지 못함]\n").append(f);
          if (!c.failed().isEmpty()) out.append("\n\n[실패] ").append(c.failed());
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
      view(work).traced("보인 답", "", out.toString());
      write(work, n, out.toString(), from);
    }
  }

  /** 받은 답을 소스의 사본에 넣는다. */
  private static final class Fixing implements AiMemo.Hands {
    private final AiSource source;
    private final AiTools tools;
    private final AiMemo line;
    private final String talk;
    private final Map<Path, String> now = new LinkedHashMap<>();
    private final List<String> failed = new ArrayList<>();
    private List<String> last = List.of();
    /** 소스에 넣은 답들. */
    private final List<String> got = new ArrayList<>();
    /** AI 에게 고치라고 짚은 것들. 같은 것을 두 번 짚지 않는다. */
    private final Set<String> lost = new LinkedHashSet<>();

    Fixing(AiSource source, AiTools tools, AiMemo line, String talk) {
      this.source = source;
      this.tools = tools;
      this.line = line;
      this.talk = talk;
    }

    @Override
    public AiMemo.Put put(String answer, boolean fix) throws IOException {
      got.add(answer);
      Set<Path> files = new LinkedHashSet<>(now.keySet());
      files.addAll(line.files());
      for (String name : AiLinks.files(answer)) {
        List<Path> found = new ArrayList<>();
        for (Path p : source.all().values()) if (("/" + p.toString().replace('\\', '/')).endsWith("/" + name)) found.add(p);
        if (found.size() == 1) files.addAll(found);
      }
      List<Path> paths = new ArrayList<>();
      List<AnswerWhole.Source> from = new ArrayList<>();
      for (Path p : files) {
        paths.add(p);
        from.add(new AnswerWhole.Source(p.getFileName().toString(), p.toString().replace('\\', '/'), now.containsKey(p) ? now.get(p) : AiSource.read(p), false));
      }
      String text = AiEdits.unnumbered(answer, from.stream().map(AnswerWhole.Source::text).toList());
      Map<Path, String> made = created(text);
      AnswerWhole.Result r = AnswerWhole.of(text, from, talk, Set.copyOf(made.values()));
      List<String> left = new ArrayList<>(r.failed());
      for (int n = 0; n < from.size(); n++) if (r.after().get(n) != null) now.put(paths.get(n), r.after().get(n));
      for (AnswerWhole.Piece p : r.pieces()) {
        if (p.source() < 0 || r.after().get(p.source()) != null || !p.was().stripTrailing().equals(from.get(p.source()).text().stripTrailing())) continue;
        now.put(paths.get(p.source()), p.code().stripTrailing() + "\n");
      }
      List<AnswerWhole.Source> was = new ArrayList<>();
      List<String> is = new ArrayList<>();
      for (int n = 0; n < from.size(); n++) {
        String after = now.get(paths.get(n));
        if (after == null || after.equals(from.get(n).text())) continue;
        was.add(from.get(n));
        is.add(after);
      }
      List<String> wrong = new ArrayList<>();
      for (int n = 0; n < was.size(); n++) for (String l : AnswerWhole.lost(n, was, is, talk + "\n" + answer)) wrong.add(was.get(n).name() + " " + l);
      if (!wrong.isEmpty()) wrong = new ArrayList<>(AnswerLoss.real(wrong, lost(answer), lost));
      wrong.removeIf(l -> !lost.add(l) && !AnswerLoss.broken(l));
      now.putAll(made);
      now.forEach((path, t) -> tools.put(source.relative(path), path, t));
      if (!fix) failed.addAll(last);
      last = left;
      return new AiMemo.Put(new LinkedHashSet<>(now.keySet().stream().map(p -> p.toString().replace('\\', '/')).toList()), left.isEmpty() && wrong.isEmpty() ? "" : AnswerWhole.again(new AnswerWhole.Result("", List.of(), List.of(), wrong, left), from), "");
    }

    /** 고친 파일들이 원본과 견줘 빠뜨린 것들. */
    private List<String> lost(String said) throws IOException {
      List<AnswerWhole.Source> was = new ArrayList<>();
      for (Path p : now.keySet()) was.add(new AnswerWhole.Source(p.getFileName().toString(), p.toString().replace('\\', '/'), Files.exists(p) ? AiSource.read(p) : "", false));
      List<String> is = List.copyOf(now.values()), out = new ArrayList<>();
      for (int n = 0; n < was.size(); n++) for (String l : AnswerWhole.lost(n, was, is, talk + "\n" + said)) out.add(was.get(n).name() + " " + l);
      return out;
    }

    /** 위에 적은 경로에 파일이 없는, 통째로 적은 코드. */
    private Map<Path, String> created(String text) {
      Map<Path, String> out = new LinkedHashMap<>();
      String above = "";
      for (AiMarkdown.Block b : AiMarkdown.parse(text)) {
        if (!b.code()) {
          above = b.text();
          continue;
        }
        List<String> names = AiLinks.files(above);
        if (names.isEmpty() || AiEdits.marked(b.text())) continue;
        String name = names.get(names.size() - 1);
        if (source.all().values().stream().noneMatch(p -> ("/" + p.toString().replace('\\', '/')).endsWith("/" + name))) out.put(source.roots().get(0).resolve(name), b.text());
      }
      return out;
    }

    @Override public String built() { return ""; }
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
