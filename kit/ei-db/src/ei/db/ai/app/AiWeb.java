package ei.db.ai.app;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import ei.db.DbConfig;
import ei.db.DbKind;
import ei.db.Meta;
import ei.db.SqlGuard;
import ei.db.ai.AiChat;
import ei.db.ai.AiEngine;
import ei.db.ai.AiPrompt;
import ei.db.ai.AiRules;
import ei.db.ai.AiSource;
import ei.db.ai.Json;
import ei.db.bench.Examples;

import java.awt.Desktop;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.management.ManagementFactory;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * 회사 PC 용 AI 쿼리 도우미의 브라우저 화면. 이 PC 안에서만 열리는 주소(127.0.0.1, 빈 포트)에 화면과 API 를 띄우고 Edge 앱 창으로 연다.
 * 주소에는 켤 때마다 새로 만든 열쇠가 붙고, API 는 그 열쇠와 Host 머리가 맞을 때만 답한다(다른 사이트 · 다른 사용자가 못 부르게).
 * 화면(HTML · JS · CSS)은 jar 안 /ei/db/ai/web 에 있고 밖에서 받는 것은 없다. 대화 · 질문 틀 · 설정은 ~/.moa-ai 에 둔다.
 * 화면이 닫혀 신호가 PING_TIMEOUT 동안 없으면 끝내고, 이 프로그램이 켠 엔진만 끈다.
 * 실행: java -Dmoa.ai.home=<도우미 폴더> -cp <도우미 폴더>\lib\* ei.db.ai.app.AiWeb
 */
public final class AiWeb {
  private static final String WEB = "/ei/db/ai/web/";
  private static final String KEY_HEADER = "X-Moa-Key";
  private static final String KEY_MARK = "__MOA_KEY__";
  private static final int KEY_BYTES = 24;
  private static final long PING_TIMEOUT_MILLIS = 180_000;
  private static final long WATCH_MILLIS = 10_000;
  /** 대화 기록으로 다시 보내는 앞 대화 수(질문 + 답). */
  private static final int HISTORY = 6;
  private static final int MAX_ROWS = 1000;
  private static final int QUERY_TIMEOUT = 60;
  private static final int SOURCE_LIMIT = 40_000;
  private static final long SOURCE_REFRESH_MILLIS = 60_000;
  /** 붙인 파일 하나 · 모두의 글 길이(글자). */
  private static final int FILE_LIMIT = 30_000;
  private static final int FILES_LIMIT = 60_000;
  private static final int NAME_LIMIT = 30;
  /** 엔진 글 칸(AiEngine 의 -c 와 같게). */
  private static final int CONTEXT = 65_536;
  private static final long MAX_BODY = 64L * 1024 * 1024;
  private static final Pattern CHAT_ID = Pattern.compile("[a-z0-9-]{1,40}");
  private static final String CHATS = "chats";
  private static final String SETTINGS_FILE = "web-settings.json";
  private static final String PROMPTS_FILE = "prompts.json";
  private static final String NVIDIA_SMI = "nvidia-smi";
  private static final long GPU_WAIT_SECONDS = 3;
  private static final List<String> EDGE = List.of("ProgramFiles(x86)", "ProgramFiles", "LOCALAPPDATA");
  private static final String EDGE_EXE = "Microsoft\\Edge\\Application\\msedge.exe";
  private static final Map<String, String> TYPES = Map.of("html", "text/html; charset=utf-8", "js", "text/javascript; charset=utf-8",
                                                          "css", "text/css; charset=utf-8", "svg", "image/svg+xml");
  /** 처음 쓸 때 넣어 두는 질문 틀(「/」 로 부른다). */
  private static final List<Map<String, Object>> DEFAULT_PROMPTS = List.of(
    Map.of("name", "조회", "text", "고른 테이블로 다음 조건의 조회 SQL 을 만들어 줘: "),
    Map.of("name", "DTO", "text", "고른 테이블로 자바 DTO 클래스를 만들어 줘. 필드는 카멜 표기, 칼럼 주석은 필드 주석으로."),
    Map.of("name", "매퍼", "text", "고른 테이블로 MyBatis 매퍼 XML 의 조회 문장(select)과 resultMap 을 만들어 줘."),
    Map.of("name", "설명", "text", "아래 코드가 무엇을 하는지 설명하고 고칠 점을 알려 줘.\n"),
    Map.of("name", "오류", "text", AiPrompt.ERROR_QUESTION + "\n"),
    Map.of("name", "리뷰", "text", "아래 코드를 리뷰해 줘: 버그 · 빠진 검증 · 빈 값 · 실패 경로 · 성능. 문제마다 줄과 수정할 코드.\n"));

  private final Path home;
  private final String key;
  private HttpServer server;
  private int port;
  private final ExecutorService db = Executors.newSingleThreadExecutor();
  private final Map<String, AtomicBoolean> running = new ConcurrentHashMap<>();
  private volatile long lastPing;
  private volatile boolean startedEngine;
  private volatile String progress = "";
  private volatile AiSource source;

  private List<DbConfig> configs = new ArrayList<>();
  private volatile DbConfig current;
  private Connection conn;
  private volatile List<Meta.Table> tables = List.of();
  private final Map<String, List<Meta.Column>> columns = new ConcurrentHashMap<>();

