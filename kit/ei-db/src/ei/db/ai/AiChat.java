package ei.db.ai;

import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.NoSuchFileException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.stream.Stream;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 엔진(llama-server 의 OpenAI 모양 /v1/chat/completions)에 대화를 보내고 답을 조각마다 받는다.
 * 화면 스레드에서 부르지 않는다. stop 이 켜지면 다음 조각에서 멈춘다.
 */
public final class AiChat {
  private AiChat() {}

  /**
   * images: 붙인 그림(data:image/png;base64,…). 그림 읽기 보조 파일(mmproj)로 켠 엔진만 받는다.
   * thought: 그 답을 쓰기 전에 생각한 글(없으면 빈 글), more: AI 가 달라고 해서 보낸 글.
   * calls: 그 답이 부른 도구들, of: 이 글이 결과인 도구 호출(도구 결과가 아니면 null).
   */
  public record Message(String role, String content, List<String> images, String thought, boolean more, List<Call> calls, @Nullable Call of) {
    public Message(String role, String content, List<String> images) { this(role, content, images, "", false, List.of(), null); }
    public static Message more(String text) { return new Message("user", text, List.of(), "", true, List.of(), null); }
    /** AI 가 보낸 답. */
    public static Message answer(Answer a) { return new Message("assistant", a.text(), List.of(), a.thought(), false, a.calls(), null); }
    /** 도구 호출 c 의 결과. */
    public static Message result(Call c, String text) { return new Message(TOOL, text, List.of(), "", false, List.of(), c); }
    public Message thought(String text) { return new Message(role, content, images, text, more, calls, of); }
    public Message content(String text) { return new Message(role, text, images, thought, more, calls, of); }
    public Message bare() { return new Message(role, content, List.of(), thought, more, calls, of); }
    public static Message system(String text) { return new Message("system", text, List.of()); }
    public static Message user(String text) { return new Message("user", text, List.of()); }
    public static Message user(String text, List<String> images) { return new Message("user", text, List.copyOf(images)); }
    public static Message assistant(String text) { return new Message("assistant", text, List.of()); }
  }

  /** 받은 조각. thinking 이면 답하기 전의 생각 글이다. */
  public record Piece(boolean thinking, String text) {}

  /** 모델이 부른 도구 하나. args 는 인자 이름 → 값, json 은 받은 인자 글 그대로. 인자를 읽지 못했으면 args 가 null 이고 json 은 빈 객체다. */
  public record Call(String id, String name, @Nullable Map<?, ?> args, String json) {}

  /** 답 하나: 쓴 글 · 그 전에 생각한 글 · 부른 도구들. */
  public record Answer(String text, String thought, List<Call> calls) {}

  /** 도구 결과의 역할 이름. */
  public static final String TOOL = "tool";

  /** 한 답에서 받는 도구 호출 수. 이보다 많이 늘어놓으면 거기서 그만 받고 앞의 것만 쓴다(같은 검색을 경로만 바꿔 수백 줄 쏟는 모델이 있다). */
  static final int CALLS = 16;

  /** 엔진이 요청을 받지 않았을 때 오류 글의 앞머리. */
  public static final String REFUSED = "엔진이 오류로 답했습니다(";

  /** 엔진의 글 길이를 다 써서 답이 도중에 끊겼다. text 는 그때까지 받은 답. */
  public static final class Cut extends IOException {
    public final String text;
    /** 같은 글을 되풀이해서 Moa 가 끊었는가. */
    public final boolean looped;

    Cut(String text) {
      super("답변이 도중에 끊겼습니다. 엔진이 한 번에 다룰 수 있는 길이를 다 썼습니다. 질문이나 붙인 소스를 나눠 다시 보내세요.");
      this.text = text;
      this.looped = false;
    }

    Cut(String text, boolean looped) {
      super("답변을 도중에 끊었습니다. 모델이 같은 글을 되풀이했습니다. 다시 보내거나 생각 깊이 · 모델을 바꿔 보세요.");
      this.text = text;
      this.looped = looped;
    }
  }

