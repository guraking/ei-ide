package ei.db.mybatis;

import ei.db.ai.AiCuts;
import ei.db.ai.AiSource;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 답이 새로 쓴 「칼럼 &lt;&gt; 값」 은 NULL 인 행을 뺀다. 프로젝트의 다른 쿼리가 그 칼럼을 NULL 까지 보면 틀린 조건이다. IntelliJ 클래스를 쓰지 않는다. */
public final class AnswerNulls {
  private AnswerNulls() {}

  private static final String MISSING = "NULL 인 행이 빠지는 조건: ";

  /** {@link #wrong} 이 만든 줄인가. */
  public static boolean missing(String line) { return line.contains(MISSING); }

  /** 새로 쓴 조건 하나. query: 든 쿼리, name: 별칭까지 적은 칼럼, column: 칼럼(대문자), text: 조건. */
  public record Term(String query, String name, String column, String text) {}

  /** 근거로 적는 다른 쿼리의 수. */
  private static final int SHOWN = 3;
  private static final String OUTER = "(?:\\s*\\(\\s*\\+\\s*\\))?";
  private static final String DIFFERS = "\\s*(?:<>|!=|\\^=|\\bNOT\\s+IN\\b|\\bNOT\\s+LIKE\\b)\\s*";
  private static final Pattern TERM = Pattern.compile("(?i)(?<![\\w$.#{])((?:\\w+\\.)?([A-Za-z]\\w*))" + OUTER + DIFFERS + "(?:'[^']*'|[#$]\\{[^}]*}|\\d+|\\((?!\\s*SELECT\\b)[^()]*\\))");
  /** NVL 로 NULL 을 다른 값으로 바꿔 견주는 것. */
  private static final Pattern FILLED = Pattern.compile("(?i)\\b(?:NVL|COALESCE)\\s*\\(\\s*(?:\\w+\\.)?([A-Za-z]\\w*)\\s*,[^()]*\\)" + DIFFERS);
  private static final Pattern NOTES = Pattern.compile("(?s)<!--.*?-->|/\\*.*?\\*/|--[^\\n]*");
  private static final Pattern TAGS = Pattern.compile("</?[A-Za-z](?:\"[^\"]*\"|'[^']*'|[^<>\"'])*>|<!\\[CDATA\\[|]]>");
  private static final Pattern SELECT = Pattern.compile("(?i)\\(\\s*(?:SELECT|WITH)\\b");
  private static final Pattern ID = Pattern.compile("\\bid\\s*=\\s*\"([^\"]+)\"");

  /** 답이 새로 쓴 조건들 가운데 NULL 을 보지 않는 것. */
  public static List<Term> fresh(AnswerWhole.Result r, List<AnswerWhole.Source> sources) {
    List<Term> out = new ArrayList<>();
    for (int n = 0; n < sources.size(); n++) {
      AnswerWhole.Source s = sources.get(n);
      if (r.after().get(n) != null && (s.path() == null || MapperDoc.isMapperText(s.text()))) out.addAll(fresh(s.name(), s.text(), r.after().get(n)));
    }
    for (AnswerWhole.Piece p : r.pieces()) if (p.source() < 0) out.addAll(fresh("", p.was(), p.code()));
    return out;
  }

  /** before 를 after 로 고치며 새로 쓴 것. 매퍼면 쿼리마다 견준다. */
  public static List<Term> fresh(String file, String before, String after) {
    List<Term> out = new ArrayList<>();
    if (!MapperDoc.isMapperText(after)) {
      Matcher id = ID.matcher(after);
      added(before, after, (file + " " + (after.stripLeading().startsWith("<") && id.find() ? id.group(1) : "")).strip(), out);
      return out;
    }
    Map<String, MapperDoc.Node> had = AnswerMerge.parts(MapperDoc.parse(before));
    AnswerMerge.parts(MapperDoc.parse(after)).forEach((key, n) -> {
      MapperDoc.Node old = had.get(key);
      added(old == null ? "" : before.substring(old.start, old.end), after.substring(n.start, n.end), (file + " " + n.attr("id")).strip(), out);
    });
    return out;
  }

  private static void added(String before, String after, String query, List<Term> out) {
    if (before.equals(after)) return;
    List<String> had = new ArrayList<>();
    for (Term t : bare(before, query)) had.add(key(t));
    for (Term t : bare(after, query)) if (!had.remove(key(t))) out.add(t);
  }

  private static String key(Term t) { return t.text().replaceAll("\\s+", "").toUpperCase(Locale.ROOT); }

