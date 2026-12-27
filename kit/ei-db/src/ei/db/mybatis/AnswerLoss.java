package ei.db.mybatis;

import ei.db.ai.AiLinks;
import ei.db.ai.AiNames;
import ei.db.bench.SqlParts;
import ei.db.front.AiEdits;
import ei.db.front.FrontCheck;
import org.jetbrains.annotations.Nullable;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;
import org.xml.sax.helpers.DefaultHandler;

import javax.xml.parsers.ParserConfigurationException;
import javax.xml.parsers.SAXParserFactory;
import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * AI 가 고친 글을 원본과 견줘 빠지거나 달라진 것을 찾는다. 한 줄에 한 가지. before 가 비었으면 새 파일이다. IntelliJ 클래스를 쓰지 않는다.
 * 쿼리: 동적 태그 · 조건 · 파라미터 · 조회 칼럼 · 주석 · XML 에러. 자바 · 화면: 주석 · 메서드 · 어노테이션 · import · 태그 속성 · style.
 */
public final class AnswerLoss {
  private AnswerLoss() {}

  private static final Pattern CODE_COMMENT = Pattern.compile("\"(?:\\\\.|[^\"\\\\\\n]++)*+\"|'(?:\\\\.|[^'\\\\\\n]++)*+'|`[^`]*`|<!--([\\s\\S]*?)-->|/\\*([\\s\\S]*?)\\*/|(?<!:)//([^\\n]*)");
  private static final Pattern MARKUP = Pattern.compile("<([A-Za-z][\\w.:-]*)((?:\\s+[^\\s=>/]+(?:\\s*=\\s*(?:\"[^\"]*\"|'[^']*'|\\{[^}]*}))?)*)\\s*/?>");
  private static final Pattern ATTRIBUTE = Pattern.compile("([^\\s=>/\"']+)(?:\\s*=\\s*(?:\"[^\"]*\"|'[^']*'|\\{[^}]*}))?");
  private static final Pattern SCRIPT = Pattern.compile("(?is)(<script\\b[^>]*>)(.*?)(</script>)");
  private static final Pattern STYLE = Pattern.compile("(?is)(<style\\b[^>]*>)(.*?)(</style>)");
  private static final Pattern RULE = Pattern.compile("(?<![^{};])([^{};]++)\\{");
  private static final Pattern ANNOTATION = Pattern.compile("(?m)^\\s*(@[A-Z]\\w*)");
  private static final Pattern IMPORT = Pattern.compile("(?m)^\\s*import\\s+[^;\\n]*(?:\\{[^}]*}[^;\\n]*)?");
  private static final Pattern IMPORTED = Pattern.compile("[A-Za-z_$][\\w$]*");
  private static final Pattern STRINGS = Pattern.compile("\"[^\"\\n]*\"|'[^'\\n]*'");
  private static final Set<String> IMPORT_WORDS = Set.of("import", "from", "static", "as", "type");

  /** 문자열은 건너뛰고 주석만 잡는다. */
  private static final Pattern COMMENT = Pattern.compile("'[^'\\n]*'|<!--([\\s\\S]*?)-->|/\\*([\\s\\S]*?)\\*/|--([^\\n]*)");
  private static final Pattern PARAM = Pattern.compile("[#$]\\{\\s*([\\w.]+)");
  private static final Pattern TAG = Pattern.compile("</?[A-Za-z][^>]*>|<!\\[CDATA\\[|]]>");
  private static final Pattern SELECT = Pattern.compile("(?i)(?<![\\w$#.])(SELECT|FROM|WHERE)(?![\\w$#])");
  private static final Pattern VIEW = Pattern.compile("(?i)(?<![\\w$#])(?:FROM|JOIN|AS|LATERAL)\\s*$");
  private static final Pattern ITEM_HEAD = Pattern.compile("(?i)^\\s*(?:/\\*\\+.*?\\*/\\s*)?(?:DISTINCT|ALL|UNIQUE)\\s+");
  private static final Pattern NAME = Pattern.compile("(?<![\\w$#])\"?([A-Za-z_][\\w$#]*)\"?\\s*$");
  private static final Pattern NESTED = Pattern.compile("(?i)\\(\\s*(?:SELECT|WITH)\\b");
  private static final Pattern PIECE = Pattern.compile("'(?:[^'])*'|\\s+|[^'\\s]+");
  private static final List<String> CONDITIONS = List.of("if", "when");
  /** 한 가지에 적는 것의 수와 하나의 글자 수. */
  private static final int SHOWN = 12;
  private static final int LONG = 120;

