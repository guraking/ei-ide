package ei.db.ai.ide;

import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.editor.ex.EditorEx;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.wm.WindowManager;
import ei.db.EiDbBundle;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.*;
import java.awt.*;

/** 「AI 대화」 답의 코드 하나를 큰 창으로 본다. 띄워 둔 채 에디터 · 대화를 계속 쓸 수 있고, 새 대화로 지워도 남는다. */
final class AiCodeDialog extends DialogWrapper {
  private static final String DIMENSION_KEY = "ei.db.ai.code";
  /** 처음 뜰 때 IDE 창에 대한 크기 비율. 그 뒤에는 바꾼 크기를 기억한다. */
  private static final double SHARE = 0.7;

  private final Project project;
  private final String lang;
  private final AiTranscript.@Nullable Shown shown;
  private final AiTranscript.Putter putter;
  private final EditorEx editor;

  AiCodeDialog(Project project, String lang, String code, AiTranscript.@Nullable Shown shown, AiTranscript.Putter putter) {
    super(project, false, IdeModalityType.MODELESS);
    this.project = project;
    this.lang = lang;
    this.shown = shown;
    this.putter = putter;
    editor = AiTranscript.viewer(project, lang, code);
    setTitle(EiDbBundle.message("ai.code.title"));
    setCancelButtonText(EiDbBundle.message("ai.code.close"));
    init();
  }

  @Override
  protected JComponent createCenterPanel() {
    return AiTranscript.codePanel(lang, AiTranscript.codeLinks(lang, editor.getDocument()::getText, shown, putter), editor.getComponent());
  }

  @Override
  public @Nullable Dimension getInitialSize() {
    Window frame = WindowManager.getInstance().getFrame(project);
    return frame == null ? null : new Dimension((int)(frame.getWidth() * SHARE), (int)(frame.getHeight() * SHARE));
  }

  @Override protected Action @NotNull [] createActions() { return new Action[]{getCancelAction()}; }
  @Override protected @Nullable String getDimensionServiceKey() { return DIMENSION_KEY; }
  @Override public JComponent getPreferredFocusedComponent() { return editor.getContentComponent(); }

  @Override
  protected void dispose() {
    if (!editor.isDisposed()) EditorFactory.getInstance().releaseEditor(editor);
    super.dispose();
  }
}
