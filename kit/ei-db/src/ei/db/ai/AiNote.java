package ei.db.ai;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 문제 하나를 찾는 동안 고쳐 쓰는 메모. 토큰을 비운 뒤에는 AI 가 이것만 읽고 이어 간다. IntelliJ 클래스를 쓰지 않는다. */
public final class AiNote {
  /** 끝을 모르는 파일을 통째로 읽었을 때의 줄 수. */
  private static final int WHOLE = 100_000;
  /** 달라고 한 줄이 이만큼 겹치면 이미 읽은 것이다. */
  private static final double SAME = 0.8;
  /** 파일 하나를 이만큼 보냈으면 읽은 줄은 다시 보내지 않는다. */
  private static final int AGAIN = 2;
  /** 고쳐 쓴 메모가 앞의 메모를 이 수로 나눈 것보다 짧으면 전체를 다시 쓴 것이 아니라 바뀐 것만 적은 것이다. */
  private static final int SHRUNK = 2;
  /** 통째로 읽은 파일 하나에 적는 쿼리 · 메서드 이름의 길이(글자). */
  private static final int NAMES = 600;
  private static final Pattern HEAD = Pattern.compile("(?m)^── (.+?) ──\\n(?:\\(전체 (\\d+)줄 가운데 (\\d+)~(\\d+)줄)?");
  private static final Pattern NOTE = Pattern.compile("(?m)^[\\s>*#-]*메모[*\\s]*[::][*\\s]*(\\S.*)$");
  private static final Pattern CAUSE = Pattern.compile("(?ms)^[\\s>*#-]*원인[*\\s]*[::].*");
  private static final Pattern THINK = Pattern.compile("(?s)<think>.*?</think>");
  private static final Pattern FENCE = Pattern.compile("(?m)^```\\w*\\s*$\\n?");
  private static final Pattern ASKING = Pattern.compile("(?m)^[\\s>*-]*(?:필요|검색)\\s*[::].*$");

  /** 파일 하나에서 읽은 줄. now: 비운 뒤 다시 읽은 줄, twice: 두 번 읽은 줄. */
  private static final class Read {
    final BitSet now = new BitSet();
    final BitSet ever = new BitSet();
    final BitSet twice = new BitSet();
    boolean whole;
    /** 보낸 횟수. */
    int times;
    /** 비운 뒤에 보냈는가. */
    boolean fresh;
    /** 통째로 보냈을 때 그 안에 있던 쿼리 · 메서드 이름. */
    final Set<String> names = new java.util.LinkedHashSet<>();
  }

  private final String question;
  /** 후보 하나: 경로 · 설명 · 질문에 맞은 메서드나 쿼리 이름들. */
  public record Candidate(String path, String label, Set<String> members) {}

  /** 아직 안 본 후보. */
  private final Map<String, Candidate> left = new LinkedHashMap<>();
  private final Map<String, Read> read = new LinkedHashMap<>();
  private final Set<String> searched = new LinkedHashSet<>();
  private final Set<String> facts = new LinkedHashSet<>();
  /** AI 가 고쳐 쓴 글. */
  private String body = "";
  private String cause = "";

  public AiNote(String question) { this.question = question; }

  public void candidate(String path, String label, Set<String> members) {
    for (String r : read.keySet()) if (same(r, path)) return;
    left.putIfAbsent(path, new Candidate(path, label, members));
  }

  /** 앞 폴더를 덜 적은 경로도 같은 파일로 본다. */
  private static boolean same(String a, String b) { return a.equals(b) || a.endsWith("/" + b) || b.endsWith("/" + a); }

  /** AI 의 답에서 메모와 원인을 옮겨 적는다. 「메모:」 가 없는 말(하려는 일)은 사실이 아니므로 적지 않는다. */
  public void said(String reply) {
    String text = THINK.matcher(reply).replaceAll("");
    for (Matcher m = NOTE.matcher(text); m.find(); ) facts.add(m.group(1).replace("**", "").strip().replaceFirst("^[-•]\\s+", ""));
    Matcher c = CAUSE.matcher(text);
    if (c.find()) cause = c.group().strip();
  }

  /** AI 가 고쳐 쓴 메모로 바꾼다. 쓰지 못했으면 적어 둔 것을 그대로 둔다. */
  public void rewrite(String text) {
    String made = ASKING.matcher(FENCE.matcher(THINK.matcher(text).replaceAll("")).replaceAll("")).replaceAll("").strip();
    // 모델이 메모 앞에 붙인 「메모 갱신:」 같은 머리말은 메모가 아니다.
    made = made.replaceFirst("^#*\\s*메모(?:\\s*갱신)?\\s*[:：]?\\s*\\R+", "");
    // 말 뒤에 줄바꿈 없이 붙여 쓴 제목은 제목으로 읽히지 않는다.
    made = made.replaceAll("(?<=[^\\s#])(?=##\\s)", "\n\n");
    if (made.isEmpty()) return;
    // 바뀐 것만 적은 글로 메모 전체를 바꾸면 앞서 확인한 사실이 사라진다. 그때는 적어 둔 것 뒤에 덧붙인다.
    if (made.length() * SHRUNK < body.length()) {
      body = body + "\n\n## 덧붙인 메모\n" + made;
      return;
    }
    body = made;
    facts.clear();
  }

