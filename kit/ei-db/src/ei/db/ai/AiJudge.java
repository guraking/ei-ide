package ei.db.ai;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** AI 가 하나씩 판정해야 찾기가 끝나는 것들. Moa 가 번호를 매겨 묻고 「판정 N: …」 을 받아 적는다. 토큰을 비워도 남는다. IntelliJ 클래스를 쓰지 않는다. */
public final class AiJudge {
  public static final String YES = "맞음";
  public static final String NO = "아님";
  public static final String UNKNOWN = "모름";
  /** 읽어서 풀린 것에 적는 말. */
  private static final String READ = "읽음";

  enum Kind {
    SAME("같은 에러가 날 수 있는 자리", "맞음 = 요청의 상황에서 이 자리도 에러가 날 수 있어 고친다 / 아님 = 나지 않는다. 막아 주는 조건을 까닭에 적는다"),
    UNREAD("보기로 하고 아직 읽지 않은 파일", "read_file 로 읽으면 저절로 풀린다 / 아님 = 볼 필요가 없다. 까닭을 적는다"),
    UNSURE("확인 안 됨으로 적은 것", "맞음 = 읽은 줄로 확인했다 / 아님 = 틀린 말이었다. 근거가 된 파일과 줄을 까닭에 적는다");
    final String title;
    final String how;
    Kind(String title, String how) {
      this.title = title;
      this.how = how;
    }
  }

  /** place: 고칠 곳에 적을 이름(파일.쿼리id), 없으면 파일 경로나 빈 글. what: 한 줄로 적는 것, text: 판정할 때 보이는 소스. */
  private static final class Item {
    final int no;
    final Kind kind;
    final String place;
    final String what;
    final String text;
    String verdict = "";
    String why = "";
    Item(int no, Kind kind, String place, String what, String text) {
      this.no = no;
      this.kind = kind;
      this.place = place;
      this.what = what;
      this.text = text;
    }
    /** 답을 받았는가. 읽지 않은 파일은 읽거나 볼 필요가 없다고 해야 풀린다. */
    boolean done() { return !verdict.isEmpty() && (kind != Kind.UNREAD || verdict.equals(NO) || verdict.equals(READ)); }
  }

  /** 한 번에 묻는 글의 길이(글자). 넘는 것은 앞의 것을 판정한 뒤에 묻는다. */
  private static final int ASK = 14_000;
  /** 까닭으로 받아들이는 가장 짧은 길이(글자). 「아님」 만 적은 것은 답이 아니다. */
  private static final int WHY = 4;
  private static final Pattern SAID = Pattern.compile("(?m)^[\\s>*#-]*판정\\s*(\\d+)\\s*[:：][\\s*]*(맞음|아님|모름)[\\s*]*[—–:,.-]*\\s*(.*)$");

  private final Map<String, Item> items = new LinkedHashMap<>();

  void add(Kind kind, String key, String place, String what, String text) {
    Item had = items.get(kind + "\0" + key);
    // 한 번 읽은 파일의 다른 곳을 또 보기로 했다. 앞의 답은 그 전의 것이다.
    if (had != null && kind == Kind.UNREAD && had.done()) {
      had.verdict = "";
      had.why = "";
    }
    if (had == null) items.put(kind + "\0" + key, new Item(items.size() + 1, kind, place, what, text));
  }

  /** 답에 적힌 판정들. 까닭이 없는 「아님」 은 받지 않는다. */
  void said(String text) {
    for (Matcher m = SAID.matcher(text); m.find(); ) {
      int no = Integer.parseInt(m.group(1));
      String why = m.group(3).replace("**", "").strip();
      for (Item i : items.values()) {
        if (i.no != no || i.verdict.equals(READ)) continue;
        if (m.group(2).equals(NO) && why.length() < WHY) {
          AiCuts.note("판정", no + "번(" + i.what + ") 은 까닭 없이 「아님」 이라 받지 않음");
          continue;
        }
        i.verdict = m.group(2);
        i.why = why;
      }
    }
  }

  /** 이 파일을 읽었다. */
  void read(java.util.function.Predicate<String> same) {
    for (Item i : items.values()) if (i.kind == Kind.UNREAD && same.test(i.place)) i.verdict = READ;
  }

