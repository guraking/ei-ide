package ei.db.front;

import ei.db.DbKind;
import ei.db.ai.AiCuts;
import ei.db.ai.AiLines;
import ei.db.ai.AiPrompt;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 「AI 대화」 의 계획: AI 가 답한 글을 물어볼 것과 단계들로 읽고, 단계마다 코드를 묻는 글을 만든다. IntelliJ 클래스를 쓰지 않는다.
 *
 * @param questions 계획을 세우기 전에 사용자가 정할 것들
 * @param steps     고칠 차례대로
 */
public record Plan(List<String> questions, List<Step> steps) {
  /** 파일 하나에서 고칠 것. title 은 카드에 보일 한 줄(없으면 빈 글), path 는 AI 나 사용자가 적은 경로, fresh 면 새로 만들 파일, task 는 한 줄에 하나씩. */
  public record Step(String title, String path, boolean fresh, String task, String why) {}

  /** 계획을 묻는 질문 뒤에 붙인다. */
  public static final String ASK = """

      [답하는 꼴] 지금은 계획만 세운다. 코드는 쓰지 않는다.
      위에 보낸 소스를 읽고, 어느 파일의 무엇을 왜 고칠지 고칠 차례대로 적는다. 부르는 쪽보다 불리는 쪽을 먼저 적는다(DTO → 쿼리 → 매퍼 → 서비스 → 컨트롤러 → 화면).
      - 받은 소스로 정할 수 있으면 바로 계획을 쓴다. 계획 대신 묻는 것은 둘뿐이다: 요청이 두 가지로 읽혀 결과가 달라질 때, 읽어야 할 값이 받은 소스에 없고 어느 테이블 · 칼럼인지 모를 때.
      - 묻지 않는 것: 받은 DTO · 매퍼 XML 에 나오는 테이블 · 칼럼 · 필드가 실제로 있는지, 요청에 없는 칼럼이 더 필요한지, 필드 이름 · 화면 모양. 지금 소스의 모양을 따라 정한다.
      - 한 단계는 파일 하나다. 같은 파일에서 할 일은 한 단계에 모은다. 요청에 꼭 필요한 파일만 적는다. 코드가 바뀌는 단계만 적는다. 확인 · 점검 · 검토만 하는 단계는 적지 않는다.
      - 실제로 있는 파일만 적는다. 새로 만들 파일은 「파일:」 대신 「새 파일:」 로 적는다.
      - 새 화면 · 새 기능이면 돌아가는 데 필요한 파일을 단계로 빠짐없이 적는다: DTO → 매퍼 인터페이스 → 매퍼 XML → 서비스 → 컨트롤러 → API → 화면 → 라우터 · 메뉴. 프로젝트에 없는 층(서비스 인터페이스 따위)은 적지 않는다. 폴더와 이름은 비슷한 기능의 파일을 따르고, 앞 단계에서 정한 URL · 메서드 · 필드 이름을 뒤 단계에서 그대로 쓴다.
      - 요청에 이름을 적은 클래스 · 메서드는 어느 단계에서 어떻게 쓰는지 수정 내용에 적는다.
      - MyBatis 의 SQL 은 매퍼 인터페이스가 아니라 매퍼 XML 파일에서 고친다. 자바 클래스의 메서드는 자바 파일에서만 부른다. SQL 이나 화면에서 부르게 적지 않는다. 화면에 보여 달라는 요청이면 받은 화면 파일(vue · jsp 따위)까지 적는다.
      - 요청이 자바 유틸(Util · Helper)로 계산하라고 했으면 SQL 로 다시 계산하지 않는다. 계산에 쓸 칼럼을 쿼리에서 읽고, 서비스가 조회한 결과 목록을 돌며 유틸을 불러 DTO 필드에 넣는다. 조회 조건(파라미터) 객체에 넣지 않는다.
      - 정한 것만 적는다. 수정 이유는 한 문장이다. 고민 · 다른 방법 · 고쳐 쓴 말은 적지 않는다.
      - 제목은 화면을 쓰는 사람이 알아들을 말로 무엇이 달라지는지 한 줄로 적는다. 변수 · 메서드 이름은 적지 않는다.
      - 수정 내용은 고칠 것 하나에 한 줄씩 「- 」 로 나눠 적는다. 한 줄은 「메서드나 변수 이름: 무엇을 어떻게」 로 짧게 쓴다. 여러 가지를 한 문장에 잇지 않는다.
      - 수정 내용에는 메서드 · 필드 · 쿼리 id · 칼럼 이름까지 적는다. 앞 단계에서 정한 이름을 뒤 단계에서 그대로 쓴다.
      물어볼 것이 있으면
      ### 물어볼 것
      - 물어볼 내용
      없으면
      ### 계획
      1. 파일: 경로
         제목: 무엇이 달라지는지 한 줄
         수정 내용:
         - 이름: 무엇을 어떻게 고칠지
         - 이름: 무엇을 어떻게 고칠지
         수정 이유: 왜 고치는지
      """;

  /** 묻기만 한 답에 한 번 이어 묻는 글. absent 는 요청의 낱말 가운데 프로젝트 소스의 한글에 안 나오는 것들. */
  public static String decide(List<String> absent) {
    return "물어본 것 가운데 받은 소스로 알 수 있거나 지금 소스의 모양을 따르면 되는 것은 네가 정하고, 위에서 말한 꼴로 계획을 쓴다. 요청에 없는 칼럼 · 기능은 묻지 않는다.\n"
           + "요청이 두 가지로 읽혀 사용자만 정할 수 있는 것이 남을 때만 계획을 쓰지 말고 그것만 다시 묻는다.\n"
           + (absent.isEmpty() ? "" : "요청의 「" + String.join("」 · 「", absent) + "」 은(는) 소스의 한글 주석에 없다. 받은 소스에 같은 뜻의 영어 이름(주문일 → orderDate)이 있으면 그것을 쓴다."
                                      + " 없으면 비슷한 다른 테이블로 바꿔 쓰거나 지어내지 말고 어느 테이블 · 칼럼인지 묻는다.\n");
  }

  /** 요청의 낱말이 소스에 하나도 없는데 계획을 세웠을 때 다시 묻는 글. */
  public static String swapped(List<String> absent) {
    return "요청의 「" + String.join("」 · 「", absent) + "」 은(는) 프로젝트 소스 어디에도 없다. 비슷한 다른 기능의 테이블 · 필드로 바꿔 읽지 않았는지 본다."
           + " 같은 뜻의 영어 이름을 가진 소스가 있을 때만 계획을 쓰고, 없으면 계획을 쓰지 말고 「물어볼 것」 에 어느 화면 · 테이블 · 칼럼인지 묻는다.";
  }

  /** 소스를 더 달라고 하는 법. 여러 자리에서 같이 쓴다. */
  public static final String NEED_RULE = """
      받지 않은 소스를 봐야 정확히 할 수 있으면 답 대신 아래 줄만 쓴다. 프로젝트에서 찾아 보내 준다. 한 번에 8개까지, 여러 번 달라고 해도 된다. 이미 받은 것은 다시 달라고 하지 않는다.
      받지 않아서 모른다고 답하거나 짐작하지 말고 먼저 달라고 한다.
      필요: 클래스이름.메서드이름 (또는 클래스 · 쿼리 id · 파일 · 테이블 이름, 여러 개면 쉼표로)
      필요: 파일이름.확장자 120~260 (파일이 길어 일부만 받았을 때, 더 볼 줄 범위)
      검색: 찾을 낱말 (이름을 모를 때. 이름의 일부 · 에러 글 · 업무 낱말)
      """;

