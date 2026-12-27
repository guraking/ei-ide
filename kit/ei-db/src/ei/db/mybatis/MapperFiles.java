package ei.db.mybatis;

import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ProjectFileIndex;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 다른 패키지에서 매퍼 인터페이스(완전한 이름 = namespace)의 매퍼 XML 파일을 찾는다. 읽기 동작 안에서 부른다. */
public final class MapperFiles {
  private MapperFiles() {}

  public static List<VirtualFile> xmlFor(Project project, String namespace) {
    List<VirtualFile> out = new ArrayList<>();
    for (MapperIndex.Entry e : MapperIndex.find(project, namespace)) out.add(e.file());
    return originals(project, out);
  }

  /** 같은 이름의 XML 이 다른 곳에도 있으면 빌드 출력(bin · build · target 등)의 복사본을 뺀다. */
  public static List<VirtualFile> originals(Project project, Collection<VirtualFile> files) {
    Set<String> source = new HashSet<>();
    for (VirtualFile f : files) if (!copy(project, f)) source.add(f.getName());
    List<VirtualFile> out = new ArrayList<>();
    for (VirtualFile f : files) if (!"xml".equalsIgnoreCase(f.getExtension()) || !source.contains(f.getName()) || !copy(project, f)) out.add(f);
    return out;
  }

  private static boolean copy(Project project, VirtualFile f) {
    ProjectFileIndex index = ProjectFileIndex.getInstance(project);
    if (index.isInSourceContent(f)) return false;
    VirtualFile root = index.getContentRootForFile(f, false);
    String path = root == null ? null : VfsUtilCore.getRelativePath(f, root);
    return FlowRules.skippedFront(path == null ? f.getPath() : path);
  }

  /**
   * AI 답(매퍼 전체 또는 조각)이 들어갈 매퍼 파일. 답에 namespace 가 있으면 그 매퍼, 없으면 그 id 가 있는 매퍼(보고 있는 파일 open 이 먼저, 아니면 하나뿐일 때).
   * 어디에도 없는 id 면 보고 있는 매퍼.
   */
  public static @Nullable VirtualFile of(Project project, String answer, @Nullable VirtualFile open) {
    MapperDoc doc = MapperDoc.parse(MapperPart.whole(answer, null));
    Set<String> ids = new HashSet<>(doc.fragments.keySet());
    for (MapperDoc.Node s : doc.statements) ids.add(s.attr("id"));
    boolean named = doc.namespace != null && !doc.namespace.isBlank();
    String text = open == null || !open.isValid() || open.isDirectory() || !"xml".equalsIgnoreCase(open.getExtension()) ? "" : text(open);
    MapperDoc seen = MapperDoc.isMapperText(text) ? MapperDoc.parse(text) : null;
    if (seen != null && named && doc.namespace.equals(seen.namespace)) return open;
    if (seen != null && !named) {
      for (MapperDoc.Node s : seen.statements) if (ids.contains(s.attr("id"))) return open;
      for (String id : seen.fragments.keySet()) if (ids.contains(id)) return open;
    }
    List<VirtualFile> found = new ArrayList<>();
    for (MapperIndex.Entry e : named ? MapperIndex.find(project, doc.namespace) : MapperIndex.all(project)) {
      if (named || !Collections.disjoint(e.ids().keySet(), ids)) found.add(e.file());
    }
    if (found.size() == 1) return found.get(0);
    return seen == null || named ? null : open;
  }

  /** 저장 전 편집까지 든 글. 읽지 못하면 빈 글. 화면 스레드에서도 부른다. */
  public static String text(VirtualFile file) {
    return ReadAction.compute(() -> {
      Document d = FileDocumentManager.getInstance().getDocument(file);
      return d == null ? "" : d.getText();
    });
  }
}
