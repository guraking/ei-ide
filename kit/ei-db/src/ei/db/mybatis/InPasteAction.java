package ei.db.mybatis;

import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.ScrollType;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import ei.db.DbConfig;
import ei.db.DbKind;
import ei.db.DbSettings;
import ei.db.EiDbBundle;
import ei.db.Notify;
import ei.db.bench.InPaste;
import ei.db.bench.SqlTools;
import ei.db.console.ConsoleOpener;
import org.jetbrains.annotations.NotNull;

import java.awt.datatransfer.DataFlavor;

/** SQL 콘솔 · 매퍼 XML 에서 엑셀에서 복사한 값을 커서 앞 칼럼의 IN 조건으로 넣는다. */
public final class InPasteAction extends DumbAwareAction {
  @Override
  public @NotNull ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.BGT; }

  @Override
  public void update(@NotNull AnActionEvent e) {
    Editor editor = e.getData(CommonDataKeys.EDITOR);
    e.getPresentation().setEnabledAndVisible(e.getProject() != null && editor != null
        && (ConsoleOpener.isConsole(e.getData(CommonDataKeys.VIRTUAL_FILE)) || MapperDocs.isMapper(editor.getDocument().getCharsSequence())));
  }

  @Override
  public void actionPerformed(@NotNull AnActionEvent e) {
    Project project = e.getProject();
    Editor editor = e.getData(CommonDataKeys.EDITOR);
    if (project == null || editor == null) return;
    String pasted = CopyPasteManager.getInstance().getContents(DataFlavor.stringFlavor);
    VirtualFile file = e.getData(CommonDataKeys.VIRTUAL_FILE);
    boolean console = ConsoleOpener.isConsole(file);
    // 매퍼만 봐서는 DB 를 모른다. 마지막으로 MyBatis 실행에 쓴 접속이 MySQL 이면 MySQL 꼴, 아니면 Oracle 한도로 나눈다.
    DbConfig c = console ? ConsoleOpener.connection(project, file)
        : DbSettings.getInstance().find(PropertiesComponent.getInstance(project).getValue(MyBatisRunDialog.CONNECTION_KEY, ""));
    DbKind kind = c != null && (console || c.kind == DbKind.MYSQL) ? c.kind : DbKind.ORACLE;
    Document document = editor.getDocument();
    int caret = editor.getSelectionModel().hasSelection() ? editor.getSelectionModel().getSelectionEnd() : editor.getCaretModel().getOffset();
    InPaste.Edit in;
    try {
      in = InPaste.edit(document.getText(), caret, pasted == null ? "" : pasted, kind, !console);
    } catch (IllegalArgumentException ex) {
      Notify.warning(project, ex.getMessage());
      return;
    }
    if (!FileDocumentManager.getInstance().requestWriting(document, project)) {
      Notify.error(project, EiDbBundle.message("inpaste.read.only"));
      return;
    }
    WriteCommandAction.runWriteCommandAction(project, EiDbBundle.message("inpaste.command"), null, () -> {
      // 커서도 같은 명령 안에서 옮겨야 Ctrl+Z 한 번에 되돌아간다.
      document.replaceString(in.start(), in.end(), in.text());
      editor.getSelectionModel().removeSelection();
      editor.getCaretModel().moveToOffset(in.start() + in.text().length());
    });
    editor.getScrollingModel().scrollToCaret(ScrollType.MAKE_VISIBLE);

    String text = message(in);
    if (in.named() && in.blanks() == 0) Notify.info(project, text);
    else Notify.warning(project, text);
  }

  /** 넣은 값 개수와 손으로 볼 것을 알리는 글. */
  public static String message(InPaste.Edit in) {
    StringBuilder text = new StringBuilder(EiDbBundle.message("inpaste.done", in.count()));
    if (in.duplicates() > 0) text.append(' ').append(EiDbBundle.message("inpaste.duplicates", in.duplicates()));
    if (in.split()) text.append(' ').append(EiDbBundle.message("inpaste.split", SqlTools.ORACLE_IN_LIMIT));
    if (!in.named()) text.append(' ').append(EiDbBundle.message("inpaste.unnamed"));
    if (in.blanks() > 0) text.append(' ').append(EiDbBundle.message("inpaste.blanks", in.blanks()));
    return text.toString();
  }
}
