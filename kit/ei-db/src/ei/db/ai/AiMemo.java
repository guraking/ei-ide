package ei.db.ai;

import ei.db.front.AiEdits;
import ei.db.front.Plan;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

/**
 * 「메모리식 설계」 의 한 차례: AI 가 도구로 소스를 찾아 읽고, 코드 대신 정리(md)를 쓰고, 진행하라는 말 뒤에만 코드를 쓴다.
 * 정해진 것은 쌓고 남은 질문은 결론이 날 때까지 다시 묻는다. 대화 창과 점검 대본이 같은 것을 쓴다. IntelliJ 클래스를 쓰지 않는다.
 */
public final class AiMemo {
  /** 화면 · 기록에 알리는 일. 엔진과 말하는 스레드에서 부른다. */
  public interface View {
    void piece(AiChat.Piece piece);
    /** 엔진이 보낸 글을 읽은 정도(%). */
    void read(int percent);
    void timings(Object timings, List<AiChat.Message> sent);
    /** 도구로 찾아 읽은 것들. 지금까지 보이던 글은 답이 아니다. */
    void found(List<String> labels);
    /** 지금까지 보이던 글을 버리고 다시 받는다. */
    void again(String why);
    /** 보낸 글과 받은 글을 기록한다. */
    void traced(String what, String sent, String received);
  }

  /** 받은 답. stopped 면 사용자가 멈췄거나 끊겨서 끝까지 받지 못했다. */
  public record Said(String text, boolean stopped) {}

  /** 정리하는 차례의 결과. md 가 null 이면 정리가 아니라 말로 답했다. notices 는 사용자에게 알릴 것. */
  public record Settled(@Nullable String md, Said said, List<String> notices) {}

  /**
   * 지금 이야기하는 정리. file 은 저장한 파일(저장하지 못했으면 null), written 은 그때 적은 글, request 는 지금까지의 요청과 답,
   * done 이면 이 정리대로 코드를 썼다.
   */
  public record Paper(String md, @Nullable Path file, String written, String request, boolean done) {
    public Paper finished() { return new Paper(md, file, written, request, true); }

    /** 사용자가 파일을 고쳤으면 고친 글로. 파일이 없거나 읽지 못하면 그대로다. */
    public Paper fresh() {
      if (file == null || !Files.isRegularFile(file)) return this;
      try {
        String now = AiSource.read(file);
        if (now.equals(written)) return this;
        AiCuts.note("정리 파일", "사용자가 고친 글을 씀: " + file);
        return new Paper(AiMd.body(now), file, now, request, false);
      }
      catch (IOException e) {
        AiCuts.note("실패", "정리 파일을 읽지 못해 앞의 글을 씀: " + file + " " + AiChat.why(e));
        return this;
      }
    }
  }

  /** 답 하나(생각 글 포함)의 토큰 한도. */
  public static final int MOST = 24_000;
  /** 엔진이 글 길이를 알려 주지 않을 때 쓰는 길이(토큰). */
  private static final int UNKNOWN = 32_768;
  /** 한 답을 받는 동안 도구를 부르는 차례의 끝. */
  private static final int ROUNDS = 60;
  /** 이미 본 것만 되풀이해서 부르는 차례가 이만큼이면 그만 찾게 한다. */
  private static final int REPEATS = 3;
  private static final String STOPPED = "(사용자가 답을 멈췄다.)";
  private static final String CUT = "(끊긴 답이라 버렸다.)";
  private static final String SHORTER = "앞의 답은 길이 한도에서 끊겨 버렸다. 길게 되짚지 말고, 더 볼 것이 있으면 필요한 도구만 부르고 다 보았으면 답을 쓴다.";
  private static final String LOOPED = "앞의 답은 같은 글을 되풀이해서 끊었다. 되풀이한 글은 다시 쓰지 않는다. 더 볼 것이 있으면 도구를 부르고 다 보았으면 답을 쓴다.";
  private static final String BLANK = "답이 비어 있다. 지금까지 읽은 것으로 답을 쓴다.";
  private static final String ENOUGH = "더 찾지 않는다. 지금까지 읽은 것으로 답을 쓴다. 확인하지 못한 것은 확인하지 못했다고 적는다.";

  private final int port;
  private final String effort;
  private final int limit;
  private final @Nullable AiTools tools;
  private final AtomicBoolean stop;
  private final View view;
  private final List<AiChat.Message> msgs;
  /** 지금 대화가 쓰는 토큰(마지막으로 엔진이 알려 준 수에 그 뒤에 더한 글을 어림해 더한 것). */
  private double used;

