package ei.db.front;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 화면에서 읽은 주소와 컨트롤러 URL 을 뒤에서부터 맞춘다. 화면 주소는 앞부분(기본 주소 상수 · 게이트웨이 경로)을 모르거나 더 붙어 있을 수 있어서다.
 * 값을 모르는 자리는 FrontDoc.OPEN 이름 CLOSE 다. IntelliJ 클래스를 쓰지 않는다.
 */
public final class UrlMatch {
  private UrlMatch() {}

  /** 컨트롤러 URL 하나. http 는 「GET」 · 「GET · POST」 · 빈 글(정하지 않음). */
  public record Endpoint(String http, String url) {}

  /** 맞은 URL. index 는 endpoints 의 자리, score 는 높을수록 잘 맞음, lead 는 화면 주소에 없는 컨트롤러 URL 앞부분, methodDiffers 는 HTTP 방식이 다름. */
  public record Hit(int index, int score, String lead, boolean methodDiffers) {}

  private static final String UNKNOWN = "[" + FrontDoc.OPEN + "][^" + FrontDoc.CLOSE + "]*" + FrontDoc.CLOSE;
  private static final Pattern UNKNOWN_PART = Pattern.compile(UNKNOWN);
  private static final Pattern PLACE = Pattern.compile("\\{(\\w*)}|(?<=/):(\\w+)");
  private static final Pattern HOST = Pattern.compile("^(?:[a-zA-Z][\\w+.-]*:)?//[^/]+");
  /** 컨트롤러 URL 의 {변수} · 와일드카드. {id:[0-9]{3}} 처럼 안에 괄호가 한 겹 든 것까지. */
  private static final Pattern VARIABLE = Pattern.compile("\\$?\\{(?:[^{}]|\\{[^{}]*})*}|\\*+");
  private static final String ANY_DEPTH = "**";
  /** 화면 자원 · 문서 파일. 이런 주소는 API 가 아니다. */
  private static final Pattern STATIC_FILE = Pattern.compile("(?i).*\\.(?:js|mjs|ts|tsx|jsx|vue|css|scss|less|png|jpe?g|gif|svg|ico|woff2?|ttf|html?|json|map|md)$");
  /** 주소처럼 빗금이 든 다른 글: MIME · 날짜 형식. */
  private static final Pattern NOT_URL = Pattern.compile("(?i)^(?:application|text|image|audio|video|font|multipart)/[\\w.+*-]+.*|^[ymdhs./: -]+$|^\\d+(?:/\\d+)*$");
  private static final Pattern WORD = Pattern.compile("[A-Za-z가-힣]");

  private static final int LITERAL = 10;
  private static final int VARIABLE_FIT = 4;
  private static final int UNKNOWN_FIT = 2;
  private static final int EXTRA_FRONT = 1;
  private static final int METHOD_DIFFERS = 1000;

