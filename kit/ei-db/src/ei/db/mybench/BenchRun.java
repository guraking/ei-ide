package ei.db.mybench;

import ei.db.DbKind;
import ei.db.mybatis.DynamicSql;
import ei.db.mybatis.MapperDoc;
import ei.db.mybatis.SqlValues;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * MyBatis 작업대에 넣은 매퍼 XML 을 풀어 실제로 나갈 SQL 을 만든다(풀기는 쿼리 실행 창과 같은 DynamicSql).
 * &lt;mapper&gt; 가 없으면 감싸서 읽는다. 문장이 여럿이면 커서가 있는 문장, 없으면 첫 문장.
 */
public final class BenchRun {
  private BenchRun() {}

  static final String WRAP_OPEN = "<mapper namespace=\"bench\">\n";
  static final String WRAP_CLOSE = "\n</mapper>";
  private static final String MAPPER_OPEN = "<mapper";
  /** test 식 안의 '한 글자' 문자열: OGNL 은 char 로 읽어 문자열과 == 비교하면 NumberFormatException 이 난다. */
  private static final Pattern CHAR_LITERAL = Pattern.compile("(==|!=|\\beq\\b|\\bneq\\b)\\s*'[^'\\\\]'|'[^'\\\\]'\\s*(==|!=|\\beq\\b|\\bneq\\b)");
  private static final Pattern TEST_ATTR = Pattern.compile("\\btest\\s*=\\s*\"([^\"]*)\"");
  private static final Pattern DOLLAR = Pattern.compile("\\$\\{\\s*([^}]+?)\\s*}");
  /** include 안 &lt;property name&gt;: 그 이름의 ${} 는 XML 에 적힌 값이라 경고하지 않는다. */
  private static final Pattern PROPERTY = Pattern.compile("<property\\s+name\\s*=\\s*\"([^\"]+)\"");

  /** names 는 문장이 쓰는 파라미터(처음 나온 차례), lists 는 그중 foreach collection, warnings 는 실행 전에 볼 것. */
  public record Run(String statementId, String statementTag, List<String> names, Set<String> lists, DynamicSql.Result result,
                    List<String> warnings) {
    /** ? 자리에 값을 넣은 SQL(kind 에 맞는 리터럴). */
    public String inlined(DbKind kind) { return SqlValues.inline(result.sql, result.binds, kind); }
  }

  /** caret 은 xml 안의 커서 위치(모르면 -1). 문장이 없으면 IllegalArgumentException. */
  public static Run run(String xml, int caret, Map<String, Object> values, String databaseId, Function<String, MapperDoc> mappers) {
    boolean wrap = !xml.contains(MAPPER_OPEN);
    String text = wrap ? WRAP_OPEN + xml + WRAP_CLOSE : xml;
    MapperDoc doc = MapperDoc.parse(text);
    MapperDoc.Node st = caret < 0 ? null : doc.statementAt(caret + (wrap ? WRAP_OPEN.length() : 0));
    if (st == null && !doc.statements.isEmpty()) st = doc.statements.get(0);
    if (st == null) throw new IllegalArgumentException("<select> · <insert> · <update> · <delete> 문장이 없습니다. id 속성도 있어야 합니다.");
    List<String> names = DynamicSql.paramNames(doc, st, mappers);
    Set<String> lists = DynamicSql.listNames(doc, st, mappers);
    for (String l : lists) {
      if (!names.contains(l)) names.add(l);
    }
    DynamicSql.Result r = DynamicSql.resolve(doc, st, values, databaseId, mappers);
    return new Run(st.attr("id"), st.name, names, lists, r, warnings(text, r));
  }

  /** 쿼리 실행 창 값 규칙 + [..] · {..}. 읽지 못한 값은 errors 에 「이름: 까닭」 으로 넣고 null 로 둔다. */
  public static Map<String, Object> values(Map<String, String> texts, Set<String> lists, List<String> errors) {
    return values(texts, lists, Set.of(), errors);
  }

  /** textParams 는 String 필드로 받는 이름(매퍼에서 가져온 문장의 parameterType 으로 안다). */
  public static Map<String, Object> values(Map<String, String> texts, Set<String> lists, Set<String> textParams, List<String> errors) {
    Map<String, Object> out = new java.util.HashMap<>();
    for (Map.Entry<String, String> e : texts.entrySet()) {
      try {
        out.put(e.getKey(), BenchValues.parse(e.getValue(), lists.contains(e.getKey()), textParams.contains(e.getKey())));
      } catch (IllegalArgumentException ex) {
        errors.add(e.getKey() + ": " + ex.getMessage());
        out.put(e.getKey(), null);
      }
    }
    return out;
  }

  static List<String> warnings(String text, DynamicSql.Result r) {
    List<String> out = new ArrayList<>();
    Matcher t = TEST_ATTR.matcher(text);
    while (t.find()) {
      if (CHAR_LITERAL.matcher(t.group(1)).find()) {
        out.add("test=\"" + MapperDoc.decodeEntities(t.group(1)) + "\": 작은따옴표 한 글자('Y')는 OGNL 에서 char 라 실제 MyBatis 에서는 "
                + "NumberFormatException 이 납니다. \"Y\" 나 'Y'.toString() 으로 쓰세요(작업대는 문자열로 보고 풉니다).");
      }
    }
    Set<String> properties = new java.util.HashSet<>();
    Matcher p = PROPERTY.matcher(text);
    while (p.find()) properties.add(p.group(1).trim());
    Matcher d = DOLLAR.matcher(text);
    while (d.find()) {
      if (properties.contains(d.group(1))) continue;
      out.add("${" + d.group(1) + "}: 값이 SQL 에 그대로 붙습니다(SQL 인젝션). 칼럼 · 정렬 방향처럼 정해진 값만 서버에서 골라 넣으세요.");
    }
    if (!r.missingIncludes.isEmpty()) out.add("찾지 못한 include: " + String.join(", ", r.missingIncludes) + " (같은 XML 안에 <sql id> 로 넣으세요)");
    if (r.badExpressions > 0) out.add("읽지 못한 표현식 " + r.badExpressions + "개(false 로 봤습니다)");
    return out;
  }
}