  /** 이 파일을 지금 한 줄이라도 읽어 두었는가. */
  public boolean touched(String name) {
    for (Map.Entry<String, Read> e : read.entrySet()) if (same(e.getKey(), name) && !e.getValue().now.isEmpty()) return true;
    return false;
  }

  /** 통째로 보낸 파일. */
  public void whole(String path) { mark(path, 1, WHOLE); }

  /** SourceShare 가 보낸 글에서 어느 파일의 어느 줄을 읽었는지 적는다. */
  public void sent(String text) {
    for (Matcher m = HEAD.matcher(text); m.find(); ) {
      String path = m.group(1);
      if (m.group(3) != null) mark(path, Integer.parseInt(m.group(3)), Integer.parseInt(m.group(4)));
      // 메서드만 골라 보낸 큰 파일은 어느 줄인지 모른다.
      else if (text.contains("[" + path + " 전체 ")) at(path);
      else {
        mark(path, 1, WHOLE);
        int end = text.indexOf("\n── ", m.end());
        try {
          for (AiMethods.Method k : AiMethods.all(text.substring(m.end(), end < 0 ? text.length() : end))) if (!k.name().isBlank()) read.get(path).names.add(k.name());
        }
        catch (RuntimeException e) {
          // 이름을 못 읽어도 읽은 줄은 그대로 적는다.
          AiCuts.note("메모 이름", path + " 의 쿼리 · 메서드 이름을 읽지 못함");
        }
      }
    }
  }

  public void searched(String word) { searched.add(word); }

  /** 지금까지 검색한 글자들. */
  public Set<String> searches() { return Set.copyOf(searched); }

  private Read at(String path) {
    left.keySet().removeIf(l -> same(l, path));
    Read r = read.computeIfAbsent(path, k -> new Read());
    r.times++;
    r.fresh = true;
    return r;
  }

  private void mark(String path, int from, int to) {
    Read r = at(path);
    BitSet lines = new BitSet();
    lines.set(from, to + 1);
    r.whole |= to >= WHOLE;
    r.now.or(lines);
    BitSet again = (BitSet)lines.clone();
    again.and(r.ever);
    r.twice.or(again);
    r.ever.or(lines);
  }

  /** 지금 대화에 있거나 두 번 읽은 자리를 또 달라고 하는가. 줄 범위만 조금 바꿔 달라고 해도, 이미 두 번 보낸 파일에서 거의 다 읽은 줄이면 같다. want 는 「파일」 이나 「파일:120~260」. */
  public boolean known(String want) {
    AiLines.Want w = AiLines.want(want);
    String name = w.name().replace('\\', '/');
    if (!name.matches(".*\\.\\w{2,5}")) return false;
    int from = w.lines() == null ? 1 : w.lines().from();
    int to = w.lines() == null ? WHOLE : w.lines().to();
    List<Read> same = new ArrayList<>();
    for (Map.Entry<String, Read> e : read.entrySet()) if (same(e.getKey(), name)) same.add(e.getValue());
    // 이름이 같은 파일이 여럿이면 어느 것인지 모른다.
    if (same.size() != 1) return false;
    Read r = same.get(0);
    if (w.lines() == null) return r.whole && r.fresh || r.times >= AGAIN;
    int all = to - from + 1;
    return r.now.get(from, to + 1).cardinality() >= all * SAME || r.twice.get(from, to + 1).cardinality() >= all * SAME
           || r.times >= AGAIN && r.ever.get(from, to + 1).cardinality() >= all * SAME;
  }

  /** want 의 줄 범위에서 지금 보이는 줄(두 번 넘게 보낸 파일은 한 번이라도 보낸 줄)을 앞뒤로 덜어 낸 요청. 덜 것이 없으면 want 그대로. */
  public String rest(String want) {
    AiLines.Want w = AiLines.want(want);
    String name = w.name().replace('\\', '/');
    if (w.lines() == null || !name.matches(".*\\.\\w{2,5}")) return want;
    List<Read> same = new ArrayList<>();
    for (Map.Entry<String, Read> e : read.entrySet()) if (same(e.getKey(), name)) same.add(e.getValue());
    if (same.size() != 1) return want;
    Read r = same.get(0);
    BitSet seen = r.times >= AGAIN ? r.ever : r.now;
    int from = seen.nextClearBit(w.lines().from());
    int to = seen.previousClearBit(w.lines().to());
    return from > to || from == w.lines().from() && to == w.lines().to() ? want : w.name() + ":" + from + "~" + to;
  }

  /** 아직 안 본 후보들. 질문에 가까운 것부터. */
  public List<Candidate> unseen() { return List.copyOf(left.values()); }

  /** 이어 보냈거나 찾지 못한 후보를 뺀다. */
  public void skip(List<Candidate> done) { left.values().removeAll(done); }

