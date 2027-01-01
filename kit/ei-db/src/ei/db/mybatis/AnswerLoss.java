package ei.db.mybatis;

import ei.db.ai.AiCuts;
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
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * AI 가 고친 글을 원본과 견줘 빠지거나 달라진 것을 찾는다. 한 줄에 한 가지. before 가 비었으면 새 파일이다. IntelliJ 클래스를 쓰지 않는다.
 * 쿼리: 동적 태그 · 조건 · 파라미터 · 조회 칼럼 · 외부 조인 · ORDER BY · 주석 · XML 에러. 자바: 메서드 · 필드 · 어노테이션 · 예외 처리 · 매퍼와 서비스 호출. 자바 · 화면: 주석 · import · 태그 속성 · style.
 */
public final class AnswerLoss {
  private AnswerLoss() {}

  private static final Pattern CODE_COMMENT = Pattern.compile("\"(?:\\\\.|[^\"\\\\\\n]++)*+\"|'(?:\\\\.|[^'\\\\\\n]++)*+'|`[^`]*`|<!--([\\s\\S]*?)-->|/\\*([\\s\\S]*?)\\*/|(?<!:)//([^\\n]*)");
  private static final Pattern MARKUP = Pattern.compile("<([A-Za-z][\\w.:-]*)((?:\\s+[^\\s=>/]+(?:\\s*=\\s*(?:\"[^\"]*\"|'[^']*'|\\{[^}]*}))?)*)\\s*/?>");
  private static final Pattern ATTRIBUTE = Pattern.compile("([^\\s=>/\"']+)(?:\\s*=\\s*(?:\"[^\"]*\"|'[^']*'|\\{[^}]*}))?");
  private static final Pattern SCRIPT = Pattern.compile("(?is)(<script\\b[^>]*>)(.*?)(</script>)");
  private static final Pattern STYLE = Pattern.compile("(?is)(<style\\b[^>]*>)(.*?)(</style>)");
  private static final Pattern RULE = Pattern.compile("(?<![^{};])([^{};]++)\\{");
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
  /** 한 가지가 이만큼 빠졌으면 더 견주지 않는다. */
  private static final int MANY = 100;

  /** name 은 파일 이름. */
  public static List<String> of(String name, String before, String after) { return of(name, before, after, "", Set.of()); }

  /** told 는 질문과 답, fresh 는 답이 새로 만든 파일의 코드들과, 옮기라고 했으면 같이 고친 파일의 새 줄들. 지운다고 말했거나 거기로 옮긴 것은 빠진 것이 아니다. */
  static List<String> of(String name, String before, String after, String told, Set<String> fresh) {
    if (before.equals(after)) return List.of();
    if (before.isBlank()) return fresh(name, after);
    String said = AnswerWhole.prose(told);
    if (name.endsWith(".xml")) return MapperDoc.isMapperText(before) ? queries(before, after, said) : List.of();
    List<String> out = new ArrayList<>();
    if (AiEdits.omitted(before, after)) out.add(ELIDED);
    Set<String> to = MOVES.matcher(said).find() ? fresh : Set.of();
    boolean same = Set.copyOf(AiLinks.methods(before)).equals(Set.copyOf(AiLinks.methods(after)));
    // script setup 이나 함수 컴포넌트로 바꾸면 옵션 · 생명 주기 함수의 이름은 없어지는 것이 맞다.
    boolean turned = SETUP.matcher(after).find() && !SETUP.matcher(before).find() || CLASS_COMPONENT.matcher(before).find() && !CLASS_COMPONENT.matcher(after).find();
    List<String> methods = gone(AiLinks.methods(STYLE.matcher(before).replaceAll("")), AiLinks.methods(STYLE.matcher(after).replaceAll("")));
    if (!methods.isEmpty() && FrontCheck.reads(name) && (paired(after) || !paired(before))) methods.removeAll(kept(name, before, after, methods));
    // 다른 파일로 옮기고 가져와 쓰는 것은 없어진 것이 아니다.
    if (!methods.isEmpty() && FrontCheck.reads(name)) {
      Set<String> brought = imported(after);
      String rest = IMPORT.matcher(STRINGS.matcher(after).replaceAll(" ")).replaceAll(" ");
      methods.removeIf(n -> brought.contains(n) && count(rest, n) > 0);
      if (!to.isEmpty()) methods.removeAll(to.stream().flatMap(f -> AiLinks.methods(f).stream()).toList());
      if (turned) methods.removeAll(LIFE);
    }
    if (name.endsWith(".java")) java(out, before, after, methods, said, fresh);
    else add(out, "없어진 메서드: ", methods);
    if (PAGE.matcher(name).find()) {
      add(out, "빠진 태그 속성: ", dropped(name, before, after, to));
      List<String> rules = gone(styles(name, before), styles(name, after));
      // 화면에서 쓰던 class 의 이름을 바꿨거나 그 태그가 없어졌으면 그 스타일은 없는 것이 맞다.
      String was = STYLE.matcher(before).replaceAll(" ");
      String is = STYLE.matcher(after).replaceAll(" ");
      if (!name.endsWith("css")) rules.removeIf(r -> CLASS_NAME.matcher(r).results().anyMatch(c -> classed(was, c.group(1)) && !classed(is, c.group(1))));
      add(out, "빠진 style: ", rules);
    }
    if (FrontCheck.reads(name)) {
      for (String l : FrontCheck.problems(name, before, after)) {
        // JSP 에서 붙이는 .js 로 옮긴 함수는 그대로 쓸 수 있다.
        if (!l.startsWith(FrontCheck.GONE) || to.isEmpty() || !PLAIN_PAGE.matcher(name).find()) out.add(l);
        else add(out, FrontCheck.GONE, Stream.of(l.substring(FrontCheck.GONE.length()).split(", ")).filter(n -> to.stream().noneMatch(f -> AiLinks.methods(f).contains(n))).toList());
      }
      // 함수가 그대로이고 요청도 그대로 기다리는데 그 함수의 catch 가 없어졌다. 에러 처리를 말했거나 onError · isError 로 바꿨으면 아니다.
      if (same && WAITS.matcher(after).find() && !HANDLED.matcher(after).find() && !ERRORS_TOLD.matcher(said).find() && !turned && all(FRONT_CATCH, bare(after + "\n" + String.join("\n", to))).size() < all(FRONT_CATCH, bare(before)).size() && uncaught(name, before, after)) add(out, "빠진 예외 처리: ", List.of("catch"));
      List<String> entries = gone(all(ENTRY, before), all(ENTRY, after));
      List<String> added = entries.isEmpty() ? List.of() : gone(all(ENTRY, after), all(ENTRY, before));
      // 「custName 을 customerName 으로」 처럼 말한 대로 이름을 바꾼 것이다.
      entries.removeIf(e -> added.stream().anyMatch(n -> Pattern.compile("(?<![\\w$])" + Pattern.quote(e) + "(?![\\w$])[^\\n]{0,10}(?<![\\w$])" + Pattern.quote(n) + "[`'\"\\s]{0,3}으?로").matcher(said).find()));
      add(out, "빠진 칼럼 · 항목: ", entries);
      List<String> runs = gone(all(RUNS, ready(before)), all(RUNS, ready(after)));
      runs.removeIf(r -> AnswerFront.drops(told, r) || fresh.stream().anyMatch(f -> moved(r, ready(before), ready(f))) || turned && !r.startsWith("on") || INSTEAD.containsKey(r) && count(after, INSTEAD.get(r)) > count(before, INSTEAD.get(r)));
      add(out, "빠진 문장 · 옵션: ", runs);
    }
    else {
      if (name.endsWith(".java") && paired(before) && !paired(after)) out.add(UNPAIRED);
      Set<String> used = new LinkedHashSet<>(imported(before));
      used.removeAll(imported(after));
      // import a.b.*; 로 묶었거나 같은 패키지의 것이면 없어도 된다.
      Set<String> covered = new LinkedHashSet<>(all(STAR, after));
      covered.addAll(all(PACKAGE, after));
      for (Matcher m = SINGLE.matcher(before); m.find(); ) if (covered.contains(m.group(1))) used.remove(m.group(2));
      String rest = PACKAGE.matcher(IMPORT.matcher(bare(after)).replaceAll(" ")).replaceAll(" ");
      used.removeIf(n -> !uses(rest, n));
      add(out, "쓰는데 빠진 import: ", List.copyOf(used));
    }
    List<String> notes = comments(CODE_COMMENT, name.endsWith(".java") ? written(before, after) : before);
    add(out, "빠진 주석: ", reworded(gone(notes, comments(CODE_COMMENT, after + "\n" + String.join("\n", fresh))), notes, comments(CODE_COMMENT, after), after, said));
    return out;
  }

  /** 에러를 잡던 함수가 요청은 그대로 기다리면서 하나도 잡지 않는가. 함수 밖의 코드는 모아서 하나로 본다. */
  private static boolean uncaught(String name, String before, String after) {
    Map<String, String> was = functions(name, before);
    Map<String, String> is = functions(name, after);
    return was.entrySet().stream().anyMatch(e -> is.containsKey(e.getKey()) && FRONT_CATCH.matcher(e.getValue()).find() && WAITS.matcher(is.get(e.getKey())).find() && !FRONT_CATCH.matcher(is.get(e.getKey())).find());
  }

  /** 함수마다 이름과 글. 이름이 같은 것은 모으고, 함수 밖의 글은 빈 이름에 둔다. */
  private static Map<String, String> functions(String name, String text) {
    Map<String, String> out = new HashMap<>();
    StringBuilder rest = new StringBuilder();
    int from = 0;
    for (FrontCheck.Unit u : FrontCheck.units(name, text).stream().filter(u -> u.head().equals(FrontCheck.FUNCTION)).sorted(Comparator.comparingInt(FrontCheck.Unit::from)).toList()) {
      out.merge(u.name(), bare(text.substring(u.from(), u.to())), (a, b) -> a + "\n" + b);
      if (u.from() > from) rest.append(text, from, u.from()).append('\n');
      from = Math.max(from, u.to());
    }
    out.put("", bare(rest.append(text.substring(from)).toString()));
    return out;
  }

