package local.bootservers.cron;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Cron 작업대 예제 모음(jar 안 EXAMPLES, IntelliJ 클래스 없음). 인터넷 없이 쓰도록 플러그인 안에 둔다.
 * 파일 모양(UTF-8): 「# 」 는 주석, 「## 그룹」 아래 한 줄에 하나 「형식|cron 식|제목|설명」.
 * 형식은 SPRING · QUARTZ · CRONTAB, 뒤에 ! 를 붙이면 일부러 틀린 식(자주 하는 실수)이다.
 */
public final class CronExamples {

    static final String EXAMPLES = "/cronbench/examples.txt";
    private static final String GROUP = "## ";
    private static final String COMMENT = "#";
    private static final String WRONG = "!";
    private static final int PARTS = 4;

    public record Example(String group, Cron.Dialect dialect, boolean wrong, String cron, String title, String description) {
        @Override
        public String toString() {
            return title;
        }
    }

    private CronExamples() {
    }

    /** jar 안 예제를 읽는다. 파일이 없거나 모양이 틀리면 IOException · IllegalArgumentException. */
    public static List<Example> load() throws IOException {
        try (InputStream in = CronExamples.class.getResourceAsStream(EXAMPLES)) {
            if (in == null) {
                throw new IOException("jar 안에 " + EXAMPLES + " 가 없습니다.");
            }
            return parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    static List<Example> parse(String text) {
        List<Example> out = new ArrayList<>();
        String group = null;
        int number = 0;
        for (String line : text.replace("\r\n", "\n").replace('\r', '\n').split("\n")) {
            number++;
            if (line.isBlank()) {
                continue;
            }
            if (line.startsWith(GROUP)) {
                group = line.substring(GROUP.length()).strip();
                continue;
            }
            if (line.startsWith(COMMENT)) {
                continue;
            }
            String[] p = line.split("\\|", -1);
            if (p.length != PARTS || group == null) {
                throw new IllegalArgumentException(EXAMPLES + " " + number + "번째 줄 모양이 틀렸습니다: " + line);
            }
            String kind = p[0].strip();
            boolean wrong = kind.endsWith(WRONG);
            Cron.Dialect dialect = Cron.Dialect.valueOf(wrong ? kind.substring(0, kind.length() - 1) : kind.toUpperCase(Locale.ROOT));
            out.add(new Example(group, dialect, wrong, p[1].strip(), p[2].strip(), p[3].strip()));
        }
        return out;
    }
}
