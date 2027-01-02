package ei.db.ai;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * AI 도우미 폴더(engine · models)의 llama-server 를 켜고 끈다. 프로그램과 Moa 창이 같은 엔진 하나를 같이 쓴다.
 * 켠 엔진의 포트 · 프로세스 번호는 ~/.moa-ai/engine.txt 에 적는다. 포트는 켤 때마다 비어 있는 것을 받는다(다른 서버 포트와 겹치지 않게).
 * 다른 프로그램의 프로세스는 건드리지 않는다. 화면 스레드에서 부르지 않는다.
 */
public final class AiEngine {
  private AiEngine() {}

  /** 켜져 있는 엔진. */
  public record Running(int port, long pid, String model, String variant) {}

  /** 이 IDE 가 켠 엔진(pid)의 보조 모델. card 는 따로 올린 카드의 이름(큰 모델과 같은 카드면 빈 글), why 는 같이 켜지 못한 까닭(켜졌으면 null). */
  public record Drafted(long pid, String file, String card, String why) {}

  /** engine 아래 시도 순서: 그래픽 카드(CUDA) → CPU. */
  public static final List<String> VARIANTS = List.of("cuda", "cpu");
  static final String CPU = "cpu";
  public static final String MODELS = "models";
  private static final List<String> EFFORTS = List.of("minimal", "low", "medium", "high", "xhigh", "max");
  private static final String ENGINE = "engine";
  private static final String SERVER_EXE = "llama-server.exe";
  private static final String MODEL_EXT = ".gguf";
  private static final String VISION_PREFIX = "mmproj-";
  /** 나눠진 모델 파일: <이름>-00001-of-00002.gguf. 엔진에는 첫 파일만 넘기면 나머지는 엔진이 같은 폴더에서 찾는다. */
  private static final Pattern SHARD = Pattern.compile("(.+)-(\\d{5})-of-(\\d{5})\\.gguf", Pattern.CASE_INSENSITIVE);
  /** 모델 여러 개가 같이 쓰는 ngram 표 파일: <이름>-ngram-<정밀도>.gguf. models 나 models/ngram 에 둔다. */
  private static final Pattern NGRAM = Pattern.compile("(.+-)ngram-[^-]+\\.gguf", Pattern.CASE_INSENSITIVE);
  private static final String NGRAM_DIR = "ngram";
  private static final String STATE_FILE = "engine.txt";
  private static final String HELPER_FILE = "helper.txt";
  private static final String HOME_FILE = "home.txt";
  /** 9B 모델을 읽는 데 하드디스크에서는 몇 분 걸릴 수 있다. */
  private static final Duration LOAD_WAIT = Duration.ofMinutes(5);
  private static final long POLL_MILLIS = 500;
  private static final Duration PING = Duration.ofSeconds(2);
  /** 답을 만드는 중에는 확인 답이 늦을 수 있어 몇 번 더 묻고서야 멈춘 것으로 본다. */
  private static final int HEALTH_TRIES = 3;
  private static final Duration EXIT_WAIT = Duration.ofSeconds(10);
  private static final HttpClient PINGER = HttpClient.newBuilder().connectTimeout(PING).build();
  /** 대화 한 번에 넣을 글 길이(토큰). 붙여 넣은 오류 로그(영어 약 20만 자)까지 읽게. 대화 칸은 8비트로 줄여 담아 약 1 GB. */
  static final int CONTEXT = 65536;
  /** 카드 메모리가 넉넉할 때의 글 길이(토큰). 이어지는 소스를 자르지 않고 보낸다. */
  private static final int BIG_CONTEXT = 131072;
  /** BIG_CONTEXT 로 켤 때 모델 말고 카드에 더 있어야 하는 메모리(바이트). 글 칸이 약 2 GB 다. */
  private static final long BIG_ROOM = 3_000L * 1024 * 1024;
  /** 카드에 자리가 더 있을 때의 글 길이(토큰)와, 그때 모델 말고 더 있어야 하는 메모리(바이트). 글 칸이 약 4 GB 다. */
  private static final int LONG_CONTEXT = 262144;
  private static final long LONG_ROOM = 5_000L * 1024 * 1024;
  /** 글 길이를 토큰으로 재는 데 쓰는 글 길이(글자). */
  private static final int SAMPLE = 60_000;
  /** 보조 모델을 같이 켤 때 두 모델 말고 카드에 더 있어야 하는 메모리(바이트): 두 모델의 글 칸과 계산 자리. 모자라면 모델 일부가 CPU 로 가 더 느려진다. */
  private static final long DRAFT_ROOM = 1_000L * 1024 * 1024;
  /** 보조 모델까지 같은 카드에 두고 BIG_CONTEXT 로 켤 때 두 모델 말고 더 있어야 하는 메모리(바이트). */
  private static final long DRAFT_BIG_ROOM = 1_500L * 1024 * 1024;
  private static final String DRAFT_PREFIX = "dflash-";
  /** DFlash 계열(DFlash2 등) 보조 모델을 모두 켜는 이름. */
  private static final String DRAFT_TYPE = "draft-dflash";
  /** 앞 글에서 같은 자리를 찾아 그 뒤를 베껴 짐작하는 방법. 그래픽 메모리를 쓰지 않고, 찾은 자리가 있을 때는 보조 모델보다 먼저 쓴다. */
  private static final String COPY_TYPE = "ngram-mod";
  /** 엔진이 COPY_TYPE 을 몰라 켜지지 않았다. IDE 를 다시 켤 때까지 빼고 켠다. */
  private static boolean copyRefused;
  /** 보조 모델이 한 번에 미리 짐작하는 토큰 수. 더 길게 짐작하면 뒤쪽이 거의 버려져 느려진다. 보조 모델이 배운 수보다 크면 엔진이 줄인다. */
  private static final int DRAFT_MAX = 7;
  /** 같이 켜지 못한 보조 모델과 까닭. IDE 를 다시 켤 때까지 다시 해 보지 않는다. */
  private static Map.Entry<Path, String> draftFailed;
  private static volatile Drafted drafted;
  /** 모델 파일에 값이 없을 때 엔진이 쓰는 기본값. */
  private static final double ENGINE_TEMPERATURE = 0.8;
  private static final int ENGINE_TOP_K = 40;
  /** 파일 이름 끝의 정밀도: -Q4_K_M · -INT4-Q4_K · -BF16. */
  private static final Pattern PRECISION = Pattern.compile("(?i)(?:-(?:INT\\d+|NVFP\\d+|UD|B?F\\d+|I?Q\\d\\w*))+$");
  private static final String KV_TYPE = "q8_0";
  /** 앞 대화 재사용 저장 칸(MB). 기본 8 GB 는 회사 PC 메모리에 크다. */
  private static final int CACHE_RAM_MB = 1024;
  /** 작은 AI 의 글 길이(토큰)와 앞 대화 저장 칸(MB). 한 번 묻고 끝나는 일만 맡는다. */
  private static final int HELPER_CONTEXT = 32768;
  private static final int HELPER_CACHE_MB = 0;
  /** 작은 AI 에 맡기는 글 길이(글자). 한글로만 적혀도 HELPER_CONTEXT 안에서 답 쓸 자리가 남는다. */
  public static final int HELPER_LIMIT = 50_000;
  /** 작은 AI 를 켤 때 PC 에 남아 있어야 하는 메모리. */
  private static final long HELPER_MEMORY = 2_000L * 1024 * 1024;
  /** 엔진이 볼 그래픽 카드를 정하는 환경값(CUDA). 카드 uuid 를 쉼표로 잇는다. */
  private static final String VISIBLE_CARDS = "CUDA_VISIBLE_DEVICES";
  /** 엔진이 부르는 카드 이름. 뒤에 VISIBLE_CARDS 에 적은 차례(0부터)가 붙는다. */
  private static final String CUDA_DEVICE = "CUDA";
  /** 모델 파일을 읽는 법(--load-mode). 이 값을 모르는 옛 엔진도 켜지게 환경값으로 준다. */
  private static final String LOAD_MODE = "LLAMA_ARG_LOAD_MODE";
  private static final String NO_MAPPING = "none";
  /** 카드 메모리를 읽지 못할 때 카드에 올라가는 것으로 보는 몫(바이트, 6 GB 노트북 기준). 나머지는 PC 메모리에 남는다. */
  private static final long GPU_SHARE = 4_500L * 1024 * 1024;
  /** 모델 외에 엔진이 쓰는 메모리(대화 칸 약 1 GB · 그림 읽기 보조 파일 약 1 GB · 실행 파일). */
  private static final long OVERHEAD = 3_000L * 1024 * 1024;
  /** Windows 에서 DLL 을 못 찾아 시작조차 못 했을 때의 종료 번호(STATUS_DLL_NOT_FOUND). */
  private static final int DLL_NOT_FOUND = 0xC0000135;
  private static final int LOG_TAIL = 15;
  private static final int NTSTATUS_ERROR_TOP = 0xC;
  private static final int NTSTATUS_TOP_SHIFT = 28;