  /** 있던 코드를 다른 파일로 옮긴다는 말. */
  static final Pattern MOVES = Pattern.compile("옮|분리|추출|떼어|나[누눠눴]|별도|로 ?빼|(?i:extract)");
  private static final Pattern PLAIN_PAGE = Pattern.compile("(?i)\\.(?:jspf?|html?|tag)$");
  private static final Pattern SETUP = Pattern.compile("<script\\b[^>]*\\bsetup\\b");
  private static final Pattern CLASS_COMPONENT = Pattern.compile("\\bclass\\s+\\w+\\s+extends\\s+(?:React\\.)?(?:Pure)?Component\\b");
  private static final Set<String> LIFE = Set.of("data", "setup", "beforeCreate", "created", "beforeMount", "mounted", "beforeUpdate", "updated", "beforeDestroy", "destroyed", "beforeUnmount", "unmounted", "get", "set", "handler", "constructor", "render", "componentDidMount", "componentDidUpdate", "componentWillUnmount");
  /** 같은 일을 하는 다른 것. */
  private static final Map<String, String> INSTEAD = Map.of("watch", "watchEffect", "useEffect", "useQuery");
  /** 부른 쪽에 그대로 넘기는 .catch(reject) 는 뺀다. */
  private static final Pattern FRONT_CATCH = Pattern.compile("(?<![\\w$])(catch)\\s*+(?:\\{|\\((?!\\s*+(?:reject\\s*+\\)|\\(?+\\s*+([\\w$]++)\\s*+\\)?+\\s*+=>\\s*+\\{?+\\s*+(?:return\\s++)?+(?:Promise\\s*+\\.\\s*+)?+reject\\(\\s*+\\2\\s*+\\))))");
  private static final Pattern WAITS = Pattern.compile("\\bawait\\b|\\.then\\(");
  private static final Pattern HANDLED = Pattern.compile("\\b(?:isError|onError)\\b");
  private static final Pattern ERRORS_TOLD = Pattern.compile("(?i)예외|에러|오류|catch|error");
  private static final Pattern CLASS_NAME = Pattern.compile("\\.([A-Za-z_][\\w-]*+)");

  private static boolean classed(String text, String name) { return text.contains(name) && Pattern.compile("(?<![\\w-])" + Pattern.quote(name) + "(?![\\w-])").matcher(text).find(); }

  /** before 에서, after 의 롬복이 대신 만들어 주는 메서드를 위의 주석까지 뺀 글. */
  private static String written(String before, String after) {
    List<String> made = made(bare(before), bare(after));
    if (made.isEmpty()) return before;
    List<String> names = AiLinks.methods(before);
    List<int[]> at = AiLinks.units(before, false);
    StringBuilder out = new StringBuilder(before);
    for (int k = names.size() - 1; k >= 0; k--) if (made.contains(names.get(k))) out.delete(at.get(k)[0], at.get(k)[1]);
    return out.toString();
  }

  private static final Pattern PACKAGE = Pattern.compile("(?m)^\\s*+package\\s++([\\w.]++)\\s*+;");
  private static final Pattern STAR = Pattern.compile("(?m)^\\s*+import\\s++(?:static\\s++)?([\\w.]+)\\.\\*\\s*+;");
  private static final Pattern SINGLE = Pattern.compile("(?m)^\\s*+import\\s++(?:static\\s++)?([\\w.]+)\\.(\\w+)\\s*+;");
  private static final String TYPE = "[A-Za-z_][\\w.]*+(?:<[^;(){}=]*>)?(?:\\s*+\\[])*+";
  private static final Pattern FIELD = Pattern.compile("(?<![\\w$])(?:private|protected|public)\\s++(?:(?:static|final|volatile|transient)\\s++)*+(" + TYPE + "\\s++\\w++)\\s*+[=;,]");
  static final Pattern ABSTRACT = Pattern.compile("(?m)^[ \\t]*+(?:@\\w++(?:\\([^()]*+(?:\\([^()]*+\\)[^()]*+)*+\\))?\\s++)*+(?:(?:public|protected|abstract)\\s++)*+(?:<[^;(){}=]*>\\s*+)?((?!(?:return|throw|new|else|package|import)\\b)" + TYPE + "\\s++\\w++)\\s*+(\\([^;{}()]*+(?:\\([^()]*+\\)[^;{}()]*+)*+\\))\\s*+(?:(?:throws|default)\\s[^;]++)?;");
  private static final Pattern BODILESS = Pattern.compile("\\binterface\\s+\\w|\\babstract\\s+class\\b");
  private static final Pattern EXTENDS = Pattern.compile("\\bclass\\s+\\w+[^{]*?\\bextends\\s+(\\w+)");
  private static final Pattern CATCH = Pattern.compile("(?<![\\w$])(catch\\s*+\\(\\s*+(?:final\\s++)?[\\w.| ]+?)\\s\\w++\\s*+\\)");
  private static final Pattern THROW = Pattern.compile("(?<![\\w$])(new\\s++\\w*+(?<=Exception|Error)(?=\\s*+\\()|orElseThrow\\b|requireNonNull\\b|Assert\\.\\w++)");
  private static final String BEANS = "(?:Mapper|DAO|Dao|Repository|Service|Client)";
  private static final Pattern BEAN = Pattern.compile(BEANS + "$");
  private static final Pattern BEAN_CALL = Pattern.compile("(?<![\\w.])(?:this\\.)?([a-z]\\w*" + BEANS + "\\.\\w++)\\s*+\\(");
  /** 값을 읽기만 하는 호출. 같은 것을 두 번 부르던 것을 한 번으로 줄여도 된다. */
  private static final Pattern READING = Pattern.compile("(?i)\\.(?:select|get|find|count|search|list|exists?)\\w*+$");
  private static final Pattern METHOD = Pattern.compile("(?:\\.|::)(\\w++)(?!\\s*+=)");
  /** 이름 속의 낱말. Nm · Cd 처럼 흔한 두 글자 꼬리는 뺀다. */
  private static final Pattern WORDS = Pattern.compile("[A-Z]?[a-z]{2,}|[A-Z]{2,}(?![a-z])");
  private static final Pattern ANNOTATED = Pattern.compile("(?<![\\w$.])@(?!interface\\b)[A-Z]\\w*+");
  private static final Pattern OPTION = Pattern.compile("(?:^|,)\\s*+(\\w++)\\s*+=(?!=)");
  /** 요청 값 하나를 받는 파라미터: 어노테이션, 그 옵션, 타입, 이름. */
  private static final Pattern REQUESTED = Pattern.compile("(@(?:RequestParam|RequestHeader|CookieValue))\\s*+(?:\\(([^()]*+)\\)\\s*+)?(?:final\\s++)?(" + TYPE + ")\\s++(\\w++)\\s*+[,)]");
  /** 값이 없어도 되게 하는 옵션. */
  private static final Pattern OPTIONAL = Pattern.compile("\\b(?:(required)\\s*+=\\s*+false\\b|(defaultValue)\\s*+=)");
  /** 같은 객체의 메서드 부르기나 선언. */
  private static final Pattern OWN_CALL = Pattern.compile("(?:(?<![\\w$.])|(?<=\\bthis\\.))([a-z]\\w*+)\\s*+\\(|(?<=\\bthis::)([a-z]\\w*+)");
  /** 파라미터에 붙은 것 가운데 빠지면 검증이나 바디 읽기가 조용히 멈추는 것. */
  private static final Set<String> CHECKED = Set.of("@Valid", "@Validated", "@RequestBody");
  /** 서로 바꿔 쓰는 어노테이션들. */
  private static final List<Pattern> FAMILIES = List.of(Pattern.compile("@(?:Request|Get|Post|Put|Delete|Patch)Mapping"), Pattern.compile("@(?:Data|Getter|Value)"), Pattern.compile("@Not(?:Null|Blank|Empty)"), Pattern.compile("@Valid(?:ated)?"), Pattern.compile("@(?:RequestBody|ModelAttribute|RequestPart)"), Pattern.compile("@(?:Repository|Mapper)"), Pattern.compile("@(?:Rest)?Controller"),
    Pattern.compile("@(?:Api\\w*+|Tag|Operation|Parameters?|Schema|Hidden)"));
  /** 하나가 여럿을 대신하는 어노테이션 → 대신할 수 있는 것. */
  private static final Map<String, Pattern> COVERS = Map.of("@RequiredArgsConstructor", Pattern.compile("@(?:Autowired|Resource|Inject)"), "@AllArgsConstructor", Pattern.compile("@(?:Autowired|Resource|Inject)"), "@RestController", Pattern.compile("@ResponseBody"), "@Data", Pattern.compile("@(?:Setter|ToString|RequiredArgsConstructor)"));
  private static final Pattern INJECTED = Pattern.compile("@(?:Autowired|Resource|Inject)");
  /** 생성자를 만드는 어노테이션. 직접 쓴 생성자나 필드 주입이 대신한다. */
  private static final Pattern MAKER = Pattern.compile("@(?:Required|All)ArgsConstructor");
  /** 클래스에 붙인 @Transactional. 메서드마다 붙인 것을 대신한다. */
  private static final Pattern WHOLE_TRANSACTION = Pattern.compile("@Transactional\\b[^;{}]*?\\bclass\\s");
  private static final Pattern ASSIGNED = Pattern.compile("\\bthis\\.\\w++\\s*+=\\s*+\\w++\\s*+;");
  /** 빼거나 풀어 써도 하는 일이 같은 옵션. */
  private static final String SOFT_OPTION = "@Transactional(readOnly)";

  /** 자바 파일에서 빠진 것. methods 는 몸이 있는 메서드 가운데 이름이 없어진 것, said 는 질문과 답에서 코드를 뺀 말, fresh 는 답이 새로 만든 파일의 코드들. */
  private static void java(List<String> out, String before, String after, List<String> methods, String said, Set<String> fresh) {
    if (!methods.isEmpty()) methods.removeAll(renamed(before, after, methods));
    Predicate<String> moved = n -> fresh.stream().anyMatch(f -> count(f, n) > 0);
    String was = bare(before);
    String is = bare(after);
    if (BODILESS.matcher(was).find()) methods.addAll(members(all(ABSTRACT, was), all(ABSTRACT, is), AiLinks.methods(after), (a, b) -> related(a, b) && (verb(a).equals(verb(b)) || signatures(was, a).stream().anyMatch(signatures(is, b)::contains))));
    methods.removeIf(moved);
    for (String m : made(was, is)) methods.remove(m);
    add(out, "없어진 메서드: ", methods);
    // 부모 클래스를 새로 두었으면 필드가 그리로 옮겨 간 것일 수 있다.
    List<String> fields = all(EXTENDS, was).containsAll(all(EXTENDS, is)) ? members(all(FIELD, was), all(FIELD, is), List.of(), (a, b) -> related(a, b) || BEAN.matcher(a).find() && BEAN.matcher(b).find() && !uses(IMPORT.matcher(is).replaceAll(" "), a)) : new ArrayList<>();
    fields.removeIf(moved);
    add(out, "빠진 필드: ", fields);
    List<String> had = annotations(was, false);
    List<String> now = annotations(is, false);
    List<String> lost = gone(had, now);
    boolean built = ASSIGNED.matcher(is).results().count() > ASSIGNED.matcher(was).results().count();
    List<String> gone = new ArrayList<>(lost);
    if (WHOLE_TRANSACTION.matcher(is).find() && !WHOLE_TRANSACTION.matcher(was).find()) gone.removeIf("@Transactional"::equals);
    boolean injected = family(INJECTED, now) > family(INJECTED, had);
    gone.removeIf(a -> MAKER.matcher(a).matches() && (built || injected) || FAMILIES.stream().anyMatch(f -> f.matcher(a).matches() && family(f, now) >= family(f, had))
      || COVERS.entrySet().stream().anyMatch(e -> e.getValue().matcher(a).matches() && (now.contains(e.getKey()) && !had.contains(e.getKey()) || built && !a.equals("@ResponseBody"))));
    add(out, "빠진 어노테이션: ", gone);
    List<String> options = gone(annotations(was, true), annotations(is, true));
    options.removeIf(o -> o.equals(SOFT_OPTION) || lost.contains(o.substring(0, o.indexOf('('))));
    if (!said.contains("필수")) options.addAll(required(was, is));
    options.addAll(unnamed(was, is));
    add(out, "빠진 어노테이션 옵션: ", options);
    String full = shared(was, is) + (MOVES.matcher(said).find() ? "\n" + String.join("\n", fresh) : "");
    for (Pattern p : List.of(CATCH, THROW)) if (all(p, full).size() < all(p, was).size()) add(out, "빠진 예외 처리: ", gone(all(p, was), all(p, full)));
    List<String> calls = calls(all(BEAN_CALL, was), all(BEAN_CALL, full), was, full);
    calls.removeIf(c -> moved.test(last(c)));
    add(out, "빠진 호출: ", calls);
  }