  /** sql 에서 같은 조회 안에 그 칼럼의 IS NULL · IS NOT NULL 이 없는 조건들. */
  private static List<Term> bare(String sql, String query) {
    String plain = plain(sql);
    List<Term> out = new ArrayList<>();
    for (Matcher m = TERM.matcher(plain); m.find(); ) {
      int[] in = select(plain, m.start());
      if (!Pattern.compile("(?i)(?<![\\w$.])" + Pattern.quote(m.group(1)) + OUTER + "\\s+IS\\s+(?:NOT\\s+)?NULL\\b").matcher(plain.substring(in[0], in[1])).find()) out.add(new Term(query, m.group(1), m.group(2).toUpperCase(Locale.ROOT), m.group().strip().replaceAll("\\s+", " ")));
    }
    return out;
  }

  /** at 이 든 가장 안쪽 조회의 {시작, 끝}. 서브쿼리가 아니면 문장 전체. */
  private static int[] select(String sql, int at) {
    int depth = 0;
    for (int k = at - 1; k >= 0; k--) {
      if (sql.charAt(k) == ')') depth++;
      if (sql.charAt(k) != '(' || depth-- > 0) continue;
      depth = 0;
      if (!SELECT.matcher(sql).region(k, sql.length()).lookingAt()) continue;
      int end = k;
      for (int open = 0; end < sql.length(); end++) {
        if (sql.charAt(end) == '(') open++;
        if (sql.charAt(end) == ')' && --open == 0) break;
      }
      return new int[]{k, end};
    }
    return new int[]{0, sql.length()};
  }

  /** 주석 · 태그를 뺀 SQL. */
  private static String plain(String sql) { return TAGS.matcher(NOTES.matcher(sql).replaceAll(" ")).replaceAll(" ").replace("&lt;", "<").replace("&gt;", ">"); }

  /** fresh 가운데, 다른 쿼리들이 그 칼럼을 NULL 까지 보는 일이 더 많은 것. 한 줄에 한 가지. */
  public static List<String> wrong(List<Term> fresh, AiSource source) {
    if (fresh.isEmpty()) return List.of();
    if (!source.built()) AiCuts.note("NULL 조건", "소스를 아직 찾아보지 못해 새 조건 " + fresh.size() + "개를 다른 쿼리와 견주지 않음");
    Set<String> columns = new LinkedHashSet<>();
    for (Term t : fresh) columns.add(t.column());
    Map<String, Set<String>> careful = new HashMap<>();
    Map<String, Set<String>> careless = new HashMap<>();
    for (Path p : source.with("mapper", List.of("xml"), Integer.MAX_VALUE)) {
      String text;
      try {
        text = AiSource.read(p);
      }
      catch (IOException e) {
        AiCuts.note("건너뜀", "읽지 못해 NULL 조건을 견주지 않은 파일: " + p);
        continue;
      }
      String upper = text.toUpperCase(Locale.ROOT);
      if (columns.stream().noneMatch(upper::contains)) continue;
      for (MapperDoc.Node n : AnswerMerge.parts(MapperDoc.parse(text)).values()) {
        String query = p.getFileName() + "#" + n.attr("id");
        String sql = text.substring(n.start, n.end);
        String plain = plain(sql);
        Set<String> bare = new LinkedHashSet<>();
        for (Term t : bare(sql, query)) bare.add(t.column());
        Set<String> used = new LinkedHashSet<>();
        for (Matcher t = FILLED.matcher(plain); t.find(); ) used.add(t.group(1).toUpperCase(Locale.ROOT));
        for (Matcher t = TERM.matcher(plain); t.find(); ) if (Pattern.compile("(?i)(?<![\\w$.])" + Pattern.quote(t.group(1)) + OUTER + "\\s+IS\\s+NULL\\b").matcher(plain).find()) used.add(t.group(2).toUpperCase(Locale.ROOT));
        used.removeAll(bare);
        for (String c : columns) if (used.contains(c)) careful.computeIfAbsent(c, x -> new LinkedHashSet<>()).add(query); else if (bare.contains(c)) careless.computeIfAbsent(c, x -> new LinkedHashSet<>()).add(query);
      }
    }
    List<String> out = new ArrayList<>();
    for (Term t : fresh) {
      Set<String> yes = careful.getOrDefault(t.column(), Set.of());
      int no = careless.getOrDefault(t.column(), Set.of()).size();
      boolean wrong = yes.size() > no;
      AiCuts.note("NULL 조건", t.query() + " 에 새로 쓴 " + t.text() + ": 다른 쿼리 " + yes.size() + "곳은 NULL 도 같이 보고 " + no + "곳은 보지 않음 → " + (wrong ? "다시 고치게 함" : "그대로 둠"));
      if (wrong) out.add((t.query() + " " + MISSING).stripLeading() + t.text() + " → (" + t.name() + " IS NULL OR " + t.text() + "). NULL 도 같이 보는 다른 쿼리 " + yes.size() + "곳: " + String.join(", ", yes.stream().limit(SHOWN).toList()) + (yes.size() > SHOWN ? " …" : ""));
    }
    return out;
  }
}
