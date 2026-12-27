package ei.db.mybatis;

import ei.db.ai.AiLinks;
import ei.db.ai.AiMarkdown;
import ei.db.front.AiEdits;
import ei.db.front.FrontCheck;
import ei.db.front.FrontLinks;
import ei.db.front.Hunks;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * AI 가 고칠 곳만 적은 답을 원본에 끼워, 완성된 쿼리 · 메서드로 바꾼다. 원본에서 빠진 것도 찾는다. IntelliJ 클래스를 쓰지 않는다.
 */
public final class AnswerWhole {
  private AnswerWhole() {}

  /**
   * 원본이 될 수 있는 글. 새 것부터 준다.
   *
   * @param path   파일이면 그 경로, 대화에 붙인 글이면 null
   * @param answer AI 의 앞 답인가. 이어서 고칠 때 자리를 찾는 데만 쓰고, 바뀐 줄과 빠진 것은 원본과 견준다
   */
  public record Source(String name, @Nullable String path, String text, boolean answer) {}

  /** 화면에 보일 완성된 코드 하나. was 는 고치기 전 글, source 는 끼운 원본(통째로 쓴 답이면 -1). */
  public record Piece(String code, String was, int source) {}

  /**
   * @param text   조각을 완성된 코드로 바꾼 답
   * @param after  원본마다 고친 뒤의 글. 안 고친 원본은 null
   * @param lost   원본에서 빠지거나 달라진 것
   * @param failed 원본에서 자리를 찾지 못한 조각
   */
  public record Result(String text, List<Piece> pieces, List<String> after, List<String> lost, List<String> failed) {
    /** 다시 물을 것의 수. */
    public int problems() {
      int n = failed.size();
      for (String l : lost) if (!FrontLinks.soft(l)) n += FrontLinks.count(l);
      return n;
    }
  }

  private static final Pattern SQL_HEAD = Pattern.compile("(?im)^\\s*(?:SELECT|WITH|INSERT|UPDATE|DELETE|MERGE)\\b");
  /** 붙인 쿼리 뒤에 이어 쓴 말. */
  private static final Pattern TALK = Pattern.compile("(?:\\n[ \\t]*(?:[가-힣][^\\n;()=]*)?)+$");
  /** 묶음을 빼면 비는 코드 블록과 「전」 「후」 만 남는 줄. */
  private static final Pattern EMPTY_FENCE = Pattern.compile("(?m)^[ \\t]*```[^\\n`]*\\n\\s*```[ \\t]*(?:\\n|$)");
  private static final Pattern LABEL = Pattern.compile("(?m)^[ \\t]*(?:#+\\s*)?\\**(?:변경\\s*|수정\\s*)?(?:전|후|전\\s*/\\s*후)\\**\\s*[:：]?\\**[ \\t]*\\n");
  /** 메서드 밖을 고쳤을 때 앞뒤로 같이 보일 줄 수. */
  private static final int AROUND = 3;
  /** 이보다 긴 선언은 바뀐 줄과 앞뒤 줄만 보인다. */
  private static final int LONG_LINES = 150;
  private static final String VARIABLE = "=";
  private static final String HOLE = "\u0000";

  /** 대화에 붙인 글에서 쿼리만. 쿼리가 없으면 빈 글. */
  public static String pasted(String message) {
    if (!AnswerMerge.parts(MapperDoc.parse(MapperPart.whole(message, null))).isEmpty()) return MapperPart.whole(message, null);
    Matcher m = SQL_HEAD.matcher(message);
    return m.find() ? TALK.matcher(message.substring(m.start())).replaceFirst("").strip() : "";
  }

  public static Result of(String answer, List<Source> sources, String talk) { return of(answer, sources, talk, Set.of()); }

