package ei.db.ai;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 파일 이름이 없는 질문에 보낼 소스를 AI 가 고르게 한다: 후보의 짧은 목록을 보내고 번호를 받는다. IntelliJ 클래스를 쓰지 않는다. */
public final class AiPick {
  private AiPick() {}

  /** 후보 파일 하나와, 그 안에서 질문과 맞은 메서드 · 쿼리들. */
  /** rest: 질문 낱말에는 안 맞았지만 그 파일에 있는 나머지 쿼리 · 메서드 이름. */
  public record File(Path path, String relative, String label, List<AiWork.Found> members, double score, List<String> rest) {
    public File(Path path, String relative, String label, List<AiWork.Found> members, double score) { this(path, relative, label, members, score, List.of()); }
  }

  /** 한 가지 일(번호를 매긴 요청의 한 항목, 없으면 질문 전체)과 그 후보들. */
  public record Group(String title, List<File> files) {}

  /** 고른 답. files: 보낼 파일들, screens: 어느 화면인지 물어볼 것들, searches: 더 찾아 달라고 한 낱말들. */
  public record Picked(List<File> files, List<File> screens, List<String> searches) {}

  /** 후보 수: 모두 합쳐, 항목 하나에 적어도. */
  private static final int ALL = 120;
  private static final int ONE = 40;
  private static final int LEAST = 20;
  /** 목록에 적는 한 파일의 메서드 수와 설명 길이(글자). */
  private static final int MEMBERS = 4;
  private static final int LABEL = 80;
  /** 고르게 하는 파일 수(항목마다). */
  private static final int PICKS = 6;
  /** 한 건만 물었을 때. 같은 증상을 내는 쿼리가 여러 매퍼에 있을 수 있다. */
  private static final int PICKS_ONE = 9;
  /** 「관련된 소스 전체 검토해줘」 처럼 다 보라고 했을 때. */
  private static final int PICKS_ALL = 16;
  private static final Pattern WHOLE = Pattern.compile("(?:관련|연관|해당|이어지)\\S*\\s*(?:된|되는|있는)?\\s*(?:소스|파일|코드|곳|것|거|부분|쿼리|화면)|(?:소스|파일|코드|화면|쿼리)\\s*(?:를|을)?\\s*(?:전체|전부|모두|다(?![가-힣]))|(?:전체|전부|모든)\\s*(?:소스|파일|코드|곳)|전체적으로|전반적으로|빠짐\\s*없이");

  /** 관련된 것을 다 보라고 한 말인가. */
  public static boolean wide(String question) { return WHOLE.matcher(question).find(); }
  /** AI 가 고르지 못했을 때 보내는 것: 맨 앞 점수의 이 비율까지, 이 수까지. */
  private static final double CLOSE = 0.75;
  private static final int FALLBACK = 4;
  private static final int WORDS = 4;

  /** 항목이 items 개일 때 항목마다 찾을 후보 파일 수. */
  public static int each(int items) { return items <= 1 ? ONE : Math.max(LEAST, ALL / items); }

  /** 찾은 것들을 파일마다 묶어 limit 개까지. except 는 뺀다. */
  public static List<File> files(AiSource source, List<AiWork.Found> found, Set<Path> except, int limit) {
    Map<Path, List<AiWork.Found>> by = new LinkedHashMap<>();
    for (AiWork.Found f : found) if (!except.contains(f.path())) by.computeIfAbsent(f.path(), k -> new ArrayList<>()).add(f);
    if (by.size() > limit) {
      List<String> past = new ArrayList<>();
      for (Path p : List.copyOf(by.keySet()).subList(limit, by.size())) past.add(source.relative(p));
      AiCuts.note("후보 " + limit + "개", "찾은 파일 " + by.size() + "개 가운데 뒤의 " + past.size() + "개는 후보에 넣지 않음: " + String.join(", ", past));
    }
    List<File> out = new ArrayList<>();
    for (Map.Entry<Path, List<AiWork.Found>> e : by.entrySet()) {
      if (out.size() >= limit) break;
      List<AiWork.Found> members = new ArrayList<>();
      String label = "";
      Set<String> seen = new LinkedHashSet<>();
      double top = e.getValue().get(0).score();
      for (AiWork.Found f : e.getValue()) {
        if (f.member().isEmpty()) label = f.label();
        else if (f.score() >= top * CLOSE && members.size() < MEMBERS && seen.add(f.member())) members.add(f);
      }
      out.add(new File(e.getKey(), source.relative(e.getKey()), label, members, top, rest(e.getKey(), seen)));
    }
    return out;
  }

