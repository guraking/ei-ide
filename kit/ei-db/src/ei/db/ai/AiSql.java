package ei.db.ai;

import ei.db.SqlGuard;
import ei.db.console.SqlSplitter;

import java.util.ArrayList;
import java.util.List;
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