  /** talk 는 질문과 앞 대화. 여러 쿼리에 같은 줄이 있으면 여기나 답에 id 가 나온 쿼리를 고친다. fresh 는 새 파일의 코드들로, 비슷한 원본과 견주지 않는다. */
  public static Result of(String answer, List<Source> sources, String talk, Set<String> fresh) {
    // 코드에서 만든 묶음마다 고칠 파일, 자리를 찾지 못한 코드.
    Map<Integer, String> files = new HashMap<>();
    List<String> unplaced = new ArrayList<>();
    // 살펴본 코드마다, 그것이 통째로 다시 쓴 화면 파일의 경로.
    Map<String, String> wholes = new HashMap<>();
    String said = AnswerFront.edits(answer.replace("\r", ""), sources, fresh, talk, files, wholes, unplaced);
    List<String> now = new ArrayList<>();
    for (Source s : sources) now.add(s.text());
    List<String> failed = new ArrayList<>();
    // 원본마다 고친 메서드, 메서드 밖을 고친 곳.
    Map<Integer, Set<String>> units = new LinkedHashMap<>();
    Map<Integer, List<Piece>> outside = new LinkedHashMap<>();
    // 묶음마다 이미 넣은 파일.
    Map<String, Set<String>> seen = new HashMap<>();
    StringBuilder left = new StringBuilder();
    int from = 0;
    int last = -1;
    for (int[] b : AiEdits.blocks(said)) {
      String block = said.substring(b[0], b[1]);
      left.append(said, from, b[0]);
      int before = from;
      from = b[1];
      String told = said.substring(before, b[0]);
      Set<String> only = new LinkedHashSet<>();
      if (files.containsKey(b[0])) only.add(files.get(b[0]));
      // 같은 묶음을 또 썼으면 다른 파일을 말한 때만 넣는다.
      else if (seen.containsKey(block)) for (Source s : sources) if (s.path() != null && mentioned(told, s.name())) only.add(s.path());
      if (seen.containsKey(block)) {
        only.removeAll(seen.get(block));
        if (only.isEmpty()) continue;
      }
      int put = place(block, told, last, only, sources, now, talk + "\n" + said, units, outside);
      Set<String> done = seen.computeIfAbsent(block, x -> new LinkedHashSet<>());
      if (put >= 0) {
        last = put;
        if (sources.get(put).path() != null) done.add(sources.get(put).path());
        left.append(HOLE);
      }
      else {
        failed.add(block);
        left.append(shown(block, left.toString()));
      }
    }
    left.append(said.substring(from));
    if (AiEdits.marked(left.toString())) failed.add("끝까지 쓰지 않았거나 모양이 틀린 묶음");

    List<Piece> pieces = new ArrayList<>();
    List<String> after = new ArrayList<>();
    Set<String> lost = new LinkedHashSet<>();
    StringBuilder made = new StringBuilder();
    int first = 0;
    for (int k = 0; k < sources.size(); k++) {
      Source s = sources.get(k);
      boolean same = now.get(k).equals(s.text());
      after.add(same ? null : now.get(k));
      if (same) continue;
      Source base = base(s, sources);
      List<Piece> own = pieces(base, now.get(k), k, units.getOrDefault(k, Set.of()));
      own.addAll(outside.getOrDefault(k, List.of()));
      for (Piece p : own) made.append(label(s, p)).append("\n```").append(lang(s, p.code())).append('\n').append(p.code()).append("\n```\n");
      if (pieces.isEmpty()) first = k;
      pieces.addAll(own);
      if (base.answer() && base.path() == null) for (Piece p : own) lost.addAll(query(p.code(), sources, null, wholes, talk, answer, fresh));
      else if (s.path() == null) lost.addAll(raw(s.text(), now.get(k)));
      else lost.addAll(AnswerLoss.of(s.name(), base.text(), now.get(k), talk + "\n" + answer, fresh));
    }
    String text = left.toString().strip();
    if (left.indexOf(HOLE) >= 0) {
      int end = left.lastIndexOf(HOLE);
      // 완성된 코드는 마지막 묶음이 있던 자리에 놓는다. 묶음이 코드 블록 안이었으면 그 블록 뒤다.
      String head = left.substring(0, end).replace(HOLE, "");
      String tail = left.substring(end + 1);
      boolean open = fenced(head);
      if (open) {
        int close = tail.indexOf("```");
        int cut = close < 0 ? tail.length() : tail.indexOf('\n', close) < 0 ? tail.length() : tail.indexOf('\n', close) + 1;
        head += tail.substring(0, cut);
        tail = tail.substring(cut);
      }
      head = clean(head).stripTrailing();
      // 코드 위에 파일 이름을 다시 적으므로 AI 가 묶음 바로 위에 적은 이름은 뺀다.
      String named = head.substring(head.lastIndexOf('\n') + 1).replaceAll("[`*#:\\s]", "");
      if (!pieces.isEmpty() && !named.isEmpty() && named.substring(named.lastIndexOf('/') + 1).equals(sources.get(first).name())) head = head.substring(0, Math.max(0, head.lastIndexOf('\n'))).stripTrailing();
      text = head + "\n\n" + made.toString().strip() + "\n" + (tail.isBlank() ? "" : "\n" + clean(tail));
      text = text.strip();
    }
    for (AiMarkdown.Block b : AiMarkdown.parse(said)) if (b.code() && !AiEdits.marked(b.text()) && !fresh.contains(b.text())) lost.addAll(query(b.text(), sources, pieces, wholes, talk, answer, fresh));
    List<String> loose = pieces.isEmpty() && failed.isEmpty() && fresh.isEmpty() ? AnswerFront.loose(said, sources) : List.of();
    failed.addAll(loose.isEmpty() ? unplaced : loose);
    return new Result(text, pieces, after, List.copyOf(lost), failed);
  }

