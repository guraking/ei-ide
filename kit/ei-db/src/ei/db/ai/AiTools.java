package ei.db.ai;

import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.lang.ref.SoftReference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * AI 가 스스로 소스를 찾아 읽는 도구들: search(정규식) · glob(파일 이름) · read(줄 번호와 함께) · table(DB 테이블 구조).
 * 질문 하나에 하나를 만든다. 자르거나 덜 보인 것은 모두 AI 에게도 알리고 AiCuts 에도 적는다. IntelliJ 클래스를 쓰지 않는다.
 */
public final class AiTools {
  /** 검색 · 파일 이름 찾기가 한 번에 보이는 수. */
  static final int HITS = 100;
  /** 덜 보인 것 가운데 이름을 적는 수. 넘으면 폴더로 묶는다. */
  private static final int NAMED = 20;
  /** 줄 수를 적지 않은 read 가 보이는 줄 수. */
  static final int LINES = 1_000;
  /** 한 줄에서 보이는 길이(글자): 검색 · 읽기. */
  static final int HIT_WIDE = 300;
  static final int READ_WIDE = 2_000;
  /** 결과 하나의 길이 한도(글자). 작은 모델에서는 읽는 길이의 다섯에 하나까지다. */
  private static final int MOST = 60_000;
  /** 비슷한 이름의 파일을 알리는 수. */
  private static final int ALIKE = 20;
  /** 정규식 하나가 모든 파일을 훑는 데 쓸 수 있는 시간. */
  private static final long SEARCH_MILLIS = 20_000;
  /** 비운 도구 결과 자리에 남기는 글. */
  public static final String GONE = "(자리를 비우려고 지운 결과다. 필요하면 같은 호출로 다시 읽는다.)";
  /** 같은 호출의 결과가 위에 남아 있을 때의 답. */
  public static final String SAME = "바로 위 대화에 같은 호출의 결과가 그대로 있다. 다시 부르지 말고 그 결과를 쓴다. 더 볼 곳이 있으면 다른 파일 · 줄 · 낱말로 찾고, 충분하면 답을 쓴다.";
  /** 토큰 하나의 글자 수(어림). */
  public static final double PER_TOKEN = 2.5;

  private static final Set<String> KNOWN = Set.of("search", "glob", "read", "table");
  /** 모델이 달리 부르는 도구 이름(소문자, 밑줄 없이). */
  private static final Map<String, String> ALIASES = Map.ofEntries(Map.entry("grep", "search"), Map.entry("ripgrep", "search"), Map.entry("searchfiles", "search"), Map.entry("searchcode", "search"),
                                                                   Map.entry("findfiles", "glob"), Map.entry("find", "glob"), Map.entry("listfiles", "glob"), Map.entry("ls", "glob"),
                                                                   Map.entry("readfile", "read"), Map.entry("viewfile", "read"), Map.entry("view", "read"), Map.entry("cat", "read"), Map.entry("open", "read"),
                                                                   Map.entry("describetable", "table"), Map.entry("tableschema", "table"));
  /** 도구로 불리지 않고 글로 찍힌 호출의 시작: {@code <function=search>} · {@code <atem:invoke name="read">} · {@code {"name":"glob","arguments":}. */
  private static final Pattern TYPED;
  static {
    String name = "(?:" + String.join("|", KNOWN) + ")";
    TYPED = Pattern.compile("(?:<[\\w:]*(?:tool|function)_calls?>\\s*)*(?:<function=" + name + "\\b|<[\\w:]*invoke\\s+name=[\"']?" + name + "\\b"
                            + "|\\{\\s*\"name\"\\s*:\\s*\"" + name + "\"\\s*,\\s*\"(?:arguments|parameters)\")");
  }
  private static final Pattern TYPED_END = Pattern.compile("</(?:function|[\\w:]*invoke|[\\w:]*(?:tool|function)_calls?)>");

  private final Map<String, Path> files;
  private final Map<Path, String> open;
  private final @Nullable Function<String, String> table;
  private final BooleanSupplier stopped;
  /** 결과 하나의 길이 한도(글자). */
  private final int most;
  private final Map<Path, SoftReference<String>> texts = new ConcurrentHashMap<>();
  /** 읽은 파일 → 그때 글의 해시. */
  private final Map<Path, Integer> read = new LinkedHashMap<>();
  private String label = "";

