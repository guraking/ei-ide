package ei.db.ai;

import ei.db.front.Plan;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 번호를 매긴 요청(1. 2. 3.)에서 답이 다루지 않은 항목을 찾는다. IntelliJ 클래스를 쓰지 않는다. */
public final class AiItems {
  private AiItems() {}

  /** 항목 하나. no 는 적힌 번호, title 은 첫 줄, text 는 항목 전체. */
  public record Item(int no, String title, String text) {}

  /** 빠진 것 하나. what 은 답에 안 나온 파일들, 항목이 통째로 빠졌으면 빈 목록. */
  public record Missing(Item item, List<String> what) {}

  /** 줄 앞의 번호. 들여 쓴 하위 번호는 항목이 아니다. */
  private static final Pattern HEAD = Pattern.compile("(?m)^ ?(?:(\\d{1,2})[.)](?!\\d)|([①-⑳]))\\s*(\\S.*)$");
  private static final String NAMES = "[\\w$-]+\\.(?i:java|kt|xml|vue|jsx?|tsx?|jsp|sql|html?|s?css)(?![\\w])";
  private static final Pattern FILE = Pattern.compile(NAMES);
  private static final int LEAST = 2;

  /** 1부터 차례로 번호를 매긴 항목들. 둘이 안 되면 빈 목록. */
  public static List<Item> of(String question) {
    String q = question.replace("\r", "");
    List<Item> out = new ArrayList<>();
    Matcher m = HEAD.matcher(q);
    int from = -1;
    String title = "";
    while (m.find()) {
      int no = m.group(1) != null ? Integer.parseInt(m.group(1)) : m.group(2).charAt(0) - '①' + 1;
      int next = out.size() + (from < 0 ? 1 : 2);
      if (no != next) continue;
      if (from >= 0) out.add(new Item(no - 1, title, q.substring(from, m.start())));
      from = m.start();
      title = m.group(3).strip();
    }
    if (from < 0) return List.of();
    // 마지막 항목 뒤의 빈 줄 다음은 모든 항목에 걸린 말이다.
    String last = q.substring(from);
    int end = last.indexOf("\n\n");
    out.add(new Item(out.size() + 1, title, end < 0 ? last : last.substring(0, end)));
    return out.size() < LEAST ? List.of() : List.copyOf(out);
  }

  /** 나눠 묻는 한 건. no 는 적힌 번호, text 는 번호를 뺀 요청, question 은 모든 요청에 걸린 말까지 더한 질문. */
  public record Ask(int no, String text, String question) {}

  private static final String SHARED = "\n\n[모든 요청에 걸린 말] 요청이 여럿이라 하나씩 묻는다. 위의 것만 다룬다.\n";
  /** 요청들이 같은 화면을 두고 하는 말. */
  private static final Pattern PLACE = Pattern.compile("화면|페이지|팝업|목록|메뉴|탭|그리드|에서|기능|" + NAMES);
  /** 다른 요청에 기대는 말. */
  private static final Pattern LEANS = Pattern.compile("(?:\\d{1,2}|[①-⑳])\\s*번|(?<![가-힣])(?:위|앞|아래)(?:의|와|처럼|에서|에\\s|\\s*(?:내용|항목|요청))|마찬가지|(?<![가-힣])(?:그|이)\\s*(?:화면|부품|쿼리|버튼|목록|팝업|그리드|칼럼|컬럼|값|데이터)|(?<![가-힣])(?:거기|여기)");

  /** 저마다 다른 잘못을 말한 항목들이면 한 건씩 물을 것들. 한 기능을 나눠 적었거나 서로 기대는 항목이면 빈 목록. */
  public static List<Ask> apart(String question) {
    String q = question.replace("\r", "");
    List<Item> items = of(q);
    if (items.isEmpty()) return List.of();
    int from = q.indexOf(items.get(0).text());
    Item last = items.get(items.size() - 1);
    String head = q.substring(0, from).strip();
    String tail = q.substring(q.lastIndexOf(last.text()) + last.text().length()).strip();
    if (PLACE.matcher(head).find()) return List.of();
    List<Ask> out = new ArrayList<>();
    for (Item i : items) {
      String text = HEAD.matcher(i.text()).replaceFirst("$3").strip();
      if (!Plan.symptoms(text) || LEANS.matcher(text).find()) return List.of();
      String more = (head + "\n" + tail).strip();
      out.add(new Ask(i.no(), text, more.isEmpty() ? text : text + SHARED + more));
    }
    return List.copyOf(out);
  }

  /** 나눠 물은 질문에서 그 요청의 말만. 나누지 않은 질문은 그대로. */
  public static String own(String question) {
    int at = question.indexOf(SHARED);
    return at < 0 ? question : question.substring(0, at);
  }