  /** ~/.moa-ai : 엔진 상태 · 기록 · 도우미 폴더 위치를 둔다. */
  public static Path stateDir() {
    return Path.of(System.getProperty("user.home"), ".moa-ai");
  }

  /** 도우미 폴더(engine · models 가 있는 곳). 프로그램이 켜질 때 적어 둔 자리. 없으면 null. */
  public static Path rememberedHome() {
    try {
      Path f = stateDir().resolve(HOME_FILE);
      if (!Files.isRegularFile(f)) return null;
      Path home = Path.of(Files.readString(f, StandardCharsets.UTF_8).trim());
      return isHome(home) ? home : null;
    }
    catch (IOException | RuntimeException e) {
      return null;
    }
  }

  public static void rememberHome(Path home) throws IOException {
    Files.createDirectories(stateDir());
    Files.writeString(stateDir().resolve(HOME_FILE), home.toAbsolutePath().toString(), StandardCharsets.UTF_8);
  }

  /** Windows 가 프로그램을 띄우지도 못했을 때(DLL 못 찾음 · 서명 막힘 · 초기화 실패)의 종료 번호인가: 0xC0000000 대. */
  public static boolean blockedExit(int code) {
    return code >>> NTSTATUS_TOP_SHIFT == NTSTATUS_ERROR_TOP;
  }

  /** 도우미 폴더 안의 엔진 실행 파일(variant 는 VARIANTS 중 하나). */
  public static Path serverExe(Path home, String variant) {
    return home.resolve(ENGINE).resolve(variant).resolve(SERVER_EXE);
  }

  public static boolean isHome(Path home) {
    return home != null && Files.isDirectory(home.resolve(ENGINE)) && Files.isDirectory(home.resolve(MODELS));
  }

  /** models 아래의 고를 수 있는 .gguf 파일(이름 순). 그림 읽기 보조 파일(mmproj-) · 답을 빠르게 하는 보조 모델(dflash-) · 나눠진 모델의 둘째 파일부터 · ngram 파일은 뺀다. */
  public static List<Path> models(Path home) throws IOException {
    List<Path> out = new ArrayList<>();
    Path dir = home.resolve(MODELS);
    if (!Files.isDirectory(dir)) return out;
    try (Stream<Path> files = Files.list(dir)) {
      for (Path p : (Iterable<Path>)files::iterator) {
        String name = p.getFileName().toString().toLowerCase(Locale.ROOT);
        if (name.endsWith(MODEL_EXT) && !name.startsWith(VISION_PREFIX) && !name.startsWith(DRAFT_PREFIX) && !isModelPart(name) && Files.isRegularFile(p)) out.add(p);
      }
    }
    out.sort(null);
    return out;
  }