  private static final Pattern GETTER = Pattern.compile("\\{\\s*+return\\s++(?:this\\s*+\\.\\s*+)?(\\w++)\\s*+;\\s*+\\}\\s*+$");
  private static final Pattern SETTER = Pattern.compile("\\{\\s*+(?:this\\s*+\\.\\s*+)?(\\w++)\\s*+=\\s*+\\w++\\s*+;\\s*+\\}\\s*+$");
  private static final Pattern FILLS = Pattern.compile("\\{\\s*+(?:this\\.\\w++\\s*+=\\s*+\\w++\\s*+;\\s*+)*+\\}\\s*+$");

  /** is 에 새로 붙인 롬복 어노테이션이 똑같이 만들어 주는, was 에 직접 쓴 getter · setter · 생성자의 이름들. */
  private static List<String> made(String was, String is) {
    List<String> added = gone(annotations(is, false), annotations(was, false));
    boolean data = added.contains("@Data") || added.contains("@Value");
    boolean get = data || added.contains("@Getter");
    boolean set = added.contains("@Data") || added.contains("@Setter");
    boolean fill = data || added.contains("@RequiredArgsConstructor");
    boolean fillAll = added.contains("@AllArgsConstructor") || added.contains("@NoArgsConstructor");
    if (!get && !set && !fill && !fillAll) return List.of();
    Map<String, String> fields = new HashMap<>();
    for (String f : all(FIELD, is)) fields.put(names(List.of(f)).get(0), type(f));
    // 값을 안 준 final 필드만 @RequiredArgsConstructor 가 받는다.
    Set<String> fixed = new LinkedHashSet<>(all(FINAL, is));
    List<String> out = new ArrayList<>();
    List<String> names = AiLinks.methods(was);
    List<int[]> at = AiLinks.units(was, false);
    for (int k = 0; k < names.size(); k++) {
      String n = names.get(k);
      String code = was.substring(at.get(k)[0], at.get(k)[1]);
      Matcher g = GETTER.matcher(code);
      Matcher s = SETTER.matcher(code);
      if (get && g.find() && n.equals(("boolean".equals(fields.get(g.group(1))) ? "is" : "get") + capital(g.group(1))) && fields.containsKey(g.group(1))) out.add(n);
      else if (set && s.find() && n.equals("set" + capital(s.group(1))) && fields.containsKey(s.group(1))) out.add(n);
      else if (Character.isUpperCase(n.charAt(0)) && FILLS.matcher(code).find() && (fillAll || fill && fixed.containsAll(all(FILLED, code)))) out.add(n);
    }
    return out;
  }

  private static final Pattern FINAL = Pattern.compile("\\bfinal\\s++" + TYPE + "\\s++(\\w++)\\s*+;");
  private static final Pattern FILLED = Pattern.compile("\\bthis\\.(\\w++)\\s*+=");

  private static String capital(String name) { return name.substring(0, 1).toUpperCase(Locale.ROOT) + name.substring(1); }

  /** 되풀이하던 코드를 메서드로 묶은 것을 풀어 센다: is 의 뒤에, 더 부르게 된 메서드의 몸을 더 부른 만큼 붙인 글. */
  private static String shared(String was, String is) {
    Map<String, Integer> before = called(was);
    Map<String, Integer> after = called(is);
    Set<String> had = Set.copyOf(AiLinks.methods(was));
    List<String> names = AiLinks.methods(is);
    List<int[]> at = AiLinks.units(is, false);
    StringBuilder out = new StringBuilder(is);
    for (int k = 0; k < names.size(); k++) {
      String n = names.get(k);
      // 새 메서드는 선언과 처음 부른 것을 뺀다.
      int more = after.getOrDefault(n, 0) - (had.contains(n) ? before.getOrDefault(n, 0) : 2);
      if (more > 0) out.append('\n').append(is.substring(at.get(k)[0], at.get(k)[1]).repeat(Math.min(more, MANY)));
    }
    return out.toString();
  }

  private static Map<String, Integer> called(String code) {
    Map<String, Integer> out = new HashMap<>();
    for (Matcher m = OWN_CALL.matcher(code); m.find(); ) out.merge(m.group(1) != null ? m.group(1) : m.group(2), 1, Integer::sum);
    return out;
  }

  /** 값이 없어도 되던 요청 파라미터가 꼭 있어야 하게 된 것: 「@RequestParam(required) 이름」. */
  private static List<String> required(String was, String is) {
    List<String> must = new ArrayList<>(requested(is, false));
    for (String n : requested(was, false)) must.remove(n);
    List<String> out = gone(requested(was, true), requested(is, true));
    out.removeIf(o -> !must.remove(o.substring(o.lastIndexOf(' ') + 1)));
    return out;
  }

  private static final Pattern NAMED_PARAM = Pattern.compile("@Param\\s*+\\([^()]*+\\)\\s*+(?:final\\s++)?" + TYPE + "\\s++(\\w++)");

  /** 파라미터가 둘 이상이고 타입이 그대로인 매퍼 메서드에서 @Param 만 빠진 것 「@Param 이름」. */
  private static List<String> unnamed(String was, String is) {
    if (!was.contains("@Param")) return List.of();
    Map<String, String> now = new HashMap<>();
    for (Matcher m = ABSTRACT.matcher(is); m.find(); ) now.put(m.group(1) + AnswerWhole.typed(m.group(2)), m.group(2));
    List<String> out = new ArrayList<>();
    for (Matcher m = ABSTRACT.matcher(was); m.find(); ) {
      String types = AnswerWhole.typed(m.group(2));
      String params = now.get(m.group(1) + types);
      if (params == null || !types.contains(",")) continue;
      List<String> named = all(NAMED_PARAM, params);
      for (String n : all(NAMED_PARAM, m.group(2))) if (!named.contains(n) && uses(params, n)) out.add("@Param " + n);
    }
    return out;
  }

  /** optional 이면 값이 없어도 되는 요청 파라미터 「@RequestParam(옵션) 이름」, 아니면 꼭 있어야 하는 것의 이름. */
  private static List<String> requested(String code, boolean optional) {
    List<String> out = new ArrayList<>();
    for (Matcher m = REQUESTED.matcher(code); m.find(); ) {
      Matcher o = OPTIONAL.matcher(m.group(2) == null ? "" : m.group(2));
      if (o.find()) {
        if (optional) out.add(m.group(1) + "(" + (o.group(1) != null ? o.group(1) : o.group(2)) + ") " + m.group(4));
      }
      else if (!optional && !m.group(3).startsWith("Optional")) out.add(m.group(4));
    }
    return out;
  }

  /** 몸이 없는 메서드 name 들의 파라미터 타입. */
  private static List<String> signatures(String code, String name) {
    List<String> out = new ArrayList<>();
    for (Matcher m = ABSTRACT.matcher(code); m.find(); ) if (names(List.of(m.group(1))).contains(name)) out.add(AnswerWhole.typed(m.group(2)));
    return out;
  }

  private static String verb(String name) { return name.replaceFirst("(?<=[a-z])[^a-z].*+", ""); }

  /** 낱말 name 이 대소문자까지 같게 나오는가. */
  public static final String NO_IMPORT = "새로 썼는데 import 가 없는 타입: ";
  private static final Pattern TYPE_NAME = Pattern.compile("(?<![\\w$.])[A-Z][A-Za-z0-9]*[a-z][A-Za-z0-9]*(?![\\w$])");
  private static final Pattern STAR_OUTSIDE = Pattern.compile("^(?!java\\.|javax\\.).*");

  /** after 가 before 에 없던 타입을 쓰는데 import 도, 이 파일 안의 선언도 없는 이름들. 같은 패키지인지는 부른 쪽이 본다. JDK 밖의 「.*」 import 가 있으면 알 수 없어 빈 목록. */
  public static List<String> unimported(String before, String after) {
    List<String> stars = all(STAR, after);
    for (String star : stars) if (STAR_OUTSIDE.matcher(star).matches()) return List.of();
    String was = bare(before);
    String rest = PACKAGE.matcher(IMPORT.matcher(bare(after)).replaceAll(" ")).replaceAll(" ");
    Set<String> known = imported(after);
    Set<String> out = new LinkedHashSet<>();
    for (Matcher m = TYPE_NAME.matcher(rest); m.find(); ) {
      String n = m.group();
      if (known.contains(n) || out.contains(n) || uses(was, n) || Pattern.compile("(?:class|interface|enum|record|@interface)\\s+" + n + "(?![\\w$])").matcher(rest).find()) continue;
      boolean jdk = false;
      List<String> homes = new ArrayList<>(stars);
      homes.add("java.lang");
      for (String home : homes) {
        try {
          Class.forName(home + "." + n, false, AnswerLoss.class.getClassLoader());
          jdk = true;
        }
        catch (ClassNotFoundException | LinkageError e) {
          // 그 패키지에 없는 이름이다.
        }
      }
      if (!jdk) out.add(n);
    }
    return List.copyOf(out);
  }

  private static boolean uses(String text, String name) { return Pattern.compile("(?<![\\w$])" + Pattern.quote(name) + "(?![\\w$])").matcher(text).find(); }

  private static long family(Pattern family, List<String> names) { return names.stream().filter(n -> family.matcher(n).matches()).count(); }

  /** 주석을 비우고 문자열은 "" 로 줄인 자바 글. */
  private static String bare(String text) { return CODE_COMMENT.matcher(TEXT_BLOCK.matcher(text).replaceAll("\"\"")).replaceAll(m -> m.group().startsWith("/") ? " " : "\"\""); }

  /** 괄호 밖의 어노테이션과 괄호 안의 CHECKED: 「@이름」, options 면 「@이름(옵션)」 마다. 이름 없이 적은 값은 value 이다. */
  private static List<String> annotations(String code, boolean options) {
    List<String> out = new ArrayList<>();
    int[] depth = SqlParts.depth(code);
    for (Matcher m = ANNOTATED.matcher(code); m.find(); ) {
      if (depth[m.start()] > 0 && !CHECKED.contains(m.group())) continue;
      if (!options) {
        out.add(m.group());
        continue;
      }
      int open = m.end();
      while (open < code.length() && Character.isWhitespace(code.charAt(open))) open++;
      if (open == code.length() || code.charAt(open) != '(') continue;
      int end = open + 1;
      while (end < code.length() && !(code.charAt(end) == ')' && depth[end] == depth[open])) end++;
      String args = code.substring(open + 1, end).strip();
      List<String> names = all(OPTION, args);
      if (!args.isEmpty() && (names.isEmpty() || names.contains("path"))) names.add("value");
      names.remove("path");
      for (String n : names) out.add(m.group() + "(" + n + ")");
    }
    return out;
  }

