package local.moacomplete;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 지금 파일과 짝이 되는 프로젝트 파일 후보(경로 꼬리). IntelliJ 클래스를 쓰지 않는다.
 * <ul>
 *   <li>MyBatis 매퍼: XxxMapper.java · XxxDao.java ↔ 같은 이름 .xml, 매퍼 XML 의 namespace 클래스</li>
 *   <li>쓰는 클래스: 자바 import(와일드카드 · static 빼고), 매퍼 XML 의 resultType · parameterType · type · ofType</li>
 * </ul>
 * 돌려주는 값은 「com/a/UserDto.java」 · 「UserMapper.xml」 같은 경로 꼬리다. 부르는 쪽이 파일 이름으로 찾고 경로 꼬리가 맞는 것을 쓴다.
 */
final class Related {
    /** 한 파일에서 고르는 후보 최대 수. 넣는 길이는 Prompt.CONTEXT_TOTAL_CHARS 가 다시 자른다. */
    static final int MAX_CANDIDATES = 6;
    private static final Pattern IMPORT = Pattern.compile("(?m)^\\s*import\\s+([\\w.]+)\\s*;");
    private static final Pattern NAMESPACE = Pattern.compile("<mapper\\s[^>]*namespace\\s*=\\s*\"([\\w.]+)\"");
    private static final Pattern XML_TYPE = Pattern.compile("\\b(?:resultType|parameterType|type|ofType|javaType)\\s*=\\s*\"([\\w.]+\\.[A-Z]\\w*)\"");
    /** JDK · 흔한 라이브러리 import 는 프로젝트 파일이 아니라 건너뛴다(찾아도 없지만 후보 수를 아낀다). */
    private static final String[] SKIP_PACKAGES = {"java.", "javax.", "jakarta.", "org.springframework.", "lombok.", "org.slf4j.",
            "org.apache.", "com.fasterxml.", "org.junit.", "org.mybatis.", "org.hibernate."};
    private static final String[] MAPPER_SUFFIXES = {"Mapper", "Dao", "DAO"};

    private Related() {
    }

    static List<String> candidates(String fileName, String text) {
        Set<String> out = new LinkedHashSet<>();
        if (fileName.endsWith(".java")) {
            String stem = fileName.substring(0, fileName.length() - ".java".length());
            for (String suffix : MAPPER_SUFFIXES) {
                if (stem.endsWith(suffix)) {
                    out.add(stem + ".xml");
                    break;
                }
            }
            Matcher m = IMPORT.matcher(text);
            while (m.find()) {
                addClass(out, m.group(1));
            }
        } else if (fileName.endsWith(".xml")) {
            Matcher ns = NAMESPACE.matcher(text);
            if (ns.find()) {
                addClass(out, ns.group(1));
            }
            Matcher m = XML_TYPE.matcher(text);
            while (m.find()) {
                addClass(out, m.group(1));
            }
        }
        List<String> list = new ArrayList<>(out);
        return list.size() > MAX_CANDIDATES ? list.subList(0, MAX_CANDIDATES) : list;
    }

    private static void addClass(Set<String> out, String fqn) {
        for (String skip : SKIP_PACKAGES) {
            if (fqn.startsWith(skip)) {
                return;
            }
        }
        int last = fqn.lastIndexOf('.');
        // 패키지 없는 이름 · 소문자로 시작하는 마지막 조각(패키지 import 오타 등)은 클래스가 아니다.
        if (last < 0 || last == fqn.length() - 1 || !Character.isUpperCase(fqn.charAt(last + 1))) {
            return;
        }
        out.add(fqn.replace('.', '/') + ".java");
    }

    /** 경로 꼬리의 파일 이름(마지막 「/」 뒤). */
    static String fileName(String tail) {
        return tail.substring(tail.lastIndexOf('/') + 1);
    }
}
