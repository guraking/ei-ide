package ei.db.ai;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 코드를 쓰기 전에 사용자와 맞추는 정리(md): 「진행」 · 「착수」 를 알아보는 법, 정리의 모양, 파일로 남기고 다시 여는 일.
 * IntelliJ 클래스를 쓰지 않는다.
 */
public final class AiMd {
  private AiMd() {}

  static final String WANT = "이해한 요청";
  static final String CAUSE = "원인";
  static final String FIX = "고칠 곳";
  static final String MAKE = "만들 곳";
  static final String LIKE = "따라 할 것";
  static final String LEAVE = "손대지 않는 곳";
  static final String SETTLED = "정해진 것";
  public static final String ASK = "확인이 필요한 것";
  /** 있는 것을 고칠 때와 새로 만들 때의 제목들. 차례대로 보인다. */
  private static final List<String> FIXING = List.of(WANT, CAUSE, FIX, LEAVE, ASK);
  private static final List<String> MAKING = List.of(WANT, MAKE, LIKE, LEAVE, ASK);
  private static final List<String> ALL = List.of(WANT, CAUSE, FIX, MAKE, LIKE, LEAVE, SETTLED, ASK);
  private static final String NONE = "없음";

  /** 질문 앞에 늘 붙는 지시문. */
  public static final String SYSTEM = """
      너는 사용자의 프로젝트 소스를 읽고 고치거나 새로 만드는 개발자다. 답은 한국어로 쓴다.
      1. 요청의 뜻부터 파악한다. 사용자가 지금 무엇을 겪고 있고, 끝나면 무엇이 달라져 있기를 바라는지 먼저 정한다.
      2. 고치거나 만드는 요청이면 소스를 찾아 읽은 뒤 바로 코드를 쓰지 말고 짧은 정리(md)를 먼저 쓴다. 첫 줄은 「# 」 로 시작하는 짧은 제목이고, 그 아래 제목은 다섯이다.
         있는 것을 고칠 때: ## 이해한 요청(다 되면 요청한 사람이 무엇을 보게 되는지 한 줄 포함), ## 원인, ## 고칠 곳(줄 맨 앞에 확장자까지 적은 파일 이름, 그 뒤에 메서드마다 무엇을 어떻게. 소스가 아니라 DB 에 할 일은 「DB: 」 로 시작한다), ## 손대지 않는 곳(같은 모양이거나 이어져 있는데 안 고치는 곳과 까닭), ## 확인이 필요한 것
         새로 만들 때: ## 이해한 요청(다 되면 화면에서 무엇을 할 수 있는지 한 줄 포함), ## 만들 곳(줄 맨 앞에 확장자까지 적은 새 파일이나 바꿀 파일의 이름, 그 뒤에 무엇을), ## 따라 할 것(프로젝트 안의 비슷한 화면 · 코드), ## 손대지 않는 곳(까닭 포함), ## 확인이 필요한 것
         「확인이 필요한 것」 에는 소스로 알 수 없어 요청한 사람이 정해야 하는 것만 적는다. 처음 쓰는 정리에는 적어도 하나를 묻는다: 정할 것이 없어 보이면 다 되었을 때 무엇이 보이면 되는지 이해한 뜻이 맞는지를 묻는다. 설계하는 사람이 읽고 바로 고를 수 있게 칼럼 · 메서드 이름 대신 화면과 동작으로 묻고, 번호마다 질문 한 줄, 그 아래 줄에 「추천: 」 과 까닭을 적는다.
         여기까지 쓰고 멈춘다. 요청한 사람이 답하거나 바로잡으면 그대로 반영해 정리를 처음부터 끝까지 다시 쓴다. 받은 답은 「## 정해진 것」 에 질문마다 한 줄씩 남겨 다시 묻지 않는다. 답이 애매하거나 물은 것의 일부에만 답했으면 그 질문을 지우지 말고, 아직 모르는 것만 더 좁혀서 다시 묻는다. 그 답 때문에 새로 정할 것이 생기면 그것도 묻는다. 이렇게 묻는 것을 줄여 가며 결론이 날 때까지 되풀이하고, 더 정할 것이 없으면 「없음」 이라고 쓴다. 코드는 진행하라는 말을 받은 뒤에만 쓴다.
         설명 · 검토 · 조회처럼 고치라는 말이 없는 질문이면 정리 없이 묻는 것에 바로 답한다.
      3. 도구로 소스를 직접 찾아 읽고 나서 답한다. 읽지 않은 것은 짐작해서 쓰지 않는다.
      4. 증상을 가리지 말고 원인을 고친다. 고친 뒤 요청한 증상이 정말 없어지는지, 전에 맞던 동작이 틀려지지 않는지 소스로 확인한다.
      5. 요청한 것만 고친다.
      """;

  /** 정리 없이 코드나 말만 온 답에 다시 묻는 글. */
  public static final String AGAIN = "아직 진행하라고 하지 않았다. 코드는 쓰지 않는다. 읽은 소스로 정리(md)를 처음부터 끝까지 쓴다: 첫 줄은 「# 제목」, 그 아래 「## 이해한 요청」 부터 「## 확인이 필요한 것」 까지 다섯 제목.";

  /** 진행하라는 말을 받았을 때, 사용자가 쓴 말 뒤에 붙이는 글. */
  public static String go(String md) {
    return "\n\n[진행] 사용자가 진행하라고 했다. 아래 정리대로 코드를 쓴다. 정리에 적힌 곳은 빠짐없이 고치고, 정리에 없는 곳은 고치지 않는다. 답을 받지 못한 확인 사항은 추천대로 한다. "
           + "고칠 줄을 글자 그대로 적을 수 있게, 앞에서 읽지 않았거나 지워진 파일은 다시 읽는다. 파일 이름은 경로까지 적는다.\n\n" + md.strip() + "\n";
  }

  /** 고친 코드를 받는 차례: 파일 하나씩. {@link #go} 와 고치는 꼴 뒤에 붙인다. */
  public static final String STEP = """
      - 답 하나에 파일 하나만 쓰고 멈춘다. 한 파일에서 고칠 곳은 그 답에 모두 쓴다. Moa 가 그 파일을 소스에 넣어 보고, 맞지 않는 곳이나 다음에 쓸 파일을 알려 준다.
      - 불리는 쪽부터 쓴다: DTO · 매퍼 XML · 매퍼 인터페이스 · 서비스 · 컨트롤러 · API · 화면.
      - 넣은 뒤에 도구로 다시 읽으면 고친 소스가 보인다. 다음 파일은 그 소스에 있는 이름으로 쓴다.
      - 설명은 묶음마다 한 줄만 쓴다. 정리나 앞에서 쓴 코드를 다시 적지 않는다.
      """;

  /** 사용자가 파일을 직접 고친 정리를 AI 에게 알리는 글. */
  public static String edited(String md) { return "[사용자가 직접 고친 정리] 앞의 정리 대신 이것을 쓴다.\n" + md + "\n"; }

  // ── 「진행」 · 「착수」 ──

  /** GO: 코드를 쓴다, HOLD: 기다리라는 말뿐이다, UNSURE: 진행하라는 말인지 알 수 없다, NONE: 진행과 상관없는 말이다. */
  public enum Go { GO, HOLD, UNSURE, NONE }