  /** 「타입 이름」 들에서 이름이 없어진 것. 같은 자리의 같은 타입으로 renamed 인 새 이름이 있거나 같은 매퍼 · 서비스 타입의 새 이름이 있으면 이름만 바꾼 것이다. */
  private static List<String> members(List<String> was, List<String> is, List<String> more, BiPredicate<String, String> renamed) {
    List<String> had = names(was);
    List<String> now = names(is);
    List<String> lost = gone(had, now);
    lost.removeAll(Set.copyOf(more));
    if (lost.isEmpty()) return lost;
    Set<String> before = Set.copyOf(had);
    Set<String> after = Set.copyOf(now);
    // 새 이름의 「앞 멤버 타입」 → 새 이름들
    Map<String, List<String>> fresh = new LinkedHashMap<>();
    Set<String> beans = new LinkedHashSet<>();
    for (int k = 0; k < now.size(); k++) {
      if (before.contains(now.get(k))) continue;
      fresh.computeIfAbsent(ahead(now, k, before) + " " + kind(is.get(k)), x -> new ArrayList<>()).add(now.get(k));
      if (kind(is.get(k)).isEmpty()) beans.add(type(is.get(k)));
    }
    List<String> out = new ArrayList<>();
    for (int k = 0; k < had.size(); k++) {
      String name = had.get(k);
      if (lost.remove(name) && !beans.contains(type(was.get(k))) && fresh.getOrDefault(ahead(had, k, after) + " " + kind(was.get(k)), List.of()).stream().noneMatch(n -> renamed.test(name, n))) out.add(name);
    }
    return out;
  }

  private static List<String> names(List<String> members) {
    List<String> out = new ArrayList<>();
    for (String s : members) out.add(s.substring(type(s).length()).strip());
    return out;
  }

  /** 이름을 바꿨는지 볼 때의 타입. 매퍼를 서비스로 바꾼 필드는 같은 것이다. */
  private static String kind(String member) { return BEAN.matcher(type(member)).find() ? "" : type(member); }

  private static String type(String member) { return member.replaceFirst("\\s++\\w++$", ""); }

  /** 매퍼 · 서비스 꼬리를 뗀 이름 둘이 같거나, 같은 낱말이나 줄여 쓴 낱말(cust · customer)이 있는가. */
  private static boolean related(String a, String b) {
    String one = BEAN.matcher(a).replaceAll("").toLowerCase(Locale.ROOT);
    if (one.equals(BEAN.matcher(b).replaceAll("").toLowerCase(Locale.ROOT))) return true;
    List<String> words = words(a);
    return words(b).stream().anyMatch(n -> words.stream().anyMatch(w -> w.startsWith(n) || n.startsWith(w)));
  }

  private static List<String> words(String name) { return WORDS.matcher(BEAN.matcher(name).replaceAll("")).results().map(m -> m.group().toLowerCase(Locale.ROOT)).toList(); }

  /** all 의 k 번째 앞에서 가장 가까운, other 에도 있는 것. */
  private static String ahead(List<String> all, int k, Set<String> other) {
    while (--k >= 0) if (other.contains(all.get(k))) return all.get(k);
    return "";
  }

  /** 줄어든 매퍼 · 서비스 호출. 같은 자리에서 같은 빈의 새 메서드를 부르거나, 빈만 바꿔 같은 메서드를 부르면 빠진 것이 아니다. */
  private static List<String> calls(List<String> was, List<String> is, String before, String after) {
    List<String> lost = gone(was, is);
    if (lost.isEmpty()) return lost;
    Set<String> had = Set.copyOf(was);
    Set<String> now = Set.copyOf(is);
    // 「앞 호출 빈」 가운데 새 메서드를 부르는 자리
    Set<String> fresh = new LinkedHashSet<>();
    for (int k = 0; k < is.size(); k++) if (!had.contains(is.get(k))) fresh.add(ahead(is, k, had) + " " + prefix(is.get(k)));
    Map<String, Integer> methods = counts(all(METHOD, before));
    for (String m : all(METHOD, after)) methods.merge(plain(m), -1, Integer::sum);
    List<String> out = new ArrayList<>();
    for (int k = 0; k < was.size(); k++) {
      String call = was.get(k);
      if (!lost.remove(call) || out.contains(call) || now.contains(call) && READING.matcher(call).find()) continue;
      if (!fresh.contains(ahead(was, k, now) + " " + prefix(call)) && methods.getOrDefault(plain(last(call)), 0) > 0) out.add(call);
    }
    return out;
  }

  /** gone 가운데 이름만 바꾼 자바 메서드. 파라미터와 몸이 같다. */
  private static Set<String> renamed(String before, String after, List<String> gone) {
    List<String> had = AiLinks.methods(before);
    List<String> now = AiLinks.methods(after);
    Set<String> names = new LinkedHashSet<>(gone);
    for (String n : now) if (!had.contains(n)) names.add(n);
    Set<String> bodies = new LinkedHashSet<>();
    List<int[]> at = AiLinks.units(after, false);
    for (int k = 0; k < now.size(); k++) if (!had.contains(now.get(k))) bodies.add(shape(after.substring(at.get(k)[0], at.get(k)[1]), names));
    Set<String> out = new LinkedHashSet<>();
    at = AiLinks.units(before, false);
    for (int k = 0; k < had.size(); k++) if (gone.contains(had.get(k)) && bodies.contains(shape(before.substring(at.get(k)[0], at.get(k)[1]), names))) out.add(had.get(k));
    return out;
  }

  /** 주석 · 빈칸과 names 를 뺀 글. */
  private static String shape(String text, Set<String> names) {
    return IMPORTED.matcher(text.replaceAll("(?s)/\\*.*?\\*/|(?<!:)//[^\n]*", " ")).replaceAll(m -> names.contains(m.group()) ? "\0" : Matcher.quoteReplacement(m.group())).replaceAll("\\s+", "");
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
  public static boolean broken(String line) { return torn(line) || AnswerNulls.missing(line) || FrontCheck.broken(line); }

  /**
   * 방금 답에서 빠진 것들(step) 가운데 짚을 것. whole 은 원본과 견줘 빠진 것들이다.
   * AI 가 앞 답에서 넣었다가 스스로 뺀 것은 원본에 없던 것이라 짚지 않는다. 깨진 것은 그대로 짚고,
   * 뺀 것을 아직 쓰고 있어 원본과 견주면 새로 깨진 것도 전에 짚은 것(told)이 아니면 짚는다.
   */
  public static List<String> real(List<String> step, List<String> whole, Set<String> told) {
    Set<String> out = new LinkedHashSet<>();
    for (String l : step) {
      if (whole.contains(l) || broken(l)) {
        out.add(l);
        continue;
      }
      List<String> same = whole.stream().filter(w -> lead(w).equals(lead(l))).toList();
      out.addAll(same);
      if (same.isEmpty()) AiCuts.note("빠진 것", "원본에 없던 것이라 짚지 않음: " + l);
    }
    for (String w : whole) if (broken(w) && !told.contains(w)) out.add(w);
    return List.copyOf(out);
  }

  /** 「A.java 빠진 주석: …」 의 무엇이 빠졌는지까지. */
  private static String lead(String line) { return line.contains(": ") ? line.substring(0, line.indexOf(": ")) : line; }

  private static boolean torn(String line) { return line.contains("XML 에러: ") || line.contains(ELIDED) || line.endsWith("끝까지 쓰지 않았다") || line.endsWith(UNPAIRED); }

  /** after 가 문법이 깨졌거나 줄여 쓴 글이라 파일에 넣으면 안 되는가. */
  public static boolean spoiled(String name, String before, String after) { return of(name, before, after).stream().anyMatch(l -> torn(l) || FrontCheck.unreadable(l)); }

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
    List<FrontCheck.Unit> out = new ArrayList<>(AnswerFront.units(name, text));
    for (FrontCheck.Unit u : FrontCheck.locals(name, text)) if (u.head().equals(FrontCheck.FUNCTION)) out.add(u);
    return out;
  }