  /** 이 파일은 볼 필요가 없다고 까닭과 함께 적었다. */
  void apart(String path, String line) {
    String why = line.replaceFirst(".*?\\.\\w{2,5}(?!\\w)", "").replaceFirst("^[\\s—–:·,-]+", "");
    if (why.length() < WHY) return;
    for (Item i : items.values()) {
      if (i.kind != Kind.UNREAD || !i.place.equals(path) || i.done()) continue;
      i.verdict = NO;
      i.why = why;
    }
  }

  /** 아직 판정하지 않은 수. */
  int waiting() {
    int n = 0;
    for (Item i : items.values()) if (!i.done()) n++;
    return n;
  }

  /** 남은 것을 판정하게 하는 글. 남은 것이 없으면 빈 글. */
  String ask() {
    if (waiting() == 0) return "";
    StringBuilder b = new StringBuilder("[판정할 것] 번호마다 하나씩 따져 모두 판정한다. judge 를 부르거나 「판정 번호: 맞음 | 아님 | 모름 — 까닭」 을 한 줄씩 적는다. 아래 소스로 모자라면 read_file 로 그 쿼리를 읽고 판정한다. 읽어도 정할 수 없을 때만 모름이라고 한다.\n");
    int asked = 0;
    for (Kind k : Kind.values()) {
      boolean head = false;
      for (Item i : items.values()) {
        if (i.kind != k || i.done()) continue;
        String one = i.no + ". " + i.what + "\n" + (i.text.isEmpty() ? "" : i.text.indent(3));
        if (b.length() + one.length() > ASK && asked > 0) continue;
        if (!head) b.append("\n").append(k.title).append(" (").append(k.how).append(")\n");
        head = true;
        b.append(one);
        asked++;
      }
    }
    int left = waiting() - asked;
    if (left > 0) {
      b.append("\n남은 ").append(left).append("개는 이것을 판정한 뒤에 묻는다.\n");
      AiCuts.note("판정 " + ASK + "자", "한 번에 다 묻지 못해 " + left + "개는 다음 차례에 물음");
    }
    return b.append('\n').toString();
  }

  /** 메모에 적는 글. */
  String text() {
    StringBuilder b = new StringBuilder();
    for (Item i : items.values()) if (!i.verdict.equals(READ)) b.append("- ").append(i.no).append(". ").append(i.kind.title).append(" · ").append(i.what).append(" : ").append(!i.verdict.isEmpty() ? i.verdict + (i.why.isEmpty() ? "" : " — " + i.why) : "아직 판정하지 않음").append('\n');
    return b.isEmpty() ? "" : "\n## 판정\n" + b;
  }

  /** 고쳐야 한다고 판정했는데 cause 의 「고칠 곳」 에 없는 자리들. 「- 파일.쿼리 줄: 까닭」. */
  String forgotten(String cause) {
    int at = cause.lastIndexOf("고칠 곳");
    String places = at < 0 ? "" : cause.substring(at);
    StringBuilder b = new StringBuilder();
    for (Item i : items.values()) if (same(i) && !named(places, i)) b.append("- ").append(i.place).append(" (").append(i.what).append("): ").append(i.why.isEmpty() ? "같은 에러가 날 수 있다" : i.why).append('\n');
    return b.toString();
  }

  private static boolean same(Item i) { return i.kind == Kind.SAME && i.verdict.equals(YES); }

  /** text 에 이 자리의 쿼리 이름이 있는가. 다른 파일에도 같은 이름이 있으면 파일 이름까지 있어야 한다. */
  private boolean named(String text, Item item) {
    int dot = item.place.lastIndexOf('.');
    String id = item.place.substring(dot + 1);
    boolean twin = false;
    for (Item i : items.values()) twin |= i.kind == Kind.SAME && !i.place.equals(item.place) && i.place.endsWith("." + id);
    return word(text, id) && (!twin || word(text, item.place.substring(0, dot)));
  }

  /** 쿼리 이름 없이 묶음만 적었어도, 이 자리의 첫 줄이 text 에 있으면 고친 것으로 본다. */
  private static boolean coded(String text, Item item) {
    String line = item.text.strip().lines().findFirst().orElse("").strip();
    return !line.isEmpty() && text.replaceAll("[ \\t]+", " ").contains(line.replaceAll("[ \\t]+", " "));
  }

  private static boolean word(String text, String name) { return Pattern.compile("(?<![\\w$])" + Pattern.quote(name) + "(?![\\w$])").matcher(text).find(); }

