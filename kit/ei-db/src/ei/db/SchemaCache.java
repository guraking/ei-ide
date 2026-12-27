package ei.db;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.project.Project;
import com.intellij.util.concurrency.AppExecutorUtil;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * 접속마다 읽어 둔 표 · 칼럼 · 외래 키. 자동완성 · 작업대 · 탐색기 · 정의서가 같이 쓴다. 탐색기 새로고침 · 접속 끊기(Comments.clear)에서 비운다.
 * 표 목록은 표와 뷰(Meta.tableAndViewTypes)를 함께, 칼럼 · 외래 키는 메타 이름 그대로의 표 이름으로 둔다.
 * 작업 스레드용(Connection 을 받는 것)은 없으면 그 자리에서 읽어 넣는다.
 * 자동완성용(Project 를 받는 것)은 화면 · 자동완성 스레드를 막지 않도록 없으면 null 을 돌려주고 뒤에서 읽어 둔다(다음 자동완성부터 쓰인다).
 * 자동완성은 열린 접속에서 읽는다. 아직 열지 않은 접속은 처음 한 번만 뒤에서 연다. 그 열기가 실패하면 clear(끊기 · 새로고침) 전까지
 * 자동완성으로는 다시 열지 않는다(비밀번호가 틀린 접속이 입력마다 로그인해 계정이 잠기지 않게). 문장 실행으로 열린 접속은 그대로 쓴다.
 * 읽기에 실패한 접속은 FAILURE_COOLDOWN_MS 동안 자동완성에서 다시 읽지 않는다(끊긴 접속에 입력마다 묻지 않게).
 * 콘솔에서 DDL 을 실행하면 그 접속의 것을 비운다(DbSessions). IDE 밖에서 바뀐 표는 탐색기 새로고침 전까지 옛것이 보인다.
 */
public final class SchemaCache {
  private SchemaCache() {}

  private static final Logger LOG = Logger.getInstance(SchemaCache.class);
  /** 자동완성 읽기에 실패한 뒤 그 접속을 다시 읽지 않는 시간. 접속을 끊고 다시 열면(clear) 바로 풀린다. */
  static final long FAILURE_COOLDOWN_MS = 60_000;

  /** 키: 접속 id | 스키마. */
  private static final Map<String, List<Meta.Table>> TABLES = new ConcurrentHashMap<>();
  /** 키: 접속 id | 스키마 | 표 이름(메타 그대로). */
  private static final Map<String, List<Meta.Column>> COLUMNS = new ConcurrentHashMap<>();
  private static final Map<String, List<Meta.ForeignKey>> FKS = new ConcurrentHashMap<>();
  /** 그 표를 가리키는 외래 키. 키는 FKS 와 같다. */
  private static final Map<String, List<Meta.ForeignKey>> EXPORTED = new ConcurrentHashMap<>();
  /** 스키마의 표 이름 → PK 칼럼. 키: 접속 id | 스키마. */
  private static final Map<String, Map<String, List<String>>> PKS = new ConcurrentHashMap<>();
  /** 스키마의 테이블 · 칼럼 이름 → 설명. 키: 접속 id | 스키마. */
  private static final Map<String, Map<String, String>> DESCRIBED = new ConcurrentHashMap<>();
  private static final Set<String> LOADING = ConcurrentHashMap.newKeySet();
  /** 자동완성이 열기를 이미 시도한 접속 id. clear 에서 지운다. */
  private static final Set<String> CONNECT_TRIED = ConcurrentHashMap.newKeySet();
  /** 접속 id → 자동완성 읽기에 마지막으로 실패한 시각(ms). */
  private static final Map<String, Long> FAILED = new ConcurrentHashMap<>();
  /** 접속마다 clear 할 때 오르는 번호. 읽기 시작 뒤 번호가 바뀌었으면 그 결과는 새로고침 전 것이라 버린다. */
  private static final Map<String, Integer> GENERATION = new ConcurrentHashMap<>();
  private static final String SEP = "|";
  /** prefetch 가 읽기를 건 키. 실패해도 남아 clear 전까지 다시 걸지 않는다. */
  private static final Set<String> PREFETCHED = ConcurrentHashMap.newKeySet();
  /** prefetch 는 하나씩 차례로 읽는다(열린 매퍼 파일이 여럿이어도 한 접속에 메타 조회가 몰리지 않게). */
  private static final ExecutorService PREFETCH_QUEUE = AppExecutorUtil.createBoundedApplicationPoolExecutor("ei.db.SchemaCache.prefetch", 1);

