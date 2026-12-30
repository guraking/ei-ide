package ei.db.ai;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** 질문에 붙이는 파일들을 한 번에 보낼 글 길이 안에 맞춘다. 파일은 통째로 보내고, 다 들어가지 않을 때만 메서드를 고르거나 뺀다. */
public final class AiParts {
  /** 에디터에서 고른 글만 담은 조각의 머리말. 이 조각은 파일을 통째로 보낸 것으로 치지 않는다. */
  public static final String SELECTION = "현재 파일의 고른 부분";

  public static boolean selection(Part p) { return p.head().startsWith("[" + SELECTION); }

  private AiParts() {}

  /** 앞 대화 · 질문 · 붙이는 파일을 더한 글 길이(글자). 엔진의 글 길이를 모를 때. */
  public static final int TOTAL_LIMIT = 120_000;
  /** 답이 더 달라고 한 소스까지 더한 글 길이(글자). 엔진의 글 길이를 모를 때. */
  private static final int MORE_LIMIT = 170_000;

  /** 한 번에 보낼 수 있는 글 길이(글자). total: 처음 질문까지, more: 답이 더 달라고 한 소스까지. */
  public record Room(int total, int more) {
    public static final Room BASE = new Room(TOTAL_LIMIT, MORE_LIMIT);
    /** 생각과 답을 쓸 자리(토큰). */
    private static final int ANSWER = 16_000;
    /** 글 칸에서 AI 가 더 달라고 할 소스에 남기는 몫. */
    private static final int KEPT = 8;
    /** 토큰 하나의 글자 수: 재지 못했을 때, 그리고 잰 값으로 받아들이는 끝값. */
    private static final double USUAL = 2.8;
    private static final double LEAST = 1.2;
    private static final double MOST = 3.8;
    /** 잰 글과 보낼 글의 차이를 두고 덜 채우는 비율. */
    private static final double SAFE = 0.93;

    /** context: 엔진의 글 길이(토큰), perToken: 토큰 하나의 글자 수(재지 못했으면 0). */
    static Room of(int context, double perToken) {
      double chars = (perToken <= 0 ? USUAL : Math.clamp(perToken, LEAST, MOST)) * SAFE;
      int answer = Math.min(ANSWER, context / 4);
      return new Room((int)((context - answer - context / KEPT) * chars), (int)((context - answer) * chars));
    }

    /** 주고받은 글에 이어 더 보낼 수 있는 글 길이(글자). */
    public int left(List<AiChat.Message> messages) {
      int left = more;
      for (AiChat.Message m : messages) left -= m.content().length();
      return left;
    }
  }

  /** 앞 대화로 다시 보내는 글 길이(글자). */
  public static final int HISTORY_LIMIT = 40_000;
  /** 남은 자리가 이보다 적으면(글자) 그 파일은 보내지 않는다. */
  private static final int MIN = 500;

  /** 줄였다는 표시가 쓰는 길이(글자). */
  private static final int CUT_MARK = 200;
  /** 일부만 보낸 파일의 메서드가 있는 줄들을 적는 길이(글자). */
  public static final int MAP = 1_500;

  /** 채우는 차례: 이름을 부른 파일 · 보고 있는 파일 · 화면부터 쿼리까지 이어지는 파일 · 보고 있는 파일이 import 한 파일. */
  public enum Rank { ASKED, CURRENT, FLOW, IMPORT }

  /** 붙일 파일 하나: 머리글 · 알림에 쓰는 이름 · 경로(없으면 null) · 글 · 흐름이 지나가는 메서드 · 쿼리 이름(소문자). */
  public record Part(String head, String name, Path path, String text, Set<String> uses, Rank rank) {}

  /** 붙일 글(없으면 빈 글)과 보낸 파일. cut: 일부만 보낸 파일(이름과 글자 수), dropped: 보내지 못한 파일(이름과 글자 수), whole: 통째로 보낸 파일. */
  public record Fitted(String text, List<Part> sent, List<String> cut, List<String> dropped, Set<Path> whole) {}

  /** 채우는 층: 흐름 · import 는 같은 업무의 파일이 먼저, 공통 폴더의 파일은 맨 뒤. */
  private static final int FLOW_TIER = 2;
  private static final int IMPORT_TIER = 3;
  private static final int FAR = 2;
  private static final int TIERS = IMPORT_TIER + FAR + 1;