  /** 보낸 글이 엔진이 한 번에 읽을 수 있는 길이를 넘었다. */
  public static final class Over extends IOException {
    Over(String message) { super(message); }
  }

  /** 사용자에게 보일 실패 이유. 글이 없는 에러면 에러 이름. */
  public static String why(Throwable e) {
    // 파일 에러는 글에 경로만 들어 있다.
    if (e instanceof FileSystemException f && f.getReason() == null) {
      return (e instanceof AccessDeniedException ? "쓰거나 읽을 권한이 없습니다" : e instanceof NoSuchFileException ? "파일이나 폴더가 없습니다"
              : e instanceof FileAlreadyExistsException ? "같은 이름의 파일이 이미 있습니다" : e.getClass().getSimpleName()) + ": " + f.getFile();
    }
    return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
  }

  /** 생각하지 않는다 · 모델이 정한 만큼 생각한다. */
  public static final String OFF = "off";
  public static final String ON = "on";

  /** 연결이 안 되면 바로 실패로 본다. 답은 길게 생각할 수 있어 읽기 시간은 두지 않는다. */
  private static final Duration CONNECT = Duration.ofSeconds(5);
  private static final long STOP_POLL_MILLIS = 200;
  static final String TOOL_OPEN = "<tool_response>";
  private static final String TOOL_CLOSE = "</tool_response>";
  private static final String DATA = "data:";
  /** 꺼지는 엔진이 보내는 에러. */
  private static final String CLOSING = "shutting down";
  private static final String DONE = "[DONE]";
  /** 보낸 글이 너무 길 때 엔진이 주는 에러 이름. */
  private static final String TOO_LONG = "exceed_context_size_error";

  /** Qwen 이 권하는 값: 생각 켬 0.6 / 0.95, 끔 0.7 / 0.8, top_k 20. */
  static String body(List<Message> messages, boolean thinking) {
    return body(messages, thinking, null);
  }

  /** temperature 가 null 이면 위 권하는 값. */
  static String body(List<Message> messages, boolean thinking, Double temperature) {
    return body(messages, thinking ? ON : OFF, temperature);
  }

  static String body(List<Message> messages, String effort, Double temperature) { return body(messages, effort, temperature, false); }

  /** own 이면 모델 파일에 권하는 값이 들어 있어 Qwen 의 값을 보내지 않는다(엔진이 모델의 값을 쓴다). */
  static String body(List<Message> messages, String effort, Double temperature, boolean own) { return body(messages, effort, temperature, own, 0); }

  /** most: 답(생각 글 포함)의 토큰 한도. 0 이면 엔진이 다룰 수 있는 데까지. */
  static String body(List<Message> messages, String effort, Double temperature, boolean own, int most) { return body(messages, effort, temperature, own, most, null); }