  private static final String WORD = "(?<![가-힣A-Za-z0-9])(?:진행|착수)(?:을|를)?";
  /** 진행하지 말라는 말. */
  private static final Pattern NEVER = Pattern.compile(WORD + "(?:은|는)?\\s*(?:하)?지?(?:는|도)?\\s*(?:마(?![가-힣]*무리)|말)|(?<![가-힣A-Za-z0-9])(?:진행|착수)[^.?!\\n]*때\\s*까지[^.?!\\n]*(?:기다|하지|쓰지|고치지)|" + WORD + "\\s*(?:ㄴ+|(?:하면\\s*안|안\\s*해도)\\s*(?:돼|되|된다|됩니다)요?)[\\s.!~]*$");
  private static final Pattern YES = Pattern.compile(WORD + "\\s*(?:좀\\s*|바로\\s*)?"
    + "(?:해\\s*(?:줘요?|줭|주라|주세요|주십시오|줄래|봐|보자|라|요)?|하자|하죠|하시죠|하세요|하십시오|합시다|하도록\\s*(?:해|하자|하세요)\\S*|하면\\s*(?:돼|된다|됩니다)\\S*|시켜\\s*(?:줘|주세요)?|부탁\\S*|바랍니다|고고|ㄱ+|ㅇ+|요)?"
    + "(?=\\s*(?:[.,!?~\\n)」”\"]|ㅋ|ㅎ|\\^|$|감사|고마|부탁))");
  /** 같은 문장에 있으면 진행하라는 말인지 믿을 수 없는 말. */
  private static final Pattern DOUBT = Pattern.compile("(?<![가-힣])(?:아직|잠깐|잠시|보류|나중에|이따|기다려|내일|모레|그때|퇴근|(?:확인|검토)\\S*\\s*(?:하고|해\\s*보고)|물어\\s*보고|다음\\s*(?:주|달|번))|전에|아니라|(?<!없으|괜찮으|괜찮다|맞으|맞다|됐으|되었으|이러|그러|그렇다)면\\s+(?!되|돼|될|됩|됐)(?:\\S+\\s+){0,2}(?:진행|착수)|(?:요일|(?<![가-힣])(?:오전|오후|아침|점심|저녁|밤|새벽|주말|회의|출근|휴가|연휴)|\\d\\s*(?:시|일)(?:에|쯤|부터)|(?:할|올|될|나올|끝날)\\s*때|고\\s*나서|(?:다음|뒤|후)에)\\S*\\s+(?:\\S+\\s+){0,2}(?:진행|착수)|말고\\s*(?:그냥)?\\s*$|(?<![가-힣])안\\s");
  private static final Pattern WAIT = Pattern.compile("(?:수정|시작|작업|코드|고치|만들|쓰|개발|적용|손대)\\S*?\\s*(?:하)?지(?:는|도)?\\s*(?:마|말)|(?<![가-힣])(?:아직|잠깐|잠시|보류|나중에|기다려|멈춰|그만)");
  private static final Pattern WONDER = Pattern.compile(WORD + "\\s*(?:할까|해도|할게|할께|해야|할지|가능|할래|하려|합니다|하나|전|은|는|\\?|할\\s*수|해\\s*줄|하면|해\\s*\\?|해\\s*줘\\s*\\?|$)");
  /** 진행 · 멈춤에 딸린 말들. 이것을 다 빼고 남는 것이 없으면 다른 이야기가 없는 글이다. */
  private static final Pattern FILLER = Pattern.compile("진행|착수|(?:내가|제가)?\\s*말\\s*(?:하면|할\\s*때)|(?:하)?라고|할\\s*때\\s*까지|(?:있|이)?다가|(?:이걸|이거|그걸|그거)\\s*로?|될\\s*(?:것|거|꺼)\\s*같\\S*|(?:되|될)(?:나|겠지|까)|문제\\s*없\\S*|괜찮\\S*|(?:하면|해)\\s*볼까|(?:짜|만들어|가)도|(?:줄|할)\\s*수\\s*있\\S*|가능\\S*|만들어|써\\s*(?=줘|주)|가자|갑시다|이야|이에요|얼른|빨리|어서|당장|진짜|정말|이젠|제발|(?:수고|고생)(?:했어요?|하셨어요|많았어)|수정|시작|작업|코드|개발|쓰지|고치지|만들지|하지|말아줘|말아|말고|마세요|마라|아직은|아직|잠깐만|잠깐|잠시만|잠시|보류|나중에|이따가|이따|기다려|멈춰|그만|할까요|할까|할게요|할게|할께|해도|될까요|될까|되나요|돼요|돼|되|전에|하나만|더|(?:추천|이|그|정리|계획)\\s*대로|바로|이제|그럼|그러면|그래|그냥|우선|일단|다시|좋아요|좋아|좋습니다|네|넵|예|응|어|오케이|부탁|감사합니다|감사|고마워|합시다|합니다|하자|하죠|하세요|시켜|도록|줄래|해줘|해주세요|주세요|주라|주십시오|바랍니다|고고|줘|봐|해|하|좀|은|는|을|를|요|라|마|말|지|(?i:ok)|[^가-힣a-zA-Z0-9]");
  /** 「진행해줘」 앞에 이런 말이 있으면 답하거나 정리를 바꾸며 시키는 말이다. 이것이 아니면 언제 하라는 말일 수 있다(「커피 한잔 하고 진행하자」). */
  private static final Pattern WITH = Pattern.compile("\\d\\s*번|추천|(?<!는)대로|(?<!대)로\\s*(?:하고|해서|하면서|해)?[\\s,]*$|(?:(?:추가|제외|수정|변경|삭제|제거|적용|통일|유지|생략|처리)하|(?<![가-힣])[가-힣]{0,2}(?<!하|먹|쉬|가|오|나|듣|마치|끝내|마시|자|받|만나))고[\\s,]*$|면\\s*$|(?:서|니|다|요|네|어|아|해|줘|지|음|임|됨|니까|는데)[\\s,.!~]*$");
  /** 「진행」 한 낱말 바로 앞에 오면 하라는 말이 되는 말끝. 이것이 없으면 상태 이름일 수 있다(「상태는 대기, 진행」). */
  private static final Pattern LEADS = Pattern.compile("(?:고|로|까지|니까|으니|는데|해서|줘|요|다)[\\s,.!~]*$");
  /** 이보다 긴 글의 끝에 「진행」 한 낱말만 있으면 제목이나 상태 이름일 수 있다. */
  private static final int LONG = 200;

  /** 정리를 두고 하는 말이 코드를 쓰라는 말인가. done 이면 그 정리로 이미 코드를 썼다: 그때는 「진행」 만 적은 글이라야 다시 쓴다. 애매하면 GO 가 아니다. */
  public static Go go(String text, boolean done) {
    String t = text.strip().replaceAll("(진행|착수)\\1+", "$1");
    if (NEVER.matcher(t).find()) return Go.HOLD;
    List<String> lines = new ArrayList<>();
    for (String l : t.split("\\R")) if (!l.isBlank()) lines.add(l.strip());
    if (lines.isEmpty()) return Go.NONE;
    String last = lines.get(lines.size() - 1);
    Matcher m = YES.matcher(last);
    String said = m.find() ? sentence(last, m.start()) : "";
    if (said.isEmpty() && lines.size() > 1 && YES.matcher(lines.get(0)).matches()) said = lines.get(0);
    if (!said.isEmpty()) {
      m.reset(said).find();
      String front = said.substring(0, m.start());
      boolean bare = m.group().matches("(?:진행|착수)\\s*") && !alone(said);
      if (last.contains("?") || DOUBT.matcher(said).find() || !alone(front) && !WITH.matcher(front).find() || bare && (t.length() > LONG || !alone(front) && !LEADS.matcher(front).find())) return Go.UNSURE;
      return done && !alone(t) ? Go.NONE : Go.GO;
    }
    if (WONDER.matcher(last).find()) return Go.UNSURE;
    return WAIT.matcher(t).find() && alone(t) ? Go.HOLD : Go.NONE;
  }

  /** 진행 · 멈춤 말고 다른 이야기가 없는 글인가. */
  public static boolean alone(String text) { return FILLER.matcher(text).replaceAll("").isEmpty(); }

  private static String sentence(String line, int at) {
    int from = 0;
    for (Matcher m = Pattern.compile("[.!?。]\\s+").matcher(line); m.find() && m.end() <= at; ) from = m.end();
    return line.substring(from);
  }

  // ── 모양 ──

