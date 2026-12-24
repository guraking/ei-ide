package ei.db.front;

import ei.db.front.FixSpot.Kind;
import ei.db.front.FixSpot.Side;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 고칠 내용(사용자가 적은 문장)과 가까운 곳부터 줄 세우고, 문장에 나온 필드가 빠진 곳을 찾고, AI 에게 번호로 고르게 묻는 글과 그 답을 읽는다.
 * 화면 라벨과 필드 이름의 짝(「담당자 이메일」 = managerEmail)으로 한글 문장을 필드 이름까지 잇는다. IntelliJ 클래스를 쓰지 않는다.
 */
public final class FixRank {
  private FixRank() {}

  /** 줄 세운 한 줄. spot 은 받은 목록의 자리, missing 은 있어야 하는데 없는 필드들, conditions 는 조회 쿼리에 없는 검색 조건들, present 는 있는 필드들. */
  public record Row(int spot, int score, List<String> missing, List<String> conditions, List<String> present) {
    /** 고칠 것이 있는 곳인가. */
    public boolean lacks() { return !missing.isEmpty() || !conditions.isEmpty(); }
  }

  /** AI 가 고른 것. number 는 1부터. */
  public record Pick(int number, String why) {}

  /** AI 에게 보낼 글. */
  public record Prompt(String system, String user) {}

  private static final int NAME_HIT = 3;
  private static final int SOURCE_HIT = 1;
  private static final int WORD_WEIGHT = 2;
  private static final int FIELD_WEIGHT = 3;
  private static final int MISSING_BONUS = 12;
  private static final int VERB_FITS = 5;
  private static final int VERB_DIFFERS = -3;
  private static final int MAX_FIELDS = 5;
  private static final int MIN_LABEL = 2;

  /** AI 에게 이름을 보내는 곳 수. */
  static final int ASK_SPOTS = 40;
  /** 소스까지 보내는 글자 수(모두 · 한 곳). 노트북에서 읽는 시간이 이 길이에 비례한다. */
  static final int ASK_SOURCE = 9_000;
  static final int ASK_SOURCE_MANY = 16_000;
  static final int ASK_PIECE = 2_500;

  /** 고칠 내용에 흔히 나오지만 어디를 고칠지 알려 주지 않는 말. */
  private static final Set<String> STOP = Set.of("추가", "수정", "변경", "해줘", "해주세요", "고쳐줘", "고쳐", "화면", "버튼", "같이", "그리고", "하게", "되게", "하도록", "되도록",
      "필드", "칼럼", "컬럼", "항목", "파라미터", "테이블", "쿼리", "이거", "여기", "있는", "없는", "때", "할때", "다음", "에서", "으로", "넣어줘", "빼줘", "바꿔줘", "합니다", "주세요", "싶어",
      "the", "and", "for", "with", "add", "please", "when", "from", "into");

  /** 한글 낱말 끝의 조사 · 어미. */
  private static final Pattern PARTICLE = Pattern.compile("(?:에서는|에서도|으로는|까지|부터|에서|에게|으로|이랑|하고|처럼|보다|할때|할|한|하|을|를|이|가|은|는|에|로|와|과|도|만|의|된|되|될)$");

  private enum Verb { WRITE, READ, REMOVE }

  private static final Map<Verb, List<String>> SAID = Map.of(
      Verb.WRITE, List.of("저장", "등록", "입력", "넣", "보내", "넘겨", "넘기", "전달", "insert", "save", "update"),
      Verb.READ, List.of("조회", "검색", "목록", "보이", "보여", "표시", "나오", "출력", "select", "search"),
      Verb.REMOVE, List.of("삭제", "지우", "지워", "제거", "delete"));
  private static final Map<Verb, Set<String>> NAMED = Map.of(
      Verb.WRITE, Set.of("save", "insert", "create", "add", "register", "reg", "update", "modify", "merge", "upsert", "store", "set"),
      Verb.READ, Set.of("get", "select", "find", "search", "list", "load", "read", "fetch", "detail", "view", "count"),
      Verb.REMOVE, Set.of("delete", "remove", "del", "purge", "drop"));

  /** 조회 결과가 아니라 조회 조건을 고치려는 말. */
  private static final Pattern CONDITION = Pattern.compile("조건|검색|필터|search|filter|condition", Pattern.CASE_INSENSITIVE);
  /** 「결제조건 · 무조건」 은 조회 조건이 아니다. */
  private static final Pattern ONLY_CONDITION = Pattern.compile("(?:검색|조회|필터)\\s*조건|(?<![가-힣])조건(?:에|으로)|^\\s*조건");
  /** 「이메일로 검색되게 · 검색 추가」. 「조회하면 · 조회할 때 · 새로 조회 · 검색 가능한 목록」 은 때나 모양을 말하는 것이라 아니다. */
  private static final Pattern SEARCH_BY = Pattern.compile("(?<!(?<![가-힣])[새바따서별])로도?\\s*(?:검색|조회|필터|찾)(?!하면|할\\s*때|한|해서|했|하는|되는|된|하고\\s*(?!싶)|\\s*시(?![가-힣]))"
      + "|(?:검색|필터)(?:도|이|을|를)?\\s*(?:추가|넣|가능(?!한)|되게|되도록|되면|할\\s*수|하게|하도록|하고\\s*싶|해\\s*[줘주]|기능|항목|[.!]*$)");
  /** 저장하라는 말. 등록자 · 등록일 같은 필드 이름은 아니다. */
  private static final Pattern STORE = Pattern.compile("저장(?!소|일|위치)|등록(?!자|일|번호|증|여부|상태|시간|시각|처)|insert|save|update(?!d)", Pattern.CASE_INSENSITIVE);
  /** 화면에 보이라는 말. 노출여부 같은 필드 이름은 아니다. */
  private static final Pattern TO_SHOW = Pattern.compile("(?:표시|출력|노출)(?!\\s*여부)|보이|보여|나오|나타|내려|결과|목록에(?!서)(?:(?!검색|필터|조건).)*(?:추가|넣)|(?:컬럼|칼럼)[을도]?\\s*(?:추가|넣)");

