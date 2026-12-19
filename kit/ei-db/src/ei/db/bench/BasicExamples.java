package ei.db.bench;

import java.util.List;
import java.util.Map;

/**
 * 예제 모음의 맨 앞에 오는 기본 예제. 「기본 · …」 은 SQL 문법을 하나씩(예제 하나에 한 가지, 몇 줄), 「실무 기본 · …」 은 화면 개발에서
 * 날마다 쓰는 쿼리를 변수 케이스별로 따로 둔다(검색어가 있을 때만 · 기간 시작만/끝만 · 등록과 수정 · 그리드 C/U/D 등).
 * 테이블은 PART(부품) · VENDOR(협력사) · PO / PO_LINE(발주) · APPROVAL(결재) · ISSUE(이슈) · COMMON_CODE(공통코드) · USERS · DEPT · BOM · ATTACH · PART_HIST 로 통일한다.
 * Oracle 글은 19c 에서 도는 문법만 쓴다(FROM 없는 SELECT · GROUP BY 별칭 금지). MySQL 은 MYSQL 에 따로 쓴 글, 없으면 PostgreSQL 글을 바꾼 것.
 * 모든 글은 Oracle 23ai · PostgreSQL 16 · MySQL 8.0 에서 같은 데이터로 실행해 결과를 비교했다.
 */
final class BasicExamples {
  private BasicExamples() {}

  private static final String G01 = "기본 · SELECT / WHERE";
  private static final String G02 = "기본 · 정렬 / 건수 제한";
  private static final String G03 = "기본 · 집계 / GROUP BY";
  private static final String G04 = "기본 · 조인";
  private static final String G05 = "기본 · 서브쿼리 / EXISTS";
  private static final String G06 = "기본 · CASE / NULL";
  private static final String G07 = "기본 · 날짜";
  private static final String G08 = "기본 · 문자 / 숫자";
  private static final String G09 = "기본 · UNION / MINUS";
  private static final String G10 = "기본 · INSERT / UPDATE / DELETE / MERGE";
  private static final String G11 = "실무 기본 · 조회 조건";
  private static final String G12 = "실무 기본 · 날짜 조건";
  private static final String G13 = "실무 기본 · 목록 화면";
  private static final String G14 = "실무 기본 · 상세 / 팝업 / 콤보";
  private static final String G15 = "실무 기본 · 저장";
  private static final String G16 = "실무 기본 · 코드 / 이름 / 표시";
  private static final String G17 = "실무 기본 · 건수 / 합계 / 현황";
  private static final String G18 = "실무 기본 · 데이터 점검";

