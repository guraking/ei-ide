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
        while (m.find()) out.add(m.group().replace('#', '.'));
      }
      // 「받지 못한 파일:」 다음의 목록까지 본다.
      if (doubt) list = line.strip().matches(".*[:：]\\W*") || HEADING.matcher(line).find();
      else if (!BULLET.matcher(line).find()) list = false;
    }
    return AiCuts.first(List.copyOf(out), MOST, "되짚는 이름");
  }

  private static final Pattern EDIT = Pattern.compile("(?ms)^[ \\t]*<{5,}[ \\t]*SEARCH[^\\n]*\\n(.*?)^[ \\t]*={5,9}[ \\t]*\\n(.*?)^[ \\t]*>{5,}[^\\n]*$");
  private static final Pattern CODE = Pattern.compile("(?ms)^[ \\t]*```[^\\n]*\\n(.*?)(?:^[ \\t]*```[ \\t]*$|\\z)");
  /** 부르는 자리. 이름은 두 낱말을 이은 것만: get · find 는 어디에나 있다. */
  private static final Pattern CALL = Pattern.compile("(?<![\\w$])(?:([A-Za-z_$][\\w$]*)(?:\\(\\))?\\s*\\??\\.\\s*)?([a-z_$][a-z0-9_$]*[A-Z][\\w$]*)\\s*\\(");
  private static final Pattern CAMEL = Pattern.compile("(?<![\\w$.])(?:([A-Za-z_$][\\w$]*)\\.)?([a-z][a-z0-9]*[A-Z][\\w$]*)(?![\\w$])");
  private static final Pattern NOTE = Pattern.compile("^\\s*(?://|/?\\*|<!--|--).*");

  /** 부르는 함수 하나. owner 는 앞에 적은 것(없으면 빈 글). */
  public record Call(String owner, String name) {}

  /**
   * 답이 새로 쓰거나 바꾼 줄에서 부르는 함수 가운데, 답이 만들지도 받은 소스(seen)에 정의되지도 않은 것. 프로젝트에 있는 함수인지는 모른다.
   * plan 이면 코드가 없는 계획이라 적힌 이름을 모두 본다.
   */
  public static List<Call> called(String answer, String seen, boolean plan) {
    String said = answer.replace("\r", "");
    StringBuilder fresh = new StringBuilder();
    if (plan) fresh.append(said);
    else {
      Matcher m = EDIT.matcher(said);
      StringBuilder rest = new StringBuilder(said);
      while (m.find()) {
        added(m.group(2), lines(m.group(1)), fresh);
        for (int k = m.start(); k < m.end(); k++) if (rest.charAt(k) != '\n') rest.setCharAt(k, ' ');
      }
      Set<String> known = lines(seen);
      Matcher c = CODE.matcher(rest);
      while (c.find()) added(c.group(1), known, fresh);
    }
    String own = seen.replaceAll("(?m)^\\d+\\t", "");
    Set<Call> out = new LinkedHashSet<>();
    Set<String> names = new LinkedHashSet<>();
    Matcher m = (plan ? CAMEL : CALL).matcher(fresh);
    while (m.find()) {
      String name = m.group(2);
      if (!names.add(name) || AiSource.defines("java", own, name) || AiSource.defines("js", own, name) || AiSource.defines("xml", own, name)) continue;
      if (AiSource.defines("java", fresh.toString(), name) || AiSource.defines("js", fresh.toString(), name)) continue;
      out.add(new Call(m.group(1) == null ? "" : m.group(1), name));
    }
    return List.copyOf(out);
  }

  private static Set<String> lines(String text) {
    Set<String> out = new LinkedHashSet<>();
    for (String l : text.split("\n")) out.add(l.replaceFirst("^\\d+\\t", "").strip());
    return out;
  }

  private static void added(String code, Set<String> known, StringBuilder out) {
    for (String l : code.split("\n")) if (!known.contains(l.strip()) && !NOTE.matcher(l).matches()) out.append(l).append('\n');
  }

  /** 답이 부르는 함수의 소스를 보낸 뒤에 묻는 글. */
  public static String check(List<String> names, boolean plan) {
    return "앞 답이 쓰는 함수 가운데 소스를 읽지 않은 것이 위에 있다: " + String.join(", ", names)
           + "\n넘기는 값의 모양 · 빈 목록이나 null 을 넘겼을 때 돌려주는 값 · 실패했을 때 예외를 던지는지 스스로 처리하는지 · 끝나기를 기다려야 하는지를 앞 답과 하나씩 맞춰 본다."
           + "\n모두 맞으면 「그대로 맞다」 한 줄만 쓴다. "
           + (plan ? "틀린 것이 있으면 계획을 처음부터 끝까지 다시 쓴다."
                   : "틀린 것이 있으면 무엇이 왜 틀렸는지 한 줄을 적고, 그 파일에서 바꿀 묶음을 빠짐없이 다시 쓴다(맞는 묶음도 함께, 이름이 같은 파일이 여럿이면 그 파일들도 모두). 고칠 것이 없는 파일은 쓰지 않는다.");
  }

  /** 앞 답이 맞다고만 한 답인가. */
  public static boolean same(String answer) {
    return !answer.contains("```") && !EDIT.matcher(answer.replace("\r", "")).find() && answer.contains("그대로 맞");
  }

  /** 다시 묻는 글의 끝. 앞에 보낸 소스가 온다. */
  public static final String AGAIN = "앞 답에서 모른다고 했거나 읽지 않고 적은 소스가 위에 있다. 이것까지 읽고 답을 처음부터 끝까지 다시 쓴다. 고친 곳이 어디인지 · 앞 답 이야기는 적지 않는다.";
}
