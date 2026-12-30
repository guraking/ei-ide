package ei.db.ai;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 파일 이름 없이 업무 말로 물은 질문(「주문 목록에서 창고로 검색하면 안 나와요」)이 가리키는 화면 · 메서드 · 쿼리를 고른다.
 * 쿼리 · 메서드는 바로 앞 주석과 설명 애너테이션이, 화면은 첫머리 주석 · 제목 · 라우터의 주석이 그것을 부르는 말이다.
 */
public final class AiWork {
  private AiWork() {}

  /** 고른 것 하나: 파일, 그 안의 메서드 · 쿼리(파일 전체면 빈 글), 줄, 그것을 부르는 말. */
  public record Found(Path path, String member, int line, String label, double score) {}

  /** 질문의 낱말 하나: 찾을 모양, 영문 이름에서 그 일을 부르는 말, 드문 만큼의 무게. own 이면 이름들이 이 소스에서 고른 것이라 본문에서도 찾는다. */
  private record Word(String text, Pattern in, Pattern name, List<String> english, boolean own, double weight) {}

  /** 하나를 이루는 글: 부르는 말, 몸통. */
  private record Unit(String member, int at, String label, String body) {}

  /** 낱말이 많이 든 파일부터 이만큼만 읽는다. */
  private static final int READ = 400;
  private static final int LABEL = 200;
  private static final int TITLES = 3;
  /** 낱말이 부르는 말 · 화면 제목 · 경로 · 몸통 · 같은 파일 어딘가에 있을 때의 몫. */
  private static final double IN_LABEL = 1;
  private static final double IN_TITLE = 0.8;
  private static final double IN_NAME = 0.6;
  private static final double IN_PARENT = 0.6;
  private static final double IN_BODY = 0.5;
  private static final double IN_FILE = 0.25;
  /** 나란한 두 낱말이 부르는 말에서도 붙어 있을 때 더하는 몫. */
  private static final double PHRASE = 0.5;

  /** 「삭제했는데」 「검색하면」 처럼 무엇을 하다 생긴 일인지 말하는 낱말의 배수와, 그 뒤에 증상을 말하는 낱말의 배수. */
  private static final double DOING = 1.6;
  private static final double SYMPTOM = 0.5;
  /** 값만 나르는 클래스 · 테스트는 고칠 곳인 일이 드물다. */
  private static final double CARRIER = 0.6;
  /** 말이 길면 여러 일을 두루 부른 것이다. */
  private static final double WORDY = 0.85;
  private static final int WORDY_LENGTH = 90;

