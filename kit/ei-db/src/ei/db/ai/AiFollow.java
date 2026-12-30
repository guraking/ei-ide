package ei.db.ai;

import ei.db.front.FrontFlow;
import ei.db.front.UrlMatch;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 화면이 부르는 API → 컨트롤러 → 서비스 → 매퍼를 글만 보고 따라간다. 주석이 없어도 주소와 이름이 이어 준다.
 * 색인이 끝나기 전에 후보를 모으는 데 쓰므로 IntelliJ 클래스를 쓰지 않는다. 한 스레드에서 쓴다.
 */
final class AiFollow {
  /** 지나간 메서드 · 쿼리 하나. via: 그것을 부르는 API 의 메서드, depth: 컨트롤러가 0. */
  record Stop(Path path, String member, int line, String head, String body, String via, int depth) {}

  private static final int DEPTH = 5;
  /** 화면 하나에서 지나가는 수. */
  private static final int STOPS = 400;
  private static final int SAME_XML = 60;
  /** 이보다 많은 화면 파일에 있는 이름은 어느 것인지 가리지 못한다. 다 읽으면 화면 하나에 몇 초씩 걸린다. */
  private static final int COMMON_WORD = 12;
  private static final List<String> SERVER = List.of("java", "kt");
  private static final List<String> MAPPINGS = List.of("requestmapping", "getmapping", "postmapping", "putmapping", "deletemapping", "patchmapping");
  private static final Pattern MAPPING = Pattern.compile("@(Request|Get|Post|Put|Delete|Patch)Mapping\\b\\s*(?:\\(((?:[^()\"]++|\"[^\"]*\"|\\([^()]*\\))*+)\\))?");
  /** 주소가 아닌 속성. */
  private static final Pattern NOT_URL = Pattern.compile("\\b(?:produces|consumes|params|headers|name)\\s*=\\s*(?:\\{[^}]*}|\"[^\"]*\"|[\\w.]+)");
  private static final Pattern HTTP = Pattern.compile("RequestMethod\\.(\\w+)|\\bmethod\\s*=\\s*\\{?\\s*(GET|POST|PUT|DELETE|PATCH)");
  private static final Pattern LITERAL = Pattern.compile("\"([^\"]*)\"");
  private static final Pattern TYPE = Pattern.compile("(?m)^[^\\n*/]*\\b(?:class|interface|object)\\s+\\w+");
  /** 부르는 자리: 변수(없으면 자기 클래스)와 메서드. */
  private static final Pattern CALL = Pattern.compile("(?:(?<![\\w.])(\\w+)\\s*(?:\\?\\.|\\.|::)\\s*|(?<![\\w.]))(\\w+)(?=\\s*\\(|(?<=::\\w{1,80}))");
  private static final Pattern QUERY = Pattern.compile("\"([\\w.]*[A-Za-z]\\w*)\\.(\\w+)\"");
  private static final Pattern TYPED = Pattern.compile("\\b([A-Z]\\w*)(?:<[^<>;=()]*>)?\\s+(\\w+)\\s*[;=,)]|\\b(\\w+)\\s*:\\s*([A-Z]\\w*)");
  private static final Pattern NOTES = Pattern.compile("(?s)/\\*.*?\\*/|//[^\\n]*");

  private final AiSource source;
  private final Map<String, List<Path>> names = new HashMap<>();
  private final Map<String, Path> front = new LinkedHashMap<>();
  private final Map<Path, String> texts = new HashMap<>();
  private final Map<Path, List<AiMethods.Method>> methods = new HashMap<>();
  private final Map<Path, Map<String, String>> types = new HashMap<>();
  private final List<UrlMatch.Endpoint> endpoints = new ArrayList<>();
  /** endpoints 와 같은 자리의 컨트롤러와 메서드. */
  private final List<Object[]> owners = new ArrayList<>();
  private final FrontFlow flow;
  private final Map<Path, List<Stop>> reached = new HashMap<>();
  private final Map<String, List<UrlMatch.Hit>> matched = new HashMap<>();

  AiFollow(AiSource source) {
    this.source = source;
    for (Path p : source.files(Pattern.compile("(?i)\\.(?:java|kt|vue|[cm]?[jt]s|[jt]sx|jspf?|html?)$"))) {
      if (p.toString().matches("(?i).*\\.(?:java|kt)")) names.computeIfAbsent(base(p), k -> new ArrayList<>()).add(p);
      else front.put(slashed(p), p);
    }
    Set<Path> controllers = new LinkedHashSet<>();
    for (String m : MAPPINGS) controllers.addAll(source.with(m, SERVER, Integer.MAX_VALUE));
    for (Path p : controllers) endpoints(p);
    flow = new FrontFlow(new Sources(), List.of());
  }

