package ei.db.front;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 화면 파일(vue · js · ts · jsx · tsx · html · jsp) 하나를 읽은 것: 스크립트 토큰, 함수 · 변수 · 프로퍼티 선언, import · export, 마크업 태그.
 * 문법 전체를 해석하지 않고 {@link FrontFlow} 가 함수 호출과 API 주소를 따라가는 데 필요한 것만 본다. 모든 위치는 원문 위치다.
 * IntelliJ 클래스를 쓰지 않는다.
 */
public final class FrontDoc {
  /** 값을 알 수 없는 자리의 시작 · 끝 표시. 사이에 그 자리의 이름(BASE_URL 등)이 든다. */
  static final char OPEN = '\u0001';
  static final char CLOSE = '\u0002';
  /** JSP 태그를 주소로 바꾸고 남은 자리를 메우는 글자. 문자열 값에서는 뺀다. */
  private static final char FILL = '\u0003';

  enum Type { NAME, STRING, TEMPLATE, NUMBER, PUNCT }

  /** 토큰 하나. TEMPLATE 은 parts 에 문자열(String)과 식(List&lt;Tok&gt;)이 차례로 든다. */
  record Tok(Type type, String text, int from, int to, List<Object> parts) {
    boolean is(String s) { return type == Type.PUNCT && text.equals(s); }
    boolean name() { return type == Type.NAME; }
    boolean name(String s) { return type == Type.NAME && text.equals(s); }
  }

  enum Kind { FUNCTION, VARIABLE, ASSIGNED, METHOD, PROPERTY, CLASS, DEFAULT }

  /** 파라미터 하나. 구조 분해({ url, data: body })면 keys 에 「받은 이름 → 프로퍼티 이름」 이 들고 name 은 빈 글이다. */
  record Param(String name, Map<String, String> keys) {}

  /**
   * 선언 하나. from~to 는 값(함수면 파라미터부터 본문까지)의 토큰 범위이고 to 는 들어가지 않는다. function 이면 body~to 가 본문이다.
   * key 는 구조 분해로 받은 프로퍼티 이름(아니면 null), add 는 「+=」 이면 true.
   */
  static final class Def {
    final Kind kind;
    final String name;
    final int nameTok;
    final int from;
    final int to;
    final boolean function;
    final int body;
    final List<Param> params;
    final String key;
    final boolean add;
    /** 이 선언을 담은 가장 안쪽 선언. 파일 맨 위면 null. */
    Def parent;

    Def(Kind kind, String name, int nameTok, int from, int to, boolean function, int body, List<Param> params, String key, boolean add) {
      this.kind = kind;
      this.name = name;
      this.nameTok = nameTok;
      this.from = from;
      this.to = to;
      this.function = function;
      this.body = body;
      this.params = params;
      this.key = key;
      this.add = add;
    }

    boolean contains(int tok) { return tok >= from && tok < to; }
    int size() { return to - from; }
  }

  /** import · 다시 내보내기 하나. name 은 상대 파일에서의 이름(기본 내보내기는 DEFAULT_NAME, 통째는 ALL). */
  record Import(String spec, String name) {}

  /** 태그의 어트리뷰트 하나. from 은 값의 첫 글자 위치. */
  record Attr(String name, String value, int from) {}

  /** 마크업 요소 하나. openEnd 는 여는 태그 끝, end 는 닫는 태그까지(못 찾으면 여는 태그 끝). */
  record Tag(String name, int from, int openEnd, int end, List<Attr> attrs) {
    String attr(String n) {
      for (Attr a : attrs) if (a.name().equalsIgnoreCase(n)) return a.value();
      return null;
    }
  }

  static final String DEFAULT_NAME = "default";
  static final String ALL = "*";

