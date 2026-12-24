package ei.db.front;

import ei.db.front.FixSpot.Kind;
import ei.db.front.FixSpot.Side;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 화면 쪽의 고칠 수 있는 곳들: 라벨 · 필드가 있는 화면 파일과, 시작한 곳에서 API 호출까지 거쳐 간 함수 · 태그. IntelliJ 클래스를 쓰지 않는다. */
public final class FrontSpots {
  private FrontSpots() {}

  /** 화면 쪽 한 곳과 그 자리. */
  public record Spot(String path, int offset, FixSpot spot) {}

  /** 시작한 화면이 import 로 쓰는 컴포넌트를 따라가는 깊이 · 파일 수. */
  private static final int MAX_LEVELS = 3;
  private static final int MAX_FILES = 60;
  private static final int NEAR_LINES = 5;

  /** start 와 그 화면이 쓰는 컴포넌트 파일들(가까운 차례). */
  static List<FrontDoc> screens(FrontFlow flow, String start) {
    Map<String, FrontDoc> out = new LinkedHashMap<>();
    List<FrontDoc> level = new ArrayList<>();
    FrontDoc first = flow.doc(start);
    if (first != null) level.add(first);
    for (int depth = 0; depth <= MAX_LEVELS && !level.isEmpty(); depth++) {
      List<FrontDoc> next = new ArrayList<>();
      for (FrontDoc d : level) {
        if (out.size() >= MAX_FILES) return new ArrayList<>(out.values());
        if (out.putIfAbsent(d.path, d) != null) continue;
        Set<String> specs = new LinkedHashSet<>();
        for (FrontDoc.Import i : d.imports.values()) specs.add(i.spec());
        for (String spec : specs) {
          String p = flow.path(d.path, spec);
          FrontDoc c = p == null || out.containsKey(p) ? null : flow.doc(p);
          // 글을 그리는 파일만. api · composable 은 거쳐 간 함수로 나온다.
          if (c != null && !c.tags.isEmpty()) next.add(c);
        }
      }
      level = next;
    }
    return new ArrayList<>(out.values());
  }

  /** calls 까지 거쳐 간 곳들과 라벨이 있는 화면 파일들. labels 에는 화면의 「라벨 → 필드」 를 더한다. */
  public static List<Spot> of(FrontFlow flow, String start, List<FrontFlow.Call> calls, Map<String, Set<String>> labels) {
    Map<String, Spot> out = new LinkedHashMap<>();
    for (FrontDoc d : screens(flow, start)) {
      Map<String, Set<String>> own = FixRank.labels(d);
      own.forEach((l, f) -> labels.computeIfAbsent(l, k -> new LinkedHashSet<>()).addAll(f));
      if (own.isEmpty() && !d.path.equals(start)) continue;
      StringBuilder b = new StringBuilder();
      if (!own.isEmpty()) b.append("항목(라벨 = 필드):\n");
      own.forEach((l, f) -> b.append(l).append(" = ").append(String.join(", ", f)).append('\n'));
      out.put(d.path, new Spot(d.path, 0, new FixSpot(Kind.SCREEN, file(d.path), "", Side.NONE, null, b.append(d.text).toString(), 0)));
    }
    for (FrontFlow.Call c : calls) {
      boolean inFunction = false;
      for (FrontFlow.Site s : c.trail()) inFunction |= flow.doc(s.path()) != null && function(flow.doc(s.path()), s.offset()) != null;
      for (int i = 0; i < c.trail().size(); i++) {
        FrontFlow.Site s = c.trail().get(i);
        FrontDoc d = flow.doc(s.path());
        if (d == null) continue;
        String key = s.path() + ":" + s.offset();
        if (out.containsKey(key)) continue;
        String source = function(d, s.offset());
        if (source == null) {
          source = tag(d, s.offset());
          // 함수를 부르기만 하는 버튼은 고칠 곳이 아니다. 태그 안에서 바로 부르는 것(폼 전송 · onclick 의 $.ajax)만 적는다.
          if (source != null && inFunction) continue;
        }
        // 호출한 줄은 앞의 함수 안에 이미 있다.
        if (source == null && i > 0) continue;
        if (source == null) source = near(d.text, s.offset());
        out.put(key, new Spot(s.path(), s.offset(), new FixSpot(Kind.SCRIPT, file(s.path()) + " · " + s.name(), comment(d.text, s.offset()), Side.NONE, null, source, 0)));
      }
    }
    return new ArrayList<>(out.values());
  }

  private static String file(String path) { return path.substring(path.lastIndexOf('/') + 1); }

