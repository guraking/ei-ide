package ei.db.front;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** 주소로 컨트롤러를 못 찾은 API 를 이름으로 찾는다: partnerBidAncListApi → PartnerBidAncController 의 목록 메서드. IntelliJ 클래스를 쓰지 않는다. */
public final class NameGuess {
  /** 컨트롤러 이름으로 볼 만한 가장 적은 낱말 수. 하나(Bid)면 엉뚱한 것이 걸린다. */
  private static final int LEAST_WORDS = 2;
  private static final Set<String> VERBS = Set.of("get", "fetch", "select", "search", "find", "load", "save", "insert", "update", "delete", "remove", "post", "put", "call", "req", "request", "do", "use", "on", "handle", "create", "add");
  private static final Set<String> TAILS = Set.of("api", "apis", "service", "request", "fetch", "url", "async", "action", "store", "index", "js", "ts");
  private static final List<String> SUFFIXES = List.of("Controller", "RestController", "ApiController", "Api", "Resource");

  private NameGuess() {}

  /** names(함수 이름 · 파일 이름)에서 짐작한 컨트롤러 클래스 이름들, 가장 그럴듯한 것부터. */
  public static List<String> controllers(List<String> names) {
    Set<String> out = new LinkedHashSet<>();
    for (String name : names) {
      List<String> words = core(name);
      for (int n = words.size(); n >= LEAST_WORDS; n--) {
        StringBuilder b = new StringBuilder();
        for (String w : words.subList(0, n)) b.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
        for (String s : SUFFIXES) out.add(b + s);
      }
    }
    return List.copyOf(out);
  }

  /** controller 의 메서드 methods 가운데 name 의 나머지 낱말과 가장 많이 겹치는 것들. 겹치는 것이 없으면 모두. */
  public static List<String> methods(String name, String controller, List<String> methods) {
    List<String> want = new ArrayList<>(UrlMatch.words(name));
    want.removeAll(TAILS);
    want.removeAll(UrlMatch.words(controller));
    List<String> best = new ArrayList<>();
    int most = 0;
    for (String m : methods) {
      List<String> has = UrlMatch.words(m);
      int n = 0;
      for (String w : want) if (has.contains(w)) n++;
      if (n == 0 || n < most) continue;
      if (n > most) best.clear();
      most = n;
      best.add(m);
    }
    return best.isEmpty() ? List.copyOf(methods) : best;
  }

  /** 앞의 동사와 뒤의 Api · Service 를 뺀 낱말들. */
  private static List<String> core(String name) {
    List<String> words = new ArrayList<>(UrlMatch.words(name));
    while (!words.isEmpty() && TAILS.contains(words.get(words.size() - 1))) words.remove(words.size() - 1);
    while (!words.isEmpty() && (VERBS.contains(words.get(0)) || TAILS.contains(words.get(0)))) words.remove(0);
    return words;
  }
}
