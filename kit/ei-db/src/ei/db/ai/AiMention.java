package ei.db.ai;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 질문에서 파일 · 클래스 · 메서드로 볼 이름을 고른다. 사람이 쓴 줄의 이름과 붙여 넣은 코드 · 스택 트레이스의 이름을 나눈다. IntelliJ 클래스를 쓰지 않는다. */
final class AiMention {
  private AiMention() {}

  /** 적힌 이름 하나. folder 는 이름 앞에 적은 폴더(없으면 빈 글), block 은 그 이름이 든 문단(소문자). */
  record Mention(String name, String folder, String block) {}

  /**
   * @param files  확장자까지 적은 파일
   * @param names  OrderService · selectOrder · part-list 처럼 낱말을 이은 이름, 첫 글자가 큰 이름
   * @param weak   order · MCO 처럼 업무 용어일 수도 있는 한 낱말
   * @param pasted 붙여 넣은 코드의 이름
   * @param frames 스택 트레이스의 파일, 적힌 차례로
   */
  record Read(List<Mention> files, List<Mention> names, List<Mention> weak, List<Mention> pasted, List<Mention> frames) {}

  private static final Pattern FILE = Pattern.compile("(?<![\\w$])((?:[\\w$.@가-힣-]+[/\\\\])*+)([\\w$-]+(?:\\.[\\w$-]+)*?\\.(?:" + String.join("|", AiSource.EXTS) + "))(?![\\w$])(?!\\.[A-Za-z])", Pattern.CASE_INSENSITIVE);
  private static final Pattern FRAME = Pattern.compile("\\bat\\s+[\\w$.<>/@]+\\(([\\w$]+\\.(?:java|kt)):\\d+\\)");
  /** vue 파일 이름 · 폴더 이름처럼 - 로 이은 것도 하나로. */
  static final Pattern NAME = Pattern.compile("[A-Za-z_$][\\w$]*(?:-[A-Za-z0-9_$]+)*");
  private static final Pattern JOINED = Pattern.compile(".*[a-z0-9$][A-Z].*|.*[A-Z]{2}[a-z].*|.*\\w[_-]\\w.*");
  private static final Pattern HANGUL = Pattern.compile("[가-힣]");
  private static final Pattern CODE = Pattern.compile("^\\s*(?:at\\s+[\\w$.]+\\(|import\\s|package\\s|//|/?\\*|@\\w|</?[A-Za-z!]).*|.*[;{}]\\s*(?:(?://|/\\*|--).*)?$|^\\s*(?:<\\w[^>]*>|[)\\]}]).*");
  private static final Pattern CODE_SIGN = Pattern.compile("[=<({;]");
  private static final Pattern BLOCK = Pattern.compile("\\n\\s*\\n|\\n(?=\\s*(?:\\d{1,2}[.)]|[①-⑳])\\s*\\S)");

  /** 문단과 번호를 매긴 항목마다 나눈 글. */
  static List<String> blocks(String question) { return List.of(BLOCK.split(question.replace("\r", ""))); }

  static Read of(String question) {
    Read out = new Read(new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
    for (String block : blocks(question)) {
      String low = block.toLowerCase(Locale.ROOT);
      for (String line : block.split("\n")) line(line, low, out);
    }
    return out;
  }

  private static void line(String line, String block, Read out) {
    Matcher frame = FRAME.matcher(line);
    if (frame.find()) {
      do out.frames().add(new Mention(frame.group(1), "", block)); while (frame.find());
      return;
    }
    boolean code = CODE.matcher(line).matches() || !HANGUL.matcher(line).find() && CODE_SIGN.matcher(line).find();
    StringBuilder rest = new StringBuilder(line);
    Matcher f = FILE.matcher(line);
    while (f.find()) {
      (code ? out.pasted() : out.files()).add(new Mention(f.group(2), f.group(1).replace('\\', '/').toLowerCase(Locale.ROOT), block));
      for (int k = f.start(); k < f.end(); k++) rest.setCharAt(k, ' ');
    }
    Matcher n = NAME.matcher(rest);
    while (n.find()) {
      String name = n.group();
      if (!AiSource.askable(name)) continue;
      Mention m = new Mention(name, "", block);
      if (code) out.pasted().add(m);
      else if (joined(name)) out.names().add(m);
      else out.weak().add(m);
    }
  }

  /** 낱말을 이은 이름인가(orderNo · ORDER_NO · part-list). */
  static boolean joined(String name) { return JOINED.matcher(name).matches(); }
}