  /**
   * 고를 때 아는 것. before: 이어서 묻는 말이면 앞 요청(처음이면 빈 글), scope: 이 폴더들 안에서만 찾는다(없으면 모두), has: 앞에서 이미 보낸 파일들,
   * open: 지금 열어 둔 파일(없으면 빈 글), pics: 붙인 사진들.
   */
  public record Request(String question, String before, List<Path> scope, Set<Path> has, String open, List<String> pics) {}

  /** AI 에게 한 번 묻는다. 멈췄으면 null. */
  public interface Asker { String ask(String text, List<String> pics) throws IOException, InterruptedException; }

  /** 고른 결과. files: 보낼 파일들, screens: 어느 화면인지 사용자에게 물을 것들, open: 열어 둔 파일도 골랐는가, photo: 사진에서 읽은 글, found: 찾은 것 모두(맞는 차례). */
  public record Result(List<File> files, List<File> screens, boolean open, String photo, List<AiWork.Found> found) {
    public static final Result NONE = new Result(List.of(), List.of(), false, "", List.of());
  }

  /** 한 번에 찾는 것(메서드 · 쿼리) 수. */
  private static final int FOUND = 400;

  public static Result run(AiSource source, Request q, Asker ai) throws IOException, InterruptedException { return run(source, q, Map.of(), ai); }

  /** 후보를 찾아 AI 가 고르게 한다. described: 접속한 DB 의 테이블 · 칼럼 이름 → 설명. 후보가 없으면 files 가 비었다. 멈췄으면 null. */
  public static Result run(AiSource source, Request q, Map<String, String> described, Asker ai) throws IOException, InterruptedException {
    String photo = "";
    if (!q.pics().isEmpty()) {
      photo = ai.ask(READ, q.pics());
      if (photo == null) return null;
      photo = THINK.matcher(photo).replaceAll("").strip();
    }
    String own = AiItems.own(q.question());
    List<AiItems.Item> items = new ArrayList<>(AiItems.of(own));
    // 파일 이름을 적은 항목은 그 파일을 바로 보낸다.
    items.removeIf(i -> named(source, i.text()));
    List<String> asked = new ArrayList<>();
    if (items.isEmpty()) asked.add(own);
    else for (AiItems.Item i : items) asked.add(i.text());
    // 소스에 없는 업무 말은 이 프로젝트에서 무엇이라고 부르는지 먼저 묻는다.
    Map<String, List<String>> names = Map.of();
    Map<String, String> noted = new LinkedHashMap<>(described);
    AiWords.noted(source).forEach(noted::putIfAbsent);
    List<String> strange = AiWork.strange(source, title(photo) + "\n" + own, noted);
    if (!strange.isEmpty()) {
      String said = ai.ask(AiWords.ask(source, own, strange), List.of());
      if (said == null) return null;
      names = AiWords.parse(said, strange);
    }
    AiFollow follow = new AiFollow(source);
    List<List<AiWork.Found>> found = new ArrayList<>();
    for (String text : asked) found.add(found(source, text, title(photo), q.scope(), names, noted, follow));
    Picked picked = new Picked(List.of(), List.of(), List.of());
    boolean open = false;
    List<Group> groups = List.of();
    for (boolean more = true; ; more = false) {
      groups = new ArrayList<>();
      for (int k = 0; k < asked.size(); k++) {
        List<File> files = files(source, found.get(k), q.has(), each(asked.size()));
        if (!files.isEmpty()) groups.add(new Group(items.isEmpty() ? "" : items.get(k).no() + "번 " + items.get(k).title(), files));
      }
      if (groups.isEmpty()) break;
      String said = ai.ask(ask(source, q, groups, photo, more), List.of());
      if (said == null) return null;
      picked = parse(said, groups);
      open = open(said);
      if (!more || !picked.files().isEmpty() || !picked.screens().isEmpty() || open || picked.searches().isEmpty()) break;
      List<AiWork.Found> again = found(source, String.join(" ", picked.searches()), "", q.scope(), names, noted, follow);
      if (again.isEmpty()) break;
      found.replaceAll(f -> merged(again, f));
    }
    List<AiWork.Found> all = List.of();
    for (List<AiWork.Found> f : found) all = all.isEmpty() ? f : merged(all, f);
    List<File> files = picked.files();
    List<File> screens = picked.screens();
    // 여러 일을 한 번에 물었으면 되묻지 않고 모두 보낸다.
    if (groups.size() > 1 && files.isEmpty()) {
      files = screens;
      screens = List.of();
    }
    // 이어서 묻는 말은 앞에서 보낸 것으로 충분할 수 있다.
    if (files.isEmpty() && screens.isEmpty() && !open && q.before().isBlank()) files = best(groups);
    return new Result(files, screens, open, photo, all);
  }

