package ei.db.front;

import ei.db.front.FixSpot.Kind;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 「AI 로 고치기」 로 고칠 파일 하나와, 그 파일을 묻는 글. IntelliJ 클래스를 쓰지 않는다.
 *
 * @param path   화면에 보이는 경로
 * @param text   지금 글
 * @param points 이 파일 안에서 체크한 곳들
 */
public record FixFile(String path, String text, List<Point> points) {
  /** 체크한 곳 하나. why 는 AI 가 고를 때 적은 것(없으면 빈 글), missing 은 Moa 가 견줘 없다고 본 필드들, conditions 는 조회 쿼리에 없는 검색 조건들. */
  public record Point(FixSpot spot, String why, List<String> missing, List<String> conditions) {}

  /** 고치는 차례. 앞에서 정한 필드 이름을 뒤가 따른다. */
  private static final List<Kind> ORDER = List.of(Kind.DTO, Kind.SELECT, Kind.INSERT, Kind.UPDATE, Kind.DELETE, Kind.MAPPER, Kind.REPOSITORY,
                                                  Kind.METHOD, Kind.REMOTE, Kind.SERVICE, Kind.CONTROLLER, Kind.SCRIPT, Kind.SCREEN);
  /** 이보다 긴 파일은 앞부분과 체크한 곳만 보낸다. 노트북에서 읽는 시간이 이 길이에 비례한다. */
  static final int WHOLE = 12_000;
  /** 긴 파일에서 같이 보내는 앞부분(import · 필드 · resultMap). */
  static final int HEAD = 2_500;
  private static final String CUT = "\n…(줄임. 이 자리는 고치지 않는다)…\n";

  private static final String SYSTEM = """
      너는 웹 프로젝트의 소스를 잘 아는 개발자다. [요청] 에 맞게 이미 돌고 있는 소스를 고친다. 한 번에 [이번 파일] 하나만 고친다.
      규칙:
      - [고칠 곳] 과 요청에 꼭 필요한 줄만 고친다. 요청과 상관없는 코드 · 주석 · 정리는 손대지 않는다.
      - 지금 글의 구조 · 어노테이션 · 들여쓰기 · 주석 모양을 그대로 따른다.
      - 「없는 필드」 는 이 파일에 아직 없는 것이다. 옆의 비슷한 필드와 같은 모양으로 넣는다.
      - 필드 · 메서드 이름은 요청과 [앞에서 고친 것] 에 있는 것을 그대로 쓴다.
      - [테이블] 은 DB 에서 읽은 실제 테이블이다. 있으면 SQL 의 테이블 · 칼럼은 거기 있는 이름을 쓴다. 요청에서 새로 만든다고 한 칼럼만 예외다.
      - SELECT 에 넣는 칼럼 이름이 자바 필드와 다르면 필드에 맞는 별칭을 붙인다(필드가 managerEmail 이면 A.MGR_EMAIL AS MANAGER_EMAIL). resultMap 을 쓰면 resultMap 에 넣는다.
      - 새로 쓰는 클래스의 import 도 빠뜨리지 않는다.
      - [실제 메서드] 에 적힌 클래스에서는 거기 있는 메서드와 [앞에서 고친 것] 에서 더한 것만 부른다. [사용 예] 가 있으면 목록을 넘기는 방식까지 그대로 따른다.
      """ + AiEdits.FORMAT;

  int order() {
    int first = ORDER.size();
    for (Point p : points) first = Math.min(first, ORDER.indexOf(p.spot().kind()));
    return first;
  }

  /** DTO → 쿼리 → 매퍼 → 서비스 → 컨트롤러 → 화면 차례로. */
  public static List<FixFile> sorted(List<FixFile> files) {
    List<FixFile> out = new ArrayList<>(files);
    out.sort(Comparator.comparingInt(FixFile::order));
    return out;
  }

  /** 이 파일에 있어야 하는데 now 에도 없는 필드들. 고친 뒤에 견준다. */
  public List<String> stillMissing(String now) {
    List<String> out = new ArrayList<>();
    for (Point p : points) {
      Set<String> names = FixRank.javaNames(statement(p.spot(), now));
      for (String f : p.missing()) if (!names.contains(FixRank.key(f)) && !out.contains(f)) out.add(f);
      Set<String> binds = p.conditions().isEmpty() ? Set.of() : FixRank.conditions(whole(p.spot(), now));
      for (String f : p.conditions()) if (!binds.contains(FixRank.key(f)) && !out.contains(f)) out.add(f);
    }
    return out;
  }