  /**
   * @param files   루트 기준 경로 → 파일
   * @param open    에디터에서 고치고 아직 저장하지 않은 파일의 지금 글
   * @param table   테이블 이름 → 구조를 적은 글(없으면 빈 글). 접속이 없으면 null
   * @param limit   모델이 한 번에 읽는 길이(토큰). 모르면 0
   * @param stopped 사용자가 멈췄는가
   */
  public AiTools(Map<String, Path> files, Map<Path, String> open, @Nullable Function<String, String> table, int limit, BooleanSupplier stopped) {
    this.files = new TreeMap<>(files);
    this.open = new HashMap<>(open);
    this.table = table;
    this.stopped = stopped;
    most = limit <= 0 ? MOST : (int)Math.min(MOST, limit * PER_TOKEN / 5);
  }

  /** 엔진에 보내는 도구 설명. */
  public String json() {
    String all = tool("search", "프로젝트 전체에서 정규식으로 줄을 찾는다. 파일 · 줄 번호와 앞뒤 한 줄을 돌려준다. 대소문자를 가린다((?i) 로 끌 수 있다).",
                      "\"pattern\":" + words("정규식") + ",\"path\":" + words("찾을 경로 glob. 예: src/**/*.xml. 없으면 전체"), "pattern") + "," +
                 tool("glob", "파일 이름으로 찾는다.", "\"pattern\":" + words("glob. 예: **/*Service.java"), "pattern") + "," +
                 tool("read", "파일을 줄 번호와 함께 읽는다. 기본 " + LINES + "줄.",
                      "\"path\":" + words("파일 경로") + ",\"start\":" + number("시작 줄(1부터)") + ",\"lines\":" + number("줄 수"), "path");
    if (table != null) all += "," + tool("table", "DB 에 있는 테이블의 실제 칼럼 · 타입 · 주석을 읽는다.", "\"name\":" + words("테이블 이름"), "name");
    return "[" + all + "]";
  }

  private static String tool(String name, String what, String args, String need) {
    return "{\"type\":\"function\",\"function\":{\"name\":\"" + name + "\",\"description\":" + Json.quote(what) + ",\"parameters\":{\"type\":\"object\",\"properties\":{" + args + "},\"required\":[\"" + need + "\"]}}}";
  }

  private static String words(String what) { return "{\"type\":\"string\",\"description\":" + Json.quote(what) + "}"; }
  private static String number(String what) { return "{\"type\":\"integer\",\"description\":" + Json.quote(what) + "}"; }

  /** 도구 하나를 돌려 AI 에게 줄 글을 만든다. */
  public String run(AiChat.Call c) {
    label = "";
    if (c.args() == null) return "인자가 JSON 이 아니다. 인자를 JSON 객체로 다시 적어 부른다.";
    String tool = tool(c.name());
    if (!KNOWN.contains(tool) || tool.equals("table") && table == null) return "없는 도구다: " + c.name() + ". search · glob · read" + (table == null ? "" : " · table") + " 만 있다.";
    String asked = string(c, "pattern", "path", "file_path", "name", "query", "text");
    if (asked.isBlank()) return "무엇을 찾을지 적지 않았다. " + (tool.equals("read") ? "path" : tool.equals("table") ? "name" : "pattern") + " 를 적는다.";
    return switch (tool) {
      case "search" -> search(string(c, "pattern", "query", "text"), string(c, "path"));
      case "glob" -> glob(string(c, "pattern", "path", "name", "query"));
      case "read" -> {
        int start = integer(c, 1, "start", "start_line", "offset", "line");
        int end = integer(c, 0, "end", "end_line");
        yield read(string(c, "path", "file_path", "name"), start, end >= start ? end - start + 1 : integer(c, LINES, "lines", "limit"));
      }
      default -> table(string(c, "name", "path", "pattern", "query"));
    };
  }

  /** 모델이 적은 도구 이름을 우리 이름으로. 모르는 이름이면 그대로다. */
  private static String tool(String said) {
    String name = said.toLowerCase(Locale.ROOT).replaceAll("[_-]", "");
    return KNOWN.contains(name) ? name : ALIASES.getOrDefault(name, said);
  }

