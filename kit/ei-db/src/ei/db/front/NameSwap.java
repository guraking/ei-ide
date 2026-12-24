package ei.db.front;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 본보기 소스의 기능 이름을 새 이름으로 바꾼다: Order → DeliveryPlan 이면 orderNo → deliveryPlanNo, TB_ORDER → TB_DELIVERY_PLAN,
 * /orders → /delivery-plans, shop.order.X → shop.deliveryplan.X, 한글 「주문 목록」 → 「배송 계획 목록」. 낱말 안쪽(border)과 SQL 의 ORDER BY 는 두고,
 * 복사하지 않는 클래스 · 파일을 가리키는 자리(keep)도 둔다. IntelliJ 클래스를 쓰지 않는다.
 */
public final class NameSwap {
  /** 글의 [from, to) 는 바꾸지 않는다. */
  public record Keep(int from, int to) {}

  private static final Set<String> GENERIC = Set.of("controller", "service", "impl", "mapper", "dao", "repository", "view", "views", "page", "list", "form", "detail", "popup", "dialog", "modal",
      "index", "main", "api", "apis", "store", "composable", "use", "request", "response", "req", "res", "dto", "vo", "model", "entity", "search", "save", "create", "update", "delete", "edit", "select",
      "param", "params", "condition", "cond", "result", "info", "item", "items", "data", "rest", "query", "command", "common", "js", "ts", "vue", "component", "tab", "grid", "panel", "header", "section");

  private static final Pattern WORD = Pattern.compile("[A-Z]+(?![a-z])|[A-Z]?[a-z]+|\\d+");
  /** 자바 · 매퍼 글의 클래스 전체 이름과 package · import 줄: 이 안의 소문자 이름은 패키지다. */
  private static final Pattern PACKAGE = Pattern.compile("(?m)^\\s*(?:package|import)\\s+(?:static\\s+)?[\\w.*]+|\\b[a-z]\\w*(?:\\.[a-z]\\w*)+\\.(?=[A-Z])");
  private static final Pattern STYLE = Pattern.compile("(?is)<style\\b[^>]*>.*?</style\\s*>|\\bstyle\\s*=\\s*(?:\"[^\"]*\"|'[^']*')");
  /** 스타일 속성 이름들. */
  private static final Pattern CSS_NAMES = Pattern.compile("(?:align|justify|place)-items|user-select|content-visibility|(?<![\\w-])(?:order|content|color|font|position|display)(?=\\s*:)");
  /** 「주문자」 처럼 다른 낱말이 되는 뒤 글자. */
  private static final String OTHER_WORD = "[자인처서]";

  private final List<String> from;
  private final List<String> to;
  private final Pattern name;
  private final Pattern korean;
  private final String koreanTo;
  private final boolean joined;
  private final boolean rawForm;

  /** from · to 는 낱말마다 대문자로 시작하는 이름(DeliveryPlan). 한글 이름은 비어도 된다. */
  public NameSwap(String from, String to, String koreanFrom, String koreanTo) {
    this.from = words(from);
    this.to = words(to);
    if (this.from.isEmpty() || this.to.isEmpty()) throw new IllegalArgumentException(from + " → " + to);
    String pascal = camel(this.from, true);
    String lower = camel(this.from, false);
    String flat = String.join("", this.from);
    joined = this.from.size() > 1;
    List<String> forms = new ArrayList<>(List.of(
        "(?<pascal>" + pascal + ")(?<ps>e?s)?(?![a-z])",
        "(?<![A-Za-z])(?<camel>" + lower + ")(?<cs>e?s)?(?![a-z])",
        "(?<![A-Za-z])(?<upper>" + String.join("_", this.from).toUpperCase(Locale.ROOT) + ")(?<us>E?S)?(?![A-Za-z])"));
    // 줄임말 이름(BOM)은 BOMController 처럼 대문자 그대로 붙는다.
    String raw = from.trim();
    if (!raw.equals(pascal) && raw.matches("[A-Z][A-Za-z0-9]*")) {
      forms.add("(?<![A-Z])(?<raw>" + raw + ")" + (Character.isUpperCase(raw.charAt(raw.length() - 1)) ? "(?:(?=[A-Z][a-z]|(?:VO|DTO|DAO)(?![a-z]))|(?<=[a-z]" + raw + ")(?![A-Za-z])|(?<rs>e?s)(?![a-z]))" : "(?<rs>e?s)?(?![a-z])"));
    }
    rawForm = forms.size() > 3;
    if (joined) {
      forms.add("(?<![A-Za-z])(?<kebab>" + String.join("-", this.from) + ")(?<ks>e?s)?(?![a-z])");
      forms.add("(?<![A-Za-z])(?<snake>" + String.join("_", this.from) + ")(?<ss>e?s)?(?![a-z])");
      forms.add("(?<![A-Za-z])(?<flat>" + flat + ")(?<fs>e?s)?(?![a-z])");
    }
    name = Pattern.compile(String.join("|", forms));
    boolean ko = !koreanFrom.isBlank() && !koreanTo.isBlank();
    korean = ko ? Pattern.compile("(?<![가-힣])" + Pattern.quote(koreanFrom.trim()).replace(" ", "\\E\\s*\\Q") + "(?!" + OTHER_WORD + ")") : null;
    this.koreanTo = koreanTo.trim();
  }

