package ei.db.ai;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** AI 가 새로 쓴 이름 가운데 소스에 있는지 견줄 것을 뽑는다. 확실하지 않은 것은 내지 않는다. IntelliJ 클래스를 쓰지 않는다. */
public final class AiNames {
  private AiNames() {}

  /** TB_ORDER · DUE_DATE 처럼 적은 테이블 · 칼럼 이름. */
  private static final Pattern CAPITALS = Pattern.compile("(?<![\\w$#])[A-Z][A-Z0-9]*(?:_[A-Z0-9]+)+(?![\\w$#])");
  /** 화면이 값을 묶는 자리: {{ }} · ${ } · :속성="" · v-속성="" · JSX 의 { }. JSX 의 이벤트 함수 · 객체 · 코드 블록은 뺀다. */
  private static final Pattern BOUND = Pattern.compile("\\{\\{(.*?)}}|\\$\\{([^}]*)}|\\s(?::|v-)[\\w.:-]+\\s*=\\s*\"([^\"]*)\"|(?<=[>=}\\s])\\{\\s*([\\w$]++\\??\\.[\\w$?.]*+)\\s*}"
      + "|(?:(?<!=)>\\s*+|}\\s*+|\\n[ \\t]*+|(?<=[\\w-])=)\\{(?!\\s*(?:[\\w$'\"-]+\\??\\s*[:,]|\\.\\.\\.|(?:async\\b\\s*)?(?:\\([^()]*\\)|[\\w$]+)\\s*=>))(?![^{}]*(?:;|\\b(?:return|const|let|var|throw|await)\\b|(?<![=!<>])=(?![\"'=>])))([^{}]*)(?=})", Pattern.DOTALL);
  /** 메서드 부르기가 아닌 .이름 */
  private static final Pattern PROPERTY = Pattern.compile("(?<=[\\w$)\\]?])\\.([A-Za-z_$][\\w$]*)(?![\\w$]|\\s*\\()");
  /** 표 칼럼 정의가 가리키는 필드. item.custName 처럼 적은 것은 마지막 이름. name 은 header · index 와 같이 적은 것만. */
  private static final Pattern FIELD = Pattern.compile("(?<![\\w$-])(?:field|prop|dataIndex|dataField|accessorKey|fieldName)\\s*[:=]\\s*[\"'](?:[\\w$.]*\\.)?([A-Za-z_$][\\w$]*)[\"']"
      + "|\\{(?=[^{}]*[{,\\s](?:header|index|fieldName)\\s*:)(?:[^{}]*?[,\\s])?name\\s*:\\s*[\"'](?:[\\w$.]*\\.)?([A-Za-z_$][\\w$]*)[\"']"
      + "|(?<![\\w$])valueGetter\\s*:\\s*\\(?\\s*([\\w$]++)[^()=]*\\)?\\s*=>\\s*\\3\\??\\.data\\??\\.([A-Za-z_$][\\w$]*)(?!\\s*\\(|[\\w$])");
  /** 식 안의 글 · 주석 · 태그 사이의 글. */
  private static final Pattern STRING = Pattern.compile("'[^'\\n]*'|\"[^\"\\n]*\"|/\\*.*?\\*/|(?<=\\w>|\\w >|[/'\"]>)[^<>{}]*(?=</)", Pattern.DOTALL);
  private static final Pattern MAPPER = Pattern.compile("[#$]\\{\\s*([\\w.]+)[^}]*}|\\bproperty\\s*=\\s*\"([\\w.]+)\"");
  /** 자바스크립트에 본래 있는 속성. */
  private static final Set<String> BUILT_IN = Set.of("length", "value", "target", "key", "index", "size", "style", "class", "prototype", "name");

  /** 글에 나온 테이블 · 칼럼 꼴의 이름. */
  public static Set<String> capitals(String text) {
    Set<String> out = new LinkedHashSet<>();
    Matcher m = CAPITALS.matcher(text);
    while (m.find()) out.add(m.group());
    return out;
  }

  private static final Pattern NOT_STORED = Pattern.compile("별칭|상수|열거|\\b(?i:as|alias|enum)\\b");

