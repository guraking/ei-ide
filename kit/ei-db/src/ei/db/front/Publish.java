package ei.db.front;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 화면이 쓰는 class 의 퍼블리싱 스타일(CSS · SCSS)과, 같은 모양의 퍼블리싱 HTML 을 찾는다. IntelliJ 클래스를 쓰지 않는다. */
public final class Publish {
  private Publish() {}

  private static final Pattern CLASS = Pattern.compile("(?<![\\w-])(?:class|className|:class)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|\\{[\"'`]([^\"'`]*)[\"'`]})");
  private static final Pattern NAME = Pattern.compile("(?<![\\w$.-])[A-Za-z_][\\w]*(?:-+[\\w]+)*(?![\\w(.-])");
  private static final Pattern STYLE = Pattern.compile("(?i).*\\.(?:css|scss|less)");
  private static final Pattern MARKUP = Pattern.compile("(?i).*\\.html?");
  private static final Pattern MINIFIED = Pattern.compile("(?i).*[.-]min\\.css");
  private static final Pattern COMMENT = Pattern.compile("(?s)/\\*.*?\\*/");
  private static final Pattern DATA = Pattern.compile("url\\(\\s*['\"]?data:[^)]*\\)");
  /** 이만큼 class 가 같아야 이 화면의 퍼블리싱으로 본다: 수와, 화면이 쓰는 class 가운데의 몫. */
  private static final int SAME = 3;
  private static final double SHARE = 0.4;
  /** 보내는 스타일 한 파일의 글자 수. */
  private static final int MAX_STYLE = 8_000;
  /** 이보다 긴 SCSS 블록은 안에서 맞는 것만 고른다. */
  private static final int LONG = 1_500;

  /** text 가 class 로 쓰는 이름들. */
  public static Set<String> classes(String text) {
    Set<String> out = new LinkedHashSet<>();
    Matcher m = CLASS.matcher(text);
    while (m.find()) {
      Matcher n = NAME.matcher(m.group(1) != null ? m.group(1) : m.group(2) != null ? m.group(2) : m.group(3));
      while (n.find()) out.add(n.group());
    }
    return out;
  }

  /** 스타일 파일들(경로 → 글)에서 used 를 정한 규칙들: 많이 정한 파일부터 limit 개, 경로 → 그 규칙들의 글. */
  public static Map<String, String> styles(Map<String, String> files, Set<String> used, int limit) {
    Map<String, Integer> count = new LinkedHashMap<>();
    files.forEach((p, t) -> {
      if (!STYLE.matcher(p).matches() || MINIFIED.matcher(p).matches()) return;
      int n = 0;
      for (String c : used) if (t.contains("." + c) && selector(c).matcher(t).find()) n++;
      if (n > 0) count.put(p, n);
    });
    List<String> order = new ArrayList<>(count.keySet());
    order.sort((a, b) -> count.get(b) - count.get(a));
    Map<String, String> out = new LinkedHashMap<>();
    Set<String> left = new HashSet<>(used);
    for (String p : order) {
      if (out.size() >= limit) break;
      // 같은 스타일을 scss 와 묶은 css 로 둘 다 둔 프로젝트에서 같은 것을 두 번 보내지 않는다.
      if (left.stream().noneMatch(c -> selector(c).matcher(files.get(p)).find())) continue;
      String some = rules(files.get(p), used);
      if (some.length() > MAX_STYLE) some = some.substring(0, some.lastIndexOf('\n', MAX_STYLE) + 1);
      if (some.isBlank()) continue;
      left.removeIf(c -> selector(c).matcher(files.get(p)).find());
      out.put(p, some);
    }
    return out;
  }

  private static Pattern selector(String name) { return Pattern.compile("\\." + Pattern.quote(name) + "(?![\\w-])"); }