  private static final Pattern STATEMENT = Pattern.compile("(?s)<(select|insert|update|delete)\\b[^>]*?\\bid\\s*=\\s*[\"']([^\"']+)[\"'].*?</\\1>");

  /** 받는 이름: 태그(test)와 #{}. SELECT 가 돌려주는 이름이 아니다. */
  private static final Pattern GIVEN = Pattern.compile("</?[A-Za-z][^>]*>|[#$]\\{[^}]*}");
  /** resultMap 을 가리키는 자리: 문장 · 안에 든 association 의 resultMap 과 이어받는 extends. */
  private static final Pattern MAP_REF = Pattern.compile("\\b(?:resultMap|extends)\\s*=\\s*[\"'](?:([^\"']*)\\.)?([^\"'.]+)[\"']");
  private static final Pattern NAMESPACE = Pattern.compile("<mapper\\b[^>]*?\\bnamespace\\s*=\\s*[\"']([^\"']+)");
  /** 이런 resultMap 은 적지 않은 칼럼을 MyBatis 가 저절로 채우지 않는다. */
  private static final Pattern NO_AUTO = Pattern.compile("<(?:association|collection)\\b(?![^>]*\\bselect\\s*=)|autoMapping\\s*=\\s*[\"']false");

  private static final Pattern AUTO = Pattern.compile("autoMapping\\s*=\\s*[\"']true");

  /** 문장이 쓰는 resultMap 들(이어받거나 안에 든 것까지). 다른 파일에 있는 것이 있으면 null. */
  private static List<String> resultMaps(String statement, String now) {
    List<String> out = new ArrayList<>();
    Matcher ns = NAMESPACE.matcher(now);
    String own = ns.find() ? ns.group(1) : "";
    Set<String> seen = new HashSet<>();
    List<String> todo = new ArrayList<>(List.of(statement));
    while (!todo.isEmpty()) {
      Matcher m = MAP_REF.matcher(todo.remove(0));
      while (m.find()) {
        if (m.group(1) != null && !m.group(1).equals(own)) return null;
        if (!seen.add(m.group(2))) continue;
        Matcher map = Pattern.compile("(?s)<resultMap\\b[^>]*?\\bid\\s*=\\s*[\"']" + Pattern.quote(m.group(2)) + "[\"'][^>]*?(?:/>|>.*?</resultMap>)").matcher(now);
        if (!map.find()) return null;
        out.add(map.group());
        todo.add(map.group());
      }
    }
    return out;
  }

  /** 쿼리면 그 문장만(다른 쿼리에 있는 이름에 속지 않게). SELECT 는 돌려주는 이름만 보고(검색 조건의 #{} 는 빼고), 안에 다른 DTO 가 든 resultMap 을 쓰면 resultMap 에서만 본다. */
  private static String statement(FixSpot spot, String now) {
    if (!List.of(Kind.SELECT, Kind.INSERT, Kind.UPDATE).contains(spot.kind())) return now;
    Matcher m = STATEMENT.matcher(now);
    while (m.find()) if (spot.name().endsWith(" " + m.group(2))) {
      String all = withFragments(m.group(), now);
      if (spot.kind() != Kind.SELECT) return all;
      List<String> maps = resultMaps(m.group(), now);
      if (maps == null) return now;
      String map = String.join("\n", maps);
      return NO_AUTO.matcher(map).find() && !AUTO.matcher(map).find() ? map : map + '\n' + GIVEN.matcher(all).replaceAll(" ");
    }
    return now;
  }

  /** 쿼리 문장과 끌어 쓰는 sql 조각. 못 찾으면 파일 전체. */
  private static String whole(FixSpot spot, String now) {
    Matcher m = STATEMENT.matcher(now);
    while (m.find()) if (spot.name().endsWith(" " + m.group(2))) return withFragments(m.group(), now);
    return now;
  }