  /** 글로 찍힌 도구 호출을 뺀 글. 닫히지 않은 호출은 끝까지 뺀다. 코드 블록과 백틱 안의 것은 보기로 적은 것이라 둔다. */
  static String untyped(String text) {
    Matcher m = TYPED.matcher(text);
    while (m.find()) {
      String before = text.substring(0, m.start());
      String line = before.substring(before.lastIndexOf('\n') + 1);
      if (before.lines().filter(l -> l.stripLeading().startsWith("```")).count() % 2 == 1 || line.chars().filter(c -> c == '`').count() % 2 == 1) continue;
      int end = -1;
      for (Matcher e = TYPED_END.matcher(text).region(m.end(), text.length()); e.find(); ) end = e.end();
      return (before.stripTrailing() + "\n\n" + (end < 0 ? "" : text.substring(end).strip())).strip();
    }
    return text;
  }

  /** 방금 돌린 도구를 화면에 보일 한 줄. 못 찾았으면 빈 글. */
  public String label() { return label; }

  /** 읽은 파일들. */
  public List<Path> read() { return List.copyOf(read.keySet()); }

  /** 읽은 파일 → 읽을 때 글의 해시. 다음 질문에서 {@link #changed} 로 견준다. */
  public Map<Path, Integer> seen() { return new LinkedHashMap<>(read); }

  /** 앞 질문에서 읽은 파일 가운데 그 뒤 글이 바뀐 것을 알리는 글. 없으면 빈 글. */
  public String changed(Map<Path, Integer> before) {
    List<String> out = new ArrayList<>();
    for (Map.Entry<String, Path> e : files.entrySet()) {
      Integer was = before.get(e.getValue());
      if (was == null) continue;
      try {
        if (text(e.getKey()).hashCode() != was) out.add(e.getKey());
      }
      catch (IOException x) {
        out.add(e.getKey() + " (지금은 읽을 수 없음)");
      }
    }
    if (out.isEmpty()) return "";
    AiCuts.note("바뀐 파일", "앞에서 읽은 뒤 바뀌었다고 AI 에게 알림: " + String.join(", ", out));
    return "[앞에서 읽은 뒤 바뀐 파일] 앞에 있는 글은 옛 글이다. 쓰려면 다시 읽는다: " + String.join(", ", out) + "\n";
  }

  /** 고치거나 새로 만든 파일을 이 글로 찾고 읽게 한다. name 은 루트 기준 경로다. */
  public void put(String name, Path file, String text) {
    if (!files.containsValue(file)) files.put(name.replace('\\', '/'), file);
    open.put(file, text);
  }

  private String table(String name) {
    String found = table.apply(name.strip());
    if (found.isBlank()) return "그런 테이블을 DB 에서 찾지 못했다: " + name;
    label = "테이블 " + name.strip();
    return found;
  }

  /** 파일들을 훑은 것: 파일 → 맞은 줄들(0부터), 읽지 못한 파일들, 시간을 넘겼는가. */
  private record Scan(Map<String, List<Integer>> found, List<String> failed, boolean late) {}

  private Scan scan(Pattern p, List<String> in, long until) {
    Map<String, List<Integer>> found = new HashMap<>();
    List<String> failed = new ArrayList<>();
    boolean late = false;
    for (Hits h : in.parallelStream().map(f -> hits(p, f, until)).toList()) {
      late |= h.late();
      if (h.failed()) failed.add(h.file());
      if (!h.lines().isEmpty()) found.put(h.file(), h.lines());
    }
    return new Scan(found, failed, late);
  }

  private static final Pattern META = Pattern.compile("[\\[\\](){}*+?|^$\\\\]");
  private static final Pattern NAME = Pattern.compile("[\\w$]+(?:\\.[\\w$]+)*");
  /** saveOrderList · ORDER_ID 를 낱말로 나누는 자리. */
  private static final Pattern WORDS = Pattern.compile("_+|(?<=[a-z0-9])(?=[A-Z])");

  /** 적은 그대로는 0건일 때 차례로 풀어서 찾아볼 것: 무엇을 풀었는지 → 정규식. */
  static Map<String, Pattern> looser(String pattern) {
    Map<String, Pattern> out = new LinkedHashMap<>();
    int any = Pattern.MULTILINE | Pattern.CASE_INSENSITIVE;
    try {
      out.put("대소문자를 가리지 않고", Pattern.compile(pattern, any));
    }
    catch (PatternSyntaxException e) {
      // 아래에서 글자 그대로 찾는다.
    }
    String plain = pattern.strip();
    if (META.matcher(plain).find() || plain.contains(" ")) {
      // 정규식으로 쓰려고 붙인 역슬래시는 떼고, 빈칸은 줄바꿈까지 맞춘다.
      List<String> parts = new ArrayList<>();
      for (String one : plain.replaceAll("\\\\(?=[^\\w\\s])", "").split("\\s+|\\\\s[*+]?")) if (!one.isEmpty()) parts.add(Pattern.quote(one));
      if (!parts.isEmpty()) out.put("정규식이 아니라 글자 그대로", Pattern.compile(String.join("\\s+", parts), any));
    }
    if (NAME.matcher(plain).matches()) {
      List<String> words = new ArrayList<>();
      for (String w : WORDS.split(plain.substring(plain.lastIndexOf('.') + 1))) if (!w.isEmpty()) words.add(Pattern.quote(w));
      if (words.size() > 1 || plain.contains(".")) out.put("이름의 모양(orderId · ORDER_ID)을 가리지 않고", Pattern.compile(String.join("_?", words), any));
    }
    return out;
  }