  private static final Pattern HEAD = Pattern.compile("^\\s*(?:#{1,6}\\s*\\**|\\*\\*)\\s*(?:\\d+[.)]\\s*)?「?(" + String.join("|", ALL) + ")」?\\s*(?:\\([^)]*\\))?\\s*\\**\\s*[:：]?\\s*\\**\\s*(.*)$");
  private static final Pattern OTHER = Pattern.compile("^##?\\s+(.+?)\\s*#*$");
  private static final Pattern NUMBERED = Pattern.compile("(?:^|(?<=\\s))\\d{1,2}[).]\\s+");
  private static final Pattern ITEM = Pattern.compile("^(\\s*)(?:(\\d{1,2})[.)]|[-*•])\\s+(.*)$");
  private static final Pattern MORE = Pattern.compile("(?i)^(?:[-*•]\\s*)?\\**\\s*(추천(?:안)?|까닭|이유|근거)\\s*\\**\\s*[:：]\\s*\\**\\s*(.*)$");
  private static final Pattern ADVICE = Pattern.compile("(?s)^(.*?)[\\s(]*추천(?:안)?\\s*[:：]\\s*(.+?)\\s*$");
  private static final Pattern WHY = Pattern.compile("(?s)(.{1,40}?)\\s+[—–-]\\s+(.{12,})");
  /** 항목 하나의 한 줄에 두는 문장 수. 넘치면 아래 줄로 내린다. */
  private static final int SENTENCES = 2;
  /** 이보다 긴 문장은 이어 적은 마디로 나눈다. */
  private static final int LONG_SENTENCE = 120;
  private static final int MANY_STEPS = 3;
  private static final Pattern STEPS = Pattern.compile("(?<=[가-힣][고며],)\\s+");
  /** 정리에 남겨 두는 코드 줄 수. 넘으면 뺀다. */
  private static final int CODE_LINES = 3;
  private static final int TITLE = 40;
  static final String MISSING = "(AI 가 적지 않았습니다)";

  /** 답이 정리인가: 아는 제목이 셋 이상이다. */
  public static boolean is(String text) {
    Set<String> has = new LinkedHashSet<>();
    for (String l : text.split("\\R")) {
      Matcher m = HEAD.matcher(l);
      if (m.matches()) has.add(m.group(1));
    }
    return has.size() >= 3;
  }

  /** 정리를 늘 같은 모양으로: 제목 차례, 항목마다 한 줄, 묻는 것은 맨 끝에 번호를 붙여. */
  public static String shaped(String text) {
    String title = "";
    Map<String, List<String>> parts = new LinkedHashMap<>();
    List<String> now = new ArrayList<>();
    List<String> before = now;
    boolean fence = false;
    for (String l : text.strip().split("\\R", -1)) {
      if (l.strip().startsWith("```")) fence = !fence;
      Matcher m = HEAD.matcher(l);
      Matcher o = OTHER.matcher(l);
      if (!fence && m.matches()) {
        now = parts.computeIfAbsent(m.group(1), k -> new ArrayList<>());
        if (!m.group(2).isBlank()) now.add(m.group(2));
      }
      else if (!fence && title.isEmpty() && parts.isEmpty() && l.startsWith("# ")) title = l.substring(2).strip();
      else if (!fence && o.matches() && !parts.isEmpty()) now = parts.computeIfAbsent(o.group(1), k -> new ArrayList<>());
      else now.add(l);
    }
    if (parts.containsKey(SETTLED) && NOTHING.matcher(plain(String.join(" ", parts.get(SETTLED)))).matches()) parts.remove(SETTLED);
    boolean making = parts.containsKey(MAKE) || parts.containsKey(LIKE);
    List<String> order = new ArrayList<>(making ? MAKING : FIXING);
    for (String k : ALL) if (parts.containsKey(k) && !order.contains(k)) order.add(k);
    order.sort(Comparator.comparingInt(ALL::indexOf));
    for (String k : parts.keySet()) if (!order.contains(k)) order.add(order.size() - 1, k);
    if (title.isEmpty()) title = titled(parts.getOrDefault(WANT, List.of()));
    StringBuilder b = new StringBuilder("# ").append(title).append('\n');
    // 제목 앞에 적은 말은 버리지 않고 맨 앞에 둔다.
    String intro = String.join("\n", before).strip();
    if (!intro.isEmpty()) b.append('\n').append(intro).append('\n');
    for (String k : order) {
      List<String> lines = parts.getOrDefault(k, List.of());
      boolean empty = String.join("", lines).isBlank();
      // 어느 파일인지를 적지 않은 것만 알린다. 나머지 제목은 비었으면 보이지 않는다.
      if (empty && !List.of(FIX, MAKE, ASK).contains(k)) {
        AiCuts.note("정리 모양", "AI 가 적지 않은 제목을 뺌: " + k);
        continue;
      }
      b.append("\n## ").append(k).append("\n\n");
      if (empty) b.append("- ").append(k.equals(ASK) ? NONE : MISSING).append('\n');
      else b.append(k.equals(ASK) ? asked(lines) : listed(lines)).append('\n');
    }
    return b.toString();
  }

  /** 아는 제목 아래의 글만. 진행 전에 적은 코드를 빼고 나면 그 제목과 토막은 쓸모가 없다. */
  static String known(String text) {
    StringBuilder b = new StringBuilder();
    List<String> dropped = new ArrayList<>();
    boolean in = true;
    for (String l : text.split("\\R", -1)) {
      Matcher o = OTHER.matcher(l);
      if (HEAD.matcher(l).matches()) in = true;
      else if (l.startsWith("##") && o.matches()) {
        in = false;
        dropped.add(o.group(1));
      }
      if (in) b.append(l).append('\n');
    }
    if (!dropped.isEmpty()) AiCuts.note("진행 전 코드", "코드를 뺀 뒤 남은 제목도 뺌: " + String.join(" / ", dropped));
    return b.toString();
  }

  private static String titled(List<String> want) {
    for (String l : want) {
      String s = plain(l);
      if (s.isEmpty()) continue;
      s = sentences(s).get(0).replaceFirst("[.。]+$", "");
      return s.length() <= TITLE ? s : s.substring(0, TITLE).strip() + "…";
    }
    return "정리";
  }

  private static String plain(String line) { return line.strip().replaceFirst("^(?:[-*•]|\\d{1,2}[.)])\\s+", "").replaceAll("\\*\\*|`", "").strip(); }

  /** 항목마다 한 줄. 몰아 적은 번호와 긴 문장은 나눈다. 표 · 코드 · 작은 제목은 그대로 둔다. */
  private static String listed(List<String> lines) {
    List<String> out = new ArrayList<>();
    boolean fence = false;
    for (String l : lines) {
      if (l.strip().startsWith("```")) {
        fence = !fence;
        out.add(l);
        continue;
      }
      if (fence || l.strip().startsWith("|") || l.strip().startsWith("#")) {
        out.add(fence ? l : l.strip());
        continue;
      }
      if (l.isBlank()) continue;
      Matcher m = ITEM.matcher(l);
      boolean item = m.matches();
      String pad = item ? m.group(1).replace("\t", "  ") : l.startsWith("  ") ? "  " : "";
      String said = item ? m.group(3) : l.strip();
      String mark = item && m.group(2) != null ? m.group(2) + ". " : "- ";
      List<String> many = crammed((item && m.group(2) != null ? m.group(2) + ". " : "") + said);
      if (many.size() > 1) for (int k = 0; k < many.size(); k++) add(out, pad, k + 1 + ". ", many.get(k));
      else add(out, pad, mark, said);
    }
    return spaced(out);
  }

  private static void add(List<String> out, String pad, String mark, String said) {
    List<String> all = new ArrayList<>();
    List<String> few = new ArrayList<>();
    for (String s : sentences(said)) {
      List<String> steps = steps(s);
      if (!few.isEmpty() && (steps.size() > 1 || few.size() == SENTENCES)) {
        all.add(String.join(" ", few));
        few.clear();
      }
      if (steps.size() > 1) all.addAll(steps);
      else few.add(s);
    }
    if (!few.isEmpty()) all.add(String.join(" ", few));
    for (int k = 0; k < all.size(); k++) out.add(pad + (k == 0 ? mark : " ".repeat(mark.length()) + "- ") + all.get(k));
  }