  /** name 은 파일 이름. */
  public static List<String> of(String name, String before, String after) { return of(name, before, after, "", Set.of()); }

  /** told 는 질문과 답, fresh 는 답이 새로 만든 파일의 코드들. 지운다고 말했거나 새 파일로 옮긴 문장은 빠진 것이 아니다. */
  static List<String> of(String name, String before, String after, String told, Set<String> fresh) {
    if (before.equals(after)) return List.of();
    if (before.isBlank()) return fresh(name, after);
    if (name.endsWith(".xml")) return MapperDoc.isMapperText(before) ? queries(before, after) : List.of();
    List<String> out = new ArrayList<>();
    if (AiEdits.omitted(before, after)) out.add(ELIDED);
    List<String> methods = gone(AiLinks.methods(STYLE.matcher(before).replaceAll("")), AiLinks.methods(STYLE.matcher(after).replaceAll("")));
    if (!methods.isEmpty() && FrontCheck.reads(name) && (paired(after) || !paired(before))) methods.removeAll(kept(name, before, after, methods));
    add(out, "없어진 메서드: ", methods);
    if (name.endsWith(".java")) add(out, "빠진 어노테이션: ", gone(all(ANNOTATION, before), all(ANNOTATION, after)));
    if (PAGE.matcher(name).find()) {
      add(out, "빠진 태그 속성: ", dropped(name, before, after));
      add(out, "빠진 style: ", gone(styles(name, before), styles(name, after)));
    }
    if (FrontCheck.reads(name)) {
      out.addAll(FrontCheck.problems(name, before, after));
      add(out, "빠진 칼럼 · 항목: ", gone(all(ENTRY, before), all(ENTRY, after)));
      List<String> runs = gone(all(RUNS, ready(before)), all(RUNS, ready(after)));
      runs.removeIf(r -> AnswerFront.drops(told, r) || fresh.stream().anyMatch(f -> moved(r, ready(before), ready(f))));
      add(out, "빠진 문장 · 옵션: ", runs);
    }
    else {
      if (name.endsWith(".java") && paired(before) && !paired(after)) out.add(UNPAIRED);
      Set<String> used = new LinkedHashSet<>(imported(before));
      used.removeAll(imported(after));
      String rest = IMPORT.matcher(STRINGS.matcher(after).replaceAll(" ")).replaceAll(" ");
      used.removeIf(n -> count(rest, n) == 0);
      add(out, "쓰는데 빠진 import: ", List.copyOf(used));
    }
    add(out, "빠진 주석: ", reworded(gone(comments(CODE_COMMENT, before), comments(CODE_COMMENT, after)), comments(CODE_COMMENT, before), comments(CODE_COMMENT, after)));
    return out;
  }

  /** 새 파일의 글에서 틀린 것. */
  private static List<String> fresh(String name, String text) {
    List<String> out = new ArrayList<>();
    if (AiEdits.elided("", text)) out.add(ELIDED);
    if (name.endsWith(".java") && !paired(text)) out.add(UNPAIRED);
    out.addAll(FrontCheck.problems(name, "", text));
    return out;
  }

  private static final String ELIDED = "「나머지는 그대로」 처럼 줄여 쓴 곳이 있다";
  private static final String UNPAIRED = "괄호 짝이 맞지 않는다";
  /** 그리드 칼럼 · 폼 항목 · 라우터 하나를 가리키는 값. */
  private static final Pattern ENTRY = Pattern.compile("(?<![\\w$-])(?:field|colId|prop|dataIndex|dataField|accessorKey|path)\\s*[:=]\\s*[\"']([^\"'\\n]+)[\"']");
  /** 이름 있는 함수가 아니라 빠져도 없어진 메서드로 나오지 않는 것: 줄 앞이나 const stop = 뒤에서 시작하는 onMounted( · watch( · useEffect( · props: { */
  private static final Pattern RUNS = Pattern.compile("(?m)^[ \\t]*(?:(?:const|let)[ ]+[\\w$]+[ ]*=[ ]*)?(?:React\\.)?((?:on(?:Before)?(?:(?:Mount|Unmount)(?:ed)?|Updated?)|on(?:De)?[aA]ctivated|watch|watchEffect|useEffect|useLayoutEffect)(?=[(<])|\\$\\(document\\)\\.ready|(?:props|emits|components|mixins|directives|watch|getters)(?=:[ ]*[{\\[]))");

