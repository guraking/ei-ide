package ei.db.mybatis;

import ei.db.ai.AiMarkdown;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** AI 의 답에서 새로 만들 파일들을 찾는다. IntelliJ 클래스를 쓰지 않는다. */
public final class AnswerNew {
  private AnswerNew() {}

  private static final String EXTENSIONS = "java|xml|vue|jsx?|tsx?|mjs|sql|css|scss|ya?ml|properties";
  private static final Pattern FILE = Pattern.compile("(?:[\\w$가-힣.@-]+[/\\\\])*[\\w$가-힣@-][\\w$가-힣.@-]*\\.(" + EXTENSIONS + ")(?!\\w)");
  private static final Pattern SAID = Pattern.compile("새(?:로운|로 만들)?\\s*파일(?:\\s*경로)?\\s*[:：]");
  /** 코드 맨 위 주석에 적은 경로. */
  private static final Pattern NOTE = Pattern.compile("^\\s*(?:<\\?xml[^>]*>\\s*)?(?://|/\\*+|<!--)\\s*([^\\n]*)");
  private static final Pattern PACKAGE = Pattern.compile("(?m)^\\s*package\\s+([\\w.]+)\\s*;");
  private static final Pattern TYPE = Pattern.compile("(?m)^(?:" + AnswerMerge.ANNOTATION + "[ \\t]+)*+(public\\s+)?(?:(?:public|abstract|final|sealed|non-sealed)\\s+)*+(?:class|@?interface|enum|record)\\s+(\\w+)");
  private static final Pattern MAPPER = Pattern.compile("<mapper\\b[^>]*\\bnamespace\\s*=\\s*\"(?:[\\w$]+\\.)*([\\w$]+)\"");
  private static final Pattern SCRIPT = Pattern.compile("(?m)^\\s*(?:import|export|module\\.exports)\\b");
  /** 코드 블록 앞에서 파일 이름을 찾아보는 줄 수. */
  private static final int ABOVE = 3;

  /** 코드 → 적은 경로. 파일 하나를 통째로 쓴 코드만이고, 그 파일이 이미 있는지는 보지 않는다. 폴더를 적지 않았으면 이름만이다. */
  public static Map<String, String> of(String answer) {
    Map<String, String> out = new LinkedHashMap<>();
    String above = "";
    for (AiMarkdown.Block b : AiMarkdown.parse(answer)) {
      if (!b.code()) {
        above = above + "\n" + b.text();
        continue;
      }
      String path = b.closed() ? path(b.text(), above) : null;
      // 그 파일을 import 하는 코드와, 앞에서 이미 쓴 파일을 쓰는 코드는 새 파일이 아니다.
      if (path != null && !AnswerFront.brings(b.text(), path, List.of()) && out.values().stream().noneMatch(p -> ("/" + p).endsWith("/" + path) || ("/" + path).endsWith("/" + p))) out.put(b.text(), path);
      above = "";
    }
    return out;
  }

  private static String path(String code, String above) {
    List<String> lines = above.lines().filter(l -> !l.isBlank()).toList();
    lines = lines.subList(Math.max(0, lines.size() - ABOVE), lines.size());
    for (int k = lines.size() - 1; k >= 0; k--) {
      Matcher said = SAID.matcher(lines.get(k));
      if (!said.find()) continue;
      Matcher f = FILE.matcher(lines.get(k));
      if (f.find(said.end())) return clean(f.group());
    }
    Matcher pack = PACKAGE.matcher(code);
    if (pack.find()) {
      // 파일 이름은 public 인 것의 이름이다. 없으면 맨 앞의 것.
      String type = null;
      for (Matcher m = TYPE.matcher(code); m.find(); ) {
        if (type == null || m.group(1) != null) type = m.group(2);
        if (m.group(1) != null) break;
      }
      return type == null ? null : pack.group(1).replace('.', '/') + "/" + type + ".java";
    }
    Matcher note = NOTE.matcher(code);
    String path = note.find() ? only(note.group(1), code) : null;
    for (int k = lines.size() - 1; k >= 0 && path == null; k--) path = only(lines.get(k), code);
    if (path != null) return path;
    Matcher mapper = MAPPER.matcher(code);
    return mapper.find() && code.contains("</mapper>") ? mapper.group(1) + ".xml" : null;
  }

  /** 줄에 이 코드와 맞는 파일이 하나만 있으면 그것. */
  private static String only(String line, String code) {
    String found = null;
    Matcher f = FILE.matcher(line);
    while (f.find()) {
      if (!whole(f.group(1), code)) continue;
      if (found != null && !found.equals(clean(f.group()))) return null;
      found = clean(f.group());
    }
    return found;
  }

  /** 그 확장자의 파일 하나를 통째로 쓴 글인가. */
  private static boolean whole(String ext, String code) {
    return switch (ext) {
      case "java" -> PACKAGE.matcher(code).find();
      case "xml" -> code.contains("<mapper") && code.contains("</mapper>");
      case "vue" -> code.contains("</template>") && code.stripLeading().startsWith("<") || code.contains("</script>");
      default -> ext.matches("m?[jt]sx?") && SCRIPT.matcher(code).find();
    };
  }

  private static String clean(String path) { return path.replace('\\', '/').replaceFirst("^(?:\\./)+", ""); }
}