  /** 아직 묻지 않은 것들을 처음처럼 하나로 적은 글. */
  public static String joined(List<Ask> left) {
    if (left.isEmpty()) return "";
    String more = left.get(0).question().substring(left.get(0).text().length()).replace(SHARED, "");
    StringBuilder b = new StringBuilder();
    for (int k = 0; k < left.size(); k++) b.append(left.size() == 1 ? "" : k + 1 + ". ").append(left.get(k).text()).append('\n');
    return b + (more.isBlank() ? "" : "\n" + more.strip());
  }

  private static final Pattern NUMBER = Pattern.compile("(?<!\\d)(\\d{1,2})\\s*번(?![가-힣]*째)");

  /** 「2번 다시 봐줘」 에서 말한 번호들. */
  public static Set<Integer> told(String question) {
    Set<Integer> out = new LinkedHashSet<>();
    Matcher m = NUMBER.matcher(question);
    while (m.find()) out.add(Integer.parseInt(m.group(1)));
    return out;
  }

  /** 답(계획)이 다루지 않은 항목들과, 항목에 적은 파일 가운데 답에 안 나온 것. 알 수 없으면 넣지 않는다. */
  public static List<Missing> missing(String question, String answer) {
    List<Item> items = of(question);
    String said = answer.toLowerCase(Locale.ROOT);
    List<Boolean> told = new ArrayList<>();
    for (Item i : items) told.add(numbered(i.no(), answer));
    boolean numbers = told.contains(true);
    List<Missing> out = new ArrayList<>();
    for (int k = 0; k < items.size(); k++) {
      Item i = items.get(k);
      Set<String> files = new LinkedHashSet<>();
      Matcher f = FILE.matcher(i.text());
      while (f.find()) files.add(f.group());
      List<String> left = new ArrayList<>();
      for (String file : files) if (!said.contains(file.toLowerCase(Locale.ROOT).replaceFirst("\\.\\w+$", ""))) left.add(file);
      if (nothing(i.no(), answer)) continue;
      if (!files.isEmpty()) {
        if (!left.isEmpty()) out.add(new Missing(i, left.size() == files.size() && !told.get(k) ? List.of() : left));
        continue;
      }
      if (told.get(k)) continue;
      Set<String> own = names(i.text());
      for (Item o : items) if (o != i) own.removeAll(names(o.text()));
      // 이름도 번호도 없으면 다른 항목에 번호를 달았을 때만 빠진 것을 안다.
      if (own.isEmpty() ? numbers : own.stream().noneMatch(said::contains)) out.add(new Missing(i, List.of()));
    }
    return out;
  }

  private static Set<String> names(String text) {
    Set<String> out = new LinkedHashSet<>();
    Matcher m = AiMention.NAME.matcher(text);
    while (m.find()) if (AiMention.joined(m.group())) out.add(m.group().toLowerCase(Locale.ROOT));
    return out;
  }

  /** 답에 이 번호의 제목이나 「3번」 이 있는가. */
  private static boolean numbered(int no, String answer) {
    return Pattern.compile("(?m)^#{1,6}[ *]*" + no + "(?![\\d.])|^[\\s#*>-]*(?:\\*\\*)?(?:\\(?" + no + "\\s*[.)](?!\\d)|" + (char)('①' + no - 1) + ")|(?<![\\d.])" + no + "(?:\\s*(?:[,、·/~&]|와|과|하고|및)\\s*\\d{1,2}(?:\\s*번)?)*\\s*번").matcher(answer).find();
  }

  /** 답이 「3번: 고칠 것 없음」 이라고 했는가. */
  private static boolean nothing(int no, String answer) {
    return Pattern.compile("(?m)(?<![\\d.])" + no + "\\s*번[^\\n]{0,40}고칠 것(?:이|은)? 없").matcher(answer).find();
  }

  /** 빠진 것들을 한 줄에 하나씩. */
  public static List<String> lines(List<Missing> missing) {
    List<String> out = new ArrayList<>();
    for (Missing m : missing) out.add(m.item().no() + "번 「" + m.item().title() + "」" + (m.what().isEmpty() ? "" : ": " + String.join(", ", m.what())));
    return out;
  }

  /** 빠진 것만 이어서 답하게 하는 글. */
  public static String again(List<Missing> missing) {
    return "요청의 이것이 답에 없다.\n- " + String.join("\n- ", lines(missing))
           + "\n이것만 앞에서 말한 꼴로 이어서 쓴다. 이미 쓴 것은 다시 쓰지 않는다. 고칠 것이 없으면 「N번: 고칠 것 없음」 과 까닭을 한 줄로 쓴다.";
  }
}