  /** 한 번에 찾아 주는 이름 수. 보낼 길이는 남은 자리로 따로 정한다. 끝없이 되풀이하는 답만 여기서 막는다. */
  static final int NEEDS = 40;
  /** 찾는 중이라고 화면 한 줄에 보이는 이름 수. */
  private static final int SHOW = 8;

  private static final Pattern THINK = Pattern.compile("(?s)<think>.*?(?:</think>|$)");
  private static final Pattern FENCED = Pattern.compile("(?ms)^[ \\t]*```[^\\n]*\\n.*?(?:^[ \\t]*```[ \\t]*$|\\z)");
  private static final Pattern HEADING = Pattern.compile("^\\s*(?:#{1,6}\\s*(.+?)|\\[([^\\]]+)])\\s*[:：]?\\s*$");
  private static final Pattern ASKING = Pattern.compile("물어볼|질문|확인할|확인이? 필요");
  private static final Pattern PLANNING = Pattern.compile("계획|단계|순서|고칠");
  private static final Pattern FIELD = Pattern.compile("^\\s*(?:[-•]\\s+)?(?:(?:\\d{1,2}[.)]|단계\\s*\\d+[.:)]?|\\d+\\s*단계[.:)]?)\\s*)?(새(?:로운|로 만들)?\\s*파일|파일(?:\\s*경로)?|제목|(?:수정|변경)\\s*(?:내용|이유)|할\\s*일|작업|까닭|이유)\\s*[:：]\\s*(.*)$");
  private static final Pattern ITEM = Pattern.compile("^\\s*(?:#{1,6}\\s*)?(?:\\d{1,2}[.)]|단계\\s*\\d+[.:)]?|\\d+\\s*단계[.:)]?)\\s*(.*)$");
  private static final Pattern BULLET = Pattern.compile("^\\s*(?:[-•]|\\d{1,2}[.)])\\s+(.*)$");
  private static final Pattern FILE = Pattern.compile("(?:[\\w$가-힣.@-]+[/\\\\])*[\\w$가-힣.@-]+\\.(?:java|kt|xml|vue|jsx?|tsx?|mjs|cjs|sql|jspf?|html?|css|scss|properties|ya?ml|json|gradle|kts|md|txt|pks|pkb|prc|fnc)(?![\\w])");
  private static final Pattern NEW = Pattern.compile("\\(\\s*(?:신규|새 파일|새로 (?:만듦|생성|추가)|new)\\s*\\)", Pattern.CASE_INSENSITIVE);
  private static final Pattern NEED = Pattern.compile("(?m)(?:^|(?<=[.。]))\\s*(?:[-•]\\s+)?\\**필요(?:한 소스)?\\**\\s*[:：]\\s*(.+)$");
  // 「필요: 검색: 글자」 로 섞어 적는 모델이 있다.
  private static final Pattern SEARCH = Pattern.compile("(?m)(?:^|(?<=[.。]))\\s*(?:[-•]\\s+)?(?:\\**필요\\**\\s*[:：]\\s*)?\\**검색(?:어)?\\**\\s*[:：]\\s*(.+)$");
  private static final Pattern NAME = Pattern.compile("[\\w$가-힣][\\w$가-힣./\\\\#-]*(?:\\(\\s*\\))?");

  public static Plan parse(String answer) {
    List<String> questions = new ArrayList<>();
    List<Step> steps = new ArrayList<>();
    // 계획에 섞어 쓴 코드는 수정 내용이 아니다.
    String text = FENCED.matcher(THINK.matcher(answer.replace("\r", "")).replaceAll("")).replaceAll("");
    boolean asking = false;
    boolean planning = false;
    // 지금 이어 쓰는 단계.
    List<String> paths = List.of();
    boolean fresh = false;
    StringBuilder title = new StringBuilder();
    StringBuilder task = new StringBuilder();
    StringBuilder why = new StringBuilder();
    StringBuilder into = task;
    for (String raw : text.split("\n")) {
      String line = raw.replaceAll("\\*\\*|`|__(?=\\S)", "").stripTrailing();
      if (line.isBlank() || NEED.matcher(line).matches() || SEARCH.matcher(line).matches()) continue;
      Matcher h = HEADING.matcher(line);
      Matcher f = FIELD.matcher(line);
      boolean field = f.matches();
      Matcher item = ITEM.matcher(line);
      boolean numbered = item.matches();
      if (!field && h.matches() && !(numbered && FILE.matcher(line).find())) {
        String head = h.group(1) != null ? h.group(1) : h.group(2);
        if (ASKING.matcher(head).find()) {
          asking = true;
          planning = false;
          continue;
        }
        if (PLANNING.matcher(head).find()) {
          asking = false;
          planning = true;
          continue;
        }
      }
      if (field) {
        String key = f.group(1).replaceAll("\\s", "");
        String value = f.group(2).strip();
        if (key.endsWith("파일") || key.startsWith("파일")) {
          String ahead = paths.isEmpty() ? title.toString() : "";
          add(steps, title, paths, fresh, task, why);
          title.append(ahead);
          asking = false;
          planning = true;
          fresh = key.startsWith("새") || NEW.matcher(value).find();
          paths = files(value);
          into = task;
        }
        else if (key.equals("제목")) {
          // 파일보다 먼저 적은 제목은 다음 파일의 것이다.
          if (numbered) {
            add(steps, title, paths, fresh, task, why);
            paths = List.of();
          }
          // 수정 내용에 적은 「- 제목: 칼럼 추가」 는 제목이 아니라 수정 내용이다.
          if (title.isEmpty() && task.isEmpty()) title.append(value);
          else join(into, line.strip());
          // 제목은 한 줄이다. 뒤에 이어 쓴 글은 수정 내용이다.
          into = task;
        }
        else {
          into = key.equals("까닭") || key.endsWith("이유") ? why : task;
          join(into, value);
        }
        continue;
      }
      if (asking) {
        Matcher b = BULLET.matcher(line);
        if (b.matches()) questions.add(b.group(1).strip());
        else if (!questions.isEmpty()) questions.set(questions.size() - 1, questions.get(questions.size() - 1) + " " + line.strip());
        else questions.add(line.strip());
        continue;
      }
      // 「1. OrderMapper.xml: 조건 추가」 처럼 한 줄로 적은 단계.
      Matcher file = FILE.matcher(line);
      if (planning && numbered && file.find()) {
        add(steps, title, paths, fresh, task, why);
        fresh = NEW.matcher(line).find();
        paths = List.of(slash(file.group()));
        String rest = NEW.matcher(line.substring(file.end())).replaceAll("").replaceFirst("^[\\s:：)\\]—–-]+", "").strip();
        join(task, rest);
        into = task;
      }
      else if (!paths.isEmpty()) join(into, line.strip());
    }
    add(steps, title, paths, fresh, task, why);
    questions.removeIf(q -> q.replaceAll("[\\s.()]", "").matches("없음|없습니다|없다|해당없음"));
    return new Plan(List.copyOf(questions), List.copyOf(steps));
  }

  private static final Pattern CLASS = Pattern.compile("(?<![\\w$.])[A-Z][A-Za-z0-9_]*[a-z][A-Za-z0-9_]*");

  /** 쓰지 말라고 적은 이름 뒤에 오는 말. */
  private static final Pattern UNWANTED = Pattern.compile("^\\s*[은는을를이가도]?\\s*(?:말고|대신|빼|제외|없이|(?:쓰지|사용하지|건드리지|고치지)\\s*(?:말|않))");
  private static final Pattern HELPER = Pattern.compile("\\w+(?:Utils?|Helper)");
  private static final Pattern JAVA = Pattern.compile("(?i).*\\.(?:java|kt|jspf?)");

  /** 요청에 적은 클래스 가운데 계획 어디에도 안 나온 이름들. */
  public List<String> leftOut(String request) {
    String all = text();
    List<String> out = new ArrayList<>(wanted(request));
    out.removeIf(all::contains);
    return out;
  }

