package ei.db.front;

import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** HEAD 의 reflog 에서 서버 것을 마지막으로 받은(Pull) 자리를 찾는다. IntelliJ 클래스를 쓰지 않는다. */
public final class PullLog {
  /** 받기 전 커밋 · 받은 커밋 · 받은 때. 내 커밋을 빼려면 「from...to」 로 견준다. */
  public record Range(String from, String to, String when) {}

  public static final String FORMAT = "--format=%H%x1f%gd%x1f%gs";
  private static final String FIELD = "\u001f";
  private static final Pattern WHEN = Pattern.compile("\\{(.+)}");
  /** 「merge origin/main: Fast-forward」 · 「rebase (start): checkout origin/main」. */
  private static final Pattern FROM = Pattern.compile("^(?:merge (?:refs/remotes/)?([^/\\s:]+)/|rebase[^:]*\\(start\\): checkout (?:refs/remotes/)?([^/\\s:]+)/).*");
  private static final Pattern PULL = Pattern.compile("^pull\\b(?!.*\\((?:pick|finish|continue|reword|squash|fixup)\\):).*");

  private PullLog() {}

  /** reflog 는 새 것부터 FORMAT 으로 적은 줄들. 받은 적이 없으면 null. */
  public static Range last(String reflog, Set<String> remotes) {
    String[] lines = reflog.replace("\r", "").strip().split("\n");
    for (int i = 0; i + 1 < lines.length; i++) {
      String[] now = lines[i].split(FIELD, -1);
      String[] before = lines[i + 1].split(FIELD, -1);
      if (now.length < 3 || before.length < 3 || now[0].equals(before[0])) continue;
      Matcher m = FROM.matcher(now[2]);
      boolean remote = m.matches() && remotes.contains(m.group(1) != null ? m.group(1) : m.group(2));
      if (!remote && !PULL.matcher(now[2]).matches()) continue;
      Matcher w = WHEN.matcher(now[1]);
      return new Range(before[0], now[0], w.find() ? w.group(1) : "");
    }
    return null;
  }

  private static final Pattern ABOUT = Pattern.compile("바뀐|바뀌었|바꼈|변경된|변경\\s*(?:사항|점|내역)|달라진|(?i:\\bpull\\b)|풀\\s*(?:받|이후|로\\b)");

  /** 받은 변경을 묻는 질문인가. 「변경해줘」 는 고치라는 말이다. */
  public static boolean about(String question) { return ABOUT.matcher(question).find(); }
}