  private static List<AiWork.Found> found(AiSource source, String text, String title, List<Path> scope, Map<String, List<String>> names, Map<String, String> noted, AiFollow follow) {
    List<AiWork.Found> own = AiWork.find(source, text, scope, names, noted, follow, FOUND);
    return title.isBlank() ? own : merged(AiWork.find(source, title + "\n" + text, scope, names, noted, follow, FOUND), own);
  }

  /** 보낼 파일을 이름으로 말했는가. ORA-01427 처럼 이름 모양이지만 그런 파일이 없으면 아니다. */
  public static boolean named(AiSource source, String text) {
    AiSource.Asked a = source.asked(text, null);
    return a.certain() && !a.files().isEmpty();
  }

  private static final Pattern HERE = Pattern.compile("(?<![가-힣])(?:이|현재|지금|열린|열어\\s*둔|보고\\s*있는)\\s*(?:파일|화면|소스|클래스|쿼리|코드|컴포넌트|서비스|매퍼|메서드|메소드|함수|페이지|테이블|부분)|(?<![가-힣])여기|선택한|고른 (?:부분|곳)|드래그한");

  /** 보고 있는 파일을 두고 하는 말인가. */
  public static boolean here(String question) { return HERE.matcher(question).find(); }

  /** 후보를 보내고 고르게 하는 글. photo: 사진에서 읽은 글, more: 더 찾아 달라고 할 수 있는가. */
  public static String ask(AiSource source, Request q, List<Group> groups, String photo, boolean more) {
    String open = q.open();
    StringBuilder b = new StringBuilder("아래 [요청] 을 하려면 어느 파일을 읽어야 하는지 고른다. 답을 쓰지 말고 파일만 고른다. 고른 파일은 통째로 보내 준다.\n");
    if (!q.before().isBlank()) b.append("\n[앞 요청]\n").append(q.before().strip()).append('\n');
    b.append("\n[요청]\n").append(q.question().strip()).append('\n');
    if (!q.has().isEmpty()) {
      b.append("\n[이미 보낸 파일]\n");
      for (Path p : q.has()) b.append("- ").append(source.relative(p)).append('\n');
    }
    if (!photo.isBlank()) b.append("\n[사진에서 읽은 글]\n").append(photo.strip()).append('\n');
    if (!open.isBlank()) b.append("\n[지금 열어 둔 파일]\n0. ").append(open).append('\n');
    int no = 0;
    for (Group g : groups) {
      b.append(groups.size() == 1 ? "\n[후보]\n" : "\n[후보: " + g.title() + "]\n");
      for (File f : g.files()) {
        line(b.append(++no).append(". "), f);
      }
    }
    b.append("\n[고르는 법]\n- 요청이 말한 화면과, 그 화면에서 그 일을 하는 서비스 · 쿼리를 고른다. 이름이 비슷해도 다른 업무 · 다른 화면이면 고르지 않는다.\n")
      .append("- 증상만 적은 요청이다. 그 증상이 날 수 있는 곳을 고른다. 저장 · 삭제가 잘못되면 그 일을 하는 서비스와 쿼리, 조회가 잘못되면 조회 쿼리와 검색 조건, 화면 표시가 잘못되면 화면이다.\n")
      .append("- 새 화면 · 기능을 만드는 요청이면 본뜰 만한 가장 비슷한 화면과 그 서비스 · 쿼리를 고른다.\n")
      .append("- 같은 일을 하는 화면이 둘(등록 · 상세)이면 둘 다 고른다.\n")
      .append(wide(q.question()) ? "- 관련된 것을 다 봐 달라는 요청이다. 그 일을 하는 화면 · API · 서비스 · 쿼리, 그 값을 바꾸거나 읽는 다른 곳까지 " + (groups.size() == 1 ? "" : "항목마다 ") + "많아야 " + PICKS_ALL + "개를 고른다.\n"
              : groups.size() == 1 ? "- 같은 증상을 낼 수 있는 쿼리 · 화면이 여럿이면 모두 고른다. 많아야 " + PICKS_ONE + "개.\n" : "- 항목마다 많아야 " + PICKS + "개. 모든 항목에서 고른다.\n")
      .append("\n[답하는 꼴] 아래 줄만 쓴다.\n고름: 3, 7\n")
      .append("화면 여럿: 3, 9 (요청만으로는 서로 다른 업무 가운데 어느 화면인지 정할 수 없을 때만. 이때는 고름을 쓰지 않는다)\n");
    if (!q.before().isBlank()) b.append("고름: 없음 (이미 보낸 파일로 충분할 때)\n");
    if (more) b.append("검색: 낱말, 낱말 (맞는 후보가 없을 때만. 소스에 있을 만한 다른 업무 말이나 영문 이름)\n");
    return b.toString();
  }