  /** $(function 과 $(() => 는 $(document).ready 와 같은 말이다. */
  private static String ready(String text) { return text.replaceAll("\\$\\((?=function\\b|\\(\\)\\s*=>)", "\\$(document).ready("); }

  private static final Pattern TEXT_BLOCK = Pattern.compile("(?s)\"\"\".*?\"\"\"");

  /** 글의 여닫는 괄호 수가 맞는가. */
  static boolean paired(String text) {
    String code = CODE_COMMENT.matcher(TEXT_BLOCK.matcher(text).replaceAll(" ")).replaceAll(" ");
    for (String p : List.of("()", "{}", "[]")) if (code.chars().filter(c -> c == p.charAt(0)).count() != code.chars().filter(c -> c == p.charAt(1)).count()) return false;
    return true;
  }

  private static final Pattern PAGE = Pattern.compile("\\.(?:vue|html?|jspf?|tag|[jt]sx|css|scss)$");

  /** 지우라고 한 일이어도 고쳐야 하는 것인가: 문법 에러 · 줄여 쓴 곳 · 끊긴 것. */
  public static boolean broken(String line) { return line.contains("XML 에러: ") || line.contains(ELIDED) || line.endsWith("끝까지 쓰지 않았다") || line.endsWith(UNPAIRED) || FrontCheck.broken(line); }

  private static List<String> all(Pattern p, String text) {
    List<String> out = new ArrayList<>();
    Matcher m = p.matcher(text);
    while (m.find()) out.add(m.group(1));
    return out;
  }

  private static Set<String> imported(String text) {
    Set<String> out = new LinkedHashSet<>();
    Matcher m = IMPORT.matcher(text);
    while (m.find()) {
      String line = STRINGS.matcher(m.group()).replaceAll(" ").replaceAll("[\\w$.]+\\.", "").replaceAll("[\\w$]+\\s+as\\s", " ");
      Matcher n = IMPORTED.matcher(line);
      while (n.find()) if (!IMPORT_WORDS.contains(n.group())) out.add(n.group());
    }
    return out;
  }

  /** gone 가운데 모양만 바꾼 것(짧은 화살표 · debounce(…))과 이름만 바꾼 것. created · data 같은 컴포넌트 옵션은 이름이 곧 뜻이다. */
  private static Set<String> kept(String name, String before, String after, List<String> gone) {
    Set<String> out = new LinkedHashSet<>();
    List<FrontCheck.Unit> was = units(name, before);
    List<FrontCheck.Unit> now = units(name, after);
    for (FrontCheck.Unit u : now) if (gone.contains(u.name())) out.add(u.name());
    Set<String> had = new LinkedHashSet<>();
    for (FrontCheck.Unit u : was) had.add(u.name());
    now.removeIf(u -> had.contains(u.name()));
    Set<String> names = new LinkedHashSet<>(gone);
    for (FrontCheck.Unit u : now) names.add(u.name());
    Set<String> bodies = new LinkedHashSet<>();
    for (FrontCheck.Unit u : now) bodies.add(body(after, u, names));
    for (FrontCheck.Unit u : was) if (gone.contains(u.name()) && !u.key().equals(FrontCheck.OPTIONS) && bodies.contains(body(before, u, names))) out.add(u.name());
    return out;
  }

  private static List<FrontCheck.Unit> units(String name, String text) {
    List<FrontCheck.Unit> out = new ArrayList<>(FrontCheck.units(name, text));
    for (FrontCheck.Unit u : FrontCheck.locals(name, text)) if (u.head().equals(FrontCheck.FUNCTION)) out.add(u);
    return out;
  }

