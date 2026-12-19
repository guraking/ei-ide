package ei.db.ai.ide;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.DataKey;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vfs.VirtualFile;
import ei.db.EiDbBundle;
import ei.db.ai.AiPrompt;
import org.jetbrains.annotations.NotNull;

import java.util.concurrent.atomic.AtomicReference;

/**
 * 편집기 · 콘솔 우클릭 Moa ▸ 의 AI 항목: 고른 코드 물어보기, 고른 글(오류 · 코드) 설명, 충돌 설명.
 * 답은 「AI 대화」 창에서 받는다. OneShot 은 다른 플러그인이 답을 바로 받는 길이다.
 */
public final class AiActions {
  private AiActions() {}

  /** 설명할 고른 글 길이(글자). 길면 엔진 글 칸을 다 먹는다. */
  static final int TEXT_LIMIT = 30_000;
  static final int CONFLICT_LIMIT = 40_000;
  private static final String CONFLICT_START = "<<<<<<<";

  private abstract static class EditorAction extends DumbAwareAction {
    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.BGT; }

    static String fileName(Editor editor) {
      VirtualFile vf = FileDocumentManager.getInstance().getFile(editor.getDocument());
      return vf == null ? EiDbBundle.message("ai.text.name") : vf.getName();
    }
  }

  /** 「AI 에게 물어보기」: 대화 창 입력 칸으로 간다. 고른 글(없으면 파일)이 질문과 같이 간다. */
  public static final class Ask extends EditorAction {
    @Override
    public void update(@NotNull AnActionEvent e) {
      e.getPresentation().setEnabledAndVisible(e.getProject() != null && e.getData(CommonDataKeys.EDITOR) != null && AiAvailability.usable());
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent e) {
      Project project = e.getProject();
      if (project != null) AiChatWindow.focusInput(project);
    }
  }

  /** 「AI 로 설명」: 고른 글이 오류(스택 · ORA-)면 원인과 고칠 곳, 아니면 하는 일을 묻는다. 서버 창 「오류」 탭도 이 항목을 부른다. */
  public static final class Explain extends EditorAction {
    @Override
    public void update(@NotNull AnActionEvent e) {
      Editor editor = e.getData(CommonDataKeys.EDITOR);
      e.getPresentation().setVisible(e.getProject() != null && editor != null && AiAvailability.usable());
      e.getPresentation().setEnabled(editor != null && editor.getSelectionModel().hasSelection());
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent e) {
      Project project = e.getProject();
      Editor editor = e.getData(CommonDataKeys.EDITOR);
      if (project == null || editor == null) return;
      String text = editor.getSelectionModel().getSelectedText();
      if (text == null || text.isBlank()) return;
      boolean error = AiPrompt.looksLikeError(text);
      int lines = text.strip().split("\r?\n").length;
      String name = fileName(editor);
      String shown = EiDbBundle.message(error ? "ai.shown.error" : "ai.shown.explain", name, lines);
      String context = "[고른 텍스트: " + name + "]\n" + cut(text, TEXT_LIMIT) + "\n";
      AiChatWindow.send(project, shown, error ? AiPrompt.ERROR_QUESTION : AiPrompt.EXPLAIN_QUESTION, context);
    }
  }

  /** 「AI 로 충돌 설명」: 충돌 표시(<<<<<<<)가 있는 파일에서만 보인다. 충돌 묶음과 앞뒤 줄을 보낸다. */
  public static final class Conflict extends EditorAction {
    @Override
    public void update(@NotNull AnActionEvent e) {
      Editor editor = e.getData(CommonDataKeys.EDITOR);
      e.getPresentation().setEnabledAndVisible(e.getProject() != null && editor != null && AiAvailability.usable()
                                               && hasConflict(editor.getDocument().getCharsSequence()));
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent e) {
      Project project = e.getProject();
      Editor editor = e.getData(CommonDataKeys.EDITOR);
      if (project == null || editor == null) return;
      String name = fileName(editor);
      String hunks = AiPrompt.conflicts(editor.getDocument().getText(), AiPrompt.CONFLICT_CONTEXT, CONFLICT_LIMIT);
      if (hunks.isEmpty()) return;
      AiChatWindow.send(project, EiDbBundle.message("ai.shown.conflict", name), AiPrompt.CONFLICT_QUESTION,
                        "[충돌 파일: " + name + "]\n" + hunks);
    }
  }

  /**
   * 서버 창 플러그인(정규식 · JS 작업대)이 이 플러그인 클래스를 모른 채 AI 에 한 번 묻는 길. 메뉴에는 없다.
   * 부르는 쪽은 아래 이름의 데이터 키로 진행 창 제목 · 지시문 · 보낼 글 · 답 받을 칸을 넘기고, 화면 스레드에서 이 동작을 부른다.
   * 답(취소 · 실패면 null)은 진행 창이 닫힌 뒤 답 칸에 들어 있다.
   */
  public static final class OneShot extends DumbAwareAction {
    public static final DataKey<String> TITLE = DataKey.create("moa.ai.title");
    public static final DataKey<String> SYSTEM = DataKey.create("moa.ai.system");
    public static final DataKey<String> USER = DataKey.create("moa.ai.user");
    public static final DataKey<AtomicReference<String>> ANSWER = DataKey.create("moa.ai.answer");

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.EDT; }

    @Override
    public void update(@NotNull AnActionEvent e) {
      e.getPresentation().setEnabledAndVisible(e.getProject() != null && e.getData(USER) != null && e.getData(ANSWER) != null);
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent e) {
      Project project = e.getProject();
      String user = e.getData(USER);
      AtomicReference<String> answer = e.getData(ANSWER);
      if (project == null || user == null || answer == null) return;
      String title = e.getData(TITLE);
      String system = e.getData(SYSTEM);
      answer.set(AiIde.askModal(project, title == null ? EiDbBundle.message("ai.waiting") : title, system == null ? "" : system, user));
    }
  }

  /** 줄 맨 앞의 <<<<<<< (큰 파일도 글을 복사하지 않고 본다). */
  private static boolean hasConflict(CharSequence text) {
    return StringUtil.startsWith(text, CONFLICT_START) || StringUtil.contains(text, "\n" + CONFLICT_START);
  }

  static String cut(String text, int limit) {
    return text.length() <= limit ? text : text.substring(0, limit) + "\n…(길어서 " + (text.length() - limit) + "자 줄임)";
  }
}
