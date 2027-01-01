package local.bootservers.utilbench;

import local.bootservers.textnum.TextNumBench;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Util 모음의 클래스 · 메서드(jar 안 FILES 순서, IntelliJ 클래스 없음)와 클래스 코드 만들기. 파일 모양(UTF-8):
 * <pre>
 * # StringUtil                    ← 클래스 이름(파일 하나에 클래스 하나)
 * > 클래스 설명
 * @표시 Jackson                    ← 목록에 「JsonUtil · Jackson」 처럼 붙는 판 이름(없으면 이름만)
 * @import java.nio.charset.StandardCharsets
 * @라이브러리 jackson Jackson(jackson-databind)   ← 키 · 사람이 읽는 이름. 있으면 작업대에서는 실행하지 않는다
 * @자바 17                         ← 이 판보다 낮은 Java 에서는 안 됨(없으면 8)
 * @판 jakarta jakarta javax.servlet jakarta.servlet  ← 표시 · 라이브러리 키 · 바꿀 글 · 바꾼 글. 글을 바꾼 판을 하나 더 만든다
 * --- 공통                         ← 어떤 메서드를 골라도 들어가는 줄(생성자 · 상수)
 * private StringUtil() {
 * }
 * ## left                         ← 메서드 키(클래스 안에서 하나)
 * > 메서드 설명(클래스 코드에 Javadoc 으로 들어간다)
 * @import ...
 * @쓰는 메서드 isEmpty, nvl         ← 이 메서드를 고르면 같이 들어가는 메서드 키
 * @입력 String v, int len          ← 「사용」 코드의 입력 파라미터(「예제 찾기」 문자열 · 숫자와 같다)
 * @결과 result
 * @실행 안 함 하드디스크 · 네트워크를 써서 작업대에서는 돌리지 않습니다
 * @예외 값 있음                      ← 입력 값 중 예외가 나는 줄이 있어도 된다(점검용)
 * --- 메서드
 * public static String left(String value, int len) { ... }
 * --- 사용
 * String result = StringUtil.left(v, len);
 * --- 값
 * "abc" | 2
 * </pre>
 * 메서드 · 공통 코드는 들여쓰지 않고 쓴다(클래스 코드를 만들 때 한 단계 들여쓴다).
 */
public final class UtilCatalog {

    static final String DIR = "/utilbench/";
    static final List<String> FILES = List.of(
            "StringUtil", "NumberUtil", "DateUtil", "MaskUtil", "ValidUtil", "CollectionUtil", "FileUtil", "ObjectUtil",
            "IdUtil", "EncodeUtil", "JsonUtilJackson", "JsonUtilGson", "WebUtil",
            "HttpClientUtilUrlConnection", "HttpClientUtilJdk", "HttpClientUtilRestTemplate", "HttpClientUtilWebClient",
            "HttpClientUtilRestClient");
    static final String CLASS = "# ";
    static final String METHOD = "## ";
    static final String DESCRIPTION = "> ";
    static final String LABEL = "@표시";
    static final String IMPORT = "@import";
    static final String LIBRARY = "@라이브러리";
    static final String JAVA = "@자바";
    static final String VARIANT = "@판";
    static final String USES = "@쓰는 메서드";
    static final String PARAMS = "@입력";
    static final String RESULTS = "@결과";
    static final String NO_RUN = "@실행 안 함";
    static final String ERRORS_OK = "@예외 값 있음";
    static final String COMMON = "--- 공통";
    static final String BODY = "--- 메서드";
    static final String USAGE = "--- 사용";
    static final String VALUES = "--- 값";
    static final int DEFAULT_JAVA = 8;
    static final String INDENT = "    ";

    /** 라이브러리 키 · 사람이 읽는 이름. 키가 비었으면 JDK 만 쓴다. */
    public record Library(String key, String name) {
        public boolean none() {
            return key.isEmpty();
        }
    }

    public record Method(String key, String description, List<String> imports, List<String> uses, String params, String results,
                         String body, String usage, String values, String noRun, boolean errorsOk) {
        public boolean runnable() {
            return noRun.isEmpty();
        }

        @Override
        public String toString() {
            return key;
        }
    }

    public record UtilClass(String name, String label, String description, List<String> imports, Library library, int java,
                            String common, List<Method> methods) {
        /** 목록에 보이는 이름. 판이 있으면 「JsonUtil · Jackson」. */
        public String title() {
            return label.isEmpty() ? name : name + " · " + label;
        }

        public Method method(String key) {
            for (Method m : methods) {
                if (m.key().equals(key)) {
                    return m;
                }
            }
            return null;
        }

        @Override
        public String toString() {
            return title();
        }
    }