  String search(String pattern, String path) {
    Pattern p = null;
    String how = "";
    String broken = "";
    Scan got = null;
    List<String> in = new ArrayList<>();
    for (String f : files.keySet()) if (match(f, path)) in.add(f);
    if (in.isEmpty()) return "path 에 맞는 파일이 없다: " + path;
    long until = System.nanoTime() + SEARCH_MILLIS * 1_000_000;
    try {
      p = Pattern.compile(pattern, Pattern.MULTILINE);
      got = scan(p, in, until);
    }
    catch (PatternSyntaxException e) {
      how = broken = "정규식이 틀려(" + e.getDescription() + ") ";
    }
    if (got == null || got.found().isEmpty() && !got.late()) {
      if (got != null) how = "적은 그대로는 0건이라 ";
      for (Map.Entry<String, Pattern> e : looser(pattern).entrySet()) {
        if (stopped.getAsBoolean()) break;
        got = scan(e.getValue(), in, until);
        if (got.found().isEmpty() && !got.late()) continue;
        p = e.getValue();
        how += e.getKey() + " 찾았다. ";
        AiCuts.note("검색 풀어서", "「" + pattern + "」 " + how.strip());
        break;
      }
      if (got == null) return how + "찾지 못했다. 글자를 찾으려면 괄호 · 별표 앞에 역슬래시를 붙인다.";
      if (!broken.isEmpty() && got.found().isEmpty() && !got.late()) {
        AiCuts.note("정규식 오류", "「" + pattern + "」 " + broken);
        return broken + "글자 그대로도 찾지 못했다. 소스에 없다는 뜻이 아니다. 정규식을 고쳐 다시 찾는다. 글자를 찾으려면 괄호 · 별표 앞에 역슬래시를 붙인다.";
      }
    }
    Map<String, List<Integer>> found = got.found();
    List<String> failed = got.failed();
    if (!failed.isEmpty()) AiCuts.left("읽지 못한 파일", failed);
    if (stopped.getAsBoolean()) return "멈췄다.";
    if (got.late()) {
      AiCuts.note("검색 " + SEARCH_MILLIS / 1000 + "초", "오래 걸려 끝까지 찾지 못함: " + pattern);
      return "정규식이 너무 오래 걸려 끝내지 못했다. 더 짧고 뚜렷한 낱말로 바꾸거나 path 로 범위를 좁힌다.";
    }
    int total = 0;
    for (List<Integer> l : found.values()) total += l.size();
    String unread = failed.isEmpty() ? "" : "\n읽지 못한 파일 " + failed.size() + "개는 찾아보지 못했다. 거기에 없다고 할 수 없다: " + less(failed);
    if (total == 0) return "찾은 것이 없다. " + (path.isBlank() ? "" : path + " 에 맞는 ") + "파일 " + in.size() + "개를 대소문자와 이름 모양을 가리지 않고도 찾아보았다." + unread;
    StringBuilder b = new StringBuilder();
    int shown = 0;
    int cut = 0;
    List<String> rest = new ArrayList<>();
    for (String f : in) {
      List<Integer> lines = found.get(f);
      if (lines == null) continue;
      if (shown >= HITS || b.length() >= most) {
        rest.add(f + " " + lines.size() + "건");
        continue;
      }
      String[] text;
      List<AiMethods.Method> units;
      int[] starts;
      try {
        String whole = text(f);
        text = whole.split("\n", -1);
        units = AiMethods.all(whole);
        starts = starts(text);
      }
      catch (IOException e) {
        rest.add(f + " " + lines.size() + "건");
        continue;
      }
      b.append("── ").append(f).append('\n');
      Set<Integer> hit = new LinkedHashSet<>(lines);
      int done = -1;
      int mine = 0;
      AiMethods.Method shownIn = null;
      for (int i : lines) {
        if (shown >= HITS || b.length() >= most) break;
        if (done >= 0 && i - 1 > done + 1) b.append("  …\n");
        // 맞은 줄만으로는 어느 메서드 · 쿼리인지 모른다.
        AiMethods.Method unit = null;
        for (AiMethods.Method m : units) if (m.from() <= starts[i] + text[i].length() && starts[i] < m.to()) unit = m;
        if (unit != null && unit != shownIn) b.append("  [").append(unit.name()).append(' ').append(line(starts, unit.from())).append('~').append(line(starts, unit.to() - 1)).append("줄]\n");
        shownIn = unit;
        for (int k = Math.max(done + 1, Math.max(0, i - 1)); k < Math.min(text.length, i + 2); k++) {
          if (k > i && hit.contains(k)) break;
          if (text[k].length() > HIT_WIDE) cut++;
          b.append(k + 1).append(hit.contains(k) ? ": " : "- ").append(wide(text[k], hit.contains(k) ? at(p, text[k], until) : 0, HIT_WIDE)).append('\n');
          done = k;
        }
        shown++;
        mine++;
      }
      if (mine < lines.size()) rest.add(f + " " + (lines.size() - mine) + "건");
    }
    String head = found.size() + "개 파일, " + total + "건";
    if (!rest.isEmpty()) {
      head += " 가운데 " + shown + "건만 보인다. path 나 pattern 을 좁혀 나머지를 본다. 덜 보인 파일: " + less(rest);
      AiCuts.note("검색 " + HITS + "건 · " + most + "자", "「" + pattern + "」 " + (path.isBlank() ? "" : path + " ") + total + "건 가운데 " + shown + "건만 보냄. 덜 보낸 파일: " + String.join(", ", rest));
    }
    if (cut > 0) AiCuts.note("검색 한 줄 " + HIT_WIDE + "자", "「" + pattern + "」 긴 줄 " + cut + "개를 줄이고 AI 에게 줄인 길이를 알림");
    label = "검색 「" + pattern + "」";
    return how + head + unread + "\n" + b;
  }

