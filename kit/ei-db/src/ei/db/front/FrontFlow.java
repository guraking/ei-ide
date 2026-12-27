package ei.db.front;

import ei.db.front.FrontDoc.Attr;
import ei.db.front.FrontDoc.Def;
import ei.db.front.FrontDoc.Import;
import ei.db.front.FrontDoc.Kind;
import ei.db.front.FrontDoc.Param;
import ei.db.front.FrontDoc.Tag;
import ei.db.front.FrontDoc.Tok;
import ei.db.front.FrontDoc.Type;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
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
 * 화면의 버튼 · 함수에서 시작해 부르는 함수들을 따라가며(다른 파일 · composable · 스토어 · 공통 호출 함수 포함) API 호출과 그 주소를 모은다.
 * 주소는 상수 · 템플릿 문자열 · 객체 프로퍼티 · 주소를 만드는 함수를 풀어 읽고, 풀 수 없는 자리는 모르는 값으로 남긴다(UrlMatch 가 뒤에서부터 맞춘다).
 * 프레임워크 이름이나 프로젝트 이름에 기대지 않는다: 이름을 정의로 따라가고, 주소처럼 생긴 파라미터를 받는 호출을 API 호출로 본다.
 * IntelliJ 클래스를 쓰지 않는다. 한 스레드에서 쓴다.
 */
public final class FrontFlow {
  /** 화면 파일들. 경로는 빗금 구분이다. */
  public interface Files {
    /** 파일 글. 없으면 null. */
    String text(String path);
    /** 모든 화면 파일 경로. */
    Collection<String> all();
    /** 이 낱말(이름)이 든 파일들. */
    Collection<String> withWord(String word);
    /** 화면 파일의 import 경로를 tsconfig · jsconfig 의 별칭으로 푼 후보 경로들(확장자 없음). */
    List<String> aliases(String from, String spec);
    /** 화면 소스로 읽지 않는 것(그림 · 묶은 파일)까지, path 나 「path.확장자」 가 디스크에 있는가. */
    default boolean exists(String path) { return false; }
    /** 화면 파일이 아닌 CSS · SCSS 와 다국어 메시지 파일: 경로 → 글. */
    default Map<String, String> extras() { return Map.of(); }
    /** 프로젝트에 소스가 있는 npm 패키지: 이름 → 소스 폴더. */
    default Map<String, String> packages() { return Map.of(); }
    /** 화면 소스로 읽지 않는 스크립트(.min.js · 아주 큰 파일)의 글. name 은 폴더를 뗀 파일 이름이고, 프로젝트에 없으면 null. */
    default @org.jetbrains.annotations.Nullable String script(String name) { return null; }
    /** 취소됐으면 예외를 던진다. */
    void check();
  }

  /** 거쳐 간 자리 하나: 파일 · 위치 · 이름(함수 이름, 태그 등). */
  public record Site(String path, int offset, String name) {}

  /**
   * API 호출 하나. urls 는 읽은 주소들(조건에 따라 여럿), http 는 방식(모르면 빈 글), trail 은 시작한 곳부터 호출한 곳까지.
   * sure 는 axios · fetch 처럼 틀림없는 호출이고, 아니면 주소처럼 생긴 문자열을 받는 함수라 컨트롤러와 맞을 때만 쓴다.
   */
  public record Call(List<String> urls, String http, List<Site> trail, boolean sure) {}

  /** 찾은 것. name 은 시작한 곳의 이름, whole 은 파일 전체를 본 것, cut 은 너무 많아 일부만 본 것. */
  public record Found(String name, boolean whole, List<Call> calls, boolean cut) {}

  /** 서버를 부르는 이름인데 주소까지 못 따라간 것. path 는 그 이름이 있는 화면 쪽 파일(import 한 파일, 못 찾았으면 쓴 파일). */
  public record Lost(String name, String path) {}

  /** 화면 하나가 쓰는 API 모두와, 못 따라간 것들. */
  public record Reach(Found found, List<Lost> lost) {}

  /** 주소 식이 있는 자리(거꾸로 찾기용). */
  public record UrlSite(int offset, List<String> urls) {}

  private static final int MAX_DEPTH = 14;
  private static final int MAX_CALLS = 300;
  private static final int MAX_STEPS = 200_000;
  private static final int MAX_VALUES = 6;
  private static final int MAX_EVAL = 40;
  private static final int MAX_PARENTS = 5;
  private static final int MAX_GLOBALS = 2;
  private static final int MAX_VOTES = 60;
  /** 글자에서 함수 이름을 찾는 다른 파일 수(스토어 액션 · 전역 함수). */
  private static final int MAX_WORD_FILES = 200;
  /** 화면 하나에서 따라 들어가는 자식 컴포넌트의 깊이와 수. */
  private static final int MAX_CHILD_DEPTH = 3;
  private static final int MAX_CHILDREN = 25;
  /** import 없이 쓴 이름을 다른 파일에서 찾아보는 수. */
  private static final int MAX_FREE_NAMES = 40;
  /** 통째로 넘긴 API 객체에서 보는 함수 · 주소 수. */
  private static final int MAX_MEMBERS = 12;
  private static final Pattern API_NAME = Pattern.compile("^api[A-Z]|[a-z\\d]Apis?$|[a-z\\d]Service$");
  /** 서버를 부를 수 있는 글: 문자열(주소)이나 호출 도구의 이름. */
  private static final Pattern CALLISH = Pattern.compile("(?i)['\"`]|await|request|http|axios|fetch|ajax|api|service|client|post|send|submit|url");
  private static final Pattern API_PATH = Pattern.compile("(?i)(?:^|/)(?:apis?|services?)(?:/|$)|api\\.\\w+$");
  /** 저절로 import 되는 Vue · 브라우저 이름. 프로젝트의 API 가 아니다. */
  private static final Pattern BUILT_IN = Pattern.compile("(?:define|with|is|on|set|clear|to|watch|trigger|shallow|mark|parse|encode|decode)[A-Z]\\w*|next[A-Z]\\w*|(?:local|session)Storage|useRoute|useRouter|useSlots|useAttrs|useI18n|getCurrentInstance");

  private static final List<String> RESOLVE_EXTS = List.of("", ".ts", ".js", ".vue", ".tsx", ".jsx", ".mjs", "/index.ts", "/index.js", "/index.vue", "/index.tsx", "/index.jsx");
  private static final Set<String> GLOBAL_EXTS = Set.of("js", "jsp", "jspf", "html", "htm");
  private static final Set<String> SELF = Set.of("this", "vm", "self", "that", "_this", "_self", "proxy", "window", "globalThis");

  /** 메서드 이름 → HTTP 방식. */
  private static final Map<String, String> VERBS = Map.ofEntries(
      Map.entry("get", "GET"), Map.entry("post", "POST"), Map.entry("put", "PUT"), Map.entry("delete", "DELETE"), Map.entry("patch", "PATCH"),
      Map.entry("del", "DELETE"), Map.entry("getjson", "GET"), Map.entry("postform", "POST"), Map.entry("putform", "PUT"), Map.entry("patchform", "PATCH"));
  private static final Set<String> HTTP_NAMES = Set.of("GET", "POST", "PUT", "DELETE", "PATCH", "HEAD", "OPTIONS");
  /** 이름만으로 서버를 부르는 것이 틀림없는 함수(소문자). */
  private static final Set<String> SURE = Set.of("fetch", "ajax", "axios", "$fetch", "usefetch", "ajaxsubmit", "getjson", "request", "sendbeacon", "eventsource");
  /** 화면 이동. 서버 API 가 아니다. */
  private static final Set<String> MOVES = Set.of("push", "replace", "resolve", "navigate", "navigateto", "redirect", "back", "go");
  private static final Pattern MOVER = Pattern.compile("(?i).*(?:router|history|navigation|navigate)$");
  /** 주소 문자열을 받지만 서버를 부르지 않는 함수. */
  private static final Set<String> NOT_CALLS = Set.of("require", "import", "log", "warn", "error", "info", "debug", "t", "$t", "indexof", "includes",
      "startswith", "endswith", "split", "test", "match", "replace", "replaceall", "definestore", "createasyncthunk", "createaction", "createslice", "provide", "inject", "describe", "it", "expect", "mock", "param", "concat", "join", "message", "alert", "confirm");
  private static final List<String> URL_KEYS = List.of("url", "uri", "requesturl", "path", "action", "ajaxurl", "dataurl", "readurl", "sourceurl");
  private static final Set<String> METHOD_KEYS = Set.of("method", "type", "mtype", "httpmethod");
  private static final String BASE_URL = "baseURL";
  private static final Set<String> LOCATION = Set.of("href", "action", "location");
  private static final Set<String> BINDERS = Set.of("on", "click", "bind", "addEventListener", "submit", "change", "live", "delegate", "one", "keyup", "keydown", "keypress", "blur", "dblclick");
  private static final Set<String> EMITS = Set.of("emit", "$emit");
  private static final Set<String> SPREADS = Set.of("mapActions", "mapMutations");
  /** 서버로 가는 경로를 값으로 가지는 어트리뷰트. */
  private static final Set<String> URL_ATTRS = Set.of("action", "href", "formaction", ":action", "v-bind:action", "th:action", "th:href", ":href");

  private final Files files;
  /** 첫 문자열 파라미터를 언제나 API 주소로 볼 함수 이름들(설정). */
  private final Set<String> callNames;
  private final Map<String, FrontDoc> docs = new HashMap<>();
  /** 몇 파일만 다른 소스를 읽는 것. 글이 같은 파일은 거기서 읽은 것을 쓴다. 없으면 null. */
  private final FrontFlow base;
  private final Map<String, String> resolved = new HashMap<>();
  private final Map<String, Map<String, Integer>> votes = new HashMap<>();
  private Map<String, List<String>> byName;

  private int steps;
  private boolean cut;
  private final Set<Object> active = new HashSet<>();

  public FrontFlow(Files files, Collection<String> callNames) { this(files, callNames, null); }

  FrontFlow(Files files, Collection<String> callNames, FrontFlow base) {
    this.files = files;
    this.callNames = new HashSet<>(callNames);
    this.base = base;
  }

  /** 파일을 읽은 것. 없으면 null. */
  public FrontDoc doc(String path) {
    if (docs.containsKey(path)) return docs.get(path);
    files.check();
    String text = files.text(path);
    FrontDoc d = text == null ? null : base != null && text.equals(base.files.text(path)) ? base.doc(path) : FrontDoc.of(path, text);
    docs.put(path, d);
    return d;
  }

  // ---------------------------------------------------------------- 스코프

  /** 파라미터로 받은 식: 부른 쪽 스코프의 토큰 범위. */
  record Arg(Scope scope, int from, int to) {}

  /** 식을 읽는 자리: 파일, 그 자리의 토큰들, 파라미터 값. code 는 토큰을 가진 문서(어트리뷰트 식이면 짧은 문서), doc 은 이름을 찾을 파일. */
  record Scope(FrontDoc doc, FrontDoc code, Map<String, Arg> args) {
    Scope(FrontDoc doc) { this(doc, doc, Map.of()); }
    Tok tok(int i) { return code.tok(i); }
  }

  /** 이름이 가리키는 것. def 가 null 이면 파일 전체(import * as). */
  record Target(FrontDoc doc, Def def, Map<String, Arg> args) {
    Scope scope() { return new Scope(doc, doc, args); }
  }

  // ---------------------------------------------------------------- 시작

  /** offset(편집기 글자 위치)이 가리키는 버튼 · 함수에서 부르는 API 들. 그런 것이 없으면 파일 전체에서 부르는 것들. 파일을 못 읽으면 null. */
  public Found from(String path, int offset) {
    FrontDoc d = doc(path);
    if (d == null) return null;
    offset = Math.min(offset, d.text.length());
    // 줄 앞 빈칸이면 그 줄의 첫 글자에서.
    if (d.text.substring(d.text.lastIndexOf('\n', offset - 1) + 1, offset).isBlank()) {
      while (offset < d.text.length() && (d.text.charAt(offset) == ' ' || d.text.charAt(offset) == '\t')) offset++;
    }
    steps = 0;
    cut = false;
    List<Call> out = new ArrayList<>();
    if (d.page && !d.inScript(offset)) {
      String name = markup(d, offset, out);
      if (name != null) return found(name, false, out);
    }
    else {
      int at = d.tokAt(offset);
      if (!d.page) {
        // JSX: 글자 위치를 담은 가장 안쪽 요소의 핸들러가 그 컴포넌트 함수보다 먼저다.
        String name = markup(d, offset, out);
        if (name != null) return found(name, false, out);
      }
      int[] here = at < 0 ? null : callAt(d, at);
      if (here != null) {
        // 다른 함수를 부르는 자리의 이름 위: 그 호출만 본다(파라미터로 넘긴 주소까지 읽는다).
        scan(new Scope(d), here[0], here[1], null, List.of(), out, 0);
        if (!out.isEmpty()) return found(d.tok(at).text(), false, out);
      }
      Def named = at < 0 ? null : functionAt(d, at);
      if (named != null) {
        follow(new Target(d, named, Map.of()), named.name, List.of(), out, 0);
        return found(named.name, false, out);
      }
    }
    return found(d.path.substring(d.path.lastIndexOf('/') + 1), true, whole(d, out));
  }

  /** 파일 전체에서 부르는 API 들. 파일을 못 읽으면 null. */
  public Found whole(String path) {
    FrontDoc d = doc(path);
    if (d == null) return null;
    steps = 0;
    cut = false;
    return found(d.path.substring(d.path.lastIndexOf('/') + 1), true, whole(d, new ArrayList<>()));
  }

  /**
   * 화면 하나가 서버에서 쓰는 것 모두: {@link #whole} 에 더해, 템플릿의 프로퍼티 · 설정 객체로 넘긴 API 함수, 주소만 담은 상수, import 없이 쓴 함수,
   * 자식 컴포넌트가 부르는 것까지. 파일을 못 읽으면 null.
   */
  public Reach reach(String path) {
    FrontDoc d = doc(path);
    if (d == null) return null;
    cut = false;
    List<Call> out = new ArrayList<>();
    Map<String, Lost> lost = new LinkedHashMap<>();
    Set<String> pages = new LinkedHashSet<>();
    reach(d, List.of(), out, lost, pages, 0);
    // 자식이 알린 이벤트를 받는 다른 화면의 호출은 이 화면의 것이 아니다.
    out.removeIf(c -> {
      for (Site s : c.trail()) if (pages.size() > 1 && FrontDoc.extension(s.path()).equals("vue") && !pages.contains(s.path())) return true;
      return false;
    });
    return new Reach(found(d.path.substring(d.path.lastIndexOf('/') + 1), true, out), List.copyOf(lost.values()));
  }

  /** 이름을 찾아보는 수. */
  private static final int MAX_USED_NAMES = 12;
  private static final int MAX_PARTS = 8;