  /** 후보 한 줄에 적는 나머지 이름의 길이(글자). */
  private static final int REST = 1_500;

  /** 파일에 있는 쿼리 · 메서드 이름 가운데 shown 에 없는 것. 설명은 MEMBERS 개만 적어도 이름은 모두 알려, 낱말이 안 맞은 쿼리도 고를 수 있게 한다. */
  private static List<String> rest(Path file, Set<String> shown) {
    List<String> out = new ArrayList<>();
    try {
      for (AiMethods.Method m : AiMethods.all(AiSource.read(file))) if (!m.name().isBlank() && !shown.contains(m.name()) && !out.contains(m.name())) out.add(m.name());
    }
    catch (IOException | RuntimeException e) {
      // 색인한 뒤 지워졌거나 읽을 수 없는 파일은 이름 없이 둔다.
      AiCuts.note("후보 이름", file.getFileName() + " 을 읽지 못해 나머지 쿼리 · 메서드 이름을 적지 못함");
    }
    return out;
  }

  /** 후보 하나를 적는다: 종류 · 경로 · 설명, 그 아래 맞은 메서드 · 쿼리, 그 밖의 이름들. */
  static void line(StringBuilder b, File f) {
    b.append('(').append(kind(f.relative())).append(") ").append(f.relative());
    if (!f.label().isBlank()) b.append(" : ").append(cut(f.label()));
    b.append('\n');
    for (AiWork.Found m : f.members()) b.append("    - ").append(m.member()).append(m.label().isBlank() ? "" : " : " + cut(m.label())).append('\n');
    if (f.rest().isEmpty()) return;
    StringBuilder names = new StringBuilder();
    int shown = 0;
    for (String n : f.rest()) {
      if (names.length() + n.length() > REST) break;
      names.append(shown++ == 0 ? "" : ", ").append(n);
    }
    int more = f.rest().size() - shown;
    if (more > 0) AiCuts.note("후보 이름 " + REST + "자", f.relative() + " 의 이름 " + more + "개를 적지 못함: " + String.join(", ", f.rest().subList(shown, f.rest().size())));
    b.append("    - 그 밖의 쿼리 · 메서드: ").append(names).append(more > 0 ? " … " + more + "개 더" : "").append('\n');
  }

  private static String cut(String s) {
    String one = s.replaceAll("\\s+", " ").strip();
    return one.length() > LABEL ? one.substring(0, LABEL) + "…" : one;
  }

  private static String kind(String path) {
    String p = path.toLowerCase(Locale.ROOT);
    if (p.endsWith(".xml")) return "쿼리";
    if (p.matches(".*\\.(?:vue|jsx|tsx|jsp|html?)")) return "화면";
    if (p.matches(".*\\.(?:js|ts|mjs|cjs)")) return "화면 스크립트";
    return p.endsWith("controller.java") ? "API" : p.endsWith(".java") ? "자바" : "파일";
  }

