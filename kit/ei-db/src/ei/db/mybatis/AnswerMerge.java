package ei.db.mybatis;

import ei.db.front.AiEdits;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

/** AI 답에 든 매퍼 XML 을 지금 매퍼의 같은 id 자리에 넣는다. IntelliJ 클래스를 쓰지 않는다. */
public final class AnswerMerge {
  private AnswerMerge() {}

  /** text 는 넣은 뒤의 글, changed 는 바꾼 것 · added 는 새로 넣은 것 · failed 는 끝까지 받지 못해 넣지 않은 것의 이름. */
  record Result(String text, List<String> changed, List<String> added, List<String> failed) {}

  /** 매퍼 XML 의 문장을 sql 코드로 적는 답도 있다. 화면 코드의 select 태그는 문장이 아니다. */
  private static final List<String> MAPPER_LANGS = List.of("", "xml", "sql", "mybatis");
  private static final List<String> PARTS = List.of("sql", "resultMap");
  private static final String INDENT = "  ";
  private static final String COMMENT_OPEN = "<!--";
  private static final String COMMENT_CLOSE = "-->";
  private static final Pattern JAVA_TYPE = Pattern.compile("(?m)^\\s*(?:[\\w-]+\\s+)*(?:class|interface|enum|record)\\s+\\w+");
  private static final Pattern JAVA_METHOD = Pattern.compile("(?m)^[ \\t]*(?!(?:return|new|else|throw|await)\\b)(?:[\\w.]+(?:<[^;{}()=]*>)?(?:\\[])*\\s+)+\\w+\\s*\\([^;{}=]*\\)\\s*(?:throws\\s+[\\w.,\\s]+)?[{;]");

  /** 「교체」 할 것이 있는 답인가: 자바 클래스 · 메서드나 매퍼 XML 의 문장 · sql · resultMap. */
  public static boolean applicable(String lang, String code) {
    if (lang.equalsIgnoreCase("java")) return JAVA_TYPE.matcher(code).find() || JAVA_METHOD.matcher(code).find();
    return MAPPER_LANGS.contains(lang.toLowerCase(Locale.ROOT)) && code.contains("<") && !parts(MapperDoc.parse(MapperPart.whole(code, null))).isEmpty();
  }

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
    for (MapperDoc.Node n : now.values()) last = Math.max(last, n.end);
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
        String to = AiEdits.indented(text, AiEdits.indentAt(said, n.start), AiEdits.indentAt(mapper, old.start));
        if (to.equals(mapper.substring(old.start, old.end))) continue;
        edits.put(old, to);
        changed.add(id);
      }
      else if (end >= 0) {
        int comment = lead.endsWith(COMMENT_CLOSE) ? lead.lastIndexOf(COMMENT_OPEN) : -1;
        tail.append(last > 0 ? "\n\n" : "").append(INDENT).append(comment < 0 ? "" : lead.substring(comment) + "\n" + INDENT).append(AiEdits.indented(text, AiEdits.indentAt(said, n.start), INDENT)).append(last > 0 ? "" : "\n");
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

  private static String key(MapperDoc.Node n) { return (PARTS.contains(n.name) ? n.name : "") + "#" + n.attr("id") + "#" + n.attr("databaseId"); }
}