  /** 앞 답(was)에서 더 고친 글(now)을 완성된 코드로 보인다. 바뀐 줄은 원본(originals)과 견준다. 셋은 같은 차례다. */
  public static Result more(List<Source> originals, List<String> was, List<String> now) {
    List<Piece> pieces = new ArrayList<>();
    StringBuilder made = new StringBuilder();
    for (int k = 0; k < originals.size(); k++) {
      Source s = originals.get(k);
      Map<Integer, Set<String>> units = new HashMap<>();
      Map<Integer, List<Piece>> outside = new HashMap<>();
      // 떨어져 있는 곳을 하나로 묶지 않게 뒤에서부터 한 곳씩 넣어 본다.
      List<String> lines = new ArrayList<>(List.of(was.get(k).split("\n", -1)));
      String[] to = now.get(k).split("\n", -1);
      List<Hunks.Change> changes = PlanRun.changes(was.get(k), now.get(k));
      for (int i = changes.size() - 1; i >= 0; i--) {
        Hunks.Change c = changes.get(i);
        String before = String.join("\n", lines);
        lines.subList(c.fromA(), c.toA()).clear();
        lines.addAll(c.fromA(), List.of(to).subList(c.fromB(), c.toB()));
        touched(before, String.join("\n", lines), k, s, units, outside);
      }
      List<Piece> own = pieces(s, now.get(k), k, units.getOrDefault(k, Set.of()));
      own.addAll(outside.getOrDefault(k, List.of()));
      for (Piece p : own) made.append(label(s, p)).append("\n```").append(lang(s, p.code())).append('\n').append(p.code()).append("\n```\n");
      pieces.addAll(own);
    }
    return new Result(made.toString().strip(), pieces, now, List.of(), List.of());
  }

  private static final Pattern PARTS = Pattern.compile("(?s)^[ \\t]*<{5,}[^\\n]*\\n(.*?)(?:^|\\n)[ \\t]*={5,}[ \\t]*\\n(.*?)(?:^|\\n)?[ \\t]*>{5,}[^\\n]*$");

  /** 넣지 못한 묶음을 「- 바꿀 줄」 「+ 바꾼 줄」 로. before 가 코드 블록 안에서 끝났으면 블록을 새로 열지 않는다. */
  private static String shown(String block, String before) {
    Matcher m = PARTS.matcher(block.strip());
    if (!m.matches()) return block;
    StringBuilder b = new StringBuilder();
    if (!m.group(1).isBlank()) for (String l : m.group(1).split("\n")) b.append("- ").append(l).append('\n');
    if (!m.group(2).isBlank()) for (String l : m.group(2).split("\n")) b.append("+ ").append(l).append('\n');
    return fenced(before) ? b.toString() : "\n```diff\n" + b + "```\n";
  }

  /** 코드 블록이 열린 채 끝나는가. */
  private static boolean fenced(String text) { return text.lines().filter(l -> l.strip().startsWith("```")).count() % 2 == 1; }

  /** 앞 답으로 고친 파일이면 그 파일의 지금 글. */
  private static Source base(Source s, List<Source> sources) {
    if (s.answer() && s.path() != null) for (Source o : sources) if (!o.answer() && s.path().equals(o.path())) return o;
    return s;
  }