  /** 줄마다 시작하는 자리. */
  private static int[] starts(String[] lines) {
    int[] out = new int[lines.length];
    for (int k = 1; k < lines.length; k++) out[k] = out[k - 1] + lines[k - 1].length() + 1;
    return out;
  }

  /** 자리 at 이 있는 줄의 번호(1부터). */
  private static int line(int[] starts, int at) {
    int k = Arrays.binarySearch(starts, at);
    return k >= 0 ? k + 1 : -k - 1;
  }

  /** 덜 보인 파일들: 앞의 것은 이름으로, 나머지는 폴더마다 몇 개인지. */
  static String less(List<String> rest) {
    if (rest.size() <= NAMED) return String.join(", ", rest);
    return String.join(", ", rest.subList(0, NAMED)) + ". 그 밖에 폴더마다: " + folders(rest.subList(NAMED, rest.size()));
  }

  /** 폴더마다 몇 개인지. */
  private static String folders(List<String> rest) {
    Map<String, Integer> folders = new TreeMap<>();
    for (String f : rest) folders.merge(f.contains("/") ? f.substring(0, f.lastIndexOf('/') + 1) : "./", 1, Integer::sum);
    List<String> out = new ArrayList<>();
    int more = 0;
    for (Map.Entry<String, Integer> e : folders.entrySet()) {
      if (out.size() < NAMED) out.add(e.getKey() + " " + e.getValue() + "개");
      else more += e.getValue();
    }
    return String.join(", ", out) + (more > 0 ? ", 다른 폴더에 " + more + "개" : "");
  }

  /** 파일 하나에서 맞은 줄들(0부터). late: 시간을 넘김, failed: 읽지 못함. */
  private record Hits(String file, List<Integer> lines, boolean late, boolean failed) {}

  private Hits hits(Pattern p, String f, long until) {
    if (stopped.getAsBoolean()) return new Hits(f, List.of(), false, false);
    if (System.nanoTime() > until) return new Hits(f, List.of(), true, false);
    try {
      return new Hits(f, lines(p, text(f), until), false, false);
    }
    catch (IOException e) {
      return new Hits(f, List.of(), false, true);
    }
    catch (Late | StackOverflowError e) {
      return new Hits(f, List.of(), true, false);
    }
  }