  /** 요청에 적은 유틸 가운데 매퍼 XML · 화면처럼 자바를 부를 수 없는 파일의 단계에만 나온 이름들. */
  public List<String> misplaced(String request) {
    StringBuilder java = new StringBuilder();
    for (Step s : steps) if (JAVA.matcher(s.path()).matches()) java.append(s.path()).append(' ').append(s.task()).append('\n');
    String all = text();
    List<String> out = new ArrayList<>(wanted(request));
    out.removeIf(n -> !HELPER.matcher(n).matches() || !all.contains(n) || java.indexOf(n) >= 0);
    return out;
  }

  private static final Pattern GROWS = Pattern.compile("(?<![\\w$])([A-Z]\\w*(?:Dto|DTO|Vo|VO|Param|Request|Response|Model))[`」']?\\s*(?:에서?|의)?\\s*(?:새로?운?|추가(?:할|한|된)|더한)\\s*(?:만든\\s*)?(?:필드|값|속성)");

  /** 새 필드가 생긴다고 적었는데 그 클래스를 고치는 단계가 없는 것들. */
  public List<String> forgotten() {
    Set<String> out = new LinkedHashSet<>();
    Matcher m = GROWS.matcher(text());
    while (m.find()) out.add(m.group(1));
    for (Step s : steps) out.remove(s.path().substring(s.path().lastIndexOf('/') + 1).replaceFirst("\\.\\w+$", ""));
    return List.copyOf(out);
  }

  private static final Pattern NO_NEED = Pattern.compile("이미|(?:필요|고칠\\s*것|변경\\s*사항|바꿀\\s*것)\\S*\\s*없|불필요|그대로 (?:둔|두|유지)");

  /** 고칠 것이 없다고 한 답인가: 이유를 말로 적었거나, 고친 묶음의 앞뒤가 같다. 고친 것이 없는 답일 때만 부른다. */
  public static boolean noNeed(String answer) {
    String a = THINK.matcher(answer).replaceAll("");
    return a.contains("<<<<<") || NO_NEED.matcher(a).find();
  }

  private static final Pattern NOTHING = Pattern.compile("(?:변경|수정|추가|고칠|고치는)?\\s*(?:것|사항|작업)?\\s*(?:은|이|는)?\\s*(?:필요\\s*없|불필요|없음|하지 않)\\S*[\\s.)]*$");
  private static final Pattern DOES = Pattern.compile("추가|넣|만든|만들|바꾸|바꾼|고친|호출|대입|삭제");

  private static final Pattern LOOKS = Pattern.compile("(?:확인|점검|검토|파악|분석|검증|살펴)\\s*(?:한다|하기|합니다|해야\\s*한다|필요|본다|보기|만\\s*한다)?[\\s.)]*$");
  private static final Pattern CHANGES = Pattern.compile("추가|넣|만든|만들|바꾸|바꾼|고친|고치|수정|변경|삭제|제거|적용|대입");

  /** 수정 내용이 「고칠 것 없음」 이거나 확인 · 점검만 하는 단계인가. 그대로 두면 AI 가 억지로 고친다. */
  public static boolean idle(String task) {
    Matcher m = NOTHING.matcher(task.strip());
    if (m.find() && !DOES.matcher(task.strip().substring(0, m.start())).find()) return true;
    if (task.isBlank()) return false;
    for (String line : task.strip().split("\n")) if (!line.isBlank() && (!LOOKS.matcher(line.strip()).find() || CHANGES.matcher(line).find())) return false;
    return true;
  }

  private static final Pattern ONLY_LOOK = Pattern.compile("(?:분석|설명|리뷰|검토|확인|조사|파악|점검)만|(?:고치|수정하|바꾸|건드리)지\\s*(?:말|마)");
  private static final Pattern CHANGE = Pattern.compile("고쳐|짜\\s*(?:줘|주)|써\\s*(?:줘|주)|고치|수정|추가|바꿔|바꾸|변경|만들|삭제|제거|지워|지우|빼|넣|개선|구현|적용|리팩터|리팩토|옮겨|분리|없애|작성|표시|해결|필요(?:해|하다|합니다)|[되하보나]게|않게|(?:화면|목록|그리드|테이블|표|칼럼|컬럼|팝업|조건)에.*(?:보여|보이|나오)");
  /** 해 달라고 할 때만 고치는 말인 것. 「처리 흐름」 처럼 이름으로도 쓰여, 뒤에 「줘」 가 붙어야 한다. */
  private static final Pattern DO = Pattern.compile("(?:막아|맞춰|늘려|줄여|나눠|나누어|합쳐|묶어|채워|걸어|붙여|띄워|숨겨|감춰|닫아|열어|올려|내려|돌려|되돌려|살려|풀어|잡아|잠가|잠궈|켜|꺼|바로잡아|(?:처리|교체|대체|방지|설정|세팅|연결|반영|보완|보강|변환|통일|정렬|초기화|차단|비활성화|활성화|주석)\\s*(?:을|를)?\\s*해)\\s*(?:줘|주|줄|달라)");
  private static final Pattern ON_SCREEN = Pattern.compile("(?:화면|목록|그리드|표|칼럼|컬럼|팝업)에.*보여\\s*(?:줘|주)"
    + "|(?:건수|개수|합계|총계|소계|로딩\\S{0,2}|스피너|메시지|안내|안내문|툴팁|배지|뱃지|아이콘|버튼|단추|팝업|모달|토스트|알림)(?:을|를|도|이|가)?\\s*(?:같이|함께|먼저|바로)?\\s*보여\\s*(?:줘|주)");
  private static final String SOON = "\\s*(?:바로|즉시|먼저|같이|함께|자동으로|따로|다시|꼭)?\\s*";
  /** 말한 사람이 아니라 남에게 알리거나 보이는 기능을 만들라는 말: 「담당자한테 알려주세요」 「작성자에게만 보여줘」 「메일로 알려줘」 「협력사에 알려줘」. 「담당자한테 메일 가는 곳 알려줘」 는 묻는 말이다. */
  private static final Pattern TO_OTHERS = Pattern.compile("(?:(?<![가-힣\\w])(?!(?:나|저|내|제|우리|저희|네|누구|어디)(?:한테|에게))[가-힣\\w]+(?:한테|에게|(?<=[님자장분원들])께)(?!서)(?:만|도|는)?\\s(?:(?![는은던]\\s|[는은인던]지|왜|어떻게|어떤|어느|무엇|무슨|뭐|뭔|어디|누가|언제|얼마|몇).)*?"
    + "|(?:메일|문자|알림|팝업|메시지|메신저|쪽지|카톡|토스트|경고창?|벨)(?:으로|로)(?:만|도)?" + SOON
    + "|[가-힣\\w](?:사|처|부서|팀|업체|시스템)에(?:만|도)?" + SOON + ")"
    + "(?:알려|보여)\\s*(?:줘|줘요|주세요|주십시오|주라|주자|줄래|줄래요|주고|주게|주도록|줘야|줬으면|주면|드려|드려요|드려야|드리고|드리자|야|달라)(?![가-힣])");
  /** 고치는 말이 없어도 화면이 어떻게 되어야 하는지 적은 문장: 「권한 없으면 버튼 안 보이게」 「글자색 빨간색으로」 「재고 화면 개발」. */
  private static final Pattern WANTED = Pattern.compile("(?:이게|오게|가게|르게|리게|지게|으로|로|처럼|개발|신규|생성|연동)$");
  /** 잘못된 것을 말한 문장: 「값이 안 나와」 「에러나」. */
  private static final Pattern BROKEN = Pattern.compile("(?:안\\s*(?:돼|됨|되네|되는데|나와|나옴|나오네|눌려|눌림|먹어|먹혀|먹힘|떠|뜸|보여|보임|열려|열림|닫혀|닫힘|바뀌어|바뀜|맞아|맞음|들어가|지워져|저장돼|저장됨)"
    + "|(?:에러|오류|예외|exception|undefined|null|NaN|하얗게|틀리게|다르게|잘못|빈\\s*화면|깨져|두\\s*번|중복)\\s*(?:만|으로|로|이|가|은|는|도)?\\s*(?:나|남|난다|나와|나옴|나온다|떠|뜸|뜬다|발생|발생해|발생함|발생한다|보여|보임|눌려|호출돼|저장돼)|이상해|이상함|틀려|틀림|깨져|깨짐|깨지|느려|느림)(?:요|서|네|네요)?$", Pattern.CASE_INSENSITIVE);
  /** 「해 줘」 로 끝나도 코드를 바꾸는 일이 아닌 것. */
  private static final Pattern ANSWER = Pattern.compile("(?:비교|추천|답|답변|번역|계산|예상|추정|추적|조언|제안|읽어|가르쳐|골라|세어|풀어서|풀이|짚어|따라가|이해시켜|도와)\\S*\\s*(?:줘|줘요|주세요|주라|줄래|부탁\\S*)$");
  private static final Pattern TELL = Pattern.compile("(?:알려|설명|보여|봐|찾아|분석|말해|정리|요약|확인|검토|점검|리뷰)\\S*\\s*(?:해\\s*)?(?:줘|주세요|줄래|주라|봐|볼래|달라)?\\S{0,2}$");
  private static final Pattern REQUEST = Pattern.compile("(?:줘|줘요|주세요|주라|줄래|줄\\s*수\\s*있\\S*|부탁\\S*|하자|해라|하세요|해)$");
  private static final Pattern ASKS = Pattern.compile("(?:까|나|나요|가요|니|냐|지|죠|는지|은지|인지|건지|야|는데|어때|있어|없어|맞아|돼|되어)$|왜|어떻게|무엇|뭐|어디");