  private static final Pattern INCLUDE = Pattern.compile("<include\\b[^>]*?\\brefid\\s*=\\s*[\"'](?:[^\"']*\\.)?([^\"'.]+)[\"']");

  /** 문장이 끌어 쓰는 sql 조각까지. 조각이 다른 파일에 있으면 알 수 없어 파일 전체로 본다. */
  private static String withFragments(String statement, String now) {
    StringBuilder b = new StringBuilder(statement);
    Set<String> seen = new HashSet<>();
    Matcher m = INCLUDE.matcher(b);
    for (int from = 0; m.find(from); m = INCLUDE.matcher(b)) {
      from = m.end();
      if (!seen.add(m.group(1))) continue;
      Matcher sql = Pattern.compile("(?s)<sql\\b[^>]*?\\bid\\s*=\\s*[\"']" + Pattern.quote(m.group(1)) + "[\"'].*?</sql>").matcher(now);
      if (!sql.find()) return now;
      b.append('\n').append(sql.group());
    }
    return b.toString();
  }

  /** AI 에게 보일 글: 짧으면 전부, 길면 앞부분과 체크한 곳들(파일에 있는 차례). 체크한 곳을 하나도 못 찾으면 전부. */
  public String shown() {
    if (text.length() <= WHOLE) return text;
    boolean[] on = new boolean[text.length()];
    boolean any = false;
    for (Point p : points) {
      any |= mark(p.spot().source(), on);
      List<String> maps = p.spot().kind() == Kind.SELECT ? resultMaps(p.spot().source(), text) : null;
      if (maps != null) for (String map : maps) mark(map, on);
    }
    if (!any) return text;
    int head = text.lastIndexOf('\n', HEAD);
    Arrays.fill(on, 0, Math.max(head, 0), true);
    StringBuilder b = new StringBuilder();
    for (int i = 0; i < on.length; i++) {
      if (on[i]) b.append(text.charAt(i));
      else if (i > 0 && on[i - 1]) b.append(CUT);
    }
    return b.toString();
  }

  /** AI 의 답을 넣는다. 줄여 보냈으면 파일 전체 답은 받지 않는다(보내지 않은 코드가 사라진다). */
  public AiEdits.Result apply(String answer) { return AiEdits.apply(text, answer, shown().equals(text) ? MAY_LOSE : -1); }

  /** 한 번 더 물은 답을 넣는다. 원래 글이 아니라 앞 답을 넣은 글을 기준으로 적기도 해서, 원래 글에 다 못 넣으면 그 글에 넣어 본다. */
  public AiEdits.Result apply(AiEdits.Result first, String second) {
    AiEdits.Result fresh = apply(second);
    if (fresh.applied() > 0 && fresh.failed().isEmpty()) return fresh;
    AiEdits.Result onTop = AiEdits.apply(first.text(), second, -1);
    return onTop.applied() > 0 && onTop.failed().isEmpty() ? new AiEdits.Result(onTop.text(), onTop.applied(), first.failed()) : fresh;
  }

  /** 몇 줄 고치는 답에서 줄 수가 이보다 많이 줄면 뒤를 빠뜨린 것이다. */
  private static final double MAY_LOSE = 0.2;

  /** source 가 있는 자리를 줄 단위로 표시한다. 쿼리의 source 는 떨어져 있는 문장과 sql 조각을 이은 것이라, 이어진 줄들씩 나눠 찾는다. */
  private boolean mark(String source, boolean[] on) {
    String[] lines = source.split("\n", -1);
    boolean any = false;
    for (int i = 0; i < lines.length; ) {
      int at = lines[i].isBlank() ? -1 : text.indexOf(lines[i]);
      int next = i + 1;
      StringBuilder run = new StringBuilder(lines[i]);
      while (at >= 0 && next < lines.length) {
        int more = text.indexOf(run + "\n" + lines[next]);
        if (more < 0) break;
        at = more;
        run.append('\n').append(lines[next++]);
      }
      if (at >= 0) {
        int from = text.lastIndexOf('\n', at) + 1;
        int to = text.indexOf('\n', at + run.length());
        Arrays.fill(on, from, to < 0 ? text.length() : to, true);
        any = true;
      }
      i = next;
    }
    return any;
  }