  /** 조회 조건만 고치라는 말인가. 조회 결과 · 저장하는 값은 그대로다. */
  private static boolean onlyCondition(String request) {
    return ONLY_CONDITION.matcher(request).find()
        || SEARCH_BY.matcher(request.strip()).find() && !TO_SHOW.matcher(request).find() && !STORE.matcher(request).find();
  }

  /** 필드 이름을 견줄 때의 모양: ORDER_NO · orderNo · order-no → orderno. */
  public static String key(String name) { return name.replaceAll("[_\\-$]", "").toLowerCase(Locale.ROOT); }

  /** 글에 든 이름들을 {@link #key} 로. */
  public static Set<String> keys(CharSequence text) {
    Set<String> out = new LinkedHashSet<>();
    Matcher m = NAME.matcher(text);
    while (m.find()) out.add(key(m.group()));
    return out;
  }

  private static final Pattern NAME = Pattern.compile("[A-Za-z_$][\\w$]*");
  private static final Pattern ACCESSOR = Pattern.compile("(?:get|set|is)([A-Z]\\w*)");
  private static final Pattern SETTER = Pattern.compile("\\.\\s*set([A-Z]\\w*)\\s*\\(");
  private static final Pattern CALL = Pattern.compile("\\.\\s*([a-z]\\w*)\\s*\\(");
  private static final Pattern BUILDER = Pattern.compile("\\b(?:builder|toBuilder)\\s*\\(");
  /** 매퍼 SQL 의 #{dto.buyerName, jdbcType=VARCHAR} · ${buyerName}. */
  private static final Pattern BIND = Pattern.compile("[#$]\\{\\s*(?:\\w+\\.)*(\\w+)");

  /** 매퍼 SQL 이 값을 받는 이름들. */
  public static Set<String> binds(CharSequence sql) { return found(BIND, sql); }

  private static final Pattern COLLECTION = Pattern.compile("\\bcollection\\s*=\\s*[\"'](?:\\w+\\.)*(\\w+)");
  private static final Pattern BIND_VALUE = Pattern.compile("<bind\\b[^>]*?\\bvalue\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')");

  /** 조회 쿼리가 검색 조건으로 받는 이름들: #{} 와 foreach 의 collection, bind 의 value 에 나온 이름. */
  static Set<String> conditions(CharSequence sql) {
    Set<String> out = binds(sql);
    out.addAll(found(COLLECTION, sql));
    Matcher m = BIND_VALUE.matcher(sql);
    while (m.find()) out.addAll(keys(m.group(1) != null ? m.group(1) : m.group(2)));
    return out;
  }

  /** 자바 코드가 다른 객체에 옮겨 담는 필드 이름들: setXxx( · 빌더의 .xxx(. */
  public static Set<String> copied(CharSequence java) {
    Set<String> out = found(SETTER, java);
    if (BUILDER.matcher(java).find()) out.addAll(found(CALL, java));
    return out;
  }

  /** 자바 코드에 나온 이름들. getEmail · setEmail 은 email 로도 넣는다. */
  public static Set<String> javaNames(CharSequence java) {
    Set<String> out = keys(java);
    out.addAll(found(ACCESSOR, java));
    return out;
  }

  private static Set<String> found(Pattern p, CharSequence text) {
    Set<String> out = new LinkedHashSet<>();
    Matcher m = p.matcher(text);
    while (m.find()) out.add(key(m.group(1)));
    return out;
  }

  // ---------------------------------------------------------------- 라벨과 필드

  private static final List<String> LABEL_ATTRS = List.of("label", "title", "header", "headername", "placeholder", "text");
  private static final List<String> FIELD_ATTRS = List.of("v-model", "name", "field", "prop", "data-index", "dataindex", "property", "path", "th:field", "id");
  /** 글이 라벨이고 값은 다음 태그에 있는 태그들. */
  private static final Set<String> CELL_LABELS = Set.of("label", "th", "dt");
  private static final int NEAR_TAGS = 4;

  private static final String KOREAN = "[^'\"`\\n]*[가-힣][^'\"`\\n]*";
  /** { headerName: "이메일", field: "email" } · { label: t("k", "이메일"), key: "email" }. 어느 쪽이 먼저든 된다. */
  private static final Pattern LABEL_KEY = Pattern.compile("\\b(?:headerName|header|label|title|text|caption|name)\\s*:[^,;{}\\n]*(?:,\\s*)?['\"`](" + KOREAN + ")['\"`]");
  private static final Pattern FIELD_KEY = Pattern.compile("\\b(?:field|prop|name|key|dataIndex|colId|id|data|dataField|accessorKey|index)\\s*:\\s*['\"]([A-Za-z_]\\w*(?:\\.\\w+)*)['\"]");
  /** 매퍼 SQL 의 「A.EMAIL AS MANAGER_EMAIL /* 이메일 *&#47;」 · 「-- 이메일」. */
  private static final Pattern SQL_COMMENT = Pattern.compile("([A-Za-z_][\\w$]*)[ \\t]*,?[ \\t]*(?:/\\*[ \\t]*([^*\\n]*[가-힣][^*\\n]*)\\*/|--[ \\t]*([^\\n]*[가-힣][^\\n]*))");