  /** 화면 주소에서 서버 이름 · 쿼리스트링 · 해시를 뺀 경로. 글로 적은 자리({id} · /:id)도 모르는 값으로 바꾼다. */
  static String path(String url) {
    String s = PLACE.matcher(HOST.matcher(url.strip()).replaceFirst("")).replaceAll(FrontDoc.OPEN + "$1$2" + FrontDoc.CLOSE);
    int depth = 0;
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (c == FrontDoc.OPEN) depth++;
      else if (c == FrontDoc.CLOSE) depth--;
      else if (depth == 0 && (c == '?' || c == '#')) return s.substring(0, i);
    }
    return s;
  }

  /** API 주소로 볼 만한 글이면 true: 빗금이 있고 글자 마디가 있고, 파일 · MIME · 날짜 · 문장이 아니다. */
  static boolean isUrlLike(String value) {
    if (value.length() > 400 || value.indexOf('<') >= 0 || value.startsWith(".") || value.startsWith("@")) return false;
    String p = path(value);
    if (p.indexOf('/') < 0 || NOT_URL.matcher(value).matches()) return false;
    String literal = UNKNOWN_PART.matcher(p).replaceAll("");
    if (literal.indexOf(' ') >= 0 || !WORD.matcher(literal).find() || STATIC_FILE.matcher(p).matches()) return false;
    return !literalSegments(p).isEmpty();
  }

  static List<String> segments(String path) {
    List<String> out = new ArrayList<>();
    StringBuilder b = new StringBuilder();
    boolean unknown = false;
    for (int i = 0; i <= path.length(); i++) {
      char c = i < path.length() ? path.charAt(i) : '/';
      if (c == FrontDoc.OPEN) unknown = true;
      if (c == FrontDoc.CLOSE) unknown = false;
      if (c == '/' && (!unknown || i == path.length())) {
        if (!b.isEmpty()) out.add(b.toString());
        b.setLength(0);
      }
      else b.append(c);
    }
    return out;
  }

  /** 모르는 자리가 없는 마디들. */
  public static List<String> literalSegments(String path) {
    List<String> out = new ArrayList<>();
    for (String s : segments(path(path))) if (s.indexOf(FrontDoc.OPEN) < 0) out.add(s);
    return out;
  }

  /** 주소 맨 앞에 있는 모르는 값의 이름(기본 주소 상수). 없으면 빈 글. */
  static String prefixName(String url) {
    Matcher m = UNKNOWN_PART.matcher(url);
    return m.find() && m.start() == 0 ? m.group().substring(1, m.group().length() - 1) : "";
  }

  /** 화면에 보일 글: 모르는 자리는 {이름}. */
  public static String display(String url) {
    StringBuilder b = new StringBuilder();
    for (char c : url.toCharArray()) b.append(c == FrontDoc.OPEN ? '{' : c == FrontDoc.CLOSE ? '}' : c);
    return b.toString();
  }

  /**
   * url(HTTP 방식 http, 모르면 빈 글)에 맞는 컨트롤러 URL 들을 잘 맞는 차례로. 가장 잘 맞은 점수의 것만 남기고, 방식까지 맞는 것이 있으면 방식이 다른 것은 뺀다.
   */
  public static List<Hit> match(String url, String http, List<Endpoint> endpoints) {
    List<String> call = segments(path(url));
    List<Hit> all = new ArrayList<>();
    int best = Integer.MIN_VALUE;
    for (int i = 0; i < endpoints.size(); i++) {
      Endpoint e = endpoints.get(i);
      Hit h = one(call, e.url(), i);
      if (h == null) continue;
      if (!sameMethod(http, e.http())) h = new Hit(i, h.score() - METHOD_DIFFERS, h.lead(), true);
      best = Math.max(best, h.score());
      all.add(h);
    }
    List<Hit> out = new ArrayList<>();
    for (Hit h : all) if (h.score() == best) out.add(h);
    return out;
  }

  private static boolean sameMethod(String http, String of) {
    if (http.isEmpty() || of.isEmpty()) return true;
    for (String m : of.split(" · ")) if (m.equalsIgnoreCase(http)) return true;
    return false;
  }

  private static Hit one(List<String> callAll, String endpoint, int index) {
    List<String> end = segments(endpoint);
    List<String> call = new ArrayList<>(callAll);
    // 맨 앞의 통째로 모르는 마디는 기본 주소다. 몇 마디인지 알 수 없어 뺀다.
    while (!call.isEmpty() && whole(call.get(0))) call.remove(0);
    // 앞이 「{BASE}order」 처럼 붙어 있으면 뒤 글자를 마디로 본다.
    if (!call.isEmpty() && call.get(0).charAt(0) == FrontDoc.OPEN) {
      String rest = UNKNOWN_PART.matcher(call.get(0)).replaceFirst("");
      if (rest.indexOf(FrontDoc.OPEN) < 0) call.set(0, rest);
    }
    // 「/**」 로 끝나는 컨트롤러는 그 앞까지만 맞으면 된다.
    if (!end.isEmpty() && end.get(end.size() - 1).equals(ANY_DEPTH)) {
      end = end.subList(0, end.size() - 1);
      while (call.size() > end.size() && !end.isEmpty() && fit(call.get(call.size() - 1), end.get(end.size() - 1), false) < LITERAL) call.remove(call.size() - 1);
    }
    Hit direct = tail(call, end, index, 0);
    if (direct != null) return direct;
    // 맨 끝의 모르는 마디는 쿼리스트링이나 비어 있을 수 있는 값일 수 있다.
    if (call.size() > 1 && whole(call.get(call.size() - 1))) return tail(call.subList(0, call.size() - 1), end, index, UNKNOWN_FIT);
    return null;
  }

  private static Hit tail(List<String> call, List<String> end, int index, int penalty) {
    int common = Math.min(call.size(), end.size());
    if (common == 0) return null;
    int score = -penalty;
    int literals = 0;
    for (int k = 1; k <= common; k++) {
      int f = fit(call.get(call.size() - k), end.get(end.size() - k), k == 1);
      if (f < 0) return null;
      if (f >= LITERAL) literals++;
      score += f;
    }
    if (literals == 0) return null;
    for (int k = 0; k < call.size() - common; k++) score -= EXTRA_FRONT;
    StringBuilder lead = new StringBuilder();
    for (int k = 0; k < end.size() - common; k++) {
      lead.append('/').append(end.get(k));
      // 판 번호 · 설정값 자리(/{version} · /${api.prefix})는 없는 것으로 본다.
      if (!VARIABLE.matcher(end.get(k)).matches()) score -= EXTRA_FRONT;
    }
    return new Hit(index, score, lead.toString(), false);
  }

  /** 정해진 마디가 모두 컨트롤러 URL 에 그 글자대로 있으면 true. 「/order/gone」 이 「/order/{id}」 에 맞은 것은 아니다. */
  static boolean exact(String url, String endpoint) {
    List<String> call = literalSegments(url);
    return segments(endpoint).containsAll(call);
  }

  private static boolean whole(String segment) { return segment.indexOf(FrontDoc.OPEN) < 0 ? segment.isEmpty() : UNKNOWN_PART.matcher(segment).replaceAll("").isEmpty(); }

  /** 화면 마디와 컨트롤러 마디가 맞는 정도. 안 맞으면 -1. last 면 뒤에 쿼리스트링이 붙었을 수 있다. */
  private static int fit(String call, String end, boolean last) {
    boolean holes = end.indexOf('{') >= 0 || end.indexOf('*') >= 0;
    boolean variable = holes && VARIABLE.matcher(end).matches();
    if (whole(call)) return variable ? VARIABLE_FIT : UNKNOWN_FIT;
    if (variable) return UNKNOWN_FIT + 1;
    if (call.equals(end)) return LITERAL;
    // 「order-{type}」 · 「{name}.json」 처럼 일부만 정해진 마디.
    if (last && call.startsWith(end) && call.length() > end.length() && call.charAt(end.length()) == FrontDoc.OPEN) return LITERAL;
    if (call.indexOf(FrontDoc.OPEN) >= 0) {
      String fixed = VARIABLE.matcher(end).replaceAll("x");
      return Pattern.matches(regex(call, UNKNOWN_PART), fixed) ? VARIABLE_FIT + 1 : -1;
    }
    return holes && VARIABLE.matcher(end).find() && Pattern.matches(regex(end, VARIABLE), call) ? VARIABLE_FIT + 1 : -1;
  }

  private static String regex(String text, Pattern hole) {
    StringBuilder b = new StringBuilder();
    Matcher m = hole.matcher(text);
    int at = 0;
    while (m.find()) {
      b.append(Pattern.quote(text.substring(at, m.start()))).append("[^/]*");
      at = m.end();
    }
    return b.append(Pattern.quote(text.substring(at))).toString();
  }

  /** 거꾸로 찾기에서 믿을 만한 맞음이면 true: 컨트롤러 URL 을 다 덮었거나, 기본 주소 상수가 앞에 있거나, 글자 마디가 둘 이상 맞음. */
  public static boolean solid(String url, Hit h) {
    return !h.methodDiffers() && (h.lead().isEmpty() || !prefixName(url).isEmpty() || literalSegments(url).size() >= 2);
  }

  /** 이름(BASE_URL · partnerPrefix)을 이루는 낱말들(소문자). */
  static List<String> words(String name) {
    List<String> out = new ArrayList<>();
    for (String w : name.replaceAll("([a-z0-9])([A-Z])", "$1 $2").split("[^A-Za-z0-9]+")) {
      if (w.length() > 1) out.add(w.toLowerCase(Locale.ROOT));
    }
    return out;
  }
}
