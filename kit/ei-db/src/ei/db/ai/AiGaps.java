package ei.db.ai;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 답이 「받지 않아 알 수 없다」 고 한 이름들을 찾는다. 프로젝트에 있는 것이면 Moa 가 보내고 다시 묻는다. IntelliJ 클래스를 쓰지 않는다. */
public final class AiGaps {
  private AiGaps() {}

  private static final Pattern DOUBT = Pattern.compile("(?:받지|주어지지|제공되지|보내지|포함되지|보이지|공유되지|확인되지|첨부되지)\\s*(?:는\\s*)?(?:않|못|안)|못\\s*받|안\\s*받"
      + "|(?:확인|확정|판단|단정|파악|검증|알|볼|말)\\s*할?\\s*수(?:는|가)?\\s*없|확인하지\\s*못|(?:소스|코드|내용|구현|정의|쿼리|XML)(?:가|이|을|를|는|은)?\\s*(?:없어|없으므로|없기|모르|봐야|확인해야|더\\s*필요)|추정|추측"
      + "|(?:타입|자료형|정의|구현|선언|소스|코드|쿼리|내용|필드|클래스|DTO|XML)(?:을|를|이|가|의|도|은|는)?\\s*(?:더\\s*|직접\\s*|따로\\s*|별도로\\s*)?(?:확인(?:이|을)?\\s*(?:더\\s*)?필요|봐야|확인해야)|(?:있다|없다|한다|된다|된다고|한다고)고?\\s*가정");
  private static final Pattern HEADING = Pattern.compile("^\\s*(?:#{1,6}\\s|\\*\\*.*\\*\\*\\s*:?$|\\d{1,2}[.)]\\s)");
  private static final Pattern BULLET = Pattern.compile("^\\s*(?:[-*•]|\\d{1,2}[.)])\\s");
  private static final Pattern FENCE = Pattern.compile("(?ms)^[ \\t]*```[^\\n]*\\n.*?(?:^[ \\t]*```[ \\t]*$|\\z)");
  private static final Pattern NAME = Pattern.compile("(?<![\\w$./-])(?:[\\w-]+/)*(?:[A-Za-z_][\\w-]*\\.(?:java|kt|xml|vue|jsx?|tsx?|jsp|sql)(?![\\w])|[A-Z][A-Za-z0-9]*[a-z][A-Za-z0-9]*(?:[.#][a-z]\\w*)?|[a-z][a-z0-9]*[A-Z]\\w*(?:\\.[a-z]\\w*)?(?=\\s*(?:\\(|`)))");
  /** 한 번에 되짚는 이름 수. */
  static final int MOST = 8;

  /** 모른다고 한 줄(이어진 목록 포함)에 나온 이름들, 앞의 것부터. */
  public static List<String> doubted(String answer) {
    Set<String> out = new LinkedHashSet<>();
    boolean list = false;
    for (String line : FENCE.matcher(answer.replace("\r", "")).replaceAll("").split("\n")) {
      if (line.isBlank()) continue;
      boolean doubt = DOUBT.matcher(line).find();
      if (doubt || list && BULLET.matcher(line).find()) {
        Matcher m = NAME.matcher(line);
        while (m.find()) if (out.size() < MOST) out.add(m.group().replace('#', '.'));
      }
      // 「받지 못한 파일:」 다음의 목록까지 본다.
      if (doubt) list = line.strip().matches(".*[:：]\\W*") || HEADING.matcher(line).find();
      else if (!BULLET.matcher(line).find()) list = false;
    }
    return List.copyOf(out);
  }

  /** 다시 묻는 글의 끝. 앞에 보낸 소스가 온다. */
  public static final String AGAIN = "앞 답에서 모른다고 했거나 읽지 않고 적은 소스가 위에 있다. 이것까지 읽고 답을 처음부터 끝까지 다시 쓴다. 고친 곳이 어디인지 · 앞 답 이야기는 적지 않는다.";
}