  /** 화면에 보일 모델 이름: 확장자와 나뉜 파일 번호를 뺀다. */
  public static String shortName(String file) {
    return file.replaceFirst("(?i)(-\\d+-of-\\d+)?\\.gguf$", "");
  }

  /** 혼자서는 켤 수 없는 파일인가: 나눠진 모델의 둘째 파일부터, ngram 파일. */
  private static boolean isModelPart(String name) {
    Matcher shard = SHARD.matcher(name);
    if (shard.matches()) return Integer.parseInt(shard.group(2)) != 1;
    return NGRAM.matcher(name).matches();
  }

  /** 나눠진 모델에서 같은 폴더에 없는 파일 이름들. 나눠지지 않은 모델이면 비어 있다. */
  static List<String> missingShards(Path model) {
    List<String> out = new ArrayList<>();
    Matcher m = SHARD.matcher(model.getFileName().toString());
    if (!m.matches()) return out;
    int count = Integer.parseInt(m.group(3));
    for (int k = 2; k <= count; k++) {
      String name = String.format("%s-%05d-of-%s.gguf", m.group(1), k, m.group(3));
      if (!Files.isRegularFile(model.resolveSibling(name))) out.add(name);
    }
    return out;
  }

  /**
   * 모델과 짝인 ngram 파일: models 와 models/ngram 의 <이름>-ngram-<정밀도>.gguf 중 모델 파일 이름이 <이름>- 으로 시작하는 것. 없으면 null.
   * 예: Qwen4-35B-A3B-GSQ-RCO-IQ2_S-00001-of-00002.gguf ↔ ngram/Qwen4-35B-A3B-ngram-Q8_0.gguf.
   */
  static Path ngramFile(Path model) throws IOException {
    String name = model.getFileName().toString();
    for (Path dir : List.of(model.resolveSibling(NGRAM_DIR), model.toAbsolutePath().getParent())) {
      if (!Files.isDirectory(dir)) continue;
      try (Stream<Path> files = Files.list(dir)) {
        for (Path p : (Iterable<Path>)files.sorted()::iterator) {
          Matcher m = NGRAM.matcher(p.getFileName().toString());
          if (m.matches() && name.startsWith(m.group(1)) && Files.isRegularFile(p)) return p;
        }
      }
    }
    return null;
  }

  /** 엔진에 따로 넘길 ngram 파일. 나눠진 파일이 다 있으면 null. 빠진 파일을 ngram 파일로 채울 수 없으면 무엇이 없는지 IOException. */
  static Path separateNgram(Path model) throws IOException {
    List<String> missing = missingShards(model);
    if (missing.isEmpty()) return null;
    Path ngram = missing.size() == 1 ? ngramFile(model) : null;
    if (ngram != null) return ngram;
    throw new IOException("모델 파일이 빠졌습니다: " + String.join(", ", missing) + "\n" +
                          "이 파일을 " + model.toAbsolutePath().getParent() + " 에 넣으세요. " +
                          "이름에 ngram 이 든 파일을 따로 받는 모델(Qwen4 등)이면 그 파일을 이름 그대로 models\\ngram 폴더에 넣어도 됩니다.");
  }

  /**
   * 모델과 짝인 그림 읽기 보조 파일: 같은 폴더의 mmproj-<이름>-<정밀도>.gguf 중 모델 파일 이름이 <이름>- 으로 시작하는 것.
   * 예: Qwen3.5-9B-Q4_K_M.gguf ↔ mmproj-Qwen3.5-9B-F16.gguf. 정밀도가 둘 붙은 이름(-INT4-Q4_K)도 된다. 없으면 null(글만 받는다).
   */
  public static Path visionFile(Path model) throws IOException { return pair(model, VISION_PREFIX); }

  /** 모델과 짝인, 다음 글자를 미리 짐작해 답을 빠르게 하는 보조 모델: 같은 폴더의 dflash-<이름>-<정밀도>.gguf. 없으면 null. 답의 내용은 큰 모델이 정한다. */
  public static Path draftFile(Path model) throws IOException { return pair(model, DRAFT_PREFIX); }

  private static Path pair(Path model, String prefix) throws IOException {
    String name = model.getFileName().toString();
    Path dir = model.toAbsolutePath().getParent();
    if (dir == null) return null;
    try (Stream<Path> files = Files.list(dir)) {
      for (Path p : (Iterable<Path>)files::iterator) {
        String n = p.getFileName().toString();
        if (!n.toLowerCase(Locale.ROOT).startsWith(prefix) || !n.toLowerCase(Locale.ROOT).endsWith(MODEL_EXT)) continue;
        String stem = n.substring(prefix.length(), n.length() - MODEL_EXT.length());
        int dash = stem.lastIndexOf('-');
        if (dash > 0 && name.startsWith(stem.substring(0, dash + 1)) || name.startsWith(PRECISION.matcher(stem).replaceFirst("") + "-")) return p;
      }
    }
    return null;
  }

  /** 켜져 있고 답하는 엔진. 적어 둔 엔진이 꺼졌으면 기록을 지우고 비어 있음. */
  public static Optional<Running> running() { return running(STATE_FILE); }

  /** 켜져 있는 작은 AI. */
  public static Optional<Running> runningHelper() { return running(HELPER_FILE); }