  private static String clean(String text) { return LABEL.matcher(EMPTY_FENCE.matcher(text).replaceAll("")).replaceAll("").replaceAll("\\n{3,}", "\n\n").strip(); }

  /**
   * 묶음 하나를 원본에 넣는다. told 는 앞 묶음과 이 묶음 사이의 설명, last 는 앞 묶음을 넣은 원본.
   * only 가 비지 않았으면 그 경로의 파일에만 넣는다. 넣은 원본을, 넣지 못했으면 -1 을 돌려준다.
   * 여러 파일에 같은 줄이 있으면 told 에 이름이 나온 파일에만 넣고, 어느 파일인지 모르면 넣지 않는다.
   */
  private static int place(String block, String told, int last, Set<String> only, List<Source> sources, List<String> now, String talk, Map<Integer, Set<String>> units, Map<Integer, List<Piece>> outside) {
    // 파일마다 하나(앞 답으로 고친 글이 먼저). 대화에 붙인 글은 path 가 없어 저마다 하나다.
    Map<String, Integer> fits = new LinkedHashMap<>();
    Map<Integer, String> to = new HashMap<>();
    for (int k = 0; k < now.size(); k++) {
      String key = sources.get(k).path() == null ? "#" + k : sources.get(k).path();
      if (fits.containsKey(key) || !only.isEmpty() && !only.contains(key)) continue;
      AiEdits.Result r = AiEdits.piece(now.get(k), block);
      String text = r.failed().isEmpty() ? r.text() : within(now.get(k), block, talk);
      if (text == null) continue;
      fits.put(key, k);
      to.put(k, text);
    }
    int k = only.size() == 1 && fits.size() == 1 ? fits.values().iterator().next() : choose(block, told, last, sources, List.copyOf(fits.values()));
    if (k < 0) return -1;
    String was = now.get(k);
    if (to.get(k).equals(was)) return k;
    now.set(k, to.get(k));
    if (!MapperDoc.isMapperText(was) && sources.get(k).path() != null) touched(was, to.get(k), k, sources.get(k), units, outside);
    return k;
  }

  private static int choose(String block, String told, int last, List<Source> sources, List<Integer> fits) {
    if (fits.isEmpty()) return -1;
    // 붙인 쿼리를 고쳐 달라는 질문이면 그것이 맨 앞에 있다.
    if (fits.get(0) == 0 && sources.get(0).path() == null && !sources.get(0).answer()) return 0;
    boolean other = false;
    // 묶음에 가까운 줄부터. 한 줄에 여러 파일이 나오면 어느 것인지 모른다.
    List<String> lines = told.lines().toList();
    for (int n = lines.size() - 1; n >= 0 && !other; n--) {
      Set<String> named = new LinkedHashSet<>();
      int found = -1;
      for (int k = 0; k < sources.size(); k++) {
        if (sources.get(k).path() == null || !mentioned(lines.get(n), sources.get(k).name())) continue;
        // 고치지 않고 설명만 한 화면 파일은 고칠 파일이 아니다.
        other |= fits.contains(k) || !FrontCheck.reads(sources.get(k).name()) || AnswerFront.aims(lines.get(n), sources.get(k).path(), block, sources);
        if (fits.contains(k) && named.add(sources.get(k).path())) found = k;
      }
      if (named.size() == 1) return found;
    }
    if (!other && last >= 0) for (int k : fits) if (sources.get(k).path() != null && sources.get(k).path().equals(sources.get(last).path())) return k;
    List<Integer> files = new ArrayList<>();
    for (int k : fits) if (sources.get(k).path() != null) files.add(k);
    if (files.size() > 1) return -1;
    // 다른 파일을 고친다고 하고 흔한 한 줄만 적었으면, 그 줄이 우연히 있는 파일에 넣지 않는다.
    if (other && searched(block) < 2) return -1;
    return files.isEmpty() ? fits.get(0) : files.get(0);
  }

  /** 줄에 파일 이름이나 확장자 뺀 이름이 있는가. */
  static boolean mentioned(String line, String file) {
    int dot = file.lastIndexOf('.');
    String name = dot > 0 ? Pattern.quote(file.substring(0, dot)) + "(?:" + Pattern.quote(file.substring(dot)) + ")?" : Pattern.quote(file);
    return Pattern.compile("(?<![\\w$])" + name + "(?![\\w$]|\\.(?:java|xml|vue|jspf?|html?|css|scss|less|json|[cm]?[jt]sx?)(?!\\w))").matcher(line).find();
  }

