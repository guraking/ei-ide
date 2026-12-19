package ei.db.mybatis;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import ei.db.DbConfig;
import ei.db.DbSessions;
import ei.db.EiDbBundle;
import ei.db.Meta;
import ei.db.SchemaCache;
import ei.db.ai.AiPrompt;
import ei.db.ai.ide.AiAvailability;
import ei.db.ai.ide.AiChatWindow;
import org.jetbrains.annotations.NotNull;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 매퍼 XML 편집기 우클릭 Moa ▸ 「AI 로 매퍼 점검」: 매퍼의 SQL 이 쓰는 테이블(TABLE_LIMIT 개까지)의 칼럼을 매퍼에 고른 접속에서 읽어
 * 매퍼 XML 과 같이 「AI 대화」 창으로 보낸다. 접속이 없거나 칼럼을 못 읽으면 칼럼 없이 보낸다(조인 · 부등호 · 값 자리만 본다).
 */
public final class AiMapperCheckAction extends DumbAwareAction {
  static final int TABLE_LIMIT = 15;
  static final int XML_LIMIT = 40_000;

  @Override
  public @NotNull ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.BGT; }

  @Override
  public void update(@NotNull AnActionEvent e) {
    Editor editor = e.getData(CommonDataKeys.EDITOR);
    e.getPresentation().setEnabledAndVisible(e.getProject() != null && editor != null && AiAvailability.usable() && MapperDocs.isMapper(editor.getDocument().getImmutableCharSequence()));
  }

  @Override
  public void actionPerformed(@NotNull AnActionEvent e) {
    Project project = e.getProject();
    Editor editor = e.getData(CommonDataKeys.EDITOR);
    if (project == null || editor == null) return;
    CharSequence text = editor.getDocument().getImmutableCharSequence();
    VirtualFile vf = FileDocumentManager.getInstance().getFile(editor.getDocument());
    String name = vf == null ? "mapper.xml" : vf.getName();
    Map<String, MapperSqlScan.Table> tables = new LinkedHashMap<>();
    for (MapperSqlScan.Table t : MapperSqlScan.scan(text, MapperDoc.parse(text)).tables()) {
      String bare = MapperSqlScan.bare(t.name());
      if (tables.size() < TABLE_LIMIT && !MapperSqlScan.systemName(bare)) tables.putIfAbsent(bare.toUpperCase(Locale.ROOT), t);
    }
    DbConfig c = MapperSqlInspection.connection(project);
    new Task.Backgroundable(project, EiDbBundle.message("ai.mapper.reading"), true) {
      private String schema = "";

      @Override
      public void run(@NotNull ProgressIndicator indicator) {
        if (c == null || tables.isEmpty()) return;
        List<AiPrompt.Table> described = new ArrayList<>();
        DbSessions sessions = DbSessions.get(project);
        try {
          Connection conn = sessions.connection(c);
          for (MapperSqlScan.Table t : tables.values()) {
            indicator.checkCanceled();
            String sch = t.schema() == null ? Meta.schemaOf(c) : MapperSqlScan.bare(t.schema());
            List<Meta.Column> cols = SchemaCache.columns(conn, c, sch, Meta.storedName(c, MapperSqlScan.bare(t.name())));
            if (cols.isEmpty()) continue;
            List<AiPrompt.Column> cs = new ArrayList<>();
            for (Meta.Column col : cols) cs.add(new AiPrompt.Column(col.name(), col.type(), col.pk(), col.comment()));
            described.add(new AiPrompt.Table(MapperSqlScan.bare(t.name()), null, cs));
          }
        }
        catch (SQLException ex) {
          // 칼럼을 못 읽어도 조인 · 부등호 · 값 자리는 볼 수 있어 칼럼 없이 묻는다.
        }
        finally {
          sessions.endReadTransaction(c);
        }
        schema = AiPrompt.schema(described);
      }

      @Override
      public void onSuccess() {
        String note = c == null ? EiDbBundle.message("ai.mapper.no.connection") : schema.isEmpty() ? EiDbBundle.message("ai.mapper.no.columns") : "";
        String xml = text.length() > XML_LIMIT ? text.subSequence(0, XML_LIMIT) + "\n…(길어서 줄임)" : text.toString();
        String context = (schema.isEmpty() ? "" : schema + "\n") + "[매퍼 XML: " + name + "]\n" + xml + "\n";
        AiChatWindow.send(project, EiDbBundle.message("ai.shown.mapper", name) + (note.isEmpty() ? "" : " " + note), AiPrompt.MAPPER_QUESTION, context);
      }
    }.queue();
  }
}
