package ei.db.ai;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 소스에서 문제가 되기 쉬운 자리를 코드 모양으로 고른다. AI 에게 같이 보내 하나씩 확인하게 하고, 답에 안 나온 것은 화면에 따로 적는다.
 * 모양만 보므로 앞에서 막고 있는지는 모른다. IntelliJ 클래스를 쓰지 않는다.
 */
public final class AiSpots {
  private AiSpots() {}

  /** 자리 하나. line 은 1부터, method 는 든 메서드 · 쿼리 id(없으면 빈 글), what 은 무엇이 문제가 되는지, key 는 답이 이 자리를 말했는지 보는 낱말들. */
  public record Spot(String path, int line, String method, String what, Pattern key) {
    String file() { return path.substring(path.lastIndexOf('/') + 1); }
  }

  /** 볼 소스. uses(소문자)가 있으면 그 이름의 메서드 · 쿼리만 본다. */
  public record Look(AiLinks.Source source, Set<String> uses) {}

  /** 한 번에 보내는 자리 수. */
  private static final int MOST = 40;
  /** 값을 거르는 코드를 찾는, 앞 글의 길이(글자). */
  private static final int NEAR = 200;
  private static final Pattern BUGS = Pattern.compile("위험|버그|문제|오류|에러|예외|취약|점검|검토|리뷰|결함|이상한|잘못|안전|터지|null|널", Pattern.CASE_INSENSITIVE);

  /** 문제를 찾거나 고쳐 달라는 질문인가. */
  public static boolean wanted(String question) { return BUGS.matcher(question).find(); }

  private static final Pattern SWEEP = Pattern.compile("점검|검토|리뷰|분석|(?:위험|버그|취약|결함|문제|잘못|이상한|안전|오류|에러).{0,15}(?:있|없|찾|봐|확인|알려)", Pattern.CASE_INSENSITIVE);

  /** 문제를 모두 찾아 달라는 질문인가. 한 가지 에러의 원인을 묻는 질문에는 다른 문제를 더 묻지 않는다. */
  public static boolean sweep(String question) { return wanted(question) && SWEEP.matcher(question).find() && !WHY.matcher(question).find(); }
  private static final Pattern WHY = Pattern.compile("왜|원인|이유");

  // ---------------------------------------------------------------- 자바

  private static final Pattern PARSE = Pattern.compile("\\b(?:Integer\\.(?:parseInt|valueOf)|Long\\.(?:parseLong|valueOf)|Double\\.(?:parseDouble|valueOf)|new\\s+BigDecimal)\\s*\\(\\s*(?=[a-zA-Z_])(?!String\\.valueOf)");
  private static final Pattern DIVIDE = Pattern.compile("\\.divide\\s*\\(");
  private static final Pattern SLASH = Pattern.compile("[\\w)]\\s*/\\s*(?!\\d)[a-zA-Z_(]");
  private static final Pattern SAME = Pattern.compile("[!=]=\\s*(?:\"|([A-Za-z_]\\w*)\\b(?!\\s*[.(]))|\"\\s*[!=]=");
  private static final Pattern STRING_FIELD = Pattern.compile("\\bString\\s+(\\w+)\\s*[=;]");
  private static final Pattern FIRST = Pattern.compile("\\.(?:get\\s*\\(\\s*0\\s*\\)|getFirst\\s*\\(\\s*\\)|iterator\\s*\\(\\s*\\)\\s*\\.\\s*next\\s*\\()");
  private static final Pattern DATE_FIELD = Pattern.compile("\\bstatic\\b[^;(]*\\b(?:SimpleDateFormat|DecimalFormat|Calendar)\\s+\\w+\\s*[=;]");
  private static final Pattern CATCH = Pattern.compile("\\bcatch\\s*\\([^)]*\\)\\s*\\{([^{}]*)}");
  private static final Pattern PASSES = Pattern.compile("\\bthrow\\b|\\breturn\\b|\\bcontinue\\b|\\bbreak\\b|=(?!=)");
  private static final Pattern DAO = Pattern.compile("\\b(\\w*(?:[mM]apper|[dD]ao|DAO|[rR]epository))\\s*\\.\\s*(\\w+)\\s*\\(");
  private static final Pattern WRITES = Pattern.compile("(?i)^(?:insert|update|delete|merge|save|remove|add|modify|reg|create|set|upsert).*");
  private static final Pattern LOCAL = Pattern.compile("(?m)^[ \\t]*(?:final\\s+)?([A-Z]\\w*)\\s+(\\w+)\\s*=\\s*(\\w+)\\s*\\.\\s*(\\w+)\\s*\\(");
  private static final Pattern LOOP = Pattern.compile("\\b(?:for|while)\\s*\\(");
  private static final Pattern EACH = Pattern.compile("\\bfor\\s*\\([^:;)]*:\\s*(\\w+)((?:\\s*\\.\\s*get\\w+\\s*\\(\\s*\\))?)\\s*\\)");
  private static final Pattern PUBLIC = Pattern.compile("\\bpublic\\b");
  private static final Pattern TYPED = Pattern.compile("[(,]\\s*(?:@\\w+(?:\\([^)]*\\))?\\s*)*(?:final\\s+)?[\\w<>\\[\\],.? ]+?\\s+(\\w+)\\s*(?=[,)])");

