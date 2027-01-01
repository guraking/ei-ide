package ei.db.mybatis;

import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.project.Project;
import ei.db.DbConfig;
import ei.db.DbSessions;
import ei.db.EiDbBundle;
import ei.db.Meta;
import ei.db.SchemaCache;
import ei.db.ai.AiCuts;
import ei.db.ai.AiPrompt;
import ei.db.front.SpecNames;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * 「새로 만들기」 · 「AI 로 고치기」 가 쓸 실제 테이블들: 요청에 적힌 것과, 매퍼의 SQL 이 쓰는 것(같이 조인하는 테이블).
 *
 * @param schema  AI 에게 줄 테이블 설명. 찾은 테이블이 없으면 빈 글
 * @param names   찾은 테이블 이름
 * @param unknown 요청에 적혔지만 DB 에 없는 이름
 * @param error   DB 를 읽지 못한 까닭. 읽었으면 null
 */
record NewTables(String schema, List<String> names, List<String> unknown, Map<String, Set<String>> columns, String error) {
  private static final Logger LOG = Logger.getInstance(NewTables.class);
  private static final int TABLE_LIMIT = 8;
  static final NewTables NONE = new NewTables("", List.of(), List.of(), Map.of(), null);

  /** 작업 스레드에서 부른다. mappers 는 매퍼 XML 의 글들. */
  static NewTables read(Project project, ProgressIndicator indicator, DbConfig c, String request, List<String> mappers) {
    return read(project, indicator, c, request, mappers, comments -> SpecNames.tables(request, comments.keySet()));
  }

  /** pick: DB 의 테이블 → 주석을 받아 요청이 가리키는 테이블을 앞의 것부터 고른다. */
  static NewTables read(Project project, ProgressIndicator indicator, DbConfig c, String request, List<String> mappers,
                        Function<Map<String, String>, Collection<String>> pick) {
    if (c == null) return NONE;
    DbSessions sessions = DbSessions.get(project);
    // 콘솔의 긴 쿼리가 끝날 때까지 멈춰 있지 않는다.
    if (sessions.isRunning(c.id)) return new NewTables("", List.of(), List.of(), Map.of(), EiDbBundle.message("codeflow.new.db.busy"));
    indicator.setText(EiDbBundle.message("codeflow.new.db.reading"));
    try {
      Connection conn = sessions.connection(c);
      String base = Meta.schemaOf(c);
      Map<String, String> comments = new LinkedHashMap<>();
      for (Meta.Table t : SchemaCache.tables(conn, c, base)) comments.put(t.name(), t.comment());
      // 테이블 이름(메타 이름) → 스키마
      Map<String, String> found = new LinkedHashMap<>();
      for (String t : pick.apply(comments)) found.put(t, base);
      for (String xml : mappers) {
        for (MapperSqlScan.Table t : MapperSqlScan.scan(xml, MapperDoc.parse(xml)).tables()) {
          String bare = MapperSqlScan.bare(t.name());
          if (!MapperSqlScan.systemName(bare)) found.putIfAbsent(Meta.storedName(c, bare), t.schema() == null ? base : Meta.storedName(c, MapperSqlScan.bare(t.schema())));
        }
      }
      List<AiPrompt.Table> tables = new ArrayList<>();
      List<String> names = new ArrayList<>();
      List<String> left = new ArrayList<>();
      List<String> columns = new ArrayList<>();
      Map<String, Set<String>> byTable = new HashMap<>();
      for (Map.Entry<String, String> f : found.entrySet()) {
        indicator.checkCanceled();
        if (tables.size() == TABLE_LIMIT) {
          left.add(f.getKey().toUpperCase(Locale.ROOT));
          continue;
        }
        List<AiPrompt.Column> cols = new ArrayList<>();
        for (Meta.Column col : SchemaCache.columns(conn, c, f.getValue(), f.getKey())) {
          cols.add(new AiPrompt.Column(col.name().toUpperCase(Locale.ROOT), col.typeLabel(), col.pk(), col.comment()));
          columns.add(col.name());
        }
        if (cols.isEmpty()) continue;
        tables.add(new AiPrompt.Table(f.getKey().toUpperCase(Locale.ROOT), comments.get(f.getKey()), cols));
        names.add(f.getKey().toUpperCase(Locale.ROOT));
        Set<String> own = new HashSet<>();
        for (AiPrompt.Column col : cols) own.add(col.name());
        byTable.put(f.getKey().toUpperCase(Locale.ROOT), own);
      }
      // 매퍼가 다른 스키마에서 읽는 테이블도 있는 이름이다.
      List<String> known = new ArrayList<>(comments.keySet());
      known.addAll(names);
      // 다 읽지 못했으면 없는 이름이라고 할 수 없다.
      List<String> unknown = found.size() > TABLE_LIMIT ? List.of() : SpecNames.unknown(request, known, columns);
      String schema = AiPrompt.schema(tables);
      if (!schema.isEmpty() && !left.isEmpty()) schema += "(구조를 적지 않은 테이블: " + String.join(", ", left) + ")\n";
      AiCuts.left("테이블 " + TABLE_LIMIT + "개", left);
      // 요청의 이름을 그대로 쓰라는 규칙보다 DB 가 먼저다.
      if (!schema.isEmpty() && !unknown.isEmpty()) schema += "(요청에 적은 " + String.join(", ", unknown) + " 은(는) 위 테이블에 없다. 요청에서 새로 만든다고 한 것이면 그대로 쓰고, 아니면 위에서 같은 뜻의 칼럼을 찾아 그 이름을 쓴다.)\n";
      return new NewTables(schema, names, unknown, byTable, null);
    }
    catch (ProcessCanceledException e) {
      throw e;
    }
    // 드라이버 문제 같은 뜻밖의 오류여도 읽은 설계서 글과 AI 고치기를 버리지 않는다.
    catch (SQLException | RuntimeException e) {
      LOG.info("테이블을 읽지 못했습니다: " + e.getMessage(), e);
      return new NewTables("", List.of(), List.of(), Map.of(), String.valueOf(e.getMessage()));
    }
    finally {
      sessions.endReadTransaction(c);
    }
  }
}
