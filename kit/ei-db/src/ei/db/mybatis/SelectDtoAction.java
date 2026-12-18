package ei.db.mybatis;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiCompiledElement;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiModifier;
import com.intellij.psi.SmartPointerManager;
import com.intellij.psi.SmartPsiElementPointer;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.search.searches.ReferencesSearch;
import ei.db.DbConfig;
import ei.db.DbSessions;
import ei.db.EiDbBundle;
import ei.db.Notify;
import ei.db.QueryResult;
import ei.db.gen.Names;
import ei.db.gen.TypeMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/**
 * 매퍼 XML 의 select 문장 위 오른쪽 클릭: 그 SELECT 를 결과 0건으로 감싸 DB 에 보내 칼럼 이름 · 형식만 받고,
 * resultType 클래스(만도 뼈대의 Entity 면 짝인 ViewModel 도)의 필드와 견줘 넣을 필드 · 뺄 수 있는 필드를 미리보기로 보인다.
 * 넣기는 체크된 채, 빼기는 체크 안 된 채로 낸다. 동적 SQL 의 매개변수는 모두 null 로 푼다.
 */
public final class SelectDtoAction extends AnAction {
  private static final String SELECT = "select";
  private static final String RESULT_TYPE_ATTR = "resultType";
  private static final String RESULT_MAP_ATTR = "resultMap";
  /** 만도 뼈대: 기능패키지.entity.XxxEntity 를 기능패키지.rest.ui.model.XxxViewModel 이 복사해 받는다. */
  private static final String ENTITY_SEGMENT = "entity";
  private static final String ENTITY_SUFFIX = "Entity";
  private static final String VIEW_MODEL_PACKAGE = ".rest.ui.model.";
  private static final String VIEW_MODEL_SUFFIX = "ViewModel";
  private static final String WRAP_HEAD = "SELECT * FROM (\n";
  private static final String WRAP_TAIL = "\n) q WHERE 1 = 0";