  /** 화면 파일의 라벨 → 필드 이름들. */
  public static Map<String, Set<String>> labels(FrontDoc d) {
    Map<String, Set<String>> out = new LinkedHashMap<>();
    for (int i = 0; i < d.tags.size(); i++) {
      FrontDoc.Tag t = d.tags.get(i);
      String label = labelOf(d, t);
      if (label.isEmpty()) continue;
      String field = fieldOf(t);
      // <label>이메일</label><input name="email"> · <form-item label="이메일"><input v-model="form.email"></form-item>
      for (int k = i + 1; field.isEmpty() && k < d.tags.size() && k <= i + NEAR_TAGS; k++) {
        if (!labelOf(d, d.tags.get(k)).isEmpty() && d.tags.get(k).from() >= t.end()) break;
        field = fieldOf(d.tags.get(k));
      }
      // 조회 모드처럼 값을 글로만 보이는 항목: <form-item label="요청번호">{{ form.requestNo }}</form-item>
      if (field.isEmpty()) {
        int to = t.end();
        // <th>제목</th><td>${vo.title}</td>
        for (int k = i + 1; to == t.end() && CELL_LABELS.contains(t.name().toLowerCase(Locale.ROOT)) && k < d.tags.size(); k++) if (d.tags.get(k).from() >= t.end()) to = d.tags.get(k).end();
        Matcher shown = SHOWN.matcher(d.text).region(t.openEnd(), Math.max(t.openEnd(), Math.min(to, d.text.length())));
        if (shown.find()) field = shown.group(1);
      }
      if (!field.isEmpty()) put(out, label, field);
    }
    Matcher l = LABEL_KEY.matcher(d.text);
    while (l.find()) {
      int[] block = block(d.text, l.start());
      if (block == null) continue;
      Matcher f = FIELD_KEY.matcher(d.text).region(block[0], block[1]);
      while (f.find()) {
        // name: "이메일" 자신이나 안쪽 객체의 것은 아니다.
        if (f.start() == l.start() || !same(block, block(d.text, f.start()))) continue;
        put(out, l.group(1), f.group(1));
        break;
      }
    }
    return out;
  }

  /** 매퍼 SQL 의 주석을 단 칼럼들. */
  public static Map<String, Set<String>> sqlLabels(CharSequence sql) {
    Map<String, Set<String>> out = new LinkedHashMap<>();
    Matcher m = SQL_COMMENT.matcher(sql);
    while (m.find()) put(out, m.group(2) != null ? m.group(2) : m.group(3), m.group(1));
    return out;
  }

  public static void put(Map<String, Set<String>> labels, String label, String field) {
    String l = label.replaceAll("[*:()\\[\\]]", " ").replaceAll("\\s+", " ").trim();
    String f = field.substring(field.lastIndexOf('.') + 1);
    if (l.length() >= MIN_LABEL && l.length() <= 30 && NAME.matcher(f).matches()) labels.computeIfAbsent(l, k -> new LinkedHashSet<>()).add(f);
  }

  private static String labelOf(FrontDoc d, FrontDoc.Tag t) {
    for (FrontDoc.Attr a : t.attrs()) {
      String n = a.name().toLowerCase(Locale.ROOT).replaceFirst("^(?::|v-bind:)", "").replace("-", "");
      if (!LABEL_ATTRS.contains(n)) continue;
      // :label="$t('k', '이메일')" 은 한글 문자열만.
      Matcher m = KOREAN_TEXT.matcher(a.value());
      String v = a.name().startsWith(":") || a.name().startsWith("v-bind") || a.value().startsWith("{") ? m.find() ? m.group(1) : defined(d.text, a.value()) : a.value();
      if (hangul(v)) return v;
    }
    String n = t.name().toLowerCase(Locale.ROOT);
    if (!CELL_LABELS.contains(n)) return "";
    String inner = FrontFlow.visible(d.text.substring(t.openEnd(), Math.max(t.openEnd(), Math.min(t.end(), d.text.length()))));
    return hangul(inner) ? inner : "";
  }

  /** :label="label.email" 의 email 을 같은 파일에서 정한 한글 글(email: t("k", "이메일") · email: "이메일"). 없으면 빈 글. */
  private static String defined(String text, String expression) {
    String e = expression.replaceAll("[{}\\s]", "");
    if (!DOTTED.matcher(e).matches()) return "";
    Matcher m = Pattern.compile("\\b" + Pattern.quote(e.substring(e.lastIndexOf('.') + 1)) + "\\s*[:=]\\s*(?:[\\w$.]+\\(\\s*(?:['\"`][^'\"`\\n]*['\"`]\\s*,\\s*)?)?['\"`](" + KOREAN + ")['\"`]").matcher(text);
    return m.find() ? m.group(1) : "";
  }

  /** 값을 그대로 보이는 식 {{ form.email }} · {form.email} · ${vo.email} 의 마지막 이름. */
  private static final Pattern SHOWN = Pattern.compile("\\{\\s*[A-Za-z_$][\\w$]*\\??(?:\\.\\w+\\??)*\\.(\\w+)\\s*\\}");
  private static final Pattern DOTTED = Pattern.compile("[A-Za-z_$][\\w$]*(?:\\.[A-Za-z_$][\\w$]*)*");
  private static final Pattern KOREAN_TEXT = Pattern.compile("['\"`](" + KOREAN + ")['\"`]");