  /** SELECT 가 그 필드들을 돌려주게 하는 법: 이 파일의 resultMap 을 쓰면 거기에, 아니면 옆 칼럼과 같은 모양의 별칭으로. */
  private static String returning(FixSpot spot, String text, List<String> fields) {
    List<String> maps = resultMaps(spot.source(), text);
    if (maps != null && !maps.isEmpty()) return " (SELECT 에 칼럼을 넣고 resultMap 에도 property=\"" + String.join("\", \"", fields) + "\" 을 넣는다)";
    Matcher camel = CAMEL_ALIAS.matcher(spot.source());
    String quote = camel.find() ? camel.group(1) : null;
    List<String> as = new ArrayList<>();
    for (String f : fields) as.add("AS " + (quote != null ? quote + f + quote : f.replaceAll("(?<=[a-z0-9])(?=[A-Z])", "_").toUpperCase(Locale.ROOT)));
    return " (조회 결과에 이 이름이 없다. 칼럼이 이미 있어도 이름이 다르면 " + String.join(", ", as) + " 로 별칭을 붙인다)";
  }

  private static final Pattern CAMEL_ALIAS = Pattern.compile("\\b[Aa][Ss]\\s+(\"?)[a-z]+[A-Z]");

  private static String lacking(Point p, String text) {
    StringBuilder b = new StringBuilder();
    if (!p.missing().isEmpty()) b.append(" / 없는 필드: ").append(String.join(", ", p.missing())).append(p.spot().kind() == Kind.SELECT ? returning(p.spot(), text, p.missing()) : "");
    if (!p.conditions().isEmpty()) {
      b.append(" / 없는 검색 조건: ").append(String.join(", ", p.conditions())).append(" (#{} 로 받는 조건을 옆 조건과 같은 모양으로 넣는다");
      b.append(p.missing().isEmpty() ? ". 돌려주는 칼럼은 그대로 둔다)" : ")");
    }
    return b.toString();
  }

  /** [실제 메서드] 에 적힌 클래스 하나와 그 아래 줄들. */
  private static final Pattern LISTED = Pattern.compile("(?m)^class (?:[\\w$]+\\.)*([\\w$]+)\\n((?:  .*\\n?)*)");

  /** 요청에 적은 유틸(static 메서드가 있는 클래스) 가운데 고친 파일 어디에서도 쓰지 않은 것. import 만 한 것은 쓴 것이 아니다. */
  public static List<String> unused(String request, String known, List<String> texts) {
    String all = String.join("\n", texts).replaceAll("(?m)^\\s*import .*$", "");
    List<String> out = new ArrayList<>();
    Matcher m = LISTED.matcher(known);
    while (m.find()) if (m.group(2).contains("  static ") && word(request, m.group(1)) && !word(all, m.group(1)) && !out.contains(m.group(1))) out.add(m.group(1));
    return out;
  }

  /** [실제 메서드] 에 적은 클래스들. */
  public static Set<String> listed(String known) {
    Set<String> out = new HashSet<>();
    Matcher m = LISTED.matcher(known);
    while (m.find()) out.add(m.group(1));
    return out;
  }

  /** 요청에 적은 유틸을 쓸 파일인가: 마지막 서비스 · 메서드 파일. 없으면 마지막 자바 파일. */
  public boolean callsUtils(List<FixFile> sorted) {
    FixFile last = null;
    FixFile logic = null;
    for (FixFile f : sorted) {
      if (f.path().endsWith(".java")) last = f;
      for (Point p : f.points()) if (f.path().endsWith(".java") && LOGIC.contains(p.spot().kind())) logic = f;
    }
    return this == (logic != null ? logic : last);
  }

  private static final List<Kind> LOGIC = List.of(Kind.METHOD, Kind.REMOTE, Kind.SERVICE);

