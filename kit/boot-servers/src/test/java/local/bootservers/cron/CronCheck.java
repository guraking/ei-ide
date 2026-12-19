package local.bootservers.cron;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Cron 작업대 점검. 기대값은 Spring 6.2 CronExpression · Quartz 2.3 CronExpression 이 낸 값이다
 * (예제 전부 · 경계 식을 타임존 4개 × 기준 시각 4개로 두 라이브러리와 견준 결과를 여기 일부만 옮겨 둠).
 * 예제 전부: 틀린 식 표시와 실제 읽기가 맞고, 다른 형식으로 바꾼 식은 같은 시각에 돌아야 한다.
 */
public final class CronCheck {

    private static final ZoneId UTC = ZoneId.of("UTC");
    private static final int SAME_RUNS = 30;
    private static int failures;

    public static void main(String[] args) throws Exception {
        springTimes();
        quartzAndCrontab();
        errors();
        describe();
        conversions();
        examples();
        find();
        snippets();
        if (failures > 0) {
            throw new AssertionError("CronCheck 실패 " + failures + "건");
        }
        System.out.println("CronCheck 통과");
    }

    private static void springTimes() {
        String[][] cases = {
                {"0 0 9 * * MON-FRI", "Asia/Seoul", "2027-03-01T00:00", "2027-03-01T09:00+09:00,2027-03-02T09:00+09:00,2027-03-03T09:00+09:00,2027-03-04T09:00+09:00"},
                {"0 0 9 LW * *", "Asia/Seoul", "2027-03-01T00:00", "2027-03-31T09:00+09:00,2027-04-30T09:00+09:00,2027-05-31T09:00+09:00,2027-06-30T09:00+09:00"},
                {"0 0 9 * * FRIL", "UTC", "2027-03-01T00:00", "2027-03-26T09:00Z,2027-04-30T09:00Z,2027-05-28T09:00Z,2027-06-25T09:00Z"},
                {"0 0 9 * * MON#3", "UTC", "2027-03-01T00:00", "2027-03-15T09:00Z,2027-04-19T09:00Z,2027-05-17T09:00Z,2027-06-21T09:00Z"},
                {"0 */15 9-18 * * *", "Asia/Seoul", "2027-03-01T00:00", "2027-03-01T09:00+09:00,2027-03-01T09:15+09:00,2027-03-01T09:30+09:00,2027-03-01T09:45+09:00"},
                {"0 0 0 * * SUN-THU", "UTC", "2027-03-01T00:00", "2027-03-02T00:00Z,2027-03-03T00:00Z,2027-03-04T00:00Z,2027-03-07T00:00Z"},
                {"0 0 9 15W * *", "UTC", "2027-03-01T00:00", "2027-03-15T09:00Z,2027-04-15T09:00Z,2027-05-14T09:00Z,2027-06-15T09:00Z"},
                // 서머타임: 봄에 건너뛴 2:30 은 안 돌고, 가을에 두 번 오는 1:30 은 두 번 돈다
                {"0 30 2 * * *", "America/New_York", "2027-03-13T12:00", "2027-03-15T02:30-04:00,2027-03-16T02:30-04:00,2027-03-17T02:30-04:00,2027-03-18T02:30-04:00"},
                {"0 30 1 * * *", "America/New_York", "2027-11-06T12:00", "2027-11-07T01:30-04:00,2027-11-07T01:30-05:00,2027-11-08T01:30-05:00,2027-11-09T01:30-05:00"},
                // 일 · 요일 둘 다 적으면 둘 다 맞는 날만
                {"0 0 9 1 * MON", "UTC", "2027-03-01T00:00", "2027-03-01T09:00Z,2027-11-01T09:00Z,2028-05-01T09:00Z,2029-01-01T09:00Z"},
                // Spring 요일 * 는 1~7 이라 */2 는 월 · 수 · 금 · 일
                {"0 0 0 * * */2", "UTC", "2027-03-01T00:00", "2027-03-03T00:00Z,2027-03-05T00:00Z,2027-03-07T00:00Z,2027-03-08T00:00Z"},
        };
        for (String[] c : cases) {
            same("Spring " + c[0], times(Cron.parse(c[0], Cron.Dialect.SPRING), c[1], c[2], 4), c[3]);
        }
    }

