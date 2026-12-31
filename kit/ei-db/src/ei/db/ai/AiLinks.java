package ei.db.ai;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.HashSet;
import java.util.HashMap;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 답에 나온 파일 · 클래스 · 메서드 · 쿼리 이름을 소스의 자리로 잇는다. 실제로 있는 이름만 잇고, 여러 곳이면 앞의 소스(물어본 파일 먼저)를 고른다.
 * IntelliJ 클래스를 쓰지 않는다.
 */
public final class AiLinks {
  private AiLinks() {}

  /** 찾아볼 소스 하나. */
  public record Source(String path, String text) {
    String file() { return path.substring(path.lastIndexOf('/') + 1); }
    String base() { return file().replaceFirst("\\..*$", ""); }
  }

  /** 소스의 자리: offset 은 text 에서의 자리. */
  public record Spot(String path, int offset) {}

  private static final Pattern CODE = Pattern.compile("(?s)<a\\s.*?</a>|<code>(.*?)</code>|<[^>]*>");
  /** 표시 없이 적은 이름: 파일 이름, 두 낱말이 넘는 클래스(.메서드). */
  private static final Pattern BARE = Pattern.compile("(?<![\\w$./&;-])(?:[A-Za-z_][\\w-]*\\.(?:java|kt|xml|vue|jsx?|tsx?|jsp|sql)(?::L?\\d+)?|[A-Z][a-z0-9]+(?:[A-Z][A-Za-z0-9]*)+(?:[.#][a-z]\\w*(?:\\(\\))?)?)(?![\\w$-])");
  /** L10 · L10~18 · L25, 40. */
  private static final Pattern LINES = Pattern.compile("(?<![\\w&])L\\d{1,6}(?:\\s*[-~–,·]\\s*L?\\d{1,6})*(?![\\w.])");
  private static final Pattern NUMBER = Pattern.compile("L?(\\d{1,6})");
  private static final Pattern FILE = Pattern.compile("((?:[\\w$가-힣.@-]+/)*[\\w$가-힣@-]+(?:\\.[\\w-]+)*\\.(?:java|kt|xml|vue|jsx?|tsx?|mjs|cjs|sql|jspf?|html?|css|scss|properties|ya?ml|json|pks|pkb|prc|fnc))(?:[:#]L?(\\d+)(?:[-~]L?\\d+)?)?");
  private static final int MAX_FILES = 40;

  /** 글에 적힌 파일들(경로나 이름). */
  public static List<String> files(String text) {
    Set<String> out = new LinkedHashSet<>();
    Matcher m = FILE.matcher(text);
    while (m.find()) out.add(m.group(1));
    return AiCuts.first(List.copyOf(out), MAX_FILES, "글에 적힌 파일");
  }

  private static final Pattern MEMBER = Pattern.compile("(?:[a-z][\\w$]*\\.)*([A-Za-z_$][\\w$]*)[.#]([A-Za-z_$][\\w$]*)");
  private static final Pattern NAME = Pattern.compile("[A-Za-z_$][\\w$]*");
  /** 글 그대로 찾아볼 코드 조각의 길이(글자). */
  private static final int SNIPPET = 8;

  /** 글(HTML)의 이름들과 줄 번호(L10)에 링크를 단다. 줄 번호는 「L10」 으로 묻는다. href 는 이름을 주면 주소를, 이을 수 없으면 null 을 준다. */
  public static String link(String html, Function<String, String> href) {
    StringBuilder b = new StringBuilder();
    Matcher m = CODE.matcher(html);
    int last = 0;
    while (m.find()) {
      bare(html.substring(last, m.start()), href, b);
      last = m.end();
      String to = m.group(1) == null ? null : href.apply(unescape(m.group(1)));
      if (to == null) b.append(m.group());
      else b.append("<a href=\"").append(to).append("\">").append(m.group()).append("</a>");
    }
    bare(html.substring(last), href, b);
    return b.toString();
  }

  /** 폴더가 둘 넘게 붙은 경로. 링크 주소 안의 것은 앞 글자로 걸러진다. */
  private static final Pattern LONG_PATH = Pattern.compile("(?<![\\w/.\"=:$@-])([\\w$@.가-힣-]+)/(?:[\\w$@.가-힣-]+/)+([\\w$@가-힣-]+(?:\\.[\\w-]+)+)(?![\\w/])");

  /** 화면에 보일 글(HTML)의 긴 경로를 파일 이름으로 줄인다. 같은 이름이 다른 경로로 또 나오면 맨 앞 폴더를 남긴다(a/…/X.java). */
  public static String brief(String html) {
    Map<String, Set<String>> paths = new HashMap<>();
    for (Matcher m = LONG_PATH.matcher(html); m.find(); ) paths.computeIfAbsent(m.group(2), x -> new HashSet<>()).add(m.group());
    if (paths.isEmpty()) return html;
    return LONG_PATH.matcher(html).replaceAll(m -> Matcher.quoteReplacement(paths.get(m.group(2)).size() > 1 ? m.group(1) + "/…/" + m.group(2) : m.group(2)));
  }