  static List<String> words(String name) {
    List<String> out = new ArrayList<>();
    Matcher m = WORD.matcher(name);
    while (m.find()) out.add(m.group().toLowerCase(Locale.ROOT));
    return out;
  }

  private static String camel(List<String> words, boolean first) {
    StringBuilder b = new StringBuilder();
    for (String w : words) b.append(b.isEmpty() && !first ? w : Character.toUpperCase(w.charAt(0)) + w.substring(1));
    return b.toString();
  }

  /** 마지막 낱말을 복수로: delivery → deliveries, box → boxes. */
  private static List<String> plural(List<String> words) {
    String w = words.get(words.size() - 1);
    String p = w.matches(".*[^aeiou]y") ? w.substring(0, w.length() - 1) + "ies" : w.matches(".*(?:s|x|z|ch|sh)") ? w + "es" : w + "s";
    List<String> out = new ArrayList<>(words);
    out.set(out.size() - 1, p);
    return out;
  }

  /** 이름이 든 글인가(낱말 안쪽은 세지 않음). */
  public boolean in(String text) { return !apply(text, false, List.of()).equals(text); }

  /**
   * 소스 글을 바꾼다.
   *
   * @param packages 자바 · 매퍼 XML 이면 true(패키지 이름은 붙여 쓴다)
   */
  public String apply(String text, boolean packages, Collection<Keep> keep) {
    List<Keep> no = new ArrayList<>(keep);
    Matcher style = STYLE.matcher(text);
    while (style.find()) {
      Matcher css = CSS_NAMES.matcher(text).region(style.start(), style.end());
      while (css.find()) no.add(new Keep(css.start(), css.end()));
    }
    List<Keep> flat = new ArrayList<>();
    if (packages) {
      Matcher p = PACKAGE.matcher(text);
      while (p.find()) flat.add(new Keep(p.start(), p.end()));
    }
    StringBuilder out = new StringBuilder();
    Matcher m = name.matcher(text);
    int at = 0;
    while (m.find()) {
      if (inside(no, m.start(), m.end()) || clause(text, m)) continue;
      out.append(text, at, m.start()).append(replacement(text, m, inside(flat, m.start(), m.end())));
      at = m.end();
    }
    out.append(text.substring(at));
    return korean == null ? out.toString() : korean.matcher(out).replaceAll(Matcher.quoteReplacement(koreanTo));
  }

  private static boolean inside(List<Keep> list, int from, int to) {
    for (Keep k : list) if (from < k.to() && to > k.from()) return true;
    return false;
  }

  private static final Pattern BY = Pattern.compile("(?is)(?:\\s|/\\*.*?\\*/|--[^\\n]*\\n)+(?:siblings\\s+)?by\\b");

  /** WITHIN GROUP ( · GROUP_CONCAT( · GROUP_ID(. */
  private static final Pattern FUNCTION = Pattern.compile("(?i)_(?:CONCAT|ID)\\s*\\((?!\\s*\\+)");
  private static final Pattern WITHIN = Pattern.compile("(?i)\\bWITHIN\\s+$");

  /** ORDER BY · ORDER SIBLINGS BY · GROUP BY · orderBy · @Order · SQL 함수. */
  private static boolean clause(String text, Matcher m) {
    boolean word = m.group().equalsIgnoreCase("order") || m.group().equalsIgnoreCase("group");
    if (word && m.group().equalsIgnoreCase("group") && (FUNCTION.matcher(text).region(m.end(), text.length()).lookingAt() || WITHIN.matcher(text).region(Math.max(0, m.start() - 20), m.start()).find())) return true;
    return word && (BY.matcher(text).region(m.end(), text.length()).lookingAt() || text.startsWith("By", m.end()) || m.start() > 0 && text.charAt(m.start() - 1) == '@');
  }