  static final List<Examples.Example> ALL = List.of(
      same(G01, "부품 테이블 전체 조회 (SELECT *)", "테이블의 모든 줄 · 모든 칼럼을 봅니다. PART 를 보고 싶은 테이블 이름으로 바꾸면 됩니다.",
          """
          SELECT
                 *
            FROM PART"""),
      same(G01, "필요한 칼럼만 골라 보기", "SELECT 뒤에 볼 칼럼만 쉼표로 나열합니다. 칼럼 이름을 바꿔 쓰세요.",
          """
          SELECT
                 PART_NO
               , PART_NM
               , UNIT_PRICE
            FROM PART"""),
      same(G01, "테이블에 별칭 붙여 쓰기 (PART p)", "테이블 이름 뒤에 짧은 별칭(p)을 붙이고 칼럼 앞에 p. 를 답니다. 조인할 때 어느 테이블 칼럼인지 헷갈리지 않습니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.CAR_TYPE
            FROM PART p"""),
      same(G01, "칼럼 이름 바꿔 보기 (AS 별칭)", "결과에 보이는 칼럼 이름을 AS 뒤 이름으로 바꿉니다. 화면 · DTO 의 필드 이름에 맞출 때 씁니다.",
          """
          SELECT
                 p.PART_NO AS ITEM_NO
               , p.PART_NM AS ITEM_NAME
               , p.UNIT_PRICE AS PRICE
            FROM PART p"""),
      same(G01, "칼럼 이름을 한글로 보기 (\"부품 번호\")", "별칭에 한글 · 공백을 쓰려면 큰따옴표로 감쌉니다(MySQL 은 백틱). 엑셀로 내려받을 때 편합니다.",
          """
          SELECT
                 p.PART_NO AS "부품 번호"
               , p.PART_NM AS "부품 이름"
               , p.UNIT_PRICE AS "단가"
            FROM PART p"""),
      same(G01, "값이 같은 것만 (=)", "차종이 NX4 인 부품만 봅니다. 문자열은 작은따옴표로 감쌉니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.CAR_TYPE
            FROM PART p
           WHERE p.CAR_TYPE = 'NX4'"""),
      same(G01, "값이 다른 것만 (<>)", "상태가 양산(MP)이 아닌 부품. 값이 NULL 인 줄은 <> 로 나오지 않습니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.STATUS
            FROM PART p
           WHERE p.STATUS <> 'MP'"""),
      same(G01, "숫자가 큰 것 · 작은 것 (> >= < <=)", "단가가 10만 원 이상인 부품. >= 를 > · < · <= 로 바꿔 씁니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.UNIT_PRICE
            FROM PART p
           WHERE p.UNIT_PRICE >= 100000"""),
      same(G01, "조건 두 개가 모두 맞는 것 (AND)", "차종이 NX4 이고 상태가 양산인 부품. 조건을 더하려면 AND 줄을 늘립니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
            FROM PART p
           WHERE p.CAR_TYPE = 'NX4'
             AND p.STATUS = 'MP'"""),
      same(G01, "조건 중 하나만 맞아도 되는 것 (OR)", "부품 유형이 사출이거나 프레스인 부품.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.PART_TYPE
            FROM PART p
           WHERE p.PART_TYPE = 'INJ'
              OR p.PART_TYPE = 'PRESS'"""),
      same(G01, "AND 와 OR 를 섞을 때는 괄호", "OR 조건을 괄호로 감싸지 않으면 AND 가 먼저 계산되어 다른 차종까지 나옵니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.PART_TYPE
            FROM PART p
           WHERE p.CAR_TYPE = 'CN7'
             AND (p.PART_TYPE = 'INJ' OR p.PART_TYPE = 'PRESS')"""),
      same(G01, "차종이 여러 값 중 하나인 것 (IN)", "OR 를 여러 번 쓰는 대신 IN 에 값을 나열합니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.CAR_TYPE
            FROM PART p
           WHERE p.CAR_TYPE IN ('NX4', 'DN8')"""),
      same(G01, "여러 값을 뺀 나머지 (NOT IN)", "상태가 단종 · 개발 중이 아닌 부품. 상태가 NULL 인 줄은 나오지 않습니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.STATUS
            FROM PART p
           WHERE p.STATUS NOT IN ('EOP', 'DEV')"""),
      same(G01, "단가가 범위 안인 것 (BETWEEN)", "1만 원 이상 5만 원 이하. BETWEEN 은 양 끝 값을 포함합니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.UNIT_PRICE
            FROM PART p
           WHERE p.UNIT_PRICE BETWEEN 10000 AND 50000"""),
      same(G01, "단가가 범위 밖인 것 (NOT BETWEEN)", "1만 원 미만이거나 5만 원 초과인 부품. 단가가 NULL 인 줄은 나오지 않습니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.UNIT_PRICE
            FROM PART p
           WHERE p.UNIT_PRICE NOT BETWEEN 10000 AND 50000"""),
      same(G01, "앞부분이 같은 것 (LIKE '휠%')", "품명이 「휠」로 시작하는 부품. 앞부분 일치는 인덱스를 탑니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
            FROM PART p
           WHERE p.PART_NM LIKE '휠%'"""),
      same(G01, "끝부분이 같은 것 (LIKE '%커버')", "품명이 「커버」로 끝나는 부품.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
            FROM PART p
           WHERE p.PART_NM LIKE '%커버'"""),
      same(G01, "중간에 들어 있는 것 (LIKE '%범퍼%')", "품명 어디든 「범퍼」가 들어간 부품. 앞에 % 가 붙으면 인덱스를 못 탑니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
            FROM PART p
           WHERE p.PART_NM LIKE '%범퍼%'"""),
      same(G01, "자릿수까지 맞추기 (LIKE 의 _ 한 문자)", "_ 는 문자 하나입니다. 품번이 529 로 시작하고 뒤가 P2 + 세 자리인 것.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
            FROM PART p
           WHERE p.PART_NO LIKE '529__-P2___'"""),
      same(G01, "% · _ 문자 자체를 찾기 (LIKE ESCAPE)", "비고에 「50%」가 들어간 줄. ESCAPE 로 정한 문자(!) 뒤의 % · _ 는 문자 그대로 찾습니다.",
          """
          SELECT
                 p.PART_NO
               , p.REMARK
            FROM PART p
           WHERE p.REMARK LIKE '%50!%%' ESCAPE '!'"""),
      same(G01, "들어 있지 않은 것 (NOT LIKE)", "품명에 「범퍼」가 없는 CN7 부품.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
            FROM PART p
           WHERE p.CAR_TYPE = 'CN7'
             AND p.PART_NM NOT LIKE '%범퍼%'"""),
      same(G01, "값이 비어 있는 것 (IS NULL)", "협력사가 아직 정해지지 않은 부품. = NULL 로 쓰면 한 건도 안 나옵니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.VENDOR_CD
            FROM PART p
           WHERE p.VENDOR_CD IS NULL"""),
      same(G01, "값이 들어 있는 것 (IS NOT NULL)", "비고가 적혀 있는 부품만 봅니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.REMARK
            FROM PART p
           WHERE p.REMARK IS NOT NULL"""),
      same(G01, "조건을 뒤집기 (NOT)", "괄호 안 조건에 맞지 않는 줄. 「NX4 양산 부품」이 아닌 것 전부입니다.",
          """
          SELECT
                 p.PART_NO
               , p.CAR_TYPE
               , p.STATUS
            FROM PART p
           WHERE NOT (p.CAR_TYPE = 'NX4' AND p.STATUS = 'MP')"""),
      same(G01, "차종 목록을 한 번씩만 보기 (DISTINCT)", "부품 테이블에 어떤 차종이 있는지 겹치지 않게 봅니다.",
          """
          SELECT DISTINCT
                 p.CAR_TYPE
            FROM PART p
           ORDER BY
                 p.CAR_TYPE"""),
      same(G01, "두 칼럼 조합을 한 번씩만 보기 (DISTINCT 여러 칼럼)", "차종 · 부품 유형 조합이 어떤 것들이 있는지 봅니다. DISTINCT 는 나열한 칼럼 전체가 같을 때 하나로 봅니다.",
          """
          SELECT DISTINCT
                 p.CAR_TYPE
               , p.PART_TYPE
            FROM PART p
           ORDER BY
                 p.CAR_TYPE
               , p.PART_TYPE"""),
      same(G01, "계산한 값을 칼럼으로 보기 (수량 × 단가)", "발주 상세마다 금액을 계산해 보여 줍니다. + - * / 를 그대로 씁니다.",
          """
          SELECT
                 l.PO_NO
               , l.LINE_NO
               , l.QTY
               , l.UNIT_PRICE
               , l.QTY * l.UNIT_PRICE AS AMT
            FROM PO_LINE l"""),
      same(G01, "고정 값을 칼럼으로 붙이기", "모든 줄에 같은 값(구분 값 등)을 붙입니다. 여러 조회 결과를 UNION 할 때 어느 쪽인지 표시하는 데 씁니다.",
          """
          SELECT
                 'PART' AS DATA_TYPE
               , p.PART_NO AS DATA_NO
               , p.PART_NM AS DATA_NM
            FROM PART p"""),
      same(G01, "조건 값을 바인드 변수로 받기 (:partNo)", "값을 SQL 에 직접 쓰지 않고 :이름 으로 받습니다. MyBatis 에서는 #{partNo} 로 바꿔 씁니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.UNIT_PRICE
            FROM PART p
           WHERE p.PART_NO = :partNo"""),
      same(G01, "바인드 값이 NULL 이면 = 조건은 0건 (NULL 함정)", ":carType 이 NULL 로 오면 = 비교가 항상 거짓이라 한 건도 안 나옵니다. 값이 없을 때 전체를 보려면 「실무 기본 · 조회 조건」의 (:x IS NULL OR …) 를 씁니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
            FROM PART p
           WHERE p.CAR_TYPE = :carType"""),
      same(G02, "작은 값부터 정렬 (ORDER BY)", "품번 순으로 봅니다. ORDER BY 가 없으면 순서는 보장되지 않습니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
            FROM PART p
           ORDER BY
                 p.PART_NO"""),
      same(G02, "큰 값부터 정렬 (ORDER BY DESC)", "최근에 등록한 부품부터 봅니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.REG_DT
            FROM PART p
           ORDER BY
                 p.REG_DT DESC"""),
      same(G02, "여러 칼럼으로 정렬 (차종 순, 같은 차종 안에서는 품번 순)", "앞 칼럼이 같을 때만 뒤 칼럼으로 정렬합니다. 칼럼마다 ASC · DESC 를 따로 줄 수 있습니다.",
          """
          SELECT
                 p.CAR_TYPE
               , p.PART_NO
               , p.PART_NM
            FROM PART p
           ORDER BY
                 p.CAR_TYPE
               , p.PART_NO DESC"""),
      same(G02, "정렬할 때 NULL 을 맨 뒤로 (NULLS LAST)", "단가가 높은 순으로 보되 단가가 없는 부품은 맨 뒤에 둡니다. Oracle · PostgreSQL 은 DESC 정렬에서 NULL 이 맨 앞에 오므로 NULLS LAST 를 붙입니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.UNIT_PRICE
            FROM PART p
           ORDER BY
                 p.UNIT_PRICE DESC NULLS LAST
               , p.PART_NO"""),
      same(G02, "정렬할 때 NULL 을 맨 앞으로 (NULLS FIRST)", "협력사가 정해지지 않은 부품을 먼저 봅니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.VENDOR_CD
            FROM PART p
           ORDER BY
                 p.VENDOR_CD NULLS FIRST
               , p.PART_NO"""),
      same(G02, "정해 둔 순서로 정렬 (ORDER BY CASE)", "상태를 개발 중 → 양산 → 단종 순으로 봅니다. 코드 값의 가나다 순이 아닌 업무 순서로 정렬할 때 씁니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.STATUS
            FROM PART p
           ORDER BY
                 CASE p.STATUS WHEN 'DEV' THEN 1 WHEN 'MP' THEN 2 WHEN 'EOP' THEN 3 ELSE 9 END
               , p.PART_NO"""),
      same(G02, "계산한 값(별칭)으로 정렬", "금액(수량 × 단가)이 큰 순으로 봅니다. ORDER BY 에는 SELECT 의 별칭을 쓸 수 있습니다.",
          """
          SELECT
                 l.PO_NO
               , l.LINE_NO
               , l.QTY * l.UNIT_PRICE AS AMT
            FROM PO_LINE l
           ORDER BY
                 AMT DESC
               , l.PO_NO
               , l.LINE_NO"""),
      same(G02, "대소문자 구분 없이 정렬 (UPPER)", "영문 품명을 대문자로 바꾼 값으로 정렬합니다. 그냥 정렬하면 대문자가 소문자보다 먼저 옵니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
            FROM PART p
           WHERE p.PART_TYPE = 'PRESS'
           ORDER BY
                 UPPER(p.PART_NM)
               , p.PART_NO"""),
      same(G02, "공통코드를 정렬 순서 칼럼으로 정렬", "코드 값이 아니라 화면에 보일 순서(SORT_SEQ)로 정렬합니다.",
          """
          SELECT
                 c.CD
               , c.CD_NM
            FROM COMMON_CODE c
           WHERE c.GRP_CD = 'PO_STATUS'
           ORDER BY
                 c.SORT_SEQ"""),
      ex(G02, "위에서 5건만 (FETCH FIRST / LIMIT)", "단가가 높은 순으로 5건. Oracle 12c 이상은 FETCH FIRST, PostgreSQL · MySQL 은 LIMIT 입니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.UNIT_PRICE
            FROM PART p
           WHERE p.UNIT_PRICE IS NOT NULL
           ORDER BY
                 p.UNIT_PRICE DESC
           FETCH FIRST 5 ROWS ONLY""",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.UNIT_PRICE
            FROM PART p
           WHERE p.UNIT_PRICE IS NOT NULL
           ORDER BY
                 p.UNIT_PRICE DESC
           LIMIT 5"""),
      ex(G02, "위에서 5건만 — ROWNUM 방식 (Oracle 11g 이하)", "정렬을 안쪽에서 먼저 하고 바깥에서 ROWNUM 으로 자릅니다. 한 단계로 쓰면 정렬 전에 잘립니다.",
          """
          SELECT *
            FROM (
                  SELECT
                         p.PART_NO
                       , p.PART_NM
                       , p.REG_DT
                    FROM PART p
                   ORDER BY
                         p.REG_DT DESC
                 )
           WHERE ROWNUM <= 5""",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.REG_DT
            FROM PART p
           ORDER BY
                 p.REG_DT DESC
           LIMIT 5"""),
      ex(G02, "앞의 5건을 건너뛰고 다음 5건 (OFFSET)", "6번째부터 10번째까지 봅니다. 건너뛸 수와 가져올 수를 바꿔 씁니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
            FROM PART p
           ORDER BY
                 p.PART_NO
          OFFSET 5 ROWS FETCH NEXT 5 ROWS ONLY""",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
            FROM PART p
           ORDER BY
                 p.PART_NO
           LIMIT 5 OFFSET 5"""),
      ex(G02, "가장 비싼 부품 한 건", "단가가 가장 높은 부품 한 줄만 봅니다. DESC 를 빼면 가장 싼 부품입니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.UNIT_PRICE
            FROM PART p
           WHERE p.UNIT_PRICE IS NOT NULL
           ORDER BY
                 p.UNIT_PRICE DESC
           FETCH FIRST 1 ROWS ONLY""",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.UNIT_PRICE
            FROM PART p
           WHERE p.UNIT_PRICE IS NOT NULL
           ORDER BY
                 p.UNIT_PRICE DESC
           LIMIT 1"""),
      same(G02, "동점까지 포함해서 위에서 3건 (WITH TIES)", "수량이 적은 순 3건을 보되 3등과 값이 같은 줄은 모두 포함합니다. MySQL 은 RANK 로 씁니다.",
          """
          SELECT
                 l.PO_NO
               , l.LINE_NO
               , l.QTY
            FROM PO_LINE l
           ORDER BY
                 l.QTY
           FETCH FIRST 3 ROWS WITH TIES"""),
      ex(G02, "데이터가 있는지 한 건만 꺼내 보기", "조건에 맞는 줄이 있는지만 볼 때 한 건만 읽고 멈춥니다. 전체를 세는 COUNT(*) 보다 빠릅니다.",
          """
          SELECT
                 p.PART_NO
            FROM PART p
           WHERE p.VENDOR_CD = 'V1005'
             AND ROWNUM = 1""",
          """
          SELECT
                 p.PART_NO
            FROM PART p
           WHERE p.VENDOR_CD = 'V1005'
           LIMIT 1"""),
      same(G03, "전체 건수 (COUNT(*))", "테이블에 몇 줄이 있는지 셉니다.",
          """
          SELECT
                 COUNT(*) AS CNT
            FROM PART p"""),
      same(G03, "조건에 맞는 건수", "WHERE 로 거른 뒤 셉니다. NX4 차종 양산 부품 수.",
          """
          SELECT
                 COUNT(*) AS CNT
            FROM PART p
           WHERE p.CAR_TYPE = 'NX4'
             AND p.STATUS = 'MP'"""),
      same(G03, "값이 있는 줄만 세기 (COUNT(칼럼))", "COUNT(*) 는 모든 줄, COUNT(칼럼) 은 그 칼럼이 NULL 이 아닌 줄만 셉니다. 둘의 차이가 NULL 건수입니다.",
          """
          SELECT
                 COUNT(*) AS ALL_CNT
               , COUNT(p.VENDOR_CD) AS VENDOR_CNT
               , COUNT(*) - COUNT(p.VENDOR_CD) AS NO_VENDOR_CNT
            FROM PART p"""),
      same(G03, "겹치는 값은 한 번만 세기 (COUNT(DISTINCT))", "부품을 공급하는 협력사가 몇 곳인지 셉니다. 같은 협력사는 한 번만 셉니다.",
          """
          SELECT
                 COUNT(DISTINCT p.VENDOR_CD) AS VENDOR_CNT
            FROM PART p"""),
      same(G03, "합계 (SUM)", "발주 한 건의 상세 금액 합계.",
          """
          SELECT
                 SUM(l.QTY * l.UNIT_PRICE) AS TOTAL_AMT
            FROM PO_LINE l
           WHERE l.PO_NO = 'PO-2026-0105'"""),
      same(G03, "평균 (AVG) 과 반올림", "양산 부품의 평균 단가. AVG 는 NULL 인 줄을 빼고 계산합니다.",
          """
          SELECT
                 ROUND(AVG(p.UNIT_PRICE), 0) AS AVG_PRICE
            FROM PART p
           WHERE p.STATUS = 'MP'"""),
      same(G03, "가장 큰 값 · 가장 작은 값 (MAX / MIN)", "단가의 최고 · 최저 값.",
          """
          SELECT
                 MAX(p.UNIT_PRICE) AS MAX_PRICE
               , MIN(p.UNIT_PRICE) AS MIN_PRICE
            FROM PART p"""),
      same(G03, "가장 최근 날짜 · 가장 오래된 날짜 (MAX / MIN)", "MAX · MIN 은 날짜 · 문자열에도 씁니다. 마지막 발주일과 첫 발주일.",
          """
          SELECT
                 MAX(o.PO_DT) AS LAST_PO_DT
               , MIN(o.PO_DT) AS FIRST_PO_DT
            FROM PO o"""),
      ex(G03, "데이터가 없으면 SUM 은 NULL (0 으로 바꾸기)", "조건에 맞는 줄이 없으면 SUM 은 0 이 아니라 NULL 입니다. 화면에 0 을 보이려면 NVL · COALESCE 로 감쌉니다.",
          """
          SELECT
                 NVL(SUM(l.QTY * l.UNIT_PRICE), 0) AS TOTAL_AMT
            FROM PO_LINE l
           WHERE l.PO_NO = 'PO-2026-0000'""",
          """
          SELECT
                 COALESCE(SUM(l.QTY * l.UNIT_PRICE), 0) AS TOTAL_AMT
            FROM PO_LINE l
           WHERE l.PO_NO = 'PO-2026-0000'"""),
      same(G03, "그룹마다 건수 (GROUP BY)", "차종마다 부품이 몇 개인지 셉니다. SELECT 에 쓴 일반 칼럼은 GROUP BY 에도 있어야 합니다.",
          """
          SELECT
                 p.CAR_TYPE
               , COUNT(*) AS CNT
            FROM PART p
           GROUP BY
                 p.CAR_TYPE
           ORDER BY
                 p.CAR_TYPE"""),
      same(G03, "그룹마다 합계 · 평균 · 최고", "협력사마다 발주 건수 · 금액 합계 · 가장 큰 발주 금액.",
          """
          SELECT
                 o.VENDOR_CD
               , COUNT(*) AS PO_CNT
               , SUM(o.TOTAL_AMT) AS SUM_AMT
               , MAX(o.TOTAL_AMT) AS MAX_AMT
            FROM PO o
           GROUP BY
                 o.VENDOR_CD
           ORDER BY
                 o.VENDOR_CD"""),
      same(G03, "두 칼럼으로 그룹핑", "차종 · 부품 유형 조합마다 건수를 셉니다.",
          """
          SELECT
                 p.CAR_TYPE
               , p.PART_TYPE
               , COUNT(*) AS CNT
            FROM PART p
           GROUP BY
                 p.CAR_TYPE
               , p.PART_TYPE
           ORDER BY
                 p.CAR_TYPE
               , p.PART_TYPE"""),
      same(G03, "그룹핑한 결과에 조건 걸기 (HAVING)", "부품이 3개 이상인 협력사만 봅니다. 집계 값 조건은 WHERE 가 아니라 HAVING 에 씁니다.",
          """
          SELECT
                 p.VENDOR_CD
               , COUNT(*) AS CNT
            FROM PART p
           GROUP BY
                 p.VENDOR_CD
          HAVING COUNT(*) >= 3
           ORDER BY
                 p.VENDOR_CD"""),
      same(G03, "WHERE 와 HAVING 같이 쓰기", "WHERE 는 그룹핑 전 줄을 거르고, HAVING 은 그룹핑 뒤 그룹을 거릅니다. 양산 부품만 세서 2개 이상인 협력사.",
          """
          SELECT
                 p.VENDOR_CD
               , COUNT(*) AS MP_CNT
            FROM PART p
           WHERE p.STATUS = 'MP'
           GROUP BY
                 p.VENDOR_CD
          HAVING COUNT(*) >= 2
           ORDER BY
                 p.VENDOR_CD"""),
      same(G03, "건수가 많은 그룹부터 정렬", "이슈가 많은 담당자 순으로 봅니다. 집계 값의 별칭으로 정렬합니다.",
          """
          SELECT
                 i.OWNER_ID
               , COUNT(*) AS CNT
            FROM ISSUE i
           WHERE i.OWNER_ID IS NOT NULL
           GROUP BY
                 i.OWNER_ID
           ORDER BY
                 CNT DESC
               , i.OWNER_ID"""),
      ex(G03, "NULL 그룹에 이름 붙여 세기", "협력사가 없는 부품을 「미지정」 그룹으로 셉니다. GROUP BY 에도 같은 식을 씁니다.",
          """
          SELECT
                 NVL(p.VENDOR_CD, '미지정') AS VENDOR_CD
               , COUNT(*) AS CNT
            FROM PART p
           GROUP BY
                 NVL(p.VENDOR_CD, '미지정')
           ORDER BY
                 VENDOR_CD""",
          """
          SELECT
                 COALESCE(p.VENDOR_CD, '미지정') AS VENDOR_CD
               , COUNT(*) AS CNT
            FROM PART p
           GROUP BY
                 COALESCE(p.VENDOR_CD, '미지정')
           ORDER BY
                 VENDOR_CD"""),
      same(G03, "월마다 건수 · 금액 (날짜를 연-월로 그룹핑)", "발주일을 YYYY-MM 문자열로 바꿔 그룹핑합니다.",
          """
          SELECT
                 TO_CHAR(o.PO_DT, 'YYYY-MM') AS PO_MONTH
               , COUNT(*) AS CNT
               , SUM(o.TOTAL_AMT) AS SUM_AMT
            FROM PO o
           GROUP BY
                 TO_CHAR(o.PO_DT, 'YYYY-MM')
           ORDER BY
                 PO_MONTH"""),
      same(G03, "상태별 건수를 칼럼으로 나란히 (SUM + CASE)", "한 번 읽어 상태마다 건수를 따로 셉니다. 조건에 맞으면 1, 아니면 0 을 더합니다.",
          """
          SELECT
                 COUNT(*) AS ALL_CNT
               , SUM(CASE WHEN i.STATUS = 'OPEN' THEN 1 ELSE 0 END) AS OPEN_CNT
               , SUM(CASE WHEN i.STATUS = 'WORK' THEN 1 ELSE 0 END) AS WORK_CNT
               , SUM(CASE WHEN i.STATUS = 'CLOSE' THEN 1 ELSE 0 END) AS CLOSE_CNT
            FROM ISSUE i"""),
      ex(G03, "그룹마다 값을 한 줄로 이어 붙이기 (LISTAGG / STRING_AGG)", "차종마다 부품 유형을 쉼표로 이어 한 칼럼에 보입니다.",
          """
          SELECT
                 t.CAR_TYPE
               , LISTAGG(t.PART_TYPE, ', ') WITHIN GROUP (ORDER BY t.PART_TYPE) AS PART_TYPES
            FROM (
                  SELECT DISTINCT
                         p.CAR_TYPE
                       , p.PART_TYPE
                    FROM PART p
                 ) t
           GROUP BY
                 t.CAR_TYPE
           ORDER BY
                 t.CAR_TYPE""",
          """
          SELECT
                 p.CAR_TYPE
               , STRING_AGG(DISTINCT p.PART_TYPE, ', ' ORDER BY p.PART_TYPE) AS PART_TYPES
            FROM PART p
           GROUP BY
                 p.CAR_TYPE
           ORDER BY
                 p.CAR_TYPE"""),
      same(G03, "줄마다 전체 합계 대비 비율 (SUM OVER)", "협력사별 발주 금액과 전체에서 차지하는 비율(%). SUM(…) OVER () 는 그룹핑한 결과 전체의 합계입니다.",
          """
          SELECT
                 o.VENDOR_CD
               , SUM(o.TOTAL_AMT) AS SUM_AMT
               , ROUND(100 * SUM(o.TOTAL_AMT) / SUM(SUM(o.TOTAL_AMT)) OVER (), 1) AS PCT
            FROM PO o
           GROUP BY
                 o.VENDOR_CD
           ORDER BY
                 SUM_AMT DESC"""),
      same(G03, "그룹핑 없이 전체 한 줄 요약", "건수 · 합계 · 평균 · 최고 · 최저를 한 줄로 봅니다. GROUP BY 가 없으면 결과는 항상 한 줄입니다.",
          """
          SELECT
                 COUNT(*) AS CNT
               , SUM(o.TOTAL_AMT) AS SUM_AMT
               , ROUND(AVG(o.TOTAL_AMT), 0) AS AVG_AMT
               , MAX(o.TOTAL_AMT) AS MAX_AMT
               , MIN(o.TOTAL_AMT) AS MIN_AMT
            FROM PO o
           WHERE o.DEL_YN = 'N'"""),
      ex(G04, "부품에 협력사 이름 붙이기 (이너 조인)", "부품의 협력사 코드로 협력사 테이블을 찾아 이름을 붙입니다. 협력사가 없거나 코드가 틀린 부품은 빠집니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , v.VENDOR_NM
            FROM PART p, VENDOR v
           WHERE p.VENDOR_CD = v.VENDOR_CD""",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , v.VENDOR_NM
            FROM PART p
            JOIN VENDOR v
              ON v.VENDOR_CD = p.VENDOR_CD"""),
      ex(G04, "협력사가 없어도 부품은 모두 보기 (아우터 조인)", "협력사를 못 찾은 부품도 나오고 협력사 이름은 NULL 입니다. Oracle 옛 방식은 비어도 되는 쪽 칼럼에 (+) 를 붙입니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , v.VENDOR_NM
            FROM PART p, VENDOR v
           WHERE p.VENDOR_CD = v.VENDOR_CD(+)""",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , v.VENDOR_NM
            FROM PART p
            LEFT JOIN VENDOR v
              ON v.VENDOR_CD = p.VENDOR_CD"""),
      ex(G04, "조인하고 조건으로 거르기", "조인 조건과 조회 조건을 함께 씁니다. 대성정밀(V1001)이 공급하는 양산 부품.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , v.VENDOR_NM
            FROM PART p, VENDOR v
           WHERE p.VENDOR_CD = v.VENDOR_CD
             AND v.VENDOR_CD = 'V1001'
             AND p.STATUS = 'MP'""",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , v.VENDOR_NM
            FROM PART p
            JOIN VENDOR v
              ON v.VENDOR_CD = p.VENDOR_CD
           WHERE v.VENDOR_CD = 'V1001'
             AND p.STATUS = 'MP'"""),
      ex(G04, "헤더와 상세 조인 (발주 + 발주 상세)", "발주 한 건에 상세가 여러 줄이면 발주 정보가 상세 줄 수만큼 되풀이됩니다.",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
               , l.LINE_NO
               , l.PART_NO
               , l.QTY
            FROM PO o, PO_LINE l
           WHERE l.PO_NO = o.PO_NO
           ORDER BY
                 o.PO_NO
               , l.LINE_NO""",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
               , l.LINE_NO
               , l.PART_NO
               , l.QTY
            FROM PO o
            JOIN PO_LINE l
              ON l.PO_NO = o.PO_NO
           ORDER BY
                 o.PO_NO
               , l.LINE_NO"""),
      ex(G04, "세 테이블 조인 (발주 · 발주 상세 · 부품)", "발주 상세에 발주일과 품명을 함께 붙입니다. 조인 조건은 테이블 수 - 1 개가 필요합니다.",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
               , l.PART_NO
               , p.PART_NM
               , l.QTY
            FROM PO o, PO_LINE l, PART p
           WHERE l.PO_NO = o.PO_NO
             AND p.PART_NO = l.PART_NO""",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
               , l.PART_NO
               , p.PART_NM
               , l.QTY
            FROM PO o
            JOIN PO_LINE l
              ON l.PO_NO = o.PO_NO
            JOIN PART p
              ON p.PART_NO = l.PART_NO"""),
      ex(G04, "같은 테이블을 두 번 조인 (등록자 이름 · 수정자 이름)", "사용자 테이블을 별칭 두 개로 조인해 등록자와 수정자 이름을 각각 붙입니다. 수정한 적이 없어도 나오게 아우터로 둡니다.",
          """
          SELECT
                 p.PART_NO
               , r.USER_NM AS REG_NM
               , u.USER_NM AS UPD_NM
            FROM PART p, USERS r, USERS u
           WHERE p.REG_ID = r.USER_ID(+)
             AND p.UPD_ID = u.USER_ID(+)""",
          """
          SELECT
                 p.PART_NO
               , r.USER_NM AS REG_NM
               , u.USER_NM AS UPD_NM
            FROM PART p
            LEFT JOIN USERS r
              ON r.USER_ID = p.REG_ID
            LEFT JOIN USERS u
              ON u.USER_ID = p.UPD_ID"""),
      ex(G04, "같은 테이블끼리 조인 (부서와 상위 부서 이름)", "부서 테이블을 자기 자신과 조인해 상위 부서 이름을 붙입니다. 맨 위 부서도 나오게 아우터로 둡니다.",
          """
          SELECT
                 d.DEPT_CD
               , d.DEPT_NM
               , u.DEPT_NM AS UP_DEPT_NM
            FROM DEPT d, DEPT u
           WHERE d.UP_DEPT_CD = u.DEPT_CD(+)
           ORDER BY
                 d.DEPT_CD""",
          """
          SELECT
                 d.DEPT_CD
               , d.DEPT_NM
               , u.DEPT_NM AS UP_DEPT_NM
            FROM DEPT d
            LEFT JOIN DEPT u
              ON u.DEPT_CD = d.UP_DEPT_CD
           ORDER BY
                 d.DEPT_CD"""),
      ex(G04, "공통코드 이름 붙이기 (조인 조건에 그룹 코드)", "부품 유형 코드를 공통코드에서 찾아 이름으로 보입니다. 코드 테이블은 그룹 코드(GRP_CD) 조건을 꼭 같이 겁니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_TYPE
               , c.CD_NM AS PART_TYPE_NM
            FROM PART p, COMMON_CODE c
           WHERE c.GRP_CD(+) = 'PART_TYPE'
             AND c.CD(+) = p.PART_TYPE""",
          """
          SELECT
                 p.PART_NO
               , p.PART_TYPE
               , c.CD_NM AS PART_TYPE_NM
            FROM PART p
            LEFT JOIN COMMON_CODE c
              ON c.GRP_CD = 'PART_TYPE'
             AND c.CD = p.PART_TYPE"""),
      ex(G04, "칼럼 두 개로 조인 (BOM 의 모품목 · 자품목 이름)", "BOM 한 줄에 부품 테이블을 두 번 붙여 모품목 이름과 자품목 이름을 보입니다.",
          """
          SELECT
                 b.PARENT_PART_NO
               , pp.PART_NM AS PARENT_NM
               , b.CHILD_PART_NO
               , cp.PART_NM AS CHILD_NM
               , b.QTY
            FROM BOM b, PART pp, PART cp
           WHERE pp.PART_NO = b.PARENT_PART_NO
             AND cp.PART_NO = b.CHILD_PART_NO""",
          """
          SELECT
                 b.PARENT_PART_NO
               , pp.PART_NM AS PARENT_NM
               , b.CHILD_PART_NO
               , cp.PART_NM AS CHILD_NM
               , b.QTY
            FROM BOM b
            JOIN PART pp
              ON pp.PART_NO = b.PARENT_PART_NO
            JOIN PART cp
              ON cp.PART_NO = b.CHILD_PART_NO"""),
      ex(G04, "조인한 뒤 그룹핑 (협력사 이름별 부품 수)", "조인으로 이름을 붙인 다음 이름별로 셉니다.",
          """
          SELECT
                 v.VENDOR_CD
               , v.VENDOR_NM
               , COUNT(*) AS PART_CNT
            FROM PART p, VENDOR v
           WHERE p.VENDOR_CD = v.VENDOR_CD
           GROUP BY
                 v.VENDOR_CD
               , v.VENDOR_NM
           ORDER BY
                 v.VENDOR_CD""",
          """
          SELECT
                 v.VENDOR_CD
               , v.VENDOR_NM
               , COUNT(*) AS PART_CNT
            FROM PART p
            JOIN VENDOR v
              ON v.VENDOR_CD = p.VENDOR_CD
           GROUP BY
                 v.VENDOR_CD
               , v.VENDOR_NM
           ORDER BY
                 v.VENDOR_CD"""),
      ex(G04, "부품이 없는 협력사도 0건으로 세기 (아우터 조인 + COUNT(칼럼))", "협력사를 기준으로 아우터 조인하고 부품 쪽 칼럼을 셉니다. COUNT(*) 로 세면 부품이 없는 협력사도 1 이 됩니다.",
          """
          SELECT
                 v.VENDOR_CD
               , v.VENDOR_NM
               , COUNT(p.PART_NO) AS PART_CNT
            FROM VENDOR v, PART p
           WHERE v.VENDOR_CD = p.VENDOR_CD(+)
           GROUP BY
                 v.VENDOR_CD
               , v.VENDOR_NM
           ORDER BY
                 v.VENDOR_CD""",
          """
          SELECT
                 v.VENDOR_CD
               , v.VENDOR_NM
               , COUNT(p.PART_NO) AS PART_CNT
            FROM VENDOR v
            LEFT JOIN PART p
              ON p.VENDOR_CD = v.VENDOR_CD
           GROUP BY
                 v.VENDOR_CD
               , v.VENDOR_NM
           ORDER BY
                 v.VENDOR_CD"""),
      ex(G04, "매칭되는 것이 없는 줄만 (아우터 조인 + IS NULL)", "부품이 하나도 없는 협력사. 아우터 조인한 뒤 상대 쪽 키가 NULL 인 줄만 남깁니다.",
          """
          SELECT
                 v.VENDOR_CD
               , v.VENDOR_NM
            FROM VENDOR v, PART p
           WHERE v.VENDOR_CD = p.VENDOR_CD(+)
             AND p.PART_NO IS NULL""",
          """
          SELECT
                 v.VENDOR_CD
               , v.VENDOR_NM
            FROM VENDOR v
            LEFT JOIN PART p
              ON p.VENDOR_CD = v.VENDOR_CD
           WHERE p.PART_NO IS NULL"""),
      ex(G04, "아우터 조인 대상에 조건 걸기 — 부품은 모두 나오게 (ON · (+) 에 조건)", "사용 중인 협력사 이름만 붙이고, 미사용 협력사의 부품은 이름만 비워 둡니다. 조건을 ON 에(Oracle 은 (+) 를 붙여) 씁니다.",
          """
          SELECT
                 p.PART_NO
               , p.VENDOR_CD
               , v.VENDOR_NM
            FROM PART p, VENDOR v
           WHERE p.VENDOR_CD = v.VENDOR_CD(+)
             AND v.USE_YN(+) = 'Y'""",
          """
          SELECT
                 p.PART_NO
               , p.VENDOR_CD
               , v.VENDOR_NM
            FROM PART p
            LEFT JOIN VENDOR v
              ON v.VENDOR_CD = p.VENDOR_CD
             AND v.USE_YN = 'Y'"""),
      ex(G04, "아우터 조인 대상에 조건 걸기 — WHERE 에 쓰면 이너 조인이 됨", "같은 조건을 WHERE 에((+) 없이) 쓰면 협력사가 없거나 미사용인 부품이 통째로 빠집니다. 위 예제와 건수를 비교해 보세요.",
          """
          SELECT
                 p.PART_NO
               , p.VENDOR_CD
               , v.VENDOR_NM
            FROM PART p, VENDOR v
           WHERE p.VENDOR_CD = v.VENDOR_CD(+)
             AND v.USE_YN = 'Y'""",
          """
          SELECT
                 p.PART_NO
               , p.VENDOR_CD
               , v.VENDOR_NM
            FROM PART p
            LEFT JOIN VENDOR v
              ON v.VENDOR_CD = p.VENDOR_CD
           WHERE v.USE_YN = 'Y'"""),
      ex(G04, "합계를 먼저 구한 뒤 조인 (인라인 뷰와 조인)", "발주마다 상세 합계를 먼저 구해 발주에 붙입니다. 헤더 금액과 상세 합계를 나란히 볼 때 씁니다.",
          """
          SELECT
                 o.PO_NO
               , o.TOTAL_AMT
               , s.LINE_CNT
               , s.LINE_AMT
            FROM PO o
               , (
                  SELECT
                         l.PO_NO
                       , COUNT(*) AS LINE_CNT
                       , SUM(l.QTY * l.UNIT_PRICE) AS LINE_AMT
                    FROM PO_LINE l
                   GROUP BY
                         l.PO_NO
                 ) s
           WHERE o.PO_NO = s.PO_NO(+)
           ORDER BY
                 o.PO_NO""",
          """
          SELECT
                 o.PO_NO
               , o.TOTAL_AMT
               , s.LINE_CNT
               , s.LINE_AMT
            FROM PO o
            LEFT JOIN (
                  SELECT
                         l.PO_NO
                       , COUNT(*) AS LINE_CNT
                       , SUM(l.QTY * l.UNIT_PRICE) AS LINE_AMT
                    FROM PO_LINE l
                   GROUP BY
                         l.PO_NO
                 ) s
              ON s.PO_NO = o.PO_NO
           ORDER BY
                 o.PO_NO"""),
      ex(G04, "모든 조합 만들기 (CROSS JOIN — 차종 × 부품 유형)", "조인 조건 없이 두 코드 목록의 모든 조합을 만듭니다. 건수가 0 인 조합까지 보이는 현황 테이블의 뼈대로 씁니다.",
          """
          SELECT
                 c.CD AS CAR_TYPE
               , t.CD AS PART_TYPE
            FROM COMMON_CODE c, COMMON_CODE t
           WHERE c.GRP_CD = 'CAR_TYPE'
             AND t.GRP_CD = 'PART_TYPE'
           ORDER BY
                 c.SORT_SEQ
               , t.SORT_SEQ""",
          """
          SELECT
                 c.CD AS CAR_TYPE
               , t.CD AS PART_TYPE
            FROM COMMON_CODE c
           CROSS JOIN COMMON_CODE t
           WHERE c.GRP_CD = 'CAR_TYPE'
             AND t.GRP_CD = 'PART_TYPE'
           ORDER BY
                 c.SORT_SEQ
               , t.SORT_SEQ"""),
      same(G04, "양쪽 모두 남기기 (FULL OUTER JOIN)", "부품에만 있는 협력사 코드, 협력사 테이블에만 있는 협력사를 한 번에 봅니다. 옛 방식 (+) 로는 쓸 수 없고 MySQL 은 LEFT JOIN 두 개를 UNION 합니다.",
          """
          SELECT
                 p.PART_NO
               , p.VENDOR_CD AS PART_VENDOR_CD
               , v.VENDOR_CD
               , v.VENDOR_NM
            FROM PART p
            FULL OUTER JOIN VENDOR v
              ON v.VENDOR_CD = p.VENDOR_CD
           WHERE p.PART_NO IS NULL
              OR v.VENDOR_CD IS NULL"""),
      ex(G04, "네 테이블 조인 (이슈 · 부품 · 협력사 · 담당자)", "이슈에 품명 · 협력사 이름 · 담당자 이름을 붙입니다. 없을 수 있는 쪽은 아우터로 둡니다.",
          """
          SELECT
                 i.ISSUE_NO
               , i.TITLE
               , p.PART_NM
               , v.VENDOR_NM
               , u.USER_NM AS OWNER_NM
            FROM ISSUE i, PART p, VENDOR v, USERS u
           WHERE i.PART_NO = p.PART_NO(+)
             AND p.VENDOR_CD = v.VENDOR_CD(+)
             AND i.OWNER_ID = u.USER_ID(+)
           ORDER BY
                 i.ISSUE_NO""",
          """
          SELECT
                 i.ISSUE_NO
               , i.TITLE
               , p.PART_NM
               , v.VENDOR_NM
               , u.USER_NM AS OWNER_NM
            FROM ISSUE i
            LEFT JOIN PART p
              ON p.PART_NO = i.PART_NO
            LEFT JOIN VENDOR v
              ON v.VENDOR_CD = p.VENDOR_CD
            LEFT JOIN USERS u
              ON u.USER_ID = i.OWNER_ID
           ORDER BY
                 i.ISSUE_NO"""),
      same(G05, "다른 테이블에 있는 값만 (IN 서브쿼리)", "발주된 적이 있는 부품. 서브쿼리 결과에 들어 있는 품번만 남깁니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
            FROM PART p
           WHERE p.PART_NO IN (
                  SELECT l.PART_NO
                    FROM PO_LINE l
                 )"""),
      same(G05, "다른 테이블에 없는 값만 (NOT IN 서브쿼리)", "한 번도 발주되지 않은 부품. 서브쿼리 결과에 NULL 이 있으면 0건이 되므로 IS NOT NULL 을 같이 씁니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
            FROM PART p
           WHERE p.PART_NO NOT IN (
                  SELECT l.PART_NO
                    FROM PO_LINE l
                   WHERE l.PART_NO IS NOT NULL
                 )"""),
      same(G05, "NOT IN 서브쿼리에 NULL 이 섞이면 0건 (NULL 함정)", "부품이 없는 협력사를 찾으려 했지만 PART.VENDOR_CD 에 NULL 이 있어 한 건도 안 나옵니다. 서브쿼리에 IS NOT NULL 을 넣거나 NOT EXISTS 로 바꿉니다.",
          """
          SELECT
                 v.VENDOR_CD
               , v.VENDOR_NM
            FROM VENDOR v
           WHERE v.VENDOR_CD NOT IN (
                  SELECT p.VENDOR_CD
                    FROM PART p
                 )"""),
      same(G05, "딸린 데이터가 있는 줄만 (EXISTS)", "이슈가 한 건이라도 있는 부품. 서브쿼리 안에서 바깥 테이블 칼럼(p.PART_NO)과 맞춥니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
            FROM PART p
           WHERE EXISTS (
                  SELECT 1
                    FROM ISSUE i
                   WHERE i.PART_NO = p.PART_NO
                 )"""),
      same(G05, "딸린 데이터가 없는 줄만 (NOT EXISTS)", "부품이 하나도 없는 협력사. NULL 이 섞여 있어도 NOT IN 과 달리 바르게 나옵니다.",
          """
          SELECT
                 v.VENDOR_CD
               , v.VENDOR_NM
            FROM VENDOR v
           WHERE NOT EXISTS (
                  SELECT 1
                    FROM PART p
                   WHERE p.VENDOR_CD = v.VENDOR_CD
                 )"""),
      same(G05, "조건에 맞는 딸린 데이터가 있는 줄만 (EXISTS + 조건)", "입고가 덜 된 상세가 한 줄이라도 있는 발주.",
          """
          SELECT
                 o.PO_NO
               , o.STATUS
            FROM PO o
           WHERE EXISTS (
                  SELECT 1
                    FROM PO_LINE l
                   WHERE l.PO_NO = o.PO_NO
                     AND l.RCV_QTY < l.QTY
                 )"""),
      same(G05, "SELECT 절에서 이름 한 개 가져오기 (스칼라 서브쿼리)", "줄마다 협력사 이름을 서브쿼리로 가져옵니다. 못 찾으면 NULL 이고, 두 줄 이상 나오면 에러입니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , (SELECT v.VENDOR_NM FROM VENDOR v WHERE v.VENDOR_CD = p.VENDOR_CD) AS VENDOR_NM
            FROM PART p"""),
      same(G05, "SELECT 절에서 딸린 건수 가져오기 (스칼라 서브쿼리 COUNT)", "협력사마다 부품 수 · 발주 수를 서브쿼리로 셉니다. 조인으로 세면 줄이 불어나는 경우에 씁니다.",
          """
          SELECT
                 v.VENDOR_CD
               , v.VENDOR_NM
               , (SELECT COUNT(*) FROM PART p WHERE p.VENDOR_CD = v.VENDOR_CD) AS PART_CNT
               , (SELECT COUNT(*) FROM PO o WHERE o.VENDOR_CD = v.VENDOR_CD) AS PO_CNT
            FROM VENDOR v
           ORDER BY
                 v.VENDOR_CD"""),
      same(G05, "FROM 절에 서브쿼리 쓰기 (인라인 뷰)", "서브쿼리 결과를 테이블처럼 씁니다. 차종별 평균 단가를 구한 뒤 5만 원이 넘는 차종만 남깁니다.",
          """
          SELECT
                 t.CAR_TYPE
               , t.AVG_PRICE
            FROM (
                  SELECT
                         p.CAR_TYPE
                       , ROUND(AVG(p.UNIT_PRICE), 0) AS AVG_PRICE
                    FROM PART p
                   GROUP BY
                         p.CAR_TYPE
                 ) t
           WHERE t.AVG_PRICE > 50000"""),
      same(G05, "평균보다 큰 것 (값 하나짜리 서브쿼리와 비교)", "전체 평균 단가보다 비싼 부품. 서브쿼리가 값 하나만 돌려줄 때 = > < 로 비교합니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.UNIT_PRICE
            FROM PART p
           WHERE p.UNIT_PRICE > (
                  SELECT AVG(a.UNIT_PRICE)
                    FROM PART a
                 )"""),
      same(G05, "그룹마다 가장 큰 값인 줄 (상관 서브쿼리)", "차종마다 가장 비싼 부품. 같은 차종의 최고 단가와 같은 줄만 남깁니다.",
          """
          SELECT
                 p.CAR_TYPE
               , p.PART_NO
               , p.PART_NM
               , p.UNIT_PRICE
            FROM PART p
           WHERE p.UNIT_PRICE = (
                  SELECT MAX(m.UNIT_PRICE)
                    FROM PART m
                   WHERE m.CAR_TYPE = p.CAR_TYPE
                 )"""),
      same(G05, "가장 최근 것 한 건 (MAX 서브쿼리)", "부품의 이력 중 순번이 가장 큰(마지막) 줄만 봅니다.",
          """
          SELECT
                 h.PART_NO
               , h.HIST_SEQ
               , h.UNIT_PRICE
               , h.CHG_DT
            FROM PART_HIST h
           WHERE h.HIST_SEQ = (
                  SELECT MAX(m.HIST_SEQ)
                    FROM PART_HIST m
                   WHERE m.PART_NO = h.PART_NO
                 )"""),
      same(G05, "칼럼 두 개를 한 쌍으로 IN 비교", "(발주 번호, 줄 번호) 쌍이 서브쿼리 결과에 있는 줄만 봅니다. 복합 키로 찾을 때 씁니다.",
          """
          SELECT
                 l.PO_NO
               , l.LINE_NO
               , l.PART_NO
               , l.QTY
            FROM PO_LINE l
           WHERE (l.PO_NO, l.LINE_NO) IN (
                  SELECT
                         m.PO_NO
                       , MAX(m.LINE_NO)
                    FROM PO_LINE m
                   GROUP BY
                         m.PO_NO
                 )"""),
      ex(G05, "서브쿼리에 이름 붙여 위로 빼기 (WITH)", "긴 서브쿼리를 WITH 로 위에 두고 이름으로 씁니다. 같은 결과를 여러 번 쓸 때도 편합니다.",
          """
          WITH VENDOR_AMT AS (
                SELECT
                       o.VENDOR_CD
                     , SUM(o.TOTAL_AMT) AS SUM_AMT
                  FROM PO o
                 GROUP BY
                       o.VENDOR_CD
               )
          SELECT
                 v.VENDOR_NM
               , a.SUM_AMT
            FROM VENDOR_AMT a, VENDOR v
           WHERE v.VENDOR_CD = a.VENDOR_CD
           ORDER BY
                 a.SUM_AMT DESC""",
          """
          WITH VENDOR_AMT AS (
                SELECT
                       o.VENDOR_CD
                     , SUM(o.TOTAL_AMT) AS SUM_AMT
                  FROM PO o
                 GROUP BY
                       o.VENDOR_CD
               )
          SELECT
                 v.VENDOR_NM
               , a.SUM_AMT
            FROM VENDOR_AMT a
            JOIN VENDOR v
              ON v.VENDOR_CD = a.VENDOR_CD
           ORDER BY
                 a.SUM_AMT DESC"""),
      same(G06, "코드 값에 따라 다른 문자열 보이기 (CASE 값 WHEN)", "상태 코드를 한글로 바꿔 보입니다. 어느 WHEN 에도 안 맞으면 ELSE 값입니다.",
          """
          SELECT
                 p.PART_NO
               , p.STATUS
               , CASE p.STATUS
                   WHEN 'DEV' THEN '개발 중'
                   WHEN 'MP' THEN '양산'
                   WHEN 'EOP' THEN '단종'
                   ELSE '모름'
                 END AS STATUS_NM
            FROM PART p"""),
      same(G06, "조건으로 구간 나누기 (CASE WHEN 조건)", "단가를 구간으로 나눠 등급을 붙입니다. 위에서부터 처음 맞는 WHEN 하나만 적용됩니다.",
          """
          SELECT
                 p.PART_NO
               , p.UNIT_PRICE
               , CASE
                   WHEN p.UNIT_PRICE >= 100000 THEN '고가'
                   WHEN p.UNIT_PRICE >= 10000 THEN '중가'
                   WHEN p.UNIT_PRICE IS NULL THEN '미정'
                   ELSE '저가'
                 END AS PRICE_GRADE
            FROM PART p"""),
      same(G06, "여러 코드를 한 이름으로 합쳐 보이기 (CASE WHEN IN)", "발주 상태를 「진행 중 · 끝남 · 작성 중」 셋으로 줄여 보입니다.",
          """
          SELECT
                 o.PO_NO
               , o.STATUS
               , CASE
                   WHEN o.STATUS IN ('REQUESTED', 'ORDERED') THEN '진행 중'
                   WHEN o.STATUS IN ('RECEIVED', 'CANCELED') THEN '끝남'
                   ELSE '작성 중'
                 END AS STEP_NM
            FROM PO o"""),
      ex(G06, "Y/N 을 문자열로 바꾸기 (DECODE / CASE)", "Oracle 은 DECODE(값, 비교1, 결과1, …, 그 밖) 로 짧게 씁니다. 다른 DB 는 CASE 입니다.",
          """
          SELECT
                 v.VENDOR_CD
               , v.VENDOR_NM
               , DECODE(v.USE_YN, 'Y', '사용', 'N', '미사용', '모름') AS USE_NM
            FROM VENDOR v""",
          """
          SELECT
                 v.VENDOR_CD
               , v.VENDOR_NM
               , CASE v.USE_YN WHEN 'Y' THEN '사용' WHEN 'N' THEN '미사용' ELSE '모름' END AS USE_NM
            FROM VENDOR v"""),
      ex(G06, "NULL 이면 다른 값으로 (NVL / COALESCE)", "비고가 없으면 「-」, 단가가 없으면 0 으로 보입니다.",
          """
          SELECT
                 p.PART_NO
               , NVL(p.REMARK, '-') AS REMARK
               , NVL(p.UNIT_PRICE, 0) AS UNIT_PRICE
            FROM PART p""",
          """
          SELECT
                 p.PART_NO
               , COALESCE(p.REMARK, '-') AS REMARK
               , COALESCE(p.UNIT_PRICE, 0) AS UNIT_PRICE
            FROM PART p"""),
      same(G06, "여러 후보 중 처음으로 값이 있는 것 (COALESCE)", "수정일이 있으면 수정일, 없으면 등록일을 마지막 변경일로 봅니다. 후보를 쉼표로 더 나열할 수 있습니다.",
          """
          SELECT
                 p.PART_NO
               , COALESCE(p.UPD_DT, p.REG_DT) AS LAST_DT
               , COALESCE(p.UPD_ID, p.REG_ID) AS LAST_ID
            FROM PART p"""),
      ex(G06, "값이 있을 때와 없을 때 다른 문자열 (NVL2 / CASE)", "협력사가 정해졌으면 「지정」, 아니면 「미지정」. Oracle 은 NVL2(값, 있을 때, 없을 때) 입니다.",
          """
          SELECT
                 p.PART_NO
               , NVL2(p.VENDOR_CD, '지정', '미지정') AS VENDOR_YN
            FROM PART p""",
          """
          SELECT
                 p.PART_NO
               , CASE WHEN p.VENDOR_CD IS NOT NULL THEN '지정' ELSE '미지정' END AS VENDOR_YN
            FROM PART p"""),
      same(G06, "0 으로 나누기 막기 (NULLIF)", "발주 수량이 0 이면 NULLIF 가 NULL 로 바꿔 에러 대신 NULL 이 나옵니다. NULLIF(a, b) 는 두 값이 같으면 NULL 입니다.",
          """
          SELECT
                 l.PO_NO
               , l.LINE_NO
               , ROUND(100 * l.RCV_QTY / NULLIF(l.QTY, 0), 1) AS RCV_PCT
            FROM PO_LINE l"""),
      same(G06, "NULL 이 낀 계산은 NULL", "단가가 NULL 인 부품은 단가 × 1.1 도 NULL 입니다. 0 으로 보고 계산하려면 NVL · COALESCE 로 먼저 바꿉니다.",
          """
          SELECT
                 p.PART_NO
               , p.UNIT_PRICE
               , p.UNIT_PRICE * 1.1 AS PRICE_WITH_VAT
               , COALESCE(p.UNIT_PRICE, 0) * 1.1 AS PRICE_ZERO_IF_NULL
            FROM PART p
           WHERE p.CAR_TYPE = 'DN8'"""),
      same(G06, "다른 값 찾을 때 NULL 도 포함하기", "협력사가 V1005 가 아닌 부품. <> 만 쓰면 협력사가 NULL 인 부품이 빠지므로 OR … IS NULL 을 더합니다.",
          """
          SELECT
                 p.PART_NO
               , p.VENDOR_CD
            FROM PART p
           WHERE p.CAR_TYPE = 'CN7'
             AND (p.VENDOR_CD <> 'V1005' OR p.VENDOR_CD IS NULL)"""),
      same(G06, "NULL 인 줄 수 세기", "담당자가 없는 이슈 수. COUNT(*) 에서 COUNT(칼럼) 을 빼거나 CASE 로 셉니다.",
          """
          SELECT
                 COUNT(*) AS ALL_CNT
               , COUNT(*) - COUNT(i.OWNER_ID) AS NO_OWNER_CNT
               , SUM(CASE WHEN i.DUE_DT IS NULL THEN 1 ELSE 0 END) AS NO_DUE_CNT
            FROM ISSUE i"""),
      same(G06, "둘 중 큰 값 · 작은 값 (GREATEST / LEAST)", "줄마다 두 칼럼 중 작은 값 · 큰 값을 고릅니다. 값 하나가 NULL 이면 Oracle · MySQL 은 NULL, PostgreSQL 은 NULL 을 빼고 고릅니다.",
          """
          SELECT
                 l.PO_NO
               , l.LINE_NO
               , LEAST(l.QTY, l.RCV_QTY) AS SMALL_QTY
               , GREATEST(l.QTY, l.RCV_QTY) AS BIG_QTY
            FROM PO_LINE l"""),
      ex(G06, "날짜 조건으로 표시 값 정하기 (CASE + 날짜)", "끝나지 않은 이슈 중 기한이 지났으면 「지연」, 아니면 「정상」으로 보입니다.",
          """
          SELECT
                 i.ISSUE_NO
               , i.DUE_DT
               , CASE WHEN i.DUE_DT < TRUNC(SYSDATE) THEN '지연' ELSE '정상' END AS DELAY_NM
            FROM ISSUE i
           WHERE i.STATUS <> 'CLOSE'""",
          """
          SELECT
                 i.ISSUE_NO
               , i.DUE_DT
               , CASE WHEN i.DUE_DT < CURRENT_DATE THEN '지연' ELSE '정상' END AS DELAY_NM
            FROM ISSUE i
           WHERE i.STATUS <> 'CLOSE'"""),
      same(G06, "CASE 결과로 그룹핑해서 세기", "단가 구간마다 부품 수를 셉니다. GROUP BY 에도 같은 CASE 식을 씁니다.",
          """
          SELECT
                 CASE
                   WHEN p.UNIT_PRICE >= 100000 THEN '고가'
                   WHEN p.UNIT_PRICE >= 10000 THEN '중가'
                   ELSE '저가 · 미정'
                 END AS PRICE_GRADE
               , COUNT(*) AS CNT
            FROM PART p
           GROUP BY
                 CASE
                   WHEN p.UNIT_PRICE >= 100000 THEN '고가'
                   WHEN p.UNIT_PRICE >= 10000 THEN '중가'
                   ELSE '저가 · 미정'
                 END
           ORDER BY
                 PRICE_GRADE"""),
      ex(G06, "빈 문자열과 NULL (Oracle 은 '' 가 NULL)", "Oracle 은 빈 문자열을 NULL 로 저장해 IS NULL 로만 찾습니다. PostgreSQL · MySQL 은 '' 와 NULL 이 달라 둘 다 확인합니다.",
          """
          SELECT
                 v.VENDOR_CD
               , v.TEL_NO
            FROM VENDOR v
           WHERE v.TEL_NO IS NULL""",
          """
          SELECT
                 v.VENDOR_CD
               , v.TEL_NO
            FROM VENDOR v
           WHERE v.TEL_NO IS NULL
              OR v.TEL_NO = ''"""),
      ex(G07, "오늘 날짜와 지금 시각", "Oracle 은 SYSDATE(날짜 + 시각), TRUNC(SYSDATE) 가 오늘 0시입니다. PostgreSQL · MySQL 은 NOW() · CURRENT_DATE 입니다.",
          """
          SELECT
                 SYSDATE AS NOW_DT
               , TRUNC(SYSDATE) AS TODAY_DT
            FROM DUAL""",
          """
          SELECT
                 NOW() AS NOW_DT
               , CURRENT_DATE AS TODAY_DT"""),
      ex(G07, "오늘 등록한 것 (날짜 칼럼에 시각이 있을 때)", "등록일에 시각이 들어 있으므로 「오늘 0시 이상, 내일 0시 미만」으로 찾습니다. = 로 비교하면 한 건도 안 나옵니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.REG_DT
            FROM PART p
           WHERE p.REG_DT >= TRUNC(SYSDATE)
             AND p.REG_DT < TRUNC(SYSDATE) + 1""",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.REG_DT
            FROM PART p
           WHERE p.REG_DT >= CURRENT_DATE
             AND p.REG_DT < CURRENT_DATE + 1"""),
      ex(G07, "날짜를 지정해서 그날 것만 (날짜 리터럴)", "발주일이 2026-12-01 인 발주. Oracle 은 TO_DATE, PostgreSQL · MySQL 은 DATE '…' 로 날짜 값을 씁니다. 날짜를 바꿔 쓰세요.",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
            FROM PO o
           WHERE o.PO_DT = TO_DATE('2026-12-01', 'YYYY-MM-DD')""",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
            FROM PO o
           WHERE o.PO_DT = DATE '2026-12-01'"""),
      ex(G07, "최근 7일 동안 등록한 것", "오늘을 포함해 7일(오늘 - 6일 0시부터). 숫자를 바꾸면 기간이 바뀝니다.",
          """
          SELECT
                 i.ISSUE_NO
               , i.TITLE
               , i.REG_DT
            FROM ISSUE i
           WHERE i.REG_DT >= TRUNC(SYSDATE) - 6""",
          """
          SELECT
                 i.ISSUE_NO
               , i.TITLE
               , i.REG_DT
            FROM ISSUE i
           WHERE i.REG_DT >= CURRENT_DATE - 6"""),
      ex(G07, "이번 달 것", "이번 달 1일 0시 이상, 다음 달 1일 0시 미만.",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
            FROM PO o
           WHERE o.PO_DT >= TRUNC(SYSDATE, 'MM')
             AND o.PO_DT < ADD_MONTHS(TRUNC(SYSDATE, 'MM'), 1)""",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
            FROM PO o
           WHERE o.PO_DT >= DATE_TRUNC('MONTH', CURRENT_DATE)
             AND o.PO_DT < DATE_TRUNC('MONTH', CURRENT_DATE) + INTERVAL '1 MONTH'"""),
      ex(G07, "지난달 것", "지난달 1일 이상, 이번 달 1일 미만.",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
            FROM PO o
           WHERE o.PO_DT >= ADD_MONTHS(TRUNC(SYSDATE, 'MM'), -1)
             AND o.PO_DT < TRUNC(SYSDATE, 'MM')""",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
            FROM PO o
           WHERE o.PO_DT >= DATE_TRUNC('MONTH', CURRENT_DATE) - INTERVAL '1 MONTH'
             AND o.PO_DT < DATE_TRUNC('MONTH', CURRENT_DATE)"""),
      ex(G07, "올해 것", "올해 1월 1일 이상, 내년 1월 1일 미만.",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
            FROM PO o
           WHERE o.PO_DT >= TRUNC(SYSDATE, 'YYYY')
             AND o.PO_DT < ADD_MONTHS(TRUNC(SYSDATE, 'YYYY'), 12)""",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
            FROM PO o
           WHERE o.PO_DT >= DATE_TRUNC('YEAR', CURRENT_DATE)
             AND o.PO_DT < DATE_TRUNC('YEAR', CURRENT_DATE) + INTERVAL '1 YEAR'"""),
      same(G07, "날짜를 문자열로 바꾸기 (YYYY-MM-DD)", "날짜를 원하는 포맷의 문자열로 바꿉니다. 포맷을 'YYYYMMDD' · 'YYYY.MM.DD' 로 바꿔 씁니다.",
          """
          SELECT
                 o.PO_NO
               , TO_CHAR(o.PO_DT, 'YYYY-MM-DD') AS PO_DT_STR
               , TO_CHAR(o.PO_DT, 'YYYYMMDD') AS PO_YMD
            FROM PO o"""),
      same(G07, "시각까지 문자열로 바꾸기 (HH24:MI:SS)", "등록일을 시 · 분 · 초까지 보입니다. HH24 는 24시간, MI 는 분입니다(MM 은 월).",
          """
          SELECT
                 p.PART_NO
               , TO_CHAR(p.REG_DT, 'YYYY-MM-DD HH24:MI:SS') AS REG_DT_STR
            FROM PART p"""),
      same(G07, "문자열을 날짜로 바꾸기 (TO_DATE)", "화면에서 받은 '2026-12-01' 문자열을 날짜로 바꿔 비교합니다. PostgreSQL 은 CAST(… AS DATE) 도 됩니다.",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
            FROM PO o
           WHERE o.PO_DT >= TO_DATE(:fromDt, 'YYYY-MM-DD')"""),
      same(G07, "며칠 뒤 · 며칠 전 날짜 (날짜 + 숫자)", "발주일의 7일 뒤와 3일 전. 날짜에 숫자를 더하고 빼면 일 단위입니다.",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
               , o.PO_DT + 7 AS AFTER_7D
               , o.PO_DT - 3 AS BEFORE_3D
            FROM PO o"""),
      ex(G07, "몇 달 뒤 · 몇 달 전 날짜 (ADD_MONTHS / INTERVAL)", "발주일의 3달 뒤와 1달 전. 말일은 그 달의 말일로 맞춰집니다.",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
               , ADD_MONTHS(o.PO_DT, 3) AS AFTER_3M
               , ADD_MONTHS(o.PO_DT, -1) AS BEFORE_1M
            FROM PO o""",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
               , CAST(o.PO_DT + INTERVAL '3 MONTHS' AS DATE) AS AFTER_3M
               , CAST(o.PO_DT - INTERVAL '1 MONTH' AS DATE) AS BEFORE_1M
            FROM PO o"""),
      same(G07, "두 날짜 사이 일수 (날짜 - 날짜)", "발주일부터 납기까지 며칠인지 계산합니다.",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
               , o.DUE_DT
               , o.DUE_DT - o.PO_DT AS LEAD_DAYS
            FROM PO o"""),
      ex(G07, "오늘까지 지난 일수 (시각 떼고 계산)", "등록한 지 며칠 지났는지. 시각이 있는 칼럼은 날짜만 남긴 뒤 뺍니다.",
          """
          SELECT
                 i.ISSUE_NO
               , i.REG_DT
               , TRUNC(SYSDATE) - TRUNC(i.REG_DT) AS PASS_DAYS
            FROM ISSUE i""",
          """
          SELECT
                 i.ISSUE_NO
               , i.REG_DT
               , CURRENT_DATE - CAST(i.REG_DT AS DATE) AS PASS_DAYS
            FROM ISSUE i"""),
      ex(G07, "두 날짜 사이 개월 수 (MONTHS_BETWEEN)", "협력사를 등록한 지 몇 달 지났는지(꽉 찬 달만).",
          """
          SELECT
                 v.VENDOR_CD
               , v.REG_DT
               , TRUNC(MONTHS_BETWEEN(SYSDATE, v.REG_DT)) AS PASS_MONTHS
            FROM VENDOR v""",
          """
          SELECT
                 v.VENDOR_CD
               , v.REG_DT
               , EXTRACT(YEAR FROM AGE(NOW(), v.REG_DT)) * 12 + EXTRACT(MONTH FROM AGE(NOW(), v.REG_DT)) AS PASS_MONTHS
            FROM VENDOR v"""),
      ex(G07, "시각을 떼고 날짜만 남기기 (TRUNC / CAST AS DATE)", "등록일에서 시 · 분 · 초를 버립니다. 날짜별로 그룹핑하거나 날짜끼리 비교할 때 씁니다.",
          """
          SELECT
                 p.PART_NO
               , p.REG_DT
               , TRUNC(p.REG_DT) AS REG_DAY
            FROM PART p""",
          """
          SELECT
                 p.PART_NO
               , p.REG_DT
               , CAST(p.REG_DT AS DATE) AS REG_DAY
            FROM PART p"""),
      ex(G07, "그 달의 첫날 · 마지막 날", "발주일이 든 달의 1일과 말일.",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
               , TRUNC(o.PO_DT, 'MM') AS MONTH_FIRST
               , LAST_DAY(o.PO_DT) AS MONTH_LAST
            FROM PO o""",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
               , CAST(DATE_TRUNC('MONTH', o.PO_DT) AS DATE) AS MONTH_FIRST
               , CAST(DATE_TRUNC('MONTH', o.PO_DT) + INTERVAL '1 MONTH' - INTERVAL '1 DAY' AS DATE) AS MONTH_LAST
            FROM PO o"""),
      same(G07, "연 · 월 · 일을 숫자로 꺼내기 (EXTRACT)", "발주일에서 연도 · 월 · 일을 따로 꺼냅니다.",
          """
          SELECT
                 o.PO_NO
               , EXTRACT(YEAR FROM o.PO_DT) AS PO_YEAR
               , EXTRACT(MONTH FROM o.PO_DT) AS PO_MONTH
               , EXTRACT(DAY FROM o.PO_DT) AS PO_DAY
            FROM PO o"""),
      ex(G07, "요일 구하기 (월 = 1 … 일 = 7)", "발주일이 무슨 요일인지 숫자로 구합니다. Oracle 의 TO_CHAR(날짜, 'D') 는 DB 설정에 따라 달라지므로 주의 월요일('IW')과의 차이로 구합니다.",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
               , TRUNC(o.PO_DT) - TRUNC(o.PO_DT, 'IW') + 1 AS DOW_NO
            FROM PO o""",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
               , EXTRACT(ISODOW FROM o.PO_DT) AS DOW_NO
            FROM PO o"""),
      ex(G07, "요일 이름 붙이기 (월 · 화 · 수 …)", "요일 번호를 한글 요일로 바꿉니다.",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
               , SUBSTR('월화수목금토일', TRUNC(o.PO_DT) - TRUNC(o.PO_DT, 'IW') + 1, 1) AS DOW_NM
            FROM PO o""",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
               , SUBSTR('월화수목금토일', CAST(EXTRACT(ISODOW FROM o.PO_DT) AS INTEGER), 1) AS DOW_NM
            FROM PO o"""),
      same(G07, "분기 구하기", "발주일이 몇 분기인지 구합니다.",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
               , TO_CHAR(o.PO_DT, 'YYYY') || '-Q' || TO_CHAR(o.PO_DT, 'Q') AS PO_QUARTER
            FROM PO o"""),
      ex(G07, "그 주의 월요일 구하기", "발주일이 든 주의 월요일. 주별로 그룹핑할 때 기준 날짜로 씁니다.",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
               , TRUNC(o.PO_DT, 'IW') AS WEEK_MONDAY
            FROM PO o""",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
               , CAST(DATE_TRUNC('WEEK', o.PO_DT) AS DATE) AS WEEK_MONDAY
            FROM PO o"""),
      ex(G07, "날짜별 건수 (시각을 떼고 그룹핑)", "최근 30일 동안 날마다 이슈가 몇 건 등록됐는지 셉니다.",
          """
          SELECT
                 TRUNC(i.REG_DT) AS REG_DAY
               , COUNT(*) AS CNT
            FROM ISSUE i
           WHERE i.REG_DT >= TRUNC(SYSDATE) - 29
           GROUP BY
                 TRUNC(i.REG_DT)
           ORDER BY
                 REG_DAY""",
          """
          SELECT
                 CAST(i.REG_DT AS DATE) AS REG_DAY
               , COUNT(*) AS CNT
            FROM ISSUE i
           WHERE i.REG_DT >= CURRENT_DATE - 29
           GROUP BY
                 CAST(i.REG_DT AS DATE)
           ORDER BY
                 REG_DAY"""),
      ex(G07, "납기까지 남은 일수 (D-day)", "납기에서 오늘을 뺍니다. 음수면 납기가 지난 것입니다.",
          """
          SELECT
                 o.PO_NO
               , o.DUE_DT
               , o.DUE_DT - TRUNC(SYSDATE) AS REMAIN_DAYS
            FROM PO o
           WHERE o.STATUS = 'ORDERED'""",
          """
          SELECT
                 o.PO_NO
               , o.DUE_DT
               , o.DUE_DT - CURRENT_DATE AS REMAIN_DAYS
            FROM PO o
           WHERE o.STATUS = 'ORDERED'"""),
      same(G08, "문자열 이어 붙이기 (||)", "코드와 이름을 한 칼럼으로 붙여 보입니다. MySQL 은 CONCAT 입니다.",
          """
          SELECT
                 v.VENDOR_CD || ' ' || v.VENDOR_NM AS VENDOR_LABEL
            FROM VENDOR v"""),
      same(G08, "앞에서 몇 자리 자르기 (SUBSTR)", "품번 앞 5자리. SUBSTR(문자열, 시작 위치, 길이) 이고 위치는 1부터입니다.",
          """
          SELECT
                 p.PART_NO
               , SUBSTR(p.PART_NO, 1, 5) AS FRONT_NO
               , SUBSTR(p.PART_NO, 7) AS BACK_NO
            FROM PART p"""),
      ex(G08, "뒤에서 몇 자리 자르기", "발주 번호 끝 4자리(일련번호). Oracle 은 SUBSTR 에 음수, PostgreSQL · MySQL 은 RIGHT 입니다.",
          """
          SELECT
                 o.PO_NO
               , SUBSTR(o.PO_NO, -4) AS SEQ_NO
            FROM PO o""",
          """
          SELECT
                 o.PO_NO
               , RIGHT(o.PO_NO, 4) AS SEQ_NO
            FROM PO o"""),
      ex(G08, "구분자 앞 · 뒤 꺼내기 (이메일의 아이디 · 도메인)", "@ 위치를 찾아 앞뒤를 자릅니다. PostgreSQL 은 SPLIT_PART 로 짧게 씁니다.",
          """
          SELECT
                 u.EMAIL
               , SUBSTR(u.EMAIL, 1, INSTR(u.EMAIL, '@') - 1) AS MAIL_ID
               , SUBSTR(u.EMAIL, INSTR(u.EMAIL, '@') + 1) AS MAIL_DOMAIN
            FROM USERS u
           WHERE u.EMAIL LIKE '%@%'""",
          """
          SELECT
                 u.EMAIL
               , SPLIT_PART(u.EMAIL, '@', 1) AS MAIL_ID
               , SPLIT_PART(u.EMAIL, '@', 2) AS MAIL_DOMAIN
            FROM USERS u
           WHERE u.EMAIL LIKE '%@%'"""),
      same(G08, "대문자 · 소문자로 바꾸기 (UPPER / LOWER)", "이메일을 소문자로, 품명을 대문자로 바꿔 보입니다.",
          """
          SELECT
                 u.USER_ID
               , LOWER(u.EMAIL) AS EMAIL_LOWER
               , UPPER(u.USER_ID) AS USER_ID_UPPER
            FROM USERS u"""),
      same(G08, "앞뒤 공백 없애기 (TRIM)", "이름 앞뒤에 잘못 들어간 공백을 뺍니다. 왼쪽만은 LTRIM, 오른쪽만은 RTRIM 입니다.",
          """
          SELECT
                 v.VENDOR_CD
               , '[' || v.VENDOR_NM || ']' AS RAW_NM
               , '[' || TRIM(v.VENDOR_NM) || ']' AS TRIM_NM
            FROM VENDOR v"""),
      same(G08, "문자 수 세기 (LENGTH)", "품명이 몇 문자인지 셉니다. 한글도 한 문자로 셉니다(바이트 수는 Oracle LENGTHB, PostgreSQL OCTET_LENGTH).",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , LENGTH(p.PART_NM) AS NM_LEN
            FROM PART p"""),
      ex(G08, "자릿수 맞춰 0 채우기 (LPAD)", "줄 번호를 세 자리(001)로 맞춥니다. 채번한 숫자를 번호 문자열로 만들 때 씁니다.",
          """
          SELECT
                 l.PO_NO
               , l.LINE_NO
               , LPAD(l.LINE_NO, 3, '0') AS LINE_NO_STR
            FROM PO_LINE l""",
          """
          SELECT
                 l.PO_NO
               , l.LINE_NO
               , LPAD(CAST(l.LINE_NO AS VARCHAR), 3, '0') AS LINE_NO_STR
            FROM PO_LINE l"""),
      same(G08, "문자열 일부를 다른 문자열로 바꾸기 (REPLACE)", "품번의 하이픈을 없앱니다. 세 번째 값을 다른 문자열로 바꾸면 치환입니다.",
          """
          SELECT
                 p.PART_NO
               , REPLACE(p.PART_NO, '-', '') AS PART_NO_PLAIN
            FROM PART p"""),
      ex(G08, "문자열이 들어 있는 위치 찾기 (INSTR / STRPOS)", "품번에서 하이픈이 몇 번째에 있는지 찾습니다. 없으면 0 입니다.",
          """
          SELECT
                 p.PART_NO
               , INSTR(p.PART_NO, '-') AS DASH_POS
            FROM PART p""",
          """
          SELECT
                 p.PART_NO
               , STRPOS(p.PART_NO, '-') AS DASH_POS
            FROM PART p"""),
      ex(G08, "파일 이름에서 확장자 꺼내기", "마지막 점 뒤를 잘라 소문자로 맞춥니다.",
          """
          SELECT
                 a.FILE_NM
               , LOWER(SUBSTR(a.FILE_NM, INSTR(a.FILE_NM, '.', -1) + 1)) AS FILE_EXT
            FROM ATTACH a""",
          """
          SELECT
                 a.FILE_NM
               , LOWER(SUBSTRING(a.FILE_NM FROM '[^.]+$')) AS FILE_EXT
            FROM ATTACH a"""),
      same(G08, "숫자에 천 단위 쉼표 넣기", "금액을 1,234,567 포맷의 문자열로 바꿉니다. FM 은 앞 공백을 없앱니다.",
          """
          SELECT
                 o.PO_NO
               , TO_CHAR(o.TOTAL_AMT, 'FM999,999,999,990') AS TOTAL_AMT_STR
            FROM PO o"""),
      same(G08, "소수 자릿수 고정해서 보이기", "무게를 소수 둘째 자리까지(0.40) 맞춰 문자열로 바꿉니다.",
          """
          SELECT
                 p.PART_NO
               , p.WEIGHT
               , TO_CHAR(p.WEIGHT, 'FM9990.00') AS WEIGHT_STR
            FROM PART p
           WHERE p.WEIGHT IS NOT NULL"""),
      ex(G08, "문자열을 숫자로 바꾸기", "발주 번호 끝 4자리를 숫자로 바꿔 1 을 더합니다. Oracle 은 TO_NUMBER, 다른 DB 는 CAST 입니다.",
          """
          SELECT
                 o.PO_NO
               , TO_NUMBER(SUBSTR(o.PO_NO, -4)) + 1 AS NEXT_SEQ
            FROM PO o""",
          """
          SELECT
                 o.PO_NO
               , CAST(RIGHT(o.PO_NO, 4) AS INTEGER) + 1 AS NEXT_SEQ
            FROM PO o"""),
      same(G08, "반올림 (ROUND)", "단가를 백 원 단위(-2) · 소수 첫째 자리(1)로 반올림합니다. 자릿수가 음수면 정수 쪽 자리입니다.",
          """
          SELECT
                 p.PART_NO
               , p.UNIT_PRICE
               , ROUND(p.UNIT_PRICE, -2) AS ROUND_100
               , ROUND(p.UNIT_PRICE * 1.1, 1) AS VAT_PRICE
            FROM PART p
           WHERE p.UNIT_PRICE IS NOT NULL"""),
      same(G08, "버림 · 올림 (TRUNC / FLOOR / CEIL)", "단가의 10% 를 버림 · 올림 합니다.",
          """
          SELECT
                 p.PART_NO
               , p.UNIT_PRICE * 0.1 AS RAW_VAL
               , FLOOR(p.UNIT_PRICE * 0.1) AS FLOOR_VAL
               , CEIL(p.UNIT_PRICE * 0.1) AS CEIL_VAL
               , TRUNC(p.UNIT_PRICE * 0.1, 1) AS TRUNC_1
            FROM PART p
           WHERE p.PART_TYPE = 'INJ'"""),
      same(G08, "나머지 (MOD)", "수량을 30개 들이 상자로 나눈 몫과 나머지.",
          """
          SELECT
                 l.PO_NO
               , l.LINE_NO
               , l.QTY
               , FLOOR(l.QTY / 30) AS BOX_CNT
               , MOD(l.QTY, 30) AS REST_QTY
            FROM PO_LINE l"""),
      same(G08, "비율(%) 구하기", "입고 수량 ÷ 발주 수량 × 100 을 소수 첫째 자리까지. PostgreSQL 은 정수끼리 나누면 소수를 버리므로 100.0 을 먼저 곱합니다.",
          """
          SELECT
                 l.PO_NO
               , l.LINE_NO
               , l.QTY
               , l.RCV_QTY
               , ROUND(100.0 * l.RCV_QTY / l.QTY, 1) AS RCV_PCT
            FROM PO_LINE l
           WHERE l.QTY > 0"""),
      ex(G08, "절댓값 · 차이 (ABS)", "발주 단가와 부품 기준 단가의 차이를 부호 없이 봅니다.",
          """
          SELECT
                 l.PO_NO
               , l.PART_NO
               , l.UNIT_PRICE AS PO_PRICE
               , p.UNIT_PRICE AS STD_PRICE
               , ABS(l.UNIT_PRICE - p.UNIT_PRICE) AS DIFF_PRICE
            FROM PO_LINE l, PART p
           WHERE p.PART_NO = l.PART_NO
             AND l.UNIT_PRICE <> p.UNIT_PRICE""",
          """
          SELECT
                 l.PO_NO
               , l.PART_NO
               , l.UNIT_PRICE AS PO_PRICE
               , p.UNIT_PRICE AS STD_PRICE
               , ABS(l.UNIT_PRICE - p.UNIT_PRICE) AS DIFF_PRICE
            FROM PO_LINE l
            JOIN PART p
              ON p.PART_NO = l.PART_NO
           WHERE l.UNIT_PRICE <> p.UNIT_PRICE"""),
      ex(G08, "문자열이 들어 있는지 확인 (INSTR > 0)", "파일 이름에 「견적서」가 들어 있는 첨부. LIKE '%견적서%' 와 같은 결과입니다.",
          """
          SELECT
                 a.ATTACH_ID
               , a.FILE_NM
            FROM ATTACH a
           WHERE INSTR(a.FILE_NM, '견적서') > 0""",
          """
          SELECT
                 a.ATTACH_ID
               , a.FILE_NM
            FROM ATTACH a
           WHERE STRPOS(a.FILE_NM, '견적서') > 0"""),
      same(G08, "긴 문자열을 줄여 보이기 (앞 10자 + …)", "제목이 10자를 넘으면 앞 10자만 보이고 … 를 붙입니다.",
          """
          SELECT
                 a.APPR_NO
               , CASE WHEN LENGTH(a.TITLE) > 10 THEN SUBSTR(a.TITLE, 1, 10) || '…' ELSE a.TITLE END AS SHORT_TITLE
            FROM APPROVAL a"""),
      same(G09, "두 조회 결과를 위아래로 붙이기 (UNION ALL)", "부품과 협력사를 한 목록으로 봅니다. 칼럼 수와 타입이 같아야 하고 겹치는 줄도 그대로 둡니다.",
          """
          SELECT
                 'PART' AS DATA_TYPE
               , p.PART_NO AS CD
               , p.PART_NM AS NM
            FROM PART p
           WHERE p.CAR_TYPE = 'NX4'
           UNION ALL
          SELECT
                 'VENDOR'
               , v.VENDOR_CD
               , v.VENDOR_NM
            FROM VENDOR v"""),
      same(G09, "붙이면서 겹치는 줄은 하나로 (UNION)", "발주 담당자와 이슈 담당자를 합쳐 한 번씩만 봅니다. UNION 은 겹치는 줄을 없애느라 정렬 비용이 듭니다.",
          """
          SELECT
                 o.BUYER_ID AS USER_ID
            FROM PO o
           UNION
          SELECT
                 i.OWNER_ID
            FROM ISSUE i
           WHERE i.OWNER_ID IS NOT NULL"""),
      ex(G09, "앞 결과에서 뒤 결과를 빼기 (MINUS / EXCEPT)", "부품 테이블의 품번 중 BOM 자품목으로 쓰이지 않은 것. Oracle 은 MINUS, PostgreSQL · MySQL(8.0.31 이상) 은 EXCEPT 입니다.",
          """
          SELECT
                 p.PART_NO
            FROM PART p
           MINUS
          SELECT
                 b.CHILD_PART_NO
            FROM BOM b""",
          """
          SELECT
                 p.PART_NO
            FROM PART p
          EXCEPT
          SELECT
                 b.CHILD_PART_NO
            FROM BOM b"""),
      same(G09, "양쪽에 모두 있는 것만 (INTERSECT)", "발주도 되고 이슈도 있는 품번.",
          """
          SELECT
                 l.PART_NO
            FROM PO_LINE l
          INTERSECT
          SELECT
                 i.PART_NO
            FROM ISSUE i"""),
      same(G09, "붙인 결과를 정렬하기 (UNION 뒤 ORDER BY)", "ORDER BY 는 맨 끝에 한 번만 쓰고 첫 SELECT 의 별칭으로 정렬합니다.",
          """
          SELECT
                 o.PO_NO AS DOC_NO
               , o.REG_DT
            FROM PO o
           WHERE o.REG_ID = 'kdy01'
           UNION ALL
          SELECT
                 i.ISSUE_NO
               , i.REG_DT
            FROM ISSUE i
           WHERE i.REG_ID = 'ycw07'
           ORDER BY
                 REG_DT DESC"""),
      same(G09, "붙인 결과를 다시 집계하기 (UNION ALL 을 인라인 뷰로)", "발주 건수와 이슈 건수를 사용자별로 합칩니다. UNION ALL 결과를 괄호로 감싸 테이블처럼 씁니다.",
          """
          SELECT
                 t.USER_ID
               , COUNT(*) AS DOC_CNT
            FROM (
                  SELECT o.REG_ID AS USER_ID
                    FROM PO o
                   UNION ALL
                  SELECT i.REG_ID
                    FROM ISSUE i
                 ) t
           GROUP BY
                 t.USER_ID
           ORDER BY
                 t.USER_ID"""),
      same(G10, "한 줄 넣기 (INSERT)", "칼럼 이름과 값을 같은 순서로 나열합니다. 칼럼 이름을 적어 두면 테이블에 칼럼이 늘어도 깨지지 않습니다.",
          """
          INSERT INTO COMMON_CODE (GRP_CD, CD, CD_NM, SORT_SEQ, USE_YN)
          VALUES ('PART_TYPE', 'GLASS', '유리', 7, 'Y')"""),
      ex(G10, "오늘 날짜 · 지금 시각을 넣기", "등록일에 DB 의 지금 시각을 넣습니다. Oracle 은 SYSDATE, PostgreSQL · MySQL 은 NOW() 입니다.",
          """
          INSERT INTO DEPT (DEPT_CD, DEPT_NM, UP_DEPT_CD, SORT_SEQ, USE_YN)
          VALUES ('D130', '구매3팀', 'D100', 3, 'Y');

          INSERT INTO USERS (USER_ID, USER_NM, DEPT_CD, EMAIL, ROLE_CD, USE_YN, LAST_LOGIN_DT)
          VALUES ('nsh11', '남시후', 'D130', 'nsh11@example.com', 'BUYER', 'Y', SYSDATE)""",
          """
          INSERT INTO DEPT (DEPT_CD, DEPT_NM, UP_DEPT_CD, SORT_SEQ, USE_YN)
          VALUES ('D130', '구매3팀', 'D100', 3, 'Y');

          INSERT INTO USERS (USER_ID, USER_NM, DEPT_CD, EMAIL, ROLE_CD, USE_YN, LAST_LOGIN_DT)
          VALUES ('nsh11', '남시후', 'D130', 'nsh11@example.com', 'BUYER', 'Y', NOW())"""),
      ex(G10, "문자열로 받은 날짜를 넣기", "화면에서 받은 '2026-12-31' 을 날짜 칼럼에 넣습니다.",
          """
          INSERT INTO PO (PO_NO, VENDOR_CD, PO_DT, DUE_DT, STATUS, TOTAL_AMT, BUYER_ID, DEL_YN, REG_ID, REG_DT)
          VALUES ('PO-2026-0201', 'V1001', TRUNC(SYSDATE), TO_DATE('2026-12-31', 'YYYY-MM-DD'), 'DRAFT', 0, 'kdy01', 'N', 'kdy01', SYSDATE)""",
          """
          INSERT INTO PO (PO_NO, VENDOR_CD, PO_DT, DUE_DT, STATUS, TOTAL_AMT, BUYER_ID, DEL_YN, REG_ID, REG_DT)
          VALUES ('PO-2026-0201', 'V1001', CURRENT_DATE, DATE '2026-12-31', 'DRAFT', 0, 'kdy01', 'N', 'kdy01', NOW())"""),
      ex(G10, "공통코드 여러 줄을 한 번에 넣기", "Oracle 은 INSERT ALL … SELECT 1 FROM DUAL, PostgreSQL · MySQL 은 VALUES 뒤에 줄을 쉼표로 잇습니다.",
          """
          INSERT ALL
            INTO COMMON_CODE (GRP_CD, CD, CD_NM, SORT_SEQ, USE_YN) VALUES ('UNIT', 'EA', '개', 1, 'Y')
            INTO COMMON_CODE (GRP_CD, CD, CD_NM, SORT_SEQ, USE_YN) VALUES ('UNIT', 'SET', '세트', 2, 'Y')
            INTO COMMON_CODE (GRP_CD, CD, CD_NM, SORT_SEQ, USE_YN) VALUES ('UNIT', 'KG', '킬로그램', 3, 'Y')
          SELECT 1 FROM DUAL""",
          """
          INSERT INTO COMMON_CODE (GRP_CD, CD, CD_NM, SORT_SEQ, USE_YN)
          VALUES ('UNIT', 'EA', '개', 1, 'Y')
               , ('UNIT', 'SET', '세트', 2, 'Y')
               , ('UNIT', 'KG', '킬로그램', 3, 'Y')"""),
      ex(G10, "조회한 결과를 그대로 넣기 (INSERT SELECT)", "부품의 지금 값을 이력 테이블에 복사합니다. VALUES 대신 SELECT 를 씁니다.",
          """
          INSERT INTO PART_HIST (PART_NO, HIST_SEQ, PART_NM, UNIT_PRICE, STATUS, CHG_TYPE, CHG_ID, CHG_DT)
          SELECT
                 p.PART_NO
               , 1
               , p.PART_NM
               , p.UNIT_PRICE
               , p.STATUS
               , 'C'
               , p.REG_ID
               , SYSDATE
            FROM PART p
           WHERE p.CAR_TYPE = 'DN8'""",
          """
          INSERT INTO PART_HIST (PART_NO, HIST_SEQ, PART_NM, UNIT_PRICE, STATUS, CHG_TYPE, CHG_ID, CHG_DT)
          SELECT
                 p.PART_NO
               , 1
               , p.PART_NM
               , p.UNIT_PRICE
               , p.STATUS
               , 'C'
               , p.REG_ID
               , NOW()
            FROM PART p
           WHERE p.CAR_TYPE = 'DN8'"""),
      ex(G10, "같은 키가 없을 때만 넣기 (INSERT … WHERE NOT EXISTS)", "이미 있는 코드는 건너뛰고 없는 코드만 넣습니다. 여러 번 실행해도 중복 에러가 나지 않습니다.",
          """
          INSERT INTO COMMON_CODE (GRP_CD, CD, CD_NM, SORT_SEQ, USE_YN)
          SELECT
                 'PART_TYPE'
               , 'INJ'
               , '사출'
               , 3
               , 'Y'
            FROM DUAL
           WHERE NOT EXISTS (
                  SELECT 1
                    FROM COMMON_CODE c
                   WHERE c.GRP_CD = 'PART_TYPE'
                     AND c.CD = 'INJ'
                 )""",
          """
          INSERT INTO COMMON_CODE (GRP_CD, CD, CD_NM, SORT_SEQ, USE_YN)
          SELECT
                 'PART_TYPE'
               , 'INJ'
               , '사출'
               , 3
               , 'Y'
           WHERE NOT EXISTS (
                  SELECT 1
                    FROM COMMON_CODE c
                   WHERE c.GRP_CD = 'PART_TYPE'
                     AND c.CD = 'INJ'
                 )"""),
      same(G10, "칼럼 하나 수정하기 (UPDATE)", "부품 한 건의 상태를 바꿉니다. WHERE 를 빼면 테이블 전체가 바뀌니 꼭 확인하세요.",
          """
          UPDATE PART
             SET STATUS = 'MP'
           WHERE PART_NO = '58110-N9100'"""),
      ex(G10, "칼럼 여러 개를 한 번에 수정하기", "SET 뒤에 칼럼 = 값 을 쉼표로 나열합니다.",
          """
          UPDATE PART
             SET UNIT_PRICE = 24000
               , REMARK = '단가 재협의'
               , UPD_ID = 'kdy01'
               , UPD_DT = SYSDATE
           WHERE PART_NO = '52720-P2100'""",
          """
          UPDATE PART
             SET UNIT_PRICE = 24000
               , REMARK = '단가 재협의'
               , UPD_ID = 'kdy01'
               , UPD_DT = NOW()
           WHERE PART_NO = '52720-P2100'"""),
      same(G10, "지금 값에 계산해서 수정하기 (단가 3% 인상)", "한 협력사 부품의 단가를 3% 올리고 원 단위로 반올림합니다.",
          """
          UPDATE PART
             SET UNIT_PRICE = ROUND(UNIT_PRICE * 1.03, 0)
           WHERE VENDOR_CD = 'V1003'
             AND STATUS = 'MP'"""),
      same(G10, "값을 비우기 (NULL 로 수정)", "비고를 지웁니다. 빈 문자열이 아니라 NULL 을 넣습니다.",
          """
          UPDATE PART
             SET REMARK = NULL
           WHERE PART_NO = '52950-P2300'"""),
      ex(G10, "줄마다 다른 값으로 수정하기 (UPDATE + CASE)", "이슈 심각도에 따라 기한을 다르게 줍니다. 한 문장으로 여러 경우를 처리합니다.",
          """
          UPDATE ISSUE
             SET DUE_DT = TRUNC(REG_DT) + CASE SEVERITY WHEN 'S1' THEN 3 WHEN 'S2' THEN 7 ELSE 14 END
           WHERE STATUS = 'OPEN'""",
          """
          UPDATE ISSUE
             SET DUE_DT = CAST(REG_DT AS DATE) + CASE SEVERITY WHEN 'S1' THEN 3 WHEN 'S2' THEN 7 ELSE 14 END
           WHERE STATUS = 'OPEN'"""),
      ex(G10, "다른 테이블 값으로 수정하기", "발주 상세의 단가를 부품 테이블의 기준 단가로 맞춥니다. Oracle 은 서브쿼리, PostgreSQL 은 UPDATE … FROM, MySQL 은 UPDATE … JOIN 입니다.",
          """
          UPDATE PO_LINE l
             SET l.UNIT_PRICE = (
                  SELECT p.UNIT_PRICE
                    FROM PART p
                   WHERE p.PART_NO = l.PART_NO
                 )
           WHERE l.PO_NO = 'PO-2026-0101'
             AND EXISTS (
                  SELECT 1
                    FROM PART p
                   WHERE p.PART_NO = l.PART_NO
                 )""",
          """
          UPDATE PO_LINE l
             SET UNIT_PRICE = p.UNIT_PRICE
            FROM PART p
           WHERE p.PART_NO = l.PART_NO
             AND l.PO_NO = 'PO-2026-0101'"""),
      same(G10, "서브쿼리로 고른 줄만 수정하기 (UPDATE … WHERE IN)", "미사용 협력사의 부품을 모두 미사용으로 바꿉니다.",
          """
          UPDATE PART
             SET USE_YN = 'N'
           WHERE VENDOR_CD IN (
                  SELECT v.VENDOR_CD
                    FROM VENDOR v
                   WHERE v.USE_YN = 'N'
                 )"""),
      same(G10, "조건에 맞는 줄 지우기 (DELETE)", "발주 한 건의 상세를 모두 지웁니다. 지우기 전에 같은 WHERE 로 SELECT 해서 건수를 확인하세요.",
          """
          DELETE FROM PO_LINE
           WHERE PO_NO = 'PO-2026-0114'"""),
      same(G10, "서브쿼리 조건으로 지우기 (DELETE … WHERE NOT EXISTS)", "헤더(발주)가 없는 상세를 지웁니다.",
          """
          DELETE FROM PO_LINE l
           WHERE NOT EXISTS (
                  SELECT 1
                    FROM PO o
                   WHERE o.PO_NO = l.PO_NO
                 )"""),
      ex(G10, "있으면 수정하고 없으면 넣기 — 한 줄 (MERGE / upsert)", "공통코드 한 줄을 저장합니다. Oracle 은 MERGE … USING DUAL, PostgreSQL 은 ON CONFLICT, MySQL 은 ON DUPLICATE KEY UPDATE 입니다(키에 PK · UNIQUE 가 있어야 함).",
          """
          MERGE INTO COMMON_CODE c
          USING (
                  SELECT
                         'PART_TYPE' AS GRP_CD
                       , 'INJ' AS CD
                       , '사출 성형' AS CD_NM
                    FROM DUAL
                ) s
             ON (c.GRP_CD = s.GRP_CD AND c.CD = s.CD)
           WHEN MATCHED THEN
                UPDATE SET c.CD_NM = s.CD_NM
           WHEN NOT MATCHED THEN
                INSERT (GRP_CD, CD, CD_NM, SORT_SEQ, USE_YN)
                VALUES (s.GRP_CD, s.CD, s.CD_NM, 99, 'Y')""",
          """
          INSERT INTO COMMON_CODE (GRP_CD, CD, CD_NM, SORT_SEQ, USE_YN)
          VALUES ('PART_TYPE', 'INJ', '사출 성형', 99, 'Y')
              ON CONFLICT (GRP_CD, CD) DO UPDATE
             SET CD_NM = EXCLUDED.CD_NM"""),
      ex(G10, "있으면 수정하고 없으면 넣기 — 다른 테이블에서 여러 줄 (MERGE)", "부품마다 이력 1번 줄을 지금 값으로 맞춥니다. 이미 있으면 수정하고 없으면 넣습니다.",
          """
          MERGE INTO PART_HIST h
          USING (
                  SELECT
                         p.PART_NO
                       , p.PART_NM
                       , p.UNIT_PRICE
                       , p.STATUS
                       , p.REG_ID
                    FROM PART p
                   WHERE p.CAR_TYPE = 'CN7'
                ) s
             ON (h.PART_NO = s.PART_NO AND h.HIST_SEQ = 1)
           WHEN MATCHED THEN
                UPDATE SET h.PART_NM = s.PART_NM, h.UNIT_PRICE = s.UNIT_PRICE
           WHEN NOT MATCHED THEN
                INSERT (PART_NO, HIST_SEQ, PART_NM, UNIT_PRICE, STATUS, CHG_TYPE, CHG_ID, CHG_DT)
                VALUES (s.PART_NO, 1, s.PART_NM, s.UNIT_PRICE, s.STATUS, 'C', s.REG_ID, SYSDATE)""",
          """
          INSERT INTO PART_HIST (PART_NO, HIST_SEQ, PART_NM, UNIT_PRICE, STATUS, CHG_TYPE, CHG_ID, CHG_DT)
          SELECT
                 p.PART_NO
               , 1
               , p.PART_NM
               , p.UNIT_PRICE
               , p.STATUS
               , 'C'
               , p.REG_ID
               , NOW()
            FROM PART p
           WHERE p.CAR_TYPE = 'CN7'
              ON CONFLICT (PART_NO, HIST_SEQ) DO UPDATE
             SET PART_NM = EXCLUDED.PART_NM
               , UNIT_PRICE = EXCLUDED.UNIT_PRICE"""),
      same(G10, "수정 · 삭제 전에 대상 건수 확인하기", "UPDATE · DELETE 에 쓸 WHERE 를 그대로 SELECT COUNT(*) 에 붙여 몇 줄이 바뀔지 먼저 봅니다.",
          """
          SELECT
                 COUNT(*) AS TARGET_CNT
            FROM PART p
           WHERE p.VENDOR_CD = 'V1003'
             AND p.STATUS = 'MP'"""),
      ex(G11, "검색어가 있을 때만 품명 조건 걸기", ":keyword 가 NULL 이면 전체, 값이 있으면 품명에 그 문자열이 들어간 것만 나옵니다. 칼럼 · 바인드 이름만 바꿔 씁니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.CAR_TYPE
            FROM PART p
           WHERE (:keyword IS NULL OR p.PART_NM LIKE '%' || :keyword || '%')""",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.CAR_TYPE
            FROM PART p
           WHERE (CAST(:keyword AS VARCHAR) IS NULL OR p.PART_NM LIKE '%' || :keyword || '%')"""),
      ex(G11, "검색어가 빈 문자열('')로 와도 전체 조회", "화면에서 아무것도 입력하지 않으면 NULL 이 아니라 '' 가 올 때가 많습니다. Oracle 은 '' 가 곧 NULL 이라 IS NULL 로 충분하고, PostgreSQL · MySQL 은 COALESCE 로 둘 다 확인합니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
            FROM PART p
           WHERE (:keyword IS NULL OR p.PART_NM LIKE '%' || :keyword || '%')""",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
            FROM PART p
           WHERE (COALESCE(:keyword, '') = '' OR p.PART_NM LIKE '%' || :keyword || '%')"""),
      ex(G11, "검색어 앞뒤 공백을 떼고 검색", "사용자가 「 범퍼 」처럼 공백을 붙여 입력해도 찾습니다. 공백만 입력하면 전체 조회입니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
            FROM PART p
           WHERE (TRIM(:keyword) IS NULL OR p.PART_NM LIKE '%' || TRIM(:keyword) || '%')""",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
            FROM PART p
           WHERE (COALESCE(TRIM(:keyword), '') = '' OR p.PART_NM LIKE '%' || TRIM(:keyword) || '%')"""),
      ex(G11, "검색어 하나로 여러 칼럼 찾기 (품번 · 품명 · 비고 중 하나라도)", "통합 검색 필드 하나로 여러 칼럼을 OR 로 찾습니다. OR 조건 전체를 괄호로 감싸야 다른 AND 조건과 섞이지 않습니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.REMARK
            FROM PART p
           WHERE p.DEL_YN = 'N'
             AND (:keyword IS NULL
                  OR p.PART_NO LIKE '%' || :keyword || '%'
                  OR p.PART_NM LIKE '%' || :keyword || '%'
                  OR p.REMARK LIKE '%' || :keyword || '%')""",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.REMARK
            FROM PART p
           WHERE p.DEL_YN = 'N'
             AND (CAST(:keyword AS VARCHAR) IS NULL
                  OR p.PART_NO LIKE '%' || :keyword || '%'
                  OR p.PART_NM LIKE '%' || :keyword || '%'
                  OR p.REMARK LIKE '%' || :keyword || '%')"""),
      ex(G11, "품번은 앞부분 일치로 검색 (인덱스를 타게)", "품번처럼 앞에서부터 입력하는 값은 뒤에만 % 를 붙입니다. 앞에 % 가 없어야 인덱스를 탑니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
            FROM PART p
           WHERE (:partNo IS NULL OR p.PART_NO LIKE :partNo || '%')
           ORDER BY
                 p.PART_NO""",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
            FROM PART p
           WHERE (CAST(:partNo AS VARCHAR) IS NULL OR p.PART_NO LIKE :partNo || '%')
           ORDER BY
                 p.PART_NO"""),
      ex(G11, "대소문자 구분 없이 검색", "칼럼과 검색어를 모두 대문자로 바꿔 비교합니다. bracket 으로 찾아도 BRACKET · Bracket 이 나옵니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
            FROM PART p
           WHERE (:keyword IS NULL OR UPPER(p.PART_NM) LIKE '%' || UPPER(:keyword) || '%')""",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
            FROM PART p
           WHERE (CAST(:keyword AS VARCHAR) IS NULL OR UPPER(p.PART_NM) LIKE '%' || UPPER(:keyword) || '%')"""),
      ex(G11, "공백을 무시하고 검색", "칼럼과 검색어에서 공백을 모두 뺀 뒤 비교합니다. 「휠베어링」으로 찾아도 「휠 베어링」이 나옵니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
            FROM PART p
           WHERE (:keyword IS NULL OR REPLACE(p.PART_NM, ' ', '') LIKE '%' || REPLACE(:keyword, ' ', '') || '%')""",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
            FROM PART p
           WHERE (CAST(:keyword AS VARCHAR) IS NULL OR REPLACE(p.PART_NM, ' ', '') LIKE '%' || REPLACE(:keyword, ' ', '') || '%')"""),
      ex(G11, "단어 두 개가 모두 들어간 것 (AND 검색)", "검색어를 단어로 나눠 :word1 · :word2 로 넘깁니다. 없는 단어는 NULL 로 두면 조건에서 빠집니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
            FROM PART p
           WHERE (:word1 IS NULL OR p.PART_NM LIKE '%' || :word1 || '%')
             AND (:word2 IS NULL OR p.PART_NM LIKE '%' || :word2 || '%')""",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
            FROM PART p
           WHERE (CAST(:word1 AS VARCHAR) IS NULL OR p.PART_NM LIKE '%' || :word1 || '%')
             AND (CAST(:word2 AS VARCHAR) IS NULL OR p.PART_NM LIKE '%' || :word2 || '%')"""),
      ex(G11, "단어 중 하나라도 들어간 것 (OR 검색)", ":word1 · :word2 중 하나라도 품명에 있으면 나옵니다. 둘 다 NULL 이면 전체 조회입니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
            FROM PART p
           WHERE (:word1 IS NULL AND :word2 IS NULL)
              OR p.PART_NM LIKE '%' || :word1 || '%'
              OR p.PART_NM LIKE '%' || :word2 || '%'""",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
            FROM PART p
           WHERE (CAST(:word1 AS VARCHAR) IS NULL AND CAST(:word2 AS VARCHAR) IS NULL)
              OR p.PART_NM LIKE '%' || :word1 || '%'
              OR p.PART_NM LIKE '%' || :word2 || '%'"""),
      ex(G11, "콤보에서 고른 값이 있을 때만 조건 걸기", "차종 콤보에서 아무것도 고르지 않으면(:carType 이 NULL) 전체, 고르면 그 차종만 나옵니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.CAR_TYPE
            FROM PART p
           WHERE (:carType IS NULL OR p.CAR_TYPE = :carType)""",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.CAR_TYPE
            FROM PART p
           WHERE (CAST(:carType AS VARCHAR) IS NULL OR p.CAR_TYPE = :carType)"""),
      same(G11, "콤보의 「전체」가 'ALL' 로 올 때", "화면이 전체를 'ALL' 값으로 보내면 그 값일 때 조건을 건너뜁니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.CAR_TYPE
            FROM PART p
           WHERE (:carType = 'ALL' OR p.CAR_TYPE = :carType)"""),
      ex(G11, "콤보의 「전체」가 NULL · '' · 'ALL' 어느 것으로 와도 전체 조회", "화면마다 전체 값이 다를 때 한 식으로 받습니다. 값이 없으면 'ALL' 로 바꾼 뒤 비교합니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.CAR_TYPE
            FROM PART p
           WHERE (NVL(:carType, 'ALL') = 'ALL' OR p.CAR_TYPE = :carType)""",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.CAR_TYPE
            FROM PART p
           WHERE (COALESCE(NULLIF(:carType, ''), 'ALL') = 'ALL' OR p.CAR_TYPE = :carType)"""),
      ex(G11, "조건 여러 개를 모두 선택 사항으로 (목록 화면 기본 틀)", "조건마다 (:값 IS NULL OR 칼럼 = :값) 을 AND 로 잇습니다. 입력한 조건만 걸리고 나머지는 건너뜁니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.CAR_TYPE
               , p.STATUS
               , p.VENDOR_CD
            FROM PART p
           WHERE p.DEL_YN = 'N'
             AND (:carType IS NULL OR p.CAR_TYPE = :carType)
             AND (:status IS NULL OR p.STATUS = :status)
             AND (:vendorCd IS NULL OR p.VENDOR_CD = :vendorCd)
             AND (:keyword IS NULL OR p.PART_NM LIKE '%' || :keyword || '%')
           ORDER BY
                 p.PART_NO""",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.CAR_TYPE
               , p.STATUS
               , p.VENDOR_CD
            FROM PART p
           WHERE p.DEL_YN = 'N'
             AND (CAST(:carType AS VARCHAR) IS NULL OR p.CAR_TYPE = :carType)
             AND (CAST(:status AS VARCHAR) IS NULL OR p.STATUS = :status)
             AND (CAST(:vendorCd AS VARCHAR) IS NULL OR p.VENDOR_CD = :vendorCd)
             AND (CAST(:keyword AS VARCHAR) IS NULL OR p.PART_NM LIKE '%' || :keyword || '%')
           ORDER BY
                 p.PART_NO"""),
      ex(G11, "상태를 여러 개 체크해서 조회 (바인드 3개, 안 쓰는 것은 NULL)", "체크한 상태를 :status1 ~ :status3 에 넣고 남는 것은 NULL 로 둡니다. 하나도 체크하지 않으면 전체 조회입니다.",
          """
          SELECT
                 o.PO_NO
               , o.STATUS
            FROM PO o
           WHERE ((:status1 IS NULL AND :status2 IS NULL AND :status3 IS NULL)
                  OR o.STATUS IN (:status1, :status2, :status3))""",
          """
          SELECT
                 o.PO_NO
               , o.STATUS
            FROM PO o
           WHERE ((CAST(:status1 AS VARCHAR) IS NULL AND CAST(:status2 AS VARCHAR) IS NULL AND CAST(:status3 AS VARCHAR) IS NULL)
                  OR o.STATUS IN (:status1, :status2, :status3))"""),
      ex(G11, "상태 여러 개를 쉼표로 이은 문자열로 받아 조회 ('DRAFT,REQUESTED')", "개수가 정해지지 않은 체크 값을 문자열 하나로 받습니다. Oracle 은 INSTR, PostgreSQL 은 배열, MySQL 은 FIND_IN_SET 입니다.",
          """
          SELECT
                 o.PO_NO
               , o.STATUS
            FROM PO o
           WHERE (:statusList IS NULL OR INSTR(',' || :statusList || ',', ',' || o.STATUS || ',') > 0)""",
          """
          SELECT
                 o.PO_NO
               , o.STATUS
            FROM PO o
           WHERE (CAST(:statusList AS VARCHAR) IS NULL OR o.STATUS = ANY(STRING_TO_ARRAY(:statusList, ',')))"""),
      ex(G11, "품번 여러 개를 붙여 넣어 한 번에 조회 (쉼표 문자열 → 줄)", "엑셀에서 복사한 품번들을 쉼표로 이어 :partNoList 로 넘깁니다. 문자열을 줄로 나눠 IN 으로 찾고, 쉼표 뒤 공백은 뗍니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
            FROM PART p
           WHERE p.PART_NO IN (
                  SELECT TRIM(REGEXP_SUBSTR(:partNoList, '[^,]+', 1, LEVEL))
                    FROM DUAL
                 CONNECT BY LEVEL <= REGEXP_COUNT(:partNoList, ',') + 1
                 )""",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
            FROM PART p
           WHERE p.PART_NO IN (
                  SELECT TRIM(t.NO)
                    FROM UNNEST(STRING_TO_ARRAY(:partNoList, ',')) AS t(NO)
                 )"""),
      ex(G11, "기간 조건 — 시작일만 받을 때 (그날 이후)", ":fromDt 가 있으면 그날부터, 없으면 전체. 날짜는 'YYYY-MM-DD' 문자열로 받습니다.",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
            FROM PO o
           WHERE (:fromDt IS NULL OR o.PO_DT >= TO_DATE(:fromDt, 'YYYY-MM-DD'))""",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
            FROM PO o
           WHERE (CAST(:fromDt AS DATE) IS NULL OR o.PO_DT >= CAST(:fromDt AS DATE))"""),
      ex(G11, "기간 조건 — 종료일만 받을 때 (그날까지)", ":toDt 가 있으면 그날까지, 없으면 전체.",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
            FROM PO o
           WHERE (:toDt IS NULL OR o.PO_DT <= TO_DATE(:toDt, 'YYYY-MM-DD'))""",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
            FROM PO o
           WHERE (CAST(:toDt AS DATE) IS NULL OR o.PO_DT <= CAST(:toDt AS DATE))"""),
      ex(G11, "기간 조건 — 시작 · 끝을 따로 선택 (없는 쪽은 제한 없음)", "시작만, 끝만, 둘 다, 둘 다 없음 네 경우를 한 쿼리로 받습니다.",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
            FROM PO o
           WHERE (:fromDt IS NULL OR o.PO_DT >= TO_DATE(:fromDt, 'YYYY-MM-DD'))
             AND (:toDt IS NULL OR o.PO_DT <= TO_DATE(:toDt, 'YYYY-MM-DD'))
           ORDER BY
                 o.PO_DT""",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
            FROM PO o
           WHERE (CAST(:fromDt AS DATE) IS NULL OR o.PO_DT >= CAST(:fromDt AS DATE))
             AND (CAST(:toDt AS DATE) IS NULL OR o.PO_DT <= CAST(:toDt AS DATE))
           ORDER BY
                 o.PO_DT"""),
      ex(G11, "기간 조건 — 칼럼에 시각이 있을 때 끝 날짜 하루를 모두 포함", "등록일처럼 시각이 든 칼럼은 「끝 날짜 + 1일 미만」으로 비교합니다. <= 끝 날짜 로 쓰면 끝 날 0시 이후 데이터가 빠집니다.",
          """
          SELECT
                 i.ISSUE_NO
               , i.REG_DT
            FROM ISSUE i
           WHERE (:fromDt IS NULL OR i.REG_DT >= TO_DATE(:fromDt, 'YYYY-MM-DD'))
             AND (:toDt IS NULL OR i.REG_DT < TO_DATE(:toDt, 'YYYY-MM-DD') + 1)""",
          """
          SELECT
                 i.ISSUE_NO
               , i.REG_DT
            FROM ISSUE i
           WHERE (CAST(:fromDt AS DATE) IS NULL OR i.REG_DT >= CAST(:fromDt AS DATE))
             AND (CAST(:toDt AS DATE) IS NULL OR i.REG_DT < CAST(:toDt AS DATE) + 1)"""),
      ex(G11, "기간을 입력하지 않으면 최근 30일만 조회", "시작일이 없을 때 전체를 읽지 않게 기본 기간을 겁니다. 30 을 바꿔 씁니다.",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
            FROM PO o
           WHERE o.PO_DT >= NVL(TO_DATE(:fromDt, 'YYYY-MM-DD'), TRUNC(SYSDATE) - 30)
             AND o.PO_DT <= NVL(TO_DATE(:toDt, 'YYYY-MM-DD'), TRUNC(SYSDATE))""",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
            FROM PO o
           WHERE o.PO_DT >= COALESCE(CAST(:fromDt AS DATE), CURRENT_DATE - 30)
             AND o.PO_DT <= COALESCE(CAST(:toDt AS DATE), CURRENT_DATE)"""),
      ex(G11, "숫자 범위 조건 — 최소 · 최대를 따로 선택", "단가 최소만, 최대만, 둘 다 입력하는 경우를 모두 받습니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.UNIT_PRICE
            FROM PART p
           WHERE (:minPrice IS NULL OR p.UNIT_PRICE >= :minPrice)
             AND (:maxPrice IS NULL OR p.UNIT_PRICE <= :maxPrice)""",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.UNIT_PRICE
            FROM PART p
           WHERE (CAST(:minPrice AS NUMERIC) IS NULL OR p.UNIT_PRICE >= CAST(:minPrice AS NUMERIC))
             AND (CAST(:maxPrice AS NUMERIC) IS NULL OR p.UNIT_PRICE <= CAST(:maxPrice AS NUMERIC))"""),
      ex(G11, "사용 중인 것만 보기, 체크하면 미사용도 포함", ":includeUnusedYn 이 'Y' 면 전부, 아니면(NULL 포함) USE_YN = 'Y' 인 것만 나옵니다.",
          """
          SELECT
                 v.VENDOR_CD
               , v.VENDOR_NM
               , v.USE_YN
            FROM VENDOR v
           WHERE (NVL(:includeUnusedYn, 'N') = 'Y' OR v.USE_YN = 'Y')""",
          """
          SELECT
                 v.VENDOR_CD
               , v.VENDOR_NM
               , v.USE_YN
            FROM VENDOR v
           WHERE (COALESCE(:includeUnusedYn, 'N') = 'Y' OR v.USE_YN = 'Y')"""),
      ex(G11, "삭제 표시한 것 제외 (DEL_YN 이 NULL 인 옛 데이터도 포함)", "논리 삭제한 줄을 목록에서 뺍니다. DEL_YN 을 나중에 추가한 테이블은 NULL 인 줄이 있어 NVL 로 감쌉니다.",
          """
          SELECT
                 o.PO_NO
               , o.STATUS
               , o.DEL_YN
            FROM PO o
           WHERE NVL(o.DEL_YN, 'N') = 'N'""",
          """
          SELECT
                 o.PO_NO
               , o.STATUS
               , o.DEL_YN
            FROM PO o
           WHERE COALESCE(o.DEL_YN, 'N') = 'N'"""),
      same(G11, "내가 등록한 것만 보기", "로그인한 사용자 ID 를 :userId 로 넘겨 자기 것만 봅니다.",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
               , o.STATUS
            FROM PO o
           WHERE o.REG_ID = :userId
             AND o.DEL_YN = 'N'"""),
      ex(G11, "「내 것만」을 체크했을 때만 내 것으로 좁히기", ":mineYn 이 'Y' 일 때만 등록자 조건이 걸리고, 아니면 모두 나옵니다.",
          """
          SELECT
                 o.PO_NO
               , o.REG_ID
               , o.STATUS
            FROM PO o
           WHERE (NVL(:mineYn, 'N') <> 'Y' OR o.REG_ID = :userId)""",
          """
          SELECT
                 o.PO_NO
               , o.REG_ID
               , o.STATUS
            FROM PO o
           WHERE (COALESCE(:mineYn, 'N') <> 'Y' OR o.REG_ID = :userId)"""),
      same(G11, "우리 부서 사람이 등록한 것만 보기", "등록자의 부서가 :deptCd 인 것. 사용자 테이블을 서브쿼리로 확인합니다.",
          """
          SELECT
                 o.PO_NO
               , o.REG_ID
               , o.STATUS
            FROM PO o
           WHERE o.REG_ID IN (
                  SELECT u.USER_ID
                    FROM USERS u
                   WHERE u.DEPT_CD = :deptCd
                 )"""),
      ex(G11, "「협력사 미지정만」을 체크했을 때 값이 없는 것만 보기", ":noVendorYn 이 'Y' 면 협력사가 NULL 인 부품만, 아니면 전체가 나옵니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.VENDOR_CD
            FROM PART p
           WHERE (NVL(:noVendorYn, 'N') <> 'Y' OR p.VENDOR_CD IS NULL)""",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.VENDOR_CD
            FROM PART p
           WHERE (COALESCE(:noVendorYn, 'N') <> 'Y' OR p.VENDOR_CD IS NULL)"""),
      ex(G11, "코드가 아닌 이름으로 검색 (협력사 이름으로 부품 찾기)", "부품에는 협력사 코드만 있으므로 협력사 테이블에서 이름이 맞는 것을 EXISTS 로 확인합니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.VENDOR_CD
            FROM PART p
           WHERE (:vendorNm IS NULL OR EXISTS (
                  SELECT 1
                    FROM VENDOR v
                   WHERE v.VENDOR_CD = p.VENDOR_CD
                     AND v.VENDOR_NM LIKE '%' || :vendorNm || '%'
                 ))""",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.VENDOR_CD
            FROM PART p
           WHERE (CAST(:vendorNm AS VARCHAR) IS NULL OR EXISTS (
                  SELECT 1
                    FROM VENDOR v
                   WHERE v.VENDOR_CD = p.VENDOR_CD
                     AND v.VENDOR_NM LIKE '%' || :vendorNm || '%'
                 ))"""),
      ex(G11, "상세 조건으로 헤더 찾기 (그 부품이 들어 있는 발주)", "발주 목록을 품번으로 검색합니다. 상세를 조인하면 발주가 여러 줄이 되므로 EXISTS 로 확인합니다.",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
               , o.STATUS
            FROM PO o
           WHERE (:partNo IS NULL OR EXISTS (
                  SELECT 1
                    FROM PO_LINE l
                   WHERE l.PO_NO = o.PO_NO
                     AND l.PART_NO = :partNo
                 ))""",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
               , o.STATUS
            FROM PO o
           WHERE (CAST(:partNo AS VARCHAR) IS NULL OR EXISTS (
                  SELECT 1
                    FROM PO_LINE l
                   WHERE l.PO_NO = o.PO_NO
                     AND l.PART_NO = :partNo
                 ))"""),
      ex(G11, "검색 종류 콤보 + 검색어 (품번 / 품명 / 협력사 코드)", ":searchType 에 따라 검색어를 비교할 칼럼이 바뀝니다. 검색어가 없으면 전체 조회입니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.VENDOR_CD
            FROM PART p
           WHERE (:keyword IS NULL
                  OR (:searchType = 'NO' AND p.PART_NO LIKE :keyword || '%')
                  OR (:searchType = 'NM' AND p.PART_NM LIKE '%' || :keyword || '%')
                  OR (:searchType = 'VENDOR' AND p.VENDOR_CD = :keyword))""",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.VENDOR_CD
            FROM PART p
           WHERE (CAST(:keyword AS VARCHAR) IS NULL
                  OR (:searchType = 'NO' AND p.PART_NO LIKE :keyword || '%')
                  OR (:searchType = 'NM' AND p.PART_NM LIKE '%' || :keyword || '%')
                  OR (:searchType = 'VENDOR' AND p.VENDOR_CD = :keyword))"""),
      ex(G11, "「정확히 일치」를 체크하면 = 로, 아니면 포함 검색", ":exactYn 이 'Y' 면 품명이 완전히 같은 것만, 아니면 들어간 것을 모두 찾습니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
            FROM PART p
           WHERE (:keyword IS NULL
                  OR (NVL(:exactYn, 'N') = 'Y' AND p.PART_NM = :keyword)
                  OR (NVL(:exactYn, 'N') <> 'Y' AND p.PART_NM LIKE '%' || :keyword || '%'))""",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
            FROM PART p
           WHERE (CAST(:keyword AS VARCHAR) IS NULL
                  OR (COALESCE(:exactYn, 'N') = 'Y' AND p.PART_NM = :keyword)
                  OR (COALESCE(:exactYn, 'N') <> 'Y' AND p.PART_NM LIKE '%' || :keyword || '%'))"""),
      ex(G11, "빠른 기간 단추 (오늘 / 이번 주 / 이번 달)", ":period 가 'TODAY' · 'WEEK' · 'MONTH' 중 무엇인지에 따라 시작 날짜가 바뀝니다. 그 밖의 값 · NULL 이면 전체입니다.",
          """
          SELECT
                 i.ISSUE_NO
               , i.REG_DT
            FROM ISSUE i
           WHERE i.REG_DT >= CASE :period
                               WHEN 'TODAY' THEN TRUNC(SYSDATE)
                               WHEN 'WEEK' THEN TRUNC(SYSDATE, 'IW')
                               WHEN 'MONTH' THEN TRUNC(SYSDATE, 'MM')
                               ELSE i.REG_DT
                             END""",
          """
          SELECT
                 i.ISSUE_NO
               , i.REG_DT
            FROM ISSUE i
           WHERE i.REG_DT >= CASE :period
                               WHEN 'TODAY' THEN CURRENT_DATE
                               WHEN 'WEEK' THEN DATE_TRUNC('WEEK', CURRENT_DATE)
                               WHEN 'MONTH' THEN DATE_TRUNC('MONTH', CURRENT_DATE)
                               ELSE i.REG_DT
                             END"""),
      ex(G11, "「끝나지 않은 것만」을 체크했을 때 종결 건 빼기", ":openOnlyYn 이 'Y' 면 상태가 CLOSE 가 아닌 이슈만, 아니면 전체가 나옵니다.",
          """
          SELECT
                 i.ISSUE_NO
               , i.TITLE
               , i.STATUS
            FROM ISSUE i
           WHERE (NVL(:openOnlyYn, 'N') <> 'Y' OR i.STATUS <> 'CLOSE')""",
          """
          SELECT
                 i.ISSUE_NO
               , i.TITLE
               , i.STATUS
            FROM ISSUE i
           WHERE (COALESCE(:openOnlyYn, 'N') <> 'Y' OR i.STATUS <> 'CLOSE')"""),
      ex(G11, "고른 상태만 빼고 보기 (제외 조건)", ":exceptStatus 가 있으면 그 상태를 뺀 나머지, 없으면 전체가 나옵니다.",
          """
          SELECT
                 o.PO_NO
               , o.STATUS
            FROM PO o
           WHERE (:exceptStatus IS NULL OR o.STATUS <> :exceptStatus)""",
          """
          SELECT
                 o.PO_NO
               , o.STATUS
            FROM PO o
           WHERE (CAST(:exceptStatus AS VARCHAR) IS NULL OR o.STATUS <> :exceptStatus)"""),
      ex(G11, "조건을 하나도 입력하지 않으면 조회되지 않게", "조건이 모두 비었을 때 전체를 읽지 않도록 「하나는 있어야 한다」를 조건으로 겁니다. 건수가 많은 테이블에 씁니다.",
          """
          SELECT
                 l.PO_NO
               , l.LINE_NO
               , l.PART_NO
            FROM PO_LINE l
           WHERE (:poNo IS NOT NULL OR :partNo IS NOT NULL)
             AND (:poNo IS NULL OR l.PO_NO = :poNo)
             AND (:partNo IS NULL OR l.PART_NO = :partNo)""",
          """
          SELECT
                 l.PO_NO
               , l.LINE_NO
               , l.PART_NO
            FROM PO_LINE l
           WHERE (CAST(:poNo AS VARCHAR) IS NOT NULL OR CAST(:partNo AS VARCHAR) IS NOT NULL)
             AND (CAST(:poNo AS VARCHAR) IS NULL OR l.PO_NO = :poNo)
             AND (CAST(:partNo AS VARCHAR) IS NULL OR l.PART_NO = :partNo)"""),
      ex(G11, "조회 건수를 최대 N건으로 제한", "조건이 넓어도 화면이 멈추지 않게 위에서 :limit 건만 가져옵니다.",
          """
          SELECT *
            FROM (
                  SELECT
                         p.PART_NO
                       , p.PART_NM
                    FROM PART p
                   WHERE (:keyword IS NULL OR p.PART_NM LIKE '%' || :keyword || '%')
                   ORDER BY
                         p.PART_NO
                 )
           WHERE ROWNUM <= :limit""",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
            FROM PART p
           WHERE (CAST(:keyword AS VARCHAR) IS NULL OR p.PART_NM LIKE '%' || :keyword || '%')
           ORDER BY
                 p.PART_NO
           LIMIT CAST(:limit AS INTEGER)"""),
      ex(G12, "어제 하루 동안 등록한 것", "어제 0시 이상, 오늘 0시 미만.",
          """
          SELECT
                 o.PO_NO
               , o.REG_DT
            FROM PO o
           WHERE o.REG_DT >= TRUNC(SYSDATE) - 1
             AND o.REG_DT < TRUNC(SYSDATE)""",
          """
          SELECT
                 o.PO_NO
               , o.REG_DT
            FROM PO o
           WHERE o.REG_DT >= CURRENT_DATE - 1
             AND o.REG_DT < CURRENT_DATE"""),
      ex(G12, "이번 주 것 (월요일 ~ 일요일)", "이번 주 월요일 0시 이상, 다음 주 월요일 0시 미만.",
          """
          SELECT
                 i.ISSUE_NO
               , i.REG_DT
            FROM ISSUE i
           WHERE i.REG_DT >= TRUNC(SYSDATE, 'IW')
             AND i.REG_DT < TRUNC(SYSDATE, 'IW') + 7""",
          """
          SELECT
                 i.ISSUE_NO
               , i.REG_DT
            FROM ISSUE i
           WHERE i.REG_DT >= DATE_TRUNC('WEEK', CURRENT_DATE)
             AND i.REG_DT < DATE_TRUNC('WEEK', CURRENT_DATE) + INTERVAL '7 DAYS'"""),
      ex(G12, "지난주 것", "지난주 월요일 0시 이상, 이번 주 월요일 0시 미만.",
          """
          SELECT
                 i.ISSUE_NO
               , i.REG_DT
            FROM ISSUE i
           WHERE i.REG_DT >= TRUNC(SYSDATE, 'IW') - 7
             AND i.REG_DT < TRUNC(SYSDATE, 'IW')""",
          """
          SELECT
                 i.ISSUE_NO
               , i.REG_DT
            FROM ISSUE i
           WHERE i.REG_DT >= DATE_TRUNC('WEEK', CURRENT_DATE) - INTERVAL '7 DAYS'
             AND i.REG_DT < DATE_TRUNC('WEEK', CURRENT_DATE)"""),
      ex(G12, "최근 N일 것 (일수를 바인드로)", "오늘을 포함해 :days 일. 화면에서 7 · 30 · 90 을 골라 넘깁니다.",
          """
          SELECT
                 i.ISSUE_NO
               , i.REG_DT
            FROM ISSUE i
           WHERE i.REG_DT >= TRUNC(SYSDATE) - :days + 1""",
          """
          SELECT
                 i.ISSUE_NO
               , i.REG_DT
            FROM ISSUE i
           WHERE i.REG_DT >= CURRENT_DATE - CAST(:days AS INTEGER) + 1"""),
      ex(G12, "최근 3개월 것", "오늘에서 3달 전 날짜 이후. 3 을 바꿔 씁니다.",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
            FROM PO o
           WHERE o.PO_DT >= ADD_MONTHS(TRUNC(SYSDATE), -3)""",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
            FROM PO o
           WHERE o.PO_DT >= CURRENT_DATE - INTERVAL '3 MONTHS'"""),
      ex(G12, "이번 달 1일부터 오늘까지 (월 누계)", "이번 달 1일 이상, 내일 0시 미만. 월 누계 실적을 볼 때 씁니다.",
          """
          SELECT
                 COUNT(*) AS PO_CNT
               , NVL(SUM(o.TOTAL_AMT), 0) AS SUM_AMT
            FROM PO o
           WHERE o.PO_DT >= TRUNC(SYSDATE, 'MM')
             AND o.PO_DT < TRUNC(SYSDATE) + 1""",
          """
          SELECT
                 COUNT(*) AS PO_CNT
               , COALESCE(SUM(o.TOTAL_AMT), 0) AS SUM_AMT
            FROM PO o
           WHERE o.PO_DT >= DATE_TRUNC('MONTH', CURRENT_DATE)
             AND o.PO_DT < CURRENT_DATE + 1"""),
      ex(G12, "이번 분기 것", "이번 분기 첫날 이상, 다음 분기 첫날 미만.",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
            FROM PO o
           WHERE o.PO_DT >= TRUNC(SYSDATE, 'Q')
             AND o.PO_DT < ADD_MONTHS(TRUNC(SYSDATE, 'Q'), 3)""",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
            FROM PO o
           WHERE o.PO_DT >= DATE_TRUNC('QUARTER', CURRENT_DATE)
             AND o.PO_DT < DATE_TRUNC('QUARTER', CURRENT_DATE) + INTERVAL '3 MONTHS'"""),
      ex(G12, "연월 콤보(YYYYMM)로 그 달 것만 조회", "'202612' 같은 문자열을 받아 그 달 1일 이상, 다음 달 1일 미만으로 찾습니다. TO_CHAR(칼럼) = :yyyymm 으로 쓰면 인덱스를 못 탑니다.",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
            FROM PO o
           WHERE o.PO_DT >= TO_DATE(:yyyymm || '01', 'YYYYMMDD')
             AND o.PO_DT < ADD_MONTHS(TO_DATE(:yyyymm || '01', 'YYYYMMDD'), 1)""",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
            FROM PO o
           WHERE o.PO_DT >= TO_DATE(:yyyymm || '01', 'YYYYMMDD')
             AND o.PO_DT < TO_DATE(:yyyymm || '01', 'YYYYMMDD') + INTERVAL '1 MONTH'"""),
      ex(G12, "연도 콤보(YYYY)로 그해 것만 조회", "'2026' 을 받아 그해 1월 1일 이상, 다음 해 1월 1일 미만으로 찾습니다.",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
            FROM PO o
           WHERE o.PO_DT >= TO_DATE(:yyyy || '0101', 'YYYYMMDD')
             AND o.PO_DT < ADD_MONTHS(TO_DATE(:yyyy || '0101', 'YYYYMMDD'), 12)""",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
            FROM PO o
           WHERE o.PO_DT >= TO_DATE(:yyyy || '0101', 'YYYYMMDD')
             AND o.PO_DT < TO_DATE(:yyyy || '0101', 'YYYYMMDD') + INTERVAL '1 YEAR'"""),
      ex(G12, "시각이 없는 날짜 칼럼의 기간 조회 (BETWEEN)", "발주일처럼 시각이 없는(0시) 칼럼은 BETWEEN 으로 양 끝 날짜를 포함해 찾습니다.",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
            FROM PO o
           WHERE o.PO_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')""",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
            FROM PO o
           WHERE o.PO_DT BETWEEN CAST(:fromDt AS DATE) AND CAST(:toDt AS DATE)"""),
      ex(G12, "시각이 있는 칼럼에 BETWEEN 을 쓰면 끝 날이 빠지는 것 확인", "같은 기간을 BETWEEN 과 「끝 날짜 + 1일 미만」으로 각각 세어 비교합니다. 두 건수의 차이가 끝 날 0시 이후에 등록된 데이터입니다.",
          """
          SELECT
                 SUM(CASE WHEN i.REG_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD') THEN 1 ELSE 0 END) AS BETWEEN_CNT
               , SUM(CASE WHEN i.REG_DT >= TO_DATE(:fromDt, 'YYYY-MM-DD') AND i.REG_DT < TO_DATE(:toDt, 'YYYY-MM-DD') + 1 THEN 1 ELSE 0 END) AS RIGHT_CNT
            FROM ISSUE i""",
          """
          SELECT
                 SUM(CASE WHEN i.REG_DT BETWEEN CAST(:fromDt AS DATE) AND CAST(:toDt AS DATE) THEN 1 ELSE 0 END) AS BETWEEN_CNT
               , SUM(CASE WHEN i.REG_DT >= CAST(:fromDt AS DATE) AND i.REG_DT < CAST(:toDt AS DATE) + 1 THEN 1 ELSE 0 END) AS RIGHT_CNT
            FROM ISSUE i"""),
      ex(G12, "기준일 하루 것, 기준일이 없으면 오늘", ":baseDt 를 입력하면 그날, 비우면 오늘 등록한 것을 봅니다.",
          """
          SELECT
                 p.PART_NO
               , p.REG_DT
            FROM PART p
           WHERE p.REG_DT >= NVL(TO_DATE(:baseDt, 'YYYY-MM-DD'), TRUNC(SYSDATE))
             AND p.REG_DT < NVL(TO_DATE(:baseDt, 'YYYY-MM-DD'), TRUNC(SYSDATE)) + 1""",
          """
          SELECT
                 p.PART_NO
               , p.REG_DT
            FROM PART p
           WHERE p.REG_DT >= COALESCE(CAST(:baseDt AS DATE), CURRENT_DATE)
             AND p.REG_DT < COALESCE(CAST(:baseDt AS DATE), CURRENT_DATE) + 1"""),
      ex(G12, "두 기간이 겹치는 것 (발주일 ~ 납기가 조회 기간에 걸친 발주)", "「시작 <= 조회 끝」 이고 「끝 >= 조회 시작」 이면 겹칩니다. 일정 · 계약 기간 조회에 씁니다.",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
               , o.DUE_DT
            FROM PO o
           WHERE o.PO_DT <= TO_DATE(:toDt, 'YYYY-MM-DD')
             AND o.DUE_DT >= TO_DATE(:fromDt, 'YYYY-MM-DD')""",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
               , o.DUE_DT
            FROM PO o
           WHERE o.PO_DT <= CAST(:toDt AS DATE)
             AND o.DUE_DT >= CAST(:fromDt AS DATE)"""),
      ex(G12, "납기가 지났는데 끝나지 않은 것", "납기가 오늘보다 앞이고 상태가 발주 완료(아직 입고 전)인 발주.",
          """
          SELECT
                 o.PO_NO
               , o.DUE_DT
               , TRUNC(SYSDATE) - o.DUE_DT AS DELAY_DAYS
            FROM PO o
           WHERE o.STATUS = 'ORDERED'
             AND o.DUE_DT < TRUNC(SYSDATE)""",
          """
          SELECT
                 o.PO_NO
               , o.DUE_DT
               , CURRENT_DATE - o.DUE_DT AS DELAY_DAYS
            FROM PO o
           WHERE o.STATUS = 'ORDERED'
             AND o.DUE_DT < CURRENT_DATE"""),
      ex(G12, "기한이 7일 안으로 다가온 것 (임박)", "오늘부터 7일 뒤까지가 기한인 끝나지 않은 이슈.",
          """
          SELECT
                 i.ISSUE_NO
               , i.TITLE
               , i.DUE_DT
            FROM ISSUE i
           WHERE i.STATUS <> 'CLOSE'
             AND i.DUE_DT >= TRUNC(SYSDATE)
             AND i.DUE_DT <= TRUNC(SYSDATE) + 7""",
          """
          SELECT
                 i.ISSUE_NO
               , i.TITLE
               , i.DUE_DT
            FROM ISSUE i
           WHERE i.STATUS <> 'CLOSE'
             AND i.DUE_DT >= CURRENT_DATE
             AND i.DUE_DT <= CURRENT_DATE + 7"""),
      ex(G12, "요청한 지 3일 넘게 처리되지 않은 결재", "결재 중인데 요청일이 3일보다 전인 것.",
          """
          SELECT
                 a.APPR_NO
               , a.TITLE
               , a.REQ_DT
            FROM APPROVAL a
           WHERE a.STATUS = 'IN_PROGRESS'
             AND a.REQ_DT < TRUNC(SYSDATE) - 3""",
          """
          SELECT
                 a.APPR_NO
               , a.TITLE
               , a.REQ_DT
            FROM APPROVAL a
           WHERE a.STATUS = 'IN_PROGRESS'
             AND a.REQ_DT < CURRENT_DATE - 3"""),
      ex(G12, "30일 넘게 로그인하지 않은 사용자 (한 번도 안 한 사용자 포함)", "마지막 로그인이 30일보다 전이거나 NULL 인 사용자.",
          """
          SELECT
                 u.USER_ID
               , u.USER_NM
               , u.LAST_LOGIN_DT
            FROM USERS u
           WHERE u.USE_YN = 'Y'
             AND (u.LAST_LOGIN_DT IS NULL OR u.LAST_LOGIN_DT < TRUNC(SYSDATE) - 30)""",
          """
          SELECT
                 u.USER_ID
               , u.USER_NM
               , u.LAST_LOGIN_DT
            FROM USERS u
           WHERE u.USE_YN = 'Y'
             AND (u.LAST_LOGIN_DT IS NULL OR u.LAST_LOGIN_DT < CURRENT_DATE - 30)"""),
      ex(G12, "주말에 등록한 것", "등록일이 토요일 · 일요일인 것. 월요일을 1 로 센 요일 번호가 6 이상입니다.",
          """
          SELECT
                 o.PO_NO
               , o.REG_DT
            FROM PO o
           WHERE TRUNC(o.REG_DT) - TRUNC(o.REG_DT, 'IW') + 1 >= 6""",
          """
          SELECT
                 o.PO_NO
               , o.REG_DT
            FROM PO o
           WHERE EXTRACT(ISODOW FROM o.REG_DT) >= 6"""),
      same(G12, "시각으로 거르기 (오전 9시 전에 로그인한 사용자)", "날짜와 상관없이 시각만 비교합니다.",
          """
          SELECT
                 u.USER_ID
               , u.LAST_LOGIN_DT
            FROM USERS u
           WHERE TO_CHAR(u.LAST_LOGIN_DT, 'HH24MI') < '0900'"""),
      ex(G12, "작년 같은 달 것", "작년 이번 달 1일 이상, 작년 다음 달 1일 미만. 전년 동월 실적과 비교할 때 씁니다.",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
               , o.TOTAL_AMT
            FROM PO o
           WHERE o.PO_DT >= ADD_MONTHS(TRUNC(SYSDATE, 'MM'), -12)
             AND o.PO_DT < ADD_MONTHS(TRUNC(SYSDATE, 'MM'), -11)""",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
               , o.TOTAL_AMT
            FROM PO o
           WHERE o.PO_DT >= DATE_TRUNC('MONTH', CURRENT_DATE) - INTERVAL '12 MONTHS'
             AND o.PO_DT < DATE_TRUNC('MONTH', CURRENT_DATE) - INTERVAL '11 MONTHS'"""),
      ex(G12, "그 달 말일까지 등록된 것 (월말 기준 조회)", ":yyyymm 의 다음 달 1일 미만으로 찾습니다. 월말 기준 누적 현황을 볼 때 씁니다.",
          """
          SELECT
                 COUNT(*) AS PART_CNT
            FROM PART p
           WHERE p.REG_DT < ADD_MONTHS(TO_DATE(:yyyymm || '01', 'YYYYMMDD'), 1)""",
          """
          SELECT
                 COUNT(*) AS PART_CNT
            FROM PART p
           WHERE p.REG_DT < TO_DATE(:yyyymm || '01', 'YYYYMMDD') + INTERVAL '1 MONTH'"""),
      ex(G13, "목록에 코드 이름 붙이기 (공통코드 조인)", "부품 유형 코드 옆에 코드 이름을 보입니다. 코드가 비었거나 코드 테이블에 없어도 줄이 빠지지 않게 아우터 조인으로 둡니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.PART_TYPE
               , c.CD_NM AS PART_TYPE_NM
            FROM PART p, COMMON_CODE c
           WHERE c.GRP_CD(+) = 'PART_TYPE'
             AND c.CD(+) = p.PART_TYPE
             AND p.DEL_YN = 'N'
           ORDER BY
                 p.PART_NO""",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.PART_TYPE
               , c.CD_NM AS PART_TYPE_NM
            FROM PART p
            LEFT JOIN COMMON_CODE c
              ON c.GRP_CD = 'PART_TYPE'
             AND c.CD = p.PART_TYPE
           WHERE p.DEL_YN = 'N'
           ORDER BY
                 p.PART_NO"""),
      ex(G13, "목록에 코드 이름 두 개 붙이기 (같은 코드 테이블을 두 번 조인)", "부품 유형 이름과 상태 이름을 함께 보입니다. 코드 테이블에 별칭을 다르게 주고 그룹 코드만 바꿉니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , t.CD_NM AS PART_TYPE_NM
               , s.CD_NM AS STATUS_NM
            FROM PART p, COMMON_CODE t, COMMON_CODE s
           WHERE t.GRP_CD(+) = 'PART_TYPE'
             AND t.CD(+) = p.PART_TYPE
             AND s.GRP_CD(+) = 'PART_STATUS'
             AND s.CD(+) = p.STATUS
           ORDER BY
                 p.PART_NO""",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , t.CD_NM AS PART_TYPE_NM
               , s.CD_NM AS STATUS_NM
            FROM PART p
            LEFT JOIN COMMON_CODE t
              ON t.GRP_CD = 'PART_TYPE'
             AND t.CD = p.PART_TYPE
            LEFT JOIN COMMON_CODE s
              ON s.GRP_CD = 'PART_STATUS'
             AND s.CD = p.STATUS
           ORDER BY
                 p.PART_NO"""),
      same(G13, "목록에 코드 이름 붙이기 (스칼라 서브쿼리)", "조인을 늘리지 않고 SELECT 절에서 코드 이름을 가져옵니다. 코드 칼럼이 한두 개일 때 간단합니다.",
          """
          SELECT
                 o.PO_NO
               , o.STATUS
               , (SELECT c.CD_NM FROM COMMON_CODE c WHERE c.GRP_CD = 'PO_STATUS' AND c.CD = o.STATUS) AS STATUS_NM
            FROM PO o
           WHERE o.DEL_YN = 'N'
           ORDER BY
                 o.PO_NO DESC"""),
      ex(G13, "목록에 등록자 이름 붙이기", "등록자 ID 로 사용자 테이블을 찾아 이름을 보입니다. 사용자가 지워졌어도 줄이 나오게 아우터 조인으로 둡니다.",
          """
          SELECT
                 o.PO_NO
               , o.REG_ID
               , u.USER_NM AS REG_NM
               , o.REG_DT
            FROM PO o, USERS u
           WHERE o.REG_ID = u.USER_ID(+)
           ORDER BY
                 o.REG_DT DESC""",
          """
          SELECT
                 o.PO_NO
               , o.REG_ID
               , u.USER_NM AS REG_NM
               , o.REG_DT
            FROM PO o
            LEFT JOIN USERS u
              ON u.USER_ID = o.REG_ID
           ORDER BY
                 o.REG_DT DESC"""),
      ex(G13, "목록에 담당자 이름과 부서 이름 붙이기", "이슈 담당자의 이름과 그 사람의 부서 이름까지 보입니다. 담당자가 없거나 부서가 없는 줄도 나옵니다.",
          """
          SELECT
                 i.ISSUE_NO
               , i.TITLE
               , u.USER_NM AS OWNER_NM
               , d.DEPT_NM AS OWNER_DEPT_NM
            FROM ISSUE i, USERS u, DEPT d
           WHERE i.OWNER_ID = u.USER_ID(+)
             AND u.DEPT_CD = d.DEPT_CD(+)
           ORDER BY
                 i.ISSUE_NO""",
          """
          SELECT
                 i.ISSUE_NO
               , i.TITLE
               , u.USER_NM AS OWNER_NM
               , d.DEPT_NM AS OWNER_DEPT_NM
            FROM ISSUE i
            LEFT JOIN USERS u
              ON u.USER_ID = i.OWNER_ID
            LEFT JOIN DEPT d
              ON d.DEPT_CD = u.DEPT_CD
           ORDER BY
                 i.ISSUE_NO"""),
      ex(G13, "목록의 전체 건수 쿼리 (목록과 같은 WHERE)", "페이징 화면의 「전체 N건」. 목록 쿼리의 FROM · WHERE 를 그대로 두고 SELECT 만 COUNT(*) 로 바꿉니다(ORDER BY 는 뺍니다).",
          """
          SELECT
                 COUNT(*) AS TOTAL_CNT
            FROM PART p
           WHERE p.DEL_YN = 'N'
             AND (:carType IS NULL OR p.CAR_TYPE = :carType)
             AND (:keyword IS NULL OR p.PART_NM LIKE '%' || :keyword || '%')""",
          """
          SELECT
                 COUNT(*) AS TOTAL_CNT
            FROM PART p
           WHERE p.DEL_YN = 'N'
             AND (CAST(:carType AS VARCHAR) IS NULL OR p.CAR_TYPE = :carType)
             AND (CAST(:keyword AS VARCHAR) IS NULL OR p.PART_NM LIKE '%' || :keyword || '%')"""),
      ex(G13, "페이징 — 페이지 번호와 페이지 크기로 (ROWNUM / LIMIT OFFSET)", ":pageNo 번째 페이지를 :pageSize 건씩 가져옵니다. Oracle 11g 이하에서도 되는 ROWNUM 방식이고, MySQL 은 OFFSET 값을 계산해서 넘깁니다.",
          """
          SELECT *
            FROM (
                  SELECT
                         q.*
                       , ROWNUM AS RN
                    FROM (
                          SELECT
                                 p.PART_NO
                               , p.PART_NM
                            FROM PART p
                           ORDER BY
                                 p.PART_NO
                         ) q
                   WHERE ROWNUM <= :pageNo * :pageSize
                 )
           WHERE RN > (:pageNo - 1) * :pageSize""",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
            FROM PART p
           ORDER BY
                 p.PART_NO
           LIMIT CAST(:pageSize AS INTEGER) OFFSET (CAST(:pageNo AS INTEGER) - 1) * CAST(:pageSize AS INTEGER)"""),
      ex(G13, "페이징 — OFFSET · FETCH (Oracle 12c 이상)", "건너뛸 건수(:offset)와 가져올 건수(:pageSize)를 넘깁니다. offset = (페이지 번호 - 1) × 페이지 크기.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
            FROM PART p
           ORDER BY
                 p.PART_NO
          OFFSET :offset ROWS FETCH NEXT :pageSize ROWS ONLY""",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
            FROM PART p
           ORDER BY
                 p.PART_NO
           LIMIT CAST(:pageSize AS INTEGER) OFFSET CAST(:offset AS INTEGER)"""),
      ex(G13, "페이지 목록과 전체 건수를 한 쿼리로 받기", "줄마다 전체 건수(TOTAL_CNT)를 붙여 건수 쿼리를 따로 실행하지 않습니다. COUNT(*) OVER () 는 페이지로 자르기 전 건수입니다.",
          """
          SELECT *
            FROM (
                  SELECT
                         p.PART_NO
                       , p.PART_NM
                       , COUNT(*) OVER () AS TOTAL_CNT
                       , ROW_NUMBER() OVER (ORDER BY p.PART_NO) AS RN
                    FROM PART p
                   WHERE p.DEL_YN = 'N'
                 )
           WHERE RN BETWEEN :startRow AND :endRow
           ORDER BY
                 RN""",
          """
          SELECT *
            FROM (
                  SELECT
                         p.PART_NO
                       , p.PART_NM
                       , COUNT(*) OVER () AS TOTAL_CNT
                       , ROW_NUMBER() OVER (ORDER BY p.PART_NO) AS RN
                    FROM PART p
                   WHERE p.DEL_YN = 'N'
                 ) t
           WHERE t.RN BETWEEN CAST(:startRow AS INTEGER) AND CAST(:endRow AS INTEGER)
           ORDER BY
                 t.RN"""),
      same(G13, "목록에 줄 번호 붙이기 (ROW_NUMBER)", "정렬 순서대로 1, 2, 3 … 번호를 붙입니다.",
          """
          SELECT
                 ROW_NUMBER() OVER (ORDER BY o.PO_DT DESC, o.PO_NO DESC) AS ROW_NO
               , o.PO_NO
               , o.PO_DT
            FROM PO o
           WHERE o.DEL_YN = 'N'
           ORDER BY
                 ROW_NO"""),
      same(G13, "목록에 거꾸로 가는 번호 붙이기 (최신 글이 가장 큰 번호)", "게시판처럼 최신 줄이 전체 건수, 가장 오래된 줄이 1번이 되게 붙입니다.",
          """
          SELECT
                 ROW_NUMBER() OVER (ORDER BY i.REG_DT, i.ISSUE_NO) AS ROW_NO
               , i.ISSUE_NO
               , i.TITLE
               , i.REG_DT
            FROM ISSUE i
           ORDER BY
                 ROW_NO DESC"""),
      ex(G13, "정렬 칼럼을 화면에서 고르기 (ORDER BY CASE)", ":sortKey 가 'PRICE' 면 단가 순, 'NAME' 이면 품명 순, 그 밖은 품번 순입니다. 타입이 다른 칼럼은 CASE 를 따로 씁니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.UNIT_PRICE
            FROM PART p
           ORDER BY
                 CASE WHEN :sortKey = 'PRICE' THEN p.UNIT_PRICE END
               , CASE WHEN :sortKey = 'NAME' THEN p.PART_NM END
               , p.PART_NO""",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.UNIT_PRICE
            FROM PART p
           ORDER BY
                 CASE WHEN :sortKey = 'PRICE' THEN p.UNIT_PRICE END NULLS LAST
               , CASE WHEN :sortKey = 'NAME' THEN p.PART_NM END
               , p.PART_NO"""),
      ex(G13, "정렬 방향까지 화면에서 고르기 (오름차순 · 내림차순)", ":sortDir 가 'DESC' 면 내림차순, 아니면 오름차순입니다. 방향마다 CASE 를 하나씩 둡니다.",
          """
          SELECT
                 o.PO_NO
               , o.TOTAL_AMT
            FROM PO o
           ORDER BY
                 CASE WHEN :sortDir = 'DESC' THEN o.TOTAL_AMT END DESC
               , CASE WHEN NVL(:sortDir, 'ASC') <> 'DESC' THEN o.TOTAL_AMT END
               , o.PO_NO""",
          """
          SELECT
                 o.PO_NO
               , o.TOTAL_AMT
            FROM PO o
           ORDER BY
                 CASE WHEN :sortDir = 'DESC' THEN o.TOTAL_AMT END DESC
               , CASE WHEN COALESCE(:sortDir, 'ASC') <> 'DESC' THEN o.TOTAL_AMT END
               , o.PO_NO"""),
      same(G13, "목록 맨 아래에 합계 줄 붙이기 (UNION ALL)", "상세 줄 아래에 「합계」 한 줄을 붙입니다. 정렬용 칼럼(SORT_NO)으로 합계 줄을 맨 끝에 둡니다.",
          """
          SELECT
                 t.PO_NO
               , t.STATUS
               , t.TOTAL_AMT
            FROM (
                  SELECT
                         o.PO_NO
                       , o.STATUS
                       , o.TOTAL_AMT
                       , 1 AS SORT_NO
                    FROM PO o
                   WHERE o.VENDOR_CD = 'V1001'
                   UNION ALL
                  SELECT
                         '합계'
                       , NULL
                       , SUM(o.TOTAL_AMT)
                       , 2
                    FROM PO o
                   WHERE o.VENDOR_CD = 'V1001'
                 ) t
           ORDER BY
                 t.SORT_NO
               , t.PO_NO"""),
      same(G13, "그룹 목록 끝에 총계 줄 붙이기 (ROLLUP)", "협력사별 합계 아래에 총계 한 줄이 자동으로 붙습니다. 총계 줄은 그룹 칼럼이 NULL 이라 GROUPING 으로 이름을 붙입니다.",
          """
          SELECT
                 CASE WHEN GROUPING(o.VENDOR_CD) = 1 THEN '총계' ELSE o.VENDOR_CD END AS VENDOR_CD
               , COUNT(*) AS PO_CNT
               , SUM(o.TOTAL_AMT) AS SUM_AMT
            FROM PO o
           GROUP BY
                 ROLLUP(o.VENDOR_CD)
           ORDER BY
                 GROUPING(o.VENDOR_CD)
               , o.VENDOR_CD"""),
      same(G13, "목록에 첨부 파일 수 붙이기", "발주마다 첨부가 몇 개인지 스칼라 서브쿼리로 셉니다. 첨부 테이블은 대상 종류(REF_TYPE)와 번호(REF_NO)로 찾습니다.",
          """
          SELECT
                 o.PO_NO
               , o.STATUS
               , (SELECT COUNT(*) FROM ATTACH a WHERE a.REF_TYPE = 'PO' AND a.REF_NO = o.PO_NO) AS ATTACH_CNT
            FROM PO o
           ORDER BY
                 o.PO_NO"""),
      same(G13, "목록에 첨부 있음 여부(Y/N) 붙이기", "건수는 필요 없고 클립 아이콘만 보일 때 EXISTS 로 확인합니다.",
          """
          SELECT
                 i.ISSUE_NO
               , i.TITLE
               , CASE WHEN EXISTS (
                        SELECT 1
                          FROM ATTACH a
                         WHERE a.REF_TYPE = 'ISSUE'
                           AND a.REF_NO = i.ISSUE_NO
                      ) THEN 'Y' ELSE 'N' END AS ATTACH_YN
            FROM ISSUE i
           ORDER BY
                 i.ISSUE_NO"""),
      ex(G13, "헤더 목록에 상세 건수 · 합계 붙이기", "발주마다 상세 줄 수와 상세 금액 합계를 붙입니다. 상세를 먼저 발주별로 합친 뒤 조인해야 헤더가 여러 줄이 되지 않습니다.",
          """
          SELECT
                 o.PO_NO
               , o.STATUS
               , NVL(s.LINE_CNT, 0) AS LINE_CNT
               , NVL(s.LINE_AMT, 0) AS LINE_AMT
            FROM PO o
               , (
                  SELECT
                         l.PO_NO
                       , COUNT(*) AS LINE_CNT
                       , SUM(l.QTY * l.UNIT_PRICE) AS LINE_AMT
                    FROM PO_LINE l
                   GROUP BY
                         l.PO_NO
                 ) s
           WHERE o.PO_NO = s.PO_NO(+)
             AND o.DEL_YN = 'N'
           ORDER BY
                 o.PO_NO""",
          """
          SELECT
                 o.PO_NO
               , o.STATUS
               , COALESCE(s.LINE_CNT, 0) AS LINE_CNT
               , COALESCE(s.LINE_AMT, 0) AS LINE_AMT
            FROM PO o
            LEFT JOIN (
                  SELECT
                         l.PO_NO
                       , COUNT(*) AS LINE_CNT
                       , SUM(l.QTY * l.UNIT_PRICE) AS LINE_AMT
                    FROM PO_LINE l
                   GROUP BY
                         l.PO_NO
                 ) s
              ON s.PO_NO = o.PO_NO
           WHERE o.DEL_YN = 'N'
           ORDER BY
                 o.PO_NO"""),
      ex(G13, "헤더 목록에 대표 품목 「… 외 N건」 보이기", "발주의 첫 줄 품명 뒤에 나머지 줄 수를 붙입니다. 예: 「휠 어셈블리 외 1건」.",
          """
          SELECT
                 o.PO_NO
               , (SELECT p.PART_NM
                    FROM PO_LINE l, PART p
                   WHERE p.PART_NO = l.PART_NO
                     AND l.PO_NO = o.PO_NO
                     AND l.LINE_NO = 1)
                 || CASE WHEN c.LINE_CNT > 1 THEN ' 외 ' || (c.LINE_CNT - 1) || '건' END AS ITEM_SUMMARY
            FROM PO o
               , (
                  SELECT
                         l.PO_NO
                       , COUNT(*) AS LINE_CNT
                    FROM PO_LINE l
                   GROUP BY
                         l.PO_NO
                 ) c
           WHERE c.PO_NO = o.PO_NO
           ORDER BY
                 o.PO_NO""",
          """
          SELECT
                 o.PO_NO
               , (SELECT p.PART_NM
                    FROM PO_LINE l
                    JOIN PART p
                      ON p.PART_NO = l.PART_NO
                   WHERE l.PO_NO = o.PO_NO
                     AND l.LINE_NO = 1)
                 || CASE WHEN c.LINE_CNT > 1 THEN ' 외 ' || (c.LINE_CNT - 1) || '건' ELSE '' END AS ITEM_SUMMARY
            FROM PO o
            JOIN (
                  SELECT
                         l.PO_NO
                       , COUNT(*) AS LINE_CNT
                    FROM PO_LINE l
                   GROUP BY
                         l.PO_NO
                 ) c
              ON c.PO_NO = o.PO_NO
           ORDER BY
                 o.PO_NO"""),
      same(G13, "목록에 마지막 변경자 · 변경일 보이기", "수정한 적이 있으면 수정자 · 수정일, 없으면 등록자 · 등록일을 보입니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , COALESCE(p.UPD_ID, p.REG_ID) AS LAST_ID
               , TO_CHAR(COALESCE(p.UPD_DT, p.REG_DT), 'YYYY-MM-DD HH24:MI') AS LAST_DT
            FROM PART p
           ORDER BY
                 COALESCE(p.UPD_DT, p.REG_DT) DESC"""),
      same(G13, "상태에 따라 수정 가능 여부 내려 주기 (단추 켜기 · 끄기용)", "작성 중이고 내가 등록한 발주만 수정 가능(Y)으로 내려 화면이 단추를 켜고 끕니다.",
          """
          SELECT
                 o.PO_NO
               , o.STATUS
               , o.REG_ID
               , CASE WHEN o.STATUS = 'DRAFT' AND o.REG_ID = :userId THEN 'Y' ELSE 'N' END AS EDIT_YN
            FROM PO o
           WHERE o.DEL_YN = 'N'
           ORDER BY
                 o.PO_NO DESC"""),
      ex(G13, "지연된 것을 목록 맨 위로 올리기", "끝나지 않았고 기한이 지난 이슈를 먼저, 그다음은 기한이 가까운 순으로 정렬합니다.",
          """
          SELECT
                 i.ISSUE_NO
               , i.TITLE
               , i.STATUS
               , i.DUE_DT
            FROM ISSUE i
           ORDER BY
                 CASE WHEN i.STATUS <> 'CLOSE' AND i.DUE_DT < TRUNC(SYSDATE) THEN 0 ELSE 1 END
               , i.DUE_DT NULLS LAST
               , i.ISSUE_NO""",
          """
          SELECT
                 i.ISSUE_NO
               , i.TITLE
               , i.STATUS
               , i.DUE_DT
            FROM ISSUE i
           ORDER BY
                 CASE WHEN i.STATUS <> 'CLOSE' AND i.DUE_DT < CURRENT_DATE THEN 0 ELSE 1 END
               , i.DUE_DT NULLS LAST
               , i.ISSUE_NO"""),
      ex(G13, "최근 7일 안에 등록한 줄에 NEW 표시", "등록한 지 7일이 안 된 줄은 NEW_YN 이 'Y' 입니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , CASE WHEN p.REG_DT >= TRUNC(SYSDATE) - 6 THEN 'Y' ELSE 'N' END AS NEW_YN
            FROM PART p
           ORDER BY
                 p.REG_DT DESC""",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , CASE WHEN p.REG_DT >= CURRENT_DATE - 6 THEN 'Y' ELSE 'N' END AS NEW_YN
            FROM PART p
           ORDER BY
                 p.REG_DT DESC"""),
      ex(G13, "엑셀 내려받기용 목록 (한글 칼럼 이름 · 코드는 이름으로)", "화면 목록과 같은 조건으로 페이징 없이 전체를 가져오고, 칼럼 이름을 엑셀 머리글로 씁니다.",
          """
          SELECT
                 p.PART_NO AS "품번"
               , p.PART_NM AS "품명"
               , p.CAR_TYPE AS "차종"
               , c.CD_NM AS "부품 유형"
               , v.VENDOR_NM AS "협력사"
               , p.UNIT_PRICE AS "단가"
               , TO_CHAR(p.REG_DT, 'YYYY-MM-DD') AS "등록일"
            FROM PART p, COMMON_CODE c, VENDOR v
           WHERE c.GRP_CD(+) = 'PART_TYPE'
             AND c.CD(+) = p.PART_TYPE
             AND p.VENDOR_CD = v.VENDOR_CD(+)
             AND p.DEL_YN = 'N'
           ORDER BY
                 p.PART_NO""",
          """
          SELECT
                 p.PART_NO AS "품번"
               , p.PART_NM AS "품명"
               , p.CAR_TYPE AS "차종"
               , c.CD_NM AS "부품 유형"
               , v.VENDOR_NM AS "협력사"
               , p.UNIT_PRICE AS "단가"
               , TO_CHAR(p.REG_DT, 'YYYY-MM-DD') AS "등록일"
            FROM PART p
            LEFT JOIN COMMON_CODE c
              ON c.GRP_CD = 'PART_TYPE'
             AND c.CD = p.PART_TYPE
            LEFT JOIN VENDOR v
              ON v.VENDOR_CD = p.VENDOR_CD
           WHERE p.DEL_YN = 'N'
           ORDER BY
                 p.PART_NO"""),
      ex(G13, "내 결재함 목록 (내가 결재할 차례인 문서)", "결재자가 나이고 결재 중인 문서를 기안자 이름과 함께 오래된 요청부터 봅니다.",
          """
          SELECT
                 a.APPR_NO
               , a.TITLE
               , u.USER_NM AS DRAFTER_NM
               , a.REQ_DT
            FROM APPROVAL a, USERS u
           WHERE a.DRAFTER_ID = u.USER_ID(+)
             AND a.APPROVER_ID = :userId
             AND a.STATUS = 'IN_PROGRESS'
           ORDER BY
                 a.REQ_DT""",
          """
          SELECT
                 a.APPR_NO
               , a.TITLE
               , u.USER_NM AS DRAFTER_NM
               , a.REQ_DT
            FROM APPROVAL a
            LEFT JOIN USERS u
              ON u.USER_ID = a.DRAFTER_ID
           WHERE a.APPROVER_ID = :userId
             AND a.STATUS = 'IN_PROGRESS'
           ORDER BY
                 a.REQ_DT"""),
      ex(G13, "발주 목록에 결재 상태 붙이기 (문서 번호로 조인)", "발주마다 결재 문서의 상태 이름을 보입니다. 결재를 올리지 않은 발주도 나오게 아우터 조인으로 둡니다.",
          """
          SELECT
                 o.PO_NO
               , o.STATUS
               , a.APPR_NO
               , c.CD_NM AS APPR_STATUS_NM
            FROM PO o, APPROVAL a, COMMON_CODE c
           WHERE a.DOC_TYPE(+) = 'PO'
             AND a.DOC_NO(+) = o.PO_NO
             AND c.GRP_CD(+) = 'APPR_STATUS'
             AND c.CD(+) = a.STATUS
           ORDER BY
                 o.PO_NO""",
          """
          SELECT
                 o.PO_NO
               , o.STATUS
               , a.APPR_NO
               , c.CD_NM AS APPR_STATUS_NM
            FROM PO o
            LEFT JOIN APPROVAL a
              ON a.DOC_TYPE = 'PO'
             AND a.DOC_NO = o.PO_NO
            LEFT JOIN COMMON_CODE c
              ON c.GRP_CD = 'APPR_STATUS'
             AND c.CD = a.STATUS
           ORDER BY
                 o.PO_NO"""),
      same(G14, "상세 화면 한 건 조회 (PK 로)", "목록에서 고른 줄의 키로 한 건을 가져옵니다. 결과는 0건 아니면 1건입니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.CAR_TYPE
               , p.PART_TYPE
               , p.UNIT_PRICE
               , p.VENDOR_CD
               , p.STATUS
               , p.REMARK
            FROM PART p
           WHERE p.PART_NO = :partNo"""),
      ex(G14, "상세 화면 한 건 조회 — 코드 이름 · 협력사 이름 · 등록자 이름까지", "상세 화면에 보일 이름들을 한 번에 가져옵니다. 이름을 못 찾아도 부품은 나오게 모두 아우터 조인입니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , c.CD_NM AS PART_TYPE_NM
               , v.VENDOR_NM
               , u.USER_NM AS REG_NM
               , TO_CHAR(p.REG_DT, 'YYYY-MM-DD HH24:MI') AS REG_DT
            FROM PART p, COMMON_CODE c, VENDOR v, USERS u
           WHERE c.GRP_CD(+) = 'PART_TYPE'
             AND c.CD(+) = p.PART_TYPE
             AND p.VENDOR_CD = v.VENDOR_CD(+)
             AND p.REG_ID = u.USER_ID(+)
             AND p.PART_NO = :partNo""",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , c.CD_NM AS PART_TYPE_NM
               , v.VENDOR_NM
               , u.USER_NM AS REG_NM
               , TO_CHAR(p.REG_DT, 'YYYY-MM-DD HH24:MI') AS REG_DT
            FROM PART p
            LEFT JOIN COMMON_CODE c
              ON c.GRP_CD = 'PART_TYPE'
             AND c.CD = p.PART_TYPE
            LEFT JOIN VENDOR v
              ON v.VENDOR_CD = p.VENDOR_CD
            LEFT JOIN USERS u
              ON u.USER_ID = p.REG_ID
           WHERE p.PART_NO = :partNo"""),
      ex(G14, "상세 화면의 아래 그리드 (헤더 번호로 상세 줄 조회)", "발주 번호로 상세 줄을 품명과 함께 줄 번호 순으로 가져옵니다.",
          """
          SELECT
                 l.LINE_NO
               , l.PART_NO
               , p.PART_NM
               , l.QTY
               , l.UNIT_PRICE
               , l.QTY * l.UNIT_PRICE AS AMT
            FROM PO_LINE l, PART p
           WHERE l.PART_NO = p.PART_NO(+)
             AND l.PO_NO = :poNo
           ORDER BY
                 l.LINE_NO""",
          """
          SELECT
                 l.LINE_NO
               , l.PART_NO
               , p.PART_NM
               , l.QTY
               , l.UNIT_PRICE
               , l.QTY * l.UNIT_PRICE AS AMT
            FROM PO_LINE l
            LEFT JOIN PART p
              ON p.PART_NO = l.PART_NO
           WHERE l.PO_NO = :poNo
           ORDER BY
                 l.LINE_NO"""),
      ex(G14, "상세 화면의 이전 건 · 다음 건 번호", "지금 보는 발주의 앞 번호와 뒤 번호를 구해 「이전 · 다음」 단추에 씁니다. 없으면 NULL 입니다.",
          """
          SELECT
                 (SELECT MAX(o.PO_NO) FROM PO o WHERE o.PO_NO < :poNo AND o.DEL_YN = 'N') AS PREV_PO_NO
               , (SELECT MIN(o.PO_NO) FROM PO o WHERE o.PO_NO > :poNo AND o.DEL_YN = 'N') AS NEXT_PO_NO
            FROM DUAL""",
          """
          SELECT
                 (SELECT MAX(o.PO_NO) FROM PO o WHERE o.PO_NO < :poNo AND o.DEL_YN = 'N') AS PREV_PO_NO
               , (SELECT MIN(o.PO_NO) FROM PO o WHERE o.PO_NO > :poNo AND o.DEL_YN = 'N') AS NEXT_PO_NO"""),
      same(G14, "상세 화면의 첨부 파일 목록", "대상 종류와 번호로 첨부를 가져옵니다. 발주면 'PO', 이슈면 'ISSUE' 를 넘깁니다.",
          """
          SELECT
                 a.ATTACH_ID
               , a.FILE_NM
               , a.FILE_SIZE
               , a.REG_ID
               , a.REG_DT
            FROM ATTACH a
           WHERE a.REF_TYPE = :refType
             AND a.REF_NO = :refNo
           ORDER BY
                 a.ATTACH_ID"""),
      ex(G14, "상세 화면의 변경 이력 목록", "부품의 이력을 최근 것부터 봅니다. 변경 종류 코드(C · U · D)는 한글로 바꿉니다.",
          """
          SELECT
                 h.HIST_SEQ
               , DECODE(h.CHG_TYPE, 'C', '등록', 'U', '수정', 'D', '삭제') AS CHG_TYPE_NM
               , h.UNIT_PRICE
               , h.STATUS
               , h.CHG_ID
               , h.CHG_DT
            FROM PART_HIST h
           WHERE h.PART_NO = :partNo
           ORDER BY
                 h.HIST_SEQ DESC""",
          """
          SELECT
                 h.HIST_SEQ
               , CASE h.CHG_TYPE WHEN 'C' THEN '등록' WHEN 'U' THEN '수정' WHEN 'D' THEN '삭제' END AS CHG_TYPE_NM
               , h.UNIT_PRICE
               , h.STATUS
               , h.CHG_ID
               , h.CHG_DT
            FROM PART_HIST h
           WHERE h.PART_NO = :partNo
           ORDER BY
                 h.HIST_SEQ DESC"""),
      same(G14, "콤보 목록 — 공통코드 (사용 중인 것만, 정렬 순서대로)", "그룹 코드 하나의 코드와 이름을 콤보에 넣을 값 · 레이블로 가져옵니다.",
          """
          SELECT
                 c.CD AS VALUE
               , c.CD_NM AS LABEL
            FROM COMMON_CODE c
           WHERE c.GRP_CD = :grpCd
             AND c.USE_YN = 'Y'
           ORDER BY
                 c.SORT_SEQ"""),
      ex(G14, "콤보 목록 — 맨 위에 「전체」 줄 붙이기", "조회 조건 콤보에 쓸 「전체」 줄을 SQL 에서 붙입니다. 정렬 값을 0 으로 줘 맨 위에 둡니다.",
          """
          SELECT
                 t.VALUE
               , t.LABEL
            FROM (
                  SELECT '' AS VALUE, '전체' AS LABEL, 0 AS SORT_SEQ
                    FROM DUAL
                   UNION ALL
                  SELECT c.CD, c.CD_NM, c.SORT_SEQ
                    FROM COMMON_CODE c
                   WHERE c.GRP_CD = 'CAR_TYPE'
                     AND c.USE_YN = 'Y'
                 ) t
           ORDER BY
                 t.SORT_SEQ""",
          """
          SELECT
                 t.VALUE
               , t.LABEL
            FROM (
                  SELECT '' AS VALUE, '전체' AS LABEL, 0 AS SORT_SEQ
                   UNION ALL
                  SELECT c.CD, c.CD_NM, c.SORT_SEQ
                    FROM COMMON_CODE c
                   WHERE c.GRP_CD = 'CAR_TYPE'
                     AND c.USE_YN = 'Y'
                 ) t
           ORDER BY
                 t.SORT_SEQ"""),
      ex(G14, "콤보 목록 — 지금 저장된 값이 미사용 코드여도 보이게", "수정 화면에서 예전에 고른 코드가 미사용으로 바뀌었어도 콤보에 남겨 둡니다. 사용 중인 코드 + 지금 값(:cd) 입니다.",
          """
          SELECT
                 c.CD AS VALUE
               , c.CD_NM || DECODE(c.USE_YN, 'N', ' (미사용)') AS LABEL
            FROM COMMON_CODE c
           WHERE c.GRP_CD = 'PART_TYPE'
             AND (c.USE_YN = 'Y' OR c.CD = :cd)
           ORDER BY
                 c.SORT_SEQ""",
          """
          SELECT
                 c.CD AS VALUE
               , c.CD_NM || CASE WHEN c.USE_YN = 'N' THEN ' (미사용)' ELSE '' END AS LABEL
            FROM COMMON_CODE c
           WHERE c.GRP_CD = 'PART_TYPE'
             AND (c.USE_YN = 'Y' OR c.CD = :cd)
           ORDER BY
                 c.SORT_SEQ"""),
      same(G14, "콤보 목록 — 코드와 이름을 함께 보이기 ([V1001] 대성정밀)", "협력사 콤보의 레이블을 「[코드] 이름」으로 만듭니다.",
          """
          SELECT
                 v.VENDOR_CD AS VALUE
               , '[' || v.VENDOR_CD || '] ' || TRIM(v.VENDOR_NM) AS LABEL
            FROM VENDOR v
           WHERE v.USE_YN = 'Y'
           ORDER BY
                 v.VENDOR_NM"""),
      same(G14, "연쇄 콤보 — 앞 콤보에서 고른 값에 딸린 목록 (부서 → 사용자)", "부서를 고르면 그 부서의 사용자만 다음 콤보에 넣습니다. 앞 콤보 값이 바뀔 때마다 다시 조회합니다.",
          """
          SELECT
                 u.USER_ID AS VALUE
               , u.USER_NM AS LABEL
            FROM USERS u
           WHERE u.DEPT_CD = :deptCd
             AND u.USE_YN = 'Y'
           ORDER BY
                 u.USER_NM"""),
      same(G14, "연쇄 콤보 — 데이터에 실제로 있는 값만 (그 차종에 있는 부품 유형)", "코드 전체가 아니라 고른 차종의 부품에 쓰인 유형만 콤보에 넣습니다.",
          """
          SELECT
                 c.CD AS VALUE
               , c.CD_NM AS LABEL
            FROM COMMON_CODE c
           WHERE c.GRP_CD = 'PART_TYPE'
             AND EXISTS (
                  SELECT 1
                    FROM PART p
                   WHERE p.PART_TYPE = c.CD
                     AND p.CAR_TYPE = :carType
                     AND p.DEL_YN = 'N'
                 )
           ORDER BY
                 c.SORT_SEQ"""),
      same(G14, "연도 콤보 — 데이터에 있는 연도만", "발주가 있는 연도를 최근 연도부터 콤보에 넣습니다.",
          """
          SELECT DISTINCT
                 TO_CHAR(o.PO_DT, 'YYYY') AS VALUE
            FROM PO o
           ORDER BY
                 VALUE DESC"""),
      ex(G14, "부서 트리 콤보 (상위 → 하위 순서, 들여쓰기)", "부서를 계층 순서로 가져오고 단계(LVL)만큼 들여쓴 이름을 만듭니다. Oracle 은 CONNECT BY, PostgreSQL · MySQL 은 WITH RECURSIVE 입니다.",
          """
          SELECT
                 d.DEPT_CD AS VALUE
               , LPAD(' ', (LEVEL - 1) * 2) || d.DEPT_NM AS LABEL
               , LEVEL AS LVL
            FROM DEPT d
           WHERE d.USE_YN = 'Y'
           START WITH d.UP_DEPT_CD IS NULL
          CONNECT BY PRIOR d.DEPT_CD = d.UP_DEPT_CD
           ORDER SIBLINGS BY
                 d.SORT_SEQ""",
          """
          WITH RECURSIVE T AS (
                SELECT d.DEPT_CD, d.DEPT_NM, d.USE_YN, 1 AS LVL, CAST(LPAD(CAST(d.SORT_SEQ AS VARCHAR), 3, '0') AS VARCHAR(200)) AS SORT_PATH
                  FROM DEPT d
                 WHERE d.UP_DEPT_CD IS NULL
                 UNION ALL
                SELECT d.DEPT_CD, d.DEPT_NM, d.USE_YN, t.LVL + 1, CAST(t.SORT_PATH || LPAD(CAST(d.SORT_SEQ AS VARCHAR), 3, '0') AS VARCHAR(200))
                  FROM DEPT d
                  JOIN T t
                    ON t.DEPT_CD = d.UP_DEPT_CD
               )
          SELECT
                 t.DEPT_CD AS VALUE
               , REPEAT(' ', (t.LVL - 1) * 2) || t.DEPT_NM AS LABEL
               , t.LVL
            FROM T t
           WHERE t.USE_YN = 'Y'
           ORDER BY
                 t.SORT_PATH"""),
      ex(G14, "찾기 팝업 — 부품 (품번 앞부분 또는 품명, 최대 50건)", "입력 필드 옆 돋보기 팝업. 검색어가 품번 앞부분이거나 품명에 들어 있으면 나오고, 결과가 많아도 50건까지만 가져옵니다.",
          """
          SELECT *
            FROM (
                  SELECT
                         p.PART_NO
                       , p.PART_NM
                       , p.CAR_TYPE
                    FROM PART p
                   WHERE p.USE_YN = 'Y'
                     AND p.DEL_YN = 'N'
                     AND (:keyword IS NULL OR p.PART_NO LIKE :keyword || '%' OR p.PART_NM LIKE '%' || :keyword || '%')
                   ORDER BY
                         p.PART_NO
                 )
           WHERE ROWNUM <= 50""",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.CAR_TYPE
            FROM PART p
           WHERE p.USE_YN = 'Y'
             AND p.DEL_YN = 'N'
             AND (CAST(:keyword AS VARCHAR) IS NULL OR p.PART_NO LIKE :keyword || '%' OR p.PART_NM LIKE '%' || :keyword || '%')
           ORDER BY
                 p.PART_NO
           LIMIT 50"""),
      ex(G14, "찾기 팝업 — 협력사 (이름 또는 사업자번호, 하이픈 없이 입력해도)", "사업자번호는 하이픈을 뺀 값끼리 비교해 1234567890 으로 입력해도 찾습니다.",
          """
          SELECT
                 v.VENDOR_CD
               , v.VENDOR_NM
               , v.BIZ_NO
            FROM VENDOR v
           WHERE v.USE_YN = 'Y'
             AND (:keyword IS NULL
                  OR v.VENDOR_NM LIKE '%' || :keyword || '%'
                  OR REPLACE(v.BIZ_NO, '-', '') LIKE REPLACE(:keyword, '-', '') || '%')
           ORDER BY
                 v.VENDOR_NM""",
          """
          SELECT
                 v.VENDOR_CD
               , v.VENDOR_NM
               , v.BIZ_NO
            FROM VENDOR v
           WHERE v.USE_YN = 'Y'
             AND (CAST(:keyword AS VARCHAR) IS NULL
                  OR v.VENDOR_NM LIKE '%' || :keyword || '%'
                  OR REPLACE(v.BIZ_NO, '-', '') LIKE REPLACE(:keyword, '-', '') || '%')
           ORDER BY
                 v.VENDOR_NM"""),
      ex(G14, "찾기 팝업 — 사용자 (이름 또는 ID, 부서 이름과 함께)", "담당자 지정 팝업. 같은 이름이 있어도 구분되게 부서 이름을 같이 보입니다.",
          """
          SELECT
                 u.USER_ID
               , u.USER_NM
               , d.DEPT_NM
            FROM USERS u, DEPT d
           WHERE u.DEPT_CD = d.DEPT_CD(+)
             AND u.USE_YN = 'Y'
             AND (:keyword IS NULL OR u.USER_NM LIKE '%' || :keyword || '%' OR u.USER_ID LIKE :keyword || '%')
           ORDER BY
                 u.USER_NM""",
          """
          SELECT
                 u.USER_ID
               , u.USER_NM
               , d.DEPT_NM
            FROM USERS u
            LEFT JOIN DEPT d
              ON d.DEPT_CD = u.DEPT_CD
           WHERE u.USE_YN = 'Y'
             AND (CAST(:keyword AS VARCHAR) IS NULL OR u.USER_NM LIKE '%' || :keyword || '%' OR u.USER_ID LIKE :keyword || '%')
           ORDER BY
                 u.USER_NM"""),
      same(G14, "찾기 팝업 — 이미 추가한 것은 빼고 보이기", "BOM 에 자품목을 추가하는 팝업에서 그 모품목에 이미 들어 있는 부품과 모품목 자신을 뺍니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
            FROM PART p
           WHERE p.USE_YN = 'Y'
             AND p.CAR_TYPE = 'NX4'
             AND p.PART_NO <> :parentPartNo
             AND NOT EXISTS (
                  SELECT 1
                    FROM BOM b
                   WHERE b.PARENT_PART_NO = :parentPartNo
                     AND b.CHILD_PART_NO = p.PART_NO
                 )
           ORDER BY
                 p.PART_NO"""),
      ex(G14, "입력 중 자동 완성 (앞 문자열 일치, 10건)", "입력한 문자열로 시작하는 품명을 겹치지 않게 10건만 가져옵니다.",
          """
          SELECT *
            FROM (
                  SELECT DISTINCT
                         p.PART_NM
                    FROM PART p
                   WHERE p.PART_NM LIKE :keyword || '%'
                   ORDER BY
                         p.PART_NM
                 )
           WHERE ROWNUM <= 10""",
          """
          SELECT DISTINCT
                 p.PART_NM
            FROM PART p
           WHERE p.PART_NM LIKE :keyword || '%'
           ORDER BY
                 p.PART_NM
           LIMIT 10"""),
      same(G14, "코드 값 하나의 이름만 가져오기", "코드 하나를 이름으로 바꿀 때. 결과가 없으면 코드가 틀린 것입니다.",
          """
          SELECT
                 c.CD_NM
            FROM COMMON_CODE c
           WHERE c.GRP_CD = :grpCd
             AND c.CD = :cd"""),
      same(G14, "있는지 없는지만 Y/N 으로 받기", "품번이 부품 테이블에 있는지 확인합니다. 줄이 없어도 항상 한 줄('Y' 또는 'N')이 나옵니다.",
          """
          SELECT
                 CASE WHEN COUNT(*) > 0 THEN 'Y' ELSE 'N' END AS EXIST_YN
            FROM PART p
           WHERE p.PART_NO = :partNo"""),
      ex(G14, "내가 최근에 발주한 협력사 5곳 (최근 사용 목록)", "내 발주 중 협력사별 마지막 발주일이 최근인 순으로 5곳. 자주 쓰는 값을 팝업 위에 보일 때 씁니다.",
          """
          SELECT *
            FROM (
                  SELECT
                         o.VENDOR_CD
                       , MAX(o.PO_DT) AS LAST_PO_DT
                    FROM PO o
                   WHERE o.BUYER_ID = :userId
                   GROUP BY
                         o.VENDOR_CD
                   ORDER BY
                         LAST_PO_DT DESC
                 )
           WHERE ROWNUM <= 5""",
          """
          SELECT
                 o.VENDOR_CD
               , MAX(o.PO_DT) AS LAST_PO_DT
            FROM PO o
           WHERE o.BUYER_ID = :userId
           GROUP BY
                 o.VENDOR_CD
           ORDER BY
                 LAST_PO_DT DESC
           LIMIT 5"""),
      ex(G14, "부품을 고르면 기준 단가 · 협력사를 따라 채우기", "그리드에서 품번을 고르면 그 부품의 이름 · 단가 · 협력사를 가져와 같은 줄에 채웁니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , NVL(p.UNIT_PRICE, 0) AS UNIT_PRICE
               , p.VENDOR_CD
               , v.VENDOR_NM
            FROM PART p, VENDOR v
           WHERE p.VENDOR_CD = v.VENDOR_CD(+)
             AND p.PART_NO = :partNo""",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , COALESCE(p.UNIT_PRICE, 0) AS UNIT_PRICE
               , p.VENDOR_CD
               , v.VENDOR_NM
            FROM PART p
            LEFT JOIN VENDOR v
              ON v.VENDOR_CD = p.VENDOR_CD
           WHERE p.PART_NO = :partNo"""),
      same(G15, "저장 전 중복 확인 — 등록할 때 (같은 품번이 있는지)", "건수가 0 이면 등록할 수 있습니다. 서비스에서 1 이상이면 「이미 등록된 품번입니다」로 막습니다.",
          """
          SELECT
                 COUNT(*) AS DUP_CNT
            FROM PART p
           WHERE p.PART_NO = :partNo"""),
      same(G15, "저장 전 중복 확인 — 수정할 때 (자기 자신은 빼고)", "수정 화면에서는 자기 줄이 항상 걸리므로 키가 다른 줄만 셉니다. 같은 사업자번호를 쓰는 다른 협력사 수.",
          """
          SELECT
                 COUNT(*) AS DUP_CNT
            FROM VENDOR v
           WHERE v.BIZ_NO = :bizNo
             AND v.VENDOR_CD <> :vendorCd"""),
      ex(G15, "저장 전 중복 확인 — 등록 · 수정 공용 (키가 없으면 등록으로 보기)", ":vendorCd 가 NULL 이면(등록) 전체에서, 값이 있으면(수정) 자기 자신을 빼고 찾습니다. 쿼리 하나로 두 화면에 씁니다.",
          """
          SELECT
                 COUNT(*) AS DUP_CNT
            FROM VENDOR v
           WHERE v.BIZ_NO = :bizNo
             AND (:vendorCd IS NULL OR v.VENDOR_CD <> :vendorCd)""",
          """
          SELECT
                 COUNT(*) AS DUP_CNT
            FROM VENDOR v
           WHERE v.BIZ_NO = :bizNo
             AND (CAST(:vendorCd AS VARCHAR) IS NULL OR v.VENDOR_CD <> :vendorCd)"""),
      same(G15, "저장 전 중복 확인 — 이름을 대소문자 · 공백 무시하고 비교", "「미래 정공」과 「미래정공」을 같은 이름으로 봅니다. 양쪽에서 공백을 빼고 대문자로 바꿔 비교합니다.",
          """
          SELECT
                 COUNT(*) AS DUP_CNT
            FROM VENDOR v
           WHERE UPPER(REPLACE(v.VENDOR_NM, ' ', '')) = UPPER(REPLACE(:vendorNm, ' ', ''))"""),
      ex(G15, "채번 — 다음 줄 번호 (MAX + 1)", "발주 상세의 다음 줄 번호. 줄이 하나도 없으면 1 입니다.",
          """
          SELECT
                 NVL(MAX(l.LINE_NO), 0) + 1 AS NEXT_LINE_NO
            FROM PO_LINE l
           WHERE l.PO_NO = :poNo""",
          """
          SELECT
                 COALESCE(MAX(l.LINE_NO), 0) + 1 AS NEXT_LINE_NO
            FROM PO_LINE l
           WHERE l.PO_NO = :poNo"""),
      ex(G15, "채번 — 접두어 + 연도 + 일련번호 (PO-2026-0115)", "올해 번호 중 끝 4자리가 가장 큰 값에 1 을 더해 다음 번호를 만듭니다. 동시에 저장하면 같은 번호가 나올 수 있으니 PK 로 막고 다시 시도하거나 시퀀스를 씁니다.",
          """
          SELECT
                 'PO-' || TO_CHAR(SYSDATE, 'YYYY') || '-'
                 || LPAD(NVL(MAX(TO_NUMBER(SUBSTR(o.PO_NO, -4))), 0) + 1, 4, '0') AS NEXT_PO_NO
            FROM PO o
           WHERE o.PO_NO LIKE 'PO-' || TO_CHAR(SYSDATE, 'YYYY') || '-%'""",
          """
          SELECT
                 'PO-' || TO_CHAR(CURRENT_DATE, 'YYYY') || '-'
                 || LPAD(CAST(COALESCE(MAX(CAST(RIGHT(o.PO_NO, 4) AS INTEGER)), 0) + 1 AS VARCHAR), 4, '0') AS NEXT_PO_NO
            FROM PO o
           WHERE o.PO_NO LIKE 'PO-' || TO_CHAR(CURRENT_DATE, 'YYYY') || '-%'"""),
      ex(G15, "채번 — 시퀀스에서 번호를 먼저 받기", "INSERT 하기 전에 번호를 받아 두면 헤더와 상세 · 첨부에 같은 번호를 쓸 수 있습니다. MySQL 은 시퀀스가 없어 AUTO_INCREMENT 로 넣은 뒤 LAST_INSERT_ID() 로 받습니다.",
          """
          SELECT
                 SEQ_ATTACH.NEXTVAL AS ATTACH_ID
            FROM DUAL""",
          """
          SELECT
                 NEXTVAL('SEQ_ATTACH') AS ATTACH_ID"""),
      ex(G15, "등록 — 등록자 · 등록일과 함께 넣기 (INSERT)", "화면에서 받은 값에 로그인 사용자와 DB 시각을 더해 넣습니다. 상태 · 사용 여부 같은 처음 값은 고정으로 넣습니다.",
          """
          INSERT INTO PART (PART_NO, PART_NM, CAR_TYPE, PART_TYPE, UNIT_PRICE, VENDOR_CD, STATUS, USE_YN, DEL_YN, REG_ID, REG_DT)
          VALUES (:newPartNo, :partNm, :carType, :partType, :unitPrice, :vendorCd, 'DEV', 'Y', 'N', :userId, SYSDATE)""",
          """
          INSERT INTO PART (PART_NO, PART_NM, CAR_TYPE, PART_TYPE, UNIT_PRICE, VENDOR_CD, STATUS, USE_YN, DEL_YN, REG_ID, REG_DT)
          VALUES (:newPartNo, :partNm, :carType, :partType, CAST(:unitPrice AS NUMERIC), :vendorCd, 'DEV', 'Y', 'N', :userId, NOW())"""),
      ex(G15, "등록 — 값이 비어 오면 기본값으로 넣기", "정렬 순서를 입력하지 않으면 99, 사용 여부가 없으면 'Y' 로 넣습니다.",
          """
          INSERT INTO COMMON_CODE (GRP_CD, CD, CD_NM, SORT_SEQ, USE_YN)
          VALUES (:grpCd, :newCd, :cdNm, NVL(:sortSeq, 99), NVL(:useYn, 'Y'))""",
          """
          INSERT INTO COMMON_CODE (GRP_CD, CD, CD_NM, SORT_SEQ, USE_YN)
          VALUES (:grpCd, :newCd, :cdNm, COALESCE(CAST(:sortSeq AS INTEGER), 99), COALESCE(:useYn, 'Y'))"""),
      ex(G15, "등록 — 다음 줄 번호를 채번하면서 넣기 (INSERT … SELECT MAX + 1)", "줄 번호를 따로 조회하지 않고 INSERT 문 안에서 MAX + 1 로 구합니다.",
          """
          INSERT INTO PO_LINE (PO_NO, LINE_NO, PART_NO, QTY, UNIT_PRICE, RCV_QTY, DUE_DT)
          SELECT
                 :poNo
               , NVL(MAX(l.LINE_NO), 0) + 1
               , :partNo
               , :qty
               , :unitPrice
               , 0
               , TO_DATE(:dueDt, 'YYYY-MM-DD')
            FROM PO_LINE l
           WHERE l.PO_NO = :poNo""",
          """
          INSERT INTO PO_LINE (PO_NO, LINE_NO, PART_NO, QTY, UNIT_PRICE, RCV_QTY, DUE_DT)
          SELECT
                 :poNo
               , COALESCE(MAX(l.LINE_NO), 0) + 1
               , :partNo
               , CAST(:qty AS NUMERIC)
               , CAST(:unitPrice AS NUMERIC)
               , 0
               , CAST(:dueDt AS DATE)
            FROM PO_LINE l
           WHERE l.PO_NO = :poNo"""),
      ex(G15, "등록 — 시퀀스 번호로 넣기", "PK 를 시퀀스에서 바로 받아 넣습니다. MySQL 은 AUTO_INCREMENT 칼럼을 빼고 넣습니다.",
          """
          INSERT INTO ATTACH (ATTACH_ID, REF_TYPE, REF_NO, FILE_NM, FILE_SIZE, REG_ID, REG_DT)
          VALUES (SEQ_ATTACH.NEXTVAL, :refType, :refNo, :fileNm, :fileSize, :userId, SYSDATE)""",
          """
          INSERT INTO ATTACH (ATTACH_ID, REF_TYPE, REF_NO, FILE_NM, FILE_SIZE, REG_ID, REG_DT)
          VALUES (NEXTVAL('SEQ_ATTACH'), :refType, :refNo, :fileNm, CAST(:fileSize AS INTEGER), :userId, NOW())"""),
      ex(G15, "수정 — 수정자 · 수정일과 함께 바꾸기 (UPDATE)", "화면에서 받은 값으로 바꾸고 누가 언제 바꿨는지 남깁니다. 결과가 0건이면 대상이 없는 것입니다.",
          """
          UPDATE PART
             SET PART_NM = :partNm
               , UNIT_PRICE = :unitPrice
               , REMARK = :remark
               , UPD_ID = :userId
               , UPD_DT = SYSDATE
           WHERE PART_NO = :partNo""",
          """
          UPDATE PART
             SET PART_NM = :partNm
               , UNIT_PRICE = CAST(:unitPrice AS NUMERIC)
               , REMARK = :remark
               , UPD_ID = :userId
               , UPD_DT = NOW()
           WHERE PART_NO = :partNo"""),
      ex(G15, "수정 — 값이 넘어온 칼럼만 바꾸기 (NULL 이면 원래 값 그대로)", "바꿀 값만 보내는 화면에서 씁니다. 바인드가 NULL 인 칼럼은 지금 값을 다시 넣어 그대로 둡니다. 이 방식으로는 값을 NULL 로 비울 수 없습니다.",
          """
          UPDATE PART
             SET PART_NM = NVL(:partNm, PART_NM)
               , UNIT_PRICE = NVL(:unitPrice, UNIT_PRICE)
               , REMARK = NVL(:remark, REMARK)
               , UPD_ID = :userId
               , UPD_DT = SYSDATE
           WHERE PART_NO = :partNo""",
          """
          UPDATE PART
             SET PART_NM = COALESCE(:partNm, PART_NM)
               , UNIT_PRICE = COALESCE(CAST(:unitPrice AS NUMERIC), UNIT_PRICE)
               , REMARK = COALESCE(:remark, REMARK)
               , UPD_ID = :userId
               , UPD_DT = NOW()
           WHERE PART_NO = :partNo"""),
      ex(G15, "수정 — 다른 사람이 먼저 고쳤으면 반영하지 않기 (수정일 비교)", "화면을 열 때 읽은 수정일(:updDt)이 지금 값과 같을 때만 수정합니다. 결과가 0건이면 그사이 다른 사람이 고친 것이니 다시 조회하게 합니다.",
          """
          UPDATE PART
             SET UNIT_PRICE = :unitPrice
               , UPD_ID = :userId
               , UPD_DT = SYSDATE
           WHERE PART_NO = :partNo
             AND NVL(UPD_DT, REG_DT) = TO_DATE(:updDt, 'YYYY-MM-DD HH24:MI:SS')""",
          """
          UPDATE PART
             SET UNIT_PRICE = CAST(:unitPrice AS NUMERIC)
               , UPD_ID = :userId
               , UPD_DT = NOW()
           WHERE PART_NO = :partNo
             AND COALESCE(UPD_DT, REG_DT) = CAST(:updDt AS TIMESTAMP)"""),
      ex(G15, "수정 — 상태가 맞을 때만 바꾸기 (작성 중인 발주만)", "이미 승인 요청한 발주는 수정되지 않게 WHERE 에 상태를 겁니다. 결과가 0건이면 「수정할 수 없는 상태」로 알립니다.",
          """
          UPDATE PO
             SET DUE_DT = TO_DATE(:dueDt, 'YYYY-MM-DD')
               , REMARK = :remark
               , UPD_ID = :userId
               , UPD_DT = SYSDATE
           WHERE PO_NO = :poNo
             AND STATUS = 'DRAFT'""",
          """
          UPDATE PO
             SET DUE_DT = CAST(:dueDt AS DATE)
               , REMARK = :remark
               , UPD_ID = :userId
               , UPD_DT = NOW()
           WHERE PO_NO = :poNo
             AND STATUS = 'DRAFT'"""),
      ex(G15, "수정 — 지금 값에 더하기 (입고 처리, 발주 수량을 넘지 않을 때만)", "입고 수량에 이번 입고분을 더합니다. 더한 값이 발주 수량을 넘으면 0건이 되어 초과 입고를 막습니다.",
          """
          UPDATE PO_LINE
             SET RCV_QTY = RCV_QTY + :qty
           WHERE PO_NO = :poNo
             AND LINE_NO = :lineNo
             AND RCV_QTY + :qty <= QTY""",
          """
          UPDATE PO_LINE
             SET RCV_QTY = RCV_QTY + CAST(:qty AS NUMERIC)
           WHERE PO_NO = :poNo
             AND LINE_NO = CAST(:lineNo AS INTEGER)
             AND RCV_QTY + CAST(:qty AS NUMERIC) <= QTY"""),
      same(G15, "수정 — 상세가 모두 입고되면 헤더를 입고 완료로 바꾸기", "덜 입고된 상세가 한 줄도 없을 때만 발주 상태를 바꿉니다. 입고 처리 뒤에 이어서 실행합니다.",
          """
          UPDATE PO
             SET STATUS = 'RECEIVED'
           WHERE PO_NO = :poNo
             AND STATUS = 'ORDERED'
             AND NOT EXISTS (
                  SELECT 1
                    FROM PO_LINE l
                   WHERE l.PO_NO = :poNo
                     AND l.RCV_QTY < l.QTY
                 )"""),
      ex(G15, "수정 — 상세 합계를 헤더 금액에 다시 넣기", "상세를 저장한 뒤 헤더의 합계 금액을 상세 합으로 맞춥니다. 상세가 없으면 0 입니다.",
          """
          UPDATE PO o
             SET o.TOTAL_AMT = (
                  SELECT NVL(SUM(l.QTY * l.UNIT_PRICE), 0)
                    FROM PO_LINE l
                   WHERE l.PO_NO = o.PO_NO
                 )
           WHERE o.PO_NO = :poNo""",
          """
          UPDATE PO o
             SET TOTAL_AMT = (
                  SELECT COALESCE(SUM(l.QTY * l.UNIT_PRICE), 0)
                    FROM PO_LINE l
                   WHERE l.PO_NO = o.PO_NO
                 )
           WHERE o.PO_NO = :poNo"""),
      same(G15, "수정 — 사용 여부 뒤집기 (Y ↔ N)", "지금 값이 Y 면 N, 아니면 Y 로 바꿉니다. 목록의 사용 여부 스위치에 씁니다.",
          """
          UPDATE COMMON_CODE
             SET USE_YN = CASE USE_YN WHEN 'Y' THEN 'N' ELSE 'Y' END
           WHERE GRP_CD = :grpCd
             AND CD = :cd"""),
      ex(G15, "수정 — 정렬 순서 사이에 끼워 넣기 (뒤 순서를 하나씩 밀기)", "새 코드를 :sortSeq 자리에 넣기 전에 그 자리부터 뒤의 순서를 1씩 늘립니다.",
          """
          UPDATE COMMON_CODE
             SET SORT_SEQ = SORT_SEQ + 1
           WHERE GRP_CD = :grpCd
             AND SORT_SEQ >= :sortSeq""",
          """
          UPDATE COMMON_CODE
             SET SORT_SEQ = SORT_SEQ + 1
           WHERE GRP_CD = :grpCd
             AND SORT_SEQ >= CAST(:sortSeq AS INTEGER)"""),
      ex(G15, "수정 — 체크한 여러 건의 상태를 한 번에 바꾸기", "목록에서 체크한 이슈들을 종결로 바꿉니다. 이미 종결된 것은 건드리지 않습니다. 남는 바인드는 NULL 로 둡니다.",
          """
          UPDATE ISSUE
             SET STATUS = 'CLOSE'
               , CLOSE_DT = SYSDATE
           WHERE ISSUE_NO IN (:issueNo1, :issueNo2, :issueNo3)
             AND STATUS <> 'CLOSE'""",
          """
          UPDATE ISSUE
             SET STATUS = 'CLOSE'
               , CLOSE_DT = NOW()
           WHERE ISSUE_NO IN (:issueNo1, :issueNo2, :issueNo3)
             AND STATUS <> 'CLOSE'"""),
      same(G15, "수정 — 담당자를 한꺼번에 넘기기 (인수인계)", "한 사람이 맡은 끝나지 않은 이슈를 다른 사람에게 모두 넘깁니다.",
          """
          UPDATE ISSUE
             SET OWNER_ID = :newOwnerId
           WHERE OWNER_ID = :ownerId
             AND STATUS <> 'CLOSE'"""),
      ex(G15, "수정 — 마지막 로그인 시각 남기기", "로그인에 성공하면 그 사용자의 마지막 로그인 시각을 지금으로 바꿉니다.",
          """
          UPDATE USERS
             SET LAST_LOGIN_DT = SYSDATE
           WHERE USER_ID = :userId""",
          """
          UPDATE USERS
             SET LAST_LOGIN_DT = NOW()
           WHERE USER_ID = :userId"""),
      ex(G15, "삭제 — 지우지 않고 삭제 표시만 하기 (논리 삭제)", "DEL_YN 을 'Y' 로 바꾸고 목록 쿼리에서 DEL_YN = 'N' 으로 거릅니다. 지운 사람과 시각이 남고 되살릴 수 있습니다.",
          """
          UPDATE PART
             SET DEL_YN = 'Y'
               , UPD_ID = :userId
               , UPD_DT = SYSDATE
           WHERE PART_NO = :partNo""",
          """
          UPDATE PART
             SET DEL_YN = 'Y'
               , UPD_ID = :userId
               , UPD_DT = NOW()
           WHERE PART_NO = :partNo"""),
      ex(G15, "삭제 전 확인 — 다른 테이블에서 쓰고 있는지 종류별로 세기", "부품을 지우기 전에 발주 · BOM · 이슈에서 쓰인 건수를 봅니다. 하나라도 0 보다 크면 「사용 중이라 삭제할 수 없습니다」로 막습니다.",
          """
          SELECT
                 (SELECT COUNT(*) FROM PO_LINE l WHERE l.PART_NO = :partNo) AS PO_CNT
               , (SELECT COUNT(*) FROM BOM b WHERE b.PARENT_PART_NO = :partNo OR b.CHILD_PART_NO = :partNo) AS BOM_CNT
               , (SELECT COUNT(*) FROM ISSUE i WHERE i.PART_NO = :partNo) AS ISSUE_CNT
            FROM DUAL""",
          """
          SELECT
                 (SELECT COUNT(*) FROM PO_LINE l WHERE l.PART_NO = :partNo) AS PO_CNT
               , (SELECT COUNT(*) FROM BOM b WHERE b.PARENT_PART_NO = :partNo OR b.CHILD_PART_NO = :partNo) AS BOM_CNT
               , (SELECT COUNT(*) FROM ISSUE i WHERE i.PART_NO = :partNo) AS ISSUE_CNT"""),
      same(G15, "삭제 — 다른 곳에서 쓰지 않을 때만 지우기 (DELETE + NOT EXISTS)", "확인과 삭제를 한 문장으로 합니다. 발주에 쓰인 부품이면 0건이 되어 지워지지 않습니다.",
          """
          DELETE FROM PART
           WHERE PART_NO = :partNo
             AND NOT EXISTS (
                  SELECT 1
                    FROM PO_LINE l
                   WHERE l.PART_NO = :partNo
                 )"""),
      same(G15, "삭제 — 헤더와 상세를 함께 지우기 (상세 먼저)", "같은 트랜잭션에서 상세를 먼저, 헤더를 나중에 지웁니다. FK 가 걸려 있으면 순서가 바뀔 때 에러가 납니다.",
          """
          DELETE FROM PO_LINE
           WHERE PO_NO = :poNo;

          DELETE FROM PO
           WHERE PO_NO = :poNo"""),
      same(G15, "삭제 — 대상 문서를 지울 때 딸린 첨부도 지우기", "발주 · 이슈를 지울 때 그 문서의 첨부 줄을 함께 지웁니다. 실제 파일은 지우기 전에 목록을 조회해 따로 지웁니다.",
          """
          DELETE FROM ATTACH
           WHERE REF_TYPE = :refType
             AND REF_NO = :refNo"""),
      ex(G15, "그리드 저장 — 추가한 줄 (rowState 가 C 일 때 INSERT)", "서비스에서 그리드 줄을 돌며 rowState 가 'C' 인 줄마다 실행합니다.",
          """
          INSERT INTO PO_LINE (PO_NO, LINE_NO, PART_NO, QTY, UNIT_PRICE, RCV_QTY)
          VALUES (:poNo, :lineNo, :partNo, :qty, :unitPrice, 0)""",
          """
          INSERT INTO PO_LINE (PO_NO, LINE_NO, PART_NO, QTY, UNIT_PRICE, RCV_QTY)
          VALUES (:poNo, CAST(:lineNo AS INTEGER), :partNo, CAST(:qty AS NUMERIC), CAST(:unitPrice AS NUMERIC), 0)"""),
      ex(G15, "그리드 저장 — 수정한 줄 (rowState 가 U 일 때 UPDATE)", "rowState 가 'U' 인 줄마다 실행합니다. 키(PO_NO · LINE_NO)는 바꾸지 않고 나머지 칼럼만 바꿉니다.",
          """
          UPDATE PO_LINE
             SET PART_NO = :partNo
               , QTY = :qty
               , UNIT_PRICE = :unitPrice
           WHERE PO_NO = :poNo
             AND LINE_NO = :lineNo""",
          """
          UPDATE PO_LINE
             SET PART_NO = :partNo
               , QTY = CAST(:qty AS NUMERIC)
               , UNIT_PRICE = CAST(:unitPrice AS NUMERIC)
           WHERE PO_NO = :poNo
             AND LINE_NO = CAST(:lineNo AS INTEGER)"""),
      ex(G15, "그리드 저장 — 삭제한 줄 (rowState 가 D 일 때 DELETE)", "rowState 가 'D' 인 줄마다 실행합니다. 화면에서 추가했다가 바로 지운 줄은 보내지 않습니다.",
          """
          DELETE FROM PO_LINE
           WHERE PO_NO = :poNo
             AND LINE_NO = :lineNo""",
          """
          DELETE FROM PO_LINE
           WHERE PO_NO = :poNo
             AND LINE_NO = CAST(:lineNo AS INTEGER)"""),
      ex(G15, "그리드 저장 — 추가 · 수정을 한 문장으로 (있으면 수정, 없으면 넣기)", "rowState 를 나누지 않고 줄마다 같은 문장을 실행합니다. Oracle 은 MERGE, PostgreSQL 은 ON CONFLICT, MySQL 은 ON DUPLICATE KEY UPDATE 입니다.",
          """
          MERGE INTO PO_LINE t
          USING (
                  SELECT
                         :poNo AS PO_NO
                       , :lineNo AS LINE_NO
                    FROM DUAL
                ) s
             ON (t.PO_NO = s.PO_NO AND t.LINE_NO = s.LINE_NO)
           WHEN MATCHED THEN
                UPDATE SET t.PART_NO = :partNo, t.QTY = :qty, t.UNIT_PRICE = :unitPrice
           WHEN NOT MATCHED THEN
                INSERT (PO_NO, LINE_NO, PART_NO, QTY, UNIT_PRICE, RCV_QTY)
                VALUES (s.PO_NO, s.LINE_NO, :partNo, :qty, :unitPrice, 0)""",
          """
          INSERT INTO PO_LINE (PO_NO, LINE_NO, PART_NO, QTY, UNIT_PRICE, RCV_QTY)
          VALUES (:poNo, CAST(:lineNo AS INTEGER), :partNo, CAST(:qty AS NUMERIC), CAST(:unitPrice AS NUMERIC), 0)
              ON CONFLICT (PO_NO, LINE_NO) DO UPDATE
             SET PART_NO = EXCLUDED.PART_NO
               , QTY = EXCLUDED.QTY
               , UNIT_PRICE = EXCLUDED.UNIT_PRICE"""),
      ex(G15, "그리드 저장 — 전부 지우고 다시 넣기", "줄 수가 적고 줄마다 이력이 필요 없을 때 가장 단순한 방법입니다. 모품목의 BOM 을 모두 지운 뒤 그리드 줄 수만큼 INSERT 를 되풀이합니다.",
          """
          DELETE FROM BOM
           WHERE PARENT_PART_NO = :parentPartNo;

          INSERT INTO BOM (PARENT_PART_NO, CHILD_PART_NO, QTY, SEQ_NO, USE_YN)
          VALUES (:parentPartNo, :childPartNo, :qty, :seqNo, 'Y')""",
          """
          DELETE FROM BOM
           WHERE PARENT_PART_NO = :parentPartNo;

          INSERT INTO BOM (PARENT_PART_NO, CHILD_PART_NO, QTY, SEQ_NO, USE_YN)
          VALUES (:parentPartNo, :childPartNo, CAST(:qty AS NUMERIC), CAST(:seqNo AS INTEGER), 'Y')"""),
      ex(G15, "이력 남기기 — 수정하기 전에 지금 값을 이력 테이블에 복사", "UPDATE 앞에 실행합니다. 이력 순번은 그 부품의 MAX + 1 로 채번하고 누가 언제 바꿨는지 함께 넣습니다.",
          """
          INSERT INTO PART_HIST (PART_NO, HIST_SEQ, PART_NM, UNIT_PRICE, STATUS, CHG_TYPE, CHG_ID, CHG_DT)
          SELECT
                 p.PART_NO
               , (SELECT NVL(MAX(h.HIST_SEQ), 0) + 1 FROM PART_HIST h WHERE h.PART_NO = p.PART_NO)
               , p.PART_NM
               , p.UNIT_PRICE
               , p.STATUS
               , 'U'
               , :userId
               , SYSDATE
            FROM PART p
           WHERE p.PART_NO = :partNo""",
          """
          INSERT INTO PART_HIST (PART_NO, HIST_SEQ, PART_NM, UNIT_PRICE, STATUS, CHG_TYPE, CHG_ID, CHG_DT)
          SELECT
                 p.PART_NO
               , (SELECT COALESCE(MAX(h.HIST_SEQ), 0) + 1 FROM PART_HIST h WHERE h.PART_NO = p.PART_NO)
               , p.PART_NM
               , p.UNIT_PRICE
               , p.STATUS
               , 'U'
               , :userId
               , NOW()
            FROM PART p
           WHERE p.PART_NO = :partNo"""),
      ex(G15, "이력 남기기 — 값이 실제로 바뀔 때만 (NULL 까지 비교)", "새 단가가 지금 단가와 다를 때만 이력을 남깁니다. 한쪽이 NULL 이어도 다르다고 보게 Oracle 은 DECODE, PostgreSQL 은 IS DISTINCT FROM, MySQL 은 <=> 로 비교합니다.",
          """
          INSERT INTO PART_HIST (PART_NO, HIST_SEQ, PART_NM, UNIT_PRICE, STATUS, CHG_TYPE, CHG_ID, CHG_DT)
          SELECT
                 p.PART_NO
               , (SELECT NVL(MAX(h.HIST_SEQ), 0) + 1 FROM PART_HIST h WHERE h.PART_NO = p.PART_NO)
               , p.PART_NM
               , p.UNIT_PRICE
               , p.STATUS
               , 'U'
               , :userId
               , SYSDATE
            FROM PART p
           WHERE p.PART_NO = :partNo
             AND DECODE(p.UNIT_PRICE, TO_NUMBER(:unitPrice), 0, 1) = 1""",
          """
          INSERT INTO PART_HIST (PART_NO, HIST_SEQ, PART_NM, UNIT_PRICE, STATUS, CHG_TYPE, CHG_ID, CHG_DT)
          SELECT
                 p.PART_NO
               , (SELECT COALESCE(MAX(h.HIST_SEQ), 0) + 1 FROM PART_HIST h WHERE h.PART_NO = p.PART_NO)
               , p.PART_NM
               , p.UNIT_PRICE
               , p.STATUS
               , 'U'
               , :userId
               , NOW()
            FROM PART p
           WHERE p.PART_NO = :partNo
             AND p.UNIT_PRICE IS DISTINCT FROM CAST(:unitPrice AS NUMERIC)"""),
      ex(G15, "결재 요청 — 기안 중인 문서를 결재 중으로 바꾸기", "결재자와 요청 시각을 넣고 상태를 바꿉니다. 기안 중(DRAFT)일 때만 바뀌므로 두 번 눌러도 한 번만 반영됩니다.",
          """
          UPDATE APPROVAL
             SET STATUS = 'IN_PROGRESS'
               , APPROVER_ID = :approverId
               , REQ_DT = SYSDATE
           WHERE APPR_NO = :apprNo
             AND STATUS = 'DRAFT'""",
          """
          UPDATE APPROVAL
             SET STATUS = 'IN_PROGRESS'
               , APPROVER_ID = :approverId
               , REQ_DT = NOW()
           WHERE APPR_NO = :apprNo
             AND STATUS = 'DRAFT'"""),
      ex(G15, "결재 승인 — 결재 문서와 대상 발주의 상태를 함께 바꾸기", "결재자가 나이고 결재 중일 때만 승인합니다. 이어서 승인된 결재가 가리키는 발주를 발주 완료로 바꿉니다. 한 트랜잭션에서 실행합니다.",
          """
          UPDATE APPROVAL
             SET STATUS = 'APPROVED'
               , APPR_DT = SYSDATE
           WHERE APPR_NO = :apprNo
             AND APPROVER_ID = :userId
             AND STATUS = 'IN_PROGRESS';

          UPDATE PO
             SET STATUS = 'ORDERED'
           WHERE STATUS = 'REQUESTED'
             AND PO_NO = (
                  SELECT a.DOC_NO
                    FROM APPROVAL a
                   WHERE a.APPR_NO = :apprNo
                     AND a.DOC_TYPE = 'PO'
                     AND a.STATUS = 'APPROVED'
                 )""",
          """
          UPDATE APPROVAL
             SET STATUS = 'APPROVED'
               , APPR_DT = NOW()
           WHERE APPR_NO = :apprNo
             AND APPROVER_ID = :userId
             AND STATUS = 'IN_PROGRESS';

          UPDATE PO
             SET STATUS = 'ORDERED'
           WHERE STATUS = 'REQUESTED'
             AND PO_NO = (
                  SELECT a.DOC_NO
                    FROM APPROVAL a
                   WHERE a.APPR_NO = :apprNo
                     AND a.DOC_TYPE = 'PO'
                     AND a.STATUS = 'APPROVED'
                 )"""),
      ex(G15, "결재 반려 — 반려 사유와 함께 저장하기", "결재 중인 문서를 반려로 바꾸고 사유를 남깁니다.",
          """
          UPDATE APPROVAL
             SET STATUS = 'REJECTED'
               , APPR_DT = SYSDATE
               , REJECT_REASON = :rejectReason
           WHERE APPR_NO = :apprNo
             AND STATUS = 'IN_PROGRESS'""",
          """
          UPDATE APPROVAL
             SET STATUS = 'REJECTED'
               , APPR_DT = NOW()
               , REJECT_REASON = :rejectReason
           WHERE APPR_NO = :apprNo
             AND STATUS = 'IN_PROGRESS'"""),
      same(G15, "복사해서 새로 만들기 (다른 발주의 상세를 새 발주로 복사)", "기존 발주의 상세 줄을 새 발주 번호로 복사합니다. 입고 수량처럼 새로 시작할 값은 0 으로 넣습니다.",
          """
          INSERT INTO PO_LINE (PO_NO, LINE_NO, PART_NO, QTY, UNIT_PRICE, RCV_QTY)
          SELECT
                 :newPoNo
               , l.LINE_NO
               , l.PART_NO
               , l.QTY
               , l.UNIT_PRICE
               , 0
            FROM PO_LINE l
           WHERE l.PO_NO = :poNo"""),
      same(G15, "읽으면서 줄 잠그기 (SELECT … FOR UPDATE)", "읽은 값으로 계산해 다시 저장할 때 그사이 다른 사람이 바꾸지 못하게 잠급니다. NOWAIT 를 붙이면 이미 잠겨 있을 때 기다리지 않고 바로 에러가 납니다.",
          """
          SELECT
                 o.PO_NO
               , o.STATUS
               , o.TOTAL_AMT
            FROM PO o
           WHERE o.PO_NO = :poNo
             FOR UPDATE NOWAIT"""),
      ex(G16, "코드와 이름을 한 칼럼으로 보이기 ([NX4] NX4 (준중형 SUV))", "코드 뒤에 코드 이름을 붙여 보입니다. 코드 이름이 없으면 코드만 나옵니다.",
          """
          SELECT
                 p.PART_NO
               , '[' || p.CAR_TYPE || '] ' || c.CD_NM AS CAR_TYPE_LABEL
            FROM PART p, COMMON_CODE c
           WHERE c.GRP_CD(+) = 'CAR_TYPE'
             AND c.CD(+) = p.CAR_TYPE""",
          """
          SELECT
                 p.PART_NO
               , '[' || p.CAR_TYPE || '] ' || COALESCE(c.CD_NM, '') AS CAR_TYPE_LABEL
            FROM PART p
            LEFT JOIN COMMON_CODE c
              ON c.GRP_CD = 'CAR_TYPE'
             AND c.CD = p.CAR_TYPE"""),
      ex(G16, "코드 이름이 없으면 코드 값 그대로 보이기", "코드 테이블에 없는 값이 저장돼 있어도 빈 값 대신 코드를 보입니다.",
          """
          SELECT
                 i.ISSUE_NO
               , i.SEVERITY
               , NVL(c.CD_NM, i.SEVERITY) AS SEVERITY_NM
            FROM ISSUE i, COMMON_CODE c
           WHERE c.GRP_CD(+) = 'SEVERITY'
             AND c.CD(+) = i.SEVERITY""",
          """
          SELECT
                 i.ISSUE_NO
               , i.SEVERITY
               , COALESCE(c.CD_NM, i.SEVERITY) AS SEVERITY_NM
            FROM ISSUE i
            LEFT JOIN COMMON_CODE c
              ON c.GRP_CD = 'SEVERITY'
             AND c.CD = i.SEVERITY"""),
      same(G16, "사용 여부 Y/N 을 「사용 · 미사용」으로 보이기", "코드 테이블 없이 CASE 로 바로 바꿉니다.",
          """
          SELECT
                 c.GRP_CD
               , c.CD
               , c.CD_NM
               , CASE c.USE_YN WHEN 'Y' THEN '사용' ELSE '미사용' END AS USE_NM
            FROM COMMON_CODE c
           WHERE c.GRP_CD = 'PART_TYPE'
           ORDER BY
                 c.SORT_SEQ"""),
      same(G16, "금액에 천 단위 쉼표와 「원」 붙이기", "1,850,000원 포맷으로 보입니다. 숫자 그대로 내려 화면에서 포맷하는 것이 정렬에는 더 좋습니다.",
          """
          SELECT
                 o.PO_NO
               , TO_CHAR(o.TOTAL_AMT, 'FM999,999,999,990') || '원' AS TOTAL_AMT_LABEL
            FROM PO o
           ORDER BY
                 o.PO_NO"""),
      same(G16, "금액을 백만 원 단위로 보이기", "백만으로 나눠 소수 첫째 자리까지 보입니다. 현황 테이블 · 그래프에 씁니다.",
          """
          SELECT
                 o.PO_NO
               , o.TOTAL_AMT
               , ROUND(o.TOTAL_AMT / 1000000, 1) AS AMT_MILLION
            FROM PO o
           ORDER BY
                 o.PO_NO"""),
      same(G16, "날짜를 여러 포맷으로 보이기 (2026.12.19 · 2026년 12월 19일)", "포맷 안에 한글을 넣을 때는 큰따옴표로 감쌉니다. MySQL 은 DATE_FORMAT 에 그대로 씁니다.",
          """
          SELECT
                 o.PO_NO
               , TO_CHAR(o.PO_DT, 'YYYY.MM.DD') AS DT_DOT
               , TO_CHAR(o.PO_DT, 'YYYY"년" MM"월" DD"일"') AS DT_KOR
            FROM PO o"""),
      same(G16, "시각이 있는 날짜를 분까지만 보이기 (YYYY-MM-DD HH24:MI)", "목록의 등록일 · 요청일에 가장 많이 쓰는 포맷입니다.",
          """
          SELECT
                 a.APPR_NO
               , TO_CHAR(a.REQ_DT, 'YYYY-MM-DD HH24:MI') AS REQ_DT_LABEL
            FROM APPROVAL a
           WHERE a.REQ_DT IS NOT NULL"""),
      ex(G16, "값이 없으면 「-」로 보이기 (숫자 · 날짜는 문자열로 바꾼 뒤)", "NVL · COALESCE 는 타입이 같아야 하므로 숫자 · 날짜는 먼저 문자열로 바꿉니다.",
          """
          SELECT
                 p.PART_NO
               , NVL(p.VENDOR_CD, '-') AS VENDOR_CD
               , NVL(TO_CHAR(p.UNIT_PRICE), '-') AS UNIT_PRICE
               , NVL(TO_CHAR(p.UPD_DT, 'YYYY-MM-DD'), '-') AS UPD_DT
            FROM PART p""",
          """
          SELECT
                 p.PART_NO
               , COALESCE(p.VENDOR_CD, '-') AS VENDOR_CD
               , COALESCE(CAST(p.UNIT_PRICE AS VARCHAR), '-') AS UNIT_PRICE
               , COALESCE(TO_CHAR(p.UPD_DT, 'YYYY-MM-DD'), '-') AS UPD_DT
            FROM PART p"""),
      same(G16, "사업자번호에 하이픈 넣기 (1234567890 → 123-45-67890)", "하이픈을 모두 뺀 뒤 3 · 2 · 5 자리로 잘라 다시 붙입니다. 저장된 포맷이 섞여 있어도 같은 포맷으로 보입니다.",
          """
          SELECT
                 v.VENDOR_CD
               , SUBSTR(REPLACE(v.BIZ_NO, '-', ''), 1, 3) || '-'
                 || SUBSTR(REPLACE(v.BIZ_NO, '-', ''), 4, 2) || '-'
                 || SUBSTR(REPLACE(v.BIZ_NO, '-', ''), 6, 5) AS BIZ_NO_LABEL
            FROM VENDOR v"""),
      ex(G16, "전화번호 가운데 자리 가리기 (031-***-0101)", "첫 하이픈과 마지막 하이픈 사이를 * 로 바꿉니다. 하이픈이 없는 번호는 그대로 둡니다.",
          """
          SELECT
                 v.VENDOR_CD
               , CASE WHEN INSTR(v.TEL_NO, '-', 1, 2) > 0
                      THEN SUBSTR(v.TEL_NO, 1, INSTR(v.TEL_NO, '-')) || '***' || SUBSTR(v.TEL_NO, INSTR(v.TEL_NO, '-', 1, 2))
                      ELSE v.TEL_NO
                 END AS TEL_NO_MASK
            FROM VENDOR v""",
          """
          SELECT
                 v.VENDOR_CD
               , CASE WHEN SPLIT_PART(v.TEL_NO, '-', 3) <> ''
                      THEN SPLIT_PART(v.TEL_NO, '-', 1) || '-***-' || SPLIT_PART(v.TEL_NO, '-', 3)
                      ELSE v.TEL_NO
                 END AS TEL_NO_MASK
            FROM VENDOR v"""),
      ex(G16, "이름 뒤에 부서 붙여 보이기 (김도윤 (구매1팀))", "담당자 칼럼에 이름과 부서를 함께 보입니다. 부서가 없으면 이름만 나옵니다.",
          """
          SELECT
                 u.USER_ID
               , u.USER_NM || CASE WHEN d.DEPT_NM IS NOT NULL THEN ' (' || d.DEPT_NM || ')' END AS USER_LABEL
            FROM USERS u, DEPT d
           WHERE u.DEPT_CD = d.DEPT_CD(+)""",
          """
          SELECT
                 u.USER_ID
               , u.USER_NM || CASE WHEN d.DEPT_NM IS NOT NULL THEN ' (' || d.DEPT_NM || ')' ELSE '' END AS USER_LABEL
            FROM USERS u
            LEFT JOIN DEPT d
              ON d.DEPT_CD = u.DEPT_CD"""),
      ex(G16, "부서 이름을 상위 부서와 함께 보이기 (구매본부 > 구매1팀)", "상위 부서가 있으면 「상위 > 부서」, 없으면 부서 이름만 보입니다.",
          """
          SELECT
                 d.DEPT_CD
               , CASE WHEN u.DEPT_NM IS NOT NULL THEN u.DEPT_NM || ' > ' END || d.DEPT_NM AS DEPT_PATH
            FROM DEPT d, DEPT u
           WHERE d.UP_DEPT_CD = u.DEPT_CD(+)
           ORDER BY
                 d.DEPT_CD""",
          """
          SELECT
                 d.DEPT_CD
               , CASE WHEN u.DEPT_NM IS NOT NULL THEN u.DEPT_NM || ' > ' ELSE '' END || d.DEPT_NM AS DEPT_PATH
            FROM DEPT d
            LEFT JOIN DEPT u
              ON u.DEPT_CD = d.UP_DEPT_CD
           ORDER BY
                 d.DEPT_CD"""),
      same(G16, "진행률(%) 보이기 (입고 수량 ÷ 발주 수량)", "발주마다 상세를 합쳐 입고율을 구합니다. 발주 수량이 0 이면 NULL 입니다.",
          """
          SELECT
                 l.PO_NO
               , SUM(l.QTY) AS QTY
               , SUM(l.RCV_QTY) AS RCV_QTY
               , ROUND(100.0 * SUM(l.RCV_QTY) / NULLIF(SUM(l.QTY), 0), 1) AS RCV_PCT
            FROM PO_LINE l
           GROUP BY
                 l.PO_NO
           ORDER BY
                 l.PO_NO"""),
      ex(G16, "기한을 D-day 로 보이기 (D-3 · D-DAY · D+2)", "기한까지 남은 날은 D-n, 오늘은 D-DAY, 지났으면 D+n 으로 보입니다.",
          """
          SELECT
                 i.ISSUE_NO
               , i.DUE_DT
               , CASE
                   WHEN i.DUE_DT > TRUNC(SYSDATE) THEN 'D-' || (i.DUE_DT - TRUNC(SYSDATE))
                   WHEN i.DUE_DT = TRUNC(SYSDATE) THEN 'D-DAY'
                   ELSE 'D+' || (TRUNC(SYSDATE) - i.DUE_DT)
                 END AS D_DAY
            FROM ISSUE i
           WHERE i.STATUS <> 'CLOSE'
             AND i.DUE_DT IS NOT NULL""",
          """
          SELECT
                 i.ISSUE_NO
               , i.DUE_DT
               , CASE
                   WHEN i.DUE_DT > CURRENT_DATE THEN 'D-' || (i.DUE_DT - CURRENT_DATE)
                   WHEN i.DUE_DT = CURRENT_DATE THEN 'D-DAY'
                   ELSE 'D+' || (CURRENT_DATE - i.DUE_DT)
                 END AS D_DAY
            FROM ISSUE i
           WHERE i.STATUS <> 'CLOSE'
             AND i.DUE_DT IS NOT NULL"""),
      ex(G16, "등록한 지 얼마나 됐는지 보이기 (오늘 · 3일 전)", "등록일이 오늘이면 「오늘」, 아니면 「n일 전」으로 보입니다.",
          """
          SELECT
                 i.ISSUE_NO
               , CASE
                   WHEN TRUNC(i.REG_DT) = TRUNC(SYSDATE) THEN '오늘'
                   ELSE (TRUNC(SYSDATE) - TRUNC(i.REG_DT)) || '일 전'
                 END AS REG_AGO
            FROM ISSUE i""",
          """
          SELECT
                 i.ISSUE_NO
               , CASE
                   WHEN CAST(i.REG_DT AS DATE) = CURRENT_DATE THEN '오늘'
                   ELSE (CURRENT_DATE - CAST(i.REG_DT AS DATE)) || '일 전'
                 END AS REG_AGO
            FROM ISSUE i"""),
      same(G16, "파일 크기를 KB · MB 로 보이기", "1MB 이상은 MB, 그보다 작으면 KB 로 소수 첫째 자리까지 보입니다.",
          """
          SELECT
                 a.FILE_NM
               , a.FILE_SIZE
               , CASE
                   WHEN a.FILE_SIZE >= 1048576 THEN ROUND(a.FILE_SIZE / 1048576.0, 1) || ' MB'
                   ELSE ROUND(a.FILE_SIZE / 1024.0, 1) || ' KB'
                 END AS FILE_SIZE_LABEL
            FROM ATTACH a"""),
      ex(G16, "지연 · 임박 · 정상을 한 칼럼으로 내려 주기 (신호등 표시용)", "끝난 것은 DONE, 기한이 지났으면 RED, 3일 안이면 YELLOW, 나머지는 GREEN. 화면이 이 값으로 색을 칠합니다.",
          """
          SELECT
                 i.ISSUE_NO
               , i.STATUS
               , i.DUE_DT
               , CASE
                   WHEN i.STATUS = 'CLOSE' THEN 'DONE'
                   WHEN i.DUE_DT < TRUNC(SYSDATE) THEN 'RED'
                   WHEN i.DUE_DT <= TRUNC(SYSDATE) + 3 THEN 'YELLOW'
                   ELSE 'GREEN'
                 END AS SIGNAL
            FROM ISSUE i""",
          """
          SELECT
                 i.ISSUE_NO
               , i.STATUS
               , i.DUE_DT
               , CASE
                   WHEN i.STATUS = 'CLOSE' THEN 'DONE'
                   WHEN i.DUE_DT < CURRENT_DATE THEN 'RED'
                   WHEN i.DUE_DT <= CURRENT_DATE + 3 THEN 'YELLOW'
                   ELSE 'GREEN'
                 END AS SIGNAL
            FROM ISSUE i"""),
      ex(G16, "딸린 줄의 이름을 한 칼럼에 모아 보이기 (품명 목록)", "발주마다 상세의 품명을 줄 번호 순으로 쉼표로 이어 보입니다.",
          """
          SELECT
                 l.PO_NO
               , LISTAGG(p.PART_NM, ', ') WITHIN GROUP (ORDER BY l.LINE_NO) AS PART_NAMES
            FROM PO_LINE l, PART p
           WHERE p.PART_NO = l.PART_NO
           GROUP BY
                 l.PO_NO
           ORDER BY
                 l.PO_NO""",
          """
          SELECT
                 l.PO_NO
               , STRING_AGG(p.PART_NM, ', ' ORDER BY l.LINE_NO) AS PART_NAMES
            FROM PO_LINE l
            JOIN PART p
              ON p.PART_NO = l.PART_NO
           GROUP BY
                 l.PO_NO
           ORDER BY
                 l.PO_NO"""),
      ex(G16, "품번을 기능 코드와 일련 코드로 나눠 보이기", "하이픈 앞 5자리와 뒤 5자리를 따로 칼럼으로 냅니다. 하이픈 위치가 달라도 되게 위치를 찾아 자릅니다.",
          """
          SELECT
                 p.PART_NO
               , SUBSTR(p.PART_NO, 1, INSTR(p.PART_NO, '-') - 1) AS FUNC_CD
               , SUBSTR(p.PART_NO, INSTR(p.PART_NO, '-') + 1) AS SERIAL_CD
            FROM PART p""",
          """
          SELECT
                 p.PART_NO
               , SPLIT_PART(p.PART_NO, '-', 1) AS FUNC_CD
               , SPLIT_PART(p.PART_NO, '-', 2) AS SERIAL_CD
            FROM PART p"""),
      ex(G16, "이메일 아이디 앞 두 자리만 남기고 가리기 (kd***@example.com)", "@ 앞은 두 자리만 보이고 나머지는 *** 로 바꿉니다. 이메일이 없으면 NULL 입니다.",
          """
          SELECT
                 u.USER_ID
               , SUBSTR(u.EMAIL, 1, 2) || '***' || SUBSTR(u.EMAIL, INSTR(u.EMAIL, '@')) AS EMAIL_MASK
            FROM USERS u
           WHERE u.EMAIL IS NOT NULL""",
          """
          SELECT
                 u.USER_ID
               , SUBSTR(u.EMAIL, 1, 2) || '***' || SUBSTR(u.EMAIL, STRPOS(u.EMAIL, '@')) AS EMAIL_MASK
            FROM USERS u
           WHERE u.EMAIL IS NOT NULL"""),
      ex(G17, "상태별 건수 (코드 이름과 함께)", "발주 상태마다 건수를 세고 코드 이름 · 정렬 순서를 붙입니다.",
          """
          SELECT
                 o.STATUS
               , c.CD_NM AS STATUS_NM
               , COUNT(*) AS CNT
            FROM PO o, COMMON_CODE c
           WHERE c.GRP_CD(+) = 'PO_STATUS'
             AND c.CD(+) = o.STATUS
             AND o.DEL_YN = 'N'
           GROUP BY
                 o.STATUS
               , c.CD_NM
               , c.SORT_SEQ
           ORDER BY
                 c.SORT_SEQ""",
          """
          SELECT
                 o.STATUS
               , c.CD_NM AS STATUS_NM
               , COUNT(*) AS CNT
            FROM PO o
            LEFT JOIN COMMON_CODE c
              ON c.GRP_CD = 'PO_STATUS'
             AND c.CD = o.STATUS
           WHERE o.DEL_YN = 'N'
           GROUP BY
                 o.STATUS
               , c.CD_NM
               , c.SORT_SEQ
           ORDER BY
                 c.SORT_SEQ"""),
      ex(G17, "상태별 건수 — 건수가 0 인 상태도 보이기", "코드 테이블을 기준으로 아우터 조인해 데이터가 없는 상태도 0 으로 나옵니다. 현황 테이블의 줄 수가 항상 같습니다.",
          """
          SELECT
                 c.CD AS STATUS
               , c.CD_NM AS STATUS_NM
               , COUNT(a.APPR_NO) AS CNT
            FROM COMMON_CODE c, APPROVAL a
           WHERE c.CD = a.STATUS(+)
             AND a.DOC_TYPE(+) = 'ISSUE'
             AND c.GRP_CD = 'APPR_STATUS'
           GROUP BY
                 c.CD
               , c.CD_NM
               , c.SORT_SEQ
           ORDER BY
                 c.SORT_SEQ""",
          """
          SELECT
                 c.CD AS STATUS
               , c.CD_NM AS STATUS_NM
               , COUNT(a.APPR_NO) AS CNT
            FROM COMMON_CODE c
            LEFT JOIN APPROVAL a
              ON a.STATUS = c.CD
             AND a.DOC_TYPE = 'ISSUE'
           WHERE c.GRP_CD = 'APPR_STATUS'
           GROUP BY
                 c.CD
               , c.CD_NM
               , c.SORT_SEQ
           ORDER BY
                 c.SORT_SEQ"""),
      ex(G17, "화면 위 요약 카드 (전체 · 진행 중 · 지연 · 오늘 등록)", "카드 네 개에 넣을 숫자를 한 번에 구합니다. 조건마다 SUM(CASE …) 를 하나씩 둡니다.",
          """
          SELECT
                 COUNT(*) AS ALL_CNT
               , SUM(CASE WHEN i.STATUS <> 'CLOSE' THEN 1 ELSE 0 END) AS OPEN_CNT
               , SUM(CASE WHEN i.STATUS <> 'CLOSE' AND i.DUE_DT < TRUNC(SYSDATE) THEN 1 ELSE 0 END) AS DELAY_CNT
               , SUM(CASE WHEN i.REG_DT >= TRUNC(SYSDATE) THEN 1 ELSE 0 END) AS TODAY_CNT
            FROM ISSUE i""",
          """
          SELECT
                 COUNT(*) AS ALL_CNT
               , SUM(CASE WHEN i.STATUS <> 'CLOSE' THEN 1 ELSE 0 END) AS OPEN_CNT
               , SUM(CASE WHEN i.STATUS <> 'CLOSE' AND i.DUE_DT < CURRENT_DATE THEN 1 ELSE 0 END) AS DELAY_CNT
               , SUM(CASE WHEN i.REG_DT >= CURRENT_DATE THEN 1 ELSE 0 END) AS TODAY_CNT
            FROM ISSUE i"""),
      ex(G17, "협력사별 발주 건수 · 금액 (이름과 함께, 금액 큰 순)", "취소 · 삭제한 발주를 빼고 협력사별로 합칩니다.",
          """
          SELECT
                 v.VENDOR_CD
               , v.VENDOR_NM
               , COUNT(*) AS PO_CNT
               , SUM(o.TOTAL_AMT) AS SUM_AMT
            FROM PO o, VENDOR v
           WHERE o.VENDOR_CD = v.VENDOR_CD
             AND o.STATUS <> 'CANCELED'
             AND o.DEL_YN = 'N'
           GROUP BY
                 v.VENDOR_CD
               , v.VENDOR_NM
           ORDER BY
                 SUM_AMT DESC""",
          """
          SELECT
                 v.VENDOR_CD
               , v.VENDOR_NM
               , COUNT(*) AS PO_CNT
               , SUM(o.TOTAL_AMT) AS SUM_AMT
            FROM PO o
            JOIN VENDOR v
              ON v.VENDOR_CD = o.VENDOR_CD
           WHERE o.STATUS <> 'CANCELED'
             AND o.DEL_YN = 'N'
           GROUP BY
                 v.VENDOR_CD
               , v.VENDOR_NM
           ORDER BY
                 SUM_AMT DESC"""),
      ex(G17, "발주 금액 상위 3개 협력사", "협력사별 합계를 구한 뒤 금액이 큰 순으로 3곳만 봅니다.",
          """
          SELECT *
            FROM (
                  SELECT
                         o.VENDOR_CD
                       , SUM(o.TOTAL_AMT) AS SUM_AMT
                    FROM PO o
                   WHERE o.STATUS <> 'CANCELED'
                   GROUP BY
                         o.VENDOR_CD
                   ORDER BY
                         SUM_AMT DESC
                 )
           WHERE ROWNUM <= 3""",
          """
          SELECT
                 o.VENDOR_CD
               , SUM(o.TOTAL_AMT) AS SUM_AMT
            FROM PO o
           WHERE o.STATUS <> 'CANCELED'
           GROUP BY
                 o.VENDOR_CD
           ORDER BY
                 SUM_AMT DESC
           LIMIT 3"""),
      ex(G17, "담당자별 진행 중 건수 (이름과 함께, 담당자 없는 것도)", "끝나지 않은 이슈를 담당자별로 셉니다. 담당자가 없는 이슈는 「미지정」으로 그룹핑합니다.",
          """
          SELECT
                 NVL(u.USER_NM, '미지정') AS OWNER_NM
               , COUNT(*) AS OPEN_CNT
            FROM ISSUE i, USERS u
           WHERE i.OWNER_ID = u.USER_ID(+)
             AND i.STATUS <> 'CLOSE'
           GROUP BY
                 NVL(u.USER_NM, '미지정')
           ORDER BY
                 OPEN_CNT DESC
               , OWNER_NM""",
          """
          SELECT
                 COALESCE(u.USER_NM, '미지정') AS OWNER_NM
               , COUNT(*) AS OPEN_CNT
            FROM ISSUE i
            LEFT JOIN USERS u
              ON u.USER_ID = i.OWNER_ID
           WHERE i.STATUS <> 'CLOSE'
           GROUP BY
                 COALESCE(u.USER_NM, '미지정')
           ORDER BY
                 OPEN_CNT DESC
               , OWNER_NM"""),
      same(G17, "차종 × 부품 유형 건수 테이블 (가로로 펼치기)", "차종을 줄로, 부품 유형을 칼럼으로 놓고 건수를 셉니다. 칼럼은 유형 코드마다 SUM(CASE …) 를 하나씩 둡니다.",
          """
          SELECT
                 p.CAR_TYPE
               , SUM(CASE WHEN p.PART_TYPE = 'ASSY' THEN 1 ELSE 0 END) AS ASSY_CNT
               , SUM(CASE WHEN p.PART_TYPE = 'PRESS' THEN 1 ELSE 0 END) AS PRESS_CNT
               , SUM(CASE WHEN p.PART_TYPE = 'INJ' THEN 1 ELSE 0 END) AS INJ_CNT
               , SUM(CASE WHEN p.PART_TYPE = 'CAST' THEN 1 ELSE 0 END) AS CAST_CNT
               , SUM(CASE WHEN p.PART_TYPE = 'ELEC' THEN 1 ELSE 0 END) AS ELEC_CNT
               , COUNT(*) AS TOTAL_CNT
            FROM PART p
           GROUP BY
                 p.CAR_TYPE
           ORDER BY
                 p.CAR_TYPE"""),
      ex(G17, "심각도별 끝나지 않은 이슈 수와 지연 수", "심각도마다 진행 중 건수와 그중 기한이 지난 건수를 나란히 봅니다.",
          """
          SELECT
                 i.SEVERITY
               , COUNT(*) AS OPEN_CNT
               , SUM(CASE WHEN i.DUE_DT < TRUNC(SYSDATE) THEN 1 ELSE 0 END) AS DELAY_CNT
            FROM ISSUE i
           WHERE i.STATUS <> 'CLOSE'
           GROUP BY
                 i.SEVERITY
           ORDER BY
                 i.SEVERITY""",
          """
          SELECT
                 i.SEVERITY
               , COUNT(*) AS OPEN_CNT
               , SUM(CASE WHEN i.DUE_DT < CURRENT_DATE THEN 1 ELSE 0 END) AS DELAY_CNT
            FROM ISSUE i
           WHERE i.STATUS <> 'CLOSE'
           GROUP BY
                 i.SEVERITY
           ORDER BY
                 i.SEVERITY"""),
      ex(G17, "이번 달과 지난달 건수 · 금액 비교", "지난달 1일부터 읽어 이번 달과 지난달을 칼럼으로 나눕니다.",
          """
          SELECT
                 SUM(CASE WHEN o.PO_DT >= TRUNC(SYSDATE, 'MM') THEN 1 ELSE 0 END) AS THIS_CNT
               , SUM(CASE WHEN o.PO_DT < TRUNC(SYSDATE, 'MM') THEN 1 ELSE 0 END) AS LAST_CNT
               , NVL(SUM(CASE WHEN o.PO_DT >= TRUNC(SYSDATE, 'MM') THEN o.TOTAL_AMT END), 0) AS THIS_AMT
               , NVL(SUM(CASE WHEN o.PO_DT < TRUNC(SYSDATE, 'MM') THEN o.TOTAL_AMT END), 0) AS LAST_AMT
            FROM PO o
           WHERE o.PO_DT >= ADD_MONTHS(TRUNC(SYSDATE, 'MM'), -1)
             AND o.PO_DT < ADD_MONTHS(TRUNC(SYSDATE, 'MM'), 1)""",
          """
          SELECT
                 SUM(CASE WHEN o.PO_DT >= DATE_TRUNC('MONTH', CURRENT_DATE) THEN 1 ELSE 0 END) AS THIS_CNT
               , SUM(CASE WHEN o.PO_DT < DATE_TRUNC('MONTH', CURRENT_DATE) THEN 1 ELSE 0 END) AS LAST_CNT
               , COALESCE(SUM(CASE WHEN o.PO_DT >= DATE_TRUNC('MONTH', CURRENT_DATE) THEN o.TOTAL_AMT END), 0) AS THIS_AMT
               , COALESCE(SUM(CASE WHEN o.PO_DT < DATE_TRUNC('MONTH', CURRENT_DATE) THEN o.TOTAL_AMT END), 0) AS LAST_AMT
            FROM PO o
           WHERE o.PO_DT >= DATE_TRUNC('MONTH', CURRENT_DATE) - INTERVAL '1 MONTH'
             AND o.PO_DT < DATE_TRUNC('MONTH', CURRENT_DATE) + INTERVAL '1 MONTH'"""),
      same(G17, "월별 금액과 누적 금액 (SUM OVER ORDER BY)", "월별 합계 옆에 그 달까지의 누적 합계를 붙입니다.",
          """
          SELECT
                 TO_CHAR(o.PO_DT, 'YYYY-MM') AS PO_MONTH
               , SUM(o.TOTAL_AMT) AS MONTH_AMT
               , SUM(SUM(o.TOTAL_AMT)) OVER (ORDER BY TO_CHAR(o.PO_DT, 'YYYY-MM')) AS CUM_AMT
            FROM PO o
           GROUP BY
                 TO_CHAR(o.PO_DT, 'YYYY-MM')
           ORDER BY
                 PO_MONTH"""),
      same(G17, "협력사 · 상태별 금액에 소계 · 총계 줄 붙이기 (ROLLUP)", "협력사마다 상태별 합계 아래에 소계가, 맨 끝에 총계가 붙습니다. MySQL 은 WITH ROLLUP 입니다.",
          """
          SELECT
                 CASE WHEN GROUPING(o.VENDOR_CD) = 1 THEN '총계' ELSE o.VENDOR_CD END AS VENDOR_CD
               , CASE WHEN GROUPING(o.VENDOR_CD) = 1 THEN NULL WHEN GROUPING(o.STATUS) = 1 THEN '소계' ELSE o.STATUS END AS STATUS
               , SUM(o.TOTAL_AMT) AS SUM_AMT
            FROM PO o
           GROUP BY
                 ROLLUP(o.VENDOR_CD, o.STATUS)
           ORDER BY
                 GROUPING(o.VENDOR_CD)
               , o.VENDOR_CD
               , GROUPING(o.STATUS)
               , o.STATUS"""),
      same(G17, "그룹 안에서 순위 매기기 (RANK)", "차종마다 단가가 높은 순으로 순위를 붙입니다. 값이 같으면 같은 순위입니다.",
          """
          SELECT
                 p.CAR_TYPE
               , p.PART_NO
               , p.UNIT_PRICE
               , RANK() OVER (PARTITION BY p.CAR_TYPE ORDER BY p.UNIT_PRICE DESC) AS PRICE_RANK
            FROM PART p
           WHERE p.UNIT_PRICE IS NOT NULL
           ORDER BY
                 p.CAR_TYPE
               , PRICE_RANK
               , p.PART_NO"""),
      same(G17, "그룹마다 첫 번째 한 줄만 (ROW_NUMBER = 1)", "협력사마다 가장 최근 발주 한 건만 봅니다. 순번을 매긴 뒤 1번만 남깁니다.",
          """
          SELECT
                 t.VENDOR_CD
               , t.PO_NO
               , t.PO_DT
            FROM (
                  SELECT
                         o.VENDOR_CD
                       , o.PO_NO
                       , o.PO_DT
                       , ROW_NUMBER() OVER (PARTITION BY o.VENDOR_CD ORDER BY o.PO_DT DESC, o.PO_NO DESC) AS RN
                    FROM PO o
                 ) t
           WHERE t.RN = 1
           ORDER BY
                 t.VENDOR_CD"""),
      ex(G17, "발주별 입고율과 미입고 수량", "발주마다 발주 수량 · 입고 수량 · 남은 수량 · 입고율을 봅니다. 진행 중인 발주만 봅니다.",
          """
          SELECT
                 o.PO_NO
               , SUM(l.QTY) AS QTY
               , SUM(l.RCV_QTY) AS RCV_QTY
               , SUM(l.QTY - l.RCV_QTY) AS REMAIN_QTY
               , ROUND(100 * SUM(l.RCV_QTY) / NULLIF(SUM(l.QTY), 0), 1) AS RCV_PCT
            FROM PO o, PO_LINE l
           WHERE l.PO_NO = o.PO_NO
             AND o.STATUS = 'ORDERED'
           GROUP BY
                 o.PO_NO
           ORDER BY
                 o.PO_NO""",
          """
          SELECT
                 o.PO_NO
               , SUM(l.QTY) AS QTY
               , SUM(l.RCV_QTY) AS RCV_QTY
               , SUM(l.QTY - l.RCV_QTY) AS REMAIN_QTY
               , ROUND(100 * SUM(l.RCV_QTY) / NULLIF(SUM(l.QTY), 0), 1) AS RCV_PCT
            FROM PO o
            JOIN PO_LINE l
              ON l.PO_NO = o.PO_NO
           WHERE o.STATUS = 'ORDERED'
           GROUP BY
                 o.PO_NO
           ORDER BY
                 o.PO_NO"""),
      ex(G17, "내 할 일 건수 (결재할 문서 · 내 이슈 · 작성 중인 발주)", "메인 화면의 「내 할 일」 숫자 세 개를 한 번에 구합니다.",
          """
          SELECT
                 (SELECT COUNT(*) FROM APPROVAL a WHERE a.APPROVER_ID = :userId AND a.STATUS = 'IN_PROGRESS') AS APPR_CNT
               , (SELECT COUNT(*) FROM ISSUE i WHERE i.OWNER_ID = :userId AND i.STATUS <> 'CLOSE') AS ISSUE_CNT
               , (SELECT COUNT(*) FROM PO o WHERE o.REG_ID = :userId AND o.STATUS = 'DRAFT' AND o.DEL_YN = 'N') AS DRAFT_PO_CNT
            FROM DUAL""",
          """
          SELECT
                 (SELECT COUNT(*) FROM APPROVAL a WHERE a.APPROVER_ID = :userId AND a.STATUS = 'IN_PROGRESS') AS APPR_CNT
               , (SELECT COUNT(*) FROM ISSUE i WHERE i.OWNER_ID = :userId AND i.STATUS <> 'CLOSE') AS ISSUE_CNT
               , (SELECT COUNT(*) FROM PO o WHERE o.REG_ID = :userId AND o.STATUS = 'DRAFT' AND o.DEL_YN = 'N') AS DRAFT_PO_CNT"""),
      ex(G17, "평균 처리 일수 (이슈 등록부터 종결까지)", "종결된 이슈가 끝나기까지 걸린 날 수의 평균 · 최대를 심각도별로 봅니다.",
          """
          SELECT
                 i.SEVERITY
               , COUNT(*) AS CLOSE_CNT
               , ROUND(AVG(TRUNC(i.CLOSE_DT) - TRUNC(i.REG_DT)), 1) AS AVG_DAYS
               , MAX(TRUNC(i.CLOSE_DT) - TRUNC(i.REG_DT)) AS MAX_DAYS
            FROM ISSUE i
           WHERE i.STATUS = 'CLOSE'
           GROUP BY
                 i.SEVERITY
           ORDER BY
                 i.SEVERITY""",
          """
          SELECT
                 i.SEVERITY
               , COUNT(*) AS CLOSE_CNT
               , ROUND(AVG(CAST(i.CLOSE_DT AS DATE) - CAST(i.REG_DT AS DATE)), 1) AS AVG_DAYS
               , MAX(CAST(i.CLOSE_DT AS DATE) - CAST(i.REG_DT AS DATE)) AS MAX_DAYS
            FROM ISSUE i
           WHERE i.STATUS = 'CLOSE'
           GROUP BY
                 i.SEVERITY
           ORDER BY
                 i.SEVERITY"""),
      ex(G17, "결재에 걸린 평균 시간 (요청부터 승인 · 반려까지)", "처리된 결재의 요청 ~ 처리 시간을 시간 단위로 평균 냅니다.",
          """
          SELECT
                 a.STATUS
               , COUNT(*) AS CNT
               , ROUND(AVG((a.APPR_DT - a.REQ_DT) * 24), 1) AS AVG_HOURS
            FROM APPROVAL a
           WHERE a.APPR_DT IS NOT NULL
           GROUP BY
                 a.STATUS
           ORDER BY
                 a.STATUS""",
          """
          SELECT
                 a.STATUS
               , COUNT(*) AS CNT
               , ROUND(AVG(EXTRACT(EPOCH FROM (a.APPR_DT - a.REQ_DT)) / 3600), 1) AS AVG_HOURS
            FROM APPROVAL a
           WHERE a.APPR_DT IS NOT NULL
           GROUP BY
                 a.STATUS
           ORDER BY
                 a.STATUS"""),
      ex(G17, "부서별 인원 수 (사람이 없는 부서도 0 으로)", "사용 중인 부서를 기준으로 사용 중인 사용자를 셉니다.",
          """
          SELECT
                 d.DEPT_CD
               , d.DEPT_NM
               , COUNT(u.USER_ID) AS USER_CNT
            FROM DEPT d, USERS u
           WHERE d.DEPT_CD = u.DEPT_CD(+)
             AND u.USE_YN(+) = 'Y'
             AND d.USE_YN = 'Y'
           GROUP BY
                 d.DEPT_CD
               , d.DEPT_NM
           ORDER BY
                 d.DEPT_CD""",
          """
          SELECT
                 d.DEPT_CD
               , d.DEPT_NM
               , COUNT(u.USER_ID) AS USER_CNT
            FROM DEPT d
            LEFT JOIN USERS u
              ON u.DEPT_CD = d.DEPT_CD
             AND u.USE_YN = 'Y'
           WHERE d.USE_YN = 'Y'
           GROUP BY
                 d.DEPT_CD
               , d.DEPT_NM
           ORDER BY
                 d.DEPT_CD"""),
      ex(G17, "부품별 발주 누계 (수량 · 금액 · 마지막 발주일)", "부품마다 지금까지 발주한 수량 · 금액과 마지막 발주일을 봅니다. 취소한 발주는 뺍니다.",
          """
          SELECT
                 l.PART_NO
               , SUM(l.QTY) AS SUM_QTY
               , SUM(l.QTY * l.UNIT_PRICE) AS SUM_AMT
               , MAX(o.PO_DT) AS LAST_PO_DT
            FROM PO_LINE l, PO o
           WHERE o.PO_NO = l.PO_NO
             AND o.STATUS <> 'CANCELED'
           GROUP BY
                 l.PART_NO
           ORDER BY
                 l.PART_NO""",
          """
          SELECT
                 l.PART_NO
               , SUM(l.QTY) AS SUM_QTY
               , SUM(l.QTY * l.UNIT_PRICE) AS SUM_AMT
               , MAX(o.PO_DT) AS LAST_PO_DT
            FROM PO_LINE l
            JOIN PO o
              ON o.PO_NO = l.PO_NO
           WHERE o.STATUS <> 'CANCELED'
           GROUP BY
                 l.PART_NO
           ORDER BY
                 l.PART_NO"""),
      same(G17, "테이블마다 건수를 한 번에 보기", "여러 테이블의 줄 수를 한 결과로 봅니다. 데이터 이관 · 디플로이 뒤 확인에 씁니다.",
          """
          SELECT 'PART' AS TABLE_NM, COUNT(*) AS CNT FROM PART
           UNION ALL
          SELECT 'VENDOR', COUNT(*) FROM VENDOR
           UNION ALL
          SELECT 'PO', COUNT(*) FROM PO
           UNION ALL
          SELECT 'PO_LINE', COUNT(*) FROM PO_LINE"""),
      same(G18, "중복 — 같은 값이 두 번 이상 있는 것 찾기", "사업자번호가 겹치는 협력사가 있는지 봅니다. 값마다 세어 2 이상인 것만 남깁니다.",
          """
          SELECT
                 v.BIZ_NO
               , COUNT(*) AS CNT
            FROM VENDOR v
           GROUP BY
                 v.BIZ_NO
          HAVING COUNT(*) > 1"""),
      same(G18, "중복 — 겹치는 줄 전체를 나란히 보기", "겹치는 값만이 아니라 그 값을 가진 줄들을 모두 보고 어느 것을 남길지 정합니다.",
          """
          SELECT
                 v.VENDOR_CD
               , v.VENDOR_NM
               , v.BIZ_NO
               , v.REG_DT
            FROM VENDOR v
           WHERE v.BIZ_NO IN (
                  SELECT d.BIZ_NO
                    FROM VENDOR d
                   GROUP BY
                         d.BIZ_NO
                  HAVING COUNT(*) > 1
                 )
           ORDER BY
                 v.BIZ_NO
               , v.VENDOR_CD"""),
      same(G18, "중복 — 칼럼 두 개가 함께 겹치는 것 (품명 + 차종)", "품명과 차종이 모두 같은 부품이 여러 개인지 봅니다.",
          """
          SELECT
                 p.PART_NM
               , p.CAR_TYPE
               , COUNT(*) AS CNT
               , MIN(p.PART_NO) AS FIRST_PART_NO
               , MAX(p.PART_NO) AS LAST_PART_NO
            FROM PART p
           GROUP BY
                 p.PART_NM
               , p.CAR_TYPE
          HAVING COUNT(*) > 1"""),
      same(G18, "중복 — 대소문자만 다른 값 (이메일)", "소문자로 바꿔 세면 2 이상인 이메일. 로그인 ID · 이메일의 유일성을 볼 때 씁니다.",
          """
          SELECT
                 LOWER(u.EMAIL) AS EMAIL_LOWER
               , COUNT(*) AS CNT
            FROM USERS u
           WHERE u.EMAIL IS NOT NULL
           GROUP BY
                 LOWER(u.EMAIL)
          HAVING COUNT(*) > 1"""),
      same(G18, "고아 — 헤더가 없는 상세", "발주 테이블에 없는 발주 번호를 가진 상세 줄.",
          """
          SELECT
                 l.PO_NO
               , l.LINE_NO
               , l.PART_NO
            FROM PO_LINE l
           WHERE NOT EXISTS (
                  SELECT 1
                    FROM PO o
                   WHERE o.PO_NO = l.PO_NO
                 )"""),
      same(G18, "고아 — 상세가 하나도 없는 헤더", "상세 줄이 없는 발주. 저장 도중에 끊겼거나 상세만 지운 데이터입니다.",
          """
          SELECT
                 o.PO_NO
               , o.STATUS
               , o.DEL_YN
            FROM PO o
           WHERE NOT EXISTS (
                  SELECT 1
                    FROM PO_LINE l
                   WHERE l.PO_NO = o.PO_NO
                 )"""),
      same(G18, "고아 — 마스터에 없는 코드를 쓰는 줄 (없는 품번)", "부품 테이블에 없는 품번이 발주 상세 · BOM · 이슈 어디에 쓰였는지 한 번에 봅니다.",
          """
          SELECT 'PO_LINE' AS TABLE_NM, l.PART_NO, l.PO_NO AS REF_NO
            FROM PO_LINE l
           WHERE NOT EXISTS (SELECT 1 FROM PART p WHERE p.PART_NO = l.PART_NO)
           UNION ALL
          SELECT 'BOM', b.CHILD_PART_NO, b.PARENT_PART_NO
            FROM BOM b
           WHERE NOT EXISTS (SELECT 1 FROM PART p WHERE p.PART_NO = b.CHILD_PART_NO)
           UNION ALL
          SELECT 'ISSUE', i.PART_NO, i.ISSUE_NO
            FROM ISSUE i
           WHERE NOT EXISTS (SELECT 1 FROM PART p WHERE p.PART_NO = i.PART_NO)"""),
      ex(G18, "고아 — 없는 협력사 코드를 가진 부품", "협력사 코드가 들어 있는데 협력사 테이블에 없는 부품. 코드가 NULL 인 부품은 빼고 봅니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.VENDOR_CD
            FROM PART p, VENDOR v
           WHERE p.VENDOR_CD = v.VENDOR_CD(+)
             AND p.VENDOR_CD IS NOT NULL
             AND v.VENDOR_CD IS NULL""",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.VENDOR_CD
            FROM PART p
            LEFT JOIN VENDOR v
              ON v.VENDOR_CD = p.VENDOR_CD
           WHERE p.VENDOR_CD IS NOT NULL
             AND v.VENDOR_CD IS NULL"""),
      same(G18, "고아 — 공통코드에 없는 코드 값", "부품의 상태 값 중 공통코드(PART_STATUS)에 없는 값과 그 건수.",
          """
          SELECT
                 p.STATUS
               , COUNT(*) AS CNT
            FROM PART p
           WHERE NOT EXISTS (
                  SELECT 1
                    FROM COMMON_CODE c
                   WHERE c.GRP_CD = 'PART_STATUS'
                     AND c.CD = p.STATUS
                 )
           GROUP BY
                 p.STATUS"""),
      same(G18, "고아 — 대상 문서가 없는 첨부", "발주가 지워졌는데 남아 있는 첨부 줄. 대상 종류마다 NOT EXISTS 를 하나씩 둡니다.",
          """
          SELECT
                 a.ATTACH_ID
               , a.REF_TYPE
               , a.REF_NO
               , a.FILE_NM
            FROM ATTACH a
           WHERE (a.REF_TYPE = 'PO' AND NOT EXISTS (SELECT 1 FROM PO o WHERE o.PO_NO = a.REF_NO))
              OR (a.REF_TYPE = 'ISSUE' AND NOT EXISTS (SELECT 1 FROM ISSUE i WHERE i.ISSUE_NO = a.REF_NO))
              OR (a.REF_TYPE = 'PART' AND NOT EXISTS (SELECT 1 FROM PART p WHERE p.PART_NO = a.REF_NO))"""),
      same(G18, "빠진 값 — 꼭 있어야 하는 칼럼이 비어 있는 줄", "양산 부품인데 협력사 · 단가가 없는 것. 필수 조건을 OR 로 나열합니다.",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.VENDOR_CD
               , p.UNIT_PRICE
            FROM PART p
           WHERE p.DEL_YN = 'N'
             AND (p.VENDOR_CD IS NULL OR p.UNIT_PRICE IS NULL)"""),
      same(G18, "빠진 값 — 칼럼마다 NULL 건수 세기", "칼럼별로 비어 있는 줄이 몇 개인지 한 줄로 봅니다. 데이터를 넘겨받았을 때 먼저 확인합니다.",
          """
          SELECT
                 COUNT(*) AS ALL_CNT
               , COUNT(*) - COUNT(v.TEL_NO) AS NO_TEL_CNT
               , COUNT(*) - COUNT(v.EMAIL) AS NO_EMAIL_CNT
               , COUNT(*) - COUNT(v.REGION_CD) AS NO_REGION_CNT
               , COUNT(*) - COUNT(v.GRADE) AS NO_GRADE_CNT
            FROM VENDOR v"""),
      same(G18, "공백 — 앞뒤에 공백이 들어간 값", "TRIM 한 값과 원래 값이 다른 줄. 이런 값은 = 로 조회할 때 안 걸립니다.",
          """
          SELECT
                 v.VENDOR_CD
               , '[' || v.VENDOR_NM || ']' AS VENDOR_NM
            FROM VENDOR v
           WHERE v.VENDOR_NM <> TRIM(v.VENDOR_NM)"""),
      same(G18, "포맷 — 이메일 모양이 아닌 값", "@ 가 없거나 @ 뒤에 점이 없는 이메일.",
          """
          SELECT
                 v.VENDOR_CD
               , v.EMAIL
            FROM VENDOR v
           WHERE v.EMAIL IS NOT NULL
             AND v.EMAIL NOT LIKE '%_@_%._%'"""),
      ex(G18, "포맷 — 전화번호 모양이 아닌 값 (정규식)", "숫자 2~3자리 - 3~4자리 - 4자리가 아닌 전화번호.",
          """
          SELECT
                 v.VENDOR_CD
               , v.TEL_NO
            FROM VENDOR v
           WHERE v.TEL_NO IS NOT NULL
             AND NOT REGEXP_LIKE(v.TEL_NO, '^[0-9]{2,3}-[0-9]{3,4}-[0-9]{4}$')""",
          """
          SELECT
                 v.VENDOR_CD
               , v.TEL_NO
            FROM VENDOR v
           WHERE v.TEL_NO IS NOT NULL
             AND v.TEL_NO !~ '^[0-9]{2,3}-[0-9]{3,4}-[0-9]{4}$'"""),
      same(G18, "포맷 — 품번 모양이 아닌 값 (5자리-5자리 · 소문자 섞임)", "LIKE 의 _ 로 자릿수와 하이픈 위치를 확인하고, 대문자로 바꾼 값과 달라지는(소문자가 섞인) 것도 찾습니다. MySQL 은 기본 설정이 대소문자를 가리지 않아 BINARY 로 비교합니다.",
          """
          SELECT
                 l.PO_NO
               , l.PART_NO
            FROM PO_LINE l
           WHERE l.PART_NO NOT LIKE '_____-_____'
              OR l.PART_NO <> UPPER(l.PART_NO)"""),
      same(G18, "범위 — 0 이하인 수량 · 단가", "수량이나 단가가 0 이거나 음수인 발주 상세.",
          """
          SELECT
                 l.PO_NO
               , l.LINE_NO
               , l.QTY
               , l.UNIT_PRICE
            FROM PO_LINE l
           WHERE l.QTY <= 0
              OR l.UNIT_PRICE <= 0"""),
      ex(G18, "불일치 — 헤더 금액과 상세 합계가 다른 것", "발주의 합계 금액이 상세의 수량 × 단가 합과 다른 것. 상세가 없는 발주는 0 과 비교합니다.",
          """
          SELECT
                 o.PO_NO
               , o.TOTAL_AMT
               , NVL(s.LINE_AMT, 0) AS LINE_AMT
            FROM PO o
               , (
                  SELECT
                         l.PO_NO
                       , SUM(l.QTY * l.UNIT_PRICE) AS LINE_AMT
                    FROM PO_LINE l
                   GROUP BY
                         l.PO_NO
                 ) s
           WHERE o.PO_NO = s.PO_NO(+)
             AND o.TOTAL_AMT <> NVL(s.LINE_AMT, 0)""",
          """
          SELECT
                 o.PO_NO
               , o.TOTAL_AMT
               , COALESCE(s.LINE_AMT, 0) AS LINE_AMT
            FROM PO o
            LEFT JOIN (
                  SELECT
                         l.PO_NO
                       , SUM(l.QTY * l.UNIT_PRICE) AS LINE_AMT
                    FROM PO_LINE l
                   GROUP BY
                         l.PO_NO
                 ) s
              ON s.PO_NO = o.PO_NO
           WHERE o.TOTAL_AMT <> COALESCE(s.LINE_AMT, 0)"""),
      same(G18, "불일치 — 발주 수량보다 많이 입고된 것", "입고 수량이 발주 수량을 넘은 상세.",
          """
          SELECT
                 l.PO_NO
               , l.LINE_NO
               , l.QTY
               , l.RCV_QTY
            FROM PO_LINE l
           WHERE l.RCV_QTY > l.QTY"""),
      same(G18, "불일치 — 날짜 앞뒤가 바뀐 것", "납기가 발주일보다 앞이거나 종결일이 등록일보다 앞인 데이터.",
          """
          SELECT 'PO' AS TABLE_NM, o.PO_NO AS DOC_NO
            FROM PO o
           WHERE o.DUE_DT < o.PO_DT
           UNION ALL
          SELECT 'ISSUE', i.ISSUE_NO
            FROM ISSUE i
           WHERE i.CLOSE_DT < i.REG_DT"""),
      same(G18, "불일치 — 상태와 값이 맞지 않는 것", "종결인데 종결일이 없거나, 종결이 아닌데 종결일이 있는 이슈.",
          """
          SELECT
                 i.ISSUE_NO
               , i.STATUS
               , i.CLOSE_DT
            FROM ISSUE i
           WHERE (i.STATUS = 'CLOSE' AND i.CLOSE_DT IS NULL)
              OR (i.STATUS <> 'CLOSE' AND i.CLOSE_DT IS NOT NULL)"""),
      ex(G18, "불일치 — 결재 상태와 발주 상태가 어긋난 것", "결재가 승인됐는데 발주가 아직 승인 요청 상태이거나, 반려됐는데 취소되지 않은 발주.",
          """
          SELECT
                 o.PO_NO
               , o.STATUS AS PO_STATUS
               , a.APPR_NO
               , a.STATUS AS APPR_STATUS
            FROM PO o, APPROVAL a
           WHERE a.DOC_NO = o.PO_NO
             AND a.DOC_TYPE = 'PO'
             AND ((a.STATUS = 'APPROVED' AND o.STATUS IN ('DRAFT', 'REQUESTED'))
                  OR (a.STATUS = 'REJECTED' AND o.STATUS <> 'CANCELED'))""",
          """
          SELECT
                 o.PO_NO
               , o.STATUS AS PO_STATUS
               , a.APPR_NO
               , a.STATUS AS APPR_STATUS
            FROM PO o
            JOIN APPROVAL a
              ON a.DOC_NO = o.PO_NO
             AND a.DOC_TYPE = 'PO'
           WHERE ((a.STATUS = 'APPROVED' AND o.STATUS IN ('DRAFT', 'REQUESTED'))
                  OR (a.STATUS = 'REJECTED' AND o.STATUS <> 'CANCELED'))"""),
      ex(G18, "불일치 — 발주 단가가 부품 기준 단가와 다른 것", "기준 단가와 다르게 발주한 상세와 차이 금액.",
          """
          SELECT
                 l.PO_NO
               , l.LINE_NO
               , l.PART_NO
               , l.UNIT_PRICE AS PO_PRICE
               , p.UNIT_PRICE AS STD_PRICE
               , l.UNIT_PRICE - p.UNIT_PRICE AS DIFF_PRICE
            FROM PO_LINE l, PART p
           WHERE p.PART_NO = l.PART_NO
             AND l.UNIT_PRICE <> p.UNIT_PRICE""",
          """
          SELECT
                 l.PO_NO
               , l.LINE_NO
               , l.PART_NO
               , l.UNIT_PRICE AS PO_PRICE
               , p.UNIT_PRICE AS STD_PRICE
               , l.UNIT_PRICE - p.UNIT_PRICE AS DIFF_PRICE
            FROM PO_LINE l
            JOIN PART p
              ON p.PART_NO = l.PART_NO
           WHERE l.UNIT_PRICE <> p.UNIT_PRICE"""),
      ex(G18, "불일치 — 미사용 · 삭제된 마스터를 쓰는 진행 중 데이터", "미사용 협력사에 걸린 진행 중 발주. 마스터를 미사용으로 바꾸기 전에 확인합니다.",
          """
          SELECT
                 o.PO_NO
               , o.STATUS
               , v.VENDOR_CD
               , v.VENDOR_NM
            FROM PO o, VENDOR v
           WHERE v.VENDOR_CD = o.VENDOR_CD
             AND v.USE_YN = 'N'
             AND o.STATUS IN ('DRAFT', 'REQUESTED', 'ORDERED')""",
          """
          SELECT
                 o.PO_NO
               , o.STATUS
               , v.VENDOR_CD
               , v.VENDOR_NM
            FROM PO o
            JOIN VENDOR v
              ON v.VENDOR_CD = o.VENDOR_CD
           WHERE v.USE_YN = 'N'
             AND o.STATUS IN ('DRAFT', 'REQUESTED', 'ORDERED')"""),
      same(G18, "불일치 — 미사용 사용자에게 남아 있는 일", "퇴사 · 미사용 처리된 사용자가 담당인 끝나지 않은 이슈와 결재.",
          """
          SELECT 'ISSUE' AS DOC_TYPE, i.ISSUE_NO AS DOC_NO, i.OWNER_ID AS USER_ID
            FROM ISSUE i
           WHERE i.STATUS <> 'CLOSE'
             AND i.OWNER_ID IN (SELECT u.USER_ID FROM USERS u WHERE u.USE_YN = 'N')
           UNION ALL
          SELECT 'APPROVAL', a.APPR_NO, a.APPROVER_ID
            FROM APPROVAL a
           WHERE a.STATUS = 'IN_PROGRESS'
             AND a.APPROVER_ID IN (SELECT u.USER_ID FROM USERS u WHERE u.USE_YN = 'N')"""),
      same(G18, "불일치 — BOM 에서 자기 자신을 자품목으로 가진 것 · 수량 이상", "모품목과 자품목이 같거나 수량이 0 이하인 BOM 줄.",
          """
          SELECT
                 b.PARENT_PART_NO
               , b.CHILD_PART_NO
               , b.QTY
            FROM BOM b
           WHERE b.PARENT_PART_NO = b.CHILD_PART_NO
              OR b.QTY <= 0"""),
      same(G18, "허용 값 — 정해진 값이 아닌 Y/N 칼럼", "USE_YN · DEL_YN 에 Y · N 이 아닌 값이나 NULL 이 들어간 부품.",
          """
          SELECT
                 p.PART_NO
               , p.USE_YN
               , p.DEL_YN
            FROM PART p
           WHERE p.USE_YN IS NULL
              OR p.USE_YN NOT IN ('Y', 'N')
              OR p.DEL_YN IS NULL
              OR p.DEL_YN NOT IN ('Y', 'N')"""));

  /** MySQL 8 로 따로 쓴 글(예제 제목 → SQL). PostgreSQL 글을 MysqlConvert 로 바꿀 수 없는 것만 둔다. */
  static final Map<String, String> MYSQL = Map.ofEntries(
      Map.entry("동점까지 포함해서 위에서 3건 (WITH TIES)",
          """
          SELECT
                 t.PO_NO
               , t.LINE_NO
               , t.QTY
            FROM (
                  SELECT
                         l.PO_NO
                       , l.LINE_NO
                       , l.QTY
                       , RANK() OVER (ORDER BY l.QTY) AS RNK
                    FROM PO_LINE l
                 ) t
           WHERE t.RNK <= 3
           ORDER BY
                 t.QTY"""),
      Map.entry("양쪽 모두 남기기 (FULL OUTER JOIN)",
          """
          SELECT
                 p.PART_NO
               , p.VENDOR_CD AS PART_VENDOR_CD
               , v.VENDOR_CD
               , v.VENDOR_NM
            FROM PART p
            LEFT JOIN VENDOR v
              ON v.VENDOR_CD = p.VENDOR_CD
           WHERE v.VENDOR_CD IS NULL
           UNION ALL
          SELECT
                 p.PART_NO
               , p.VENDOR_CD
               , v.VENDOR_CD
               , v.VENDOR_NM
            FROM VENDOR v
            LEFT JOIN PART p
              ON p.VENDOR_CD = v.VENDOR_CD
           WHERE p.PART_NO IS NULL"""),
      Map.entry("두 날짜 사이 개월 수 (MONTHS_BETWEEN)",
          """
          SELECT
                 v.VENDOR_CD
               , v.REG_DT
               , TIMESTAMPDIFF(MONTH, v.REG_DT, NOW()) AS PASS_MONTHS
            FROM VENDOR v"""),
      Map.entry("그 달의 첫날 · 마지막 날",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
               , CAST(DATE_FORMAT(o.PO_DT, '%Y-%m-01') AS DATE) AS MONTH_FIRST
               , LAST_DAY(o.PO_DT) AS MONTH_LAST
            FROM PO o"""),
      Map.entry("분기 구하기",
          """
          SELECT
                 o.PO_NO
               , o.PO_DT
               , CONCAT(YEAR(o.PO_DT), '-Q', QUARTER(o.PO_DT)) AS PO_QUARTER
            FROM PO o"""),
      Map.entry("파일 이름에서 확장자 꺼내기",
          """
          SELECT
                 a.FILE_NM
               , LOWER(SUBSTRING_INDEX(a.FILE_NM, '.', -1)) AS FILE_EXT
            FROM ATTACH a"""),
      Map.entry("같은 키가 없을 때만 넣기 (INSERT … WHERE NOT EXISTS)",
          """
          INSERT INTO COMMON_CODE (GRP_CD, CD, CD_NM, SORT_SEQ, USE_YN)
          SELECT
                 'PART_TYPE'
               , 'INJ'
               , '사출'
               , 3
               , 'Y'
            FROM DUAL
           WHERE NOT EXISTS (
                  SELECT 1
                    FROM COMMON_CODE c
                   WHERE c.GRP_CD = 'PART_TYPE'
                     AND c.CD = 'INJ'
                 )"""),
      Map.entry("줄마다 다른 값으로 수정하기 (UPDATE + CASE)",
          """
          UPDATE ISSUE
             SET DUE_DT = DATE_ADD(DATE(REG_DT), INTERVAL CASE SEVERITY WHEN 'S1' THEN 3 WHEN 'S2' THEN 7 ELSE 14 END DAY)
           WHERE STATUS = 'OPEN'"""),
      Map.entry("다른 테이블 값으로 수정하기",
          """
          UPDATE PO_LINE l
            JOIN PART p
              ON p.PART_NO = l.PART_NO
             SET l.UNIT_PRICE = p.UNIT_PRICE
           WHERE l.PO_NO = 'PO-2026-0101'"""),
      Map.entry("서브쿼리 조건으로 지우기 (DELETE … WHERE NOT EXISTS)",
          """
          DELETE l
            FROM PO_LINE l
           WHERE NOT EXISTS (
                  SELECT 1
                    FROM PO o
                   WHERE o.PO_NO = l.PO_NO
                 )"""),
      Map.entry("있으면 수정하고 없으면 넣기 — 한 줄 (MERGE / upsert)",
          """
          INSERT INTO COMMON_CODE (GRP_CD, CD, CD_NM, SORT_SEQ, USE_YN)
          VALUES ('PART_TYPE', 'INJ', '사출 성형', 99, 'Y')
              ON DUPLICATE KEY UPDATE
                 CD_NM = VALUES(CD_NM)"""),
      Map.entry("있으면 수정하고 없으면 넣기 — 다른 테이블에서 여러 줄 (MERGE)",
          """
          INSERT INTO PART_HIST (PART_NO, HIST_SEQ, PART_NM, UNIT_PRICE, STATUS, CHG_TYPE, CHG_ID, CHG_DT)
          SELECT
                 p.PART_NO
               , 1
               , p.PART_NM
               , p.UNIT_PRICE
               , p.STATUS
               , 'C'
               , p.REG_ID
               , NOW()
            FROM PART p
           WHERE p.CAR_TYPE = 'CN7'
              ON DUPLICATE KEY UPDATE
                 PART_NM = VALUES(PART_NM)
               , UNIT_PRICE = VALUES(UNIT_PRICE)"""),
      Map.entry("상태 여러 개를 쉼표로 이은 문자열로 받아 조회 ('DRAFT,REQUESTED')",
          """
          SELECT
                 o.PO_NO
               , o.STATUS
            FROM PO o
           WHERE (:statusList IS NULL OR FIND_IN_SET(o.STATUS, :statusList) > 0)"""),
      Map.entry("품번 여러 개를 붙여 넣어 한 번에 조회 (쉼표 문자열 → 줄)",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
            FROM PART p
           WHERE FIND_IN_SET(p.PART_NO, REPLACE(:partNoList, ' ', '')) > 0"""),
      Map.entry("조회 건수를 최대 N건으로 제한",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
            FROM PART p
           WHERE (:keyword IS NULL OR p.PART_NM LIKE CONCAT('%', :keyword, '%'))
           ORDER BY
                 p.PART_NO
           LIMIT :limit"""),
      Map.entry("최근 N일 것 (일수를 바인드로)",
          """
          SELECT
                 i.ISSUE_NO
               , i.REG_DT
            FROM ISSUE i
           WHERE i.REG_DT >= DATE_SUB(CURRENT_DATE, INTERVAL :days - 1 DAY)"""),
      Map.entry("페이징 — 페이지 번호와 페이지 크기로 (ROWNUM / LIMIT OFFSET)",
          """
          -- MySQL 의 LIMIT · OFFSET 에는 식을 쓸 수 없어 계산한 값을 넘깁니다: offset = (pageNo - 1) × pageSize
          SELECT
                 p.PART_NO
               , p.PART_NM
            FROM PART p
           ORDER BY
                 p.PART_NO
           LIMIT :pageSize OFFSET :offset"""),
      Map.entry("페이징 — OFFSET · FETCH (Oracle 12c 이상)",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
            FROM PART p
           ORDER BY
                 p.PART_NO
           LIMIT :pageSize OFFSET :offset"""),
      Map.entry("정렬 칼럼을 화면에서 고르기 (ORDER BY CASE)",
          """
          SELECT
                 p.PART_NO
               , p.PART_NM
               , p.UNIT_PRICE
            FROM PART p
           ORDER BY
                 CASE WHEN :sortKey = 'PRICE' THEN p.UNIT_PRICE IS NULL END
               , CASE WHEN :sortKey = 'PRICE' THEN p.UNIT_PRICE END
               , CASE WHEN :sortKey = 'NAME' THEN p.PART_NM END
               , p.PART_NO"""),
      Map.entry("그룹 목록 끝에 총계 줄 붙이기 (ROLLUP)",
          """
          SELECT
                 CASE WHEN GROUPING(o.VENDOR_CD) = 1 THEN '총계' ELSE o.VENDOR_CD END AS VENDOR_CD
               , COUNT(*) AS PO_CNT
               , SUM(o.TOTAL_AMT) AS SUM_AMT
            FROM PO o
           GROUP BY
                 o.VENDOR_CD WITH ROLLUP
           ORDER BY
                 GROUPING(o.VENDOR_CD)
               , o.VENDOR_CD"""),
      Map.entry("채번 — 시퀀스에서 번호를 먼저 받기",
          """
          INSERT INTO ATTACH (REF_TYPE, REF_NO, FILE_NM, FILE_SIZE, REG_ID, REG_DT)
          VALUES ('PO', 'PO-2026-0105', '검사성적서.pdf', 20480, 'kdy01', NOW());

          SELECT
                 LAST_INSERT_ID() AS ATTACH_ID"""),
      Map.entry("등록 — 시퀀스 번호로 넣기",
          """
          INSERT INTO ATTACH (REF_TYPE, REF_NO, FILE_NM, FILE_SIZE, REG_ID, REG_DT)
          VALUES (:refType, :refNo, :fileNm, :fileSize, :userId, NOW())"""),
      Map.entry("그리드 저장 — 추가 · 수정을 한 문장으로 (있으면 수정, 없으면 넣기)",
          """
          INSERT INTO PO_LINE (PO_NO, LINE_NO, PART_NO, QTY, UNIT_PRICE, RCV_QTY)
          VALUES (:poNo, :lineNo, :partNo, :qty, :unitPrice, 0)
              ON DUPLICATE KEY UPDATE
                 PART_NO = VALUES(PART_NO)
               , QTY = VALUES(QTY)
               , UNIT_PRICE = VALUES(UNIT_PRICE)"""),
      Map.entry("날짜를 여러 포맷으로 보이기 (2026.12.19 · 2026년 12월 19일)",
          """
          SELECT
                 o.PO_NO
               , DATE_FORMAT(o.PO_DT, '%Y.%m.%d') AS DT_DOT
               , DATE_FORMAT(o.PO_DT, '%Y년 %m월 %d일') AS DT_KOR
            FROM PO o"""),
      Map.entry("전화번호 가운데 자리 가리기 (031-***-0101)",
          """
          SELECT
                 v.VENDOR_CD
               , CASE WHEN v.TEL_NO LIKE '%-%-%'
                      THEN CONCAT(SUBSTRING_INDEX(v.TEL_NO, '-', 1), '-***-', SUBSTRING_INDEX(v.TEL_NO, '-', -1))
                      ELSE v.TEL_NO
                 END AS TEL_NO_MASK
            FROM VENDOR v"""),
      Map.entry("협력사 · 상태별 금액에 소계 · 총계 줄 붙이기 (ROLLUP)",
          """
          SELECT
                 CASE WHEN GROUPING(o.VENDOR_CD) = 1 THEN '총계' ELSE o.VENDOR_CD END AS VENDOR_CD
               , CASE WHEN GROUPING(o.VENDOR_CD) = 1 THEN NULL WHEN GROUPING(o.STATUS) = 1 THEN '소계' ELSE o.STATUS END AS STATUS
               , SUM(o.TOTAL_AMT) AS SUM_AMT
            FROM PO o
           GROUP BY
                 o.VENDOR_CD
               , o.STATUS WITH ROLLUP
           ORDER BY
                 GROUPING(o.VENDOR_CD)
               , o.VENDOR_CD
               , GROUPING(o.STATUS)
               , o.STATUS"""),
      Map.entry("결재에 걸린 평균 시간 (요청부터 승인 · 반려까지)",
          """
          SELECT
                 a.STATUS
               , COUNT(*) AS CNT
               , ROUND(AVG(TIMESTAMPDIFF(SECOND, a.REQ_DT, a.APPR_DT) / 3600), 1) AS AVG_HOURS
            FROM APPROVAL a
           WHERE a.APPR_DT IS NOT NULL
           GROUP BY
                 a.STATUS
           ORDER BY
                 a.STATUS"""),
      Map.entry("포맷 — 전화번호 모양이 아닌 값 (정규식)",
          """
          SELECT
                 v.VENDOR_CD
               , v.TEL_NO
            FROM VENDOR v
           WHERE v.TEL_NO IS NOT NULL
             AND NOT REGEXP_LIKE(v.TEL_NO, '^[0-9]{2,3}-[0-9]{3,4}-[0-9]{4}$')"""),
      Map.entry("포맷 — 품번 모양이 아닌 값 (5자리-5자리 · 소문자 섞임)",
          """
          SELECT
                 l.PO_NO
               , l.PART_NO
            FROM PO_LINE l
           WHERE l.PART_NO NOT LIKE '_____-_____'
              OR BINARY l.PART_NO <> BINARY UPPER(l.PART_NO)"""));

  private static Examples.Example ex(String group, String title, String description, String oracle, String postgres) {
    return new Examples.Example(group, title, description, oracle, postgres);
  }

  /** Oracle 과 PostgreSQL 글이 같은 예제. */
  private static Examples.Example same(String group, String title, String description, String sql) {
    return new Examples.Example(group, title, description, sql, sql);
  }
}
