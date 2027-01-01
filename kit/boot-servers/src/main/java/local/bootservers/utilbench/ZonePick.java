package local.bootservers.utilbench;

import local.bootservers.textnum.TextNumBench;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 테스트 값의 타임존 · 국가 자리를 전 세계 지역 목록에서 고르기(IntelliJ 클래스 없음).
 * 목록은 jar 안 zones.tsv: 국가 코드 · 나라 · 타임존 이름 · 도시. 나라마다 첫 줄이 대표 타임존이다(DateUtil.zoneOfCountry 와 같다).
 */
final class ZonePick {

    static final String FILE = "/utilbench/zones.tsv";
    /** 이 이름의 String 파라미터 자리를 지역 목록으로 고른다. */
    private static final Set<String> ZONE_PARAMS = Set.of("zone", "timeZone", "fromZone", "toZone");
    private static final String COUNTRY_PARAM = "country";
    private static final String NO_COUNTRY = "-";

    record Zone(String country, String countryName, String id, String city) {
        boolean hasCountry() {
            return !country.equals(NO_COUNTRY);
        }
    }

    /** 테스트 값에서 바꿀 자리. country 면 국가 코드, 아니면 타임존 이름을 넣는다. */
    record Spot(int start, int end, String param, boolean country) {
    }

    private ZonePick() {
    }

    static List<Zone> load() throws IOException {
        try (InputStream in = ZonePick.class.getResourceAsStream(FILE)) {
            if (in == null) {
                throw new IOException("jar 안에 " + FILE + " 가 없습니다.");
            }
            List<Zone> out = new ArrayList<>();
            for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\\R")) {
                String[] f = line.split("\t");
                out.add(new Zone(f[0], f[1], f[2], f[3]));
            }
            return out;
        }
    }

    /** 나라마다 한 줄(대표 타임존). */
    static List<Zone> countries(List<Zone> zones) {
        List<Zone> out = new ArrayList<>();
        String last = NO_COUNTRY;
        for (Zone z : zones) {
            if (!z.country().equals(last)) {
                out.add(z);
                last = z.country();
            }
        }
        return out;
    }

    static boolean pickable(List<TextNumBench.Param> params) {
        for (TextNumBench.Param p : params) {
            if (pickable(p)) {
                return true;
            }
        }
        return false;
    }

    private static boolean pickable(TextNumBench.Param p) {
        return p.type().equals("String") && (ZONE_PARAMS.contains(p.name()) || p.name().equals(COUNTRY_PARAM));
    }

    /** 커서가 있는 줄에서 바꿀 자리. 커서가 타임존 · 국가 자리에 있으면 그곳, 아니면 그 줄의 첫 자리. 줄의 값 수가 맞지 않으면 null. */
    static Spot spot(List<TextNumBench.Param> params, String values, int caret) {
        int lineStart = values.lastIndexOf('\n', caret - 1) + 1;
        int lineEnd = values.indexOf('\n', caret);
        String line = values.substring(lineStart, lineEnd < 0 ? values.length() : lineEnd);
        String[] cells = line.split(Pattern.quote(TextNumBench.VALUE_SEPARATOR), -1);
        if (cells.length != params.size()) {
            return null;
        }
        Spot first = null;
        int start = lineStart;
        for (int i = 0; i < cells.length; i++) {
            int end = start + cells[i].length();
            if (pickable(params.get(i))) {
                String name = params.get(i).name();
                Spot spot = new Spot(start, end, name, name.equals(COUNTRY_PARAM));
                if (caret >= start && caret <= end) {
                    return spot;
                }
                first = first == null ? spot : first;
            }
            start = end + TextNumBench.VALUE_SEPARATOR.length();
        }
        return first;
    }
}
