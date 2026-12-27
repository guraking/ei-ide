package ei.db.mybatis;

import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.project.Project;
import ei.db.DbConfig;
import ei.db.DbSessions;
import ei.db.Meta;
import ei.db.QueryResult;
import ei.db.SchemaCache;
import ei.db.console.SqlSplitter;
import ei.db.front.SpecNames;
import org.jetbrains.annotations.Nullable;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 「AI 대화」 가 쓰는 DB 테이블 읽기: 질문에 맞는 테이블을 찾고, 답의 쿼리를 실제 테이블과 견준다. 작업 스레드에서 부른다. */
public final class ChatTables {
  private ChatTables() {}

  /** 답이 새로 만들거나 고치는 테이블. 칼럼이 아직 없는 것이 맞다. */
  private static final Pattern CHANGED = Pattern.compile("\\b(?:CREATE|ALTER)\\s+(?:\\w+\\s+){0,3}?TABLE\\s+(?:IF\\s+(?:NOT\\s+)?EXISTS\\s+)?(?:ONLY\\s+)?([\\w.$#\"]+)", Pattern.CASE_INSENSITIVE);
  /** 따옴표 없이 쓴 이름. */
  private static final Pattern PLAIN = Pattern.compile("[\\p{L}_][\\p{L}\\p{N}_$#]*");
  private static final int ORACLE_NO_TABLE = 942;
  private static final Set<String> NO_TABLE = Set.of("42P01", "42S02");

  /**
   * @param schema AI 에게 줄 테이블 설명. 찾은 테이블이 없으면 빈 글
   * @param error  DB 를 읽지 못한 까닭. 읽었으면 null
   */
  public record Found(String schema, List<String> names, @Nullable String error) {}

  /** 질문이 가리키는 테이블, 앞 답이 쓴 테이블(before), 붙인 글들(files)이 쓰는 테이블을 이 차례로 읽는다. */
  public static Found read(Project project, ProgressIndicator indicator, DbConfig c, String question, List<String> before, List<String> files) {
    List<String> mappers = new ArrayList<>();
    for (String f : files) if (f.contains("<mapper")) mappers.add(f);
    NewTables t = NewTables.read(project, indicator, c, question, mappers, comments -> {
      Set<String> out = new LinkedHashSet<>(SpecNames.tables(question, comments.keySet()));
      out.addAll(SpecNames.mentioned(question, comments));
      out.addAll(SpecNames.tables(String.join(" ", before), comments.keySet()));
      for (String f : files) out.addAll(SpecNames.tables(f, comments.keySet()));
      return out;
    });
    return new Found(t.schema(), t.names(), t.error());
  }

  /** 기본 스키마의 테이블 · 칼럼 이름 → 설명. 다른 쿼리가 실행 중이면 빈 것. */
  public static Map<String, String> described(Project project, DbConfig c) throws SQLException {
    DbSessions sessions = DbSessions.get(project);
    if (sessions.isRunning(c.id)) return Map.of();
    try {
      return SchemaCache.descriptions(sessions.connection(c), c, Meta.schemaOf(c));
    }
    finally {
      sessions.endReadTransaction(c);
    }
  }

  /** wrong: DB 에 없는 「테이블」 · 「테이블.칼럼」, used: 답이 쓴, DB 에 있는 테이블, columns: 칼럼을 잘못 쓴 테이블마다 「테이블: 실제 칼럼들」. */
  public record Checked(List<String> wrong, List<String> used, List<String> columns) {}