  private static final Pattern THINK = Pattern.compile("(?s)<think>.*?(?:</think>|$)");
  private static final Pattern CHOSEN = Pattern.compile("(?m)^[\\s>*`#-]*(?:고름|고른 것|고른 번호|선택)[*`]*\\s*[:：](.*)$");
  private static final Pattern SCREENS = Pattern.compile("(?m)^[\\s>*`#-]*화면 여럿[*`]*\\s*[:：](.*)$");
  private static final Pattern SEARCH = Pattern.compile("(?m)^[\\s>*`#-]*검색[*`]*\\s*[:：](.*)$");
  private static final Pattern NUMBERS = Pattern.compile("(?m)^[\\s\\[(]*\\d{1,3}(?:\\s*[,、·]\\s*\\d{1,3})*[\\s\\]).]*$");
  private static final Pattern NUMBER = Pattern.compile("(?<![\\w.])\\d{1,3}(?![\\w.]*\\w)");

  /** 답이 고른 것. 0 은 열어 둔 파일이라 넣지 않는다. */
  public static Picked parse(String answer, List<Group> groups) {
    String said = THINK.matcher(answer.replace("\r", "")).replaceAll("");
    List<File> all = new ArrayList<>();
    for (Group g : groups) all.addAll(g.files());
    List<File> files = numbers(CHOSEN, said, all);
    // 「고름:」 없이 번호만 적은 답.
    if (files.isEmpty() && !CHOSEN.matcher(said).find()) files = numbers(NUMBERS, said, all);
    List<File> screens = files.isEmpty() ? numbers(SCREENS, said, all) : List.of();
    List<String> chosen = new ArrayList<>();
    for (File f : files) chosen.add(f.relative());
    AiCuts.note("후보 고르기", "후보 " + all.size() + "개 가운데 AI 가 고른 것 " + files.size() + "개: " + String.join(", ", chosen));
    List<String> words = new ArrayList<>();
    Matcher m = SEARCH.matcher(said);
    while (m.find()) {
      for (String w : m.group(1).replaceAll("[`*「」\"']|\\([^)]*\\)", "").split("[,、]")) if (w.strip().length() > 1 && !w.strip().equals("없음") && words.size() < WORDS) words.add(w.strip());
    }
    return new Picked(files, screens.size() > 1 ? screens : List.of(), words);
  }

  /** 열어 둔 파일(0)을 골랐는가. */
  public static boolean open(String answer) {
    Matcher m = CHOSEN.matcher(THINK.matcher(answer.replace("\r", "")).replaceAll(""));
    while (m.find()) if (Pattern.compile("(?<![\\w.])0(?![\\w.])").matcher(m.group(1)).find()) return true;
    return false;
  }

  private static List<File> numbers(Pattern line, String said, List<File> all) {
    Map<Path, File> out = new LinkedHashMap<>();
    Matcher m = line.matcher(said);
    while (m.find()) {
      Matcher n = NUMBER.matcher(m.groupCount() > 0 ? m.group(1).replaceAll("\\([^)]*\\)", " ") : m.group());
      while (n.find()) {
        int no = Integer.parseInt(n.group());
        if (no >= 1 && no <= all.size()) out.putIfAbsent(all.get(no - 1).path(), all.get(no - 1));
      }
    }
    return List.copyOf(out.values());
  }

  /** AI 가 고르지 못했을 때 보낼 것: 항목마다 맨 앞과 점수가 비슷한 것들. */
  public static List<File> best(List<Group> groups) {
    Map<Path, File> out = new LinkedHashMap<>();
    for (Group g : groups) {
      if (g.files().isEmpty()) continue;
      int n = 0;
      double top = g.files().get(0).score();
      for (File f : g.files()) if (n < FALLBACK && f.score() >= top * CLOSE && n++ >= 0) out.putIfAbsent(f.path(), f);
    }
    List<String> names = new ArrayList<>();
    for (File f : out.values()) names.add(f.relative());
    AiCuts.note("고르지 못함 → 앞 " + FALLBACK + "개", "AI 가 번호를 고르지 못해 점수 앞쪽을 보냄: " + String.join(", ", names));
    return List.copyOf(out.values());
  }

