package ei.db.bench;

import java.util.List;
import java.util.Map;

/**
 * 해외 시간 예제: 지역 사이 변환 · 로그인한 사용자의 국가 시간으로 보기와 저장 · 사용자 타임존 기간 조회.
 * 테이블은 ISSUE(일시는 UTC 로 저장) · USERS(COUNTRY_CD 와, 국가만으로 정할 수 없을 때 쓰는 TIME_ZONE) · COUNTRY(국가마다 COUNTRY_NM 과 대표 TIME_ZONE) 로 통일한다.
 * MySQL 은 CONVERT_TZ 를 쓰므로 MYSQL 에 따로 쓴 글을 둔다.
 * 모든 글은 Oracle 23ai · PostgreSQL 16 · MySQL 8.0 에서 같은 데이터로 실행해 결과를 비교했다.
 */
final class ZoneExamples {
  private ZoneExamples() {}

  private static final String GROUP = "실무 기본 · 해외 시간 / 사용자 타임존";

  private static final String SAME_NO_ZONE =
      """
      SELECT
             u.USER_ID
           , u.USER_NM
           , u.COUNTRY_CD
        FROM USERS u
       WHERE u.TIME_ZONE IS NULL
         AND (u.COUNTRY_CD IS NULL
              OR u.COUNTRY_CD IN ('US', 'CA', 'MX', 'BR', 'RU', 'AU', 'ID', 'KZ', 'MN', 'CL'))
       ORDER BY
             u.USER_ID""";