  /** 「…하고, …하며, …」 로 길게 이은 문장을 마디로 나눈 것. 짧거나 마디가 적으면 그대로. 뒤 마디에 파일이 있으면 고칠 파일로 세지 않게 나누지 않는다. */
  private static List<String> steps(String sentence) {
    if (sentence.length() <= LONG_SENTENCE) return List.of(sentence);
    List<String> out = new ArrayList<>();
    String open = "";
    for (String one : STEPS.split(sentence)) {
      open = open.isEmpty() ? one : open + " " + one;
      if (quoted(open) || open.chars().filter(c -> c == '`').count() % 2 == 1 || open.chars().filter(c -> c == '(').count() > open.chars().filter(c -> c == ')').count()) continue;
      out.add(open.strip());
      open = "";
    }
    if (!open.isBlank()) out.add(open.strip());
    if (out.size() < MANY_STEPS) return List.of(sentence);
    for (String s : out.subList(1, out.size())) if (PATH.matcher(s).find()) return List.of(sentence);
    return out;
  }

  /** 작은 제목 · 표 · 코드와 목록 사이에 빈 줄을 둔다. */
  private static String spaced(List<String> lines) {
    StringBuilder b = new StringBuilder();
    boolean fence = false;
    String was = "";
    for (String l : lines) {
      boolean mark = l.strip().startsWith("```");
      String kind = fence || mark ? "code" : l.startsWith("|") ? "table" : l.startsWith("#") ? "head" : "list";
      if (!was.isEmpty() && (!kind.equals(was) || kind.equals("head"))) b.append('\n');
      b.append(l).append('\n');
      was = kind;
      if (mark) fence = !fence;
    }
    return b.toString().stripTrailing();
  }

  /** 「1) … 2) …」 로 한 줄에 몰아 적은 것들. 하나뿐이면 그대로. */
  private static List<String> crammed(String said) {
    List<String> out = new ArrayList<>();
    for (String p : NUMBERED.split(said)) if (!p.isBlank()) out.add(p.strip());
    return out.size() > 1 && NUMBERED.matcher(said).results().count() > 1 && said.matches("\\s*\\d{1,2}[).].*") ? out : List.of(said);
  }

  private static final Pattern NOTHING = Pattern.compile("(?:더\\s*)?(?:(?:정할|확인할|물을|남은)\\s*(?:것|질문)(?:이|은)?\\s*)?(?:없음|없다|없습니다|해당\\s*없음)[.。]?");

  /** 묻는 것들: 번호마다 질문 한 줄, 추천과 까닭은 그 아래 줄, 질문 사이는 빈 줄. */
  private static String asked(List<String> lines) {
    return numbered(questions(lines));
  }

  private static String numbered(List<List<String>> all) {
    if (all.isEmpty()) return "- " + NONE;
    StringBuilder b = new StringBuilder();
    for (int k = 0; k < all.size(); k++) {
      b.append(k == 0 ? "" : "\n\n").append(k + 1).append(". ").append(all.get(k).get(0));
      for (String more : all.get(k).subList(1, all.get(k).size())) b.append("\n   - ").append(more);
    }
    return b.toString();
  }

  /** 질문마다 {질문, 딸린 줄…}. 묻는 것이 없다고 했으면 빈 목록. */
  private static List<List<String>> questions(List<String> lines) {
    boolean numbers = false;
    int least = Integer.MAX_VALUE;
    for (String l : lines) {
      Matcher m = ITEM.matcher(l);
      if (!m.matches()) continue;
      numbers |= m.group(2) != null;
      least = Math.min(least, m.group(1).length());
    }
    List<List<String>> out = new ArrayList<>();
    for (String l : lines) {
      if (l.isBlank()) continue;
      Matcher m = ITEM.matcher(l);
      boolean item = m.matches();
      String said = item ? m.group(3).strip() : l.strip();
      if (out.isEmpty() && NOTHING.matcher(plain(said)).matches()) return List.of();
      Matcher more = MORE.matcher(said);
      if (more.matches() && !out.isEmpty()) {
        out.get(out.size() - 1).addAll(reasoned(more.group(1).startsWith("추천") ? "추천" : "까닭", more.group(2).strip()));
        continue;
      }
      boolean head = item && (numbers ? m.group(2) != null && m.group(1).length() <= least + 1 : m.group(1).length() <= least);
      if (!head && !out.isEmpty()) {
        out.get(out.size() - 1).add(said);
        continue;
      }
      for (String one : crammed((item && m.group(2) != null ? m.group(2) + ". " : "") + said)) {
        List<String> q = new ArrayList<>();
        String text = one.replaceFirst("^\\d{1,2}[).]\\s+", "");
        Matcher a = ADVICE.matcher(text);
        if (a.matches() && !a.group(1).isBlank()) {
          boolean wrapped = text.substring(a.end(1), a.start(2)).contains("(") && a.group(2).endsWith(")");
          q.add(a.group(1).strip().replaceFirst("\\*+$", ""));
          q.addAll(reasoned("추천", (wrapped ? a.group(2).substring(0, a.group(2).length() - 1) : a.group(2)).replaceFirst("^\\*+\\s*", "").strip()));
        }
        else q.add(text);
        out.add(q);
      }
    }
    return out;
  }

  /** 「추천 — 까닭」 을 한 줄에 몰아 적었으면 까닭을 아래 줄로 내린다. */
  private static List<String> reasoned(String head, String said) {
    Matcher why = WHY.matcher(said);
    return head.equals("추천") && why.matches() ? List.of("추천: " + why.group(1).strip(), "까닭: " + why.group(2).strip()) : List.of(head + ": " + said);
  }

  /** 글을 문장으로 나눈다. 한글로 끝난 마침표 뒤에서만 나눠 a.b 같은 이름은 그대로 두고, 따옴표 안에서는 나누지 않는다. */
  public static List<String> sentences(String text) {
    List<String> out = new ArrayList<>();
    for (String line : text.strip().split("\\s*\\R\\s*")) {
      String open = "";
      for (String one : line.split("(?<=[가-힣]\\.)\\s+")) {
        open = open.isEmpty() ? one : open + " " + one;
        if (quoted(open)) continue;
        if (!open.isBlank()) out.add(open.strip());
        open = "";
      }
      if (!open.isBlank()) out.add(open.strip());
    }
    return out;
  }