  /**
   * @param limit 모델이 한 번에 읽는 길이(토큰). 모르면 0
   * @param tools 소스를 찾는 도구. 받은 글만 보고 답하게 하려면 null
   * @param msgs  지시문부터 이번 질문까지. 주고받은 것이 여기에 더해진다
   */
  public AiMemo(int port, String effort, int limit, @Nullable AiTools tools, AtomicBoolean stop, View view, List<AiChat.Message> msgs) {
    this.port = port;
    this.effort = effort;
    this.limit = limit(limit);
    this.tools = tools;
    this.stop = stop;
    this.view = view;
    this.msgs = msgs;
    used = AiTools.tokens(msgs);
  }

  public static int limit(int context) { return context > 0 ? context : UNKNOWN; }

  public List<AiChat.Message> msgs() { return msgs; }

  /** 도구로 읽은 파일들. */
  public List<Path> files() { return tools == null ? List.of() : tools.read(); }

  /** 도구로 읽은 파일 → 읽을 때 글의 해시. */
  public Map<Path, Integer> seen() { return tools == null ? Map.of() : tools.seen(); }

  /** 더 보낼 수 있는 글의 길이(글자). */
  public int left() { return (int)Math.max(0, (AiTools.brim(limit) - used) * AiTools.PER_TOKEN); }

  /** 사용자 쪽 글을 더하고 답을 받는다. */
  public Said ask(String text) throws IOException, InterruptedException {
    add(AiChat.Message.more(text));
    return say();
  }

  private void add(AiChat.Message m) {
    msgs.add(m);
    used += AiTools.tokens(List.of(m));
  }

  /** size 개 뒤의 것을 없던 일로 한다. 마지막 답은 said 로 바꾼다. */
  public void back(int size, String said) {
    used -= AiTools.tokens(msgs.subList(size, msgs.size()));
    msgs.subList(size, msgs.size()).clear();
    msgs.set(size - 1, msgs.get(size - 1).content(said));
  }

  /** 도구를 부르지 않는 답이 올 때까지 주고받는다. */
  public Said say() throws IOException, InterruptedException {
    boolean last = tools == null;
    boolean again = false;
    boolean over = false;
    int repeats = 0;
    int sent = msgs.size() - 1;
    used = AiTools.forget(msgs, 1, used, limit);
    for (int round = 1; ; round++) {
      AiChat.Answer a;
      StringBuilder thought = new StringBuilder();
      try {
        a = AiChat.talk(port, msgs, effort, MOST, last ? null : tools.json(), stop, piece -> {
          if (piece.thinking()) thought.append(piece.text());
          view.piece(piece);
        }, timings -> {
          AiTokens now = AiTokens.of(timings, limit, msgs, 0);
          if (now != null) used = now.used();
          view.timings(timings, msgs);
        }, view::read);
      }
      catch (AiChat.Cut e) {
        trace(sent, "끊긴 답: " + e.getMessage() + "\n" + e.text, thought.toString());
        if (again || !e.looped && !e.text.isBlank()) {
          String text = (e.text + "\n\n" + e.getMessage()).strip();
          add(AiChat.Message.assistant(text));
          return new Said(text, true);
        }
        again = true;
        AiCuts.note(e.looped ? "되풀이" : "답 " + MOST + "토큰", "끊긴 답을 버리고 한 번 다시 받음");
        sent = msgs.size();
        add(AiChat.Message.assistant(CUT));
        add(AiChat.Message.more(e.looped ? LOOPED : SHORTER));
        view.again("답이 끝나지 않아 다시 묻는 중…");
        continue;
      }
      catch (AiChat.Over e) {
        // 어림보다 글이 길었다. 오래된 도구 결과를 비우고 한 번 다시 보낸다.
        if (over) throw e;
        over = true;
        used = AiTools.forget(msgs, 0, limit, limit);
        continue;
      }
      trace(sent, a.text() + calls(a.calls()), a.thought());
      sent = msgs.size() + 1;
      if (stop.get()) {
        String text = a.text().strip();
        add(AiChat.Message.assistant(text.isEmpty() ? STOPPED : text + "\n\n" + STOPPED));
        return new Said(text, true);
      }
      msgs.add(AiChat.Message.answer(a));
      if (a.calls().isEmpty()) {
        if (!a.text().isBlank()) return new Said(a.text(), false);
        if (again) throw new IOException("모델이 빈 답을 보냈습니다. 다시 보내거나 생각 단계 · 모델을 바꿔 보세요.");
        again = true;
        AiCuts.note("빈 답", "한 번 다시 받음");
        add(AiChat.Message.more(BLANK));
        continue;
      }
      List<String> labels = new ArrayList<>();
      boolean fresh = false;
      int done = 0;
      for (AiChat.Call c : a.calls()) {
        String text;
        if (stop.get()) text = STOPPED;
        else if (AiTools.given(msgs, c, text = tools.run(c))) text = AiTools.SAME;
        else {
          fresh = true;
          if (!tools.label().isEmpty()) labels.add(tools.label());
          if (used + text.length() / AiTools.PER_TOKEN > AiTools.brim(limit)) used = AiTools.forget(msgs, done, used + text.length() / AiTools.PER_TOKEN, limit) - text.length() / AiTools.PER_TOKEN;
          if (used + text.length() / AiTools.PER_TOKEN > AiTools.brim(limit)) {
            AiCuts.note("자리 모자람", c.name() + " " + c.json() + " 의 결과 " + text.length() + "자를 보내지 않고 좁혀 부르라고 알림");
            text = AiTools.CROWDED;
          }
        }
        add(AiChat.Message.result(c, text));
        done++;
      }
      view.found(labels);
      if (stop.get()) {
        add(AiChat.Message.assistant(STOPPED));
        return new Said("", true);
      }
      used = AiTools.forget(msgs, done, used, limit);
      repeats = fresh ? 0 : repeats + 1;
      if (!last && (repeats == REPEATS || round >= ROUNDS)) {
        AiCuts.note(repeats == REPEATS ? "되풀이 " + REPEATS + "차례" : "도구 " + ROUNDS + "차례", "그만 찾고 답을 쓰게 함");
        add(AiChat.Message.more(ENOUGH));
        last = true;
      }
    }
  }