  private static String fieldOf(FrontDoc.Tag t) {
    for (String want : FIELD_ATTRS) {
      for (FrontDoc.Attr a : t.attrs()) {
        String n = a.name().toLowerCase(Locale.ROOT);
        if (!n.equals(want) && !n.startsWith(want + ":") && !n.startsWith(want + ".")) continue;
        String v = a.value().replaceAll("[*${}]", "").replaceFirst("(?:\\.value)$", "").trim();
        String last = v.substring(v.lastIndexOf('.') + 1);
        if (NAME.matcher(last).matches()) return last;
      }
    }
    return "";
  }

  /** at 을 담은 가장 안쪽 { } 의 안. 없거나 너무 크면 null. */
  private static int[] block(String s, int at) {
    int depth = 0;
    int from = -1;
    for (int i = at - 1; i >= 0 && i > at - MAX_BLOCK; i--) {
      char c = s.charAt(i);
      if (c == '}') depth++;
      if (c == '{' && depth-- == 0) {
        from = i + 1;
        break;
      }
    }
    if (from < 0) return null;
    depth = 0;
    for (int i = at; i < s.length() && i < at + MAX_BLOCK; i++) {
      char c = s.charAt(i);
      if (c == '{') depth++;
      if (c == '}' && depth-- == 0) return new int[]{from, i};
    }
    return null;
  }

  private static final int MAX_BLOCK = 1_500;

  private static boolean same(int[] a, int[] b) { return b != null && a[0] == b[0] && a[1] == b[1]; }

  private static boolean hangul(String s) { return s.codePoints().anyMatch(c -> c >= 0xAC00 && c <= 0xD7A3); }

  // ---------------------------------------------------------------- 문장 읽기

  /** 문장이 가리키는 필드들: 문장에 라벨이 그대로 나온 필드(긴 라벨 먼저)와 문장에 적은 영문 이름. known 은 소스에 있는 이름들(key). */
  public static List<String> fields(String request, Map<String, Set<String>> labels, Set<String> known) {
    List<String> out = new ArrayList<>();
    Set<String> seen = new LinkedHashSet<>();
    Set<String> named = new LinkedHashSet<>();
    for (Set<String> one : labels.values()) for (String f : one) named.add(key(f));
    Matcher m = NAME.matcher(request);
    while (m.find()) {
      String n = m.group();
      if (code(request, m, named)) continue;
      if (n.length() > 2 && !STOP.contains(n.toLowerCase(Locale.ROOT)) && (known.contains(key(n)) || !n.equals(n.toLowerCase(Locale.ROOT)) && !n.equals(n.toUpperCase(Locale.ROOT)) || n.indexOf('_') > 0) && seen.add(key(n))) out.add(n);
    }
    String said = request.replaceAll("\\s+", "");
    List<String> hits = new ArrayList<>();
    for (String l : labels.keySet()) if (said.contains(l.replace(" ", "")) && !STOP.contains(l)) hits.add(l);
    hits.sort(Comparator.comparingInt((String l) -> -l.replace(" ", "").length()));
    for (String l : hits) {
      String flat = l.replace(" ", "");
      // 「담당자 이메일」 이 맞았으면 그 자리의 「이메일」 · 「담당자」 는 다른 필드다.
      if (!said.contains(flat)) continue;
      said = said.replace(flat, "\n");
      // 화면 · DTO 의 필드를 알면 쿼리 주석의 칼럼 이름(MGR_EMAIL)은 같은 것을 달리 적은 이름이다.
      boolean field = false;
      for (String f : labels.get(l)) field |= !column(f);
      for (String f : labels.get(l)) if (!(field && column(f)) && seen.add(key(f))) out.add(f);
    }
    return out.size() > MAX_FIELDS ? new ArrayList<>(out.subList(0, MAX_FIELDS)) : out;
  }

  /** 필드가 아니라 코드를 적은 말인가: 클래스 이름(EventUtil), 점으로 이은 이름의 앞쪽(order.saved 의 order), 부르는 메서드(util.send(), send()). named 는 라벨이 붙은 필드들(key): 첫 글자를 대문자로 적었어도 필드다. */
  private static boolean code(String request, Matcher m, Set<String> named) {
    if (CLASS_NAME.matcher(m.group()).matches() && !named.contains(key(m.group()))) return true;
    String rest = request.substring(m.end());
    // orderVO.managerEmail(담당자 이메일) 의 괄호는 설명이다.
    return DOT_NAME.matcher(rest).lookingAt() || rest.startsWith("()") || rest.length() > 1 && rest.charAt(0) == '(' && !hangul(rest.substring(1, 2)) && m.start() > 0 && request.charAt(m.start() - 1) == '.';
  }

  private static final Pattern CLASS_NAME = Pattern.compile("[A-Z][A-Za-z0-9$]*[a-z][A-Za-z0-9$]*");
  private static final Pattern DOT_NAME = Pattern.compile("\\.[A-Za-z_]");

  private static boolean column(String name) { return name.equals(name.toUpperCase(Locale.ROOT)); }

  /** 필드들이 바탕(컨트롤러가 받는 · 돌려주는 필드들)과 같은 값을 다루는 것이면 true. 이력 · 로그처럼 다른 값을 다루는 클래스를 「빠짐」 으로 보지 않게 한다. */
  public static boolean related(Set<String> fields, Set<String> base) {
    if (base.isEmpty()) return true;
    int same = 0;
    for (String f : fields) if (base.contains(f)) same++;
    return same >= Math.min(RELATED, Math.max(1, (Math.min(fields.size(), base.size()) + 1) / 2));
  }

