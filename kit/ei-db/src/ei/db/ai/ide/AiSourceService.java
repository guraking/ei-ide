package ei.db.ai.ide;

import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ProjectRootManager;
import com.intellij.openapi.vfs.VirtualFile;
import ei.db.ai.AiSource;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 프로젝트마다 소스 색인 하나(AiSource). 루트는 프로젝트의 콘텐츠 루트(폴더 프로젝트면 연 폴더와 붙은 저장소들),
 * 다른 루트 안에 든 루트는 뺀다. 루트가 바뀌면(저장소를 붙이거나 뗌) 다음에 쓸 때 새로 만든다. 색인은 메모리에만 둔다.
 */
@Service(Service.Level.PROJECT)
public final class AiSourceService {
  private final Project project;
  private AiSource source;

  public AiSourceService(Project project) {
    this.project = project;
  }

  public static AiSourceService get(Project project) {
    return project.getService(AiSourceService.class);
  }

  /** 프로젝트를 연 폴더. 없으면 null. */
  static Path baseDir(Project project) {
    String base = project.getBasePath();
    return base == null ? null : Path.of(base);
  }

  public synchronized AiSource source() {
    List<Path> roots = roots();
    if (source == null || !source.roots().equals(roots)) source = new AiSource(roots);
    return source;
  }

  private List<Path> roots() {
    List<Path> all = new ArrayList<>();
    ReadAction.run(() -> {
      if (project.isDisposed()) return;
      for (VirtualFile r : ProjectRootManager.getInstance(project).getContentRoots()) {
        if (r.isInLocalFileSystem()) all.add(r.toNioPath());
      }
    });
    Path base = baseDir(project);
    if (all.isEmpty() && base != null) all.add(base);
    all.sort(Comparator.comparingInt(Path::getNameCount));
    List<Path> out = new ArrayList<>();
    for (Path p : all) {
      boolean inside = false;
      for (Path o : out) if (p.startsWith(o)) inside = true;
      if (!inside) out.add(p);
    }
    out.sort(Comparator.naturalOrder());
    return out;
  }
}
