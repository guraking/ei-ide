package ei.db.ai;

import ei.db.DbKind;
import ei.db.SqlGuard;
import ei.db.console.SqlSplitter;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 「AI 대화」 의 질문 · 답에서 DB 에 걸리는 것을 가린다. IntelliJ 클래스를 쓰지 않는다. */
public final class AiSql {
  private AiSql() {}

  /** 테이블 · 쿼리 이야기로 보는 말과, TB_ORDER 처럼 적은 이름. */
  private static final Pattern ABOUT_DB = Pattern.compile(
    "쿼리|테이블|칼럼|컬럼|디비|데이터|조인|조회|집계|통계|건수|매퍼|프로시저|인덱스|뽑아"
    + "|(?<![A-Za-z0-9_])(?i:DB|SQL|SELECT|JOIN|MAPPER|MYBATIS|PK|FK|QUERY|TABLE)(?![A-Za-z0-9_])"
    + "|(?<![A-Za-z0-9_])[A-Z][A-Z0-9]*_[A-Z0-9_]+");
  private static final Pattern READ_HEAD = Pattern.compile("^(?:SELECT|WITH)\\b");
  /** 행을 잠그는 조회. */
  private static final Pattern LOCKS = Pattern.compile("\\bFOR\\s+(?:NO\\s+KEY\\s+)?(?:UPDATE|SHARE|KEY\\s+SHARE)\\b|\\bLOCK\\s+IN\\s+SHARE\\b");
  /** MyBatis 동적 태그: 그대로는 실행할 수 없다. */
  private static final Pattern TAG = Pattern.compile("</?(?:if|where|set|foreach|choose|when|otherwise|trim|include|bind|select)\\b|<!\\[CDATA\\[", Pattern.CASE_INSENSITIVE);

  /** 그 DB 에 없는 함수 이름. */
  private static final Map<DbKind, Set<String>> ABSENT = Map.of(
    DbKind.ORACLE, Set.of("DATEDIFF", "TIMESTAMPDIFF", "DATE_FORMAT", "DATE_ADD", "DATE_SUB", "STR_TO_DATE", "NOW", "CURDATE", "GETDATE", "DATEADD", "IFNULL", "ISNULL", "GROUP_CONCAT", "STRING_AGG", "CONCAT_WS"),
    DbKind.MYSQL, Set.of("NVL2", "DECODE", "TO_CHAR", "TO_DATE", "TO_NUMBER", "ADD_MONTHS", "MONTHS_BETWEEN", "LISTAGG", "STRING_AGG", "TRUNC", "GETDATE", "DATEADD"),
    DbKind.POSTGRES, Set.of("NVL", "NVL2", "IFNULL", "ISNULL", "DECODE", "DATEDIFF", "TIMESTAMPDIFF", "DATE_FORMAT", "ADD_MONTHS", "MONTHS_BETWEEN", "LISTAGG", "GROUP_CONCAT", "GETDATE", "DATEADD"));
  private static final Pattern CALL = Pattern.compile("(?<![\\w$#.])([A-Za-z_]\\w*)\\s*\\(");
  private static final Pattern ORACLE_ONLY = Pattern.compile("(?i)\\b(?:SYSDATE(?!\\s*\\()|ROWNUM|NVL|VARCHAR2|LISTAGG|CONNECT\\s+BY)\\b|\\(\\+\\)");

  /** 고친 매퍼가 새로 부르는, 그 DB 에 없는 함수들. kind 가 null 이면 Oracle 에만 있는 말이 있을 때 Oracle 로 본다. */
  public static List<String> foreign(String before, String after, DbKind kind) {
    if (kind == null && ORACLE_ONLY.matcher(after).find()) kind = DbKind.ORACLE;
    if (kind == null) return List.of();
    Set<String> had = calls(before);
    List<String> out = new ArrayList<>();
    for (String name : calls(after)) if (!had.contains(name) && ABSENT.get(kind).contains(name)) out.add(name);
    return out;
  }

  private static Set<String> calls(String text) {
    Set<String> out = new LinkedHashSet<>();
    Matcher m = CALL.matcher(text);
    while (m.find()) out.add(m.group(1).toUpperCase(Locale.ROOT));
    return out;
  }

  public static boolean aboutDb(String question) { return ABOUT_DB.matcher(question).find(); }

  /** 코드의 문장들. 모두 데이터를 바꾸지도 잠그지도 않는 조회일 때만이고, 하나라도 아니면 빈 목록. */
  public static List<String> selects(String code) {
    if (TAG.matcher(code).find()) return List.of();
    List<String> out = new ArrayList<>();
    for (SqlSplitter.Stmt s : SqlSplitter.split(code)) {
      if (SqlGuard.normalize(s.text()).isEmpty()) continue;
      if (!isRead(s.text())) return List.of();
      out.add(s.text());
    }
    return out;
  }

  /** 데이터를 바꾸지도 잠그지도 않는 조회 문장인지. */
  public static boolean isRead(String sql) {
    String bare = SqlGuard.normalize(sql);
    return READ_HEAD.matcher(bare).find() && !LOCKS.matcher(bare).find() && !SqlGuard.isWrite(sql);
  }
}