  /** 주석 · 빈칸과 names 를 뺀 u. */
  private static String body(String text, FrontCheck.Unit u, Set<String> names) {
    return IMPORTED.matcher(text.substring(u.from(), u.to()).replaceAll("(?s)/\\*.*?\\*/|(?<!:)//[^\n]*", " ")).replaceAll(m -> names.contains(m.group()) ? "\0" : Matcher.quoteReplacement(m.group())).replaceAll("\\s+", "");
  }

  /** JSX 의 값 {…} 과 펼침 {...a} 을 비우고 그 안의 글은 뒤에 붙인 글. 값에 중괄호가 겹쳐도 태그를 읽는다. */
  private static String hollow(String text) {
    StringBuilder rest = new StringBuilder();
    Deque<StringBuilder> in = new ArrayDeque<>(List.of(new StringBuilder()));
    Deque<Integer> open = new ArrayDeque<>(List.of(0));
    for (int k = 0; k < text.length(); k++) {
      char c = text.charAt(k);
      boolean spread = c == '{' && text.startsWith("...", k + 1);
      if (c == '{' && (spread || k > 0 && text.charAt(k - 1) == '=')) {
        in.peek().append(spread ? "{...}" : "{}");
        in.push(new StringBuilder());
        open.push(0);
      }
      else if (c == '}' && open.peek() == 0 && open.size() > 1) {
        rest.append(in.pop()).append('\n');
        open.pop();
      }
      else {
        if (c == '{' || c == '}') open.push(open.pop() + (c == '{' ? 1 : -1));
        in.peek().append(c);
      }
    }
    for (StringBuilder b : in) rest.append(b).append('\n');
    return rest.toString();
  }

  /** from 의 문장 run 에 든 줄이 to 의 같은 문장에도 있는가. */
  private static boolean moved(String run, String from, String to) {
    Set<String> lines = inside(run, to);
    return inside(run, from).stream().anyMatch(lines::contains);
  }

  /** text 의 문장 run 들에 든 줄. */
  private static Set<String> inside(String run, String text) {
    Set<String> out = new LinkedHashSet<>();
    for (Matcher m = RUNS.matcher(text); m.find(); ) {
      if (!m.group(1).equals(run)) continue;
      int depth = 0;
      int k = m.end();
      for (; k < text.length() && (depth > 0 || "([{".indexOf(text.charAt(k)) >= 0 || k == m.end()); k++) depth += "([{".indexOf(text.charAt(k)) >= 0 ? 1 : ")]}".indexOf(text.charAt(k)) >= 0 ? -1 : 0;
      for (String l : text.substring(m.end(), k).split("\n")) if (!l.replaceAll("\\b(?:async|function)\\b|\\W", "").isEmpty()) out.add(l.strip());
    }
    return out;
  }

  /** 태그 하나와 그 속성들(이름, 값). */
  private record Tag(String name, List<Map.Entry<String, String>> attributes) {}

  /** script · style 밖의 태그들. */
  private static List<Tag> tags(String name, String text) {
    boolean jsx = name.endsWith("x");
    // useState<Row>( · FC<Props> 의 타입은 태그가 아니다.
    String page = jsx ? hollow(name.endsWith(".tsx") ? text.replaceAll("(?<=[\\w$])<", " ") : text) : STYLE.matcher(SCRIPT.matcher(text).replaceAll("$1$3")).replaceAll("$1$3");
    List<Tag> out = new ArrayList<>();
    Matcher m = MARKUP.matcher(page.replaceAll("(?s)<!--.*?-->", " "));
    while (m.find()) {
      Tag tag = new Tag(m.group(1), new ArrayList<>());
      Matcher a = ATTRIBUTE.matcher(m.group(2));
      // 반복의 key 는 옮겨 가는 것이라 FrontHabits 가 본다.
      while (a.find()) if (!jsx || !a.group(1).equals("key")) tag.attributes.add(Map.entry(same(a.group(1)), a.group().substring(a.group(1).length()).replaceFirst("\\s*=\\s*", "")));
      out.add(tag);
    }
    return out;
  }