  /** 「고칠 곳」 · 「원인」 으로 늘어놓기만 한 줄들. 이름만 적고 코드를 빠뜨린 자리를 고친 것으로 보지 않는다. */
  private static final Pattern LISTED = Pattern.compile("(?m)^[#*\\s]*고칠 곳[*:：\\s]*\\R(?:[ \\t]*\\R)*(?:[ \\t]*[-*•].*(?:\\R|\\z))+");

  /** 목록 한 줄. */
  private static final Pattern LIST = Pattern.compile("^[ \\t]*[-*•][ \\t]+(.*\\S)[ \\t]*$");

  /** answer 에 path 의 파일 제목이 있는가. */
  private static boolean headed(String answer, String path) {
    String name = path.substring(path.lastIndexOf('/') + 1);
    return answer.lines().anyMatch(l -> l.startsWith("### ") && word(l, name));
  }

  private static final Pattern CAUSES = Pattern.compile("(?m)^[#*\\s]*원인[*:：\\s]*\\R(?:[ \\t]*\\R)*(?:[ \\t]*[-*•].*(?:\\R|\\z))+");

  /** 고쳐야 한다고 판정했는데 answer 가 고치지도, 까닭을 말하지도 않은 자리들. 한 줄에 하나씩. */
  List<String> missed(String answer) {
    String told = told(answer);
    List<String> out = new ArrayList<>();
    for (Item i : items.values()) if (same(i) && !named(told, i) && !coded(told, i)) out.add(i.what + (i.why.isEmpty() ? "" : " (" + i.why + ")"));
    return out;
  }

  private static String told(String answer) { return LISTED.matcher(CAUSES.matcher(answer).replaceAll("")).replaceAll(""); }

  /** 처음 쓴 답(first)에서 item 을 고치지 않는 까닭을 적은 목록 줄. 없으면 빈 글. */
  private String spared(String first, Item item) {
    for (String l : told(first).split("\n")) {
      Matcher m = LIST.matcher(l);
      if (m.matches() && named(m.group(1), item)) return m.group(1);
    }
    return "";
  }

  /** 이어서 쓴 답(more)이 고친 자리를 answer 의 「고칠 곳」 목록에도 적는다. 목록이 없는 답은 그대로 둔다. */
  String listed(String answer, String more) {
    Matcher m = LISTED.matcher(answer);
    if (!m.find()) return answer;
    StringBuilder b = new StringBuilder();
    for (Item i : items.values()) if (same(i) && coded(more, i) && !named(m.group(), i)) b.append("- ").append(i.what).append('\n');
    if (b.isEmpty()) return answer;
    String list = m.group().stripTrailing();
    return answer.substring(0, m.start()) + list + "\n" + b + answer.substring(m.start() + list.length() + (m.group().length() > list.length() ? 1 : 0));
  }

  /** 답 끝에 붙일, 끝내 확인하지 못한 것들과 고쳐야 하는데 answer 에 없는 자리들. first 는 원본과 비교해 다시 묻기 전의 답이다. 없으면 빈 글. */
  String left(String answer, String first, boolean change) {
    StringBuilder b = new StringBuilder();
    String told = told(answer);
    if (change) for (Item i : items.values()) {
      if (!same(i) || named(told, i) || coded(told, i)) continue;
      String spared = spared(first, i);
      if (spared.isEmpty()) b.append("- 고쳐야 한다고 판정했지만 이 답에 고친 코드가 없음: ").append(i.what).append(i.why.isEmpty() ? "" : " (" + i.why + ")").append('\n');
      else b.append("- 고쳐야 한다고 판정했다가 다시 보고 고치지 않은 곳: ").append(spared).append('\n');
    }
    for (Item i : items.values()) {
      if (i.kind == Kind.UNREAD && !i.done() && headed(answer, i.place)) {
        AiCuts.note("확인 안 된 것", i.place + " 은(는) 답이 고친 파일이라 읽지 않은 파일에서 뺌");
        continue;
      }
      if (i.verdict.equals(UNKNOWN) || !i.done()) b.append("- ").append(i.kind.title).append(": ").append(i.what).append(i.why.isEmpty() ? "" : " (" + i.why + ")").append('\n');
    }
    if (b.isEmpty()) return "";
    AiCuts.note("확인 안 된 것", b.toString().replace("\n", " / "));
    return "\n\n## 확인 안 된 것\n" + b.toString().stripTrailing() + "\n";
  }
}