  /** offset 이 이름인 함수의 글. 아니면 null. */
  private static String function(FrontDoc d, int offset) {
    for (FrontDoc.Def x : d.defs) {
      if (d.tok(x.nameTok).from() != offset || x.to <= x.from) continue;
      int end = d.tok(x.to - 1).to();
      int from = d.text.lastIndexOf('\n', offset) + 1;
      return end > offset ? d.text.substring(from, Math.min(end, d.text.length())) : null;
    }
    return null;
  }

  /** offset 의 태그(또는 그 어트리뷰트를 담은 태그)의 글. 아니면 null. */
  private static String tag(FrontDoc d, int offset) {
    FrontDoc.Tag in = null;
    for (FrontDoc.Tag t : d.tags) {
      if (t.from() > offset) break;
      if (offset < t.openEnd()) in = t;
    }
    return in == null ? null : d.text.substring(in.from(), Math.min(in.end(), d.text.length()));
  }

  private static String near(String text, int offset) {
    int from = offset;
    int to = offset;
    for (int i = 0; i <= NEAR_LINES && from > 0; i++) from = text.lastIndexOf('\n', from - 1);
    for (int i = 0; i <= NEAR_LINES && to >= 0; i++) to = text.indexOf('\n', to + 1);
    return text.substring(Math.max(0, from), to < 0 ? text.length() : to);
  }

  /** 함수 바로 위 주석의 첫 줄. 없으면 빈 글. */
  static String comment(String text, int offset) {
    int line = text.lastIndexOf('\n', Math.max(0, offset - 1)) + 1;
    String before = text.substring(0, line).stripTrailing();
    if (before.endsWith("*/")) {
      int open = before.lastIndexOf("/*");
      return open < 0 ? "" : firstLine(before.substring(open + 2, before.length() - 2));
    }
    String last = before.substring(before.lastIndexOf('\n') + 1).strip();
    return last.startsWith("//") ? firstLine(last.substring(2)) : "";
  }

  /** 주석 안의 첫 글 줄(별표 · 빈칸 뺌). 없으면 빈 글. */
  public static String firstLine(String comment) {
    for (String l : comment.split("\\R")) {
      String s = l.strip().replaceFirst("^[*/\\s]+", "").strip();
      if (!s.isEmpty() && !s.startsWith("@")) return s;
    }
    return "";
  }

  /** 다른 파일을 가리키는 자리. owner 는 그 파일의 경로, 프로젝트에 없는 것(npm 패키지 · 전역 컴포넌트)이면 빈 글. */
  public record Ref(int from, int to, String owner) {}

  /** 파일 글에서 import 한 이름 · import 경로 · import 없이 쓰는 컴포넌트 태그의 자리들. */
  public static List<Ref> refs(FrontFlow flow, String path) {
    FrontDoc d = flow.doc(path);
    List<Ref> out = new ArrayList<>();
    if (d == null) return out;
    Set<String> known = new LinkedHashSet<>();
    for (Map.Entry<String, FrontDoc.Import> e : d.imports.entrySet()) {
      String target = flow.path(path, e.getValue().spec());
      String owner = target == null ? "" : target;
      String tag = key(e.getKey());
      known.add(tag);
      for (Pattern p : List.of(Pattern.compile("(?<=['\"`])" + Pattern.quote(e.getValue().spec()) + "(?=['\"`])"), word(e.getKey()), word(e.getValue().name()))) {
        Matcher m = p.matcher(d.text);
        while (m.find()) out.add(new Ref(m.start(), m.end(), owner));
      }
      tags(d, t -> key(t).equals(tag), owner, out);
    }
    tags(d, t -> (t.indexOf('-') > 0 || Character.isUpperCase(t.charAt(0))) && !known.contains(key(t)), "", out);
    return out;
  }

  private static Pattern word(String name) { return Pattern.compile("(?<![\\w$-])" + Pattern.quote(name) + "(?![\\w$-])"); }

  private static String key(String component) { return component.replace("-", "").toLowerCase(Locale.ROOT); }

  private static void tags(FrontDoc d, Predicate<String> which, String owner, List<Ref> out) {
    Set<String> names = new LinkedHashSet<>();
    for (FrontDoc.Tag t : d.tags) if (!t.name().isEmpty() && which.test(t.name())) names.add(t.name());
    for (String n : names) {
      Matcher m = Pattern.compile("(?<=</?)" + Pattern.quote(n) + "(?![\\w-])").matcher(d.text);
      while (m.find()) out.add(new Ref(m.start(), m.end(), owner));
    }
  }
}