    private static void quartzAndCrontab() {
        // Quartz: 요일 1 = 일요일, 6L = 마지막 금요일, 가을에 두 번 오는 시각은 뒤의 것 한 번
        same("Quartz 2-6", times(Cron.parse("0 0 9 ? * 2-6", Cron.Dialect.QUARTZ), "UTC", "2027-03-05T12:00", 3),
                "2027-03-08T09:00Z,2027-03-09T09:00Z,2027-03-10T09:00Z");
        same("Quartz 6L", times(Cron.parse("0 0 9 ? * 6L", Cron.Dialect.QUARTZ), "UTC", "2027-03-01T00:00", 2), "2027-03-26T09:00Z,2027-04-30T09:00Z");
        same("Quartz 연도", times(Cron.parse("0 0 12 1 1 ? 2027-2028", Cron.Dialect.QUARTZ), "UTC", "2026-01-01T00:00", 5),
                "2027-01-01T12:00Z,2028-01-01T12:00Z");
        same("Quartz 22-2", times(Cron.parse("0 0 22-2 * * ?", Cron.Dialect.QUARTZ), "UTC", "2027-03-01T12:00", 5),
                "2027-03-01T22:00Z,2027-03-01T23:00Z,2027-03-02T00:00Z,2027-03-02T01:00Z,2027-03-02T02:00Z");
        same("Quartz 가을", times(Cron.parse("0 30 2 * * ?", Cron.Dialect.QUARTZ), "Europe/Berlin", "2027-10-31T00:30", 2),
                "2027-10-31T02:30+01:00,2027-11-01T02:30+01:00");
        // crontab: 일 · 요일 둘 다 적으면 「또는」. 2027-03-01 은 월요일
        same("crontab 또는", times(Cron.parse("0 9 1,15 * 5", Cron.Dialect.CRONTAB), "UTC", "2027-03-01T12:00", 4),
                "2027-03-05T09:00Z,2027-03-12T09:00Z,2027-03-15T09:00Z,2027-03-19T09:00Z");
        // 일 필드가 * 로 시작하면(*/10) 「그리고」: 1 · 11 · 21 · 31일 중 월요일
        same("crontab */10 일은 그리고", times(Cron.parse("0 9 */10 * 1", Cron.Dialect.CRONTAB), "UTC", "2027-03-01T12:00", 2),
                "2027-05-31T09:00Z,2027-06-21T09:00Z");
        same("crontab @daily", times(Cron.parse("@daily", Cron.Dialect.CRONTAB), "UTC", "2027-03-01T12:00", 1), "2027-03-02T00:00Z");
        check("안 도는 식", Cron.parse("0 0 0 30 2 *", Cron.Dialect.SPRING).next(ZonedDateTime.now(UTC), 3).isEmpty());
    }

