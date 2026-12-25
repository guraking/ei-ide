package ei.db.git;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.vcs.VcsException;
import com.intellij.openapi.vfs.VirtualFile;
import ei.db.ai.ide.PullChanges;
import ei.db.front.PullLog;
import git4idea.commands.Git;
import git4idea.commands.GitCommand;
import git4idea.commands.GitLineHandler;
import git4idea.repo.GitRemote;
import git4idea.repo.GitRepository;
import git4idea.repo.GitRepositoryManager;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** 저장소마다 지난번 Pull 로 들어온 변경을 Git 으로 읽는다. Git 플러그인이 켜졌을 때만 있다. 읽기만 한다. */
final class GitPulls implements PullChanges {
  /** 뒤로 훑는 reflog 줄 수. */
  private static final String SCAN = "300";
  private final Project project;
  /** 저장소마다 읽어 둔 것. HEAD 가 그대로면 다시 읽지 않는다. pulled 는 받은 것이 없으면 null. */
  private final Map<VirtualFile, Read> read = new ConcurrentHashMap<>();

  private record Read(String head, @Nullable Pulled pulled) {}

  GitPulls(Project project) { this.project = project; }

  @Override
  public List<Pulled> last() throws VcsException {
    List<Pulled> out = new ArrayList<>();
    VcsException failed = null;
    for (GitRepository r : GitRepositoryManager.getInstance(project).getRepositories()) {
      if (r.isFresh()) continue;
      String head = String.valueOf(r.getCurrentRevision());
      Read known = read.get(r.getRoot());
      if (known != null && known.head().equals(head)) {
        if (known.pulled() != null) out.add(known.pulled());
        continue;
      }
      Set<String> remotes = new HashSet<>();
      for (GitRemote m : r.getRemotes()) remotes.add(m.getName());
      try {
        PullLog.Range range = PullLog.last(git(r.getRoot(), StandardCharsets.UTF_8, GitCommand.LOG, "-g", "-n", SCAN, "--date=format:%Y-%m-%d %H:%M", PullLog.FORMAT, "HEAD"), remotes);
        if (range == null) {
          read.put(r.getRoot(), new Read(head, null));
          continue;
        }
        List<String> files = new ArrayList<>();
        for (String f : git(r.getRoot(), StandardCharsets.UTF_8, GitCommand.DIFF, "--name-only", "--no-renames", range.from() + "..." + range.to()).split("\n")) if (!f.isBlank()) files.add(f.strip());
        Pulled p = files.isEmpty() ? null : new Pulled(r.getRoot(), range, files);
        read.put(r.getRoot(), new Read(head, p));
        if (p != null) out.add(p);
      }
      // 저장소 하나를 못 읽어도 나머지는 읽는다.
      catch (VcsException e) {
        failed = e;
      }
    }
    if (out.isEmpty() && failed != null) throw failed;
    return out;
  }

  @Override
  public String diff(Pulled p, String file, Charset charset) throws VcsException {
    return git(p.root(), charset, GitCommand.DIFF, "--no-color", "--no-ext-diff", "--no-renames", "--unified=2", p.range().from() + "..." + p.range().to(), "--", file);
  }

  private String git(VirtualFile root, Charset charset, GitCommand command, String... args) throws VcsException {
    GitLineHandler h = new GitLineHandler(project, root, command);
    h.setSilent(true);
    h.setStdoutSuppressed(true);
    h.setCharset(charset);
    h.addParameters(args);
    return Git.getInstance().runCommand(h).getOutputOrThrow();
  }
}