  private static final Set<String> PAGE_EXTS = Set.of("html", "htm", "jsp", "jspf", "vue");
  private static final Set<String> JSP_EXTS = Set.of("jsp", "jspf");
  private static final Set<String> CLIENT_JSX_EXTS = Set.of("jsx", "tsx", "js");
  private static final Pattern SCRIPT = Pattern.compile("<script\\b((?:[^>\"']++|\"[^\"]*+\"|'[^']*+')*+)>(.*?)</script\\s*>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
  private static final Pattern STYLE = Pattern.compile("<style\\b[^>]*>.*?</style\\s*>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
  private static final Pattern SCRIPT_SRC = Pattern.compile("(?<![\\w-])src\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')", Pattern.CASE_INSENSITIVE);
  /** 코드가 아닌 스크립트(JSON · 화면 템플릿). */
  private static final Pattern SCRIPT_DATA = Pattern.compile("(?i)\\btype\\s*=\\s*[\"'](?!text/javascript|application/javascript|module|text/babel|text/jsx|text/tsx|text/typescript|text/ecmascript)[^\"']+[\"']");
  private static final Pattern PAGE_INCLUDE = Pattern.compile("<(?:%@\\s*include\\s+file|jsp:include\\s+page|c:import\\s+url)\\s*=\\s*[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);
  /** 주소를 만드는 JSP 태그: c:url · spring:url. */
  private static final Pattern URL_TAG = Pattern.compile("<(?:c|spring|s):url\\s+value\\s*=\\s*(\"([^\"]*)\"|'([^']*)')[^>]*?/?>(?:\\s*</(?:c|spring|s):url>)?");
  private static final Pattern JSP_COMMENT = Pattern.compile("<%--.*?--%>", Pattern.DOTALL);
  private static final Pattern HTML_COMMENT = Pattern.compile("<!--.*?-->", Pattern.DOTALL);
  /** 값을 알 수 없는 서버 식: &lt;%= … %&gt; · ${…} · #{…} · 그 밖의 스크립틀릿. */
  private static final Pattern SERVER_EXPR = Pattern.compile("<%=(.*?)%>|<%(?![-@]).*?%>|(?<!\\\\)[$#]\\{([^{}]*)}", Pattern.DOTALL);
  private static final int MAX_NAME = 80;
  /** 타입 파라미터 하나로 보는 가장 많은 토큰 수. */
  private static final int MAX_TYPE = 400;

  private static final List<String> PUNCTS = List.of(
      ">>>=", "...", "===", "!==", "**=", "<<=", ">>=", "&&=", "||=", "??=",
      "=>", "==", "!=", "<=", ">=", "&&", "||", "??", "?.", "++", "--", "+=", "-=", "*=", "/=", "%=", "&=", "|=", "^=", "**", "<<");
  /** 정규식이 올 수 있는 자리의 앞 토큰. 그 밖의 「/」 는 나누기나 JSX 닫는 태그다. */
  private static final Set<String> BEFORE_REGEX = Set.of("(", ",", "=", ":", "[", "!", "&&", "||", "?", "??", "{", ";", "=>", "+", "==", "===", "!=", "!==");
  private static final Set<String> BEFORE_REGEX_NAMES = Set.of("return", "typeof", "case", "in", "of");
  /** 이름처럼 생겼지만 메서드 선언이 아닌 것. */
  static final Set<String> KEYWORDS = Set.of("if", "for", "while", "switch", "catch", "function", "return", "typeof", "await", "new", "do", "else",
      "try", "finally", "throw", "void", "in", "of", "case", "super", "import", "with", "yield", "instanceof");
  private static final Set<String> MODIFIERS = Set.of("async", "static", "public", "private", "protected", "readonly", "override", "get", "set", "declare", "abstract");
  /** 식의 끝이 될 수 없는 이름(다음 줄로 이어진다). */
  private static final Set<String> UNFINISHED_NAMES = Set.of("return", "typeof", "await", "new", "in", "of", "case", "async", "extends", "instanceof");
  /** 줄 맨 앞에 오면 앞줄의 식이 이어지는 이름. */
  private static final Set<String> CONTINUE_NAMES = Set.of("instanceof", "in", "as", "satisfies");

  final String path;
  final String text;
  final List<Tok> toks = new ArrayList<>();
  /** 끝까지 닫히지 않아 태그로 읽지 못한 「&lt;」 의 위치. 바깥 태그가 틀릴 때마다 다시 읽지 않는다. */
  private final Set<Integer> unclosed = new HashSet<>();
  /** 여는 괄호 ↔ 닫는 괄호의 짝. 짝이 없으면 -1. */
  int[] pair;
  /** 토큰을 감싼 가장 안쪽 여는 괄호. 없으면 -1. */
  int[] outer;
  final List<Def> defs = new ArrayList<>();
  /** 이 파일에서 쓰는 이름 → 어디서 온 것인지. */
  final Map<String, Import> imports = new LinkedHashMap<>();
  /** 내보내는 이름 → 다른 파일의 것(export … from). */
  final Map<String, Import> reexports = new LinkedHashMap<>();
  /** export * from 의 경로들. */
  final List<String> exportAll = new ArrayList<>();
  /** 내보내는 이름 → 이 파일 안의 이름(export { a as b }). */
  final Map<String, String> exportNames = new HashMap<>();
  final List<Tag> tags = new ArrayList<>();
  /** JSX 의 어트리뷰트 값 { … } 안에 쓴 태그까지: element={&lt;Home /&gt;}. */
  final List<Tag> deep = new ArrayList<>();
  /** 페이지가 붙인 스크립트 · 페이지 경로(script src · include). */
  final List<String> includes = new ArrayList<>();
  /** 스크립트 구간들(원문 위치, 끝은 들어가지 않음). 페이지가 아니면 파일 전체 하나. */
  final List<int[]> scripts = new ArrayList<>();
  final boolean page;
  final String ext;
  /** JSX 에서 여닫는 짝이 맞지 않는 첫 태그. 맞으면 빈 글. */
  String unpaired = "";
  /** JSX 태그의 어트리뷰트 이름들의 위치. */
  final Set<Integer> attributes = new HashSet<>();
  /** 페이지에서 스크립트 · 스타일 · 주석을 지운 글. 페이지가 아니면 빈 글. */
  String markup = "";
  /** 위치를 지키면서 주석 · JSP 식을 바꾼 글. */
  private final String src;

  private FrontDoc(String path, String text) {
    this.path = path;
    this.text = text;
    this.ext = extension(path);
    this.page = PAGE_EXTS.contains(ext);
    this.src = JSP_EXTS.contains(ext) ? serverText(text) : text;
  }

  static String extension(String path) {
    int dot = path.lastIndexOf('.');
    return dot < 0 ? "" : path.substring(dot + 1).toLowerCase(Locale.ROOT);
  }

  public static FrontDoc of(String path, String text) {
    FrontDoc d = new FrontDoc(path, text);
    d.read();
    return d;
  }

  private void read() {
    if (page) {
      StringBuilder markup = new StringBuilder(src);
      Matcher m = SCRIPT.matcher(src);
      while (m.find()) {
        String head = m.group(1);
        Matcher s = SCRIPT_SRC.matcher(head);
        if (s.find()) includes.add(plain(s.group(1) != null ? s.group(1) : s.group(2)));
        if (!SCRIPT_DATA.matcher(head).find()) {
          scripts.add(new int[]{m.start(2), m.end(2)});
          lex(src, m.start(2), m.end(2), toks, null);
        }
        blank(markup, m.start(), m.end());
      }
      blankAll(markup, STYLE);
      blankAll(markup, HTML_COMMENT);
      Matcher inc = PAGE_INCLUDE.matcher(text);
      while (inc.find()) includes.add(inc.group(1));
      this.markup = markup.toString();
    }
    else {
      scripts.add(new int[]{0, src.length()});
      lex(src, 0, src.length(), toks, CLIENT_JSX_EXTS.contains(ext) ? this : null);
    }
    link();
    if (page || CLIENT_JSX_EXTS.contains(ext)) readTags(page ? markup : maskedForTags(), 0, src.length(), tags, !page);
    tags.sort(Comparator.comparingInt(Tag::from));
    deep.addAll(tags);
    deep.sort(Comparator.comparingInt(Tag::from));
    readModules();
    readDefs();
    nest();
  }

  // ---------------------------------------------------------------- 글자

  /** JSP 주석은 지우고, 주소 태그는 그 주소로, 서버 식은 「알 수 없음」 표시로 바꾼다. 길이는 그대로다. */
  private static String serverText(String text) {
    StringBuilder b = new StringBuilder(text);
    blankAll(b, JSP_COMMENT);
    Matcher u = URL_TAG.matcher(b.toString());
    while (u.find()) {
      String value = u.group(2) != null ? u.group(2) : u.group(3);
      fill(b, u.start(), u.end(), value);
    }
    Matcher s = SERVER_EXPR.matcher(b.toString());
    while (s.find()) {
      String name = s.group(1) != null ? s.group(1) : s.group(2);
      if (name == null) {
        blank(b, s.start(), s.end());
        continue;
      }
      String clean = name.replaceAll("[^\\w.]+", "");
      int room = s.end() - s.start() - 2;
      fill(b, s.start(), s.end(), OPEN + clean.substring(0, Math.min(clean.length(), room)) + CLOSE);
    }
    return b.toString();
  }

  private static void fill(StringBuilder b, int from, int to, String value) {
    for (int i = from; i < to; i++) {
      int at = i - from;
      b.setCharAt(i, at < value.length() ? value.charAt(at) : FILL);
    }
  }

  private static void blankAll(StringBuilder b, Pattern p) {
    Matcher m = p.matcher(b.toString());
    while (m.find()) blank(b, m.start(), m.end());
  }

  private static void blank(StringBuilder b, int from, int to) {
    for (int i = from; i < to; i++) {
      if (b.charAt(i) != '\n') b.setCharAt(i, ' ');
    }
  }

  private static String plain(String s) { return s.indexOf(FILL) < 0 ? s : s.replace(String.valueOf(FILL), ""); }

  private static boolean nameStart(char c) { return Character.isLetter(c) || c == '_' || c == '$' || c == '#'; }
  private static boolean namePart(char c) { return Character.isLetterOrDigit(c) || c == '_' || c == '$'; }

  // ---------------------------------------------------------------- 토큰

  /** s 의 from~to 를 토큰으로 읽어 out 에 넣는다. 닫히지 않은 문자열은 그 줄 끝에서 끝난 것으로 본다. jsx 는 태그를 쓸 수 있는 파일이면 그 문서, 아니면 null. */
  private static void lex(String s, int from, int to, List<Tok> out, FrontDoc jsx) { lex(s, from, to, out, jsx, false); }

  /** closing 이면 짝이 없는 「}」 에서 멈춘다. 멈춘 위치를 돌려준다. */
  private static int lex(String s, int from, int to, List<Tok> out, FrontDoc jsx, boolean closing) {
    int depth = 0;
    int i = from;
    while (i < to) {
      char c = s.charAt(i);
      if (Character.isWhitespace(c) || c == FILL || c == CLOSE) {
        i++;
      }
      else if (c == '/' && i + 1 < to && s.charAt(i + 1) == '/' && !afterColon(s, i, from)) {
        while (i < to && s.charAt(i) != '\n') i++;
      }
      else if (c == '/' && i + 1 < to && s.charAt(i + 1) == '*') {
        int end = s.indexOf("*/", i + 2);
        i = end < 0 || end > to ? to : end + 2;
      }
      else if (c == '<' && s.startsWith("<!--", i)) {
        // HTML 안 스크립트의 옛 숨김 표시. 그 줄만 건너뛴다.
        while (i < to && s.charAt(i) != '\n') i++;
      }
      else if ((c == '\'' || c == '"') && !(c == '\'' && i > from && Character.isLetter(s.charAt(i - 1)))) {
        i = lexString(s, i, to, out);
      }
      else if (c == '`') {
        i = lexTemplate(s, i, to, out);
      }
      else if (c == OPEN) {
        int end = s.indexOf(CLOSE, i);
        if (end < 0 || end >= to) end = to - 1;
        out.add(new Tok(Type.STRING, plain(s.substring(i, end + 1)), i, end + 1, null));
        i = end + 1;
      }
      else if (nameStart(c)) {
        int at = i + 1;
        while (at < to && namePart(s.charAt(at))) at++;
        out.add(new Tok(Type.NAME, s.substring(i, at), i, at, null));
        i = at;
      }
      else if (Character.isDigit(c)) {
        int at = i + 1;
        while (at < to && (namePart(s.charAt(at)) || s.charAt(at) == '.')) at++;
        out.add(new Tok(Type.NUMBER, s.substring(i, at), i, at, null));
        i = at;
      }
      else if (c == '/' && regexHere(out)) {
        i = regexEnd(s, i, to, out);
      }
      else if (c == '<' && jsx != null && !jsx.unclosed.contains(i) && elementHere(s, i, to, out)) {
        int size = out.size();
        int end = lexElement(s, i, to, out, jsx);
        if (end < 0) {
          // 끝까지 닫히지 않았다. 태그가 아닌 것처럼 읽는다.
          jsx.unclosed.add(i);
          out.subList(size, out.size()).clear();
          out.add(new Tok(Type.PUNCT, "<", i, i + 1, null));
          end = i + 1;
        }
        i = end;
      }
      else {
        if (c == '{') depth++;
        if (c == '}' && depth-- == 0 && closing) return i;
        String p = punct(s, i);
        out.add(new Tok(Type.PUNCT, p, i, i + p.length(), null));
        i += p.length();
      }
    }
    return to;
  }

  private static final Pattern GENERIC = Pattern.compile("<\\s*(?:const\\s+)?[A-Za-z_$][\\w$]*\\s*(?:,|=|extends\\s)");

  private static final Pattern TYPED = Pattern.compile("<([A-Z][\\w$]*)>\\(");

  /** 식이 올 자리의 「&lt;이름」 · 「&lt;&gt;」 인가. &lt;T,&gt;(x) =&gt; 와 &lt;T extends X&gt; 는 타입이다. */
  private static boolean elementHere(String s, int i, int to, List<Tok> out) {
    if (i + 1 >= to || !Character.isLetter(s.charAt(i + 1)) && s.charAt(i + 1) != '>' && s.charAt(i + 1) != '_') return false;
    if (!regexHere(out) || GENERIC.matcher(s).region(i, to).lookingAt()) return false;
    // <T>(rows: T[]) => … 는 타입이다.
    Matcher type = TYPED.matcher(s).region(i, to);
    return !type.lookingAt() || s.indexOf("</" + type.group(1) + ">", type.end()) >= 0;
  }

  /** 「&lt;」 에서 시작하는 요소를 토큰으로 읽고 끝난 위치를 돌려준다. 태그 사이의 글은 토큰이 아니다. 끝까지 닫히지 않으면 -1. */
  private static int lexElement(String s, int from, int to, List<Tok> out, FrontDoc jsx) {
    List<String> open = new ArrayList<>();
    int i = from;
    do {
      char c = s.charAt(i);
      if (c == '{') {
        out.add(new Tok(Type.PUNCT, "{", i, i + 1, null));
        i = lex(s, i + 1, to, out, jsx, true);
        if (i >= to) return -1;
        out.add(new Tok(Type.PUNCT, "}", i, i + 1, null));
        i++;
      }
      else if (c != '<') i++;
      else {
        boolean close = i + 1 < to && s.charAt(i + 1) == '/';
        out.add(new Tok(Type.PUNCT, "<", i, i + 1, null));
        if (close) out.add(new Tok(Type.PUNCT, "/", i + 1, i + 2, null));
        int at = i + (close ? 2 : 1);
        int end = at;
        while (end < to && tagPart(s.charAt(end))) end++;
        String name = s.substring(at, end);
        lex(s, at, end, out, null);
        i = lexHead(s, end, to, out, jsx);
        if (i < 0) {
          if (jsx.unpaired.isEmpty()) jsx.unpaired = "<" + name + ">";
          return -1;
        }
        boolean alone = s.charAt(i - 2) == '/' && !close;
        if (close) {
          String last = open.isEmpty() ? "" : open.remove(open.size() - 1);
          if (!last.equals(name) && jsx.unpaired.isEmpty()) jsx.unpaired = "<" + last + ">";
        }
        else if (!alone) open.add(name);
      }
    } while (i < to && !open.isEmpty());
    if (open.isEmpty()) return i;
    if (jsx.unpaired.isEmpty()) jsx.unpaired = "<" + open.get(open.size() - 1) + ">";
    return -1;
  }

  /** 태그 이름 뒤의 속성들을 읽고 「&gt;」 다음 위치를 돌려준다. 없으면 -1. */
  private static int lexHead(String s, int from, int to, List<Tok> out, FrontDoc jsx) {
    int types = 0;
    int i = from;
    while (i < to) {
      char c = s.charAt(i);
      if (c == '"' || c == '\'') {
        // 속성의 문자열은 여러 줄일 수 있고 \\ 로 벗어나지 않는다.
        int end = s.indexOf(c, i + 1);
        if (end < 0 || end >= to) return -1;
        out.add(new Tok(Type.STRING, s.substring(i + 1, end), i, end + 1, null));
        i = end + 1;
      }
      else if (c == '{') {
        out.add(new Tok(Type.PUNCT, "{", i, i + 1, null));
        i = lex(s, i + 1, to, out, jsx, true);
        if (i >= to) return -1;
        out.add(new Tok(Type.PUNCT, "}", i, i + 1, null));
        i++;
      }
      else if (s.startsWith("/*", i)) {
        int end = s.indexOf("*/", i + 2);
        i = end < 0 ? to : end + 2;
      }
      else if (s.startsWith("//", i)) {
        while (i < to && s.charAt(i) != '\n') i++;
      }
      else if (nameStart(c)) {
        int at = i + 1;
        while (at < to && namePart(s.charAt(at))) at++;
        out.add(new Tok(Type.NAME, s.substring(i, at), i, at, null));
        if (types == 0) jsx.attributes.add(i);
        i = at;
      }
      else if (Character.isWhitespace(c)) i++;
      else {
        // <Table<Row> rows={…}> 의 타입 파라미터
        if (c == '<') types++;
        out.add(new Tok(Type.PUNCT, String.valueOf(c), i, i + 1, null));
        i++;
        if (c == '>' && types-- == 0) return i;
      }
    }
    return -1;
  }

  /** JSX 글 안의 「https://…」 는 주석이 아니다. */
  private static boolean afterColon(String s, int i, int from) { return i > from && s.charAt(i - 1) == ':'; }

  private static String punct(String s, int i) {
    for (String p : PUNCTS) {
      if (s.startsWith(p, i)) {
        // 「a?.5:b」 의 ?. 는 선택 연결이 아니다.
        if (p.equals("?.") && i + 2 < s.length() && Character.isDigit(s.charAt(i + 2))) continue;
        return p;
      }
    }
    return s.substring(i, i + 1);
  }

  private static int lexString(String s, int from, int to, List<Tok> out) {
    char q = s.charAt(from);
    StringBuilder v = new StringBuilder();
    int i = from + 1;
    while (i < to) {
      char c = s.charAt(i);
      if (c == q) {
        out.add(new Tok(Type.STRING, plain(v.toString()), from, i + 1, null));
        return i + 1;
      }
      if (c == '\n') break;
      if (c == '\\' && i + 1 < to) {
        i++;
        c = s.charAt(i);
        if (c == '\n' || c == '\r') {
          i++;
          continue;
        }
        if (c == 'n' || c == 't' || c == 'r') c = ' ';
      }
      v.append(c);
      i++;
    }
    out.add(new Tok(Type.STRING, plain(v.toString()), from, i, null));
    return i;
  }

  private static int lexTemplate(String s, int from, int to, List<Tok> out) {
    List<Object> parts = new ArrayList<>();
    StringBuilder v = new StringBuilder();
    int i = from + 1;
    while (i < to && s.charAt(i) != '`') {
      char c = s.charAt(i);
      if (c == '\\' && i + 1 < to) {
        v.append(s.charAt(i + 1));
        i += 2;
      }
      else if (c == '$' && i + 1 < to && s.charAt(i + 1) == '{') {
        if (v.length() > 0) parts.add(plain(v.toString()));
        v.setLength(0);
        List<Tok> inner = new ArrayList<>();
        int end = lex(s, i + 2, to, inner, null, true);
        parts.add(inner);
        i = Math.min(to, end + 1);
      }
      else {
        v.append(c);
        i++;
      }
    }
    if (v.length() > 0) parts.add(plain(v.toString()));
    int end = Math.min(to, i + 1);
    out.add(new Tok(Type.TEMPLATE, "", from, end, parts));
    return end;
  }

  private static boolean regexHere(List<Tok> out) {
    if (out.isEmpty()) return true;
    Tok p = out.get(out.size() - 1);
    return p.type() == Type.PUNCT ? BEFORE_REGEX.contains(p.text()) : p.name() && BEFORE_REGEX_NAMES.contains(p.text());
  }

  /** 정규식을 건너뛴다. 그 줄에서 끝나지 않으면 「/」 하나만 기호로 본다. */
  private static int regexEnd(String s, int from, int to, List<Tok> out) {
    boolean set = false;
    for (int i = from + 1; i < to && s.charAt(i) != '\n'; i++) {
      char c = s.charAt(i);
      if (c == '\\') i++;
      else if (c == '[') set = true;
      else if (c == ']') set = false;
      else if (c == '/' && !set) {
        int end = i + 1;
        while (end < to && Character.isLetter(s.charAt(end))) end++;
        out.add(new Tok(Type.NUMBER, "/", from, end, null));
        return end;
      }
    }
    out.add(new Tok(Type.PUNCT, "/", from, from + 1, null));
    return from + 1;
  }

  // ---------------------------------------------------------------- 괄호

  private void link() {
    int n = toks.size();
    pair = new int[n];
    outer = new int[n];
    Arrays.fill(pair, -1);
    List<Integer> stack = new ArrayList<>();
    for (int i = 0; i < n; i++) {
      Tok t = toks.get(i);
      if (t.type() == Type.PUNCT && closes(t.text()) != null) {
        // 짝이 어긋난 글(JSX 의 글자 등)에서도 뒤가 모두 틀어지지 않게, 맞는 여는 괄호가 나올 때까지 버린다.
        String open = closes(t.text());
        int at = stack.size() - 1;
        while (at >= 0 && !toks.get(stack.get(at)).text().equals(open)) at--;
        if (at >= 0) {
          int o = stack.get(at);
          while (stack.size() > at) stack.remove(stack.size() - 1);
          pair[o] = i;
          pair[i] = o;
        }
      }
      outer[i] = stack.isEmpty() ? -1 : stack.get(stack.size() - 1);
      if (t.is("(") || t.is("[") || t.is("{")) stack.add(i);
    }
  }

  private static String closes(String p) {
    return switch (p) {
      case ")" -> "(";
      case "]" -> "[";
      case "}" -> "{";
      default -> null;
    };
  }

  Tok tok(int i) { return i >= 0 && i < toks.size() ? toks.get(i) : NONE; }

  private static final Tok NONE = new Tok(Type.PUNCT, "", -1, -1, null);

  boolean newLineBefore(int i) {
    if (i <= 0 || i >= toks.size()) return true;
    for (int k = toks.get(i - 1).to(); k < toks.get(i).from(); k++) if (src.charAt(k) == '\n') return true;
    return false;
  }

  /** from 에서 시작하는 식의 끝(들어가지 않음): 「;」 「,」 닫는 괄호, 또는 이어지지 않는 줄바꿈. limit 를 넘지 않는다. */
  int exprEnd(int from, int limit) {
    int i = from;
    while (i < limit) {
      Tok t = toks.get(i);
      if (t.is(";") || t.is(",") || t.is(")") || t.is("]") || t.is("}")) return i;
      int typed = t.is("<") ? generic(i, from) : -1;
      if (typed > 0) {
        i = typed + 1;
        continue;
      }
      if (i > from && newLineBefore(i) && !continues(i)) return i;
      i = pair[i] > i ? pair[i] + 1 : i + 1;
    }
    return limit;
  }

  /** from 에서 시작한 식에 든 타입 파라미터 forwardRef&lt;A, B&gt;( · &lt;A, B&gt;(a) =&gt; 의 「&gt;」 위치. 그것이 아니면 -1. */
  private int generic(int at, int from) {
    if (at > from && !tok(at - 1).name("async") && (!tok(at - 1).name() || tok(at - 1).to() != tok(at).from())) return -1;
    int depth = 0;
    for (int k = at; k < toks.size() && k < at + MAX_TYPE; k++) {
      Tok t = tok(k);
      if (t.is(";") || t.is("&&") || t.is("||") || t.is(")") || t.is("}") || t.is("]")) return -1;
      if (t.is("<")) depth++;
      if (t.is(">") && --depth == 0) return tok(k + 1).is("(") ? k : -1;
      if (pair[k] > k) k = pair[k];
    }
    return -1;
  }

  /** 줄이 바뀐 at 이 앞줄의 식에 이어지는가. */
  private boolean continues(int at) {
    Tok before = tok(at - 1);
    Tok after = tok(at);
    if (after.type() == Type.PUNCT && !Set.of("{", "[", "(", "!", "++", "--", "...", "@", "<").contains(after.text())) return true;
    if (after.name() && CONTINUE_NAMES.contains(after.text())) return true;
    // <Icon ⏎ name="a" 의 속성
    if (attributes.contains(after.from())) return true;
    if (before.is(">") && after.name() && closed(at - 1)) return false;
    // params.id! 처럼 뒤에 붙은 「!」
    if (before.is("!") && (tok(at - 2).name() || tok(at - 2).is(")") || tok(at - 2).is("]"))) return false;
    if (before.type() == Type.PUNCT) return !Set.of(")", "]", "}", "++", "--").contains(before.text());
    return before.name() && UNFINISHED_NAMES.contains(before.text());
  }

  /** 비교가 아니라 타입(Ref&lt;Row&gt;)이나 태그(&lt;Icon /&gt; · &lt;/div&gt;)를 닫는 「&gt;」 인가. */
  private boolean closed(int at) {
    if (tok(at - 1).is("/")) return true;
    int depth = 0;
    for (int k = at; k > 0 && k > at - MAX_TYPE; k--) {
      Tok t = tok(k);
      if (t.is(";") || t.is("&&") || t.is("||") || t.is("(") || t.is("{") || t.is("[")) return false;
      if (t.is(">")) depth++;
      if (t.is("<") && --depth == 0) return tok(k + 1).is("/") || tok(k - 1).name() && tok(k - 1).to() == t.from();
      if (pair[k] >= 0 && pair[k] < k) k = pair[k];
    }
    return false;
  }

  /** from~to 를 맨 바깥의 sep 로 나눈 토큰 범위들. 빈 조각은 뺀다. */
  List<int[]> split(int from, int to, String sep) {
    List<int[]> out = new ArrayList<>();
    int start = from;
    int i = from;
    while (i < to) {
      if (toks.get(i).is(sep)) {
        if (i > start) out.add(new int[]{start, i});
        start = i + 1;
      }
      i = pair[i] > i && pair[i] < to ? pair[i] + 1 : i + 1;
    }
    if (to > start) out.add(new int[]{start, to});
    return out;
  }

  // ---------------------------------------------------------------- import · export

  private void readModules() {
    for (int i = 0; i < toks.size(); i++) {
      if (outer[i] >= 0) continue;
      if (tok(i).name("import") && !tok(i + 1).is("(") && !tok(i + 1).is(".")) readImport(i);
      else if (tok(i).name("export")) readExport(i);
    }
  }

  private void readImport(int at) {
    int from = -1;
    for (int k = at + 1; k < toks.size() && k < at + 400; k++) {
      if (tok(k).name("from") && tok(k + 1).type() == Type.STRING) {
        from = k;
        break;
      }
      if (tok(k).is(";") || (tok(k).type() == Type.STRING)) return;
    }
    if (from < 0) return;
    String spec = tok(from + 1).text();
    int i = at + 1;
    if (tok(i).name("type") && !tok(i + 1).name("from") && !tok(i + 1).is(",")) i++;
    while (i < from) {
      Tok t = tok(i);
      if (t.is("*") && tok(i + 1).name("as")) {
        imports.put(tok(i + 2).text(), new Import(spec, ALL));
        i += 3;
      }
      else if (t.is("{") && pair[i] > 0) {
        for (Map.Entry<String, String> e : names(i).entrySet()) imports.put(e.getValue(), new Import(spec, e.getKey()));
        i = pair[i] + 1;
      }
      else {
        if (t.name()) imports.put(t.text(), new Import(spec, DEFAULT_NAME));
        i++;
      }
    }
  }

  /** { a, b as c, type d } → 「바깥 이름 → 안에서 쓰는 이름」. */
  private Map<String, String> names(int open) {
    Map<String, String> out = new LinkedHashMap<>();
    for (int[] r : split(open + 1, pair[open], ",")) {
      int k = r[0];
      if (tok(k).name("type") && r[1] - k > 1 && !tok(k + 1).name("as")) k++;
      if (!tok(k).name()) continue;
      out.put(tok(k).text(), tok(k + 1).name("as") && k + 2 < r[1] ? tok(k + 2).text() : tok(k).text());
    }
    return out;
  }

  private void readExport(int at) {
    // export type * from
    if (tok(at + 1).name("type") && tok(at + 2).is("*")) at++;
    Tok next = tok(at + 1);
    if (next.is("*")) {
      boolean named = tok(at + 2).name("as");
      int f = named ? at + 4 : at + 2;
      if (!tok(f).name("from") || tok(f + 1).type() != Type.STRING) return;
      if (named) reexports.put(tok(at + 3).text(), new Import(tok(f + 1).text(), ALL));
      else exportAll.add(tok(f + 1).text());
    }
    else if (next.is("{") && pair[at + 1] > 0) {
      int end = pair[at + 1];
      boolean other = tok(end + 1).name("from") && tok(end + 2).type() == Type.STRING;
      for (Map.Entry<String, String> e : names(at + 1).entrySet()) {
        if (other) reexports.put(e.getValue(), new Import(tok(end + 2).text(), e.getKey()));
        else exportNames.put(e.getValue(), e.getKey());
      }
    }
    else if (next.name(DEFAULT_NAME)) {
      int from = at + 2;
      if (from >= toks.size()) return;
      int end = from;
      if (tok(from).name("class") || tok(from).name("function") || tok(from).name("async")) {
        for (int k = from; k < toks.size(); k++) {
          if (tok(k).is("(") && pair[k] > k) k = pair[k];
          else if (tok(k).is("{") && pair[k] > k) {
            end = pair[k] + 1;
            break;
          }
        }
      }
      if (end == from) end = exprEnd(from, toks.size());
      if (end > from) defs.add(value(Kind.DEFAULT, DEFAULT_NAME, at + 1, from, end, null));
    }
  }

  // ---------------------------------------------------------------- 선언

  private void readDefs() {
    int n = toks.size();
    for (int i = 0; i < n; i++) {
      Tok t = tok(i);
      if (!t.name() && t.type() != Type.STRING) continue;
      Tok prev = tok(i - 1);
      if (prev.is(".") || prev.is("?.")) continue;
      if (t.name("function")) {
        int k = tok(i + 1).is("*") ? i + 2 : i + 1;
        if (tok(k).name()) addFunction(Kind.FUNCTION, tok(k).text(), k, k + 1);
      }
      else if (t.name("const") || t.name("let") || t.name("var")) {
        if (!prev.is("(") || !tok(i - 2).name("for")) readVariables(i + 1);
      }
      else if (t.name("class") && tok(i + 1).name()) {
        for (int k = i + 2; k < n && k < i + 60; k++) {
          if (tok(k).is("{")) {
            if (pair[k] > k) defs.add(new Def(Kind.CLASS, tok(i + 1).text(), i + 1, i, pair[k] + 1, false, k + 1, List.of(), null, false));
            break;
          }
        }
      }
      else {
        readMember(i);
      }
    }
  }

  private void readVariables(int at) {
    int i = at;
    while (i < toks.size()) {
      Tok t = tok(i);
      int eq = -1;
      int after = (t.is("{") || t.is("[")) && pair[i] > i ? pair[i] + 1 : i + 1;
      if (!t.name() && after == i + 1) return;
      // 「name: Type = 값」 의 타입을 건너뛴다. Record<string, string> 의 쉼표는 끝이 아니다.
      int angle = 0;
      for (int k = after; k < toks.size() && k < after + 200; k++) {
        // let timer: number 다음 줄은 다른 문장이다.
        if (k > after && angle == 0 && newLineBefore(k) && !continues(k)) break;
        if (tok(k).is("<")) angle++;
        if (tok(k).is(">") && angle > 0) angle--;
        if (tok(k).is("=")) {
          eq = k;
          break;
        }
        if (tok(k).is(";") || tok(k).is(",") && angle == 0 || tok(k).is(")") || tok(k).is("=>") && !tok(after).is(":")) break;
        if (k == after && !tok(k).is(":") && !tok(k).is("!")) break;
        if (pair[k] > k) k = pair[k];
      }
      if (eq < 0) return;
      int end = exprEnd(eq + 1, toks.size());
      if (end == eq + 1) return;
      if (t.name()) {
        defs.add(value(Kind.VARIABLE, t.text(), i, eq + 1, end, null));
      }
      else if (t.is("{")) {
        for (Map.Entry<String, String> e : keys(i).entrySet()) {
          defs.add(new Def(Kind.VARIABLE, e.getKey(), i, eq + 1, end, false, eq + 1, List.of(), e.getValue(), false));
        }
      }
      else {
        // 배열로 받은 것([run, state])은 어느 자리인지와 상관없이 그 값을 만든 식을 가리킨다.
        for (int[] r : split(i + 1, pair[i], ",")) {
          if (tok(r[0]).is("...")) r[0]++;
          if (tok(r[0]).name()) defs.add(new Def(Kind.VARIABLE, tok(r[0]).text(), r[0], eq + 1, end, false, eq + 1, List.of(), "", false));
          else if (tok(r[0]).is("{") && pair[r[0]] > 0) for (Map.Entry<String, String> e : keys(r[0]).entrySet()) defs.add(new Def(Kind.VARIABLE, e.getKey(), r[0], eq + 1, end, false, eq + 1, List.of(), "[" + e.getValue() + "]", false));
        }
      }
      if (!tok(end).is(",")) return;
      i = end + 1;
    }
  }

  /** 구조 분해 { a, b: c, d = 1, ...rest } → 「받은 이름 → 프로퍼티 이름」. */
  private Map<String, String> keys(int open) {
    Map<String, String> out = new LinkedHashMap<>();
    for (int[] r : split(open + 1, pair[open], ",")) {
      if (tok(r[0]).is("...")) r[0]++;
      // [key]: name
      int computed = tok(r[0]).is("[") && pair[r[0]] > 0 && tok(pair[r[0]] + 1).is(":") ? pair[r[0]] + 2 : -1;
      if (computed > 0 && tok(computed).name()) out.put(tok(computed).text(), "[" + tok(computed).text() + "]");
      // 'aria-label': label
      if (tok(r[0]).type() == Type.STRING && tok(r[0] + 1).is(":") && tok(r[0] + 2).name()) out.put(tok(r[0] + 2).text(), tok(r[0]).text());
      if (!tok(r[0]).name()) continue;
      // state: { rows } 의 안쪽 이름은 어디서 왔는지 따라가지 않는다.
      if (tok(r[0] + 1).is(":") && tok(r[0] + 2).is("{") && pair[r[0] + 2] > 0) {
        for (Map.Entry<String, String> e : keys(r[0] + 2).entrySet()) out.put(e.getKey(), tok(r[0]).text() + "." + e.getValue());
        continue;
      }
      boolean renamed = tok(r[0] + 1).is(":") && tok(r[0] + 2).name();
      out.put(renamed ? tok(r[0] + 2).text() : tok(r[0]).text(), tok(r[0]).text());
    }
    return out;
  }

  /** 객체 · 클래스의 메서드 · 프로퍼티, 그리고 「이름 = 값」. */
  private void readMember(int i) {
    Tok t = tok(i);
    Tok next = tok(i + 1);
    Tok prev = tok(i - 1);
    boolean inBrace = outer[i] >= 0 && tok(outer[i]).is("{");
    boolean itemStart = prev.is("{") || prev.is(",") || prev.is("}") || prev.is(";") || prev.is("*") || newLineBefore(i)
        || prev.name() && MODIFIERS.contains(prev.text());
    if (inBrace && itemStart && next.is("(") && !(t.name() && KEYWORDS.contains(t.text())) && pair[i + 1] > 0 && bodyAfter(pair[i + 1] + 1) > 0) {
      addFunction(Kind.METHOD, t.text(), i, i + 1);
    }
    else if (inBrace && (prev.is("{") || prev.is(",")) && next.is(":")) {
      int limit = pair[outer[i]] > 0 ? pair[outer[i]] : toks.size();
      int end = i + 2;
      while (end < limit && !tok(end).is(",")) end = pair[end] > end ? pair[end] + 1 : end + 1;
      if (end > i + 2) defs.add(value(Kind.PROPERTY, t.text(), i, i + 2, end, null));
    }
    else if (t.name() && (next.is("=") || next.is("+="))) {
      // JSX 어트리뷰트의 값은 문자열 하나나 { } 하나다.
      int end = !attributes.contains(t.from()) ? exprEnd(i + 2, toks.size()) : tok(i + 2).is("{") ? pair[i + 2] + 1 : Math.min(i + 3, toks.size());
      if (end > i + 2) defs.add(assigned(i, i + 2, end, next.is("+=")));
    }
    else if (t.name() && next.is(".")) {
      // a.b.c = 값: 이름은 마지막 마디.
      int k = i;
      while (tok(k + 1).is(".") && tok(k + 2).name()) k += 2;
      if (k > i && tok(k + 1).is("=")) {
        int end = exprEnd(k + 2, toks.size());
        if (end > k + 2) defs.add(assigned(k, k + 2, end, false));
      }
    }
  }

  private Def assigned(int name, int from, int to, boolean add) {
    Def d = value(Kind.ASSIGNED, tok(name).text(), name, from, to, null);
    return new Def(Kind.ASSIGNED, d.name, name, from, to, d.function, d.body, d.params, null, add);
  }

  /** 파라미터 괄호 뒤 자리(at)에서 본문 「{」 의 위치. 돌려주는 타입(: Promise&lt;X&gt;)은 건너뛴다. 본문이 없으면 -1. */
  private int bodyAfter(int at) {
    if (tok(at).is("{")) return pair[at] > at ? at : -1;
    if (!tok(at).is(":")) return -1;
    for (int k = at + 1; k < toks.size() && k < at + 80; k++) {
      Tok t = tok(k);
      if (t.is("{")) {
        if (pair[k] < 0) return -1;
        // 「: { a: string } {」 처럼 타입이 괄호면 뒤에 본문이 또 온다.
        if (k == at + 1 || tok(k - 1).is("<") || tok(k - 1).is("|")) {
          k = pair[k];
          continue;
        }
        return k;
      }
      if (t.is(";") || t.is("=") || t.is(",") && angleDepth(at, k) == 0 || t.is(")") || t.is("=>")) return -1;
      if (pair[k] > k) k = pair[k];
    }
    return -1;
  }

  private int angleDepth(int from, int to) {
    int d = 0;
    for (int k = from; k < to; k++) {
      if (tok(k).is("<")) d++;
      if (tok(k).is(">")) d--;
    }
    return d;
  }

  /** open 은 파라미터의 「(」 앞일 수 있다(타입 파라미터 &lt;T&gt; 를 건너뛴다). */
  private void addFunction(Kind kind, String name, int nameTok, int open) {
    int o = open;
    while (o < toks.size() && o < open + 40 && !tok(o).is("(")) o++;
    if (!tok(o).is("(") || pair[o] < 0) return;
    int b = bodyAfter(pair[o] + 1);
    if (b > 0) defs.add(new Def(kind, name, nameTok, o, pair[b] + 1, true, b, params(o), null, false));
  }

  private List<Param> params(int open) {
    List<Param> out = new ArrayList<>();
    for (int[] r : split(open + 1, pair[open], ",")) {
      int k = tok(r[0]).is("...") ? r[0] + 1 : r[0];
      while (tok(k).name() && MODIFIERS.contains(tok(k).text()) && tok(k + 1).name()) k++;
      if (tok(k).is("{") && pair[k] > k) out.add(new Param("", keys(k)));
      else out.add(new Param(tok(k).text(), Map.of()));
    }
    return out;
  }

  /** 값 from~to 가 함수(화살표 · function)면 함수 선언으로, 아니면 값 선언으로. */
  private Def value(Kind kind, String name, int nameTok, int from, int to, String key) {
    int i = tok(from).name("async") ? from + 1 : from;
    if (tok(i).name("function")) {
      int o = i + 1;
      while (o < to && !tok(o).is("(")) o++;
      if (o < to && pair[o] > 0) {
        int b = bodyAfter(pair[o] + 1);
        if (b > 0) return new Def(kind, name, nameTok, o, Math.max(to, pair[b] + 1), true, b, params(o), key, false);
      }
    }
    int arrow = arrow(i, to);
    if (arrow > 0) {
      List<Param> params = List.of();
      if (tok(i).name()) params = List.of(new Param(tok(i).text(), Map.of()));
      else {
        int o = i;
        while (!tok(o).is("(")) o++;
        params = params(o);
      }
      return new Def(kind, name, nameTok, from, to, true, arrow + 1, params, key, false);
    }
    return new Def(kind, name, nameTok, from, to, false, from, List.of(), key, false);
  }

  /** i 에서 시작하는 화살표 함수의 「=>」 위치. 아니면 -1. */
  int arrow(int i, int to) {
    if (tok(i).name() && tok(i + 1).is("=>")) return i + 1;
    int o = i;
    if (tok(o).is("<")) {
      while (o < to && o < i + 80 && !tok(o).is("(")) o++;
    }
    if (o >= to || !tok(o).is("(") || pair[o] < 0) return -1;
    int k = pair[o] + 1;
    if (tok(k).is("=>")) return k;
    if (!tok(k).is(":")) return -1;
    for (int j = k + 1; j < to && j < k + 60; j++) {
      if (tok(j).is("=>")) return j;
      if (tok(j).is(";") || tok(j).is("=")) return -1;
      if (pair[j] > j) j = pair[j];
    }
    return -1;
  }

  private void nest() {
    // const a = { … } 는 선언이지 다시 넣은 것이 아니다.
    Set<Integer> declared = new HashSet<>();
    for (Def d : defs) if (d.kind == Kind.VARIABLE) declared.add(d.nameTok);
    defs.removeIf(d -> d.kind == Kind.ASSIGNED && declared.contains(d.nameTok));
    defs.sort((a, b) -> a.from != b.from ? Integer.compare(a.from, b.from) : Integer.compare(b.to, a.to));
    List<Def> stack = new ArrayList<>();
    for (Def d : defs) {
      while (!stack.isEmpty() && stack.get(stack.size() - 1).to <= d.nameTok) stack.remove(stack.size() - 1);
      for (int k = stack.size() - 1; k >= 0; k--) {
        if (stack.get(k).contains(d.nameTok)) {
          d.parent = stack.get(k);
          break;
        }
      }
      stack.add(d);
    }
  }

  // ---------------------------------------------------------------- 마크업

  /** JSX 태그를 읽을 글: 스크립트의 주석 · 문자열 안의 「&lt;」 를 태그로 읽지 않게 지운다. 어트리뷰트 값은 남긴다. */
  private CharSequence maskedForTags() {
    StringBuilder b = new StringBuilder(src);
    int at = 0;
    for (Tok t : toks) {
      // 토큰 사이에 남는 것은 공백과 주석뿐이다.
      blank(b, at, t.from());
      boolean attrValue = t.from() > 0 && src.charAt(t.from() - 1) == '=';
      if (t.type() == Type.TEMPLATE || t.type() == Type.STRING && !attrValue) blank(b, t.from(), t.to());
      at = t.to();
    }
    blank(b, at, b.length());
    return b;
  }

  /** s 의 from~n 에 있는 태그를 out 에 넣는다. JSX 어트리뷰트의 값 { … } 안의 것은 deep 에만 넣는다. */
  private void readTags(CharSequence s, int from, int n, List<Tag> out, boolean jsx) {
    List<Tag> open = new ArrayList<>();
    int i = from;
    while (i < n) {
      if (s.charAt(i) != '<' || i + 1 >= n) {
        i++;
        continue;
      }
      char c = s.charAt(i + 1);
      if (c == '/') {
        int at = i + 2;
        while (at < n && tagPart(s.charAt(at))) at++;
        closeTag(open, out, s.subSequence(i + 2, at).toString(), at + 1);
        i = at;
        continue;
      }
      // JSX: 「a <b」 비교나 제네릭 Foo<Bar> 가 아니라 앞이 이름 글자가 아닌 것만.
      if (!Character.isLetter(c) || jsx && (i > 0 && namePart(s.charAt(i - 1)) || GENERIC.matcher(s).region(i, n).lookingAt())) {
        i++;
        continue;
      }
      int at = i + 1;
      while (at < n && tagPart(s.charAt(at))) at++;
      String name = s.subSequence(i + 1, at).toString();
      List<Attr> attrs = new ArrayList<>();
      int end = readAttrs(s, at, attrs, jsx);
      if (end < 0 || end > n) {
        i = at;
        continue;
      }
      if (jsx) for (Attr a : attrs) if (s.charAt(a.from() - 1) == '{') readTags(s, a.from(), a.from() + a.value().length(), deep, true);
      Tag tag = new Tag(name, i, end, end, attrs);
      if (s.charAt(end - 2) == '/') out.add(tag);
      else open.add(tag);
      i = end;
    }
    out.addAll(open);
  }

  private static boolean tagPart(char c) { return Character.isLetterOrDigit(c) || c == '-' || c == ':' || c == '.' || c == '_'; }

  private static void closeTag(List<Tag> open, List<Tag> out, String name, int end) {
    for (int k = open.size() - 1; k >= 0; k--) {
      if (!open.get(k).name().equalsIgnoreCase(name)) continue;
      // 안쪽에 닫지 않은 것(input · br 등)은 여는 태그만으로 끝난 것이다.
      while (open.size() > k + 1) out.add(open.remove(open.size() - 1));
      Tag t = open.remove(k);
      out.add(new Tag(t.name(), t.from(), t.openEnd(), end, t.attrs()));
      return;
    }
  }

  /** 어트리뷰트를 읽고 「&gt;」 다음 위치를 돌려준다. 태그가 아니면 -1. */
  private int readAttrs(CharSequence s, int from, List<Attr> out, boolean jsx) {
    int n = s.length();
    int i = from;
    while (i < n) {
      char c = s.charAt(i);
      if (c == '>') return i + 1;
      if (Character.isWhitespace(c) || c == '/' || c == FILL) {
        i++;
        continue;
      }
      if (c == '{' || c == OPEN) {
        i = skipBraces(s, i);
        continue;
      }
      if (c == '<' || c == ';' || jsx && !Character.isLetter(c) && c != '_') return -1;
      int at = i;
      while (at < n && !Character.isWhitespace(s.charAt(at)) && "=>/<".indexOf(s.charAt(at)) < 0) at++;
      if (at == i) return -1;
      String name = s.subSequence(i, at).toString();
      int k = at;
      while (k < n && Character.isWhitespace(s.charAt(k))) k++;
      if (k >= n || s.charAt(k) != '=') {
        out.add(new Attr(name, "", at));
        i = at;
        continue;
      }
      k++;
      while (k < n && Character.isWhitespace(s.charAt(k))) k++;
      if (k >= n) return -1;
      char q = s.charAt(k);
      int start;
      int end;
      if (q == '"' || q == '\'') {
        start = k + 1;
        end = indexOf(s, q, start);
        if (end < 0) return -1;
        i = end + 1;
      }
      else if (q == '{') {
        start = k + 1;
        i = skipBraces(s, k);
        end = i - 1;
      }
      else {
        start = k;
        end = k;
        while (end < n && !Character.isWhitespace(s.charAt(end)) && s.charAt(end) != '>') end++;
        i = end;
      }
      // 값은 지우지 않은 원래 글에서 읽는다(JSX 값 안의 문자열이 지워져 있다).
      out.add(new Attr(name, src.substring(start, Math.max(start, end)), start));
    }
    return -1;
  }

  private static int indexOf(CharSequence s, char c, int from) {
    for (int i = from; i < s.length(); i++) if (s.charAt(i) == c) return i;
    return -1;
  }

  private int skipBraces(CharSequence s, int from) {
    if (s.charAt(from) == OPEN) {
      int end = indexOf(s, CLOSE, from);
      return end < 0 ? s.length() : end + 1;
    }
    // JSX 는 문자열에 든 괄호를 세지 않은 짝을 쓴다.
    int at = tokAt(from);
    if (at >= 0 && tok(at).from() == from && pair[at] > at) return tok(pair[at]).to();
    int depth = 0;
    for (int i = from; i < s.length(); i++) {
      if (s.charAt(i) == '{') depth++;
      if (s.charAt(i) == '}' && --depth == 0) return i + 1;
    }
    return s.length();
  }

  // ---------------------------------------------------------------- 찾기

  /** &lt;style&gt; 안을 같은 길이의 빈칸으로 지운 원문. 스크립트의 문자열에 든 '&lt;style&gt;' 은 그대로 둔다. */
  String unstyled() {
    StringBuilder b = new StringBuilder(text);
    Matcher m = STYLE.matcher(text);
    for (int at = 0; page && m.find(at); ) {
      boolean code = inScript(m.start());
      if (!code) blank(b, m.start(), m.end());
      at = code ? m.start() + 1 : m.end();
    }
    return b.toString();
  }

  boolean inScript(int offset) {
    for (int[] r : scripts) if (offset >= r[0] && offset <= r[1]) return true;
    return false;
  }

  /** offset 에 걸친 토큰. 이름 바로 뒤면 그 이름. 없으면 -1. */
  int tokAt(int offset) {
    int lo = 0;
    int hi = toks.size() - 1;
    int found = -1;
    while (lo <= hi) {
      int mid = (lo + hi) >>> 1;
      if (toks.get(mid).from() <= offset) {
        found = mid;
        lo = mid + 1;
      }
      else hi = mid - 1;
    }
    if (found < 0) return -1;
    if (toks.get(found).from() == offset && !toks.get(found).name() && found > 0
        && toks.get(found - 1).to() == offset && toks.get(found - 1).name()) return found - 1;
    return offset <= toks.get(found).to() ? found : -1;
  }

  /** 짧은 식(어트리뷰트 값)을 이 파일의 스코프에서 따로 읽은 문서. 위치는 0부터다. */
  FrontDoc snippet(Attr a) {
    FrontDoc d = new FrontDoc(path + "#" + a.from(), a.value());
    lex(d.text, 0, d.text.length(), d.toks, null);
    d.link();
    d.readDefs();
    d.nest();
    return d;
  }

  /** 이어진 토큰들의 원문. */
  String sourceOf(List<Tok> list) {
    return list.isEmpty() ? "" : src.substring(list.get(0).from(), list.get(list.size() - 1).to());
  }

  /** 토큰 범위의 식 글(이름 표시용, 공백 없이). */
  String exprText(List<Tok> list, int from, int to) {
    StringBuilder b = new StringBuilder();
    for (int i = from; i < to && b.length() < MAX_NAME; i++) {
      Tok t = list.get(i);
      if (t.type() == Type.NAME || t.type() == Type.PUNCT || t.type() == Type.NUMBER) b.append(t.text());
    }
    return b.length() > MAX_NAME ? b.substring(0, MAX_NAME) : b.toString();
  }
}