  /**
   * path 를 쓰는 화면 쪽 파일들: import 하거나(index 파일로 다시 내보낸 것도), 태그로 쓰거나, import 없이 그 함수를 부르는 파일.
   * path 와 같은 폴더 이름을 가진 것부터. 다시 내보내기만 하는 파일과 화면을 import() 로 여는 라우터는 뺀다. limit 보다 많으면 공통 파일이라 빈 목록.
   */
  public List<String> users(String path, int limit) {
    FrontDoc d = doc(path);
    if (d == null) return List.of();
    String base = path.substring(path.lastIndexOf('/') + 1).replaceFirst("\\.[^.]*$", "");
    String folder = path.substring(0, Math.max(0, path.lastIndexOf('/')));
    if (base.equalsIgnoreCase("index")) base = folder.substring(folder.lastIndexOf('/') + 1);
    Set<String> names = new LinkedHashSet<>();
    if (!d.page) for (Def x : d.defs) if (x.key == null && x.name.length() >= MIN_NAME && names.size() < MAX_USED_NAMES && visible(d, -1, x.name) == x && (d.exportNames.containsValue(x.name) || EXPORTS.matcher(line(d.text, d.tok(x.nameTok).from())).find())) names.add(x.name);
    Map<String, Set<String>> indexes = new LinkedHashMap<>();
    Set<String> words = new LinkedHashSet<>(names);
    words.add(base);
    if (d.page) words.add(kebab(base));
    Set<String> near = new LinkedHashSet<>();
    for (String w : words) near.addAll(files.withWord(w));
    near.remove(path);
    for (String p : near) {
      FrontDoc x = doc(p);
      if (x == null) continue;
      for (Map.Entry<String, Import> e : x.reexports.entrySet()) if (path.equals(path(p, e.getValue().spec()))) indexes.computeIfAbsent(p, k -> new LinkedHashSet<>()).add(e.getKey());
      for (String spec : x.exportAll) if (path.equals(path(p, spec))) indexes.computeIfAbsent(p, k -> new LinkedHashSet<>()).addAll(names);
      // import order from './order'; export default { order }
      for (Map.Entry<String, Import> e : x.imports.entrySet()) {
        if (p.matches(".*/index\\.[mc]?[jt]s") && path.equals(path(p, e.getValue().spec()))) indexes.computeIfAbsent(p, k -> new LinkedHashSet<>()).add(e.getKey());
      }
    }
    for (Set<String> again : List.copyOf(indexes.values())) for (String n : again) near.addAll(files.withWord(n));
    near.remove(path);
    List<String> out = new ArrayList<>();
    for (String p : near) {
      files.check();
      if (!indexes.containsKey(p) && uses(p, path, names, indexes) && !out.contains(p)) out.add(p);
      if (out.size() > limit) return List.of();
    }
    out.sort(Comparator.comparingInt((String p) -> -common(p, path)));
    return out;
  }

  private boolean uses(String user, String path, Set<String> names, Map<String, Set<String>> indexes) {
    FrontDoc d = doc(user);
    if (d == null) return false;
    for (Import in : d.imports.values()) if (path.equals(path(user, in.spec()))) return true;
    for (Map.Entry<String, Import> e : d.imports.entrySet()) {
      Set<String> given = indexes.get(String.valueOf(path(user, e.getValue().spec())));
      if (given == null) continue;
      if (given.contains(e.getValue().name())) return true;
      // import api from '@/api' 로 받아 api.order.list( 로 쓴다.
      for (String n : given) if (Pattern.compile("(?<![\\w$])" + Pattern.quote(e.getKey()) + "\\s*\\??\\.\\s*" + Pattern.quote(n) + "(?![\\w$])").matcher(d.text).find()) return true;
    }
    if (path.endsWith(".vue")) {
      Set<String> tried = new HashSet<>();
      for (Tag t : d.tags) {
        if (!tried.add(t.name()) || !t.name().contains("-") && (t.name().isEmpty() || !Character.isUpperCase(t.name().charAt(0)))) continue;
        FrontDoc c = component(d, t.name());
        if (c != null && c.path.equals(path)) return true;
      }
      return false;
    }
    // import 없이 쓴 함수(저절로 import).
    for (int i = 0; i < d.toks.size(); i++) {
      Tok t = d.tok(i);
      if (!t.name() || !names.contains(t.text()) || d.imports.containsKey(t.text()) || d.tok(i - 1).is(".") || !d.tok(i + 1).is("(") || visible(d, i, t.text()) != null) continue;
      Target to = named(d, t.text(), List.of(t.text()));
      if (to != null && to.doc.path.equals(path)) return true;
    }
    return false;
  }

  /** 화면이 태그 · import 로 쓰는, 같은 업무 폴더의 파일들(손자까지). 서버를 부르지 않는 표 · 검색 조건 · composable 도. */
  public List<String> parts(String path) {
    Set<String> out = new LinkedHashSet<>();
    String home = path.substring(0, Math.max(0, path.lastIndexOf('/') + 1));
    List<String> todo = List.of(path);
    for (int depth = 0; depth < 2; depth++) {
      List<String> next = new ArrayList<>();
      for (String p : todo) {
        FrontDoc d = doc(p);
        if (d == null) continue;
        Set<String> found = new LinkedHashSet<>();
        for (Tag t : d.tags) {
          if (!t.name().contains("-") && (t.name().isEmpty() || !Character.isUpperCase(t.name().charAt(0)))) continue;
          FrontDoc c = component(d, t.name());
          if (c != null) found.add(c.path);
        }
        for (Import in : d.imports.values()) {
          String to = path(p, in.spec());
          if (to != null) found.add(to);
        }
        for (String f : found) if (f.startsWith(home) && !f.equals(path) && out.size() < MAX_PARTS && out.add(f)) next.add(f);
      }
      todo = next;
    }
    return List.copyOf(out);
  }

  /** path 와 그 조각들이 쓰는, 다른 폴더의 컴포넌트와 import 한 파일들. 많이 쓰는 것부터 limit 개. */
  public List<String> commons(String path, int limit) {
    List<String> from = new ArrayList<>(List.of(path));
    from.addAll(parts(path));
    Map<String, Integer> found = new LinkedHashMap<>();
    for (String p : from) {
      FrontDoc d = doc(p);
      if (d == null) continue;
      for (Tag t : d.tags) {
        if (!t.name().contains("-") && (t.name().isEmpty() || !Character.isUpperCase(t.name().charAt(0)))) continue;
        FrontDoc c = component(d, t.name());
        if (c != null && !from.contains(c.path)) found.merge(c.path, 1, Integer::sum);
      }
      for (Map.Entry<String, Import> e : d.imports.entrySet()) {
        Target t = lookup(new Scope(d), -1, e.getKey());
        String to = t == null ? path(p, e.getValue().spec()) : t.doc.path;
        if (to != null && !from.contains(to)) found.merge(to, 1, Integer::sum);
      }
    }
    List<String> out = new ArrayList<>(found.keySet());
    out.sort(Comparator.comparingInt(p -> -found.get(p)));
    return List.copyOf(out.subList(0, Math.min(out.size(), limit)));
  }

  /** 거슬러 올라가는 단계 수(API ← 스토어 ← composable ← 자식 화면 ← 화면)와 화면 수. */
  private static final int MAX_UP = 5;
  private static final int MAX_SCREENS = 3;
  private static final Pattern TYPES = Pattern.compile("(?m)^\\s*export\\s+(?:declare\\s+)?(?:interface|type)\\s+\\w");

  /** path 에서 거슬러 올라가 만나는, 스토어 · composable 과 화면들. 그 화면의 표 · 검색 조건 파일들도 뒤에 더한다. limit 보다 많은 곳에서 쓰는 공통 파일에서는 멈춘다. */
  public List<String> screens(String path, int limit) {
    Set<String> out = new LinkedHashSet<>();
    List<String> pages = new ArrayList<>();
    Set<String> parts = new LinkedHashSet<>();
    List<String> now = List.of(path);
    for (int step = 0; step < MAX_UP && !now.isEmpty(); step++) {
      List<String> next = new ArrayList<>();
      for (String p : now) {
        for (String u : users(p, limit)) {
          if (u.equals(path) || out.contains(u) || pages.size() >= MAX_SCREENS) continue;
          out.add(u);
          next.add(u);
          if (!doc(u).page) continue;
          pages.add(u);
          parts.addAll(parts(u));
        }
      }
      now = next;
    }
    out.addAll(parts);
    out.remove(path);
    return List.copyOf(out);
  }

  /** path 가 import 하는, 이 업무의 타입(interface · type) 파일들. 여러 업무가 쓰는 공통 타입은 뺀다. */
  public List<String> types(String path, int limit) {
    FrontDoc d = doc(path);
    if (d == null) return List.of();
    Set<String> out = new LinkedHashSet<>();
    for (Import in : d.imports.values()) {
      String to = path(path, in.spec());
      FrontDoc t = to == null ? null : doc(to);
      if (t != null && TYPES.matcher(t.text).find() && !users(to, limit).isEmpty()) out.add(to);
    }
    return List.copyOf(out);
  }

  private static final Pattern LAZY = Pattern.compile("(?s)\\b(?:import|require)\\s*\\(\\s*(?:/\\*.*?\\*/\\s*)?\\[?\\s*['\"]([^'\"]+)['\"]");

  /** 화면 파일을 주소에 등록한 라우터 파일들. */
  public List<String> routes(String path) {
    FrontDoc d = doc(path);
    if (d == null || !d.page) return List.of();
    String base = path.substring(path.lastIndexOf('/') + 1).replaceFirst("\\.[^.]*$", "");
    if (base.equalsIgnoreCase("index")) base = path.replaceFirst("/[^/]*$", "").replaceFirst("^.*/", "");
    List<String> out = new ArrayList<>();
    for (String p : files.withWord(base)) {
      files.check();
      FrontDoc x = doc(p);
      if (x == null || x.page) continue;
      boolean here = false;
      for (Matcher m = LAZY.matcher(x.text); !here && m.find(); ) here = path.equals(path(p, m.group(1)));
      if (!here && x.text.contains("path:")) for (Import in : x.imports.values()) here |= path.equals(path(p, in.spec()));
      if (here) out.add(p);
    }
    return out;
  }

  /** 앞에서부터 같은 폴더 수. */
  static int common(String a, String b) {
    String[] x = a.split("/");
    String[] y = b.split("/");
    int n = 0;
    while (n < Math.min(x.length, y.length) && x[n].equals(y[n])) n++;
    return n;
  }

  /** OrderList → order-list */
  private static String kebab(String name) { return name.replaceAll("(?<=[a-z0-9])(?=[A-Z])", "-").toLowerCase(Locale.ROOT); }

  private void reach(FrontDoc d, List<Site> trail, List<Call> out, Map<String, Lost> lost, Set<String> pages, int depth) {
    if (pages.size() >= MAX_CHILDREN || !pages.add(d.path)) return;
    steps = 0;
    List<Call> mine = whole(d, new ArrayList<>());
    int[] free = {0};
    Set<String> seen = new HashSet<>();
    Scope s = new Scope(d);
    for (int i = 0; i < d.toks.size(); i++) {
      if (d.tok(i).name("import") && !d.tok(i + 1).is("(")) {
        while (i + 1 < d.toks.size() && d.tok(i).type() != Type.STRING && !d.tok(i).is(";")) i++;
        continue;
      }
      used(s, i, seen, free, mine, lost);
    }
    if (d.page) {
      for (Tag t : d.tags) {
        for (Attr a : t.attrs()) {
          if (a.from() <= 0 || !a.name().startsWith(":") && !a.name().startsWith("v-")) continue;
          FrontDoc code = d.snippet(a);
          Scope in = new Scope(d, code, Map.of());
          for (int i = 0; i < code.toks.size(); i++) used(in, i, seen, free, mine, lost);
        }
      }
    }
    for (Call c : mine) {
      List<Site> all = new ArrayList<>(trail);
      all.addAll(c.trail());
      out.add(new Call(c.urls(), c.http(), all, c.sure()));
    }
    if (depth >= MAX_CHILD_DEPTH) return;
    Map<FrontDoc, Site> children = new LinkedHashMap<>();
    for (Tag t : d.tags) {
      if (!t.name().contains("-") && (t.name().isEmpty() || !Character.isUpperCase(t.name().charAt(0)))) continue;
      FrontDoc child = component(d, t.name());
      if (child != null) children.putIfAbsent(child, new Site(d.path, t.from(), "<" + t.name() + ">"));
    }
    for (Map.Entry<String, Import> e : d.imports.entrySet()) {
      String p = path(d.path, e.getValue().spec());
      if (p != null && p.endsWith(".vue") && doc(p) != null) children.putIfAbsent(doc(p), new Site(d.path, 0, e.getKey()));
    }
    for (Map.Entry<FrontDoc, Site> e : children.entrySet()) {
      List<Site> next = new ArrayList<>(trail);
      next.add(e.getValue());
      reach(e.getKey(), next, out, lost, pages, depth + 1);
    }
  }

  /** 토큰 i 에서 시작하는 이름이 다른 파일에서 온 것이면, 부르지 않고 넘기기만 했어도 그 안의 서버 호출 · 주소를 out 에 더한다. */
  private void used(Scope s, int i, Set<String> seen, int[] free, List<Call> out, Map<String, Lost> lost) {
    FrontDoc c = s.code;
    Tok t = c.tok(i);
    // 객체의 키(api: …)는 쓰는 이름이 아니다. 조건식의 : 앞은 값이다.
    if (!t.name() || c.tok(i - 1).is(".") || c.tok(i - 1).is("?.") || FrontDoc.KEYWORDS.contains(t.text())
        || c.tok(i + 1).is(":") && (c.tok(i - 1).is("{") || c.tok(i - 1).is(","))) return;
    List<String> chain = new ArrayList<>(List.of(t.text()));
    for (int k = i; (c.tok(k + 1).is(".") || c.tok(k + 1).is("?.")) && c.tok(k + 2).name(); k += 2) chain.add(c.tok(k + 2).text());
    Import in = s.doc.imports.get(chain.get(0));
    int pos = c == s.doc ? i : -1;
    Def own = visible(s.doc, pos, chain.get(0));
    if (c != s.doc && visible(c, i, chain.get(0)) != null || shadowed(s.doc, pos, chain.get(0), own)) return;
    if (own != null && (own.key == null || own.key.isEmpty() || own.nameTok == i && c == s.doc)) return;
    if (own == null && in == null && s.doc.page && own(s.doc, chain.get(0)) != null) return;
    if (!seen.add(String.join(".", chain))) return;
    // api.search.then(…) 처럼 뒤에 붙은 것은 API 의 이름이 아니다. 가장 길게 풀리는 데까지 본다.
    Target target = null;
    int used = chain.size();
    for (; used > 0 && (target == null || target.def == null); used--) target = resolve(s, i, chain.subList(0, used), 0);
    used++;
    String name = chain.get(Math.min(used, chain.size()) - 1);
    if (target != null && target.def != null && target.def.key != null && !target.def.key.isEmpty()) {
      name = target.def.key;
      target = null;
    }
    if (target == null || target.def == null) {
      if (in == null && own == null && (UrlMatch.words(name).size() < 2 || BUILT_IN.matcher(name).matches() || ++free[0] > MAX_FREE_NAMES)) return;
      if (in != null && chain.size() == 1 && in.name().equals(FrontDoc.ALL)) return;
      if (in != null || own != null) name = own != null ? own.key : chain.size() > 1 ? chain.get(1) : name;
      target = named(s.doc, name, chain);
    }
    int before = out.size();
    if (target != null && target.def != null) {
      if (target.doc == s.doc || target.doc.ext.equals("vue")) return;
      within(target, name, out);
    }
    if (out.size() > before) return;
    String file = target != null ? target.doc.path : in == null ? null : path(s.doc.path, in.spec());
    if (file != null && file.endsWith(".vue")) return;
    // import request from "@/api/request" 같은 공통 모듈은 못 따라간 API 가 아니다.
    boolean module = in != null && chain.size() == 1 && in.name().equals(FrontDoc.DEFAULT_NAME);
    boolean api = API_NAME.matcher(name).find() || !module && in != null && (API_PATH.matcher(in.spec()).find() || file != null && API_PATH.matcher(file.replaceFirst("\\.\\w+$", "")).find());
    if (api && !name.startsWith("use") && !plain(target, name, file)) lost.putIfAbsent(name, new Lost(name, file == null ? s.doc.path : file));
  }

  /** API 파일에 있어도 서버를 부르지 않는 것: 타입과, 받은 값만으로 계산하는 함수. */
  private boolean plain(Target t, String name, String file) {
    FrontDoc d = file == null ? null : doc(file);
    if (d != null && Pattern.compile("\\b(?:interface|type|enum)\\s+" + Pattern.quote(name) + "\\b").matcher(d.text).find()) return true;
    return t != null && t.def != null && t.def.function && t.def.to > t.def.nameTok
           && !CALLISH.matcher(t.doc.text.substring(t.doc.tok(t.def.nameTok).to(), t.doc.tok(t.def.to - 1).to())).find();
  }