  /** used 를 정한 규칙만 남긴 글. 긴 @media · SCSS 블록은 안에서 맞는 것만 남긴다. */
  static String rules(String css, Set<String> used) {
    StringBuilder out = new StringBuilder();
    List<Pattern> all = new ArrayList<>();
    for (String c : used) all.add(selector(c));
    // 글자로 넣은 그림은 보낼 것이 없다.
    rules(DATA.matcher(css).replaceAll("url(data:)"), all, out);
    return out.toString();
  }

  private static void rules(String css, List<Pattern> used, StringBuilder out) {
    int from = 0;
    for (int k = 0; k < css.length(); k++) {
      k = skipped(css, k);
      if (k >= css.length()) break;
      char c = css.charAt(k);
      if (c == ';') from = k + 1;
      if (c != '{') continue;
      int end = close(css, k);
      String block = css.substring(from, end).strip();
      String head = css.substring(from, k);
      String code = COMMENT.matcher(block).replaceAll("");
      if (used.stream().anyMatch(p -> p.matcher(code).find())) {
        if (block.length() <= LONG || !css.substring(k + 1, Math.max(k + 1, end - 1)).contains("{")) out.append(block).append("\n\n");
        else {
          StringBuilder in = new StringBuilder();
          String mine = COMMENT.matcher(head).replaceAll("");
          if (used.stream().anyMatch(p -> p.matcher(mine).find())) in.append(own(css.substring(k + 1, end - 1)));
          rules(css.substring(k + 1, end - 1), used, in);
          out.append(head.strip()).append(" {\n").append(in.toString().stripTrailing()).append("\n}\n\n");
        }
      }
      from = end;
      k = end - 1;
    }
  }

  /** SCSS 블록에서 안쪽 블록을 뺀, 그 선택자 자신의 선언들. */
  private static String own(String body) {
    StringBuilder out = new StringBuilder();
    int from = 0;
    for (int k = 0; k < body.length(); k++) {
      k = skipped(body, k);
      if (k >= body.length()) break;
      if (body.charAt(k) == ';') {
        out.append(body, from, k + 1);
        from = k + 1;
      }
      if (body.charAt(k) != '{') continue;
      from = close(body, k);
      k = from - 1;
    }
    String rest = body.substring(Math.min(from, body.length())).strip();
    if (!rest.isEmpty()) out.append("\n  ").append(rest);
    return out.toString().stripTrailing() + "\n";
  }

  /** at 이 주석이나 문자열의 시작이면 그 끝 다음, 아니면 at. */
  private static int skipped(String s, int at) {
    if (s.startsWith("/*", at)) {
      int end = s.indexOf("*/", at + 2);
      return end < 0 ? s.length() : skipped(s, end + 2);
    }
    char c = at < s.length() ? s.charAt(at) : ' ';
    if (c == '"' || c == '\'') {
      int end = s.indexOf(c, at + 1);
      int line = s.indexOf('\n', at);
      if (end > 0 && (line < 0 || end < line)) return skipped(s, end + 1);
    }
    return at;
  }

  /** open 의 「{」 와 짝인 「}」 다음. */
  private static int close(String s, int open) {
    int depth = 0;
    for (int k = open; k < s.length(); k++) {
      k = skipped(s, k);
      if (k >= s.length()) break;
      if (s.charAt(k) == '{') depth++;
      if (s.charAt(k) == '}' && --depth == 0) return k + 1;
    }
    return s.length();
  }

  /** files 의 HTML 가운데 path 의 화면(class 가 used)과 class 가 가장 많이 같은 것. 같은 것이 적으면 null. */
  public static @Nullable String markup(FrontFlow.Files files, Collection<String> paths, String path, Set<String> used) {
    String best = null;
    int most = SAME - 1;
    for (String p : paths) {
      if (!MARKUP.matcher(p).matches() || p.equals(path)) continue;
      files.check();
      int n = 0;
      for (String c : classes(files.text(p))) if (used.contains(c)) n++;
      if (n > most && n >= used.size() * SHARE) {
        best = p;
        most = n;
      }
    }
    return best;
  }
}