  // ---- 작업 스레드용: 없으면 읽어 넣는다 ----

  /** 스키마의 표 · 뷰. */
  public static List<Meta.Table> tables(Connection conn, DbConfig c, String schema) throws SQLException {
    String key = key(c.id, schema);
    List<Meta.Table> have = TABLES.get(key);
    if (have != null) return have;
    int gen = generation(c.id);
    List<Meta.Table> read = List.copyOf(Meta.tables(conn, c, schema, Meta.tableAndViewTypes(c)));
    putIfCurrent(TABLES, key, read, c.id, gen);
    return read;
  }

  /** 표의 칼럼(PK · FK · 주석 포함). table 은 메타 이름 그대로. */
  public static List<Meta.Column> columns(Connection conn, DbConfig c, String schema, String table) throws SQLException {
    String key = key(c.id, schema, table);
    List<Meta.Column> have = COLUMNS.get(key);
    if (have != null) return have;
    int gen = generation(c.id);
    List<Meta.Column> read = List.copyOf(Meta.columns(conn, c, schema, table));
    putIfCurrent(COLUMNS, key, read, c.id, gen);
    return read;
  }

  /** 표의 외래 키(그 표가 다른 표를 가리키는 것). table 은 메타 이름 그대로. */
  public static List<Meta.ForeignKey> importedKeys(Connection conn, DbConfig c, String schema, String table) throws SQLException {
    String key = key(c.id, schema, table);
    List<Meta.ForeignKey> have = FKS.get(key);
    if (have != null) return have;
    int gen = generation(c.id);
    List<Meta.ForeignKey> read = List.copyOf(Meta.importedKeys(conn, c, schema, table));
    putIfCurrent(FKS, key, read, c.id, gen);
    return read;
  }

  /** 그 표를 가리키는 다른 표들의 외래 키. table 은 메타 이름 그대로. */
  public static List<Meta.ForeignKey> exportedKeys(Connection conn, DbConfig c, String schema, String table) throws SQLException {
    String key = key(c.id, schema, table);
    List<Meta.ForeignKey> have = EXPORTED.get(key);
    if (have != null) return have;
    int gen = generation(c.id);
    List<Meta.ForeignKey> read = List.copyOf(Meta.exportedKeys(conn, c, schema, table));
    putIfCurrent(EXPORTED, key, read, c.id, gen);
    return read;
  }

  /** 스키마의 표 이름(메타 그대로) → PK 칼럼 이름들(Meta.schemaPrimaryKeys). */
  public static Map<String, List<String>> primaryKeys(Connection conn, DbConfig c, String schema) throws SQLException {
    String key = key(c.id, schema);
    Map<String, List<String>> have = PKS.get(key);
    if (have != null) return have;
    int gen = generation(c.id);
    Map<String, List<String>> read = java.util.Collections.unmodifiableMap(Meta.schemaPrimaryKeys(conn, c, schema));
    putIfCurrent(PKS, key, read, c.id, gen);
    return read;
  }