  /** 맞은 줄들(0부터). */
  private static List<Integer> lines(Pattern p, String text, long until) {
    List<Integer> out = new ArrayList<>();
    Matcher m = p.matcher(new Timed(text, until));
    int line = 0;
    int from = 0;
    while (m.find()) {
      for (int k = text.indexOf('\n', from); k >= 0 && k < m.start(); k = text.indexOf('\n', k + 1)) {
        line++;
        from = k + 1;
      }
      if (out.isEmpty() || out.getLast() != line) out.add(line);
    }
    return out;
  }

  /** 줄 안에서 맞은 자리. 여러 줄에 걸쳐 맞은 것이면 0. */
  private static int at(Pattern p, String line, long until) {
    if (line.length() <= HIT_WIDE) return 0;
    try {
      Matcher m = p.matcher(new Timed(line, until));
      return m.find() ? m.start() : 0;
    }
    catch (Late | StackOverflowError e) {
      return 0;
    }
  }

  /** 긴 줄은 at 둘레만. 줄인 길이를 적는다. */
  private static String wide(String line, int at, int most) {
    if (line.length() <= most) return line;
    int from = Math.max(0, Math.min(at - most / 3, line.length() - most));
    int to = from + most;
    return (from > 0 ? "…(앞 " + from + "자 줄임)" : "") + line.substring(from, to) + (to < line.length() ? "…(뒤 " + (line.length() - to) + "자 줄임)" : "");
  }

  String glob(String pattern) {
    boolean bare = !pattern.contains("/") && !pattern.contains("*") && !pattern.contains("?");
    String low = pattern.strip().toLowerCase(Locale.ROOT);
    List<String> found = new ArrayList<>();
    for (String f : files.keySet()) if (bare ? name(f).toLowerCase(Locale.ROOT).contains(low) : match(f, pattern)) found.add(f);
    if (found.isEmpty()) return "찾은 파일이 없다.";
    label = "파일 「" + pattern + "」";
    if (found.size() > HITS) AiCuts.left("파일 이름 " + HITS + "개", found.subList(HITS, found.size()));
    return found.size() + "개" + (found.size() > HITS ? " 가운데 처음 " + HITS + "개만 보인다. pattern 을 좁힌다. 덜 보인 것은 폴더마다: " + folders(found.subList(HITS, found.size())) : "") + "\n" + String.join("\n", found.subList(0, Math.min(HITS, found.size())));
  }

  String read(String path, int start, int lines) {
    String f = relative(path);
    if (!files.containsKey(f)) {
      List<String> alike = alike(f);
      if (alike.size() != 1) return "그런 파일이 없다: " + path + (alike.isEmpty() ? ". glob 으로 이름을 찾는다." : ". 비슷한 것" + (alike.size() > ALIKE ? "(" + alike.size() + "개 가운데 " + ALIKE + "개)" : "") + ":\n" + String.join("\n", alike.subList(0, Math.min(ALIKE, alike.size()))));
      f = alike.get(0);
    }
    String[] all;
    try {
      all = text(f).split("\n", -1);
    }
    catch (IOException e) {
      AiCuts.note("실패", "읽지 못한 파일: " + f + " " + AiChat.why(e));
      return "읽지 못했다: " + f;
    }
    int from = Math.max(1, start);
    if (from > all.length) return f + " 는 " + all.length + "줄이다.";
    int to = (int)Math.min(all.length, from + (long)Math.max(1, lines) - 1);
    StringBuilder b = new StringBuilder();
    int last = from - 1;
    int cut = 0;
    while (last < to && (last < from || b.length() < most)) {
      if (all[last].length() > READ_WIDE) cut++;
      b.append(last + 1).append('\t').append(wide(all[last], 0, READ_WIDE)).append('\n');
      last++;
    }
    if (last < to) AiCuts.note("읽기 " + most + "자", f + " " + from + "~" + to + " 가운데 " + last + "줄까지만 보내고 이어 읽을 줄을 알림");
    if (cut > 0) AiCuts.note("읽기 한 줄 " + READ_WIDE + "자", f + " 긴 줄 " + cut + "개를 줄이고 AI 에게 줄인 길이를 알림");
    read.put(files.get(f), String.join("\n", all).hashCode());
    label = f + " (" + from + "~" + last + "줄)";
    return "── " + f + " (전체 " + all.length + "줄 가운데 " + from + "~" + last + ")\n" + b + (last < all.length ? "(뒤에 " + (all.length - last) + "줄이 더 있다. 이어 읽으려면 start=" + (last + 1) + ")\n" : "");
  }