  private static String calls(List<AiChat.Call> calls) {
    StringBuilder b = new StringBuilder();
    for (AiChat.Call c : calls) b.append("\n[도구] ").append(c.name()).append(' ').append(c.args() == null ? "(읽지 못한 인자)" : c.json());
    return b.toString();
  }

  private void trace(int from, String received, String thought) {
    StringBuilder b = new StringBuilder();
    for (AiChat.Message m : msgs.subList(Math.min(Math.max(0, from), msgs.size()), msgs.size())) {
      b.append(b.isEmpty() ? "" : "\n").append('[').append(m.role()).append(m.of() == null ? "" : " " + m.of().name() + " " + m.of().json()).append("]\n").append(m.content());
    }
    view.traced("글 " + msgs.size() + "개 · 약 " + (int)used + "토큰", b.toString(), received + (thought.isBlank() ? "" : "\n[생각]\n" + thought));
  }

  // ── 정리 ──

  /** 되묻는 말. 정리를 두고 이야기하는 중에는 이런 말에만 정리 없이 답해도 된다. */
  private static final Pattern WONDER = Pattern.compile("[?？]|왜|무슨\\s*(?:뜻|말)|설명\\S*\\s*(?:해|좀)|알려\\s*(?:줘|주)");

  /** 정리를 쓸 말인가. 설명 · 확인만 묻는 말이면 false. paper 는 지금 이야기하는 정리(없으면 null): 거기에 답하는 말이면 정리를 고쳐 써야 한다. */
  public static boolean wants(String question, @Nullable Paper paper) {
    return paper != null && !paper.done() ? !WONDER.matcher(question).find() : !Plan.explains(question, true);
  }

