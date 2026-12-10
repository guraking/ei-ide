package ei.db.bench;

import java.util.List;
import java.util.Map;

/**
 * 통계 · 대시보드 예제와 실무 집계 시나리오 예제(Examples.ALL 뒤에 붙는다). 묶음 이름은 「통계 · 」 또는 「실무 · 」로 시작해
 * 찾기 칸에 그 말만 쳐도 모인다.
 * 통계 보기 테이블: ORDERS(주문) · CUSTOMER(고객) · ORDER_ITEM(주문 품목) · ORDER_HIST(주문 상태 이력) · EVENT_LOG(화면 이벤트) ·
 * USER_SESSION(접속 시작 · 끝) · PRICE_HIST(단가 이력). 날짜 칼럼(_DT)은 날짜, 시각 칼럼(_TS)은 시각이다.
 * 실무 시나리오는 한 업무 화면(대상 고르기 → 판정 → 요약 · 차트 → 숫자를 누르면 뜨는 상세 → 점검)을 같은 기준으로 여러 쿼리에 나눠 둔다.
 * 쿼리마다 맨 위 「-- [기준]」 주석이 업무 규칙이고, 상세 쿼리는 요약과 같은 판정 식에 조건만 더해 건수가 맞게 한다.
 * 실무 시나리오는 세 DB 글을 모두 따로 쓴다(MYSQL 에도 들어 있다).
 * Oracle 글은 19c 에서 도는 문법만 쓴다(FROM 없는 SELECT · GROUP BY 별칭 금지). MySQL 은 MYSQL 에 따로 쓴 글, 없으면 PostgreSQL 글을 바꾼 것.
 */
final class StatExamples {
  private StatExamples() {}

  private static final String PERIOD = "통계 · 기간 묶기";
  private static final String RUNNING = "통계 · 누적 · 이동 평균";
  private static final String GROWTH = "통계 · 증감 · 비교";
  private static final String RANK = "통계 · 순위";
  private static final String SHARE = "통계 · 구성비";
  private static final String SPREAD = "통계 · 분포 · 백분위";
  private static final String COHORT = "통계 · 코호트 · 재구매";
  private static final String FUNNEL = "통계 · 퍼널 (단계 전환)";
  private static final String ACTIVE = "통계 · 활성 사용자 (DAU · MAU)";
  private static final String CROSS = "통계 · 가로표";
  private static final String SUBTOTAL = "통계 · 소계 · 총계";
  private static final String GAPS = "통계 · 빈 날짜 · 연속 구간";
  private static final String POINT = "통계 · 처음 · 마지막 · 단계 시각";
  private static final String KPI = "통계 · KPI 카드";
  private static final String OUTLIER = "통계 · 튀는 값";
  private static final String BASKET = "통계 · 함께 산 상품";
  private static final String RFM = "통계 · 고객 등급 (RFM)";
  private static final String TREND = "통계 · 추세 · 예측";
  private static final String BIZ_PPAP = "실무 · 개발 부품 승인 현황 (PPAP)";
  private static final String BIZ_OTD = "실무 · 수주 납기 준수 (OTD)";
  private static final String BIZ_PPM = "실무 · 협력사 품질 등급 (PPM)";
  private static final String BIZ_AGING = "실무 · 재고 노화 (선입선출 나이)";
  private static final String BIZ_APPROVAL = "실무 · 결재 처리 현황 (영업일 기한)";
  private static final String BIZ_BOM = "실무 · BOM 전개 · 소요량";
  private static final String BIZ_3WAY = "실무 · 구매 3-way 매칭 (발주 · 입고 · 매입)";
  private static final String BIZ_OEE = "실무 · 설비 종합 효율 (OEE)";
  private static final String BIZ_AR = "실무 · 미수채권 연령 (수금 선입선출)";
  private static final String BIZ_ATTEND = "실무 · 근태 · 주 52시간";
  private static final String BIZ_SALES = "실무 · 영업 목표 대비 실적";
  private static final String BIZ_WO = "실무 · 작업지시 진행 · 공정 수율";
  private static final String BIZ_CLAIM = "실무 · 고객 클레임 처리 (단계 기한 · 재발)";
  private static final String BIZ_HEAD = "실무 · 인원 현황 (월말 재직 · 퇴사율)";

  static final List<Examples.Example> ALL = List.of(
      ex(PERIOD, "회계연도별 합계 (4월에 시작하는 해)", "회계연도가 4월에 시작하면 날짜에서 3달을 빼고 연도를 봅니다. 예: 2026-03-15 → 2025 회계연도. 시작 달이 다르면 3 을 (시작 달 − 1) 로 바꿉니다.",
          """
          SELECT
                 TO_CHAR(ADD_MONTHS(o.ORDER_DT, -3), 'YYYY') AS FISCAL_YEAR
               , COUNT(*) AS CNT
               , SUM(o.AMOUNT) AS SUM_AMT
            FROM ORDERS o
           GROUP BY
                 TO_CHAR(ADD_MONTHS(o.ORDER_DT, -3), 'YYYY')
           ORDER BY
                 FISCAL_YEAR""",
          """
          SELECT
                 TO_CHAR(o.ORDER_DT - INTERVAL '3 months', 'YYYY') AS FISCAL_YEAR
               , COUNT(*) AS CNT
               , SUM(o.AMOUNT) AS SUM_AMT
            FROM ORDERS o
           GROUP BY
                 TO_CHAR(o.ORDER_DT - INTERVAL '3 months', 'YYYY')
           ORDER BY
                 FISCAL_YEAR"""),
      ex(PERIOD, "주별 합계 (일요일에 시작하는 주)", "주를 일 ~ 토로 묶습니다. 하루 뒤로 민 날짜의 월요일에서 하루를 빼면 그 주 일요일입니다. 예: 2026-12-09(수) → 2026-12-06(일).",
          """
          SELECT
                 TRUNC(o.ORDER_DT + 1, 'IW') - 1 AS WEEK_START
               , COUNT(*) AS CNT
               , SUM(o.AMOUNT) AS SUM_AMT
            FROM ORDERS o
           WHERE o.ORDER_DT >= TRUNC(SYSDATE) - 84
           GROUP BY
                 TRUNC(o.ORDER_DT + 1, 'IW') - 1
           ORDER BY
                 WEEK_START""",
          """
          SELECT
                 CAST(DATE_TRUNC('WEEK', o.ORDER_DT + 1) AS DATE) - 1 AS WEEK_START
               , COUNT(*) AS CNT
               , SUM(o.AMOUNT) AS SUM_AMT
            FROM ORDERS o
           WHERE o.ORDER_DT >= CURRENT_DATE - 84
           GROUP BY
                 CAST(DATE_TRUNC('WEEK', o.ORDER_DT + 1) AS DATE) - 1
           ORDER BY
                 WEEK_START"""),
      same(PERIOD, "상순 · 중순 · 하순 (1~10일 · 11~20일 · 21일~)", "달을 열흘씩 셋으로 나눠 언제 몰리는지 봅니다. 월말 마감에 몰리면 하순이 큽니다.",
          """
          SELECT
                 CASE
                      WHEN EXTRACT(DAY FROM o.ORDER_DT) <= 10 THEN '1) 상순'
                      WHEN EXTRACT(DAY FROM o.ORDER_DT) <= 20 THEN '2) 중순'
                      ELSE '3) 하순'
                 END AS PART_OF_MONTH
               , COUNT(*) AS CNT
               , SUM(o.AMOUNT) AS SUM_AMT
            FROM ORDERS o
           GROUP BY
                 CASE
                      WHEN EXTRACT(DAY FROM o.ORDER_DT) <= 10 THEN '1) 상순'
                      WHEN EXTRACT(DAY FROM o.ORDER_DT) <= 20 THEN '2) 중순'
                      ELSE '3) 하순'
                 END
           ORDER BY
                 PART_OF_MONTH"""),
      same(PERIOD, "그달 며칠에 몰리나 (1일 ~ 31일)", "날짜의 「일」만 떼어 1 ~ 31 일마다 건수와 전체 중 비율. 월초 · 월말 쏠림을 봅니다.",
          """
          SELECT
                 EXTRACT(DAY FROM o.ORDER_DT) AS DAY_NO
               , COUNT(*) AS CNT
               , ROUND(COUNT(*) * 100.0 / SUM(COUNT(*)) OVER (), 1) AS PCT
            FROM ORDERS o
           GROUP BY
                 EXTRACT(DAY FROM o.ORDER_DT)
           ORDER BY
                 DAY_NO"""),
      ex(PERIOD, "평일 · 주말 나눠 합계와 하루 평균", "기간 안 주문을 평일(월~금) · 주말(토 · 일)로 나눠 건수 · 금액 · 하루 평균 금액. 하루 평균은 주문이 있었던 날로 나눕니다.",
          """
          SELECT
                 CASE WHEN TRUNC(o.ORDER_DT) - TRUNC(o.ORDER_DT, 'IW') >= 5 THEN '주말' ELSE '평일' END AS DAY_KIND
               , COUNT(*) AS CNT
               , SUM(o.AMOUNT) AS SUM_AMT
               , COUNT(DISTINCT TRUNC(o.ORDER_DT)) AS DAYS
               , ROUND(SUM(o.AMOUNT) / COUNT(DISTINCT TRUNC(o.ORDER_DT))) AS AMT_PER_DAY
            FROM ORDERS o
           WHERE o.ORDER_DT >= ADD_MONTHS(TRUNC(SYSDATE), -3)
           GROUP BY
                 CASE WHEN TRUNC(o.ORDER_DT) - TRUNC(o.ORDER_DT, 'IW') >= 5 THEN '주말' ELSE '평일' END""",
          """
          SELECT
                 CASE WHEN EXTRACT(ISODOW FROM o.ORDER_DT) >= 6 THEN '주말' ELSE '평일' END AS DAY_KIND
               , COUNT(*) AS CNT
               , SUM(o.AMOUNT) AS SUM_AMT
               , COUNT(DISTINCT o.ORDER_DT) AS DAYS
               , ROUND(SUM(o.AMOUNT) / COUNT(DISTINCT o.ORDER_DT)) AS AMT_PER_DAY
            FROM ORDERS o
           WHERE o.ORDER_DT >= CURRENT_DATE - INTERVAL '3 months'
           GROUP BY
                 CASE WHEN EXTRACT(ISODOW FROM o.ORDER_DT) >= 6 THEN '주말' ELSE '평일' END"""),
      ex(PERIOD, "이번 달 달력 모양 (주가 줄, 월~일이 칸)", "이번 달 건수를 달력처럼 놓습니다. 줄마다 그 주 월요일, 칸마다 요일 건수.",
          """
          SELECT
                 TRUNC(o.ORDER_DT, 'IW') AS WEEK_START
               , COUNT(CASE WHEN TRUNC(o.ORDER_DT) - TRUNC(o.ORDER_DT, 'IW') = 0 THEN 1 END) AS MON
               , COUNT(CASE WHEN TRUNC(o.ORDER_DT) - TRUNC(o.ORDER_DT, 'IW') = 1 THEN 1 END) AS TUE
               , COUNT(CASE WHEN TRUNC(o.ORDER_DT) - TRUNC(o.ORDER_DT, 'IW') = 2 THEN 1 END) AS WED
               , COUNT(CASE WHEN TRUNC(o.ORDER_DT) - TRUNC(o.ORDER_DT, 'IW') = 3 THEN 1 END) AS THU
               , COUNT(CASE WHEN TRUNC(o.ORDER_DT) - TRUNC(o.ORDER_DT, 'IW') = 4 THEN 1 END) AS FRI
               , COUNT(CASE WHEN TRUNC(o.ORDER_DT) - TRUNC(o.ORDER_DT, 'IW') = 5 THEN 1 END) AS SAT
               , COUNT(CASE WHEN TRUNC(o.ORDER_DT) - TRUNC(o.ORDER_DT, 'IW') = 6 THEN 1 END) AS SUN
            FROM ORDERS o
           WHERE o.ORDER_DT >= TRUNC(SYSDATE, 'MM')
             AND o.ORDER_DT < ADD_MONTHS(TRUNC(SYSDATE, 'MM'), 1)
           GROUP BY
                 TRUNC(o.ORDER_DT, 'IW')
           ORDER BY
                 WEEK_START""",
          """
          SELECT
                 CAST(DATE_TRUNC('WEEK', o.ORDER_DT) AS DATE) AS WEEK_START
               , COUNT(CASE WHEN EXTRACT(ISODOW FROM o.ORDER_DT) = 1 THEN 1 END) AS MON
               , COUNT(CASE WHEN EXTRACT(ISODOW FROM o.ORDER_DT) = 2 THEN 1 END) AS TUE
               , COUNT(CASE WHEN EXTRACT(ISODOW FROM o.ORDER_DT) = 3 THEN 1 END) AS WED
               , COUNT(CASE WHEN EXTRACT(ISODOW FROM o.ORDER_DT) = 4 THEN 1 END) AS THU
               , COUNT(CASE WHEN EXTRACT(ISODOW FROM o.ORDER_DT) = 5 THEN 1 END) AS FRI
               , COUNT(CASE WHEN EXTRACT(ISODOW FROM o.ORDER_DT) = 6 THEN 1 END) AS SAT
               , COUNT(CASE WHEN EXTRACT(ISODOW FROM o.ORDER_DT) = 7 THEN 1 END) AS SUN
            FROM ORDERS o
           WHERE o.ORDER_DT >= DATE_TRUNC('MONTH', CURRENT_DATE)
             AND o.ORDER_DT < DATE_TRUNC('MONTH', CURRENT_DATE) + INTERVAL '1 month'
           GROUP BY
                 CAST(DATE_TRUNC('WEEK', o.ORDER_DT) AS DATE)
           ORDER BY
                 WEEK_START"""),
      ex(PERIOD, "두 기간 나란히 비교 (기간 A vs 기간 B)", "아무 두 기간을 골라 상태마다 건수 · 금액과 차이를 나란히. 예: 10월(A) vs 11월(B). 기간은 실행할 때 넣습니다.",
          """
          WITH TAGGED AS (
              SELECT
                     o.STATUS
                   , o.AMOUNT
                   , CASE
                          WHEN o.ORDER_DT >= TO_DATE(:aFrom, 'YYYY-MM-DD') AND o.ORDER_DT < TO_DATE(:aTo, 'YYYY-MM-DD') + 1 THEN 'A'
                          WHEN o.ORDER_DT >= TO_DATE(:bFrom, 'YYYY-MM-DD') AND o.ORDER_DT < TO_DATE(:bTo, 'YYYY-MM-DD') + 1 THEN 'B'
                     END AS PERIOD
                FROM ORDERS o
          )
          SELECT
                 t.STATUS
               , COUNT(CASE WHEN t.PERIOD = 'A' THEN 1 END) AS A_CNT
               , COUNT(CASE WHEN t.PERIOD = 'B' THEN 1 END) AS B_CNT
               , COALESCE(SUM(CASE WHEN t.PERIOD = 'A' THEN t.AMOUNT END), 0) AS A_AMT
               , COALESCE(SUM(CASE WHEN t.PERIOD = 'B' THEN t.AMOUNT END), 0) AS B_AMT
               , COALESCE(SUM(CASE WHEN t.PERIOD = 'B' THEN t.AMOUNT END), 0) - COALESCE(SUM(CASE WHEN t.PERIOD = 'A' THEN t.AMOUNT END), 0) AS DIFF_AMT
            FROM TAGGED t
           WHERE t.PERIOD IS NOT NULL
           GROUP BY
                 t.STATUS
           ORDER BY
                 t.STATUS""",
          """
          WITH TAGGED AS (
              SELECT
                     o.STATUS
                   , o.AMOUNT
                   , CASE
                          WHEN o.ORDER_DT >= CAST(:aFrom AS DATE) AND o.ORDER_DT < CAST(:aTo AS DATE) + 1 THEN 'A'
                          WHEN o.ORDER_DT >= CAST(:bFrom AS DATE) AND o.ORDER_DT < CAST(:bTo AS DATE) + 1 THEN 'B'
                     END AS PERIOD
                FROM ORDERS o
          )
          SELECT
                 t.STATUS
               , COUNT(CASE WHEN t.PERIOD = 'A' THEN 1 END) AS A_CNT
               , COUNT(CASE WHEN t.PERIOD = 'B' THEN 1 END) AS B_CNT
               , COALESCE(SUM(CASE WHEN t.PERIOD = 'A' THEN t.AMOUNT END), 0) AS A_AMT
               , COALESCE(SUM(CASE WHEN t.PERIOD = 'B' THEN t.AMOUNT END), 0) AS B_AMT
               , COALESCE(SUM(CASE WHEN t.PERIOD = 'B' THEN t.AMOUNT END), 0) - COALESCE(SUM(CASE WHEN t.PERIOD = 'A' THEN t.AMOUNT END), 0) AS DIFF_AMT
            FROM TAGGED t
           WHERE t.PERIOD IS NOT NULL
           GROUP BY
                 t.STATUS
           ORDER BY
                 t.STATUS"""),
      ex(PERIOD, "다 끝난 달만 (이번 달 빼고 최근 12개월)", "아직 안 끝난 이번 달은 값이 작아 그래프가 꺾여 보입니다. 지난달까지 12개월만 봅니다.",
          """
          SELECT
                 TO_CHAR(o.ORDER_DT, 'YYYY-MM') AS YM
               , COUNT(*) AS CNT
               , SUM(o.AMOUNT) AS SUM_AMT
            FROM ORDERS o
           WHERE o.ORDER_DT >= ADD_MONTHS(TRUNC(SYSDATE, 'MM'), -12)
             AND o.ORDER_DT < TRUNC(SYSDATE, 'MM')
           GROUP BY
                 TO_CHAR(o.ORDER_DT, 'YYYY-MM')
           ORDER BY
                 YM""",
          """
          SELECT
                 TO_CHAR(o.ORDER_DT, 'YYYY-MM') AS YM
               , COUNT(*) AS CNT
               , SUM(o.AMOUNT) AS SUM_AMT
            FROM ORDERS o
           WHERE o.ORDER_DT >= DATE_TRUNC('MONTH', CURRENT_DATE) - INTERVAL '12 months'
             AND o.ORDER_DT < DATE_TRUNC('MONTH', CURRENT_DATE)
           GROUP BY
                 TO_CHAR(o.ORDER_DT, 'YYYY-MM')
           ORDER BY
                 YM"""),
      ex(PERIOD, "아침 6시에 시작하는 하루 (교대 근무일 · 주간 · 야간)", "밤 0~6시 일을 전날 근무일로 셉니다. 시각에서 6시간을 빼고 날짜만 남깁니다. 예: 12-09 03:00 → 12-08 근무일 야간.",
          """
          SELECT
                 TRUNC(CAST(e.EVENT_TS AS DATE) - 6 / 24) AS WORK_DAY
               , CASE WHEN EXTRACT(HOUR FROM e.EVENT_TS) BETWEEN 6 AND 17 THEN '주간' ELSE '야간' END AS SHIFT
               , COUNT(*) AS CNT
            FROM EVENT_LOG e
           WHERE e.EVENT_TS >= TRUNC(SYSDATE) - 7
           GROUP BY
                 TRUNC(CAST(e.EVENT_TS AS DATE) - 6 / 24)
               , CASE WHEN EXTRACT(HOUR FROM e.EVENT_TS) BETWEEN 6 AND 17 THEN '주간' ELSE '야간' END
           ORDER BY
                 WORK_DAY
               , SHIFT""",
          """
          SELECT
                 CAST(e.EVENT_TS - INTERVAL '6 hours' AS DATE) AS WORK_DAY
               , CASE WHEN EXTRACT(HOUR FROM e.EVENT_TS) BETWEEN 6 AND 17 THEN '주간' ELSE '야간' END AS SHIFT
               , COUNT(*) AS CNT
            FROM EVENT_LOG e
           WHERE e.EVENT_TS >= CURRENT_DATE - 7
           GROUP BY
                 CAST(e.EVENT_TS - INTERVAL '6 hours' AS DATE)
               , CASE WHEN EXTRACT(HOUR FROM e.EVENT_TS) BETWEEN 6 AND 17 THEN '주간' ELSE '야간' END
           ORDER BY
                 WORK_DAY
               , SHIFT"""),
      ex(PERIOD, "이번 달 1일 ~ 오늘 vs 지난달 같은 날까지 (월 누계 비교)", "이번 달이 덜 끝나도 공정하게 비교합니다. 예: 오늘이 12-09 면 12-01~12-09 와 11-01~11-09.",
          """
          SELECT
                 SUM(CASE WHEN o.ORDER_DT >= TRUNC(SYSDATE, 'MM') THEN o.AMOUNT END) AS THIS_MTD
               , SUM(CASE WHEN o.ORDER_DT < TRUNC(SYSDATE, 'MM') THEN o.AMOUNT END) AS LAST_MTD
               , ROUND((SUM(CASE WHEN o.ORDER_DT >= TRUNC(SYSDATE, 'MM') THEN o.AMOUNT END)
                      - SUM(CASE WHEN o.ORDER_DT < TRUNC(SYSDATE, 'MM') THEN o.AMOUNT END)) * 100
                      / NULLIF(SUM(CASE WHEN o.ORDER_DT < TRUNC(SYSDATE, 'MM') THEN o.AMOUNT END), 0), 1) AS RATE
            FROM ORDERS o
           WHERE (o.ORDER_DT >= TRUNC(SYSDATE, 'MM') AND o.ORDER_DT < TRUNC(SYSDATE) + 1)
              OR (o.ORDER_DT >= ADD_MONTHS(TRUNC(SYSDATE, 'MM'), -1) AND o.ORDER_DT < ADD_MONTHS(TRUNC(SYSDATE), -1) + 1)""",
          """
          SELECT
                 SUM(CASE WHEN o.ORDER_DT >= DATE_TRUNC('MONTH', CURRENT_DATE) THEN o.AMOUNT END) AS THIS_MTD
               , SUM(CASE WHEN o.ORDER_DT < DATE_TRUNC('MONTH', CURRENT_DATE) THEN o.AMOUNT END) AS LAST_MTD
               , ROUND((SUM(CASE WHEN o.ORDER_DT >= DATE_TRUNC('MONTH', CURRENT_DATE) THEN o.AMOUNT END)
                      - SUM(CASE WHEN o.ORDER_DT < DATE_TRUNC('MONTH', CURRENT_DATE) THEN o.AMOUNT END)) * 100
                      / NULLIF(SUM(CASE WHEN o.ORDER_DT < DATE_TRUNC('MONTH', CURRENT_DATE) THEN o.AMOUNT END), 0), 1) AS RATE
            FROM ORDERS o
           WHERE (o.ORDER_DT >= DATE_TRUNC('MONTH', CURRENT_DATE) AND o.ORDER_DT < CURRENT_DATE + 1)
              OR (o.ORDER_DT >= DATE_TRUNC('MONTH', CURRENT_DATE) - INTERVAL '1 month' AND o.ORDER_DT < CAST(CURRENT_DATE - INTERVAL '1 month' AS DATE) + 1)"""),
      same(RUNNING, "달마다 누적 고객 수 (처음 산 고객이 쌓이는 수)", "고객마다 첫 주문 달을 찾고, 달마다 새로 온 고객 수와 처음부터 쌓인 고객 수를 봅니다.",
          """
          WITH FIRST_BUY AS (
              SELECT
                     o.CUST_ID
                   , MIN(o.ORDER_DT) AS FIRST_DT
                FROM ORDERS o
               GROUP BY
                     o.CUST_ID
          )
          SELECT
                 TO_CHAR(f.FIRST_DT, 'YYYY-MM') AS YM
               , COUNT(*) AS NEW_CUST
               , SUM(COUNT(*)) OVER (ORDER BY TO_CHAR(f.FIRST_DT, 'YYYY-MM')) AS TOTAL_CUST
            FROM FIRST_BUY f
           GROUP BY
                 TO_CHAR(f.FIRST_DT, 'YYYY-MM')
           ORDER BY
                 YM"""),
      ex(RUNNING, "빈 날은 0 으로 채운 7일 이동 평균", "최근 60일 날짜를 먼저 만들고 주문 금액을 붙인 뒤(없는 날 0), 오늘 포함 7일 평균을 냅니다. 빈 날을 안 채우면 7줄이 7일보다 길어집니다.",
          """
          WITH DAYS AS (
              SELECT
                     TRUNC(SYSDATE) - LEVEL + 1 AS DT
                FROM DUAL
             CONNECT BY LEVEL <= 60
          )
          , DAILY AS (
              SELECT
                     d.DT
                   , NVL(SUM(o.AMOUNT), 0) AS AMT
                FROM DAYS d
                   , ORDERS o
               WHERE o.ORDER_DT(+) >= d.DT
                 AND o.ORDER_DT(+) < d.DT + 1
               GROUP BY
                     d.DT
          )
          SELECT
                 y.DT
               , y.AMT
               , ROUND(AVG(y.AMT) OVER (ORDER BY y.DT ROWS BETWEEN 6 PRECEDING AND CURRENT ROW)) AS AVG_7D
            FROM DAILY y
           ORDER BY
                 y.DT""",
          """
          WITH DAYS AS (
              SELECT
                     CAST(g AS DATE) AS DT
                FROM GENERATE_SERIES(CURRENT_DATE - 59, CURRENT_DATE, INTERVAL '1 day') g
          )
          , DAILY AS (
              SELECT
                     d.DT
                   , COALESCE(SUM(o.AMOUNT), 0) AS AMT
                FROM DAYS d
                LEFT JOIN ORDERS o
                  ON o.ORDER_DT >= d.DT
                 AND o.ORDER_DT < d.DT + 1
               GROUP BY
                     d.DT
          )
          SELECT
                 y.DT
               , y.AMT
               , ROUND(AVG(y.AMT) OVER (ORDER BY y.DT ROWS BETWEEN 6 PRECEDING AND CURRENT ROW)) AS AVG_7D
            FROM DAILY y
           ORDER BY
                 y.DT"""),
      same(RUNNING, "지금까지 최고 기록과 기록 깬 달", "달마다 매출과 그때까지 가장 높았던 매출. 앞선 최고보다 높으면 「새 기록」.",
          """
          WITH MONTHLY AS (
              SELECT
                     TO_CHAR(o.ORDER_DT, 'YYYY-MM') AS YM
                   , SUM(o.AMOUNT) AS AMT
                FROM ORDERS o
               GROUP BY
                     TO_CHAR(o.ORDER_DT, 'YYYY-MM')
          )
          SELECT
                 m.YM
               , m.AMT
               , MAX(m.AMT) OVER (ORDER BY m.YM ROWS UNBOUNDED PRECEDING) AS BEST_SO_FAR
               , CASE WHEN m.AMT > MAX(m.AMT) OVER (ORDER BY m.YM ROWS BETWEEN UNBOUNDED PRECEDING AND 1 PRECEDING) THEN '새 기록' END AS NEW_RECORD
            FROM MONTHLY m
           ORDER BY
                 m.YM"""),
      same(RUNNING, "최고점에서 얼마나 떨어졌나 (하락폭 %)", "달마다 그때까지의 최고 매출과 견줘 몇 % 아래인지. 0 이면 최고점입니다.",
          """
          WITH MONTHLY AS (
              SELECT
                     TO_CHAR(o.ORDER_DT, 'YYYY-MM') AS YM
                   , SUM(o.AMOUNT) AS AMT
                FROM ORDERS o
               GROUP BY
                     TO_CHAR(o.ORDER_DT, 'YYYY-MM')
          )
          SELECT
                 m.YM
               , m.AMT
               , MAX(m.AMT) OVER (ORDER BY m.YM ROWS UNBOUNDED PRECEDING) AS PEAK
               , ROUND((MAX(m.AMT) OVER (ORDER BY m.YM ROWS UNBOUNDED PRECEDING) - m.AMT) * 100
                      / MAX(m.AMT) OVER (ORDER BY m.YM ROWS UNBOUNDED PRECEDING), 1) AS DROP_PCT
            FROM MONTHLY m
           ORDER BY
                 m.YM"""),
      ex(RUNNING, "최근 7일 흔들림 (이동 표준편차)", "날마다 금액과 앞 6일 포함 7일의 평균 · 표준편차(STDDEV_SAMP). 표준편차가 크면 날마다 들쭉날쭉합니다. 주문 있는 날만 셉니다.",
          """
          WITH DAILY AS (
              SELECT
                     TRUNC(o.ORDER_DT) AS DT
                   , SUM(o.AMOUNT) AS AMT
                FROM ORDERS o
               WHERE o.ORDER_DT >= TRUNC(SYSDATE) - 90
               GROUP BY
                     TRUNC(o.ORDER_DT)
          )
          SELECT
                 y.DT
               , y.AMT
               , ROUND(AVG(y.AMT) OVER (ORDER BY y.DT ROWS BETWEEN 6 PRECEDING AND CURRENT ROW)) AS AVG_7
               , ROUND(STDDEV_SAMP(y.AMT) OVER (ORDER BY y.DT ROWS BETWEEN 6 PRECEDING AND CURRENT ROW)) AS SD_7
            FROM DAILY y
           ORDER BY
                 y.DT""",
          """
          WITH DAILY AS (
              SELECT
                     o.ORDER_DT AS DT
                   , SUM(o.AMOUNT) AS AMT
                FROM ORDERS o
               WHERE o.ORDER_DT >= CURRENT_DATE - 90
               GROUP BY
                     o.ORDER_DT
          )
          SELECT
                 y.DT
               , y.AMT
               , ROUND(AVG(y.AMT) OVER (ORDER BY y.DT ROWS BETWEEN 6 PRECEDING AND CURRENT ROW)) AS AVG_7
               , ROUND(STDDEV_SAMP(y.AMT) OVER (ORDER BY y.DT ROWS BETWEEN 6 PRECEDING AND CURRENT ROW)) AS SD_7
            FROM DAILY y
           ORDER BY
                 y.DT"""),
      ex(RUNNING, "앞뒤 3일을 함께 본 가운데 이동 평균", "그날을 가운데 두고 앞 3일 · 뒤 3일까지 7일 평균. 뒤처지지 않는 매끈한 선이라 지난 추세를 볼 때 씁니다. 끝 3일은 뒤 날이 모자라 덜 매끈합니다.",
          """
          WITH DAILY AS (
              SELECT
                     TRUNC(o.ORDER_DT) AS DT
                   , SUM(o.AMOUNT) AS AMT
                FROM ORDERS o
               WHERE o.ORDER_DT >= TRUNC(SYSDATE) - 90
               GROUP BY
                     TRUNC(o.ORDER_DT)
          )
          SELECT
                 y.DT
               , y.AMT
               , ROUND(AVG(y.AMT) OVER (ORDER BY y.DT ROWS BETWEEN 3 PRECEDING AND 3 FOLLOWING)) AS CENTER_AVG_7
            FROM DAILY y
           ORDER BY
                 y.DT""",
          """
          WITH DAILY AS (
              SELECT
                     o.ORDER_DT AS DT
                   , SUM(o.AMOUNT) AS AMT
                FROM ORDERS o
               WHERE o.ORDER_DT >= CURRENT_DATE - 90
               GROUP BY
                     o.ORDER_DT
          )
          SELECT
                 y.DT
               , y.AMT
               , ROUND(AVG(y.AMT) OVER (ORDER BY y.DT ROWS BETWEEN 3 PRECEDING AND 3 FOLLOWING)) AS CENTER_AVG_7
            FROM DAILY y
           ORDER BY
                 y.DT"""),
      ex(RUNNING, "올해 누적 건수가 목표(예: 1,000건)를 넘은 날", "1월 1일부터 날마다 쌓은 건수가 목표에 처음 닿은 날. 목표는 실행할 때 넣습니다. 아직 못 넘었으면 빈 줄입니다.",
          """
          WITH DAILY AS (
              SELECT
                     TRUNC(o.ORDER_DT) AS DT
                   , COUNT(*) AS CNT
                FROM ORDERS o
               WHERE o.ORDER_DT >= TRUNC(SYSDATE, 'YYYY')
               GROUP BY
                     TRUNC(o.ORDER_DT)
          )
          , RUNNING AS (
              SELECT
                     y.DT
                   , SUM(y.CNT) OVER (ORDER BY y.DT) AS RUN_CNT
                FROM DAILY y
          )
          SELECT
                 MIN(r.DT) AS REACHED_DT
            FROM RUNNING r
           WHERE r.RUN_CNT >= :goal""",
          """
          WITH DAILY AS (
              SELECT
                     o.ORDER_DT AS DT
                   , COUNT(*) AS CNT
                FROM ORDERS o
               WHERE o.ORDER_DT >= DATE_TRUNC('YEAR', CURRENT_DATE)
               GROUP BY
                     o.ORDER_DT
          )
          , RUNNING AS (
              SELECT
                     y.DT
                   , SUM(y.CNT) OVER (ORDER BY y.DT) AS RUN_CNT
                FROM DAILY y
          )
          SELECT
                 MIN(r.DT) AS REACHED_DT
            FROM RUNNING r
           WHERE r.RUN_CNT >= CAST(:goal AS INTEGER)"""),
      ex(RUNNING, "달 안에서만 쌓는 누적 (달 바뀌면 0 부터)", "날마다 금액과, 그달 1일부터 그날까지 쌓인 금액. 달이 바뀌면 다시 0 부터 셉니다(PARTITION BY 달).",
          """
          WITH DAILY AS (
              SELECT
                     TRUNC(o.ORDER_DT) AS DT
                   , SUM(o.AMOUNT) AS AMT
                FROM ORDERS o
               WHERE o.ORDER_DT >= ADD_MONTHS(TRUNC(SYSDATE, 'MM'), -2)
               GROUP BY
                     TRUNC(o.ORDER_DT)
          )
          SELECT
                 y.DT
               , y.AMT
               , SUM(y.AMT) OVER (PARTITION BY TRUNC(y.DT, 'MM') ORDER BY y.DT) AS MTD_AMT
            FROM DAILY y
           ORDER BY
                 y.DT""",
          """
          WITH DAILY AS (
              SELECT
                     o.ORDER_DT AS DT
                   , SUM(o.AMOUNT) AS AMT
                FROM ORDERS o
               WHERE o.ORDER_DT >= DATE_TRUNC('MONTH', CURRENT_DATE) - INTERVAL '2 months'
               GROUP BY
                     o.ORDER_DT
          )
          SELECT
                 y.DT
               , y.AMT
               , SUM(y.AMT) OVER (PARTITION BY DATE_TRUNC('MONTH', y.DT) ORDER BY y.DT) AS MTD_AMT
            FROM DAILY y
           ORDER BY
                 y.DT"""),
      same(RUNNING, "고객마다 누적 금액이 100만 원을 넘은 날", "고객 주문을 날짜 순으로 쌓아 100만 원에 처음 닿은 날(등급 올릴 날). 같은 날 주문이 여럿이면 주문 번호 순으로 쌓습니다.",
          """
          WITH RUNNING AS (
              SELECT
                     o.CUST_ID
                   , o.ORDER_DT
                   , SUM(o.AMOUNT) OVER (PARTITION BY o.CUST_ID ORDER BY o.ORDER_DT, o.ORDER_ID) AS RUN_AMT
                FROM ORDERS o
               WHERE o.STATUS = 'DONE'
          )
          SELECT
                 r.CUST_ID
               , MIN(r.ORDER_DT) AS REACHED_DT
            FROM RUNNING r
           WHERE r.RUN_AMT >= 1000000
           GROUP BY
                 r.CUST_ID
           ORDER BY
                 REACHED_DT"""),
      ex(GROWTH, "최근 12주 주별 합계와 전주 대비", "주마다 금액과 바로 앞 주 대비 증감 · 증감률(%). 앞 주가 0 이면 증감률은 비웁니다.",
          """
          WITH WEEKLY AS (
              SELECT
                     TRUNC(o.ORDER_DT, 'IW') AS WEEK_START
                   , SUM(o.AMOUNT) AS AMT
                FROM ORDERS o
               WHERE o.ORDER_DT >= TRUNC(SYSDATE, 'IW') - 7 * 12
               GROUP BY
                     TRUNC(o.ORDER_DT, 'IW')
          )
          SELECT
                 w.WEEK_START
               , w.AMT
               , LAG(w.AMT) OVER (ORDER BY w.WEEK_START) AS PREV_AMT
               , w.AMT - LAG(w.AMT) OVER (ORDER BY w.WEEK_START) AS DIFF
               , ROUND((w.AMT - LAG(w.AMT) OVER (ORDER BY w.WEEK_START)) * 100 / NULLIF(LAG(w.AMT) OVER (ORDER BY w.WEEK_START), 0), 1) AS RATE
            FROM WEEKLY w
           ORDER BY
                 w.WEEK_START""",
          """
          WITH WEEKLY AS (
              SELECT
                     CAST(DATE_TRUNC('WEEK', o.ORDER_DT) AS DATE) AS WEEK_START
                   , SUM(o.AMOUNT) AS AMT
                FROM ORDERS o
               WHERE o.ORDER_DT >= CAST(DATE_TRUNC('WEEK', CURRENT_DATE) AS DATE) - 7 * 12
               GROUP BY
                     CAST(DATE_TRUNC('WEEK', o.ORDER_DT) AS DATE)
          )
          SELECT
                 w.WEEK_START
               , w.AMT
               , LAG(w.AMT) OVER (ORDER BY w.WEEK_START) AS PREV_AMT
               , w.AMT - LAG(w.AMT) OVER (ORDER BY w.WEEK_START) AS DIFF
               , ROUND((w.AMT - LAG(w.AMT) OVER (ORDER BY w.WEEK_START)) * 100 / NULLIF(LAG(w.AMT) OVER (ORDER BY w.WEEK_START), 0), 1) AS RATE
            FROM WEEKLY w
           ORDER BY
                 w.WEEK_START"""),
      same(GROWTH, "첫 달을 100 으로 놓은 지수", "첫 달 매출을 100 으로 보고 달마다 몇인지. 120 이면 첫 달보다 20% 큽니다. 크기가 다른 지표 둘을 한 그래프에 견줄 때 씁니다.",
          """
          WITH MONTHLY AS (
              SELECT
                     TO_CHAR(o.ORDER_DT, 'YYYY-MM') AS YM
                   , SUM(o.AMOUNT) AS AMT
                FROM ORDERS o
               GROUP BY
                     TO_CHAR(o.ORDER_DT, 'YYYY-MM')
          )
          SELECT
                 m.YM
               , m.AMT
               , ROUND(m.AMT * 100 / FIRST_VALUE(m.AMT) OVER (ORDER BY m.YM), 1) AS IDX
            FROM MONTHLY m
           ORDER BY
                 m.YM"""),
      ex(GROWTH, "연평균 성장률 (CAGR)", "다 끝난 해 중 첫 해와 마지막 해 매출로 해마다 평균 몇 %씩 컸는지. 예: 3년에 100 → 133 이면 연 10%.",
          """
          WITH YEARLY AS (
              SELECT
                     EXTRACT(YEAR FROM o.ORDER_DT) AS YY
                   , SUM(o.AMOUNT) AS AMT
                FROM ORDERS o
               WHERE o.ORDER_DT < TRUNC(SYSDATE, 'YYYY')
               GROUP BY
                     EXTRACT(YEAR FROM o.ORDER_DT)
          )
          , ENDS AS (
              SELECT
                     MIN(y.YY) AS FIRST_YY
                   , MAX(y.YY) AS LAST_YY
                FROM YEARLY y
          )
          SELECT
                 e.FIRST_YY
               , e.LAST_YY
               , f.AMT AS FIRST_AMT
               , l.AMT AS LAST_AMT
               , ROUND((POWER(l.AMT / f.AMT, 1 / NULLIF(e.LAST_YY - e.FIRST_YY, 0)) - 1) * 100, 1) AS CAGR_PCT
            FROM ENDS e
               , YEARLY f
               , YEARLY l
           WHERE f.YY = e.FIRST_YY
             AND l.YY = e.LAST_YY""",
          """
          WITH YEARLY AS (
              SELECT
                     EXTRACT(YEAR FROM o.ORDER_DT) AS YY
                   , SUM(o.AMOUNT) AS AMT
                FROM ORDERS o
               WHERE o.ORDER_DT < DATE_TRUNC('YEAR', CURRENT_DATE)
               GROUP BY
                     EXTRACT(YEAR FROM o.ORDER_DT)
          )
          , ENDS AS (
              SELECT
                     MIN(y.YY) AS FIRST_YY
                   , MAX(y.YY) AS LAST_YY
                FROM YEARLY y
          )
          SELECT
                 e.FIRST_YY
               , e.LAST_YY
               , f.AMT AS FIRST_AMT
               , l.AMT AS LAST_AMT
               , ROUND((POWER(l.AMT / f.AMT, 1.0 / NULLIF(e.LAST_YY - e.FIRST_YY, 0)) - 1) * 100, 1) AS CAGR_PCT
            FROM ENDS e
               , YEARLY f
               , YEARLY l
           WHERE f.YY = e.FIRST_YY
             AND l.YY = e.LAST_YY"""),
      ex(GROWTH, "등급별 올해 · 작년 같은 기간과 증가 기여도", "고객 등급마다 올해 1월 1일 ~ 오늘, 작년 같은 기간 매출과 증감. 기여도는 전체 증감 중 그 등급 몫(%)입니다. 예: 전체 +100 중 VIP +60 이면 60%.",
          """
          WITH BY_GRADE AS (
              SELECT
                     c.GRADE
                   , SUM(CASE WHEN o.ORDER_DT >= TRUNC(SYSDATE, 'YYYY') THEN o.AMOUNT ELSE 0 END) AS THIS_YTD
                   , SUM(CASE WHEN o.ORDER_DT < TRUNC(SYSDATE, 'YYYY') THEN o.AMOUNT ELSE 0 END) AS LAST_YTD
                FROM ORDERS o
                   , CUSTOMER c
               WHERE o.CUST_ID = c.CUST_ID
                 AND ((o.ORDER_DT >= TRUNC(SYSDATE, 'YYYY') AND o.ORDER_DT < TRUNC(SYSDATE) + 1)
                   OR (o.ORDER_DT >= ADD_MONTHS(TRUNC(SYSDATE, 'YYYY'), -12) AND o.ORDER_DT < ADD_MONTHS(TRUNC(SYSDATE), -12) + 1))
               GROUP BY
                     c.GRADE
          )
          SELECT
                 g.GRADE
               , g.THIS_YTD
               , g.LAST_YTD
               , g.THIS_YTD - g.LAST_YTD AS DIFF
               , ROUND((g.THIS_YTD - g.LAST_YTD) * 100 / NULLIF(SUM(g.THIS_YTD - g.LAST_YTD) OVER (), 0), 1) AS CONTRIB_PCT
            FROM BY_GRADE g
           ORDER BY
                 DIFF DESC""",
          """
          WITH BY_GRADE AS (
              SELECT
                     c.GRADE
                   , SUM(CASE WHEN o.ORDER_DT >= DATE_TRUNC('YEAR', CURRENT_DATE) THEN o.AMOUNT ELSE 0 END) AS THIS_YTD
                   , SUM(CASE WHEN o.ORDER_DT < DATE_TRUNC('YEAR', CURRENT_DATE) THEN o.AMOUNT ELSE 0 END) AS LAST_YTD
                FROM ORDERS o
                   , CUSTOMER c
               WHERE o.CUST_ID = c.CUST_ID
                 AND ((o.ORDER_DT >= DATE_TRUNC('YEAR', CURRENT_DATE) AND o.ORDER_DT < CURRENT_DATE + 1)
                   OR (o.ORDER_DT >= DATE_TRUNC('YEAR', CURRENT_DATE) - INTERVAL '1 year' AND o.ORDER_DT < CAST(CURRENT_DATE - INTERVAL '1 year' AS DATE) + 1))
               GROUP BY
                     c.GRADE
          )
          SELECT
                 g.GRADE
               , g.THIS_YTD
               , g.LAST_YTD
               , g.THIS_YTD - g.LAST_YTD AS DIFF
               , ROUND((g.THIS_YTD - g.LAST_YTD) * 100 / NULLIF(SUM(g.THIS_YTD - g.LAST_YTD) OVER (), 0), 1) AS CONTRIB_PCT
            FROM BY_GRADE g
           ORDER BY
                 DIFF DESC"""),
      same(GROWTH, "분기별 전년 같은 분기 대비", "분기마다 매출과 4분기 앞(작년 같은 분기) 대비 증감률. 중간에 빈 분기가 없어야 맞습니다.",
          """
          WITH QUARTERLY AS (
              SELECT
                     EXTRACT(YEAR FROM o.ORDER_DT) AS YY
                   , FLOOR((EXTRACT(MONTH FROM o.ORDER_DT) - 1) / 3) + 1 AS QQ
                   , SUM(o.AMOUNT) AS AMT
                FROM ORDERS o
               GROUP BY
                     EXTRACT(YEAR FROM o.ORDER_DT)
                   , FLOOR((EXTRACT(MONTH FROM o.ORDER_DT) - 1) / 3) + 1
          )
          SELECT
                 q.YY
               , q.QQ
               , q.AMT
               , LAG(q.AMT, 4) OVER (ORDER BY q.YY, q.QQ) AS LAST_YEAR_AMT
               , ROUND((q.AMT - LAG(q.AMT, 4) OVER (ORDER BY q.YY, q.QQ)) * 100 / NULLIF(LAG(q.AMT, 4) OVER (ORDER BY q.YY, q.QQ), 0), 1) AS YOY_PCT
            FROM QUARTERLY q
           ORDER BY
                 q.YY
               , q.QQ"""),
      same(GROWTH, "달마다 평균보다 얼마나 위 · 아래", "달마다 매출과 전체 기간 달 평균, 평균과의 차이 · 몇 %. 표 · 그래프에 기준선을 그을 때 씁니다.",
          """
          WITH MONTHLY AS (
              SELECT
                     TO_CHAR(o.ORDER_DT, 'YYYY-MM') AS YM
                   , SUM(o.AMOUNT) AS AMT
                FROM ORDERS o
               GROUP BY
                     TO_CHAR(o.ORDER_DT, 'YYYY-MM')
          )
          SELECT
                 m.YM
               , m.AMT
               , ROUND(AVG(m.AMT) OVER ()) AS AVG_AMT
               , m.AMT - ROUND(AVG(m.AMT) OVER ()) AS DIFF
               , ROUND((m.AMT - AVG(m.AMT) OVER ()) * 100 / AVG(m.AMT) OVER (), 1) AS DIFF_PCT
            FROM MONTHLY m
           ORDER BY
                 m.YM"""),
      same(GROWTH, "몇 달째 연속으로 오르는지", "달마다 매출이 앞 달보다 컸으면 연속 오름 달 수를 하나씩 늘리고, 줄면 0 으로 되돌립니다.",
          """
          WITH MONTHLY AS (
              SELECT
                     TO_CHAR(o.ORDER_DT, 'YYYY-MM') AS YM
                   , SUM(o.AMOUNT) AS AMT
                FROM ORDERS o
               GROUP BY
                     TO_CHAR(o.ORDER_DT, 'YYYY-MM')
          )
          , FLAGGED AS (
              SELECT
                     m.YM
                   , m.AMT
                   , CASE WHEN m.AMT > LAG(m.AMT) OVER (ORDER BY m.YM) THEN 1 ELSE 0 END AS UP
                FROM MONTHLY m
          )
          , GROUPED AS (
              SELECT
                     f.YM
                   , f.AMT
                   , f.UP
                   , SUM(1 - f.UP) OVER (ORDER BY f.YM) AS GRP
                FROM FLAGGED f
          )
          SELECT
                 g.YM
               , g.AMT
               , ROW_NUMBER() OVER (PARTITION BY g.GRP ORDER BY g.YM) - 1 AS UP_STREAK
            FROM GROUPED g
           ORDER BY
                 g.YM"""),
      ex(GROWTH, "매출 증감을 건수 탓 · 객단가 탓으로 나누기", "이번 달과 지난달 매출 차이를 「주문 수가 바뀐 몫」과 「주문당 금액이 바뀐 몫」으로 나눕니다. 둘을 더하면 전체 차이입니다.",
          """
          WITH TWO AS (
              SELECT
                     SUM(CASE WHEN o.ORDER_DT >= TRUNC(SYSDATE, 'MM') THEN 1 ELSE 0 END) AS CNT1
                   , SUM(CASE WHEN o.ORDER_DT >= TRUNC(SYSDATE, 'MM') THEN o.AMOUNT ELSE 0 END) AS AMT1
                   , SUM(CASE WHEN o.ORDER_DT < TRUNC(SYSDATE, 'MM') THEN 1 ELSE 0 END) AS CNT0
                   , SUM(CASE WHEN o.ORDER_DT < TRUNC(SYSDATE, 'MM') THEN o.AMOUNT ELSE 0 END) AS AMT0
                FROM ORDERS o
               WHERE o.ORDER_DT >= ADD_MONTHS(TRUNC(SYSDATE, 'MM'), -1)
                 AND o.ORDER_DT < ADD_MONTHS(TRUNC(SYSDATE, 'MM'), 1)
          )
          SELECT
                 t.AMT1 - t.AMT0 AS TOTAL_DIFF
               , ROUND((t.CNT1 - t.CNT0) * t.AMT0 / NULLIF(t.CNT0, 0)) AS BY_COUNT
               , ROUND((t.AMT1 / NULLIF(t.CNT1, 0) - t.AMT0 / NULLIF(t.CNT0, 0)) * t.CNT1) AS BY_PRICE
            FROM TWO t""",
          """
          WITH TWO AS (
              SELECT
                     SUM(CASE WHEN o.ORDER_DT >= DATE_TRUNC('MONTH', CURRENT_DATE) THEN 1 ELSE 0 END) AS CNT1
                   , SUM(CASE WHEN o.ORDER_DT >= DATE_TRUNC('MONTH', CURRENT_DATE) THEN o.AMOUNT ELSE 0 END) AS AMT1
                   , SUM(CASE WHEN o.ORDER_DT < DATE_TRUNC('MONTH', CURRENT_DATE) THEN 1 ELSE 0 END) AS CNT0
                   , SUM(CASE WHEN o.ORDER_DT < DATE_TRUNC('MONTH', CURRENT_DATE) THEN o.AMOUNT ELSE 0 END) AS AMT0
                FROM ORDERS o
               WHERE o.ORDER_DT >= DATE_TRUNC('MONTH', CURRENT_DATE) - INTERVAL '1 month'
                 AND o.ORDER_DT < DATE_TRUNC('MONTH', CURRENT_DATE) + INTERVAL '1 month'
          )
          SELECT
                 t.AMT1 - t.AMT0 AS TOTAL_DIFF
               , ROUND((t.CNT1 - t.CNT0) * t.AMT0 / NULLIF(t.CNT0, 0)) AS BY_COUNT
               , ROUND((t.AMT1 / NULLIF(t.CNT1, 0) - t.AMT0 / NULLIF(t.CNT0, 0)) * t.CNT1) AS BY_PRICE
            FROM TWO t"""),
      ex(GROWTH, "지난달보다 많이 는 고객 · 많이 준 고객 TOP 10", "고객마다 이번 달 · 지난달 금액 차이로 늘어난 위 10명과 줄어든 위 10명을 한 번에. 한 달만 산 고객은 다른 달을 0 으로 봅니다.",
          """
          WITH TWO AS (
              SELECT
                     o.CUST_ID
                   , SUM(CASE WHEN o.ORDER_DT >= TRUNC(SYSDATE, 'MM') THEN o.AMOUNT ELSE 0 END)
                   - SUM(CASE WHEN o.ORDER_DT < TRUNC(SYSDATE, 'MM') THEN o.AMOUNT ELSE 0 END) AS DIFF
                FROM ORDERS o
               WHERE o.ORDER_DT >= ADD_MONTHS(TRUNC(SYSDATE, 'MM'), -1)
                 AND o.ORDER_DT < ADD_MONTHS(TRUNC(SYSDATE, 'MM'), 1)
               GROUP BY
                     o.CUST_ID
          )
          , RANKED AS (
              SELECT
                     t.CUST_ID
                   , t.DIFF
                   , ROW_NUMBER() OVER (ORDER BY t.DIFF DESC, t.CUST_ID) AS UP_RN
                   , ROW_NUMBER() OVER (ORDER BY t.DIFF, t.CUST_ID) AS DOWN_RN
                FROM TWO t
          )
          SELECT
                 CASE WHEN r.UP_RN <= 10 THEN '늘어남' ELSE '줄어듦' END AS KIND
               , r.CUST_ID
               , r.DIFF
            FROM RANKED r
           WHERE (r.UP_RN <= 10 AND r.DIFF > 0)
              OR (r.DOWN_RN <= 10 AND r.DIFF < 0)
           ORDER BY
                 r.DIFF DESC""",
          """
          WITH TWO AS (
              SELECT
                     o.CUST_ID
                   , SUM(CASE WHEN o.ORDER_DT >= DATE_TRUNC('MONTH', CURRENT_DATE) THEN o.AMOUNT ELSE 0 END)
                   - SUM(CASE WHEN o.ORDER_DT < DATE_TRUNC('MONTH', CURRENT_DATE) THEN o.AMOUNT ELSE 0 END) AS DIFF
                FROM ORDERS o
               WHERE o.ORDER_DT >= DATE_TRUNC('MONTH', CURRENT_DATE) - INTERVAL '1 month'
                 AND o.ORDER_DT < DATE_TRUNC('MONTH', CURRENT_DATE) + INTERVAL '1 month'
               GROUP BY
                     o.CUST_ID
          )
          , RANKED AS (
              SELECT
                     t.CUST_ID
                   , t.DIFF
                   , ROW_NUMBER() OVER (ORDER BY t.DIFF DESC, t.CUST_ID) AS UP_RN
                   , ROW_NUMBER() OVER (ORDER BY t.DIFF, t.CUST_ID) AS DOWN_RN
                FROM TWO t
          )
          SELECT
                 CASE WHEN r.UP_RN <= 10 THEN '늘어남' ELSE '줄어듦' END AS KIND
               , r.CUST_ID
               , r.DIFF
            FROM RANKED r
           WHERE (r.UP_RN <= 10 AND r.DIFF > 0)
              OR (r.DOWN_RN <= 10 AND r.DIFF < 0)
           ORDER BY
                 r.DIFF DESC"""),
      ex(RANK, "가장 적게 산 하위 10% 고객", "끝난 주문(DONE) 금액이 적은 쪽 10% 고객. CUME_DIST 는 「나보다 작거나 같은 고객 비율」입니다.",
          """
          WITH BY_CUST AS (
              SELECT
                     o.CUST_ID
                   , SUM(o.AMOUNT) AS AMT
                FROM ORDERS o
               WHERE o.STATUS = 'DONE'
               GROUP BY
                     o.CUST_ID
          )
          , DIST AS (
              SELECT
                     b.CUST_ID
                   , b.AMT
                   , CUME_DIST() OVER (ORDER BY b.AMT) AS CD
                FROM BY_CUST b
          )
          SELECT
                 d.CUST_ID
               , d.AMT
               , ROUND(d.CD * 100, 1) AS BOTTOM_PCT
            FROM DIST d
           WHERE d.CD <= 0.1
           ORDER BY
                 d.AMT""",
          """
          WITH BY_CUST AS (
              SELECT
                     o.CUST_ID
                   , SUM(o.AMOUNT) AS AMT
                FROM ORDERS o
               WHERE o.STATUS = 'DONE'
               GROUP BY
                     o.CUST_ID
          )
          , DIST AS (
              SELECT
                     b.CUST_ID
                   , b.AMT
                   , CUME_DIST() OVER (ORDER BY b.AMT) AS CD
                FROM BY_CUST b
          )
          SELECT
                 d.CUST_ID
               , d.AMT
               , ROUND(CAST(d.CD AS NUMERIC) * 100, 1) AS BOTTOM_PCT
            FROM DIST d
           WHERE d.CD <= 0.1
           ORDER BY
                 d.AMT"""),
same(RANK, "그룹마다 위 20% 만 (등급별 상위 고객)", "고객 등급마다 금액 순위 위 20% 인 고객. PERCENT_RANK 는 1등이 0, 꼴찌가 1 입니다.",
          """
          WITH BY_CUST AS (
              SELECT
                     c.GRADE
                   , o.CUST_ID
                   , SUM(o.AMOUNT) AS AMT
                FROM ORDERS o
                   , CUSTOMER c
               WHERE o.CUST_ID = c.CUST_ID
               GROUP BY
                     c.GRADE
                   , o.CUST_ID
          )
          , RANKED AS (
              SELECT
                     b.GRADE
                   , b.CUST_ID
                   , b.AMT
                   , PERCENT_RANK() OVER (PARTITION BY b.GRADE ORDER BY b.AMT DESC) AS PR
                FROM BY_CUST b
          )
          SELECT
                 r.GRADE
               , r.CUST_ID
               , r.AMT
            FROM RANKED r
           WHERE r.PR <= 0.2
           ORDER BY
                 r.GRADE
               , r.AMT DESC"""),
      same(RANK, "바로 위 순위와 차이 (얼마 더 팔면 한 단계 오르나)", "고객 순위와 바로 위 고객과의 금액 차이. 1등은 비웁니다.",
          """
          WITH BY_CUST AS (
              SELECT
                     o.CUST_ID
                   , SUM(o.AMOUNT) AS AMT
                FROM ORDERS o
               GROUP BY
                     o.CUST_ID
          )
          SELECT
                 RANK() OVER (ORDER BY b.AMT DESC) AS RNK
               , b.CUST_ID
               , b.AMT
               , LAG(b.AMT) OVER (ORDER BY b.AMT DESC, b.CUST_ID) - b.AMT AS GAP_TO_UPPER
            FROM BY_CUST b
           ORDER BY
                 RNK
               , b.CUST_ID"""),
      ex(RANK, "여러 지표를 합친 종합 순위", "금액 · 주문 수 · 최근 주문일 순위를 더해 작을수록 위. 지표마다 단위가 달라도 순위끼리라 공정하게 더할 수 있습니다.",
          """
          WITH BY_CUST AS (
              SELECT
                     o.CUST_ID
                   , SUM(o.AMOUNT) AS AMT
                   , COUNT(*) AS CNT
                   , MAX(o.ORDER_DT) AS LAST_DT
                FROM ORDERS o
               GROUP BY
                     o.CUST_ID
          )
          , RANKED AS (
              SELECT
                     b.CUST_ID
                   , b.AMT
                   , b.CNT
                   , b.LAST_DT
                   , RANK() OVER (ORDER BY b.AMT DESC) AS R_AMT
                   , RANK() OVER (ORDER BY b.CNT DESC) AS R_CNT
                   , RANK() OVER (ORDER BY b.LAST_DT DESC) AS R_RECENT
                FROM BY_CUST b
          )
          SELECT
                 RANK() OVER (ORDER BY r.R_AMT + r.R_CNT + r.R_RECENT) AS TOTAL_RANK
               , r.CUST_ID
               , r.AMT
               , r.CNT
               , r.LAST_DT
               , r.R_AMT + r.R_CNT + r.R_RECENT AS SCORE
            FROM RANKED r
           ORDER BY
                 TOTAL_RANK
               , r.CUST_ID
           FETCH FIRST 20 ROWS ONLY""",
          """
          WITH BY_CUST AS (
              SELECT
                     o.CUST_ID
                   , SUM(o.AMOUNT) AS AMT
                   , COUNT(*) AS CNT
                   , MAX(o.ORDER_DT) AS LAST_DT
                FROM ORDERS o
               GROUP BY
                     o.CUST_ID
          )
          , RANKED AS (
              SELECT
                     b.CUST_ID
                   , b.AMT
                   , b.CNT
                   , b.LAST_DT
                   , RANK() OVER (ORDER BY b.AMT DESC) AS R_AMT
                   , RANK() OVER (ORDER BY b.CNT DESC) AS R_CNT
                   , RANK() OVER (ORDER BY b.LAST_DT DESC) AS R_RECENT
                FROM BY_CUST b
          )
          SELECT
                 RANK() OVER (ORDER BY r.R_AMT + r.R_CNT + r.R_RECENT) AS TOTAL_RANK
               , r.CUST_ID
               , r.AMT
               , r.CNT
               , r.LAST_DT
               , r.R_AMT + r.R_CNT + r.R_RECENT AS SCORE
            FROM RANKED r
           ORDER BY
                 TOTAL_RANK
               , r.CUST_ID
           LIMIT 20"""),
      same(RANK, "달마다 1등 고객과 그달 매출 중 비중", "달마다 가장 많이 산 고객 한 명과, 그 고객이 그달 매출의 몇 %인지. 동점이면 고객 번호가 작은 쪽.",
          """
          WITH MONTHLY AS (
              SELECT
                     TO_CHAR(o.ORDER_DT, 'YYYY-MM') AS YM
                   , o.CUST_ID
                   , SUM(o.AMOUNT) AS AMT
                FROM ORDERS o
               GROUP BY
                     TO_CHAR(o.ORDER_DT, 'YYYY-MM')
                   , o.CUST_ID
          )
          , RANKED AS (
              SELECT
                     m.YM
                   , m.CUST_ID
                   , m.AMT
                   , ROW_NUMBER() OVER (PARTITION BY m.YM ORDER BY m.AMT DESC, m.CUST_ID) AS RN
                   , SUM(m.AMT) OVER (PARTITION BY m.YM) AS MONTH_AMT
                FROM MONTHLY m
          )
          SELECT
                 r.YM
               , r.CUST_ID AS TOP_CUST
               , r.AMT
               , ROUND(r.AMT * 100 / r.MONTH_AMT, 1) AS SHARE_PCT
            FROM RANKED r
           WHERE r.RN = 1
           ORDER BY
                 r.YM"""),
      same(RANK, "순위 구간별 매출 (1~10위 · 11~50위 · 나머지)", "고객을 순위로 세 무리로 나눠 무리마다 고객 수 · 매출 · 비중. 위 몇 명이 얼마나 차지하는지 한눈에 봅니다.",
          """
          WITH RANKED AS (
              SELECT
                     o.CUST_ID
                   , SUM(o.AMOUNT) AS AMT
                   , ROW_NUMBER() OVER (ORDER BY SUM(o.AMOUNT) DESC, o.CUST_ID) AS RN
                FROM ORDERS o
               GROUP BY
                     o.CUST_ID
          )
          SELECT
                 CASE WHEN r.RN <= 10 THEN '1) 1~10위' WHEN r.RN <= 50 THEN '2) 11~50위' ELSE '3) 나머지' END AS RANK_BAND
               , COUNT(*) AS CUST_CNT
               , SUM(r.AMT) AS AMT
               , ROUND(SUM(r.AMT) * 100 / SUM(SUM(r.AMT)) OVER (), 1) AS SHARE_PCT
            FROM RANKED r
           GROUP BY
                 CASE WHEN r.RN <= 10 THEN '1) 1~10위' WHEN r.RN <= 50 THEN '2) 11~50위' ELSE '3) 나머지' END
           ORDER BY
                 RANK_BAND"""),
      same(SHARE, "그룹 안 구성비 (등급마다 상태가 몇 %)", "고객 등급마다 주문 상태 건수와 그 등급 안에서의 비율. 등급마다 합이 100% 입니다(PARTITION BY 등급).",
          """
          SELECT
                 c.GRADE
               , o.STATUS
               , COUNT(*) AS CNT
               , ROUND(COUNT(*) * 100.0 / SUM(COUNT(*)) OVER (PARTITION BY c.GRADE), 1) AS PCT_IN_GRADE
            FROM ORDERS o
               , CUSTOMER c
           WHERE o.CUST_ID = c.CUST_ID
           GROUP BY
                 c.GRADE
               , o.STATUS
           ORDER BY
                 c.GRADE
               , CNT DESC"""),
      same(SHARE, "줄마다 합이 100% 인 가로표 (지역 × 채널 %)", "지역이 줄, 주문 채널이 칸. 칸 값은 그 지역 주문 중 채널 비율(%)이라 줄마다 더하면 100 입니다.",
          """
          SELECT
                 c.REGION
               , COUNT(*) AS CNT
               , ROUND(COUNT(CASE WHEN o.CHANNEL = 'WEB' THEN 1 END) * 100.0 / COUNT(*), 1) AS WEB_PCT
               , ROUND(COUNT(CASE WHEN o.CHANNEL = 'APP' THEN 1 END) * 100.0 / COUNT(*), 1) AS APP_PCT
               , ROUND(COUNT(CASE WHEN o.CHANNEL = 'SHOP' THEN 1 END) * 100.0 / COUNT(*), 1) AS SHOP_PCT
            FROM ORDERS o
               , CUSTOMER c
           WHERE o.CUST_ID = c.CUST_ID
           GROUP BY
                 c.REGION
           ORDER BY
                 c.REGION"""),
      ex(SHARE, "달마다 채널 구성비 추이 (100% 쌓은 막대)", "최근 12개월, 달마다 채널별 금액 비율. 달마다 합이 100% 라 100% 누적 막대 차트에 바로 씁니다.",
          """
          SELECT
                 TO_CHAR(o.ORDER_DT, 'YYYY-MM') AS YM
               , o.CHANNEL
               , SUM(o.AMOUNT) AS AMT
               , ROUND(SUM(o.AMOUNT) * 100 / SUM(SUM(o.AMOUNT)) OVER (PARTITION BY TO_CHAR(o.ORDER_DT, 'YYYY-MM')), 1) AS PCT
            FROM ORDERS o
           WHERE o.ORDER_DT >= ADD_MONTHS(TRUNC(SYSDATE, 'MM'), -11)
           GROUP BY
                 TO_CHAR(o.ORDER_DT, 'YYYY-MM')
               , o.CHANNEL
           ORDER BY
                 YM
               , o.CHANNEL""",
          """
          SELECT
                 TO_CHAR(o.ORDER_DT, 'YYYY-MM') AS YM
               , o.CHANNEL
               , SUM(o.AMOUNT) AS AMT
               , ROUND(SUM(o.AMOUNT) * 100 / SUM(SUM(o.AMOUNT)) OVER (PARTITION BY TO_CHAR(o.ORDER_DT, 'YYYY-MM')), 1) AS PCT
            FROM ORDERS o
           WHERE o.ORDER_DT >= DATE_TRUNC('MONTH', CURRENT_DATE) - INTERVAL '11 months'
           GROUP BY
                 TO_CHAR(o.ORDER_DT, 'YYYY-MM')
               , o.CHANNEL
           ORDER BY
                 YM
               , o.CHANNEL"""),
      same(SHARE, "전체 대비 % 와 소계 대비 % 를 같이", "지역 · 등급마다 금액과, 전체 중 몇 % · 그 지역 안에서 몇 % 를 나란히.",
          """
          SELECT
                 c.REGION
               , c.GRADE
               , SUM(o.AMOUNT) AS AMT
               , ROUND(SUM(o.AMOUNT) * 100 / SUM(SUM(o.AMOUNT)) OVER (), 1) AS PCT_OF_TOTAL
               , ROUND(SUM(o.AMOUNT) * 100 / SUM(SUM(o.AMOUNT)) OVER (PARTITION BY c.REGION), 1) AS PCT_OF_REGION
            FROM ORDERS o
               , CUSTOMER c
           WHERE o.CUST_ID = c.CUST_ID
           GROUP BY
                 c.REGION
               , c.GRADE
           ORDER BY
                 c.REGION
               , c.GRADE"""),
      same(SHARE, "쏠림 정도 (HHI, 몇 곳에 몰렸나)", "달마다 고객별 매출 비중(%)을 제곱해 더합니다. 10000 이면 한 고객에 다 몰린 것, 작을수록 고루 나뉜 것. 보통 1500 아래면 고르다고 봅니다.",
          """
          WITH BY_CUST AS (
              SELECT
                     TO_CHAR(o.ORDER_DT, 'YYYY-MM') AS YM
                   , o.CUST_ID
                   , SUM(o.AMOUNT) AS AMT
                FROM ORDERS o
               GROUP BY
                     TO_CHAR(o.ORDER_DT, 'YYYY-MM')
                   , o.CUST_ID
          )
          , SHARED AS (
              SELECT
                     b.YM
                   , b.AMT * 100 / SUM(b.AMT) OVER (PARTITION BY b.YM) AS SHARE_PCT
                FROM BY_CUST b
          )
          SELECT
                 s.YM
               , COUNT(*) AS CUST_CNT
               , ROUND(SUM(s.SHARE_PCT * s.SHARE_PCT)) AS HHI
            FROM SHARED s
           GROUP BY
                 s.YM
           ORDER BY
                 s.YM"""),
      ex(SPREAD, "사분위수 (25% · 50% · 75%) 와 사분위 범위", "금액을 작은 순으로 줄 세웠을 때 25% · 50%(중앙값) · 75% 자리 값. 사분위 범위(Q3 − Q1)는 가운데 절반이 퍼진 폭입니다.",
          """
          SELECT
                 COUNT(*) AS CNT
               , PERCENTILE_CONT(0.25) WITHIN GROUP (ORDER BY o.AMOUNT) AS Q1
               , PERCENTILE_CONT(0.5) WITHIN GROUP (ORDER BY o.AMOUNT) AS Q2
               , PERCENTILE_CONT(0.75) WITHIN GROUP (ORDER BY o.AMOUNT) AS Q3
               , PERCENTILE_CONT(0.75) WITHIN GROUP (ORDER BY o.AMOUNT) - PERCENTILE_CONT(0.25) WITHIN GROUP (ORDER BY o.AMOUNT) AS IQR
            FROM ORDERS o
           WHERE o.STATUS = 'DONE'""",
          """
          SELECT
                 COUNT(*) AS CNT
               , PERCENTILE_CONT(0.25) WITHIN GROUP (ORDER BY o.AMOUNT) AS Q1
               , PERCENTILE_CONT(0.5) WITHIN GROUP (ORDER BY o.AMOUNT) AS Q2
               , PERCENTILE_CONT(0.75) WITHIN GROUP (ORDER BY o.AMOUNT) AS Q3
               , PERCENTILE_CONT(0.75) WITHIN GROUP (ORDER BY o.AMOUNT) - PERCENTILE_CONT(0.25) WITHIN GROUP (ORDER BY o.AMOUNT) AS IQR
            FROM ORDERS o
           WHERE o.STATUS = 'DONE'"""),
      ex(SPREAD, "튀는 주문 찾기 (사분위 범위 1.5배 밖)", "Q1 − 1.5 × 사분위 범위보다 작거나 Q3 + 1.5 × 사분위 범위보다 큰 주문. 상자 그림(box plot)에서 점으로 찍히는 값입니다.",
          """
          WITH Q AS (
              SELECT
                     PERCENTILE_CONT(0.25) WITHIN GROUP (ORDER BY o.AMOUNT) AS Q1
                   , PERCENTILE_CONT(0.75) WITHIN GROUP (ORDER BY o.AMOUNT) AS Q3
                FROM ORDERS o
               WHERE o.STATUS = 'DONE'
          )
          SELECT
                 o.ORDER_ID
               , o.CUST_ID
               , o.ORDER_DT
               , o.AMOUNT
               , CASE WHEN o.AMOUNT > q.Q3 THEN '큼' ELSE '작음' END AS SIDE
            FROM ORDERS o
               , Q q
           WHERE o.STATUS = 'DONE'
             AND (o.AMOUNT < q.Q1 - 1.5 * (q.Q3 - q.Q1)
               OR o.AMOUNT > q.Q3 + 1.5 * (q.Q3 - q.Q1))
           ORDER BY
                 o.AMOUNT DESC""",
          """
          WITH Q AS (
              SELECT
                     PERCENTILE_CONT(0.25) WITHIN GROUP (ORDER BY o.AMOUNT) AS Q1
                   , PERCENTILE_CONT(0.75) WITHIN GROUP (ORDER BY o.AMOUNT) AS Q3
                FROM ORDERS o
               WHERE o.STATUS = 'DONE'
          )
          SELECT
                 o.ORDER_ID
               , o.CUST_ID
               , o.ORDER_DT
               , o.AMOUNT
               , CASE WHEN o.AMOUNT > q.Q3 THEN '큼' ELSE '작음' END AS SIDE
            FROM ORDERS o
               , Q q
           WHERE o.STATUS = 'DONE'
             AND (o.AMOUNT < q.Q1 - 1.5 * (q.Q3 - q.Q1)
               OR o.AMOUNT > q.Q3 + 1.5 * (q.Q3 - q.Q1))
           ORDER BY
                 o.AMOUNT DESC"""),
      same(SPREAD, "그룹별 평균 · 표준편차 · 변동계수", "등급마다 주문 금액의 평균과 표준편차(STDDEV_SAMP), 변동계수(표준편차 ÷ 평균 %). 변동계수가 크면 그 그룹 금액이 들쭉날쭉합니다.",
          """
          SELECT
                 c.GRADE
               , COUNT(*) AS CNT
               , ROUND(AVG(o.AMOUNT)) AS AVG_AMT
               , ROUND(STDDEV_SAMP(o.AMOUNT)) AS SD_AMT
               , ROUND(STDDEV_SAMP(o.AMOUNT) * 100 / AVG(o.AMOUNT), 1) AS CV_PCT
            FROM ORDERS o
               , CUSTOMER c
           WHERE o.CUST_ID = c.CUST_ID
           GROUP BY
                 c.GRADE
           ORDER BY
                 c.GRADE"""),
      ex(SPREAD, "평균에서 얼마나 떨어졌나 (Z 점수)", "주문마다 (금액 − 평균) ÷ 표준편차. 0 이 평균, 2 를 넘으면 위쪽 2.5% 안팎의 큰 주문입니다. 큰 순으로 20건.",
          """
          SELECT
                 o.ORDER_ID
               , o.AMOUNT
               , ROUND((o.AMOUNT - AVG(o.AMOUNT) OVER ()) / NULLIF(STDDEV_SAMP(o.AMOUNT) OVER (), 0), 2) AS Z
            FROM ORDERS o
           WHERE o.STATUS = 'DONE'
           ORDER BY
                 Z DESC
               , o.ORDER_ID
           FETCH FIRST 20 ROWS ONLY""",
          """
          SELECT
                 o.ORDER_ID
               , o.AMOUNT
               , ROUND((o.AMOUNT - AVG(o.AMOUNT) OVER ()) / NULLIF(STDDEV_SAMP(o.AMOUNT) OVER (), 0), 2) AS Z
            FROM ORDERS o
           WHERE o.STATUS = 'DONE'
           ORDER BY
                 Z DESC
               , o.ORDER_ID
           LIMIT 20"""),
      ex(SPREAD, "같은 폭 구간 막대 (WIDTH_BUCKET, 0 ~ 50만 원을 10칸)", "0 ~ 50만 원을 5만 원씩 10칸으로 나눠 칸마다 건수. 0 칸은 0 원 미만, 11 칸은 50만 원 이상입니다. 끝값 · 칸 수만 바꿔 씁니다.",
          """
          SELECT
                 WIDTH_BUCKET(o.AMOUNT, 0, 500000, 10) AS BUCKET
               , (WIDTH_BUCKET(o.AMOUNT, 0, 500000, 10) - 1) * 50000 AS FROM_AMT
               , WIDTH_BUCKET(o.AMOUNT, 0, 500000, 10) * 50000 AS TO_AMT
               , COUNT(*) AS CNT
            FROM ORDERS o
           GROUP BY
                 WIDTH_BUCKET(o.AMOUNT, 0, 500000, 10)
           ORDER BY
                 BUCKET""",
          """
          SELECT
                 WIDTH_BUCKET(o.AMOUNT, 0, 500000, 10) AS BUCKET
               , (WIDTH_BUCKET(o.AMOUNT, 0, 500000, 10) - 1) * 50000 AS FROM_AMT
               , WIDTH_BUCKET(o.AMOUNT, 0, 500000, 10) * 50000 AS TO_AMT
               , COUNT(*) AS CNT
            FROM ORDERS o
           GROUP BY
                 WIDTH_BUCKET(o.AMOUNT, 0, 500000, 10)
           ORDER BY
                 BUCKET"""),
      same(SPREAD, "같은 개수씩 4등분한 구간의 경계값", "주문을 금액 순으로 같은 개수씩 4무리(NTILE)로 나눠 무리마다 가장 작은 · 큰 금액과 건수. 구간 경계를 데이터로 정할 때 씁니다.",
          """
          WITH TILED AS (
              SELECT
                     o.AMOUNT
                   , NTILE(4) OVER (ORDER BY o.AMOUNT) AS TILE
                FROM ORDERS o
               WHERE o.STATUS = 'DONE'
          )
          SELECT
                 t.TILE
               , COUNT(*) AS CNT
               , MIN(t.AMOUNT) AS MIN_AMT
               , MAX(t.AMOUNT) AS MAX_AMT
            FROM TILED t
           GROUP BY
                 t.TILE
           ORDER BY
                 t.TILE"""),
      ex(SPREAD, "평균 · 중앙값 · 위아래 5% 뺀 평균 (절사 평균)", "아주 큰 주문 몇 건이 평균을 끌어올립니다. 위아래 5%를 빼고 낸 평균은 중앙값처럼 덜 흔들립니다.",
          """
          WITH RANKED AS (
              SELECT
                     o.AMOUNT
                   , PERCENT_RANK() OVER (ORDER BY o.AMOUNT) AS PR
                FROM ORDERS o
               WHERE o.STATUS = 'DONE'
          )
          SELECT
                 ROUND(AVG(r.AMOUNT)) AS AVG_AMT
               , MEDIAN(r.AMOUNT) AS MEDIAN_AMT
               , ROUND(AVG(CASE WHEN r.PR BETWEEN 0.05 AND 0.95 THEN r.AMOUNT END)) AS TRIM_AVG_AMT
            FROM RANKED r""",
          """
          WITH RANKED AS (
              SELECT
                     o.AMOUNT
                   , PERCENT_RANK() OVER (ORDER BY o.AMOUNT) AS PR
                FROM ORDERS o
               WHERE o.STATUS = 'DONE'
          )
          SELECT
                 ROUND(AVG(r.AMOUNT)) AS AVG_AMT
               , PERCENTILE_CONT(0.5) WITHIN GROUP (ORDER BY r.AMOUNT) AS MEDIAN_AMT
               , ROUND(AVG(CASE WHEN r.PR BETWEEN 0.05 AND 0.95 THEN r.AMOUNT END)) AS TRIM_AVG_AMT
            FROM RANKED r"""),
      same(SPREAD, "고객마다 몇 번 샀나 분포 (1번 · 2번 · 3~5번 · 6번 이상)", "고객별 주문 횟수를 구간으로 묶어 구간마다 고객 수와 비율. 한 번만 산 고객이 얼마나 되는지 봅니다.",
          """
          WITH BY_CUST AS (
              SELECT
                     o.CUST_ID
                   , COUNT(*) AS CNT
                FROM ORDERS o
               WHERE o.STATUS = 'DONE'
               GROUP BY
                     o.CUST_ID
          )
          SELECT
                 CASE WHEN b.CNT = 1 THEN '1) 1번' WHEN b.CNT = 2 THEN '2) 2번' WHEN b.CNT <= 5 THEN '3) 3~5번' ELSE '4) 6번 이상' END AS BUY_BAND
               , COUNT(*) AS CUST_CNT
               , ROUND(COUNT(*) * 100.0 / SUM(COUNT(*)) OVER (), 1) AS PCT
            FROM BY_CUST b
           GROUP BY
                 CASE WHEN b.CNT = 1 THEN '1) 1번' WHEN b.CNT = 2 THEN '2) 2번' WHEN b.CNT <= 5 THEN '3) 3~5번' ELSE '4) 6번 이상' END
           ORDER BY
                 BUY_BAND"""),
      ex(COHORT, "코호트 재구매율 % 가로표 (첫 달 기준 1 ~ 6달 뒤)", "첫 주문 달이 같은 고객을 한 무리로 보고, 1 ~ 6달 뒤에 다시 산 고객이 그 무리의 몇 %인지 칸으로. 최근 12개월 무리만.",
          """
          WITH CM AS (
              SELECT DISTINCT
                     o.CUST_ID
                   , TO_CHAR(o.ORDER_DT, 'YYYY-MM') AS YM
                   , EXTRACT(YEAR FROM o.ORDER_DT) * 12 + EXTRACT(MONTH FROM o.ORDER_DT) AS MI
                FROM ORDERS o
          )
          , FIRST_M AS (
              SELECT
                     c.CUST_ID
                   , MIN(c.YM) AS COHORT
                   , MIN(c.MI) AS FIRST_MI
                FROM CM c
               GROUP BY
                     c.CUST_ID
          )
          SELECT
                 f.COHORT
               , COUNT(DISTINCT f.CUST_ID) AS CUST_CNT
               , ROUND(COUNT(DISTINCT CASE WHEN c.MI - f.FIRST_MI = 1 THEN c.CUST_ID END) * 100.0 / COUNT(DISTINCT f.CUST_ID), 1) AS M1
               , ROUND(COUNT(DISTINCT CASE WHEN c.MI - f.FIRST_MI = 2 THEN c.CUST_ID END) * 100.0 / COUNT(DISTINCT f.CUST_ID), 1) AS M2
               , ROUND(COUNT(DISTINCT CASE WHEN c.MI - f.FIRST_MI = 3 THEN c.CUST_ID END) * 100.0 / COUNT(DISTINCT f.CUST_ID), 1) AS M3
               , ROUND(COUNT(DISTINCT CASE WHEN c.MI - f.FIRST_MI = 4 THEN c.CUST_ID END) * 100.0 / COUNT(DISTINCT f.CUST_ID), 1) AS M4
               , ROUND(COUNT(DISTINCT CASE WHEN c.MI - f.FIRST_MI = 5 THEN c.CUST_ID END) * 100.0 / COUNT(DISTINCT f.CUST_ID), 1) AS M5
               , ROUND(COUNT(DISTINCT CASE WHEN c.MI - f.FIRST_MI = 6 THEN c.CUST_ID END) * 100.0 / COUNT(DISTINCT f.CUST_ID), 1) AS M6
            FROM FIRST_M f
               , CM c
           WHERE c.CUST_ID = f.CUST_ID
             AND f.COHORT >= TO_CHAR(ADD_MONTHS(SYSDATE, -12), 'YYYY-MM')
           GROUP BY
                 f.COHORT
           ORDER BY
                 f.COHORT""",
          """
          WITH CM AS (
              SELECT DISTINCT
                     o.CUST_ID
                   , TO_CHAR(o.ORDER_DT, 'YYYY-MM') AS YM
                   , EXTRACT(YEAR FROM o.ORDER_DT) * 12 + EXTRACT(MONTH FROM o.ORDER_DT) AS MI
                FROM ORDERS o
          )
          , FIRST_M AS (
              SELECT
                     c.CUST_ID
                   , MIN(c.YM) AS COHORT
                   , MIN(c.MI) AS FIRST_MI
                FROM CM c
               GROUP BY
                     c.CUST_ID
          )
          SELECT
                 f.COHORT
               , COUNT(DISTINCT f.CUST_ID) AS CUST_CNT
               , ROUND(COUNT(DISTINCT CASE WHEN c.MI - f.FIRST_MI = 1 THEN c.CUST_ID END) * 100.0 / COUNT(DISTINCT f.CUST_ID), 1) AS M1
               , ROUND(COUNT(DISTINCT CASE WHEN c.MI - f.FIRST_MI = 2 THEN c.CUST_ID END) * 100.0 / COUNT(DISTINCT f.CUST_ID), 1) AS M2
               , ROUND(COUNT(DISTINCT CASE WHEN c.MI - f.FIRST_MI = 3 THEN c.CUST_ID END) * 100.0 / COUNT(DISTINCT f.CUST_ID), 1) AS M3
               , ROUND(COUNT(DISTINCT CASE WHEN c.MI - f.FIRST_MI = 4 THEN c.CUST_ID END) * 100.0 / COUNT(DISTINCT f.CUST_ID), 1) AS M4
               , ROUND(COUNT(DISTINCT CASE WHEN c.MI - f.FIRST_MI = 5 THEN c.CUST_ID END) * 100.0 / COUNT(DISTINCT f.CUST_ID), 1) AS M5
               , ROUND(COUNT(DISTINCT CASE WHEN c.MI - f.FIRST_MI = 6 THEN c.CUST_ID END) * 100.0 / COUNT(DISTINCT f.CUST_ID), 1) AS M6
            FROM FIRST_M f
               , CM c
           WHERE c.CUST_ID = f.CUST_ID
             AND f.COHORT >= TO_CHAR(CURRENT_DATE - INTERVAL '12 months', 'YYYY-MM')
           GROUP BY
                 f.COHORT
           ORDER BY
                 f.COHORT"""),
      ex(COHORT, "코호트별 고객당 누적 매출 (LTV)", "첫 주문 달 무리마다, 0 · 1 · 2 … 달째까지 쌓인 매출을 무리 고객 수로 나눈 값. 무리끼리 고객 가치가 얼마나 빨리 쌓이는지 견줍니다.",
          """
          WITH FIRST_M AS (
              SELECT
                     o.CUST_ID
                   , MIN(TO_CHAR(o.ORDER_DT, 'YYYY-MM')) AS COHORT
                   , MIN(EXTRACT(YEAR FROM o.ORDER_DT) * 12 + EXTRACT(MONTH FROM o.ORDER_DT)) AS FIRST_MI
                FROM ORDERS o
               WHERE o.STATUS = 'DONE'
               GROUP BY
                     o.CUST_ID
          )
          , COHORT_SIZE AS (
              SELECT
                     f.COHORT
                   , COUNT(*) AS CUST_CNT
                FROM FIRST_M f
               GROUP BY
                     f.COHORT
          )
          , REV AS (
              SELECT
                     f.COHORT
                   , EXTRACT(YEAR FROM o.ORDER_DT) * 12 + EXTRACT(MONTH FROM o.ORDER_DT) - f.FIRST_MI AS MONTH_NO
                   , SUM(o.AMOUNT) AS AMT
                FROM ORDERS o
                   , FIRST_M f
               WHERE o.CUST_ID = f.CUST_ID
                 AND o.STATUS = 'DONE'
               GROUP BY
                     f.COHORT
                   , EXTRACT(YEAR FROM o.ORDER_DT) * 12 + EXTRACT(MONTH FROM o.ORDER_DT) - f.FIRST_MI
          )
          SELECT
                 r.COHORT
               , r.MONTH_NO
               , s.CUST_CNT
               , r.AMT
               , ROUND(SUM(r.AMT) OVER (PARTITION BY r.COHORT ORDER BY r.MONTH_NO) / s.CUST_CNT) AS LTV
            FROM REV r
               , COHORT_SIZE s
           WHERE s.COHORT = r.COHORT
             AND r.COHORT >= TO_CHAR(ADD_MONTHS(SYSDATE, -12), 'YYYY-MM')
           ORDER BY
                 r.COHORT
               , r.MONTH_NO""",
          """
          WITH FIRST_M AS (
              SELECT
                     o.CUST_ID
                   , MIN(TO_CHAR(o.ORDER_DT, 'YYYY-MM')) AS COHORT
                   , MIN(EXTRACT(YEAR FROM o.ORDER_DT) * 12 + EXTRACT(MONTH FROM o.ORDER_DT)) AS FIRST_MI
                FROM ORDERS o
               WHERE o.STATUS = 'DONE'
               GROUP BY
                     o.CUST_ID
          )
          , COHORT_SIZE AS (
              SELECT
                     f.COHORT
                   , COUNT(*) AS CUST_CNT
                FROM FIRST_M f
               GROUP BY
                     f.COHORT
          )
          , REV AS (
              SELECT
                     f.COHORT
                   , EXTRACT(YEAR FROM o.ORDER_DT) * 12 + EXTRACT(MONTH FROM o.ORDER_DT) - f.FIRST_MI AS MONTH_NO
                   , SUM(o.AMOUNT) AS AMT
                FROM ORDERS o
                   , FIRST_M f
               WHERE o.CUST_ID = f.CUST_ID
                 AND o.STATUS = 'DONE'
               GROUP BY
                     f.COHORT
                   , EXTRACT(YEAR FROM o.ORDER_DT) * 12 + EXTRACT(MONTH FROM o.ORDER_DT) - f.FIRST_MI
          )
          SELECT
                 r.COHORT
               , r.MONTH_NO
               , s.CUST_CNT
               , r.AMT
               , ROUND(SUM(r.AMT) OVER (PARTITION BY r.COHORT ORDER BY r.MONTH_NO) / s.CUST_CNT) AS LTV
            FROM REV r
               , COHORT_SIZE s
           WHERE s.COHORT = r.COHORT
             AND r.COHORT >= TO_CHAR(CURRENT_DATE - INTERVAL '12 months', 'YYYY-MM')
           ORDER BY
                 r.COHORT
               , r.MONTH_NO"""),
      same(COHORT, "재구매율 (두 번 이상 산 고객 비율, 등급별)", "등급마다 한 번이라도 산 고객 중 두 번 이상 산 고객 비율. 맨 아래에 전체 줄.",
          """
          WITH BY_CUST AS (
              SELECT
                     c.GRADE
                   , o.CUST_ID
                   , COUNT(*) AS CNT
                FROM ORDERS o
                   , CUSTOMER c
               WHERE o.CUST_ID = c.CUST_ID
                 AND o.STATUS = 'DONE'
               GROUP BY
                     c.GRADE
                   , o.CUST_ID
          )
          SELECT
                 CASE WHEN GROUPING(b.GRADE) = 1 THEN '전체' ELSE b.GRADE END AS GRADE
               , COUNT(*) AS BUYERS
               , COUNT(CASE WHEN b.CNT >= 2 THEN 1 END) AS REPEATERS
               , ROUND(COUNT(CASE WHEN b.CNT >= 2 THEN 1 END) * 100.0 / COUNT(*), 1) AS REPEAT_PCT
            FROM BY_CUST b
           GROUP BY
                 ROLLUP(b.GRADE)
           ORDER BY
                 GROUPING(b.GRADE)
               , b.GRADE"""),
      ex(COHORT, "첫 구매에서 두 번째 구매까지 걸린 날", "두 번 이상 산 고객의 첫 주문 → 두 번째 주문 날 수의 평균 · 중앙값 · 가장 긴 것. 다시 사라고 연락할 때를 정할 때 씁니다.",
          """
          WITH NUMBERED AS (
              SELECT
                     o.CUST_ID
                   , o.ORDER_DT
                   , ROW_NUMBER() OVER (PARTITION BY o.CUST_ID ORDER BY o.ORDER_DT, o.ORDER_ID) AS RN
                FROM ORDERS o
               WHERE o.STATUS = 'DONE'
          )
          , GAPS AS (
              SELECT
                     n.CUST_ID
                   , MAX(CASE WHEN n.RN = 2 THEN n.ORDER_DT END) - MAX(CASE WHEN n.RN = 1 THEN n.ORDER_DT END) AS DAYS
                FROM NUMBERED n
               WHERE n.RN <= 2
               GROUP BY
                     n.CUST_ID
              HAVING COUNT(*) = 2
          )
          SELECT
                 COUNT(*) AS CUST_CNT
               , ROUND(AVG(g.DAYS), 1) AS AVG_DAYS
               , MEDIAN(g.DAYS) AS MEDIAN_DAYS
               , MAX(g.DAYS) AS MAX_DAYS
            FROM GAPS g""",
          """
          WITH NUMBERED AS (
              SELECT
                     o.CUST_ID
                   , o.ORDER_DT
                   , ROW_NUMBER() OVER (PARTITION BY o.CUST_ID ORDER BY o.ORDER_DT, o.ORDER_ID) AS RN
                FROM ORDERS o
               WHERE o.STATUS = 'DONE'
          )
          , GAPS AS (
              SELECT
                     n.CUST_ID
                   , MAX(CASE WHEN n.RN = 2 THEN n.ORDER_DT END) - MAX(CASE WHEN n.RN = 1 THEN n.ORDER_DT END) AS DAYS
                FROM NUMBERED n
               WHERE n.RN <= 2
               GROUP BY
                     n.CUST_ID
              HAVING COUNT(*) = 2
          )
          SELECT
                 COUNT(*) AS CUST_CNT
               , ROUND(AVG(g.DAYS), 1) AS AVG_DAYS
               , PERCENTILE_CONT(0.5) WITHIN GROUP (ORDER BY g.DAYS) AS MEDIAN_DAYS
               , MAX(g.DAYS) AS MAX_DAYS
            FROM GAPS g"""),
      same(COHORT, "달마다 신규 · 이어 산 · 돌아온 고객 수", "그달 산 고객을 셋으로 나눕니다. 신규: 처음 산 달, 이어 산: 바로 앞 달에도 산 고객, 돌아온: 전에 샀다가 몇 달 쉬고 다시 산 고객.",
          """
          WITH CM AS (
              SELECT DISTINCT
                     o.CUST_ID
                   , TO_CHAR(o.ORDER_DT, 'YYYY-MM') AS YM
                   , EXTRACT(YEAR FROM o.ORDER_DT) * 12 + EXTRACT(MONTH FROM o.ORDER_DT) AS MI
                FROM ORDERS o
          )
          , TAGGED AS (
              SELECT
                     c.YM
                   , c.MI - LAG(c.MI) OVER (PARTITION BY c.CUST_ID ORDER BY c.MI) AS GAP
                FROM CM c
          )
          SELECT
                 t.YM
               , COUNT(*) AS ACTIVE_CUST
               , COUNT(CASE WHEN t.GAP IS NULL THEN 1 END) AS NEW_CUST
               , COUNT(CASE WHEN t.GAP = 1 THEN 1 END) AS KEEP_CUST
               , COUNT(CASE WHEN t.GAP > 1 THEN 1 END) AS BACK_CUST
            FROM TAGGED t
           GROUP BY
                 t.YM
           ORDER BY
                 t.YM"""),
      ex(COHORT, "달마다 이탈률 (지난달 샀는데 이번 달 안 산 비율)", "지난달 산 고객 중 이번 달에 안 산 고객 수와 비율. 달마다 이어서 봅니다. 맨 첫 달은 앞 달이 없어 빠집니다.",
          """
          WITH CM AS (
              SELECT DISTINCT
                     o.CUST_ID
                   , EXTRACT(YEAR FROM o.ORDER_DT) * 12 + EXTRACT(MONTH FROM o.ORDER_DT) AS MI
                FROM ORDERS o
          )
          , MONTHS AS (
              SELECT DISTINCT
                     TO_CHAR(o.ORDER_DT, 'YYYY-MM') AS YM
                   , EXTRACT(YEAR FROM o.ORDER_DT) * 12 + EXTRACT(MONTH FROM o.ORDER_DT) AS MI
                FROM ORDERS o
          )
          SELECT
                 m.YM
               , COUNT(*) AS PREV_ACTIVE
               , COUNT(CASE WHEN n.CUST_ID IS NULL THEN 1 END) AS CHURNED
               , ROUND(COUNT(CASE WHEN n.CUST_ID IS NULL THEN 1 END) * 100.0 / COUNT(*), 1) AS CHURN_PCT
            FROM CM p
               , MONTHS m
               , CM n
           WHERE m.MI = p.MI + 1
             AND n.CUST_ID(+) = p.CUST_ID
             AND n.MI(+) = p.MI + 1
           GROUP BY
                 m.YM
           ORDER BY
                 m.YM""",
          """
          WITH CM AS (
              SELECT DISTINCT
                     o.CUST_ID
                   , EXTRACT(YEAR FROM o.ORDER_DT) * 12 + EXTRACT(MONTH FROM o.ORDER_DT) AS MI
                FROM ORDERS o
          )
          , MONTHS AS (
              SELECT DISTINCT
                     TO_CHAR(o.ORDER_DT, 'YYYY-MM') AS YM
                   , EXTRACT(YEAR FROM o.ORDER_DT) * 12 + EXTRACT(MONTH FROM o.ORDER_DT) AS MI
                FROM ORDERS o
          )
          SELECT
                 m.YM
               , COUNT(*) AS PREV_ACTIVE
               , COUNT(CASE WHEN n.CUST_ID IS NULL THEN 1 END) AS CHURNED
               , ROUND(COUNT(CASE WHEN n.CUST_ID IS NULL THEN 1 END) * 100.0 / COUNT(*), 1) AS CHURN_PCT
            FROM CM p
            JOIN MONTHS m
              ON m.MI = p.MI + 1
            LEFT JOIN CM n
              ON n.CUST_ID = p.CUST_ID
             AND n.MI = p.MI + 1
           GROUP BY
                 m.YM
           ORDER BY
                 m.YM"""),
      ex(COHORT, "가입 뒤 1일 · 7일 · 30일 리텐션 (가입 주별)", "가입한 주마다, 가입 다음 날 다시 온 사람(D1) · 7일 안 · 30일 안에 다시 온 사람 비율. 가입한 지 30일이 안 된 주는 D30 이 덜 찹니다.",
          """
          WITH SIGNUP AS (
              SELECT
                     e.USER_ID
                   , MIN(TRUNC(e.EVENT_TS)) AS SIGNUP_DT
                FROM EVENT_LOG e
               WHERE e.EVENT_CD = 'SIGNUP'
               GROUP BY
                     e.USER_ID
          )
          , VISITS AS (
              SELECT DISTINCT
                     e.USER_ID
                   , TRUNC(e.EVENT_TS) AS EV_DT
                FROM EVENT_LOG e
          )
          SELECT
                 TRUNC(s.SIGNUP_DT, 'IW') AS SIGNUP_WEEK
               , COUNT(DISTINCT s.USER_ID) AS USERS
               , ROUND(COUNT(DISTINCT CASE WHEN v.EV_DT - s.SIGNUP_DT = 1 THEN s.USER_ID END) * 100.0 / COUNT(DISTINCT s.USER_ID), 1) AS D1_PCT
               , ROUND(COUNT(DISTINCT CASE WHEN v.EV_DT - s.SIGNUP_DT BETWEEN 1 AND 7 THEN s.USER_ID END) * 100.0 / COUNT(DISTINCT s.USER_ID), 1) AS D7_PCT
               , ROUND(COUNT(DISTINCT CASE WHEN v.EV_DT - s.SIGNUP_DT BETWEEN 1 AND 30 THEN s.USER_ID END) * 100.0 / COUNT(DISTINCT s.USER_ID), 1) AS D30_PCT
            FROM SIGNUP s
               , VISITS v
           WHERE v.USER_ID = s.USER_ID
             AND s.SIGNUP_DT >= TRUNC(SYSDATE, 'IW') - 7 * 12
           GROUP BY
                 TRUNC(s.SIGNUP_DT, 'IW')
           ORDER BY
                 SIGNUP_WEEK""",
          """
          WITH SIGNUP AS (
              SELECT
                     e.USER_ID
                   , MIN(CAST(e.EVENT_TS AS DATE)) AS SIGNUP_DT
                FROM EVENT_LOG e
               WHERE e.EVENT_CD = 'SIGNUP'
               GROUP BY
                     e.USER_ID
          )
          , VISITS AS (
              SELECT DISTINCT
                     e.USER_ID
                   , CAST(e.EVENT_TS AS DATE) AS EV_DT
                FROM EVENT_LOG e
          )
          SELECT
                 CAST(DATE_TRUNC('WEEK', s.SIGNUP_DT) AS DATE) AS SIGNUP_WEEK
               , COUNT(DISTINCT s.USER_ID) AS USERS
               , ROUND(COUNT(DISTINCT CASE WHEN v.EV_DT - s.SIGNUP_DT = 1 THEN s.USER_ID END) * 100.0 / COUNT(DISTINCT s.USER_ID), 1) AS D1_PCT
               , ROUND(COUNT(DISTINCT CASE WHEN v.EV_DT - s.SIGNUP_DT BETWEEN 1 AND 7 THEN s.USER_ID END) * 100.0 / COUNT(DISTINCT s.USER_ID), 1) AS D7_PCT
               , ROUND(COUNT(DISTINCT CASE WHEN v.EV_DT - s.SIGNUP_DT BETWEEN 1 AND 30 THEN s.USER_ID END) * 100.0 / COUNT(DISTINCT s.USER_ID), 1) AS D30_PCT
            FROM SIGNUP s
               , VISITS v
           WHERE v.USER_ID = s.USER_ID
             AND s.SIGNUP_DT >= CAST(DATE_TRUNC('WEEK', CURRENT_DATE) AS DATE) - 7 * 12
           GROUP BY
                 CAST(DATE_TRUNC('WEEK', s.SIGNUP_DT) AS DATE)
           ORDER BY
                 SIGNUP_WEEK"""),
      same(COHORT, "고객이 산 기간 (첫 구매 ~ 마지막 구매) 구간별", "고객마다 첫 주문부터 마지막 주문까지 날 수를 구간으로 묶어 고객 수와 평균 주문 수. 오래 머문 고객일수록 많이 사는지 봅니다.",
          """
          WITH BY_CUST AS (
              SELECT
                     o.CUST_ID
                   , MAX(o.ORDER_DT) - MIN(o.ORDER_DT) AS LIFE_DAYS
                   , COUNT(*) AS CNT
                FROM ORDERS o
               WHERE o.STATUS = 'DONE'
               GROUP BY
                     o.CUST_ID
          )
          SELECT
                 CASE
                      WHEN b.LIFE_DAYS = 0 THEN '1) 하루만'
                      WHEN b.LIFE_DAYS <= 30 THEN '2) 한 달 안'
                      WHEN b.LIFE_DAYS <= 365 THEN '3) 1년 안'
                      ELSE '4) 1년 넘게'
                 END AS LIFE_BAND
               , COUNT(*) AS CUST_CNT
               , ROUND(AVG(b.CNT), 1) AS AVG_ORDERS
            FROM BY_CUST b
           GROUP BY
                 CASE
                      WHEN b.LIFE_DAYS = 0 THEN '1) 하루만'
                      WHEN b.LIFE_DAYS <= 30 THEN '2) 한 달 안'
                      WHEN b.LIFE_DAYS <= 365 THEN '3) 1년 안'
                      ELSE '4) 1년 넘게'
                 END
           ORDER BY
                 LIFE_BAND"""),
      ex(FUNNEL, "단계별 사람 수와 전환율 (방문 → 장바구니 → 주문 → 결제)", "최근 30일, 단계마다 그 이벤트를 한 번이라도 한 사람 수와 앞 단계 대비 · 첫 단계 대비 비율. 단계 이름과 이벤트 코드만 바꿔 씁니다.",
          """
          WITH STEPS AS (
              SELECT 1 AS STEP_NO, 'VISIT' AS EVENT_CD, '방문' AS STEP_NAME FROM DUAL
               UNION ALL
              SELECT 2, 'CART', '장바구니' FROM DUAL
               UNION ALL
              SELECT 3, 'ORDER', '주문' FROM DUAL
               UNION ALL
              SELECT 4, 'PAY', '결제' FROM DUAL
          )
          , COUNTED AS (
              SELECT
                     s.STEP_NO
                   , s.STEP_NAME
                   , COUNT(DISTINCT e.USER_ID) AS USERS
                FROM STEPS s
                   , EVENT_LOG e
               WHERE e.EVENT_CD(+) = s.EVENT_CD
                 AND e.EVENT_TS(+) >= TRUNC(SYSDATE) - 30
               GROUP BY
                     s.STEP_NO
                   , s.STEP_NAME
          )
          SELECT
                 c.STEP_NO
               , c.STEP_NAME
               , c.USERS
               , ROUND(c.USERS * 100.0 / NULLIF(LAG(c.USERS) OVER (ORDER BY c.STEP_NO), 0), 1) AS FROM_PREV_PCT
               , ROUND(c.USERS * 100.0 / NULLIF(FIRST_VALUE(c.USERS) OVER (ORDER BY c.STEP_NO), 0), 1) AS FROM_FIRST_PCT
            FROM COUNTED c
           ORDER BY
                 c.STEP_NO""",
          """
          WITH STEPS AS (
              SELECT 1 AS STEP_NO, 'VISIT' AS EVENT_CD, '방문' AS STEP_NAME
               UNION ALL
              SELECT 2, 'CART', '장바구니'
               UNION ALL
              SELECT 3, 'ORDER', '주문'
               UNION ALL
              SELECT 4, 'PAY', '결제'
          )
          , COUNTED AS (
              SELECT
                     s.STEP_NO
                   , s.STEP_NAME
                   , COUNT(DISTINCT e.USER_ID) AS USERS
                FROM STEPS s
                LEFT JOIN EVENT_LOG e
                  ON e.EVENT_CD = s.EVENT_CD
                 AND e.EVENT_TS >= CURRENT_DATE - 30
               GROUP BY
                     s.STEP_NO
                   , s.STEP_NAME
          )
          SELECT
                 c.STEP_NO
               , c.STEP_NAME
               , c.USERS
               , ROUND(c.USERS * 100.0 / NULLIF(LAG(c.USERS) OVER (ORDER BY c.STEP_NO), 0), 1) AS FROM_PREV_PCT
               , ROUND(c.USERS * 100.0 / NULLIF(FIRST_VALUE(c.USERS) OVER (ORDER BY c.STEP_NO), 0), 1) AS FROM_FIRST_PCT
            FROM COUNTED c
           ORDER BY
                 c.STEP_NO"""),
      ex(FUNNEL, "순서를 지킨 퍼널 (앞 단계 뒤에 한 것만 셈)", "최근 30일 첫 방문 뒤에 담은 장바구니, 그 뒤 주문, 그 뒤 결제만 셉니다. 순서 없이 세면 결제만 하고 방문 기록이 없는 사람도 들어가 비율이 부풀 수 있습니다.",
          """
          WITH VISITED AS (
              SELECT
                     e.USER_ID
                   , MIN(e.EVENT_TS) AS TS
                FROM EVENT_LOG e
               WHERE e.EVENT_CD = 'VISIT'
                 AND e.EVENT_TS >= TRUNC(SYSDATE) - 30
               GROUP BY
                     e.USER_ID
          )
          , CARTED AS (
              SELECT
                     v.USER_ID
                   , MIN(e.EVENT_TS) AS TS
                FROM VISITED v
                   , EVENT_LOG e
               WHERE e.USER_ID = v.USER_ID
                 AND e.EVENT_CD = 'CART'
                 AND e.EVENT_TS >= v.TS
               GROUP BY
                     v.USER_ID
          )
          , ORDERED AS (
              SELECT
                     c.USER_ID
                   , MIN(e.EVENT_TS) AS TS
                FROM CARTED c
                   , EVENT_LOG e
               WHERE e.USER_ID = c.USER_ID
                 AND e.EVENT_CD = 'ORDER'
                 AND e.EVENT_TS >= c.TS
               GROUP BY
                     c.USER_ID
          )
          , PAID AS (
              SELECT
                     r.USER_ID
                FROM ORDERED r
                   , EVENT_LOG e
               WHERE e.USER_ID = r.USER_ID
                 AND e.EVENT_CD = 'PAY'
                 AND e.EVENT_TS >= r.TS
               GROUP BY
                     r.USER_ID
          )
          SELECT
                 (SELECT COUNT(*) FROM VISITED) AS VISIT_USERS
               , (SELECT COUNT(*) FROM CARTED) AS CART_USERS
               , (SELECT COUNT(*) FROM ORDERED) AS ORDER_USERS
               , (SELECT COUNT(*) FROM PAID) AS PAY_USERS
               , ROUND((SELECT COUNT(*) FROM PAID) * 100.0 / NULLIF((SELECT COUNT(*) FROM VISITED), 0), 1) AS TOTAL_PCT
            FROM DUAL""",
          """
          WITH VISITED AS (
              SELECT
                     e.USER_ID
                   , MIN(e.EVENT_TS) AS TS
                FROM EVENT_LOG e
               WHERE e.EVENT_CD = 'VISIT'
                 AND e.EVENT_TS >= CURRENT_DATE - 30
               GROUP BY
                     e.USER_ID
          )
          , CARTED AS (
              SELECT
                     v.USER_ID
                   , MIN(e.EVENT_TS) AS TS
                FROM VISITED v
                   , EVENT_LOG e
               WHERE e.USER_ID = v.USER_ID
                 AND e.EVENT_CD = 'CART'
                 AND e.EVENT_TS >= v.TS
               GROUP BY
                     v.USER_ID
          )
          , ORDERED AS (
              SELECT
                     c.USER_ID
                   , MIN(e.EVENT_TS) AS TS
                FROM CARTED c
                   , EVENT_LOG e
               WHERE e.USER_ID = c.USER_ID
                 AND e.EVENT_CD = 'ORDER'
                 AND e.EVENT_TS >= c.TS
               GROUP BY
                     c.USER_ID
          )
          , PAID AS (
              SELECT
                     r.USER_ID
                FROM ORDERED r
                   , EVENT_LOG e
               WHERE e.USER_ID = r.USER_ID
                 AND e.EVENT_CD = 'PAY'
                 AND e.EVENT_TS >= r.TS
               GROUP BY
                     r.USER_ID
          )
          SELECT
                 (SELECT COUNT(*) FROM VISITED) AS VISIT_USERS
               , (SELECT COUNT(*) FROM CARTED) AS CART_USERS
               , (SELECT COUNT(*) FROM ORDERED) AS ORDER_USERS
               , (SELECT COUNT(*) FROM PAID) AS PAY_USERS
               , ROUND((SELECT COUNT(*) FROM PAID) * 100.0 / NULLIF((SELECT COUNT(*) FROM VISITED), 0), 1) AS TOTAL_PCT"""),
      ex(FUNNEL, "단계 사이 걸린 시간 (분)", "최근 30일 사람마다 첫 방문 → 첫 장바구니 → 첫 주문 → 첫 결제 사이 평균 · 가장 긴 시간(분). 오래 걸리는 단계가 막히는 곳입니다. 순서가 거꾸로인 사람은 뺍니다.",
          """
          WITH FIRSTS AS (
              SELECT
                     e.USER_ID
                   , MIN(CASE WHEN e.EVENT_CD = 'VISIT' THEN e.EVENT_TS END) AS VISIT_TS
                   , MIN(CASE WHEN e.EVENT_CD = 'CART' THEN e.EVENT_TS END) AS CART_TS
                   , MIN(CASE WHEN e.EVENT_CD = 'ORDER' THEN e.EVENT_TS END) AS ORDER_TS
                   , MIN(CASE WHEN e.EVENT_CD = 'PAY' THEN e.EVENT_TS END) AS PAY_TS
                FROM EVENT_LOG e
               WHERE e.EVENT_TS >= TRUNC(SYSDATE) - 30
               GROUP BY
                     e.USER_ID
          )
          SELECT
                 ROUND(AVG(CASE WHEN f.CART_TS >= f.VISIT_TS THEN (CAST(f.CART_TS AS DATE) - CAST(f.VISIT_TS AS DATE)) * 1440 END), 1) AS VISIT_TO_CART_MIN
               , ROUND(AVG(CASE WHEN f.ORDER_TS >= f.CART_TS THEN (CAST(f.ORDER_TS AS DATE) - CAST(f.CART_TS AS DATE)) * 1440 END), 1) AS CART_TO_ORDER_MIN
               , ROUND(AVG(CASE WHEN f.PAY_TS >= f.ORDER_TS THEN (CAST(f.PAY_TS AS DATE) - CAST(f.ORDER_TS AS DATE)) * 1440 END), 1) AS ORDER_TO_PAY_MIN
               , ROUND(MAX(CASE WHEN f.CART_TS >= f.VISIT_TS THEN (CAST(f.CART_TS AS DATE) - CAST(f.VISIT_TS AS DATE)) * 1440 END)) AS MAX_VISIT_TO_CART_MIN
            FROM FIRSTS f""",
          """
          WITH FIRSTS AS (
              SELECT
                     e.USER_ID
                   , MIN(CASE WHEN e.EVENT_CD = 'VISIT' THEN e.EVENT_TS END) AS VISIT_TS
                   , MIN(CASE WHEN e.EVENT_CD = 'CART' THEN e.EVENT_TS END) AS CART_TS
                   , MIN(CASE WHEN e.EVENT_CD = 'ORDER' THEN e.EVENT_TS END) AS ORDER_TS
                   , MIN(CASE WHEN e.EVENT_CD = 'PAY' THEN e.EVENT_TS END) AS PAY_TS
                FROM EVENT_LOG e
               WHERE e.EVENT_TS >= CURRENT_DATE - 30
               GROUP BY
                     e.USER_ID
          )
          SELECT
                 ROUND(AVG(CASE WHEN f.CART_TS >= f.VISIT_TS THEN EXTRACT(EPOCH FROM f.CART_TS - f.VISIT_TS) / 60 END), 1) AS VISIT_TO_CART_MIN
               , ROUND(AVG(CASE WHEN f.ORDER_TS >= f.CART_TS THEN EXTRACT(EPOCH FROM f.ORDER_TS - f.CART_TS) / 60 END), 1) AS CART_TO_ORDER_MIN
               , ROUND(AVG(CASE WHEN f.PAY_TS >= f.ORDER_TS THEN EXTRACT(EPOCH FROM f.PAY_TS - f.ORDER_TS) / 60 END), 1) AS ORDER_TO_PAY_MIN
               , ROUND(MAX(CASE WHEN f.CART_TS >= f.VISIT_TS THEN EXTRACT(EPOCH FROM f.CART_TS - f.VISIT_TS) / 60 END)) AS MAX_VISIT_TO_CART_MIN
            FROM FIRSTS f"""),
      ex(FUNNEL, "날마다 전환율 추이 (방문한 사람 중 결제한 비율)", "최근 30일 날마다 방문한 사람 수, 그날 결제한 사람 수, 비율. 화면을 바꾼 날 앞뒤를 견줄 때 씁니다.",
          """
          SELECT
                 TRUNC(e.EVENT_TS) AS DT
               , COUNT(DISTINCT CASE WHEN e.EVENT_CD = 'VISIT' THEN e.USER_ID END) AS VISIT_USERS
               , COUNT(DISTINCT CASE WHEN e.EVENT_CD = 'PAY' THEN e.USER_ID END) AS PAY_USERS
               , ROUND(COUNT(DISTINCT CASE WHEN e.EVENT_CD = 'PAY' THEN e.USER_ID END) * 100.0
                      / NULLIF(COUNT(DISTINCT CASE WHEN e.EVENT_CD = 'VISIT' THEN e.USER_ID END), 0), 1) AS CONV_PCT
            FROM EVENT_LOG e
           WHERE e.EVENT_TS >= TRUNC(SYSDATE) - 29
           GROUP BY
                 TRUNC(e.EVENT_TS)
           ORDER BY
                 DT""",
          """
          SELECT
                 CAST(e.EVENT_TS AS DATE) AS DT
               , COUNT(DISTINCT CASE WHEN e.EVENT_CD = 'VISIT' THEN e.USER_ID END) AS VISIT_USERS
               , COUNT(DISTINCT CASE WHEN e.EVENT_CD = 'PAY' THEN e.USER_ID END) AS PAY_USERS
               , ROUND(COUNT(DISTINCT CASE WHEN e.EVENT_CD = 'PAY' THEN e.USER_ID END) * 100.0
                      / NULLIF(COUNT(DISTINCT CASE WHEN e.EVENT_CD = 'VISIT' THEN e.USER_ID END), 0), 1) AS CONV_PCT
            FROM EVENT_LOG e
           WHERE e.EVENT_TS >= CURRENT_DATE - 29
           GROUP BY
                 CAST(e.EVENT_TS AS DATE)
           ORDER BY
                 DT"""),
      ex(FUNNEL, "유입 경로별 퍼널 (경로마다 단계 사람 수)", "최근 30일, 들어온 경로(CHANNEL)마다 방문 · 장바구니 · 주문 · 결제 사람 수와 끝까지 간 비율. 어느 경로가 잘 사는지 봅니다.",
          """
          SELECT
                 e.CHANNEL
               , COUNT(DISTINCT CASE WHEN e.EVENT_CD = 'VISIT' THEN e.USER_ID END) AS VISIT_USERS
               , COUNT(DISTINCT CASE WHEN e.EVENT_CD = 'CART' THEN e.USER_ID END) AS CART_USERS
               , COUNT(DISTINCT CASE WHEN e.EVENT_CD = 'ORDER' THEN e.USER_ID END) AS ORDER_USERS
               , COUNT(DISTINCT CASE WHEN e.EVENT_CD = 'PAY' THEN e.USER_ID END) AS PAY_USERS
               , ROUND(COUNT(DISTINCT CASE WHEN e.EVENT_CD = 'PAY' THEN e.USER_ID END) * 100.0
                      / NULLIF(COUNT(DISTINCT CASE WHEN e.EVENT_CD = 'VISIT' THEN e.USER_ID END), 0), 1) AS TOTAL_PCT
            FROM EVENT_LOG e
           WHERE e.EVENT_TS >= TRUNC(SYSDATE) - 30
           GROUP BY
                 e.CHANNEL
           ORDER BY
                 TOTAL_PCT DESC""",
          """
          SELECT
                 e.CHANNEL
               , COUNT(DISTINCT CASE WHEN e.EVENT_CD = 'VISIT' THEN e.USER_ID END) AS VISIT_USERS
               , COUNT(DISTINCT CASE WHEN e.EVENT_CD = 'CART' THEN e.USER_ID END) AS CART_USERS
               , COUNT(DISTINCT CASE WHEN e.EVENT_CD = 'ORDER' THEN e.USER_ID END) AS ORDER_USERS
               , COUNT(DISTINCT CASE WHEN e.EVENT_CD = 'PAY' THEN e.USER_ID END) AS PAY_USERS
               , ROUND(COUNT(DISTINCT CASE WHEN e.EVENT_CD = 'PAY' THEN e.USER_ID END) * 100.0
                      / NULLIF(COUNT(DISTINCT CASE WHEN e.EVENT_CD = 'VISIT' THEN e.USER_ID END), 0), 1) AS TOTAL_PCT
            FROM EVENT_LOG e
           WHERE e.EVENT_TS >= CURRENT_DATE - 30
           GROUP BY
                 e.CHANNEL
           ORDER BY
                 TOTAL_PCT DESC"""),
      ex(FUNNEL, "장바구니만 담고 안 산 사람 (최근 7일)", "최근 7일 장바구니에 담았는데, 마지막으로 담은 뒤 주문이 없는 사람과 마지막 담은 시각. 다시 사라고 알릴 대상입니다.",
          """
          SELECT
                 e.USER_ID
               , MAX(e.EVENT_TS) AS LAST_CART_TS
            FROM EVENT_LOG e
           WHERE e.EVENT_CD = 'CART'
             AND e.EVENT_TS >= TRUNC(SYSDATE) - 7
           GROUP BY
                 e.USER_ID
          HAVING NOT EXISTS (
                     SELECT 1
                       FROM EVENT_LOG x
                      WHERE x.USER_ID = e.USER_ID
                        AND x.EVENT_CD = 'ORDER'
                        AND x.EVENT_TS >= MAX(e.EVENT_TS)
                 )
           ORDER BY
                 LAST_CART_TS DESC""",
          """
          SELECT
                 e.USER_ID
               , MAX(e.EVENT_TS) AS LAST_CART_TS
            FROM EVENT_LOG e
           WHERE e.EVENT_CD = 'CART'
             AND e.EVENT_TS >= CURRENT_DATE - 7
           GROUP BY
                 e.USER_ID
          HAVING NOT EXISTS (
                     SELECT 1
                       FROM EVENT_LOG x
                      WHERE x.USER_ID = e.USER_ID
                        AND x.EVENT_CD = 'ORDER'
                        AND x.EVENT_TS >= MAX(e.EVENT_TS)
                 )
           ORDER BY
                 LAST_CART_TS DESC"""),
      ex(ACTIVE, "날마다 쓴 사람 수 (DAU)", "최근 30일 날마다 한 번이라도 들어온 사람 수(같은 사람은 하루 한 번만 셈)와 이벤트 수.",
          """
          SELECT
                 TRUNC(e.EVENT_TS) AS DT
               , COUNT(DISTINCT e.USER_ID) AS DAU
               , COUNT(*) AS EVENTS
            FROM EVENT_LOG e
           WHERE e.EVENT_TS >= TRUNC(SYSDATE) - 29
           GROUP BY
                 TRUNC(e.EVENT_TS)
           ORDER BY
                 DT""",
          """
          SELECT
                 CAST(e.EVENT_TS AS DATE) AS DT
               , COUNT(DISTINCT e.USER_ID) AS DAU
               , COUNT(*) AS EVENTS
            FROM EVENT_LOG e
           WHERE e.EVENT_TS >= CURRENT_DATE - 29
           GROUP BY
                 CAST(e.EVENT_TS AS DATE)
           ORDER BY
                 DT"""),
      ex(ACTIVE, "주별 · 달별 쓴 사람 수 (WAU · MAU)", "최근 12주는 주마다, 최근 6개월은 달마다 들어온 사람 수를 한 결과에. 주 · 달은 칸 KIND 로 가립니다.",
          """
          SELECT
                 'WEEK' AS KIND
               , TO_CHAR(TRUNC(e.EVENT_TS, 'IW'), 'YYYY-MM-DD') AS PERIOD
               , COUNT(DISTINCT e.USER_ID) AS USERS
            FROM EVENT_LOG e
           WHERE e.EVENT_TS >= TRUNC(SYSDATE, 'IW') - 7 * 11
           GROUP BY
                 TO_CHAR(TRUNC(e.EVENT_TS, 'IW'), 'YYYY-MM-DD')
           UNION ALL
          SELECT
                 'MONTH'
               , TO_CHAR(e.EVENT_TS, 'YYYY-MM')
               , COUNT(DISTINCT e.USER_ID)
            FROM EVENT_LOG e
           WHERE e.EVENT_TS >= ADD_MONTHS(TRUNC(SYSDATE, 'MM'), -5)
           GROUP BY
                 TO_CHAR(e.EVENT_TS, 'YYYY-MM')
           ORDER BY
                 1
               , 2""",
          """
          SELECT
                 'WEEK' AS KIND
               , TO_CHAR(DATE_TRUNC('WEEK', e.EVENT_TS), 'YYYY-MM-DD') AS PERIOD
               , COUNT(DISTINCT e.USER_ID) AS USERS
            FROM EVENT_LOG e
           WHERE e.EVENT_TS >= CAST(DATE_TRUNC('WEEK', CURRENT_DATE) AS DATE) - 7 * 11
           GROUP BY
                 TO_CHAR(DATE_TRUNC('WEEK', e.EVENT_TS), 'YYYY-MM-DD')
           UNION ALL
          SELECT
                 'MONTH'
               , TO_CHAR(e.EVENT_TS, 'YYYY-MM')
               , COUNT(DISTINCT e.USER_ID)
            FROM EVENT_LOG e
           WHERE e.EVENT_TS >= DATE_TRUNC('MONTH', CURRENT_DATE) - INTERVAL '5 months'
           GROUP BY
                 TO_CHAR(e.EVENT_TS, 'YYYY-MM')
           ORDER BY
                 1
               , 2"""),
      ex(ACTIVE, "날마다 최근 7일 · 30일 안에 쓴 사람 수 (이동 활성)", "최근 30일 날마다, 그날까지 7일 · 30일 안에 한 번이라도 들어온 사람 수. 날짜를 먼저 만들고 기간 안의 이벤트를 붙입니다.",
          """
          WITH DAYS AS (
              SELECT
                     TRUNC(SYSDATE) - LEVEL + 1 AS DT
                FROM DUAL
             CONNECT BY LEVEL <= 30
          )
          SELECT
                 d.DT
               , COUNT(DISTINCT CASE WHEN e.EVENT_TS >= d.DT - 6 THEN e.USER_ID END) AS ACTIVE_7D
               , COUNT(DISTINCT e.USER_ID) AS ACTIVE_30D
            FROM DAYS d
               , EVENT_LOG e
           WHERE e.EVENT_TS >= d.DT - 29
             AND e.EVENT_TS < d.DT + 1
           GROUP BY
                 d.DT
           ORDER BY
                 d.DT""",
          """
          WITH DAYS AS (
              SELECT
                     CAST(g AS DATE) AS DT
                FROM GENERATE_SERIES(CURRENT_DATE - 29, CURRENT_DATE, INTERVAL '1 day') g
          )
          SELECT
                 d.DT
               , COUNT(DISTINCT CASE WHEN e.EVENT_TS >= d.DT - 6 THEN e.USER_ID END) AS ACTIVE_7D
               , COUNT(DISTINCT e.USER_ID) AS ACTIVE_30D
            FROM DAYS d
               , EVENT_LOG e
           WHERE e.EVENT_TS >= d.DT - 29
             AND e.EVENT_TS < d.DT + 1
           GROUP BY
                 d.DT
           ORDER BY
                 d.DT"""),
      ex(ACTIVE, "고착도 (하루 평균 쓴 사람 ÷ 한 달 쓴 사람)", "최근 30일 하루 평균 쓴 사람(DAU) ÷ 30일 동안 쓴 사람(MAU). 20% 면 한 달에 쓰는 사람이 평균 6일쯤 들어온다는 뜻입니다. 아무도 안 온 날도 30일에 넣어 나눕니다.",
          """
          WITH DAILY AS (
              SELECT
                     TRUNC(e.EVENT_TS) AS DT
                   , COUNT(DISTINCT e.USER_ID) AS DAU
                FROM EVENT_LOG e
               WHERE e.EVENT_TS >= TRUNC(SYSDATE) - 29
               GROUP BY
                     TRUNC(e.EVENT_TS)
          )
          , MONTHLY AS (
              SELECT
                     COUNT(DISTINCT e.USER_ID) AS MAU
                FROM EVENT_LOG e
               WHERE e.EVENT_TS >= TRUNC(SYSDATE) - 29
          )
          SELECT
                 ROUND(SUM(d.DAU) / 30, 1) AS AVG_DAU
               , m.MAU
               , ROUND(SUM(d.DAU) / 30 * 100 / NULLIF(m.MAU, 0), 1) AS STICKINESS_PCT
            FROM DAILY d
               , MONTHLY m
           GROUP BY
                 m.MAU""",
          """
          WITH DAILY AS (
              SELECT
                     CAST(e.EVENT_TS AS DATE) AS DT
                   , COUNT(DISTINCT e.USER_ID) AS DAU
                FROM EVENT_LOG e
               WHERE e.EVENT_TS >= CURRENT_DATE - 29
               GROUP BY
                     CAST(e.EVENT_TS AS DATE)
          )
          , MONTHLY AS (
              SELECT
                     COUNT(DISTINCT e.USER_ID) AS MAU
                FROM EVENT_LOG e
               WHERE e.EVENT_TS >= CURRENT_DATE - 29
          )
          SELECT
                 ROUND(SUM(d.DAU) / 30.0, 1) AS AVG_DAU
               , m.MAU
               , ROUND(SUM(d.DAU) / 30.0 * 100 / NULLIF(m.MAU, 0), 1) AS STICKINESS_PCT
            FROM DAILY d
               , MONTHLY m
           GROUP BY
                 m.MAU"""),
      ex(ACTIVE, "날마다 처음 온 사람 · 다시 온 사람", "최근 30일 날마다 들어온 사람을, 그날이 처음인 사람과 전에도 왔던 사람으로 나눠 셉니다.",
          """
          WITH FIRST_DAY AS (
              SELECT
                     e.USER_ID
                   , MIN(TRUNC(e.EVENT_TS)) AS FIRST_DT
                FROM EVENT_LOG e
               GROUP BY
                     e.USER_ID
          )
          , DAILY AS (
              SELECT DISTINCT
                     e.USER_ID
                   , TRUNC(e.EVENT_TS) AS DT
                FROM EVENT_LOG e
               WHERE e.EVENT_TS >= TRUNC(SYSDATE) - 29
          )
          SELECT
                 d.DT
               , COUNT(CASE WHEN d.DT = f.FIRST_DT THEN 1 END) AS NEW_USERS
               , COUNT(CASE WHEN d.DT > f.FIRST_DT THEN 1 END) AS RETURN_USERS
            FROM DAILY d
               , FIRST_DAY f
           WHERE f.USER_ID = d.USER_ID
           GROUP BY
                 d.DT
           ORDER BY
                 d.DT""",
          """
          WITH FIRST_DAY AS (
              SELECT
                     e.USER_ID
                   , MIN(CAST(e.EVENT_TS AS DATE)) AS FIRST_DT
                FROM EVENT_LOG e
               GROUP BY
                     e.USER_ID
          )
          , DAILY AS (
              SELECT DISTINCT
                     e.USER_ID
                   , CAST(e.EVENT_TS AS DATE) AS DT
                FROM EVENT_LOG e
               WHERE e.EVENT_TS >= CURRENT_DATE - 29
          )
          SELECT
                 d.DT
               , COUNT(CASE WHEN d.DT = f.FIRST_DT THEN 1 END) AS NEW_USERS
               , COUNT(CASE WHEN d.DT > f.FIRST_DT THEN 1 END) AS RETURN_USERS
            FROM DAILY d
               , FIRST_DAY f
           WHERE f.USER_ID = d.USER_ID
           GROUP BY
                 d.DT
           ORDER BY
                 d.DT"""),
      ex(ACTIVE, "사람마다 처음 · 마지막 온 날, 온 날 수", "사람마다 처음 온 날, 마지막 온 날, 들어온 날 수, 이벤트 수, 들어온 날 하루 평균 이벤트 수. 자주 오는 순 50명.",
          """
          SELECT
                 e.USER_ID
               , MIN(TRUNC(e.EVENT_TS)) AS FIRST_DT
               , MAX(TRUNC(e.EVENT_TS)) AS LAST_DT
               , COUNT(DISTINCT TRUNC(e.EVENT_TS)) AS ACTIVE_DAYS
               , COUNT(*) AS EVENTS
               , ROUND(COUNT(*) / COUNT(DISTINCT TRUNC(e.EVENT_TS)), 1) AS EVENTS_PER_DAY
            FROM EVENT_LOG e
           GROUP BY
                 e.USER_ID
           ORDER BY
                 ACTIVE_DAYS DESC
               , e.USER_ID
           FETCH FIRST 50 ROWS ONLY""",
          """
          SELECT
                 e.USER_ID
               , MIN(CAST(e.EVENT_TS AS DATE)) AS FIRST_DT
               , MAX(CAST(e.EVENT_TS AS DATE)) AS LAST_DT
               , COUNT(DISTINCT CAST(e.EVENT_TS AS DATE)) AS ACTIVE_DAYS
               , COUNT(*) AS EVENTS
               , ROUND(COUNT(*) * 1.0 / COUNT(DISTINCT CAST(e.EVENT_TS AS DATE)), 1) AS EVENTS_PER_DAY
            FROM EVENT_LOG e
           GROUP BY
                 e.USER_ID
           ORDER BY
                 ACTIVE_DAYS DESC
               , e.USER_ID
           LIMIT 50"""),
      ex(ACTIVE, "날마다 가장 바쁜 시간 (피크 시간)", "최근 14일 날마다 이벤트가 가장 많았던 시(0~23)와 그 건수. 같은 건수면 이른 시간.",
          """
          WITH HOURLY AS (
              SELECT
                     TRUNC(e.EVENT_TS) AS DT
                   , EXTRACT(HOUR FROM e.EVENT_TS) AS HH
                   , COUNT(*) AS CNT
                FROM EVENT_LOG e
               WHERE e.EVENT_TS >= TRUNC(SYSDATE) - 13
               GROUP BY
                     TRUNC(e.EVENT_TS)
                   , EXTRACT(HOUR FROM e.EVENT_TS)
          )
          , RANKED AS (
              SELECT
                     h.DT
                   , h.HH
                   , h.CNT
                   , ROW_NUMBER() OVER (PARTITION BY h.DT ORDER BY h.CNT DESC, h.HH) AS RN
                FROM HOURLY h
          )
          SELECT
                 r.DT
               , r.HH AS PEAK_HOUR
               , r.CNT
            FROM RANKED r
           WHERE r.RN = 1
           ORDER BY
                 r.DT""",
          """
          WITH HOURLY AS (
              SELECT
                     CAST(e.EVENT_TS AS DATE) AS DT
                   , EXTRACT(HOUR FROM e.EVENT_TS) AS HH
                   , COUNT(*) AS CNT
                FROM EVENT_LOG e
               WHERE e.EVENT_TS >= CURRENT_DATE - 13
               GROUP BY
                     CAST(e.EVENT_TS AS DATE)
                   , EXTRACT(HOUR FROM e.EVENT_TS)
          )
          , RANKED AS (
              SELECT
                     h.DT
                   , h.HH
                   , h.CNT
                   , ROW_NUMBER() OVER (PARTITION BY h.DT ORDER BY h.CNT DESC, h.HH) AS RN
                FROM HOURLY h
          )
          SELECT
                 r.DT
               , r.HH AS PEAK_HOUR
               , r.CNT
            FROM RANKED r
           WHERE r.RN = 1
           ORDER BY
                 r.DT"""),
      ex(ACTIVE, "같은 시각에 함께 접속한 최대 인원 (날마다)", "접속 시작은 +1, 끝은 −1 로 시각 순으로 쌓으면 그 순간 접속자 수입니다. 최근 14일 날마다 가장 많았던 수. 같은 시각이면 끝을 먼저 뺍니다.",
          """
          WITH MOVES AS (
              SELECT
                     s.START_TS AS TS
                   , 1 AS DELTA
                FROM USER_SESSION s
               UNION ALL
              SELECT
                     s.END_TS
                   , -1
                FROM USER_SESSION s
          )
          , RUNNING AS (
              SELECT
                     m.TS
                   , SUM(m.DELTA) OVER (ORDER BY m.TS, m.DELTA ROWS UNBOUNDED PRECEDING) AS NOW_CNT
                FROM MOVES m
          )
          SELECT
                 TRUNC(r.TS) AS DT
               , MAX(r.NOW_CNT) AS PEAK_USERS
            FROM RUNNING r
           WHERE r.TS >= TRUNC(SYSDATE) - 13
           GROUP BY
                 TRUNC(r.TS)
           ORDER BY
                 DT""",
          """
          WITH MOVES AS (
              SELECT
                     s.START_TS AS TS
                   , 1 AS DELTA
                FROM USER_SESSION s
               UNION ALL
              SELECT
                     s.END_TS
                   , -1
                FROM USER_SESSION s
          )
          , RUNNING AS (
              SELECT
                     m.TS
                   , SUM(m.DELTA) OVER (ORDER BY m.TS, m.DELTA ROWS UNBOUNDED PRECEDING) AS NOW_CNT
                FROM MOVES m
          )
          SELECT
                 CAST(r.TS AS DATE) AS DT
               , MAX(r.NOW_CNT) AS PEAK_USERS
            FROM RUNNING r
           WHERE r.TS >= CURRENT_DATE - 13
           GROUP BY
                 CAST(r.TS AS DATE)
           ORDER BY
                 DT"""),
      ex(ACTIVE, "안 온 지 얼마나 됐나 (휴면 사용자 구간)", "사람마다 마지막으로 온 날에서 오늘까지 날 수를 7일 안 · 8~30일 · 31~90일 · 90일 넘음으로 묶어 사람 수.",
          """
          WITH LAST_SEEN AS (
              SELECT
                     e.USER_ID
                   , TRUNC(SYSDATE) - MAX(TRUNC(e.EVENT_TS)) AS IDLE_DAYS
                FROM EVENT_LOG e
               GROUP BY
                     e.USER_ID
          )
          SELECT
                 CASE
                      WHEN l.IDLE_DAYS <= 7 THEN '1) 7일 안'
                      WHEN l.IDLE_DAYS <= 30 THEN '2) 8~30일'
                      WHEN l.IDLE_DAYS <= 90 THEN '3) 31~90일'
                      ELSE '4) 90일 넘음'
                 END AS IDLE_BAND
               , COUNT(*) AS USERS
            FROM LAST_SEEN l
           GROUP BY
                 CASE
                      WHEN l.IDLE_DAYS <= 7 THEN '1) 7일 안'
                      WHEN l.IDLE_DAYS <= 30 THEN '2) 8~30일'
                      WHEN l.IDLE_DAYS <= 90 THEN '3) 31~90일'
                      ELSE '4) 90일 넘음'
                 END
           ORDER BY
                 IDLE_BAND""",
          """
          WITH LAST_SEEN AS (
              SELECT
                     e.USER_ID
                   , MAX(CAST(e.EVENT_TS AS DATE)) AS LAST_DT
                FROM EVENT_LOG e
               GROUP BY
                     e.USER_ID
          )
          SELECT
                 CASE
                      WHEN CURRENT_DATE - l.LAST_DT <= 7 THEN '1) 7일 안'
                      WHEN CURRENT_DATE - l.LAST_DT <= 30 THEN '2) 8~30일'
                      WHEN CURRENT_DATE - l.LAST_DT <= 90 THEN '3) 31~90일'
                      ELSE '4) 90일 넘음'
                 END AS IDLE_BAND
               , COUNT(*) AS USERS
            FROM LAST_SEEN l
           GROUP BY
                 CASE
                      WHEN CURRENT_DATE - l.LAST_DT <= 7 THEN '1) 7일 안'
                      WHEN CURRENT_DATE - l.LAST_DT <= 30 THEN '2) 8~30일'
                      WHEN CURRENT_DATE - l.LAST_DT <= 90 THEN '3) 31~90일'
                      ELSE '4) 90일 넘음'
                 END
           ORDER BY
                 IDLE_BAND"""),
      ex(CROSS, "올해 · 작년 · 재작년을 달마다 나란히", "1 ~ 12월을 줄로, 세 해를 칸으로 놓아 같은 달끼리 견줍니다. 빈 달은 0 입니다.",
          """
          SELECT
                 EXTRACT(MONTH FROM o.ORDER_DT) AS MM
               , SUM(CASE WHEN EXTRACT(YEAR FROM o.ORDER_DT) = EXTRACT(YEAR FROM SYSDATE) THEN o.AMOUNT ELSE 0 END) AS THIS_YEAR
               , SUM(CASE WHEN EXTRACT(YEAR FROM o.ORDER_DT) = EXTRACT(YEAR FROM SYSDATE) - 1 THEN o.AMOUNT ELSE 0 END) AS LAST_YEAR
               , SUM(CASE WHEN EXTRACT(YEAR FROM o.ORDER_DT) = EXTRACT(YEAR FROM SYSDATE) - 2 THEN o.AMOUNT ELSE 0 END) AS TWO_YEARS_AGO
            FROM ORDERS o
           WHERE o.ORDER_DT >= ADD_MONTHS(TRUNC(SYSDATE, 'YYYY'), -24)
           GROUP BY
                 EXTRACT(MONTH FROM o.ORDER_DT)
           ORDER BY
                 MM""",
          """
          SELECT
                 EXTRACT(MONTH FROM o.ORDER_DT) AS MM
               , SUM(CASE WHEN EXTRACT(YEAR FROM o.ORDER_DT) = EXTRACT(YEAR FROM CURRENT_DATE) THEN o.AMOUNT ELSE 0 END) AS THIS_YEAR
               , SUM(CASE WHEN EXTRACT(YEAR FROM o.ORDER_DT) = EXTRACT(YEAR FROM CURRENT_DATE) - 1 THEN o.AMOUNT ELSE 0 END) AS LAST_YEAR
               , SUM(CASE WHEN EXTRACT(YEAR FROM o.ORDER_DT) = EXTRACT(YEAR FROM CURRENT_DATE) - 2 THEN o.AMOUNT ELSE 0 END) AS TWO_YEARS_AGO
            FROM ORDERS o
           WHERE o.ORDER_DT >= DATE_TRUNC('YEAR', CURRENT_DATE) - INTERVAL '2 years'
           GROUP BY
                 EXTRACT(MONTH FROM o.ORDER_DT)
           ORDER BY
                 MM"""),
      ex(CROSS, "칸마다 건수와 금액 둘 다 (달 × 채널)", "달을 줄로, 채널마다 건수 · 금액 두 칸씩. 최근 6개월.",
          """
          SELECT
                 TO_CHAR(o.ORDER_DT, 'YYYY-MM') AS YM
               , COUNT(CASE WHEN o.CHANNEL = 'WEB' THEN 1 END) AS WEB_CNT
               , SUM(CASE WHEN o.CHANNEL = 'WEB' THEN o.AMOUNT ELSE 0 END) AS WEB_AMT
               , COUNT(CASE WHEN o.CHANNEL = 'APP' THEN 1 END) AS APP_CNT
               , SUM(CASE WHEN o.CHANNEL = 'APP' THEN o.AMOUNT ELSE 0 END) AS APP_AMT
               , COUNT(CASE WHEN o.CHANNEL = 'SHOP' THEN 1 END) AS SHOP_CNT
               , SUM(CASE WHEN o.CHANNEL = 'SHOP' THEN o.AMOUNT ELSE 0 END) AS SHOP_AMT
            FROM ORDERS o
           WHERE o.ORDER_DT >= ADD_MONTHS(TRUNC(SYSDATE, 'MM'), -5)
           GROUP BY
                 TO_CHAR(o.ORDER_DT, 'YYYY-MM')
           ORDER BY
                 YM""",
          """
          SELECT
                 TO_CHAR(o.ORDER_DT, 'YYYY-MM') AS YM
               , COUNT(CASE WHEN o.CHANNEL = 'WEB' THEN 1 END) AS WEB_CNT
               , SUM(CASE WHEN o.CHANNEL = 'WEB' THEN o.AMOUNT ELSE 0 END) AS WEB_AMT
               , COUNT(CASE WHEN o.CHANNEL = 'APP' THEN 1 END) AS APP_CNT
               , SUM(CASE WHEN o.CHANNEL = 'APP' THEN o.AMOUNT ELSE 0 END) AS APP_AMT
               , COUNT(CASE WHEN o.CHANNEL = 'SHOP' THEN 1 END) AS SHOP_CNT
               , SUM(CASE WHEN o.CHANNEL = 'SHOP' THEN o.AMOUNT ELSE 0 END) AS SHOP_AMT
            FROM ORDERS o
           WHERE o.ORDER_DT >= DATE_TRUNC('MONTH', CURRENT_DATE) - INTERVAL '5 months'
           GROUP BY
                 TO_CHAR(o.ORDER_DT, 'YYYY-MM')
           ORDER BY
                 YM"""),
      same(CROSS, "달마다 1 · 2 · 3등을 한 줄에", "달마다 금액 위 3 고객을 「1등 · 금액 · 2등 · 금액 · 3등 · 금액」 칸으로 펼칩니다. 대시보드 순위 표에 그대로 씁니다.",
          """
          WITH RANKED AS (
              SELECT
                     TO_CHAR(o.ORDER_DT, 'YYYY-MM') AS YM
                   , o.CUST_ID
                   , SUM(o.AMOUNT) AS AMT
                   , ROW_NUMBER() OVER (PARTITION BY TO_CHAR(o.ORDER_DT, 'YYYY-MM') ORDER BY SUM(o.AMOUNT) DESC, o.CUST_ID) AS RN
                FROM ORDERS o
               GROUP BY
                     TO_CHAR(o.ORDER_DT, 'YYYY-MM')
                   , o.CUST_ID
          )
          SELECT
                 r.YM
               , MAX(CASE WHEN r.RN = 1 THEN r.CUST_ID END) AS TOP1
               , MAX(CASE WHEN r.RN = 1 THEN r.AMT END) AS TOP1_AMT
               , MAX(CASE WHEN r.RN = 2 THEN r.CUST_ID END) AS TOP2
               , MAX(CASE WHEN r.RN = 2 THEN r.AMT END) AS TOP2_AMT
               , MAX(CASE WHEN r.RN = 3 THEN r.CUST_ID END) AS TOP3
               , MAX(CASE WHEN r.RN = 3 THEN r.AMT END) AS TOP3_AMT
            FROM RANKED r
           WHERE r.RN <= 3
           GROUP BY
                 r.YM
           ORDER BY
                 r.YM"""),
      ex(CROSS, "이번 주 vs 지난주 요일마다 나란히", "월 ~ 일을 줄로, 이번 주 · 지난주 금액을 칸으로. 아직 안 온 요일은 이번 주가 0 입니다.",
          """
          SELECT
                 TRUNC(o.ORDER_DT) - TRUNC(o.ORDER_DT, 'IW') + 1 AS DOW
               , SUM(CASE WHEN o.ORDER_DT >= TRUNC(SYSDATE, 'IW') THEN o.AMOUNT ELSE 0 END) AS THIS_WEEK
               , SUM(CASE WHEN o.ORDER_DT < TRUNC(SYSDATE, 'IW') THEN o.AMOUNT ELSE 0 END) AS LAST_WEEK
            FROM ORDERS o
           WHERE o.ORDER_DT >= TRUNC(SYSDATE, 'IW') - 7
             AND o.ORDER_DT < TRUNC(SYSDATE, 'IW') + 7
           GROUP BY
                 TRUNC(o.ORDER_DT) - TRUNC(o.ORDER_DT, 'IW') + 1
           ORDER BY
                 DOW""",
          """
          SELECT
                 EXTRACT(ISODOW FROM o.ORDER_DT) AS DOW
               , SUM(CASE WHEN o.ORDER_DT >= DATE_TRUNC('WEEK', CURRENT_DATE) THEN o.AMOUNT ELSE 0 END) AS THIS_WEEK
               , SUM(CASE WHEN o.ORDER_DT < DATE_TRUNC('WEEK', CURRENT_DATE) THEN o.AMOUNT ELSE 0 END) AS LAST_WEEK
            FROM ORDERS o
           WHERE o.ORDER_DT >= CAST(DATE_TRUNC('WEEK', CURRENT_DATE) AS DATE) - 7
             AND o.ORDER_DT < CAST(DATE_TRUNC('WEEK', CURRENT_DATE) AS DATE) + 7
           GROUP BY
                 EXTRACT(ISODOW FROM o.ORDER_DT)
           ORDER BY
                 DOW"""),
      ex(SUBTOTAL, "연 · 분기 · 월 소계를 한 번에 (날짜 ROLLUP)", "최근 2년 달마다 합계 아래에 분기 소계, 연 소계, 맨 끝에 총계. ROW_KIND 칸이 어느 줄인지 알려 줍니다.",
          """
          WITH BASE AS (
              SELECT
                     EXTRACT(YEAR FROM o.ORDER_DT) AS YY
                   , FLOOR((EXTRACT(MONTH FROM o.ORDER_DT) - 1) / 3) + 1 AS QQ
                   , EXTRACT(MONTH FROM o.ORDER_DT) AS MM
                   , o.AMOUNT
                FROM ORDERS o
               WHERE o.ORDER_DT >= ADD_MONTHS(TRUNC(SYSDATE, 'YYYY'), -12)
          )
          SELECT
                 b.YY
               , b.QQ
               , b.MM
               , CASE
                      WHEN GROUPING(b.YY) = 1 THEN '총계'
                      WHEN GROUPING(b.QQ) = 1 THEN '연 소계'
                      WHEN GROUPING(b.MM) = 1 THEN '분기 소계'
                 END AS ROW_KIND
               , COUNT(*) AS CNT
               , SUM(b.AMOUNT) AS AMT
            FROM BASE b
           GROUP BY
                 ROLLUP(b.YY, b.QQ, b.MM)
           ORDER BY
                 GROUPING(b.YY)
               , b.YY
               , GROUPING(b.QQ)
               , b.QQ
               , GROUPING(b.MM)
               , b.MM""",
          """
          WITH BASE AS (
              SELECT
                     EXTRACT(YEAR FROM o.ORDER_DT) AS YY
                   , FLOOR((EXTRACT(MONTH FROM o.ORDER_DT) - 1) / 3) + 1 AS QQ
                   , EXTRACT(MONTH FROM o.ORDER_DT) AS MM
                   , o.AMOUNT
                FROM ORDERS o
               WHERE o.ORDER_DT >= DATE_TRUNC('YEAR', CURRENT_DATE) - INTERVAL '1 year'
          )
          SELECT
                 b.YY
               , b.QQ
               , b.MM
               , CASE
                      WHEN GROUPING(b.YY) = 1 THEN '총계'
                      WHEN GROUPING(b.QQ) = 1 THEN '연 소계'
                      WHEN GROUPING(b.MM) = 1 THEN '분기 소계'
                 END AS ROW_KIND
               , COUNT(*) AS CNT
               , SUM(b.AMOUNT) AS AMT
            FROM BASE b
           GROUP BY
                 ROLLUP(b.YY, b.QQ, b.MM)
           ORDER BY
                 GROUPING(b.YY)
               , b.YY
               , GROUPING(b.QQ)
               , b.QQ
               , GROUPING(b.MM)
               , b.MM"""),
      same(SUBTOTAL, "지역은 늘 나누고 등급만 소계 (부분 ROLLUP)", "GROUP BY 지역, ROLLUP(등급) 은 지역마다 등급별 줄과 그 지역 소계만 붙이고 전체 총계는 안 붙입니다.",
          """
          SELECT
                 c.REGION
               , CASE WHEN GROUPING(c.GRADE) = 1 THEN '소계' ELSE c.GRADE END AS GRADE
               , COUNT(*) AS CNT
               , SUM(o.AMOUNT) AS AMT
            FROM ORDERS o
               , CUSTOMER c
           WHERE o.CUST_ID = c.CUST_ID
           GROUP BY
                 c.REGION
               , ROLLUP(c.GRADE)
           ORDER BY
                 c.REGION
               , GROUPING(c.GRADE)
               , c.GRADE"""),
      same(SUBTOTAL, "소계 줄과 소계 안 비율 함께", "지역 · 등급 금액에 지역 소계 · 총계 줄을 붙이고, 줄마다 그 지역 소계 중 몇 % 인지. 소계 줄은 100 입니다.",
          """
          WITH R AS (
              SELECT
                     c.REGION
                   , c.GRADE
                   , GROUPING(c.REGION) AS G_REGION
                   , GROUPING(c.GRADE) AS G_GRADE
                   , SUM(o.AMOUNT) AS AMT
                FROM ORDERS o
                   , CUSTOMER c
               WHERE o.CUST_ID = c.CUST_ID
               GROUP BY
                     ROLLUP(c.REGION, c.GRADE)
          )
          SELECT
                 CASE WHEN r.G_REGION = 1 THEN '총계' ELSE r.REGION END AS REGION
               , CASE WHEN r.G_REGION = 1 THEN NULL WHEN r.G_GRADE = 1 THEN '소계' ELSE r.GRADE END AS GRADE
               , r.AMT
               , ROUND(r.AMT * 100 / MAX(CASE WHEN r.G_GRADE = 1 THEN r.AMT END) OVER (PARTITION BY r.REGION, r.G_REGION), 1) AS PCT_OF_SUBTOTAL
            FROM R r
           ORDER BY
                 r.G_REGION
               , r.REGION
               , r.G_GRADE
               , r.GRADE"""),
      ex(GAPS, "모든 날짜 × 모든 채널을 0 까지 채우기", "최근 14일 × 채널 모든 짝을 먼저 만들고 주문을 붙입니다. 어떤 날 어떤 채널에 주문이 없어도 0 줄이 나와 선 그래프가 끊기지 않습니다.",
          """
          WITH DAYS AS (
              SELECT
                     TRUNC(SYSDATE) - LEVEL + 1 AS DT
                FROM DUAL
             CONNECT BY LEVEL <= 14
          )
          , CHANNELS AS (
              SELECT DISTINCT
                     o.CHANNEL
                FROM ORDERS o
          )
          SELECT
                 d.DT
               , ch.CHANNEL
               , COUNT(o.ORDER_ID) AS CNT
               , NVL(SUM(o.AMOUNT), 0) AS AMT
            FROM DAYS d
               , CHANNELS ch
               , ORDERS o
           WHERE o.ORDER_DT(+) >= d.DT
             AND o.ORDER_DT(+) < d.DT + 1
             AND o.CHANNEL(+) = ch.CHANNEL
           GROUP BY
                 d.DT
               , ch.CHANNEL
           ORDER BY
                 d.DT
               , ch.CHANNEL""",
          """
          WITH DAYS AS (
              SELECT
                     CAST(g AS DATE) AS DT
                FROM GENERATE_SERIES(CURRENT_DATE - 13, CURRENT_DATE, INTERVAL '1 day') g
          )
          , CHANNELS AS (
              SELECT DISTINCT
                     o.CHANNEL
                FROM ORDERS o
          )
          SELECT
                 d.DT
               , ch.CHANNEL
               , COUNT(o.ORDER_ID) AS CNT
               , COALESCE(SUM(o.AMOUNT), 0) AS AMT
            FROM DAYS d
           CROSS JOIN CHANNELS ch
            LEFT JOIN ORDERS o
              ON o.ORDER_DT >= d.DT
             AND o.ORDER_DT < d.DT + 1
             AND o.CHANNEL = ch.CHANNEL
           GROUP BY
                 d.DT
               , ch.CHANNEL
           ORDER BY
                 d.DT
               , ch.CHANNEL"""),
      ex(GAPS, "주문이 하나도 없던 날 찾기 (최근 90일)", "최근 90일 날짜 중 주문이 한 건도 없는 날과 요일. 시스템이 멈췄던 날 · 데이터가 빠진 날을 찾습니다.",
          """
          WITH DAYS AS (
              SELECT
                     TRUNC(SYSDATE) - LEVEL + 1 AS DT
                FROM DUAL
             CONNECT BY LEVEL <= 90
          )
          SELECT
                 d.DT
               , TO_CHAR(d.DT, 'Dy') AS DOW
            FROM DAYS d
           WHERE NOT EXISTS (
                     SELECT 1
                       FROM ORDERS o
                      WHERE o.ORDER_DT >= d.DT
                        AND o.ORDER_DT < d.DT + 1
                 )
           ORDER BY
                 d.DT""",
          """
          WITH DAYS AS (
              SELECT
                     CAST(g AS DATE) AS DT
                FROM GENERATE_SERIES(CURRENT_DATE - 89, CURRENT_DATE, INTERVAL '1 day') g
          )
          SELECT
                 d.DT
               , TO_CHAR(d.DT, 'Dy') AS DOW
            FROM DAYS d
           WHERE NOT EXISTS (
                     SELECT 1
                       FROM ORDERS o
                      WHERE o.ORDER_DT >= d.DT
                        AND o.ORDER_DT < d.DT + 1
                 )
           ORDER BY
                 d.DT"""),
      ex(GAPS, "부품이 안 팔린 기간 (팔린 날 사이 빈 구간)", "부품 하나가 팔린 날을 차례로 놓고, 다음 팔린 날까지 하루 넘게 빈 구간의 시작 · 끝 · 날 수. 오래 빈 순서로.",
          """
          WITH SOLD AS (
              SELECT DISTINCT
                     TRUNC(o.ORDER_DT) AS DT
                FROM ORDERS o
                   , ORDER_ITEM i
               WHERE i.ORDER_ID = o.ORDER_ID
                 AND i.PART_NO = :partNo
          )
          , NEXTS AS (
              SELECT
                     s.DT
                   , LEAD(s.DT) OVER (ORDER BY s.DT) AS NEXT_DT
                FROM SOLD s
          )
          SELECT
                 n.DT + 1 AS GAP_FROM
               , n.NEXT_DT - 1 AS GAP_TO
               , n.NEXT_DT - n.DT - 1 AS GAP_DAYS
            FROM NEXTS n
           WHERE n.NEXT_DT - n.DT > 1
           ORDER BY
                 GAP_DAYS DESC
               , GAP_FROM""",
          """
          WITH SOLD AS (
              SELECT DISTINCT
                     o.ORDER_DT AS DT
                FROM ORDERS o
                   , ORDER_ITEM i
               WHERE i.ORDER_ID = o.ORDER_ID
                 AND i.PART_NO = :partNo
          )
          , NEXTS AS (
              SELECT
                     s.DT
                   , LEAD(s.DT) OVER (ORDER BY s.DT) AS NEXT_DT
                FROM SOLD s
          )
          SELECT
                 n.DT + 1 AS GAP_FROM
               , n.NEXT_DT - 1 AS GAP_TO
               , n.NEXT_DT - n.DT - 1 AS GAP_DAYS
            FROM NEXTS n
           WHERE n.NEXT_DT - n.DT > 1
           ORDER BY
                 GAP_DAYS DESC
               , GAP_FROM"""),
      ex(GAPS, "며칠 연속으로 들어왔나 (가장 긴 연속 접속)", "사람마다 들어온 날을 줄 세워 「날짜 − 줄 번호」가 같은 날끼리 한 연속 구간입니다. 가장 긴 연속 기록 위 20명.",
          """
          WITH DAYS_ON AS (
              SELECT DISTINCT
                     e.USER_ID
                   , TRUNC(e.EVENT_TS) AS DT
                FROM EVENT_LOG e
          )
          , GROUPED AS (
              SELECT
                     d.USER_ID
                   , d.DT
                   , d.DT - ROW_NUMBER() OVER (PARTITION BY d.USER_ID ORDER BY d.DT) AS GRP
                FROM DAYS_ON d
          )
          , STREAKS AS (
              SELECT
                     g.USER_ID
                   , MIN(g.DT) AS FROM_DT
                   , MAX(g.DT) AS TO_DT
                   , COUNT(*) AS DAYS
                   , ROW_NUMBER() OVER (PARTITION BY g.USER_ID ORDER BY COUNT(*) DESC, MIN(g.DT) DESC) AS RN
                FROM GROUPED g
               GROUP BY
                     g.USER_ID
                   , g.GRP
          )
          SELECT
                 s.USER_ID
               , s.DAYS AS LONGEST_DAYS
               , s.FROM_DT
               , s.TO_DT
            FROM STREAKS s
           WHERE s.RN = 1
           ORDER BY
                 s.DAYS DESC
               , s.USER_ID
           FETCH FIRST 20 ROWS ONLY""",
          """
          WITH DAYS_ON AS (
              SELECT DISTINCT
                     e.USER_ID
                   , CAST(e.EVENT_TS AS DATE) AS DT
                FROM EVENT_LOG e
          )
          , GROUPED AS (
              SELECT
                     d.USER_ID
                   , d.DT
                   , d.DT - CAST(ROW_NUMBER() OVER (PARTITION BY d.USER_ID ORDER BY d.DT) AS INTEGER) AS GRP
                FROM DAYS_ON d
          )
          , STREAKS AS (
              SELECT
                     g.USER_ID
                   , MIN(g.DT) AS FROM_DT
                   , MAX(g.DT) AS TO_DT
                   , COUNT(*) AS DAYS
                   , ROW_NUMBER() OVER (PARTITION BY g.USER_ID ORDER BY COUNT(*) DESC, MIN(g.DT) DESC) AS RN
                FROM GROUPED g
               GROUP BY
                     g.USER_ID
                   , g.GRP
          )
          SELECT
                 s.USER_ID
               , s.DAYS AS LONGEST_DAYS
               , s.FROM_DT
               , s.TO_DT
            FROM STREAKS s
           WHERE s.RN = 1
           ORDER BY
                 s.DAYS DESC
               , s.USER_ID
           LIMIT 20"""),
      ex(GAPS, "조건 맞는 날이 이어진 구간 (하루 100만 원 넘은 연속 구간)", "날마다 금액이 100만 원을 넘었는지 표시하고, 넘은 날이 이틀 넘게 이어진 구간의 시작 · 끝 · 날 수 · 합계. 주문 있는 날끼리 이어 봅니다.",
          """
          WITH DAILY AS (
              SELECT
                     TRUNC(o.ORDER_DT) AS DT
                   , SUM(o.AMOUNT) AS AMT
                FROM ORDERS o
               GROUP BY
                     TRUNC(o.ORDER_DT)
          )
          , FLAGGED AS (
              SELECT
                     y.DT
                   , y.AMT
                   , CASE WHEN y.AMT > 1000000 THEN 1 ELSE 0 END AS HIT
                   , ROW_NUMBER() OVER (ORDER BY y.DT)
                   - ROW_NUMBER() OVER (PARTITION BY CASE WHEN y.AMT > 1000000 THEN 1 ELSE 0 END ORDER BY y.DT) AS GRP
                FROM DAILY y
          )
          SELECT
                 MIN(f.DT) AS FROM_DT
               , MAX(f.DT) AS TO_DT
               , COUNT(*) AS DAYS
               , SUM(f.AMT) AS AMT
            FROM FLAGGED f
           WHERE f.HIT = 1
           GROUP BY
                 f.GRP
          HAVING COUNT(*) >= 2
           ORDER BY
                 DAYS DESC
               , FROM_DT DESC""",
          """
          WITH DAILY AS (
              SELECT
                     o.ORDER_DT AS DT
                   , SUM(o.AMOUNT) AS AMT
                FROM ORDERS o
               GROUP BY
                     o.ORDER_DT
          )
          , FLAGGED AS (
              SELECT
                     y.DT
                   , y.AMT
                   , CASE WHEN y.AMT > 1000000 THEN 1 ELSE 0 END AS HIT
                   , ROW_NUMBER() OVER (ORDER BY y.DT)
                   - ROW_NUMBER() OVER (PARTITION BY CASE WHEN y.AMT > 1000000 THEN 1 ELSE 0 END ORDER BY y.DT) AS GRP
                FROM DAILY y
          )
          SELECT
                 MIN(f.DT) AS FROM_DT
               , MAX(f.DT) AS TO_DT
               , COUNT(*) AS DAYS
               , SUM(f.AMT) AS AMT
            FROM FLAGGED f
           WHERE f.HIT = 1
           GROUP BY
                 f.GRP
          HAVING COUNT(*) >= 2
           ORDER BY
                 DAYS DESC
               , FROM_DT DESC"""),
      same(GAPS, "겹치는 시간 구간 합치기 (겹친 접속을 하나로)", "사람마다 접속 시간이 겹치거나 맞닿으면 한 구간으로 합칩니다. 앞 구간들의 가장 늦은 끝보다 늦게 시작하면 새 구간입니다.",
          """
          WITH ORDERED AS (
              SELECT
                     s.USER_ID
                   , s.START_TS
                   , s.END_TS
                   , MAX(s.END_TS) OVER (PARTITION BY s.USER_ID ORDER BY s.START_TS, s.END_TS ROWS BETWEEN UNBOUNDED PRECEDING AND 1 PRECEDING) AS PREV_END
                FROM USER_SESSION s
          )
          , GROUPED AS (
              SELECT
                     x.USER_ID
                   , x.START_TS
                   , x.END_TS
                   , SUM(CASE WHEN x.PREV_END >= x.START_TS THEN 0 ELSE 1 END)
                         OVER (PARTITION BY x.USER_ID ORDER BY x.START_TS, x.END_TS ROWS UNBOUNDED PRECEDING) AS GRP
                FROM ORDERED x
          )
          SELECT
                 g.USER_ID
               , MIN(g.START_TS) AS FROM_TS
               , MAX(g.END_TS) AS TO_TS
               , COUNT(*) AS MERGED_CNT
            FROM GROUPED g
           GROUP BY
                 g.USER_ID
               , g.GRP
           ORDER BY
                 g.USER_ID
               , FROM_TS"""),
      same(POINT, "고객마다 두 번째 주문 (N 번째 주문)", "고객마다 주문을 날짜 순으로 번호 매겨 두 번째 주문만. RN = 2 를 3 으로 바꾸면 세 번째입니다.",
          """
          WITH NUMBERED AS (
              SELECT
                     o.CUST_ID
                   , o.ORDER_ID
                   , o.ORDER_DT
                   , o.AMOUNT
                   , ROW_NUMBER() OVER (PARTITION BY o.CUST_ID ORDER BY o.ORDER_DT, o.ORDER_ID) AS RN
                FROM ORDERS o
          )
          SELECT
                 n.CUST_ID
               , n.ORDER_ID
               , n.ORDER_DT
               , n.AMOUNT
            FROM NUMBERED n
           WHERE n.RN = 2
           ORDER BY
                 n.CUST_ID"""),
      same(POINT, "이력의 마지막 상태로 상태별 건수", "상태 이력 테이블에서 주문마다 가장 늦은 줄이 지금 상태입니다. 본 테이블에 상태 칼럼이 없거나 못 믿을 때 씁니다.",
          """
          WITH LAST_STATUS AS (
              SELECT
                     h.ORDER_ID
                   , h.STATUS
                   , ROW_NUMBER() OVER (PARTITION BY h.ORDER_ID ORDER BY h.CHG_TS DESC) AS RN
                FROM ORDER_HIST h
          )
          SELECT
                 l.STATUS
               , COUNT(*) AS CNT
            FROM LAST_STATUS l
           WHERE l.RN = 1
           GROUP BY
                 l.STATUS
           ORDER BY
                 CNT DESC"""),
      same(POINT, "처음 상태 → 지금 상태 흐름 세기", "주문마다 이력의 처음 상태와 마지막 상태를 짝지어 짝마다 건수. 예: NEW → DONE 이 몇 건, NEW → CANCEL 이 몇 건.",
          """
          WITH ENDS AS (
              SELECT
                     h.ORDER_ID
                   , h.STATUS
                   , ROW_NUMBER() OVER (PARTITION BY h.ORDER_ID ORDER BY h.CHG_TS) AS FIRST_RN
                   , ROW_NUMBER() OVER (PARTITION BY h.ORDER_ID ORDER BY h.CHG_TS DESC) AS LAST_RN
                FROM ORDER_HIST h
          )
          , FLOWS AS (
              SELECT
                     x.ORDER_ID
                   , MAX(CASE WHEN x.FIRST_RN = 1 THEN x.STATUS END) || ' → ' || MAX(CASE WHEN x.LAST_RN = 1 THEN x.STATUS END) AS FLOW
                FROM ENDS x
               WHERE x.FIRST_RN = 1
                  OR x.LAST_RN = 1
               GROUP BY
                     x.ORDER_ID
          )
          SELECT
                 f.FLOW
               , COUNT(*) AS CNT
            FROM FLOWS f
           GROUP BY
                 f.FLOW
           ORDER BY
                 CNT DESC
               , f.FLOW"""),
      ex(POINT, "주문마다 접수 · 진행 · 완료 시각을 한 줄에 (단계 시각 펼치기)", "상태 이력의 상태마다 처음 바뀐 시각을 칸으로 펼치고, 단계 사이 걸린 시간(시간)을 붙입니다. 최근 주문 50건.",
          """
          SELECT
                 h.ORDER_ID
               , MIN(CASE WHEN h.STATUS = 'NEW' THEN h.CHG_TS END) AS NEW_TS
               , MIN(CASE WHEN h.STATUS = 'WORK' THEN h.CHG_TS END) AS WORK_TS
               , MIN(CASE WHEN h.STATUS = 'DONE' THEN h.CHG_TS END) AS DONE_TS
               , ROUND((CAST(MIN(CASE WHEN h.STATUS = 'WORK' THEN h.CHG_TS END) AS DATE) - CAST(MIN(CASE WHEN h.STATUS = 'NEW' THEN h.CHG_TS END) AS DATE)) * 24, 1) AS NEW_TO_WORK_H
               , ROUND((CAST(MIN(CASE WHEN h.STATUS = 'DONE' THEN h.CHG_TS END) AS DATE) - CAST(MIN(CASE WHEN h.STATUS = 'WORK' THEN h.CHG_TS END) AS DATE)) * 24, 1) AS WORK_TO_DONE_H
            FROM ORDER_HIST h
           GROUP BY
                 h.ORDER_ID
           ORDER BY
                 h.ORDER_ID DESC
           FETCH FIRST 50 ROWS ONLY""",
          """
          SELECT
                 h.ORDER_ID
               , MIN(CASE WHEN h.STATUS = 'NEW' THEN h.CHG_TS END) AS NEW_TS
               , MIN(CASE WHEN h.STATUS = 'WORK' THEN h.CHG_TS END) AS WORK_TS
               , MIN(CASE WHEN h.STATUS = 'DONE' THEN h.CHG_TS END) AS DONE_TS
               , ROUND(EXTRACT(EPOCH FROM MIN(CASE WHEN h.STATUS = 'WORK' THEN h.CHG_TS END) - MIN(CASE WHEN h.STATUS = 'NEW' THEN h.CHG_TS END)) / 3600, 1) AS NEW_TO_WORK_H
               , ROUND(EXTRACT(EPOCH FROM MIN(CASE WHEN h.STATUS = 'DONE' THEN h.CHG_TS END) - MIN(CASE WHEN h.STATUS = 'WORK' THEN h.CHG_TS END)) / 3600, 1) AS WORK_TO_DONE_H
            FROM ORDER_HIST h
           GROUP BY
                 h.ORDER_ID
           ORDER BY
                 h.ORDER_ID DESC
           LIMIT 50"""),
      ex(KPI, "객단가 · 고객당 매출 · 고객당 주문 수 (이번 달 한 줄)", "이번 달 주문 수 · 매출 · 산 고객 수와, 주문 하나 평균 금액(객단가) · 고객 한 명 평균 매출 · 고객 한 명 평균 주문 수.",
          """
          SELECT
                 COUNT(*) AS ORDERS
               , SUM(o.AMOUNT) AS REVENUE
               , COUNT(DISTINCT o.CUST_ID) AS BUYERS
               , ROUND(SUM(o.AMOUNT) / NULLIF(COUNT(*), 0)) AS AMT_PER_ORDER
               , ROUND(SUM(o.AMOUNT) / NULLIF(COUNT(DISTINCT o.CUST_ID), 0)) AS AMT_PER_BUYER
               , ROUND(COUNT(*) / NULLIF(COUNT(DISTINCT o.CUST_ID), 0), 2) AS ORDERS_PER_BUYER
            FROM ORDERS o
           WHERE o.STATUS = 'DONE'
             AND o.ORDER_DT >= TRUNC(SYSDATE, 'MM')""",
          """
          SELECT
                 COUNT(*) AS ORDERS
               , SUM(o.AMOUNT) AS REVENUE
               , COUNT(DISTINCT o.CUST_ID) AS BUYERS
               , ROUND(SUM(o.AMOUNT) / NULLIF(COUNT(*), 0)) AS AMT_PER_ORDER
               , ROUND(SUM(o.AMOUNT) / NULLIF(COUNT(DISTINCT o.CUST_ID), 0)) AS AMT_PER_BUYER
               , ROUND(COUNT(*) * 1.0 / NULLIF(COUNT(DISTINCT o.CUST_ID), 0), 2) AS ORDERS_PER_BUYER
            FROM ORDERS o
           WHERE o.STATUS = 'DONE'
             AND o.ORDER_DT >= DATE_TRUNC('MONTH', CURRENT_DATE)"""),
      ex(KPI, "이번 달 예상 마감 (지금 속도로 가면)", "이번 달 지금까지 매출 ÷ 지난 날 수 × 그달 날 수. 예: 9일까지 300 이면 31일 달은 약 1,033. 지난달 매출과 견줍니다.",
          """
          SELECT
                 SUM(CASE WHEN o.ORDER_DT >= TRUNC(SYSDATE, 'MM') THEN o.AMOUNT ELSE 0 END) AS MTD_AMT
               , EXTRACT(DAY FROM SYSDATE) AS DAYS_PASSED
               , EXTRACT(DAY FROM LAST_DAY(SYSDATE)) AS DAYS_IN_MONTH
               , ROUND(SUM(CASE WHEN o.ORDER_DT >= TRUNC(SYSDATE, 'MM') THEN o.AMOUNT ELSE 0 END)
                      / EXTRACT(DAY FROM SYSDATE) * EXTRACT(DAY FROM LAST_DAY(SYSDATE))) AS FORECAST_AMT
               , SUM(CASE WHEN o.ORDER_DT < TRUNC(SYSDATE, 'MM') THEN o.AMOUNT ELSE 0 END) AS LAST_MONTH_AMT
            FROM ORDERS o
           WHERE o.ORDER_DT >= ADD_MONTHS(TRUNC(SYSDATE, 'MM'), -1)
             AND o.ORDER_DT < TRUNC(SYSDATE) + 1""",
          """
          SELECT
                 SUM(CASE WHEN o.ORDER_DT >= DATE_TRUNC('MONTH', CURRENT_DATE) THEN o.AMOUNT ELSE 0 END) AS MTD_AMT
               , EXTRACT(DAY FROM CURRENT_DATE) AS DAYS_PASSED
               , EXTRACT(DAY FROM DATE_TRUNC('MONTH', CURRENT_DATE) + INTERVAL '1 month - 1 day') AS DAYS_IN_MONTH
               , ROUND(SUM(CASE WHEN o.ORDER_DT >= DATE_TRUNC('MONTH', CURRENT_DATE) THEN o.AMOUNT ELSE 0 END)
                      / EXTRACT(DAY FROM CURRENT_DATE) * EXTRACT(DAY FROM DATE_TRUNC('MONTH', CURRENT_DATE) + INTERVAL '1 month - 1 day')) AS FORECAST_AMT
               , SUM(CASE WHEN o.ORDER_DT < DATE_TRUNC('MONTH', CURRENT_DATE) THEN o.AMOUNT ELSE 0 END) AS LAST_MONTH_AMT
            FROM ORDERS o
           WHERE o.ORDER_DT >= DATE_TRUNC('MONTH', CURRENT_DATE) - INTERVAL '1 month'
             AND o.ORDER_DT < CURRENT_DATE + 1"""),
      same(KPI, "달마다 취소율 · 반품률", "달마다 주문 중 취소(CANCEL) · 반품(RETURN) 비율(%). 상태 값만 바꿔 씁니다.",
          """
          SELECT
                 TO_CHAR(o.ORDER_DT, 'YYYY-MM') AS YM
               , COUNT(*) AS ORDERS
               , ROUND(COUNT(CASE WHEN o.STATUS = 'CANCEL' THEN 1 END) * 100.0 / COUNT(*), 1) AS CANCEL_PCT
               , ROUND(COUNT(CASE WHEN o.STATUS = 'RETURN' THEN 1 END) * 100.0 / COUNT(*), 1) AS RETURN_PCT
            FROM ORDERS o
           GROUP BY
                 TO_CHAR(o.ORDER_DT, 'YYYY-MM')
           ORDER BY
                 YM"""),
      ex(KPI, "이번 달 매출 중 신규 고객 몫", "이번 달 매출을 이번 달 처음 산 고객 · 전부터 사던 고객으로 나눠 금액과 비중.",
          """
          WITH FIRST_BUY AS (
              SELECT
                     o.CUST_ID
                   , MIN(o.ORDER_DT) AS FIRST_DT
                FROM ORDERS o
               GROUP BY
                     o.CUST_ID
          )
          SELECT
                 CASE WHEN f.FIRST_DT >= TRUNC(SYSDATE, 'MM') THEN '신규' ELSE '기존' END AS CUST_KIND
               , COUNT(DISTINCT o.CUST_ID) AS BUYERS
               , SUM(o.AMOUNT) AS AMT
               , ROUND(SUM(o.AMOUNT) * 100 / SUM(SUM(o.AMOUNT)) OVER (), 1) AS SHARE_PCT
            FROM ORDERS o
               , FIRST_BUY f
           WHERE f.CUST_ID = o.CUST_ID
             AND o.ORDER_DT >= TRUNC(SYSDATE, 'MM')
           GROUP BY
                 CASE WHEN f.FIRST_DT >= TRUNC(SYSDATE, 'MM') THEN '신규' ELSE '기존' END""",
          """
          WITH FIRST_BUY AS (
              SELECT
                     o.CUST_ID
                   , MIN(o.ORDER_DT) AS FIRST_DT
                FROM ORDERS o
               GROUP BY
                     o.CUST_ID
          )
          SELECT
                 CASE WHEN f.FIRST_DT >= DATE_TRUNC('MONTH', CURRENT_DATE) THEN '신규' ELSE '기존' END AS CUST_KIND
               , COUNT(DISTINCT o.CUST_ID) AS BUYERS
               , SUM(o.AMOUNT) AS AMT
               , ROUND(SUM(o.AMOUNT) * 100 / SUM(SUM(o.AMOUNT)) OVER (), 1) AS SHARE_PCT
            FROM ORDERS o
               , FIRST_BUY f
           WHERE f.CUST_ID = o.CUST_ID
             AND o.ORDER_DT >= DATE_TRUNC('MONTH', CURRENT_DATE)
           GROUP BY
                 CASE WHEN f.FIRST_DT >= DATE_TRUNC('MONTH', CURRENT_DATE) THEN '신규' ELSE '기존' END"""),
      ex(KPI, "가장 오래 기다리는 미처리 건 TOP 10", "아직 접수 · 진행 상태인 주문 중 들어온 지 가장 오래된 10건과 기다린 날 수.",
          """
          SELECT
                 o.ORDER_ID
               , o.CUST_ID
               , o.STATUS
               , o.ORDER_DT
               , TRUNC(SYSDATE) - TRUNC(o.ORDER_DT) AS WAIT_DAYS
            FROM ORDERS o
           WHERE o.STATUS IN ('NEW', 'WORK')
           ORDER BY
                 o.ORDER_DT
               , o.ORDER_ID
           FETCH FIRST 10 ROWS ONLY""",
          """
          SELECT
                 o.ORDER_ID
               , o.CUST_ID
               , o.STATUS
               , o.ORDER_DT
               , CURRENT_DATE - o.ORDER_DT AS WAIT_DAYS
            FROM ORDERS o
           WHERE o.STATUS IN ('NEW', 'WORK')
           ORDER BY
                 o.ORDER_DT
               , o.ORDER_ID
           LIMIT 10"""),
      ex(KPI, "마지막으로 데이터 들어온 시각 (대시보드가 멈췄나)", "테이블마다 가장 늦은 시각과 지금부터 몇 분 전인지. 배치가 멈추면 이 분 수가 커집니다. 테이블 · 시각 칼럼만 바꿔 줄을 늘립니다.",
          """
          SELECT
                 'EVENT_LOG' AS TABLE_NAME
               , MAX(e.EVENT_TS) AS LAST_TS
               , ROUND((SYSDATE - CAST(MAX(e.EVENT_TS) AS DATE)) * 1440) AS MINUTES_AGO
            FROM EVENT_LOG e
           UNION ALL
          SELECT
                 'ORDER_HIST'
               , MAX(h.CHG_TS)
               , ROUND((SYSDATE - CAST(MAX(h.CHG_TS) AS DATE)) * 1440)
            FROM ORDER_HIST h""",
          """
          SELECT
                 'EVENT_LOG' AS TABLE_NAME
               , MAX(e.EVENT_TS) AS LAST_TS
               , ROUND(EXTRACT(EPOCH FROM LOCALTIMESTAMP - MAX(e.EVENT_TS)) / 60) AS MINUTES_AGO
            FROM EVENT_LOG e
           UNION ALL
          SELECT
                 'ORDER_HIST'
               , MAX(h.CHG_TS)
               , ROUND(EXTRACT(EPOCH FROM LOCALTIMESTAMP - MAX(h.CHG_TS)) / 60)
            FROM ORDER_HIST h"""),
      ex(KPI, "주문부터 출고까지 걸린 날 (달마다 평균 · 3일 안 비율)", "출고된 주문의 출고일 − 주문일을 달마다 평균 내고, 3일 안에 나간 비율(%)을 붙입니다. 최근 6개월.",
          """
          SELECT
                 TO_CHAR(o.ORDER_DT, 'YYYY-MM') AS YM
               , COUNT(*) AS SHIPPED
               , ROUND(AVG(o.SHIP_DT - o.ORDER_DT), 1) AS AVG_DAYS
               , ROUND(COUNT(CASE WHEN o.SHIP_DT - o.ORDER_DT <= 3 THEN 1 END) * 100.0 / COUNT(*), 1) AS IN_3D_PCT
            FROM ORDERS o
           WHERE o.SHIP_DT IS NOT NULL
             AND o.ORDER_DT >= ADD_MONTHS(TRUNC(SYSDATE, 'MM'), -5)
           GROUP BY
                 TO_CHAR(o.ORDER_DT, 'YYYY-MM')
           ORDER BY
                 YM""",
          """
          SELECT
                 TO_CHAR(o.ORDER_DT, 'YYYY-MM') AS YM
               , COUNT(*) AS SHIPPED
               , ROUND(AVG(o.SHIP_DT - o.ORDER_DT), 1) AS AVG_DAYS
               , ROUND(COUNT(CASE WHEN o.SHIP_DT - o.ORDER_DT <= 3 THEN 1 END) * 100.0 / COUNT(*), 1) AS IN_3D_PCT
            FROM ORDERS o
           WHERE o.SHIP_DT IS NOT NULL
             AND o.ORDER_DT >= DATE_TRUNC('MONTH', CURRENT_DATE) - INTERVAL '5 months'
           GROUP BY
                 TO_CHAR(o.ORDER_DT, 'YYYY-MM')
           ORDER BY
                 YM"""),
      ex(OUTLIER, "평소보다 튄 날 (앞 28일 평균 ± 2 표준편차 밖)", "최근 120일 날마다 금액을 바로 앞 28일 평균 · 표준편차와 견줘, 2 표준편차 넘게 벗어난 날만. 그날 자신은 기준에 넣지 않습니다.",
          """
          WITH DAILY AS (
              SELECT
                     TRUNC(o.ORDER_DT) AS DT
                   , SUM(o.AMOUNT) AS AMT
                FROM ORDERS o
               WHERE o.ORDER_DT >= TRUNC(SYSDATE) - 120
               GROUP BY
                     TRUNC(o.ORDER_DT)
          )
          , BASE AS (
              SELECT
                     y.DT
                   , y.AMT
                   , AVG(y.AMT) OVER (ORDER BY y.DT ROWS BETWEEN 28 PRECEDING AND 1 PRECEDING) AS AVG_28
                   , STDDEV_SAMP(y.AMT) OVER (ORDER BY y.DT ROWS BETWEEN 28 PRECEDING AND 1 PRECEDING) AS SD_28
                   , COUNT(*) OVER (ORDER BY y.DT ROWS BETWEEN 28 PRECEDING AND 1 PRECEDING) AS N
                FROM DAILY y
          )
          SELECT
                 b.DT
               , b.AMT
               , ROUND(b.AVG_28) AS AVG_28
               , ROUND((b.AMT - b.AVG_28) / NULLIF(b.SD_28, 0), 2) AS Z
               , CASE WHEN b.AMT > b.AVG_28 THEN '높음' ELSE '낮음' END AS SIDE
            FROM BASE b
           WHERE b.N = 28
             AND ABS(b.AMT - b.AVG_28) > 2 * b.SD_28
           ORDER BY
                 b.DT""",
          """
          WITH DAILY AS (
              SELECT
                     o.ORDER_DT AS DT
                   , SUM(o.AMOUNT) AS AMT
                FROM ORDERS o
               WHERE o.ORDER_DT >= CURRENT_DATE - 120
               GROUP BY
                     o.ORDER_DT
          )
          , BASE AS (
              SELECT
                     y.DT
                   , y.AMT
                   , AVG(y.AMT) OVER (ORDER BY y.DT ROWS BETWEEN 28 PRECEDING AND 1 PRECEDING) AS AVG_28
                   , STDDEV_SAMP(y.AMT) OVER (ORDER BY y.DT ROWS BETWEEN 28 PRECEDING AND 1 PRECEDING) AS SD_28
                   , COUNT(*) OVER (ORDER BY y.DT ROWS BETWEEN 28 PRECEDING AND 1 PRECEDING) AS N
                FROM DAILY y
          )
          SELECT
                 b.DT
               , b.AMT
               , ROUND(b.AVG_28) AS AVG_28
               , ROUND((b.AMT - b.AVG_28) / NULLIF(b.SD_28, 0), 2) AS Z
               , CASE WHEN b.AMT > b.AVG_28 THEN '높음' ELSE '낮음' END AS SIDE
            FROM BASE b
           WHERE b.N = 28
             AND ABS(b.AMT - b.AVG_28) > 2 * b.SD_28
           ORDER BY
                 b.DT"""),
      ex(OUTLIER, "전날보다 절반 넘게 떨어진 날", "최근 90일 날마다 금액이 바로 앞 날(주문 있는 날)보다 50% 넘게 줄어든 날. 시스템 장애 · 데이터 누락을 빨리 찾습니다.",
          """
          WITH DAILY AS (
              SELECT
                     TRUNC(o.ORDER_DT) AS DT
                   , SUM(o.AMOUNT) AS AMT
                FROM ORDERS o
               WHERE o.ORDER_DT >= TRUNC(SYSDATE) - 90
               GROUP BY
                     TRUNC(o.ORDER_DT)
          )
          , PAIRED AS (
              SELECT
                     y.DT
                   , y.AMT
                   , LAG(y.AMT) OVER (ORDER BY y.DT) AS PREV_AMT
                FROM DAILY y
          )
          SELECT
                 p.DT
               , p.PREV_AMT
               , p.AMT
               , ROUND((p.PREV_AMT - p.AMT) * 100 / p.PREV_AMT, 1) AS DROP_PCT
            FROM PAIRED p
           WHERE p.AMT < p.PREV_AMT * 0.5
           ORDER BY
                 p.DT""",
          """
          WITH DAILY AS (
              SELECT
                     o.ORDER_DT AS DT
                   , SUM(o.AMOUNT) AS AMT
                FROM ORDERS o
               WHERE o.ORDER_DT >= CURRENT_DATE - 90
               GROUP BY
                     o.ORDER_DT
          )
          , PAIRED AS (
              SELECT
                     y.DT
                   , y.AMT
                   , LAG(y.AMT) OVER (ORDER BY y.DT) AS PREV_AMT
                FROM DAILY y
          )
          SELECT
                 p.DT
               , p.PREV_AMT
               , p.AMT
               , ROUND((p.PREV_AMT - p.AMT) * 100 / p.PREV_AMT, 1) AS DROP_PCT
            FROM PAIRED p
           WHERE p.AMT < p.PREV_AMT * 0.5
           ORDER BY
                 p.DT"""),
      same(OUTLIER, "고객 평소 금액보다 3배 넘게 큰 주문", "고객마다 주문 평균을 내고 그 3배를 넘는 주문. 주문이 3건 넘는 고객만 봅니다(건수가 적으면 평균이 흔들림).",
          """
          WITH WITH_AVG AS (
              SELECT
                     o.ORDER_ID
                   , o.CUST_ID
                   , o.ORDER_DT
                   , o.AMOUNT
                   , AVG(o.AMOUNT) OVER (PARTITION BY o.CUST_ID) AS CUST_AVG
                   , COUNT(*) OVER (PARTITION BY o.CUST_ID) AS CUST_CNT
                FROM ORDERS o
          )
          SELECT
                 w.CUST_ID
               , w.ORDER_ID
               , w.ORDER_DT
               , w.AMOUNT
               , ROUND(w.CUST_AVG) AS CUST_AVG
               , ROUND(w.AMOUNT / w.CUST_AVG, 1) AS TIMES
            FROM WITH_AVG w
           WHERE w.CUST_CNT > 3
             AND w.AMOUNT > w.CUST_AVG * 3
           ORDER BY
                 TIMES DESC
               , w.ORDER_ID"""),
      ex(BASKET, "함께 산 상품 짝 TOP 20", "같은 주문에 같이 담긴 부품 두 개 짝마다 몇 주문에 함께 있었는지. A < B 로 짝을 한 번만 셉니다.",
          """
          SELECT
                 a.PART_NO AS PART_A
               , b.PART_NO AS PART_B
               , COUNT(DISTINCT a.ORDER_ID) AS ORDERS
            FROM ORDER_ITEM a
               , ORDER_ITEM b
           WHERE b.ORDER_ID = a.ORDER_ID
             AND a.PART_NO < b.PART_NO
           GROUP BY
                 a.PART_NO
               , b.PART_NO
           ORDER BY
                 ORDERS DESC
               , PART_A
               , PART_B
           FETCH FIRST 20 ROWS ONLY""",
          """
          SELECT
                 a.PART_NO AS PART_A
               , b.PART_NO AS PART_B
               , COUNT(DISTINCT a.ORDER_ID) AS ORDERS
            FROM ORDER_ITEM a
               , ORDER_ITEM b
           WHERE b.ORDER_ID = a.ORDER_ID
             AND a.PART_NO < b.PART_NO
           GROUP BY
                 a.PART_NO
               , b.PART_NO
           ORDER BY
                 ORDERS DESC
               , PART_A
               , PART_B
           LIMIT 20"""),
      ex(BASKET, "A 를 사면 B 도 살 확률 (지지도 · 신뢰도 · 향상도)", "지지도: 전체 주문 중 둘이 함께 있는 %. 신뢰도: A 가 있는 주문 중 B 도 있는 %. 향상도: 1 보다 크면 우연보다 자주 같이 삽니다. 함께 5번 넘게 산 짝만.",
          """
          WITH TOTAL AS (
              SELECT
                     COUNT(DISTINCT i.ORDER_ID) AS N
                FROM ORDER_ITEM i
          )
          , PART_CNT AS (
              SELECT
                     i.PART_NO
                   , COUNT(DISTINCT i.ORDER_ID) AS CNT
                FROM ORDER_ITEM i
               GROUP BY
                     i.PART_NO
          )
          , PAIR AS (
              SELECT
                     a.PART_NO AS PART_A
                   , b.PART_NO AS PART_B
                   , COUNT(DISTINCT a.ORDER_ID) AS CNT
                FROM ORDER_ITEM a
                   , ORDER_ITEM b
               WHERE b.ORDER_ID = a.ORDER_ID
                 AND a.PART_NO <> b.PART_NO
               GROUP BY
                     a.PART_NO
                   , b.PART_NO
          )
          SELECT
                 p.PART_A
               , p.PART_B
               , p.CNT AS BOTH_ORDERS
               , ROUND(p.CNT * 100.0 / t.N, 2) AS SUPPORT_PCT
               , ROUND(p.CNT * 100.0 / ca.CNT, 1) AS CONFIDENCE_PCT
               , ROUND(p.CNT * t.N * 1.0 / (ca.CNT * cb.CNT), 2) AS LIFT
            FROM PAIR p
               , PART_CNT ca
               , PART_CNT cb
               , TOTAL t
           WHERE ca.PART_NO = p.PART_A
             AND cb.PART_NO = p.PART_B
             AND p.CNT > 5
           ORDER BY
                 LIFT DESC
               , BOTH_ORDERS DESC
               , p.PART_A
               , p.PART_B
           FETCH FIRST 20 ROWS ONLY""",
          """
          WITH TOTAL AS (
              SELECT
                     COUNT(DISTINCT i.ORDER_ID) AS N
                FROM ORDER_ITEM i
          )
          , PART_CNT AS (
              SELECT
                     i.PART_NO
                   , COUNT(DISTINCT i.ORDER_ID) AS CNT
                FROM ORDER_ITEM i
               GROUP BY
                     i.PART_NO
          )
          , PAIR AS (
              SELECT
                     a.PART_NO AS PART_A
                   , b.PART_NO AS PART_B
                   , COUNT(DISTINCT a.ORDER_ID) AS CNT
                FROM ORDER_ITEM a
                   , ORDER_ITEM b
               WHERE b.ORDER_ID = a.ORDER_ID
                 AND a.PART_NO <> b.PART_NO
               GROUP BY
                     a.PART_NO
                   , b.PART_NO
          )
          SELECT
                 p.PART_A
               , p.PART_B
               , p.CNT AS BOTH_ORDERS
               , ROUND(p.CNT * 100.0 / t.N, 2) AS SUPPORT_PCT
               , ROUND(p.CNT * 100.0 / ca.CNT, 1) AS CONFIDENCE_PCT
               , ROUND(p.CNT * t.N * 1.0 / (ca.CNT * cb.CNT), 2) AS LIFT
            FROM PAIR p
               , PART_CNT ca
               , PART_CNT cb
               , TOTAL t
           WHERE ca.PART_NO = p.PART_A
             AND cb.PART_NO = p.PART_B
             AND p.CNT > 5
           ORDER BY
                 LIFT DESC
               , BOTH_ORDERS DESC
               , p.PART_A
               , p.PART_B
           LIMIT 20"""),
      same(BASKET, "주문 하나에 품목을 몇 개 담나 (품목 수 분포)", "주문마다 품목 줄 수를 세어 1개 · 2개 … 마다 주문 수와 비율. 묶음 판매를 할지 볼 때 씁니다.",
          """
          WITH PER_ORDER AS (
              SELECT
                     i.ORDER_ID
                   , COUNT(*) AS LINE_CNT
                FROM ORDER_ITEM i
               GROUP BY
                     i.ORDER_ID
          )
          SELECT
                 l.LINE_CNT
               , COUNT(*) AS ORDERS
               , ROUND(COUNT(*) * 100.0 / SUM(COUNT(*)) OVER (), 1) AS PCT
            FROM PER_ORDER l
           GROUP BY
                 l.LINE_CNT
           ORDER BY
                 l.LINE_CNT"""),
      ex(BASKET, "이 상품을 산 고객이 다음에 산 상품 TOP 10", "부품 하나를 처음 산 고객의 바로 다음 주문에 어떤 부품이 들어 있었는지 고객 수로. 다음에 권할 상품을 고릅니다.",
          """
          WITH FIRST_BUY AS (
              SELECT
                     o.CUST_ID
                   , MIN(o.ORDER_DT) AS BUY_DT
                FROM ORDERS o
                   , ORDER_ITEM i
               WHERE i.ORDER_ID = o.ORDER_ID
                 AND i.PART_NO = :partNo
               GROUP BY
                     o.CUST_ID
          )
          , NEXT_ORDER AS (
              SELECT
                     o.CUST_ID
                   , o.ORDER_ID
                   , ROW_NUMBER() OVER (PARTITION BY o.CUST_ID ORDER BY o.ORDER_DT, o.ORDER_ID) AS RN
                FROM ORDERS o
                   , FIRST_BUY f
               WHERE o.CUST_ID = f.CUST_ID
                 AND o.ORDER_DT > f.BUY_DT
          )
          SELECT
                 i.PART_NO
               , COUNT(DISTINCT n.CUST_ID) AS CUST_CNT
            FROM NEXT_ORDER n
               , ORDER_ITEM i
           WHERE i.ORDER_ID = n.ORDER_ID
             AND n.RN = 1
           GROUP BY
                 i.PART_NO
           ORDER BY
                 CUST_CNT DESC
               , i.PART_NO
           FETCH FIRST 10 ROWS ONLY""",
          """
          WITH FIRST_BUY AS (
              SELECT
                     o.CUST_ID
                   , MIN(o.ORDER_DT) AS BUY_DT
                FROM ORDERS o
                   , ORDER_ITEM i
               WHERE i.ORDER_ID = o.ORDER_ID
                 AND i.PART_NO = :partNo
               GROUP BY
                     o.CUST_ID
          )
          , NEXT_ORDER AS (
              SELECT
                     o.CUST_ID
                   , o.ORDER_ID
                   , ROW_NUMBER() OVER (PARTITION BY o.CUST_ID ORDER BY o.ORDER_DT, o.ORDER_ID) AS RN
                FROM ORDERS o
                   , FIRST_BUY f
               WHERE o.CUST_ID = f.CUST_ID
                 AND o.ORDER_DT > f.BUY_DT
          )
          SELECT
                 i.PART_NO
               , COUNT(DISTINCT n.CUST_ID) AS CUST_CNT
            FROM NEXT_ORDER n
               , ORDER_ITEM i
           WHERE i.ORDER_ID = n.ORDER_ID
             AND n.RN = 1
           GROUP BY
                 i.PART_NO
           ORDER BY
                 CUST_CNT DESC
               , i.PART_NO
           LIMIT 10"""),
      ex(RFM, "RFM 점수 (최근성 · 빈도 · 금액을 1 ~ 5 점)", "고객마다 마지막 주문일(R) · 주문 수(F) · 금액(M)을 같은 수의 다섯 무리(NTILE)로 나눠 5 가 가장 좋은 점수. 같은 값이면 고객 번호로 가릅니다.",
          """
          WITH BY_CUST AS (
              SELECT
                     o.CUST_ID
                   , MAX(o.ORDER_DT) AS LAST_DT
                   , COUNT(*) AS CNT
                   , SUM(o.AMOUNT) AS AMT
                FROM ORDERS o
               WHERE o.STATUS = 'DONE'
               GROUP BY
                     o.CUST_ID
          )
          SELECT
                 b.CUST_ID
               , TRUNC(SYSDATE) - b.LAST_DT AS RECENCY_DAYS
               , b.CNT
               , b.AMT
               , NTILE(5) OVER (ORDER BY b.LAST_DT, b.CUST_ID) AS R
               , NTILE(5) OVER (ORDER BY b.CNT, b.CUST_ID) AS F
               , NTILE(5) OVER (ORDER BY b.AMT, b.CUST_ID) AS M
            FROM BY_CUST b
           ORDER BY
                 b.CUST_ID""",
          """
          WITH BY_CUST AS (
              SELECT
                     o.CUST_ID
                   , MAX(o.ORDER_DT) AS LAST_DT
                   , COUNT(*) AS CNT
                   , SUM(o.AMOUNT) AS AMT
                FROM ORDERS o
               WHERE o.STATUS = 'DONE'
               GROUP BY
                     o.CUST_ID
          )
          SELECT
                 b.CUST_ID
               , CURRENT_DATE - b.LAST_DT AS RECENCY_DAYS
               , b.CNT
               , b.AMT
               , NTILE(5) OVER (ORDER BY b.LAST_DT, b.CUST_ID) AS R
               , NTILE(5) OVER (ORDER BY b.CNT, b.CUST_ID) AS F
               , NTILE(5) OVER (ORDER BY b.AMT, b.CUST_ID) AS M
            FROM BY_CUST b
           ORDER BY
                 b.CUST_ID"""),
      same(RFM, "RFM 점수로 고객 무리 나누기 (VIP · 충성 · 이탈 위험 · 잠든 고객)", "R · F 점수로 무리 이름을 붙이고 무리마다 고객 수 · 평균 금액. 예: 최근에도 자주 사면 VIP, 예전엔 자주 샀는데 요즘 안 오면 이탈 위험.",
          """
          WITH BY_CUST AS (
              SELECT
                     o.CUST_ID
                   , MAX(o.ORDER_DT) AS LAST_DT
                   , COUNT(*) AS CNT
                   , SUM(o.AMOUNT) AS AMT
                FROM ORDERS o
               WHERE o.STATUS = 'DONE'
               GROUP BY
                     o.CUST_ID
          )
          , SCORED AS (
              SELECT
                     b.CUST_ID
                   , b.AMT
                   , NTILE(5) OVER (ORDER BY b.LAST_DT, b.CUST_ID) AS R
                   , NTILE(5) OVER (ORDER BY b.CNT, b.CUST_ID) AS F
                FROM BY_CUST b
          )
          SELECT
                 CASE
                      WHEN s.R >= 4 AND s.F >= 4 THEN '1) VIP'
                      WHEN s.R >= 3 AND s.F >= 3 THEN '2) 충성'
                      WHEN s.R <= 2 AND s.F >= 3 THEN '3) 이탈 위험'
                      WHEN s.R <= 2 THEN '4) 잠든 고객'
                      ELSE '5) 보통'
                 END AS SEGMENT
               , COUNT(*) AS CUST_CNT
               , ROUND(AVG(s.AMT)) AS AVG_AMT
            FROM SCORED s
           GROUP BY
                 CASE
                      WHEN s.R >= 4 AND s.F >= 4 THEN '1) VIP'
                      WHEN s.R >= 3 AND s.F >= 3 THEN '2) 충성'
                      WHEN s.R <= 2 AND s.F >= 3 THEN '3) 이탈 위험'
                      WHEN s.R <= 2 THEN '4) 잠든 고객'
                      ELSE '5) 보통'
                 END
           ORDER BY
                 SEGMENT"""),
      ex(RFM, "분기마다 등급이 어떻게 바뀌었나 (등급 이동표)", "다 끝난 두 분기(앞 분기 → 지난 분기) 고객 등급을 금액으로 매겨 짝마다 고객 수. A: 100만 원 이상, B: 30만 원 이상, C: 그 밖, -: 안 삼.",
          """
          WITH Q AS (
              SELECT
                     o.CUST_ID
                   , SUM(CASE WHEN o.ORDER_DT < ADD_MONTHS(TRUNC(SYSDATE, 'Q'), -3) THEN o.AMOUNT ELSE 0 END) AS PREV_AMT
                   , SUM(CASE WHEN o.ORDER_DT >= ADD_MONTHS(TRUNC(SYSDATE, 'Q'), -3) THEN o.AMOUNT ELSE 0 END) AS CUR_AMT
                FROM ORDERS o
               WHERE o.ORDER_DT >= ADD_MONTHS(TRUNC(SYSDATE, 'Q'), -6)
                 AND o.ORDER_DT < TRUNC(SYSDATE, 'Q')
               GROUP BY
                     o.CUST_ID
          )
          , TIERED AS (
              SELECT
                     CASE WHEN q.PREV_AMT >= 1000000 THEN 'A' WHEN q.PREV_AMT >= 300000 THEN 'B' WHEN q.PREV_AMT > 0 THEN 'C' ELSE '-' END AS PREV_TIER
                   , CASE WHEN q.CUR_AMT >= 1000000 THEN 'A' WHEN q.CUR_AMT >= 300000 THEN 'B' WHEN q.CUR_AMT > 0 THEN 'C' ELSE '-' END AS CUR_TIER
                FROM Q q
          )
          SELECT
                 t.PREV_TIER
               , t.CUR_TIER
               , COUNT(*) AS CUST_CNT
            FROM TIERED t
           GROUP BY
                 t.PREV_TIER
               , t.CUR_TIER
           ORDER BY
                 t.PREV_TIER
               , t.CUR_TIER""",
          """
          WITH Q AS (
              SELECT
                     o.CUST_ID
                   , SUM(CASE WHEN o.ORDER_DT < DATE_TRUNC('QUARTER', CURRENT_DATE) - INTERVAL '3 months' THEN o.AMOUNT ELSE 0 END) AS PREV_AMT
                   , SUM(CASE WHEN o.ORDER_DT >= DATE_TRUNC('QUARTER', CURRENT_DATE) - INTERVAL '3 months' THEN o.AMOUNT ELSE 0 END) AS CUR_AMT
                FROM ORDERS o
               WHERE o.ORDER_DT >= DATE_TRUNC('QUARTER', CURRENT_DATE) - INTERVAL '6 months'
                 AND o.ORDER_DT < DATE_TRUNC('QUARTER', CURRENT_DATE)
               GROUP BY
                     o.CUST_ID
          )
          , TIERED AS (
              SELECT
                     CASE WHEN q.PREV_AMT >= 1000000 THEN 'A' WHEN q.PREV_AMT >= 300000 THEN 'B' WHEN q.PREV_AMT > 0 THEN 'C' ELSE '-' END AS PREV_TIER
                   , CASE WHEN q.CUR_AMT >= 1000000 THEN 'A' WHEN q.CUR_AMT >= 300000 THEN 'B' WHEN q.CUR_AMT > 0 THEN 'C' ELSE '-' END AS CUR_TIER
                FROM Q q
          )
          SELECT
                 t.PREV_TIER
               , t.CUR_TIER
               , COUNT(*) AS CUST_CNT
            FROM TIERED t
           GROUP BY
                 t.PREV_TIER
               , t.CUR_TIER
           ORDER BY
                 t.PREV_TIER
               , t.CUR_TIER"""),
      ex(TREND, "추세선 기울기 (달마다 평균 얼마씩 느나)", "다 끝난 최근 24개월 매출에 직선을 맞춰(REGR_SLOPE) 한 달에 평균 얼마씩 늘거나 주는지. R2 는 0 ~ 1, 1 에 가까울수록 직선에 잘 맞습니다.",
          """
          WITH MONTHLY AS (
              SELECT
                     TO_CHAR(o.ORDER_DT, 'YYYY-MM') AS YM
                   , SUM(o.AMOUNT) AS AMT
                FROM ORDERS o
               WHERE o.ORDER_DT >= ADD_MONTHS(TRUNC(SYSDATE, 'MM'), -24)
                 AND o.ORDER_DT < TRUNC(SYSDATE, 'MM')
               GROUP BY
                     TO_CHAR(o.ORDER_DT, 'YYYY-MM')
          )
          , NUMBERED AS (
              SELECT
                     m.AMT
                   , ROW_NUMBER() OVER (ORDER BY m.YM) AS X
                FROM MONTHLY m
          )
          SELECT
                 COUNT(*) AS MONTHS
               , ROUND(REGR_SLOPE(n.AMT, n.X)) AS SLOPE_PER_MONTH
               , ROUND(REGR_INTERCEPT(n.AMT, n.X)) AS INTERCEPT
               , ROUND(REGR_R2(n.AMT, n.X), 3) AS R2
            FROM NUMBERED n""",
          """
          WITH MONTHLY AS (
              SELECT
                     TO_CHAR(o.ORDER_DT, 'YYYY-MM') AS YM
                   , SUM(o.AMOUNT) AS AMT
                FROM ORDERS o
               WHERE o.ORDER_DT >= DATE_TRUNC('MONTH', CURRENT_DATE) - INTERVAL '24 months'
                 AND o.ORDER_DT < DATE_TRUNC('MONTH', CURRENT_DATE)
               GROUP BY
                     TO_CHAR(o.ORDER_DT, 'YYYY-MM')
          )
          , NUMBERED AS (
              SELECT
                     m.AMT
                   , ROW_NUMBER() OVER (ORDER BY m.YM) AS X
                FROM MONTHLY m
          )
          SELECT
                 COUNT(*) AS MONTHS
               , ROUND(CAST(REGR_SLOPE(n.AMT, n.X) AS NUMERIC)) AS SLOPE_PER_MONTH
               , ROUND(CAST(REGR_INTERCEPT(n.AMT, n.X) AS NUMERIC)) AS INTERCEPT
               , ROUND(CAST(REGR_R2(n.AMT, n.X) AS NUMERIC), 3) AS R2
            FROM NUMBERED n"""),
      ex(TREND, "다음 달 매출 예상 (추세선 · 최근 3개월 평균)", "다 끝난 최근 24개월 추세선을 한 달 더 늘린 값과 최근 3개월 평균을 나란히. 두 값이 크게 다르면 최근 흐름이 바뀐 것입니다.",
          """
          WITH MONTHLY AS (
              SELECT
                     TO_CHAR(o.ORDER_DT, 'YYYY-MM') AS YM
                   , SUM(o.AMOUNT) AS AMT
                FROM ORDERS o
               WHERE o.ORDER_DT >= ADD_MONTHS(TRUNC(SYSDATE, 'MM'), -24)
                 AND o.ORDER_DT < TRUNC(SYSDATE, 'MM')
               GROUP BY
                     TO_CHAR(o.ORDER_DT, 'YYYY-MM')
          )
          , NUMBERED AS (
              SELECT
                     m.AMT
                   , ROW_NUMBER() OVER (ORDER BY m.YM) AS X
                   , ROW_NUMBER() OVER (ORDER BY m.YM DESC) AS FROM_END
                FROM MONTHLY m
          )
          SELECT
                 ROUND(REGR_INTERCEPT(n.AMT, n.X) + REGR_SLOPE(n.AMT, n.X) * (COUNT(*) + 1)) AS TREND_NEXT
               , ROUND(AVG(CASE WHEN n.FROM_END <= 3 THEN n.AMT END)) AS AVG_LAST_3
            FROM NUMBERED n""",
          """
          WITH MONTHLY AS (
              SELECT
                     TO_CHAR(o.ORDER_DT, 'YYYY-MM') AS YM
                   , SUM(o.AMOUNT) AS AMT
                FROM ORDERS o
               WHERE o.ORDER_DT >= DATE_TRUNC('MONTH', CURRENT_DATE) - INTERVAL '24 months'
                 AND o.ORDER_DT < DATE_TRUNC('MONTH', CURRENT_DATE)
               GROUP BY
                     TO_CHAR(o.ORDER_DT, 'YYYY-MM')
          )
          , NUMBERED AS (
              SELECT
                     m.AMT
                   , ROW_NUMBER() OVER (ORDER BY m.YM) AS X
                   , ROW_NUMBER() OVER (ORDER BY m.YM DESC) AS FROM_END
                FROM MONTHLY m
          )
          SELECT
                 ROUND(CAST(REGR_INTERCEPT(n.AMT, n.X) + REGR_SLOPE(n.AMT, n.X) * (COUNT(*) + 1) AS NUMERIC)) AS TREND_NEXT
               , ROUND(AVG(CASE WHEN n.FROM_END <= 3 THEN n.AMT END)) AS AVG_LAST_3
            FROM NUMBERED n"""),
      ex(TREND, "계절 지수 (몇 월이 평소보다 몇 배)", "다 끝난 달만으로 1 ~ 12월마다 달 평균 매출 ÷ 전체 달 평균. 1.2 면 그달이 평소보다 20% 많습니다. 목표를 달마다 나눌 때 씁니다.",
          """
          WITH MONTHLY AS (
              SELECT
                     EXTRACT(YEAR FROM o.ORDER_DT) AS YY
                   , EXTRACT(MONTH FROM o.ORDER_DT) AS MM
                   , SUM(o.AMOUNT) AS AMT
                FROM ORDERS o
               WHERE o.ORDER_DT < TRUNC(SYSDATE, 'MM')
               GROUP BY
                     EXTRACT(YEAR FROM o.ORDER_DT)
                   , EXTRACT(MONTH FROM o.ORDER_DT)
          )
          SELECT
                 m.MM
               , COUNT(*) AS YEARS
               , ROUND(AVG(m.AMT)) AS AVG_AMT
               , ROUND(AVG(m.AMT) / AVG(AVG(m.AMT)) OVER (), 2) AS SEASON_IDX
            FROM MONTHLY m
           GROUP BY
                 m.MM
           ORDER BY
                 m.MM""",
          """
          WITH MONTHLY AS (
              SELECT
                     EXTRACT(YEAR FROM o.ORDER_DT) AS YY
                   , EXTRACT(MONTH FROM o.ORDER_DT) AS MM
                   , SUM(o.AMOUNT) AS AMT
                FROM ORDERS o
               WHERE o.ORDER_DT < DATE_TRUNC('MONTH', CURRENT_DATE)
               GROUP BY
                     EXTRACT(YEAR FROM o.ORDER_DT)
                   , EXTRACT(MONTH FROM o.ORDER_DT)
          )
          SELECT
                 m.MM
               , COUNT(*) AS YEARS
               , ROUND(AVG(m.AMT)) AS AVG_AMT
               , ROUND(AVG(m.AMT) / AVG(AVG(m.AMT)) OVER (), 2) AS SEASON_IDX
            FROM MONTHLY m
           GROUP BY
                 m.MM
           ORDER BY
                 m.MM"""),
      ex(BIZ_PPAP, "대상 프로젝트 (P2 · SOP 일정이 기간 안)", "고객 일정의 P2 · SOP 를 사용자 시간대 달로 바꿔 기간 안인 프로젝트. P2_IN · SOP_IN 이 1 이면 그 날짜를 강조해 보이면 됩니다.",
          """
          -- [기준]
          -- 1. 대상 프로젝트: 고객 일정(SCHEDULE_TYPE = 'CUSTOMER')의 최신 행(LAST_YN = 1) 중 P2 · SOP 계획 시각(PLAN_TS, UTC 저장)을
          --    사용자 시간대로 바꾼 'YYYY-MM' 이 :fromYm ~ :toYm(비우면 이번 달) 안에 드는 프로젝트. 둘 다 들어도 한 번만.
          WITH MS AS (
              SELECT
                     m.PROJECT_ID
                   , m.MILESTONE_CD
                   , TO_CHAR(FROM_TZ(CAST(m.PLAN_TS AS TIMESTAMP), 'UTC') AT TIME ZONE COALESCE(:tz, 'Asia/Seoul'), 'YYYY-MM-DD') AS PLAN_DAY
                FROM PROJECT_MILESTONE m
               WHERE m.SCHEDULE_TYPE = 'CUSTOMER'
                 AND m.LAST_YN = 1
                 AND m.MILESTONE_CD IN ('P2', 'SOP')
          ), PRJ AS (
              SELECT
                     p.PROJECT_ID
                   , p.PROJECT_NAME
                   , p.CORP_CD
                   , MAX(CASE WHEN s.MILESTONE_CD = 'P2' THEN s.PLAN_DAY END) AS P2_DAY
                   , MAX(CASE WHEN s.MILESTONE_CD = 'SOP' THEN s.PLAN_DAY END) AS SOP_DAY
                   , MAX(CASE WHEN s.MILESTONE_CD = 'P2' AND SUBSTR(s.PLAN_DAY, 1, 7) BETWEEN COALESCE(:fromYm, TO_CHAR(SYSDATE, 'YYYY-MM')) AND COALESCE(:toYm, TO_CHAR(SYSDATE, 'YYYY-MM')) THEN 1 ELSE 0 END) AS P2_IN
                   , MAX(CASE WHEN s.MILESTONE_CD = 'SOP' AND SUBSTR(s.PLAN_DAY, 1, 7) BETWEEN COALESCE(:fromYm, TO_CHAR(SYSDATE, 'YYYY-MM')) AND COALESCE(:toYm, TO_CHAR(SYSDATE, 'YYYY-MM')) THEN 1 ELSE 0 END) AS SOP_IN
                FROM PROJECT p
                   , MS s
               WHERE s.PROJECT_ID = p.PROJECT_ID
                 AND (:corpCd IS NULL OR p.CORP_CD = :corpCd)
                 AND (:productLineId IS NULL OR p.PRODUCT_LINE_ID = :productLineId)
               GROUP BY
                     p.PROJECT_ID
                   , p.PROJECT_NAME
                   , p.CORP_CD
              HAVING MAX(CASE WHEN SUBSTR(s.PLAN_DAY, 1, 7) BETWEEN COALESCE(:fromYm, TO_CHAR(SYSDATE, 'YYYY-MM')) AND COALESCE(:toYm, TO_CHAR(SYSDATE, 'YYYY-MM')) THEN 1 ELSE 0 END) = 1
          )
          SELECT
                 p.CORP_CD
               , p.PROJECT_ID
               , p.PROJECT_NAME
               , p.P2_DAY
               , p.SOP_DAY
               , p.P2_IN
               , p.SOP_IN
            FROM PRJ p
           ORDER BY
                 p.CORP_CD
               , p.PROJECT_ID""",
          """
          -- [기준]
          -- 1. 대상 프로젝트: 고객 일정(SCHEDULE_TYPE = 'CUSTOMER')의 최신 행(LAST_YN = 1) 중 P2 · SOP 계획 시각(PLAN_TS, UTC 저장)을
          --    사용자 시간대로 바꾼 'YYYY-MM' 이 :fromYm ~ :toYm(비우면 이번 달) 안에 드는 프로젝트. 둘 다 들어도 한 번만.
          WITH MS AS (
              SELECT
                     m.PROJECT_ID
                   , m.MILESTONE_CD
                   , TO_CHAR((m.PLAN_TS AT TIME ZONE 'UTC') AT TIME ZONE COALESCE(:tz, 'Asia/Seoul'), 'YYYY-MM-DD') AS PLAN_DAY
                FROM PROJECT_MILESTONE m
               WHERE m.SCHEDULE_TYPE = 'CUSTOMER'
                 AND m.LAST_YN = 1
                 AND m.MILESTONE_CD IN ('P2', 'SOP')
          ), PRJ AS (
              SELECT
                     p.PROJECT_ID
                   , p.PROJECT_NAME
                   , p.CORP_CD
                   , MAX(CASE WHEN s.MILESTONE_CD = 'P2' THEN s.PLAN_DAY END) AS P2_DAY
                   , MAX(CASE WHEN s.MILESTONE_CD = 'SOP' THEN s.PLAN_DAY END) AS SOP_DAY
                   , MAX(CASE WHEN s.MILESTONE_CD = 'P2' AND SUBSTR(s.PLAN_DAY, 1, 7) BETWEEN COALESCE(:fromYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')) AND COALESCE(:toYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')) THEN 1 ELSE 0 END) AS P2_IN
                   , MAX(CASE WHEN s.MILESTONE_CD = 'SOP' AND SUBSTR(s.PLAN_DAY, 1, 7) BETWEEN COALESCE(:fromYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')) AND COALESCE(:toYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')) THEN 1 ELSE 0 END) AS SOP_IN
                FROM PROJECT p
                   , MS s
               WHERE s.PROJECT_ID = p.PROJECT_ID
                 AND (:corpCd IS NULL OR p.CORP_CD = :corpCd)
                 AND (:productLineId IS NULL OR p.PRODUCT_LINE_ID = :productLineId)
               GROUP BY
                     p.PROJECT_ID
                   , p.PROJECT_NAME
                   , p.CORP_CD
              HAVING MAX(CASE WHEN SUBSTR(s.PLAN_DAY, 1, 7) BETWEEN COALESCE(:fromYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')) AND COALESCE(:toYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')) THEN 1 ELSE 0 END) = 1
          )
          SELECT
                 p.CORP_CD
               , p.PROJECT_ID
               , p.PROJECT_NAME
               , p.P2_DAY
               , p.SOP_DAY
               , p.P2_IN
               , p.SOP_IN
            FROM PRJ p
           ORDER BY
                 p.CORP_CD
               , p.PROJECT_ID"""),
      ex(BIZ_PPAP, "부품 판정 상세 (숫자 누르면 뜨는 팝업)", "요약의 숫자를 누를 때 같은 판정 식에 조건만 더해 엽니다. 그래서 팝업 건수가 누른 숫자와 같습니다. 판정(:judge) · 등급(:grade) · 프로젝트 · 부서 · 토글(:basis = ALL · P2 · SOP)을 비우면 전체.",
          """
          -- [기준]
          -- 1. 대상 프로젝트: 고객 일정(SCHEDULE_TYPE = 'CUSTOMER')의 최신 행(LAST_YN = 1) 중 P2 · SOP 계획 시각(PLAN_TS, UTC 저장)을
          --    사용자 시간대로 바꾼 'YYYY-MM' 이 :fromYm ~ :toYm(비우면 이번 달) 안에 드는 프로젝트. 둘 다 들어도 한 번만.
          -- 2. 대상 부품: PROJECT_PART.ACTIVE_YN = 1(공용품은 Active 링크만), LINK_STATUS 가 DELETE · DROP 인 것만 뺌(NULL 은 넣음).
          --    품번 + 협력사가 한 부품. 리비전이 여럿이어도 1건. 담당 부서는 그 부품 마지막 리비전의 DEV_DEPT_CD.
          -- 3. 판정: 승인 리비전 = 이 프로젝트에 연결된 리비전 중 PPAP 단계가 COMPLETED 인 가장 높은 REV_NO(숫자 비교).
          --    승인 = 마지막 리비전이 승인 리비전 / 설계변경 = 승인 뒤 더 높은 리비전이 들어옴 / 미승인 = 승인 리비전 없음.
          -- 4. 위험 등급: 같은 품번 + 협력사(프로젝트 무관)의 RISK 단계 중 REV_NO 가 가장 높은 1건이 COMPLETED 일 때만
          --    COALESCE(FINAL_GRADE_CD, GRADE_CD). 아니면 'None'.
          -- 5. 팝업 조건: :judge(APPROVED · CHANGE · UNAPPROVED) · :grade(H · M · L) · :projectId · :deptCd · :corpCd, 토글 :basis.
          WITH MS AS (
              SELECT
                     m.PROJECT_ID
                   , m.MILESTONE_CD
                   , TO_CHAR(FROM_TZ(CAST(m.PLAN_TS AS TIMESTAMP), 'UTC') AT TIME ZONE COALESCE(:tz, 'Asia/Seoul'), 'YYYY-MM-DD') AS PLAN_DAY
                FROM PROJECT_MILESTONE m
               WHERE m.SCHEDULE_TYPE = 'CUSTOMER'
                 AND m.LAST_YN = 1
                 AND m.MILESTONE_CD IN ('P2', 'SOP')
          ), PRJ AS (
              SELECT
                     p.PROJECT_ID
                   , p.PROJECT_NAME
                   , p.CORP_CD
                   , MAX(CASE WHEN s.MILESTONE_CD = 'P2' THEN s.PLAN_DAY END) AS P2_DAY
                   , MAX(CASE WHEN s.MILESTONE_CD = 'SOP' THEN s.PLAN_DAY END) AS SOP_DAY
                   , MAX(CASE WHEN s.MILESTONE_CD = 'P2' AND SUBSTR(s.PLAN_DAY, 1, 7) BETWEEN COALESCE(:fromYm, TO_CHAR(SYSDATE, 'YYYY-MM')) AND COALESCE(:toYm, TO_CHAR(SYSDATE, 'YYYY-MM')) THEN 1 ELSE 0 END) AS P2_IN
                   , MAX(CASE WHEN s.MILESTONE_CD = 'SOP' AND SUBSTR(s.PLAN_DAY, 1, 7) BETWEEN COALESCE(:fromYm, TO_CHAR(SYSDATE, 'YYYY-MM')) AND COALESCE(:toYm, TO_CHAR(SYSDATE, 'YYYY-MM')) THEN 1 ELSE 0 END) AS SOP_IN
                FROM PROJECT p
                   , MS s
               WHERE s.PROJECT_ID = p.PROJECT_ID
                 AND (:corpCd IS NULL OR p.CORP_CD = :corpCd)
                 AND (:productLineId IS NULL OR p.PRODUCT_LINE_ID = :productLineId)
               GROUP BY
                     p.PROJECT_ID
                   , p.PROJECT_NAME
                   , p.CORP_CD
              HAVING MAX(CASE WHEN SUBSTR(s.PLAN_DAY, 1, 7) BETWEEN COALESCE(:fromYm, TO_CHAR(SYSDATE, 'YYYY-MM')) AND COALESCE(:toYm, TO_CHAR(SYSDATE, 'YYYY-MM')) THEN 1 ELSE 0 END) = 1
          ), LNK AS (
              SELECT
                     l.PROJECT_ID
                   , r.PART_NO
                   , r.SUPPLIER_ID
                   , r.REV_NO
                   , r.DEV_DEPT_CD
                   , CASE WHEN EXISTS (SELECT 1
                                         FROM PART_STEP s
                                        WHERE s.PART_ID = r.PART_ID
                                          AND s.STEP_CD = 'PPAP'
                                          AND s.STATUS_CD = 'COMPLETED') THEN r.REV_NO END AS OK_REV
                FROM PRJ p
                   , PROJECT_PART l
                   , PART_REV r
               WHERE l.PROJECT_ID = p.PROJECT_ID
                 AND r.PART_ID = l.PART_ID
                 AND l.ACTIVE_YN = 1
                 AND (l.LINK_STATUS IS NULL OR l.LINK_STATUS NOT IN ('DELETE', 'DROP'))
          ), REVS AS (
              SELECT
                     k.PROJECT_ID
                   , k.PART_NO
                   , k.SUPPLIER_ID
                   , k.REV_NO
                   , k.DEV_DEPT_CD
                   , MAX(k.OK_REV) OVER (PARTITION BY k.PROJECT_ID, k.PART_NO, k.SUPPLIER_ID) AS APPROVED_REV
                   , ROW_NUMBER() OVER (PARTITION BY k.PROJECT_ID, k.PART_NO, k.SUPPLIER_ID ORDER BY k.REV_NO DESC) AS RN
                FROM LNK k
          ), JUDGED AS (
              SELECT
                     v.PROJECT_ID
                   , v.PART_NO
                   , v.SUPPLIER_ID
                   , v.DEV_DEPT_CD
                   , v.REV_NO AS LAST_REV
                   , v.APPROVED_REV
                   , CASE
                          WHEN v.APPROVED_REV IS NULL THEN 'UNAPPROVED'
                          WHEN v.REV_NO = v.APPROVED_REV THEN 'APPROVED'
                          ELSE 'CHANGE'
                     END AS JUDGE
                FROM REVS v
               WHERE v.RN = 1
                 AND (:deptIds IS NULL OR ',' || :deptIds || ',' LIKE '%,' || v.DEV_DEPT_CD || ',%')
          ), RISK_LAST AS (
              SELECT
                     r.PART_NO
                   , r.SUPPLIER_ID
                   , s.STEP_ID
                   , s.STATUS_CD
                   , ROW_NUMBER() OVER (PARTITION BY r.PART_NO, r.SUPPLIER_ID ORDER BY r.REV_NO DESC, s.STEP_ID DESC) AS RN
                FROM PART_REV r
                   , PART_STEP s
               WHERE s.PART_ID = r.PART_ID
                 AND s.STEP_CD = 'RISK'
          ), RISK AS (
              SELECT
                     x.PART_NO
                   , x.SUPPLIER_ID
                   , CASE WHEN x.STATUS_CD = 'COMPLETED' THEN COALESCE(g.FINAL_GRADE_CD, g.GRADE_CD) END AS GRADE
                FROM RISK_LAST x
               , RISK_GRADE g
               WHERE x.RN = 1
                 AND x.STEP_ID = g.STEP_ID(+)
          ), DETAIL AS (
              SELECT
                     p.CORP_CD
                   , j.DEV_DEPT_CD
                   , p.PROJECT_ID
                   , p.PROJECT_NAME
                   , p.P2_DAY
                   , p.SOP_DAY
                   , p.P2_IN
                   , p.SOP_IN
                   , j.PART_NO
                   , j.SUPPLIER_ID
                   , j.LAST_REV
                   , j.APPROVED_REV
                   , j.JUDGE
                   , COALESCE(r.GRADE, 'None') AS RISK_GRADE
                FROM JUDGED j
               , PRJ p
               , RISK r
               WHERE 1 = 1
                 AND p.PROJECT_ID = j.PROJECT_ID
                 AND j.PART_NO = r.PART_NO(+)
                 AND j.SUPPLIER_ID = r.SUPPLIER_ID(+)
          )
          SELECT
                 d.CORP_CD
               , d.DEV_DEPT_CD
               , d.PROJECT_NAME
               , d.PART_NO
               , d.SUPPLIER_ID
               , d.LAST_REV
               , d.APPROVED_REV
               , CASE d.JUDGE WHEN 'APPROVED' THEN '승인' WHEN 'CHANGE' THEN '설계변경(미승인)' ELSE '미승인' END AS JUDGE_NM
               , d.RISK_GRADE
               , d.P2_DAY
               , d.SOP_DAY
            FROM DETAIL d
           WHERE (COALESCE(:basis, 'ALL') = 'ALL' OR (:basis = 'P2' AND d.P2_IN = 1) OR (:basis = 'SOP' AND d.SOP_IN = 1))
             AND (:judge IS NULL OR d.JUDGE = :judge)
             AND (:grade IS NULL OR d.RISK_GRADE = :grade)
             AND (:projectId IS NULL OR d.PROJECT_ID = :projectId)
             AND (:deptCd IS NULL OR d.DEV_DEPT_CD = :deptCd)
           ORDER BY
                 d.CORP_CD
               , d.DEV_DEPT_CD
               , d.PROJECT_NAME
               , d.PART_NO
               , d.SUPPLIER_ID""",
          """
          -- [기준]
          -- 1. 대상 프로젝트: 고객 일정(SCHEDULE_TYPE = 'CUSTOMER')의 최신 행(LAST_YN = 1) 중 P2 · SOP 계획 시각(PLAN_TS, UTC 저장)을
          --    사용자 시간대로 바꾼 'YYYY-MM' 이 :fromYm ~ :toYm(비우면 이번 달) 안에 드는 프로젝트. 둘 다 들어도 한 번만.
          -- 2. 대상 부품: PROJECT_PART.ACTIVE_YN = 1(공용품은 Active 링크만), LINK_STATUS 가 DELETE · DROP 인 것만 뺌(NULL 은 넣음).
          --    품번 + 협력사가 한 부품. 리비전이 여럿이어도 1건. 담당 부서는 그 부품 마지막 리비전의 DEV_DEPT_CD.
          -- 3. 판정: 승인 리비전 = 이 프로젝트에 연결된 리비전 중 PPAP 단계가 COMPLETED 인 가장 높은 REV_NO(숫자 비교).
          --    승인 = 마지막 리비전이 승인 리비전 / 설계변경 = 승인 뒤 더 높은 리비전이 들어옴 / 미승인 = 승인 리비전 없음.
          -- 4. 위험 등급: 같은 품번 + 협력사(프로젝트 무관)의 RISK 단계 중 REV_NO 가 가장 높은 1건이 COMPLETED 일 때만
          --    COALESCE(FINAL_GRADE_CD, GRADE_CD). 아니면 'None'.
          -- 5. 팝업 조건: :judge(APPROVED · CHANGE · UNAPPROVED) · :grade(H · M · L) · :projectId · :deptCd · :corpCd, 토글 :basis.
          WITH MS AS (
              SELECT
                     m.PROJECT_ID
                   , m.MILESTONE_CD
                   , TO_CHAR((m.PLAN_TS AT TIME ZONE 'UTC') AT TIME ZONE COALESCE(:tz, 'Asia/Seoul'), 'YYYY-MM-DD') AS PLAN_DAY
                FROM PROJECT_MILESTONE m
               WHERE m.SCHEDULE_TYPE = 'CUSTOMER'
                 AND m.LAST_YN = 1
                 AND m.MILESTONE_CD IN ('P2', 'SOP')
          ), PRJ AS (
              SELECT
                     p.PROJECT_ID
                   , p.PROJECT_NAME
                   , p.CORP_CD
                   , MAX(CASE WHEN s.MILESTONE_CD = 'P2' THEN s.PLAN_DAY END) AS P2_DAY
                   , MAX(CASE WHEN s.MILESTONE_CD = 'SOP' THEN s.PLAN_DAY END) AS SOP_DAY
                   , MAX(CASE WHEN s.MILESTONE_CD = 'P2' AND SUBSTR(s.PLAN_DAY, 1, 7) BETWEEN COALESCE(:fromYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')) AND COALESCE(:toYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')) THEN 1 ELSE 0 END) AS P2_IN
                   , MAX(CASE WHEN s.MILESTONE_CD = 'SOP' AND SUBSTR(s.PLAN_DAY, 1, 7) BETWEEN COALESCE(:fromYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')) AND COALESCE(:toYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')) THEN 1 ELSE 0 END) AS SOP_IN
                FROM PROJECT p
                   , MS s
               WHERE s.PROJECT_ID = p.PROJECT_ID
                 AND (:corpCd IS NULL OR p.CORP_CD = :corpCd)
                 AND (:productLineId IS NULL OR p.PRODUCT_LINE_ID = :productLineId)
               GROUP BY
                     p.PROJECT_ID
                   , p.PROJECT_NAME
                   , p.CORP_CD
              HAVING MAX(CASE WHEN SUBSTR(s.PLAN_DAY, 1, 7) BETWEEN COALESCE(:fromYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')) AND COALESCE(:toYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')) THEN 1 ELSE 0 END) = 1
          ), LNK AS (
              SELECT
                     l.PROJECT_ID
                   , r.PART_NO
                   , r.SUPPLIER_ID
                   , r.REV_NO
                   , r.DEV_DEPT_CD
                   , CASE WHEN EXISTS (SELECT 1
                                         FROM PART_STEP s
                                        WHERE s.PART_ID = r.PART_ID
                                          AND s.STEP_CD = 'PPAP'
                                          AND s.STATUS_CD = 'COMPLETED') THEN r.REV_NO END AS OK_REV
                FROM PRJ p
                   , PROJECT_PART l
                   , PART_REV r
               WHERE l.PROJECT_ID = p.PROJECT_ID
                 AND r.PART_ID = l.PART_ID
                 AND l.ACTIVE_YN = 1
                 AND (l.LINK_STATUS IS NULL OR l.LINK_STATUS NOT IN ('DELETE', 'DROP'))
          ), REVS AS (
              SELECT
                     k.PROJECT_ID
                   , k.PART_NO
                   , k.SUPPLIER_ID
                   , k.REV_NO
                   , k.DEV_DEPT_CD
                   , MAX(k.OK_REV) OVER (PARTITION BY k.PROJECT_ID, k.PART_NO, k.SUPPLIER_ID) AS APPROVED_REV
                   , ROW_NUMBER() OVER (PARTITION BY k.PROJECT_ID, k.PART_NO, k.SUPPLIER_ID ORDER BY k.REV_NO DESC) AS RN
                FROM LNK k
          ), JUDGED AS (
              SELECT
                     v.PROJECT_ID
                   , v.PART_NO
                   , v.SUPPLIER_ID
                   , v.DEV_DEPT_CD
                   , v.REV_NO AS LAST_REV
                   , v.APPROVED_REV
                   , CASE
                          WHEN v.APPROVED_REV IS NULL THEN 'UNAPPROVED'
                          WHEN v.REV_NO = v.APPROVED_REV THEN 'APPROVED'
                          ELSE 'CHANGE'
                     END AS JUDGE
                FROM REVS v
               WHERE v.RN = 1
                 AND (:deptIds IS NULL OR ',' || :deptIds || ',' LIKE '%,' || v.DEV_DEPT_CD || ',%')
          ), RISK_LAST AS (
              SELECT
                     r.PART_NO
                   , r.SUPPLIER_ID
                   , s.STEP_ID
                   , s.STATUS_CD
                   , ROW_NUMBER() OVER (PARTITION BY r.PART_NO, r.SUPPLIER_ID ORDER BY r.REV_NO DESC, s.STEP_ID DESC) AS RN
                FROM PART_REV r
                   , PART_STEP s
               WHERE s.PART_ID = r.PART_ID
                 AND s.STEP_CD = 'RISK'
          ), RISK AS (
              SELECT
                     x.PART_NO
                   , x.SUPPLIER_ID
                   , CASE WHEN x.STATUS_CD = 'COMPLETED' THEN COALESCE(g.FINAL_GRADE_CD, g.GRADE_CD) END AS GRADE
                FROM RISK_LAST x
            LEFT JOIN RISK_GRADE g
              ON x.STEP_ID = g.STEP_ID
               WHERE x.RN = 1
          ), DETAIL AS (
              SELECT
                     p.CORP_CD
                   , j.DEV_DEPT_CD
                   , p.PROJECT_ID
                   , p.PROJECT_NAME
                   , p.P2_DAY
                   , p.SOP_DAY
                   , p.P2_IN
                   , p.SOP_IN
                   , j.PART_NO
                   , j.SUPPLIER_ID
                   , j.LAST_REV
                   , j.APPROVED_REV
                   , j.JUDGE
                   , COALESCE(r.GRADE, 'None') AS RISK_GRADE
                FROM JUDGED j
            JOIN PRJ p
              ON p.PROJECT_ID = j.PROJECT_ID
            LEFT JOIN RISK r
              ON j.PART_NO = r.PART_NO
                   AND j.SUPPLIER_ID = r.SUPPLIER_ID
               WHERE 1 = 1
          )
          SELECT
                 d.CORP_CD
               , d.DEV_DEPT_CD
               , d.PROJECT_NAME
               , d.PART_NO
               , d.SUPPLIER_ID
               , d.LAST_REV
               , d.APPROVED_REV
               , CASE d.JUDGE WHEN 'APPROVED' THEN '승인' WHEN 'CHANGE' THEN '설계변경(미승인)' ELSE '미승인' END AS JUDGE_NM
               , d.RISK_GRADE
               , d.P2_DAY
               , d.SOP_DAY
            FROM DETAIL d
           WHERE (COALESCE(:basis, 'ALL') = 'ALL' OR (:basis = 'P2' AND d.P2_IN = 1) OR (:basis = 'SOP' AND d.SOP_IN = 1))
             AND (:judge IS NULL OR d.JUDGE = :judge)
             AND (:grade IS NULL OR d.RISK_GRADE = :grade)
             AND (:projectId IS NULL OR d.PROJECT_ID = :projectId)
             AND (:deptCd IS NULL OR d.DEV_DEPT_CD = :deptCd)
           ORDER BY
                 d.CORP_CD
               , d.DEV_DEPT_CD
               , d.PROJECT_NAME
               , d.PART_NO
               , d.SUPPLIER_ID"""),
      ex(BIZ_PPAP, "요약 그리드 (법인 · 부서 · 프로젝트별 + 합계 줄)", "한 줄 = 법인 + 담당 부서 + 프로젝트. 같은 프로젝트라도 부서가 다르면 줄이 나뉩니다. 맨 끝 합계 줄은 토글로 걸러진 줄들의 합입니다.",
          """
          -- [기준]
          -- 1. 대상 프로젝트: 고객 일정(SCHEDULE_TYPE = 'CUSTOMER')의 최신 행(LAST_YN = 1) 중 P2 · SOP 계획 시각(PLAN_TS, UTC 저장)을
          --    사용자 시간대로 바꾼 'YYYY-MM' 이 :fromYm ~ :toYm(비우면 이번 달) 안에 드는 프로젝트. 둘 다 들어도 한 번만.
          -- 2. 대상 부품: PROJECT_PART.ACTIVE_YN = 1(공용품은 Active 링크만), LINK_STATUS 가 DELETE · DROP 인 것만 뺌(NULL 은 넣음).
          --    품번 + 협력사가 한 부품. 리비전이 여럿이어도 1건. 담당 부서는 그 부품 마지막 리비전의 DEV_DEPT_CD.
          -- 3. 판정: 승인 리비전 = 이 프로젝트에 연결된 리비전 중 PPAP 단계가 COMPLETED 인 가장 높은 REV_NO(숫자 비교).
          --    승인 = 마지막 리비전이 승인 리비전 / 설계변경 = 승인 뒤 더 높은 리비전이 들어옴 / 미승인 = 승인 리비전 없음.
          -- 4. 위험 등급: 같은 품번 + 협력사(프로젝트 무관)의 RISK 단계 중 REV_NO 가 가장 높은 1건이 COMPLETED 일 때만
          --    COALESCE(FINAL_GRADE_CD, GRADE_CD). 아니면 'None'.
          -- 5. 줄: 법인 + 담당 부서 + 프로젝트. 승인율 = 승인 ÷ Total. 합계 줄(ROW_KIND = 'SUM')은 같은 조건의 전체.
          WITH MS AS (
              SELECT
                     m.PROJECT_ID
                   , m.MILESTONE_CD
                   , TO_CHAR(FROM_TZ(CAST(m.PLAN_TS AS TIMESTAMP), 'UTC') AT TIME ZONE COALESCE(:tz, 'Asia/Seoul'), 'YYYY-MM-DD') AS PLAN_DAY
                FROM PROJECT_MILESTONE m
               WHERE m.SCHEDULE_TYPE = 'CUSTOMER'
                 AND m.LAST_YN = 1
                 AND m.MILESTONE_CD IN ('P2', 'SOP')
          ), PRJ AS (
              SELECT
                     p.PROJECT_ID
                   , p.PROJECT_NAME
                   , p.CORP_CD
                   , MAX(CASE WHEN s.MILESTONE_CD = 'P2' THEN s.PLAN_DAY END) AS P2_DAY
                   , MAX(CASE WHEN s.MILESTONE_CD = 'SOP' THEN s.PLAN_DAY END) AS SOP_DAY
                   , MAX(CASE WHEN s.MILESTONE_CD = 'P2' AND SUBSTR(s.PLAN_DAY, 1, 7) BETWEEN COALESCE(:fromYm, TO_CHAR(SYSDATE, 'YYYY-MM')) AND COALESCE(:toYm, TO_CHAR(SYSDATE, 'YYYY-MM')) THEN 1 ELSE 0 END) AS P2_IN
                   , MAX(CASE WHEN s.MILESTONE_CD = 'SOP' AND SUBSTR(s.PLAN_DAY, 1, 7) BETWEEN COALESCE(:fromYm, TO_CHAR(SYSDATE, 'YYYY-MM')) AND COALESCE(:toYm, TO_CHAR(SYSDATE, 'YYYY-MM')) THEN 1 ELSE 0 END) AS SOP_IN
                FROM PROJECT p
                   , MS s
               WHERE s.PROJECT_ID = p.PROJECT_ID
                 AND (:corpCd IS NULL OR p.CORP_CD = :corpCd)
                 AND (:productLineId IS NULL OR p.PRODUCT_LINE_ID = :productLineId)
               GROUP BY
                     p.PROJECT_ID
                   , p.PROJECT_NAME
                   , p.CORP_CD
              HAVING MAX(CASE WHEN SUBSTR(s.PLAN_DAY, 1, 7) BETWEEN COALESCE(:fromYm, TO_CHAR(SYSDATE, 'YYYY-MM')) AND COALESCE(:toYm, TO_CHAR(SYSDATE, 'YYYY-MM')) THEN 1 ELSE 0 END) = 1
          ), LNK AS (
              SELECT
                     l.PROJECT_ID
                   , r.PART_NO
                   , r.SUPPLIER_ID
                   , r.REV_NO
                   , r.DEV_DEPT_CD
                   , CASE WHEN EXISTS (SELECT 1
                                         FROM PART_STEP s
                                        WHERE s.PART_ID = r.PART_ID
                                          AND s.STEP_CD = 'PPAP'
                                          AND s.STATUS_CD = 'COMPLETED') THEN r.REV_NO END AS OK_REV
                FROM PRJ p
                   , PROJECT_PART l
                   , PART_REV r
               WHERE l.PROJECT_ID = p.PROJECT_ID
                 AND r.PART_ID = l.PART_ID
                 AND l.ACTIVE_YN = 1
                 AND (l.LINK_STATUS IS NULL OR l.LINK_STATUS NOT IN ('DELETE', 'DROP'))
          ), REVS AS (
              SELECT
                     k.PROJECT_ID
                   , k.PART_NO
                   , k.SUPPLIER_ID
                   , k.REV_NO
                   , k.DEV_DEPT_CD
                   , MAX(k.OK_REV) OVER (PARTITION BY k.PROJECT_ID, k.PART_NO, k.SUPPLIER_ID) AS APPROVED_REV
                   , ROW_NUMBER() OVER (PARTITION BY k.PROJECT_ID, k.PART_NO, k.SUPPLIER_ID ORDER BY k.REV_NO DESC) AS RN
                FROM LNK k
          ), JUDGED AS (
              SELECT
                     v.PROJECT_ID
                   , v.PART_NO
                   , v.SUPPLIER_ID
                   , v.DEV_DEPT_CD
                   , v.REV_NO AS LAST_REV
                   , v.APPROVED_REV
                   , CASE
                          WHEN v.APPROVED_REV IS NULL THEN 'UNAPPROVED'
                          WHEN v.REV_NO = v.APPROVED_REV THEN 'APPROVED'
                          ELSE 'CHANGE'
                     END AS JUDGE
                FROM REVS v
               WHERE v.RN = 1
                 AND (:deptIds IS NULL OR ',' || :deptIds || ',' LIKE '%,' || v.DEV_DEPT_CD || ',%')
          ), RISK_LAST AS (
              SELECT
                     r.PART_NO
                   , r.SUPPLIER_ID
                   , s.STEP_ID
                   , s.STATUS_CD
                   , ROW_NUMBER() OVER (PARTITION BY r.PART_NO, r.SUPPLIER_ID ORDER BY r.REV_NO DESC, s.STEP_ID DESC) AS RN
                FROM PART_REV r
                   , PART_STEP s
               WHERE s.PART_ID = r.PART_ID
                 AND s.STEP_CD = 'RISK'
          ), RISK AS (
              SELECT
                     x.PART_NO
                   , x.SUPPLIER_ID
                   , CASE WHEN x.STATUS_CD = 'COMPLETED' THEN COALESCE(g.FINAL_GRADE_CD, g.GRADE_CD) END AS GRADE
                FROM RISK_LAST x
               , RISK_GRADE g
               WHERE x.RN = 1
                 AND x.STEP_ID = g.STEP_ID(+)
          ), DETAIL AS (
              SELECT
                     p.CORP_CD
                   , j.DEV_DEPT_CD
                   , p.PROJECT_ID
                   , p.PROJECT_NAME
                   , p.P2_DAY
                   , p.SOP_DAY
                   , p.P2_IN
                   , p.SOP_IN
                   , j.PART_NO
                   , j.SUPPLIER_ID
                   , j.LAST_REV
                   , j.APPROVED_REV
                   , j.JUDGE
                   , COALESCE(r.GRADE, 'None') AS RISK_GRADE
                FROM JUDGED j
               , PRJ p
               , RISK r
               WHERE 1 = 1
                 AND p.PROJECT_ID = j.PROJECT_ID
                 AND j.PART_NO = r.PART_NO(+)
                 AND j.SUPPLIER_ID = r.SUPPLIER_ID(+)
          )
          SELECT
                 'ROW' AS ROW_KIND
               , d.CORP_CD
               , d.DEV_DEPT_CD
               , d.PROJECT_ID
               , d.PROJECT_NAME
               , d.P2_DAY
               , d.SOP_DAY
               , d.P2_IN
               , d.SOP_IN
               , COUNT(*) AS TOTAL_CNT
               , SUM(CASE WHEN d.JUDGE = 'APPROVED' THEN 1 ELSE 0 END) AS APPROVED_CNT
               , SUM(CASE WHEN d.JUDGE = 'CHANGE' THEN 1 ELSE 0 END) AS CHANGE_CNT
               , SUM(CASE WHEN d.JUDGE = 'UNAPPROVED' THEN 1 ELSE 0 END) AS UNAPPROVED_CNT
               , ROUND(100.0 * SUM(CASE WHEN d.JUDGE = 'APPROVED' THEN 1 ELSE 0 END) / COUNT(*), 1) AS APPROVED_PCT
               , SUM(CASE WHEN d.RISK_GRADE = 'H' THEN 1 ELSE 0 END) AS RISK_H
               , SUM(CASE WHEN d.RISK_GRADE = 'M' THEN 1 ELSE 0 END) AS RISK_M
               , SUM(CASE WHEN d.RISK_GRADE = 'L' THEN 1 ELSE 0 END) AS RISK_L
               , SUM(CASE WHEN d.RISK_GRADE = 'None' THEN 1 ELSE 0 END) AS RISK_NONE
            FROM DETAIL d
           WHERE (COALESCE(:basis, 'ALL') = 'ALL' OR (:basis = 'P2' AND d.P2_IN = 1) OR (:basis = 'SOP' AND d.SOP_IN = 1))
           GROUP BY
                 d.CORP_CD
               , d.DEV_DEPT_CD
               , d.PROJECT_ID
               , d.PROJECT_NAME
               , d.P2_DAY
               , d.SOP_DAY
               , d.P2_IN
               , d.SOP_IN
           UNION ALL
          SELECT
                 'SUM'
               , NULL
               , NULL
               , NULL
               , '합계'
               , NULL
               , NULL
               , NULL
               , NULL
               , COUNT(*) AS TOTAL_CNT
               , SUM(CASE WHEN d.JUDGE = 'APPROVED' THEN 1 ELSE 0 END) AS APPROVED_CNT
               , SUM(CASE WHEN d.JUDGE = 'CHANGE' THEN 1 ELSE 0 END) AS CHANGE_CNT
               , SUM(CASE WHEN d.JUDGE = 'UNAPPROVED' THEN 1 ELSE 0 END) AS UNAPPROVED_CNT
               , ROUND(100.0 * SUM(CASE WHEN d.JUDGE = 'APPROVED' THEN 1 ELSE 0 END) / COUNT(*), 1) AS APPROVED_PCT
               , SUM(CASE WHEN d.RISK_GRADE = 'H' THEN 1 ELSE 0 END) AS RISK_H
               , SUM(CASE WHEN d.RISK_GRADE = 'M' THEN 1 ELSE 0 END) AS RISK_M
               , SUM(CASE WHEN d.RISK_GRADE = 'L' THEN 1 ELSE 0 END) AS RISK_L
               , SUM(CASE WHEN d.RISK_GRADE = 'None' THEN 1 ELSE 0 END) AS RISK_NONE
            FROM DETAIL d
           WHERE (COALESCE(:basis, 'ALL') = 'ALL' OR (:basis = 'P2' AND d.P2_IN = 1) OR (:basis = 'SOP' AND d.SOP_IN = 1))
          HAVING COUNT(*) > 0
           ORDER BY
                 1 DESC
               , 2
               , 3
               , 5""",
          """
          -- [기준]
          -- 1. 대상 프로젝트: 고객 일정(SCHEDULE_TYPE = 'CUSTOMER')의 최신 행(LAST_YN = 1) 중 P2 · SOP 계획 시각(PLAN_TS, UTC 저장)을
          --    사용자 시간대로 바꾼 'YYYY-MM' 이 :fromYm ~ :toYm(비우면 이번 달) 안에 드는 프로젝트. 둘 다 들어도 한 번만.
          -- 2. 대상 부품: PROJECT_PART.ACTIVE_YN = 1(공용품은 Active 링크만), LINK_STATUS 가 DELETE · DROP 인 것만 뺌(NULL 은 넣음).
          --    품번 + 협력사가 한 부품. 리비전이 여럿이어도 1건. 담당 부서는 그 부품 마지막 리비전의 DEV_DEPT_CD.
          -- 3. 판정: 승인 리비전 = 이 프로젝트에 연결된 리비전 중 PPAP 단계가 COMPLETED 인 가장 높은 REV_NO(숫자 비교).
          --    승인 = 마지막 리비전이 승인 리비전 / 설계변경 = 승인 뒤 더 높은 리비전이 들어옴 / 미승인 = 승인 리비전 없음.
          -- 4. 위험 등급: 같은 품번 + 협력사(프로젝트 무관)의 RISK 단계 중 REV_NO 가 가장 높은 1건이 COMPLETED 일 때만
          --    COALESCE(FINAL_GRADE_CD, GRADE_CD). 아니면 'None'.
          -- 5. 줄: 법인 + 담당 부서 + 프로젝트. 승인율 = 승인 ÷ Total. 합계 줄(ROW_KIND = 'SUM')은 같은 조건의 전체.
          WITH MS AS (
              SELECT
                     m.PROJECT_ID
                   , m.MILESTONE_CD
                   , TO_CHAR((m.PLAN_TS AT TIME ZONE 'UTC') AT TIME ZONE COALESCE(:tz, 'Asia/Seoul'), 'YYYY-MM-DD') AS PLAN_DAY
                FROM PROJECT_MILESTONE m
               WHERE m.SCHEDULE_TYPE = 'CUSTOMER'
                 AND m.LAST_YN = 1
                 AND m.MILESTONE_CD IN ('P2', 'SOP')
          ), PRJ AS (
              SELECT
                     p.PROJECT_ID
                   , p.PROJECT_NAME
                   , p.CORP_CD
                   , MAX(CASE WHEN s.MILESTONE_CD = 'P2' THEN s.PLAN_DAY END) AS P2_DAY
                   , MAX(CASE WHEN s.MILESTONE_CD = 'SOP' THEN s.PLAN_DAY END) AS SOP_DAY
                   , MAX(CASE WHEN s.MILESTONE_CD = 'P2' AND SUBSTR(s.PLAN_DAY, 1, 7) BETWEEN COALESCE(:fromYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')) AND COALESCE(:toYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')) THEN 1 ELSE 0 END) AS P2_IN
                   , MAX(CASE WHEN s.MILESTONE_CD = 'SOP' AND SUBSTR(s.PLAN_DAY, 1, 7) BETWEEN COALESCE(:fromYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')) AND COALESCE(:toYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')) THEN 1 ELSE 0 END) AS SOP_IN
                FROM PROJECT p
                   , MS s
               WHERE s.PROJECT_ID = p.PROJECT_ID
                 AND (:corpCd IS NULL OR p.CORP_CD = :corpCd)
                 AND (:productLineId IS NULL OR p.PRODUCT_LINE_ID = :productLineId)
               GROUP BY
                     p.PROJECT_ID
                   , p.PROJECT_NAME
                   , p.CORP_CD
              HAVING MAX(CASE WHEN SUBSTR(s.PLAN_DAY, 1, 7) BETWEEN COALESCE(:fromYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')) AND COALESCE(:toYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')) THEN 1 ELSE 0 END) = 1
          ), LNK AS (
              SELECT
                     l.PROJECT_ID
                   , r.PART_NO
                   , r.SUPPLIER_ID
                   , r.REV_NO
                   , r.DEV_DEPT_CD
                   , CASE WHEN EXISTS (SELECT 1
                                         FROM PART_STEP s
                                        WHERE s.PART_ID = r.PART_ID
                                          AND s.STEP_CD = 'PPAP'
                                          AND s.STATUS_CD = 'COMPLETED') THEN r.REV_NO END AS OK_REV
                FROM PRJ p
                   , PROJECT_PART l
                   , PART_REV r
               WHERE l.PROJECT_ID = p.PROJECT_ID
                 AND r.PART_ID = l.PART_ID
                 AND l.ACTIVE_YN = 1
                 AND (l.LINK_STATUS IS NULL OR l.LINK_STATUS NOT IN ('DELETE', 'DROP'))
          ), REVS AS (
              SELECT
                     k.PROJECT_ID
                   , k.PART_NO
                   , k.SUPPLIER_ID
                   , k.REV_NO
                   , k.DEV_DEPT_CD
                   , MAX(k.OK_REV) OVER (PARTITION BY k.PROJECT_ID, k.PART_NO, k.SUPPLIER_ID) AS APPROVED_REV
                   , ROW_NUMBER() OVER (PARTITION BY k.PROJECT_ID, k.PART_NO, k.SUPPLIER_ID ORDER BY k.REV_NO DESC) AS RN
                FROM LNK k
          ), JUDGED AS (
              SELECT
                     v.PROJECT_ID
                   , v.PART_NO
                   , v.SUPPLIER_ID
                   , v.DEV_DEPT_CD
                   , v.REV_NO AS LAST_REV
                   , v.APPROVED_REV
                   , CASE
                          WHEN v.APPROVED_REV IS NULL THEN 'UNAPPROVED'
                          WHEN v.REV_NO = v.APPROVED_REV THEN 'APPROVED'
                          ELSE 'CHANGE'
                     END AS JUDGE
                FROM REVS v
               WHERE v.RN = 1
                 AND (:deptIds IS NULL OR ',' || :deptIds || ',' LIKE '%,' || v.DEV_DEPT_CD || ',%')
          ), RISK_LAST AS (
              SELECT
                     r.PART_NO
                   , r.SUPPLIER_ID
                   , s.STEP_ID
                   , s.STATUS_CD
                   , ROW_NUMBER() OVER (PARTITION BY r.PART_NO, r.SUPPLIER_ID ORDER BY r.REV_NO DESC, s.STEP_ID DESC) AS RN
                FROM PART_REV r
                   , PART_STEP s
               WHERE s.PART_ID = r.PART_ID
                 AND s.STEP_CD = 'RISK'
          ), RISK AS (
              SELECT
                     x.PART_NO
                   , x.SUPPLIER_ID
                   , CASE WHEN x.STATUS_CD = 'COMPLETED' THEN COALESCE(g.FINAL_GRADE_CD, g.GRADE_CD) END AS GRADE
                FROM RISK_LAST x
            LEFT JOIN RISK_GRADE g
              ON x.STEP_ID = g.STEP_ID
               WHERE x.RN = 1
          ), DETAIL AS (
              SELECT
                     p.CORP_CD
                   , j.DEV_DEPT_CD
                   , p.PROJECT_ID
                   , p.PROJECT_NAME
                   , p.P2_DAY
                   , p.SOP_DAY
                   , p.P2_IN
                   , p.SOP_IN
                   , j.PART_NO
                   , j.SUPPLIER_ID
                   , j.LAST_REV
                   , j.APPROVED_REV
                   , j.JUDGE
                   , COALESCE(r.GRADE, 'None') AS RISK_GRADE
                FROM JUDGED j
            JOIN PRJ p
              ON p.PROJECT_ID = j.PROJECT_ID
            LEFT JOIN RISK r
              ON j.PART_NO = r.PART_NO
                   AND j.SUPPLIER_ID = r.SUPPLIER_ID
               WHERE 1 = 1
          )
          SELECT
                 'ROW' AS ROW_KIND
               , d.CORP_CD
               , d.DEV_DEPT_CD
               , d.PROJECT_ID
               , d.PROJECT_NAME
               , d.P2_DAY
               , d.SOP_DAY
               , d.P2_IN
               , d.SOP_IN
               , COUNT(*) AS TOTAL_CNT
               , SUM(CASE WHEN d.JUDGE = 'APPROVED' THEN 1 ELSE 0 END) AS APPROVED_CNT
               , SUM(CASE WHEN d.JUDGE = 'CHANGE' THEN 1 ELSE 0 END) AS CHANGE_CNT
               , SUM(CASE WHEN d.JUDGE = 'UNAPPROVED' THEN 1 ELSE 0 END) AS UNAPPROVED_CNT
               , ROUND(100.0 * SUM(CASE WHEN d.JUDGE = 'APPROVED' THEN 1 ELSE 0 END) / COUNT(*), 1) AS APPROVED_PCT
               , SUM(CASE WHEN d.RISK_GRADE = 'H' THEN 1 ELSE 0 END) AS RISK_H
               , SUM(CASE WHEN d.RISK_GRADE = 'M' THEN 1 ELSE 0 END) AS RISK_M
               , SUM(CASE WHEN d.RISK_GRADE = 'L' THEN 1 ELSE 0 END) AS RISK_L
               , SUM(CASE WHEN d.RISK_GRADE = 'None' THEN 1 ELSE 0 END) AS RISK_NONE
            FROM DETAIL d
           WHERE (COALESCE(:basis, 'ALL') = 'ALL' OR (:basis = 'P2' AND d.P2_IN = 1) OR (:basis = 'SOP' AND d.SOP_IN = 1))
           GROUP BY
                 d.CORP_CD
               , d.DEV_DEPT_CD
               , d.PROJECT_ID
               , d.PROJECT_NAME
               , d.P2_DAY
               , d.SOP_DAY
               , d.P2_IN
               , d.SOP_IN
           UNION ALL
          SELECT
                 'SUM'
               , NULL
               , NULL
               , NULL
               , '합계'
               , NULL
               , NULL
               , NULL
               , NULL
               , COUNT(*) AS TOTAL_CNT
               , SUM(CASE WHEN d.JUDGE = 'APPROVED' THEN 1 ELSE 0 END) AS APPROVED_CNT
               , SUM(CASE WHEN d.JUDGE = 'CHANGE' THEN 1 ELSE 0 END) AS CHANGE_CNT
               , SUM(CASE WHEN d.JUDGE = 'UNAPPROVED' THEN 1 ELSE 0 END) AS UNAPPROVED_CNT
               , ROUND(100.0 * SUM(CASE WHEN d.JUDGE = 'APPROVED' THEN 1 ELSE 0 END) / COUNT(*), 1) AS APPROVED_PCT
               , SUM(CASE WHEN d.RISK_GRADE = 'H' THEN 1 ELSE 0 END) AS RISK_H
               , SUM(CASE WHEN d.RISK_GRADE = 'M' THEN 1 ELSE 0 END) AS RISK_M
               , SUM(CASE WHEN d.RISK_GRADE = 'L' THEN 1 ELSE 0 END) AS RISK_L
               , SUM(CASE WHEN d.RISK_GRADE = 'None' THEN 1 ELSE 0 END) AS RISK_NONE
            FROM DETAIL d
           WHERE (COALESCE(:basis, 'ALL') = 'ALL' OR (:basis = 'P2' AND d.P2_IN = 1) OR (:basis = 'SOP' AND d.SOP_IN = 1))
          HAVING COUNT(*) > 0
           ORDER BY
                 1 DESC
               , 2
               , 3
               , 5"""),
      ex(BIZ_PPAP, "도넛 (승인 · 설계변경 · 미승인과 가운데 승인율)", "한 줄로 세 구간 건수와 가운데에 쓸 승인율. 미승인 = Total − 승인 − 설계변경 이 되는지 CHECK_OK 로 함께 봅니다.",
          """
          -- [기준]
          -- 1. 대상 프로젝트: 고객 일정(SCHEDULE_TYPE = 'CUSTOMER')의 최신 행(LAST_YN = 1) 중 P2 · SOP 계획 시각(PLAN_TS, UTC 저장)을
          --    사용자 시간대로 바꾼 'YYYY-MM' 이 :fromYm ~ :toYm(비우면 이번 달) 안에 드는 프로젝트. 둘 다 들어도 한 번만.
          -- 2. 대상 부품: PROJECT_PART.ACTIVE_YN = 1(공용품은 Active 링크만), LINK_STATUS 가 DELETE · DROP 인 것만 뺌(NULL 은 넣음).
          --    품번 + 협력사가 한 부품. 리비전이 여럿이어도 1건. 담당 부서는 그 부품 마지막 리비전의 DEV_DEPT_CD.
          -- 3. 판정: 승인 리비전 = 이 프로젝트에 연결된 리비전 중 PPAP 단계가 COMPLETED 인 가장 높은 REV_NO(숫자 비교).
          --    승인 = 마지막 리비전이 승인 리비전 / 설계변경 = 승인 뒤 더 높은 리비전이 들어옴 / 미승인 = 승인 리비전 없음.
          -- 4. 위험 등급: 같은 품번 + 협력사(프로젝트 무관)의 RISK 단계 중 REV_NO 가 가장 높은 1건이 COMPLETED 일 때만
          --    COALESCE(FINAL_GRADE_CD, GRADE_CD). 아니면 'None'.
          -- 5. 도넛 가운데 승인율 = 승인 ÷ Total(토글로 걸러진 전체).
          WITH MS AS (
              SELECT
                     m.PROJECT_ID
                   , m.MILESTONE_CD
                   , TO_CHAR(FROM_TZ(CAST(m.PLAN_TS AS TIMESTAMP), 'UTC') AT TIME ZONE COALESCE(:tz, 'Asia/Seoul'), 'YYYY-MM-DD') AS PLAN_DAY
                FROM PROJECT_MILESTONE m
               WHERE m.SCHEDULE_TYPE = 'CUSTOMER'
                 AND m.LAST_YN = 1
                 AND m.MILESTONE_CD IN ('P2', 'SOP')
          ), PRJ AS (
              SELECT
                     p.PROJECT_ID
                   , p.PROJECT_NAME
                   , p.CORP_CD
                   , MAX(CASE WHEN s.MILESTONE_CD = 'P2' THEN s.PLAN_DAY END) AS P2_DAY
                   , MAX(CASE WHEN s.MILESTONE_CD = 'SOP' THEN s.PLAN_DAY END) AS SOP_DAY
                   , MAX(CASE WHEN s.MILESTONE_CD = 'P2' AND SUBSTR(s.PLAN_DAY, 1, 7) BETWEEN COALESCE(:fromYm, TO_CHAR(SYSDATE, 'YYYY-MM')) AND COALESCE(:toYm, TO_CHAR(SYSDATE, 'YYYY-MM')) THEN 1 ELSE 0 END) AS P2_IN
                   , MAX(CASE WHEN s.MILESTONE_CD = 'SOP' AND SUBSTR(s.PLAN_DAY, 1, 7) BETWEEN COALESCE(:fromYm, TO_CHAR(SYSDATE, 'YYYY-MM')) AND COALESCE(:toYm, TO_CHAR(SYSDATE, 'YYYY-MM')) THEN 1 ELSE 0 END) AS SOP_IN
                FROM PROJECT p
                   , MS s
               WHERE s.PROJECT_ID = p.PROJECT_ID
                 AND (:corpCd IS NULL OR p.CORP_CD = :corpCd)
                 AND (:productLineId IS NULL OR p.PRODUCT_LINE_ID = :productLineId)
               GROUP BY
                     p.PROJECT_ID
                   , p.PROJECT_NAME
                   , p.CORP_CD
              HAVING MAX(CASE WHEN SUBSTR(s.PLAN_DAY, 1, 7) BETWEEN COALESCE(:fromYm, TO_CHAR(SYSDATE, 'YYYY-MM')) AND COALESCE(:toYm, TO_CHAR(SYSDATE, 'YYYY-MM')) THEN 1 ELSE 0 END) = 1
          ), LNK AS (
              SELECT
                     l.PROJECT_ID
                   , r.PART_NO
                   , r.SUPPLIER_ID
                   , r.REV_NO
                   , r.DEV_DEPT_CD
                   , CASE WHEN EXISTS (SELECT 1
                                         FROM PART_STEP s
                                        WHERE s.PART_ID = r.PART_ID
                                          AND s.STEP_CD = 'PPAP'
                                          AND s.STATUS_CD = 'COMPLETED') THEN r.REV_NO END AS OK_REV
                FROM PRJ p
                   , PROJECT_PART l
                   , PART_REV r
               WHERE l.PROJECT_ID = p.PROJECT_ID
                 AND r.PART_ID = l.PART_ID
                 AND l.ACTIVE_YN = 1
                 AND (l.LINK_STATUS IS NULL OR l.LINK_STATUS NOT IN ('DELETE', 'DROP'))
          ), REVS AS (
              SELECT
                     k.PROJECT_ID
                   , k.PART_NO
                   , k.SUPPLIER_ID
                   , k.REV_NO
                   , k.DEV_DEPT_CD
                   , MAX(k.OK_REV) OVER (PARTITION BY k.PROJECT_ID, k.PART_NO, k.SUPPLIER_ID) AS APPROVED_REV
                   , ROW_NUMBER() OVER (PARTITION BY k.PROJECT_ID, k.PART_NO, k.SUPPLIER_ID ORDER BY k.REV_NO DESC) AS RN
                FROM LNK k
          ), JUDGED AS (
              SELECT
                     v.PROJECT_ID
                   , v.PART_NO
                   , v.SUPPLIER_ID
                   , v.DEV_DEPT_CD
                   , v.REV_NO AS LAST_REV
                   , v.APPROVED_REV
                   , CASE
                          WHEN v.APPROVED_REV IS NULL THEN 'UNAPPROVED'
                          WHEN v.REV_NO = v.APPROVED_REV THEN 'APPROVED'
                          ELSE 'CHANGE'
                     END AS JUDGE
                FROM REVS v
               WHERE v.RN = 1
                 AND (:deptIds IS NULL OR ',' || :deptIds || ',' LIKE '%,' || v.DEV_DEPT_CD || ',%')
          ), RISK_LAST AS (
              SELECT
                     r.PART_NO
                   , r.SUPPLIER_ID
                   , s.STEP_ID
                   , s.STATUS_CD
                   , ROW_NUMBER() OVER (PARTITION BY r.PART_NO, r.SUPPLIER_ID ORDER BY r.REV_NO DESC, s.STEP_ID DESC) AS RN
                FROM PART_REV r
                   , PART_STEP s
               WHERE s.PART_ID = r.PART_ID
                 AND s.STEP_CD = 'RISK'
          ), RISK AS (
              SELECT
                     x.PART_NO
                   , x.SUPPLIER_ID
                   , CASE WHEN x.STATUS_CD = 'COMPLETED' THEN COALESCE(g.FINAL_GRADE_CD, g.GRADE_CD) END AS GRADE
                FROM RISK_LAST x
               , RISK_GRADE g
               WHERE x.RN = 1
                 AND x.STEP_ID = g.STEP_ID(+)
          ), DETAIL AS (
              SELECT
                     p.CORP_CD
                   , j.DEV_DEPT_CD
                   , p.PROJECT_ID
                   , p.PROJECT_NAME
                   , p.P2_DAY
                   , p.SOP_DAY
                   , p.P2_IN
                   , p.SOP_IN
                   , j.PART_NO
                   , j.SUPPLIER_ID
                   , j.LAST_REV
                   , j.APPROVED_REV
                   , j.JUDGE
                   , COALESCE(r.GRADE, 'None') AS RISK_GRADE
                FROM JUDGED j
               , PRJ p
               , RISK r
               WHERE 1 = 1
                 AND p.PROJECT_ID = j.PROJECT_ID
                 AND j.PART_NO = r.PART_NO(+)
                 AND j.SUPPLIER_ID = r.SUPPLIER_ID(+)
          )
          SELECT
                 COUNT(*) AS TOTAL_CNT
               , SUM(CASE WHEN d.JUDGE = 'APPROVED' THEN 1 ELSE 0 END) AS APPROVED_CNT
               , SUM(CASE WHEN d.JUDGE = 'CHANGE' THEN 1 ELSE 0 END) AS CHANGE_CNT
               , SUM(CASE WHEN d.JUDGE = 'UNAPPROVED' THEN 1 ELSE 0 END) AS UNAPPROVED_CNT
               , ROUND(100.0 * SUM(CASE WHEN d.JUDGE = 'APPROVED' THEN 1 ELSE 0 END) / NULLIF(COUNT(*), 0), 1) AS APPROVED_PCT
               , CASE WHEN COUNT(*) - SUM(CASE WHEN d.JUDGE IN ('APPROVED', 'CHANGE') THEN 1 ELSE 0 END)
                           = SUM(CASE WHEN d.JUDGE = 'UNAPPROVED' THEN 1 ELSE 0 END) THEN 'Y' ELSE 'N' END AS CHECK_OK
            FROM DETAIL d
           WHERE (COALESCE(:basis, 'ALL') = 'ALL' OR (:basis = 'P2' AND d.P2_IN = 1) OR (:basis = 'SOP' AND d.SOP_IN = 1))""",
          """
          -- [기준]
          -- 1. 대상 프로젝트: 고객 일정(SCHEDULE_TYPE = 'CUSTOMER')의 최신 행(LAST_YN = 1) 중 P2 · SOP 계획 시각(PLAN_TS, UTC 저장)을
          --    사용자 시간대로 바꾼 'YYYY-MM' 이 :fromYm ~ :toYm(비우면 이번 달) 안에 드는 프로젝트. 둘 다 들어도 한 번만.
          -- 2. 대상 부품: PROJECT_PART.ACTIVE_YN = 1(공용품은 Active 링크만), LINK_STATUS 가 DELETE · DROP 인 것만 뺌(NULL 은 넣음).
          --    품번 + 협력사가 한 부품. 리비전이 여럿이어도 1건. 담당 부서는 그 부품 마지막 리비전의 DEV_DEPT_CD.
          -- 3. 판정: 승인 리비전 = 이 프로젝트에 연결된 리비전 중 PPAP 단계가 COMPLETED 인 가장 높은 REV_NO(숫자 비교).
          --    승인 = 마지막 리비전이 승인 리비전 / 설계변경 = 승인 뒤 더 높은 리비전이 들어옴 / 미승인 = 승인 리비전 없음.
          -- 4. 위험 등급: 같은 품번 + 협력사(프로젝트 무관)의 RISK 단계 중 REV_NO 가 가장 높은 1건이 COMPLETED 일 때만
          --    COALESCE(FINAL_GRADE_CD, GRADE_CD). 아니면 'None'.
          -- 5. 도넛 가운데 승인율 = 승인 ÷ Total(토글로 걸러진 전체).
          WITH MS AS (
              SELECT
                     m.PROJECT_ID
                   , m.MILESTONE_CD
                   , TO_CHAR((m.PLAN_TS AT TIME ZONE 'UTC') AT TIME ZONE COALESCE(:tz, 'Asia/Seoul'), 'YYYY-MM-DD') AS PLAN_DAY
                FROM PROJECT_MILESTONE m
               WHERE m.SCHEDULE_TYPE = 'CUSTOMER'
                 AND m.LAST_YN = 1
                 AND m.MILESTONE_CD IN ('P2', 'SOP')
          ), PRJ AS (
              SELECT
                     p.PROJECT_ID
                   , p.PROJECT_NAME
                   , p.CORP_CD
                   , MAX(CASE WHEN s.MILESTONE_CD = 'P2' THEN s.PLAN_DAY END) AS P2_DAY
                   , MAX(CASE WHEN s.MILESTONE_CD = 'SOP' THEN s.PLAN_DAY END) AS SOP_DAY
                   , MAX(CASE WHEN s.MILESTONE_CD = 'P2' AND SUBSTR(s.PLAN_DAY, 1, 7) BETWEEN COALESCE(:fromYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')) AND COALESCE(:toYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')) THEN 1 ELSE 0 END) AS P2_IN
                   , MAX(CASE WHEN s.MILESTONE_CD = 'SOP' AND SUBSTR(s.PLAN_DAY, 1, 7) BETWEEN COALESCE(:fromYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')) AND COALESCE(:toYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')) THEN 1 ELSE 0 END) AS SOP_IN
                FROM PROJECT p
                   , MS s
               WHERE s.PROJECT_ID = p.PROJECT_ID
                 AND (:corpCd IS NULL OR p.CORP_CD = :corpCd)
                 AND (:productLineId IS NULL OR p.PRODUCT_LINE_ID = :productLineId)
               GROUP BY
                     p.PROJECT_ID
                   , p.PROJECT_NAME
                   , p.CORP_CD
              HAVING MAX(CASE WHEN SUBSTR(s.PLAN_DAY, 1, 7) BETWEEN COALESCE(:fromYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')) AND COALESCE(:toYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')) THEN 1 ELSE 0 END) = 1
          ), LNK AS (
              SELECT
                     l.PROJECT_ID
                   , r.PART_NO
                   , r.SUPPLIER_ID
                   , r.REV_NO
                   , r.DEV_DEPT_CD
                   , CASE WHEN EXISTS (SELECT 1
                                         FROM PART_STEP s
                                        WHERE s.PART_ID = r.PART_ID
                                          AND s.STEP_CD = 'PPAP'
                                          AND s.STATUS_CD = 'COMPLETED') THEN r.REV_NO END AS OK_REV
                FROM PRJ p
                   , PROJECT_PART l
                   , PART_REV r
               WHERE l.PROJECT_ID = p.PROJECT_ID
                 AND r.PART_ID = l.PART_ID
                 AND l.ACTIVE_YN = 1
                 AND (l.LINK_STATUS IS NULL OR l.LINK_STATUS NOT IN ('DELETE', 'DROP'))
          ), REVS AS (
              SELECT
                     k.PROJECT_ID
                   , k.PART_NO
                   , k.SUPPLIER_ID
                   , k.REV_NO
                   , k.DEV_DEPT_CD
                   , MAX(k.OK_REV) OVER (PARTITION BY k.PROJECT_ID, k.PART_NO, k.SUPPLIER_ID) AS APPROVED_REV
                   , ROW_NUMBER() OVER (PARTITION BY k.PROJECT_ID, k.PART_NO, k.SUPPLIER_ID ORDER BY k.REV_NO DESC) AS RN
                FROM LNK k
          ), JUDGED AS (
              SELECT
                     v.PROJECT_ID
                   , v.PART_NO
                   , v.SUPPLIER_ID
                   , v.DEV_DEPT_CD
                   , v.REV_NO AS LAST_REV
                   , v.APPROVED_REV
                   , CASE
                          WHEN v.APPROVED_REV IS NULL THEN 'UNAPPROVED'
                          WHEN v.REV_NO = v.APPROVED_REV THEN 'APPROVED'
                          ELSE 'CHANGE'
                     END AS JUDGE
                FROM REVS v
               WHERE v.RN = 1
                 AND (:deptIds IS NULL OR ',' || :deptIds || ',' LIKE '%,' || v.DEV_DEPT_CD || ',%')
          ), RISK_LAST AS (
              SELECT
                     r.PART_NO
                   , r.SUPPLIER_ID
                   , s.STEP_ID
                   , s.STATUS_CD
                   , ROW_NUMBER() OVER (PARTITION BY r.PART_NO, r.SUPPLIER_ID ORDER BY r.REV_NO DESC, s.STEP_ID DESC) AS RN
                FROM PART_REV r
                   , PART_STEP s
               WHERE s.PART_ID = r.PART_ID
                 AND s.STEP_CD = 'RISK'
          ), RISK AS (
              SELECT
                     x.PART_NO
                   , x.SUPPLIER_ID
                   , CASE WHEN x.STATUS_CD = 'COMPLETED' THEN COALESCE(g.FINAL_GRADE_CD, g.GRADE_CD) END AS GRADE
                FROM RISK_LAST x
            LEFT JOIN RISK_GRADE g
              ON x.STEP_ID = g.STEP_ID
               WHERE x.RN = 1
          ), DETAIL AS (
              SELECT
                     p.CORP_CD
                   , j.DEV_DEPT_CD
                   , p.PROJECT_ID
                   , p.PROJECT_NAME
                   , p.P2_DAY
                   , p.SOP_DAY
                   , p.P2_IN
                   , p.SOP_IN
                   , j.PART_NO
                   , j.SUPPLIER_ID
                   , j.LAST_REV
                   , j.APPROVED_REV
                   , j.JUDGE
                   , COALESCE(r.GRADE, 'None') AS RISK_GRADE
                FROM JUDGED j
            JOIN PRJ p
              ON p.PROJECT_ID = j.PROJECT_ID
            LEFT JOIN RISK r
              ON j.PART_NO = r.PART_NO
                   AND j.SUPPLIER_ID = r.SUPPLIER_ID
               WHERE 1 = 1
          )
          SELECT
                 COUNT(*) AS TOTAL_CNT
               , SUM(CASE WHEN d.JUDGE = 'APPROVED' THEN 1 ELSE 0 END) AS APPROVED_CNT
               , SUM(CASE WHEN d.JUDGE = 'CHANGE' THEN 1 ELSE 0 END) AS CHANGE_CNT
               , SUM(CASE WHEN d.JUDGE = 'UNAPPROVED' THEN 1 ELSE 0 END) AS UNAPPROVED_CNT
               , ROUND(100.0 * SUM(CASE WHEN d.JUDGE = 'APPROVED' THEN 1 ELSE 0 END) / NULLIF(COUNT(*), 0), 1) AS APPROVED_PCT
               , CASE WHEN COUNT(*) - SUM(CASE WHEN d.JUDGE IN ('APPROVED', 'CHANGE') THEN 1 ELSE 0 END)
                           = SUM(CASE WHEN d.JUDGE = 'UNAPPROVED' THEN 1 ELSE 0 END) THEN 'Y' ELSE 'N' END AS CHECK_OK
            FROM DETAIL d
           WHERE (COALESCE(:basis, 'ALL') = 'ALL' OR (:basis = 'P2' AND d.P2_IN = 1) OR (:basis = 'SOP' AND d.SOP_IN = 1))"""),
      ex(BIZ_PPAP, "법인별 쌓은 막대 (승인 % 아래 · 설계변경 % 위)", "법인마다 아래 칸 = 승인 ÷ 법인 Total, 위 칸 = 설계변경 ÷ 법인 Total. 막대 위 숫자는 둘을 더한 값으로 막대 높이와 같습니다(Y축 0~100%).",
          """
          -- [기준]
          -- 1. 대상 프로젝트: 고객 일정(SCHEDULE_TYPE = 'CUSTOMER')의 최신 행(LAST_YN = 1) 중 P2 · SOP 계획 시각(PLAN_TS, UTC 저장)을
          --    사용자 시간대로 바꾼 'YYYY-MM' 이 :fromYm ~ :toYm(비우면 이번 달) 안에 드는 프로젝트. 둘 다 들어도 한 번만.
          -- 2. 대상 부품: PROJECT_PART.ACTIVE_YN = 1(공용품은 Active 링크만), LINK_STATUS 가 DELETE · DROP 인 것만 뺌(NULL 은 넣음).
          --    품번 + 협력사가 한 부품. 리비전이 여럿이어도 1건. 담당 부서는 그 부품 마지막 리비전의 DEV_DEPT_CD.
          -- 3. 판정: 승인 리비전 = 이 프로젝트에 연결된 리비전 중 PPAP 단계가 COMPLETED 인 가장 높은 REV_NO(숫자 비교).
          --    승인 = 마지막 리비전이 승인 리비전 / 설계변경 = 승인 뒤 더 높은 리비전이 들어옴 / 미승인 = 승인 리비전 없음.
          -- 4. 위험 등급: 같은 품번 + 협력사(프로젝트 무관)의 RISK 단계 중 REV_NO 가 가장 높은 1건이 COMPLETED 일 때만
          --    COALESCE(FINAL_GRADE_CD, GRADE_CD). 아니면 'None'.
          -- 5. 막대: 아래 = 승인 ÷ 법인 Total, 위 = 설계변경(미승인) ÷ 법인 Total, 막대 위 숫자 = (승인 + 설계변경) ÷ 법인 Total.
          WITH MS AS (
              SELECT
                     m.PROJECT_ID
                   , m.MILESTONE_CD
                   , TO_CHAR(FROM_TZ(CAST(m.PLAN_TS AS TIMESTAMP), 'UTC') AT TIME ZONE COALESCE(:tz, 'Asia/Seoul'), 'YYYY-MM-DD') AS PLAN_DAY
                FROM PROJECT_MILESTONE m
               WHERE m.SCHEDULE_TYPE = 'CUSTOMER'
                 AND m.LAST_YN = 1
                 AND m.MILESTONE_CD IN ('P2', 'SOP')
          ), PRJ AS (
              SELECT
                     p.PROJECT_ID
                   , p.PROJECT_NAME
                   , p.CORP_CD
                   , MAX(CASE WHEN s.MILESTONE_CD = 'P2' THEN s.PLAN_DAY END) AS P2_DAY
                   , MAX(CASE WHEN s.MILESTONE_CD = 'SOP' THEN s.PLAN_DAY END) AS SOP_DAY
                   , MAX(CASE WHEN s.MILESTONE_CD = 'P2' AND SUBSTR(s.PLAN_DAY, 1, 7) BETWEEN COALESCE(:fromYm, TO_CHAR(SYSDATE, 'YYYY-MM')) AND COALESCE(:toYm, TO_CHAR(SYSDATE, 'YYYY-MM')) THEN 1 ELSE 0 END) AS P2_IN
                   , MAX(CASE WHEN s.MILESTONE_CD = 'SOP' AND SUBSTR(s.PLAN_DAY, 1, 7) BETWEEN COALESCE(:fromYm, TO_CHAR(SYSDATE, 'YYYY-MM')) AND COALESCE(:toYm, TO_CHAR(SYSDATE, 'YYYY-MM')) THEN 1 ELSE 0 END) AS SOP_IN
                FROM PROJECT p
                   , MS s
               WHERE s.PROJECT_ID = p.PROJECT_ID
                 AND (:corpCd IS NULL OR p.CORP_CD = :corpCd)
                 AND (:productLineId IS NULL OR p.PRODUCT_LINE_ID = :productLineId)
               GROUP BY
                     p.PROJECT_ID
                   , p.PROJECT_NAME
                   , p.CORP_CD
              HAVING MAX(CASE WHEN SUBSTR(s.PLAN_DAY, 1, 7) BETWEEN COALESCE(:fromYm, TO_CHAR(SYSDATE, 'YYYY-MM')) AND COALESCE(:toYm, TO_CHAR(SYSDATE, 'YYYY-MM')) THEN 1 ELSE 0 END) = 1
          ), LNK AS (
              SELECT
                     l.PROJECT_ID
                   , r.PART_NO
                   , r.SUPPLIER_ID
                   , r.REV_NO
                   , r.DEV_DEPT_CD
                   , CASE WHEN EXISTS (SELECT 1
                                         FROM PART_STEP s
                                        WHERE s.PART_ID = r.PART_ID
                                          AND s.STEP_CD = 'PPAP'
                                          AND s.STATUS_CD = 'COMPLETED') THEN r.REV_NO END AS OK_REV
                FROM PRJ p
                   , PROJECT_PART l
                   , PART_REV r
               WHERE l.PROJECT_ID = p.PROJECT_ID
                 AND r.PART_ID = l.PART_ID
                 AND l.ACTIVE_YN = 1
                 AND (l.LINK_STATUS IS NULL OR l.LINK_STATUS NOT IN ('DELETE', 'DROP'))
          ), REVS AS (
              SELECT
                     k.PROJECT_ID
                   , k.PART_NO
                   , k.SUPPLIER_ID
                   , k.REV_NO
                   , k.DEV_DEPT_CD
                   , MAX(k.OK_REV) OVER (PARTITION BY k.PROJECT_ID, k.PART_NO, k.SUPPLIER_ID) AS APPROVED_REV
                   , ROW_NUMBER() OVER (PARTITION BY k.PROJECT_ID, k.PART_NO, k.SUPPLIER_ID ORDER BY k.REV_NO DESC) AS RN
                FROM LNK k
          ), JUDGED AS (
              SELECT
                     v.PROJECT_ID
                   , v.PART_NO
                   , v.SUPPLIER_ID
                   , v.DEV_DEPT_CD
                   , v.REV_NO AS LAST_REV
                   , v.APPROVED_REV
                   , CASE
                          WHEN v.APPROVED_REV IS NULL THEN 'UNAPPROVED'
                          WHEN v.REV_NO = v.APPROVED_REV THEN 'APPROVED'
                          ELSE 'CHANGE'
                     END AS JUDGE
                FROM REVS v
               WHERE v.RN = 1
                 AND (:deptIds IS NULL OR ',' || :deptIds || ',' LIKE '%,' || v.DEV_DEPT_CD || ',%')
          ), RISK_LAST AS (
              SELECT
                     r.PART_NO
                   , r.SUPPLIER_ID
                   , s.STEP_ID
                   , s.STATUS_CD
                   , ROW_NUMBER() OVER (PARTITION BY r.PART_NO, r.SUPPLIER_ID ORDER BY r.REV_NO DESC, s.STEP_ID DESC) AS RN
                FROM PART_REV r
                   , PART_STEP s
               WHERE s.PART_ID = r.PART_ID
                 AND s.STEP_CD = 'RISK'
          ), RISK AS (
              SELECT
                     x.PART_NO
                   , x.SUPPLIER_ID
                   , CASE WHEN x.STATUS_CD = 'COMPLETED' THEN COALESCE(g.FINAL_GRADE_CD, g.GRADE_CD) END AS GRADE
                FROM RISK_LAST x
               , RISK_GRADE g
               WHERE x.RN = 1
                 AND x.STEP_ID = g.STEP_ID(+)
          ), DETAIL AS (
              SELECT
                     p.CORP_CD
                   , j.DEV_DEPT_CD
                   , p.PROJECT_ID
                   , p.PROJECT_NAME
                   , p.P2_DAY
                   , p.SOP_DAY
                   , p.P2_IN
                   , p.SOP_IN
                   , j.PART_NO
                   , j.SUPPLIER_ID
                   , j.LAST_REV
                   , j.APPROVED_REV
                   , j.JUDGE
                   , COALESCE(r.GRADE, 'None') AS RISK_GRADE
                FROM JUDGED j
               , PRJ p
               , RISK r
               WHERE 1 = 1
                 AND p.PROJECT_ID = j.PROJECT_ID
                 AND j.PART_NO = r.PART_NO(+)
                 AND j.SUPPLIER_ID = r.SUPPLIER_ID(+)
          )
          SELECT
                 d.CORP_CD
               , COUNT(*) AS TOTAL_CNT
               , SUM(CASE WHEN d.JUDGE = 'APPROVED' THEN 1 ELSE 0 END) AS APPROVED_CNT
               , SUM(CASE WHEN d.JUDGE = 'CHANGE' THEN 1 ELSE 0 END) AS CHANGE_CNT
               , ROUND(100.0 * SUM(CASE WHEN d.JUDGE = 'APPROVED' THEN 1 ELSE 0 END) / COUNT(*), 1) AS BAR_LOW_PCT
               , ROUND(100.0 * SUM(CASE WHEN d.JUDGE = 'CHANGE' THEN 1 ELSE 0 END) / COUNT(*), 1) AS BAR_HIGH_PCT
               , ROUND(100.0 * SUM(CASE WHEN d.JUDGE IN ('APPROVED', 'CHANGE') THEN 1 ELSE 0 END) / COUNT(*), 1) AS BAR_TOP_LABEL_PCT
            FROM DETAIL d
           WHERE (COALESCE(:basis, 'ALL') = 'ALL' OR (:basis = 'P2' AND d.P2_IN = 1) OR (:basis = 'SOP' AND d.SOP_IN = 1))
           GROUP BY
                 d.CORP_CD
           ORDER BY
                 d.CORP_CD""",
          """
          -- [기준]
          -- 1. 대상 프로젝트: 고객 일정(SCHEDULE_TYPE = 'CUSTOMER')의 최신 행(LAST_YN = 1) 중 P2 · SOP 계획 시각(PLAN_TS, UTC 저장)을
          --    사용자 시간대로 바꾼 'YYYY-MM' 이 :fromYm ~ :toYm(비우면 이번 달) 안에 드는 프로젝트. 둘 다 들어도 한 번만.
          -- 2. 대상 부품: PROJECT_PART.ACTIVE_YN = 1(공용품은 Active 링크만), LINK_STATUS 가 DELETE · DROP 인 것만 뺌(NULL 은 넣음).
          --    품번 + 협력사가 한 부품. 리비전이 여럿이어도 1건. 담당 부서는 그 부품 마지막 리비전의 DEV_DEPT_CD.
          -- 3. 판정: 승인 리비전 = 이 프로젝트에 연결된 리비전 중 PPAP 단계가 COMPLETED 인 가장 높은 REV_NO(숫자 비교).
          --    승인 = 마지막 리비전이 승인 리비전 / 설계변경 = 승인 뒤 더 높은 리비전이 들어옴 / 미승인 = 승인 리비전 없음.
          -- 4. 위험 등급: 같은 품번 + 협력사(프로젝트 무관)의 RISK 단계 중 REV_NO 가 가장 높은 1건이 COMPLETED 일 때만
          --    COALESCE(FINAL_GRADE_CD, GRADE_CD). 아니면 'None'.
          -- 5. 막대: 아래 = 승인 ÷ 법인 Total, 위 = 설계변경(미승인) ÷ 법인 Total, 막대 위 숫자 = (승인 + 설계변경) ÷ 법인 Total.
          WITH MS AS (
              SELECT
                     m.PROJECT_ID
                   , m.MILESTONE_CD
                   , TO_CHAR((m.PLAN_TS AT TIME ZONE 'UTC') AT TIME ZONE COALESCE(:tz, 'Asia/Seoul'), 'YYYY-MM-DD') AS PLAN_DAY
                FROM PROJECT_MILESTONE m
               WHERE m.SCHEDULE_TYPE = 'CUSTOMER'
                 AND m.LAST_YN = 1
                 AND m.MILESTONE_CD IN ('P2', 'SOP')
          ), PRJ AS (
              SELECT
                     p.PROJECT_ID
                   , p.PROJECT_NAME
                   , p.CORP_CD
                   , MAX(CASE WHEN s.MILESTONE_CD = 'P2' THEN s.PLAN_DAY END) AS P2_DAY
                   , MAX(CASE WHEN s.MILESTONE_CD = 'SOP' THEN s.PLAN_DAY END) AS SOP_DAY
                   , MAX(CASE WHEN s.MILESTONE_CD = 'P2' AND SUBSTR(s.PLAN_DAY, 1, 7) BETWEEN COALESCE(:fromYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')) AND COALESCE(:toYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')) THEN 1 ELSE 0 END) AS P2_IN
                   , MAX(CASE WHEN s.MILESTONE_CD = 'SOP' AND SUBSTR(s.PLAN_DAY, 1, 7) BETWEEN COALESCE(:fromYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')) AND COALESCE(:toYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')) THEN 1 ELSE 0 END) AS SOP_IN
                FROM PROJECT p
                   , MS s
               WHERE s.PROJECT_ID = p.PROJECT_ID
                 AND (:corpCd IS NULL OR p.CORP_CD = :corpCd)
                 AND (:productLineId IS NULL OR p.PRODUCT_LINE_ID = :productLineId)
               GROUP BY
                     p.PROJECT_ID
                   , p.PROJECT_NAME
                   , p.CORP_CD
              HAVING MAX(CASE WHEN SUBSTR(s.PLAN_DAY, 1, 7) BETWEEN COALESCE(:fromYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')) AND COALESCE(:toYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')) THEN 1 ELSE 0 END) = 1
          ), LNK AS (
              SELECT
                     l.PROJECT_ID
                   , r.PART_NO
                   , r.SUPPLIER_ID
                   , r.REV_NO
                   , r.DEV_DEPT_CD
                   , CASE WHEN EXISTS (SELECT 1
                                         FROM PART_STEP s
                                        WHERE s.PART_ID = r.PART_ID
                                          AND s.STEP_CD = 'PPAP'
                                          AND s.STATUS_CD = 'COMPLETED') THEN r.REV_NO END AS OK_REV
                FROM PRJ p
                   , PROJECT_PART l
                   , PART_REV r
               WHERE l.PROJECT_ID = p.PROJECT_ID
                 AND r.PART_ID = l.PART_ID
                 AND l.ACTIVE_YN = 1
                 AND (l.LINK_STATUS IS NULL OR l.LINK_STATUS NOT IN ('DELETE', 'DROP'))
          ), REVS AS (
              SELECT
                     k.PROJECT_ID
                   , k.PART_NO
                   , k.SUPPLIER_ID
                   , k.REV_NO
                   , k.DEV_DEPT_CD
                   , MAX(k.OK_REV) OVER (PARTITION BY k.PROJECT_ID, k.PART_NO, k.SUPPLIER_ID) AS APPROVED_REV
                   , ROW_NUMBER() OVER (PARTITION BY k.PROJECT_ID, k.PART_NO, k.SUPPLIER_ID ORDER BY k.REV_NO DESC) AS RN
                FROM LNK k
          ), JUDGED AS (
              SELECT
                     v.PROJECT_ID
                   , v.PART_NO
                   , v.SUPPLIER_ID
                   , v.DEV_DEPT_CD
                   , v.REV_NO AS LAST_REV
                   , v.APPROVED_REV
                   , CASE
                          WHEN v.APPROVED_REV IS NULL THEN 'UNAPPROVED'
                          WHEN v.REV_NO = v.APPROVED_REV THEN 'APPROVED'
                          ELSE 'CHANGE'
                     END AS JUDGE
                FROM REVS v
               WHERE v.RN = 1
                 AND (:deptIds IS NULL OR ',' || :deptIds || ',' LIKE '%,' || v.DEV_DEPT_CD || ',%')
          ), RISK_LAST AS (
              SELECT
                     r.PART_NO
                   , r.SUPPLIER_ID
                   , s.STEP_ID
                   , s.STATUS_CD
                   , ROW_NUMBER() OVER (PARTITION BY r.PART_NO, r.SUPPLIER_ID ORDER BY r.REV_NO DESC, s.STEP_ID DESC) AS RN
                FROM PART_REV r
                   , PART_STEP s
               WHERE s.PART_ID = r.PART_ID
                 AND s.STEP_CD = 'RISK'
          ), RISK AS (
              SELECT
                     x.PART_NO
                   , x.SUPPLIER_ID
                   , CASE WHEN x.STATUS_CD = 'COMPLETED' THEN COALESCE(g.FINAL_GRADE_CD, g.GRADE_CD) END AS GRADE
                FROM RISK_LAST x
            LEFT JOIN RISK_GRADE g
              ON x.STEP_ID = g.STEP_ID
               WHERE x.RN = 1
          ), DETAIL AS (
              SELECT
                     p.CORP_CD
                   , j.DEV_DEPT_CD
                   , p.PROJECT_ID
                   , p.PROJECT_NAME
                   , p.P2_DAY
                   , p.SOP_DAY
                   , p.P2_IN
                   , p.SOP_IN
                   , j.PART_NO
                   , j.SUPPLIER_ID
                   , j.LAST_REV
                   , j.APPROVED_REV
                   , j.JUDGE
                   , COALESCE(r.GRADE, 'None') AS RISK_GRADE
                FROM JUDGED j
            JOIN PRJ p
              ON p.PROJECT_ID = j.PROJECT_ID
            LEFT JOIN RISK r
              ON j.PART_NO = r.PART_NO
                   AND j.SUPPLIER_ID = r.SUPPLIER_ID
               WHERE 1 = 1
          )
          SELECT
                 d.CORP_CD
               , COUNT(*) AS TOTAL_CNT
               , SUM(CASE WHEN d.JUDGE = 'APPROVED' THEN 1 ELSE 0 END) AS APPROVED_CNT
               , SUM(CASE WHEN d.JUDGE = 'CHANGE' THEN 1 ELSE 0 END) AS CHANGE_CNT
               , ROUND(100.0 * SUM(CASE WHEN d.JUDGE = 'APPROVED' THEN 1 ELSE 0 END) / COUNT(*), 1) AS BAR_LOW_PCT
               , ROUND(100.0 * SUM(CASE WHEN d.JUDGE = 'CHANGE' THEN 1 ELSE 0 END) / COUNT(*), 1) AS BAR_HIGH_PCT
               , ROUND(100.0 * SUM(CASE WHEN d.JUDGE IN ('APPROVED', 'CHANGE') THEN 1 ELSE 0 END) / COUNT(*), 1) AS BAR_TOP_LABEL_PCT
            FROM DETAIL d
           WHERE (COALESCE(:basis, 'ALL') = 'ALL' OR (:basis = 'P2' AND d.P2_IN = 1) OR (:basis = 'SOP' AND d.SOP_IN = 1))
           GROUP BY
                 d.CORP_CD
           ORDER BY
                 d.CORP_CD"""),
      ex(BIZ_PPAP, "점검: 리비전마다 담당 부서가 다른 부품", "부서는 마지막 리비전으로 잡으므로, 리비전마다 부서가 다르면 요약 줄이 예상과 다른 부서로 갑니다. 그런 부품과 리비전별 부서를 봅니다.",
          """
          -- [기준]
          -- 1. 대상 프로젝트: 고객 일정(SCHEDULE_TYPE = 'CUSTOMER')의 최신 행(LAST_YN = 1) 중 P2 · SOP 계획 시각(PLAN_TS, UTC 저장)을
          --    사용자 시간대로 바꾼 'YYYY-MM' 이 :fromYm ~ :toYm(비우면 이번 달) 안에 드는 프로젝트. 둘 다 들어도 한 번만.
          -- 2. 대상 부품: PROJECT_PART.ACTIVE_YN = 1(공용품은 Active 링크만), LINK_STATUS 가 DELETE · DROP 인 것만 뺌(NULL 은 넣음).
          --    품번 + 협력사가 한 부품. 리비전이 여럿이어도 1건. 담당 부서는 그 부품 마지막 리비전의 DEV_DEPT_CD.
          SELECT
                 r.PART_NO
               , r.SUPPLIER_ID
               , r.REV_NO
               , r.DEV_DEPT_CD
               , CASE WHEN r.REV_NO = MAX(r.REV_NO) OVER (PARTITION BY r.PART_NO, r.SUPPLIER_ID) THEN 'Y' ELSE 'N' END AS USED_FOR_SUMMARY
            FROM PART_REV r
           WHERE (r.PART_NO, r.SUPPLIER_ID) IN (SELECT
                                                       x.PART_NO
                                                     , x.SUPPLIER_ID
                                                  FROM PART_REV x
                                                 GROUP BY
                                                       x.PART_NO
                                                     , x.SUPPLIER_ID
                                                HAVING COUNT(DISTINCT x.DEV_DEPT_CD) > 1)
           ORDER BY
                 r.PART_NO
               , r.SUPPLIER_ID
               , r.REV_NO""",
          """
          -- [기준]
          -- 1. 대상 프로젝트: 고객 일정(SCHEDULE_TYPE = 'CUSTOMER')의 최신 행(LAST_YN = 1) 중 P2 · SOP 계획 시각(PLAN_TS, UTC 저장)을
          --    사용자 시간대로 바꾼 'YYYY-MM' 이 :fromYm ~ :toYm(비우면 이번 달) 안에 드는 프로젝트. 둘 다 들어도 한 번만.
          -- 2. 대상 부품: PROJECT_PART.ACTIVE_YN = 1(공용품은 Active 링크만), LINK_STATUS 가 DELETE · DROP 인 것만 뺌(NULL 은 넣음).
          --    품번 + 협력사가 한 부품. 리비전이 여럿이어도 1건. 담당 부서는 그 부품 마지막 리비전의 DEV_DEPT_CD.
          SELECT
                 r.PART_NO
               , r.SUPPLIER_ID
               , r.REV_NO
               , r.DEV_DEPT_CD
               , CASE WHEN r.REV_NO = MAX(r.REV_NO) OVER (PARTITION BY r.PART_NO, r.SUPPLIER_ID) THEN 'Y' ELSE 'N' END AS USED_FOR_SUMMARY
            FROM PART_REV r
           WHERE (r.PART_NO, r.SUPPLIER_ID) IN (SELECT
                                                       x.PART_NO
                                                     , x.SUPPLIER_ID
                                                  FROM PART_REV x
                                                 GROUP BY
                                                       x.PART_NO
                                                     , x.SUPPLIER_ID
                                                HAVING COUNT(DISTINCT x.DEV_DEPT_CD) > 1)
           ORDER BY
                 r.PART_NO
               , r.SUPPLIER_ID
               , r.REV_NO"""),
      ex(BIZ_OTD, "수주 줄 판정 상세 (팝업)", "줄마다 마지막 납기 · 완납일 · 판정 · 지연 일수. 요약 숫자를 누르면 :judge(ON_TIME · LATE · OVERDUE · OPEN) · :plantCd · :custId 를 더해 엽니다.",
          """
          -- [기준]
          -- 1. 대상: 취소(LINE_STATUS = 'CANCEL') 아닌 수주 줄 중 마지막 납기(SO_PROMISE 의 CHG_SEQ 가 가장 큰 PROMISE_DT)가
          --    :fromDt ~ :toDt 안인 것. 한 줄 = 수주번호 + 줄번호.
          -- 2. 완납일: 출하를 날짜순으로 쌓아 주문 수량에 처음 닿은 날(분할 출하 · 초과 출하 모두 인정). 못 닿으면 미완납.
          -- 3. 판정(기준일 :baseDt): 정시 = 완납일 <= 마지막 납기 / 지연 = 완납일 > 마지막 납기 /
          --    미납 지연 = 미완납이고 납기 < 기준일 / 진행 = 미완납이고 납기 >= 기준일(준수율 분모에서 뺌).
          -- 4. 준수율 = 정시 ÷ (정시 + 지연 + 미납 지연). 첫 납기 준수율은 같은 식을 첫 납기(CHG_SEQ 가장 작은 것)로 계산.
          -- 5. 지연 일수 = 완납일(미완납은 기준일) − 마지막 납기.
          WITH PROM AS (
              SELECT
                     p.SO_NO
                   , p.LINE_NO
                   , p.PROMISE_DT
                   , ROW_NUMBER() OVER (PARTITION BY p.SO_NO, p.LINE_NO ORDER BY p.CHG_SEQ DESC) AS RN_LAST
                   , ROW_NUMBER() OVER (PARTITION BY p.SO_NO, p.LINE_NO ORDER BY p.CHG_SEQ) AS RN_FIRST
                   , COUNT(*) OVER (PARTITION BY p.SO_NO, p.LINE_NO) AS CHG_CNT
                FROM SO_PROMISE p
          ), SOL AS (
              SELECT
                     l.SO_NO
                   , l.LINE_NO
                   , l.PLANT_CD
                   , l.CUST_ID
                   , l.ITEM_NO
                   , l.ORDER_QTY
                   , MAX(CASE WHEN p.RN_LAST = 1 THEN p.PROMISE_DT END) AS LAST_PROMISE_DT
                   , MAX(CASE WHEN p.RN_FIRST = 1 THEN p.PROMISE_DT END) AS FIRST_PROMISE_DT
                   , MAX(p.CHG_CNT) AS CHG_CNT
                FROM SO_LINE l
                   , PROM p
               WHERE p.SO_NO = l.SO_NO
                 AND p.LINE_NO = l.LINE_NO
                 AND l.LINE_STATUS <> 'CANCEL'
               GROUP BY
                     l.SO_NO
                   , l.LINE_NO
                   , l.PLANT_CD
                   , l.CUST_ID
                   , l.ITEM_NO
                   , l.ORDER_QTY
          ), CUM AS (
              SELECT
                     s.SO_NO
                   , s.LINE_NO
                   , s.SHIP_DT
                   , SUM(s.SHIP_QTY) OVER (PARTITION BY s.SO_NO, s.LINE_NO ORDER BY s.SHIP_DT, s.SHIP_QTY ROWS UNBOUNDED PRECEDING) AS CUM_QTY
                FROM SO_SHIP s
          ), SHIPPED AS (
              SELECT
                     c.SO_NO
                   , c.LINE_NO
                   , MAX(c.CUM_QTY) AS SHIP_QTY
                   , MIN(CASE WHEN c.CUM_QTY >= l.ORDER_QTY THEN c.SHIP_DT END) AS FULL_DT
                FROM CUM c
                   , SO_LINE l
               WHERE l.SO_NO = c.SO_NO
                 AND l.LINE_NO = c.LINE_NO
               GROUP BY
                     c.SO_NO
                   , c.LINE_NO
          ), DETAIL AS (
              SELECT
                     l.PLANT_CD
                   , l.CUST_ID
                   , l.SO_NO
                   , l.LINE_NO
                   , l.ITEM_NO
                   , l.ORDER_QTY
                   , COALESCE(s.SHIP_QTY, 0) AS SHIP_QTY
                   , l.FIRST_PROMISE_DT
                   , l.LAST_PROMISE_DT
                   , l.CHG_CNT
                   , s.FULL_DT
                   , CASE
                          WHEN s.FULL_DT IS NOT NULL AND s.FULL_DT <= l.LAST_PROMISE_DT THEN 'ON_TIME'
                          WHEN s.FULL_DT IS NOT NULL THEN 'LATE'
                          WHEN l.LAST_PROMISE_DT < TO_DATE(:baseDt, 'YYYY-MM-DD') THEN 'OVERDUE'
                          ELSE 'OPEN'
                     END AS JUDGE
                   , CASE
                          WHEN s.FULL_DT IS NOT NULL AND s.FULL_DT <= l.FIRST_PROMISE_DT THEN 'ON_TIME'
                          WHEN s.FULL_DT IS NOT NULL OR l.FIRST_PROMISE_DT < TO_DATE(:baseDt, 'YYYY-MM-DD') THEN 'MISS'
                          ELSE 'OPEN'
                     END AS FIRST_JUDGE
                   , TRUNC(COALESCE(s.FULL_DT, TO_DATE(:baseDt, 'YYYY-MM-DD')) - l.LAST_PROMISE_DT) AS LATE_DAYS
                FROM SOL l
               , SHIPPED s
               WHERE l.LAST_PROMISE_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')
                 AND l.SO_NO = s.SO_NO(+)
                 AND l.LINE_NO = s.LINE_NO(+)
                 AND (:plantCd IS NULL OR l.PLANT_CD = :plantCd)
          )
          SELECT
                 d.PLANT_CD
               , d.CUST_ID
               , d.SO_NO
               , d.LINE_NO
               , d.ITEM_NO
               , d.ORDER_QTY
               , d.SHIP_QTY
               , d.FIRST_PROMISE_DT
               , d.LAST_PROMISE_DT
               , d.CHG_CNT
               , d.FULL_DT
               , d.JUDGE
               , d.LATE_DAYS
            FROM DETAIL d
           WHERE (:judge IS NULL OR d.JUDGE = :judge)
             AND (:custId IS NULL OR d.CUST_ID = :custId)
           ORDER BY
                 d.PLANT_CD
               , d.CUST_ID
               , d.SO_NO
               , d.LINE_NO""",
          """
          -- [기준]
          -- 1. 대상: 취소(LINE_STATUS = 'CANCEL') 아닌 수주 줄 중 마지막 납기(SO_PROMISE 의 CHG_SEQ 가 가장 큰 PROMISE_DT)가
          --    :fromDt ~ :toDt 안인 것. 한 줄 = 수주번호 + 줄번호.
          -- 2. 완납일: 출하를 날짜순으로 쌓아 주문 수량에 처음 닿은 날(분할 출하 · 초과 출하 모두 인정). 못 닿으면 미완납.
          -- 3. 판정(기준일 :baseDt): 정시 = 완납일 <= 마지막 납기 / 지연 = 완납일 > 마지막 납기 /
          --    미납 지연 = 미완납이고 납기 < 기준일 / 진행 = 미완납이고 납기 >= 기준일(준수율 분모에서 뺌).
          -- 4. 준수율 = 정시 ÷ (정시 + 지연 + 미납 지연). 첫 납기 준수율은 같은 식을 첫 납기(CHG_SEQ 가장 작은 것)로 계산.
          -- 5. 지연 일수 = 완납일(미완납은 기준일) − 마지막 납기.
          WITH PROM AS (
              SELECT
                     p.SO_NO
                   , p.LINE_NO
                   , p.PROMISE_DT
                   , ROW_NUMBER() OVER (PARTITION BY p.SO_NO, p.LINE_NO ORDER BY p.CHG_SEQ DESC) AS RN_LAST
                   , ROW_NUMBER() OVER (PARTITION BY p.SO_NO, p.LINE_NO ORDER BY p.CHG_SEQ) AS RN_FIRST
                   , COUNT(*) OVER (PARTITION BY p.SO_NO, p.LINE_NO) AS CHG_CNT
                FROM SO_PROMISE p
          ), SOL AS (
              SELECT
                     l.SO_NO
                   , l.LINE_NO
                   , l.PLANT_CD
                   , l.CUST_ID
                   , l.ITEM_NO
                   , l.ORDER_QTY
                   , MAX(CASE WHEN p.RN_LAST = 1 THEN p.PROMISE_DT END) AS LAST_PROMISE_DT
                   , MAX(CASE WHEN p.RN_FIRST = 1 THEN p.PROMISE_DT END) AS FIRST_PROMISE_DT
                   , MAX(p.CHG_CNT) AS CHG_CNT
                FROM SO_LINE l
                   , PROM p
               WHERE p.SO_NO = l.SO_NO
                 AND p.LINE_NO = l.LINE_NO
                 AND l.LINE_STATUS <> 'CANCEL'
               GROUP BY
                     l.SO_NO
                   , l.LINE_NO
                   , l.PLANT_CD
                   , l.CUST_ID
                   , l.ITEM_NO
                   , l.ORDER_QTY
          ), CUM AS (
              SELECT
                     s.SO_NO
                   , s.LINE_NO
                   , s.SHIP_DT
                   , SUM(s.SHIP_QTY) OVER (PARTITION BY s.SO_NO, s.LINE_NO ORDER BY s.SHIP_DT, s.SHIP_QTY ROWS UNBOUNDED PRECEDING) AS CUM_QTY
                FROM SO_SHIP s
          ), SHIPPED AS (
              SELECT
                     c.SO_NO
                   , c.LINE_NO
                   , MAX(c.CUM_QTY) AS SHIP_QTY
                   , MIN(CASE WHEN c.CUM_QTY >= l.ORDER_QTY THEN c.SHIP_DT END) AS FULL_DT
                FROM CUM c
                   , SO_LINE l
               WHERE l.SO_NO = c.SO_NO
                 AND l.LINE_NO = c.LINE_NO
               GROUP BY
                     c.SO_NO
                   , c.LINE_NO
          ), DETAIL AS (
              SELECT
                     l.PLANT_CD
                   , l.CUST_ID
                   , l.SO_NO
                   , l.LINE_NO
                   , l.ITEM_NO
                   , l.ORDER_QTY
                   , COALESCE(s.SHIP_QTY, 0) AS SHIP_QTY
                   , l.FIRST_PROMISE_DT
                   , l.LAST_PROMISE_DT
                   , l.CHG_CNT
                   , s.FULL_DT
                   , CASE
                          WHEN s.FULL_DT IS NOT NULL AND s.FULL_DT <= l.LAST_PROMISE_DT THEN 'ON_TIME'
                          WHEN s.FULL_DT IS NOT NULL THEN 'LATE'
                          WHEN l.LAST_PROMISE_DT < TO_DATE(:baseDt, 'YYYY-MM-DD') THEN 'OVERDUE'
                          ELSE 'OPEN'
                     END AS JUDGE
                   , CASE
                          WHEN s.FULL_DT IS NOT NULL AND s.FULL_DT <= l.FIRST_PROMISE_DT THEN 'ON_TIME'
                          WHEN s.FULL_DT IS NOT NULL OR l.FIRST_PROMISE_DT < TO_DATE(:baseDt, 'YYYY-MM-DD') THEN 'MISS'
                          ELSE 'OPEN'
                     END AS FIRST_JUDGE
                   , (COALESCE(s.FULL_DT, TO_DATE(:baseDt, 'YYYY-MM-DD')) - l.LAST_PROMISE_DT) AS LATE_DAYS
                FROM SOL l
            LEFT JOIN SHIPPED s
              ON l.SO_NO = s.SO_NO
                   AND l.LINE_NO = s.LINE_NO
               WHERE l.LAST_PROMISE_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')
                 AND (:plantCd IS NULL OR l.PLANT_CD = :plantCd)
          )
          SELECT
                 d.PLANT_CD
               , d.CUST_ID
               , d.SO_NO
               , d.LINE_NO
               , d.ITEM_NO
               , d.ORDER_QTY
               , d.SHIP_QTY
               , d.FIRST_PROMISE_DT
               , d.LAST_PROMISE_DT
               , d.CHG_CNT
               , d.FULL_DT
               , d.JUDGE
               , d.LATE_DAYS
            FROM DETAIL d
           WHERE (:judge IS NULL OR d.JUDGE = :judge)
             AND (:custId IS NULL OR d.CUST_ID = :custId)
           ORDER BY
                 d.PLANT_CD
               , d.CUST_ID
               , d.SO_NO
               , d.LINE_NO"""),
      ex(BIZ_OTD, "공장 · 고객별 요약 (+ 합계 줄)", "한 줄 = 공장 + 고객. 진행 중인 줄은 건수만 보이고 준수율 분모에서 뺍니다. 첫 납기 준수율과 나란히 놓으면 납기를 미뤄 맞춘 정도가 보입니다.",
          """
          -- [기준]
          -- 1. 대상: 취소(LINE_STATUS = 'CANCEL') 아닌 수주 줄 중 마지막 납기(SO_PROMISE 의 CHG_SEQ 가 가장 큰 PROMISE_DT)가
          --    :fromDt ~ :toDt 안인 것. 한 줄 = 수주번호 + 줄번호.
          -- 2. 완납일: 출하를 날짜순으로 쌓아 주문 수량에 처음 닿은 날(분할 출하 · 초과 출하 모두 인정). 못 닿으면 미완납.
          -- 3. 판정(기준일 :baseDt): 정시 = 완납일 <= 마지막 납기 / 지연 = 완납일 > 마지막 납기 /
          --    미납 지연 = 미완납이고 납기 < 기준일 / 진행 = 미완납이고 납기 >= 기준일(준수율 분모에서 뺌).
          -- 4. 준수율 = 정시 ÷ (정시 + 지연 + 미납 지연). 첫 납기 준수율은 같은 식을 첫 납기(CHG_SEQ 가장 작은 것)로 계산.
          -- 5. 지연 일수 = 완납일(미완납은 기준일) − 마지막 납기.
          WITH PROM AS (
              SELECT
                     p.SO_NO
                   , p.LINE_NO
                   , p.PROMISE_DT
                   , ROW_NUMBER() OVER (PARTITION BY p.SO_NO, p.LINE_NO ORDER BY p.CHG_SEQ DESC) AS RN_LAST
                   , ROW_NUMBER() OVER (PARTITION BY p.SO_NO, p.LINE_NO ORDER BY p.CHG_SEQ) AS RN_FIRST
                   , COUNT(*) OVER (PARTITION BY p.SO_NO, p.LINE_NO) AS CHG_CNT
                FROM SO_PROMISE p
          ), SOL AS (
              SELECT
                     l.SO_NO
                   , l.LINE_NO
                   , l.PLANT_CD
                   , l.CUST_ID
                   , l.ITEM_NO
                   , l.ORDER_QTY
                   , MAX(CASE WHEN p.RN_LAST = 1 THEN p.PROMISE_DT END) AS LAST_PROMISE_DT
                   , MAX(CASE WHEN p.RN_FIRST = 1 THEN p.PROMISE_DT END) AS FIRST_PROMISE_DT
                   , MAX(p.CHG_CNT) AS CHG_CNT
                FROM SO_LINE l
                   , PROM p
               WHERE p.SO_NO = l.SO_NO
                 AND p.LINE_NO = l.LINE_NO
                 AND l.LINE_STATUS <> 'CANCEL'
               GROUP BY
                     l.SO_NO
                   , l.LINE_NO
                   , l.PLANT_CD
                   , l.CUST_ID
                   , l.ITEM_NO
                   , l.ORDER_QTY
          ), CUM AS (
              SELECT
                     s.SO_NO
                   , s.LINE_NO
                   , s.SHIP_DT
                   , SUM(s.SHIP_QTY) OVER (PARTITION BY s.SO_NO, s.LINE_NO ORDER BY s.SHIP_DT, s.SHIP_QTY ROWS UNBOUNDED PRECEDING) AS CUM_QTY
                FROM SO_SHIP s
          ), SHIPPED AS (
              SELECT
                     c.SO_NO
                   , c.LINE_NO
                   , MAX(c.CUM_QTY) AS SHIP_QTY
                   , MIN(CASE WHEN c.CUM_QTY >= l.ORDER_QTY THEN c.SHIP_DT END) AS FULL_DT
                FROM CUM c
                   , SO_LINE l
               WHERE l.SO_NO = c.SO_NO
                 AND l.LINE_NO = c.LINE_NO
               GROUP BY
                     c.SO_NO
                   , c.LINE_NO
          ), DETAIL AS (
              SELECT
                     l.PLANT_CD
                   , l.CUST_ID
                   , l.SO_NO
                   , l.LINE_NO
                   , l.ITEM_NO
                   , l.ORDER_QTY
                   , COALESCE(s.SHIP_QTY, 0) AS SHIP_QTY
                   , l.FIRST_PROMISE_DT
                   , l.LAST_PROMISE_DT
                   , l.CHG_CNT
                   , s.FULL_DT
                   , CASE
                          WHEN s.FULL_DT IS NOT NULL AND s.FULL_DT <= l.LAST_PROMISE_DT THEN 'ON_TIME'
                          WHEN s.FULL_DT IS NOT NULL THEN 'LATE'
                          WHEN l.LAST_PROMISE_DT < TO_DATE(:baseDt, 'YYYY-MM-DD') THEN 'OVERDUE'
                          ELSE 'OPEN'
                     END AS JUDGE
                   , CASE
                          WHEN s.FULL_DT IS NOT NULL AND s.FULL_DT <= l.FIRST_PROMISE_DT THEN 'ON_TIME'
                          WHEN s.FULL_DT IS NOT NULL OR l.FIRST_PROMISE_DT < TO_DATE(:baseDt, 'YYYY-MM-DD') THEN 'MISS'
                          ELSE 'OPEN'
                     END AS FIRST_JUDGE
                   , TRUNC(COALESCE(s.FULL_DT, TO_DATE(:baseDt, 'YYYY-MM-DD')) - l.LAST_PROMISE_DT) AS LATE_DAYS
                FROM SOL l
               , SHIPPED s
               WHERE l.LAST_PROMISE_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')
                 AND l.SO_NO = s.SO_NO(+)
                 AND l.LINE_NO = s.LINE_NO(+)
                 AND (:plantCd IS NULL OR l.PLANT_CD = :plantCd)
          )
          SELECT
                 'ROW' AS ROW_KIND
               , d.PLANT_CD
               , d.CUST_ID
               , COUNT(*) AS LINE_CNT
               , SUM(CASE WHEN d.JUDGE = 'ON_TIME' THEN 1 ELSE 0 END) AS ON_TIME_CNT
               , SUM(CASE WHEN d.JUDGE = 'LATE' THEN 1 ELSE 0 END) AS LATE_CNT
               , SUM(CASE WHEN d.JUDGE = 'OVERDUE' THEN 1 ELSE 0 END) AS OVERDUE_CNT
               , SUM(CASE WHEN d.JUDGE = 'OPEN' THEN 1 ELSE 0 END) AS OPEN_CNT
               , ROUND(100.0 * SUM(CASE WHEN d.JUDGE = 'ON_TIME' THEN 1 ELSE 0 END) / NULLIF(SUM(CASE WHEN d.JUDGE <> 'OPEN' THEN 1 ELSE 0 END), 0), 1) AS OTD_PCT
               , ROUND(100.0 * SUM(CASE WHEN d.FIRST_JUDGE = 'ON_TIME' THEN 1 ELSE 0 END) / NULLIF(SUM(CASE WHEN d.FIRST_JUDGE <> 'OPEN' THEN 1 ELSE 0 END), 0), 1) AS FIRST_OTD_PCT
            FROM DETAIL d
           GROUP BY
                 d.PLANT_CD
               , d.CUST_ID
           UNION ALL
          SELECT
                 'SUM'
               , NULL
               , NULL
               , COUNT(*) AS LINE_CNT
               , SUM(CASE WHEN d.JUDGE = 'ON_TIME' THEN 1 ELSE 0 END) AS ON_TIME_CNT
               , SUM(CASE WHEN d.JUDGE = 'LATE' THEN 1 ELSE 0 END) AS LATE_CNT
               , SUM(CASE WHEN d.JUDGE = 'OVERDUE' THEN 1 ELSE 0 END) AS OVERDUE_CNT
               , SUM(CASE WHEN d.JUDGE = 'OPEN' THEN 1 ELSE 0 END) AS OPEN_CNT
               , ROUND(100.0 * SUM(CASE WHEN d.JUDGE = 'ON_TIME' THEN 1 ELSE 0 END) / NULLIF(SUM(CASE WHEN d.JUDGE <> 'OPEN' THEN 1 ELSE 0 END), 0), 1) AS OTD_PCT
               , ROUND(100.0 * SUM(CASE WHEN d.FIRST_JUDGE = 'ON_TIME' THEN 1 ELSE 0 END) / NULLIF(SUM(CASE WHEN d.FIRST_JUDGE <> 'OPEN' THEN 1 ELSE 0 END), 0), 1) AS FIRST_OTD_PCT
            FROM DETAIL d
          HAVING COUNT(*) > 0
           ORDER BY
                 1 DESC
               , 2
               , 3""",
          """
          -- [기준]
          -- 1. 대상: 취소(LINE_STATUS = 'CANCEL') 아닌 수주 줄 중 마지막 납기(SO_PROMISE 의 CHG_SEQ 가 가장 큰 PROMISE_DT)가
          --    :fromDt ~ :toDt 안인 것. 한 줄 = 수주번호 + 줄번호.
          -- 2. 완납일: 출하를 날짜순으로 쌓아 주문 수량에 처음 닿은 날(분할 출하 · 초과 출하 모두 인정). 못 닿으면 미완납.
          -- 3. 판정(기준일 :baseDt): 정시 = 완납일 <= 마지막 납기 / 지연 = 완납일 > 마지막 납기 /
          --    미납 지연 = 미완납이고 납기 < 기준일 / 진행 = 미완납이고 납기 >= 기준일(준수율 분모에서 뺌).
          -- 4. 준수율 = 정시 ÷ (정시 + 지연 + 미납 지연). 첫 납기 준수율은 같은 식을 첫 납기(CHG_SEQ 가장 작은 것)로 계산.
          -- 5. 지연 일수 = 완납일(미완납은 기준일) − 마지막 납기.
          WITH PROM AS (
              SELECT
                     p.SO_NO
                   , p.LINE_NO
                   , p.PROMISE_DT
                   , ROW_NUMBER() OVER (PARTITION BY p.SO_NO, p.LINE_NO ORDER BY p.CHG_SEQ DESC) AS RN_LAST
                   , ROW_NUMBER() OVER (PARTITION BY p.SO_NO, p.LINE_NO ORDER BY p.CHG_SEQ) AS RN_FIRST
                   , COUNT(*) OVER (PARTITION BY p.SO_NO, p.LINE_NO) AS CHG_CNT
                FROM SO_PROMISE p
          ), SOL AS (
              SELECT
                     l.SO_NO
                   , l.LINE_NO
                   , l.PLANT_CD
                   , l.CUST_ID
                   , l.ITEM_NO
                   , l.ORDER_QTY
                   , MAX(CASE WHEN p.RN_LAST = 1 THEN p.PROMISE_DT END) AS LAST_PROMISE_DT
                   , MAX(CASE WHEN p.RN_FIRST = 1 THEN p.PROMISE_DT END) AS FIRST_PROMISE_DT
                   , MAX(p.CHG_CNT) AS CHG_CNT
                FROM SO_LINE l
                   , PROM p
               WHERE p.SO_NO = l.SO_NO
                 AND p.LINE_NO = l.LINE_NO
                 AND l.LINE_STATUS <> 'CANCEL'
               GROUP BY
                     l.SO_NO
                   , l.LINE_NO
                   , l.PLANT_CD
                   , l.CUST_ID
                   , l.ITEM_NO
                   , l.ORDER_QTY
          ), CUM AS (
              SELECT
                     s.SO_NO
                   , s.LINE_NO
                   , s.SHIP_DT
                   , SUM(s.SHIP_QTY) OVER (PARTITION BY s.SO_NO, s.LINE_NO ORDER BY s.SHIP_DT, s.SHIP_QTY ROWS UNBOUNDED PRECEDING) AS CUM_QTY
                FROM SO_SHIP s
          ), SHIPPED AS (
              SELECT
                     c.SO_NO
                   , c.LINE_NO
                   , MAX(c.CUM_QTY) AS SHIP_QTY
                   , MIN(CASE WHEN c.CUM_QTY >= l.ORDER_QTY THEN c.SHIP_DT END) AS FULL_DT
                FROM CUM c
                   , SO_LINE l
               WHERE l.SO_NO = c.SO_NO
                 AND l.LINE_NO = c.LINE_NO
               GROUP BY
                     c.SO_NO
                   , c.LINE_NO
          ), DETAIL AS (
              SELECT
                     l.PLANT_CD
                   , l.CUST_ID
                   , l.SO_NO
                   , l.LINE_NO
                   , l.ITEM_NO
                   , l.ORDER_QTY
                   , COALESCE(s.SHIP_QTY, 0) AS SHIP_QTY
                   , l.FIRST_PROMISE_DT
                   , l.LAST_PROMISE_DT
                   , l.CHG_CNT
                   , s.FULL_DT
                   , CASE
                          WHEN s.FULL_DT IS NOT NULL AND s.FULL_DT <= l.LAST_PROMISE_DT THEN 'ON_TIME'
                          WHEN s.FULL_DT IS NOT NULL THEN 'LATE'
                          WHEN l.LAST_PROMISE_DT < TO_DATE(:baseDt, 'YYYY-MM-DD') THEN 'OVERDUE'
                          ELSE 'OPEN'
                     END AS JUDGE
                   , CASE
                          WHEN s.FULL_DT IS NOT NULL AND s.FULL_DT <= l.FIRST_PROMISE_DT THEN 'ON_TIME'
                          WHEN s.FULL_DT IS NOT NULL OR l.FIRST_PROMISE_DT < TO_DATE(:baseDt, 'YYYY-MM-DD') THEN 'MISS'
                          ELSE 'OPEN'
                     END AS FIRST_JUDGE
                   , (COALESCE(s.FULL_DT, TO_DATE(:baseDt, 'YYYY-MM-DD')) - l.LAST_PROMISE_DT) AS LATE_DAYS
                FROM SOL l
            LEFT JOIN SHIPPED s
              ON l.SO_NO = s.SO_NO
                   AND l.LINE_NO = s.LINE_NO
               WHERE l.LAST_PROMISE_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')
                 AND (:plantCd IS NULL OR l.PLANT_CD = :plantCd)
          )
          SELECT
                 'ROW' AS ROW_KIND
               , d.PLANT_CD
               , d.CUST_ID
               , COUNT(*) AS LINE_CNT
               , SUM(CASE WHEN d.JUDGE = 'ON_TIME' THEN 1 ELSE 0 END) AS ON_TIME_CNT
               , SUM(CASE WHEN d.JUDGE = 'LATE' THEN 1 ELSE 0 END) AS LATE_CNT
               , SUM(CASE WHEN d.JUDGE = 'OVERDUE' THEN 1 ELSE 0 END) AS OVERDUE_CNT
               , SUM(CASE WHEN d.JUDGE = 'OPEN' THEN 1 ELSE 0 END) AS OPEN_CNT
               , ROUND(100.0 * SUM(CASE WHEN d.JUDGE = 'ON_TIME' THEN 1 ELSE 0 END) / NULLIF(SUM(CASE WHEN d.JUDGE <> 'OPEN' THEN 1 ELSE 0 END), 0), 1) AS OTD_PCT
               , ROUND(100.0 * SUM(CASE WHEN d.FIRST_JUDGE = 'ON_TIME' THEN 1 ELSE 0 END) / NULLIF(SUM(CASE WHEN d.FIRST_JUDGE <> 'OPEN' THEN 1 ELSE 0 END), 0), 1) AS FIRST_OTD_PCT
            FROM DETAIL d
           GROUP BY
                 d.PLANT_CD
               , d.CUST_ID
           UNION ALL
          SELECT
                 'SUM'
               , NULL
               , NULL
               , COUNT(*) AS LINE_CNT
               , SUM(CASE WHEN d.JUDGE = 'ON_TIME' THEN 1 ELSE 0 END) AS ON_TIME_CNT
               , SUM(CASE WHEN d.JUDGE = 'LATE' THEN 1 ELSE 0 END) AS LATE_CNT
               , SUM(CASE WHEN d.JUDGE = 'OVERDUE' THEN 1 ELSE 0 END) AS OVERDUE_CNT
               , SUM(CASE WHEN d.JUDGE = 'OPEN' THEN 1 ELSE 0 END) AS OPEN_CNT
               , ROUND(100.0 * SUM(CASE WHEN d.JUDGE = 'ON_TIME' THEN 1 ELSE 0 END) / NULLIF(SUM(CASE WHEN d.JUDGE <> 'OPEN' THEN 1 ELSE 0 END), 0), 1) AS OTD_PCT
               , ROUND(100.0 * SUM(CASE WHEN d.FIRST_JUDGE = 'ON_TIME' THEN 1 ELSE 0 END) / NULLIF(SUM(CASE WHEN d.FIRST_JUDGE <> 'OPEN' THEN 1 ELSE 0 END), 0), 1) AS FIRST_OTD_PCT
            FROM DETAIL d
          HAVING COUNT(*) > 0
           ORDER BY
                 1 DESC
               , 2
               , 3"""),
      ex(BIZ_OTD, "공장별 납기 준수율 막대 (마지막 납기 · 첫 납기)", "공장마다 두 막대: 마지막 납기 기준과 첫 납기 기준 준수율. 둘 차이(GAP_PCT)가 크면 납기를 자주 미루는 공장입니다.",
          """
          -- [기준]
          -- 1. 대상: 취소(LINE_STATUS = 'CANCEL') 아닌 수주 줄 중 마지막 납기(SO_PROMISE 의 CHG_SEQ 가 가장 큰 PROMISE_DT)가
          --    :fromDt ~ :toDt 안인 것. 한 줄 = 수주번호 + 줄번호.
          -- 2. 완납일: 출하를 날짜순으로 쌓아 주문 수량에 처음 닿은 날(분할 출하 · 초과 출하 모두 인정). 못 닿으면 미완납.
          -- 3. 판정(기준일 :baseDt): 정시 = 완납일 <= 마지막 납기 / 지연 = 완납일 > 마지막 납기 /
          --    미납 지연 = 미완납이고 납기 < 기준일 / 진행 = 미완납이고 납기 >= 기준일(준수율 분모에서 뺌).
          -- 4. 준수율 = 정시 ÷ (정시 + 지연 + 미납 지연). 첫 납기 준수율은 같은 식을 첫 납기(CHG_SEQ 가장 작은 것)로 계산.
          -- 5. 지연 일수 = 완납일(미완납은 기준일) − 마지막 납기.
          WITH PROM AS (
              SELECT
                     p.SO_NO
                   , p.LINE_NO
                   , p.PROMISE_DT
                   , ROW_NUMBER() OVER (PARTITION BY p.SO_NO, p.LINE_NO ORDER BY p.CHG_SEQ DESC) AS RN_LAST
                   , ROW_NUMBER() OVER (PARTITION BY p.SO_NO, p.LINE_NO ORDER BY p.CHG_SEQ) AS RN_FIRST
                   , COUNT(*) OVER (PARTITION BY p.SO_NO, p.LINE_NO) AS CHG_CNT
                FROM SO_PROMISE p
          ), SOL AS (
              SELECT
                     l.SO_NO
                   , l.LINE_NO
                   , l.PLANT_CD
                   , l.CUST_ID
                   , l.ITEM_NO
                   , l.ORDER_QTY
                   , MAX(CASE WHEN p.RN_LAST = 1 THEN p.PROMISE_DT END) AS LAST_PROMISE_DT
                   , MAX(CASE WHEN p.RN_FIRST = 1 THEN p.PROMISE_DT END) AS FIRST_PROMISE_DT
                   , MAX(p.CHG_CNT) AS CHG_CNT
                FROM SO_LINE l
                   , PROM p
               WHERE p.SO_NO = l.SO_NO
                 AND p.LINE_NO = l.LINE_NO
                 AND l.LINE_STATUS <> 'CANCEL'
               GROUP BY
                     l.SO_NO
                   , l.LINE_NO
                   , l.PLANT_CD
                   , l.CUST_ID
                   , l.ITEM_NO
                   , l.ORDER_QTY
          ), CUM AS (
              SELECT
                     s.SO_NO
                   , s.LINE_NO
                   , s.SHIP_DT
                   , SUM(s.SHIP_QTY) OVER (PARTITION BY s.SO_NO, s.LINE_NO ORDER BY s.SHIP_DT, s.SHIP_QTY ROWS UNBOUNDED PRECEDING) AS CUM_QTY
                FROM SO_SHIP s
          ), SHIPPED AS (
              SELECT
                     c.SO_NO
                   , c.LINE_NO
                   , MAX(c.CUM_QTY) AS SHIP_QTY
                   , MIN(CASE WHEN c.CUM_QTY >= l.ORDER_QTY THEN c.SHIP_DT END) AS FULL_DT
                FROM CUM c
                   , SO_LINE l
               WHERE l.SO_NO = c.SO_NO
                 AND l.LINE_NO = c.LINE_NO
               GROUP BY
                     c.SO_NO
                   , c.LINE_NO
          ), DETAIL AS (
              SELECT
                     l.PLANT_CD
                   , l.CUST_ID
                   , l.SO_NO
                   , l.LINE_NO
                   , l.ITEM_NO
                   , l.ORDER_QTY
                   , COALESCE(s.SHIP_QTY, 0) AS SHIP_QTY
                   , l.FIRST_PROMISE_DT
                   , l.LAST_PROMISE_DT
                   , l.CHG_CNT
                   , s.FULL_DT
                   , CASE
                          WHEN s.FULL_DT IS NOT NULL AND s.FULL_DT <= l.LAST_PROMISE_DT THEN 'ON_TIME'
                          WHEN s.FULL_DT IS NOT NULL THEN 'LATE'
                          WHEN l.LAST_PROMISE_DT < TO_DATE(:baseDt, 'YYYY-MM-DD') THEN 'OVERDUE'
                          ELSE 'OPEN'
                     END AS JUDGE
                   , CASE
                          WHEN s.FULL_DT IS NOT NULL AND s.FULL_DT <= l.FIRST_PROMISE_DT THEN 'ON_TIME'
                          WHEN s.FULL_DT IS NOT NULL OR l.FIRST_PROMISE_DT < TO_DATE(:baseDt, 'YYYY-MM-DD') THEN 'MISS'
                          ELSE 'OPEN'
                     END AS FIRST_JUDGE
                   , TRUNC(COALESCE(s.FULL_DT, TO_DATE(:baseDt, 'YYYY-MM-DD')) - l.LAST_PROMISE_DT) AS LATE_DAYS
                FROM SOL l
               , SHIPPED s
               WHERE l.LAST_PROMISE_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')
                 AND l.SO_NO = s.SO_NO(+)
                 AND l.LINE_NO = s.LINE_NO(+)
                 AND (:plantCd IS NULL OR l.PLANT_CD = :plantCd)
          )
          SELECT
                 d.PLANT_CD
               , COUNT(*) AS LINE_CNT
               , SUM(CASE WHEN d.JUDGE = 'ON_TIME' THEN 1 ELSE 0 END) AS ON_TIME_CNT
               , SUM(CASE WHEN d.JUDGE = 'LATE' THEN 1 ELSE 0 END) AS LATE_CNT
               , SUM(CASE WHEN d.JUDGE = 'OVERDUE' THEN 1 ELSE 0 END) AS OVERDUE_CNT
               , SUM(CASE WHEN d.JUDGE = 'OPEN' THEN 1 ELSE 0 END) AS OPEN_CNT
               , ROUND(100.0 * SUM(CASE WHEN d.JUDGE = 'ON_TIME' THEN 1 ELSE 0 END) / NULLIF(SUM(CASE WHEN d.JUDGE <> 'OPEN' THEN 1 ELSE 0 END), 0), 1) AS OTD_PCT
               , ROUND(100.0 * SUM(CASE WHEN d.FIRST_JUDGE = 'ON_TIME' THEN 1 ELSE 0 END) / NULLIF(SUM(CASE WHEN d.FIRST_JUDGE <> 'OPEN' THEN 1 ELSE 0 END), 0), 1) AS FIRST_OTD_PCT
               , ROUND(100.0 * SUM(CASE WHEN d.JUDGE = 'ON_TIME' THEN 1 ELSE 0 END) / NULLIF(SUM(CASE WHEN d.JUDGE <> 'OPEN' THEN 1 ELSE 0 END), 0), 1) - ROUND(100.0 * SUM(CASE WHEN d.FIRST_JUDGE = 'ON_TIME' THEN 1 ELSE 0 END) / NULLIF(SUM(CASE WHEN d.FIRST_JUDGE <> 'OPEN' THEN 1 ELSE 0 END), 0), 1) AS GAP_PCT
            FROM DETAIL d
           GROUP BY
                 d.PLANT_CD
           ORDER BY
                 d.PLANT_CD""",
          """
          -- [기준]
          -- 1. 대상: 취소(LINE_STATUS = 'CANCEL') 아닌 수주 줄 중 마지막 납기(SO_PROMISE 의 CHG_SEQ 가 가장 큰 PROMISE_DT)가
          --    :fromDt ~ :toDt 안인 것. 한 줄 = 수주번호 + 줄번호.
          -- 2. 완납일: 출하를 날짜순으로 쌓아 주문 수량에 처음 닿은 날(분할 출하 · 초과 출하 모두 인정). 못 닿으면 미완납.
          -- 3. 판정(기준일 :baseDt): 정시 = 완납일 <= 마지막 납기 / 지연 = 완납일 > 마지막 납기 /
          --    미납 지연 = 미완납이고 납기 < 기준일 / 진행 = 미완납이고 납기 >= 기준일(준수율 분모에서 뺌).
          -- 4. 준수율 = 정시 ÷ (정시 + 지연 + 미납 지연). 첫 납기 준수율은 같은 식을 첫 납기(CHG_SEQ 가장 작은 것)로 계산.
          -- 5. 지연 일수 = 완납일(미완납은 기준일) − 마지막 납기.
          WITH PROM AS (
              SELECT
                     p.SO_NO
                   , p.LINE_NO
                   , p.PROMISE_DT
                   , ROW_NUMBER() OVER (PARTITION BY p.SO_NO, p.LINE_NO ORDER BY p.CHG_SEQ DESC) AS RN_LAST
                   , ROW_NUMBER() OVER (PARTITION BY p.SO_NO, p.LINE_NO ORDER BY p.CHG_SEQ) AS RN_FIRST
                   , COUNT(*) OVER (PARTITION BY p.SO_NO, p.LINE_NO) AS CHG_CNT
                FROM SO_PROMISE p
          ), SOL AS (
              SELECT
                     l.SO_NO
                   , l.LINE_NO
                   , l.PLANT_CD
                   , l.CUST_ID
                   , l.ITEM_NO
                   , l.ORDER_QTY
                   , MAX(CASE WHEN p.RN_LAST = 1 THEN p.PROMISE_DT END) AS LAST_PROMISE_DT
                   , MAX(CASE WHEN p.RN_FIRST = 1 THEN p.PROMISE_DT END) AS FIRST_PROMISE_DT
                   , MAX(p.CHG_CNT) AS CHG_CNT
                FROM SO_LINE l
                   , PROM p
               WHERE p.SO_NO = l.SO_NO
                 AND p.LINE_NO = l.LINE_NO
                 AND l.LINE_STATUS <> 'CANCEL'
               GROUP BY
                     l.SO_NO
                   , l.LINE_NO
                   , l.PLANT_CD
                   , l.CUST_ID
                   , l.ITEM_NO
                   , l.ORDER_QTY
          ), CUM AS (
              SELECT
                     s.SO_NO
                   , s.LINE_NO
                   , s.SHIP_DT
                   , SUM(s.SHIP_QTY) OVER (PARTITION BY s.SO_NO, s.LINE_NO ORDER BY s.SHIP_DT, s.SHIP_QTY ROWS UNBOUNDED PRECEDING) AS CUM_QTY
                FROM SO_SHIP s
          ), SHIPPED AS (
              SELECT
                     c.SO_NO
                   , c.LINE_NO
                   , MAX(c.CUM_QTY) AS SHIP_QTY
                   , MIN(CASE WHEN c.CUM_QTY >= l.ORDER_QTY THEN c.SHIP_DT END) AS FULL_DT
                FROM CUM c
                   , SO_LINE l
               WHERE l.SO_NO = c.SO_NO
                 AND l.LINE_NO = c.LINE_NO
               GROUP BY
                     c.SO_NO
                   , c.LINE_NO
          ), DETAIL AS (
              SELECT
                     l.PLANT_CD
                   , l.CUST_ID
                   , l.SO_NO
                   , l.LINE_NO
                   , l.ITEM_NO
                   , l.ORDER_QTY
                   , COALESCE(s.SHIP_QTY, 0) AS SHIP_QTY
                   , l.FIRST_PROMISE_DT
                   , l.LAST_PROMISE_DT
                   , l.CHG_CNT
                   , s.FULL_DT
                   , CASE
                          WHEN s.FULL_DT IS NOT NULL AND s.FULL_DT <= l.LAST_PROMISE_DT THEN 'ON_TIME'
                          WHEN s.FULL_DT IS NOT NULL THEN 'LATE'
                          WHEN l.LAST_PROMISE_DT < TO_DATE(:baseDt, 'YYYY-MM-DD') THEN 'OVERDUE'
                          ELSE 'OPEN'
                     END AS JUDGE
                   , CASE
                          WHEN s.FULL_DT IS NOT NULL AND s.FULL_DT <= l.FIRST_PROMISE_DT THEN 'ON_TIME'
                          WHEN s.FULL_DT IS NOT NULL OR l.FIRST_PROMISE_DT < TO_DATE(:baseDt, 'YYYY-MM-DD') THEN 'MISS'
                          ELSE 'OPEN'
                     END AS FIRST_JUDGE
                   , (COALESCE(s.FULL_DT, TO_DATE(:baseDt, 'YYYY-MM-DD')) - l.LAST_PROMISE_DT) AS LATE_DAYS
                FROM SOL l
            LEFT JOIN SHIPPED s
              ON l.SO_NO = s.SO_NO
                   AND l.LINE_NO = s.LINE_NO
               WHERE l.LAST_PROMISE_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')
                 AND (:plantCd IS NULL OR l.PLANT_CD = :plantCd)
          )
          SELECT
                 d.PLANT_CD
               , COUNT(*) AS LINE_CNT
               , SUM(CASE WHEN d.JUDGE = 'ON_TIME' THEN 1 ELSE 0 END) AS ON_TIME_CNT
               , SUM(CASE WHEN d.JUDGE = 'LATE' THEN 1 ELSE 0 END) AS LATE_CNT
               , SUM(CASE WHEN d.JUDGE = 'OVERDUE' THEN 1 ELSE 0 END) AS OVERDUE_CNT
               , SUM(CASE WHEN d.JUDGE = 'OPEN' THEN 1 ELSE 0 END) AS OPEN_CNT
               , ROUND(100.0 * SUM(CASE WHEN d.JUDGE = 'ON_TIME' THEN 1 ELSE 0 END) / NULLIF(SUM(CASE WHEN d.JUDGE <> 'OPEN' THEN 1 ELSE 0 END), 0), 1) AS OTD_PCT
               , ROUND(100.0 * SUM(CASE WHEN d.FIRST_JUDGE = 'ON_TIME' THEN 1 ELSE 0 END) / NULLIF(SUM(CASE WHEN d.FIRST_JUDGE <> 'OPEN' THEN 1 ELSE 0 END), 0), 1) AS FIRST_OTD_PCT
               , ROUND(100.0 * SUM(CASE WHEN d.JUDGE = 'ON_TIME' THEN 1 ELSE 0 END) / NULLIF(SUM(CASE WHEN d.JUDGE <> 'OPEN' THEN 1 ELSE 0 END), 0), 1) - ROUND(100.0 * SUM(CASE WHEN d.FIRST_JUDGE = 'ON_TIME' THEN 1 ELSE 0 END) / NULLIF(SUM(CASE WHEN d.FIRST_JUDGE <> 'OPEN' THEN 1 ELSE 0 END), 0), 1) AS GAP_PCT
            FROM DETAIL d
           GROUP BY
                 d.PLANT_CD
           ORDER BY
                 d.PLANT_CD"""),
      ex(BIZ_OTD, "지연 일수 구간 가로표 (공장 × 1~3 · 4~7 · 8~14 · 15일 넘음)", "지연 · 미납 지연 줄만 지연 일수 구간으로 셉니다. 미완납은 기준일까지 늦은 날로 셉니다.",
          """
          -- [기준]
          -- 1. 대상: 취소(LINE_STATUS = 'CANCEL') 아닌 수주 줄 중 마지막 납기(SO_PROMISE 의 CHG_SEQ 가 가장 큰 PROMISE_DT)가
          --    :fromDt ~ :toDt 안인 것. 한 줄 = 수주번호 + 줄번호.
          -- 2. 완납일: 출하를 날짜순으로 쌓아 주문 수량에 처음 닿은 날(분할 출하 · 초과 출하 모두 인정). 못 닿으면 미완납.
          -- 3. 판정(기준일 :baseDt): 정시 = 완납일 <= 마지막 납기 / 지연 = 완납일 > 마지막 납기 /
          --    미납 지연 = 미완납이고 납기 < 기준일 / 진행 = 미완납이고 납기 >= 기준일(준수율 분모에서 뺌).
          -- 4. 준수율 = 정시 ÷ (정시 + 지연 + 미납 지연). 첫 납기 준수율은 같은 식을 첫 납기(CHG_SEQ 가장 작은 것)로 계산.
          -- 5. 지연 일수 = 완납일(미완납은 기준일) − 마지막 납기.
          WITH PROM AS (
              SELECT
                     p.SO_NO
                   , p.LINE_NO
                   , p.PROMISE_DT
                   , ROW_NUMBER() OVER (PARTITION BY p.SO_NO, p.LINE_NO ORDER BY p.CHG_SEQ DESC) AS RN_LAST
                   , ROW_NUMBER() OVER (PARTITION BY p.SO_NO, p.LINE_NO ORDER BY p.CHG_SEQ) AS RN_FIRST
                   , COUNT(*) OVER (PARTITION BY p.SO_NO, p.LINE_NO) AS CHG_CNT
                FROM SO_PROMISE p
          ), SOL AS (
              SELECT
                     l.SO_NO
                   , l.LINE_NO
                   , l.PLANT_CD
                   , l.CUST_ID
                   , l.ITEM_NO
                   , l.ORDER_QTY
                   , MAX(CASE WHEN p.RN_LAST = 1 THEN p.PROMISE_DT END) AS LAST_PROMISE_DT
                   , MAX(CASE WHEN p.RN_FIRST = 1 THEN p.PROMISE_DT END) AS FIRST_PROMISE_DT
                   , MAX(p.CHG_CNT) AS CHG_CNT
                FROM SO_LINE l
                   , PROM p
               WHERE p.SO_NO = l.SO_NO
                 AND p.LINE_NO = l.LINE_NO
                 AND l.LINE_STATUS <> 'CANCEL'
               GROUP BY
                     l.SO_NO
                   , l.LINE_NO
                   , l.PLANT_CD
                   , l.CUST_ID
                   , l.ITEM_NO
                   , l.ORDER_QTY
          ), CUM AS (
              SELECT
                     s.SO_NO
                   , s.LINE_NO
                   , s.SHIP_DT
                   , SUM(s.SHIP_QTY) OVER (PARTITION BY s.SO_NO, s.LINE_NO ORDER BY s.SHIP_DT, s.SHIP_QTY ROWS UNBOUNDED PRECEDING) AS CUM_QTY
                FROM SO_SHIP s
          ), SHIPPED AS (
              SELECT
                     c.SO_NO
                   , c.LINE_NO
                   , MAX(c.CUM_QTY) AS SHIP_QTY
                   , MIN(CASE WHEN c.CUM_QTY >= l.ORDER_QTY THEN c.SHIP_DT END) AS FULL_DT
                FROM CUM c
                   , SO_LINE l
               WHERE l.SO_NO = c.SO_NO
                 AND l.LINE_NO = c.LINE_NO
               GROUP BY
                     c.SO_NO
                   , c.LINE_NO
          ), DETAIL AS (
              SELECT
                     l.PLANT_CD
                   , l.CUST_ID
                   , l.SO_NO
                   , l.LINE_NO
                   , l.ITEM_NO
                   , l.ORDER_QTY
                   , COALESCE(s.SHIP_QTY, 0) AS SHIP_QTY
                   , l.FIRST_PROMISE_DT
                   , l.LAST_PROMISE_DT
                   , l.CHG_CNT
                   , s.FULL_DT
                   , CASE
                          WHEN s.FULL_DT IS NOT NULL AND s.FULL_DT <= l.LAST_PROMISE_DT THEN 'ON_TIME'
                          WHEN s.FULL_DT IS NOT NULL THEN 'LATE'
                          WHEN l.LAST_PROMISE_DT < TO_DATE(:baseDt, 'YYYY-MM-DD') THEN 'OVERDUE'
                          ELSE 'OPEN'
                     END AS JUDGE
                   , CASE
                          WHEN s.FULL_DT IS NOT NULL AND s.FULL_DT <= l.FIRST_PROMISE_DT THEN 'ON_TIME'
                          WHEN s.FULL_DT IS NOT NULL OR l.FIRST_PROMISE_DT < TO_DATE(:baseDt, 'YYYY-MM-DD') THEN 'MISS'
                          ELSE 'OPEN'
                     END AS FIRST_JUDGE
                   , TRUNC(COALESCE(s.FULL_DT, TO_DATE(:baseDt, 'YYYY-MM-DD')) - l.LAST_PROMISE_DT) AS LATE_DAYS
                FROM SOL l
               , SHIPPED s
               WHERE l.LAST_PROMISE_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')
                 AND l.SO_NO = s.SO_NO(+)
                 AND l.LINE_NO = s.LINE_NO(+)
                 AND (:plantCd IS NULL OR l.PLANT_CD = :plantCd)
          )
          SELECT
                 d.PLANT_CD
               , SUM(CASE WHEN d.LATE_DAYS BETWEEN 1 AND 3 THEN 1 ELSE 0 END) AS D01_03
               , SUM(CASE WHEN d.LATE_DAYS BETWEEN 4 AND 7 THEN 1 ELSE 0 END) AS D04_07
               , SUM(CASE WHEN d.LATE_DAYS BETWEEN 8 AND 14 THEN 1 ELSE 0 END) AS D08_14
               , SUM(CASE WHEN d.LATE_DAYS > 14 THEN 1 ELSE 0 END) AS D15_OVER
               , SUM(CASE WHEN d.JUDGE = 'OVERDUE' THEN 1 ELSE 0 END) AS OVERDUE_CNT
               , MAX(d.LATE_DAYS) AS MAX_LATE_DAYS
            FROM DETAIL d
           WHERE d.JUDGE IN ('LATE', 'OVERDUE')
           GROUP BY
                 d.PLANT_CD
           ORDER BY
                 d.PLANT_CD""",
          """
          -- [기준]
          -- 1. 대상: 취소(LINE_STATUS = 'CANCEL') 아닌 수주 줄 중 마지막 납기(SO_PROMISE 의 CHG_SEQ 가 가장 큰 PROMISE_DT)가
          --    :fromDt ~ :toDt 안인 것. 한 줄 = 수주번호 + 줄번호.
          -- 2. 완납일: 출하를 날짜순으로 쌓아 주문 수량에 처음 닿은 날(분할 출하 · 초과 출하 모두 인정). 못 닿으면 미완납.
          -- 3. 판정(기준일 :baseDt): 정시 = 완납일 <= 마지막 납기 / 지연 = 완납일 > 마지막 납기 /
          --    미납 지연 = 미완납이고 납기 < 기준일 / 진행 = 미완납이고 납기 >= 기준일(준수율 분모에서 뺌).
          -- 4. 준수율 = 정시 ÷ (정시 + 지연 + 미납 지연). 첫 납기 준수율은 같은 식을 첫 납기(CHG_SEQ 가장 작은 것)로 계산.
          -- 5. 지연 일수 = 완납일(미완납은 기준일) − 마지막 납기.
          WITH PROM AS (
              SELECT
                     p.SO_NO
                   , p.LINE_NO
                   , p.PROMISE_DT
                   , ROW_NUMBER() OVER (PARTITION BY p.SO_NO, p.LINE_NO ORDER BY p.CHG_SEQ DESC) AS RN_LAST
                   , ROW_NUMBER() OVER (PARTITION BY p.SO_NO, p.LINE_NO ORDER BY p.CHG_SEQ) AS RN_FIRST
                   , COUNT(*) OVER (PARTITION BY p.SO_NO, p.LINE_NO) AS CHG_CNT
                FROM SO_PROMISE p
          ), SOL AS (
              SELECT
                     l.SO_NO
                   , l.LINE_NO
                   , l.PLANT_CD
                   , l.CUST_ID
                   , l.ITEM_NO
                   , l.ORDER_QTY
                   , MAX(CASE WHEN p.RN_LAST = 1 THEN p.PROMISE_DT END) AS LAST_PROMISE_DT
                   , MAX(CASE WHEN p.RN_FIRST = 1 THEN p.PROMISE_DT END) AS FIRST_PROMISE_DT
                   , MAX(p.CHG_CNT) AS CHG_CNT
                FROM SO_LINE l
                   , PROM p
               WHERE p.SO_NO = l.SO_NO
                 AND p.LINE_NO = l.LINE_NO
                 AND l.LINE_STATUS <> 'CANCEL'
               GROUP BY
                     l.SO_NO
                   , l.LINE_NO
                   , l.PLANT_CD
                   , l.CUST_ID
                   , l.ITEM_NO
                   , l.ORDER_QTY
          ), CUM AS (
              SELECT
                     s.SO_NO
                   , s.LINE_NO
                   , s.SHIP_DT
                   , SUM(s.SHIP_QTY) OVER (PARTITION BY s.SO_NO, s.LINE_NO ORDER BY s.SHIP_DT, s.SHIP_QTY ROWS UNBOUNDED PRECEDING) AS CUM_QTY
                FROM SO_SHIP s
          ), SHIPPED AS (
              SELECT
                     c.SO_NO
                   , c.LINE_NO
                   , MAX(c.CUM_QTY) AS SHIP_QTY
                   , MIN(CASE WHEN c.CUM_QTY >= l.ORDER_QTY THEN c.SHIP_DT END) AS FULL_DT
                FROM CUM c
                   , SO_LINE l
               WHERE l.SO_NO = c.SO_NO
                 AND l.LINE_NO = c.LINE_NO
               GROUP BY
                     c.SO_NO
                   , c.LINE_NO
          ), DETAIL AS (
              SELECT
                     l.PLANT_CD
                   , l.CUST_ID
                   , l.SO_NO
                   , l.LINE_NO
                   , l.ITEM_NO
                   , l.ORDER_QTY
                   , COALESCE(s.SHIP_QTY, 0) AS SHIP_QTY
                   , l.FIRST_PROMISE_DT
                   , l.LAST_PROMISE_DT
                   , l.CHG_CNT
                   , s.FULL_DT
                   , CASE
                          WHEN s.FULL_DT IS NOT NULL AND s.FULL_DT <= l.LAST_PROMISE_DT THEN 'ON_TIME'
                          WHEN s.FULL_DT IS NOT NULL THEN 'LATE'
                          WHEN l.LAST_PROMISE_DT < TO_DATE(:baseDt, 'YYYY-MM-DD') THEN 'OVERDUE'
                          ELSE 'OPEN'
                     END AS JUDGE
                   , CASE
                          WHEN s.FULL_DT IS NOT NULL AND s.FULL_DT <= l.FIRST_PROMISE_DT THEN 'ON_TIME'
                          WHEN s.FULL_DT IS NOT NULL OR l.FIRST_PROMISE_DT < TO_DATE(:baseDt, 'YYYY-MM-DD') THEN 'MISS'
                          ELSE 'OPEN'
                     END AS FIRST_JUDGE
                   , (COALESCE(s.FULL_DT, TO_DATE(:baseDt, 'YYYY-MM-DD')) - l.LAST_PROMISE_DT) AS LATE_DAYS
                FROM SOL l
            LEFT JOIN SHIPPED s
              ON l.SO_NO = s.SO_NO
                   AND l.LINE_NO = s.LINE_NO
               WHERE l.LAST_PROMISE_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')
                 AND (:plantCd IS NULL OR l.PLANT_CD = :plantCd)
          )
          SELECT
                 d.PLANT_CD
               , SUM(CASE WHEN d.LATE_DAYS BETWEEN 1 AND 3 THEN 1 ELSE 0 END) AS D01_03
               , SUM(CASE WHEN d.LATE_DAYS BETWEEN 4 AND 7 THEN 1 ELSE 0 END) AS D04_07
               , SUM(CASE WHEN d.LATE_DAYS BETWEEN 8 AND 14 THEN 1 ELSE 0 END) AS D08_14
               , SUM(CASE WHEN d.LATE_DAYS > 14 THEN 1 ELSE 0 END) AS D15_OVER
               , SUM(CASE WHEN d.JUDGE = 'OVERDUE' THEN 1 ELSE 0 END) AS OVERDUE_CNT
               , MAX(d.LATE_DAYS) AS MAX_LATE_DAYS
            FROM DETAIL d
           WHERE d.JUDGE IN ('LATE', 'OVERDUE')
           GROUP BY
                 d.PLANT_CD
           ORDER BY
                 d.PLANT_CD"""),
      ex(BIZ_OTD, "점검: 주문보다 많이 출하 · 납기를 3번 넘게 바꾼 줄", "판정을 믿기 전에 볼 줄들. 초과 출하는 완납으로 치지만 출하 입력 실수일 수 있고, 납기를 자주 바꾼 줄은 마지막 납기 준수율을 부풀립니다.",
          """
          -- [기준]
          -- 1. 대상: 취소(LINE_STATUS = 'CANCEL') 아닌 수주 줄 중 마지막 납기(SO_PROMISE 의 CHG_SEQ 가 가장 큰 PROMISE_DT)가
          --    :fromDt ~ :toDt 안인 것. 한 줄 = 수주번호 + 줄번호.
          -- 2. 완납일: 출하를 날짜순으로 쌓아 주문 수량에 처음 닿은 날(분할 출하 · 초과 출하 모두 인정). 못 닿으면 미완납.
          -- 3. 판정(기준일 :baseDt): 정시 = 완납일 <= 마지막 납기 / 지연 = 완납일 > 마지막 납기 /
          --    미납 지연 = 미완납이고 납기 < 기준일 / 진행 = 미완납이고 납기 >= 기준일(준수율 분모에서 뺌).
          -- 4. 준수율 = 정시 ÷ (정시 + 지연 + 미납 지연). 첫 납기 준수율은 같은 식을 첫 납기(CHG_SEQ 가장 작은 것)로 계산.
          -- 5. 지연 일수 = 완납일(미완납은 기준일) − 마지막 납기.
          WITH PROM AS (
              SELECT
                     p.SO_NO
                   , p.LINE_NO
                   , p.PROMISE_DT
                   , ROW_NUMBER() OVER (PARTITION BY p.SO_NO, p.LINE_NO ORDER BY p.CHG_SEQ DESC) AS RN_LAST
                   , ROW_NUMBER() OVER (PARTITION BY p.SO_NO, p.LINE_NO ORDER BY p.CHG_SEQ) AS RN_FIRST
                   , COUNT(*) OVER (PARTITION BY p.SO_NO, p.LINE_NO) AS CHG_CNT
                FROM SO_PROMISE p
          ), SOL AS (
              SELECT
                     l.SO_NO
                   , l.LINE_NO
                   , l.PLANT_CD
                   , l.CUST_ID
                   , l.ITEM_NO
                   , l.ORDER_QTY
                   , MAX(CASE WHEN p.RN_LAST = 1 THEN p.PROMISE_DT END) AS LAST_PROMISE_DT
                   , MAX(CASE WHEN p.RN_FIRST = 1 THEN p.PROMISE_DT END) AS FIRST_PROMISE_DT
                   , MAX(p.CHG_CNT) AS CHG_CNT
                FROM SO_LINE l
                   , PROM p
               WHERE p.SO_NO = l.SO_NO
                 AND p.LINE_NO = l.LINE_NO
                 AND l.LINE_STATUS <> 'CANCEL'
               GROUP BY
                     l.SO_NO
                   , l.LINE_NO
                   , l.PLANT_CD
                   , l.CUST_ID
                   , l.ITEM_NO
                   , l.ORDER_QTY
          ), CUM AS (
              SELECT
                     s.SO_NO
                   , s.LINE_NO
                   , s.SHIP_DT
                   , SUM(s.SHIP_QTY) OVER (PARTITION BY s.SO_NO, s.LINE_NO ORDER BY s.SHIP_DT, s.SHIP_QTY ROWS UNBOUNDED PRECEDING) AS CUM_QTY
                FROM SO_SHIP s
          ), SHIPPED AS (
              SELECT
                     c.SO_NO
                   , c.LINE_NO
                   , MAX(c.CUM_QTY) AS SHIP_QTY
                   , MIN(CASE WHEN c.CUM_QTY >= l.ORDER_QTY THEN c.SHIP_DT END) AS FULL_DT
                FROM CUM c
                   , SO_LINE l
               WHERE l.SO_NO = c.SO_NO
                 AND l.LINE_NO = c.LINE_NO
               GROUP BY
                     c.SO_NO
                   , c.LINE_NO
          ), DETAIL AS (
              SELECT
                     l.PLANT_CD
                   , l.CUST_ID
                   , l.SO_NO
                   , l.LINE_NO
                   , l.ITEM_NO
                   , l.ORDER_QTY
                   , COALESCE(s.SHIP_QTY, 0) AS SHIP_QTY
                   , l.FIRST_PROMISE_DT
                   , l.LAST_PROMISE_DT
                   , l.CHG_CNT
                   , s.FULL_DT
                   , CASE
                          WHEN s.FULL_DT IS NOT NULL AND s.FULL_DT <= l.LAST_PROMISE_DT THEN 'ON_TIME'
                          WHEN s.FULL_DT IS NOT NULL THEN 'LATE'
                          WHEN l.LAST_PROMISE_DT < TO_DATE(:baseDt, 'YYYY-MM-DD') THEN 'OVERDUE'
                          ELSE 'OPEN'
                     END AS JUDGE
                   , CASE
                          WHEN s.FULL_DT IS NOT NULL AND s.FULL_DT <= l.FIRST_PROMISE_DT THEN 'ON_TIME'
                          WHEN s.FULL_DT IS NOT NULL OR l.FIRST_PROMISE_DT < TO_DATE(:baseDt, 'YYYY-MM-DD') THEN 'MISS'
                          ELSE 'OPEN'
                     END AS FIRST_JUDGE
                   , TRUNC(COALESCE(s.FULL_DT, TO_DATE(:baseDt, 'YYYY-MM-DD')) - l.LAST_PROMISE_DT) AS LATE_DAYS
                FROM SOL l
               , SHIPPED s
               WHERE l.LAST_PROMISE_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')
                 AND l.SO_NO = s.SO_NO(+)
                 AND l.LINE_NO = s.LINE_NO(+)
                 AND (:plantCd IS NULL OR l.PLANT_CD = :plantCd)
          )
          SELECT
                 d.PLANT_CD
               , d.SO_NO
               , d.LINE_NO
               , d.ORDER_QTY
               , d.SHIP_QTY
               , d.CHG_CNT
               , d.FIRST_PROMISE_DT
               , d.LAST_PROMISE_DT
               , CASE WHEN d.SHIP_QTY > d.ORDER_QTY THEN '초과 출하' ELSE '납기 변경 많음' END AS ISSUE
            FROM DETAIL d
           WHERE d.SHIP_QTY > d.ORDER_QTY
              OR d.CHG_CNT > 3
           ORDER BY
                 d.PLANT_CD
               , d.SO_NO
               , d.LINE_NO""",
          """
          -- [기준]
          -- 1. 대상: 취소(LINE_STATUS = 'CANCEL') 아닌 수주 줄 중 마지막 납기(SO_PROMISE 의 CHG_SEQ 가 가장 큰 PROMISE_DT)가
          --    :fromDt ~ :toDt 안인 것. 한 줄 = 수주번호 + 줄번호.
          -- 2. 완납일: 출하를 날짜순으로 쌓아 주문 수량에 처음 닿은 날(분할 출하 · 초과 출하 모두 인정). 못 닿으면 미완납.
          -- 3. 판정(기준일 :baseDt): 정시 = 완납일 <= 마지막 납기 / 지연 = 완납일 > 마지막 납기 /
          --    미납 지연 = 미완납이고 납기 < 기준일 / 진행 = 미완납이고 납기 >= 기준일(준수율 분모에서 뺌).
          -- 4. 준수율 = 정시 ÷ (정시 + 지연 + 미납 지연). 첫 납기 준수율은 같은 식을 첫 납기(CHG_SEQ 가장 작은 것)로 계산.
          -- 5. 지연 일수 = 완납일(미완납은 기준일) − 마지막 납기.
          WITH PROM AS (
              SELECT
                     p.SO_NO
                   , p.LINE_NO
                   , p.PROMISE_DT
                   , ROW_NUMBER() OVER (PARTITION BY p.SO_NO, p.LINE_NO ORDER BY p.CHG_SEQ DESC) AS RN_LAST
                   , ROW_NUMBER() OVER (PARTITION BY p.SO_NO, p.LINE_NO ORDER BY p.CHG_SEQ) AS RN_FIRST
                   , COUNT(*) OVER (PARTITION BY p.SO_NO, p.LINE_NO) AS CHG_CNT
                FROM SO_PROMISE p
          ), SOL AS (
              SELECT
                     l.SO_NO
                   , l.LINE_NO
                   , l.PLANT_CD
                   , l.CUST_ID
                   , l.ITEM_NO
                   , l.ORDER_QTY
                   , MAX(CASE WHEN p.RN_LAST = 1 THEN p.PROMISE_DT END) AS LAST_PROMISE_DT
                   , MAX(CASE WHEN p.RN_FIRST = 1 THEN p.PROMISE_DT END) AS FIRST_PROMISE_DT
                   , MAX(p.CHG_CNT) AS CHG_CNT
                FROM SO_LINE l
                   , PROM p
               WHERE p.SO_NO = l.SO_NO
                 AND p.LINE_NO = l.LINE_NO
                 AND l.LINE_STATUS <> 'CANCEL'
               GROUP BY
                     l.SO_NO
                   , l.LINE_NO
                   , l.PLANT_CD
                   , l.CUST_ID
                   , l.ITEM_NO
                   , l.ORDER_QTY
          ), CUM AS (
              SELECT
                     s.SO_NO
                   , s.LINE_NO
                   , s.SHIP_DT
                   , SUM(s.SHIP_QTY) OVER (PARTITION BY s.SO_NO, s.LINE_NO ORDER BY s.SHIP_DT, s.SHIP_QTY ROWS UNBOUNDED PRECEDING) AS CUM_QTY
                FROM SO_SHIP s
          ), SHIPPED AS (
              SELECT
                     c.SO_NO
                   , c.LINE_NO
                   , MAX(c.CUM_QTY) AS SHIP_QTY
                   , MIN(CASE WHEN c.CUM_QTY >= l.ORDER_QTY THEN c.SHIP_DT END) AS FULL_DT
                FROM CUM c
                   , SO_LINE l
               WHERE l.SO_NO = c.SO_NO
                 AND l.LINE_NO = c.LINE_NO
               GROUP BY
                     c.SO_NO
                   , c.LINE_NO
          ), DETAIL AS (
              SELECT
                     l.PLANT_CD
                   , l.CUST_ID
                   , l.SO_NO
                   , l.LINE_NO
                   , l.ITEM_NO
                   , l.ORDER_QTY
                   , COALESCE(s.SHIP_QTY, 0) AS SHIP_QTY
                   , l.FIRST_PROMISE_DT
                   , l.LAST_PROMISE_DT
                   , l.CHG_CNT
                   , s.FULL_DT
                   , CASE
                          WHEN s.FULL_DT IS NOT NULL AND s.FULL_DT <= l.LAST_PROMISE_DT THEN 'ON_TIME'
                          WHEN s.FULL_DT IS NOT NULL THEN 'LATE'
                          WHEN l.LAST_PROMISE_DT < TO_DATE(:baseDt, 'YYYY-MM-DD') THEN 'OVERDUE'
                          ELSE 'OPEN'
                     END AS JUDGE
                   , CASE
                          WHEN s.FULL_DT IS NOT NULL AND s.FULL_DT <= l.FIRST_PROMISE_DT THEN 'ON_TIME'
                          WHEN s.FULL_DT IS NOT NULL OR l.FIRST_PROMISE_DT < TO_DATE(:baseDt, 'YYYY-MM-DD') THEN 'MISS'
                          ELSE 'OPEN'
                     END AS FIRST_JUDGE
                   , (COALESCE(s.FULL_DT, TO_DATE(:baseDt, 'YYYY-MM-DD')) - l.LAST_PROMISE_DT) AS LATE_DAYS
                FROM SOL l
            LEFT JOIN SHIPPED s
              ON l.SO_NO = s.SO_NO
                   AND l.LINE_NO = s.LINE_NO
               WHERE l.LAST_PROMISE_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')
                 AND (:plantCd IS NULL OR l.PLANT_CD = :plantCd)
          )
          SELECT
                 d.PLANT_CD
               , d.SO_NO
               , d.LINE_NO
               , d.ORDER_QTY
               , d.SHIP_QTY
               , d.CHG_CNT
               , d.FIRST_PROMISE_DT
               , d.LAST_PROMISE_DT
               , CASE WHEN d.SHIP_QTY > d.ORDER_QTY THEN '초과 출하' ELSE '납기 변경 많음' END AS ISSUE
            FROM DETAIL d
           WHERE d.SHIP_QTY > d.ORDER_QTY
              OR d.CHG_CNT > 3
           ORDER BY
                 d.PLANT_CD
               , d.SO_NO
               , d.LINE_NO"""),
      ex(BIZ_PPM, "협력사 등급표 (이번 · 전 기간 나란히, 등급 변동)", "협력사 한 줄에 이번 3개월과 전 3개월의 로트 수 · PPM · 첫 검사 합격률 · 등급, 그리고 등급이 올랐는지 내렸는지.",
          """
          -- [기준]
          -- 1. 대상 로트: 샘플(LOT_TYPE = 'SAMPLE')을 뺀 입고 로트. 이번 기간 = 기준월(:baseYm, 'YYYY-MM', 비우면 이번 달) 포함 최근 3개월,
          --    전 기간 = 그 앞 3개월(입고일 RCV_DT 기준).
          -- 2. 불량 수량은 첫 검사(INSP_SEQ 가장 작은 것)의 DEFECT_QTY. 재검사로 지우지 않는다.
          --    로트 합격은 마지막 검사 결과. 검사가 하나도 없는 로트는 미검사로 따로 세고 PPM 에서 뺀다.
          -- 3. PPM = 불량 수량 합 ÷ 입고 수량 합 × 1,000,000. 첫 검사 합격률 = 첫 검사 PASS 로트 ÷ 검사 로트.
          -- 4. 등급: 검사 로트 5개 미만 N/A / PPM 100 이하 A / 500 이하 B / 2,000 이하 C / 그 밖 D.
          -- 5. 등급 변동: 전 기간 등급 → 이번 기간 등급.
          WITH INSP_RN AS (
              SELECT
                     s.LOT_NO
                   , s.RESULT_CD
                   , s.DEFECT_QTY
                   , ROW_NUMBER() OVER (PARTITION BY s.LOT_NO ORDER BY s.INSP_SEQ) AS RN_FIRST
                   , ROW_NUMBER() OVER (PARTITION BY s.LOT_NO ORDER BY s.INSP_SEQ DESC) AS RN_LAST
                FROM RCV_INSP s
          ), LOT_INSP AS (
              SELECT
                     r.LOT_NO
                   , MAX(CASE WHEN r.RN_FIRST = 1 THEN r.DEFECT_QTY END) AS FIRST_DEFECT_QTY
                   , MAX(CASE WHEN r.RN_FIRST = 1 THEN r.RESULT_CD END) AS FIRST_RESULT
                   , MAX(CASE WHEN r.RN_LAST = 1 THEN r.RESULT_CD END) AS LAST_RESULT
                FROM INSP_RN r
               GROUP BY
                     r.LOT_NO
          ), LOTS AS (
              SELECT
                     l.SUPPLIER_ID
                   , l.PART_NO
                   , l.LOT_NO
                   , l.RCV_DT
                   , l.RCV_QTY
                   , CASE WHEN l.RCV_DT >= ADD_MONTHS(TO_DATE(COALESCE(:baseYm, TO_CHAR(SYSDATE, 'YYYY-MM')), 'YYYY-MM'), -2) THEN 'CUR' ELSE 'PREV' END AS PERIOD
                   , i.FIRST_DEFECT_QTY
                   , i.FIRST_RESULT
                   , i.LAST_RESULT
                FROM RCV_LOT l
               , LOT_INSP i
               WHERE l.LOT_TYPE <> 'SAMPLE'
                 AND l.RCV_DT >= ADD_MONTHS(TO_DATE(COALESCE(:baseYm, TO_CHAR(SYSDATE, 'YYYY-MM')), 'YYYY-MM'), -5)
                 AND l.RCV_DT < ADD_MONTHS(TO_DATE(COALESCE(:baseYm, TO_CHAR(SYSDATE, 'YYYY-MM')), 'YYYY-MM'), 1)
                 AND l.LOT_NO = i.LOT_NO(+)
          ), SUPP AS (
              SELECT
                     t.SUPPLIER_ID
                   , t.PERIOD
                   , SUM(CASE WHEN t.LAST_RESULT IS NOT NULL THEN 1 ELSE 0 END) AS LOT_CNT
                   , SUM(CASE WHEN t.LAST_RESULT IS NULL THEN 1 ELSE 0 END) AS UNINSPECTED_CNT
                   , SUM(CASE WHEN t.LAST_RESULT IS NOT NULL THEN t.RCV_QTY ELSE 0 END) AS RCV_QTY
                   , COALESCE(SUM(t.FIRST_DEFECT_QTY), 0) AS DEFECT_QTY
                   , SUM(CASE WHEN t.FIRST_RESULT = 'PASS' THEN 1 ELSE 0 END) AS FIRST_PASS_CNT
                   , SUM(CASE WHEN t.LAST_RESULT = 'FAIL' THEN 1 ELSE 0 END) AS FAIL_LOT_CNT
                FROM LOTS t
               GROUP BY
                     t.SUPPLIER_ID
                   , t.PERIOD
          ), GRADED AS (
              SELECT
                     g.SUPPLIER_ID
                   , g.PERIOD
                   , g.LOT_CNT
                   , g.UNINSPECTED_CNT
                   , g.RCV_QTY
                   , g.DEFECT_QTY
                   , g.FAIL_LOT_CNT
                   , ROUND(1000000.0 * g.DEFECT_QTY / NULLIF(g.RCV_QTY, 0), 0) AS PPM
                   , ROUND(100.0 * g.FIRST_PASS_CNT / NULLIF(g.LOT_CNT, 0), 1) AS FIRST_PASS_PCT
                   , CASE
                          WHEN g.LOT_CNT < 5 THEN 'N/A'
                          WHEN 1000000.0 * g.DEFECT_QTY / g.RCV_QTY <= 100 THEN 'A'
                          WHEN 1000000.0 * g.DEFECT_QTY / g.RCV_QTY <= 500 THEN 'B'
                          WHEN 1000000.0 * g.DEFECT_QTY / g.RCV_QTY <= 2000 THEN 'C'
                          ELSE 'D'
                     END AS GRADE
                FROM SUPP g
          )
          SELECT
                 g.SUPPLIER_ID
               , MAX(CASE WHEN g.PERIOD = 'CUR' THEN g.LOT_CNT END) AS CUR_LOT_CNT
               , MAX(CASE WHEN g.PERIOD = 'CUR' THEN g.PPM END) AS CUR_PPM
               , MAX(CASE WHEN g.PERIOD = 'CUR' THEN g.FIRST_PASS_PCT END) AS CUR_FIRST_PASS_PCT
               , MAX(CASE WHEN g.PERIOD = 'CUR' THEN g.GRADE END) AS CUR_GRADE
               , MAX(CASE WHEN g.PERIOD = 'PREV' THEN g.PPM END) AS PREV_PPM
               , MAX(CASE WHEN g.PERIOD = 'PREV' THEN g.GRADE END) AS PREV_GRADE
               , CASE
                      WHEN MAX(CASE WHEN g.PERIOD = 'CUR' THEN g.GRADE END) IS NULL
                        OR MAX(CASE WHEN g.PERIOD = 'PREV' THEN g.GRADE END) IS NULL
                        OR MAX(CASE WHEN g.PERIOD = 'CUR' THEN g.GRADE END) = 'N/A'
                        OR MAX(CASE WHEN g.PERIOD = 'PREV' THEN g.GRADE END) = 'N/A' THEN '-'
                      WHEN MAX(CASE WHEN g.PERIOD = 'CUR' THEN g.GRADE END) < MAX(CASE WHEN g.PERIOD = 'PREV' THEN g.GRADE END) THEN '올라감'
                      WHEN MAX(CASE WHEN g.PERIOD = 'CUR' THEN g.GRADE END) > MAX(CASE WHEN g.PERIOD = 'PREV' THEN g.GRADE END) THEN '내려감'
                      ELSE '같음'
                 END AS GRADE_MOVE
               , MAX(CASE WHEN g.PERIOD = 'CUR' THEN g.UNINSPECTED_CNT END) AS CUR_UNINSPECTED_CNT
            FROM GRADED g
           GROUP BY
                 g.SUPPLIER_ID
           ORDER BY
                 g.SUPPLIER_ID""",
          """
          -- [기준]
          -- 1. 대상 로트: 샘플(LOT_TYPE = 'SAMPLE')을 뺀 입고 로트. 이번 기간 = 기준월(:baseYm, 'YYYY-MM', 비우면 이번 달) 포함 최근 3개월,
          --    전 기간 = 그 앞 3개월(입고일 RCV_DT 기준).
          -- 2. 불량 수량은 첫 검사(INSP_SEQ 가장 작은 것)의 DEFECT_QTY. 재검사로 지우지 않는다.
          --    로트 합격은 마지막 검사 결과. 검사가 하나도 없는 로트는 미검사로 따로 세고 PPM 에서 뺀다.
          -- 3. PPM = 불량 수량 합 ÷ 입고 수량 합 × 1,000,000. 첫 검사 합격률 = 첫 검사 PASS 로트 ÷ 검사 로트.
          -- 4. 등급: 검사 로트 5개 미만 N/A / PPM 100 이하 A / 500 이하 B / 2,000 이하 C / 그 밖 D.
          -- 5. 등급 변동: 전 기간 등급 → 이번 기간 등급.
          WITH INSP_RN AS (
              SELECT
                     s.LOT_NO
                   , s.RESULT_CD
                   , s.DEFECT_QTY
                   , ROW_NUMBER() OVER (PARTITION BY s.LOT_NO ORDER BY s.INSP_SEQ) AS RN_FIRST
                   , ROW_NUMBER() OVER (PARTITION BY s.LOT_NO ORDER BY s.INSP_SEQ DESC) AS RN_LAST
                FROM RCV_INSP s
          ), LOT_INSP AS (
              SELECT
                     r.LOT_NO
                   , MAX(CASE WHEN r.RN_FIRST = 1 THEN r.DEFECT_QTY END) AS FIRST_DEFECT_QTY
                   , MAX(CASE WHEN r.RN_FIRST = 1 THEN r.RESULT_CD END) AS FIRST_RESULT
                   , MAX(CASE WHEN r.RN_LAST = 1 THEN r.RESULT_CD END) AS LAST_RESULT
                FROM INSP_RN r
               GROUP BY
                     r.LOT_NO
          ), LOTS AS (
              SELECT
                     l.SUPPLIER_ID
                   , l.PART_NO
                   , l.LOT_NO
                   , l.RCV_DT
                   , l.RCV_QTY
                   , CASE WHEN l.RCV_DT >= CAST(TO_DATE(COALESCE(:baseYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')), 'YYYY-MM') + INTERVAL '-2 month' AS DATE) THEN 'CUR' ELSE 'PREV' END AS PERIOD
                   , i.FIRST_DEFECT_QTY
                   , i.FIRST_RESULT
                   , i.LAST_RESULT
                FROM RCV_LOT l
            LEFT JOIN LOT_INSP i
              ON l.LOT_NO = i.LOT_NO
               WHERE l.LOT_TYPE <> 'SAMPLE'
                 AND l.RCV_DT >= CAST(TO_DATE(COALESCE(:baseYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')), 'YYYY-MM') + INTERVAL '-5 month' AS DATE)
                 AND l.RCV_DT < CAST(TO_DATE(COALESCE(:baseYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')), 'YYYY-MM') + INTERVAL '1 month' AS DATE)
          ), SUPP AS (
              SELECT
                     t.SUPPLIER_ID
                   , t.PERIOD
                   , SUM(CASE WHEN t.LAST_RESULT IS NOT NULL THEN 1 ELSE 0 END) AS LOT_CNT
                   , SUM(CASE WHEN t.LAST_RESULT IS NULL THEN 1 ELSE 0 END) AS UNINSPECTED_CNT
                   , SUM(CASE WHEN t.LAST_RESULT IS NOT NULL THEN t.RCV_QTY ELSE 0 END) AS RCV_QTY
                   , COALESCE(SUM(t.FIRST_DEFECT_QTY), 0) AS DEFECT_QTY
                   , SUM(CASE WHEN t.FIRST_RESULT = 'PASS' THEN 1 ELSE 0 END) AS FIRST_PASS_CNT
                   , SUM(CASE WHEN t.LAST_RESULT = 'FAIL' THEN 1 ELSE 0 END) AS FAIL_LOT_CNT
                FROM LOTS t
               GROUP BY
                     t.SUPPLIER_ID
                   , t.PERIOD
          ), GRADED AS (
              SELECT
                     g.SUPPLIER_ID
                   , g.PERIOD
                   , g.LOT_CNT
                   , g.UNINSPECTED_CNT
                   , g.RCV_QTY
                   , g.DEFECT_QTY
                   , g.FAIL_LOT_CNT
                   , ROUND(1000000.0 * g.DEFECT_QTY / NULLIF(g.RCV_QTY, 0), 0) AS PPM
                   , ROUND(100.0 * g.FIRST_PASS_CNT / NULLIF(g.LOT_CNT, 0), 1) AS FIRST_PASS_PCT
                   , CASE
                          WHEN g.LOT_CNT < 5 THEN 'N/A'
                          WHEN 1000000.0 * g.DEFECT_QTY / g.RCV_QTY <= 100 THEN 'A'
                          WHEN 1000000.0 * g.DEFECT_QTY / g.RCV_QTY <= 500 THEN 'B'
                          WHEN 1000000.0 * g.DEFECT_QTY / g.RCV_QTY <= 2000 THEN 'C'
                          ELSE 'D'
                     END AS GRADE
                FROM SUPP g
          )
          SELECT
                 g.SUPPLIER_ID
               , MAX(CASE WHEN g.PERIOD = 'CUR' THEN g.LOT_CNT END) AS CUR_LOT_CNT
               , MAX(CASE WHEN g.PERIOD = 'CUR' THEN g.PPM END) AS CUR_PPM
               , MAX(CASE WHEN g.PERIOD = 'CUR' THEN g.FIRST_PASS_PCT END) AS CUR_FIRST_PASS_PCT
               , MAX(CASE WHEN g.PERIOD = 'CUR' THEN g.GRADE END) AS CUR_GRADE
               , MAX(CASE WHEN g.PERIOD = 'PREV' THEN g.PPM END) AS PREV_PPM
               , MAX(CASE WHEN g.PERIOD = 'PREV' THEN g.GRADE END) AS PREV_GRADE
               , CASE
                      WHEN MAX(CASE WHEN g.PERIOD = 'CUR' THEN g.GRADE END) IS NULL
                        OR MAX(CASE WHEN g.PERIOD = 'PREV' THEN g.GRADE END) IS NULL
                        OR MAX(CASE WHEN g.PERIOD = 'CUR' THEN g.GRADE END) = 'N/A'
                        OR MAX(CASE WHEN g.PERIOD = 'PREV' THEN g.GRADE END) = 'N/A' THEN '-'
                      WHEN MAX(CASE WHEN g.PERIOD = 'CUR' THEN g.GRADE END) < MAX(CASE WHEN g.PERIOD = 'PREV' THEN g.GRADE END) THEN '올라감'
                      WHEN MAX(CASE WHEN g.PERIOD = 'CUR' THEN g.GRADE END) > MAX(CASE WHEN g.PERIOD = 'PREV' THEN g.GRADE END) THEN '내려감'
                      ELSE '같음'
                 END AS GRADE_MOVE
               , MAX(CASE WHEN g.PERIOD = 'CUR' THEN g.UNINSPECTED_CNT END) AS CUR_UNINSPECTED_CNT
            FROM GRADED g
           GROUP BY
                 g.SUPPLIER_ID
           ORDER BY
                 g.SUPPLIER_ID"""),
      ex(BIZ_PPM, "등급별 협력사 수 (도넛, 이번 기간)", "이번 3개월 등급마다 협력사 수와 비율. 로트가 모자란 협력사는 N/A 로 따로 셉니다.",
          """
          -- [기준]
          -- 1. 대상 로트: 샘플(LOT_TYPE = 'SAMPLE')을 뺀 입고 로트. 이번 기간 = 기준월(:baseYm, 'YYYY-MM', 비우면 이번 달) 포함 최근 3개월,
          --    전 기간 = 그 앞 3개월(입고일 RCV_DT 기준).
          -- 2. 불량 수량은 첫 검사(INSP_SEQ 가장 작은 것)의 DEFECT_QTY. 재검사로 지우지 않는다.
          --    로트 합격은 마지막 검사 결과. 검사가 하나도 없는 로트는 미검사로 따로 세고 PPM 에서 뺀다.
          -- 3. PPM = 불량 수량 합 ÷ 입고 수량 합 × 1,000,000. 첫 검사 합격률 = 첫 검사 PASS 로트 ÷ 검사 로트.
          -- 4. 등급: 검사 로트 5개 미만 N/A / PPM 100 이하 A / 500 이하 B / 2,000 이하 C / 그 밖 D.
          -- 5. 등급 변동: 전 기간 등급 → 이번 기간 등급.
          WITH INSP_RN AS (
              SELECT
                     s.LOT_NO
                   , s.RESULT_CD
                   , s.DEFECT_QTY
                   , ROW_NUMBER() OVER (PARTITION BY s.LOT_NO ORDER BY s.INSP_SEQ) AS RN_FIRST
                   , ROW_NUMBER() OVER (PARTITION BY s.LOT_NO ORDER BY s.INSP_SEQ DESC) AS RN_LAST
                FROM RCV_INSP s
          ), LOT_INSP AS (
              SELECT
                     r.LOT_NO
                   , MAX(CASE WHEN r.RN_FIRST = 1 THEN r.DEFECT_QTY END) AS FIRST_DEFECT_QTY
                   , MAX(CASE WHEN r.RN_FIRST = 1 THEN r.RESULT_CD END) AS FIRST_RESULT
                   , MAX(CASE WHEN r.RN_LAST = 1 THEN r.RESULT_CD END) AS LAST_RESULT
                FROM INSP_RN r
               GROUP BY
                     r.LOT_NO
          ), LOTS AS (
              SELECT
                     l.SUPPLIER_ID
                   , l.PART_NO
                   , l.LOT_NO
                   , l.RCV_DT
                   , l.RCV_QTY
                   , CASE WHEN l.RCV_DT >= ADD_MONTHS(TO_DATE(COALESCE(:baseYm, TO_CHAR(SYSDATE, 'YYYY-MM')), 'YYYY-MM'), -2) THEN 'CUR' ELSE 'PREV' END AS PERIOD
                   , i.FIRST_DEFECT_QTY
                   , i.FIRST_RESULT
                   , i.LAST_RESULT
                FROM RCV_LOT l
               , LOT_INSP i
               WHERE l.LOT_TYPE <> 'SAMPLE'
                 AND l.RCV_DT >= ADD_MONTHS(TO_DATE(COALESCE(:baseYm, TO_CHAR(SYSDATE, 'YYYY-MM')), 'YYYY-MM'), -5)
                 AND l.RCV_DT < ADD_MONTHS(TO_DATE(COALESCE(:baseYm, TO_CHAR(SYSDATE, 'YYYY-MM')), 'YYYY-MM'), 1)
                 AND l.LOT_NO = i.LOT_NO(+)
          ), SUPP AS (
              SELECT
                     t.SUPPLIER_ID
                   , t.PERIOD
                   , SUM(CASE WHEN t.LAST_RESULT IS NOT NULL THEN 1 ELSE 0 END) AS LOT_CNT
                   , SUM(CASE WHEN t.LAST_RESULT IS NULL THEN 1 ELSE 0 END) AS UNINSPECTED_CNT
                   , SUM(CASE WHEN t.LAST_RESULT IS NOT NULL THEN t.RCV_QTY ELSE 0 END) AS RCV_QTY
                   , COALESCE(SUM(t.FIRST_DEFECT_QTY), 0) AS DEFECT_QTY
                   , SUM(CASE WHEN t.FIRST_RESULT = 'PASS' THEN 1 ELSE 0 END) AS FIRST_PASS_CNT
                   , SUM(CASE WHEN t.LAST_RESULT = 'FAIL' THEN 1 ELSE 0 END) AS FAIL_LOT_CNT
                FROM LOTS t
               GROUP BY
                     t.SUPPLIER_ID
                   , t.PERIOD
          ), GRADED AS (
              SELECT
                     g.SUPPLIER_ID
                   , g.PERIOD
                   , g.LOT_CNT
                   , g.UNINSPECTED_CNT
                   , g.RCV_QTY
                   , g.DEFECT_QTY
                   , g.FAIL_LOT_CNT
                   , ROUND(1000000.0 * g.DEFECT_QTY / NULLIF(g.RCV_QTY, 0), 0) AS PPM
                   , ROUND(100.0 * g.FIRST_PASS_CNT / NULLIF(g.LOT_CNT, 0), 1) AS FIRST_PASS_PCT
                   , CASE
                          WHEN g.LOT_CNT < 5 THEN 'N/A'
                          WHEN 1000000.0 * g.DEFECT_QTY / g.RCV_QTY <= 100 THEN 'A'
                          WHEN 1000000.0 * g.DEFECT_QTY / g.RCV_QTY <= 500 THEN 'B'
                          WHEN 1000000.0 * g.DEFECT_QTY / g.RCV_QTY <= 2000 THEN 'C'
                          ELSE 'D'
                     END AS GRADE
                FROM SUPP g
          )
          SELECT
                 g.GRADE
               , COUNT(*) AS SUPPLIER_CNT
               , ROUND(100.0 * COUNT(*) / SUM(COUNT(*)) OVER (), 1) AS PCT
               , SUM(g.RCV_QTY) AS RCV_QTY
               , SUM(g.DEFECT_QTY) AS DEFECT_QTY
            FROM GRADED g
           WHERE g.PERIOD = 'CUR'
           GROUP BY
                 g.GRADE
           ORDER BY
                 g.GRADE""",
          """
          -- [기준]
          -- 1. 대상 로트: 샘플(LOT_TYPE = 'SAMPLE')을 뺀 입고 로트. 이번 기간 = 기준월(:baseYm, 'YYYY-MM', 비우면 이번 달) 포함 최근 3개월,
          --    전 기간 = 그 앞 3개월(입고일 RCV_DT 기준).
          -- 2. 불량 수량은 첫 검사(INSP_SEQ 가장 작은 것)의 DEFECT_QTY. 재검사로 지우지 않는다.
          --    로트 합격은 마지막 검사 결과. 검사가 하나도 없는 로트는 미검사로 따로 세고 PPM 에서 뺀다.
          -- 3. PPM = 불량 수량 합 ÷ 입고 수량 합 × 1,000,000. 첫 검사 합격률 = 첫 검사 PASS 로트 ÷ 검사 로트.
          -- 4. 등급: 검사 로트 5개 미만 N/A / PPM 100 이하 A / 500 이하 B / 2,000 이하 C / 그 밖 D.
          -- 5. 등급 변동: 전 기간 등급 → 이번 기간 등급.
          WITH INSP_RN AS (
              SELECT
                     s.LOT_NO
                   , s.RESULT_CD
                   , s.DEFECT_QTY
                   , ROW_NUMBER() OVER (PARTITION BY s.LOT_NO ORDER BY s.INSP_SEQ) AS RN_FIRST
                   , ROW_NUMBER() OVER (PARTITION BY s.LOT_NO ORDER BY s.INSP_SEQ DESC) AS RN_LAST
                FROM RCV_INSP s
          ), LOT_INSP AS (
              SELECT
                     r.LOT_NO
                   , MAX(CASE WHEN r.RN_FIRST = 1 THEN r.DEFECT_QTY END) AS FIRST_DEFECT_QTY
                   , MAX(CASE WHEN r.RN_FIRST = 1 THEN r.RESULT_CD END) AS FIRST_RESULT
                   , MAX(CASE WHEN r.RN_LAST = 1 THEN r.RESULT_CD END) AS LAST_RESULT
                FROM INSP_RN r
               GROUP BY
                     r.LOT_NO
          ), LOTS AS (
              SELECT
                     l.SUPPLIER_ID
                   , l.PART_NO
                   , l.LOT_NO
                   , l.RCV_DT
                   , l.RCV_QTY
                   , CASE WHEN l.RCV_DT >= CAST(TO_DATE(COALESCE(:baseYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')), 'YYYY-MM') + INTERVAL '-2 month' AS DATE) THEN 'CUR' ELSE 'PREV' END AS PERIOD
                   , i.FIRST_DEFECT_QTY
                   , i.FIRST_RESULT
                   , i.LAST_RESULT
                FROM RCV_LOT l
            LEFT JOIN LOT_INSP i
              ON l.LOT_NO = i.LOT_NO
               WHERE l.LOT_TYPE <> 'SAMPLE'
                 AND l.RCV_DT >= CAST(TO_DATE(COALESCE(:baseYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')), 'YYYY-MM') + INTERVAL '-5 month' AS DATE)
                 AND l.RCV_DT < CAST(TO_DATE(COALESCE(:baseYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')), 'YYYY-MM') + INTERVAL '1 month' AS DATE)
          ), SUPP AS (
              SELECT
                     t.SUPPLIER_ID
                   , t.PERIOD
                   , SUM(CASE WHEN t.LAST_RESULT IS NOT NULL THEN 1 ELSE 0 END) AS LOT_CNT
                   , SUM(CASE WHEN t.LAST_RESULT IS NULL THEN 1 ELSE 0 END) AS UNINSPECTED_CNT
                   , SUM(CASE WHEN t.LAST_RESULT IS NOT NULL THEN t.RCV_QTY ELSE 0 END) AS RCV_QTY
                   , COALESCE(SUM(t.FIRST_DEFECT_QTY), 0) AS DEFECT_QTY
                   , SUM(CASE WHEN t.FIRST_RESULT = 'PASS' THEN 1 ELSE 0 END) AS FIRST_PASS_CNT
                   , SUM(CASE WHEN t.LAST_RESULT = 'FAIL' THEN 1 ELSE 0 END) AS FAIL_LOT_CNT
                FROM LOTS t
               GROUP BY
                     t.SUPPLIER_ID
                   , t.PERIOD
          ), GRADED AS (
              SELECT
                     g.SUPPLIER_ID
                   , g.PERIOD
                   , g.LOT_CNT
                   , g.UNINSPECTED_CNT
                   , g.RCV_QTY
                   , g.DEFECT_QTY
                   , g.FAIL_LOT_CNT
                   , ROUND(1000000.0 * g.DEFECT_QTY / NULLIF(g.RCV_QTY, 0), 0) AS PPM
                   , ROUND(100.0 * g.FIRST_PASS_CNT / NULLIF(g.LOT_CNT, 0), 1) AS FIRST_PASS_PCT
                   , CASE
                          WHEN g.LOT_CNT < 5 THEN 'N/A'
                          WHEN 1000000.0 * g.DEFECT_QTY / g.RCV_QTY <= 100 THEN 'A'
                          WHEN 1000000.0 * g.DEFECT_QTY / g.RCV_QTY <= 500 THEN 'B'
                          WHEN 1000000.0 * g.DEFECT_QTY / g.RCV_QTY <= 2000 THEN 'C'
                          ELSE 'D'
                     END AS GRADE
                FROM SUPP g
          )
          SELECT
                 g.GRADE
               , COUNT(*) AS SUPPLIER_CNT
               , ROUND(100.0 * COUNT(*) / SUM(COUNT(*)) OVER (), 1) AS PCT
               , SUM(g.RCV_QTY) AS RCV_QTY
               , SUM(g.DEFECT_QTY) AS DEFECT_QTY
            FROM GRADED g
           WHERE g.PERIOD = 'CUR'
           GROUP BY
                 g.GRADE
           ORDER BY
                 g.GRADE"""),
      ex(BIZ_PPM, "로트 상세 (협력사 숫자를 누르면 뜨는 팝업)", "등급표의 숫자를 누르면 :supplierId · :period(CUR · PREV)를 넘겨 같은 기준의 로트를 봅니다. 불량 수량은 첫 검사, 판정은 마지막 검사입니다.",
          """
          -- [기준]
          -- 1. 대상 로트: 샘플(LOT_TYPE = 'SAMPLE')을 뺀 입고 로트. 이번 기간 = 기준월(:baseYm, 'YYYY-MM', 비우면 이번 달) 포함 최근 3개월,
          --    전 기간 = 그 앞 3개월(입고일 RCV_DT 기준).
          -- 2. 불량 수량은 첫 검사(INSP_SEQ 가장 작은 것)의 DEFECT_QTY. 재검사로 지우지 않는다.
          --    로트 합격은 마지막 검사 결과. 검사가 하나도 없는 로트는 미검사로 따로 세고 PPM 에서 뺀다.
          -- 3. PPM = 불량 수량 합 ÷ 입고 수량 합 × 1,000,000. 첫 검사 합격률 = 첫 검사 PASS 로트 ÷ 검사 로트.
          -- 4. 등급: 검사 로트 5개 미만 N/A / PPM 100 이하 A / 500 이하 B / 2,000 이하 C / 그 밖 D.
          -- 5. 등급 변동: 전 기간 등급 → 이번 기간 등급.
          WITH INSP_RN AS (
              SELECT
                     s.LOT_NO
                   , s.RESULT_CD
                   , s.DEFECT_QTY
                   , ROW_NUMBER() OVER (PARTITION BY s.LOT_NO ORDER BY s.INSP_SEQ) AS RN_FIRST
                   , ROW_NUMBER() OVER (PARTITION BY s.LOT_NO ORDER BY s.INSP_SEQ DESC) AS RN_LAST
                FROM RCV_INSP s
          ), LOT_INSP AS (
              SELECT
                     r.LOT_NO
                   , MAX(CASE WHEN r.RN_FIRST = 1 THEN r.DEFECT_QTY END) AS FIRST_DEFECT_QTY
                   , MAX(CASE WHEN r.RN_FIRST = 1 THEN r.RESULT_CD END) AS FIRST_RESULT
                   , MAX(CASE WHEN r.RN_LAST = 1 THEN r.RESULT_CD END) AS LAST_RESULT
                FROM INSP_RN r
               GROUP BY
                     r.LOT_NO
          ), LOTS AS (
              SELECT
                     l.SUPPLIER_ID
                   , l.PART_NO
                   , l.LOT_NO
                   , l.RCV_DT
                   , l.RCV_QTY
                   , CASE WHEN l.RCV_DT >= ADD_MONTHS(TO_DATE(COALESCE(:baseYm, TO_CHAR(SYSDATE, 'YYYY-MM')), 'YYYY-MM'), -2) THEN 'CUR' ELSE 'PREV' END AS PERIOD
                   , i.FIRST_DEFECT_QTY
                   , i.FIRST_RESULT
                   , i.LAST_RESULT
                FROM RCV_LOT l
               , LOT_INSP i
               WHERE l.LOT_TYPE <> 'SAMPLE'
                 AND l.RCV_DT >= ADD_MONTHS(TO_DATE(COALESCE(:baseYm, TO_CHAR(SYSDATE, 'YYYY-MM')), 'YYYY-MM'), -5)
                 AND l.RCV_DT < ADD_MONTHS(TO_DATE(COALESCE(:baseYm, TO_CHAR(SYSDATE, 'YYYY-MM')), 'YYYY-MM'), 1)
                 AND l.LOT_NO = i.LOT_NO(+)
          ), SUPP AS (
              SELECT
                     t.SUPPLIER_ID
                   , t.PERIOD
                   , SUM(CASE WHEN t.LAST_RESULT IS NOT NULL THEN 1 ELSE 0 END) AS LOT_CNT
                   , SUM(CASE WHEN t.LAST_RESULT IS NULL THEN 1 ELSE 0 END) AS UNINSPECTED_CNT
                   , SUM(CASE WHEN t.LAST_RESULT IS NOT NULL THEN t.RCV_QTY ELSE 0 END) AS RCV_QTY
                   , COALESCE(SUM(t.FIRST_DEFECT_QTY), 0) AS DEFECT_QTY
                   , SUM(CASE WHEN t.FIRST_RESULT = 'PASS' THEN 1 ELSE 0 END) AS FIRST_PASS_CNT
                   , SUM(CASE WHEN t.LAST_RESULT = 'FAIL' THEN 1 ELSE 0 END) AS FAIL_LOT_CNT
                FROM LOTS t
               GROUP BY
                     t.SUPPLIER_ID
                   , t.PERIOD
          ), GRADED AS (
              SELECT
                     g.SUPPLIER_ID
                   , g.PERIOD
                   , g.LOT_CNT
                   , g.UNINSPECTED_CNT
                   , g.RCV_QTY
                   , g.DEFECT_QTY
                   , g.FAIL_LOT_CNT
                   , ROUND(1000000.0 * g.DEFECT_QTY / NULLIF(g.RCV_QTY, 0), 0) AS PPM
                   , ROUND(100.0 * g.FIRST_PASS_CNT / NULLIF(g.LOT_CNT, 0), 1) AS FIRST_PASS_PCT
                   , CASE
                          WHEN g.LOT_CNT < 5 THEN 'N/A'
                          WHEN 1000000.0 * g.DEFECT_QTY / g.RCV_QTY <= 100 THEN 'A'
                          WHEN 1000000.0 * g.DEFECT_QTY / g.RCV_QTY <= 500 THEN 'B'
                          WHEN 1000000.0 * g.DEFECT_QTY / g.RCV_QTY <= 2000 THEN 'C'
                          ELSE 'D'
                     END AS GRADE
                FROM SUPP g
          )
          SELECT
                 t.SUPPLIER_ID
               , t.PERIOD
               , t.LOT_NO
               , t.PART_NO
               , t.RCV_DT
               , t.RCV_QTY
               , t.FIRST_DEFECT_QTY
               , t.FIRST_RESULT
               , COALESCE(t.LAST_RESULT, '미검사') AS LAST_RESULT
            FROM LOTS t
           WHERE (:supplierId IS NULL OR t.SUPPLIER_ID = :supplierId)
             AND (:period IS NULL OR t.PERIOD = :period)
           ORDER BY
                 t.SUPPLIER_ID
               , t.RCV_DT
               , t.LOT_NO""",
          """
          -- [기준]
          -- 1. 대상 로트: 샘플(LOT_TYPE = 'SAMPLE')을 뺀 입고 로트. 이번 기간 = 기준월(:baseYm, 'YYYY-MM', 비우면 이번 달) 포함 최근 3개월,
          --    전 기간 = 그 앞 3개월(입고일 RCV_DT 기준).
          -- 2. 불량 수량은 첫 검사(INSP_SEQ 가장 작은 것)의 DEFECT_QTY. 재검사로 지우지 않는다.
          --    로트 합격은 마지막 검사 결과. 검사가 하나도 없는 로트는 미검사로 따로 세고 PPM 에서 뺀다.
          -- 3. PPM = 불량 수량 합 ÷ 입고 수량 합 × 1,000,000. 첫 검사 합격률 = 첫 검사 PASS 로트 ÷ 검사 로트.
          -- 4. 등급: 검사 로트 5개 미만 N/A / PPM 100 이하 A / 500 이하 B / 2,000 이하 C / 그 밖 D.
          -- 5. 등급 변동: 전 기간 등급 → 이번 기간 등급.
          WITH INSP_RN AS (
              SELECT
                     s.LOT_NO
                   , s.RESULT_CD
                   , s.DEFECT_QTY
                   , ROW_NUMBER() OVER (PARTITION BY s.LOT_NO ORDER BY s.INSP_SEQ) AS RN_FIRST
                   , ROW_NUMBER() OVER (PARTITION BY s.LOT_NO ORDER BY s.INSP_SEQ DESC) AS RN_LAST
                FROM RCV_INSP s
          ), LOT_INSP AS (
              SELECT
                     r.LOT_NO
                   , MAX(CASE WHEN r.RN_FIRST = 1 THEN r.DEFECT_QTY END) AS FIRST_DEFECT_QTY
                   , MAX(CASE WHEN r.RN_FIRST = 1 THEN r.RESULT_CD END) AS FIRST_RESULT
                   , MAX(CASE WHEN r.RN_LAST = 1 THEN r.RESULT_CD END) AS LAST_RESULT
                FROM INSP_RN r
               GROUP BY
                     r.LOT_NO
          ), LOTS AS (
              SELECT
                     l.SUPPLIER_ID
                   , l.PART_NO
                   , l.LOT_NO
                   , l.RCV_DT
                   , l.RCV_QTY
                   , CASE WHEN l.RCV_DT >= CAST(TO_DATE(COALESCE(:baseYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')), 'YYYY-MM') + INTERVAL '-2 month' AS DATE) THEN 'CUR' ELSE 'PREV' END AS PERIOD
                   , i.FIRST_DEFECT_QTY
                   , i.FIRST_RESULT
                   , i.LAST_RESULT
                FROM RCV_LOT l
            LEFT JOIN LOT_INSP i
              ON l.LOT_NO = i.LOT_NO
               WHERE l.LOT_TYPE <> 'SAMPLE'
                 AND l.RCV_DT >= CAST(TO_DATE(COALESCE(:baseYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')), 'YYYY-MM') + INTERVAL '-5 month' AS DATE)
                 AND l.RCV_DT < CAST(TO_DATE(COALESCE(:baseYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')), 'YYYY-MM') + INTERVAL '1 month' AS DATE)
          ), SUPP AS (
              SELECT
                     t.SUPPLIER_ID
                   , t.PERIOD
                   , SUM(CASE WHEN t.LAST_RESULT IS NOT NULL THEN 1 ELSE 0 END) AS LOT_CNT
                   , SUM(CASE WHEN t.LAST_RESULT IS NULL THEN 1 ELSE 0 END) AS UNINSPECTED_CNT
                   , SUM(CASE WHEN t.LAST_RESULT IS NOT NULL THEN t.RCV_QTY ELSE 0 END) AS RCV_QTY
                   , COALESCE(SUM(t.FIRST_DEFECT_QTY), 0) AS DEFECT_QTY
                   , SUM(CASE WHEN t.FIRST_RESULT = 'PASS' THEN 1 ELSE 0 END) AS FIRST_PASS_CNT
                   , SUM(CASE WHEN t.LAST_RESULT = 'FAIL' THEN 1 ELSE 0 END) AS FAIL_LOT_CNT
                FROM LOTS t
               GROUP BY
                     t.SUPPLIER_ID
                   , t.PERIOD
          ), GRADED AS (
              SELECT
                     g.SUPPLIER_ID
                   , g.PERIOD
                   , g.LOT_CNT
                   , g.UNINSPECTED_CNT
                   , g.RCV_QTY
                   , g.DEFECT_QTY
                   , g.FAIL_LOT_CNT
                   , ROUND(1000000.0 * g.DEFECT_QTY / NULLIF(g.RCV_QTY, 0), 0) AS PPM
                   , ROUND(100.0 * g.FIRST_PASS_CNT / NULLIF(g.LOT_CNT, 0), 1) AS FIRST_PASS_PCT
                   , CASE
                          WHEN g.LOT_CNT < 5 THEN 'N/A'
                          WHEN 1000000.0 * g.DEFECT_QTY / g.RCV_QTY <= 100 THEN 'A'
                          WHEN 1000000.0 * g.DEFECT_QTY / g.RCV_QTY <= 500 THEN 'B'
                          WHEN 1000000.0 * g.DEFECT_QTY / g.RCV_QTY <= 2000 THEN 'C'
                          ELSE 'D'
                     END AS GRADE
                FROM SUPP g
          )
          SELECT
                 t.SUPPLIER_ID
               , t.PERIOD
               , t.LOT_NO
               , t.PART_NO
               , t.RCV_DT
               , t.RCV_QTY
               , t.FIRST_DEFECT_QTY
               , t.FIRST_RESULT
               , COALESCE(t.LAST_RESULT, '미검사') AS LAST_RESULT
            FROM LOTS t
           WHERE (:supplierId IS NULL OR t.SUPPLIER_ID = :supplierId)
             AND (:period IS NULL OR t.PERIOD = :period)
           ORDER BY
                 t.SUPPLIER_ID
               , t.RCV_DT
               , t.LOT_NO"""),
      ex(BIZ_PPM, "등급 내려간 협력사의 불량 많은 부품 3개", "전 기간보다 등급이 내려간 협력사만 골라, 이번 기간 첫 검사 불량 수량이 많은 부품 3개씩. 시정 요구서를 쓸 때 씁니다.",
          """
          -- [기준]
          -- 1. 대상 로트: 샘플(LOT_TYPE = 'SAMPLE')을 뺀 입고 로트. 이번 기간 = 기준월(:baseYm, 'YYYY-MM', 비우면 이번 달) 포함 최근 3개월,
          --    전 기간 = 그 앞 3개월(입고일 RCV_DT 기준).
          -- 2. 불량 수량은 첫 검사(INSP_SEQ 가장 작은 것)의 DEFECT_QTY. 재검사로 지우지 않는다.
          --    로트 합격은 마지막 검사 결과. 검사가 하나도 없는 로트는 미검사로 따로 세고 PPM 에서 뺀다.
          -- 3. PPM = 불량 수량 합 ÷ 입고 수량 합 × 1,000,000. 첫 검사 합격률 = 첫 검사 PASS 로트 ÷ 검사 로트.
          -- 4. 등급: 검사 로트 5개 미만 N/A / PPM 100 이하 A / 500 이하 B / 2,000 이하 C / 그 밖 D.
          -- 5. 등급 변동: 전 기간 등급 → 이번 기간 등급.
          WITH INSP_RN AS (
              SELECT
                     s.LOT_NO
                   , s.RESULT_CD
                   , s.DEFECT_QTY
                   , ROW_NUMBER() OVER (PARTITION BY s.LOT_NO ORDER BY s.INSP_SEQ) AS RN_FIRST
                   , ROW_NUMBER() OVER (PARTITION BY s.LOT_NO ORDER BY s.INSP_SEQ DESC) AS RN_LAST
                FROM RCV_INSP s
          ), LOT_INSP AS (
              SELECT
                     r.LOT_NO
                   , MAX(CASE WHEN r.RN_FIRST = 1 THEN r.DEFECT_QTY END) AS FIRST_DEFECT_QTY
                   , MAX(CASE WHEN r.RN_FIRST = 1 THEN r.RESULT_CD END) AS FIRST_RESULT
                   , MAX(CASE WHEN r.RN_LAST = 1 THEN r.RESULT_CD END) AS LAST_RESULT
                FROM INSP_RN r
               GROUP BY
                     r.LOT_NO
          ), LOTS AS (
              SELECT
                     l.SUPPLIER_ID
                   , l.PART_NO
                   , l.LOT_NO
                   , l.RCV_DT
                   , l.RCV_QTY
                   , CASE WHEN l.RCV_DT >= ADD_MONTHS(TO_DATE(COALESCE(:baseYm, TO_CHAR(SYSDATE, 'YYYY-MM')), 'YYYY-MM'), -2) THEN 'CUR' ELSE 'PREV' END AS PERIOD
                   , i.FIRST_DEFECT_QTY
                   , i.FIRST_RESULT
                   , i.LAST_RESULT
                FROM RCV_LOT l
               , LOT_INSP i
               WHERE l.LOT_TYPE <> 'SAMPLE'
                 AND l.RCV_DT >= ADD_MONTHS(TO_DATE(COALESCE(:baseYm, TO_CHAR(SYSDATE, 'YYYY-MM')), 'YYYY-MM'), -5)
                 AND l.RCV_DT < ADD_MONTHS(TO_DATE(COALESCE(:baseYm, TO_CHAR(SYSDATE, 'YYYY-MM')), 'YYYY-MM'), 1)
                 AND l.LOT_NO = i.LOT_NO(+)
          ), SUPP AS (
              SELECT
                     t.SUPPLIER_ID
                   , t.PERIOD
                   , SUM(CASE WHEN t.LAST_RESULT IS NOT NULL THEN 1 ELSE 0 END) AS LOT_CNT
                   , SUM(CASE WHEN t.LAST_RESULT IS NULL THEN 1 ELSE 0 END) AS UNINSPECTED_CNT
                   , SUM(CASE WHEN t.LAST_RESULT IS NOT NULL THEN t.RCV_QTY ELSE 0 END) AS RCV_QTY
                   , COALESCE(SUM(t.FIRST_DEFECT_QTY), 0) AS DEFECT_QTY
                   , SUM(CASE WHEN t.FIRST_RESULT = 'PASS' THEN 1 ELSE 0 END) AS FIRST_PASS_CNT
                   , SUM(CASE WHEN t.LAST_RESULT = 'FAIL' THEN 1 ELSE 0 END) AS FAIL_LOT_CNT
                FROM LOTS t
               GROUP BY
                     t.SUPPLIER_ID
                   , t.PERIOD
          ), GRADED AS (
              SELECT
                     g.SUPPLIER_ID
                   , g.PERIOD
                   , g.LOT_CNT
                   , g.UNINSPECTED_CNT
                   , g.RCV_QTY
                   , g.DEFECT_QTY
                   , g.FAIL_LOT_CNT
                   , ROUND(1000000.0 * g.DEFECT_QTY / NULLIF(g.RCV_QTY, 0), 0) AS PPM
                   , ROUND(100.0 * g.FIRST_PASS_CNT / NULLIF(g.LOT_CNT, 0), 1) AS FIRST_PASS_PCT
                   , CASE
                          WHEN g.LOT_CNT < 5 THEN 'N/A'
                          WHEN 1000000.0 * g.DEFECT_QTY / g.RCV_QTY <= 100 THEN 'A'
                          WHEN 1000000.0 * g.DEFECT_QTY / g.RCV_QTY <= 500 THEN 'B'
                          WHEN 1000000.0 * g.DEFECT_QTY / g.RCV_QTY <= 2000 THEN 'C'
                          ELSE 'D'
                     END AS GRADE
                FROM SUPP g
          ), DOWN AS (
              SELECT
                     c.SUPPLIER_ID
                   , p.GRADE AS PREV_GRADE
                   , c.GRADE AS CUR_GRADE
                FROM GRADED c
                   , GRADED p
               WHERE p.SUPPLIER_ID = c.SUPPLIER_ID
                 AND c.PERIOD = 'CUR'
                 AND p.PERIOD = 'PREV'
                 AND c.GRADE <> 'N/A'
                 AND p.GRADE <> 'N/A'
                 AND c.GRADE > p.GRADE
          ), PART_SUM AS (
              SELECT
                     t.SUPPLIER_ID
                   , t.PART_NO
                   , SUM(t.RCV_QTY) AS RCV_QTY
                   , SUM(t.FIRST_DEFECT_QTY) AS DEFECT_QTY
                   , ROW_NUMBER() OVER (PARTITION BY t.SUPPLIER_ID ORDER BY SUM(t.FIRST_DEFECT_QTY) DESC, t.PART_NO) AS RN
                FROM LOTS t
               WHERE t.PERIOD = 'CUR'
                 AND t.LAST_RESULT IS NOT NULL
               GROUP BY
                     t.SUPPLIER_ID
                   , t.PART_NO
          )
          SELECT
                 w.SUPPLIER_ID
               , w.PREV_GRADE
               , w.CUR_GRADE
               , s.RN
               , s.PART_NO
               , s.RCV_QTY
               , s.DEFECT_QTY
               , ROUND(1000000.0 * s.DEFECT_QTY / NULLIF(s.RCV_QTY, 0), 0) AS PART_PPM
            FROM DOWN w
               , PART_SUM s
           WHERE s.SUPPLIER_ID = w.SUPPLIER_ID
             AND s.RN <= 3
             AND s.DEFECT_QTY > 0
           ORDER BY
                 w.SUPPLIER_ID
               , s.RN""",
          """
          -- [기준]
          -- 1. 대상 로트: 샘플(LOT_TYPE = 'SAMPLE')을 뺀 입고 로트. 이번 기간 = 기준월(:baseYm, 'YYYY-MM', 비우면 이번 달) 포함 최근 3개월,
          --    전 기간 = 그 앞 3개월(입고일 RCV_DT 기준).
          -- 2. 불량 수량은 첫 검사(INSP_SEQ 가장 작은 것)의 DEFECT_QTY. 재검사로 지우지 않는다.
          --    로트 합격은 마지막 검사 결과. 검사가 하나도 없는 로트는 미검사로 따로 세고 PPM 에서 뺀다.
          -- 3. PPM = 불량 수량 합 ÷ 입고 수량 합 × 1,000,000. 첫 검사 합격률 = 첫 검사 PASS 로트 ÷ 검사 로트.
          -- 4. 등급: 검사 로트 5개 미만 N/A / PPM 100 이하 A / 500 이하 B / 2,000 이하 C / 그 밖 D.
          -- 5. 등급 변동: 전 기간 등급 → 이번 기간 등급.
          WITH INSP_RN AS (
              SELECT
                     s.LOT_NO
                   , s.RESULT_CD
                   , s.DEFECT_QTY
                   , ROW_NUMBER() OVER (PARTITION BY s.LOT_NO ORDER BY s.INSP_SEQ) AS RN_FIRST
                   , ROW_NUMBER() OVER (PARTITION BY s.LOT_NO ORDER BY s.INSP_SEQ DESC) AS RN_LAST
                FROM RCV_INSP s
          ), LOT_INSP AS (
              SELECT
                     r.LOT_NO
                   , MAX(CASE WHEN r.RN_FIRST = 1 THEN r.DEFECT_QTY END) AS FIRST_DEFECT_QTY
                   , MAX(CASE WHEN r.RN_FIRST = 1 THEN r.RESULT_CD END) AS FIRST_RESULT
                   , MAX(CASE WHEN r.RN_LAST = 1 THEN r.RESULT_CD END) AS LAST_RESULT
                FROM INSP_RN r
               GROUP BY
                     r.LOT_NO
          ), LOTS AS (
              SELECT
                     l.SUPPLIER_ID
                   , l.PART_NO
                   , l.LOT_NO
                   , l.RCV_DT
                   , l.RCV_QTY
                   , CASE WHEN l.RCV_DT >= CAST(TO_DATE(COALESCE(:baseYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')), 'YYYY-MM') + INTERVAL '-2 month' AS DATE) THEN 'CUR' ELSE 'PREV' END AS PERIOD
                   , i.FIRST_DEFECT_QTY
                   , i.FIRST_RESULT
                   , i.LAST_RESULT
                FROM RCV_LOT l
            LEFT JOIN LOT_INSP i
              ON l.LOT_NO = i.LOT_NO
               WHERE l.LOT_TYPE <> 'SAMPLE'
                 AND l.RCV_DT >= CAST(TO_DATE(COALESCE(:baseYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')), 'YYYY-MM') + INTERVAL '-5 month' AS DATE)
                 AND l.RCV_DT < CAST(TO_DATE(COALESCE(:baseYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')), 'YYYY-MM') + INTERVAL '1 month' AS DATE)
          ), SUPP AS (
              SELECT
                     t.SUPPLIER_ID
                   , t.PERIOD
                   , SUM(CASE WHEN t.LAST_RESULT IS NOT NULL THEN 1 ELSE 0 END) AS LOT_CNT
                   , SUM(CASE WHEN t.LAST_RESULT IS NULL THEN 1 ELSE 0 END) AS UNINSPECTED_CNT
                   , SUM(CASE WHEN t.LAST_RESULT IS NOT NULL THEN t.RCV_QTY ELSE 0 END) AS RCV_QTY
                   , COALESCE(SUM(t.FIRST_DEFECT_QTY), 0) AS DEFECT_QTY
                   , SUM(CASE WHEN t.FIRST_RESULT = 'PASS' THEN 1 ELSE 0 END) AS FIRST_PASS_CNT
                   , SUM(CASE WHEN t.LAST_RESULT = 'FAIL' THEN 1 ELSE 0 END) AS FAIL_LOT_CNT
                FROM LOTS t
               GROUP BY
                     t.SUPPLIER_ID
                   , t.PERIOD
          ), GRADED AS (
              SELECT
                     g.SUPPLIER_ID
                   , g.PERIOD
                   , g.LOT_CNT
                   , g.UNINSPECTED_CNT
                   , g.RCV_QTY
                   , g.DEFECT_QTY
                   , g.FAIL_LOT_CNT
                   , ROUND(1000000.0 * g.DEFECT_QTY / NULLIF(g.RCV_QTY, 0), 0) AS PPM
                   , ROUND(100.0 * g.FIRST_PASS_CNT / NULLIF(g.LOT_CNT, 0), 1) AS FIRST_PASS_PCT
                   , CASE
                          WHEN g.LOT_CNT < 5 THEN 'N/A'
                          WHEN 1000000.0 * g.DEFECT_QTY / g.RCV_QTY <= 100 THEN 'A'
                          WHEN 1000000.0 * g.DEFECT_QTY / g.RCV_QTY <= 500 THEN 'B'
                          WHEN 1000000.0 * g.DEFECT_QTY / g.RCV_QTY <= 2000 THEN 'C'
                          ELSE 'D'
                     END AS GRADE
                FROM SUPP g
          ), DOWN AS (
              SELECT
                     c.SUPPLIER_ID
                   , p.GRADE AS PREV_GRADE
                   , c.GRADE AS CUR_GRADE
                FROM GRADED c
                   , GRADED p
               WHERE p.SUPPLIER_ID = c.SUPPLIER_ID
                 AND c.PERIOD = 'CUR'
                 AND p.PERIOD = 'PREV'
                 AND c.GRADE <> 'N/A'
                 AND p.GRADE <> 'N/A'
                 AND c.GRADE > p.GRADE
          ), PART_SUM AS (
              SELECT
                     t.SUPPLIER_ID
                   , t.PART_NO
                   , SUM(t.RCV_QTY) AS RCV_QTY
                   , SUM(t.FIRST_DEFECT_QTY) AS DEFECT_QTY
                   , ROW_NUMBER() OVER (PARTITION BY t.SUPPLIER_ID ORDER BY SUM(t.FIRST_DEFECT_QTY) DESC, t.PART_NO) AS RN
                FROM LOTS t
               WHERE t.PERIOD = 'CUR'
                 AND t.LAST_RESULT IS NOT NULL
               GROUP BY
                     t.SUPPLIER_ID
                   , t.PART_NO
          )
          SELECT
                 w.SUPPLIER_ID
               , w.PREV_GRADE
               , w.CUR_GRADE
               , s.RN
               , s.PART_NO
               , s.RCV_QTY
               , s.DEFECT_QTY
               , ROUND(1000000.0 * s.DEFECT_QTY / NULLIF(s.RCV_QTY, 0), 0) AS PART_PPM
            FROM DOWN w
               , PART_SUM s
           WHERE s.SUPPLIER_ID = w.SUPPLIER_ID
             AND s.RN <= 3
             AND s.DEFECT_QTY > 0
           ORDER BY
                 w.SUPPLIER_ID
               , s.RN"""),
      ex(BIZ_AGING, "남은 재고의 입고 로트별 나이 · 금액 (상세 팝업)", "품목 · 창고마다 남은 재고를 어느 입고분이 채우는지, 나이와 금액. 가로표 숫자를 누르면 :itemNo · :whCd · :bucket 으로 엽니다.",
          """
          -- [기준]
          -- 1. 현재고: STOCK_ONHAND(품목 + 창고)의 QTY.
          -- 2. 선입선출이므로 지금 남은 재고는 가장 최근 입고분이다. 입고(STOCK_RCV)를 최신순으로 쌓아 현재고를 채울 때까지 나눠 준다
          --    (같은 날 입고는 단가 · 수량 순으로 줄을 세워 늘 같은 결과).
          -- 3. 나이 = 기준일(:baseDt) − 입고일. 구간 0~30 · 31~90 · 91~180 · 181~365 · 365일 넘음.
          -- 4. 금액 = 나눠 준 수량 × 그 입고의 단가(UNIT_COST).
          -- 5. 입고 기록이 모자라 못 채운 수량은 '나이 모름'(UNKNOWN), 금액 없음. 입고 기록 정리 대상이다.
          WITH RCV_CUM AS (
              SELECT
                     r.ITEM_NO
                   , r.WH_CD
                   , r.RCV_DT
                   , r.RCV_QTY
                   , r.UNIT_COST
                   , SUM(r.RCV_QTY) OVER (PARTITION BY r.ITEM_NO, r.WH_CD ORDER BY r.RCV_DT DESC, r.UNIT_COST, r.RCV_QTY ROWS UNBOUNDED PRECEDING) AS CUM_QTY
                FROM STOCK_RCV r
          ), RCV_TOT AS (
              SELECT
                     r.ITEM_NO
                   , r.WH_CD
                   , SUM(r.RCV_QTY) AS RCV_QTY
                FROM STOCK_RCV r
               GROUP BY
                     r.ITEM_NO
                   , r.WH_CD
          ), ALLOC AS (
              SELECT
                     o.ITEM_NO
                   , o.WH_CD
                   , c.RCV_DT
                   , c.UNIT_COST
                   , CASE WHEN c.CUM_QTY <= o.QTY THEN c.RCV_QTY ELSE o.QTY - (c.CUM_QTY - c.RCV_QTY) END AS QTY
                FROM STOCK_ONHAND o
                   , RCV_CUM c
               WHERE c.ITEM_NO = o.ITEM_NO
                 AND c.WH_CD = o.WH_CD
                 AND c.CUM_QTY - c.RCV_QTY < o.QTY
               UNION ALL
              SELECT
                     o.ITEM_NO
                   , o.WH_CD
                   , NULL
                   , NULL
                   , o.QTY - COALESCE(t.RCV_QTY, 0)
                FROM STOCK_ONHAND o
               , RCV_TOT t
               WHERE o.QTY > COALESCE(t.RCV_QTY, 0)
                 AND o.ITEM_NO = t.ITEM_NO(+)
                 AND o.WH_CD = t.WH_CD(+)
          ), DETAIL AS (
              SELECT
                     a.ITEM_NO
                   , a.WH_CD
                   , a.RCV_DT
                   , a.QTY
                   , a.UNIT_COST
                   , a.QTY * a.UNIT_COST AS AMT
                   , TRUNC(TO_DATE(:baseDt, 'YYYY-MM-DD') - a.RCV_DT) AS AGE_DAYS
                   , CASE
                          WHEN a.RCV_DT IS NULL THEN 'UNKNOWN'
                          WHEN TRUNC(TO_DATE(:baseDt, 'YYYY-MM-DD') - a.RCV_DT) <= 30 THEN 'D000_030'
                          WHEN TRUNC(TO_DATE(:baseDt, 'YYYY-MM-DD') - a.RCV_DT) <= 90 THEN 'D031_090'
                          WHEN TRUNC(TO_DATE(:baseDt, 'YYYY-MM-DD') - a.RCV_DT) <= 180 THEN 'D091_180'
                          WHEN TRUNC(TO_DATE(:baseDt, 'YYYY-MM-DD') - a.RCV_DT) <= 365 THEN 'D181_365'
                          ELSE 'D366_OVER'
                     END AS AGE_BUCKET
                FROM ALLOC a
          )
          SELECT
                 d.ITEM_NO
               , d.WH_CD
               , d.RCV_DT
               , d.QTY
               , d.UNIT_COST
               , d.AMT
               , d.AGE_DAYS
               , d.AGE_BUCKET
            FROM DETAIL d
           WHERE (:itemNo IS NULL OR d.ITEM_NO = :itemNo)
             AND (:whCd IS NULL OR d.WH_CD = :whCd)
             AND (:bucket IS NULL OR d.AGE_BUCKET = :bucket)
           ORDER BY
                 d.ITEM_NO
               , d.WH_CD
               , d.RCV_DT DESC""",
          """
          -- [기준]
          -- 1. 현재고: STOCK_ONHAND(품목 + 창고)의 QTY.
          -- 2. 선입선출이므로 지금 남은 재고는 가장 최근 입고분이다. 입고(STOCK_RCV)를 최신순으로 쌓아 현재고를 채울 때까지 나눠 준다
          --    (같은 날 입고는 단가 · 수량 순으로 줄을 세워 늘 같은 결과).
          -- 3. 나이 = 기준일(:baseDt) − 입고일. 구간 0~30 · 31~90 · 91~180 · 181~365 · 365일 넘음.
          -- 4. 금액 = 나눠 준 수량 × 그 입고의 단가(UNIT_COST).
          -- 5. 입고 기록이 모자라 못 채운 수량은 '나이 모름'(UNKNOWN), 금액 없음. 입고 기록 정리 대상이다.
          WITH RCV_CUM AS (
              SELECT
                     r.ITEM_NO
                   , r.WH_CD
                   , r.RCV_DT
                   , r.RCV_QTY
                   , r.UNIT_COST
                   , SUM(r.RCV_QTY) OVER (PARTITION BY r.ITEM_NO, r.WH_CD ORDER BY r.RCV_DT DESC, r.UNIT_COST, r.RCV_QTY ROWS UNBOUNDED PRECEDING) AS CUM_QTY
                FROM STOCK_RCV r
          ), RCV_TOT AS (
              SELECT
                     r.ITEM_NO
                   , r.WH_CD
                   , SUM(r.RCV_QTY) AS RCV_QTY
                FROM STOCK_RCV r
               GROUP BY
                     r.ITEM_NO
                   , r.WH_CD
          ), ALLOC AS (
              SELECT
                     o.ITEM_NO
                   , o.WH_CD
                   , c.RCV_DT
                   , c.UNIT_COST
                   , CASE WHEN c.CUM_QTY <= o.QTY THEN c.RCV_QTY ELSE o.QTY - (c.CUM_QTY - c.RCV_QTY) END AS QTY
                FROM STOCK_ONHAND o
                   , RCV_CUM c
               WHERE c.ITEM_NO = o.ITEM_NO
                 AND c.WH_CD = o.WH_CD
                 AND c.CUM_QTY - c.RCV_QTY < o.QTY
               UNION ALL
              SELECT
                     o.ITEM_NO
                   , o.WH_CD
                   , NULL
                   , NULL
                   , o.QTY - COALESCE(t.RCV_QTY, 0)
                FROM STOCK_ONHAND o
            LEFT JOIN RCV_TOT t
              ON o.ITEM_NO = t.ITEM_NO
                   AND o.WH_CD = t.WH_CD
               WHERE o.QTY > COALESCE(t.RCV_QTY, 0)
          ), DETAIL AS (
              SELECT
                     a.ITEM_NO
                   , a.WH_CD
                   , a.RCV_DT
                   , a.QTY
                   , a.UNIT_COST
                   , a.QTY * a.UNIT_COST AS AMT
                   , (TO_DATE(:baseDt, 'YYYY-MM-DD') - a.RCV_DT) AS AGE_DAYS
                   , CASE
                          WHEN a.RCV_DT IS NULL THEN 'UNKNOWN'
                          WHEN (TO_DATE(:baseDt, 'YYYY-MM-DD') - a.RCV_DT) <= 30 THEN 'D000_030'
                          WHEN (TO_DATE(:baseDt, 'YYYY-MM-DD') - a.RCV_DT) <= 90 THEN 'D031_090'
                          WHEN (TO_DATE(:baseDt, 'YYYY-MM-DD') - a.RCV_DT) <= 180 THEN 'D091_180'
                          WHEN (TO_DATE(:baseDt, 'YYYY-MM-DD') - a.RCV_DT) <= 365 THEN 'D181_365'
                          ELSE 'D366_OVER'
                     END AS AGE_BUCKET
                FROM ALLOC a
          )
          SELECT
                 d.ITEM_NO
               , d.WH_CD
               , d.RCV_DT
               , d.QTY
               , d.UNIT_COST
               , d.AMT
               , d.AGE_DAYS
               , d.AGE_BUCKET
            FROM DETAIL d
           WHERE (:itemNo IS NULL OR d.ITEM_NO = :itemNo)
             AND (:whCd IS NULL OR d.WH_CD = :whCd)
             AND (:bucket IS NULL OR d.AGE_BUCKET = :bucket)
           ORDER BY
                 d.ITEM_NO
               , d.WH_CD
               , d.RCV_DT DESC"""),
      ex(BIZ_AGING, "창고별 나이 구간 금액 가로표 (+ 합계 줄)", "창고 한 줄에 나이 구간마다 금액, 나이 모름 수량, 합계. 맨 끝은 전체 합계.",
          """
          -- [기준]
          -- 1. 현재고: STOCK_ONHAND(품목 + 창고)의 QTY.
          -- 2. 선입선출이므로 지금 남은 재고는 가장 최근 입고분이다. 입고(STOCK_RCV)를 최신순으로 쌓아 현재고를 채울 때까지 나눠 준다
          --    (같은 날 입고는 단가 · 수량 순으로 줄을 세워 늘 같은 결과).
          -- 3. 나이 = 기준일(:baseDt) − 입고일. 구간 0~30 · 31~90 · 91~180 · 181~365 · 365일 넘음.
          -- 4. 금액 = 나눠 준 수량 × 그 입고의 단가(UNIT_COST).
          -- 5. 입고 기록이 모자라 못 채운 수량은 '나이 모름'(UNKNOWN), 금액 없음. 입고 기록 정리 대상이다.
          WITH RCV_CUM AS (
              SELECT
                     r.ITEM_NO
                   , r.WH_CD
                   , r.RCV_DT
                   , r.RCV_QTY
                   , r.UNIT_COST
                   , SUM(r.RCV_QTY) OVER (PARTITION BY r.ITEM_NO, r.WH_CD ORDER BY r.RCV_DT DESC, r.UNIT_COST, r.RCV_QTY ROWS UNBOUNDED PRECEDING) AS CUM_QTY
                FROM STOCK_RCV r
          ), RCV_TOT AS (
              SELECT
                     r.ITEM_NO
                   , r.WH_CD
                   , SUM(r.RCV_QTY) AS RCV_QTY
                FROM STOCK_RCV r
               GROUP BY
                     r.ITEM_NO
                   , r.WH_CD
          ), ALLOC AS (
              SELECT
                     o.ITEM_NO
                   , o.WH_CD
                   , c.RCV_DT
                   , c.UNIT_COST
                   , CASE WHEN c.CUM_QTY <= o.QTY THEN c.RCV_QTY ELSE o.QTY - (c.CUM_QTY - c.RCV_QTY) END AS QTY
                FROM STOCK_ONHAND o
                   , RCV_CUM c
               WHERE c.ITEM_NO = o.ITEM_NO
                 AND c.WH_CD = o.WH_CD
                 AND c.CUM_QTY - c.RCV_QTY < o.QTY
               UNION ALL
              SELECT
                     o.ITEM_NO
                   , o.WH_CD
                   , NULL
                   , NULL
                   , o.QTY - COALESCE(t.RCV_QTY, 0)
                FROM STOCK_ONHAND o
               , RCV_TOT t
               WHERE o.QTY > COALESCE(t.RCV_QTY, 0)
                 AND o.ITEM_NO = t.ITEM_NO(+)
                 AND o.WH_CD = t.WH_CD(+)
          ), DETAIL AS (
              SELECT
                     a.ITEM_NO
                   , a.WH_CD
                   , a.RCV_DT
                   , a.QTY
                   , a.UNIT_COST
                   , a.QTY * a.UNIT_COST AS AMT
                   , TRUNC(TO_DATE(:baseDt, 'YYYY-MM-DD') - a.RCV_DT) AS AGE_DAYS
                   , CASE
                          WHEN a.RCV_DT IS NULL THEN 'UNKNOWN'
                          WHEN TRUNC(TO_DATE(:baseDt, 'YYYY-MM-DD') - a.RCV_DT) <= 30 THEN 'D000_030'
                          WHEN TRUNC(TO_DATE(:baseDt, 'YYYY-MM-DD') - a.RCV_DT) <= 90 THEN 'D031_090'
                          WHEN TRUNC(TO_DATE(:baseDt, 'YYYY-MM-DD') - a.RCV_DT) <= 180 THEN 'D091_180'
                          WHEN TRUNC(TO_DATE(:baseDt, 'YYYY-MM-DD') - a.RCV_DT) <= 365 THEN 'D181_365'
                          ELSE 'D366_OVER'
                     END AS AGE_BUCKET
                FROM ALLOC a
          )
          SELECT
                 'ROW' AS ROW_KIND
               , d.WH_CD
               , SUM(CASE WHEN d.AGE_BUCKET = 'D000_030' THEN d.AMT ELSE 0 END) AS AMT_000_030
               , SUM(CASE WHEN d.AGE_BUCKET = 'D031_090' THEN d.AMT ELSE 0 END) AS AMT_031_090
               , SUM(CASE WHEN d.AGE_BUCKET = 'D091_180' THEN d.AMT ELSE 0 END) AS AMT_091_180
               , SUM(CASE WHEN d.AGE_BUCKET = 'D181_365' THEN d.AMT ELSE 0 END) AS AMT_181_365
               , SUM(CASE WHEN d.AGE_BUCKET = 'D366_OVER' THEN d.AMT ELSE 0 END) AS AMT_366_OVER
               , SUM(CASE WHEN d.AGE_BUCKET = 'UNKNOWN' THEN d.QTY ELSE 0 END) AS UNKNOWN_QTY
               , SUM(d.AMT) AS TOTAL_AMT
            FROM DETAIL d
           GROUP BY
                 d.WH_CD
           UNION ALL
          SELECT
                 'SUM'
               , '합계'
               , SUM(CASE WHEN d.AGE_BUCKET = 'D000_030' THEN d.AMT ELSE 0 END) AS AMT_000_030
               , SUM(CASE WHEN d.AGE_BUCKET = 'D031_090' THEN d.AMT ELSE 0 END) AS AMT_031_090
               , SUM(CASE WHEN d.AGE_BUCKET = 'D091_180' THEN d.AMT ELSE 0 END) AS AMT_091_180
               , SUM(CASE WHEN d.AGE_BUCKET = 'D181_365' THEN d.AMT ELSE 0 END) AS AMT_181_365
               , SUM(CASE WHEN d.AGE_BUCKET = 'D366_OVER' THEN d.AMT ELSE 0 END) AS AMT_366_OVER
               , SUM(CASE WHEN d.AGE_BUCKET = 'UNKNOWN' THEN d.QTY ELSE 0 END) AS UNKNOWN_QTY
               , SUM(d.AMT) AS TOTAL_AMT
            FROM DETAIL d
           ORDER BY
                 1 DESC
               , 2""",
          """
          -- [기준]
          -- 1. 현재고: STOCK_ONHAND(품목 + 창고)의 QTY.
          -- 2. 선입선출이므로 지금 남은 재고는 가장 최근 입고분이다. 입고(STOCK_RCV)를 최신순으로 쌓아 현재고를 채울 때까지 나눠 준다
          --    (같은 날 입고는 단가 · 수량 순으로 줄을 세워 늘 같은 결과).
          -- 3. 나이 = 기준일(:baseDt) − 입고일. 구간 0~30 · 31~90 · 91~180 · 181~365 · 365일 넘음.
          -- 4. 금액 = 나눠 준 수량 × 그 입고의 단가(UNIT_COST).
          -- 5. 입고 기록이 모자라 못 채운 수량은 '나이 모름'(UNKNOWN), 금액 없음. 입고 기록 정리 대상이다.
          WITH RCV_CUM AS (
              SELECT
                     r.ITEM_NO
                   , r.WH_CD
                   , r.RCV_DT
                   , r.RCV_QTY
                   , r.UNIT_COST
                   , SUM(r.RCV_QTY) OVER (PARTITION BY r.ITEM_NO, r.WH_CD ORDER BY r.RCV_DT DESC, r.UNIT_COST, r.RCV_QTY ROWS UNBOUNDED PRECEDING) AS CUM_QTY
                FROM STOCK_RCV r
          ), RCV_TOT AS (
              SELECT
                     r.ITEM_NO
                   , r.WH_CD
                   , SUM(r.RCV_QTY) AS RCV_QTY
                FROM STOCK_RCV r
               GROUP BY
                     r.ITEM_NO
                   , r.WH_CD
          ), ALLOC AS (
              SELECT
                     o.ITEM_NO
                   , o.WH_CD
                   , c.RCV_DT
                   , c.UNIT_COST
                   , CASE WHEN c.CUM_QTY <= o.QTY THEN c.RCV_QTY ELSE o.QTY - (c.CUM_QTY - c.RCV_QTY) END AS QTY
                FROM STOCK_ONHAND o
                   , RCV_CUM c
               WHERE c.ITEM_NO = o.ITEM_NO
                 AND c.WH_CD = o.WH_CD
                 AND c.CUM_QTY - c.RCV_QTY < o.QTY
               UNION ALL
              SELECT
                     o.ITEM_NO
                   , o.WH_CD
                   , NULL
                   , NULL
                   , o.QTY - COALESCE(t.RCV_QTY, 0)
                FROM STOCK_ONHAND o
            LEFT JOIN RCV_TOT t
              ON o.ITEM_NO = t.ITEM_NO
                   AND o.WH_CD = t.WH_CD
               WHERE o.QTY > COALESCE(t.RCV_QTY, 0)
          ), DETAIL AS (
              SELECT
                     a.ITEM_NO
                   , a.WH_CD
                   , a.RCV_DT
                   , a.QTY
                   , a.UNIT_COST
                   , a.QTY * a.UNIT_COST AS AMT
                   , (TO_DATE(:baseDt, 'YYYY-MM-DD') - a.RCV_DT) AS AGE_DAYS
                   , CASE
                          WHEN a.RCV_DT IS NULL THEN 'UNKNOWN'
                          WHEN (TO_DATE(:baseDt, 'YYYY-MM-DD') - a.RCV_DT) <= 30 THEN 'D000_030'
                          WHEN (TO_DATE(:baseDt, 'YYYY-MM-DD') - a.RCV_DT) <= 90 THEN 'D031_090'
                          WHEN (TO_DATE(:baseDt, 'YYYY-MM-DD') - a.RCV_DT) <= 180 THEN 'D091_180'
                          WHEN (TO_DATE(:baseDt, 'YYYY-MM-DD') - a.RCV_DT) <= 365 THEN 'D181_365'
                          ELSE 'D366_OVER'
                     END AS AGE_BUCKET
                FROM ALLOC a
          )
          SELECT
                 'ROW' AS ROW_KIND
               , d.WH_CD
               , SUM(CASE WHEN d.AGE_BUCKET = 'D000_030' THEN d.AMT ELSE 0 END) AS AMT_000_030
               , SUM(CASE WHEN d.AGE_BUCKET = 'D031_090' THEN d.AMT ELSE 0 END) AS AMT_031_090
               , SUM(CASE WHEN d.AGE_BUCKET = 'D091_180' THEN d.AMT ELSE 0 END) AS AMT_091_180
               , SUM(CASE WHEN d.AGE_BUCKET = 'D181_365' THEN d.AMT ELSE 0 END) AS AMT_181_365
               , SUM(CASE WHEN d.AGE_BUCKET = 'D366_OVER' THEN d.AMT ELSE 0 END) AS AMT_366_OVER
               , SUM(CASE WHEN d.AGE_BUCKET = 'UNKNOWN' THEN d.QTY ELSE 0 END) AS UNKNOWN_QTY
               , SUM(d.AMT) AS TOTAL_AMT
            FROM DETAIL d
           GROUP BY
                 d.WH_CD
           UNION ALL
          SELECT
                 'SUM'
               , '합계'
               , SUM(CASE WHEN d.AGE_BUCKET = 'D000_030' THEN d.AMT ELSE 0 END) AS AMT_000_030
               , SUM(CASE WHEN d.AGE_BUCKET = 'D031_090' THEN d.AMT ELSE 0 END) AS AMT_031_090
               , SUM(CASE WHEN d.AGE_BUCKET = 'D091_180' THEN d.AMT ELSE 0 END) AS AMT_091_180
               , SUM(CASE WHEN d.AGE_BUCKET = 'D181_365' THEN d.AMT ELSE 0 END) AS AMT_181_365
               , SUM(CASE WHEN d.AGE_BUCKET = 'D366_OVER' THEN d.AMT ELSE 0 END) AS AMT_366_OVER
               , SUM(CASE WHEN d.AGE_BUCKET = 'UNKNOWN' THEN d.QTY ELSE 0 END) AS UNKNOWN_QTY
               , SUM(d.AMT) AS TOTAL_AMT
            FROM DETAIL d
           ORDER BY
                 1 DESC
               , 2"""),
      ex(BIZ_AGING, "장기 재고 비중 높은 품목 20개 (181일 넘은 금액 ÷ 재고 금액)", "나이를 아는 재고 금액 중 181일 넘은 금액의 비중이 큰 품목. 비중이 같으면 장기 금액이 큰 순.",
          """
          -- [기준]
          -- 1. 현재고: STOCK_ONHAND(품목 + 창고)의 QTY.
          -- 2. 선입선출이므로 지금 남은 재고는 가장 최근 입고분이다. 입고(STOCK_RCV)를 최신순으로 쌓아 현재고를 채울 때까지 나눠 준다
          --    (같은 날 입고는 단가 · 수량 순으로 줄을 세워 늘 같은 결과).
          -- 3. 나이 = 기준일(:baseDt) − 입고일. 구간 0~30 · 31~90 · 91~180 · 181~365 · 365일 넘음.
          -- 4. 금액 = 나눠 준 수량 × 그 입고의 단가(UNIT_COST).
          -- 5. 입고 기록이 모자라 못 채운 수량은 '나이 모름'(UNKNOWN), 금액 없음. 입고 기록 정리 대상이다.
          WITH RCV_CUM AS (
              SELECT
                     r.ITEM_NO
                   , r.WH_CD
                   , r.RCV_DT
                   , r.RCV_QTY
                   , r.UNIT_COST
                   , SUM(r.RCV_QTY) OVER (PARTITION BY r.ITEM_NO, r.WH_CD ORDER BY r.RCV_DT DESC, r.UNIT_COST, r.RCV_QTY ROWS UNBOUNDED PRECEDING) AS CUM_QTY
                FROM STOCK_RCV r
          ), RCV_TOT AS (
              SELECT
                     r.ITEM_NO
                   , r.WH_CD
                   , SUM(r.RCV_QTY) AS RCV_QTY
                FROM STOCK_RCV r
               GROUP BY
                     r.ITEM_NO
                   , r.WH_CD
          ), ALLOC AS (
              SELECT
                     o.ITEM_NO
                   , o.WH_CD
                   , c.RCV_DT
                   , c.UNIT_COST
                   , CASE WHEN c.CUM_QTY <= o.QTY THEN c.RCV_QTY ELSE o.QTY - (c.CUM_QTY - c.RCV_QTY) END AS QTY
                FROM STOCK_ONHAND o
                   , RCV_CUM c
               WHERE c.ITEM_NO = o.ITEM_NO
                 AND c.WH_CD = o.WH_CD
                 AND c.CUM_QTY - c.RCV_QTY < o.QTY
               UNION ALL
              SELECT
                     o.ITEM_NO
                   , o.WH_CD
                   , NULL
                   , NULL
                   , o.QTY - COALESCE(t.RCV_QTY, 0)
                FROM STOCK_ONHAND o
               , RCV_TOT t
               WHERE o.QTY > COALESCE(t.RCV_QTY, 0)
                 AND o.ITEM_NO = t.ITEM_NO(+)
                 AND o.WH_CD = t.WH_CD(+)
          ), DETAIL AS (
              SELECT
                     a.ITEM_NO
                   , a.WH_CD
                   , a.RCV_DT
                   , a.QTY
                   , a.UNIT_COST
                   , a.QTY * a.UNIT_COST AS AMT
                   , TRUNC(TO_DATE(:baseDt, 'YYYY-MM-DD') - a.RCV_DT) AS AGE_DAYS
                   , CASE
                          WHEN a.RCV_DT IS NULL THEN 'UNKNOWN'
                          WHEN TRUNC(TO_DATE(:baseDt, 'YYYY-MM-DD') - a.RCV_DT) <= 30 THEN 'D000_030'
                          WHEN TRUNC(TO_DATE(:baseDt, 'YYYY-MM-DD') - a.RCV_DT) <= 90 THEN 'D031_090'
                          WHEN TRUNC(TO_DATE(:baseDt, 'YYYY-MM-DD') - a.RCV_DT) <= 180 THEN 'D091_180'
                          WHEN TRUNC(TO_DATE(:baseDt, 'YYYY-MM-DD') - a.RCV_DT) <= 365 THEN 'D181_365'
                          ELSE 'D366_OVER'
                     END AS AGE_BUCKET
                FROM ALLOC a
          )
          SELECT
                 d.ITEM_NO
               , SUM(d.AMT) AS STOCK_AMT
               , SUM(CASE WHEN d.AGE_BUCKET = 'D181_365' THEN d.AMT ELSE 0 END) + SUM(CASE WHEN d.AGE_BUCKET = 'D366_OVER' THEN d.AMT ELSE 0 END) AS OLD_AMT
               , ROUND(100.0 * (SUM(CASE WHEN d.AGE_BUCKET = 'D181_365' THEN d.AMT ELSE 0 END) + SUM(CASE WHEN d.AGE_BUCKET = 'D366_OVER' THEN d.AMT ELSE 0 END)) / NULLIF(SUM(d.AMT), 0), 1) AS OLD_PCT
               , MAX(d.AGE_DAYS) AS OLDEST_DAYS
            FROM DETAIL d
           WHERE d.AGE_BUCKET <> 'UNKNOWN'
           GROUP BY
                 d.ITEM_NO
          HAVING SUM(CASE WHEN d.AGE_BUCKET = 'D181_365' THEN d.AMT ELSE 0 END) + SUM(CASE WHEN d.AGE_BUCKET = 'D366_OVER' THEN d.AMT ELSE 0 END) > 0
           ORDER BY
                 OLD_PCT DESC
               , OLD_AMT DESC
               , d.ITEM_NO
           FETCH FIRST 20 ROWS ONLY""",
          """
          -- [기준]
          -- 1. 현재고: STOCK_ONHAND(품목 + 창고)의 QTY.
          -- 2. 선입선출이므로 지금 남은 재고는 가장 최근 입고분이다. 입고(STOCK_RCV)를 최신순으로 쌓아 현재고를 채울 때까지 나눠 준다
          --    (같은 날 입고는 단가 · 수량 순으로 줄을 세워 늘 같은 결과).
          -- 3. 나이 = 기준일(:baseDt) − 입고일. 구간 0~30 · 31~90 · 91~180 · 181~365 · 365일 넘음.
          -- 4. 금액 = 나눠 준 수량 × 그 입고의 단가(UNIT_COST).
          -- 5. 입고 기록이 모자라 못 채운 수량은 '나이 모름'(UNKNOWN), 금액 없음. 입고 기록 정리 대상이다.
          WITH RCV_CUM AS (
              SELECT
                     r.ITEM_NO
                   , r.WH_CD
                   , r.RCV_DT
                   , r.RCV_QTY
                   , r.UNIT_COST
                   , SUM(r.RCV_QTY) OVER (PARTITION BY r.ITEM_NO, r.WH_CD ORDER BY r.RCV_DT DESC, r.UNIT_COST, r.RCV_QTY ROWS UNBOUNDED PRECEDING) AS CUM_QTY
                FROM STOCK_RCV r
          ), RCV_TOT AS (
              SELECT
                     r.ITEM_NO
                   , r.WH_CD
                   , SUM(r.RCV_QTY) AS RCV_QTY
                FROM STOCK_RCV r
               GROUP BY
                     r.ITEM_NO
                   , r.WH_CD
          ), ALLOC AS (
              SELECT
                     o.ITEM_NO
                   , o.WH_CD
                   , c.RCV_DT
                   , c.UNIT_COST
                   , CASE WHEN c.CUM_QTY <= o.QTY THEN c.RCV_QTY ELSE o.QTY - (c.CUM_QTY - c.RCV_QTY) END AS QTY
                FROM STOCK_ONHAND o
                   , RCV_CUM c
               WHERE c.ITEM_NO = o.ITEM_NO
                 AND c.WH_CD = o.WH_CD
                 AND c.CUM_QTY - c.RCV_QTY < o.QTY
               UNION ALL
              SELECT
                     o.ITEM_NO
                   , o.WH_CD
                   , NULL
                   , NULL
                   , o.QTY - COALESCE(t.RCV_QTY, 0)
                FROM STOCK_ONHAND o
            LEFT JOIN RCV_TOT t
              ON o.ITEM_NO = t.ITEM_NO
                   AND o.WH_CD = t.WH_CD
               WHERE o.QTY > COALESCE(t.RCV_QTY, 0)
          ), DETAIL AS (
              SELECT
                     a.ITEM_NO
                   , a.WH_CD
                   , a.RCV_DT
                   , a.QTY
                   , a.UNIT_COST
                   , a.QTY * a.UNIT_COST AS AMT
                   , (TO_DATE(:baseDt, 'YYYY-MM-DD') - a.RCV_DT) AS AGE_DAYS
                   , CASE
                          WHEN a.RCV_DT IS NULL THEN 'UNKNOWN'
                          WHEN (TO_DATE(:baseDt, 'YYYY-MM-DD') - a.RCV_DT) <= 30 THEN 'D000_030'
                          WHEN (TO_DATE(:baseDt, 'YYYY-MM-DD') - a.RCV_DT) <= 90 THEN 'D031_090'
                          WHEN (TO_DATE(:baseDt, 'YYYY-MM-DD') - a.RCV_DT) <= 180 THEN 'D091_180'
                          WHEN (TO_DATE(:baseDt, 'YYYY-MM-DD') - a.RCV_DT) <= 365 THEN 'D181_365'
                          ELSE 'D366_OVER'
                     END AS AGE_BUCKET
                FROM ALLOC a
          )
          SELECT
                 d.ITEM_NO
               , SUM(d.AMT) AS STOCK_AMT
               , SUM(CASE WHEN d.AGE_BUCKET = 'D181_365' THEN d.AMT ELSE 0 END) + SUM(CASE WHEN d.AGE_BUCKET = 'D366_OVER' THEN d.AMT ELSE 0 END) AS OLD_AMT
               , ROUND(100.0 * (SUM(CASE WHEN d.AGE_BUCKET = 'D181_365' THEN d.AMT ELSE 0 END) + SUM(CASE WHEN d.AGE_BUCKET = 'D366_OVER' THEN d.AMT ELSE 0 END)) / NULLIF(SUM(d.AMT), 0), 1) AS OLD_PCT
               , MAX(d.AGE_DAYS) AS OLDEST_DAYS
            FROM DETAIL d
           WHERE d.AGE_BUCKET <> 'UNKNOWN'
           GROUP BY
                 d.ITEM_NO
          HAVING SUM(CASE WHEN d.AGE_BUCKET = 'D181_365' THEN d.AMT ELSE 0 END) + SUM(CASE WHEN d.AGE_BUCKET = 'D366_OVER' THEN d.AMT ELSE 0 END) > 0
           ORDER BY
                 OLD_PCT DESC
               , OLD_AMT DESC
               , d.ITEM_NO
           FETCH FIRST 20 ROWS ONLY"""),
      ex(BIZ_AGING, "점검: 입고 기록보다 재고가 많은 품목 (나이 모름)", "현재고가 입고 기록 합보다 많아 나이를 못 정한 수량. 기초 재고 이관 누락이나 입고 취소 뒤 재고를 안 고친 것일 수 있습니다.",
          """
          -- [기준]
          -- 1. 현재고: STOCK_ONHAND(품목 + 창고)의 QTY.
          -- 2. 선입선출이므로 지금 남은 재고는 가장 최근 입고분이다. 입고(STOCK_RCV)를 최신순으로 쌓아 현재고를 채울 때까지 나눠 준다
          --    (같은 날 입고는 단가 · 수량 순으로 줄을 세워 늘 같은 결과).
          -- 3. 나이 = 기준일(:baseDt) − 입고일. 구간 0~30 · 31~90 · 91~180 · 181~365 · 365일 넘음.
          -- 4. 금액 = 나눠 준 수량 × 그 입고의 단가(UNIT_COST).
          -- 5. 입고 기록이 모자라 못 채운 수량은 '나이 모름'(UNKNOWN), 금액 없음. 입고 기록 정리 대상이다.
          WITH RCV_CUM AS (
              SELECT
                     r.ITEM_NO
                   , r.WH_CD
                   , r.RCV_DT
                   , r.RCV_QTY
                   , r.UNIT_COST
                   , SUM(r.RCV_QTY) OVER (PARTITION BY r.ITEM_NO, r.WH_CD ORDER BY r.RCV_DT DESC, r.UNIT_COST, r.RCV_QTY ROWS UNBOUNDED PRECEDING) AS CUM_QTY
                FROM STOCK_RCV r
          ), RCV_TOT AS (
              SELECT
                     r.ITEM_NO
                   , r.WH_CD
                   , SUM(r.RCV_QTY) AS RCV_QTY
                FROM STOCK_RCV r
               GROUP BY
                     r.ITEM_NO
                   , r.WH_CD
          ), ALLOC AS (
              SELECT
                     o.ITEM_NO
                   , o.WH_CD
                   , c.RCV_DT
                   , c.UNIT_COST
                   , CASE WHEN c.CUM_QTY <= o.QTY THEN c.RCV_QTY ELSE o.QTY - (c.CUM_QTY - c.RCV_QTY) END AS QTY
                FROM STOCK_ONHAND o
                   , RCV_CUM c
               WHERE c.ITEM_NO = o.ITEM_NO
                 AND c.WH_CD = o.WH_CD
                 AND c.CUM_QTY - c.RCV_QTY < o.QTY
               UNION ALL
              SELECT
                     o.ITEM_NO
                   , o.WH_CD
                   , NULL
                   , NULL
                   , o.QTY - COALESCE(t.RCV_QTY, 0)
                FROM STOCK_ONHAND o
               , RCV_TOT t
               WHERE o.QTY > COALESCE(t.RCV_QTY, 0)
                 AND o.ITEM_NO = t.ITEM_NO(+)
                 AND o.WH_CD = t.WH_CD(+)
          ), DETAIL AS (
              SELECT
                     a.ITEM_NO
                   , a.WH_CD
                   , a.RCV_DT
                   , a.QTY
                   , a.UNIT_COST
                   , a.QTY * a.UNIT_COST AS AMT
                   , TRUNC(TO_DATE(:baseDt, 'YYYY-MM-DD') - a.RCV_DT) AS AGE_DAYS
                   , CASE
                          WHEN a.RCV_DT IS NULL THEN 'UNKNOWN'
                          WHEN TRUNC(TO_DATE(:baseDt, 'YYYY-MM-DD') - a.RCV_DT) <= 30 THEN 'D000_030'
                          WHEN TRUNC(TO_DATE(:baseDt, 'YYYY-MM-DD') - a.RCV_DT) <= 90 THEN 'D031_090'
                          WHEN TRUNC(TO_DATE(:baseDt, 'YYYY-MM-DD') - a.RCV_DT) <= 180 THEN 'D091_180'
                          WHEN TRUNC(TO_DATE(:baseDt, 'YYYY-MM-DD') - a.RCV_DT) <= 365 THEN 'D181_365'
                          ELSE 'D366_OVER'
                     END AS AGE_BUCKET
                FROM ALLOC a
          )
          SELECT
                 d.ITEM_NO
               , d.WH_CD
               , d.QTY AS UNKNOWN_QTY
            FROM DETAIL d
           WHERE d.AGE_BUCKET = 'UNKNOWN'
           ORDER BY
                 d.QTY DESC
               , d.ITEM_NO
               , d.WH_CD""",
          """
          -- [기준]
          -- 1. 현재고: STOCK_ONHAND(품목 + 창고)의 QTY.
          -- 2. 선입선출이므로 지금 남은 재고는 가장 최근 입고분이다. 입고(STOCK_RCV)를 최신순으로 쌓아 현재고를 채울 때까지 나눠 준다
          --    (같은 날 입고는 단가 · 수량 순으로 줄을 세워 늘 같은 결과).
          -- 3. 나이 = 기준일(:baseDt) − 입고일. 구간 0~30 · 31~90 · 91~180 · 181~365 · 365일 넘음.
          -- 4. 금액 = 나눠 준 수량 × 그 입고의 단가(UNIT_COST).
          -- 5. 입고 기록이 모자라 못 채운 수량은 '나이 모름'(UNKNOWN), 금액 없음. 입고 기록 정리 대상이다.
          WITH RCV_CUM AS (
              SELECT
                     r.ITEM_NO
                   , r.WH_CD
                   , r.RCV_DT
                   , r.RCV_QTY
                   , r.UNIT_COST
                   , SUM(r.RCV_QTY) OVER (PARTITION BY r.ITEM_NO, r.WH_CD ORDER BY r.RCV_DT DESC, r.UNIT_COST, r.RCV_QTY ROWS UNBOUNDED PRECEDING) AS CUM_QTY
                FROM STOCK_RCV r
          ), RCV_TOT AS (
              SELECT
                     r.ITEM_NO
                   , r.WH_CD
                   , SUM(r.RCV_QTY) AS RCV_QTY
                FROM STOCK_RCV r
               GROUP BY
                     r.ITEM_NO
                   , r.WH_CD
          ), ALLOC AS (
              SELECT
                     o.ITEM_NO
                   , o.WH_CD
                   , c.RCV_DT
                   , c.UNIT_COST
                   , CASE WHEN c.CUM_QTY <= o.QTY THEN c.RCV_QTY ELSE o.QTY - (c.CUM_QTY - c.RCV_QTY) END AS QTY
                FROM STOCK_ONHAND o
                   , RCV_CUM c
               WHERE c.ITEM_NO = o.ITEM_NO
                 AND c.WH_CD = o.WH_CD
                 AND c.CUM_QTY - c.RCV_QTY < o.QTY
               UNION ALL
              SELECT
                     o.ITEM_NO
                   , o.WH_CD
                   , NULL
                   , NULL
                   , o.QTY - COALESCE(t.RCV_QTY, 0)
                FROM STOCK_ONHAND o
            LEFT JOIN RCV_TOT t
              ON o.ITEM_NO = t.ITEM_NO
                   AND o.WH_CD = t.WH_CD
               WHERE o.QTY > COALESCE(t.RCV_QTY, 0)
          ), DETAIL AS (
              SELECT
                     a.ITEM_NO
                   , a.WH_CD
                   , a.RCV_DT
                   , a.QTY
                   , a.UNIT_COST
                   , a.QTY * a.UNIT_COST AS AMT
                   , (TO_DATE(:baseDt, 'YYYY-MM-DD') - a.RCV_DT) AS AGE_DAYS
                   , CASE
                          WHEN a.RCV_DT IS NULL THEN 'UNKNOWN'
                          WHEN (TO_DATE(:baseDt, 'YYYY-MM-DD') - a.RCV_DT) <= 30 THEN 'D000_030'
                          WHEN (TO_DATE(:baseDt, 'YYYY-MM-DD') - a.RCV_DT) <= 90 THEN 'D031_090'
                          WHEN (TO_DATE(:baseDt, 'YYYY-MM-DD') - a.RCV_DT) <= 180 THEN 'D091_180'
                          WHEN (TO_DATE(:baseDt, 'YYYY-MM-DD') - a.RCV_DT) <= 365 THEN 'D181_365'
                          ELSE 'D366_OVER'
                     END AS AGE_BUCKET
                FROM ALLOC a
          )
          SELECT
                 d.ITEM_NO
               , d.WH_CD
               , d.QTY AS UNKNOWN_QTY
            FROM DETAIL d
           WHERE d.AGE_BUCKET = 'UNKNOWN'
           ORDER BY
                 d.QTY DESC
               , d.ITEM_NO
               , d.WH_CD"""),
      ex(BIZ_APPROVAL, "결재 단계 상세 (걸린 영업일 · 지연, 팝업)", "문서 · 회차 · 순번마다 시작 · 처리 시각, 걸린 영업일, 지연 여부. :actorId(실제 처리자) · :docId · :lateYn 을 넘기면 그 줄만.",
          """
          -- [기준]
          -- 1. 대상 문서: 기안 시각(DRAFT_TS)이 :fromDt ~ :toDt 안. 반려 뒤 다시 올리면 상신 회차(SUBMIT_NO)가 늘어난다.
          -- 2. 단계 상태: 처리됨(ACT_CD 있음) / 대기(처리 안 됐고 첫 순번이거나 같은 회차 앞 순번이 승인) / 시작 전(그 밖, 시간 계산 안 함).
          -- 3. 단계 시작 = 같은 문서에서 그보다 앞서 처리된 마지막 시각(반려 뒤 재상신 첫 순번은 반려 시각), 없으면 기안 시각.
          -- 4. 걸린 영업일 = 시작일 다음 날부터 처리일(대기는 기준일 :baseDt)까지 영업일 달력(WORK_CAL.WORK_YN = 1)의 날 수. 같은 날 처리는 0.
          -- 5. 기한: 단계마다 :slaDays 영업일. 넘으면 지연. 실제 처리자 = 위임자(DELEGATE_ID)가 있으면 그 사람.
          -- 6. 문서 판정은 마지막 상신 회차만: 반려(REJECT 있음) / 완료(모든 순번 승인) / 진행.
          WITH STEPS AS (
              SELECT
                     a.DOC_ID
                   , o.DEPT_CD
                   , o.DOC_TYPE
                   , o.DRAFT_TS
                   , a.SUBMIT_NO
                   , a.SEQ
                   , a.APPROVER_ID
                   , COALESCE(a.DELEGATE_ID, a.APPROVER_ID) AS ACTOR_ID
                   , a.ACT_CD
                   , a.ACT_TS
                   , MAX(a.ACT_TS) OVER (PARTITION BY a.DOC_ID ORDER BY a.SUBMIT_NO, a.SEQ ROWS BETWEEN UNBOUNDED PRECEDING AND 1 PRECEDING) AS PREV_TS
                   , LAG(a.ACT_CD) OVER (PARTITION BY a.DOC_ID, a.SUBMIT_NO ORDER BY a.SEQ) AS PREV_ACT_CD
                   , MAX(a.SUBMIT_NO) OVER (PARTITION BY a.DOC_ID) AS LAST_SUBMIT_NO
                FROM APPR_DOC o
                   , APPR_LINE a
               WHERE a.DOC_ID = o.DOC_ID
                 AND o.DRAFT_TS >= TO_DATE(:fromDt, 'YYYY-MM-DD')
                 AND o.DRAFT_TS < TO_DATE(:toDt, 'YYYY-MM-DD') + INTERVAL '1' DAY
          ), STATED AS (
              SELECT
                     s.DOC_ID
                   , s.DEPT_CD
                   , s.DOC_TYPE
                   , s.DRAFT_TS
                   , s.SUBMIT_NO
                   , s.LAST_SUBMIT_NO
                   , s.SEQ
                   , s.APPROVER_ID
                   , s.ACTOR_ID
                   , s.ACT_CD
                   , s.ACT_TS
                   , COALESCE(s.PREV_TS, s.DRAFT_TS) AS START_TS
                   , CASE
                          WHEN s.ACT_CD IS NOT NULL THEN 'DONE'
                          WHEN s.SEQ = 1 OR s.PREV_ACT_CD = 'APPROVE' THEN 'WAIT'
                          ELSE 'NONE'
                     END AS STEP_STATE
                   , (SELECT
                             COUNT(*)
                        FROM WORK_CAL c
                       WHERE c.WORK_YN = 1
                         AND c.CAL_DT > TRUNC(COALESCE(s.PREV_TS, s.DRAFT_TS))
                         AND c.CAL_DT <= COALESCE(TRUNC(s.ACT_TS), TO_DATE(:baseDt, 'YYYY-MM-DD'))) AS BIZ_DAYS
                FROM STEPS s
          ), DETAIL AS (
              SELECT
                     t.DOC_ID
                   , t.DEPT_CD
                   , t.DOC_TYPE
                   , t.DRAFT_TS
                   , t.SUBMIT_NO
                   , t.LAST_SUBMIT_NO
                   , t.SEQ
                   , t.APPROVER_ID
                   , t.ACTOR_ID
                   , t.ACT_CD
                   , t.START_TS
                   , t.ACT_TS
                   , t.STEP_STATE
                   , CASE WHEN t.STEP_STATE = 'NONE' THEN NULL ELSE t.BIZ_DAYS END AS BIZ_DAYS
                   , CASE WHEN t.STEP_STATE <> 'NONE' AND t.BIZ_DAYS > COALESCE(TO_NUMBER(:slaDays), 2) THEN 'Y' ELSE 'N' END AS LATE_YN
                FROM STATED t
          ), DOCS AS (
              SELECT
                     x.DOC_ID
                   , x.DEPT_CD
                   , x.DOC_TYPE
                   , x.DRAFT_TS
                   , MAX(x.LAST_SUBMIT_NO) AS SUBMIT_CNT
                   , CASE
                          WHEN SUM(CASE WHEN x.SUBMIT_NO = x.LAST_SUBMIT_NO AND x.ACT_CD = 'REJECT' THEN 1 ELSE 0 END) > 0 THEN 'REJECTED'
                          WHEN SUM(CASE WHEN x.SUBMIT_NO = x.LAST_SUBMIT_NO AND (x.ACT_CD IS NULL OR x.ACT_CD <> 'APPROVE') THEN 1 ELSE 0 END) = 0 THEN 'DONE'
                          ELSE 'IN_PROGRESS'
                     END AS DOC_STATE
                   , MAX(CASE WHEN x.SUBMIT_NO = x.LAST_SUBMIT_NO THEN x.LATE_YN END) AS LATE_YN
                   , MAX(x.ACT_TS) AS LAST_ACT_TS
                FROM DETAIL x
               GROUP BY
                     x.DOC_ID
                   , x.DEPT_CD
                   , x.DOC_TYPE
                   , x.DRAFT_TS
          )
          SELECT
                 t.DOC_ID
               , t.DEPT_CD
               , t.SUBMIT_NO
               , t.SEQ
               , t.APPROVER_ID
               , t.ACTOR_ID
               , t.STEP_STATE
               , t.ACT_CD
               , t.START_TS
               , t.ACT_TS
               , t.BIZ_DAYS
               , t.LATE_YN
            FROM DETAIL t
           WHERE (:actorId IS NULL OR t.ACTOR_ID = :actorId)
             AND (:docId IS NULL OR t.DOC_ID = :docId)
             AND (:lateYn IS NULL OR t.LATE_YN = :lateYn)
           ORDER BY
                 t.DOC_ID
               , t.SUBMIT_NO
               , t.SEQ""",
          """
          -- [기준]
          -- 1. 대상 문서: 기안 시각(DRAFT_TS)이 :fromDt ~ :toDt 안. 반려 뒤 다시 올리면 상신 회차(SUBMIT_NO)가 늘어난다.
          -- 2. 단계 상태: 처리됨(ACT_CD 있음) / 대기(처리 안 됐고 첫 순번이거나 같은 회차 앞 순번이 승인) / 시작 전(그 밖, 시간 계산 안 함).
          -- 3. 단계 시작 = 같은 문서에서 그보다 앞서 처리된 마지막 시각(반려 뒤 재상신 첫 순번은 반려 시각), 없으면 기안 시각.
          -- 4. 걸린 영업일 = 시작일 다음 날부터 처리일(대기는 기준일 :baseDt)까지 영업일 달력(WORK_CAL.WORK_YN = 1)의 날 수. 같은 날 처리는 0.
          -- 5. 기한: 단계마다 :slaDays 영업일. 넘으면 지연. 실제 처리자 = 위임자(DELEGATE_ID)가 있으면 그 사람.
          -- 6. 문서 판정은 마지막 상신 회차만: 반려(REJECT 있음) / 완료(모든 순번 승인) / 진행.
          WITH STEPS AS (
              SELECT
                     a.DOC_ID
                   , o.DEPT_CD
                   , o.DOC_TYPE
                   , o.DRAFT_TS
                   , a.SUBMIT_NO
                   , a.SEQ
                   , a.APPROVER_ID
                   , COALESCE(a.DELEGATE_ID, a.APPROVER_ID) AS ACTOR_ID
                   , a.ACT_CD
                   , a.ACT_TS
                   , MAX(a.ACT_TS) OVER (PARTITION BY a.DOC_ID ORDER BY a.SUBMIT_NO, a.SEQ ROWS BETWEEN UNBOUNDED PRECEDING AND 1 PRECEDING) AS PREV_TS
                   , LAG(a.ACT_CD) OVER (PARTITION BY a.DOC_ID, a.SUBMIT_NO ORDER BY a.SEQ) AS PREV_ACT_CD
                   , MAX(a.SUBMIT_NO) OVER (PARTITION BY a.DOC_ID) AS LAST_SUBMIT_NO
                FROM APPR_DOC o
                   , APPR_LINE a
               WHERE a.DOC_ID = o.DOC_ID
                 AND o.DRAFT_TS >= TO_DATE(:fromDt, 'YYYY-MM-DD')
                 AND o.DRAFT_TS < TO_DATE(:toDt, 'YYYY-MM-DD') + INTERVAL '1' DAY
          ), STATED AS (
              SELECT
                     s.DOC_ID
                   , s.DEPT_CD
                   , s.DOC_TYPE
                   , s.DRAFT_TS
                   , s.SUBMIT_NO
                   , s.LAST_SUBMIT_NO
                   , s.SEQ
                   , s.APPROVER_ID
                   , s.ACTOR_ID
                   , s.ACT_CD
                   , s.ACT_TS
                   , COALESCE(s.PREV_TS, s.DRAFT_TS) AS START_TS
                   , CASE
                          WHEN s.ACT_CD IS NOT NULL THEN 'DONE'
                          WHEN s.SEQ = 1 OR s.PREV_ACT_CD = 'APPROVE' THEN 'WAIT'
                          ELSE 'NONE'
                     END AS STEP_STATE
                   , (SELECT
                             COUNT(*)
                        FROM WORK_CAL c
                       WHERE c.WORK_YN = 1
                         AND c.CAL_DT > CAST(COALESCE(s.PREV_TS, s.DRAFT_TS) AS DATE)
                         AND c.CAL_DT <= COALESCE(CAST(s.ACT_TS AS DATE), TO_DATE(:baseDt, 'YYYY-MM-DD'))) AS BIZ_DAYS
                FROM STEPS s
          ), DETAIL AS (
              SELECT
                     t.DOC_ID
                   , t.DEPT_CD
                   , t.DOC_TYPE
                   , t.DRAFT_TS
                   , t.SUBMIT_NO
                   , t.LAST_SUBMIT_NO
                   , t.SEQ
                   , t.APPROVER_ID
                   , t.ACTOR_ID
                   , t.ACT_CD
                   , t.START_TS
                   , t.ACT_TS
                   , t.STEP_STATE
                   , CASE WHEN t.STEP_STATE = 'NONE' THEN NULL ELSE t.BIZ_DAYS END AS BIZ_DAYS
                   , CASE WHEN t.STEP_STATE <> 'NONE' AND t.BIZ_DAYS > COALESCE(:slaDays, 2) THEN 'Y' ELSE 'N' END AS LATE_YN
                FROM STATED t
          ), DOCS AS (
              SELECT
                     x.DOC_ID
                   , x.DEPT_CD
                   , x.DOC_TYPE
                   , x.DRAFT_TS
                   , MAX(x.LAST_SUBMIT_NO) AS SUBMIT_CNT
                   , CASE
                          WHEN SUM(CASE WHEN x.SUBMIT_NO = x.LAST_SUBMIT_NO AND x.ACT_CD = 'REJECT' THEN 1 ELSE 0 END) > 0 THEN 'REJECTED'
                          WHEN SUM(CASE WHEN x.SUBMIT_NO = x.LAST_SUBMIT_NO AND (x.ACT_CD IS NULL OR x.ACT_CD <> 'APPROVE') THEN 1 ELSE 0 END) = 0 THEN 'DONE'
                          ELSE 'IN_PROGRESS'
                     END AS DOC_STATE
                   , MAX(CASE WHEN x.SUBMIT_NO = x.LAST_SUBMIT_NO THEN x.LATE_YN END) AS LATE_YN
                   , MAX(x.ACT_TS) AS LAST_ACT_TS
                FROM DETAIL x
               GROUP BY
                     x.DOC_ID
                   , x.DEPT_CD
                   , x.DOC_TYPE
                   , x.DRAFT_TS
          )
          SELECT
                 t.DOC_ID
               , t.DEPT_CD
               , t.SUBMIT_NO
               , t.SEQ
               , t.APPROVER_ID
               , t.ACTOR_ID
               , t.STEP_STATE
               , t.ACT_CD
               , t.START_TS
               , t.ACT_TS
               , t.BIZ_DAYS
               , t.LATE_YN
            FROM DETAIL t
           WHERE (:actorId IS NULL OR t.ACTOR_ID = :actorId)
             AND (:docId IS NULL OR t.DOC_ID = :docId)
             AND (:lateYn IS NULL OR t.LATE_YN = :lateYn)
           ORDER BY
                 t.DOC_ID
               , t.SUBMIT_NO
               , t.SEQ"""),
      ex(BIZ_APPROVAL, "부서별 문서 현황 (완료 · 진행 · 반려 · 지연, + 합계 줄)", "문서 판정은 마지막 상신 회차로. 지연 문서 = 마지막 회차에 기한을 넘긴 단계가 하나라도 있는 문서. 재상신 문서 수도 함께.",
          """
          -- [기준]
          -- 1. 대상 문서: 기안 시각(DRAFT_TS)이 :fromDt ~ :toDt 안. 반려 뒤 다시 올리면 상신 회차(SUBMIT_NO)가 늘어난다.
          -- 2. 단계 상태: 처리됨(ACT_CD 있음) / 대기(처리 안 됐고 첫 순번이거나 같은 회차 앞 순번이 승인) / 시작 전(그 밖, 시간 계산 안 함).
          -- 3. 단계 시작 = 같은 문서에서 그보다 앞서 처리된 마지막 시각(반려 뒤 재상신 첫 순번은 반려 시각), 없으면 기안 시각.
          -- 4. 걸린 영업일 = 시작일 다음 날부터 처리일(대기는 기준일 :baseDt)까지 영업일 달력(WORK_CAL.WORK_YN = 1)의 날 수. 같은 날 처리는 0.
          -- 5. 기한: 단계마다 :slaDays 영업일. 넘으면 지연. 실제 처리자 = 위임자(DELEGATE_ID)가 있으면 그 사람.
          -- 6. 문서 판정은 마지막 상신 회차만: 반려(REJECT 있음) / 완료(모든 순번 승인) / 진행.
          WITH STEPS AS (
              SELECT
                     a.DOC_ID
                   , o.DEPT_CD
                   , o.DOC_TYPE
                   , o.DRAFT_TS
                   , a.SUBMIT_NO
                   , a.SEQ
                   , a.APPROVER_ID
                   , COALESCE(a.DELEGATE_ID, a.APPROVER_ID) AS ACTOR_ID
                   , a.ACT_CD
                   , a.ACT_TS
                   , MAX(a.ACT_TS) OVER (PARTITION BY a.DOC_ID ORDER BY a.SUBMIT_NO, a.SEQ ROWS BETWEEN UNBOUNDED PRECEDING AND 1 PRECEDING) AS PREV_TS
                   , LAG(a.ACT_CD) OVER (PARTITION BY a.DOC_ID, a.SUBMIT_NO ORDER BY a.SEQ) AS PREV_ACT_CD
                   , MAX(a.SUBMIT_NO) OVER (PARTITION BY a.DOC_ID) AS LAST_SUBMIT_NO
                FROM APPR_DOC o
                   , APPR_LINE a
               WHERE a.DOC_ID = o.DOC_ID
                 AND o.DRAFT_TS >= TO_DATE(:fromDt, 'YYYY-MM-DD')
                 AND o.DRAFT_TS < TO_DATE(:toDt, 'YYYY-MM-DD') + INTERVAL '1' DAY
          ), STATED AS (
              SELECT
                     s.DOC_ID
                   , s.DEPT_CD
                   , s.DOC_TYPE
                   , s.DRAFT_TS
                   , s.SUBMIT_NO
                   , s.LAST_SUBMIT_NO
                   , s.SEQ
                   , s.APPROVER_ID
                   , s.ACTOR_ID
                   , s.ACT_CD
                   , s.ACT_TS
                   , COALESCE(s.PREV_TS, s.DRAFT_TS) AS START_TS
                   , CASE
                          WHEN s.ACT_CD IS NOT NULL THEN 'DONE'
                          WHEN s.SEQ = 1 OR s.PREV_ACT_CD = 'APPROVE' THEN 'WAIT'
                          ELSE 'NONE'
                     END AS STEP_STATE
                   , (SELECT
                             COUNT(*)
                        FROM WORK_CAL c
                       WHERE c.WORK_YN = 1
                         AND c.CAL_DT > TRUNC(COALESCE(s.PREV_TS, s.DRAFT_TS))
                         AND c.CAL_DT <= COALESCE(TRUNC(s.ACT_TS), TO_DATE(:baseDt, 'YYYY-MM-DD'))) AS BIZ_DAYS
                FROM STEPS s
          ), DETAIL AS (
              SELECT
                     t.DOC_ID
                   , t.DEPT_CD
                   , t.DOC_TYPE
                   , t.DRAFT_TS
                   , t.SUBMIT_NO
                   , t.LAST_SUBMIT_NO
                   , t.SEQ
                   , t.APPROVER_ID
                   , t.ACTOR_ID
                   , t.ACT_CD
                   , t.START_TS
                   , t.ACT_TS
                   , t.STEP_STATE
                   , CASE WHEN t.STEP_STATE = 'NONE' THEN NULL ELSE t.BIZ_DAYS END AS BIZ_DAYS
                   , CASE WHEN t.STEP_STATE <> 'NONE' AND t.BIZ_DAYS > COALESCE(TO_NUMBER(:slaDays), 2) THEN 'Y' ELSE 'N' END AS LATE_YN
                FROM STATED t
          ), DOCS AS (
              SELECT
                     x.DOC_ID
                   , x.DEPT_CD
                   , x.DOC_TYPE
                   , x.DRAFT_TS
                   , MAX(x.LAST_SUBMIT_NO) AS SUBMIT_CNT
                   , CASE
                          WHEN SUM(CASE WHEN x.SUBMIT_NO = x.LAST_SUBMIT_NO AND x.ACT_CD = 'REJECT' THEN 1 ELSE 0 END) > 0 THEN 'REJECTED'
                          WHEN SUM(CASE WHEN x.SUBMIT_NO = x.LAST_SUBMIT_NO AND (x.ACT_CD IS NULL OR x.ACT_CD <> 'APPROVE') THEN 1 ELSE 0 END) = 0 THEN 'DONE'
                          ELSE 'IN_PROGRESS'
                     END AS DOC_STATE
                   , MAX(CASE WHEN x.SUBMIT_NO = x.LAST_SUBMIT_NO THEN x.LATE_YN END) AS LATE_YN
                   , MAX(x.ACT_TS) AS LAST_ACT_TS
                FROM DETAIL x
               GROUP BY
                     x.DOC_ID
                   , x.DEPT_CD
                   , x.DOC_TYPE
                   , x.DRAFT_TS
          )
          SELECT
                 'ROW' AS ROW_KIND
               , w.DEPT_CD
               , COUNT(*) AS DOC_CNT
               , SUM(CASE WHEN w.DOC_STATE = 'DONE' THEN 1 ELSE 0 END) AS DONE_CNT
               , SUM(CASE WHEN w.DOC_STATE = 'IN_PROGRESS' THEN 1 ELSE 0 END) AS IN_PROGRESS_CNT
               , SUM(CASE WHEN w.DOC_STATE = 'REJECTED' THEN 1 ELSE 0 END) AS REJECTED_CNT
               , SUM(CASE WHEN w.LATE_YN = 'Y' THEN 1 ELSE 0 END) AS LATE_DOC_CNT
               , ROUND(100.0 * SUM(CASE WHEN w.LATE_YN = 'Y' THEN 1 ELSE 0 END) / COUNT(*), 1) AS LATE_PCT
               , SUM(CASE WHEN w.SUBMIT_CNT > 1 THEN 1 ELSE 0 END) AS RESUBMIT_DOC_CNT
            FROM DOCS w
           GROUP BY
                 w.DEPT_CD
           UNION ALL
          SELECT
                 'SUM'
               , '합계'
               , COUNT(*) AS DOC_CNT
               , SUM(CASE WHEN w.DOC_STATE = 'DONE' THEN 1 ELSE 0 END) AS DONE_CNT
               , SUM(CASE WHEN w.DOC_STATE = 'IN_PROGRESS' THEN 1 ELSE 0 END) AS IN_PROGRESS_CNT
               , SUM(CASE WHEN w.DOC_STATE = 'REJECTED' THEN 1 ELSE 0 END) AS REJECTED_CNT
               , SUM(CASE WHEN w.LATE_YN = 'Y' THEN 1 ELSE 0 END) AS LATE_DOC_CNT
               , ROUND(100.0 * SUM(CASE WHEN w.LATE_YN = 'Y' THEN 1 ELSE 0 END) / COUNT(*), 1) AS LATE_PCT
               , SUM(CASE WHEN w.SUBMIT_CNT > 1 THEN 1 ELSE 0 END) AS RESUBMIT_DOC_CNT
            FROM DOCS w
          HAVING COUNT(*) > 0
           ORDER BY
                 1 DESC
               , 2""",
          """
          -- [기준]
          -- 1. 대상 문서: 기안 시각(DRAFT_TS)이 :fromDt ~ :toDt 안. 반려 뒤 다시 올리면 상신 회차(SUBMIT_NO)가 늘어난다.
          -- 2. 단계 상태: 처리됨(ACT_CD 있음) / 대기(처리 안 됐고 첫 순번이거나 같은 회차 앞 순번이 승인) / 시작 전(그 밖, 시간 계산 안 함).
          -- 3. 단계 시작 = 같은 문서에서 그보다 앞서 처리된 마지막 시각(반려 뒤 재상신 첫 순번은 반려 시각), 없으면 기안 시각.
          -- 4. 걸린 영업일 = 시작일 다음 날부터 처리일(대기는 기준일 :baseDt)까지 영업일 달력(WORK_CAL.WORK_YN = 1)의 날 수. 같은 날 처리는 0.
          -- 5. 기한: 단계마다 :slaDays 영업일. 넘으면 지연. 실제 처리자 = 위임자(DELEGATE_ID)가 있으면 그 사람.
          -- 6. 문서 판정은 마지막 상신 회차만: 반려(REJECT 있음) / 완료(모든 순번 승인) / 진행.
          WITH STEPS AS (
              SELECT
                     a.DOC_ID
                   , o.DEPT_CD
                   , o.DOC_TYPE
                   , o.DRAFT_TS
                   , a.SUBMIT_NO
                   , a.SEQ
                   , a.APPROVER_ID
                   , COALESCE(a.DELEGATE_ID, a.APPROVER_ID) AS ACTOR_ID
                   , a.ACT_CD
                   , a.ACT_TS
                   , MAX(a.ACT_TS) OVER (PARTITION BY a.DOC_ID ORDER BY a.SUBMIT_NO, a.SEQ ROWS BETWEEN UNBOUNDED PRECEDING AND 1 PRECEDING) AS PREV_TS
                   , LAG(a.ACT_CD) OVER (PARTITION BY a.DOC_ID, a.SUBMIT_NO ORDER BY a.SEQ) AS PREV_ACT_CD
                   , MAX(a.SUBMIT_NO) OVER (PARTITION BY a.DOC_ID) AS LAST_SUBMIT_NO
                FROM APPR_DOC o
                   , APPR_LINE a
               WHERE a.DOC_ID = o.DOC_ID
                 AND o.DRAFT_TS >= TO_DATE(:fromDt, 'YYYY-MM-DD')
                 AND o.DRAFT_TS < TO_DATE(:toDt, 'YYYY-MM-DD') + INTERVAL '1' DAY
          ), STATED AS (
              SELECT
                     s.DOC_ID
                   , s.DEPT_CD
                   , s.DOC_TYPE
                   , s.DRAFT_TS
                   , s.SUBMIT_NO
                   , s.LAST_SUBMIT_NO
                   , s.SEQ
                   , s.APPROVER_ID
                   , s.ACTOR_ID
                   , s.ACT_CD
                   , s.ACT_TS
                   , COALESCE(s.PREV_TS, s.DRAFT_TS) AS START_TS
                   , CASE
                          WHEN s.ACT_CD IS NOT NULL THEN 'DONE'
                          WHEN s.SEQ = 1 OR s.PREV_ACT_CD = 'APPROVE' THEN 'WAIT'
                          ELSE 'NONE'
                     END AS STEP_STATE
                   , (SELECT
                             COUNT(*)
                        FROM WORK_CAL c
                       WHERE c.WORK_YN = 1
                         AND c.CAL_DT > CAST(COALESCE(s.PREV_TS, s.DRAFT_TS) AS DATE)
                         AND c.CAL_DT <= COALESCE(CAST(s.ACT_TS AS DATE), TO_DATE(:baseDt, 'YYYY-MM-DD'))) AS BIZ_DAYS
                FROM STEPS s
          ), DETAIL AS (
              SELECT
                     t.DOC_ID
                   , t.DEPT_CD
                   , t.DOC_TYPE
                   , t.DRAFT_TS
                   , t.SUBMIT_NO
                   , t.LAST_SUBMIT_NO
                   , t.SEQ
                   , t.APPROVER_ID
                   , t.ACTOR_ID
                   , t.ACT_CD
                   , t.START_TS
                   , t.ACT_TS
                   , t.STEP_STATE
                   , CASE WHEN t.STEP_STATE = 'NONE' THEN NULL ELSE t.BIZ_DAYS END AS BIZ_DAYS
                   , CASE WHEN t.STEP_STATE <> 'NONE' AND t.BIZ_DAYS > COALESCE(:slaDays, 2) THEN 'Y' ELSE 'N' END AS LATE_YN
                FROM STATED t
          ), DOCS AS (
              SELECT
                     x.DOC_ID
                   , x.DEPT_CD
                   , x.DOC_TYPE
                   , x.DRAFT_TS
                   , MAX(x.LAST_SUBMIT_NO) AS SUBMIT_CNT
                   , CASE
                          WHEN SUM(CASE WHEN x.SUBMIT_NO = x.LAST_SUBMIT_NO AND x.ACT_CD = 'REJECT' THEN 1 ELSE 0 END) > 0 THEN 'REJECTED'
                          WHEN SUM(CASE WHEN x.SUBMIT_NO = x.LAST_SUBMIT_NO AND (x.ACT_CD IS NULL OR x.ACT_CD <> 'APPROVE') THEN 1 ELSE 0 END) = 0 THEN 'DONE'
                          ELSE 'IN_PROGRESS'
                     END AS DOC_STATE
                   , MAX(CASE WHEN x.SUBMIT_NO = x.LAST_SUBMIT_NO THEN x.LATE_YN END) AS LATE_YN
                   , MAX(x.ACT_TS) AS LAST_ACT_TS
                FROM DETAIL x
               GROUP BY
                     x.DOC_ID
                   , x.DEPT_CD
                   , x.DOC_TYPE
                   , x.DRAFT_TS
          )
          SELECT
                 'ROW' AS ROW_KIND
               , w.DEPT_CD
               , COUNT(*) AS DOC_CNT
               , SUM(CASE WHEN w.DOC_STATE = 'DONE' THEN 1 ELSE 0 END) AS DONE_CNT
               , SUM(CASE WHEN w.DOC_STATE = 'IN_PROGRESS' THEN 1 ELSE 0 END) AS IN_PROGRESS_CNT
               , SUM(CASE WHEN w.DOC_STATE = 'REJECTED' THEN 1 ELSE 0 END) AS REJECTED_CNT
               , SUM(CASE WHEN w.LATE_YN = 'Y' THEN 1 ELSE 0 END) AS LATE_DOC_CNT
               , ROUND(100.0 * SUM(CASE WHEN w.LATE_YN = 'Y' THEN 1 ELSE 0 END) / COUNT(*), 1) AS LATE_PCT
               , SUM(CASE WHEN w.SUBMIT_CNT > 1 THEN 1 ELSE 0 END) AS RESUBMIT_DOC_CNT
            FROM DOCS w
           GROUP BY
                 w.DEPT_CD
           UNION ALL
          SELECT
                 'SUM'
               , '합계'
               , COUNT(*) AS DOC_CNT
               , SUM(CASE WHEN w.DOC_STATE = 'DONE' THEN 1 ELSE 0 END) AS DONE_CNT
               , SUM(CASE WHEN w.DOC_STATE = 'IN_PROGRESS' THEN 1 ELSE 0 END) AS IN_PROGRESS_CNT
               , SUM(CASE WHEN w.DOC_STATE = 'REJECTED' THEN 1 ELSE 0 END) AS REJECTED_CNT
               , SUM(CASE WHEN w.LATE_YN = 'Y' THEN 1 ELSE 0 END) AS LATE_DOC_CNT
               , ROUND(100.0 * SUM(CASE WHEN w.LATE_YN = 'Y' THEN 1 ELSE 0 END) / COUNT(*), 1) AS LATE_PCT
               , SUM(CASE WHEN w.SUBMIT_CNT > 1 THEN 1 ELSE 0 END) AS RESUBMIT_DOC_CNT
            FROM DOCS w
          HAVING COUNT(*) > 0
           ORDER BY
                 1 DESC
               , 2"""),
      ex(BIZ_APPROVAL, "결재자별 지연 순위 (위임 결재는 실제 처리자로)", "처리했거나 지금 대기 중인 단계를 실제 처리자별로 모아 지연 건수 · 평균 · 최장 영업일. 지연 많은 순.",
          """
          -- [기준]
          -- 1. 대상 문서: 기안 시각(DRAFT_TS)이 :fromDt ~ :toDt 안. 반려 뒤 다시 올리면 상신 회차(SUBMIT_NO)가 늘어난다.
          -- 2. 단계 상태: 처리됨(ACT_CD 있음) / 대기(처리 안 됐고 첫 순번이거나 같은 회차 앞 순번이 승인) / 시작 전(그 밖, 시간 계산 안 함).
          -- 3. 단계 시작 = 같은 문서에서 그보다 앞서 처리된 마지막 시각(반려 뒤 재상신 첫 순번은 반려 시각), 없으면 기안 시각.
          -- 4. 걸린 영업일 = 시작일 다음 날부터 처리일(대기는 기준일 :baseDt)까지 영업일 달력(WORK_CAL.WORK_YN = 1)의 날 수. 같은 날 처리는 0.
          -- 5. 기한: 단계마다 :slaDays 영업일. 넘으면 지연. 실제 처리자 = 위임자(DELEGATE_ID)가 있으면 그 사람.
          -- 6. 문서 판정은 마지막 상신 회차만: 반려(REJECT 있음) / 완료(모든 순번 승인) / 진행.
          WITH STEPS AS (
              SELECT
                     a.DOC_ID
                   , o.DEPT_CD
                   , o.DOC_TYPE
                   , o.DRAFT_TS
                   , a.SUBMIT_NO
                   , a.SEQ
                   , a.APPROVER_ID
                   , COALESCE(a.DELEGATE_ID, a.APPROVER_ID) AS ACTOR_ID
                   , a.ACT_CD
                   , a.ACT_TS
                   , MAX(a.ACT_TS) OVER (PARTITION BY a.DOC_ID ORDER BY a.SUBMIT_NO, a.SEQ ROWS BETWEEN UNBOUNDED PRECEDING AND 1 PRECEDING) AS PREV_TS
                   , LAG(a.ACT_CD) OVER (PARTITION BY a.DOC_ID, a.SUBMIT_NO ORDER BY a.SEQ) AS PREV_ACT_CD
                   , MAX(a.SUBMIT_NO) OVER (PARTITION BY a.DOC_ID) AS LAST_SUBMIT_NO
                FROM APPR_DOC o
                   , APPR_LINE a
               WHERE a.DOC_ID = o.DOC_ID
                 AND o.DRAFT_TS >= TO_DATE(:fromDt, 'YYYY-MM-DD')
                 AND o.DRAFT_TS < TO_DATE(:toDt, 'YYYY-MM-DD') + INTERVAL '1' DAY
          ), STATED AS (
              SELECT
                     s.DOC_ID
                   , s.DEPT_CD
                   , s.DOC_TYPE
                   , s.DRAFT_TS
                   , s.SUBMIT_NO
                   , s.LAST_SUBMIT_NO
                   , s.SEQ
                   , s.APPROVER_ID
                   , s.ACTOR_ID
                   , s.ACT_CD
                   , s.ACT_TS
                   , COALESCE(s.PREV_TS, s.DRAFT_TS) AS START_TS
                   , CASE
                          WHEN s.ACT_CD IS NOT NULL THEN 'DONE'
                          WHEN s.SEQ = 1 OR s.PREV_ACT_CD = 'APPROVE' THEN 'WAIT'
                          ELSE 'NONE'
                     END AS STEP_STATE
                   , (SELECT
                             COUNT(*)
                        FROM WORK_CAL c
                       WHERE c.WORK_YN = 1
                         AND c.CAL_DT > TRUNC(COALESCE(s.PREV_TS, s.DRAFT_TS))
                         AND c.CAL_DT <= COALESCE(TRUNC(s.ACT_TS), TO_DATE(:baseDt, 'YYYY-MM-DD'))) AS BIZ_DAYS
                FROM STEPS s
          ), DETAIL AS (
              SELECT
                     t.DOC_ID
                   , t.DEPT_CD
                   , t.DOC_TYPE
                   , t.DRAFT_TS
                   , t.SUBMIT_NO
                   , t.LAST_SUBMIT_NO
                   , t.SEQ
                   , t.APPROVER_ID
                   , t.ACTOR_ID
                   , t.ACT_CD
                   , t.START_TS
                   , t.ACT_TS
                   , t.STEP_STATE
                   , CASE WHEN t.STEP_STATE = 'NONE' THEN NULL ELSE t.BIZ_DAYS END AS BIZ_DAYS
                   , CASE WHEN t.STEP_STATE <> 'NONE' AND t.BIZ_DAYS > COALESCE(TO_NUMBER(:slaDays), 2) THEN 'Y' ELSE 'N' END AS LATE_YN
                FROM STATED t
          ), DOCS AS (
              SELECT
                     x.DOC_ID
                   , x.DEPT_CD
                   , x.DOC_TYPE
                   , x.DRAFT_TS
                   , MAX(x.LAST_SUBMIT_NO) AS SUBMIT_CNT
                   , CASE
                          WHEN SUM(CASE WHEN x.SUBMIT_NO = x.LAST_SUBMIT_NO AND x.ACT_CD = 'REJECT' THEN 1 ELSE 0 END) > 0 THEN 'REJECTED'
                          WHEN SUM(CASE WHEN x.SUBMIT_NO = x.LAST_SUBMIT_NO AND (x.ACT_CD IS NULL OR x.ACT_CD <> 'APPROVE') THEN 1 ELSE 0 END) = 0 THEN 'DONE'
                          ELSE 'IN_PROGRESS'
                     END AS DOC_STATE
                   , MAX(CASE WHEN x.SUBMIT_NO = x.LAST_SUBMIT_NO THEN x.LATE_YN END) AS LATE_YN
                   , MAX(x.ACT_TS) AS LAST_ACT_TS
                FROM DETAIL x
               GROUP BY
                     x.DOC_ID
                   , x.DEPT_CD
                   , x.DOC_TYPE
                   , x.DRAFT_TS
          )
          SELECT
                 t.ACTOR_ID
               , COUNT(*) AS STEP_CNT
               , SUM(CASE WHEN t.STEP_STATE = 'WAIT' THEN 1 ELSE 0 END) AS WAIT_CNT
               , SUM(CASE WHEN t.LATE_YN = 'Y' THEN 1 ELSE 0 END) AS LATE_CNT
               , ROUND(AVG(t.BIZ_DAYS), 1) AS AVG_BIZ_DAYS
               , MAX(t.BIZ_DAYS) AS MAX_BIZ_DAYS
               , SUM(CASE WHEN t.ACTOR_ID <> t.APPROVER_ID THEN 1 ELSE 0 END) AS DELEGATED_CNT
               , RANK() OVER (ORDER BY SUM(CASE WHEN t.LATE_YN = 'Y' THEN 1 ELSE 0 END) DESC) AS LATE_RANK
            FROM DETAIL t
           WHERE t.STEP_STATE <> 'NONE'
           GROUP BY
                 t.ACTOR_ID
           ORDER BY
                 LATE_RANK
               , t.ACTOR_ID""",
          """
          -- [기준]
          -- 1. 대상 문서: 기안 시각(DRAFT_TS)이 :fromDt ~ :toDt 안. 반려 뒤 다시 올리면 상신 회차(SUBMIT_NO)가 늘어난다.
          -- 2. 단계 상태: 처리됨(ACT_CD 있음) / 대기(처리 안 됐고 첫 순번이거나 같은 회차 앞 순번이 승인) / 시작 전(그 밖, 시간 계산 안 함).
          -- 3. 단계 시작 = 같은 문서에서 그보다 앞서 처리된 마지막 시각(반려 뒤 재상신 첫 순번은 반려 시각), 없으면 기안 시각.
          -- 4. 걸린 영업일 = 시작일 다음 날부터 처리일(대기는 기준일 :baseDt)까지 영업일 달력(WORK_CAL.WORK_YN = 1)의 날 수. 같은 날 처리는 0.
          -- 5. 기한: 단계마다 :slaDays 영업일. 넘으면 지연. 실제 처리자 = 위임자(DELEGATE_ID)가 있으면 그 사람.
          -- 6. 문서 판정은 마지막 상신 회차만: 반려(REJECT 있음) / 완료(모든 순번 승인) / 진행.
          WITH STEPS AS (
              SELECT
                     a.DOC_ID
                   , o.DEPT_CD
                   , o.DOC_TYPE
                   , o.DRAFT_TS
                   , a.SUBMIT_NO
                   , a.SEQ
                   , a.APPROVER_ID
                   , COALESCE(a.DELEGATE_ID, a.APPROVER_ID) AS ACTOR_ID
                   , a.ACT_CD
                   , a.ACT_TS
                   , MAX(a.ACT_TS) OVER (PARTITION BY a.DOC_ID ORDER BY a.SUBMIT_NO, a.SEQ ROWS BETWEEN UNBOUNDED PRECEDING AND 1 PRECEDING) AS PREV_TS
                   , LAG(a.ACT_CD) OVER (PARTITION BY a.DOC_ID, a.SUBMIT_NO ORDER BY a.SEQ) AS PREV_ACT_CD
                   , MAX(a.SUBMIT_NO) OVER (PARTITION BY a.DOC_ID) AS LAST_SUBMIT_NO
                FROM APPR_DOC o
                   , APPR_LINE a
               WHERE a.DOC_ID = o.DOC_ID
                 AND o.DRAFT_TS >= TO_DATE(:fromDt, 'YYYY-MM-DD')
                 AND o.DRAFT_TS < TO_DATE(:toDt, 'YYYY-MM-DD') + INTERVAL '1' DAY
          ), STATED AS (
              SELECT
                     s.DOC_ID
                   , s.DEPT_CD
                   , s.DOC_TYPE
                   , s.DRAFT_TS
                   , s.SUBMIT_NO
                   , s.LAST_SUBMIT_NO
                   , s.SEQ
                   , s.APPROVER_ID
                   , s.ACTOR_ID
                   , s.ACT_CD
                   , s.ACT_TS
                   , COALESCE(s.PREV_TS, s.DRAFT_TS) AS START_TS
                   , CASE
                          WHEN s.ACT_CD IS NOT NULL THEN 'DONE'
                          WHEN s.SEQ = 1 OR s.PREV_ACT_CD = 'APPROVE' THEN 'WAIT'
                          ELSE 'NONE'
                     END AS STEP_STATE
                   , (SELECT
                             COUNT(*)
                        FROM WORK_CAL c
                       WHERE c.WORK_YN = 1
                         AND c.CAL_DT > CAST(COALESCE(s.PREV_TS, s.DRAFT_TS) AS DATE)
                         AND c.CAL_DT <= COALESCE(CAST(s.ACT_TS AS DATE), TO_DATE(:baseDt, 'YYYY-MM-DD'))) AS BIZ_DAYS
                FROM STEPS s
          ), DETAIL AS (
              SELECT
                     t.DOC_ID
                   , t.DEPT_CD
                   , t.DOC_TYPE
                   , t.DRAFT_TS
                   , t.SUBMIT_NO
                   , t.LAST_SUBMIT_NO
                   , t.SEQ
                   , t.APPROVER_ID
                   , t.ACTOR_ID
                   , t.ACT_CD
                   , t.START_TS
                   , t.ACT_TS
                   , t.STEP_STATE
                   , CASE WHEN t.STEP_STATE = 'NONE' THEN NULL ELSE t.BIZ_DAYS END AS BIZ_DAYS
                   , CASE WHEN t.STEP_STATE <> 'NONE' AND t.BIZ_DAYS > COALESCE(:slaDays, 2) THEN 'Y' ELSE 'N' END AS LATE_YN
                FROM STATED t
          ), DOCS AS (
              SELECT
                     x.DOC_ID
                   , x.DEPT_CD
                   , x.DOC_TYPE
                   , x.DRAFT_TS
                   , MAX(x.LAST_SUBMIT_NO) AS SUBMIT_CNT
                   , CASE
                          WHEN SUM(CASE WHEN x.SUBMIT_NO = x.LAST_SUBMIT_NO AND x.ACT_CD = 'REJECT' THEN 1 ELSE 0 END) > 0 THEN 'REJECTED'
                          WHEN SUM(CASE WHEN x.SUBMIT_NO = x.LAST_SUBMIT_NO AND (x.ACT_CD IS NULL OR x.ACT_CD <> 'APPROVE') THEN 1 ELSE 0 END) = 0 THEN 'DONE'
                          ELSE 'IN_PROGRESS'
                     END AS DOC_STATE
                   , MAX(CASE WHEN x.SUBMIT_NO = x.LAST_SUBMIT_NO THEN x.LATE_YN END) AS LATE_YN
                   , MAX(x.ACT_TS) AS LAST_ACT_TS
                FROM DETAIL x
               GROUP BY
                     x.DOC_ID
                   , x.DEPT_CD
                   , x.DOC_TYPE
                   , x.DRAFT_TS
          )
          SELECT
                 t.ACTOR_ID
               , COUNT(*) AS STEP_CNT
               , SUM(CASE WHEN t.STEP_STATE = 'WAIT' THEN 1 ELSE 0 END) AS WAIT_CNT
               , SUM(CASE WHEN t.LATE_YN = 'Y' THEN 1 ELSE 0 END) AS LATE_CNT
               , ROUND(AVG(t.BIZ_DAYS), 1) AS AVG_BIZ_DAYS
               , MAX(t.BIZ_DAYS) AS MAX_BIZ_DAYS
               , SUM(CASE WHEN t.ACTOR_ID <> t.APPROVER_ID THEN 1 ELSE 0 END) AS DELEGATED_CNT
               , RANK() OVER (ORDER BY SUM(CASE WHEN t.LATE_YN = 'Y' THEN 1 ELSE 0 END) DESC) AS LATE_RANK
            FROM DETAIL t
           WHERE t.STEP_STATE <> 'NONE'
           GROUP BY
                 t.ACTOR_ID
           ORDER BY
                 LATE_RANK
               , t.ACTOR_ID"""),
      ex(BIZ_APPROVAL, "문서 유형별 처리 영업일 (완료 문서, 기안 → 마지막 승인)", "완료된 문서만, 기안일 다음 날부터 마지막 승인일까지 영업일. 재상신이 있으면 처음 기안부터 셉니다.",
          """
          -- [기준]
          -- 1. 대상 문서: 기안 시각(DRAFT_TS)이 :fromDt ~ :toDt 안. 반려 뒤 다시 올리면 상신 회차(SUBMIT_NO)가 늘어난다.
          -- 2. 단계 상태: 처리됨(ACT_CD 있음) / 대기(처리 안 됐고 첫 순번이거나 같은 회차 앞 순번이 승인) / 시작 전(그 밖, 시간 계산 안 함).
          -- 3. 단계 시작 = 같은 문서에서 그보다 앞서 처리된 마지막 시각(반려 뒤 재상신 첫 순번은 반려 시각), 없으면 기안 시각.
          -- 4. 걸린 영업일 = 시작일 다음 날부터 처리일(대기는 기준일 :baseDt)까지 영업일 달력(WORK_CAL.WORK_YN = 1)의 날 수. 같은 날 처리는 0.
          -- 5. 기한: 단계마다 :slaDays 영업일. 넘으면 지연. 실제 처리자 = 위임자(DELEGATE_ID)가 있으면 그 사람.
          -- 6. 문서 판정은 마지막 상신 회차만: 반려(REJECT 있음) / 완료(모든 순번 승인) / 진행.
          WITH STEPS AS (
              SELECT
                     a.DOC_ID
                   , o.DEPT_CD
                   , o.DOC_TYPE
                   , o.DRAFT_TS
                   , a.SUBMIT_NO
                   , a.SEQ
                   , a.APPROVER_ID
                   , COALESCE(a.DELEGATE_ID, a.APPROVER_ID) AS ACTOR_ID
                   , a.ACT_CD
                   , a.ACT_TS
                   , MAX(a.ACT_TS) OVER (PARTITION BY a.DOC_ID ORDER BY a.SUBMIT_NO, a.SEQ ROWS BETWEEN UNBOUNDED PRECEDING AND 1 PRECEDING) AS PREV_TS
                   , LAG(a.ACT_CD) OVER (PARTITION BY a.DOC_ID, a.SUBMIT_NO ORDER BY a.SEQ) AS PREV_ACT_CD
                   , MAX(a.SUBMIT_NO) OVER (PARTITION BY a.DOC_ID) AS LAST_SUBMIT_NO
                FROM APPR_DOC o
                   , APPR_LINE a
               WHERE a.DOC_ID = o.DOC_ID
                 AND o.DRAFT_TS >= TO_DATE(:fromDt, 'YYYY-MM-DD')
                 AND o.DRAFT_TS < TO_DATE(:toDt, 'YYYY-MM-DD') + INTERVAL '1' DAY
          ), STATED AS (
              SELECT
                     s.DOC_ID
                   , s.DEPT_CD
                   , s.DOC_TYPE
                   , s.DRAFT_TS
                   , s.SUBMIT_NO
                   , s.LAST_SUBMIT_NO
                   , s.SEQ
                   , s.APPROVER_ID
                   , s.ACTOR_ID
                   , s.ACT_CD
                   , s.ACT_TS
                   , COALESCE(s.PREV_TS, s.DRAFT_TS) AS START_TS
                   , CASE
                          WHEN s.ACT_CD IS NOT NULL THEN 'DONE'
                          WHEN s.SEQ = 1 OR s.PREV_ACT_CD = 'APPROVE' THEN 'WAIT'
                          ELSE 'NONE'
                     END AS STEP_STATE
                   , (SELECT
                             COUNT(*)
                        FROM WORK_CAL c
                       WHERE c.WORK_YN = 1
                         AND c.CAL_DT > TRUNC(COALESCE(s.PREV_TS, s.DRAFT_TS))
                         AND c.CAL_DT <= COALESCE(TRUNC(s.ACT_TS), TO_DATE(:baseDt, 'YYYY-MM-DD'))) AS BIZ_DAYS
                FROM STEPS s
          ), DETAIL AS (
              SELECT
                     t.DOC_ID
                   , t.DEPT_CD
                   , t.DOC_TYPE
                   , t.DRAFT_TS
                   , t.SUBMIT_NO
                   , t.LAST_SUBMIT_NO
                   , t.SEQ
                   , t.APPROVER_ID
                   , t.ACTOR_ID
                   , t.ACT_CD
                   , t.START_TS
                   , t.ACT_TS
                   , t.STEP_STATE
                   , CASE WHEN t.STEP_STATE = 'NONE' THEN NULL ELSE t.BIZ_DAYS END AS BIZ_DAYS
                   , CASE WHEN t.STEP_STATE <> 'NONE' AND t.BIZ_DAYS > COALESCE(TO_NUMBER(:slaDays), 2) THEN 'Y' ELSE 'N' END AS LATE_YN
                FROM STATED t
          ), DOCS AS (
              SELECT
                     x.DOC_ID
                   , x.DEPT_CD
                   , x.DOC_TYPE
                   , x.DRAFT_TS
                   , MAX(x.LAST_SUBMIT_NO) AS SUBMIT_CNT
                   , CASE
                          WHEN SUM(CASE WHEN x.SUBMIT_NO = x.LAST_SUBMIT_NO AND x.ACT_CD = 'REJECT' THEN 1 ELSE 0 END) > 0 THEN 'REJECTED'
                          WHEN SUM(CASE WHEN x.SUBMIT_NO = x.LAST_SUBMIT_NO AND (x.ACT_CD IS NULL OR x.ACT_CD <> 'APPROVE') THEN 1 ELSE 0 END) = 0 THEN 'DONE'
                          ELSE 'IN_PROGRESS'
                     END AS DOC_STATE
                   , MAX(CASE WHEN x.SUBMIT_NO = x.LAST_SUBMIT_NO THEN x.LATE_YN END) AS LATE_YN
                   , MAX(x.ACT_TS) AS LAST_ACT_TS
                FROM DETAIL x
               GROUP BY
                     x.DOC_ID
                   , x.DEPT_CD
                   , x.DOC_TYPE
                   , x.DRAFT_TS
          ), DONE_DAYS AS (
              SELECT
                     w.DOC_TYPE
                   , w.DOC_ID
                   , (SELECT
                             COUNT(*)
                        FROM WORK_CAL c
                       WHERE c.WORK_YN = 1
                         AND c.CAL_DT > TRUNC(w.DRAFT_TS)
                         AND c.CAL_DT <= TRUNC(w.LAST_ACT_TS)) AS BIZ_DAYS
                FROM DOCS w
               WHERE w.DOC_STATE = 'DONE'
          )
          SELECT
                 x.DOC_TYPE
               , COUNT(*) AS DOC_CNT
               , ROUND(AVG(x.BIZ_DAYS), 1) AS AVG_BIZ_DAYS
               , MIN(x.BIZ_DAYS) AS MIN_BIZ_DAYS
               , MAX(x.BIZ_DAYS) AS MAX_BIZ_DAYS
            FROM DONE_DAYS x
           GROUP BY
                 x.DOC_TYPE
           ORDER BY
                 x.DOC_TYPE""",
          """
          -- [기준]
          -- 1. 대상 문서: 기안 시각(DRAFT_TS)이 :fromDt ~ :toDt 안. 반려 뒤 다시 올리면 상신 회차(SUBMIT_NO)가 늘어난다.
          -- 2. 단계 상태: 처리됨(ACT_CD 있음) / 대기(처리 안 됐고 첫 순번이거나 같은 회차 앞 순번이 승인) / 시작 전(그 밖, 시간 계산 안 함).
          -- 3. 단계 시작 = 같은 문서에서 그보다 앞서 처리된 마지막 시각(반려 뒤 재상신 첫 순번은 반려 시각), 없으면 기안 시각.
          -- 4. 걸린 영업일 = 시작일 다음 날부터 처리일(대기는 기준일 :baseDt)까지 영업일 달력(WORK_CAL.WORK_YN = 1)의 날 수. 같은 날 처리는 0.
          -- 5. 기한: 단계마다 :slaDays 영업일. 넘으면 지연. 실제 처리자 = 위임자(DELEGATE_ID)가 있으면 그 사람.
          -- 6. 문서 판정은 마지막 상신 회차만: 반려(REJECT 있음) / 완료(모든 순번 승인) / 진행.
          WITH STEPS AS (
              SELECT
                     a.DOC_ID
                   , o.DEPT_CD
                   , o.DOC_TYPE
                   , o.DRAFT_TS
                   , a.SUBMIT_NO
                   , a.SEQ
                   , a.APPROVER_ID
                   , COALESCE(a.DELEGATE_ID, a.APPROVER_ID) AS ACTOR_ID
                   , a.ACT_CD
                   , a.ACT_TS
                   , MAX(a.ACT_TS) OVER (PARTITION BY a.DOC_ID ORDER BY a.SUBMIT_NO, a.SEQ ROWS BETWEEN UNBOUNDED PRECEDING AND 1 PRECEDING) AS PREV_TS
                   , LAG(a.ACT_CD) OVER (PARTITION BY a.DOC_ID, a.SUBMIT_NO ORDER BY a.SEQ) AS PREV_ACT_CD
                   , MAX(a.SUBMIT_NO) OVER (PARTITION BY a.DOC_ID) AS LAST_SUBMIT_NO
                FROM APPR_DOC o
                   , APPR_LINE a
               WHERE a.DOC_ID = o.DOC_ID
                 AND o.DRAFT_TS >= TO_DATE(:fromDt, 'YYYY-MM-DD')
                 AND o.DRAFT_TS < TO_DATE(:toDt, 'YYYY-MM-DD') + INTERVAL '1' DAY
          ), STATED AS (
              SELECT
                     s.DOC_ID
                   , s.DEPT_CD
                   , s.DOC_TYPE
                   , s.DRAFT_TS
                   , s.SUBMIT_NO
                   , s.LAST_SUBMIT_NO
                   , s.SEQ
                   , s.APPROVER_ID
                   , s.ACTOR_ID
                   , s.ACT_CD
                   , s.ACT_TS
                   , COALESCE(s.PREV_TS, s.DRAFT_TS) AS START_TS
                   , CASE
                          WHEN s.ACT_CD IS NOT NULL THEN 'DONE'
                          WHEN s.SEQ = 1 OR s.PREV_ACT_CD = 'APPROVE' THEN 'WAIT'
                          ELSE 'NONE'
                     END AS STEP_STATE
                   , (SELECT
                             COUNT(*)
                        FROM WORK_CAL c
                       WHERE c.WORK_YN = 1
                         AND c.CAL_DT > CAST(COALESCE(s.PREV_TS, s.DRAFT_TS) AS DATE)
                         AND c.CAL_DT <= COALESCE(CAST(s.ACT_TS AS DATE), TO_DATE(:baseDt, 'YYYY-MM-DD'))) AS BIZ_DAYS
                FROM STEPS s
          ), DETAIL AS (
              SELECT
                     t.DOC_ID
                   , t.DEPT_CD
                   , t.DOC_TYPE
                   , t.DRAFT_TS
                   , t.SUBMIT_NO
                   , t.LAST_SUBMIT_NO
                   , t.SEQ
                   , t.APPROVER_ID
                   , t.ACTOR_ID
                   , t.ACT_CD
                   , t.START_TS
                   , t.ACT_TS
                   , t.STEP_STATE
                   , CASE WHEN t.STEP_STATE = 'NONE' THEN NULL ELSE t.BIZ_DAYS END AS BIZ_DAYS
                   , CASE WHEN t.STEP_STATE <> 'NONE' AND t.BIZ_DAYS > COALESCE(:slaDays, 2) THEN 'Y' ELSE 'N' END AS LATE_YN
                FROM STATED t
          ), DOCS AS (
              SELECT
                     x.DOC_ID
                   , x.DEPT_CD
                   , x.DOC_TYPE
                   , x.DRAFT_TS
                   , MAX(x.LAST_SUBMIT_NO) AS SUBMIT_CNT
                   , CASE
                          WHEN SUM(CASE WHEN x.SUBMIT_NO = x.LAST_SUBMIT_NO AND x.ACT_CD = 'REJECT' THEN 1 ELSE 0 END) > 0 THEN 'REJECTED'
                          WHEN SUM(CASE WHEN x.SUBMIT_NO = x.LAST_SUBMIT_NO AND (x.ACT_CD IS NULL OR x.ACT_CD <> 'APPROVE') THEN 1 ELSE 0 END) = 0 THEN 'DONE'
                          ELSE 'IN_PROGRESS'
                     END AS DOC_STATE
                   , MAX(CASE WHEN x.SUBMIT_NO = x.LAST_SUBMIT_NO THEN x.LATE_YN END) AS LATE_YN
                   , MAX(x.ACT_TS) AS LAST_ACT_TS
                FROM DETAIL x
               GROUP BY
                     x.DOC_ID
                   , x.DEPT_CD
                   , x.DOC_TYPE
                   , x.DRAFT_TS
          ), DONE_DAYS AS (
              SELECT
                     w.DOC_TYPE
                   , w.DOC_ID
                   , (SELECT
                             COUNT(*)
                        FROM WORK_CAL c
                       WHERE c.WORK_YN = 1
                         AND c.CAL_DT > CAST(w.DRAFT_TS AS DATE)
                         AND c.CAL_DT <= CAST(w.LAST_ACT_TS AS DATE)) AS BIZ_DAYS
                FROM DOCS w
               WHERE w.DOC_STATE = 'DONE'
          )
          SELECT
                 x.DOC_TYPE
               , COUNT(*) AS DOC_CNT
               , ROUND(AVG(x.BIZ_DAYS), 1) AS AVG_BIZ_DAYS
               , MIN(x.BIZ_DAYS) AS MIN_BIZ_DAYS
               , MAX(x.BIZ_DAYS) AS MAX_BIZ_DAYS
            FROM DONE_DAYS x
           GROUP BY
                 x.DOC_TYPE
           ORDER BY
                 x.DOC_TYPE"""),
      ex(BIZ_APPROVAL, "점검: 앞 순번이 안 끝났는데 뒤 순번이 처리된 결재", "같은 회차에서 앞 순번이 승인 전(미처리 · 반려)인데 뒤 순번에 처리 기록이 있는 줄. 결재선이 순서대로 안 돈 것이라 기한 계산이 틀어집니다.",
          """
          -- [기준]
          -- 1. 대상 문서: 기안 시각(DRAFT_TS)이 :fromDt ~ :toDt 안. 반려 뒤 다시 올리면 상신 회차(SUBMIT_NO)가 늘어난다.
          -- 2. 단계 상태: 처리됨(ACT_CD 있음) / 대기(처리 안 됐고 첫 순번이거나 같은 회차 앞 순번이 승인) / 시작 전(그 밖, 시간 계산 안 함).
          SELECT
                 b.DOC_ID
               , b.SUBMIT_NO
               , b.SEQ
               , b.ACT_CD
               , b.ACT_TS
               , a.SEQ AS PREV_SEQ
               , a.ACT_CD AS PREV_ACT_CD
            FROM APPR_LINE a
               , APPR_LINE b
           WHERE b.DOC_ID = a.DOC_ID
             AND b.SUBMIT_NO = a.SUBMIT_NO
             AND b.SEQ = a.SEQ + 1
             AND b.ACT_CD IS NOT NULL
             AND (a.ACT_CD IS NULL OR a.ACT_CD <> 'APPROVE')
           ORDER BY
                 b.DOC_ID
               , b.SUBMIT_NO
               , b.SEQ""",
          """
          -- [기준]
          -- 1. 대상 문서: 기안 시각(DRAFT_TS)이 :fromDt ~ :toDt 안. 반려 뒤 다시 올리면 상신 회차(SUBMIT_NO)가 늘어난다.
          -- 2. 단계 상태: 처리됨(ACT_CD 있음) / 대기(처리 안 됐고 첫 순번이거나 같은 회차 앞 순번이 승인) / 시작 전(그 밖, 시간 계산 안 함).
          SELECT
                 b.DOC_ID
               , b.SUBMIT_NO
               , b.SEQ
               , b.ACT_CD
               , b.ACT_TS
               , a.SEQ AS PREV_SEQ
               , a.ACT_CD AS PREV_ACT_CD
            FROM APPR_LINE a
               , APPR_LINE b
           WHERE b.DOC_ID = a.DOC_ID
             AND b.SUBMIT_NO = a.SUBMIT_NO
             AND b.SEQ = a.SEQ + 1
             AND b.ACT_CD IS NOT NULL
             AND (a.ACT_CD IS NULL OR a.ACT_CD <> 'APPROVE')
           ORDER BY
                 b.DOC_ID
               , b.SUBMIT_NO
               , b.SEQ"""),
      ex(BIZ_BOM, "정전개 (기준일 유효 BOM · 손실률 · 팬텀 건너뜀)", "완제품(:topNo) :qty 개를 만들 때 들어가는 품목을 단계 · 경로 · 소요량으로. 같은 품목이 여러 경로로 들어가면 줄이 따로 나옵니다.",
          """
          -- [기준]
          -- 1. 기준일(:baseDt)에 유효한 BOM 줄만: VALID_FROM <= 기준일 < VALID_TO (VALID_TO 가 비면 끝없음).
          -- 2. 사용 중지 품목(ITEM.USE_YN = 0)은 자품목에서 빼고 그 아래로도 내려가지 않는다.
          -- 3. 소요량 = 상위 소요량 × QTY_PER ÷ (1 − LOSS_RATE). 단계마다 소수 6자리로 맞춘다.
          -- 4. 팬텀(ITEM_TYPE = 'PH')은 목록에 보이지 않지만 그 아래는 펼친다.
          -- 5. 최대 10단계, 같은 경로에 이미 나온 품목이 다시 나오면(순환) 그 줄에서 멈춘다.
          WITH TREE (ROOT_NO, LVL, PARENT_NO, ITEM_NO, QTY_PER, PATH, REQ_QTY) AS (
              SELECT
                     b.PARENT_NO
                   , 1
                   , b.PARENT_NO
                   , b.CHILD_NO
                   , b.QTY_PER
                   , CAST('/' || b.PARENT_NO || '/' || b.CHILD_NO || '/' AS VARCHAR2(4000))
                   , CAST(COALESCE(TO_NUMBER(:qty), 1) * b.QTY_PER / (1 - b.LOSS_RATE) AS NUMBER(18, 6))
                FROM ITEM r
                   , BOM b
                   , ITEM c
               WHERE r.ITEM_NO = :topNo
                 AND b.PARENT_NO = r.ITEM_NO
                 AND c.ITEM_NO = b.CHILD_NO
                 AND c.USE_YN = 1
                 AND b.VALID_FROM <= TO_DATE(:baseDt, 'YYYY-MM-DD')
                 AND (b.VALID_TO IS NULL OR b.VALID_TO > TO_DATE(:baseDt, 'YYYY-MM-DD'))
               UNION ALL
              SELECT
                     t.ROOT_NO
                   , t.LVL + 1
                   , b.PARENT_NO
                   , b.CHILD_NO
                   , b.QTY_PER
                   , CAST(t.PATH || b.CHILD_NO || '/' AS VARCHAR2(4000))
                   , CAST(t.REQ_QTY * b.QTY_PER / (1 - b.LOSS_RATE) AS NUMBER(18, 6))
                FROM TREE t
                   , BOM b
                   , ITEM c
               WHERE b.PARENT_NO = t.ITEM_NO
                 AND c.ITEM_NO = b.CHILD_NO
                 AND c.USE_YN = 1
                 AND b.VALID_FROM <= TO_DATE(:baseDt, 'YYYY-MM-DD')
                 AND (b.VALID_TO IS NULL OR b.VALID_TO > TO_DATE(:baseDt, 'YYYY-MM-DD'))
                 AND t.LVL < 10
                 AND t.PATH NOT LIKE '%/' || b.CHILD_NO || '/%'
          )
          SELECT
                 t.LVL
               , t.PARENT_NO
               , t.ITEM_NO
               , i.ITEM_NAME
               , i.PROC_TYPE
               , t.QTY_PER
               , ROUND(t.REQ_QTY, 3) AS REQ_QTY
               , t.PATH
            FROM TREE t
               , ITEM i
           WHERE i.ITEM_NO = t.ITEM_NO
             AND i.ITEM_TYPE <> 'PH'
           ORDER BY
                 t.PATH""",
          """
          -- [기준]
          -- 1. 기준일(:baseDt)에 유효한 BOM 줄만: VALID_FROM <= 기준일 < VALID_TO (VALID_TO 가 비면 끝없음).
          -- 2. 사용 중지 품목(ITEM.USE_YN = 0)은 자품목에서 빼고 그 아래로도 내려가지 않는다.
          -- 3. 소요량 = 상위 소요량 × QTY_PER ÷ (1 − LOSS_RATE). 단계마다 소수 6자리로 맞춘다.
          -- 4. 팬텀(ITEM_TYPE = 'PH')은 목록에 보이지 않지만 그 아래는 펼친다.
          -- 5. 최대 10단계, 같은 경로에 이미 나온 품목이 다시 나오면(순환) 그 줄에서 멈춘다.
          WITH RECURSIVE TREE (ROOT_NO, LVL, PARENT_NO, ITEM_NO, QTY_PER, PATH, REQ_QTY) AS (
              SELECT
                     b.PARENT_NO
                   , 1
                   , b.PARENT_NO
                   , b.CHILD_NO
                   , b.QTY_PER
                   , CAST('/' || b.PARENT_NO || '/' || b.CHILD_NO || '/' AS VARCHAR(4000))
                   , CAST(COALESCE(:qty, 1) * b.QTY_PER / (1 - b.LOSS_RATE) AS NUMERIC(18, 6))
                FROM ITEM r
                   , BOM b
                   , ITEM c
               WHERE r.ITEM_NO = :topNo
                 AND b.PARENT_NO = r.ITEM_NO
                 AND c.ITEM_NO = b.CHILD_NO
                 AND c.USE_YN = 1
                 AND b.VALID_FROM <= TO_DATE(:baseDt, 'YYYY-MM-DD')
                 AND (b.VALID_TO IS NULL OR b.VALID_TO > TO_DATE(:baseDt, 'YYYY-MM-DD'))
               UNION ALL
              SELECT
                     t.ROOT_NO
                   , t.LVL + 1
                   , b.PARENT_NO
                   , b.CHILD_NO
                   , b.QTY_PER
                   , CAST(t.PATH || b.CHILD_NO || '/' AS VARCHAR(4000))
                   , CAST(t.REQ_QTY * b.QTY_PER / (1 - b.LOSS_RATE) AS NUMERIC(18, 6))
                FROM TREE t
                   , BOM b
                   , ITEM c
               WHERE b.PARENT_NO = t.ITEM_NO
                 AND c.ITEM_NO = b.CHILD_NO
                 AND c.USE_YN = 1
                 AND b.VALID_FROM <= TO_DATE(:baseDt, 'YYYY-MM-DD')
                 AND (b.VALID_TO IS NULL OR b.VALID_TO > TO_DATE(:baseDt, 'YYYY-MM-DD'))
                 AND t.LVL < 10
                 AND t.PATH NOT LIKE '%/' || b.CHILD_NO || '/%'
          )
          SELECT
                 t.LVL
               , t.PARENT_NO
               , t.ITEM_NO
               , i.ITEM_NAME
               , i.PROC_TYPE
               , t.QTY_PER
               , ROUND(t.REQ_QTY, 3) AS REQ_QTY
               , t.PATH
            FROM TREE t
               , ITEM i
           WHERE i.ITEM_NO = t.ITEM_NO
             AND i.ITEM_TYPE <> 'PH'
           ORDER BY
                 t.PATH"""),
      ex(BIZ_BOM, "구매품 총소요량 (같은 품목은 경로를 합쳐서)", "정전개 결과 중 구매품(PROC_TYPE = BUY)만, 품목별로 모든 경로의 소요량을 더합니다. 구매 요청 수량의 기초입니다.",
          """
          -- [기준]
          -- 1. 기준일(:baseDt)에 유효한 BOM 줄만: VALID_FROM <= 기준일 < VALID_TO (VALID_TO 가 비면 끝없음).
          -- 2. 사용 중지 품목(ITEM.USE_YN = 0)은 자품목에서 빼고 그 아래로도 내려가지 않는다.
          -- 3. 소요량 = 상위 소요량 × QTY_PER ÷ (1 − LOSS_RATE). 단계마다 소수 6자리로 맞춘다.
          -- 4. 팬텀(ITEM_TYPE = 'PH')은 목록에 보이지 않지만 그 아래는 펼친다.
          -- 5. 최대 10단계, 같은 경로에 이미 나온 품목이 다시 나오면(순환) 그 줄에서 멈춘다.
          WITH TREE (ROOT_NO, LVL, PARENT_NO, ITEM_NO, QTY_PER, PATH, REQ_QTY) AS (
              SELECT
                     b.PARENT_NO
                   , 1
                   , b.PARENT_NO
                   , b.CHILD_NO
                   , b.QTY_PER
                   , CAST('/' || b.PARENT_NO || '/' || b.CHILD_NO || '/' AS VARCHAR2(4000))
                   , CAST(COALESCE(TO_NUMBER(:qty), 1) * b.QTY_PER / (1 - b.LOSS_RATE) AS NUMBER(18, 6))
                FROM ITEM r
                   , BOM b
                   , ITEM c
               WHERE r.ITEM_NO = :topNo
                 AND b.PARENT_NO = r.ITEM_NO
                 AND c.ITEM_NO = b.CHILD_NO
                 AND c.USE_YN = 1
                 AND b.VALID_FROM <= TO_DATE(:baseDt, 'YYYY-MM-DD')
                 AND (b.VALID_TO IS NULL OR b.VALID_TO > TO_DATE(:baseDt, 'YYYY-MM-DD'))
               UNION ALL
              SELECT
                     t.ROOT_NO
                   , t.LVL + 1
                   , b.PARENT_NO
                   , b.CHILD_NO
                   , b.QTY_PER
                   , CAST(t.PATH || b.CHILD_NO || '/' AS VARCHAR2(4000))
                   , CAST(t.REQ_QTY * b.QTY_PER / (1 - b.LOSS_RATE) AS NUMBER(18, 6))
                FROM TREE t
                   , BOM b
                   , ITEM c
               WHERE b.PARENT_NO = t.ITEM_NO
                 AND c.ITEM_NO = b.CHILD_NO
                 AND c.USE_YN = 1
                 AND b.VALID_FROM <= TO_DATE(:baseDt, 'YYYY-MM-DD')
                 AND (b.VALID_TO IS NULL OR b.VALID_TO > TO_DATE(:baseDt, 'YYYY-MM-DD'))
                 AND t.LVL < 10
                 AND t.PATH NOT LIKE '%/' || b.CHILD_NO || '/%'
          )
          SELECT
                 t.ITEM_NO
               , i.ITEM_NAME
               , COUNT(*) AS PATH_CNT
               , ROUND(SUM(t.REQ_QTY), 3) AS TOTAL_REQ_QTY
            FROM TREE t
               , ITEM i
           WHERE i.ITEM_NO = t.ITEM_NO
             AND i.PROC_TYPE = 'BUY'
           GROUP BY
                 t.ITEM_NO
               , i.ITEM_NAME
           ORDER BY
                 t.ITEM_NO""",
          """
          -- [기준]
          -- 1. 기준일(:baseDt)에 유효한 BOM 줄만: VALID_FROM <= 기준일 < VALID_TO (VALID_TO 가 비면 끝없음).
          -- 2. 사용 중지 품목(ITEM.USE_YN = 0)은 자품목에서 빼고 그 아래로도 내려가지 않는다.
          -- 3. 소요량 = 상위 소요량 × QTY_PER ÷ (1 − LOSS_RATE). 단계마다 소수 6자리로 맞춘다.
          -- 4. 팬텀(ITEM_TYPE = 'PH')은 목록에 보이지 않지만 그 아래는 펼친다.
          -- 5. 최대 10단계, 같은 경로에 이미 나온 품목이 다시 나오면(순환) 그 줄에서 멈춘다.
          WITH RECURSIVE TREE (ROOT_NO, LVL, PARENT_NO, ITEM_NO, QTY_PER, PATH, REQ_QTY) AS (
              SELECT
                     b.PARENT_NO
                   , 1
                   , b.PARENT_NO
                   , b.CHILD_NO
                   , b.QTY_PER
                   , CAST('/' || b.PARENT_NO || '/' || b.CHILD_NO || '/' AS VARCHAR(4000))
                   , CAST(COALESCE(:qty, 1) * b.QTY_PER / (1 - b.LOSS_RATE) AS NUMERIC(18, 6))
                FROM ITEM r
                   , BOM b
                   , ITEM c
               WHERE r.ITEM_NO = :topNo
                 AND b.PARENT_NO = r.ITEM_NO
                 AND c.ITEM_NO = b.CHILD_NO
                 AND c.USE_YN = 1
                 AND b.VALID_FROM <= TO_DATE(:baseDt, 'YYYY-MM-DD')
                 AND (b.VALID_TO IS NULL OR b.VALID_TO > TO_DATE(:baseDt, 'YYYY-MM-DD'))
               UNION ALL
              SELECT
                     t.ROOT_NO
                   , t.LVL + 1
                   , b.PARENT_NO
                   , b.CHILD_NO
                   , b.QTY_PER
                   , CAST(t.PATH || b.CHILD_NO || '/' AS VARCHAR(4000))
                   , CAST(t.REQ_QTY * b.QTY_PER / (1 - b.LOSS_RATE) AS NUMERIC(18, 6))
                FROM TREE t
                   , BOM b
                   , ITEM c
               WHERE b.PARENT_NO = t.ITEM_NO
                 AND c.ITEM_NO = b.CHILD_NO
                 AND c.USE_YN = 1
                 AND b.VALID_FROM <= TO_DATE(:baseDt, 'YYYY-MM-DD')
                 AND (b.VALID_TO IS NULL OR b.VALID_TO > TO_DATE(:baseDt, 'YYYY-MM-DD'))
                 AND t.LVL < 10
                 AND t.PATH NOT LIKE '%/' || b.CHILD_NO || '/%'
          )
          SELECT
                 t.ITEM_NO
               , i.ITEM_NAME
               , COUNT(*) AS PATH_CNT
               , ROUND(SUM(t.REQ_QTY), 3) AS TOTAL_REQ_QTY
            FROM TREE t
               , ITEM i
           WHERE i.ITEM_NO = t.ITEM_NO
             AND i.PROC_TYPE = 'BUY'
           GROUP BY
                 t.ITEM_NO
               , i.ITEM_NAME
           ORDER BY
                 t.ITEM_NO"""),
      ex(BIZ_BOM, "생산 계획으로 부족 수량 (총소요 − 재고 − 발주 잔량)", "기간(:fromDt ~ :toDt) 생산 계획을 완제품별로 더해 BOM 을 펼치고, 구매품마다 총소요에서 재고와 발주 잔량을 뺀 부족 수량. 0 보다 큰 것만.",
          """
          -- [기준]
          -- 1. 기준일(:baseDt)에 유효한 BOM 줄만: VALID_FROM <= 기준일 < VALID_TO (VALID_TO 가 비면 끝없음).
          -- 2. 사용 중지 품목(ITEM.USE_YN = 0)은 자품목에서 빼고 그 아래로도 내려가지 않는다.
          -- 3. 소요량 = 상위 소요량 × QTY_PER ÷ (1 − LOSS_RATE). 단계마다 소수 6자리로 맞춘다.
          -- 4. 팬텀(ITEM_TYPE = 'PH')은 목록에 보이지 않지만 그 아래는 펼친다.
          -- 5. 최대 10단계, 같은 경로에 이미 나온 품목이 다시 나오면(순환) 그 줄에서 멈춘다.
          -- 6. 총소요 = 기간 생산 계획 합 기준 소요량. 부족 = 총소요 − 재고(STOCK_QTY) − 발주 잔량(OPEN_PO_QTY), 0 보다 큰 것만.
          WITH PLAN_SUM (ITEM_NO, PLAN_QTY) AS (
              SELECT
                     p.ITEM_NO
                   , SUM(p.PLAN_QTY)
                FROM PROD_PLAN p
               WHERE p.PLAN_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')
               GROUP BY
                     p.ITEM_NO
          ), TREE (ROOT_NO, LVL, PARENT_NO, ITEM_NO, QTY_PER, PATH, REQ_QTY) AS (
              SELECT
                     r.ITEM_NO
                   , 1
                   , b.PARENT_NO
                   , b.CHILD_NO
                   , b.QTY_PER
                   , CAST('/' || b.PARENT_NO || '/' || b.CHILD_NO || '/' AS VARCHAR2(4000))
                   , CAST(r.PLAN_QTY * b.QTY_PER / (1 - b.LOSS_RATE) AS NUMBER(18, 6))
                FROM PLAN_SUM r
                   , BOM b
                   , ITEM c
               WHERE b.PARENT_NO = r.ITEM_NO
                 AND c.ITEM_NO = b.CHILD_NO
                 AND c.USE_YN = 1
                 AND b.VALID_FROM <= TO_DATE(:baseDt, 'YYYY-MM-DD')
                 AND (b.VALID_TO IS NULL OR b.VALID_TO > TO_DATE(:baseDt, 'YYYY-MM-DD'))
               UNION ALL
              SELECT
                     t.ROOT_NO
                   , t.LVL + 1
                   , b.PARENT_NO
                   , b.CHILD_NO
                   , b.QTY_PER
                   , CAST(t.PATH || b.CHILD_NO || '/' AS VARCHAR2(4000))
                   , CAST(t.REQ_QTY * b.QTY_PER / (1 - b.LOSS_RATE) AS NUMBER(18, 6))
                FROM TREE t
                   , BOM b
                   , ITEM c
               WHERE b.PARENT_NO = t.ITEM_NO
                 AND c.ITEM_NO = b.CHILD_NO
                 AND c.USE_YN = 1
                 AND b.VALID_FROM <= TO_DATE(:baseDt, 'YYYY-MM-DD')
                 AND (b.VALID_TO IS NULL OR b.VALID_TO > TO_DATE(:baseDt, 'YYYY-MM-DD'))
                 AND t.LVL < 10
                 AND t.PATH NOT LIKE '%/' || b.CHILD_NO || '/%'
          )
          SELECT
                 t.ITEM_NO
               , ROUND(SUM(t.REQ_QTY), 3) AS GROSS_QTY
               , MAX(s.STOCK_QTY) AS STOCK_QTY
               , MAX(s.OPEN_PO_QTY) AS OPEN_PO_QTY
               , ROUND(SUM(t.REQ_QTY) - MAX(s.STOCK_QTY) - MAX(s.OPEN_PO_QTY), 3) AS SHORT_QTY
            FROM TREE t
               , ITEM i
               , ITEM_STOCK s
           WHERE i.ITEM_NO = t.ITEM_NO
             AND s.ITEM_NO = t.ITEM_NO
             AND i.PROC_TYPE = 'BUY'
           GROUP BY
                 t.ITEM_NO
          HAVING SUM(t.REQ_QTY) - MAX(s.STOCK_QTY) - MAX(s.OPEN_PO_QTY) > 0
           ORDER BY
                 SHORT_QTY DESC
               , t.ITEM_NO""",
          """
          -- [기준]
          -- 1. 기준일(:baseDt)에 유효한 BOM 줄만: VALID_FROM <= 기준일 < VALID_TO (VALID_TO 가 비면 끝없음).
          -- 2. 사용 중지 품목(ITEM.USE_YN = 0)은 자품목에서 빼고 그 아래로도 내려가지 않는다.
          -- 3. 소요량 = 상위 소요량 × QTY_PER ÷ (1 − LOSS_RATE). 단계마다 소수 6자리로 맞춘다.
          -- 4. 팬텀(ITEM_TYPE = 'PH')은 목록에 보이지 않지만 그 아래는 펼친다.
          -- 5. 최대 10단계, 같은 경로에 이미 나온 품목이 다시 나오면(순환) 그 줄에서 멈춘다.
          -- 6. 총소요 = 기간 생산 계획 합 기준 소요량. 부족 = 총소요 − 재고(STOCK_QTY) − 발주 잔량(OPEN_PO_QTY), 0 보다 큰 것만.
          WITH RECURSIVE PLAN_SUM (ITEM_NO, PLAN_QTY) AS (
              SELECT
                     p.ITEM_NO
                   , SUM(p.PLAN_QTY)
                FROM PROD_PLAN p
               WHERE p.PLAN_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')
               GROUP BY
                     p.ITEM_NO
          ), TREE (ROOT_NO, LVL, PARENT_NO, ITEM_NO, QTY_PER, PATH, REQ_QTY) AS (
              SELECT
                     r.ITEM_NO
                   , 1
                   , b.PARENT_NO
                   , b.CHILD_NO
                   , b.QTY_PER
                   , CAST('/' || b.PARENT_NO || '/' || b.CHILD_NO || '/' AS VARCHAR(4000))
                   , CAST(r.PLAN_QTY * b.QTY_PER / (1 - b.LOSS_RATE) AS NUMERIC(18, 6))
                FROM PLAN_SUM r
                   , BOM b
                   , ITEM c
               WHERE b.PARENT_NO = r.ITEM_NO
                 AND c.ITEM_NO = b.CHILD_NO
                 AND c.USE_YN = 1
                 AND b.VALID_FROM <= TO_DATE(:baseDt, 'YYYY-MM-DD')
                 AND (b.VALID_TO IS NULL OR b.VALID_TO > TO_DATE(:baseDt, 'YYYY-MM-DD'))
               UNION ALL
              SELECT
                     t.ROOT_NO
                   , t.LVL + 1
                   , b.PARENT_NO
                   , b.CHILD_NO
                   , b.QTY_PER
                   , CAST(t.PATH || b.CHILD_NO || '/' AS VARCHAR(4000))
                   , CAST(t.REQ_QTY * b.QTY_PER / (1 - b.LOSS_RATE) AS NUMERIC(18, 6))
                FROM TREE t
                   , BOM b
                   , ITEM c
               WHERE b.PARENT_NO = t.ITEM_NO
                 AND c.ITEM_NO = b.CHILD_NO
                 AND c.USE_YN = 1
                 AND b.VALID_FROM <= TO_DATE(:baseDt, 'YYYY-MM-DD')
                 AND (b.VALID_TO IS NULL OR b.VALID_TO > TO_DATE(:baseDt, 'YYYY-MM-DD'))
                 AND t.LVL < 10
                 AND t.PATH NOT LIKE '%/' || b.CHILD_NO || '/%'
          )
          SELECT
                 t.ITEM_NO
               , ROUND(SUM(t.REQ_QTY), 3) AS GROSS_QTY
               , MAX(s.STOCK_QTY) AS STOCK_QTY
               , MAX(s.OPEN_PO_QTY) AS OPEN_PO_QTY
               , ROUND(SUM(t.REQ_QTY) - MAX(s.STOCK_QTY) - MAX(s.OPEN_PO_QTY), 3) AS SHORT_QTY
            FROM TREE t
               , ITEM i
               , ITEM_STOCK s
           WHERE i.ITEM_NO = t.ITEM_NO
             AND s.ITEM_NO = t.ITEM_NO
             AND i.PROC_TYPE = 'BUY'
           GROUP BY
                 t.ITEM_NO
          HAVING SUM(t.REQ_QTY) - MAX(s.STOCK_QTY) - MAX(s.OPEN_PO_QTY) > 0
           ORDER BY
                 SHORT_QTY DESC
               , t.ITEM_NO"""),
      ex(BIZ_BOM, "역전개 (이 부품이 들어가는 완제품까지, 기준일 유효)", "부품(:partNo)에서 위로 올라가 더 위가 없는 품목(완제품)까지. 완제품 1개에 이 부품이 몇 개 들어가는지(손실률 포함)도 함께.",
          """
          -- [기준]
          -- 1. 기준일(:baseDt)에 유효한 BOM 줄만: VALID_FROM <= 기준일 < VALID_TO (VALID_TO 가 비면 끝없음).
          -- 2. 사용 중지 품목(ITEM.USE_YN = 0)은 자품목에서 빼고 그 아래로도 내려가지 않는다.
          -- 3. 소요량 = 상위 소요량 × QTY_PER ÷ (1 − LOSS_RATE). 단계마다 소수 6자리로 맞춘다.
          -- 4. 팬텀(ITEM_TYPE = 'PH')은 목록에 보이지 않지만 그 아래는 펼친다.
          -- 5. 최대 10단계, 같은 경로에 이미 나온 품목이 다시 나오면(순환) 그 줄에서 멈춘다.
          WITH UP (LVL, ITEM_NO, PATH, PER_QTY) AS (
              SELECT
                     1
                   , b.PARENT_NO
                   , CAST('/' || b.CHILD_NO || '/' || b.PARENT_NO || '/' AS VARCHAR2(4000))
                   , CAST(b.QTY_PER / (1 - b.LOSS_RATE) AS NUMBER(18, 6))
                FROM BOM b
                   , ITEM c
               WHERE b.CHILD_NO = :partNo
                 AND c.ITEM_NO = b.PARENT_NO
                 AND c.USE_YN = 1
                 AND b.VALID_FROM <= TO_DATE(:baseDt, 'YYYY-MM-DD')
                 AND (b.VALID_TO IS NULL OR b.VALID_TO > TO_DATE(:baseDt, 'YYYY-MM-DD'))
               UNION ALL
              SELECT
                     u.LVL + 1
                   , b.PARENT_NO
                   , CAST(u.PATH || b.PARENT_NO || '/' AS VARCHAR2(4000))
                   , CAST(u.PER_QTY * b.QTY_PER / (1 - b.LOSS_RATE) AS NUMBER(18, 6))
                FROM UP u
                   , BOM b
                   , ITEM c
               WHERE b.CHILD_NO = u.ITEM_NO
                 AND c.ITEM_NO = b.PARENT_NO
                 AND c.USE_YN = 1
                 AND b.VALID_FROM <= TO_DATE(:baseDt, 'YYYY-MM-DD')
                 AND (b.VALID_TO IS NULL OR b.VALID_TO > TO_DATE(:baseDt, 'YYYY-MM-DD'))
                 AND u.LVL < 10
                 AND u.PATH NOT LIKE '%/' || b.PARENT_NO || '/%'
          )
          SELECT
                 u.ITEM_NO AS TOP_NO
               , i.ITEM_NAME
               , u.LVL
               , ROUND(u.PER_QTY, 3) AS QTY_PER_TOP
               , u.PATH
            FROM UP u
               , ITEM i
           WHERE i.ITEM_NO = u.ITEM_NO
             AND NOT EXISTS (SELECT 1
                               FROM BOM p
                              WHERE p.CHILD_NO = u.ITEM_NO
                                AND p.VALID_FROM <= TO_DATE(:baseDt, 'YYYY-MM-DD')
                                AND (p.VALID_TO IS NULL OR p.VALID_TO > TO_DATE(:baseDt, 'YYYY-MM-DD')))
           ORDER BY
                 u.ITEM_NO
               , u.PATH""",
          """
          -- [기준]
          -- 1. 기준일(:baseDt)에 유효한 BOM 줄만: VALID_FROM <= 기준일 < VALID_TO (VALID_TO 가 비면 끝없음).
          -- 2. 사용 중지 품목(ITEM.USE_YN = 0)은 자품목에서 빼고 그 아래로도 내려가지 않는다.
          -- 3. 소요량 = 상위 소요량 × QTY_PER ÷ (1 − LOSS_RATE). 단계마다 소수 6자리로 맞춘다.
          -- 4. 팬텀(ITEM_TYPE = 'PH')은 목록에 보이지 않지만 그 아래는 펼친다.
          -- 5. 최대 10단계, 같은 경로에 이미 나온 품목이 다시 나오면(순환) 그 줄에서 멈춘다.
          WITH RECURSIVE UP (LVL, ITEM_NO, PATH, PER_QTY) AS (
              SELECT
                     1
                   , b.PARENT_NO
                   , CAST('/' || b.CHILD_NO || '/' || b.PARENT_NO || '/' AS VARCHAR(4000))
                   , CAST(b.QTY_PER / (1 - b.LOSS_RATE) AS NUMERIC(18, 6))
                FROM BOM b
                   , ITEM c
               WHERE b.CHILD_NO = :partNo
                 AND c.ITEM_NO = b.PARENT_NO
                 AND c.USE_YN = 1
                 AND b.VALID_FROM <= TO_DATE(:baseDt, 'YYYY-MM-DD')
                 AND (b.VALID_TO IS NULL OR b.VALID_TO > TO_DATE(:baseDt, 'YYYY-MM-DD'))
               UNION ALL
              SELECT
                     u.LVL + 1
                   , b.PARENT_NO
                   , CAST(u.PATH || b.PARENT_NO || '/' AS VARCHAR(4000))
                   , CAST(u.PER_QTY * b.QTY_PER / (1 - b.LOSS_RATE) AS NUMERIC(18, 6))
                FROM UP u
                   , BOM b
                   , ITEM c
               WHERE b.CHILD_NO = u.ITEM_NO
                 AND c.ITEM_NO = b.PARENT_NO
                 AND c.USE_YN = 1
                 AND b.VALID_FROM <= TO_DATE(:baseDt, 'YYYY-MM-DD')
                 AND (b.VALID_TO IS NULL OR b.VALID_TO > TO_DATE(:baseDt, 'YYYY-MM-DD'))
                 AND u.LVL < 10
                 AND u.PATH NOT LIKE '%/' || b.PARENT_NO || '/%'
          )
          SELECT
                 u.ITEM_NO AS TOP_NO
               , i.ITEM_NAME
               , u.LVL
               , ROUND(u.PER_QTY, 3) AS QTY_PER_TOP
               , u.PATH
            FROM UP u
               , ITEM i
           WHERE i.ITEM_NO = u.ITEM_NO
             AND NOT EXISTS (SELECT 1
                               FROM BOM p
                              WHERE p.CHILD_NO = u.ITEM_NO
                                AND p.VALID_FROM <= TO_DATE(:baseDt, 'YYYY-MM-DD')
                                AND (p.VALID_TO IS NULL OR p.VALID_TO > TO_DATE(:baseDt, 'YYYY-MM-DD')))
           ORDER BY
                 u.ITEM_NO
               , u.PATH"""),
      ex(BIZ_BOM, "점검: 순환 BOM (A → B → A)", "기준일 유효 BOM 을 모든 부모에서 펼쳐, 같은 경로에 이미 나온 품목이 다시 나오는 줄. 이런 BOM 은 전개가 끝나지 않습니다.",
          """
          -- [기준]
          -- 1. 기준일(:baseDt)에 유효한 BOM 줄만: VALID_FROM <= 기준일 < VALID_TO (VALID_TO 가 비면 끝없음).
          WITH WALK (START_NO, ITEM_NO, PATH, LVL) AS (
              SELECT
                     b.PARENT_NO
                   , b.CHILD_NO
                   , CAST('/' || b.PARENT_NO || '/' || b.CHILD_NO || '/' AS VARCHAR2(4000))
                   , 1
                FROM BOM b
               WHERE b.VALID_FROM <= TO_DATE(:baseDt, 'YYYY-MM-DD')
                 AND (b.VALID_TO IS NULL OR b.VALID_TO > TO_DATE(:baseDt, 'YYYY-MM-DD'))
               UNION ALL
              SELECT
                     w.START_NO
                   , b.CHILD_NO
                   , CAST(w.PATH || b.CHILD_NO || '/' AS VARCHAR2(4000))
                   , w.LVL + 1
                FROM WALK w
                   , BOM b
               WHERE b.PARENT_NO = w.ITEM_NO
                 AND b.VALID_FROM <= TO_DATE(:baseDt, 'YYYY-MM-DD')
                 AND (b.VALID_TO IS NULL OR b.VALID_TO > TO_DATE(:baseDt, 'YYYY-MM-DD'))
                 AND w.LVL < 20
                 AND w.ITEM_NO <> w.START_NO
          )
          SELECT DISTINCT
                 w.START_NO
               , w.PATH
            FROM WALK w
           WHERE w.ITEM_NO = w.START_NO
           ORDER BY
                 w.START_NO""",
          """
          -- [기준]
          -- 1. 기준일(:baseDt)에 유효한 BOM 줄만: VALID_FROM <= 기준일 < VALID_TO (VALID_TO 가 비면 끝없음).
          WITH RECURSIVE WALK (START_NO, ITEM_NO, PATH, LVL) AS (
              SELECT
                     b.PARENT_NO
                   , b.CHILD_NO
                   , CAST('/' || b.PARENT_NO || '/' || b.CHILD_NO || '/' AS VARCHAR(4000))
                   , 1
                FROM BOM b
               WHERE b.VALID_FROM <= TO_DATE(:baseDt, 'YYYY-MM-DD')
                 AND (b.VALID_TO IS NULL OR b.VALID_TO > TO_DATE(:baseDt, 'YYYY-MM-DD'))
               UNION ALL
              SELECT
                     w.START_NO
                   , b.CHILD_NO
                   , CAST(w.PATH || b.CHILD_NO || '/' AS VARCHAR(4000))
                   , w.LVL + 1
                FROM WALK w
                   , BOM b
               WHERE b.PARENT_NO = w.ITEM_NO
                 AND b.VALID_FROM <= TO_DATE(:baseDt, 'YYYY-MM-DD')
                 AND (b.VALID_TO IS NULL OR b.VALID_TO > TO_DATE(:baseDt, 'YYYY-MM-DD'))
                 AND w.LVL < 20
                 AND w.ITEM_NO <> w.START_NO
          )
          SELECT DISTINCT
                 w.START_NO
               , w.PATH
            FROM WALK w
           WHERE w.ITEM_NO = w.START_NO
           ORDER BY
                 w.START_NO"""),
      ex(BIZ_BOM, "점검: 같은 부모 · 자식의 효력 기간이 겹친 BOM 줄", "같은 부모 아래 같은 자품목이 기간이 겹쳐 두 줄 살아 있으면 그 기간에 소요량이 두 번 잡힙니다. 끝이 빈 줄은 끝없음으로 봅니다.",
          """
          -- [기준]
          -- 1. 기준일(:baseDt)에 유효한 BOM 줄만: VALID_FROM <= 기준일 < VALID_TO (VALID_TO 가 비면 끝없음).
          SELECT
                 a.PARENT_NO
               , a.CHILD_NO
               , a.QTY_PER AS A_QTY_PER
               , a.VALID_FROM AS A_FROM
               , a.VALID_TO AS A_TO
               , b.QTY_PER AS B_QTY_PER
               , b.VALID_FROM AS B_FROM
               , b.VALID_TO AS B_TO
            FROM BOM a
               , BOM b
           WHERE b.PARENT_NO = a.PARENT_NO
             AND b.CHILD_NO = a.CHILD_NO
             AND b.VALID_FROM > a.VALID_FROM
             AND (a.VALID_TO IS NULL OR a.VALID_TO > b.VALID_FROM)
           ORDER BY
                 a.PARENT_NO
               , a.CHILD_NO""",
          """
          -- [기준]
          -- 1. 기준일(:baseDt)에 유효한 BOM 줄만: VALID_FROM <= 기준일 < VALID_TO (VALID_TO 가 비면 끝없음).
          SELECT
                 a.PARENT_NO
               , a.CHILD_NO
               , a.QTY_PER AS A_QTY_PER
               , a.VALID_FROM AS A_FROM
               , a.VALID_TO AS A_TO
               , b.QTY_PER AS B_QTY_PER
               , b.VALID_FROM AS B_FROM
               , b.VALID_TO AS B_TO
            FROM BOM a
               , BOM b
           WHERE b.PARENT_NO = a.PARENT_NO
             AND b.CHILD_NO = a.CHILD_NO
             AND b.VALID_FROM > a.VALID_FROM
             AND (a.VALID_TO IS NULL OR a.VALID_TO > b.VALID_FROM)
           ORDER BY
                 a.PARENT_NO
               , a.CHILD_NO"""),
      ex(BIZ_3WAY, "발주 줄 매칭 판정 상세 (팝업)", "발주 줄마다 순입고 · 매입 수량 · 가중 매입 단가 · 판정 · 차이 금액. 요약 숫자를 누르면 :judge · :supplierId 를 더해 엽니다.",
          """
          -- [기준]
          -- 1. 대상: 발주일(PO_DT)이 :fromDt ~ :toDt 인 발주 줄. 입고 · 매입은 기준일(:baseDt)까지 것만.
          -- 2. 순입고 = 입고(GR_TYPE = 'IN') 합 − 반품(RETURN) 합.
          -- 3. 매입은 전기된 것(INV_STATUS = 'POSTED')만, 취소 송장은 뺀다. 매입 단가 = 매입 금액 합 ÷ 매입 수량 합(가중 평균).
          -- 4. 판정(위에서부터 먼저 맞는 것): 발주만(입고 · 매입 없음) WAIT / 입고 없이 매입 NO_GR / 매입 수량 > 순입고 QTY_OVER /
          --    매입 수량 < 순입고 NOT_INVOICED(미매입) / 단가 차이율 절댓값 > :priceTol %(비우면 2) PRICE_DIFF / 그 밖 MATCH.
          -- 5. 차이 금액 = 매입 금액 − 순입고 × 발주 단가. 미매입 나이 = 기준일 − 마지막 입고일.
          WITH GR_SUM AS (
              SELECT
                     g.PO_NO
                   , g.LINE_NO
                   , SUM(CASE WHEN g.GR_TYPE = 'IN' THEN g.GR_QTY ELSE 0 END) AS IN_QTY
                   , SUM(CASE WHEN g.GR_TYPE = 'RETURN' THEN g.GR_QTY ELSE 0 END) AS RETURN_QTY
                   , MAX(CASE WHEN g.GR_TYPE = 'IN' THEN g.GR_DT END) AS LAST_GR_DT
                FROM GR_HIST g
               WHERE g.GR_DT <= TO_DATE(:baseDt, 'YYYY-MM-DD')
               GROUP BY
                     g.PO_NO
                   , g.LINE_NO
          ), INV_SUM AS (
              SELECT
                     v.PO_NO
                   , v.LINE_NO
                   , SUM(v.INV_QTY) AS INV_QTY
                   , SUM(v.INV_QTY * v.INV_PRICE) AS INV_AMT
                FROM AP_INVOICE v
               WHERE v.INV_STATUS = 'POSTED'
                 AND v.INV_DT <= TO_DATE(:baseDt, 'YYYY-MM-DD')
               GROUP BY
                     v.PO_NO
                   , v.LINE_NO
          ), LINE AS (
              SELECT
                     p.SUPPLIER_ID
                   , p.PO_NO
                   , p.LINE_NO
                   , p.ITEM_NO
                   , p.PO_DT
                   , p.PO_QTY
                   , p.PO_PRICE
                   , COALESCE(g.IN_QTY, 0) - COALESCE(g.RETURN_QTY, 0) AS NET_GR_QTY
                   , COALESCE(g.RETURN_QTY, 0) AS RETURN_QTY
                   , g.LAST_GR_DT
                   , COALESCE(v.INV_QTY, 0) AS INV_QTY
                   , COALESCE(v.INV_AMT, 0) AS INV_AMT
                   , ROUND(v.INV_AMT / NULLIF(v.INV_QTY, 0), 2) AS INV_PRICE
                FROM PO_LINE p
               , GR_SUM g
               , INV_SUM v
               WHERE p.PO_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')
                 AND p.PO_NO = g.PO_NO(+)
                 AND p.LINE_NO = g.LINE_NO(+)
                 AND p.PO_NO = v.PO_NO(+)
                 AND p.LINE_NO = v.LINE_NO(+)
          ), DETAIL AS (
              SELECT
                     l.SUPPLIER_ID
                   , l.PO_NO
                   , l.LINE_NO
                   , l.ITEM_NO
                   , l.PO_DT
                   , l.PO_QTY
                   , l.PO_PRICE
                   , l.NET_GR_QTY
                   , l.RETURN_QTY
                   , l.LAST_GR_DT
                   , l.INV_QTY
                   , l.INV_PRICE
                   , l.INV_AMT - l.NET_GR_QTY * l.PO_PRICE AS DIFF_AMT
                   , ROUND(100.0 * (l.INV_PRICE - l.PO_PRICE) / l.PO_PRICE, 2) AS PRICE_DIFF_PCT
                   , CASE
                          WHEN l.NET_GR_QTY = 0 AND l.INV_QTY = 0 THEN 'WAIT'
                          WHEN l.NET_GR_QTY <= 0 THEN 'NO_GR'
                          WHEN l.INV_QTY > l.NET_GR_QTY THEN 'QTY_OVER'
                          WHEN l.INV_QTY < l.NET_GR_QTY THEN 'NOT_INVOICED'
                          WHEN ABS(100.0 * (l.INV_PRICE - l.PO_PRICE) / l.PO_PRICE) > COALESCE(TO_NUMBER(:priceTol), 2) THEN 'PRICE_DIFF'
                          ELSE 'MATCH'
                     END AS JUDGE
                   , CASE WHEN l.INV_QTY < l.NET_GR_QTY THEN TRUNC(TO_DATE(:baseDt, 'YYYY-MM-DD') - l.LAST_GR_DT) END AS UNINVOICED_DAYS
                FROM LINE l
          )
          SELECT
                 x.SUPPLIER_ID
               , x.PO_NO
               , x.LINE_NO
               , x.ITEM_NO
               , x.PO_QTY
               , x.NET_GR_QTY
               , x.INV_QTY
               , x.PO_PRICE
               , x.INV_PRICE
               , x.PRICE_DIFF_PCT
               , x.DIFF_AMT
               , x.JUDGE
            FROM DETAIL x
           WHERE (:judge IS NULL OR x.JUDGE = :judge)
             AND (:supplierId IS NULL OR x.SUPPLIER_ID = :supplierId)
           ORDER BY
                 x.SUPPLIER_ID
               , x.PO_NO
               , x.LINE_NO""",
          """
          -- [기준]
          -- 1. 대상: 발주일(PO_DT)이 :fromDt ~ :toDt 인 발주 줄. 입고 · 매입은 기준일(:baseDt)까지 것만.
          -- 2. 순입고 = 입고(GR_TYPE = 'IN') 합 − 반품(RETURN) 합.
          -- 3. 매입은 전기된 것(INV_STATUS = 'POSTED')만, 취소 송장은 뺀다. 매입 단가 = 매입 금액 합 ÷ 매입 수량 합(가중 평균).
          -- 4. 판정(위에서부터 먼저 맞는 것): 발주만(입고 · 매입 없음) WAIT / 입고 없이 매입 NO_GR / 매입 수량 > 순입고 QTY_OVER /
          --    매입 수량 < 순입고 NOT_INVOICED(미매입) / 단가 차이율 절댓값 > :priceTol %(비우면 2) PRICE_DIFF / 그 밖 MATCH.
          -- 5. 차이 금액 = 매입 금액 − 순입고 × 발주 단가. 미매입 나이 = 기준일 − 마지막 입고일.
          WITH GR_SUM AS (
              SELECT
                     g.PO_NO
                   , g.LINE_NO
                   , SUM(CASE WHEN g.GR_TYPE = 'IN' THEN g.GR_QTY ELSE 0 END) AS IN_QTY
                   , SUM(CASE WHEN g.GR_TYPE = 'RETURN' THEN g.GR_QTY ELSE 0 END) AS RETURN_QTY
                   , MAX(CASE WHEN g.GR_TYPE = 'IN' THEN g.GR_DT END) AS LAST_GR_DT
                FROM GR_HIST g
               WHERE g.GR_DT <= TO_DATE(:baseDt, 'YYYY-MM-DD')
               GROUP BY
                     g.PO_NO
                   , g.LINE_NO
          ), INV_SUM AS (
              SELECT
                     v.PO_NO
                   , v.LINE_NO
                   , SUM(v.INV_QTY) AS INV_QTY
                   , SUM(v.INV_QTY * v.INV_PRICE) AS INV_AMT
                FROM AP_INVOICE v
               WHERE v.INV_STATUS = 'POSTED'
                 AND v.INV_DT <= TO_DATE(:baseDt, 'YYYY-MM-DD')
               GROUP BY
                     v.PO_NO
                   , v.LINE_NO
          ), LINE AS (
              SELECT
                     p.SUPPLIER_ID
                   , p.PO_NO
                   , p.LINE_NO
                   , p.ITEM_NO
                   , p.PO_DT
                   , p.PO_QTY
                   , p.PO_PRICE
                   , COALESCE(g.IN_QTY, 0) - COALESCE(g.RETURN_QTY, 0) AS NET_GR_QTY
                   , COALESCE(g.RETURN_QTY, 0) AS RETURN_QTY
                   , g.LAST_GR_DT
                   , COALESCE(v.INV_QTY, 0) AS INV_QTY
                   , COALESCE(v.INV_AMT, 0) AS INV_AMT
                   , ROUND(v.INV_AMT / NULLIF(v.INV_QTY, 0), 2) AS INV_PRICE
                FROM PO_LINE p
            LEFT JOIN GR_SUM g
              ON p.PO_NO = g.PO_NO
                   AND p.LINE_NO = g.LINE_NO
            LEFT JOIN INV_SUM v
              ON p.PO_NO = v.PO_NO
                   AND p.LINE_NO = v.LINE_NO
               WHERE p.PO_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')
          ), DETAIL AS (
              SELECT
                     l.SUPPLIER_ID
                   , l.PO_NO
                   , l.LINE_NO
                   , l.ITEM_NO
                   , l.PO_DT
                   , l.PO_QTY
                   , l.PO_PRICE
                   , l.NET_GR_QTY
                   , l.RETURN_QTY
                   , l.LAST_GR_DT
                   , l.INV_QTY
                   , l.INV_PRICE
                   , l.INV_AMT - l.NET_GR_QTY * l.PO_PRICE AS DIFF_AMT
                   , ROUND(100.0 * (l.INV_PRICE - l.PO_PRICE) / l.PO_PRICE, 2) AS PRICE_DIFF_PCT
                   , CASE
                          WHEN l.NET_GR_QTY = 0 AND l.INV_QTY = 0 THEN 'WAIT'
                          WHEN l.NET_GR_QTY <= 0 THEN 'NO_GR'
                          WHEN l.INV_QTY > l.NET_GR_QTY THEN 'QTY_OVER'
                          WHEN l.INV_QTY < l.NET_GR_QTY THEN 'NOT_INVOICED'
                          WHEN ABS(100.0 * (l.INV_PRICE - l.PO_PRICE) / l.PO_PRICE) > COALESCE(:priceTol, 2) THEN 'PRICE_DIFF'
                          ELSE 'MATCH'
                     END AS JUDGE
                   , CASE WHEN l.INV_QTY < l.NET_GR_QTY THEN (TO_DATE(:baseDt, 'YYYY-MM-DD') - l.LAST_GR_DT) END AS UNINVOICED_DAYS
                FROM LINE l
          )
          SELECT
                 x.SUPPLIER_ID
               , x.PO_NO
               , x.LINE_NO
               , x.ITEM_NO
               , x.PO_QTY
               , x.NET_GR_QTY
               , x.INV_QTY
               , x.PO_PRICE
               , x.INV_PRICE
               , x.PRICE_DIFF_PCT
               , x.DIFF_AMT
               , x.JUDGE
            FROM DETAIL x
           WHERE (:judge IS NULL OR x.JUDGE = :judge)
             AND (:supplierId IS NULL OR x.SUPPLIER_ID = :supplierId)
           ORDER BY
                 x.SUPPLIER_ID
               , x.PO_NO
               , x.LINE_NO"""),
      ex(BIZ_3WAY, "협력사별 매칭 요약 (+ 합계 줄)", "협력사 한 줄에 판정별 건수, 매칭률(발주만인 줄 뺌), 확인이 필요한 줄(수량 초과 · 단가 차이 · 입고 없음)의 차이 금액.",
          """
          -- [기준]
          -- 1. 대상: 발주일(PO_DT)이 :fromDt ~ :toDt 인 발주 줄. 입고 · 매입은 기준일(:baseDt)까지 것만.
          -- 2. 순입고 = 입고(GR_TYPE = 'IN') 합 − 반품(RETURN) 합.
          -- 3. 매입은 전기된 것(INV_STATUS = 'POSTED')만, 취소 송장은 뺀다. 매입 단가 = 매입 금액 합 ÷ 매입 수량 합(가중 평균).
          -- 4. 판정(위에서부터 먼저 맞는 것): 발주만(입고 · 매입 없음) WAIT / 입고 없이 매입 NO_GR / 매입 수량 > 순입고 QTY_OVER /
          --    매입 수량 < 순입고 NOT_INVOICED(미매입) / 단가 차이율 절댓값 > :priceTol %(비우면 2) PRICE_DIFF / 그 밖 MATCH.
          -- 5. 차이 금액 = 매입 금액 − 순입고 × 발주 단가. 미매입 나이 = 기준일 − 마지막 입고일.
          WITH GR_SUM AS (
              SELECT
                     g.PO_NO
                   , g.LINE_NO
                   , SUM(CASE WHEN g.GR_TYPE = 'IN' THEN g.GR_QTY ELSE 0 END) AS IN_QTY
                   , SUM(CASE WHEN g.GR_TYPE = 'RETURN' THEN g.GR_QTY ELSE 0 END) AS RETURN_QTY
                   , MAX(CASE WHEN g.GR_TYPE = 'IN' THEN g.GR_DT END) AS LAST_GR_DT
                FROM GR_HIST g
               WHERE g.GR_DT <= TO_DATE(:baseDt, 'YYYY-MM-DD')
               GROUP BY
                     g.PO_NO
                   , g.LINE_NO
          ), INV_SUM AS (
              SELECT
                     v.PO_NO
                   , v.LINE_NO
                   , SUM(v.INV_QTY) AS INV_QTY
                   , SUM(v.INV_QTY * v.INV_PRICE) AS INV_AMT
                FROM AP_INVOICE v
               WHERE v.INV_STATUS = 'POSTED'
                 AND v.INV_DT <= TO_DATE(:baseDt, 'YYYY-MM-DD')
               GROUP BY
                     v.PO_NO
                   , v.LINE_NO
          ), LINE AS (
              SELECT
                     p.SUPPLIER_ID
                   , p.PO_NO
                   , p.LINE_NO
                   , p.ITEM_NO
                   , p.PO_DT
                   , p.PO_QTY
                   , p.PO_PRICE
                   , COALESCE(g.IN_QTY, 0) - COALESCE(g.RETURN_QTY, 0) AS NET_GR_QTY
                   , COALESCE(g.RETURN_QTY, 0) AS RETURN_QTY
                   , g.LAST_GR_DT
                   , COALESCE(v.INV_QTY, 0) AS INV_QTY
                   , COALESCE(v.INV_AMT, 0) AS INV_AMT
                   , ROUND(v.INV_AMT / NULLIF(v.INV_QTY, 0), 2) AS INV_PRICE
                FROM PO_LINE p
               , GR_SUM g
               , INV_SUM v
               WHERE p.PO_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')
                 AND p.PO_NO = g.PO_NO(+)
                 AND p.LINE_NO = g.LINE_NO(+)
                 AND p.PO_NO = v.PO_NO(+)
                 AND p.LINE_NO = v.LINE_NO(+)
          ), DETAIL AS (
              SELECT
                     l.SUPPLIER_ID
                   , l.PO_NO
                   , l.LINE_NO
                   , l.ITEM_NO
                   , l.PO_DT
                   , l.PO_QTY
                   , l.PO_PRICE
                   , l.NET_GR_QTY
                   , l.RETURN_QTY
                   , l.LAST_GR_DT
                   , l.INV_QTY
                   , l.INV_PRICE
                   , l.INV_AMT - l.NET_GR_QTY * l.PO_PRICE AS DIFF_AMT
                   , ROUND(100.0 * (l.INV_PRICE - l.PO_PRICE) / l.PO_PRICE, 2) AS PRICE_DIFF_PCT
                   , CASE
                          WHEN l.NET_GR_QTY = 0 AND l.INV_QTY = 0 THEN 'WAIT'
                          WHEN l.NET_GR_QTY <= 0 THEN 'NO_GR'
                          WHEN l.INV_QTY > l.NET_GR_QTY THEN 'QTY_OVER'
                          WHEN l.INV_QTY < l.NET_GR_QTY THEN 'NOT_INVOICED'
                          WHEN ABS(100.0 * (l.INV_PRICE - l.PO_PRICE) / l.PO_PRICE) > COALESCE(TO_NUMBER(:priceTol), 2) THEN 'PRICE_DIFF'
                          ELSE 'MATCH'
                     END AS JUDGE
                   , CASE WHEN l.INV_QTY < l.NET_GR_QTY THEN TRUNC(TO_DATE(:baseDt, 'YYYY-MM-DD') - l.LAST_GR_DT) END AS UNINVOICED_DAYS
                FROM LINE l
          )
          SELECT
                 'ROW' AS ROW_KIND
               , x.SUPPLIER_ID
               , COUNT(*) AS LINE_CNT
               , SUM(CASE WHEN x.JUDGE = 'MATCH' THEN 1 ELSE 0 END) AS MATCH_CNT
               , SUM(CASE WHEN x.JUDGE = 'NOT_INVOICED' THEN 1 ELSE 0 END) AS NOT_INVOICED_CNT
               , SUM(CASE WHEN x.JUDGE = 'QTY_OVER' THEN 1 ELSE 0 END) AS QTY_OVER_CNT
               , SUM(CASE WHEN x.JUDGE = 'PRICE_DIFF' THEN 1 ELSE 0 END) AS PRICE_DIFF_CNT
               , SUM(CASE WHEN x.JUDGE = 'NO_GR' THEN 1 ELSE 0 END) AS NO_GR_CNT
               , SUM(CASE WHEN x.JUDGE = 'WAIT' THEN 1 ELSE 0 END) AS WAIT_CNT
               , ROUND(100.0 * SUM(CASE WHEN x.JUDGE = 'MATCH' THEN 1 ELSE 0 END) / NULLIF(SUM(CASE WHEN x.JUDGE <> 'WAIT' THEN 1 ELSE 0 END), 0), 1) AS MATCH_PCT
               , SUM(CASE WHEN x.JUDGE IN ('QTY_OVER', 'PRICE_DIFF', 'NO_GR') THEN x.DIFF_AMT ELSE 0 END) AS DIFF_AMT
            FROM DETAIL x
           GROUP BY
                 x.SUPPLIER_ID
           UNION ALL
          SELECT
                 'SUM'
               , NULL
               , COUNT(*) AS LINE_CNT
               , SUM(CASE WHEN x.JUDGE = 'MATCH' THEN 1 ELSE 0 END) AS MATCH_CNT
               , SUM(CASE WHEN x.JUDGE = 'NOT_INVOICED' THEN 1 ELSE 0 END) AS NOT_INVOICED_CNT
               , SUM(CASE WHEN x.JUDGE = 'QTY_OVER' THEN 1 ELSE 0 END) AS QTY_OVER_CNT
               , SUM(CASE WHEN x.JUDGE = 'PRICE_DIFF' THEN 1 ELSE 0 END) AS PRICE_DIFF_CNT
               , SUM(CASE WHEN x.JUDGE = 'NO_GR' THEN 1 ELSE 0 END) AS NO_GR_CNT
               , SUM(CASE WHEN x.JUDGE = 'WAIT' THEN 1 ELSE 0 END) AS WAIT_CNT
               , ROUND(100.0 * SUM(CASE WHEN x.JUDGE = 'MATCH' THEN 1 ELSE 0 END) / NULLIF(SUM(CASE WHEN x.JUDGE <> 'WAIT' THEN 1 ELSE 0 END), 0), 1) AS MATCH_PCT
               , SUM(CASE WHEN x.JUDGE IN ('QTY_OVER', 'PRICE_DIFF', 'NO_GR') THEN x.DIFF_AMT ELSE 0 END) AS DIFF_AMT
            FROM DETAIL x
          HAVING COUNT(*) > 0
           ORDER BY
                 1 DESC
               , 2""",
          """
          -- [기준]
          -- 1. 대상: 발주일(PO_DT)이 :fromDt ~ :toDt 인 발주 줄. 입고 · 매입은 기준일(:baseDt)까지 것만.
          -- 2. 순입고 = 입고(GR_TYPE = 'IN') 합 − 반품(RETURN) 합.
          -- 3. 매입은 전기된 것(INV_STATUS = 'POSTED')만, 취소 송장은 뺀다. 매입 단가 = 매입 금액 합 ÷ 매입 수량 합(가중 평균).
          -- 4. 판정(위에서부터 먼저 맞는 것): 발주만(입고 · 매입 없음) WAIT / 입고 없이 매입 NO_GR / 매입 수량 > 순입고 QTY_OVER /
          --    매입 수량 < 순입고 NOT_INVOICED(미매입) / 단가 차이율 절댓값 > :priceTol %(비우면 2) PRICE_DIFF / 그 밖 MATCH.
          -- 5. 차이 금액 = 매입 금액 − 순입고 × 발주 단가. 미매입 나이 = 기준일 − 마지막 입고일.
          WITH GR_SUM AS (
              SELECT
                     g.PO_NO
                   , g.LINE_NO
                   , SUM(CASE WHEN g.GR_TYPE = 'IN' THEN g.GR_QTY ELSE 0 END) AS IN_QTY
                   , SUM(CASE WHEN g.GR_TYPE = 'RETURN' THEN g.GR_QTY ELSE 0 END) AS RETURN_QTY
                   , MAX(CASE WHEN g.GR_TYPE = 'IN' THEN g.GR_DT END) AS LAST_GR_DT
                FROM GR_HIST g
               WHERE g.GR_DT <= TO_DATE(:baseDt, 'YYYY-MM-DD')
               GROUP BY
                     g.PO_NO
                   , g.LINE_NO
          ), INV_SUM AS (
              SELECT
                     v.PO_NO
                   , v.LINE_NO
                   , SUM(v.INV_QTY) AS INV_QTY
                   , SUM(v.INV_QTY * v.INV_PRICE) AS INV_AMT
                FROM AP_INVOICE v
               WHERE v.INV_STATUS = 'POSTED'
                 AND v.INV_DT <= TO_DATE(:baseDt, 'YYYY-MM-DD')
               GROUP BY
                     v.PO_NO
                   , v.LINE_NO
          ), LINE AS (
              SELECT
                     p.SUPPLIER_ID
                   , p.PO_NO
                   , p.LINE_NO
                   , p.ITEM_NO
                   , p.PO_DT
                   , p.PO_QTY
                   , p.PO_PRICE
                   , COALESCE(g.IN_QTY, 0) - COALESCE(g.RETURN_QTY, 0) AS NET_GR_QTY
                   , COALESCE(g.RETURN_QTY, 0) AS RETURN_QTY
                   , g.LAST_GR_DT
                   , COALESCE(v.INV_QTY, 0) AS INV_QTY
                   , COALESCE(v.INV_AMT, 0) AS INV_AMT
                   , ROUND(v.INV_AMT / NULLIF(v.INV_QTY, 0), 2) AS INV_PRICE
                FROM PO_LINE p
            LEFT JOIN GR_SUM g
              ON p.PO_NO = g.PO_NO
                   AND p.LINE_NO = g.LINE_NO
            LEFT JOIN INV_SUM v
              ON p.PO_NO = v.PO_NO
                   AND p.LINE_NO = v.LINE_NO
               WHERE p.PO_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')
          ), DETAIL AS (
              SELECT
                     l.SUPPLIER_ID
                   , l.PO_NO
                   , l.LINE_NO
                   , l.ITEM_NO
                   , l.PO_DT
                   , l.PO_QTY
                   , l.PO_PRICE
                   , l.NET_GR_QTY
                   , l.RETURN_QTY
                   , l.LAST_GR_DT
                   , l.INV_QTY
                   , l.INV_PRICE
                   , l.INV_AMT - l.NET_GR_QTY * l.PO_PRICE AS DIFF_AMT
                   , ROUND(100.0 * (l.INV_PRICE - l.PO_PRICE) / l.PO_PRICE, 2) AS PRICE_DIFF_PCT
                   , CASE
                          WHEN l.NET_GR_QTY = 0 AND l.INV_QTY = 0 THEN 'WAIT'
                          WHEN l.NET_GR_QTY <= 0 THEN 'NO_GR'
                          WHEN l.INV_QTY > l.NET_GR_QTY THEN 'QTY_OVER'
                          WHEN l.INV_QTY < l.NET_GR_QTY THEN 'NOT_INVOICED'
                          WHEN ABS(100.0 * (l.INV_PRICE - l.PO_PRICE) / l.PO_PRICE) > COALESCE(:priceTol, 2) THEN 'PRICE_DIFF'
                          ELSE 'MATCH'
                     END AS JUDGE
                   , CASE WHEN l.INV_QTY < l.NET_GR_QTY THEN (TO_DATE(:baseDt, 'YYYY-MM-DD') - l.LAST_GR_DT) END AS UNINVOICED_DAYS
                FROM LINE l
          )
          SELECT
                 'ROW' AS ROW_KIND
               , x.SUPPLIER_ID
               , COUNT(*) AS LINE_CNT
               , SUM(CASE WHEN x.JUDGE = 'MATCH' THEN 1 ELSE 0 END) AS MATCH_CNT
               , SUM(CASE WHEN x.JUDGE = 'NOT_INVOICED' THEN 1 ELSE 0 END) AS NOT_INVOICED_CNT
               , SUM(CASE WHEN x.JUDGE = 'QTY_OVER' THEN 1 ELSE 0 END) AS QTY_OVER_CNT
               , SUM(CASE WHEN x.JUDGE = 'PRICE_DIFF' THEN 1 ELSE 0 END) AS PRICE_DIFF_CNT
               , SUM(CASE WHEN x.JUDGE = 'NO_GR' THEN 1 ELSE 0 END) AS NO_GR_CNT
               , SUM(CASE WHEN x.JUDGE = 'WAIT' THEN 1 ELSE 0 END) AS WAIT_CNT
               , ROUND(100.0 * SUM(CASE WHEN x.JUDGE = 'MATCH' THEN 1 ELSE 0 END) / NULLIF(SUM(CASE WHEN x.JUDGE <> 'WAIT' THEN 1 ELSE 0 END), 0), 1) AS MATCH_PCT
               , SUM(CASE WHEN x.JUDGE IN ('QTY_OVER', 'PRICE_DIFF', 'NO_GR') THEN x.DIFF_AMT ELSE 0 END) AS DIFF_AMT
            FROM DETAIL x
           GROUP BY
                 x.SUPPLIER_ID
           UNION ALL
          SELECT
                 'SUM'
               , NULL
               , COUNT(*) AS LINE_CNT
               , SUM(CASE WHEN x.JUDGE = 'MATCH' THEN 1 ELSE 0 END) AS MATCH_CNT
               , SUM(CASE WHEN x.JUDGE = 'NOT_INVOICED' THEN 1 ELSE 0 END) AS NOT_INVOICED_CNT
               , SUM(CASE WHEN x.JUDGE = 'QTY_OVER' THEN 1 ELSE 0 END) AS QTY_OVER_CNT
               , SUM(CASE WHEN x.JUDGE = 'PRICE_DIFF' THEN 1 ELSE 0 END) AS PRICE_DIFF_CNT
               , SUM(CASE WHEN x.JUDGE = 'NO_GR' THEN 1 ELSE 0 END) AS NO_GR_CNT
               , SUM(CASE WHEN x.JUDGE = 'WAIT' THEN 1 ELSE 0 END) AS WAIT_CNT
               , ROUND(100.0 * SUM(CASE WHEN x.JUDGE = 'MATCH' THEN 1 ELSE 0 END) / NULLIF(SUM(CASE WHEN x.JUDGE <> 'WAIT' THEN 1 ELSE 0 END), 0), 1) AS MATCH_PCT
               , SUM(CASE WHEN x.JUDGE IN ('QTY_OVER', 'PRICE_DIFF', 'NO_GR') THEN x.DIFF_AMT ELSE 0 END) AS DIFF_AMT
            FROM DETAIL x
          HAVING COUNT(*) > 0
           ORDER BY
                 1 DESC
               , 2"""),
      ex(BIZ_3WAY, "미매입 입고 나이 (협력사 × 0~30 · 31~60 · 61~90 · 90일 넘음, 금액)", "입고는 했는데 아직 매입이 덜 된 줄을 마지막 입고일부터 센 날로 나눠 발주 단가 기준 금액으로. 월말 미착 · 미지급 점검용.",
          """
          -- [기준]
          -- 1. 대상: 발주일(PO_DT)이 :fromDt ~ :toDt 인 발주 줄. 입고 · 매입은 기준일(:baseDt)까지 것만.
          -- 2. 순입고 = 입고(GR_TYPE = 'IN') 합 − 반품(RETURN) 합.
          -- 3. 매입은 전기된 것(INV_STATUS = 'POSTED')만, 취소 송장은 뺀다. 매입 단가 = 매입 금액 합 ÷ 매입 수량 합(가중 평균).
          -- 4. 판정(위에서부터 먼저 맞는 것): 발주만(입고 · 매입 없음) WAIT / 입고 없이 매입 NO_GR / 매입 수량 > 순입고 QTY_OVER /
          --    매입 수량 < 순입고 NOT_INVOICED(미매입) / 단가 차이율 절댓값 > :priceTol %(비우면 2) PRICE_DIFF / 그 밖 MATCH.
          -- 5. 차이 금액 = 매입 금액 − 순입고 × 발주 단가. 미매입 나이 = 기준일 − 마지막 입고일.
          WITH GR_SUM AS (
              SELECT
                     g.PO_NO
                   , g.LINE_NO
                   , SUM(CASE WHEN g.GR_TYPE = 'IN' THEN g.GR_QTY ELSE 0 END) AS IN_QTY
                   , SUM(CASE WHEN g.GR_TYPE = 'RETURN' THEN g.GR_QTY ELSE 0 END) AS RETURN_QTY
                   , MAX(CASE WHEN g.GR_TYPE = 'IN' THEN g.GR_DT END) AS LAST_GR_DT
                FROM GR_HIST g
               WHERE g.GR_DT <= TO_DATE(:baseDt, 'YYYY-MM-DD')
               GROUP BY
                     g.PO_NO
                   , g.LINE_NO
          ), INV_SUM AS (
              SELECT
                     v.PO_NO
                   , v.LINE_NO
                   , SUM(v.INV_QTY) AS INV_QTY
                   , SUM(v.INV_QTY * v.INV_PRICE) AS INV_AMT
                FROM AP_INVOICE v
               WHERE v.INV_STATUS = 'POSTED'
                 AND v.INV_DT <= TO_DATE(:baseDt, 'YYYY-MM-DD')
               GROUP BY
                     v.PO_NO
                   , v.LINE_NO
          ), LINE AS (
              SELECT
                     p.SUPPLIER_ID
                   , p.PO_NO
                   , p.LINE_NO
                   , p.ITEM_NO
                   , p.PO_DT
                   , p.PO_QTY
                   , p.PO_PRICE
                   , COALESCE(g.IN_QTY, 0) - COALESCE(g.RETURN_QTY, 0) AS NET_GR_QTY
                   , COALESCE(g.RETURN_QTY, 0) AS RETURN_QTY
                   , g.LAST_GR_DT
                   , COALESCE(v.INV_QTY, 0) AS INV_QTY
                   , COALESCE(v.INV_AMT, 0) AS INV_AMT
                   , ROUND(v.INV_AMT / NULLIF(v.INV_QTY, 0), 2) AS INV_PRICE
                FROM PO_LINE p
               , GR_SUM g
               , INV_SUM v
               WHERE p.PO_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')
                 AND p.PO_NO = g.PO_NO(+)
                 AND p.LINE_NO = g.LINE_NO(+)
                 AND p.PO_NO = v.PO_NO(+)
                 AND p.LINE_NO = v.LINE_NO(+)
          ), DETAIL AS (
              SELECT
                     l.SUPPLIER_ID
                   , l.PO_NO
                   , l.LINE_NO
                   , l.ITEM_NO
                   , l.PO_DT
                   , l.PO_QTY
                   , l.PO_PRICE
                   , l.NET_GR_QTY
                   , l.RETURN_QTY
                   , l.LAST_GR_DT
                   , l.INV_QTY
                   , l.INV_PRICE
                   , l.INV_AMT - l.NET_GR_QTY * l.PO_PRICE AS DIFF_AMT
                   , ROUND(100.0 * (l.INV_PRICE - l.PO_PRICE) / l.PO_PRICE, 2) AS PRICE_DIFF_PCT
                   , CASE
                          WHEN l.NET_GR_QTY = 0 AND l.INV_QTY = 0 THEN 'WAIT'
                          WHEN l.NET_GR_QTY <= 0 THEN 'NO_GR'
                          WHEN l.INV_QTY > l.NET_GR_QTY THEN 'QTY_OVER'
                          WHEN l.INV_QTY < l.NET_GR_QTY THEN 'NOT_INVOICED'
                          WHEN ABS(100.0 * (l.INV_PRICE - l.PO_PRICE) / l.PO_PRICE) > COALESCE(TO_NUMBER(:priceTol), 2) THEN 'PRICE_DIFF'
                          ELSE 'MATCH'
                     END AS JUDGE
                   , CASE WHEN l.INV_QTY < l.NET_GR_QTY THEN TRUNC(TO_DATE(:baseDt, 'YYYY-MM-DD') - l.LAST_GR_DT) END AS UNINVOICED_DAYS
                FROM LINE l
          )
          SELECT
                 x.SUPPLIER_ID
               , COUNT(*) AS LINE_CNT
               , SUM(CASE WHEN x.UNINVOICED_DAYS BETWEEN 0 AND 30 THEN (x.NET_GR_QTY - x.INV_QTY) * x.PO_PRICE ELSE 0 END) AS AMT_000_030
               , SUM(CASE WHEN x.UNINVOICED_DAYS BETWEEN 31 AND 60 THEN (x.NET_GR_QTY - x.INV_QTY) * x.PO_PRICE ELSE 0 END) AS AMT_031_060
               , SUM(CASE WHEN x.UNINVOICED_DAYS BETWEEN 61 AND 90 THEN (x.NET_GR_QTY - x.INV_QTY) * x.PO_PRICE ELSE 0 END) AS AMT_061_090
               , SUM(CASE WHEN x.UNINVOICED_DAYS > 90 THEN (x.NET_GR_QTY - x.INV_QTY) * x.PO_PRICE ELSE 0 END) AS AMT_091_OVER
               , SUM((x.NET_GR_QTY - x.INV_QTY) * x.PO_PRICE) AS TOTAL_AMT
            FROM DETAIL x
           WHERE x.JUDGE = 'NOT_INVOICED'
           GROUP BY
                 x.SUPPLIER_ID
           ORDER BY
                 TOTAL_AMT DESC
               , x.SUPPLIER_ID""",
          """
          -- [기준]
          -- 1. 대상: 발주일(PO_DT)이 :fromDt ~ :toDt 인 발주 줄. 입고 · 매입은 기준일(:baseDt)까지 것만.
          -- 2. 순입고 = 입고(GR_TYPE = 'IN') 합 − 반품(RETURN) 합.
          -- 3. 매입은 전기된 것(INV_STATUS = 'POSTED')만, 취소 송장은 뺀다. 매입 단가 = 매입 금액 합 ÷ 매입 수량 합(가중 평균).
          -- 4. 판정(위에서부터 먼저 맞는 것): 발주만(입고 · 매입 없음) WAIT / 입고 없이 매입 NO_GR / 매입 수량 > 순입고 QTY_OVER /
          --    매입 수량 < 순입고 NOT_INVOICED(미매입) / 단가 차이율 절댓값 > :priceTol %(비우면 2) PRICE_DIFF / 그 밖 MATCH.
          -- 5. 차이 금액 = 매입 금액 − 순입고 × 발주 단가. 미매입 나이 = 기준일 − 마지막 입고일.
          WITH GR_SUM AS (
              SELECT
                     g.PO_NO
                   , g.LINE_NO
                   , SUM(CASE WHEN g.GR_TYPE = 'IN' THEN g.GR_QTY ELSE 0 END) AS IN_QTY
                   , SUM(CASE WHEN g.GR_TYPE = 'RETURN' THEN g.GR_QTY ELSE 0 END) AS RETURN_QTY
                   , MAX(CASE WHEN g.GR_TYPE = 'IN' THEN g.GR_DT END) AS LAST_GR_DT
                FROM GR_HIST g
               WHERE g.GR_DT <= TO_DATE(:baseDt, 'YYYY-MM-DD')
               GROUP BY
                     g.PO_NO
                   , g.LINE_NO
          ), INV_SUM AS (
              SELECT
                     v.PO_NO
                   , v.LINE_NO
                   , SUM(v.INV_QTY) AS INV_QTY
                   , SUM(v.INV_QTY * v.INV_PRICE) AS INV_AMT
                FROM AP_INVOICE v
               WHERE v.INV_STATUS = 'POSTED'
                 AND v.INV_DT <= TO_DATE(:baseDt, 'YYYY-MM-DD')
               GROUP BY
                     v.PO_NO
                   , v.LINE_NO
          ), LINE AS (
              SELECT
                     p.SUPPLIER_ID
                   , p.PO_NO
                   , p.LINE_NO
                   , p.ITEM_NO
                   , p.PO_DT
                   , p.PO_QTY
                   , p.PO_PRICE
                   , COALESCE(g.IN_QTY, 0) - COALESCE(g.RETURN_QTY, 0) AS NET_GR_QTY
                   , COALESCE(g.RETURN_QTY, 0) AS RETURN_QTY
                   , g.LAST_GR_DT
                   , COALESCE(v.INV_QTY, 0) AS INV_QTY
                   , COALESCE(v.INV_AMT, 0) AS INV_AMT
                   , ROUND(v.INV_AMT / NULLIF(v.INV_QTY, 0), 2) AS INV_PRICE
                FROM PO_LINE p
            LEFT JOIN GR_SUM g
              ON p.PO_NO = g.PO_NO
                   AND p.LINE_NO = g.LINE_NO
            LEFT JOIN INV_SUM v
              ON p.PO_NO = v.PO_NO
                   AND p.LINE_NO = v.LINE_NO
               WHERE p.PO_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')
          ), DETAIL AS (
              SELECT
                     l.SUPPLIER_ID
                   , l.PO_NO
                   , l.LINE_NO
                   , l.ITEM_NO
                   , l.PO_DT
                   , l.PO_QTY
                   , l.PO_PRICE
                   , l.NET_GR_QTY
                   , l.RETURN_QTY
                   , l.LAST_GR_DT
                   , l.INV_QTY
                   , l.INV_PRICE
                   , l.INV_AMT - l.NET_GR_QTY * l.PO_PRICE AS DIFF_AMT
                   , ROUND(100.0 * (l.INV_PRICE - l.PO_PRICE) / l.PO_PRICE, 2) AS PRICE_DIFF_PCT
                   , CASE
                          WHEN l.NET_GR_QTY = 0 AND l.INV_QTY = 0 THEN 'WAIT'
                          WHEN l.NET_GR_QTY <= 0 THEN 'NO_GR'
                          WHEN l.INV_QTY > l.NET_GR_QTY THEN 'QTY_OVER'
                          WHEN l.INV_QTY < l.NET_GR_QTY THEN 'NOT_INVOICED'
                          WHEN ABS(100.0 * (l.INV_PRICE - l.PO_PRICE) / l.PO_PRICE) > COALESCE(:priceTol, 2) THEN 'PRICE_DIFF'
                          ELSE 'MATCH'
                     END AS JUDGE
                   , CASE WHEN l.INV_QTY < l.NET_GR_QTY THEN (TO_DATE(:baseDt, 'YYYY-MM-DD') - l.LAST_GR_DT) END AS UNINVOICED_DAYS
                FROM LINE l
          )
          SELECT
                 x.SUPPLIER_ID
               , COUNT(*) AS LINE_CNT
               , SUM(CASE WHEN x.UNINVOICED_DAYS BETWEEN 0 AND 30 THEN (x.NET_GR_QTY - x.INV_QTY) * x.PO_PRICE ELSE 0 END) AS AMT_000_030
               , SUM(CASE WHEN x.UNINVOICED_DAYS BETWEEN 31 AND 60 THEN (x.NET_GR_QTY - x.INV_QTY) * x.PO_PRICE ELSE 0 END) AS AMT_031_060
               , SUM(CASE WHEN x.UNINVOICED_DAYS BETWEEN 61 AND 90 THEN (x.NET_GR_QTY - x.INV_QTY) * x.PO_PRICE ELSE 0 END) AS AMT_061_090
               , SUM(CASE WHEN x.UNINVOICED_DAYS > 90 THEN (x.NET_GR_QTY - x.INV_QTY) * x.PO_PRICE ELSE 0 END) AS AMT_091_OVER
               , SUM((x.NET_GR_QTY - x.INV_QTY) * x.PO_PRICE) AS TOTAL_AMT
            FROM DETAIL x
           WHERE x.JUDGE = 'NOT_INVOICED'
           GROUP BY
                 x.SUPPLIER_ID
           ORDER BY
                 TOTAL_AMT DESC
               , x.SUPPLIER_ID"""),
      ex(BIZ_3WAY, "점검: 반품이 입고보다 많거나 발주보다 많이 들어온 줄", "순입고가 0 보다 작으면 반품을 잘못 넣은 것이고, 발주 수량보다 많이 들어왔으면 초과 입고 승인 여부를 봐야 합니다.",
          """
          -- [기준]
          -- 1. 대상: 발주일(PO_DT)이 :fromDt ~ :toDt 인 발주 줄. 입고 · 매입은 기준일(:baseDt)까지 것만.
          -- 2. 순입고 = 입고(GR_TYPE = 'IN') 합 − 반품(RETURN) 합.
          -- 3. 매입은 전기된 것(INV_STATUS = 'POSTED')만, 취소 송장은 뺀다. 매입 단가 = 매입 금액 합 ÷ 매입 수량 합(가중 평균).
          -- 4. 판정(위에서부터 먼저 맞는 것): 발주만(입고 · 매입 없음) WAIT / 입고 없이 매입 NO_GR / 매입 수량 > 순입고 QTY_OVER /
          --    매입 수량 < 순입고 NOT_INVOICED(미매입) / 단가 차이율 절댓값 > :priceTol %(비우면 2) PRICE_DIFF / 그 밖 MATCH.
          -- 5. 차이 금액 = 매입 금액 − 순입고 × 발주 단가. 미매입 나이 = 기준일 − 마지막 입고일.
          WITH GR_SUM AS (
              SELECT
                     g.PO_NO
                   , g.LINE_NO
                   , SUM(CASE WHEN g.GR_TYPE = 'IN' THEN g.GR_QTY ELSE 0 END) AS IN_QTY
                   , SUM(CASE WHEN g.GR_TYPE = 'RETURN' THEN g.GR_QTY ELSE 0 END) AS RETURN_QTY
                   , MAX(CASE WHEN g.GR_TYPE = 'IN' THEN g.GR_DT END) AS LAST_GR_DT
                FROM GR_HIST g
               WHERE g.GR_DT <= TO_DATE(:baseDt, 'YYYY-MM-DD')
               GROUP BY
                     g.PO_NO
                   , g.LINE_NO
          ), INV_SUM AS (
              SELECT
                     v.PO_NO
                   , v.LINE_NO
                   , SUM(v.INV_QTY) AS INV_QTY
                   , SUM(v.INV_QTY * v.INV_PRICE) AS INV_AMT
                FROM AP_INVOICE v
               WHERE v.INV_STATUS = 'POSTED'
                 AND v.INV_DT <= TO_DATE(:baseDt, 'YYYY-MM-DD')
               GROUP BY
                     v.PO_NO
                   , v.LINE_NO
          ), LINE AS (
              SELECT
                     p.SUPPLIER_ID
                   , p.PO_NO
                   , p.LINE_NO
                   , p.ITEM_NO
                   , p.PO_DT
                   , p.PO_QTY
                   , p.PO_PRICE
                   , COALESCE(g.IN_QTY, 0) - COALESCE(g.RETURN_QTY, 0) AS NET_GR_QTY
                   , COALESCE(g.RETURN_QTY, 0) AS RETURN_QTY
                   , g.LAST_GR_DT
                   , COALESCE(v.INV_QTY, 0) AS INV_QTY
                   , COALESCE(v.INV_AMT, 0) AS INV_AMT
                   , ROUND(v.INV_AMT / NULLIF(v.INV_QTY, 0), 2) AS INV_PRICE
                FROM PO_LINE p
               , GR_SUM g
               , INV_SUM v
               WHERE p.PO_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')
                 AND p.PO_NO = g.PO_NO(+)
                 AND p.LINE_NO = g.LINE_NO(+)
                 AND p.PO_NO = v.PO_NO(+)
                 AND p.LINE_NO = v.LINE_NO(+)
          ), DETAIL AS (
              SELECT
                     l.SUPPLIER_ID
                   , l.PO_NO
                   , l.LINE_NO
                   , l.ITEM_NO
                   , l.PO_DT
                   , l.PO_QTY
                   , l.PO_PRICE
                   , l.NET_GR_QTY
                   , l.RETURN_QTY
                   , l.LAST_GR_DT
                   , l.INV_QTY
                   , l.INV_PRICE
                   , l.INV_AMT - l.NET_GR_QTY * l.PO_PRICE AS DIFF_AMT
                   , ROUND(100.0 * (l.INV_PRICE - l.PO_PRICE) / l.PO_PRICE, 2) AS PRICE_DIFF_PCT
                   , CASE
                          WHEN l.NET_GR_QTY = 0 AND l.INV_QTY = 0 THEN 'WAIT'
                          WHEN l.NET_GR_QTY <= 0 THEN 'NO_GR'
                          WHEN l.INV_QTY > l.NET_GR_QTY THEN 'QTY_OVER'
                          WHEN l.INV_QTY < l.NET_GR_QTY THEN 'NOT_INVOICED'
                          WHEN ABS(100.0 * (l.INV_PRICE - l.PO_PRICE) / l.PO_PRICE) > COALESCE(TO_NUMBER(:priceTol), 2) THEN 'PRICE_DIFF'
                          ELSE 'MATCH'
                     END AS JUDGE
                   , CASE WHEN l.INV_QTY < l.NET_GR_QTY THEN TRUNC(TO_DATE(:baseDt, 'YYYY-MM-DD') - l.LAST_GR_DT) END AS UNINVOICED_DAYS
                FROM LINE l
          )
          SELECT
                 x.SUPPLIER_ID
               , x.PO_NO
               , x.LINE_NO
               , x.PO_QTY
               , x.NET_GR_QTY
               , x.RETURN_QTY
               , CASE WHEN x.NET_GR_QTY < 0 THEN '반품 > 입고' ELSE '발주보다 많이 입고' END AS ISSUE
            FROM DETAIL x
           WHERE x.NET_GR_QTY < 0
              OR x.NET_GR_QTY > x.PO_QTY
           ORDER BY
                 x.SUPPLIER_ID
               , x.PO_NO
               , x.LINE_NO""",
          """
          -- [기준]
          -- 1. 대상: 발주일(PO_DT)이 :fromDt ~ :toDt 인 발주 줄. 입고 · 매입은 기준일(:baseDt)까지 것만.
          -- 2. 순입고 = 입고(GR_TYPE = 'IN') 합 − 반품(RETURN) 합.
          -- 3. 매입은 전기된 것(INV_STATUS = 'POSTED')만, 취소 송장은 뺀다. 매입 단가 = 매입 금액 합 ÷ 매입 수량 합(가중 평균).
          -- 4. 판정(위에서부터 먼저 맞는 것): 발주만(입고 · 매입 없음) WAIT / 입고 없이 매입 NO_GR / 매입 수량 > 순입고 QTY_OVER /
          --    매입 수량 < 순입고 NOT_INVOICED(미매입) / 단가 차이율 절댓값 > :priceTol %(비우면 2) PRICE_DIFF / 그 밖 MATCH.
          -- 5. 차이 금액 = 매입 금액 − 순입고 × 발주 단가. 미매입 나이 = 기준일 − 마지막 입고일.
          WITH GR_SUM AS (
              SELECT
                     g.PO_NO
                   , g.LINE_NO
                   , SUM(CASE WHEN g.GR_TYPE = 'IN' THEN g.GR_QTY ELSE 0 END) AS IN_QTY
                   , SUM(CASE WHEN g.GR_TYPE = 'RETURN' THEN g.GR_QTY ELSE 0 END) AS RETURN_QTY
                   , MAX(CASE WHEN g.GR_TYPE = 'IN' THEN g.GR_DT END) AS LAST_GR_DT
                FROM GR_HIST g
               WHERE g.GR_DT <= TO_DATE(:baseDt, 'YYYY-MM-DD')
               GROUP BY
                     g.PO_NO
                   , g.LINE_NO
          ), INV_SUM AS (
              SELECT
                     v.PO_NO
                   , v.LINE_NO
                   , SUM(v.INV_QTY) AS INV_QTY
                   , SUM(v.INV_QTY * v.INV_PRICE) AS INV_AMT
                FROM AP_INVOICE v
               WHERE v.INV_STATUS = 'POSTED'
                 AND v.INV_DT <= TO_DATE(:baseDt, 'YYYY-MM-DD')
               GROUP BY
                     v.PO_NO
                   , v.LINE_NO
          ), LINE AS (
              SELECT
                     p.SUPPLIER_ID
                   , p.PO_NO
                   , p.LINE_NO
                   , p.ITEM_NO
                   , p.PO_DT
                   , p.PO_QTY
                   , p.PO_PRICE
                   , COALESCE(g.IN_QTY, 0) - COALESCE(g.RETURN_QTY, 0) AS NET_GR_QTY
                   , COALESCE(g.RETURN_QTY, 0) AS RETURN_QTY
                   , g.LAST_GR_DT
                   , COALESCE(v.INV_QTY, 0) AS INV_QTY
                   , COALESCE(v.INV_AMT, 0) AS INV_AMT
                   , ROUND(v.INV_AMT / NULLIF(v.INV_QTY, 0), 2) AS INV_PRICE
                FROM PO_LINE p
            LEFT JOIN GR_SUM g
              ON p.PO_NO = g.PO_NO
                   AND p.LINE_NO = g.LINE_NO
            LEFT JOIN INV_SUM v
              ON p.PO_NO = v.PO_NO
                   AND p.LINE_NO = v.LINE_NO
               WHERE p.PO_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')
          ), DETAIL AS (
              SELECT
                     l.SUPPLIER_ID
                   , l.PO_NO
                   , l.LINE_NO
                   , l.ITEM_NO
                   , l.PO_DT
                   , l.PO_QTY
                   , l.PO_PRICE
                   , l.NET_GR_QTY
                   , l.RETURN_QTY
                   , l.LAST_GR_DT
                   , l.INV_QTY
                   , l.INV_PRICE
                   , l.INV_AMT - l.NET_GR_QTY * l.PO_PRICE AS DIFF_AMT
                   , ROUND(100.0 * (l.INV_PRICE - l.PO_PRICE) / l.PO_PRICE, 2) AS PRICE_DIFF_PCT
                   , CASE
                          WHEN l.NET_GR_QTY = 0 AND l.INV_QTY = 0 THEN 'WAIT'
                          WHEN l.NET_GR_QTY <= 0 THEN 'NO_GR'
                          WHEN l.INV_QTY > l.NET_GR_QTY THEN 'QTY_OVER'
                          WHEN l.INV_QTY < l.NET_GR_QTY THEN 'NOT_INVOICED'
                          WHEN ABS(100.0 * (l.INV_PRICE - l.PO_PRICE) / l.PO_PRICE) > COALESCE(:priceTol, 2) THEN 'PRICE_DIFF'
                          ELSE 'MATCH'
                     END AS JUDGE
                   , CASE WHEN l.INV_QTY < l.NET_GR_QTY THEN (TO_DATE(:baseDt, 'YYYY-MM-DD') - l.LAST_GR_DT) END AS UNINVOICED_DAYS
                FROM LINE l
          )
          SELECT
                 x.SUPPLIER_ID
               , x.PO_NO
               , x.LINE_NO
               , x.PO_QTY
               , x.NET_GR_QTY
               , x.RETURN_QTY
               , CASE WHEN x.NET_GR_QTY < 0 THEN '반품 > 입고' ELSE '발주보다 많이 입고' END AS ISSUE
            FROM DETAIL x
           WHERE x.NET_GR_QTY < 0
              OR x.NET_GR_QTY > x.PO_QTY
           ORDER BY
                 x.SUPPLIER_ID
               , x.PO_NO
               , x.LINE_NO"""),
      ex(BIZ_OEE, "설비 · 일자별 OEE (상세)", "설비 하루마다 가동 가능 · 비가동 분, 양품 · 불량, 가용률 · 성능 · 품질 · OEE. 막대를 누르면 :equipId 로 이 표를 엽니다.",
          """
          -- [기준]
          -- 1. 대상: 근무일(WORK_DT)이 :fromDt ~ :toDt 이고 설비 계획(EQ_PLAN)이 있는 날.
          -- 2. 가동 가능 시간(분) = 계획 시작 ~ 끝 − 계획 정지(PLANNED_STOP_MIN). 비가동 기록 중 계획 정지(PLANNED_YN = 1, 점심 등)는
          --    이미 PLANNED_STOP_MIN 에 들어 있으므로 다시 빼지 않는다.
          -- 3. 비가동(분) = 계획 외 비가동(PLANNED_YN = 0) 중 그날 계획 시간과 겹친 부분만(앞뒤를 계획 시간으로 자름).
          -- 4. 가용률 = (가능 − 비가동) ÷ 가능. 성능 = Σ(표준 사이클초 × (양품 + 불량)) ÷ 60 ÷ (가능 − 비가동), 100% 를 넘으면 100%, 실가동이 0 이면 0.
          --    품질 = 양품 ÷ (양품 + 불량). OEE = 가용률 × 성능 × 품질.
          -- 5. 여러 날 · 여러 설비 합계는 분 · 수량을 먼저 더한 뒤 비율을 낸다(날마다 낸 비율을 평균하지 않는다).
          WITH DOWN_SUM AS (
              SELECT
                     p.EQUIP_ID
                   , p.WORK_DT
                   , SUM(ROUND((CAST(LEAST(w.END_TS, p.PLAN_END_TS) AS DATE) - CAST(GREATEST(w.START_TS, p.PLAN_START_TS) AS DATE)) * 1440, 2)) AS DOWN_MIN
                FROM EQ_PLAN p
                   , EQ_DOWN w
               WHERE w.EQUIP_ID = p.EQUIP_ID
                 AND w.PLANNED_YN = 0
                 AND w.START_TS < p.PLAN_END_TS
                 AND w.END_TS > p.PLAN_START_TS
               GROUP BY
                     p.EQUIP_ID
                   , p.WORK_DT
          ), OUT_SUM AS (
              SELECT
                     r.EQUIP_ID
                   , r.WORK_DT
                   , SUM(r.GOOD_QTY) AS GOOD_QTY
                   , SUM(r.NG_QTY) AS NG_QTY
                   , SUM((r.GOOD_QTY + r.NG_QTY) * c.STD_CT_SEC) AS STD_SEC
                FROM EQ_RESULT r
                   , ITEM_CT c
               WHERE c.ITEM_NO = r.ITEM_NO
               GROUP BY
                     r.EQUIP_ID
                   , r.WORK_DT
          ), DAYS AS (
              SELECT
                     p.EQUIP_ID
                   , p.WORK_DT
                   , ROUND((CAST(p.PLAN_END_TS AS DATE) - CAST(p.PLAN_START_TS AS DATE)) * 1440, 2) - p.PLANNED_STOP_MIN AS AVAIL_MIN
                   , COALESCE(m.DOWN_MIN, 0) AS DOWN_MIN
                   , COALESCE(o.GOOD_QTY, 0) AS GOOD_QTY
                   , COALESCE(o.NG_QTY, 0) AS NG_QTY
                   , COALESCE(o.STD_SEC, 0) AS STD_SEC
                FROM EQ_PLAN p
               , DOWN_SUM m
               , OUT_SUM o
               WHERE p.WORK_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')
                 AND p.EQUIP_ID = m.EQUIP_ID(+)
                 AND p.WORK_DT = m.WORK_DT(+)
                 AND p.EQUIP_ID = o.EQUIP_ID(+)
                 AND p.WORK_DT = o.WORK_DT(+)
          )
          SELECT
                 x.EQUIP_ID
               , x.WORK_DT
               , SUM(x.AVAIL_MIN) AS AVAIL_MIN
               , SUM(x.DOWN_MIN) AS DOWN_MIN
               , SUM(x.GOOD_QTY) AS GOOD_QTY
               , SUM(x.NG_QTY) AS NG_QTY
               , ROUND(100.0 * (SUM(x.AVAIL_MIN) - SUM(x.DOWN_MIN)) / NULLIF(SUM(x.AVAIL_MIN), 0), 1) AS AVAILABILITY_PCT
               , ROUND(100.0 * LEAST(1, COALESCE(SUM(x.STD_SEC) / 60 / NULLIF((SUM(x.AVAIL_MIN) - SUM(x.DOWN_MIN)), 0), 0)), 1) AS PERFORMANCE_PCT
               , ROUND(100.0 * SUM(x.GOOD_QTY) / NULLIF(SUM(x.GOOD_QTY) + SUM(x.NG_QTY), 0), 1) AS QUALITY_PCT
               , ROUND(100.0 * (SUM(x.AVAIL_MIN) - SUM(x.DOWN_MIN)) / NULLIF(SUM(x.AVAIL_MIN), 0) * LEAST(1, COALESCE(SUM(x.STD_SEC) / 60 / NULLIF((SUM(x.AVAIL_MIN) - SUM(x.DOWN_MIN)), 0), 0)) * SUM(x.GOOD_QTY) / NULLIF(SUM(x.GOOD_QTY) + SUM(x.NG_QTY), 0), 1) AS OEE_PCT
            FROM DAYS x
           WHERE (:equipId IS NULL OR x.EQUIP_ID = :equipId)
           GROUP BY
                 x.EQUIP_ID
               , x.WORK_DT
           ORDER BY
                 x.EQUIP_ID
               , x.WORK_DT""",
          """
          -- [기준]
          -- 1. 대상: 근무일(WORK_DT)이 :fromDt ~ :toDt 이고 설비 계획(EQ_PLAN)이 있는 날.
          -- 2. 가동 가능 시간(분) = 계획 시작 ~ 끝 − 계획 정지(PLANNED_STOP_MIN). 비가동 기록 중 계획 정지(PLANNED_YN = 1, 점심 등)는
          --    이미 PLANNED_STOP_MIN 에 들어 있으므로 다시 빼지 않는다.
          -- 3. 비가동(분) = 계획 외 비가동(PLANNED_YN = 0) 중 그날 계획 시간과 겹친 부분만(앞뒤를 계획 시간으로 자름).
          -- 4. 가용률 = (가능 − 비가동) ÷ 가능. 성능 = Σ(표준 사이클초 × (양품 + 불량)) ÷ 60 ÷ (가능 − 비가동), 100% 를 넘으면 100%, 실가동이 0 이면 0.
          --    품질 = 양품 ÷ (양품 + 불량). OEE = 가용률 × 성능 × 품질.
          -- 5. 여러 날 · 여러 설비 합계는 분 · 수량을 먼저 더한 뒤 비율을 낸다(날마다 낸 비율을 평균하지 않는다).
          WITH DOWN_SUM AS (
              SELECT
                     p.EQUIP_ID
                   , p.WORK_DT
                   , SUM(ROUND(CAST(EXTRACT(EPOCH FROM (LEAST(w.END_TS, p.PLAN_END_TS) - GREATEST(w.START_TS, p.PLAN_START_TS))) / 60 AS NUMERIC), 2)) AS DOWN_MIN
                FROM EQ_PLAN p
                   , EQ_DOWN w
               WHERE w.EQUIP_ID = p.EQUIP_ID
                 AND w.PLANNED_YN = 0
                 AND w.START_TS < p.PLAN_END_TS
                 AND w.END_TS > p.PLAN_START_TS
               GROUP BY
                     p.EQUIP_ID
                   , p.WORK_DT
          ), OUT_SUM AS (
              SELECT
                     r.EQUIP_ID
                   , r.WORK_DT
                   , SUM(r.GOOD_QTY) AS GOOD_QTY
                   , SUM(r.NG_QTY) AS NG_QTY
                   , SUM((r.GOOD_QTY + r.NG_QTY) * c.STD_CT_SEC) AS STD_SEC
                FROM EQ_RESULT r
                   , ITEM_CT c
               WHERE c.ITEM_NO = r.ITEM_NO
               GROUP BY
                     r.EQUIP_ID
                   , r.WORK_DT
          ), DAYS AS (
              SELECT
                     p.EQUIP_ID
                   , p.WORK_DT
                   , ROUND(CAST(EXTRACT(EPOCH FROM (p.PLAN_END_TS - p.PLAN_START_TS)) / 60 AS NUMERIC), 2) - p.PLANNED_STOP_MIN AS AVAIL_MIN
                   , COALESCE(m.DOWN_MIN, 0) AS DOWN_MIN
                   , COALESCE(o.GOOD_QTY, 0) AS GOOD_QTY
                   , COALESCE(o.NG_QTY, 0) AS NG_QTY
                   , COALESCE(o.STD_SEC, 0) AS STD_SEC
                FROM EQ_PLAN p
            LEFT JOIN DOWN_SUM m
              ON p.EQUIP_ID = m.EQUIP_ID
                   AND p.WORK_DT = m.WORK_DT
            LEFT JOIN OUT_SUM o
              ON p.EQUIP_ID = o.EQUIP_ID
                   AND p.WORK_DT = o.WORK_DT
               WHERE p.WORK_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')
          )
          SELECT
                 x.EQUIP_ID
               , x.WORK_DT
               , SUM(x.AVAIL_MIN) AS AVAIL_MIN
               , SUM(x.DOWN_MIN) AS DOWN_MIN
               , SUM(x.GOOD_QTY) AS GOOD_QTY
               , SUM(x.NG_QTY) AS NG_QTY
               , ROUND(100.0 * (SUM(x.AVAIL_MIN) - SUM(x.DOWN_MIN)) / NULLIF(SUM(x.AVAIL_MIN), 0), 1) AS AVAILABILITY_PCT
               , ROUND(100.0 * LEAST(1, COALESCE(SUM(x.STD_SEC) / 60 / NULLIF((SUM(x.AVAIL_MIN) - SUM(x.DOWN_MIN)), 0), 0)), 1) AS PERFORMANCE_PCT
               , ROUND(100.0 * SUM(x.GOOD_QTY) / NULLIF(SUM(x.GOOD_QTY) + SUM(x.NG_QTY), 0), 1) AS QUALITY_PCT
               , ROUND(100.0 * (SUM(x.AVAIL_MIN) - SUM(x.DOWN_MIN)) / NULLIF(SUM(x.AVAIL_MIN), 0) * LEAST(1, COALESCE(SUM(x.STD_SEC) / 60 / NULLIF((SUM(x.AVAIL_MIN) - SUM(x.DOWN_MIN)), 0), 0)) * SUM(x.GOOD_QTY) / NULLIF(SUM(x.GOOD_QTY) + SUM(x.NG_QTY), 0), 1) AS OEE_PCT
            FROM DAYS x
           WHERE (:equipId IS NULL OR x.EQUIP_ID = :equipId)
           GROUP BY
                 x.EQUIP_ID
               , x.WORK_DT
           ORDER BY
                 x.EQUIP_ID
               , x.WORK_DT"""),
      ex(BIZ_OEE, "설비별 기간 OEE (+ 전체 줄, 시간 가중)", "기간 전체를 설비별로. 전체 줄은 설비 OEE 의 평균이 아니라 분 · 수량을 모두 더해 다시 계산한 값입니다.",
          """
          -- [기준]
          -- 1. 대상: 근무일(WORK_DT)이 :fromDt ~ :toDt 이고 설비 계획(EQ_PLAN)이 있는 날.
          -- 2. 가동 가능 시간(분) = 계획 시작 ~ 끝 − 계획 정지(PLANNED_STOP_MIN). 비가동 기록 중 계획 정지(PLANNED_YN = 1, 점심 등)는
          --    이미 PLANNED_STOP_MIN 에 들어 있으므로 다시 빼지 않는다.
          -- 3. 비가동(분) = 계획 외 비가동(PLANNED_YN = 0) 중 그날 계획 시간과 겹친 부분만(앞뒤를 계획 시간으로 자름).
          -- 4. 가용률 = (가능 − 비가동) ÷ 가능. 성능 = Σ(표준 사이클초 × (양품 + 불량)) ÷ 60 ÷ (가능 − 비가동), 100% 를 넘으면 100%, 실가동이 0 이면 0.
          --    품질 = 양품 ÷ (양품 + 불량). OEE = 가용률 × 성능 × 품질.
          -- 5. 여러 날 · 여러 설비 합계는 분 · 수량을 먼저 더한 뒤 비율을 낸다(날마다 낸 비율을 평균하지 않는다).
          WITH DOWN_SUM AS (
              SELECT
                     p.EQUIP_ID
                   , p.WORK_DT
                   , SUM(ROUND((CAST(LEAST(w.END_TS, p.PLAN_END_TS) AS DATE) - CAST(GREATEST(w.START_TS, p.PLAN_START_TS) AS DATE)) * 1440, 2)) AS DOWN_MIN
                FROM EQ_PLAN p
                   , EQ_DOWN w
               WHERE w.EQUIP_ID = p.EQUIP_ID
                 AND w.PLANNED_YN = 0
                 AND w.START_TS < p.PLAN_END_TS
                 AND w.END_TS > p.PLAN_START_TS
               GROUP BY
                     p.EQUIP_ID
                   , p.WORK_DT
          ), OUT_SUM AS (
              SELECT
                     r.EQUIP_ID
                   , r.WORK_DT
                   , SUM(r.GOOD_QTY) AS GOOD_QTY
                   , SUM(r.NG_QTY) AS NG_QTY
                   , SUM((r.GOOD_QTY + r.NG_QTY) * c.STD_CT_SEC) AS STD_SEC
                FROM EQ_RESULT r
                   , ITEM_CT c
               WHERE c.ITEM_NO = r.ITEM_NO
               GROUP BY
                     r.EQUIP_ID
                   , r.WORK_DT
          ), DAYS AS (
              SELECT
                     p.EQUIP_ID
                   , p.WORK_DT
                   , ROUND((CAST(p.PLAN_END_TS AS DATE) - CAST(p.PLAN_START_TS AS DATE)) * 1440, 2) - p.PLANNED_STOP_MIN AS AVAIL_MIN
                   , COALESCE(m.DOWN_MIN, 0) AS DOWN_MIN
                   , COALESCE(o.GOOD_QTY, 0) AS GOOD_QTY
                   , COALESCE(o.NG_QTY, 0) AS NG_QTY
                   , COALESCE(o.STD_SEC, 0) AS STD_SEC
                FROM EQ_PLAN p
               , DOWN_SUM m
               , OUT_SUM o
               WHERE p.WORK_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')
                 AND p.EQUIP_ID = m.EQUIP_ID(+)
                 AND p.WORK_DT = m.WORK_DT(+)
                 AND p.EQUIP_ID = o.EQUIP_ID(+)
                 AND p.WORK_DT = o.WORK_DT(+)
          )
          SELECT
                 'ROW' AS ROW_KIND
               , x.EQUIP_ID
               , COUNT(*) AS DAY_CNT
               , SUM(x.AVAIL_MIN) AS AVAIL_MIN
               , SUM(x.DOWN_MIN) AS DOWN_MIN
               , SUM(x.GOOD_QTY) AS GOOD_QTY
               , SUM(x.NG_QTY) AS NG_QTY
               , ROUND(100.0 * (SUM(x.AVAIL_MIN) - SUM(x.DOWN_MIN)) / NULLIF(SUM(x.AVAIL_MIN), 0), 1) AS AVAILABILITY_PCT
               , ROUND(100.0 * LEAST(1, COALESCE(SUM(x.STD_SEC) / 60 / NULLIF((SUM(x.AVAIL_MIN) - SUM(x.DOWN_MIN)), 0), 0)), 1) AS PERFORMANCE_PCT
               , ROUND(100.0 * SUM(x.GOOD_QTY) / NULLIF(SUM(x.GOOD_QTY) + SUM(x.NG_QTY), 0), 1) AS QUALITY_PCT
               , ROUND(100.0 * (SUM(x.AVAIL_MIN) - SUM(x.DOWN_MIN)) / NULLIF(SUM(x.AVAIL_MIN), 0) * LEAST(1, COALESCE(SUM(x.STD_SEC) / 60 / NULLIF((SUM(x.AVAIL_MIN) - SUM(x.DOWN_MIN)), 0), 0)) * SUM(x.GOOD_QTY) / NULLIF(SUM(x.GOOD_QTY) + SUM(x.NG_QTY), 0), 1) AS OEE_PCT
            FROM DAYS x
           GROUP BY
                 x.EQUIP_ID
           UNION ALL
          SELECT
                 'SUM'
               , '전체'
               , COUNT(*)
               , SUM(x.AVAIL_MIN) AS AVAIL_MIN
               , SUM(x.DOWN_MIN) AS DOWN_MIN
               , SUM(x.GOOD_QTY) AS GOOD_QTY
               , SUM(x.NG_QTY) AS NG_QTY
               , ROUND(100.0 * (SUM(x.AVAIL_MIN) - SUM(x.DOWN_MIN)) / NULLIF(SUM(x.AVAIL_MIN), 0), 1) AS AVAILABILITY_PCT
               , ROUND(100.0 * LEAST(1, COALESCE(SUM(x.STD_SEC) / 60 / NULLIF((SUM(x.AVAIL_MIN) - SUM(x.DOWN_MIN)), 0), 0)), 1) AS PERFORMANCE_PCT
               , ROUND(100.0 * SUM(x.GOOD_QTY) / NULLIF(SUM(x.GOOD_QTY) + SUM(x.NG_QTY), 0), 1) AS QUALITY_PCT
               , ROUND(100.0 * (SUM(x.AVAIL_MIN) - SUM(x.DOWN_MIN)) / NULLIF(SUM(x.AVAIL_MIN), 0) * LEAST(1, COALESCE(SUM(x.STD_SEC) / 60 / NULLIF((SUM(x.AVAIL_MIN) - SUM(x.DOWN_MIN)), 0), 0)) * SUM(x.GOOD_QTY) / NULLIF(SUM(x.GOOD_QTY) + SUM(x.NG_QTY), 0), 1) AS OEE_PCT
            FROM DAYS x
          HAVING COUNT(*) > 0
           ORDER BY
                 1 DESC
               , 2""",
          """
          -- [기준]
          -- 1. 대상: 근무일(WORK_DT)이 :fromDt ~ :toDt 이고 설비 계획(EQ_PLAN)이 있는 날.
          -- 2. 가동 가능 시간(분) = 계획 시작 ~ 끝 − 계획 정지(PLANNED_STOP_MIN). 비가동 기록 중 계획 정지(PLANNED_YN = 1, 점심 등)는
          --    이미 PLANNED_STOP_MIN 에 들어 있으므로 다시 빼지 않는다.
          -- 3. 비가동(분) = 계획 외 비가동(PLANNED_YN = 0) 중 그날 계획 시간과 겹친 부분만(앞뒤를 계획 시간으로 자름).
          -- 4. 가용률 = (가능 − 비가동) ÷ 가능. 성능 = Σ(표준 사이클초 × (양품 + 불량)) ÷ 60 ÷ (가능 − 비가동), 100% 를 넘으면 100%, 실가동이 0 이면 0.
          --    품질 = 양품 ÷ (양품 + 불량). OEE = 가용률 × 성능 × 품질.
          -- 5. 여러 날 · 여러 설비 합계는 분 · 수량을 먼저 더한 뒤 비율을 낸다(날마다 낸 비율을 평균하지 않는다).
          WITH DOWN_SUM AS (
              SELECT
                     p.EQUIP_ID
                   , p.WORK_DT
                   , SUM(ROUND(CAST(EXTRACT(EPOCH FROM (LEAST(w.END_TS, p.PLAN_END_TS) - GREATEST(w.START_TS, p.PLAN_START_TS))) / 60 AS NUMERIC), 2)) AS DOWN_MIN
                FROM EQ_PLAN p
                   , EQ_DOWN w
               WHERE w.EQUIP_ID = p.EQUIP_ID
                 AND w.PLANNED_YN = 0
                 AND w.START_TS < p.PLAN_END_TS
                 AND w.END_TS > p.PLAN_START_TS
               GROUP BY
                     p.EQUIP_ID
                   , p.WORK_DT
          ), OUT_SUM AS (
              SELECT
                     r.EQUIP_ID
                   , r.WORK_DT
                   , SUM(r.GOOD_QTY) AS GOOD_QTY
                   , SUM(r.NG_QTY) AS NG_QTY
                   , SUM((r.GOOD_QTY + r.NG_QTY) * c.STD_CT_SEC) AS STD_SEC
                FROM EQ_RESULT r
                   , ITEM_CT c
               WHERE c.ITEM_NO = r.ITEM_NO
               GROUP BY
                     r.EQUIP_ID
                   , r.WORK_DT
          ), DAYS AS (
              SELECT
                     p.EQUIP_ID
                   , p.WORK_DT
                   , ROUND(CAST(EXTRACT(EPOCH FROM (p.PLAN_END_TS - p.PLAN_START_TS)) / 60 AS NUMERIC), 2) - p.PLANNED_STOP_MIN AS AVAIL_MIN
                   , COALESCE(m.DOWN_MIN, 0) AS DOWN_MIN
                   , COALESCE(o.GOOD_QTY, 0) AS GOOD_QTY
                   , COALESCE(o.NG_QTY, 0) AS NG_QTY
                   , COALESCE(o.STD_SEC, 0) AS STD_SEC
                FROM EQ_PLAN p
            LEFT JOIN DOWN_SUM m
              ON p.EQUIP_ID = m.EQUIP_ID
                   AND p.WORK_DT = m.WORK_DT
            LEFT JOIN OUT_SUM o
              ON p.EQUIP_ID = o.EQUIP_ID
                   AND p.WORK_DT = o.WORK_DT
               WHERE p.WORK_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')
          )
          SELECT
                 'ROW' AS ROW_KIND
               , x.EQUIP_ID
               , COUNT(*) AS DAY_CNT
               , SUM(x.AVAIL_MIN) AS AVAIL_MIN
               , SUM(x.DOWN_MIN) AS DOWN_MIN
               , SUM(x.GOOD_QTY) AS GOOD_QTY
               , SUM(x.NG_QTY) AS NG_QTY
               , ROUND(100.0 * (SUM(x.AVAIL_MIN) - SUM(x.DOWN_MIN)) / NULLIF(SUM(x.AVAIL_MIN), 0), 1) AS AVAILABILITY_PCT
               , ROUND(100.0 * LEAST(1, COALESCE(SUM(x.STD_SEC) / 60 / NULLIF((SUM(x.AVAIL_MIN) - SUM(x.DOWN_MIN)), 0), 0)), 1) AS PERFORMANCE_PCT
               , ROUND(100.0 * SUM(x.GOOD_QTY) / NULLIF(SUM(x.GOOD_QTY) + SUM(x.NG_QTY), 0), 1) AS QUALITY_PCT
               , ROUND(100.0 * (SUM(x.AVAIL_MIN) - SUM(x.DOWN_MIN)) / NULLIF(SUM(x.AVAIL_MIN), 0) * LEAST(1, COALESCE(SUM(x.STD_SEC) / 60 / NULLIF((SUM(x.AVAIL_MIN) - SUM(x.DOWN_MIN)), 0), 0)) * SUM(x.GOOD_QTY) / NULLIF(SUM(x.GOOD_QTY) + SUM(x.NG_QTY), 0), 1) AS OEE_PCT
            FROM DAYS x
           GROUP BY
                 x.EQUIP_ID
           UNION ALL
          SELECT
                 'SUM'
               , '전체'
               , COUNT(*)
               , SUM(x.AVAIL_MIN) AS AVAIL_MIN
               , SUM(x.DOWN_MIN) AS DOWN_MIN
               , SUM(x.GOOD_QTY) AS GOOD_QTY
               , SUM(x.NG_QTY) AS NG_QTY
               , ROUND(100.0 * (SUM(x.AVAIL_MIN) - SUM(x.DOWN_MIN)) / NULLIF(SUM(x.AVAIL_MIN), 0), 1) AS AVAILABILITY_PCT
               , ROUND(100.0 * LEAST(1, COALESCE(SUM(x.STD_SEC) / 60 / NULLIF((SUM(x.AVAIL_MIN) - SUM(x.DOWN_MIN)), 0), 0)), 1) AS PERFORMANCE_PCT
               , ROUND(100.0 * SUM(x.GOOD_QTY) / NULLIF(SUM(x.GOOD_QTY) + SUM(x.NG_QTY), 0), 1) AS QUALITY_PCT
               , ROUND(100.0 * (SUM(x.AVAIL_MIN) - SUM(x.DOWN_MIN)) / NULLIF(SUM(x.AVAIL_MIN), 0) * LEAST(1, COALESCE(SUM(x.STD_SEC) / 60 / NULLIF((SUM(x.AVAIL_MIN) - SUM(x.DOWN_MIN)), 0), 0)) * SUM(x.GOOD_QTY) / NULLIF(SUM(x.GOOD_QTY) + SUM(x.NG_QTY), 0), 1) AS OEE_PCT
            FROM DAYS x
          HAVING COUNT(*) > 0
           ORDER BY
                 1 DESC
               , 2"""),
      ex(BIZ_OEE, "비가동 사유 순위 (계획 시간과 겹친 분만, 설비 × 사유)", "계획 외 비가동을 사유별로, 그날 계획 시간과 겹친 분만 더합니다. 근무 전 · 후 비가동은 OEE 에 안 들어가므로 여기서도 뺍니다.",
          """
          -- [기준]
          -- 1. 대상: 근무일(WORK_DT)이 :fromDt ~ :toDt 이고 설비 계획(EQ_PLAN)이 있는 날.
          -- 2. 가동 가능 시간(분) = 계획 시작 ~ 끝 − 계획 정지(PLANNED_STOP_MIN). 비가동 기록 중 계획 정지(PLANNED_YN = 1, 점심 등)는
          --    이미 PLANNED_STOP_MIN 에 들어 있으므로 다시 빼지 않는다.
          -- 3. 비가동(분) = 계획 외 비가동(PLANNED_YN = 0) 중 그날 계획 시간과 겹친 부분만(앞뒤를 계획 시간으로 자름).
          -- 4. 가용률 = (가능 − 비가동) ÷ 가능. 성능 = Σ(표준 사이클초 × (양품 + 불량)) ÷ 60 ÷ (가능 − 비가동), 100% 를 넘으면 100%, 실가동이 0 이면 0.
          --    품질 = 양품 ÷ (양품 + 불량). OEE = 가용률 × 성능 × 품질.
          -- 5. 여러 날 · 여러 설비 합계는 분 · 수량을 먼저 더한 뒤 비율을 낸다(날마다 낸 비율을 평균하지 않는다).
          SELECT
                 w.REASON_NM
               , w.EQUIP_ID
               , COUNT(*) AS DOWN_CNT
               , SUM(ROUND((CAST(LEAST(w.END_TS, p.PLAN_END_TS) AS DATE) - CAST(GREATEST(w.START_TS, p.PLAN_START_TS) AS DATE)) * 1440, 2)) AS DOWN_MIN
               , RANK() OVER (ORDER BY SUM(ROUND((CAST(LEAST(w.END_TS, p.PLAN_END_TS) AS DATE) - CAST(GREATEST(w.START_TS, p.PLAN_START_TS) AS DATE)) * 1440, 2)) DESC) AS MIN_RANK
            FROM EQ_PLAN p
               , EQ_DOWN w
           WHERE w.EQUIP_ID = p.EQUIP_ID
             AND w.PLANNED_YN = 0
             AND w.START_TS < p.PLAN_END_TS
             AND w.END_TS > p.PLAN_START_TS
             AND p.WORK_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')
           GROUP BY
                 w.REASON_NM
               , w.EQUIP_ID
           ORDER BY
                 MIN_RANK
               , w.REASON_NM
               , w.EQUIP_ID""",
          """
          -- [기준]
          -- 1. 대상: 근무일(WORK_DT)이 :fromDt ~ :toDt 이고 설비 계획(EQ_PLAN)이 있는 날.
          -- 2. 가동 가능 시간(분) = 계획 시작 ~ 끝 − 계획 정지(PLANNED_STOP_MIN). 비가동 기록 중 계획 정지(PLANNED_YN = 1, 점심 등)는
          --    이미 PLANNED_STOP_MIN 에 들어 있으므로 다시 빼지 않는다.
          -- 3. 비가동(분) = 계획 외 비가동(PLANNED_YN = 0) 중 그날 계획 시간과 겹친 부분만(앞뒤를 계획 시간으로 자름).
          -- 4. 가용률 = (가능 − 비가동) ÷ 가능. 성능 = Σ(표준 사이클초 × (양품 + 불량)) ÷ 60 ÷ (가능 − 비가동), 100% 를 넘으면 100%, 실가동이 0 이면 0.
          --    품질 = 양품 ÷ (양품 + 불량). OEE = 가용률 × 성능 × 품질.
          -- 5. 여러 날 · 여러 설비 합계는 분 · 수량을 먼저 더한 뒤 비율을 낸다(날마다 낸 비율을 평균하지 않는다).
          SELECT
                 w.REASON_NM
               , w.EQUIP_ID
               , COUNT(*) AS DOWN_CNT
               , SUM(ROUND(CAST(EXTRACT(EPOCH FROM (LEAST(w.END_TS, p.PLAN_END_TS) - GREATEST(w.START_TS, p.PLAN_START_TS))) / 60 AS NUMERIC), 2)) AS DOWN_MIN
               , RANK() OVER (ORDER BY SUM(ROUND(CAST(EXTRACT(EPOCH FROM (LEAST(w.END_TS, p.PLAN_END_TS) - GREATEST(w.START_TS, p.PLAN_START_TS))) / 60 AS NUMERIC), 2)) DESC) AS MIN_RANK
            FROM EQ_PLAN p
               , EQ_DOWN w
           WHERE w.EQUIP_ID = p.EQUIP_ID
             AND w.PLANNED_YN = 0
             AND w.START_TS < p.PLAN_END_TS
             AND w.END_TS > p.PLAN_START_TS
             AND p.WORK_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')
           GROUP BY
                 w.REASON_NM
               , w.EQUIP_ID
           ORDER BY
                 MIN_RANK
               , w.REASON_NM
               , w.EQUIP_ID"""),
      ex(BIZ_OEE, "점검: 같은 설비 비가동 기록끼리 겹친 것", "같은 설비의 계획 외 비가동이 시간이 겹치면 비가동 분이 두 번 더해져 가용률이 낮게 나옵니다. 겹친 쌍과 겹친 분.",
          """
          -- [기준]
          -- 1. 대상: 근무일(WORK_DT)이 :fromDt ~ :toDt 이고 설비 계획(EQ_PLAN)이 있는 날.
          -- 2. 가동 가능 시간(분) = 계획 시작 ~ 끝 − 계획 정지(PLANNED_STOP_MIN). 비가동 기록 중 계획 정지(PLANNED_YN = 1, 점심 등)는
          --    이미 PLANNED_STOP_MIN 에 들어 있으므로 다시 빼지 않는다.
          -- 3. 비가동(분) = 계획 외 비가동(PLANNED_YN = 0) 중 그날 계획 시간과 겹친 부분만(앞뒤를 계획 시간으로 자름).
          SELECT
                 a.EQUIP_ID
               , a.START_TS AS A_START_TS
               , a.END_TS AS A_END_TS
               , a.REASON_NM AS A_REASON
               , b.START_TS AS B_START_TS
               , b.END_TS AS B_END_TS
               , b.REASON_NM AS B_REASON
               , ROUND((CAST(LEAST(a.END_TS, b.END_TS) AS DATE) - CAST(b.START_TS AS DATE)) * 1440, 2) AS OVERLAP_MIN
            FROM EQ_DOWN a
               , EQ_DOWN b
           WHERE b.EQUIP_ID = a.EQUIP_ID
             AND a.PLANNED_YN = 0
             AND b.PLANNED_YN = 0
             AND (b.START_TS > a.START_TS OR (b.START_TS = a.START_TS AND b.END_TS > a.END_TS))
             AND b.START_TS < a.END_TS
           ORDER BY
                 a.EQUIP_ID
               , a.START_TS
               , b.START_TS""",
          """
          -- [기준]
          -- 1. 대상: 근무일(WORK_DT)이 :fromDt ~ :toDt 이고 설비 계획(EQ_PLAN)이 있는 날.
          -- 2. 가동 가능 시간(분) = 계획 시작 ~ 끝 − 계획 정지(PLANNED_STOP_MIN). 비가동 기록 중 계획 정지(PLANNED_YN = 1, 점심 등)는
          --    이미 PLANNED_STOP_MIN 에 들어 있으므로 다시 빼지 않는다.
          -- 3. 비가동(분) = 계획 외 비가동(PLANNED_YN = 0) 중 그날 계획 시간과 겹친 부분만(앞뒤를 계획 시간으로 자름).
          SELECT
                 a.EQUIP_ID
               , a.START_TS AS A_START_TS
               , a.END_TS AS A_END_TS
               , a.REASON_NM AS A_REASON
               , b.START_TS AS B_START_TS
               , b.END_TS AS B_END_TS
               , b.REASON_NM AS B_REASON
               , ROUND(CAST(EXTRACT(EPOCH FROM (LEAST(a.END_TS, b.END_TS) - b.START_TS)) / 60 AS NUMERIC), 2) AS OVERLAP_MIN
            FROM EQ_DOWN a
               , EQ_DOWN b
           WHERE b.EQUIP_ID = a.EQUIP_ID
             AND a.PLANNED_YN = 0
             AND b.PLANNED_YN = 0
             AND (b.START_TS > a.START_TS OR (b.START_TS = a.START_TS AND b.END_TS > a.END_TS))
             AND b.START_TS < a.END_TS
           ORDER BY
                 a.EQUIP_ID
               , a.START_TS
               , b.START_TS"""),
      ex(BIZ_AR, "청구별 잔액 · 연체 상세 (팝업)", "아직 다 못 받은 청구마다 받은 금액 · 잔액 · 원화 잔액 · 연체일 · 구간. 가로표 숫자를 누르면 :custId · :bucket 을 넘깁니다.",
          """
          -- [기준]
          -- 1. 기준일(:baseDt)까지 발행한 청구(INV_DT <= 기준일)와 받은 수금(RCPT_DT <= 기준일)만.
          -- 2. 수금은 고객 + 법인 + 통화마다 모아, 만기일이 이른 청구부터 갚은 것으로 나눈다(같은 만기는 청구번호 순). 개별 지정 매칭은 없다.
          -- 3. 잔액 = 청구 금액 − 나눠 받은 수금. 잔액 0 인 청구는 뺀다.
          -- 4. 연체일 = 기준일 − 만기일. 구간: 만기 전 · 1~30 · 31~60 · 61~90 · 90일 넘음.
          -- 5. 원화 환산 = 잔액 × 기준일 또는 그 전 가장 최근 환율(FX_RATE). KRW 는 1. 환율이 없으면 원화 금액은 비운다.
          -- 6. 수금이 청구보다 많아 남는 돈은 선수금이다(점검 예제).
          WITH RCPT_SUM AS (
              SELECT
                     r.CUST_ID
                   , r.CORP_CD
                   , r.CUR_CD
                   , SUM(r.AMT) AS RCPT_AMT
                FROM AR_RECEIPT r
               WHERE r.RCPT_DT <= TO_DATE(:baseDt, 'YYYY-MM-DD')
               GROUP BY
                     r.CUST_ID
                   , r.CORP_CD
                   , r.CUR_CD
          ), INV_CUM AS (
              SELECT
                     v.INV_NO
                   , v.CUST_ID
                   , v.CORP_CD
                   , v.CUR_CD
                   , v.INV_DT
                   , v.DUE_DT
                   , v.AMT
                   , SUM(v.AMT) OVER (PARTITION BY v.CUST_ID, v.CORP_CD, v.CUR_CD ORDER BY v.DUE_DT, v.INV_NO ROWS UNBOUNDED PRECEDING) AS CUM_AMT
                FROM AR_INVOICE v
               WHERE v.INV_DT <= TO_DATE(:baseDt, 'YYYY-MM-DD')
          ), PAID AS (
              SELECT
                     i.INV_NO
                   , i.CUST_ID
                   , i.CORP_CD
                   , i.CUR_CD
                   , i.INV_DT
                   , i.DUE_DT
                   , i.AMT
                   , LEAST(i.AMT, GREATEST(0, COALESCE(r.RCPT_AMT, 0) - (i.CUM_AMT - i.AMT))) AS PAID_AMT
                FROM INV_CUM i
               , RCPT_SUM r
               WHERE 1 = 1
                 AND i.CUST_ID = r.CUST_ID(+)
                 AND i.CORP_CD = r.CORP_CD(+)
                 AND i.CUR_CD = r.CUR_CD(+)
          ), FX_NOW AS (
              SELECT
                     f.CUR_CD
                   , f.RATE
                FROM FX_RATE f
               WHERE f.RATE_DT = (SELECT
                                         MAX(g.RATE_DT)
                                    FROM FX_RATE g
                                   WHERE g.CUR_CD = f.CUR_CD
                                     AND g.RATE_DT <= TO_DATE(:baseDt, 'YYYY-MM-DD'))
          ), DETAIL AS (
              SELECT
                     p.CORP_CD
                   , p.CUST_ID
                   , p.INV_NO
                   , p.CUR_CD
                   , p.INV_DT
                   , p.DUE_DT
                   , p.AMT
                   , p.PAID_AMT
                   , p.AMT - p.PAID_AMT AS BAL_AMT
                   , ROUND((p.AMT - p.PAID_AMT) * CASE WHEN p.CUR_CD = 'KRW' THEN 1 ELSE f.RATE END, 0) AS BAL_KRW
                   , TRUNC(TO_DATE(:baseDt, 'YYYY-MM-DD') - p.DUE_DT) AS OVERDUE_DAYS
                   , CASE
                          WHEN TRUNC(TO_DATE(:baseDt, 'YYYY-MM-DD') - p.DUE_DT) <= 0 THEN 'NOT_DUE'
                          WHEN TRUNC(TO_DATE(:baseDt, 'YYYY-MM-DD') - p.DUE_DT) <= 30 THEN 'D001_030'
                          WHEN TRUNC(TO_DATE(:baseDt, 'YYYY-MM-DD') - p.DUE_DT) <= 60 THEN 'D031_060'
                          WHEN TRUNC(TO_DATE(:baseDt, 'YYYY-MM-DD') - p.DUE_DT) <= 90 THEN 'D061_090'
                          ELSE 'D091_OVER'
                     END AS AGE_BUCKET
                FROM PAID p
               , FX_NOW f
               WHERE p.AMT - p.PAID_AMT > 0
                 AND p.CUR_CD = f.CUR_CD(+)
          )
          SELECT
                 x.CORP_CD
               , x.CUST_ID
               , x.INV_NO
               , x.CUR_CD
               , x.INV_DT
               , x.DUE_DT
               , x.AMT
               , x.PAID_AMT
               , x.BAL_AMT
               , x.BAL_KRW
               , x.OVERDUE_DAYS
               , x.AGE_BUCKET
            FROM DETAIL x
           WHERE (:custId IS NULL OR x.CUST_ID = :custId)
             AND (:bucket IS NULL OR x.AGE_BUCKET = :bucket)
           ORDER BY
                 x.CORP_CD
               , x.CUST_ID
               , x.DUE_DT
               , x.INV_NO""",
          """
          -- [기준]
          -- 1. 기준일(:baseDt)까지 발행한 청구(INV_DT <= 기준일)와 받은 수금(RCPT_DT <= 기준일)만.
          -- 2. 수금은 고객 + 법인 + 통화마다 모아, 만기일이 이른 청구부터 갚은 것으로 나눈다(같은 만기는 청구번호 순). 개별 지정 매칭은 없다.
          -- 3. 잔액 = 청구 금액 − 나눠 받은 수금. 잔액 0 인 청구는 뺀다.
          -- 4. 연체일 = 기준일 − 만기일. 구간: 만기 전 · 1~30 · 31~60 · 61~90 · 90일 넘음.
          -- 5. 원화 환산 = 잔액 × 기준일 또는 그 전 가장 최근 환율(FX_RATE). KRW 는 1. 환율이 없으면 원화 금액은 비운다.
          -- 6. 수금이 청구보다 많아 남는 돈은 선수금이다(점검 예제).
          WITH RCPT_SUM AS (
              SELECT
                     r.CUST_ID
                   , r.CORP_CD
                   , r.CUR_CD
                   , SUM(r.AMT) AS RCPT_AMT
                FROM AR_RECEIPT r
               WHERE r.RCPT_DT <= TO_DATE(:baseDt, 'YYYY-MM-DD')
               GROUP BY
                     r.CUST_ID
                   , r.CORP_CD
                   , r.CUR_CD
          ), INV_CUM AS (
              SELECT
                     v.INV_NO
                   , v.CUST_ID
                   , v.CORP_CD
                   , v.CUR_CD
                   , v.INV_DT
                   , v.DUE_DT
                   , v.AMT
                   , SUM(v.AMT) OVER (PARTITION BY v.CUST_ID, v.CORP_CD, v.CUR_CD ORDER BY v.DUE_DT, v.INV_NO ROWS UNBOUNDED PRECEDING) AS CUM_AMT
                FROM AR_INVOICE v
               WHERE v.INV_DT <= TO_DATE(:baseDt, 'YYYY-MM-DD')
          ), PAID AS (
              SELECT
                     i.INV_NO
                   , i.CUST_ID
                   , i.CORP_CD
                   , i.CUR_CD
                   , i.INV_DT
                   , i.DUE_DT
                   , i.AMT
                   , LEAST(i.AMT, GREATEST(0, COALESCE(r.RCPT_AMT, 0) - (i.CUM_AMT - i.AMT))) AS PAID_AMT
                FROM INV_CUM i
            LEFT JOIN RCPT_SUM r
              ON i.CUST_ID = r.CUST_ID
                   AND i.CORP_CD = r.CORP_CD
                   AND i.CUR_CD = r.CUR_CD
               WHERE 1 = 1
          ), FX_NOW AS (
              SELECT
                     f.CUR_CD
                   , f.RATE
                FROM FX_RATE f
               WHERE f.RATE_DT = (SELECT
                                         MAX(g.RATE_DT)
                                    FROM FX_RATE g
                                   WHERE g.CUR_CD = f.CUR_CD
                                     AND g.RATE_DT <= TO_DATE(:baseDt, 'YYYY-MM-DD'))
          ), DETAIL AS (
              SELECT
                     p.CORP_CD
                   , p.CUST_ID
                   , p.INV_NO
                   , p.CUR_CD
                   , p.INV_DT
                   , p.DUE_DT
                   , p.AMT
                   , p.PAID_AMT
                   , p.AMT - p.PAID_AMT AS BAL_AMT
                   , ROUND((p.AMT - p.PAID_AMT) * CASE WHEN p.CUR_CD = 'KRW' THEN 1 ELSE f.RATE END, 0) AS BAL_KRW
                   , (TO_DATE(:baseDt, 'YYYY-MM-DD') - p.DUE_DT) AS OVERDUE_DAYS
                   , CASE
                          WHEN (TO_DATE(:baseDt, 'YYYY-MM-DD') - p.DUE_DT) <= 0 THEN 'NOT_DUE'
                          WHEN (TO_DATE(:baseDt, 'YYYY-MM-DD') - p.DUE_DT) <= 30 THEN 'D001_030'
                          WHEN (TO_DATE(:baseDt, 'YYYY-MM-DD') - p.DUE_DT) <= 60 THEN 'D031_060'
                          WHEN (TO_DATE(:baseDt, 'YYYY-MM-DD') - p.DUE_DT) <= 90 THEN 'D061_090'
                          ELSE 'D091_OVER'
                     END AS AGE_BUCKET
                FROM PAID p
            LEFT JOIN FX_NOW f
              ON p.CUR_CD = f.CUR_CD
               WHERE p.AMT - p.PAID_AMT > 0
          )
          SELECT
                 x.CORP_CD
               , x.CUST_ID
               , x.INV_NO
               , x.CUR_CD
               , x.INV_DT
               , x.DUE_DT
               , x.AMT
               , x.PAID_AMT
               , x.BAL_AMT
               , x.BAL_KRW
               , x.OVERDUE_DAYS
               , x.AGE_BUCKET
            FROM DETAIL x
           WHERE (:custId IS NULL OR x.CUST_ID = :custId)
             AND (:bucket IS NULL OR x.AGE_BUCKET = :bucket)
           ORDER BY
                 x.CORP_CD
               , x.CUST_ID
               , x.DUE_DT
               , x.INV_NO"""),
      ex(BIZ_AR, "고객별 연령 가로표 (원화, + 합계 줄)", "고객 한 줄에 연체 구간마다 원화 잔액. 맨 끝은 전체 합계. 통화가 달라도 원화로 더합니다.",
          """
          -- [기준]
          -- 1. 기준일(:baseDt)까지 발행한 청구(INV_DT <= 기준일)와 받은 수금(RCPT_DT <= 기준일)만.
          -- 2. 수금은 고객 + 법인 + 통화마다 모아, 만기일이 이른 청구부터 갚은 것으로 나눈다(같은 만기는 청구번호 순). 개별 지정 매칭은 없다.
          -- 3. 잔액 = 청구 금액 − 나눠 받은 수금. 잔액 0 인 청구는 뺀다.
          -- 4. 연체일 = 기준일 − 만기일. 구간: 만기 전 · 1~30 · 31~60 · 61~90 · 90일 넘음.
          -- 5. 원화 환산 = 잔액 × 기준일 또는 그 전 가장 최근 환율(FX_RATE). KRW 는 1. 환율이 없으면 원화 금액은 비운다.
          -- 6. 수금이 청구보다 많아 남는 돈은 선수금이다(점검 예제).
          WITH RCPT_SUM AS (
              SELECT
                     r.CUST_ID
                   , r.CORP_CD
                   , r.CUR_CD
                   , SUM(r.AMT) AS RCPT_AMT
                FROM AR_RECEIPT r
               WHERE r.RCPT_DT <= TO_DATE(:baseDt, 'YYYY-MM-DD')
               GROUP BY
                     r.CUST_ID
                   , r.CORP_CD
                   , r.CUR_CD
          ), INV_CUM AS (
              SELECT
                     v.INV_NO
                   , v.CUST_ID
                   , v.CORP_CD
                   , v.CUR_CD
                   , v.INV_DT
                   , v.DUE_DT
                   , v.AMT
                   , SUM(v.AMT) OVER (PARTITION BY v.CUST_ID, v.CORP_CD, v.CUR_CD ORDER BY v.DUE_DT, v.INV_NO ROWS UNBOUNDED PRECEDING) AS CUM_AMT
                FROM AR_INVOICE v
               WHERE v.INV_DT <= TO_DATE(:baseDt, 'YYYY-MM-DD')
          ), PAID AS (
              SELECT
                     i.INV_NO
                   , i.CUST_ID
                   , i.CORP_CD
                   , i.CUR_CD
                   , i.INV_DT
                   , i.DUE_DT
                   , i.AMT
                   , LEAST(i.AMT, GREATEST(0, COALESCE(r.RCPT_AMT, 0) - (i.CUM_AMT - i.AMT))) AS PAID_AMT
                FROM INV_CUM i
               , RCPT_SUM r
               WHERE 1 = 1
                 AND i.CUST_ID = r.CUST_ID(+)
                 AND i.CORP_CD = r.CORP_CD(+)
                 AND i.CUR_CD = r.CUR_CD(+)
          ), FX_NOW AS (
              SELECT
                     f.CUR_CD
                   , f.RATE
                FROM FX_RATE f
               WHERE f.RATE_DT = (SELECT
                                         MAX(g.RATE_DT)
                                    FROM FX_RATE g
                                   WHERE g.CUR_CD = f.CUR_CD
                                     AND g.RATE_DT <= TO_DATE(:baseDt, 'YYYY-MM-DD'))
          ), DETAIL AS (
              SELECT
                     p.CORP_CD
                   , p.CUST_ID
                   , p.INV_NO
                   , p.CUR_CD
                   , p.INV_DT
                   , p.DUE_DT
                   , p.AMT
                   , p.PAID_AMT
                   , p.AMT - p.PAID_AMT AS BAL_AMT
                   , ROUND((p.AMT - p.PAID_AMT) * CASE WHEN p.CUR_CD = 'KRW' THEN 1 ELSE f.RATE END, 0) AS BAL_KRW
                   , TRUNC(TO_DATE(:baseDt, 'YYYY-MM-DD') - p.DUE_DT) AS OVERDUE_DAYS
                   , CASE
                          WHEN TRUNC(TO_DATE(:baseDt, 'YYYY-MM-DD') - p.DUE_DT) <= 0 THEN 'NOT_DUE'
                          WHEN TRUNC(TO_DATE(:baseDt, 'YYYY-MM-DD') - p.DUE_DT) <= 30 THEN 'D001_030'
                          WHEN TRUNC(TO_DATE(:baseDt, 'YYYY-MM-DD') - p.DUE_DT) <= 60 THEN 'D031_060'
                          WHEN TRUNC(TO_DATE(:baseDt, 'YYYY-MM-DD') - p.DUE_DT) <= 90 THEN 'D061_090'
                          ELSE 'D091_OVER'
                     END AS AGE_BUCKET
                FROM PAID p
               , FX_NOW f
               WHERE p.AMT - p.PAID_AMT > 0
                 AND p.CUR_CD = f.CUR_CD(+)
          )
          SELECT
                 'ROW' AS ROW_KIND
               , x.CORP_CD
               , x.CUST_ID
               , COUNT(*) AS INV_CNT
               , SUM(CASE WHEN x.AGE_BUCKET = 'NOT_DUE' THEN x.BAL_KRW ELSE 0 END) AS NOT_DUE_KRW
               , SUM(CASE WHEN x.AGE_BUCKET = 'D001_030' THEN x.BAL_KRW ELSE 0 END) AS D001_030_KRW
               , SUM(CASE WHEN x.AGE_BUCKET = 'D031_060' THEN x.BAL_KRW ELSE 0 END) AS D031_060_KRW
               , SUM(CASE WHEN x.AGE_BUCKET = 'D061_090' THEN x.BAL_KRW ELSE 0 END) AS D061_090_KRW
               , SUM(CASE WHEN x.AGE_BUCKET = 'D091_OVER' THEN x.BAL_KRW ELSE 0 END) AS D091_OVER_KRW
               , SUM(x.BAL_KRW) AS TOTAL_KRW
            FROM DETAIL x
           GROUP BY
                 x.CORP_CD
               , x.CUST_ID
           UNION ALL
          SELECT
                 'SUM'
               , NULL
               , NULL
               , COUNT(*) AS INV_CNT
               , SUM(CASE WHEN x.AGE_BUCKET = 'NOT_DUE' THEN x.BAL_KRW ELSE 0 END) AS NOT_DUE_KRW
               , SUM(CASE WHEN x.AGE_BUCKET = 'D001_030' THEN x.BAL_KRW ELSE 0 END) AS D001_030_KRW
               , SUM(CASE WHEN x.AGE_BUCKET = 'D031_060' THEN x.BAL_KRW ELSE 0 END) AS D031_060_KRW
               , SUM(CASE WHEN x.AGE_BUCKET = 'D061_090' THEN x.BAL_KRW ELSE 0 END) AS D061_090_KRW
               , SUM(CASE WHEN x.AGE_BUCKET = 'D091_OVER' THEN x.BAL_KRW ELSE 0 END) AS D091_OVER_KRW
               , SUM(x.BAL_KRW) AS TOTAL_KRW
            FROM DETAIL x
          HAVING COUNT(*) > 0
           ORDER BY
                 1 DESC
               , 2
               , 3""",
          """
          -- [기준]
          -- 1. 기준일(:baseDt)까지 발행한 청구(INV_DT <= 기준일)와 받은 수금(RCPT_DT <= 기준일)만.
          -- 2. 수금은 고객 + 법인 + 통화마다 모아, 만기일이 이른 청구부터 갚은 것으로 나눈다(같은 만기는 청구번호 순). 개별 지정 매칭은 없다.
          -- 3. 잔액 = 청구 금액 − 나눠 받은 수금. 잔액 0 인 청구는 뺀다.
          -- 4. 연체일 = 기준일 − 만기일. 구간: 만기 전 · 1~30 · 31~60 · 61~90 · 90일 넘음.
          -- 5. 원화 환산 = 잔액 × 기준일 또는 그 전 가장 최근 환율(FX_RATE). KRW 는 1. 환율이 없으면 원화 금액은 비운다.
          -- 6. 수금이 청구보다 많아 남는 돈은 선수금이다(점검 예제).
          WITH RCPT_SUM AS (
              SELECT
                     r.CUST_ID
                   , r.CORP_CD
                   , r.CUR_CD
                   , SUM(r.AMT) AS RCPT_AMT
                FROM AR_RECEIPT r
               WHERE r.RCPT_DT <= TO_DATE(:baseDt, 'YYYY-MM-DD')
               GROUP BY
                     r.CUST_ID
                   , r.CORP_CD
                   , r.CUR_CD
          ), INV_CUM AS (
              SELECT
                     v.INV_NO
                   , v.CUST_ID
                   , v.CORP_CD
                   , v.CUR_CD
                   , v.INV_DT
                   , v.DUE_DT
                   , v.AMT
                   , SUM(v.AMT) OVER (PARTITION BY v.CUST_ID, v.CORP_CD, v.CUR_CD ORDER BY v.DUE_DT, v.INV_NO ROWS UNBOUNDED PRECEDING) AS CUM_AMT
                FROM AR_INVOICE v
               WHERE v.INV_DT <= TO_DATE(:baseDt, 'YYYY-MM-DD')
          ), PAID AS (
              SELECT
                     i.INV_NO
                   , i.CUST_ID
                   , i.CORP_CD
                   , i.CUR_CD
                   , i.INV_DT
                   , i.DUE_DT
                   , i.AMT
                   , LEAST(i.AMT, GREATEST(0, COALESCE(r.RCPT_AMT, 0) - (i.CUM_AMT - i.AMT))) AS PAID_AMT
                FROM INV_CUM i
            LEFT JOIN RCPT_SUM r
              ON i.CUST_ID = r.CUST_ID
                   AND i.CORP_CD = r.CORP_CD
                   AND i.CUR_CD = r.CUR_CD
               WHERE 1 = 1
          ), FX_NOW AS (
              SELECT
                     f.CUR_CD
                   , f.RATE
                FROM FX_RATE f
               WHERE f.RATE_DT = (SELECT
                                         MAX(g.RATE_DT)
                                    FROM FX_RATE g
                                   WHERE g.CUR_CD = f.CUR_CD
                                     AND g.RATE_DT <= TO_DATE(:baseDt, 'YYYY-MM-DD'))
          ), DETAIL AS (
              SELECT
                     p.CORP_CD
                   , p.CUST_ID
                   , p.INV_NO
                   , p.CUR_CD
                   , p.INV_DT
                   , p.DUE_DT
                   , p.AMT
                   , p.PAID_AMT
                   , p.AMT - p.PAID_AMT AS BAL_AMT
                   , ROUND((p.AMT - p.PAID_AMT) * CASE WHEN p.CUR_CD = 'KRW' THEN 1 ELSE f.RATE END, 0) AS BAL_KRW
                   , (TO_DATE(:baseDt, 'YYYY-MM-DD') - p.DUE_DT) AS OVERDUE_DAYS
                   , CASE
                          WHEN (TO_DATE(:baseDt, 'YYYY-MM-DD') - p.DUE_DT) <= 0 THEN 'NOT_DUE'
                          WHEN (TO_DATE(:baseDt, 'YYYY-MM-DD') - p.DUE_DT) <= 30 THEN 'D001_030'
                          WHEN (TO_DATE(:baseDt, 'YYYY-MM-DD') - p.DUE_DT) <= 60 THEN 'D031_060'
                          WHEN (TO_DATE(:baseDt, 'YYYY-MM-DD') - p.DUE_DT) <= 90 THEN 'D061_090'
                          ELSE 'D091_OVER'
                     END AS AGE_BUCKET
                FROM PAID p
            LEFT JOIN FX_NOW f
              ON p.CUR_CD = f.CUR_CD
               WHERE p.AMT - p.PAID_AMT > 0
          )
          SELECT
                 'ROW' AS ROW_KIND
               , x.CORP_CD
               , x.CUST_ID
               , COUNT(*) AS INV_CNT
               , SUM(CASE WHEN x.AGE_BUCKET = 'NOT_DUE' THEN x.BAL_KRW ELSE 0 END) AS NOT_DUE_KRW
               , SUM(CASE WHEN x.AGE_BUCKET = 'D001_030' THEN x.BAL_KRW ELSE 0 END) AS D001_030_KRW
               , SUM(CASE WHEN x.AGE_BUCKET = 'D031_060' THEN x.BAL_KRW ELSE 0 END) AS D031_060_KRW
               , SUM(CASE WHEN x.AGE_BUCKET = 'D061_090' THEN x.BAL_KRW ELSE 0 END) AS D061_090_KRW
               , SUM(CASE WHEN x.AGE_BUCKET = 'D091_OVER' THEN x.BAL_KRW ELSE 0 END) AS D091_OVER_KRW
               , SUM(x.BAL_KRW) AS TOTAL_KRW
            FROM DETAIL x
           GROUP BY
                 x.CORP_CD
               , x.CUST_ID
           UNION ALL
          SELECT
                 'SUM'
               , NULL
               , NULL
               , COUNT(*) AS INV_CNT
               , SUM(CASE WHEN x.AGE_BUCKET = 'NOT_DUE' THEN x.BAL_KRW ELSE 0 END) AS NOT_DUE_KRW
               , SUM(CASE WHEN x.AGE_BUCKET = 'D001_030' THEN x.BAL_KRW ELSE 0 END) AS D001_030_KRW
               , SUM(CASE WHEN x.AGE_BUCKET = 'D031_060' THEN x.BAL_KRW ELSE 0 END) AS D031_060_KRW
               , SUM(CASE WHEN x.AGE_BUCKET = 'D061_090' THEN x.BAL_KRW ELSE 0 END) AS D061_090_KRW
               , SUM(CASE WHEN x.AGE_BUCKET = 'D091_OVER' THEN x.BAL_KRW ELSE 0 END) AS D091_OVER_KRW
               , SUM(x.BAL_KRW) AS TOTAL_KRW
            FROM DETAIL x
          HAVING COUNT(*) > 0
           ORDER BY
                 1 DESC
               , 2
               , 3"""),
      ex(BIZ_AR, "법인별 연체 비중 막대 (만기 지남 · 90일 넘음)", "법인마다 원화 잔액 중 만기가 지난 비중과 90일 넘은 비중. 두 막대를 나란히 그리면 됩니다.",
          """
          -- [기준]
          -- 1. 기준일(:baseDt)까지 발행한 청구(INV_DT <= 기준일)와 받은 수금(RCPT_DT <= 기준일)만.
          -- 2. 수금은 고객 + 법인 + 통화마다 모아, 만기일이 이른 청구부터 갚은 것으로 나눈다(같은 만기는 청구번호 순). 개별 지정 매칭은 없다.
          -- 3. 잔액 = 청구 금액 − 나눠 받은 수금. 잔액 0 인 청구는 뺀다.
          -- 4. 연체일 = 기준일 − 만기일. 구간: 만기 전 · 1~30 · 31~60 · 61~90 · 90일 넘음.
          -- 5. 원화 환산 = 잔액 × 기준일 또는 그 전 가장 최근 환율(FX_RATE). KRW 는 1. 환율이 없으면 원화 금액은 비운다.
          -- 6. 수금이 청구보다 많아 남는 돈은 선수금이다(점검 예제).
          WITH RCPT_SUM AS (
              SELECT
                     r.CUST_ID
                   , r.CORP_CD
                   , r.CUR_CD
                   , SUM(r.AMT) AS RCPT_AMT
                FROM AR_RECEIPT r
               WHERE r.RCPT_DT <= TO_DATE(:baseDt, 'YYYY-MM-DD')
               GROUP BY
                     r.CUST_ID
                   , r.CORP_CD
                   , r.CUR_CD
          ), INV_CUM AS (
              SELECT
                     v.INV_NO
                   , v.CUST_ID
                   , v.CORP_CD
                   , v.CUR_CD
                   , v.INV_DT
                   , v.DUE_DT
                   , v.AMT
                   , SUM(v.AMT) OVER (PARTITION BY v.CUST_ID, v.CORP_CD, v.CUR_CD ORDER BY v.DUE_DT, v.INV_NO ROWS UNBOUNDED PRECEDING) AS CUM_AMT
                FROM AR_INVOICE v
               WHERE v.INV_DT <= TO_DATE(:baseDt, 'YYYY-MM-DD')
          ), PAID AS (
              SELECT
                     i.INV_NO
                   , i.CUST_ID
                   , i.CORP_CD
                   , i.CUR_CD
                   , i.INV_DT
                   , i.DUE_DT
                   , i.AMT
                   , LEAST(i.AMT, GREATEST(0, COALESCE(r.RCPT_AMT, 0) - (i.CUM_AMT - i.AMT))) AS PAID_AMT
                FROM INV_CUM i
               , RCPT_SUM r
               WHERE 1 = 1
                 AND i.CUST_ID = r.CUST_ID(+)
                 AND i.CORP_CD = r.CORP_CD(+)
                 AND i.CUR_CD = r.CUR_CD(+)
          ), FX_NOW AS (
              SELECT
                     f.CUR_CD
                   , f.RATE
                FROM FX_RATE f
               WHERE f.RATE_DT = (SELECT
                                         MAX(g.RATE_DT)
                                    FROM FX_RATE g
                                   WHERE g.CUR_CD = f.CUR_CD
                                     AND g.RATE_DT <= TO_DATE(:baseDt, 'YYYY-MM-DD'))
          ), DETAIL AS (
              SELECT
                     p.CORP_CD
                   , p.CUST_ID
                   , p.INV_NO
                   , p.CUR_CD
                   , p.INV_DT
                   , p.DUE_DT
                   , p.AMT
                   , p.PAID_AMT
                   , p.AMT - p.PAID_AMT AS BAL_AMT
                   , ROUND((p.AMT - p.PAID_AMT) * CASE WHEN p.CUR_CD = 'KRW' THEN 1 ELSE f.RATE END, 0) AS BAL_KRW
                   , TRUNC(TO_DATE(:baseDt, 'YYYY-MM-DD') - p.DUE_DT) AS OVERDUE_DAYS
                   , CASE
                          WHEN TRUNC(TO_DATE(:baseDt, 'YYYY-MM-DD') - p.DUE_DT) <= 0 THEN 'NOT_DUE'
                          WHEN TRUNC(TO_DATE(:baseDt, 'YYYY-MM-DD') - p.DUE_DT) <= 30 THEN 'D001_030'
                          WHEN TRUNC(TO_DATE(:baseDt, 'YYYY-MM-DD') - p.DUE_DT) <= 60 THEN 'D031_060'
                          WHEN TRUNC(TO_DATE(:baseDt, 'YYYY-MM-DD') - p.DUE_DT) <= 90 THEN 'D061_090'
                          ELSE 'D091_OVER'
                     END AS AGE_BUCKET
                FROM PAID p
               , FX_NOW f
               WHERE p.AMT - p.PAID_AMT > 0
                 AND p.CUR_CD = f.CUR_CD(+)
          )
          SELECT
                 x.CORP_CD
               , SUM(x.BAL_KRW) AS TOTAL_KRW
               , SUM(CASE WHEN x.AGE_BUCKET <> 'NOT_DUE' THEN x.BAL_KRW ELSE 0 END) AS OVERDUE_KRW
               , ROUND(100.0 * SUM(CASE WHEN x.AGE_BUCKET <> 'NOT_DUE' THEN x.BAL_KRW ELSE 0 END) / NULLIF(SUM(x.BAL_KRW), 0), 1) AS OVERDUE_PCT
               , ROUND(100.0 * SUM(CASE WHEN x.AGE_BUCKET = 'D091_OVER' THEN x.BAL_KRW ELSE 0 END) / NULLIF(SUM(x.BAL_KRW), 0), 1) AS OVER_90_PCT
            FROM DETAIL x
           GROUP BY
                 x.CORP_CD
           ORDER BY
                 x.CORP_CD""",
          """
          -- [기준]
          -- 1. 기준일(:baseDt)까지 발행한 청구(INV_DT <= 기준일)와 받은 수금(RCPT_DT <= 기준일)만.
          -- 2. 수금은 고객 + 법인 + 통화마다 모아, 만기일이 이른 청구부터 갚은 것으로 나눈다(같은 만기는 청구번호 순). 개별 지정 매칭은 없다.
          -- 3. 잔액 = 청구 금액 − 나눠 받은 수금. 잔액 0 인 청구는 뺀다.
          -- 4. 연체일 = 기준일 − 만기일. 구간: 만기 전 · 1~30 · 31~60 · 61~90 · 90일 넘음.
          -- 5. 원화 환산 = 잔액 × 기준일 또는 그 전 가장 최근 환율(FX_RATE). KRW 는 1. 환율이 없으면 원화 금액은 비운다.
          -- 6. 수금이 청구보다 많아 남는 돈은 선수금이다(점검 예제).
          WITH RCPT_SUM AS (
              SELECT
                     r.CUST_ID
                   , r.CORP_CD
                   , r.CUR_CD
                   , SUM(r.AMT) AS RCPT_AMT
                FROM AR_RECEIPT r
               WHERE r.RCPT_DT <= TO_DATE(:baseDt, 'YYYY-MM-DD')
               GROUP BY
                     r.CUST_ID
                   , r.CORP_CD
                   , r.CUR_CD
          ), INV_CUM AS (
              SELECT
                     v.INV_NO
                   , v.CUST_ID
                   , v.CORP_CD
                   , v.CUR_CD
                   , v.INV_DT
                   , v.DUE_DT
                   , v.AMT
                   , SUM(v.AMT) OVER (PARTITION BY v.CUST_ID, v.CORP_CD, v.CUR_CD ORDER BY v.DUE_DT, v.INV_NO ROWS UNBOUNDED PRECEDING) AS CUM_AMT
                FROM AR_INVOICE v
               WHERE v.INV_DT <= TO_DATE(:baseDt, 'YYYY-MM-DD')
          ), PAID AS (
              SELECT
                     i.INV_NO
                   , i.CUST_ID
                   , i.CORP_CD
                   , i.CUR_CD
                   , i.INV_DT
                   , i.DUE_DT
                   , i.AMT
                   , LEAST(i.AMT, GREATEST(0, COALESCE(r.RCPT_AMT, 0) - (i.CUM_AMT - i.AMT))) AS PAID_AMT
                FROM INV_CUM i
            LEFT JOIN RCPT_SUM r
              ON i.CUST_ID = r.CUST_ID
                   AND i.CORP_CD = r.CORP_CD
                   AND i.CUR_CD = r.CUR_CD
               WHERE 1 = 1
          ), FX_NOW AS (
              SELECT
                     f.CUR_CD
                   , f.RATE
                FROM FX_RATE f
               WHERE f.RATE_DT = (SELECT
                                         MAX(g.RATE_DT)
                                    FROM FX_RATE g
                                   WHERE g.CUR_CD = f.CUR_CD
                                     AND g.RATE_DT <= TO_DATE(:baseDt, 'YYYY-MM-DD'))
          ), DETAIL AS (
              SELECT
                     p.CORP_CD
                   , p.CUST_ID
                   , p.INV_NO
                   , p.CUR_CD
                   , p.INV_DT
                   , p.DUE_DT
                   , p.AMT
                   , p.PAID_AMT
                   , p.AMT - p.PAID_AMT AS BAL_AMT
                   , ROUND((p.AMT - p.PAID_AMT) * CASE WHEN p.CUR_CD = 'KRW' THEN 1 ELSE f.RATE END, 0) AS BAL_KRW
                   , (TO_DATE(:baseDt, 'YYYY-MM-DD') - p.DUE_DT) AS OVERDUE_DAYS
                   , CASE
                          WHEN (TO_DATE(:baseDt, 'YYYY-MM-DD') - p.DUE_DT) <= 0 THEN 'NOT_DUE'
                          WHEN (TO_DATE(:baseDt, 'YYYY-MM-DD') - p.DUE_DT) <= 30 THEN 'D001_030'
                          WHEN (TO_DATE(:baseDt, 'YYYY-MM-DD') - p.DUE_DT) <= 60 THEN 'D031_060'
                          WHEN (TO_DATE(:baseDt, 'YYYY-MM-DD') - p.DUE_DT) <= 90 THEN 'D061_090'
                          ELSE 'D091_OVER'
                     END AS AGE_BUCKET
                FROM PAID p
            LEFT JOIN FX_NOW f
              ON p.CUR_CD = f.CUR_CD
               WHERE p.AMT - p.PAID_AMT > 0
          )
          SELECT
                 x.CORP_CD
               , SUM(x.BAL_KRW) AS TOTAL_KRW
               , SUM(CASE WHEN x.AGE_BUCKET <> 'NOT_DUE' THEN x.BAL_KRW ELSE 0 END) AS OVERDUE_KRW
               , ROUND(100.0 * SUM(CASE WHEN x.AGE_BUCKET <> 'NOT_DUE' THEN x.BAL_KRW ELSE 0 END) / NULLIF(SUM(x.BAL_KRW), 0), 1) AS OVERDUE_PCT
               , ROUND(100.0 * SUM(CASE WHEN x.AGE_BUCKET = 'D091_OVER' THEN x.BAL_KRW ELSE 0 END) / NULLIF(SUM(x.BAL_KRW), 0), 1) AS OVER_90_PCT
            FROM DETAIL x
           GROUP BY
                 x.CORP_CD
           ORDER BY
                 x.CORP_CD"""),
      ex(BIZ_AR, "점검: 수금이 청구보다 많은 고객 (선수금)", "고객 + 법인 + 통화마다 기준일까지 수금 합이 청구 합보다 많은 것. 다른 고객 돈이 잘못 들어왔거나 선수금 처리가 필요한 것입니다.",
          """
          -- [기준]
          -- 1. 기준일(:baseDt)까지 발행한 청구(INV_DT <= 기준일)와 받은 수금(RCPT_DT <= 기준일)만.
          -- 2. 수금은 고객 + 법인 + 통화마다 모아, 만기일이 이른 청구부터 갚은 것으로 나눈다(같은 만기는 청구번호 순). 개별 지정 매칭은 없다.
          SELECT
                 r.CORP_CD
               , r.CUST_ID
               , r.CUR_CD
               , r.RCPT_AMT
               , COALESCE(i.INV_AMT, 0) AS INV_AMT
               , r.RCPT_AMT - COALESCE(i.INV_AMT, 0) AS ADVANCE_AMT
            FROM (SELECT
                         x.CUST_ID
                       , x.CORP_CD
                       , x.CUR_CD
                       , SUM(x.AMT) AS RCPT_AMT
                    FROM AR_RECEIPT x
                   WHERE x.RCPT_DT <= TO_DATE(:baseDt, 'YYYY-MM-DD')
                   GROUP BY
                         x.CUST_ID
                       , x.CORP_CD
                       , x.CUR_CD) r
               , (SELECT
                         y.CUST_ID
                       , y.CORP_CD
                       , y.CUR_CD
                       , SUM(y.AMT) AS INV_AMT
                    FROM AR_INVOICE y
                   WHERE y.INV_DT <= TO_DATE(:baseDt, 'YYYY-MM-DD')
                   GROUP BY
                         y.CUST_ID
                       , y.CORP_CD
                       , y.CUR_CD) i
           WHERE i.CUST_ID(+) = r.CUST_ID
             AND i.CORP_CD(+) = r.CORP_CD
             AND i.CUR_CD(+) = r.CUR_CD
             AND r.RCPT_AMT > COALESCE(i.INV_AMT, 0)
           ORDER BY
                 ADVANCE_AMT DESC
               , r.CUST_ID""",
          """
          -- [기준]
          -- 1. 기준일(:baseDt)까지 발행한 청구(INV_DT <= 기준일)와 받은 수금(RCPT_DT <= 기준일)만.
          -- 2. 수금은 고객 + 법인 + 통화마다 모아, 만기일이 이른 청구부터 갚은 것으로 나눈다(같은 만기는 청구번호 순). 개별 지정 매칭은 없다.
          SELECT
                 r.CORP_CD
               , r.CUST_ID
               , r.CUR_CD
               , r.RCPT_AMT
               , COALESCE(i.INV_AMT, 0) AS INV_AMT
               , r.RCPT_AMT - COALESCE(i.INV_AMT, 0) AS ADVANCE_AMT
            FROM (SELECT
                         x.CUST_ID
                       , x.CORP_CD
                       , x.CUR_CD
                       , SUM(x.AMT) AS RCPT_AMT
                    FROM AR_RECEIPT x
                   WHERE x.RCPT_DT <= TO_DATE(:baseDt, 'YYYY-MM-DD')
                   GROUP BY
                         x.CUST_ID
                       , x.CORP_CD
                       , x.CUR_CD) r
            LEFT JOIN (SELECT
                         y.CUST_ID
                       , y.CORP_CD
                       , y.CUR_CD
                       , SUM(y.AMT) AS INV_AMT
                    FROM AR_INVOICE y
                   WHERE y.INV_DT <= TO_DATE(:baseDt, 'YYYY-MM-DD')
                   GROUP BY
                         y.CUST_ID
                       , y.CORP_CD
                       , y.CUR_CD) i
              ON i.CUST_ID = r.CUST_ID
             AND i.CORP_CD = r.CORP_CD
             AND i.CUR_CD = r.CUR_CD
           WHERE r.RCPT_AMT > COALESCE(i.INV_AMT, 0)
           ORDER BY
                 ADVANCE_AMT DESC
               , r.CUST_ID"""),
      ex(BIZ_ATTEND, "일별 근무 시간 상세 (출퇴근 · 휴게 · 야간 · 휴일 · 휴가)", "직원 하루마다 출근 · 퇴근, 근무 · 야간 · 휴일 근무 분, 휴가 인정 분. :empId 로 한 사람만.",
          """
          -- [기준]
          -- 1. 근무일 = 기록 시각에서 :dayCutHour 시간(비우면 6)을 뺀 날짜. 새벽 퇴근은 전날 근무로 본다. 대상은 근무일 :fromDt ~ :toDt.
          -- 2. 출근 = 그 근무일 첫 출근(IN), 퇴근 = 마지막 퇴근(OUT). 퇴근이 없으면 근무 시간을 세지 않고 퇴근 누락으로 센다.
          -- 3. 체류 = 퇴근 − 출근. 휴게는 체류 8시간 이상이면 60분, 4시간 이상이면 30분을 뺀다. 근무 = 체류 − 휴게.
          -- 4. 야간(퇴근이 있는 날만) = 22시 ~ 다음 날 6시(그날 0시 ~ 6시 포함)와 겹친 분. 휴일 근무 = 영업일 달력(WORK_CAL)에서 WORK_YN = 0 인 날의 근무.
          -- 5. 휴가 인정: 영업일의 FULL 은 480분, AM · PM 은 240분을 근무로 인정해 더한다.
          -- 6. 주는 월요일 시작. 주 합계(근무 + 휴가 인정)가 52시간(3,120분)을 넘으면 초과.
          WITH DAY_LOG AS (
              SELECT
                     l.EMP_ID
                   , TRUNC(l.LOG_TS - NUMTODSINTERVAL(COALESCE(TO_NUMBER(:dayCutHour), 6), 'HOUR')) AS WORK_DT
                   , MIN(CASE WHEN l.IO_CD = 'IN' THEN l.LOG_TS END) AS IN_TS
                   , MAX(CASE WHEN l.IO_CD = 'OUT' THEN l.LOG_TS END) AS OUT_TS
                   , SUM(CASE WHEN l.IO_CD = 'IN' THEN 1 ELSE 0 END) AS IN_CNT
                FROM ATTEND_LOG l
               GROUP BY
                     l.EMP_ID
                   , TRUNC(l.LOG_TS - NUMTODSINTERVAL(COALESCE(TO_NUMBER(:dayCutHour), 6), 'HOUR'))
          ), WORKED AS (
              SELECT
                     w.EMP_ID
                   , w.WORK_DT
                   , w.IN_TS
                   , w.OUT_TS
                   , w.IN_CNT
                   , CASE WHEN w.OUT_TS IS NULL THEN 1 ELSE 0 END AS NO_OUT
                   , ROUND((CAST(w.OUT_TS AS DATE) - CAST(w.IN_TS AS DATE)) * 1440, 2) AS STAY_MIN
                   , ROUND((CAST(w.OUT_TS AS DATE) - CAST(w.IN_TS AS DATE)) * 1440, 2)
                     - CASE WHEN ROUND((CAST(w.OUT_TS AS DATE) - CAST(w.IN_TS AS DATE)) * 1440, 2) >= 480 THEN 60 WHEN ROUND((CAST(w.OUT_TS AS DATE) - CAST(w.IN_TS AS DATE)) * 1440, 2) >= 240 THEN 30 ELSE 0 END AS WORK_MIN
                   , CASE WHEN w.OUT_TS IS NOT NULL AND w.IN_TS IS NOT NULL THEN GREATEST(0, ROUND((CAST(LEAST(w.OUT_TS, CAST(w.WORK_DT AS TIMESTAMP) + NUMTODSINTERVAL(30, 'HOUR')) AS DATE) - CAST(GREATEST(w.IN_TS, CAST(w.WORK_DT AS TIMESTAMP) + NUMTODSINTERVAL(22, 'HOUR')) AS DATE)) * 1440, 2))
                        + GREATEST(0, ROUND((CAST(LEAST(w.OUT_TS, CAST(w.WORK_DT AS TIMESTAMP) + NUMTODSINTERVAL(6, 'HOUR')) AS DATE) - CAST(GREATEST(w.IN_TS, CAST(w.WORK_DT AS TIMESTAMP) + NUMTODSINTERVAL(0, 'HOUR')) AS DATE)) * 1440, 2)) END AS NIGHT_MIN
                FROM DAY_LOG w
               WHERE w.WORK_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')
          ), DAYS AS (
              SELECT
                     u.EMP_ID
                   , u.WORK_DT
                   , MAX(u.IN_TS) AS IN_TS
                   , MAX(u.OUT_TS) AS OUT_TS
                   , MAX(u.NO_OUT) AS NO_OUT
                   , MAX(u.IN_CNT) AS IN_CNT
                   , SUM(COALESCE(u.WORK_MIN, 0)) AS WORK_MIN
                   , SUM(COALESCE(u.NIGHT_MIN, 0)) AS NIGHT_MIN
                   , SUM(u.LEAVE_MIN) AS LEAVE_MIN
                FROM (SELECT
                             w.EMP_ID
                           , w.WORK_DT
                           , w.IN_TS
                           , w.OUT_TS
                           , w.NO_OUT
                           , w.IN_CNT
                           , w.WORK_MIN
                           , w.NIGHT_MIN
                           , 0 AS LEAVE_MIN
                        FROM WORKED w
                       UNION ALL
                      SELECT
                             v.EMP_ID
                           , v.LEAVE_DT
                           , NULL
                           , NULL
                           , 0
                           , 0
                           , 0
                           , 0
                           , CASE WHEN v.LEAVE_TYPE = 'FULL' THEN 480 ELSE 240 END
                        FROM EMP_LEAVE v
                           , WORK_CAL c
                       WHERE c.CAL_DT = v.LEAVE_DT
                         AND c.WORK_YN = 1
                         AND v.LEAVE_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')) u
               GROUP BY
                     u.EMP_ID
                   , u.WORK_DT
          ), DETAIL AS (
              SELECT
                     e.DEPT_CD
                   , x.EMP_ID
                   , e.EMP_NAME
                   , x.WORK_DT
                   , TRUNC(x.WORK_DT, 'IW') AS WEEK_START
                   , x.IN_TS
                   , x.OUT_TS
                   , x.NO_OUT
                   , x.IN_CNT
                   , x.WORK_MIN
                   , x.NIGHT_MIN
                   , CASE WHEN c.WORK_YN = 0 THEN x.WORK_MIN ELSE 0 END AS HOLIDAY_MIN
                   , x.LEAVE_MIN
                FROM DAYS x
                   , EMP e
                   , WORK_CAL c
               WHERE e.EMP_ID = x.EMP_ID
                 AND c.CAL_DT = x.WORK_DT
          )
          SELECT
                 x.DEPT_CD
               , x.EMP_ID
               , x.EMP_NAME
               , x.WORK_DT
               , x.IN_TS
               , x.OUT_TS
               , CASE WHEN x.NO_OUT = 1 THEN '퇴근 누락' END AS NOTE
               , x.WORK_MIN
               , x.NIGHT_MIN
               , x.HOLIDAY_MIN
               , x.LEAVE_MIN
            FROM DETAIL x
           WHERE (:empId IS NULL OR x.EMP_ID = :empId)
           ORDER BY
                 x.EMP_ID
               , x.WORK_DT""",
          """
          -- [기준]
          -- 1. 근무일 = 기록 시각에서 :dayCutHour 시간(비우면 6)을 뺀 날짜. 새벽 퇴근은 전날 근무로 본다. 대상은 근무일 :fromDt ~ :toDt.
          -- 2. 출근 = 그 근무일 첫 출근(IN), 퇴근 = 마지막 퇴근(OUT). 퇴근이 없으면 근무 시간을 세지 않고 퇴근 누락으로 센다.
          -- 3. 체류 = 퇴근 − 출근. 휴게는 체류 8시간 이상이면 60분, 4시간 이상이면 30분을 뺀다. 근무 = 체류 − 휴게.
          -- 4. 야간(퇴근이 있는 날만) = 22시 ~ 다음 날 6시(그날 0시 ~ 6시 포함)와 겹친 분. 휴일 근무 = 영업일 달력(WORK_CAL)에서 WORK_YN = 0 인 날의 근무.
          -- 5. 휴가 인정: 영업일의 FULL 은 480분, AM · PM 은 240분을 근무로 인정해 더한다.
          -- 6. 주는 월요일 시작. 주 합계(근무 + 휴가 인정)가 52시간(3,120분)을 넘으면 초과.
          WITH DAY_LOG AS (
              SELECT
                     l.EMP_ID
                   , CAST(l.LOG_TS - COALESCE(:dayCutHour, 6) * INTERVAL '1 hour' AS DATE) AS WORK_DT
                   , MIN(CASE WHEN l.IO_CD = 'IN' THEN l.LOG_TS END) AS IN_TS
                   , MAX(CASE WHEN l.IO_CD = 'OUT' THEN l.LOG_TS END) AS OUT_TS
                   , SUM(CASE WHEN l.IO_CD = 'IN' THEN 1 ELSE 0 END) AS IN_CNT
                FROM ATTEND_LOG l
               GROUP BY
                     l.EMP_ID
                   , CAST(l.LOG_TS - COALESCE(:dayCutHour, 6) * INTERVAL '1 hour' AS DATE)
          ), WORKED AS (
              SELECT
                     w.EMP_ID
                   , w.WORK_DT
                   , w.IN_TS
                   , w.OUT_TS
                   , w.IN_CNT
                   , CASE WHEN w.OUT_TS IS NULL THEN 1 ELSE 0 END AS NO_OUT
                   , ROUND(CAST(EXTRACT(EPOCH FROM (w.OUT_TS - w.IN_TS)) / 60 AS NUMERIC), 2) AS STAY_MIN
                   , ROUND(CAST(EXTRACT(EPOCH FROM (w.OUT_TS - w.IN_TS)) / 60 AS NUMERIC), 2)
                     - CASE WHEN ROUND(CAST(EXTRACT(EPOCH FROM (w.OUT_TS - w.IN_TS)) / 60 AS NUMERIC), 2) >= 480 THEN 60 WHEN ROUND(CAST(EXTRACT(EPOCH FROM (w.OUT_TS - w.IN_TS)) / 60 AS NUMERIC), 2) >= 240 THEN 30 ELSE 0 END AS WORK_MIN
                   , CASE WHEN w.OUT_TS IS NOT NULL AND w.IN_TS IS NOT NULL THEN GREATEST(0, ROUND(CAST(EXTRACT(EPOCH FROM (LEAST(w.OUT_TS, (w.WORK_DT + INTERVAL '30 hour')) - GREATEST(w.IN_TS, (w.WORK_DT + INTERVAL '22 hour')))) / 60 AS NUMERIC), 2))
                        + GREATEST(0, ROUND(CAST(EXTRACT(EPOCH FROM (LEAST(w.OUT_TS, (w.WORK_DT + INTERVAL '6 hour')) - GREATEST(w.IN_TS, (w.WORK_DT + INTERVAL '0 hour')))) / 60 AS NUMERIC), 2)) END AS NIGHT_MIN
                FROM DAY_LOG w
               WHERE w.WORK_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')
          ), DAYS AS (
              SELECT
                     u.EMP_ID
                   , u.WORK_DT
                   , MAX(u.IN_TS) AS IN_TS
                   , MAX(u.OUT_TS) AS OUT_TS
                   , MAX(u.NO_OUT) AS NO_OUT
                   , MAX(u.IN_CNT) AS IN_CNT
                   , SUM(COALESCE(u.WORK_MIN, 0)) AS WORK_MIN
                   , SUM(COALESCE(u.NIGHT_MIN, 0)) AS NIGHT_MIN
                   , SUM(u.LEAVE_MIN) AS LEAVE_MIN
                FROM (SELECT
                             w.EMP_ID
                           , w.WORK_DT
                           , w.IN_TS
                           , w.OUT_TS
                           , w.NO_OUT
                           , w.IN_CNT
                           , w.WORK_MIN
                           , w.NIGHT_MIN
                           , 0 AS LEAVE_MIN
                        FROM WORKED w
                       UNION ALL
                      SELECT
                             v.EMP_ID
                           , v.LEAVE_DT
                           , NULL
                           , NULL
                           , 0
                           , 0
                           , 0
                           , 0
                           , CASE WHEN v.LEAVE_TYPE = 'FULL' THEN 480 ELSE 240 END
                        FROM EMP_LEAVE v
                           , WORK_CAL c
                       WHERE c.CAL_DT = v.LEAVE_DT
                         AND c.WORK_YN = 1
                         AND v.LEAVE_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')) u
               GROUP BY
                     u.EMP_ID
                   , u.WORK_DT
          ), DETAIL AS (
              SELECT
                     e.DEPT_CD
                   , x.EMP_ID
                   , e.EMP_NAME
                   , x.WORK_DT
                   , CAST(DATE_TRUNC('week', x.WORK_DT) AS DATE) AS WEEK_START
                   , x.IN_TS
                   , x.OUT_TS
                   , x.NO_OUT
                   , x.IN_CNT
                   , x.WORK_MIN
                   , x.NIGHT_MIN
                   , CASE WHEN c.WORK_YN = 0 THEN x.WORK_MIN ELSE 0 END AS HOLIDAY_MIN
                   , x.LEAVE_MIN
                FROM DAYS x
                   , EMP e
                   , WORK_CAL c
               WHERE e.EMP_ID = x.EMP_ID
                 AND c.CAL_DT = x.WORK_DT
          )
          SELECT
                 x.DEPT_CD
               , x.EMP_ID
               , x.EMP_NAME
               , x.WORK_DT
               , x.IN_TS
               , x.OUT_TS
               , CASE WHEN x.NO_OUT = 1 THEN '퇴근 누락' END AS NOTE
               , x.WORK_MIN
               , x.NIGHT_MIN
               , x.HOLIDAY_MIN
               , x.LEAVE_MIN
            FROM DETAIL x
           WHERE (:empId IS NULL OR x.EMP_ID = :empId)
           ORDER BY
                 x.EMP_ID
               , x.WORK_DT"""),
      ex(BIZ_ATTEND, "주별 합계와 52시간 넘은 주", "직원 · 주(월요일 시작)마다 근무 + 휴가 인정 시간. OVER_MIN 이 0 보다 크면 그 주는 52시간을 넘었습니다. :overOnly = Y 면 넘은 주만.",
          """
          -- [기준]
          -- 1. 근무일 = 기록 시각에서 :dayCutHour 시간(비우면 6)을 뺀 날짜. 새벽 퇴근은 전날 근무로 본다. 대상은 근무일 :fromDt ~ :toDt.
          -- 2. 출근 = 그 근무일 첫 출근(IN), 퇴근 = 마지막 퇴근(OUT). 퇴근이 없으면 근무 시간을 세지 않고 퇴근 누락으로 센다.
          -- 3. 체류 = 퇴근 − 출근. 휴게는 체류 8시간 이상이면 60분, 4시간 이상이면 30분을 뺀다. 근무 = 체류 − 휴게.
          -- 4. 야간(퇴근이 있는 날만) = 22시 ~ 다음 날 6시(그날 0시 ~ 6시 포함)와 겹친 분. 휴일 근무 = 영업일 달력(WORK_CAL)에서 WORK_YN = 0 인 날의 근무.
          -- 5. 휴가 인정: 영업일의 FULL 은 480분, AM · PM 은 240분을 근무로 인정해 더한다.
          -- 6. 주는 월요일 시작. 주 합계(근무 + 휴가 인정)가 52시간(3,120분)을 넘으면 초과.
          WITH DAY_LOG AS (
              SELECT
                     l.EMP_ID
                   , TRUNC(l.LOG_TS - NUMTODSINTERVAL(COALESCE(TO_NUMBER(:dayCutHour), 6), 'HOUR')) AS WORK_DT
                   , MIN(CASE WHEN l.IO_CD = 'IN' THEN l.LOG_TS END) AS IN_TS
                   , MAX(CASE WHEN l.IO_CD = 'OUT' THEN l.LOG_TS END) AS OUT_TS
                   , SUM(CASE WHEN l.IO_CD = 'IN' THEN 1 ELSE 0 END) AS IN_CNT
                FROM ATTEND_LOG l
               GROUP BY
                     l.EMP_ID
                   , TRUNC(l.LOG_TS - NUMTODSINTERVAL(COALESCE(TO_NUMBER(:dayCutHour), 6), 'HOUR'))
          ), WORKED AS (
              SELECT
                     w.EMP_ID
                   , w.WORK_DT
                   , w.IN_TS
                   , w.OUT_TS
                   , w.IN_CNT
                   , CASE WHEN w.OUT_TS IS NULL THEN 1 ELSE 0 END AS NO_OUT
                   , ROUND((CAST(w.OUT_TS AS DATE) - CAST(w.IN_TS AS DATE)) * 1440, 2) AS STAY_MIN
                   , ROUND((CAST(w.OUT_TS AS DATE) - CAST(w.IN_TS AS DATE)) * 1440, 2)
                     - CASE WHEN ROUND((CAST(w.OUT_TS AS DATE) - CAST(w.IN_TS AS DATE)) * 1440, 2) >= 480 THEN 60 WHEN ROUND((CAST(w.OUT_TS AS DATE) - CAST(w.IN_TS AS DATE)) * 1440, 2) >= 240 THEN 30 ELSE 0 END AS WORK_MIN
                   , CASE WHEN w.OUT_TS IS NOT NULL AND w.IN_TS IS NOT NULL THEN GREATEST(0, ROUND((CAST(LEAST(w.OUT_TS, CAST(w.WORK_DT AS TIMESTAMP) + NUMTODSINTERVAL(30, 'HOUR')) AS DATE) - CAST(GREATEST(w.IN_TS, CAST(w.WORK_DT AS TIMESTAMP) + NUMTODSINTERVAL(22, 'HOUR')) AS DATE)) * 1440, 2))
                        + GREATEST(0, ROUND((CAST(LEAST(w.OUT_TS, CAST(w.WORK_DT AS TIMESTAMP) + NUMTODSINTERVAL(6, 'HOUR')) AS DATE) - CAST(GREATEST(w.IN_TS, CAST(w.WORK_DT AS TIMESTAMP) + NUMTODSINTERVAL(0, 'HOUR')) AS DATE)) * 1440, 2)) END AS NIGHT_MIN
                FROM DAY_LOG w
               WHERE w.WORK_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')
          ), DAYS AS (
              SELECT
                     u.EMP_ID
                   , u.WORK_DT
                   , MAX(u.IN_TS) AS IN_TS
                   , MAX(u.OUT_TS) AS OUT_TS
                   , MAX(u.NO_OUT) AS NO_OUT
                   , MAX(u.IN_CNT) AS IN_CNT
                   , SUM(COALESCE(u.WORK_MIN, 0)) AS WORK_MIN
                   , SUM(COALESCE(u.NIGHT_MIN, 0)) AS NIGHT_MIN
                   , SUM(u.LEAVE_MIN) AS LEAVE_MIN
                FROM (SELECT
                             w.EMP_ID
                           , w.WORK_DT
                           , w.IN_TS
                           , w.OUT_TS
                           , w.NO_OUT
                           , w.IN_CNT
                           , w.WORK_MIN
                           , w.NIGHT_MIN
                           , 0 AS LEAVE_MIN
                        FROM WORKED w
                       UNION ALL
                      SELECT
                             v.EMP_ID
                           , v.LEAVE_DT
                           , NULL
                           , NULL
                           , 0
                           , 0
                           , 0
                           , 0
                           , CASE WHEN v.LEAVE_TYPE = 'FULL' THEN 480 ELSE 240 END
                        FROM EMP_LEAVE v
                           , WORK_CAL c
                       WHERE c.CAL_DT = v.LEAVE_DT
                         AND c.WORK_YN = 1
                         AND v.LEAVE_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')) u
               GROUP BY
                     u.EMP_ID
                   , u.WORK_DT
          ), DETAIL AS (
              SELECT
                     e.DEPT_CD
                   , x.EMP_ID
                   , e.EMP_NAME
                   , x.WORK_DT
                   , TRUNC(x.WORK_DT, 'IW') AS WEEK_START
                   , x.IN_TS
                   , x.OUT_TS
                   , x.NO_OUT
                   , x.IN_CNT
                   , x.WORK_MIN
                   , x.NIGHT_MIN
                   , CASE WHEN c.WORK_YN = 0 THEN x.WORK_MIN ELSE 0 END AS HOLIDAY_MIN
                   , x.LEAVE_MIN
                FROM DAYS x
                   , EMP e
                   , WORK_CAL c
               WHERE e.EMP_ID = x.EMP_ID
                 AND c.CAL_DT = x.WORK_DT
          ), WEEKS AS (
              SELECT
                     x.DEPT_CD
                   , x.EMP_ID
                   , x.EMP_NAME
                   , x.WEEK_START
                   , SUM(x.WORK_MIN) AS WORK_MIN
                   , SUM(x.LEAVE_MIN) AS LEAVE_MIN
                   , SUM(x.WORK_MIN + x.LEAVE_MIN) AS TOTAL_MIN
                   , SUM(x.NIGHT_MIN) AS NIGHT_MIN
                   , SUM(x.HOLIDAY_MIN) AS HOLIDAY_MIN
                FROM DETAIL x
               GROUP BY
                     x.DEPT_CD
                   , x.EMP_ID
                   , x.EMP_NAME
                   , x.WEEK_START
          )
          SELECT
                 w.DEPT_CD
               , w.EMP_ID
               , w.EMP_NAME
               , w.WEEK_START
               , ROUND(w.WORK_MIN / 60, 1) AS WORK_HOURS
               , ROUND(w.LEAVE_MIN / 60, 1) AS LEAVE_HOURS
               , ROUND(w.TOTAL_MIN / 60, 1) AS TOTAL_HOURS
               , GREATEST(0, w.TOTAL_MIN - 3120) AS OVER_MIN
               , ROUND(w.NIGHT_MIN / 60, 1) AS NIGHT_HOURS
               , ROUND(w.HOLIDAY_MIN / 60, 1) AS HOLIDAY_HOURS
            FROM WEEKS w
           WHERE (COALESCE(:overOnly, 'N') <> 'Y' OR w.TOTAL_MIN > 3120)
           ORDER BY
                 w.EMP_ID
               , w.WEEK_START""",
          """
          -- [기준]
          -- 1. 근무일 = 기록 시각에서 :dayCutHour 시간(비우면 6)을 뺀 날짜. 새벽 퇴근은 전날 근무로 본다. 대상은 근무일 :fromDt ~ :toDt.
          -- 2. 출근 = 그 근무일 첫 출근(IN), 퇴근 = 마지막 퇴근(OUT). 퇴근이 없으면 근무 시간을 세지 않고 퇴근 누락으로 센다.
          -- 3. 체류 = 퇴근 − 출근. 휴게는 체류 8시간 이상이면 60분, 4시간 이상이면 30분을 뺀다. 근무 = 체류 − 휴게.
          -- 4. 야간(퇴근이 있는 날만) = 22시 ~ 다음 날 6시(그날 0시 ~ 6시 포함)와 겹친 분. 휴일 근무 = 영업일 달력(WORK_CAL)에서 WORK_YN = 0 인 날의 근무.
          -- 5. 휴가 인정: 영업일의 FULL 은 480분, AM · PM 은 240분을 근무로 인정해 더한다.
          -- 6. 주는 월요일 시작. 주 합계(근무 + 휴가 인정)가 52시간(3,120분)을 넘으면 초과.
          WITH DAY_LOG AS (
              SELECT
                     l.EMP_ID
                   , CAST(l.LOG_TS - COALESCE(:dayCutHour, 6) * INTERVAL '1 hour' AS DATE) AS WORK_DT
                   , MIN(CASE WHEN l.IO_CD = 'IN' THEN l.LOG_TS END) AS IN_TS
                   , MAX(CASE WHEN l.IO_CD = 'OUT' THEN l.LOG_TS END) AS OUT_TS
                   , SUM(CASE WHEN l.IO_CD = 'IN' THEN 1 ELSE 0 END) AS IN_CNT
                FROM ATTEND_LOG l
               GROUP BY
                     l.EMP_ID
                   , CAST(l.LOG_TS - COALESCE(:dayCutHour, 6) * INTERVAL '1 hour' AS DATE)
          ), WORKED AS (
              SELECT
                     w.EMP_ID
                   , w.WORK_DT
                   , w.IN_TS
                   , w.OUT_TS
                   , w.IN_CNT
                   , CASE WHEN w.OUT_TS IS NULL THEN 1 ELSE 0 END AS NO_OUT
                   , ROUND(CAST(EXTRACT(EPOCH FROM (w.OUT_TS - w.IN_TS)) / 60 AS NUMERIC), 2) AS STAY_MIN
                   , ROUND(CAST(EXTRACT(EPOCH FROM (w.OUT_TS - w.IN_TS)) / 60 AS NUMERIC), 2)
                     - CASE WHEN ROUND(CAST(EXTRACT(EPOCH FROM (w.OUT_TS - w.IN_TS)) / 60 AS NUMERIC), 2) >= 480 THEN 60 WHEN ROUND(CAST(EXTRACT(EPOCH FROM (w.OUT_TS - w.IN_TS)) / 60 AS NUMERIC), 2) >= 240 THEN 30 ELSE 0 END AS WORK_MIN
                   , CASE WHEN w.OUT_TS IS NOT NULL AND w.IN_TS IS NOT NULL THEN GREATEST(0, ROUND(CAST(EXTRACT(EPOCH FROM (LEAST(w.OUT_TS, (w.WORK_DT + INTERVAL '30 hour')) - GREATEST(w.IN_TS, (w.WORK_DT + INTERVAL '22 hour')))) / 60 AS NUMERIC), 2))
                        + GREATEST(0, ROUND(CAST(EXTRACT(EPOCH FROM (LEAST(w.OUT_TS, (w.WORK_DT + INTERVAL '6 hour')) - GREATEST(w.IN_TS, (w.WORK_DT + INTERVAL '0 hour')))) / 60 AS NUMERIC), 2)) END AS NIGHT_MIN
                FROM DAY_LOG w
               WHERE w.WORK_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')
          ), DAYS AS (
              SELECT
                     u.EMP_ID
                   , u.WORK_DT
                   , MAX(u.IN_TS) AS IN_TS
                   , MAX(u.OUT_TS) AS OUT_TS
                   , MAX(u.NO_OUT) AS NO_OUT
                   , MAX(u.IN_CNT) AS IN_CNT
                   , SUM(COALESCE(u.WORK_MIN, 0)) AS WORK_MIN
                   , SUM(COALESCE(u.NIGHT_MIN, 0)) AS NIGHT_MIN
                   , SUM(u.LEAVE_MIN) AS LEAVE_MIN
                FROM (SELECT
                             w.EMP_ID
                           , w.WORK_DT
                           , w.IN_TS
                           , w.OUT_TS
                           , w.NO_OUT
                           , w.IN_CNT
                           , w.WORK_MIN
                           , w.NIGHT_MIN
                           , 0 AS LEAVE_MIN
                        FROM WORKED w
                       UNION ALL
                      SELECT
                             v.EMP_ID
                           , v.LEAVE_DT
                           , NULL
                           , NULL
                           , 0
                           , 0
                           , 0
                           , 0
                           , CASE WHEN v.LEAVE_TYPE = 'FULL' THEN 480 ELSE 240 END
                        FROM EMP_LEAVE v
                           , WORK_CAL c
                       WHERE c.CAL_DT = v.LEAVE_DT
                         AND c.WORK_YN = 1
                         AND v.LEAVE_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')) u
               GROUP BY
                     u.EMP_ID
                   , u.WORK_DT
          ), DETAIL AS (
              SELECT
                     e.DEPT_CD
                   , x.EMP_ID
                   , e.EMP_NAME
                   , x.WORK_DT
                   , CAST(DATE_TRUNC('week', x.WORK_DT) AS DATE) AS WEEK_START
                   , x.IN_TS
                   , x.OUT_TS
                   , x.NO_OUT
                   , x.IN_CNT
                   , x.WORK_MIN
                   , x.NIGHT_MIN
                   , CASE WHEN c.WORK_YN = 0 THEN x.WORK_MIN ELSE 0 END AS HOLIDAY_MIN
                   , x.LEAVE_MIN
                FROM DAYS x
                   , EMP e
                   , WORK_CAL c
               WHERE e.EMP_ID = x.EMP_ID
                 AND c.CAL_DT = x.WORK_DT
          ), WEEKS AS (
              SELECT
                     x.DEPT_CD
                   , x.EMP_ID
                   , x.EMP_NAME
                   , x.WEEK_START
                   , SUM(x.WORK_MIN) AS WORK_MIN
                   , SUM(x.LEAVE_MIN) AS LEAVE_MIN
                   , SUM(x.WORK_MIN + x.LEAVE_MIN) AS TOTAL_MIN
                   , SUM(x.NIGHT_MIN) AS NIGHT_MIN
                   , SUM(x.HOLIDAY_MIN) AS HOLIDAY_MIN
                FROM DETAIL x
               GROUP BY
                     x.DEPT_CD
                   , x.EMP_ID
                   , x.EMP_NAME
                   , x.WEEK_START
          )
          SELECT
                 w.DEPT_CD
               , w.EMP_ID
               , w.EMP_NAME
               , w.WEEK_START
               , ROUND(w.WORK_MIN / 60, 1) AS WORK_HOURS
               , ROUND(w.LEAVE_MIN / 60, 1) AS LEAVE_HOURS
               , ROUND(w.TOTAL_MIN / 60, 1) AS TOTAL_HOURS
               , GREATEST(0, w.TOTAL_MIN - 3120) AS OVER_MIN
               , ROUND(w.NIGHT_MIN / 60, 1) AS NIGHT_HOURS
               , ROUND(w.HOLIDAY_MIN / 60, 1) AS HOLIDAY_HOURS
            FROM WEEKS w
           WHERE (COALESCE(:overOnly, 'N') <> 'Y' OR w.TOTAL_MIN > 3120)
           ORDER BY
                 w.EMP_ID
               , w.WEEK_START"""),
      ex(BIZ_ATTEND, "부서별 근태 요약 (평균 근무 · 52시간 초과 인원 · 야간 · 휴일)", "부서 한 줄에 기간 동안 사람 수, 1인 1일 평균 근무 시간(퇴근 누락 날 빼고), 52시간 넘은 주가 있는 사람 수, 야간 · 휴일 근무 합, 퇴근 누락 건수.",
          """
          -- [기준]
          -- 1. 근무일 = 기록 시각에서 :dayCutHour 시간(비우면 6)을 뺀 날짜. 새벽 퇴근은 전날 근무로 본다. 대상은 근무일 :fromDt ~ :toDt.
          -- 2. 출근 = 그 근무일 첫 출근(IN), 퇴근 = 마지막 퇴근(OUT). 퇴근이 없으면 근무 시간을 세지 않고 퇴근 누락으로 센다.
          -- 3. 체류 = 퇴근 − 출근. 휴게는 체류 8시간 이상이면 60분, 4시간 이상이면 30분을 뺀다. 근무 = 체류 − 휴게.
          -- 4. 야간(퇴근이 있는 날만) = 22시 ~ 다음 날 6시(그날 0시 ~ 6시 포함)와 겹친 분. 휴일 근무 = 영업일 달력(WORK_CAL)에서 WORK_YN = 0 인 날의 근무.
          -- 5. 휴가 인정: 영업일의 FULL 은 480분, AM · PM 은 240분을 근무로 인정해 더한다.
          -- 6. 주는 월요일 시작. 주 합계(근무 + 휴가 인정)가 52시간(3,120분)을 넘으면 초과.
          WITH DAY_LOG AS (
              SELECT
                     l.EMP_ID
                   , TRUNC(l.LOG_TS - NUMTODSINTERVAL(COALESCE(TO_NUMBER(:dayCutHour), 6), 'HOUR')) AS WORK_DT
                   , MIN(CASE WHEN l.IO_CD = 'IN' THEN l.LOG_TS END) AS IN_TS
                   , MAX(CASE WHEN l.IO_CD = 'OUT' THEN l.LOG_TS END) AS OUT_TS
                   , SUM(CASE WHEN l.IO_CD = 'IN' THEN 1 ELSE 0 END) AS IN_CNT
                FROM ATTEND_LOG l
               GROUP BY
                     l.EMP_ID
                   , TRUNC(l.LOG_TS - NUMTODSINTERVAL(COALESCE(TO_NUMBER(:dayCutHour), 6), 'HOUR'))
          ), WORKED AS (
              SELECT
                     w.EMP_ID
                   , w.WORK_DT
                   , w.IN_TS
                   , w.OUT_TS
                   , w.IN_CNT
                   , CASE WHEN w.OUT_TS IS NULL THEN 1 ELSE 0 END AS NO_OUT
                   , ROUND((CAST(w.OUT_TS AS DATE) - CAST(w.IN_TS AS DATE)) * 1440, 2) AS STAY_MIN
                   , ROUND((CAST(w.OUT_TS AS DATE) - CAST(w.IN_TS AS DATE)) * 1440, 2)
                     - CASE WHEN ROUND((CAST(w.OUT_TS AS DATE) - CAST(w.IN_TS AS DATE)) * 1440, 2) >= 480 THEN 60 WHEN ROUND((CAST(w.OUT_TS AS DATE) - CAST(w.IN_TS AS DATE)) * 1440, 2) >= 240 THEN 30 ELSE 0 END AS WORK_MIN
                   , CASE WHEN w.OUT_TS IS NOT NULL AND w.IN_TS IS NOT NULL THEN GREATEST(0, ROUND((CAST(LEAST(w.OUT_TS, CAST(w.WORK_DT AS TIMESTAMP) + NUMTODSINTERVAL(30, 'HOUR')) AS DATE) - CAST(GREATEST(w.IN_TS, CAST(w.WORK_DT AS TIMESTAMP) + NUMTODSINTERVAL(22, 'HOUR')) AS DATE)) * 1440, 2))
                        + GREATEST(0, ROUND((CAST(LEAST(w.OUT_TS, CAST(w.WORK_DT AS TIMESTAMP) + NUMTODSINTERVAL(6, 'HOUR')) AS DATE) - CAST(GREATEST(w.IN_TS, CAST(w.WORK_DT AS TIMESTAMP) + NUMTODSINTERVAL(0, 'HOUR')) AS DATE)) * 1440, 2)) END AS NIGHT_MIN
                FROM DAY_LOG w
               WHERE w.WORK_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')
          ), DAYS AS (
              SELECT
                     u.EMP_ID
                   , u.WORK_DT
                   , MAX(u.IN_TS) AS IN_TS
                   , MAX(u.OUT_TS) AS OUT_TS
                   , MAX(u.NO_OUT) AS NO_OUT
                   , MAX(u.IN_CNT) AS IN_CNT
                   , SUM(COALESCE(u.WORK_MIN, 0)) AS WORK_MIN
                   , SUM(COALESCE(u.NIGHT_MIN, 0)) AS NIGHT_MIN
                   , SUM(u.LEAVE_MIN) AS LEAVE_MIN
                FROM (SELECT
                             w.EMP_ID
                           , w.WORK_DT
                           , w.IN_TS
                           , w.OUT_TS
                           , w.NO_OUT
                           , w.IN_CNT
                           , w.WORK_MIN
                           , w.NIGHT_MIN
                           , 0 AS LEAVE_MIN
                        FROM WORKED w
                       UNION ALL
                      SELECT
                             v.EMP_ID
                           , v.LEAVE_DT
                           , NULL
                           , NULL
                           , 0
                           , 0
                           , 0
                           , 0
                           , CASE WHEN v.LEAVE_TYPE = 'FULL' THEN 480 ELSE 240 END
                        FROM EMP_LEAVE v
                           , WORK_CAL c
                       WHERE c.CAL_DT = v.LEAVE_DT
                         AND c.WORK_YN = 1
                         AND v.LEAVE_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')) u
               GROUP BY
                     u.EMP_ID
                   , u.WORK_DT
          ), DETAIL AS (
              SELECT
                     e.DEPT_CD
                   , x.EMP_ID
                   , e.EMP_NAME
                   , x.WORK_DT
                   , TRUNC(x.WORK_DT, 'IW') AS WEEK_START
                   , x.IN_TS
                   , x.OUT_TS
                   , x.NO_OUT
                   , x.IN_CNT
                   , x.WORK_MIN
                   , x.NIGHT_MIN
                   , CASE WHEN c.WORK_YN = 0 THEN x.WORK_MIN ELSE 0 END AS HOLIDAY_MIN
                   , x.LEAVE_MIN
                FROM DAYS x
                   , EMP e
                   , WORK_CAL c
               WHERE e.EMP_ID = x.EMP_ID
                 AND c.CAL_DT = x.WORK_DT
          ), WEEKS AS (
              SELECT
                     x.DEPT_CD
                   , x.EMP_ID
                   , x.EMP_NAME
                   , x.WEEK_START
                   , SUM(x.WORK_MIN) AS WORK_MIN
                   , SUM(x.LEAVE_MIN) AS LEAVE_MIN
                   , SUM(x.WORK_MIN + x.LEAVE_MIN) AS TOTAL_MIN
                   , SUM(x.NIGHT_MIN) AS NIGHT_MIN
                   , SUM(x.HOLIDAY_MIN) AS HOLIDAY_MIN
                FROM DETAIL x
               GROUP BY
                     x.DEPT_CD
                   , x.EMP_ID
                   , x.EMP_NAME
                   , x.WEEK_START
          ), PER_DEPT AS (
              SELECT
                     x.DEPT_CD
                   , COUNT(DISTINCT x.EMP_ID) AS EMP_CNT
                   , ROUND(SUM(CASE WHEN x.NO_OUT = 0 AND x.WORK_MIN > 0 THEN x.WORK_MIN END) / 60
                           / NULLIF(SUM(CASE WHEN x.NO_OUT = 0 AND x.WORK_MIN > 0 THEN 1 ELSE 0 END), 0), 1) AS AVG_DAY_HOURS
                   , ROUND(SUM(x.NIGHT_MIN) / 60, 1) AS NIGHT_HOURS
                   , ROUND(SUM(x.HOLIDAY_MIN) / 60, 1) AS HOLIDAY_HOURS
                   , SUM(x.NO_OUT) AS NO_OUT_CNT
                FROM DETAIL x
               GROUP BY
                     x.DEPT_CD
          ), OVER_EMP AS (
              SELECT
                     w.DEPT_CD
                   , COUNT(DISTINCT w.EMP_ID) AS OVER_52_EMP_CNT
                FROM WEEKS w
               WHERE w.TOTAL_MIN > 3120
               GROUP BY
                     w.DEPT_CD
          )
          SELECT
                 p.DEPT_CD
               , p.EMP_CNT
               , p.AVG_DAY_HOURS
               , COALESCE(o.OVER_52_EMP_CNT, 0) AS OVER_52_EMP_CNT
               , p.NIGHT_HOURS
               , p.HOLIDAY_HOURS
               , p.NO_OUT_CNT
            FROM PER_DEPT p
               , OVER_EMP o
           WHERE o.DEPT_CD(+) = p.DEPT_CD
           ORDER BY
                 p.DEPT_CD""",
          """
          -- [기준]
          -- 1. 근무일 = 기록 시각에서 :dayCutHour 시간(비우면 6)을 뺀 날짜. 새벽 퇴근은 전날 근무로 본다. 대상은 근무일 :fromDt ~ :toDt.
          -- 2. 출근 = 그 근무일 첫 출근(IN), 퇴근 = 마지막 퇴근(OUT). 퇴근이 없으면 근무 시간을 세지 않고 퇴근 누락으로 센다.
          -- 3. 체류 = 퇴근 − 출근. 휴게는 체류 8시간 이상이면 60분, 4시간 이상이면 30분을 뺀다. 근무 = 체류 − 휴게.
          -- 4. 야간(퇴근이 있는 날만) = 22시 ~ 다음 날 6시(그날 0시 ~ 6시 포함)와 겹친 분. 휴일 근무 = 영업일 달력(WORK_CAL)에서 WORK_YN = 0 인 날의 근무.
          -- 5. 휴가 인정: 영업일의 FULL 은 480분, AM · PM 은 240분을 근무로 인정해 더한다.
          -- 6. 주는 월요일 시작. 주 합계(근무 + 휴가 인정)가 52시간(3,120분)을 넘으면 초과.
          WITH DAY_LOG AS (
              SELECT
                     l.EMP_ID
                   , CAST(l.LOG_TS - COALESCE(:dayCutHour, 6) * INTERVAL '1 hour' AS DATE) AS WORK_DT
                   , MIN(CASE WHEN l.IO_CD = 'IN' THEN l.LOG_TS END) AS IN_TS
                   , MAX(CASE WHEN l.IO_CD = 'OUT' THEN l.LOG_TS END) AS OUT_TS
                   , SUM(CASE WHEN l.IO_CD = 'IN' THEN 1 ELSE 0 END) AS IN_CNT
                FROM ATTEND_LOG l
               GROUP BY
                     l.EMP_ID
                   , CAST(l.LOG_TS - COALESCE(:dayCutHour, 6) * INTERVAL '1 hour' AS DATE)
          ), WORKED AS (
              SELECT
                     w.EMP_ID
                   , w.WORK_DT
                   , w.IN_TS
                   , w.OUT_TS
                   , w.IN_CNT
                   , CASE WHEN w.OUT_TS IS NULL THEN 1 ELSE 0 END AS NO_OUT
                   , ROUND(CAST(EXTRACT(EPOCH FROM (w.OUT_TS - w.IN_TS)) / 60 AS NUMERIC), 2) AS STAY_MIN
                   , ROUND(CAST(EXTRACT(EPOCH FROM (w.OUT_TS - w.IN_TS)) / 60 AS NUMERIC), 2)
                     - CASE WHEN ROUND(CAST(EXTRACT(EPOCH FROM (w.OUT_TS - w.IN_TS)) / 60 AS NUMERIC), 2) >= 480 THEN 60 WHEN ROUND(CAST(EXTRACT(EPOCH FROM (w.OUT_TS - w.IN_TS)) / 60 AS NUMERIC), 2) >= 240 THEN 30 ELSE 0 END AS WORK_MIN
                   , CASE WHEN w.OUT_TS IS NOT NULL AND w.IN_TS IS NOT NULL THEN GREATEST(0, ROUND(CAST(EXTRACT(EPOCH FROM (LEAST(w.OUT_TS, (w.WORK_DT + INTERVAL '30 hour')) - GREATEST(w.IN_TS, (w.WORK_DT + INTERVAL '22 hour')))) / 60 AS NUMERIC), 2))
                        + GREATEST(0, ROUND(CAST(EXTRACT(EPOCH FROM (LEAST(w.OUT_TS, (w.WORK_DT + INTERVAL '6 hour')) - GREATEST(w.IN_TS, (w.WORK_DT + INTERVAL '0 hour')))) / 60 AS NUMERIC), 2)) END AS NIGHT_MIN
                FROM DAY_LOG w
               WHERE w.WORK_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')
          ), DAYS AS (
              SELECT
                     u.EMP_ID
                   , u.WORK_DT
                   , MAX(u.IN_TS) AS IN_TS
                   , MAX(u.OUT_TS) AS OUT_TS
                   , MAX(u.NO_OUT) AS NO_OUT
                   , MAX(u.IN_CNT) AS IN_CNT
                   , SUM(COALESCE(u.WORK_MIN, 0)) AS WORK_MIN
                   , SUM(COALESCE(u.NIGHT_MIN, 0)) AS NIGHT_MIN
                   , SUM(u.LEAVE_MIN) AS LEAVE_MIN
                FROM (SELECT
                             w.EMP_ID
                           , w.WORK_DT
                           , w.IN_TS
                           , w.OUT_TS
                           , w.NO_OUT
                           , w.IN_CNT
                           , w.WORK_MIN
                           , w.NIGHT_MIN
                           , 0 AS LEAVE_MIN
                        FROM WORKED w
                       UNION ALL
                      SELECT
                             v.EMP_ID
                           , v.LEAVE_DT
                           , NULL
                           , NULL
                           , 0
                           , 0
                           , 0
                           , 0
                           , CASE WHEN v.LEAVE_TYPE = 'FULL' THEN 480 ELSE 240 END
                        FROM EMP_LEAVE v
                           , WORK_CAL c
                       WHERE c.CAL_DT = v.LEAVE_DT
                         AND c.WORK_YN = 1
                         AND v.LEAVE_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')) u
               GROUP BY
                     u.EMP_ID
                   , u.WORK_DT
          ), DETAIL AS (
              SELECT
                     e.DEPT_CD
                   , x.EMP_ID
                   , e.EMP_NAME
                   , x.WORK_DT
                   , CAST(DATE_TRUNC('week', x.WORK_DT) AS DATE) AS WEEK_START
                   , x.IN_TS
                   , x.OUT_TS
                   , x.NO_OUT
                   , x.IN_CNT
                   , x.WORK_MIN
                   , x.NIGHT_MIN
                   , CASE WHEN c.WORK_YN = 0 THEN x.WORK_MIN ELSE 0 END AS HOLIDAY_MIN
                   , x.LEAVE_MIN
                FROM DAYS x
                   , EMP e
                   , WORK_CAL c
               WHERE e.EMP_ID = x.EMP_ID
                 AND c.CAL_DT = x.WORK_DT
          ), WEEKS AS (
              SELECT
                     x.DEPT_CD
                   , x.EMP_ID
                   , x.EMP_NAME
                   , x.WEEK_START
                   , SUM(x.WORK_MIN) AS WORK_MIN
                   , SUM(x.LEAVE_MIN) AS LEAVE_MIN
                   , SUM(x.WORK_MIN + x.LEAVE_MIN) AS TOTAL_MIN
                   , SUM(x.NIGHT_MIN) AS NIGHT_MIN
                   , SUM(x.HOLIDAY_MIN) AS HOLIDAY_MIN
                FROM DETAIL x
               GROUP BY
                     x.DEPT_CD
                   , x.EMP_ID
                   , x.EMP_NAME
                   , x.WEEK_START
          ), PER_DEPT AS (
              SELECT
                     x.DEPT_CD
                   , COUNT(DISTINCT x.EMP_ID) AS EMP_CNT
                   , ROUND(SUM(CASE WHEN x.NO_OUT = 0 AND x.WORK_MIN > 0 THEN x.WORK_MIN END) / 60
                           / NULLIF(SUM(CASE WHEN x.NO_OUT = 0 AND x.WORK_MIN > 0 THEN 1 ELSE 0 END), 0), 1) AS AVG_DAY_HOURS
                   , ROUND(SUM(x.NIGHT_MIN) / 60, 1) AS NIGHT_HOURS
                   , ROUND(SUM(x.HOLIDAY_MIN) / 60, 1) AS HOLIDAY_HOURS
                   , SUM(x.NO_OUT) AS NO_OUT_CNT
                FROM DETAIL x
               GROUP BY
                     x.DEPT_CD
          ), OVER_EMP AS (
              SELECT
                     w.DEPT_CD
                   , COUNT(DISTINCT w.EMP_ID) AS OVER_52_EMP_CNT
                FROM WEEKS w
               WHERE w.TOTAL_MIN > 3120
               GROUP BY
                     w.DEPT_CD
          )
          SELECT
                 p.DEPT_CD
               , p.EMP_CNT
               , p.AVG_DAY_HOURS
               , COALESCE(o.OVER_52_EMP_CNT, 0) AS OVER_52_EMP_CNT
               , p.NIGHT_HOURS
               , p.HOLIDAY_HOURS
               , p.NO_OUT_CNT
            FROM PER_DEPT p
            LEFT JOIN OVER_EMP o
              ON o.DEPT_CD = p.DEPT_CD
           ORDER BY
                 p.DEPT_CD"""),
      ex(BIZ_ATTEND, "점검: 퇴근 누락 · 출근을 두 번 찍은 날", "근무 시간을 못 셌거나(퇴근 없음) 출근이 두 번 찍혀 첫 출근만 쓴 날. 근태 확정 전에 본인 확인을 받을 목록입니다.",
          """
          -- [기준]
          -- 1. 근무일 = 기록 시각에서 :dayCutHour 시간(비우면 6)을 뺀 날짜. 새벽 퇴근은 전날 근무로 본다. 대상은 근무일 :fromDt ~ :toDt.
          -- 2. 출근 = 그 근무일 첫 출근(IN), 퇴근 = 마지막 퇴근(OUT). 퇴근이 없으면 근무 시간을 세지 않고 퇴근 누락으로 센다.
          WITH DAY_LOG AS (
              SELECT
                     l.EMP_ID
                   , TRUNC(l.LOG_TS - NUMTODSINTERVAL(COALESCE(TO_NUMBER(:dayCutHour), 6), 'HOUR')) AS WORK_DT
                   , MIN(CASE WHEN l.IO_CD = 'IN' THEN l.LOG_TS END) AS IN_TS
                   , MAX(CASE WHEN l.IO_CD = 'OUT' THEN l.LOG_TS END) AS OUT_TS
                   , SUM(CASE WHEN l.IO_CD = 'IN' THEN 1 ELSE 0 END) AS IN_CNT
                FROM ATTEND_LOG l
               GROUP BY
                     l.EMP_ID
                   , TRUNC(l.LOG_TS - NUMTODSINTERVAL(COALESCE(TO_NUMBER(:dayCutHour), 6), 'HOUR'))
          ), WORKED AS (
              SELECT
                     w.EMP_ID
                   , w.WORK_DT
                   , w.IN_TS
                   , w.OUT_TS
                   , w.IN_CNT
                   , CASE WHEN w.OUT_TS IS NULL THEN 1 ELSE 0 END AS NO_OUT
                   , ROUND((CAST(w.OUT_TS AS DATE) - CAST(w.IN_TS AS DATE)) * 1440, 2) AS STAY_MIN
                   , ROUND((CAST(w.OUT_TS AS DATE) - CAST(w.IN_TS AS DATE)) * 1440, 2)
                     - CASE WHEN ROUND((CAST(w.OUT_TS AS DATE) - CAST(w.IN_TS AS DATE)) * 1440, 2) >= 480 THEN 60 WHEN ROUND((CAST(w.OUT_TS AS DATE) - CAST(w.IN_TS AS DATE)) * 1440, 2) >= 240 THEN 30 ELSE 0 END AS WORK_MIN
                   , CASE WHEN w.OUT_TS IS NOT NULL AND w.IN_TS IS NOT NULL THEN GREATEST(0, ROUND((CAST(LEAST(w.OUT_TS, CAST(w.WORK_DT AS TIMESTAMP) + NUMTODSINTERVAL(30, 'HOUR')) AS DATE) - CAST(GREATEST(w.IN_TS, CAST(w.WORK_DT AS TIMESTAMP) + NUMTODSINTERVAL(22, 'HOUR')) AS DATE)) * 1440, 2))
                        + GREATEST(0, ROUND((CAST(LEAST(w.OUT_TS, CAST(w.WORK_DT AS TIMESTAMP) + NUMTODSINTERVAL(6, 'HOUR')) AS DATE) - CAST(GREATEST(w.IN_TS, CAST(w.WORK_DT AS TIMESTAMP) + NUMTODSINTERVAL(0, 'HOUR')) AS DATE)) * 1440, 2)) END AS NIGHT_MIN
                FROM DAY_LOG w
               WHERE w.WORK_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')
          ), DAYS AS (
              SELECT
                     u.EMP_ID
                   , u.WORK_DT
                   , MAX(u.IN_TS) AS IN_TS
                   , MAX(u.OUT_TS) AS OUT_TS
                   , MAX(u.NO_OUT) AS NO_OUT
                   , MAX(u.IN_CNT) AS IN_CNT
                   , SUM(COALESCE(u.WORK_MIN, 0)) AS WORK_MIN
                   , SUM(COALESCE(u.NIGHT_MIN, 0)) AS NIGHT_MIN
                   , SUM(u.LEAVE_MIN) AS LEAVE_MIN
                FROM (SELECT
                             w.EMP_ID
                           , w.WORK_DT
                           , w.IN_TS
                           , w.OUT_TS
                           , w.NO_OUT
                           , w.IN_CNT
                           , w.WORK_MIN
                           , w.NIGHT_MIN
                           , 0 AS LEAVE_MIN
                        FROM WORKED w
                       UNION ALL
                      SELECT
                             v.EMP_ID
                           , v.LEAVE_DT
                           , NULL
                           , NULL
                           , 0
                           , 0
                           , 0
                           , 0
                           , CASE WHEN v.LEAVE_TYPE = 'FULL' THEN 480 ELSE 240 END
                        FROM EMP_LEAVE v
                           , WORK_CAL c
                       WHERE c.CAL_DT = v.LEAVE_DT
                         AND c.WORK_YN = 1
                         AND v.LEAVE_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')) u
               GROUP BY
                     u.EMP_ID
                   , u.WORK_DT
          ), DETAIL AS (
              SELECT
                     e.DEPT_CD
                   , x.EMP_ID
                   , e.EMP_NAME
                   , x.WORK_DT
                   , TRUNC(x.WORK_DT, 'IW') AS WEEK_START
                   , x.IN_TS
                   , x.OUT_TS
                   , x.NO_OUT
                   , x.IN_CNT
                   , x.WORK_MIN
                   , x.NIGHT_MIN
                   , CASE WHEN c.WORK_YN = 0 THEN x.WORK_MIN ELSE 0 END AS HOLIDAY_MIN
                   , x.LEAVE_MIN
                FROM DAYS x
                   , EMP e
                   , WORK_CAL c
               WHERE e.EMP_ID = x.EMP_ID
                 AND c.CAL_DT = x.WORK_DT
          )
          SELECT
                 x.DEPT_CD
               , x.EMP_ID
               , x.EMP_NAME
               , x.WORK_DT
               , x.IN_TS
               , x.IN_CNT
               , CASE WHEN x.NO_OUT = 1 THEN '퇴근 누락' ELSE '출근 두 번' END AS ISSUE
            FROM DETAIL x
           WHERE x.NO_OUT = 1
              OR x.IN_CNT > 1
           ORDER BY
                 x.EMP_ID
               , x.WORK_DT""",
          """
          -- [기준]
          -- 1. 근무일 = 기록 시각에서 :dayCutHour 시간(비우면 6)을 뺀 날짜. 새벽 퇴근은 전날 근무로 본다. 대상은 근무일 :fromDt ~ :toDt.
          -- 2. 출근 = 그 근무일 첫 출근(IN), 퇴근 = 마지막 퇴근(OUT). 퇴근이 없으면 근무 시간을 세지 않고 퇴근 누락으로 센다.
          WITH DAY_LOG AS (
              SELECT
                     l.EMP_ID
                   , CAST(l.LOG_TS - COALESCE(:dayCutHour, 6) * INTERVAL '1 hour' AS DATE) AS WORK_DT
                   , MIN(CASE WHEN l.IO_CD = 'IN' THEN l.LOG_TS END) AS IN_TS
                   , MAX(CASE WHEN l.IO_CD = 'OUT' THEN l.LOG_TS END) AS OUT_TS
                   , SUM(CASE WHEN l.IO_CD = 'IN' THEN 1 ELSE 0 END) AS IN_CNT
                FROM ATTEND_LOG l
               GROUP BY
                     l.EMP_ID
                   , CAST(l.LOG_TS - COALESCE(:dayCutHour, 6) * INTERVAL '1 hour' AS DATE)
          ), WORKED AS (
              SELECT
                     w.EMP_ID
                   , w.WORK_DT
                   , w.IN_TS
                   , w.OUT_TS
                   , w.IN_CNT
                   , CASE WHEN w.OUT_TS IS NULL THEN 1 ELSE 0 END AS NO_OUT
                   , ROUND(CAST(EXTRACT(EPOCH FROM (w.OUT_TS - w.IN_TS)) / 60 AS NUMERIC), 2) AS STAY_MIN
                   , ROUND(CAST(EXTRACT(EPOCH FROM (w.OUT_TS - w.IN_TS)) / 60 AS NUMERIC), 2)
                     - CASE WHEN ROUND(CAST(EXTRACT(EPOCH FROM (w.OUT_TS - w.IN_TS)) / 60 AS NUMERIC), 2) >= 480 THEN 60 WHEN ROUND(CAST(EXTRACT(EPOCH FROM (w.OUT_TS - w.IN_TS)) / 60 AS NUMERIC), 2) >= 240 THEN 30 ELSE 0 END AS WORK_MIN
                   , CASE WHEN w.OUT_TS IS NOT NULL AND w.IN_TS IS NOT NULL THEN GREATEST(0, ROUND(CAST(EXTRACT(EPOCH FROM (LEAST(w.OUT_TS, (w.WORK_DT + INTERVAL '30 hour')) - GREATEST(w.IN_TS, (w.WORK_DT + INTERVAL '22 hour')))) / 60 AS NUMERIC), 2))
                        + GREATEST(0, ROUND(CAST(EXTRACT(EPOCH FROM (LEAST(w.OUT_TS, (w.WORK_DT + INTERVAL '6 hour')) - GREATEST(w.IN_TS, (w.WORK_DT + INTERVAL '0 hour')))) / 60 AS NUMERIC), 2)) END AS NIGHT_MIN
                FROM DAY_LOG w
               WHERE w.WORK_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')
          ), DAYS AS (
              SELECT
                     u.EMP_ID
                   , u.WORK_DT
                   , MAX(u.IN_TS) AS IN_TS
                   , MAX(u.OUT_TS) AS OUT_TS
                   , MAX(u.NO_OUT) AS NO_OUT
                   , MAX(u.IN_CNT) AS IN_CNT
                   , SUM(COALESCE(u.WORK_MIN, 0)) AS WORK_MIN
                   , SUM(COALESCE(u.NIGHT_MIN, 0)) AS NIGHT_MIN
                   , SUM(u.LEAVE_MIN) AS LEAVE_MIN
                FROM (SELECT
                             w.EMP_ID
                           , w.WORK_DT
                           , w.IN_TS
                           , w.OUT_TS
                           , w.NO_OUT
                           , w.IN_CNT
                           , w.WORK_MIN
                           , w.NIGHT_MIN
                           , 0 AS LEAVE_MIN
                        FROM WORKED w
                       UNION ALL
                      SELECT
                             v.EMP_ID
                           , v.LEAVE_DT
                           , NULL
                           , NULL
                           , 0
                           , 0
                           , 0
                           , 0
                           , CASE WHEN v.LEAVE_TYPE = 'FULL' THEN 480 ELSE 240 END
                        FROM EMP_LEAVE v
                           , WORK_CAL c
                       WHERE c.CAL_DT = v.LEAVE_DT
                         AND c.WORK_YN = 1
                         AND v.LEAVE_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')) u
               GROUP BY
                     u.EMP_ID
                   , u.WORK_DT
          ), DETAIL AS (
              SELECT
                     e.DEPT_CD
                   , x.EMP_ID
                   , e.EMP_NAME
                   , x.WORK_DT
                   , CAST(DATE_TRUNC('week', x.WORK_DT) AS DATE) AS WEEK_START
                   , x.IN_TS
                   , x.OUT_TS
                   , x.NO_OUT
                   , x.IN_CNT
                   , x.WORK_MIN
                   , x.NIGHT_MIN
                   , CASE WHEN c.WORK_YN = 0 THEN x.WORK_MIN ELSE 0 END AS HOLIDAY_MIN
                   , x.LEAVE_MIN
                FROM DAYS x
                   , EMP e
                   , WORK_CAL c
               WHERE e.EMP_ID = x.EMP_ID
                 AND c.CAL_DT = x.WORK_DT
          )
          SELECT
                 x.DEPT_CD
               , x.EMP_ID
               , x.EMP_NAME
               , x.WORK_DT
               , x.IN_TS
               , x.IN_CNT
               , CASE WHEN x.NO_OUT = 1 THEN '퇴근 누락' ELSE '출근 두 번' END AS ISSUE
            FROM DETAIL x
           WHERE x.NO_OUT = 1
              OR x.IN_CNT > 1
           ORDER BY
                 x.EMP_ID
               , x.WORK_DT"""),
      ex(BIZ_SALES, "매출 귀속 상세 (어느 담당자 실적인지, 팝업)", "매출 한 건마다 원화 순매출과 귀속 담당자. 실적 숫자를 누르면 :empId · :ym 을 넘깁니다. EMP_ID 가 빈 줄은 담당자 없는 매출입니다.",
          """
          -- [기준]
          -- 1. 대상 달: 매출일(SALE_DT)의 'YYYY-MM' 이 :fromYm ~ :toYm. 전년 같은 달 실적도 함께 본다.
          -- 2. 반품(SALE_TYPE = 'RETURN')은 음수로 빼서 순매출로 센다.
          -- 3. 원화 = 금액 × 매출일 환율. 그날 환율이 없으면(주말 · 휴일) 그 전 가장 최근 환율. KRW 는 1.
          -- 4. 실적 귀속: 매출일에 그 고객을 맡고 있던 담당자(CUST_OWNER: FROM_DT <= 매출일, TO_DT 가 비었거나 >= 매출일).
          --    담당 기간이 겹치면 나중에 시작한 담당자 한 사람에게만. 담당자가 없으면 EMP_ID 가 빈 미지정 실적.
          -- 5. 달성률 = 순매출 ÷ 목표(SALES_TARGET). 누계는 그해 1월부터 그 달까지 더한 순매출 ÷ 누계 목표.
          WITH SALE_KRW AS (
              SELECT
                     s.SALE_NO
                   , s.CUST_ID
                   , s.SALE_DT
                   , TO_CHAR(s.SALE_DT, 'YYYY-MM') AS YM
                   , CASE WHEN s.SALE_TYPE = 'RETURN' THEN -1 ELSE 1 END * s.AMT
                     * CASE WHEN s.CUR_CD = 'KRW' THEN 1
                            ELSE (SELECT
                                         f.RATE
                                    FROM FX_RATE f
                                   WHERE f.CUR_CD = s.CUR_CD
                                     AND f.RATE_DT = (SELECT
                                                             MAX(g.RATE_DT)
                                                        FROM FX_RATE g
                                                       WHERE g.CUR_CD = s.CUR_CD
                                                         AND g.RATE_DT <= s.SALE_DT))
                       END AS NET_KRW
                FROM SALES s
          ), OWNED AS (
              SELECT
                     k.SALE_NO
                   , k.CUST_ID
                   , k.SALE_DT
                   , k.YM
                   , k.NET_KRW
                   , o.EMP_ID
                   , ROW_NUMBER() OVER (PARTITION BY k.SALE_NO ORDER BY o.FROM_DT DESC) AS RN
                FROM SALE_KRW k
                   , CUST_OWNER o
               WHERE o.CUST_ID(+) = k.CUST_ID
                 AND o.FROM_DT(+) <= k.SALE_DT
                 AND NVL(o.TO_DT(+), DATE '9999-12-31') >= k.SALE_DT
          ), ATTR AS (
              SELECT
                     w.SALE_NO
                   , w.CUST_ID
                   , w.SALE_DT
                   , w.YM
                   , w.NET_KRW
                   , w.EMP_ID
                FROM OWNED w
               WHERE w.RN = 1
          ), MONTHLY AS (
              SELECT
                     a.EMP_ID
                   , a.YM
                   , SUM(a.NET_KRW) AS NET_KRW
                FROM ATTR a
               GROUP BY
                     a.EMP_ID
                   , a.YM
          )
          SELECT
                 a.YM
               , a.EMP_ID
               , a.CUST_ID
               , a.SALE_NO
               , a.SALE_DT
               , ROUND(a.NET_KRW, 0) AS NET_KRW
            FROM ATTR a
           WHERE a.YM BETWEEN COALESCE(:fromYm, TO_CHAR(SYSDATE, 'YYYY-MM')) AND COALESCE(:toYm, TO_CHAR(SYSDATE, 'YYYY-MM'))
             AND (:empId IS NULL OR a.EMP_ID = :empId)
             AND (:ym IS NULL OR a.YM = :ym)
           ORDER BY
                 a.YM
               , a.EMP_ID
               , a.SALE_DT
               , a.SALE_NO""",
          """
          -- [기준]
          -- 1. 대상 달: 매출일(SALE_DT)의 'YYYY-MM' 이 :fromYm ~ :toYm. 전년 같은 달 실적도 함께 본다.
          -- 2. 반품(SALE_TYPE = 'RETURN')은 음수로 빼서 순매출로 센다.
          -- 3. 원화 = 금액 × 매출일 환율. 그날 환율이 없으면(주말 · 휴일) 그 전 가장 최근 환율. KRW 는 1.
          -- 4. 실적 귀속: 매출일에 그 고객을 맡고 있던 담당자(CUST_OWNER: FROM_DT <= 매출일, TO_DT 가 비었거나 >= 매출일).
          --    담당 기간이 겹치면 나중에 시작한 담당자 한 사람에게만. 담당자가 없으면 EMP_ID 가 빈 미지정 실적.
          -- 5. 달성률 = 순매출 ÷ 목표(SALES_TARGET). 누계는 그해 1월부터 그 달까지 더한 순매출 ÷ 누계 목표.
          WITH SALE_KRW AS (
              SELECT
                     s.SALE_NO
                   , s.CUST_ID
                   , s.SALE_DT
                   , TO_CHAR(s.SALE_DT, 'YYYY-MM') AS YM
                   , CASE WHEN s.SALE_TYPE = 'RETURN' THEN -1 ELSE 1 END * s.AMT
                     * CASE WHEN s.CUR_CD = 'KRW' THEN 1
                            ELSE (SELECT
                                         f.RATE
                                    FROM FX_RATE f
                                   WHERE f.CUR_CD = s.CUR_CD
                                     AND f.RATE_DT = (SELECT
                                                             MAX(g.RATE_DT)
                                                        FROM FX_RATE g
                                                       WHERE g.CUR_CD = s.CUR_CD
                                                         AND g.RATE_DT <= s.SALE_DT))
                       END AS NET_KRW
                FROM SALES s
          ), OWNED AS (
              SELECT
                     k.SALE_NO
                   , k.CUST_ID
                   , k.SALE_DT
                   , k.YM
                   , k.NET_KRW
                   , o.EMP_ID
                   , ROW_NUMBER() OVER (PARTITION BY k.SALE_NO ORDER BY o.FROM_DT DESC) AS RN
                FROM SALE_KRW k
                LEFT JOIN CUST_OWNER o
                  ON o.CUST_ID = k.CUST_ID
                 AND o.FROM_DT <= k.SALE_DT
                 AND (o.TO_DT IS NULL OR o.TO_DT >= k.SALE_DT)
          ), ATTR AS (
              SELECT
                     w.SALE_NO
                   , w.CUST_ID
                   , w.SALE_DT
                   , w.YM
                   , w.NET_KRW
                   , w.EMP_ID
                FROM OWNED w
               WHERE w.RN = 1
          ), MONTHLY AS (
              SELECT
                     a.EMP_ID
                   , a.YM
                   , SUM(a.NET_KRW) AS NET_KRW
                FROM ATTR a
               GROUP BY
                     a.EMP_ID
                   , a.YM
          )
          SELECT
                 a.YM
               , a.EMP_ID
               , a.CUST_ID
               , a.SALE_NO
               , a.SALE_DT
               , ROUND(a.NET_KRW, 0) AS NET_KRW
            FROM ATTR a
           WHERE a.YM BETWEEN COALESCE(:fromYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')) AND COALESCE(:toYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM'))
             AND (:empId IS NULL OR a.EMP_ID = :empId)
             AND (:ym IS NULL OR a.YM = :ym)
           ORDER BY
                 a.YM
               , a.EMP_ID
               , a.SALE_DT
               , a.SALE_NO"""),
      ex(BIZ_SALES, "담당자 · 월별 목표 대비 실적 (월 · 누계 달성률, 전년 같은 달)", "목표가 있는 담당자 · 달마다 순매출, 달성률, 그해 누계 달성률, 전년 같은 달 대비 증감률. 누계는 기간 앞 달도 1월부터 더합니다.",
          """
          -- [기준]
          -- 1. 대상 달: 매출일(SALE_DT)의 'YYYY-MM' 이 :fromYm ~ :toYm. 전년 같은 달 실적도 함께 본다.
          -- 2. 반품(SALE_TYPE = 'RETURN')은 음수로 빼서 순매출로 센다.
          -- 3. 원화 = 금액 × 매출일 환율. 그날 환율이 없으면(주말 · 휴일) 그 전 가장 최근 환율. KRW 는 1.
          -- 4. 실적 귀속: 매출일에 그 고객을 맡고 있던 담당자(CUST_OWNER: FROM_DT <= 매출일, TO_DT 가 비었거나 >= 매출일).
          --    담당 기간이 겹치면 나중에 시작한 담당자 한 사람에게만. 담당자가 없으면 EMP_ID 가 빈 미지정 실적.
          -- 5. 달성률 = 순매출 ÷ 목표(SALES_TARGET). 누계는 그해 1월부터 그 달까지 더한 순매출 ÷ 누계 목표.
          WITH SALE_KRW AS (
              SELECT
                     s.SALE_NO
                   , s.CUST_ID
                   , s.SALE_DT
                   , TO_CHAR(s.SALE_DT, 'YYYY-MM') AS YM
                   , CASE WHEN s.SALE_TYPE = 'RETURN' THEN -1 ELSE 1 END * s.AMT
                     * CASE WHEN s.CUR_CD = 'KRW' THEN 1
                            ELSE (SELECT
                                         f.RATE
                                    FROM FX_RATE f
                                   WHERE f.CUR_CD = s.CUR_CD
                                     AND f.RATE_DT = (SELECT
                                                             MAX(g.RATE_DT)
                                                        FROM FX_RATE g
                                                       WHERE g.CUR_CD = s.CUR_CD
                                                         AND g.RATE_DT <= s.SALE_DT))
                       END AS NET_KRW
                FROM SALES s
          ), OWNED AS (
              SELECT
                     k.SALE_NO
                   , k.CUST_ID
                   , k.SALE_DT
                   , k.YM
                   , k.NET_KRW
                   , o.EMP_ID
                   , ROW_NUMBER() OVER (PARTITION BY k.SALE_NO ORDER BY o.FROM_DT DESC) AS RN
                FROM SALE_KRW k
                   , CUST_OWNER o
               WHERE o.CUST_ID(+) = k.CUST_ID
                 AND o.FROM_DT(+) <= k.SALE_DT
                 AND NVL(o.TO_DT(+), DATE '9999-12-31') >= k.SALE_DT
          ), ATTR AS (
              SELECT
                     w.SALE_NO
                   , w.CUST_ID
                   , w.SALE_DT
                   , w.YM
                   , w.NET_KRW
                   , w.EMP_ID
                FROM OWNED w
               WHERE w.RN = 1
          ), MONTHLY AS (
              SELECT
                     a.EMP_ID
                   , a.YM
                   , SUM(a.NET_KRW) AS NET_KRW
                FROM ATTR a
               GROUP BY
                     a.EMP_ID
                   , a.YM
          ), GRID AS (
              SELECT
                     t.EMP_ID
                   , t.YM
                   , t.TARGET_AMT
                   , COALESCE(m.NET_KRW, 0) AS NET_KRW
                   , p.NET_KRW AS PREV_YEAR_KRW
                   , SUM(t.TARGET_AMT) OVER (PARTITION BY t.EMP_ID, SUBSTR(t.YM, 1, 4) ORDER BY t.YM) AS YTD_TARGET
                   , SUM(COALESCE(m.NET_KRW, 0)) OVER (PARTITION BY t.EMP_ID, SUBSTR(t.YM, 1, 4) ORDER BY t.YM) AS YTD_KRW
                FROM SALES_TARGET t
               , MONTHLY m
               , MONTHLY p
               WHERE 1 = 1
                 AND t.EMP_ID = m.EMP_ID(+)
                 AND t.YM = m.YM(+)
                 AND t.EMP_ID = p.EMP_ID(+)
                 AND TO_CHAR(ADD_MONTHS(TO_DATE(t.YM, 'YYYY-MM'), -12), 'YYYY-MM') = p.YM(+)
          )
          SELECT
                 g.EMP_ID
               , g.YM
               , g.TARGET_AMT
               , ROUND(g.NET_KRW, 0) AS NET_KRW
               , ROUND(100.0 * g.NET_KRW / NULLIF(g.TARGET_AMT, 0), 1) AS ACHIEVE_PCT
               , ROUND(100.0 * g.YTD_KRW / NULLIF(g.YTD_TARGET, 0), 1) AS YTD_ACHIEVE_PCT
               , ROUND(g.PREV_YEAR_KRW, 0) AS PREV_YEAR_KRW
               , ROUND(100.0 * (g.NET_KRW - g.PREV_YEAR_KRW) / NULLIF(ABS(g.PREV_YEAR_KRW), 0), 1) AS YOY_PCT
            FROM GRID g
           WHERE g.YM BETWEEN COALESCE(:fromYm, TO_CHAR(SYSDATE, 'YYYY-MM')) AND COALESCE(:toYm, TO_CHAR(SYSDATE, 'YYYY-MM'))
           ORDER BY
                 g.EMP_ID
               , g.YM""",
          """
          -- [기준]
          -- 1. 대상 달: 매출일(SALE_DT)의 'YYYY-MM' 이 :fromYm ~ :toYm. 전년 같은 달 실적도 함께 본다.
          -- 2. 반품(SALE_TYPE = 'RETURN')은 음수로 빼서 순매출로 센다.
          -- 3. 원화 = 금액 × 매출일 환율. 그날 환율이 없으면(주말 · 휴일) 그 전 가장 최근 환율. KRW 는 1.
          -- 4. 실적 귀속: 매출일에 그 고객을 맡고 있던 담당자(CUST_OWNER: FROM_DT <= 매출일, TO_DT 가 비었거나 >= 매출일).
          --    담당 기간이 겹치면 나중에 시작한 담당자 한 사람에게만. 담당자가 없으면 EMP_ID 가 빈 미지정 실적.
          -- 5. 달성률 = 순매출 ÷ 목표(SALES_TARGET). 누계는 그해 1월부터 그 달까지 더한 순매출 ÷ 누계 목표.
          WITH SALE_KRW AS (
              SELECT
                     s.SALE_NO
                   , s.CUST_ID
                   , s.SALE_DT
                   , TO_CHAR(s.SALE_DT, 'YYYY-MM') AS YM
                   , CASE WHEN s.SALE_TYPE = 'RETURN' THEN -1 ELSE 1 END * s.AMT
                     * CASE WHEN s.CUR_CD = 'KRW' THEN 1
                            ELSE (SELECT
                                         f.RATE
                                    FROM FX_RATE f
                                   WHERE f.CUR_CD = s.CUR_CD
                                     AND f.RATE_DT = (SELECT
                                                             MAX(g.RATE_DT)
                                                        FROM FX_RATE g
                                                       WHERE g.CUR_CD = s.CUR_CD
                                                         AND g.RATE_DT <= s.SALE_DT))
                       END AS NET_KRW
                FROM SALES s
          ), OWNED AS (
              SELECT
                     k.SALE_NO
                   , k.CUST_ID
                   , k.SALE_DT
                   , k.YM
                   , k.NET_KRW
                   , o.EMP_ID
                   , ROW_NUMBER() OVER (PARTITION BY k.SALE_NO ORDER BY o.FROM_DT DESC) AS RN
                FROM SALE_KRW k
                LEFT JOIN CUST_OWNER o
                  ON o.CUST_ID = k.CUST_ID
                 AND o.FROM_DT <= k.SALE_DT
                 AND (o.TO_DT IS NULL OR o.TO_DT >= k.SALE_DT)
          ), ATTR AS (
              SELECT
                     w.SALE_NO
                   , w.CUST_ID
                   , w.SALE_DT
                   , w.YM
                   , w.NET_KRW
                   , w.EMP_ID
                FROM OWNED w
               WHERE w.RN = 1
          ), MONTHLY AS (
              SELECT
                     a.EMP_ID
                   , a.YM
                   , SUM(a.NET_KRW) AS NET_KRW
                FROM ATTR a
               GROUP BY
                     a.EMP_ID
                   , a.YM
          ), GRID AS (
              SELECT
                     t.EMP_ID
                   , t.YM
                   , t.TARGET_AMT
                   , COALESCE(m.NET_KRW, 0) AS NET_KRW
                   , p.NET_KRW AS PREV_YEAR_KRW
                   , SUM(t.TARGET_AMT) OVER (PARTITION BY t.EMP_ID, SUBSTR(t.YM, 1, 4) ORDER BY t.YM) AS YTD_TARGET
                   , SUM(COALESCE(m.NET_KRW, 0)) OVER (PARTITION BY t.EMP_ID, SUBSTR(t.YM, 1, 4) ORDER BY t.YM) AS YTD_KRW
                FROM SALES_TARGET t
            LEFT JOIN MONTHLY m
              ON t.EMP_ID = m.EMP_ID
                   AND t.YM = m.YM
            LEFT JOIN MONTHLY p
              ON t.EMP_ID = p.EMP_ID
                   AND TO_CHAR(TO_DATE(t.YM, 'YYYY-MM') - INTERVAL '1 year', 'YYYY-MM') = p.YM
               WHERE 1 = 1
          )
          SELECT
                 g.EMP_ID
               , g.YM
               , g.TARGET_AMT
               , ROUND(g.NET_KRW, 0) AS NET_KRW
               , ROUND(100.0 * g.NET_KRW / NULLIF(g.TARGET_AMT, 0), 1) AS ACHIEVE_PCT
               , ROUND(100.0 * g.YTD_KRW / NULLIF(g.YTD_TARGET, 0), 1) AS YTD_ACHIEVE_PCT
               , ROUND(g.PREV_YEAR_KRW, 0) AS PREV_YEAR_KRW
               , ROUND(100.0 * (g.NET_KRW - g.PREV_YEAR_KRW) / NULLIF(ABS(g.PREV_YEAR_KRW), 0), 1) AS YOY_PCT
            FROM GRID g
           WHERE g.YM BETWEEN COALESCE(:fromYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')) AND COALESCE(:toYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM'))
           ORDER BY
                 g.EMP_ID
               , g.YM"""),
      ex(BIZ_SALES, "담당자별 기간 달성률 막대 (+ 전체 줄)", "기간 전체 목표와 순매출을 담당자마다 더해 달성률. 전체 줄은 목표 있는 담당자 합이고, 담당자 없는 매출(미지정)은 따로 보입니다.",
          """
          -- [기준]
          -- 1. 대상 달: 매출일(SALE_DT)의 'YYYY-MM' 이 :fromYm ~ :toYm. 전년 같은 달 실적도 함께 본다.
          -- 2. 반품(SALE_TYPE = 'RETURN')은 음수로 빼서 순매출로 센다.
          -- 3. 원화 = 금액 × 매출일 환율. 그날 환율이 없으면(주말 · 휴일) 그 전 가장 최근 환율. KRW 는 1.
          -- 4. 실적 귀속: 매출일에 그 고객을 맡고 있던 담당자(CUST_OWNER: FROM_DT <= 매출일, TO_DT 가 비었거나 >= 매출일).
          --    담당 기간이 겹치면 나중에 시작한 담당자 한 사람에게만. 담당자가 없으면 EMP_ID 가 빈 미지정 실적.
          -- 5. 달성률 = 순매출 ÷ 목표(SALES_TARGET). 누계는 그해 1월부터 그 달까지 더한 순매출 ÷ 누계 목표.
          WITH SALE_KRW AS (
              SELECT
                     s.SALE_NO
                   , s.CUST_ID
                   , s.SALE_DT
                   , TO_CHAR(s.SALE_DT, 'YYYY-MM') AS YM
                   , CASE WHEN s.SALE_TYPE = 'RETURN' THEN -1 ELSE 1 END * s.AMT
                     * CASE WHEN s.CUR_CD = 'KRW' THEN 1
                            ELSE (SELECT
                                         f.RATE
                                    FROM FX_RATE f
                                   WHERE f.CUR_CD = s.CUR_CD
                                     AND f.RATE_DT = (SELECT
                                                             MAX(g.RATE_DT)
                                                        FROM FX_RATE g
                                                       WHERE g.CUR_CD = s.CUR_CD
                                                         AND g.RATE_DT <= s.SALE_DT))
                       END AS NET_KRW
                FROM SALES s
          ), OWNED AS (
              SELECT
                     k.SALE_NO
                   , k.CUST_ID
                   , k.SALE_DT
                   , k.YM
                   , k.NET_KRW
                   , o.EMP_ID
                   , ROW_NUMBER() OVER (PARTITION BY k.SALE_NO ORDER BY o.FROM_DT DESC) AS RN
                FROM SALE_KRW k
                   , CUST_OWNER o
               WHERE o.CUST_ID(+) = k.CUST_ID
                 AND o.FROM_DT(+) <= k.SALE_DT
                 AND NVL(o.TO_DT(+), DATE '9999-12-31') >= k.SALE_DT
          ), ATTR AS (
              SELECT
                     w.SALE_NO
                   , w.CUST_ID
                   , w.SALE_DT
                   , w.YM
                   , w.NET_KRW
                   , w.EMP_ID
                FROM OWNED w
               WHERE w.RN = 1
          ), MONTHLY AS (
              SELECT
                     a.EMP_ID
                   , a.YM
                   , SUM(a.NET_KRW) AS NET_KRW
                FROM ATTR a
               GROUP BY
                     a.EMP_ID
                   , a.YM
          ), GRID AS (
              SELECT
                     t.EMP_ID
                   , t.YM
                   , t.TARGET_AMT
                   , COALESCE(m.NET_KRW, 0) AS NET_KRW
                   , p.NET_KRW AS PREV_YEAR_KRW
                   , SUM(t.TARGET_AMT) OVER (PARTITION BY t.EMP_ID, SUBSTR(t.YM, 1, 4) ORDER BY t.YM) AS YTD_TARGET
                   , SUM(COALESCE(m.NET_KRW, 0)) OVER (PARTITION BY t.EMP_ID, SUBSTR(t.YM, 1, 4) ORDER BY t.YM) AS YTD_KRW
                FROM SALES_TARGET t
               , MONTHLY m
               , MONTHLY p
               WHERE 1 = 1
                 AND t.EMP_ID = m.EMP_ID(+)
                 AND t.YM = m.YM(+)
                 AND t.EMP_ID = p.EMP_ID(+)
                 AND TO_CHAR(ADD_MONTHS(TO_DATE(t.YM, 'YYYY-MM'), -12), 'YYYY-MM') = p.YM(+)
          )
          SELECT
                 'ROW' AS ROW_KIND
               , g.EMP_ID
               , SUM(g.TARGET_AMT) AS TARGET_AMT
               , ROUND(SUM(g.NET_KRW), 0) AS NET_KRW
               , ROUND(100.0 * SUM(g.NET_KRW) / NULLIF(SUM(g.TARGET_AMT), 0), 1) AS ACHIEVE_PCT
            FROM GRID g
           WHERE g.YM BETWEEN COALESCE(:fromYm, TO_CHAR(SYSDATE, 'YYYY-MM')) AND COALESCE(:toYm, TO_CHAR(SYSDATE, 'YYYY-MM'))
           GROUP BY
                 g.EMP_ID
           UNION ALL
          SELECT
                 'SUM'
               , NULL
               , SUM(g.TARGET_AMT)
               , ROUND(SUM(g.NET_KRW), 0)
               , ROUND(100.0 * SUM(g.NET_KRW) / NULLIF(SUM(g.TARGET_AMT), 0), 1)
            FROM GRID g
           WHERE g.YM BETWEEN COALESCE(:fromYm, TO_CHAR(SYSDATE, 'YYYY-MM')) AND COALESCE(:toYm, TO_CHAR(SYSDATE, 'YYYY-MM'))
          HAVING COUNT(*) > 0
           UNION ALL
          SELECT
                 'NO_OWNER'
               , NULL
               , NULL
               , ROUND(SUM(m.NET_KRW), 0)
               , NULL
            FROM MONTHLY m
           WHERE m.EMP_ID IS NULL
             AND m.YM BETWEEN COALESCE(:fromYm, TO_CHAR(SYSDATE, 'YYYY-MM')) AND COALESCE(:toYm, TO_CHAR(SYSDATE, 'YYYY-MM'))
          HAVING COUNT(*) > 0
           ORDER BY
                 1 DESC
               , 2""",
          """
          -- [기준]
          -- 1. 대상 달: 매출일(SALE_DT)의 'YYYY-MM' 이 :fromYm ~ :toYm. 전년 같은 달 실적도 함께 본다.
          -- 2. 반품(SALE_TYPE = 'RETURN')은 음수로 빼서 순매출로 센다.
          -- 3. 원화 = 금액 × 매출일 환율. 그날 환율이 없으면(주말 · 휴일) 그 전 가장 최근 환율. KRW 는 1.
          -- 4. 실적 귀속: 매출일에 그 고객을 맡고 있던 담당자(CUST_OWNER: FROM_DT <= 매출일, TO_DT 가 비었거나 >= 매출일).
          --    담당 기간이 겹치면 나중에 시작한 담당자 한 사람에게만. 담당자가 없으면 EMP_ID 가 빈 미지정 실적.
          -- 5. 달성률 = 순매출 ÷ 목표(SALES_TARGET). 누계는 그해 1월부터 그 달까지 더한 순매출 ÷ 누계 목표.
          WITH SALE_KRW AS (
              SELECT
                     s.SALE_NO
                   , s.CUST_ID
                   , s.SALE_DT
                   , TO_CHAR(s.SALE_DT, 'YYYY-MM') AS YM
                   , CASE WHEN s.SALE_TYPE = 'RETURN' THEN -1 ELSE 1 END * s.AMT
                     * CASE WHEN s.CUR_CD = 'KRW' THEN 1
                            ELSE (SELECT
                                         f.RATE
                                    FROM FX_RATE f
                                   WHERE f.CUR_CD = s.CUR_CD
                                     AND f.RATE_DT = (SELECT
                                                             MAX(g.RATE_DT)
                                                        FROM FX_RATE g
                                                       WHERE g.CUR_CD = s.CUR_CD
                                                         AND g.RATE_DT <= s.SALE_DT))
                       END AS NET_KRW
                FROM SALES s
          ), OWNED AS (
              SELECT
                     k.SALE_NO
                   , k.CUST_ID
                   , k.SALE_DT
                   , k.YM
                   , k.NET_KRW
                   , o.EMP_ID
                   , ROW_NUMBER() OVER (PARTITION BY k.SALE_NO ORDER BY o.FROM_DT DESC) AS RN
                FROM SALE_KRW k
                LEFT JOIN CUST_OWNER o
                  ON o.CUST_ID = k.CUST_ID
                 AND o.FROM_DT <= k.SALE_DT
                 AND (o.TO_DT IS NULL OR o.TO_DT >= k.SALE_DT)
          ), ATTR AS (
              SELECT
                     w.SALE_NO
                   , w.CUST_ID
                   , w.SALE_DT
                   , w.YM
                   , w.NET_KRW
                   , w.EMP_ID
                FROM OWNED w
               WHERE w.RN = 1
          ), MONTHLY AS (
              SELECT
                     a.EMP_ID
                   , a.YM
                   , SUM(a.NET_KRW) AS NET_KRW
                FROM ATTR a
               GROUP BY
                     a.EMP_ID
                   , a.YM
          ), GRID AS (
              SELECT
                     t.EMP_ID
                   , t.YM
                   , t.TARGET_AMT
                   , COALESCE(m.NET_KRW, 0) AS NET_KRW
                   , p.NET_KRW AS PREV_YEAR_KRW
                   , SUM(t.TARGET_AMT) OVER (PARTITION BY t.EMP_ID, SUBSTR(t.YM, 1, 4) ORDER BY t.YM) AS YTD_TARGET
                   , SUM(COALESCE(m.NET_KRW, 0)) OVER (PARTITION BY t.EMP_ID, SUBSTR(t.YM, 1, 4) ORDER BY t.YM) AS YTD_KRW
                FROM SALES_TARGET t
            LEFT JOIN MONTHLY m
              ON t.EMP_ID = m.EMP_ID
                   AND t.YM = m.YM
            LEFT JOIN MONTHLY p
              ON t.EMP_ID = p.EMP_ID
                   AND TO_CHAR(TO_DATE(t.YM, 'YYYY-MM') - INTERVAL '1 year', 'YYYY-MM') = p.YM
               WHERE 1 = 1
          )
          SELECT
                 'ROW' AS ROW_KIND
               , g.EMP_ID
               , SUM(g.TARGET_AMT) AS TARGET_AMT
               , ROUND(SUM(g.NET_KRW), 0) AS NET_KRW
               , ROUND(100.0 * SUM(g.NET_KRW) / NULLIF(SUM(g.TARGET_AMT), 0), 1) AS ACHIEVE_PCT
            FROM GRID g
           WHERE g.YM BETWEEN COALESCE(:fromYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')) AND COALESCE(:toYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM'))
           GROUP BY
                 g.EMP_ID
           UNION ALL
          SELECT
                 'SUM'
               , NULL
               , SUM(g.TARGET_AMT)
               , ROUND(SUM(g.NET_KRW), 0)
               , ROUND(100.0 * SUM(g.NET_KRW) / NULLIF(SUM(g.TARGET_AMT), 0), 1)
            FROM GRID g
           WHERE g.YM BETWEEN COALESCE(:fromYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')) AND COALESCE(:toYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM'))
          HAVING COUNT(*) > 0
           UNION ALL
          SELECT
                 'NO_OWNER'
               , NULL
               , NULL
               , ROUND(SUM(m.NET_KRW), 0)
               , NULL
            FROM MONTHLY m
           WHERE m.EMP_ID IS NULL
             AND m.YM BETWEEN COALESCE(:fromYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')) AND COALESCE(:toYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM'))
          HAVING COUNT(*) > 0
           ORDER BY
                 1 DESC
               , 2"""),
      ex(BIZ_SALES, "점검: 고객 담당 기간이 겹치거나 비는 곳", "같은 고객의 담당 기간을 시작일 순으로 이어 볼 때 앞 담당자가 끝나기 전에 다음이 시작했거나(겹침) 하루 넘게 빈 곳. 겹치면 실적이 나중 담당자에게만 갑니다.",
          """
          -- [기준]
          -- 1. 대상 달: 매출일(SALE_DT)의 'YYYY-MM' 이 :fromYm ~ :toYm. 전년 같은 달 실적도 함께 본다.
          -- 2. 반품(SALE_TYPE = 'RETURN')은 음수로 빼서 순매출로 센다.
          -- 3. 원화 = 금액 × 매출일 환율. 그날 환율이 없으면(주말 · 휴일) 그 전 가장 최근 환율. KRW 는 1.
          -- 4. 실적 귀속: 매출일에 그 고객을 맡고 있던 담당자(CUST_OWNER: FROM_DT <= 매출일, TO_DT 가 비었거나 >= 매출일).
          --    담당 기간이 겹치면 나중에 시작한 담당자 한 사람에게만. 담당자가 없으면 EMP_ID 가 빈 미지정 실적.
          SELECT
                 x.CUST_ID
               , x.EMP_ID
               , x.FROM_DT
               , x.TO_DT
               , x.NEXT_EMP_ID
               , x.NEXT_FROM_DT
               , CASE WHEN x.TO_DT IS NULL OR x.TO_DT >= x.NEXT_FROM_DT THEN '겹침' ELSE '빈 기간' END AS ISSUE
            FROM (SELECT
                         o.CUST_ID
                       , o.EMP_ID
                       , o.FROM_DT
                       , o.TO_DT
                       , LEAD(o.EMP_ID) OVER (PARTITION BY o.CUST_ID ORDER BY o.FROM_DT) AS NEXT_EMP_ID
                       , LEAD(o.FROM_DT) OVER (PARTITION BY o.CUST_ID ORDER BY o.FROM_DT) AS NEXT_FROM_DT
                    FROM CUST_OWNER o) x
           WHERE x.NEXT_FROM_DT IS NOT NULL
             AND (x.TO_DT IS NULL OR x.TO_DT >= x.NEXT_FROM_DT OR TRUNC(x.NEXT_FROM_DT - x.TO_DT) > 1)
           ORDER BY
                 x.CUST_ID
               , x.FROM_DT""",
          """
          -- [기준]
          -- 1. 대상 달: 매출일(SALE_DT)의 'YYYY-MM' 이 :fromYm ~ :toYm. 전년 같은 달 실적도 함께 본다.
          -- 2. 반품(SALE_TYPE = 'RETURN')은 음수로 빼서 순매출로 센다.
          -- 3. 원화 = 금액 × 매출일 환율. 그날 환율이 없으면(주말 · 휴일) 그 전 가장 최근 환율. KRW 는 1.
          -- 4. 실적 귀속: 매출일에 그 고객을 맡고 있던 담당자(CUST_OWNER: FROM_DT <= 매출일, TO_DT 가 비었거나 >= 매출일).
          --    담당 기간이 겹치면 나중에 시작한 담당자 한 사람에게만. 담당자가 없으면 EMP_ID 가 빈 미지정 실적.
          SELECT
                 x.CUST_ID
               , x.EMP_ID
               , x.FROM_DT
               , x.TO_DT
               , x.NEXT_EMP_ID
               , x.NEXT_FROM_DT
               , CASE WHEN x.TO_DT IS NULL OR x.TO_DT >= x.NEXT_FROM_DT THEN '겹침' ELSE '빈 기간' END AS ISSUE
            FROM (SELECT
                         o.CUST_ID
                       , o.EMP_ID
                       , o.FROM_DT
                       , o.TO_DT
                       , LEAD(o.EMP_ID) OVER (PARTITION BY o.CUST_ID ORDER BY o.FROM_DT) AS NEXT_EMP_ID
                       , LEAD(o.FROM_DT) OVER (PARTITION BY o.CUST_ID ORDER BY o.FROM_DT) AS NEXT_FROM_DT
                    FROM CUST_OWNER o) x
           WHERE x.NEXT_FROM_DT IS NOT NULL
             AND (x.TO_DT IS NULL OR x.TO_DT >= x.NEXT_FROM_DT OR (x.NEXT_FROM_DT - x.TO_DT) > 1)
           ORDER BY
                 x.CUST_ID
               , x.FROM_DT"""),
      ex(BIZ_WO, "작업지시 진행 상세 (완성 · 진행률 · 판정, 팝업)", "지시마다 계획 · 완성 수량, 실적이 들어온 마지막 공정, 진행률과 판정. 요약 숫자를 누르면 :lineCd · :judge 로 엽니다.",
          """
          -- [기준]
          -- 1. 대상: 취소(WO_STATUS = 'CANCEL') 아닌 작업지시 중 납기(DUE_DT)가 :fromDt ~ :toDt.
          -- 2. 공정 양품 = 그 공정 실적의 GOOD_QTY 합(재작업으로 살린 수량 포함). 불량은 첫 실적(REWORK_YN = 0)의 NG_QTY 만 센다.
          -- 3. 완성 수량 = 공정 순서(WO_OPER)상 마지막 공정의 양품. 진행률 = 완성 ÷ 계획.
          -- 4. 판정: 완료 = 완성 >= 계획이거나 지시 마감(CLOSED) / 지연 = 완료 아니고 납기 < 기준일(:baseDt) / 진행.
          -- 5. 공정 첫 통과 수율 = 첫 실적 양품 ÷ (첫 실적 양품 + 불량). 직행률 = 실적 있는 공정 수율의 곱(하나라도 0 이면 0).
          WITH OP_SUM AS (
              SELECT
                     w.LINE_CD
                   , w.ITEM_NO
                   , w.WO_NO
                   , o.OPER_SEQ
                   , o.OPER_CD
                   , SUM(r.GOOD_QTY) AS GOOD_QTY
                   , SUM(CASE WHEN r.REWORK_YN = 0 THEN r.GOOD_QTY END) AS FIRST_GOOD_QTY
                   , SUM(CASE WHEN r.REWORK_YN = 0 THEN r.NG_QTY END) AS NG_QTY
                   , MAX(o.OPER_SEQ) OVER (PARTITION BY w.WO_NO) AS LAST_SEQ
                FROM WORK_ORDER w
                   , WO_OPER o
               , WO_REPORT r
               WHERE w.WO_STATUS <> 'CANCEL'
                 AND w.DUE_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')
                 AND o.WO_NO = w.WO_NO
                 AND o.WO_NO = r.WO_NO(+)
                 AND o.OPER_SEQ = r.OPER_SEQ(+)
               GROUP BY
                     w.LINE_CD
                   , w.ITEM_NO
                   , w.WO_NO
                   , o.OPER_SEQ
                   , o.OPER_CD
          ), WO_SUM AS (
              SELECT
                     w.LINE_CD
                   , w.ITEM_NO
                   , w.WO_NO
                   , w.PLAN_QTY
                   , w.DUE_DT
                   , w.WO_STATUS
                   , SUM(CASE WHEN s.OPER_SEQ = s.LAST_SEQ THEN COALESCE(s.GOOD_QTY, 0) ELSE 0 END) AS DONE_QTY
                   , MAX(CASE WHEN s.GOOD_QTY IS NOT NULL THEN s.OPER_CD END) AS ANY_OPER_CD
                   , MAX(CASE WHEN s.GOOD_QTY IS NOT NULL THEN s.OPER_SEQ END) AS LAST_REPORTED_SEQ
                FROM WORK_ORDER w
                   , OP_SUM s
               WHERE s.WO_NO = w.WO_NO
               GROUP BY
                     w.LINE_CD
                   , w.ITEM_NO
                   , w.WO_NO
                   , w.PLAN_QTY
                   , w.DUE_DT
                   , w.WO_STATUS
          ), DETAIL AS (
              SELECT
                     x.LINE_CD
                   , x.ITEM_NO
                   , x.WO_NO
                   , x.PLAN_QTY
                   , x.DUE_DT
                   , x.WO_STATUS
                   , x.DONE_QTY
                   , x.LAST_REPORTED_SEQ
                   , ROUND(100.0 * x.DONE_QTY / x.PLAN_QTY, 1) AS PROGRESS_PCT
                   , CASE
                          WHEN x.DONE_QTY >= x.PLAN_QTY OR x.WO_STATUS = 'CLOSED' THEN 'DONE'
                          WHEN x.DUE_DT < TO_DATE(:baseDt, 'YYYY-MM-DD') THEN 'LATE'
                          ELSE 'IN_PROGRESS'
                     END AS JUDGE
                FROM WO_SUM x
          )
          SELECT
                 x.LINE_CD
               , x.WO_NO
               , x.ITEM_NO
               , x.PLAN_QTY
               , x.DONE_QTY
               , x.PROGRESS_PCT
               , x.LAST_REPORTED_SEQ
               , x.DUE_DT
               , x.WO_STATUS
               , x.JUDGE
            FROM DETAIL x
           WHERE (:lineCd IS NULL OR x.LINE_CD = :lineCd)
             AND (:judge IS NULL OR x.JUDGE = :judge)
           ORDER BY
                 x.LINE_CD
               , x.DUE_DT
               , x.WO_NO""",
          """
          -- [기준]
          -- 1. 대상: 취소(WO_STATUS = 'CANCEL') 아닌 작업지시 중 납기(DUE_DT)가 :fromDt ~ :toDt.
          -- 2. 공정 양품 = 그 공정 실적의 GOOD_QTY 합(재작업으로 살린 수량 포함). 불량은 첫 실적(REWORK_YN = 0)의 NG_QTY 만 센다.
          -- 3. 완성 수량 = 공정 순서(WO_OPER)상 마지막 공정의 양품. 진행률 = 완성 ÷ 계획.
          -- 4. 판정: 완료 = 완성 >= 계획이거나 지시 마감(CLOSED) / 지연 = 완료 아니고 납기 < 기준일(:baseDt) / 진행.
          -- 5. 공정 첫 통과 수율 = 첫 실적 양품 ÷ (첫 실적 양품 + 불량). 직행률 = 실적 있는 공정 수율의 곱(하나라도 0 이면 0).
          WITH OP_SUM AS (
              SELECT
                     w.LINE_CD
                   , w.ITEM_NO
                   , w.WO_NO
                   , o.OPER_SEQ
                   , o.OPER_CD
                   , SUM(r.GOOD_QTY) AS GOOD_QTY
                   , SUM(CASE WHEN r.REWORK_YN = 0 THEN r.GOOD_QTY END) AS FIRST_GOOD_QTY
                   , SUM(CASE WHEN r.REWORK_YN = 0 THEN r.NG_QTY END) AS NG_QTY
                   , MAX(o.OPER_SEQ) OVER (PARTITION BY w.WO_NO) AS LAST_SEQ
                FROM WORK_ORDER w
            JOIN WO_OPER o
              ON o.WO_NO = w.WO_NO
            LEFT JOIN WO_REPORT r
              ON o.WO_NO = r.WO_NO
                   AND o.OPER_SEQ = r.OPER_SEQ
               WHERE w.WO_STATUS <> 'CANCEL'
                 AND w.DUE_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')
               GROUP BY
                     w.LINE_CD
                   , w.ITEM_NO
                   , w.WO_NO
                   , o.OPER_SEQ
                   , o.OPER_CD
          ), WO_SUM AS (
              SELECT
                     w.LINE_CD
                   , w.ITEM_NO
                   , w.WO_NO
                   , w.PLAN_QTY
                   , w.DUE_DT
                   , w.WO_STATUS
                   , SUM(CASE WHEN s.OPER_SEQ = s.LAST_SEQ THEN COALESCE(s.GOOD_QTY, 0) ELSE 0 END) AS DONE_QTY
                   , MAX(CASE WHEN s.GOOD_QTY IS NOT NULL THEN s.OPER_CD END) AS ANY_OPER_CD
                   , MAX(CASE WHEN s.GOOD_QTY IS NOT NULL THEN s.OPER_SEQ END) AS LAST_REPORTED_SEQ
                FROM WORK_ORDER w
                   , OP_SUM s
               WHERE s.WO_NO = w.WO_NO
               GROUP BY
                     w.LINE_CD
                   , w.ITEM_NO
                   , w.WO_NO
                   , w.PLAN_QTY
                   , w.DUE_DT
                   , w.WO_STATUS
          ), DETAIL AS (
              SELECT
                     x.LINE_CD
                   , x.ITEM_NO
                   , x.WO_NO
                   , x.PLAN_QTY
                   , x.DUE_DT
                   , x.WO_STATUS
                   , x.DONE_QTY
                   , x.LAST_REPORTED_SEQ
                   , ROUND(100.0 * x.DONE_QTY / x.PLAN_QTY, 1) AS PROGRESS_PCT
                   , CASE
                          WHEN x.DONE_QTY >= x.PLAN_QTY OR x.WO_STATUS = 'CLOSED' THEN 'DONE'
                          WHEN x.DUE_DT < TO_DATE(:baseDt, 'YYYY-MM-DD') THEN 'LATE'
                          ELSE 'IN_PROGRESS'
                     END AS JUDGE
                FROM WO_SUM x
          )
          SELECT
                 x.LINE_CD
               , x.WO_NO
               , x.ITEM_NO
               , x.PLAN_QTY
               , x.DONE_QTY
               , x.PROGRESS_PCT
               , x.LAST_REPORTED_SEQ
               , x.DUE_DT
               , x.WO_STATUS
               , x.JUDGE
            FROM DETAIL x
           WHERE (:lineCd IS NULL OR x.LINE_CD = :lineCd)
             AND (:judge IS NULL OR x.JUDGE = :judge)
           ORDER BY
                 x.LINE_CD
               , x.DUE_DT
               , x.WO_NO"""),
      ex(BIZ_WO, "라인별 지시 요약 (완료 · 지연 · 진행, 계획 대비 완성률, + 합계)", "라인 한 줄에 지시 수와 판정별 건수, 계획 · 완성 수량 합과 완성률. 맨 끝은 전체.",
          """
          -- [기준]
          -- 1. 대상: 취소(WO_STATUS = 'CANCEL') 아닌 작업지시 중 납기(DUE_DT)가 :fromDt ~ :toDt.
          -- 2. 공정 양품 = 그 공정 실적의 GOOD_QTY 합(재작업으로 살린 수량 포함). 불량은 첫 실적(REWORK_YN = 0)의 NG_QTY 만 센다.
          -- 3. 완성 수량 = 공정 순서(WO_OPER)상 마지막 공정의 양품. 진행률 = 완성 ÷ 계획.
          -- 4. 판정: 완료 = 완성 >= 계획이거나 지시 마감(CLOSED) / 지연 = 완료 아니고 납기 < 기준일(:baseDt) / 진행.
          -- 5. 공정 첫 통과 수율 = 첫 실적 양품 ÷ (첫 실적 양품 + 불량). 직행률 = 실적 있는 공정 수율의 곱(하나라도 0 이면 0).
          WITH OP_SUM AS (
              SELECT
                     w.LINE_CD
                   , w.ITEM_NO
                   , w.WO_NO
                   , o.OPER_SEQ
                   , o.OPER_CD
                   , SUM(r.GOOD_QTY) AS GOOD_QTY
                   , SUM(CASE WHEN r.REWORK_YN = 0 THEN r.GOOD_QTY END) AS FIRST_GOOD_QTY
                   , SUM(CASE WHEN r.REWORK_YN = 0 THEN r.NG_QTY END) AS NG_QTY
                   , MAX(o.OPER_SEQ) OVER (PARTITION BY w.WO_NO) AS LAST_SEQ
                FROM WORK_ORDER w
                   , WO_OPER o
               , WO_REPORT r
               WHERE w.WO_STATUS <> 'CANCEL'
                 AND w.DUE_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')
                 AND o.WO_NO = w.WO_NO
                 AND o.WO_NO = r.WO_NO(+)
                 AND o.OPER_SEQ = r.OPER_SEQ(+)
               GROUP BY
                     w.LINE_CD
                   , w.ITEM_NO
                   , w.WO_NO
                   , o.OPER_SEQ
                   , o.OPER_CD
          ), WO_SUM AS (
              SELECT
                     w.LINE_CD
                   , w.ITEM_NO
                   , w.WO_NO
                   , w.PLAN_QTY
                   , w.DUE_DT
                   , w.WO_STATUS
                   , SUM(CASE WHEN s.OPER_SEQ = s.LAST_SEQ THEN COALESCE(s.GOOD_QTY, 0) ELSE 0 END) AS DONE_QTY
                   , MAX(CASE WHEN s.GOOD_QTY IS NOT NULL THEN s.OPER_CD END) AS ANY_OPER_CD
                   , MAX(CASE WHEN s.GOOD_QTY IS NOT NULL THEN s.OPER_SEQ END) AS LAST_REPORTED_SEQ
                FROM WORK_ORDER w
                   , OP_SUM s
               WHERE s.WO_NO = w.WO_NO
               GROUP BY
                     w.LINE_CD
                   , w.ITEM_NO
                   , w.WO_NO
                   , w.PLAN_QTY
                   , w.DUE_DT
                   , w.WO_STATUS
          ), DETAIL AS (
              SELECT
                     x.LINE_CD
                   , x.ITEM_NO
                   , x.WO_NO
                   , x.PLAN_QTY
                   , x.DUE_DT
                   , x.WO_STATUS
                   , x.DONE_QTY
                   , x.LAST_REPORTED_SEQ
                   , ROUND(100.0 * x.DONE_QTY / x.PLAN_QTY, 1) AS PROGRESS_PCT
                   , CASE
                          WHEN x.DONE_QTY >= x.PLAN_QTY OR x.WO_STATUS = 'CLOSED' THEN 'DONE'
                          WHEN x.DUE_DT < TO_DATE(:baseDt, 'YYYY-MM-DD') THEN 'LATE'
                          ELSE 'IN_PROGRESS'
                     END AS JUDGE
                FROM WO_SUM x
          )
          SELECT
                 'ROW' AS ROW_KIND
               , x.LINE_CD
               , COUNT(*) AS WO_CNT
               , SUM(CASE WHEN x.JUDGE = 'DONE' THEN 1 ELSE 0 END) AS DONE_CNT
               , SUM(CASE WHEN x.JUDGE = 'LATE' THEN 1 ELSE 0 END) AS LATE_CNT
               , SUM(CASE WHEN x.JUDGE = 'IN_PROGRESS' THEN 1 ELSE 0 END) AS IN_PROGRESS_CNT
               , SUM(x.PLAN_QTY) AS PLAN_QTY
               , SUM(x.DONE_QTY) AS DONE_QTY
               , ROUND(100.0 * SUM(x.DONE_QTY) / NULLIF(SUM(x.PLAN_QTY), 0), 1) AS DONE_PCT
            FROM DETAIL x
           GROUP BY
                 x.LINE_CD
           UNION ALL
          SELECT
                 'SUM'
               , '합계'
               , COUNT(*) AS WO_CNT
               , SUM(CASE WHEN x.JUDGE = 'DONE' THEN 1 ELSE 0 END) AS DONE_CNT
               , SUM(CASE WHEN x.JUDGE = 'LATE' THEN 1 ELSE 0 END) AS LATE_CNT
               , SUM(CASE WHEN x.JUDGE = 'IN_PROGRESS' THEN 1 ELSE 0 END) AS IN_PROGRESS_CNT
               , SUM(x.PLAN_QTY) AS PLAN_QTY
               , SUM(x.DONE_QTY) AS DONE_QTY
               , ROUND(100.0 * SUM(x.DONE_QTY) / NULLIF(SUM(x.PLAN_QTY), 0), 1) AS DONE_PCT
            FROM DETAIL x
          HAVING COUNT(*) > 0
           ORDER BY
                 1 DESC
               , 2""",
          """
          -- [기준]
          -- 1. 대상: 취소(WO_STATUS = 'CANCEL') 아닌 작업지시 중 납기(DUE_DT)가 :fromDt ~ :toDt.
          -- 2. 공정 양품 = 그 공정 실적의 GOOD_QTY 합(재작업으로 살린 수량 포함). 불량은 첫 실적(REWORK_YN = 0)의 NG_QTY 만 센다.
          -- 3. 완성 수량 = 공정 순서(WO_OPER)상 마지막 공정의 양품. 진행률 = 완성 ÷ 계획.
          -- 4. 판정: 완료 = 완성 >= 계획이거나 지시 마감(CLOSED) / 지연 = 완료 아니고 납기 < 기준일(:baseDt) / 진행.
          -- 5. 공정 첫 통과 수율 = 첫 실적 양품 ÷ (첫 실적 양품 + 불량). 직행률 = 실적 있는 공정 수율의 곱(하나라도 0 이면 0).
          WITH OP_SUM AS (
              SELECT
                     w.LINE_CD
                   , w.ITEM_NO
                   , w.WO_NO
                   , o.OPER_SEQ
                   , o.OPER_CD
                   , SUM(r.GOOD_QTY) AS GOOD_QTY
                   , SUM(CASE WHEN r.REWORK_YN = 0 THEN r.GOOD_QTY END) AS FIRST_GOOD_QTY
                   , SUM(CASE WHEN r.REWORK_YN = 0 THEN r.NG_QTY END) AS NG_QTY
                   , MAX(o.OPER_SEQ) OVER (PARTITION BY w.WO_NO) AS LAST_SEQ
                FROM WORK_ORDER w
            JOIN WO_OPER o
              ON o.WO_NO = w.WO_NO
            LEFT JOIN WO_REPORT r
              ON o.WO_NO = r.WO_NO
                   AND o.OPER_SEQ = r.OPER_SEQ
               WHERE w.WO_STATUS <> 'CANCEL'
                 AND w.DUE_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')
               GROUP BY
                     w.LINE_CD
                   , w.ITEM_NO
                   , w.WO_NO
                   , o.OPER_SEQ
                   , o.OPER_CD
          ), WO_SUM AS (
              SELECT
                     w.LINE_CD
                   , w.ITEM_NO
                   , w.WO_NO
                   , w.PLAN_QTY
                   , w.DUE_DT
                   , w.WO_STATUS
                   , SUM(CASE WHEN s.OPER_SEQ = s.LAST_SEQ THEN COALESCE(s.GOOD_QTY, 0) ELSE 0 END) AS DONE_QTY
                   , MAX(CASE WHEN s.GOOD_QTY IS NOT NULL THEN s.OPER_CD END) AS ANY_OPER_CD
                   , MAX(CASE WHEN s.GOOD_QTY IS NOT NULL THEN s.OPER_SEQ END) AS LAST_REPORTED_SEQ
                FROM WORK_ORDER w
                   , OP_SUM s
               WHERE s.WO_NO = w.WO_NO
               GROUP BY
                     w.LINE_CD
                   , w.ITEM_NO
                   , w.WO_NO
                   , w.PLAN_QTY
                   , w.DUE_DT
                   , w.WO_STATUS
          ), DETAIL AS (
              SELECT
                     x.LINE_CD
                   , x.ITEM_NO
                   , x.WO_NO
                   , x.PLAN_QTY
                   , x.DUE_DT
                   , x.WO_STATUS
                   , x.DONE_QTY
                   , x.LAST_REPORTED_SEQ
                   , ROUND(100.0 * x.DONE_QTY / x.PLAN_QTY, 1) AS PROGRESS_PCT
                   , CASE
                          WHEN x.DONE_QTY >= x.PLAN_QTY OR x.WO_STATUS = 'CLOSED' THEN 'DONE'
                          WHEN x.DUE_DT < TO_DATE(:baseDt, 'YYYY-MM-DD') THEN 'LATE'
                          ELSE 'IN_PROGRESS'
                     END AS JUDGE
                FROM WO_SUM x
          )
          SELECT
                 'ROW' AS ROW_KIND
               , x.LINE_CD
               , COUNT(*) AS WO_CNT
               , SUM(CASE WHEN x.JUDGE = 'DONE' THEN 1 ELSE 0 END) AS DONE_CNT
               , SUM(CASE WHEN x.JUDGE = 'LATE' THEN 1 ELSE 0 END) AS LATE_CNT
               , SUM(CASE WHEN x.JUDGE = 'IN_PROGRESS' THEN 1 ELSE 0 END) AS IN_PROGRESS_CNT
               , SUM(x.PLAN_QTY) AS PLAN_QTY
               , SUM(x.DONE_QTY) AS DONE_QTY
               , ROUND(100.0 * SUM(x.DONE_QTY) / NULLIF(SUM(x.PLAN_QTY), 0), 1) AS DONE_PCT
            FROM DETAIL x
           GROUP BY
                 x.LINE_CD
           UNION ALL
          SELECT
                 'SUM'
               , '합계'
               , COUNT(*) AS WO_CNT
               , SUM(CASE WHEN x.JUDGE = 'DONE' THEN 1 ELSE 0 END) AS DONE_CNT
               , SUM(CASE WHEN x.JUDGE = 'LATE' THEN 1 ELSE 0 END) AS LATE_CNT
               , SUM(CASE WHEN x.JUDGE = 'IN_PROGRESS' THEN 1 ELSE 0 END) AS IN_PROGRESS_CNT
               , SUM(x.PLAN_QTY) AS PLAN_QTY
               , SUM(x.DONE_QTY) AS DONE_QTY
               , ROUND(100.0 * SUM(x.DONE_QTY) / NULLIF(SUM(x.PLAN_QTY), 0), 1) AS DONE_PCT
            FROM DETAIL x
          HAVING COUNT(*) > 0
           ORDER BY
                 1 DESC
               , 2"""),
      ex(BIZ_WO, "라인 · 품목 · 공정별 첫 통과 수율과 직행률", "공정마다 첫 실적 기준 수율을 내고, 라인 · 품목마다 공정 수율을 곱해 직행률(RTY)을 냅니다. 실적 없는 공정은 뺍니다.",
          """
          -- [기준]
          -- 1. 대상: 취소(WO_STATUS = 'CANCEL') 아닌 작업지시 중 납기(DUE_DT)가 :fromDt ~ :toDt.
          -- 2. 공정 양품 = 그 공정 실적의 GOOD_QTY 합(재작업으로 살린 수량 포함). 불량은 첫 실적(REWORK_YN = 0)의 NG_QTY 만 센다.
          -- 3. 완성 수량 = 공정 순서(WO_OPER)상 마지막 공정의 양품. 진행률 = 완성 ÷ 계획.
          -- 4. 판정: 완료 = 완성 >= 계획이거나 지시 마감(CLOSED) / 지연 = 완료 아니고 납기 < 기준일(:baseDt) / 진행.
          -- 5. 공정 첫 통과 수율 = 첫 실적 양품 ÷ (첫 실적 양품 + 불량). 직행률 = 실적 있는 공정 수율의 곱(하나라도 0 이면 0).
          WITH OP_SUM AS (
              SELECT
                     w.LINE_CD
                   , w.ITEM_NO
                   , w.WO_NO
                   , o.OPER_SEQ
                   , o.OPER_CD
                   , SUM(r.GOOD_QTY) AS GOOD_QTY
                   , SUM(CASE WHEN r.REWORK_YN = 0 THEN r.GOOD_QTY END) AS FIRST_GOOD_QTY
                   , SUM(CASE WHEN r.REWORK_YN = 0 THEN r.NG_QTY END) AS NG_QTY
                   , MAX(o.OPER_SEQ) OVER (PARTITION BY w.WO_NO) AS LAST_SEQ
                FROM WORK_ORDER w
                   , WO_OPER o
               , WO_REPORT r
               WHERE w.WO_STATUS <> 'CANCEL'
                 AND w.DUE_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')
                 AND o.WO_NO = w.WO_NO
                 AND o.WO_NO = r.WO_NO(+)
                 AND o.OPER_SEQ = r.OPER_SEQ(+)
               GROUP BY
                     w.LINE_CD
                   , w.ITEM_NO
                   , w.WO_NO
                   , o.OPER_SEQ
                   , o.OPER_CD
          ), WO_SUM AS (
              SELECT
                     w.LINE_CD
                   , w.ITEM_NO
                   , w.WO_NO
                   , w.PLAN_QTY
                   , w.DUE_DT
                   , w.WO_STATUS
                   , SUM(CASE WHEN s.OPER_SEQ = s.LAST_SEQ THEN COALESCE(s.GOOD_QTY, 0) ELSE 0 END) AS DONE_QTY
                   , MAX(CASE WHEN s.GOOD_QTY IS NOT NULL THEN s.OPER_CD END) AS ANY_OPER_CD
                   , MAX(CASE WHEN s.GOOD_QTY IS NOT NULL THEN s.OPER_SEQ END) AS LAST_REPORTED_SEQ
                FROM WORK_ORDER w
                   , OP_SUM s
               WHERE s.WO_NO = w.WO_NO
               GROUP BY
                     w.LINE_CD
                   , w.ITEM_NO
                   , w.WO_NO
                   , w.PLAN_QTY
                   , w.DUE_DT
                   , w.WO_STATUS
          ), DETAIL AS (
              SELECT
                     x.LINE_CD
                   , x.ITEM_NO
                   , x.WO_NO
                   , x.PLAN_QTY
                   , x.DUE_DT
                   , x.WO_STATUS
                   , x.DONE_QTY
                   , x.LAST_REPORTED_SEQ
                   , ROUND(100.0 * x.DONE_QTY / x.PLAN_QTY, 1) AS PROGRESS_PCT
                   , CASE
                          WHEN x.DONE_QTY >= x.PLAN_QTY OR x.WO_STATUS = 'CLOSED' THEN 'DONE'
                          WHEN x.DUE_DT < TO_DATE(:baseDt, 'YYYY-MM-DD') THEN 'LATE'
                          ELSE 'IN_PROGRESS'
                     END AS JUDGE
                FROM WO_SUM x
          ), OPER_YIELD AS (
              SELECT
                     s.LINE_CD
                   , s.ITEM_NO
                   , s.OPER_SEQ
                   , s.OPER_CD
                   , SUM(s.FIRST_GOOD_QTY) AS FIRST_GOOD_QTY
                   , SUM(s.NG_QTY) AS NG_QTY
                   , 1.0000000000 * SUM(s.FIRST_GOOD_QTY) / NULLIF(SUM(s.FIRST_GOOD_QTY) + SUM(s.NG_QTY), 0) AS YIELD_RATE
                FROM OP_SUM s
               WHERE s.FIRST_GOOD_QTY IS NOT NULL
               GROUP BY
                     s.LINE_CD
                   , s.ITEM_NO
                   , s.OPER_SEQ
                   , s.OPER_CD
          )
          SELECT
                 y.LINE_CD
               , y.ITEM_NO
               , y.OPER_CD
               , y.FIRST_GOOD_QTY
               , y.NG_QTY
               , ROUND(100.0 * y.FIRST_GOOD_QTY / NULLIF(y.FIRST_GOOD_QTY + y.NG_QTY, 0), 2) AS YIELD_PCT
               , ROUND(100.0 * CASE WHEN MIN(y.YIELD_RATE) OVER (PARTITION BY y.LINE_CD, y.ITEM_NO) = 0 THEN 0
                                    ELSE EXP(SUM(LN(CASE WHEN y.YIELD_RATE > 0 THEN y.YIELD_RATE END)) OVER (PARTITION BY y.LINE_CD, y.ITEM_NO))
                               END, 2) AS RTY_PCT
            FROM OPER_YIELD y
           ORDER BY
                 y.LINE_CD
               , y.ITEM_NO
               , y.OPER_SEQ""",
          """
          -- [기준]
          -- 1. 대상: 취소(WO_STATUS = 'CANCEL') 아닌 작업지시 중 납기(DUE_DT)가 :fromDt ~ :toDt.
          -- 2. 공정 양품 = 그 공정 실적의 GOOD_QTY 합(재작업으로 살린 수량 포함). 불량은 첫 실적(REWORK_YN = 0)의 NG_QTY 만 센다.
          -- 3. 완성 수량 = 공정 순서(WO_OPER)상 마지막 공정의 양품. 진행률 = 완성 ÷ 계획.
          -- 4. 판정: 완료 = 완성 >= 계획이거나 지시 마감(CLOSED) / 지연 = 완료 아니고 납기 < 기준일(:baseDt) / 진행.
          -- 5. 공정 첫 통과 수율 = 첫 실적 양품 ÷ (첫 실적 양품 + 불량). 직행률 = 실적 있는 공정 수율의 곱(하나라도 0 이면 0).
          WITH OP_SUM AS (
              SELECT
                     w.LINE_CD
                   , w.ITEM_NO
                   , w.WO_NO
                   , o.OPER_SEQ
                   , o.OPER_CD
                   , SUM(r.GOOD_QTY) AS GOOD_QTY
                   , SUM(CASE WHEN r.REWORK_YN = 0 THEN r.GOOD_QTY END) AS FIRST_GOOD_QTY
                   , SUM(CASE WHEN r.REWORK_YN = 0 THEN r.NG_QTY END) AS NG_QTY
                   , MAX(o.OPER_SEQ) OVER (PARTITION BY w.WO_NO) AS LAST_SEQ
                FROM WORK_ORDER w
            JOIN WO_OPER o
              ON o.WO_NO = w.WO_NO
            LEFT JOIN WO_REPORT r
              ON o.WO_NO = r.WO_NO
                   AND o.OPER_SEQ = r.OPER_SEQ
               WHERE w.WO_STATUS <> 'CANCEL'
                 AND w.DUE_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')
               GROUP BY
                     w.LINE_CD
                   , w.ITEM_NO
                   , w.WO_NO
                   , o.OPER_SEQ
                   , o.OPER_CD
          ), WO_SUM AS (
              SELECT
                     w.LINE_CD
                   , w.ITEM_NO
                   , w.WO_NO
                   , w.PLAN_QTY
                   , w.DUE_DT
                   , w.WO_STATUS
                   , SUM(CASE WHEN s.OPER_SEQ = s.LAST_SEQ THEN COALESCE(s.GOOD_QTY, 0) ELSE 0 END) AS DONE_QTY
                   , MAX(CASE WHEN s.GOOD_QTY IS NOT NULL THEN s.OPER_CD END) AS ANY_OPER_CD
                   , MAX(CASE WHEN s.GOOD_QTY IS NOT NULL THEN s.OPER_SEQ END) AS LAST_REPORTED_SEQ
                FROM WORK_ORDER w
                   , OP_SUM s
               WHERE s.WO_NO = w.WO_NO
               GROUP BY
                     w.LINE_CD
                   , w.ITEM_NO
                   , w.WO_NO
                   , w.PLAN_QTY
                   , w.DUE_DT
                   , w.WO_STATUS
          ), DETAIL AS (
              SELECT
                     x.LINE_CD
                   , x.ITEM_NO
                   , x.WO_NO
                   , x.PLAN_QTY
                   , x.DUE_DT
                   , x.WO_STATUS
                   , x.DONE_QTY
                   , x.LAST_REPORTED_SEQ
                   , ROUND(100.0 * x.DONE_QTY / x.PLAN_QTY, 1) AS PROGRESS_PCT
                   , CASE
                          WHEN x.DONE_QTY >= x.PLAN_QTY OR x.WO_STATUS = 'CLOSED' THEN 'DONE'
                          WHEN x.DUE_DT < TO_DATE(:baseDt, 'YYYY-MM-DD') THEN 'LATE'
                          ELSE 'IN_PROGRESS'
                     END AS JUDGE
                FROM WO_SUM x
          ), OPER_YIELD AS (
              SELECT
                     s.LINE_CD
                   , s.ITEM_NO
                   , s.OPER_SEQ
                   , s.OPER_CD
                   , SUM(s.FIRST_GOOD_QTY) AS FIRST_GOOD_QTY
                   , SUM(s.NG_QTY) AS NG_QTY
                   , 1.0000000000 * SUM(s.FIRST_GOOD_QTY) / NULLIF(SUM(s.FIRST_GOOD_QTY) + SUM(s.NG_QTY), 0) AS YIELD_RATE
                FROM OP_SUM s
               WHERE s.FIRST_GOOD_QTY IS NOT NULL
               GROUP BY
                     s.LINE_CD
                   , s.ITEM_NO
                   , s.OPER_SEQ
                   , s.OPER_CD
          )
          SELECT
                 y.LINE_CD
               , y.ITEM_NO
               , y.OPER_CD
               , y.FIRST_GOOD_QTY
               , y.NG_QTY
               , ROUND(100.0 * y.FIRST_GOOD_QTY / NULLIF(y.FIRST_GOOD_QTY + y.NG_QTY, 0), 2) AS YIELD_PCT
               , ROUND(100.0 * CASE WHEN MIN(y.YIELD_RATE) OVER (PARTITION BY y.LINE_CD, y.ITEM_NO) = 0 THEN 0
                                    ELSE EXP(SUM(LN(CASE WHEN y.YIELD_RATE > 0 THEN y.YIELD_RATE END)) OVER (PARTITION BY y.LINE_CD, y.ITEM_NO))
                               END, 2) AS RTY_PCT
            FROM OPER_YIELD y
           ORDER BY
                 y.LINE_CD
               , y.ITEM_NO
               , y.OPER_SEQ"""),
      ex(BIZ_WO, "점검: 뒤 공정 양품이 앞 공정보다 많은 지시", "앞 공정을 지난 수량보다 뒤 공정 양품이 많으면 실적을 두 번 올렸거나 다른 지시 실적을 잘못 붙인 것입니다.",
          """
          -- [기준]
          -- 1. 대상: 취소(WO_STATUS = 'CANCEL') 아닌 작업지시 중 납기(DUE_DT)가 :fromDt ~ :toDt.
          -- 2. 공정 양품 = 그 공정 실적의 GOOD_QTY 합(재작업으로 살린 수량 포함). 불량은 첫 실적(REWORK_YN = 0)의 NG_QTY 만 센다.
          -- 3. 완성 수량 = 공정 순서(WO_OPER)상 마지막 공정의 양품. 진행률 = 완성 ÷ 계획.
          -- 4. 판정: 완료 = 완성 >= 계획이거나 지시 마감(CLOSED) / 지연 = 완료 아니고 납기 < 기준일(:baseDt) / 진행.
          -- 5. 공정 첫 통과 수율 = 첫 실적 양품 ÷ (첫 실적 양품 + 불량). 직행률 = 실적 있는 공정 수율의 곱(하나라도 0 이면 0).
          WITH OP_SUM AS (
              SELECT
                     w.LINE_CD
                   , w.ITEM_NO
                   , w.WO_NO
                   , o.OPER_SEQ
                   , o.OPER_CD
                   , SUM(r.GOOD_QTY) AS GOOD_QTY
                   , SUM(CASE WHEN r.REWORK_YN = 0 THEN r.GOOD_QTY END) AS FIRST_GOOD_QTY
                   , SUM(CASE WHEN r.REWORK_YN = 0 THEN r.NG_QTY END) AS NG_QTY
                   , MAX(o.OPER_SEQ) OVER (PARTITION BY w.WO_NO) AS LAST_SEQ
                FROM WORK_ORDER w
                   , WO_OPER o
               , WO_REPORT r
               WHERE w.WO_STATUS <> 'CANCEL'
                 AND w.DUE_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')
                 AND o.WO_NO = w.WO_NO
                 AND o.WO_NO = r.WO_NO(+)
                 AND o.OPER_SEQ = r.OPER_SEQ(+)
               GROUP BY
                     w.LINE_CD
                   , w.ITEM_NO
                   , w.WO_NO
                   , o.OPER_SEQ
                   , o.OPER_CD
          ), WO_SUM AS (
              SELECT
                     w.LINE_CD
                   , w.ITEM_NO
                   , w.WO_NO
                   , w.PLAN_QTY
                   , w.DUE_DT
                   , w.WO_STATUS
                   , SUM(CASE WHEN s.OPER_SEQ = s.LAST_SEQ THEN COALESCE(s.GOOD_QTY, 0) ELSE 0 END) AS DONE_QTY
                   , MAX(CASE WHEN s.GOOD_QTY IS NOT NULL THEN s.OPER_CD END) AS ANY_OPER_CD
                   , MAX(CASE WHEN s.GOOD_QTY IS NOT NULL THEN s.OPER_SEQ END) AS LAST_REPORTED_SEQ
                FROM WORK_ORDER w
                   , OP_SUM s
               WHERE s.WO_NO = w.WO_NO
               GROUP BY
                     w.LINE_CD
                   , w.ITEM_NO
                   , w.WO_NO
                   , w.PLAN_QTY
                   , w.DUE_DT
                   , w.WO_STATUS
          ), DETAIL AS (
              SELECT
                     x.LINE_CD
                   , x.ITEM_NO
                   , x.WO_NO
                   , x.PLAN_QTY
                   , x.DUE_DT
                   , x.WO_STATUS
                   , x.DONE_QTY
                   , x.LAST_REPORTED_SEQ
                   , ROUND(100.0 * x.DONE_QTY / x.PLAN_QTY, 1) AS PROGRESS_PCT
                   , CASE
                          WHEN x.DONE_QTY >= x.PLAN_QTY OR x.WO_STATUS = 'CLOSED' THEN 'DONE'
                          WHEN x.DUE_DT < TO_DATE(:baseDt, 'YYYY-MM-DD') THEN 'LATE'
                          ELSE 'IN_PROGRESS'
                     END AS JUDGE
                FROM WO_SUM x
          ), OP_PREV AS (
              SELECT
                     s.LINE_CD
                   , s.WO_NO
                   , s.OPER_SEQ
                   , s.OPER_CD
                   , s.GOOD_QTY
                   , LAG(s.OPER_CD) OVER (PARTITION BY s.WO_NO ORDER BY s.OPER_SEQ) AS PREV_OPER_CD
                   , LAG(s.GOOD_QTY) OVER (PARTITION BY s.WO_NO ORDER BY s.OPER_SEQ) AS PREV_GOOD_QTY
                FROM OP_SUM s
          )
          SELECT
                 p.LINE_CD
               , p.WO_NO
               , p.PREV_OPER_CD
               , p.PREV_GOOD_QTY
               , p.OPER_CD
               , p.GOOD_QTY
               , p.GOOD_QTY - COALESCE(p.PREV_GOOD_QTY, 0) AS OVER_QTY
            FROM OP_PREV p
           WHERE p.PREV_OPER_CD IS NOT NULL
             AND p.GOOD_QTY > COALESCE(p.PREV_GOOD_QTY, 0)
           ORDER BY
                 p.LINE_CD
               , p.WO_NO
               , p.OPER_SEQ""",
          """
          -- [기준]
          -- 1. 대상: 취소(WO_STATUS = 'CANCEL') 아닌 작업지시 중 납기(DUE_DT)가 :fromDt ~ :toDt.
          -- 2. 공정 양품 = 그 공정 실적의 GOOD_QTY 합(재작업으로 살린 수량 포함). 불량은 첫 실적(REWORK_YN = 0)의 NG_QTY 만 센다.
          -- 3. 완성 수량 = 공정 순서(WO_OPER)상 마지막 공정의 양품. 진행률 = 완성 ÷ 계획.
          -- 4. 판정: 완료 = 완성 >= 계획이거나 지시 마감(CLOSED) / 지연 = 완료 아니고 납기 < 기준일(:baseDt) / 진행.
          -- 5. 공정 첫 통과 수율 = 첫 실적 양품 ÷ (첫 실적 양품 + 불량). 직행률 = 실적 있는 공정 수율의 곱(하나라도 0 이면 0).
          WITH OP_SUM AS (
              SELECT
                     w.LINE_CD
                   , w.ITEM_NO
                   , w.WO_NO
                   , o.OPER_SEQ
                   , o.OPER_CD
                   , SUM(r.GOOD_QTY) AS GOOD_QTY
                   , SUM(CASE WHEN r.REWORK_YN = 0 THEN r.GOOD_QTY END) AS FIRST_GOOD_QTY
                   , SUM(CASE WHEN r.REWORK_YN = 0 THEN r.NG_QTY END) AS NG_QTY
                   , MAX(o.OPER_SEQ) OVER (PARTITION BY w.WO_NO) AS LAST_SEQ
                FROM WORK_ORDER w
            JOIN WO_OPER o
              ON o.WO_NO = w.WO_NO
            LEFT JOIN WO_REPORT r
              ON o.WO_NO = r.WO_NO
                   AND o.OPER_SEQ = r.OPER_SEQ
               WHERE w.WO_STATUS <> 'CANCEL'
                 AND w.DUE_DT BETWEEN TO_DATE(:fromDt, 'YYYY-MM-DD') AND TO_DATE(:toDt, 'YYYY-MM-DD')
               GROUP BY
                     w.LINE_CD
                   , w.ITEM_NO
                   , w.WO_NO
                   , o.OPER_SEQ
                   , o.OPER_CD
          ), WO_SUM AS (
              SELECT
                     w.LINE_CD
                   , w.ITEM_NO
                   , w.WO_NO
                   , w.PLAN_QTY
                   , w.DUE_DT
                   , w.WO_STATUS
                   , SUM(CASE WHEN s.OPER_SEQ = s.LAST_SEQ THEN COALESCE(s.GOOD_QTY, 0) ELSE 0 END) AS DONE_QTY
                   , MAX(CASE WHEN s.GOOD_QTY IS NOT NULL THEN s.OPER_CD END) AS ANY_OPER_CD
                   , MAX(CASE WHEN s.GOOD_QTY IS NOT NULL THEN s.OPER_SEQ END) AS LAST_REPORTED_SEQ
                FROM WORK_ORDER w
                   , OP_SUM s
               WHERE s.WO_NO = w.WO_NO
               GROUP BY
                     w.LINE_CD
                   , w.ITEM_NO
                   , w.WO_NO
                   , w.PLAN_QTY
                   , w.DUE_DT
                   , w.WO_STATUS
          ), DETAIL AS (
              SELECT
                     x.LINE_CD
                   , x.ITEM_NO
                   , x.WO_NO
                   , x.PLAN_QTY
                   , x.DUE_DT
                   , x.WO_STATUS
                   , x.DONE_QTY
                   , x.LAST_REPORTED_SEQ
                   , ROUND(100.0 * x.DONE_QTY / x.PLAN_QTY, 1) AS PROGRESS_PCT
                   , CASE
                          WHEN x.DONE_QTY >= x.PLAN_QTY OR x.WO_STATUS = 'CLOSED' THEN 'DONE'
                          WHEN x.DUE_DT < TO_DATE(:baseDt, 'YYYY-MM-DD') THEN 'LATE'
                          ELSE 'IN_PROGRESS'
                     END AS JUDGE
                FROM WO_SUM x
          ), OP_PREV AS (
              SELECT
                     s.LINE_CD
                   , s.WO_NO
                   , s.OPER_SEQ
                   , s.OPER_CD
                   , s.GOOD_QTY
                   , LAG(s.OPER_CD) OVER (PARTITION BY s.WO_NO ORDER BY s.OPER_SEQ) AS PREV_OPER_CD
                   , LAG(s.GOOD_QTY) OVER (PARTITION BY s.WO_NO ORDER BY s.OPER_SEQ) AS PREV_GOOD_QTY
                FROM OP_SUM s
          )
          SELECT
                 p.LINE_CD
               , p.WO_NO
               , p.PREV_OPER_CD
               , p.PREV_GOOD_QTY
               , p.OPER_CD
               , p.GOOD_QTY
               , p.GOOD_QTY - COALESCE(p.PREV_GOOD_QTY, 0) AS OVER_QTY
            FROM OP_PREV p
           WHERE p.PREV_OPER_CD IS NOT NULL
             AND p.GOOD_QTY > COALESCE(p.PREV_GOOD_QTY, 0)
           ORDER BY
                 p.LINE_CD
               , p.WO_NO
               , p.OPER_SEQ"""),
      ex(BIZ_HEAD, "월말 부서별 재직 인원 (월 × 부서)", "달마다 월말 재직자를 그날 유효한 발령 부서로 셉니다. 발령이 없는 재직자는 미발령으로 따로 셉니다.",
          """
          -- [기준]
          -- 1. 대상 달: :fromYm ~ :toYm(비우면 이번 달). 월말 = 그 달 마지막 날.
          -- 2. 월말 재직 = 입사일(HIRE_DT) <= 월말 이고 퇴사일(RETIRE_DT, 그날부터 재직 아님)이 비었거나 월말보다 뒤.
          -- 3. 월말 부서 = 월말에 유효한 발령(EMP_ASSIGN: FROM_DT <= 월말, TO_DT 가 비었거나 >= 월말). 겹치면 나중에 시작한 발령,
          --    없으면 '미발령'.
          -- 4. 퇴사율 = 그 달 퇴사 ÷ 월초 인원(전월 말 재직). 연 환산 이직률 = 기간 퇴사 합 ÷ 평균 월말 인원 × 12 ÷ 달 수.
          -- 5. 고용 형태 :empType(REG · CONT)를 비우면 전체.
          WITH MONTHS (M_START) AS (
              SELECT
                     TO_DATE(COALESCE(:fromYm, TO_CHAR(SYSDATE, 'YYYY-MM')), 'YYYY-MM')
                FROM DUAL
               UNION ALL
              SELECT
                     ADD_MONTHS(m.M_START, 1)
                FROM MONTHS m
               WHERE ADD_MONTHS(m.M_START, 1) <= TO_DATE(COALESCE(:toYm, TO_CHAR(SYSDATE, 'YYYY-MM')), 'YYYY-MM')
          ), MON AS (
              SELECT
                     m.M_START
                   , (ADD_MONTHS(m.M_START, 1) - 1) AS M_END
                   , (m.M_START - 1) AS PREV_END
                FROM MONTHS m
          ), EMPS AS (
              SELECT
                     e.EMP_ID
                   , e.HIRE_DT
                   , e.RETIRE_DT
                FROM EMP_MASTER e
               WHERE (:empType IS NULL OR e.EMP_TYPE = :empType)
          ), AT_END AS (
              SELECT
                     m.M_START
                   , e.EMP_ID
                   , COALESCE(a.DEPT_CD, '미발령') AS DEPT_CD
                   , ROW_NUMBER() OVER (PARTITION BY m.M_START, e.EMP_ID ORDER BY a.FROM_DT DESC) AS RN
                FROM MON m
               , EMPS e
               , EMP_ASSIGN a
               WHERE e.HIRE_DT <= m.M_END
                 AND (e.RETIRE_DT IS NULL OR e.RETIRE_DT > m.M_END)
                 AND a.EMP_ID(+) = e.EMP_ID
                 AND a.FROM_DT(+) <= m.M_END
                 AND NVL(a.TO_DT(+), DATE '9999-12-31') >= m.M_END
          )
          SELECT
                 TO_CHAR(x.M_START, 'YYYY-MM') AS YM
               , x.DEPT_CD
               , COUNT(*) AS HEAD_CNT
            FROM AT_END x
           WHERE x.RN = 1
           GROUP BY
                 x.M_START
               , x.DEPT_CD
           ORDER BY
                 x.M_START
               , x.DEPT_CD""",
          """
          -- [기준]
          -- 1. 대상 달: :fromYm ~ :toYm(비우면 이번 달). 월말 = 그 달 마지막 날.
          -- 2. 월말 재직 = 입사일(HIRE_DT) <= 월말 이고 퇴사일(RETIRE_DT, 그날부터 재직 아님)이 비었거나 월말보다 뒤.
          -- 3. 월말 부서 = 월말에 유효한 발령(EMP_ASSIGN: FROM_DT <= 월말, TO_DT 가 비었거나 >= 월말). 겹치면 나중에 시작한 발령,
          --    없으면 '미발령'.
          -- 4. 퇴사율 = 그 달 퇴사 ÷ 월초 인원(전월 말 재직). 연 환산 이직률 = 기간 퇴사 합 ÷ 평균 월말 인원 × 12 ÷ 달 수.
          -- 5. 고용 형태 :empType(REG · CONT)를 비우면 전체.
          WITH RECURSIVE MONTHS (M_START) AS (
              SELECT
                     TO_DATE(COALESCE(:fromYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')), 'YYYY-MM')
               UNION ALL
              SELECT
                     CAST(m.M_START + INTERVAL '1 month' AS DATE)
                FROM MONTHS m
               WHERE CAST(m.M_START + INTERVAL '1 month' AS DATE) <= TO_DATE(COALESCE(:toYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')), 'YYYY-MM')
          ), MON AS (
              SELECT
                     m.M_START
                   , (CAST(m.M_START + INTERVAL '1 month' AS DATE) - 1) AS M_END
                   , (m.M_START - 1) AS PREV_END
                FROM MONTHS m
          ), EMPS AS (
              SELECT
                     e.EMP_ID
                   , e.HIRE_DT
                   , e.RETIRE_DT
                FROM EMP_MASTER e
               WHERE (:empType IS NULL OR e.EMP_TYPE = :empType)
          ), AT_END AS (
              SELECT
                     m.M_START
                   , e.EMP_ID
                   , COALESCE(a.DEPT_CD, '미발령') AS DEPT_CD
                   , ROW_NUMBER() OVER (PARTITION BY m.M_START, e.EMP_ID ORDER BY a.FROM_DT DESC) AS RN
                FROM MON m
            JOIN EMPS e
              ON e.HIRE_DT <= m.M_END
             AND (e.RETIRE_DT IS NULL OR e.RETIRE_DT > m.M_END)
            LEFT JOIN EMP_ASSIGN a
              ON a.EMP_ID = e.EMP_ID
             AND a.FROM_DT <= m.M_END
             AND (a.TO_DT IS NULL OR a.TO_DT >= m.M_END)
          )
          SELECT
                 TO_CHAR(x.M_START, 'YYYY-MM') AS YM
               , x.DEPT_CD
               , COUNT(*) AS HEAD_CNT
            FROM AT_END x
           WHERE x.RN = 1
           GROUP BY
                 x.M_START
               , x.DEPT_CD
           ORDER BY
                 x.M_START
               , x.DEPT_CD"""),
      ex(BIZ_HEAD, "월별 입사 · 퇴사 · 퇴사율 (+ 연 환산 이직률)", "달마다 월초 · 월말 인원, 입사 · 퇴사 수, 퇴사율. 맨 끝 줄은 기간 전체의 연 환산 이직률입니다.",
          """
          -- [기준]
          -- 1. 대상 달: :fromYm ~ :toYm(비우면 이번 달). 월말 = 그 달 마지막 날.
          -- 2. 월말 재직 = 입사일(HIRE_DT) <= 월말 이고 퇴사일(RETIRE_DT, 그날부터 재직 아님)이 비었거나 월말보다 뒤.
          -- 3. 월말 부서 = 월말에 유효한 발령(EMP_ASSIGN: FROM_DT <= 월말, TO_DT 가 비었거나 >= 월말). 겹치면 나중에 시작한 발령,
          --    없으면 '미발령'.
          -- 4. 퇴사율 = 그 달 퇴사 ÷ 월초 인원(전월 말 재직). 연 환산 이직률 = 기간 퇴사 합 ÷ 평균 월말 인원 × 12 ÷ 달 수.
          -- 5. 고용 형태 :empType(REG · CONT)를 비우면 전체.
          WITH MONTHS (M_START) AS (
              SELECT
                     TO_DATE(COALESCE(:fromYm, TO_CHAR(SYSDATE, 'YYYY-MM')), 'YYYY-MM')
                FROM DUAL
               UNION ALL
              SELECT
                     ADD_MONTHS(m.M_START, 1)
                FROM MONTHS m
               WHERE ADD_MONTHS(m.M_START, 1) <= TO_DATE(COALESCE(:toYm, TO_CHAR(SYSDATE, 'YYYY-MM')), 'YYYY-MM')
          ), MON AS (
              SELECT
                     m.M_START
                   , (ADD_MONTHS(m.M_START, 1) - 1) AS M_END
                   , (m.M_START - 1) AS PREV_END
                FROM MONTHS m
          ), EMPS AS (
              SELECT
                     e.EMP_ID
                   , e.HIRE_DT
                   , e.RETIRE_DT
                FROM EMP_MASTER e
               WHERE (:empType IS NULL OR e.EMP_TYPE = :empType)
          ), PER_MON AS (
              SELECT
                     m.M_START
                   , SUM(CASE WHEN e.HIRE_DT <= m.PREV_END AND (e.RETIRE_DT IS NULL OR e.RETIRE_DT > m.PREV_END) THEN 1 ELSE 0 END) AS START_CNT
                   , SUM(CASE WHEN e.HIRE_DT <= m.M_END AND (e.RETIRE_DT IS NULL OR e.RETIRE_DT > m.M_END) THEN 1 ELSE 0 END) AS END_CNT
                   , SUM(CASE WHEN e.HIRE_DT BETWEEN m.M_START AND m.M_END THEN 1 ELSE 0 END) AS HIRE_CNT
                   , SUM(CASE WHEN e.RETIRE_DT BETWEEN m.M_START AND m.M_END THEN 1 ELSE 0 END) AS RETIRE_CNT
                FROM MON m
                   , EMPS e
               GROUP BY
                     m.M_START
          )
          SELECT
                 TO_CHAR(p.M_START, 'YYYY-MM') AS YM
               , p.START_CNT
               , p.HIRE_CNT
               , p.RETIRE_CNT
               , p.END_CNT
               , ROUND(100.0 * p.RETIRE_CNT / NULLIF(p.START_CNT, 0), 2) AS RETIRE_PCT
            FROM PER_MON p
           UNION ALL
          SELECT
                 '연 환산'
               , NULL
               , SUM(p.HIRE_CNT)
               , SUM(p.RETIRE_CNT)
               , NULL
               , ROUND(100.0 * SUM(p.RETIRE_CNT) / NULLIF(AVG(p.END_CNT), 0) * 12 / COUNT(*), 2)
            FROM PER_MON p
           ORDER BY
                 1""",
          """
          -- [기준]
          -- 1. 대상 달: :fromYm ~ :toYm(비우면 이번 달). 월말 = 그 달 마지막 날.
          -- 2. 월말 재직 = 입사일(HIRE_DT) <= 월말 이고 퇴사일(RETIRE_DT, 그날부터 재직 아님)이 비었거나 월말보다 뒤.
          -- 3. 월말 부서 = 월말에 유효한 발령(EMP_ASSIGN: FROM_DT <= 월말, TO_DT 가 비었거나 >= 월말). 겹치면 나중에 시작한 발령,
          --    없으면 '미발령'.
          -- 4. 퇴사율 = 그 달 퇴사 ÷ 월초 인원(전월 말 재직). 연 환산 이직률 = 기간 퇴사 합 ÷ 평균 월말 인원 × 12 ÷ 달 수.
          -- 5. 고용 형태 :empType(REG · CONT)를 비우면 전체.
          WITH RECURSIVE MONTHS (M_START) AS (
              SELECT
                     TO_DATE(COALESCE(:fromYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')), 'YYYY-MM')
               UNION ALL
              SELECT
                     CAST(m.M_START + INTERVAL '1 month' AS DATE)
                FROM MONTHS m
               WHERE CAST(m.M_START + INTERVAL '1 month' AS DATE) <= TO_DATE(COALESCE(:toYm, TO_CHAR(CURRENT_DATE, 'YYYY-MM')), 'YYYY-MM')
          ), MON AS (
              SELECT
                     m.M_START
                   , (CAST(m.M_START + INTERVAL '1 month' AS DATE) - 1) AS M_END
                   , (m.M_START - 1) AS PREV_END
                FROM MONTHS m
          ), EMPS AS (
              SELECT
                     e.EMP_ID
                   , e.HIRE_DT
                   , e.RETIRE_DT
                FROM EMP_MASTER e
               WHERE (:empType IS NULL OR e.EMP_TYPE = :empType)
          ), PER_MON AS (
              SELECT
                     m.M_START
                   , SUM(CASE WHEN e.HIRE_DT <= m.PREV_END AND (e.RETIRE_DT IS NULL OR e.RETIRE_DT > m.PREV_END) THEN 1 ELSE 0 END) AS START_CNT
                   , SUM(CASE WHEN e.HIRE_DT <= m.M_END AND (e.RETIRE_DT IS NULL OR e.RETIRE_DT > m.M_END) THEN 1 ELSE 0 END) AS END_CNT
                   , SUM(CASE WHEN e.HIRE_DT BETWEEN m.M_START AND m.M_END THEN 1 ELSE 0 END) AS HIRE_CNT
                   , SUM(CASE WHEN e.RETIRE_DT BETWEEN m.M_START AND m.M_END THEN 1 ELSE 0 END) AS RETIRE_CNT
                FROM MON m
                   , EMPS e
               GROUP BY
                     m.M_START
          )
          SELECT
                 TO_CHAR(p.M_START, 'YYYY-MM') AS YM
               , p.START_CNT
               , p.HIRE_CNT
               , p.RETIRE_CNT
               , p.END_CNT
               , ROUND(100.0 * p.RETIRE_CNT / NULLIF(p.START_CNT, 0), 2) AS RETIRE_PCT
            FROM PER_MON p
           UNION ALL
          SELECT
                 '연 환산'
               , NULL
               , SUM(p.HIRE_CNT)
               , SUM(p.RETIRE_CNT)
               , NULL
               , ROUND(100.0 * SUM(p.RETIRE_CNT) / NULLIF(AVG(p.END_CNT), 0) * 12 / COUNT(*), 2)
            FROM PER_MON p
           ORDER BY
                 1"""),
      ex(BIZ_HEAD, "부서별 근속 구간 (기준일 재직자)", "기준일(:baseDt)에 재직 중인 사람을 그날 발령 부서로 나눠 근속 1년 미만 · 1~3년 · 3~5년 · 5~10년 · 10년 이상과 평균 근속.",
          """
          -- [기준]
          -- 1. 대상: 기준일(:baseDt)에 재직 중인 사람. 근속 = (기준일 − 입사일) ÷ 365 년.
          -- 2. 월말 재직 = 입사일(HIRE_DT) <= 월말 이고 퇴사일(RETIRE_DT, 그날부터 재직 아님)이 비었거나 월말보다 뒤.
          -- 3. 월말 부서 = 월말에 유효한 발령(EMP_ASSIGN: FROM_DT <= 월말, TO_DT 가 비었거나 >= 월말). 겹치면 나중에 시작한 발령,
          --    없으면 '미발령'.
          -- 4. 퇴사율 = 그 달 퇴사 ÷ 월초 인원(전월 말 재직). 연 환산 이직률 = 기간 퇴사 합 ÷ 평균 월말 인원 × 12 ÷ 달 수.
          -- 5. 고용 형태 :empType(REG · CONT)를 비우면 전체.
          WITH CUR_DEPT AS (
              SELECT
                     a.EMP_ID
                   , a.DEPT_CD
                   , ROW_NUMBER() OVER (PARTITION BY a.EMP_ID ORDER BY a.FROM_DT DESC) AS RN
                FROM EMP_ASSIGN a
               WHERE a.FROM_DT <= TO_DATE(:baseDt, 'YYYY-MM-DD')
                 AND (a.TO_DT IS NULL OR a.TO_DT >= TO_DATE(:baseDt, 'YYYY-MM-DD'))
          ), CUR AS (
              SELECT
                     COALESCE(c.DEPT_CD, '미발령') AS DEPT_CD
                   , TRUNC(TO_DATE(:baseDt, 'YYYY-MM-DD') - e.HIRE_DT) / 365.0 AS YRS
                FROM EMP_MASTER e
               , CUR_DEPT c
           WHERE c.EMP_ID(+) = e.EMP_ID
             AND c.RN(+) = 1
             AND e.HIRE_DT <= TO_DATE(:baseDt, 'YYYY-MM-DD')
                 AND (e.RETIRE_DT IS NULL OR e.RETIRE_DT > TO_DATE(:baseDt, 'YYYY-MM-DD'))
                 AND (:empType IS NULL OR e.EMP_TYPE = :empType)
          )
          SELECT
                 x.DEPT_CD
               , COUNT(*) AS HEAD_CNT
               , SUM(CASE WHEN x.YRS < 1 THEN 1 ELSE 0 END) AS Y00_01
               , SUM(CASE WHEN x.YRS >= 1 AND x.YRS < 3 THEN 1 ELSE 0 END) AS Y01_03
               , SUM(CASE WHEN x.YRS >= 3 AND x.YRS < 5 THEN 1 ELSE 0 END) AS Y03_05
               , SUM(CASE WHEN x.YRS >= 5 AND x.YRS < 10 THEN 1 ELSE 0 END) AS Y05_10
               , SUM(CASE WHEN x.YRS >= 10 THEN 1 ELSE 0 END) AS Y10_OVER
               , ROUND(AVG(x.YRS), 1) AS AVG_YRS
            FROM CUR x
           GROUP BY
                 x.DEPT_CD
           ORDER BY
                 x.DEPT_CD""",
          """
          -- [기준]
          -- 1. 대상: 기준일(:baseDt)에 재직 중인 사람. 근속 = (기준일 − 입사일) ÷ 365 년.
          -- 2. 월말 재직 = 입사일(HIRE_DT) <= 월말 이고 퇴사일(RETIRE_DT, 그날부터 재직 아님)이 비었거나 월말보다 뒤.
          -- 3. 월말 부서 = 월말에 유효한 발령(EMP_ASSIGN: FROM_DT <= 월말, TO_DT 가 비었거나 >= 월말). 겹치면 나중에 시작한 발령,
          --    없으면 '미발령'.
          -- 4. 퇴사율 = 그 달 퇴사 ÷ 월초 인원(전월 말 재직). 연 환산 이직률 = 기간 퇴사 합 ÷ 평균 월말 인원 × 12 ÷ 달 수.
          -- 5. 고용 형태 :empType(REG · CONT)를 비우면 전체.
          WITH CUR_DEPT AS (
              SELECT
                     a.EMP_ID
                   , a.DEPT_CD
                   , ROW_NUMBER() OVER (PARTITION BY a.EMP_ID ORDER BY a.FROM_DT DESC) AS RN
                FROM EMP_ASSIGN a
               WHERE a.FROM_DT <= TO_DATE(:baseDt, 'YYYY-MM-DD')
                 AND (a.TO_DT IS NULL OR a.TO_DT >= TO_DATE(:baseDt, 'YYYY-MM-DD'))
          ), CUR AS (
              SELECT
                     COALESCE(c.DEPT_CD, '미발령') AS DEPT_CD
                   , (TO_DATE(:baseDt, 'YYYY-MM-DD') - e.HIRE_DT) / 365.0 AS YRS
                FROM EMP_MASTER e
            LEFT JOIN CUR_DEPT c
              ON c.EMP_ID = e.EMP_ID
             AND c.RN = 1
           WHERE e.HIRE_DT <= TO_DATE(:baseDt, 'YYYY-MM-DD')
                 AND (e.RETIRE_DT IS NULL OR e.RETIRE_DT > TO_DATE(:baseDt, 'YYYY-MM-DD'))
                 AND (:empType IS NULL OR e.EMP_TYPE = :empType)
          )
          SELECT
                 x.DEPT_CD
               , COUNT(*) AS HEAD_CNT
               , SUM(CASE WHEN x.YRS < 1 THEN 1 ELSE 0 END) AS Y00_01
               , SUM(CASE WHEN x.YRS >= 1 AND x.YRS < 3 THEN 1 ELSE 0 END) AS Y01_03
               , SUM(CASE WHEN x.YRS >= 3 AND x.YRS < 5 THEN 1 ELSE 0 END) AS Y03_05
               , SUM(CASE WHEN x.YRS >= 5 AND x.YRS < 10 THEN 1 ELSE 0 END) AS Y05_10
               , SUM(CASE WHEN x.YRS >= 10 THEN 1 ELSE 0 END) AS Y10_OVER
               , ROUND(AVG(x.YRS), 1) AS AVG_YRS
            FROM CUR x
           GROUP BY
                 x.DEPT_CD
           ORDER BY
                 x.DEPT_CD"""),
      ex(BIZ_HEAD, "점검: 발령이 겹치거나 빈 재직 기간", "같은 사람의 발령을 시작일 순으로 이어 볼 때 앞 발령이 끝나기 전에 다음이 시작했거나(겹침) 하루 넘게 빈 곳. 월말 부서 집계가 틀어지는 원인입니다.",
          """
          -- [기준]
          -- 1. 대상 달: :fromYm ~ :toYm(비우면 이번 달). 월말 = 그 달 마지막 날.
          -- 2. 월말 재직 = 입사일(HIRE_DT) <= 월말 이고 퇴사일(RETIRE_DT, 그날부터 재직 아님)이 비었거나 월말보다 뒤.
          -- 3. 월말 부서 = 월말에 유효한 발령(EMP_ASSIGN: FROM_DT <= 월말, TO_DT 가 비었거나 >= 월말). 겹치면 나중에 시작한 발령,
          --    없으면 '미발령'.
          SELECT
                 x.EMP_ID
               , x.DEPT_CD
               , x.FROM_DT
               , x.TO_DT
               , x.NEXT_DEPT_CD
               , x.NEXT_FROM_DT
               , CASE WHEN x.TO_DT IS NULL OR x.TO_DT >= x.NEXT_FROM_DT THEN '겹침' ELSE '빈 기간' END AS ISSUE
            FROM (SELECT
                         a.EMP_ID
                       , a.DEPT_CD
                       , a.FROM_DT
                       , a.TO_DT
                       , LEAD(a.DEPT_CD) OVER (PARTITION BY a.EMP_ID ORDER BY a.FROM_DT) AS NEXT_DEPT_CD
                       , LEAD(a.FROM_DT) OVER (PARTITION BY a.EMP_ID ORDER BY a.FROM_DT) AS NEXT_FROM_DT
                    FROM EMP_ASSIGN a) x
           WHERE x.NEXT_FROM_DT IS NOT NULL
             AND (x.TO_DT IS NULL OR x.TO_DT >= x.NEXT_FROM_DT OR TRUNC(x.NEXT_FROM_DT - x.TO_DT) > 1)
           ORDER BY
                 x.EMP_ID
               , x.FROM_DT""",
          """
          -- [기준]
          -- 1. 대상 달: :fromYm ~ :toYm(비우면 이번 달). 월말 = 그 달 마지막 날.
          -- 2. 월말 재직 = 입사일(HIRE_DT) <= 월말 이고 퇴사일(RETIRE_DT, 그날부터 재직 아님)이 비었거나 월말보다 뒤.
          -- 3. 월말 부서 = 월말에 유효한 발령(EMP_ASSIGN: FROM_DT <= 월말, TO_DT 가 비었거나 >= 월말). 겹치면 나중에 시작한 발령,
          --    없으면 '미발령'.
          SELECT
                 x.EMP_ID
               , x.DEPT_CD
               , x.FROM_DT
               , x.TO_DT
               , x.NEXT_DEPT_CD
               , x.NEXT_FROM_DT
               , CASE WHEN x.TO_DT IS NULL OR x.TO_DT >= x.NEXT_FROM_DT THEN '겹침' ELSE '빈 기간' END AS ISSUE
            FROM (SELECT
                         a.EMP_ID
                       , a.DEPT_CD
                       , a.FROM_DT
                       , a.TO_DT
                       , LEAD(a.DEPT_CD) OVER (PARTITION BY a.EMP_ID ORDER BY a.FROM_DT) AS NEXT_DEPT_CD
                       , LEAD(a.FROM_DT) OVER (PARTITION BY a.EMP_ID ORDER BY a.FROM_DT) AS NEXT_FROM_DT
                    FROM EMP_ASSIGN a) x
           WHERE x.NEXT_FROM_DT IS NOT NULL
             AND (x.TO_DT IS NULL OR x.TO_DT >= x.NEXT_FROM_DT OR (x.NEXT_FROM_DT - x.TO_DT) > 1)
           ORDER BY
                 x.EMP_ID
               , x.FROM_DT"""),
      ex(BIZ_CLAIM, "클레임 단계 판정 상세 (팝업)", "클레임 · 단계마다 기한 · 완료 시각 · 판정. 가로표 숫자를 누르면 :severity · :stepCd · :judge 로 엽니다.",
          """
          -- [기준]
          -- 1. 대상: 접수 시각(RCV_TS)이 :fromDt ~ :toDt 인 클레임.
          -- 2. 단계 기한 = 접수 시각 + CLAIM_SLA.LIMIT_DAYS(심각도 A · B · C 와 단계 CONTAIN · CAUSE · ACTION · CLOSE 마다, 달력일).
          -- 3. 단계 판정: 기한 안 완료 OK / 기한 넘겨 완료 LATE / 미완료이고 기준일(:baseDt) 끝까지 기한 지남 OVERDUE / 미완료 기한 전 OPEN.
          -- 4. 기한 준수율 = OK ÷ (OK + LATE + OVERDUE). 종결 = CLOSE 단계 완료.
          -- 5. 재발 = 같은 고객 + 품번에서 앞 클레임 종결 뒤 90일 안에 새로 접수된 클레임.
          WITH STEPS AS (
              SELECT
                     c.CLAIM_NO
                   , c.CUST_ID
                   , c.PART_NO
                   , c.SEVERITY
                   , c.RCV_TS
                   , s.STEP_CD
                   , c.RCV_TS + NUMTODSINTERVAL(s.LIMIT_DAYS, 'DAY') AS DUE_TS
                   , t.DONE_TS
                FROM CLAIM c
                   , CLAIM_SLA s
               , CLAIM_STEP t
               WHERE c.RCV_TS >= TO_DATE(:fromDt, 'YYYY-MM-DD')
                 AND c.RCV_TS < (TO_DATE(:toDt, 'YYYY-MM-DD') + 1)
                 AND s.SEVERITY = c.SEVERITY
                 AND c.CLAIM_NO = t.CLAIM_NO(+)
                 AND s.STEP_CD = t.STEP_CD(+)
          ), DETAIL AS (
              SELECT
                     x.CLAIM_NO
                   , x.CUST_ID
                   , x.PART_NO
                   , x.SEVERITY
                   , x.RCV_TS
                   , x.STEP_CD
                   , x.DUE_TS
                   , x.DONE_TS
                   , CASE
                          WHEN x.DONE_TS IS NOT NULL AND x.DONE_TS <= x.DUE_TS THEN 'OK'
                          WHEN x.DONE_TS IS NOT NULL THEN 'LATE'
                          WHEN x.DUE_TS < (TO_DATE(:baseDt, 'YYYY-MM-DD') + 1) THEN 'OVERDUE'
                          ELSE 'OPEN'
                     END AS JUDGE
                FROM STEPS x
          )
          SELECT
                 x.CLAIM_NO
               , x.SEVERITY
               , x.CUST_ID
               , x.PART_NO
               , x.STEP_CD
               , x.RCV_TS
               , x.DUE_TS
               , x.DONE_TS
               , x.JUDGE
            FROM DETAIL x
           WHERE (:severity IS NULL OR x.SEVERITY = :severity)
             AND (:stepCd IS NULL OR x.STEP_CD = :stepCd)
             AND (:judge IS NULL OR x.JUDGE = :judge)
           ORDER BY
                 x.CLAIM_NO
               , x.DUE_TS""",
          """
          -- [기준]
          -- 1. 대상: 접수 시각(RCV_TS)이 :fromDt ~ :toDt 인 클레임.
          -- 2. 단계 기한 = 접수 시각 + CLAIM_SLA.LIMIT_DAYS(심각도 A · B · C 와 단계 CONTAIN · CAUSE · ACTION · CLOSE 마다, 달력일).
          -- 3. 단계 판정: 기한 안 완료 OK / 기한 넘겨 완료 LATE / 미완료이고 기준일(:baseDt) 끝까지 기한 지남 OVERDUE / 미완료 기한 전 OPEN.
          -- 4. 기한 준수율 = OK ÷ (OK + LATE + OVERDUE). 종결 = CLOSE 단계 완료.
          -- 5. 재발 = 같은 고객 + 품번에서 앞 클레임 종결 뒤 90일 안에 새로 접수된 클레임.
          WITH STEPS AS (
              SELECT
                     c.CLAIM_NO
                   , c.CUST_ID
                   , c.PART_NO
                   , c.SEVERITY
                   , c.RCV_TS
                   , s.STEP_CD
                   , c.RCV_TS + s.LIMIT_DAYS * INTERVAL '1 day' AS DUE_TS
                   , t.DONE_TS
                FROM CLAIM c
            JOIN CLAIM_SLA s
              ON s.SEVERITY = c.SEVERITY
            LEFT JOIN CLAIM_STEP t
              ON c.CLAIM_NO = t.CLAIM_NO
                   AND s.STEP_CD = t.STEP_CD
               WHERE c.RCV_TS >= TO_DATE(:fromDt, 'YYYY-MM-DD')
                 AND c.RCV_TS < (TO_DATE(:toDt, 'YYYY-MM-DD') + 1)
          ), DETAIL AS (
              SELECT
                     x.CLAIM_NO
                   , x.CUST_ID
                   , x.PART_NO
                   , x.SEVERITY
                   , x.RCV_TS
                   , x.STEP_CD
                   , x.DUE_TS
                   , x.DONE_TS
                   , CASE
                          WHEN x.DONE_TS IS NOT NULL AND x.DONE_TS <= x.DUE_TS THEN 'OK'
                          WHEN x.DONE_TS IS NOT NULL THEN 'LATE'
                          WHEN x.DUE_TS < (TO_DATE(:baseDt, 'YYYY-MM-DD') + 1) THEN 'OVERDUE'
                          ELSE 'OPEN'
                     END AS JUDGE
                FROM STEPS x
          )
          SELECT
                 x.CLAIM_NO
               , x.SEVERITY
               , x.CUST_ID
               , x.PART_NO
               , x.STEP_CD
               , x.RCV_TS
               , x.DUE_TS
               , x.DONE_TS
               , x.JUDGE
            FROM DETAIL x
           WHERE (:severity IS NULL OR x.SEVERITY = :severity)
             AND (:stepCd IS NULL OR x.STEP_CD = :stepCd)
             AND (:judge IS NULL OR x.JUDGE = :judge)
           ORDER BY
                 x.CLAIM_NO
               , x.DUE_TS"""),
      ex(BIZ_CLAIM, "심각도 × 단계 기한 준수율 가로표 (+ 지금 넘긴 건수)", "심각도 한 줄에 단계마다 기한 준수율(%)과, 아직 안 끝났는데 기한이 지난 단계 수.",
          """
          -- [기준]
          -- 1. 대상: 접수 시각(RCV_TS)이 :fromDt ~ :toDt 인 클레임.
          -- 2. 단계 기한 = 접수 시각 + CLAIM_SLA.LIMIT_DAYS(심각도 A · B · C 와 단계 CONTAIN · CAUSE · ACTION · CLOSE 마다, 달력일).
          -- 3. 단계 판정: 기한 안 완료 OK / 기한 넘겨 완료 LATE / 미완료이고 기준일(:baseDt) 끝까지 기한 지남 OVERDUE / 미완료 기한 전 OPEN.
          -- 4. 기한 준수율 = OK ÷ (OK + LATE + OVERDUE). 종결 = CLOSE 단계 완료.
          -- 5. 재발 = 같은 고객 + 품번에서 앞 클레임 종결 뒤 90일 안에 새로 접수된 클레임.
          WITH STEPS AS (
              SELECT
                     c.CLAIM_NO
                   , c.CUST_ID
                   , c.PART_NO
                   , c.SEVERITY
                   , c.RCV_TS
                   , s.STEP_CD
                   , c.RCV_TS + NUMTODSINTERVAL(s.LIMIT_DAYS, 'DAY') AS DUE_TS
                   , t.DONE_TS
                FROM CLAIM c
                   , CLAIM_SLA s
               , CLAIM_STEP t
               WHERE c.RCV_TS >= TO_DATE(:fromDt, 'YYYY-MM-DD')
                 AND c.RCV_TS < (TO_DATE(:toDt, 'YYYY-MM-DD') + 1)
                 AND s.SEVERITY = c.SEVERITY
                 AND c.CLAIM_NO = t.CLAIM_NO(+)
                 AND s.STEP_CD = t.STEP_CD(+)
          ), DETAIL AS (
              SELECT
                     x.CLAIM_NO
                   , x.CUST_ID
                   , x.PART_NO
                   , x.SEVERITY
                   , x.RCV_TS
                   , x.STEP_CD
                   , x.DUE_TS
                   , x.DONE_TS
                   , CASE
                          WHEN x.DONE_TS IS NOT NULL AND x.DONE_TS <= x.DUE_TS THEN 'OK'
                          WHEN x.DONE_TS IS NOT NULL THEN 'LATE'
                          WHEN x.DUE_TS < (TO_DATE(:baseDt, 'YYYY-MM-DD') + 1) THEN 'OVERDUE'
                          ELSE 'OPEN'
                     END AS JUDGE
                FROM STEPS x
          )
          SELECT
                 x.SEVERITY
               , COUNT(DISTINCT x.CLAIM_NO) AS CLAIM_CNT
               , ROUND(100.0 * SUM(CASE WHEN x.STEP_CD = 'CONTAIN' AND x.JUDGE = 'OK' THEN 1 ELSE 0 END) / NULLIF(SUM(CASE WHEN x.STEP_CD = 'CONTAIN' AND x.JUDGE <> 'OPEN' THEN 1 ELSE 0 END), 0), 1) AS CONTAIN_PCT
               , ROUND(100.0 * SUM(CASE WHEN x.STEP_CD = 'CAUSE' AND x.JUDGE = 'OK' THEN 1 ELSE 0 END) / NULLIF(SUM(CASE WHEN x.STEP_CD = 'CAUSE' AND x.JUDGE <> 'OPEN' THEN 1 ELSE 0 END), 0), 1) AS CAUSE_PCT
               , ROUND(100.0 * SUM(CASE WHEN x.STEP_CD = 'ACTION' AND x.JUDGE = 'OK' THEN 1 ELSE 0 END) / NULLIF(SUM(CASE WHEN x.STEP_CD = 'ACTION' AND x.JUDGE <> 'OPEN' THEN 1 ELSE 0 END), 0), 1) AS ACTION_PCT
               , ROUND(100.0 * SUM(CASE WHEN x.STEP_CD = 'CLOSE' AND x.JUDGE = 'OK' THEN 1 ELSE 0 END) / NULLIF(SUM(CASE WHEN x.STEP_CD = 'CLOSE' AND x.JUDGE <> 'OPEN' THEN 1 ELSE 0 END), 0), 1) AS CLOSE_PCT
               , SUM(CASE WHEN x.JUDGE = 'OVERDUE' THEN 1 ELSE 0 END) AS OVERDUE_STEP_CNT
            FROM DETAIL x
           GROUP BY
                 x.SEVERITY
           ORDER BY
                 x.SEVERITY""",
          """
          -- [기준]
          -- 1. 대상: 접수 시각(RCV_TS)이 :fromDt ~ :toDt 인 클레임.
          -- 2. 단계 기한 = 접수 시각 + CLAIM_SLA.LIMIT_DAYS(심각도 A · B · C 와 단계 CONTAIN · CAUSE · ACTION · CLOSE 마다, 달력일).
          -- 3. 단계 판정: 기한 안 완료 OK / 기한 넘겨 완료 LATE / 미완료이고 기준일(:baseDt) 끝까지 기한 지남 OVERDUE / 미완료 기한 전 OPEN.
          -- 4. 기한 준수율 = OK ÷ (OK + LATE + OVERDUE). 종결 = CLOSE 단계 완료.
          -- 5. 재발 = 같은 고객 + 품번에서 앞 클레임 종결 뒤 90일 안에 새로 접수된 클레임.
          WITH STEPS AS (
              SELECT
                     c.CLAIM_NO
                   , c.CUST_ID
                   , c.PART_NO
                   , c.SEVERITY
                   , c.RCV_TS
                   , s.STEP_CD
                   , c.RCV_TS + s.LIMIT_DAYS * INTERVAL '1 day' AS DUE_TS
                   , t.DONE_TS
                FROM CLAIM c
            JOIN CLAIM_SLA s
              ON s.SEVERITY = c.SEVERITY
            LEFT JOIN CLAIM_STEP t
              ON c.CLAIM_NO = t.CLAIM_NO
                   AND s.STEP_CD = t.STEP_CD
               WHERE c.RCV_TS >= TO_DATE(:fromDt, 'YYYY-MM-DD')
                 AND c.RCV_TS < (TO_DATE(:toDt, 'YYYY-MM-DD') + 1)
          ), DETAIL AS (
              SELECT
                     x.CLAIM_NO
                   , x.CUST_ID
                   , x.PART_NO
                   , x.SEVERITY
                   , x.RCV_TS
                   , x.STEP_CD
                   , x.DUE_TS
                   , x.DONE_TS
                   , CASE
                          WHEN x.DONE_TS IS NOT NULL AND x.DONE_TS <= x.DUE_TS THEN 'OK'
                          WHEN x.DONE_TS IS NOT NULL THEN 'LATE'
                          WHEN x.DUE_TS < (TO_DATE(:baseDt, 'YYYY-MM-DD') + 1) THEN 'OVERDUE'
                          ELSE 'OPEN'
                     END AS JUDGE
                FROM STEPS x
          )
          SELECT
                 x.SEVERITY
               , COUNT(DISTINCT x.CLAIM_NO) AS CLAIM_CNT
               , ROUND(100.0 * SUM(CASE WHEN x.STEP_CD = 'CONTAIN' AND x.JUDGE = 'OK' THEN 1 ELSE 0 END) / NULLIF(SUM(CASE WHEN x.STEP_CD = 'CONTAIN' AND x.JUDGE <> 'OPEN' THEN 1 ELSE 0 END), 0), 1) AS CONTAIN_PCT
               , ROUND(100.0 * SUM(CASE WHEN x.STEP_CD = 'CAUSE' AND x.JUDGE = 'OK' THEN 1 ELSE 0 END) / NULLIF(SUM(CASE WHEN x.STEP_CD = 'CAUSE' AND x.JUDGE <> 'OPEN' THEN 1 ELSE 0 END), 0), 1) AS CAUSE_PCT
               , ROUND(100.0 * SUM(CASE WHEN x.STEP_CD = 'ACTION' AND x.JUDGE = 'OK' THEN 1 ELSE 0 END) / NULLIF(SUM(CASE WHEN x.STEP_CD = 'ACTION' AND x.JUDGE <> 'OPEN' THEN 1 ELSE 0 END), 0), 1) AS ACTION_PCT
               , ROUND(100.0 * SUM(CASE WHEN x.STEP_CD = 'CLOSE' AND x.JUDGE = 'OK' THEN 1 ELSE 0 END) / NULLIF(SUM(CASE WHEN x.STEP_CD = 'CLOSE' AND x.JUDGE <> 'OPEN' THEN 1 ELSE 0 END), 0), 1) AS CLOSE_PCT
               , SUM(CASE WHEN x.JUDGE = 'OVERDUE' THEN 1 ELSE 0 END) AS OVERDUE_STEP_CNT
            FROM DETAIL x
           GROUP BY
                 x.SEVERITY
           ORDER BY
                 x.SEVERITY"""),
      ex(BIZ_CLAIM, "재발 클레임 (같은 고객 · 품번, 종결 뒤 90일 안 재접수)", "고객 · 품번마다 접수 순으로 놓고, 바로 앞 클레임이 종결된 뒤 90일 안에 새로 들어온 클레임. 앞 클레임이 아직 안 끝났으면 재발이 아니라 중복 접수로 봅니다.",
          """
          -- [기준]
          -- 1. 대상: 접수 시각(RCV_TS)이 :fromDt ~ :toDt 인 클레임.
          -- 2. 단계 기한 = 접수 시각 + CLAIM_SLA.LIMIT_DAYS(심각도 A · B · C 와 단계 CONTAIN · CAUSE · ACTION · CLOSE 마다, 달력일).
          -- 3. 단계 판정: 기한 안 완료 OK / 기한 넘겨 완료 LATE / 미완료이고 기준일(:baseDt) 끝까지 기한 지남 OVERDUE / 미완료 기한 전 OPEN.
          -- 4. 기한 준수율 = OK ÷ (OK + LATE + OVERDUE). 종결 = CLOSE 단계 완료.
          -- 5. 재발 = 같은 고객 + 품번에서 앞 클레임 종결 뒤 90일 안에 새로 접수된 클레임.
          WITH STEPS AS (
              SELECT
                     c.CLAIM_NO
                   , c.CUST_ID
                   , c.PART_NO
                   , c.SEVERITY
                   , c.RCV_TS
                   , s.STEP_CD
                   , c.RCV_TS + NUMTODSINTERVAL(s.LIMIT_DAYS, 'DAY') AS DUE_TS
                   , t.DONE_TS
                FROM CLAIM c
                   , CLAIM_SLA s
               , CLAIM_STEP t
               WHERE c.RCV_TS >= TO_DATE(:fromDt, 'YYYY-MM-DD')
                 AND c.RCV_TS < (TO_DATE(:toDt, 'YYYY-MM-DD') + 1)
                 AND s.SEVERITY = c.SEVERITY
                 AND c.CLAIM_NO = t.CLAIM_NO(+)
                 AND s.STEP_CD = t.STEP_CD(+)
          ), DETAIL AS (
              SELECT
                     x.CLAIM_NO
                   , x.CUST_ID
                   , x.PART_NO
                   , x.SEVERITY
                   , x.RCV_TS
                   , x.STEP_CD
                   , x.DUE_TS
                   , x.DONE_TS
                   , CASE
                          WHEN x.DONE_TS IS NOT NULL AND x.DONE_TS <= x.DUE_TS THEN 'OK'
                          WHEN x.DONE_TS IS NOT NULL THEN 'LATE'
                          WHEN x.DUE_TS < (TO_DATE(:baseDt, 'YYYY-MM-DD') + 1) THEN 'OVERDUE'
                          ELSE 'OPEN'
                     END AS JUDGE
                FROM STEPS x
          ), CLOSED AS (
              SELECT
                     x.CLAIM_NO
                   , x.CUST_ID
                   , x.PART_NO
                   , x.RCV_TS
                   , MAX(CASE WHEN x.STEP_CD = 'CLOSE' THEN x.DONE_TS END) AS CLOSE_TS
                FROM DETAIL x
               GROUP BY
                     x.CLAIM_NO
                   , x.CUST_ID
                   , x.PART_NO
                   , x.RCV_TS
          ), SEQ AS (
              SELECT
                     c.CLAIM_NO
                   , c.CUST_ID
                   , c.PART_NO
                   , c.RCV_TS
                   , LAG(c.CLAIM_NO) OVER (PARTITION BY c.CUST_ID, c.PART_NO ORDER BY c.RCV_TS, c.CLAIM_NO) AS PREV_CLAIM_NO
                   , LAG(c.CLOSE_TS) OVER (PARTITION BY c.CUST_ID, c.PART_NO ORDER BY c.RCV_TS, c.CLAIM_NO) AS PREV_CLOSE_TS
                   , LAG(c.RCV_TS) OVER (PARTITION BY c.CUST_ID, c.PART_NO ORDER BY c.RCV_TS, c.CLAIM_NO) AS PREV_RCV_TS
                FROM CLOSED c
          )
          SELECT
                 q.CUST_ID
               , q.PART_NO
               , q.PREV_CLAIM_NO
               , q.PREV_CLOSE_TS
               , q.CLAIM_NO
               , q.RCV_TS
               , CASE WHEN q.PREV_CLOSE_TS IS NULL OR q.PREV_CLOSE_TS > q.RCV_TS THEN '중복 접수' ELSE '재발' END AS KIND
            FROM SEQ q
           WHERE q.PREV_CLAIM_NO IS NOT NULL
             AND (q.PREV_CLOSE_TS IS NULL OR q.PREV_CLOSE_TS > q.RCV_TS OR q.RCV_TS <= q.PREV_CLOSE_TS + NUMTODSINTERVAL(90, 'DAY'))
           ORDER BY
                 q.CUST_ID
               , q.PART_NO
               , q.RCV_TS""",
          """
          -- [기준]
          -- 1. 대상: 접수 시각(RCV_TS)이 :fromDt ~ :toDt 인 클레임.
          -- 2. 단계 기한 = 접수 시각 + CLAIM_SLA.LIMIT_DAYS(심각도 A · B · C 와 단계 CONTAIN · CAUSE · ACTION · CLOSE 마다, 달력일).
          -- 3. 단계 판정: 기한 안 완료 OK / 기한 넘겨 완료 LATE / 미완료이고 기준일(:baseDt) 끝까지 기한 지남 OVERDUE / 미완료 기한 전 OPEN.
          -- 4. 기한 준수율 = OK ÷ (OK + LATE + OVERDUE). 종결 = CLOSE 단계 완료.
          -- 5. 재발 = 같은 고객 + 품번에서 앞 클레임 종결 뒤 90일 안에 새로 접수된 클레임.
          WITH STEPS AS (
              SELECT
                     c.CLAIM_NO
                   , c.CUST_ID
                   , c.PART_NO
                   , c.SEVERITY
                   , c.RCV_TS
                   , s.STEP_CD
                   , c.RCV_TS + s.LIMIT_DAYS * INTERVAL '1 day' AS DUE_TS
                   , t.DONE_TS
                FROM CLAIM c
            JOIN CLAIM_SLA s
              ON s.SEVERITY = c.SEVERITY
            LEFT JOIN CLAIM_STEP t
              ON c.CLAIM_NO = t.CLAIM_NO
                   AND s.STEP_CD = t.STEP_CD
               WHERE c.RCV_TS >= TO_DATE(:fromDt, 'YYYY-MM-DD')
                 AND c.RCV_TS < (TO_DATE(:toDt, 'YYYY-MM-DD') + 1)
          ), DETAIL AS (
              SELECT
                     x.CLAIM_NO
                   , x.CUST_ID
                   , x.PART_NO
                   , x.SEVERITY
                   , x.RCV_TS
                   , x.STEP_CD
                   , x.DUE_TS
                   , x.DONE_TS
                   , CASE
                          WHEN x.DONE_TS IS NOT NULL AND x.DONE_TS <= x.DUE_TS THEN 'OK'
                          WHEN x.DONE_TS IS NOT NULL THEN 'LATE'
                          WHEN x.DUE_TS < (TO_DATE(:baseDt, 'YYYY-MM-DD') + 1) THEN 'OVERDUE'
                          ELSE 'OPEN'
                     END AS JUDGE
                FROM STEPS x
          ), CLOSED AS (
              SELECT
                     x.CLAIM_NO
                   , x.CUST_ID
                   , x.PART_NO
                   , x.RCV_TS
                   , MAX(CASE WHEN x.STEP_CD = 'CLOSE' THEN x.DONE_TS END) AS CLOSE_TS
                FROM DETAIL x
               GROUP BY
                     x.CLAIM_NO
                   , x.CUST_ID
                   , x.PART_NO
                   , x.RCV_TS
          ), SEQ AS (
              SELECT
                     c.CLAIM_NO
                   , c.CUST_ID
                   , c.PART_NO
                   , c.RCV_TS
                   , LAG(c.CLAIM_NO) OVER (PARTITION BY c.CUST_ID, c.PART_NO ORDER BY c.RCV_TS, c.CLAIM_NO) AS PREV_CLAIM_NO
                   , LAG(c.CLOSE_TS) OVER (PARTITION BY c.CUST_ID, c.PART_NO ORDER BY c.RCV_TS, c.CLAIM_NO) AS PREV_CLOSE_TS
                   , LAG(c.RCV_TS) OVER (PARTITION BY c.CUST_ID, c.PART_NO ORDER BY c.RCV_TS, c.CLAIM_NO) AS PREV_RCV_TS
                FROM CLOSED c
          )
          SELECT
                 q.CUST_ID
               , q.PART_NO
               , q.PREV_CLAIM_NO
               , q.PREV_CLOSE_TS
               , q.CLAIM_NO
               , q.RCV_TS
               , CASE WHEN q.PREV_CLOSE_TS IS NULL OR q.PREV_CLOSE_TS > q.RCV_TS THEN '중복 접수' ELSE '재발' END AS KIND
            FROM SEQ q
           WHERE q.PREV_CLAIM_NO IS NOT NULL
             AND (q.PREV_CLOSE_TS IS NULL OR q.PREV_CLOSE_TS > q.RCV_TS OR q.RCV_TS <= q.PREV_CLOSE_TS + 90 * INTERVAL '1 day')
           ORDER BY
                 q.CUST_ID
               , q.PART_NO
               , q.RCV_TS"""),
      ex(BIZ_CLAIM, "월별 접수 · 종결 · 월말 미결 잔량 (빈 달도 0 으로)", "기간의 달마다 접수 수, 종결 수, 그 달 말에 아직 안 끝난 클레임 수. 접수가 없는 달도 줄이 나옵니다. 월말 미결은 기간 앞에 접수된 것도 셉니다.",
          """
          -- [기준]
          -- 1. 대상: 접수 시각(RCV_TS)이 :fromDt ~ :toDt 인 클레임.
          -- 2. 단계 기한 = 접수 시각 + CLAIM_SLA.LIMIT_DAYS(심각도 A · B · C 와 단계 CONTAIN · CAUSE · ACTION · CLOSE 마다, 달력일).
          -- 3. 단계 판정: 기한 안 완료 OK / 기한 넘겨 완료 LATE / 미완료이고 기준일(:baseDt) 끝까지 기한 지남 OVERDUE / 미완료 기한 전 OPEN.
          -- 4. 기한 준수율 = OK ÷ (OK + LATE + OVERDUE). 종결 = CLOSE 단계 완료.
          WITH MONTHS (M_START) AS (
              SELECT
                     TRUNC(TO_DATE(:fromDt, 'YYYY-MM-DD'), 'MM')
                FROM DUAL
               UNION ALL
              SELECT
                     ADD_MONTHS(m.M_START, 1)
                FROM MONTHS m
               WHERE ADD_MONTHS(m.M_START, 1) <= TO_DATE(:toDt, 'YYYY-MM-DD')
          ), CL AS (
              SELECT
                     c.CLAIM_NO
                   , c.RCV_TS
                   , t.DONE_TS AS CLOSE_TS
                FROM CLAIM c
               , CLAIM_STEP t
               WHERE t.CLAIM_NO(+) = c.CLAIM_NO
                 AND t.STEP_CD(+) = 'CLOSE'
          )
          SELECT
                 m.M_START
               , SUM(CASE WHEN c.RCV_TS >= m.M_START AND c.RCV_TS < ADD_MONTHS(m.M_START, 1) THEN 1 ELSE 0 END) AS RCV_CNT
               , SUM(CASE WHEN c.CLOSE_TS >= m.M_START AND c.CLOSE_TS < ADD_MONTHS(m.M_START, 1) THEN 1 ELSE 0 END) AS CLOSE_CNT
               , SUM(CASE WHEN c.RCV_TS < ADD_MONTHS(m.M_START, 1) AND (c.CLOSE_TS IS NULL OR c.CLOSE_TS >= ADD_MONTHS(m.M_START, 1)) THEN 1 ELSE 0 END) AS BACKLOG_CNT
            FROM MONTHS m
               , CL c
           GROUP BY
                 m.M_START
           ORDER BY
                 m.M_START""",
          """
          -- [기준]
          -- 1. 대상: 접수 시각(RCV_TS)이 :fromDt ~ :toDt 인 클레임.
          -- 2. 단계 기한 = 접수 시각 + CLAIM_SLA.LIMIT_DAYS(심각도 A · B · C 와 단계 CONTAIN · CAUSE · ACTION · CLOSE 마다, 달력일).
          -- 3. 단계 판정: 기한 안 완료 OK / 기한 넘겨 완료 LATE / 미완료이고 기준일(:baseDt) 끝까지 기한 지남 OVERDUE / 미완료 기한 전 OPEN.
          -- 4. 기한 준수율 = OK ÷ (OK + LATE + OVERDUE). 종결 = CLOSE 단계 완료.
          WITH RECURSIVE MONTHS (M_START) AS (
              SELECT
                     CAST(DATE_TRUNC('month', TO_DATE(:fromDt, 'YYYY-MM-DD')) AS DATE)
               UNION ALL
              SELECT
                     CAST(m.M_START + INTERVAL '1 month' AS DATE)
                FROM MONTHS m
               WHERE CAST(m.M_START + INTERVAL '1 month' AS DATE) <= TO_DATE(:toDt, 'YYYY-MM-DD')
          ), CL AS (
              SELECT
                     c.CLAIM_NO
                   , c.RCV_TS
                   , t.DONE_TS AS CLOSE_TS
                FROM CLAIM c
            LEFT JOIN CLAIM_STEP t
              ON t.CLAIM_NO = c.CLAIM_NO
             AND t.STEP_CD = 'CLOSE'
          )
          SELECT
                 m.M_START
               , SUM(CASE WHEN c.RCV_TS >= m.M_START AND c.RCV_TS < CAST(m.M_START + INTERVAL '1 month' AS DATE) THEN 1 ELSE 0 END) AS RCV_CNT
               , SUM(CASE WHEN c.CLOSE_TS >= m.M_START AND c.CLOSE_TS < CAST(m.M_START + INTERVAL '1 month' AS DATE) THEN 1 ELSE 0 END) AS CLOSE_CNT
               , SUM(CASE WHEN c.RCV_TS < CAST(m.M_START + INTERVAL '1 month' AS DATE) AND (c.CLOSE_TS IS NULL OR c.CLOSE_TS >= CAST(m.M_START + INTERVAL '1 month' AS DATE)) THEN 1 ELSE 0 END) AS BACKLOG_CNT
            FROM MONTHS m
               , CL c
           GROUP BY
                 m.M_START
           ORDER BY
                 m.M_START""")
  );

  /** MySQL 8 로 따로 쓴 글(예제 제목 → SQL). 통계는 MysqlConvert 로 바꿀 수 없는 것(PERCENTILE_CONT · WIDTH_BUCKET · GENERATE_SERIES · CUBE 등)만, 실무 시나리오는 모두 둔다. */
  static final Map<String, String> MYSQL = Map.ofEntries(
      Map.entry("빈 날은 0 으로 채운 7일 이동 평균",
          """
          -- MySQL 에는 GENERATE_SERIES 가 없어 재귀 WITH 로 날짜를 만듭니다
          WITH RECURSIVE DAYS AS (
              SELECT CURRENT_DATE - INTERVAL 59 DAY AS DT
               UNION ALL
              SELECT d.DT + INTERVAL 1 DAY FROM DAYS d WHERE d.DT < CURRENT_DATE
          )
          , DAILY AS (
              SELECT
                     d.DT
                   , COALESCE(SUM(o.AMOUNT), 0) AS AMT
                FROM DAYS d
                LEFT JOIN ORDERS o
                  ON o.ORDER_DT >= d.DT
                 AND o.ORDER_DT < d.DT + INTERVAL 1 DAY
               GROUP BY
                     d.DT
          )
          SELECT
                 y.DT
               , y.AMT
               , ROUND(AVG(y.AMT) OVER (ORDER BY y.DT ROWS BETWEEN 6 PRECEDING AND CURRENT ROW)) AS AVG_7D
            FROM DAILY y
           ORDER BY
                 y.DT"""),
      Map.entry("사분위수 (25% · 50% · 75%) 와 사분위 범위",
          """
          -- MySQL 에는 PERCENTILE_CONT 가 없어 줄 번호로 자리를 찾고 두 값 사이를 비율로 채웁니다(PERCENTILE_CONT 와 같은 값)
          WITH S AS (
              SELECT
                     o.AMOUNT AS V
                   , ROW_NUMBER() OVER (ORDER BY o.AMOUNT) AS RN
                   , COUNT(*) OVER () AS N
                FROM ORDERS o
               WHERE o.STATUS = 'DONE'
          )
          , P AS (
              SELECT 0.25 AS P
               UNION ALL
              SELECT 0.5
               UNION ALL
              SELECT 0.75
          )
          , Q AS (
              SELECT
                     p.P
                   , MAX(s.N) AS N
                   , MAX(CASE WHEN s.RN = FLOOR(1 + p.P * (s.N - 1)) THEN s.V END)
                   + MAX(1 + p.P * (s.N - 1) - FLOOR(1 + p.P * (s.N - 1)))
                   * (MAX(CASE WHEN s.RN = CEIL(1 + p.P * (s.N - 1)) THEN s.V END) - MAX(CASE WHEN s.RN = FLOOR(1 + p.P * (s.N - 1)) THEN s.V END)) AS V
                FROM P p
               CROSS JOIN S s
               GROUP BY
                     p.P
          )
          SELECT
                 MAX(q.N) AS CNT
               , MAX(CASE WHEN q.P = 0.25 THEN q.V END) AS Q1
               , MAX(CASE WHEN q.P = 0.5 THEN q.V END) AS Q2
               , MAX(CASE WHEN q.P = 0.75 THEN q.V END) AS Q3
               , MAX(CASE WHEN q.P = 0.75 THEN q.V END) - MAX(CASE WHEN q.P = 0.25 THEN q.V END) AS IQR
            FROM Q q"""),
      Map.entry("튀는 주문 찾기 (사분위 범위 1.5배 밖)",
          """
          -- MySQL 에는 PERCENTILE_CONT 가 없어 줄 번호로 25% · 75% 자리 값을 구합니다(PERCENTILE_CONT 와 같은 값)
          WITH S AS (
              SELECT
                     o.AMOUNT AS V
                   , ROW_NUMBER() OVER (ORDER BY o.AMOUNT) AS RN
                   , COUNT(*) OVER () AS N
                FROM ORDERS o
               WHERE o.STATUS = 'DONE'
          )
          , P AS (
              SELECT 0.25 AS P
               UNION ALL
              SELECT 0.75
          )
          , QV AS (
              SELECT
                     p.P
                   , MAX(CASE WHEN s.RN = FLOOR(1 + p.P * (s.N - 1)) THEN s.V END)
                   + MAX(1 + p.P * (s.N - 1) - FLOOR(1 + p.P * (s.N - 1)))
                   * (MAX(CASE WHEN s.RN = CEIL(1 + p.P * (s.N - 1)) THEN s.V END) - MAX(CASE WHEN s.RN = FLOOR(1 + p.P * (s.N - 1)) THEN s.V END)) AS V
                FROM P p
               CROSS JOIN S s
               GROUP BY
                     p.P
          )
          , Q AS (
              SELECT
                     MAX(CASE WHEN x.P = 0.25 THEN x.V END) AS Q1
                   , MAX(CASE WHEN x.P = 0.75 THEN x.V END) AS Q3
                FROM QV x
          )
          SELECT
                 o.ORDER_ID
               , o.CUST_ID
               , o.ORDER_DT
               , o.AMOUNT
               , CASE WHEN o.AMOUNT > q.Q3 THEN '큼' ELSE '작음' END AS SIDE
            FROM ORDERS o
               , Q q
           WHERE o.STATUS = 'DONE'
             AND (o.AMOUNT < q.Q1 - 1.5 * (q.Q3 - q.Q1)
               OR o.AMOUNT > q.Q3 + 1.5 * (q.Q3 - q.Q1))
           ORDER BY
                 o.AMOUNT DESC"""),
      Map.entry("같은 폭 구간 막대 (WIDTH_BUCKET, 0 ~ 50만 원을 10칸)",
          """
          -- MySQL 에는 WIDTH_BUCKET 이 없어 칸 번호를 식으로 셉니다(0 원 미만 0 칸, 50만 원 이상 11 칸)
          WITH B AS (
              SELECT
                     CASE
                          WHEN o.AMOUNT < 0 THEN 0
                          WHEN o.AMOUNT >= 500000 THEN 11
                          ELSE FLOOR(o.AMOUNT / 50000) + 1
                     END AS BUCKET
                FROM ORDERS o
          )
          SELECT
                 b.BUCKET
               , (b.BUCKET - 1) * 50000 AS FROM_AMT
               , b.BUCKET * 50000 AS TO_AMT
               , COUNT(*) AS CNT
            FROM B b
           GROUP BY
                 b.BUCKET
           ORDER BY
                 b.BUCKET"""),
      Map.entry("평균 · 중앙값 · 위아래 5% 뺀 평균 (절사 평균)",
          """
          -- MySQL 에는 MEDIAN · PERCENTILE_CONT 가 없어 가운데 한두 줄의 평균으로 중앙값을 구합니다
          WITH RANKED AS (
              SELECT
                     o.AMOUNT
                   , PERCENT_RANK() OVER (ORDER BY o.AMOUNT) AS PR
                   , ROW_NUMBER() OVER (ORDER BY o.AMOUNT) AS RN
                   , COUNT(*) OVER () AS N
                FROM ORDERS o
               WHERE o.STATUS = 'DONE'
          )
          SELECT
                 ROUND(AVG(r.AMOUNT)) AS AVG_AMT
               , AVG(CASE WHEN r.RN IN (FLOOR((r.N + 1) / 2), CEIL((r.N + 1) / 2)) THEN r.AMOUNT END) AS MEDIAN_AMT
               , ROUND(AVG(CASE WHEN r.PR BETWEEN 0.05 AND 0.95 THEN r.AMOUNT END)) AS TRIM_AVG_AMT
            FROM RANKED r"""),
      Map.entry("첫 구매에서 두 번째 구매까지 걸린 날",
          """
          -- MySQL 에는 MEDIAN · PERCENTILE_CONT 가 없어 가운데 한두 줄의 평균으로 중앙값을 구합니다
          WITH NUMBERED AS (
              SELECT
                     o.CUST_ID
                   , o.ORDER_DT
                   , ROW_NUMBER() OVER (PARTITION BY o.CUST_ID ORDER BY o.ORDER_DT, o.ORDER_ID) AS RN
                FROM ORDERS o
               WHERE o.STATUS = 'DONE'
          )
          , GAPS AS (
              SELECT
                     n.CUST_ID
                   , DATEDIFF(MAX(CASE WHEN n.RN = 2 THEN n.ORDER_DT END), MAX(CASE WHEN n.RN = 1 THEN n.ORDER_DT END)) AS DAYS
                FROM NUMBERED n
               WHERE n.RN <= 2
               GROUP BY
                     n.CUST_ID
              HAVING COUNT(*) = 2
          )
          , SORTED AS (
              SELECT
                     g.DAYS
                   , ROW_NUMBER() OVER (ORDER BY g.DAYS) AS RN
                   , COUNT(*) OVER () AS N
                FROM GAPS g
          )
          SELECT
                 COUNT(*) AS CUST_CNT
               , ROUND(AVG(s.DAYS), 1) AS AVG_DAYS
               , AVG(CASE WHEN s.RN IN (FLOOR((s.N + 1) / 2), CEIL((s.N + 1) / 2)) THEN s.DAYS END) AS MEDIAN_DAYS
               , MAX(s.DAYS) AS MAX_DAYS
            FROM SORTED s"""),
      Map.entry("재구매율 (두 번 이상 산 고객 비율, 등급별)",
          """
          -- MySQL 은 ROLLUP 을 GROUP BY … WITH ROLLUP 으로 씁니다
          WITH BY_CUST AS (
              SELECT
                     c.GRADE
                   , o.CUST_ID
                   , COUNT(*) AS CNT
                FROM ORDERS o
                   , CUSTOMER c
               WHERE o.CUST_ID = c.CUST_ID
                 AND o.STATUS = 'DONE'
               GROUP BY
                     c.GRADE
                   , o.CUST_ID
          )
          SELECT
                 CASE WHEN GROUPING(b.GRADE) = 1 THEN '전체' ELSE b.GRADE END AS GRADE
               , COUNT(*) AS BUYERS
               , COUNT(CASE WHEN b.CNT >= 2 THEN 1 END) AS REPEATERS
               , ROUND(COUNT(CASE WHEN b.CNT >= 2 THEN 1 END) * 100.0 / COUNT(*), 1) AS REPEAT_PCT
            FROM BY_CUST b
           GROUP BY
                 b.GRADE WITH ROLLUP"""),
      Map.entry("날마다 최근 7일 · 30일 안에 쓴 사람 수 (이동 활성)",
          """
          -- MySQL 에는 GENERATE_SERIES 가 없어 재귀 WITH 로 날짜를 만듭니다
          WITH RECURSIVE DAYS AS (
              SELECT CURRENT_DATE - INTERVAL 29 DAY AS DT
               UNION ALL
              SELECT d.DT + INTERVAL 1 DAY FROM DAYS d WHERE d.DT < CURRENT_DATE
          )
          SELECT
                 d.DT
               , COUNT(DISTINCT CASE WHEN e.EVENT_TS >= d.DT - INTERVAL 6 DAY THEN e.USER_ID END) AS ACTIVE_7D
               , COUNT(DISTINCT e.USER_ID) AS ACTIVE_30D
            FROM DAYS d
               , EVENT_LOG e
           WHERE e.EVENT_TS >= d.DT - INTERVAL 29 DAY
             AND e.EVENT_TS < d.DT + INTERVAL 1 DAY
           GROUP BY
                 d.DT
           ORDER BY
                 d.DT"""),
      Map.entry("연 · 분기 · 월 소계를 한 번에 (날짜 ROLLUP)",
          """
          -- MySQL 은 ROLLUP 을 GROUP BY … WITH ROLLUP 으로 씁니다
          WITH BASE AS (
              SELECT
                     EXTRACT(YEAR FROM o.ORDER_DT) AS YY
                   , FLOOR((EXTRACT(MONTH FROM o.ORDER_DT) - 1) / 3) + 1 AS QQ
                   , EXTRACT(MONTH FROM o.ORDER_DT) AS MM
                   , o.AMOUNT
                FROM ORDERS o
               WHERE o.ORDER_DT >= MAKEDATE(YEAR(CURRENT_DATE) - 1, 1)
          )
          SELECT
                 b.YY
               , b.QQ
               , b.MM
               , CASE
                      WHEN GROUPING(b.YY) = 1 THEN '총계'
                      WHEN GROUPING(b.QQ) = 1 THEN '연 소계'
                      WHEN GROUPING(b.MM) = 1 THEN '분기 소계'
                 END AS ROW_KIND
               , COUNT(*) AS CNT
               , SUM(b.AMOUNT) AS AMT
            FROM BASE b
           GROUP BY
                 b.YY
               , b.QQ
               , b.MM WITH ROLLUP
           ORDER BY
                 GROUPING(b.YY)
               , b.YY
               , GROUPING(b.QQ)
               , b.QQ
               , GROUPING(b.MM)
               , b.MM"""),
      Map.entry("지역은 늘 나누고 등급만 소계 (부분 ROLLUP)",
          """
          -- MySQL 의 WITH ROLLUP 은 칸을 골라 묶지 못해, 총계 줄을 HAVING 으로 뺍니다
          SELECT
                 c.REGION
               , CASE WHEN GROUPING(c.GRADE) = 1 THEN '소계' ELSE c.GRADE END AS GRADE
               , COUNT(*) AS CNT
               , SUM(o.AMOUNT) AS AMT
            FROM ORDERS o
               , CUSTOMER c
           WHERE o.CUST_ID = c.CUST_ID
           GROUP BY
                 c.REGION
               , c.GRADE WITH ROLLUP
          HAVING GROUPING(c.REGION) = 0
           ORDER BY
                 c.REGION
               , GROUPING(c.GRADE)
               , c.GRADE"""),
      Map.entry("소계 줄과 소계 안 비율 함께",
          """
          -- MySQL 은 ROLLUP 을 GROUP BY … WITH ROLLUP 으로 씁니다
          WITH R AS (
              SELECT
                     c.REGION
                   , c.GRADE
                   , GROUPING(c.REGION) AS G_REGION
                   , GROUPING(c.GRADE) AS G_GRADE
                   , SUM(o.AMOUNT) AS AMT
                FROM ORDERS o
                   , CUSTOMER c
               WHERE o.CUST_ID = c.CUST_ID
               GROUP BY
                     c.REGION
                   , c.GRADE WITH ROLLUP
          )
          SELECT
                 CASE WHEN r.G_REGION = 1 THEN '총계' ELSE r.REGION END AS REGION
               , CASE WHEN r.G_REGION = 1 THEN NULL WHEN r.G_GRADE = 1 THEN '소계' ELSE r.GRADE END AS GRADE
               , r.AMT
               , ROUND(r.AMT * 100 / MAX(CASE WHEN r.G_GRADE = 1 THEN r.AMT END) OVER (PARTITION BY r.REGION, r.G_REGION), 1) AS PCT_OF_SUBTOTAL
            FROM R r
           ORDER BY
                 r.G_REGION
               , r.REGION
               , r.G_GRADE
               , r.GRADE"""),
      Map.entry("모든 날짜 × 모든 채널을 0 까지 채우기",
          """
          -- MySQL 에는 GENERATE_SERIES 가 없어 재귀 WITH 로 날짜를 만듭니다
          WITH RECURSIVE DAYS AS (
              SELECT CURRENT_DATE - INTERVAL 13 DAY AS DT
               UNION ALL
              SELECT d.DT + INTERVAL 1 DAY FROM DAYS d WHERE d.DT < CURRENT_DATE
          )
          , CHANNELS AS (
              SELECT DISTINCT
                     o.CHANNEL
                FROM ORDERS o
          )
          SELECT
                 d.DT
               , ch.CHANNEL
               , COUNT(o.ORDER_ID) AS CNT
               , COALESCE(SUM(o.AMOUNT), 0) AS AMT
            FROM DAYS d
           CROSS JOIN CHANNELS ch
            LEFT JOIN ORDERS o
              ON o.ORDER_DT >= d.DT
             AND o.ORDER_DT < d.DT + INTERVAL 1 DAY
             AND o.CHANNEL = ch.CHANNEL
           GROUP BY
                 d.DT
               , ch.CHANNEL
           ORDER BY
                 d.DT
               , ch.CHANNEL"""),
      Map.entry("주문이 하나도 없던 날 찾기 (최근 90일)",
          """
          -- MySQL 에는 GENERATE_SERIES 가 없어 재귀 WITH 로 날짜를 만듭니다
          WITH RECURSIVE DAYS AS (
              SELECT CURRENT_DATE - INTERVAL 89 DAY AS DT
               UNION ALL
              SELECT d.DT + INTERVAL 1 DAY FROM DAYS d WHERE d.DT < CURRENT_DATE
          )
          SELECT
                 d.DT
               , DATE_FORMAT(d.DT, '%a') AS DOW
            FROM DAYS d
           WHERE NOT EXISTS (
                     SELECT 1
                       FROM ORDERS o
                      WHERE o.ORDER_DT >= d.DT
                        AND o.ORDER_DT < d.DT + INTERVAL 1 DAY
                 )
           ORDER BY
                 d.DT"""),
      Map.entry("며칠 연속으로 들어왔나 (가장 긴 연속 접속)",
          """
          WITH DAYS_ON AS (
              SELECT DISTINCT
                     e.USER_ID
                   , CAST(e.EVENT_TS AS DATE) AS DT
                FROM EVENT_LOG e
          )
          , GROUPED AS (
              SELECT
                     d.USER_ID
                   , d.DT
                   , DATE_SUB(d.DT, INTERVAL ROW_NUMBER() OVER (PARTITION BY d.USER_ID ORDER BY d.DT) DAY) AS GRP
                FROM DAYS_ON d
          )
          , STREAKS AS (
              SELECT
                     g.USER_ID
                   , MIN(g.DT) AS FROM_DT
                   , MAX(g.DT) AS TO_DT
                   , COUNT(*) AS DAYS
                   , ROW_NUMBER() OVER (PARTITION BY g.USER_ID ORDER BY COUNT(*) DESC, MIN(g.DT) DESC) AS RN
                FROM GROUPED g
               GROUP BY
                     g.USER_ID
                   , g.GRP
          )
          SELECT
                 s.USER_ID
               , s.DAYS AS LONGEST_DAYS
               , s.FROM_DT
               , s.TO_DT
            FROM STREAKS s
           WHERE s.RN = 1
           ORDER BY
                 s.DAYS DESC
               , s.USER_ID
           LIMIT 20"""),
      Map.entry("마지막으로 데이터 들어온 시각 (대시보드가 멈췄나)",
          """
          SELECT
                 'EVENT_LOG' AS TABLE_NAME
               , MAX(e.EVENT_TS) AS LAST_TS
               , TIMESTAMPDIFF(MINUTE, MAX(e.EVENT_TS), NOW()) AS MINUTES_AGO
            FROM EVENT_LOG e
           UNION ALL
          SELECT
                 'ORDER_HIST'
               , MAX(h.CHG_TS)
               , TIMESTAMPDIFF(MINUTE, MAX(h.CHG_TS), NOW())
            FROM ORDER_HIST h"""),
      Map.entry("추세선 기울기 (달마다 평균 얼마씩 느나)",
          """
          -- MySQL 에는 REGR_SLOPE · REGR_INTERCEPT · REGR_R2 가 없어 최소 제곱 식으로 셉니다
          WITH MONTHLY AS (
              SELECT
                     DATE_FORMAT(o.ORDER_DT, '%Y-%m') AS YM
                   , SUM(o.AMOUNT) AS AMT
                FROM ORDERS o
               WHERE o.ORDER_DT >= DATE_FORMAT(CURRENT_DATE, '%Y-%m-01') - INTERVAL 24 MONTH
                 AND o.ORDER_DT < DATE_FORMAT(CURRENT_DATE, '%Y-%m-01')
               GROUP BY
                     DATE_FORMAT(o.ORDER_DT, '%Y-%m')
          )
          , NUMBERED AS (
              SELECT
                     m.AMT
                   , ROW_NUMBER() OVER (ORDER BY m.YM) AS X
                FROM MONTHLY m
          )
          , SUMS AS (
              SELECT
                     COUNT(*) AS N
                   , SUM(n.X) AS SX
                   , SUM(n.AMT) AS SY
                   , SUM(n.X * n.AMT) AS SXY
                   , SUM(n.X * n.X) AS SXX
                   , SUM(n.AMT * n.AMT) AS SYY
                FROM NUMBERED n
          )
          SELECT
                 s.N AS MONTHS
               , ROUND((s.N * s.SXY - s.SX * s.SY) / NULLIF(s.N * s.SXX - s.SX * s.SX, 0)) AS SLOPE_PER_MONTH
               , ROUND((s.SY - (s.N * s.SXY - s.SX * s.SY) / NULLIF(s.N * s.SXX - s.SX * s.SX, 0) * s.SX) / s.N) AS INTERCEPT
               , ROUND(POW(s.N * s.SXY - s.SX * s.SY, 2) / NULLIF((s.N * s.SXX - s.SX * s.SX) * (s.N * s.SYY - s.SY * s.SY), 0), 3) AS R2
            FROM SUMS s"""),
      Map.entry("다음 달 매출 예상 (추세선 · 최근 3개월 평균)",
          """
          -- MySQL 에는 REGR_SLOPE · REGR_INTERCEPT 가 없어 최소 제곱 식으로 셉니다
          WITH MONTHLY AS (
              SELECT
                     DATE_FORMAT(o.ORDER_DT, '%Y-%m') AS YM
                   , SUM(o.AMOUNT) AS AMT
                FROM ORDERS o
               WHERE o.ORDER_DT >= DATE_FORMAT(CURRENT_DATE, '%Y-%m-01') - INTERVAL 24 MONTH
                 AND o.ORDER_DT < DATE_FORMAT(CURRENT_DATE, '%Y-%m-01')
               GROUP BY
                     DATE_FORMAT(o.ORDER_DT, '%Y-%m')
          )
          , NUMBERED AS (
              SELECT
                     m.AMT
                   , ROW_NUMBER() OVER (ORDER BY m.YM) AS X
                   , ROW_NUMBER() OVER (ORDER BY m.YM DESC) AS FROM_END
                FROM MONTHLY m
          )
          , SUMS AS (
              SELECT
                     COUNT(*) AS N
                   , SUM(n.X) AS SX
                   , SUM(n.AMT) AS SY
                   , SUM(n.X * n.AMT) AS SXY
                   , SUM(n.X * n.X) AS SXX
                   , AVG(CASE WHEN n.FROM_END <= 3 THEN n.AMT END) AS AVG_LAST_3
                FROM NUMBERED n
          )
          SELECT
                 ROUND((s.SY - (s.N * s.SXY - s.SX * s.SY) / NULLIF(s.N * s.SXX - s.SX * s.SX, 0) * s.SX) / s.N
                     + (s.N * s.SXY - s.SX * s.SY) / NULLIF(s.N * s.SXX - s.SX * s.SX, 0) * (s.N + 1)) AS TREND_NEXT
               , ROUND(s.AVG_LAST_3) AS AVG_LAST_3
            FROM SUMS s"""),
      Map.entry("대상 프로젝트 (P2 · SOP 일정이 기간 안)",
          """
          -- [기준]
          -- 1. 대상 프로젝트: 고객 일정(SCHEDULE_TYPE = 'CUSTOMER')의 최신 행(LAST_YN = 1) 중 P2 · SOP 계획 시각(PLAN_TS, UTC 저장)을
          --    사용자 시간대로 바꾼 'YYYY-MM' 이 :fromYm ~ :toYm(비우면 이번 달) 안에 드는 프로젝트. 둘 다 들어도 한 번만.
          WITH MS AS (
              SELECT
                     m.PROJECT_ID
                   , m.MILESTONE_CD
                   , DATE_FORMAT(CONVERT_TZ(m.PLAN_TS, '+00:00', COALESCE(:tzOffset, '+09:00')), '%Y-%m-%d') AS PLAN_DAY
                FROM PROJECT_MILESTONE m
               WHERE m.SCHEDULE_TYPE = 'CUSTOMER'
                 AND m.LAST_YN = 1
                 AND m.MILESTONE_CD IN ('P2', 'SOP')
          ), PRJ AS (
              SELECT
                     p.PROJECT_ID
                   , p.PROJECT_NAME
                   , p.CORP_CD
                   , MAX(CASE WHEN s.MILESTONE_CD = 'P2' THEN s.PLAN_DAY END) AS P2_DAY
                   , MAX(CASE WHEN s.MILESTONE_CD = 'SOP' THEN s.PLAN_DAY END) AS SOP_DAY
                   , MAX(CASE WHEN s.MILESTONE_CD = 'P2' AND SUBSTR(s.PLAN_DAY, 1, 7) BETWEEN COALESCE(:fromYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')) AND COALESCE(:toYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')) THEN 1 ELSE 0 END) AS P2_IN
                   , MAX(CASE WHEN s.MILESTONE_CD = 'SOP' AND SUBSTR(s.PLAN_DAY, 1, 7) BETWEEN COALESCE(:fromYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')) AND COALESCE(:toYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')) THEN 1 ELSE 0 END) AS SOP_IN
                FROM PROJECT p
                   , MS s
               WHERE s.PROJECT_ID = p.PROJECT_ID
                 AND (:corpCd IS NULL OR p.CORP_CD = :corpCd)
                 AND (:productLineId IS NULL OR p.PRODUCT_LINE_ID = :productLineId)
               GROUP BY
                     p.PROJECT_ID
                   , p.PROJECT_NAME
                   , p.CORP_CD
              HAVING MAX(CASE WHEN SUBSTR(s.PLAN_DAY, 1, 7) BETWEEN COALESCE(:fromYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')) AND COALESCE(:toYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')) THEN 1 ELSE 0 END) = 1
          )
          SELECT
                 p.CORP_CD
               , p.PROJECT_ID
               , p.PROJECT_NAME
               , p.P2_DAY
               , p.SOP_DAY
               , p.P2_IN
               , p.SOP_IN
            FROM PRJ p
           ORDER BY
                 p.CORP_CD
               , p.PROJECT_ID"""),
      Map.entry("부품 판정 상세 (숫자 누르면 뜨는 팝업)",
          """
          -- [기준]
          -- 1. 대상 프로젝트: 고객 일정(SCHEDULE_TYPE = 'CUSTOMER')의 최신 행(LAST_YN = 1) 중 P2 · SOP 계획 시각(PLAN_TS, UTC 저장)을
          --    사용자 시간대로 바꾼 'YYYY-MM' 이 :fromYm ~ :toYm(비우면 이번 달) 안에 드는 프로젝트. 둘 다 들어도 한 번만.
          -- 2. 대상 부품: PROJECT_PART.ACTIVE_YN = 1(공용품은 Active 링크만), LINK_STATUS 가 DELETE · DROP 인 것만 뺌(NULL 은 넣음).
          --    품번 + 협력사가 한 부품. 리비전이 여럿이어도 1건. 담당 부서는 그 부품 마지막 리비전의 DEV_DEPT_CD.
          -- 3. 판정: 승인 리비전 = 이 프로젝트에 연결된 리비전 중 PPAP 단계가 COMPLETED 인 가장 높은 REV_NO(숫자 비교).
          --    승인 = 마지막 리비전이 승인 리비전 / 설계변경 = 승인 뒤 더 높은 리비전이 들어옴 / 미승인 = 승인 리비전 없음.
          -- 4. 위험 등급: 같은 품번 + 협력사(프로젝트 무관)의 RISK 단계 중 REV_NO 가 가장 높은 1건이 COMPLETED 일 때만
          --    COALESCE(FINAL_GRADE_CD, GRADE_CD). 아니면 'None'.
          -- 5. 팝업 조건: :judge(APPROVED · CHANGE · UNAPPROVED) · :grade(H · M · L) · :projectId · :deptCd · :corpCd, 토글 :basis.
          WITH MS AS (
              SELECT
                     m.PROJECT_ID
                   , m.MILESTONE_CD
                   , DATE_FORMAT(CONVERT_TZ(m.PLAN_TS, '+00:00', COALESCE(:tzOffset, '+09:00')), '%Y-%m-%d') AS PLAN_DAY
                FROM PROJECT_MILESTONE m
               WHERE m.SCHEDULE_TYPE = 'CUSTOMER'
                 AND m.LAST_YN = 1
                 AND m.MILESTONE_CD IN ('P2', 'SOP')
          ), PRJ AS (
              SELECT
                     p.PROJECT_ID
                   , p.PROJECT_NAME
                   , p.CORP_CD
                   , MAX(CASE WHEN s.MILESTONE_CD = 'P2' THEN s.PLAN_DAY END) AS P2_DAY
                   , MAX(CASE WHEN s.MILESTONE_CD = 'SOP' THEN s.PLAN_DAY END) AS SOP_DAY
                   , MAX(CASE WHEN s.MILESTONE_CD = 'P2' AND SUBSTR(s.PLAN_DAY, 1, 7) BETWEEN COALESCE(:fromYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')) AND COALESCE(:toYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')) THEN 1 ELSE 0 END) AS P2_IN
                   , MAX(CASE WHEN s.MILESTONE_CD = 'SOP' AND SUBSTR(s.PLAN_DAY, 1, 7) BETWEEN COALESCE(:fromYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')) AND COALESCE(:toYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')) THEN 1 ELSE 0 END) AS SOP_IN
                FROM PROJECT p
                   , MS s
               WHERE s.PROJECT_ID = p.PROJECT_ID
                 AND (:corpCd IS NULL OR p.CORP_CD = :corpCd)
                 AND (:productLineId IS NULL OR p.PRODUCT_LINE_ID = :productLineId)
               GROUP BY
                     p.PROJECT_ID
                   , p.PROJECT_NAME
                   , p.CORP_CD
              HAVING MAX(CASE WHEN SUBSTR(s.PLAN_DAY, 1, 7) BETWEEN COALESCE(:fromYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')) AND COALESCE(:toYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')) THEN 1 ELSE 0 END) = 1
          ), LNK AS (
              SELECT
                     l.PROJECT_ID
                   , r.PART_NO
                   , r.SUPPLIER_ID
                   , r.REV_NO
                   , r.DEV_DEPT_CD
                   , CASE WHEN EXISTS (SELECT 1
                                         FROM PART_STEP s
                                        WHERE s.PART_ID = r.PART_ID
                                          AND s.STEP_CD = 'PPAP'
                                          AND s.STATUS_CD = 'COMPLETED') THEN r.REV_NO END AS OK_REV
                FROM PRJ p
                   , PROJECT_PART l
                   , PART_REV r
               WHERE l.PROJECT_ID = p.PROJECT_ID
                 AND r.PART_ID = l.PART_ID
                 AND l.ACTIVE_YN = 1
                 AND (l.LINK_STATUS IS NULL OR l.LINK_STATUS NOT IN ('DELETE', 'DROP'))
          ), REVS AS (
              SELECT
                     k.PROJECT_ID
                   , k.PART_NO
                   , k.SUPPLIER_ID
                   , k.REV_NO
                   , k.DEV_DEPT_CD
                   , MAX(k.OK_REV) OVER (PARTITION BY k.PROJECT_ID, k.PART_NO, k.SUPPLIER_ID) AS APPROVED_REV
                   , ROW_NUMBER() OVER (PARTITION BY k.PROJECT_ID, k.PART_NO, k.SUPPLIER_ID ORDER BY k.REV_NO DESC) AS RN
                FROM LNK k
          ), JUDGED AS (
              SELECT
                     v.PROJECT_ID
                   , v.PART_NO
                   , v.SUPPLIER_ID
                   , v.DEV_DEPT_CD
                   , v.REV_NO AS LAST_REV
                   , v.APPROVED_REV
                   , CASE
                          WHEN v.APPROVED_REV IS NULL THEN 'UNAPPROVED'
                          WHEN v.REV_NO = v.APPROVED_REV THEN 'APPROVED'
                          ELSE 'CHANGE'
                     END AS JUDGE
                FROM REVS v
               WHERE v.RN = 1
                 AND (:deptIds IS NULL OR CONCAT(',', :deptIds, ',') LIKE CONCAT('%,', v.DEV_DEPT_CD, ',%'))
          ), RISK_LAST AS (
              SELECT
                     r.PART_NO
                   , r.SUPPLIER_ID
                   , s.STEP_ID
                   , s.STATUS_CD
                   , ROW_NUMBER() OVER (PARTITION BY r.PART_NO, r.SUPPLIER_ID ORDER BY r.REV_NO DESC, s.STEP_ID DESC) AS RN
                FROM PART_REV r
                   , PART_STEP s
               WHERE s.PART_ID = r.PART_ID
                 AND s.STEP_CD = 'RISK'
          ), RISK AS (
              SELECT
                     x.PART_NO
                   , x.SUPPLIER_ID
                   , CASE WHEN x.STATUS_CD = 'COMPLETED' THEN COALESCE(g.FINAL_GRADE_CD, g.GRADE_CD) END AS GRADE
                FROM RISK_LAST x
            LEFT JOIN RISK_GRADE g
              ON x.STEP_ID = g.STEP_ID
               WHERE x.RN = 1
          ), DETAIL AS (
              SELECT
                     p.CORP_CD
                   , j.DEV_DEPT_CD
                   , p.PROJECT_ID
                   , p.PROJECT_NAME
                   , p.P2_DAY
                   , p.SOP_DAY
                   , p.P2_IN
                   , p.SOP_IN
                   , j.PART_NO
                   , j.SUPPLIER_ID
                   , j.LAST_REV
                   , j.APPROVED_REV
                   , j.JUDGE
                   , COALESCE(r.GRADE, 'None') AS RISK_GRADE
                FROM JUDGED j
            JOIN PRJ p
              ON p.PROJECT_ID = j.PROJECT_ID
            LEFT JOIN RISK r
              ON j.PART_NO = r.PART_NO
                   AND j.SUPPLIER_ID = r.SUPPLIER_ID
               WHERE 1 = 1
          )
          SELECT
                 d.CORP_CD
               , d.DEV_DEPT_CD
               , d.PROJECT_NAME
               , d.PART_NO
               , d.SUPPLIER_ID
               , d.LAST_REV
               , d.APPROVED_REV
               , CASE d.JUDGE WHEN 'APPROVED' THEN '승인' WHEN 'CHANGE' THEN '설계변경(미승인)' ELSE '미승인' END AS JUDGE_NM
               , d.RISK_GRADE
               , d.P2_DAY
               , d.SOP_DAY
            FROM DETAIL d
           WHERE (COALESCE(:basis, 'ALL') = 'ALL' OR (:basis = 'P2' AND d.P2_IN = 1) OR (:basis = 'SOP' AND d.SOP_IN = 1))
             AND (:judge IS NULL OR d.JUDGE = :judge)
             AND (:grade IS NULL OR d.RISK_GRADE = :grade)
             AND (:projectId IS NULL OR d.PROJECT_ID = :projectId)
             AND (:deptCd IS NULL OR d.DEV_DEPT_CD = :deptCd)
           ORDER BY
                 d.CORP_CD
               , d.DEV_DEPT_CD
               , d.PROJECT_NAME
               , d.PART_NO
               , d.SUPPLIER_ID"""),
      Map.entry("요약 그리드 (법인 · 부서 · 프로젝트별 + 합계 줄)",
          """
          -- [기준]
          -- 1. 대상 프로젝트: 고객 일정(SCHEDULE_TYPE = 'CUSTOMER')의 최신 행(LAST_YN = 1) 중 P2 · SOP 계획 시각(PLAN_TS, UTC 저장)을
          --    사용자 시간대로 바꾼 'YYYY-MM' 이 :fromYm ~ :toYm(비우면 이번 달) 안에 드는 프로젝트. 둘 다 들어도 한 번만.
          -- 2. 대상 부품: PROJECT_PART.ACTIVE_YN = 1(공용품은 Active 링크만), LINK_STATUS 가 DELETE · DROP 인 것만 뺌(NULL 은 넣음).
          --    품번 + 협력사가 한 부품. 리비전이 여럿이어도 1건. 담당 부서는 그 부품 마지막 리비전의 DEV_DEPT_CD.
          -- 3. 판정: 승인 리비전 = 이 프로젝트에 연결된 리비전 중 PPAP 단계가 COMPLETED 인 가장 높은 REV_NO(숫자 비교).
          --    승인 = 마지막 리비전이 승인 리비전 / 설계변경 = 승인 뒤 더 높은 리비전이 들어옴 / 미승인 = 승인 리비전 없음.
          -- 4. 위험 등급: 같은 품번 + 협력사(프로젝트 무관)의 RISK 단계 중 REV_NO 가 가장 높은 1건이 COMPLETED 일 때만
          --    COALESCE(FINAL_GRADE_CD, GRADE_CD). 아니면 'None'.
          -- 5. 줄: 법인 + 담당 부서 + 프로젝트. 승인율 = 승인 ÷ Total. 합계 줄(ROW_KIND = 'SUM')은 같은 조건의 전체.
          WITH MS AS (
              SELECT
                     m.PROJECT_ID
                   , m.MILESTONE_CD
                   , DATE_FORMAT(CONVERT_TZ(m.PLAN_TS, '+00:00', COALESCE(:tzOffset, '+09:00')), '%Y-%m-%d') AS PLAN_DAY
                FROM PROJECT_MILESTONE m
               WHERE m.SCHEDULE_TYPE = 'CUSTOMER'
                 AND m.LAST_YN = 1
                 AND m.MILESTONE_CD IN ('P2', 'SOP')
          ), PRJ AS (
              SELECT
                     p.PROJECT_ID
                   , p.PROJECT_NAME
                   , p.CORP_CD
                   , MAX(CASE WHEN s.MILESTONE_CD = 'P2' THEN s.PLAN_DAY END) AS P2_DAY
                   , MAX(CASE WHEN s.MILESTONE_CD = 'SOP' THEN s.PLAN_DAY END) AS SOP_DAY
                   , MAX(CASE WHEN s.MILESTONE_CD = 'P2' AND SUBSTR(s.PLAN_DAY, 1, 7) BETWEEN COALESCE(:fromYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')) AND COALESCE(:toYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')) THEN 1 ELSE 0 END) AS P2_IN
                   , MAX(CASE WHEN s.MILESTONE_CD = 'SOP' AND SUBSTR(s.PLAN_DAY, 1, 7) BETWEEN COALESCE(:fromYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')) AND COALESCE(:toYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')) THEN 1 ELSE 0 END) AS SOP_IN
                FROM PROJECT p
                   , MS s
               WHERE s.PROJECT_ID = p.PROJECT_ID
                 AND (:corpCd IS NULL OR p.CORP_CD = :corpCd)
                 AND (:productLineId IS NULL OR p.PRODUCT_LINE_ID = :productLineId)
               GROUP BY
                     p.PROJECT_ID
                   , p.PROJECT_NAME
                   , p.CORP_CD
              HAVING MAX(CASE WHEN SUBSTR(s.PLAN_DAY, 1, 7) BETWEEN COALESCE(:fromYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')) AND COALESCE(:toYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')) THEN 1 ELSE 0 END) = 1
          ), LNK AS (
              SELECT
                     l.PROJECT_ID
                   , r.PART_NO
                   , r.SUPPLIER_ID
                   , r.REV_NO
                   , r.DEV_DEPT_CD
                   , CASE WHEN EXISTS (SELECT 1
                                         FROM PART_STEP s
                                        WHERE s.PART_ID = r.PART_ID
                                          AND s.STEP_CD = 'PPAP'
                                          AND s.STATUS_CD = 'COMPLETED') THEN r.REV_NO END AS OK_REV
                FROM PRJ p
                   , PROJECT_PART l
                   , PART_REV r
               WHERE l.PROJECT_ID = p.PROJECT_ID
                 AND r.PART_ID = l.PART_ID
                 AND l.ACTIVE_YN = 1
                 AND (l.LINK_STATUS IS NULL OR l.LINK_STATUS NOT IN ('DELETE', 'DROP'))
          ), REVS AS (
              SELECT
                     k.PROJECT_ID
                   , k.PART_NO
                   , k.SUPPLIER_ID
                   , k.REV_NO
                   , k.DEV_DEPT_CD
                   , MAX(k.OK_REV) OVER (PARTITION BY k.PROJECT_ID, k.PART_NO, k.SUPPLIER_ID) AS APPROVED_REV
                   , ROW_NUMBER() OVER (PARTITION BY k.PROJECT_ID, k.PART_NO, k.SUPPLIER_ID ORDER BY k.REV_NO DESC) AS RN
                FROM LNK k
          ), JUDGED AS (
              SELECT
                     v.PROJECT_ID
                   , v.PART_NO
                   , v.SUPPLIER_ID
                   , v.DEV_DEPT_CD
                   , v.REV_NO AS LAST_REV
                   , v.APPROVED_REV
                   , CASE
                          WHEN v.APPROVED_REV IS NULL THEN 'UNAPPROVED'
                          WHEN v.REV_NO = v.APPROVED_REV THEN 'APPROVED'
                          ELSE 'CHANGE'
                     END AS JUDGE
                FROM REVS v
               WHERE v.RN = 1
                 AND (:deptIds IS NULL OR CONCAT(',', :deptIds, ',') LIKE CONCAT('%,', v.DEV_DEPT_CD, ',%'))
          ), RISK_LAST AS (
              SELECT
                     r.PART_NO
                   , r.SUPPLIER_ID
                   , s.STEP_ID
                   , s.STATUS_CD
                   , ROW_NUMBER() OVER (PARTITION BY r.PART_NO, r.SUPPLIER_ID ORDER BY r.REV_NO DESC, s.STEP_ID DESC) AS RN
                FROM PART_REV r
                   , PART_STEP s
               WHERE s.PART_ID = r.PART_ID
                 AND s.STEP_CD = 'RISK'
          ), RISK AS (
              SELECT
                     x.PART_NO
                   , x.SUPPLIER_ID
                   , CASE WHEN x.STATUS_CD = 'COMPLETED' THEN COALESCE(g.FINAL_GRADE_CD, g.GRADE_CD) END AS GRADE
                FROM RISK_LAST x
            LEFT JOIN RISK_GRADE g
              ON x.STEP_ID = g.STEP_ID
               WHERE x.RN = 1
          ), DETAIL AS (
              SELECT
                     p.CORP_CD
                   , j.DEV_DEPT_CD
                   , p.PROJECT_ID
                   , p.PROJECT_NAME
                   , p.P2_DAY
                   , p.SOP_DAY
                   , p.P2_IN
                   , p.SOP_IN
                   , j.PART_NO
                   , j.SUPPLIER_ID
                   , j.LAST_REV
                   , j.APPROVED_REV
                   , j.JUDGE
                   , COALESCE(r.GRADE, 'None') AS RISK_GRADE
                FROM JUDGED j
            JOIN PRJ p
              ON p.PROJECT_ID = j.PROJECT_ID
            LEFT JOIN RISK r
              ON j.PART_NO = r.PART_NO
                   AND j.SUPPLIER_ID = r.SUPPLIER_ID
               WHERE 1 = 1
          )
          SELECT
                 'ROW' AS ROW_KIND
               , d.CORP_CD
               , d.DEV_DEPT_CD
               , d.PROJECT_ID
               , d.PROJECT_NAME
               , d.P2_DAY
               , d.SOP_DAY
               , d.P2_IN
               , d.SOP_IN
               , COUNT(*) AS TOTAL_CNT
               , SUM(CASE WHEN d.JUDGE = 'APPROVED' THEN 1 ELSE 0 END) AS APPROVED_CNT
               , SUM(CASE WHEN d.JUDGE = 'CHANGE' THEN 1 ELSE 0 END) AS CHANGE_CNT
               , SUM(CASE WHEN d.JUDGE = 'UNAPPROVED' THEN 1 ELSE 0 END) AS UNAPPROVED_CNT
               , ROUND(100.0 * SUM(CASE WHEN d.JUDGE = 'APPROVED' THEN 1 ELSE 0 END) / COUNT(*), 1) AS APPROVED_PCT
               , SUM(CASE WHEN d.RISK_GRADE = 'H' THEN 1 ELSE 0 END) AS RISK_H
               , SUM(CASE WHEN d.RISK_GRADE = 'M' THEN 1 ELSE 0 END) AS RISK_M
               , SUM(CASE WHEN d.RISK_GRADE = 'L' THEN 1 ELSE 0 END) AS RISK_L
               , SUM(CASE WHEN d.RISK_GRADE = 'None' THEN 1 ELSE 0 END) AS RISK_NONE
            FROM DETAIL d
           WHERE (COALESCE(:basis, 'ALL') = 'ALL' OR (:basis = 'P2' AND d.P2_IN = 1) OR (:basis = 'SOP' AND d.SOP_IN = 1))
           GROUP BY
                 d.CORP_CD
               , d.DEV_DEPT_CD
               , d.PROJECT_ID
               , d.PROJECT_NAME
               , d.P2_DAY
               , d.SOP_DAY
               , d.P2_IN
               , d.SOP_IN
           UNION ALL
          SELECT
                 'SUM'
               , NULL
               , NULL
               , NULL
               , '합계'
               , NULL
               , NULL
               , NULL
               , NULL
               , COUNT(*) AS TOTAL_CNT
               , SUM(CASE WHEN d.JUDGE = 'APPROVED' THEN 1 ELSE 0 END) AS APPROVED_CNT
               , SUM(CASE WHEN d.JUDGE = 'CHANGE' THEN 1 ELSE 0 END) AS CHANGE_CNT
               , SUM(CASE WHEN d.JUDGE = 'UNAPPROVED' THEN 1 ELSE 0 END) AS UNAPPROVED_CNT
               , ROUND(100.0 * SUM(CASE WHEN d.JUDGE = 'APPROVED' THEN 1 ELSE 0 END) / COUNT(*), 1) AS APPROVED_PCT
               , SUM(CASE WHEN d.RISK_GRADE = 'H' THEN 1 ELSE 0 END) AS RISK_H
               , SUM(CASE WHEN d.RISK_GRADE = 'M' THEN 1 ELSE 0 END) AS RISK_M
               , SUM(CASE WHEN d.RISK_GRADE = 'L' THEN 1 ELSE 0 END) AS RISK_L
               , SUM(CASE WHEN d.RISK_GRADE = 'None' THEN 1 ELSE 0 END) AS RISK_NONE
            FROM DETAIL d
           WHERE (COALESCE(:basis, 'ALL') = 'ALL' OR (:basis = 'P2' AND d.P2_IN = 1) OR (:basis = 'SOP' AND d.SOP_IN = 1))
          HAVING COUNT(*) > 0
           ORDER BY
                 1 DESC
               , 2
               , 3
               , 5"""),
      Map.entry("도넛 (승인 · 설계변경 · 미승인과 가운데 승인율)",
          """
          -- [기준]
          -- 1. 대상 프로젝트: 고객 일정(SCHEDULE_TYPE = 'CUSTOMER')의 최신 행(LAST_YN = 1) 중 P2 · SOP 계획 시각(PLAN_TS, UTC 저장)을
          --    사용자 시간대로 바꾼 'YYYY-MM' 이 :fromYm ~ :toYm(비우면 이번 달) 안에 드는 프로젝트. 둘 다 들어도 한 번만.
          -- 2. 대상 부품: PROJECT_PART.ACTIVE_YN = 1(공용품은 Active 링크만), LINK_STATUS 가 DELETE · DROP 인 것만 뺌(NULL 은 넣음).
          --    품번 + 협력사가 한 부품. 리비전이 여럿이어도 1건. 담당 부서는 그 부품 마지막 리비전의 DEV_DEPT_CD.
          -- 3. 판정: 승인 리비전 = 이 프로젝트에 연결된 리비전 중 PPAP 단계가 COMPLETED 인 가장 높은 REV_NO(숫자 비교).
          --    승인 = 마지막 리비전이 승인 리비전 / 설계변경 = 승인 뒤 더 높은 리비전이 들어옴 / 미승인 = 승인 리비전 없음.
          -- 4. 위험 등급: 같은 품번 + 협력사(프로젝트 무관)의 RISK 단계 중 REV_NO 가 가장 높은 1건이 COMPLETED 일 때만
          --    COALESCE(FINAL_GRADE_CD, GRADE_CD). 아니면 'None'.
          -- 5. 도넛 가운데 승인율 = 승인 ÷ Total(토글로 걸러진 전체).
          WITH MS AS (
              SELECT
                     m.PROJECT_ID
                   , m.MILESTONE_CD
                   , DATE_FORMAT(CONVERT_TZ(m.PLAN_TS, '+00:00', COALESCE(:tzOffset, '+09:00')), '%Y-%m-%d') AS PLAN_DAY
                FROM PROJECT_MILESTONE m
               WHERE m.SCHEDULE_TYPE = 'CUSTOMER'
                 AND m.LAST_YN = 1
                 AND m.MILESTONE_CD IN ('P2', 'SOP')
          ), PRJ AS (
              SELECT
                     p.PROJECT_ID
                   , p.PROJECT_NAME
                   , p.CORP_CD
                   , MAX(CASE WHEN s.MILESTONE_CD = 'P2' THEN s.PLAN_DAY END) AS P2_DAY
                   , MAX(CASE WHEN s.MILESTONE_CD = 'SOP' THEN s.PLAN_DAY END) AS SOP_DAY
                   , MAX(CASE WHEN s.MILESTONE_CD = 'P2' AND SUBSTR(s.PLAN_DAY, 1, 7) BETWEEN COALESCE(:fromYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')) AND COALESCE(:toYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')) THEN 1 ELSE 0 END) AS P2_IN
                   , MAX(CASE WHEN s.MILESTONE_CD = 'SOP' AND SUBSTR(s.PLAN_DAY, 1, 7) BETWEEN COALESCE(:fromYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')) AND COALESCE(:toYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')) THEN 1 ELSE 0 END) AS SOP_IN
                FROM PROJECT p
                   , MS s
               WHERE s.PROJECT_ID = p.PROJECT_ID
                 AND (:corpCd IS NULL OR p.CORP_CD = :corpCd)
                 AND (:productLineId IS NULL OR p.PRODUCT_LINE_ID = :productLineId)
               GROUP BY
                     p.PROJECT_ID
                   , p.PROJECT_NAME
                   , p.CORP_CD
              HAVING MAX(CASE WHEN SUBSTR(s.PLAN_DAY, 1, 7) BETWEEN COALESCE(:fromYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')) AND COALESCE(:toYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')) THEN 1 ELSE 0 END) = 1
          ), LNK AS (
              SELECT
                     l.PROJECT_ID
                   , r.PART_NO
                   , r.SUPPLIER_ID
                   , r.REV_NO
                   , r.DEV_DEPT_CD
                   , CASE WHEN EXISTS (SELECT 1
                                         FROM PART_STEP s
                                        WHERE s.PART_ID = r.PART_ID
                                          AND s.STEP_CD = 'PPAP'
                                          AND s.STATUS_CD = 'COMPLETED') THEN r.REV_NO END AS OK_REV
                FROM PRJ p
                   , PROJECT_PART l
                   , PART_REV r
               WHERE l.PROJECT_ID = p.PROJECT_ID
                 AND r.PART_ID = l.PART_ID
                 AND l.ACTIVE_YN = 1
                 AND (l.LINK_STATUS IS NULL OR l.LINK_STATUS NOT IN ('DELETE', 'DROP'))
          ), REVS AS (
              SELECT
                     k.PROJECT_ID
                   , k.PART_NO
                   , k.SUPPLIER_ID
                   , k.REV_NO
                   , k.DEV_DEPT_CD
                   , MAX(k.OK_REV) OVER (PARTITION BY k.PROJECT_ID, k.PART_NO, k.SUPPLIER_ID) AS APPROVED_REV
                   , ROW_NUMBER() OVER (PARTITION BY k.PROJECT_ID, k.PART_NO, k.SUPPLIER_ID ORDER BY k.REV_NO DESC) AS RN
                FROM LNK k
          ), JUDGED AS (
              SELECT
                     v.PROJECT_ID
                   , v.PART_NO
                   , v.SUPPLIER_ID
                   , v.DEV_DEPT_CD
                   , v.REV_NO AS LAST_REV
                   , v.APPROVED_REV
                   , CASE
                          WHEN v.APPROVED_REV IS NULL THEN 'UNAPPROVED'
                          WHEN v.REV_NO = v.APPROVED_REV THEN 'APPROVED'
                          ELSE 'CHANGE'
                     END AS JUDGE
                FROM REVS v
               WHERE v.RN = 1
                 AND (:deptIds IS NULL OR CONCAT(',', :deptIds, ',') LIKE CONCAT('%,', v.DEV_DEPT_CD, ',%'))
          ), RISK_LAST AS (
              SELECT
                     r.PART_NO
                   , r.SUPPLIER_ID
                   , s.STEP_ID
                   , s.STATUS_CD
                   , ROW_NUMBER() OVER (PARTITION BY r.PART_NO, r.SUPPLIER_ID ORDER BY r.REV_NO DESC, s.STEP_ID DESC) AS RN
                FROM PART_REV r
                   , PART_STEP s
               WHERE s.PART_ID = r.PART_ID
                 AND s.STEP_CD = 'RISK'
          ), RISK AS (
              SELECT
                     x.PART_NO
                   , x.SUPPLIER_ID
                   , CASE WHEN x.STATUS_CD = 'COMPLETED' THEN COALESCE(g.FINAL_GRADE_CD, g.GRADE_CD) END AS GRADE
                FROM RISK_LAST x
            LEFT JOIN RISK_GRADE g
              ON x.STEP_ID = g.STEP_ID
               WHERE x.RN = 1
          ), DETAIL AS (
              SELECT
                     p.CORP_CD
                   , j.DEV_DEPT_CD
                   , p.PROJECT_ID
                   , p.PROJECT_NAME
                   , p.P2_DAY
                   , p.SOP_DAY
                   , p.P2_IN
                   , p.SOP_IN
                   , j.PART_NO
                   , j.SUPPLIER_ID
                   , j.LAST_REV
                   , j.APPROVED_REV
                   , j.JUDGE
                   , COALESCE(r.GRADE, 'None') AS RISK_GRADE
                FROM JUDGED j
            JOIN PRJ p
              ON p.PROJECT_ID = j.PROJECT_ID
            LEFT JOIN RISK r
              ON j.PART_NO = r.PART_NO
                   AND j.SUPPLIER_ID = r.SUPPLIER_ID
               WHERE 1 = 1
          )
          SELECT
                 COUNT(*) AS TOTAL_CNT
               , SUM(CASE WHEN d.JUDGE = 'APPROVED' THEN 1 ELSE 0 END) AS APPROVED_CNT
               , SUM(CASE WHEN d.JUDGE = 'CHANGE' THEN 1 ELSE 0 END) AS CHANGE_CNT
               , SUM(CASE WHEN d.JUDGE = 'UNAPPROVED' THEN 1 ELSE 0 END) AS UNAPPROVED_CNT
               , ROUND(100.0 * SUM(CASE WHEN d.JUDGE = 'APPROVED' THEN 1 ELSE 0 END) / NULLIF(COUNT(*), 0), 1) AS APPROVED_PCT
               , CASE WHEN COUNT(*) - SUM(CASE WHEN d.JUDGE IN ('APPROVED', 'CHANGE') THEN 1 ELSE 0 END)
                           = SUM(CASE WHEN d.JUDGE = 'UNAPPROVED' THEN 1 ELSE 0 END) THEN 'Y' ELSE 'N' END AS CHECK_OK
            FROM DETAIL d
           WHERE (COALESCE(:basis, 'ALL') = 'ALL' OR (:basis = 'P2' AND d.P2_IN = 1) OR (:basis = 'SOP' AND d.SOP_IN = 1))"""),
      Map.entry("법인별 쌓은 막대 (승인 % 아래 · 설계변경 % 위)",
          """
          -- [기준]
          -- 1. 대상 프로젝트: 고객 일정(SCHEDULE_TYPE = 'CUSTOMER')의 최신 행(LAST_YN = 1) 중 P2 · SOP 계획 시각(PLAN_TS, UTC 저장)을
          --    사용자 시간대로 바꾼 'YYYY-MM' 이 :fromYm ~ :toYm(비우면 이번 달) 안에 드는 프로젝트. 둘 다 들어도 한 번만.
          -- 2. 대상 부품: PROJECT_PART.ACTIVE_YN = 1(공용품은 Active 링크만), LINK_STATUS 가 DELETE · DROP 인 것만 뺌(NULL 은 넣음).
          --    품번 + 협력사가 한 부품. 리비전이 여럿이어도 1건. 담당 부서는 그 부품 마지막 리비전의 DEV_DEPT_CD.
          -- 3. 판정: 승인 리비전 = 이 프로젝트에 연결된 리비전 중 PPAP 단계가 COMPLETED 인 가장 높은 REV_NO(숫자 비교).
          --    승인 = 마지막 리비전이 승인 리비전 / 설계변경 = 승인 뒤 더 높은 리비전이 들어옴 / 미승인 = 승인 리비전 없음.
          -- 4. 위험 등급: 같은 품번 + 협력사(프로젝트 무관)의 RISK 단계 중 REV_NO 가 가장 높은 1건이 COMPLETED 일 때만
          --    COALESCE(FINAL_GRADE_CD, GRADE_CD). 아니면 'None'.
          -- 5. 막대: 아래 = 승인 ÷ 법인 Total, 위 = 설계변경(미승인) ÷ 법인 Total, 막대 위 숫자 = (승인 + 설계변경) ÷ 법인 Total.
          WITH MS AS (
              SELECT
                     m.PROJECT_ID
                   , m.MILESTONE_CD
                   , DATE_FORMAT(CONVERT_TZ(m.PLAN_TS, '+00:00', COALESCE(:tzOffset, '+09:00')), '%Y-%m-%d') AS PLAN_DAY
                FROM PROJECT_MILESTONE m
               WHERE m.SCHEDULE_TYPE = 'CUSTOMER'
                 AND m.LAST_YN = 1
                 AND m.MILESTONE_CD IN ('P2', 'SOP')
          ), PRJ AS (
              SELECT
                     p.PROJECT_ID
                   , p.PROJECT_NAME
                   , p.CORP_CD
                   , MAX(CASE WHEN s.MILESTONE_CD = 'P2' THEN s.PLAN_DAY END) AS P2_DAY
                   , MAX(CASE WHEN s.MILESTONE_CD = 'SOP' THEN s.PLAN_DAY END) AS SOP_DAY
                   , MAX(CASE WHEN s.MILESTONE_CD = 'P2' AND SUBSTR(s.PLAN_DAY, 1, 7) BETWEEN COALESCE(:fromYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')) AND COALESCE(:toYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')) THEN 1 ELSE 0 END) AS P2_IN
                   , MAX(CASE WHEN s.MILESTONE_CD = 'SOP' AND SUBSTR(s.PLAN_DAY, 1, 7) BETWEEN COALESCE(:fromYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')) AND COALESCE(:toYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')) THEN 1 ELSE 0 END) AS SOP_IN
                FROM PROJECT p
                   , MS s
               WHERE s.PROJECT_ID = p.PROJECT_ID
                 AND (:corpCd IS NULL OR p.CORP_CD = :corpCd)
                 AND (:productLineId IS NULL OR p.PRODUCT_LINE_ID = :productLineId)
               GROUP BY
                     p.PROJECT_ID
                   , p.PROJECT_NAME
                   , p.CORP_CD
              HAVING MAX(CASE WHEN SUBSTR(s.PLAN_DAY, 1, 7) BETWEEN COALESCE(:fromYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')) AND COALESCE(:toYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')) THEN 1 ELSE 0 END) = 1
          ), LNK AS (
              SELECT
                     l.PROJECT_ID
                   , r.PART_NO
                   , r.SUPPLIER_ID
                   , r.REV_NO
                   , r.DEV_DEPT_CD
                   , CASE WHEN EXISTS (SELECT 1
                                         FROM PART_STEP s
                                        WHERE s.PART_ID = r.PART_ID
                                          AND s.STEP_CD = 'PPAP'
                                          AND s.STATUS_CD = 'COMPLETED') THEN r.REV_NO END AS OK_REV
                FROM PRJ p
                   , PROJECT_PART l
                   , PART_REV r
               WHERE l.PROJECT_ID = p.PROJECT_ID
                 AND r.PART_ID = l.PART_ID
                 AND l.ACTIVE_YN = 1
                 AND (l.LINK_STATUS IS NULL OR l.LINK_STATUS NOT IN ('DELETE', 'DROP'))
          ), REVS AS (
              SELECT
                     k.PROJECT_ID
                   , k.PART_NO
                   , k.SUPPLIER_ID
                   , k.REV_NO
                   , k.DEV_DEPT_CD
                   , MAX(k.OK_REV) OVER (PARTITION BY k.PROJECT_ID, k.PART_NO, k.SUPPLIER_ID) AS APPROVED_REV
                   , ROW_NUMBER() OVER (PARTITION BY k.PROJECT_ID, k.PART_NO, k.SUPPLIER_ID ORDER BY k.REV_NO DESC) AS RN
                FROM LNK k
          ), JUDGED AS (
              SELECT
                     v.PROJECT_ID
                   , v.PART_NO
                   , v.SUPPLIER_ID
                   , v.DEV_DEPT_CD
                   , v.REV_NO AS LAST_REV
                   , v.APPROVED_REV
                   , CASE
                          WHEN v.APPROVED_REV IS NULL THEN 'UNAPPROVED'
                          WHEN v.REV_NO = v.APPROVED_REV THEN 'APPROVED'
                          ELSE 'CHANGE'
                     END AS JUDGE
                FROM REVS v
               WHERE v.RN = 1
                 AND (:deptIds IS NULL OR CONCAT(',', :deptIds, ',') LIKE CONCAT('%,', v.DEV_DEPT_CD, ',%'))
          ), RISK_LAST AS (
              SELECT
                     r.PART_NO
                   , r.SUPPLIER_ID
                   , s.STEP_ID
                   , s.STATUS_CD
                   , ROW_NUMBER() OVER (PARTITION BY r.PART_NO, r.SUPPLIER_ID ORDER BY r.REV_NO DESC, s.STEP_ID DESC) AS RN
                FROM PART_REV r
                   , PART_STEP s
               WHERE s.PART_ID = r.PART_ID
                 AND s.STEP_CD = 'RISK'
          ), RISK AS (
              SELECT
                     x.PART_NO
                   , x.SUPPLIER_ID
                   , CASE WHEN x.STATUS_CD = 'COMPLETED' THEN COALESCE(g.FINAL_GRADE_CD, g.GRADE_CD) END AS GRADE
                FROM RISK_LAST x
            LEFT JOIN RISK_GRADE g
              ON x.STEP_ID = g.STEP_ID
               WHERE x.RN = 1
          ), DETAIL AS (
              SELECT
                     p.CORP_CD
                   , j.DEV_DEPT_CD
                   , p.PROJECT_ID
                   , p.PROJECT_NAME
                   , p.P2_DAY
                   , p.SOP_DAY
                   , p.P2_IN
                   , p.SOP_IN
                   , j.PART_NO
                   , j.SUPPLIER_ID
                   , j.LAST_REV
                   , j.APPROVED_REV
                   , j.JUDGE
                   , COALESCE(r.GRADE, 'None') AS RISK_GRADE
                FROM JUDGED j
            JOIN PRJ p
              ON p.PROJECT_ID = j.PROJECT_ID
            LEFT JOIN RISK r
              ON j.PART_NO = r.PART_NO
                   AND j.SUPPLIER_ID = r.SUPPLIER_ID
               WHERE 1 = 1
          )
          SELECT
                 d.CORP_CD
               , COUNT(*) AS TOTAL_CNT
               , SUM(CASE WHEN d.JUDGE = 'APPROVED' THEN 1 ELSE 0 END) AS APPROVED_CNT
               , SUM(CASE WHEN d.JUDGE = 'CHANGE' THEN 1 ELSE 0 END) AS CHANGE_CNT
               , ROUND(100.0 * SUM(CASE WHEN d.JUDGE = 'APPROVED' THEN 1 ELSE 0 END) / COUNT(*), 1) AS BAR_LOW_PCT
               , ROUND(100.0 * SUM(CASE WHEN d.JUDGE = 'CHANGE' THEN 1 ELSE 0 END) / COUNT(*), 1) AS BAR_HIGH_PCT
               , ROUND(100.0 * SUM(CASE WHEN d.JUDGE IN ('APPROVED', 'CHANGE') THEN 1 ELSE 0 END) / COUNT(*), 1) AS BAR_TOP_LABEL_PCT
            FROM DETAIL d
           WHERE (COALESCE(:basis, 'ALL') = 'ALL' OR (:basis = 'P2' AND d.P2_IN = 1) OR (:basis = 'SOP' AND d.SOP_IN = 1))
           GROUP BY
                 d.CORP_CD
           ORDER BY
                 d.CORP_CD"""),
      Map.entry("점검: 리비전마다 담당 부서가 다른 부품",
          """
          -- [기준]
          -- 1. 대상 프로젝트: 고객 일정(SCHEDULE_TYPE = 'CUSTOMER')의 최신 행(LAST_YN = 1) 중 P2 · SOP 계획 시각(PLAN_TS, UTC 저장)을
          --    사용자 시간대로 바꾼 'YYYY-MM' 이 :fromYm ~ :toYm(비우면 이번 달) 안에 드는 프로젝트. 둘 다 들어도 한 번만.
          -- 2. 대상 부품: PROJECT_PART.ACTIVE_YN = 1(공용품은 Active 링크만), LINK_STATUS 가 DELETE · DROP 인 것만 뺌(NULL 은 넣음).
          --    품번 + 협력사가 한 부품. 리비전이 여럿이어도 1건. 담당 부서는 그 부품 마지막 리비전의 DEV_DEPT_CD.
          SELECT
                 r.PART_NO
               , r.SUPPLIER_ID
               , r.REV_NO
               , r.DEV_DEPT_CD
               , CASE WHEN r.REV_NO = MAX(r.REV_NO) OVER (PARTITION BY r.PART_NO, r.SUPPLIER_ID) THEN 'Y' ELSE 'N' END AS USED_FOR_SUMMARY
            FROM PART_REV r
           WHERE (r.PART_NO, r.SUPPLIER_ID) IN (SELECT
                                                       x.PART_NO
                                                     , x.SUPPLIER_ID
                                                  FROM PART_REV x
                                                 GROUP BY
                                                       x.PART_NO
                                                     , x.SUPPLIER_ID
                                                HAVING COUNT(DISTINCT x.DEV_DEPT_CD) > 1)
           ORDER BY
                 r.PART_NO
               , r.SUPPLIER_ID
               , r.REV_NO"""),
      Map.entry("수주 줄 판정 상세 (팝업)",
          """
          -- [기준]
          -- 1. 대상: 취소(LINE_STATUS = 'CANCEL') 아닌 수주 줄 중 마지막 납기(SO_PROMISE 의 CHG_SEQ 가 가장 큰 PROMISE_DT)가
          --    :fromDt ~ :toDt 안인 것. 한 줄 = 수주번호 + 줄번호.
          -- 2. 완납일: 출하를 날짜순으로 쌓아 주문 수량에 처음 닿은 날(분할 출하 · 초과 출하 모두 인정). 못 닿으면 미완납.
          -- 3. 판정(기준일 :baseDt): 정시 = 완납일 <= 마지막 납기 / 지연 = 완납일 > 마지막 납기 /
          --    미납 지연 = 미완납이고 납기 < 기준일 / 진행 = 미완납이고 납기 >= 기준일(준수율 분모에서 뺌).
          -- 4. 준수율 = 정시 ÷ (정시 + 지연 + 미납 지연). 첫 납기 준수율은 같은 식을 첫 납기(CHG_SEQ 가장 작은 것)로 계산.
          -- 5. 지연 일수 = 완납일(미완납은 기준일) − 마지막 납기.
          WITH PROM AS (
              SELECT
                     p.SO_NO
                   , p.LINE_NO
                   , p.PROMISE_DT
                   , ROW_NUMBER() OVER (PARTITION BY p.SO_NO, p.LINE_NO ORDER BY p.CHG_SEQ DESC) AS RN_LAST
                   , ROW_NUMBER() OVER (PARTITION BY p.SO_NO, p.LINE_NO ORDER BY p.CHG_SEQ) AS RN_FIRST
                   , COUNT(*) OVER (PARTITION BY p.SO_NO, p.LINE_NO) AS CHG_CNT
                FROM SO_PROMISE p
          ), SOL AS (
              SELECT
                     l.SO_NO
                   , l.LINE_NO
                   , l.PLANT_CD
                   , l.CUST_ID
                   , l.ITEM_NO
                   , l.ORDER_QTY
                   , MAX(CASE WHEN p.RN_LAST = 1 THEN p.PROMISE_DT END) AS LAST_PROMISE_DT
                   , MAX(CASE WHEN p.RN_FIRST = 1 THEN p.PROMISE_DT END) AS FIRST_PROMISE_DT
                   , MAX(p.CHG_CNT) AS CHG_CNT
                FROM SO_LINE l
                   , PROM p
               WHERE p.SO_NO = l.SO_NO
                 AND p.LINE_NO = l.LINE_NO
                 AND l.LINE_STATUS <> 'CANCEL'
               GROUP BY
                     l.SO_NO
                   , l.LINE_NO
                   , l.PLANT_CD
                   , l.CUST_ID
                   , l.ITEM_NO
                   , l.ORDER_QTY
          ), CUM AS (
              SELECT
                     s.SO_NO
                   , s.LINE_NO
                   , s.SHIP_DT
                   , SUM(s.SHIP_QTY) OVER (PARTITION BY s.SO_NO, s.LINE_NO ORDER BY s.SHIP_DT, s.SHIP_QTY ROWS UNBOUNDED PRECEDING) AS CUM_QTY
                FROM SO_SHIP s
          ), SHIPPED AS (
              SELECT
                     c.SO_NO
                   , c.LINE_NO
                   , MAX(c.CUM_QTY) AS SHIP_QTY
                   , MIN(CASE WHEN c.CUM_QTY >= l.ORDER_QTY THEN c.SHIP_DT END) AS FULL_DT
                FROM CUM c
                   , SO_LINE l
               WHERE l.SO_NO = c.SO_NO
                 AND l.LINE_NO = c.LINE_NO
               GROUP BY
                     c.SO_NO
                   , c.LINE_NO
          ), DETAIL AS (
              SELECT
                     l.PLANT_CD
                   , l.CUST_ID
                   , l.SO_NO
                   , l.LINE_NO
                   , l.ITEM_NO
                   , l.ORDER_QTY
                   , COALESCE(s.SHIP_QTY, 0) AS SHIP_QTY
                   , l.FIRST_PROMISE_DT
                   , l.LAST_PROMISE_DT
                   , l.CHG_CNT
                   , s.FULL_DT
                   , CASE
                          WHEN s.FULL_DT IS NOT NULL AND s.FULL_DT <= l.LAST_PROMISE_DT THEN 'ON_TIME'
                          WHEN s.FULL_DT IS NOT NULL THEN 'LATE'
                          WHEN l.LAST_PROMISE_DT < STR_TO_DATE(:baseDt, '%Y-%m-%d') THEN 'OVERDUE'
                          ELSE 'OPEN'
                     END AS JUDGE
                   , CASE
                          WHEN s.FULL_DT IS NOT NULL AND s.FULL_DT <= l.FIRST_PROMISE_DT THEN 'ON_TIME'
                          WHEN s.FULL_DT IS NOT NULL OR l.FIRST_PROMISE_DT < STR_TO_DATE(:baseDt, '%Y-%m-%d') THEN 'MISS'
                          ELSE 'OPEN'
                     END AS FIRST_JUDGE
                   , DATEDIFF(COALESCE(s.FULL_DT, STR_TO_DATE(:baseDt, '%Y-%m-%d')), l.LAST_PROMISE_DT) AS LATE_DAYS
                FROM SOL l
            LEFT JOIN SHIPPED s
              ON l.SO_NO = s.SO_NO
                   AND l.LINE_NO = s.LINE_NO
               WHERE l.LAST_PROMISE_DT BETWEEN STR_TO_DATE(:fromDt, '%Y-%m-%d') AND STR_TO_DATE(:toDt, '%Y-%m-%d')
                 AND (:plantCd IS NULL OR l.PLANT_CD = :plantCd)
          )
          SELECT
                 d.PLANT_CD
               , d.CUST_ID
               , d.SO_NO
               , d.LINE_NO
               , d.ITEM_NO
               , d.ORDER_QTY
               , d.SHIP_QTY
               , d.FIRST_PROMISE_DT
               , d.LAST_PROMISE_DT
               , d.CHG_CNT
               , d.FULL_DT
               , d.JUDGE
               , d.LATE_DAYS
            FROM DETAIL d
           WHERE (:judge IS NULL OR d.JUDGE = :judge)
             AND (:custId IS NULL OR d.CUST_ID = :custId)
           ORDER BY
                 d.PLANT_CD
               , d.CUST_ID
               , d.SO_NO
               , d.LINE_NO"""),
      Map.entry("공장 · 고객별 요약 (+ 합계 줄)",
          """
          -- [기준]
          -- 1. 대상: 취소(LINE_STATUS = 'CANCEL') 아닌 수주 줄 중 마지막 납기(SO_PROMISE 의 CHG_SEQ 가 가장 큰 PROMISE_DT)가
          --    :fromDt ~ :toDt 안인 것. 한 줄 = 수주번호 + 줄번호.
          -- 2. 완납일: 출하를 날짜순으로 쌓아 주문 수량에 처음 닿은 날(분할 출하 · 초과 출하 모두 인정). 못 닿으면 미완납.
          -- 3. 판정(기준일 :baseDt): 정시 = 완납일 <= 마지막 납기 / 지연 = 완납일 > 마지막 납기 /
          --    미납 지연 = 미완납이고 납기 < 기준일 / 진행 = 미완납이고 납기 >= 기준일(준수율 분모에서 뺌).
          -- 4. 준수율 = 정시 ÷ (정시 + 지연 + 미납 지연). 첫 납기 준수율은 같은 식을 첫 납기(CHG_SEQ 가장 작은 것)로 계산.
          -- 5. 지연 일수 = 완납일(미완납은 기준일) − 마지막 납기.
          WITH PROM AS (
              SELECT
                     p.SO_NO
                   , p.LINE_NO
                   , p.PROMISE_DT
                   , ROW_NUMBER() OVER (PARTITION BY p.SO_NO, p.LINE_NO ORDER BY p.CHG_SEQ DESC) AS RN_LAST
                   , ROW_NUMBER() OVER (PARTITION BY p.SO_NO, p.LINE_NO ORDER BY p.CHG_SEQ) AS RN_FIRST
                   , COUNT(*) OVER (PARTITION BY p.SO_NO, p.LINE_NO) AS CHG_CNT
                FROM SO_PROMISE p
          ), SOL AS (
              SELECT
                     l.SO_NO
                   , l.LINE_NO
                   , l.PLANT_CD
                   , l.CUST_ID
                   , l.ITEM_NO
                   , l.ORDER_QTY
                   , MAX(CASE WHEN p.RN_LAST = 1 THEN p.PROMISE_DT END) AS LAST_PROMISE_DT
                   , MAX(CASE WHEN p.RN_FIRST = 1 THEN p.PROMISE_DT END) AS FIRST_PROMISE_DT
                   , MAX(p.CHG_CNT) AS CHG_CNT
                FROM SO_LINE l
                   , PROM p
               WHERE p.SO_NO = l.SO_NO
                 AND p.LINE_NO = l.LINE_NO
                 AND l.LINE_STATUS <> 'CANCEL'
               GROUP BY
                     l.SO_NO
                   , l.LINE_NO
                   , l.PLANT_CD
                   , l.CUST_ID
                   , l.ITEM_NO
                   , l.ORDER_QTY
          ), CUM AS (
              SELECT
                     s.SO_NO
                   , s.LINE_NO
                   , s.SHIP_DT
                   , SUM(s.SHIP_QTY) OVER (PARTITION BY s.SO_NO, s.LINE_NO ORDER BY s.SHIP_DT, s.SHIP_QTY ROWS UNBOUNDED PRECEDING) AS CUM_QTY
                FROM SO_SHIP s
          ), SHIPPED AS (
              SELECT
                     c.SO_NO
                   , c.LINE_NO
                   , MAX(c.CUM_QTY) AS SHIP_QTY
                   , MIN(CASE WHEN c.CUM_QTY >= l.ORDER_QTY THEN c.SHIP_DT END) AS FULL_DT
                FROM CUM c
                   , SO_LINE l
               WHERE l.SO_NO = c.SO_NO
                 AND l.LINE_NO = c.LINE_NO
               GROUP BY
                     c.SO_NO
                   , c.LINE_NO
          ), DETAIL AS (
              SELECT
                     l.PLANT_CD
                   , l.CUST_ID
                   , l.SO_NO
                   , l.LINE_NO
                   , l.ITEM_NO
                   , l.ORDER_QTY
                   , COALESCE(s.SHIP_QTY, 0) AS SHIP_QTY
                   , l.FIRST_PROMISE_DT
                   , l.LAST_PROMISE_DT
                   , l.CHG_CNT
                   , s.FULL_DT
                   , CASE
                          WHEN s.FULL_DT IS NOT NULL AND s.FULL_DT <= l.LAST_PROMISE_DT THEN 'ON_TIME'
                          WHEN s.FULL_DT IS NOT NULL THEN 'LATE'
                          WHEN l.LAST_PROMISE_DT < STR_TO_DATE(:baseDt, '%Y-%m-%d') THEN 'OVERDUE'
                          ELSE 'OPEN'
                     END AS JUDGE
                   , CASE
                          WHEN s.FULL_DT IS NOT NULL AND s.FULL_DT <= l.FIRST_PROMISE_DT THEN 'ON_TIME'
                          WHEN s.FULL_DT IS NOT NULL OR l.FIRST_PROMISE_DT < STR_TO_DATE(:baseDt, '%Y-%m-%d') THEN 'MISS'
                          ELSE 'OPEN'
                     END AS FIRST_JUDGE
                   , DATEDIFF(COALESCE(s.FULL_DT, STR_TO_DATE(:baseDt, '%Y-%m-%d')), l.LAST_PROMISE_DT) AS LATE_DAYS
                FROM SOL l
            LEFT JOIN SHIPPED s
              ON l.SO_NO = s.SO_NO
                   AND l.LINE_NO = s.LINE_NO
               WHERE l.LAST_PROMISE_DT BETWEEN STR_TO_DATE(:fromDt, '%Y-%m-%d') AND STR_TO_DATE(:toDt, '%Y-%m-%d')
                 AND (:plantCd IS NULL OR l.PLANT_CD = :plantCd)
          )
          SELECT
                 'ROW' AS ROW_KIND
               , d.PLANT_CD
               , d.CUST_ID
               , COUNT(*) AS LINE_CNT
               , SUM(CASE WHEN d.JUDGE = 'ON_TIME' THEN 1 ELSE 0 END) AS ON_TIME_CNT
               , SUM(CASE WHEN d.JUDGE = 'LATE' THEN 1 ELSE 0 END) AS LATE_CNT
               , SUM(CASE WHEN d.JUDGE = 'OVERDUE' THEN 1 ELSE 0 END) AS OVERDUE_CNT
               , SUM(CASE WHEN d.JUDGE = 'OPEN' THEN 1 ELSE 0 END) AS OPEN_CNT
               , ROUND(100.0 * SUM(CASE WHEN d.JUDGE = 'ON_TIME' THEN 1 ELSE 0 END) / NULLIF(SUM(CASE WHEN d.JUDGE <> 'OPEN' THEN 1 ELSE 0 END), 0), 1) AS OTD_PCT
               , ROUND(100.0 * SUM(CASE WHEN d.FIRST_JUDGE = 'ON_TIME' THEN 1 ELSE 0 END) / NULLIF(SUM(CASE WHEN d.FIRST_JUDGE <> 'OPEN' THEN 1 ELSE 0 END), 0), 1) AS FIRST_OTD_PCT
            FROM DETAIL d
           GROUP BY
                 d.PLANT_CD
               , d.CUST_ID
           UNION ALL
          SELECT
                 'SUM'
               , NULL
               , NULL
               , COUNT(*) AS LINE_CNT
               , SUM(CASE WHEN d.JUDGE = 'ON_TIME' THEN 1 ELSE 0 END) AS ON_TIME_CNT
               , SUM(CASE WHEN d.JUDGE = 'LATE' THEN 1 ELSE 0 END) AS LATE_CNT
               , SUM(CASE WHEN d.JUDGE = 'OVERDUE' THEN 1 ELSE 0 END) AS OVERDUE_CNT
               , SUM(CASE WHEN d.JUDGE = 'OPEN' THEN 1 ELSE 0 END) AS OPEN_CNT
               , ROUND(100.0 * SUM(CASE WHEN d.JUDGE = 'ON_TIME' THEN 1 ELSE 0 END) / NULLIF(SUM(CASE WHEN d.JUDGE <> 'OPEN' THEN 1 ELSE 0 END), 0), 1) AS OTD_PCT
               , ROUND(100.0 * SUM(CASE WHEN d.FIRST_JUDGE = 'ON_TIME' THEN 1 ELSE 0 END) / NULLIF(SUM(CASE WHEN d.FIRST_JUDGE <> 'OPEN' THEN 1 ELSE 0 END), 0), 1) AS FIRST_OTD_PCT
            FROM DETAIL d
          HAVING COUNT(*) > 0
           ORDER BY
                 1 DESC
               , 2
               , 3"""),
      Map.entry("공장별 납기 준수율 막대 (마지막 납기 · 첫 납기)",
          """
          -- [기준]
          -- 1. 대상: 취소(LINE_STATUS = 'CANCEL') 아닌 수주 줄 중 마지막 납기(SO_PROMISE 의 CHG_SEQ 가 가장 큰 PROMISE_DT)가
          --    :fromDt ~ :toDt 안인 것. 한 줄 = 수주번호 + 줄번호.
          -- 2. 완납일: 출하를 날짜순으로 쌓아 주문 수량에 처음 닿은 날(분할 출하 · 초과 출하 모두 인정). 못 닿으면 미완납.
          -- 3. 판정(기준일 :baseDt): 정시 = 완납일 <= 마지막 납기 / 지연 = 완납일 > 마지막 납기 /
          --    미납 지연 = 미완납이고 납기 < 기준일 / 진행 = 미완납이고 납기 >= 기준일(준수율 분모에서 뺌).
          -- 4. 준수율 = 정시 ÷ (정시 + 지연 + 미납 지연). 첫 납기 준수율은 같은 식을 첫 납기(CHG_SEQ 가장 작은 것)로 계산.
          -- 5. 지연 일수 = 완납일(미완납은 기준일) − 마지막 납기.
          WITH PROM AS (
              SELECT
                     p.SO_NO
                   , p.LINE_NO
                   , p.PROMISE_DT
                   , ROW_NUMBER() OVER (PARTITION BY p.SO_NO, p.LINE_NO ORDER BY p.CHG_SEQ DESC) AS RN_LAST
                   , ROW_NUMBER() OVER (PARTITION BY p.SO_NO, p.LINE_NO ORDER BY p.CHG_SEQ) AS RN_FIRST
                   , COUNT(*) OVER (PARTITION BY p.SO_NO, p.LINE_NO) AS CHG_CNT
                FROM SO_PROMISE p
          ), SOL AS (
              SELECT
                     l.SO_NO
                   , l.LINE_NO
                   , l.PLANT_CD
                   , l.CUST_ID
                   , l.ITEM_NO
                   , l.ORDER_QTY
                   , MAX(CASE WHEN p.RN_LAST = 1 THEN p.PROMISE_DT END) AS LAST_PROMISE_DT
                   , MAX(CASE WHEN p.RN_FIRST = 1 THEN p.PROMISE_DT END) AS FIRST_PROMISE_DT
                   , MAX(p.CHG_CNT) AS CHG_CNT
                FROM SO_LINE l
                   , PROM p
               WHERE p.SO_NO = l.SO_NO
                 AND p.LINE_NO = l.LINE_NO
                 AND l.LINE_STATUS <> 'CANCEL'
               GROUP BY
                     l.SO_NO
                   , l.LINE_NO
                   , l.PLANT_CD
                   , l.CUST_ID
                   , l.ITEM_NO
                   , l.ORDER_QTY
          ), CUM AS (
              SELECT
                     s.SO_NO
                   , s.LINE_NO
                   , s.SHIP_DT
                   , SUM(s.SHIP_QTY) OVER (PARTITION BY s.SO_NO, s.LINE_NO ORDER BY s.SHIP_DT, s.SHIP_QTY ROWS UNBOUNDED PRECEDING) AS CUM_QTY
                FROM SO_SHIP s
          ), SHIPPED AS (
              SELECT
                     c.SO_NO
                   , c.LINE_NO
                   , MAX(c.CUM_QTY) AS SHIP_QTY
                   , MIN(CASE WHEN c.CUM_QTY >= l.ORDER_QTY THEN c.SHIP_DT END) AS FULL_DT
                FROM CUM c
                   , SO_LINE l
               WHERE l.SO_NO = c.SO_NO
                 AND l.LINE_NO = c.LINE_NO
               GROUP BY
                     c.SO_NO
                   , c.LINE_NO
          ), DETAIL AS (
              SELECT
                     l.PLANT_CD
                   , l.CUST_ID
                   , l.SO_NO
                   , l.LINE_NO
                   , l.ITEM_NO
                   , l.ORDER_QTY
                   , COALESCE(s.SHIP_QTY, 0) AS SHIP_QTY
                   , l.FIRST_PROMISE_DT
                   , l.LAST_PROMISE_DT
                   , l.CHG_CNT
                   , s.FULL_DT
                   , CASE
                          WHEN s.FULL_DT IS NOT NULL AND s.FULL_DT <= l.LAST_PROMISE_DT THEN 'ON_TIME'
                          WHEN s.FULL_DT IS NOT NULL THEN 'LATE'
                          WHEN l.LAST_PROMISE_DT < STR_TO_DATE(:baseDt, '%Y-%m-%d') THEN 'OVERDUE'
                          ELSE 'OPEN'
                     END AS JUDGE
                   , CASE
                          WHEN s.FULL_DT IS NOT NULL AND s.FULL_DT <= l.FIRST_PROMISE_DT THEN 'ON_TIME'
                          WHEN s.FULL_DT IS NOT NULL OR l.FIRST_PROMISE_DT < STR_TO_DATE(:baseDt, '%Y-%m-%d') THEN 'MISS'
                          ELSE 'OPEN'
                     END AS FIRST_JUDGE
                   , DATEDIFF(COALESCE(s.FULL_DT, STR_TO_DATE(:baseDt, '%Y-%m-%d')), l.LAST_PROMISE_DT) AS LATE_DAYS
                FROM SOL l
            LEFT JOIN SHIPPED s
              ON l.SO_NO = s.SO_NO
                   AND l.LINE_NO = s.LINE_NO
               WHERE l.LAST_PROMISE_DT BETWEEN STR_TO_DATE(:fromDt, '%Y-%m-%d') AND STR_TO_DATE(:toDt, '%Y-%m-%d')
                 AND (:plantCd IS NULL OR l.PLANT_CD = :plantCd)
          )
          SELECT
                 d.PLANT_CD
               , COUNT(*) AS LINE_CNT
               , SUM(CASE WHEN d.JUDGE = 'ON_TIME' THEN 1 ELSE 0 END) AS ON_TIME_CNT
               , SUM(CASE WHEN d.JUDGE = 'LATE' THEN 1 ELSE 0 END) AS LATE_CNT
               , SUM(CASE WHEN d.JUDGE = 'OVERDUE' THEN 1 ELSE 0 END) AS OVERDUE_CNT
               , SUM(CASE WHEN d.JUDGE = 'OPEN' THEN 1 ELSE 0 END) AS OPEN_CNT
               , ROUND(100.0 * SUM(CASE WHEN d.JUDGE = 'ON_TIME' THEN 1 ELSE 0 END) / NULLIF(SUM(CASE WHEN d.JUDGE <> 'OPEN' THEN 1 ELSE 0 END), 0), 1) AS OTD_PCT
               , ROUND(100.0 * SUM(CASE WHEN d.FIRST_JUDGE = 'ON_TIME' THEN 1 ELSE 0 END) / NULLIF(SUM(CASE WHEN d.FIRST_JUDGE <> 'OPEN' THEN 1 ELSE 0 END), 0), 1) AS FIRST_OTD_PCT
               , ROUND(100.0 * SUM(CASE WHEN d.JUDGE = 'ON_TIME' THEN 1 ELSE 0 END) / NULLIF(SUM(CASE WHEN d.JUDGE <> 'OPEN' THEN 1 ELSE 0 END), 0), 1) - ROUND(100.0 * SUM(CASE WHEN d.FIRST_JUDGE = 'ON_TIME' THEN 1 ELSE 0 END) / NULLIF(SUM(CASE WHEN d.FIRST_JUDGE <> 'OPEN' THEN 1 ELSE 0 END), 0), 1) AS GAP_PCT
            FROM DETAIL d
           GROUP BY
                 d.PLANT_CD
           ORDER BY
                 d.PLANT_CD"""),
      Map.entry("지연 일수 구간 가로표 (공장 × 1~3 · 4~7 · 8~14 · 15일 넘음)",
          """
          -- [기준]
          -- 1. 대상: 취소(LINE_STATUS = 'CANCEL') 아닌 수주 줄 중 마지막 납기(SO_PROMISE 의 CHG_SEQ 가 가장 큰 PROMISE_DT)가
          --    :fromDt ~ :toDt 안인 것. 한 줄 = 수주번호 + 줄번호.
          -- 2. 완납일: 출하를 날짜순으로 쌓아 주문 수량에 처음 닿은 날(분할 출하 · 초과 출하 모두 인정). 못 닿으면 미완납.
          -- 3. 판정(기준일 :baseDt): 정시 = 완납일 <= 마지막 납기 / 지연 = 완납일 > 마지막 납기 /
          --    미납 지연 = 미완납이고 납기 < 기준일 / 진행 = 미완납이고 납기 >= 기준일(준수율 분모에서 뺌).
          -- 4. 준수율 = 정시 ÷ (정시 + 지연 + 미납 지연). 첫 납기 준수율은 같은 식을 첫 납기(CHG_SEQ 가장 작은 것)로 계산.
          -- 5. 지연 일수 = 완납일(미완납은 기준일) − 마지막 납기.
          WITH PROM AS (
              SELECT
                     p.SO_NO
                   , p.LINE_NO
                   , p.PROMISE_DT
                   , ROW_NUMBER() OVER (PARTITION BY p.SO_NO, p.LINE_NO ORDER BY p.CHG_SEQ DESC) AS RN_LAST
                   , ROW_NUMBER() OVER (PARTITION BY p.SO_NO, p.LINE_NO ORDER BY p.CHG_SEQ) AS RN_FIRST
                   , COUNT(*) OVER (PARTITION BY p.SO_NO, p.LINE_NO) AS CHG_CNT
                FROM SO_PROMISE p
          ), SOL AS (
              SELECT
                     l.SO_NO
                   , l.LINE_NO
                   , l.PLANT_CD
                   , l.CUST_ID
                   , l.ITEM_NO
                   , l.ORDER_QTY
                   , MAX(CASE WHEN p.RN_LAST = 1 THEN p.PROMISE_DT END) AS LAST_PROMISE_DT
                   , MAX(CASE WHEN p.RN_FIRST = 1 THEN p.PROMISE_DT END) AS FIRST_PROMISE_DT
                   , MAX(p.CHG_CNT) AS CHG_CNT
                FROM SO_LINE l
                   , PROM p
               WHERE p.SO_NO = l.SO_NO
                 AND p.LINE_NO = l.LINE_NO
                 AND l.LINE_STATUS <> 'CANCEL'
               GROUP BY
                     l.SO_NO
                   , l.LINE_NO
                   , l.PLANT_CD
                   , l.CUST_ID
                   , l.ITEM_NO
                   , l.ORDER_QTY
          ), CUM AS (
              SELECT
                     s.SO_NO
                   , s.LINE_NO
                   , s.SHIP_DT
                   , SUM(s.SHIP_QTY) OVER (PARTITION BY s.SO_NO, s.LINE_NO ORDER BY s.SHIP_DT, s.SHIP_QTY ROWS UNBOUNDED PRECEDING) AS CUM_QTY
                FROM SO_SHIP s
          ), SHIPPED AS (
              SELECT
                     c.SO_NO
                   , c.LINE_NO
                   , MAX(c.CUM_QTY) AS SHIP_QTY
                   , MIN(CASE WHEN c.CUM_QTY >= l.ORDER_QTY THEN c.SHIP_DT END) AS FULL_DT
                FROM CUM c
                   , SO_LINE l
               WHERE l.SO_NO = c.SO_NO
                 AND l.LINE_NO = c.LINE_NO
               GROUP BY
                     c.SO_NO
                   , c.LINE_NO
          ), DETAIL AS (
              SELECT
                     l.PLANT_CD
                   , l.CUST_ID
                   , l.SO_NO
                   , l.LINE_NO
                   , l.ITEM_NO
                   , l.ORDER_QTY
                   , COALESCE(s.SHIP_QTY, 0) AS SHIP_QTY
                   , l.FIRST_PROMISE_DT
                   , l.LAST_PROMISE_DT
                   , l.CHG_CNT
                   , s.FULL_DT
                   , CASE
                          WHEN s.FULL_DT IS NOT NULL AND s.FULL_DT <= l.LAST_PROMISE_DT THEN 'ON_TIME'
                          WHEN s.FULL_DT IS NOT NULL THEN 'LATE'
                          WHEN l.LAST_PROMISE_DT < STR_TO_DATE(:baseDt, '%Y-%m-%d') THEN 'OVERDUE'
                          ELSE 'OPEN'
                     END AS JUDGE
                   , CASE
                          WHEN s.FULL_DT IS NOT NULL AND s.FULL_DT <= l.FIRST_PROMISE_DT THEN 'ON_TIME'
                          WHEN s.FULL_DT IS NOT NULL OR l.FIRST_PROMISE_DT < STR_TO_DATE(:baseDt, '%Y-%m-%d') THEN 'MISS'
                          ELSE 'OPEN'
                     END AS FIRST_JUDGE
                   , DATEDIFF(COALESCE(s.FULL_DT, STR_TO_DATE(:baseDt, '%Y-%m-%d')), l.LAST_PROMISE_DT) AS LATE_DAYS
                FROM SOL l
            LEFT JOIN SHIPPED s
              ON l.SO_NO = s.SO_NO
                   AND l.LINE_NO = s.LINE_NO
               WHERE l.LAST_PROMISE_DT BETWEEN STR_TO_DATE(:fromDt, '%Y-%m-%d') AND STR_TO_DATE(:toDt, '%Y-%m-%d')
                 AND (:plantCd IS NULL OR l.PLANT_CD = :plantCd)
          )
          SELECT
                 d.PLANT_CD
               , SUM(CASE WHEN d.LATE_DAYS BETWEEN 1 AND 3 THEN 1 ELSE 0 END) AS D01_03
               , SUM(CASE WHEN d.LATE_DAYS BETWEEN 4 AND 7 THEN 1 ELSE 0 END) AS D04_07
               , SUM(CASE WHEN d.LATE_DAYS BETWEEN 8 AND 14 THEN 1 ELSE 0 END) AS D08_14
               , SUM(CASE WHEN d.LATE_DAYS > 14 THEN 1 ELSE 0 END) AS D15_OVER
               , SUM(CASE WHEN d.JUDGE = 'OVERDUE' THEN 1 ELSE 0 END) AS OVERDUE_CNT
               , MAX(d.LATE_DAYS) AS MAX_LATE_DAYS
            FROM DETAIL d
           WHERE d.JUDGE IN ('LATE', 'OVERDUE')
           GROUP BY
                 d.PLANT_CD
           ORDER BY
                 d.PLANT_CD"""),
      Map.entry("점검: 주문보다 많이 출하 · 납기를 3번 넘게 바꾼 줄",
          """
          -- [기준]
          -- 1. 대상: 취소(LINE_STATUS = 'CANCEL') 아닌 수주 줄 중 마지막 납기(SO_PROMISE 의 CHG_SEQ 가 가장 큰 PROMISE_DT)가
          --    :fromDt ~ :toDt 안인 것. 한 줄 = 수주번호 + 줄번호.
          -- 2. 완납일: 출하를 날짜순으로 쌓아 주문 수량에 처음 닿은 날(분할 출하 · 초과 출하 모두 인정). 못 닿으면 미완납.
          -- 3. 판정(기준일 :baseDt): 정시 = 완납일 <= 마지막 납기 / 지연 = 완납일 > 마지막 납기 /
          --    미납 지연 = 미완납이고 납기 < 기준일 / 진행 = 미완납이고 납기 >= 기준일(준수율 분모에서 뺌).
          -- 4. 준수율 = 정시 ÷ (정시 + 지연 + 미납 지연). 첫 납기 준수율은 같은 식을 첫 납기(CHG_SEQ 가장 작은 것)로 계산.
          -- 5. 지연 일수 = 완납일(미완납은 기준일) − 마지막 납기.
          WITH PROM AS (
              SELECT
                     p.SO_NO
                   , p.LINE_NO
                   , p.PROMISE_DT
                   , ROW_NUMBER() OVER (PARTITION BY p.SO_NO, p.LINE_NO ORDER BY p.CHG_SEQ DESC) AS RN_LAST
                   , ROW_NUMBER() OVER (PARTITION BY p.SO_NO, p.LINE_NO ORDER BY p.CHG_SEQ) AS RN_FIRST
                   , COUNT(*) OVER (PARTITION BY p.SO_NO, p.LINE_NO) AS CHG_CNT
                FROM SO_PROMISE p
          ), SOL AS (
              SELECT
                     l.SO_NO
                   , l.LINE_NO
                   , l.PLANT_CD
                   , l.CUST_ID
                   , l.ITEM_NO
                   , l.ORDER_QTY
                   , MAX(CASE WHEN p.RN_LAST = 1 THEN p.PROMISE_DT END) AS LAST_PROMISE_DT
                   , MAX(CASE WHEN p.RN_FIRST = 1 THEN p.PROMISE_DT END) AS FIRST_PROMISE_DT
                   , MAX(p.CHG_CNT) AS CHG_CNT
                FROM SO_LINE l
                   , PROM p
               WHERE p.SO_NO = l.SO_NO
                 AND p.LINE_NO = l.LINE_NO
                 AND l.LINE_STATUS <> 'CANCEL'
               GROUP BY
                     l.SO_NO
                   , l.LINE_NO
                   , l.PLANT_CD
                   , l.CUST_ID
                   , l.ITEM_NO
                   , l.ORDER_QTY
          ), CUM AS (
              SELECT
                     s.SO_NO
                   , s.LINE_NO
                   , s.SHIP_DT
                   , SUM(s.SHIP_QTY) OVER (PARTITION BY s.SO_NO, s.LINE_NO ORDER BY s.SHIP_DT, s.SHIP_QTY ROWS UNBOUNDED PRECEDING) AS CUM_QTY
                FROM SO_SHIP s
          ), SHIPPED AS (
              SELECT
                     c.SO_NO
                   , c.LINE_NO
                   , MAX(c.CUM_QTY) AS SHIP_QTY
                   , MIN(CASE WHEN c.CUM_QTY >= l.ORDER_QTY THEN c.SHIP_DT END) AS FULL_DT
                FROM CUM c
                   , SO_LINE l
               WHERE l.SO_NO = c.SO_NO
                 AND l.LINE_NO = c.LINE_NO
               GROUP BY
                     c.SO_NO
                   , c.LINE_NO
          ), DETAIL AS (
              SELECT
                     l.PLANT_CD
                   , l.CUST_ID
                   , l.SO_NO
                   , l.LINE_NO
                   , l.ITEM_NO
                   , l.ORDER_QTY
                   , COALESCE(s.SHIP_QTY, 0) AS SHIP_QTY
                   , l.FIRST_PROMISE_DT
                   , l.LAST_PROMISE_DT
                   , l.CHG_CNT
                   , s.FULL_DT
                   , CASE
                          WHEN s.FULL_DT IS NOT NULL AND s.FULL_DT <= l.LAST_PROMISE_DT THEN 'ON_TIME'
                          WHEN s.FULL_DT IS NOT NULL THEN 'LATE'
                          WHEN l.LAST_PROMISE_DT < STR_TO_DATE(:baseDt, '%Y-%m-%d') THEN 'OVERDUE'
                          ELSE 'OPEN'
                     END AS JUDGE
                   , CASE
                          WHEN s.FULL_DT IS NOT NULL AND s.FULL_DT <= l.FIRST_PROMISE_DT THEN 'ON_TIME'
                          WHEN s.FULL_DT IS NOT NULL OR l.FIRST_PROMISE_DT < STR_TO_DATE(:baseDt, '%Y-%m-%d') THEN 'MISS'
                          ELSE 'OPEN'
                     END AS FIRST_JUDGE
                   , DATEDIFF(COALESCE(s.FULL_DT, STR_TO_DATE(:baseDt, '%Y-%m-%d')), l.LAST_PROMISE_DT) AS LATE_DAYS
                FROM SOL l
            LEFT JOIN SHIPPED s
              ON l.SO_NO = s.SO_NO
                   AND l.LINE_NO = s.LINE_NO
               WHERE l.LAST_PROMISE_DT BETWEEN STR_TO_DATE(:fromDt, '%Y-%m-%d') AND STR_TO_DATE(:toDt, '%Y-%m-%d')
                 AND (:plantCd IS NULL OR l.PLANT_CD = :plantCd)
          )
          SELECT
                 d.PLANT_CD
               , d.SO_NO
               , d.LINE_NO
               , d.ORDER_QTY
               , d.SHIP_QTY
               , d.CHG_CNT
               , d.FIRST_PROMISE_DT
               , d.LAST_PROMISE_DT
               , CASE WHEN d.SHIP_QTY > d.ORDER_QTY THEN '초과 출하' ELSE '납기 변경 많음' END AS ISSUE
            FROM DETAIL d
           WHERE d.SHIP_QTY > d.ORDER_QTY
              OR d.CHG_CNT > 3
           ORDER BY
                 d.PLANT_CD
               , d.SO_NO
               , d.LINE_NO"""),
      Map.entry("협력사 등급표 (이번 · 전 기간 나란히, 등급 변동)",
          """
          -- [기준]
          -- 1. 대상 로트: 샘플(LOT_TYPE = 'SAMPLE')을 뺀 입고 로트. 이번 기간 = 기준월(:baseYm, 'YYYY-MM', 비우면 이번 달) 포함 최근 3개월,
          --    전 기간 = 그 앞 3개월(입고일 RCV_DT 기준).
          -- 2. 불량 수량은 첫 검사(INSP_SEQ 가장 작은 것)의 DEFECT_QTY. 재검사로 지우지 않는다.
          --    로트 합격은 마지막 검사 결과. 검사가 하나도 없는 로트는 미검사로 따로 세고 PPM 에서 뺀다.
          -- 3. PPM = 불량 수량 합 ÷ 입고 수량 합 × 1,000,000. 첫 검사 합격률 = 첫 검사 PASS 로트 ÷ 검사 로트.
          -- 4. 등급: 검사 로트 5개 미만 N/A / PPM 100 이하 A / 500 이하 B / 2,000 이하 C / 그 밖 D.
          -- 5. 등급 변동: 전 기간 등급 → 이번 기간 등급.
          WITH INSP_RN AS (
              SELECT
                     s.LOT_NO
                   , s.RESULT_CD
                   , s.DEFECT_QTY
                   , ROW_NUMBER() OVER (PARTITION BY s.LOT_NO ORDER BY s.INSP_SEQ) AS RN_FIRST
                   , ROW_NUMBER() OVER (PARTITION BY s.LOT_NO ORDER BY s.INSP_SEQ DESC) AS RN_LAST
                FROM RCV_INSP s
          ), LOT_INSP AS (
              SELECT
                     r.LOT_NO
                   , MAX(CASE WHEN r.RN_FIRST = 1 THEN r.DEFECT_QTY END) AS FIRST_DEFECT_QTY
                   , MAX(CASE WHEN r.RN_FIRST = 1 THEN r.RESULT_CD END) AS FIRST_RESULT
                   , MAX(CASE WHEN r.RN_LAST = 1 THEN r.RESULT_CD END) AS LAST_RESULT
                FROM INSP_RN r
               GROUP BY
                     r.LOT_NO
          ), LOTS AS (
              SELECT
                     l.SUPPLIER_ID
                   , l.PART_NO
                   , l.LOT_NO
                   , l.RCV_DT
                   , l.RCV_QTY
                   , CASE WHEN l.RCV_DT >= (STR_TO_DATE(CONCAT(COALESCE(:baseYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')), '-01'), '%Y-%m-%d') + INTERVAL -2 MONTH) THEN 'CUR' ELSE 'PREV' END AS PERIOD
                   , i.FIRST_DEFECT_QTY
                   , i.FIRST_RESULT
                   , i.LAST_RESULT
                FROM RCV_LOT l
            LEFT JOIN LOT_INSP i
              ON l.LOT_NO = i.LOT_NO
               WHERE l.LOT_TYPE <> 'SAMPLE'
                 AND l.RCV_DT >= (STR_TO_DATE(CONCAT(COALESCE(:baseYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')), '-01'), '%Y-%m-%d') + INTERVAL -5 MONTH)
                 AND l.RCV_DT < (STR_TO_DATE(CONCAT(COALESCE(:baseYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')), '-01'), '%Y-%m-%d') + INTERVAL 1 MONTH)
          ), SUPP AS (
              SELECT
                     t.SUPPLIER_ID
                   , t.PERIOD
                   , SUM(CASE WHEN t.LAST_RESULT IS NOT NULL THEN 1 ELSE 0 END) AS LOT_CNT
                   , SUM(CASE WHEN t.LAST_RESULT IS NULL THEN 1 ELSE 0 END) AS UNINSPECTED_CNT
                   , SUM(CASE WHEN t.LAST_RESULT IS NOT NULL THEN t.RCV_QTY ELSE 0 END) AS RCV_QTY
                   , COALESCE(SUM(t.FIRST_DEFECT_QTY), 0) AS DEFECT_QTY
                   , SUM(CASE WHEN t.FIRST_RESULT = 'PASS' THEN 1 ELSE 0 END) AS FIRST_PASS_CNT
                   , SUM(CASE WHEN t.LAST_RESULT = 'FAIL' THEN 1 ELSE 0 END) AS FAIL_LOT_CNT
                FROM LOTS t
               GROUP BY
                     t.SUPPLIER_ID
                   , t.PERIOD
          ), GRADED AS (
              SELECT
                     g.SUPPLIER_ID
                   , g.PERIOD
                   , g.LOT_CNT
                   , g.UNINSPECTED_CNT
                   , g.RCV_QTY
                   , g.DEFECT_QTY
                   , g.FAIL_LOT_CNT
                   , ROUND(1000000.0 * g.DEFECT_QTY / NULLIF(g.RCV_QTY, 0), 0) AS PPM
                   , ROUND(100.0 * g.FIRST_PASS_CNT / NULLIF(g.LOT_CNT, 0), 1) AS FIRST_PASS_PCT
                   , CASE
                          WHEN g.LOT_CNT < 5 THEN 'N/A'
                          WHEN 1000000.0 * g.DEFECT_QTY / g.RCV_QTY <= 100 THEN 'A'
                          WHEN 1000000.0 * g.DEFECT_QTY / g.RCV_QTY <= 500 THEN 'B'
                          WHEN 1000000.0 * g.DEFECT_QTY / g.RCV_QTY <= 2000 THEN 'C'
                          ELSE 'D'
                     END AS GRADE
                FROM SUPP g
          )
          SELECT
                 g.SUPPLIER_ID
               , MAX(CASE WHEN g.PERIOD = 'CUR' THEN g.LOT_CNT END) AS CUR_LOT_CNT
               , MAX(CASE WHEN g.PERIOD = 'CUR' THEN g.PPM END) AS CUR_PPM
               , MAX(CASE WHEN g.PERIOD = 'CUR' THEN g.FIRST_PASS_PCT END) AS CUR_FIRST_PASS_PCT
               , MAX(CASE WHEN g.PERIOD = 'CUR' THEN g.GRADE END) AS CUR_GRADE
               , MAX(CASE WHEN g.PERIOD = 'PREV' THEN g.PPM END) AS PREV_PPM
               , MAX(CASE WHEN g.PERIOD = 'PREV' THEN g.GRADE END) AS PREV_GRADE
               , CASE
                      WHEN MAX(CASE WHEN g.PERIOD = 'CUR' THEN g.GRADE END) IS NULL
                        OR MAX(CASE WHEN g.PERIOD = 'PREV' THEN g.GRADE END) IS NULL
                        OR MAX(CASE WHEN g.PERIOD = 'CUR' THEN g.GRADE END) = 'N/A'
                        OR MAX(CASE WHEN g.PERIOD = 'PREV' THEN g.GRADE END) = 'N/A' THEN '-'
                      WHEN MAX(CASE WHEN g.PERIOD = 'CUR' THEN g.GRADE END) < MAX(CASE WHEN g.PERIOD = 'PREV' THEN g.GRADE END) THEN '올라감'
                      WHEN MAX(CASE WHEN g.PERIOD = 'CUR' THEN g.GRADE END) > MAX(CASE WHEN g.PERIOD = 'PREV' THEN g.GRADE END) THEN '내려감'
                      ELSE '같음'
                 END AS GRADE_MOVE
               , MAX(CASE WHEN g.PERIOD = 'CUR' THEN g.UNINSPECTED_CNT END) AS CUR_UNINSPECTED_CNT
            FROM GRADED g
           GROUP BY
                 g.SUPPLIER_ID
           ORDER BY
                 g.SUPPLIER_ID"""),
      Map.entry("등급별 협력사 수 (도넛, 이번 기간)",
          """
          -- [기준]
          -- 1. 대상 로트: 샘플(LOT_TYPE = 'SAMPLE')을 뺀 입고 로트. 이번 기간 = 기준월(:baseYm, 'YYYY-MM', 비우면 이번 달) 포함 최근 3개월,
          --    전 기간 = 그 앞 3개월(입고일 RCV_DT 기준).
          -- 2. 불량 수량은 첫 검사(INSP_SEQ 가장 작은 것)의 DEFECT_QTY. 재검사로 지우지 않는다.
          --    로트 합격은 마지막 검사 결과. 검사가 하나도 없는 로트는 미검사로 따로 세고 PPM 에서 뺀다.
          -- 3. PPM = 불량 수량 합 ÷ 입고 수량 합 × 1,000,000. 첫 검사 합격률 = 첫 검사 PASS 로트 ÷ 검사 로트.
          -- 4. 등급: 검사 로트 5개 미만 N/A / PPM 100 이하 A / 500 이하 B / 2,000 이하 C / 그 밖 D.
          -- 5. 등급 변동: 전 기간 등급 → 이번 기간 등급.
          WITH INSP_RN AS (
              SELECT
                     s.LOT_NO
                   , s.RESULT_CD
                   , s.DEFECT_QTY
                   , ROW_NUMBER() OVER (PARTITION BY s.LOT_NO ORDER BY s.INSP_SEQ) AS RN_FIRST
                   , ROW_NUMBER() OVER (PARTITION BY s.LOT_NO ORDER BY s.INSP_SEQ DESC) AS RN_LAST
                FROM RCV_INSP s
          ), LOT_INSP AS (
              SELECT
                     r.LOT_NO
                   , MAX(CASE WHEN r.RN_FIRST = 1 THEN r.DEFECT_QTY END) AS FIRST_DEFECT_QTY
                   , MAX(CASE WHEN r.RN_FIRST = 1 THEN r.RESULT_CD END) AS FIRST_RESULT
                   , MAX(CASE WHEN r.RN_LAST = 1 THEN r.RESULT_CD END) AS LAST_RESULT
                FROM INSP_RN r
               GROUP BY
                     r.LOT_NO
          ), LOTS AS (
              SELECT
                     l.SUPPLIER_ID
                   , l.PART_NO
                   , l.LOT_NO
                   , l.RCV_DT
                   , l.RCV_QTY
                   , CASE WHEN l.RCV_DT >= (STR_TO_DATE(CONCAT(COALESCE(:baseYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')), '-01'), '%Y-%m-%d') + INTERVAL -2 MONTH) THEN 'CUR' ELSE 'PREV' END AS PERIOD
                   , i.FIRST_DEFECT_QTY
                   , i.FIRST_RESULT
                   , i.LAST_RESULT
                FROM RCV_LOT l
            LEFT JOIN LOT_INSP i
              ON l.LOT_NO = i.LOT_NO
               WHERE l.LOT_TYPE <> 'SAMPLE'
                 AND l.RCV_DT >= (STR_TO_DATE(CONCAT(COALESCE(:baseYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')), '-01'), '%Y-%m-%d') + INTERVAL -5 MONTH)
                 AND l.RCV_DT < (STR_TO_DATE(CONCAT(COALESCE(:baseYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')), '-01'), '%Y-%m-%d') + INTERVAL 1 MONTH)
          ), SUPP AS (
              SELECT
                     t.SUPPLIER_ID
                   , t.PERIOD
                   , SUM(CASE WHEN t.LAST_RESULT IS NOT NULL THEN 1 ELSE 0 END) AS LOT_CNT
                   , SUM(CASE WHEN t.LAST_RESULT IS NULL THEN 1 ELSE 0 END) AS UNINSPECTED_CNT
                   , SUM(CASE WHEN t.LAST_RESULT IS NOT NULL THEN t.RCV_QTY ELSE 0 END) AS RCV_QTY
                   , COALESCE(SUM(t.FIRST_DEFECT_QTY), 0) AS DEFECT_QTY
                   , SUM(CASE WHEN t.FIRST_RESULT = 'PASS' THEN 1 ELSE 0 END) AS FIRST_PASS_CNT
                   , SUM(CASE WHEN t.LAST_RESULT = 'FAIL' THEN 1 ELSE 0 END) AS FAIL_LOT_CNT
                FROM LOTS t
               GROUP BY
                     t.SUPPLIER_ID
                   , t.PERIOD
          ), GRADED AS (
              SELECT
                     g.SUPPLIER_ID
                   , g.PERIOD
                   , g.LOT_CNT
                   , g.UNINSPECTED_CNT
                   , g.RCV_QTY
                   , g.DEFECT_QTY
                   , g.FAIL_LOT_CNT
                   , ROUND(1000000.0 * g.DEFECT_QTY / NULLIF(g.RCV_QTY, 0), 0) AS PPM
                   , ROUND(100.0 * g.FIRST_PASS_CNT / NULLIF(g.LOT_CNT, 0), 1) AS FIRST_PASS_PCT
                   , CASE
                          WHEN g.LOT_CNT < 5 THEN 'N/A'
                          WHEN 1000000.0 * g.DEFECT_QTY / g.RCV_QTY <= 100 THEN 'A'
                          WHEN 1000000.0 * g.DEFECT_QTY / g.RCV_QTY <= 500 THEN 'B'
                          WHEN 1000000.0 * g.DEFECT_QTY / g.RCV_QTY <= 2000 THEN 'C'
                          ELSE 'D'
                     END AS GRADE
                FROM SUPP g
          )
          SELECT
                 g.GRADE
               , COUNT(*) AS SUPPLIER_CNT
               , ROUND(100.0 * COUNT(*) / SUM(COUNT(*)) OVER (), 1) AS PCT
               , SUM(g.RCV_QTY) AS RCV_QTY
               , SUM(g.DEFECT_QTY) AS DEFECT_QTY
            FROM GRADED g
           WHERE g.PERIOD = 'CUR'
           GROUP BY
                 g.GRADE
           ORDER BY
                 g.GRADE"""),
      Map.entry("로트 상세 (협력사 숫자를 누르면 뜨는 팝업)",
          """
          -- [기준]
          -- 1. 대상 로트: 샘플(LOT_TYPE = 'SAMPLE')을 뺀 입고 로트. 이번 기간 = 기준월(:baseYm, 'YYYY-MM', 비우면 이번 달) 포함 최근 3개월,
          --    전 기간 = 그 앞 3개월(입고일 RCV_DT 기준).
          -- 2. 불량 수량은 첫 검사(INSP_SEQ 가장 작은 것)의 DEFECT_QTY. 재검사로 지우지 않는다.
          --    로트 합격은 마지막 검사 결과. 검사가 하나도 없는 로트는 미검사로 따로 세고 PPM 에서 뺀다.
          -- 3. PPM = 불량 수량 합 ÷ 입고 수량 합 × 1,000,000. 첫 검사 합격률 = 첫 검사 PASS 로트 ÷ 검사 로트.
          -- 4. 등급: 검사 로트 5개 미만 N/A / PPM 100 이하 A / 500 이하 B / 2,000 이하 C / 그 밖 D.
          -- 5. 등급 변동: 전 기간 등급 → 이번 기간 등급.
          WITH INSP_RN AS (
              SELECT
                     s.LOT_NO
                   , s.RESULT_CD
                   , s.DEFECT_QTY
                   , ROW_NUMBER() OVER (PARTITION BY s.LOT_NO ORDER BY s.INSP_SEQ) AS RN_FIRST
                   , ROW_NUMBER() OVER (PARTITION BY s.LOT_NO ORDER BY s.INSP_SEQ DESC) AS RN_LAST
                FROM RCV_INSP s
          ), LOT_INSP AS (
              SELECT
                     r.LOT_NO
                   , MAX(CASE WHEN r.RN_FIRST = 1 THEN r.DEFECT_QTY END) AS FIRST_DEFECT_QTY
                   , MAX(CASE WHEN r.RN_FIRST = 1 THEN r.RESULT_CD END) AS FIRST_RESULT
                   , MAX(CASE WHEN r.RN_LAST = 1 THEN r.RESULT_CD END) AS LAST_RESULT
                FROM INSP_RN r
               GROUP BY
                     r.LOT_NO
          ), LOTS AS (
              SELECT
                     l.SUPPLIER_ID
                   , l.PART_NO
                   , l.LOT_NO
                   , l.RCV_DT
                   , l.RCV_QTY
                   , CASE WHEN l.RCV_DT >= (STR_TO_DATE(CONCAT(COALESCE(:baseYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')), '-01'), '%Y-%m-%d') + INTERVAL -2 MONTH) THEN 'CUR' ELSE 'PREV' END AS PERIOD
                   , i.FIRST_DEFECT_QTY
                   , i.FIRST_RESULT
                   , i.LAST_RESULT
                FROM RCV_LOT l
            LEFT JOIN LOT_INSP i
              ON l.LOT_NO = i.LOT_NO
               WHERE l.LOT_TYPE <> 'SAMPLE'
                 AND l.RCV_DT >= (STR_TO_DATE(CONCAT(COALESCE(:baseYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')), '-01'), '%Y-%m-%d') + INTERVAL -5 MONTH)
                 AND l.RCV_DT < (STR_TO_DATE(CONCAT(COALESCE(:baseYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')), '-01'), '%Y-%m-%d') + INTERVAL 1 MONTH)
          ), SUPP AS (
              SELECT
                     t.SUPPLIER_ID
                   , t.PERIOD
                   , SUM(CASE WHEN t.LAST_RESULT IS NOT NULL THEN 1 ELSE 0 END) AS LOT_CNT
                   , SUM(CASE WHEN t.LAST_RESULT IS NULL THEN 1 ELSE 0 END) AS UNINSPECTED_CNT
                   , SUM(CASE WHEN t.LAST_RESULT IS NOT NULL THEN t.RCV_QTY ELSE 0 END) AS RCV_QTY
                   , COALESCE(SUM(t.FIRST_DEFECT_QTY), 0) AS DEFECT_QTY
                   , SUM(CASE WHEN t.FIRST_RESULT = 'PASS' THEN 1 ELSE 0 END) AS FIRST_PASS_CNT
                   , SUM(CASE WHEN t.LAST_RESULT = 'FAIL' THEN 1 ELSE 0 END) AS FAIL_LOT_CNT
                FROM LOTS t
               GROUP BY
                     t.SUPPLIER_ID
                   , t.PERIOD
          ), GRADED AS (
              SELECT
                     g.SUPPLIER_ID
                   , g.PERIOD
                   , g.LOT_CNT
                   , g.UNINSPECTED_CNT
                   , g.RCV_QTY
                   , g.DEFECT_QTY
                   , g.FAIL_LOT_CNT
                   , ROUND(1000000.0 * g.DEFECT_QTY / NULLIF(g.RCV_QTY, 0), 0) AS PPM
                   , ROUND(100.0 * g.FIRST_PASS_CNT / NULLIF(g.LOT_CNT, 0), 1) AS FIRST_PASS_PCT
                   , CASE
                          WHEN g.LOT_CNT < 5 THEN 'N/A'
                          WHEN 1000000.0 * g.DEFECT_QTY / g.RCV_QTY <= 100 THEN 'A'
                          WHEN 1000000.0 * g.DEFECT_QTY / g.RCV_QTY <= 500 THEN 'B'
                          WHEN 1000000.0 * g.DEFECT_QTY / g.RCV_QTY <= 2000 THEN 'C'
                          ELSE 'D'
                     END AS GRADE
                FROM SUPP g
          )
          SELECT
                 t.SUPPLIER_ID
               , t.PERIOD
               , t.LOT_NO
               , t.PART_NO
               , t.RCV_DT
               , t.RCV_QTY
               , t.FIRST_DEFECT_QTY
               , t.FIRST_RESULT
               , COALESCE(t.LAST_RESULT, '미검사') AS LAST_RESULT
            FROM LOTS t
           WHERE (:supplierId IS NULL OR t.SUPPLIER_ID = :supplierId)
             AND (:period IS NULL OR t.PERIOD = :period)
           ORDER BY
                 t.SUPPLIER_ID
               , t.RCV_DT
               , t.LOT_NO"""),
      Map.entry("등급 내려간 협력사의 불량 많은 부품 3개",
          """
          -- [기준]
          -- 1. 대상 로트: 샘플(LOT_TYPE = 'SAMPLE')을 뺀 입고 로트. 이번 기간 = 기준월(:baseYm, 'YYYY-MM', 비우면 이번 달) 포함 최근 3개월,
          --    전 기간 = 그 앞 3개월(입고일 RCV_DT 기준).
          -- 2. 불량 수량은 첫 검사(INSP_SEQ 가장 작은 것)의 DEFECT_QTY. 재검사로 지우지 않는다.
          --    로트 합격은 마지막 검사 결과. 검사가 하나도 없는 로트는 미검사로 따로 세고 PPM 에서 뺀다.
          -- 3. PPM = 불량 수량 합 ÷ 입고 수량 합 × 1,000,000. 첫 검사 합격률 = 첫 검사 PASS 로트 ÷ 검사 로트.
          -- 4. 등급: 검사 로트 5개 미만 N/A / PPM 100 이하 A / 500 이하 B / 2,000 이하 C / 그 밖 D.
          -- 5. 등급 변동: 전 기간 등급 → 이번 기간 등급.
          WITH INSP_RN AS (
              SELECT
                     s.LOT_NO
                   , s.RESULT_CD
                   , s.DEFECT_QTY
                   , ROW_NUMBER() OVER (PARTITION BY s.LOT_NO ORDER BY s.INSP_SEQ) AS RN_FIRST
                   , ROW_NUMBER() OVER (PARTITION BY s.LOT_NO ORDER BY s.INSP_SEQ DESC) AS RN_LAST
                FROM RCV_INSP s
          ), LOT_INSP AS (
              SELECT
                     r.LOT_NO
                   , MAX(CASE WHEN r.RN_FIRST = 1 THEN r.DEFECT_QTY END) AS FIRST_DEFECT_QTY
                   , MAX(CASE WHEN r.RN_FIRST = 1 THEN r.RESULT_CD END) AS FIRST_RESULT
                   , MAX(CASE WHEN r.RN_LAST = 1 THEN r.RESULT_CD END) AS LAST_RESULT
                FROM INSP_RN r
               GROUP BY
                     r.LOT_NO
          ), LOTS AS (
              SELECT
                     l.SUPPLIER_ID
                   , l.PART_NO
                   , l.LOT_NO
                   , l.RCV_DT
                   , l.RCV_QTY
                   , CASE WHEN l.RCV_DT >= (STR_TO_DATE(CONCAT(COALESCE(:baseYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')), '-01'), '%Y-%m-%d') + INTERVAL -2 MONTH) THEN 'CUR' ELSE 'PREV' END AS PERIOD
                   , i.FIRST_DEFECT_QTY
                   , i.FIRST_RESULT
                   , i.LAST_RESULT
                FROM RCV_LOT l
            LEFT JOIN LOT_INSP i
              ON l.LOT_NO = i.LOT_NO
               WHERE l.LOT_TYPE <> 'SAMPLE'
                 AND l.RCV_DT >= (STR_TO_DATE(CONCAT(COALESCE(:baseYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')), '-01'), '%Y-%m-%d') + INTERVAL -5 MONTH)
                 AND l.RCV_DT < (STR_TO_DATE(CONCAT(COALESCE(:baseYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')), '-01'), '%Y-%m-%d') + INTERVAL 1 MONTH)
          ), SUPP AS (
              SELECT
                     t.SUPPLIER_ID
                   , t.PERIOD
                   , SUM(CASE WHEN t.LAST_RESULT IS NOT NULL THEN 1 ELSE 0 END) AS LOT_CNT
                   , SUM(CASE WHEN t.LAST_RESULT IS NULL THEN 1 ELSE 0 END) AS UNINSPECTED_CNT
                   , SUM(CASE WHEN t.LAST_RESULT IS NOT NULL THEN t.RCV_QTY ELSE 0 END) AS RCV_QTY
                   , COALESCE(SUM(t.FIRST_DEFECT_QTY), 0) AS DEFECT_QTY
                   , SUM(CASE WHEN t.FIRST_RESULT = 'PASS' THEN 1 ELSE 0 END) AS FIRST_PASS_CNT
                   , SUM(CASE WHEN t.LAST_RESULT = 'FAIL' THEN 1 ELSE 0 END) AS FAIL_LOT_CNT
                FROM LOTS t
               GROUP BY
                     t.SUPPLIER_ID
                   , t.PERIOD
          ), GRADED AS (
              SELECT
                     g.SUPPLIER_ID
                   , g.PERIOD
                   , g.LOT_CNT
                   , g.UNINSPECTED_CNT
                   , g.RCV_QTY
                   , g.DEFECT_QTY
                   , g.FAIL_LOT_CNT
                   , ROUND(1000000.0 * g.DEFECT_QTY / NULLIF(g.RCV_QTY, 0), 0) AS PPM
                   , ROUND(100.0 * g.FIRST_PASS_CNT / NULLIF(g.LOT_CNT, 0), 1) AS FIRST_PASS_PCT
                   , CASE
                          WHEN g.LOT_CNT < 5 THEN 'N/A'
                          WHEN 1000000.0 * g.DEFECT_QTY / g.RCV_QTY <= 100 THEN 'A'
                          WHEN 1000000.0 * g.DEFECT_QTY / g.RCV_QTY <= 500 THEN 'B'
                          WHEN 1000000.0 * g.DEFECT_QTY / g.RCV_QTY <= 2000 THEN 'C'
                          ELSE 'D'
                     END AS GRADE
                FROM SUPP g
          ), DOWN AS (
              SELECT
                     c.SUPPLIER_ID
                   , p.GRADE AS PREV_GRADE
                   , c.GRADE AS CUR_GRADE
                FROM GRADED c
                   , GRADED p
               WHERE p.SUPPLIER_ID = c.SUPPLIER_ID
                 AND c.PERIOD = 'CUR'
                 AND p.PERIOD = 'PREV'
                 AND c.GRADE <> 'N/A'
                 AND p.GRADE <> 'N/A'
                 AND c.GRADE > p.GRADE
          ), PART_SUM AS (
              SELECT
                     t.SUPPLIER_ID
                   , t.PART_NO
                   , SUM(t.RCV_QTY) AS RCV_QTY
                   , SUM(t.FIRST_DEFECT_QTY) AS DEFECT_QTY
                   , ROW_NUMBER() OVER (PARTITION BY t.SUPPLIER_ID ORDER BY SUM(t.FIRST_DEFECT_QTY) DESC, t.PART_NO) AS RN
                FROM LOTS t
               WHERE t.PERIOD = 'CUR'
                 AND t.LAST_RESULT IS NOT NULL
               GROUP BY
                     t.SUPPLIER_ID
                   , t.PART_NO
          )
          SELECT
                 w.SUPPLIER_ID
               , w.PREV_GRADE
               , w.CUR_GRADE
               , s.RN
               , s.PART_NO
               , s.RCV_QTY
               , s.DEFECT_QTY
               , ROUND(1000000.0 * s.DEFECT_QTY / NULLIF(s.RCV_QTY, 0), 0) AS PART_PPM
            FROM DOWN w
               , PART_SUM s
           WHERE s.SUPPLIER_ID = w.SUPPLIER_ID
             AND s.RN <= 3
             AND s.DEFECT_QTY > 0
           ORDER BY
                 w.SUPPLIER_ID
               , s.RN"""),
      Map.entry("남은 재고의 입고 로트별 나이 · 금액 (상세 팝업)",
          """
          -- [기준]
          -- 1. 현재고: STOCK_ONHAND(품목 + 창고)의 QTY.
          -- 2. 선입선출이므로 지금 남은 재고는 가장 최근 입고분이다. 입고(STOCK_RCV)를 최신순으로 쌓아 현재고를 채울 때까지 나눠 준다
          --    (같은 날 입고는 단가 · 수량 순으로 줄을 세워 늘 같은 결과).
          -- 3. 나이 = 기준일(:baseDt) − 입고일. 구간 0~30 · 31~90 · 91~180 · 181~365 · 365일 넘음.
          -- 4. 금액 = 나눠 준 수량 × 그 입고의 단가(UNIT_COST).
          -- 5. 입고 기록이 모자라 못 채운 수량은 '나이 모름'(UNKNOWN), 금액 없음. 입고 기록 정리 대상이다.
          WITH RCV_CUM AS (
              SELECT
                     r.ITEM_NO
                   , r.WH_CD
                   , r.RCV_DT
                   , r.RCV_QTY
                   , r.UNIT_COST
                   , SUM(r.RCV_QTY) OVER (PARTITION BY r.ITEM_NO, r.WH_CD ORDER BY r.RCV_DT DESC, r.UNIT_COST, r.RCV_QTY ROWS UNBOUNDED PRECEDING) AS CUM_QTY
                FROM STOCK_RCV r
          ), RCV_TOT AS (
              SELECT
                     r.ITEM_NO
                   , r.WH_CD
                   , SUM(r.RCV_QTY) AS RCV_QTY
                FROM STOCK_RCV r
               GROUP BY
                     r.ITEM_NO
                   , r.WH_CD
          ), ALLOC AS (
              SELECT
                     o.ITEM_NO
                   , o.WH_CD
                   , c.RCV_DT
                   , c.UNIT_COST
                   , CASE WHEN c.CUM_QTY <= o.QTY THEN c.RCV_QTY ELSE o.QTY - (c.CUM_QTY - c.RCV_QTY) END AS QTY
                FROM STOCK_ONHAND o
                   , RCV_CUM c
               WHERE c.ITEM_NO = o.ITEM_NO
                 AND c.WH_CD = o.WH_CD
                 AND c.CUM_QTY - c.RCV_QTY < o.QTY
               UNION ALL
              SELECT
                     o.ITEM_NO
                   , o.WH_CD
                   , NULL
                   , NULL
                   , o.QTY - COALESCE(t.RCV_QTY, 0)
                FROM STOCK_ONHAND o
            LEFT JOIN RCV_TOT t
              ON o.ITEM_NO = t.ITEM_NO
                   AND o.WH_CD = t.WH_CD
               WHERE o.QTY > COALESCE(t.RCV_QTY, 0)
          ), DETAIL AS (
              SELECT
                     a.ITEM_NO
                   , a.WH_CD
                   , a.RCV_DT
                   , a.QTY
                   , a.UNIT_COST
                   , a.QTY * a.UNIT_COST AS AMT
                   , DATEDIFF(STR_TO_DATE(:baseDt, '%Y-%m-%d'), a.RCV_DT) AS AGE_DAYS
                   , CASE
                          WHEN a.RCV_DT IS NULL THEN 'UNKNOWN'
                          WHEN DATEDIFF(STR_TO_DATE(:baseDt, '%Y-%m-%d'), a.RCV_DT) <= 30 THEN 'D000_030'
                          WHEN DATEDIFF(STR_TO_DATE(:baseDt, '%Y-%m-%d'), a.RCV_DT) <= 90 THEN 'D031_090'
                          WHEN DATEDIFF(STR_TO_DATE(:baseDt, '%Y-%m-%d'), a.RCV_DT) <= 180 THEN 'D091_180'
                          WHEN DATEDIFF(STR_TO_DATE(:baseDt, '%Y-%m-%d'), a.RCV_DT) <= 365 THEN 'D181_365'
                          ELSE 'D366_OVER'
                     END AS AGE_BUCKET
                FROM ALLOC a
          )
          SELECT
                 d.ITEM_NO
               , d.WH_CD
               , d.RCV_DT
               , d.QTY
               , d.UNIT_COST
               , d.AMT
               , d.AGE_DAYS
               , d.AGE_BUCKET
            FROM DETAIL d
           WHERE (:itemNo IS NULL OR d.ITEM_NO = :itemNo)
             AND (:whCd IS NULL OR d.WH_CD = :whCd)
             AND (:bucket IS NULL OR d.AGE_BUCKET = :bucket)
           ORDER BY
                 d.ITEM_NO
               , d.WH_CD
               , d.RCV_DT DESC"""),
      Map.entry("창고별 나이 구간 금액 가로표 (+ 합계 줄)",
          """
          -- [기준]
          -- 1. 현재고: STOCK_ONHAND(품목 + 창고)의 QTY.
          -- 2. 선입선출이므로 지금 남은 재고는 가장 최근 입고분이다. 입고(STOCK_RCV)를 최신순으로 쌓아 현재고를 채울 때까지 나눠 준다
          --    (같은 날 입고는 단가 · 수량 순으로 줄을 세워 늘 같은 결과).
          -- 3. 나이 = 기준일(:baseDt) − 입고일. 구간 0~30 · 31~90 · 91~180 · 181~365 · 365일 넘음.
          -- 4. 금액 = 나눠 준 수량 × 그 입고의 단가(UNIT_COST).
          -- 5. 입고 기록이 모자라 못 채운 수량은 '나이 모름'(UNKNOWN), 금액 없음. 입고 기록 정리 대상이다.
          WITH RCV_CUM AS (
              SELECT
                     r.ITEM_NO
                   , r.WH_CD
                   , r.RCV_DT
                   , r.RCV_QTY
                   , r.UNIT_COST
                   , SUM(r.RCV_QTY) OVER (PARTITION BY r.ITEM_NO, r.WH_CD ORDER BY r.RCV_DT DESC, r.UNIT_COST, r.RCV_QTY ROWS UNBOUNDED PRECEDING) AS CUM_QTY
                FROM STOCK_RCV r
          ), RCV_TOT AS (
              SELECT
                     r.ITEM_NO
                   , r.WH_CD
                   , SUM(r.RCV_QTY) AS RCV_QTY
                FROM STOCK_RCV r
               GROUP BY
                     r.ITEM_NO
                   , r.WH_CD
          ), ALLOC AS (
              SELECT
                     o.ITEM_NO
                   , o.WH_CD
                   , c.RCV_DT
                   , c.UNIT_COST
                   , CASE WHEN c.CUM_QTY <= o.QTY THEN c.RCV_QTY ELSE o.QTY - (c.CUM_QTY - c.RCV_QTY) END AS QTY
                FROM STOCK_ONHAND o
                   , RCV_CUM c
               WHERE c.ITEM_NO = o.ITEM_NO
                 AND c.WH_CD = o.WH_CD
                 AND c.CUM_QTY - c.RCV_QTY < o.QTY
               UNION ALL
              SELECT
                     o.ITEM_NO
                   , o.WH_CD
                   , NULL
                   , NULL
                   , o.QTY - COALESCE(t.RCV_QTY, 0)
                FROM STOCK_ONHAND o
            LEFT JOIN RCV_TOT t
              ON o.ITEM_NO = t.ITEM_NO
                   AND o.WH_CD = t.WH_CD
               WHERE o.QTY > COALESCE(t.RCV_QTY, 0)
          ), DETAIL AS (
              SELECT
                     a.ITEM_NO
                   , a.WH_CD
                   , a.RCV_DT
                   , a.QTY
                   , a.UNIT_COST
                   , a.QTY * a.UNIT_COST AS AMT
                   , DATEDIFF(STR_TO_DATE(:baseDt, '%Y-%m-%d'), a.RCV_DT) AS AGE_DAYS
                   , CASE
                          WHEN a.RCV_DT IS NULL THEN 'UNKNOWN'
                          WHEN DATEDIFF(STR_TO_DATE(:baseDt, '%Y-%m-%d'), a.RCV_DT) <= 30 THEN 'D000_030'
                          WHEN DATEDIFF(STR_TO_DATE(:baseDt, '%Y-%m-%d'), a.RCV_DT) <= 90 THEN 'D031_090'
                          WHEN DATEDIFF(STR_TO_DATE(:baseDt, '%Y-%m-%d'), a.RCV_DT) <= 180 THEN 'D091_180'
                          WHEN DATEDIFF(STR_TO_DATE(:baseDt, '%Y-%m-%d'), a.RCV_DT) <= 365 THEN 'D181_365'
                          ELSE 'D366_OVER'
                     END AS AGE_BUCKET
                FROM ALLOC a
          )
          SELECT
                 'ROW' AS ROW_KIND
               , d.WH_CD
               , SUM(CASE WHEN d.AGE_BUCKET = 'D000_030' THEN d.AMT ELSE 0 END) AS AMT_000_030
               , SUM(CASE WHEN d.AGE_BUCKET = 'D031_090' THEN d.AMT ELSE 0 END) AS AMT_031_090
               , SUM(CASE WHEN d.AGE_BUCKET = 'D091_180' THEN d.AMT ELSE 0 END) AS AMT_091_180
               , SUM(CASE WHEN d.AGE_BUCKET = 'D181_365' THEN d.AMT ELSE 0 END) AS AMT_181_365
               , SUM(CASE WHEN d.AGE_BUCKET = 'D366_OVER' THEN d.AMT ELSE 0 END) AS AMT_366_OVER
               , SUM(CASE WHEN d.AGE_BUCKET = 'UNKNOWN' THEN d.QTY ELSE 0 END) AS UNKNOWN_QTY
               , SUM(d.AMT) AS TOTAL_AMT
            FROM DETAIL d
           GROUP BY
                 d.WH_CD
           UNION ALL
          SELECT
                 'SUM'
               , '합계'
               , SUM(CASE WHEN d.AGE_BUCKET = 'D000_030' THEN d.AMT ELSE 0 END) AS AMT_000_030
               , SUM(CASE WHEN d.AGE_BUCKET = 'D031_090' THEN d.AMT ELSE 0 END) AS AMT_031_090
               , SUM(CASE WHEN d.AGE_BUCKET = 'D091_180' THEN d.AMT ELSE 0 END) AS AMT_091_180
               , SUM(CASE WHEN d.AGE_BUCKET = 'D181_365' THEN d.AMT ELSE 0 END) AS AMT_181_365
               , SUM(CASE WHEN d.AGE_BUCKET = 'D366_OVER' THEN d.AMT ELSE 0 END) AS AMT_366_OVER
               , SUM(CASE WHEN d.AGE_BUCKET = 'UNKNOWN' THEN d.QTY ELSE 0 END) AS UNKNOWN_QTY
               , SUM(d.AMT) AS TOTAL_AMT
            FROM DETAIL d
           ORDER BY
                 1 DESC
               , 2"""),
      Map.entry("장기 재고 비중 높은 품목 20개 (181일 넘은 금액 ÷ 재고 금액)",
          """
          -- [기준]
          -- 1. 현재고: STOCK_ONHAND(품목 + 창고)의 QTY.
          -- 2. 선입선출이므로 지금 남은 재고는 가장 최근 입고분이다. 입고(STOCK_RCV)를 최신순으로 쌓아 현재고를 채울 때까지 나눠 준다
          --    (같은 날 입고는 단가 · 수량 순으로 줄을 세워 늘 같은 결과).
          -- 3. 나이 = 기준일(:baseDt) − 입고일. 구간 0~30 · 31~90 · 91~180 · 181~365 · 365일 넘음.
          -- 4. 금액 = 나눠 준 수량 × 그 입고의 단가(UNIT_COST).
          -- 5. 입고 기록이 모자라 못 채운 수량은 '나이 모름'(UNKNOWN), 금액 없음. 입고 기록 정리 대상이다.
          WITH RCV_CUM AS (
              SELECT
                     r.ITEM_NO
                   , r.WH_CD
                   , r.RCV_DT
                   , r.RCV_QTY
                   , r.UNIT_COST
                   , SUM(r.RCV_QTY) OVER (PARTITION BY r.ITEM_NO, r.WH_CD ORDER BY r.RCV_DT DESC, r.UNIT_COST, r.RCV_QTY ROWS UNBOUNDED PRECEDING) AS CUM_QTY
                FROM STOCK_RCV r
          ), RCV_TOT AS (
              SELECT
                     r.ITEM_NO
                   , r.WH_CD
                   , SUM(r.RCV_QTY) AS RCV_QTY
                FROM STOCK_RCV r
               GROUP BY
                     r.ITEM_NO
                   , r.WH_CD
          ), ALLOC AS (
              SELECT
                     o.ITEM_NO
                   , o.WH_CD
                   , c.RCV_DT
                   , c.UNIT_COST
                   , CASE WHEN c.CUM_QTY <= o.QTY THEN c.RCV_QTY ELSE o.QTY - (c.CUM_QTY - c.RCV_QTY) END AS QTY
                FROM STOCK_ONHAND o
                   , RCV_CUM c
               WHERE c.ITEM_NO = o.ITEM_NO
                 AND c.WH_CD = o.WH_CD
                 AND c.CUM_QTY - c.RCV_QTY < o.QTY
               UNION ALL
              SELECT
                     o.ITEM_NO
                   , o.WH_CD
                   , NULL
                   , NULL
                   , o.QTY - COALESCE(t.RCV_QTY, 0)
                FROM STOCK_ONHAND o
            LEFT JOIN RCV_TOT t
              ON o.ITEM_NO = t.ITEM_NO
                   AND o.WH_CD = t.WH_CD
               WHERE o.QTY > COALESCE(t.RCV_QTY, 0)
          ), DETAIL AS (
              SELECT
                     a.ITEM_NO
                   , a.WH_CD
                   , a.RCV_DT
                   , a.QTY
                   , a.UNIT_COST
                   , a.QTY * a.UNIT_COST AS AMT
                   , DATEDIFF(STR_TO_DATE(:baseDt, '%Y-%m-%d'), a.RCV_DT) AS AGE_DAYS
                   , CASE
                          WHEN a.RCV_DT IS NULL THEN 'UNKNOWN'
                          WHEN DATEDIFF(STR_TO_DATE(:baseDt, '%Y-%m-%d'), a.RCV_DT) <= 30 THEN 'D000_030'
                          WHEN DATEDIFF(STR_TO_DATE(:baseDt, '%Y-%m-%d'), a.RCV_DT) <= 90 THEN 'D031_090'
                          WHEN DATEDIFF(STR_TO_DATE(:baseDt, '%Y-%m-%d'), a.RCV_DT) <= 180 THEN 'D091_180'
                          WHEN DATEDIFF(STR_TO_DATE(:baseDt, '%Y-%m-%d'), a.RCV_DT) <= 365 THEN 'D181_365'
                          ELSE 'D366_OVER'
                     END AS AGE_BUCKET
                FROM ALLOC a
          )
          SELECT
                 d.ITEM_NO
               , SUM(d.AMT) AS STOCK_AMT
               , SUM(CASE WHEN d.AGE_BUCKET = 'D181_365' THEN d.AMT ELSE 0 END) + SUM(CASE WHEN d.AGE_BUCKET = 'D366_OVER' THEN d.AMT ELSE 0 END) AS OLD_AMT
               , ROUND(100.0 * (SUM(CASE WHEN d.AGE_BUCKET = 'D181_365' THEN d.AMT ELSE 0 END) + SUM(CASE WHEN d.AGE_BUCKET = 'D366_OVER' THEN d.AMT ELSE 0 END)) / NULLIF(SUM(d.AMT), 0), 1) AS OLD_PCT
               , MAX(d.AGE_DAYS) AS OLDEST_DAYS
            FROM DETAIL d
           WHERE d.AGE_BUCKET <> 'UNKNOWN'
           GROUP BY
                 d.ITEM_NO
          HAVING SUM(CASE WHEN d.AGE_BUCKET = 'D181_365' THEN d.AMT ELSE 0 END) + SUM(CASE WHEN d.AGE_BUCKET = 'D366_OVER' THEN d.AMT ELSE 0 END) > 0
           ORDER BY
                 OLD_PCT DESC
               , OLD_AMT DESC
               , d.ITEM_NO
           LIMIT 20"""),
      Map.entry("점검: 입고 기록보다 재고가 많은 품목 (나이 모름)",
          """
          -- [기준]
          -- 1. 현재고: STOCK_ONHAND(품목 + 창고)의 QTY.
          -- 2. 선입선출이므로 지금 남은 재고는 가장 최근 입고분이다. 입고(STOCK_RCV)를 최신순으로 쌓아 현재고를 채울 때까지 나눠 준다
          --    (같은 날 입고는 단가 · 수량 순으로 줄을 세워 늘 같은 결과).
          -- 3. 나이 = 기준일(:baseDt) − 입고일. 구간 0~30 · 31~90 · 91~180 · 181~365 · 365일 넘음.
          -- 4. 금액 = 나눠 준 수량 × 그 입고의 단가(UNIT_COST).
          -- 5. 입고 기록이 모자라 못 채운 수량은 '나이 모름'(UNKNOWN), 금액 없음. 입고 기록 정리 대상이다.
          WITH RCV_CUM AS (
              SELECT
                     r.ITEM_NO
                   , r.WH_CD
                   , r.RCV_DT
                   , r.RCV_QTY
                   , r.UNIT_COST
                   , SUM(r.RCV_QTY) OVER (PARTITION BY r.ITEM_NO, r.WH_CD ORDER BY r.RCV_DT DESC, r.UNIT_COST, r.RCV_QTY ROWS UNBOUNDED PRECEDING) AS CUM_QTY
                FROM STOCK_RCV r
          ), RCV_TOT AS (
              SELECT
                     r.ITEM_NO
                   , r.WH_CD
                   , SUM(r.RCV_QTY) AS RCV_QTY
                FROM STOCK_RCV r
               GROUP BY
                     r.ITEM_NO
                   , r.WH_CD
          ), ALLOC AS (
              SELECT
                     o.ITEM_NO
                   , o.WH_CD
                   , c.RCV_DT
                   , c.UNIT_COST
                   , CASE WHEN c.CUM_QTY <= o.QTY THEN c.RCV_QTY ELSE o.QTY - (c.CUM_QTY - c.RCV_QTY) END AS QTY
                FROM STOCK_ONHAND o
                   , RCV_CUM c
               WHERE c.ITEM_NO = o.ITEM_NO
                 AND c.WH_CD = o.WH_CD
                 AND c.CUM_QTY - c.RCV_QTY < o.QTY
               UNION ALL
              SELECT
                     o.ITEM_NO
                   , o.WH_CD
                   , NULL
                   , NULL
                   , o.QTY - COALESCE(t.RCV_QTY, 0)
                FROM STOCK_ONHAND o
            LEFT JOIN RCV_TOT t
              ON o.ITEM_NO = t.ITEM_NO
                   AND o.WH_CD = t.WH_CD
               WHERE o.QTY > COALESCE(t.RCV_QTY, 0)
          ), DETAIL AS (
              SELECT
                     a.ITEM_NO
                   , a.WH_CD
                   , a.RCV_DT
                   , a.QTY
                   , a.UNIT_COST
                   , a.QTY * a.UNIT_COST AS AMT
                   , DATEDIFF(STR_TO_DATE(:baseDt, '%Y-%m-%d'), a.RCV_DT) AS AGE_DAYS
                   , CASE
                          WHEN a.RCV_DT IS NULL THEN 'UNKNOWN'
                          WHEN DATEDIFF(STR_TO_DATE(:baseDt, '%Y-%m-%d'), a.RCV_DT) <= 30 THEN 'D000_030'
                          WHEN DATEDIFF(STR_TO_DATE(:baseDt, '%Y-%m-%d'), a.RCV_DT) <= 90 THEN 'D031_090'
                          WHEN DATEDIFF(STR_TO_DATE(:baseDt, '%Y-%m-%d'), a.RCV_DT) <= 180 THEN 'D091_180'
                          WHEN DATEDIFF(STR_TO_DATE(:baseDt, '%Y-%m-%d'), a.RCV_DT) <= 365 THEN 'D181_365'
                          ELSE 'D366_OVER'
                     END AS AGE_BUCKET
                FROM ALLOC a
          )
          SELECT
                 d.ITEM_NO
               , d.WH_CD
               , d.QTY AS UNKNOWN_QTY
            FROM DETAIL d
           WHERE d.AGE_BUCKET = 'UNKNOWN'
           ORDER BY
                 d.QTY DESC
               , d.ITEM_NO
               , d.WH_CD"""),
      Map.entry("결재 단계 상세 (걸린 영업일 · 지연, 팝업)",
          """
          -- [기준]
          -- 1. 대상 문서: 기안 시각(DRAFT_TS)이 :fromDt ~ :toDt 안. 반려 뒤 다시 올리면 상신 회차(SUBMIT_NO)가 늘어난다.
          -- 2. 단계 상태: 처리됨(ACT_CD 있음) / 대기(처리 안 됐고 첫 순번이거나 같은 회차 앞 순번이 승인) / 시작 전(그 밖, 시간 계산 안 함).
          -- 3. 단계 시작 = 같은 문서에서 그보다 앞서 처리된 마지막 시각(반려 뒤 재상신 첫 순번은 반려 시각), 없으면 기안 시각.
          -- 4. 걸린 영업일 = 시작일 다음 날부터 처리일(대기는 기준일 :baseDt)까지 영업일 달력(WORK_CAL.WORK_YN = 1)의 날 수. 같은 날 처리는 0.
          -- 5. 기한: 단계마다 :slaDays 영업일. 넘으면 지연. 실제 처리자 = 위임자(DELEGATE_ID)가 있으면 그 사람.
          -- 6. 문서 판정은 마지막 상신 회차만: 반려(REJECT 있음) / 완료(모든 순번 승인) / 진행.
          WITH STEPS AS (
              SELECT
                     a.DOC_ID
                   , o.DEPT_CD
                   , o.DOC_TYPE
                   , o.DRAFT_TS
                   , a.SUBMIT_NO
                   , a.SEQ
                   , a.APPROVER_ID
                   , COALESCE(a.DELEGATE_ID, a.APPROVER_ID) AS ACTOR_ID
                   , a.ACT_CD
                   , a.ACT_TS
                   , MAX(a.ACT_TS) OVER (PARTITION BY a.DOC_ID ORDER BY a.SUBMIT_NO, a.SEQ ROWS BETWEEN UNBOUNDED PRECEDING AND 1 PRECEDING) AS PREV_TS
                   , LAG(a.ACT_CD) OVER (PARTITION BY a.DOC_ID, a.SUBMIT_NO ORDER BY a.SEQ) AS PREV_ACT_CD
                   , MAX(a.SUBMIT_NO) OVER (PARTITION BY a.DOC_ID) AS LAST_SUBMIT_NO
                FROM APPR_DOC o
                   , APPR_LINE a
               WHERE a.DOC_ID = o.DOC_ID
                 AND o.DRAFT_TS >= STR_TO_DATE(:fromDt, '%Y-%m-%d')
                 AND o.DRAFT_TS < STR_TO_DATE(:toDt, '%Y-%m-%d') + INTERVAL 1 DAY
          ), STATED AS (
              SELECT
                     s.DOC_ID
                   , s.DEPT_CD
                   , s.DOC_TYPE
                   , s.DRAFT_TS
                   , s.SUBMIT_NO
                   , s.LAST_SUBMIT_NO
                   , s.SEQ
                   , s.APPROVER_ID
                   , s.ACTOR_ID
                   , s.ACT_CD
                   , s.ACT_TS
                   , COALESCE(s.PREV_TS, s.DRAFT_TS) AS START_TS
                   , CASE
                          WHEN s.ACT_CD IS NOT NULL THEN 'DONE'
                          WHEN s.SEQ = 1 OR s.PREV_ACT_CD = 'APPROVE' THEN 'WAIT'
                          ELSE 'NONE'
                     END AS STEP_STATE
                   , (SELECT
                             COUNT(*)
                        FROM WORK_CAL c
                       WHERE c.WORK_YN = 1
                         AND c.CAL_DT > CAST(COALESCE(s.PREV_TS, s.DRAFT_TS) AS DATE)
                         AND c.CAL_DT <= COALESCE(CAST(s.ACT_TS AS DATE), STR_TO_DATE(:baseDt, '%Y-%m-%d'))) AS BIZ_DAYS
                FROM STEPS s
          ), DETAIL AS (
              SELECT
                     t.DOC_ID
                   , t.DEPT_CD
                   , t.DOC_TYPE
                   , t.DRAFT_TS
                   , t.SUBMIT_NO
                   , t.LAST_SUBMIT_NO
                   , t.SEQ
                   , t.APPROVER_ID
                   , t.ACTOR_ID
                   , t.ACT_CD
                   , t.START_TS
                   , t.ACT_TS
                   , t.STEP_STATE
                   , CASE WHEN t.STEP_STATE = 'NONE' THEN NULL ELSE t.BIZ_DAYS END AS BIZ_DAYS
                   , CASE WHEN t.STEP_STATE <> 'NONE' AND t.BIZ_DAYS > COALESCE(:slaDays, 2) THEN 'Y' ELSE 'N' END AS LATE_YN
                FROM STATED t
          ), DOCS AS (
              SELECT
                     x.DOC_ID
                   , x.DEPT_CD
                   , x.DOC_TYPE
                   , x.DRAFT_TS
                   , MAX(x.LAST_SUBMIT_NO) AS SUBMIT_CNT
                   , CASE
                          WHEN SUM(CASE WHEN x.SUBMIT_NO = x.LAST_SUBMIT_NO AND x.ACT_CD = 'REJECT' THEN 1 ELSE 0 END) > 0 THEN 'REJECTED'
                          WHEN SUM(CASE WHEN x.SUBMIT_NO = x.LAST_SUBMIT_NO AND (x.ACT_CD IS NULL OR x.ACT_CD <> 'APPROVE') THEN 1 ELSE 0 END) = 0 THEN 'DONE'
                          ELSE 'IN_PROGRESS'
                     END AS DOC_STATE
                   , MAX(CASE WHEN x.SUBMIT_NO = x.LAST_SUBMIT_NO THEN x.LATE_YN END) AS LATE_YN
                   , MAX(x.ACT_TS) AS LAST_ACT_TS
                FROM DETAIL x
               GROUP BY
                     x.DOC_ID
                   , x.DEPT_CD
                   , x.DOC_TYPE
                   , x.DRAFT_TS
          )
          SELECT
                 t.DOC_ID
               , t.DEPT_CD
               , t.SUBMIT_NO
               , t.SEQ
               , t.APPROVER_ID
               , t.ACTOR_ID
               , t.STEP_STATE
               , t.ACT_CD
               , t.START_TS
               , t.ACT_TS
               , t.BIZ_DAYS
               , t.LATE_YN
            FROM DETAIL t
           WHERE (:actorId IS NULL OR t.ACTOR_ID = :actorId)
             AND (:docId IS NULL OR t.DOC_ID = :docId)
             AND (:lateYn IS NULL OR t.LATE_YN = :lateYn)
           ORDER BY
                 t.DOC_ID
               , t.SUBMIT_NO
               , t.SEQ"""),
      Map.entry("부서별 문서 현황 (완료 · 진행 · 반려 · 지연, + 합계 줄)",
          """
          -- [기준]
          -- 1. 대상 문서: 기안 시각(DRAFT_TS)이 :fromDt ~ :toDt 안. 반려 뒤 다시 올리면 상신 회차(SUBMIT_NO)가 늘어난다.
          -- 2. 단계 상태: 처리됨(ACT_CD 있음) / 대기(처리 안 됐고 첫 순번이거나 같은 회차 앞 순번이 승인) / 시작 전(그 밖, 시간 계산 안 함).
          -- 3. 단계 시작 = 같은 문서에서 그보다 앞서 처리된 마지막 시각(반려 뒤 재상신 첫 순번은 반려 시각), 없으면 기안 시각.
          -- 4. 걸린 영업일 = 시작일 다음 날부터 처리일(대기는 기준일 :baseDt)까지 영업일 달력(WORK_CAL.WORK_YN = 1)의 날 수. 같은 날 처리는 0.
          -- 5. 기한: 단계마다 :slaDays 영업일. 넘으면 지연. 실제 처리자 = 위임자(DELEGATE_ID)가 있으면 그 사람.
          -- 6. 문서 판정은 마지막 상신 회차만: 반려(REJECT 있음) / 완료(모든 순번 승인) / 진행.
          WITH STEPS AS (
              SELECT
                     a.DOC_ID
                   , o.DEPT_CD
                   , o.DOC_TYPE
                   , o.DRAFT_TS
                   , a.SUBMIT_NO
                   , a.SEQ
                   , a.APPROVER_ID
                   , COALESCE(a.DELEGATE_ID, a.APPROVER_ID) AS ACTOR_ID
                   , a.ACT_CD
                   , a.ACT_TS
                   , MAX(a.ACT_TS) OVER (PARTITION BY a.DOC_ID ORDER BY a.SUBMIT_NO, a.SEQ ROWS BETWEEN UNBOUNDED PRECEDING AND 1 PRECEDING) AS PREV_TS
                   , LAG(a.ACT_CD) OVER (PARTITION BY a.DOC_ID, a.SUBMIT_NO ORDER BY a.SEQ) AS PREV_ACT_CD
                   , MAX(a.SUBMIT_NO) OVER (PARTITION BY a.DOC_ID) AS LAST_SUBMIT_NO
                FROM APPR_DOC o
                   , APPR_LINE a
               WHERE a.DOC_ID = o.DOC_ID
                 AND o.DRAFT_TS >= STR_TO_DATE(:fromDt, '%Y-%m-%d')
                 AND o.DRAFT_TS < STR_TO_DATE(:toDt, '%Y-%m-%d') + INTERVAL 1 DAY
          ), STATED AS (
              SELECT
                     s.DOC_ID
                   , s.DEPT_CD
                   , s.DOC_TYPE
                   , s.DRAFT_TS
                   , s.SUBMIT_NO
                   , s.LAST_SUBMIT_NO
                   , s.SEQ
                   , s.APPROVER_ID
                   , s.ACTOR_ID
                   , s.ACT_CD
                   , s.ACT_TS
                   , COALESCE(s.PREV_TS, s.DRAFT_TS) AS START_TS
                   , CASE
                          WHEN s.ACT_CD IS NOT NULL THEN 'DONE'
                          WHEN s.SEQ = 1 OR s.PREV_ACT_CD = 'APPROVE' THEN 'WAIT'
                          ELSE 'NONE'
                     END AS STEP_STATE
                   , (SELECT
                             COUNT(*)
                        FROM WORK_CAL c
                       WHERE c.WORK_YN = 1
                         AND c.CAL_DT > CAST(COALESCE(s.PREV_TS, s.DRAFT_TS) AS DATE)
                         AND c.CAL_DT <= COALESCE(CAST(s.ACT_TS AS DATE), STR_TO_DATE(:baseDt, '%Y-%m-%d'))) AS BIZ_DAYS
                FROM STEPS s
          ), DETAIL AS (
              SELECT
                     t.DOC_ID
                   , t.DEPT_CD
                   , t.DOC_TYPE
                   , t.DRAFT_TS
                   , t.SUBMIT_NO
                   , t.LAST_SUBMIT_NO
                   , t.SEQ
                   , t.APPROVER_ID
                   , t.ACTOR_ID
                   , t.ACT_CD
                   , t.START_TS
                   , t.ACT_TS
                   , t.STEP_STATE
                   , CASE WHEN t.STEP_STATE = 'NONE' THEN NULL ELSE t.BIZ_DAYS END AS BIZ_DAYS
                   , CASE WHEN t.STEP_STATE <> 'NONE' AND t.BIZ_DAYS > COALESCE(:slaDays, 2) THEN 'Y' ELSE 'N' END AS LATE_YN
                FROM STATED t
          ), DOCS AS (
              SELECT
                     x.DOC_ID
                   , x.DEPT_CD
                   , x.DOC_TYPE
                   , x.DRAFT_TS
                   , MAX(x.LAST_SUBMIT_NO) AS SUBMIT_CNT
                   , CASE
                          WHEN SUM(CASE WHEN x.SUBMIT_NO = x.LAST_SUBMIT_NO AND x.ACT_CD = 'REJECT' THEN 1 ELSE 0 END) > 0 THEN 'REJECTED'
                          WHEN SUM(CASE WHEN x.SUBMIT_NO = x.LAST_SUBMIT_NO AND (x.ACT_CD IS NULL OR x.ACT_CD <> 'APPROVE') THEN 1 ELSE 0 END) = 0 THEN 'DONE'
                          ELSE 'IN_PROGRESS'
                     END AS DOC_STATE
                   , MAX(CASE WHEN x.SUBMIT_NO = x.LAST_SUBMIT_NO THEN x.LATE_YN END) AS LATE_YN
                   , MAX(x.ACT_TS) AS LAST_ACT_TS
                FROM DETAIL x
               GROUP BY
                     x.DOC_ID
                   , x.DEPT_CD
                   , x.DOC_TYPE
                   , x.DRAFT_TS
          )
          SELECT
                 'ROW' AS ROW_KIND
               , w.DEPT_CD
               , COUNT(*) AS DOC_CNT
               , SUM(CASE WHEN w.DOC_STATE = 'DONE' THEN 1 ELSE 0 END) AS DONE_CNT
               , SUM(CASE WHEN w.DOC_STATE = 'IN_PROGRESS' THEN 1 ELSE 0 END) AS IN_PROGRESS_CNT
               , SUM(CASE WHEN w.DOC_STATE = 'REJECTED' THEN 1 ELSE 0 END) AS REJECTED_CNT
               , SUM(CASE WHEN w.LATE_YN = 'Y' THEN 1 ELSE 0 END) AS LATE_DOC_CNT
               , ROUND(100.0 * SUM(CASE WHEN w.LATE_YN = 'Y' THEN 1 ELSE 0 END) / COUNT(*), 1) AS LATE_PCT
               , SUM(CASE WHEN w.SUBMIT_CNT > 1 THEN 1 ELSE 0 END) AS RESUBMIT_DOC_CNT
            FROM DOCS w
           GROUP BY
                 w.DEPT_CD
           UNION ALL
          SELECT
                 'SUM'
               , '합계'
               , COUNT(*) AS DOC_CNT
               , SUM(CASE WHEN w.DOC_STATE = 'DONE' THEN 1 ELSE 0 END) AS DONE_CNT
               , SUM(CASE WHEN w.DOC_STATE = 'IN_PROGRESS' THEN 1 ELSE 0 END) AS IN_PROGRESS_CNT
               , SUM(CASE WHEN w.DOC_STATE = 'REJECTED' THEN 1 ELSE 0 END) AS REJECTED_CNT
               , SUM(CASE WHEN w.LATE_YN = 'Y' THEN 1 ELSE 0 END) AS LATE_DOC_CNT
               , ROUND(100.0 * SUM(CASE WHEN w.LATE_YN = 'Y' THEN 1 ELSE 0 END) / COUNT(*), 1) AS LATE_PCT
               , SUM(CASE WHEN w.SUBMIT_CNT > 1 THEN 1 ELSE 0 END) AS RESUBMIT_DOC_CNT
            FROM DOCS w
          HAVING COUNT(*) > 0
           ORDER BY
                 1 DESC
               , 2"""),
      Map.entry("결재자별 지연 순위 (위임 결재는 실제 처리자로)",
          """
          -- [기준]
          -- 1. 대상 문서: 기안 시각(DRAFT_TS)이 :fromDt ~ :toDt 안. 반려 뒤 다시 올리면 상신 회차(SUBMIT_NO)가 늘어난다.
          -- 2. 단계 상태: 처리됨(ACT_CD 있음) / 대기(처리 안 됐고 첫 순번이거나 같은 회차 앞 순번이 승인) / 시작 전(그 밖, 시간 계산 안 함).
          -- 3. 단계 시작 = 같은 문서에서 그보다 앞서 처리된 마지막 시각(반려 뒤 재상신 첫 순번은 반려 시각), 없으면 기안 시각.
          -- 4. 걸린 영업일 = 시작일 다음 날부터 처리일(대기는 기준일 :baseDt)까지 영업일 달력(WORK_CAL.WORK_YN = 1)의 날 수. 같은 날 처리는 0.
          -- 5. 기한: 단계마다 :slaDays 영업일. 넘으면 지연. 실제 처리자 = 위임자(DELEGATE_ID)가 있으면 그 사람.
          -- 6. 문서 판정은 마지막 상신 회차만: 반려(REJECT 있음) / 완료(모든 순번 승인) / 진행.
          WITH STEPS AS (
              SELECT
                     a.DOC_ID
                   , o.DEPT_CD
                   , o.DOC_TYPE
                   , o.DRAFT_TS
                   , a.SUBMIT_NO
                   , a.SEQ
                   , a.APPROVER_ID
                   , COALESCE(a.DELEGATE_ID, a.APPROVER_ID) AS ACTOR_ID
                   , a.ACT_CD
                   , a.ACT_TS
                   , MAX(a.ACT_TS) OVER (PARTITION BY a.DOC_ID ORDER BY a.SUBMIT_NO, a.SEQ ROWS BETWEEN UNBOUNDED PRECEDING AND 1 PRECEDING) AS PREV_TS
                   , LAG(a.ACT_CD) OVER (PARTITION BY a.DOC_ID, a.SUBMIT_NO ORDER BY a.SEQ) AS PREV_ACT_CD
                   , MAX(a.SUBMIT_NO) OVER (PARTITION BY a.DOC_ID) AS LAST_SUBMIT_NO
                FROM APPR_DOC o
                   , APPR_LINE a
               WHERE a.DOC_ID = o.DOC_ID
                 AND o.DRAFT_TS >= STR_TO_DATE(:fromDt, '%Y-%m-%d')
                 AND o.DRAFT_TS < STR_TO_DATE(:toDt, '%Y-%m-%d') + INTERVAL 1 DAY
          ), STATED AS (
              SELECT
                     s.DOC_ID
                   , s.DEPT_CD
                   , s.DOC_TYPE
                   , s.DRAFT_TS
                   , s.SUBMIT_NO
                   , s.LAST_SUBMIT_NO
                   , s.SEQ
                   , s.APPROVER_ID
                   , s.ACTOR_ID
                   , s.ACT_CD
                   , s.ACT_TS
                   , COALESCE(s.PREV_TS, s.DRAFT_TS) AS START_TS
                   , CASE
                          WHEN s.ACT_CD IS NOT NULL THEN 'DONE'
                          WHEN s.SEQ = 1 OR s.PREV_ACT_CD = 'APPROVE' THEN 'WAIT'
                          ELSE 'NONE'
                     END AS STEP_STATE
                   , (SELECT
                             COUNT(*)
                        FROM WORK_CAL c
                       WHERE c.WORK_YN = 1
                         AND c.CAL_DT > CAST(COALESCE(s.PREV_TS, s.DRAFT_TS) AS DATE)
                         AND c.CAL_DT <= COALESCE(CAST(s.ACT_TS AS DATE), STR_TO_DATE(:baseDt, '%Y-%m-%d'))) AS BIZ_DAYS
                FROM STEPS s
          ), DETAIL AS (
              SELECT
                     t.DOC_ID
                   , t.DEPT_CD
                   , t.DOC_TYPE
                   , t.DRAFT_TS
                   , t.SUBMIT_NO
                   , t.LAST_SUBMIT_NO
                   , t.SEQ
                   , t.APPROVER_ID
                   , t.ACTOR_ID
                   , t.ACT_CD
                   , t.START_TS
                   , t.ACT_TS
                   , t.STEP_STATE
                   , CASE WHEN t.STEP_STATE = 'NONE' THEN NULL ELSE t.BIZ_DAYS END AS BIZ_DAYS
                   , CASE WHEN t.STEP_STATE <> 'NONE' AND t.BIZ_DAYS > COALESCE(:slaDays, 2) THEN 'Y' ELSE 'N' END AS LATE_YN
                FROM STATED t
          ), DOCS AS (
              SELECT
                     x.DOC_ID
                   , x.DEPT_CD
                   , x.DOC_TYPE
                   , x.DRAFT_TS
                   , MAX(x.LAST_SUBMIT_NO) AS SUBMIT_CNT
                   , CASE
                          WHEN SUM(CASE WHEN x.SUBMIT_NO = x.LAST_SUBMIT_NO AND x.ACT_CD = 'REJECT' THEN 1 ELSE 0 END) > 0 THEN 'REJECTED'
                          WHEN SUM(CASE WHEN x.SUBMIT_NO = x.LAST_SUBMIT_NO AND (x.ACT_CD IS NULL OR x.ACT_CD <> 'APPROVE') THEN 1 ELSE 0 END) = 0 THEN 'DONE'
                          ELSE 'IN_PROGRESS'
                     END AS DOC_STATE
                   , MAX(CASE WHEN x.SUBMIT_NO = x.LAST_SUBMIT_NO THEN x.LATE_YN END) AS LATE_YN
                   , MAX(x.ACT_TS) AS LAST_ACT_TS
                FROM DETAIL x
               GROUP BY
                     x.DOC_ID
                   , x.DEPT_CD
                   , x.DOC_TYPE
                   , x.DRAFT_TS
          )
          SELECT
                 t.ACTOR_ID
               , COUNT(*) AS STEP_CNT
               , SUM(CASE WHEN t.STEP_STATE = 'WAIT' THEN 1 ELSE 0 END) AS WAIT_CNT
               , SUM(CASE WHEN t.LATE_YN = 'Y' THEN 1 ELSE 0 END) AS LATE_CNT
               , ROUND(AVG(t.BIZ_DAYS), 1) AS AVG_BIZ_DAYS
               , MAX(t.BIZ_DAYS) AS MAX_BIZ_DAYS
               , SUM(CASE WHEN t.ACTOR_ID <> t.APPROVER_ID THEN 1 ELSE 0 END) AS DELEGATED_CNT
               , RANK() OVER (ORDER BY SUM(CASE WHEN t.LATE_YN = 'Y' THEN 1 ELSE 0 END) DESC) AS LATE_RANK
            FROM DETAIL t
           WHERE t.STEP_STATE <> 'NONE'
           GROUP BY
                 t.ACTOR_ID
           ORDER BY
                 LATE_RANK
               , t.ACTOR_ID"""),
      Map.entry("문서 유형별 처리 영업일 (완료 문서, 기안 → 마지막 승인)",
          """
          -- [기준]
          -- 1. 대상 문서: 기안 시각(DRAFT_TS)이 :fromDt ~ :toDt 안. 반려 뒤 다시 올리면 상신 회차(SUBMIT_NO)가 늘어난다.
          -- 2. 단계 상태: 처리됨(ACT_CD 있음) / 대기(처리 안 됐고 첫 순번이거나 같은 회차 앞 순번이 승인) / 시작 전(그 밖, 시간 계산 안 함).
          -- 3. 단계 시작 = 같은 문서에서 그보다 앞서 처리된 마지막 시각(반려 뒤 재상신 첫 순번은 반려 시각), 없으면 기안 시각.
          -- 4. 걸린 영업일 = 시작일 다음 날부터 처리일(대기는 기준일 :baseDt)까지 영업일 달력(WORK_CAL.WORK_YN = 1)의 날 수. 같은 날 처리는 0.
          -- 5. 기한: 단계마다 :slaDays 영업일. 넘으면 지연. 실제 처리자 = 위임자(DELEGATE_ID)가 있으면 그 사람.
          -- 6. 문서 판정은 마지막 상신 회차만: 반려(REJECT 있음) / 완료(모든 순번 승인) / 진행.
          WITH STEPS AS (
              SELECT
                     a.DOC_ID
                   , o.DEPT_CD
                   , o.DOC_TYPE
                   , o.DRAFT_TS
                   , a.SUBMIT_NO
                   , a.SEQ
                   , a.APPROVER_ID
                   , COALESCE(a.DELEGATE_ID, a.APPROVER_ID) AS ACTOR_ID
                   , a.ACT_CD
                   , a.ACT_TS
                   , MAX(a.ACT_TS) OVER (PARTITION BY a.DOC_ID ORDER BY a.SUBMIT_NO, a.SEQ ROWS BETWEEN UNBOUNDED PRECEDING AND 1 PRECEDING) AS PREV_TS
                   , LAG(a.ACT_CD) OVER (PARTITION BY a.DOC_ID, a.SUBMIT_NO ORDER BY a.SEQ) AS PREV_ACT_CD
                   , MAX(a.SUBMIT_NO) OVER (PARTITION BY a.DOC_ID) AS LAST_SUBMIT_NO
                FROM APPR_DOC o
                   , APPR_LINE a
               WHERE a.DOC_ID = o.DOC_ID
                 AND o.DRAFT_TS >= STR_TO_DATE(:fromDt, '%Y-%m-%d')
                 AND o.DRAFT_TS < STR_TO_DATE(:toDt, '%Y-%m-%d') + INTERVAL 1 DAY
          ), STATED AS (
              SELECT
                     s.DOC_ID
                   , s.DEPT_CD
                   , s.DOC_TYPE
                   , s.DRAFT_TS
                   , s.SUBMIT_NO
                   , s.LAST_SUBMIT_NO
                   , s.SEQ
                   , s.APPROVER_ID
                   , s.ACTOR_ID
                   , s.ACT_CD
                   , s.ACT_TS
                   , COALESCE(s.PREV_TS, s.DRAFT_TS) AS START_TS
                   , CASE
                          WHEN s.ACT_CD IS NOT NULL THEN 'DONE'
                          WHEN s.SEQ = 1 OR s.PREV_ACT_CD = 'APPROVE' THEN 'WAIT'
                          ELSE 'NONE'
                     END AS STEP_STATE
                   , (SELECT
                             COUNT(*)
                        FROM WORK_CAL c
                       WHERE c.WORK_YN = 1
                         AND c.CAL_DT > CAST(COALESCE(s.PREV_TS, s.DRAFT_TS) AS DATE)
                         AND c.CAL_DT <= COALESCE(CAST(s.ACT_TS AS DATE), STR_TO_DATE(:baseDt, '%Y-%m-%d'))) AS BIZ_DAYS
                FROM STEPS s
          ), DETAIL AS (
              SELECT
                     t.DOC_ID
                   , t.DEPT_CD
                   , t.DOC_TYPE
                   , t.DRAFT_TS
                   , t.SUBMIT_NO
                   , t.LAST_SUBMIT_NO
                   , t.SEQ
                   , t.APPROVER_ID
                   , t.ACTOR_ID
                   , t.ACT_CD
                   , t.START_TS
                   , t.ACT_TS
                   , t.STEP_STATE
                   , CASE WHEN t.STEP_STATE = 'NONE' THEN NULL ELSE t.BIZ_DAYS END AS BIZ_DAYS
                   , CASE WHEN t.STEP_STATE <> 'NONE' AND t.BIZ_DAYS > COALESCE(:slaDays, 2) THEN 'Y' ELSE 'N' END AS LATE_YN
                FROM STATED t
          ), DOCS AS (
              SELECT
                     x.DOC_ID
                   , x.DEPT_CD
                   , x.DOC_TYPE
                   , x.DRAFT_TS
                   , MAX(x.LAST_SUBMIT_NO) AS SUBMIT_CNT
                   , CASE
                          WHEN SUM(CASE WHEN x.SUBMIT_NO = x.LAST_SUBMIT_NO AND x.ACT_CD = 'REJECT' THEN 1 ELSE 0 END) > 0 THEN 'REJECTED'
                          WHEN SUM(CASE WHEN x.SUBMIT_NO = x.LAST_SUBMIT_NO AND (x.ACT_CD IS NULL OR x.ACT_CD <> 'APPROVE') THEN 1 ELSE 0 END) = 0 THEN 'DONE'
                          ELSE 'IN_PROGRESS'
                     END AS DOC_STATE
                   , MAX(CASE WHEN x.SUBMIT_NO = x.LAST_SUBMIT_NO THEN x.LATE_YN END) AS LATE_YN
                   , MAX(x.ACT_TS) AS LAST_ACT_TS
                FROM DETAIL x
               GROUP BY
                     x.DOC_ID
                   , x.DEPT_CD
                   , x.DOC_TYPE
                   , x.DRAFT_TS
          ), DONE_DAYS AS (
              SELECT
                     w.DOC_TYPE
                   , w.DOC_ID
                   , (SELECT
                             COUNT(*)
                        FROM WORK_CAL c
                       WHERE c.WORK_YN = 1
                         AND c.CAL_DT > CAST(w.DRAFT_TS AS DATE)
                         AND c.CAL_DT <= CAST(w.LAST_ACT_TS AS DATE)) AS BIZ_DAYS
                FROM DOCS w
               WHERE w.DOC_STATE = 'DONE'
          )
          SELECT
                 x.DOC_TYPE
               , COUNT(*) AS DOC_CNT
               , ROUND(AVG(x.BIZ_DAYS), 1) AS AVG_BIZ_DAYS
               , MIN(x.BIZ_DAYS) AS MIN_BIZ_DAYS
               , MAX(x.BIZ_DAYS) AS MAX_BIZ_DAYS
            FROM DONE_DAYS x
           GROUP BY
                 x.DOC_TYPE
           ORDER BY
                 x.DOC_TYPE"""),
      Map.entry("점검: 앞 순번이 안 끝났는데 뒤 순번이 처리된 결재",
          """
          -- [기준]
          -- 1. 대상 문서: 기안 시각(DRAFT_TS)이 :fromDt ~ :toDt 안. 반려 뒤 다시 올리면 상신 회차(SUBMIT_NO)가 늘어난다.
          -- 2. 단계 상태: 처리됨(ACT_CD 있음) / 대기(처리 안 됐고 첫 순번이거나 같은 회차 앞 순번이 승인) / 시작 전(그 밖, 시간 계산 안 함).
          SELECT
                 b.DOC_ID
               , b.SUBMIT_NO
               , b.SEQ
               , b.ACT_CD
               , b.ACT_TS
               , a.SEQ AS PREV_SEQ
               , a.ACT_CD AS PREV_ACT_CD
            FROM APPR_LINE a
               , APPR_LINE b
           WHERE b.DOC_ID = a.DOC_ID
             AND b.SUBMIT_NO = a.SUBMIT_NO
             AND b.SEQ = a.SEQ + 1
             AND b.ACT_CD IS NOT NULL
             AND (a.ACT_CD IS NULL OR a.ACT_CD <> 'APPROVE')
           ORDER BY
                 b.DOC_ID
               , b.SUBMIT_NO
               , b.SEQ"""),
      Map.entry("정전개 (기준일 유효 BOM · 손실률 · 팬텀 건너뜀)",
          """
          -- [기준]
          -- 1. 기준일(:baseDt)에 유효한 BOM 줄만: VALID_FROM <= 기준일 < VALID_TO (VALID_TO 가 비면 끝없음).
          -- 2. 사용 중지 품목(ITEM.USE_YN = 0)은 자품목에서 빼고 그 아래로도 내려가지 않는다.
          -- 3. 소요량 = 상위 소요량 × QTY_PER ÷ (1 − LOSS_RATE). 단계마다 소수 6자리로 맞춘다.
          -- 4. 팬텀(ITEM_TYPE = 'PH')은 목록에 보이지 않지만 그 아래는 펼친다.
          -- 5. 최대 10단계, 같은 경로에 이미 나온 품목이 다시 나오면(순환) 그 줄에서 멈춘다.
          WITH RECURSIVE TREE (ROOT_NO, LVL, PARENT_NO, ITEM_NO, QTY_PER, PATH, REQ_QTY) AS (
              SELECT
                     b.PARENT_NO
                   , 1
                   , b.PARENT_NO
                   , b.CHILD_NO
                   , b.QTY_PER
                   , CAST(CONCAT('/', b.PARENT_NO, '/', b.CHILD_NO, '/') AS CHAR(4000))
                   , CAST(COALESCE(:qty, 1) * b.QTY_PER / (1 - b.LOSS_RATE) AS DECIMAL(18, 6))
                FROM ITEM r
                   , BOM b
                   , ITEM c
               WHERE r.ITEM_NO = :topNo
                 AND b.PARENT_NO = r.ITEM_NO
                 AND c.ITEM_NO = b.CHILD_NO
                 AND c.USE_YN = 1
                 AND b.VALID_FROM <= STR_TO_DATE(:baseDt, '%Y-%m-%d')
                 AND (b.VALID_TO IS NULL OR b.VALID_TO > STR_TO_DATE(:baseDt, '%Y-%m-%d'))
               UNION ALL
              SELECT
                     t.ROOT_NO
                   , t.LVL + 1
                   , b.PARENT_NO
                   , b.CHILD_NO
                   , b.QTY_PER
                   , CAST(CONCAT(t.PATH, b.CHILD_NO, '/') AS CHAR(4000))
                   , CAST(t.REQ_QTY * b.QTY_PER / (1 - b.LOSS_RATE) AS DECIMAL(18, 6))
                FROM TREE t
                   , BOM b
                   , ITEM c
               WHERE b.PARENT_NO = t.ITEM_NO
                 AND c.ITEM_NO = b.CHILD_NO
                 AND c.USE_YN = 1
                 AND b.VALID_FROM <= STR_TO_DATE(:baseDt, '%Y-%m-%d')
                 AND (b.VALID_TO IS NULL OR b.VALID_TO > STR_TO_DATE(:baseDt, '%Y-%m-%d'))
                 AND t.LVL < 10
                 AND t.PATH NOT LIKE CONCAT('%/', b.CHILD_NO, '/%')
          )
          SELECT
                 t.LVL
               , t.PARENT_NO
               , t.ITEM_NO
               , i.ITEM_NAME
               , i.PROC_TYPE
               , t.QTY_PER
               , ROUND(t.REQ_QTY, 3) AS REQ_QTY
               , t.PATH
            FROM TREE t
               , ITEM i
           WHERE i.ITEM_NO = t.ITEM_NO
             AND i.ITEM_TYPE <> 'PH'
           ORDER BY
                 t.PATH"""),
      Map.entry("구매품 총소요량 (같은 품목은 경로를 합쳐서)",
          """
          -- [기준]
          -- 1. 기준일(:baseDt)에 유효한 BOM 줄만: VALID_FROM <= 기준일 < VALID_TO (VALID_TO 가 비면 끝없음).
          -- 2. 사용 중지 품목(ITEM.USE_YN = 0)은 자품목에서 빼고 그 아래로도 내려가지 않는다.
          -- 3. 소요량 = 상위 소요량 × QTY_PER ÷ (1 − LOSS_RATE). 단계마다 소수 6자리로 맞춘다.
          -- 4. 팬텀(ITEM_TYPE = 'PH')은 목록에 보이지 않지만 그 아래는 펼친다.
          -- 5. 최대 10단계, 같은 경로에 이미 나온 품목이 다시 나오면(순환) 그 줄에서 멈춘다.
          WITH RECURSIVE TREE (ROOT_NO, LVL, PARENT_NO, ITEM_NO, QTY_PER, PATH, REQ_QTY) AS (
              SELECT
                     b.PARENT_NO
                   , 1
                   , b.PARENT_NO
                   , b.CHILD_NO
                   , b.QTY_PER
                   , CAST(CONCAT('/', b.PARENT_NO, '/', b.CHILD_NO, '/') AS CHAR(4000))
                   , CAST(COALESCE(:qty, 1) * b.QTY_PER / (1 - b.LOSS_RATE) AS DECIMAL(18, 6))
                FROM ITEM r
                   , BOM b
                   , ITEM c
               WHERE r.ITEM_NO = :topNo
                 AND b.PARENT_NO = r.ITEM_NO
                 AND c.ITEM_NO = b.CHILD_NO
                 AND c.USE_YN = 1
                 AND b.VALID_FROM <= STR_TO_DATE(:baseDt, '%Y-%m-%d')
                 AND (b.VALID_TO IS NULL OR b.VALID_TO > STR_TO_DATE(:baseDt, '%Y-%m-%d'))
               UNION ALL
              SELECT
                     t.ROOT_NO
                   , t.LVL + 1
                   , b.PARENT_NO
                   , b.CHILD_NO
                   , b.QTY_PER
                   , CAST(CONCAT(t.PATH, b.CHILD_NO, '/') AS CHAR(4000))
                   , CAST(t.REQ_QTY * b.QTY_PER / (1 - b.LOSS_RATE) AS DECIMAL(18, 6))
                FROM TREE t
                   , BOM b
                   , ITEM c
               WHERE b.PARENT_NO = t.ITEM_NO
                 AND c.ITEM_NO = b.CHILD_NO
                 AND c.USE_YN = 1
                 AND b.VALID_FROM <= STR_TO_DATE(:baseDt, '%Y-%m-%d')
                 AND (b.VALID_TO IS NULL OR b.VALID_TO > STR_TO_DATE(:baseDt, '%Y-%m-%d'))
                 AND t.LVL < 10
                 AND t.PATH NOT LIKE CONCAT('%/', b.CHILD_NO, '/%')
          )
          SELECT
                 t.ITEM_NO
               , i.ITEM_NAME
               , COUNT(*) AS PATH_CNT
               , ROUND(SUM(t.REQ_QTY), 3) AS TOTAL_REQ_QTY
            FROM TREE t
               , ITEM i
           WHERE i.ITEM_NO = t.ITEM_NO
             AND i.PROC_TYPE = 'BUY'
           GROUP BY
                 t.ITEM_NO
               , i.ITEM_NAME
           ORDER BY
                 t.ITEM_NO"""),
      Map.entry("생산 계획으로 부족 수량 (총소요 − 재고 − 발주 잔량)",
          """
          -- [기준]
          -- 1. 기준일(:baseDt)에 유효한 BOM 줄만: VALID_FROM <= 기준일 < VALID_TO (VALID_TO 가 비면 끝없음).
          -- 2. 사용 중지 품목(ITEM.USE_YN = 0)은 자품목에서 빼고 그 아래로도 내려가지 않는다.
          -- 3. 소요량 = 상위 소요량 × QTY_PER ÷ (1 − LOSS_RATE). 단계마다 소수 6자리로 맞춘다.
          -- 4. 팬텀(ITEM_TYPE = 'PH')은 목록에 보이지 않지만 그 아래는 펼친다.
          -- 5. 최대 10단계, 같은 경로에 이미 나온 품목이 다시 나오면(순환) 그 줄에서 멈춘다.
          -- 6. 총소요 = 기간 생산 계획 합 기준 소요량. 부족 = 총소요 − 재고(STOCK_QTY) − 발주 잔량(OPEN_PO_QTY), 0 보다 큰 것만.
          WITH RECURSIVE PLAN_SUM (ITEM_NO, PLAN_QTY) AS (
              SELECT
                     p.ITEM_NO
                   , SUM(p.PLAN_QTY)
                FROM PROD_PLAN p
               WHERE p.PLAN_DT BETWEEN STR_TO_DATE(:fromDt, '%Y-%m-%d') AND STR_TO_DATE(:toDt, '%Y-%m-%d')
               GROUP BY
                     p.ITEM_NO
          ), TREE (ROOT_NO, LVL, PARENT_NO, ITEM_NO, QTY_PER, PATH, REQ_QTY) AS (
              SELECT
                     r.ITEM_NO
                   , 1
                   , b.PARENT_NO
                   , b.CHILD_NO
                   , b.QTY_PER
                   , CAST(CONCAT('/', b.PARENT_NO, '/', b.CHILD_NO, '/') AS CHAR(4000))
                   , CAST(r.PLAN_QTY * b.QTY_PER / (1 - b.LOSS_RATE) AS DECIMAL(18, 6))
                FROM PLAN_SUM r
                   , BOM b
                   , ITEM c
               WHERE b.PARENT_NO = r.ITEM_NO
                 AND c.ITEM_NO = b.CHILD_NO
                 AND c.USE_YN = 1
                 AND b.VALID_FROM <= STR_TO_DATE(:baseDt, '%Y-%m-%d')
                 AND (b.VALID_TO IS NULL OR b.VALID_TO > STR_TO_DATE(:baseDt, '%Y-%m-%d'))
               UNION ALL
              SELECT
                     t.ROOT_NO
                   , t.LVL + 1
                   , b.PARENT_NO
                   , b.CHILD_NO
                   , b.QTY_PER
                   , CAST(CONCAT(t.PATH, b.CHILD_NO, '/') AS CHAR(4000))
                   , CAST(t.REQ_QTY * b.QTY_PER / (1 - b.LOSS_RATE) AS DECIMAL(18, 6))
                FROM TREE t
                   , BOM b
                   , ITEM c
               WHERE b.PARENT_NO = t.ITEM_NO
                 AND c.ITEM_NO = b.CHILD_NO
                 AND c.USE_YN = 1
                 AND b.VALID_FROM <= STR_TO_DATE(:baseDt, '%Y-%m-%d')
                 AND (b.VALID_TO IS NULL OR b.VALID_TO > STR_TO_DATE(:baseDt, '%Y-%m-%d'))
                 AND t.LVL < 10
                 AND t.PATH NOT LIKE CONCAT('%/', b.CHILD_NO, '/%')
          )
          SELECT
                 t.ITEM_NO
               , ROUND(SUM(t.REQ_QTY), 3) AS GROSS_QTY
               , MAX(s.STOCK_QTY) AS STOCK_QTY
               , MAX(s.OPEN_PO_QTY) AS OPEN_PO_QTY
               , ROUND(SUM(t.REQ_QTY) - MAX(s.STOCK_QTY) - MAX(s.OPEN_PO_QTY), 3) AS SHORT_QTY
            FROM TREE t
               , ITEM i
               , ITEM_STOCK s
           WHERE i.ITEM_NO = t.ITEM_NO
             AND s.ITEM_NO = t.ITEM_NO
             AND i.PROC_TYPE = 'BUY'
           GROUP BY
                 t.ITEM_NO
          HAVING SUM(t.REQ_QTY) - MAX(s.STOCK_QTY) - MAX(s.OPEN_PO_QTY) > 0
           ORDER BY
                 SHORT_QTY DESC
               , t.ITEM_NO"""),
      Map.entry("역전개 (이 부품이 들어가는 완제품까지, 기준일 유효)",
          """
          -- [기준]
          -- 1. 기준일(:baseDt)에 유효한 BOM 줄만: VALID_FROM <= 기준일 < VALID_TO (VALID_TO 가 비면 끝없음).
          -- 2. 사용 중지 품목(ITEM.USE_YN = 0)은 자품목에서 빼고 그 아래로도 내려가지 않는다.
          -- 3. 소요량 = 상위 소요량 × QTY_PER ÷ (1 − LOSS_RATE). 단계마다 소수 6자리로 맞춘다.
          -- 4. 팬텀(ITEM_TYPE = 'PH')은 목록에 보이지 않지만 그 아래는 펼친다.
          -- 5. 최대 10단계, 같은 경로에 이미 나온 품목이 다시 나오면(순환) 그 줄에서 멈춘다.
          WITH RECURSIVE UP (LVL, ITEM_NO, PATH, PER_QTY) AS (
              SELECT
                     1
                   , b.PARENT_NO
                   , CAST(CONCAT('/', b.CHILD_NO, '/', b.PARENT_NO, '/') AS CHAR(4000))
                   , CAST(b.QTY_PER / (1 - b.LOSS_RATE) AS DECIMAL(18, 6))
                FROM BOM b
                   , ITEM c
               WHERE b.CHILD_NO = :partNo
                 AND c.ITEM_NO = b.PARENT_NO
                 AND c.USE_YN = 1
                 AND b.VALID_FROM <= STR_TO_DATE(:baseDt, '%Y-%m-%d')
                 AND (b.VALID_TO IS NULL OR b.VALID_TO > STR_TO_DATE(:baseDt, '%Y-%m-%d'))
               UNION ALL
              SELECT
                     u.LVL + 1
                   , b.PARENT_NO
                   , CAST(CONCAT(u.PATH, b.PARENT_NO, '/') AS CHAR(4000))
                   , CAST(u.PER_QTY * b.QTY_PER / (1 - b.LOSS_RATE) AS DECIMAL(18, 6))
                FROM UP u
                   , BOM b
                   , ITEM c
               WHERE b.CHILD_NO = u.ITEM_NO
                 AND c.ITEM_NO = b.PARENT_NO
                 AND c.USE_YN = 1
                 AND b.VALID_FROM <= STR_TO_DATE(:baseDt, '%Y-%m-%d')
                 AND (b.VALID_TO IS NULL OR b.VALID_TO > STR_TO_DATE(:baseDt, '%Y-%m-%d'))
                 AND u.LVL < 10
                 AND u.PATH NOT LIKE CONCAT('%/', b.PARENT_NO, '/%')
          )
          SELECT
                 u.ITEM_NO AS TOP_NO
               , i.ITEM_NAME
               , u.LVL
               , ROUND(u.PER_QTY, 3) AS QTY_PER_TOP
               , u.PATH
            FROM UP u
               , ITEM i
           WHERE i.ITEM_NO = u.ITEM_NO
             AND NOT EXISTS (SELECT 1
                               FROM BOM p
                              WHERE p.CHILD_NO = u.ITEM_NO
                                AND p.VALID_FROM <= STR_TO_DATE(:baseDt, '%Y-%m-%d')
                                AND (p.VALID_TO IS NULL OR p.VALID_TO > STR_TO_DATE(:baseDt, '%Y-%m-%d')))
           ORDER BY
                 u.ITEM_NO
               , u.PATH"""),
      Map.entry("점검: 순환 BOM (A → B → A)",
          """
          -- [기준]
          -- 1. 기준일(:baseDt)에 유효한 BOM 줄만: VALID_FROM <= 기준일 < VALID_TO (VALID_TO 가 비면 끝없음).
          WITH RECURSIVE WALK (START_NO, ITEM_NO, PATH, LVL) AS (
              SELECT
                     b.PARENT_NO
                   , b.CHILD_NO
                   , CAST(CONCAT('/', b.PARENT_NO, '/', b.CHILD_NO, '/') AS CHAR(4000))
                   , 1
                FROM BOM b
               WHERE b.VALID_FROM <= STR_TO_DATE(:baseDt, '%Y-%m-%d')
                 AND (b.VALID_TO IS NULL OR b.VALID_TO > STR_TO_DATE(:baseDt, '%Y-%m-%d'))
               UNION ALL
              SELECT
                     w.START_NO
                   , b.CHILD_NO
                   , CAST(CONCAT(w.PATH, b.CHILD_NO, '/') AS CHAR(4000))
                   , w.LVL + 1
                FROM WALK w
                   , BOM b
               WHERE b.PARENT_NO = w.ITEM_NO
                 AND b.VALID_FROM <= STR_TO_DATE(:baseDt, '%Y-%m-%d')
                 AND (b.VALID_TO IS NULL OR b.VALID_TO > STR_TO_DATE(:baseDt, '%Y-%m-%d'))
                 AND w.LVL < 20
                 AND w.ITEM_NO <> w.START_NO
          )
          SELECT DISTINCT
                 w.START_NO
               , w.PATH
            FROM WALK w
           WHERE w.ITEM_NO = w.START_NO
           ORDER BY
                 w.START_NO"""),
      Map.entry("점검: 같은 부모 · 자식의 효력 기간이 겹친 BOM 줄",
          """
          -- [기준]
          -- 1. 기준일(:baseDt)에 유효한 BOM 줄만: VALID_FROM <= 기준일 < VALID_TO (VALID_TO 가 비면 끝없음).
          SELECT
                 a.PARENT_NO
               , a.CHILD_NO
               , a.QTY_PER AS A_QTY_PER
               , a.VALID_FROM AS A_FROM
               , a.VALID_TO AS A_TO
               , b.QTY_PER AS B_QTY_PER
               , b.VALID_FROM AS B_FROM
               , b.VALID_TO AS B_TO
            FROM BOM a
               , BOM b
           WHERE b.PARENT_NO = a.PARENT_NO
             AND b.CHILD_NO = a.CHILD_NO
             AND b.VALID_FROM > a.VALID_FROM
             AND (a.VALID_TO IS NULL OR a.VALID_TO > b.VALID_FROM)
           ORDER BY
                 a.PARENT_NO
               , a.CHILD_NO"""),
      Map.entry("발주 줄 매칭 판정 상세 (팝업)",
          """
          -- [기준]
          -- 1. 대상: 발주일(PO_DT)이 :fromDt ~ :toDt 인 발주 줄. 입고 · 매입은 기준일(:baseDt)까지 것만.
          -- 2. 순입고 = 입고(GR_TYPE = 'IN') 합 − 반품(RETURN) 합.
          -- 3. 매입은 전기된 것(INV_STATUS = 'POSTED')만, 취소 송장은 뺀다. 매입 단가 = 매입 금액 합 ÷ 매입 수량 합(가중 평균).
          -- 4. 판정(위에서부터 먼저 맞는 것): 발주만(입고 · 매입 없음) WAIT / 입고 없이 매입 NO_GR / 매입 수량 > 순입고 QTY_OVER /
          --    매입 수량 < 순입고 NOT_INVOICED(미매입) / 단가 차이율 절댓값 > :priceTol %(비우면 2) PRICE_DIFF / 그 밖 MATCH.
          -- 5. 차이 금액 = 매입 금액 − 순입고 × 발주 단가. 미매입 나이 = 기준일 − 마지막 입고일.
          WITH GR_SUM AS (
              SELECT
                     g.PO_NO
                   , g.LINE_NO
                   , SUM(CASE WHEN g.GR_TYPE = 'IN' THEN g.GR_QTY ELSE 0 END) AS IN_QTY
                   , SUM(CASE WHEN g.GR_TYPE = 'RETURN' THEN g.GR_QTY ELSE 0 END) AS RETURN_QTY
                   , MAX(CASE WHEN g.GR_TYPE = 'IN' THEN g.GR_DT END) AS LAST_GR_DT
                FROM GR_HIST g
               WHERE g.GR_DT <= STR_TO_DATE(:baseDt, '%Y-%m-%d')
               GROUP BY
                     g.PO_NO
                   , g.LINE_NO
          ), INV_SUM AS (
              SELECT
                     v.PO_NO
                   , v.LINE_NO
                   , SUM(v.INV_QTY) AS INV_QTY
                   , SUM(v.INV_QTY * v.INV_PRICE) AS INV_AMT
                FROM AP_INVOICE v
               WHERE v.INV_STATUS = 'POSTED'
                 AND v.INV_DT <= STR_TO_DATE(:baseDt, '%Y-%m-%d')
               GROUP BY
                     v.PO_NO
                   , v.LINE_NO
          ), LINE AS (
              SELECT
                     p.SUPPLIER_ID
                   , p.PO_NO
                   , p.LINE_NO
                   , p.ITEM_NO
                   , p.PO_DT
                   , p.PO_QTY
                   , p.PO_PRICE
                   , COALESCE(g.IN_QTY, 0) - COALESCE(g.RETURN_QTY, 0) AS NET_GR_QTY
                   , COALESCE(g.RETURN_QTY, 0) AS RETURN_QTY
                   , g.LAST_GR_DT
                   , COALESCE(v.INV_QTY, 0) AS INV_QTY
                   , COALESCE(v.INV_AMT, 0) AS INV_AMT
                   , ROUND(v.INV_AMT / NULLIF(v.INV_QTY, 0), 2) AS INV_PRICE
                FROM PO_LINE p
            LEFT JOIN GR_SUM g
              ON p.PO_NO = g.PO_NO
                   AND p.LINE_NO = g.LINE_NO
            LEFT JOIN INV_SUM v
              ON p.PO_NO = v.PO_NO
                   AND p.LINE_NO = v.LINE_NO
               WHERE p.PO_DT BETWEEN STR_TO_DATE(:fromDt, '%Y-%m-%d') AND STR_TO_DATE(:toDt, '%Y-%m-%d')
          ), DETAIL AS (
              SELECT
                     l.SUPPLIER_ID
                   , l.PO_NO
                   , l.LINE_NO
                   , l.ITEM_NO
                   , l.PO_DT
                   , l.PO_QTY
                   , l.PO_PRICE
                   , l.NET_GR_QTY
                   , l.RETURN_QTY
                   , l.LAST_GR_DT
                   , l.INV_QTY
                   , l.INV_PRICE
                   , l.INV_AMT - l.NET_GR_QTY * l.PO_PRICE AS DIFF_AMT
                   , ROUND(100.0 * (l.INV_PRICE - l.PO_PRICE) / l.PO_PRICE, 2) AS PRICE_DIFF_PCT
                   , CASE
                          WHEN l.NET_GR_QTY = 0 AND l.INV_QTY = 0 THEN 'WAIT'
                          WHEN l.NET_GR_QTY <= 0 THEN 'NO_GR'
                          WHEN l.INV_QTY > l.NET_GR_QTY THEN 'QTY_OVER'
                          WHEN l.INV_QTY < l.NET_GR_QTY THEN 'NOT_INVOICED'
                          WHEN ABS(100.0 * (l.INV_PRICE - l.PO_PRICE) / l.PO_PRICE) > COALESCE(:priceTol, 2) THEN 'PRICE_DIFF'
                          ELSE 'MATCH'
                     END AS JUDGE
                   , CASE WHEN l.INV_QTY < l.NET_GR_QTY THEN DATEDIFF(STR_TO_DATE(:baseDt, '%Y-%m-%d'), l.LAST_GR_DT) END AS UNINVOICED_DAYS
                FROM LINE l
          )
          SELECT
                 x.SUPPLIER_ID
               , x.PO_NO
               , x.LINE_NO
               , x.ITEM_NO
               , x.PO_QTY
               , x.NET_GR_QTY
               , x.INV_QTY
               , x.PO_PRICE
               , x.INV_PRICE
               , x.PRICE_DIFF_PCT
               , x.DIFF_AMT
               , x.JUDGE
            FROM DETAIL x
           WHERE (:judge IS NULL OR x.JUDGE = :judge)
             AND (:supplierId IS NULL OR x.SUPPLIER_ID = :supplierId)
           ORDER BY
                 x.SUPPLIER_ID
               , x.PO_NO
               , x.LINE_NO"""),
      Map.entry("협력사별 매칭 요약 (+ 합계 줄)",
          """
          -- [기준]
          -- 1. 대상: 발주일(PO_DT)이 :fromDt ~ :toDt 인 발주 줄. 입고 · 매입은 기준일(:baseDt)까지 것만.
          -- 2. 순입고 = 입고(GR_TYPE = 'IN') 합 − 반품(RETURN) 합.
          -- 3. 매입은 전기된 것(INV_STATUS = 'POSTED')만, 취소 송장은 뺀다. 매입 단가 = 매입 금액 합 ÷ 매입 수량 합(가중 평균).
          -- 4. 판정(위에서부터 먼저 맞는 것): 발주만(입고 · 매입 없음) WAIT / 입고 없이 매입 NO_GR / 매입 수량 > 순입고 QTY_OVER /
          --    매입 수량 < 순입고 NOT_INVOICED(미매입) / 단가 차이율 절댓값 > :priceTol %(비우면 2) PRICE_DIFF / 그 밖 MATCH.
          -- 5. 차이 금액 = 매입 금액 − 순입고 × 발주 단가. 미매입 나이 = 기준일 − 마지막 입고일.
          WITH GR_SUM AS (
              SELECT
                     g.PO_NO
                   , g.LINE_NO
                   , SUM(CASE WHEN g.GR_TYPE = 'IN' THEN g.GR_QTY ELSE 0 END) AS IN_QTY
                   , SUM(CASE WHEN g.GR_TYPE = 'RETURN' THEN g.GR_QTY ELSE 0 END) AS RETURN_QTY
                   , MAX(CASE WHEN g.GR_TYPE = 'IN' THEN g.GR_DT END) AS LAST_GR_DT
                FROM GR_HIST g
               WHERE g.GR_DT <= STR_TO_DATE(:baseDt, '%Y-%m-%d')
               GROUP BY
                     g.PO_NO
                   , g.LINE_NO
          ), INV_SUM AS (
              SELECT
                     v.PO_NO
                   , v.LINE_NO
                   , SUM(v.INV_QTY) AS INV_QTY
                   , SUM(v.INV_QTY * v.INV_PRICE) AS INV_AMT
                FROM AP_INVOICE v
               WHERE v.INV_STATUS = 'POSTED'
                 AND v.INV_DT <= STR_TO_DATE(:baseDt, '%Y-%m-%d')
               GROUP BY
                     v.PO_NO
                   , v.LINE_NO
          ), LINE AS (
              SELECT
                     p.SUPPLIER_ID
                   , p.PO_NO
                   , p.LINE_NO
                   , p.ITEM_NO
                   , p.PO_DT
                   , p.PO_QTY
                   , p.PO_PRICE
                   , COALESCE(g.IN_QTY, 0) - COALESCE(g.RETURN_QTY, 0) AS NET_GR_QTY
                   , COALESCE(g.RETURN_QTY, 0) AS RETURN_QTY
                   , g.LAST_GR_DT
                   , COALESCE(v.INV_QTY, 0) AS INV_QTY
                   , COALESCE(v.INV_AMT, 0) AS INV_AMT
                   , ROUND(v.INV_AMT / NULLIF(v.INV_QTY, 0), 2) AS INV_PRICE
                FROM PO_LINE p
            LEFT JOIN GR_SUM g
              ON p.PO_NO = g.PO_NO
                   AND p.LINE_NO = g.LINE_NO
            LEFT JOIN INV_SUM v
              ON p.PO_NO = v.PO_NO
                   AND p.LINE_NO = v.LINE_NO
               WHERE p.PO_DT BETWEEN STR_TO_DATE(:fromDt, '%Y-%m-%d') AND STR_TO_DATE(:toDt, '%Y-%m-%d')
          ), DETAIL AS (
              SELECT
                     l.SUPPLIER_ID
                   , l.PO_NO
                   , l.LINE_NO
                   , l.ITEM_NO
                   , l.PO_DT
                   , l.PO_QTY
                   , l.PO_PRICE
                   , l.NET_GR_QTY
                   , l.RETURN_QTY
                   , l.LAST_GR_DT
                   , l.INV_QTY
                   , l.INV_PRICE
                   , l.INV_AMT - l.NET_GR_QTY * l.PO_PRICE AS DIFF_AMT
                   , ROUND(100.0 * (l.INV_PRICE - l.PO_PRICE) / l.PO_PRICE, 2) AS PRICE_DIFF_PCT
                   , CASE
                          WHEN l.NET_GR_QTY = 0 AND l.INV_QTY = 0 THEN 'WAIT'
                          WHEN l.NET_GR_QTY <= 0 THEN 'NO_GR'
                          WHEN l.INV_QTY > l.NET_GR_QTY THEN 'QTY_OVER'
                          WHEN l.INV_QTY < l.NET_GR_QTY THEN 'NOT_INVOICED'
                          WHEN ABS(100.0 * (l.INV_PRICE - l.PO_PRICE) / l.PO_PRICE) > COALESCE(:priceTol, 2) THEN 'PRICE_DIFF'
                          ELSE 'MATCH'
                     END AS JUDGE
                   , CASE WHEN l.INV_QTY < l.NET_GR_QTY THEN DATEDIFF(STR_TO_DATE(:baseDt, '%Y-%m-%d'), l.LAST_GR_DT) END AS UNINVOICED_DAYS
                FROM LINE l
          )
          SELECT
                 'ROW' AS ROW_KIND
               , x.SUPPLIER_ID
               , COUNT(*) AS LINE_CNT
               , SUM(CASE WHEN x.JUDGE = 'MATCH' THEN 1 ELSE 0 END) AS MATCH_CNT
               , SUM(CASE WHEN x.JUDGE = 'NOT_INVOICED' THEN 1 ELSE 0 END) AS NOT_INVOICED_CNT
               , SUM(CASE WHEN x.JUDGE = 'QTY_OVER' THEN 1 ELSE 0 END) AS QTY_OVER_CNT
               , SUM(CASE WHEN x.JUDGE = 'PRICE_DIFF' THEN 1 ELSE 0 END) AS PRICE_DIFF_CNT
               , SUM(CASE WHEN x.JUDGE = 'NO_GR' THEN 1 ELSE 0 END) AS NO_GR_CNT
               , SUM(CASE WHEN x.JUDGE = 'WAIT' THEN 1 ELSE 0 END) AS WAIT_CNT
               , ROUND(100.0 * SUM(CASE WHEN x.JUDGE = 'MATCH' THEN 1 ELSE 0 END) / NULLIF(SUM(CASE WHEN x.JUDGE <> 'WAIT' THEN 1 ELSE 0 END), 0), 1) AS MATCH_PCT
               , SUM(CASE WHEN x.JUDGE IN ('QTY_OVER', 'PRICE_DIFF', 'NO_GR') THEN x.DIFF_AMT ELSE 0 END) AS DIFF_AMT
            FROM DETAIL x
           GROUP BY
                 x.SUPPLIER_ID
           UNION ALL
          SELECT
                 'SUM'
               , NULL
               , COUNT(*) AS LINE_CNT
               , SUM(CASE WHEN x.JUDGE = 'MATCH' THEN 1 ELSE 0 END) AS MATCH_CNT
               , SUM(CASE WHEN x.JUDGE = 'NOT_INVOICED' THEN 1 ELSE 0 END) AS NOT_INVOICED_CNT
               , SUM(CASE WHEN x.JUDGE = 'QTY_OVER' THEN 1 ELSE 0 END) AS QTY_OVER_CNT
               , SUM(CASE WHEN x.JUDGE = 'PRICE_DIFF' THEN 1 ELSE 0 END) AS PRICE_DIFF_CNT
               , SUM(CASE WHEN x.JUDGE = 'NO_GR' THEN 1 ELSE 0 END) AS NO_GR_CNT
               , SUM(CASE WHEN x.JUDGE = 'WAIT' THEN 1 ELSE 0 END) AS WAIT_CNT
               , ROUND(100.0 * SUM(CASE WHEN x.JUDGE = 'MATCH' THEN 1 ELSE 0 END) / NULLIF(SUM(CASE WHEN x.JUDGE <> 'WAIT' THEN 1 ELSE 0 END), 0), 1) AS MATCH_PCT
               , SUM(CASE WHEN x.JUDGE IN ('QTY_OVER', 'PRICE_DIFF', 'NO_GR') THEN x.DIFF_AMT ELSE 0 END) AS DIFF_AMT
            FROM DETAIL x
          HAVING COUNT(*) > 0
           ORDER BY
                 1 DESC
               , 2"""),
      Map.entry("미매입 입고 나이 (협력사 × 0~30 · 31~60 · 61~90 · 90일 넘음, 금액)",
          """
          -- [기준]
          -- 1. 대상: 발주일(PO_DT)이 :fromDt ~ :toDt 인 발주 줄. 입고 · 매입은 기준일(:baseDt)까지 것만.
          -- 2. 순입고 = 입고(GR_TYPE = 'IN') 합 − 반품(RETURN) 합.
          -- 3. 매입은 전기된 것(INV_STATUS = 'POSTED')만, 취소 송장은 뺀다. 매입 단가 = 매입 금액 합 ÷ 매입 수량 합(가중 평균).
          -- 4. 판정(위에서부터 먼저 맞는 것): 발주만(입고 · 매입 없음) WAIT / 입고 없이 매입 NO_GR / 매입 수량 > 순입고 QTY_OVER /
          --    매입 수량 < 순입고 NOT_INVOICED(미매입) / 단가 차이율 절댓값 > :priceTol %(비우면 2) PRICE_DIFF / 그 밖 MATCH.
          -- 5. 차이 금액 = 매입 금액 − 순입고 × 발주 단가. 미매입 나이 = 기준일 − 마지막 입고일.
          WITH GR_SUM AS (
              SELECT
                     g.PO_NO
                   , g.LINE_NO
                   , SUM(CASE WHEN g.GR_TYPE = 'IN' THEN g.GR_QTY ELSE 0 END) AS IN_QTY
                   , SUM(CASE WHEN g.GR_TYPE = 'RETURN' THEN g.GR_QTY ELSE 0 END) AS RETURN_QTY
                   , MAX(CASE WHEN g.GR_TYPE = 'IN' THEN g.GR_DT END) AS LAST_GR_DT
                FROM GR_HIST g
               WHERE g.GR_DT <= STR_TO_DATE(:baseDt, '%Y-%m-%d')
               GROUP BY
                     g.PO_NO
                   , g.LINE_NO
          ), INV_SUM AS (
              SELECT
                     v.PO_NO
                   , v.LINE_NO
                   , SUM(v.INV_QTY) AS INV_QTY
                   , SUM(v.INV_QTY * v.INV_PRICE) AS INV_AMT
                FROM AP_INVOICE v
               WHERE v.INV_STATUS = 'POSTED'
                 AND v.INV_DT <= STR_TO_DATE(:baseDt, '%Y-%m-%d')
               GROUP BY
                     v.PO_NO
                   , v.LINE_NO
          ), LINE AS (
              SELECT
                     p.SUPPLIER_ID
                   , p.PO_NO
                   , p.LINE_NO
                   , p.ITEM_NO
                   , p.PO_DT
                   , p.PO_QTY
                   , p.PO_PRICE
                   , COALESCE(g.IN_QTY, 0) - COALESCE(g.RETURN_QTY, 0) AS NET_GR_QTY
                   , COALESCE(g.RETURN_QTY, 0) AS RETURN_QTY
                   , g.LAST_GR_DT
                   , COALESCE(v.INV_QTY, 0) AS INV_QTY
                   , COALESCE(v.INV_AMT, 0) AS INV_AMT
                   , ROUND(v.INV_AMT / NULLIF(v.INV_QTY, 0), 2) AS INV_PRICE
                FROM PO_LINE p
            LEFT JOIN GR_SUM g
              ON p.PO_NO = g.PO_NO
                   AND p.LINE_NO = g.LINE_NO
            LEFT JOIN INV_SUM v
              ON p.PO_NO = v.PO_NO
                   AND p.LINE_NO = v.LINE_NO
               WHERE p.PO_DT BETWEEN STR_TO_DATE(:fromDt, '%Y-%m-%d') AND STR_TO_DATE(:toDt, '%Y-%m-%d')
          ), DETAIL AS (
              SELECT
                     l.SUPPLIER_ID
                   , l.PO_NO
                   , l.LINE_NO
                   , l.ITEM_NO
                   , l.PO_DT
                   , l.PO_QTY
                   , l.PO_PRICE
                   , l.NET_GR_QTY
                   , l.RETURN_QTY
                   , l.LAST_GR_DT
                   , l.INV_QTY
                   , l.INV_PRICE
                   , l.INV_AMT - l.NET_GR_QTY * l.PO_PRICE AS DIFF_AMT
                   , ROUND(100.0 * (l.INV_PRICE - l.PO_PRICE) / l.PO_PRICE, 2) AS PRICE_DIFF_PCT
                   , CASE
                          WHEN l.NET_GR_QTY = 0 AND l.INV_QTY = 0 THEN 'WAIT'
                          WHEN l.NET_GR_QTY <= 0 THEN 'NO_GR'
                          WHEN l.INV_QTY > l.NET_GR_QTY THEN 'QTY_OVER'
                          WHEN l.INV_QTY < l.NET_GR_QTY THEN 'NOT_INVOICED'
                          WHEN ABS(100.0 * (l.INV_PRICE - l.PO_PRICE) / l.PO_PRICE) > COALESCE(:priceTol, 2) THEN 'PRICE_DIFF'
                          ELSE 'MATCH'
                     END AS JUDGE
                   , CASE WHEN l.INV_QTY < l.NET_GR_QTY THEN DATEDIFF(STR_TO_DATE(:baseDt, '%Y-%m-%d'), l.LAST_GR_DT) END AS UNINVOICED_DAYS
                FROM LINE l
          )
          SELECT
                 x.SUPPLIER_ID
               , COUNT(*) AS LINE_CNT
               , SUM(CASE WHEN x.UNINVOICED_DAYS BETWEEN 0 AND 30 THEN (x.NET_GR_QTY - x.INV_QTY) * x.PO_PRICE ELSE 0 END) AS AMT_000_030
               , SUM(CASE WHEN x.UNINVOICED_DAYS BETWEEN 31 AND 60 THEN (x.NET_GR_QTY - x.INV_QTY) * x.PO_PRICE ELSE 0 END) AS AMT_031_060
               , SUM(CASE WHEN x.UNINVOICED_DAYS BETWEEN 61 AND 90 THEN (x.NET_GR_QTY - x.INV_QTY) * x.PO_PRICE ELSE 0 END) AS AMT_061_090
               , SUM(CASE WHEN x.UNINVOICED_DAYS > 90 THEN (x.NET_GR_QTY - x.INV_QTY) * x.PO_PRICE ELSE 0 END) AS AMT_091_OVER
               , SUM((x.NET_GR_QTY - x.INV_QTY) * x.PO_PRICE) AS TOTAL_AMT
            FROM DETAIL x
           WHERE x.JUDGE = 'NOT_INVOICED'
           GROUP BY
                 x.SUPPLIER_ID
           ORDER BY
                 TOTAL_AMT DESC
               , x.SUPPLIER_ID"""),
      Map.entry("점검: 반품이 입고보다 많거나 발주보다 많이 들어온 줄",
          """
          -- [기준]
          -- 1. 대상: 발주일(PO_DT)이 :fromDt ~ :toDt 인 발주 줄. 입고 · 매입은 기준일(:baseDt)까지 것만.
          -- 2. 순입고 = 입고(GR_TYPE = 'IN') 합 − 반품(RETURN) 합.
          -- 3. 매입은 전기된 것(INV_STATUS = 'POSTED')만, 취소 송장은 뺀다. 매입 단가 = 매입 금액 합 ÷ 매입 수량 합(가중 평균).
          -- 4. 판정(위에서부터 먼저 맞는 것): 발주만(입고 · 매입 없음) WAIT / 입고 없이 매입 NO_GR / 매입 수량 > 순입고 QTY_OVER /
          --    매입 수량 < 순입고 NOT_INVOICED(미매입) / 단가 차이율 절댓값 > :priceTol %(비우면 2) PRICE_DIFF / 그 밖 MATCH.
          -- 5. 차이 금액 = 매입 금액 − 순입고 × 발주 단가. 미매입 나이 = 기준일 − 마지막 입고일.
          WITH GR_SUM AS (
              SELECT
                     g.PO_NO
                   , g.LINE_NO
                   , SUM(CASE WHEN g.GR_TYPE = 'IN' THEN g.GR_QTY ELSE 0 END) AS IN_QTY
                   , SUM(CASE WHEN g.GR_TYPE = 'RETURN' THEN g.GR_QTY ELSE 0 END) AS RETURN_QTY
                   , MAX(CASE WHEN g.GR_TYPE = 'IN' THEN g.GR_DT END) AS LAST_GR_DT
                FROM GR_HIST g
               WHERE g.GR_DT <= STR_TO_DATE(:baseDt, '%Y-%m-%d')
               GROUP BY
                     g.PO_NO
                   , g.LINE_NO
          ), INV_SUM AS (
              SELECT
                     v.PO_NO
                   , v.LINE_NO
                   , SUM(v.INV_QTY) AS INV_QTY
                   , SUM(v.INV_QTY * v.INV_PRICE) AS INV_AMT
                FROM AP_INVOICE v
               WHERE v.INV_STATUS = 'POSTED'
                 AND v.INV_DT <= STR_TO_DATE(:baseDt, '%Y-%m-%d')
               GROUP BY
                     v.PO_NO
                   , v.LINE_NO
          ), LINE AS (
              SELECT
                     p.SUPPLIER_ID
                   , p.PO_NO
                   , p.LINE_NO
                   , p.ITEM_NO
                   , p.PO_DT
                   , p.PO_QTY
                   , p.PO_PRICE
                   , COALESCE(g.IN_QTY, 0) - COALESCE(g.RETURN_QTY, 0) AS NET_GR_QTY
                   , COALESCE(g.RETURN_QTY, 0) AS RETURN_QTY
                   , g.LAST_GR_DT
                   , COALESCE(v.INV_QTY, 0) AS INV_QTY
                   , COALESCE(v.INV_AMT, 0) AS INV_AMT
                   , ROUND(v.INV_AMT / NULLIF(v.INV_QTY, 0), 2) AS INV_PRICE
                FROM PO_LINE p
            LEFT JOIN GR_SUM g
              ON p.PO_NO = g.PO_NO
                   AND p.LINE_NO = g.LINE_NO
            LEFT JOIN INV_SUM v
              ON p.PO_NO = v.PO_NO
                   AND p.LINE_NO = v.LINE_NO
               WHERE p.PO_DT BETWEEN STR_TO_DATE(:fromDt, '%Y-%m-%d') AND STR_TO_DATE(:toDt, '%Y-%m-%d')
          ), DETAIL AS (
              SELECT
                     l.SUPPLIER_ID
                   , l.PO_NO
                   , l.LINE_NO
                   , l.ITEM_NO
                   , l.PO_DT
                   , l.PO_QTY
                   , l.PO_PRICE
                   , l.NET_GR_QTY
                   , l.RETURN_QTY
                   , l.LAST_GR_DT
                   , l.INV_QTY
                   , l.INV_PRICE
                   , l.INV_AMT - l.NET_GR_QTY * l.PO_PRICE AS DIFF_AMT
                   , ROUND(100.0 * (l.INV_PRICE - l.PO_PRICE) / l.PO_PRICE, 2) AS PRICE_DIFF_PCT
                   , CASE
                          WHEN l.NET_GR_QTY = 0 AND l.INV_QTY = 0 THEN 'WAIT'
                          WHEN l.NET_GR_QTY <= 0 THEN 'NO_GR'
                          WHEN l.INV_QTY > l.NET_GR_QTY THEN 'QTY_OVER'
                          WHEN l.INV_QTY < l.NET_GR_QTY THEN 'NOT_INVOICED'
                          WHEN ABS(100.0 * (l.INV_PRICE - l.PO_PRICE) / l.PO_PRICE) > COALESCE(:priceTol, 2) THEN 'PRICE_DIFF'
                          ELSE 'MATCH'
                     END AS JUDGE
                   , CASE WHEN l.INV_QTY < l.NET_GR_QTY THEN DATEDIFF(STR_TO_DATE(:baseDt, '%Y-%m-%d'), l.LAST_GR_DT) END AS UNINVOICED_DAYS
                FROM LINE l
          )
          SELECT
                 x.SUPPLIER_ID
               , x.PO_NO
               , x.LINE_NO
               , x.PO_QTY
               , x.NET_GR_QTY
               , x.RETURN_QTY
               , CASE WHEN x.NET_GR_QTY < 0 THEN '반품 > 입고' ELSE '발주보다 많이 입고' END AS ISSUE
            FROM DETAIL x
           WHERE x.NET_GR_QTY < 0
              OR x.NET_GR_QTY > x.PO_QTY
           ORDER BY
                 x.SUPPLIER_ID
               , x.PO_NO
               , x.LINE_NO"""),
      Map.entry("설비 · 일자별 OEE (상세)",
          """
          -- [기준]
          -- 1. 대상: 근무일(WORK_DT)이 :fromDt ~ :toDt 이고 설비 계획(EQ_PLAN)이 있는 날.
          -- 2. 가동 가능 시간(분) = 계획 시작 ~ 끝 − 계획 정지(PLANNED_STOP_MIN). 비가동 기록 중 계획 정지(PLANNED_YN = 1, 점심 등)는
          --    이미 PLANNED_STOP_MIN 에 들어 있으므로 다시 빼지 않는다.
          -- 3. 비가동(분) = 계획 외 비가동(PLANNED_YN = 0) 중 그날 계획 시간과 겹친 부분만(앞뒤를 계획 시간으로 자름).
          -- 4. 가용률 = (가능 − 비가동) ÷ 가능. 성능 = Σ(표준 사이클초 × (양품 + 불량)) ÷ 60 ÷ (가능 − 비가동), 100% 를 넘으면 100%, 실가동이 0 이면 0.
          --    품질 = 양품 ÷ (양품 + 불량). OEE = 가용률 × 성능 × 품질.
          -- 5. 여러 날 · 여러 설비 합계는 분 · 수량을 먼저 더한 뒤 비율을 낸다(날마다 낸 비율을 평균하지 않는다).
          WITH DOWN_SUM AS (
              SELECT
                     p.EQUIP_ID
                   , p.WORK_DT
                   , SUM(ROUND(TIMESTAMPDIFF(SECOND, GREATEST(w.START_TS, p.PLAN_START_TS), LEAST(w.END_TS, p.PLAN_END_TS)) / 60, 2)) AS DOWN_MIN
                FROM EQ_PLAN p
                   , EQ_DOWN w
               WHERE w.EQUIP_ID = p.EQUIP_ID
                 AND w.PLANNED_YN = 0
                 AND w.START_TS < p.PLAN_END_TS
                 AND w.END_TS > p.PLAN_START_TS
               GROUP BY
                     p.EQUIP_ID
                   , p.WORK_DT
          ), OUT_SUM AS (
              SELECT
                     r.EQUIP_ID
                   , r.WORK_DT
                   , SUM(r.GOOD_QTY) AS GOOD_QTY
                   , SUM(r.NG_QTY) AS NG_QTY
                   , SUM((r.GOOD_QTY + r.NG_QTY) * c.STD_CT_SEC) AS STD_SEC
                FROM EQ_RESULT r
                   , ITEM_CT c
               WHERE c.ITEM_NO = r.ITEM_NO
               GROUP BY
                     r.EQUIP_ID
                   , r.WORK_DT
          ), DAYS AS (
              SELECT
                     p.EQUIP_ID
                   , p.WORK_DT
                   , ROUND(TIMESTAMPDIFF(SECOND, p.PLAN_START_TS, p.PLAN_END_TS) / 60, 2) - p.PLANNED_STOP_MIN AS AVAIL_MIN
                   , COALESCE(m.DOWN_MIN, 0) AS DOWN_MIN
                   , COALESCE(o.GOOD_QTY, 0) AS GOOD_QTY
                   , COALESCE(o.NG_QTY, 0) AS NG_QTY
                   , COALESCE(o.STD_SEC, 0) AS STD_SEC
                FROM EQ_PLAN p
            LEFT JOIN DOWN_SUM m
              ON p.EQUIP_ID = m.EQUIP_ID
                   AND p.WORK_DT = m.WORK_DT
            LEFT JOIN OUT_SUM o
              ON p.EQUIP_ID = o.EQUIP_ID
                   AND p.WORK_DT = o.WORK_DT
               WHERE p.WORK_DT BETWEEN STR_TO_DATE(:fromDt, '%Y-%m-%d') AND STR_TO_DATE(:toDt, '%Y-%m-%d')
          )
          SELECT
                 x.EQUIP_ID
               , x.WORK_DT
               , SUM(x.AVAIL_MIN) AS AVAIL_MIN
               , SUM(x.DOWN_MIN) AS DOWN_MIN
               , SUM(x.GOOD_QTY) AS GOOD_QTY
               , SUM(x.NG_QTY) AS NG_QTY
               , ROUND(100.0 * (SUM(x.AVAIL_MIN) - SUM(x.DOWN_MIN)) / NULLIF(SUM(x.AVAIL_MIN), 0), 1) AS AVAILABILITY_PCT
               , ROUND(100.0 * LEAST(1, COALESCE(SUM(x.STD_SEC) / 60 / NULLIF((SUM(x.AVAIL_MIN) - SUM(x.DOWN_MIN)), 0), 0)), 1) AS PERFORMANCE_PCT
               , ROUND(100.0 * SUM(x.GOOD_QTY) / NULLIF(SUM(x.GOOD_QTY) + SUM(x.NG_QTY), 0), 1) AS QUALITY_PCT
               , ROUND(100.0 * (SUM(x.AVAIL_MIN) - SUM(x.DOWN_MIN)) / NULLIF(SUM(x.AVAIL_MIN), 0) * LEAST(1, COALESCE(SUM(x.STD_SEC) / 60 / NULLIF((SUM(x.AVAIL_MIN) - SUM(x.DOWN_MIN)), 0), 0)) * SUM(x.GOOD_QTY) / NULLIF(SUM(x.GOOD_QTY) + SUM(x.NG_QTY), 0), 1) AS OEE_PCT
            FROM DAYS x
           WHERE (:equipId IS NULL OR x.EQUIP_ID = :equipId)
           GROUP BY
                 x.EQUIP_ID
               , x.WORK_DT
           ORDER BY
                 x.EQUIP_ID
               , x.WORK_DT"""),
      Map.entry("설비별 기간 OEE (+ 전체 줄, 시간 가중)",
          """
          -- [기준]
          -- 1. 대상: 근무일(WORK_DT)이 :fromDt ~ :toDt 이고 설비 계획(EQ_PLAN)이 있는 날.
          -- 2. 가동 가능 시간(분) = 계획 시작 ~ 끝 − 계획 정지(PLANNED_STOP_MIN). 비가동 기록 중 계획 정지(PLANNED_YN = 1, 점심 등)는
          --    이미 PLANNED_STOP_MIN 에 들어 있으므로 다시 빼지 않는다.
          -- 3. 비가동(분) = 계획 외 비가동(PLANNED_YN = 0) 중 그날 계획 시간과 겹친 부분만(앞뒤를 계획 시간으로 자름).
          -- 4. 가용률 = (가능 − 비가동) ÷ 가능. 성능 = Σ(표준 사이클초 × (양품 + 불량)) ÷ 60 ÷ (가능 − 비가동), 100% 를 넘으면 100%, 실가동이 0 이면 0.
          --    품질 = 양품 ÷ (양품 + 불량). OEE = 가용률 × 성능 × 품질.
          -- 5. 여러 날 · 여러 설비 합계는 분 · 수량을 먼저 더한 뒤 비율을 낸다(날마다 낸 비율을 평균하지 않는다).
          WITH DOWN_SUM AS (
              SELECT
                     p.EQUIP_ID
                   , p.WORK_DT
                   , SUM(ROUND(TIMESTAMPDIFF(SECOND, GREATEST(w.START_TS, p.PLAN_START_TS), LEAST(w.END_TS, p.PLAN_END_TS)) / 60, 2)) AS DOWN_MIN
                FROM EQ_PLAN p
                   , EQ_DOWN w
               WHERE w.EQUIP_ID = p.EQUIP_ID
                 AND w.PLANNED_YN = 0
                 AND w.START_TS < p.PLAN_END_TS
                 AND w.END_TS > p.PLAN_START_TS
               GROUP BY
                     p.EQUIP_ID
                   , p.WORK_DT
          ), OUT_SUM AS (
              SELECT
                     r.EQUIP_ID
                   , r.WORK_DT
                   , SUM(r.GOOD_QTY) AS GOOD_QTY
                   , SUM(r.NG_QTY) AS NG_QTY
                   , SUM((r.GOOD_QTY + r.NG_QTY) * c.STD_CT_SEC) AS STD_SEC
                FROM EQ_RESULT r
                   , ITEM_CT c
               WHERE c.ITEM_NO = r.ITEM_NO
               GROUP BY
                     r.EQUIP_ID
                   , r.WORK_DT
          ), DAYS AS (
              SELECT
                     p.EQUIP_ID
                   , p.WORK_DT
                   , ROUND(TIMESTAMPDIFF(SECOND, p.PLAN_START_TS, p.PLAN_END_TS) / 60, 2) - p.PLANNED_STOP_MIN AS AVAIL_MIN
                   , COALESCE(m.DOWN_MIN, 0) AS DOWN_MIN
                   , COALESCE(o.GOOD_QTY, 0) AS GOOD_QTY
                   , COALESCE(o.NG_QTY, 0) AS NG_QTY
                   , COALESCE(o.STD_SEC, 0) AS STD_SEC
                FROM EQ_PLAN p
            LEFT JOIN DOWN_SUM m
              ON p.EQUIP_ID = m.EQUIP_ID
                   AND p.WORK_DT = m.WORK_DT
            LEFT JOIN OUT_SUM o
              ON p.EQUIP_ID = o.EQUIP_ID
                   AND p.WORK_DT = o.WORK_DT
               WHERE p.WORK_DT BETWEEN STR_TO_DATE(:fromDt, '%Y-%m-%d') AND STR_TO_DATE(:toDt, '%Y-%m-%d')
          )
          SELECT
                 'ROW' AS ROW_KIND
               , x.EQUIP_ID
               , COUNT(*) AS DAY_CNT
               , SUM(x.AVAIL_MIN) AS AVAIL_MIN
               , SUM(x.DOWN_MIN) AS DOWN_MIN
               , SUM(x.GOOD_QTY) AS GOOD_QTY
               , SUM(x.NG_QTY) AS NG_QTY
               , ROUND(100.0 * (SUM(x.AVAIL_MIN) - SUM(x.DOWN_MIN)) / NULLIF(SUM(x.AVAIL_MIN), 0), 1) AS AVAILABILITY_PCT
               , ROUND(100.0 * LEAST(1, COALESCE(SUM(x.STD_SEC) / 60 / NULLIF((SUM(x.AVAIL_MIN) - SUM(x.DOWN_MIN)), 0), 0)), 1) AS PERFORMANCE_PCT
               , ROUND(100.0 * SUM(x.GOOD_QTY) / NULLIF(SUM(x.GOOD_QTY) + SUM(x.NG_QTY), 0), 1) AS QUALITY_PCT
               , ROUND(100.0 * (SUM(x.AVAIL_MIN) - SUM(x.DOWN_MIN)) / NULLIF(SUM(x.AVAIL_MIN), 0) * LEAST(1, COALESCE(SUM(x.STD_SEC) / 60 / NULLIF((SUM(x.AVAIL_MIN) - SUM(x.DOWN_MIN)), 0), 0)) * SUM(x.GOOD_QTY) / NULLIF(SUM(x.GOOD_QTY) + SUM(x.NG_QTY), 0), 1) AS OEE_PCT
            FROM DAYS x
           GROUP BY
                 x.EQUIP_ID
           UNION ALL
          SELECT
                 'SUM'
               , '전체'
               , COUNT(*)
               , SUM(x.AVAIL_MIN) AS AVAIL_MIN
               , SUM(x.DOWN_MIN) AS DOWN_MIN
               , SUM(x.GOOD_QTY) AS GOOD_QTY
               , SUM(x.NG_QTY) AS NG_QTY
               , ROUND(100.0 * (SUM(x.AVAIL_MIN) - SUM(x.DOWN_MIN)) / NULLIF(SUM(x.AVAIL_MIN), 0), 1) AS AVAILABILITY_PCT
               , ROUND(100.0 * LEAST(1, COALESCE(SUM(x.STD_SEC) / 60 / NULLIF((SUM(x.AVAIL_MIN) - SUM(x.DOWN_MIN)), 0), 0)), 1) AS PERFORMANCE_PCT
               , ROUND(100.0 * SUM(x.GOOD_QTY) / NULLIF(SUM(x.GOOD_QTY) + SUM(x.NG_QTY), 0), 1) AS QUALITY_PCT
               , ROUND(100.0 * (SUM(x.AVAIL_MIN) - SUM(x.DOWN_MIN)) / NULLIF(SUM(x.AVAIL_MIN), 0) * LEAST(1, COALESCE(SUM(x.STD_SEC) / 60 / NULLIF((SUM(x.AVAIL_MIN) - SUM(x.DOWN_MIN)), 0), 0)) * SUM(x.GOOD_QTY) / NULLIF(SUM(x.GOOD_QTY) + SUM(x.NG_QTY), 0), 1) AS OEE_PCT
            FROM DAYS x
          HAVING COUNT(*) > 0
           ORDER BY
                 1 DESC
               , 2"""),
      Map.entry("비가동 사유 순위 (계획 시간과 겹친 분만, 설비 × 사유)",
          """
          -- [기준]
          -- 1. 대상: 근무일(WORK_DT)이 :fromDt ~ :toDt 이고 설비 계획(EQ_PLAN)이 있는 날.
          -- 2. 가동 가능 시간(분) = 계획 시작 ~ 끝 − 계획 정지(PLANNED_STOP_MIN). 비가동 기록 중 계획 정지(PLANNED_YN = 1, 점심 등)는
          --    이미 PLANNED_STOP_MIN 에 들어 있으므로 다시 빼지 않는다.
          -- 3. 비가동(분) = 계획 외 비가동(PLANNED_YN = 0) 중 그날 계획 시간과 겹친 부분만(앞뒤를 계획 시간으로 자름).
          -- 4. 가용률 = (가능 − 비가동) ÷ 가능. 성능 = Σ(표준 사이클초 × (양품 + 불량)) ÷ 60 ÷ (가능 − 비가동), 100% 를 넘으면 100%, 실가동이 0 이면 0.
          --    품질 = 양품 ÷ (양품 + 불량). OEE = 가용률 × 성능 × 품질.
          -- 5. 여러 날 · 여러 설비 합계는 분 · 수량을 먼저 더한 뒤 비율을 낸다(날마다 낸 비율을 평균하지 않는다).
          SELECT
                 w.REASON_NM
               , w.EQUIP_ID
               , COUNT(*) AS DOWN_CNT
               , SUM(ROUND(TIMESTAMPDIFF(SECOND, GREATEST(w.START_TS, p.PLAN_START_TS), LEAST(w.END_TS, p.PLAN_END_TS)) / 60, 2)) AS DOWN_MIN
               , RANK() OVER (ORDER BY SUM(ROUND(TIMESTAMPDIFF(SECOND, GREATEST(w.START_TS, p.PLAN_START_TS), LEAST(w.END_TS, p.PLAN_END_TS)) / 60, 2)) DESC) AS MIN_RANK
            FROM EQ_PLAN p
               , EQ_DOWN w
           WHERE w.EQUIP_ID = p.EQUIP_ID
             AND w.PLANNED_YN = 0
             AND w.START_TS < p.PLAN_END_TS
             AND w.END_TS > p.PLAN_START_TS
             AND p.WORK_DT BETWEEN STR_TO_DATE(:fromDt, '%Y-%m-%d') AND STR_TO_DATE(:toDt, '%Y-%m-%d')
           GROUP BY
                 w.REASON_NM
               , w.EQUIP_ID
           ORDER BY
                 MIN_RANK
               , w.REASON_NM
               , w.EQUIP_ID"""),
      Map.entry("점검: 같은 설비 비가동 기록끼리 겹친 것",
          """
          -- [기준]
          -- 1. 대상: 근무일(WORK_DT)이 :fromDt ~ :toDt 이고 설비 계획(EQ_PLAN)이 있는 날.
          -- 2. 가동 가능 시간(분) = 계획 시작 ~ 끝 − 계획 정지(PLANNED_STOP_MIN). 비가동 기록 중 계획 정지(PLANNED_YN = 1, 점심 등)는
          --    이미 PLANNED_STOP_MIN 에 들어 있으므로 다시 빼지 않는다.
          -- 3. 비가동(분) = 계획 외 비가동(PLANNED_YN = 0) 중 그날 계획 시간과 겹친 부분만(앞뒤를 계획 시간으로 자름).
          SELECT
                 a.EQUIP_ID
               , a.START_TS AS A_START_TS
               , a.END_TS AS A_END_TS
               , a.REASON_NM AS A_REASON
               , b.START_TS AS B_START_TS
               , b.END_TS AS B_END_TS
               , b.REASON_NM AS B_REASON
               , ROUND(TIMESTAMPDIFF(SECOND, b.START_TS, LEAST(a.END_TS, b.END_TS)) / 60, 2) AS OVERLAP_MIN
            FROM EQ_DOWN a
               , EQ_DOWN b
           WHERE b.EQUIP_ID = a.EQUIP_ID
             AND a.PLANNED_YN = 0
             AND b.PLANNED_YN = 0
             AND (b.START_TS > a.START_TS OR (b.START_TS = a.START_TS AND b.END_TS > a.END_TS))
             AND b.START_TS < a.END_TS
           ORDER BY
                 a.EQUIP_ID
               , a.START_TS
               , b.START_TS"""),
      Map.entry("청구별 잔액 · 연체 상세 (팝업)",
          """
          -- [기준]
          -- 1. 기준일(:baseDt)까지 발행한 청구(INV_DT <= 기준일)와 받은 수금(RCPT_DT <= 기준일)만.
          -- 2. 수금은 고객 + 법인 + 통화마다 모아, 만기일이 이른 청구부터 갚은 것으로 나눈다(같은 만기는 청구번호 순). 개별 지정 매칭은 없다.
          -- 3. 잔액 = 청구 금액 − 나눠 받은 수금. 잔액 0 인 청구는 뺀다.
          -- 4. 연체일 = 기준일 − 만기일. 구간: 만기 전 · 1~30 · 31~60 · 61~90 · 90일 넘음.
          -- 5. 원화 환산 = 잔액 × 기준일 또는 그 전 가장 최근 환율(FX_RATE). KRW 는 1. 환율이 없으면 원화 금액은 비운다.
          -- 6. 수금이 청구보다 많아 남는 돈은 선수금이다(점검 예제).
          WITH RCPT_SUM AS (
              SELECT
                     r.CUST_ID
                   , r.CORP_CD
                   , r.CUR_CD
                   , SUM(r.AMT) AS RCPT_AMT
                FROM AR_RECEIPT r
               WHERE r.RCPT_DT <= STR_TO_DATE(:baseDt, '%Y-%m-%d')
               GROUP BY
                     r.CUST_ID
                   , r.CORP_CD
                   , r.CUR_CD
          ), INV_CUM AS (
              SELECT
                     v.INV_NO
                   , v.CUST_ID
                   , v.CORP_CD
                   , v.CUR_CD
                   , v.INV_DT
                   , v.DUE_DT
                   , v.AMT
                   , SUM(v.AMT) OVER (PARTITION BY v.CUST_ID, v.CORP_CD, v.CUR_CD ORDER BY v.DUE_DT, v.INV_NO ROWS UNBOUNDED PRECEDING) AS CUM_AMT
                FROM AR_INVOICE v
               WHERE v.INV_DT <= STR_TO_DATE(:baseDt, '%Y-%m-%d')
          ), PAID AS (
              SELECT
                     i.INV_NO
                   , i.CUST_ID
                   , i.CORP_CD
                   , i.CUR_CD
                   , i.INV_DT
                   , i.DUE_DT
                   , i.AMT
                   , LEAST(i.AMT, GREATEST(0, COALESCE(r.RCPT_AMT, 0) - (i.CUM_AMT - i.AMT))) AS PAID_AMT
                FROM INV_CUM i
            LEFT JOIN RCPT_SUM r
              ON i.CUST_ID = r.CUST_ID
                   AND i.CORP_CD = r.CORP_CD
                   AND i.CUR_CD = r.CUR_CD
               WHERE 1 = 1
          ), FX_NOW AS (
              SELECT
                     f.CUR_CD
                   , f.RATE
                FROM FX_RATE f
               WHERE f.RATE_DT = (SELECT
                                         MAX(g.RATE_DT)
                                    FROM FX_RATE g
                                   WHERE g.CUR_CD = f.CUR_CD
                                     AND g.RATE_DT <= STR_TO_DATE(:baseDt, '%Y-%m-%d'))
          ), DETAIL AS (
              SELECT
                     p.CORP_CD
                   , p.CUST_ID
                   , p.INV_NO
                   , p.CUR_CD
                   , p.INV_DT
                   , p.DUE_DT
                   , p.AMT
                   , p.PAID_AMT
                   , p.AMT - p.PAID_AMT AS BAL_AMT
                   , ROUND((p.AMT - p.PAID_AMT) * CASE WHEN p.CUR_CD = 'KRW' THEN 1 ELSE f.RATE END, 0) AS BAL_KRW
                   , DATEDIFF(STR_TO_DATE(:baseDt, '%Y-%m-%d'), p.DUE_DT) AS OVERDUE_DAYS
                   , CASE
                          WHEN DATEDIFF(STR_TO_DATE(:baseDt, '%Y-%m-%d'), p.DUE_DT) <= 0 THEN 'NOT_DUE'
                          WHEN DATEDIFF(STR_TO_DATE(:baseDt, '%Y-%m-%d'), p.DUE_DT) <= 30 THEN 'D001_030'
                          WHEN DATEDIFF(STR_TO_DATE(:baseDt, '%Y-%m-%d'), p.DUE_DT) <= 60 THEN 'D031_060'
                          WHEN DATEDIFF(STR_TO_DATE(:baseDt, '%Y-%m-%d'), p.DUE_DT) <= 90 THEN 'D061_090'
                          ELSE 'D091_OVER'
                     END AS AGE_BUCKET
                FROM PAID p
            LEFT JOIN FX_NOW f
              ON p.CUR_CD = f.CUR_CD
               WHERE p.AMT - p.PAID_AMT > 0
          )
          SELECT
                 x.CORP_CD
               , x.CUST_ID
               , x.INV_NO
               , x.CUR_CD
               , x.INV_DT
               , x.DUE_DT
               , x.AMT
               , x.PAID_AMT
               , x.BAL_AMT
               , x.BAL_KRW
               , x.OVERDUE_DAYS
               , x.AGE_BUCKET
            FROM DETAIL x
           WHERE (:custId IS NULL OR x.CUST_ID = :custId)
             AND (:bucket IS NULL OR x.AGE_BUCKET = :bucket)
           ORDER BY
                 x.CORP_CD
               , x.CUST_ID
               , x.DUE_DT
               , x.INV_NO"""),
      Map.entry("고객별 연령 가로표 (원화, + 합계 줄)",
          """
          -- [기준]
          -- 1. 기준일(:baseDt)까지 발행한 청구(INV_DT <= 기준일)와 받은 수금(RCPT_DT <= 기준일)만.
          -- 2. 수금은 고객 + 법인 + 통화마다 모아, 만기일이 이른 청구부터 갚은 것으로 나눈다(같은 만기는 청구번호 순). 개별 지정 매칭은 없다.
          -- 3. 잔액 = 청구 금액 − 나눠 받은 수금. 잔액 0 인 청구는 뺀다.
          -- 4. 연체일 = 기준일 − 만기일. 구간: 만기 전 · 1~30 · 31~60 · 61~90 · 90일 넘음.
          -- 5. 원화 환산 = 잔액 × 기준일 또는 그 전 가장 최근 환율(FX_RATE). KRW 는 1. 환율이 없으면 원화 금액은 비운다.
          -- 6. 수금이 청구보다 많아 남는 돈은 선수금이다(점검 예제).
          WITH RCPT_SUM AS (
              SELECT
                     r.CUST_ID
                   , r.CORP_CD
                   , r.CUR_CD
                   , SUM(r.AMT) AS RCPT_AMT
                FROM AR_RECEIPT r
               WHERE r.RCPT_DT <= STR_TO_DATE(:baseDt, '%Y-%m-%d')
               GROUP BY
                     r.CUST_ID
                   , r.CORP_CD
                   , r.CUR_CD
          ), INV_CUM AS (
              SELECT
                     v.INV_NO
                   , v.CUST_ID
                   , v.CORP_CD
                   , v.CUR_CD
                   , v.INV_DT
                   , v.DUE_DT
                   , v.AMT
                   , SUM(v.AMT) OVER (PARTITION BY v.CUST_ID, v.CORP_CD, v.CUR_CD ORDER BY v.DUE_DT, v.INV_NO ROWS UNBOUNDED PRECEDING) AS CUM_AMT
                FROM AR_INVOICE v
               WHERE v.INV_DT <= STR_TO_DATE(:baseDt, '%Y-%m-%d')
          ), PAID AS (
              SELECT
                     i.INV_NO
                   , i.CUST_ID
                   , i.CORP_CD
                   , i.CUR_CD
                   , i.INV_DT
                   , i.DUE_DT
                   , i.AMT
                   , LEAST(i.AMT, GREATEST(0, COALESCE(r.RCPT_AMT, 0) - (i.CUM_AMT - i.AMT))) AS PAID_AMT
                FROM INV_CUM i
            LEFT JOIN RCPT_SUM r
              ON i.CUST_ID = r.CUST_ID
                   AND i.CORP_CD = r.CORP_CD
                   AND i.CUR_CD = r.CUR_CD
               WHERE 1 = 1
          ), FX_NOW AS (
              SELECT
                     f.CUR_CD
                   , f.RATE
                FROM FX_RATE f
               WHERE f.RATE_DT = (SELECT
                                         MAX(g.RATE_DT)
                                    FROM FX_RATE g
                                   WHERE g.CUR_CD = f.CUR_CD
                                     AND g.RATE_DT <= STR_TO_DATE(:baseDt, '%Y-%m-%d'))
          ), DETAIL AS (
              SELECT
                     p.CORP_CD
                   , p.CUST_ID
                   , p.INV_NO
                   , p.CUR_CD
                   , p.INV_DT
                   , p.DUE_DT
                   , p.AMT
                   , p.PAID_AMT
                   , p.AMT - p.PAID_AMT AS BAL_AMT
                   , ROUND((p.AMT - p.PAID_AMT) * CASE WHEN p.CUR_CD = 'KRW' THEN 1 ELSE f.RATE END, 0) AS BAL_KRW
                   , DATEDIFF(STR_TO_DATE(:baseDt, '%Y-%m-%d'), p.DUE_DT) AS OVERDUE_DAYS
                   , CASE
                          WHEN DATEDIFF(STR_TO_DATE(:baseDt, '%Y-%m-%d'), p.DUE_DT) <= 0 THEN 'NOT_DUE'
                          WHEN DATEDIFF(STR_TO_DATE(:baseDt, '%Y-%m-%d'), p.DUE_DT) <= 30 THEN 'D001_030'
                          WHEN DATEDIFF(STR_TO_DATE(:baseDt, '%Y-%m-%d'), p.DUE_DT) <= 60 THEN 'D031_060'
                          WHEN DATEDIFF(STR_TO_DATE(:baseDt, '%Y-%m-%d'), p.DUE_DT) <= 90 THEN 'D061_090'
                          ELSE 'D091_OVER'
                     END AS AGE_BUCKET
                FROM PAID p
            LEFT JOIN FX_NOW f
              ON p.CUR_CD = f.CUR_CD
               WHERE p.AMT - p.PAID_AMT > 0
          )
          SELECT
                 'ROW' AS ROW_KIND
               , x.CORP_CD
               , x.CUST_ID
               , COUNT(*) AS INV_CNT
               , SUM(CASE WHEN x.AGE_BUCKET = 'NOT_DUE' THEN x.BAL_KRW ELSE 0 END) AS NOT_DUE_KRW
               , SUM(CASE WHEN x.AGE_BUCKET = 'D001_030' THEN x.BAL_KRW ELSE 0 END) AS D001_030_KRW
               , SUM(CASE WHEN x.AGE_BUCKET = 'D031_060' THEN x.BAL_KRW ELSE 0 END) AS D031_060_KRW
               , SUM(CASE WHEN x.AGE_BUCKET = 'D061_090' THEN x.BAL_KRW ELSE 0 END) AS D061_090_KRW
               , SUM(CASE WHEN x.AGE_BUCKET = 'D091_OVER' THEN x.BAL_KRW ELSE 0 END) AS D091_OVER_KRW
               , SUM(x.BAL_KRW) AS TOTAL_KRW
            FROM DETAIL x
           GROUP BY
                 x.CORP_CD
               , x.CUST_ID
           UNION ALL
          SELECT
                 'SUM'
               , NULL
               , NULL
               , COUNT(*) AS INV_CNT
               , SUM(CASE WHEN x.AGE_BUCKET = 'NOT_DUE' THEN x.BAL_KRW ELSE 0 END) AS NOT_DUE_KRW
               , SUM(CASE WHEN x.AGE_BUCKET = 'D001_030' THEN x.BAL_KRW ELSE 0 END) AS D001_030_KRW
               , SUM(CASE WHEN x.AGE_BUCKET = 'D031_060' THEN x.BAL_KRW ELSE 0 END) AS D031_060_KRW
               , SUM(CASE WHEN x.AGE_BUCKET = 'D061_090' THEN x.BAL_KRW ELSE 0 END) AS D061_090_KRW
               , SUM(CASE WHEN x.AGE_BUCKET = 'D091_OVER' THEN x.BAL_KRW ELSE 0 END) AS D091_OVER_KRW
               , SUM(x.BAL_KRW) AS TOTAL_KRW
            FROM DETAIL x
          HAVING COUNT(*) > 0
           ORDER BY
                 1 DESC
               , 2
               , 3"""),
      Map.entry("법인별 연체 비중 막대 (만기 지남 · 90일 넘음)",
          """
          -- [기준]
          -- 1. 기준일(:baseDt)까지 발행한 청구(INV_DT <= 기준일)와 받은 수금(RCPT_DT <= 기준일)만.
          -- 2. 수금은 고객 + 법인 + 통화마다 모아, 만기일이 이른 청구부터 갚은 것으로 나눈다(같은 만기는 청구번호 순). 개별 지정 매칭은 없다.
          -- 3. 잔액 = 청구 금액 − 나눠 받은 수금. 잔액 0 인 청구는 뺀다.
          -- 4. 연체일 = 기준일 − 만기일. 구간: 만기 전 · 1~30 · 31~60 · 61~90 · 90일 넘음.
          -- 5. 원화 환산 = 잔액 × 기준일 또는 그 전 가장 최근 환율(FX_RATE). KRW 는 1. 환율이 없으면 원화 금액은 비운다.
          -- 6. 수금이 청구보다 많아 남는 돈은 선수금이다(점검 예제).
          WITH RCPT_SUM AS (
              SELECT
                     r.CUST_ID
                   , r.CORP_CD
                   , r.CUR_CD
                   , SUM(r.AMT) AS RCPT_AMT
                FROM AR_RECEIPT r
               WHERE r.RCPT_DT <= STR_TO_DATE(:baseDt, '%Y-%m-%d')
               GROUP BY
                     r.CUST_ID
                   , r.CORP_CD
                   , r.CUR_CD
          ), INV_CUM AS (
              SELECT
                     v.INV_NO
                   , v.CUST_ID
                   , v.CORP_CD
                   , v.CUR_CD
                   , v.INV_DT
                   , v.DUE_DT
                   , v.AMT
                   , SUM(v.AMT) OVER (PARTITION BY v.CUST_ID, v.CORP_CD, v.CUR_CD ORDER BY v.DUE_DT, v.INV_NO ROWS UNBOUNDED PRECEDING) AS CUM_AMT
                FROM AR_INVOICE v
               WHERE v.INV_DT <= STR_TO_DATE(:baseDt, '%Y-%m-%d')
          ), PAID AS (
              SELECT
                     i.INV_NO
                   , i.CUST_ID
                   , i.CORP_CD
                   , i.CUR_CD
                   , i.INV_DT
                   , i.DUE_DT
                   , i.AMT
                   , LEAST(i.AMT, GREATEST(0, COALESCE(r.RCPT_AMT, 0) - (i.CUM_AMT - i.AMT))) AS PAID_AMT
                FROM INV_CUM i
            LEFT JOIN RCPT_SUM r
              ON i.CUST_ID = r.CUST_ID
                   AND i.CORP_CD = r.CORP_CD
                   AND i.CUR_CD = r.CUR_CD
               WHERE 1 = 1
          ), FX_NOW AS (
              SELECT
                     f.CUR_CD
                   , f.RATE
                FROM FX_RATE f
               WHERE f.RATE_DT = (SELECT
                                         MAX(g.RATE_DT)
                                    FROM FX_RATE g
                                   WHERE g.CUR_CD = f.CUR_CD
                                     AND g.RATE_DT <= STR_TO_DATE(:baseDt, '%Y-%m-%d'))
          ), DETAIL AS (
              SELECT
                     p.CORP_CD
                   , p.CUST_ID
                   , p.INV_NO
                   , p.CUR_CD
                   , p.INV_DT
                   , p.DUE_DT
                   , p.AMT
                   , p.PAID_AMT
                   , p.AMT - p.PAID_AMT AS BAL_AMT
                   , ROUND((p.AMT - p.PAID_AMT) * CASE WHEN p.CUR_CD = 'KRW' THEN 1 ELSE f.RATE END, 0) AS BAL_KRW
                   , DATEDIFF(STR_TO_DATE(:baseDt, '%Y-%m-%d'), p.DUE_DT) AS OVERDUE_DAYS
                   , CASE
                          WHEN DATEDIFF(STR_TO_DATE(:baseDt, '%Y-%m-%d'), p.DUE_DT) <= 0 THEN 'NOT_DUE'
                          WHEN DATEDIFF(STR_TO_DATE(:baseDt, '%Y-%m-%d'), p.DUE_DT) <= 30 THEN 'D001_030'
                          WHEN DATEDIFF(STR_TO_DATE(:baseDt, '%Y-%m-%d'), p.DUE_DT) <= 60 THEN 'D031_060'
                          WHEN DATEDIFF(STR_TO_DATE(:baseDt, '%Y-%m-%d'), p.DUE_DT) <= 90 THEN 'D061_090'
                          ELSE 'D091_OVER'
                     END AS AGE_BUCKET
                FROM PAID p
            LEFT JOIN FX_NOW f
              ON p.CUR_CD = f.CUR_CD
               WHERE p.AMT - p.PAID_AMT > 0
          )
          SELECT
                 x.CORP_CD
               , SUM(x.BAL_KRW) AS TOTAL_KRW
               , SUM(CASE WHEN x.AGE_BUCKET <> 'NOT_DUE' THEN x.BAL_KRW ELSE 0 END) AS OVERDUE_KRW
               , ROUND(100.0 * SUM(CASE WHEN x.AGE_BUCKET <> 'NOT_DUE' THEN x.BAL_KRW ELSE 0 END) / NULLIF(SUM(x.BAL_KRW), 0), 1) AS OVERDUE_PCT
               , ROUND(100.0 * SUM(CASE WHEN x.AGE_BUCKET = 'D091_OVER' THEN x.BAL_KRW ELSE 0 END) / NULLIF(SUM(x.BAL_KRW), 0), 1) AS OVER_90_PCT
            FROM DETAIL x
           GROUP BY
                 x.CORP_CD
           ORDER BY
                 x.CORP_CD"""),
      Map.entry("점검: 수금이 청구보다 많은 고객 (선수금)",
          """
          -- [기준]
          -- 1. 기준일(:baseDt)까지 발행한 청구(INV_DT <= 기준일)와 받은 수금(RCPT_DT <= 기준일)만.
          -- 2. 수금은 고객 + 법인 + 통화마다 모아, 만기일이 이른 청구부터 갚은 것으로 나눈다(같은 만기는 청구번호 순). 개별 지정 매칭은 없다.
          SELECT
                 r.CORP_CD
               , r.CUST_ID
               , r.CUR_CD
               , r.RCPT_AMT
               , COALESCE(i.INV_AMT, 0) AS INV_AMT
               , r.RCPT_AMT - COALESCE(i.INV_AMT, 0) AS ADVANCE_AMT
            FROM (SELECT
                         x.CUST_ID
                       , x.CORP_CD
                       , x.CUR_CD
                       , SUM(x.AMT) AS RCPT_AMT
                    FROM AR_RECEIPT x
                   WHERE x.RCPT_DT <= STR_TO_DATE(:baseDt, '%Y-%m-%d')
                   GROUP BY
                         x.CUST_ID
                       , x.CORP_CD
                       , x.CUR_CD) r
            LEFT JOIN (SELECT
                         y.CUST_ID
                       , y.CORP_CD
                       , y.CUR_CD
                       , SUM(y.AMT) AS INV_AMT
                    FROM AR_INVOICE y
                   WHERE y.INV_DT <= STR_TO_DATE(:baseDt, '%Y-%m-%d')
                   GROUP BY
                         y.CUST_ID
                       , y.CORP_CD
                       , y.CUR_CD) i
              ON i.CUST_ID = r.CUST_ID
             AND i.CORP_CD = r.CORP_CD
             AND i.CUR_CD = r.CUR_CD
           WHERE r.RCPT_AMT > COALESCE(i.INV_AMT, 0)
           ORDER BY
                 ADVANCE_AMT DESC
               , r.CUST_ID"""),
      Map.entry("일별 근무 시간 상세 (출퇴근 · 휴게 · 야간 · 휴일 · 휴가)",
          """
          -- [기준]
          -- 1. 근무일 = 기록 시각에서 :dayCutHour 시간(비우면 6)을 뺀 날짜. 새벽 퇴근은 전날 근무로 본다. 대상은 근무일 :fromDt ~ :toDt.
          -- 2. 출근 = 그 근무일 첫 출근(IN), 퇴근 = 마지막 퇴근(OUT). 퇴근이 없으면 근무 시간을 세지 않고 퇴근 누락으로 센다.
          -- 3. 체류 = 퇴근 − 출근. 휴게는 체류 8시간 이상이면 60분, 4시간 이상이면 30분을 뺀다. 근무 = 체류 − 휴게.
          -- 4. 야간(퇴근이 있는 날만) = 22시 ~ 다음 날 6시(그날 0시 ~ 6시 포함)와 겹친 분. 휴일 근무 = 영업일 달력(WORK_CAL)에서 WORK_YN = 0 인 날의 근무.
          -- 5. 휴가 인정: 영업일의 FULL 은 480분, AM · PM 은 240분을 근무로 인정해 더한다.
          -- 6. 주는 월요일 시작. 주 합계(근무 + 휴가 인정)가 52시간(3,120분)을 넘으면 초과.
          WITH DAY_LOG AS (
              SELECT
                     l.EMP_ID
                   , DATE(l.LOG_TS - INTERVAL COALESCE(:dayCutHour, 6) HOUR) AS WORK_DT
                   , MIN(CASE WHEN l.IO_CD = 'IN' THEN l.LOG_TS END) AS IN_TS
                   , MAX(CASE WHEN l.IO_CD = 'OUT' THEN l.LOG_TS END) AS OUT_TS
                   , SUM(CASE WHEN l.IO_CD = 'IN' THEN 1 ELSE 0 END) AS IN_CNT
                FROM ATTEND_LOG l
               GROUP BY
                     l.EMP_ID
                   , DATE(l.LOG_TS - INTERVAL COALESCE(:dayCutHour, 6) HOUR)
          ), WORKED AS (
              SELECT
                     w.EMP_ID
                   , w.WORK_DT
                   , w.IN_TS
                   , w.OUT_TS
                   , w.IN_CNT
                   , CASE WHEN w.OUT_TS IS NULL THEN 1 ELSE 0 END AS NO_OUT
                   , ROUND(TIMESTAMPDIFF(SECOND, w.IN_TS, w.OUT_TS) / 60, 2) AS STAY_MIN
                   , ROUND(TIMESTAMPDIFF(SECOND, w.IN_TS, w.OUT_TS) / 60, 2)
                     - CASE WHEN ROUND(TIMESTAMPDIFF(SECOND, w.IN_TS, w.OUT_TS) / 60, 2) >= 480 THEN 60 WHEN ROUND(TIMESTAMPDIFF(SECOND, w.IN_TS, w.OUT_TS) / 60, 2) >= 240 THEN 30 ELSE 0 END AS WORK_MIN
                   , CASE WHEN w.OUT_TS IS NOT NULL AND w.IN_TS IS NOT NULL THEN GREATEST(0, ROUND(TIMESTAMPDIFF(SECOND, GREATEST(w.IN_TS, (w.WORK_DT + INTERVAL 22 HOUR)), LEAST(w.OUT_TS, (w.WORK_DT + INTERVAL 30 HOUR))) / 60, 2))
                        + GREATEST(0, ROUND(TIMESTAMPDIFF(SECOND, GREATEST(w.IN_TS, (w.WORK_DT + INTERVAL 0 HOUR)), LEAST(w.OUT_TS, (w.WORK_DT + INTERVAL 6 HOUR))) / 60, 2)) END AS NIGHT_MIN
                FROM DAY_LOG w
               WHERE w.WORK_DT BETWEEN STR_TO_DATE(:fromDt, '%Y-%m-%d') AND STR_TO_DATE(:toDt, '%Y-%m-%d')
          ), DAYS AS (
              SELECT
                     u.EMP_ID
                   , u.WORK_DT
                   , MAX(u.IN_TS) AS IN_TS
                   , MAX(u.OUT_TS) AS OUT_TS
                   , MAX(u.NO_OUT) AS NO_OUT
                   , MAX(u.IN_CNT) AS IN_CNT
                   , SUM(COALESCE(u.WORK_MIN, 0)) AS WORK_MIN
                   , SUM(COALESCE(u.NIGHT_MIN, 0)) AS NIGHT_MIN
                   , SUM(u.LEAVE_MIN) AS LEAVE_MIN
                FROM (SELECT
                             w.EMP_ID
                           , w.WORK_DT
                           , w.IN_TS
                           , w.OUT_TS
                           , w.NO_OUT
                           , w.IN_CNT
                           , w.WORK_MIN
                           , w.NIGHT_MIN
                           , 0 AS LEAVE_MIN
                        FROM WORKED w
                       UNION ALL
                      SELECT
                             v.EMP_ID
                           , v.LEAVE_DT
                           , NULL
                           , NULL
                           , 0
                           , 0
                           , 0
                           , 0
                           , CASE WHEN v.LEAVE_TYPE = 'FULL' THEN 480 ELSE 240 END
                        FROM EMP_LEAVE v
                           , WORK_CAL c
                       WHERE c.CAL_DT = v.LEAVE_DT
                         AND c.WORK_YN = 1
                         AND v.LEAVE_DT BETWEEN STR_TO_DATE(:fromDt, '%Y-%m-%d') AND STR_TO_DATE(:toDt, '%Y-%m-%d')) u
               GROUP BY
                     u.EMP_ID
                   , u.WORK_DT
          ), DETAIL AS (
              SELECT
                     e.DEPT_CD
                   , x.EMP_ID
                   , e.EMP_NAME
                   , x.WORK_DT
                   , (x.WORK_DT - INTERVAL WEEKDAY(x.WORK_DT) DAY) AS WEEK_START
                   , x.IN_TS
                   , x.OUT_TS
                   , x.NO_OUT
                   , x.IN_CNT
                   , x.WORK_MIN
                   , x.NIGHT_MIN
                   , CASE WHEN c.WORK_YN = 0 THEN x.WORK_MIN ELSE 0 END AS HOLIDAY_MIN
                   , x.LEAVE_MIN
                FROM DAYS x
                   , EMP e
                   , WORK_CAL c
               WHERE e.EMP_ID = x.EMP_ID
                 AND c.CAL_DT = x.WORK_DT
          )
          SELECT
                 x.DEPT_CD
               , x.EMP_ID
               , x.EMP_NAME
               , x.WORK_DT
               , x.IN_TS
               , x.OUT_TS
               , CASE WHEN x.NO_OUT = 1 THEN '퇴근 누락' END AS NOTE
               , x.WORK_MIN
               , x.NIGHT_MIN
               , x.HOLIDAY_MIN
               , x.LEAVE_MIN
            FROM DETAIL x
           WHERE (:empId IS NULL OR x.EMP_ID = :empId)
           ORDER BY
                 x.EMP_ID
               , x.WORK_DT"""),
      Map.entry("주별 합계와 52시간 넘은 주",
          """
          -- [기준]
          -- 1. 근무일 = 기록 시각에서 :dayCutHour 시간(비우면 6)을 뺀 날짜. 새벽 퇴근은 전날 근무로 본다. 대상은 근무일 :fromDt ~ :toDt.
          -- 2. 출근 = 그 근무일 첫 출근(IN), 퇴근 = 마지막 퇴근(OUT). 퇴근이 없으면 근무 시간을 세지 않고 퇴근 누락으로 센다.
          -- 3. 체류 = 퇴근 − 출근. 휴게는 체류 8시간 이상이면 60분, 4시간 이상이면 30분을 뺀다. 근무 = 체류 − 휴게.
          -- 4. 야간(퇴근이 있는 날만) = 22시 ~ 다음 날 6시(그날 0시 ~ 6시 포함)와 겹친 분. 휴일 근무 = 영업일 달력(WORK_CAL)에서 WORK_YN = 0 인 날의 근무.
          -- 5. 휴가 인정: 영업일의 FULL 은 480분, AM · PM 은 240분을 근무로 인정해 더한다.
          -- 6. 주는 월요일 시작. 주 합계(근무 + 휴가 인정)가 52시간(3,120분)을 넘으면 초과.
          WITH DAY_LOG AS (
              SELECT
                     l.EMP_ID
                   , DATE(l.LOG_TS - INTERVAL COALESCE(:dayCutHour, 6) HOUR) AS WORK_DT
                   , MIN(CASE WHEN l.IO_CD = 'IN' THEN l.LOG_TS END) AS IN_TS
                   , MAX(CASE WHEN l.IO_CD = 'OUT' THEN l.LOG_TS END) AS OUT_TS
                   , SUM(CASE WHEN l.IO_CD = 'IN' THEN 1 ELSE 0 END) AS IN_CNT
                FROM ATTEND_LOG l
               GROUP BY
                     l.EMP_ID
                   , DATE(l.LOG_TS - INTERVAL COALESCE(:dayCutHour, 6) HOUR)
          ), WORKED AS (
              SELECT
                     w.EMP_ID
                   , w.WORK_DT
                   , w.IN_TS
                   , w.OUT_TS
                   , w.IN_CNT
                   , CASE WHEN w.OUT_TS IS NULL THEN 1 ELSE 0 END AS NO_OUT
                   , ROUND(TIMESTAMPDIFF(SECOND, w.IN_TS, w.OUT_TS) / 60, 2) AS STAY_MIN
                   , ROUND(TIMESTAMPDIFF(SECOND, w.IN_TS, w.OUT_TS) / 60, 2)
                     - CASE WHEN ROUND(TIMESTAMPDIFF(SECOND, w.IN_TS, w.OUT_TS) / 60, 2) >= 480 THEN 60 WHEN ROUND(TIMESTAMPDIFF(SECOND, w.IN_TS, w.OUT_TS) / 60, 2) >= 240 THEN 30 ELSE 0 END AS WORK_MIN
                   , CASE WHEN w.OUT_TS IS NOT NULL AND w.IN_TS IS NOT NULL THEN GREATEST(0, ROUND(TIMESTAMPDIFF(SECOND, GREATEST(w.IN_TS, (w.WORK_DT + INTERVAL 22 HOUR)), LEAST(w.OUT_TS, (w.WORK_DT + INTERVAL 30 HOUR))) / 60, 2))
                        + GREATEST(0, ROUND(TIMESTAMPDIFF(SECOND, GREATEST(w.IN_TS, (w.WORK_DT + INTERVAL 0 HOUR)), LEAST(w.OUT_TS, (w.WORK_DT + INTERVAL 6 HOUR))) / 60, 2)) END AS NIGHT_MIN
                FROM DAY_LOG w
               WHERE w.WORK_DT BETWEEN STR_TO_DATE(:fromDt, '%Y-%m-%d') AND STR_TO_DATE(:toDt, '%Y-%m-%d')
          ), DAYS AS (
              SELECT
                     u.EMP_ID
                   , u.WORK_DT
                   , MAX(u.IN_TS) AS IN_TS
                   , MAX(u.OUT_TS) AS OUT_TS
                   , MAX(u.NO_OUT) AS NO_OUT
                   , MAX(u.IN_CNT) AS IN_CNT
                   , SUM(COALESCE(u.WORK_MIN, 0)) AS WORK_MIN
                   , SUM(COALESCE(u.NIGHT_MIN, 0)) AS NIGHT_MIN
                   , SUM(u.LEAVE_MIN) AS LEAVE_MIN
                FROM (SELECT
                             w.EMP_ID
                           , w.WORK_DT
                           , w.IN_TS
                           , w.OUT_TS
                           , w.NO_OUT
                           , w.IN_CNT
                           , w.WORK_MIN
                           , w.NIGHT_MIN
                           , 0 AS LEAVE_MIN
                        FROM WORKED w
                       UNION ALL
                      SELECT
                             v.EMP_ID
                           , v.LEAVE_DT
                           , NULL
                           , NULL
                           , 0
                           , 0
                           , 0
                           , 0
                           , CASE WHEN v.LEAVE_TYPE = 'FULL' THEN 480 ELSE 240 END
                        FROM EMP_LEAVE v
                           , WORK_CAL c
                       WHERE c.CAL_DT = v.LEAVE_DT
                         AND c.WORK_YN = 1
                         AND v.LEAVE_DT BETWEEN STR_TO_DATE(:fromDt, '%Y-%m-%d') AND STR_TO_DATE(:toDt, '%Y-%m-%d')) u
               GROUP BY
                     u.EMP_ID
                   , u.WORK_DT
          ), DETAIL AS (
              SELECT
                     e.DEPT_CD
                   , x.EMP_ID
                   , e.EMP_NAME
                   , x.WORK_DT
                   , (x.WORK_DT - INTERVAL WEEKDAY(x.WORK_DT) DAY) AS WEEK_START
                   , x.IN_TS
                   , x.OUT_TS
                   , x.NO_OUT
                   , x.IN_CNT
                   , x.WORK_MIN
                   , x.NIGHT_MIN
                   , CASE WHEN c.WORK_YN = 0 THEN x.WORK_MIN ELSE 0 END AS HOLIDAY_MIN
                   , x.LEAVE_MIN
                FROM DAYS x
                   , EMP e
                   , WORK_CAL c
               WHERE e.EMP_ID = x.EMP_ID
                 AND c.CAL_DT = x.WORK_DT
          ), WEEKS AS (
              SELECT
                     x.DEPT_CD
                   , x.EMP_ID
                   , x.EMP_NAME
                   , x.WEEK_START
                   , SUM(x.WORK_MIN) AS WORK_MIN
                   , SUM(x.LEAVE_MIN) AS LEAVE_MIN
                   , SUM(x.WORK_MIN + x.LEAVE_MIN) AS TOTAL_MIN
                   , SUM(x.NIGHT_MIN) AS NIGHT_MIN
                   , SUM(x.HOLIDAY_MIN) AS HOLIDAY_MIN
                FROM DETAIL x
               GROUP BY
                     x.DEPT_CD
                   , x.EMP_ID
                   , x.EMP_NAME
                   , x.WEEK_START
          )
          SELECT
                 w.DEPT_CD
               , w.EMP_ID
               , w.EMP_NAME
               , w.WEEK_START
               , ROUND(w.WORK_MIN / 60, 1) AS WORK_HOURS
               , ROUND(w.LEAVE_MIN / 60, 1) AS LEAVE_HOURS
               , ROUND(w.TOTAL_MIN / 60, 1) AS TOTAL_HOURS
               , GREATEST(0, w.TOTAL_MIN - 3120) AS OVER_MIN
               , ROUND(w.NIGHT_MIN / 60, 1) AS NIGHT_HOURS
               , ROUND(w.HOLIDAY_MIN / 60, 1) AS HOLIDAY_HOURS
            FROM WEEKS w
           WHERE (COALESCE(:overOnly, 'N') <> 'Y' OR w.TOTAL_MIN > 3120)
           ORDER BY
                 w.EMP_ID
               , w.WEEK_START"""),
      Map.entry("부서별 근태 요약 (평균 근무 · 52시간 초과 인원 · 야간 · 휴일)",
          """
          -- [기준]
          -- 1. 근무일 = 기록 시각에서 :dayCutHour 시간(비우면 6)을 뺀 날짜. 새벽 퇴근은 전날 근무로 본다. 대상은 근무일 :fromDt ~ :toDt.
          -- 2. 출근 = 그 근무일 첫 출근(IN), 퇴근 = 마지막 퇴근(OUT). 퇴근이 없으면 근무 시간을 세지 않고 퇴근 누락으로 센다.
          -- 3. 체류 = 퇴근 − 출근. 휴게는 체류 8시간 이상이면 60분, 4시간 이상이면 30분을 뺀다. 근무 = 체류 − 휴게.
          -- 4. 야간(퇴근이 있는 날만) = 22시 ~ 다음 날 6시(그날 0시 ~ 6시 포함)와 겹친 분. 휴일 근무 = 영업일 달력(WORK_CAL)에서 WORK_YN = 0 인 날의 근무.
          -- 5. 휴가 인정: 영업일의 FULL 은 480분, AM · PM 은 240분을 근무로 인정해 더한다.
          -- 6. 주는 월요일 시작. 주 합계(근무 + 휴가 인정)가 52시간(3,120분)을 넘으면 초과.
          WITH DAY_LOG AS (
              SELECT
                     l.EMP_ID
                   , DATE(l.LOG_TS - INTERVAL COALESCE(:dayCutHour, 6) HOUR) AS WORK_DT
                   , MIN(CASE WHEN l.IO_CD = 'IN' THEN l.LOG_TS END) AS IN_TS
                   , MAX(CASE WHEN l.IO_CD = 'OUT' THEN l.LOG_TS END) AS OUT_TS
                   , SUM(CASE WHEN l.IO_CD = 'IN' THEN 1 ELSE 0 END) AS IN_CNT
                FROM ATTEND_LOG l
               GROUP BY
                     l.EMP_ID
                   , DATE(l.LOG_TS - INTERVAL COALESCE(:dayCutHour, 6) HOUR)
          ), WORKED AS (
              SELECT
                     w.EMP_ID
                   , w.WORK_DT
                   , w.IN_TS
                   , w.OUT_TS
                   , w.IN_CNT
                   , CASE WHEN w.OUT_TS IS NULL THEN 1 ELSE 0 END AS NO_OUT
                   , ROUND(TIMESTAMPDIFF(SECOND, w.IN_TS, w.OUT_TS) / 60, 2) AS STAY_MIN
                   , ROUND(TIMESTAMPDIFF(SECOND, w.IN_TS, w.OUT_TS) / 60, 2)
                     - CASE WHEN ROUND(TIMESTAMPDIFF(SECOND, w.IN_TS, w.OUT_TS) / 60, 2) >= 480 THEN 60 WHEN ROUND(TIMESTAMPDIFF(SECOND, w.IN_TS, w.OUT_TS) / 60, 2) >= 240 THEN 30 ELSE 0 END AS WORK_MIN
                   , CASE WHEN w.OUT_TS IS NOT NULL AND w.IN_TS IS NOT NULL THEN GREATEST(0, ROUND(TIMESTAMPDIFF(SECOND, GREATEST(w.IN_TS, (w.WORK_DT + INTERVAL 22 HOUR)), LEAST(w.OUT_TS, (w.WORK_DT + INTERVAL 30 HOUR))) / 60, 2))
                        + GREATEST(0, ROUND(TIMESTAMPDIFF(SECOND, GREATEST(w.IN_TS, (w.WORK_DT + INTERVAL 0 HOUR)), LEAST(w.OUT_TS, (w.WORK_DT + INTERVAL 6 HOUR))) / 60, 2)) END AS NIGHT_MIN
                FROM DAY_LOG w
               WHERE w.WORK_DT BETWEEN STR_TO_DATE(:fromDt, '%Y-%m-%d') AND STR_TO_DATE(:toDt, '%Y-%m-%d')
          ), DAYS AS (
              SELECT
                     u.EMP_ID
                   , u.WORK_DT
                   , MAX(u.IN_TS) AS IN_TS
                   , MAX(u.OUT_TS) AS OUT_TS
                   , MAX(u.NO_OUT) AS NO_OUT
                   , MAX(u.IN_CNT) AS IN_CNT
                   , SUM(COALESCE(u.WORK_MIN, 0)) AS WORK_MIN
                   , SUM(COALESCE(u.NIGHT_MIN, 0)) AS NIGHT_MIN
                   , SUM(u.LEAVE_MIN) AS LEAVE_MIN
                FROM (SELECT
                             w.EMP_ID
                           , w.WORK_DT
                           , w.IN_TS
                           , w.OUT_TS
                           , w.NO_OUT
                           , w.IN_CNT
                           , w.WORK_MIN
                           , w.NIGHT_MIN
                           , 0 AS LEAVE_MIN
                        FROM WORKED w
                       UNION ALL
                      SELECT
                             v.EMP_ID
                           , v.LEAVE_DT
                           , NULL
                           , NULL
                           , 0
                           , 0
                           , 0
                           , 0
                           , CASE WHEN v.LEAVE_TYPE = 'FULL' THEN 480 ELSE 240 END
                        FROM EMP_LEAVE v
                           , WORK_CAL c
                       WHERE c.CAL_DT = v.LEAVE_DT
                         AND c.WORK_YN = 1
                         AND v.LEAVE_DT BETWEEN STR_TO_DATE(:fromDt, '%Y-%m-%d') AND STR_TO_DATE(:toDt, '%Y-%m-%d')) u
               GROUP BY
                     u.EMP_ID
                   , u.WORK_DT
          ), DETAIL AS (
              SELECT
                     e.DEPT_CD
                   , x.EMP_ID
                   , e.EMP_NAME
                   , x.WORK_DT
                   , (x.WORK_DT - INTERVAL WEEKDAY(x.WORK_DT) DAY) AS WEEK_START
                   , x.IN_TS
                   , x.OUT_TS
                   , x.NO_OUT
                   , x.IN_CNT
                   , x.WORK_MIN
                   , x.NIGHT_MIN
                   , CASE WHEN c.WORK_YN = 0 THEN x.WORK_MIN ELSE 0 END AS HOLIDAY_MIN
                   , x.LEAVE_MIN
                FROM DAYS x
                   , EMP e
                   , WORK_CAL c
               WHERE e.EMP_ID = x.EMP_ID
                 AND c.CAL_DT = x.WORK_DT
          ), WEEKS AS (
              SELECT
                     x.DEPT_CD
                   , x.EMP_ID
                   , x.EMP_NAME
                   , x.WEEK_START
                   , SUM(x.WORK_MIN) AS WORK_MIN
                   , SUM(x.LEAVE_MIN) AS LEAVE_MIN
                   , SUM(x.WORK_MIN + x.LEAVE_MIN) AS TOTAL_MIN
                   , SUM(x.NIGHT_MIN) AS NIGHT_MIN
                   , SUM(x.HOLIDAY_MIN) AS HOLIDAY_MIN
                FROM DETAIL x
               GROUP BY
                     x.DEPT_CD
                   , x.EMP_ID
                   , x.EMP_NAME
                   , x.WEEK_START
          ), PER_DEPT AS (
              SELECT
                     x.DEPT_CD
                   , COUNT(DISTINCT x.EMP_ID) AS EMP_CNT
                   , ROUND(SUM(CASE WHEN x.NO_OUT = 0 AND x.WORK_MIN > 0 THEN x.WORK_MIN END) / 60
                           / NULLIF(SUM(CASE WHEN x.NO_OUT = 0 AND x.WORK_MIN > 0 THEN 1 ELSE 0 END), 0), 1) AS AVG_DAY_HOURS
                   , ROUND(SUM(x.NIGHT_MIN) / 60, 1) AS NIGHT_HOURS
                   , ROUND(SUM(x.HOLIDAY_MIN) / 60, 1) AS HOLIDAY_HOURS
                   , SUM(x.NO_OUT) AS NO_OUT_CNT
                FROM DETAIL x
               GROUP BY
                     x.DEPT_CD
          ), OVER_EMP AS (
              SELECT
                     w.DEPT_CD
                   , COUNT(DISTINCT w.EMP_ID) AS OVER_52_EMP_CNT
                FROM WEEKS w
               WHERE w.TOTAL_MIN > 3120
               GROUP BY
                     w.DEPT_CD
          )
          SELECT
                 p.DEPT_CD
               , p.EMP_CNT
               , p.AVG_DAY_HOURS
               , COALESCE(o.OVER_52_EMP_CNT, 0) AS OVER_52_EMP_CNT
               , p.NIGHT_HOURS
               , p.HOLIDAY_HOURS
               , p.NO_OUT_CNT
            FROM PER_DEPT p
            LEFT JOIN OVER_EMP o
              ON o.DEPT_CD = p.DEPT_CD
           ORDER BY
                 p.DEPT_CD"""),
      Map.entry("점검: 퇴근 누락 · 출근을 두 번 찍은 날",
          """
          -- [기준]
          -- 1. 근무일 = 기록 시각에서 :dayCutHour 시간(비우면 6)을 뺀 날짜. 새벽 퇴근은 전날 근무로 본다. 대상은 근무일 :fromDt ~ :toDt.
          -- 2. 출근 = 그 근무일 첫 출근(IN), 퇴근 = 마지막 퇴근(OUT). 퇴근이 없으면 근무 시간을 세지 않고 퇴근 누락으로 센다.
          WITH DAY_LOG AS (
              SELECT
                     l.EMP_ID
                   , DATE(l.LOG_TS - INTERVAL COALESCE(:dayCutHour, 6) HOUR) AS WORK_DT
                   , MIN(CASE WHEN l.IO_CD = 'IN' THEN l.LOG_TS END) AS IN_TS
                   , MAX(CASE WHEN l.IO_CD = 'OUT' THEN l.LOG_TS END) AS OUT_TS
                   , SUM(CASE WHEN l.IO_CD = 'IN' THEN 1 ELSE 0 END) AS IN_CNT
                FROM ATTEND_LOG l
               GROUP BY
                     l.EMP_ID
                   , DATE(l.LOG_TS - INTERVAL COALESCE(:dayCutHour, 6) HOUR)
          ), WORKED AS (
              SELECT
                     w.EMP_ID
                   , w.WORK_DT
                   , w.IN_TS
                   , w.OUT_TS
                   , w.IN_CNT
                   , CASE WHEN w.OUT_TS IS NULL THEN 1 ELSE 0 END AS NO_OUT
                   , ROUND(TIMESTAMPDIFF(SECOND, w.IN_TS, w.OUT_TS) / 60, 2) AS STAY_MIN
                   , ROUND(TIMESTAMPDIFF(SECOND, w.IN_TS, w.OUT_TS) / 60, 2)
                     - CASE WHEN ROUND(TIMESTAMPDIFF(SECOND, w.IN_TS, w.OUT_TS) / 60, 2) >= 480 THEN 60 WHEN ROUND(TIMESTAMPDIFF(SECOND, w.IN_TS, w.OUT_TS) / 60, 2) >= 240 THEN 30 ELSE 0 END AS WORK_MIN
                   , CASE WHEN w.OUT_TS IS NOT NULL AND w.IN_TS IS NOT NULL THEN GREATEST(0, ROUND(TIMESTAMPDIFF(SECOND, GREATEST(w.IN_TS, (w.WORK_DT + INTERVAL 22 HOUR)), LEAST(w.OUT_TS, (w.WORK_DT + INTERVAL 30 HOUR))) / 60, 2))
                        + GREATEST(0, ROUND(TIMESTAMPDIFF(SECOND, GREATEST(w.IN_TS, (w.WORK_DT + INTERVAL 0 HOUR)), LEAST(w.OUT_TS, (w.WORK_DT + INTERVAL 6 HOUR))) / 60, 2)) END AS NIGHT_MIN
                FROM DAY_LOG w
               WHERE w.WORK_DT BETWEEN STR_TO_DATE(:fromDt, '%Y-%m-%d') AND STR_TO_DATE(:toDt, '%Y-%m-%d')
          ), DAYS AS (
              SELECT
                     u.EMP_ID
                   , u.WORK_DT
                   , MAX(u.IN_TS) AS IN_TS
                   , MAX(u.OUT_TS) AS OUT_TS
                   , MAX(u.NO_OUT) AS NO_OUT
                   , MAX(u.IN_CNT) AS IN_CNT
                   , SUM(COALESCE(u.WORK_MIN, 0)) AS WORK_MIN
                   , SUM(COALESCE(u.NIGHT_MIN, 0)) AS NIGHT_MIN
                   , SUM(u.LEAVE_MIN) AS LEAVE_MIN
                FROM (SELECT
                             w.EMP_ID
                           , w.WORK_DT
                           , w.IN_TS
                           , w.OUT_TS
                           , w.NO_OUT
                           , w.IN_CNT
                           , w.WORK_MIN
                           , w.NIGHT_MIN
                           , 0 AS LEAVE_MIN
                        FROM WORKED w
                       UNION ALL
                      SELECT
                             v.EMP_ID
                           , v.LEAVE_DT
                           , NULL
                           , NULL
                           , 0
                           , 0
                           , 0
                           , 0
                           , CASE WHEN v.LEAVE_TYPE = 'FULL' THEN 480 ELSE 240 END
                        FROM EMP_LEAVE v
                           , WORK_CAL c
                       WHERE c.CAL_DT = v.LEAVE_DT
                         AND c.WORK_YN = 1
                         AND v.LEAVE_DT BETWEEN STR_TO_DATE(:fromDt, '%Y-%m-%d') AND STR_TO_DATE(:toDt, '%Y-%m-%d')) u
               GROUP BY
                     u.EMP_ID
                   , u.WORK_DT
          ), DETAIL AS (
              SELECT
                     e.DEPT_CD
                   , x.EMP_ID
                   , e.EMP_NAME
                   , x.WORK_DT
                   , (x.WORK_DT - INTERVAL WEEKDAY(x.WORK_DT) DAY) AS WEEK_START
                   , x.IN_TS
                   , x.OUT_TS
                   , x.NO_OUT
                   , x.IN_CNT
                   , x.WORK_MIN
                   , x.NIGHT_MIN
                   , CASE WHEN c.WORK_YN = 0 THEN x.WORK_MIN ELSE 0 END AS HOLIDAY_MIN
                   , x.LEAVE_MIN
                FROM DAYS x
                   , EMP e
                   , WORK_CAL c
               WHERE e.EMP_ID = x.EMP_ID
                 AND c.CAL_DT = x.WORK_DT
          )
          SELECT
                 x.DEPT_CD
               , x.EMP_ID
               , x.EMP_NAME
               , x.WORK_DT
               , x.IN_TS
               , x.IN_CNT
               , CASE WHEN x.NO_OUT = 1 THEN '퇴근 누락' ELSE '출근 두 번' END AS ISSUE
            FROM DETAIL x
           WHERE x.NO_OUT = 1
              OR x.IN_CNT > 1
           ORDER BY
                 x.EMP_ID
               , x.WORK_DT"""),
      Map.entry("매출 귀속 상세 (어느 담당자 실적인지, 팝업)",
          """
          -- [기준]
          -- 1. 대상 달: 매출일(SALE_DT)의 'YYYY-MM' 이 :fromYm ~ :toYm. 전년 같은 달 실적도 함께 본다.
          -- 2. 반품(SALE_TYPE = 'RETURN')은 음수로 빼서 순매출로 센다.
          -- 3. 원화 = 금액 × 매출일 환율. 그날 환율이 없으면(주말 · 휴일) 그 전 가장 최근 환율. KRW 는 1.
          -- 4. 실적 귀속: 매출일에 그 고객을 맡고 있던 담당자(CUST_OWNER: FROM_DT <= 매출일, TO_DT 가 비었거나 >= 매출일).
          --    담당 기간이 겹치면 나중에 시작한 담당자 한 사람에게만. 담당자가 없으면 EMP_ID 가 빈 미지정 실적.
          -- 5. 달성률 = 순매출 ÷ 목표(SALES_TARGET). 누계는 그해 1월부터 그 달까지 더한 순매출 ÷ 누계 목표.
          WITH SALE_KRW AS (
              SELECT
                     s.SALE_NO
                   , s.CUST_ID
                   , s.SALE_DT
                   , DATE_FORMAT(s.SALE_DT, '%Y-%m') AS YM
                   , CASE WHEN s.SALE_TYPE = 'RETURN' THEN -1 ELSE 1 END * s.AMT
                     * CASE WHEN s.CUR_CD = 'KRW' THEN 1
                            ELSE (SELECT
                                         f.RATE
                                    FROM FX_RATE f
                                   WHERE f.CUR_CD = s.CUR_CD
                                     AND f.RATE_DT = (SELECT
                                                             MAX(g.RATE_DT)
                                                        FROM FX_RATE g
                                                       WHERE g.CUR_CD = s.CUR_CD
                                                         AND g.RATE_DT <= s.SALE_DT))
                       END AS NET_KRW
                FROM SALES s
          ), OWNED AS (
              SELECT
                     k.SALE_NO
                   , k.CUST_ID
                   , k.SALE_DT
                   , k.YM
                   , k.NET_KRW
                   , o.EMP_ID
                   , ROW_NUMBER() OVER (PARTITION BY k.SALE_NO ORDER BY o.FROM_DT DESC) AS RN
                FROM SALE_KRW k
                LEFT JOIN CUST_OWNER o
                  ON o.CUST_ID = k.CUST_ID
                 AND o.FROM_DT <= k.SALE_DT
                 AND (o.TO_DT IS NULL OR o.TO_DT >= k.SALE_DT)
          ), ATTR AS (
              SELECT
                     w.SALE_NO
                   , w.CUST_ID
                   , w.SALE_DT
                   , w.YM
                   , w.NET_KRW
                   , w.EMP_ID
                FROM OWNED w
               WHERE w.RN = 1
          ), MONTHLY AS (
              SELECT
                     a.EMP_ID
                   , a.YM
                   , SUM(a.NET_KRW) AS NET_KRW
                FROM ATTR a
               GROUP BY
                     a.EMP_ID
                   , a.YM
          )
          SELECT
                 a.YM
               , a.EMP_ID
               , a.CUST_ID
               , a.SALE_NO
               , a.SALE_DT
               , ROUND(a.NET_KRW, 0) AS NET_KRW
            FROM ATTR a
           WHERE a.YM BETWEEN COALESCE(:fromYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')) AND COALESCE(:toYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m'))
             AND (:empId IS NULL OR a.EMP_ID = :empId)
             AND (:ym IS NULL OR a.YM = :ym)
           ORDER BY
                 a.YM
               , a.EMP_ID
               , a.SALE_DT
               , a.SALE_NO"""),
      Map.entry("담당자 · 월별 목표 대비 실적 (월 · 누계 달성률, 전년 같은 달)",
          """
          -- [기준]
          -- 1. 대상 달: 매출일(SALE_DT)의 'YYYY-MM' 이 :fromYm ~ :toYm. 전년 같은 달 실적도 함께 본다.
          -- 2. 반품(SALE_TYPE = 'RETURN')은 음수로 빼서 순매출로 센다.
          -- 3. 원화 = 금액 × 매출일 환율. 그날 환율이 없으면(주말 · 휴일) 그 전 가장 최근 환율. KRW 는 1.
          -- 4. 실적 귀속: 매출일에 그 고객을 맡고 있던 담당자(CUST_OWNER: FROM_DT <= 매출일, TO_DT 가 비었거나 >= 매출일).
          --    담당 기간이 겹치면 나중에 시작한 담당자 한 사람에게만. 담당자가 없으면 EMP_ID 가 빈 미지정 실적.
          -- 5. 달성률 = 순매출 ÷ 목표(SALES_TARGET). 누계는 그해 1월부터 그 달까지 더한 순매출 ÷ 누계 목표.
          WITH SALE_KRW AS (
              SELECT
                     s.SALE_NO
                   , s.CUST_ID
                   , s.SALE_DT
                   , DATE_FORMAT(s.SALE_DT, '%Y-%m') AS YM
                   , CASE WHEN s.SALE_TYPE = 'RETURN' THEN -1 ELSE 1 END * s.AMT
                     * CASE WHEN s.CUR_CD = 'KRW' THEN 1
                            ELSE (SELECT
                                         f.RATE
                                    FROM FX_RATE f
                                   WHERE f.CUR_CD = s.CUR_CD
                                     AND f.RATE_DT = (SELECT
                                                             MAX(g.RATE_DT)
                                                        FROM FX_RATE g
                                                       WHERE g.CUR_CD = s.CUR_CD
                                                         AND g.RATE_DT <= s.SALE_DT))
                       END AS NET_KRW
                FROM SALES s
          ), OWNED AS (
              SELECT
                     k.SALE_NO
                   , k.CUST_ID
                   , k.SALE_DT
                   , k.YM
                   , k.NET_KRW
                   , o.EMP_ID
                   , ROW_NUMBER() OVER (PARTITION BY k.SALE_NO ORDER BY o.FROM_DT DESC) AS RN
                FROM SALE_KRW k
                LEFT JOIN CUST_OWNER o
                  ON o.CUST_ID = k.CUST_ID
                 AND o.FROM_DT <= k.SALE_DT
                 AND (o.TO_DT IS NULL OR o.TO_DT >= k.SALE_DT)
          ), ATTR AS (
              SELECT
                     w.SALE_NO
                   , w.CUST_ID
                   , w.SALE_DT
                   , w.YM
                   , w.NET_KRW
                   , w.EMP_ID
                FROM OWNED w
               WHERE w.RN = 1
          ), MONTHLY AS (
              SELECT
                     a.EMP_ID
                   , a.YM
                   , SUM(a.NET_KRW) AS NET_KRW
                FROM ATTR a
               GROUP BY
                     a.EMP_ID
                   , a.YM
          ), GRID AS (
              SELECT
                     t.EMP_ID
                   , t.YM
                   , t.TARGET_AMT
                   , COALESCE(m.NET_KRW, 0) AS NET_KRW
                   , p.NET_KRW AS PREV_YEAR_KRW
                   , SUM(t.TARGET_AMT) OVER (PARTITION BY t.EMP_ID, SUBSTR(t.YM, 1, 4) ORDER BY t.YM) AS YTD_TARGET
                   , SUM(COALESCE(m.NET_KRW, 0)) OVER (PARTITION BY t.EMP_ID, SUBSTR(t.YM, 1, 4) ORDER BY t.YM) AS YTD_KRW
                FROM SALES_TARGET t
            LEFT JOIN MONTHLY m
              ON t.EMP_ID = m.EMP_ID
                   AND t.YM = m.YM
            LEFT JOIN MONTHLY p
              ON t.EMP_ID = p.EMP_ID
                   AND DATE_FORMAT(STR_TO_DATE(CONCAT(t.YM, '-01'), '%Y-%m-%d') - INTERVAL 1 YEAR, '%Y-%m') = p.YM
               WHERE 1 = 1
          )
          SELECT
                 g.EMP_ID
               , g.YM
               , g.TARGET_AMT
               , ROUND(g.NET_KRW, 0) AS NET_KRW
               , ROUND(100.0 * g.NET_KRW / NULLIF(g.TARGET_AMT, 0), 1) AS ACHIEVE_PCT
               , ROUND(100.0 * g.YTD_KRW / NULLIF(g.YTD_TARGET, 0), 1) AS YTD_ACHIEVE_PCT
               , ROUND(g.PREV_YEAR_KRW, 0) AS PREV_YEAR_KRW
               , ROUND(100.0 * (g.NET_KRW - g.PREV_YEAR_KRW) / NULLIF(ABS(g.PREV_YEAR_KRW), 0), 1) AS YOY_PCT
            FROM GRID g
           WHERE g.YM BETWEEN COALESCE(:fromYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')) AND COALESCE(:toYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m'))
           ORDER BY
                 g.EMP_ID
               , g.YM"""),
      Map.entry("담당자별 기간 달성률 막대 (+ 전체 줄)",
          """
          -- [기준]
          -- 1. 대상 달: 매출일(SALE_DT)의 'YYYY-MM' 이 :fromYm ~ :toYm. 전년 같은 달 실적도 함께 본다.
          -- 2. 반품(SALE_TYPE = 'RETURN')은 음수로 빼서 순매출로 센다.
          -- 3. 원화 = 금액 × 매출일 환율. 그날 환율이 없으면(주말 · 휴일) 그 전 가장 최근 환율. KRW 는 1.
          -- 4. 실적 귀속: 매출일에 그 고객을 맡고 있던 담당자(CUST_OWNER: FROM_DT <= 매출일, TO_DT 가 비었거나 >= 매출일).
          --    담당 기간이 겹치면 나중에 시작한 담당자 한 사람에게만. 담당자가 없으면 EMP_ID 가 빈 미지정 실적.
          -- 5. 달성률 = 순매출 ÷ 목표(SALES_TARGET). 누계는 그해 1월부터 그 달까지 더한 순매출 ÷ 누계 목표.
          WITH SALE_KRW AS (
              SELECT
                     s.SALE_NO
                   , s.CUST_ID
                   , s.SALE_DT
                   , DATE_FORMAT(s.SALE_DT, '%Y-%m') AS YM
                   , CASE WHEN s.SALE_TYPE = 'RETURN' THEN -1 ELSE 1 END * s.AMT
                     * CASE WHEN s.CUR_CD = 'KRW' THEN 1
                            ELSE (SELECT
                                         f.RATE
                                    FROM FX_RATE f
                                   WHERE f.CUR_CD = s.CUR_CD
                                     AND f.RATE_DT = (SELECT
                                                             MAX(g.RATE_DT)
                                                        FROM FX_RATE g
                                                       WHERE g.CUR_CD = s.CUR_CD
                                                         AND g.RATE_DT <= s.SALE_DT))
                       END AS NET_KRW
                FROM SALES s
          ), OWNED AS (
              SELECT
                     k.SALE_NO
                   , k.CUST_ID
                   , k.SALE_DT
                   , k.YM
                   , k.NET_KRW
                   , o.EMP_ID
                   , ROW_NUMBER() OVER (PARTITION BY k.SALE_NO ORDER BY o.FROM_DT DESC) AS RN
                FROM SALE_KRW k
                LEFT JOIN CUST_OWNER o
                  ON o.CUST_ID = k.CUST_ID
                 AND o.FROM_DT <= k.SALE_DT
                 AND (o.TO_DT IS NULL OR o.TO_DT >= k.SALE_DT)
          ), ATTR AS (
              SELECT
                     w.SALE_NO
                   , w.CUST_ID
                   , w.SALE_DT
                   , w.YM
                   , w.NET_KRW
                   , w.EMP_ID
                FROM OWNED w
               WHERE w.RN = 1
          ), MONTHLY AS (
              SELECT
                     a.EMP_ID
                   , a.YM
                   , SUM(a.NET_KRW) AS NET_KRW
                FROM ATTR a
               GROUP BY
                     a.EMP_ID
                   , a.YM
          ), GRID AS (
              SELECT
                     t.EMP_ID
                   , t.YM
                   , t.TARGET_AMT
                   , COALESCE(m.NET_KRW, 0) AS NET_KRW
                   , p.NET_KRW AS PREV_YEAR_KRW
                   , SUM(t.TARGET_AMT) OVER (PARTITION BY t.EMP_ID, SUBSTR(t.YM, 1, 4) ORDER BY t.YM) AS YTD_TARGET
                   , SUM(COALESCE(m.NET_KRW, 0)) OVER (PARTITION BY t.EMP_ID, SUBSTR(t.YM, 1, 4) ORDER BY t.YM) AS YTD_KRW
                FROM SALES_TARGET t
            LEFT JOIN MONTHLY m
              ON t.EMP_ID = m.EMP_ID
                   AND t.YM = m.YM
            LEFT JOIN MONTHLY p
              ON t.EMP_ID = p.EMP_ID
                   AND DATE_FORMAT(STR_TO_DATE(CONCAT(t.YM, '-01'), '%Y-%m-%d') - INTERVAL 1 YEAR, '%Y-%m') = p.YM
               WHERE 1 = 1
          )
          SELECT
                 'ROW' AS ROW_KIND
               , g.EMP_ID
               , SUM(g.TARGET_AMT) AS TARGET_AMT
               , ROUND(SUM(g.NET_KRW), 0) AS NET_KRW
               , ROUND(100.0 * SUM(g.NET_KRW) / NULLIF(SUM(g.TARGET_AMT), 0), 1) AS ACHIEVE_PCT
            FROM GRID g
           WHERE g.YM BETWEEN COALESCE(:fromYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')) AND COALESCE(:toYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m'))
           GROUP BY
                 g.EMP_ID
           UNION ALL
          SELECT
                 'SUM'
               , NULL
               , SUM(g.TARGET_AMT)
               , ROUND(SUM(g.NET_KRW), 0)
               , ROUND(100.0 * SUM(g.NET_KRW) / NULLIF(SUM(g.TARGET_AMT), 0), 1)
            FROM GRID g
           WHERE g.YM BETWEEN COALESCE(:fromYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')) AND COALESCE(:toYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m'))
          HAVING COUNT(*) > 0
           UNION ALL
          SELECT
                 'NO_OWNER'
               , NULL
               , NULL
               , ROUND(SUM(m.NET_KRW), 0)
               , NULL
            FROM MONTHLY m
           WHERE m.EMP_ID IS NULL
             AND m.YM BETWEEN COALESCE(:fromYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')) AND COALESCE(:toYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m'))
          HAVING COUNT(*) > 0
           ORDER BY
                 1 DESC
               , 2"""),
      Map.entry("점검: 고객 담당 기간이 겹치거나 비는 곳",
          """
          -- [기준]
          -- 1. 대상 달: 매출일(SALE_DT)의 'YYYY-MM' 이 :fromYm ~ :toYm. 전년 같은 달 실적도 함께 본다.
          -- 2. 반품(SALE_TYPE = 'RETURN')은 음수로 빼서 순매출로 센다.
          -- 3. 원화 = 금액 × 매출일 환율. 그날 환율이 없으면(주말 · 휴일) 그 전 가장 최근 환율. KRW 는 1.
          -- 4. 실적 귀속: 매출일에 그 고객을 맡고 있던 담당자(CUST_OWNER: FROM_DT <= 매출일, TO_DT 가 비었거나 >= 매출일).
          --    담당 기간이 겹치면 나중에 시작한 담당자 한 사람에게만. 담당자가 없으면 EMP_ID 가 빈 미지정 실적.
          SELECT
                 x.CUST_ID
               , x.EMP_ID
               , x.FROM_DT
               , x.TO_DT
               , x.NEXT_EMP_ID
               , x.NEXT_FROM_DT
               , CASE WHEN x.TO_DT IS NULL OR x.TO_DT >= x.NEXT_FROM_DT THEN '겹침' ELSE '빈 기간' END AS ISSUE
            FROM (SELECT
                         o.CUST_ID
                       , o.EMP_ID
                       , o.FROM_DT
                       , o.TO_DT
                       , LEAD(o.EMP_ID) OVER (PARTITION BY o.CUST_ID ORDER BY o.FROM_DT) AS NEXT_EMP_ID
                       , LEAD(o.FROM_DT) OVER (PARTITION BY o.CUST_ID ORDER BY o.FROM_DT) AS NEXT_FROM_DT
                    FROM CUST_OWNER o) x
           WHERE x.NEXT_FROM_DT IS NOT NULL
             AND (x.TO_DT IS NULL OR x.TO_DT >= x.NEXT_FROM_DT OR DATEDIFF(x.NEXT_FROM_DT, x.TO_DT) > 1)
           ORDER BY
                 x.CUST_ID
               , x.FROM_DT"""),
      Map.entry("작업지시 진행 상세 (완성 · 진행률 · 판정, 팝업)",
          """
          -- [기준]
          -- 1. 대상: 취소(WO_STATUS = 'CANCEL') 아닌 작업지시 중 납기(DUE_DT)가 :fromDt ~ :toDt.
          -- 2. 공정 양품 = 그 공정 실적의 GOOD_QTY 합(재작업으로 살린 수량 포함). 불량은 첫 실적(REWORK_YN = 0)의 NG_QTY 만 센다.
          -- 3. 완성 수량 = 공정 순서(WO_OPER)상 마지막 공정의 양품. 진행률 = 완성 ÷ 계획.
          -- 4. 판정: 완료 = 완성 >= 계획이거나 지시 마감(CLOSED) / 지연 = 완료 아니고 납기 < 기준일(:baseDt) / 진행.
          -- 5. 공정 첫 통과 수율 = 첫 실적 양품 ÷ (첫 실적 양품 + 불량). 직행률 = 실적 있는 공정 수율의 곱(하나라도 0 이면 0).
          WITH OP_SUM AS (
              SELECT
                     w.LINE_CD
                   , w.ITEM_NO
                   , w.WO_NO
                   , o.OPER_SEQ
                   , o.OPER_CD
                   , SUM(r.GOOD_QTY) AS GOOD_QTY
                   , SUM(CASE WHEN r.REWORK_YN = 0 THEN r.GOOD_QTY END) AS FIRST_GOOD_QTY
                   , SUM(CASE WHEN r.REWORK_YN = 0 THEN r.NG_QTY END) AS NG_QTY
                   , MAX(o.OPER_SEQ) OVER (PARTITION BY w.WO_NO) AS LAST_SEQ
                FROM WORK_ORDER w
            JOIN WO_OPER o
              ON o.WO_NO = w.WO_NO
            LEFT JOIN WO_REPORT r
              ON o.WO_NO = r.WO_NO
                   AND o.OPER_SEQ = r.OPER_SEQ
               WHERE w.WO_STATUS <> 'CANCEL'
                 AND w.DUE_DT BETWEEN STR_TO_DATE(:fromDt, '%Y-%m-%d') AND STR_TO_DATE(:toDt, '%Y-%m-%d')
               GROUP BY
                     w.LINE_CD
                   , w.ITEM_NO
                   , w.WO_NO
                   , o.OPER_SEQ
                   , o.OPER_CD
          ), WO_SUM AS (
              SELECT
                     w.LINE_CD
                   , w.ITEM_NO
                   , w.WO_NO
                   , w.PLAN_QTY
                   , w.DUE_DT
                   , w.WO_STATUS
                   , SUM(CASE WHEN s.OPER_SEQ = s.LAST_SEQ THEN COALESCE(s.GOOD_QTY, 0) ELSE 0 END) AS DONE_QTY
                   , MAX(CASE WHEN s.GOOD_QTY IS NOT NULL THEN s.OPER_CD END) AS ANY_OPER_CD
                   , MAX(CASE WHEN s.GOOD_QTY IS NOT NULL THEN s.OPER_SEQ END) AS LAST_REPORTED_SEQ
                FROM WORK_ORDER w
                   , OP_SUM s
               WHERE s.WO_NO = w.WO_NO
               GROUP BY
                     w.LINE_CD
                   , w.ITEM_NO
                   , w.WO_NO
                   , w.PLAN_QTY
                   , w.DUE_DT
                   , w.WO_STATUS
          ), DETAIL AS (
              SELECT
                     x.LINE_CD
                   , x.ITEM_NO
                   , x.WO_NO
                   , x.PLAN_QTY
                   , x.DUE_DT
                   , x.WO_STATUS
                   , x.DONE_QTY
                   , x.LAST_REPORTED_SEQ
                   , ROUND(100.0 * x.DONE_QTY / x.PLAN_QTY, 1) AS PROGRESS_PCT
                   , CASE
                          WHEN x.DONE_QTY >= x.PLAN_QTY OR x.WO_STATUS = 'CLOSED' THEN 'DONE'
                          WHEN x.DUE_DT < STR_TO_DATE(:baseDt, '%Y-%m-%d') THEN 'LATE'
                          ELSE 'IN_PROGRESS'
                     END AS JUDGE
                FROM WO_SUM x
          )
          SELECT
                 x.LINE_CD
               , x.WO_NO
               , x.ITEM_NO
               , x.PLAN_QTY
               , x.DONE_QTY
               , x.PROGRESS_PCT
               , x.LAST_REPORTED_SEQ
               , x.DUE_DT
               , x.WO_STATUS
               , x.JUDGE
            FROM DETAIL x
           WHERE (:lineCd IS NULL OR x.LINE_CD = :lineCd)
             AND (:judge IS NULL OR x.JUDGE = :judge)
           ORDER BY
                 x.LINE_CD
               , x.DUE_DT
               , x.WO_NO"""),
      Map.entry("라인별 지시 요약 (완료 · 지연 · 진행, 계획 대비 완성률, + 합계)",
          """
          -- [기준]
          -- 1. 대상: 취소(WO_STATUS = 'CANCEL') 아닌 작업지시 중 납기(DUE_DT)가 :fromDt ~ :toDt.
          -- 2. 공정 양품 = 그 공정 실적의 GOOD_QTY 합(재작업으로 살린 수량 포함). 불량은 첫 실적(REWORK_YN = 0)의 NG_QTY 만 센다.
          -- 3. 완성 수량 = 공정 순서(WO_OPER)상 마지막 공정의 양품. 진행률 = 완성 ÷ 계획.
          -- 4. 판정: 완료 = 완성 >= 계획이거나 지시 마감(CLOSED) / 지연 = 완료 아니고 납기 < 기준일(:baseDt) / 진행.
          -- 5. 공정 첫 통과 수율 = 첫 실적 양품 ÷ (첫 실적 양품 + 불량). 직행률 = 실적 있는 공정 수율의 곱(하나라도 0 이면 0).
          WITH OP_SUM AS (
              SELECT
                     w.LINE_CD
                   , w.ITEM_NO
                   , w.WO_NO
                   , o.OPER_SEQ
                   , o.OPER_CD
                   , SUM(r.GOOD_QTY) AS GOOD_QTY
                   , SUM(CASE WHEN r.REWORK_YN = 0 THEN r.GOOD_QTY END) AS FIRST_GOOD_QTY
                   , SUM(CASE WHEN r.REWORK_YN = 0 THEN r.NG_QTY END) AS NG_QTY
                   , MAX(o.OPER_SEQ) OVER (PARTITION BY w.WO_NO) AS LAST_SEQ
                FROM WORK_ORDER w
            JOIN WO_OPER o
              ON o.WO_NO = w.WO_NO
            LEFT JOIN WO_REPORT r
              ON o.WO_NO = r.WO_NO
                   AND o.OPER_SEQ = r.OPER_SEQ
               WHERE w.WO_STATUS <> 'CANCEL'
                 AND w.DUE_DT BETWEEN STR_TO_DATE(:fromDt, '%Y-%m-%d') AND STR_TO_DATE(:toDt, '%Y-%m-%d')
               GROUP BY
                     w.LINE_CD
                   , w.ITEM_NO
                   , w.WO_NO
                   , o.OPER_SEQ
                   , o.OPER_CD
          ), WO_SUM AS (
              SELECT
                     w.LINE_CD
                   , w.ITEM_NO
                   , w.WO_NO
                   , w.PLAN_QTY
                   , w.DUE_DT
                   , w.WO_STATUS
                   , SUM(CASE WHEN s.OPER_SEQ = s.LAST_SEQ THEN COALESCE(s.GOOD_QTY, 0) ELSE 0 END) AS DONE_QTY
                   , MAX(CASE WHEN s.GOOD_QTY IS NOT NULL THEN s.OPER_CD END) AS ANY_OPER_CD
                   , MAX(CASE WHEN s.GOOD_QTY IS NOT NULL THEN s.OPER_SEQ END) AS LAST_REPORTED_SEQ
                FROM WORK_ORDER w
                   , OP_SUM s
               WHERE s.WO_NO = w.WO_NO
               GROUP BY
                     w.LINE_CD
                   , w.ITEM_NO
                   , w.WO_NO
                   , w.PLAN_QTY
                   , w.DUE_DT
                   , w.WO_STATUS
          ), DETAIL AS (
              SELECT
                     x.LINE_CD
                   , x.ITEM_NO
                   , x.WO_NO
                   , x.PLAN_QTY
                   , x.DUE_DT
                   , x.WO_STATUS
                   , x.DONE_QTY
                   , x.LAST_REPORTED_SEQ
                   , ROUND(100.0 * x.DONE_QTY / x.PLAN_QTY, 1) AS PROGRESS_PCT
                   , CASE
                          WHEN x.DONE_QTY >= x.PLAN_QTY OR x.WO_STATUS = 'CLOSED' THEN 'DONE'
                          WHEN x.DUE_DT < STR_TO_DATE(:baseDt, '%Y-%m-%d') THEN 'LATE'
                          ELSE 'IN_PROGRESS'
                     END AS JUDGE
                FROM WO_SUM x
          )
          SELECT
                 'ROW' AS ROW_KIND
               , x.LINE_CD
               , COUNT(*) AS WO_CNT
               , SUM(CASE WHEN x.JUDGE = 'DONE' THEN 1 ELSE 0 END) AS DONE_CNT
               , SUM(CASE WHEN x.JUDGE = 'LATE' THEN 1 ELSE 0 END) AS LATE_CNT
               , SUM(CASE WHEN x.JUDGE = 'IN_PROGRESS' THEN 1 ELSE 0 END) AS IN_PROGRESS_CNT
               , SUM(x.PLAN_QTY) AS PLAN_QTY
               , SUM(x.DONE_QTY) AS DONE_QTY
               , ROUND(100.0 * SUM(x.DONE_QTY) / NULLIF(SUM(x.PLAN_QTY), 0), 1) AS DONE_PCT
            FROM DETAIL x
           GROUP BY
                 x.LINE_CD
           UNION ALL
          SELECT
                 'SUM'
               , '합계'
               , COUNT(*) AS WO_CNT
               , SUM(CASE WHEN x.JUDGE = 'DONE' THEN 1 ELSE 0 END) AS DONE_CNT
               , SUM(CASE WHEN x.JUDGE = 'LATE' THEN 1 ELSE 0 END) AS LATE_CNT
               , SUM(CASE WHEN x.JUDGE = 'IN_PROGRESS' THEN 1 ELSE 0 END) AS IN_PROGRESS_CNT
               , SUM(x.PLAN_QTY) AS PLAN_QTY
               , SUM(x.DONE_QTY) AS DONE_QTY
               , ROUND(100.0 * SUM(x.DONE_QTY) / NULLIF(SUM(x.PLAN_QTY), 0), 1) AS DONE_PCT
            FROM DETAIL x
          HAVING COUNT(*) > 0
           ORDER BY
                 1 DESC
               , 2"""),
      Map.entry("라인 · 품목 · 공정별 첫 통과 수율과 직행률",
          """
          -- [기준]
          -- 1. 대상: 취소(WO_STATUS = 'CANCEL') 아닌 작업지시 중 납기(DUE_DT)가 :fromDt ~ :toDt.
          -- 2. 공정 양품 = 그 공정 실적의 GOOD_QTY 합(재작업으로 살린 수량 포함). 불량은 첫 실적(REWORK_YN = 0)의 NG_QTY 만 센다.
          -- 3. 완성 수량 = 공정 순서(WO_OPER)상 마지막 공정의 양품. 진행률 = 완성 ÷ 계획.
          -- 4. 판정: 완료 = 완성 >= 계획이거나 지시 마감(CLOSED) / 지연 = 완료 아니고 납기 < 기준일(:baseDt) / 진행.
          -- 5. 공정 첫 통과 수율 = 첫 실적 양품 ÷ (첫 실적 양품 + 불량). 직행률 = 실적 있는 공정 수율의 곱(하나라도 0 이면 0).
          WITH OP_SUM AS (
              SELECT
                     w.LINE_CD
                   , w.ITEM_NO
                   , w.WO_NO
                   , o.OPER_SEQ
                   , o.OPER_CD
                   , SUM(r.GOOD_QTY) AS GOOD_QTY
                   , SUM(CASE WHEN r.REWORK_YN = 0 THEN r.GOOD_QTY END) AS FIRST_GOOD_QTY
                   , SUM(CASE WHEN r.REWORK_YN = 0 THEN r.NG_QTY END) AS NG_QTY
                   , MAX(o.OPER_SEQ) OVER (PARTITION BY w.WO_NO) AS LAST_SEQ
                FROM WORK_ORDER w
            JOIN WO_OPER o
              ON o.WO_NO = w.WO_NO
            LEFT JOIN WO_REPORT r
              ON o.WO_NO = r.WO_NO
                   AND o.OPER_SEQ = r.OPER_SEQ
               WHERE w.WO_STATUS <> 'CANCEL'
                 AND w.DUE_DT BETWEEN STR_TO_DATE(:fromDt, '%Y-%m-%d') AND STR_TO_DATE(:toDt, '%Y-%m-%d')
               GROUP BY
                     w.LINE_CD
                   , w.ITEM_NO
                   , w.WO_NO
                   , o.OPER_SEQ
                   , o.OPER_CD
          ), WO_SUM AS (
              SELECT
                     w.LINE_CD
                   , w.ITEM_NO
                   , w.WO_NO
                   , w.PLAN_QTY
                   , w.DUE_DT
                   , w.WO_STATUS
                   , SUM(CASE WHEN s.OPER_SEQ = s.LAST_SEQ THEN COALESCE(s.GOOD_QTY, 0) ELSE 0 END) AS DONE_QTY
                   , MAX(CASE WHEN s.GOOD_QTY IS NOT NULL THEN s.OPER_CD END) AS ANY_OPER_CD
                   , MAX(CASE WHEN s.GOOD_QTY IS NOT NULL THEN s.OPER_SEQ END) AS LAST_REPORTED_SEQ
                FROM WORK_ORDER w
                   , OP_SUM s
               WHERE s.WO_NO = w.WO_NO
               GROUP BY
                     w.LINE_CD
                   , w.ITEM_NO
                   , w.WO_NO
                   , w.PLAN_QTY
                   , w.DUE_DT
                   , w.WO_STATUS
          ), DETAIL AS (
              SELECT
                     x.LINE_CD
                   , x.ITEM_NO
                   , x.WO_NO
                   , x.PLAN_QTY
                   , x.DUE_DT
                   , x.WO_STATUS
                   , x.DONE_QTY
                   , x.LAST_REPORTED_SEQ
                   , ROUND(100.0 * x.DONE_QTY / x.PLAN_QTY, 1) AS PROGRESS_PCT
                   , CASE
                          WHEN x.DONE_QTY >= x.PLAN_QTY OR x.WO_STATUS = 'CLOSED' THEN 'DONE'
                          WHEN x.DUE_DT < STR_TO_DATE(:baseDt, '%Y-%m-%d') THEN 'LATE'
                          ELSE 'IN_PROGRESS'
                     END AS JUDGE
                FROM WO_SUM x
          ), OPER_YIELD AS (
              SELECT
                     s.LINE_CD
                   , s.ITEM_NO
                   , s.OPER_SEQ
                   , s.OPER_CD
                   , SUM(s.FIRST_GOOD_QTY) AS FIRST_GOOD_QTY
                   , SUM(s.NG_QTY) AS NG_QTY
                   , 1.0000000000 * SUM(s.FIRST_GOOD_QTY) / NULLIF(SUM(s.FIRST_GOOD_QTY) + SUM(s.NG_QTY), 0) AS YIELD_RATE
                FROM OP_SUM s
               WHERE s.FIRST_GOOD_QTY IS NOT NULL
               GROUP BY
                     s.LINE_CD
                   , s.ITEM_NO
                   , s.OPER_SEQ
                   , s.OPER_CD
          )
          SELECT
                 y.LINE_CD
               , y.ITEM_NO
               , y.OPER_CD
               , y.FIRST_GOOD_QTY
               , y.NG_QTY
               , ROUND(100.0 * y.FIRST_GOOD_QTY / NULLIF(y.FIRST_GOOD_QTY + y.NG_QTY, 0), 2) AS YIELD_PCT
               , ROUND(100.0 * CASE WHEN MIN(y.YIELD_RATE) OVER (PARTITION BY y.LINE_CD, y.ITEM_NO) = 0 THEN 0
                                    ELSE EXP(SUM(LN(CASE WHEN y.YIELD_RATE > 0 THEN y.YIELD_RATE END)) OVER (PARTITION BY y.LINE_CD, y.ITEM_NO))
                               END, 2) AS RTY_PCT
            FROM OPER_YIELD y
           ORDER BY
                 y.LINE_CD
               , y.ITEM_NO
               , y.OPER_SEQ"""),
      Map.entry("점검: 뒤 공정 양품이 앞 공정보다 많은 지시",
          """
          -- [기준]
          -- 1. 대상: 취소(WO_STATUS = 'CANCEL') 아닌 작업지시 중 납기(DUE_DT)가 :fromDt ~ :toDt.
          -- 2. 공정 양품 = 그 공정 실적의 GOOD_QTY 합(재작업으로 살린 수량 포함). 불량은 첫 실적(REWORK_YN = 0)의 NG_QTY 만 센다.
          -- 3. 완성 수량 = 공정 순서(WO_OPER)상 마지막 공정의 양품. 진행률 = 완성 ÷ 계획.
          -- 4. 판정: 완료 = 완성 >= 계획이거나 지시 마감(CLOSED) / 지연 = 완료 아니고 납기 < 기준일(:baseDt) / 진행.
          -- 5. 공정 첫 통과 수율 = 첫 실적 양품 ÷ (첫 실적 양품 + 불량). 직행률 = 실적 있는 공정 수율의 곱(하나라도 0 이면 0).
          WITH OP_SUM AS (
              SELECT
                     w.LINE_CD
                   , w.ITEM_NO
                   , w.WO_NO
                   , o.OPER_SEQ
                   , o.OPER_CD
                   , SUM(r.GOOD_QTY) AS GOOD_QTY
                   , SUM(CASE WHEN r.REWORK_YN = 0 THEN r.GOOD_QTY END) AS FIRST_GOOD_QTY
                   , SUM(CASE WHEN r.REWORK_YN = 0 THEN r.NG_QTY END) AS NG_QTY
                   , MAX(o.OPER_SEQ) OVER (PARTITION BY w.WO_NO) AS LAST_SEQ
                FROM WORK_ORDER w
            JOIN WO_OPER o
              ON o.WO_NO = w.WO_NO
            LEFT JOIN WO_REPORT r
              ON o.WO_NO = r.WO_NO
                   AND o.OPER_SEQ = r.OPER_SEQ
               WHERE w.WO_STATUS <> 'CANCEL'
                 AND w.DUE_DT BETWEEN STR_TO_DATE(:fromDt, '%Y-%m-%d') AND STR_TO_DATE(:toDt, '%Y-%m-%d')
               GROUP BY
                     w.LINE_CD
                   , w.ITEM_NO
                   , w.WO_NO
                   , o.OPER_SEQ
                   , o.OPER_CD
          ), WO_SUM AS (
              SELECT
                     w.LINE_CD
                   , w.ITEM_NO
                   , w.WO_NO
                   , w.PLAN_QTY
                   , w.DUE_DT
                   , w.WO_STATUS
                   , SUM(CASE WHEN s.OPER_SEQ = s.LAST_SEQ THEN COALESCE(s.GOOD_QTY, 0) ELSE 0 END) AS DONE_QTY
                   , MAX(CASE WHEN s.GOOD_QTY IS NOT NULL THEN s.OPER_CD END) AS ANY_OPER_CD
                   , MAX(CASE WHEN s.GOOD_QTY IS NOT NULL THEN s.OPER_SEQ END) AS LAST_REPORTED_SEQ
                FROM WORK_ORDER w
                   , OP_SUM s
               WHERE s.WO_NO = w.WO_NO
               GROUP BY
                     w.LINE_CD
                   , w.ITEM_NO
                   , w.WO_NO
                   , w.PLAN_QTY
                   , w.DUE_DT
                   , w.WO_STATUS
          ), DETAIL AS (
              SELECT
                     x.LINE_CD
                   , x.ITEM_NO
                   , x.WO_NO
                   , x.PLAN_QTY
                   , x.DUE_DT
                   , x.WO_STATUS
                   , x.DONE_QTY
                   , x.LAST_REPORTED_SEQ
                   , ROUND(100.0 * x.DONE_QTY / x.PLAN_QTY, 1) AS PROGRESS_PCT
                   , CASE
                          WHEN x.DONE_QTY >= x.PLAN_QTY OR x.WO_STATUS = 'CLOSED' THEN 'DONE'
                          WHEN x.DUE_DT < STR_TO_DATE(:baseDt, '%Y-%m-%d') THEN 'LATE'
                          ELSE 'IN_PROGRESS'
                     END AS JUDGE
                FROM WO_SUM x
          ), OP_PREV AS (
              SELECT
                     s.LINE_CD
                   , s.WO_NO
                   , s.OPER_SEQ
                   , s.OPER_CD
                   , s.GOOD_QTY
                   , LAG(s.OPER_CD) OVER (PARTITION BY s.WO_NO ORDER BY s.OPER_SEQ) AS PREV_OPER_CD
                   , LAG(s.GOOD_QTY) OVER (PARTITION BY s.WO_NO ORDER BY s.OPER_SEQ) AS PREV_GOOD_QTY
                FROM OP_SUM s
          )
          SELECT
                 p.LINE_CD
               , p.WO_NO
               , p.PREV_OPER_CD
               , p.PREV_GOOD_QTY
               , p.OPER_CD
               , p.GOOD_QTY
               , p.GOOD_QTY - COALESCE(p.PREV_GOOD_QTY, 0) AS OVER_QTY
            FROM OP_PREV p
           WHERE p.PREV_OPER_CD IS NOT NULL
             AND p.GOOD_QTY > COALESCE(p.PREV_GOOD_QTY, 0)
           ORDER BY
                 p.LINE_CD
               , p.WO_NO
               , p.OPER_SEQ"""),
      Map.entry("월말 부서별 재직 인원 (월 × 부서)",
          """
          -- [기준]
          -- 1. 대상 달: :fromYm ~ :toYm(비우면 이번 달). 월말 = 그 달 마지막 날.
          -- 2. 월말 재직 = 입사일(HIRE_DT) <= 월말 이고 퇴사일(RETIRE_DT, 그날부터 재직 아님)이 비었거나 월말보다 뒤.
          -- 3. 월말 부서 = 월말에 유효한 발령(EMP_ASSIGN: FROM_DT <= 월말, TO_DT 가 비었거나 >= 월말). 겹치면 나중에 시작한 발령,
          --    없으면 '미발령'.
          -- 4. 퇴사율 = 그 달 퇴사 ÷ 월초 인원(전월 말 재직). 연 환산 이직률 = 기간 퇴사 합 ÷ 평균 월말 인원 × 12 ÷ 달 수.
          -- 5. 고용 형태 :empType(REG · CONT)를 비우면 전체.
          WITH RECURSIVE MONTHS (M_START) AS (
              SELECT
                     STR_TO_DATE(CONCAT(COALESCE(:fromYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')), '-01'), '%Y-%m-%d')
               UNION ALL
              SELECT
                     (m.M_START + INTERVAL 1 MONTH)
                FROM MONTHS m
               WHERE (m.M_START + INTERVAL 1 MONTH) <= STR_TO_DATE(CONCAT(COALESCE(:toYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')), '-01'), '%Y-%m-%d')
          ), MON AS (
              SELECT
                     m.M_START
                   , ((m.M_START + INTERVAL 1 MONTH) - INTERVAL 1 DAY) AS M_END
                   , (m.M_START - INTERVAL 1 DAY) AS PREV_END
                FROM MONTHS m
          ), EMPS AS (
              SELECT
                     e.EMP_ID
                   , e.HIRE_DT
                   , e.RETIRE_DT
                FROM EMP_MASTER e
               WHERE (:empType IS NULL OR e.EMP_TYPE = :empType)
          ), AT_END AS (
              SELECT
                     m.M_START
                   , e.EMP_ID
                   , COALESCE(a.DEPT_CD, '미발령') AS DEPT_CD
                   , ROW_NUMBER() OVER (PARTITION BY m.M_START, e.EMP_ID ORDER BY a.FROM_DT DESC) AS RN
                FROM MON m
            JOIN EMPS e
              ON e.HIRE_DT <= m.M_END
             AND (e.RETIRE_DT IS NULL OR e.RETIRE_DT > m.M_END)
            LEFT JOIN EMP_ASSIGN a
              ON a.EMP_ID = e.EMP_ID
             AND a.FROM_DT <= m.M_END
             AND (a.TO_DT IS NULL OR a.TO_DT >= m.M_END)
          )
          SELECT
                 DATE_FORMAT(x.M_START, '%Y-%m') AS YM
               , x.DEPT_CD
               , COUNT(*) AS HEAD_CNT
            FROM AT_END x
           WHERE x.RN = 1
           GROUP BY
                 x.M_START
               , x.DEPT_CD
           ORDER BY
                 x.M_START
               , x.DEPT_CD"""),
      Map.entry("월별 입사 · 퇴사 · 퇴사율 (+ 연 환산 이직률)",
          """
          -- [기준]
          -- 1. 대상 달: :fromYm ~ :toYm(비우면 이번 달). 월말 = 그 달 마지막 날.
          -- 2. 월말 재직 = 입사일(HIRE_DT) <= 월말 이고 퇴사일(RETIRE_DT, 그날부터 재직 아님)이 비었거나 월말보다 뒤.
          -- 3. 월말 부서 = 월말에 유효한 발령(EMP_ASSIGN: FROM_DT <= 월말, TO_DT 가 비었거나 >= 월말). 겹치면 나중에 시작한 발령,
          --    없으면 '미발령'.
          -- 4. 퇴사율 = 그 달 퇴사 ÷ 월초 인원(전월 말 재직). 연 환산 이직률 = 기간 퇴사 합 ÷ 평균 월말 인원 × 12 ÷ 달 수.
          -- 5. 고용 형태 :empType(REG · CONT)를 비우면 전체.
          WITH RECURSIVE MONTHS (M_START) AS (
              SELECT
                     STR_TO_DATE(CONCAT(COALESCE(:fromYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')), '-01'), '%Y-%m-%d')
               UNION ALL
              SELECT
                     (m.M_START + INTERVAL 1 MONTH)
                FROM MONTHS m
               WHERE (m.M_START + INTERVAL 1 MONTH) <= STR_TO_DATE(CONCAT(COALESCE(:toYm, DATE_FORMAT(CURRENT_DATE, '%Y-%m')), '-01'), '%Y-%m-%d')
          ), MON AS (
              SELECT
                     m.M_START
                   , ((m.M_START + INTERVAL 1 MONTH) - INTERVAL 1 DAY) AS M_END
                   , (m.M_START - INTERVAL 1 DAY) AS PREV_END
                FROM MONTHS m
          ), EMPS AS (
              SELECT
                     e.EMP_ID
                   , e.HIRE_DT
                   , e.RETIRE_DT
                FROM EMP_MASTER e
               WHERE (:empType IS NULL OR e.EMP_TYPE = :empType)
          ), PER_MON AS (
              SELECT
                     m.M_START
                   , SUM(CASE WHEN e.HIRE_DT <= m.PREV_END AND (e.RETIRE_DT IS NULL OR e.RETIRE_DT > m.PREV_END) THEN 1 ELSE 0 END) AS START_CNT
                   , SUM(CASE WHEN e.HIRE_DT <= m.M_END AND (e.RETIRE_DT IS NULL OR e.RETIRE_DT > m.M_END) THEN 1 ELSE 0 END) AS END_CNT
                   , SUM(CASE WHEN e.HIRE_DT BETWEEN m.M_START AND m.M_END THEN 1 ELSE 0 END) AS HIRE_CNT
                   , SUM(CASE WHEN e.RETIRE_DT BETWEEN m.M_START AND m.M_END THEN 1 ELSE 0 END) AS RETIRE_CNT
                FROM MON m
                   , EMPS e
               GROUP BY
                     m.M_START
          )
          SELECT
                 DATE_FORMAT(p.M_START, '%Y-%m') AS YM
               , p.START_CNT
               , p.HIRE_CNT
               , p.RETIRE_CNT
               , p.END_CNT
               , ROUND(100.0 * p.RETIRE_CNT / NULLIF(p.START_CNT, 0), 2) AS RETIRE_PCT
            FROM PER_MON p
           UNION ALL
          SELECT
                 '연 환산'
               , NULL
               , SUM(p.HIRE_CNT)
               , SUM(p.RETIRE_CNT)
               , NULL
               , ROUND(100.0 * SUM(p.RETIRE_CNT) / NULLIF(AVG(p.END_CNT), 0) * 12 / COUNT(*), 2)
            FROM PER_MON p
           ORDER BY
                 1"""),
      Map.entry("부서별 근속 구간 (기준일 재직자)",
          """
          -- [기준]
          -- 1. 대상: 기준일(:baseDt)에 재직 중인 사람. 근속 = (기준일 − 입사일) ÷ 365 년.
          -- 2. 월말 재직 = 입사일(HIRE_DT) <= 월말 이고 퇴사일(RETIRE_DT, 그날부터 재직 아님)이 비었거나 월말보다 뒤.
          -- 3. 월말 부서 = 월말에 유효한 발령(EMP_ASSIGN: FROM_DT <= 월말, TO_DT 가 비었거나 >= 월말). 겹치면 나중에 시작한 발령,
          --    없으면 '미발령'.
          -- 4. 퇴사율 = 그 달 퇴사 ÷ 월초 인원(전월 말 재직). 연 환산 이직률 = 기간 퇴사 합 ÷ 평균 월말 인원 × 12 ÷ 달 수.
          -- 5. 고용 형태 :empType(REG · CONT)를 비우면 전체.
          WITH CUR_DEPT AS (
              SELECT
                     a.EMP_ID
                   , a.DEPT_CD
                   , ROW_NUMBER() OVER (PARTITION BY a.EMP_ID ORDER BY a.FROM_DT DESC) AS RN
                FROM EMP_ASSIGN a
               WHERE a.FROM_DT <= STR_TO_DATE(:baseDt, '%Y-%m-%d')
                 AND (a.TO_DT IS NULL OR a.TO_DT >= STR_TO_DATE(:baseDt, '%Y-%m-%d'))
          ), CUR AS (
              SELECT
                     COALESCE(c.DEPT_CD, '미발령') AS DEPT_CD
                   , DATEDIFF(STR_TO_DATE(:baseDt, '%Y-%m-%d'), e.HIRE_DT) / 365.0 AS YRS
                FROM EMP_MASTER e
            LEFT JOIN CUR_DEPT c
              ON c.EMP_ID = e.EMP_ID
             AND c.RN = 1
           WHERE e.HIRE_DT <= STR_TO_DATE(:baseDt, '%Y-%m-%d')
                 AND (e.RETIRE_DT IS NULL OR e.RETIRE_DT > STR_TO_DATE(:baseDt, '%Y-%m-%d'))
                 AND (:empType IS NULL OR e.EMP_TYPE = :empType)
          )
          SELECT
                 x.DEPT_CD
               , COUNT(*) AS HEAD_CNT
               , SUM(CASE WHEN x.YRS < 1 THEN 1 ELSE 0 END) AS Y00_01
               , SUM(CASE WHEN x.YRS >= 1 AND x.YRS < 3 THEN 1 ELSE 0 END) AS Y01_03
               , SUM(CASE WHEN x.YRS >= 3 AND x.YRS < 5 THEN 1 ELSE 0 END) AS Y03_05
               , SUM(CASE WHEN x.YRS >= 5 AND x.YRS < 10 THEN 1 ELSE 0 END) AS Y05_10
               , SUM(CASE WHEN x.YRS >= 10 THEN 1 ELSE 0 END) AS Y10_OVER
               , ROUND(AVG(x.YRS), 1) AS AVG_YRS
            FROM CUR x
           GROUP BY
                 x.DEPT_CD
           ORDER BY
                 x.DEPT_CD"""),
      Map.entry("점검: 발령이 겹치거나 빈 재직 기간",
          """
          -- [기준]
          -- 1. 대상 달: :fromYm ~ :toYm(비우면 이번 달). 월말 = 그 달 마지막 날.
          -- 2. 월말 재직 = 입사일(HIRE_DT) <= 월말 이고 퇴사일(RETIRE_DT, 그날부터 재직 아님)이 비었거나 월말보다 뒤.
          -- 3. 월말 부서 = 월말에 유효한 발령(EMP_ASSIGN: FROM_DT <= 월말, TO_DT 가 비었거나 >= 월말). 겹치면 나중에 시작한 발령,
          --    없으면 '미발령'.
          SELECT
                 x.EMP_ID
               , x.DEPT_CD
               , x.FROM_DT
               , x.TO_DT
               , x.NEXT_DEPT_CD
               , x.NEXT_FROM_DT
               , CASE WHEN x.TO_DT IS NULL OR x.TO_DT >= x.NEXT_FROM_DT THEN '겹침' ELSE '빈 기간' END AS ISSUE
            FROM (SELECT
                         a.EMP_ID
                       , a.DEPT_CD
                       , a.FROM_DT
                       , a.TO_DT
                       , LEAD(a.DEPT_CD) OVER (PARTITION BY a.EMP_ID ORDER BY a.FROM_DT) AS NEXT_DEPT_CD
                       , LEAD(a.FROM_DT) OVER (PARTITION BY a.EMP_ID ORDER BY a.FROM_DT) AS NEXT_FROM_DT
                    FROM EMP_ASSIGN a) x
           WHERE x.NEXT_FROM_DT IS NOT NULL
             AND (x.TO_DT IS NULL OR x.TO_DT >= x.NEXT_FROM_DT OR DATEDIFF(x.NEXT_FROM_DT, x.TO_DT) > 1)
           ORDER BY
                 x.EMP_ID
               , x.FROM_DT"""),
      Map.entry("클레임 단계 판정 상세 (팝업)",
          """
          -- [기준]
          -- 1. 대상: 접수 시각(RCV_TS)이 :fromDt ~ :toDt 인 클레임.
          -- 2. 단계 기한 = 접수 시각 + CLAIM_SLA.LIMIT_DAYS(심각도 A · B · C 와 단계 CONTAIN · CAUSE · ACTION · CLOSE 마다, 달력일).
          -- 3. 단계 판정: 기한 안 완료 OK / 기한 넘겨 완료 LATE / 미완료이고 기준일(:baseDt) 끝까지 기한 지남 OVERDUE / 미완료 기한 전 OPEN.
          -- 4. 기한 준수율 = OK ÷ (OK + LATE + OVERDUE). 종결 = CLOSE 단계 완료.
          -- 5. 재발 = 같은 고객 + 품번에서 앞 클레임 종결 뒤 90일 안에 새로 접수된 클레임.
          WITH STEPS AS (
              SELECT
                     c.CLAIM_NO
                   , c.CUST_ID
                   , c.PART_NO
                   , c.SEVERITY
                   , c.RCV_TS
                   , s.STEP_CD
                   , c.RCV_TS + INTERVAL s.LIMIT_DAYS DAY AS DUE_TS
                   , t.DONE_TS
                FROM CLAIM c
            JOIN CLAIM_SLA s
              ON s.SEVERITY = c.SEVERITY
            LEFT JOIN CLAIM_STEP t
              ON c.CLAIM_NO = t.CLAIM_NO
                   AND s.STEP_CD = t.STEP_CD
               WHERE c.RCV_TS >= STR_TO_DATE(:fromDt, '%Y-%m-%d')
                 AND c.RCV_TS < (STR_TO_DATE(:toDt, '%Y-%m-%d') + INTERVAL 1 DAY)
          ), DETAIL AS (
              SELECT
                     x.CLAIM_NO
                   , x.CUST_ID
                   , x.PART_NO
                   , x.SEVERITY
                   , x.RCV_TS
                   , x.STEP_CD
                   , x.DUE_TS
                   , x.DONE_TS
                   , CASE
                          WHEN x.DONE_TS IS NOT NULL AND x.DONE_TS <= x.DUE_TS THEN 'OK'
                          WHEN x.DONE_TS IS NOT NULL THEN 'LATE'
                          WHEN x.DUE_TS < (STR_TO_DATE(:baseDt, '%Y-%m-%d') + INTERVAL 1 DAY) THEN 'OVERDUE'
                          ELSE 'OPEN'
                     END AS JUDGE
                FROM STEPS x
          )
          SELECT
                 x.CLAIM_NO
               , x.SEVERITY
               , x.CUST_ID
               , x.PART_NO
               , x.STEP_CD
               , x.RCV_TS
               , x.DUE_TS
               , x.DONE_TS
               , x.JUDGE
            FROM DETAIL x
           WHERE (:severity IS NULL OR x.SEVERITY = :severity)
             AND (:stepCd IS NULL OR x.STEP_CD = :stepCd)
             AND (:judge IS NULL OR x.JUDGE = :judge)
           ORDER BY
                 x.CLAIM_NO
               , x.DUE_TS"""),
      Map.entry("심각도 × 단계 기한 준수율 가로표 (+ 지금 넘긴 건수)",
          """
          -- [기준]
          -- 1. 대상: 접수 시각(RCV_TS)이 :fromDt ~ :toDt 인 클레임.
          -- 2. 단계 기한 = 접수 시각 + CLAIM_SLA.LIMIT_DAYS(심각도 A · B · C 와 단계 CONTAIN · CAUSE · ACTION · CLOSE 마다, 달력일).
          -- 3. 단계 판정: 기한 안 완료 OK / 기한 넘겨 완료 LATE / 미완료이고 기준일(:baseDt) 끝까지 기한 지남 OVERDUE / 미완료 기한 전 OPEN.
          -- 4. 기한 준수율 = OK ÷ (OK + LATE + OVERDUE). 종결 = CLOSE 단계 완료.
          -- 5. 재발 = 같은 고객 + 품번에서 앞 클레임 종결 뒤 90일 안에 새로 접수된 클레임.
          WITH STEPS AS (
              SELECT
                     c.CLAIM_NO
                   , c.CUST_ID
                   , c.PART_NO
                   , c.SEVERITY
                   , c.RCV_TS
                   , s.STEP_CD
                   , c.RCV_TS + INTERVAL s.LIMIT_DAYS DAY AS DUE_TS
                   , t.DONE_TS
                FROM CLAIM c
            JOIN CLAIM_SLA s
              ON s.SEVERITY = c.SEVERITY
            LEFT JOIN CLAIM_STEP t
              ON c.CLAIM_NO = t.CLAIM_NO
                   AND s.STEP_CD = t.STEP_CD
               WHERE c.RCV_TS >= STR_TO_DATE(:fromDt, '%Y-%m-%d')
                 AND c.RCV_TS < (STR_TO_DATE(:toDt, '%Y-%m-%d') + INTERVAL 1 DAY)
          ), DETAIL AS (
              SELECT
                     x.CLAIM_NO
                   , x.CUST_ID
                   , x.PART_NO
                   , x.SEVERITY
                   , x.RCV_TS
                   , x.STEP_CD
                   , x.DUE_TS
                   , x.DONE_TS
                   , CASE
                          WHEN x.DONE_TS IS NOT NULL AND x.DONE_TS <= x.DUE_TS THEN 'OK'
                          WHEN x.DONE_TS IS NOT NULL THEN 'LATE'
                          WHEN x.DUE_TS < (STR_TO_DATE(:baseDt, '%Y-%m-%d') + INTERVAL 1 DAY) THEN 'OVERDUE'
                          ELSE 'OPEN'
                     END AS JUDGE
                FROM STEPS x
          )
          SELECT
                 x.SEVERITY
               , COUNT(DISTINCT x.CLAIM_NO) AS CLAIM_CNT
               , ROUND(100.0 * SUM(CASE WHEN x.STEP_CD = 'CONTAIN' AND x.JUDGE = 'OK' THEN 1 ELSE 0 END) / NULLIF(SUM(CASE WHEN x.STEP_CD = 'CONTAIN' AND x.JUDGE <> 'OPEN' THEN 1 ELSE 0 END), 0), 1) AS CONTAIN_PCT
               , ROUND(100.0 * SUM(CASE WHEN x.STEP_CD = 'CAUSE' AND x.JUDGE = 'OK' THEN 1 ELSE 0 END) / NULLIF(SUM(CASE WHEN x.STEP_CD = 'CAUSE' AND x.JUDGE <> 'OPEN' THEN 1 ELSE 0 END), 0), 1) AS CAUSE_PCT
               , ROUND(100.0 * SUM(CASE WHEN x.STEP_CD = 'ACTION' AND x.JUDGE = 'OK' THEN 1 ELSE 0 END) / NULLIF(SUM(CASE WHEN x.STEP_CD = 'ACTION' AND x.JUDGE <> 'OPEN' THEN 1 ELSE 0 END), 0), 1) AS ACTION_PCT
               , ROUND(100.0 * SUM(CASE WHEN x.STEP_CD = 'CLOSE' AND x.JUDGE = 'OK' THEN 1 ELSE 0 END) / NULLIF(SUM(CASE WHEN x.STEP_CD = 'CLOSE' AND x.JUDGE <> 'OPEN' THEN 1 ELSE 0 END), 0), 1) AS CLOSE_PCT
               , SUM(CASE WHEN x.JUDGE = 'OVERDUE' THEN 1 ELSE 0 END) AS OVERDUE_STEP_CNT
            FROM DETAIL x
           GROUP BY
                 x.SEVERITY
           ORDER BY
                 x.SEVERITY"""),
      Map.entry("재발 클레임 (같은 고객 · 품번, 종결 뒤 90일 안 재접수)",
          """
          -- [기준]
          -- 1. 대상: 접수 시각(RCV_TS)이 :fromDt ~ :toDt 인 클레임.
          -- 2. 단계 기한 = 접수 시각 + CLAIM_SLA.LIMIT_DAYS(심각도 A · B · C 와 단계 CONTAIN · CAUSE · ACTION · CLOSE 마다, 달력일).
          -- 3. 단계 판정: 기한 안 완료 OK / 기한 넘겨 완료 LATE / 미완료이고 기준일(:baseDt) 끝까지 기한 지남 OVERDUE / 미완료 기한 전 OPEN.
          -- 4. 기한 준수율 = OK ÷ (OK + LATE + OVERDUE). 종결 = CLOSE 단계 완료.
          -- 5. 재발 = 같은 고객 + 품번에서 앞 클레임 종결 뒤 90일 안에 새로 접수된 클레임.
          WITH STEPS AS (
              SELECT
                     c.CLAIM_NO
                   , c.CUST_ID
                   , c.PART_NO
                   , c.SEVERITY
                   , c.RCV_TS
                   , s.STEP_CD
                   , c.RCV_TS + INTERVAL s.LIMIT_DAYS DAY AS DUE_TS
                   , t.DONE_TS
                FROM CLAIM c
            JOIN CLAIM_SLA s
              ON s.SEVERITY = c.SEVERITY
            LEFT JOIN CLAIM_STEP t
              ON c.CLAIM_NO = t.CLAIM_NO
                   AND s.STEP_CD = t.STEP_CD
               WHERE c.RCV_TS >= STR_TO_DATE(:fromDt, '%Y-%m-%d')
                 AND c.RCV_TS < (STR_TO_DATE(:toDt, '%Y-%m-%d') + INTERVAL 1 DAY)
          ), DETAIL AS (
              SELECT
                     x.CLAIM_NO
                   , x.CUST_ID
                   , x.PART_NO
                   , x.SEVERITY
                   , x.RCV_TS
                   , x.STEP_CD
                   , x.DUE_TS
                   , x.DONE_TS
                   , CASE
                          WHEN x.DONE_TS IS NOT NULL AND x.DONE_TS <= x.DUE_TS THEN 'OK'
                          WHEN x.DONE_TS IS NOT NULL THEN 'LATE'
                          WHEN x.DUE_TS < (STR_TO_DATE(:baseDt, '%Y-%m-%d') + INTERVAL 1 DAY) THEN 'OVERDUE'
                          ELSE 'OPEN'
                     END AS JUDGE
                FROM STEPS x
          ), CLOSED AS (
              SELECT
                     x.CLAIM_NO
                   , x.CUST_ID
                   , x.PART_NO
                   , x.RCV_TS
                   , MAX(CASE WHEN x.STEP_CD = 'CLOSE' THEN x.DONE_TS END) AS CLOSE_TS
                FROM DETAIL x
               GROUP BY
                     x.CLAIM_NO
                   , x.CUST_ID
                   , x.PART_NO
                   , x.RCV_TS
          ), SEQ AS (
              SELECT
                     c.CLAIM_NO
                   , c.CUST_ID
                   , c.PART_NO
                   , c.RCV_TS
                   , LAG(c.CLAIM_NO) OVER (PARTITION BY c.CUST_ID, c.PART_NO ORDER BY c.RCV_TS, c.CLAIM_NO) AS PREV_CLAIM_NO
                   , LAG(c.CLOSE_TS) OVER (PARTITION BY c.CUST_ID, c.PART_NO ORDER BY c.RCV_TS, c.CLAIM_NO) AS PREV_CLOSE_TS
                   , LAG(c.RCV_TS) OVER (PARTITION BY c.CUST_ID, c.PART_NO ORDER BY c.RCV_TS, c.CLAIM_NO) AS PREV_RCV_TS
                FROM CLOSED c
          )
          SELECT
                 q.CUST_ID
               , q.PART_NO
               , q.PREV_CLAIM_NO
               , q.PREV_CLOSE_TS
               , q.CLAIM_NO
               , q.RCV_TS
               , CASE WHEN q.PREV_CLOSE_TS IS NULL OR q.PREV_CLOSE_TS > q.RCV_TS THEN '중복 접수' ELSE '재발' END AS KIND
            FROM SEQ q
           WHERE q.PREV_CLAIM_NO IS NOT NULL
             AND (q.PREV_CLOSE_TS IS NULL OR q.PREV_CLOSE_TS > q.RCV_TS OR q.RCV_TS <= q.PREV_CLOSE_TS + INTERVAL 90 DAY)
           ORDER BY
                 q.CUST_ID
               , q.PART_NO
               , q.RCV_TS"""),
      Map.entry("월별 접수 · 종결 · 월말 미결 잔량 (빈 달도 0 으로)",
          """
          -- [기준]
          -- 1. 대상: 접수 시각(RCV_TS)이 :fromDt ~ :toDt 인 클레임.
          -- 2. 단계 기한 = 접수 시각 + CLAIM_SLA.LIMIT_DAYS(심각도 A · B · C 와 단계 CONTAIN · CAUSE · ACTION · CLOSE 마다, 달력일).
          -- 3. 단계 판정: 기한 안 완료 OK / 기한 넘겨 완료 LATE / 미완료이고 기준일(:baseDt) 끝까지 기한 지남 OVERDUE / 미완료 기한 전 OPEN.
          -- 4. 기한 준수율 = OK ÷ (OK + LATE + OVERDUE). 종결 = CLOSE 단계 완료.
          WITH RECURSIVE MONTHS (M_START) AS (
              SELECT
                     (STR_TO_DATE(:fromDt, '%Y-%m-%d') - INTERVAL (DAYOFMONTH(STR_TO_DATE(:fromDt, '%Y-%m-%d')) - 1) DAY)
               UNION ALL
              SELECT
                     (m.M_START + INTERVAL 1 MONTH)
                FROM MONTHS m
               WHERE (m.M_START + INTERVAL 1 MONTH) <= STR_TO_DATE(:toDt, '%Y-%m-%d')
          ), CL AS (
              SELECT
                     c.CLAIM_NO
                   , c.RCV_TS
                   , t.DONE_TS AS CLOSE_TS
                FROM CLAIM c
            LEFT JOIN CLAIM_STEP t
              ON t.CLAIM_NO = c.CLAIM_NO
             AND t.STEP_CD = 'CLOSE'
          )
          SELECT
                 m.M_START
               , SUM(CASE WHEN c.RCV_TS >= m.M_START AND c.RCV_TS < (m.M_START + INTERVAL 1 MONTH) THEN 1 ELSE 0 END) AS RCV_CNT
               , SUM(CASE WHEN c.CLOSE_TS >= m.M_START AND c.CLOSE_TS < (m.M_START + INTERVAL 1 MONTH) THEN 1 ELSE 0 END) AS CLOSE_CNT
               , SUM(CASE WHEN c.RCV_TS < (m.M_START + INTERVAL 1 MONTH) AND (c.CLOSE_TS IS NULL OR c.CLOSE_TS >= (m.M_START + INTERVAL 1 MONTH)) THEN 1 ELSE 0 END) AS BACKLOG_CNT
            FROM MONTHS m
               , CL c
           GROUP BY
                 m.M_START
           ORDER BY
                 m.M_START""")
  );

  private static Examples.Example ex(String group, String title, String description, String oracle, String postgres) {
    return new Examples.Example(group, title, description, oracle, postgres);
  }

  /** Oracle 과 PostgreSQL 글이 같은 예제. */
  private static Examples.Example same(String group, String title, String description, String sql) {
    return new Examples.Example(group, title, description, sql, sql);
  }
}