  /** 적은 경로에 파일이 없으면 이름이 같은 파일들(없으면 빈 목록), 있으면 null. */
  public @Nullable List<String> elsewhere(String path) {
    String f = relative(path);
    if (files.containsKey(f)) return null;
    List<String> alike = alike(f);
    for (String one : alike) if (one.endsWith("/" + f)) return null;
    return alike.subList(0, Math.min(ALIKE, alike.size()));
  }

  /** 확장자를 뺀 이름이 stem 인 파일들의 이름. */
  Set<String> named(String stem) {
    Set<String> out = new TreeSet<>();
    for (String one : files.keySet()) {
      String name = name(one);
      if (name.startsWith(stem) && name.lastIndexOf('.') == stem.length() && AiMd.source(name)) out.add(name);
    }
    return out;
  }

  /** 경로 끝이 같은 파일들. 없으면 이름이 같은 파일들. */
  private List<String> alike(String f) {
    List<String> out = new ArrayList<>();
    for (String one : files.keySet()) if (one.endsWith("/" + f)) out.add(one);
    if (out.isEmpty()) for (String one : files.keySet()) if (name(one).equalsIgnoreCase(name(f))) out.add(one);
    return out;
  }

  private static String name(String path) { return path.substring(path.lastIndexOf('/') + 1); }

  /** 전체 경로로 적었으면 루트 기준 경로로. */
  private String relative(String path) {
    String p = path.strip().replace('\\', '/');
    if (p.matches("(?i)[a-z]:/.*|/.*")) for (Map.Entry<String, Path> e : files.entrySet()) if (e.getValue().toString().replace('\\', '/').equalsIgnoreCase(p)) return e.getKey();
    return p.replaceFirst("^(?:\\./|/)+", "");
  }

  private String text(String f) throws IOException {
    Path p = files.get(f);
    String now = open.get(p);
    if (now != null) return now.replace("\r\n", "\n");
    SoftReference<String> kept = texts.get(p);
    String text = kept == null ? null : kept.get();
    if (text != null) return text;
    if (!Files.isRegularFile(p)) throw new IOException("없는 파일: " + p);
    text = AiSource.read(p).replace("\r\n", "\n");
    texts.put(p, new SoftReference<>(text));
    return text;
  }

  private static final Pattern GLOB = Pattern.compile("\\*\\*/|\\*\\*|\\*|\\?|\\{[^{}/]*}|[^*?{]+|\\{");

  /** 경로 f 가 glob 에 맞는가. 폴더만 적었으면 그 안의 모두, 이름만 적었으면 어느 폴더든. */
  static boolean match(String f, String glob) {
    String g = glob.strip().replace('\\', '/').replaceFirst("^(?:\\./|/)+", "");
    if (g.isEmpty() || g.equals(".") || g.equals("**") || g.equals("**/*")) return true;
    if (!g.matches(".*[*?{].*")) return f.equals(g) || f.startsWith(g.replaceFirst("/+$", "") + "/") || f.contains("/" + g.replaceFirst("/+$", "") + "/") || f.endsWith("/" + g);
    StringBuilder rx = new StringBuilder();
    for (Matcher m = GLOB.matcher(g); m.find(); ) {
      String x = m.group();
      if (x.equals("**/")) rx.append("(?:.*/)?");
      else if (x.equals("**")) rx.append(".*");
      else if (x.equals("*")) rx.append("[^/]*");
      else if (x.equals("?")) rx.append("[^/]");
      else if (x.length() > 1 && x.startsWith("{")) rx.append("(?:").append(String.join("|", Arrays.stream(x.substring(1, x.length() - 1).split(",")).map(o -> Pattern.quote(o.strip()).replace("*", "\\E[^/]*\\Q")).toList())).append(')');
      else rx.append(Pattern.quote(x));
    }
    return Pattern.matches(rx.toString(), g.contains("/") ? f : name(f)) || g.contains("/") && !g.startsWith("**") && Pattern.matches("(?:.*/)?" + rx, f);
  }

  private static String string(AiChat.Call c, String... names) {
    for (String n : names) if (c.args().get(n) instanceof String s && !s.isBlank()) return s;
    return "";
  }

  /** 글로 적은 숫자("120")도 받는다. */
  private static int integer(AiChat.Call c, int usual, String... names) {
    for (String name : names) {
      Object v = c.args().get(name);
      if (v instanceof Number n) return n.intValue();
      if (v instanceof String s && s.strip().matches("\\d{1,7}")) return Integer.parseInt(s.strip());
    }
    return usual;
  }