  /** 화면 screen 이 부르는 API 들이 지나가는 컨트롤러 · 서비스 · 매퍼. */
  List<Stop> from(Path screen) { return reached.computeIfAbsent(screen, this::follow); }

  /** 컨트롤러 · 서비스의 메서드 member 가 지나가는 곳. */
  List<Stop> from(Path file, String member) {
    Map<String, Stop> out = new LinkedHashMap<>();
    walk(file, member, member, 0, out);
    return List.copyOf(out.values());
  }

  private List<Stop> follow(Path screen) {
    Map<String, Stop> out = new LinkedHashMap<>();
    FrontFlow.Reach reach = flow.reach(slashed(screen));
    if (reach == null) return List.of();
    for (FrontFlow.Call c : reach.found().calls()) {
      for (UrlMatch.Hit h : matched.computeIfAbsent(c.http() + " " + c.urls(), k -> flow.match(c, endpoints).hits())) {
        if (h.methodDiffers()) continue;
        Object[] owner = owners.get(h.index());
        walk((Path)owner[0], (String)owner[1], (String)owner[1], 0, out);
      }
    }
    return List.copyOf(out.values());
  }

  private void walk(Path file, String name, String via, int depth, Map<String, Stop> out) {
    if (out.containsKey(file + "#" + name)) return;
    if (depth > DEPTH || out.size() >= STOPS) {
      AiCuts.note("따라가기 깊이 " + DEPTH + " · " + STOPS + "곳", file.getFileName() + "#" + name + " 부터는 따라가지 않음 (" + via + ")");
      return;
    }
    String text = text(file);
    int end = 0;
    for (AiMethods.Method m : all(file)) {
      int from = end;
      end = m.to();
      if (!m.name().equals(name)) continue;
      out.putIfAbsent(file + "#" + name, new Stop(file, name, AiLinks.line(text, m.from()), text.substring(Math.min(from, m.from()), Math.max(m.from(), m.open() < 0 ? m.from() : m.open())), text.substring(m.from(), m.to()), via, depth));
      if (m.open() < 0) continue;
      String body = NOTES.matcher(text.substring(m.open(), m.to())).replaceAll(" ");
      Matcher c = CALL.matcher(body);
      while (c.find()) {
        String on = c.group(1);
        String to = c.group(2);
        if (on == null || on.equals("this")) {
          if (has(file, to)) walk(file, to, via, depth, out);
          continue;
        }
        String type = types(file).get(on);
        if (type != null) for (Path p : named(type, file, text)) into(p, type, to, via, depth + 1, out);
      }
      // selectList("OrderDAO.list") 처럼 글로 적은 쿼리 이름.
      Matcher q = QUERY.matcher(body);
      while (q.find()) {
        for (Path xml : source.with(q.group(1).substring(q.group(1).lastIndexOf('.') + 1), List.of("xml"), SAME_XML)) {
          if (has(xml, q.group(1) + "." + q.group(2))) walk(xml, q.group(1) + "." + q.group(2), via, depth + 1, out);
          else if (Pattern.compile("namespace\\s*=\\s*\"" + Pattern.quote(q.group(1)) + "\"").matcher(text(xml)).find()) walk(xml, q.group(2), via, depth + 1, out);
        }
      }
    }
  }

  /** 인터페이스면 구현과 매퍼 XML 로 이어 간다. */
  private void into(Path file, String type, String name, String via, int depth, Map<String, Stop> out) {
    if (has(file, name)) {
      walk(file, name, via, depth, out);
      return;
    }
    for (Path xml : source.with(type, List.of("xml"), SAME_XML)) {
      if (Pattern.compile("namespace\\s*=\\s*\"(?:[\\w.]*\\.)?" + Pattern.quote(type) + "\"").matcher(text(xml)).find()) walk(xml, name, via, depth, out);
    }
    Pattern implemented = Pattern.compile("(?:\\bimplements\\b|\\bextends\\b|:)[^{]*\\b" + Pattern.quote(type) + "\\b[^{]*\\{");
    if (Pattern.compile("\\binterface\\s+" + Pattern.quote(type) + "\\b").matcher(text(file)).find()) {
      for (Path p : source.with(type, SERVER, SAME_XML)) if (!p.equals(file) && has(p, name) && implemented.matcher(text(p)).find()) walk(p, name, via, depth, out);
    }
  }

  private boolean has(Path file, String name) {
    for (AiMethods.Method m : all(file)) if (m.name().equals(name)) return true;
    return false;
  }

  /** 변수마다 타입 이름. 소스에 있는 클래스만. */
  private Map<String, String> types(Path file) {
    return types.computeIfAbsent(file, p -> {
      Map<String, String> out = new HashMap<>();
      Matcher m = TYPED.matcher(text(p));
      while (m.find()) {
        String type = m.group(1) == null ? m.group(4) : m.group(1);
        if (names.containsKey(type)) out.putIfAbsent(m.group(1) == null ? m.group(3) : m.group(2), type);
      }
      return out;
    });
  }