  /** looks 의 차례대로 고른 자리들. all 은 보낸 소스 모두: 파라미터 클래스 · 유틸 · 화면이 보내는 이름을 여기서 견준다. */
  public static List<Spot> find(List<Look> looks, List<AiLinks.Source> all) {
    List<Spot> out = new ArrayList<>();
    for (Look l : looks) {
      AiLinks.Source s = l.source();
      List<Spot> one = new ArrayList<>();
      String ext = s.path().substring(s.path().lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
      if (ext.equals("java")) java(s, all, one);
      else if (ext.equals("xml") && s.text().contains("<mapper")) mapper(s, all, one);
      else if (Set.of("vue", "js", "ts", "jsx", "tsx").contains(ext)) front(s, all, one);
      if (!l.uses().isEmpty()) one.removeIf(x -> !x.method().isEmpty() && !l.uses().contains(x.method().toLowerCase(Locale.ROOT)));
      one.sort(Comparator.comparingInt(Spot::line));
      out.addAll(one);
    }
    return out.size() > MOST ? List.copyOf(out.subList(0, MOST)) : out;
  }

  private static void add(AiLinks.Source s, int at, String what, String key, List<Spot> out) {
    Spot x = new Spot(s.path(), AiLinks.line(s.text(), at), AiLinks.method(s.text(), at), what, Pattern.compile(key, Pattern.CASE_INSENSITIVE));
    for (Spot o : out) if (o.line() == x.line() && o.what().equals(what)) return;
    out.add(x);
  }

  private static void java(AiLinks.Source s, List<AiLinks.Source> all, List<Spot> out) {
    String text = s.text();
    String code = AiMethods.mask(text);
    Matcher m = PARSE.matcher(code);
    while (m.find()) if (!guarded(code, m.start(), m.end())) add(s, m.start(), "숫자로 바꾸는 값이 null · 빈 글 · 콤마 · 소수이면 예외", "parse|valueOf|BigDecimal|NumberFormat|숫자", out);
    m = DIVIDE.matcher(code);
    while (m.find()) {
      String in = code.substring(m.end(), close(code, m.end() - 1));
      add(s, m.start(), in.contains(",") ? "나누는 값이 0 · null 이면 예외" : "나누는 값이 0 · null 이면 예외, 자릿수 · 반올림이 없어 나누어떨어지지 않아도 ArithmeticException", "divide|나누|나눗|Arithmetic", out);
    }
    m = SLASH.matcher(code);
    while (m.find()) add(s, m.start(), "나누는 값이 0 이면 예외이거나 Infinity", "나누|나눗|Arithmetic|0으로", out);
    Set<String> strings = new HashSet<>();
    m = STRING_FIELD.matcher(code);
    while (m.find()) strings.add(m.group(1));
    m = SAME.matcher(text);
    while (m.find()) {
      if (code.substring(m.start(), m.end()).indexOf('=') < 0 || m.group(1) != null && !strings.contains(m.group(1))) continue;
      add(s, m.start(), "글(String)을 == · != 로 비교: 값이 같아도 다르다고 나온다", "==|!=|equals", out);
    }
    m = FIRST.matcher(code);
    while (m.find()) add(s, m.start(), "목록이 비어 있으면 첫 번째를 꺼낼 때 예외", "get\\(0|첫|빈 목록|비어", out);
    m = DATE_FIELD.matcher(code);
    while (m.find()) add(s, m.start(), "여러 요청이 같이 쓰는 static 날짜 · 숫자 형식: 동시에 쓰면 값이 섞인다", "SimpleDateFormat|DecimalFormat|Calendar|스레드|동시", out);
    m = CATCH.matcher(code);
    while (m.find()) if (!PASSES.matcher(m.group(1)).find()) add(s, m.start(), "예외를 잡고 그냥 지나간다: 잘못된 값으로 계속 진행된다", "catch|printStackTrace|삼키|무시|잡고|예외를", out);

    boolean safe = code.substring(0, Math.max(0, code.indexOf('{'))).contains("@Transactional");
    for (AiMethods.Method f : AiMethods.methods(text)) {
      String body = code.substring(f.from(), f.to());
      int open = body.indexOf('{');
      if (open < 0) continue;
      String head = body.substring(0, open);
      Matcher dao = DAO.matcher(body);
      List<String> writes = new ArrayList<>();
      int first = -1;
      boolean loops = false;
      while (dao.find()) {
        boolean looped = looped(body, dao.start());
        if (looped && !WRITES.matcher(dao.group(2)).matches()) add(s, f.from() + dao.start(), "반복문 안에서 쿼리: 건수만큼 DB 를 부른다", "반복|N\\+1|건수만큼|루프|loop|성능", out);
        if (!WRITES.matcher(dao.group(2)).matches()) continue;
        if (first < 0) first = dao.start();
        writes.add(dao.group(2));
        loops |= looped;
      }
      if (!safe && !head.contains("@Transactional") && PUBLIC.matcher(head).find() && (writes.size() > 1 || loops))
        add(s, f.from() + first, "@Transactional 없이 여러 번 저장(" + String.join(", ", new LinkedHashSet<>(writes)) + "): 중간에 실패하면 앞의 것만 남는다", "Transactional|트랜잭션|롤백", out);
      Matcher one = LOCAL.matcher(body);
      while (one.find()) {
        String type = one.group(1);
        String v = one.group(2);
        boolean found = one.group(3).matches("\\w*(?:[mM]apper|[dD]ao|DAO)");
        if (type.matches("List|Map|Set|Collection|Optional|Page") || !found && !nullable(one.group(3), one.group(4), all)) continue;
        String rest = body.substring(one.end());
        Matcher use = Pattern.compile("(?<![\\w.])" + v + "\\s*\\.\\s*\\w+|[(,]\\s*" + v + "\\s*\\)").matcher(rest);
        Matcher guard = Pattern.compile("(?<![\\w.])" + v + "\\s*[!=]=\\s*null|null\\s*[!=]=\\s*" + v + "\\b|(?:isNull|nonNull|isEmpty|requireNonNull|ofNullable|notNull)\\s*\\(\\s*" + v + "\\b").matcher(rest);
        if (use.find() && !(guard.find() && guard.start() < use.start())) add(s, f.from() + one.end() + use.start(), (found ? "조회 결과 " + v + " 를 null 확인 없이 쓴다: 없으면" : one.group(3) + "." + one.group(4) + "() 는 null 을 돌려줄 수 있는데 " + v + " 를 확인 없이 쓴다:") + " NullPointerException", "null|NPE|" + v, out);
      }
      Set<String> params = new HashSet<>();
      int paren = head.indexOf(f.name() + "(");
      if (paren >= 0) {
        Matcher p = TYPED.matcher(head.substring(paren + f.name().length()));
        while (p.find()) params.add(p.group(1));
      }
      Matcher each = EACH.matcher(body);
      while (each.find()) {
        String list = each.group(1) + each.group(2).replaceAll("\\s", "");
        if (!params.contains(each.group(1)) || body.substring(0, each.start()).replaceAll("\\s", "").matches("(?s).*(?:" + Pattern.quote(list) + "[!=]=null|(?:isEmpty|isNull|nonNull|nvl)\\w*\\(" + Pattern.quote(list) + ").*")) continue;
        add(s, f.from() + each.start(), "넘겨받은 목록 " + list + " 를 null 확인 없이 쓴다: NullPointerException", "null|NPE|" + Pattern.quote(list), out);
      }
    }
  }

  /** 바로 앞에서 null · 빈 값을 거른 값을 숫자로 바꾸는가. */
  private static boolean guarded(String code, int at, int arg) {
    Matcher name = Pattern.compile("[\\w.]+(?:\\(\\))?").matcher(code).region(arg, code.length());
    if (!name.lookingAt()) return false;
    String v = Pattern.quote(name.group().replaceFirst("\\.(?:trim|strip|replace\\w*|toString)(?:\\(\\))?$", ""));
    return Pattern.compile(v + "\\s*[!=]=\\s*null|(?:isEmpty|isBlank|isNotEmpty|isNotBlank|hasText|isNumeric|isDigits)\\s*\\(\\s*" + v).matcher(code.substring(Math.max(0, at - NEAR), at)).find();
  }

  /** 보낸 소스의 owner.method 가 null 을 돌려주는 메서드인가. */
  private static boolean nullable(String owner, String method, List<AiLinks.Source> all) {
    for (AiLinks.Source s : all) {
      if (!s.path().endsWith("/" + owner + ".java")) continue;
      for (AiMethods.Method m : AiMethods.methods(s.text())) if (m.name().equals(method) && AiMethods.mask(s.text()).substring(m.from(), m.to()).matches("(?s).*\\breturn\\s+(?:[^;]*[:?]\\s*)?null\\b.*")) return true;
    }
    return false;
  }

  /** at 이 body 의 반복문 안인가. */
  private static boolean looped(String body, int at) {
    Matcher m = LOOP.matcher(body);
    while (m.find() && m.start() < at) {
      int head = close(body, m.end() - 1);
      int open = head;
      while (open < body.length() && (Character.isWhitespace(body.charAt(open)) || body.charAt(open) == ')')) open++;
      int end = open < body.length() && body.charAt(open) == '{' ? close(body, open) : body.indexOf(';', open);
      if (open <= at && at < end) return true;
    }
    return false;
  }

  /** open 의 괄호를 닫는 자리. 없으면 글 끝. */
  private static int close(String code, int open) {
    char from = code.charAt(open);
    char to = from == '(' ? ')' : '}';
    int depth = 0;
    for (int k = open; k < code.length(); k++) {
      if (code.charAt(k) == from) depth++;
      else if (code.charAt(k) == to && --depth == 0) return k;
    }
    return code.length();
  }

  // ---------------------------------------------------------------- 매퍼 XML

  private static final Pattern DOLLAR = Pattern.compile("\\$\\{\\s*([\\w.]+)\\s*}");
  private static final Pattern BOUND = Pattern.compile("#\\{\\s*([\\w.]+)");
  private static final Pattern IF = Pattern.compile("<(?:if|when)\\s+test\\s*=\\s*(\"[^\"]*\"|'[^']*')\\s*>([^<]*(?:<!\\[CDATA\\[.*?]]>[^<]*)*)</(?:if|when)>", Pattern.DOTALL);
  private static final Pattern OUTER = Pattern.compile("(?i)\\b(\\w+)\\.\\w+\\s*\\(\\+\\)");
  private static final Pattern STATEMENT = Pattern.compile("<(select|insert|update|delete)\\b([^>]*)>(.*?)</\\1>", Pattern.DOTALL);
  private static final Pattern PARAMETER = Pattern.compile("parameterType\\s*=\\s*[\"']([\\w.$]+)[\"']");
  private static final Pattern IN_FOREACH = Pattern.compile("<foreach\\b.*?</foreach>", Pattern.DOTALL);
  private static final Pattern COMMENT = Pattern.compile("(?s)<!--.*?-->|/\\*.*?\\*/");

  private static void mapper(AiLinks.Source s, List<AiLinks.Source> all, List<Spot> out) {
    String text = blank(s.text(), COMMENT);
    Matcher m = DOLLAR.matcher(text);
    while (m.find()) add(s, m.start(), "${" + m.group(1) + "} 는 값을 그대로 붙인다: SQL 주입, 값이 없으면 문법 에러", "\\$\\{|주입|injection|" + m.group(1), out);
    m = IF.matcher(text);
    while (m.find()) {
      Matcher b = BOUND.matcher(m.group(2));
      while (b.find()) {
        String name = b.group(1);
        if (Pattern.compile("\\b" + Pattern.quote(name) + "\\b").matcher(m.group(1)).find()) continue;
        add(s, m.start(2) + b.start(), "이 조건은 #{" + name + "} 가 비었는지 확인하지 않는다: 비면 한 건도 안 나온다", Pattern.quote(name), out);
      }
    }
    m = STATEMENT.matcher(text);
    while (m.find()) {
      String kind = m.group(1);
      String sql = m.group(3);
      int from = m.start(3);
      if (kind.equals("update") || kind.equals("delete")) {
        // <where> 는 안의 조건이 모두 빠지면 WHERE 도 없앤다.
        String fixed = blank(sql, Pattern.compile("<(if|when|foreach)\\b.*?</\\1>", Pattern.DOTALL)).replaceAll("</?(?:choose|otherwise)>|</where>", " ").replace("<where>", " WHERE ");
        Matcher where = Pattern.compile("(?i)\\bwhere\\b(?:\\s+1\\s*=\\s*1)?\\s*(\\S*)").matcher(fixed);
        boolean merge = Pattern.compile("(?i)\\bmerge\\s+into\\b|\\bbegin\\b").matcher(sql).find();
        if (!merge && (!where.find() || where.group(1).isEmpty())) add(s, m.start(), "값이 비면 WHERE 조건이 모두 빠진다: 테이블 전체가 바뀐다", "where|전체|조건", out);
      }
      Set<String> outer = new HashSet<>();
      Matcher o = OUTER.matcher(sql);
      while (o.find()) outer.add(o.group(1).toLowerCase(Locale.ROOT));
      Matcher plain = Pattern.compile("(?i)\\b(\\w+)\\.(\\w+)\\s*(?:=|<>|!=|[<>]=?|like|in|between)\\s*(?:\\(\\s*)?(?:#\\{|')").matcher(sql);
      while (plain.find()) if (outer.contains(plain.group(1).toLowerCase(Locale.ROOT)))
        add(s, from + plain.start(), "바깥 조인한 " + plain.group(1) + "." + plain.group(2) + " 에 (+) 없이 조건: 짝이 없는 행이 빠져 보통 조인이 된다", "\\(\\+\\)|바깥|아우터|외부|" + plain.group(2), out);
      Matcher type = PARAMETER.matcher(m.group(2));
      if (type.find()) absent(s, all, type.group(1), blank(sql, IN_FOREACH), from, out);
    }
  }

  /** 파라미터 클래스에 없는 이름을 쓴 #{}. */
  private static void absent(AiLinks.Source s, List<AiLinks.Source> all, String type, String sql, int from, List<Spot> out) {
    String name = type.substring(type.lastIndexOf('.') + 1);
    for (AiLinks.Source c : all) {
      if (!c.path().endsWith("/" + name + ".java") || !c.text().contains(type.contains(".") ? "package " + type.substring(0, type.lastIndexOf('.')) + ";" : "class")) continue;
      if (!Pattern.compile("\\bclass\\s+" + Pattern.quote(name) + "\\b(?!\\s*(?:<[^{]*)?\\s*extends)").matcher(c.text()).find()) return;
      String code = AiMethods.mask(c.text());
      Matcher b = BOUND.matcher(sql);
      while (b.find()) {
        String first = b.group(1).replaceFirst("\\..*", "");
        String getter = "get" + Character.toUpperCase(first.charAt(0)) + first.substring(1);
        if (Pattern.compile("\\b" + Pattern.quote(first) + "\\s*[;=,)]|\\b" + getter + "\\s*\\(").matcher(code).find()) continue;
        add(s, from + b.start(), name + " 에 " + first + " 필드가 없다: #{" + first + "} 에서 실행 에러", Pattern.quote(first), out);
      }
      return;
    }
  }

  private static String blank(String text, Pattern p) {
    return p.matcher(text).replaceAll(r -> Matcher.quoteReplacement(r.group().replaceAll("[^\n]", " ")));
  }

  // ---------------------------------------------------------------- 화면

  private static final Pattern API_IMPORT = Pattern.compile("import\\s*(?:(\\w+)|\\{([^}]*)})\\s*from\\s*['\"][^'\"]*(?i:api|service)[^'\"]*['\"]");
  private static final Pattern FIELDS = Pattern.compile("\\b(?:reactive|ref)\\s*(?:<[^>]*>)?\\s*\\(\\s*\\{([^{}]*)}\\s*\\)");
  private static final Pattern KEY = Pattern.compile("(?:^|[,\\n])\\s*(\\w+)\\s*:");

  private static void front(AiLinks.Source s, List<AiLinks.Source> all, List<Spot> out) {
    String text = s.text();
    String code = AiMethods.mask(text);
    Set<String> apis = new LinkedHashSet<>();
    Matcher i = API_IMPORT.matcher(text);
    while (i.find()) for (String n : (i.group(1) != null ? i.group(1) : i.group(2)).split(",")) {
      String name = n.strip().replaceFirst(".*\\bas\\s+", "");
      if (!name.isEmpty()) apis.add(name);
    }
    for (String api : apis) {
      Matcher call = Pattern.compile("(?m)^[ \\t]*" + Pattern.quote(api) + "(?:\\s*\\.\\s*\\w+)?\\s*\\(").matcher(code);
      while (call.find()) {
        int end = close(code, call.end() - 1);
        if (code.substring(Math.min(end + 1, code.length())).stripLeading().startsWith(".")) continue;
        int at = call.end() - call.group().stripLeading().length();
        add(s, at, "await · then 없이 부른다: 끝나기 전에 다음 줄이 돌고, 실패해도 모른다", "await|기다리|비동기", out);
      }
    }
    // 화면이 보내는 이름과 서버가 받는 이름.
    List<AiLinks.Source> server = new ArrayList<>();
    for (AiLinks.Source a : all) if (a.path().endsWith(".java") || a.path().endsWith(".xml")) server.add(a);
    Matcher f = FIELDS.matcher(text);
    while (f.find()) {
      Map<String, Integer> miss = new LinkedHashMap<>();
      int known = 0;
      Matcher k = KEY.matcher(f.group(1));
      while (k.find()) {
        boolean has = false;
        Pattern word = Pattern.compile("(?<![\\w$])" + k.group(1) + "(?![\\w$])");
        for (AiLinks.Source a : server) has |= word.matcher(a.text()).find();
        if (has) known++;
        else miss.put(k.group(1), f.start(1) + k.start(1));
      }
      if (known < 2 || known <= miss.size()) continue;
      miss.forEach((name, at) -> add(s, at, "서버 소스에 없는 이름 " + name + ": 보내도 쓰이지 않는다", Pattern.quote(name), out));
    }
  }

  // ---------------------------------------------------------------- 질문 · 답

  /** 질문에 붙이는 글. main 은 답이 줄 번호만으로 말하는 파일의 경로(없으면 null), 나머지는 파일 이름을 붙인다. */
  public static String text(List<Spot> spots, String main) {
    if (spots.isEmpty()) return "";
    return "\n[확인할 자리] 코드 모양만 보고 고른 것이라 문제가 아닌 것도 섞여 있다. 하나씩 소스에서 확인해 진짜 문제이면 답에 모두 넣고, 앞에서 이미 막고 있으면 뺀다. 여기 없는 문제도 찾아 넣는다.\n" + list(spots, main);
  }

  private static String list(List<Spot> spots, String main) {
    StringBuilder b = new StringBuilder();
    for (Spot s : spots) {
      b.append("- ").append(s.path().equals(main) ? "L" : s.file() + ":").append(s.line());
      if (!s.method().isEmpty()) b.append(' ').append(s.method());
      b.append(": ").append(s.what()).append('\n');
    }
    return b.toString();
  }

  private static final Pattern CITED = Pattern.compile("(?:(?<![\\w&])L|\\.\\w{2,4}:L?)(\\d{1,6})((?:\\s*[-~–,·]\\s*L?\\d{1,6})*)");
  private static final Pattern MORE = Pattern.compile("([-~–,·])\\s*L?(\\d{1,6})");

  /** 답에 안 나온 자리를 다시 묻는 글. */
  public static String again(List<Spot> missed, String answer, String main) {
    return "앞 답에 아래 자리가 빠졌다. 아래 자리만 소스에서 하나씩 확인해, 진짜 문제인 것만 앞 답과 같은 모양으로 이어 쓴다. 제목은 「### " + (last(answer) + 1) + ".」 부터 시작한다. 앞 답에 쓴 것은 다시 쓰지 않는다. "
           + "문제가 아닌 것은 「**문제 아님:**」 뒤에 줄 번호와 이유를 한 줄로 모아 쓴다. 맨 끝에 앞 답의 것까지 합친 **우선순위:** 한 줄을 쓴다.\n" + list(missed, main);
  }

  private static final Pattern ORDER = Pattern.compile("(?m)^\\s*(?:#+\\s*)?\\**우선\\s*순위.*(?:\\n(?!#).*)*\\s*\\z");

  /** 이어 쓰기 전의 답에서 맨 끝 우선순위를 뺀 글. 이어 쓴 답의 끝에 다시 나온다. */
  public static String open(String answer) { return ORDER.matcher(answer).replaceFirst("").stripTrailing(); }

  private static final Pattern TITLE = Pattern.compile("(?m)^\\s*(#{1,4})\\s*(\\d{1,2})[.)]\\s*");
  private static final Pattern BULLET = Pattern.compile("^\\s*[-*•]\\s+");
  private static final Pattern NOT_BUG = Pattern.compile("문제\\s*(?:가\\s*)?아님");

  /** 답의 마지막 제목 번호. 번호 붙은 제목이 없으면 0. */
  private static int last(String answer) {
    int out = 0;
    Matcher m = TITLE.matcher(answer);
    while (m.find()) out = Math.max(out, Integer.parseInt(m.group(2)));
    return out;
  }

  /** 앞 답에 이어 쓴 답을 붙인다. 이어 쓴 것에서 빠졌던 자리도 새 줄도 말하지 않는 항목은 앞 답을 되풀이한 것이라 빼고, 제목 번호를 이어 매긴다. */
  public static String joined(String first, String more, List<Spot> missed) {
    int no = last(first);
    StringBuilder out = new StringBuilder(open(first));
    for (String part : more.strip().split("\\n(?=\\s*#{1,4}\\s)")) {
      List<String> kept = new ArrayList<>();
      boolean had = false;
      boolean told = false;
      for (String item : part.split("\\n(?=\\s*[-*•]\\s)|\\n\\s*\\n")) {
        boolean bullet = BULLET.matcher(item).find() && !NOT_BUG.matcher(item).find();
        had |= bullet;
        if (bullet && missed(missed, item).size() == missed.size() && repeats(first, item)) continue;
        told |= bullet;
        if (!item.isBlank()) kept.add(item.strip());
      }
      Matcher t = TITLE.matcher(part);
      boolean titled = t.lookingAt();
      if (titled && had && !told) kept.remove(0);
      if (kept.isEmpty()) continue;
      if (titled && (told || !had)) kept.set(0, t.group(1) + " " + ++no + ". " + part.substring(t.end()).lines().findFirst().orElse("") + rest(kept.get(0)));
      out.append("\n\n");
      for (int i = 0; i < kept.size(); i++) out.append(i == 0 ? "" : BULLET.matcher(kept.get(i)).find() ? "\n" : "\n\n").append(kept.get(i));
    }
    return out.toString().strip();
  }

  private static String rest(String item) { return item.indexOf('\n') < 0 ? "" : item.substring(item.indexOf('\n')); }

  /** 항목이 적은 줄이 모두 앞 답에 있는가. 줄을 안 적은 항목은 되풀이로 보지 않는다. */
  private static boolean repeats(String first, String item) {
    Matcher m = CITED.matcher(item);
    boolean any = false;
    while (m.find()) {
      any = true;
      if (!cites(first, Integer.parseInt(m.group(1)))) return false;
    }
    return any;
  }

  /** 다른 파일의 자리를 줄 번호만으로 적은 항목에 파일 이름을 붙인다. 줄 번호 링크가 엉뚱한 파일로 가지 않는다. main 은 줄 번호만으로 말하는 파일의 경로. */
  public static String placed(String answer, List<Spot> spots, String main) {
    StringBuilder out = new StringBuilder();
    for (String line : answer.split("\n", -1)) {
      Matcher m = LEAD.matcher(line);
      if (m.find()) {
        int from = Integer.parseInt(m.group(2));
        List<Spot> here = new ArrayList<>(spots);
        here.removeIf(s -> !cites(line, s.line()) || !s.key().matcher(line).find() || !s.method().isEmpty() && !line.contains(s.method()));
        if (!here.isEmpty() && here.stream().noneMatch(s -> s.path().equals(main))) {
          out.append(m.group(1)).append(here.get(0).file()).append(':').append(from).append(line.substring(m.end())).append('\n');
          continue;
        }
      }
      out.append(line).append('\n');
    }
    return out.substring(0, out.length() - 1);
  }
  private static final Pattern LEAD = Pattern.compile("^(\\s*[-*•]\\s+\\**`?)L(\\d{1,6})");

  /** 다시 물어도 답이 말하지 않은 자리들을 답 끝에 붙이는 글. */
  public static String left(List<Spot> missed, String title, String main) { return missed.isEmpty() ? "" : "\n\n**" + title + "**\n" + list(missed, main).stripTrailing(); }

  /** 답이 말하지 않은 자리들: 그 줄을 적은 문단도, 그 메서드와 문제를 같이 적은 문단도 없다. */
  public static List<Spot> missed(List<Spot> spots, String answer) {
    List<Spot> out = new ArrayList<>();
    String[] items = answer.split("\\n(?=\\s*(?:[-*•]|\\d+[.)]|#))|\\n\\s*\\n");
    for (Spot s : spots) {
      boolean told = false;
      for (String item : items) {
        if (NOT_BUG.matcher(item).find() && cites(item, s.line())) told = true;
        if (!s.key().matcher(item).find()) continue;
        if (!s.method().isEmpty() && Pattern.compile("(?<![\\w$])" + Pattern.quote(s.method()) + "(?![\\w$])").matcher(item).find() || cites(item, s.line())) told = true;
      }
      if (!told) out.add(s);
    }
    return out;
  }

  private static boolean cites(String item, int line) {
    Matcher m = CITED.matcher(item);
    while (m.find()) {
      int last = Integer.parseInt(m.group(1));
      if (Math.abs(last - line) <= 1) return true;
      Matcher n = MORE.matcher(m.group(2));
      while (n.find()) {
        int next = Integer.parseInt(n.group(2));
        if (Math.abs(next - line) <= 1 || "-~–".contains(n.group(1)) && last <= line && line <= next) return true;
        last = next;
      }
    }
    return false;
  }
}
