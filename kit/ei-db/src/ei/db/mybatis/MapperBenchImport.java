package ei.db.mybatis;

import com.intellij.openapi.project.IndexNotReadyException;
import com.intellij.openapi.project.Project;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 매퍼 XML 의 커서 문장을 MyBatis 작업대로 가져온다: 문장이 같은 파일에서 include 하는 &lt;sql&gt; 조각(조각 안 include 까지)을 앞에 붙인 XML,
 * 다른 매퍼 조각을 찾을 문서들, String 으로 받을 파라미터. 읽기 접근 안에서, 화면 스레드 밖에서 부른다.
 */
public final class MapperBenchImport {
  private MapperBenchImport() {}

  private static final int MAX_DEPTH = 16;

  public record Imported(String xml, String label, Map<String, MapperDoc> mappers, Set<String> textParams) {}

  /** offset 에 문장이 없으면 null. */
  public static Imported read(Project project, CharSequence text, int offset) {
    String s = text.toString();
    MapperDoc doc = MapperDoc.parse(s);
    MapperDoc.Node st = doc.statementAt(offset);
    if (st == null) return null;
    List<MapperDoc.Node> fragments = new ArrayList<>();
    collect(doc, st, fragments, 0);
    StringBuilder xml = new StringBuilder();
    for (MapperDoc.Node f : fragments) xml.append(raw(s, f)).append("\n\n");
    xml.append(raw(s, st)).append('\n');
    DtoFields.ForRun types;
    try {
      types = DtoFields.forRun(project, doc, st);
    } catch (IndexNotReadyException e) {
      // 인덱싱 중이면 다른 매퍼 조각 · String 파라미터 없이 가져온다(작업대가 찾지 못한 include 를 알린다).
      types = new DtoFields.ForRun(null, List.of(), Set.of(), Map.of());
    }
    // 작업대는 자기 네임스페이스로 감싸 읽으므로 「이 매퍼 네임스페이스.조각」 꼴 refid 도 찾게 원래 문서를 넣어 둔다.
    Map<String, MapperDoc> mappers = new HashMap<>(types.mappers());
    if (doc.namespace != null) mappers.putIfAbsent(doc.namespace, doc);
    return new Imported(unindent(xml.toString()), doc.shortNamespace() + "." + st.attr("id"), mappers, types.textParams());
  }

  /** 노드 글. 여는 태그 앞이 그 줄의 들여쓰기뿐이면 들여쓰기도 함께(unindent 가 줄마다 같은 양을 덜게). */
  private static String raw(String s, MapperDoc.Node n) {
    int lineStart = s.lastIndexOf('\n', n.start - 1) + 1;
    int from = s.substring(lineStart, n.start).isBlank() ? lineStart : n.start;
    return s.substring(from, n.end);
  }

  /** 같은 파일 조각을 처음 쓰인 차례로(겹치지 않게). */
  private static void collect(MapperDoc doc, MapperDoc.Node n, List<MapperDoc.Node> out, int depth) {
    if (depth > MAX_DEPTH) return;
    for (MapperDoc.Node c : n.children) {
      if (c.name == null) continue;
      if ("include".equals(c.name)) {
        MapperDoc.Node f = doc.fragment(c.attr("refid"));
        if (f != null && !out.contains(f)) {
          collect(doc, f, out, depth + 1);
          if (!out.contains(f)) out.add(f);
        }
      } else {
        collect(doc, c, out, depth + 1);
      }
    }
  }

  /** 가져온 문장 첫 줄의 들여쓰기만큼 모든 줄에서 덜어 낸다(매퍼 안 들여쓰기 두 칸 · 네 칸이 작업대에서는 필요 없다). */
  static String unindent(String xml) {
    int indent = Integer.MAX_VALUE;
    for (String line : xml.split("\n")) {
      if (line.isBlank() || !line.stripLeading().startsWith("<")) continue;
      indent = Math.min(indent, line.length() - line.stripLeading().length());
    }
    if (indent == Integer.MAX_VALUE || indent == 0) return xml;
    StringBuilder b = new StringBuilder();
    for (String line : xml.split("\n", -1)) {
      int cut = 0;
      while (cut < indent && cut < line.length() && (line.charAt(cut) == ' ' || line.charAt(cut) == '\t')) cut++;
      if (b.length() > 0) b.append('\n');
      b.append(line.substring(cut));
    }
    return b.toString();
  }
}