  /** 이름이 가리키는 것 안의 서버 호출: 함수면 그 안, 값이면 주소 글 · { url, method } · 그런 것을 담은 객체. */
  private void within(Target t, String name, List<Call> out) {
    if (t.def.kind == Kind.CLASS) return;
    List<Call> found = new ArrayList<>();
    follow(t, name, List.of(), found, 1);
    if (!t.def.function && !reached(found, 0)) {
      List<Site> trail = List.of(new Site(t.doc.path, t.doc.tok(t.def.nameTok).from(), name));
      int[] left = {MAX_MEMBERS};
      addresses(t.scope(), t.def.from, t.def.to, name, trail, found, left);
      // 여러 API 를 담은 객체를 통째로 넘긴 것.
      for (Def x : t.doc.defs) {
        if (x == t.def || !x.function || x.nameTok < t.def.from || x.nameTok >= t.def.to || --left[0] < 0) continue;
        follow(new Target(t.doc, x, t.args), x.name, trail, found, 2);
      }
    }
    out.addAll(found);
  }

  private void addresses(Scope s, int from, int to, String name, List<Site> trail, List<Call> out, int[] left) {
    if (from >= to || left[0] <= 0) return;
    FrontDoc c = s.code;
    if (c.tok(from).is("{") && c.pair[from] == to - 1) {
      int[] object = {from, to};
      for (String key : URL_KEYS) {
        int[] v = property(c, from, to, key);
        List<String> urls = v == null ? List.of() : urlLike(eval(s, v[0], v[1], 0));
        if (urls.isEmpty()) continue;
        String m = method(s, object);
        left[0]--;
        out.add(new Call(urls, m == null ? "" : m, trail, m != null || API_NAME.matcher(name).find()));
        return;
      }
      for (int[] r : c.split(from + 1, to - 1, ",")) {
        if (!c.tok(r[0] + 1).is(":")) continue;
        List<Site> next = new ArrayList<>(trail);
        next.add(new Site(s.doc.path, c.tok(r[0]).from(), c.tok(r[0]).text()));
        addresses(s, r[0] + 2, r[1], c.tok(r[0]).text(), next, out, left);
      }
      return;
    }
    List<String> urls = urlLike(eval(s, from, to, 0));
    if (urls.isEmpty()) return;
    left[0]--;
    out.add(new Call(urls, "", trail, API_NAME.matcher(name).find()));
  }

  /** import 로 못 찾은 이름(저절로 import · 폴더째 모은 index)의 정의: 화면 쪽 스크립트에서 그 이름을 내보내는 파일. 여럿이면 앞 마디가 경로에 있거나 가장 가까운 하나. */
  private Target named(FrontDoc from, String name, List<String> chain) {
    if (name.length() < MIN_NAME) return null;
    List<Target> found = new ArrayList<>();
    int looked = 0;
    for (String p : files.withWord(name)) {
      String ext = FrontDoc.extension(p);
      if (p.equals(from.path) || !SCRIPT_EXTS.contains(ext) || !defines(files.text(p), name)) continue;
      if (++looked > MAX_PARENTS * 2) break;
      FrontDoc d = doc(p);
      if (d == null) continue;
      Target t = exported(d, name, new HashSet<>());
      if ((t == null || t.def == null) && API_PATH.matcher(p).find()) t = own(d, name);
      if (t != null && t.def != null && (d.exportNames.containsKey(name) || EXPORTS.matcher(files.text(p)).find())) found.add(t);
    }
    if (found.size() > 1 && chain.size() > 1) {
      List<Target> same = new ArrayList<>();
      for (Target t : found) if (flat(t.doc.path).contains(flat(chain.get(chain.size() - 2)))) same.add(t);
      if (!same.isEmpty()) found = same;
    }
    Target best = null;
    int most = -1;
    boolean tie = false;
    for (Target t : found) {
      int n = 0;
      while (n < t.doc.path.length() && n < from.path.length() && t.doc.path.charAt(n) == from.path.charAt(n)) n++;
      n = t.doc.path.substring(0, n).lastIndexOf('/');
      tie = n == most || n < most && tie;
      if (n <= most) continue;
      most = n;
      best = t;
    }
    return tie ? null : best;
  }

  private static final Pattern BEFORE_NAME = Pattern.compile("\\s*(?:async\\s+)?|.*(?:\\b(?:const|let|var|function\\s*\\*?)\\s+|\\bexports\\.)");

  /** text 에 name 의 정의로 보이는 자리(const name = · function name( · exports.name = · 줄 맨 앞의 name: · name()가 있는가. */
  public static boolean defines(String text, String name) {
    for (int at = text.indexOf(name); at >= 0; at = text.indexOf(name, at + name.length())) {
      int end = at + name.length();
      if (at > 0 && Character.isJavaIdentifierPart(text.charAt(at - 1)) || end < text.length() && Character.isJavaIdentifierPart(text.charAt(end))) continue;
      while (end < text.length() && Character.isWhitespace(text.charAt(end))) end++;
      if (end == text.length() || "=:(<".indexOf(text.charAt(end)) < 0) continue;
      if (BEFORE_NAME.matcher(text.substring(text.lastIndexOf('\n', at) + 1, at)).matches()) return true;
    }
    return false;
  }

  private static final int MIN_NAME = 4;
  private static final Set<String> SCRIPT_EXTS = Set.of("js", "ts", "mjs", "cjs", "jsx", "tsx");
  private static final Pattern EXPORTS = Pattern.compile("\\bexports?\\b");

  private Found found(String name, boolean whole, List<Call> calls) { return new Found(name, whole, distinct(calls), cut); }

  /** 글자가 이 파일이나 import 한 함수를 부르는 이름 위면 그 호출 식의 토큰 범위, 아니면 null. */
  private int[] callAt(FrontDoc d, int at) {
    int open = d.tok(at + 1).is("(") ? at + 1 : -1;
    if (!d.tok(at).name() || open < 0 || d.pair[open] < 0 || startsAt(d, at, null) != null) return null;
    int start = calleeStart(d, open, 0);
    List<String> chain = start < 0 ? null : chain(new Scope(d), start, open);
    Target t = chain == null ? null : resolve(new Scope(d), start, chain, 0);
    return t == null || t.def == null || !t.def.function ? null : new int[]{start, d.pair[open] + 1};
  }

  /** 글자가 함수 이름 위면 그 함수(다른 곳에서 부르는 자리도), 아니면 글자를 담은 가장 안쪽 이름 있는 함수. 컴포넌트 · composable 자체면 null. */
  private Def functionAt(FrontDoc d, int at) {
    for (Def x : d.defs) if (x.nameTok == at && callable(x)) return x;
    Def in = null;
    for (Def x : d.defs) {
      if (callable(x) && !x.name.equals(FrontDoc.DEFAULT_NAME) && x.contains(at) && !configFunction(d, x) && (in == null || x.size() < in.size())) in = x;
    }
    if (d.tok(at).name() && !d.tok(at - 1).is(".")) {
      Target t = lookup(new Scope(d), at, d.tok(at).text());
      if (t != null && t.def != null && t.doc == d && t.def.function && !t.def.contains(at)) return t.def;
    }
    if (in != null && component(d, in)) return null;
    return in;
  }

  private static boolean callable(Def d) { return d.function || d.kind == Kind.VARIABLE && d.key == null && d.size() > 1; }

  /** 안에 다른 이름 있는 함수를 담은 컴포넌트 · setup · composable. 이런 것 전체를 버튼 하나로 보지 않는다. */
  private static boolean component(FrontDoc d, Def in) {
    if (in.name.equals("setup") || in.name.equals("data")) return true;
    if (!in.function) return false;
    if (Character.isUpperCase(in.name.charAt(0))) return true;
    if (!in.name.startsWith("use")) return false;
    for (Def x : d.defs) if (x.parent == in && x.function) return true;
    return false;
  }

  /** 파일 전체: 이름 있는 함수마다, 함수 밖의 호출, 마크업의 핸들러. */
  private List<Call> whole(FrontDoc d, List<Call> out) {
    for (Def x : d.defs) {
      if (!x.function || configFunction(d, x) || component(d, x) || x.name.equals(FrontDoc.DEFAULT_NAME)) continue;
      follow(new Target(d, x, Map.of()), x.name, List.of(), out, 0);
    }
    Scope s = new Scope(d);
    scan(s, 0, d.toks.size(), null, List.of(), out, 0);
    for (Def x : d.defs) if (x.function && component(d, x)) scan(s, x.body, x.to, x, List.of(new Site(d.path, d.tok(x.nameTok).from(), x.name)), out, 0);
    for (Tag t : d.tags) {
      for (Attr a : t.attrs()) if (event(a.name())) attr(d, t, a, out);
    }
    return out;
  }

  private static boolean event(String attr) {
    return attr.startsWith("@") || attr.startsWith("v-on:") || attr.matches("on[A-Za-z]\\w*") || attr.startsWith("(") && attr.endsWith(")")
        || attr.startsWith("hx-") && VERBS.containsKey(attr.substring(3));
  }

  /** 마크업의 offset 을 담은 가장 안쪽 요소부터 밖으로, 핸들러 · 전송 주소가 있는 요소를 찾는다. 찾으면 그 이름, 없으면 null. */
  private String markup(FrontDoc d, int offset, List<Call> out) {
    List<Tag> around = new ArrayList<>();
    for (Tag t : d.tags) {
      if (t.from() > offset) break;
      if (offset < t.end()) around.add(t);
    }
    // 여는 태그의 어트리뷰트 위면 그 어트리뷰트만 본다.
    for (int k = around.size() - 1; k >= 0; k--) {
      Tag t = around.get(k);
      for (Attr a : t.attrs()) {
        if (event(a.name()) && offset >= a.from() - a.name().length() - 2 && offset <= a.from() + a.value().length() && a.from() > 0) {
          attr(d, t, a, out);
          return label(d, t, a);
        }
      }
    }
    for (int k = around.size() - 1; k >= 0; k--) {
      Tag t = around.get(k);
      List<Attr> events = new ArrayList<>();
      for (Attr a : t.attrs()) if (event(a.name())) events.add(a);
      for (Attr a : events) attr(d, t, a, out);
      boolean bound = d.page && boundInScript(d, t, out);
      boolean sends = false;
      if (!"router-link".equalsIgnoreCase(t.name())) {
        for (Attr a : t.attrs()) {
          if (URL_ATTRS.contains(a.name().toLowerCase(Locale.ROOT)) && urlAttr(d, t, a, out)) sends = true;
        }
      }
      if (!events.isEmpty() || bound || sends) return events.isEmpty() ? label(d, t, null) : label(d, t, events.get(0));
      // JSX 에서 컴포넌트가 돌려주는 맨 바깥까지 올라가지 않는다: 핸들러가 없으면 함수로 넘어간다.
    }
    return null;
  }

  /** 화면에 보일 시작 이름: 요소 안의 글(버튼 이름)과 핸들러 식. */
  private static String label(FrontDoc d, Tag t, Attr a) {
    String inner = t.end() > t.openEnd() ? visible(d.text.substring(t.openEnd(), Math.min(t.end(), d.text.length()))) : "";
    if (inner.isEmpty()) {
      for (String n : List.of("value", "label", "title", "text")) if (t.attr(n) != null && !t.attr(n).isBlank()) inner = t.attr(n);
    }
    if (inner.isEmpty()) {
      // <app-button><app-label text="저장"/></app-button>
      for (Tag in : d.tags) {
        if (in.from() < t.openEnd() || in.from() >= t.end() || !inner.isEmpty()) continue;
        for (String n : List.of("text", "label", "title", "value")) if (inner.isEmpty() && in.attr(n) != null) inner = in.attr(n).trim();
      }
    }
    if (inner.length() > MAX_LABEL) inner = "";
    String handler = a == null ? "" : a.value().trim();
    if (handler.length() > MAX_LABEL) handler = handler.substring(0, MAX_LABEL) + "…";
    if (inner.isEmpty()) return handler.isEmpty() ? "<" + t.name() + ">" : handler;
    return handler.isEmpty() ? inner : inner + " · " + handler;
  }

  private static final int MAX_LABEL = 40;

  private static final Pattern MUSTACHE_TEXT = Pattern.compile("\\{\\{\\s*[\\w$.]+\\([^{}]*[\"']([^\"'{}]*)[\"']\\s*\\)\\s*}}");

  /** 태그 · {{ }} · 공백을 뺀 글. */
  static String visible(String html) {
    // {{ $t("common.save", "저장") }} 는 기본 문구만.
    Matcher m = MUSTACHE_TEXT.matcher(html);
    return m.replaceAll(x -> Matcher.quoteReplacement(x.group(1))).replaceAll("<[^>]*>", " ").replaceAll("[{}]+", " ").replaceAll("\\s+", " ").trim();
  }

  private void attr(FrontDoc d, Tag t, Attr a, List<Call> out) {
    List<Site> trail = List.of(new Site(d.path, a.from(), label(d, t, a)));
    if (a.name().startsWith("hx-")) {
      add(out, new Call(List.of(a.value()), VERBS.get(a.name().substring(3)), trail, true));
      return;
    }
    FrontDoc code = d.snippet(a);
    Scope s = new Scope(d, code, Map.of());
    // @click="onSave" 처럼 이름만 쓰면 부르는 것이다.
    handler(s, 0, code.toks.size(), trail, out, 0);
  }

  /** 식이 함수를 가리키면 그 함수를, 아니면 식 안의 호출을 따라간다. */
  private void handler(Scope s, int from, int to, List<Site> trail, List<Call> out, int depth) {
    List<String> chain = chain(s, from, to);
    if (chain != null) {
      Target t = resolve(s, from, chain, 0);
      if (t != null && t.def != null) {
        follow(t, chain.get(chain.size() - 1), trail, out, depth + 1);
        return;
      }
      vuex(s, chain, trail, out, depth);
      return;
    }
    int arrow = s.code.arrow(s.tok(from).name("async") ? from + 1 : from, to);
    scan(s, arrow > 0 ? arrow + 1 : from, to, null, trail, out, depth);
  }

  /** form action · 링크: 서버 경로면 호출로. */
  private boolean urlAttr(FrontDoc d, Tag t, Attr a, List<Call> out) {
    List<String> urls;
    if (a.name().startsWith(":") || a.name().startsWith("v-bind") || d.ext.equals("jsx") || d.ext.equals("tsx")) {
      FrontDoc code = d.snippet(a);
      urls = eval(new Scope(d, code, Map.of()), 0, code.toks.size(), 0);
    }
    else {
      String v = a.value().replace("\u0003", "");
      Matcher m = THYMELEAF.matcher(v);
      urls = List.of(m.find() ? m.group(1) : v);
    }
    List<String> ok = urlLike(urls);
    if (ok.isEmpty()) return false;
    boolean form = a.name().toLowerCase(Locale.ROOT).endsWith("action");
    String method = t.attr("method");
    String http = form && method != null ? method.toUpperCase(Locale.ROOT) : "GET";
    // 폼의 방식을 스크립트에서 바꾸거나 _method 로 보내기도 해 폼은 적힌 것만 믿는다.
    out.add(new Call(ok, form && method == null ? "" : http, List.of(new Site(d.path, a.from(), label(d, t, null))), form));
    return true;
  }

  private static final Pattern THYMELEAF = Pattern.compile("^@\\{([^(}]*)");