  /**
   * asked: 질문에 나온 이름(소문자). 남은 자리보다 큰 파일은 그 이름이나 흐름이 지나가는 메서드만 보낸다. 그런 것이 없으면
   * 이름을 부른 파일 · 보고 있는 파일은 앞부분을, 나머지는 보내지 않는다.
   */
  public static Fitted fit(List<Part> parts, Set<String> asked, int total) { return fit(parts, asked, "", total); }

  /** question: 통째로 못 보내는 파일에서 질문이 말한 줄을 고르는 데 쓴다. */
  public static Fitted fit(List<Part> parts, Set<String> asked, String question, int total) {
    List<Integer> order = new ArrayList<>();
    int[] tier = tiers(parts);
    for (int k = 0; k < parts.size(); k++) order.add(k);
    // import 한 파일은 작은 것부터: 큰 파일 하나 때문에 여럿이 빠지지 않는다. 흐름은 부르는 차례 그대로.
    order.sort(Comparator.<Integer>comparingInt(k -> tier[k]).thenComparing(k -> parts.get(k).rank() == Rank.IMPORT ? parts.get(k).text().length() : 0));
    // 흐름의 앞 파일을 통째로 보내느라 뒤(매퍼 · 쿼리)가 끊기지 않게, 뒤 파일들이 적어도 쓸 자리를 남긴다.
    int[] later = new int[TIERS];
    int[] least = new int[parts.size()];
    for (int k : order) {
      Part p = parts.get(k);
      if (p.rank() != Rank.FLOW) continue;
      // 지나가는 메서드가 없는 파일(DTO)은 남는 자리에 넣는다.
      if (p.uses().isEmpty()) continue;
      String some = AiMethods.pick(p.text(), p.uses(), p.text().length());
      least[k] = some == null ? p.text().length() : Math.min(some.length(), p.text().length());
      later[tier[k]] += least[k];
    }
    String[] out = new String[parts.size()];
    int left = total;
    // 흐름의 자리는 남긴다.
    String[] shared = shared(parts, asked, question, Math.max(total - later[FLOW_TIER], total / 2));
    for (int k : order) {
      Part p = parts.get(k);
      later[tier[k]] -= least[k];
      int kept = later[Math.max(tier[k], FLOW_TIER)];
      int size = p.text().length();
      if (shared != null && p.rank() == Rank.ASKED) out[k] = shared[k];
      else if (size <= left && (p.rank() != Rank.FLOW || size == least[k] || size <= left - kept)) out[k] = p.text();
      // 다 못 보내는 파일도 이어지는 파일들의 자리를 다 쓰지는 않는다.
      else if (left >= MIN) {
        int room = Math.max(left - kept - CUT_MARK, left / 2);
        // 자리가 아주 적으면 줄 목록보다 소스를 넣는다.
        boolean map = p.path() != null && room > 2 * MAP;
        out[k] = some(p, asked, question, map ? room - MAP : room);
        if (map && out[k] != null) out[k] += "\n" + AiLines.map(p.text(), p.name(), MAP);
        // 줄인 것이 통째로 보내는 것보다 길면 줄일 까닭이 없다.
        if (out[k] != null && out[k].length() >= size && size <= left) out[k] = p.text();
      }
      if (out[k] != null) left -= out[k].length();
    }
    StringBuilder b = new StringBuilder();
    List<Part> sent = new ArrayList<>();
    List<String> cut = new ArrayList<>();
    List<String> dropped = new ArrayList<>();
    Set<Path> whole = new HashSet<>();
    for (int k = 0; k < out.length; k++) {
      Part p = parts.get(k);
      int size = p.text().length();
      if (out[k] == null) {
        dropped.add(String.format("%s (%,d자)", p.name(), size));
        continue;
      }
      b.append(p.head()).append('\n').append(out[k]).append("\n\n");
      sent.add(p);
      if (!p.text().equals(out[k])) cut.add(String.format("%s (%,d / %,d자)", p.name(), Math.min(out[k].length(), size), size));
      else if (p.path() != null && !selection(p)) whole.add(p.path());
    }
    return new Fitted(b.toString(), sent, cut, dropped, whole);
  }