  private static final Pattern WHY = Pattern.compile("왜|무엇|뭐|어디");

  private static final String ABLE = "(?:수\\s*있(?:어|어요|나|나요|니|냐|을까|을까요|으려나|겠어|겠어요|겠니|습니까|는가|는가요)|(?:이|은|도)?\\s*가능(?:해|해요|할까|할까요|한가|한가요|하니|하냐|하나|하나요|합니까|하려나|하겠어|하겠니))";
  /** 묻는 꼴이지만 만들어 달라는 말: 「컨슈머 만들 수 있어?」 「칼럼 추가 가능할까요」 「안 보이게 할 수 있나」. */
  private static final Pattern CAN = Pattern.compile("(?:(?:만들|넣을|넣어\\s*볼|바꿀|고칠|뺄|없앨|붙일|나눌|합칠|묶을|옮길|숨길|감출|막을|맞출|띄울|늘릴|줄일|짤)\\s*|(?:추가|개발|구현|개선|적용|분리|연동|교체|보완|리팩터링|리팩토링|수정|변경|삭제|제거)(?:을|를)?\\s*(?:할\\s*)?|[가-힣]게\\s*(?:만들|할)\\s*)" + ABLE + "$");
  /** 프로그램을 쓰는 사람이 지금 그럴 수 있는지 묻는 말: 「작성자도 수정할 수 있어?」 「결재 뒤에 삭제 가능해?」. */
  private static final Pattern USERS = Pattern.compile("왜|어떻게|무엇|뭐|어디|누가|누구|언제|아무나|이미\\s|원래|(?:자|님|사람|팀|부서|업체|협력사|고객|직원|권한)(?:들)?(?:가|이|도|만|은|는|께서)\\s|(?:에서|(?<=\\s)(?:뒤|후|때|전))(?:에|에도|에만|에는|도|만|는|면)?\\s.*(?:수정|변경|삭제|제거)");

  /** 만들 수 있느냐고 물어서 만들어 달라고 한 말인가. */
  private static boolean can(String s) { return CAN.matcher(s).find() && !USERS.matcher(s).find(); }

  /** 「보여줘」 「알려줘」 로 끝나도 프로그램이 그렇게 하도록 만들라는 말인가. */
  private static boolean shows(String s) { return ON_SCREEN.matcher(s).find() || TO_OTHERS.matcher(s).find(); }

  /** 남에게 알리거나 보이라는 말을 뺀 글. 나머지에 나에게 묻는 말이 있는지 볼 때 쓴다. */
  public static String withoutOthers(String question) { return TO_OTHERS.matcher(question).replaceAll(" "); }

  /** 고치지 말고 보기만 하라고 한 말인가. */
  public static boolean onlyLook(String question) {
    if (!ONLY_LOOK.matcher(question).find()) return false;
    // 「네 곳만 고쳐줘. 주석은 바꾸지 마」 는 고쳐 달라는 말이다.
    for (String s : question.split(SENTENCE + "|(?<=지)\\s*(?:말고|마시고)")) if (!ONLY_LOOK.matcher(s).find() && demands(s)) return false;
    return true;
  }

  /** 고쳐 달라는 말이 없는 질문인가: 분석 · 설명 · 확인. talking 이면 계획을 두고 주고받는 중이라, 묻는 말일 때만 그렇다. */
  public static boolean explains(String question, boolean talking) {
    if (onlyLook(question)) return true;
    if (goes(question)) return false;
    boolean asks = false;
    // 증상을 늘어놓고 「우선 검토해줘」 라고 하면 고치기 전에 원인부터 보자는 말이다.
    boolean study = false;
    for (String raw : question.split(SENTENCE)) study |= STUDY.matcher(raw.strip()).find();
    for (String raw : question.split(SENTENCE)) {
      if (demands(raw) && !(study && symptom(raw))) return false;
      String s = raw.strip().replaceAll("추가로", "");
      boolean mark = s.endsWith("?");
      s = s.replaceAll("[?~.\\sㅋㅎㅠㅜ]+$", "");
      if (s.isEmpty()) continue;
      asks |= TELL.matcher(s).find() && !shows(s) || mark || ASKS.matcher(s).find();
    }
    return asks || !talking;
  }

  private static final Pattern GO = Pattern.compile("(?:(?:응+|어+|네+|넵|넹|예|그래|좋아|좋습니다|오케이|ok|okay|ㅇㅇ+|ㅇㅋ|ㄱㄱ+|고고|맞아|맞습니다|부탁|부탁해|부탁드려요|이대로|위대로|그대로|그렇게|이렇게|위와|같이|이걸로|그걸로|바로|우선|일단|다|모두|전부|계속|이어서|마저|나머지|나머지도|모든|위|위의|내용|내용대로|말한|말한대로|제안|제안대로|계획|계획대로|순서대로)(?:요|로)?[\\s,.~!]*)*(?:진행|시작|작업|적용|반영|수정|처리|고고|ㄱㄱ+|응+|네+|넵|예|ㅇㅇ+|ㅇㅋ|오케이|ok|okay|좋아|그래|부탁|부탁해|부탁드려요)(?:해|하자|합시다|하세요|해요|요|할게|시켜|을|를)?\\s*(?:줘|줘요|주세요|주라|봐|봐줘|바람|바랍니다|부탁|부탁해)?", Pattern.CASE_INSENSITIVE);

  /** 앞에서 말한 대로 하라는 말뿐인가: 「진행」 「응」 「ㅇㅇ 진행」 「위대로 진행해줘」. */
  public static boolean goes(String question) { return GO.matcher(question.replaceAll("(?<!ㅇ)[?.!~,ㅋㅎ\\s]+$", "").strip()).matches(); }