  /** jQuery · addEventListener 로 id · name · class 에 붙인 핸들러를 따라간다. 하나라도 있으면 true. */
  private boolean boundInScript(FrontDoc d, Tag t, List<Call> out) {
    List<String> marks = new ArrayList<>();
    String id = t.attr("id");
    if (id != null && !id.isBlank()) {
      marks.add("#" + id.trim());
      marks.add(id.trim());
    }
    String name = t.attr("name");
    if (name != null && !name.isBlank()) marks.add("name=" + name.trim());
    String css = t.attr("class");
    if (css != null) for (String c : css.trim().split("\\s+")) if (!c.isEmpty()) marks.add("." + c);
    if (marks.isEmpty()) return false;
    boolean any = false;
    for (FrontDoc js : pageScripts(d)) {
      for (int i = 0; i < js.toks.size(); i++) {
        Tok s = js.tok(i);
        if (s.type() != Type.STRING || !selects(s.text(), marks, js.tok(i - 2))) continue;
        int open = js.outer[i];
        if (open < 0 || !js.tok(open).is("(") || js.pair[open] < 0) continue;
        int[] bind = binder(js, open);
        if (bind == null) continue;
        any = true;
        List<Site> trail = List.of(new Site(d.path, t.from(), label(d, t, null)), new Site(js.path, s.from(), s.text()));
        Scope scope = new Scope(js);
        for (int[] arg : js.split(bind[0] + 1, js.pair[bind[0]], ",")) {
          if (js.tok(arg[0]).type() != Type.STRING) handler(scope, arg[0], arg[1], trail, out, 0);
        }
      }
    }
    return any;
  }

  /** 셀렉터 글이 이 요소를 가리키면 true. 「#btnSave」 가 「#btnSave2」 에 맞지 않게 뒤 글자를 본다. */
  private static boolean selects(String selector, List<String> marks, Tok before) {
    boolean byId = before.name("getElementById");
    for (String m : marks) {
      if (byId) {
        if (m.equals(selector)) return true;
        continue;
      }
      if (!m.startsWith("#") && !m.startsWith(".") && !m.startsWith("name=")) continue;
      String s = selector.replace("\"", "").replace("'", "");
      int at = s.indexOf(m);
      if (at < 0) continue;
      int end = at + m.length();
      if (end == s.length() || !Character.isLetterOrDigit(s.charAt(end)) && s.charAt(end) != '-' && s.charAt(end) != '_') return true;
    }
    return false;
  }

  /** $("#id").on(…) 의 on 괄호 위치({괄호}). 셀렉터가 $(document).on("click", "#id", fn) 의 파라미터여도 된다. 아니면 null. */
  private static int[] binder(FrontDoc js, int open) {
    if (js.tok(open - 1).name() && BINDERS.contains(js.tok(open - 1).text()) && js.tok(open - 2).is(".")) return new int[]{open};
    int k = js.pair[open] + 1;
    while (js.tok(k).is(".") || js.tok(k).is("?.")) {
      if (!js.tok(k + 1).name() || !js.tok(k + 2).is("(") || js.pair[k + 2] < 0) return null;
      if (BINDERS.contains(js.tok(k + 1).text()) && js.pair[k + 2] > k + 3) return new int[]{k + 2};
      k = js.pair[k + 2] + 1;
    }
    return null;
  }

  /** 페이지와 그 페이지가 붙인 스크립트 · 조각들. */
  private List<FrontDoc> pageScripts(FrontDoc d) {
    List<FrontDoc> out = new ArrayList<>();
    Set<String> seen = new LinkedHashSet<>();
    Deque<FrontDoc> todo = new ArrayDeque<>();
    todo.add(d);
    seen.add(d.path);
    while (!todo.isEmpty() && out.size() < 40) {
      FrontDoc x = todo.poll();
      out.add(x);
      for (String inc : x.includes) {
        String p = include(x.path, inc);
        if (p != null && seen.add(p) && doc(p) != null) todo.add(doc(p));
      }
    }
    return out;
  }

  private static final Pattern SCRIPT_FILE = Pattern.compile("([^/?]+\\.js)(?![\\w.])");
  /** Tiles 의 배치 화면. 모든 화면에 자기 스크립트를 붙인다. */
  private static final String LAYOUT = "insertAttribute";

  /** d 와 같은 페이지에 붙는 스크립트 가운데 화면 소스로 읽지 않은 것(압축한 라이브러리 · 인터넷의 것)의 파일 이름들. */
  Set<String> unread(FrontDoc d) {
    String file = d.path.substring(d.path.lastIndexOf('/') + 1);
    Set<FrontDoc> pages = new LinkedHashSet<>(List.of(d));
    for (String p : files.withWord(file.replaceFirst("\\.\\w+$", ""))) if (String.valueOf(files.text(p)).contains(file) && doc(p).includes.stream().anyMatch(i -> d.path.equals(include(p, i)))) pages.add(doc(p));
    for (String p : files.withWord(LAYOUT)) if (doc(p) != null) pages.add(doc(p));
    Set<String> out = new LinkedHashSet<>();
    for (FrontDoc page : pages) for (FrontDoc x : pageScripts(page)) for (String inc : x.includes) {
      Matcher m = SCRIPT_FILE.matcher(inc);
      if (m.find() ? include(x.path, inc) == null : inc.matches("(?i)(?:https?:)?//.*")) out.add(m.hasMatch() ? m.group(1) : inc);
    }
    return out;
  }

  /** script src · include 경로를 파일로. 컨텍스트 경로 · 자원 매핑(/resources)은 알 수 없어 뒤에서부터 맞는 파일을 찾는다. */
  private String include(String from, String spec) {
    String key = from + "\n<" + spec;
    if (resolved.containsKey(key)) return resolved.get(key);
    String found = null;
    String clean = UrlMatch.path(spec).replaceAll("\u0001[^\u0002]*\u0002", "");
    if (!spec.startsWith("http") && !spec.startsWith("//")) {
      List<String> parts = UrlMatch.segments(clean);
      while (!parts.isEmpty() && (parts.get(0).equals(".") || parts.get(0).equals(".."))) parts.remove(0);
      while (found == null && !parts.isEmpty()) {
        found = nearest(from, "/" + String.join("/", parts));
        parts.remove(0);
      }
    }
    resolved.put(key, found);
    return found;
  }

  // ---------------------------------------------------------------- 따라가기

  /** 함수(또는 다른 함수를 감싼 값)의 본문을 훑는다. 지금 따라가는 길에 이미 있으면 그만둔다. */
  private void follow(Target t, String name, List<Site> trail, List<Call> out, int depth) {
    if (t.def == null || depth > MAX_DEPTH) return;
    if (!active.add(t.def)) return;
    try {
      List<Site> next = new ArrayList<>(trail);
      next.add(new Site(t.doc.path, t.doc.tok(t.def.nameTok).from(), name));
      Scope s = t.scope();
      if (!t.def.function && chain(s, t.def.from, t.def.to) != null) {
        // const save = saveOrder: 다른 함수의 다른 이름.
        handler(s, t.def.from, t.def.to, trail, out, depth + 1);
        return;
      }
      scan(s, t.def.body, t.def.to, t.def, next, out, depth);
    }
    finally {
      active.remove(t.def);
    }
  }

  /**
   * 토큰 범위에서 호출을 찾는다. 안에 든 이름 있는 함수는 불릴 때만 보므로 건너뛰고, 호출의 파라미터 안에 든 것(success: function …)은 본다.
   * self 는 지금 훑는 함수 자신이다.
   */
  private void scan(Scope s, int from, int to, Def self, List<Site> trail, List<Call> out, int depth) {
    FrontDoc c = s.code;
    for (int i = from; i < to; i++) {
      if (++steps > MAX_STEPS || out.size() >= MAX_CALLS) {
        cut = true;
        return;
      }
      if (steps % 256 == 0) files.check();
      Def nested = startsAt(c, i, self);
      if (nested != null && nested.function && !insideCall(c, nested.nameTok, from) && nested.to <= to) {
        i = nested.to - 1;
        continue;
      }
      Tok t = c.tok(i);
      if (t.type() == Type.TEMPLATE) continue;
      if (t.is("(") && i > from) {
        int callee = calleeStart(c, i, from);
        if (callee >= 0) call(s, callee, i, trail, out, depth);
      }
      else if (t.name() && !c.tok(i - 1).is(".") && !c.tok(i - 1).is("?.") && value(c, i, to)) {
        reference(s, i, from, trail, out, depth);
      }
      else if (t.is("=") && c.tok(i - 1).name() && LOCATION.contains(c.tok(i - 1).text()) && !c.tok(i - 2).name("const") && !c.tok(i - 2).name("let")) {
        // location.href = "/order/excel" · form.action = "/order/save"
        List<String> urls = urlLike(eval(s, i + 1, c.exprEnd(i + 1, to), 0));
        boolean form = c.tok(i - 1).name("action");
        if (!urls.isEmpty()) out.add(new Call(urls, form ? "" : "GET", site(s, i, trail), false));
      }
    }
  }

  /** 이름 토큰 i 에서 시작하는 선언(그 이름의 선언). 없으면 null. */
  private static Def startsAt(FrontDoc c, int i, Def self) {
    for (Def d : c.defs) {
      if (d == self) continue;
      if (d.nameTok == i) return d;
      if (d.from > i) break;
    }
    return null;
  }

  /** 토큰이 from 뒤에서 열린 호출 괄호 안에 바로 있으면 true. 그 안의 다른 함수 본문에 든 것은 아니다. */
  private static boolean insideCall(FrontDoc c, int tok, int from) {
    for (int o = c.outer[tok]; o >= from; o = c.outer[o]) {
      if (c.tok(o).is("{") && (c.tok(o - 1).is("=>") || c.tok(o - 1).is(")"))) return false;
      if (c.tok(o).is("(") && calleeStart(c, o, from) >= 0) return true;
    }
    return false;
  }

  /** 함수가 호출의 설정 객체에 든 것({ success: function … })이면 true. */
  private static boolean configFunction(FrontDoc c, Def d) {
    if (d.kind != Kind.PROPERTY && d.kind != Kind.METHOD) return false;
    int o = d.parent == null ? 0 : d.parent.from;
    int first = c.outer[d.nameTok];
    int call = first < 0 ? -1 : c.outer[first];
    if (call < o || !c.tok(call).is("(") || calleeStart(c, call, 0) < 0) return false;
    // export default defineComponent({ methods… }) · defineStore({ actions… }) · reactive({…}) 는 설정이 아니라 선언이다.
    String name = c.tok(call - 1).text();
    return !name.startsWith("define") && !DECLARERS.contains(name);
  }

  private static final Set<String> DECLARERS = Set.of("reactive", "ref", "readonly", "freeze", "assign", "extend", "Vue", "Store", "createSlice", "shallowReactive", "markRaw");

  /** 「(」 앞이 부르는 식이면 그 식의 첫 토큰, 아니면 -1. a.b?.c&lt;T&gt;( · f(x).g( 도 된다. */
  private static int calleeStart(FrontDoc c, int open, int from) {
    int k = open - 1;
    if (c.tok(k).is("?.")) k--;
    if (c.tok(k).is(">")) {
      int depth = 0;
      int at = k;
      while (at >= 0 && at > k - 40) {
        if (c.tok(at).is(">")) depth++;
        if (c.tok(at).is("<") && --depth == 0) break;
        if (c.tok(at).is(";") || c.tok(at).is("(") || c.tok(at).is("=>")) return -1;
        at--;
      }
      if (depth != 0) return -1;
      k = at - 1;
    }
    if (!c.tok(k).name() || FrontDoc.KEYWORDS.contains(c.tok(k).text())) return -1;
    while (true) {
      Tok p = c.tok(k - 1);
      if (!p.is(".") && !p.is("?.")) break;
      int b = k - 2;
      if (c.tok(b).is("!")) b--;
      if (c.tok(b).is(")") || c.tok(b).is("]")) {
        if (c.pair[b] < 0) return -1;
        b = c.pair[b];
        if (c.tok(b - 1).name() && !FrontDoc.KEYWORDS.contains(c.tok(b - 1).text())) b--;
        k = b;
        if (!c.tok(k).name()) break;
      }
      else if (c.tok(b).name() || c.tok(b).type() == Type.STRING) k = b;
      else break;
    }
    Tok before = c.tok(k - 1);
    if (before.name("function") || before.is("*") && c.tok(k - 2).name("function")) return -1;
    return k >= from ? k : -1;
  }

  /** 이름 토큰 i 가 값으로 쓰인 자리면 true(파라미터로 넘김 · 프로퍼티 값 · 조건 뒤). */
  private static boolean value(FrontDoc c, int i, int to) {
    int k = i;
    while (c.tok(k + 1).is(".") && c.tok(k + 2).name()) k += 2;
    Tok next = k + 1 < to ? c.tok(k + 1) : c.tok(-1);
    Tok prev = c.tok(i - 1);
    boolean ends = next.from() < 0 || next.is(")") || next.is(",") || next.is("}") || next.is(";") || next.is(":") || c.newLineBefore(k + 1);
    boolean starts = prev.is("(") || prev.is(",") || prev.is(":") || prev.is("=>") || prev.is("?") || prev.is("&&") || prev.is("||");
    return ends && starts;
  }

  /** 값으로 넘긴 함수 이름(.then(loadList) · mutationFn: saveOrder). 호출의 파라미터 안에서만 따라간다. */
  private void reference(Scope s, int i, int from, List<Site> trail, List<Call> out, int depth) {
    if (!insideCall(s.code, i, from)) return;
    List<String> chain = new ArrayList<>();
    int k = i;
    chain.add(s.tok(k).text());
    while (s.tok(k + 1).is(".") && s.tok(k + 2).name()) {
      k += 2;
      chain.add(s.tok(k).text());
    }
    Target t = resolve(s, i, chain, 0);
    if (t != null && t.def != null && t.def.function) follow(t, chain.get(chain.size() - 1), trail, out, depth + 1);
  }

  private List<Site> site(Scope s, int tok, List<Site> trail) {
    if (s.code != s.doc) return trail;
    List<Site> out = new ArrayList<>(trail);
    int from = s.tok(tok).from();
    out.add(new Site(s.doc.path, from, line(s.doc.text, from)));
    return out;
  }

  private static String line(String text, int at) {
    int a = text.lastIndexOf('\n', Math.max(0, at - 1)) + 1;
    int b = text.indexOf('\n', at);
    String l = text.substring(a, b < 0 ? text.length() : b).trim();
    return l.length() > MAX_LINE ? l.substring(0, MAX_LINE) + "…" : l;
  }

  private static final int MAX_LINE = 100;

  /** 호출 하나: 부르는 함수를 찾을 수 있으면 그 안으로, 거기서 API 를 못 찾으면 이 호출의 파라미터에서 주소를 읽는다. */
  private void call(Scope s, int start, int open, List<Site> trail, List<Call> out, int depth) {
    FrontDoc c = s.code;
    int close = c.pair[open];
    if (close < 0) return;
    int nameAt = open - 1;
    while (nameAt > start && !(c.tok(nameAt).name() && (c.tok(nameAt + 1).is("(") || c.tok(nameAt + 1).is("?.") || c.tok(nameAt + 1).is("<")))) nameAt--;
    String last = c.tok(nameAt).text();
    String low = last.toLowerCase(Locale.ROOT);
    List<int[]> args = c.split(open + 1, close, ",");
    if (EMITS.contains(last) && !args.isEmpty() && c.tok(args.get(0)[0]).type() == Type.STRING) {
      parents(s.doc, c.tok(args.get(0)[0]).text(), trail, out, depth);
      return;
    }
    List<String> chain = chain(s, start, nameAt + 1);
    if (chain != null) {
      if ((low.equals("dispatch") || low.equals("commit")) && !args.isEmpty() && c.tok(args.get(0)[0]).type() == Type.STRING) {
        storeAction(c.tok(args.get(0)[0]).text(), trail, out, depth);
        return;
      }
      int before = out.size();
      Target t = resolve(s, start, chain, 0);
      if (t != null && t.def != null && (t.def.function || t.def.kind != Kind.CLASS && !baseClient(t))) {
        follow(new Target(t.doc, t.def, bind(s, t, args)), last, trail, out, depth + 1);
        if (reached(out, before)) return;
        // 주소를 만들어 돌려주기만 하는 함수(makeUrl)는 서버를 부르는 것이 아니다.
        if (t.def.function && !callNames.contains(last) && (out.size() > before || !urlLike(valueOf(new Target(t.doc, t.def, bind(s, t, args)), 0)).isEmpty())) return;
      }
      if (t == null || t.def == null || t.def.kind == Kind.VARIABLE && !t.def.function && chain.size() > 1) {
        Target child = childMethod(s.doc, chain);
        if (child != null) {
          follow(child, last, trail, out, depth + 1);
          return;
        }
      }
      if (t == null || t.def == null) {
        if (vuex(s, chain, trail, out, depth)) return;
        if (chain.size() == 1 && Character.isLowerCase(last.charAt(0)) && last.startsWith("on") && last.length() > 2 && callbackProp(s.doc, last)) {
          parents(s.doc, last, trail, out, depth);
          return;
        }
        if (chain.size() == 2 && chain.get(0).equals("props")) {
          parents(s.doc, last, trail, out, depth);
          return;
        }
      }
    }
    direct(s, start, nameAt, args, trail, out);
  }