  /** 이름 바로 뒤가 람다 · 감소 · 메서드 호출이면 주소 마디가 아니라 변수다. */
  private static final Pattern VARIABLE = Pattern.compile("->|--(?![\\w-])|\\.\\w+\\(");

  private String replacement(String text, Matcher m, boolean inPackage) {
    if (rawForm && m.group("raw") != null) return camel(m.group("rs") == null ? to : plural(to), true);
    if (m.group("pascal") != null) return camel(m.group("ps") == null ? to : plural(to), true);
    if (m.group("upper") != null) return String.join("_", m.group("us") == null ? to : plural(to)).toUpperCase(Locale.ROOT);
    boolean many = m.group("cs") != null || joined && (m.group("ks") != null || m.group("ss") != null || m.group("fs") != null);
    List<String> w = many ? plural(to) : to;
    char before = m.start() == 0 ? ' ' : text.charAt(m.start() - 1);
    char after = m.end() == text.length() ? ' ' : text.charAt(m.end());
    if (inPackage || joined && m.group("flat") != null) return String.join("", w);
    if (Character.isUpperCase(after)) return camel(w, false);
    if (joined && m.group("snake") != null || after == '_' || before == '_' && m.start() > 1 && Character.isLetterOrDigit(text.charAt(m.start() - 2))) return String.join("_", w);
    // 주소 · 파일 경로 · class="order-list" 의 마디.
    if (!(joined && m.group("kebab") != null) && VARIABLE.matcher(text).region(m.end(), text.length()).lookingAt()) return camel(w, false);
    if (joined && m.group("kebab") != null || before == '/' || after == '/' || before == '-' || after == '-') return String.join("-", w);
    return camel(w, false);
  }

  /** 새 파일 경로(뿌리 폴더에서의 상대 경로). 자바면 폴더는 패키지 이름이라 붙여 쓴다. */
  public String file(String path) {
    int slash = path.lastIndexOf('/') + 1;
    boolean java = path.endsWith(".java");
    String dir = java ? apply("import " + path.substring(0, slash).replace('/', '.'), true, List.of()).substring("import ".length()).replace('.', '/') : apply("/" + path.substring(0, slash), false, List.of()).substring(1);
    return dir + apply("/" + path.substring(slash), false, List.of()).substring(1);
  }

  /** 파일 이름들에 가장 많이 든 낱말 묶음(OrderView · OrderController · order.js → Order). 못 고르면 빈 글. */
  public static String guess(Collection<String> names) {
    Map<String, Integer> count = new HashMap<>();
    for (String n : names) {
      List<String> w = words(n.replaceFirst("\\.\\w+$", ""));
      Set<String> seen = new java.util.HashSet<>();
      for (int i = 0; i < w.size(); i++) {
        for (int k = i + 1; k <= w.size() && !GENERIC.contains(w.get(k - 1)); k++) {
          String one = camel(w.subList(i, k), true);
          if (one.length() > 1 && seen.add(one)) count.merge(one, 1, Integer::sum);
        }
      }
    }
    String best = "";
    int most = 0;
    for (Map.Entry<String, Integer> e : count.entrySet()) {
      int c = e.getValue();
      if (c > most || c == most && (e.getKey().length() > best.length() || e.getKey().length() == best.length() && e.getKey().compareTo(best) < 0)) {
        most = c;
        best = e.getKey();
      }
    }
    return best.isEmpty() ? best : spelled(best, names);
  }

  /** 파일 이름들에 적힌 대소문자 그대로(Bom → BOM). 여러 가지면 많이 쓴 것. */
  private static String spelled(String name, Collection<String> names) {
    Map<String, Integer> count = new HashMap<>();
    Pattern p = Pattern.compile(Pattern.quote(name), Pattern.CASE_INSENSITIVE);
    for (String n : names) {
      Matcher m = p.matcher(n);
      if (m.find() && Character.isUpperCase(m.group().charAt(0))) count.merge(m.group(), 1, Integer::sum);
    }
    String best = name;
    for (Map.Entry<String, Integer> e : count.entrySet()) if (e.getValue() > count.getOrDefault(best, 0)) best = e.getKey();
    return best;
  }
}