  /** 정규식이 시간을 넘겼다. */
  private static final class Late extends RuntimeException {
    Late() { super(null, null, false, false); }
  }

  /** 정규식이 글자를 읽는 동안 시간을 본다. */
  private static final class Timed implements CharSequence {
    private static final int EACH = 4_095;
    private final String text;
    private final long until;
    private int n;

    Timed(String text, long until) {
      this.text = text;
      this.until = until;
    }

    @Override public int length() { return text.length(); }
    @Override public CharSequence subSequence(int from, int to) { return text.substring(from, to); }
    @Override public String toString() { return text; }

    @Override
    public char charAt(int at) {
      if ((++n & EACH) == 0 && System.nanoTime() > until) throw new Late();
      return text.charAt(at);
    }
  }

  // ── 대화의 자리 ──

  /** 이만큼 차면 비우고, 이만큼까지 비운다. 답을 쓸 자리(토큰)는 늘 남긴다. */
  private static final double FULL = 0.85;
  private static final double LOW = 0.70;
  private static final int ANSWER = 16_000;

  /** 이보다 쓰면(토큰) 비워야 한다. limit 는 모델이 한 번에 읽는 길이. */
  public static double full(int limit) { return Math.max(limit * 0.5, Math.min(limit * FULL, limit - ANSWER)); }

  /** 이보다 쓰면(토큰) 답을 쓸 자리가 없다. */
  public static double brim(int limit) { return Math.max(limit * 0.75, limit - ANSWER); }

  /** 자리가 모자라 보내지 않은 결과 자리의 글. */
  public static final String CROWDED = "(한꺼번에 많이 달라고 해서 자리가 모자라 보내지 않았다. 꼭 필요한 줄만 start 와 lines 로 좁혀 다시 부른다.)";

  /** 글 길이로 어림한 토큰 수. */
  public static double tokens(List<AiChat.Message> msgs) {
    double out = 0;
    for (AiChat.Message m : msgs) {
      out += (m.content().length() + m.thought().length()) / PER_TOKEN;
      for (AiChat.Call c : m.calls()) out += c.json().length() / PER_TOKEN;
    }
    return out;
  }

  /**
   * 다 찼으면 오래된 도구 결과부터, 모자라면 앞 질문들의 생각 글을 비운다. 맨 뒤 keep 개는 두고, 대화 글은 지우지 않는다.
   * used 는 지금 쓴 토큰(어림), 돌려주는 값은 비운 뒤의 토큰.
   */
  public static double forget(List<AiChat.Message> msgs, int keep, double used, int limit) {
    if (limit <= 0 || used <= full(limit)) return used;
    double low = full(limit) * LOW / FULL;
    List<String> gone = new ArrayList<>();
    double now = used;
    for (int k = 0; k < msgs.size() - keep && now > low; k++) {
      AiChat.Message m = msgs.get(k);
      if (!m.role().equals(AiChat.TOOL) || m.content().length() <= GONE.length()) continue;
      now -= (m.content().length() - GONE.length()) / PER_TOKEN;
      gone.add(m.of().name() + " " + m.of().json());
      msgs.set(k, m.content(GONE));
    }
    int last = 0;
    for (int k = 0; k < msgs.size(); k++) if (msgs.get(k).role().equals("user")) last = k;
    int thoughts = 0;
    for (int k = 0; k < last && now > low; k++) {
      AiChat.Message m = msgs.get(k);
      if (m.thought().isEmpty()) continue;
      now -= m.thought().length() / PER_TOKEN;
      thoughts++;
      msgs.set(k, m.thought(""));
    }
    AiCuts.note("자리 비우기", "토큰 " + (int)used + " / " + limit + " 이라 오래된 도구 결과 " + gone.size() + "개와 앞 질문의 생각 글 " + thoughts + "개를 지움(약 " + (int)now + " 로): " + String.join(", ", gone));
    return now;
  }

  /** 같은 호출의 같은 결과 text 가 msgs 에 아직 남아 있는가. 그 사이 소스가 바뀌었으면 결과가 다르다. */
  public static boolean given(List<AiChat.Message> msgs, AiChat.Call c, String text) {
    for (AiChat.Message m : msgs) {
      if (m.of() != null && m.of().name().equals(c.name()) && c.args() != null && c.args().equals(m.of().args()) && m.content().equals(text)) return true;
    }
    return false;
  }
}