  /** SEARCH 에 적은, 빈 줄이 아닌 줄 수. */
  private static int searched(String block) {
    Matcher m = PARTS.matcher(block.strip());
    return m.matches() ? (int)m.group(1).lines().filter(l -> !l.isBlank()).count() : 0;
  }

  /** 여러 쿼리에 같은 줄이 있을 때: talk 에 id 가 나온 쿼리 가운데 하나에만 들어가면 거기에 넣는다. */
  private static @Nullable String within(String text, String block, String talk) {
    String found = null;
    for (MapperDoc.Node n : AnswerMerge.parts(MapperDoc.parse(text)).values()) {
      if (!Pattern.compile("(?<![\\w$])" + Pattern.quote(n.attr("id")) + "(?![\\w$])").matcher(talk).find()) continue;
      int start = text.lastIndexOf('\n', n.start) + 1;
      AiEdits.Result r = AiEdits.piece(text.substring(start, n.end), block);
      if (!r.failed().isEmpty() || r.applied() == 0) continue;
      if (found != null) return null;
      found = text.substring(0, start) + r.text() + text.substring(n.end);
    }
    return found;
  }

  /** 자바 · 화면에서 방금 바뀐 자리의 메서드를 적어 둔다. 메서드 밖이면 그 줄들과 앞뒤 줄을 적는다. */
  private static void touched(String was, String to, int k, Source s, Map<Integer, Set<String>> units, Map<Integer, List<Piece>> outside) {
    String[] a = was.split("\n", -1);
    String[] b = to.split("\n", -1);
    int head = 0;
    while (head < Math.min(a.length, b.length) && a[head].equals(b[head])) head++;
    int tail = 0;
    while (tail < Math.min(a.length, b.length) - head && a[a.length - 1 - tail].equals(b[b.length - 1 - tail])) tail++;
    int first = head;
    while (first < b.length - tail - 1 && b[first].isBlank()) first++;
    int offset = AiLinks.offset(to, Math.min(first, b.length - 1) + 1);
    int last = AiLinks.offset(to, Math.max(first, b.length - tail - 1) + 1);
    // 그리드 칼럼 · 상수처럼 메서드가 아닌 선언은 그 선언을 통째로 보인다.
    String variable = FrontCheck.variable(s.name(), to, offset, last, LONG_LINES);
    if (variable != null) {
      units.computeIfAbsent(k, x -> new LinkedHashSet<>()).add(VARIABLE + variable);
      return;
    }
    List<int[]> all = AiLinks.units(to, script(s));
    for (int u = 0; u < all.size(); u++) {
      if (all.get(u)[0] > offset || last >= all.get(u)[1]) continue;
      units.computeIfAbsent(k, x -> new LinkedHashSet<>()).add(keys(to).get(u));
      return;
    }
    outside.computeIfAbsent(k, x -> new ArrayList<>()).add(new Piece(lines(b, head - AROUND, b.length - tail + AROUND), lines(a, head - AROUND, a.length - tail + AROUND), k));
  }

  private static String lines(String[] all, int from, int to) {
    List<String> some = List.of(all).subList(Math.max(0, from), Math.min(all.length, to));
    int indent = Integer.MAX_VALUE;
    for (String l : some) if (!l.isBlank()) indent = Math.min(indent, l.length() - l.stripLeading().length());
    List<String> out = new ArrayList<>();
    for (String l : some) out.add(l.length() < indent ? "" : l.substring(indent));
    while (!out.isEmpty() && out.get(0).isBlank()) out.remove(0);
    return String.join("\n", out).stripTrailing();
  }