  private static final Pattern CARRIERS = Pattern.compile("(?i).*(?:/(?:model|entity|dto|vo|domain|types?|enums?|consts?|test)/[^/]*|(?:dto|vo|entity|result|args|request|response|viewmodel|criteria|type|status|code|enum|test))\\.(?:java|kt|ts)");
  private static final Pattern COMMON = Pattern.compile("(?<![가-힣])공통(?=\\s+[A-Za-z가-힣])");
  private static final Pattern COMMON_ROOT = Pattern.compile("(?i)(?:^|.*[-_.])(?:common|cmm|core|shared)(?:[-_.].*|$)");
  private static final Pattern IMPORTED = Pattern.compile("import\\s*\\(?[^;\"'()]*?[\"']([./@][^\"']*/)?([\\w$.-]+)[\"']");
  private static final Pattern NAMED_TITLE = Pattern.compile("[\"'][\\w.-]*(?i:title|menu|header)[\"']\\s*,\\s*[\"']([^\"']+)[\"']|\\b\\w*[tT]itle\\s*[=:][^;\\n]{0,40}?[\"']([^\"'\\n]*[가-힣][^\"'\\n]*)[\"']");
  private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9]*[A-Za-z][A-Za-z0-9]*(?:-[A-Za-z0-9]+)*|[가-힣]+");
  /** 「삭제했는데」 「검색하면」 의 풀이말 꼬리. */
  private static final Pattern VERB_TAIL = Pattern.compile("(?<=[가-힣]{2})(?:[하했할해한돼되됐된될]|시키|시켜).*$");
  private static final Pattern JOSA = Pattern.compile("(?<=[가-힣]{2})(?:에서는|에서만|에서도|에서|에게|으로|에는|에만|까지|부터|이랑|하고|이라|[이가을를은는의에도로만랑과와])$");
  /** 증상 · 부탁을 말할 뿐 무엇인지는 말하지 않는 것. */
  private static final Pattern NOISE = Pattern.compile(
    "(?:고쳐|고치|안|못|왜|좀|나와|나오|나옵|나타|보여|보이|보입|있|없|같|다르|달라|이상|계속|가끔|자꾸|항상|그대로|그냥|엉뚱|다시|전부|모두|틀리|틀려|깨져|깨지|사라|날아|남아|남는|남고|들어|넘어|따라|먹어|먹지|눌러|눌리|열리|열려|비어|섞여|밀려|밀리|찍혀|찍히|바뀌|빼고|넣어|넣고|해줘|해주|부탁|주세요|어떻게|어떤|우리|이전|하루|두번|여러|그런|이런|때문|인데|에러|오류|문제가|버그|원인|분석|설명|확인|검토|수정|작업|기능|느려|느리|속도|개선|추가로|알려|써야|하는|되는|아래|위에|맞아|맞지|나요|나고|나는|다른|방법|만들|현재|지금|하면|되면|되고|개가|것이|것도|게|때|또|더|한|두|번|값|건|봐|관련|이거|저거|그거|아니).*|문제점?|소스|전체|하나|둘|우선|먼저|부분|가지|전반");
  private static final Map<String, String> ACTIONS = Map.ofEntries(
    Map.entry("삭제", "delete|remove|del"), Map.entry("제거", "remove|delete"), Map.entry("추가", "add|insert|append"), Map.entry("등록", "insert|register|regist|reg|create|add|save|new"),
    Map.entry("저장", "save|insert|update|merge"), Map.entry("수정", "update|modify|edit"), Map.entry("변경", "update|change|chg"), Map.entry("조회", "select|get|find|search|list"),
    Map.entry("검색", "search|list|find|criteria"), Map.entry("목록", "list|search"), Map.entry("상세", "detail|view"), Map.entry("복사", "copy"), Map.entry("상태", "status"),
    Map.entry("이력", "history|his|hist"), Map.entry("승인", "approve|approval|appr"), Map.entry("반려", "reject"), Map.entry("결재", "approval|appr"), Map.entry("엑셀", "excel|xls|xlsx"),
    Map.entry("업로드", "upload"), Map.entry("다운로드", "download"), Map.entry("팝업", "popup|modal|dialog"), Map.entry("첨부", "attach|file"), Map.entry("파일", "file"), Map.entry("공통", "common|cmm|com"),
    Map.entry("부품", "part"), Map.entry("프로젝트", "project|pjt|prj"), Map.entry("협력사", "supplier|vendor|partner"), Map.entry("고객", "customer|cust"), Map.entry("담당자", "manager|pic|charge"),
    Map.entry("일정", "schedule"), Map.entry("계획", "plan"), Map.entry("알림", "notify|notification|alarm"), Map.entry("메일", "mail"), Map.entry("권한", "auth|permission|role"), Map.entry("사용자", "user"),
    Map.entry("주문", "order"), Map.entry("상품", "product|item|goods"), Map.entry("이슈", "issue"), Map.entry("요청", "request|req"), Map.entry("배치", "batch|job"), Map.entry("코드", "code"), Map.entry("메뉴", "menu"));

  /** DB 가 준 에러 번호 → 그 에러가 날 수 있는 문장인가. */
  private static final Map<String, Predicate<String>> ERRORS = Map.of(
    "ORA-01427", AiWork::manyRows,
    "ORA-00001", has("\\b(?:INSERT|MERGE)\\s+INTO\\b"),
    "ORA-01400", has("\\b(?:INSERT|MERGE)\\s+INTO\\b"),
    "ORA-12899", has("\\b(?:INSERT|MERGE)\\s+INTO\\b|\\bUPDATE\\b"),
    "ORA-01722", has("\\bTO_NUMBER\\s*\\("),
    "ORA-01476", has("[\\w)]\\s*/\\s*[\\w(]"),
    "ORA-30926", has("\\bMERGE\\s+INTO\\b"),
    "ORA-01489", has("\\bLISTAGG\\s*\\("));
  private static final Pattern ORA = Pattern.compile("(?i)ORA-?\\s?(\\d{5})|(?<!\\d)(\\d{5})(?=\\s*(?:번\\s*)?(?:에러|오류))");
  private static final Pattern SCALAR = Pattern.compile("(?i)(?<!\\bIN)(?<!\\bEXISTS)(?<!\\bFROM)(?<!\\bJOIN)(?<!\\bUNION)(?<!\\bALL)\\s*\\(\\s*(SELECT\\s+)");
  /** 언제나 한 줄인 조회: 첫 칼럼이 집계이거나 ROWNUM 으로 자른 것. */
  private static final Pattern ONE_ROW = Pattern.compile("(?is)^SELECT\\s+(?:(?:NVL|NVL2|COALESCE|TO_CHAR|ROUND|DECODE|TRIM|CASE\\s+WHEN)\\s*\\(?\\s*)*(?:MAX|MIN|COUNT|SUM|AVG|LISTAGG|WM_CONCAT)\\s*\\(.*|.*\\bROWNUM\\b.*|.*\\bFROM\\s+DUAL\\b.*");
  private static final Pattern SQL_NOTES = Pattern.compile("(?s)<!--.*?-->|/\\*.*?\\*/|--[^\n]*");
  /** 공통 기능: 이름이 그 기능인 파일에 더하는 몫, 그것을 부르는 파일 하나마다 더하는 몫(로그), 여러 계층의 입구 이름. */
  private static final double FEATURE = 3;
  private static final double USED = 1;
  private static final double ENTRY = 1.5;
  private static final Pattern ENTRIES = Pattern.compile("(?:[A-Z]\\w*)?(?:Service|Client|Facade|Util|Utils|Helper|Template|Mapper|Controller|Handler|Publisher)\\.(?:java|kt|xml)|(?:use[A-Z]\\w*|[A-Z]\\w*Popup|[A-Z]\\w*Modal)\\.(?:js|ts|vue)");
  private static final int LONG_NAME = 24;
  private static final int CALLERS = 5;
  private static final Pattern VARIABLE = Pattern.compile("[a-z][\\w.]*");

  private static final Pattern NOTES = Pattern.compile("<!--(.*?)-->|/\\*(.*?)\\*/|//([^\n]*)", Pattern.DOTALL);
  private static final Pattern DESCRIBED = Pattern.compile("(?:summary|value|description|tags?)\\s*=\\s*\"([^\"]*)\"|@DisplayName\\(\\s*\"([^\"]*)\"");
  private static final Pattern HEADING = Pattern.compile("<h[1-4][^>]*>(.*?)</h[1-4]>|\\b:?(?:title|page-title|header)\\s*=\\s*\"([^\"]*)\"", Pattern.DOTALL);
  private static final Pattern ROUTED = Pattern.compile("//([^\n]*[가-힣][^\n]*)\n(?:(?!//|import\\s*\\()[\\s\\S]){0,400}?import\\(\\s*[\"']([^\"']+)[\"']");
  private static final Pattern DOCTYPE = Pattern.compile("<!DOCTYPE[^>]*>");
  private static final Pattern HANGUL = Pattern.compile("[가-힣]");

  private static Predicate<String> has(String regex) {
    Pattern p = Pattern.compile("(?i)" + regex);
    return sql -> p.matcher(SQL_NOTES.matcher(sql).replaceAll(" ")).find();
  }

  /** 값 하나를 쓰는 자리에 여러 줄이 나올 수 있는 조회가 있는가. */
  private static boolean manyRows(String sql) {
    String text = SQL_NOTES.matcher(sql).replaceAll(" ");
    Matcher m = SCALAR.matcher(text);
    while (m.find()) {
      String before = text.substring(0, m.start()).stripTrailing();
      // FROM 절의 조회(FROM a, (SELECT …) b)는 뒤에 별칭만 온다. 값을 쓰는 자리는 앞이 비교 · SELECT 목록이다.
      if (before.isEmpty() || before.matches("(?is).*\\b(?:IN|EXISTS|FROM|AS)$")) continue;
      int depth = 1;
      int k = m.start(1);
      while (k < text.length() && depth > 0) {
        if (text.charAt(k) == '(') depth++;
        if (text.charAt(k) == ')') depth--;
        k++;
      }
      if (!ONE_ROW.matcher(text.substring(m.start(1), Math.max(m.start(1), k - 1))).matches()) return true;
    }
    return false;
  }

  /** question 이 가리키는 것들을 맞는 차례로 limit 개. */
  public static List<Found> find(AiSource source, String question, int limit) { return find(source, question, scope(source, question), limit); }

  /** shared 가 있으면 그 폴더 안에서만 찾는다. */
  public static List<Found> find(AiSource source, String question, List<Path> shared, int limit) { return find(source, question, shared, Map.of(), limit); }

  /** names: 업무 말 → 소스에서 그것을 부르는 영문 이름들(AI 가 고른 것). */
  public static List<Found> find(AiSource source, String question, List<Path> shared, Map<String, List<String>> names, int limit) {
    return find(source, question, shared, names, AiWords.noted(source), new AiFollow(source), limit);
  }

  /** noted: 테이블 · 칼럼 이름 → 설명. */
  static List<Found> find(AiSource source, String question, List<Path> shared, Map<String, List<String>> names, Map<String, String> noted, AiFollow follow, int limit) {
    List<Word> words = words(source, question, names, noted);
    if (words.isEmpty()) return List.of();
    double total = 0;
    Map<Path, Double> near = new HashMap<>();
    for (Word w : words) {
      total += w.weight();
      for (Map.Entry<Path, Double> e : source.holding(w.text()).entrySet()) near.merge(e.getKey(), w.weight() * e.getValue(), Double::sum);
      // 「이슈」 는 IssueEditModal 처럼 영문 이름에만 있기도 하다.
      Set<Path> english = new HashSet<>();
      Set<Path> columns = new HashSet<>();
      for (String name : w.english()) (names.containsKey(w.text()) || ("|" + ACTIONS.get(w.text()) + "|").contains("|" + name + "|") ? english : columns).addAll(source.holding(name).keySet());
      // 색인에는 글만 있다. 이름에만 그 말이 있는 화면은 이름으로 찾는다.
      if (!w.english().isEmpty()) english.addAll(source.files(Pattern.compile("(?:" + w.name().pattern() + ")[^/]*$")));
      columns.removeAll(english);
      for (Path p : english) near.merge(p, w.weight() * IN_BODY, Double::sum);
      // 칼럼 이름은 그 값을 나르기만 하는 파일에도 많다.
      for (Path p : columns) near.merge(p, w.weight() * IN_FILE, Double::sum);
    }
    // 화면의 글이 다국어 파일에만 있으면 그 키를 쓰는 파일이 그 말을 하는 파일이다.
    List<Pattern> want = new ArrayList<>();
    for (Word w : words) if (HANGUL.matcher(w.text()).find()) want.add(w.in());
    Map<Path, Set<String>> said = want.isEmpty() ? Map.of() : AiWords.used(source, want, AiWords.spoken(source));
    for (Map.Entry<Path, Set<String>> e : said.entrySet()) {
      String all = String.join("\n", e.getValue());
      for (Word w : words) if (w.in().matcher(all).find()) near.merge(e.getKey(), w.weight(), Double::sum);
    }
    Matcher ora = ORA.matcher(question);
    Predicate<String> error = ora.find() ? ERRORS.get("ORA-" + (ora.group(1) == null ? ora.group(2) : ora.group(1))) : null;
    // 에러 번호가 있으면 그 에러가 날 수 있는 쿼리를 모두 본다.
    if (error != null) return failing(source, words, error, limit);
    Map<String, String> routed = new HashMap<>();
    Set<Path> router = new LinkedHashSet<>(source.with("children", List.of("js", "ts", "tsx", "jsx"), Integer.MAX_VALUE));
    router.addAll(source.with("component", List.of("js", "ts"), Integer.MAX_VALUE));
    router.addAll(source.with("route", List.of("js", "ts", "tsx", "jsx"), Integer.MAX_VALUE));
    router.addAll(source.with("element", List.of("tsx", "jsx"), Integer.MAX_VALUE));
    for (Path p : router) routes(p, routed);
    // 라우터가 부르는 이름만 업무 말이고 화면 소스에는 한 글자도 없는 화면도 후보다.
    Map<String, Double> menus = new HashMap<>();
    routed.forEach((to, menu) -> {
      for (Word w : words) if (w.in().matcher(menu).find()) menus.merge(to, w.weight(), Double::sum);
    });
    if (!menus.isEmpty()) for (Path p : source.files(SCREEN)) if (menus.containsKey(key(p))) near.merge(p, menus.get(key(p)), Double::sum);
    List<Map.Entry<Path, Double>> order = new ArrayList<>(near.entrySet());
    order.sort(Map.Entry.<Path, Double>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()));
    Map<Path, String> texts = new LinkedHashMap<>();
    for (Map.Entry<Path, Double> e : order) {
      if (texts.size() >= READ) break;
      if (!shared.isEmpty() && shared.stream().noneMatch(e.getKey()::startsWith)) continue;
      try {
        texts.put(e.getKey(), AiSource.read(e.getKey()));
      }
      catch (IOException ex) {
        // 지금 읽을 수 없는 파일은 후보가 아니다.
        AiCuts.note("건너뜀", "읽지 못해 후보에서 뺀 파일: " + e.getKey());
      }
    }
    said.forEach((p, all) -> routed.merge(key(p), String.join(" ", all), (a, b) -> a + " " + b));
    Map<Path, String> titles = new HashMap<>();
    for (Map.Entry<Path, String> e : texts.entrySet()) titles.put(e.getKey(), title(e.getKey(), e.getValue()) + " " + routed.getOrDefault(key(e.getKey()), ""));
    Map<String, String> parents = new HashMap<>();
    for (Map.Entry<Path, String> e : texts.entrySet()) {
      if (!titles.get(e.getKey()).isBlank() && e.getKey().toString().matches(".*\\.(?:vue|jsx|tsx)")) imports(e.getKey(), e.getValue(), titles.get(e.getKey()), parents);
    }
    if (!shared.isEmpty()) {
      List<Found> own = feature(words, texts, limit);
      if (!own.isEmpty()) return own;
    }
    List<Found> out = new ArrayList<>();
    for (Map.Entry<Path, String> e : texts.entrySet()) {
      String path = source.relative(e.getKey());
      String named = path.replaceFirst("^.*?/(?:src|resources|webapp)/", "").replaceFirst("\\.\\w+$", "");
      String title = titles.get(e.getKey());
      String parent = parents.getOrDefault(key(e.getKey()), "");
      double kind = CARRIERS.matcher(path).matches() ? CARRIER : 1;
      boolean[] inFile = new boolean[words.size()];
      double[] base = new double[words.size()];
      for (int k = 0; k < words.size(); k++) {
        Word w = words.get(k);
        inFile[k] = w.in().matcher(e.getValue()).find() || w.own() && w.name().matcher(e.getValue()).find();
        base[k] = w.in().matcher(title).find() ? IN_TITLE : w.in().matcher(parent).find() ? IN_PARENT : w.name() != null && w.name().matcher(named).find() || w.in().matcher(named).find() ? IN_NAME : inFile[k] ? IN_FILE : 0;
      }
      for (Unit u : units(e.getKey(), e.getValue(), title)) {
        double score = 0;
        double covered = 0;
        for (int k = 0; k < words.size(); k++) {
          Word w = words.get(k);
          double v = w.in().matcher(u.label()).find() ? IN_LABEL
                     : Math.max(base[k], inFile[k] && w.in().matcher(u.body()).find() || w.name() != null && w.name().matcher(w.own() ? u.body() : u.member()).find() ? IN_BODY : 0);
          score += w.weight() * v;
          if (v > IN_FILE) covered += w.weight();
          if (k > 0 && v == IN_LABEL && Pattern.compile(words.get(k - 1).in().pattern() + "[\\s·/]*" + w.in().pattern()).matcher(u.label()).find()) score += PHRASE * w.weight();
        }
        score *= kind * covered / total * (u.label().length() > WORDY_LENGTH ? WORDY : 1);
        if (score > 0) out.add(new Found(e.getKey(), u.member(), AiLinks.line(e.getValue(), u.at()), u.label().strip().replaceAll("\\s+", " "), score));
      }
    }
    out.sort(ORDER);
    if (shared.isEmpty()) out = followed(out, words, total, follow);
    return out.size() > limit ? List.copyOf(out.subList(0, limit)) : out;
  }

  private static final Comparator<Found> ORDER = Comparator.comparingDouble(Found::score).reversed().thenComparing(Found::path).thenComparing(Found::line);
  /** 앞에서부터 이만큼의 화면 · 메서드가 부르는 곳을 따라간다. */
  private static final int SCREENS = 5;
  private static final int METHODS = 12;
  private static final Pattern SERVER = Pattern.compile("(?i).*\\.(?:java|kt)");
  private static final Pattern PAGE = Pattern.compile("(?i).*\\.(?:vue|[jt]sx|jspf?|html?)");
  /** 화면을 따라가 닿은 곳의 몫: 닿은 것만으로, 질문의 낱말이 그 이름 · 주석 · 몸통에 있는 만큼 더해. */
  private static final double REACHED = 0.3;
  private static final double REACHED_WORDS = 0.6;

  /** 찾은 화면들이 부르는 서비스 · 쿼리를 더한다. 주석이 없는 소스에서는 이름이 이어 주는 것이 유일한 단서다. */
  private static List<Found> followed(List<Found> found, List<Word> words, double total, AiFollow follow) {
    Map<Path, Double> screens = new LinkedHashMap<>();
    List<Found> methods = new ArrayList<>();
    Map<String, Found> all = new LinkedHashMap<>();
    for (Found f : found) {
      if (PAGE.matcher(f.path().toString()).matches()) {
        if (screens.size() < SCREENS) screens.putIfAbsent(f.path(), f.score());
      }
      else if (methods.size() < METHODS && !f.member().isEmpty() && SERVER.matcher(f.path().toString()).matches()) methods.add(f);
      all.putIfAbsent(f.path() + "#" + f.member(), f);
    }
    screens.forEach((p, score) -> reached(follow.from(p), p, score, words, total, all));
    for (Found f : methods) reached(follow.from(f.path(), f.member()), f.path(), f.score(), words, total, all);
    List<Found> out = new ArrayList<>(all.values());
    out.sort(ORDER);
    return out;
  }

  private static void reached(List<AiFollow.Stop> stops, Path from, double base, List<Word> words, double total, Map<String, Found> all) {
    String by = from.getFileName() + " 에서 부름";
    for (AiFollow.Stop s : stops) {
      if (s.path().equals(from)) continue;
      String note = last(s.head()).strip().replaceAll("\\s+", " ");
      double hit = 0;
      for (Word w : words) {
        boolean named = w.in().matcher(note).find() || w.in().matcher(s.member()).find() || w.name() != null && (w.name().matcher(s.member()).find() || w.name().matcher(s.via()).find());
        hit += w.weight() * (named ? IN_LABEL : w.in().matcher(s.body()).find() || w.name() != null && w.name().matcher(s.body()).find() ? IN_BODY : 0);
      }
      Found one = new Found(s.path(), s.member(), s.line(), note.isEmpty() ? by : note + " (" + by + ")", base * (REACHED + REACHED_WORDS * hit / total));
      all.merge(s.path() + "#" + s.member(), one, (a, b) -> a.score() >= b.score() ? a : b);
    }
  }

  /** 모든 매퍼에서 error 가 날 수 있는 쿼리들. 질문의 낱말이 많이 든 것부터. */
  private static List<Found> failing(AiSource source, List<Word> words, Predicate<String> error, int limit) {
    List<Found> out = new ArrayList<>();
    for (Path p : source.with("mapper", List.of("xml"), Integer.MAX_VALUE)) {
      String text;
      try {
        text = AiSource.read(p);
      }
      catch (IOException e) {
        // 지금 읽을 수 없는 파일은 후보가 아니다.
        AiCuts.note("건너뜀", "읽지 못해 후보에서 뺀 파일: " + p);
        continue;
      }
      for (Unit u : units(p, text, title(p, text))) {
        if (u.member().isEmpty() || !error.test(u.body())) continue;
        double score = 0;
        for (Word w : words) {
          if (w.name() != null && DOERS.contains(w.text())) continue;
          score += w.weight() * (w.in().matcher(u.label()).find() ? IN_LABEL : w.in().matcher(u.body()).find() || w.name() != null && w.name().matcher(u.body()).find() ? IN_BODY : 0);
        }
        out.add(new Found(p, u.member(), AiLinks.line(text, u.at()), u.label().strip().replaceAll("\\s+", " "), score + 1));
      }
    }
    out.sort(Comparator.comparingDouble(Found::score).reversed().thenComparing(Found::path).thenComparing(Found::line));
    return out.size() > limit ? List.copyOf(out.subList(0, limit)) : out;
  }

  /** 공통 기능 하나를 쓰는 데 필요한 파일들: 이름이 그 기능인 것 가운데 많이 부르는 입구부터, 공통 안에서 그 입구를 부르는 파일까지. */
  private static List<Found> feature(List<Word> words, Map<Path, String> texts, int limit) {
    Map<Path, Double> score = new LinkedHashMap<>();
    Map<Path, String> labels = new HashMap<>();
    double top = 0;
    for (Word w : words) top = Math.max(top, w.weight());
    for (Map.Entry<Path, String> e : texts.entrySet()) {
      String name = e.getKey().getFileName().toString();
      String base = name.replaceFirst("\\..*", "");
      double hit = 0;
      for (Word w : words) if (w.in().matcher(base).find() || w.name() != null && w.name().matcher(base).find()) hit += w.weight() / top;
      if (hit == 0) continue;
      Pattern called = Pattern.compile("(?<![\\w$])" + Pattern.quote(base) + "(?![\\w$])");
      List<String> users = new ArrayList<>();
      for (Map.Entry<Path, String> o : texts.entrySet()) {
        if (!o.getKey().equals(e.getKey()) && called.matcher(o.getValue()).find()) users.add(o.getKey().getFileName().toString().replaceFirst("\\..*", ""));
      }
      labels.put(e.getKey(), users.isEmpty() ? "공통 안에서 부르는 곳 없음" : "부르는 곳: " + String.join(", ", users.subList(0, Math.min(users.size(), CALLERS))) + (users.size() > CALLERS ? " 외 " + (users.size() - CALLERS) : ""));
      score.put(e.getKey(), hit * FEATURE + Math.log1p(users.size()) * USED + (ENTRIES.matcher(name).matches() ? ENTRY : 0) - (CARRIERS.matcher(e.getKey().toString().replace('\\', '/')).matches() ? ENTRY : 0)
                            - (base.length() > LONG_NAME ? USED : 0));
    }
    List<Found> out = new ArrayList<>();
    score.forEach((p, v) -> out.add(new Found(p, "", 1, labels.get(p), v)));
    out.sort(Comparator.comparingDouble(Found::score).reversed().thenComparing(Found::path));
    return out.size() > limit ? List.copyOf(out.subList(0, limit)) : out;
  }

  /** question 이 「공통 …」 을 물었으면 찾을 폴더들(공통 소스의 뿌리). 아니면 빈 목록. */
  public static List<Path> scope(AiSource source, String question) { return COMMON.matcher(question).find() ? commons(source) : List.of(); }

  private static final Pattern WIDER = Pattern.compile("(?:다른|모든|전체)\\s*(?:모듈|소스|프로젝트|저장소|업무|화면)|공통\\s*(?:말고|밖|아닌|외에)");

  /** 「공통 …」 이라고 한 대화에서 다른 소스까지 보라고 한 말인가. */
  public static boolean widens(String question) { return WIDER.matcher(question).find(); }

  /** DOERS 말고, 어느 업무에나 있는 일과 화면 조각. */
  private static final Set<String> HOW = Set.of("복사", "이력", "승인", "반려", "결재", "엑셀", "업로드", "다운로드", "팝업", "첨부");

  /** 소스에 있는 업무 말이 하나라도 있는가. 「예제로 보여줘」 처럼 하는 일만 말한 것은 아니다. */
  public static boolean topical(AiSource source, String question) {
    for (Word w : words(source, question)) if (!DOERS.contains(w.text()) && !HOW.contains(w.text())) return true;
    return false;
  }

  private static List<Path> commons(AiSource source) {
    List<Path> out = new ArrayList<>();
    for (Path r : source.roots()) if (r.getFileName() != null && COMMON_ROOT.matcher(r.getFileName().toString()).matches()) out.add(r);
    return out;
  }

  /** 소스에 이만큼도 안 나오는 업무 말은 다른 이름으로 있다고 본다(파일 수). */
  private static final int RARE = 2;

  /** 소스에 없는 업무 말들: 글자 그대로도, 다국어 · 테이블 설명에도, 흔한 영문 이름의 파일도 없는 것. */
  public static List<String> strange(AiSource source, String question) { return strange(source, question, AiWords.noted(source)); }

  static List<String> strange(AiSource source, String question, Map<String, String> noted) {
    Map<String, String> spoken = AiWords.spoken(source);
    List<String> out = new ArrayList<>();
    for (String[] t : terms(source, question)) {
      if (!HANGUL.matcher(t[0]).lookingAt() || DOERS.contains(t[0]) || out.contains(t[0])) continue;
      Pattern in = korean(t[0]);
      int all = 0;
      for (double v : source.holding(t[0]).values()) if (v >= 1) all++;
      if (all > RARE || spoken.values().stream().anyMatch(v -> in.matcher(v).find()) || noted.values().stream().anyMatch(v -> in.matcher(v).find())) continue;
      String action = ACTIONS.get(t[0]);
      boolean has = false;
      if (action != null) for (String name : action.split("\\|")) has |= source.vocabulary(Integer.MAX_VALUE).contains(name);
      if (!has) out.add(t[0]);
    }
    return out;
  }

  /** 업무 말로 쓴 풀이말: 지웠는데 → 삭제, 찾으면 → 검색. */
  private static final Map<Pattern, String> SPOKEN = Map.of(Pattern.compile("(?:지우|지웠|지워|없애|없앴).*"), "삭제", Pattern.compile("(?:찾으|찾았|찾아|찾는).*"), "검색", Pattern.compile("(?:바꾸|바꿨|바꿔).*"), "변경");

  /** 질문의 낱말들. 붙여 쓴 말(최신리비전 · 부품삭제)은 소스에 그대로 없으면 소스에 있는 두 말로 나눈다. */
  private static List<String[]> terms(AiSource source, String question) {
    List<String[]> out = new ArrayList<>();
    for (String[] t : tokens(question)) {
      String left = t[0];
      while (HANGUL.matcher(left).lookingAt() && !held(source, left)) {
        int at = 0;
        for (int k = left.length() - 2; k >= 2 && at == 0; k--) if (held(source, left.substring(0, k)) && (held(source, left.substring(k)) || left.length() - k > 3)) at = k;
        if (at == 0) break;
        out.add(new String[]{left.substring(0, at), ""});
        left = left.substring(at);
      }
      out.add(new String[]{left, t[1]});
    }
    return out;
  }

  /** 소스에 그 말이 그대로 있는가. */
  private static boolean held(AiSource source, String word) {
    for (double v : source.holding(word).values()) if (v >= 1) return true;
    return false;
  }

  private static List<Word> words(AiSource source, String question) { return words(source, question, Map.of(), Map.of()); }

  /** 소스에서 찾을 수 있는 이름. 너무 짧은 것(ID)과 따옴표로만 쓰는 이름은 뺀다. */
  private static final Pattern COLUMN = Pattern.compile("[A-Za-z]\\w{2,}");

  /** 설명에 word 가 든 테이블 · 칼럼 이름들. 질문의 다른 낱말도 든 설명, 짧은 설명이 먼저다(「최신 리비전」 → LATEST_REVISION). */
  private static List<String> named(String word, List<String[]> terms, Map<String, String> noted) {
    Pattern in = korean(word);
    Map<String, Integer> also = new LinkedHashMap<>();
    for (Map.Entry<String, String> e : noted.entrySet()) {
      if (!COLUMN.matcher(e.getKey()).matches() || !in.matcher(e.getValue()).find()) continue;
      int n = 0;
      for (String[] t : terms) if (HANGUL.matcher(t[0]).lookingAt() && korean(t[0]).matcher(e.getValue()).find()) n++;
      also.put(e.getKey(), n);
    }
    List<String> out = new ArrayList<>(also.keySet());
    out.sort(Comparator.comparing((String n) -> -also.get(n)).thenComparing(n -> noted.get(n).length()));
    out.replaceAll(n -> n.toLowerCase(Locale.ROOT));
    return out.size() > AiWords.NAMES ? out.subList(0, AiWords.NAMES) : out;
  }

  private static List<Word> words(AiSource source, String question, Map<String, List<String>> names, Map<String, String> noted) {
    Map<String, Word> out = new LinkedHashMap<>();
    boolean done = false;
    List<String[]> terms = terms(source, question);
    for (String[] t : terms) {
      boolean korean = HANGUL.matcher(t[0]).lookingAt();
      Map<Path, Double> in = source.holding(t[0]);
      int all = 0;
      for (double v : in.values()) if (v >= 1) all++;
      List<String> own = new ArrayList<>(names.getOrDefault(t[0], List.of()));
      if (korean && !DOERS.contains(t[0])) own.addAll(named(t[0], terms, noted));
      String known = ACTIONS.get(t[0]);
      String action = own.isEmpty() ? known : String.join("|", own) + (known == null ? "" : "|" + known);
      // 4M 처럼 숫자로 시작하는 말은 색인에 없다.
      if (in.isEmpty() && action == null && !Character.isDigit(t[0].charAt(0))) continue;
      double weight = Math.log(1 + (double)source.size() / Math.max(1, in.isEmpty() ? READ : all));
      boolean doing = !t[1].isEmpty();
      weight *= doing && !done ? DOING : done ? SYMPTOM : 1;
      done |= doing && CLAUSE.matcher(t[1]).matches();
      out.putIfAbsent(t[0].toLowerCase(Locale.ROOT), new Word(t[0], korean ? korean(t[0]) : latin(t[0]), action == null ? null : Pattern.compile("(?i:" + action + ")(?![a-z]{4})"),
        action == null || DOERS.contains(t[0]) ? List.of() : List.of(action.split("\\|")), !own.isEmpty(), weight));
    }
    return List.copyOf(out.values());
  }

  /** 어느 파일에나 있는 일. 영문 이름만으로는 후보로 삼지 않는다. */
  private static final Set<String> DOERS = Set.of("삭제", "제거", "추가", "등록", "저장", "수정", "변경", "조회", "검색", "목록", "상세", "상태", "공통", "파일", "코드", "사용자", "요청");

  /** 앞일을 다 말하고 증상으로 넘어가는 꼬리: 삭제했는데 · 검색하면 · 저장해도 · 등록할. */
  private static final Pattern CLAUSE = Pattern.compile("(?:했는데|했다가|했더니|했지만|하면|하니|하고|해도|해서|할|하는데|한 ?뒤|한 ?후|되면|됐는데).*");

  /** 찾을 낱말과 그 풀이말 꼬리(없으면 빈 글). 띄어 쓴 영문은 한 낱말이다(Work Center). */
  private static List<String[]> tokens(String question) {
    List<String[]> out = new ArrayList<>();
    Matcher m = TOKEN.matcher(question);
    int end = -2;
    while (m.find()) {
      String t = m.group();
      if (!HANGUL.matcher(t).lookingAt()) {
        if (m.start() == end + 1 && question.charAt(end) == ' ' && !out.isEmpty()) out.get(out.size() - 1)[0] += " " + t;
        else if (t.length() > 1) out.add(new String[]{t, ""});
        end = m.end();
        continue;
      }
      String word = t;
      String said = SPOKEN.entrySet().stream().filter(e -> e.getKey().matcher(word).matches()).map(Map.Entry::getValue).findFirst().orElse(null);
      if (said != null) {
        out.add(new String[]{said, "하면"});
        continue;
      }
      Matcher verb = VERB_TAIL.matcher(t);
      String tail = verb.find() ? verb.group() : "";
      t = JOSA.matcher(t.substring(0, t.length() - tail.length())).replaceFirst("");
      if (t.length() >= 2 && !NOISE.matcher(t).matches()) out.add(new String[]{t, tail});
    }
    return out;
  }

  /** 「대상부품」 은 「대상 부품」 · 「대상/부품」 과 같다. */
  private static Pattern korean(String word) { return Pattern.compile(String.join("[\\s/·]*", word.split(""))); }

  private static Pattern latin(String word) {
    return Pattern.compile("(?<![A-Za-z])(?i:" + String.join("[\\s_-]?", word.split("[- ]")) + ")(?![a-z])|(?<=[a-z0-9])" + Character.toUpperCase(word.charAt(0)) + "(?i:" + String.join("[\\s_-]?", word.substring(1).split("[- ]")) + ")(?![a-z])");
  }

  private static List<Unit> units(Path file, String text, String title) {
    List<Unit> out = new ArrayList<>();
    out.add(new Unit("", 0, title, text));
    int from = 0;
    for (AiMethods.Method m : AiMethods.all(text)) {
      String head = text.substring(Math.min(from, m.from()), Math.max(m.from(), m.open() < 0 ? m.from() : m.open()));
      out.add(new Unit(m.name(), m.from(), last(head), text.substring(m.from(), m.to())));
      from = m.to();
    }
    return out;
  }

  /** 메서드 · 쿼리 바로 앞의 주석과 설명. */
  private static String last(String head) {
    StringBuilder b = new StringBuilder();
    Matcher d = DESCRIBED.matcher(head);
    while (d.find()) b.append(d.group(1) == null ? d.group(2) : d.group(1)).append(' ');
    String note = "";
    int end = 0;
    Matcher n = NOTES.matcher(head);
    while (n.find()) {
      String one = n.group(1) != null ? n.group(1) : n.group(2) != null ? n.group(2) : n.group(3);
      note = head.substring(end, n.start()).isBlank() ? note + " " + one : one;
      end = n.end();
    }
    return b.append(note.length() > LABEL ? note.substring(0, LABEL) : note).toString();
  }

  /** 파일을 부르는 말: 화면은 첫 주석과 제목들, 나머지는 첫 주석. */
  private static String title(Path file, String text) {
    StringBuilder b = new StringBuilder();
    boolean screen = file.toString().matches(".*\\.(?:vue|jsx|tsx|jsp|html?)");
    // DOCTYPE 의 주소(//mybatis.org//DTD …)는 주석이 아니다.
    String top = DOCTYPE.matcher(text.substring(0, Math.min(text.length(), screen ? LABEL : LABEL * 10))).replaceAll("");
    Matcher n = NOTES.matcher(top);
    if (n.find()) b.append(n.group().length() > LABEL ? n.group().substring(0, LABEL) : n.group());
    Matcher h = HEADING.matcher(screen ? text : "");
    if (h.find()) b.append(' ').append(shown(h.group(1) == null ? h.group(2) : h.group(1)));
    Matcher t = NAMED_TITLE.matcher(screen ? text : "");
    for (int k = 0; k < TITLES && t.find(); k++) b.append(' ').append(t.group(1) == null ? t.group(2) : t.group(1));
    return b.toString();
  }

  /** 화면에 보이는 글만. 변수 이름은 제목이 아니다. */
  private static String shown(String heading) {
    String s = heading.replaceAll("<[^>]*>|\\{\\{|\\}\\}", " ").strip();
    return VARIABLE.matcher(s).matches() ? "" : s;
  }

  private static final Pattern SCREEN = Pattern.compile(".*\\.(?:vue|[jt]sx?)");
  /** 라우터의 길 하나를 읽는 길이(글자). */
  private static final int ROUTE = 600;
  private static final Pattern COMPONENT = Pattern.compile("(?:import\\s+(?:\\*\\s*as\\s+)?|const\\s+)(\\w+)\\s*(?:from\\s*|=[^;\\n]{0,60}?import\\s*\\(\\s*)[\"']([^\"']+)[\"']");
  private static final Pattern MENU = Pattern.compile("(?:title|label|name|text|menuNm|menuName)\\s*[:=]\\s*\\{?\\s*[\"'`]([^\"'`]*[가-힣][^\"'`]*)[\"'`]");
  private static final Pattern LAZY = Pattern.compile("import\\(\\s*(?:/\\*.*?\\*/\\s*)?[\"']([^\"']+)[\"']");
  private static final Pattern ELEMENT = Pattern.compile("(?:component|element|Component)\\s*[:=]\\s*\\{?\\s*<?\\s*(\\w+)");

  private static void routes(Path file, Map<String, String> out) {
    String text;
    try {
      text = AiSource.read(file);
    }
    catch (IOException e) {
      return;
    }
    if (!text.matches("(?s).*\\bpath\\s*[:=].*")) return;
    Matcher m = ROUTED.matcher(text);
    while (m.find()) out.merge(key(file.getParent().resolve(m.group(2).replaceFirst("^@/", ""))), m.group(1).strip(), (a, b) -> a + " " + b);
    // 주석 대신 meta.title · label 로 적은 라우터.
    Map<String, String> files = new HashMap<>();
    Matcher i = COMPONENT.matcher(text);
    while (i.find()) files.put(i.group(1), i.group(2));
    for (String route : text.split("(?=\\bpath\\s*[:=])")) {
      if (!route.startsWith("path")) continue;
      String one = route.length() > ROUTE ? route.substring(0, ROUTE) : route;
      Matcher t = MENU.matcher(one);
      if (!t.find()) continue;
      Matcher c = LAZY.matcher(one);
      Matcher e = ELEMENT.matcher(one);
      String to = c.find() ? c.group(1) : e.find() ? files.get(e.group(1)) : null;
      if (to != null) for (String end : to.matches(".*\\.\\w+$") ? List.of("") : List.of(".vue", ".tsx", ".jsx", ".js", ".ts", "/index.vue", "/index.tsx")) out.merge(key(file.getParent().resolve(to.replaceFirst("^@/", "") + end)), t.group(1), (a, b) -> a + " " + b);
    }
  }

  /** 화면이 가져다 쓰는 파일은 그 화면의 일부다. */
  private static void imports(Path file, String text, String title, Map<String, String> out) {
    Matcher m = IMPORTED.matcher(text);
    while (m.find()) {
      if (m.group(1) == null) continue;
      Path to = m.group(1).startsWith(".") ? file.getParent().resolve(m.group(1)).normalize() : Path.of(m.group(1).replaceFirst("^@/", ""));
      String name = m.group(2);
      for (String one : name.matches(".*\\.(?:vue|jsx?|tsx?)") ? List.of(name) : List.of(name + ".js", name + ".ts", name + ".tsx")) {
        out.merge(key(to.resolve(one)), title, (a, b) -> a.length() > LABEL ? a : a + " " + b);
      }
    }
  }

  /** 별칭 경로(@/…)와 실제 경로가 만나게 폴더 하나와 파일 이름으로 부른다. */
  private static String key(Path file) { return (file.getParent() == null ? "" : file.getParent().getFileName()) + "/" + file.getFileName(); }
}