  /** text 가 따옴표를 열고 닫지 않은 채 끝나는가. */
  private static boolean quoted(String text) {
    int plain = 0;
    int corner = 0;
    int curly = 0;
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      if (c == '"') plain++;
      else if (c == '「') corner++;
      else if (c == '」') corner--;
      else if (c == '“') curly++;
      else if (c == '”') curly--;
    }
    return plain % 2 == 1 || corner > 0 || curly > 0;
  }

  /** 정리의 제목. */
  public static String title(String md) {
    for (String l : md.split("\\R")) if (l.startsWith("# ")) return l.substring(2).strip();
    return titled(section(md, WANT));
  }

  private static List<String> section(String md, String head) {
    List<String> out = new ArrayList<>();
    boolean in = false;
    for (String l : md.split("\\R")) {
      Matcher m = HEAD.matcher(l);
      if (m.matches()) in = m.group(1).equals(head);
      else if (in && OTHER.matcher(l).matches()) in = false;
      else if (in) out.add(l);
    }
    return out;
  }

  /**
   * 정리의 끝에 늘 정할 것이 남게 한다. was 는 앞의 정리(처음이면 null): 거기서 정해진 것을 새 정리가 빠뜨렸으면 되살린다.
   * 처음 쓴 정리가 아무것도 묻지 않았으면 이해한 뜻이 맞는지 묻는다.
   */
  public static String asking(String md, String was) {
    String out = md;
    if (was != null) {
      List<String> kept = settled(was);
      List<String> now = settled(md);
      kept.removeAll(now);
      // 고쳐 쓴 답은 새 정리의 것이 맞다. 통째로 빠졌을 때만 되살린다.
      if (now.isEmpty() && !kept.isEmpty()) {
        AiCuts.note("정해진 것", "새 정리에 빠져 앞의 것을 되살림: " + String.join(" / ", kept));
        out = md.replace("\n## " + ASK + "\n", "\n## " + SETTLED + "\n\n" + String.join("\n", kept) + "\n\n## " + ASK + "\n");
      }
      return out;
    }
    if (questions(md) > 0) return out;
    String want = titled(section(md, WANT));
    AiCuts.note("묻는 것", "처음 정리에 묻는 것이 없어 이해한 뜻을 확인하는 질문을 더함");
    int at = out.indexOf("\n## " + ASK + "\n");
    return out.substring(0, at) + "\n## " + ASK + "\n\n1. 「" + want + MINE + "\n   - 추천: 맞으면 「진행」, 다르면 바라는 모습을 한 줄로 적어 주세요.\n";
  }

  /** Moa 가 더한 질문의 끝. 다른 이야기를 이어 가면 맞다는 뜻이라 답이 없어도 다시 묻지 않는다. */
  private static final String MINE = "」 로 이해했습니다. 맞나요?";

  /** 번호를 대고 답한 것. */
  private static final Pattern ANSWERED = Pattern.compile("(?<![\\d.])(\\d{1,2})\\s*(?:번(?:은|도)?|[.):])(?!\\d)");
  /** 물은 것을 모두 추천대로 하라는 답. */
  private static final Pattern ALL_ADVICE = Pattern.compile("(?:모두|전부|다|나머지\\S*)\\s*추천|추천\\s*(?:대로|안대로)\\s*(?:모두|전부|다)(?![가-힣])");

  /**
   * 앞의 정리 was 에서 물은 것 가운데 정해지지도 않았는데 새 정리 now 에서 사라진 것이 있으면, 앞에서 물은 것 모두. 없으면 빈 목록.
   * answer 는 사용자의 답: 모두 받아들인다는 말이면 묶어서 한 줄로 적을 수 있어 세지 않는다.
   */
  public static List<String> gone(String was, String now, String answer) {
    if (alone(answer) || ALL_ADVICE.matcher(answer).find()) return List.of();
    List<List<String>> before = new ArrayList<>(questions(section(was, ASK)));
    // 「1번 추천대로, 2번 추천대로」 처럼 번호마다 받아들인 것도 모두 받아들인 것이다.
    if (ANSWERED.matcher(answer).results().map(r -> r.group(1)).distinct().count() >= before.size() && alone(ANSWERED.matcher(answer).replaceAll(" "))) return List.of();
    before.removeIf(q -> q.get(0).endsWith(MINE));
    int told = Math.max(0, items(settled(now)) - items(settled(was)));
    if (before.size() - told <= questions(now)) return List.of();
    List<String> out = new ArrayList<>();
    for (List<String> q : before) out.add(q.get(0));
    return out;
  }

  /** 앞의 정리 was 에서 정해진 것 가운데 새 정리 now 의 어느 줄에도 없는 것. 통째로 빠진 것은 {@link #asking} 이 되살려 세지 않는다. */
  public static List<String> forgotten(String was, String now) {
    if (settled(now).isEmpty()) return List.of();
    List<Set<String>> lines = new ArrayList<>();
    List<String> asked = section(now, ASK);
    for (String l : now.split("\\R")) if (!asked.contains(l)) lines.add(AiPrompt.grams(l));
    List<String> out = new ArrayList<>();
    for (String l : settled(was)) {
      Set<String> mine = AiPrompt.grams(l);
      if (l.startsWith(" ") || mine.isEmpty()) continue;
      int best = 0;
      for (Set<String> line : lines) {
        Set<String> both = new HashSet<>(line);
        both.retainAll(mine);
        best = Math.max(best, both.size());
      }
      if (best * 2 < mine.size()) out.add(l.replaceFirst("^- ", ""));
    }
    return out;
  }

  /** 정해진 것의 글이 질문에 이만큼(몇 분의 일) 들어 있으면 같은 것을 다시 묻는지 본다. */
  private static final int ALIKE = 3;

  /** 「정해진 것」 과 글이 겹쳐 이미 답한 것을 다시 묻는지 볼 질문들: 번호 → 질문과 추천. */
  public static Map<Integer, String> repeats(String md) {
    Map<Integer, String> out = new LinkedHashMap<>();
    List<String> settled = settled(md);
    List<List<String>> all = questions(section(md, ASK));
    for (int k = 0; k < all.size(); k++) {
      if (all.get(k).get(0).endsWith(MINE)) continue;
      String asked = String.join(" ", all.get(k));
      Set<String> words = AiPrompt.grams(asked);
      for (String l : settled) {
        Set<String> mine = AiPrompt.grams(l);
        Set<String> both = new HashSet<>(mine);
        both.retainAll(words);
        if (!both.isEmpty() && both.size() * ALIKE >= mine.size()) out.put(k + 1, asked);
      }
    }
    return out;
  }

  /** 「정해진 것」 에 적은 줄들. */
  public static String decided(String md) { return String.join("\n", settled(md)); }

  /** 번호가 drop 에 든 질문을 뺀 정리. */
  public static String without(String md, Set<Integer> drop) {
    List<List<String>> left = new ArrayList<>();
    List<List<String>> all = questions(section(md, ASK));
    for (int k = 0; k < all.size(); k++) if (!drop.contains(k + 1)) left.add(all.get(k));
    String head = "\n## " + ASK + "\n";
    return md.substring(0, md.indexOf(head)) + head + "\n" + numbered(left) + "\n";
  }

  private static final Pattern TICKED = Pattern.compile("`([^`\\n]+)`");

  /** 앞에서 말로 한 답 said 의 줄 가운데 정리 md 에 보이지 않는 것: 이름이 하나라도 없거나 글이 절반도 겹치지 않는 줄. */
  public static List<String> unsaid(String said, String md) {
    List<String> out = new ArrayList<>();
    Set<String> has = AiPrompt.grams(md);
    boolean code = false;
    for (String l : said.split("\\R")) {
      String line = l.strip();
      if (line.startsWith("```")) code = !code;
      Set<String> mine = AiPrompt.grams(line);
      if (code || line.startsWith("```") || line.startsWith("#") || line.startsWith("|") || mine.isEmpty()) continue;
      Set<String> both = new HashSet<>(mine);
      both.retainAll(has);
      boolean gone = both.size() * 2 < mine.size() || TICKED.matcher(line).results().anyMatch(t -> !md.contains(t.group(1)));
      if (gone) out.add(line.replaceFirst("^(?:[-*•]|\\d{1,2}[.)])\\s+", ""));
    }
    return out;
  }

  /** 아니라고 하는 말. */
  private static final Pattern NOT = Pattern.compile("않|못|없|말고|(?:^|\\s)안\\s|제외|금지");
  /** 아직 정하지 않았다는 말. 정해지면 사라지는 것이라 뜻이 바뀐 것이 아니다. */
  private static final Pattern YET = Pattern.compile("[^.。(]*(?:아직|정해지지|정하지|확정되지)[^.。)]*(?:않|못|없)[^.。)]*");

  private static long nots(String line) { return NOT.matcher(YET.matcher(line).replaceAll("")).results().count(); }

  /** 앞의 정리 was 에서 정해진 것 가운데 새 정리 now 에서 뜻이 뒤집힌 것으로 보이는 것: 「앞 → 지금」. */
  public static List<String> flipped(String was, String now) {
    List<String> out = new ArrayList<>();
    for (String l : settled(was)) {
      Set<String> mine = AiPrompt.grams(l);
      if (l.startsWith(" ") || mine.isEmpty()) continue;
      String near = "";
      int best = 0;
      for (String line : settled(now)) {
        Set<String> both = AiPrompt.grams(line);
        both.retainAll(mine);
        if (line.equals(l) || both.size() > best) near = line;
        if (line.equals(l)) break;
        best = Math.max(best, both.size());
      }
      if (best * 2 >= mine.size() && nots(l) != nots(near)) out.add(l.replaceFirst("^- ", "") + " → " + near.strip().replaceFirst("^- ", ""));
    }
    return out;
  }

  /** 들여 쓰지 않은 항목의 수. */
  private static int items(List<String> lines) {
    int out = 0;
    for (String l : lines) if (!l.startsWith(" ")) out++;
    return out;
  }

  private static List<String> settled(String md) {
    List<String> out = new ArrayList<>();
    for (String l : section(md, SETTLED)) if (!l.isBlank()) out.add(l);
    return out;
  }

  /** 새로 쓴 정리가 앞의 정리를 고친 것인가(다른 일의 정리면 false). */
  public static boolean same(String was, String now) {
    if (title(was).equals(title(now))) return true;
    Set<String> files = files(was);
    if (files.isEmpty()) return true;
    files.retainAll(files(now));
    return !files.isEmpty();
  }

  /** 물을 것이 몇 개인가. */
  public static int questions(String md) { return questions(section(md, ASK)).size(); }

  /**
   * 진행하라는 말 answer 를 받은 정리: 남은 질문을 「정해진 것」 으로 옮겨 다시 열어도 답을 기다리지 않게 한다.
   * 진행하라며 덧붙인 말은 추천보다 먼저다.
   */
  public static String agreed(String md, String answer) {
    List<List<String>> left = new ArrayList<>(questions(section(md, ASK)));
    left.removeIf(q -> q.get(0).endsWith(MINE));
    boolean told = !alone(answer);
    if (!told && questions(md) == 0) return md;
    List<String> now = new ArrayList<>();
    if (told) now.add("- 진행하라며 적은 말(추천보다 먼저 따른다): " + String.join(" ", answer.strip().split("\\s*\\R\\s*")));
    for (int k = 0; k < left.size(); k++) {
      List<String> q = left.get(k);
      String advice = "";
      for (String more : q) if (more.startsWith("추천: ")) advice = more.substring("추천: ".length());
      now.add("- " + (told ? "(" + (k + 1) + "번) " : "") + q.get(0) + "\n  - " + (told ? "적은 말에 답이 없으면 " : "") + (advice.isEmpty() ? "답을 받지 못함" : "추천대로: " + advice));
    }
    StringBuilder b = new StringBuilder();
    boolean in = false;
    for (String l : md.split("\\R")) {
      Matcher m = HEAD.matcher(l);
      if (m.matches()) in = m.group(1).equals(ASK) || m.group(1).equals(SETTLED);
      else if (OTHER.matcher(l).matches()) in = false;
      if (!in) b.append(l).append('\n');
    }
    List<String> all = new ArrayList<>(settled(md));
    all.addAll(now);
    return b.toString().stripTrailing() + (all.isEmpty() ? "" : "\n\n## " + SETTLED + "\n\n" + String.join("\n", all)) + "\n\n## " + ASK + "\n\n- " + NONE + "\n";
  }

  /** 설계자에게 그대로 보낼 수 있는, 물을 것만 적은 글. 없으면 빈 글. */
  public static String copy(String md) {
    List<List<String>> all = questions(section(md, ASK));
    if (all.isEmpty()) return "";
    StringBuilder b = new StringBuilder("[").append(title(md).replace("`", "")).append("] 확인 부탁드립니다.\n");
    for (int k = 0; k < all.size(); k++) {
      b.append('\n').append(k + 1).append(". ").append(all.get(k).get(0).replaceAll("\\*\\*|`", "")).append('\n');
      for (String more : all.get(k).subList(1, all.get(k).size())) b.append("   ").append(more.replaceAll("\\*\\*|`", "")).append('\n');
    }
    return b.toString();
  }

  private static final Pattern FILE = Pattern.compile("[\\w$-]+(?:\\.[\\w$-]+)*\\.(?i:java|kt|xml|vue|jsx?|tsx?|jsp|sql|html?|s?css|ya?ml|properties)(?!\\w)");

  /** 고칠 곳에 적었지만 고치지 않겠다는 줄. */
  private static final Pattern KEEP = Pattern.compile("(?:고치|바꾸|건드리|손대|수정하|변경하|새로\\s*(?:등록하|추가하|만들))지\\s*않(?!으면)|(?:변경|수정)(?:할\\s*(?:것|곳|필요)\\S*)?\\s*없|고칠\\s*(?:것|곳|필요)\\S*\\s*없");

  /** 정리의 고칠 곳에 적을 만한 소스 파일의 이름인가. */
  static boolean source(String name) { return FILE.matcher(name).matches(); }

  /** 고치지 않겠다는 줄인가. */
  static boolean keeps(String line) { return KEEP.matcher(line).find(); }

  private static final Pattern CLAUSE = Pattern.compile("(?<=[.。;,])\\s|(?<=[가-힣][고며])\\s|(?<=지만)\\s");

  /** 파일을 통째로 두겠다는 말: 「코드 변경 없이 둔다」, 「이 파일은 고치지 않는다」, 「코드는 그대로 둔다」. */
  private static final Pattern WHOLE = Pattern.compile("(?:(?:코드|파일|소스)(?:는|은|를|을|도)?)\\s*(?:(?:변경|수정)\\s*(?:은|는|이|할\\s*것\\S*)?\\s*없|(?:고치|바꾸|건드리|손대|수정하|변경하)지\\s*않|(?:지금|기존)?\\s*그대로\\s*(?:둔|두|유지))");
  /** 무엇을 고치겠다는 말. */
  private static final Pattern DOES = Pattern.compile("더하|더한|추가|바꾸|바꾼|바꿔|고치|고친|고쳐|수정|변경|넣|뺀|빼|지우|지운|삭제|제거|만들|만든|옮기|옮긴|막는|막아|막고|잠그|잠근|저장한|호출한|부른|적용|붙인|붙이|등록|교체|맞춘|받는|보낸|보인|담는|숨기|숨긴|가리|가린|띄우|띄운|표시|계산|읽는|조회|구한|구하|나누|나눈|합치|합친|돌려|되돌|올리|올린|내리|내린|정렬|비우|비운|채우|채운|초기화|처리|걸러|거른|묻는|묶|늘리|늘린|줄이|줄인");

  /** 고치지 않겠다고 적은 항목인가. 고칠 것을 적은 뒤에 다른 것을 두겠다고 덧붙인 항목은 고치는 항목이다. */
  private static boolean left(String line) {
    if (keeps(CLAUSE.split(line, 2)[0])) return true;
    return WHOLE.matcher(line).find() && !DOES.matcher(KEEP.matcher(WHOLE.matcher(line).replaceAll(" ")).replaceAll(" ")).find();
  }

  /** 고치거나 만들겠다고 적은 파일들(적은 그대로의 경로, 이름만 적었으면 이름). */
  public static Set<String> targets(String md) {
    Set<String> out = new LinkedHashSet<>();
    for (String head : List.of(FIX, MAKE)) for (String l : todo(md, head)) out.addAll(heads(l));
    return out;
  }

  /** 딸린 줄에서 하지 않는 일이나 이미 그런 것을 말하는 첫마디: 「A.java 의 메서드를 거치지 않는다」 「조회 쿼리(A.xml)는 이미 걸러낸다」. */
  private static final Pattern STATES = Pattern.compile("지\\s*않(?:는다|고,|음|습니다)|[은는이가]\\s+이미\\s(?!.*(?:더하|더한|추가|바꾸|바꾼|바꿔|고치|고친|고쳐|수정|변경|넣|뺀|빼|만들|만든|막는|막아))");
  /** 파일 바로 뒤에 할 일을 적은 꼴: 「A.java: …」 「A.java — …」. */
  private static final Pattern THEN = Pattern.compile("[\\s`*)]*(?:[:：]|[—–-]\\s)");

  /** 고칠 곳 · 만들 곳의 항목 가운데 고치거나 만들겠다고 적은 줄. 파일을 적은 항목의 딸린 줄은 그 파일을 설명하는 글일 수 있어, 있는 것을 말할 뿐이면 뺀다. */
  private static List<String> todo(String md, String head) {
    List<String> out = new ArrayList<>();
    boolean filed = false;
    int deep = 0;
    for (String l : section(md, head)) {
      Matcher item = ITEM.matcher(l);
      if (!item.matches()) continue;
      Matcher file = PATH.matcher(l);
      boolean named = file.find();
      boolean under = filed && item.group(1).length() > deep;
      if (!under) {
        deep = item.group(1).length();
        filed = named;
      }
      if (left(l)) continue;
      if (under && named && !THEN.matcher(l).region(file.end(), l.length()).lookingAt() && STATES.matcher(l).region(0, CLAUSE.split(l, 2)[0].length()).useTransparentBounds(true).find()) continue;
      out.add(l);
    }
    return out;
  }

  /** 나란히 적은 파일 사이의 글. 뒤의 파일 앞에 「프론트」 처럼 짧은 말이 붙거나, 앞의 파일에 「와 XML,」 처럼 짝을 붙여 적어도 된다. */
  private static final Pattern LIST = Pattern.compile("(?:[\\s`*]*(?:[,·/&+]|와|과|및|그리고)[\\s`*]*(?:[가-힣A-Za-z]+\\s*[:：][\\s`*]*|[가-힣A-Za-z]+[\\s`*]+|XML(?=\\s*[,·])){0,2}){1,3}");
  /** 「A 에 …, B 에 …」 로 파일마다 할 일을 적은 꼴. 「B 에 있는 것처럼」 은 아니다. */
  private static final Pattern INTO = Pattern.compile("[`*]*에\\s+(?!있|맞|따|적)");
  private static final Pattern COMMA = Pattern.compile(",[\\s`*]*$");

  /** 항목이 다루는 파일들: 맨 앞의 것과 거기에 나란히 적은 것. 뒤에 적은 파일은 거기서 부르는 것일 수 있어 세지 않는다. */
  private static List<String> heads(String line) {
    List<String> out = new ArrayList<>();
    Matcher m = PATH.matcher(line);
    Matcher into = INTO.matcher(line);
    boolean each = false;
    for (int end = -1; m.find(); ) {
      boolean here = into.region(m.end(), line.length()).lookingAt();
      if (end >= 0 && !LIST.matcher(line.substring(end, m.start())).matches() && !(each && here && COMMA.matcher(line.substring(0, m.start())).find())) continue;
      each |= here;
      out.add(path(m.group()));
      end = m.end();
    }
    return out;
  }

  /** 고칠 곳 · 만들 곳에 이름은 나오지만 고칠 파일로 세지 않은 것들. */
  static Set<String> aside(String md) {
    Set<String> out = new LinkedHashSet<>();
    for (String head : List.of(FIX, MAKE)) for (String l : section(md, head)) for (Matcher m = PATH.matcher(l); m.find(); ) out.add(path(m.group()));
    out.removeAll(targets(md));
    return out;
  }

  /** 확장자 없이 적은 클래스 · 화면 이름으로 볼 낱말: 대문자가 섞였거나 `` 로 감쌌다. */
  private static final Pattern BARE = Pattern.compile("(?<![\\w$./\\\\-])(?:(?<=`)[\\w$-]+|[A-Za-z_$][\\w$]*[a-z0-9][A-Z][\\w$]*)(?![\\w$-]|[/\\\\]|\\.(?=\\w+[/\\\\]))");

  /**
   * 고칠 곳 · 만들 곳의 항목 앞쪽에 확장자 없이 적은 이름을 소스의 파일 이름으로 바꾼다. stems 는 확장자를 뺀 이름 → 그 이름의 파일들.
   * 확장자가 다른 파일이 여럿이면 all 일 때만 모두 적는다. 파일을 적은 항목의 딸린 줄은 그 파일을 설명하는 글이라 맨 앞의 이름과 「B 에 …」 로 적은 것만 바꾼다.
   */
  static String named(String md, Function<String, Set<String>> stems, boolean all) {
    StringBuilder out = new StringBuilder();
    boolean in = false;
    boolean filed = false;
    int deep = 0;
    for (String l : md.split("\\n", -1)) {
      Matcher h = HEAD.matcher(l);
      if (h.matches()) in = h.group(1).equals(FIX) || h.group(1).equals(MAKE);
      else if (OTHER.matcher(l).matches()) in = false;
      if (h.matches() || !in) filed = false;
      Matcher item = ITEM.matcher(l);
      String now = l;
      if (in && item.matches()) {
        boolean under = filed && item.group(1).length() > deep;
        if (!left(l)) now = line(l, stems, all, under ? item.start(3) : -1);
        if (!under) {
          deep = item.group(1).length();
          filed = PATH.matcher(now).find();
        }
      }
      out.append(out.isEmpty() ? "" : "\n").append(now);
    }
    return out.toString();
  }

  /** 파일과 할 일을 나누는 쌍점. 「백엔드: OrderService」 처럼 한 낱말로 구분만 적은 것은 아니다. */
  private static final Pattern COLON = Pattern.compile("(?<![-*•,·/.)]\\s{1,3}[가-힣]{1,8})[:：]|[:：](?!\\s*\\**(?:`[\\w$]|[A-Za-z_$][\\w$]*[a-z0-9][A-Z]))");

  /** 이름 뒤에 메서드를 붙여 적은 것까지 본 「B 에 …」. */
  private static final Pattern THERE = Pattern.compile("(?:[.#][\\w$]+)?" + INTO.pattern());
  private static final Pattern MARKS = Pattern.compile("[\\s`*]*");

  /** only 가 0 이상이면 그 자리에서 시작하는 이름과 「B 에 …」 로 적은 것만 바꾼다. */
  private static String line(String line, Function<String, Set<String>> stems, boolean all, int only) {
    Matcher p = PATH.matcher(line);
    int to = p.find() ? p.start() : line.length();
    Matcher colon = COLON.matcher(line);
    if (colon.find()) to = Math.min(to, colon.start());
    StringBuilder out = new StringBuilder();
    int from = 0;
    for (Matcher m = BARE.matcher(line); m.find() && m.start() < to; ) {
      // List<OrderDto> 의 것은 타입이다.
      int type = line.lastIndexOf('<', m.start());
      if (type > 0 && type > line.lastIndexOf('>', m.start()) && Character.isJavaIdentifierPart(line.charAt(type - 1))) continue;
      if (only >= 0 && !MARKS.matcher(line.substring(only, m.start())).matches() && !THERE.matcher(line).region(m.end(), line.length()).lookingAt()) continue;
      Set<String> files = stems.apply(m.group());
      if (files.isEmpty() || files.size() > 1 && !all) continue;
      out.append(line, from, m.start()).append(String.join(", ", files));
      from = m.end();
      // OrderService.save · OrderService#save: 뒤의 것은 메서드다.
      if (from + 1 < line.length() && ".#".indexOf(line.charAt(from)) >= 0 && Character.isJavaIdentifierStart(line.charAt(from + 1))) {
        out.append(m.start() > 0 && line.charAt(m.start() - 1) == '`' ? "` `" : " ");
        from++;
      }
    }
    return out.append(line.substring(from)).toString();
  }

  private static final Pattern DB = Pattern.compile("(?<![A-Za-z])DB(?![A-Za-z])|테이블|DDL");

  /** 고칠 곳 · 만들 곳에 파일을 적지 않은 항목들. 아래 딸린 줄에 적었거나 DB 에 할 일이면 뺀다. */
  static List<String> fileless(String md) {
    List<String> out = new ArrayList<>();
    for (String head : List.of(FIX, MAKE)) {
      String item = null;
      int deep = 0;
      for (String l : section(md, head)) {
        Matcher m = ITEM.matcher(l);
        boolean top = m.matches() && (item == null || m.group(1).length() <= deep);
        if (top) {
          if (item != null && !item.isEmpty()) out.add(item);
          deep = m.group(1).length();
          item = m.group(3).strip();
        }
        if (item != null && (PATH.matcher(l).find() || top && (left(l) || DB.matcher(l).find() || NOTHING.matcher(item).matches()))) item = "";
      }
      if (item != null && !item.isEmpty()) out.add(item);
    }
    return out;
  }

  /** 고치거나 만들겠다고 적은 파일들의 이름. */
  public static Set<String> files(String md) {
    Set<String> out = new LinkedHashSet<>();
    for (String t : targets(md)) out.add(t.substring(t.lastIndexOf('/') + 1));
    return out;
  }

  /** 줄여 적은 앞부분(…/)과 맨 앞의 / · ./ · @/ 를 뺀 경로. */
  private static String path(String said) { return said.replace('\\', '/').replaceFirst("^.*(?:\\.{3}|…)/", "").replaceFirst("^(?:[~@]?/|\\.{1,2}/)+", ""); }

  private static final Pattern PATH = Pattern.compile("(?:[^\\s`\"'()「」,:]*[/\\\\])?" + FILE.pattern());

  /** 아직 없는 파일을 만들겠다는 줄. */
  private static final Pattern FRESH = Pattern.compile("새\\s*파일|새로\\s*(?:만|추가)|신규|생성|파일을?\\s*(?:만든|추가)");

  /** 고칠 곳에 이미 있는 파일로 적은 것들의 경로(적은 그대로, 이름만 적었으면 이름). */
  public static Set<String> paths(String md) {
    Set<String> out = new LinkedHashSet<>();
    for (String l : todo(md, FIX)) if (!FRESH.matcher(l).find()) out.addAll(heads(l));
    return out;
  }

  private static final Pattern REMOVE = Pattern.compile("삭제|제거|지우|지운|없애|없앤|빼|뺀|걷어");

  /** 고칠 곳에 지우는 일이 있는가. */
  public static boolean removes(String md) { return REMOVE.matcher(String.join("\n", section(md, FIX))).find(); }

  // ── 코드 빼기 ──

  /** 코드를 뺀 답. lines 는 뺀 줄 수. */
  public record Bare(String text, int lines) {}

  private static final Pattern BLOCK = Pattern.compile("(?ms)^[ \\t]*<{5,} ?SEARCH.*?(?:^[ \\t]*>{5,} ?REPLACE[^\\n]*$\\n?|\\z)");

  /** 고친 코드를 적은 답인가. */
  public static boolean coded(String text) { return BLOCK.matcher(text).find() || text.contains("새 파일:") && text.contains("```"); }

  /** 정리에서 고친 코드(묶음과 긴 코드 블록)를 뺀다. */
  public static Bare bare(String text) {
    int all = 0;
    Matcher m = BLOCK.matcher(text);
    while (m.find()) all += (int)m.group().lines().count();
    String rest = BLOCK.matcher(text).replaceAll("");
    StringBuilder out = new StringBuilder();
    List<String> code = null;
    for (String l : rest.split("\\R", -1)) {
      boolean mark = l.strip().startsWith("```");
      if (code == null && !mark) {
        out.append(l).append('\n');
        continue;
      }
      if (code == null) {
        code = new ArrayList<>(List.of(l));
        continue;
      }
      code.add(l);
      if (!mark) continue;
      int n = code.size() - 2;
      boolean empty = String.join("", code.subList(1, code.size() - 1)).isBlank();
      if (n > CODE_LINES) all += n;
      else if (!empty) out.append(String.join("\n", code)).append('\n');
      code = null;
    }
    // 닫지 않은 코드 블록.
    if (code != null) all += code.size() - 1;
    return new Bare(all == 0 ? text : out.toString().replaceAll("\\n{3,}", "\n\n").strip(), all);
  }

  // ── 파일 ──

  /** 저장한 정리 하나. */
  public record Saved(Path file, String title, long modified) {}

  private static final String REQUEST = "\n\n---\n\n## 요청 원문\n\n";
  private static final Pattern BAD = Pattern.compile("[\\\\/:*?\"<>|`\\p{Cntrl}]+");
  private static final int NAME = 60;
  /** 같은 날 같은 제목으로 만드는 파일 수의 끝. */
  private static final int SAME = 1_000;
  /** 이보다 큰 md 는 정리가 아니다. */
  private static final long BIG = 512 * 1024;

  /** 파일에 적는 글. 요청 원문은 정리 뒤에 붙인다. */
  public static String file(String md, String request) { return md.strip() + REQUEST + "```text\n" + request.strip().replace("```", "'''") + "\n```\n"; }

  /** 파일 글에서 정리만. */
  public static String body(String file) {
    String t = file.replace("\uFEFF", "").replace("\r\n", "\n");
    int at = t.lastIndexOf(REQUEST.strip());
    return (at < 0 ? t : t.substring(0, at)).strip() + "\n";
  }

  /** 파일 글에 적힌 요청 원문. 없으면 빈 글. */
  public static String request(String file) {
    String t = file.replace("\uFEFF", "").replace("\r\n", "\n");
    int at = t.lastIndexOf(REQUEST.strip());
    return at < 0 ? "" : t.substring(at + REQUEST.strip().length()).strip().replaceFirst("^```text\\n", "").replaceFirst("\\n?```$", "");
  }

  static String name(LocalDate day, String title) {
    String t = BAD.matcher(title).replaceAll(" ").replaceAll("\\s+", " ").strip();
    if (t.length() > NAME) t = t.substring(0, NAME).strip();
    t = t.replaceFirst("[.\\s…]+$", "");
    return day + "-" + (t.isEmpty() ? "정리" : t);
  }

  /**
   * dir 에 정리를 적는다. now 는 이 대화가 앞에서 적은 파일(없으면 null), was 는 그때 적은 글이다.
   * 그 파일이 그대로면 덮어쓰고, 사용자가 고쳤거나 지웠으면 새 파일로 적는다.
   */
  public static Path save(Path dir, LocalDate day, String text, Path now, String was) throws IOException {
    if (now != null && Files.isRegularFile(now) && AiSource.read(now).equals(was)) {
      Files.writeString(now, text, StandardCharsets.UTF_8);
      return now;
    }
    return create(dir, name(day, title(text)), ".md", text);
  }

  /** dir 에 없던 이름으로 새 파일을 만든다. 있는 이름이면 번호를 붙인다. */
  static Path create(Path dir, String name, String ext, String text) throws IOException {
    Files.createDirectories(dir);
    for (int k = 1; k < SAME; k++) {
      Path file = dir.resolve(name + (k == 1 ? "" : " (" + k + ")") + ext);
      try {
        Files.createFile(file);
      }
      catch (FileAlreadyExistsException e) {
        // 다음 번호로 적는다.
        continue;
      }
      try {
        return Files.writeString(file, text, StandardCharsets.UTF_8);
      }
      catch (IOException e) {
        // 적다 만 파일을 남기지 않는다.
        Files.deleteIfExists(file);
        throw e;
      }
    }
    throw new IOException("같은 이름의 파일이 너무 많습니다: " + name);
  }

  /** dir 에 있는 정리들, 새것부터. 정리가 아닌 md 는 빼고, 읽지 못한 것은 기록에 적는다. */
  public static List<Saved> list(Path dir) throws IOException {
    List<Saved> out = new ArrayList<>();
    if (!Files.isDirectory(dir)) return out;
    List<String> other = new ArrayList<>();
    try (DirectoryStream<Path> all = Files.newDirectoryStream(dir, "*.md")) {
      for (Path p : all) {
        try {
          String text = Files.size(p) > BIG ? "" : AiSource.read(p);
          if (is(text) || text.contains(REQUEST)) out.add(new Saved(p, title(text), Files.getLastModifiedTime(p).toMillis()));
          else other.add(p.getFileName().toString());
        }
        catch (IOException e) {
          other.add(p.getFileName() + " (읽지 못함)");
        }
      }
    }
    AiCuts.left("정리 목록에서 정리가 아닌 md", other);
    out.sort(Comparator.comparingLong(Saved::modified).reversed());
    return out;
  }
}