  private static final int RELATED = 3;

  /** 할 일 하나와 그것이 가리키는 필드들. */
  public record Task(String text, List<String> fields) {}

  /** 고칠 내용을 할 일마다 나누고 필드를 찾는다. 「목록에도 보이고」 처럼 앞 할 일에 이어 적은 말은 앞의 필드를 잇는다. 빈 글이면 빈 할 일 하나. */
  public static List<Task> tasks(String request, Map<String, Set<String>> labels, Set<String> known) {
    List<Task> out = new ArrayList<>();
    List<String> before = List.of();
    boolean counting = COUNTING.matcher(request).find();
    for (FixTasks.Task t : FixTasks.split(request)) {
      if (counting && !ADDS.matcher(t.text()).find() && (COUNTING.matcher(t.text()).find() || !LACKS.matcher(t.text()).find())) {
        out.add(new Task(t.text(), List.of()));
        continue;
      }
      List<String> fields = fields(t.text(), labels, known);
      if (fields.isEmpty() && t.follows()) fields = before;
      if (!fields.isEmpty()) before = fields;
      out.add(new Task(t.text(), fields));
    }
    return out.size() > 1 ? out : List.of(new Task(request, out.isEmpty() ? fields(request, labels, known) : out.get(0).fields()));
  }

  /** 세는 법을 고치는 말. 여기 나온 「대표품번 · 상태」 는 세는 기준이지 새로 넣을 필드가 아니다. */
  private static final Pattern COUNTING = Pattern.compile("집계|합산|합계|카운트|건수|(?<![A-Za-z])count(?![A-Za-z])|(?<![가-힣])(?:센다|세어|세야|세도록|세게|세지)", Pattern.CASE_INSENSITIVE);
  private static final Pattern ADDS = Pattern.compile("추가|넣|보이|보여|표시|노출|출력|나오게|나와야|검색|필터|저장(?!소)|(?:필드|칼럼|컬럼|항목)(?:도|을|를)");
  /** 「이메일이 누락됨」 은 필드의 일이고 「집계 누락」 은 세는 법의 일이라, 세는 말이 없는 할 일에서만 본다. */
  private static final Pattern LACKS = Pattern.compile("누락|빠[져졌진]|안\\s*(?:나[오옴와왔]|보|들어)|없[음다어]|입력|수정|등록");

  /** 할 일마다 줄 세운 것({@link #rank})을 한 줄 목록으로: 어느 할 일에서든 앞에 나온 곳이 앞이다. */
  public static List<Row> merge(List<List<Row>> byTask) {
    if (byTask.size() == 1) return byTask.get(0);
    Map<Integer, Row> rows = new LinkedHashMap<>();
    Map<Integer, Integer> first = new LinkedHashMap<>();
    for (List<Row> one : byTask) {
      for (int i = 0; i < one.size(); i++) {
        Row r = one.get(i);
        // 앞 할 일에 맞는 곳이 없으면 그 할 일의 차례는 뜻이 없다.
        first.merge(r.spot(), r.score() > 0 ? i : one.size() + i, Math::min);
        rows.merge(r.spot(), r, (a, b) -> new Row(a.spot(), Math.max(a.score(), b.score()), both(a.missing(), b.missing()), both(a.conditions(), b.conditions()), both(a.present(), b.present())));
      }
    }
    List<Row> out = new ArrayList<>(rows.values());
    out.sort(Comparator.comparingInt((Row r) -> r.lacks() ? 0 : 1).thenComparingInt(r -> first.get(r.spot())).thenComparingInt(r -> -r.score()));
    return out;
  }

  private static List<String> both(List<String> a, List<String> b) {
    Set<String> out = new LinkedHashSet<>(a);
    out.addAll(b);
    return new ArrayList<>(out);
  }

  /** 문장의 낱말들(조사 · 흔한 말을 뺀 것, 소문자). */
  static List<String> words(String request) {
    Set<String> out = new LinkedHashSet<>();
    for (String w : request.toLowerCase(Locale.ROOT).split("[^0-9a-z가-힣_]+")) {
      String s = w;
      if (hangul(s)) {
        Matcher m = PARTICLE.matcher(s);
        if (m.find() && m.start() >= 2) s = s.substring(0, m.start());
      }
      if (s.length() >= 2 && !STOP.contains(s) && !STOP.contains(w)) out.add(s);
    }
    return new ArrayList<>(out);
  }

  private static Set<Verb> verbs(String request) {
    Set<Verb> out = new LinkedHashSet<>();
    String low = request.toLowerCase(Locale.ROOT);
    for (Verb v : Verb.values()) for (String s : SAID.get(v)) if (low.contains(s)) out.add(v);
    return out;
  }

  // ---------------------------------------------------------------- 줄 세우기