  /** 계획의 할 일에 적힌 테이블 · 칼럼 이름. 별칭 · 상수라고 적은 줄은 뺀다. */
  public static Set<String> stored(String task) {
    Set<String> out = new LinkedHashSet<>();
    for (String line : task.split("\n|(?<=다)\\.\\s")) if (!NOT_STORED.matcher(line).find()) out.addAll(capitals(line));
    return out;
  }

  /** 화면 파일이 새로 묶어 보이는 필드. 그 파일 안에서 만든 이름은 뺀다. */
  public static Set<String> bound(String before, String after) {
    Set<String> out = new LinkedHashSet<>();
    Matcher m = BOUND.matcher(after);
    while (m.find()) {
      String code = STRING.matcher(m.group(1) != null ? m.group(1) : m.group(2) != null ? m.group(2) : m.group(3) != null ? m.group(3) : m.group(4) != null ? m.group(4) : m.group(5)).replaceAll("''");
      Matcher p = PROPERTY.matcher(code);
      while (p.find()) out.add(p.group(1));
    }
    m = FIELD.matcher(after);
    while (m.find()) out.add(m.group(1) != null ? m.group(1) : m.group(2) != null ? m.group(2) : m.group(4));
    out.removeIf(n -> own(n, before, after));
    return out;
  }

  /** 원래 있던 이름이거나, 그 파일 안에서 만든 이름이거나, 자바스크립트에 본래 있는 속성인가. */
  public static boolean own(String n, String before, String after) {
    return BUILT_IN.contains(n) || word(n).matcher(before).find() || Pattern.compile("(?<![\\w$.\"'])" + Pattern.quote(n) + "\\s*(?:[:=(,}]|\\s(?:in|of)\\s)").matcher(after).find();
  }

  /** 매퍼가 새로 쓰는 파라미터 · 필드. 매퍼 안에서 이름 붙인 것(foreach 의 item)은 뺀다. */
  public static Set<String> properties(String before, String after) {
    Set<String> out = new LinkedHashSet<>();
    Matcher m = MAPPER.matcher(after);
    while (m.find()) {
      String name = m.group(1) != null ? m.group(1) : m.group(2);
      out.add(name.substring(name.lastIndexOf('.') + 1));
    }
    out.removeIf(n -> n.isEmpty() || Character.isDigit(n.charAt(0)) || n.startsWith("_") || n.matches("param\\d+") || word(n).matcher(before).find()
                      || Pattern.compile("\\b(?:item|index|collection|name|keyProperty)\\s*=\\s*\"" + Pattern.quote(n) + "\"").matcher(after).find());
    return out;
  }

  private static final Pattern STATEMENT = Pattern.compile("(?s)<(select|insert|update|delete|sql)\\b[^>]*?\\bid\\s*=\\s*\"([^\"]+)\".*?</\\1>");
  private static final Pattern TAG = Pattern.compile("</?[A-Za-z][^>]*>|[#$]\\{[^}]*}|<!--[\\s\\S]*?-->|/\\*[\\s\\S]*?\\*/|'[^'\\n]*'");
  /** 별칭.칼럼 · AS 별칭 · DUE_DATE. */
  private static final Pattern USED = Pattern.compile("(?<![\\w$])\\w+\\.((?!\\d)\\w+)|(?i:\\bAS)\\s+\"?(\\w+)|" + CAPITALS.pattern());

