package ei.db.ai;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** AI 가 후보 몇 개로 시작해, 검색하고 읽으며 원인을 찾은 뒤에 답하게 하는 글. */
public final class AiDig {
  private AiDig() {}

  /** 처음에 붙이는 소스와, 한 번에 더 보내는 소스의 길이(글자). 나머지 자리는 AI 가 찾아 읽는다. */
  public static final int FIRST = 48_000;
  public static final int READ = 16_000;
  /** 작은 엔진에서는 처음에 채우는 길이와 한 번에 보내는 길이를 자리의 이만큼으로 줄인다. */
  private static final int FIRST_SHARE = 3;
  private static final int READ_SHARE = 6;
  /** AI 가 한 차례에 달라고 할 수 있는 검색 · 읽기의 수. */
  private static final int ASK_SHARE = 8;
  /** AI 가 짚어 달라고 한 것에 한 차례에 쓰는 길이는 자리의 이만큼까지다. 파일 하나가 한 차례를 다 써서 같이 달라고 한 검색이 빠지지 않게 넉넉히 둔다. */
  private static final int ASK_ROOM = 3;
  /** 한 번 더 보낸 뒤에도 이만큼은 넘기지 않는다. 자리의 85% 쯤에서 메모를 정리하게 된다. 일찍 정리할수록 읽은 것을 자주 잃는다. */
  private static final double PEAK = 0.9;
  /** 메모를 정리한 뒤에도 그대로 남기는 마지막 주고받은 글의 길이(글자)와, 작은 엔진에서 자리의 몫. */
  private static final int TAIL = 40_000;
  private static final int TAIL_SHARE = 8;
  /** 검색 · 읽기를 되풀이하는 수. */
  public static final int ROUNDS = 40;
  /** 새로 보낸 것이 없는 검색 · 읽기가 이만큼 이어지면 그만 찾게 한다. */
  public static final int IDLE = 3;
  /** 답을 쓸 때 고칠 곳의 소스를 붙이는 길이(글자). */
  public static final int PLACES = 90_000;
  /** 한 번의 답(생각 글 포함)에 쓰게 두는 토큰. 끝내지 못하고 되풀이하는 모델을 멈춘다. 실제로 잰 가장 긴 답(사진 읽기 2,500 · 찾는 한 차례 2,500 · 코드 쓰기 16,000)보다 넉넉히 둔다. */
  /**
   * 원인을 찾는 차례의 답을 받는 도구들. 엔진이 이 틀에 맞는 호출만 내게 하므로 모델마다 적는 모양이 달라도 읽을 수 있다.
   * 받은 호출은 Moa 가 읽는 줄(메모: · 필요: · 검색: · 판정: · 질문: · 원인: · 고칠 곳:)로 바꾼다.
   */
  public static final AiChat.Tools TOOLS = new AiChat.Tools("""
      [{"type":"function","function":{"name":"note","description":"읽은 소스에서 확인한 사실을 메모에 남긴다. 「파일 이름과 줄이나 메서드, 사실」 로 적는다. 소스를 읽은 차례마다 다른 도구와 같이 부른다.","parameters":{"type":"object","properties":{"text":{"type":"string"}},"required":["text"]}}},
      {"type":"function","function":{"name":"read_file","description":"소스를 읽는다(「필요:」 와 같다). path 는 파일이름.확장자, 클래스이름.메서드이름, 매퍼파일이름.쿼리id 가운데 하나. from · to 는 수천 줄짜리 파일에서 줄 범위로 읽을 때만 준다. 여러 개를 한 번에 부른다.","parameters":{"type":"object","properties":{"path":{"type":"string"},"from":{"type":"integer"},"to":{"type":"integer"}},"required":["path"]}}},
      {"type":"function","function":{"name":"search","description":"프로젝트에서 글자를 찾는다(「검색:」 과 같다). text 는 소스에 적힌 그대로. 「글자1 | 글자2」 는 어느 하나라도 든 줄. 정규식도 되고, 「.*」 는 쿼리 · 메서드 하나 안에서 여러 줄에 걸쳐 맞는다(「\\\\(SELECT.*FROM 테이블이름」 으로 그 테이블을 읽는 서브쿼리를 모두 찾는다). scope 는 그 안에서만 찾을 파일 이름이나 폴더(「*Service.java」 처럼). 서로 이어진 검색은 한 번에 여러 개 부른다.","parameters":{"type":"object","properties":{"text":{"type":"string"},"scope":{"type":"string"}},"required":["text"]}}},
      {"type":"function","function":{"name":"ask_user","description":"소스로는 정할 수 없는 것을 사용자에게 묻는다(「질문:」 과 같다). 물을 기회는 한 번뿐이라 정해 줄 것이 여럿이면 한 번에 여러 개 부른다. 동작을 바꿔 달라는 요청이면 질문마다 추천과 까닭을 같이 적는다.","parameters":{"type":"object","properties":{"question":{"type":"string"}},"required":["question"]}}},
      {"type":"function","function":{"name":"judge","description":"Moa 가 [판정할 것] 으로 번호를 붙여 물은 것에 답한다(「판정 번호: 맞음 — 까닭」 과 같다). 묻지 않았으면 부르지 않는다. 번호마다 하나씩, 물은 것을 모두 넣는다. reason 에는 그렇게 본 까닭을 소스에 적힌 조건 · 줄로 적는다.","parameters":{"type":"object","properties":{"items":{"type":"array","items":{"type":"object","properties":{"no":{"type":"integer"},"verdict":{"type":"string","enum":["맞음","아님","모름"]},"reason":{"type":"string"}},"required":["no","verdict","reason"]}}},"required":["items"]}}},
      {"type":"function","function":{"name":"finish","description":"원인을 읽은 줄로 설명할 수 있을 때만 부른다(「원인:」 과 「고칠 곳:」 을 쓰는 것과 같다). 더 읽어야 하면 부르지 않는다. cause 에는 근거가 된 파일 이름과 줄 번호나 메서드 · 쿼리 id 를 같이 적고, 읽지 않고 짐작한 부분은 「확인 안 됨:」 으로 적는다. cause 는 원인(설명 · 검토 질문이면 지금 소스가 그 일을 어떻게 하는지, 새 기능이면 지금 있는 것과 없는 것), places 는 고칠 파일 · 클래스.메서드 · 매퍼.쿼리id 와 거기서 바꿀 것(새 기능이면 본뜰 파일과 새로 만들 파일).","parameters":{"type":"object","properties":{"cause":{"type":"string"},"places":{"type":"array","items":{"type":"string"}}},"required":["cause","places"]}}}]
      """.strip(), AiDig::said);

