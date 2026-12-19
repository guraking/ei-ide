package local.bootservers.cron;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.zone.ZoneOffsetTransition;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * cron 식 하나(IntelliJ 클래스 없음). Spring {@code @Scheduled} 6필드 · Quartz 6~7필드 · Linux crontab 5필드를 읽고,
 * 다음 실행 시각 · 한국어 설명 · 주의할 점 · 다른 형식으로 바꾼 식을 만든다.
 * 다음 실행 시각은 Spring {@code CronExpression.next} · Quartz {@code CronExpression.getNextValidTimeAfter} 와 같아야 한다(CronCheck).
 */
public final class Cron {

    public enum Dialect {
        SPRING("Spring @Scheduled (6필드)"),
        QUARTZ("Quartz (6~7필드)"),
        CRONTAB("Linux crontab (5필드)");

        public final String label;

        Dialect(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /** 틀린 식. field 는 틀린 필드 번호(0부터, 식 전체 문제면 -1). */
    public static final class CronException extends IllegalArgumentException {
        public final int field;

        CronException(int field, String message) {
            super(message);
            this.field = field;
        }
    }

    /** 다른 형식으로 바꾼 결과. text 가 null 이면 못 바꾼다(note 에 까닭). */
    public record Converted(Dialect dialect, String text, String note) {
    }

    private static final String[] SPRING_NAMES = {"초", "분", "시", "일", "월", "요일"};
    private static final String[] QUARTZ_NAMES = {"초", "분", "시", "일", "월", "요일", "연도"};
    private static final String[] CRONTAB_NAMES = {"분", "시", "일", "월", "요일"};
    private static final String[] MONTHS = {"JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC"};
    /** 요일 이름. 번호는 이 순서(0 = 일요일)로 쓰고, 형식마다 입력 번호만 다르다. */
    private static final String[] DAYS = {"SUN", "MON", "TUE", "WED", "THU", "FRI", "SAT"};
    private static final String[] DAYS_KO = {"일", "월", "화", "수", "목", "금", "토"};
    private static final String[] ORDINALS_KO = {"", "첫째", "둘째", "셋째", "넷째", "다섯째"};
    private static final int MIN_YEAR = 1970;
    private static final int MAX_YEAR = 2099;
    /** 그레고리력이 한 바퀴 도는 400년 안에서만 찾는다. 그 안에 없으면 실행되지 않는 식이다. */
    private static final int SEARCH_YEARS = 400;
    private static final int STEP_LIST_LIMIT = 12;
    private static final Map<String, String> MACROS = new LinkedHashMap<>();

    static {
        MACROS.put("@yearly", "0 0 0 1 1 *");
        MACROS.put("@annually", "0 0 0 1 1 *");
        MACROS.put("@monthly", "0 0 0 1 * *");
        MACROS.put("@weekly", "0 0 0 * * 0");
        MACROS.put("@daily", "0 0 0 * * *");
        MACROS.put("@midnight", "0 0 0 * * *");
        MACROS.put("@hourly", "0 0 * * * *");
    }

    private enum DomKind { BITS, LAST, LAST_WEEKDAY, NEAREST_WEEKDAY }

    private enum DowKind { BITS, LAST_OF, NTH }

    public final Dialect dialect;
    /** 매크로를 풀어 쓴 필드 글(형식 순서 그대로, crontab 이면 5개). */
    public final List<String> fields;
    private final long seconds;
    private final long minutes;
    private final long hours;
    private final long days;
    private final long months;
    private final long weekdays;
    private final long[] years;
    private final DomKind domKind;
    private final int domValue;
    private final DowKind dowKind;
    private final int dowDay;
    private final int dowNth;
    private final boolean domAll;
    private final boolean dowAll;
    /** crontab 에서 일 · 요일이 둘 다 * 로 시작하지 않으면 둘 중 하나만 맞아도 실행한다. */
    private final boolean dayOr;

    private Cron(Dialect dialect, List<String> fields, long seconds, long minutes, long hours, long days, long months, long weekdays,
                 long[] years, DomKind domKind, int domValue, DowKind dowKind, int dowDay, int dowNth, boolean domAll, boolean dowAll,
                 boolean dayOr) {
        this.dialect = dialect;
        this.fields = fields;
        this.seconds = seconds;
        this.minutes = minutes;
        this.hours = hours;
        this.days = days;
        this.months = months;
        this.weekdays = weekdays;
        this.years = years;
        this.domKind = domKind;
        this.domValue = domValue;
        this.dowKind = dowKind;
        this.dowDay = dowDay;
        this.dowNth = dowNth;
        this.domAll = domAll;
        this.dowAll = dowAll;
        this.dayOr = dayOr;
    }

    /** 필드 수로 형식을 고른다: 5개면 crontab, 7개면 Quartz, 그 밖에는 current(6필드는 Spring · Quartz 둘 다 될 수 있다). */
    public static Dialect guess(String text, Dialect current) {
        String t = text.strip();
        if (t.startsWith("@")) {
            return current == Dialect.QUARTZ ? Dialect.SPRING : current;
        }
        int count = t.isEmpty() ? 0 : t.split("\\s+").length;
        if (count == 5) {
            return Dialect.CRONTAB;
        }
        if (count == 7) {
            return Dialect.QUARTZ;
        }
        if (count == 6 && current == Dialect.CRONTAB) {
            return Dialect.SPRING;
        }
        return current;
    }

    /** 필드 이름(형식 순서). */
    public static String[] fieldNames(Dialect dialect) {
        return switch (dialect) {
            case SPRING -> SPRING_NAMES;
            case QUARTZ -> QUARTZ_NAMES;
            case CRONTAB -> CRONTAB_NAMES;
        };
    }

    /** 식을 읽는다. 틀리면 CronException(몇 번째 필드가 왜 틀렸는지). */
    public static Cron parse(String text, Dialect dialect) {
        String t = text.strip();
        if (t.isEmpty()) {
            throw new CronException(-1, "cron 식이 비어 있습니다.");
        }
        if (t.startsWith("@")) {
            String macro = t.toLowerCase(Locale.ROOT);
            if (dialect == Dialect.QUARTZ) {
                throw new CronException(-1, "Quartz 는 " + t + " 같은 매크로를 못 씁니다. 필드를 다 적어 주세요.");
            }
            if (macro.equals("@reboot")) {
                throw new CronException(-1, "@reboot 은 서버가 켜질 때 한 번 도는 crontab 전용이라 실행 시각이 없습니다.");
            }
            String expanded = MACROS.get(macro);
            if (expanded == null) {
                throw new CronException(-1, t + " 는 없는 매크로입니다. @yearly · @monthly · @weekly · @daily · @hourly 를 씁니다.");
            }
            t = dialect == Dialect.CRONTAB ? expanded.substring(2) : expanded;
        }
        String[] parts = t.split("\\s+");
        int need = switch (dialect) {
            case SPRING -> 6;
            case QUARTZ -> parts.length == 7 ? 7 : 6;
            case CRONTAB -> 5;
        };
        if (parts.length != need) {
            String hint = switch (dialect) {
                case SPRING -> parts.length == 5
                        ? " Spring 은 맨 앞에 초 필드가 있어 6개입니다(예: 0 " + t + "). crontab 식이면 형식을 crontab 으로 바꾸세요."
                        : " Spring 은 「초 분 시 일 월 요일」 6개입니다.";
                case QUARTZ -> " Quartz 는 「초 분 시 일 월 요일 [연도]」 6~7개입니다.";
                case CRONTAB -> " crontab 은 「분 시 일 월 요일」 5개입니다.";
            };
            throw new CronException(-1, "필드가 " + parts.length + "개입니다." + hint);
        }
        return dialect == Dialect.CRONTAB ? parseCrontab(parts) : parseSixOrSeven(parts, dialect);
    }

    private static Cron parseCrontab(String[] p) {
        long minutes = bits(p[0], 0, 59, null, 0, Dialect.CRONTAB);
        long hours = bits(p[1], 0, 23, null, 1, Dialect.CRONTAB);
        noSpecial(p[2], 2, Dialect.CRONTAB);
        long days = bits(p[2], 1, 31, null, 2, Dialect.CRONTAB);
        long months = bits(p[3], 1, 12, MONTHS, 3, Dialect.CRONTAB);
        noSpecial(p[4], 4, Dialect.CRONTAB);
        long weekdays = sundayFold(bits(p[4], 0, 7, DAYS, 4, Dialect.CRONTAB));
        boolean domStar = p[2].startsWith("*");
        boolean dowStar = p[4].startsWith("*");
        return new Cron(Dialect.CRONTAB, List.of(p), 1L, minutes, hours, days, months, weekdays, null,
                DomKind.BITS, 0, DowKind.BITS, 0, 0, p[2].equals("*"), p[4].equals("*"), !domStar && !dowStar);
    }

    private static Cron parseSixOrSeven(String[] p, Dialect d) {
        long seconds = bits(p[0], 0, 59, null, 0, d);
        long minutes = bits(p[1], 0, 59, null, 1, d);
        long hours = bits(p[2], 0, 23, null, 2, d);
        long months = bits(p[4], 1, 12, MONTHS, 4, d);
        String dom = p[3].toUpperCase(Locale.ROOT);
        String dow = p[5].toUpperCase(Locale.ROOT);
        if (d == Dialect.QUARTZ) {
            boolean domQ = dom.equals("?");
            boolean dowQ = dow.equals("?");
            if (domQ == dowQ) {
                throw new CronException(domQ ? 3 : 5, domQ
                        ? "Quartz 는 일 · 요일 둘 다 ? 일 수 없습니다. 한쪽에 * 나 값을 적으세요."
                        : "Quartz 는 일 · 요일 중 하나를 꼭 ? 로 둡니다(예: 평일이면 「0 0 9 ? * MON-FRI」, 매달 1일이면 「0 0 9 1 * ?」).");
            }
        }
        DomKind domKind = DomKind.BITS;
        int domValue = 0;
        long days = 0;
        if (dom.equals("L")) {
            domKind = DomKind.LAST;
        } else if (dom.startsWith("L-")) {
            domKind = DomKind.LAST;
            domValue = number(dom.substring(2), 3, "일");
            // Spring 6.2 는 L-28 이상에서 같은 시각을 되풀이해 내므로 27 까지만 받는다
            int most = d == Dialect.SPRING ? 27 : 30;
            if (domValue > most) {
                throw new CronException(3, "L-n 의 n 은 0~" + most + " 입니다: " + p[3]);
            }
        } else if (dom.equals("LW")) {
            domKind = DomKind.LAST_WEEKDAY;
        } else if (dom.endsWith("W")) {
            domKind = DomKind.NEAREST_WEEKDAY;
            domValue = number(dom.substring(0, dom.length() - 1), 3, "일");
            if (domValue < 1 || domValue > 31) {
                throw new CronException(3, "nW 의 n 은 1~31 입니다: " + p[3]);
            }
        } else {
            if (dom.contains("L") || dom.contains("W")) {
                throw new CronException(3, "L · W 는 「L」 · 「L-3」 · 「15W」 · 「LW」 처럼 일 필드에 하나만 씁니다: " + p[3]);
            }
            days = bits(dom.equals("?") ? "*" : dom, 1, 31, null, 3, d);
        }
        DowKind dowKind = DowKind.BITS;
        int dowDay = 0;
        int dowNth = 0;
        long weekdays = 0;
        if (dow.contains("#")) {
            String[] nth = dow.split("#", -1);
            if (nth.length != 2) {
                throw new CronException(5, "# 는 「MON#3」(셋째 월요일)처럼 하나만 씁니다: " + p[5]);
            }
            dowKind = DowKind.NTH;
            dowDay = day(nth[0], d);
            dowNth = number(nth[1], 5, "요일");
            if (dowNth < 1 || dowNth > 5) {
                throw new CronException(5, "# 뒤 숫자는 몇째 주인지라 1~5 입니다: " + p[5]);
            }
        } else if (d == Dialect.QUARTZ && dow.equals("L")) {
            weekdays = 1L << 6;
        } else if (dow.endsWith("L")) {
            if (dow.length() == 1) {
                throw new CronException(5, "요일 필드의 L 앞에는 요일이 있어야 합니다(예: FRIL · 5L = 그 달 마지막 금요일): " + p[5]);
            }
            dowKind = DowKind.LAST_OF;
            dowDay = day(dow.substring(0, dow.length() - 1), d);
        } else {
            if (dow.contains("L")) {
                throw new CronException(5, "요일 필드의 L 은 「FRIL」 처럼 끝에 하나만 씁니다: " + p[5]);
            }
            String body = dow.equals("?") ? "*" : dow;
            weekdays = d == Dialect.QUARTZ
                    ? bits(body, 1, 7, DAYS, 5, d) >>> 1
                    : sundayFold(bits(body, 0, 7, SPRING_DAYS, 5, d));
        }
        long[] years = null;
        if (p.length == 7) {
            years = yearBits(p[6]);
        }
        boolean domAll = dom.equals("*") || dom.equals("?");
        boolean dowAll = dow.equals("*") || dow.equals("?");
        return new Cron(d, List.of(p), seconds, minutes, hours, days, months, weekdays, years,
                domKind, domValue, dowKind, dowDay, dowNth, domAll, dowAll, false);
    }

    /** Spring 요일 이름은 MON=1 … SUN=7 로 읽는다(0 도 일요일). */
    private static final String[] SPRING_DAYS = {"", "MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN"};

    private static void noSpecial(String text, int field, Dialect d) {
        String t = text.toUpperCase(Locale.ROOT);
        for (String n : DAYS) {
            t = t.replace(n, "");
        }
        if (t.contains("L") || t.contains("W") || t.contains("#") || t.contains("?")) {
            throw new CronException(field, "crontab 은 L · W · # · ? 를 못 씁니다. Spring · Quartz 형식에서 쓰세요: " + text);
        }
    }

    /** 요일 하나(이름이나 번호)를 0 = 일요일 번호로. */
    private static int day(String text, Dialect d) {
        String t = text.strip().toUpperCase(Locale.ROOT);
        for (int i = 0; i < DAYS.length; i++) {
            if (DAYS[i].equals(t)) {
                return i;
            }
        }
        int n = number(t, 5, "요일");
        if (d == Dialect.QUARTZ) {
            if (n < 1 || n > 7) {
                throw new CronException(5, "Quartz 요일 번호는 1(일)~7(토)입니다: " + text);
            }
            return n - 1;
        }
        if (n < 0 || n > 7) {
            throw new CronException(5, "요일 번호는 0~7 입니다(0 · 7 = 일요일, 1 = 월요일): " + text);
        }
        return n % 7;
    }

    private static long sundayFold(long b) {
        return (b & ~(1L << 7)) | ((b >>> 7) & 1L);
    }

    private static long[] yearBits(String text) {
        long[] years = new long[(MAX_YEAR - MIN_YEAR) / 64 + 1];
        for (String part : text.split(",", -1)) {
            int[] r = range(part, MIN_YEAR, MAX_YEAR, null, 6, Dialect.QUARTZ);
            if (r[0] > r[1]) {
                throw new CronException(6, "연도 범위가 거꾸로입니다: " + part);
            }
            for (int y = r[0]; y <= r[1]; y += r[2]) {
                int i = y - MIN_YEAR;
                years[i / 64] |= 1L << (i % 64);
            }
        }
        return years;
    }

    /** 일반 필드(목록 · 범위 · 걸음)를 비트로. names 가 있으면 이름(0부터 그 번호, 빈 글은 건너뜀)도 받는다. */
    private static long bits(String text, int min, int max, String[] names, int field, Dialect d) {
        if (text.isEmpty()) {
            throw new CronException(field, "필드가 비어 있습니다.");
        }
        long b = 0;
        for (String part : text.split(",", -1)) {
            int[] r = range(part, min, max, names, field, d);
            if (r[0] <= r[1]) {
                for (int v = r[0]; v <= r[1]; v += r[2]) {
                    b |= 1L << v;
                }
            } else {
                // Quartz 는 「FRI-MON」 · 「22-2」 처럼 끝을 넘어 처음으로 돌아가는 범위를 받는다
                int span = max - min + 1;
                for (int i = 0; i <= (r[1] - r[0] + span) % span; i += r[2]) {
                    b |= 1L << (min + (r[0] - min + i) % span);
                }
            }
        }
        return b;
    }

    /** 목록 한 조각을 {시작, 끝, 걸음} 으로. */
    private static int[] range(String part, int min, int max, String[] names, int field, Dialect d) {
        String unit = fieldUnit(field, d);
        if (part.isEmpty()) {
            throw new CronException(field, "쉼표 사이가 비었습니다.");
        }
        String body = part;
        int step = 1;
        int slash = part.indexOf('/');
        boolean stepped = slash >= 0;
        if (stepped) {
            body = part.substring(0, slash);
            step = number(part.substring(slash + 1), field, unit);
            if (step < 1) {
                throw new CronException(field, "/ 뒤 간격은 1 이상이어야 합니다: " + part);
            }
            if (step > max - min + 1 && d != Dialect.SPRING) {
                throw new CronException(field, "/ 뒤 간격 " + step + " 이 " + unit + " 필드 범위(" + min + "~" + max + ")보다 큽니다: " + part);
            }
        }
        boolean springDow = names == SPRING_DAYS;
        if (body.equals("*") || body.equals("?") && d != Dialect.CRONTAB && (field == 3 || field == 5)) {
            // Spring 요일의 * 는 1(MON)~7(SUN)이라 「*/2」 는 월 · 수 · 금 · 일이다
            return new int[]{springDow ? 1 : min, max, step};
        }
        if (body.equals("?")) {
            throw new CronException(field, "? 는 일 · 요일 필드에만 씁니다.");
        }
        int dash = body.indexOf('-', 1);
        int from = value(dash < 0 ? body : body.substring(0, dash), min, max, names, field, unit);
        int to = dash < 0 ? (stepped ? max : from) : value(body.substring(dash + 1), min, max, names, field, unit);
        if (springDow && dash > 0 && from == 7) {
            // Spring 은 7(SUN)로 시작하는 범위를 0 으로 읽는다: 「SUN-SAT」 = 0-6
            from = 0;
        }
        if (from > to && d != Dialect.QUARTZ) {
            throw new CronException(field, "범위가 거꾸로입니다: " + part + " (" + (springDow
                    ? "Spring 요일은 MON=1 … SAT=6 · SUN=7 순서라 「FRI-MON」 은 「FRI-SUN,MON」 으로 씁니다" : "작은 값을 앞에 씁니다") + ")");
        }
        return new int[]{from, to, step};
    }

    private static int value(String text, int min, int max, String[] names, int field, String unit) {
        String t = text.toUpperCase(Locale.ROOT);
        if (names != null) {
            for (int i = 0; i < names.length; i++) {
                if (!names[i].isEmpty() && names[i].equals(t)) {
                    // 월 이름은 1부터, Quartz 요일 이름은 1(SUN)부터
                    return names == MONTHS ? i + 1 : (min == 1 && names == DAYS ? i + 1 : i);
                }
            }
        }
        int v = number(t, field, unit);
        if (v < min || v > max) {
            throw new CronException(field, unit + " 필드는 " + min + "~" + max + " 입니다: " + text);
        }
        return v;
    }

    private static int number(String text, int field, String unit) {
        if (text.isEmpty() || !text.chars().allMatch(Character::isDigit) || text.length() > 4) {
            throw new CronException(field, unit + " 필드에 읽을 수 없는 값이 있습니다: 「" + text + "」");
        }
        return Integer.parseInt(text);
    }

    private static String fieldUnit(int field, Dialect d) {
        String[] names = fieldNames(d);
        return field >= 0 && field < names.length ? names[field] : "";
    }

    // ---------- 다음 실행 시각 ----------

    /** from 뒤(같은 시각은 빼고) 실행 시각 count 개. 28년 안에 없으면 찾은 만큼만. */
    public List<ZonedDateTime> next(ZonedDateTime from, int count) {
        List<ZonedDateTime> out = new ArrayList<>();
        ZoneId zone = from.getZone();
        LocalDate day = from.toLocalDate();
        int lastYear = Math.min(from.getYear() + SEARCH_YEARS, years == null ? Integer.MAX_VALUE : MAX_YEAR);
        ZonedDateTime last = from;
        while (out.size() < count && day.getYear() <= lastYear) {
            if (!bit(months, day.getMonthValue()) || years != null && !yearBit(day.getYear())) {
                day = day.withDayOfMonth(1).plusMonths(1);
                continue;
            }
            if (dayMatches(day)) {
                // 서머타임이 바뀌는 날은 지역 시각 순서와 실제 시각 순서가 달라서 그날 시각을 다 모아 정렬한다
                ZoneOffsetTransition change = zone.getRules().nextTransition(day.atStartOfDay(zone).toInstant().minusSeconds(1));
                boolean shifting = change != null && !change.getInstant().isAfter(day.plusDays(1).atStartOfDay(zone).toInstant());
                int need = count - out.size();
                List<ZonedDateTime> found = new ArrayList<>();
                for (int h = 0; h < 24 && (shifting || found.size() < need); h++) {
                    if (!bit(hours, h)) {
                        continue;
                    }
                    for (int m = 0; m < 60 && (shifting || found.size() < need); m++) {
                        if (!bit(minutes, m)) {
                            continue;
                        }
                        for (int s = 0; s < 60 && (shifting || found.size() < need); s++) {
                            if (!bit(seconds, s)) {
                                continue;
                            }
                            for (ZonedDateTime t : resolve(LocalDateTime.of(day, LocalTime.of(h, m, s)), zone)) {
                                if (t.isAfter(last) && t.toLocalDate().equals(day)) {
                                    found.add(t);
                                }
                            }
                        }
                    }
                }
                found.sort(null);
                for (ZonedDateTime t : found) {
                    if (out.size() < count && t.isAfter(last)) {
                        out.add(t);
                        last = t;
                    }
                }
            }
            day = day.plusDays(1);
        }
        return out;
    }

    /**
     * 그 지역 시각의 실제 시각들(서머타임 DST). 봄에 건너뛰는 1시간 안의 시각: Spring · Quartz 는 건너뛰고, crontab 은 뒤로 밀어 돈다.
     * 가을에 두 번 오는 시각: Spring 은 두 번, Quartz 는 뒤의 것 한 번, crontab 은 앞의 것 한 번 돈다(Spring 6.2 · Quartz 2.3 과 같게).
     */
    private List<ZonedDateTime> resolve(LocalDateTime local, ZoneId zone) {
        if (dialect == Dialect.CRONTAB) {
            return List.of(ZonedDateTime.of(local, zone));
        }
        List<ZoneOffset> offsets = zone.getRules().getValidOffsets(local);
        List<ZonedDateTime> out = new ArrayList<>(offsets.size());
        for (ZoneOffset o : offsets) {
            out.add(ZonedDateTime.ofStrict(local, o, zone));
        }
        out.sort(null);
        if (dialect == Dialect.QUARTZ && out.size() > 1) {
            return List.of(out.get(out.size() - 1));
        }
        return out;
    }

    private boolean dayMatches(LocalDate day) {
        boolean dom = switch (domKind) {
            case BITS -> bit(days, day.getDayOfMonth());
            case LAST -> day.getDayOfMonth() == day.lengthOfMonth() - domValue;
            case LAST_WEEKDAY -> day.equals(weekdayNear(day.withDayOfMonth(day.lengthOfMonth()), false));
            case NEAREST_WEEKDAY -> domValue <= day.lengthOfMonth()
                    && day.equals(weekdayNear(day.withDayOfMonth(domValue), dialect == Dialect.SPRING));
        };
        int dow = day.getDayOfWeek().getValue() % 7;
        boolean week = switch (dowKind) {
            case BITS -> bit(weekdays, dow);
            case LAST_OF -> dow == dowDay && day.plusWeeks(1).getMonthValue() != day.getMonthValue();
            case NTH -> dow == dowDay && (day.getDayOfMonth() - 1) / 7 + 1 == dowNth;
        };
        return dayOr ? dom || week : dom && week;
    }

    /**
     * 그 날에서 가장 가까운 평일(달을 넘지 않는다). Spring 의 nW 는 일요일이면 말일이어도 다음 날(다음 달)로 넘겨
     * 그 달은 건너뛴다(Spring 6.2 CronExpression 과 같게).
     */
    private static LocalDate weekdayNear(LocalDate d, boolean springSunday) {
        DayOfWeek w = d.getDayOfWeek();
        if (w == DayOfWeek.SATURDAY) {
            return d.getDayOfMonth() == 1 ? d.plusDays(2) : d.minusDays(1);
        }
        if (w == DayOfWeek.SUNDAY) {
            return d.getDayOfMonth() == d.lengthOfMonth() && !springSunday ? d.minusDays(2) : d.plusDays(1);
        }
        return d;
    }

    private static boolean bit(long b, int i) {
        return (b >>> i & 1L) != 0;
    }

    private boolean yearBit(int y) {
        int i = y - MIN_YEAR;
        return i >= 0 && i <= MAX_YEAR - MIN_YEAR && (years[i / 64] >>> (i % 64) & 1L) != 0;
    }

    // ---------- 설명 ----------

    /** 한국어 설명. 예: 「월~금요일, 09:00:00」. */
    public String describe() {
        boolean crontab = dialect == Dialect.CRONTAB;
        int off = crontab ? -1 : 0;
        String date = describeDate(fields.get(3 + off), fields.get(4 + off), fields.get(5 + off));
        if (fields.size() == 7 && !fields.get(6).equals("*")) {
            date = describeList(fields.get(6), "년", null) + " " + date;
        }
        String sec = crontab ? null : fields.get(0);
        String min = fields.get(1 + off);
        String hour = fields.get(2 + off);
        return date + ", " + describeTime(sec, min, hour);
    }

    private String describeDate(String dom, String month, String dow) {
        String m = month.equals("*") ? "매월" : describeList(month, "월", MONTHS);
        String dayPart = switch (domKind) {
            case LAST -> domValue == 0 ? "마지막 날" : "마지막 날 " + domValue + "일 전";
            case LAST_WEEKDAY -> "마지막 평일";
            case NEAREST_WEEKDAY -> domValue + "일에서 가장 가까운 평일";
            case BITS -> describeList(dom, "일", null);
        };
        String weekPart = switch (dowKind) {
            case LAST_OF -> "마지막 " + DAYS_KO[dowDay] + "요일";
            case NTH -> ORDINALS_KO[dowNth] + " " + DAYS_KO[dowDay] + "요일";
            case BITS -> weekdays == 0x7F ? "" : describeDays(weekdays);
        };
        boolean domFree = domAll && domKind == DomKind.BITS;
        boolean dowFree = dowAll && dowKind == DowKind.BITS;
        if (domFree && dowFree) {
            return month.equals("*") ? "매일" : m + " 매일";
        }
        if (dowFree) {
            return m + " " + dayPart;
        }
        if (domFree) {
            // 「평일(월~금)」 · 「주말(토 · 일)」 은 앞에 「매주」 를 붙이지 않는다
            String every = dowKind != DowKind.BITS ? "매월 " : weekPart.contains("(") ? "" : "매주 ";
            return month.equals("*") ? every + weekPart : m + " " + weekPart;
        }
        return dayOr ? m + " " + dayPart + " 또는 " + weekPart : m + " " + dayPart + " 중 " + weekPart + "인 날";
    }

    private static String describeDays(long b) {
        if (b == 0b0111110) {
            return "평일(월~금)";
        }
        if (b == 0b1000001) {
            return "주말(토 · 일)";
        }
        List<String> parts = new ArrayList<>();
        int[] order = {1, 2, 3, 4, 5, 6, 0};
        int i = 0;
        while (i < order.length) {
            if (!bit(b, order[i])) {
                i++;
                continue;
            }
            int j = i;
            while (j + 1 < order.length && bit(b, order[j + 1])) {
                j++;
            }
            parts.add(j - i >= 2 ? DAYS_KO[order[i]] + "~" + DAYS_KO[order[j]] : j > i
                    ? DAYS_KO[order[i]] + ", " + DAYS_KO[order[j]] : DAYS_KO[order[i]]);
            i = j + 1;
        }
        return String.join(", ", parts) + "요일";
    }

    private String describeTime(String sec, String min, String hour) {
        boolean single = isNumber(hour) && isNumber(min) && (sec == null || isNumber(sec));
        if (single) {
            String hm = two(hour) + ":" + two(min);
            return sec == null ? hm : hm + ":" + two(sec);
        }
        String h = hour.equals("*") ? "매시" : describeList(hour, "시", null);
        String m = min.equals("*") ? "매분" : describeList(min, "분", null);
        String text = h + " " + m;
        if (sec != null) {
            text += " " + (sec.equals("*") ? "매초" : describeList(sec, "초", null));
        }
        return text;
    }

    /** 필드 글 하나를 「1, 15일」 · 「9~18시」 · 「15분마다(0, 15, 30, 45분)」 처럼. */
    private static String describeList(String text, String unit, String[] names) {
        List<String> parts = new ArrayList<>();
        for (String part : text.split(",")) {
            String p = part.toUpperCase(Locale.ROOT);
            int slash = p.indexOf('/');
            String body = slash < 0 ? p : p.substring(0, slash);
            String step = slash < 0 ? null : p.substring(slash + 1);
            String span;
            if (body.equals("*") || body.equals("?")) {
                span = null;
            } else if (body.indexOf('-', 1) > 0) {
                int dash = body.indexOf('-', 1);
                span = name(body.substring(0, dash), names) + "~" + name(body.substring(dash + 1), names) + unit;
            } else {
                span = name(body, names) + unit + (step != null ? "부터" : "");
            }
            if (step == null) {
                parts.add(span == null ? "매" + unit : span);
            } else {
                String every = (unit.equals("시") ? step + "시간" : unit.equals("월") ? step + "개월" : step + unit) + "마다";
                parts.add(span == null ? every : span + " " + every);
            }
        }
        String joined = String.join(", ", parts);
        // 「1, 15일」 처럼 단위를 끝에 한 번만
        if (parts.size() > 1 && joined.matches("[0-9A-Z, ]+" + unit + "(, [0-9A-Z]+" + unit + ")*")) {
            joined = joined.replace(unit + ",", ",");
        }
        if (text.contains("/")) {
            String values = stepValues(text, unit, names);
            if (values != null) {
                joined += "(" + values + ")";
            }
        }
        return joined;
    }

    private static String stepValues(String text, String unit, String[] names) {
        int min = unit.equals("일") || unit.equals("월") ? 1 : unit.equals("년") ? MIN_YEAR : 0;
        int max = switch (unit) {
            case "시" -> 23;
            case "일" -> 31;
            case "월" -> 12;
            case "년" -> MAX_YEAR;
            default -> 59;
        };
        if (unit.equals("년")) {
            return null;
        }
        long b;
        try {
            b = bits(text, min, max, names, 0, Dialect.QUARTZ);
        } catch (CronException e) {
            return null;
        }
        List<String> values = new ArrayList<>();
        for (int v = min; v <= max; v++) {
            if (bit(b, v)) {
                values.add(String.valueOf(v));
            }
        }
        if (values.size() > STEP_LIST_LIMIT) {
            return null;
        }
        return String.join(", ", values) + unit;
    }

    private static String name(String token, String[] names) {
        if (names == MONTHS) {
            for (int i = 0; i < MONTHS.length; i++) {
                if (MONTHS[i].equals(token)) {
                    return String.valueOf(i + 1);
                }
            }
        }
        return token;
    }

    private static boolean isNumber(String text) {
        return !text.isEmpty() && text.chars().allMatch(Character::isDigit);
    }

    private static String two(String number) {
        return number.length() == 1 ? "0" + number : number;
    }

    // ---------- 주의할 점 ----------

    /** 자주 하는 실수 · 형식 차이를 짚는 안내(없으면 빈 목록). */
    public List<String> warnings() {
        List<String> out = new ArrayList<>();
        boolean crontab = dialect == Dialect.CRONTAB;
        int off = crontab ? -1 : 0;
        if (!crontab && fields.get(0).equals("*")) {
            out.add("초 필드가 * 라 1초마다 실행됩니다. 정각 한 번이면 초에 0 을 씁니다(예: 「0 " + String.join(" ", fields.subList(1, fields.size())) + "」).");
        } else if (fields.get(1 + off).equals("*") && !fields.get(2 + off).equals("*")) {
            out.add("분 필드가 * 라 그 시간 동안 1분마다 실행됩니다. 한 번이면 분에 0 을 씁니다.");
        }
        boolean domSet = !(domAll && domKind == DomKind.BITS);
        boolean dowSet = !(dowAll && dowKind == DowKind.BITS);
        if (dialect == Dialect.SPRING && domSet && dowSet) {
            out.add("Spring 은 일 · 요일이 둘 다 맞는 날만 실행합니다(그리고). 예: 「1 * MON」 은 1일이 월요일인 달만 돕니다. crontab 은 둘 중 하나만 맞아도 돕니다(또는).");
        }
        if (dayOr) {
            out.add("crontab 은 일 · 요일을 둘 다 적으면 둘 중 하나만 맞아도 실행합니다(또는). Spring 은 둘 다 맞아야 돕니다.");
        }
        if (domKind == DomKind.BITS && !domAll) {
            for (int d = 29; d <= 31; d++) {
                if (bit(days, d)) {
                    out.add(d + "일이 없는 달(" + (d == 31 ? "2 · 4 · 6 · 9 · 11월" : d == 30 ? "2월" : "평년 2월")
                            + ")은 건너뜁니다. 매달 말일이면 일 필드에 L 을 씁니다.");
                    break;
                }
            }
        }
        if (domKind == DomKind.NEAREST_WEEKDAY && domValue > 28) {
            out.add(dialect == Dialect.QUARTZ
                    ? domValue + "W 는 " + domValue + "일이 없는 달에서 Quartz 버전마다 결과가 다릅니다(위 목록은 그 달을 건너뛴 것). 말일에서 가장 가까운 평일이면 LW 를 씁니다."
                    : "Spring 은 " + domValue + "W 를 " + domValue + "일이 없는 달에는 건너뜁니다. 말일에서 가장 가까운 평일이면 LW 를 씁니다.");
        }
        if (dialect != Dialect.QUARTZ && years == null && next(ZonedDateTime.now(ZoneId.of("UTC")), 1).isEmpty()) {
            out.add("이 식은 앞으로 실행될 날이 없습니다(예: 2월 30일).");
        }
        return out;
    }

    // ---------- 다른 형식으로 ----------

    /** 이 식을 to 형식으로 바꾼다. 같은 형식이면 필드 그대로. */
    public Converted convert(Dialect to) {
        if (to == dialect) {
            return new Converted(to, String.join(" ", fields), "");
        }
        boolean crontab = dialect == Dialect.CRONTAB;
        int off = crontab ? -1 : 0;
        String sec = crontab ? "0" : plain(fields.get(0), seconds, 0, 59, null);
        String min = plain(fields.get(1 + off), minutes, 0, 59, null);
        String hour = plain(fields.get(2 + off), hours, 0, 23, null);
        String dom = domKind == DomKind.BITS ? plain(fields.get(3 + off), days, 1, 31, null) : fields.get(3 + off);
        String month = plain(fields.get(4 + off), months, 1, 12, MONTHS);
        String dowText = dowNames();
        String note = "";
        if (fields.size() == 7 && !fields.get(6).equals("*")) {
            note = "연도 필드(" + fields.get(6) + ")는 " + to.label + " 에 없어 뺐습니다. ";
        }
        switch (to) {
            case SPRING -> {
                if (dayOr) {
                    return new Converted(to, null, "crontab 의 「일 또는 요일」 은 Spring 식 하나로 못 씁니다. @Scheduled 를 두 줄로 나눕니다: 「0 "
                            + min + " " + hour + " " + dom + " " + month + " *」 와 「0 " + min + " " + hour + " * " + month + " " + dowText + "」.");
                }
                String d = dom.equals("?") && dowAll ? "*" : dom;
                return new Converted(to, String.join(" ", sec, min, hour, d, month, dowAll ? "*" : dowText), note);
            }
            case QUARTZ -> {
                boolean domSet = !(domAll && domKind == DomKind.BITS);
                boolean dowSet = !(dowAll && dowKind == DowKind.BITS);
                if (dayOr || domSet && dowSet) {
                    return new Converted(to, null, "Quartz 는 일 · 요일 중 하나를 ? 로 둬야 해서 둘 다 정한 식은 못 바꿉니다.");
                }
                String d = dowSet ? "?" : dom.equals("?") ? "*" : dom;
                String w = dowSet ? dowText : "?";
                return new Converted(to, String.join(" ", sec, min, hour, d, month, w), note);
            }
            default -> {
                if (!sec.equals("0")) {
                    return new Converted(to, null, "crontab 은 초 필드가 없어 분 단위로만 돕니다. 초가 0 일 때만 바꿀 수 있습니다.");
                }
                if (domKind != DomKind.BITS || dowKind != DowKind.BITS) {
                    return new Converted(to, null, "crontab 은 L · W · # 를 못 씁니다. 스크립트 안에서 날짜를 따로 확인해야 합니다.");
                }
                boolean domSet = !domAll;
                boolean dowSet = !dowAll;
                if (domSet && dowSet) {
                    return new Converted(to, null, "crontab 은 일 · 요일을 둘 다 적으면 「또는」 으로 돌아 Spring · Quartz 의 「그리고」 와 다릅니다.");
                }
                return new Converted(to, String.join(" ", min, hour, dom.equals("?") ? "*" : dom, month, dowSet ? dowText : "*"), note);
            }
        }
    }

    /**
     * 다른 형식에서도 같은 뜻으로 읽히는 필드 글. Quartz 의 끝을 넘는 범위(「22-2」)는 Spring · crontab 이 못 읽어서
     * 값 목록(「0-2,22-23」)으로 다시 쓰고, 나머지는 적은 그대로 둔다.
     */
    private static String plain(String text, long bits, int min, int max, String[] names) {
        try {
            bits(text.equals("?") ? "*" : text, min, max, names, 0, Dialect.CRONTAB);
            return text;
        } catch (CronException e) {
            List<String> parts = new ArrayList<>();
            int i = min;
            while (i <= max) {
                if (!bit(bits, i)) {
                    i++;
                    continue;
                }
                int j = i;
                while (j + 1 <= max && bit(bits, j + 1)) {
                    j++;
                }
                parts.add(j > i ? i + "-" + j : String.valueOf(i));
                i = j + 1;
            }
            return String.join(",", parts);
        }
    }

    /** 요일 필드를 형식과 상관없는 이름으로(번호는 형식마다 뜻이 달라서). */
    private String dowNames() {
        return switch (dowKind) {
            case LAST_OF -> DAYS[dowDay] + "L";
            case NTH -> DAYS[dowDay] + "#" + dowNth;
            case BITS -> {
                if (dowAll) {
                    yield "*";
                }
                List<String> parts = new ArrayList<>();
                int i = 0;
                while (i < 7) {
                    if (!bit(weekdays, i)) {
                        i++;
                        continue;
                    }
                    int j = i;
                    while (j + 1 < 7 && bit(weekdays, j + 1)) {
                        j++;
                    }
                    // SUN 으로 시작하는 범위는 Spring 에서 거꾸로 읽혀서 SUN 은 따로 적는다
                    if (i == 0) {
                        parts.add("SUN");
                        i = 1;
                        if (j == 0) {
                            continue;
                        }
                    }
                    parts.add(j > i ? DAYS[i] + "-" + DAYS[j] : DAYS[i]);
                    i = j + 1;
                }
                yield String.join(",", parts);
            }
        };
    }
}
