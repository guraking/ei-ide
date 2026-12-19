package local.bootservers.lambda;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 「단계로 만들기」: 준비 칸의 record · List 를 읽고, 고른 단계로 람다 코드와 같은 일을 하는 for 문 코드를 함께 만든다(IntelliJ 클래스 없음).
 * 순서는 거르기 → 중복 빼기(한 칸 기준, 첫 줄 남김) → 묶기 · 집계 → 정렬 → 앞에서 N개로 고정이다.
 * 두 코드는 같은 순서 · 같은 값을 내도록 만든다(묶음은 LinkedHashMap, 평균은 양쪽 모두 보정 덧셈, 합 · 최대 · 최소는 같은 merge 함수).
 */
public final class LambdaSteps {

    private static final Pattern RECORD = Pattern.compile("\\brecord\\s+([A-Z]\\w*)\\s*\\(([^)]*)\\)");
    private static final Pattern LIST = Pattern.compile("\\bList\\s*<\\s*([A-Z]\\w*)\\s*>\\s+([a-z]\\w*)\\s*=");
    private static final Pattern NUMBER = Pattern.compile("-?\\d+(\\.\\d+)?");
    static final String KEY = "키";
    static final String VALUE = "값";

    /** 칸 값의 성질. 만들 코드(비교 · 합 · 정렬)가 이것으로 갈린다. */
    public enum Kind {
        INT("int", "Integer"), LONG("long", "Long"), DOUBLE("double", "Double"), STRING("String", "String"),
        DECIMAL("BigDecimal", "BigDecimal"), DATE("LocalDate", "LocalDate"), BOOLEAN("boolean", "Boolean"),
        BOXED_INT("Integer", "Integer"), BOXED_LONG("Long", "Long"), BOXED_DOUBLE("Double", "Double"), OTHER("", "");

        final String type;
        final String boxed;

        Kind(String type, String boxed) {
            this.type = type;
            this.boxed = boxed;
        }

        static Kind of(String type) {
            for (Kind k : values()) {
                if (k != OTHER && k.type.equals(type)) {
                    return k;
                }
            }
            return OTHER;
        }

        boolean primitive() {
            return this == INT || this == LONG || this == DOUBLE || this == BOOLEAN;
        }

        boolean numeric() {
            return this == INT || this == LONG || this == DOUBLE || this == DECIMAL
                    || this == BOXED_INT || this == BOXED_LONG || this == BOXED_DOUBLE;
        }

        /** 크기 비교 · 최대 · 최소 · 정렬을 할 수 있는지. */
        boolean comparable() {
            return this != BOOLEAN && this != OTHER;
        }
    }

    public record Field(String name, String type, Kind kind) {
        @Override
        public String toString() {
            return name;
        }
    }

    /** 준비 칸의 List 변수 하나와 그 원소 record. */
    public record Source(String variable, String record, List<Field> fields) {
        @Override
        public String toString() {
            return variable + " (" + record + ")";
        }

        Field field(String name) {
            for (Field f : fields) {
                if (f.name().equals(name)) {
                    return f;
                }
            }
            return null;
        }
    }

    public enum Op {
        EQ("같음"), NE("다름"), CONTAINS("포함"), STARTS("~로 시작"), ENDS("~로 끝남"),
        GT("보다 큼"), GE("크거나 같음"), LT("보다 작음"), LE("작거나 같음"), EMPTY("비었음"), NOT_EMPTY("비지 않음");

        private final String label;

        Op(String label) {
            this.label = label;
        }