    private static void errors() {
        String[][] bad = {
                {"SPRING", "0 9 * * *", "-1"}, {"SPRING", "0 0 24 * * *", "2"}, {"SPRING", "0 60 * * * *", "1"}, {"SPRING", "0 0 9 0 * *", "3"},
                {"SPRING", "0 0 9 * 13 *", "4"}, {"SPRING", "0 0 9 * * FRI-MON", "5"}, {"SPRING", "0 0 9 * * MON#6", "5"},
                {"SPRING", "0 0 9 L-28 * *", "3"}, {"SPRING", "0 0 9 * * L", "5"}, {"SPRING", "", "-1"}, {"SPRING", "@reboot", "-1"},
                {"SPRING", "0 */0 * * * *", "1"}, {"SPRING", "0 0 9 ? * ? ?", "-1"}, {"SPRING", "? 0 9 * * *", "0"},
                {"QUARTZ", "0 0 9 * * *", "5"}, {"QUARTZ", "0 0 9 ? * ?", "3"}, {"QUARTZ", "0 0 9 ? * 0", "5"}, {"QUARTZ", "@daily", "-1"},
                {"QUARTZ", "0 0 9 1 * ? 1969", "6"}, {"CRONTAB", "0 0 L * *", "2"}, {"CRONTAB", "0 0 * * MON#1", "4"},
                {"CRONTAB", "0 0 1 * * *", "-1"}, {"CRONTAB", "0 0 5-1 * *", "2"},
        };
        for (String[] b : bad) {
            try {
                Cron.parse(b[1], Cron.Dialect.valueOf(b[0]));
                fail("틀린 식인데 읽힘: " + b[0] + " " + b[1]);
            } catch (Cron.CronException e) {
                check("필드 번호 " + b[1] + " → " + e.field + " " + e.getMessage(), e.field == Integer.parseInt(b[2]));
            }
        }
        // 이름 · 대소문자 · 거꾸로 범위 허용 경우
        for (String ok : new String[]{"0 0 9 * * mon-fri", "0 0 9 * jan-mar *", "0 0 9 * * SAT-SUN", "0 0 9 * * 7-1", "0 0 9 ? * ?", "1-10/3 0 0 * * *"}) {
            Cron.parse(ok, Cron.Dialect.SPRING);
        }
        Cron.parse("0 0 9 ? * FRI-MON", Cron.Dialect.QUARTZ);
        Cron.parse("0 9 * jul *", Cron.Dialect.CRONTAB);
        Cron.parse("0 9 * * wed", Cron.Dialect.CRONTAB);
    }

    private static void describe() {
        String[][] cases = {
                {"SPRING", "0 0 9 * * MON-FRI", "평일(월~금), 09:00:00"},
                {"SPRING", "0 */15 9-18 * * *", "매일, 9~18시 15분마다(0, 15, 30, 45분) 0초"},
                {"SPRING", "0 0 9 L * *", "매월 마지막 날, 09:00:00"},
                {"SPRING", "0 0 9 LW * *", "매월 마지막 평일, 09:00:00"},
                {"SPRING", "0 0 9 * * MON#3", "매월 셋째 월요일, 09:00:00"},
                {"SPRING", "0 0 9 * * FRIL", "매월 마지막 금요일, 09:00:00"},
                {"SPRING", "0 0 9 1,15 * *", "매월 1, 15일, 09:00:00"},
                {"SPRING", "0 0 9 1 1,4,7,10 *", "1, 4, 7, 10월 1일, 09:00:00"},
                {"SPRING", "0 0 10 * * SAT,SUN", "주말(토 · 일), 10:00:00"},
                {"SPRING", "0 0 9 1 * MON", "매월 1일 중 월요일인 날, 09:00:00"},
                {"CRONTAB", "0 9 1 * 1", "매월 1일 또는 월요일, 09:00"},
                {"QUARTZ", "0 0 12 1 1 ? 2027", "2027년 1월 1일, 12:00:00"},
                {"SPRING", "@hourly", "매일, 매시 0분 0초"},
        };
        for (String[] c : cases) {
            String got = Cron.parse(c[1], Cron.Dialect.valueOf(c[0])).describe();
            check("설명 " + c[1] + " → " + got, got.equals(c[2]));
        }
        check("초 * 주의", !Cron.parse("* 0 9 * * *", Cron.Dialect.SPRING).warnings().isEmpty());
        check("31일 주의", !Cron.parse("0 0 9 31 * *", Cron.Dialect.SPRING).warnings().isEmpty());
        check("그리고 주의", !Cron.parse("0 0 9 1 * MON", Cron.Dialect.SPRING).warnings().isEmpty());
        check("또는 주의", !Cron.parse("0 9 1 * 1", Cron.Dialect.CRONTAB).warnings().isEmpty());
        check("안 도는 식 주의", !Cron.parse("0 0 9 30 2 *", Cron.Dialect.SPRING).warnings().isEmpty());
        check("보통 식은 주의 없음", Cron.parse("0 0 9 * * MON-FRI", Cron.Dialect.SPRING).warnings().isEmpty());
    }

