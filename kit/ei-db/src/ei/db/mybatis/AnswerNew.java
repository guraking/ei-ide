package ei.db.mybatis;

import ei.db.ai.AiLinks;
import ei.db.ai.AiMarkdown;
import ei.db.front.AiEdits;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** AI 의 답에서 새로 만들 파일들을 찾는다. IntelliJ 클래스를 쓰지 않는다. */
public final class AnswerNew {
  private AnswerNew() {}

  private static final String EXTENSIONS = "java|xml|vue|jspf?|html?|jsx?|tsx?|mjs|sql|css|scss|ya?ml|properties";
  private static final Pattern FILE = Pattern.compile("(?:[\\w$가-힣.@-]+[/\\\\])*[\\w$가-힣@-][\\w$가-힣.@-]*\\.(" + EXTENSIONS + ")(?!\\w)");
  private static final Pattern SAID = Pattern.compile("새(?:로운|로 만들)?\\s*파일(?:\\s*경로)?\\s*[:：]");
  /** 코드 맨 위 주석에 적은 경로. */
  private static final Pattern NOTE = Pattern.compile("^\\s*(?:<\\?xml[^>]*>\\s*)?(?://|/\\*+|<!--)\\s*([^\\n]*)");
  private static final Pattern PACKAGE = Pattern.compile("(?m)^\\s*package\\s+([\\w.]+)\\s*;");
  private static final Pattern TYPE = Pattern.compile("(?m)^(?:" + AnswerMerge.ANNOTATION + "[ \\t]+)*+(public\\s+)?(?:(?:public|abstract|final|sealed|non-sealed)\\s+)*+(?:class|@?interface|enum|record)\\s+(\\w+)");
  private static final Pattern MAPPER = Pattern.compile("<mapper\\b[^>]*\\bnamespace\\s*=\\s*\"(?:[\\w$]+\\.)*([\\w$]+)\"");
  private static final Pattern SCRIPT = Pattern.compile("(?m)^\\s*(?:import|export|module\\.exports)\\b");
  private static final Pattern EXPORT = Pattern.compile("(?m)^(?:export|module\\.exports)\\b");
  /** 클래스 선언 앞에 올 수 있는 것: 주석 · import · 어노테이션. */
  private static final Pattern BEFORE_TYPE = Pattern.compile("(?s)/\\*.*?\\*/|//[^\\n]*|\\bimport\\s[^;]*;|" + AnswerMerge.ANNOTATION);
  private static final Pattern FENCE = Pattern.compile("(?ms)^([ \\t]*)```[^\\n`]*\\n(.*?)^[ \\t]*```[ \\t]*$");
  /** 컴포넌트가 스스로 적은 이름. 라이브러리의 이름과 가리려고 대문자로 시작하는 것만 본다. */
  private static final Pattern VUE_NAME = Pattern.compile("(?:export\\s+default|defineComponent\\s*\\(|defineOptions\\s*\\()\\s*\\{\\s*name\\s*:\\s*['\"]([A-Z]\\w+)['\"]");
  private static final Pattern REACT_NAME = Pattern.compile("(?m)^export\\s+default\\s+(?:(?:async\\s+)?function\\s+|(?:React\\.)?memo\\(\\s*)?([A-Z]\\w+)\\s*[;()<]?");
  /** 파일을 새로 만들어 달라는 말. */
  private static final String KINDS = "(?:화면|페이지|메뉴|기능|게시판|팝업|컴포넌트|파일|클래스|서비스|매퍼|컨트롤러|엔티티|(?i:api|vo|dto|jsp|vue|service|mapper|controller)(?![A-Za-z]))";
  private static final Pattern WANTED = Pattern.compile("(?:신규|새로운|새로(?!\\s*고침)|새(?=\\s))\\s*(?:[\\w가-힣]+\\s+){0,3}?[\\w가-힣]*?" + KINDS + "|" + KINDS + "(?:을|를|도|은|는)?\\s*(?:신규|새로|하나)?(?:로)?\\s*(?:만들|만든|생성|작성|개발)|CRUD");
  private static final Pattern ACCESSOR = Pattern.compile("(?:get|set|is)[A-Z]\\w*");
  /** 말에 적은 클래스 이름(EquipVO). */
  private static final Pattern CLASS_NAME = Pattern.compile("(?<!\\w)[A-Z][a-z0-9]+[A-Z]\\w*");
  /** 이름을 물을 때 보일 코드의 첫 줄 수. */
  private static final int SHOWN = 6;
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
      String path = b.closed() ? path(b.lang(), b.text(), above) : null;
      // 그 파일을 import 하는 코드와, 앞에서 이미 쓴 파일을 쓰는 코드는 새 파일이 아니다.
      if (path != null && !AnswerFront.brings(b.text(), path, List.of()) && out.values().stream().noneMatch(p -> ("/" + p).endsWith("/" + path) || ("/" + path).endsWith("/" + p))) out.put(b.text(), path);
      above = "";
    }
    return out;
  }

  private static String path(String lang, String code, String above) {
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
    if (mapper.find() && code.contains("</mapper>")) return mapper.group(1) + ".xml";
    // package 를 적지 않은 클래스 하나도 이름은 안다.
    String type = lang.equalsIgnoreCase("java") ? type(code) : null;
    return type == null ? null : type + ".java";
  }

  /** 줄에 이 코드와 맞는 파일이 하나만 있으면 그것. */
  private static String only(String line, String code) {
    String found = null;
    Matcher f = FILE.matcher(line);
    while (f.find()) {
      if (!whole(f.group(1), code)) continue;
      if (f.group(1).equals("java") && !("/" + clean(f.group())).endsWith("/" + type(code) + ".java")) continue;
      if (found != null && !found.equals(clean(f.group()))) return null;
      found = clean(f.group());
    }
    return found;
  }

  /** 그 확장자의 파일 하나를 통째로 쓴 글인가. */
  private static boolean whole(String ext, String code) {
    return switch (ext) {
      case "java" -> type(code) != null;
      case "xml" -> code.contains("<mapper") && code.contains("</mapper>");
      case "vue" -> code.contains("</template>") && code.stripLeading().startsWith("<") || code.contains("</script>");
      case "jsp", "jspf" -> code.contains("<%") || code.contains("<html");
      case "html", "htm" -> code.contains("<html");
      default -> ext.matches("m?[jt]sx?") && SCRIPT.matcher(code).find();
    };
  }

  /** 클래스 하나를 처음부터 끝까지 쓴 자바 글의 클래스 이름(public 인 것, 없으면 맨 앞의 것). 메서드 · 필드만 쓴 글이면 null. */
  private static @Nullable String type(String code) {
    Matcher m = TYPE.matcher(code);
    String name = null;
    while (m.find()) {
      if (name == null && !BEFORE_TYPE.matcher(PACKAGE.matcher(code.substring(0, m.start())).replaceAll("")).replaceAll("").isBlank()) return null;
      if (name == null || m.group(1) != null) name = m.group(2);
      if (m.group(1) != null) break;
    }
    return code.stripTrailing().endsWith("}") ? name : null;
  }

  /** package 를 적은 자바 글인가. */
  static boolean packaged(String code) { return PACKAGE.matcher(code).find(); }

  /** 파일을 새로 만들어 달라는 질문인가. */
  public static boolean wanted(String question) { return WANTED.matcher(question).find(); }

  /** 새 클래스를 만들어 달라는 질문에, 클래스 이름을 어디에도 적지 않고 필드 · getter · setter 만 쓴 자바 코드인가. 이름이 같은 필드가 있는 다른 VO 의 것이 아니다. */
  public static boolean homeless(String code, String above, String question) {
    if (!wanted(question) || AnswerMerge.typed(code) || AnswerMerge.named(code) != null || CLASS_NAME.matcher(above).find()) return false;
    List<String> methods = AiLinks.methods(code);
    for (String m : methods) if (!ACCESSOR.matcher(m).matches()) return false;
    return !methods.isEmpty() || AnswerMerge.fields(code);
  }

  /**
   * 화면이나 스크립트 파일 하나를 통째로 썼는데 이름이 없는 코드들 → 코드가 스스로 적은 컴포넌트 이름으로 정한 파일 이름(모르면 빈 글).
   * 새로 만들어 달라는 질문이거나 바로 위에 새로 만든다고 적은 것만이다. 아니면 원본을 고친 것일 수 있다.
   */
  public static Map<String, String> nameless(String answer, String question, List<AnswerWhole.Source> sources) {
    Map<String, String> out = new LinkedHashMap<>();
    String above = "";
    for (AiMarkdown.Block b : AiMarkdown.parse(answer)) {
      if (!b.code()) {
        above = above + "\n" + b.text();
        continue;
      }
      String code = b.text();
      String ext = AiMarkdown.extension(b.lang());
      if (ext.startsWith("htm") && code.stripLeading().startsWith("<template")) ext = "vue";
      boolean file = ext.matches("vue|jspf?|html?") && whole(ext, code) || ext.matches("m?[jt]sx?") && EXPORT.matcher(code).find();
      if (file && b.closed() && !AiEdits.marked(code) && (wanted(question) || wanted(above)) && path(b.lang(), code, above) == null) out.put(code, component(ext, code, sources));
      above = "";
    }
    return out;
  }

  private static String component(String ext, String code, List<AnswerWhole.Source> sources) {
    Matcher m = (ext.equals("vue") ? VUE_NAME : REACT_NAME).matcher(code);
    if (!ext.matches("vue|[jt]sx") || !m.find()) return "";
    String name = m.group(1) + "." + ext;
    return sources.stream().anyMatch(s -> s.name().equals(name)) ? "" : name;
  }

  /** 이름이 없는 코드들의 파일 이름만 묻는 글. */
  public static String ask(Collection<String> codes) {
    StringBuilder b = new StringBuilder("[Moa 확인] 위 답의 아래 코드에 파일 이름이 없다. 코드와 설명은 다시 쓰지 말고, 코드마다 파일 경로만 차례대로 한 줄에 하나씩 적는다. "
                                        + "새 파일이면 받은 소스의 비슷한 파일과 폴더 · 이름 짓는 방식을 맞춘 경로를, 있는 파일을 고친 것이면 그 파일의 경로를 적는다.\n");
    int n = 0;
    for (String c : codes) b.append(++n).append(")\n").append(c.lines().filter(l -> !l.isBlank()).limit(SHOWN).collect(Collectors.joining("\n"))).append("\n…\n");
    return b.toString();
  }

  /** ask 에 답한 경로들. 코드의 수와 다르거나 같은 경로가 또 있으면 어느 것의 이름인지 몰라 빈 목록이다. */
  public static List<String> paths(String answer, int count) {
    List<String> out = new ArrayList<>();
    for (String line : answer.split("\n")) {
      Matcher f = FILE.matcher(line);
      if (f.find()) out.add(clean(f.group()));
    }
    return out.size() == count && Set.copyOf(out).size() == count ? out : List.of();
  }

  /** 코드 블록 바로 위에 파일 이름을 적은 답. names 는 코드 → 경로, 원본에 있는 파일이면 새 파일이라고 적지 않는다. */
  public static String named(String answer, Map<String, String> names, List<AnswerWhole.Source> sources) {
    Set<String> done = new HashSet<>();
    return FENCE.matcher(answer.replace("\r", "")).replaceAll(m -> {
      String code = AiMarkdown.parse(m.group()).get(0).text();
      String path = names.getOrDefault(code, "");
      if (path.isEmpty() || !done.add(code)) return Matcher.quoteReplacement(m.group());
      boolean there = sources.stream().anyMatch(s -> s.path() != null && ("/" + s.path()).endsWith("/" + path));
      return Matcher.quoteReplacement("\n" + m.group(1) + (there ? "파일: " : "새 파일: ") + path + "\n\n" + m.group());
    });
  }

  private static String clean(String path) { return path.replace('\\', '/').replaceFirst("^(?:\\./)+", ""); }
}