  /** finish 도구가 남기는 줄의 앞머리. */
  public static final String CAUSE_HEAD = "원인:";
  private static final Pattern HEADS = Pattern.compile("(?m)^[ \\t>]*(?:#+[ \\t]*\\**|\\*\\*)[ \\t]*(원인|고칠 곳)[ \\t]*\\**[ \\t]*[:：]?[ \\t]*\\**[ \\t]*$");

  /** 글로 받은 답의 「## 원인」 「**고칠 곳**」 제목을 Moa 가 읽는 「원인:」 「고칠 곳:」 으로. */
  public static String heads(String text) { return HEADS.matcher(text).replaceAll("$1:"); }
  /** 읽을 것도 원인도 없이 끝낸 답에 이어 가라고 하는 횟수와 글. */
  public static final int PUSHES = 2;
  public static final String GO_ON = "아직 끝나지 않았다. 더 읽어야 하면 read_file · search 를 부르고, 원인을 읽은 줄로 설명할 수 있으면 finish 를 부른다. note 만 부르고 끝내지 않는다.";

  /** 코드를 쓴 뒤, 요청과 사용자가 답한 조건을 코드의 조건식과 견주게 하는 글. */
  public static final String MATCH = """
      [Moa 확인] 아래 「사용자가 쓴 글」 에 적힌 조건을 하나씩, 방금 쓴 코드와 견준다. 「요청:」 에는 사용자가 쓴 글에 있는 말만 옮긴다. 내가 세운 계획 · 고칠 곳은 요청이 아니다.
      조건은 개수 · 범위 · 「~일 때만」 · 「이상 / 이하 / 초과 / 미만」 · 상태 · 대상 · 「유지 / 삭제」 같은 것이다.
      - 조건마다 한 줄로 쓴다: 「- 요청: (요청의 말 그대로) / 코드: (그 조건을 쓴 코드 한 줄) / 같음」 또는 「… / 다름: (어떻게 다른지)」.
      - 요청보다 넓거나 좁게 쓴 것은 다름이다. 값이 없을 때 · 0개일 때 · 경계값에서 요청과 다르게 움직이면 다름이다.
      - 요청에 없는 조건을 코드에 더했으면 그것도 한 줄로 적고 다름이라고 쓴다.
      - 다름이 없으면 줄들 뒤에 「모두 같음」 한 줄을 쓰고 끝낸다. 코드를 다시 쓰지 않는다.
      - 다름이 있으면 그 묶음만 다시 쓴다. SEARCH 는 앞에서 쓴 그 묶음의 SEARCH 와 글자 하나 다르지 않게 쓰고 REPLACE 만 고친다. 다름이 아닌 묶음은 다시 쓰지 않는다.
      """;

  // shortcut: 조건을 말하는 낱말로만 가린다. 놓치는 요청이 보이면 낱말을 더하거나 늘 견주게 한다.
  private static final Pattern CONDITION = Pattern.compile("\\d|일\\s*때|때만|에만|경우|이상|이하|초과|미만|유지|제외|포함|모두|전부|상관없이|빼고|말고|아니");

  /** 사용자가 쓴 글에 코드와 견줄 조건이 있는가. 증상만 적은 글은 견줄 것이 없다. */
  public static boolean conditional(String said) { return CONDITION.matcher(said).find(); }

  /** 견주기 차례에 보내는 글. said 는 사용자가 쓴 요청과 답. */
  public static String match(String said) { return MATCH + "\n사용자가 쓴 글:\n" + said.strip() + "\n"; }

  private static final Pattern DIFFERS = Pattern.compile("(?m)^\\s*[-*]\\s*요청\\s*[:：].*/\\s*다름.*$");

  /** 견준 답에서 「다름」 이라고 적은 줄들. */
  public static List<String> differs(String reply) {
    List<String> out = new ArrayList<>();
    Matcher m = DIFFERS.matcher(reply);
    while (m.find()) out.add(m.group().strip().replaceFirst("^[-*]\\s*", ""));
    return out;
  }

  /** 앞에서 원인을 이미 적었는데 메모만 남겼을 때. 할 일이 없어 읽은 곳을 다시 달라고 하지 않게 한다. */
  public static final String GO_ON_KNOWN = "아직 끝나지 않았다. 원인은 앞에서 이미 적었다. 더 확인할 것이 없으면 finish 를 그 원인과 고칠 곳으로 부른다. 이미 읽은 파일 · 줄은 다시 달라고 하지 않는다. 아직 읽지 않은 곳이 꼭 필요할 때만 read_file · search 를 부른다.";