  private static final Pattern STUDY = Pattern.compile("(?:검토|분석|리뷰|원인|파악)\\S*\\s*(?:좀\\s*)?(?:해|알려|찾아|봐)?\\s*(?:줘|줘요|주세요|주라|줄래|봐|부탁\\S*|하자)?[.~!\\s]*$");
  /** 무엇이 잘못되는지 말하는 낱말. */
  private static final Pattern WRONG = Pattern.compile("(?<![가-힣])(?:안|못)\\s*[가-힣]|(?<![가-힣])(?:계속|그대로|자꾸|가끔|아직|아직도|여전히|엉뚱|또|두\\s*번|그냥|갑자기|간헐적)|(?:는데|은데|해도|어도|아도)\\s.*남아|밀려|날아가|날아갔|사라|비어|섞여|섞이|달라|다르게|틀리|틀려|이상|깨져|깨지|멈춰|느려|[가-힣](?:으로|로)\\s*(?:나와|나옴|보여|들어가|저장돼)|[가-힣]도\\s*(?:나와|나옴|보여|저장돼)|지\\s*않");
  /** 있는 일을 말하는 끝맺음. */
  private static final Pattern STATED = Pattern.compile("(?:[가-힣](?:어|아|여|와|워|해|돼|져|려|라|가|겨|켜|쳐|혀|야|예|네|음|함|됨|임|옴|김|짐|림)|있다|없다|[가-힣]다)(?:요)?$");
  private static final Pattern QUESTION = Pattern.compile("왜|어떻게|어떤|어느|무엇|무슨|뭐|뭔|어디|누가|언제|얼마|몇|이해|궁금|알고\\s*싶|모르|헷갈");

  /** 묻거나 시키지 않고 잘못된 일만 말한 문장인가: 「삭제했는데 계속 남아 있어」 「색이 안 나오는 게 있어요」. */
  static boolean symptom(String raw) {
    String s = raw.strip();
    if (s.endsWith("?")) return false;
    s = s.replaceAll("[~.\\sㅋㅎㅠㅜ]+$", "");
    return BROKEN.matcher(s).find() && !QUESTION.matcher(s).find() || WRONG.matcher(s).find() && STATED.matcher(s).find() && !QUESTION.matcher(s).find() && !TELL.matcher(s).find();
  }

  /** 잘못된 일을 말한 문장이 있는가. */
  public static boolean symptoms(String text) {
    for (String raw : text.split(SENTENCE)) if (symptom(raw)) return true;
    return false;
  }

  private static final String SENTENCE = "[\\n!]|\\.(?=\\s|$)|(?<=\\?)";

  /** 고쳐 달라는 문장인가. */
  private static boolean demands(String raw) {
    String s = raw.strip().replaceAll("추가로", "");
    boolean mark = s.endsWith("?");
    s = s.replaceAll("[?~.\\sㅋㅎㅠㅜ]+$", "");
    if (s.isEmpty() || TELL.matcher(s).find() && !shows(s) && !symptom(raw)) return false;
    if (symptom(raw) || can(s)) return true;
    // 「왜 필요해?」 는 해 달라는 말이 아니다.
    boolean end = REQUEST.matcher(s).find() && !(s.endsWith("해") && (mark || WHY.matcher(s).find()));
    if (WANTED.matcher(s).find() && !mark && !ASKS.matcher(s).find() || BROKEN.matcher(s).find() && !mark && !WHY.matcher(s).find() && !s.contains("이해")) return true;
    if (s.matches(".*(?:줘|주세요|줘요)$") && !ANSWER.matcher(s).find()) return true;
    return DO.matcher(s).find() && end || CHANGE.matcher(s).find() && (end || !mark && !ASKS.matcher(s).find());
  }

  /** 지우거나 빼라는 말. asked 는 해 달라는 말이라 무엇이든 지우라는 것이고, 나머지(한다 · 하고)는 「주문을 삭제한다」 처럼 만들 기능일 수 있다. */
  private static final Pattern REMOVES = Pattern.compile("(?m)(?<asked>(?:삭제|제거)\\s*(?:좀\\s*)?(?:해\\s*(?:줘|주세요|주십|달라|버려)|하세요|하십시오|하자|하라|부탁|하고\\s*싶)|제거(?=\\s*(?:[.!,;)]|$))|빼\\s*(?:줘|주세요|주십|자|라|버려|고\\s*싶)|지(?:워\\s*(?:줘|주세요|주십|라|버려)|우(?:자|세요|고\\s*싶))|없애\\s*(?:줘|주세요|주십|자|라|버려|고\\s*싶))"
                                                         + "|(?:삭제|제거)\\s*(?:하고|한다|합니다|함|할\\s*것|필요)|삭제(?=\\s*(?:[.!,;)]|$))|(?<cut>빼(?:고|기)|뺀다|뺍니다|뺌|지우고|지운다|지웁니다|없애고|없앤다|없앱니다)");
  private static final Pattern TAIL = Pattern.compile("[`'\"」)]*\\s*(?:을|를|은|는|이|가|도|만)?\\s*(?:좀|모두|전부|다|같이|함께|바로)?\\s*$");
  /** 코드에만 있는 것의 이름으로 끝나는 말. */
  private static final Pattern CODE_WORD = Pattern.compile("(?:칼럼|컬럼|필드|조건|조건문|메서드|메소드|함수|주석|버튼|단추|쿼리|파라미터|변수|상수|어노테이션|임포트|태그|속성|별칭|조인|정렬|구문|블록|클래스|로직|기능|체크박스|팝업|부분|줄|호출|의존성|검증|이거|이것|그거|여기)$|^[`'\"@]*(?!TB_|T_)[A-Za-z_$][\\w$.@()]*$");
  /** 데이터의 이름이기도 해, 삭제가 아니라 빼거나 지우라고 할 때만 코드로 보는 말. */
  private static final Pattern MAYBE_CODE = Pattern.compile("(?:코드|로그|파일|항목|메뉴|처리|탭|링크)$");
  private static final Pattern UNUSED = Pattern.compile("중복(?:된|되는)?\\s*코드|안\\s*쓰|쓰지\\s*않|쓰이지|사용\\s*(?:하지|안)|미사용|불필요|필요\\s*없");
  /** 「SELECT 에서 비고를」 처럼 코드의 어디에서 빼는지 적은 말. */
  private static final Pattern FROM_CODE = Pattern.compile("(?:SELECT|INSERT|UPDATE|WHERE|목록|쿼리|화면|그리드|표|폼|엑셀|매퍼|DTO|VO|응답)\\s*(?:절|문|항목)?\\s*에서\\s+\\S");
  /** 값에서 빼는 것이라 코드를 지우라는 말이 아니다. */
  private static final Pattern VALUES = Pattern.compile("(?:공백|빈칸|여백|하이픈|대시|중복|문자|쉼표|콤마|개행|줄바꿈|소수점|(?<!조)건|행|데이터)$");
  private static final Pattern WHEN = Pattern.compile("누르면|클릭|(?:선택|체크)[한된]|(?:삭제|취소|탈퇴|해지|반려|만료)[한된](?!\\s*(?:칼럼|컬럼|필드|메서드|변수))|일괄|여러\\s*건|하면|되면");
  /** 데이터를 지울 때 같이 할 일을 말한 것. */
  private static final Pattern DELETES = Pattern.compile("(?:삭제|탈퇴|취소|해지)(?:할\\s*때|하면|되면)|(?:지우|없애)면|지울\\s*때");