  /** 같은 일을 하는 속성은 이름이 같다: title · :title · v-bind:title, @click · v-on:click, v-model · v-model.trim, visible.sync · v-model:visible, v-if · v-show. */
  private static String same(String attribute) {
    return attribute.replaceFirst("^(?:v-bind)?:(?=.)|^v-model:|^(?=v-model)", "").replaceFirst("^v-on:", "@").replaceFirst("^(?:v-else-if|v-show)$", "v-if").replaceFirst("(?<=^v-model)\\..*|\\.(?:sync|native|trim|number|lazy)$", "");
  }

  /** 견줄 태그 수의 곱이 이보다 크면 바뀐 곳 전체를 한 곳으로 본다. */
  private static final int TAG_CELLS = 4_000_000;
  private static final Pattern LOOP = Pattern.compile("\\bv-for\\b|\\.map\\(|<c:forEach\\b|\\.each\\(|\\{#each\\b");

  /** 「&lt;태그 속성&gt;」 과 「&lt;태그&gt;」 가운데 빠진 것. 다른 태그나 반복으로 바꾼 태그, 같은 태그의 다른 이벤트로 옮긴 함수는 빠진 것이 아니다. */
  private static List<String> dropped(String name, String before, String after) {
    List<Tag> was = tags(name, before);
    List<Tag> is = tags(name, after);
    Map<String, Integer> left = new LinkedHashMap<>();
    for (Tag t : was) for (String s : names(t)) left.merge(s, 1, Integer::sum);
    for (Tag t : is) for (String s : names(t)) left.merge(s, -1, Integer::sum);
    boolean loop = LOOP.matcher(after).results().count() > LOOP.matcher(before).results().count();
    int head = 0;
    while (head < Math.min(was.size(), is.size()) && was.get(head).equals(is.get(head))) head++;
    int tail = 0;
    while (tail < Math.min(was.size(), is.size()) - head && was.get(was.size() - 1 - tail).equals(is.get(is.size() - 1 - tail))) tail++;
    was = was.subList(head, was.size() - tail);
    is = is.subList(head, is.size() - tail);
    List<String> out = new ArrayList<>();
    boolean big = (long)was.size() * is.size() > TAG_CELLS;
    int[][] same = new int[big ? 1 : was.size() + 1][big ? 1 : is.size() + 1];
    if (!big) for (int a = was.size() - 1; a >= 0; a--) for (int b = is.size() - 1; b >= 0; b--) same[a][b] = was.get(a).equals(is.get(b)) ? same[a + 1][b + 1] + 1 : Math.max(same[a + 1][b], same[a][b + 1]);
    int a = 0;
    int b = 0;
    int fromA = 0;
    int fromB = 0;
    while (!big && a < was.size() && b < is.size()) {
      if (!was.get(a).equals(is.get(b))) {
        if (same[a + 1][b] >= same[a][b + 1]) a++; else b++;
        continue;
      }
      replaced(was.subList(fromA, a++), is.subList(fromB, b++), loop, out);
      fromA = a;
      fromB = b;
    }
    replaced(was.subList(fromA, was.size()), is.subList(fromB, is.size()), loop, out);
    // 다른 곳으로 옮긴 것은 빠진 것이 아니다.
    out.removeIf(s -> left.merge(s, -1, Integer::sum) < 0);
    return out;
  }

  private static List<String> names(Tag t) {
    List<String> out = new ArrayList<>(List.of("<" + t.name + ">"));
    for (Map.Entry<String, String> a : t.attributes) out.add("<" + t.name + " " + a.getKey() + ">");
    return out;
  }

  /** 한 곳의 태그 was 를 is 로 바꿨을 때 빠진 것을 out 에 적는다. loop 면 답에 반복이 늘었다. */
  private static void replaced(List<Tag> was, List<Tag> is, boolean loop, List<String> out) {
    List<Tag> rest = new ArrayList<>(is);
    List<Tag> gone = new ArrayList<>();
    for (Tag t : was) {
      Tag now = rest.stream().filter(n -> n.name.equals(t.name)).findFirst().orElse(null);
      if (now == null) {
        gone.add(t);
        continue;
      }
      rest.remove(now);
      List<String> lost = names(t);
      for (String s : names(now)) lost.remove(s);
      for (Map.Entry<String, String> a : t.attributes) if (event(a.getKey()) && now.attributes.stream().anyMatch(n -> event(n.getKey()) && n.getValue().equals(a.getValue()) && t.attributes.stream().noneMatch(o -> o.getKey().equals(n.getKey())))) lost.remove("<" + t.name + " " + a.getKey() + ">");
      out.addAll(lost);
    }
    for (Tag t : gone) if (!rest.isEmpty()) rest.remove(0); else if (!loop || is.stream().noneMatch(n -> n.name.equals(t.name))) out.addAll(names(t));
  }