  /** gridRef.value.save() · this.$refs.grid.save() · gridRef.current.save(): ref 를 단 자식 컴포넌트의 함수. 아니면 null. */
  private Target childMethod(FrontDoc d, List<String> chain) {
    int n = chain.size();
    int at = n > 2 && (chain.get(n - 2).equals("value") || chain.get(n - 2).equals("current")) ? n - 3 : n - 2;
    if (at < 0) return null;
    String ref = chain.get(at);
    for (Tag t : d.tags) {
      if (!ref.equals(t.attr("ref"))) continue;
      FrontDoc child = component(d, t.name());
      Target m = child == null ? null : own(child, chain.get(n - 1));
      if (m != null) m = settle(m, 1);
      if (m != null && m.def != null && m.def.function) return m;
    }
    return null;
  }

  /** 태그 이름이 가리키는 컴포넌트 파일: import 한 것, 없으면 같은 이름의 가장 가까운 파일(전역 등록). */
  FrontDoc component(FrontDoc d, String tag) {
    for (Map.Entry<String, Import> e : d.imports.entrySet()) {
      if (!flat(e.getKey()).equals(flat(tag))) continue;
      Target t = lookup(new Scope(d), -1, e.getKey());
      String p = t == null ? path(d.path, e.getValue().spec()) : t.doc.path;
      String vue = t != null || p == null ? null : vue(p, e.getValue().name(), new HashSet<>());
      return p == null ? null : doc(vue == null ? p : vue);
    }
    String own = registered(d.path, tag);
    if (own != null) return doc(own);
    String pascal = pascal(tag);
    for (String suffix : List.of("/" + tag + ".vue", "/" + pascal + ".vue", "/" + pascal + "/index.vue")) {
      String file = nearest(d.path, suffix);
      if (file != null) return doc(file);
    }
    return null;
  }

  /** 파일 p 가 name 으로 다시 내보내는 .vue. 정의가 없는 script setup 화면도 찾는다. 없으면 null. */
  private String vue(String p, String name, Set<String> seen) {
    if (p.endsWith(".vue")) return p;
    FrontDoc d = doc(p);
    if (d == null || !seen.add(p + "\n" + name)) return null;
    Import in = d.reexports.get(name);
    // import Grid from './Grid.vue'; export { Grid } · export default Grid
    if (in == null) in = d.imports.get(d.exportNames.getOrDefault(name, name));
    if (in == null && name.equals(FrontDoc.DEFAULT_NAME)) for (Def x : d.defs) if (x.kind == Kind.DEFAULT && x.size() == 1) in = d.imports.get(d.tok(x.from).text());
    if (in != null) {
      String to = path(p, in.spec());
      return to == null ? null : vue(to, in.name(), seen);
    }
    for (String spec : d.exportAll) {
      String to = path(p, spec);
      String found = to == null || to.endsWith(".vue") ? null : vue(to, name, seen);
      if (found != null) return found;
    }
    return null;
  }

  private static final Pattern REGISTERED = Pattern.compile("\\.component\\(\\s*['\"]([\\w-]+)['\"]\\s*,\\s*(?:([\\w$]+)|\\(\\)\\s*=>\\s*import\\(\\s*['\"]([^'\"]+))");
  private record Registered(String at, String to) {}
  private Map<String, List<Registered>> globals;

  /** app.component('BaseGrid', Grid) 로 등록한 파일. 한 창에 앱이 여럿이면 가까운 쪽의 것이고, 없거나 어느 것인지 모르면 null. */
  @org.jetbrains.annotations.Nullable String registered(String from, String tag) {
    if (globals == null) {
      globals = new HashMap<>();
      for (String p : files.withWord("component")) {
        files.check();
        Matcher m = REGISTERED.matcher(String.valueOf(files.text(p)));
        while (m.find()) {
          Import in = m.group(2) == null ? null : doc(p).imports.get(m.group(2));
          String to = m.group(3) != null ? path(p, m.group(3)) : in != null ? path(p, in.spec()) : null;
          if (to != null) globals.computeIfAbsent(flat(m.group(1)), k -> new ArrayList<>()).add(new Registered(p, to));
        }
      }
    }
    String best = null;
    int most = -1;
    for (Registered r : globals.getOrDefault(flat(tag), List.of())) {
      int n = common(r.at, from);
      if (n == most && !r.to.equals(best)) best = null;
      if (n <= most) continue;
      best = r.to;
      most = n;
    }
    return best;
  }

  /** before 뒤에 틀림없는 호출이 하나라도 있으면 true. */
  private static boolean reached(List<Call> out, int before) {
    for (int i = before; i < out.size(); i++) if (out.get(i).sure()) return true;
    return false;
  }

  /** axios.create({ baseURL }) 로 만든 것이면 true. 그 정의를 따라가지 않고 이 호출이 곧 서버 호출이다. */
  private static boolean baseClient(Target t) {
    for (int k = t.def.from; k < t.def.to; k++) {
      if (t.doc.tok(k).name("create") && t.doc.tok(k + 1).is("(")) return true;
    }
    return false;
  }

  private Map<String, Arg> bind(Scope s, Target t, List<int[]> args) {
    Map<String, Arg> out = new HashMap<>(t.args);
    int k = 0;
    for (Param p : t.def.params) {
      if (k >= args.size()) break;
      int[] a = args.get(k++);
      Arg arg = new Arg(s, a[0], a[1]);
      if (!p.name().isEmpty()) out.put(p.name(), arg);
      for (Map.Entry<String, String> e : p.keys().entrySet()) {
        int[] v = property(s.code, a[0], a[1], e.getValue());
        if (v != null) out.put(e.getKey(), new Arg(s, v[0], v[1]));
      }
    }
    return out;
  }

  /** { … key: 값 … } 에서 값의 토큰 범위. 줄여 쓴 { key } 면 그 이름. 없으면 null. */
  private static int[] property(FrontDoc c, int from, int to, String key) {
    if (!c.tok(from).is("{") || c.pair[from] < 0) return null;
    for (int[] r : c.split(from + 1, Math.min(to, c.pair[from]), ",")) {
      Tok k = c.tok(r[0]);
      if (!k.text().equalsIgnoreCase(key) || !k.name() && k.type() != Type.STRING) continue;
      if (r[1] - r[0] == 1) return r;
      if (c.tok(r[0] + 1).is(":")) return new int[]{r[0] + 2, r[1]};
    }
    return null;
  }

  /** 이 호출의 파라미터에서 주소를 읽어 호출로 넣는다. */
  private void direct(Scope s, int start, int nameAt, List<int[]> args, List<Site> trail, List<Call> out) {
    FrontDoc c = s.code;
    String last = c.tok(nameAt).text();
    String low = last.toLowerCase(Locale.ROOT);
    if (args.isEmpty()) return;
    boolean listed = callNames.contains(last) || callNames.contains(c.exprText(c.toks, start, nameAt + 1));
    if (!listed) {
      if (NOT_CALLS.contains(low)) return;
      Tok owner = nameAt > start ? c.tok(nameAt - 2) : c.tok(-1);
      if (MOVES.contains(low) && (nameAt == start || owner.name() && MOVER.matcher(owner.text()).matches())) return;
    }
    String http = verb(low, last);
    boolean verb = VERBS.containsKey(low) && nameAt > start;
    boolean sure = listed || verb || SURE.contains(low);
    if (low.equals("open") && args.size() > 1 && c.tok(args.get(0)[0]).type() == Type.STRING
        && HTTP_NAMES.contains(c.tok(args.get(0)[0]).text().toUpperCase(Locale.ROOT))) {
      // XMLHttpRequest.open("POST", url)
      http = c.tok(args.get(0)[0]).text().toUpperCase(Locale.ROOT);
      args = args.subList(1, args.size());
      sure = true;
    }
    List<String> urls = List.of();
    int looked = Math.min(args.size(), 2);
    for (int k = 0; k < looked && urls.isEmpty(); k++) {
      int[] a = args.get(k);
      Scope as = s;
      int[] object = object(s, a[0], a[1]);
      if (object != null) {
        as = object.length > 2 ? argScope : s;
        for (String key : URL_KEYS) {
          int[] v = property(as.code, object[0], object[1], key);
          if (v == null) continue;
          urls = urlLike(eval(as, v[0], v[1], 0));
          if (listed && urls.isEmpty()) urls = texts(eval(as, v[0], v[1], 0));
          // path · action 은 화면 경로 이름으로도 쓰여, 틀림없는 호출에서만 본다.
          if (!urls.isEmpty() && !key.equals("path") && !key.equals("action")) sure = sure || method(as, object) != null || low.contains("ajax") || low.contains("request");
          if (!urls.isEmpty()) break;
        }
        String m = method(as, object);
        if (m != null) http = m;
        else if (!urls.isEmpty() && http.isEmpty() && (low.equals("axios") || low.equals("ajax"))) http = "GET";
        continue;
      }
      List<String> values = eval(s, a[0], a[1], 0);
      urls = urlLike(values);
      if (urls.isEmpty() && k == 0 && (listed || verb && baseUrl(s, start, nameAt) != null)) urls = texts(values);
      if (!urls.isEmpty() && k + 1 < args.size() && http.isEmpty()) {
        int[] o = object(s, args.get(k + 1)[0], args.get(k + 1)[1]);
        if (o != null) {
          String m = method(o.length > 2 ? argScope : s, o);
          if (m != null) http = m;
        }
      }
    }
    if (urls.isEmpty()) {
      if (sure && verb) unreadable(s, nameAt, args.get(0), http, trail, out);
      return;
    }
    if (http.isEmpty() && (low.equals("fetch") || low.equals("axios"))) http = "GET";
    List<String> base = baseUrl(s, start, nameAt);
    if (base != null) urls = joined(base, urls);
    add(out, new Call(urls, http, site(s, nameAt, trail), sure));
  }

  /** 주소를 못 읽은 서버 호출. 이름이 url 다운 값일 때만 남긴다(Map.get(key) 같은 것은 서버 호출이 아니다). */
  private void unreadable(Scope s, int nameAt, int[] arg, String http, List<Site> trail, List<Call> out) {
    String text = s.code.exprText(s.code.toks, arg[0], arg[1]);
    if (text.toLowerCase(Locale.ROOT).contains("url") || text.toLowerCase(Locale.ROOT).contains("api")) {
      out.add(new Call(List.of(FrontDoc.OPEN + text + FrontDoc.CLOSE), http, site(s, nameAt, trail), true));
    }
  }

  private void add(List<Call> out, Call c) { out.add(c); }

  private Scope argScope;

  /** 토큰 범위가 객체 { … } 면 그 범위. 객체를 담은 변수 · 파라미터면 그 정의의 범위(길이 3, argScope 에 그 스코프). 아니면 null. */
  private int[] object(Scope s, int from, int to) {
    if (s == null) return null;
    if (s.tok(from).is("{")) return s.code.pair[from] == to - 1 ? new int[]{from, to} : null;
    if (to - from != 1 || !s.tok(from).name()) return null;
    Arg a = s.args.get(s.tok(from).text());
    if (a != null) {
      int[] in = object(a.scope, a.from, a.to);
      if (in == null) return null;
      if (in.length == 2) argScope = a.scope;
      return new int[]{in[0], in[1], 1};
    }
    Target t = lookup(s, from, s.tok(from).text());
    if (t == null || t.def == null || t.def.function || !t.doc.tok(t.def.from).is("{") || t.doc.pair[t.def.from] != t.def.to - 1) return null;
    argScope = t.scope();
    return new int[]{t.def.from, t.def.to, 1};
  }

  private String method(Scope s, int[] object) {
    for (String key : METHOD_KEYS) {
      int[] v = property(s.code, object[0], object[1], key);
      if (v == null) continue;
      for (String m : eval(s, v[0], v[1], 0)) if (HTTP_NAMES.contains(m.toUpperCase(Locale.ROOT))) return m.toUpperCase(Locale.ROOT);
    }
    return null;
  }

  /** 함수 이름의 방식: post · apiPost · postData. 모르면 빈 글. */
  private static String verb(String low, String name) {
    if (VERBS.containsKey(low)) return VERBS.get(low);
    List<String> words = UrlMatch.words(name);
    if (words.size() < 2) return "";
    String tail = VERBS.get(words.get(words.size() - 1));
    if (tail != null) return tail;
    // getOrderList 의 get 은 HTTP 방식이 아니라 「가져온다」 는 말이라 post · put · delete 만 믿는다.
    String head = VERBS.get(words.get(0));
    return head == null || head.equals("GET") ? "" : words.get(1).matches("form|json|data|api|request|multipart") ? head : "";
  }

  /** 부르는 쪽이 axios.create({ baseURL }) 로 만든 것이면 그 주소. 아니면 null. */
  private List<String> baseUrl(Scope s, int start, int nameAt) {
    List<String> chain = chain(s, start, nameAt + 1);
    if (chain == null) return null;
    Target t = null;
    if (chain.size() > 1) t = resolve(s, start, chain.subList(0, chain.size() - 1), 0);
    else t = lookup(s, start, chain.get(0));
    if (t == null || t.def == null || t.def.function) return null;
    for (Def d : t.doc.defs) {
      if (d.kind == Kind.PROPERTY && d.name.equalsIgnoreCase(BASE_URL) && d.from >= t.def.from && d.to <= t.def.to) return eval(t.scope(), d.from, d.to, 0);
    }
    return null;
  }

  private static List<String> joined(List<String> bases, List<String> urls) {
    List<String> out = new ArrayList<>();
    for (String b : bases) {
      for (String u : urls) {
        if (out.size() >= MAX_VALUES) return out;
        out.add(u.contains("://") ? u : b + (b.endsWith("/") || u.startsWith("/") ? "" : "/") + u);
      }
    }
    return out;
  }

  private static List<String> urlLike(List<String> values) {
    List<String> out = new ArrayList<>();
    for (String v : values) if (UrlMatch.isUrlLike(v) && !out.contains(v)) out.add(v);
    return out;
  }

  private static List<String> texts(List<String> values) {
    List<String> out = new ArrayList<>();
    for (String v : values) if (!v.isBlank() && v.charAt(0) != FrontDoc.OPEN && v.indexOf(' ') < 0) out.add(v);
    return out;
  }

  // ---- 부모 컴포넌트 · 스토어

  /** 이 컴포넌트가 파라미터로 받은 콜백(onSave)이면 true. */
  private static boolean callbackProp(FrontDoc d, String name) {
    for (Def x : d.defs) {
      for (Param p : x.params) if (p.keys().containsKey(name)) return true;
      if (x.key != null && x.name.equals(name) && x.to - x.from == 1 && d.tok(x.from).name("props")) return true;
    }
    return false;
  }