    private static void conversions() {
        String[][] cases = {
                {"SPRING", "0 0 9 * * MON-FRI", "QUARTZ", "0 0 9 ? * MON-FRI"},
                {"SPRING", "0 0 9 * * MON-FRI", "CRONTAB", "0 9 * * MON-FRI"},
                {"SPRING", "0 0 9 1 * *", "QUARTZ", "0 0 9 1 * ?"},
                {"SPRING", "0 0 9 * * SUN-THU", "QUARTZ", "0 0 9 ? * SUN,MON-THU"},
                {"QUARTZ", "0 0 9 ? * 2-6", "SPRING", "0 0 9 ? * MON-FRI"},
                {"QUARTZ", "0 0 9 ? * 6L", "SPRING", "0 0 9 ? * FRIL"},
                {"QUARTZ", "0 0 9 ? * L", "SPRING", "0 0 9 ? * SAT"},
                {"QUARTZ", "0 0 9 L * ?", "SPRING", "0 0 9 L * *"},
                {"CRONTAB", "*/5 * * * *", "SPRING", "0 */5 * * * *"},
                {"CRONTAB", "0 9 * * 1-5", "QUARTZ", "0 0 9 ? * MON-FRI"},
                {"QUARTZ", "0 0 22-2 * * ?", "SPRING", "0 0 0-2,22-23 * * *"},
                {"QUARTZ", "0 0 9 ? * FRI-MON", "CRONTAB", "0 9 * * SUN,MON,FRI-SAT"},
        };
        for (String[] c : cases) {
            Cron.Converted got = Cron.parse(c[1], Cron.Dialect.valueOf(c[0])).convert(Cron.Dialect.valueOf(c[2]));
            check("바꾸기 " + c[1] + " → " + got.text(), c[3].equals(got.text()));
        }
        check("crontab 또는 → Spring 못 바꿈", Cron.parse("0 9 1 * 1", Cron.Dialect.CRONTAB).convert(Cron.Dialect.SPRING).text() == null);
        check("초 30 → crontab 못 바꿈", Cron.parse("30 0 9 * * *", Cron.Dialect.SPRING).convert(Cron.Dialect.CRONTAB).text() == null);
        check("L → crontab 못 바꿈", Cron.parse("0 0 9 L * *", Cron.Dialect.SPRING).convert(Cron.Dialect.CRONTAB).text() == null);
        check("일 · 요일 둘 다 → Quartz 못 바꿈", Cron.parse("0 0 9 1 * MON", Cron.Dialect.SPRING).convert(Cron.Dialect.QUARTZ).text() == null);
        Cron.Converted year = Cron.parse("0 0 12 1 1 ? 2027", Cron.Dialect.QUARTZ).convert(Cron.Dialect.SPRING);
        check("연도는 빼고 메모", year.text() != null && year.note().contains("2027"));
    }

    /** 예제 파일 전부: 표시대로 읽히거나 틀리고, 바꾼 식은 같은 시각에 돈다. */
    private static void examples() throws Exception {
        List<CronExamples.Example> all = CronExamples.load();
        check("예제 200개 이상: " + all.size(), all.size() >= 200);
        ZonedDateTime from = LocalDateTime.of(2027, 1, 1, 0, 0).atZone(UTC);
        int converted = 0;
        for (CronExamples.Example e : all) {
            Cron c;
            try {
                c = Cron.parse(e.cron(), e.dialect());
            } catch (Cron.CronException x) {
                check("틀린 식 표시 없이 틀림: " + e.cron() + " " + x.getMessage(), e.wrong());
                continue;
            }
            check("틀린 식 표시인데 읽힘: " + e.cron(), !e.wrong());
            c.describe();
            c.warnings();
            List<ZonedDateTime> runs = c.next(from, SAME_RUNS);
            for (Cron.Dialect d : Cron.Dialect.values()) {
                Cron.Converted to = c.convert(d);
                if (to.text() == null || d == e.dialect()) {
                    continue;
                }
                converted++;
                List<ZonedDateTime> other = Cron.parse(to.text(), d).next(from, SAME_RUNS);
                check("바꾼 식 시각이 다름: " + e.cron() + " → " + d + " " + to.text(), runs.equals(other) || !to.note().isEmpty());
            }
        }
        check("바꾼 식 수: " + converted, converted > all.size());
    }

