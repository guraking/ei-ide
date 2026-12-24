package ei.db;

import java.util.List;

/** 핵심 판정 자체 점검: java -cp out:test-out ei.db.CoreCheck */
public class CoreCheck {
  static void eq(Object a, Object b) { if (!java.util.Objects.equals(a, b)) throw new AssertionError(a + " != " + b); }

  /** 「스키마.이름 별칭」 꼴로 펼친 SqlParts.tables. */
  static List<String> tables(String sql) {
    List<String> out = new java.util.ArrayList<>();
    for (ei.db.bench.SqlParts.TableRef t : ei.db.bench.SqlParts.tables(sql)) {
      out.add((t.schema() == null ? "" : t.schema() + ".") + t.name() + (t.alias() == null ? "" : " " + t.alias()));
    }
    return out;
  }
  public static void main(String[] args) {
    eq(SqlGuard.danger("DELETE FROM order_item;"), "WHERE 없는 DELETE");
    // 라벨 <<이름>> 이 앞에 붙은 블록도 PL/SQL 로 보고 끝의 ; 를 남긴다.
    eq(SqlGuard.trimStatement("<<a>>\nBEGIN NULL; END a;"), "<<a>>\nBEGIN NULL; END a;");
    eq(SqlGuard.danger("delete order_item where id = 1"), null);
    eq(SqlGuard.danger("UPDATE product SET a = 'WHERE'"), "WHERE 없는 UPDATE");
    eq(SqlGuard.danger("-- WHERE\nUPDATE product SET a = 1"), "WHERE 없는 UPDATE");
    eq(SqlGuard.danger("UPDATE t SET \"WHERE\" = 1"), "WHERE 없는 UPDATE");
    eq(SqlGuard.danger("UPDATE \"T\" SET a = 1 WHERE \"WHERE\" = 1"), null);
    eq(SqlGuard.danger("UPDATE t SET `WHERE` = 1"), "WHERE 없는 UPDATE");
    eq(SqlGuard.danger("UPDATE `t` SET a = 1 WHERE `where` = 1"), null);
    eq(SqlGuard.danger("truncate table app.orders"), "TRUNCATE 문");
    eq(SqlGuard.table("DELETE FROM app.\"ORDER_ITEM\""), "ORDER_ITEM");
    eq(SqlGuard.isWrite("  select * from dual"), false);
    eq(SqlGuard.isWrite("/* x */ insert into t values (1)"), true);
    // 결과 주석 · 자동완성 별칭 · 결과 탭 이름이 같이 쓰는 표 이름 뽑기(SqlParts.tables · firstTable).
    eq(tables("SELECT a FROM order_item oi, product p WHERE 1 = 1"), List.of("order_item oi", "product p"));
    eq(tables("select * from app.orders o join users u on o.user_id = u.user_id order by 1"), List.of("app.orders o", "users u"));
    eq(tables("SELECT x FROM emp e LEFT OUTER JOIN dept d ON d.id = e.dept_id, \"MyTab\" WHERE e.a IN (SELECT b FROM bonus) -- FROM junk"),
       List.of("emp e", "dept d", "\"MyTab\"", "bonus"));
    eq(tables("SELECT 'FROM x' a, EXTRACT(YEAR FROM d) FROM t /* JOIN y */"), List.of("t"));
    eq(tables("WITH w AS (SELECT * FROM src s) SELECT * FROM w JOIN other o ON o.id = w.id"), List.of("w", "other o", "src s"));
    eq(tables("SELECT * FROM (SELECT a FROM inner_t i) v, generate_series(1, 3) g"), List.of("inner_t i"));
    eq(tables("UPDATE hr.emp e SET sal = 1 WHERE id IN (SELECT id FROM bonus)"), List.of("hr.emp e", "bonus"));
    eq(tables("INSERT INTO log_t(a, b) SELECT a, b FROM src"), List.of("log_t", "src"));
    eq(tables("MERGE INTO tgt t USING src s ON (t.id = s.id) WHEN MATCHED THEN UPDATE SET t.v = s.v"), List.of("tgt t", "src s"));
    eq(tables("DELETE FROM order_item WHERE 1 = 1"), List.of("order_item"));
    eq(tables("SELECT 1 FROM dual"), List.of("dual"));
    eq(tables("SELECT 1"), List.of());
    eq(new DbConfig().url(), "jdbc:oracle:thin:@//localhost:1521/");
    eq(Drivers.repository(null), "https://repo1.maven.org/maven2/");
    eq(Drivers.repository("<settings><mirrors><mirror><id>n</id><mirrorOf>*</mirrorOf><url>http://nexus.local/repo</url></mirror></mirrors></settings>"), "http://nexus.local/repo/");
    eq(Drivers.repository("<mirror><mirrorOf>snapshots</mirrorOf><url>http://x/</url></mirror>"), "https://repo1.maven.org/maven2/");
    try {
      eq(Drivers.latestVersion("<metadata><versioning><release>23.26.3.0.0</release></versioning></metadata>"), "23.26.3.0.0");
      eq(Drivers.latestVersion("<versions><version>1.0</version><version>1.1</version></versions>"), "1.1");
    } catch (java.io.IOException e) { throw new AssertionError(e); }
    eq(Drivers.sha1("abc".getBytes()), "a9993e364706816aba3e25717850c26c9cd0d89d");
    // 설치본 드라이버: DB 마다 자기 jar 만, 소스 jar 는 건너뛰고, 폴더가 없으면 null.
    try {
      java.nio.file.Path dir = java.nio.file.Files.createTempDirectory("moa-drivers");
      eq(Drivers.findBundled(dir.resolve("none"), DbKind.ORACLE), null);
      for (String name : List.of("mysql-connector-j-9.7.0-sources.jar", "ojdbc11-23.26.4.0.0.jar")) {
        java.nio.file.Files.createFile(dir.resolve(name));
      }
      eq(Drivers.findBundled(dir, DbKind.MYSQL), null);
      java.nio.file.Files.createFile(dir.resolve("mysql-connector-j-9.7.0.jar"));
      eq(Drivers.findBundled(dir, DbKind.MYSQL), dir.resolve("mysql-connector-j-9.7.0.jar"));
      eq(Drivers.findBundled(dir, DbKind.ORACLE), dir.resolve("ojdbc11-23.26.4.0.0.jar"));
      eq(Drivers.findBundled(dir, DbKind.POSTGRES), null);
    } catch (java.io.IOException e) { throw new AssertionError(e); }
    // 끝의 ; : 일반 문장은 떼고 PL/SQL 단위는 남긴다.
    eq(SqlGuard.trimStatement(" select case when 1 = 1 then 1 end from dual; "), "select case when 1 = 1 then 1 end from dual");
    eq(SqlGuard.trimStatement("create or replace procedure p is begin null; end p;"), "create or replace procedure p is begin null; end p;");
    eq(SqlGuard.trimStatement("CREATE OR REPLACE PACKAGE BODY pk AS END pk;"), "CREATE OR REPLACE PACKAGE BODY pk AS END pk;");
    eq(SqlGuard.trimStatement("/* c */ CREATE TYPE t AS OBJECT (a NUMBER);"), "/* c */ CREATE TYPE t AS OBJECT (a NUMBER);");
    eq(SqlGuard.trimStatement("begin x; end;"), "begin x; end;");
    eq(SqlGuard.trimStatement("CREATE TABLE t (a NUMBER);"), "CREATE TABLE t (a NUMBER)");
    // 변경 판정: 앞 단어 너머
    eq(SqlGuard.isWrite("WITH d AS (SELECT 1 FROM dual) DELETE FROM t WHERE id IN (SELECT * FROM d)"), true);
    eq(SqlGuard.isWrite("WITH d AS (SELECT 1 x FROM dual) SELECT * FROM d"), false);
    eq(SqlGuard.isWrite("select * from t for update"), false);
    eq(SqlGuard.isWrite("EXPLAIN ANALYZE UPDATE t SET a = 1"), true);
    eq(SqlGuard.isWrite("EXPLAIN SELECT 1"), false);
    eq(SqlGuard.isWrite("replace into t values (1)"), true);
    eq(SqlGuard.isWrite("exec p_run"), true);
    eq(SqlGuard.isWrite("call p_run()"), true);
    eq(SqlGuard.isWrite("select '--' a, 'insert' b from dual"), false);
    eq(SqlGuard.isDdl("comment on table t is 'x'"), true);
    eq(SqlGuard.isDdl("insert into t values (1)"), false);
    eq(SqlGuard.isDdl("alter session set nls_date_format = 'YYYY'"), false);
    eq(Drivers.isOlderDriver("PostgreSQL JDBC Driver 42.2.5", Drivers.PG_MIN_DRIVER), true);
    eq(Drivers.isOlderDriver("PostgreSQL JDBC Driver 9.4.1212", Drivers.PG_MIN_DRIVER), true);
    eq(Drivers.isOlderDriver("PostgreSQL JDBC Driver 42.2.10", Drivers.PG_MIN_DRIVER), false);
    eq(Drivers.isOlderDriver("PostgreSQL JDBC Driver 42.7.4", Drivers.PG_MIN_DRIVER), false);
    eq(Drivers.isOlderDriver("알 수 없음", Drivers.PG_MIN_DRIVER), false);
    eq(Drivers.isOlderDriver(null, Drivers.PG_MIN_DRIVER), false);
    eq(SqlGuard.isDdl("create temporary table t (a int)"), false);
    eq(SqlGuard.isDdl("create global temporary table t (a int)"), true);
    eq(SqlGuard.isWrite("select '" + "x".repeat(50_000) + "' from dual"), false);
    eq(SqlGuard.isWrite("select 'a''b', '' from dual -- update"), false);
    // 위험: WHERE 는 괄호 밖만
    eq(SqlGuard.danger("UPDATE t SET a = (SELECT b FROM u WHERE u.id = 1)"), "WHERE 없는 UPDATE");
    eq(SqlGuard.danger("DELETE FROM t WHERE id IN (SELECT id FROM u)"), null);
    eq(SqlGuard.danger("update t set a = 'x--' where id = 1"), null);
    // 변경 판정: PostgreSQL · Oracle 의 그 밖의 변경 문장, JDBC 이스케이프 호출
    for (String w : new String[]{"DO $$ BEGIN NULL; END $$", "copy t from '/tmp/a.csv'", "COPY t TO STDOUT", "refresh materialized view mv",
        "vacuum t", "cluster t using ix", "reindex table t", "lock table t in exclusive mode", "flashback table t to before drop",
        "purge recyclebin", "analyze table t compute statistics", "audit select on t", "noaudit select on t", "{call p(?)}", " {? = call f(?)}"}) {
      eq(SqlGuard.isWrite(w), true);
    }
    eq(SqlGuard.isWrite("select * from docs where body ? 'k'"), false);
    eq(SqlGuard.isWrite("select domain from t"), false);
    // 변경 판정: 괄호 밖 INTO 가 있는 조회
    eq(SqlGuard.isWrite("SELECT * INTO new_t FROM t"), true);
    eq(SqlGuard.isWrite("with d as (select 1 a) select a into t2 from d"), true);
    eq(SqlGuard.isWrite("select a into outfile '/tmp/x' from t"), true);
    eq(SqlGuard.isWrite("select a into @v from t"), false);
    eq(SqlGuard.isWrite("select 'into' a, \"INTO\" from t"), false);
    eq(SqlGuard.isWrite("WITH FUNCTION f RETURN NUMBER IS v NUMBER; BEGIN SELECT 1 INTO v FROM dual; RETURN v; END; SELECT f FROM dual"), false);
    eq(SqlGuard.isWrite("select * from t where id in (select id from u)"), false);
    // 트랜잭션 끝
    eq(SqlGuard.isTxEnd("commit"), true);
    eq(SqlGuard.isTxEnd(" COMMIT WORK;"), true);
    eq(SqlGuard.isTxEnd("rollback"), true);
    eq(SqlGuard.isTxEnd("END"), true);
    eq(SqlGuard.isTxEnd("ROLLBACK TO SAVEPOINT a"), false);
    eq(SqlGuard.isTxEnd("rollback work to a"), false);
    eq(SqlGuard.isTxEnd("COMMIT PREPARED 'x'"), false);
    eq(SqlGuard.isTxEnd("select 1"), false);
    // 한 칸에 문장 여럿
    eq(SqlGuard.hasSeveralStatements("SELECT 1; DELETE FROM T"), true);
    eq(SqlGuard.hasSeveralStatements("SELECT 1;"), false);
    eq(SqlGuard.hasSeveralStatements("SELECT 1; -- 끝"), false);
    eq(SqlGuard.hasSeveralStatements("SELECT a\n\n  , b\n\nFROM t\n\n\nWHERE c = ';'"), false);
    eq(SqlGuard.hasSeveralStatements("UPDATE t SET a = 1\r\n\r\nWHERE id = 1"), false);
    eq(SqlGuard.hasSeveralStatements("BEGIN\n  UPDATE t SET a = 1;\n\n  DELETE FROM u;\nEND;"), false);
    eq(SqlGuard.hasSeveralStatements("DO $$ BEGIN PERFORM 1; END $$;"), false);
    eq(SqlGuard.hasSeveralStatements("UPDATE a SET x = 1 WHERE id = 1;\nUPDATE b SET y = 2 WHERE id = 2"), true);
    eq(SqlGuard.hasSeveralStatements("SELECT 1; # 끝", DbKind.MYSQL), false);
    eq(SqlGuard.hasSeveralStatements("SELECT 1 # it's\n; DELETE FROM t", DbKind.MYSQL), true);
    eq(SqlGuard.hasSeveralStatements("SELECT 1; # 끝", DbKind.ORACLE), true);
    eq(SqlGuard.hasSeveralStatements("WITH FUNCTION f RETURN NUMBER IS BEGIN RETURN 1; END;\nSELECT f FROM dual;", DbKind.ORACLE), false);
    // DROP 대상 이름: 객체 종류 · IF EXISTS 를 건너뛴다
    eq(SqlGuard.table("DROP INDEX ix_a"), "IX_A");
    eq(SqlGuard.table("drop table if exists app.t"), "T");
    eq(SqlGuard.table("DROP MATERIALIZED VIEW mv_sales"), "MV_SALES");
    eq(SqlGuard.table("DROP PACKAGE BODY pk_order"), "PK_ORDER");
    eq(SqlGuard.table("DROP USER scott CASCADE"), "SCOTT");
    eq(SqlGuard.table("DROP INDEX CONCURRENTLY IF EXISTS ix_b"), "IX_B");
    eq(SqlGuard.table("drop t_order"), "T_ORDER");
    eq(SqlGuard.table("truncate table app.orders"), "ORDERS");
    eq(SqlGuard.danger("DROP TABLE IF EXISTS t"), "DROP 문");
    // 드라이버 판
    eq(Drivers.compareVersions("23.10.0.0", "23.9.0.0") > 0, true);
    eq(Drivers.compareVersions("8.0.33", "8.0.33") == 0, true);
    eq(Drivers.compareVersions("42.7.4", "42.7") > 0, true);
    for (String bad : new String[]{"../../evil", "1.0/x", "1..0"}) {
      try {
        Drivers.latestVersion("<release>" + bad + "</release>");
        throw new AssertionError("거절하지 않음: " + bad);
      } catch (java.io.IOException expected) { /* 거절이 맞다 */ }
    }
    eq(Drivers.decodeSettings("<?xml version=\"1.0\" encoding=\"MS949\"?><a>한글</a>".getBytes(java.nio.charset.Charset.forName("MS949"))), "<?xml version=\"1.0\" encoding=\"MS949\"?><a>한글</a>");
    eq(Drivers.decodeSettings("<a>한글</a>".getBytes(java.nio.charset.Charset.forName("MS949"))), "<a>한글</a>");
    eq(Drivers.decodeSettings("<a>한글</a>".getBytes(java.nio.charset.StandardCharsets.UTF_8)), "<a>한글</a>");
    eq(new QueryResult.BinaryValue(12).toString(), "(바이너리 12바이트)");
    System.out.println("CoreCheck 통과");
  }
}