  /** 답의 코드들(SQL · 매퍼 XML)이 쓰는 테이블 · 칼럼이 DB 에 있는지 본다. 다른 쿼리가 실행 중이면 보지 않는다. 확실하지 않은 것은 내지 않는다. */
  public static Checked check(Project project, DbConfig c, List<String> codes) throws SQLException {
    MapperSqlScan.Result scan = new MapperSqlScan.Result(new ArrayList<>(), new ArrayList<>());
    Set<String> changed = new HashSet<>();
    for (String code : codes) {
      Matcher m = CHANGED.matcher(code);
      while (m.find()) changed.add(upper(m.group(1).substring(m.group(1).lastIndexOf('.') + 1)));
      if (code.stripLeading().startsWith("<")) {
        String mapper = MapperPart.whole(code, null);
        MapperSqlScan.Result one = MapperSqlScan.scan(mapper, MapperDoc.parse(mapper));
        scan.tables().addAll(one.tables());
        scan.columns().addAll(one.columns());
      }
      else for (SqlSplitter.Stmt s : SqlSplitter.split(code)) MapperSqlScan.scanSql(s.text(), 0, false, scan);
    }
    DbSessions sessions = DbSessions.get(project);
    if (scan.tables().isEmpty() || sessions.isRunning(c.id)) return new Checked(List.of(), List.of(), List.of());
    try {
      Connection conn = sessions.connection(c);
      String base = Meta.schemaOf(c);
      Map<String, String> stored = new HashMap<>();
      for (Meta.Table t : SchemaCache.tables(conn, c, base)) stored.putIfAbsent(upper(t.name()), t.name());
      // 테이블(대문자) → 칼럼(대문자). 없는 테이블은 null, 알 수 없으면 빈 집합.
      Map<String, Set<String>> columns = new HashMap<>();
      Set<String> wrong = new LinkedHashSet<>();
      Set<String> used = new LinkedHashSet<>();
      for (MapperSqlScan.Table t : scan.tables()) {
        String name = upper(t.name());
        if (!own(t, base) || changed.contains(name) || MapperSqlScan.systemName(name)) continue;
        if (!columns.containsKey(name)) columns.put(name, stored.containsKey(name) ? names(SchemaCache.columns(conn, c, base, stored.get(name))) : probe(sessions, c, t.name()));
        if (columns.get(name) == null) wrong.add(name);
        else used.add(name);
      }
      Set<String> fresh = new HashSet<>();
      Set<String> misused = new LinkedHashSet<>();
      for (MapperSqlScan.Column col : scan.columns()) {
        String table = upper(col.table().name());
        Set<String> have = columns.get(table);
        if (!own(col.table(), base) || have == null || have.isEmpty() || have.contains(upper(col.name()))) continue;
        // 읽어 둔 뒤에 생긴 칼럼일 수 있다.
        if (stored.containsKey(table) && fresh.add(table)) {
          have = names(SchemaCache.reloadColumns(conn, c, base, stored.get(table)));
          columns.put(table, have);
          if (have.isEmpty() || have.contains(upper(col.name()))) continue;
        }
        wrong.add(table + "." + upper(col.name()));
        misused.add(table);
      }
      List<String> real = new ArrayList<>();
      for (String t : misused) real.add(t + ": " + String.join(", ", columns.get(t)));
      return new Checked(List.copyOf(wrong), List.copyOf(used), real);
    }
    finally {
      sessions.endReadTransaction(c);
    }
  }

  /** 목록에 없는 이름은 시노님이거나 방금 만든 테이블일 수 있어, 행을 읽지 않는 조회로 칼럼을 물어본다. 없는 테이블이면 null, 알 수 없으면 빈 집합. */
  private static @Nullable Set<String> probe(DbSessions sessions, DbConfig c, String written) {
    if (!PLAIN.matcher(written).matches()) return Set.of();
    try {
      QueryResult r = sessions.run(c, "SELECT * FROM " + written + " WHERE 1 = 0", List.of(), 1);
      Set<String> out = new LinkedHashSet<>();
      for (String column : r.columns()) out.add(upper(column));
      return out;
    }
    catch (SQLException e) {
      return e.getErrorCode() == ORACLE_NO_TABLE || e.getSQLState() != null && NO_TABLE.contains(e.getSQLState()) ? null : Set.of();
    }
  }

  private static boolean own(MapperSqlScan.Table t, String base) { return t.schema() == null || MapperSqlScan.bare(t.schema()).equalsIgnoreCase(base); }

  private static Set<String> names(List<Meta.Column> columns) {
    Set<String> out = new LinkedHashSet<>();
    for (Meta.Column c : columns) out.add(upper(c.name()));
    return out;
  }

  private static String upper(String written) { return MapperSqlScan.bare(written).toUpperCase(Locale.ROOT); }
}