  /** 자식이 emit("save") · onSave() 로 알리면, 이 컴포넌트를 쓰는 화면의 @save · onSave 핸들러를 따라간다. */
  private void parents(FrontDoc child, String event, List<Site> trail, List<Call> out, int depth) {
    if (depth > MAX_DEPTH) return;
    String file = child.path.substring(child.path.lastIndexOf('/') + 1);
    String base = file.substring(0, Math.max(0, file.lastIndexOf('.')));
    if (base.equalsIgnoreCase("index")) {
      String dir = child.path.substring(0, Math.max(0, child.path.lastIndexOf('/')));
      base = dir.substring(dir.lastIndexOf('/') + 1);
    }
    if (base.isEmpty()) return;
    String key = flat(event);
    int used = 0;
    for (String p : files.withWord(base)) {
      if (p.equals(child.path) || used >= MAX_PARENTS) continue;
      FrontDoc d = doc(p);
      if (d == null) continue;
      boolean any = false;
      for (Tag t : d.tags) {
        if (!flat(t.name()).equals(flat(base)) && !importedAs(d, t.name(), child.path)) continue;
        for (Attr a : t.attrs()) {
          if (!event(a.name())) continue;
          String n = flat(a.name().replaceFirst("^(?:@|v-on:)", "").replaceFirst("\\..*$", ""));
          if (!n.equals(key) && !n.equals("on" + key)) continue;
          FrontDoc code = d.snippet(a);
          List<Site> next = new ArrayList<>(trail);
          next.add(new Site(d.path, a.from(), a.name() + "=" + a.value()));
          handler(new Scope(d, code, Map.of()), 0, code.toks.size(), next, out, depth + 1);
          any = true;
        }
      }
      if (any) used++;
    }
  }

  /** import StickyBox from "./OrderStickyBox.vue" 처럼 다른 이름으로 가져온 것이면 true. */
  private boolean importedAs(FrontDoc d, String tag, String file) {
    for (Map.Entry<String, Import> e : d.imports.entrySet()) {
      if (flat(e.getKey()).equals(flat(tag))) return file.equals(path(d.path, e.getValue().spec()));
    }
    return false;
  }

  /** order-list → OrderList */
  static String pascal(String tag) {
    StringBuilder b = new StringBuilder();
    for (String w : tag.split("-")) if (!w.isEmpty()) b.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
    return b.toString();
  }

  static String flat(String name) { return (name.indexOf('-') < 0 && name.indexOf('_') < 0 && name.indexOf(':') < 0 ? name : name.replaceAll("[-_:]", "")).toLowerCase(Locale.ROOT); }

  /** mapActions("order", ["search"]) 로 가져온 이름이면 그 액션을 따라간다. */
  private boolean vuex(Scope s, List<String> chain, List<Site> trail, List<Call> out, int depth) {
    String name = chain.get(chain.size() - 1);
    FrontDoc d = s.doc;
    for (int i = 0; i < d.toks.size(); i++) {
      if (!d.tok(i).name() || !SPREADS.contains(d.tok(i).text()) || !d.tok(i + 1).is("(") || d.pair[i + 1] < 0) continue;
      for (int k = i + 2; k < d.pair[i + 1]; k++) {
        Tok t = d.tok(k);
        if (t.type() == Type.STRING && t.text().substring(t.text().lastIndexOf('/') + 1).equals(name)) {
          return storeAction(t.text(), trail, out, depth);
        }
        if (t.name(name) && d.tok(k + 1).is(":") && d.tok(k + 2).type() == Type.STRING) return storeAction(d.tok(k + 2).text(), trail, out, depth);
      }
    }
    return false;
  }

  /** 「모듈/액션」 이름의 스토어 액션(actions: { 액션() {} })을 따라간다. */
  private boolean storeAction(String action, List<Site> trail, List<Call> out, int depth) {
    if (depth > MAX_DEPTH) return false;
    String name = action.substring(action.lastIndexOf('/') + 1);
    List<String> module = UrlMatch.segments(action);
    List<Target> hits = new ArrayList<>();
    int looked = 0;
    for (String p : files.withWord(name)) {
      if (++looked > MAX_WORD_FILES) break;
      FrontDoc d = doc(p);
      if (d == null) continue;
      for (Def x : d.defs) {
        if (x.name.equals(name) && x.function && x.parent != null && (x.parent.name.equals("actions") || x.parent.name.equals("mutations"))) hits.add(new Target(d, x, Map.of()));
      }
    }
    if (module.size() > 1 && hits.size() > 1) {
      List<Target> same = new ArrayList<>();
      for (Target t : hits) if (flat(t.doc.path).contains(flat(module.get(module.size() - 2)))) same.add(t);
      if (!same.isEmpty()) hits = same;
    }
    for (Target t : hits.subList(0, Math.min(hits.size(), MAX_PARENTS))) follow(t, name, trail, out, depth + 1);
    return !hits.isEmpty();
  }

  // ---------------------------------------------------------------- 이름 찾기

  /** a.b.c 꼴의 식이면 마디들(this. 는 뺌, this.x 면 x 부터), 아니면 null. */
  private static List<String> chain(Scope s, int from, int to) {
    List<String> out = new ArrayList<>();
    int i = from;
    while (i < to) {
      Tok t = s.tok(i);
      if (!t.name() || FrontDoc.KEYWORDS.contains(t.text()) && i == from) return null;
      out.add(t.text());
      i++;
      if (s.tok(i).is("!")) i++;
      if (i >= to) break;
      if (!s.tok(i).is(".") && !s.tok(i).is("?.")) return null;
      i++;
      if (i >= to) return null;
    }
    return out.isEmpty() ? null : out;
  }

  /** 마디들을 정의까지 따라간다. at 은 첫 마디의 토큰. */
  private Target resolve(Scope s, int at, List<String> chain, int depth) {
    if (depth > MAX_DEPTH) return null;
    int k = 0;
    Target t = null;
    if (SELF.contains(chain.get(0)) && chain.size() > 1) {
      k = 1;
      t = own(s.doc, chain.get(1));
      if (t == null) t = lookup(s, at, chain.get(1));
      if (t == null && chain.get(1).startsWith("$")) t = global(chain.get(1));
      if (chain.get(1).equals("refs") || chain.get(1).equals("$refs")) return null;
    }
    else {
      t = lookup(s, at, chain.get(0));
    }
    for (k = k + 1; t != null && k < chain.size(); k++) {
      // ref 의 .value 는 그 값이고, 스토어의 .actions 같은 중간 마디는 member 가 찾는다.
      if (chain.get(k).equals("value") && t.def != null && !t.def.function && k == chain.size() - 1) return t;
      t = member(t, chain.get(k), depth + 1);
    }
    return t == null ? null : settle(t, depth + 1);
  }

  /** 값이 다른 이름 하나뿐이거나(const a = b) 구조 분해로 받은 것이면 실제 정의까지 간다. */
  private Target settle(Target t, int depth) {
    if (t.def == null || t.def.function || depth > MAX_DEPTH) return t;
    if (t.def.key != null) {
      if (t.def.key.isEmpty()) return t;
      Target whole = expression(t.scope(), t.def.from, t.def.to, depth + 1);
      Target m = whole == null ? null : member(whole, t.def.key, depth + 1);
      return m == null ? t : settle(m, depth + 1);
    }
    if (chain(t.scope(), t.def.from, t.def.to) == null) return t;
    Target next = expression(t.scope(), t.def.from, t.def.to, depth + 1);
    return next == null || next.def == t.def ? t : next;
  }

  /** 식이 가리키는 정의: 이름 · a.b · 함수 호출의 결과(그 함수) · new 클래스. */
  private Target expression(Scope s, int from, int to, int depth) {
    if (depth > MAX_DEPTH || from >= to) return null;
    int i = from;
    while (s.tok(i).name("await") || s.tok(i).name("new")) i++;
    int end = to;
    if (s.tok(end - 1).is(")") && s.code.pair[end - 1] > i) {
      int open = s.code.pair[end - 1];
      int start = calleeStart(s.code, open, i);
      if (start == i) {
        // toRefs(store) · storeToRefs(store) · Object.freeze(x) 처럼 감싸기만 하는 것은 안의 것을 본다.
        List<String> callee = chain(s, i, open);
        Target t = callee == null ? null : resolve(s, i, callee, depth + 1);
        if (t != null) return t;
        List<int[]> args = s.code.split(open + 1, end - 1, ",");
        return args.isEmpty() ? null : expression(s, args.get(0)[0], args.get(0)[1], depth + 1);
      }
    }
    List<String> chain = chain(s, i, end);
    return chain == null ? null : resolve(s, i, chain, depth + 1);
  }

  /** 이 파일 어디에든 있는 this.name(메서드 · 프로퍼티). */
  private static Target own(FrontDoc d, String name) {
    Def best = null;
    for (Def x : d.defs) {
      if (!x.name.equals(name)) continue;
      if (best == null || rank(x) < rank(best)) best = x;
    }
    return best == null ? null : new Target(d, best, Map.of());
  }

  private static int rank(Def d) { return d.function ? d.kind == Kind.ASSIGNED ? 1 : 0 : d.kind == Kind.PROPERTY ? 3 : 2; }

  /** 이름을 가장 가까운 스코프부터 찾는다: 같은 함수 · 바깥 함수 · 파일 · import · 붙인 스크립트 · 전역 함수. */
  private Target lookup(Scope s, int at, String name) {
    FrontDoc d = s.doc;
    if (s.args.containsKey(name)) return null;
    int pos = s.code == d ? at : -1;
    Def best = null;
    if (s.code != d) best = visible(s.code, at, name);
    if (best != null) return new Target(s.code, best, Map.of());
    best = visible(d, pos, name);
    if (best != null) {
      // 가려진 파라미터 이름이면 알 수 없는 값이다.
      if (shadowed(d, pos, name, best)) return null;
      return new Target(d, best, best.parent == null ? Map.of() : s.args);
    }
    if (shadowed(d, pos, name, null)) return null;
    // Vue 의 템플릿 · 옵션 API: 스코프 밖에서 메서드 이름만 쓴다.
    if (s.code != d) {
      Target t = own(d, name);
      if (t != null) return t;
    }
    Import in = d.imports.get(name);
    if (in != null) {
      String p = path(d.path, in.spec());
      FrontDoc other = p == null ? null : doc(p);
      return other == null ? null : exported(other, in.name(), new HashSet<>());
    }
    if (d.page || GLOBAL_EXTS.contains(d.ext) && d.imports.isEmpty()) {
      if (d.page) {
        for (FrontDoc x : pageScripts(d)) {
          Def g = x == d ? null : visible(x, -1, name);
          if (g != null) return new Target(x, g, Map.of());
        }
      }
      if (!d.ext.equals("vue")) return global(name);
    }
    return name.startsWith("$") && name.length() > 1 ? global(name) : null;
  }

  /** at(없으면 -1, 파일 맨 위)에서 보이는 선언. 프로퍼티 · 메서드는 이름만으로 보이지 않는다. */
  private static Def visible(FrontDoc d, int at, String name) {
    Def best = null;
    for (Def x : d.defs) {
      if (!x.name.equals(name) || x.kind == Kind.METHOD || x.kind == Kind.PROPERTY || x.kind == Kind.DEFAULT) continue;
      if (x.kind == Kind.ASSIGNED && (d.tok(x.nameTok - 1).is(".") && !d.tok(x.nameTok - 2).name("window") && !d.tok(x.nameTok - 2).name("exports") || !x.function)) continue;
      Def scope = enclosing(x);
      // 마크업에서는 <script setup> 과 setup() 안의 것이 보인다.
      if (scope != null && !(at >= 0 ? scope.contains(at) : scope.name.equals("setup") || d.page && scope.name.equals("ready"))) continue;
      if (x.contains(at) && !x.function && x.nameTok < at && x.from <= at) continue;
      Def bs = best == null ? null : enclosing(best);
      if (best == null || bs == null && scope != null || bs != null && scope != null && scope.size() < bs.size()) best = x;
    }
    return best;
  }

  /** 선언이 든 가장 안쪽 함수 · 클래스. */
  private static Def enclosing(Def d) {
    Def p = d.parent;
    while (p != null && !p.function && p.kind != Kind.CLASS) p = p.parent;
    return p;
  }

  /** at 을 담은 함수의 파라미터가 name 이고 found 보다 안쪽이면 true. */
  private static boolean shadowed(FrontDoc d, int at, String name, Def found) {
    if (at < 0) return false;
    Def scope = found == null ? null : enclosing(found);
    for (Def f : d.defs) {
      if (!f.function || !f.contains(at) || scope != null && f.size() >= scope.size() && f != scope) continue;
      if (f == scope) continue;
      for (Param p : f.params) if (p.name().equals(name) || p.keys().containsKey(name)) return true;
    }
    return false;
  }

  /** 페이지 스크립트가 만든 전역 함수, 또는 Vue.prototype.$api 처럼 $ 로 시작하는 전역 값. */
  private Target global(String name) {
    if (name.length() < 2) return null;
    List<Target> found = new ArrayList<>();
    int looked = 0;
    for (String p : files.withWord(name)) {
      if (++looked > MAX_WORD_FILES || found.size() > MAX_GLOBALS) break;
      boolean dollar = name.startsWith("$");
      if (!dollar && !GLOBAL_EXTS.contains(FrontDoc.extension(p))) continue;
      FrontDoc d = doc(p);
      if (d == null) continue;
      for (Def x : d.defs) {
        if (!x.name.equals(name) || enclosing(x) != null && !dollar) continue;
        if (dollar ? x.kind == Kind.ASSIGNED && d.tok(x.nameTok - 1).is(".") : x.function && x.kind != Kind.METHOD && x.kind != Kind.PROPERTY) {
          found.add(new Target(d, x, Map.of()));
          break;
        }
      }
    }
    return found.isEmpty() || found.size() > MAX_GLOBALS ? null : found.get(0);
  }

  /** 파일이 내보내는 이름의 정의. 다시 내보내는 것(index 파일)도 따라간다. */
  Target exported(FrontDoc d, String name, Set<String> seen) {
    if (!seen.add(d.path + "\n" + name)) return null;
    if (name.equals(FrontDoc.ALL)) return new Target(d, null, Map.of());
    Import re = d.reexports.get(name);
    if (re != null) {
      String p = path(d.path, re.spec());
      return p == null || doc(p) == null ? null : exported(doc(p), re.name(), seen);
    }
    String inside = d.exportNames.getOrDefault(name, name);
    if (inside.equals(FrontDoc.DEFAULT_NAME)) {
      for (Def x : d.defs) {
        if (x.kind == Kind.DEFAULT || x.kind == Kind.ASSIGNED && x.name.equals("exports") && d.tok(x.nameTok - 2).name("module")) {
          return settle(new Target(d, x, Map.of()), 1);
        }
      }
      return null;
    }
    Def v = visible(d, -1, inside);
    if (v != null) return settle(new Target(d, v, Map.of()), 1);
    Import in = d.imports.get(inside);
    if (in != null) {
      String p = path(d.path, in.spec());
      if (p != null && doc(p) != null) return exported(doc(p), in.name(), seen);
    }
    for (String spec : d.exportAll) {
      String p = path(d.path, spec);
      Target t = p == null || doc(p) == null ? null : exported(doc(p), name, seen);
      if (t != null) return t;
    }
    // module.exports = { search } 를 import { search } 로 쓰는 경우.
    for (Def x : d.defs) {
      if (x.kind == Kind.ASSIGNED && x.name.equals("exports")) return member(new Target(d, x, Map.of()), name, 1);
    }
    return null;
  }

