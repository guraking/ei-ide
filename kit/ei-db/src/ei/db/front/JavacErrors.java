package ei.db.front;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** javac 가 영어로 적은 에러를 읽고, 고치기 전에도 있던 에러를 뺀다. IntelliJ 클래스를 쓰지 않는다. */
public final class JavacErrors {
  private JavacErrors() {}

  /** 에러 하나. file 은 javac 가 적은 경로(파일이 없는 에러면 빈 글), line 은 1부터(모르면 0), code 는 그 줄의 소스, detail 은 symbol · location 줄들. */
  public record Error(String file, int line, String message, String code, String detail) {
    /** AI 와 사용자에게 보일 한 덩어리. */
    public String text() {
      return (file.isEmpty() ? "" : file.substring(file.lastIndexOf('/') + 1) + (line > 0 ? ":" + line : "") + ": ") + message + (code.isEmpty() ? "" : "\n    " + code) + (detail.isEmpty() ? "" : "\n    " + detail.replace("\n", "\n    "));
    }

    /** 줄 번호가 밀려도 같은 에러로 보게. */
    private String key() { return file + "\0" + message + "\0" + code + "\0" + detail; }
  }

  private static final Pattern HEAD = Pattern.compile("^(.+\\.java):(\\d+): (error|warning): (.*)$");
  private static final Pattern BARE = Pattern.compile("^(?:error|javac): (.*)$");
  private static final Pattern END = Pattern.compile("^(?:\\d+ (?:errors?|warnings?)|Note: .*|only showing the first .*|warning: .*)$");

  public static List<Error> parse(String output) {
    List<Error> out = new ArrayList<>();
    String[] lines = output.replace("\r", "").split("\n");
    for (int i = 0; i < lines.length; i++) {
      Matcher h = HEAD.matcher(lines[i]);
      Matcher bare = BARE.matcher(lines[i]);
      boolean head = h.matches();
      if (!head && !bare.matches()) continue;
      List<String> body = new ArrayList<>();
      while (i + 1 < lines.length && !HEAD.matcher(lines[i + 1]).matches() && !BARE.matcher(lines[i + 1]).matches() && !END.matcher(lines[i + 1]).matches()) body.add(lines[++i]);
      if (!head) {
        out.add(new Error("", 0, bare.group(1).strip(), "", ""));
        continue;
      }
      if (h.group(3).equals("warning")) continue;
      int caret = -1;
      for (int k = 0; k < body.size(); k++) if (body.get(k).strip().equals("^")) caret = k;
      StringBuilder message = new StringBuilder(h.group(4).strip());
      StringBuilder detail = new StringBuilder();
      for (int k = 0; k < body.size(); k++) {
        String line = body.get(k).strip();
        if (line.isEmpty() || caret > 0 && (k == caret || k == caret - 1)) continue;
        // 화살표 앞의 줄은 메시지의 이어지는 말이다.
        if (k < caret) message.append(' ').append(line);
        else detail.append(detail.isEmpty() ? "" : "\n").append(line.replaceAll("\\s+", " "));
      }
      out.add(new Error(h.group(1).replace('\\', '/'), Integer.parseInt(h.group(2)), message.toString(), caret > 0 ? body.get(caret - 1).strip() : "", detail.toString()));
    }
    return out;
  }

  /** now 가운데 before 에 없던 것. 같은 에러가 늘었으면 늘어난 만큼. */
  public static List<Error> fresh(List<Error> before, List<Error> now) {
    List<String> had = new ArrayList<>();
    for (Error e : before) had.add(e.key());
    List<Error> out = new ArrayList<>();
    for (Error e : now) if (!had.remove(e.key())) out.add(e);
    return out;
  }
}