  private static boolean event(String attribute) { return attribute.startsWith("@") || attribute.startsWith("on"); }

  private static List<String> styles(String name, String text) {
    StringBuilder css = new StringBuilder(name.endsWith("css") ? text : "");
    Matcher m = STYLE.matcher(text);
    while (m.find()) css.append(m.group(2)).append('\n');
    List<String> out = new ArrayList<>();
    for (String s : all(RULE, css.toString().replaceAll("(?s)/\\*.*?\\*/", " "))) out.add(s.strip());
    return out;
  }

  /** 두 매퍼에 다 있고 글이 달라진 문장 · sql 조각마다 빠지거나 달라진 것. 한 줄에 한 가지. */
  private static List<String> queries(String before, String after) {
    List<String> out = new ArrayList<>();
    Map<String, MapperDoc.Node> now = AnswerMerge.parts(MapperDoc.parse(after));
    for (Map.Entry<String, MapperDoc.Node> e : AnswerMerge.parts(MapperDoc.parse(before)).entrySet()) {
      MapperDoc.Node b = e.getValue();
      MapperDoc.Node a = now.get(e.getKey());
      if (a == null) {
        out.add(b.attr("id") + " 이(가) 없어졌다");
        continue;
      }
      String was = before.substring(b.start, b.end);
      String is = after.substring(a.start, a.end);
      if (!was.equals(is)) out.addAll(of(b.attr("id"), was, is, before, after));
    }
    return out;
  }

  /** 문장 하나. beforeAll · afterAll 은 그 문장이 든 글 전체로, 다른 조각으로 옮긴 것은 빠진 것으로 보지 않는다. */
  static List<String> of(@Nullable String id, String before, String after, String beforeAll, String afterAll) {
    List<String> out = new ArrayList<>();
    String head = id == null || id.isEmpty() ? "" : id + " ";
    int error = errorLine(before) > 0 ? 0 : errorLine(after);
    if (error > 0) out.add(head + "XML 에러: " + cut(after.split("\n", -1)[Math.min(error, after.split("\n", -1).length) - 1]));
    if (AiEdits.omitted(before, after)) out.add(head + ELIDED);
    add(out, head + "빠지거나 바뀐 태그 · 조건: ", gone(tags(before), tags(after), tags(beforeAll), tags(afterAll)));
    add(out, head + "빠진 파라미터: ", gone(params(before), params(after), params(beforeAll), params(afterAll)));
    Set<String> lost = new LinkedHashSet<>();
    List<String> changed = new ArrayList<>();
    Map<String, List<String>> was = columns(before);
    Map<String, List<String>> is = columns(after);
    was.forEach((name, all) -> {
      List<String> left = is.get(name);
      if (left == null) {
        lost.add(name);
        return;
      }
      List<String> rest = new ArrayList<>(left);
      for (String one : all) {
        // 서브쿼리를 조인으로 바꾸면 식이 달라지는 것이 맞다.
        if (removeSame(rest, one) || NESTED.matcher(one).find()) continue;
        changed.add(name + " (" + cut(one) + " → " + cut(rest.isEmpty() ? left.get(0) : rest.get(0)) + ")");
      }
    });
    if (id != null) for (String n : AiNames.dropped(wrap(id, before), wrap(id, after))) {
      String name = n.substring(n.indexOf(':') + 1).strip();
      // 함수는 칼럼이 아니다. 「칼럼(+)」 은 칼럼이다.
      if (Pattern.compile("(?i)(?<![\\w$])" + Pattern.quote(name) + "\\s*\\((?!\\s*\\+)").matcher(before).find()) continue;
      if (!afterAll.contains(name) || !beforeAll.contains(name) || count(afterAll, name) < count(beforeAll, name)) if (lost.stream().noneMatch(name::equalsIgnoreCase)) lost.add(name);
    }
    add(out, head + "빠진 칼럼 · 테이블: ", List.copyOf(lost));
    add(out, head + "식이 달라진 칼럼: ", changed);
    add(out, head + "빠진 주석: ", reworded(gone(comments(COMMENT, before), comments(COMMENT, after), comments(COMMENT, beforeAll), comments(COMMENT, afterAll)), comments(COMMENT, before), comments(COMMENT, after)));
    return out;
  }

