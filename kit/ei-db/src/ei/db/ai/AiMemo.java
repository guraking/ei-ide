package ei.db.ai;

import ei.db.front.AiEdits;
import ei.db.front.Plan;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.MatchResult;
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
    /** 도구로 찾아 읽은 것들. 지금까지 받은 글은 답이 아니다. */
    void found(List<String> labels);
    /** 지금까지 받은 글은 답이 아니다. 무엇을 하는지 알리고 다시 받는다. */
    void again(String why);
    /** 보낸 글과 받은 글을 기록한다. */
    void traced(String what, String sent, String received);
  }

  /** 고친 코드를 받을 때마다 바로 소스에 넣어 보는 일. */
  public interface Hands {
    /** answer 의 코드를 지금 소스에 넣는다. fix 면 바로 앞에서 맞지 않는다고 짚은 것을 고친 답이다. */
    Put put(String answer, boolean fix) throws IOException, InterruptedException;
    /** 지금까지 고친 소스를 컴파일해 본다. 새로 생긴 에러를 돌려주고, 없거나 해 보지 못했으면 빈 글이다. */
    String built() throws InterruptedException;
  }

  /** 넣어 본 결과. files: 지금까지 고치거나 만든 파일들의 경로, wrong: 바로 고칠 것, later: 남은 파일까지 고치면 맞을 수 있는 것. 없으면 빈 글. */
  public record Put(Set<String> files, String wrong, String later) {}

  /**
   * 코드를 받은 결과. left: 정리에 있는데 고치지 않은 파일 → AI 가 적은 까닭(없으면 빈 글), half: 답이 길이 한도에서 끊겨 일부만 고쳤을 수 있는 파일들,
   * failed: 엔진이 답하지 못해 그만둔 까닭(없으면 빈 글).
   */
  public record Coded(Said said, Map<String, String> left, Set<String> half, String failed) {}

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
  /** 맞지 않는 곳을 잇달아 다시 묻는 횟수. */
  private static final int FIXES = 2;
  /** 파일끼리 맞지 않는 곳, 컴파일 에러를 고치게 하는 횟수. */
  private static final int BUILDS = 3;
  /** 남은 파일이 줄지 않는 답이 이만큼 이어지면 그 파일을 넘긴다. */
  private static final int STILL = 2;
  /** 다시 묻고도 답을 받을 자리(글자). */
  private static final int ROOM = 2_000;
  private static final String STOPPED = "(사용자가 답을 멈췄다.)";
  private static final String CUT = "(끊긴 답이라 버렸다.)";
  private static final String SHORTER = "앞의 답은 길이 한도에서 끊겨 버렸다. 길게 되짚지 말고, 더 볼 것이 있으면 필요한 도구만 부르고 다 보았으면 답을 쓴다.";
  private static final String LOOPED = "앞의 답은 같은 글을 되풀이해서 끊었다. 되풀이한 글은 다시 쓰지 않는다. 더 볼 것이 있으면 도구를 부르고 다 보았으면 답을 쓴다.";
  private static final String TYPED = "방금 쓴 도구 호출은 글로 찍혀 돌지 않았다. 더 볼 것이 있으면 글로 적지 말고 도구를 부르고, 다 보았으면 답을 처음부터 쓴다.";
  private static final String UNTYPED = "(글로 찍힌 도구 호출이라 버렸다.)";
  private static final String UNFINISHED = "앞의 답은 길이 한도에서 끊겼다. 끝까지 쓴 묶음까지만 소스에 넣었다. 끊긴 묶음부터 더 작게 나눠 이어서 쓴다.\n";
  private static final String BLANK = "답이 비어 있다. 지금까지 읽은 것으로 답을 쓴다.";
  private static final String ENOUGH = "더 찾지 않는다. 지금까지 읽은 것으로 답을 쓴다. 확인하지 못한 것은 확인하지 못했다고 적는다.";

  /** 정리를 보이기 전에 스스로 되짚게 하는 글. */
  private static final String REVIEW = """
      앞의 정리를 요청한 사람에게 보이기 전에 되짚는다. 빠진 것이 있다고 보고 찾는다. 코드는 쓰지 않는다.
      1. 요청한 일이 실제로 일어나는 차례를 처음부터 끝까지 따라간다. 단계마다 들어오는 것이 없을 때, 여럿일 때, 또 올 때, 순서가 바뀌어 올 때, 받지 말아야 할 것일 때, 하다가 실패할 때, 그 대상이 다른 일에 쓰이는 중일 때 어떻게 되는지 정리만 보고 답할 수 있어야 한다.
      2. 이 일이 넣거나 바꾸는 자료마다, 그 자료를 저장하고 지우는 기존 코드를 도구로 찾아 읽는다. 다른 화면이나 배치가 나중에 저장할 때 이 일이 넣은 것을 지우거나 덮는지 본다. 이미 있는 것을 새것으로 바꾸는 일이면 거기 딸린 자료마다 이어받는지 새로 만드는지도 본다.
      3. 정리가 짐작으로 정한 업무 규칙을 찾는다. 소스에도 요청에도 없는 것은 정한 것이 아니다.
      4. 끝난 결과를 누가 어떻게 알게 되는지 본다.
      소스로 답이 정해지는 것은 고칠 곳 · 만들 곳에 적고, 요청한 사람이 정해야 하는 것은 모두 「확인이 필요한 것」 에 더한다. 이미 「정해진 것」 과 요청에 상관없는 것은 묻지 않는다.
      더할 것이 하나도 없으면 「그대로」 라고만 쓴다. 있으면 앞의 내용과 질문을 빠뜨리지 말고 정리(md)를 제목부터 처음부터 끝까지 다시 쓴다.""";
  /** 이미 정한 것을 다시 묻는 질문을 가려내게 하는 글. 정해진 것과 질문을 잇는다. */
  private static final String TWICE = """
      정리를 보이기 전에 질문만 한 번 더 본다. 도구는 부르지 않고 정리도 다시 쓰지 않는다.
      아래 질문 가운데 「정해진 것」 이 이미 답한 것을 다시 묻는 질문의 번호만 쓴다. 묻는 것의 답이 「정해진 것」 에 적혀 있어야 다시 묻는 것이다.
      정해진 것에서 더 들어간 값 · 경우처럼 아직 답이 없는 질문은 쓰지 않는다. 답이 없어도 다 받도록 만들 수 있다는 것은 답이 아니다. 그런 질문뿐이면 「없음」 이라고만 쓴다.

      정해진 것:
      %s

      질문:
      %s""";
  private static final Pattern PICKED = Pattern.compile("[\\s*`「]*(?:질문\\s*)?\\d{1,2}\\s*번?(?:\\s*[,·과와]?\\s*\\d{1,2}\\s*번?)*[\\s*`」.]*");
  private static final Pattern NUMBER = Pattern.compile("\\d{1,2}");
  /** 정리에 앞에서 말로 한 답을 옮겨 적게 하는 글의 앞머리. */
  private static final String UNSAID = "\n\n앞에서 말로 답한 것 가운데 아래 줄이 정리에 보이지 않는다. 이 일의 결과나 정할 것이 달라지는 것이면 정리에 적거나 묻고, 이 일과 상관없으면 둔다.\n- ";

  private static final String BY_SENSE = "말끝이나 물음표로 정하지 않고 말 전체의 뜻으로 정한다. 묻는 꼴이거나 바람 · 사정만 적은 말이어도, 끝났을 때 프로그램이 달라져 있기를 바라는 말이면 만들거나 고쳐 달라는 것이다.";
  private static final String MEANT = "\n\n[뜻 정하기] 만들거나 고쳐 달라는 말인지, 묻기만 하는 말인지 먼저 정한다. " + BY_SENSE + """

      - 만들거나 고쳐 달라는 말이거나 어느 쪽인지 알 수 없으면 정리(md)를 쓴다. 아래 「답하는 꼴」 은 따르지 않는다.
      - 묻기만 하는 말이면 정리를 쓰지 않고 아래 「답하는 꼴」 로 답한다.
      """;
  private static final String TALKED = "\n\n[뜻 정하기] 정리를 두고 한 말이다. 정리에서 물은 것에 답했거나, 바꾸거나 더하자는 말이면 그대로 반영해 정리(md)를 처음부터 끝까지 다시 쓴다. 묻기만 하는 말이면 정리를 쓰지 않고 묻는 것에 답한다. 둘 다면 정리를 다시 쓴다: 묻기만 한 질문은 답을 받은 것이 아니므로 「확인이 필요한 것」 에 그대로 남기고, 묻는 것의 답을 그 질문 아래 줄에 적는다. " + BY_SENSE;
  /** 정리를 쓸 말로 보았는데 말로만 답했을 때, 묻기만 한 말이었는지 묻는 글. */
  private static final String WHICH = """
      답을 보이기 전에 한 가지만 확인한다. 도구는 부르지 않고 답도 다시 쓰지 않는다. 요청한 사람이 방금 한 말은 이것이다:
      %s

      묻거나 인사만 한 말이면 「그대로」 라고만 쓴다. 만들거나 고쳐 달라는 말 · 정리에서 물은 것에 답한 말 · 바꾸거나 더하자는 말이 들어 있으면 「정리」 라고만 쓴다. """ + BY_SENSE;

  /** 다 쓴 코드를 스스로 되짚게 하는 글. */
  private static final String PROOF = """
      정리에 적은 파일을 다 썼다. 끝내기 전에 지금까지 쓴 코드를 모두 되짚는다. 맞다고 여기지 말고 틀린 곳을 찾는다.
      1. 정리의 한 줄 한 줄마다(특히 「정해진 것」) 그 줄을 지키는 코드를 짚고, 실제로 들어올 값을 넣어 끝까지 따라간다. 처음 온 것만 보지 말고 없는 것, 여럿, 또 온 것, 순서가 바뀐 것, 실패한 것도 넣어 본다. 결과가 그 줄과 다르면 틀린 것이다.
      2. 파일끼리 맞는지 본다: 부르는 이름 · 파라미터 · 필드 · 쿼리 id · 응답에 담는 값. 새로 쓴 import · 메서드 · 칼럼 가운데 소스에서 본 적이 없는 것은 도구로 찾아 확인한다.
      3. 고친 기존 메서드와 쿼리를 부르는 다른 곳에서 결과가 달라지는지 본다. 시키지 않은 것이 달라지면 되돌린다.
      틀린 곳이 없으면 「그대로」 라고만 쓴다. 있으면 틀린 곳만 고치는 꼴대로 쓴다. 이번에는 파일이 여럿이어도 된다. 쓴 코드는 이미 소스에 들어 있으니 SEARCH 에는 지금 소스의 줄을 적는다.""";
  /** 파일을 적지 않은 줄을 바로잡게 하는 글의 앞머리. */
  private static final String FILELESS = "고칠 파일을 적지 않은 줄이 있다.";
  /** 되짚다가 빠뜨린 질문을 다시 적게 하는 글의 앞머리. */
  private static final String MISSED = "앞의 정리에서 물은 것이 빠졌다.";
  /** 되짚어도 고칠 것이 없다는 답. */
  private static final Pattern SAME = Pattern.compile("[\\s「\"'*`]*그대로[\\s\\S]{0,80}");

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
    boolean typed = false;
    boolean warned = false;
    int repeats = 0;
    int sent = msgs.size() - 1;
    used = AiTools.forget(msgs, 1, used, limit);
    for (int round = 1; ; round++) {
      AiChat.Answer a;
      StringBuilder thought = new StringBuilder();
      double before = used;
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
        // 엔진이 알려 준 수에는 대화에 남기지 않는 생각 글까지 들어 있다.
        used = before;
        trace(sent, "끊긴 답: " + e.getMessage() + "\n" + e.text, thought.toString());
        String got = untyped(e.text);
        if (again || !e.looped && !got.isBlank()) {
          String text = (got + "\n\n" + e.getMessage()).strip();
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
        String text = untyped(a.text()).strip();
        add(AiChat.Message.assistant(text.isEmpty() ? STOPPED : text + "\n\n" + STOPPED));
        return new Said(text, true);
      }
      if (a.calls().isEmpty()) {
        String text = untyped(a.text());
        String thinking = a.text().isBlank() ? untyped(a.thought()) : a.thought();
        boolean leaked = !text.equals(a.text()) || !thinking.equals(a.thought());
        msgs.add(AiChat.Message.assistant(leaked && text.isBlank() ? UNTYPED : text).thought(thinking));
        if (leaked && !warned) {
          // 다시 시켜도 또 글로 찍으면 지금까지 읽은 것으로 답하게 한다.
          warned = last || typed;
          last |= typed;
          typed = true;
          AiCuts.note("글로 찍힌 도구 호출", warned ? "그만 찾고 답을 쓰게 함" : "도구로 다시 부르게 함");
          add(AiChat.Message.more(warned ? ENOUGH : TYPED));
          view.again("소스를 다시 찾는 중…");
          continue;
        }
        if (!text.isBlank()) return new Said(text, false);
        if (again) throw new IOException("모델이 빈 답을 보냈습니다. 다시 보내거나 생각 단계 · 모델을 바꿔 보세요.");
        again = true;
        AiCuts.note("빈 답", "한 번 다시 받음");
        add(AiChat.Message.more(BLANK));
        continue;
      }
      msgs.add(AiChat.Message.answer(a));
      typed = false;
      List<String> labels = new ArrayList<>();
      boolean fresh = false;
      int done = 0;
      for (AiChat.Call c : a.calls()) {
        String text;
        if (stop.get()) text = STOPPED;
        else if (AiTools.given(msgs, c, text = tools.run(c))) text = AiTools.SAME;
        else {
          // 읽지 못한 호출을 되풀이해도 그만 찾게 한다.
          fresh |= c.args() != null;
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

  /** 글로 찍힌 도구 호출을 빼고, 무엇을 뺐는지 기록한다. */
  private static String untyped(String text) {
    String out = AiTools.untyped(text);
    if (!out.equals(text)) AiCuts.note("글로 찍힌 도구 호출", "돌리지 않고 뺌. 받은 글: " + text);
    return out;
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

  /**
   * 정리를 꼭 써야 하는 말인가. paper 는 지금 이야기하는 정리(없으면 null): 거기에 답하는 말이면 정리를 고쳐 써야 한다.
   * false 는 설명하라는 뜻이 아니라 말만 보고는 모른다는 뜻이다. 그때는 {@link #meant} 를 붙여 AI 가 정하게 한다.
   */
  public static boolean wants(String question, @Nullable Paper paper) {
    return !talking(paper) ? !Plan.explains(question, true) && !AiMd.alone(question) : !Plan.explains(question, true) || !WONDER.matcher(Plan.withoutOthers(question)).find();
  }

  private static boolean talking(@Nullable Paper paper) { return paper != null && !paper.done(); }

  /** 만들거나 고쳐 달라는 말인지 묻기만 하는 말인지 AI 가 뜻을 읽고 정하게 하는 글. 질문 뒤에 붙인다. 처음부터 정리를 써야 하는 말이면 빈 글. */
  public static String meant(String question, @Nullable Paper paper) {
    if (talking(paper)) return TALKED;
    if (wants(question, paper)) return "";
    return (Plan.onlyLook(question) ? "" : MEANT) + AiPrompt.EXPLAIN;
  }

  /**
   * 답을 정리로 받는다. 코드나 말로만 답했거나, 요청 · 앞에서 물은 것을 빠뜨렸으면 한 번 다시 묻는다.
   * wants 면 정리를 꼭 써야 하는 말이고, paper 는 지금 이야기하는 정리(처음이면 null)다.
   */
  public Settled settle(String question, boolean wants, @Nullable Paper paper) throws IOException, InterruptedException {
    String told = paper == null || paper.done() ? told() : "";
    Said r = say();
    if (r.stopped()) return new Settled(null, new Said(AiMd.bare(r.text()).text(), true), List.of());
    String was = paper == null || paper.done() ? null : paper.md();
    List<String> wrong = wrong(r.text(), question, was, wants);
    if (wants && !AiMd.is(r.text()) && !AiMd.coded(r.text())) {
      int size = msgs.size();
      view.again("답을 확인하는 중…");
      Said s = second(WHICH.formatted(question.strip()));
      back(size, r.text());
      if (s != null && s.stopped()) return new Settled(null, new Said(AiMd.bare(r.text()).text(), true), List.of());
      if (s != null && SAME.matcher(s.text()).matches()) {
        wants = false;
        wrong = List.of();
      }
    }
    if (!wrong.isEmpty()) {
      int size = msgs.size();
      AiCuts.note("정리 다시 받기", String.join(" / ", wrong));
      view.again("정리를 쓰는 중…");
      Said s = second(wrong.equals(List.of(AiMd.AGAIN)) ? AiMd.AGAIN
                   : "앞의 정리에 빠진 것이 있다.\n\n- " + String.join("\n- ", wrong) + "\n\n바로잡아 정리(md)를 제목부터 처음부터 끝까지 다시 쓴다. 코드는 쓰지 않는다.");
      boolean better = s != null && !s.stopped() && AiMd.is(s.text()) && (!AiMd.is(r.text()) || wrong(s.text(), question, was, wants).size() <= wrong.size());
      if (better) r = s;
      else back(size, r.text());
      // 앞의 답은 온전하다. 다시 쓰던 것만 멈춘 것이다.
      if (s != null && s.stopped() && !AiMd.is(r.text())) return new Settled(null, new Said(AiMd.bare(r.text()).text(), true), List.of());
    }
    if (AiMd.is(r.text()) && !r.stopped()) r = reviewed(r, question, was, wants, told);
    if (!wants) AiCuts.note("뜻 정하기", AiMd.is(r.text()) ? "만들거나 고쳐 달라는 말로 보고 정리를 씀" : "묻는 말로 보고 정리 없이 답함");
    List<String> notices = new ArrayList<>();
    AiMd.Bare bare = AiMd.is(r.text()) || wants || AiMd.coded(r.text()) ? AiMd.bare(r.text()) : new AiMd.Bare(r.text(), 0);
    if (bare.lines() > 0) AiCuts.note("진행 전 코드", bare.lines() + "줄을 뺌");
    if (!AiMd.is(bare.text())) {
      if (wants) AiCuts.note("정리 없음", "다시 물어도 정리를 쓰지 않아 받은 글을 그대로 보임");
      back(msgs.size(), bare.text());
      return new Settled(null, new Said(bare.text(), false), notices);
    }
    String shaped = named(AiMd.shaped(bare.lines() > 0 ? AiMd.known(bare.text()) : bare.text()), false);
    shaped = once(shaped);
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
    List<String> absent = absent(md);
    if (!absent.isEmpty()) AiCuts.note("없는 파일", "다시 물어도 고칠 곳에 남음: " + String.join(" / ", absent));
    List<String> fileless = AiMd.fileless(md);
    if (!fileless.isEmpty()) AiCuts.note("파일 없는 줄", "다시 물어도 고칠 파일을 적지 않음: " + String.join(" / ", fileless));
    back(msgs.size(), md);
    return new Settled(md, new Said(md, false), notices);
  }

  /** 처음 쓴 정리와 더 물을 것이 없다는 정리는 보이기 전에 한 번 되짚는다. 되짚은 정리에 빠진 것이 있으면 한 번 바로잡게 하고, 그래도 온전하지 않으면 앞의 것을 쓴다. */
  private Said reviewed(Said r, String question, @Nullable String was, boolean wants, String told) throws InterruptedException {
    String md = AiMd.shaped(AiMd.bare(r.text()).text());
    if (was != null && AiMd.same(was, md) && AiMd.questions(md) > 0) return r;
    int size = msgs.size();
    view.again("더 물을 것이 없는지 소스를 다시 보는 중…");
    List<String> unsaid = told.isEmpty() ? List.of() : AiMd.unsaid(told, md);
    if (!unsaid.isEmpty()) AiCuts.note("정리 되짚기", "앞의 설명에서 말했는데 정리에 보이지 않는 줄을 같이 보냄: " + String.join(" / ", unsaid));
    Said s = second(unsaid.isEmpty() ? REVIEW : REVIEW + UNSAID + String.join("\n- ", unsaid));
    String why = s == null ? "답을 받지 못함"
                 : s.stopped() ? "끝까지 받지 못함"
                 : SAME.matcher(s.text()).matches() ? "더할 것이 없다고 함"
                 : !AiMd.is(s.text()) ? "정리를 쓰지 않음" : "";
    if (why.isEmpty()) {
      List<String> held = wrong(r.text(), question, was, wants);
      List<String> lost = lost(md, held, s.text(), question, was, wants);
      if (!lost.isEmpty()) {
        AiCuts.note("정리 되짚기", "바로잡게 함: " + String.join(" / ", lost));
        int kept = msgs.size();
        Said t = second("되짚어 쓴 정리에 바로잡을 것이 있다.\n\n- " + String.join("\n- ", lost) + "\n\n이것만 바로잡고 나머지 내용과 질문은 그대로 두어 정리(md)를 제목부터 처음부터 끝까지 다시 쓴다. 코드는 쓰지 않는다.");
        List<String> still = t == null || t.stopped() || !AiMd.is(t.text()) ? null : lost(md, held, t.text(), question, was, wants);
        if (still != null && still.size() <= lost.size() && AiMd.gone(AiMd.shaped(AiMd.bare(s.text()).text()), AiMd.shaped(AiMd.bare(t.text()).text()), REVIEW).isEmpty()) {
          s = t;
          lost = still;
        }
        else AiCuts.note("정리 되짚기", "바로잡은 글을 쓰지 않음: " + (still == null ? "온전한 정리가 아님" : "질문이 빠졌거나 바로잡을 것이 늘어남"));
        back(kept, s.text());
        // 파일을 적지 않은 줄은 설명일 수 있다. 그것만 남았으면 더 살핀 정리를 쓴다.
        lost = lost.stream().filter(l -> !l.startsWith(FILELESS)).toList();
        boolean more = lost.size() > held.stream().filter(l -> !l.startsWith(FILELESS)).count();
        if (more || lost.stream().anyMatch(l -> l.startsWith(MISSED))) why = "바로잡지 못함(" + String.join(" / ", lost) + ")";
      }
    }
    AiCuts.note("정리 되짚기", why.isEmpty() ? "질문 " + AiMd.questions(md) + "개 → " + AiMd.questions(AiMd.shaped(AiMd.bare(s.text()).text())) + "개" : why + ". 앞의 정리를 씀");
    if (why.isEmpty()) return s;
    back(size, r.text());
    return r;
  }

  /** 지금 받은 말 바로 앞에서 정리 없이 말로 한 답. 없으면 빈 글. */
  private String told() {
    boolean asked = false;
    for (int k = msgs.size() - 1; k >= 0; k--) {
      AiChat.Message m = msgs.get(k);
      if (asked && m.role().equals("assistant") && m.calls().isEmpty() && !m.content().isBlank()) return AiMd.is(m.content()) || AiMd.coded(m.content()) || m.content().endsWith(STOPPED) ? "" : m.content();
      asked |= m.role().equals("user");
    }
    return "";
  }

  /** 이미 정한 것을 다시 묻는 질문을 뺀 정리. 글이 겹치는 질문이 있을 때만 AI 에게 가려내게 한다. */
  private String once(String md) throws InterruptedException {
    Map<Integer, String> asked = AiMd.repeats(md);
    if (asked.isEmpty()) return md;
    int size = msgs.size();
    String said = msgs.get(size - 1).content();
    view.again("이미 정한 것을 다시 묻지 않는지 보는 중…");
    StringBuilder b = new StringBuilder();
    for (Map.Entry<Integer, String> e : asked.entrySet()) b.append(e.getKey()).append(". ").append(e.getValue()).append('\n');
    Said s = second(TWICE.formatted(AiMd.decided(md), b.toString().stripTrailing()));
    Set<Integer> drop = new TreeSet<>();
    if (s != null && !s.stopped() && PICKED.matcher(s.text()).matches()) for (MatchResult n : NUMBER.matcher(s.text()).results().toList()) drop.add(Integer.parseInt(n.group()));
    drop.retainAll(asked.keySet());
    String why = s == null || s.stopped() ? "답을 받지 못해 그대로 둠" : drop.isEmpty() ? "뺄 것이 없음(받은 답: " + s.text().strip() + ")" : "";
    back(size, said);
    List<String> out = new ArrayList<>();
    for (int no : drop) out.add(asked.get(no));
    AiCuts.note("다시 묻는 질문", why.isEmpty() ? "정해진 것과 같아 뺌: " + String.join(" / ", out) : why);
    return drop.isEmpty() ? md : AiMd.without(md, drop);
  }

  /** 되짚은 정리 said 에서 바로잡을 것들: 앞의 정리 md 의 질문을 빠뜨린 것과, 앞의 정리의 것(held)보다 늘어난 잘못. 없으면 빈 목록. */
  private List<String> lost(String md, List<String> held, String said, String question, @Nullable String was, boolean wants) {
    List<String> out = new ArrayList<>(wrong(said, question, was, wants));
    if (out.size() <= held.size()) out.clear();
    List<String> gone = AiMd.gone(md, AiMd.shaped(AiMd.bare(said).text()), REVIEW);
    if (!gone.isEmpty()) out.add(MISSED + " 「확인이 필요한 것」 에 다시 적는다: " + String.join(" / ", gone));
    return out;
  }

  /** 온전한 답을 받은 뒤에 한 번 더 묻는다. 엔진이 답하지 못하면 null: 앞의 답까지 버리지 않는다. */
  private @Nullable Said second(String text) throws InterruptedException {
    try {
      return ask(text);
    }
    catch (IOException e) {
      AiCuts.note("실패", "한 번 더 묻지 못함: " + AiChat.why(e));
      return null;
    }
  }

  /** 정리로 쓸 수 없는 까닭들. 없으면 빈 목록. */
  private List<String> wrong(String text, String question, @Nullable String was, boolean wants) {
    if (!AiMd.is(text)) return wants || AiMd.coded(text) ? List.of(AiMd.AGAIN) : List.of();
    List<String> out = new ArrayList<>();
    String md = AiMd.named(AiMd.shaped(AiMd.bare(text).text()), this::stems, false);
    if (was != null && AiMd.same(was, md)) {
      List<String> gone = AiMd.gone(was, md, question);
      if (!gone.isEmpty()) out.add("앞에서 물은 것이 답도 없이 사라졌다. 답을 받은 것은 「정해진 것」 에 질문마다 한 줄씩 적고, 답을 받지 못했거나 애매하거나 일부만 답한 것은 더 좁혀 「확인이 필요한 것」 에 다시 묻는다. 요청한 사람이 그 질문을 두고 되묻기만 한 것은 답이 아니다: 질문을 그대로 남기고 되물은 것의 답을 그 아래 줄에 적는다. 물을 필요가 없어진 것은 까닭을 「정해진 것」 에 적는다. 앞에서 물은 것: " + String.join(" / ", gone));
      List<String> forgotten = AiMd.forgotten(was, md);
      if (!forgotten.isEmpty()) out.add("앞에서 정해진 것이 사라졌다. 이번 답으로 바뀐 것이면 바뀐 대로, 아니면 그대로 「정해진 것」 에 다시 적는다: " + String.join(" / ", forgotten));
    }
    else for (String line : AiItems.lines(AiItems.missing(question, md))) out.add("요청의 " + line + " 이(가) 정리에 없다. 고칠 것이 없으면 그 번호와 까닭을 「손대지 않는 곳」 에 적는다.");
    List<String> absent = absent(md);
    if (!absent.isEmpty()) out.add("「고칠 곳」 에 적은 경로에 그런 파일이 없다. glob 으로 찾고 읽어 본 뒤 맞는 경로로 고친다. 새로 만들 파일이면 그 줄에 새 파일이라고 적는다: " + String.join(" / ", absent));
    List<String> fileless = AiMd.fileless(md);
    if (!fileless.isEmpty()) out.add(FILELESS + " 줄마다 맨 앞에 파일 이름을 확장자까지 적는다. 이름이 같고 확장자가 다른 파일이 있으면 고칠 것을 골라 적는다. 모르면 도구로 찾는다. 새로 만들 파일이면 새 파일이라고, DB 에 할 일이면 「DB: 」 라고 적는다: " + String.join(" / ", fileless));
    return out;
  }

  private Set<String> stems(String stem) { return tools == null ? Set.of() : tools.named(stem); }

  private String named(String md, boolean all) {
    String out = AiMd.named(md, this::stems, all);
    if (!out.equals(md)) AiCuts.note("파일 이름", "확장자 없이 적은 이름을 소스의 파일로 봄: " + String.join(", ", AiMd.targets(out)));
    Set<String> aside = all ? AiMd.aside(out) : Set.of();
    if (!aside.isEmpty()) AiCuts.note("고칠 파일로 세지 않음", "고칠 곳에 이름만 나온 파일: " + String.join(", ", aside));
    return out;
  }

  /** 고칠 곳에 적었지만 소스에 없는 경로들. 이름이 같은 파일이 있으면 그 경로도 적는다. */
  private List<String> absent(String md) {
    List<String> out = new ArrayList<>();
    if (tools == null) return out;
    for (String path : AiMd.paths(md)) {
      List<String> alike = tools.elsewhere(path);
      if (alike != null) out.add(path + (alike.isEmpty() ? "" : " (이름이 같은 파일: " + String.join(", ", alike) + ")"));
    }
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

  /**
   * 정리 paper 대로 고친 코드를 파일 하나씩 받아 그때마다 hands 로 소스에 넣는다. 맞지 않으면 바로 고치게 하고, 다 쓰면 한 번 되짚게 한다.
   * 한꺼번에 여러 파일을 쓴 답도 받는다. paper 가 비었으면 정리 없이 바로 쓰는 일이다.
   */
  public Coded code(String paper, Hands hands) throws IOException, InterruptedException {
    String md = named(paper, true);
    Map<String, String> passed = new LinkedHashMap<>();
    Said r = headed(say());
    if (!stop.get() && !written(r.text())) {
      int size = msgs.size();
      AiCuts.note("코드 없음", "진행하라고 했는데 코드 없이 답해 다시 물음");
      view.again("코드를 쓰는 중…");
      Said s = more("진행하라는 말을 받았다. 정리나 설명을 다시 쓰지 말고 고치는 꼴대로 코드를 지금 쓴다. 정말 고칠 것이 없으면 까닭을 한 줄로 적는다.");
      if (s != null && (stop.get() || written(s.text()))) r = s;
      else if (s != null) back(size, r.text());
    }
    if (stop.get() || !written(r.text())) return new Coded(new Said(r.text(), stop.get()), left(md, Set.of(), passed), half, failed);
    Put p = put(hands, r);
    int still = 0;
    for (List<String> rest = rest(md, p, passed); going() && !rest.isEmpty(); ) {
      Said s = more("[Moa] 소스에 넣었다. 남은 파일: " + String.join(", ", rest) + "\n" + (p.later().isBlank() ? "" : "남은 파일까지 고친 뒤에는 이것도 맞아야 한다.\n" + p.later().strip() + "\n")
                    + "이 가운데 불리는 쪽 파일 하나만 이어서 쓴다. 이미 쓴 파일은 다시 쓰지 않는다. 정말 고칠 것이 없는 파일이면 파일 이름과 까닭을 한 줄로 적는다.");
      if (!going()) break;
      if (written(s.text())) {
        p = put(hands, s);
        still = rest(md, p, passed).size() < rest.size() ? 0 : still + 1;
        if (still == STILL) {
          AiCuts.note("고치지 않은 파일", STILL + "번 물어도 다른 파일만 써서 넘김: " + rest.get(0));
          passed.put(rest.get(0), "");
          still = 0;
        }
      }
      else {
        Map<String, String> no = kept(s.text(), rest, AiMd.targets(md));
        passed.putAll(no);
        AiCuts.note("고치지 않은 파일", "AI 가 코드 없이 답해 넘김: " + String.join(", ", no.keySet()) + " / " + s.text());
      }
      rest = rest(md, p, passed);
    }
    // 다른 파일만 써서 넘긴 것은 그 파일만 짚어 한 번 더 시킨다.
    for (String f : List.copyOf(passed.keySet())) {
      if (!passed.get(f).isEmpty() || !left(md, p.files(), passed).containsKey(f)) continue;
      Said s = going() ? more("[Moa] 정리에 있는 " + f + " 을(를) 아직 쓰지 않았다. 이번에는 이 파일만 쓴다. 정말 고칠 것이 없으면 까닭을 한 줄로 적는다.") : null;
      if (!going()) break;
      if (written(s.text())) p = put(hands, s);
      else passed.put(f, s.text().strip().lines().findFirst().orElse(""));
      AiCuts.note("고치지 않은 파일", "짚어서 다시 시킴: " + f + (left(md, p.files(), passed).containsKey(f) ? " / 그래도 쓰지 않음" : " / 씀"));
    }
    String asked = "";
    for (int go = 0; go < BUILDS && going() && !p.later().isBlank() && !p.later().equals(asked); go++) {
      asked = p.later();
      Said s = more(asked.strip() + "\n틀린 곳만 고치는 꼴대로 고친다. SEARCH 에는 지금 소스의 줄을 적는다. 그대로 두어야 맞는 것이면 까닭만 한 줄로 적는다.");
      if (!going() || !written(s.text())) break;
      p = put(hands, s);
    }
    if (going() && !md.isBlank()) p = proved(hands, p);
    String told = "";
    // 엔진이 답하지 못해 그만둬도 다 쓴 코드면 컴파일은 해 본다.
    for (int go = 0; !stop.get() && (failed.isEmpty() || rest(md, p, passed).isEmpty()); go++) {
      String errors = hands.built();
      if (errors.isBlank() || !going()) break;
      if (go == BUILDS || errors.equals(told)) {
        AiCuts.note("컴파일 에러", go == BUILDS ? BUILDS + "번 고쳐도 남음" : "고쳐도 같은 에러라 그만 물음");
        break;
      }
      told = errors;
      Said s = more("[Moa] 고친 소스를 임시 폴더에서 컴파일했다. 고치기 전에는 없던 에러다.\n" + errors.strip() + "\n원인이 있는 파일을 고치는 꼴대로 고친다. 이번에는 파일이 여럿이어도 된다. SEARCH 에는 지금 소스의 줄을 적는다. 이름을 지어내지 말고, 모르는 것은 도구로 찾아본다.");
      if (!going() || !written(s.text())) break;
      p = put(hands, s);
    }
    return new Coded(new Said(msgs.getLast().content(), stop.get()), left(md, p.files(), passed), half, failed);
  }

  /** 엔진이 답하지 못했거나 더 물을 자리가 없어 그만둔 까닭. 없으면 빈 글. */
  private String failed = "";

  private final Set<String> half = new LinkedHashSet<>();
  /** 앞의 답까지 고친 파일들. */
  private Set<String> wrote = Set.of();

  private boolean going() { return !stop.get() && failed.isEmpty(); }

  /** 답을 소스에 넣고, 맞지 않는 곳은 바로 고치게 한다. */
  private Put put(Hands hands, Said r) throws IOException, InterruptedException {
    Put p = hands.put(whole(r), false);
    boolean part = cut(r);
    String text = r.text();
    for (int go = 0; go < FIXES && going() && (cut(r) || !p.wrong().isBlank()); go++) {
      Said s = more((cut(r) ? UNFINISHED : "") + p.wrong());
      if (!going()) break;
      r = s;
      if (!written(s.text())) {
        AiCuts.note("맞지 않는 곳", "AI 가 고치지 않고 답함: " + s.text());
        break;
      }
      part = cut(s);
      text = s.text();
      p = hands.put(whole(s), true);
    }
    if (part && !stop.get()) {
      // 끊긴 묶음 위에 마지막으로 적은 파일이다. 아직 하나도 넣지 못한 파일이면 고치지 않은 파일로 알린다.
      List<String> named = AiLinks.files(told(finished(text)));
      Set<String> files = new LinkedHashSet<>(p.files());
      if (named.isEmpty()) files.removeAll(wrote);
      else files.removeIf(f -> !("/" + f).endsWith("/" + named.getLast()));
      AiCuts.note("끊긴 답", "이어 쓰지 않아 일부만 고쳤을 수 있음: " + String.join(", ", files));
      half.addAll(files);
    }
    wrote = p.files();
    return p;
  }

  /** 사용자가 멈춘 것이 아니라 길이 한도에서 끊긴 답인가. */
  private boolean cut(Said s) { return s.stopped() && !stop.get(); }

  /** 끊긴 답이면 끝까지 쓴 묶음과 코드 블록까지만. */
  private String whole(Said s) {
    if (!cut(s)) return s.text();
    String out = finished(s.text());
    if (out.length() < s.text().length()) AiCuts.note("끊긴 답", "끝까지 쓰지 못한 묶음을 뺌: " + s.text().substring(out.length()));
    return out;
  }

  /** 답에서 묶음과 코드 블록을 뺀 말. */
  private static String told(String text) {
    StringBuilder b = new StringBuilder(text);
    List<int[]> blocks = AiEdits.blocks(text);
    for (int k = blocks.size() - 1; k >= 0; k--) b.delete(blocks.get(k)[0], blocks.get(k)[1]);
    StringBuilder out = new StringBuilder();
    for (AiMarkdown.Block one : AiMarkdown.parse(b.toString())) if (!one.code()) out.append(one.text()).append('\n');
    return out.toString();
  }

  static String finished(String text) {
    int open = text.lastIndexOf("<<<<<<<");
    String out = open >= 0 && text.indexOf(">>>>>>>", open) < 0 ? text.substring(0, open) : text;
    boolean fenced = out.lines().filter(l -> l.strip().startsWith("```")).count() % 2 == 1;
    // 묶음을 잘라 냈으면 그 묶음을 연 줄만 남는다.
    return fenced ? out.substring(0, out.lastIndexOf("```")) : out;
  }

  /** 다 쓴 뒤 한 번 되짚어 틀린 곳을 고치게 한다. */
  private Put proved(Hands hands, Put p) throws IOException, InterruptedException {
    int size = msgs.size();
    String last = msgs.getLast().content();
    view.again("쓴 코드를 정리와 맞춰 보는 중…");
    Said s = more(PROOF);
    boolean fixes = going() && written(s.text());
    AiCuts.note("코드 되짚기", fixes ? "틀린 곳을 고침" : going() ? "고칠 것이 없다고 함" : "끝까지 받지 못함");
    if (fixes) return put(hands, s);
    back(size, last);
    return p;
  }

  /** 이어서 묻는다. 물을 자리가 없거나 엔진이 답하지 못하면 물은 것을 없던 일로 하고 null 을 돌려주며 failed 에 까닭을 남긴다. 앞에서 고친 파일은 그대로 쓴다. */
  private @Nullable Said more(String text) throws InterruptedException {
    // 물을 글과 답을 받을 자리까지 셈해 비운다.
    double need = (text.length() + ROOM) / AiTools.PER_TOKEN + 1;
    used = AiTools.forget(msgs, 0, used + need, limit) - need;
    if (left() - text.length() <= ROOM) {
      AiCuts.note("자리 모자람", "더 묻지 못함: " + text);
      failed = "모델이 한 번에 읽는 길이를 다 써서 여기서 멈췄습니다.";
      return null;
    }
    int size = msgs.size();
    String last = msgs.getLast().content();
    try {
      return headed(ask(text));
    }
    catch (IOException e) {
      failed = AiChat.why(e);
      AiCuts.note("실패", "더 묻지 못함: " + failed);
      back(size, last);
      return null;
    }
  }

  private static final Pattern SENTENCE = Pattern.compile("\\R|(?<=[.!])\\s+");
  private static final Pattern LEAVES = Pattern.compile("그대로|이미|불필요|필요\\S*\\s*없|않아도");

  /** 코드 없이 답한 글에서 고칠 것이 없다고 한 파일(rest 가운데) → 그 말. 알 수 없으면 첫 파일을 넘긴다. all 은 정리의 모든 파일. */
  static Map<String, String> kept(String text, List<String> rest, Set<String> all) {
    Map<String, String> no = new LinkedHashMap<>();
    Map<String, String> named = new LinkedHashMap<>();
    for (String f : rest) {
      // 이름이 같은 파일이 또 있으면 경로까지 같아야 그 파일이다.
      boolean one = all.stream().filter(o -> name(o).equalsIgnoreCase(name(f))).count() == 1;
      Pattern p = Pattern.compile("(?<![\\w$.-])" + Pattern.quote(one ? name(f) : f) + "(?!\\w)");
      for (String l : SENTENCE.split(text)) {
        if (!p.matcher(l).find()) continue;
        String said = l.strip().replaceFirst("^(?:[-*•]|\\d{1,2}[.)])\\s+", "");
        named.putIfAbsent(f, said);
        if (AiMd.keeps(l) || LEAVES.matcher(l).find()) no.putIfAbsent(f, said);
      }
    }
    if (!no.isEmpty()) return no;
    return named.isEmpty() ? Map.of(rest.get(0), text.strip().lines().findFirst().orElse("").strip()) : named;
  }

  private static String name(String path) { return path.substring(path.lastIndexOf('/') + 1); }

  /** 아직 쓰지 않았고 AI 가 고칠 것이 없다고 하지도 않은 파일들. */
  private static List<String> rest(String md, Put p, Map<String, String> passed) {
    List<String> out = new ArrayList<>(left(md, p.files(), passed).keySet());
    out.removeAll(passed.keySet());
    return out;
  }

  /** 정리에 고치거나 만들기로 적었는데 done(경로들)에 없는 파일 → 까닭(passed 에 없으면 빈 글). */
  static Map<String, String> left(String md, Set<String> done, Map<String, String> passed) {
    Map<String, String> out = new LinkedHashMap<>();
    Set<String> all = AiMd.targets(md);
    for (String t : all) {
      // 이름이 같은 파일이 정리에 하나뿐이면 경로를 달리 적었어도 그 파일이다.
      boolean one = all.stream().filter(o -> name(o).equalsIgnoreCase(name(t))).count() == 1;
      if (done.stream().noneMatch(d -> ("/" + d).toLowerCase().endsWith("/" + t.toLowerCase()) || one && name(d).equalsIgnoreCase(name(t)))) out.put(t, passed.getOrDefault(t, ""));
    }
    return out;
  }

  private static boolean written(String text) { return text.contains("```") || AiMd.coded(text); }

  private static Said headed(Said s) { return new Said(AiEdits.headed(s.text()), s.stopped()); }
}
