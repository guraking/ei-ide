package ei.db.ai.ide;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vcs.FilePath;
import com.intellij.openapi.vcs.VcsDataKeys;
import com.intellij.openapi.vcs.VcsException;
import com.intellij.openapi.vcs.changes.BinaryContentRevision;
import com.intellij.openapi.vcs.changes.Change;
import com.intellij.openapi.vcs.changes.ChangesUtil;
import com.intellij.openapi.vcs.changes.ContentRevision;
import com.intellij.util.diff.Diff;
import com.intellij.util.diff.FilesTooBigForDiffException;
import com.intellij.vcs.commit.CommitMessageUi;
import com.intellij.vcs.commit.CommitWorkflowUi;
import ei.db.EiDbBundle;
import ei.db.ai.AiPrompt;
import ei.db.ai.AiSource;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;

/**
 * 커밋 창 문구 칸 위의 「AI 로 문구 쓰기」: 체크한 변경(새 파일 포함)의 바뀐 줄을 이 PC 의 AI 에게 보내 한국어 커밋 문구를 받는다.
 * 문구 칸에 쓴 글은 지우지 않고 그 아래에 덧붙인다. 바뀐 줄은 파일마다 FILE_LIMIT, 모두 TOTAL_LIMIT 글자까지 보낸다.
 */
public final class AiCommitAction extends DumbAwareAction {
  static final int FILE_LIMIT = 4_000;
  static final int TOTAL_LIMIT = 40_000;
  /** 바뀐 줄 앞뒤로 같이 보내는 줄 수. */
  static final int CONTEXT = 2;

  @Override
  public @NotNull ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.EDT; }

  @Override
  public void update(@NotNull AnActionEvent e) {
    CommitWorkflowUi ui = e.getData(VcsDataKeys.COMMIT_WORKFLOW_UI);
    e.getPresentation().setVisible(e.getProject() != null && ui != null && AiAvailability.usable());
    e.getPresentation().setEnabled(ui != null && (!ui.getIncludedChanges().isEmpty() || !ui.getIncludedUnversionedFiles().isEmpty()));
  }

  @Override
  public void actionPerformed(@NotNull AnActionEvent e) {
    Project project = e.getProject();
    CommitWorkflowUi ui = e.getData(VcsDataKeys.COMMIT_WORKFLOW_UI);
    if (project == null || ui == null) return;
    List<Change> changes = List.copyOf(ui.getIncludedChanges());
    List<FilePath> unversioned = List.copyOf(ui.getIncludedUnversionedFiles());
    if (changes.isEmpty() && unversioned.isEmpty()) return;
    CommitMessageUi message = ui.getCommitMessageUi();
    new Task.Backgroundable(project, EiDbBundle.message("ai.commit.reading"), true) {
      private String diff = "";

      @Override
      public void run(@NotNull ProgressIndicator indicator) {
        StringBuilder b = new StringBuilder();
        int skipped = 0;
        for (Change change : changes) {
          indicator.checkCanceled();
          FilePath path = ChangesUtil.getFilePath(change);
          String one = fileDiff(path.getPath(), change.getType().name(), content(change.getBeforeRevision()), content(change.getAfterRevision()));
          if (b.length() + one.length() > TOTAL_LIMIT) skipped++;
          else b.append(one);
        }
        for (FilePath path : unversioned) {
          indicator.checkCanceled();
          String after;
          try {
            java.nio.file.Path file = path.getIOFile().toPath();
            after = Files.size(file) > AiSource.MAX_FILE_BYTES ? null : AiSource.read(file);
          }
          catch (IOException | RuntimeException ex) {
            after = null;
          }
          String one = fileDiff(path.getPath(), "NEW", null, after);
          if (b.length() + one.length() > TOTAL_LIMIT) skipped++;
          else b.append(one);
        }
        if (skipped > 0) b.append("(길어서 파일 ").append(skipped).append("개는 뺐습니다)\n");
        diff = b.toString();
      }

      @Override
      public void onSuccess() {
        if (diff.isEmpty()) return;
        AiIde.askSmall(project, EiDbBundle.message("ai.commit.progress"), AiPrompt.system(null), "[바뀐 내용]\n" + diff + "\n" + AiPrompt.COMMIT_QUESTION,
                  answer -> {
                    String text = strip(answer);
                    String old = message.getText();
                    if (text.isEmpty() || old.contains(text)) return;
                    message.setText(old.isBlank() ? text : old.stripTrailing() + "\n\n" + text);
                    message.focus();
                  });
      }
    }.queue();
  }

  /** 글로 읽을 수 없는 리비전(바이너리 · 읽기 실패)은 null. */
  private static String content(ContentRevision r) {
    if (r == null || r instanceof BinaryContentRevision) return null;
    try {
      return r.getContent();
    }
    catch (VcsException ex) {
      return null;
    }
  }

  /** 파일 하나의 바뀐 줄: 「- 옛 줄 / + 새 줄」, 앞뒤 CONTEXT 줄. 새 파일 · 지운 파일은 앞부분만. 글이 없으면 파일 이름과 종류만. */
  static String fileDiff(String path, String kind, String before, String after) {
    StringBuilder b = new StringBuilder("== ").append(path).append(" (").append(kind).append(")\n");
    if (before == null && after == null) return b.toString();
    String[] old = before == null ? new String[0] : Diff.splitLines(before);
    String[] now = after == null ? new String[0] : Diff.splitLines(after);
    StringBuilder body = new StringBuilder();
    try {
      Diff.Change c = Diff.buildChanges(old, now);
      while (c != null && body.length() < FILE_LIMIT) {
        for (int k = Math.max(0, c.line1 - CONTEXT); k < c.line1; k++) body.append("  ").append(now[k]).append('\n');
        for (int k = c.line0; k < c.line0 + c.deleted; k++) body.append("- ").append(old[k]).append('\n');
        for (int k = c.line1; k < c.line1 + c.inserted; k++) body.append("+ ").append(now[k]).append('\n');
        for (int k = c.line1 + c.inserted; k < Math.min(now.length, c.line1 + c.inserted + CONTEXT); k++) body.append("  ").append(now[k]).append('\n');
        body.append("…\n");
        c = c.link;
      }
    }
    catch (FilesTooBigForDiffException ex) {
      body.append("(너무 커서 바뀐 줄을 못 셉니다)\n");
    }
    String text = body.toString();
    return b.append(text.length() > FILE_LIMIT ? text.substring(0, FILE_LIMIT) + "\n…(길어서 줄임)\n" : text).toString();
  }

  /** 답 앞뒤의 코드 블록 표시 · 따옴표를 걷어 낸다(시켜도 가끔 붙인다). */
  static String strip(String answer) {
    String t = answer.strip();
    if (t.startsWith("```")) {
      int nl = t.indexOf('\n');
      t = nl < 0 ? "" : t.substring(nl + 1);
      if (t.endsWith("```")) t = t.substring(0, t.length() - 3);
    }
    t = t.strip();
    if (t.length() > 1 && t.startsWith("\"") && t.endsWith("\"")) t = t.substring(1, t.length() - 1).strip();
    return t;
  }
}