  /** 조회 칼럼의 이름들이 반 넘게 같은, 같은 쿼리를 고친 것인가. */
  static boolean alike(String before, String after) {
    Set<String> was = columns(before).keySet();
    Set<String> is = new LinkedHashSet<>(columns(after).keySet());
    is.retainAll(was);
    return !was.isEmpty() && is.size() * 2 >= was.size();
  }

  private static String wrap(String id, String text) { return "<sql id=\"" + id + "\">" + text.replaceAll("</?(?:select|insert|update|delete|sql)\\b[^>]*>", " ") + "</sql>"; }

  private static int count(String text, String name) {
    int n = 0;
    Matcher m = Pattern.compile("(?i)(?<![\\w$])" + Pattern.quote(name) + "(?![\\w$])").matcher(text);
    while (m.find()) n++;
    return n;
  }

  private static void add(List<String> out, String head, List<String> items) {
    if (items.isEmpty()) return;
    List<String> some = new ArrayList<>();
    for (String s : items.subList(0, Math.min(SHOWN, items.size()))) some.add(cut(s));
    out.add(head + String.join(", ", some) + (items.size() > SHOWN ? " 외 " + (items.size() - SHOWN) + "개" : ""));
  }

  private static String cut(String s) {
    String one = s.strip().replaceAll("\\s+", " ");
    return one.length() > LONG ? one.substring(0, LONG) + "…" : one;
  }

  private static List<String> gone(List<String> was, List<String> is) { return gone(was, is, was, is); }

  /** was 에 있고 is 에 없는 것. 글 전체에서 줄지 않았으면(옮겼으면) 뺀다. 빈칸이 다른 것은 같은 것이다. */
  private static List<String> gone(List<String> was, List<String> is, List<String> wasAll, List<String> isAll) {
    List<String> rest = new ArrayList<>(is);
    List<String> out = new ArrayList<>();
    for (String s : was) if (!removeSame(rest, s) && same(isAll, s) < same(wasAll, s)) out.add(s);
    return out;
  }

  private static boolean removeSame(List<String> in, String one) {
    for (int k = 0; k < in.size(); k++) {
      if (!plain(in.get(k)).equals(plain(one))) continue;
      in.remove(k);
      return true;
    }
    return false;
  }

  private static int same(List<String> all, String one) {
    int n = 0;
    for (String s : all) if (plain(s).equals(plain(one))) n++;
    return n;
  }

  /** 문자열 밖의 빈칸 · 대소문자를 없앤 글. */
  private static String plain(String s) {
    StringBuilder b = new StringBuilder();
    Matcher m = PIECE.matcher(s);
    while (m.find()) if (!m.group().isBlank() || m.group().startsWith("'")) b.append(m.group().startsWith("'") ? m.group() : m.group().toUpperCase(Locale.ROOT));
    return b.toString();
  }

  private static List<String> tags(String text) {
    List<String> out = new ArrayList<>();
    Deque<MapperDoc.Node> todo = new ArrayDeque<>(MapperDoc.parse(text).root.children);
    while (!todo.isEmpty()) {
      MapperDoc.Node n = todo.poll();
      if (n.name == null) continue;
      List<MapperDoc.Node> inside = new ArrayList<>(n.children);
      for (int k = inside.size() - 1; k >= 0; k--) todo.addFirst(inside.get(k));
      if (n.name.equals("mapper")) continue;
      if (MapperDoc.STATEMENT_TAGS.contains(n.name) || n.name.equals("sql") || n.name.equals("resultMap")) {
        n.attrs.forEach((k, v) -> {
          if (!k.equals("id")) out.add(k + "=\"" + v + "\"");
        });
        continue;
      }
      StringBuilder b = new StringBuilder("<" + n.name);
      if (CONDITIONS.contains(n.name)) b.append(" test=\"").append(n.attr("test")).append('"');
      else n.attrs.forEach((k, v) -> b.append(' ').append(k).append("=\"").append(v).append('"'));
      out.add(b.append('>').toString());
    }
    return out;
  }