  private static Optional<Running> running(String state) {
    Path f = stateDir().resolve(state);
    try {
      if (!Files.isRegularFile(f)) return Optional.empty();
      Running r = parseState(Files.readString(f, StandardCharsets.UTF_8));
      Optional<ProcessHandle> h = r == null ? Optional.empty() : ProcessHandle.of(r.pid()).filter(ProcessHandle::isAlive).filter(AiEngine::isEngine);
      if (h.isPresent()) {
        for (int k = 0; k < HEALTH_TRIES; k++) {
          if (healthy(r.port())) return Optional.of(r);
        }
        // 살아 있지만 답하지 않는 엔진은 끈다. 두고 새로 켜면 모델이 메모리에 두 번 올라간다.
        h.get().destroy();
        h.get().onExit().get(EXIT_WAIT.toMillis(), TimeUnit.MILLISECONDS);
      }
      Files.deleteIfExists(f);
    }
    catch (IOException | ExecutionException | TimeoutException e) {
      // 기록을 못 읽거나 못 지우면 켜진 엔진이 없는 것으로 본다(새로 켤 때 다시 쓴다).
    }
    catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
    return Optional.empty();
  }

  /** 생각을 끌 때 보낼 단계: AiChat.OFF. 끌 수 없는 모델이면 가장 얕은 단계. */
  static String least(int port) {
    List<String> all = efforts(port);
    return all.isEmpty() ? AiChat.OFF : all.get(0);
  }