  /** 스키마의 테이블 · 칼럼 이름 → 설명. 한 이름의 설명이 테이블마다 다르면 이어 적는다. */
  public static Map<String, String> descriptions(Connection conn, DbConfig c, String schema) throws SQLException {
    String key = key(c.id, schema);
    Map<String, String> have = DESCRIBED.get(key);
    if (have != null) return have;
    int gen = generation(c.id);
    Map<String, Set<String>> all = new LinkedHashMap<>();
    for (Meta.Table t : tables(conn, c, schema)) if (!t.comment().isBlank()) all.computeIfAbsent(t.name(), k -> new LinkedHashSet<>()).add(t.comment().strip());
    for (String[] col : Meta.columnComments(conn, c, schema)) all.computeIfAbsent(col[0], k -> new LinkedHashSet<>()).add(col[1].strip());
    Map<String, String> read = new LinkedHashMap<>();
    all.forEach((name, comments) -> read.put(name, String.join(" / ", comments)));
    putIfCurrent(DESCRIBED, key, read, c.id, gen);
    return read;
  }

  /** 스키마의 표 · 뷰를 캐시와 관계없이 DB 에서 다시 읽어 넣는다. 탐색기에서 사용자가 펼칠 때 쓴다(IDE 밖에서 바뀐 표도 보이게). */
  public static List<Meta.Table> reloadTables(Connection conn, DbConfig c, String schema) throws SQLException {
    int gen = generation(c.id);
    List<Meta.Table> read = List.copyOf(Meta.tables(conn, c, schema, Meta.tableAndViewTypes(c)));
    putIfCurrent(TABLES, key(c.id, schema), read, c.id, gen);
    return read;
  }

  /** 표의 칼럼을 캐시와 관계없이 DB 에서 다시 읽어 넣는다. 탐색기에서 사용자가 펼칠 때 쓴다. */
  public static List<Meta.Column> reloadColumns(Connection conn, DbConfig c, String schema, String table) throws SQLException {
    int gen = generation(c.id);
    List<Meta.Column> read = List.copyOf(Meta.columns(conn, c, schema, table));
    putIfCurrent(COLUMNS, key(c.id, schema, table), read, c.id, gen);
    return read;
  }

  /** 이미 읽어 둔 표 · 뷰. 없으면 null(읽지 않는다). */
  public static List<Meta.Table> cachedTables(DbConfig c, String schema) {
    return TABLES.get(key(c.id, schema));
  }

  /**
   * 목록이 채워지거나 비워질 때마다 부를 것(매퍼 SQL 검사를 다시 돌린다). 어느 스레드에서나 불리므로 빨리 끝나야 한다. 하나만 둔다.
   */
  public static void onChange(Runnable listener) {
    onChange = listener;
  }

  private static volatile Runnable onChange;

  private static void changed() {
    Runnable r = onChange;
    if (r != null) r.run();
  }

  /** 이미 읽어 둔 칼럼. 없으면 null(읽지 않는다). */
  public static List<Meta.Column> cachedColumns(DbConfig c, String schema, String table) {
    return COLUMNS.get(key(c.id, schema, table));
  }

  // ---- 매퍼 SQL 검사용: 이미 열린 접속에서만 뒤에서 읽어 둔다 ----

