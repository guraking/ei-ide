package ei.db.ai;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * AI 엔진이 쓸 그래픽 카드 고르기. 고른 값은 ~/.moa-ai/gpu.txt 에 두고 Moa 창과 도우미 프로그램이 같이 쓴다.
 * 카드 이름과 메모리는 그래픽 드라이버에 든 nvidia-smi 로 읽는다. 화면 스레드에서 부르지 않는다.
 */
public final class AiGpus {
  private AiGpus() {}

  /** 큰 카드 하나에 다 들어가면 그 카드만, 아니면 모두. */
  public static final String AUTO = "auto";
  /** 모든 카드에 나눠 올린다. */
  public static final String ALL = "all";
  private static final String CHOICE_FILE = "gpu.txt";
  private static final String USED_FILE = "engine-gpus.txt";
  private static final List<String> SMI = List.of("nvidia-smi", "--query-gpu=uuid,name,memory.used,memory.total", "--format=csv,noheader,nounits");
  private static final int SMI_FIELDS = 4;
  private static final long SMI_WAIT_SECONDS = 5;
  private static final long MB = 1024L * 1024;
  /** 엔진이 카드마다 비워 두는 메모리(--fit-target 기본값 1024 MiB). */
  static final long MARGIN = 1024 * MB;
  /** 카드에 모델과 같이 올라가는 대화 칸 · 계산 칸. */
  private static final long CONTEXT_ROOM = 1024 * MB;

  /** 그래픽 카드 하나. 메모리는 바이트. */
  public record Gpu(String uuid, String name, long used, long total) {
    long free() { return Math.max(0, total - used); }
  }

  /** 고른 값: AUTO · ALL · 카드 하나의 uuid. name 은 카드 하나일 때의 이름(그 카드가 없을 때 알리려고). */
  public record Choice(String id, String name) {
    static final Choice DEFAULT = new Choice(AUTO, "");
  }

