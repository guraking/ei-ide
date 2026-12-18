package ei.db.gen;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import ei.db.DbConfig;
import ei.db.DbSessions;
import ei.db.EiDbBundle;
import ei.db.Meta;
import ei.db.Notify;
import ei.db.QueryResult;
import org.jetbrains.annotations.NotNull;

import java.sql.Connection;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 프로젝트 창의 자바 패키지 우클릭 → 테이블을 고르면 그 패키지 · 모듈을 기본값으로 뼈대 창을 연다(데이터베이스 탐색기에서 여는 것의 거꾸로).
 * 테스트 · 생성 소스 · 리소스 폴더나 기본 패키지에서는 보이지 않는다.
 */
public abstract class PackageGenAction extends DumbAwareAction {

  private static final String TITLE_ELLIPSIS = "…";

  /** 고른 테이블과 패키지 폴더로 창을 연다. 화면 스레드에서 부른다. */
  protected abstract void open(Project project, TablePickDialog.Picked p, VirtualFile dir);

  @Override
  public void update(@NotNull AnActionEvent e) {
    Project project = e.getProject();
    VirtualFile dir = e.getData(CommonDataKeys.VIRTUAL_FILE);
    e.getPresentation().setEnabledAndVisible(project != null && Targets.packageOf(project, dir) != null);
  }

  @Override
  public @NotNull ActionUpdateThread getActionUpdateThread() {
    return ActionUpdateThread.BGT;
  }

  @Override
  public void actionPerformed(@NotNull AnActionEvent e) {
    Project project = e.getProject();
    VirtualFile dir = e.getData(CommonDataKeys.VIRTUAL_FILE);
    if (project == null || dir == null) return;
    TablePickDialog.Picked p = TablePickDialog.pick(project, e.getPresentation().getText().replace(TITLE_ELLIPSIS, ""));
    if (p != null) open(project, p, dir);
  }

  /** 「기능 묶음 만들기 (만도)…」 */
  public static final class House extends PackageGenAction {
    @Override
    protected void open(Project project, TablePickDialog.Picked p, VirtualFile dir) { HouseDialog.show(project, p.c(), p.schema(), p.table(), dir); }
  }

  /** 범용 「기능 묶음 만들기…」 */
  public static final class Feature extends PackageGenAction {
    @Override
    protected void open(Project project, TablePickDialog.Picked p, VirtualFile dir) { FeatureDialog.show(project, p.c(), p.schema(), p.table(), dir); }
  }

  /** 「매퍼 뼈대 만들기…」 */
  public static final class Mapper extends PackageGenAction {
    @Override
    protected void open(Project project, TablePickDialog.Picked p, VirtualFile dir) { MapperDialog.show(project, p.c(), p.schema(), p.table(), dir); }
  }

  /** 「DTO 만들기…」: 테이블 칼럼(형식 · 길이 · 설명)을 결과처럼 넘겨 DTO 창을 연다. */
  public static final class Dto extends PackageGenAction {
    @Override
    protected void open(Project project, TablePickDialog.Picked p, VirtualFile dir) {
      new Task.Backgroundable(project, EiDbBundle.message("validation.progress", p.table()), true) {
        @Override
        public void run(@NotNull ProgressIndicator indicator) {
          try {
            Connection conn = DbSessions.get(project).connection(p.c());
            List<Meta.Column> cols = Meta.columns(conn, p.c(), p.schema(), p.table());
            ApplicationManager.getApplication().invokeLater(() -> {
              if (project.isDisposed()) return;
              if (cols.isEmpty()) {
                Notify.error(project, EiDbBundle.message("mapper.no.columns", p.schema() + "." + p.table()));
                return;
              }
              DtoDialog.show(project, p.c(), tableResult(p.c(), p.schema(), p.table(), cols), dir);
            });
          } catch (ProcessCanceledException ex) {
            throw ex;
          } catch (Exception ex) {
            Notify.error(project, EiDbBundle.message("validation.read.failed", p.table(), ex.getMessage()));
          } finally {
            // 자동 커밋 끔 PostgreSQL 에서 메타 읽기가 연 트랜잭션을 닫는다.
            DbSessions.get(project).endReadTransaction(p.c());
          }
        }
      }.queue();
    }
  }

  /** 테이블 칼럼을 행 없는 SELECT 결과 모양으로: DTO 창이 FROM 의 테이블 이름 · 칼럼 형식 · 길이 · 설명을 그대로 쓴다. */
  static QueryResult tableResult(DbConfig c, String schema, String table, List<Meta.Column> cols) {
    List<String> names = new ArrayList<>();
    List<String> types = new ArrayList<>();
    List<Integer> precisions = new ArrayList<>();
    List<Integer> scales = new ArrayList<>();
    Map<String, String> comments = new HashMap<>();
    for (Meta.Column col : cols) {
      names.add(col.name());
      types.add(col.type());
      precisions.add(col.size());
      scales.add(col.scale());
      if (col.comment() != null && !col.comment().isBlank()) comments.put(col.name(), col.comment().strip());
    }
    String sql = "SELECT * FROM " + (schema.isEmpty() ? "" : schema + ".") + table;
    return new QueryResult(sql, names, types, List.of(), -1, 0, false, comments, List.of(), precisions, scales);
  }
}