  private static void bare(String text, Function<String, String> href, StringBuilder b) {
    Matcher lines = LINES.matcher(text);
    int last = 0;
    while (lines.find()) {
      words(text.substring(last, lines.start()), href, b);
      last = lines.end();
      b.append(NUMBER.matcher(lines.group()).replaceAll(n -> {
        String to = href.apply("L" + n.group(1));
        return Matcher.quoteReplacement(to == null ? n.group() : "<a href=\"" + to + "\">" + n.group() + "</a>");
      }));
    }
    words(text.substring(last), href, b);
  }

  private static void words(String text, Function<String, String> href, StringBuilder b) {
    Matcher m = BARE.matcher(text);
    int last = 0;
    while (m.find()) {
      String to = href.apply(m.group());
      if (to == null) continue;
      b.append(text, last, m.start()).append("<a href=\"").append(to).append("\">").append(m.group()).append("</a>");
      last = m.end();
    }
    b.append(text.substring(last));
  }

  /** link 가 물어볼 이름들. */
  public static Set<String> names(String html) {
    Set<String> out = new LinkedHashSet<>();
    link(html, n -> {
      out.add(n);
      return null;
    });
    return out;
  }

  private static String unescape(String s) { return s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&"); }

  /** name 이 가리키는 자리. 없으면 null. */
  public static Spot find(String name, List<Source> sources) {
    String n = name.strip().replaceFirst("\\s*\\([\\w\\s,.<>\\[\\]]*\\)\\s*;?$", "");
    Matcher f = FILE.matcher(n);
    if (f.matches()) {
      for (Source s : sources) {
        if (!s.path().equals(f.group(1)) && !s.path().endsWith("/" + f.group(1))) continue;
        return new Spot(s.path(), f.group(2) == null ? 0 : offset(s.text(), Integer.parseInt(f.group(2))));
      }
      return null;
    }
    Matcher m = MEMBER.matcher(n);
    if (m.matches()) {
      boolean known = false;
      for (Source s : sources) {
        if (!s.base().equals(m.group(1))) continue;
        known = true;
        int at = defined(s.text(), m.group(2));
        if (at >= 0) return new Spot(s.path(), at);
      }
      // 이름의 주인이 소스인데 그 안에 없으면 없는 이름이다.
      if (known) return null;
      // orderMapper.selectList 처럼 필드 이름으로 부른 것.
      String owner = Character.toUpperCase(m.group(1).charAt(0)) + m.group(1).substring(1);
      if (!owner.equals(m.group(1))) for (Source s : sources) {
        int at = s.base().equals(owner) ? defined(s.text(), m.group(2)) : -1;
        if (at >= 0) return new Spot(s.path(), at);
      }
    }
    else if (NAME.matcher(n).matches()) {
      for (Source s : sources) if (s.base().equals(n)) return new Spot(s.path(), Math.max(0, defined(s.text(), n)));
      for (Source s : sources) {
        int at = defined(s.text(), n);
        if (at >= 0) return new Spot(s.path(), at);
      }
      // 테이블 · 칼럼은 처음 나온 자리.
      if (!n.matches("[A-Z][A-Z0-9]*_[A-Z0-9_]+")) return null;
      for (Source s : sources) {
        Matcher at = word(n).matcher(s.text());
        if (at.find()) return new Spot(s.path(), at.start());
      }
      return null;
    }
    String literal = name.strip();
    if (literal.length() < SNIPPET || !literal.matches("(?s).*[\\w가-힣]{3}.*")) return null;
    for (Source s : sources) {
      int at = s.text().indexOf(literal);
      if (at >= 0) return new Spot(s.path(), at);
    }
    return null;
  }

  private static Pattern word(String name) { return Pattern.compile("(?<![\\w$])" + Pattern.quote(name) + "(?![\\w$])"); }

  /** text 에서 name 을 정의한 자리: 쿼리 id · 클래스 · 메서드 · 함수 · 필드. 없으면 -1. */
  static int defined(String text, String name) {
    if (text.stripLeading().startsWith("<") && text.contains("<mapper")) {
      Matcher id = Pattern.compile("\\bid\\s*=\\s*\"" + Pattern.quote(name) + "\"").matcher(text);
      return id.find() ? id.start() : -1;
    }
    if (!text.contains(name)) return -1;
    Matcher type = Pattern.compile("\\b(?:class|interface|enum|record|function|const|let|var)\\s+" + Pattern.quote(name) + "(?![\\w$])").matcher(text);
    if (type.find()) return type.end() - name.length();
    for (AiMethods.Method m : AiMethods.methods(text)) {
      if (!m.name().equals(name)) continue;
      Matcher at = Pattern.compile("(?<![\\w$])" + Pattern.quote(name) + "\\s*(?:[(:=]|<)").matcher(text).region(m.from(), m.to());
      return at.find() ? at.start() : m.from();
    }
    // 몸이 없는 메서드와 필드.
    Matcher rest = Pattern.compile("(?m)^[ \\t]+(?!return\\b|throw\\b|new\\b|else\\b)(?:[\\w$<>\\[\\],.?@]+[ \\t]+)+(" + Pattern.quote(name) + ")\\s*(?:\\([^;{}]*\\)\\s*(?:throws[^;{]*)?;|[;=])").matcher(text);
    return rest.find() ? rest.start(1) : -1;
  }

  /** 1부터 세는 줄의 첫 글자(빈칸은 건너뜀) 자리. 줄이 모자라면 끝 줄. */
  public static int offset(String text, int line) {
    int at = 0;
    for (int k = 1; k < line; k++) {
      int next = text.indexOf('\n', at);
      if (next < 0) break;
      at = next + 1;
    }
    while (at < text.length() && (text.charAt(at) == ' ' || text.charAt(at) == '\t')) at++;
    return Math.min(at, text.length());
  }

  /** offset 이 든 줄(1부터). */
  public static int line(String text, int offset) {
    int n = 1;
    for (int k = 0; k < Math.min(offset, text.length()); k++) if (text.charAt(k) == '\n') n++;
    return n;
  }

  /** offset 이 든 메서드 · 함수 · 쿼리의 이름. 없으면 빈 글. */
  public static String method(String text, int offset) {
    boolean mapper = text.stripLeading().startsWith("<") && text.contains("<mapper");
    for (AiMethods.Method m : mapper ? AiMethods.statements(text) : AiMethods.methods(text)) if (m.from() <= offset && offset < m.to()) return m.name();
    return "";
  }

  /** 메서드 · 쿼리의 이름들. 파일 차례로. */
  public static List<String> methods(String text) {
    List<String> out = new ArrayList<>();
    for (AiMethods.Method m : AiMethods.all(text)) out.add(m.name());
    return out;
  }

  private static final Pattern NOTE = Pattern.compile("^\\s*(?://|/\\*|\\*|@).*");

  /** 메서드 · 쿼리마다 [시작, 끝). script 면 세미콜론 없이 이어진 앞 문장을 떼고 바로 위 주석부터다. */
  public static List<int[]> units(String text, boolean script) {
    List<int[]> out = new ArrayList<>();
    for (AiMethods.Method m : AiMethods.all(text)) {
      int from = m.from();
      Matcher name = script ? word(m.name()).matcher(text).region(m.from(), m.to()) : null;
      if (name != null) {
        // 이름은 앞 문장에도 나올 수 있다. 괄호나 = 가 뒤따르는 첫 자리가 정의다.
        while (name.find()) {
          if (!Pattern.compile("^\\s*(?:[(<=:])").matcher(text.substring(name.end(), Math.min(text.length(), name.end() + 20))).find()) continue;
          from = text.lastIndexOf('\n', name.start()) + 1;
          while (from > m.from()) {
            int up = text.lastIndexOf('\n', from - 2) + 1;
            if (up < m.from() || !NOTE.matcher(text.substring(up, from - 1)).matches()) break;
            from = up;
          }
          from = Math.max(from, m.from());
          break;
        }
      }
      out.add(new int[]{from, m.to()});
    }
    return out;
  }
  /**
   * 찾는 동안 보낸 것들(파일 경로 · 「경로 (a~b줄)」 · 「검색 「…」」 · 「파일 「…」」 · 「테이블 …」)을 사람이 보는 목록으로 줄인다.
   * 같은 파일은 한 줄에 모아 횟수를 적고 파일 이름만 보인다(이름이 같은 파일이 있으면 맨 앞 폴더를 붙인다). 검색은 아래에 따로 모은다.
   */
  public static String listed(java.util.List<String> sent) {
    java.util.Map<String, Integer> files = new java.util.LinkedHashMap<>();
    java.util.Map<String, Integer> searches = new java.util.LinkedHashMap<>();
    for (String one : sent) {
      String line = one.strip();
      if (line.isEmpty()) continue;
      if (line.startsWith("검색") || line.startsWith("파일 「") || line.startsWith("테이블 ")) searches.merge(line, 1, Integer::sum);
      else files.merge(line.replaceAll("\\s*\\([^()]*줄\\)\\s*$", ""), 1, Integer::sum);
    }
    java.util.Map<String, Integer> names = new java.util.HashMap<>();
    for (String path : files.keySet()) names.merge(path.substring(path.lastIndexOf('/') + 1), 1, Integer::sum);
    StringBuilder b = new StringBuilder();
    for (java.util.Map.Entry<String, Integer> e : files.entrySet()) {
      String path = e.getKey();
      String name = path.substring(path.lastIndexOf('/') + 1);
      boolean twin = names.get(name) > 1 && path.contains("/");
      b.append(twin ? path.substring(0, path.indexOf('/')) + "/…/" + name : name).append(e.getValue() > 1 ? " (" + e.getValue() + "번)" : "").append('\n');
    }
    if (!searches.isEmpty() && b.length() > 0) b.append('\n');
    for (java.util.Map.Entry<String, Integer> e : searches.entrySet()) b.append(e.getKey()).append(e.getValue() > 1 ? " (" + e.getValue() + "번)" : "").append('\n');
    return b.toString().stripTrailing();
  }
}