  /** 코드를 지우라고 한 일인가. 「삭제 기능 추가」 · 「삭제 여부」 · 「주문을 삭제한다」 · 「취소 건은 빼고 합계」 처럼 만들 기능이나 값을 말한 것은 아니다. */
  public static boolean removes(String text) {
    for (Matcher m = REMOVES.matcher(text); m.find(); ) {
      int from = m.start();
      while (from > 0 && ".!?\n:：;,".indexOf(text.charAt(from - 1)) < 0) from--;
      String clause = text.substring(from, m.start());
      String what = TAIL.matcher(clause.stripTrailing()).replaceFirst("");
      what = what.substring(Math.max(what.lastIndexOf(' '), what.lastIndexOf('\t')) + 1);
      if (VALUES.matcher(what).find()) continue;
      if (CODE_WORD.matcher(what).find() || UNUSED.matcher(clause).find()) return true;
      if (DELETES.matcher(clause).find()) continue;
      boolean asked = m.group("asked") != null;
      if ((asked || m.group("cut") != null) && (MAYBE_CODE.matcher(what).find() || FROM_CODE.matcher(clause).find())) return true;
      if (asked && !WHEN.matcher(clause).find()) return true;
    }
    return false;
  }

  private static final Pattern ADDED = Pattern.compile("(?<![\\w$.])([a-z][\\w$]*)(?:\\s*\\([^)]*\\))?[`'」]?\\s*(?:\\([^)]*\\)\\s*)?(?:필드|메서드|프로퍼티|속성|변수)[을를]?\\s*(?:새로\\s*)?(?:추가|만든|만들|선언|생성)");

  /** 수정 내용이 새로 넣는다고 한 필드 · 메서드 이름들. */
  public static Set<String> added(String task) {
    Set<String> out = new LinkedHashSet<>();
    Matcher m = ADDED.matcher(task);
    while (m.find()) out.add(m.group(1));
    return out;
  }

  /** 폴더는 다른데 이름이 같은 자바 파일을 둘 이상 고친다고 한 것들의 경로. */
  public static List<String> twins(List<String> paths) {
    List<String> out = new ArrayList<>();
    for (String a : paths) {
      String name = a.substring(a.lastIndexOf('/') + 1);
      for (String b : paths) if (!a.equals(b) && name.endsWith(".java") && b.endsWith("/" + name) && !out.contains(a)) out.add(a);
    }
    return out;
  }

  private static Set<String> wanted(String request) {
    Set<String> out = new LinkedHashSet<>();
    Matcher m = CLASS.matcher(request);
    while (m.find()) {
      // 나중에 한 말이 앞에 한 말을 이긴다.
      if (UNWANTED.matcher(request.substring(m.end())).find()) out.remove(m.group());
      else out.add(m.group());
    }
    return out;
  }

  private static void add(List<Step> steps, StringBuilder title, List<String> paths, boolean fresh, StringBuilder task, StringBuilder why) {
    for (String p : paths) {
      int same = -1;
      for (int i = 0; i < steps.size(); i++) if (steps.get(i).path().equals(p)) same = i;
      if (same < 0) steps.add(new Step(title.toString(), p, fresh, task.toString(), why.toString()));
      // 같은 파일을 두 단계로 적었으면 한 단계로 모은다.
      else {
        Step s = steps.get(same);
        steps.set(same, new Step(s.title().isEmpty() ? title.toString() : s.title(), p, s.fresh(), lines(s.task(), task.toString()), lines(s.why(), why.toString())));
      }
    }
    title.setLength(0);
    task.setLength(0);
    why.setLength(0);
  }

  private static String lines(String a, String b) { return a.isEmpty() ? b : b.isEmpty() || a.contains(b) ? a : a + "\n" + b; }

  private static void join(StringBuilder b, String more) {
    if (more.isEmpty()) return;
    if (!b.isEmpty()) b.append('\n');
    b.append(more);
  }

  /** 「파일:」 뒤의 경로들. 확장자가 없으면 적은 그대로 하나. */
  private static List<String> files(String value) {
    Set<String> out = new LinkedHashSet<>();
    Matcher m = FILE.matcher(value);
    while (m.find()) out.add(slash(m.group()));
    String all = slash(NEW.matcher(value).replaceAll("").strip());
    return !out.isEmpty() ? List.copyOf(out) : all.isEmpty() ? List.of() : List.of(all);
  }

  private static String slash(String path) { return path.replace('\\', '/').replaceFirst("^(?:\\./|/)+", ""); }

  /** 다시 AI 에게 보일 때의 글. 사용자가 고친 계획도 같은 꼴로 보낸다. */
  public String text() {
    StringBuilder b = new StringBuilder();
    if (!questions.isEmpty()) {
      b.append("### 물어볼 것\n");
      for (String q : questions) b.append("- ").append(q).append('\n');
    }
    if (!steps.isEmpty()) b.append("### 계획\n").append(list(steps));
    return b.toString().stripTrailing();
  }

  /** 코드 이름으로 볼 것: 메서드() · camelCase · 밑줄 · 점으로 이은 이름 · 파일 이름. */
  private static final Pattern NAMED = Pattern.compile("(?<![\\w$./])[A-Za-z_$][\\w$]*(?:[./-][\\w$]+)*(?:\\(\\))?(?![\\w$])");
  private static final Pattern CODED = Pattern.compile(".*(?:\\(\\)|[a-z\\d][A-Z]|_|\\w\\.\\w).*");
  private static final Pattern FIRST = Pattern.compile("^([A-Za-z_$][\\w$.]*)(?=\\s*[:：])");

  /** 카드에 보일 수정 내용: 한 줄에 하나씩, 코드 이름은 `코드` 로 감싼 마크다운. */
  public static String markdown(String task) {
    StringBuilder b = new StringBuilder();
    for (String raw : task.split("\n")) {
      String line = raw.strip().replaceFirst("^(?:[-•]|\\d{1,2}[.)])\\s+", "");
      if (line.isEmpty()) continue;
      Matcher first = FIRST.matcher(line);
      String head = first.find() ? "`" + first.group(1) + "`" : "";
      String rest = NAMED.matcher(line.substring(head.isEmpty() ? 0 : first.end())).replaceAll(m -> Matcher.quoteReplacement(CODED.matcher(m.group()).matches() ? "`" + m.group() + "`" : m.group()));
      b.append("- ").append(head).append(rest).append('\n');
    }
    return b.toString();
  }

  private static String list(List<Step> steps) {
    StringBuilder b = new StringBuilder();
    int n = 0;
    for (Step s : steps) {
      b.append(++n).append(s.fresh() ? ". 새 파일: " : ". 파일: ").append(s.path()).append('\n');
      if (!s.title().isBlank()) b.append("   제목: ").append(s.title()).append('\n');
      b.append("   수정 내용: ").append(s.task().replace("\n", "\n   ")).append('\n');
      if (!s.why().isBlank()) b.append("   수정 이유: ").append(s.why().replace("\n", "\n   ")).append('\n');
    }
    return b.toString();
  }

  /** AI 가 달라고 한 이름들. 코드 안의 글은 보지 않는다. */
  public static List<String> needs(String answer) {
    Set<String> out = new LinkedHashSet<>();
    Matcher m = NEED.matcher(FENCED.matcher(THINK.matcher(answer.replace("\r", "")).replaceAll("")).replaceAll(""));
    while (m.find()) {
      String before = null;
      // 「없음」 · 설명 괄호는 이름이 아니다.
      String line = AiLines.opened(m.group(1).replaceAll("[`*「」\"']", "")).replaceAll("\\((?!\\s*\\))[^)]*\\)", " ");
      for (String part : line.split("[,、·]|\\s+및\\s+|\\s+와\\s+|\\s+과\\s+")) {
        Matcher n = NAME.matcher(part);
        // 「A.java 10~20, 50~60」 의 뒤 범위는 앞 파일의 것이다.
        AiLines.Range more = before == null ? null : AiLines.after(part);
        if (more != null) out.add(new AiLines.Want(before, more).toString());
        if (more != null || !n.find()) continue;
        String name = n.group().replaceAll("\\(\\s*\\)$", "").replace('#', '.').replaceAll("[./-]+$", "");
        if (name.length() > 1 && name.matches(".*[A-Za-z].*")) {
          out.add(new AiLines.Want(name, AiLines.after(part.substring(n.end()))).toString());
          before = name;
        }
      }
    }
    return AiCuts.first(List.copyOf(out), NEEDS, "달라고 한 이름");
  }

