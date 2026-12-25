package ei.db.ai;

import java.util.List;

/** AiSql 점검. */
public final class AiSqlCheck {
  public static void main(String[] args) {
    for (String yes : List.of("거래처 테이블에서 뽑아줘", "이 쿼리 느린데", "DB에서 읽어와", "tb 말고 TB_ORDER 로", "select 문 만들어줘", "건수가 안 맞아")) eq(AiSql.aboutDb(yes), true);
    for (String no : List.of("이 버튼 색 바꿔줘", "stream 을 for 로", "feedback 문구", "selected 값")) eq(AiSql.aboutDb(no), false);

    eq(AiSql.selects("SELECT 1 FROM DUAL;").size(), 1);
    eq(AiSql.selects("-- 목록\nSELECT A FROM T;\n\n/* 건수 */\nWITH X AS (SELECT 1 FROM T) SELECT COUNT(*) FROM X").size(), 2);
    eq(AiSql.selects("SELECT 'DELETE ; FOR UPDATE' AS A FROM T").size(), 1);
    eq(AiSql.selects("SELECT UPDATE_DT FROM T WHERE NM = :nm").size(), 1);
    for (String no : List.of("", "-- 없음", "UPDATE T SET A = 1", "SELECT 1 FROM T; DELETE FROM T;", "DELETE FROM T", "SELECT A FROM T FOR UPDATE", "SELECT A FROM T FOR NO KEY UPDATE",
                             "SELECT * INTO N FROM T", "WITH X AS (DELETE FROM T RETURNING *) SELECT * FROM X", "CALL P()", "BEGIN P; END;", "CREATE TABLE A AS SELECT 1 FROM T",
                             "SELECT A FROM T <where><if test=\"a != null\">AND A = #{a}</if></where>", "<select id=\"a\">SELECT 1</select>", "MERGE INTO T USING DUAL ON (1=1) WHEN MATCHED THEN UPDATE SET A=1",
                             "const a = 1;")) eq(AiSql.selects(no), List.of());
    // 문장 하나로 보는 판정은 빈 줄이 있어도 하나다
    eq(AiSql.isRead("SELECT A\n\n FROM T"), true);
    eq(AiSql.isRead("SELECT A FROM T\n\n FOR UPDATE"), false);
    // 고친 매퍼가 새로 부르는, 그 DB 에 없는 함수
    eq(AiSql.foreign("SELECT NOW() FROM T", "SELECT NOW(), DATEDIFF(SYSDATE, a.D), MY_F(a.X) FROM T a", ei.db.DbKind.ORACLE), List.of("DATEDIFF"));
    eq(AiSql.foreign("", "SELECT datediff(SYSDATE, a.D) FROM T a", null), List.of("DATEDIFF"));
    eq(AiSql.foreign("", "SELECT DATEDIFF(SYSDATE(), a.D) FROM T a", null), List.of());
    eq(AiSql.foreign("", "SELECT NVL(a.D, 1) FROM T a", ei.db.DbKind.ORACLE), List.of());
    System.out.println("AiSqlCheck 통과");
  }

  private static void eq(Object now, Object want) {
    if (!now.equals(want)) throw new AssertionError(now + " ≠ " + want);
  }
}
