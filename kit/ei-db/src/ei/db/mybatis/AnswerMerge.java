package ei.db.mybatis;

import ei.db.front.AiEdits;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** AI 답에 든 매퍼 XML 을 지금 매퍼의 같은 id 자리에 넣는다. IntelliJ 클래스를 쓰지 않는다. */
public final class AnswerMerge {
  private AnswerMerge() {}

  /** text 는 넣은 뒤의 글, changed 는 바꾼 것 · added 는 새로 넣은 것 · failed 는 넣지 않은 것의 이름, notes 는 창에서 보고 정할 것을 적은 글. */
  record Result(String text, List<String> changed, List<String> added, List<String> failed, List<String> notes) {
    Result(String text, List<String> changed, List<String> added, List<String> failed) { this(text, changed, added, failed, List.of()); }
  }

  /** 매퍼 XML 의 문장을 sql 코드로 적는 답도 있다. 화면 코드의 select 태그는 문장이 아니다. */
  private static final List<String> MAPPER_LANGS = List.of("", "xml", "sql", "mybatis");
  private static final List<String> PARTS = List.of("sql", "resultMap");
  private static final String INDENT = "  ";
  private static final Pattern FILE_COMMENT = Pattern.compile("<!--[\\s=-]*+[\\w./-]*\\.xml[\\s=-]*-->\\z");
  private static final String COMMENT_OPEN = "<!--";
  private static final String COMMENT_CLOSE = "-->";
  /** 어노테이션 하나. 괄호 안에 든 어노테이션은 보지 않는다. */
  static final String ANNOTATION = "@(?!interface\\b)[\\w.]+(?:\\((?:[^()\"]|\"(?:\\\\.|[^\"\\\\\\n])*+\")*+\\))?";
  /** 이름 앞의 낱말(public · static · 타입)은 많아야 열두 개로 본다. */
  private static final Pattern JAVA_TYPE = Pattern.compile("(?m)^\\s*(?:" + ANNOTATION + "\\s+)*+(?:(?!(?:class|interface|enum|record)\\b)[\\w-]+\\s+){0,12}+(?:class|@?interface|enum|record)\\s+\\w+");
  private static final Pattern JAVA_METHOD = Pattern.compile("(?m)^[ \\t]*(?:" + ANNOTATION + "\\s+)*+(?!(?:return|new|else|throw|await)\\b)(?:(?:@?[\\w.]+(?:<[^;{}()=]*>)?(?:\\[])*|<[^;{}()=]*>)\\s+){1,12}\\w+\\s*\\((?:[^;{}=@()]|" + ANNOTATION + ")*+\\)\\s*(?:throws\\s+[\\w.,\\s]+)?[{;]");
  /** 문자열 · 주석과 빈칸. */
  private static final Pattern SPACES = Pattern.compile("(?s)\"\"\".*?\"\"\"|\"(?:\\\\.|[^\"\\\\\\n])*+\"|'(?:\\\\.|[^'\\\\\\n])*+'|//[^\\n]*+|/\\*.*?\\*/|\\s++");
  /** 자바 파일 맨 위의 주석 · package · import. */
  private static final Pattern HEAD = Pattern.compile("(?s)\\G(?:\\s++|//[^\\n]*+|/\\*.*?\\*/|((?:package|import)\\b[^;]*+;))");

  /** 코드가 들어갈 자바 파일을 적은 주석: 「// OrderDto.java」 · 「// OrderDto 클래스에 추가」. 문서 주석과 다른 파일을 가리키는 말(에서 · 참고)은 아니다. */
  private static final Pattern NAMED = Pattern.compile("(?m)^[ \\t]*+(?://+|/\\*(?!\\*))[ \\t=#\\[(<「`-]*+(?:\\d+[.)][ \\t]*+)?(?:(?:파일|수정|추가|변경|file)[ \\t]*+:[ \\t]*+)?(?:[\\w.-]++/)*+([A-Z]\\w*+)(?:\\.java\\b(?![`」]?[ \\t]*+(?:에서|처럼|참고|참조|와|과|을|를))|[ \\t]*+(?:클래스|인터페이스)?+(?:[ \\t]*+에[ \\t]*+(?:추가|넣)|(?<=스)[ \\t]*+(?:\\*/)?+$))");
  private static final Pattern JAVA_FILE = Pattern.compile("[A-Z]\\w*+\\.java\\b");
  /** 필드 · 상수 선언. 메서드 안의 변수에는 private 이 없다. */
  private static final Pattern JAVA_FIELD = Pattern.compile("(?m)^[ \\t]*+(?:" + ANNOTATION + "\\s++)*+(?:private|protected|public)\\s[^;{}()=]*+[;=]");