  /** 정의 안의 이름: 객체 프로퍼티 · 클래스 메서드 · composable 이 돌려주는 것 · 스토어 액션 · 파일이 내보내는 것. */
  Target member(Target t, String name, int depth) {
    if (depth > MAX_DEPTH) return null;
    if (t.def == null) {
      Target e = exported(t.doc, name, new HashSet<>());
      return e;
    }
    FrontDoc d = t.doc;
    Def best = null;
    for (Def x : d.defs) {
      if (x == t.def || !x.name.equals(name) || x.nameTok < t.def.from || x.nameTok >= t.def.to || x.kind == Kind.DEFAULT) continue;
      if (best == null || level(x, t.def) < level(best, t.def) || level(x, t.def) == level(best, t.def) && rank(x) < rank(best)) best = x;
    }
    // { search, save: saveOrder } 처럼 이름만 돌려주는 것은 그 이름을 다시 찾는다.
    if (best != null && best.kind != Kind.PROPERTY) return settle(new Target(d, best, t.args), depth + 1);
    int shorthand = shorthand(d, t.def, name);
    if (best == null && shorthand >= 0) {
      Target x = lookup(t.scope(), shorthand, name);
      if (x != null) return settle(x, depth + 1);
    }
    if (best != null) return settle(new Target(d, best, t.args), depth + 1);
    // OrderApi.search = function … (객체 밖에서 붙인 것)
    if (t.def.kind != Kind.DEFAULT) {
      for (Def x : d.defs) {
        if (x.kind == Kind.ASSIGNED && x.name.equals(name) && d.tok(x.nameTok - 1).is(".") && d.tok(x.nameTok - 2).name()
            && (d.tok(x.nameTok - 2).name(t.def.name) || d.tok(x.nameTok - 2).name("prototype") && d.tok(x.nameTok - 4).name(t.def.name))) return new Target(d, x, t.args);
      }
    }
    // const api = useOrderApi() · new OrderApi() 는 그 함수 · 클래스 안에서.
    if (!t.def.function && t.def.kind != Kind.CLASS) {
      Target of = expression(t.scope(), t.def.from, t.def.to, depth + 1);
      if (of != null && of.def != t.def) return member(of, name, depth + 1);
    }
    if (t.def.kind == Kind.CLASS || t.def.kind == Kind.DEFAULT) {
      for (int k = t.def.from; k < t.def.to && !d.tok(k).is("{"); k++) {
        if (!d.tok(k).name("extends") || !d.tok(k + 1).name()) continue;
        Target up = lookup(t.scope(), k + 1, d.tok(k + 1).text());
        return up == null ? null : member(up, name, depth + 1);
      }
    }
    // return { ...useBase(), x } · { ...orderApi }
    for (int k = t.def.from; k < t.def.to; k++) {
      if (!d.tok(k).is("...") || !d.tok(k + 1).name()) continue;
      int end = k + 2;
      while (d.tok(end).is(".") || d.tok(end - 1).is(".") || d.pair[end] > end && d.tok(end).is("(")) end = d.pair[end] > end ? d.pair[end] + 1 : end + 1;
      Target of = expression(t.scope(), k + 1, end, depth + 1);
      Target m = of == null || of.def == t.def ? null : member(of, name, depth + 1);
      if (m != null) return m;
    }
    // return api · export default instance
    if (t.def.function) {
      for (int[] r : returns(d, t.def)) {
        if (d.tok(r[0]).is("{")) continue;
        Target of = expression(t.scope(), r[0], r[1], depth + 1);
        Target m = of == null || of.def == t.def ? null : member(of, name, depth + 1);
        if (m != null) return m;
      }
    }
    return null;
  }

  private static int level(Def x, Def in) {
    int n = 0;
    for (Def p = x.parent; p != null && p != in; p = p.parent) n++;
    return n;
  }

  /** 객체 안에 이름만 쓴 { name } 의 토큰. 없으면 -1. */
  private static int shorthand(FrontDoc d, Def in, String name) {
    for (int k = in.from; k < in.to; k++) {
      if (d.tok(k).name(name) && (d.tok(k - 1).is("{") || d.tok(k - 1).is(",")) && (d.tok(k + 1).is(",") || d.tok(k + 1).is("}"))) return k;
    }
    return -1;
  }

  /** 함수가 돌려주는 식들의 토큰 범위. 안쪽 함수의 return 은 뺀다. */
  static List<int[]> returns(FrontDoc d, Def f) {
    List<int[]> out = new ArrayList<>();
    if (!d.tok(f.body).is("{")) {
      int from = f.body;
      int to = f.to;
      if (d.tok(from).is("(") && d.pair[from] == to - 1) {
        from++;
        to--;
      }
      out.add(new int[]{from, to});
      return out;
    }
    for (int i = f.body + 1; i < f.to; i++) {
      if (d.tok(i).name("function") || d.tok(i).is("=>")) {
        int k = i + 1;
        while (k < f.to && !d.tok(k).is("{") && !d.tok(k).is(";") && !d.tok(k).is(",")) k = d.pair[k] > k ? d.pair[k] + 1 : k + 1;
        if (d.tok(k).is("{") && d.pair[k] > k) i = d.pair[k];
        continue;
      }
      if (d.tok(i).name("return") && !d.newLineBefore(i + 1)) {
        int end = d.exprEnd(i + 1, f.to);
        if (end > i + 1) out.add(new int[]{i + 1, end});
        i = Math.max(i, end - 1);
      }
    }
    return out;
  }

  // ---------------------------------------------------------------- 파일 찾기

  /** import 경로를 화면 파일로. 별칭은 설정 파일로 먼저 풀고, 안 풀리면 별칭 뒤 경로로 끝나는 가장 가까운 파일. 라이브러리면 null. */
  String path(String from, String spec) {
    String dir = from.contains("/") ? from.substring(0, from.lastIndexOf('/')) : "";
    String key = (spec.startsWith(".") ? dir : top(dir)) + "\n" + spec;
    if (resolved.containsKey(key)) return resolved.get(key);
    String found = null;
    String clean = spec.replaceFirst("\\?.*$", "");
    if (clean.startsWith(".")) {
      found = pick(normal(dir + "/" + clean));
    }
    else {
      for (String a : files.aliases(from, clean)) {
        found = pick(normal(a));
        if (found != null) break;
      }
      if (found == null) found = ofPackage(clean);
      if (found == null) found = bySuffix(from, clean);
    }
    resolved.put(key, found);
    return found;
  }

  /** 공통 소스를 패키지 이름으로 가져온 것: @group/common · @group/common/BaseGrid.vue. */
  private String ofPackage(String spec) {
    for (Map.Entry<String, String> e : files.packages().entrySet()) {
      if (!spec.equals(e.getKey()) && !spec.startsWith(e.getKey() + "/")) continue;
      String rest = spec.substring(e.getKey().length()).replaceFirst("^/(?:dist|lib|es)(?=/|$)", "");
      for (String dir : List.of("/src", "", "/lib", "/packages")) {
        String found = pick(normal(e.getValue() + dir + (rest.isEmpty() ? "/index" : rest)));
        if (found != null) return found;
      }
    }
    return null;
  }

  /** 같은 별칭은 같은 프런트 프로젝트 안에서 같은 뜻이라 src 앞까지만 구분한다. */
  private static String top(String dir) {
    int at = (dir + "/").lastIndexOf("/src/");
    return at < 0 ? dir : dir.substring(0, at);
  }

  private String bySuffix(String from, String spec) {
    String s = spec;
    char c = s.isEmpty() ? ' ' : s.charAt(0);
    if (c == '@' || c == '~' || c == '#' || c == '$' || c == '/') {
      int slash = s.indexOf('/');
      if (slash < 0) return null;
      s = s.substring(slash + 1);
    }
    else if (s.indexOf('/') < 0) return null;
    if (s.isEmpty()) return null;
    // 설정 파일이 없는 「@/」 는 거의 언제나 그 프로젝트의 src 다.
    int src = (from + "/").lastIndexOf("/src/");
    if (!s.equals(spec) && src >= 0) {
      String found = pick(from.substring(0, src) + "/src/" + s);
      if (found != null) return found;
    }
    for (String ext : RESOLVE_EXTS) {
      String found = nearest(from, "/" + s + ext);
      if (found != null) return found;
    }
    return null;
  }

  /** 이름이 name 인 파일들. */
  List<String> named(String name) {
    nearest("", "/" + name);
    return byName.getOrDefault(name, List.of());
  }

  /** 이 글로 끝나는 파일 가운데 from 과 앞 경로가 가장 길게 같은 것. */
  private String nearest(String from, String suffix) {
    if (byName == null) {
      byName = new HashMap<>();
      for (String p : files.all()) byName.computeIfAbsent(p.substring(p.lastIndexOf('/') + 1), k -> new ArrayList<>()).add(p);
    }
    String best = null;
    int bestCommon = -1;
    for (String p : byName.getOrDefault(suffix.substring(suffix.lastIndexOf('/') + 1), List.of())) {
      if (!p.endsWith(suffix)) continue;
      int n = 0;
      while (n < p.length() && n < from.length() && p.charAt(n) == from.charAt(n)) n++;
      if (n > bestCommon) {
        best = p;
        bestCommon = n;
      }
    }
    return best;
  }

  private String pick(String base) {
    for (String ext : RESOLVE_EXTS) {
      if (ext.isEmpty() && FrontDoc.extension(base).isEmpty()) continue;
      if (files.text(base + ext) != null) return base + ext;
    }
    // import './order.js' 가 실제로는 order.ts 인 경우.
    if (base.endsWith(".js") && files.text(base.substring(0, base.length() - 3) + ".ts") != null) return base.substring(0, base.length() - 3) + ".ts";
    return null;
  }

  static String normal(String path) {
    List<String> out = new ArrayList<>();
    for (String p : path.split("/", -1)) {
      if (p.equals("..") && !out.isEmpty()) out.remove(out.size() - 1);
      else if (!p.equals(".") && !p.equals("..") && !(p.isEmpty() && !out.isEmpty())) out.add(p);
    }
    return String.join("/", out);
  }

  // ---------------------------------------------------------------- 값 읽기

  private static String unknown(String name) { return FrontDoc.OPEN + name + FrontDoc.CLOSE; }

  /** 식의 값들. 조건에 따라 여럿일 수 있고, 모르는 부분은 unknown(이름)이다. */
  private List<String> eval(Scope s, int from, int to, int depth) {
    if (from >= to) return List.of();
    FrontDoc c = s.code;
    if (to - from == 1 && (c.tok(from).type() == Type.STRING || c.tok(from).type() == Type.NUMBER)) return List.of(c.tok(from).text());
    if (depth > MAX_EVAL || ++steps > MAX_STEPS) return List.of(unknown(c.exprText(c.toks, from, to)));
    if (c.tok(from).name("await") || c.tok(from).name("return")) return eval(s, from + 1, to, depth);
    // x as string · x!
    for (int i = from + 1; i < to; i = c.pair[i] > i ? c.pair[i] + 1 : i + 1) {
      if (c.tok(i).name("as") || c.tok(i).name("satisfies")) return eval(s, from, i, depth);
    }
    if (c.tok(to - 1).is("!")) return eval(s, from, to - 1, depth);
    if (c.tok(from).is("(") && c.pair[from] == to - 1) return eval(s, from + 1, to - 1, depth + 1);
    int question = top(c, from, to, "?");
    if (question > 0) {
      int colon = top(c, question + 1, to, ":");
      if (colon > 0) return union(eval(s, question + 1, colon, depth + 1), eval(s, colon + 1, to, depth + 1));
    }
    for (String or : List.of("||", "??")) {
      int at = top(c, from, to, or);
      if (at > 0) return union(known(eval(s, from, at, depth + 1)), eval(s, at + 1, to, depth + 1));
    }
    if (top(c, from, to, "+") > 0) {
      List<String> out = List.of("");
      for (int[] r : c.split(from, to, "+")) {
        List<String> v = eval(s, r[0], r[1], depth + 1);
        out = product(out, r[1] - r[0] == 1 && c.tok(r[0]).type() == Type.STRING ? v : filled(v, c.exprText(c.toks, r[0], r[1])));
      }
      return out;
    }
    if (to - from == 1 && c.tok(from).type() == Type.TEMPLATE) return template(s, c.tok(from), depth);
    return primary(s, from, to, depth);
  }

  /** 모르는 값과 아는 값이 함께 있으면 아는 값만(env || "/api"). */
  private static List<String> known(List<String> values) {
    List<String> out = new ArrayList<>();
    for (String v : values) if (v.isEmpty() || v.charAt(0) != FrontDoc.OPEN || v.indexOf(FrontDoc.CLOSE) < v.length() - 1) out.add(v);
    return out;
  }

  private static int top(FrontDoc c, int from, int to, String p) {
    for (int i = from; i < to; i = c.pair[i] > i ? c.pair[i] + 1 : i + 1) if (i > from && c.tok(i).is(p)) return i;
    return -1;
  }

  private static List<String> union(List<String> a, List<String> b) {
    Set<String> out = new LinkedHashSet<>(a);
    out.addAll(b);
    List<String> list = new ArrayList<>(out);
    return list.size() > MAX_VALUES ? list.subList(0, MAX_VALUES) : list;
  }

  private static List<String> product(List<String> a, List<String> b) {
    List<String> out = new ArrayList<>();
    for (String x : a) for (String y : b) if (out.size() < MAX_VALUES) out.add(x + y);
    return out;
  }

  private List<String> template(Scope s, Tok t, int depth) {
    List<String> out = List.of("");
    for (Object part : t.parts()) {
      if (part instanceof String text) {
        out = product(out, List.of(text));
        continue;
      }
      @SuppressWarnings("unchecked") List<Tok> inner = (List<Tok>) part;
      FrontDoc code = FrontDoc.of("template.js", s.code.sourceOf(inner));
      // 템플릿 안 식의 이름은 템플릿이 있는 자리의 스코프에서 찾는다.
      int at = s.code == s.doc ? s.doc.toks.indexOf(t) : -1;
      out = product(out, filled(eval(new Scope(s.doc, code, templateArgs(s, code, at)), 0, code.toks.size(), depth + 1), code.exprText(code.toks, 0, code.toks.size())));
    }
    return out;
  }

  /** 주소 가운데 끼우는 값에서 비어 있는 것(ref("") · null)은 아직 정해지지 않은 값이라 모르는 값으로 바꾼다. */
  private static List<String> filled(List<String> values, String name) {
    Set<String> out = new LinkedHashSet<>();
    for (String v : values) out.add(EMPTY_VALUES.contains(v) ? unknown(name) : v);
    return new ArrayList<>(out);
  }

  private static final Set<String> EMPTY_VALUES = Set.of("", unknown("null"), unknown("undefined"));

  /** 템플릿 안에서 쓴 이름 가운데 그 자리에서 보이는 지역 변수를 파라미터처럼 넘긴다. */
  private Map<String, Arg> templateArgs(Scope s, FrontDoc code, int at) {
    if (at < 0) return s.args;
    Map<String, Arg> out = new HashMap<>(s.args);
    for (int i = 0; i < code.toks.size(); i++) {
      Tok t = code.tok(i);
      if (!t.name() || code.tok(i - 1).is(".") || out.containsKey(t.text())) continue;
      Def d = visible(s.doc, at, t.text());
      if (shadowed(s.doc, at, t.text(), d)) out.put(t.text(), new Arg(null, 0, 0));
      else if (d != null && enclosing(d) != null && d.key == null && !d.function) out.put(t.text(), new Arg(s, d.from, d.to));
    }
    return out;
  }