  /** 문장과 가까운 곳부터. 문장이 비었으면 받은 차례 그대로. */
  public static List<Row> rank(String request, List<FixSpot> spots, List<String> fields) {
    List<Row> out = new ArrayList<>();
    List<String> words = words(request);
    Set<Verb> verbs = verbs(request);
    // 「검색 필터 넣어줘」 의 「넣」 은 저장하라는 말이 아니다.
    if (onlyCondition(request) && !STORE.matcher(request).find()) verbs.remove(Verb.WRITE);
    Verb verb = verbs.size() == 1 ? verbs.iterator().next() : null;
    Map<String, Set<Integer>> lacking = new LinkedHashMap<>();
    for (String f : fields) lacking.put(f, lacking(f, spots, verb, request));
    boolean condition = onlyCondition(request);
    for (int i = 0; i < spots.size(); i++) {
      FixSpot s = spots.get(i);
      List<String> missing = new ArrayList<>();
      List<String> present = new ArrayList<>();
      Set<String> compared = compared(s, condition);
      Set<String> names = fields.isEmpty() ? Set.of() : compared != null ? compared : keys(s.source());
      for (String f : fields) {
        if (names.contains(key(f))) present.add(f);
        else if (lacking.get(f).contains(i)) missing.add(f);
      }
      int score = 0;
      if (!request.isBlank()) {
        String head = (s.name() + " " + s.about()).toLowerCase(Locale.ROOT);
        String body = s.source().toLowerCase(Locale.ROOT);
        for (String w : words) score += WORD_WEIGHT * (head.contains(w) ? NAME_HIT : body.contains(w) ? SOURCE_HIT : 0);
        score += FIELD_WEIGHT * present.size();
        score += MISSING_BONUS * missing.size();
        if (verb != null) score += verbFits(s, verb);
        score -= s.depth();
      }
      boolean where = condition && s.kind() == Kind.SELECT;
      out.add(new Row(i, score, where ? List.of() : missing, where ? missing : List.of(), present));
    }
    out.sort(Comparator.comparingInt((Row r) -> -r.score()));
    return out;
  }

  /** 필드가 있는지 견줄 이름들. 검색 조건을 고치는 말이면 조회 쿼리는 받는 이름({@link #conditions})을 본다. 알 수 없으면 null. */
  private static Set<String> compared(FixSpot s, boolean condition) { return condition && s.kind() == Kind.SELECT ? conditions(s.source()) : s.fields(); }

  /**
   * 필드가 있어야 하는데 없는 곳들. 한 번에 여러 테이블을 저장하는 API 에서 다른 테이블의 DTO · 쿼리까지 「없음」 으로 보지 않게,
   * 그 필드와 같이 다니는 필드들({@link #siblings})을 가장 많이 가진 곳과 그 절반은 가진 곳만 남긴다.
   * 등록자 · 등록일처럼 여러 곳에 다 있는 필드는 그만큼 적게 친다.
   */
  private static Set<Integer> lacking(String field, List<FixSpot> spots, Verb verb, String request) {
    Map<Integer, Double> shared = new LinkedHashMap<>();
    Map<String, Integer> spread = new LinkedHashMap<>();
    boolean condition = onlyCondition(request);
    for (String f : siblings(field, spots)) for (FixSpot s : spots) {
      Set<String> names = compared(s, condition);
      if (names != null && names.contains(f)) spread.merge(f, 1, Integer::sum);
    }
    // 필드가 많은 DTO 때문에 조건이 두세 개뿐인 목록 쿼리가 밀리지 않게 쿼리의 조건은 쿼리끼리 견준다.
    double best = 0;
    double bestWhere = 0;
    for (int i = 0; i < spots.size(); i++) {
      FixSpot s = spots.get(i);
      Set<String> names = compared(s, condition);
      boolean where = condition && s.kind() == Kind.SELECT;
      if (names == null || !condition && names.contains(key(field)) || !sideFits(where ? Side.CONDITION : s.side(), verb, request)) continue;
      double n = 0;
      for (Map.Entry<String, Integer> f : spread.entrySet()) if (names.contains(f.getKey())) n += 1.0 / f.getValue();
      // 같이 검색하는 조건이 하나도 없는 쿼리는 목록 조회인지 알 수 없다.
      if (where && n == 0) continue;
      if (where) bestWhere = Math.max(bestWhere, n);
      else best = Math.max(best, n);
      // 조건을 이미 받는 곳도 가장 가까운 곳을 정할 때는 센다. 안 그러면 다 고친 뒤에 상관없는 상세 쿼리가 남는다.
      if (!names.contains(key(field))) shared.put(i, n);
    }
    Set<Integer> out = new LinkedHashSet<>();
    for (Map.Entry<Integer, Double> e : shared.entrySet()) if (e.getValue() >= (condition && spots.get(e.getKey()).kind() == Kind.SELECT ? bestWhere : best) / 2) out.add(e.getKey());
    return out;
  }

  /** 화면의 같은 객체(form.email 의 form)나 같은 칼럼 목록, 같은 DTO 에 있는 필드들({@link #key} 모양). */
  static Set<String> siblings(String field, List<FixSpot> spots) {
    Set<String> out = new LinkedHashSet<>();
    for (FixSpot s : spots) {
      if (s.kind() == Kind.DTO && s.fields() != null && s.fields().contains(key(field))) {
        // 안에 든 DTO 의 필드는 빼고 그 클래스에 적힌 것만.
        Set<String> own = keys(s.source());
        if (own.contains(key(field))) for (String f : s.fields()) if (own.contains(f)) out.add(f);
      }
      if (s.kind() != Kind.SCREEN) continue;
      String text = REF_VALUE.matcher(s.source()).replaceAll("");
      Set<String> owners = new LinkedHashSet<>();
      Matcher m = MEMBER.matcher(text);
      while (m.find()) if (m.group(2).equals(field)) owners.add(m.group(1));
      m.reset();
      while (m.find()) if (owners.contains(m.group(1))) out.add(key(m.group(2)));
      Matcher f = FIELD_KEY.matcher(s.source());
      while (f.find()) {
        if (!f.group(1).equals(field)) continue;
        int from = s.source().lastIndexOf('[', f.start());
        int to = s.source().indexOf(']', f.end());
        if (from < 0) continue;
        Matcher column = FIELD_KEY.matcher(s.source()).region(from, to < 0 ? s.source().length() : to);
        while (column.find()) out.add(key(column.group(1)));
      }
    }
    out.remove(key(field));
    return out;
  }