  /**
   * 답을 정리로 받는다. 코드나 말로만 답했거나, 요청 · 앞에서 물은 것을 빠뜨렸으면 한 번 다시 묻는다.
   * wants 면 정리를 꼭 써야 하는 말이고, paper 는 지금 이야기하는 정리(처음이면 null)다.
   */
  public Settled settle(String question, boolean wants, @Nullable Paper paper) throws IOException, InterruptedException {
    Said r = say();
    if (r.stopped()) return new Settled(null, new Said(AiMd.bare(r.text()).text(), true), List.of());
    String was = paper == null || paper.done() ? null : paper.md();
    List<String> wrong = wrong(r.text(), question, was, wants);
    if (!wrong.isEmpty()) {
      int size = msgs.size();
      AiCuts.note("정리 다시 받기", String.join(" / ", wrong));
      view.again("정리를 다시 쓰는 중…");
      Said s = ask(wrong.equals(List.of(AiMd.AGAIN)) ? AiMd.AGAIN
                   : "앞의 정리에 빠진 것이 있다.\n\n- " + String.join("\n- ", wrong) + "\n\n바로잡아 정리(md)를 제목부터 처음부터 끝까지 다시 쓴다. 코드는 쓰지 않는다.");
      boolean better = !s.stopped() && AiMd.is(s.text()) && (!AiMd.is(r.text()) || wrong(s.text(), question, was, wants).size() <= wrong.size());
      if (better) r = s;
      else back(size, r.text());
      // 앞의 답은 온전하다. 다시 쓰던 것만 멈춘 것이다.
      if (s.stopped() && !AiMd.is(r.text())) return new Settled(null, new Said(AiMd.bare(r.text()).text(), true), List.of());
    }
    List<String> notices = new ArrayList<>();
    AiMd.Bare bare = AiMd.is(r.text()) || wants || AiMd.coded(r.text()) ? AiMd.bare(r.text()) : new AiMd.Bare(r.text(), 0);
    if (bare.lines() > 0) {
      AiCuts.note("진행 전 코드", bare.lines() + "줄을 뺌");
      notices.add("아직 진행하라고 하지 않아 AI 가 적은 코드 " + bare.lines() + "줄은 뺐습니다. 「진행」 뒤에 다시 씁니다.");
    }
    if (!AiMd.is(bare.text())) {
      if (wants) {
        AiCuts.note("정리 없음", "다시 물어도 정리를 쓰지 않아 받은 글을 그대로 보임");
        notices.add("AI 가 정리를 쓰지 않고 말로만 답했습니다. 「정리해줘」 라고 하면 다시 씁니다.");
      }
      back(msgs.size(), bare.text());
      return new Settled(null, new Said(bare.text(), false), notices);
    }
    String shaped = AiMd.shaped(bare.text());
    String before = was != null && AiMd.same(was, shaped) ? was : null;
    String md = AiMd.asking(shaped, before);
    List<String> gone = before == null ? List.of() : AiMd.gone(before, md, question);
    if (!gone.isEmpty()) {
      AiCuts.note("사라진 질문", String.join(" / ", gone));
      notices.add("앞에서 물은 것 가운데 답을 받지 못하고 정리에서 사라진 것이 있습니다. 앞에서 물은 것:\n- " + String.join("\n- ", gone));
    }
    List<String> forgotten = before == null ? List.of() : AiMd.forgotten(before, md);
    if (!forgotten.isEmpty()) {
      AiCuts.note("사라진 정해진 것", String.join(" / ", forgotten));
      notices.add("앞에서 정해진 것 가운데 정리에 보이지 않는 것이 있습니다. 바꾼 것이 아니면 다시 적어 달라고 해 주세요:\n- " + String.join("\n- ", forgotten));
    }
    List<String> flipped = before == null ? List.of() : AiMd.flipped(before, md);
    if (!flipped.isEmpty()) {
      AiCuts.note("바뀐 정해진 것", String.join(" / ", flipped));
      notices.add("앞에서 정해진 것이 바뀌었습니다. 바꾸신 것이 맞는지 봐 주세요:\n- " + String.join("\n- ", flipped));
    }
    back(msgs.size(), md);
    return new Settled(md, new Said(md, false), notices);
  }

  /** 정리로 쓸 수 없는 까닭들. 없으면 빈 목록. */
  private static List<String> wrong(String text, String question, @Nullable String was, boolean wants) {
    if (!AiMd.is(text)) return wants || AiMd.coded(text) ? List.of(AiMd.AGAIN) : List.of();
    List<String> out = new ArrayList<>();
    String md = AiMd.shaped(AiMd.bare(text).text());
    if (was != null && AiMd.same(was, md)) {
      List<String> gone = AiMd.gone(was, md, question);
      if (!gone.isEmpty()) out.add("앞에서 물은 것이 답도 없이 사라졌다. 답을 받은 것은 「정해진 것」 에 질문마다 한 줄씩 적고, 답을 받지 못했거나 애매하거나 일부만 답한 것은 더 좁혀 「확인이 필요한 것」 에 다시 묻는다. 물을 필요가 없어진 것은 까닭을 「정해진 것」 에 적는다. 앞에서 물은 것: " + String.join(" / ", gone));
      List<String> forgotten = AiMd.forgotten(was, md);
      if (!forgotten.isEmpty()) out.add("앞에서 정해진 것이 사라졌다. 이번 답으로 바뀐 것이면 바뀐 대로, 아니면 그대로 「정해진 것」 에 다시 적는다: " + String.join(" / ", forgotten));
    }
    else for (String line : AiItems.lines(AiItems.missing(question, md))) out.add("요청의 " + line + " 이(가) 정리에 없다. 고칠 것이 없으면 그 번호와 까닭을 「손대지 않는 곳」 에 적는다.");
    return out;
  }