  /**
   * 이름을 부른 파일이 여럿이고 total 에 다 안 들어갈 때 하나도 빠지지 않게 나눈 글. 다 들어가면 null.
   * 먼저 파일마다 물은 메서드 · 줄을 넣고, 남은 자리로 작은 파일부터 통째로 바꾼다.
   */
  private static String[] shared(List<Part> parts, Set<String> asked, String question, int total) {
    List<Integer> own = new ArrayList<>();
    long all = 0;
    for (int k = 0; k < parts.size(); k++) {
      if (parts.get(k).rank() != Rank.ASKED) continue;
      own.add(k);
      all += parts.get(k).text().length();
    }
    if (own.size() < 2 || all <= total) return null;
    String[] out = new String[parts.size()];
    int even = total / own.size();
    int left = total;
    // 적게 드는 것부터 넣어, 남긴 자리를 큰 것이 쓴다.
    String[] want = new String[parts.size()];
    for (int k : own) want[k] = part(parts.get(k), asked, question, total, Math.max(even, MIN));
    own.sort(Comparator.comparingInt(k -> want[k].length()));
    for (int n = 0; n < own.size(); n++) {
      int k = own.get(n);
      int room = Math.max(0, left / (own.size() - n));
      out[k] = want[k].length() <= room ? want[k] : part(parts.get(k), asked, question, room, room);
      left -= out[k].length();
    }
    own.sort(Comparator.comparingInt(k -> parts.get(k).text().length()));
    for (int k : own) {
      int more = parts.get(k).text().length() - out[k].length();
      if (more > left) continue;
      out[k] = parts.get(k).text();
      left -= more;
    }
    return out;
  }

  /** 파일에서 물은 메서드 · 쿼리를 limit 글자까지, 그런 것이 없으면 질문이 말한 줄을 lines 글자까지. 통째로가 더 짧으면 통째로. */
  private static String part(Part p, Set<String> asked, String question, int limit, int lines) {
    String map = p.path() == null ? "" : "\n" + AiLines.map(p.text(), p.name(), Math.min(MAP, limit / 4));
    String text = AiMethods.pick(p.text(), wanted(p, asked), limit - map.length() - CUT_MARK);
    int room = Math.min(limit, lines) - map.length() - CUT_MARK;
    if (text == null) text = AiFocus.pick(p.text(), p.name(), question, room);
    if (text == null) text = shorten(p.text(), Set.of(), Math.max(0, room));
    return text.length() + map.length() >= p.text().length() && p.text().length() <= limit ? p.text() : text + map;
  }

  /** p 에서 물은 이름들(소문자). */
  private static Set<String> wanted(Part p, Set<String> asked) {
    Set<String> out = new HashSet<>(asked);
    // 클래스 이름은 생성자 이름이기도 하다. 파일을 부른 말이지 메서드를 부른 말이 아니다.
    out.remove(p.name().replaceFirst("\\..*", "").toLowerCase(Locale.ROOT));
    out.addAll(p.uses());
    return out;
  }

  /** 다 보낼 수 없는 파일에서 limit 글자까지 보낼 것. 고를 것이 없으면 null. */
  private static String some(Part p, Set<String> asked, String question, int limit) {
    String picked = AiMethods.pick(p.text(), wanted(p, asked), limit);
    if (picked == null && p.rank() == Rank.ASKED) picked = AiFocus.pick(p.text(), p.name(), question, limit);
    if (picked != null) return picked;
    return p.rank() == Rank.ASKED || p.rank() == Rank.CURRENT ? shorten(p.text(), Set.of(), limit) : null;
  }

  private static int[] tiers(List<Part> parts) {
    Set<String> folders = new HashSet<>();
    Set<String> stems = new HashSet<>();
    for (Part p : parts) if (p.rank().compareTo(Rank.CURRENT) <= 0) home(p, folders, stems);
    for (Part p : parts) if (folders.isEmpty() && p.name().endsWith("Controller.java")) home(p, folders, stems);
    int[] out = new int[parts.size()];
    Set<String> far = new HashSet<>();
    for (int k = 0; k < out.length; k++) {
      Part p = parts.get(k);
      out[k] = switch (p.rank()) {
        case ASKED -> 0;
        case CURRENT -> 1;
        case FLOW -> FLOW_TIER;
        case IMPORT -> IMPORT_TIER;
      };
      if (out[k] < FLOW_TIER || folders.isEmpty() || !p.name().endsWith(".java") || near(p, folders, stems)) continue;
      out[k] += FAR;
      far.add(base(p));
    }
    // 매퍼 XML 은 짝 인터페이스를 따른다.
    for (int k = 0; k < out.length; k++) if (out[k] >= FLOW_TIER && parts.get(k).name().endsWith(".xml") && far.contains(base(parts.get(k)))) out[k] += FAR;
    return out;
  }

