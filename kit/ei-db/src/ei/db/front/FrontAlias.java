package ei.db.front;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** vite · vue · webpack 설정 파일의 alias 를 글로 읽는다. IntelliJ 클래스를 쓰지 않는다. */
public final class FrontAlias {
  private FrontAlias() {}

  private static final Pattern SET = Pattern.compile("\\.set\\(\\s*['\"]([^'\"]+)['\"]\\s*,\\s*([^;\\n]*?)(?=\\)\\s*\\.(?:set|end)\\(|[;\\n]|$)");
  private static final Pattern FIND = Pattern.compile("find\\s*:\\s*(?:['\"]([^'\"]+)['\"]|/\\^?((?:\\\\.|[^/\\\\]++)++)/)\\s*,\\s*replacement\\s*:\\s*([^\\n}]*)");
  private static final Pattern ENTRY = Pattern.compile("(?:['\"]([^'\"\\s]+)['\"]|(?<![\\w$.])([A-Za-z_@~#$][\\w$]*))\\s*:\\s*((?:[\\w$.]*\\(|['\"])[^\\n]*?)(?=,\\s*(?:['\"][^'\"\\s]+['\"]|[A-Za-z_@~#$][\\w$]*)\\s*:|\\n|$)");
  private static final Pattern BLOCK = Pattern.compile("\\balias\\s*:\\s*\\{");
  private static final Pattern LITERAL = Pattern.compile("['\"]([^'\"]*)['\"]");

  /** spec 을 설정 파일 폴더에서 본 경로 후보로. 맞는 것이 없으면 빈 목록. */
  public static List<String> targets(String config, String spec) {
    List<String> out = new ArrayList<>();
    Matcher m = SET.matcher(config);
    while (m.find()) add(out, m.group(1), m.group(2), spec);
    m = FIND.matcher(config);
    while (m.find()) add(out, m.group(1) != null ? m.group(1) : m.group(2).replace("\\/", "/").replaceAll("\\$$", ""), m.group(3), spec);
    m = BLOCK.matcher(config);
    while (m.find()) {
      int end = m.end();
      for (int depth = 1; end < config.length() && depth > 0; end++) {
        if (config.charAt(end) == '{') depth++;
        if (config.charAt(end) == '}') depth--;
      }
      Matcher e = ENTRY.matcher(config.substring(m.end(), end));
      while (e.find()) add(out, e.group(1) != null ? e.group(1) : e.group(2), e.group(3), spec);
    }
    return out;
  }

  /** value 의 경로 문자열들을 잇는다: resolve(__dirname, '..', 'common/src') · new URL('./src', import.meta.url) · resolve('src'). */
  private static void add(List<String> out, String key, String value, String spec) {
    boolean exact = key.endsWith("$");
    String k = exact ? key.substring(0, key.length() - 1) : key.endsWith("/") ? key.substring(0, key.length() - 1) : key;
    if (!spec.equals(k) && (exact || !spec.startsWith(k + "/"))) return;
    String dir = null;
    Matcher m = LITERAL.matcher(value.replaceAll("(?:,\\s*)?import\\.meta\\.url.*", ""));
    while (m.find()) dir = dir == null || dir.isEmpty() || m.group(1).startsWith("/") ? m.group(1) : dir.replaceFirst("/$", "") + "/" + m.group(1).replaceFirst("^\\./", "");
    if (dir == null || dir.isEmpty() || dir.matches("[A-Za-z]:.*")) return;
    out.add(dir.replaceAll("^\\.?/|/$", "") + spec.substring(k.length()));
  }
}