  private static List<Piece> pieces(Source s, String to, int k, Set<String> units) {
    List<Piece> out = new ArrayList<>();
    Map<String, MapperDoc.Node> was = AnswerMerge.parts(MapperDoc.parse(s.text()));
    if (!was.isEmpty() || MapperDoc.isMapperText(s.text())) {
      AnswerMerge.parts(MapperDoc.parse(to)).forEach((key, n) -> {
        MapperDoc.Node old = was.get(key);
        String code = cut(to, n.start, n.end);
        String before = old == null ? "" : cut(s.text(), old.start, old.end);
        if (!code.equals(before)) out.add(new Piece(code, before, k));
      });
      return out;
    }
    if (s.path() == null) {
      out.add(new Piece(to.stripTrailing(), s.text(), k));
      return out;
    }
    List<String> names = keys(to);
    List<String> had = keys(s.text());
    List<int[]> all = AiLinks.units(to, script(s));
    List<int[]> old = AiLinks.units(s.text(), script(s));
    for (String key : units) {
      if (key.startsWith(VARIABLE)) {
        String code = statement(s, to, key);
        if (!code.isEmpty()) out.add(new Piece(code, statement(s, s.text(), key), k));
        continue;
      }
      int u = names.indexOf(key);
      if (u < 0) continue;
      String code = cut(to, all.get(u)[0], all.get(u)[1]);
      int at = had.indexOf(key);
      int[] o = at < 0 ? null : old.get(at);
      String before = o == null ? "" : cut(s.text(), o[0], o[1]);
      if (!code.equals(before)) out.add(new Piece(code, before, k));
    }
    return out;
  }

  private static String statement(Source s, String text, String key) {
    int[] at = FrontCheck.statement(s.name(), text, key.substring(VARIABLE.length()));
    return at == null ? "" : cut(text, at[0], at[1]);
  }

  /** 메서드 이름과 같은 이름 가운데 몇 번째인지. */
  private static List<String> keys(String text) {
    List<String> names = AiLinks.methods(text);
    List<String> out = new ArrayList<>();
    for (int k = 0; k < names.size(); k++) out.add(names.get(k) + "#" + Collections.frequency(names.subList(0, k), names.get(k)));
    return out;
  }

  private static boolean script(Source s) { return !s.name().endsWith(".java") && !s.name().endsWith(".xml"); }

  /** 줄 앞 들여쓰기만큼 당긴 글. */
  private static String cut(String text, int start, int end) {
    int from = text.lastIndexOf('\n', Math.max(0, start - 1)) + 1;
    boolean alone = start >= from && text.substring(from, start).isBlank();
    return lines(text.substring(alone ? from : start, end).replaceFirst("^\\s*\\n", "").split("\n", -1), 0, Integer.MAX_VALUE);
  }

  private static String label(Source s, Piece p) {
    List<String> names = AiLinks.methods(p.code());
    Matcher id = Pattern.compile("^<\\w+[^>]*?\\bid\\s*=\\s*\"([^\"]+)\"").matcher(p.code());
    String name = id.find() ? id.group(1) : names.isEmpty() ? "" : names.get(0);
    if (s.path() == null) return name.isEmpty() ? "" : "\n`" + name + "`";
    // index.js 만으로는 어느 폴더의 것인지 모른다.
    String file = s.name().startsWith("index.") ? s.path().replaceFirst("^.*/([^/]+/[^/]+)$", "$1") : s.name();
    return "\n`" + file + (name.isEmpty() ? "" : " · " + name) + "`";
  }

  private static String lang(Source s, String code) {
    if (code.startsWith("<") && (s.path() == null || s.name().endsWith(".xml"))) return "xml";
    return s.path() == null ? "sql" : s.name().substring(s.name().lastIndexOf('.') + 1);
  }