  private static String base(Part p) { return p.name().replaceFirst("\\..*", ""); }

  /** 업무가 아니라 계층을 나누는 폴더 이름. */
  private static final Set<String> LAYERS = Set.of("service", "impl", "controller", "web", "api", "rest", "mapper", "dao", "repository", "persistence", "dto", "vo", "model", "domain", "entity", "request", "response", "param");

  /** p 의 업무 폴더(…/sales/od/service → /sales/od/)와, 이름이 세 낱말이 넘으면 앞 두 낱말. */
  private static void home(Part p, Set<String> folders, Set<String> stems) {
    if (p.path() == null || !p.name().endsWith(".java")) return;
    Path own = p.path().getParent();
    while (own != null && own.getFileName() != null && LAYERS.contains(own.getFileName().toString().toLowerCase(Locale.ROOT))) own = own.getParent();
    Path up = own == null ? null : own.getParent();
    if (up == null || up.getFileName() == null) return;
    folders.add("/" + up.getFileName() + "/" + own.getFileName() + "/");
    String[] words = base(p).split("(?<=[a-z0-9])(?=[A-Z])");
    if (words.length > 2) stems.add(words[0] + words[1]);
  }

  /** file 이 starts 가운데 하나와 같은 업무(폴더나 이름 머리)인가. */
  public static boolean sameWork(Path file, List<Path> starts) {
    Set<String> folders = new HashSet<>();
    Set<String> stems = new HashSet<>();
    for (Path s : starts) home(bare(s), folders, stems);
    return near(bare(file), folders, stems);
  }

  private static Part bare(Path p) { return new Part("", p.getFileName().toString(), p, "", Set.of(), Rank.FLOW); }

  private static boolean near(Part p, Set<String> folders, Set<String> stems) {
    if (p.path() == null) return true;
    String path = p.path().toString().replace('\\', '/');
    for (String f : folders) if (path.contains(f)) return true;
    for (String s : stems) if (p.name().startsWith(s)) return true;
    return false;
  }

  /** 줄마다 왼쪽에 줄 번호를 붙인 글. */
  public static String numbered(String text) {
    StringBuilder b = new StringBuilder();
    int n = 1;
    for (String line : text.split("\n", -1)) b.append(n++).append('\t').append(line).append('\n');
    return b.toString();
  }

  /** 통째로 보내는 p 를 붙일 글에 적은 모양. */
  public static String block(Part p, boolean numbered) { return p.head() + (numbered ? " (왼쪽 숫자는 줄 번호다)\n" + numbered(p.text()) : "\n" + p.text()) + "\n\n"; }

  /** 줄 번호를 붙이면 늘어나는 글 길이(글자). */
  public static int numbers(String text) { return numbered(text).length() - text.length(); }

  /** 통째로 보내는 parts 에 줄 번호를 붙인 붙일 글. 통째로 가지 않은 것은 그대로. */
  public static String numbered(Fitted f, List<Part> parts) {
    String out = f.text();
    for (Part p : parts) if (p.path() != null && f.whole().contains(p.path())) out = out.replace(block(p, false), block(p, true));
    return out;
  }

  /** 보낸 파일마다 화면에 적을 이름. 이름이 같은 파일이 있으면 서로 다르게 보일 만큼 폴더를 붙인다. */
  /** 앞에서부터 total 글자 안에 통째로 들어가는 것만. 맨 앞 것은 넘쳐도 둔다(fit 이 메서드만 고른다). */
  public static List<Part> wholeOnly(List<Part> parts, int total) {
    List<Part> out = new ArrayList<>();
    int left = total;
    for (Part p : parts) {
      if (p.text().length() > left && !out.isEmpty()) continue;
      out.add(p);
      left -= p.text().length();
    }
    return out;
  }

