package ei.db.mybatis;

import com.intellij.util.diff.Diff;
import com.intellij.util.diff.FilesTooBigForDiffException;
import ei.db.ai.AiCuts;
import ei.db.ai.AiPrompt;
import ei.db.ai.AiLinks;
import ei.db.ai.AiMarkdown;
import ei.db.front.AiEdits;
import ei.db.front.FrontCheck;
import ei.db.front.FrontLinks;
import ei.db.front.Hunks;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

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

  /** 바뀐 줄 묶음들. 너무 커서 견주지 못하면 빈 목록. */
  public static List<Hunks.Change> changes(String before, String after) {
    List<Hunks.Change> out = new ArrayList<>();
    try {
      for (Diff.Change c = Diff.buildChanges(before, after); c != null; c = c.link) out.add(new Hunks.Change(c.line0, c.line0 + c.deleted, c.line1, c.line1 + c.inserted));
    }
    catch (FilesTooBigForDiffException e) {
      return List.of();
    }
    return out;
  }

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
    String said = AnswerFront.edits(conditions(AiEdits.headed(answer), sources), sources, fresh, talk, files, wholes, unplaced);
    List<String> now = new ArrayList<>();
    for (Source s : sources) now.add(s.text());
    List<String> failed = new ArrayList<>();
    // 원본마다 고친 메서드, 메서드 밖을 고친 곳.
    Map<Integer, Set<String>> units = new LinkedHashMap<>();
    Map<Integer, List<Piece>> outside = new LinkedHashMap<>();
    // 묶음마다 이미 넣은 파일.
    Map<String, Set<String>> seen = new HashMap<>();
    // 묶음마다 이미 넣은 쿼리 · 메서드. 원본의 차례와 key.
    Map<String, Set<String>> spots = new HashMap<>();
    String prose = prose(said);
    StringBuilder left = new StringBuilder();
    // 원본마다 AI 가 묶음 바로 위에 적은 설명 줄. 완성된 코드 위에 파일별로 다시 놓는다.
    Map<Integer, List<String>> notes = new HashMap<>();
    Set<Integer> turns = new LinkedHashSet<>();
    int from = 0;
    int last = -1;
    // 앞의 묶음이 코드 블록 안에서 끝났는가.
    boolean inside = false;
    for (int[] b : AiEdits.blocks(said)) {
      String block = said.substring(b[0], b[1]);
      left.append(said, from, b[0]);
      int before = from;
      from = b[1];
      String told = said.substring(before, b[0]);
      // 앞의 코드 블록 안에 적은 파일 이름은 그 코드를 말한 것이다.
      boolean odd = fenced(told);
      told = FENCED.matcher(inside ? told.replaceFirst("(?m)^[ \\t]*+```.*+", "") : told).replaceAll("");
      inside ^= odd;
      Set<String> only = new LinkedHashSet<>();
      if (files.containsKey(b[0])) only.add(files.get(b[0]));
      // 같은 묶음을 또 썼으면 다른 파일을 말한 때만 넣는다.
      else if (seen.containsKey(block)) for (Source s : sources) if (s.path() != null && AnswerFront.mentioned(told, s.path(), sources)) only.add(s.path());
      if (seen.containsKey(block)) {
        List<Integer> rest = only.isEmpty() ? fits(block, sources, now) : List.of();
        List<Integer> layer = rest.isEmpty() ? null : role(lastLine(told), sources, rest);
        if (layer == null) layer = role(told, sources, rest);
        if (layer != null && layer.size() == 1) only.add(sources.get(layer.get(0)).path());
        // 앞의 묶음을 넣은 파일에 아직 안 넣었으면, 모아 다시 보인다는 말이 없는 한 그 파일의 것이다.
        String near = last < 0 ? null : sources.get(last).path();
        if (only.isEmpty() && layer == null && near != null && !seen.get(block).contains(near) && !AGAIN.matcher(lastLine(told)).find() && AiEdits.find(now.get(last), block)[0] >= 0) only.add(near);
        boolean known = !only.isEmpty();
        only.removeAll(seen.get(block));
        if (only.isEmpty()) {
          int put = repeat(block, told, sources, now, spots.get(block), units, outside);
          // 새 설명을 적었는데 어디인지 모르고 아직 안 넣은 파일에도 그 줄이 있거나, 말한 계층의 파일에 그 줄이 없다.
          if (put == -1 && !known && tells(lastLine(told)) && (layer != null && layer.isEmpty() || rest.stream().anyMatch(k -> !seen.get(block).contains(sources.get(k).path())))) put = ELSEWHERE;
          if (put >= 0) {
            last = put;
            noted(left, sources.get(put), notes.computeIfAbsent(put, x -> new ArrayList<>()));
            turns.add(put);
            left.append(HOLE);
          }
          else if (put == ELSEWHERE) {
            failed.add(block);
            left.append(shown(block, left.toString()));
          }
          continue;
        }
      }
      int put = place(block, told, last, only, sources, now, talk, said, prose, spots.computeIfAbsent(block, x -> new LinkedHashSet<>()), units, outside);
      Set<String> done = seen.computeIfAbsent(block, x -> new LinkedHashSet<>());
      if (put >= 0) {
        last = put;
        if (sources.get(put).path() != null) done.add(sources.get(put).path());
        noted(left, sources.get(put), notes.computeIfAbsent(put, x -> new ArrayList<>()));
        turns.add(put);
        left.append(HOLE);
      }
      else {
        failed.add(block);
        left.append(shown(block, left.toString()));
      }
    }
    left.append(said.substring(from));
    if (AiEdits.marked(left.toString())) failed.add("끝까지 쓰지 않았거나 모양이 틀린 묶음");

    // 코드 블록에 통째로 쓴 쿼리 · 조각들.
    List<AiMarkdown.Block> blocks = new ArrayList<>(AiMarkdown.parse(said));
    for (int k = blocks.size() - 1; k > 0; k--) if (replaced(blocks, k)) blocks.remove(k);
    blocks.removeIf(b -> !b.code() || AiEdits.marked(b.text()) || fresh.contains(b.text()));
    String written = blocks.stream().map(AiMarkdown.Block::text).filter(c -> !written(c).isEmpty()).map(AnswerWhole::bare).collect(Collectors.joining("\n"));
    Map<Source, String> put = new HashMap<>();
    Function<Source, String> all = s -> put.computeIfAbsent(s, x -> merged(now.get(sources.indexOf(x)), written, sources, true));
    List<Piece> pieces = new ArrayList<>();
    List<String> after = new ArrayList<>();
    Set<String> lost = new LinkedHashSet<>();
    StringBuilder made = new StringBuilder();
    int first = 0;
    for (int k = 0; k < sources.size(); k++) after.add(now.get(k).equals(sources.get(k).text()) ? null : now.get(k));
    // 파일은 AI 가 고친 차례로 보인다.
    for (int k = 0; k < sources.size(); k++) turns.add(k);
    for (int k : turns) {
      Source s = sources.get(k);
      if (after.get(k) == null) continue;
      Source base = base(s, sources);
      List<Piece> own = pieces(base, now.get(k), k, units.getOrDefault(k, Set.of()));
      own.addAll(outside.getOrDefault(k, List.of()));
      // 새 조각 · 쿼리는 코드 블록에 따로 쓴다.
      String full = MapperDoc.isMapperText(s.text()) ? merged(now.get(k), written, sources, false) : now.get(k);
      // 파일마다 제목 · 무엇을 바꾸는지 · 코드를 한 묶음으로 보인다.
      boolean titled = !own.isEmpty() && s.path() != null;
      List<String> notesOf = new ArrayList<>(titled ? notes.getOrDefault(k, List.of()) : List.of());
      StringBuilder codes = new StringBuilder();
      String at = "";
      // 제목에 파일 이름을 적었으면 코드 위에는 쿼리 · 메서드 이름만 적는다.
      for (Piece p : own) {
        String name = label(new Source(s.name(), null, s.text(), s.answer()), p, sources);
        // 설명 줄이 이미 그 이름으로 시작하면 코드 위에 또 적지 않는다.
        int noted = -1;
        if (!name.isEmpty()) for (int t = 0; t < notesOf.size() && noted < 0; t++) if (notesOf.get(t).startsWith(name.strip())) noted = t;
        // 코드가 여럿이면 어느 것인지 보이게 코드마다 이름을 적는다.
        if (own.size() > 1) noted = -1;
        else if (noted >= 0) name = "";
        else if (name.isEmpty() && own.size() == 1) noted = notesOf.size() - 1;
        // 저장한 답에서도 어디를 고치는지 보이게 원본 파일에서 처음 달라지는 줄을 적는다. 새로 넣는 조각 · 대화에 붙인 글은 줄이 정해지지 않아 적지 않는다.
        int line = s.path() == null ? 0 : changed(s.text(), p);
        // 이름을 적은 설명 줄이 있으면 줄 번호도 그 줄 끝에 붙인다. 숫자만 따로 떨어진 줄을 만들지 않는다.
        if (line > 0 && noted >= 0) notesOf.set(noted, notesOf.get(noted) + " (" + line + "줄)");
        else if (line > 0 && name.isEmpty() && own.size() == 1) at = " (" + line + "줄)";
        else if (line > 0) name = name.isEmpty() ? "\n`" + line + "줄부터`" : name.substring(0, name.length() - 1) + " · " + line + "줄`";
        codes.append(name).append("\n```").append(lang(s, p.code())).append('\n').append(p.code()).append("\n```\n");
      }
      if (titled) {
        made.append("\n### ").append(titled(s, sources)).append(at).append('\n');
        for (String note : notesOf) made.append("- ").append(note).append('\n');
      }
      made.append(codes);
      if (pieces.isEmpty()) first = k;
      pieces.addAll(own);
      if (base.answer() && base.path() == null) for (Piece p : own) lost.addAll(query(p.code(), x -> merged(x.text(), p.code() + "\n" + written, sources, true), sources, null, wholes, talk, answer, fresh));
      else if (s.path() == null) lost.addAll(raw(s.text(), full, said(talk, answer)));
      else lost.addAll(AnswerLoss.of(s.name(), base.text(), full, talk + "\n" + answer, moved(k, sources, now, fresh, prose + "\n" + talk)));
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
      if (!pieces.isEmpty() && notes.getOrDefault(first, List.of()).isEmpty() && !named.isEmpty() && named.substring(named.lastIndexOf('/') + 1).equals(sources.get(first).name())) head = head.substring(0, Math.max(0, head.lastIndexOf('\n'))).stripTrailing();
      text = head + "\n\n" + made.toString().strip() + "\n" + (tail.isBlank() ? "" : "\n" + clean(tail));
      text = text.strip();
    }
    for (AiMarkdown.Block b : blocks) {
      int size = pieces.size();
      lost.addAll(query(b.text(), all, sources, pieces, wholes, talk, answer, fresh));
      if (pieces.size() > size) text = headed(text, b.text(), pieces.get(size).was(), sources);
    }
    List<String> loose = pieces.isEmpty() && failed.isEmpty() && fresh.isEmpty() ? AnswerFront.loose(said, sources) : List.of();
    failed.addAll(loose.isEmpty() ? unplaced : loose);
    for (String c : clauses(said, sources, now, written)) if (!failed.contains(c)) failed.add(c);
    return new Result(text, pieces, after, List.copyOf(lost), failed);
  }

  /** 통째로 쓴 code 가 어느 파일의 것인지 앞의 말에 없으면 파일 제목을 넣은 답. was 는 그 파일에 있던 글이다. */
  private static String headed(String text, String code, String was, List<Source> sources) {
    List<Source> in = sources.stream().filter(s -> s.path() != null && !s.answer() && !spots(s.text(), was).isEmpty()).toList();
    if (in.size() != 1) return text;
    Matcher m = CODE.matcher(text);
    for (int last = 0; m.find(); last = m.end()) {
      if (!m.group(1).strip().equals(code.strip())) continue;
      if (mentioned(text.substring(last, m.start()), in.get(0).name())) return text;
      return text.substring(0, m.start()).stripTrailing() + "\n\n### " + titled(in.get(0), sources) + "\n\n" + text.substring(m.start());
    }
    return text;
  }

  /** 쿼리 일부만 적은 코드의 시작: 쉼표 · AND · ORDER BY 나 동적 태그. */
  private static final Pattern CLAUSE = Pattern.compile("(?i)\\s*+(?:,|(?:AND|OR|WHERE|HAVING|(?:ORDER|GROUP)\\s++BY|(?:LEFT|RIGHT|INNER|OUTER|CROSS|FULL)\\s|JOIN)\\b|<(?:if|choose|where|trim|foreach)\\b)");

  /** 바로 위 줄에서 받은 매퍼나 쿼리를 고친다고 하고 쿼리 일부만 적었는데, 고친 글(now)에도 통째로 쓴 쿼리(written)에도 없는 코드들. */
  private static List<String> clauses(String said, List<Source> sources, List<String> now, String written) {
    List<String> out = new ArrayList<>();
    List<AiMarkdown.Block> blocks = AiMarkdown.parse(said);
    for (int k = 1; k < blocks.size(); k++) {
      AiMarkdown.Block b = blocks.get(k);
      if (!b.code() || blocks.get(k - 1).code() || !List.of("sql", "xml").contains(AiMarkdown.extension(b.lang())) || !CLAUSE.matcher(b.text()).lookingAt() || AiEdits.marked(b.text())) continue;
      String line = lastLine(blocks.get(k - 1).text());
      if (!AnswerFront.CHANGES.matcher(line).find() || Stream.concat(now.stream(), Stream.of(written)).anyMatch(t -> AnswerFront.has(t, b.text()))) continue;
      if (sources.stream().anyMatch(s -> s.path() != null && MapperDoc.isMapperText(s.text()) && (mentioned(line, s.name()) || !named(units(s.text()), line, NAMED).isEmpty()))) out.add(b.text());
    }
    return out;
  }

  private static final Pattern CODE = Pattern.compile("(?ms)^[ \\t]*+```[^\\n`]*+\\n(.*?)^[ \\t]*+```[ \\t]*+$");
  private static final Pattern ADDED = Pattern.compile("추가|넣|더[하합한]|에도|도\\s*(?:같|동일|똑|마찬)");
  /** 쿼리 이름 뒤의 「쿼리에」 「의 WHERE 절에」 「안에」. */
  private static final String INTO = "(?![\\w$])[`\"'>)*\\s]*+(?:(?:쿼리|구문|문|조각|SQL|sql|select|WHERE|where|절)[`)*\\s]*+)*+(?:에(?!서)|의(?![가-힣])|안|내부)";
  private static final Pattern AND = Pattern.compile("(?i)\\s*+AND\\b");
  private static final Pattern ALIASED = Pattern.compile("(?<![\\w$#.{])([A-Za-z]\\w*+)\\.[A-Za-z]");
  private static final Pattern VALUE = Pattern.compile("[#$]\\{[^}]*+}|'[^']*+'");

  /** <if> 만 적고 바로 위 줄에서 넣을 쿼리 하나를 말한 코드를, 그 쿼리에 이어 쓴 조건들의 마지막 <if> 뒤에 넣는 묶음으로 바꾼 답. 자리를 모르는 것은 그대로 둔다. */
  private static String conditions(String answer, List<Source> sources) {
    StringBuilder out = new StringBuilder();
    int from = 0;
    List<Source> mappers = sources.stream().filter(s -> s.path() != null && MapperDoc.isMapperText(s.text())).toList();
    // 같은 쿼리에 이어 넣으면 앞에서 넣은 글에서 찾는다.
    Map<Source, String> now = new HashMap<>();
    int end = 0;
    if (!mappers.isEmpty()) for (Matcher f = CODE.matcher(answer); f.find(); end = f.end()) {
      String code = f.group(1).stripTrailing();
      List<MapperDoc.Node> ifs = code.stripLeading().startsWith("<if") ? added(code) : List.of();
      String told = answer.substring(end, f.start());
      String line = lastLine(told);
      if (ifs.isEmpty() || !ADDED.matcher(line).find()) continue;
      Source at = null;
      Unit unit = null;
      int found = 0;
      for (Source s : mappers) for (Unit u : near(units(now.getOrDefault(s, s.text())), told)) {
        at = s;
        unit = u;
        found++;
      }
      if (found != 1 || line.contains(unit.name) && !Pattern.compile(Pattern.quote(unit.name) + INTO).matcher(line).find()) continue;
      String text = now.getOrDefault(at, at.text());
      MapperDoc.Node query = AnswerMerge.parts(MapperDoc.parse(text)).get(unit.key);
      MapperDoc.Node last = query == null ? null : lastIf(text, query, code, ifs);
      if (last == null) continue;
      String was = text.substring(query.start, query.end);
      String indent = AiEdits.indentAt(text, last.start);
      String to = text.substring(query.start, last.end) + "\n" + indent + AiEdits.indented(code.strip(), AiEdits.indentAt(code, ifs.get(0).start), indent) + text.substring(last.end, query.end);
      now.put(at, text.substring(0, query.start) + to + text.substring(query.end));
      out.append(answer, from, f.start()).append("<<<<<<< SEARCH\n").append(was).append("\n=======\n").append(to).append("\n>>>>>>> REPLACE");
      from = f.end();
    }
    return out.append(answer.substring(from)).toString();
  }

  /** code 가 AND 로 시작하는 <if> 뿐이면 그것들, 아니면 빈 목록. */
  private static List<MapperDoc.Node> added(String code) {
    List<MapperDoc.Node> all = MapperDoc.parse(code).root.children.stream().filter(n -> n.name != null || !n.text.isBlank()).toList();
    return code.stripTrailing().endsWith("</if>") && all.stream().allMatch(AnswerWhole::condition) ? all : List.of();
  }

  private static boolean condition(MapperDoc.Node n) { return "if".equals(n.name) && !n.children.isEmpty() && n.children.get(0).name == null && AND.matcher(n.children.get(0).text).lookingAt(); }

  /** query 에서 AND 로 시작하는 <if> 들이 한 곳에만 있으면 그 마지막 것. 같은 test 가 이미 있거나, 새 조건의 별칭이 그 자리의 FROM · WHERE 에 없으면 null. */
  private static @Nullable MapperDoc.Node lastIf(String text, MapperDoc.Node query, String code, List<MapperDoc.Node> fresh) {
    List<MapperDoc.Node> all = new ArrayList<>(List.of(query));
    List<List<MapperDoc.Node>> runs = new ArrayList<>();
    for (int k = 0; k < all.size(); k++) {
      MapperDoc.Node n = all.get(k);
      if ("if".equals(n.name) && n.attr("test") != null && fresh.stream().anyMatch(f -> n.attr("test").replaceAll("\\s+", "").equals(String.valueOf(f.attr("test")).replaceAll("\\s+", "")))) return null;
      List<MapperDoc.Node> run = n.children.stream().filter(AnswerWhole::condition).toList();
      if (!run.isEmpty()) runs.add(run);
      for (MapperDoc.Node c : n.children) if (c.name != null) all.add(c);
    }
    if (runs.size() != 1) return null;
    MapperDoc.Node last = runs.get(0).get(runs.get(0).size() - 1);
    String before = text.substring(query.start, runs.get(0).get(0).start);
    String near = VALUE.matcher(before.substring(Math.max(0, before.toUpperCase(Locale.ROOT).lastIndexOf("FROM"))) + text.substring(runs.get(0).get(0).start, last.end)).replaceAll(" ");
    Set<String> aliases = ALIASED.matcher(VALUE.matcher(code.replaceAll("<[^>]*+>", " ")).replaceAll(" ")).results().map(m -> m.group(1)).collect(Collectors.toSet());
    // 괄호 안의 쿼리면 그 FROM 에서 지은 별칭으로 쓴 조건만 그 쿼리의 것이다.
    String head = VALUE.matcher(text.substring(query.start, last.end)).replaceAll(" ");
    boolean nested = head.chars().filter(c -> c == '(').count() != head.chars().filter(c -> c == ')').count();
    if (nested && aliases.isEmpty()) return null;
    return aliases.stream().allMatch(a -> Pattern.compile("(?i)(?<![\\w$#.])" + Pattern.quote(a) + (nested ? "(?![\\w$.])" : "(?![\\w$])")).matcher(near).find()) ? last : null;
  }

  /** originals 의 k 번째를 now 의 글로 고쳤을 때 빠지거나 달라진 것들. said 는 사용자와 AI 가 한 말. */
  public static List<String> lost(int k, List<Source> originals, List<String> now, String said) {
    if (originals.get(k).path() == null) return raw(originals.get(k).text(), now.get(k), prose(said));
    return AnswerLoss.of(originals.get(k).name(), originals.get(k).text(), now.get(k), said, moved(k, originals, now, Set.of(), prose(said)));
  }

  /** 옮기라고 했으면 fresh 에, k 말고 다른 파일에 새로 넣은 줄들을 더한 것. */
  private static Set<String> moved(int k, List<Source> sources, List<String> now, Set<String> fresh, String said) {
    if (!AnswerLoss.MOVES.matcher(said).find()) return fresh;
    Set<String> out = new LinkedHashSet<>(fresh);
    for (int n = 0; n < now.size(); n++) {
      Source s = sources.get(n);
      if (n == k || s.path() == null || s.path().equals(sources.get(k).path()) || now.get(n).equals(s.text())) continue;
      Set<String> had = s.text().lines().map(String::strip).collect(Collectors.toSet());
      out.add(now.get(n).lines().filter(l -> !had.contains(l.strip())).collect(Collectors.joining("\n")));
    }
    return out;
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
      List<Hunks.Change> changes = changes(was.get(k), now.get(k));
      for (int i = changes.size() - 1; i >= 0; i--) {
        Hunks.Change c = changes.get(i);
        String before = String.join("\n", lines);
        lines.subList(c.fromA(), c.toA()).clear();
        lines.addAll(c.fromA(), List.of(to).subList(c.fromB(), c.toB()));
        touched(before, String.join("\n", lines), k, s, units, outside);
      }
      List<Piece> own = pieces(s, now.get(k), k, units.getOrDefault(k, Set.of()));
      own.addAll(outside.getOrDefault(k, List.of()));
      for (Piece p : own) made.append(label(s, p, originals)).append("\n```").append(lang(s, p.code())).append('\n').append(p.code()).append("\n```\n");
      pieces.addAll(own);
    }
    return new Result(made.toString().strip(), pieces, now, List.of(), List.of());
  }

  private static final Pattern PARTS = Pattern.compile("(?s)^[ \\t]*<{5,}[^\\n]*\\n(.*?)(?:^|\\n)[ \\t]*={5,}[ \\t]*\\n(.*?)(?:^|\\n)?[ \\t]*>{5,}[^\\n]*$");

  /** 넣지 못한 묶음을 「- 바꿀 줄」 「+ 바꾼 줄」 로. before 가 코드 블록 안에서 끝났으면 블록을 새로 열지 않는다. */
  static String shown(String block, String before) {
    Matcher m = PARTS.matcher(block.strip());
    if (!m.matches()) return block;
    String b = AiEdits.changed(m.group(1).isBlank() ? List.of() : List.of(m.group(1).split("\n")), m.group(2).isBlank() ? List.of() : List.of(m.group(2).split("\n")));
    return fenced(before) ? b : "\n```diff\n" + b + "```\n";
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
   * talk 는 질문 · 앞 대화, answer 는 답, prose 는 답에서 코드를 뺀 것. 자바는 코드에 부르는 메서드 이름이 많아 prose 만 본다.
   * 여러 파일에 같은 줄이 있으면 told 에 이름이 나온 파일에만 넣고, 어느 파일인지 모르면 넣지 않는다.
   */
  private static int place(String block, String told, int last, Set<String> only, List<Source> sources, List<String> now, String talk, String answer, String prose, Set<String> spots, Map<Integer, Set<String>> units, Map<Integer, List<Piece>> outside) {
    // 파일마다 하나(앞 답으로 고친 글이 먼저). 대화에 붙인 글은 path 가 없어 저마다 하나다.
    Map<String, Integer> fits = new LinkedHashMap<>();
    Map<Integer, Put> to = new HashMap<>();
    // 앞 묶음이 바꾼 자리에 걸친 묶음은 고치기 전 글에서 찾는다.
    for (boolean old : new boolean[]{false, true}) for (int k = 0; k < now.size(); k++) {
      Source s = sources.get(k);
      String key = s.path() == null ? "#" + k : s.path();
      if (fits.containsKey(key) || !only.isEmpty() && !only.contains(key) || old && (!backend(s) || now.get(k).equals(s.text()))) continue;
      Put put = put(s, old ? s.text() : now.get(k), block, told, talk, s.name().endsWith(".java") ? prose : answer);
      String text = put == null || !old ? null : both(s.text(), now.get(k), put.text);
      if (put == null || old && (text == null || text.equals(now.get(k)) && !fits.isEmpty())) continue;
      fits.put(key, k);
      to.put(k, old ? new Put(text, put.unit, put.named) : put);
    }
    int k = only.size() == 1 && fits.size() == 1 ? fits.values().iterator().next() : choose(block, told, last, sources, List.copyOf(fits.values()), to);
    if (k < 0) return -1;
    spots.add(k + AT + to.get(k).unit);
    settle(k, to.get(k).text, sources, now, units, outside);
    return k;
  }

  private static void settle(int k, String to, List<Source> sources, List<String> now, Map<Integer, Set<String>> units, Map<Integer, List<Piece>> outside) {
    String was = now.get(k);
    if (to.equals(was)) return;
    now.set(k, to);
    if (sources.get(k).path() != null) touched(was, to, k, sources.get(k), units, outside);
  }

  /** 원본 was 를 저마다 고친 두 글을 합친 것. 같은 줄을 다르게 고쳤으면 null. */
  private static @Nullable String both(String was, String one, String two) {
    String[] lines = was.split("\n", -1);
    String[] a = one.split("\n", -1);
    String[] b = two.split("\n", -1);
    List<Hunks.Change> first = changes(was, one);
    List<Hunks.Change> second = changes(was, two);
    if (first.isEmpty() || second.isEmpty()) return null;
    List<String> out = new ArrayList<>();
    int at = 0;
    for (int i = 0, k = 0; i < first.size() || k < second.size(); ) {
      Hunks.Change x = i < first.size() ? first.get(i) : null;
      Hunks.Change y = k < second.size() ? second.get(k) : null;
      boolean left = y == null || x != null && (x.fromA() < y.fromA() || x.fromA() == y.fromA() && x.toA() <= y.toA());
      Hunks.Change c = left ? x : y;
      List<String> put = List.of(left ? a : b).subList(c.fromB(), c.toB());
      if (x != null && y != null && (x.fromA() < y.toA() && y.fromA() < x.toA() || x.fromA() == y.fromA() && x.toA() == y.toA())) {
        List<String> more = List.of(b).subList(y.fromB(), y.toB());
        boolean same = x.fromA() == y.fromA() && x.toA() == y.toA() && put.equals(more);
        if (!same && (x.fromA() < x.toA() || y.fromA() < y.toA() || more.stream().anyMatch(l -> !CLOSING.matcher(l).matches() && put.contains(l)))) return null;
        if (same) k++;
      }
      for (; at < c.fromA(); at++) out.add(lines[at]);
      out.addAll(put);
      at = c.toA();
      if (left) i++;
      else k++;
    }
    out.addAll(List.of(lines).subList(at, lines.length));
    return String.join("\n", out);
  }

  /** 빈 줄이나 닫기만 하는 줄. */
  private static final Pattern CLOSING = Pattern.compile("\\s*+(?:</[\\w:]++>|[})\\];,]++)?+\\s*+");

  private static final String AT = "@";
  /** 되풀이한 묶음의 줄이, 위에 적었지만 넣지 못한 곳에 있다. */
  private static final int ELSEWHERE = -2;
  /** 앞에 적은 것을 모아 다시 보인다는 말. */
  private static final Pattern AGAIN = Pattern.compile("정리|요약|최종|완성|종합|결과|다시|합치|합친|전체|모두|전부|한\\s*번에|(?:다음|아래|위|이)[과와]\\s*같|(?:수정|변경|적용|고친|바뀐|바꾼)[^\\n]{0,4}\\s(?:코드|내용|사항|부분|쿼리)|코드입니다");

  /** 되풀이한 묶음의 위 줄이 다른 곳을 말한 것일 수 있는가. */
  private static boolean tells(String line) { return !PLAIN_LINE.matcher(line).matches() && !AGAIN.matcher(line).find(); }

  /** 묶음의 SEARCH 가 있거나 답을 넣기 전에 있던 자바 · 매퍼 파일들. */
  private static List<Integer> fits(String block, List<Source> sources, List<String> now) {
    List<Integer> out = new ArrayList<>();
    for (int k = 0; k < now.size(); k++) if (sources.get(k).path() != null && backend(sources.get(k)) && (AiEdits.find(now.get(k), block)[0] != AiEdits.NONE || AiEdits.find(sources.get(k).text(), block)[0] != AiEdits.NONE)) out.add(k);
    return out;
  }

  /** 다른 곳에도 넣으라는 말. */
  private static final Pattern ALSO = Pattern.compile("에도|(?<!(?:다음|아래|위|이)[와과]\\s{0,3})(?:마찬가지|똑같|동일|같은\\s)");

  /**
   * 되풀이한 묶음을 바로 위에 적은 다른 쿼리 · 메서드에 넣고 그 원본을 돌려준다. spots 는 이미 넣은 곳들.
   * 다른 곳에도 넣으라는데 어디인지 모르거나 거기에 넣을 수 없으면 ELSEWHERE, 그냥 되풀이면 -1.
   */
  private static int repeat(String block, String told, List<Source> sources, List<String> now, Set<String> spots, Map<Integer, Set<String>> units, Map<Integer, List<Piece>> outside) {
    boolean missed = false;
    for (int k = 0; k < now.size(); k++) {
      String at = k + AT;
      if (!backend(sources.get(k)) || spots.stream().noneMatch(x -> x.startsWith(at))) continue;
      List<Unit> all = units(now.get(k));
      List<Unit> near = near(all, told);
      if (near.isEmpty() && (ALSO.matcher(lastLine(told)).find() || tells(lastLine(told)))) for (Unit u : all) missed |= !spots.contains(at + u.key) && AiEdits.find(now.get(k).substring(u.from, u.to), block)[0] != AiEdits.NONE;
      near = near.stream().filter(u -> !spots.contains(at + u.key)).toList();
      Put put = into(now.get(k), sources.get(k).text(), block, near);
      missed |= put == null && !near.isEmpty();
      if (put == null) continue;
      spots.add(at + put.unit);
      settle(k, put.text, sources, now, units, outside);
      return k;
    }
    return missed ? ELSEWHERE : -1;
  }

  /** 자바나 매퍼인가. 이름을 적은 쿼리 · 메서드를 찾을 수 있다. */
  private static boolean backend(Source s) { return s.name().endsWith(".java") || MapperDoc.isMapperText(s.text()); }

  /** 쿼리나 메서드(java) 하나. maker 는 생성자. [from, to) 는 첫 줄의 처음부터 끝 줄의 줄바꿈까지. */
  private record Unit(String name, String key, boolean java, boolean maker, int from, int to) {}

  /** 묶음을 넣은 글. unit 은 넣은 쿼리 · 메서드의 key, named 는 묶음 바로 위에 적은 이름으로 찾은 것인가. */
  private record Put(String text, String unit, boolean named) {}

  /** 매퍼의 쿼리들이나 자바의 메서드들. */
  private static List<Unit> units(String text) {
    List<Unit> out = new ArrayList<>();
    if (MapperDoc.isMapperText(text)) AnswerMerge.parts(MapperDoc.parse(text)).forEach((key, n) -> out.add(unit(text, n.attr("id"), key, false, false, n.start, n.end)));
    else {
      List<String> names = AiLinks.methods(text);
      List<String> keys = keys(text, false);
      List<int[]> at = AiLinks.units(text, false);
      for (int u = 0; u < at.size(); u++) {
        String name = names.get(u);
        boolean maker = Character.isUpperCase(name.charAt(0)) && Pattern.compile("\\b(?:class|record|enum)\\s++" + Pattern.quote(name) + "(?![\\w$])").matcher(text).find();
        out.add(unit(text, name, keys.get(u), true, maker, at.get(u)[0], at.get(u)[1]));
      }
      if (INTERFACE.matcher(text).find()) declared(text, out);
    }
    return out;
  }

  private static final Pattern INTERFACE = Pattern.compile("\\binterface\\s++\\w");
  /** 자바의 여러 줄 문자열 · 문자열 · 주석. */
  private static final Pattern NO_CODE = Pattern.compile("(?s)\"\"\".*?\"\"\"|\"(?:\\\\.|[^\"\\\\\\n])*+\"|'(?:\\\\.|[^'\\\\\\n])*+'|/\\*.*?\\*/|//[^\\n]*+");

  /** 몸 없이 선언한 메서드들. 위에 붙은 어노테이션과 주석부터 세미콜론까지. */
  private static void declared(String text, List<Unit> out) {
    StringBuilder code = new StringBuilder(text);
    for (Matcher m = NO_CODE.matcher(text); m.find(); ) blank(code, m.start(), m.end());
    Map<String, Integer> count = new HashMap<>();
    for (Matcher m = AnswerLoss.ABSTRACT.matcher(code); m.find(); ) {
      String name = m.group(1).substring(m.group(1).lastIndexOf(' ') + 1).strip();
      String key = name + typed(m.group(2));
      int from = m.start();
      for (int up = from; up > 0 && text.charAt(up - 1) == '\n'; ) {
        up = text.lastIndexOf('\n', up - 2) + 1;
        if (text.substring(up, from).isBlank() || !code.substring(up, from).isBlank()) break;
        from = up;
      }
      out.add(unit(text, name, key + ";" + count.merge(key, 1, Integer::sum), true, false, from, m.end()));
    }
  }

  private static Unit unit(String text, String name, String key, boolean java, boolean maker, int from, int to) { return new Unit(name, key, java, maker, text.lastIndexOf('\n', from) + 1, to < text.length() && text.charAt(to) == '\n' ? to + 1 : to); }

  /** 묶음을 원본 하나에 넣은 글. 바로 위 줄에 적은 쿼리 · 메서드, 글 전체, 설명과 대화에 나온 쿼리 · 메서드의 차례로 본다. 한 곳을 고를 수 없으면 null. */
  private static @Nullable Put put(Source s, String now, String block, String told, String talk, String answer) {
    AiEdits.Result r = AiEdits.piece(now, block, s.path() == null || !script(s));
    if (!backend(s)) return r.failed().isEmpty() ? new Put(r.text(), "", false) : null;
    int[] at = AiEdits.find(now, block);
    if (at[0] == AiEdits.NONE) return null;
    List<Unit> all = units(now);
    List<Unit> near = near(all, told);
    Put in = into(now, s.text(), block, near);
    if (in != null) return in;
    // 이름을 적은 쿼리 · 메서드에도 그 줄이 있는데 고를 수 없으면 다른 쿼리 · 메서드의 같은 줄에 넣지 않는다.
    if (near.stream().noneMatch(u -> u.from <= at[0] && at[0] < u.to)) for (Unit u : near) if (AiEdits.find(now.substring(u.from, u.to), block)[0] != AiEdits.NONE) return null;
    if (r.failed().isEmpty()) {
      Unit unit = new Unit("", "", false, false, 0, now.length());
      for (Unit u : all) if (u.from <= at[0] && at[0] < u.to) unit = u;
      return twice(now.substring(unit.from, unit.to), s.text(), block) ? null : new Put(r.text(), unit.key, false);
    }
    all.removeIf(Unit::maker);
    List<Unit> said = named(all, told, NAMED);
    if (said.isEmpty()) {
      // 그대로 둔다고 적은 메서드에는 넣지 않고, 다른 묶음의 설명에 적은 이름도 보지 않는다.
      List<Unit> kept = named(all, told, WRITTEN);
      said = named(all, kept.isEmpty() ? talk + "\n" + answer : talk, NAMED);
      said.removeAll(kept);
    }
    Put guess = into(now, s.text(), block, said);
    return guess == null ? null : new Put(guess.text, guess.unit, false);
  }

  /** 원본 was 에 없던, 묶음이 더할 줄이 text 에 이미 들어 있는가. */
  private static boolean twice(String text, String was, String block) { return AiEdits.has(text, block) && !AiEdits.has(was, block); }

  /** some 가운데 하나에만 들어가면 거기에 넣은 글. was 는 답을 넣기 전의 글. */
  private static @Nullable Put into(String text, String was, String block, List<Unit> some) {
    Put found = null;
    for (Unit u : some) {
      AiEdits.Result r = AiEdits.piece(text.substring(u.from, u.to), block, true);
      if (!r.failed().isEmpty() || r.applied() == 0 || twice(text.substring(u.from, u.to), was, block)) continue;
      if (found != null) return null;
      found = new Put(text.substring(0, u.from) + r.text() + text.substring(u.to), u.key, true);
    }
    return found;
  }

  /** told 의 마지막 줄에 적은 쿼리나 메서드 하나에 묶음을 넣은 글. 이름이 없거나 여럿이거나, 거기에 꼭 한 번 들어가지 않으면 null. */
  static @Nullable String inside(String text, String block, String told) {
    Put put = into(text, text, block, near(units(text), told));
    return put == null ? null : put.text;
  }

  private static final Pattern FENCED = Pattern.compile("(?ms)^[ \\t]*+```.*?^[ \\t]*+```[ \\t]*+$");

  /** 답에서 묶음과 코드 블록을 뺀 글. */
  static String prose(String said) {
    StringBuilder b = new StringBuilder();
    int from = 0;
    for (int[] at : AiEdits.blocks(said)) {
      b.append(said, from, at[0]);
      from = at[1];
    }
    return FENCED.matcher(b.append(said.substring(from))).replaceAll("");
  }

  private static final Pattern FENCE_LINE = Pattern.compile("(?m)^[ \\t]*```.*$");
  /** 무엇을 고치는지 말하지 않는 줄: 파일 이름이나 「변경 후」 만 있다. */
  private static final Pattern PLAIN_LINE = Pattern.compile("(?:[\\w$./\\\\-]+\\.(?:java|xml)|변경|수정|기존|파일|코드|전|후|SEARCH|REPLACE|[\\s\\p{P}\\p{S}\\d]++)*+");

  /** 「`파일` 의 `이름`: 설명」 꼴의 줄. */
  private static final Pattern NOTE_LINE = Pattern.compile("[`\\w가-힣)]\\s*[:：]\\s*\\S");

  /** 바로 아래의 코드를 가리키고 끝나는 줄. */
  private static final Pattern POINTS = Pattern.compile("[:：][\\s*`]*$");
  private static final Pattern HEADING = Pattern.compile("\\s{0,3}#{1,6}\\s.*");
  /** 줄 앞의 목록 · 번호 · 제목 표시. */
  private static final Pattern MARK = Pattern.compile("^\\s*(?:#{1,6}\\s+|[-*•]\\s+)?(?:\\d{1,2}[.)]\\s+)?");

  /**
   * left 끝에서 묶음을 설명한 줄들을 떼어 notes 에 옮긴다. 코드가 파일 제목 아래로 가므로 남겨 두면 코드 없는 제목 · 「…추가:」 가 된다.
   * 떼는 것: 묶음 위의 그 파일 제목과 제목 아래의 글, 제목이 없으면 묶음 바로 위의 그 파일을 말한 줄이나 「:」 로 끝난 줄.
   */
  private static void noted(StringBuilder left, Source s, List<String> notes) {
    if (s.path() == null) return;
    int end = left.length();
    // 묶음을 연 코드 블록 줄(```js)은 건너뛴다.
    if (fenced(left.toString())) end = left.lastIndexOf("```");
    // 한 코드 블록에 이어 적은 둘째 묶음에는 따로 적은 설명이 없다.
    if (left.indexOf(HOLE, end) >= 0) return;
    int close = left.lastIndexOf("```", end - 1);
    int from = Math.max(left.lastIndexOf(HOLE, end - 1), close < 0 ? -1 : left.indexOf("\n", close)) + 1;
    if (from >= end) return;
    List<String> lines = List.of(left.substring(from, end).split("\n", -1));
    int last = lines.size() - 1;
    while (last >= 0 && lines.get(last).isBlank()) last--;
    if (last < 0) return;
    int first = last;
    while (first >= 0 && !HEADING.matcher(lines.get(first)).matches()) first--;
    // 그 파일의 제목이 아니면 바로 위의 한 줄만 본다.
    if (first < 0 || !mentioned(lines.get(first), s.name()) || lines.subList(first, last + 1).stream().anyMatch(l -> l.stripLeading().startsWith("|"))) {
      String line = lines.get(last);
      if (HEADING.matcher(line).matches() || !POINTS.matcher(line).find() && !(line.contains(s.name()) && (NOTE_LINE.matcher(line).find() || note(line, s).isEmpty()))) return;
      first = last;
    }
    int start = from;
    for (int k = 0; k < first; k++) start += lines.get(k).length() + 1;
    for (String line : lines.subList(first, last + 1)) {
      String note = note(line, s);
      if (!note.isEmpty()) notes.add(note);
    }
    left.delete(start, end);
  }

  /** 제목 아래의 목록에 적을 글. 파일 이름은 제목에 적으므로 뺀다. 이름뿐인 줄이면 빈 글. */
  private static String note(String line, Source s) {
    String text = MARK.matcher(line).replaceFirst("").strip();
    int at = text.indexOf(s.name());
    // 파일 이름 앞에 경로 · 표시만 있을 때 뺀다. 말 가운데의 이름은 둔다.
    if (at >= 0 && text.substring(0, at).matches("[\\s`*_\\[(…./\\\\\\w-]*")) text = text.substring(at + s.name().length()).replaceFirst("^[`*_\\])]*\\s*(?:파일)?\\s*(?:의|에서|에)?\\s*[-–:：]?\\s*", "").strip();
    // 「다음과 같이 고칩니다:」 는 코드가 바로 아래에 있을 때만 하는 말이다.
    if (POINTS.matcher(text).find() && !text.contains("`") && (AGAIN.matcher(text).find() || text.matches("(?:다음|아래|이렇게).*"))) return "";
    text = POINTS.matcher(text).replaceFirst("").strip();
    return PLAIN_LINE.matcher(text).matches() ? "" : text;
  }

  private static String lastLine(String told) {
    String last = "";
    for (String l : FENCE_LINE.matcher(told).replaceAll("").split("\n")) if (!l.isBlank()) last = l;
    return last;
  }

  /** 바로 위 줄에 적은 쿼리나 메서드. 「`파일` 의 `이름`: 설명」 이면 콜론 앞의 것이다. 그 줄에 파일 이름뿐이면 위의 설명을 통틀어 하나만 적었을 때 그것이다. */
  private static List<Unit> near(List<Unit> all, String told) {
    String line = lastLine(told);
    // 클래스 이름만 적은 것은 생성자를 말한 것이 아니다.
    if (!line.contains("생성자")) all = all.stream().filter(u -> !u.maker).toList();
    Matcher head = HEAD.matcher(line);
    List<Unit> out = head.lookingAt() ? named(all, head.group(), NAMED) : List.of();
    if (many(out) || out.isEmpty() || !PLAIN_LINE.matcher(head.group().replace(out.get(0).name, "").replaceAll("(?<![\\w$])[A-Z][\\w$.]*+|의(?=\\s)|메서드|쿼리|함수", "")).matches()) out = aimed(all, line);
    if (out.isEmpty() && PLAIN_LINE.matcher(line).matches()) out = named(all, told, NAMED);
    return many(out) ? List.of() : out;
  }

  private static final Pattern HEAD = Pattern.compile("[^:：]*+(?=[:：])");

  /** 한 줄에 적은 쿼리 · 메서드들. 여럿이면 「selectCount 에도」, 「close 만」 이라고 한 것이다. 「selectList 에 넣은 조건을 건수 쿼리에도」 는 건수 쿼리다. */
  private static List<Unit> aimed(List<Unit> all, String line) {
    List<Unit> out = named(all, line, NAMED);
    if (out.isEmpty() && COUNTS.matcher(line).find() || out.stream().noneMatch(u -> u.java || COUNT_ID.matcher(u.name).find()) && COUNTS_TOO.matcher(line).find()) return all.stream().filter(u -> COUNT_ID.matcher(u.name).find()).toList();
    for (Pattern p : List.of(NAMED_TOO, NAMED_ONLY)) {
      List<Unit> some = many(out) ? named(all, line, p) : List.of();
      if (!some.isEmpty()) out = some;
    }
    return out;
  }

  private static boolean many(List<Unit> some) { return some.stream().map(Unit::name).distinct().count() > 1; }

  private static final String COUNT = "(?i)(?:건수|개수|카운트|(?<![\\w$])count)\\s*(?:조회\\s*)?(?:용\\s*)?";
  /** 「건수 쿼리에도」 처럼 id 없이 말한 건수 쿼리나, 「총 건수」 만 적은 제목. */
  private static final Pattern COUNTS = Pattern.compile(COUNT + "(?:쿼리|SQL|쪽|에도|도\\s*(?:같|똑|동일|마찬|추가|더합|고칩|수정))|^[\\s\\p{P}\\p{S}\\d]*+(?:(?:총|전체|목록|페이징)\\s*)?" + COUNT + "[\\s\\p{P}\\p{S}]*+$");
  private static final Pattern COUNTS_TOO = Pattern.compile(COUNT + "(?:(?:쿼리|SQL|쪽)\\s*)?에도");
  private static final Pattern COUNT_ID = Pattern.compile("(?i)cnt|(?<!ac|dis)count|tot");
  private static final String CLOSED = "[`'\"」)(]*+\\s*+";
  /** 이름 뒤에 이어 적은 다른 것들과 조사. 「receive 와 처리 시작은」. */
  private static final String TOPIC = "(?:(?:[와과·]|및|하고|,(?=\\s*+[`'\"「]?+[A-Za-z]))\\s*+[^.:;,\\n]{1,30}?){0,4}(?:쿼리|메서드|쪽|처리|부분)?\\s*+(?:에서는|에는|는|은|도|를|을)\\s*+(?:(?:지금|기존|원래|모두|둘\\s*다|다|전혀|따로|별도로|아예|현재|이번에)\\s++){0,3}";
  /** 고치지 않는다는 말. */
  private static final String STAYS = "(?:그대로|이미|(?:고치|건드리|손대|바꾸|수정하|변경하)지|두고|두었|둡니다|말고|제외|빼고|(?:고칠|바꿀|수정할?|변경할?)\\s*+(?:필요|것|곳|이)?[가이은는]?\\s*+없)";
  /** 글에 나온 이름 그대로. 「OrderMapper.xml」 의 파일 이름은 아니다. */
  private static final Pattern WRITTEN = Pattern.compile("(?![\\w$]|\\.(?:java|xml)\\b)");
  /** 고칠 곳으로 적은 이름. 「selectList 처럼」 · 「selectList 에 넣은」 의 본보기와 「receive 는 그대로」 는 고칠 곳이 아니다. */
  private static final Pattern NAMED = Pattern.compile(WRITTEN + "(?!" + CLOSED + "(?:처럼|[와과]\\s*+(?:같|동일|마찬가지|똑같|맞|일치)|에\\s*+(?:넣은|추가한|더한|적용한)|말고|제외|빼고|외에|이외|" + TOPIC + STAYS + "))");
  private static final Pattern NAMED_TOO = Pattern.compile("[`'\"」)]*+\\s*+(?:쿼리|메서드)?\\s*+에도");
  private static final Pattern NAMED_ONLY = Pattern.compile("[`'\"」)]*+\\s*+(?:쿼리|메서드)?\\s*+(?:에만|쪽만|만)(?![가-힣])");

  /** 글에 이름이 나온 쿼리 · 메서드들. after 는 이름 바로 뒤의 모양. */
  private static List<Unit> named(List<Unit> all, String told, Pattern after) {
    Map<String, Boolean> said = new HashMap<>();
    List<Unit> out = new ArrayList<>();
    for (Unit u : all) if (said.computeIfAbsent(u.name, n -> named(u, told, after))) out.add(u);
    return out;
  }

  private static boolean named(Unit u, String told, Pattern after) {
    for (int at = told.indexOf(u.name); at >= 0; at = told.indexOf(u.name, at + 1)) {
      if (at > 0 && word(told.charAt(at - 1)) || !after.matcher(told).region(at + u.name.length(), told.length()).lookingAt()) continue;
      int owner = at - 1;
      while (u.java && owner > 0 && told.charAt(at - 1) == '.' && word(told.charAt(owner - 1))) owner--;
      // 자바에서 「orderMapper.selectList」 는 다른 객체를 부르는 것이다. 「OrderServiceImpl.save」 는 이름이다.
      if (owner < 0 || owner == at - 1 || !Character.isLowerCase(told.charAt(owner))) return true;
    }
    return false;
  }

  private static boolean word(char c) { return c == '_' || c == '$' || c < 128 && Character.isLetterOrDigit(c); }

  private static final Pattern IMPL = Pattern.compile("구현|(?i:impl)");
  /** 계층의 이름. 「orderMapper」 같은 변수와 「@Mapper」 는 아니다. */
  private static final Pattern SERVICE = Pattern.compile("서비스|(?<![\\w$@])(?:[A-Z][\\w$]*)?(?i:service)(?:Impl)?(?![\\w$])");
  private static final Pattern MAPPER = Pattern.compile("매퍼|(?<![\\w$@])(?:[A-Z][\\w$]*)?(?i:mapper|dao)(?![\\w$])");
  private static final Pattern CONTROLLER = Pattern.compile("컨트롤러|(?<![\\w$@])(?:[A-Z][\\w$]*)?(?i:controller)(?![\\w$])");
  /** 다른 계층을 부르는 코드라는 말. */
  private static final Pattern CALLS = Pattern.compile("호출|주입|부르|부른");

  private static final List<Pattern> LAYERS = List.of(SERVICE, MAPPER, CONTROLLER);
  /** 「컨트롤러에서 호출할 서비스 인터페이스에」 처럼 고칠 곳으로 말한 계층. */
  private static final List<Pattern> LAYERS_TO = LAYERS.stream().map(p -> Pattern.compile("(?:" + p + ")\\s*+(?:인터페이스|구현\\s*+클래스|구현체|클래스|파일|XML)?+\\s*+에도?+(?![가-힣])(?!\\s*+(?:주입|선언|있|넣은|추가한))")).toList();

  /** told 에 하나만 나온 모양의 차례. 없거나 여럿이면 -1. */
  private static int one(List<Pattern> some, String told) {
    int found = -1;
    for (int k = 0; k < some.size(); k++) if (some.get(k).matcher(told).find()) {
      if (found >= 0) return -1;
      found = k;
    }
    return found;
  }

  /** 파일 이름 없이 적은 「서비스 인터페이스에」 같은 말이 가리키는 파일들. 그런 말이 없거나 여러 계층을 말했으면 null. */
  private static @Nullable List<Integer> role(String told, List<Source> sources, List<Integer> fits) {
    int layer = CALLS.matcher(told).find() ? -1 : one(LAYERS, told);
    if (layer < 0) layer = one(LAYERS_TO, told);
    if (layer < 0) return null;
    boolean service = LAYERS.get(layer) == SERVICE;
    boolean mapper = LAYERS.get(layer) == MAPPER;
    boolean controller = LAYERS.get(layer) == CONTROLLER;
    boolean impl = IMPL.matcher(told).find();
    List<Integer> out = new ArrayList<>();
    for (int k : fits) {
      String name = sources.get(k).name();
      if (sources.get(k).path() != null && name.matches(mapper ? ".*(?:Mapper|DAO|Dao)\\.java|.*\\.xml" : controller ? ".*Controller\\.java" : impl ? ".*Impl\\.java" : ".*Service(?:Impl)?\\.java")) out.add(k);
    }
    if (service && !impl && out.size() > 1) out.removeIf(k -> sources.get(k).name().endsWith("Impl.java"));
    return out;
  }

  private static int choose(String block, String told, int last, List<Source> sources, List<Integer> fits, Map<Integer, Put> to) {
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
        if (sources.get(k).path() == null || !AnswerFront.mentioned(lines.get(n), sources.get(k).path(), sources)) continue;
        // 고치지 않고 설명만 한 화면 파일은 고칠 파일이 아니다.
        other |= fits.contains(k) || !FrontCheck.reads(sources.get(k).name()) || AnswerFront.aims(lines.get(n), sources.get(k).path(), block, sources);
        if (fits.contains(k) && named.add(sources.get(k).path())) found = k;
      }
      if (named.size() == 1) return found;
    }
    if (!other && fits.size() > 1 && fits.stream().allMatch(k -> sources.get(k).path() != null && !script(sources.get(k)))) {
      List<Integer> by = fits.stream().filter(k -> to.get(k).named).toList();
      if (by.size() == 1) return by.get(0);
      List<Integer> role = role(lastLine(told), sources, fits);
      if (role == null) role = role(told, sources, fits);
      if (role != null && role.size() == 1) return role.get(0);
      if (role != null && (last < 0 || role.stream().noneMatch(k -> sources.get(k).path().equals(sources.get(last).path())))) return -1;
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

  /** 자바 · 화면에서 방금 바뀐 자리의 메서드를 적어 둔다. 메서드 밖이면 그 줄들과 앞뒤 줄을 적는다. */
  private static void touched(String was, String to, int k, Source s, Map<Integer, Set<String>> units, Map<Integer, List<Piece>> outside) {
    if (MapperDoc.isMapperText(was)) return;
    String[] a = was.split("\n", -1);
    String[] b = to.split("\n", -1);
    int head = 0;
    while (head < Math.min(a.length, b.length) && a[head].equals(b[head])) head++;
    int tail = 0;
    while (tail < Math.min(a.length, b.length) - head && a[a.length - 1 - tail].equals(b[b.length - 1 - tail])) tail++;
    String code = code(s, to);
    List<int[]> all = AiLinks.units(code, script(s));
    // 앞뒤 메서드와 같은 줄(@Override · 닫는 괄호)로 시작하고 끝나는 새 메서드는 그 줄까지 옮겨 메서드 하나에 맞춘다.
    if (!script(s) && head + tail == a.length && holder(all, to, b, head, tail) < 0) for (int up = 1; up <= head && b[head - up].equals(b[b.length - tail - up]); up++) {
      if (holder(all, to, b, head - up, tail + up) < 0) continue;
      head -= up;
      tail += up;
      break;
    }
    int first = head;
    while (first < b.length - tail - 1 && b[first].isBlank()) first++;
    int offset = AiLinks.offset(to, Math.min(first, b.length - 1) + 1);
    int end = Math.max(first, b.length - tail - 1);
    while (!script(s) && end > first && b[end].isBlank()) end--;
    int last = AiLinks.offset(to, end + 1);
    // 그리드 칼럼 · 상수처럼 메서드가 아닌 선언은 그 선언을 통째로 보인다.
    String variable = FrontCheck.variable(s.name(), to, offset, last, LONG_LINES);
    if (variable != null) {
      units.computeIfAbsent(k, x -> new LinkedHashSet<>()).add(VARIABLE + variable);
      return;
    }
    for (int u = 0; u < all.size(); u++) {
      if (all.get(u)[0] > offset || last >= all.get(u)[1]) continue;
      units.computeIfAbsent(k, x -> new LinkedHashSet<>()).add(keys(code, script(s)).get(u));
      return;
    }
    outside.computeIfAbsent(k, x -> new ArrayList<>()).add(new Piece(lines(b, head - AROUND, b.length - tail + AROUND), lines(a, head - AROUND, a.length - tail + AROUND), k));
  }

  /** 바뀐 줄 [head, 끝에서 tail 앞) 이 앞뒤 빈 줄을 빼고 다 든 메서드의 차례. 없으면 -1. */
  private static int holder(List<int[]> all, String to, String[] b, int head, int tail) {
    int end = b.length - tail - 1;
    while (head < end && b[head].isBlank()) head++;
    while (end > head && b[end].isBlank()) end--;
    int from = AiLinks.offset(to, head + 1);
    int last = AiLinks.offset(to, end + 1);
    for (int u = 0; u < all.size(); u++) if (all.get(u)[0] <= from && last < all.get(u)[1]) return u;
    return -1;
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
      List<int[]> inside = new ArrayList<>();
      AnswerMerge.parts(MapperDoc.parse(to)).forEach((key, n) -> {
        MapperDoc.Node old = was.get(key);
        // 새 쿼리는 바로 위에 새로 쓴 주석까지.
        int from = old == null ? noted(s.text(), to, n.start) : n.start;
        inside.add(new int[]{from, n.end});
        String code = cut(to, from, n.end);
        String before = old == null ? "" : cut(s.text(), old.start, old.end);
        if (!code.equals(before)) out.add(new Piece(code, before, k));
      });
      if (s.path() != null) out.addAll(around(s.text(), to, was.values().stream().map(n -> new int[]{n.start, n.end}).toList(), inside, k));
      return out;
    }
    if (s.path() == null) {
      out.add(new Piece(to.stripTrailing(), s.text(), k));
      return out;
    }
    List<String> names = keys(code(s, to), script(s));
    List<String> had = keys(code(s, s.text()), script(s));
    List<int[]> all = AiLinks.units(code(s, to), script(s));
    List<int[]> old = AiLinks.units(code(s, s.text()), script(s));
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
      // 파라미터 타입을 바꾼 메서드: 이름이 같고 고친 글에는 없는 것이 하나일 때.
      if (at < 0 && !script(s)) {
        List<String> gone = had.stream().filter(h -> !names.contains(h) && h.startsWith(key.substring(0, key.indexOf('(') + 1))).toList();
        if (gone.size() == 1) at = had.indexOf(gone.get(0));
      }
      int[] o = at < 0 ? null : old.get(at);
      String before = o == null ? "" : cut(s.text(), o[0], o[1]);
      if (!code.equals(before)) out.add(new Piece(code, before, k));
    }
    return out;
  }

  /** at 의 바로 위에 붙은, was 에 없던 주석의 자리. 없으면 at. */
  private static int noted(String was, String to, int at) {
    String head = to.substring(0, at).stripTrailing();
    int open = head.endsWith("-->") ? head.lastIndexOf("<!--") : -1;
    return open < 0 || was.contains(head.substring(open)) ? at : open;
  }

  /** 매퍼에서 쿼리 밖(쿼리 위의 주석 · 다른 태그)이 바뀐 곳마다, 안 바뀐 앞뒤 줄과 함께. old · now 는 쿼리들의 자리. */
  private static List<Piece> around(String was, String to, List<int[]> old, List<int[]> now, int k) {
    String[] a = was.split("\n", -1);
    String[] b = to.split("\n", -1);
    boolean[] inA = covered(was, a.length, old);
    boolean[] inB = covered(to, b.length, now);
    List<Piece> out = new ArrayList<>();
    List<Hunks.Change> changes = changes(was, to);
    for (int i = 0; i < changes.size(); i++) {
      Hunks.Change c = changes.get(i);
      int[] x = bare(inA, c.fromA(), c.toA());
      int[] y = bare(inB, c.fromB(), c.toB());
      if (lines(a, x[0], x[1]).isBlank() && lines(b, y[0], y[1]).isBlank()) continue;
      // 옆의 바뀐 줄은 저마다의 조각에 있다. 그 앞까지만 보인다.
      int up = x[0] > c.fromA() || y[0] > c.fromB() ? 0 : Math.min(AROUND, c.fromA() - (i == 0 ? 0 : changes.get(i - 1).toA()));
      int down = x[1] < c.toA() || y[1] < c.toB() ? 0 : Math.min(AROUND, (i + 1 == changes.size() ? a.length : changes.get(i + 1).fromA()) - c.toA());
      out.add(new Piece(lines(b, y[0] - up, y[1] + down), lines(a, x[0] - up, x[1] + down), k));
    }
    return out;
  }

  /** 줄마다 at 의 자리에 드는가. at 은 앞에서부터의 차례다. */
  private static boolean[] covered(String text, int size, List<int[]> at) {
    boolean[] out = new boolean[size];
    int line = 0;
    int read = 0;
    for (int[] one : at) {
      for (; read < one[0]; read++) if (text.charAt(read) == '\n') line++;
      out[line] = true;
      for (; read < one[1]; read++) if (text.charAt(read) == '\n') out[++line] = true;
    }
    return out;
  }

  /** [from, to) 에서 쿼리 밖의 줄이 처음 이어진 곳. */
  private static int[] bare(boolean[] in, int from, int to) {
    while (from < to && in[from]) from++;
    int end = from;
    while (end < to && !in[end]) end++;
    return new int[]{from, end};
  }

  private static String statement(Source s, String text, String key) {
    int[] at = FrontCheck.statement(s.name(), text, key.substring(VARIABLE.length()));
    return at == null ? "" : cut(text, at[0], at[1]);
  }

  /** 메서드 이름과 같은 이름 가운데 몇 번째인지. 자바는 오버로드를 가리게 이름 뒤에 파라미터 타입을 붙인다. */
  private static List<String> keys(String text, boolean script) {
    List<String> names = AiLinks.methods(text);
    List<int[]> at = script ? List.of() : AiLinks.units(text, false);
    List<String> out = new ArrayList<>();
    Map<String, Integer> count = new HashMap<>();
    for (int k = 0; k < names.size(); k++) {
      String key = names.get(k) + (script ? "" : types(text.substring(at.get(k)[0], at.get(k)[1]), names.get(k)));
      out.add(key + "#" + (count.merge(key, 1, Integer::sum) - 1));
    }
    return out;
  }

  private static final String PARAMS = "\\s*+(\\((?:[^()]++|\\((?:[^()]++|\\([^()]*+\\))*+\\))*+\\))\\s*+(?:throws[^{;]*+)?\\{";

  /** 「(String,List<Long>)」 처럼 파라미터의 타입만. */
  private static String types(String method, String name) {
    Matcher m = Pattern.compile("(?<![\\w$.])" + Pattern.quote(name) + PARAMS).matcher(method);
    if (!m.find()) return "()";
    return typed(m.group(1));
  }

  /** 파라미터 목록에서 어노테이션과 이름을 뺀 것. */
  static String typed(String params) {
    return params.replaceAll("@[\\w.]++(?:\\s*+\\((?:[^()]|\\([^()]*+\\))*+\\))?|\\bfinal\\b", " ").replaceAll("\\s++[\\w$]++\\s*+(?=[,)])", "").replaceAll("\\s++", "");
  }

  private static final Pattern PAGE = Pattern.compile("\\.(?:vue|html?|jspf?|tag)$");
  private static final Pattern SCRIPT = Pattern.compile("(?is)<script\\b[^>]*+>(.*?)</script>");

  /** 화면이면 script 밖을 자리는 그대로 두고 비운 글. onclick="fnRemove(…)" 은 그 함수가 아니다. */
  private static String code(Source s, String text) {
    if (!PAGE.matcher(s.name()).find()) return text;
    StringBuilder out = new StringBuilder(text);
    int from = 0;
    for (Matcher m = SCRIPT.matcher(text); m.find(); from = m.end(1)) blank(out, from, m.start(1));
    blank(out, from, out.length());
    return out.toString();
  }

  private static void blank(StringBuilder text, int from, int to) { for (int k = from; k < to; k++) if (text.charAt(k) != '\n') text.setCharAt(k, ' '); }

  private static boolean script(Source s) { return !s.name().endsWith(".java") && !s.name().endsWith(".xml"); }

  /** 줄 앞 들여쓰기만큼 당긴 글. */
  private static String cut(String text, int start, int end) {
    int from = text.lastIndexOf('\n', Math.max(0, start - 1)) + 1;
    boolean alone = start >= from && text.substring(from, start).isBlank();
    return lines(text.substring(alone ? from : start, end).replaceFirst("^\\s*\\n", "").split("\n", -1), 0, Integer.MAX_VALUE);
  }

  /** 원본 파일에서 이 조각이 처음 달라지는 줄(1부터). 원본에서 자리를 못 찾으면 0. */
  static int changed(String file, Piece p) {
    if (file == null || p.was() == null || p.was().isBlank()) return 0;
    int start = ei.db.ai.AiLines.at(file, p.was());
    if (start < 0) return 0;
    String[] was = p.was().strip().split("\n", -1);
    String[] now = p.code().strip().split("\n", -1);
    int same = 0;
    while (same < Math.min(was.length, now.length) && was[same].strip().equals(now[same].strip())) same++;
    return start + Math.min(same, was.length - 1) + 1;
  }

  private static String label(Source s, Piece p, List<Source> sources) {
    List<String> names = AiLinks.methods(p.code());
    Matcher id = Pattern.compile("^(?:<!--(?:[^-]|-(?!->))*+-->\\s*+)?<\\w+[^>]*?\\bid\\s*=\\s*\"([^\"]+)\"").matcher(p.code());
    String name = id.find() ? id.group(1) : names.isEmpty() ? "" : names.get(0);
    if (s.path() == null) return name.isEmpty() ? "" : "\n`" + name + "`";
    String file = titled(s, sources);
    return "\n`" + file + (name.isEmpty() ? "" : " · " + name) + "`";
  }

  /** 제목에 적을 파일 이름. index.js 이거나 이름이 같은 다른 파일이 있으면 서로 갈리는 폴더부터 적는다. */
  private static String titled(Source s, List<Source> sources) {
    int from = s.name().startsWith("index.") ? 2 : 1;
    String[] own = s.path().split("/");
    for (Source o : sources) {
      if (o.path() == null || o.path().equals(s.path()) || !o.name().equals(s.name())) continue;
      String[] other = o.path().split("/");
      int same = 0;
      while (same < Math.min(own.length, other.length) - 1 && own[own.length - 1 - same].equals(other[other.length - 1 - same])) same++;
      from = Math.max(from, same + 1);
    }
    return String.join("/", java.util.Arrays.copyOfRange(own, Math.max(0, own.length - from), own.length));
  }

  private static String lang(Source s, String code) {
    if (code.startsWith("<") && (s.path() == null || s.name().endsWith(".xml"))) return "xml";
    return s.path() == null ? "sql" : s.name().substring(s.name().lastIndexOf('.') + 1);
  }

  /** 통째로 쓴 쿼리나 화면 파일을 원본과 견준다. pieces 가 있으면 화면에 바뀐 줄을 보이게 원본을 더한다. wholes 에 없는 코드는 줄이 가장 많이 남은 파일과 견준다. filled 는 답에 통째로 쓴 쿼리 · 조각을 다 넣은 원본의 글을 준다. */
  private static List<String> query(String code, Function<Source, String> filled, List<Source> sources, @Nullable List<Piece> pieces, Map<String, String> wholes, String talk, String answer, Set<String> fresh) {
    List<String> out = new ArrayList<>();
    Map<String, MapperDoc.Node> said = written(code);
    if (!said.isEmpty()) {
      String whole = MapperPart.whole(code, null);
      String words = said(talk, answer);
      Map<Source, Map<String, MapperDoc.Node>> had = new HashMap<>();
      said.forEach((key, n) -> {
        for (Source s : sources) {
          MapperDoc.Node old = s.answer() ? null : had.computeIfAbsent(s, x -> AnswerMerge.parts(MapperDoc.parse(x.text()))).get(key);
          if (old == null) continue;
          String is = whole.substring(n.start, n.end);
          String was = s.text().substring(old.start, old.end);
          if (!is.endsWith("</" + n.name + ">") && !is.endsWith("/>")) out.add(n.attr("id") + " 을(를) 끝까지 쓰지 않았다");
          else out.addAll(AnswerLoss.of(n.attr("id"), was, is, s.text(), filled.apply(s), words));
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
      out.addAll(page ? AnswerLoss.of(s.name(), s.text(), code, talk + "\n" + answer, fresh) : raw(s.text(), code, said(talk, answer)));
      if (pieces != null) pieces.add(new Piece(code, s.text().stripTrailing(), page ? sources.indexOf(s) : -1));
      break;
    }
    return out;
  }

  /** 대화에 붙인 쿼리. 문장 태그가 없으면 글 전체를 하나로 본다. */
  private static List<String> raw(String before, String after, String said) {
    return MapperDoc.isMapperText(before) ? AnswerLoss.of("pasted.xml", before, after, said, Set.of()) : AnswerLoss.of(null, before, after, before, after, said);
  }

  /** 질문과 답에서 코드를 뺀 말. */
  private static String said(String talk, String answer) { return prose(talk + "\n" + answer); }

  /** code 에 통째로 쓴 문장 · sql · resultMap. */
  private static Map<String, MapperDoc.Node> written(String code) { return code.contains("<") ? AnswerMerge.parts(MapperDoc.parse(MapperPart.whole(code, null))) : Map.of(); }

  /** code 에 끝까지 쓴 문장 · sql · resultMap 만. mapper 태그로 감싼 글도 이어 붙일 수 있다. */
  private static String bare(String code) {
    String whole = MapperPart.whole(code, null);
    return written(code).values().stream().map(n -> whole.substring(n.start, n.end)).filter(t -> t.endsWith("/>") || t.matches("(?s)<(\\w++).*</\\1>")).collect(Collectors.joining("\n"));
  }

  /** mapper 에 written 의 것을 넣은 글. 다른 원본의 것은 넣지 않고, all 이 아니면 어느 원본에도 없는 새것만 넣는다. */
  private static String merged(String mapper, String written, List<Source> sources, boolean all) {
    if (written.isEmpty()) return mapper;
    Set<String> own = AnswerMerge.parts(MapperDoc.parse(mapper)).keySet();
    Set<String> known = new LinkedHashSet<>();
    for (Source s : sources) known.addAll(AnswerMerge.parts(MapperDoc.parse(s.text())).keySet());
    String whole = MapperPart.whole(written, null);
    StringBuilder mine = new StringBuilder();
    written(written).forEach((key, n) -> {
      if (all && own.contains(key) || !own.contains(key) && !known.contains(key)) mine.append(whole, n.start, n.end).append('\n');
    });
    return mine.isEmpty() ? mapper : AnswerMerge.merge(mapper, mine.toString()).text();
  }

  /** 「변경 전」 이라고 적고 보인 코드. */
  private static final Pattern OLD_LABEL = Pattern.compile("(?:변경|수정)\\s*+전|(?:기존|원본|현재)(?:\\s*+(?:코드|쿼리))?+[\\s\\p{P}*]*+$|^[\\s\\p{P}#*]*+전[\\s\\p{P}*]*+$");

  /** 코드 바로 위의 말 told 가 「변경 전」 이라고 적은 것인가. */
  static boolean old(String told) { return OLD_LABEL.matcher(lastLine(told)).find(); }

  /** blocks 의 k 번째가 「변경 전」 으로 보인 쿼리들이고 뒤에 고친 것이 따로 있는가. */
  private static boolean replaced(List<AiMarkdown.Block> blocks, int k) {
    if (!blocks.get(k).code() || blocks.get(k - 1).code() || !old(blocks.get(k - 1).text())) return false;
    Set<String> keys = written(blocks.get(k).text()).keySet();
    return !keys.isEmpty() && blocks.subList(k + 1, blocks.size()).stream().anyMatch(b -> b.code() && written(b.text()).keySet().containsAll(keys));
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

  /** 묶음의 SEARCH 줄이 많이 든 파일부터. 같은 수면 차례는 그대로다. 모양이 같은 화면 둘 가운데 그 줄이 더 많은 쪽이 고치려던 파일이다. */
  private static List<Source> likely(String block, List<Source> sources) {
    Matcher m = PARTS.matcher(block.strip());
    Set<String> want = new LinkedHashSet<>();
    if (m.matches()) for (String l : m.group(1).split("\n")) if (!l.isBlank()) want.add(l.strip());
    Map<Source, Long> count = new HashMap<>();
    for (Source s : sources) count.put(s, s.text().lines().map(String::strip).filter(want::contains).distinct().count());
    List<Source> out = new ArrayList<>(sources);
    out.sort(Comparator.comparingLong((Source s) -> -count.get(s)));
    return out;
  }

  /** 견준 것을 짚어 한 번 더 묻는 글. */
  public static String again(Result r, List<Source> sources) {
    StringBuilder b = new StringBuilder("[Moa 확인] 위 답을 지금 소스에 넣어 보았다.\n");
    if (!r.failed().isEmpty()) {
      b.append("아래 묶음은 원본에서 자리를 찾지 못했거나 여러 곳이다. 묶음 바로 앞에 고치는 파일 이름과 쿼리 id 를 적고, SEARCH 에는 원본에 있는 줄을 빈칸까지 그대로, 한 곳만 맞게 앞뒤 줄까지 적는다. 새로 만드는 파일의 코드면 앞에 「새 파일: 경로/이름.확장자」 를 적고 처음부터 끝까지 쓴다.\n");
      for (String f : r.failed()) {
        b.append(f.strip()).append("\n---\n");
        for (Source s : likely(f, sources)) {
          String near = AiEdits.nearest(s.text(), f.replaceFirst("(?s)^\\s*<{5,}[^\\n]*\\n", ""));
          if (near.isEmpty()) continue;
          b.append(s.name()).append(" 에서 비슷한 줄이다. 앞의 「숫자: 」 는 줄 번호라 SEARCH 에 적지 않는다.\n").append(near).append("---\n");
          break;
        }
        b.append(why(f, sources));
      }
    }
    List<String> lost = new ArrayList<>(r.lost());
    List<String> wrong = new ArrayList<>(lost);
    wrong.removeIf(l -> !FrontLinks.broken(l));
    lost.removeAll(wrong);
    List<String> nulls = new ArrayList<>(lost);
    nulls.removeIf(l -> !AnswerNulls.missing(l));
    lost.removeAll(nulls);
    if (!nulls.isEmpty()) b.append("새로 쓴 조건은 칼럼이 NULL 인 행까지 뺀다. 이 프로젝트의 다른 쿼리는 같은 칼럼을 NULL 도 같이 본다. NULL 인 행을 일부러 빼는 것이 아니면 「→」 뒤처럼 고친다. XML 에서 부등호는 <![CDATA[<>]]> 로 쓴다.\n- ").append(String.join("\n- ", nulls)).append('\n');
    if (!lost.isEmpty()) b.append("원본에 있던 것이 빠지거나 달라졌다. 요청에 꼭 필요해서 바꾼 것이 아니면 원본대로 둔다.\n- ").append(String.join("\n- ", lost)).append('\n');
    if (!wrong.isEmpty()) b.append("프로젝트의 소스 · DTO 와 맞지 않는다. 이름을 지어내지 말고 받은 소스에 있는 이름으로 고친다. 새로 필요한 것이면 그 파일도 같이 고친다.\n- ").append(String.join("\n- ", wrong)).append('\n');
    return b.append("맞게 들어간 묶음과 새 파일은 이미 소스에 넣었으니 다시 쓰지 않는다. 짚은 것만 묶음으로 다시 쓴다. SEARCH 에는 지금 소스의 줄을 적는다.\n").append(CHANGE).toString();
  }

  /** 자리를 찾지 못한 묶음의 까닭: REPLACE 의 줄이 이미 원본에 있거나, SEARCH 가 여러 곳에 맞는다. 알 수 없으면 빈 글. */
  static String why(String block, List<Source> sources) {
    Matcher m = PARTS.matcher(block.strip());
    if (!m.matches()) return "";
    for (Source s : sources) {
      List<Integer> search = spots(s.text(), m.group(1));
      if (search.size() > 1) return "SEARCH 가 " + s.name() + " 의 " + search.size() + "곳(" + search.toString().replaceAll("[\\[\\]]", "") + "줄)에 맞는다. 앞뒤 줄을 더 적어 한 곳만 맞게 한다.\n---\n";
      List<Integer> done = search.isEmpty() ? spots(s.text(), m.group(2)) : List.of();
      if (!done.isEmpty()) return "REPLACE 에 적은 줄이 " + s.name() + " 의 " + done.get(0) + "줄에 이미 그대로 있다. 이미 고쳐져 있으면 이 묶음은 다시 쓰지 않는다.\n---\n";
    }
    return "";
  }

  /**
   * answer 에서, 앞에서 고친 파일(원본은 was, 지금 글은 now)에 이미 넣은 것을 또 쓴 묶음을 뺀 글. 넣으면 같은 줄이 두 번 들어간다.
   * 묶음이 말한 곳이나, 말하지 않았으면 sources 가운데 하나에라도 아직 고치지 않은 SEARCH 자리가 있으면 거기 넣을 것일 수 있어 둔다.
   */
  static String unrepeated(String answer, String was, Source now, List<Source> sources) {
    List<int[]> blocks = AiEdits.blocks(answer);
    for (int k = blocks.size() - 1; k >= 0; k--) {
      int[] at = blocks.get(k);
      String block = answer.substring(at[0], at[1]);
      String told = FENCED.matcher(answer.substring(k == 0 ? 0 : blocks.get(k - 1)[1], at[0])).replaceAll("");
      // 확장자 없이 적은 이름이 다른 파일의 것이면 거기 넣을 것이다.
      if (!mentioned(told, now.name()) && sources.stream().anyMatch(s -> s.path() != null && mentioned(told, s.name()))) continue;
      if (!put(block, told, was, now) || open(block, told, now, sources)) continue;
      AiCuts.note("이미 넣은 묶음", now.name() + " 에 이미 넣은 것을 또 써서 넘김: " + block);
      answer = answer.substring(0, at[0]) + answer.substring(at[1]);
    }
    return answer;
  }

  /** 답에서 block 바로 위에 적은 말. 없으면 빈 글. */
  static String told(String answer, String block) {
    int from = 0;
    for (int[] at : AiEdits.blocks(answer)) {
      if (answer.substring(at[0], at[1]).strip().equals(block.strip())) return FENCED.matcher(answer.substring(from, at[0])).replaceAll("");
      from = at[1];
    }
    return "";
  }

  /** 묶음이 바꿀 것이 now 에, told 가 쿼리 · 메서드를 말했으면 거기에, 이미 들어갔는가. told 가 다른 파일을 말했으면 아니다. */
  static boolean put(String block, String told, String was, Source now) {
    Matcher m = PARTS.matcher(block.strip());
    if (!m.matches()) return false;
    List<String> files = AiLinks.files(told);
    if (!files.isEmpty() && files.stream().noneMatch(f -> at(now, f))) return false;
    Unit u = aimed(now, told);
    String text = u == null ? now.text() : now.text().substring(u.from, u.to);
    String old = u == null ? was : units(was).stream().filter(w -> w.key.equals(u.key)).findFirst().map(w -> was.substring(w.from, w.to)).orElse("");
    if (m.group(2).isBlank()) return spots(text, m.group(1)).size() < spots(old, m.group(1)).size();
    // 원본에도 있던 줄이면, 줄을 더하는 묶음일 때만 늘었는지 본다.
    int before = spots(old, m.group(2)).size();
    return spots(text, m.group(2)).size() > before && (before == 0 || !spots(m.group(2), m.group(1)).isEmpty());
  }

  /** told 가 말한 쿼리나 메서드 하나. 말하지 않았거나 알 수 없으면 null. */
  private static @Nullable Unit aimed(Source s, String told) {
    List<Unit> near = backend(s) ? near(units(s.text()), told) : List.of();
    return near.size() == 1 ? near.get(0) : null;
  }

  private static boolean at(Source s, String file) { return ("/" + (s.path() == null ? s.name() : s.path())).endsWith("/" + file.replaceFirst("^@/", "")); }

  /** 묶음을 넣을 자리가 아직 남았는가. now 는 이미 넣은 파일이다. */
  private static boolean open(String block, String told, Source now, List<Source> sources) {
    Matcher m = PARTS.matcher(block.strip());
    if (!m.matches()) return false;
    Unit u = aimed(now, told);
    if (open(u == null ? now.text() : now.text().substring(u.from, u.to), m.group(1), m.group(2))) return true;
    if (!AiLinks.files(told).isEmpty()) return false;
    for (Source s : sources) {
      if (s.path() != null && s.path().equals(now.path())) continue;
      Unit same = aimed(s, told);
      // 쿼리나 메서드를 말했으면 그것이 있는 파일만 본다.
      if (u != null && same == null) continue;
      if (open(same == null ? s.text() : s.text().substring(same.from, same.to), m.group(1), m.group(2))) return true;
    }
    return false;
  }

  /** to 로 고친 자리가 아닌 곳에 from 이 있는가. 낱말 사이 빈칸의 수는 보지 않는다. */
  private static boolean open(String text, String from, String to) {
    int size = (int)from.strip().lines().count();
    int most = (int)to.strip().lines().count();
    List<Integer> done = spots(text, to);
    for (int at : spots(SPACES.matcher(text).replaceAll(" "), SPACES.matcher(from).replaceAll(" "))) if (done.stream().noneMatch(d -> d <= at && at + size <= d + most)) return true;
    return false;
  }

  private static final Pattern SPACES = Pattern.compile("[ \\t]+");

  /** part 의 줄들(앞뒤 빈칸은 보지 않음)이 text 에 그대로 이어져 있는 자리의 줄 번호들. part 가 비었으면 없다. */
  static List<Integer> spots(String text, String part) {
    List<String> want = new ArrayList<>();
    for (String l : part.strip().split("\n")) want.add(l.strip());
    List<Integer> out = new ArrayList<>();
    if (part.isBlank()) return out;
    String[] lines = text.split("\n", -1);
    for (int k = 0; k + want.size() <= lines.length; k++) {
      boolean same = true;
      for (int i = 0; i < want.size() && same; i++) same = lines[k + i].strip().equals(want.get(i));
      if (same) out.add(k + 1);
    }
    return out;
  }

  /** 있는 코드를 고쳐 달라는 질문 뒤에 붙이는, 답의 모양. */
  public static final String CHANGE = """

      [고치는 꼴] 있는 쿼리 · 자바 · 화면 코드를 고칠 때는 전체를 다시 쓰지 않는다. 바꿀 곳만 아래 묶음으로 쓰면 Moa 가 원본에 끼워 완성된 코드로 보여 준다.
      <<<<<<< SEARCH
      원본에서 바꿀 줄들(빈칸 · 주석까지 그대로, 그 자리를 찾을 만큼만)
      =======
      바꾼 줄들
      >>>>>>> REPLACE
      - SEARCH 에 적은 줄 가운데 REPLACE 에 다시 적지 않은 줄은 지워진다. 남길 줄은 REPLACE 에도 그대로 적는다.
      - 묶음마다 바로 앞에 파일 이름과 쿼리 id 나 메서드, 무엇을 왜 바꾸는지 한 줄을 쓴다(예: `파일이름.java` 의 `메서드`: …). 고칠 곳이 여럿이면 묶음을 여러 번 쓴다. 「전」 「후」 로 나눠 보이지 않는다.
      - 짧게 「속도 개선」 「에러 고쳐줘」 라고만 해도 요청에 필요한 줄만 바꾼다. 결과로 나오는 행과 값은 그대로여야 한다.
      - 쿼리: 조회 칼럼과 그 식 · 테이블 별칭 · 상수 값 · <if> 같은 태그와 조건 · #{파라미터} · 주석은 원본 그대로 둔다. 매퍼 XML 에 쓰는 부등호는 <![CDATA[<=]]> 처럼 감싼다.
      - 자바 · 화면: 주석 · 어노테이션 · import · 태그의 속성과 이벤트 · style 은 요청에 없으면 그대로 둔다. 새로 쓰는 클래스의 import 도 묶음으로 넣는다.
      - 새로 넣을 때는 넣을 자리의 앞 줄을 SEARCH 에 적고, REPLACE 에 그 줄과 새 줄을 함께 쓴다.
      - 원본에 없는 새 쿼리는 묶음 없이 코드 블록 하나에 전부 쓴다.
      - 새 파일은 코드 블록 바로 앞 줄에 「새 파일: 경로/이름.확장자」 를 적고, 파일마다 코드 블록 하나에 처음부터 끝까지 줄이지 않고 쓴다. Moa 가 그 자리에 만든다.
      - 새 화면 · 새 기능이면 돌아가는 데 필요한 파일을 빠짐없이 쓴다: DTO · 매퍼 인터페이스 · 매퍼 XML · 서비스 · 컨트롤러 · API · 화면 · 라우터. 폴더 · 이름 · 어노테이션 · 응답 모양 · 공통 컴포넌트는 받은 비슷한 기능의 소스를 그대로 따른다. 이미 있는 파일에 더할 것은 묶음으로 쓴다.
      """ + AiPrompt.COMMENTS;
}