  /** 판정을 마저 받을 때 뒤에 붙이는 글. */
  public static final String JUDGED = "판정을 모두 하고, 읽어야 하면 읽는다. 맞음으로 판정한 자리는 고칠 곳에 넣어 finish 를 그 원인과 고칠 곳으로 다시 부른다.";

  /** 한도에서 끊긴 답 · 되풀이해서 끊은 답 뒤에 다시 물을 때 앞에 두는 글. */
  public static final String CUT_REPLY = "(끊긴 답이라 버렸다)";
  public static final String SHORTER = "앞의 답은 길이 한도에서 끊겨 버렸다. 한 차례에 한 걸음만 한다: 길게 설명하지 말고 필요한 도구만 짧게 부른다.";
  public static final String LOOPED = "앞의 답은 같은 글을 되풀이해서 끊었다. 되풀이한 글과 이미 한 일은 다시 쓰지 않는다. 다음에 할 일 하나를 하거나, 끝났으면 답한다.";

  /** 고쳐 쓴 메모가 쓸 수 있는 모양인가: 「확인한 사실」 절이 있어야 한다. */
  public static boolean memo(String text) { return text.contains(FACTS_HEAD); }

  public static final String MEMO_AGAIN = "방금 쓴 메모는 받지 않았다: 「## 확인한 사실」 절이 없다. 메모를 처음부터 끝까지 다시 쓴다. 절은 「## 확인한 사실」 · 「## 상관없는 것」 · 「## 다음에 볼 곳」 셋이고, 적을 것이 없는 절도 제목은 쓰고 아래에 (없음) 이라고 적는다.";

  /** 줄 범위로 읽을 때 한 번에 보내는 가장 적은 줄 수. 큰 파일을 몇 줄씩 여러 번 읽지 않게 한다. */
  private static final int SLICE = 80;

  /** 「파일:120~130」 처럼 좁게 달라고 한 것을 앞뒤로 넓힌 요청. 넓힐 것이 없으면 want 그대로. */
  public static String wider(String want) {
    AiLines.Want w = AiLines.want(want);
    if (w.lines() == null || w.lines().to() - w.lines().from() + 1 >= SLICE) return want;
    int from = Math.max(1, (w.lines().from() + w.lines().to()) / 2 - SLICE / 2);
    return w.name() + ":" + from + "~" + (from + SLICE - 1);
  }

  /** 도구 호출들을 Moa 가 읽는 줄로. 원인은 맨 끝에 둔다. */
  static String said(List<AiChat.Call> calls) {
    StringBuilder b = new StringBuilder();
    String end = "";
    for (AiChat.Call c : calls) {
      switch (c.name()) {
        case "note" -> {
          for (String line : arg(c, "text", "note", "content").split("\\R")) if (!line.isBlank()) b.append("메모: ").append(line.strip().replaceFirst("^(?:메모\\s*[:：]\\s*)+", "")).append('\n');
        }
        case "read_file" -> {
          long from = number(c, "from", "start", "offset");
          long to = number(c, "to", "end");
          String path = one(arg(c, "path", "file_path", "filePath", "file", "name"));
          if (!path.isEmpty()) b.append("필요: ").append(path).append(from > 0 && to >= from ? " " + from + "~" + to : "").append('\n');
        }
        case "search" -> {
          String text = one(arg(c, "text", "query", "pattern", "keyword"));
          String scope = one(arg(c, "scope", "path", "glob"));
          if (!text.isEmpty()) b.append("검색: ").append(text).append(scope.isEmpty() ? "" : " @ " + scope).append('\n');
        }
        case "ask_user" -> {
          String question = one(arg(c, "question", "text"));
          if (!question.isEmpty()) b.append("질문: ").append(question).append('\n');
        }
        case "judge" -> {
          if (c.args().get("items") instanceof List<?> l) for (Object o : l) {
            if (o instanceof Map<?, ?> i && i.get("no") != null && i.get("verdict") instanceof String v) b.append("판정 ").append(i.get("no") instanceof Number n ? n.longValue() : i.get("no")).append(": ").append(one(v)).append(" — ").append(i.get("reason") instanceof String w ? one(w) : "").append('\n');
          }
        }
        case "finish" -> {
          List<String> places = new ArrayList<>();
          if (c.args().get("places") instanceof List<?> l) for (Object p : l) if (p instanceof String s && !s.isBlank()) places.add(one(s));
          // 읽기 쉽게 원인은 문장마다, 고칠 곳은 하나마다 한 줄로 적는다.
          end = CAUSE_HEAD + "\n- " + String.join("\n- ", sentences(arg(c, "cause"))) + "\n\n고칠 곳:\n- " + String.join("\n- ", places) + "\n";
        }
        default -> {
          // 정해 주지 않은 도구는 엔진이 내지 않는다.
        }
      }
    }
    return b.append(end).toString();
  }

  /** 글을 문장으로 나눈다. 한글로 끝난 마침표 뒤에서만 나눠 a.b 같은 이름은 그대로 둔다. */
  public static List<String> sentences(String text) {
    List<String> out = new ArrayList<>();
    for (String line : text.strip().split("\\s*\\R\\s*")) {
      String open = "";
      for (String one : line.split("(?<=[가-힣]\\.)\\s+")) {
        // 따옴표 안의 마침표에서는 줄을 나누지 않는다.
        open = open.isEmpty() ? one : open + " " + one;
        if (quoted(open)) continue;
        if (!open.isBlank()) out.add(open.strip().replaceFirst("^[-•]\\s+", ""));
        open = "";
      }
      if (!open.isBlank()) out.add(open.strip().replaceFirst("^[-•]\\s+", ""));
    }
    return out;
  }