  /** 이름이 같은 클래스가 여럿이면 import 한 것, 없으면 같은 폴더의 것. */
  private List<Path> named(String type, Path from, String text) {
    List<Path> all = names.get(type);
    if (all.size() == 1) return all;
    Matcher m = Pattern.compile("import\\s+([\\w.]+\\." + Pattern.quote(type) + ")\\b").matcher(text);
    String want = m.find() ? "/" + m.group(1).replace('.', '/') + "." : slashed(from.getParent()) + "/" + type + ".";
    List<Path> out = new ArrayList<>();
    for (Path p : all) if (slashed(p).contains(want)) out.add(p);
    return out;
  }

  private void endpoints(Path file) {
    String text = text(file);
    Matcher type = TYPE.matcher(text);
    int open = type.find() ? type.start() : 0;
    List<String> before = List.of("");
    Matcher top = MAPPING.matcher(text.substring(0, open));
    while (top.find()) before = urls(top.group(2));
    int end = open;
    for (AiMethods.Method m : all(file)) {
      Matcher one = MAPPING.matcher(text.substring(Math.min(end, m.from()), Math.max(m.from(), m.open())));
      end = m.to();
      while (one.find()) {
        Matcher http = HTTP.matcher(one.group(2) == null ? "" : one.group(2));
        String method = !one.group(1).equals("Request") ? one.group(1).toUpperCase(java.util.Locale.ROOT) : http.find() ? http.group(1) == null ? http.group(2) : http.group(1) : "";
        for (String a : before) for (String b : urls(one.group(2))) {
          endpoints.add(new UrlMatch.Endpoint(method, a + (b.isEmpty() || b.startsWith("/") ? "" : "/") + b));
          owners.add(new Object[]{file, m.name()});
        }
      }
    }
  }

  /** 애너테이션에 적은 주소들. 상수는 값을 모르므로 글자만 잇는다. 앞이 모자라도 뒤에서부터 맞춘다. */
  private static List<String> urls(String args) {
    if (args == null) return List.of("");
    List<String> out = new ArrayList<>();
    for (String one : NOT_URL.matcher(args).replaceAll("").split(",(?=(?:[^\"]*\"[^\"]*\")*[^\"]*$)")) {
      StringBuilder b = new StringBuilder();
      Matcher m = LITERAL.matcher(one);
      while (m.find()) b.append(m.group(1));
      if (!b.isEmpty()) out.add(b.toString());
    }
    return out.isEmpty() ? List.of("") : out;
  }

  private List<AiMethods.Method> all(Path file) { return methods.computeIfAbsent(file, p -> AiMethods.all(text(p))); }

  private String text(Path file) {
    return texts.computeIfAbsent(file, p -> {
      try {
        return AiSource.read(p);
      }
      catch (IOException e) {
        // 지금 읽을 수 없는 파일은 지나간다.
        AiCuts.note("건너뜀", "따라가다 읽지 못한 파일: " + p);
        return "";
      }
    });
  }

  private static String base(Path p) { return p.getFileName().toString().replaceFirst("\\..*", ""); }

  private static String slashed(Path p) { return p.toString().replace('\\', '/'); }

  /** 색인에 있는 화면 파일들. */
  private final class Sources implements FrontFlow.Files {
    private final Map<String, Collection<String>> holding = new HashMap<>();
    @Override public String text(String path) { return front.containsKey(path) ? AiFollow.this.text(front.get(path)) : null; }
    @Override public Collection<String> all() { return front.keySet(); }
    @Override public Collection<String> withWord(String word) { return holding.computeIfAbsent(word, this::find); }
    private Collection<String> find(String word) {
      Set<String> out = new LinkedHashSet<>();
      // 대문자로 시작하면 컴포넌트다. 그것을 쓰는 부모 화면 쪽은 보지 않는다.
      if (Character.isUpperCase(word.charAt(0))) return out;
      for (Path p : source.with(word, List.of("vue", "js", "ts", "jsx", "tsx", "mjs", "cjs", "jsp", "jspf", "html", "htm"), COMMON_WORD)) out.add(slashed(p));
      return out;
    }
    /** 「@/x」 는 그 파일이 든 src 폴더에서 본 경로다. */
    @Override public List<String> aliases(String from, String spec) {
      int src = from.lastIndexOf("/src/");
      return src > 0 && spec.matches("[@~]/.*") ? List.of(from.substring(0, src + 5) + spec.substring(2)) : List.of();
    }
    @Override public void check() {}
  }
}
