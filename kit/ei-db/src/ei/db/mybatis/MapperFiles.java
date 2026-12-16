package ei.db.mybatis;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;

import java.util.ArrayList;
import java.util.List;

/** 다른 패키지에서 매퍼 인터페이스(완전한 이름 = namespace)의 매퍼 XML 파일을 찾는다. 읽기 동작 안에서 부른다. */
public final class MapperFiles {
  private MapperFiles() {}

  public static List<VirtualFile> xmlFor(Project project, String namespace) {
    List<VirtualFile> out = new ArrayList<>();
    for (MapperIndex.Entry e : MapperIndex.find(project, namespace)) out.add(e.file());
    return out;
  }
}