  /**
   * 캐시에 없는 표 목록(tables 가 null 일 때) 또는 그 표들(메타 이름 그대로)의 칼럼을 뒤에서 차례로 읽어 둔다. DB 를 부르지 않고 바로 돌아온다.
   * 접속이 이미 열려 있을 때만 읽는다(새로 열지 않는다). 그 접속에서 문장이 실행 중이거나 읽기 실패 쿨다운 중이면 걸지 않는다(다음에 부를 때 다시 본다).
   * 같은 것은 clear 전까지 한 번만 건다(읽기에 실패해도 다시 걸지 않는다). 읽는 도중 문장 실행이 시작되거나 접속이 바뀌면 멈추고 남은 것은 다음에 다시 걸 수 있게 둔다.
   * 다 읽으면 onChange 를 한 번 부른다.
   */
  public static void prefetch(Project project, DbConfig c, String schema, List<String> tables) {
    DbSessions sessions = DbSessions.get(project);
    Connection open = sessions.openConnection(c.id);
    if (open == null || sessions.isRunning(c.id) || coolingDown(c.id)) return;
    Map<String, Reader> todo = new LinkedHashMap<>();
    if (tables == null) {
      String key = key(c.id, schema);
      if (!TABLES.containsKey(key) && PREFETCHED.add(key)) {
        todo.put(key, conn -> {
          int gen = generation(c.id);
          storeIfCurrent(TABLES, key, List.copyOf(Meta.tables(conn, c, schema, Meta.tableAndViewTypes(c))), c.id, gen);
        });
      }
    } else {
      for (String table : tables) {
        String key = key(c.id, schema, table);
        if (!COLUMNS.containsKey(key) && PREFETCHED.add(key)) {
          todo.put(key, conn -> {
            int gen = generation(c.id);
            storeIfCurrent(COLUMNS, key, List.copyOf(Meta.columns(conn, c, schema, table)), c.id, gen);
          });
        }
      }
    }
    if (todo.isEmpty()) return;
    PREFETCH_QUEUE.execute(() -> {
      try {
        for (Map.Entry<String, Reader> e : todo.entrySet()) {
          if (project.isDisposed() || sessions.isRunning(c.id) || sessions.openConnection(c.id) != open) {
            // 이미 읽은 것은 캐시에 있어 다시 걸리지 않는다.
            PREFETCHED.removeAll(todo.keySet());
            break;
          }
          e.getValue().read(open);
        }
        if (!project.isDisposed()) sessions.endReadTransaction(c);
      } catch (Exception e) {
        FAILED.put(c.id, System.currentTimeMillis());
        LOG.info("매퍼 SQL 검사용 목록을 읽지 못했습니다: " + e.getMessage());
      }
      changed();
    });
  }

  // ---- 자동완성용: 없으면 null, 열린 접속에서만 뒤에서 읽는다 ----

  /** 기본 스키마의 표 · 뷰. 아직 없으면 null. */
  public static List<Meta.Table> tables(Project project, DbConfig c) {
    String schema = Meta.schemaOf(c);
    List<Meta.Table> t = TABLES.get(key(c.id, schema));
    if (t == null) loadOpen(project, c, "t" + SEP + key(c.id, schema), conn -> tables(conn, c, schema));
    return t;
  }

  /**
   * 표의 칼럼. 표 이름은 대소문자를 가리지 않는다. 아직 없으면 null.
   * 표 목록을 먼저 읽어 메타 이름(Oracle 대문자 · PostgreSQL 소문자 · 따옴표 이름)을 맞춘 뒤 칼럼을 읽는다:
   * 소문자로 친 「e.」 를 그대로 물어 빈 목록이 캐시에 굳지 않게 한다.
   */
  public static List<Meta.Column> columns(Project project, DbConfig c, String table) {
    String schema = Meta.schemaOf(c);
    String name = metaName(project, c, schema, table);
    if (name == null) return null;
    String key = key(c.id, schema, name);
    List<Meta.Column> cols = COLUMNS.get(key);
    if (cols == null) loadOpen(project, c, "c" + SEP + key, conn -> columns(conn, c, schema, name));
    return cols;
  }

  /** 표의 외래 키. 표 이름은 대소문자를 가리지 않는다. 아직 없으면 null. */
  public static List<Meta.ForeignKey> importedKeys(Project project, DbConfig c, String table) {
    String schema = Meta.schemaOf(c);
    String name = metaName(project, c, schema, table);
    if (name == null) return null;
    String key = key(c.id, schema, name);
    List<Meta.ForeignKey> fks = FKS.get(key);
    if (fks == null) loadOpen(project, c, "f" + SEP + key, conn -> importedKeys(conn, c, schema, name));
    return fks;
  }

  /** 읽어 둔 표 목록에서 대소문자만 다른 이름을 메타 이름으로. 목록에 없으면 Meta.storedName. 표 목록을 아직 못 읽었으면 읽기를 걸고 null. */
  private static String metaName(Project project, DbConfig c, String schema, String table) {
    List<Meta.Table> known = tables(project, c);
    if (known == null) return null;
    String bare = table.replace("\"", "");
    for (Meta.Table t : known) if (t.name().equalsIgnoreCase(bare)) return t.name();
    return Meta.storedName(c, table);
  }