  private static final Pattern REF_VALUE = Pattern.compile("\\.value\\b(?=\\??\\.)");
  /** t("order.status") 같은 다국어 키는 빼고 form.status 만. */
  private static final Pattern MEMBER = Pattern.compile("\\b(?<!\\.)(?<![(,:\\s]['\"`])([A-Za-z_$][\\w$]*)\\??\\.([A-Za-z_$][\\w$]*)");

  /** 그 쪽에 필드가 없으면 고쳐야 하는 문장인가. 지우라는 말이면 없는 것이 맞다. */
  private static boolean sideFits(Side side, Verb verb, String request) {
    if (verb == Verb.REMOVE) return false;
    return switch (side) {
      case NONE -> false;
      case BOTH -> true;
      case CONDITION -> verb != Verb.WRITE && (onlyCondition(request) || CONDITION.matcher(request).find());
      case READ -> sideFits(Side.CONDITION, verb, request) || sideFits(Side.RESPONSE, verb, request);
      // 「검색 조건에 추가」 는 저장하는 값의 일이 아니다.
      case REQUEST -> verb == Verb.WRITE || verb != Verb.READ && !onlyCondition(request);
      case RESPONSE -> verb != Verb.WRITE && !onlyCondition(request);
    };
  }

  private static int verbFits(FixSpot s, Verb verb) {
    Verb of = switch (s.kind()) {
      case SELECT -> Verb.READ;
      case INSERT, UPDATE -> Verb.WRITE;
      case DELETE -> Verb.REMOVE;
      case SCREEN, DTO, REMOTE -> null;
      default -> named(s.name());
    };
    return of == null ? 0 : of == verb ? VERB_FITS : VERB_DIFFERS;
  }

  /** 메서드 이름의 첫 동사. 모르면 null. */
  private static Verb named(String name) {
    for (String w : UrlMatch.words(name.substring(name.lastIndexOf('.') + 1))) {
      for (Verb v : Verb.values()) if (NAMED.get(v).contains(w)) return v;
    }
    return null;
  }

  /** 이름의 동사가 조회인가(findByOrderNo · OrderRepository.getOne). */
  public static boolean reads(String name) { return named(name) == Verb.READ; }

  // ---------------------------------------------------------------- AI

  private static final String SYSTEM = """
      너는 웹 프로젝트의 소스를 잘 아는 개발자다. [요청] 대로 바꾸려면 어디를 고쳐야 하는지 [고칠 수 있는 곳] 의 번호로 고른다.
      규칙:
      - 목록에 있는 번호만 쓴다. 목록에 없는 파일 · 메서드를 지어내지 않는다.
      - 꼭 고쳐야 하는 곳만 고른다. 고치지 않아도 되면 넣지 않는다.
      - 값이 화면에서 테이블까지(또는 테이블에서 화면까지) 지나는 길에서 끊긴 곳을 빠뜨리지 않는다: 화면, 요청 DTO, 서비스에서 옮겨 담는 코드, 쿼리, 응답 DTO.
      - [Moa 가 확인한 것] 은 소스를 읽어 확인한 사실이다.
      답은 고칠 순서대로 한 줄에 하나씩, 아래 모양으로만 쓴다. 다른 글은 쓰지 않는다.
      번호: 무엇을 어떻게 고치는지 한 문장
      고칠 곳이 없으면 「없음」 이라고만 쓴다.
      """;

  /** rows 차례대로 1부터 번호를 붙여 묻는 글. 앞의 곳은 소스까지 보낸다. start 는 시작한 화면 · 버튼 이름. */
  public static Prompt prompt(String request, String start, List<FixSpot> spots, List<Row> rows, List<Task> tasks) {
    StringBuilder b = new StringBuilder("[요청]\n").append(request.trim()).append("\n\n[시작한 곳]\n").append(start).append('\n');
    int n = Math.min(rows.size(), ASK_SPOTS);
    Set<String> fields = new LinkedHashSet<>();
    for (Task t : tasks) fields.addAll(t.fields());
    boolean many = tasks.size() > 1;
    if (many) {
      b.append("\n[할 일] 하나도 빠뜨리지 않는다. 할 일마다 고칠 곳을 고르되, 같은 번호는 한 줄에 모아 쓴다.\n");
      for (Task t : tasks) {
        b.append("- ").append(t.text());
        if (!t.fields().isEmpty()) b.append(" (필드 ").append(String.join(", ", t.fields())).append(')');
        b.append('\n');
      }
    }
    if (!fields.isEmpty()) {
      b.append("\n[Moa 가 확인한 것]\n");
      for (String f : fields) {
        b.append("필드 ").append(f).append(": 있음 ").append(numbers(rows, n, r -> r.present().contains(f))).append(" / 없음 ").append(numbers(rows, n, r -> r.missing().contains(f)));
        String where = numbers(rows, n, r -> r.conditions().contains(f));
        b.append(where.equals("-") ? "" : " / 검색 조건으로 받지 않음 " + where).append('\n');
      }
    }
    b.append("\n[고칠 수 있는 곳]\n");
    for (int i = 0; i < n; i++) {
      FixSpot s = spots.get(rows.get(i).spot());
      b.append(i + 1).append(". ").append(kind(s.kind())).append(' ').append(s.name());
      if (!s.about().isEmpty()) b.append(" — ").append(s.about());
      b.append('\n');
    }
    b.append("\n[소스]\n");
    int left = many ? ASK_SOURCE_MANY : ASK_SOURCE;
    for (int i = 0; i < n && left > 0; i++) {
      String src = spots.get(rows.get(i).spot()).source().strip();
      // 화면 파일에 이미 든 함수는 다시 보내지 않는다.
      if (src.isEmpty() || b.indexOf(src) >= 0) continue;
      String piece = cut(src, Math.min(ASK_PIECE, left));
      b.append("── ").append(i + 1).append("번 ──\n").append(piece).append('\n');
      left -= piece.length();
    }
    return new Prompt(SYSTEM, b.toString());
  }