  /** tools: AI 가 부를 수 있는 도구들(OpenAI 방식 tools 배열). null 이면 글로만 받는다. */
  static String body(List<Message> messages, String effort, Double temperature, boolean own, int most, String tools) {
    boolean thinking = !OFF.equals(effort);
    StringBuilder b = new StringBuilder("{\"model\":\"moa\",\"stream\":true,\"return_progress\":true,\"messages\":[");
    for (int k = 0; k < messages.size(); k++) {
      Message m = messages.get(k);
      if (k > 0) b.append(',');
      b.append("{\"role\":").append(Json.quote(m.role())).append(",\"content\":");
      if (m.images().isEmpty()) b.append(Json.quote(m.content()));
      else {
        b.append("[{\"type\":\"text\",\"text\":").append(Json.quote(m.content())).append('}');
        for (String img : m.images()) b.append(",{\"type\":\"image_url\",\"image_url\":{\"url\":").append(Json.quote(img)).append("}}");
        b.append(']');
      }
      if (!m.thought().isEmpty()) b.append(",\"reasoning_content\":").append(Json.quote(m.thought()));
      if (!m.calls().isEmpty()) {
        b.append(",\"tool_calls\":[");
        for (int c = 0; c < m.calls().size(); c++) {
          Call one = m.calls().get(c);
          b.append(c > 0 ? "," : "").append("{\"id\":").append(Json.quote(one.id())).append(",\"type\":\"function\",\"function\":{\"name\":").append(Json.quote(one.name())).append(",\"arguments\":").append(Json.quote(one.json())).append("}}");
        }
        b.append(']');
      }
      if (m.of() != null) b.append(",\"tool_call_id\":").append(Json.quote(m.of().id())).append(",\"name\":").append(Json.quote(m.of().name()));
      b.append('}');
    }
    b.append(']');
    if (temperature != null || !own) b.append(",\"temperature\":").append(temperature != null ? String.valueOf(temperature) : thinking ? "0.6" : "0.7");
    if (!own) b.append(",\"top_p\":").append(thinking ? "0.95" : "0.8").append(",\"top_k\":20");
    if (most > 0) b.append(",\"max_tokens\":").append(most);
    if (tools != null) b.append(",\"tools\":").append(tools).append(",\"tool_choice\":\"auto\",\"parallel_tool_calls\":true");
    b.append(",\"chat_template_kwargs\":{\"enable_thinking\":").append(thinking).append(!thinking || ON.equals(effort) ? "" : ",\"reasoning_effort\":" + Json.quote(effort)).append("}}");
    return b.toString();
  }

  /**
   * 대화를 보내고 조각을 onPiece 로 넘긴다. 끝까지 받으면 답 전체(생각 글 제외)를 돌려준다.
   * 엔진이 오류로 답하면 IOException(엔진이 준 글).
   */
  public static String send(int port, List<Message> messages, boolean thinking, AtomicBoolean stop, Consumer<Piece> onPiece)
    throws IOException, InterruptedException {
    return send(port, messages, thinking, null, stop, onPiece, t -> {});
  }

  /** effort 는 OFF · ON 이나 AiEngine.efforts 가 준 단계. */
  public static String send(int port, List<Message> messages, String effort, AtomicBoolean stop, Consumer<Piece> onPiece)
    throws IOException, InterruptedException {
    return send(port, messages, effort, null, stop, onPiece, t -> {});
  }

  /** onTimings 는 엔진이 끝에 주는 수치({@link AiSpeed}), onRead 는 엔진이 보낸 글을 읽은 정도(%). 옛 엔진은 알려 주지 않는다. */
  public static String send(int port, List<Message> messages, String effort, AtomicBoolean stop, Consumer<Piece> onPiece, Consumer<Object> onTimings, IntConsumer onRead)
    throws IOException, InterruptedException {
    return send(port, messages, effort, null, 0, null, stop, onPiece, onTimings, onRead).text();
  }

  /** most: 답(생각 글 포함)의 토큰 한도. 넘기면 Cut. 끝내지 못하고 같은 말을 되풀이하는 모델을 멈춘다. */
  public static String send(int port, List<Message> messages, String effort, int most, AtomicBoolean stop, Consumer<Piece> onPiece, Consumer<Object> onTimings, IntConsumer onRead)
    throws IOException, InterruptedException {
    return send(port, messages, effort, null, most, null, stop, onPiece, onTimings, onRead).text();
  }

  /** AI 가 tools 의 도구를 부를 수 있는 대화. 도구를 불렀으면 답의 calls 에 있다. */
  public static Answer talk(int port, List<Message> messages, String effort, int most, @Nullable String tools, AtomicBoolean stop, Consumer<Piece> onPiece, Consumer<Object> onTimings, IntConsumer onRead)
    throws IOException, InterruptedException {
    return send(port, messages, effort, null, most, tools, stop, onPiece, onTimings, onRead);
  }