  private AiWeb(Path home) {
    this.home = home;
    byte[] b = new byte[KEY_BYTES];
    new SecureRandom().nextBytes(b);
    key = HexFormat.of().formatHex(b);
  }

  public static void main(String[] args) throws IOException {
    String prop = System.getProperty("moa.ai.home");
    Path home = Path.of(prop != null ? prop : ".").toAbsolutePath().normalize();
    if (!AiEngine.isHome(home)) {
      System.err.println("도우미 폴더가 아닙니다(engine · models 가 없음): " + home);
      System.exit(1);
    }
    AiWeb web = new AiWeb(home);
    web.start();
    web.open();
  }

  private void start() throws IOException {
    try {
      AiEngine.rememberHome(home);
    }
    catch (IOException e) {
      System.err.println("도우미 폴더 위치를 적지 못했습니다: " + e.getMessage());
    }
    configs = Connections.load();
    String dir = Json.string(settings(), "sourceDir");
    if (dir != null && !dir.isBlank() && Files.isDirectory(Path.of(dir))) source = new AiSource(List.of(Path.of(dir)));
    server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    port = server.getAddress().getPort();
    server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
    server.createContext("/", this::handle);
    server.start();
    lastPing = System.currentTimeMillis();
    Thread.ofVirtual().start(this::watch);
  }

  private String url() {
    return "http://127.0.0.1:" + port + "/?k=" + key;
  }

  /** Edge 를 주소창 없는 앱 창으로, 없으면 기본 브라우저로. 주소는 화면에도 찍는다(직접 열 수 있게). */
  private void open() {
    System.out.println("Moa AI: " + url());
    for (String env : EDGE) {
      String base = System.getenv(env);
      if (base == null) continue;
      Path edge = Path.of(base).resolve(EDGE_EXE);
      if (!Files.isRegularFile(edge)) continue;
      try {
        new ProcessBuilder(edge.toString(), "--app=" + url()).start();
        return;
      }
      catch (IOException e) {
        System.err.println("Edge 를 열지 못했습니다: " + e.getMessage());
      }
    }
    try {
      if (Desktop.isDesktopSupported()) Desktop.getDesktop().browse(URI.create(url()));
    }
    catch (IOException | UnsupportedOperationException e) {
      System.err.println("브라우저를 열지 못했습니다. 위 주소를 브라우저에 붙여 넣으세요: " + e.getMessage());
    }
  }

  /** 화면이 닫혀 신호가 끊기면(답을 만드는 중이 아닐 때) 끝낸다. */
  private void watch() {
    try {
      while (true) {
        Thread.sleep(WATCH_MILLIS);
        if (running.isEmpty() && System.currentTimeMillis() - lastPing > PING_TIMEOUT_MILLIS) break;
      }
    }
    catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
    shutdown();
  }

  private void shutdown() {
    if (startedEngine) {
      try {
        AiEngine.stop();
      }
      catch (IOException e) {
        System.err.println("엔진을 끄지 못했습니다: " + e.getMessage());
      }
    }
    db.submit(this::closeConnection);
    db.shutdown();
    server.stop(0);
    System.exit(0);
  }

  // ---------- 요청 나누기 ----------