  static final List<Examples.Example> ALL = List.of(
      new Examples.Example(GROUP, "국가 코드 · 국가 이름 · 타임존 이름 적는 법 (많이 쓰는 나라)", "한국은 KR · Asia/Seoul, 미국 동부는 US · America/New_York 처럼 적습니다. 국가 코드는 두 글자, 타임존 이름은 「대륙/도시」 이고 대소문자까지 그대로 씁니다. 미국 · 캐나다 · 호주 · 러시아는 지역마다 한 줄입니다. 여기 없는 나라는 「쓸 수 있는 타임존 이름 찾기」 로 찾습니다.",
          """
          SELECT 'KR' AS COUNTRY_CD, '한국' AS COUNTRY_NM, 'Asia/Seoul' AS TIME_ZONE FROM DUAL
          UNION ALL SELECT 'JP', '일본', 'Asia/Tokyo' FROM DUAL
          UNION ALL SELECT 'CN', '중국', 'Asia/Shanghai' FROM DUAL
          UNION ALL SELECT 'TW', '대만', 'Asia/Taipei' FROM DUAL
          UNION ALL SELECT 'HK', '홍콩', 'Asia/Hong_Kong' FROM DUAL
          UNION ALL SELECT 'VN', '베트남', 'Asia/Ho_Chi_Minh' FROM DUAL
          UNION ALL SELECT 'TH', '태국', 'Asia/Bangkok' FROM DUAL
          UNION ALL SELECT 'ID', '인도네시아', 'Asia/Jakarta' FROM DUAL
          UNION ALL SELECT 'MY', '말레이시아', 'Asia/Kuala_Lumpur' FROM DUAL
          UNION ALL SELECT 'SG', '싱가포르', 'Asia/Singapore' FROM DUAL
          UNION ALL SELECT 'PH', '필리핀', 'Asia/Manila' FROM DUAL
          UNION ALL SELECT 'IN', '인도', 'Asia/Kolkata' FROM DUAL
          UNION ALL SELECT 'AE', '아랍에미리트', 'Asia/Dubai' FROM DUAL
          UNION ALL SELECT 'SA', '사우디아라비아', 'Asia/Riyadh' FROM DUAL
          UNION ALL SELECT 'TR', '튀르키예', 'Europe/Istanbul' FROM DUAL
          UNION ALL SELECT 'DE', '독일', 'Europe/Berlin' FROM DUAL
          UNION ALL SELECT 'FR', '프랑스', 'Europe/Paris' FROM DUAL
          UNION ALL SELECT 'GB', '영국', 'Europe/London' FROM DUAL
          UNION ALL SELECT 'IT', '이탈리아', 'Europe/Rome' FROM DUAL
          UNION ALL SELECT 'ES', '스페인', 'Europe/Madrid' FROM DUAL
          UNION ALL SELECT 'NL', '네덜란드', 'Europe/Amsterdam' FROM DUAL
          UNION ALL SELECT 'BE', '벨기에', 'Europe/Brussels' FROM DUAL
          UNION ALL SELECT 'CH', '스위스', 'Europe/Zurich' FROM DUAL
          UNION ALL SELECT 'AT', '오스트리아', 'Europe/Vienna' FROM DUAL
          UNION ALL SELECT 'CZ', '체코', 'Europe/Prague' FROM DUAL
          UNION ALL SELECT 'SK', '슬로바키아', 'Europe/Bratislava' FROM DUAL
          UNION ALL SELECT 'PL', '폴란드', 'Europe/Warsaw' FROM DUAL
          UNION ALL SELECT 'HU', '헝가리', 'Europe/Budapest' FROM DUAL
          UNION ALL SELECT 'RO', '루마니아', 'Europe/Bucharest' FROM DUAL
          UNION ALL SELECT 'SE', '스웨덴', 'Europe/Stockholm' FROM DUAL
          UNION ALL SELECT 'RU', '러시아 모스크바', 'Europe/Moscow' FROM DUAL
          UNION ALL SELECT 'RU', '러시아 블라디보스토크', 'Asia/Vladivostok' FROM DUAL
          UNION ALL SELECT 'US', '미국 동부 (뉴욕)', 'America/New_York' FROM DUAL
          UNION ALL SELECT 'US', '미국 중부 (시카고)', 'America/Chicago' FROM DUAL
          UNION ALL SELECT 'US', '미국 산지 (덴버)', 'America/Denver' FROM DUAL
          UNION ALL SELECT 'US', '미국 서부 (로스앤젤레스)', 'America/Los_Angeles' FROM DUAL
          UNION ALL SELECT 'US', '미국 하와이', 'Pacific/Honolulu' FROM DUAL
          UNION ALL SELECT 'CA', '캐나다 동부 (토론토)', 'America/Toronto' FROM DUAL
          UNION ALL SELECT 'CA', '캐나다 서부 (밴쿠버)', 'America/Vancouver' FROM DUAL
          UNION ALL SELECT 'MX', '멕시코', 'America/Mexico_City' FROM DUAL
          UNION ALL SELECT 'BR', '브라질', 'America/Sao_Paulo' FROM DUAL
          UNION ALL SELECT 'AU', '호주 동부 (시드니)', 'Australia/Sydney' FROM DUAL
          UNION ALL SELECT 'AU', '호주 서부 (퍼스)', 'Australia/Perth' FROM DUAL
          UNION ALL SELECT 'NZ', '뉴질랜드', 'Pacific/Auckland' FROM DUAL
          UNION ALL SELECT 'EG', '이집트', 'Africa/Cairo' FROM DUAL
          UNION ALL SELECT 'ZA', '남아프리카공화국', 'Africa/Johannesburg' FROM DUAL""",
          """
          SELECT 'KR' AS COUNTRY_CD, '한국' AS COUNTRY_NM, 'Asia/Seoul' AS TIME_ZONE
          UNION ALL SELECT 'JP', '일본', 'Asia/Tokyo'
          UNION ALL SELECT 'CN', '중국', 'Asia/Shanghai'
          UNION ALL SELECT 'TW', '대만', 'Asia/Taipei'
          UNION ALL SELECT 'HK', '홍콩', 'Asia/Hong_Kong'
          UNION ALL SELECT 'VN', '베트남', 'Asia/Ho_Chi_Minh'
          UNION ALL SELECT 'TH', '태국', 'Asia/Bangkok'
          UNION ALL SELECT 'ID', '인도네시아', 'Asia/Jakarta'
          UNION ALL SELECT 'MY', '말레이시아', 'Asia/Kuala_Lumpur'
          UNION ALL SELECT 'SG', '싱가포르', 'Asia/Singapore'
          UNION ALL SELECT 'PH', '필리핀', 'Asia/Manila'
          UNION ALL SELECT 'IN', '인도', 'Asia/Kolkata'
          UNION ALL SELECT 'AE', '아랍에미리트', 'Asia/Dubai'
          UNION ALL SELECT 'SA', '사우디아라비아', 'Asia/Riyadh'
          UNION ALL SELECT 'TR', '튀르키예', 'Europe/Istanbul'
          UNION ALL SELECT 'DE', '독일', 'Europe/Berlin'
          UNION ALL SELECT 'FR', '프랑스', 'Europe/Paris'
          UNION ALL SELECT 'GB', '영국', 'Europe/London'
          UNION ALL SELECT 'IT', '이탈리아', 'Europe/Rome'
          UNION ALL SELECT 'ES', '스페인', 'Europe/Madrid'
          UNION ALL SELECT 'NL', '네덜란드', 'Europe/Amsterdam'
          UNION ALL SELECT 'BE', '벨기에', 'Europe/Brussels'
          UNION ALL SELECT 'CH', '스위스', 'Europe/Zurich'
          UNION ALL SELECT 'AT', '오스트리아', 'Europe/Vienna'
          UNION ALL SELECT 'CZ', '체코', 'Europe/Prague'
          UNION ALL SELECT 'SK', '슬로바키아', 'Europe/Bratislava'
          UNION ALL SELECT 'PL', '폴란드', 'Europe/Warsaw'
          UNION ALL SELECT 'HU', '헝가리', 'Europe/Budapest'
          UNION ALL SELECT 'RO', '루마니아', 'Europe/Bucharest'
          UNION ALL SELECT 'SE', '스웨덴', 'Europe/Stockholm'
          UNION ALL SELECT 'RU', '러시아 모스크바', 'Europe/Moscow'
          UNION ALL SELECT 'RU', '러시아 블라디보스토크', 'Asia/Vladivostok'
          UNION ALL SELECT 'US', '미국 동부 (뉴욕)', 'America/New_York'
          UNION ALL SELECT 'US', '미국 중부 (시카고)', 'America/Chicago'
          UNION ALL SELECT 'US', '미국 산지 (덴버)', 'America/Denver'
          UNION ALL SELECT 'US', '미국 서부 (로스앤젤레스)', 'America/Los_Angeles'
          UNION ALL SELECT 'US', '미국 하와이', 'Pacific/Honolulu'
          UNION ALL SELECT 'CA', '캐나다 동부 (토론토)', 'America/Toronto'
          UNION ALL SELECT 'CA', '캐나다 서부 (밴쿠버)', 'America/Vancouver'
          UNION ALL SELECT 'MX', '멕시코', 'America/Mexico_City'
          UNION ALL SELECT 'BR', '브라질', 'America/Sao_Paulo'
          UNION ALL SELECT 'AU', '호주 동부 (시드니)', 'Australia/Sydney'
          UNION ALL SELECT 'AU', '호주 서부 (퍼스)', 'Australia/Perth'
          UNION ALL SELECT 'NZ', '뉴질랜드', 'Pacific/Auckland'
          UNION ALL SELECT 'EG', '이집트', 'Africa/Cairo'
          UNION ALL SELECT 'ZA', '남아프리카공화국', 'Africa/Johannesburg'"""),
      new Examples.Example(GROUP, "국가 테이블에 국가 이름과 타임존 넣기 (국가마다 한 줄)", "아래 사용자 국가 시간 예제들이 쓰는 COUNTRY 테이블을 채웁니다. 타임존이 여럿인 나라는 대표 하나만 넣고(미국은 뉴욕), 다른 지역 사용자는 USERS.TIME_ZONE 에 따로 적습니다. 필요 없는 나라는 줄을 지웁니다.",
          """
          INSERT INTO COUNTRY (COUNTRY_CD, COUNTRY_NM, TIME_ZONE)
          SELECT 'KR' AS COUNTRY_CD, '한국' AS COUNTRY_NM, 'Asia/Seoul' AS TIME_ZONE FROM DUAL
          UNION ALL SELECT 'JP', '일본', 'Asia/Tokyo' FROM DUAL
          UNION ALL SELECT 'CN', '중국', 'Asia/Shanghai' FROM DUAL
          UNION ALL SELECT 'TW', '대만', 'Asia/Taipei' FROM DUAL
          UNION ALL SELECT 'HK', '홍콩', 'Asia/Hong_Kong' FROM DUAL
          UNION ALL SELECT 'VN', '베트남', 'Asia/Ho_Chi_Minh' FROM DUAL
          UNION ALL SELECT 'TH', '태국', 'Asia/Bangkok' FROM DUAL
          UNION ALL SELECT 'ID', '인도네시아', 'Asia/Jakarta' FROM DUAL
          UNION ALL SELECT 'MY', '말레이시아', 'Asia/Kuala_Lumpur' FROM DUAL
          UNION ALL SELECT 'SG', '싱가포르', 'Asia/Singapore' FROM DUAL
          UNION ALL SELECT 'PH', '필리핀', 'Asia/Manila' FROM DUAL
          UNION ALL SELECT 'IN', '인도', 'Asia/Kolkata' FROM DUAL
          UNION ALL SELECT 'AE', '아랍에미리트', 'Asia/Dubai' FROM DUAL
          UNION ALL SELECT 'SA', '사우디아라비아', 'Asia/Riyadh' FROM DUAL
          UNION ALL SELECT 'TR', '튀르키예', 'Europe/Istanbul' FROM DUAL
          UNION ALL SELECT 'DE', '독일', 'Europe/Berlin' FROM DUAL
          UNION ALL SELECT 'FR', '프랑스', 'Europe/Paris' FROM DUAL
          UNION ALL SELECT 'GB', '영국', 'Europe/London' FROM DUAL
          UNION ALL SELECT 'IT', '이탈리아', 'Europe/Rome' FROM DUAL
          UNION ALL SELECT 'ES', '스페인', 'Europe/Madrid' FROM DUAL
          UNION ALL SELECT 'NL', '네덜란드', 'Europe/Amsterdam' FROM DUAL
          UNION ALL SELECT 'BE', '벨기에', 'Europe/Brussels' FROM DUAL
          UNION ALL SELECT 'CH', '스위스', 'Europe/Zurich' FROM DUAL
          UNION ALL SELECT 'AT', '오스트리아', 'Europe/Vienna' FROM DUAL
          UNION ALL SELECT 'CZ', '체코', 'Europe/Prague' FROM DUAL
          UNION ALL SELECT 'SK', '슬로바키아', 'Europe/Bratislava' FROM DUAL
          UNION ALL SELECT 'PL', '폴란드', 'Europe/Warsaw' FROM DUAL
          UNION ALL SELECT 'HU', '헝가리', 'Europe/Budapest' FROM DUAL
          UNION ALL SELECT 'RO', '루마니아', 'Europe/Bucharest' FROM DUAL
          UNION ALL SELECT 'SE', '스웨덴', 'Europe/Stockholm' FROM DUAL
          UNION ALL SELECT 'RU', '러시아', 'Europe/Moscow' FROM DUAL
          UNION ALL SELECT 'US', '미국', 'America/New_York' FROM DUAL
          UNION ALL SELECT 'CA', '캐나다', 'America/Toronto' FROM DUAL
          UNION ALL SELECT 'MX', '멕시코', 'America/Mexico_City' FROM DUAL
          UNION ALL SELECT 'BR', '브라질', 'America/Sao_Paulo' FROM DUAL
          UNION ALL SELECT 'AU', '호주', 'Australia/Sydney' FROM DUAL
          UNION ALL SELECT 'NZ', '뉴질랜드', 'Pacific/Auckland' FROM DUAL
          UNION ALL SELECT 'EG', '이집트', 'Africa/Cairo' FROM DUAL
          UNION ALL SELECT 'ZA', '남아프리카공화국', 'Africa/Johannesburg' FROM DUAL""",
          """
          INSERT INTO COUNTRY (COUNTRY_CD, COUNTRY_NM, TIME_ZONE)
          SELECT 'KR' AS COUNTRY_CD, '한국' AS COUNTRY_NM, 'Asia/Seoul' AS TIME_ZONE
          UNION ALL SELECT 'JP', '일본', 'Asia/Tokyo'
          UNION ALL SELECT 'CN', '중국', 'Asia/Shanghai'
          UNION ALL SELECT 'TW', '대만', 'Asia/Taipei'
          UNION ALL SELECT 'HK', '홍콩', 'Asia/Hong_Kong'
          UNION ALL SELECT 'VN', '베트남', 'Asia/Ho_Chi_Minh'
          UNION ALL SELECT 'TH', '태국', 'Asia/Bangkok'
          UNION ALL SELECT 'ID', '인도네시아', 'Asia/Jakarta'
          UNION ALL SELECT 'MY', '말레이시아', 'Asia/Kuala_Lumpur'
          UNION ALL SELECT 'SG', '싱가포르', 'Asia/Singapore'
          UNION ALL SELECT 'PH', '필리핀', 'Asia/Manila'
          UNION ALL SELECT 'IN', '인도', 'Asia/Kolkata'
          UNION ALL SELECT 'AE', '아랍에미리트', 'Asia/Dubai'
          UNION ALL SELECT 'SA', '사우디아라비아', 'Asia/Riyadh'
          UNION ALL SELECT 'TR', '튀르키예', 'Europe/Istanbul'
          UNION ALL SELECT 'DE', '독일', 'Europe/Berlin'
          UNION ALL SELECT 'FR', '프랑스', 'Europe/Paris'
          UNION ALL SELECT 'GB', '영국', 'Europe/London'
          UNION ALL SELECT 'IT', '이탈리아', 'Europe/Rome'
          UNION ALL SELECT 'ES', '스페인', 'Europe/Madrid'
          UNION ALL SELECT 'NL', '네덜란드', 'Europe/Amsterdam'
          UNION ALL SELECT 'BE', '벨기에', 'Europe/Brussels'
          UNION ALL SELECT 'CH', '스위스', 'Europe/Zurich'
          UNION ALL SELECT 'AT', '오스트리아', 'Europe/Vienna'
          UNION ALL SELECT 'CZ', '체코', 'Europe/Prague'
          UNION ALL SELECT 'SK', '슬로바키아', 'Europe/Bratislava'
          UNION ALL SELECT 'PL', '폴란드', 'Europe/Warsaw'
          UNION ALL SELECT 'HU', '헝가리', 'Europe/Budapest'
          UNION ALL SELECT 'RO', '루마니아', 'Europe/Bucharest'
          UNION ALL SELECT 'SE', '스웨덴', 'Europe/Stockholm'
          UNION ALL SELECT 'RU', '러시아', 'Europe/Moscow'
          UNION ALL SELECT 'US', '미국', 'America/New_York'
          UNION ALL SELECT 'CA', '캐나다', 'America/Toronto'
          UNION ALL SELECT 'MX', '멕시코', 'America/Mexico_City'
          UNION ALL SELECT 'BR', '브라질', 'America/Sao_Paulo'
          UNION ALL SELECT 'AU', '호주', 'Australia/Sydney'
          UNION ALL SELECT 'NZ', '뉴질랜드', 'Pacific/Auckland'
          UNION ALL SELECT 'EG', '이집트', 'Africa/Cairo'
          UNION ALL SELECT 'ZA', '남아프리카공화국', 'Africa/Johannesburg'"""),
      new Examples.Example(GROUP, "해외 시간을 한국 시간으로 바꾸기 (지역을 바인드로)", "해외 법인이 보낸 현지 시각(:localDt, 예: 2026-12-20 09:30)을 한국 시간으로 바꿉니다. :zone 은 America/New_York · Europe/Berlin 처럼 타임존 이름이고, 서머타임은 날짜에 맞춰 저절로 계산됩니다.",
          """
          SELECT
                 TO_CHAR(FROM_TZ(TO_TIMESTAMP(:localDt, 'YYYY-MM-DD HH24:MI'), :zone) AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD HH24:MI') AS KST_DT
            FROM DUAL""",
          """
          SELECT
                 TO_CHAR((CAST(:localDt AS TIMESTAMP) AT TIME ZONE :zone) AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD HH24:MI') AS KST_DT"""),
      new Examples.Example(GROUP, "한국 시간을 해외 시간으로 바꾸기 (지역을 바인드로)", "한국 시각(:kstDt, 예: 2026-12-20 09:30)이 :zone 지역에서는 몇 시인지 봅니다.",
          """
          SELECT
                 TO_CHAR(FROM_TZ(TO_TIMESTAMP(:kstDt, 'YYYY-MM-DD HH24:MI'), 'Asia/Seoul') AT TIME ZONE (:zone), 'YYYY-MM-DD HH24:MI') AS LOCAL_DT
            FROM DUAL""",
          """
          SELECT
                 TO_CHAR((CAST(:kstDt AS TIMESTAMP) AT TIME ZONE 'Asia/Seoul') AT TIME ZONE :zone, 'YYYY-MM-DD HH24:MI') AS LOCAL_DT"""),
      new Examples.Example(GROUP, "UTC 로 저장한 일시를 한국 시간으로 보기", "등록일이 UTC 로 저장돼 있을 때 한국 시간으로 보입니다. 'Asia/Seoul' 을 바꾸면 다른 지역 시간이 됩니다.",
          """
          SELECT
                 i.ISSUE_NO
               , i.TITLE
               , TO_CHAR(FROM_TZ(CAST(i.REG_DT AS TIMESTAMP), 'UTC') AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD HH24:MI') AS REG_KST
            FROM ISSUE i
           ORDER BY
                 i.REG_DT DESC""",
          """
          SELECT
                 i.ISSUE_NO
               , i.TITLE
               , TO_CHAR((i.REG_DT AT TIME ZONE 'UTC') AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD HH24:MI') AS REG_KST
            FROM ISSUE i
           ORDER BY
                 i.REG_DT DESC"""),
      new Examples.Example(GROUP, "한국 시간으로 저장한 일시를 해외 시간으로 보기", "등록일이 한국 시간으로 저장돼 있을 때 :zone 지역 시간으로 보입니다.",
          """
          SELECT
                 i.ISSUE_NO
               , i.REG_DT AS REG_KST
               , TO_CHAR(FROM_TZ(CAST(i.REG_DT AS TIMESTAMP), 'Asia/Seoul') AT TIME ZONE (:zone), 'YYYY-MM-DD HH24:MI') AS REG_LOCAL
            FROM ISSUE i""",
          """
          SELECT
                 i.ISSUE_NO
               , i.REG_DT AS REG_KST
               , TO_CHAR((i.REG_DT AT TIME ZONE 'Asia/Seoul') AT TIME ZONE :zone, 'YYYY-MM-DD HH24:MI') AS REG_LOCAL
            FROM ISSUE i"""),
      new Examples.Example(GROUP, "한 일시를 여러 나라 시간으로 나란히 보기", "UTC 로 저장한 등록일을 한국 · 중국 · 인도 · 독일 · 미국 동부 · 미국 서부 시간으로 한 줄에 보입니다. 해외 법인과 같은 이슈를 볼 때 씁니다.",
          """
          SELECT
                 i.ISSUE_NO
               , TO_CHAR(FROM_TZ(CAST(i.REG_DT AS TIMESTAMP), 'UTC') AT TIME ZONE 'Asia/Seoul', 'MM-DD HH24:MI') AS KR_DT
               , TO_CHAR(FROM_TZ(CAST(i.REG_DT AS TIMESTAMP), 'UTC') AT TIME ZONE 'Asia/Shanghai', 'MM-DD HH24:MI') AS CN_DT
               , TO_CHAR(FROM_TZ(CAST(i.REG_DT AS TIMESTAMP), 'UTC') AT TIME ZONE 'Asia/Kolkata', 'MM-DD HH24:MI') AS IN_DT
               , TO_CHAR(FROM_TZ(CAST(i.REG_DT AS TIMESTAMP), 'UTC') AT TIME ZONE 'Europe/Berlin', 'MM-DD HH24:MI') AS DE_DT
               , TO_CHAR(FROM_TZ(CAST(i.REG_DT AS TIMESTAMP), 'UTC') AT TIME ZONE 'America/New_York', 'MM-DD HH24:MI') AS US_EAST_DT
               , TO_CHAR(FROM_TZ(CAST(i.REG_DT AS TIMESTAMP), 'UTC') AT TIME ZONE 'America/Los_Angeles', 'MM-DD HH24:MI') AS US_WEST_DT
            FROM ISSUE i""",
          """
          SELECT
                 i.ISSUE_NO
               , TO_CHAR((i.REG_DT AT TIME ZONE 'UTC') AT TIME ZONE 'Asia/Seoul', 'MM-DD HH24:MI') AS KR_DT
               , TO_CHAR((i.REG_DT AT TIME ZONE 'UTC') AT TIME ZONE 'Asia/Shanghai', 'MM-DD HH24:MI') AS CN_DT
               , TO_CHAR((i.REG_DT AT TIME ZONE 'UTC') AT TIME ZONE 'Asia/Kolkata', 'MM-DD HH24:MI') AS IN_DT
               , TO_CHAR((i.REG_DT AT TIME ZONE 'UTC') AT TIME ZONE 'Europe/Berlin', 'MM-DD HH24:MI') AS DE_DT
               , TO_CHAR((i.REG_DT AT TIME ZONE 'UTC') AT TIME ZONE 'America/New_York', 'MM-DD HH24:MI') AS US_EAST_DT
               , TO_CHAR((i.REG_DT AT TIME ZONE 'UTC') AT TIME ZONE 'America/Los_Angeles', 'MM-DD HH24:MI') AS US_WEST_DT
            FROM ISSUE i"""),
      new Examples.Example(GROUP, "지금 세계 여러 나라는 몇 시인지 보기", "지금 시각을 나라마다 보입니다. 회의 시간을 잡거나 해외 배치 시각을 확인할 때 씁니다.",
          """
          SELECT
                 TO_CHAR(SYSTIMESTAMP AT TIME ZONE 'Asia/Seoul', 'MM-DD HH24:MI') AS KR_DT
               , TO_CHAR(SYSTIMESTAMP AT TIME ZONE 'Asia/Ho_Chi_Minh', 'MM-DD HH24:MI') AS VN_DT
               , TO_CHAR(SYSTIMESTAMP AT TIME ZONE 'Europe/Prague', 'MM-DD HH24:MI') AS CZ_DT
               , TO_CHAR(SYSTIMESTAMP AT TIME ZONE 'Europe/London', 'MM-DD HH24:MI') AS GB_DT
               , TO_CHAR(SYSTIMESTAMP AT TIME ZONE 'America/New_York', 'MM-DD HH24:MI') AS US_EAST_DT
               , TO_CHAR(SYSTIMESTAMP AT TIME ZONE 'America/Sao_Paulo', 'MM-DD HH24:MI') AS BR_DT
            FROM DUAL""",
          """
          SELECT
                 TO_CHAR(NOW() AT TIME ZONE 'Asia/Seoul', 'MM-DD HH24:MI') AS KR_DT
               , TO_CHAR(NOW() AT TIME ZONE 'Asia/Ho_Chi_Minh', 'MM-DD HH24:MI') AS VN_DT
               , TO_CHAR(NOW() AT TIME ZONE 'Europe/Prague', 'MM-DD HH24:MI') AS CZ_DT
               , TO_CHAR(NOW() AT TIME ZONE 'Europe/London', 'MM-DD HH24:MI') AS GB_DT
               , TO_CHAR(NOW() AT TIME ZONE 'America/New_York', 'MM-DD HH24:MI') AS US_EAST_DT
               , TO_CHAR(NOW() AT TIME ZONE 'America/Sao_Paulo', 'MM-DD HH24:MI') AS BR_DT"""),
      new Examples.Example(GROUP, "로그인한 사용자의 타임존 구하기 (계정 타임존 → 국가 → 한국)", "계정에 타임존이 있으면 그것, 없으면 국가의 대표 타임존, 국가도 없으면 한국. 미국 · 호주처럼 타임존이 여럿인 나라는 국가만으로 정할 수 없어 계정에 타임존을 따로 둡니다. COUNTRY 는 국가 코드마다 대표 타임존(TIME_ZONE)를 둔 테이블입니다.",
          """
          SELECT
                 u.USER_ID
               , u.COUNTRY_CD
               , COALESCE(u.TIME_ZONE, c.TIME_ZONE, 'Asia/Seoul') AS TZ
            FROM USERS u
               , COUNTRY c
           WHERE u.USER_ID = :userId
             AND u.COUNTRY_CD = c.COUNTRY_CD(+)""",
          """
          SELECT
                 u.USER_ID
               , u.COUNTRY_CD
               , COALESCE(u.TIME_ZONE, c.TIME_ZONE, 'Asia/Seoul') AS TZ
            FROM USERS u
            LEFT JOIN COUNTRY c
              ON c.COUNTRY_CD = u.COUNTRY_CD
           WHERE u.USER_ID = :userId"""),
      new Examples.Example(GROUP, "로그인한 사용자의 국가 시간으로 목록 보기", "UTC 로 저장한 등록일을 로그인한 사용자(:userId)의 시간으로 보입니다. 누가 보느냐에 따라 같은 이슈가 자기 나라 시간으로 나옵니다.",
          """
          WITH ME AS (
              SELECT
                     COALESCE(u.TIME_ZONE, c.TIME_ZONE, 'Asia/Seoul') AS TZ
                FROM USERS u
                   , COUNTRY c
               WHERE u.USER_ID = :userId
                 AND u.COUNTRY_CD = c.COUNTRY_CD(+)
          )
          SELECT
                 i.ISSUE_NO
               , i.TITLE
               , TO_CHAR(FROM_TZ(CAST(i.REG_DT AS TIMESTAMP), 'UTC') AT TIME ZONE m.TZ, 'YYYY-MM-DD HH24:MI') AS REG_LOCAL
            FROM ISSUE i
               , ME m
           ORDER BY
                 i.REG_DT DESC""",
          """
          WITH ME AS (
              SELECT
                     COALESCE(u.TIME_ZONE, c.TIME_ZONE, 'Asia/Seoul') AS TZ
                FROM USERS u
                LEFT JOIN COUNTRY c
                  ON c.COUNTRY_CD = u.COUNTRY_CD
               WHERE u.USER_ID = :userId
          )
          SELECT
                 i.ISSUE_NO
               , i.TITLE
               , TO_CHAR((i.REG_DT AT TIME ZONE 'UTC') AT TIME ZONE m.TZ, 'YYYY-MM-DD HH24:MI') AS REG_LOCAL
            FROM ISSUE i
           CROSS JOIN ME m
           ORDER BY
                 i.REG_DT DESC"""),
      new Examples.Example(GROUP, "사용자가 자기 나라 시간으로 입력한 일시를 UTC 로 저장하기", "화면에서 받은 사용자 시각(:localDt, 예: 2026-12-20 09:30)을 그 사용자의 타임존으로 읽어 UTC 로 바꿔 저장합니다. 조회할 때 사용자 시간으로 되돌리면 입력한 시각이 그대로 보입니다.",
          """
          UPDATE ISSUE
             SET CLOSE_DT = CAST(FROM_TZ(TO_TIMESTAMP(:localDt, 'YYYY-MM-DD HH24:MI'), (
                  SELECT
                         COALESCE(u.TIME_ZONE, c.TIME_ZONE, 'Asia/Seoul')
                    FROM USERS u
                       , COUNTRY c
                   WHERE u.USER_ID = :userId
                     AND u.COUNTRY_CD = c.COUNTRY_CD(+)
                 )) AT TIME ZONE 'UTC' AS DATE)
           WHERE ISSUE_NO = :issueNo""",
          """
          UPDATE ISSUE
             SET CLOSE_DT = (CAST(:localDt AS TIMESTAMP) AT TIME ZONE (
                  SELECT
                         COALESCE(u.TIME_ZONE, c.TIME_ZONE, 'Asia/Seoul')
                    FROM USERS u
                    LEFT JOIN COUNTRY c
                      ON c.COUNTRY_CD = u.COUNTRY_CD
                   WHERE u.USER_ID = :userId
                 )) AT TIME ZONE 'UTC'
           WHERE ISSUE_NO = :issueNo"""),
      new Examples.Example(GROUP, "사용자가 고른 기간을 사용자 타임존으로 조회하기", "화면에서 고른 :fromDt ~ :toDt(예: 2026-12-01 ~ 2026-12-31)의 0시를 사용자 타임존으로 읽어 UTC 로 바꾼 뒤 비교합니다. 칼럼이 아니라 조건 값을 바꾸므로 REG_DT 인덱스를 탑니다.",
          """
          WITH ME AS (
              SELECT
                     COALESCE(u.TIME_ZONE, c.TIME_ZONE, 'Asia/Seoul') AS TZ
                FROM USERS u
                   , COUNTRY c
               WHERE u.USER_ID = :userId
                 AND u.COUNTRY_CD = c.COUNTRY_CD(+)
          )
          SELECT
                 i.ISSUE_NO
               , i.TITLE
               , i.REG_DT
            FROM ISSUE i
               , ME m
           WHERE i.REG_DT >= CAST(FROM_TZ(TO_TIMESTAMP(:fromDt, 'YYYY-MM-DD'), m.TZ) AT TIME ZONE 'UTC' AS DATE)
             AND i.REG_DT < CAST(FROM_TZ(CAST(TO_DATE(:toDt, 'YYYY-MM-DD') + 1 AS TIMESTAMP), m.TZ) AT TIME ZONE 'UTC' AS DATE)
           ORDER BY
                 i.REG_DT""",
          """
          WITH ME AS (
              SELECT
                     COALESCE(u.TIME_ZONE, c.TIME_ZONE, 'Asia/Seoul') AS TZ
                FROM USERS u
                LEFT JOIN COUNTRY c
                  ON c.COUNTRY_CD = u.COUNTRY_CD
               WHERE u.USER_ID = :userId
          )
          SELECT
                 i.ISSUE_NO
               , i.TITLE
               , i.REG_DT
            FROM ISSUE i
           CROSS JOIN ME m
           WHERE i.REG_DT >= (CAST(:fromDt AS TIMESTAMP) AT TIME ZONE m.TZ) AT TIME ZONE 'UTC'
             AND i.REG_DT < ((CAST(:toDt AS TIMESTAMP) + INTERVAL '1 DAY') AT TIME ZONE m.TZ) AT TIME ZONE 'UTC'
           ORDER BY
                 i.REG_DT"""),
      new Examples.Example(GROUP, "사용자 나라의 오늘 등록한 것만 보기", "「오늘」 은 나라마다 시작하는 때가 다릅니다. 사용자 타임존의 오늘 0시부터 내일 0시 전까지를 UTC 로 바꿔 찾습니다.",
          """
          WITH ME AS (
              SELECT
                     COALESCE(u.TIME_ZONE, c.TIME_ZONE, 'Asia/Seoul') AS TZ
                FROM USERS u
                   , COUNTRY c
               WHERE u.USER_ID = :userId
                 AND u.COUNTRY_CD = c.COUNTRY_CD(+)
          )
          SELECT
                 i.ISSUE_NO
               , i.TITLE
               , i.REG_DT
            FROM ISSUE i
               , ME m
           WHERE i.REG_DT >= CAST(FROM_TZ(CAST(TRUNC(CAST(SYSTIMESTAMP AT TIME ZONE m.TZ AS DATE)) AS TIMESTAMP), m.TZ) AT TIME ZONE 'UTC' AS DATE)
             AND i.REG_DT < CAST(FROM_TZ(CAST(TRUNC(CAST(SYSTIMESTAMP AT TIME ZONE m.TZ AS DATE)) + 1 AS TIMESTAMP), m.TZ) AT TIME ZONE 'UTC' AS DATE)""",
          """
          WITH ME AS (
              SELECT
                     COALESCE(u.TIME_ZONE, c.TIME_ZONE, 'Asia/Seoul') AS TZ
                FROM USERS u
                LEFT JOIN COUNTRY c
                  ON c.COUNTRY_CD = u.COUNTRY_CD
               WHERE u.USER_ID = :userId
          )
          SELECT
                 i.ISSUE_NO
               , i.TITLE
               , i.REG_DT
            FROM ISSUE i
           CROSS JOIN ME m
           WHERE i.REG_DT >= (DATE_TRUNC('DAY', NOW() AT TIME ZONE m.TZ) AT TIME ZONE m.TZ) AT TIME ZONE 'UTC'
             AND i.REG_DT < ((DATE_TRUNC('DAY', NOW() AT TIME ZONE m.TZ) + INTERVAL '1 DAY') AT TIME ZONE m.TZ) AT TIME ZONE 'UTC'"""),
      new Examples.Example(GROUP, "사용자 타임존으로 날짜를 잘라 날짜별 건수 세기", "UTC 그대로 날짜를 자르면 아침 일찍 등록한 것이 전날로 들어갑니다. 사용자 시간으로 바꾼 뒤 날짜를 잘라 셉니다.",
          """
          WITH ME AS (
              SELECT
                     COALESCE(u.TIME_ZONE, c.TIME_ZONE, 'Asia/Seoul') AS TZ
                FROM USERS u
                   , COUNTRY c
               WHERE u.USER_ID = :userId
                 AND u.COUNTRY_CD = c.COUNTRY_CD(+)
          )
          SELECT
                 TO_CHAR(FROM_TZ(CAST(i.REG_DT AS TIMESTAMP), 'UTC') AT TIME ZONE m.TZ, 'YYYY-MM-DD') AS REG_DAY
               , COUNT(*) AS CNT
            FROM ISSUE i
               , ME m
           GROUP BY
                 TO_CHAR(FROM_TZ(CAST(i.REG_DT AS TIMESTAMP), 'UTC') AT TIME ZONE m.TZ, 'YYYY-MM-DD')
           ORDER BY
                 REG_DAY""",
          """
          WITH ME AS (
              SELECT
                     COALESCE(u.TIME_ZONE, c.TIME_ZONE, 'Asia/Seoul') AS TZ
                FROM USERS u
                LEFT JOIN COUNTRY c
                  ON c.COUNTRY_CD = u.COUNTRY_CD
               WHERE u.USER_ID = :userId
          )
          SELECT
                 TO_CHAR((i.REG_DT AT TIME ZONE 'UTC') AT TIME ZONE m.TZ, 'YYYY-MM-DD') AS REG_DAY
               , COUNT(*) AS CNT
            FROM ISSUE i
           CROSS JOIN ME m
           GROUP BY
                 TO_CHAR((i.REG_DT AT TIME ZONE 'UTC') AT TIME ZONE m.TZ, 'YYYY-MM-DD')
           ORDER BY
                 REG_DAY"""),
      new Examples.Example(GROUP, "줄마다 담당자 나라의 시간으로 보기", "보는 사람이 아니라 줄마다 담당자의 국가 시간으로 등록 시각을 보입니다. 담당자가 없는 이슈는 한국 시간으로 나옵니다.",
          """
          SELECT
                 i.ISSUE_NO
               , u.USER_NM
               , u.COUNTRY_CD
               , TO_CHAR(FROM_TZ(CAST(i.REG_DT AS TIMESTAMP), 'UTC') AT TIME ZONE COALESCE(u.TIME_ZONE, c.TIME_ZONE, 'Asia/Seoul'), 'YYYY-MM-DD HH24:MI') AS OWNER_LOCAL
            FROM ISSUE i
               , USERS u
               , COUNTRY c
           WHERE i.OWNER_ID = u.USER_ID(+)
             AND u.COUNTRY_CD = c.COUNTRY_CD(+)""",
          """
          SELECT
                 i.ISSUE_NO
               , u.USER_NM
               , u.COUNTRY_CD
               , TO_CHAR((i.REG_DT AT TIME ZONE 'UTC') AT TIME ZONE COALESCE(u.TIME_ZONE, c.TIME_ZONE, 'Asia/Seoul'), 'YYYY-MM-DD HH24:MI') AS OWNER_LOCAL
            FROM ISSUE i
            LEFT JOIN USERS u
              ON u.USER_ID = i.OWNER_ID
            LEFT JOIN COUNTRY c
              ON c.COUNTRY_CD = u.COUNTRY_CD"""),
      new Examples.Example(GROUP, "국가만으로 시간을 정할 수 없는 사용자 찾기 (타임존이 여럿인 나라)", "계정에 타임존이 비었는데 국가도 없거나, 미국 · 캐나다 · 브라질 · 러시아 · 호주처럼 타임존이 여럿인 나라의 사용자. 이 사용자에게 타임존을 고르게 하면 됩니다.",
          SAME_NO_ZONE,
          SAME_NO_ZONE),
      new Examples.Example(GROUP, "서머타임 때문에 시차가 달라지는 것 확인", "같은 뉴욕 아침 9시가 겨울에는 한국 23시, 여름에는 22시입니다. 「- 14시간」 처럼 숫자로 빼면 여름에 한 시간씩 틀립니다.",
          """
          SELECT
                 TO_CHAR(FROM_TZ(TO_TIMESTAMP('2026-01-15 09:00', 'YYYY-MM-DD HH24:MI'), 'America/New_York') AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD HH24:MI') AS WINTER_KST
               , TO_CHAR(FROM_TZ(TO_TIMESTAMP('2026-07-15 09:00', 'YYYY-MM-DD HH24:MI'), 'America/New_York') AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD HH24:MI') AS SUMMER_KST
            FROM DUAL""",
          """
          SELECT
                 TO_CHAR((TIMESTAMP '2026-01-15 09:00' AT TIME ZONE 'America/New_York') AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD HH24:MI') AS WINTER_KST
               , TO_CHAR((TIMESTAMP '2026-07-15 09:00' AT TIME ZONE 'America/New_York') AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD HH24:MI') AS SUMMER_KST"""),
      new Examples.Example(GROUP, "한국과 몇 시간 차이인지 보기 (지금 기준)", "지금 :zone 지역이 한국보다 몇 시간 빠르거나 늦은지 봅니다. 늦으면 음수이고, 서머타임 중이면 그만큼 반영됩니다.",
          """
          SELECT
                 ROUND((CAST(SYSTIMESTAMP AT TIME ZONE (:zone) AS DATE) - CAST(SYSTIMESTAMP AT TIME ZONE 'Asia/Seoul' AS DATE)) * 24, 2) AS DIFF_HOURS
            FROM DUAL""",
          """
          SELECT
                 ROUND(EXTRACT(EPOCH FROM (NOW() AT TIME ZONE :zone) - (NOW() AT TIME ZONE 'Asia/Seoul')) / 3600, 2) AS DIFF_HOURS"""),
      new Examples.Example(GROUP, "쓸 수 있는 타임존 이름 찾기 (전 세계 목록)", "도시 이름으로 타임존 이름을 찾습니다(:city 에 new_york · berlin · prague 처럼 영어로). 비우면 전 세계 목록이 나옵니다. MySQL 은 타임존 테이블이 비어 있으면 0건이고, 이때 CONVERT_TZ 도 NULL 을 돌려줍니다.",
          """
          SELECT DISTINCT
                 t.TZNAME AS TZ
            FROM V$TIMEZONE_NAMES t
           WHERE t.TZNAME LIKE '%/%'
             AND (:city IS NULL OR LOWER(t.TZNAME) LIKE '%' || LOWER(:city) || '%')
           ORDER BY
                 TZ""",
          """
          SELECT
                 t.NAME AS TZ
            FROM PG_TIMEZONE_NAMES t
           WHERE t.NAME LIKE '%/%'
             AND t.NAME NOT LIKE 'posix/%'
             AND t.NAME NOT LIKE 'right/%'
             AND (CAST(:city AS TEXT) IS NULL OR LOWER(t.NAME) LIKE '%' || LOWER(:city) || '%')
           ORDER BY
                 TZ"""));