  /** 매퍼의 쿼리들이 쓰다가 고친 뒤 안 쓰는 칼럼 · 별칭(「쿼리id: 이름」)과, 없어진 쿼리의 id. 다른 조각으로 옮긴 것은 뺀다. */
  public static List<String> dropped(String before, String after) {
    List<String> out = new ArrayList<>();
    if (before.equals(after)) return out;
    Map<String, String> left = new HashMap<>();
    Matcher m = STATEMENT.matcher(after);
    while (m.find()) left.put(m.group(2), m.group());
    Map<String, Integer> had = counts(before);
    Map<String, Integer> has = counts(after);
    Matcher was = STATEMENT.matcher(before);
    while (was.find()) {
      String id = was.group(2);
      String now = left.get(id);
      if (now == null) {
        out.add(id);
        continue;
      }
      if (now.equals(was.group())) continue;
      Set<String> names = new LinkedHashSet<>();
      Matcher u = USED.matcher(TAG.matcher(was.group()).replaceAll(" "));
      while (u.find()) names.add(u.group(1) != null ? u.group(1) : u.group(2) != null ? u.group(2) : u.group());
      Map<String, Integer> kept = counts(now);
      for (String n : names) {
        String name = n.toUpperCase(Locale.ROOT);
        if (!kept.containsKey(name) && has.getOrDefault(name, 0) < had.getOrDefault(name, 0)) out.add(id + ": " + n);
      }
    }
    return out;
  }

  private static final Pattern WORD = Pattern.compile("(?:(?i:GET|SET|IS)(?=[\\w$]))?+([\\w$]*+)");

  /** 낱말(대문자)마다 나온 수. get · set 을 붙인 꼴은 붙인 이름과 뗀 이름으로 다 센다. */
  private static Map<String, Integer> counts(String text) {
    Map<String, Integer> out = new HashMap<>();
    Matcher m = WORD.matcher(text);
    while (m.find()) {
      if (m.group().isEmpty()) continue;
      out.merge(m.group().toUpperCase(Locale.ROOT), 1, Integer::sum);
      if (m.start(1) > m.start()) out.merge(m.group(1).toUpperCase(Locale.ROOT), 1, Integer::sum);
    }
    return out;
  }

  private static final Pattern IS_FIELD = Pattern.compile("(?m)^\\s*(?:private|protected|public)\\s+boolean\\s+(is([A-Z])(\\w*))\\s*[;=]");

  /** 새로 넣은 boolean isXxx 필드 가운데 JSON 에서 xxx 로 나가 화면이 isXxx 로 못 읽는 것들. */
  public static List<String> isFields(String before, String after) {
    List<String> out = new ArrayList<>();
    // 이미 이 꼴로 쓰는 클래스는 화면도 거기에 맞춰져 있다.
    if (IS_FIELD.matcher(before).find()) return out;
    boolean lombok = Pattern.compile("@(?:Data|Getter|Value)\\b").matcher(after).find();
    Matcher m = IS_FIELD.matcher(after);
    while (m.find()) {
      String name = m.group(1);
      boolean getter = lombok || Pattern.compile("\\bboolean\\s+" + name + "\\s*\\(").matcher(after).find();
      if (getter && !Pattern.compile("@JsonProperty\\(\\s*\"" + name + "\"").matcher(after).find()) out.add(name);
    }
    return out;
  }

  /** known 이 모른다고 하고 said 의 글 어디에도 안 나온 이름들. 「테이블.칼럼」 은 칼럼 이름으로 견준다. */
  public static List<String> unknown(Collection<String> names, Predicate<String> known, Collection<String> said) {
    List<String> out = new ArrayList<>();
    for (String n : names) {
      String last = n.substring(n.lastIndexOf('.') + 1);
      // 필드는 게터 · 세터나, 조회한 칼럼 이름(DUE_DATE → dueDate)으로만 나올 수 있다.
      boolean told = known.test(last) || field(last) && (known.test("get" + last) || known.test("set" + last) || known.test(snake(last)));
      Pattern p = field(last) ? word(last, snake(last)) : word(last);
      for (String s : said) told |= p.matcher(s).find();
      if (!told) out.add(n);
    }
    return out;
  }

  /** 낱말로 나온 name. get · set 을 붙인 꼴도 같은 필드로 본다. */
  private static Pattern word(String... names) {
    List<String> any = new ArrayList<>();
    for (String n : names) any.add(Pattern.quote(n));
    return Pattern.compile("(?i)(?<![\\w$])(?:get|set|is)?(?:" + String.join("|", any) + ")(?![\\w$])");
  }

  private static boolean field(String name) { return !name.equals(name.toUpperCase(Locale.ROOT)); }

  private static String snake(String name) { return name.replaceAll("(?<=[a-z0-9])(?=[A-Z])", "_"); }
}