  /** 두 목록을 앞선 차례가 좋은 것부터 하나로. 사진 · 다시 찾은 낱말로 찾은 것을 섞는다. */
  public static List<AiWork.Found> merged(List<AiWork.Found> a, List<AiWork.Found> b) {
    Map<String, AiWork.Found> all = new LinkedHashMap<>();
    Map<String, Double> score = new LinkedHashMap<>();
    for (List<AiWork.Found> one : List.of(a, b)) {
      for (int k = 0; k < one.size(); k++) {
        String key = one.get(k).path() + "#" + one.get(k).member() + "#" + one.get(k).line();
        all.putIfAbsent(key, one.get(k));
        score.merge(key, 1.0 / (RANK + k), Double::sum);
      }
    }
    List<AiWork.Found> out = new ArrayList<>();
    all.forEach((key, f) -> out.add(new AiWork.Found(f.path(), f.member(), f.line(), f.label(), score.get(key))));
    out.sort(Comparator.comparingDouble(AiWork.Found::score).reversed());
    return out;
  }

  /** 차례의 차이를 누그러뜨리는 값. */
  private static final int RANK = 10;

  /** 사진의 글자를 읽게 하는 글. */
  public static final String READ = """
      사진은 업무 시스템의 화면이나 에러다. 화면을 만든 소스를 찾는 데 쓸 글자만 보이는 그대로 옮겨 적는다. 안 보이는 것은 그 줄을 쓰지 않는다. 짐작하지 않는다.
      화면 제목: (맨 위 제목 · 탭 · 메뉴 경로)
      칼럼: (표의 머리글, 쉼표로)
      항목: (검색 조건 · 입력 필드 이름, 쉼표로)
      버튼: (쉼표로)
      에러: (에러 메시지 · 에러 번호)
      표시한 곳: (빨간 네모 · 화살표가 가리키는 칸과 값)
      """;

  private static final Pattern TITLE = Pattern.compile("(?m)^[\\s*-]*(?:화면 제목|표시한 곳|에러)[*]*\\s*[:：]\\s*(.+)$");

  /** 사진에서 읽은 글 가운데 화면을 찾는 데 쓸 것: 제목 · 표시한 곳 · 에러. */
  public static String title(String photo) {
    StringBuilder b = new StringBuilder();
    Matcher m = TITLE.matcher(photo);
    while (m.find()) if (!m.group(1).strip().startsWith("(")) b.append(m.group(1).strip()).append(' ');
    return b.toString().strip();
  }

  /** 어느 화면인지 사용자에게 묻는 글. */
  public static String which(List<File> screens) {
    StringBuilder b = new StringBuilder("어느 화면 이야기인가요? 번호나 화면 이름으로 답해 주세요.\n\n");
    int no = 0;
    for (File f : screens) b.append(++no).append(". ").append(plain(f.label().isBlank() ? f.members().isEmpty() ? "" : f.members().get(0).label() : f.label())).append(" `").append(f.relative()).append("`\n");
    return b.toString();
  }

  /** 사용자에게 보일 설명: 주석 기호와 주석으로 막아 둔 태그(끝이 잘린 것도)는 뺀다. */
  static String plain(String label) { return cut(label.replaceAll("<!--|-->|/\\*+|\\*+/|^\\s*//+|<[^>]*(?:>|$)", " ")); }

  private static final Pattern REPLY = Pattern.compile("^\\s*(\\d{1,2})\\s*(?:번|번째)?\\s*(?:이요|이에요|요|입니다|화면|이야|야)?[\\s.]*$");

  /** which 에 답한 말이 가리키는 화면들. 답이 아니면 빈 목록. */
  public static List<File> answered(String reply, List<File> screens) {
    Matcher m = REPLY.matcher(reply);
    if (m.matches()) {
      int no = Integer.parseInt(m.group(1));
      return no >= 1 && no <= screens.size() ? List.of(screens.get(no - 1)) : List.of();
    }
    if (reply.strip().matches("(?:둘 ?다|모두|전부|다)(?:요|\\s*고쳐\\s*줘|\\s*해\\s*줘)?[.\\s]*")) return screens;
    String said = reply.replaceAll("\\s+", "").replaceAll("(?:이요|이에요|입니다|요|화면|이야)[.]*$", "").toLowerCase(Locale.ROOT);
    List<File> out = new ArrayList<>();
    if (said.length() > 1) for (File f : screens) if ((f.label() + f.relative()).replaceAll("\\s+", "").toLowerCase(Locale.ROOT).contains(said)) out.add(f);
    return out.size() == screens.size() ? List.of() : out;
  }
}