  /** 답에서 빠뜨리거나 지어낸 것을 짚어 한 번 더 묻는 글. 처음부터 세게 적는 것보다 작은 모델이 잘 따른다. */
  public static String again(List<String> unused, List<String> invented, List<String> strange) {
    StringBuilder b = new StringBuilder();
    if (!unused.isEmpty()) {
      String names = String.join(", ", unused);
      b.append("이 답은 요청에 적은 ").append(names).append(" 를 부르지 않았다. import 만 넣은 것은 쓴 것이 아니다. ").append(names).append(" 를 넘길 수 있는 메서드를 [사용 예] 처럼 고른다.\n");
    }
    if (!invented.isEmpty()) b.append("이 답이 부른 ").append(String.join(", ", invented)).append(" 는 소스에 없다. [실제 메서드] 에 있는 것으로 바꾼다.\n");
    if (!strange.isEmpty()) b.append("이 답이 쓴 칼럼 ").append(String.join(", ", strange)).append(" 는 DB 에 없다. [테이블] 에서 그 값을 가진 테이블을 찾아 그 테이블을 조인하고 거기 있는 칼럼을 쓴다.\n");
    return b.append("[지금 글] 에서 고칠 묶음을 처음부터 모두 다시 쓴다.").toString();
  }

  private static boolean word(String text, String name) { return Pattern.compile("(?<![\\w$])" + Pattern.quote(name) + "(?![\\w$])").matcher(text).find(); }

  /** AI 가 이 파일에서 할 일을 적었거나, 어느 파일에도 빠진 필드가 없는 요청(로직만 바꾸는 말)이면 이 파일에 할 일이 있다고 본다. */
  private static boolean toDo(List<FixFile> all, FixFile now) {
    for (Point p : now.points()) if (!p.why().isEmpty()) return true;
    for (FixFile f : all) for (Point p : f.points()) if (!p.missing().isEmpty() || !p.conditions().isEmpty()) return false;
    return true;
  }

  /**
   * 파일 하나를 묻는 글. 앞부분(요청 · 파일 목록 · 앞에서 고친 것)은 파일마다 뒤로만 늘어나, 엔진이 앞에서 읽은 것을 다시 읽지 않는다.
   *
   * @param start  시작한 화면 · 함수
   * @param tables DB 에서 읽은 테이블 설명과 요청에 적은 클래스의 실제 메서드. 없으면 빈 글
   * @param all    고칠 파일들(고치는 차례)
   * @param before 앞에서 고친 파일들. text 는 AI 가 답한 고친 묶음들
   */
  public static FixRank.Prompt prompt(String request, String start, String tables, List<FixFile> all, List<NewFile> before, FixFile now) {
    StringBuilder b = new StringBuilder("[요청]\n").append(request.strip()).append("\n\n[시작한 곳]\n").append(start).append("\n\n").append(tables).append(tables.isEmpty() ? "" : "\n").append("[고칠 파일]\n");
    for (FixFile f : all) b.append("- ").append(f.path()).append('\n');
    b.append("\n[앞에서 고친 것]\n");
    NewFile.before(b, before);
    b.append("[이번 파일]\n").append(now.path()).append("\n\n[고칠 곳]\n");
    for (Point p : now.points()) {
      b.append("- ").append(FixRank.kind(p.spot().kind())).append(' ').append(p.spot().name());
      b.append(lacking(p, now.text()));
      if (!p.why().isEmpty()) b.append(" / ").append(p.why());
      b.append('\n');
    }
    b.append("\n[지금 글]\n").append(now.shown());
    // 할 일이 여럿이면 작은 모델이 이 파일은 고칠 것이 없다고 답하곤 한다. 넣을 것을 끝에 다시 적는다.
    StringBuilder lacks = new StringBuilder();
    for (Point p : now.points()) if (!p.missing().isEmpty() || !p.conditions().isEmpty()) lacks.append("- ").append(p.spot().name()).append(lacking(p, now.text())).append('\n');
    if (!lacks.isEmpty()) b.append("\n\n[꼭 고칠 것] 소스를 읽어 아직 없는 것을 확인했다. 「그대로」 라고 답하지 않는다.\n").append(lacks);
    else if (toDo(all, now)) {
      b.append("\n\n[꼭 고칠 것] 사용자가 이 파일을 고칠 곳으로 골랐다. 이 파일에서 할 일이 [지금 글] 에 이미 다 되어 있을 때만 「그대로」 라고 답한다. 할 일을 하나도 빠뜨리지 않는다.\n");
      int n = 0;
      for (FixTasks.Task t : FixTasks.split(request)) b.append(++n).append(". ").append(t.text()).append('\n');
    }
    return new FixRank.Prompt(SYSTEM, b.toString());
  }
}