  /** 켜진 모델이 받는 생각 단계(off · low · high · xhigh …, 얕은 것부터). 끌 수 없는 모델이면 off 가 없다. 단계가 없는 모델이거나 못 읽으면 빈 목록. */
  public static List<String> efforts(int port) {
    try {
      return parseEfforts(props(port));
    }
    catch (IOException | IllegalArgumentException | IllegalStateException e) {
      return List.of();
    }
    catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return List.of();
    }
  }

  /** 켜진 모델의 파일에 답 고르는 값(temperature · top_k)이 들어 있는가. 못 읽으면 false. */
  static boolean ownSampling(int port) {
    try {
      return parseOwnSampling(props(port));
    }
    catch (IOException | IllegalArgumentException | IllegalStateException e) {
      return false;
    }
    catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return false;
    }
  }

  /** 켜진 모델이 사용자 말 앞의 생각 글을 버리는가(도구가 준 결과 앞의 것은 남긴다). 못 읽으면 false. */
  static boolean dropsThoughts(int port) {
    try {
      return parseDropsThoughts(props(port));
    }
    catch (IOException | IllegalArgumentException | IllegalStateException e) {
      return false;
    }
    catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return false;
    }
  }

  static boolean parseDropsThoughts(String props) {
    String template = Json.string(Json.parse(props), "chat_template");
    return template != null && template.contains("startswith('" + AiChat.TOOL_OPEN + "')");
  }

  static boolean parseOwnSampling(String props) {
    Object params = Json.at(Json.parse(props), "default_generation_settings", "params");
    return Json.at(params, "temperature") instanceof Number t && Json.at(params, "top_k") instanceof Number k &&
           (Math.abs(t.doubleValue() - ENGINE_TEMPERATURE) > 0.001 || k.intValue() != ENGINE_TOP_K);
  }

  /** 엔진의 설정(/props). 엔진이 오류로 답하면 IOException. */
  private static String props(int port) throws IOException, InterruptedException {
    HttpRequest req = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/props")).timeout(PING).build();
    HttpResponse<String> res = PINGER.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    if (res.statusCode() != 200) throw new IOException("/props " + res.statusCode());
    return res.body();
  }

  /** 보조 모델 draft 를 큰 모델과 같은 카드에 같이 올릴 자리가 있는가. */
  static boolean drafts(long size, Path draft, List<AiGpus.Gpu> cards) throws IOException {
    return draft != null && !cards.isEmpty() && gpuShare(cards) >= size + Files.size(draft) + DRAFT_ROOM;
  }

  /** 크기가 size 인 모델을 cards 에 올릴 때의 글 길이(토큰). */
  static int context(long size, List<AiGpus.Gpu> cards) { return cards.isEmpty() ? CONTEXT : context(size, gpuShare(cards)); }

  /** 크기가 size 인 모델을 쓸 수 있는 메모리가 share 인 카드에 올릴 때의 글 길이(토큰). */
  static int context(long size, long share) { return share >= size + LONG_ROOM ? LONG_CONTEXT : share >= size + BIG_ROOM ? BIG_CONTEXT : CONTEXT; }

  /** 크기가 합쳐 size 인 큰 모델과 보조 모델을 한 카드에 올릴 때의 글 길이(토큰). */
  static int shared(long size, long share) { return share >= size + LONG_ROOM ? LONG_CONTEXT : share >= size + DRAFT_BIG_ROOM ? BIG_CONTEXT : CONTEXT; }

  /** 켜진 엔진에 한 번에 보낼 수 있는 글 길이. 소스는 한글이 많을수록 토큰이 많아, text 를 엔진에 재어 보고 정한다. */
  public static AiParts.Room room(int port, String text) {
    try {
      int context = parseContext(props(port));
      if (context <= 0) return AiParts.Room.BASE;
      String some = sample(text);
      if (some.isBlank()) return AiParts.Room.of(context, 0);
      HttpRequest count = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/tokenize")).timeout(PING).header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString("{\"content\":" + Json.quote(some) + "}", StandardCharsets.UTF_8)).build();
      HttpResponse<String> tokens = PINGER.send(count, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
      int n = tokens.statusCode() == 200 && Json.at(Json.parse(tokens.body()), "tokens") instanceof List<?> l ? l.size() : 0;
      return AiParts.Room.of(context, n == 0 ? 0 : (double)some.length() / n);
    }
    catch (IOException | IllegalArgumentException | IllegalStateException e) {
      return AiParts.Room.BASE;
    }
    catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return AiParts.Room.BASE;
    }
  }

  /** 긴 글에서 고르게 뽑은 SAMPLE 글자. */
  static String sample(String text) {
    if (text.length() <= SAMPLE) return text;
    StringBuilder b = new StringBuilder();
    int pieces = 12;
    int size = SAMPLE / pieces;
    for (int k = 0; k < pieces; k++) {
      int from = (int)((long)(text.length() - size) * k / (pieces - 1));
      b.append(text, from, from + size);
    }
    return b.toString();
  }

  /** 엔진의 글 길이(토큰). 모델이 받는 길이보다 크게 켜면 엔진이 줄인다. 못 읽으면 0. */
  /** 켜진 엔진이 한 번에 읽는 글 길이(토큰). 모르면 0. */
  public static int context(int port) {
    try {
      return parseContext(props(port));
    }
    catch (IOException | IllegalArgumentException | IllegalStateException e) {
      return 0;
    }
    catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return 0;
    }
  }

  static int parseContext(String props) {
    return Json.at(Json.parse(props), "default_generation_settings", "n_ctx") instanceof Number n ? n.intValue() : 0;
  }

  static List<String> parseEfforts(String props) {
    Object root = Json.parse(props);
    Object caps = Json.at(root, "chat_template_caps", "reasoning_effort_levels");
    String template = Json.string(root, "chat_template");
    List<String> out = new ArrayList<>();
    for (String level : EFFORTS) {
      // 단계 목록을 주지 않는 엔진 판이면 모델의 대화 틀에 적힌 단계를 쓴다.
      boolean has = caps instanceof List<?> l ? l.contains(level)
                    : template != null && template.contains("reasoning_effort") && template.contains("'" + level + "'");
      if (has) out.add(level);
    }
    boolean always = template != null && template.contains("reasoning_effort") && !template.contains("enable_thinking");
    if (!out.isEmpty() && !always) out.add(0, AiChat.OFF);
    return out;
  }

  static Running parseState(String text) {
    String[] v = text.trim().split("\t");
    if (v.length != 4) return null;
    try {
      return new Running(Integer.parseInt(v[0]), Long.parseLong(v[1]), v[2], v[3]);
    }
    catch (NumberFormatException e) {
      return null;
    }
  }

  static String formatState(Running r) {
    return r.port() + "\t" + r.pid() + "\t" + r.model() + "\t" + r.variant();
  }

  /**
   * 모델을 올리기 전에 PC 의 남은 메모리를 본다. 모자랄 것 같으면 안내 글, 괜찮으면 null.
   * 쓸 그래픽 카드에 올라가는 몫을 빼고 어림한다(카드를 못 쓰면 더 든다).
   */
  public static String memoryWarning(Path model) throws IOException {
    long size = Files.size(model);
    long need = need(size, AiGpus.plan(model, running().orElse(null)));
    long free = freeMemory();
    if (free < 0 || free >= need) return null;
    return String.format("남은 메모리가 %.1f GB 인데 이 모델은 약 %.1f GB 가 더 필요합니다(그래픽 카드를 못 쓰면 %.1f GB).\n" +
                         "다른 프로그램을 닫거나 작은 모델을 고르세요.", gb(free), gb(need), gb(size + OVERHEAD));
  }

  /** 크기가 size 인 모델을 cards 에 올릴 때 PC 에 더 있어야 하는 메모리. */
  private static long need(long size, List<AiGpus.Gpu> cards) { return Math.max(0, size - gpuShare(cards)) + OVERHEAD; }

  /**
   * 카드로 올린 모델의 사본을 PC 메모리에 남기지 않고 올릴 수 있는가. 엔진은 모델 파일을 메모리에 걸쳐 두고 카드로 옮기는데, Windows 에서는 옮긴 뒤에도 놓지 않는다.
   * 걸쳐 두지 않으면 카드에 다 못 올린 몫이 PC 메모리를 꼭 차지하므로, 그 몫이 남은 메모리에 들 때만.
   */
  static boolean noCopy(long size, List<AiGpus.Gpu> cards, long free) { return !cards.isEmpty() && free >= need(size, cards); }

  /** 고른 카드들에 올릴 수 있는 크기. */
  static long gpuShare(List<AiGpus.Gpu> cards) {
    if (cards.isEmpty()) return GPU_SHARE;
    long share = 0;
    for (AiGpus.Gpu g : cards) share += Math.max(0, g.free() - AiGpus.MARGIN);
    return share;
  }

  /** 모델 파일 크기. 나눠진 모델이면 같은 폴더에 있는 조각을 모두 더한다. */
  static long modelBytes(Path model) throws IOException {
    Matcher m = SHARD.matcher(model.getFileName().toString());
    if (!m.matches()) return Files.size(model);
    long size = 0;
    for (int k = 1; k <= Integer.parseInt(m.group(3)); k++) {
      Path part = model.resolveSibling(String.format("%s-%05d-of-%s.gguf", m.group(1), k, m.group(3)));
      if (Files.isRegularFile(part)) size += Files.size(part);
    }
    return size;
  }

  private static double gb(long bytes) {
    return bytes / 1024.0 / 1024.0 / 1024.0;
  }

  /** 지금 비어 있는 실제 메모리(바이트). 알 수 없으면 -1. */
  static long freeMemory() {
    if (ManagementFactory.getOperatingSystemMXBean() instanceof com.sun.management.OperatingSystemMXBean os) return os.getFreeMemorySize();
    return -1;
  }

  /**
   * 엔진을 켠다. 이미 켜져 있으면 그대로 쓴다(다른 모델이면 끄고 다시 켠다).
   * CUDA 가 막히거나 실패하면 CPU 로 다시 켠다. 진행 글은 progress 로 넘긴다. 다 실패하면 IOException(무엇이 왜 막혔는지).
   */
  public static Running start(Path home, Path model, Consumer<String> progress) throws IOException, InterruptedException {
    return start(home, model, false, progress);
  }

  /** restart 면 같은 모델이 켜져 있어도 끄고 다시 켠다(그래픽 카드를 바꿨을 때). 여러 곳에서 같이 불러도 엔진은 하나만 켠다. */
  public static synchronized Running start(Path home, Path model, boolean restart, Consumer<String> progress) throws IOException, InterruptedException {
    Optional<Running> now = running();
    if (!restart && now.isPresent() && now.get().model().equals(model.getFileName().toString())) return now.get();
    Path ngram = separateNgram(model);
    // 켜져 있던 엔진과 작은 AI 가 쓰던 카드를 다 비우고 고른다. 작은 AI 는 다음에 쓸 때 남는 카드에서 켜진다.
    stopHelper();
    if (now.isPresent()) {
      progress.accept(restart ? "그래픽 카드를 바꾸려고 켜져 있는 엔진을 끕니다." : "다른 모델로 바꾸려고 켜져 있는 엔진을 끕니다.");
      stop();
    }
    List<AiGpus.Gpu> all = AiGpus.cards();
    List<AiGpus.Gpu> cards = AiGpus.plan(all, model, null);
    Path given = draftFile(model);
    String why = given != null && draftFailed != null && given.equals(draftFailed.getKey()) ? draftFailed.getValue() : null;
    Path draft = why == null ? given : null;
    AiGpus.Gpu spare = AiGpus.spare(all, cards);
    AiGpus.Gpu draftCard = AiGpus.forDraft(all, cards, draft);
    // 남는 카드에 작은 AI 와 보조 모델이 같이 못 들어가면 보조 모델은 큰 모델 카드에 둔다. 거기도 자리가 없으면 보조 모델이 먼저다.
    if (draftCard != null && helperModel(home, model, spare) != null && drafts(modelBytes(model), draft, cards) &&
        helperModel(home, model, AiGpus.spare(AiGpus.taken(all, draftCard, Files.size(draft) + DRAFT_ROOM), cards)) == null) draftCard = null;
    List<AiGpus.Gpu> left = draftCard == null ? all : AiGpus.taken(all, draftCard, Files.size(draft) + DRAFT_ROOM);
    AiGpus.Gpu vision = AiGpus.forVision(left, cards, visionFile(model), helperModel(home, model, AiGpus.spare(left, cards)));
    Files.createDirectories(stateDir());
    List<String> failures = new ArrayList<>();
    for (String variant : VARIANTS) {
      Path exe = home.resolve(ENGINE).resolve(variant).resolve(SERVER_EXE);
      if (!Files.isRegularFile(exe)) {
        failures.add(label(variant) + ": " + exe + " 가 없습니다.");
        continue;
      }
      progress.accept(label(variant) + "로 모델을 올리는 중입니다(처음에는 1~3분 걸립니다).");
      List<AiGpus.Gpu> use = variant.equals(CPU) ? List.of() : cards;
      AiGpus.Gpu eyes = variant.equals(CPU) ? null : vision;
      Path dropped = null;
      int context = context(modelBytes(model), use);
      if (!use.isEmpty() && (draftCard != null || drafts(modelBytes(model), draft, use))) {
        int both = draftCard != null ? context : shared(modelBytes(model) + Files.size(draft), gpuShare(use));
        String off = tryStart(exe, variant, model, ngram, use, eyes, new Draft(draft, draftCard), both, false, progress);
        if (off != null && both > BIG_CONTEXT) off = tryStart(exe, variant, model, ngram, use, eyes, new Draft(draft, draftCard), BIG_CONTEXT, false, progress);
        if (off == null) {
          Running r = running().orElseThrow(() -> new IOException("엔진이 켜졌다가 바로 꺼졌습니다."));
          drafted = new Drafted(r.pid(), draft.getFileName().toString(), draftCard == null ? "" : draftCard.name(), null);
          return r;
        }
        dropped = draft;
        why = "같이 올리지 못했습니다: " + off.lines().findFirst().orElse("") + " IDE 를 다시 켜면 다시 해 봅니다.";
        progress.accept("보조 모델(" + draft.getFileName() + ")을 같이 올리지 못해 빼고 켭니다.");
      }
      String failure = tryStart(exe, variant, model, ngram, use, eyes, null, context, false, progress);
      if (failure != null && context > BIG_CONTEXT) failure = tryStart(exe, variant, model, ngram, use, eyes, null, BIG_CONTEXT, false, progress);
      if (failure != null && context > CONTEXT) failure = tryStart(exe, variant, model, ngram, use, eyes, null, CONTEXT, false, progress);
      // 그림 읽기를 남는 카드에 못 올리면 PC 메모리에 두고 다시 켠다.
      if (failure != null && eyes != null) failure = tryStart(exe, variant, model, ngram, use, null, null, CONTEXT, false, progress);
      if (failure == null) {
        // 빼고 나니 켜졌으면 보조 모델 탓이다. 다음부터 같이 올려 보지 않는다.
        if (dropped != null) draftFailed = Map.entry(dropped, why);
        Running r = running().orElseThrow(() -> new IOException("엔진이 켜졌다가 바로 꺼졌습니다."));
        if (given != null) drafted = new Drafted(r.pid(), given.getFileName().toString(), "", why != null ? why : noDraft(modelBytes(model), Files.size(given), use));
        return r;
      }
      failures.add(label(variant) + ": " + failure);
      progress.accept(label(variant) + " 실패: " + failure);
    }
    throw new IOException("엔진을 켜지 못했습니다.\n" + String.join("\n", failures) + "\n기록: " + stateDir());
  }

  public static String label(String variant) {
    return variant.equals("cuda") ? "그래픽 카드(CUDA)" : "CPU";
  }

  /**
   * 큰 모델을 올리고 남는 그래픽 카드에서 도는 작은 AI. 꺼져 있으면 켠다.
   * 카드가 하나뿐이거나, 남는 카드에 들어가는 다른 모델이 models 에 없거나, 켜지 못하면 비어 있음(그러면 큰 모델에 묻는다).
   *
   * @param model 큰 모델. 지금 켜진 엔진이 있으면 그 모델로 본다
   */
  public static synchronized Optional<Running> helper(Path home, Path model, Consumer<String> progress) throws IOException, InterruptedException {
    Optional<Running> on = runningHelper();
    if (on.isPresent()) return on;
    Running main = running().orElse(null);
    Path big = main == null ? model : home.resolve(MODELS).resolve(main.model());
    List<AiGpus.Gpu> all = AiGpus.cards();
    AiGpus.Gpu card = all.size() < 2 ? null : AiGpus.spare(all, main == null ? AiGpus.plan(all, big, null) : AiGpus.usedCards(all, main));
    Path small = helperModel(home, big, card);
    Path exe = serverExe(home, VARIANTS.get(0));
    long free = freeMemory();
    if (small == null || !Files.isRegularFile(exe) || free >= 0 && free < HELPER_MEMORY || (card.uuid() + small).equals(helperFailed)) return Optional.empty();
    progress.accept("남는 그래픽 카드 " + card.name() + " 에 작은 AI(" + shortName(small.getFileName().toString()) + ")를 올리는 중입니다.");
    Files.createDirectories(stateDir());
    if (tryStart(exe, VARIANTS.get(0), small, null, List.of(card), null, null, HELPER_CONTEXT, true, progress) == null) return runningHelper();
    helperFailed = card.uuid() + small;
    return Optional.empty();
  }

  /** 켜지 못한 카드와 모델. IDE 를 다시 켤 때까지 또 켜 보지 않는다. */
  private static String helperFailed;

  /** card 에 통째로 들어가는, big 이 아닌 가장 큰 모델. 없거나 card 가 null 이면 null. */
  public static Path helperModel(Path home, Path big, AiGpus.Gpu card) throws IOException {
    if (card == null) return null;
    Path best = null;
    long size = 0;
    for (Path m : models(home)) {
      if (big != null && m.getFileName().equals(big.getFileName()) || !missingShards(m).isEmpty()) continue;
      long bytes = modelBytes(m);
      if (bytes <= size || !AiGpus.fits(bytes, card)) continue;
      best = m;
      size = bytes;
    }
    return best;
  }

  /** 같이 켤 보조 모델. card 는 올릴 남는 카드, null 이면 큰 모델과 같은 카드. */
  private record Draft(Path file, AiGpus.Gpu card) {}

  /** 보조 모델을 올릴 카드의 엔진 이름. 여러 카드에 걸치면 엔진이 계산 자리를 크게 잡아 큰 모델의 층이 PC 메모리로 밀리므로, 남는 카드가 없으면 메모리가 가장 큰 카드(0번) 하나에만 올린다. */
  static String draftDevice(boolean spare, int cards) { return CUDA_DEVICE + (spare ? cards : 0); }

  /** 성공하면 null, 실패하면 까닭. vision 은 그림 읽기 보조 파일을 올릴 다른 카드(없으면 PC 메모리), draft 는 답을 빠르게 하는 보조 모델(없으면 null), helper 면 남는 카드의 작은 AI. */
  private static String tryStart(Path exe, String variant, Path model, Path ngram, List<AiGpus.Gpu> cards, AiGpus.Gpu vision, Draft draft, int context, boolean helper, Consumer<String> progress)
    throws IOException, InterruptedException {
    boolean copies = draft != null && !copyRefused;
    int port = freePort();
    Path log = stateDir().resolve("engine-" + (helper ? "helper" : variant) + ".log");
    List<String> cmd = new ArrayList<>(List.of(exe.toString(), "-m", model.toString(), "--host", "127.0.0.1", "--port", String.valueOf(port),
                               "-c", String.valueOf(context), "-ctk", KV_TYPE, "-ctv", KV_TYPE, "-np", "1", "--cache-ram", String.valueOf(helper ? HELPER_CACHE_MB : CACHE_RAM_MB),
                               "--jinja", "--no-webui", "-a", "moa"));
    if (variant.equals(CPU)) cmd.addAll(List.of("-ngl", "0"));
    // 큰 모델이 쓰지 않는 남는 카드. 엔진에는 큰 모델 카드 다음 번호로 보인다.
    AiGpus.Gpu extra = vision != null ? vision : draft == null ? null : draft.card();
    String extraDevice = CUDA_DEVICE + cards.size();
    List<String> names = new ArrayList<>();
    if (extra != null) {
      for (int k = 0; k < cards.size(); k++) names.add(CUDA_DEVICE + k);
      cmd.addAll(List.of("--device", String.join(",", names)));
    }
    Path eyes = helper ? null : visionFile(model);
    if (eyes != null) {
      cmd.addAll(List.of("--mmproj", eyes.toString()));
      // 그림 읽기 보조 파일은 남는 카드에, 없으면 PC 메모리에 둔다(모델을 올린 카드는 모델 층에 쓴다).
      if (vision == null) cmd.add("--no-mmproj-offload");
      else cmd.addAll(List.of("--mmproj-device", extraDevice));
    }
    // 4 GB 가 넘는 ngram 표는 엔진이 디스크에서 필요한 줄만 읽는다(메모리에 다 올리지 않음).
    if (ngram != null) cmd.addAll(List.of("--ple", ngram.toString()));
    if (draft != null) {
      cmd.addAll(List.of("-md", draft.file().toString(), "--spec-type", copies ? DRAFT_TYPE + "," + COPY_TYPE : DRAFT_TYPE, "--spec-draft-n-max", String.valueOf(DRAFT_MAX)));
      if (extra != null || cards.size() > 1) cmd.addAll(List.of("--spec-draft-device", draftDevice(draft.card() != null, cards.size())));
    }
    ProcessBuilder pb = new ProcessBuilder(cmd).directory(exe.getParent().toFile()).redirectErrorStream(true)
      .redirectOutput(log.toFile());
    if (!cards.isEmpty()) {
      List<String> ids = new ArrayList<>();
      for (AiGpus.Gpu g : cards) ids.add(g.uuid());
      if (extra != null) ids.add(extra.uuid());
      pb.environment().put(VISIBLE_CARDS, String.join(",", ids));
      if (helper || noCopy(modelBytes(model), cards, freeMemory())) pb.environment().put(LOAD_MODE, NO_MAPPING);
    }
    Process p;
    try {
      p = pb.start();
    }
    catch (IOException e) {
      return "실행이 막혔습니다(보안 프로그램일 수 있음): " + e.getMessage();
    }
    long deadline = System.nanoTime() + LOAD_WAIT.toNanos();
    while (System.nanoTime() < deadline) {
      if (!p.isAlive()) {
        int code = p.exitValue();
        if (copies && tail(log).contains(COPY_TYPE)) {
          copyRefused = true;
          return tryStart(exe, variant, model, ngram, cards, vision, draft, context, helper, progress);
        }
        String why = code == DLL_NOT_FOUND ? "DLL 을 읽지 못했습니다(보안 프로그램 또는 그래픽 드라이버)." : "엔진이 꺼졌습니다(종료 번호 " + code + ").";
        return why + tail(log);
      }
      if (healthy(port)) {
        Files.writeString(stateDir().resolve(helper ? HELPER_FILE : STATE_FILE), formatState(new Running(port, p.pid(), model.getFileName().toString(), variant)),
                          StandardCharsets.UTF_8);
        if (!helper) AiGpus.remember(p.pid(), cards);
        progress.accept(label(variant) + "로 켰습니다.");
        return null;
      }
      try {
        Thread.sleep(POLL_MILLIS);
      }
      catch (InterruptedException e) {
        p.destroy();
        throw e;
      }
    }
    p.destroy();
    return "시간 안에 켜지지 않았습니다." + tail(log);
  }

  private static String tail(Path log) {
    try {
      List<String> lines = Files.readAllLines(log, StandardCharsets.UTF_8);
      return "\n  " + String.join("\n  ", lines.subList(Math.max(0, lines.size() - LOG_TAIL), lines.size()));
    }
    catch (IOException | RuntimeException e) {
      return "";
    }
  }

  /** r 의 보조 모델. 보조 모델 파일이 없거나 이 IDE 가 켠 엔진이 아니면 null. */
  public static Drafted drafted(Running r) {
    Drafted d = drafted;
    return d != null && d.pid() == r.pid() ? d : null;
  }

  /** 보조 모델을 올려 보지 않은 까닭. */
  static String noDraft(long size, long draft, List<AiGpus.Gpu> cards) {
    if (cards.isEmpty()) return "보조 모델은 그래픽 카드로 켰을 때만 씁니다.";
    long free = 0;
    for (AiGpus.Gpu g : cards) free += g.free();
    return String.format(Locale.ROOT, "그래픽 메모리가 모자랍니다. %.1f GB 가 비어 있어야 하는데 %.1f GB 비어 있었습니다.", gb(size + draft + DRAFT_ROOM + cards.size() * AiGpus.MARGIN), gb(free));
  }

  /** 적어 둔 엔진과 작은 AI 를 끄고 기록을 지운다. 기록에 적힌 프로세스(우리가 켠 엔진)만 끈다. */
  public static void stop() throws IOException {
    stopHelper();
    stop(STATE_FILE);
  }

  public static void stopHelper() throws IOException { stop(HELPER_FILE); }

  private static void stop(String state) throws IOException {
    Path f = stateDir().resolve(state);
    if (!Files.isRegularFile(f)) return;
    Running r = parseState(Files.readString(f, StandardCharsets.UTF_8));
    if (r != null) {
      Optional<ProcessHandle> h = ProcessHandle.of(r.pid());
      if (h.isPresent() && isEngine(h.get())) {
        h.get().destroy();
        // 다음 엔진을 켜기 전에 메모리 · 그래픽 카드를 다 돌려받는다.
        try {
          h.get().onExit().get(EXIT_WAIT.toMillis(), TimeUnit.MILLISECONDS);
        }
        catch (ExecutionException | TimeoutException e) {
          // 늦게 꺼지면 기다리지 않는다.
        }
        catch (InterruptedException e) {
          Thread.currentThread().interrupt();
        }
      }
    }
    Files.deleteIfExists(f);
  }

  /** 프로세스 번호는 다시 쓰일 수 있으므로 실행 파일 이름까지 맞을 때만 우리 엔진으로 본다. */
  private static boolean isEngine(ProcessHandle h) {
    return h.info().command().map(c -> c.toLowerCase(Locale.ROOT).endsWith(SERVER_EXE)).orElse(false);
  }

  /** 이 PC 에서 지금 아무도 안 쓰는 포트(운영체제가 골라 준다). */
  static int freePort() throws IOException {
    try (ServerSocket s = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
      return s.getLocalPort();
    }
  }

  static boolean healthy(int port) {
    try {
      HttpRequest r = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/health")).timeout(PING).GET().build();
      return PINGER.send(r, HttpResponse.BodyHandlers.discarding()).statusCode() == 200;
    }
    catch (IOException e) {
      return false;
    }
    catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return false;
    }
  }
}