  @Override
  public @NotNull ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.BGT; }

  @Override
  public void update(@NotNull AnActionEvent e) {
    Editor editor = e.getData(CommonDataKeys.EDITOR);
    boolean ok = false;
    if (editor != null && e.getProject() != null && MapperDocs.isMapper(editor.getDocument().getCharsSequence())) {
      MapperDoc.Node s = MapperDocs.of(e.getProject(), editor).statementAt(editor.getCaretModel().getOffset());
      ok = s != null && SELECT.equals(s.name);
    }
    e.getPresentation().setEnabledAndVisible(ok);
  }

  @Override
  public void actionPerformed(@NotNull AnActionEvent e) {
    Editor editor = e.getData(CommonDataKeys.EDITOR);
    Project project = e.getProject();
    if (editor == null || project == null) return;
    if (DumbService.isDumb(project)) {
      Notify.warning(project, EiDbBundle.message("columnsync.dumb"));
      return;
    }
    MapperDoc doc = MapperDoc.parse(editor.getDocument().getText());
    MapperDoc.Node s = doc.statementAt(editor.getCaretModel().getOffset());
    if (s == null || !SELECT.equals(s.name)) {
      Notify.error(project, EiDbBundle.message("resultmap.no.select"));
      return;
    }
    if (s.attr(RESULT_MAP_ATTR) != null) {
      Notify.warning(project, EiDbBundle.message("selectdto.result.map", s.attr(RESULT_MAP_ATTR)));
      return;
    }
    DbConfig c = MapperSqlInspection.connection(project);
    if (c == null) {
      Notify.warning(project, EiDbBundle.message("columnsync.no.connection"));
      return;
    }
    String title = EiDbBundle.message("action.EiDb.MyBatis.SelectDto.text").replace("…", "");
    new Task.Backgroundable(project, EiDbBundle.message("selectdto.progress"), true) {
      @Override
      public void run(@NotNull ProgressIndicator indicator) {
        DtoFields.ForRun types = ReadAction.nonBlocking(() -> DtoFields.forRun(project, doc, s)).wrapProgress(indicator).executeSynchronously();
        if (types.result() == null) {
          Notify.warning(project, EiDbBundle.message("resultmap.no.class", String.valueOf(s.attr(RESULT_TYPE_ATTR))));
          return;
        }
        DynamicSql.Result r = DynamicSql.resolve(doc, s, new HashMap<>(), DynamicSql.databaseId(c.kind), types.mappers()::get);
        DbSessions sessions = DbSessions.get(project);
        QueryResult qr;
        try {
          // 값은 SQL 에 바로 넣는다(null 은 NULL): 바인드로 보내면 드라이버마다 null 의 형식을 따진다.
          qr = sessions.run(c, WRAP_HEAD + r.inlined() + WRAP_TAIL, List.of());
        } catch (SQLException ex) {
          Notify.error(project, EiDbBundle.message("selectdto.failed", String.valueOf(ex.getMessage())));
          return;
        } finally {
          sessions.endReadTransaction(c);
        }
        ColumnSyncAction.Plan plan = ReadAction.nonBlocking(() -> collect(project, types.result(), qr))
            .inSmartMode(project).wrapProgress(indicator).executeSynchronously();
        ApplicationManager.getApplication().invokeLater(() -> {
          if (plan.rows().isEmpty()) {
            Notify.info(project, EiDbBundle.message("selectdto.in.sync", plan.table()));
            return;
          }
          new ColumnSyncDialog(project, plan, title).show();
        }, project.getDisposed());
      }
    }.queue();
  }

  /** 읽기 접근 · 색인 끝난 상태에서 부른다. */
  private static ColumnSyncAction.Plan collect(Project project, PsiClass result, QueryResult qr) {
    List<ColumnSyncAction.Row> rows = new ArrayList<>();
    int[] counts = new int[2];
    rows(project, result, qr, rows, counts);
    PsiClass vm = viewModel(project, result);
    if (vm != null) rows(project, vm, qr, rows, counts);
    String name = String.valueOf(result.getName());
    return new ColumnSyncAction.Plan(name, EiDbBundle.message("selectdto.summary", qr.columns().size(), counts[0], counts[1]), rows);
  }

  /** 클래스 하나의 넣기 · 빼기 줄. counts[0] 넣기, counts[1] 빼기 수를 더한다. record · 컴파일된 클래스는 고치지 않는다. */
  private static void rows(Project project, PsiClass c, QueryResult qr, List<ColumnSyncAction.Row> rows, int[] counts) {
    PsiFile file = c.getContainingFile();
    VirtualFile vf = file == null ? null : file.getVirtualFile();
    if (vf == null || c instanceof PsiCompiledElement || !c.isWritable() || c.isInterface() || c.isEnum() || c.isRecord() || c.isAnnotationType()) return;
    SmartPointerManager pointers = SmartPointerManager.getInstance(project);
    SmartPsiElementPointer<PsiClass> owner = pointers.createSmartPsiElementPointer(c);
    long stamp = file.getModificationStamp();
    String group = c.getName() + ".java";
    boolean accessors = ColumnSyncAction.hasAccessors(c);
    for (ResultColumns.Issue i : ResultColumns.compare(qr.columns(), DtoFields.of(c))) {
      if (i.columnWithoutField) {
        int col = qr.columns().indexOf(i.column);
        String type = TypeMap.forColumn(qr.columnTypes().get(col), qr.precision(col), qr.scale(col));
        String text = "private " + TypeMap.IMPORTS.getOrDefault(type, type) + " " + i.field + ";";
        String label = EiDbBundle.message(accessors ? "columnsync.row.dto.add.accessors" : "columnsync.row.dto.add", i.field, type);
        if (i.similar != null) label += " " + EiDbBundle.message("selectdto.row.similar", i.similar);
        rows.add(new ColumnSyncAction.Row(label, true, true, vf, group, c.getTextOffset(), text, null, 0, null,
            new ColumnSyncAction.DtoEdit(owner, stamp, text, accessors, null, 0, null)));
        counts[0]++;
      } else {
        // 상위 클래스(GpmViewModel 등)의 필드는 이 클래스에서 지우지 않는다.
        PsiField f = c.findFieldByName(i.field, false);
        if (f == null || f.hasModifierProperty(PsiModifier.STATIC)) continue;
        int uses = ReferencesSearch.search(f, GlobalSearchScope.projectScope(project)).findAll().size();
        rows.add(new ColumnSyncAction.Row(EiDbBundle.message("selectdto.row.remove", f.getName(), uses), true, false, vf, group, f.getTextOffset(),
            f.getText(), null, 0, null, new ColumnSyncAction.DtoEdit(owner, stamp, null, false, null, 0, pointers.createSmartPsiElementPointer(f))));
        counts[1]++;
      }
    }
  }

  /** 기능패키지.entity.XxxEntity 의 짝 기능패키지.rest.ui.model.XxxViewModel(프로젝트 안). 아니면 null. */
  private static @Nullable PsiClass viewModel(Project project, PsiClass entity) {
    String fqn = entity.getQualifiedName();
    String name = entity.getName();
    if (fqn == null || name == null || !name.endsWith(ENTITY_SUFFIX) || name.equals(ENTITY_SUFFIX)) return null;
    String pkg = Names.packageOf(fqn);
    if (!ENTITY_SEGMENT.equals(Names.simple(pkg)) || !pkg.contains(".")) return null;
    String vm = Names.packageOf(pkg) + VIEW_MODEL_PACKAGE + name.substring(0, name.length() - ENTITY_SUFFIX.length()) + VIEW_MODEL_SUFFIX;
    return JavaPsiFacade.getInstance(project).findClass(vm, GlobalSearchScope.projectScope(project));
  }
}