    private static void find() {
        String java = """
                @Component
                public class Jobs {
                    @Scheduled(cron = "0 0 9 * * MON-FRI", zone = "Asia/Seoul")
                    public void morning() {
                    }

                    @Scheduled(
                            zone = "UTC",
                            cron = "0 */5 * * * *")
                    public void poll() {
                    }

                    @Scheduled(fixedDelay = 5000)
                    public void delay() {
                    }
                }
                """;
        CronCode.Found f = CronCode.find(java, java.indexOf("morning"));
        check("메서드 줄에서 찾기", f != null && f.cron().equals("0 0 9 * * MON-FRI") && f.zone().equals("Asia/Seoul")
                && java.substring(f.start(), f.end()).equals(f.cron()));
        f = CronCode.find(java, java.indexOf("@Scheduled(cron"));
        check("@Scheduled 줄에서 찾기", f != null && f.cron().equals("0 0 9 * * MON-FRI"));
        f = CronCode.find(java, java.indexOf("zone = \"UTC\""));
        check("여러 줄 @Scheduled", f != null && f.cron().equals("0 */5 * * * *") && f.zone().equals("UTC"));
        f = CronCode.find(java, java.indexOf("poll"));
        check("여러 줄 @Scheduled 메서드 줄", f != null && f.cron().equals("0 */5 * * * *"));
        check("cron 없는 @Scheduled", CronCode.find(java, java.indexOf("delay()")) == null);
        check("class 줄", CronCode.find(java, java.indexOf("public class")) == null);
        String yml = "batch:\n  daily:\n    cron: \"0 0 1 * * *\"   # 새벽 1시\n    zone: Asia/Seoul\n";
        f = CronCode.find(yml, yml.indexOf("cron"));
        check("yml 줄", f != null && f.cron().equals("0 0 1 * * *") && yml.substring(f.start(), f.end()).equals(f.cron()));
        String props = "batch.daily.cron=0 0/10 * * * *\n";
        f = CronCode.find(props, 3);
        check("properties 줄", f != null && f.cron().equals("0 0/10 * * * *"));
        check("cron 아닌 줄", CronCode.find("server.port=8080\n", 2) == null);
        check("cron 이름이지만 식 아닌 값", CronCode.find("batch.cron.enabled=true\n", 2) == null);
        f = CronCode.find("  cron: \"-\"\n", 3);
        check("끄기 값", f != null && f.cron().equals("-"));
        check("빈 글", CronCode.find("", 0) == null);
    }

    private static void snippets() {
        List<CronCode.Snippet> s = CronCode.snippets("0 0 9 * * MON-FRI", "0 9 * * MON-FRI", "0 0 9 ? * MON-FRI", "Asia/Seoul");
        List<String> titles = new ArrayList<>();
        for (CronCode.Snippet x : s) {
            titles.add(x.title());
            check("코드에 식 없음: " + x.title(), x.code().contains("0 0 9") || x.code().contains("0 9 *") || !x.title().contains("cron"));
        }
        check("코드 12가지 이상: " + titles, s.size() >= 12);
        List<CronCode.Snippet> none = CronCode.snippets(null, null, null, "UTC");
        check("못 바꾼 식도 fixedDelay 는 나옴", none.size() >= 4 && none.get(0).title().contains("못 바꾼"));
    }

    private static String times(Cron c, String zone, String from, int count) {
        List<String> out = new ArrayList<>();
        for (ZonedDateTime t : c.next(LocalDateTime.parse(from).atZone(ZoneId.of(zone)), count)) {
            out.add(t.toOffsetDateTime().toString());
        }
        return String.join(",", out);
    }

    private static void same(String name, String got, String want) {
        check(name + "\n  얻음 " + got + "\n  기대 " + want, got.equals(want));
    }

    private static void check(String name, boolean ok) {
        if (!ok) {
            fail(name);
        }
    }

    private static void fail(String message) {
        failures++;
        System.out.println("실패: " + message);
    }
}