  /** text 가 따옴표를 열고 닫지 않은 채 끝나는가. */
  private static boolean quoted(String text) {
    int plain = 0, corner = 0, curly = 0;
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

  /** 인자의 글. 모델이 틀에 없는 흔한 이름(file_path · query)으로 적어도 받는다. */
  private static String arg(AiChat.Call c, String... names) {
    for (String name : names) if (c.args().get(name) instanceof String s && !s.isBlank()) return s;
    return "";
  }

  /** 인자의 숫자. 글로 적은 숫자("120")도 받는다. 없으면 0. */
  private static long number(AiChat.Call c, String... names) {
    for (String name : names) {
      Object v = c.args().get(name);
      if (v instanceof Number n) return n.longValue();
      if (v instanceof String s && s.strip().matches("\\d{1,6}")) return Long.parseLong(s.strip());
    }
    return 0;
  }

  private static String one(String text) { return text.replaceAll("\\s*\\R\\s*", " ").strip(); }

  public static final int PICK_MOST = 6_000;
  /** 번호 · 낱말만 고르는 첫 답의 한도. 넘기면 생각을 줄여 한 번 더 묻는다. 그림을 읽는 답은 PICK_MOST 그대로다. */
  public static final int PICK_FIRST = 3_000;
  /** 후보를 고르다 한도에서 끊겨 다시 물을 때 붙이는 글. */
  public static final String PICK_AGAIN = "\n\n[알림] 앞의 답은 길게 따지다가 끊겼다. 따지는 글 없이 위에서 정한 답 모양 그대로 바로 쓴다.";
  public static final int ROUND_MOST = 8_000;
  public static final int ANSWER_MOST = 24_000;
  /** 고른 것 말고 이름만 알리는 후보 수. */
  private static final int OTHERS = 25;

  /** 질문 뒤에 붙이는, 원인을 찾는 법. */
  public static final String FIND = """

      [지금 할 일] 아직 답이나 코드를 쓰지 않는다. 먼저 소스를 찾아 읽으며 원인을 확인한다.
      위의 소스는 이름과 설명만 보고 고른 후보라 상관없는 것도 있고, 진짜 원인이 있는 파일이 빠졌을 수도 있다.
      읽은 것에서 알게 된 사실을 「메모: 파일 이름과 줄이나 메서드, 사실」 로 한 줄씩 적는다. 메모는 남고, 소스는 자리가 차면 지워진다. 조건식 · 칼럼 이름은 소스에 적힌 그대로 적는다. 읽지 않고 짐작한 것은 「확인 안 됨:」 으로 시작해 적고, 사실로 쓰기 전에 읽어서 확인한다.
      Moa 는 달라고 한 것만 보낸다. 서로 이어진 검색은 한 번에 여러 줄로 던지고(한 차례에 8개까지), 검색으로 자리를 찾고 그 자리의 메서드 · 쿼리만 읽기를 원인이 나올 때까지 되풀이한다. 횟수는 넉넉하다.
      검색: 찾을 글자 (소스에 적힌 그대로. 테이블 · 칼럼 · 함수 · 이벤트 이름 · 화면 글자. 그 글자가 있는 파일 · 줄 · 그 줄이 든 메서드나 쿼리 id 를 모두 알려 준다)
      검색: 글자1 | 글자2 | 글자3 (어느 하나라도 든 줄. 비슷한 이름 여럿을 한 번에 찾는다)
      검색: \\(SELECT.*FROM 테이블이름 (정규식. 「.*」 는 쿼리 · 메서드 하나 안에서 여러 줄에 걸쳐 맞는다)
      검색: 글자 @ *Service.java (뒤에 파일 이름이나 폴더를 적으면 그 안에서만 찾는다. 「*」 는 아무 글자)
      필요: 클래스이름.메서드이름 (또는 매퍼파일이름.쿼리id. 검색 결과와 후보 목록에 적힌 이름 그대로)
      필요: 파일이름.확장자 (화면 하나 · 클래스 하나 크기의 파일은 이름만 적어 통째로 읽는다. 조각으로 나눠 달라고 하지 않는다)
      필요: 파일이름.확장자 120~260 (수천 줄짜리 긴 파일에서 메서드 · 쿼리 이름이 없는 곳만 줄 범위로)
      수천 줄짜리 긴 파일만 볼 메서드 · 쿼리를 검색으로 골라 읽는다.
      찾는 법:
      - 사용자가 하는 일을 차례대로 따라간다: 화면의 버튼 · 이벤트 함수 → 그 안에서 부르는 함수와 API → 컨트롤러 → 서비스 → 쿼리 → 저장한 값을 다시 읽는 화면과 쿼리. 부르는 함수는 이름으로 짐작하지 않고 읽는다.
      - 함수 안에서는 실제로 실행되는 차례를 본다. 비동기 호출이 끝나기 전 · 실패했을 때 · 빈 값이 왔을 때 무엇이 이미 바뀌었고 무엇이 안 바뀌는가.
      - 값이 이상하면 그 칼럼 · 변수를 검색해 저장하는 곳과 읽는 곳을 모두 본다. 저장하는 모양과 찾는 조건이 맞는가, 상태가 바뀌어도 그대로 남는 값은 없는가.
      - 에러 번호가 있으면 그 에러를 낼 수 있는 식을 찾아, 어떤 데이터일 때 나는지 말할 수 있어야 한다. 화면에 들어갈 때 나는 에러면 그 화면이 부르는 조회를 모두 본다. 에러의 뜻은 위에 적힌 설명을 따르고 지어내지 않는다.
      소스를 찾아봐도 정할 수 없는 것(어느 화면에서 한 일인지, 에러가 난 쿼리를 알려 줄 서버 로그, 여러 후보 가운데 어느 것인지)은 짐작하지 말고 사용자에게 묻는다. 한 번만 물을 수 있으니 꼭 필요한 것만 묻고, 그 답에는 「필요:」 · 「검색:」 을 같이 쓰지 않는다. 소스로 알 수 있는 것은 묻지 않는다.
      요청이 버그가 아니라 동작을 바꿔 달라는 것이고 만드는 방법에 따라 결과가 달라지면(요청에 적히지 않은 적용 범위 · 예외인 경우 · 이미 있는 데이터 · 함께 바뀌어야 할 다른 곳), 코드로 가기 전에 지금 동작을 읽어 메모에 적고 정해 줄 것을 모두 한 번에 묻는다. 질문마다 한 줄씩, 추천과 까닭을 같이 적는다. 정할 것이 없으면 묻지 않는다.
      질문: 사용자가 바로 답할 수 있는 한 문장 (에러 로그면 어느 줄이 필요한지까지)
      원인을 읽은 줄로 설명할 수 있을 때만 「필요:」 · 「검색:」 없이 아래처럼 쓴다. 코드는 쓰지 않는다.
      원인: 파일의 어느 줄이 왜 그 증상을 만드는지. 요청에 적힌 증상을 직접 만드는 한 곳을 먼저 확정한다. 읽다가 본 다른 문제는 원인에 섞지 않는다.
      고칠 곳: 파일의 메서드 · 쿼리 id 마다 무엇을 어떻게
      증상을 적은 요청이 아니어도 같은 차례로 읽는다. 설명 · 검토를 바라는 질문이면 「원인:」 에 지금 소스가 그 일을 어떻게 하는지를 읽은 줄로 적고, 「고칠 곳:」 에는 답에 쓸 파일의 메서드 · 쿼리 id 를 적는다. 새 화면 · 새 기능이면 「원인:」 에 지금 그 일을 하는 코드가 어디까지 있고 무엇이 없는지를, 「고칠 곳:」 에는 본뜰 비슷한 기능의 파일과 새로 만들 파일을 층마다 적는다.
      """;

  public static final String NO_MORE_QUESTIONS = "사용자에게는 이미 한 번 물었다. 더 묻지 않는다. 읽은 것으로 「원인:」 과 「고칠 곳:」 을 쓰고, 끝내 정할 수 없는 것은 원인 끝에 「확인 필요: …」 로 한 줄 적는다.";

  private static final Pattern QUESTION = Pattern.compile("(?m)^\\s*(?:[-•]\\s+)?\\**질문\\**\\s*[:：]\\s*(\\S.*)$");

  /** AI 가 사용자에게 물은 글. 여럿이면 줄마다 번호를 붙인다. 없으면 빈 글. */
  public static String question(String reply) {
    List<String> all = new ArrayList<>();
    for (Matcher m = QUESTION.matcher(reply.replaceAll("(?s)<think>.*?</think>", "")); m.find(); ) {
      // 한 줄에 「1) … 2) …」 로 몰아 적은 질문은 하나씩 나눈다.
      String[] parts = NUMBERED.split(m.group(1).strip());
      for (String p : parts.length > 2 ? parts : new String[] {m.group(1)}) if (!p.isBlank()) all.add(advised(p.strip()));
    }
    if (all.size() < 2) return all.isEmpty() ? "" : all.get(0);
    // 정해 줄 것이 여럿이면 번호를 붙여 사용자가 번호로 답하게 한다.
    StringBuilder b = new StringBuilder();
    for (int k = 0; k < all.size(); k++) b.append(k == 0 ? "\n" : "\n\n").append(k + 1).append(". ").append(all.get(k));
    return b.toString();
  }

  private static final Pattern NUMBERED = Pattern.compile("(?:^|(?<=\\s))\\d{1,2}[).]\\s+");
  private static final Pattern ADVICE = Pattern.compile("(?s)^(.*?)[\\s(]*추천\\s*[:：]\\s*(.+?)\\s*$");

  /** 질문에 붙여 적은 추천을 아래 줄로 내린다. 추천이 없으면 그대로. */
  private static String advised(String question) {
    Matcher m = ADVICE.matcher(question);
    if (!m.matches() || m.group(1).isBlank()) return question;
    boolean wrapped = question.substring(m.end(1), m.start(2)).contains("(") && m.group(2).endsWith(")");
    String advice = wrapped ? m.group(2).substring(0, m.group(2).length() - 1).strip() : m.group(2);
    // 「추천 — 까닭」 을 한 줄에 몰아 적었으면 까닭을 아래 줄로 내린다.
    Matcher why = WHY.matcher(advice);
    if (why.matches()) advice = why.group(1).strip() + "\n   - 까닭: " + why.group(2).strip();
    return m.group(1).strip() + "\n   - 추천: " + advice;
  }

  private static final Pattern WHY = Pattern.compile("(?s)(.{1,40}?)\\s+[—–-]\\s+(.{12,})");

  /** 처음 말한 원인을 되짚게 하는 글. */
  public static final String CHECK = """
      [다시 확인] 위의 원인이 틀렸다고 치고 소스로 따져 본다.
      1. 사용자가 하는 일부터 증상까지, 읽은 줄만으로 끊기지 않고 이어지는가. 읽지 않고 짐작한 곳이 있으면 읽는다.
      2. 그 일을 하는 코드가 없다고 했으면 정말 없는지 검색한다. 이미 있으면 그것이 왜 안 되는지가 원인이다.
      3. 「가끔」 · 「있는 것도」 · 「다시 추가하면」 처럼 요청에 적힌 조건일 때만 생기는 까닭까지 설명되는가.
      4. 같은 잘못이 있는 다른 곳(같은 칼럼 · 같은 조건 · 같은 이름의 함수, 등록 · 상세처럼 짝인 화면)을 검색한다.
      5. 고칠 방법대로 했을 때 증상이 정말 없어지는가. 저장된 값의 모양(구분자 · 빈칸 · null)까지 맞는가.
      6. 고칠 곳이 맞는가. 저장된 값이 틀려서 생긴 증상이면 그 값을 저장 · 갱신하는 코드(서비스 · INSERT · UPDATE)를 고친다. 읽는 조회마다 조건을 붙이면 틀린 값은 그대로 남고 빠뜨린 조회에서 또 나온다. 값은 맞는데 조회 하나가 잘못 읽을 때만 그 조회를 고친다.
      7. 여러 곳이 같이 쓰는 데이터면, 바꿔도 되는 때(다른 곳에서 더 쓰지 않을 때)를 조건으로 넣었는가.
      8. 고칠 곳마다 정말 고쳐야 하는가. 이미 있는 조건으로 걸러지는 곳은 뺀다. 요청의 증상을 없애는 데 필요 없는 곳도 뺀다.
      9. 에러나 틀린 값을 가리기만 하는 방법(한 줄만 가져오기 · 예외 삼키기 · 빈 값으로 바꾸기)이 아닌가. 그 값이 왜 생기는지를 고친다.
      더 봐야 하면 「필요:」 · 「검색:」 으로 달라고 한다. 다 확인했으면 바로잡은 「원인:」 과 「고칠 곳:」 을 처음부터 다시 쓴다.
      """;

  /** 원인에 적힌 이름으로 Moa 가 찾아 주는 수. */
  private static final int ALIKE = 4;
  private static final Pattern NAMED = Pattern.compile("\\b[A-Z][A-Z0-9]+(?:_[A-Z0-9]+)+\\b|\\b[a-z][A-Za-z0-9]{3,}(?=\\()");
  /** 되짚을 때 Moa 가 찾아 붙이는 검색 결과의 머리 글. */
  public static final String ALIKE_HEAD = "[같은 이름을 쓰는 다른 곳] 원인에 적힌 칼럼 · 테이블 · 함수가 쓰인 곳이다. 같은 잘못이 있는 곳이 더 없는지 본다. 읽지 않은 곳은 「필요:」 로 읽고 확인한 뒤에 고칠 곳에 넣는다.\n";

  /** 파일이 이보다 많은 이름은 어디에나 있어, 찾아 줘도 볼 곳이 묻힌다. */
  private static final int COMMON = 40;

  /**
   * 원인을 말한 글에 적힌 칼럼 · 테이블 · 함수 이름 가운데 아직 검색하지 않은 것. 드문 이름부터 ALIKE 개까지.
   * spread: 그 이름이 든 파일의 수. 드문 이름이 있으면 흔한 이름은 찾아 주지 않는다.
   */
  public static List<String> alike(String cause, Set<String> searched, java.util.function.ToIntFunction<String> spread) {
    Map<String, Integer> files = new LinkedHashMap<>();
    for (Matcher m = NAMED.matcher(cause); m.find(); ) if (!searched.contains(m.group()) && !files.containsKey(m.group())) files.put(m.group(), spread.applyAsInt(m.group()));
    List<String> out = new ArrayList<>(files.keySet());
    out.removeIf(n -> files.get(n) == 0);
    out.sort(java.util.Comparator.comparing(files::get));
    if (!out.isEmpty() && files.get(out.get(0)) <= COMMON) out.removeIf(n -> files.get(n) > COMMON);
    if (out.size() > ALIKE) out = new ArrayList<>(out.subList(0, ALIKE));
    List<String> rest = new ArrayList<>();
    for (Map.Entry<String, Integer> e : files.entrySet()) if (!out.contains(e.getKey())) rest.add(e.getKey() + "(" + e.getValue() + "개 파일)");
    if (!rest.isEmpty()) AiCuts.note("다시 확인 이름 " + ALIKE + "개", "찾아 준 이름 " + String.join(", ", out) + ". 드문 이름부터 고르느라 찾아 주지 않은 것: " + String.join(", ", rest));
    return out;
  }

  /** 이미 결과를 준 검색만 되풀이했을 때 보내는 글. */
  public static final String AGAIN = "이미 찾아 준 검색이다. 위의 [검색: …] 결과에서 볼 곳을 골라 「필요: 파일이름.확장자 120~260」 으로 읽는다. 더 볼 것이 없으면 「원인:」 과 「고칠 곳:」 을 쓴다.\n";

  /** 처음에 붙일 소스의 길이. total 은 처음 질문에 쓸 수 있는 자리(글자). */
  public static int first(int total) { return Math.min(FIRST, total / FIRST_SHARE); }

  /** 한 번에 더 보낼 소스의 길이. more 는 주고받는 글 모두가 쓸 수 있는 자리(글자). */
  public static int read(int more) { return Math.min(READ, more / READ_SHARE); }

  /** used 글자를 썼으면 비울 때인가. base 는 마지막으로 비운 뒤(처음이면 처음 질문)의 길이. */
  public static boolean full(int used, int base, int more) { return used > Math.max(more * PEAK - read(more), base + read(more) / 2); }

  /** used 글자를 쓴 지금 더 보낼 수 있는 소스의 길이. 작은 엔진에서도 한 번에 자리를 다 채우지 않는다. */
  public static int room(int used, int more) { return Math.min(read(more), Math.max(read(more) / 4, (int)(more * PEAK) - used)); }

  /** AI 가 이름을 짚어 달라고 한 소스 · 검색에 한 번에 보낼 길이. 자리가 넓은 엔진일수록 길고, 비운 뒤에도 같은 식으로 다시 센다. */
  public static int asked(int used, int more) { return Math.min(Math.max(read(more), more / ASK_ROOM), Math.max(read(more) / 4, (int)(more * PEAK) - used)); }

  /** 비우기 전에 메모를 고쳐 쓰게 하는 글. */
  public static String tidy(AiNote note) {
    return "자리가 차서 맨 뒤에 읽은 것만 남기고 지금까지 읽은 소스를 지운다. 다음에는 [질문] 과 아래 메모, 맨 뒤에 읽은 것만 보고 이어 간다. 메모를 고쳐 처음부터 끝까지 다시 쓴다. 바뀐 것만 적으면 적지 않은 사실은 사라진다.\n" +
           "- 「## 확인한 사실」: 답에 쓸 사실만. 파일 이름 · 줄 번호 · 메서드나 쿼리 id 와 함께 적고, 조건식 · 칼럼은 소스에 적힌 그대로 옮긴다. 틀린 메모는 지운다.\n" +
           "- 「## 상관없는 것」: 읽어 보니 상관없던 파일과 까닭을 한 줄씩.\n" +
           "- 「## 다음에 볼 곳」: 원인을 확정하려면 무엇을 더 봐야 하는지. 파일 이름마다 한 줄씩. 여기 적은 파일은 읽거나 「상관없는 것」 에 까닭을 적을 때까지 남는다.\n" +
           "읽지 않은 것을 사실로 적지 않는다. 고칠 코드는 쓰지 않는다. 읽은 파일 · 검색한 글자 · 판정 · 안 본 후보 목록은 따로 남으니 적지 않는다.\n\n[지금 메모]\n" + note.text();
  }

  /** 정리한 뒤에도 그대로 남기는, 맨 뒤에 주고받은 글들. msgs 의 마지막은 AI 의 답이고 first 는 처음 질문의 차례다. more 는 쓸 수 있는 자리(글자). */
  public static List<AiChat.Message> tail(List<AiChat.Message> msgs, int first, int more) {
    int at = msgs.size() - 1;
    int used = msgs.get(at).content().length();
    // AI 의 답과 그 뒤에 보낸 글을 한 짝으로 남긴다.
    while (at - 2 > first && msgs.get(at - 2).role().equals("assistant") && msgs.get(at - 1).role().equals("user")) {
      used += msgs.get(at - 2).content().length() + msgs.get(at - 1).content().length();
      if (used > Math.min(TAIL, more / TAIL_SHARE)) break;
      at -= 2;
    }
    return List.copyOf(msgs.subList(at, msgs.size()));
  }

  /** 비운 뒤 이어 가게 하는 글. base 는 소스를 뺀 처음 질문, kept 는 메모의 「확인한 사실」 에 적힌 곳의 지금 소스. */
  public static String resume(String base, AiNote note, String kept) {
    return base + "\n\n[메모] 지금까지 찾은 것이다. 읽은 소스는 자리를 비우려고 지우고 맨 뒤에 읽은 것만 아래에 남겼다. 읽은 파일을 처음부터 다시 읽지 말고 이어서 찾는다.\n" + note.text() +
           (kept.isBlank() ? "" : "\n[메모에 적힌 곳의 지금 소스] 이 소스는 다시 달라고 하지 않는다.\n" + kept) + FIND;
  }

  /** 판정한 자리 가운데 답이 빠뜨린 것(places)을 마저 쓰게 하는 글. */
  public static String missed(List<String> places) {
    return "[Moa 확인] 아래 자리는 앞에서 고쳐야 한다고 판정했는데 방금 쓴 답에 고친 코드가 없다. 이 자리들의 묶음만 같은 꼴로 마저 쓴다. 앞에서 쓴 묶음은 다시 쓰지 않는다. 다시 보니 고칠 필요가 없는 자리면 묶음 대신 「- 쿼리 이름: 고치지 않는 까닭」 한 줄을 쓴다.\n- " + String.join("\n- ", places) + "\n";
  }

  /** 한 차례에 하나만 달라고 했을 때 붙이는 글. */
  public static final String TOGETHER = "\n[알림] 이어서 볼 것이 여럿이면 다음에는 「필요:」 · 「검색:」 을 한 번에 여러 줄로 적는다(한 차례에 " + ASK_SHARE + "개까지).";

  private static final String FACTS_HEAD = "확인한 사실";
  private static final Pattern NEXT_HEAD = Pattern.compile("(?m)^\\s*(?:#+|-)?\\s*「?(?:상관없는 것|다음에 볼 곳|아직 안 본 후보)");

  /** 메모에서 「확인한 사실」 절만. 없으면 빈 글. */
  public static String facts(String memo) {
    int at = memo.indexOf(FACTS_HEAD);
    if (at < 0) return "";
    String rest = memo.substring(at + FACTS_HEAD.length());
    Matcher m = NEXT_HEAD.matcher(rest);
    return (m.find() ? rest.substring(0, m.start()) : rest).strip();
  }

  /** 사진에서 읽은 글을 질문 앞에 붙이는 모양. */
  public static String photo(String read) { return "\n[사진에서 읽은 글] 사용자가 붙인 사진을 옮겨 적은 것이다.\n" + read.strip() + "\n"; }

  /** 이미 읽은 자리를 또 달라고 했다. */
  public static String known(List<String> again) { return "[알림] " + String.join(", ", again) + ": 이미 읽었다. 다시 보내지 않는다. 위의 소스나 메모에 적은 것으로 판단한다. 아직 안 읽은 곳이 필요하면 그 줄 범위나 메서드 · 쿼리 이름으로 달라고 한다.\n"; }

  /** 원인을 확인한 뒤 새로 시작해 답을 쓰게 하는 글. places 는 고칠 곳의 지금 소스. */
  public static String write(String base, AiNote note, String places, boolean change) {
    return "[메모] 원인을 찾으며 적은 것이다.\n" + note.found() + "\n[고칠 곳의 지금 소스]\n" + places + "\n" + base + "\n\n[지금 할 일] 메모의 「찾은 원인」 으로 [질문] 에 답한다. 메모가 위의 소스와 다르면 소스를 따른다. 요청에 적힌 증상의 원인과 고칠 곳만 쓴다. 설명 · 검토를 바라는 질문이면 메모와 소스에 적힌 줄을 근거로 지금 동작을 답한다. 읽다가 본 다른 문제는 맨 끝에 「그 밖에 본 것」 으로 한 줄씩만 적는다.\n" +
           (change ? "「고칠 곳」 만 코드로 고친다. 먼저 「## 원인」 아래에 원인을 한 줄에 한 문장씩 「- 」 로 시작해 두세 줄로 쓰고, 「## 고칠 곳」 아래에 파일마다 「- 」 로 시작하는 한 줄씩 쓴 다음 코드를 쓴다. 코드 밖의 설명은 끝까지 모두 한 줄에 한 문장씩 「- 」 로 시작해 쓰고, 문장을 한 문단으로 잇지 않는다. 고칠 곳을 하나도 빠뜨리지 않는다. 위의 소스에서 보지 못한 파일 · 메서드 · 칼럼 · import 는 지어내지 않고, 새로 쓰는 타입은 그 파일의 import 에 있는지 본다. 새 화면 · 새 기능이면 본뜰 파일의 모양을 따라 새로 만들 파일을 층마다 모두 쓴다. 증상과 상관없는 조인 방식 · 별칭 · 조건 · 줄 모양은 그대로 둔다. 고치는 파일의 그 자리가 위에 없으면 먼저 달라고 한다.\n" : "");
  }

  private static final Pattern PLACE = Pattern.compile("(?<![\\w$./-])[A-Za-z_$][\\w$/-]*(?:\\.[A-Za-z_$][\\w$]*)*");

  /** 「고칠 곳:」 에 적힌 파일 · 클래스.메서드 이름들. 그 말이 없으면 원인 전체에서. */
  public static List<String> places(String cause) {
    int at = cause.lastIndexOf("고칠 곳");
    Set<String> out = new LinkedHashSet<>();
    for (Matcher m = PLACE.matcher(at < 0 ? cause : cause.substring(at)); m.find(); ) {
      String name = m.group();
      if (name.contains(".") || name.matches("[A-Z][a-z0-9]+(?:[A-Z][A-Za-z0-9]*)+")) out.add(name);
    }
    return List.copyOf(out);
  }

  /** 고르지 않은 후보들을 메모에 적는다. 처음 고른 것이 틀렸을 때 볼 것이다. */
  public static void others(AiSource source, AiPick.Result pick, AiNote note) {
    Set<Path> has = new HashSet<>();
    for (AiPick.File f : pick.files()) has.add(f.path());
    for (AiPick.File f : AiPick.files(source, pick.found(), has, OTHERS)) {
      Set<String> names = new LinkedHashSet<>();
      for (AiWork.Found m : f.members()) names.add(m.member());
      note.candidate(f.relative(), f.label().replaceAll("\\s+", " ").strip(), names);
    }
  }

  /** 찾는 동안 읽은 파일 가운데 답에 이름이 나온 것(없으면 읽은 것 모두)과 picked 가운데 답에 나온 것. 이어지는 질문에 쓴다. */
  public static List<AiPick.File> kept(List<AiPick.File> picked, List<AiPick.File> read, String said) {
    Map<Path, AiPick.File> named = new LinkedHashMap<>();
    Map<Path, AiPick.File> all = new LinkedHashMap<>();
    List<AiPick.File> both = new ArrayList<>(picked);
    both.addAll(read);
    for (AiPick.File f : both) {
      all.putIfAbsent(f.path(), f);
      String name = f.path().getFileName().toString();
      if (said.contains(name) || said.matches("(?s).*(?<![\\w$])" + Pattern.quote(name.replaceFirst("\\..*", "")) + "(?![\\w$]).*")) named.putIfAbsent(f.path(), f);
    }
    return List.copyOf((named.isEmpty() ? all : named).values());
  }
}