  public static String send(int port, List<Message> messages, boolean thinking, Double temperature, AtomicBoolean stop,
                            Consumer<Piece> onPiece, Consumer<Object> onTimings) throws IOException, InterruptedException {
    return send(port, messages, thinking ? ON : OFF, temperature, stop, onPiece, onTimings);
  }

  private static String send(int port, List<Message> messages, String effort, Double temperature, AtomicBoolean stop,
                            Consumer<Piece> onPiece, Consumer<Object> onTimings) throws IOException, InterruptedException {
    return send(port, messages, effort, temperature, 0, null, stop, onPiece, onTimings, n -> {}).text();
  }

  /** temperature 가 null 이면 권하는 값. onTimings 는 엔진이 끝에 주는 수치(timings 객체: 읽은 · 만든 조각 수, 속도). */
  private static Answer send(int port, List<Message> messages, String effort, Double temperature, int most, @Nullable String tools, AtomicBoolean stop,
                            Consumer<Piece> onPiece, Consumer<Object> onTimings, IntConsumer onRead) throws IOException, InterruptedException {
    HttpClient client = HttpClient.newBuilder().connectTimeout(CONNECT).build();
    // 멈춤은 첫 조각을 기다리는 중(긴 글을 읽는 중)에도 바로 듣게 연결을 끊는다. 끊기면 엔진도 그 답을 그만 만든다.
    Thread watcher = Thread.ofVirtual().start(() -> {
      try {
        while (!stop.get()) Thread.sleep(STOP_POLL_MILLIS);
        client.shutdownNow();
      }
      catch (InterruptedException e) {
        // 답을 다 받아 지켜보기를 끝낸다.
      }
    });
    StringBuilder answer = new StringBuilder();
    StringBuilder thought = new StringBuilder();
    TreeMap<Integer, String[]> calling = new TreeMap<>();
    boolean full = false;
    boolean ended = false;
    boolean looped = false;
    AiRepeat repeat = new AiRepeat();
    try {
      HttpRequest req = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/v1/chat/completions"))
        .header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(body(thought(messages) && AiEngine.dropsThoughts(port) ? marked(messages) : messages, OFF.equals(effort) ? AiEngine.least(port) : effort, temperature, AiEngine.ownSampling(port), most, tools), StandardCharsets.UTF_8))
        .build();
      HttpResponse<Stream<String>> res;
      try {
        res = client.send(req, HttpResponse.BodyHandlers.ofLines());
      }
      catch (IOException e) {
        throw lost(e);
      }
      try (Stream<String> lines = res.body()) {
        if (res.statusCode() != 200) {
          String body = String.join("\n", lines.toList());
          String why = REFUSED + res.statusCode() + "): " + errorText(body);
          throw body.contains(TOO_LONG) ? new Over(why) : new IOException(why);
        }
        for (String line : (Iterable<String>)lines::iterator) {
          if (stop.get()) break;
          Piece p;
          try {
            Object timings = timings(line);
            if (timings != null) onTimings.accept(timings);
            int read = read(line);
            if (read >= 0) onRead.accept(read);
            full |= full(line);
            ended |= line.contains("\"finish_reason\":\"");
            if (tools != null) calls(line, calling);
            if (calling.size() > CALLS) {
              // 마지막 것은 아직 다 오지 않았다.
              calling.remove(calling.lastKey());
              ended = true;
              break;
            }
            p = piece(line);
          }
          catch (IllegalArgumentException | IllegalStateException e) {
            if (String.valueOf(e.getMessage()).contains(CLOSING)) throw lost(new IOException(e.getMessage()));
            throw new IOException("엔진 답을 읽지 못했습니다: " + e.getMessage(), e);
          }
          if (p == null) {
            if (line.startsWith(DATA) && line.substring(DATA.length()).trim().equals(DONE)) {
              ended = true;
              break;
            }
            continue;
          }
          (p.thinking() ? thought : answer).append(p.text());
          onPiece.accept(p);
          if (repeat.add(p.text())) {
            looped = true;
            ended = true;
            break;
          }
        }
        // 끝났다는 표시 없이 끊기면 답이 덜 온 것이다.
        if (!ended && !stop.get()) throw lost(new IOException("답이 끝나기 전에 끊김"));
      }
    }
    catch (IOException | UncheckedIOException e) {
      if (!stop.get()) throw e instanceof UncheckedIOException u ? lost(u.getCause()) : (IOException)e;
    }
    finally {
      watcher.interrupt();
      client.shutdownNow();
    }
    if (looped && !stop.get()) throw new Cut(answer.toString(), true);
    if (full && !stop.get()) throw new Cut(answer.toString());
    return new Answer(answer.toString(), thought.toString(), stop.get() ? List.of() : called(calling));
  }

  /** 스트림 한 줄에 든 도구 호출 조각을 모은다: 칸 번호 → {이름, 인자 글, 호출 id}. 인자 글은 여러 줄에 나뉘어 온다. */
  static void calls(String line, Map<Integer, String[]> into) {
    if (!line.startsWith(DATA) || !line.contains("\"tool_calls\"")) return;
    if (!(Json.at(Json.parse(line.substring(DATA.length()).trim()), "choices", 0, "delta", "tool_calls") instanceof List<?> list)) return;
    for (Object c : list) {
      String[] one = into.computeIfAbsent(Json.at(c, "index") instanceof Number n ? n.intValue() : 0, k -> new String[] {"", "", ""});
      String name = Json.string(c, "function", "name");
      String args = Json.string(c, "function", "arguments");
      if (name != null && one[0].isEmpty()) one[0] = name;
      if (args != null) one[1] += args;
      String id = Json.string(c, "id");
      if (id != null && one[2].isEmpty()) one[2] = id;
    }
  }

  /** 모은 조각을 호출로. 인자가 JSON 으로 읽히지 않으면 args 가 null 이다(부른 쪽이 모델에게 알린다). */
  static List<Call> called(Map<Integer, String[]> calling) {
    List<Call> out = new ArrayList<>();
    for (String[] one : calling.values()) {
      if (one[0].isEmpty()) continue;
      String id = one[2].isEmpty() ? "call_" + out.size() : one[2];
      Call made = null;
      String said = escaped(one[1]);
      for (String text : new String[] {said.isBlank() ? "{}" : said, closed(said)}) {
        try {
          if (made == null && text != null && Json.parse(text) instanceof Map<?, ?> args) made = new Call(id, one[0], args, text);
        }
        catch (IllegalArgumentException | IllegalStateException e) {
          // 끊긴 인자다. 닫아서도 못 읽으면 아래에서 알린다.
        }
      }
      if (made == null) AiCuts.note("실패", "도구 호출 " + one[0] + " 의 인자를 읽지 못함: " + one[1]);
      out.add(made == null ? new Call(id, one[0], null, "{}") : made);
    }
    return out;
  }

  private static final Pattern ESCAPE = Pattern.compile("\\\\(.)", Pattern.DOTALL);

  /** JSON 에 없는 \\d · \\( 를 글자 그대로의 역슬래시로. 정규식을 적을 때 역슬래시를 하나만 쓰는 모델이 있다. */
  static String escaped(String args) {
    return ESCAPE.matcher(args).replaceAll(m -> Matcher.quoteReplacement("\"\\/bfnrtu".contains(m.group(1)) ? m.group() : "\\" + m.group()));
  }

  /** 괄호만 덜 닫힌 인자 글을 닫은 것. 따옴표 안에서 끊긴 글은 값이 잘린 것이라 닫지 않는다(null). */
  static String closed(String args) {
    StringBuilder open = new StringBuilder();
    boolean quoted = false;
    for (int i = 0; i < args.length(); i++) {
      char c = args.charAt(i);
      if (quoted) {
        if (c == '\\') i++;
        else if (c == '"') quoted = false;
      }
      else if (c == '"') quoted = true;
      else if (c == '{') open.append('}');
      else if (c == '[') open.append(']');
      else if ((c == '}' || c == ']') && !open.isEmpty()) open.setLength(open.length() - 1);
    }
    if (quoted || open.isEmpty()) return null;
    return args.stripTrailing().replaceFirst("[,:]$", "") + open.reverse();
  }

  private static IOException lost(IOException e) {
    return new IOException("엔진과 연결이 끊겼습니다. 엔진이 꺼졌으면 다시 보낼 때 새로 켭니다. (" + why(e) + ")", e);
  }

  /**
   * 사용자 말이 새로 오면 앞의 생각 글을 버리는 모델(Qwen)에서, 달라고 해서 보낸 글은 도구가 준 결과로 표시한다. 그러면 생각 글이 남는다.
   */
  static List<Message> marked(List<Message> messages) {
    List<Message> out = new ArrayList<>();
    for (Message m : messages) out.add(m.more() ? m.content(TOOL_OPEN + "\n" + m.content().strip() + "\n" + TOOL_CLOSE) : m);
    return out;
  }

  private static boolean thought(List<Message> messages) {
    for (Message m : messages) if (!m.thought().isEmpty()) return true;
    return false;
  }

  /** 스트림 한 줄이, 글 길이를 다 써서 답을 끝냈다고 알리는가. */
  static boolean full(String line) {
    return line.startsWith(DATA) && line.contains("\"length\"") && "length".equals(Json.string(Json.parse(line.substring(DATA.length()).trim()), "choices", 0, "finish_reason"));
  }

  /** 스트림 한 줄(data: {...})에서 조각. 조각이 없는 줄이면 null. */
  static Piece piece(String line) {
    if (!line.startsWith(DATA)) return null;
    String data = line.substring(DATA.length()).trim();
    if (data.isEmpty() || data.equals(DONE)) return null;
    Object root = Json.parse(data);
    String error = Json.string(root, "error", "message");
    if (error != null) throw new IllegalStateException(error);
    String reasoning = Json.string(root, "choices", 0, "delta", "reasoning_content");
    if (reasoning != null && !reasoning.isEmpty()) return new Piece(true, reasoning);
    String content = Json.string(root, "choices", 0, "delta", "content");
    if (content != null && !content.isEmpty()) return new Piece(false, content);
    return null;
  }

  /** 스트림 한 줄의 timings 객체. 없으면 null. */
  static Object timings(String line) {
    if (!line.startsWith(DATA) || !line.contains("\"timings\"")) return null;
    return Json.at(Json.parse(line.substring(DATA.length()).trim()), "timings");
  }

  /** 스트림 한 줄이 알리는, 새로 읽을 글 가운데 읽은 정도(%). 없으면 -1. */
  static int read(String line) {
    if (!line.startsWith(DATA) || !line.contains("\"prompt_progress\"")) return -1;
    Object p = Json.at(Json.parse(line.substring(DATA.length()).trim()), "prompt_progress");
    if (!(Json.at(p, "total") instanceof Number total) || !(Json.at(p, "processed") instanceof Number done)) return -1;
    // 앞 질문에서 읽어 둔 것은 다시 읽지 않는다.
    long cache = Json.at(p, "cache") instanceof Number c ? c.longValue() : 0;
    long all = total.longValue() - cache;
    return all <= 0 ? -1 : (int)Math.clamp((done.longValue() - cache) * 100 / all, 0, 100);
  }

  static String errorText(String body) {
    try {
      if (TOO_LONG.equals(Json.string(Json.parse(body), "error", "type"))) return "보낸 글이 엔진이 한 번에 읽을 수 있는 길이를 넘었습니다. 붙여 넣은 글을 줄이거나 「새 대화」 를 눌러 나눠 물어보세요.";
      String m = Json.string(Json.parse(body), "error", "message");
      return m != null ? m : body;
    }
    catch (IllegalArgumentException e) {
      return body;
    }
  }
}