        public boolean needsValue() {
            return this != EMPTY && this != NOT_EMPTY;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    public enum Agg {
        COUNT("개수"), SUM("합계"), AVG("평균"), MAX("최대"), MIN("최소");

        private final String label;

        Agg(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /**
     * 고른 단계. filterField · distinctField · groupField · aggregate · sortField 가 null 이면 그 단계를 쓰지 않는다.
     * 묶었으면 sortField 는 KEY(묶은 칸) 또는 VALUE(집계 값). 묶지 않고 집계만 고르면 전체 한 값을 낸다(정렬 · 자르기는 쓰지 않음).
     * 묶을 칸만 고르고 집계를 안 고르면 개수로 센다. limit 이 0 이하면 자르지 않는다.
     */
    public record Spec(Source source, String filterField, Op filterOp, String filterValue, String distinctField,
                       String groupField, Agg aggregate, String aggField, String sortField, boolean descending, int limit) {
    }

    /** 만든 두 코드. */
    public record Code(String lambda, String loop) {
    }

    private LambdaSteps() {
    }

    /** 준비 칸에서 「List&lt;Record&gt; 이름 =」 꼴 변수와 그 record 칸을 읽는다. record 를 못 찾은 List 는 뺀다. */
    public static List<Source> sources(String prep) {
        Map<String, List<Field>> records = new LinkedHashMap<>();
        Matcher r = RECORD.matcher(prep);
        while (r.find()) {
            records.put(r.group(1), fields(r.group(2)));
        }
        List<Source> out = new ArrayList<>();
        Matcher l = LIST.matcher(prep);
        while (l.find()) {
            List<Field> fields = records.get(l.group(1));
            if (fields != null && !fields.isEmpty()) {
                out.add(new Source(l.group(2), l.group(1), fields));
            }
        }
        return out;
    }

    /** record 머리 「String partNo, Map&lt;String, Integer&gt; qty」 를 칸으로. 꺾쇠 안 쉼표는 나누지 않는다. */
    static List<Field> fields(String components) {
        List<Field> out = new ArrayList<>();
        int depth = 0;
        StringBuilder part = new StringBuilder();
        for (char ch : (components + ",").toCharArray()) {
            if (ch == '<') {
                depth++;
            } else if (ch == '>') {
                depth--;
            }
            if (ch == ',' && depth == 0) {
                String text = part.toString().strip().replaceAll("@\\w+(\\([^)]*\\))?\\s*", "");
                part.setLength(0);
                int space = text.lastIndexOf(' ');
                if (space > 0) {
                    String type = text.substring(0, space).strip();
                    out.add(new Field(text.substring(space + 1), type, Kind.of(type)));
                }
                continue;
            }
            part.append(ch);
        }
        return out;
    }

    /** 묶은 뒤 정렬에 쓸 수 있는 이름(KEY · VALUE). 묶지 않았으면 빈 목록. */
    public static List<String> sortAfterGroup(Spec s) {
        return s.groupField() == null ? List.of() : List.of(KEY, VALUE);
    }

    /** 고른 단계의 문제(화면에 보일 글). 비었으면 만들 수 있다. */
    public static List<String> problems(Spec s) {
        List<String> out = new ArrayList<>();
        if (s.source() == null) {
            out.add("준비 영역에 record 와 List<그 record> 변수를 두세요.");
            return out;
        }
        Source src = s.source();
        if (s.filterField() != null) {
            Field f = src.field(s.filterField());
            if (f == null) {
                out.add("거를 필드 「" + s.filterField() + "」 이 " + src.record() + " 에 없습니다.");
            } else if (s.filterOp() == null) {
                out.add("거를 조건을 고르세요.");
            } else {
                String problem = filterProblem(f, s.filterOp(), s.filterValue());
                if (problem != null) {
                    out.add(problem);
                }
            }
        }
        if (s.distinctField() != null && src.field(s.distinctField()) == null) {
            out.add("중복을 볼 필드 「" + s.distinctField() + "」 이 없습니다.");
        }
        if (s.groupField() != null && src.field(s.groupField()) == null) {
            out.add("그룹핑할 필드 「" + s.groupField() + "」 이 없습니다.");
        }
        Agg agg = aggregate(s);
        if (agg != null && agg != Agg.COUNT) {
            Field f = s.aggField() == null ? null : src.field(s.aggField());
            if (f == null) {
                out.add("집계할 필드를 고르세요.");
            } else if ((agg == Agg.SUM || agg == Agg.AVG) && !f.kind().numeric()) {
                out.add(agg + "는 숫자 필드만 됩니다: " + f.name() + " (" + f.type() + ")");
            } else if (!f.kind().comparable()) {
                out.add(agg + "는 크기를 비교할 수 있는 필드만 됩니다: " + f.name() + " (" + f.type() + ")");
            }
        }
        if (s.sortField() != null) {
            if (s.groupField() != null) {
                if (!sortAfterGroup(s).contains(s.sortField())) {
                    out.add("그룹핑한 뒤에는 「" + KEY + "」 나 「" + VALUE + "」 로 정렬합니다.");
                }
            } else if (agg != null) {
                out.add("그룹핑하지 않고 집계하면 한 값만 나와 정렬 · 자르기를 쓰지 않습니다.");
            } else {
                Field f = src.field(s.sortField());
                if (f == null) {
                    out.add("정렬 필드 「" + s.sortField() + "」 이 없습니다.");
                } else if (!f.kind().comparable()) {
                    out.add("정렬할 수 없는 필드입니다: " + f.name() + " (" + f.type() + ")");
                }
            }
        }
        Field groupField = s.groupField() == null ? null : src.field(s.groupField());
        if (groupField != null && !groupField.kind().comparable() && KEY.equals(s.sortField())) {
            out.add("그룹핑한 필드로 정렬할 수 없는 필드입니다: " + s.groupField());
        }
        return out;
    }

    private static String filterProblem(Field f, Op op, String value) {
        Kind k = f.kind();
        if (k == Kind.OTHER) {
            return "거를 수 없는 필드입니다: " + f.name() + " (" + f.type() + ")";
        }
        if ((op == Op.CONTAINS || op == Op.STARTS || op == Op.ENDS) && k != Kind.STRING) {
            return op + " 조건은 문자열 필드(String)만 됩니다.";
        }
        if ((op == Op.GT || op == Op.GE || op == Op.LT || op == Op.LE) && !k.comparable()) {
            return op + " 조건은 크기를 비교할 수 있는 필드만 됩니다.";
        }
        if ((op == Op.EMPTY || op == Op.NOT_EMPTY) && k.primitive()) {
            return f.name() + " 은(는) 비어 있을 수 없는 필드(" + f.type() + ")입니다.";
        }
        if (!op.needsValue()) {
            return null;
        }
        String v = value == null ? "" : value.strip();
        switch (k) {
            case INT, LONG, BOXED_INT, BOXED_LONG:
                try {
                    if (k == Kind.INT || k == Kind.BOXED_INT) {
                        Integer.parseInt(v);
                    } else {
                        Long.parseLong(v);
                    }
                    return null;
                } catch (NumberFormatException e) {
                    return "정수를 넣으세요(예: 100, " + f.type() + " 범위 안).";
                }
            case DOUBLE, BOXED_DOUBLE, DECIMAL:
                return NUMBER.matcher(v).matches() ? null : "숫자를 넣으세요(예: 1500.5).";
            case DATE:
                try {
                    LocalDate.parse(v);
                    return null;
                } catch (DateTimeParseException e) {
                    return "날짜는 2026-12-31 형식으로 넣으세요.";
                }
            case BOOLEAN:
                return v.equals("true") || v.equals("false") ? null : "true 나 false 를 넣으세요.";
            default:
                return null;
        }
    }

    private static Agg aggregate(Spec s) {
        return s.aggregate() == null && s.groupField() != null ? Agg.COUNT : s.aggregate();
    }

    /** 두 코드를 만든다. 먼저 problems 가 비었는지 본다. */
    public static Code generate(Spec s, String prep) {
        Source src = s.source();
        Names n = new Names(prep, Character.toLowerCase(src.record().charAt(0)) + "");
        String v = n.element;
        StringBuilder lambda = new StringBuilder();
        StringBuilder loop = new StringBuilder();
        Agg agg = aggregate(s);
        String cond = s.filterField() == null ? null : condition(src.field(s.filterField()), s.filterOp(), s.filterValue(), v);
        Field distinct = s.distinctField() == null ? null : src.field(s.distinctField());
        Field group = s.groupField() == null ? null : src.field(s.groupField());
        Field aggField = agg == null || agg == Agg.COUNT ? null : src.field(s.aggField());
        String rec = src.record();

        // 람다: 거르기 · 중복 빼기까지는 같은 줄기
        StringBuilder chain = new StringBuilder(src.variable()).append(".stream()");
        if (cond != null) {
            chain.append("\n        .filter(").append(v).append(" -> ").append(cond).append(")");
        }
        if (distinct != null) {
            chain.append("\n        .collect(Collectors.toMap(").append(ref(rec, distinct)).append(", ").append(v).append(" -> ").append(v)
                    .append(", (").append(n.first).append(", ").append(n.next).append(") -> ").append(n.first)
                    .append(", LinkedHashMap::new))\n        .values().stream()");
        }

        // for 문: 거르기 · 중복 빼기는 반복 머리
        StringBuilder head = new StringBuilder();
        if (distinct != null) {
            head.append("Set<").append(boxed(distinct)).append("> ").append(n.seen).append(" = new HashSet<>();\n");
        }
        StringBuilder guards = new StringBuilder();
        if (cond != null) {
            guards.append("    if (!(").append(cond).append(")) {\n        continue;\n    }\n");
        }
        if (distinct != null) {
            guards.append("    if (!").append(n.seen).append(".add(").append(get(v, distinct)).append(")) {\n        continue;\n    }\n");
        }

        if (group != null) {
            String key = boxed(group);
            String value = valueType(agg, aggField);
            String map = "Map<" + key + ", " + value + ">";
            String collector = switch (agg) {
                case COUNT -> "Collectors.groupingBy(" + ref(rec, group) + ", LinkedHashMap::new, Collectors.counting())";
                case AVG -> "Collectors.groupingBy(" + ref(rec, group) + ", LinkedHashMap::new, Collectors.averagingDouble("
                        + toDouble(rec, v, aggField) + "))";
                default -> "Collectors.toMap(" + ref(rec, group) + ", " + ref(rec, aggField) + ", " + merge(agg, aggField)
                        + ", LinkedHashMap::new)";
            };
            boolean sorted = s.sortField() != null;
            boolean cut = s.limit() > 0;
            lambda.append(map).append(" ").append(n.result).append(" = ").append(chain).append("\n        .collect(").append(collector).append(")");
            if (sorted || cut) {
                lambda.append("\n        .entrySet().stream()");
                if (sorted) {
                    lambda.append("\n        .sorted(").append(entryComparator(key, value, s)).append(")");
                }
                if (cut) {
                    lambda.append("\n        .limit(").append(s.limit()).append(")");
                }
                lambda.append("\n        .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue, (").append(n.first).append(", ")
                        .append(n.next).append(") -> ").append(n.first).append(", LinkedHashMap::new))");
            }
            lambda.append(";\nshow(").append(n.result).append(");\n");

            String grouped = sorted || cut ? n.grouped : n.result;
            loop.append(head);
            if (agg == Agg.AVG) {
                loop.append("Map<").append(key).append(", DoubleSummaryStatistics> ").append(n.stats).append(" = new LinkedHashMap<>();\n");
            } else {
                loop.append(map).append(" ").append(grouped).append(" = new LinkedHashMap<>();\n");
            }
            loop.append("for (").append(rec).append(" ").append(v).append(" : ").append(src.variable()).append(") {\n").append(guards);
            switch (agg) {
                case COUNT -> loop.append("    ").append(grouped).append(".merge(").append(groupKey(v, group)).append(", 1L, Long::sum);\n");
                case AVG -> loop.append("    ").append(n.stats).append(".computeIfAbsent(").append(groupKey(v, group))
                        .append(", ").append(n.key).append(" -> new DoubleSummaryStatistics()).accept(").append(doubleOf(v, aggField)).append(");\n");
                default -> loop.append("    ").append(grouped).append(".merge(").append(get(v, group)).append(", ").append(get(v, aggField))
                        .append(", ").append(merge(agg, aggField)).append(");\n");
            }
            loop.append("}\n");
            if (agg == Agg.AVG) {
                loop.append(map).append(" ").append(grouped).append(" = new LinkedHashMap<>();\n")
                        .append("for (Map.Entry<").append(key).append(", DoubleSummaryStatistics> ").append(n.entry).append(" : ").append(n.stats).append(".entrySet()) {\n")
                        .append("    ").append(grouped).append(".put(").append(n.entry).append(".getKey(), ").append(n.entry)
                        .append(".getValue().getAverage());\n}\n");
            }
            if (sorted || cut) {
                String entry = "Map.Entry<" + key + ", " + value + ">";
                loop.append("List<").append(entry).append("> ").append(n.entries).append(" = new ArrayList<>(").append(grouped).append(".entrySet());\n");
                if (sorted) {
                    loop.append(n.entries).append(".sort(").append(entryComparator(key, value, s)).append(");\n");
                }
                loop.append(map).append(" ").append(n.result).append(" = new LinkedHashMap<>();\n")
                        .append("for (").append(entry).append(" ").append(n.entry).append(" : ").append(n.entries).append(") {\n");
                if (cut) {
                    loop.append("    if (").append(n.result).append(".size() == ").append(s.limit()).append(") {\n        break;\n    }\n");
                }
                loop.append("    ").append(n.result).append(".put(").append(n.entry).append(".getKey(), ").append(n.entry).append(".getValue());\n}\n");
            }
            loop.append("show(").append(n.result).append(");\n");
            return new Code(lambda.toString(), loop.toString());
        }

        if (agg != null) {
            total(agg, aggField, rec, v, chain, head, guards, src.variable(), n, lambda, loop);
            return new Code(lambda.toString(), loop.toString());
        }

        Field sort = s.sortField() == null ? null : src.field(s.sortField());
        lambda.append("List<").append(rec).append("> ").append(n.result).append(" = ").append(chain);
        if (sort != null) {
            lambda.append("\n        .sorted(").append(comparator(rec, sort, s.descending())).append(")");
        }
        if (s.limit() > 0) {
            lambda.append("\n        .limit(").append(s.limit()).append(")");
        }
        lambda.append("\n        .toList();\nshow(").append(n.result).append(");\n");

        loop.append(head).append("List<").append(rec).append("> ").append(n.result).append(" = new ArrayList<>();\n")
                .append("for (").append(rec).append(" ").append(v).append(" : ").append(src.variable()).append(") {\n").append(guards)
                .append("    ").append(n.result).append(".add(").append(v).append(");\n}\n");
        if (sort != null) {
            loop.append(n.result).append(".sort(").append(comparator(rec, sort, s.descending())).append(");\n");
        }
        if (s.limit() > 0) {
            loop.append("if (").append(n.result).append(".size() > ").append(s.limit()).append(") {\n    ")
                    .append(n.result).append(" = ").append(n.result).append(".subList(0, ").append(s.limit()).append(");\n}\n");
        }
        loop.append("show(").append(n.result).append(");\n");
        return new Code(lambda.toString(), loop.toString());
    }

    /** 묶지 않은 전체 집계 한 값. */
    private static void total(Agg agg, Field f, String rec, String v, StringBuilder chain, StringBuilder head, StringBuilder guards,
                              String variable, Names n, StringBuilder lambda, StringBuilder loop) {
        String forHead = "for (" + rec + " " + v + " : " + variable + ") {\n" + guards;
        loop.append(head);
        switch (agg) {
            case COUNT -> {
                lambda.append("long ").append(n.result).append(" = ").append(chain).append("\n        .count();\n");
                loop.append("long ").append(n.result).append(" = 0;\n").append(forHead).append("    ").append(n.result).append("++;\n}\n");
            }
            case AVG -> {
                lambda.append("double ").append(n.result).append(" = ").append(chain).append("\n        .mapToDouble(")
                        .append(toDouble(rec, v, f)).append(")\n        .average()\n        .orElse(0);\n");
                loop.append("DoubleSummaryStatistics ").append(n.stats).append(" = new DoubleSummaryStatistics();\n").append(forHead)
                        .append("    ").append(n.stats).append(".accept(").append(doubleOf(v, f)).append(");\n}\n")
                        .append("double ").append(n.result).append(" = ").append(n.stats).append(".getAverage();\n");
            }
            case SUM -> {
                switch (f.kind()) {
                    case DECIMAL -> {
                        lambda.append("BigDecimal ").append(n.result).append(" = ").append(chain).append("\n        .map(").append(ref(rec, f))
                                .append(")\n        .reduce(BigDecimal.ZERO, BigDecimal::add);\n");
                        loop.append("BigDecimal ").append(n.result).append(" = BigDecimal.ZERO;\n").append(forHead).append("    ")
                                .append(n.result).append(" = ").append(n.result).append(".add(").append(get(v, f)).append(");\n}\n");
                    }
                    case DOUBLE, BOXED_DOUBLE -> {
                        lambda.append("double ").append(n.result).append(" = ").append(chain).append("\n        .mapToDouble(")
                                .append(ref(rec, f)).append(")\n        .sum();\n");
                        loop.append("DoubleSummaryStatistics ").append(n.stats).append(" = new DoubleSummaryStatistics();\n").append(forHead)
                                .append("    ").append(n.stats).append(".accept(").append(get(v, f)).append(");\n}\n")
                                .append("double ").append(n.result).append(" = ").append(n.stats).append(".getSum();\n");
                    }
                    default -> {
                        boolean isLong = f.kind() == Kind.LONG || f.kind() == Kind.BOXED_LONG;
                        String type = isLong ? "long" : "int";
                        lambda.append(type).append(" ").append(n.result).append(" = ").append(chain).append("\n        .")
                                .append(isLong ? "mapToLong(" : "mapToInt(").append(ref(rec, f)).append(")\n        .sum();\n");
                        loop.append(type).append(" ").append(n.result).append(" = 0;\n").append(forHead).append("    ")
                                .append(n.result).append(" += ").append(get(v, f)).append(";\n}\n");
                    }
                }
            }
            default -> {
                // 최대 · 최소: 빈 값(null)은 건너뛰고, 값이 하나도 없으면 null
                String type = boxed(f);
                boolean max = agg == Agg.MAX;
                boolean nullable = !f.kind().primitive();
                lambda.append(type).append(" ").append(n.result).append(" = ").append(chain).append("\n        .map(").append(ref(rec, f)).append(")")
                        .append(nullable ? "\n        .filter(Objects::nonNull)" : "")
                        .append("\n        .").append(max ? "max" : "min").append("(Comparator.naturalOrder())\n        .orElse(null);\n");
                loop.append(type).append(" ").append(n.result).append(" = null;\n").append(forHead)
                        .append("    ").append(type).append(" ").append(n.value).append(" = ").append(get(v, f)).append(";\n")
                        .append(nullable ? "    if (" + n.value + " == null) {\n        continue;\n    }\n" : "")
                        .append("    if (").append(n.result).append(" == null || ").append(n.value).append(".compareTo(").append(n.result).append(")")
                        .append(max ? " > 0" : " < 0").append(") {\n        ").append(n.result).append(" = ").append(n.value).append(";\n    }\n}\n");
            }
        }
        lambda.append("show(").append(n.result).append(");\n");
        loop.append("show(").append(n.result).append(");\n");
    }

    /** 거르기 조건식(변수 v). EQ · NE 는 객체면 Objects.equals, BigDecimal 은 compareTo(0.0 과 0.00 을 같게). */
    static String condition(Field f, Op op, String raw, String v) {
        String get = get(v, f);
        String lit = op.needsValue() ? literal(f.kind(), raw == null ? "" : raw.strip()) : null;
        Kind k = f.kind();
        switch (op) {
            case EQ, NE: {
                String eq;
                if (k.primitive()) {
                    eq = get + " == " + lit;
                } else if (k == Kind.DECIMAL) {
                    eq = get + " != null && " + get + ".compareTo(" + lit + ") == 0";
                } else {
                    eq = "Objects.equals(" + get + ", " + lit + ")";
                }
                if (op == Op.EQ) {
                    return eq;
                }
                return k.primitive() ? get + " != " + lit : "!(" + eq + ")";
            }
            case CONTAINS:
                return get + " != null && " + get + ".contains(" + lit + ")";
            case STARTS:
                return get + " != null && " + get + ".startsWith(" + lit + ")";
            case ENDS:
                return get + " != null && " + get + ".endsWith(" + lit + ")";
            case EMPTY:
                return k == Kind.STRING ? get + " == null || " + get + ".isBlank()" : get + " == null";
            case NOT_EMPTY:
                return k == Kind.STRING ? get + " != null && !" + get + ".isBlank()" : get + " != null";
            default: {
                String sign = switch (op) {
                    case GT -> ">";
                    case GE -> ">=";
                    case LT -> "<";
                    default -> "<=";
                };
                if (k.primitive()) {
                    return get + " " + sign + " " + lit;
                }
                return get + " != null && " + get + ".compareTo(" + lit + ") " + sign + " 0";
            }
        }
    }

    static String literal(Kind k, String raw) {
        switch (k) {
            case STRING:
                return quote(raw);
            case INT, BOXED_INT:
                // 앞의 0 은 8진수가 되므로 값으로 다시 쓴다
                return String.valueOf(Integer.parseInt(raw));
            case LONG, BOXED_LONG:
                return Long.parseLong(raw) + "L";
            case DOUBLE, BOXED_DOUBLE:
                return raw.contains(".") ? raw : raw + ".0";
            case DECIMAL:
                return "new BigDecimal(" + quote(raw) + ")";
            case DATE:
                return "LocalDate.parse(" + quote(raw) + ")";
            default:
                return raw;
        }
    }

    static String quote(String s) {
        StringBuilder out = new StringBuilder("\"");
        for (char ch : s.toCharArray()) {
            switch (ch) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\t' -> out.append("\\t");
                default -> out.append(ch);
            }
        }
        return out.append('"').toString();
    }

    /** groupingBy 는 묶을 칸이 null 이면 예외를 내므로 for 문도 같은 예외를 낸다. */
    private static String groupKey(String v, Field group) {
        return group.kind().primitive() ? get(v, group) : "Objects.requireNonNull(" + get(v, group) + ", \"element cannot be mapped to a null key\")";
    }

    private static String get(String v, Field f) {
        return v + "." + f.name() + "()";
    }

    private static String ref(String rec, Field f) {
        return rec + "::" + f.name();
    }

    /** 제네릭 꺾쇠에 넣을 형(기본형은 감싼 형, 가변 인자는 배열). */
    private static String boxed(Field f) {
        if (f.kind() != Kind.OTHER) {
            return f.kind().boxed;
        }
        return switch (f.type()) {
            case "char" -> "Character";
            case "short" -> "Short";
            case "byte" -> "Byte";
            case "float" -> "Float";
            default -> f.type().replace("...", "[]");
        };
    }

    private static String valueType(Agg agg, Field f) {
        return switch (agg) {
            case COUNT -> "Long";
            case AVG -> "Double";
            default -> boxed(f);
        };
    }

    /** 합 · 최대 · 최소를 묶음마다 이어 붙이는 함수(람다 toMap · for 문 merge 가 같이 쓴다). */
    private static String merge(Agg agg, Field f) {
        String type = boxed(f);
        boolean primitiveMath = type.equals("Integer") || type.equals("Long") || type.equals("Double");
        return switch (agg) {
            case SUM -> type.equals("BigDecimal") ? "BigDecimal::add" : type + "::sum";
            case MAX -> primitiveMath ? "Math::max" : type.equals("BigDecimal") ? "BigDecimal::max" : "BinaryOperator.maxBy(Comparator.naturalOrder())";
            default -> primitiveMath ? "Math::min" : type.equals("BigDecimal") ? "BigDecimal::min" : "BinaryOperator.minBy(Comparator.naturalOrder())";
        };
    }

    private static String toDouble(String rec, String v, Field f) {
        return f.kind() == Kind.DECIMAL ? v + " -> " + v + "." + f.name() + "().doubleValue()" : rec + "::" + f.name();
    }

    private static String doubleOf(String v, Field f) {
        return f.kind() == Kind.DECIMAL ? get(v, f) + ".doubleValue()" : get(v, f);
    }

    /** 한 칸 정렬. 기본형은 comparingInt 등, 객체는 null 을 뒤로 보낸다(내림이어도 null 은 뒤). */
    static String comparator(String rec, Field f, boolean descending) {
        String ref = ref(rec, f);
        switch (f.kind()) {
            case INT:
                return "Comparator.comparingInt(" + ref + ")" + (descending ? ".reversed()" : "");
            case LONG:
                return "Comparator.comparingLong(" + ref + ")" + (descending ? ".reversed()" : "");
            case DOUBLE:
                return "Comparator.comparingDouble(" + ref + ")" + (descending ? ".reversed()" : "");
            default:
                return "Comparator.comparing(" + ref + ", Comparator.nullsLast(Comparator." + (descending ? "reverseOrder" : "naturalOrder") + "()))";
        }
    }

    private static String entryComparator(String key, String value, Spec s) {
        String by = KEY.equals(s.sortField()) ? "comparingByKey" : "comparingByValue";
        return "Map.Entry.<" + key + ", " + value + ">" + by + "()" + (s.descending() ? ".reversed()" : "");
    }

    /** 만들 코드의 변수 이름. 준비 칸에 이미 있는 이름이면 뒤에 숫자를 붙인다(같은 main 안이라 겹치면 컴파일 오류). */
    private static final class Names {
        final String element;
        final String result;
        final String grouped;
        final String entries;
        final String seen;
        final String stats;
        final String value;
        final String entry;
        final String first;
        final String next;
        final String key;

        Names(String prep, String element) {
            List<String> taken = new ArrayList<>();
            this.element = free(prep, element, taken);
            entry = free(prep, "entry", taken);
            first = free(prep, "first", taken);
            next = free(prep, "next", taken);
            key = free(prep, "k", taken);
            result = free(prep, "result", taken);
            grouped = free(prep, "grouped", taken);
            entries = free(prep, "entries", taken);
            seen = free(prep, "seen", taken);
            stats = free(prep, "stats", taken);
            value = free(prep, "value", taken);
        }

        private static String free(String prep, String base, List<String> taken) {
            String name = base;
            for (int i = 2; taken.contains(name) || Pattern.compile("\\b" + name + "\\b").matcher(prep).find(); i++) {
                name = base + i;
            }
            taken.add(name);
            return name;
        }
    }
}