  /** 「교체」 할 것이 있는 답인가: 자바 클래스 · 메서드, 들어갈 파일을 적은 필드나 매퍼 XML 의 문장 · sql · resultMap. */
  public static boolean applicable(String lang, String code) {
    if (lang.equalsIgnoreCase("java")) return JAVA_TYPE.matcher(code).find() || JAVA_METHOD.matcher(code).find() || fields(code) && named(code) != null;
    return MAPPER_LANGS.contains(lang.toLowerCase(Locale.ROOT)) && code.contains("<") && !parts(MapperDoc.parse(MapperPart.whole(code, null))).isEmpty();
  }

  /** 자바 코드를 견줄 글: 빈칸을 빼되 문자열 안의 빈칸은 그대로, 주석과 낱말 사이의 것은 하나로. */
  static String bare(String java) {
    return SPACES.matcher(java).replaceAll(m -> {
      String t = m.group();
      if (t.isBlank()) return m.start() > 0 && m.end() < java.length() && Character.isJavaIdentifierPart(java.charAt(m.start() - 1)) && Character.isJavaIdentifierPart(java.charAt(m.end())) ? " " : "";
      if (t.startsWith("//")) return Matcher.quoteReplacement(t.stripTrailing() + "\n");
      if (t.startsWith("/*")) return Matcher.quoteReplacement(t.replaceAll("\\s+", " "));
      return Matcher.quoteReplacement(t.startsWith("\"\"\"") ? t.substring(3).stripIndent() : t);
    });
  }

  /** java 의 마지막 import 뒤에 names 의 import 를 더한 글. static 인 것은 「static 이름」 으로 준다. */
  static String withImports(String java, Collection<String> names) {
    if (names.isEmpty()) return java;
    int at = 0;
    boolean imports = false;
    for (Matcher m = HEAD.matcher(java); m.find(); ) {
      if (m.group(1) == null) continue;
      at = m.end();
      imports |= m.group(1).startsWith("import");
    }
    StringBuilder b = new StringBuilder();
    for (String q : names) b.append("\nimport ").append(q).append(';');
    return java.substring(0, at) + (imports ? b : at == 0 ? b.substring(1) + "\n\n" : "\n" + b) + java.substring(at);
  }

  /** 클래스 · 메서드 없이 필드 · 상수만 적은 자바 코드인가. */
  static boolean fields(String code) { return JAVA_FIELD.matcher(code).find() && !JAVA_TYPE.matcher(code).find() && !JAVA_METHOD.matcher(code).find(); }

  /** 자바 파일 이름을 적은 글인가. */
  static boolean file(String text) { return JAVA_FILE.matcher(text).find(); }

  /** 주석이 적은 클래스 이름. 여럿이면 첫 것, 없으면 null. */
  static @Nullable String named(String code) {
    Matcher m = NAMED.matcher(code);
    return m.find() ? m.group(1) : null;
  }

  /** 클래스를 적은 자바 코드인가. */
  static boolean typed(String code) { return !code.stripLeading().startsWith("<") && JAVA_TYPE.matcher(code).find(); }