  /** 토큰을 비웠다. 지금 대화에 없는 줄은 달라고 하면 다시 보낸다. */
  public void cleared() {
    for (Read r : read.values()) {
      r.now.clear();
      r.twice.clear();
      r.times = 0;
      r.fresh = false;
    }
  }

  /** 화면에 보일 글. 질문 줄은 뺀다. */
  public String shown() {
    String text = text();
    // 화면에는 후보를 늘어놓지 않고 수만 적는다.
    int at = text.indexOf(LEFT_HEAD);
    if (at >= 0) text = text.substring(0, at) + LEFT_HEAD.stripTrailing() + " " + left.size() + "개\n";
    return text.substring(text.indexOf('\n') + 1).strip();
  }

  /** 확인한 사실과 원인만. 답을 쓸 때는 무엇을 읽었는지가 필요 없다. */
  public String found() {
    StringBuilder b = new StringBuilder("# ").append(question.strip().replaceAll("\\s*\\n\\s*", " ")).append("\n");
    if (!body.isEmpty()) b.append('\n').append(body).append('\n');
    if (!facts.isEmpty()) {
      b.append(body.isEmpty() ? "\n## 확인한 사실\n" : "\n## 새로 확인한 사실\n");
      for (String f : facts) b.append("- ").append(f).append('\n');
    }
    if (!cause.isEmpty()) b.append("\n## 찾은 원인\n").append(cause).append('\n');
    return b.toString();
  }

  private static final java.util.regex.Pattern INNER = java.util.regex.Pattern.compile("(?ms)^[ \\t]*#+[ \\t]*「?(?:상관없는 것|다음에 볼 곳)」?[^\\n]*\\n.*?(?=^[ \\t]*#+[ \\t]|\\z)");

  /** 답에 보이는 메모 글. 「상관없는 것」 · 「다음에 볼 곳」 절은 AI 가 찾을 때만 쓰는 것이라 뺀다(접힌 메모에는 남는다). */
  public static String seen(String memo) {
    return INNER.matcher(memo).replaceAll("").strip();
  }

  /** 답 대신 메모를 보일 때의 글. 요청 글 제목과 AI 가 찾을 때만 쓰는 절은 뺀다. */
  public String told() {
    String text = found();
    return seen(text.substring(text.indexOf('\n') + 1));
  }

  /** 사용자에게 묻고 멈출 때 질문 위에 보이는 글. 요청 글은 다시 적지 않고, 메모에 이미 있는 사실은 한 번만 적는다. */
  public String asking() {
    String body = seen(this.body);
    StringBuilder b = new StringBuilder(body);
    List<String> fresh = new ArrayList<>();
    for (String f : facts) if (!body.contains(f.strip())) fresh.add(f);
    if (!fresh.isEmpty()) {
      b.append(body.contains("## 확인한 사실") ? "\n\n## 새로 확인한 사실\n" : "\n\n## 확인한 사실\n");
      for (String f : fresh) b.append("- ").append(f).append('\n');
    }
    if (!cause.isEmpty()) b.append("\n\n## 찾은 원인\n").append(cause);
    return b.toString().strip();
  }

  public String text() {
    StringBuilder b = new StringBuilder(found());
    if (!read.isEmpty()) {
      b.append("\n## 읽은 파일\n");
      for (Map.Entry<String, Read> e : read.entrySet()) b.append("- ").append(e.getKey()).append(lines(e.getValue())).append('\n');
    }
    if (!searched.isEmpty()) b.append("\n## 검색한 글자\n- ").append(String.join("\n- ", searched)).append('\n');
    return b.append(candidates()).toString();
  }

  /** 아직 안 본 후보들. 없으면 빈 글. */
  private static final String LEFT_HEAD = "\n## 아직 안 본 후보\n";

  public String candidates() {
    if (left.isEmpty()) return "";
    StringBuilder b = new StringBuilder(LEFT_HEAD);
    for (Candidate c : left.values()) b.append("- ").append((c.path() + " : " + c.label() + " " + String.join(", ", c.members())).replaceAll("[\\s:]+$", "")).append('\n');
    return b.toString();
  }

  private static String lines(Read r) {
    if (r.whole) {
      // 「전체」 만 적으면 그 안의 쿼리를 다 따져 본 것처럼 보인다. 무엇이 들어 있었는지 이름을 적는다.
      if (r.names.size() < 2) return " (전체)";
      StringBuilder names = new StringBuilder();
      int told = 0;
      for (String n : r.names) {
        if (names.length() + n.length() > NAMES) break;
        names.append(told++ == 0 ? "" : ", ").append(n);
      }
      return " (전체 · 쿼리 · 메서드 " + r.names.size() + "개: " + names + (told < r.names.size() ? ", …" : "") + ")";
    }
    if (r.ever.isEmpty()) return " (일부)";
    List<String> out = new ArrayList<>();
    for (int from = r.ever.nextSetBit(0); from >= 0; ) {
      int to = r.ever.nextClearBit(from) - 1;
      out.add(from + "~" + to);
      from = r.ever.nextSetBit(to + 1);
    }
    return " (" + String.join(", ", out) + "줄)";
  }
}