  /** MySQL 글(제목 → SQL). 없는 제목은 PostgreSQL 글을 바꾼다. */
  static final Map<String, String> MYSQL = Map.ofEntries(
      Map.entry("해외 시간을 한국 시간으로 바꾸기 (지역을 바인드로)",
          """
          SELECT
                 DATE_FORMAT(CONVERT_TZ(:localDt, :zone, 'Asia/Seoul'), '%Y-%m-%d %H:%i') AS KST_DT"""),
      Map.entry("한국 시간을 해외 시간으로 바꾸기 (지역을 바인드로)",
          """
          SELECT
                 DATE_FORMAT(CONVERT_TZ(:kstDt, 'Asia/Seoul', :zone), '%Y-%m-%d %H:%i') AS LOCAL_DT"""),
      Map.entry("UTC 로 저장한 일시를 한국 시간으로 보기",
          """
          SELECT
                 i.ISSUE_NO
               , i.TITLE
               , DATE_FORMAT(CONVERT_TZ(i.REG_DT, 'UTC', 'Asia/Seoul'), '%Y-%m-%d %H:%i') AS REG_KST
            FROM ISSUE i
           ORDER BY
                 i.REG_DT DESC"""),
      Map.entry("한국 시간으로 저장한 일시를 해외 시간으로 보기",
          """
          SELECT
                 i.ISSUE_NO
               , i.REG_DT AS REG_KST
               , DATE_FORMAT(CONVERT_TZ(i.REG_DT, 'Asia/Seoul', :zone), '%Y-%m-%d %H:%i') AS REG_LOCAL
            FROM ISSUE i"""),
      Map.entry("한 일시를 여러 나라 시간으로 나란히 보기",
          """
          SELECT
                 i.ISSUE_NO
               , DATE_FORMAT(CONVERT_TZ(i.REG_DT, 'UTC', 'Asia/Seoul'), '%m-%d %H:%i') AS KR_DT
               , DATE_FORMAT(CONVERT_TZ(i.REG_DT, 'UTC', 'Asia/Shanghai'), '%m-%d %H:%i') AS CN_DT
               , DATE_FORMAT(CONVERT_TZ(i.REG_DT, 'UTC', 'Asia/Kolkata'), '%m-%d %H:%i') AS IN_DT
               , DATE_FORMAT(CONVERT_TZ(i.REG_DT, 'UTC', 'Europe/Berlin'), '%m-%d %H:%i') AS DE_DT
               , DATE_FORMAT(CONVERT_TZ(i.REG_DT, 'UTC', 'America/New_York'), '%m-%d %H:%i') AS US_EAST_DT
               , DATE_FORMAT(CONVERT_TZ(i.REG_DT, 'UTC', 'America/Los_Angeles'), '%m-%d %H:%i') AS US_WEST_DT
            FROM ISSUE i"""),
      Map.entry("지금 세계 여러 나라는 몇 시인지 보기",
          """
          SELECT
                 DATE_FORMAT(CONVERT_TZ(UTC_TIMESTAMP(), 'UTC', 'Asia/Seoul'), '%m-%d %H:%i') AS KR_DT
               , DATE_FORMAT(CONVERT_TZ(UTC_TIMESTAMP(), 'UTC', 'Asia/Ho_Chi_Minh'), '%m-%d %H:%i') AS VN_DT
               , DATE_FORMAT(CONVERT_TZ(UTC_TIMESTAMP(), 'UTC', 'Europe/Prague'), '%m-%d %H:%i') AS CZ_DT
               , DATE_FORMAT(CONVERT_TZ(UTC_TIMESTAMP(), 'UTC', 'Europe/London'), '%m-%d %H:%i') AS GB_DT
               , DATE_FORMAT(CONVERT_TZ(UTC_TIMESTAMP(), 'UTC', 'America/New_York'), '%m-%d %H:%i') AS US_EAST_DT
               , DATE_FORMAT(CONVERT_TZ(UTC_TIMESTAMP(), 'UTC', 'America/Sao_Paulo'), '%m-%d %H:%i') AS BR_DT"""),
      Map.entry("로그인한 사용자의 국가 시간으로 목록 보기",
          """
          WITH ME AS (
              SELECT
                     COALESCE(u.TIME_ZONE, c.TIME_ZONE, 'Asia/Seoul') AS TZ
                FROM USERS u
                LEFT JOIN COUNTRY c
                  ON c.COUNTRY_CD = u.COUNTRY_CD
               WHERE u.USER_ID = :userId
          )
          SELECT
                 i.ISSUE_NO
               , i.TITLE
               , DATE_FORMAT(CONVERT_TZ(i.REG_DT, 'UTC', m.TZ), '%Y-%m-%d %H:%i') AS REG_LOCAL
            FROM ISSUE i
           CROSS JOIN ME m
           ORDER BY
                 i.REG_DT DESC"""),
      Map.entry("사용자가 자기 나라 시간으로 입력한 일시를 UTC 로 저장하기",
          """
          UPDATE ISSUE
             SET CLOSE_DT = CONVERT_TZ(:localDt, (
                  SELECT
                         COALESCE(u.TIME_ZONE, c.TIME_ZONE, 'Asia/Seoul')
                    FROM USERS u
                    LEFT JOIN COUNTRY c
                      ON c.COUNTRY_CD = u.COUNTRY_CD
                   WHERE u.USER_ID = :userId
                 ), 'UTC')
           WHERE ISSUE_NO = :issueNo"""),
      Map.entry("사용자가 고른 기간을 사용자 타임존으로 조회하기",
          """
          WITH ME AS (
              SELECT
                     COALESCE(u.TIME_ZONE, c.TIME_ZONE, 'Asia/Seoul') AS TZ
                FROM USERS u
                LEFT JOIN COUNTRY c
                  ON c.COUNTRY_CD = u.COUNTRY_CD
               WHERE u.USER_ID = :userId
          )
          SELECT
                 i.ISSUE_NO
               , i.TITLE
               , i.REG_DT
            FROM ISSUE i
           CROSS JOIN ME m
           WHERE i.REG_DT >= CONVERT_TZ(:fromDt, m.TZ, 'UTC')
             AND i.REG_DT < CONVERT_TZ(DATE_ADD(:toDt, INTERVAL 1 DAY), m.TZ, 'UTC')
           ORDER BY
                 i.REG_DT"""),
      Map.entry("사용자 나라의 오늘 등록한 것만 보기",
          """
          WITH ME AS (
              SELECT
                     COALESCE(u.TIME_ZONE, c.TIME_ZONE, 'Asia/Seoul') AS TZ
                FROM USERS u
                LEFT JOIN COUNTRY c
                  ON c.COUNTRY_CD = u.COUNTRY_CD
               WHERE u.USER_ID = :userId
          )
          SELECT
                 i.ISSUE_NO
               , i.TITLE
               , i.REG_DT
            FROM ISSUE i
           CROSS JOIN ME m
           WHERE i.REG_DT >= CONVERT_TZ(DATE(CONVERT_TZ(UTC_TIMESTAMP(), 'UTC', m.TZ)), m.TZ, 'UTC')
             AND i.REG_DT < CONVERT_TZ(DATE_ADD(DATE(CONVERT_TZ(UTC_TIMESTAMP(), 'UTC', m.TZ)), INTERVAL 1 DAY), m.TZ, 'UTC')"""),
      Map.entry("사용자 타임존으로 날짜를 잘라 날짜별 건수 세기",
          """
          WITH ME AS (
              SELECT
                     COALESCE(u.TIME_ZONE, c.TIME_ZONE, 'Asia/Seoul') AS TZ
                FROM USERS u
                LEFT JOIN COUNTRY c
                  ON c.COUNTRY_CD = u.COUNTRY_CD
               WHERE u.USER_ID = :userId
          )
          SELECT
                 DATE_FORMAT(CONVERT_TZ(i.REG_DT, 'UTC', m.TZ), '%Y-%m-%d') AS REG_DAY
               , COUNT(*) AS CNT
            FROM ISSUE i
           CROSS JOIN ME m
           GROUP BY
                 DATE_FORMAT(CONVERT_TZ(i.REG_DT, 'UTC', m.TZ), '%Y-%m-%d')
           ORDER BY
                 REG_DAY"""),
      Map.entry("줄마다 담당자 나라의 시간으로 보기",
          """
          SELECT
                 i.ISSUE_NO
               , u.USER_NM
               , u.COUNTRY_CD
               , DATE_FORMAT(CONVERT_TZ(i.REG_DT, 'UTC', COALESCE(u.TIME_ZONE, c.TIME_ZONE, 'Asia/Seoul')), '%Y-%m-%d %H:%i') AS OWNER_LOCAL
            FROM ISSUE i
            LEFT JOIN USERS u
              ON u.USER_ID = i.OWNER_ID
            LEFT JOIN COUNTRY c
              ON c.COUNTRY_CD = u.COUNTRY_CD"""),
      Map.entry("서머타임 때문에 시차가 달라지는 것 확인",
          """
          SELECT
                 DATE_FORMAT(CONVERT_TZ('2026-01-15 09:00', 'America/New_York', 'Asia/Seoul'), '%Y-%m-%d %H:%i') AS WINTER_KST
               , DATE_FORMAT(CONVERT_TZ('2026-07-15 09:00', 'America/New_York', 'Asia/Seoul'), '%Y-%m-%d %H:%i') AS SUMMER_KST"""),
      Map.entry("한국과 몇 시간 차이인지 보기 (지금 기준)",
          """
          SELECT
                 ROUND(TIMESTAMPDIFF(MINUTE, CONVERT_TZ(UTC_TIMESTAMP(), 'UTC', 'Asia/Seoul'), CONVERT_TZ(UTC_TIMESTAMP(), 'UTC', :zone)) / 60, 2) AS DIFF_HOURS"""),
      Map.entry("쓸 수 있는 타임존 이름 찾기 (전 세계 목록)",
          """
          SELECT
                 t.NAME AS TZ
            FROM mysql.time_zone_name t
           WHERE t.NAME LIKE '%/%'
             AND t.NAME NOT LIKE 'posix/%'
             AND t.NAME NOT LIKE 'right/%'
             AND (:city IS NULL OR LOWER(t.NAME) LIKE CONCAT('%', LOWER(:city), '%'))
           ORDER BY
                 TZ"""));
}