  public static List<String> labels(List<Part> parts) {
    List<String> out = new ArrayList<>();
    for (Part p : parts) {
      int depth = 1;
      while (p.path() != null && depth < p.path().getNameCount() && twins(parts, p, depth)) depth++;
      out.add(depth == 1 ? p.name() : tail(p.path(), depth));
    }
    return out;
  }

  private static boolean twins(List<Part> parts, Part p, int depth) {
    for (Part o : parts) if (o.path() != null && !o.path().equals(p.path()) && tail(o.path(), depth).equals(tail(p.path(), depth))) return true;
    return false;
  }

  private static String tail(Path path, int names) {
    int n = path.getNameCount();
    return path.subpath(Math.max(0, n - names), n).toString().replace('\\', '/');
  }

  /** 붙일 글을 파일마다 나눈 것(머리글부터). numbered 는 줄 번호를 붙인 파일들. */
  public static List<String> blocks(Fitted f, List<Part> numbered) {
    List<String> out = new ArrayList<>();
    int at = 0;
    for (int k = 0; k < f.sent().size(); k++) {
      Part p = f.sent().get(k);
      boolean whole = p.path() != null && f.whole().contains(p.path());
      String next = whole || k + 1 == f.sent().size() ? null : "\n\n" + f.sent().get(k + 1).head() + "\n";
      int end = whole ? at + block(p, false).length() : next == null ? f.text().length() : f.text().indexOf(next, at) + 2;
      out.add(whole && numbered.contains(p) ? block(p, true) : f.text().substring(at, end));
      at = end;
    }
    return out;
  }

  /** 자리가 모자라 빠지거나 줄인 파일을 AI 에게 알리는 글. 없으면 빈 글. */
  public static String left(Fitted f) {
    if (f.dropped().isEmpty() && f.cut().isEmpty()) return "";
    return "\n[자리가 모자라 빠지거나 줄인 파일] 답에 필요하면 「필요: 이름」 으로 달라고 한다. " + String.join(", ", f.cut()) + (f.cut().isEmpty() || f.dropped().isEmpty() ? "" : ", ") + String.join(", ", f.dropped()) + "\n";
  }

  /** limit 글자가 넘으면 asked(소문자 이름)의 메서드 · 쿼리를 골라 보인다. 그런 것이 없으면 앞부분만. */
  public static String shorten(String text, Set<String> asked, int limit) {
    if (text.length() <= limit) return text;
    String picked = AiMethods.pick(text, asked, limit);
    return picked != null ? picked : text.substring(0, limit) + "\n…(길어서 " + (text.length() - limit) + "자 줄임)";
  }

  /** asked(소문자 이름)의 메서드 · 쿼리와 그것이 부르는 것만. 그런 것이 없으면 null. */
  public static String pick(String text, Set<String> asked, int limit) { return AiMethods.pick(text, asked, limit); }

  /** 앞 대화가 HISTORY_LIMIT 를 넘으면 요약할 앞쪽 메시지 수. 질문마다 요약하지 않게 반은 비운다. */
  public static int old(List<AiChat.Message> history) {
    return recent(history).size() == history.size() ? 0 : history.size() - recent(history, HISTORY_LIMIT / 2).size();
  }

  /** 앞 대화에서 HISTORY_LIMIT 에 드는 뒤쪽 것(질문 · 답 짝으로). */
  public static List<AiChat.Message> recent(List<AiChat.Message> history) { return recent(history, HISTORY_LIMIT); }

  private static List<AiChat.Message> recent(List<AiChat.Message> history, int limit) {
    int used = 0;
    int from = history.size();
    while (from >= 2) {
      used += history.get(from - 1).content().length() + history.get(from - 2).content().length();
      if (used > limit) break;
      from -= 2;
    }
    return List.copyOf(history.subList(from, history.size()));
  }

  /** 이번 질문에 이름이 없으면 앞에서 이름을 부른 가장 가까운 질문, 있으면 이번 질문. */
  public static String naming(String question, List<AiChat.Message> history) {
    if (!AiSource.names(question).isEmpty()) return question;
    for (int k = history.size() - 1; k >= 0; k--) {
      AiChat.Message m = history.get(k);
      if (m.role().equals("user") && !AiSource.names(m.content()).isEmpty()) return m.content();
    }
    return question;
  }
}