  /** AI 가 찾아 달라고 한 낱말들. 코드 안의 글은 보지 않는다. */
  public static List<String> searches(String answer) { return searches(answer, false); }

  /** @param exact 도구 호출로 받은 검색이다. 꾸밈 글자가 없으니 한 줄을 그대로 한 검색으로 읽는다(정규식의 「*」 · 괄호 · 쉼표를 지우지 않는다) */
  public static List<String> searches(String answer, boolean exact) {
    Set<String> out = new LinkedHashSet<>();
    Matcher m = SEARCH.matcher(FENCED.matcher(THINK.matcher(answer.replace("\r", "")).replaceAll("")).replaceAll(""));
    while (m.find()) {
      for (String part : exact ? new String[] {m.group(1)} : m.group(1).replaceAll("[`「」\"']|(?<!\\.)\\*", "").replaceAll("(?<!\\\\)\\([^)]*\\)", " ").split("[,、]")) {
        String word = part.strip();
        if (word.length() > 1 && !word.equals("없음")) out.add(word);
      }
    }
    return AiCuts.first(List.copyOf(out), NEEDS, "달라고 한 검색");
  }

  /** 화면에 적을, 달라고 한 이름과 찾을 낱말들. */
  public static String wanted(List<String> names, List<String> searches) {
    List<String> out = new ArrayList<>(names);
    for (String s : searches) out.add("「" + s + "」");
    return String.join(", ", out.subList(0, Math.min(SHOW, out.size()))) + (out.size() > SHOW ? " 외 " + (out.size() - SHOW) + "개" : "");
  }

  /** 소스만 달라고 한 답인가. 수정 내용까지 답했으면 그 답을 쓴다. */
  public static boolean onlyNeeds(String answer) {
    if (needs(answer).isEmpty() && searches(answer).isEmpty()) return false;
    String rest = THINK.matcher(answer).replaceAll("");
    return !rest.contains("```") && !rest.contains("<<<<<") && parse(answer).steps().isEmpty() && parse(answer).questions().isEmpty();
  }

  // ---------------------------------------------------------------- 단계마다 코드를 묻는 글

  private static final String RULES = """
      너는 웹 프로젝트의 소스를 잘 아는 개발자다. [계획] 의 단계를 하나씩 코드로 만든다. 지금은 [이번 파일] 하나만 한다.
      규칙:
      - [수정 내용] 에 적힌 것만 한다. 상관없는 코드 · 주석 · 정리는 손대지 않는다.
      - 프로젝트에 이미 있는 소스의 구조 · 어노테이션 · 들여쓰기 · 이름 짓는 방식을 그대로 따른다.
      - [앞에서 고친 것] 에 있는 필드 · 메서드 · 쿼리 id 이름을 그대로 쓴다.
      - [실제 메서드] 에 적힌 클래스에서는 거기 있는 메서드와 [앞에서 고친 것] 에서 더한 것만 부른다. 모르는 메서드 · 클래스를 지어내지 않는다.
      - [테이블] 은 DB 에서 읽은 실제 테이블이다. SQL 의 테이블 · 칼럼은 거기 있는 이름을 쓴다. 요청에서 새로 만든다고 한 것만 예외다.
      - SELECT 의 칼럼 이름이 자바 필드와 다르면 필드에 맞는 별칭을 붙인다. MyBatis 의 부등호만 CDATA 로 감싼다. 문장 전체를 감싸면 <if> 같은 태그가 동작하지 않는다.
      - 쿼리에서 계산할 수 없는 것(자바 유틸로 하라는 것)은 쿼리에 넣지 않는다.
      - 값을 담는 필드의 타입은 그 값을 주는 메서드의 반환형과 같게 한다. null 일 수 있는 값에 intValue() 를 부르거나 기본형(int · long)에 바로 담지 않는다.
      - boolean 필드 이름은 is 를 빼고 짓는다(overdue). getter 가 isOverdue() 면 화면에는 overdue 로 나간다. 화면은 그 이름으로 읽는다.
      - 쿼리가 조회하던 칼럼 · 화면이 보이던 값은 지우라고 하지 않았으면 그대로 둔다.
      - 새로 쓰는 클래스의 import 도 빠뜨리지 않는다.
      """ + AiPrompt.COMMENTS;
  private static final String WHOLE_FILE = """
      답은 새 파일의 글 전체를 ``` 코드 블록 하나에 담는다. 줄이거나 「나머지는 같음」 으로 적지 않는다. 설명은 쓰지 않는다.
      """;

  /** 만드는 중인 파일 하나. text 가 비었으면 아직 없는 새 파일. */
  public static String system(boolean fresh, String projectRules, DbKind kind) {
    return RULES + "- SQL 은 " + (kind == null ? "지금 소스의 쿼리와 같은 DB(모르면 Oracle)" : kind.label) + " 문법으로 쓴다. 그 DB 에 없는 함수를 쓰지 않는다.\n" + AiPrompt.sqlStyle(kind) + NEED_RULE + (fresh ? WHOLE_FILE : AiEdits.FORMAT) + (projectRules.isBlank() ? "" : "\n[프로젝트 규칙]\n" + projectRules.strip() + "\n");
  }

  /**
   * 단계 하나를 묻는 글. 앞부분(요청 · 계획 · 테이블 · 앞에서 고친 것)은 단계마다 뒤로만 늘어나, 엔진이 앞에서 읽은 것을 다시 읽지 않는다.
   *
   * @param request 요청과, 계획을 세우며 주고받은 말
   * @param before  앞 단계에서 AI 가 답한 것들
   * @param known   이 단계에 쓸 실제 메서드 · 관련 소스. 없으면 빈 글
   * @param now     지금 글(긴 파일이면 줄인 것). 새 파일이면 빈 글
   */
  public static String user(String request, List<Step> all, String tables, List<NewFile> before, String known, Step step, String now) {
    StringBuilder b = new StringBuilder("[요청]\n").append(request.strip()).append("\n\n[계획]\n").append(list(all)).append('\n');
    if (!tables.isBlank()) b.append(tables.strip()).append("\n\n");
    if (!before.isEmpty()) {
      b.append("[앞에서 고친 것]\n");
      NewFile.before(b, before);
    }
    if (!known.isBlank()) b.append(known.strip()).append("\n\n");
    b.append(step.fresh() ? "[이번 파일] 새로 만든다\n" : "[이번 파일]\n").append(step.path());
    if (!now.isEmpty()) b.append("\n\n[지금 글]\n").append(now);
    return b.append("\n\n[수정 내용]\n").append(step.task().isBlank() ? "[요청] 과 [계획] 에서 이 파일에 필요한 것을 한다." : step.task().strip()).append('\n').toString();
  }

  /** 빌드 에러 · 실패한 테스트를 고치게 이어 묻는 글. */
  public static String errors(String path, String errors, String now) {
    return "[빌드 에러] 지금까지 고친 소스를 빌드하고 테스트했더니 에러가 났다.\n" + errors.strip() + "\n\n[이번 파일]\n" + path + "\n\n[지금 글]\n" + now
           + "\n\n[수정 내용]\n위 에러 가운데 이 파일에서 고쳐야 할 것을 고친다. 에러를 없애려고 수정 내용을 지우거나 코드를 주석으로 막지 않는다. 테스트의 예상 값을 바꾸거나 테스트를 빼지 않는다."
           + " 원인이 다른 파일에 있으면 고칠 묶음을 쓰지 말고 「고칠 파일: 파일이름」 한 줄만 쓴다.\n";
  }