  /** 지금 꽂혀 있는 NVIDIA 카드, 메모리가 큰 것부터. 없거나 읽지 못하면 빈 목록. */
  public static List<Gpu> cards() {
    Process p = null;
    try {
      p = new ProcessBuilder(SMI).redirectError(ProcessBuilder.Redirect.DISCARD).start();
      if (!p.waitFor(SMI_WAIT_SECONDS, TimeUnit.SECONDS)) return List.of();
      return parse(new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8));
    }
    catch (IOException e) {
      return List.of();
    }
    catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return List.of();
    }
    finally {
      if (p != null) p.destroyForcibly();
    }
  }

  /** nvidia-smi 의 카드 줄. 연결이 끊긴 카드의 에러 줄 · 메모리를 못 읽은 카드는 뺀다. */
  static List<Gpu> parse(String csv) {
    List<Gpu> out = new ArrayList<>();
    for (String line : csv.split("\\R")) {
      String[] v = line.split(",");
      if (v.length != SMI_FIELDS) continue;
      try {
        out.add(new Gpu(v[0].strip(), shortName(v[1].strip()), Long.parseLong(v[2].strip()) * MB, Long.parseLong(v[3].strip()) * MB));
      }
      catch (NumberFormatException e) {
        // 메모리를 못 읽은 카드.
      }
    }
    out.sort(Comparator.comparingLong(Gpu::total).reversed());
    return out;
  }

  /** NVIDIA GeForce RTX 3060 Laptop GPU → RTX 3060 Laptop. */
  private static String shortName(String name) {
    return name.replaceFirst("^NVIDIA (GeForce )?", "").replaceFirst(" GPU$", "");
  }

  public static Choice choice() {
    try {
      Path f = AiEngine.stateDir().resolve(CHOICE_FILE);
      return Files.isRegularFile(f) ? parseChoice(Files.readString(f, StandardCharsets.UTF_8)) : Choice.DEFAULT;
    }
    catch (IOException e) {
      return Choice.DEFAULT;
    }
  }

  static Choice parseChoice(String text) {
    String[] v = text.strip().split("\t", 2);
    return v[0].isEmpty() ? Choice.DEFAULT : new Choice(v[0], v.length > 1 ? v[1] : "");
  }

  public static void choose(Choice c) throws IOException {
    Files.createDirectories(AiEngine.stateDir());
    Files.writeString(AiEngine.stateDir().resolve(CHOICE_FILE), c.id() + "\t" + c.name(), StandardCharsets.UTF_8);
  }

  /** 모델을 올릴 카드. 고른 카드가 없으면 자동으로 고른다. cards 는 메모리가 큰 것부터. */
  static List<Gpu> pick(Choice choice, List<Gpu> cards, long modelBytes) {
    if (cards.size() < 2 || choice.id().equals(ALL)) return cards;
    for (Gpu g : cards) if (g.uuid().equals(choice.id())) return List.of(g);
    Gpu big = cards.get(0);
    return fits(modelBytes, big) ? List.of(big) : cards;
  }

  /**
   * 지금 설정으로 모델을 올릴 카드. 켜져 있는 우리 엔진은 새로 켤 때 꺼지므로 그 엔진이 쓰는 카드는 비어 있는 것으로 본다.
   * 카드를 읽지 못하면 빈 목록(엔진이 알아서 고른다).
   */
  static List<Gpu> plan(Path model, AiEngine.Running running) throws IOException { return plan(cards(), model, running); }

  public static List<Gpu> plan(List<Gpu> all, Path model, AiEngine.Running running) throws IOException {
    List<String> ours = running == null ? List.of() : usedBy(running);
    List<Gpu> cards = new ArrayList<>();
    for (Gpu g : all) cards.add(ours == null || ours.contains(g.uuid()) ? new Gpu(g.uuid(), g.name(), 0, g.total()) : g);
    return pick(choice(), cards, AiEngine.modelBytes(model));
  }

  /** 큰 모델이 쓰는 used 말고 남는 카드 가운데 메모리가 가장 큰 것. 없거나 큰 모델이 어느 카드를 쓰는지 모르면 null. */
  public static Gpu spare(List<Gpu> all, List<Gpu> used) {
    if (used.isEmpty()) return null;
    List<String> ids = new ArrayList<>();
    for (Gpu g : used) ids.add(g.uuid());
    for (Gpu g : all) if (!ids.contains(g.uuid())) return g;
    return null;
  }

  /** 켜져 있는 엔진이 쓰는 카드. 모르거나 카드로 켠 것이 아니면 빈 목록. */
  public static List<Gpu> usedCards(List<Gpu> all, AiEngine.Running running) {
    List<String> ids = usedBy(running);
    List<Gpu> out = new ArrayList<>();
    if (ids != null) for (Gpu g : all) if (ids.contains(g.uuid())) out.add(g);
    return out;
  }

  /** 크기가 bytes 인 파일이 card 에 통째로 들어가는가. */
  static boolean fits(long bytes, Gpu card) { return bytes + CONTEXT_ROOM + MARGIN <= card.free(); }

  /** 답을 빠르게 하는 보조 모델을 올릴 남는 카드. 파일이 없거나 통째로 안 들어가면 null. */
  static Gpu forDraft(List<Gpu> all, List<Gpu> used, Path draft) throws IOException {
    Gpu card = spare(all, used);
    return card != null && draft != null && fits(Files.size(draft), card) ? card : null;
  }

  /** all 에서 card 의 메모리를 bytes 만큼 더 쓴 것으로 본 목록. */
  static List<Gpu> taken(List<Gpu> all, Gpu card, long bytes) {
    List<Gpu> out = new ArrayList<>();
    for (Gpu g : all) out.add(g.uuid().equals(card.uuid()) ? new Gpu(g.uuid(), g.name(), g.used() + bytes, g.total()) : g);
    return out;
  }

  /** 그림 읽기 보조 파일을 올릴 남는 카드. 작은 AI 로 쓸 모델 helper 가 있으면 그 자리를 남긴다. 파일이 없거나 자리가 모자라면 null. */
  static Gpu forVision(List<Gpu> all, List<Gpu> used, Path vision, Path helper) throws IOException {
    Gpu card = spare(all, used);
    if (card == null || vision == null) return null;
    long kept = helper == null ? 0 : AiEngine.modelBytes(helper) + CONTEXT_ROOM;
    return fits(Files.size(vision) + kept, card) ? card : null;
  }

  /** 켜져 있는 엔진을 다시 켜야 지금 고른 카드를 쓰는가. */
  public static boolean needsRestart(Path model, AiEngine.Running running) throws IOException {
    List<String> want = new ArrayList<>();
    for (Gpu g : plan(model, running)) want.add(g.uuid());
    return !want.isEmpty() && !want.equals(usedBy(running));
  }

  /** 고른 카드가 지금 없어 다른 카드로 켰으면 알릴 글, 아니면 null. */
  public static String missing(AiEngine.Running running) {
    Choice c = choice();
    if (c.id().equals(AUTO) || running.variant().equals(AiEngine.CPU)) return null;
    List<Gpu> cards = cards();
    if (cards.isEmpty()) return null;
    if (c.id().equals(ALL)) {
      return cards.size() > 1 ? null : "그래픽 카드를 같이 쓰게 골랐지만 지금은 " + cards.get(0).name() + " 하나만 연결되어 있습니다. 그 카드로 켰습니다.";
    }
    for (Gpu g : cards) if (g.uuid().equals(c.id())) return null;
    return "고른 그래픽 카드 " + c.name() + " 가 연결되어 있지 않습니다. 지금 연결된 카드로 켰습니다.";
  }

  /** 엔진을 켠 카드를 적어 둔다. */
  static void remember(long pid, List<Gpu> cards) throws IOException {
    Files.writeString(AiEngine.stateDir().resolve(USED_FILE), formatUsed(pid, cards), StandardCharsets.UTF_8);
  }

  static String formatUsed(long pid, List<Gpu> cards) {
    StringBuilder b = new StringBuilder().append(pid);
    for (Gpu g : cards) b.append('\n').append(g.uuid()).append('\t').append(g.name());
    return b.toString();
  }

  /** 엔진이 켜질 때 쓴 카드의 uuid. 적어 둔 것이 없으면(옛 판이 켠 엔진) null. */
  private static List<String> usedBy(AiEngine.Running running) {
    return used(running, 0);
  }

  /** 상태 줄에 보일 카드 이름: RTX 5060 Ti + RTX 3060 Laptop. 카드로 켠 것이 아니거나 모르면 엔진 종류. */
  public static String label(AiEngine.Running running) {
    List<String> names = used(running, 1);
    return names == null || names.isEmpty() ? AiEngine.label(running.variant()) : String.join(" + ", names);
  }

  private static List<String> used(AiEngine.Running running, int field) {
    try {
      Path f = AiEngine.stateDir().resolve(USED_FILE);
      return Files.isRegularFile(f) ? parseUsed(Files.readString(f, StandardCharsets.UTF_8), running.pid(), field) : null;
    }
    catch (IOException e) {
      return null;
    }
  }

  static List<String> parseUsed(String text, long pid, int field) {
    String[] lines = text.split("\n");
    if (!lines[0].equals(String.valueOf(pid))) return null;
    List<String> out = new ArrayList<>();
    for (int k = 1; k < lines.length; k++) out.add(lines[k].split("\t", 2)[field]);
    return out;
  }
}