  private static List<String> params(String text) {
    Set<String> out = new LinkedHashSet<>();
    Matcher m = PARAM.matcher(text);
    while (m.find()) out.add(m.group(1));
    return List.copyOf(out);
  }

  /** 주석의 줄마다. 문서 주석에 한 줄만 더해도 나머지는 같은 것이다. */
  private static List<String> comments(Pattern p, String text) {
    List<String> out = new ArrayList<>();
    Matcher m = p.matcher(text);
    while (m.find()) {
      String s = m.group(1) != null ? m.group(1) : m.group(2) != null ? m.group(2) : m.group(3);
      if (s == null) continue;
      for (String line : s.split("\n")) if (line.chars().anyMatch(Character::isLetterOrDigit)) out.add(line.strip().replaceFirst("^\\*+\\s*", ""));
    }
    return out;
  }

  /** gone 에서 새 주석이 그 말을 담아 더 자세히 쓴 것을 뺀다. */
  private static List<String> reworded(List<String> gone, List<String> was, List<String> is) {
    gone.removeIf(s -> is.stream().anyMatch(n -> n.contains(s) && !was.contains(n)));
    return gone;
  }

  /** 바깥 SELECT 와 FROM · WITH 안 SELECT 의 칼럼: 내보내는 이름(대문자) → 식들. */
  private static Map<String, List<String>> columns(String text) {
    StringBuilder b = new StringBuilder();
    Matcher c = COMMENT.matcher(text);
    while (c.find()) c.appendReplacement(b, Matcher.quoteReplacement(c.group().startsWith("'") ? c.group() : " "));
    c.appendTail(b);
    String sql = TAG.matcher(b).replaceAll(" ");
    String masked = SqlParts.mask(sql);
    int[] depth = SqlParts.depth(masked);
    List<int[]> words = new ArrayList<>();
    Matcher m = SELECT.matcher(masked);
    while (m.find()) words.add(new int[]{m.start(), m.end(), depth[m.start()]});
    Map<String, List<String>> out = new LinkedHashMap<>();
    for (int k = 0; k < words.size(); k++) {
      int[] w = words.get(k);
      if (Character.toUpperCase(masked.charAt(w[0])) != 'S' || !shows(masked, depth, words, k)) continue;
      int end = masked.length();
      for (int j = k + 1; j < words.size(); j++) {
        if (words.get(j)[2] != w[2]) continue;
        end = words.get(j)[0];
        break;
      }
      for (String item : SqlParts.splitCommas(ITEM_HEAD.matcher(sql.substring(w[1], end)).replaceFirst(""))) {
        Matcher n = NAME.matcher(item);
        if (n.find()) out.computeIfAbsent(n.group(1).toUpperCase(Locale.ROOT), x -> new ArrayList<>()).add(item);
      }
    }
    return out;
  }

  /** 결과로 나가는 SELECT 인가. 칼럼 · 조건 자리의 서브쿼리는 아니다. */
  private static boolean shows(String masked, int[] depth, List<int[]> words, int at) {
    int[] w = words.get(at);
    if (w[2] == 0) return true;
    int open = w[0];
    while (open > 0 && !(masked.charAt(open) == '(' && depth[open] == w[2] - 1)) open--;
    if (VIEW.matcher(masked.substring(Math.max(0, open - LONG), open)).find()) return true;
    for (int j = at - 1; j >= 0; j--) if (words.get(j)[2] == w[2] - 1 && words.get(j)[0] < open) return Character.toUpperCase(masked.charAt(words.get(j)[0])) == 'F';
    return false;
  }

  /** 문장 하나의 글에서 XML 문법이 틀린 줄(1부터). 맞으면 0. */
  static int errorLine(String part) {
    try {
      SAXParserFactory.newInstance().newSAXParser().parse(new InputSource(new StringReader("<part>" + part + "</part>")), new DefaultHandler());
      return 0;
    }
    catch (SAXParseException e) {
      return Math.max(1, e.getLineNumber());
    }
    catch (SAXException | IOException | ParserConfigurationException e) {
      return 0;
    }
  }
}