  private void handle(HttpExchange ex) throws IOException {
    try (ex) {
      String host = ex.getRequestHeaders().getFirst("Host");
      if (!("127.0.0.1:" + port).equals(host) && !("localhost:" + port).equals(host)) {
        send(ex, 403, "text/plain; charset=utf-8", "막힌 주소");
        return;
      }
      String path = ex.getRequestURI().getPath();
      if (!path.startsWith("/api/")) {
        page(ex, path);
        return;
      }
      if (!key.equals(ex.getRequestHeaders().getFirst(KEY_HEADER))) {
        send(ex, 403, "text/plain; charset=utf-8", "열쇠가 맞지 않습니다");
        return;
      }
      try {
        api(ex, path.substring("/api/".length()), ex.getRequestMethod());
      }
      catch (IOException | RuntimeException | SQLException e) {
        json(ex, 400, Map.of("error", e.getMessage() == null ? e.toString() : e.getMessage()));
      }
      catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        json(ex, 500, Map.of("error", "멈췄습니다"));
      }
    }
  }

  private void page(HttpExchange ex, String path) throws IOException {
    String name = path.equals("/") ? "index.html" : path.substring(1);
    if (!name.matches("[a-z0-9-]+\\.(html|js|css|svg)")) {
      send(ex, 404, "text/plain; charset=utf-8", "없음");
      return;
    }
    if (name.equals("index.html") && !("k=" + key).equals(ex.getRequestURI().getRawQuery())) {
      send(ex, 403, "text/plain; charset=utf-8", "moa-ai.bat 으로 여세요.");
      return;
    }
    try (InputStream in = AiWeb.class.getResourceAsStream(WEB + name)) {
      if (in == null) {
        send(ex, 404, "text/plain; charset=utf-8", "없음");
        return;
      }
      String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
      if (name.equals("index.html")) text = text.replace(KEY_MARK, key);
      ex.getResponseHeaders().set("Cache-Control", "no-store");
      send(ex, 200, TYPES.get(name.substring(name.lastIndexOf('.') + 1)), text);
    }
  }

  private void api(HttpExchange ex, String route, String method) throws IOException, SQLException, InterruptedException {
    Map<String, String> q = query(ex);
    switch (method + " " + route) {
      case "POST ping" -> {
        lastPing = System.currentTimeMillis();
        json(ex, 200, Map.of());
      }
      case "GET state" -> json(ex, 200, state());
      case "GET sys" -> json(ex, 200, sys());
      case "PUT settings" -> json(ex, 200, saveSettings(body(ex)));
      case "POST engine/start" -> {
        String model = Json.string(body(ex), "model");
        startEngine(model);
        json(ex, 200, state());
      }
      case "POST engine/stop" -> {
        AiEngine.stop();
        startedEngine = false;
        json(ex, 200, state());
      }
      case "POST chat" -> chat(ex, body(ex));
      case "POST stop" -> {
        AtomicBoolean s = running.get(String.valueOf(Json.string(body(ex), "id")));
        if (s != null) s.set(true);
        json(ex, 200, Map.of());
      }
      case "GET chats" -> json(ex, 200, chats());
      case "GET chat" -> json(ex, 200, Json.parse(Files.readString(chatFile(q.get("id")), StandardCharsets.UTF_8)));
      case "PUT chat" -> {
        Object chat = body(ex);
        Path f = chatFile(Json.string(chat, "id"));
        Files.createDirectories(f.getParent());
        Files.writeString(f, write(chat), StandardCharsets.UTF_8);
        json(ex, 200, Map.of());
      }
      case "DELETE chat" -> {
        Files.deleteIfExists(chatFile(q.get("id")));
        json(ex, 200, Map.of());
      }
      case "GET prompts" -> json(ex, 200, prompts());
      case "PUT prompts" -> {
        Object list = body(ex);
        if (!(list instanceof List<?>)) throw new IllegalArgumentException("질문 템플릿은 목록이어야 합니다.");
        Files.createDirectories(AiEngine.stateDir());
        Files.writeString(AiEngine.stateDir().resolve(PROMPTS_FILE), write(list), StandardCharsets.UTF_8);
        json(ex, 200, list);
      }
      case "GET rules" -> json(ex, 200, rules());
      case "PUT rules" -> {
        Object b = body(ex);
        Path f = "project".equals(Json.string(b, "which")) && source != null ? AiRules.project(source.roots().get(0)) : AiRules.common();
        Files.createDirectories(f.getParent());
        Files.writeString(f, String.valueOf(Json.string(b, "text")), StandardCharsets.UTF_8);
        json(ex, 200, rules());
      }
      case "GET files" -> json(ex, 200, files(q.getOrDefault("q", "")));
      case "GET file" -> json(ex, 200, file(q.getOrDefault("path", "")));
      case "GET conns" -> json(ex, 200, conns());
      case "PUT conns" -> {
        saveConns(body(ex));
        json(ex, 200, conns());
      }
      case "POST connect" -> json(ex, 200, connect(body(ex)));
      case "GET tables" -> json(ex, 200, tableList());
      case "GET columns" -> json(ex, 200, columnList(q.getOrDefault("t", "")));
      case "POST run" -> json(ex, 200, run(String.valueOf(Json.string(body(ex), "sql"))));
      case "GET examples" -> json(ex, 200, examples());
      case "POST map" -> json(ex, 200, map(body(ex)));
      default -> json(ex, 404, Map.of("error", "없는 요청: " + method + " " + route));
    }
  }

  // ---------- 상태 · 설정 ----------

  private Map<String, Object> state() throws IOException {
    Map<String, Object> m = new LinkedHashMap<>();
    List<Object> models = new ArrayList<>();
    for (Path p : AiEngine.models(home)) {
      models.add(Map.of("name", p.getFileName().toString(), "gb", Files.size(p) / 1024.0 / 1024 / 1024,
                        "vision", AiEngine.visionFile(p) != null));
    }
    m.put("models", models);
    AiEngine.Running r = AiEngine.running().orElse(null);
    m.put("engine", r == null ? null : Map.of("model", r.model(), "variant", AiEngine.label(r.variant())));
    m.put("progress", progress);
    m.put("settings", settings());
    m.put("source", source == null ? null : source.roots().get(0).toString());
    m.put("indexed", source != null && source.built());
    m.put("context", CONTEXT);
    DbConfig c = current;
    m.put("connected", c == null ? null : Map.of("id", c.id, "name", c.name, "kind", c.kind.label, "tables", tables.size()));
    List<Object> kinds = new ArrayList<>();
    for (DbKind k : DbKind.values()) kinds.add(Map.of("id", k.name(), "label", k.label, "port", k.defaultPort));
    m.put("kinds", kinds);
    return m;
  }

  private static Object settings() {
    try {
      Path f = AiEngine.stateDir().resolve(SETTINGS_FILE);
      return Files.isRegularFile(f) ? Json.parse(Files.readString(f, StandardCharsets.UTF_8)) : Map.of();
    }
    catch (IOException | IllegalArgumentException e) {
      return Map.of();
    }
  }

  /** 화면 설정을 적어 두고, 소스 폴더가 바뀌었으면 새 색인을 만든다. 없는 폴더면 알린다. */
  private Object saveSettings(Object s) throws IOException {
    if (!(s instanceof Map<?, ?>)) throw new IllegalArgumentException("설정이 틀렸습니다.");
    String dir = Json.string(s, "sourceDir");
    if (dir != null && !dir.isBlank()) {
      Path p = Path.of(dir.strip());
      if (!Files.isDirectory(p)) throw new IllegalArgumentException("없는 폴더입니다: " + dir);
      if (source == null || !source.roots().get(0).equals(p)) source = new AiSource(List.of(p));
    }
    else source = null;
    Files.createDirectories(AiEngine.stateDir());
    Files.writeString(AiEngine.stateDir().resolve(SETTINGS_FILE), write(s), StandardCharsets.UTF_8);
    return state();
  }

  /** 메모리 · CPU, 그래픽 카드(nvidia-smi 가 있으면). */
  private static Map<String, Object> sys() {
    Map<String, Object> m = new LinkedHashMap<>();
    if (ManagementFactory.getOperatingSystemMXBean() instanceof com.sun.management.OperatingSystemMXBean os) {
      m.put("ramTotal", os.getTotalMemorySize());
      m.put("ramUsed", os.getTotalMemorySize() - os.getFreeMemorySize());
      m.put("cpu", os.getCpuLoad());
    }
    try {
      Process p = new ProcessBuilder(NVIDIA_SMI, "--query-gpu=memory.used,memory.total,utilization.gpu", "--format=csv,noheader,nounits")
        .redirectErrorStream(true).start();
      String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
      if (p.waitFor(GPU_WAIT_SECONDS, TimeUnit.SECONDS) && p.exitValue() == 0) {
        String[] f = out.split("\\R")[0].split(",");
        m.put("gpu", Map.of("used", Double.parseDouble(f[0].strip()), "total", Double.parseDouble(f[1].strip()),
                            "util", Double.parseDouble(f[2].strip())));
      }
    }
    catch (IOException | RuntimeException e) {
      // 그래픽 카드가 없거나 nvidia-smi 가 없으면 메모리 · CPU 만.
    }
    catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
    return m;
  }

  private void startEngine(String name) throws IOException, InterruptedException {
    Path model = model(name);
    boolean already = AiEngine.running().filter(r -> r.model().equals(model.getFileName().toString())).isPresent();
    if (!already) {
      String warn = AiEngine.memoryWarning(model);
      progress = warn == null ? "" : warn;
    }
    AiEngine.start(home, model, t -> progress = t);
    if (!already) startedEngine = true;
    progress = "";
  }

  private Path model(String name) throws IOException {
    for (Path p : AiEngine.models(home)) if (p.getFileName().toString().equals(name)) return p;
    List<Path> all = AiEngine.models(home);
    if (name == null && !all.isEmpty()) return all.get(0);
    throw new IOException("models 폴더에 모델이 없습니다: " + name);
  }

  // ---------- 대화 ----------

  /**
   * 답을 한 줄 JSON 조각으로 흘려보낸다: status · sources · note · think · text · timings · done · error.
   * 마지막 사용자 글에 찾은 소스 · 고른 테이블 칼럼 · 비슷한 예제 · 붙인 파일을 붙여 묻는다.
   */
  private void chat(HttpExchange ex, Object b) throws IOException {
    String id = String.valueOf(Json.string(b, "id"));
    AtomicBoolean stop = new AtomicBoolean();
    if (running.putIfAbsent(id, stop) != null) {
      json(ex, 409, Map.of("error", "이 대화는 답을 만드는 중입니다."));
      return;
    }
    ex.getResponseHeaders().set("Content-Type", "application/x-ndjson; charset=utf-8");
    ex.sendResponseHeaders(200, 0);
    OutputStream out = ex.getResponseBody();
    long t0 = System.nanoTime();
    long[] first = {-1};
    try {
      boolean deep = Boolean.TRUE.equals(Json.at(b, "deep"));
      Double temperature = Json.at(b, "temperature") instanceof Double d ? d : null;
      startEngineStreaming(Json.string(b, "model"), out);
      AiEngine.Running engine = AiEngine.running().orElseThrow(() -> new IOException("엔진이 꺼져 있습니다."));
      List<AiChat.Message> msgs = new ArrayList<>();
      DbConfig c = current;
      DbKind kind = c == null ? null : c.kind;
      AiRules.Loaded rules = AiRules.load(source == null ? null : source.roots().get(0));
      if (!rules.notices().isEmpty()) event(out, Map.of("type", "note", "text", String.join("\n", rules.notices())));
      msgs.add(AiChat.Message.system(AiPrompt.withRules(AiPrompt.system(kind), rules.text())));
      List<?> history = Json.at(b, "history") instanceof List<?> l ? l : List.of();
      for (int k = Math.max(0, history.size() - HISTORY); k < history.size(); k++) {
        Object h = history.get(k);
        String role = Json.string(h, "role");
        String text = String.valueOf(Json.string(h, "content"));
        msgs.add("assistant".equals(role) ? AiChat.Message.assistant(text) : AiChat.Message.user(text));
      }
      String question = String.valueOf(Json.string(b, "question"));
      String full = compose(b, question, kind, out);
      List<String> images = new ArrayList<>();
      if (Json.at(b, "images") instanceof List<?> imgs) for (Object o : imgs) if (o instanceof String s) images.add(s);
      if (!images.isEmpty() && AiEngine.visionFile(home.resolve(AiEngine.MODELS).resolve(engine.model())) == null) {
        throw new IOException("이 모델에는 그림 읽기 보조 파일(mmproj-…gguf)이 없어 그림을 볼 수 없습니다.");
      }
      msgs.add(AiChat.Message.user(full, images));
      event(out, Map.of("type", "status", "text", ""));
      AiChat.send(engine.port(), msgs, deep, temperature, stop, piece -> {
        if (first[0] < 0) first[0] = System.nanoTime();
        event(out, Map.of("type", piece.thinking() ? "think" : "text", "text", piece.text()));
      }, t -> event(out, Map.of("type", "timings", "timings", t, "variant", AiEngine.label(engine.variant()), "model", engine.model())));
      long end = System.nanoTime();
      event(out, Map.of("type", "done", "firstMs", first[0] < 0 ? -1 : (first[0] - t0) / 1_000_000, "totalMs", (end - t0) / 1_000_000,
                        "stopped", stop.get()));
    }
    catch (IOException | RuntimeException e) {
      event(out, Map.of("type", "error", "text", e.getMessage() == null ? e.toString() : e.getMessage()));
    }
    catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
    finally {
      running.remove(id);
    }
  }

  /** 대화에서 고른 모델로 엔진을 켠다(꺼져 있거나 다른 모델이면). 진행 글은 status 로 흘린다. */
  private void startEngineStreaming(String name, OutputStream out) throws IOException, InterruptedException {
    Path model = model(name);
    if (AiEngine.running().filter(r -> r.model().equals(model.getFileName().toString())).isPresent()) return;
    String warn = AiEngine.memoryWarning(model);
    if (warn != null) event(out, Map.of("type", "status", "text", warn));
    AiEngine.start(home, model, t -> {
      progress = t;
      event(out, Map.of("type", "status", "text", t));
    });
    startedEngine = true;
    progress = "";
  }

  /** 질문 앞에 붙일 것: 찾은 소스 · 붙인 파일, 그다음 테이블 · 예제 · 질문(AiPrompt.question). */
  private String compose(Object b, String question, DbKind kind, OutputStream out) {
    StringBuilder pre = new StringBuilder();
    AiSource src = source;
    if (Boolean.TRUE.equals(Json.at(b, "withSource")) && src != null) {
      try {
        boolean first = !src.built();
        if (first) event(out, Map.of("type", "status", "text", "소스 인덱스를 처음 만드는 중… (처음 한 번만 오래 걸립니다)"));
        src.refreshIfOlder(SOURCE_REFRESH_MILLIS, () -> false, t -> event(out, Map.of("type", "status", "text", t)));
        List<AiSource.Hit> hits = src.search(question, SOURCE_LIMIT);
        if (!hits.isEmpty()) {
          List<String> names = new ArrayList<>();
          for (AiSource.Hit h : hits) names.add(h.path() + " (" + h.fromLine() + "~" + h.toLine() + ")");
          event(out, Map.of("type", "sources", "text", String.join(", ", names)));
          pre.append(AiSource.format(hits));
        }
      }
      catch (IOException e) {
        event(out, Map.of("type", "status", "text", "소스를 찾지 못했습니다: " + e.getMessage()));
      }
    }
    if (Json.at(b, "files") instanceof List<?> files) {
      int used = 0;
      for (Object f : files) {
        String name = String.valueOf(Json.string(f, "name"));
        String text = String.valueOf(Json.string(f, "text"));
        if (used >= FILES_LIMIT) break;
        String cut = text.length() > FILE_LIMIT ? text.substring(0, FILE_LIMIT) + "\n…(길어서 줄임)" : text;
        pre.append("[붙인 파일: ").append(name).append("]\n").append(cut).append("\n\n");
        used += cut.length();
      }
    }
    String schema = "";
    if (Json.at(b, "tables") instanceof List<?> picked && !picked.isEmpty() && current != null) {
      try {
        schema = AiPrompt.schema(describe(picked));
      }
      catch (SQLException | RuntimeException e) {
        event(out, Map.of("type", "status", "text", "테이블 칼럼을 읽지 못해 테이블 설명 없이 묻습니다: " + e.getMessage()));
      }
    }
    return pre + AiPrompt.question(question, schema, AiPrompt.similar(question, Examples.ALL, AiPrompt.EXAMPLE_COUNT), kind);
  }

  /** 스트림에 한 줄. 화면이 끊겼으면 조용히 버린다(답은 멈춤 단추나 다음 요청이 정리). */
  private static void event(OutputStream out, Object e) {
    try {
      synchronized (out) {
        out.write((write(e) + "\n").getBytes(StandardCharsets.UTF_8));
        out.flush();
      }
    }
    catch (IOException ignored) {
      // 화면을 닫거나 새로 고침하면 연결이 끊긴다.
    }
  }

  private static Path chatFile(String id) {
    if (id == null || !CHAT_ID.matcher(id).matches()) throw new IllegalArgumentException("대화 번호가 틀렸습니다.");
    return AiEngine.stateDir().resolve(CHATS).resolve(id + ".json");
  }

  /** 대화 목록(최근에 고친 순): 번호 · 제목 · 고친 시각. 깨진 파일은 건너뛴다. */
  private static List<Object> chats() throws IOException {
    List<Object> out = new ArrayList<>();
    Path dir = AiEngine.stateDir().resolve(CHATS);
    if (!Files.isDirectory(dir)) return out;
    List<Map<String, Object>> list = new ArrayList<>();
    try (Stream<Path> files = Files.list(dir)) {
      for (Path p : (Iterable<Path>)files::iterator) {
        if (!p.getFileName().toString().endsWith(".json")) continue;
        try {
          Object c = Json.parse(Files.readString(p, StandardCharsets.UTF_8));
          Map<String, Object> m = new LinkedHashMap<>();
          m.put("id", Json.string(c, "id"));
          m.put("title", Json.string(c, "title"));
          m.put("updated", Json.at(c, "updated") instanceof Double d ? d : 0.0);
          list.add(m);
        }
        catch (IOException | IllegalArgumentException e) {
          // 손으로 고쳐 깨진 대화 파일은 목록에서 뺀다.
        }
      }
    }
    list.sort((x, y) -> Double.compare((Double)y.get("updated"), (Double)x.get("updated")));
    out.addAll(list);
    return out;
  }

  private static Object prompts() throws IOException {
    Path f = AiEngine.stateDir().resolve(PROMPTS_FILE);
    if (!Files.isRegularFile(f)) return DEFAULT_PROMPTS;
    try {
      return Json.parse(Files.readString(f, StandardCharsets.UTF_8));
    }
    catch (IllegalArgumentException e) {
      return DEFAULT_PROMPTS;
    }
  }

  private Map<String, Object> rules() throws IOException {
    Map<String, Object> m = new LinkedHashMap<>();
    Path common = AiRules.common();
    m.put("common", Map.of("path", common.toString(), "text", Files.isRegularFile(common) ? AiSource.read(common) : AiRules.TEMPLATE));
    if (source != null) {
      Path project = AiRules.project(source.roots().get(0));
      m.put("project", Map.of("path", project.toString(),
                              "text", Files.isRegularFile(project) ? AiSource.read(project) : AiRules.TEMPLATE));
    }
    return m;
  }

  /** 「# 파일 붙이기」 후보. 색인이 아직 없으면 뒤에서 만들기 시작하고 building 을 알린다. */
  private Map<String, Object> files(String q) {
    AiSource src = source;
    if (src == null) return Map.of("error", "설정에서 소스 폴더를 먼저 고르세요.");
    if (!src.built()) {
      Thread.ofVirtual().start(() -> {
        try {
          src.refreshIfOlder(SOURCE_REFRESH_MILLIS, () -> false, t -> progress = t);
        }
        catch (IOException e) {
          progress = "소스 인덱싱 실패: " + e.getMessage();
        }
      });
      return Map.of("building", true, "names", List.of());
    }
    return Map.of("building", false, "names", src.names(q, NAME_LIMIT));
  }

  private Map<String, Object> file(String relative) throws IOException {
    AiSource src = source;
    Path f = src == null ? null : src.file(relative);
    if (f == null) throw new IOException("인덱스에 없는 파일입니다: " + relative);
    return Map.of("name", relative, "text", AiSource.read(f));
  }

  // ---------- DB ----------

  private List<Object> conns() {
    List<Object> out = new ArrayList<>();
    for (DbConfig c : configs) {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("id", c.id);
      m.put("name", c.name);
      m.put("kind", c.kind.name());
      m.put("host", c.host);
      m.put("port", c.port);
      m.put("service", c.service);
      m.put("sid", c.sid);
      m.put("user", c.user);
      m.put("schema", c.schema == null ? "" : c.schema);
      out.add(m);
    }
    return out;
  }

  /** 화면의 접속 목록 전체로 바꾼다. 이름 · 서버 · 서비스 · 사용자가 빈 것, 틀린 포트는 받지 않는다. */
  private synchronized void saveConns(Object list) throws IOException {
    if (!(list instanceof List<?> l)) throw new IllegalArgumentException("접속 목록이 틀렸습니다.");
    List<DbConfig> out = new ArrayList<>();
    for (Object o : l) {
      DbConfig c = new DbConfig();
      String id = Json.string(o, "id");
      if (id != null && !id.isBlank()) c.id = id;
      c.name = text(o, "name");
      c.kind = DbKind.valueOf(String.valueOf(Json.string(o, "kind")));
      c.host = text(o, "host");
      c.port = Json.at(o, "port") instanceof Double d ? d.intValue() : Integer.parseInt(text(o, "port"));
      c.service = text(o, "service");
      c.sid = Boolean.TRUE.equals(Json.at(o, "sid"));
      c.user = text(o, "user");
      c.schema = Json.string(o, "schema") == null ? "" : Json.string(o, "schema").strip();
      c.readOnly = true;
      if (c.name.isEmpty() || c.host.isEmpty() || c.service.isEmpty() || c.user.isEmpty()) {
        throw new IllegalArgumentException("이름 · 서버 · 서비스 이름 · 사용자는 꼭 적어 주세요.");
      }
      out.add(c);
    }
    Connections.save(out);
    configs = out;
  }

  private static String text(Object o, String k) {
    String v = Json.string(o, k);
    return v == null ? "" : v.strip();
  }

  private Map<String, Object> connect(Object b) throws IOException {
    String id = Json.string(b, "id");
    String password = String.valueOf(Json.string(b, "password"));
    DbConfig c = null;
    for (DbConfig x : configs) if (x.id.equals(id)) c = x;
    if (c == null) throw new IllegalArgumentException("없는 접속입니다.");
    DbConfig target = c;
    Future<Map<String, Object>> f = db.submit(() -> {
      closeConnection();
      conn = Connections.open(home, target, password);
      current = target;
      columns.clear();
      List<Meta.Table> list = new ArrayList<>(Meta.tables(conn, target, Meta.schemaOf(target), Meta.tableAndViewTypes(target)));
      list.sort((x, y) -> x.name().compareToIgnoreCase(y.name()));
      tables = list;
      return state();
    });
    return await(f);
  }

  private List<Object> tableList() {
    List<Object> out = new ArrayList<>();
    for (Meta.Table t : tables) out.add(Map.of("name", t.name(), "comment", t.comment()));
    return out;
  }

  private List<Object> columnList(String table) throws IOException {
    List<Meta.Column> cols = await(db.submit(() -> columnsOf(table)));
    List<Object> out = new ArrayList<>();
    for (Meta.Column c : cols) out.add(Map.of("name", c.name(), "type", c.type() == null ? "" : c.type(), "pk", c.pk(), "comment", c.comment()));
    return out;
  }

  /** db 스레드에서. */
  private List<Meta.Column> columnsOf(String table) throws SQLException {
    if (conn == null) throw new SQLException("DB 에 먼저 접속하세요.");
    List<Meta.Column> cols = columns.get(table);
    if (cols == null) {
      cols = Meta.columns(conn, current, Meta.schemaOf(current), table);
      columns.put(table, cols);
    }
    return cols;
  }

  private List<AiPrompt.Table> describe(List<?> names) throws SQLException {
    Map<String, String> comments = new LinkedHashMap<>();
    for (Meta.Table t : tables) comments.put(t.name(), t.comment());
    List<AiPrompt.Table> out = new ArrayList<>();
    for (Object n : names) {
      String name = String.valueOf(n);
      if (!comments.containsKey(name)) continue;
      List<Meta.Column> cols;
      try {
        cols = await(db.submit(() -> columnsOf(name)));
      }
      catch (IOException e) {
        throw new SQLException(e.getMessage(), e);
      }
      List<AiPrompt.Column> cs = new ArrayList<>();
      for (Meta.Column c : cols) cs.add(new AiPrompt.Column(c.name(), c.type(), c.pk(), c.comment()));
      out.add(new AiPrompt.Table(name, comments.get(name), cs));
    }
    return out;
  }

  /** 조회 한 문장만(쓰기 · PL/SQL · 여러 문장은 막는다). 앞 MAX_ROWS 줄. */
  private Map<String, Object> run(String sql) throws IOException {
    String text = SqlGuard.trimStatement(sql);
    if (text.isBlank()) throw new IllegalArgumentException("실행할 SQL 이 없습니다.");
    DbConfig c = current;
    if (c == null) throw new IllegalArgumentException("DB 에 먼저 접속하세요.");
    if (SqlGuard.isWrite(text) || SqlGuard.isPlsql(text) || SqlGuard.hasSeveralStatements(text, c.kind)) {
      throw new IllegalArgumentException("이 도우미는 조회(SELECT) 한 문장만 실행합니다. 바꾸는 문장은 Moa 의 SQL 콘솔에서 하세요.");
    }
    return await(db.submit(() -> {
      long t0 = System.nanoTime();
      try (Statement st = conn.createStatement()) {
        st.setQueryTimeout(QUERY_TIMEOUT);
        st.setMaxRows(MAX_ROWS + 1);
        try (ResultSet rs = st.executeQuery(text)) {
          ResultSetMetaData md = rs.getMetaData();
          List<Object> heads = new ArrayList<>();
          for (int k = 1; k <= md.getColumnCount(); k++) heads.add(md.getColumnLabel(k));
          List<Object> rows = new ArrayList<>();
          while (rows.size() < MAX_ROWS && rs.next()) {
            List<Object> row = new ArrayList<>();
            for (int k = 1; k <= md.getColumnCount(); k++) row.add(rs.getString(k));
            rows.add(row);
          }
          boolean more = rows.size() == MAX_ROWS && rs.next();
          Map<String, Object> m = new LinkedHashMap<>();
          m.put("heads", heads);
          m.put("rows", rows);
          m.put("more", more);
          m.put("ms", (System.nanoTime() - t0) / 1_000_000);
          return m;
        }
      }
    }));
  }

  private List<Object> examples() {
    DbKind kind = current == null ? DbKind.ORACLE : current.kind;
    List<Object> out = new ArrayList<>();
    for (int k = 0; k < Examples.ALL.size(); k++) {
      Examples.Example e = Examples.ALL.get(k);
      out.add(Map.of("i", k, "group", e.group(), "title", e.title(), "description", e.description(), "sql", e.sql(kind)));
    }
    return out;
  }

  /** 예제를 고른 테이블에 맞춘다: AI 는 이름 짝만 고르고 바꿔 끼우기는 AiPrompt.apply 가 한다. */
  private Map<String, Object> map(Object b) throws IOException, InterruptedException {
    int index = Json.at(b, "index") instanceof Double d ? d.intValue() : -1;
    if (index < 0 || index >= Examples.ALL.size()) throw new IllegalArgumentException("예제를 고르세요.");
    if (!(Json.at(b, "tables") instanceof List<?> picked) || picked.isEmpty() || current == null) {
      throw new IllegalArgumentException("DB 에 접속해 테이블을 하나 이상 고르세요.");
    }
    DbKind kind = current.kind;
    Examples.Example ex = Examples.ALL.get(index);
    String sql = ex.sql(kind);
    List<AiPrompt.Table> described;
    try {
      described = describe(picked);
    }
    catch (SQLException e) {
      throw new IOException("테이블 칼럼을 읽지 못했습니다: " + e.getMessage(), e);
    }
    Set<String> known = new HashSet<>();
    for (AiPrompt.Table t : described) {
      known.add(t.name());
      for (AiPrompt.Column c : t.columns()) known.add(c.name());
    }
    String question = AiPrompt.mapQuestion(ex.title(), sql, AiPrompt.names(sql), AiPrompt.schema(described));
    startEngine(Json.string(b, "model"));
    int enginePort = AiEngine.running().orElseThrow(() -> new IOException("엔진이 꺼져 있습니다.")).port();
    String answer = AiChat.send(enginePort, List.of(AiChat.Message.system(AiPrompt.system(kind)), AiChat.Message.user(question)), false,
                                new AtomicBoolean(), p -> {});
    AiPrompt.Mapped m = AiPrompt.apply(sql, AiPrompt.parseMap(answer), known);
    return Map.of("sql", m.sql(), "applied", m.applied(), "skipped", m.skipped());
  }

  private void closeConnection() {
    if (conn == null) return;
    try {
      conn.close();
    }
    catch (SQLException e) {
      // 닫다가 실패해도 새 접속 · 끄기를 막지 않는다.
    }
    conn = null;
    current = null;
  }

  private static <T> T await(Future<T> f) throws IOException {
    try {
      return f.get();
    }
    catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IOException("멈췄습니다.", e);
    }
    catch (java.util.concurrent.ExecutionException e) {
      Throwable c = e.getCause();
      throw new IOException(c.getMessage() == null ? c.toString() : c.getMessage(), c);
    }
  }

  // ---------- HTTP · JSON ----------

  private static Object body(HttpExchange ex) throws IOException {
    byte[] bytes = ex.getRequestBody().readNBytes((int)MAX_BODY + 1);
    if (bytes.length > MAX_BODY) throw new IOException("보낸 내용이 너무 큽니다.");
    return Json.parse(new String(bytes, StandardCharsets.UTF_8));
  }

  private static Map<String, String> query(HttpExchange ex) {
    Map<String, String> m = new LinkedHashMap<>();
    String raw = ex.getRequestURI().getRawQuery();
    if (raw == null) return m;
    for (String part : raw.split("&")) {
      int eq = part.indexOf('=');
      if (eq <= 0) continue;
      m.put(decode(part.substring(0, eq)), decode(part.substring(eq + 1)));
    }
    return m;
  }

  private static String decode(String s) {
    return java.net.URLDecoder.decode(s, StandardCharsets.UTF_8);
  }

  private static void json(HttpExchange ex, int code, Object body) throws IOException {
    send(ex, code, "application/json; charset=utf-8", write(body));
  }

  private static void send(HttpExchange ex, int code, String type, String text) throws IOException {
    byte[] b = text.getBytes(StandardCharsets.UTF_8);
    ex.getResponseHeaders().set("Content-Type", type);
    ex.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
    ex.sendResponseHeaders(code, b.length == 0 ? -1 : b.length);
    if (b.length > 0) ex.getResponseBody().write(b);
  }

  /** Map · List · 글 · 숫자 · 참거짓 · null 을 JSON 글로. */
  static String write(Object v) {
    StringBuilder b = new StringBuilder();
    write(b, v);
    return b.toString();
  }

  private static void write(StringBuilder b, Object v) {
    if (v == null) b.append("null");
    else if (v instanceof String s) b.append(Json.quote(s));
    else if (v instanceof Double d && (d.isNaN() || d.isInfinite())) b.append("null");
    else if (v instanceof Number || v instanceof Boolean) b.append(v);
    else if (v instanceof Map<?, ?> m) {
      b.append('{');
      boolean first = true;
      for (Map.Entry<?, ?> e : m.entrySet()) {
        if (!first) b.append(',');
        first = false;
        b.append(Json.quote(String.valueOf(e.getKey()))).append(':');
        write(b, e.getValue());
      }
      b.append('}');
    }
    else if (v instanceof List<?> l) {
      b.append('[');
      for (int k = 0; k < l.size(); k++) {
        if (k > 0) b.append(',');
        write(b, l.get(k));
      }
      b.append(']');
    }
    else b.append(Json.quote(v.toString()));
  }
}
