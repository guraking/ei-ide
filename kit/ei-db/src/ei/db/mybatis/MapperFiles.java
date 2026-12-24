package ei.db.mybatis;

import com.intellij.openapi.editor.Document;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** 다른 패키지에서 매퍼 인터페이스(완전한 이름 = namespace)의 매퍼 XML 파일을 찾는다. 읽기 동작 안에서 부른다. */
public final class MapperFiles {
  private MapperFiles() {}

  public static List<VirtualFile> xmlFor(Project project, String namespace) {
    List<VirtualFile> out = new ArrayList<>();
    for (MapperIndex.Entry e : MapperIndex.find(project, namespace)) out.add(e.file());
    return out;
  }

  /**
   * AI 답(매퍼 전체 또는 조각)의 &lt;select&gt; 가 지금 들어 있는 매퍼의 글(저장 전 편집 포함).
   * 답에 namespace 가 있으면 그 매퍼, 없으면 보고 있는 글(open), 그것도 아니면 그 id 를 가진 매퍼가 하나뿐일 때 그 매퍼.
   */
  public static Optional<String> current(Project project, String answer, @Nullable CharSequence open) {
    MapperDoc doc = MapperDoc.parse(MapperPart.whole(answer, null));
    Set<String> ids = new HashSet<>();
    for (MapperDoc.Node s : MapperPart.selects(doc)) ids.add(s.attr("id"));
    boolean named = doc.namespace != null && !doc.namespace.isBlank();
    MapperDoc seen = open != null && MapperDoc.isMapperText(open) ? MapperDoc.parse(open) : null;
    if (seen != null && (!named || doc.namespace.equals(seen.namespace))) {
      for (MapperDoc.Node s : seen.statements) if (ids.contains(s.attr("id"))) return Optional.of(open.toString());
    }
    List<VirtualFile> found = new ArrayList<>();
    for (MapperIndex.Entry e : named ? MapperIndex.find(project, doc.namespace) : MapperIndex.all(project)) {
      if (!Collections.disjoint(e.ids().keySet(), ids)) found.add(e.file());
    }
    if (found.size() == 1) {
      Document text = FileDocumentManager.getInstance().getDocument(found.get(0));
      if (text != null) return Optional.of(text.getText());
    }
    // 새로 만든 쿼리: 견줄 것은 없지만 보고 있는 매퍼의 조각은 빌려 쓴다.
    return seen == null || named && !doc.namespace.equals(seen.namespace) ? Optional.empty() : Optional.of(open.toString());
  }
}
