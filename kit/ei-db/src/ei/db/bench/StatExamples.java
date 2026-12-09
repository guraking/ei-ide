package ei.db.bench;

import java.util.List;
import java.util.Map;

/**
 * 통계 · 대시보드 예제(Examples.ALL 뒤에 붙는다). 묶음 이름은 모두 「통계 · 」로 시작해 찾기 칸에 「통계」만 쳐도 모인다.
 * 보기 테이블: ORDERS(주문) · CUSTOMER(고객) · ORDER_ITEM(주문 품목) · ORDER_HIST(주문 상태 이력) · EVENT_LOG(화면 이벤트) ·
 * USER_SESSION(접속 시작 · 끝) · PRICE_HIST(단가 이력). 날짜 칼럼(_DT)은 날짜, 시각 칼럼(_TS)은 시각이다.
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
                 m.MM""")
  );

  /** MySQL 8 로 따로 쓴 글(예제 제목 → SQL). MysqlConvert 로 바꿀 수 없는 것(PERCENTILE_CONT · WIDTH_BUCKET · GENERATE_SERIES · CUBE 등)만 둔다. */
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
            FROM SUMS s""")
  );

  private static Examples.Example ex(String group, String title, String description, String oracle, String postgres) {
    return new Examples.Example(group, title, description, oracle, postgres);
  }

  /** Oracle 과 PostgreSQL 글이 같은 예제. */
  private static Examples.Example same(String group, String title, String description, String sql) {
    return new Examples.Example(group, title, description, sql, sql);
  }
}
