package local.bootservers.cron;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Cron 작업대 「코드」 탭에 보일 붙여 쓸 코드와, 에디터의 {@code @Scheduled} 에서 cron 식을 찾는 일(IntelliJ 클래스 없음).
 * 클래스 · 메서드 · 프로퍼티 이름은 예로 둔 것이라 쓰는 사람이 바꾼다.
 */
public final class CronCode {

    /** 코드 한 벌. language 는 에디터 색칠용 확장자(java · yml · properties · sh). */
    public record Snippet(String title, String language, String code) {
        @Override
        public String toString() {
            return title;
        }
    }

    /** 에디터에서 찾은 @Scheduled 의 cron 값. start · end 는 따옴표 안 글의 위치(문서 기준). zone 은 없으면 빈 글. */
    public record Found(String cron, int start, int end, String zone) {
    }

    private static final String DEFAULT_ZONE = "Asia/Seoul";
    private static final Pattern SCHEDULED = Pattern.compile("@(?:org\\.springframework\\.scheduling\\.annotation\\.)?Scheduled\\b");
    private static final Pattern CRON = Pattern.compile("\\bcron\\s*=\\s*\"((?:[^\"\\\\]|\\\\.)*)\"");
    private static final Pattern ZONE = Pattern.compile("\\bzone\\s*=\\s*\"([^\"]*)\"");
    /** application.yml · properties 한 줄의 cron 값(「cron: 0 0 9 * * *」 · 「batch.cron=0 0 9 * * *」). */
    private static final Pattern PROPERTY = Pattern.compile("^\\s*[\\w.\\-]*cron[\\w.\\-]*\\s*[:=]\\s*[\"']?([^\"'#\\r\\n]+?)[\"']?\\s*(?:#.*)?$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern CRON_VALUE = Pattern.compile("\\S+(\\s+\\S+){4,6}|@\\w+|-");

    private CronCode() {
    }

    /**
     * 지금 식으로 만든 코드들. cron 은 Spring 6필드 식(못 바꾸면 null 이라 cron 이 드는 코드는 빼고 그 까닭 메모를 앞에 둔다),
     * crontab 은 crontab 5필드 식(못 바꾸면 null), quartz 는 Quartz 식(못 바꾸면 null), zone 은 타임존 ID.
     */
    public static List<Snippet> snippets(String cron, String crontab, String quartz, String zone) {
        String z = zone == null || zone.isBlank() ? DEFAULT_ZONE : zone;
        List<Snippet> out = new ArrayList<>();
        if (cron != null) {
            out.add(new Snippet("@Scheduled cron + zone", "java", """
                    import org.springframework.scheduling.annotation.Scheduled;
                    import org.springframework.stereotype.Component;

                    @Component
                    public class DailyJob {

                        // %s
                        @Scheduled(cron = "%s", zone = "%s")
                        public void run() {
                            // 할 일
                        }
                    }
                    """.formatted(Cron.parse(cron, Cron.Dialect.SPRING).describe(), cron, z)));
            out.add(new Snippet("@Scheduled cron 을 프로퍼티로 빼기 (Java)", "java", """
                    // 서버마다 · 프로필마다 다른 시각을 쓰려면 cron 을 application.yml 로 뺀다.
                    // 「:」 뒤는 프로퍼티가 없을 때 쓰는 기본값이다.
                    @Scheduled(cron = "${batch.daily.cron:%s}", zone = "${batch.daily.zone:%s}")
                    public void run() {
                        // 할 일
                    }
                    """.formatted(cron, z)));
            out.add(new Snippet("application.yml (프로퍼티 값 · 프로필별 끄기)", "yml", """
                    batch:
                      daily:
                        cron: "%s"
                        zone: %s

                    ---
                    # 로컬에서는 끈다. "-" 는 Spring 의 「실행 안 함」 값이다(CRON_DISABLED).
                    spring:
                      config:
                        activate:
                          on-profile: local
                    batch:
                      daily:
                        cron: "-"
                    """.formatted(cron, z)));
            out.add(new Snippet("application.properties", "properties", """
                    batch.daily.cron=%s
                    batch.daily.zone=%s
                    # 끄기: batch.daily.cron=-
                    """.formatted(cron, z)));
            out.add(new Snippet("@Scheduled 두 개 겹쳐 쓰기 (시각이 둘일 때)", "java", """
                    // 식 하나로 못 쓰는 시각(예: 평일 9시와 주말 10시)은 @Scheduled 를 두 번 단다.
                    @Scheduled(cron = "%s", zone = "%s")
                    @Scheduled(cron = "0 0 10 * * SAT,SUN", zone = "%s")
                    public void run() {
                        // 할 일
                    }
                    """.formatted(cron, z, z)));
            out.add(new Snippet("다음 실행 시각 코드로 보기 (CronExpression)", "java", """
                    import org.springframework.scheduling.support.CronExpression;

                    import java.time.ZoneId;
                    import java.time.ZonedDateTime;

                    CronExpression cron = CronExpression.parse("%s");
                    ZonedDateTime next = ZonedDateTime.now(ZoneId.of("%s"));
                    for (int i = 0; i < 10; i++) {
                        next = cron.next(next);
                        if (next == null) {
                            break;
                        }
                        System.out.println(next);
                    }
                    """.formatted(cron, z)));
            out.add(new Snippet("DB 에서 읽은 cron 으로 돌리기 (SchedulingConfigurer)", "java", """
                    import org.springframework.context.annotation.Configuration;
                    import org.springframework.scheduling.annotation.SchedulingConfigurer;
                    import org.springframework.scheduling.config.ScheduledTaskRegistrar;
                    import org.springframework.scheduling.support.CronTrigger;

                    import java.time.ZoneId;

                    @Configuration
                    public class DynamicScheduleConfig implements SchedulingConfigurer {

                        private final JobSettingService jobSettingService;

                        public DynamicScheduleConfig(JobSettingService jobSettingService) {
                            this.jobSettingService = jobSettingService;
                        }

                        // 매번 다음 실행 시각을 구할 때 cron 을 다시 읽으므로, 값을 바꾸면 다음 회차부터 바뀐다.
                        @Override
                        public void configureTasks(ScheduledTaskRegistrar registrar) {
                            registrar.addTriggerTask(
                                    () -> jobSettingService.runDailyJob(),
                                    context -> {
                                        String cron = jobSettingService.findCron("DAILY_JOB");
                                        if (cron == null || cron.isBlank()) {
                                            cron = "%s";
                                        }
                                        return new CronTrigger(cron, ZoneId.of("%s")).nextExecution(context);
                                    });
                        }
                    }
                    """.formatted(cron, z)));
        } else {
            out.add(new Snippet("Spring 으로 못 바꾼 식", "java", "// 이 식은 Spring 6필드로 바꿀 수 없어 @Scheduled 코드를 만들지 않았습니다. 「다른 형식」 탭의 까닭을 보세요.\n"));
        }
        out.add(new Snippet("fixedDelay · fixedRate · initialDelay", "java", """
                import org.springframework.scheduling.annotation.Scheduled;

                import java.util.concurrent.TimeUnit;

                // 앞 실행이 끝나고 5초 뒤 다시(처리 시간이 들쭉날쭉한 큐 처리에 맞다)
                @Scheduled(fixedDelay = 5000)
                public void pollQueue() {
                }

                // 시작 시각 기준 1분마다(앞 실행이 길어지면 끝나자마자 바로 다음이 돈다)
                @Scheduled(fixedRate = 1, timeUnit = TimeUnit.MINUTES)
                public void collectMetrics() {
                }

                // 서버가 뜨고 30초 기다린 뒤 시작해서 10분마다
                @Scheduled(initialDelay = 30, fixedDelay = 600, timeUnit = TimeUnit.SECONDS)
                public void refreshCache() {
                }

                // 값을 프로퍼티로(문자열 속성은 ${...} 를 받는다). 기본 단위는 밀리초
                @Scheduled(fixedDelayString = "${batch.queue.delay-ms:5000}")
                public void pollQueueByProperty() {
                }

                // 서버가 뜰 때 한 번만(Spring 6.1 이상)
                @Scheduled(initialDelay = 10, timeUnit = TimeUnit.SECONDS)
                public void runOnceAfterStart() {
                }
                """));
        out.add(new Snippet("@EnableScheduling 설정 + 스레드 풀", "java", """
                import org.springframework.context.annotation.Configuration;
                import org.springframework.scheduling.annotation.EnableScheduling;

                // @Scheduled 가 돌려면 설정 클래스 하나에 @EnableScheduling 이 있어야 한다.
                @Configuration
                @EnableScheduling
                public class SchedulingConfig {
                }

                // 기본 스레드는 1개라 작업 하나가 오래 걸리면 다른 @Scheduled 가 밀린다. application.yml 에서 늘린다:
                // spring:
                //   task:
                //     scheduling:
                //       pool:
                //         size: 5
                //       thread-name-prefix: batch-
                """));
        out.add(new Snippet("스케줄 실패 로그 남기기 (try · catch)", "java", """
                import org.slf4j.Logger;
                import org.slf4j.LoggerFactory;

                private static final Logger log = LoggerFactory.getLogger(DailyJob.class);

                // 예외가 밖으로 나가도 다음 회차는 돈다. 다만 로그 없이 묻히지 않게 잡아서 남긴다.
                @Scheduled(cron = "%s", zone = "%s")
                public void run() {
                    long started = System.currentTimeMillis();
                    log.info("일일 작업 시작");
                    try {
                        // 할 일
                        log.info("일일 작업 끝: {} ms", System.currentTimeMillis() - started);
                    } catch (Exception e) {
                        log.error("일일 작업 실패", e);
                    }
                }
                """.formatted(cron != null ? cron : "0 0 1 * * *", z)));
        out.add(new Snippet("서버 여러 대에서 한 번만 돌기 (ShedLock)", "java", """
                // 서버를 여러 대 띄우면 @Scheduled 가 서버마다 돈다. 한 대만 돌게 하려면 ShedLock 을 쓴다.
                // 의존성: net.javacrumbs.shedlock:shedlock-spring, shedlock-provider-jdbc-template
                // 테이블: CREATE TABLE SHEDLOCK (NAME VARCHAR(64) PRIMARY KEY, LOCK_UNTIL TIMESTAMP, LOCKED_AT TIMESTAMP, LOCKED_BY VARCHAR(255))
                import net.javacrumbs.shedlock.spring.annotation.EnableSchedulerLock;
                import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;

                @EnableSchedulerLock(defaultLockAtMostFor = "PT30M")
                public class SchedulingConfig {
                }

                @Scheduled(cron = "%s", zone = "%s")
                @SchedulerLock(name = "dailyJob", lockAtLeastFor = "PT1M", lockAtMostFor = "PT30M")
                public void run() {
                    // 할 일
                }
                """.formatted(cron != null ? cron : "0 0 1 * * *", z)));
        if (quartz != null) {
            out.add(new Snippet("Quartz CronTrigger", "java", """
                    import org.quartz.CronScheduleBuilder;
                    import org.quartz.JobBuilder;
                    import org.quartz.JobDetail;
                    import org.quartz.Trigger;
                    import org.quartz.TriggerBuilder;

                    import java.util.TimeZone;

                    JobDetail job = JobBuilder.newJob(DailyQuartzJob.class)
                            .withIdentity("dailyJob", "batch")
                            .storeDurably()
                            .build();

                    Trigger trigger = TriggerBuilder.newTrigger()
                            .forJob(job)
                            .withIdentity("dailyTrigger", "batch")
                            .withSchedule(CronScheduleBuilder.cronSchedule("%s")
                                    .inTimeZone(TimeZone.getTimeZone("%s"))
                                    // 서버가 꺼져 있어 놓친 회차는 건너뛰고 다음 회차부터
                                    .withMisfireHandlingInstructionDoNothing())
                            .build();

                    scheduler.scheduleJob(job, trigger);
                    """.formatted(quartz, z)));
        }
        if (crontab != null) {
            out.add(new Snippet("Linux crontab 한 줄 (crontab -e)", "sh", """
                    # 타임존을 정하려면 맨 위에 CRON_TZ 를 둔다(cronie). 서버 시각이 UTC 면 꼭 넣는다.
                    CRON_TZ=%s
                    # 로그를 남기고(>>), 에러도 같은 파일로(2>&1). 실행 파일은 전체 경로로 쓴다.
                    %s /home/app/bin/daily-job.sh >> /home/app/logs/daily-job.log 2>&1
                    """.formatted(z, crontab)));
        }
        return out;
    }

    /**
     * 에디터 글과 커서 위치로 @Scheduled 의 cron 값을 찾는다. 커서가 @Scheduled 괄호 안 · 그 줄 · 그 아래 메서드 줄(다음 줄)에 있으면 찾고,
     * 아니면 커서 줄이 application.yml · properties 의 cron 줄이면 그 값을 쓴다. 없으면 null.
     */
    public static Found find(String text, int offset) {
        int lineStart = text.lastIndexOf('\n', Math.max(0, offset - 1)) + 1;
        int lineEnd = text.indexOf('\n', offset);
        if (lineEnd < 0) {
            lineEnd = text.length();
        }
        Matcher m = SCHEDULED.matcher(text);
        Found best = null;
        while (m.find()) {
            int open = skipSpace(text, m.end());
            if (open >= text.length() || text.charAt(open) != '(') {
                continue;
            }
            int close = closing(text, open);
            if (close < 0) {
                continue;
            }
            int annotationLineStart = text.lastIndexOf('\n', Math.max(0, m.start() - 1)) + 1;
            int afterLineEnd = text.indexOf('\n', close);
            int methodLineEnd = afterLineEnd < 0 ? text.length() : text.indexOf('\n', afterLineEnd + 1);
            if (methodLineEnd < 0) {
                methodLineEnd = text.length();
            }
            // 커서가 이 @Scheduled 줄부터 바로 아래 메서드 줄까지 안에 있으면 이것
            if (offset < annotationLineStart || offset > methodLineEnd) {
                continue;
            }
            String args = text.substring(open + 1, close);
            Matcher c = CRON.matcher(args);
            if (!c.find()) {
                continue;
            }
            Matcher z = ZONE.matcher(args);
            best = new Found(c.group(1), open + 1 + c.start(1), open + 1 + c.end(1), z.find() ? z.group(1) : "");
        }
        if (best != null) {
            return best;
        }
        Matcher p = PROPERTY.matcher(text.substring(lineStart, lineEnd));
        // 「cron.enabled=true」 같은 줄은 빼고 cron 식처럼 보이는 값(띄어 쓴 필드 · @매크로 · 끄기 「-」)만
        if (p.find() && CRON_VALUE.matcher(p.group(1).strip()).matches()) {
            return new Found(p.group(1).strip(), lineStart + p.start(1), lineStart + p.start(1) + p.group(1).strip().length(), "");
        }
        return null;
    }

    private static int skipSpace(String text, int i) {
        while (i < text.length() && Character.isWhitespace(text.charAt(i))) {
            i++;
        }
        return i;
    }

    /** 여는 괄호 짝의 닫는 괄호 위치(따옴표 안 괄호는 건너뜀). 없으면 -1. */
    private static int closing(String text, int open) {
        int depth = 0;
        boolean quoted = false;
        for (int i = open; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (quoted) {
                if (ch == '\\') {
                    i++;
                } else if (ch == '"') {
                    quoted = false;
                }
            } else if (ch == '"') {
                quoted = true;
            } else if (ch == '(') {
                depth++;
            } else if (ch == ')' && --depth == 0) {
                return i;
            }
        }
        return -1;
    }
}