  /** 주석 · 빈칸과 names 를 뺀 u. */
  private static String body(String text, FrontCheck.Unit u, Set<String> names) {
    return shape(text.substring(u.from(), u.to()), names);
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

  /** 「&lt;태그 속성&gt;」 과 「&lt;태그&gt;」 가운데 빠진 것. 다른 태그나 반복으로 바꾼 태그, 같은 태그의 다른 이벤트로 옮긴 함수, to 로 옮긴 태그는 빠진 것이 아니다. */
  private static List<String> dropped(String name, String before, String after, Set<String> to) {
    List<Tag> was = tags(name, before);
    List<Tag> is = tags(name, after);
    Map<String, Integer> left = new LinkedHashMap<>();
    for (Tag t : was) for (String s : names(t)) left.merge(s, 1, Integer::sum);
    for (Tag t : is) for (String s : names(t)) left.merge(s, -1, Integer::sum);
    for (String f : to) for (Tag t : tags(name, f)) for (String s : names(t)) left.merge(s, -1, Integer::sum);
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
  private static List<String> queries(String before, String after, String said) {
    List<String> out = new ArrayList<>();
    Map<String, MapperDoc.Node> now = AnswerMerge.parts(MapperDoc.parse(after));
    Map<String, MapperDoc.Node> had = AnswerMerge.parts(MapperDoc.parse(before));
    Set<String> fresh = new LinkedHashSet<>();
    now.forEach((key, n) -> {
      if (!had.containsKey(key)) fresh.add(unnamed(after.substring(n.start, n.end)));
    });
    for (Map.Entry<String, MapperDoc.Node> e : had.entrySet()) {
      MapperDoc.Node b = e.getValue();
      MapperDoc.Node a = now.get(e.getKey());
      String was = before.substring(b.start, b.end);
      if (a == null) {
        // id 만 바꾼 쿼리는 없어진 것이 아니다.
        if (!fresh.contains(unnamed(was))) out.add(b.attr("id") + " 이(가) 없어졌다");
        continue;
      }
      String is = after.substring(a.start, a.end);
      if (!was.equals(is)) out.addAll(of(b.attr("id"), was, is, before, after, said));
    }
    Set<String> twice = AnswerMerge.twice(MapperDoc.parse(after));
    twice.removeAll(AnswerMerge.twice(MapperDoc.parse(before)));
    if (!twice.isEmpty()) out.add("같은 id 가 둘이라 매퍼를 읽지 못한다. 하나만 남긴다: " + String.join(", ", twice));
    // 쿼리 위에 적은 주석은 쿼리 밖에 있다.
    List<String> notes = gone(comments(COMMENT, between(before, had)), comments(COMMENT, between(after, now)), () -> comments(COMMENT, before), () -> comments(COMMENT, after));
    if (!notes.isEmpty()) add(out, "빠진 주석: ", reworded(notes, comments(COMMENT, before), comments(COMMENT, after), after, said));
    return out;
  }

  private static String unnamed(String statement) { return plain(statement.replaceFirst("\\bid\\s*=\\s*(?:\"[^\"]*\"|'[^']*')", "")); }

  /** 문장 · 조각들 밖의 글. */
  private static String between(String mapper, Map<String, MapperDoc.Node> parts) {
    StringBuilder b = new StringBuilder();
    int at = 0;
    for (MapperDoc.Node n : parts.values()) {
      if (n.start < at) continue;
      b.append(mapper, at, n.start).append('\n');
      at = n.end;
    }
    return b.append(mapper.substring(at)).toString();
  }

  /** 문장 하나. beforeAll · afterAll 은 그 문장이 든 글 전체로, 다른 조각으로 옮긴 것은 빠진 것으로 보지 않는다. said 는 질문과 답에서 코드를 뺀 말. */
  static List<String> of(@Nullable String id, String before, String after, String beforeAll, String afterAll, String said) {
    List<String> out = new ArrayList<>();
    String head = id == null || id.isEmpty() ? "" : id + " ";
    int error = errorLine(after);
    if (error > 0 && errorLine(before) == 0) out.add(head + "XML 에러: " + cut(after.split("\n", -1)[Math.min(error, after.split("\n", -1).length) - 1]));
    if (AiEdits.omitted(before, after)) out.add(head + ELIDED);
    String had = spread(before, after, beforeAll, beforeAll);
    // 조건을 원래 있던 조각으로 옮긴 것은 빠진 것이 아니다.
    String now = spread(after, before, afterAll, beforeAll);
    add(out, head + "빠지거나 바뀐 태그 · 조건: ", tested(gone(tags(before), tags(after), () -> tags(beforeAll), () -> tags(afterAll)), tags(before), tags(after), before, after, beforeAll, said));
    Scan w = scan(sql(had));
    Scan i = scan(sql(now));
    // 별칭이 인라인 뷰를 가리키게 됐으면 조건은 뷰 안에 다른 별칭으로 있다.
    i.prefixes.removeAll(upper(gone(all(VIEW_ALIAS, i.text), all(VIEW_ALIAS, w.text))));
    List<Term> fresh = fewer(i, w);
    Set<String> paging = pagers(i.text);
    // 페이징 방식을 바꿨으면 앞 방식의 조건 · 파라미터는 없어도 된다.
    boolean repaged = NEW_PAGE.matcher(i.text).results().count() > NEW_PAGE.matcher(w.text).results().count() || fresh.stream().anyMatch(t -> t.columns.stream().anyMatch(c -> paging.contains(last(c))));
    Set<String> pagers = repaged ? pagers(w.text) : Set.of();
    Map<String, List<String>> was = columns(had);
    Map<String, List<String>> is = columns(now);
    // 펑션 호출로 바꾼 서브쿼리의 글. 그 안의 조건 · 테이블은 펑션이 한다.
    StringBuilder called = new StringBuilder();
    was.forEach((key, all) -> {
      if (is.containsKey(key) && is.get(key).stream().anyMatch(l -> !NESTED.matcher(l).find() && FUNCTION.matcher(l).find())) for (String one : all) if (NESTED.matcher(one).find()) called.append(one).append('\n');
    });
    String moved = plain(called.toString());
    Set<String> lost = new LinkedHashSet<>();
    Set<String> conditions = new LinkedHashSet<>();
    for (Term t : fewer(w, i)) {
      if (conditions.size() == MANY) break;
      if (!lost(t, w, i, pagers) || gathered(t, fresh, i) || moved.contains(plain(t.text))) continue;
      if (t.set) lost.add(last(t.columns.get(0))); else conditions.add(t.text);
    }
    add(out, head + "빠진 조건: ", List.copyOf(conditions));
    List<String> params = gone(params(before), params(after), () -> params(beforeAll), () -> params(afterAll));
    Set<String> told = new LinkedHashSet<>(params(String.join(" ", conditions)));
    Set<String> kept = new LinkedHashSet<>();
    for (String p : all(PARAM, i.text)) kept.add(last(p));
    Set<String> known = Set.copyOf(all(PARAM, w.text));
    // 끝 이름이 같은 것(no → item.no)은 옮긴 것이다.
    params.removeIf(p -> told.contains(p) || kept.contains(last(p)) || replaced(p, known, w, i, pagers));
    add(out, head + "빠진 파라미터: ", params);
    List<String> changed = new ArrayList<>();
    Map<String, String> aliases = aliases(w.text, i.text);
    Set<String> renamed = new LinkedHashSet<>();
    was.forEach((key, all) -> {
      List<String> left = is.get(key);
      String name = named(all.get(0));
      if (pagers.contains(name)) return;
      if (left == null) {
        // 내보내는 이름만, 말한 대로 바꾼 것이다.
        if (is.entrySet().stream().anyMatch(n -> !was.containsKey(n.getKey()) && n.getValue().stream().anyMatch(v -> plain(value(v)).equals(plain(value(all.get(0))))) && said(said, n.getKey()))) renamed.add(key);
        else lost.add(name);
        return;
      }
      List<String> rest = new ArrayList<>(left);
      for (String one : all) {
        // 서브쿼리를 조인으로 바꾸면 식이 달라지는 것이 맞다.
        if (removeSame(rest, one) || NESTED.matcher(one).find() || left.size() >= all.size() && left.stream().anyMatch(l -> holds(l, one, aliases))) continue;
        changed.add(name + " (" + cut(one) + " → " + cut(rest.isEmpty() ? left.get(0) : rest.get(0)) + ")");
      }
    });
    String sorted = String.join(", ", w.orders);
    if (id != null) for (String n : AiNames.dropped(wrap(id, had), wrap(id, now))) {
      if (lost.size() >= MANY) break;
      String name = n.substring(n.indexOf(':') + 1).strip();
      // 함수는 칼럼이 아니다. 「칼럼(+)」 은 칼럼이다.
      if (Pattern.compile("(?i)(?<![\\w$])" + Pattern.quote(name) + "\\s*\\((?!\\s*\\+)").matcher(before).find() || pagers.contains(name.toUpperCase(Locale.ROOT)) || renamed.contains(name.toUpperCase(Locale.ROOT).replace("_", ""))) continue;
      // 정렬에만 쓰던 칼럼은 ORDER BY 로 본다.
      if (count(sorted, name) > 0 && count(sorted, name) >= count(had, name)) continue;
      if (conditions.stream().anyMatch(c -> count(c, name) > 0) || !moved.isEmpty() && count(called.toString(), name) >= count(had, name)) continue;
      if (!afterAll.contains(name) || !beforeAll.contains(name) || count(afterAll, name) < count(beforeAll, name)) if (lost.stream().noneMatch(name::equalsIgnoreCase)) lost.add(name);
    }
    add(out, head + "빠진 칼럼 · 테이블: ", List.copyOf(lost));
    add(out, head + "빠진 외부 조인: ", inner(w, i));
    long ordered = ORDER.matcher(had).results().count() - ORDER.matcher(now).results().count();
    if (all(UNKNOWN, had).containsAll(all(UNKNOWN, now))) add(out, head + "빠진 ORDER BY: ", i.orders.isEmpty() && ordered > 0 ? w.orders : ordered == 0 && w.orders.size() == i.orders.size() && !SORTED.matcher(said).find() ? unsorted(w.orders, i.orders) : List.of());
    add(out, head + "식이 달라진 칼럼: ", changed);
    List<String> notes = reworded(gone(comments(COMMENT, before), comments(COMMENT, after), () -> comments(COMMENT, beforeAll), () -> comments(COMMENT, afterAll)), comments(COMMENT, before), comments(COMMENT, after), afterAll, said);
    // 별칭을 바꾸면 힌트의 별칭도 바뀐다.
    if (!aliases.isEmpty()) notes.removeIf(s -> s.startsWith("+") && comments(COMMENT, after).stream().anyMatch(n -> tokens(n).equals(tokens(s).stream().map(t -> aliases.getOrDefault(t, t)).toList())));
    add(out, head + "빠진 주석: ", notes);
    return out;
  }

  private static final Pattern INCLUDE = Pattern.compile("<include\\b[^>]*?\\brefid\\s*+=\\s*+[\"']([^\"']+)[\"'][^>]*?(?:/>|>[\\s\\S]*?</include>)");
  private static final Pattern MYBATIS = Pattern.compile("</?(?:if|where|trim|set|foreach|choose|when|otherwise|include|property|bind|select|insert|update|delete|sql|selectKey)(?:\\s(?:[^>\"']++|\"[^\"]*+\"|'[^']*+')*+)?/?>|<!\\[CDATA\\[|]]>");
  /** 글을 알 수 없는 것: 다른 파일의 조각과 ${}. */
  private static final Pattern UNKNOWN = Pattern.compile("(<include\\b[^>]*+>|\\$\\{[^}]*+})");
  /** 태그가 여는 절: where · set 이거나 trim 의 prefix, foreach 의 open 에 적은 첫 낱말. */
  private static final Pattern OPENS = Pattern.compile("(?i)^<(?:(?=(?:where|set)\\b)|trim\\b[^>]*?\\sprefix\\s*=\\s*[\"']\\s*|foreach\\b[^>]*?\\sopen\\s*=\\s*[\"']\\s*)(WHERE|SET|AND|OR|ON|HAVING)\\b");
  /** 태그 경계. 절 안에서 앞뒤 글을 나눈다. */
  private static final String EDGE = "\1";
  private static final Pattern SQL_TOKEN = Pattern.compile("'(?:[^']++|'')*+'|[#$]\\{[^}]*+}|\"[^\"\\n]*+\"|[\\p{L}_][\\w$#\\p{L}]*+(?:\\.[\\p{L}_\"][\\w$#\\p{L}\"]*+)*+|\\d[\\w.]*+|\\(\\s*+\\+\\s*+\\)|<=|>=|<>|!=|\\s++|.", Pattern.DOTALL);
  private static final Set<String> CONDITION = Set.of("WHERE", "ON", "HAVING", "USING", "CONNECT", "START");
  /** 조건이 아닌 절을 여는 낱말. LEFT( · RIGHT( 는 함수다. */
  private static final Set<String> CLAUSES = Set.of("FROM", "GROUP", "UNION", "MINUS", "INTERSECT", "EXCEPT", "VALUES", "JOIN", "LEFT", "RIGHT", "FULL", "INNER", "CROSS", "NATURAL", "INSERT", "UPDATE", "DELETE", "MERGE", "WHEN", "THEN", "RETURNING", "FETCH", "OFFSET", "LIMIT", "FOR");
  /** 조건 안에서 칼럼이 아닌 낱말. */
  private static final Set<String> SQL_WORDS = Set.of("AND", "OR", "NOT", "NULL", "IS", "IN", "LIKE", "BETWEEN", "EXISTS", "ESCAPE", "PRIOR", "LEVEL", "SYSDATE", "SYSTIMESTAMP", "CASE", "WHEN", "THEN", "ELSE", "END", "BY", "WITH", "ANY", "ALL", "SOME", "INTERVAL", "DAY", "MONTH", "YEAR", "DATE", "TIMESTAMP", "TRUE", "FALSE", "SELECT", "DISTINCT", "NOCYCLE");
  private static final Pattern OPERATOR = Pattern.compile("(?i)[=<>]|\\b(?:LIKE|IN|IS|BETWEEN)\\b");
  private static final Pattern NEW_PAGE = Pattern.compile("(?i)\\b(?:ROW_NUMBER|OFFSET|FETCH|LIMIT)\\b");
  private static final Pattern ORDER = Pattern.compile("(?i)\\bORDER\\s+(?:SIBLINGS\\s+)?BY\\b");
  /** 정렬을 말한 것. */
  private static final Pattern SORTED = Pattern.compile("정렬|순으로|순서|(?!단)[가-힣]순(?![가-힣])|(?i:order\\s*+by|sort)");
  private static final Pattern FUNCTION = Pattern.compile("[\\w$#.]+\\s*+\\(");
  private static final Pattern PAGER = Pattern.compile("(?i)(?:\\bROWNUM|\\bROW_NUMBER\\s*+\\(\\s*+\\)\\s*+OVER\\s*+\\([^()]*+\\))\\s++(?:AS\\s++)?([A-Za-z]\\w*+)");
  private static final Pattern OUTER = Pattern.compile("(?i)\\b(?:LEFT|FULL)\\s++(?:OUTER\\s++)?JOIN\\s++([\\w$#.]++|\\()");
  private static final Pattern RIGHT = Pattern.compile("(?i)\\b(?:RIGHT|FULL)\\s++(?:OUTER\\s++)?JOIN\\b");
  private static final Pattern JOINED = Pattern.compile("(?i)(?:\\bJOIN\\s++|,\\s*+)([\\w$#.]++|\\()");
  /** FROM · JOIN 의 테이블과 별칭. */
  private static final Pattern SOURCE = Pattern.compile("(?i)(?:\\bFROM|\\bJOIN|,)\\s*+([A-Za-z_][\\w$#.]*+)(?:\\s++(?:AS\\s++)?(?!(?:WHERE|ON|USING|LEFT|RIGHT|FULL|INNER|CROSS|NATURAL|JOIN|ORDER|GROUP|UNION|MINUS|SET|FROM|CONNECT|START|HAVING|WHEN)\\b)([A-Za-z_][\\w$#]*+))?");
  private static final Pattern VIEW_ALIAS = Pattern.compile("(?i)\\)\\s*+(?:AS\\s++)?([A-Z_][\\w$#]*+)");
  private static final Pattern TOKEN = Pattern.compile("'[^']*'|[\\w$#]+");
  private static final Set<String> BRANCHES = Set.of("CASE", "WHEN", "THEN", "ELSE", "END", "DECODE");
  private static final Pattern NULL_VALUE = Pattern.compile("(?i)\\b(?:COALESCE|IFNULL)\\b");

  /**
   * AND · OR 로 나눈 조건 하나나 SET 항목 하나(set). norm 은 빈칸 · (+) 를 뺀 글, free 는 거기서 별칭도 뺀 글, scope 는 든 SELECT 나 문장의 번호, outer 는 (+) 가 붙은 것.
   * columns 는 별칭을 붙인 칼럼들(대문자), params 는 파라미터 이름들.
   */
  private record Term(String text, String norm, String free, int scope, boolean set, boolean outer, List<String> columns, List<String> params) {}

  /** SQL 한 문장. text 는 읽은 글, orders 는 ORDER BY 의 글, selects 는 SELECT 의 수, listed 는 서브쿼리의 조회 칼럼들, prefixes 는 칼럼 앞에 쓴 별칭들. */
  private record Scan(String text, List<Term> terms, List<String> orders, int selects, List<String> listed, Set<String> prefixes) {
    /** t 의 별칭들이 other 에도 있으면 별칭까지, 아니면 별칭을 빼고 견준다. */
    int count(Term t, Scan other) {
      boolean strict = t.columns.stream().allMatch(c -> !c.contains(".") || other.prefixes.contains(prefix(c)));
      Set<String> out = new LinkedHashSet<>();
      for (Term o : terms) if (o.set == t.set && o.free.equals(t.free) && (!strict || o.norm.equals(t.norm) || o.norm.equals(o.free))) out.add(o.scope + " " + o.norm);
      return out.size();
    }

    /** 앞 글의 칼럼 c 가 o 인가. 이 글에 c 의 별칭이 없으면 별칭은 견주지 않는다. */
    boolean same(String c, String o) { return c.contains(".") && prefixes.contains(prefix(c)) ? o.equals(c) || o.equals(last(c)) : last(o).equals(last(c)); }

    int column(String c, Scan other) {
      int n = 0;
      for (Term t : terms) for (String o : t.columns) if (other.same(c, o)) n++;
      return n;
    }

    int param(String p) {
      int n = 0;
      for (Term t : terms) n += (int)t.params.stream().filter(p::equals).count();
      return n;
    }

    int about(String prefix) { return (int)terms.stream().filter(t -> t.columns.stream().anyMatch(c -> prefix(c).equals(prefix))).count(); }
  }

  private static String prefix(String column) { return column.substring(0, Math.max(0, column.lastIndexOf('.'))); }

  private static String last(String column) { return column.substring(column.lastIndexOf('.') + 1); }

  /** other 에 없거나 wasAll 과 글이 다른 include 를 all 의 조각으로 펼친 글. */
  private static String spread(String text, String other, String all, String wasAll) {
    List<String> had = all(INCLUDE, other);
    return INCLUDE.matcher(text).replaceAll(m -> {
      String part = fragment(all, m.group(1));
      return Matcher.quoteReplacement(part == null || had.contains(m.group(1)) && part.equals(fragment(wasAll, m.group(1))) ? m.group() : part);
    });
  }

  /** 매퍼에 든 sql 조각 id 의 안쪽 글. 없으면 null. */
  private static @Nullable String fragment(String mapper, String id) {
    Matcher m = Pattern.compile("<sql\\b[^>]*?\\bid\\s*+=\\s*+[\"']" + Pattern.quote(id) + "[\"'][^>]*+>([\\s\\S]*?)</sql>").matcher(mapper);
    return m.find() ? m.group(1) : null;
  }

  /** 주석을 비우고 태그를 그 태그가 여는 절이나 EDGE 로 바꾼 글. */
  private static String sql(String text) {
    String bare = COMMENT.matcher(text).replaceAll(m -> m.group().startsWith("'") ? Matcher.quoteReplacement(m.group()) : " ");
    return MYBATIS.matcher(bare).replaceAll(m -> {
      String tag = m.group();
      Matcher o = OPENS.matcher(tag);
      return o.find() ? " " + o.group(1) + " " : tag.startsWith("<!") || tag.startsWith("]") || tag.contains("foreach") ? " " : EDGE;
    }).replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&");
  }

  /** 괄호 하나의 안. mode 는 지금 절(L 조회 칼럼 · C 조건 · S SET · R ORDER BY · O 그 밖), argument 는 함수 · 목록의 괄호, group 은 조건을 묶은 괄호. */
  private static final class Frame {
    char mode;
    boolean argument;
    boolean group;
    boolean between;
    int cases;
    int scope;
    Piece piece = new Piece();

    Frame(char mode, int scope) {
      this.mode = mode;
      this.scope = scope;
    }
  }

  private static final class Piece {
    final StringBuilder text = new StringBuilder();
    final StringBuilder norm = new StringBuilder();
    final StringBuilder free = new StringBuilder();
    final List<String> columns = new ArrayList<>();
    final List<String> params = new ArrayList<>();
    boolean outer;

    void add(String raw, String full, String bare) {
      text.append(raw);
      norm.append(full);
      free.append(bare);
    }
  }

  private static Scan scan(String sql) {
    Scan out = new Scan(sql, new ArrayList<>(), new ArrayList<>(), 0, new ArrayList<>(), new LinkedHashSet<>());
    Deque<Frame> in = new ArrayDeque<>(List.of(new Frame('O', 0)));
    int selects = 0;
    int scopes = 0;
    Matcher m = SQL_TOKEN.matcher(sql);
    while (m.find()) {
      String raw = m.group();
      String u = raw.toUpperCase(Locale.ROOT);
      Frame f = in.peek();
      Piece p = f.piece;
      boolean plain = !f.argument && f.cases == 0;
      if (raw.isBlank()) p.text.append(' ');
      else if (raw.startsWith("(") && raw.length() > 1) p.outer = true;
      else if (raw.equals("(")) {
        Frame inside = new Frame(f.mode, f.scope);
        inside.group = plain && f.mode == 'C' && (p.free.isEmpty() || p.free.toString().equals("NOT "));
        // FROM ( · JOIN ( 의 인라인 뷰는 SELECT 가 include 에 들어 있어도 절을 읽는다.
        inside.argument = !inside.group && !(plain && f.mode == 'O' && p.free.isEmpty());
        if (inside.argument) {
          p.add("(", "(", "(");
          inside.piece = p;
        }
        in.push(inside);
      }
      else if (raw.equals(")")) {
        if (in.size() == 1) continue;
        if (!f.argument) flush(f, out);
        in.pop();
        if (!f.group) in.peek().piece.add(f.argument ? ")" : "…)", ")", ")");
      }
      else if (u.equals("SELECT")) {
        if (f.argument) f.piece = new Piece(); else flush(f, out);
        f.argument = false;
        f.mode = 'L';
        f.scope = ++scopes;
        selects++;
      }
      else if (plain && (CONDITION.contains(u) || u.equals("SET") || u.equals("ORDER") || CLAUSES.contains(u) && !(u.matches("LEFT|RIGHT") && opens(sql, m.end())))) {
        flush(f, out);
        f.mode = CONDITION.contains(u) ? 'C' : u.equals("SET") ? 'S' : u.equals("ORDER") ? 'R' : 'O';
      }
      else if (plain && f.mode != 'L' && (u.equals("OR") || u.equals("AND") && !f.between)) {
        flush(f, out);
        f.mode = 'C';
      }
      else if (raw.equals(EDGE) || raw.equals(";") || raw.equals(",") && plain && f.mode == 'S') {
        if (plain && (f.mode == 'C' || f.mode == 'S')) flush(f, out);
        if (raw.equals(";")) f.scope = ++scopes;
      }
      else {
        if (u.equals("CASE")) f.cases++;
        else if (u.equals("END") && f.cases > 0) f.cases--;
        else if (u.equals("AND")) f.between = false;
        else if (u.equals("BETWEEN") && plain) f.between = true;
        word(raw, u, opens(sql, m.end()), f, in.size() > 1, out);
      }
    }
    while (!in.isEmpty()) if (in.peek().argument) in.pop(); else flush(in.pop(), out);
    return new Scan(sql, out.terms, out.orders, selects, out.listed, out.prefixes);
  }

  /** at 뒤의 첫 글자가 여는 괄호인가. (+) 는 아니다. */
  private static boolean opens(String sql, int at) {
    while (at < sql.length() && Character.isWhitespace(sql.charAt(at))) at++;
    return at < sql.length() && sql.charAt(at) == '(' && !(at + 1 < sql.length() && sql.substring(at + 1, Math.min(sql.length(), at + 1 + LONG)).stripLeading().startsWith("+"));
  }

  /** 낱말 · 값 · 기호 하나를 f 의 글에 더한다. */
  private static void word(String raw, String u, boolean function, Frame f, boolean nested, Scan out) {
    Piece p = f.piece;
    if (raw.startsWith("#{") || raw.startsWith("${")) {
      String name = raw.substring(2, raw.length() - 1).replaceFirst(",[\\s\\S]*+", "").strip();
      p.params.add(name);
      p.add(raw, "{" + name + "} ", "{" + name + "} ");
    }
    else if (raw.startsWith("'")) p.add(raw, raw, raw);
    else if (function || SQL_WORDS.contains(u) || !Character.isLetter(raw.charAt(0)) && raw.charAt(0) != '_' && raw.charAt(0) != '"') p.add(raw, (u.equals("!=") ? "<>" : u) + " ", (u.equals("!=") ? "<>" : u) + " ");
    else {
      String name = u.replace("\"", "");
      p.columns.add(name);
      p.add(raw, name + " ", last(name) + " ");
      if (name.contains(".")) out.prefixes.add(prefix(name));
      if (nested && f.mode == 'L') out.listed.add(name);
    }
  }

  /** f 에 모은 글을 out 에 적고 비운다. */
  private static void flush(Frame f, Scan out) {
    Piece p = f.piece;
    f.piece = new Piece();
    f.between = false;
    f.cases = 0;
    String text = p.text.toString().strip();
    if (f.mode == 'R' && !text.isEmpty()) out.orders.add(cut(text.replaceFirst("(?i)^(?:SIBLINGS\\s++)?BY\\s++", "")));
    if ((f.mode == 'C' || f.mode == 'S') && !p.columns.isEmpty() && OPERATOR.matcher(text).find()) out.terms.add(new Term(cut(text), p.norm.toString(), p.free.toString(), f.scope, f.mode == 'S', p.outer, p.columns, p.params));
  }

  /** i 에서 수가 준 조건들. 같은 조건은 한 번만 낸다. */
  private static List<Term> fewer(Scan w, Scan i) {
    Map<String, Integer> left = new LinkedHashMap<>();
    for (Term t : i.terms) left.merge(t.set + t.norm, 1, Integer::sum);
    Map<String, Term> out = new LinkedHashMap<>();
    for (Term t : w.terms) if (left.merge(t.set + t.norm, -1, Integer::sum) < 0) out.putIfAbsent(t.set + t.norm, t);
    return List.copyOf(out.values());
  }

  /** 새 조건 fresh 하나가 t 를 대신하는가: 칼럼과 값이 다 들었거나, 같은 칼럼의 = 여럿을 IN 으로 묶었다. */
  private static boolean gathered(Term t, List<Term> fresh, Scan i) {
    List<String> values = tokens(t.free);
    return fresh.stream().anyMatch(n -> t.columns.stream().allMatch(c -> n.columns.stream().anyMatch(o -> i.same(c, o))) && (tokens(n.free).containsAll(values) || t.free.contains(" = ") && n.free.contains(" IN ")));
  }

  /** w 의 조건 t 가 i 에 없는가. 모양만 바꿨거나 그 칼럼을 다른 값과 견주게 고쳤거나, 서브쿼리를 모아 하나로 줄인 것은 있는 것이다. */
  private static boolean lost(Term t, Scan w, Scan i, Set<String> pagers) {
    if (t.columns.stream().anyMatch(c -> pagers.contains(last(c)))) return false;
    int left = i.count(t, i);
    if (w.count(t, i) <= left || left > 0 && i.selects < w.selects) return false;
    for (String p : t.params) if (i.param(p) >= w.param(p)) return false;
    boolean some = false;
    boolean unbound = false;
    for (String c : t.set ? t.columns.subList(0, 1) : t.columns) {
      boolean kept = i.column(c, i) >= w.column(c, i) || i.listed.stream().filter(c::equals).count() > w.listed.stream().filter(c::equals).count();
      some |= kept;
      unbound |= !kept && i.prefixes.contains(prefix(c)) && i.about(prefix(c)) < w.about(prefix(c));
    }
    return !some || unbound && t.columns.stream().distinct().count() > 1;
  }

  /** 파라미터 p 대신 다른 것을 쓰게 고쳤는가: 같은 칼럼을 known 에 없던 파라미터와 견주거나, 페이징 방식을 바꿨다. */
  private static boolean replaced(String p, Set<String> known, Scan w, Scan i, Set<String> pagers) {
    List<Term> of = w.terms.stream().filter(t -> t.params.contains(p)).toList();
    return !of.isEmpty() && of.stream().allMatch(t -> t.columns.stream().anyMatch(c -> pagers.contains(last(c)) || i.terms.stream().anyMatch(n -> n.columns.stream().anyMatch(o -> last(o).equals(last(c))) && n.params.stream().anyMatch(o -> !known.contains(o)))));
  }

  /** 페이징에 쓰는 이름들. */
  private static Set<String> pagers(String sql) {
    Set<String> out = new LinkedHashSet<>(Set.of("ROWNUM"));
    for (String n : all(PAGER, sql)) out.add(n.toUpperCase(Locale.ROOT));
    return out;
  }

  /** 외부 조인이던 것이 보통 조인이 된 것: 테이블 이름이나 (+) 가 붙어 있던 조건. */
  private static List<String> inner(Scan w, Scan i) {
    List<String> out = new ArrayList<>();
    boolean ansi = OUTER.matcher(i.text).results().count() > OUTER.matcher(w.text).results().count() || RIGHT.matcher(i.text).find() && !RIGHT.matcher(w.text).find();
    boolean oracle = i.terms.stream().anyMatch(t -> t.outer) && w.terms.stream().noneMatch(t -> t.outer);
    if (ansi || oracle) return out;
    for (Term t : w.terms) if (t.outer && i.terms.stream().anyMatch(n -> n.scope == t.scope && n.free.equals(t.free) && !n.outer) && w.terms.stream().noneMatch(n -> n.free.equals(t.free) && !n.outer) && i.terms.stream().noneMatch(n -> n.norm.equals(t.norm) && n.outer)) out.add(t.text + " (+)");
    List<String> left = upper(all(OUTER, i.text));
    List<String> joined = upper(all(JOINED, i.text));
    for (String t : upper(all(OUTER, w.text))) if (!left.remove(t) && joined.stream().filter(t::equals).count() >= upper(all(JOINED, w.text)).stream().filter(t::equals).count()) out.add(t.equals("(") ? "LEFT JOIN (…)" : t);
    return out;
  }

  /** 정렬에서 빠지기만 한 항목. 새 항목이 있으면 정렬을 바꾼 것이다. */
  private static List<String> unsorted(List<String> was, List<String> is) {
    Map<String, String> left = sorts(was);
    Set<String> now = sorts(is).keySet();
    if (!left.keySet().containsAll(now)) return List.of();
    left.keySet().removeAll(now);
    return List.copyOf(left.values());
  }

  /** 별칭 · ASC 를 뺀 정렬 항목 → 적은 글. */
  private static Map<String, String> sorts(List<String> orders) {
    Map<String, String> out = new LinkedHashMap<>();
    for (String o : orders) for (String one : SqlParts.splitCommas(o)) out.put(plain(one.replaceAll("(?<![\\w$])\\w++\\.|(?i)\\sASC\\b", "")), one.strip());
    return out;
  }

  /** 밑줄과 대소문자를 빼고 견준 이름 key 가 said 에 나오는가. */
  private static boolean said(String said, String key) { return Pattern.compile("(?i)(?<![\\w$])" + key.chars().mapToObj(c -> Pattern.quote(String.valueOf((char)c))).collect(Collectors.joining("_?")) + "(?![\\w$])").matcher(said).find(); }

  private static List<String> upper(List<String> names) { return new ArrayList<>(names.stream().map(n -> n.toUpperCase(Locale.ROOT)).toList()); }

  /** 같은 테이블의 별칭만 바뀐 것: 앞 별칭 → 뒤 별칭(대문자). */
  private static Map<String, String> aliases(String was, String is) {
    Map<String, String> before = sources(was);
    Map<String, String> after = sources(is);
    Map<String, String> out = new LinkedHashMap<>();
    before.forEach((table, alias) -> {
      String now = after.get(table);
      if (now != null && !now.isEmpty() && !alias.isEmpty() && !now.equals(alias) && !after.containsValue(alias)) out.put(alias, now);
    });
    return out;
  }

  /** 테이블 → 별칭(없으면 테이블 이름). 두 번 나온 테이블은 빈 글. */
  private static Map<String, String> sources(String sql) {
    Map<String, String> out = new LinkedHashMap<>();
    for (Matcher m = SOURCE.matcher(sql); m.find(); ) out.merge(m.group(1).toUpperCase(Locale.ROOT), (m.group(2) == null ? m.group(1) : m.group(2)).toUpperCase(Locale.ROOT), (a, b) -> "");
    return out;
  }

  /** 조회 칼럼에서 내보내는 이름을 뺀 식. */
  private static String value(String item) {
    String one = item.strip();
    return one.matches("[\\w$#.\"]++") ? one : one.replaceFirst("(?i)(?:\\s++AS)?(?<=[\\s)'\"])\\s*+\"?[A-Za-z_][\\w$#]*+\"?$", "");
  }

  private static List<String> tokens(String sql) {
    List<String> out = new ArrayList<>();
    Matcher m = TOKEN.matcher(NULL_VALUE.matcher(sql).replaceAll("NVL"));
    while (m.find()) out.add(m.group().startsWith("'") ? m.group() : m.group().toUpperCase(Locale.ROOT));
    return out;
  }

  /** now 에 was 의 칼럼 · 함수 · 값이 모두 있는가. 함수로 감싸거나 별칭을 붙이거나 날짜 형식을 늘린 것은 잃은 것이 없다. */
  private static boolean holds(String now, String was, Map<String, String> aliases) {
    List<String> left = tokens(value(now));
    boolean branched = left.contains("CASE") || left.contains("DECODE");
    for (String t : tokens(value(was))) {
      if (left.remove(aliases.getOrDefault(t, t)) || branched && BRANCHES.contains(t)) continue;
      String letters = t.replaceAll("\\W", "");
      if (!t.startsWith("'") || letters.isEmpty() || !left.removeIf(n -> n.startsWith("'") && n.replaceAll("\\W", "").contains(letters))) return false;
    }
    return true;
  }

  /** 조회 칼럼들의 이름이 반 넘게 같은, 같은 쿼리를 고친 것인가. */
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

  private static List<String> gone(List<String> was, List<String> is) { return gone(was, is, () -> was, () -> is); }

  /** was 에 있고 is 에 없는 것. 글 전체에서 줄지 않았으면(옮겼으면) 뺀다. 빈칸이 다른 것은 같은 것이다. */
  private static List<String> gone(List<String> was, List<String> is, Supplier<List<String>> wasAll, Supplier<List<String>> isAll) {
    Map<String, Integer> rest = counts(is);
    List<String> out = new ArrayList<>();
    for (String s : was) if (rest.merge(plain(s), -1, Integer::sum) < 0) out.add(s);
    if (out.isEmpty()) return out;
    Map<String, Integer> had = counts(wasAll.get());
    Map<String, Integer> now = counts(isAll.get());
    out.removeIf(s -> now.getOrDefault(plain(s), 0) >= had.getOrDefault(plain(s), 0));
    return out;
  }

  private static Map<String, Integer> counts(List<String> all) {
    Map<String, Integer> out = new LinkedHashMap<>();
    for (String s : all) out.merge(plain(s), 1, Integer::sum);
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

  /** 문자열 밖의 빈칸 · 대소문자를 없앤 글. */
  private static String plain(String s) {
    StringBuilder b = new StringBuilder();
    Matcher m = PIECE.matcher(s);
    while (m.find()) if (!m.group().isBlank() || m.group().startsWith("'")) b.append(m.group().startsWith("'") ? m.group() : m.group().toUpperCase(Locale.ROOT));
    return b.toString();
  }

  private static final Pattern CLAUSE = Pattern.compile("(?i)\\s(?:and|or)\\s|&&|\\|\\|");
  private static final Pattern TEST_NAME = Pattern.compile("(?<![\\w'\"])[A-Za-z_][\\w.]*+");
  private static final Set<String> TEST_WORDS = Set.of("test", "if", "when", "null", "and", "or", "not", "eq", "neq", "gt", "lt", "gte", "lte", "true", "false");
  /** int · java.lang.Long 처럼 서로 바꿔도 잃는 것이 없는 결과 타입. */
  private static final Pattern NUMBER_TYPE = Pattern.compile("resultType=\"(?i:(?:java\\.lang\\.)?_?(?:int|integer|long|short|double|float|decimal|bigdecimal))\"");

  /** 빠진 태그 gone 에서 뺄 것: 같은 이름들을 보는 새 조건으로 고친 것, 다른 숫자 타입, 없어도 되는 parameterType, where 와 같은 일을 하는 것으로 바꾼 것, 말한 대로 바꾼 결과 타입, if 로 풀어 쓴 choose, 조각의 글을 다 풀어 쓴 include. */
  private static List<String> tested(List<String> gone, List<String> was, List<String> is, String before, String after, String beforeAll, String said) {
    if (gone.isEmpty()) return gone;
    boolean unfolded = gone.contains("<choose>");
    List<String> fresh = new ArrayList<>(is);
    fresh.removeIf(t -> !t.contains(" test=") || was.contains(t));
    gone.removeIf(t -> {
      // 그 안의 조건은 저마다 견준다.
      if (t.startsWith("parameterType=") || t.equals("<choose>") || unfolded && t.equals("<otherwise>")) return true;
      if (t.startsWith("result") && is.stream().anyMatch(n -> n.startsWith("result") && !was.contains(n) && said(said, last(n.replaceAll("^\\w+=\"|\"$", ""))))) return true;
      if (NUMBER_TYPE.matcher(t).matches()) return is.stream().anyMatch(n -> NUMBER_TYPE.matcher(n).matches());
      if (t.equals("<where>")) return is.stream().anyMatch(n -> n.startsWith("<trim") && n.contains("WHERE")) || after.matches("(?is).*\\bWHERE\\s+1\\s*=\\s*1\\b.*");
      if (t.startsWith("<trim") && t.contains("WHERE")) return is.contains("<where>");
      if (t.startsWith("<include")) {
        String text = INCLUDE.matcher(before).results().filter(m -> plain(m.group()).startsWith(plain(t.substring(0, t.length() - 1)))).findFirst().map(m -> fragment(beforeAll, m.group(1))).orElse(null);
        return text != null && Set.copyOf(tokens(after)).containsAll(tokens(text));
      }
      if (!t.contains(" test=")) return false;
      Set<String> old = names(TEST_NAME, t);
      for (String n : fresh) {
        Set<String> now = names(TEST_NAME, n);
        // 문자열이던 것을 날짜 · 숫자 타입으로 바꾸면 != '' 를 빼야 한다.
        boolean typed = NOT_TEXT.matcher(said).find() && plain(n).equals(plain(NOT_BLANK.matcher(t).replaceAll("")));
        // 값 하나를 받던 조건이 여러 값을 받게 됐다: statCd → statCds.
        boolean many = old.size() == 1 && now.size() == 1 && old.stream().allMatch(o -> now.stream().allMatch(x -> x.startsWith(o) && PLURAL.matcher(x.substring(o.length())).matches()) && !uses(after, o));
        if (!typed && !many && (!now.containsAll(old) || CLAUSE.split(n).length < CLAUSE.split(t).length && !n.contains("@"))) continue;
        fresh.remove(n);
        return true;
      }
      return false;
    });
    return gone;
  }

  private static final Pattern NOT_BLANK = Pattern.compile("(?i)\\s++and\\s++[\\w.]++\\s*+!=\\s*+''|(?<=\")[\\w.]++\\s*+!=\\s*+''\\s++and\\s++");
  /** 문자열이 아닌 타입으로 바꾼다는 말. */
  private static final Pattern NOT_TEXT = Pattern.compile("(?<![\\w$])(?:LocalDate(?:Time)?|Date|Integer|int|Long|long|BigDecimal|Double|enum|Enum)(?![\\w$])|숫자|타입");
  private static final Pattern PLURAL = Pattern.compile("e?s|List|Arr(?:ay)?|Set");

  /** 조건식이 보는 이름들. */
  private static Set<String> names(Pattern p, String test) {
    Set<String> out = new LinkedHashSet<>();
    for (Matcher m = p.matcher(test); m.find(); ) if (!TEST_WORDS.contains(m.group())) out.add(m.group().replaceFirst("\\.(?:trim|length|size|isEmpty|equals\\w*)$", ""));
    return out;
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

  /** 개발 도구가 빈 메서드에 넣어 주는 주석. */
  private static final Pattern GENERATED = Pattern.compile("(?i)TODO\\s+auto-generated");
  private static final Pattern COMMENT_WORD = Pattern.compile("\\d++|[A-Za-z_$][\\w$]*+|[가-힣]++");
  /** 주석을 고치라는 말. */
  private static final Pattern NOTES_TOLD = Pattern.compile("주석[^\\n.]{0,15}?(?:고[치쳐친]|바[꾸꿔꾼]|수정|다듬|정리|다시)");
  /** 고쳐 쓴 주석으로 보는, 같은 낱말의 수. */
  private static final int SAME_WORDS = 3;

  /** gone 에서 새 주석이 그 말을 담아 더 자세히 쓰거나 고쳐 쓴 것을 뺀다. now 는 고친 뒤의 글. */
  private static List<String> reworded(List<String> gone, List<String> was, List<String> is, String now, String said) {
    if (gone.removeIf(s -> GENERATED.matcher(s).find())) AiCuts.note("빠진 주석", "개발 도구가 만든 주석이라 넘김");
    if (gone.isEmpty()) return gone;
    List<String> fresh = new ArrayList<>(is);
    fresh.removeAll(Set.copyOf(was));
    if (fresh.size() >= gone.size() && NOTES_TOLD.matcher(said).find()) return new ArrayList<>();
    gone.removeIf(s -> fresh.stream().anyMatch(n -> n.contains(s)));
    if (gone.isEmpty() || gone.size() > MANY) return gone;
    List<List<String>> words = new ArrayList<>();
    for (String n : fresh) words.add(COMMENT_WORD.matcher(n).results().map(m -> m.group()).toList());
    Set<String> left = COMMENT_WORD.matcher(now).results().map(m -> m.group()).collect(Collectors.toSet());
    gone.removeIf(s -> edited(COMMENT_WORD.matcher(s).results().map(m -> m.group()).toList(), words, left));
    return gone;
  }

  /** 주석 was 를 고친 것이 fresh 에 있는가: 숫자나 now 에 없는 이름만 다르거나, 낱말의 셋 중 둘이 남았다. */
  private static boolean edited(List<String> was, List<List<String>> fresh, Set<String> now) {
    for (List<String> n : fresh) {
      List<String> left = new ArrayList<>(n);
      int same = 0;
      for (String w : was) if (left.remove(w)) same++;
      if (same >= SAME_WORDS && same * 3 >= was.size() * 2) return true;
      if (same == 0 || n.size() != was.size()) continue;
      boolean only = true;
      for (int k = 0; k < n.size() && only; k++) only = n.get(k).equals(was.get(k)) || Character.isDigit(n.get(k).charAt(0)) && Character.isDigit(was.get(k).charAt(0)) || was.get(k).charAt(0) < 128 && !Character.isDigit(was.get(k).charAt(0)) && !now.contains(was.get(k));
      if (only) return true;
    }
    return false;
  }

  /** 조회 칼럼이 내보내는 이름(대문자). */
  private static String named(String item) {
    Matcher n = NAME.matcher(item);
    return n.find() ? n.group(1).toUpperCase(Locale.ROOT) : item;
  }

  /** 바깥 SELECT 와 FROM · WITH 안 SELECT 의 칼럼: 내보내는 이름(대문자, CUST_NM 과 custNm 은 같다) → 식들. */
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
        if (n.find()) out.computeIfAbsent(n.group(1).toUpperCase(Locale.ROOT).replace("_", ""), x -> new ArrayList<>()).add(item);
      }
    }
    return out;
  }

  private static final Pattern COMPARED = Pattern.compile("(?i)(?:[=<>]|\\b(?:IN|EXISTS|ANY|(?<!UNION\\s{1,99})ALL|SOME|AND|OR|ON|NOT|LIKE|BETWEEN))\\s*$");

  /** 결과로 나가는 SELECT 인가. 칼럼 · 조건 자리의 서브쿼리는 아니다. */
  private static boolean shows(String masked, int[] depth, List<int[]> words, int at) {
    int[] w = words.get(at);
    if (w[2] == 0) return true;
    int open = w[0];
    while (open > 0 && !(masked.charAt(open) == '(' && depth[open] == w[2] - 1)) open--;
    // JOIN 의 ON 조건에 쓴 서브쿼리.
    if (COMPARED.matcher(masked.substring(Math.max(0, open - LONG), open)).find()) return false;
    if (VIEW.matcher(masked.substring(Math.max(0, open - LONG), open)).find()) return true;
    for (int j = at - 1; j >= 0; j--) if (words.get(j)[2] == w[2] - 1 && words.get(j)[0] < open) return Character.toUpperCase(masked.charAt(words.get(j)[0])) == 'F';
    return false;
  }

  /** 문장 하나의 글에서 XML 문법이 틀린 줄(1부터). 맞으면 0. */
  static int errorLine(String part) {
    try {
      SAXParserFactory.newDefaultInstance().newSAXParser().parse(new InputSource(new StringReader("<part>" + part + "</part>")), new DefaultHandler());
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