  public static void clear(String configId) {
    synchronized (GENERATION) {
      GENERATION.merge(configId, 1, Integer::sum);
      String prefix = configId + SEP;
      TABLES.keySet().removeIf(k -> k.startsWith(prefix));
      COLUMNS.keySet().removeIf(k -> k.startsWith(prefix));
      FKS.keySet().removeIf(k -> k.startsWith(prefix));
      EXPORTED.keySet().removeIf(k -> k.startsWith(prefix));
      PKS.keySet().removeIf(k -> k.startsWith(prefix));
      DESCRIBED.keySet().removeIf(k -> k.startsWith(prefix));
      FAILED.remove(configId);
      CONNECT_TRIED.remove(configId);
      PREFETCHED.removeIf(k -> k.startsWith(prefix));
    }
    changed();
  }

  private static String key(String configId, String schema) {
    return configId + SEP + schema;
  }

  private static String key(String configId, String schema, String table) {
    return configId + SEP + schema + SEP + table;
  }

  private static int generation(String configId) {
    return GENERATION.getOrDefault(configId, 0);
  }

  /** 읽기 시작한 뒤 그 접속에 clear 가 없었을 때만 넣는다. clear 와 같은 잠금 안에서 확인하고 넣는다. */
  private static <T> void putIfCurrent(Map<String, T> cache, String key, T value, String configId, int gen) {
    storeIfCurrent(cache, key, value, configId, gen);
    changed();
  }

  /** putIfCurrent 와 같되 onChange 를 부르지 않는다(여럿을 넣고 한 번만 알릴 때). */
  private static <T> void storeIfCurrent(Map<String, T> cache, String key, T value, String configId, int gen) {
    synchronized (GENERATION) {
      if (generation(configId) == gen) cache.put(key, value);
    }
  }

  /** 열린 접속에서 읽는 일. */
  private interface Reader { void read(Connection conn) throws SQLException; }

  /**
   * 쿨다운 중이 아닐 때 풀 스레드에서 읽는다. 같은 키는 한 번만 동시에 읽는다.
   * 열린 접속은 살아 있는지 묻지 않고 그대로 쓴다. 열리지 않은 접속은 clear 뒤 처음 한 번만 연다(실패해도 다시 열지 않음).
   * 읽기 · 열기에 실패하면 그 시각을 남겨 쿨다운한다.
   */
  private static void loadOpen(Project project, DbConfig c, String key, Reader reader) {
    DbSessions sessions = DbSessions.get(project);
    Connection open = sessions.openConnection(c.id);
    if (coolingDown(c.id)) return;
    if (open == null && !CONNECT_TRIED.add(c.id)) return;
    if (!LOADING.add(key)) return;
    ApplicationManager.getApplication().executeOnPooledThread(() -> {
      try {
        reader.read(open != null ? open : sessions.connection(c));
        sessions.endReadTransaction(c);
      } catch (Exception e) {
        FAILED.put(c.id, System.currentTimeMillis());
        LOG.info("코드 컴플리션 목록을 읽지 못했습니다(" + TimeUnit.MILLISECONDS.toSeconds(FAILURE_COOLDOWN_MS) + "초 동안 다시 읽지 않음): " + e.getMessage());
      } finally {
        LOADING.remove(key);
      }
    });
  }

  private static boolean coolingDown(String configId) {
    Long at = FAILED.get(configId);
    return at != null && System.currentTimeMillis() - at < FAILURE_COOLDOWN_MS;
  }

  /** 자동완성 안내용: 자동완성이 연 접속 열기가 실패해 목록을 읽지 않는 중이면 true. */
  public static boolean waitingForConnection(Project project, DbConfig c) {
    return !DbSessions.get(project).isOpen(c.id) && FAILED.containsKey(c.id);
  }
}
