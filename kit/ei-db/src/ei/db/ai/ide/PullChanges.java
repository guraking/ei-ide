package ei.db.ai.ide;

import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vcs.VcsException;
import com.intellij.openapi.vfs.VirtualFile;
import ei.db.EiDbBundle;
import ei.db.front.PullLog;
import ei.db.mybatis.SourceFinder;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** 저장소마다 지난번 Pull 로 들어온 변경. Git 플러그인이 없으면 서비스가 없다. 작업 스레드에서 부른다. */
public interface PullChanges {
  /** 저장소 하나: files 는 받은 커밋들이 바꾼 파일(root 기준). */
  record Pulled(VirtualFile root, PullLog.Range range, List<String> files) {}

  List<Pulled> last() throws VcsException;

  /** file 하나의 변경. charset 은 그 파일의 인코딩. */
  String diff(Pulled p, String file, Charset charset) throws VcsException;

  /** AI 에게 보낼 글과, 화면에 적을 보낸 것들. */
  record Shared(String text, List<String> sent) {}

  int LIMIT = 16_000;
  int ONE = 5_000;
  int DIFFS = 12;
  int NAMES = 40;
  /** 이보다 짧은 파일 이름은 우연히 나온 낱말일 수 있다. */
  int SHORT = 4;

  /**
   * 질문 · 보고 있는 파일(text)에 이름이 나온 파일의 변경을 적는다. all 이면 받은 변경을 묻는 질문이라 나머지도 자리만큼 적고 파일 이름도 모두 적는다.
   */
  static Shared share(Project project, String question, String text, @Nullable VirtualFile current, boolean all) throws VcsException {
    PullChanges git = project.getService(PullChanges.class);
    List<Pulled> pulled = git == null ? List.of() : git.last();
    List<String> sent = new ArrayList<>();
    if (pulled.isEmpty()) return new Shared(all ? "\n[지난번 Pull 로 들어온 변경] 열린 Git 저장소에서 찾지 못했다. 무엇이 바뀌었는지 지어내지 않는다.\n" : "", sent);
    String words = question + "\n" + text;
    Map<Pulled, List<String>> related = new LinkedHashMap<>();
    Map<Pulled, List<String>> others = new LinkedHashMap<>();
    for (Pulled p : pulled) {
      for (String f : p.files()) {
        String name = f.substring(f.lastIndexOf('/') + 1).replaceFirst("\\.\\w+$", "");
        boolean own = current != null && current.getPath().equals(p.root().getPath() + "/" + f);
        boolean near = own || name.length() >= SHORT && Pattern.compile("(?<![\\w$])" + Pattern.quote(name) + "(?![\\w$])").matcher(words).find();
        (near ? related : others).computeIfAbsent(p, k -> new ArrayList<>()).add(f);
      }
    }
    if (related.isEmpty() && !all) return new Shared("", sent);
    Map<Pulled, StringBuilder> out = new LinkedHashMap<>();
    int[] left = {LIMIT, DIFFS};
    diffs(project, git, related, out, sent, left);
    if (all) diffs(project, git, others, out, sent, left);
    StringBuilder b = new StringBuilder("\n[지난번 Pull 로 들어온 변경] 다른 사람이 고쳐 이미 받은 것이다(- 는 전, + 는 지금). 참고만 한다.\n");
    for (Pulled p : pulled) {
      StringBuilder d = out.get(p);
      if (d == null && !all) continue;
      b.append("■ ").append(p.root().getName()).append(p.range().when().isEmpty() ? "" : " · " + p.range().when()).append(" 에 받음\n");
      if (all) b.append("바뀐 파일 ").append(p.files().size()).append("개: ").append(String.join(", ", p.files().subList(0, Math.min(NAMES, p.files().size())))).append(p.files().size() > NAMES ? " …" : "").append('\n');
      if (d != null) b.append(d);
    }
    return new Shared(b.toString(), sent);
  }

  private static void diffs(Project project, PullChanges git, Map<Pulled, List<String>> files, Map<Pulled, StringBuilder> out, List<String> sent, int[] left) throws VcsException {
    for (Map.Entry<Pulled, List<String>> e : files.entrySet()) {
      for (String f : e.getValue()) {
        if (left[0] <= 0 || left[1] <= 0) return;
        VirtualFile vf = ReadAction.compute(() -> e.getKey().root().findFileByRelativePath(f));
        if (vf != null && !SourceFinder.source(vf)) continue;
        left[1]--;
        String d = body(git.diff(e.getKey(), f, vf == null ? StandardCharsets.UTF_8 : vf.getCharset()));
        if (d.isBlank()) continue;
        int limit = Math.min(ONE, left[0]);
        String cut = d.length() <= limit ? d : d.substring(0, limit) + "\n… (뒤는 줄임)\n";
        left[0] -= cut.length();
        out.computeIfAbsent(e.getKey(), k -> new StringBuilder()).append("── ").append(f).append(vf == null ? " (지워짐)" : "").append(" ──\n").append(cut).append(cut.endsWith("\n") ? "" : "\n");
        sent.add(EiDbBundle.message("ai.sent.pulled", e.getKey().root().getName(), f.substring(f.lastIndexOf('/') + 1)));
      }
    }
  }

  /** diff · index · --- · +++ 머리 줄을 뺀 것. */
  private static String body(String diff) {
    int at = diff.startsWith("@@") ? 0 : diff.indexOf("\n@@") + 1;
    return at == 0 && !diff.startsWith("@@") ? "" : diff.substring(at);
  }
}