  /** 통째로 쓴 쿼리나 화면 파일을 원본과 견준다. pieces 가 있으면 화면에 바뀐 줄을 보이게 원본을 더한다. wholes 에 없는 코드는 줄이 가장 많이 남은 파일과 견준다. */
  private static List<String> query(String code, List<Source> sources, @Nullable List<Piece> pieces, Map<String, String> wholes, String talk, String answer, Set<String> fresh) {
    List<String> out = new ArrayList<>();
    Map<String, MapperDoc.Node> said = AnswerMerge.parts(MapperDoc.parse(MapperPart.whole(code, null)));
    if (!said.isEmpty() && code.contains("<")) {
      String whole = MapperPart.whole(code, null);
      said.forEach((key, n) -> {
        for (Source s : sources) {
          MapperDoc.Node old = s.answer() ? null : AnswerMerge.parts(MapperDoc.parse(s.text())).get(key);
          if (old == null) continue;
          String is = whole.substring(n.start, n.end);
          String was = s.text().substring(old.start, old.end);
          if (!is.endsWith("</" + n.name + ">") && !is.endsWith("/>")) out.add(n.attr("id") + " 을(를) 끝까지 쓰지 않았다");
          else out.addAll(AnswerLoss.of(n.attr("id"), was, is, s.text(), said.size() == 1 ? s.text().replace(was, is) : whole));
          if (pieces != null && said.size() == 1) pieces.add(new Piece(code, cut(s.text(), old.start, old.end), -1));
          return;
        }
      });
      return out;
    }
    String path = wholes.get(code.strip());
    List<Source> full = sources.stream().filter(s -> !s.answer() && s.path() != null && (wholes.containsKey(code.strip()) ? s.path().equals(path) : script(s) && wholeFile(s.name(), s.text(), code, talk))).toList();
    Source file = full.isEmpty() ? null : AnswerFront.closest(full, code, 1);
    for (Source s : sources) {
      if (s.answer()) continue;
      boolean page = s == file;
      boolean sql = s.path() == null && SQL_HEAD.matcher(code).find() && AnswerLoss.alike(s.text(), code);
      if (!page && !sql) continue;
      out.addAll(page ? AnswerLoss.of(s.name(), s.text(), code, talk + "\n" + answer, fresh) : raw(s.text(), code));
      if (pieces != null) pieces.add(new Piece(code, s.text().stripTrailing(), page ? sources.indexOf(s) : -1));
      break;
    }
    return out;
  }

  /** 대화에 붙인 쿼리. 문장 태그가 없으면 글 전체를 하나로 본다. */
  private static List<String> raw(String before, String after) {
    return MapperDoc.isMapperText(before) ? AnswerLoss.of("pasted.xml", before, after) : AnswerLoss.of(null, before, after, before, after);
  }

  /** 파일을 처음부터 끝까지 다시 쓴 글인가. 첫 줄 위에 파일 이름 · 새 import 를 더 썼거나 template · script 의 차례를 바꾼 것도 받는다. */
  static boolean wholeFile(String name, String text, String code, String talk) {
    if (code.length() * 2 < text.length() || AiEdits.omitted(text, code)) return false;
    String first = head(text);
    if (first.isEmpty()) return false;
    return (sameHead(text, code) || code.lines().anyMatch(l -> l.strip().equals(first)) && AnswerFront.kept(text, code)) && AnswerFront.ends(name, text, code, talk);
  }

  /** 첫 줄이 같은가. */
  static boolean sameHead(String text, String code) { return head(text).equals(head(code)); }

  private static String head(String text) { return text.strip().lines().findFirst().orElse("").strip(); }

  /** 매퍼에서 바뀐 쿼리마다 완성된 글. 매퍼가 아니면 null. */
  static @Nullable List<Hunks.Hunk> statements(String before, String after) {
    if (!MapperDoc.isMapperText(before) || !MapperDoc.isMapperText(after)) return null;
    List<Hunks.Hunk> out = new ArrayList<>();
    Map<String, MapperDoc.Node> was = AnswerMerge.parts(MapperDoc.parse(before));
    AnswerMerge.parts(MapperDoc.parse(after)).forEach((key, n) -> {
      MapperDoc.Node old = was.get(key);
      String code = cut(after, n.start, n.end);
      String from = old == null ? "" : cut(before, old.start, old.end);
      if (!code.equals(from)) out.add(new Hunks.Hunk(n.attr("id"), AiLinks.line(before, old == null ? before.length() : old.start), new Hunks.Side(from, 0, 0), new Hunks.Side(code, 0, 0), true));
    });
    return out;
  }