  private List<String> primary(Scope s, int from, int to, int depth) {
    FrontDoc c = s.code;
    String text = c.exprText(c.toks, from, to);
    if (c.tok(from).name("new")) {
      // new URL("/order", base)
      int open = from;
      while (open < to && !c.tok(open).is("(")) open++;
      if (!c.tok(from + 1).name("URL") || open >= to) return List.of(unknown(text));
      List<int[]> args = c.split(open + 1, Math.max(open + 1, c.pair[open]), ",");
      return args.isEmpty() ? List.of(unknown(text)) : eval(s, args.get(0)[0], args.get(0)[1], depth + 1);
    }
    if (c.tok(to - 1).is(")") && c.pair[to - 1] > from) return called(s, from, c.pair[to - 1], to, depth, text);
    if (c.tok(to - 1).is("]") && c.pair[to - 1] > from) {
      // apiUrl[type]: 아는 것이면 그 프로퍼티, 모르면 객체의 모든 주소.
      int open = c.pair[to - 1];
      // { list: url.list, one: url.one }[type] · 파라미터로 받은 객체[type]
      int[] object = c.tok(from).is("{") && c.pair[from] == open - 1 ? new int[]{from, open} : s.args.containsKey(c.tok(from).text()) ? object(s, from, open) : null;
      if (object != null) {
        Scope os = object.length > 2 ? argScope : s;
        List<String> out = List.of();
        for (String k : known(eval(s, open + 1, to - 1, depth + 1))) {
          int[] v = property(os.code, object[0], object[1], k);
          if (v != null) out = union(out, eval(os, v[0], v[1], depth + 1));
        }
        if (out.isEmpty()) {
          for (int[] p : os.code.split(object[0] + 1, object[1] - 1, ",")) {
            int at = os.code.tok(p[0] + 1).is(":") ? p[0] + 2 : p[0];
            out = union(out, eval(os, at, p[1], depth + 1));
          }
        }
        return out.isEmpty() ? List.of(unknown(text)) : out;
      }
      List<String> chain = chain(s, from, open);
      Target t = chain == null ? null : resolve(s, from, chain, depth + 1);
      if (t == null || t.def == null || !t.doc.tok(t.def.from).is("{")) return List.of(unknown(text));
      List<String> keys = eval(s, open + 1, to - 1, depth + 1);
      List<String> out = new ArrayList<>();
      for (String k : known(keys)) {
        Target m = member(t, k, depth + 1);
        if (m != null) out.addAll(valueOf(m, depth + 1));
      }
      if (out.isEmpty()) {
        for (Def x : t.doc.defs) if (x.parent == t.def && x.kind == Kind.PROPERTY && !x.function) out = union(out, valueOf(new Target(t.doc, x, t.args), depth + 1));
      }
      return out.isEmpty() ? List.of(unknown(text)) : out;
    }
    List<String> chain = chain(s, from, to);
    if (chain == null) return List.of(unknown(text));
    Arg a = s.args.get(chain.get(0));
    if (a != null) {
      if (a.scope == null) return List.of(unknown(text));
      if (chain.size() == 1) return eval(a.scope, a.from, a.to, depth + 1);
      int[] o = object(a.scope, a.from, a.to);
      if (o != null && chain.size() == 2) {
        Scope os = o.length > 2 ? argScope : a.scope;
        int[] v = property(os.code, o[0], o[1], chain.get(1));
        if (v != null) return eval(os, v[0], v[1], depth + 1);
      }
      Target of = chain.size() < 2 ? null : expression(a.scope, a.from, a.to, depth + 1);
      Target m = of == null ? null : member(of, chain.get(1), depth + 1);
      return m == null ? List.of(unknown(text)) : valueOf(m, depth + 1);
    }
    Target t = resolve(s, from, chain, 0);
    if (t == null || t.def == null) return List.of(unknown(text));
    List<String> v = valueOf(t, depth + 1);
    return v.isEmpty() ? List.of(unknown(text)) : v;
  }

  /** 정의의 값. 함수면 돌려주는 값들, 변수면 처음 값과 나중에 넣은 값들. */
  private List<String> valueOf(Target t, int depth) {
    if (depth > MAX_EVAL || !active.add(List.of(t.def, "value"))) return List.of(unknown(t.def.name));
    try {
      Scope s = t.scope();
      if (t.def.function) {
        List<String> out = List.of();
        for (int[] r : returns(t.doc, t.def)) out = union(out, eval(s, r[0], r[1], depth + 1));
        return out;
      }
      if (t.def.key != null) return List.of(unknown(t.def.name));
      List<String> out = eval(s, t.def.from, t.def.to, depth + 1);
      // ref("/order") · computed(() => "/order") · Object.freeze(…)
      if (t.def.kind == Kind.VARIABLE) {
        for (Def x : t.doc.defs) {
          if (x.kind != Kind.ASSIGNED || !x.name.equals(t.def.name) || x.nameTok < t.def.to || t.doc.tok(x.nameTok - 1).is(".")) continue;
          if (t.def.parent != null && !t.def.parent.contains(x.nameTok)) continue;
          List<String> v = eval(s, x.from, x.to, depth + 1);
          out = union(x.add ? List.of() : known(out), x.add ? union(out, product(out, v)) : v);
        }
      }
      return out;
    }
    finally {
      active.remove(List.of(t.def, "value"));
    }
  }

  /** 호출의 값: replace · concat · join 은 계산하고, 정의를 찾은 함수는 돌려주는 값, 못 찾으면 주소처럼 생긴 첫 파라미터. */
  private List<String> called(Scope s, int from, int open, int to, int depth, String text) {
    FrontDoc c = s.code;
    List<int[]> args = c.split(open + 1, to - 1, ",");
    int nameAt = open - 1;
    boolean onValue = c.tok(nameAt).name() && c.tok(nameAt - 1).is(".") && nameAt - 1 > from;
    String name = c.tok(nameAt).text();
    if (onValue) {
      switch (name) {
        case "replace", "replaceAll" -> {
          List<String> base = eval(s, from, nameAt - 1, depth + 1);
          if (args.size() < 2) return base;
          List<String> what = eval(s, args.get(0)[0], args.get(0)[1], depth + 1);
          List<String> with = filled(eval(s, args.get(1)[0], args.get(1)[1], depth + 1), what.isEmpty() ? "" : what.get(0).replaceAll("[^\\w]", ""));
          List<String> out = new ArrayList<>();
          for (String b : base) {
            for (String w : with) {
              if (out.size() < MAX_VALUES) out.add(what.size() == 1 && c.tok(args.get(0)[0]).type() == Type.STRING ? b.replace(what.get(0), w) : b);
            }
          }
          return out;
        }
        case "concat" -> {
          List<String> out = eval(s, from, nameAt - 1, depth + 1);
          for (int[] a : args) out = product(out, eval(s, a[0], a[1], depth + 1));
          return out;
        }
        case "trim", "toString", "toLowerCase", "toUpperCase", "valueOf" -> { return eval(s, from, nameAt - 1, depth + 1); }
        case "join" -> {
          if (c.tok(from).is("[") && c.pair[from] == nameAt - 2) {
            String sep = args.isEmpty() ? "," : c.tok(args.get(0)[0]).text();
            List<String> out = List.of("");
            boolean first = true;
            for (int[] r : c.split(from + 1, c.pair[from], ",")) {
              if (!first) out = product(out, List.of(sep));
              out = product(out, eval(s, r[0], r[1], depth + 1));
              first = false;
            }
            return out;
          }
        }
        default -> { }
      }
    }
    List<String> chain = chain(s, from, open);
    Target t = chain == null ? null : resolve(s, from, chain, depth + 1);
    if (t != null && t.def != null && t.def.function) {
      List<String> out = urlOrKnown(valueOf(new Target(t.doc, t.def, bind(s, t, args)), depth + 1));
      if (!out.isEmpty()) return out;
    }
    if (name.startsWith("encodeURI") || name.equals("String")) return List.of(unknown(text));
    if (name.equals("computed") || name.equals("ref") || name.equals("useMemo") || name.equals("shallowRef")) {
      if (args.isEmpty()) return List.of(unknown(text));
      int a = c.arrow(args.get(0)[0], args.get(0)[1]);
      return eval(s, a > 0 ? a + 1 : args.get(0)[0], args.get(0)[1], depth + 1);
    }
    for (int[] a : args) {
      List<String> v = urlLike(eval(s, a[0], a[1], depth + 1));
      if (!v.isEmpty()) return v;
    }
    return List.of(unknown(text));
  }

  private static List<String> urlOrKnown(List<String> values) {
    List<String> urls = urlLike(values);
    return urls.isEmpty() ? known(values) : urls;
  }

  // ---------------------------------------------------------------- 거꾸로 찾기 · 기본 주소 상수

  /** 파일에 있는 주소 식들(상수 정의 · 호출 모두). import 경로는 뺀다. */
  public List<UrlSite> urls(String path) {
    FrontDoc d = doc(path);
    if (d == null) return List.of();
    steps = 0;
    List<UrlSite> out = new ArrayList<>();
    Scope s = new Scope(d);
    for (int i = 0; i < d.toks.size(); i++) {
      if (i % 256 == 0) files.check();
      Tok t = d.tok(i);
      if (t.type() != Type.STRING && t.type() != Type.TEMPLATE || !slash(t)) continue;
      Tok before = d.tok(i - 1);
      if (before.name("from") || before.name("import") || before.is("(") && (d.tok(i - 2).name("import") || d.tok(i - 2).name("require"))) continue;
      int from = i;
      while (d.tok(from - 1).is("+") && from >= 2) {
        int start = operandStart(d, from - 2);
        if (start < 0) break;
        from = start;
      }
      int to = i + 1;
      while (d.tok(to).is("+")) {
        int k = to + 1;
        k = d.pair[k] > k ? d.pair[k] + 1 : k + 1;
        while (d.tok(k).is(".") || d.tok(k).is("(") && d.pair[k] > k) k = d.pair[k] > k ? d.pair[k] + 1 : k + 2;
        if (k > d.toks.size()) break;
        to = k;
      }
      List<String> urls = urlLike(eval(s, from, to, 0));
      if (!urls.isEmpty()) out.add(new UrlSite(t.from(), urls));
      i = Math.max(i, to - 1);
    }
    for (Tag t : d.tags) {
      for (Attr a : t.attrs()) {
        if (!d.page || !URL_ATTRS.contains(a.name().toLowerCase(Locale.ROOT)) || a.value().isBlank()) continue;
        List<Call> calls = new ArrayList<>();
        if (urlAttr(d, t, a, calls)) out.add(new UrlSite(a.from(), calls.get(0).urls()));
      }
    }
    return out;
  }

  private static boolean slash(Tok t) {
    if (t.type() == Type.STRING) return t.text().indexOf('/') >= 0;
    for (Object p : t.parts()) if (p instanceof String text && text.indexOf('/') >= 0) return true;
    return false;
  }

  /** at 에서 끝나는 피연산자(a.b.c · 문자열 · f(x))의 첫 토큰. 아니면 -1. */
  private static int operandStart(FrontDoc d, int at) {
    int k = at;
    if (d.tok(k).is(")") || d.tok(k).is("]")) {
      if (d.pair[k] < 0) return -1;
      k = d.pair[k];
      if (d.tok(k - 1).name()) k--;
      else return k;
    }
    else if (!d.tok(k).name() && d.tok(k).type() != Type.STRING && d.tok(k).type() != Type.TEMPLATE && d.tok(k).type() != Type.NUMBER) return -1;
    while (d.tok(k - 1).is(".") && d.tok(k - 2).name()) k -= 2;
    return k;
  }

  /**
   * 화면 주소에 맞는 컨트롤러 URL. 같은 뒤 경로가 여러 서버에 있으면(/app/v1/… 과 /partner/v1/…) 기본 주소 상수로 가른다:
   * 같은 상수를 쓴 다른 주소들 가운데 하나로만 맞는 것이 어느 앞 경로를 쓰는지 세어 그 앞 경로의 것을 앞에 둔다. decided 면 하나로 정한 것이다.
   */
  public record Match(List<UrlMatch.Hit> hits, boolean decided) {}

  public Match match(Call call, List<UrlMatch.Endpoint> endpoints) {
    Map<Integer, UrlMatch.Hit> all = new LinkedHashMap<>();
    boolean decided = true;
    for (String url : call.urls()) {
      List<UrlMatch.Hit> hits = sameServer(url, UrlMatch.match(url, call.http(), endpoints), endpoints);
      if (hits.size() > 1) {
        List<UrlMatch.Hit> sorted = byPrefix(url, hits, endpoints);
        if (sorted == null) decided = false;
        else hits = sorted;
      }
      for (UrlMatch.Hit h : hits) all.putIfAbsent(h.index(), h);
    }
    return new Match(new ArrayList<>(all.values()), decided);
  }

  /** 앞의 상수가 언제나 한 서버를 가리키면 다른 서버의 것은 뺀다. */
  private List<UrlMatch.Hit> sameServer(String url, List<UrlMatch.Hit> hits, List<UrlMatch.Endpoint> endpoints) {
    String name = UrlMatch.prefixName(url);
    if (name.isEmpty() || hits.isEmpty()) return hits;
    Map<String, Integer> counted = votes.computeIfAbsent(name, k -> count(k, endpoints));
    int total = 0;
    int most = 0;
    String lead = "";
    for (Map.Entry<String, Integer> e : counted.entrySet()) {
      total += e.getValue();
      if (e.getValue() > most) {
        most = e.getValue();
        lead = e.getKey();
      }
    }
    if (most < SURE_VOTES || most * 10 < total * SURE_TENTHS) return hits;
    List<UrlMatch.Hit> out = new ArrayList<>();
    for (UrlMatch.Hit h : hits) if (h.lead().equals(lead)) out.add(h);
    return out;
  }

  private static final int SURE_VOTES = 3;
  private static final int SURE_TENTHS = 9;

  /** 기본 주소 상수로 가른 것(가른 것 하나만). 가를 수 없으면 null. */
  private List<UrlMatch.Hit> byPrefix(String url, List<UrlMatch.Hit> hits, List<UrlMatch.Endpoint> endpoints) {
    String name = UrlMatch.prefixName(url);
    if (name.isEmpty()) return null;
    Map<String, Integer> counted = votes.computeIfAbsent(name, k -> count(k, endpoints));
    UrlMatch.Hit best = null;
    int most = 0;
    boolean tie = false;
    for (UrlMatch.Hit h : hits) {
      int n = counted.getOrDefault(h.lead(), 0);
      if (n > most) {
        best = h;
        most = n;
        tie = false;
      }
      else if (n == most && n > 0) tie = true;
    }
    if (best == null || tie) {
      // 하나로만 맞는 주소가 없으면 상수 이름의 낱말이 앞 경로에 있는 것을 고른다(PARTNER_PREFIX → /partner/v1).
      best = null;
      int words = 0;
      tie = false;
      for (UrlMatch.Hit h : hits) {
        int n = 0;
        for (String w : UrlMatch.words(name)) if (UrlMatch.words(h.lead()).contains(w)) n++;
        if (n > words) {
          best = h;
          words = n;
          tie = false;
        }
        else if (n == words) tie = true;
      }
      if (tie) best = null;
    }
    return best == null ? null : List.of(best);
  }

  /** 상수 name 을 앞에 쓴 주소들 가운데 컨트롤러 URL 하나로만 맞는 것의 앞 경로별 수. */
  private Map<String, Integer> count(String name, List<UrlMatch.Endpoint> endpoints) {
    Map<String, Integer> out = new HashMap<>();
    String word = name.substring(name.lastIndexOf('.') + 1);
    int seen = 0;
    int looked = 0;
    for (String p : files.withWord(word)) {
      if (seen >= MAX_VOTES || ++looked > MAX_WORD_FILES) break;
      for (UrlSite site : urls(p)) {
        for (String u : site.urls()) {
          if (!UrlMatch.prefixName(u).equals(name)) continue;
          List<UrlMatch.Hit> hits = UrlMatch.match(u, "", endpoints);
          if (hits.size() != 1 || !UrlMatch.exact(u, endpoints.get(hits.get(0).index()).url())) continue;
          out.merge(hits.get(0).lead(), 1, Integer::sum);
          seen++;
        }
      }
    }
    return out;
  }

  /** 같은 자리에서 같은 주소를 부르는 것은 하나로(먼저 찾은 짧은 길을 남긴다). */
  private static List<Call> distinct(List<Call> calls) {
    Map<String, Call> out = new LinkedHashMap<>();
    for (Call c : calls) {
      Set<String> shown = new LinkedHashSet<>();
      for (String u : c.urls()) shown.add(UrlMatch.display(u));
      String key = c.http() + " " + shown;
      Call old = out.get(key);
      if (old == null || !old.sure() && c.sure() || old.sure() == c.sure() && c.trail().size() < old.trail().size()) out.put(key, c);
    }
    // 라이브러리의 주소 만드는 함수처럼 틀림없는 호출과 주소가 같은 것은 그 호출의 한 부분이다.
    Set<String> sure = new HashSet<>();
    for (Call c : out.values()) if (c.sure()) for (String u : c.urls()) sure.add(UrlMatch.display(u));
    List<Call> list = new ArrayList<>();
    for (Call c : out.values()) {
      boolean part = !c.sure() && c.http().isEmpty();
      for (String u : c.urls()) part &= sure.contains(UrlMatch.display(u));
      if (!part) list.add(c);
    }
    return list;
  }
}