  /** 정리를 파일로 남기고 지금 이야기하는 정리로 삼는다. 저장하지 못하면 IOException: 그때는 {@link #unsaved} 를 쓴다. */
  public static Paper saved(@Nullable Paper was, String md, String question, Path dir, LocalDate day) throws IOException {
    Paper now = unsaved(was, md, question);
    String text = AiMd.file(md, now.request());
    Path file = AiMd.save(dir, day, text, now.file(), now.written());
    return new Paper(md, file, text, now.request(), false);
  }

  /** 파일로 남기지 못한 정리. 앞의 정리를 고친 것이면 그 요청에 이번 답을 잇는다. */
  public static Paper unsaved(@Nullable Paper was, String md, String question) {
    boolean same = was != null && AiMd.same(was.md(), md);
    // 이야기하던 정리가 통째로 바뀌었어도 처음 요청은 남긴다.
    String request = same || was != null && !was.done() ? was.request() + "\n\n[답] " + question : question;
    return same && !was.done() ? new Paper(md, was.file(), was.written(), request, false) : new Paper(md, null, "", request, false);
  }

  /** 저장해 둔 정리 파일을 다시 연다. */
  public static Paper opened(Path file) throws IOException {
    String text = AiSource.read(file);
    return new Paper(AiMd.body(text), file, text, AiMd.request(text), false);
  }

  // ── 코드 ──

  /** 정리 md 대로 고친 코드를 받는다. 코드 없이 답했거나 정리에 적은 파일이 빠졌으면 한 번씩 다시 묻는다. md 가 비었으면 정리 없이 바로 쓰는 일이다. */
  public Said code(String md) throws IOException, InterruptedException {
    Said r = headed(say());
    if (r.stopped()) return r;
    if (!written(r.text())) {
      int size = msgs.size();
      AiCuts.note("코드 없음", "진행하라고 했는데 코드 없이 답해 다시 물음");
      view.again("코드를 쓰는 중…");
      Said s = headed(ask("진행하라는 말을 받았다. 정리나 설명을 다시 쓰지 말고 고치는 꼴대로 코드를 지금 쓴다. 정말 고칠 것이 없으면 까닭을 한 줄로 적는다."));
      if (s.stopped() || written(s.text())) r = s;
      else back(size, r.text());
      if (r.stopped()) return r;
    }
    List<String> left = left(md, r.text());
    if (left.isEmpty() || !written(r.text())) return r;
    int size = msgs.size();
    AiCuts.note("빠진 파일", "정리에 있는데 코드가 없어 다시 물음: " + String.join(", ", left));
    view.again("빠진 파일을 마저 쓰는 중…");
    Said s = headed(ask("정리에 고치거나 만들기로 적은 이 파일의 코드가 답에 없다: " + String.join(", ", left) + "\n이 파일들의 코드만 이어서 쓴다. 이미 쓴 것은 다시 쓰지 않는다. 정말 고칠 것이 없으면 파일마다 까닭을 한 줄로 적는다."));
    String both = s.stopped() || s.text().isBlank() ? r.text() : AiEdits.once(r.text().stripTrailing() + "\n\n" + s.text());
    back(size, both);
    return new Said(both, stop.get());
  }

  /** 정리에 고치거나 만들기로 적었는데 답에 이름이 없는 파일들. */
  public static List<String> left(String md, String answer) {
    List<String> out = new ArrayList<>();
    for (String name : AiMd.files(md)) if (!answer.contains(name)) out.add(name);
    return out;
  }

  private static boolean written(String text) { return text.contains("```") || AiMd.coded(text); }

  private static Said headed(Said s) { return new Said(AiEdits.headed(s.text()), s.stopped()); }
}