  /** 견준 것을 짚어 한 번 더 묻는 글. */
  public static String again(Result r, List<Source> sources) {
    StringBuilder b = new StringBuilder("[Moa 확인] 위 답을 원본과 비교했다.\n");
    if (!r.failed().isEmpty()) {
      b.append("아래 묶음은 원본에서 자리를 찾지 못했거나 여러 곳이다. 묶음 바로 앞에 고치는 파일 이름과 쿼리 id 를 적고, SEARCH 에는 원본에 있는 줄을 빈칸까지 그대로, 한 곳만 맞게 앞뒤 줄까지 적는다.\n");
      for (String f : r.failed()) {
        b.append(f.strip()).append("\n---\n");
        for (Source s : sources) {
          String near = AiEdits.nearest(s.text(), f.replaceFirst("(?s)^\\s*<{5,}[^\\n]*\\n", ""));
          if (near.isEmpty()) continue;
          b.append(s.name()).append(" 에서 비슷한 줄이다. 앞의 「숫자: 」 는 줄 번호라 SEARCH 에 적지 않는다.\n").append(near).append("---\n");
          break;
        }
      }
    }
    List<String> lost = new ArrayList<>(r.lost());
    List<String> wrong = new ArrayList<>(lost);
    wrong.removeIf(l -> !FrontLinks.broken(l));
    lost.removeAll(wrong);
    if (!lost.isEmpty()) b.append("원본에 있던 것이 빠지거나 달라졌다. 요청에 꼭 필요해서 바꾼 것이 아니면 원본대로 둔다.\n- ").append(String.join("\n- ", lost)).append('\n');
    if (!wrong.isEmpty()) b.append("프로젝트의 소스 · DTO 와 맞지 않는다. 이름을 지어내지 말고 받은 소스에 있는 이름으로 고친다. 새로 필요한 것이면 그 파일도 같이 고친다.\n- ").append(String.join("\n- ", wrong)).append('\n');
    return b.append("원본에서 바꿀 곳만 묶음으로 처음부터 모두 다시 쓴다. 전체를 다시 쓰지 않는다. 설명은 앞 답과 같게 짧게 쓴다. 앞 답에 새 파일이 있었으면 「새 파일: 경로」 와 코드 블록으로 모두 다시 쓴다.\n").append(CHANGE).toString();
  }

  /** 있는 코드를 고쳐 달라는 질문 뒤에 붙이는, 답의 모양. */
  public static final String CHANGE = """

      [고치는 꼴] 있는 쿼리 · 자바 · 화면 코드를 고칠 때는 전체를 다시 쓰지 않는다. 바꿀 곳만 아래 묶음으로 쓰면 Moa 가 원본에 끼워 완성된 코드로 보여 준다.
      <<<<<<< SEARCH
      원본에서 바꿀 줄들(빈칸 · 주석까지 그대로, 그 자리를 찾을 만큼만)
      =======
      바꾼 줄들
      >>>>>>> REPLACE
      - 묶음마다 바로 앞에 파일 이름과 쿼리 id 나 메서드, 무엇을 왜 바꾸는지 한 줄을 쓴다(예: `파일이름.java` 의 `메서드`: …). 고칠 곳이 여럿이면 묶음을 여러 번 쓴다. 「전」 「후」 로 나눠 보이지 않는다.
      - 짧게 「속도 개선」 「에러 고쳐줘」 라고만 해도 요청에 필요한 줄만 바꾼다. 결과로 나오는 행과 값은 그대로여야 한다.
      - 쿼리: 조회 칼럼과 그 식 · 테이블 별칭 · 상수 값 · <if> 같은 태그와 조건 · #{파라미터} · 주석은 원본 그대로 둔다. 매퍼 XML 에 쓰는 부등호는 <![CDATA[<=]]> 처럼 감싼다.
      - 자바 · 화면: 주석 · 어노테이션 · import · 태그의 속성과 이벤트 · style 은 요청에 없으면 그대로 둔다. 새로 쓰는 클래스의 import 도 묶음으로 넣는다.
      - 새로 넣을 때는 넣을 자리의 앞 줄을 SEARCH 에 적고, REPLACE 에 그 줄과 새 줄을 함께 쓴다.
      - 원본에 없는 새 쿼리는 묶음 없이 코드 블록 하나에 전부 쓴다.
      - 새 파일은 코드 블록 바로 앞 줄에 「새 파일: 경로/이름.확장자」 를 적고, 파일마다 코드 블록 하나에 처음부터 끝까지 줄이지 않고 쓴다. Moa 가 그 자리에 만든다.
      - 새 화면 · 새 기능이면 돌아가는 데 필요한 파일을 빠짐없이 쓴다: DTO · 매퍼 인터페이스 · 매퍼 XML · 서비스 · 컨트롤러 · API · 화면 · 라우터. 폴더 · 이름 · 어노테이션 · 응답 모양 · 공통 컴포넌트는 받은 비슷한 기능의 소스를 그대로 따른다. 이미 있는 파일에 더할 것은 묶음으로 쓴다.
      """;
}