    private UtilCatalog() {
    }

    /** jar 안 클래스를 모두 읽는다. 파일이 없으면 IOException, 모양이 틀리면 파일 이름과 줄 번호가 붙은 IllegalArgumentException. */
    public static List<UtilClass> load() throws IOException {
        List<UtilClass> out = new ArrayList<>();
        for (String file : FILES) {
            String name = DIR + file + ".txt";
            try (InputStream in = UtilCatalog.class.getResourceAsStream(name)) {
                if (in == null) {
                    throw new IOException("jar 안에 " + name + " 가 없습니다.");
                }
                try {
                    out.addAll(parse(new String(in.readAllBytes(), StandardCharsets.UTF_8)));
                } catch (IllegalArgumentException e) {
                    throw new IllegalArgumentException(name + " " + e.getMessage(), e);
                }
            }
        }
        return out;
    }

    /** 파일 하나를 읽는다. @판 이 있으면 바꾼 판이 뒤에 붙는다. */
    static List<UtilClass> parse(String text) {
        String[] lines = text.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        ClassDraft cls = null;
        MethodDraft method = null;
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            int no = i + 1;
            if (line.startsWith(METHOD)) {
                if (cls == null) {
                    throw new IllegalArgumentException(no + "줄: 클래스(# ) 없이 메서드가 나왔습니다.");
                }
                if (method != null) {
                    cls.methods.add(method.done(cls.name));
                }
                method = new MethodDraft(line.substring(METHOD.length()).strip(), no);
                continue;
            }
            if (line.startsWith(CLASS) && cls == null) {
                cls = new ClassDraft(line.substring(CLASS.length()).strip(), no);
                continue;
            }
            if (cls == null) {
                if (!line.isBlank()) {
                    throw new IllegalArgumentException(no + "줄: 클래스(# ) 앞에 텍스트가 있습니다.");
                }
                continue;
            }
            if (method != null) {
                method.line(line, no);
            } else {
                cls.line(line, no);
            }
        }
        if (cls == null) {
            throw new IllegalArgumentException("클래스(# )가 없습니다.");
        }
        if (method != null) {
            cls.methods.add(method.done(cls.name));
        }
        return cls.done();
    }

    /** 고른 메서드 키에 「@쓰는 메서드」 를 따라 같이 들어갈 키를 더한다. 순서는 파일 순서. */
    public static Set<String> withUses(UtilClass cls, Collection<String> picked) {
        Set<String> need = new LinkedHashSet<>();
        List<String> todo = new ArrayList<>(picked);
        while (!todo.isEmpty()) {
            String key = todo.remove(todo.size() - 1);
            Method m = cls.method(key);
            if (m != null && need.add(key)) {
                todo.addAll(m.uses());
            }
        }
        Set<String> ordered = new LinkedHashSet<>();
        for (Method m : cls.methods()) {
            if (need.contains(m.key())) {
                ordered.add(m.key());
            }
        }
        return ordered;
    }

    /** 고른 메서드(쓰는 메서드 포함)의 import 문. 정렬 · 중복 제거. */
    public static List<String> imports(UtilClass cls, Collection<String> keys) {
        Set<String> out = new TreeSet<>(cls.imports());
        for (String key : withUses(cls, keys)) {
            out.addAll(cls.method(key).imports());
        }
        return new ArrayList<>(out);
    }

    /**
     * 클래스 소스. pkg 가 비었으면 package 줄 없이, nested 면 import 없이 다른 클래스 안에 넣을 static 클래스로 만든다(작업대 실행용).
     * 메서드 설명은 Javadoc 으로 붙인다.
     */
    public static String code(UtilClass cls, Collection<String> picked, String pkg, boolean nested) {
        Set<String> keys = withUses(cls, picked);
        StringBuilder out = new StringBuilder();
        if (!nested) {
            if (!pkg.isBlank()) {
                out.append("package ").append(pkg.strip()).append(";\n\n");
            }
            List<String> imports = imports(cls, keys);
            for (String imp : imports) {
                out.append("import ").append(imp).append(";\n");
            }
            if (!imports.isEmpty()) {
                out.append('\n');
            }
            if (!cls.description().isEmpty()) {
                out.append("/**\n * ").append(cls.description()).append("\n */\n");
            }
            out.append("public final class ");
        } else {
            out.append("static final class ");
        }
        out.append(cls.name()).append(" {\n");
        boolean first = true;
        if (!cls.common().isEmpty()) {
            out.append(indent(cls.common()));
            first = false;
        }
        for (Method m : cls.methods()) {
            if (!keys.contains(m.key())) {
                continue;
            }
            out.append(first ? "" : "\n");
            first = false;
            if (!m.description().isEmpty()) {
                out.append(INDENT).append("/** ").append(m.description()).append(" */\n");
            }
            out.append(indent(m.body()));
        }
        return out.append("}\n").toString();
    }

    /** 작업대 실행에 넘길 import 문 줄(클래스의 모든 메서드). */
    public static String importLines(UtilClass cls) {
        StringBuilder out = new StringBuilder();
        List<String> all = new ArrayList<>();
        for (Method m : cls.methods()) {
            all.add(m.key());
        }
        for (String imp : imports(cls, all)) {
            out.append("import ").append(imp).append(";\n");
        }
        return out.toString();
    }

    private static String indent(String text) {
        StringBuilder out = new StringBuilder();
        for (String line : text.split("\n", -1)) {
            out.append(line.isEmpty() ? "" : INDENT + line).append('\n');
        }
        // split 은 끝 줄바꿈 뒤 빈 조각을 하나 더 만든다
        return out.substring(0, out.length() - 1) + (text.endsWith("\n") ? "" : "\n");
    }

    private static final class ClassDraft {
        final String name;
        final int line;
        final StringBuilder description = new StringBuilder();
        final List<String> imports = new ArrayList<>();
        final List<String[]> variants = new ArrayList<>();
        final List<Method> methods = new ArrayList<>();
        final StringBuilder common = new StringBuilder();
        String label = "";
        Library library = new Library("", "");
        int java = DEFAULT_JAVA;
        boolean inCommon;

        ClassDraft(String name, int line) {
            if (!name.matches("[A-Z][A-Za-z0-9]*")) {
                throw new IllegalArgumentException(line + "줄: 클래스 이름이 틀립니다: " + name);
            }
            this.name = name;
            this.line = line;
        }

        void line(String text, int no) {
            if (text.strip().equals(COMMON)) {
                inCommon = true;
                return;
            }
            if (inCommon) {
                common.append(text).append('\n');
                return;
            }
            if (text.startsWith(DESCRIPTION)) {
                description.append(description.length() == 0 ? "" : " ").append(text.substring(DESCRIPTION.length()).strip());
            } else if (text.startsWith(LABEL)) {
                label = text.substring(LABEL.length()).strip();
            } else if (text.startsWith(IMPORT)) {
                imports.add(text.substring(IMPORT.length()).strip());
            } else if (text.startsWith(LIBRARY)) {
                String[] words = text.substring(LIBRARY.length()).strip().split("\\s+", 2);
                if (words.length != 2) {
                    throw new IllegalArgumentException(no + "줄: @라이브러리 는 「키 이름」 으로 씁니다.");
                }
                library = new Library(words[0], words[1]);
            } else if (text.startsWith(JAVA)) {
                try {
                    java = Integer.parseInt(text.substring(JAVA.length()).strip());
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException(no + "줄: @자바 는 숫자로 씁니다: " + text);
                }
            } else if (text.startsWith(VARIANT)) {
                String[] words = text.substring(VARIANT.length()).strip().split("\\s+");
                if (words.length != 4) {
                    throw new IllegalArgumentException(no + "줄: @판 은 「표시 라이브러리키 바꿀글 바꾼글」 으로 씁니다.");
                }
                if (library.none()) {
                    throw new IllegalArgumentException(no + "줄: @판 은 @라이브러리 뒤에 씁니다.");
                }
                variants.add(words);
            } else if (!text.isBlank()) {
                throw new IllegalArgumentException(no + "줄: 클래스 머리에 모르는 줄이 있습니다: " + text);
            }
        }

        List<UtilClass> done() {
            if (methods.isEmpty()) {
                throw new IllegalArgumentException(line + "줄: 「" + name + "」 에 메서드가 없습니다.");
            }
            Set<String> keys = new LinkedHashSet<>();
            for (Method m : methods) {
                if (!keys.add(m.key())) {
                    throw new IllegalArgumentException("「" + name + "」 메서드 키가 겹칩니다: " + m.key());
                }
            }
            for (Method m : methods) {
                for (String use : m.uses()) {
                    if (!keys.contains(use)) {
                        throw new IllegalArgumentException("「" + name + "." + m.key() + "」 의 @쓰는 메서드 「" + use + "」 가 없습니다.");
                    }
                }
            }
            String commonText = trimBlankLines(common.toString());
            UtilClass base = new UtilClass(name, label, description.toString(), List.copyOf(imports), library, java, commonText,
                    List.copyOf(methods));
            List<UtilClass> out = new ArrayList<>();
            out.add(base);
            for (String[] v : variants) {
                out.add(replaced(base, v[0], new Library(v[1], library.name().replace(v[2], v[3])), v[2], v[3]));
            }
            return out;
        }
    }

    /** 글을 바꾼 판(javax.servlet → jakarta.servlet 등). */
    static UtilClass replaced(UtilClass cls, String label, Library library, String from, String to) {
        List<String> imports = new ArrayList<>();
        for (String imp : cls.imports()) {
            imports.add(imp.replace(from, to));
        }
        List<Method> methods = new ArrayList<>();
        for (Method m : cls.methods()) {
            List<String> mi = new ArrayList<>();
            for (String imp : m.imports()) {
                mi.add(imp.replace(from, to));
            }
            methods.add(new Method(m.key(), m.description().replace(from, to), mi, m.uses(), m.params(), m.results(),
                    m.body().replace(from, to), m.usage().replace(from, to), m.values(), m.noRun(), m.errorsOk()));
        }
        return new UtilClass(cls.name(), label, cls.description().replace(from, to), imports, library, cls.java(),
                cls.common().replace(from, to), methods);
    }

    private static final class MethodDraft {
        final String key;
        final int line;
        final StringBuilder description = new StringBuilder();
        final List<String> imports = new ArrayList<>();
        final List<String> uses = new ArrayList<>();
        String params = "";
        String results = TextNumBench.DEFAULT_RESULTS;
        String noRun = "";
        boolean errorsOk;
        final Map<String, StringBuilder> parts = new LinkedHashMap<>();
        StringBuilder current;

        MethodDraft(String key, int line) {
            if (!key.matches("[a-z][A-Za-z0-9]*")) {
                throw new IllegalArgumentException(line + "줄: 메서드 키가 틀립니다: " + key);
            }
            this.key = key;
            this.line = line;
        }

        void line(String text, int no) {
            String mark = text.strip();
            if (mark.equals(BODY) || mark.equals(USAGE) || mark.equals(VALUES)) {
                current = parts.computeIfAbsent(mark, k -> new StringBuilder());
                return;
            }
            if (current != null) {
                current.append(text).append('\n');
                return;
            }
            if (text.startsWith(DESCRIPTION)) {
                description.append(description.length() == 0 ? "" : " ").append(text.substring(DESCRIPTION.length()).strip());
            } else if (text.startsWith(IMPORT)) {
                imports.add(text.substring(IMPORT.length()).strip());
            } else if (text.startsWith(USES)) {
                for (String use : text.substring(USES.length()).split(",")) {
                    if (!use.isBlank()) {
                        uses.add(use.strip());
                    }
                }
            } else if (text.startsWith(PARAMS)) {
                params = text.substring(PARAMS.length()).strip();
            } else if (text.startsWith(RESULTS)) {
                results = text.substring(RESULTS.length()).strip();
            } else if (text.startsWith(NO_RUN)) {
                noRun = text.substring(NO_RUN.length()).strip();
            } else if (text.strip().equals(ERRORS_OK)) {
                errorsOk = true;
            } else if (!text.isBlank()) {
                throw new IllegalArgumentException(no + "줄: 「" + key + "」 에서 영역 표시(--- 메서드 · --- 사용 · --- 값) 앞에 모르는 줄이 있습니다: " + text);
            }
        }

        Method done(String className) {
            String body = part(BODY);
            String usage = part(USAGE);
            String values = part(VALUES);
            if (body.isEmpty() || usage.isEmpty()) {
                throw new IllegalArgumentException(line + "줄: 「" + key + "」 에 --- 메서드 · --- 사용 영역이 다 있어야 합니다.");
            }
            try {
                int count = TextNumBench.params(params).size();
                TextNumBench.results(results);
                TextNumBench.values(values, count);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(line + "줄: 「" + className + "." + key + "」 " + e.getMessage(), e);
            }
            return new Method(key, description.toString(), List.copyOf(imports), List.copyOf(uses), params, results, body, usage, values,
                    noRun, errorsOk);
        }

        private String part(String mark) {
            StringBuilder b = parts.get(mark);
            return b == null ? "" : trimBlankLines(b.toString());
        }
    }

    /** 앞뒤 빈 줄만 뗀다. */
    static String trimBlankLines(String text) {
        String[] lines = text.split("\n", -1);
        int start = 0;
        int end = lines.length;
        while (start < end && lines[start].isBlank()) {
            start++;
        }
        while (end > start && lines[end - 1].isBlank()) {
            end--;
        }
        return String.join("\n", java.util.Arrays.copyOfRange(lines, start, end));
    }
}