  private static final Pattern OTHER = Pattern.compile("(?m)^\\s*\\**고칠 파일\\**\\s*[:：]\\s*(.+)$");

  /** 원인이 다른 파일에 있다고 답했으면 그 파일. 아니면 빈 글. */
  public static String other(String answer) {
    String a = THINK.matcher(answer).replaceAll("");
    Matcher m = OTHER.matcher(a);
    if (a.contains("<<<<<") || !m.find()) return "";
    List<String> f = files(m.group(1).replaceAll("[`*]", ""));
    return f.isEmpty() ? "" : f.get(0);
  }

  /** 답의 고친 묶음을 넣는다. whole 이 false 면 줄여 보낸 글이라 파일 전체 답은 받지 않는다(보내지 않은 코드가 사라진다). */
  public static AiEdits.Result apply(String text, boolean whole, String answer) { return AiEdits.apply(text, answer, whole ? FixFile.MAY_LOSE : -1); }

  /** 답에서 넣지 못한 묶음 · 지어낸 이름을 짚어 한 번 더 묻는 글. */
  public static String again(String text, List<String> failed, List<String> invented, List<String> strange, List<String> absent, List<String> doubts, int errorLine) {
    StringBuilder b = new StringBuilder();
    if (!failed.isEmpty()) {
      b.append("아래 묶음은 [지금 글] 에서 자리를 찾지 못했거나 여러 곳이다. SEARCH 에는 [지금 글] 에 있는 줄을 빈칸까지 그대로, 한 곳만 맞게 앞뒤 줄까지 적는다.\n");
      for (String f : failed) b.append(f.length() > SHOWN ? f.substring(0, SHOWN) + "…" : f.strip()).append("\n---\n");
      StringBuilder near = new StringBuilder();
      for (String f : failed) {
        String lines = AiEdits.nearest(text, MARKS.matcher(f).replaceAll(""));
        if (!lines.isEmpty() && near.indexOf(lines) < 0) near.append(lines).append("---\n");
      }
      if (!near.isEmpty()) b.append("[지금 글] 에서 비슷한 줄이다. 앞의 「숫자: 」 는 줄 번호라 SEARCH 에 적지 않는다.\n").append(near);
    }
    if (!invented.isEmpty()) b.append("이 답이 부른 메서드가 소스에 없다: ").append(String.join(" / ", invented)).append("\n실제로 있는 것으로 바꾼다.\n");
    if (!strange.isEmpty()) b.append("이 답이 쓴 칼럼 · 테이블 · 함수가 DB 에 없다: ").append(String.join(", ", strange)).append(". [테이블] 에 있는 이름과 그 DB 에 있는 함수로 바꾼다.\n");
    if (!absent.isEmpty()) b.append("이 답이 쓴 이름이 프로젝트 소스와 [앞에서 고친 것] 어디에도 없다: ").append(String.join(", ", absent)).append(". 비슷한 뜻의 실제 이름으로 바꾼다. 요청에서 새로 만든다고 한 이름만 그대로 쓴다.\n");
    for (String d : doubts) b.append(d).append('\n');
    if (errorLine > 0) b.append("고친 글의 ").append(errorLine).append("번째 줄에 문법 에러가 있다. 괄호 · 태그 짝을 맞춘다.\n");
    return b.append("[지금 글] 에서 고칠 묶음을 처음부터 모두 다시 쓴다.").toString();
  }

  private static final int SHOWN = 600;
  /** 쓰다 끊긴 묶음의 첫 줄과, 가운데 줄부터 끝까지. 나머지가 찾던 줄들이다. */
  private static final Pattern MARKS = Pattern.compile("(?s)\\A\\s*<{5,}[^\\n]*(?:\\n|\\z)|(?m:^)[ \\t]*={5,9}[ \\t]*(?:\\n.*|\\z)");

  private static final Pattern CODE = Pattern.compile("(?ms)^[ \\t]*```[^\\n]*\\n(.*?)^[ \\t]*```[ \\t]*$");

  /** 글에서 가장 마지막에 적은 파일 이름 뒤의 글이 이러면, 그 파일을 말만 한 것이 아니라 그 파일에 넣는다는 말이다. */
  private static final Pattern INTO = Pattern.compile("^[`*\"'」)]*\\s*(?:파일)?\\s*(?:[:：(]|$|의\\s|에(?!서|\\s*(?:더한|추가한|있는|만든|적은))|[을를]\\s)");

  /**
   * 답에서 다른 파일에 넣을 묶음을 뺀 것.
   *
   * @param name 이번 파일의 이름
   * @param fits (파일 이름, 묶음) 이 그 파일에 들어가는가. 모르는 파일이면 null
   * @param left 뺀 묶음마다 [파일 이름, 묶음]
   */
  public static String mine(String answer, String name, BiFunction<String, String, Boolean> fits, List<String[]> left) {
    String a = THINK.matcher(answer.replace("\r", "")).replaceAll("");
    StringBuilder out = new StringBuilder();
    int from = 0;
    // 파일 이름 없이 이어 쓴 묶음은 앞 묶음과 같은 파일의 것이다.
    String at = "";
    boolean into = false;
    for (int[] b : AiEdits.blocks(a)) {
      String above = a.substring(from, b[0]);
      out.append(above);
      String block = a.substring(b[0], b[1]);
      from = b[1];
      String last = "";
      for (String l : above.split("\n")) if (!l.isBlank() && !l.strip().startsWith("```")) last = l;
      if (!last.isEmpty()) at = "";
      for (Matcher m = FILE.matcher(last); m.find(); ) {
        String file = slash(m.group());
        file = file.substring(file.lastIndexOf('/') + 1);
        if (at.equals(name)) continue;
        at = file;
        into = INTO.matcher(last.substring(m.end())).find();
      }
      Boolean other = at.isEmpty() || at.equals(name) ? Boolean.FALSE : fits.apply(at, block);
      boolean here = other == null || other ? Boolean.TRUE.equals(fits.apply(name, block)) : true;
      if (here && !(Boolean.TRUE.equals(other) && into)) out.append(block);
      else left.add(new String[]{at, block});
    }
    return out.append(a.substring(from)).toString();
  }

  /** 자바는 파일과 이름이 같은 타입을, XML 은 태그를 쓴 코드만 그 파일의 것이다. */
  private static boolean fits(String name, String code) {
    if (name.endsWith(".java")) return Pattern.compile("(?m)^(?!\\s*+(?:\\*|//|/\\*)).*\\b(?:class|interface|enum|record)\\s+" + Pattern.quote(name.replaceFirst("\\.java$", "")) + "\\b").matcher(code).find();
    return !name.endsWith(".xml") || code.stripLeading().startsWith("<");
  }

  /** 새 파일 name 의 답에서 코드. 블록이 여럿이면 그 파일의 것 가운데 가장 긴 것, 그 파일의 것이 없거나 끊겼거나 줄여 적었으면 null. */
  public static String fresh(String answer, String name) {
    String a = THINK.matcher(answer.replace("\r", "")).replaceAll("");
    String best = null;
    int end = 0;
    Matcher m = CODE.matcher(a);
    while (m.find()) {
      end = m.end();
      if (fits(name, m.group(1)) && (best == null || m.group(1).length() > best.length())) best = m.group(1);
    }
    if (best == null || best.isBlank() || a.substring(end).contains("```") || AiEdits.elided("", best)) return null;
    return best.stripTrailing() + "\n";
  }
}