  /** code 의 문장 · sql · resultMap 을 mapper 의 같은 id 것과 바꾸고, 없던 것은 맨 뒤에 넣는다. 나머지는 건드리지 않는다. */
  static Result merge(String mapper, String code) {
    String said = MapperPart.whole(code, null);
    Map<String, MapperDoc.Node> now = parts(MapperDoc.parse(mapper));
    List<String> changed = new ArrayList<>();
    List<String> added = new ArrayList<>();
    List<String> failed = new ArrayList<>();
    StringBuilder tail = new StringBuilder();
    // 뒤에서부터 바꿔야 앞의 위치가 밀리지 않는다.
    Map<MapperDoc.Node, String> edits = new TreeMap<>(Comparator.comparingInt((MapperDoc.Node n) -> n.start).reversed());
    int last = 0;
    String tab = INDENT;
    for (MapperDoc.Node n : now.values()) {
      if (n.end <= last) continue;
      last = n.end;
      tab = AiEdits.indentAt(mapper, n.start);
    }
    int end = last > 0 ? last : mapper.lastIndexOf("</mapper>");
    int before = 0;
    for (Map.Entry<String, MapperDoc.Node> e : parts(MapperDoc.parse(said)).entrySet()) {
      MapperDoc.Node n = e.getValue();
      String text = said.substring(n.start, n.end);
      String id = n.attr("id");
      String lead = said.substring(Math.min(before, n.start), n.start).strip();
      before = n.end;
      if (!text.endsWith("</" + n.name + ">") && !text.endsWith("/>")) {
        failed.add(id);
        continue;
      }
      MapperDoc.Node old = now.get(e.getKey());
      if (old != null) {
        String to = AiEdits.indented(text, AiEdits.indentAt(said, n.start), AiEdits.indentAt(mapper, old.start), 1);
        if (to.equals(mapper.substring(old.start, old.end))) continue;
        edits.put(old, to);
        changed.add(id);
      }
      else if (end >= 0) {
        // 파일 이름만 적은 주석은 넣을 곳을 말한 것이다.
        int comment = lead.endsWith(COMMENT_CLOSE) && !FILE_COMMENT.matcher(lead).find() ? lead.lastIndexOf(COMMENT_OPEN) : -1;
        tail.append(last > 0 ? "\n\n" : "").append(tab).append(comment < 0 ? "" : lead.substring(comment) + "\n" + tab).append(AiEdits.indented(text, AiEdits.indentAt(said, n.start), tab, 1)).append(last > 0 ? "" : "\n");
        added.add(id);
      }
      else failed.add(id);
    }
    StringBuilder out = new StringBuilder(mapper);
    if (!tail.isEmpty()) out.insert(end, tail);
    edits.forEach((old, to) -> out.replace(old.start, old.end, to));
    return new Result(out.toString(), changed, added, failed);
  }

  /** 두 매퍼에 다 있고 글(펼친 sql 조각까지)이 달라진 조회 문장들. after 쪽의 것. */
  static List<MapperDoc.Node> changedSelects(String before, String after) {
    MapperDoc was = MapperDoc.parse(before);
    MapperDoc now = MapperDoc.parse(after);
    Map<String, MapperDoc.Node> old = parts(was);
    List<MapperDoc.Node> out = new ArrayList<>();
    for (MapperDoc.Node s : MapperPart.selects(now)) {
      MapperDoc.Node o = old.get(key(s));
      if (o != null && (!before.substring(o.start, o.end).equals(after.substring(s.start, s.end)) || !was.plainText(o).equals(now.plainText(s)))) out.add(s);
    }
    return out;
  }

  /** 문장 · sql · resultMap. 문장은 태그가 달라도(select → update) id 가 같으면 같은 것이다. */
  static Map<String, MapperDoc.Node> parts(MapperDoc doc) {
    Map<String, MapperDoc.Node> out = new LinkedHashMap<>();
    for (MapperDoc.Node m : doc.root.children) {
      if (!"mapper".equals(m.name)) continue;
      for (MapperDoc.Node n : m.children) if (n.name != null && n.attr("id") != null && (PARTS.contains(n.name) || MapperDoc.STATEMENT_TAGS.contains(n.name))) out.put(key(n), n);
    }
    return out;
  }

  /** 같은 id 로 두 번 적은 문장 · sql · resultMap 의 id. */
  static Set<String> twice(MapperDoc doc) {
    Set<String> seen = new HashSet<>();
    Set<String> out = new LinkedHashSet<>();
    for (MapperDoc.Node m : doc.root.children) {
      if (!"mapper".equals(m.name)) continue;
      for (MapperDoc.Node n : m.children) if (n.name != null && n.attr("id") != null && (PARTS.contains(n.name) || MapperDoc.STATEMENT_TAGS.contains(n.name)) && !seen.add(key(n))) out.add(n.attr("id"));
    }
    return out;
  }

  private static String key(MapperDoc.Node n) { return (PARTS.contains(n.name) ? n.name : "") + "#" + n.attr("id") + "#" + n.attr("databaseId"); }
}