  private static String numbers(List<Row> rows, int n, Predicate<Row> on) {
    List<String> out = new ArrayList<>();
    for (int i = 0; i < n; i++) if (on.test(rows.get(i))) out.add(String.valueOf(i + 1));
    return out.isEmpty() ? "-" : String.join(", ", out) + "번";
  }

  /** AI 에게 보내는 종류 이름. */
  static String kind(Kind k) {
    return switch (k) {
      case SCREEN -> "[화면]";
      case SCRIPT -> "[화면 함수]";
      case CONTROLLER -> "[컨트롤러]";
      case SERVICE -> "[서비스]";
      case METHOD -> "[메서드]";
      case MAPPER -> "[매퍼]";
      case SELECT -> "[조회 쿼리]";
      case INSERT -> "[등록 쿼리]";
      case UPDATE -> "[수정 쿼리]";
      case DELETE -> "[삭제 쿼리]";
      case REPOSITORY -> "[리포지토리]";
      case DTO -> "[DTO]";
      case REMOTE -> "[다른 서버 호출]";
    };
  }

  private static final Pattern THINK = Pattern.compile("(?s)<think>.*?(?:</think>|$)");
  private static final Pattern PICK = Pattern.compile("^[\\s\\-*•>(\\[「]*(\\d{1,3})\\s*(?:번)?[)\\]」*]*\\s*[:.：)\\-–—]+\\s*(.+)$");
  private static final Pattern ONLY_NUMBERS = Pattern.compile("^[\\s\\[(「]*\\d{1,3}\\s*(?:번)?(?:\\s*[,·、]\\s*\\d{1,3}\\s*(?:번)?)*[\\s\\])」.]*$");

  /** 답에서 고른 번호들. 1..max 밖의 번호와 같은 번호가 또 나온 것은 버린다. */
  public static List<Pick> picks(String answer, int max) {
    Map<Integer, String> out = new LinkedHashMap<>();
    for (String line : THINK.matcher(answer).replaceAll("").split("\\R")) {
      if (ONLY_NUMBERS.matcher(line).matches()) {
        Matcher n = Pattern.compile("\\d+").matcher(line);
        while (n.find()) add(out, n.group(), "", max);
        continue;
      }
      Matcher m = PICK.matcher(line);
      if (m.matches()) add(out, m.group(1), m.group(2).replaceAll("\\*\\*|`", "").trim(), max);
    }
    List<Pick> list = new ArrayList<>();
    for (Map.Entry<Integer, String> e : out.entrySet()) list.add(new Pick(e.getKey(), e.getValue()));
    return list;
  }

  private static void add(Map<Integer, String> out, String number, String why, int max) {
    int n = Integer.parseInt(number);
    if (n >= 1 && n <= max) out.putIfAbsent(n, why);
  }

  /** 「AI 대화」 창에 보내는 질문. */
  public static final String FIX_QUESTION = "위 [요청] 대로 고친 코드를 파일마다 보여 줘. 바뀐 메서드 · 쿼리 · 태그만 통째로 쓰고, 안 바뀐 곳은 쓰지 마. 고칠 곳이 더 필요하면 마지막에 이름만 적어 줘.";

  /** 대화 창에 같이 보내는 소스 글자 수(모두 · 한 곳). */
  private static final int CHAT_TOTAL = 40_000;
  private static final int CHAT_PIECE = 8_000;

  /** 고른 곳들의 소스와 까닭. */
  public static String chat(String request, String start, List<FixSpot> picked, List<String> whys) {
    StringBuilder b = new StringBuilder("[요청]\n").append(request.trim()).append("\n\n[시작한 곳]\n").append(start).append("\n\n");
    for (int i = 0; i < picked.size(); i++) {
      FixSpot s = picked.get(i);
      b.append(kind(s.kind())).append(' ').append(s.name());
      if (!whys.get(i).isEmpty()) b.append("\n고칠 것: ").append(whys.get(i));
      b.append('\n');
      int left = Math.min(CHAT_PIECE, CHAT_TOTAL - b.length());
      String src = s.source().strip();
      if (!src.isEmpty() && b.indexOf(src) >= 0) b.append("(소스는 위에 있음)\n\n");
      else if (left <= 0) b.append("…(길어서 소스는 줄임)\n\n");
      else b.append(cut(src, left)).append("\n\n");
    }
    return b.toString();
  }

  private static String cut(String s, int max) { return s.length() <= max ? s : s.substring(0, max) + "\n…(줄임)"; }

  /** AI 에게 이름을 보낸 곳 수(답의 번호 한도). */
  public static int asked(Collection<Row> rows) { return Math.min(rows.size(), ASK_SPOTS); }
}
