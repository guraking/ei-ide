package ei.db.mybatis;

import ei.db.ai.AiLinks;
import ei.db.ai.AiMarkdown;
import ei.db.front.AiEdits;
import ei.db.front.FrontCheck;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 묶음 대신 함수 · 선언 · template 을 통째로 쓴 화면 코드를, 원본의 같은 것을 바꾸는 묶음으로 만든다. IntelliJ 클래스를 쓰지 않는다.
 */
final class AnswerFront {
  private AnswerFront() {}

  private static final Pattern FENCE = Pattern.compile("(?ms)^[ \\t]*```[ \\t]*([\\w-]*)([^\\n`]*)\\n(.*?)^[ \\t]*```[ \\t]*$\\n?");
  private static final Set<String> LANGS = Set.of("", "vue", "js", "ts", "mjs", "cjs", "html", "jsx", "tsx", "jsp");
  /** 컴포넌트에 넣는 <template #footer> 나 v-if 를 쓴 것은 화면의 template 이 아니다. */
  private static final Pattern SECTION = Pattern.compile("(?is)^<(?!template\\s[^>]*(?:#|v-|slot))(template|script|style)\\b[^>]*>(?:[^\\n]*?</\\1>[ \\t]*$|.*?^</\\1>)", Pattern.MULTILINE);
  /** HTML · JSP 는 script · style 을 들여 쓴다. */
  private static final Pattern PAGE_SECTION = Pattern.compile("(?is)(?<=^[ \\t]{0,40})<(script|style)\\b[^>]*>.*?</\\1>", Pattern.MULTILINE);
  private static final Pattern IMPORT = Pattern.compile("(?m)^[ \\t]*import\\b[^;'\"\\n]*(?:\\{[^}]*}[^;'\"\\n]*)?(?:from\\s*)?['\"][^'\"\\n]+['\"][ \\t]*;?[ \\t]*$");
  private static final Pattern SCRIPT_OPEN = Pattern.compile("(?im)^<script\\b[^>]*>[ \\t]*$");
  private static final String STRINGS = "'(?:[^'\\\\\\n]|\\\\.)*+'|\"(?:[^\"\\\\\\n]|\\\\.)*+\"";
  /** 정규식의 \/* 과 image/* 는 주석을 여는 것이 아니다. */
  private static final String COMMENTS = "(?s:(?<![\\w\\\\])/\\*.*?\\*/|<!--.*?-->)|(?m:^)[ \\t]*//[^\\n]*";
  /** 따옴표 안의 글(1)이나 주석. */
  private static final Pattern NOTES = Pattern.compile("(" + STRINGS + ")|" + COMMENTS);
  private static final Pattern NOTE_HEAD = Pattern.compile("\\A(?:[ \\t]*+(?=/)(?:/\\*[^*]*+(?:\\*(?!/)[^*]*+)*+\\*/[ \\t]*+)*+(?://[^\\n]*+)?\\n)++");
  /** 조각을 읽을 때의 이름: 타입스크립트는 a.ts, 화면을 함수로 쓰는 React 는 a.tsx. */
  private static String piece(String name) { return name.matches("(?i).*\\.[jt]sx") ? "a.tsx" : "a.ts"; }

  private static Pattern section(String name) { return name.matches("(?i).*\\.(?:vue|svelte)") ? SECTION : PAGE_SECTION; }

  /** 바꿀 글과 바꾼 글. */
  private record Change(String was, String to) {}

  /** 고칠 파일과 바꿀 것들. 이미 그대로면 all 이 비었다. 어느 파일과도 상관없는 코드면 path 가 null. */
  private record Fit(@Nullable String path, List<Change> all) {}

  /**
   * fresh 는 새 파일의 코드들, talk 는 질문과 앞 대화. 어느 파일의 것인지 모르거나 원본에 없는 것이 섞였으면 그대로 두고 unplaced 에 적는다.
   * files 에는 만든 묶음이 시작하는 자리마다 고칠 파일의 경로를, wholes 에는 살펴본 코드마다 그것이 통째로 다시 쓴 파일의 경로(아니면 null)를 적는다.
   */
  static String edits(String said, List<AnswerWhole.Source> sources, Set<String> fresh, String talk, Map<Integer, String> files, Map<String, String> wholes, List<String> unplaced) {
    String answer = DIFF.matcher(said).replaceAll(d -> Matcher.quoteReplacement(patched(d.group(1))));
    // 새 함수 · import 만 적은 코드를 넣을 수 있는 파일과 그 글: 하나뿐인 화면 파일, 여럿이면 답의 다른 코드가 고친 파일과 다 고친 글.
    Map<String, String> homes = new LinkedHashMap<>();
    for (AnswerWhole.Source s : sources) if (s.path() != null && FrontCheck.reads(s.name())) homes.put(s.path(), s.text());
    boolean one = homes.size() == 1;
    if (!one) homes.clear();
    // 통째로도 쓰고 조각으로도 고친 화면 파일. 이런 파일은 통째로 쓴 글도 묶음으로 만들어 차례대로 넣는다.
    Set<String> mixed = new HashSet<>();
    // import 와 이름만 짓는 코드는 다른 코드를 다 넣은 글을 보아야 어느 파일의 것인지 안다.
    boolean gives = !one && FENCE.matcher(answer).results().anyMatch(f -> !gives(f.group(3)).isEmpty());
    for (int pass = 1; ; pass++) {
      files.clear();
      wholes.clear();
      unplaced.clear();
      // 뒤의 코드는 앞의 코드를 넣은 글에서 자리를 찾는다. 둘 다 쓴 import · 선언이 두 번 들어가지 않는다.
      List<AnswerWhole.Source> now = new ArrayList<>(sources);
      int had = mixed.size();
      Set<String> sure = new LinkedHashSet<>();
      String out = edits(answer, sources, now, fresh, talk, homes, mixed, sure, files, wholes, unplaced);
      boolean more = mixed.size() > had;
      if (!one && (gives || !unplaced.isEmpty())) for (String p : moved(sources, now)) if (sure.contains(p)) more |= !text(now, p).equals(homes.put(p, text(now, p)));
      if (!more || pass == PASSES) return out;
    }
  }

  private static final Pattern DIFF = Pattern.compile("(?ms)^```[ \\t]*(?:diff|patch)[^\\n`]*\\n(.*?)^```[ \\t]*$\\n?");
  private static final Pattern DIFF_HEAD = Pattern.compile("(?m)^(?:@@[^\\n]*|diff --git [^\\n]*|index [^\\n]*|--- [^\\n]*\\n\\+\\+\\+ [^\\n]*)\\n");

  /** diff 를 SEARCH/REPLACE 묶음들로. 옛 줄이 없는 것은 코드 블록이다. */
  private static String patched(String diff) {
    StringBuilder out = new StringBuilder();
    for (String hunk : DIFF_HEAD.split(diff)) {
      if (hunk.isBlank()) continue;
      List<String> was = new ArrayList<>();
      List<String> to = new ArrayList<>();
      for (String l : hunk.stripTrailing().split("\n")) {
        String line = l.isEmpty() || " +-".indexOf(l.charAt(0)) < 0 ? l : l.substring(1);
        if (!l.startsWith("+")) was.add(line);
        if (!l.startsWith("-")) to.add(line);
      }
      if (was.equals(to) || String.join("", was).isBlank()) out.append("```\n").append(was.equals(to) ? hunk.stripTrailing() : String.join("\n", to)).append("\n```\n");
      else out.append("<<<<<<< SEARCH\n").append(String.join("\n", was)).append("\n=======\n").append(String.join("\n", to)).append("\n>>>>>>> REPLACE\n\n");
    }
    return out.toString();
  }

  /** 글이 바뀐 파일들. */
  private static Set<String> moved(List<AnswerWhole.Source> was, List<AnswerWhole.Source> now) {
    Set<String> out = new LinkedHashSet<>();
    for (int k = 0; k < now.size(); k++) if (now.get(k) != was.get(k)) out.add(now.get(k).path());
    return out;
  }

  /** 답의 다른 코드가 고친 파일을 알고 다시 살펴보는 수. */
  private static final int PASSES = 5;

  private static String edits(String answer, List<AnswerWhole.Source> sources, List<AnswerWhole.Source> now, Set<String> fresh, String talk, Map<String, String> homes, Set<String> mixed, Set<String> sure, Map<Integer, String> files, Map<String, String> wholes, List<String> unplaced) {
    Matcher m = FENCE.matcher(answer);
    StringBuilder out = new StringBuilder();
    int from = 0;
    int read = 0;
    // 새 파일의 코드가 끝난 곳. 그 위의 글은 다음 코드를 말한 것이 아니다.
    int made = 0;
    // 바로 앞의 코드가 고친 파일과 그 코드가 끝난 곳.
    String prev = null;
    int end = 0;
    // 바로 앞에 옛 코드라고 보인 코드.
    String oldCode = null;
    // 파일마다 앞의 코드가 쓴 줄. 자리를 찾지 못한 코드와 글이 짚은 파일.
    Map<String, Set<String>> put = new HashMap<>();
    Map<String, String> left = new LinkedHashMap<>();
    // 조각으로 고친 파일. 앞의 코드가 새로 만든 이름.
    Set<String> pieces = new HashSet<>();
    Set<String> given = new HashSet<>();
    while (m.find()) {
      // 목록 안에 들여 쓴 블록은 그만큼 당긴다.
      int indent = m.group().indexOf('`');
      String own = (indent == 0 ? m.group(3) : m.group(3).replaceAll("(?m)^[ \\t]{1," + indent + "}", "")).stripTrailing();
      String lang = m.group(1).isEmpty() ? "" : AiMarkdown.extension(m.group(1));
      boolean isNew = fresh.contains(own) || fresh.contains(m.group(3));
      Set<String> had = Set.copyOf(given);
      if (LANGS.contains(lang)) given.addAll(fresh(own, isNew ? answer.substring(Math.max(from, made), m.start()) : "", sources));
      if (isNew) made = m.end();
      boolean style = !isNew && STYLES.contains(lang) && sources.stream().anyMatch(s -> s.path() != null && PAGE.matcher(s.name()).find()) && !STYLE_FILE.matcher(answer.substring(Math.max(from, made), m.start())).find();
      String replaced = oldCode;
      oldCode = null;
      if (isNew || !LANGS.contains(lang) && !STYLES.contains(lang) || AiEdits.marked(own)) continue;
      if (STYLES.contains(lang)) {
        String above = FENCE.matcher(answer.substring(Math.max(from, made), m.start())).replaceAll("");
        String path = sheet(own, above, now);
        String was = path == null ? "" : text(now, path);
        String to = path == null || AnswerWhole.wholeFile(path, was, own, talk) || has(was, own) ? was : rules(was, own);
        if (to == null || path == null && !style && (STYLE_FILE.matcher(above).find() || now.stream().anyMatch(s -> s.path() != null && STYLE_FILE.matcher(s.name()).find()))) left.put(own, path == null ? "" : path);
        String block = "<<<<<<< SEARCH\n" + was + "\n=======\n" + to + "\n>>>>>>> REPLACE";
        if (path != null && to != null && !to.equals(was) && apply(now, path, block)) {
          out.append(answer, from, m.start());
          files.put(out.length(), path);
          out.append(block).append('\n');
          from = m.end();
          prev = path;
          end = from;
        }
        else if (path != null && to != null && !to.equals(was)) left.put(own, path);
        if (path != null || !style) continue;
      }
      String code = !style ? own : (lang.equals("css") ? STYLE : "<style lang=\"" + lang + "\">") + "\n" + own + "\n</style>";
      Set<String> moved = applied(now, answer.substring(read, m.start()), put);
      pieces.addAll(moved);
      sure.addAll(moved);
      read = m.end();
      String told = FENCE.matcher(answer.substring(Math.max(from, made), m.start())).replaceAll("");
      Said said = said(code, m.group(2), told, FENCE.matcher(answer.substring(0, m.start())).replaceAll(""), now);
      if (said.old || said.wrong) oldCode = code;
      // 글 없이 이어 쓴 import · 선언은, 다른 파일에 있는 것이 아니면 앞의 코드와 같은 파일의 것이다.
      if (prev != null && said.file == null && said.under == null && answer.substring(end, m.start()).isBlank() && !gives(code).isEmpty() && !brings(code, prev, now)) said = said.at(prev, now, gives(code));
      // 글 없이 이어 쓴 다른 코드는, 코드로 정할 수 없을 때만 앞의 코드와 같은 파일의 것으로 본다.
      if (prev != null && said.file == null && said.under == null && said.weak == null && answer.substring(end, m.start()).isBlank()) said = said.next(prev);
      if (style && said.file == null && said.under == null) {
        // 고르는 이름이 화면에 있는 파일, 없으면 앞의 코드를 넣은 화면의 것이다.
        Set<String> picks = PICK.matcher(code).results().map(p -> p.group(1)).collect(Collectors.toSet());
        String at = only(now.stream().filter(s -> s.path() != null && PAGE.matcher(s.name()).find() && picks.stream().anyMatch(p -> picked(s.text(), p))).map(AnswerWhole.Source::path).collect(Collectors.toSet()));
        if (at == null && prev != null && PAGE.matcher(prev).find()) at = prev;
        if (at != null) said = said.at(at, List.of(), Set.of());
      }
      String word = said.file != null ? said.file : said.under;
      String rest = answer.substring(0, m.start()) + answer.substring(m.end());
      // 옛 코드라고 했어도 원본에 없는 줄이 있으면 고친 코드다.
      Set<String> body = own(code);
      boolean old = said.old && (DOTS.matcher(code).find() || sources.stream().anyMatch(s -> kept(s, body) == body.size()));
      // 옛 코드에서 줄을 뺀 것이다. 원본에 있는 줄뿐이라 그 자리를 모르면 다시 묻는다.
      boolean less = replaced != null && !old && !said.wrong && AFTER.matcher(said.near.lines().findFirst().orElse("")).find() && shorter(replaced, code);
      Fit cut = less ? cut(code, replaced, word, now) : null;
      if (less && cut == null && shown(code, sources, word, true)) {
        if (!shown(replaced, sources, word, true) || shown(replaced, now, word, true)) unplaced.add(code);
        continue;
      }
      // 앞의 코드가 새로 만든 것을 쓰는 보기다. 있던 함수의 줄이 남아 있으면 그 함수를 고친 것이다.
      boolean sample = USAGE.matcher(said.near).find() && !keeps(code, now);
      boolean novel = sample && had.stream().anyMatch(n -> uses(code, n));
      if (novel && said.file == null && said.weak == null) continue;
      // 새로 만든 것을 쓰지 않으면서 고친다고 했으면 보기가 아니다.
      sample = novel || sample && !MODIFIES.matcher(said.near).find();
      // 새로 만든 것을 불러오면서 있던 함수의 줄을 남기지 않은 코드는, 어느 파일의 것이라고 말하지 않았으면 보기일 수 있다.
      boolean brought = said.file == null && said.weak == null && !CHANGES.matcher(said.near).find() && IMPORT.matcher(code).results().anyMatch(i -> !Collections.disjoint(read(i.group()).all, had)) && !keeps(code, now);
      // 원본을 다시 보인 것이다. 주석만 다른 것도 주석을 고치거나 지운 것이 아니면 그렇다. 여러 파일에서 이름만 짓는 코드는 그것이 없는 파일의 것일 수 있다.
      String where = word != null ? word : said.weak;
      boolean gives = where == null && now.size() > 1 && !gives(code).isEmpty();
      if (cut == null && !gives && (shown(code, sources, where, false) || !NOTED.matcher(talk).find() && !(NOTED.matcher(said.near).find() && CHANGES.matcher(said.near).find()) && !SECTION.matcher(code).find() && (noted(code, sources) || !CHANGES.matcher(said.near).find() && !DROPS.matcher(said.near).find()) && shown(code, sources, where, true) && (AiEdits.marked(rest) || FENCE.matcher(rest).results().anyMatch(f -> !shown(f.group(3), sources, null, true))))) continue;
      // 있던 함수를 어느 파일의 것인지 말하고 다시 보인 것이다.
      String sentence = said.near.lines().findFirst().orElse("");
      if (cut == null && said.file == null && gives(code).isEmpty() && !ADDS.matcher(sentence).find() && sources.stream().anyMatch(s -> s.path() != null && shown(code, List.of(s), null, false) && (mentioned(sentence, s.path(), sources) || EXPORTED.matcher(code).find() && where != null && PAGE.matcher(where).find()))) continue;
      // 고르라고 적은 둘째 방법은 첫째 방법과 같이 넣지 않는다.
      if ((prev != null || !pieces.isEmpty()) && (!IMPROVES.matcher(told).find() || again(code, answer.substring(0, m.start()))) && ANOTHER.matcher(said.near + "\n" + told.lines().filter(l -> HEADING.matcher(l).matches()).collect(Collectors.joining("\n"))).find()) {
        wholes.put(code.strip(), null);
        continue;
      }
      // 「비어 있으면 안 됩니다」 는 틀린 코드를 보인 것이 아니라 고친 까닭이다. 같은 것을 또 썼으면 어느 것이 맞는지 모른다.
      boolean wrong = said.wrong && (!MUST_NOT.matcher(said.near).find() || again(code, rest));
      // 여는 ` 뒤로 닫지 않은 것은 쓰다 끊긴 코드다.
      if (code.chars().filter(c -> c == '`').count() % 2 == 1 && UNCLOSED.matcher(code).find()) {
        left.put(code, where != null ? where : "");
        continue;
      }
      Fit fit = cut != null ? cut : wrong || (sample || brought) && overwrites(code, now) ? null : changes(code, lang.isEmpty(), said, now, homes, wholes, mixed, talk, rest);
      if (fit == null && !wrong && !said.shows && !old) fit = placed(code, replaced, said, now, talk);
      if (fit == null && !wrong && !said.shows && !old && replaced == null) fit = inside(code, said, now);
      // 어디에 넣을지 말하지 않고 새로 선언한다고 한 것은, 다른 파일에 이미 있어도 넣지 못했다고 알린다.
      boolean lone = gives && !IMPORT.matcher(code).find() && ADDS.matcher(said.near.lines().findFirst().orElse("")).find();
      if (fit == null || lone && fit.all.isEmpty()) {
        if (!((wrong || old) && again(code, rest)) && !(SAMPLE.matcher(said.near).find() && LITERAL.matcher(QUOTED.matcher(code).replaceAll(" ")).matches())) left.put(code, where != null ? where : lone ? NOWHERE : "");
        continue;
      }
      // 앞에서 고친 함수를 원본대로 다시 쓴 것은 다른 것을 고치며 같이 보인 것이다.
      String first = fit.path == null ? "" : text(sources, fit.path);
      List<Change> all = fit.all.stream().filter(c -> first.contains(c.was) || !stands(silent(first), silent(c.to))).toList();
      if (all.isEmpty()) continue;
      if (wholes.get(code.strip()) == null) pieces.add(fit.path);
      // import 만 넣은 파일은 아직 모르는 것이다.
      if (!gives || !IMPORT.matcher(code).find()) sure.add(fit.path);
      List<AnswerWhole.Source> before = List.copyOf(now);
      List<String> blocks = new ArrayList<>();
      boolean whole = true;
      for (Change c : all) {
        blocks.add("<<<<<<< SEARCH\n" + c.was + "\n=======\n" + c.to + "\n>>>>>>> REPLACE");
        whole &= apply(now, fit.path, blocks.get(blocks.size() - 1));
      }
      whole &= doubled(fit.path, text(now, fit.path)) <= doubled(fit.path, text(before, fit.path));
      Set<String> was = lines(text(before, fit.path));
      Set<String> is = lines(text(now, fit.path));
      Set<String> wrote = put.computeIfAbsent(fit.path, x -> new HashSet<>());
      Set<String> lost = new HashSet<>(wrote);
      lost.removeAll(is);
      // 같은 것을 두 번 쓴 답은 뒤의 것이 맞다. 뒤의 것이 옛 코드라고 했으면 넣지 않고, 앞의 것이 쓴 이름을 빠뜨렸으면 앞의 것을 모르고 쓴 것일 수 있어 다시 묻는다.
      if (!whole || !lost.isEmpty() && (old || !FINAL.matcher(said.near).find() && !DROPS.matcher(said.near).find() && !words(lines(code)).containsAll(words(lost)))) {
        for (int k = 0; k < now.size(); k++) now.set(k, before.get(k));
        if (!whole) left.put(code, fit.path);
        else if (!old) unplaced.add(code);
        continue;
      }
      wrote.removeAll(lost);
      for (String l : is) if (!was.contains(l) && !l.startsWith(LOG)) wrote.add(l);
      for (String l : lines(code)) if (is.contains(l) && !l.startsWith(LOG)) wrote.add(l);
      out.append(answer, from, m.start());
      for (String block : blocks) {
        files.put(out.length(), fit.path);
        out.append(block).append('\n');
      }
      from = m.end();
      prev = fit.path;
      end = from;
    }
    // 답이 import 에서 뺐고 이제 쓰지 않는 이름은 뺀다.
    for (String path : new LinkedHashSet<>(files.values())) for (Change c : unused(text(sources, path), text(now, path), text(applying(now, answer.substring(read)), path), answer)) {
      String block = "<<<<<<< SEARCH\n" + c.was + "\n=======\n" + c.to + "\n>>>>>>> REPLACE";
      if (!apply(now, path, block)) continue;
      files.put(out.length(), path);
      out.append(block).append('\n');
    }
    Set<String> moved = applied(now, answer.substring(read), put);
    pieces.addAll(moved);
    sure.addAll(moved);
    for (String p : wholes.values()) if (p != null && pieces.contains(p) && PAGE.matcher(p).find()) mixed.add(p);
    // 고친 글이나 통째로 쓴 글에 들어 있으면 짚어 보인 것이다.
    List<AnswerWhole.Source> last = new ArrayList<>(now);
    wholes.forEach((code, path) -> { if (path != null) last.add(new AnswerWhole.Source("", path, code, true)); });
    List<AnswerWhole.Source> changed = last.stream().filter(s -> s.path() != null && !s.text().equals(text(sources, s.path()))).toList();
    for (Map.Entry<String, String> e : left.entrySet()) {
      boolean nowhere = e.getValue().equals(NOWHERE);
      if (!shown(e.getKey(), nowhere ? changed : last, nowhere || e.getValue().isEmpty() ? null : e.getValue(), true) && changed.stream().noneMatch(s -> excerpt(e.getKey(), s.text(), text(sources, s.path())))) unplaced.add(e.getKey());
    }
    return out.append(answer.substring(from)).toString();
  }

  private static List<AnswerWhole.Source> applying(List<AnswerWhole.Source> now, String said) {
    List<AnswerWhole.Source> out = new ArrayList<>(now);
    applied(out, said, new HashMap<>());
    return out;
  }

  /** 답(answer)의 import 줄이 뺀 이름 가운데, 원본(was)에서는 썼는데 다 고친 글(last)에서 쓰지 않는 것을 now 의 import 에서 빼는 것. */
  private static List<Change> unused(String was, String now, String last, String answer) {
    List<Import> said = FENCE.matcher(answer).results().flatMap(f -> IMPORT.matcher(f.group(3)).results()).map(i -> read(i.group())).filter(Import::braces).toList();
    List<Change> out = new ArrayList<>();
    if (said.isEmpty()) return out;
    Set<String> had = IMPORT.matcher(was).results().flatMap(i -> read(i.group()).all.stream()).collect(Collectors.toSet());
    String before = IMPORT.matcher(was).replaceAll("");
    String after = IMPORT.matcher(last).replaceAll("");
    for (Matcher i = IMPORT.matcher(now); i.find(); ) {
      Import is = read(i.group());
      List<Import> same = said.stream().filter(o -> o.spec.equals(is.spec) && is.all.containsAll(o.all)).toList();
      if (!is.braces || same.isEmpty() || !last.contains(i.group())) continue;
      String to = i.group();
      for (String n : is.all) if (!n.equals(is.main) && had.contains(n) && same.stream().noneMatch(o -> o.all.contains(n)) && uses(before, n) && !uses(after, n)) to = to.replaceFirst("([{,]\\s*)(?:type\\s+)?(?:[\\w$]+\\s+as\\s+)?" + Pattern.quote(n) + "\\s*,\\s*|\\s*,\\s*(?:type\\s+)?(?:[\\w$]+\\s+as\\s+)?" + Pattern.quote(n) + "(?=\\s*})", "$1");
      if (!to.equals(i.group())) out.add(new Change(i.group(), to));
    }
    return out;
  }

  /** code 가 고친 글(now)의 줄을 차례대로 골라 적은 것인가. 이 답이 새로 넣은 줄이 하나는 있어야 한다. */
  private static boolean excerpt(String code, String now, String was) {
    // const { a } = b() 는 const { a, c } = b() 에서 고른 것이 아니다.
    if (!gives(code).isEmpty()) return false;
    List<String> lines = pieces(code);
    Set<String> old = new HashSet<>(pieces(was));
    int k = 0;
    for (String l : pieces(now)) if (k < lines.size() && l.equals(lines.get(k))) k++;
    return k == lines.size() && lines.stream().anyMatch(l -> !old.contains(l));
  }

  /** 태그나 { 로 시작하는 조각을 넣을 하나뿐인 자리. was 는 바로 앞에 옛 코드로 보인 코드. 한 파일의 두 곳에 맞거나, 줄 · 이름 · 글로도 파일을 정할 수 없으면 null. */
  private static @Nullable Fit placed(String code, @Nullable String was, Said said, List<AnswerWhole.Source> all, String talk) {
    String word = said.file != null ? said.file : said.under;
    boolean tag = tagged(without(NOTES, code));
    if (!tag && was == null || ELLIPSIS.matcher(code).find() || SECTION.matcher(code).find()) return null;
    Map<String, Change> fits = new LinkedHashMap<>();
    Set<String> seen = new HashSet<>();
    for (AnswerWhole.Source s : all) {
      if (s.path() == null || !seen.add(s.path()) || !FrontCheck.reads(s.name()) || word != null && !at(s.path(), word) || AiEdits.elided(s.text(), code)) continue;
      String own = named(code, s.name(), s.text());
      tag = tagged(own);
      Change c = was == null ? null : swapped(s.text(), was, own);
      if (c == null && tag) c = inserted(s.text(), own);
      if (c == null && tag) c = element(s.text(), own, talk);
      if (c == null && tag) c = wrapped(s.text(), own, talk);
      if (c == null) continue;
      // 줄 가운데의 태그는 그 앞의 글을 그대로 두고 바꾼다.
      int at = s.text().indexOf(c.was);
      String front = s.text().substring(s.text().lastIndexOf('\n', at) + 1, Math.max(at, 0));
      if (tag && !front.isBlank()) c = line(s.text(), front + c.was, front + c.to);
      if (s.text().indexOf(c.was) != s.text().lastIndexOf(c.was)) return null;
      fits.put(s.path(), c);
    }
    if (fits.size() > 1) fits.keySet().retainAll(tie(fits.keySet(), all, code, names(code.stripLeading().startsWith("<") ? bound(code) : code, all, Set.of()), said.all, said.weak));
    return fits.size() != 1 ? null : new Fit(fits.keySet().iterator().next(), List.copyOf(fits.values()));
  }

  /** :show="a" · @click="b" · {{ c }} 의 값. */
  private static final Pattern VALUES = Pattern.compile("\\s(?::|@|v-)[\\w.:@#\\[\\]-]*+=\"([^\"]*+)\"|\\{\\{([^}]*+)}}");

  /** 태그의 값과 {{ }} 에 쓴 이름을 script 에서 쓰는 모양으로 적은 글. */
  private static String bound(String code) {
    StringBuilder out = new StringBuilder();
    for (Matcher b = VALUES.matcher(code); b.find(); ) for (Matcher n = USED.matcher(QUOTED.matcher(b.group(1) != null ? b.group(1) : b.group(2)).replaceAll(" ")); n.find(); ) out.append("\nthis.").append(n.group()).append("; ").append(n.group()).append(';');
    return out.toString();
  }

  /** 옛 코드 다음에 고친 코드를 보인다는 말. 「수정할 부분」 은 아니다. */
  private static final Pattern AFTER = Pattern.compile("(?i)(?:수정|변경|바꾼|고친|개선|적용|제거|삭제)[된한]? ?(?:후|코드|내용|버전|결과)?[^\\w가-힣]*$|(?:수정|변경|제거|삭제)(?:합니다|하세요|했습니다|하면 됩니다)|(?:아래|다음|이렇게)[^\\n]*(?:수정|변경|바꾸|바꿉|바꿔|고치|고칩|고쳐)(?!할)|\\bafter\\b|\\bto-?be\\b");

  /** 견줄 줄들: 주석과 빈 줄, 끝의 쉼표 · 세미콜론을 뺀다. */
  private static List<String> stripped(String code) { return without(NOTES, code).lines().map(l -> l.strip().replaceAll("[,;]++$", "")).filter(l -> !l.isEmpty()).toList(); }

  /** code 가 was 에서 줄만 뺀 것인가. */
  private static boolean shorter(String was, String code) {
    List<String> lines = stripped(code);
    int k = 0;
    List<String> all = stripped(was);
    for (String l : all) if (k < lines.size() && l.equals(lines.get(k))) k++;
    return k > 0 && k == lines.size() && k < all.size();
  }

  /** 옛 코드 was 가 하나뿐인 파일의 한 곳에 그대로 있으면 그것을 줄을 뺀 code 로 바꾸는 것. 함수의 머리와 끝을 같이 뺀 것은 안쪽만 보인 것일 수 있어 null. */
  private static @Nullable Fit cut(String code, String was, @Nullable String word, List<AnswerWhole.Source> all) {
    List<String> had = stripped(was);
    List<String> is = stripped(code);
    boolean inner = !had.get(0).equals(is.get(0)) && !had.get(had.size() - 1).equals(is.get(is.size() - 1));
    if (depth(was) != depth(code) || inner && (!units("a.tsx", was).isEmpty() || !had.subList(1, had.size() - 1).equals(is))) return null;
    Fit out = null;
    Set<String> seen = new HashSet<>();
    for (AnswerWhole.Source s : all) {
      if (s.path() == null || !seen.add(s.path()) || !FrontCheck.reads(s.name()) || word != null && !at(s.path(), word)) continue;
      Change c = replaced(s.text(), was, named(code, s.name(), s.text()));
      if (c == null) continue;
      if (out != null || s.text().indexOf(c.was) != s.text().lastIndexOf(c.was)) return null;
      out = new Fit(s.path(), List.of(c));
    }
    return out;
  }

  /** 새로 만든 것을 쓰는 보기라는 말. */
  private static final Pattern USAGE = Pattern.compile("(?:사용|호출) ?(?:방법|예)|사용법|예시|예제|예를 들|사용하는 (?:화면|컴포넌트|페이지|곳|쪽)에서|(?:화면|컴포넌트|페이지)에서[^\\n]*(?:호출|사용)(?:하면 됩|할 수 있|하는 방법|할 때)|(?:화면|컴포넌트|페이지)에서[^\\n]*쓸 (?:때|수 있)|(?:다음|아래)(?:과|와)? ?같이 (?:사용|호출)|(?i:\\b(?:example|usage)\\b)");

  /** code 가 새로 만든, 받은 파일에 없던 이름들. 새 파일이면 said 에 적은 파일 이름도 든다. */
  private static Set<String> fresh(String code, String said, List<AnswerWhole.Source> sources) {
    Set<String> out = new HashSet<>();
    for (FrontCheck.Unit u : units("a.tsx", code)) if (!HOOKS.contains(u.name())) out.add(u.name());
    for (Matcher f = FILE_NAME.matcher(said); f.find(); ) out.add(f.group().replaceFirst("^.*[/\\\\]", "").replaceFirst("\\..*$", ""));
    out.removeIf(n -> n.isEmpty() || sources.stream().anyMatch(s -> uses(s.text(), n)));
    return out;
  }

  /** code 의 함수와 이름이 같은 원본의 함수들 가운데, 그 안의 줄이 절반 넘게 code 에 남은 것이 있는가. */
  private static boolean keeps(String code, List<AnswerWhole.Source> sources) {
    Set<String> is = lines(code);
    return overwritten(code, sources).anyMatch(b -> {
      List<String> inner = b.lines().skip(1).map(l -> l.strip().replaceAll("[,;]++$", "")).filter(l -> l.matches(".*\\w.*")).toList();
      return !inner.isEmpty() && inner.stream().filter(is::contains).count() * 2 > inner.size();
    });
  }

  private static boolean overwrites(String code, List<AnswerWhole.Source> sources) { return overwritten(code, sources).findAny().isPresent(); }

  /** code 의 함수와 이름이 같은 원본의 함수들. */
  private static Stream<String> overwritten(String code, List<AnswerWhole.Source> sources) {
    Set<String> names = units("a.tsx", code).stream().map(FrontCheck.Unit::name).collect(Collectors.toSet());
    return sources.stream().filter(s -> s.path() != null && FrontCheck.reads(s.name())).flatMap(s -> units(s.name(), s.text()).stream().filter(u -> function(u) && names.contains(u.name())).map(u -> body(s.text(), u)));
  }

  /** 스타일 code 를 넣을 스타일 파일: 글(told)이 마지막에 짚은 것, 같은 것을 고르는 블록이 있는 하나뿐인 것, 화면에 스타일이 없으면 하나뿐인 것. */
  private static @Nullable String sheet(String code, String told, List<AnswerWhole.Source> sources) {
    Map<String, String> sheets = new LinkedHashMap<>();
    for (AnswerWhole.Source s : sources) if (s.path() != null && STYLE_FILE.matcher(s.name()).find()) sheets.putIfAbsent(s.path(), s.text());
    for (String l : told.lines().toList().reversed()) {
      Set<String> named = sheets.keySet().stream().filter(p -> AnswerWhole.mentioned(l, p.substring(p.lastIndexOf('/') + 1))).collect(Collectors.toSet());
      if (!named.isEmpty()) return only(named);
    }
    if (STYLE_FILE.matcher(told).find() || sources.stream().anyMatch(s -> PAGE.matcher(s.name()).find() && STYLED_PAGE.matcher(s.text()).find())) return null;
    Set<String> picks = heads(code);
    Set<String> has = sheets.keySet().stream().filter(p -> !Collections.disjoint(heads(sheets.get(p)), picks)).collect(Collectors.toSet());
    return only(has.isEmpty() ? sheets.keySet() : has);
  }
  private static final Pattern STYLED_PAGE = Pattern.compile("(?i)<style\\b");

  /** 스타일이 고르는 것들. */
  private static Set<String> heads(String style) { return RULE.matcher(hollow(style)).results().map(h -> tight(h.group(1))).collect(Collectors.toSet()); }

  /** 원본의 줄 from 부터 to 까지(끝 포함)를 code 로 바꾸는 것. */
  private static Change lines(List<String> lines, int from, int to, String code) {
    String indent = AiEdits.indentAt(lines.get(from), 0);
    return new Change(String.join("\n", lines.subList(from, to + 1)), indent + AiEdits.indented(code.strip(), AiEdits.indentAt(code.stripTrailing(), code.length() - code.stripLeading().length()), indent));
  }

  private static boolean tagged(String code) { return code.stripLeading().startsWith("<") || code.stripLeading().startsWith("{"); }

  /** {조건 && <태그 … />} 로 감싸 쓴 태그 하나. 감싼 조건(1)과 태그(2). */
  private static final Pattern WRAPPED = Pattern.compile("(?s)\\s*+\\{([^<{}]*?(?:&&|\\?\\?))\\s*+\\(?\\s*+(<.*/>)\\s*\\)?\\s*}\\s*");

  /** 원본에도 같은 조건으로 감싼 태그를 고쳐 쓴 것. */
  private static @Nullable Change wrapped(String text, String code, String talk) {
    Matcher m = WRAPPED.matcher(code);
    Change c = m.matches() ? element(text, m.group(2), talk) : null;
    if (c == null) return null;
    int at = text.indexOf(c.was);
    int start = text.lastIndexOf('\n', at) + 1;
    if (at != text.lastIndexOf(c.was) || !tight(text.substring(0, at)).replaceFirst("\\(\\z", "").endsWith(tight("{" + m.group(1)))) return null;
    return line(text, text.substring(start, at) + c.was, text.substring(start, at) + c.to);
  }

  /** 바로 위 문장이 이름을 말한 하나뿐인 함수 안에서, code 의 문장 하나와 부르는 것이 같은 하나뿐인 문장을 바꾸거나 그대로 있는 줄들을 try 로 감싸는 것. */
  private static @Nullable Fit inside(String code, Said said, List<AnswerWhole.Source> all) {
    String word = said.file != null ? said.file : said.under;
    String sentence = said.near.lines().findFirst().orElse("");
    Fit out = null;
    Set<String> seen = new HashSet<>();
    if (!AnswerLoss.paired(code) || ELLIPSIS.matcher(code).find() || DOTS.matcher(code).find()) return null;
    for (AnswerWhole.Source s : all) {
      if (s.path() == null || !seen.add(s.path()) || !FrontCheck.reads(s.name()) || word != null && !at(s.path(), word) || AiEdits.elided(s.text(), code)) continue;
      List<FrontCheck.Unit> in = units(s.name(), s.text()).stream().filter(u -> function(u) && word(sentence, u.name())).toList();
      if (in.isEmpty()) continue;
      if (in.size() > 1 || out != null) return null;
      Change c = inside(s.text(), in.get(0), named(code, s.name(), s.text()).stripIndent().strip(), !MODIFIES.matcher(sentence).find() || ADDS.matcher(sentence).find());
      if (c == null || s.text().indexOf(c.was) != s.text().lastIndexOf(c.was)) return null;
      out = new Fit(s.path(), List.of(c));
    }
    return out;
  }

  /** 있는 것을 고친다는 말. */
  private static final Pattern MODIFIES = Pattern.compile("(?i)수정|변경|바꾸|바꿉|바꿔|고치|고칩|고쳐|대신|\\b(?:change|update|replace)\\b");
  private static final Pattern TRY = Pattern.compile("try\\s*+\\{");
  /** 문장이 부르는 것이나 필드의 이름. */
  private static final Pattern KEYED = Pattern.compile("(?!(?:if|for|while|switch|catch|function|else|do|throw|new)\\b)(?:return\\s++|await\\s++)*+[A-Za-z_$][\\w$.]*+\\s*+[(:]");

  /** 이름에 값을 담는 문장의 시작과, 두 줄에 이어 쓴 문장. */
  private static final Pattern MADE = Pattern.compile("(?:const|let|var)\\s++[\\w$]++\\s*+=(?![=>])");
  private static final Pattern GOES_ON = Pattern.compile("[-+*/%=&|?:<>,(\\[{][ \\t]*\\n|\\n[ \\t]*(?:[-+*/%=&|?:<>,.(\\[`])");

  private static @Nullable Change inside(String text, FrontCheck.Unit in, String code, boolean adds) {
    List<String> lines = text.lines().toList();
    int first = (int) text.substring(0, in.to() - body(text, in).length()).chars().filter(c -> c == '\n').count();
    int last = (int) text.substring(0, in.to()).chars().filter(c -> c == '\n').count();
    Matcher head = TRY.matcher(code);
    if (head.lookingAt()) {
      int end = close(code, head.end() - 1);
      String own = code.substring(head.end(), Math.max(head.end(), end - 1));
      if (!code.substring(end).stripLeading().matches("(?s)(?:catch|finally)\\b.*") || depth(own) != 0) return null;
      Change c = replaced(String.join("\n", lines.subList(first + 1, last)), own, code);
      // 감싼 줄이 만든 이름을 그 뒤에서 쓰면 감쌀 수 없다.
      String rest = c == null ? "" : text.substring(text.indexOf(c.was, in.from()) + c.was.length(), in.to());
      return c == null || declared(own).stream().anyMatch(n -> word(rest, n)) ? null : c;
    }
    Matcher made = MADE.matcher(code);
    if (made.lookingAt() && !adds) {
      List<Integer> at = java.util.stream.IntStream.range(first + 1, last).filter(k -> lines.get(k).strip().startsWith(made.group())).boxed().toList();
      if (at.size() != 1 || code.contains("\n") || depth(code) != 0) return null;
      String was = lines.get(at.get(0));
      Set<String> had = tokens(was);
      Set<String> left = new HashSet<>(had);
      left.retainAll(tokens(code));
      // 다음 줄로 이어지거나 줄 끝에 설명이 있는 문장은 한 줄로 바꾸지 못한다.
      return depth(was) != 0 || (was.contains("//") || was.contains("/*")) && !code.contains("//") || GOES_ON.matcher(was + "\n" + lines.get(at.get(0) + 1)).find() || left.size() * 2 < had.size() ? null : lines(lines, at.get(0), at.get(0), code);
    }
    Matcher key = KEYED.matcher(code);
    if (!key.lookingAt() || adds && !key.group().startsWith(RETURN) || !code.substring(ending(code, key.end() - 1)).strip().matches("[,;]?")) return null;
    int at = -1;
    for (int k = first + 1; k < last; k++) {
      if (!lines.get(k).strip().startsWith(key.group())) continue;
      if (at >= 0) return null;
      at = k;
    }
    if (at < 0) return null;
    int from = text.lastIndexOf('\n', AiLinks.offset(text, at + 1)) + 1;
    int end = ending(text, text.indexOf(key.group(), from) + key.group().length() - 1);
    int line = text.indexOf('\n', end) < 0 ? text.length() : text.indexOf('\n', end);
    String tail = text.substring(end, line);
    String was = text.substring(from, end);
    Set<String> had = tokens(was);
    Set<String> left = new HashSet<>(had);
    left.retainAll(tokens(code));
    if (!tail.strip().matches("[,;]?") || left.size() * 2 < had.size()) return null;
    String indent = AiEdits.indentAt(was, 0);
    return new Change(was + tail, indent + AiEdits.indented(code.replaceFirst("[,;]\\z", ""), "", indent) + tail);
  }

  /** 부른 것에 이어 부르는 것. */
  private static final Pattern CHAINED = Pattern.compile("\\s*+\\??\\.[\\w$]++\\(");
  /** open 자리의 괄호나 「:」 에서 시작하는 값이 끝난 바로 뒤. */
  private static int ending(String text, int open) {
    if (text.charAt(open) == '(') {
      int to = close(text, open);
      for (Matcher m = CHAINED.matcher(text); m.region(to, text.length()).lookingAt(); ) to = close(text, m.end() - 1);
      return to;
    }
    int k = open + 1;
    while (k < text.length() && ",;)}]".indexOf(text.charAt(k)) < 0) k = "([{'\"`".indexOf(text.charAt(k)) < 0 ? k + 1 : Math.max(k + 1, quoted(text, k));
    return text.substring(0, k).stripTrailing().length();
  }

  /** 원본에 그대로 있는 옛 코드 was 를, 이름이 절반은 같은 code 로 바꾸는 것. */
  private static @Nullable Change swapped(String text, String was, String code) {
    Set<String> had = tokens(was);
    had.retainAll(tokens(code));
    return depth(was) != depth(code) || had.size() * 2 < tokens(was).size() ? null : replaced(text, was, code);
  }

  /** 원본에 그대로 있는 옛 코드 was 를 code 로 바꾸는 것. */
  private static @Nullable Change replaced(String text, String was, String code) {
    List<String> old = was.lines().map(String::strip).filter(l -> !l.isEmpty()).toList();
    if (old.isEmpty()) return null;
    List<String> lines = text.lines().toList();
    for (int i = 0; i < lines.size(); i++) {
      int k = i;
      int n = 0;
      for (; k < lines.size() && n < old.size() && (lines.get(k).strip().equals(old.get(n)) || n > 0 && lines.get(k).isBlank()); k++) if (!lines.get(k).isBlank()) n++;
      if (n == old.size()) return lines(lines, i, k - 1, code);
    }
    return null;
  }

  /** 원본의 이어진 줄들에 새 줄만 더한 조각. 원본의 줄이 하나라도 빠졌거나, 더한 줄이 원본의 다른 태그를 고친 것이면 null. */
  private static @Nullable Change inserted(String text, String code) {
    Change c = inserted(text, code, 0, Integer.MAX_VALUE);
    if (c != null) return c;
    // 새 줄이 멀리 있는 원본의 줄과 우연히 같을 수 있다. 조각보다 가까운 줄들끼리 나누어, 조각의 줄이 가장 많거나 긴 자리에서만 하나만 맞는지 본다. 한 줄만 같은 자리는 보지 않는다.
    List<String> had = text.lines().map(String::strip).toList();
    Set<String> is = code.lines().map(String::strip).filter(l -> l.length() >= OWN_LINE && !BARE.matcher(l).matches()).collect(Collectors.toSet());
    int size = (int)code.lines().count();
    List<int[]> near = new ArrayList<>();
    for (int k = 0; k < had.size(); k++) {
      if (!is.contains(had.get(k))) continue;
      if (near.isEmpty() || k - near.get(near.size() - 1)[1] > size) near.add(new int[]{k, k});
      else near.get(near.size() - 1)[1] = k;
    }
    if (near.size() < 2 || near.size() > MOST_SPOTS) return null;
    // 짧은 줄도 그 자리의 것이면 센다.
    Set<String> all = code.lines().map(String::strip).filter(l -> !l.isEmpty() && !BARE.matcher(l).matches()).collect(Collectors.toSet());
    int[] count = new int[near.size()];
    int[] length = new int[near.size()];
    for (int k = 0; k < near.size(); k++) {
      int[] n = near.get(k);
      int low = Math.max(n[0] - size, k == 0 ? 0 : near.get(k - 1)[1] + 1);
      int high = Math.min(n[1] + size, k == near.size() - 1 ? had.size() - 1 : near.get(k + 1)[0] - 1);
      List<String> same = had.subList(low, high + 1).stream().filter(all::contains).distinct().toList();
      count[k] = same.size();
      length[k] = same.stream().mapToInt(String::length).sum();
    }
    int most = Arrays.stream(count).max().getAsInt();
    int longest = Arrays.stream(length).max().getAsInt();
    if (most == 1) return null;
    for (int k = 0; k < near.size(); k++) {
      if (count[k] < 2 || count[k] < most && length[k] < longest) continue;
      Change one = inserted(text, code, near.get(k)[0], near.get(k)[1]);
      if (one != null && c != null) return null;
      if (one != null) c = one;
    }
    return c;
  }

  /** 조각을 대 볼 자리의 수. */
  private static final int MOST_SPOTS = 20;

  /** low 부터 high 줄까지에 있는 줄만 자리를 찾는 데 쓴다. */
  private static @Nullable Change inserted(String text, String code, int low, int high) {
    List<String> had = text.lines().toList();
    // 배열에 항목을 더하면 앞의 마지막 항목 뒤에 쉼표가 생긴다.
    boolean object = ITEM.matcher(code).lookingAt();
    List<String> lines = !object ? had : had.stream().map(l -> l.replaceFirst(",\\s*\\z", "")).toList();
    List<String> is = code.lines().map(String::strip).filter(l -> !l.isEmpty()).map(l -> !object ? l : l.replaceFirst(",\\z", "")).toList();
    Map<String, Integer> at = new HashMap<>();
    for (int k = 0; k < lines.size(); k++) at.merge(lines.get(k).strip(), k, (a, b) -> -1);
    // 원본에 하나뿐인 줄. 태그 이름뿐인 줄은 그것밖에 없을 때만 본다.
    List<Integer> anchors = new ArrayList<>();
    for (boolean bare : new boolean[]{false, true}) if (anchors.isEmpty()) for (int k = 0; k < is.size(); k++) if ((bare ? is.get(k).startsWith("<") : is.get(k).length() >= OWN_LINE && !BARE.matcher(is.get(k)).matches()) && at.getOrDefault(is.get(k), -1) >= low && at.get(is.get(k)) <= high) anchors.add(k);
    if (anchors.isEmpty()) return null;
    int first = anchors.get(0);
    int last = anchors.get(anchors.size() - 1);
    Set<Integer> same = new HashSet<>();
    int k = first;
    for (int l = at.get(is.get(first)); l <= at.get(is.get(last)); l++) {
      if (lines.get(l).isBlank()) continue;
      while (k <= last && !is.get(k).equals(lines.get(l).strip())) k++;
      if (k > last) return null;
      same.add(k++);
    }
    if (!same.containsAll(anchors)) return null;
    // 위아래로 더 같은 줄: 원본의 줄 번호와 조각의 줄 번호.
    List<int[]> up = new ArrayList<>(List.of(new int[]{at.get(is.get(first)), first}));
    List<int[]> down = new ArrayList<>(List.of(new int[]{at.get(is.get(last)), last}));
    for (int l = up.get(0)[0] - 1, n = first - 1; l >= 0 && n >= 0; l--) {
      if (lines.get(l).isBlank()) continue;
      while (n >= 0 && !is.get(n).equals(lines.get(l).strip())) n--;
      if (n >= 0) up.add(new int[]{l, n--});
    }
    for (int l = down.get(0)[0] + 1, n = last + 1; l < lines.size() && n < is.size(); l++) {
      if (lines.get(l).isBlank()) continue;
      while (n < is.size() && !is.get(n).equals(lines.get(l).strip())) n++;
      if (n < is.size()) down.add(new int[]{l, n++});
    }
    int[] depths = depths(text);
    int[] own = depths(String.join("\n", is));
    for (int u = up.size() - 1; u >= 0; u--) for (int d = down.size() - 1; d >= 0; d--) {
      int from = up.get(u)[0];
      int to = down.get(d)[0];
      // 둘러싼 태그까지 고쳐 쓴 것은 안에 넣는 것이 아니다.
      if (depths[to + 1] - depths[from] != own[own.length - 1] || own[up.get(u)[1]] != 0) continue;
      for (int[] m : up.subList(0, u + 1)) same.add(m[1]);
      for (int[] m : down.subList(0, d + 1)) same.add(m[1]);
      List<String> fresh = new ArrayList<>();
      for (int n = 0; n < is.size(); n++) if (!same.contains(n)) fresh.add(is.get(n));
      // 바로 위아래 줄의 낱말을 다 담은 새 줄은 그 줄을 고친 것이다.
      List<String> beside = new ArrayList<>();
      for (int l = from - 1; l >= 0 && beside.isEmpty(); l--) if (!lines.get(l).isBlank()) beside.add(lines.get(l));
      for (int l = to + 1, n = beside.size(); l < lines.size() && beside.size() == n; l++) if (!lines.get(l).isBlank()) beside.add(lines.get(l));
      for (String l : beside) if (tokens(l).size() > 1 && !BARE.matcher(l.strip()).matches() && fresh.stream().anyMatch(f -> tokens(f).containsAll(tokens(l)))) return null;
      Set<String> keys = keys(String.join("\n", fresh));
      keys.retainAll(keys(String.join("\n", lines.subList(0, from)) + "\n" + String.join("\n", lines.subList(to + 1, lines.size()))));
      if (fresh.isEmpty() || !keys.isEmpty()) return null;
      if (!object) return lines(lines, from, to, code);
      String all = code.stripTrailing().replaceFirst(",\\z", "") + (had.get(to).stripTrailing().endsWith(",") ? "," : "");
      return JOINLESS.matcher(all).find() ? null : lines(had, from, to, all);
    }
    return null;
  }

  /** 배열에 든 객체의 시작과, 쉼표를 빠뜨리고 이어 쓴 객체. */
  private static final Pattern ITEM = Pattern.compile("\\s*+\\{\\s*+['\"]?[\\w$]++['\"]?\\s*+:");
  private static final Pattern JOINLESS = Pattern.compile("}[ \\t]*\\n\\s*\\{");
  /** 객체를 다른 것과 가르는 필드. */
  private static final Pattern ITEM_KEY = Pattern.compile("\\b(?:dataIndex|field|prop|path|id|name|key|accessorKey)\\s*:\\s*(['\"])[^'\"\\n]+\\1");

  /** 태그마다 이름과, 그 태그를 다른 것과 가르는 속성. 객체를 가르는 필드도 든다. */
  private static Set<String> keys(String text) {
    Set<String> out = ITEM_KEY.matcher(text).results().map(k -> tight(k.group())).collect(Collectors.toSet());
    for (Tag t : tags(text)) for (String a : t.attributes) if (KEY.matcher(a).lookingAt()) out.add(t.name + " " + a);
    return out;
  }
  private static final Pattern KEY = Pattern.compile("(?:id|name|prop|field|dataIndex|label|title|ref|v-model[.\\w]*+|@click[.\\w]*+|onClick|onclick)=");
  /** 여러 태그가 같이 쓰는 속성. */
  private static final Pattern COMMON = Pattern.compile("(?::?(?:class|className|style|type|size|align|width|value|key|border|disabled|variant|color)|v-(?:if|else|for|else-if))(?:=.*)?", Pattern.DOTALL);

  private static Set<String> keyed(Tag t) { return t.attributes.stream().filter(a -> KEY.matcher(a).lookingAt()).collect(Collectors.toSet()); }

  /** 태그 하나를 고친 조각의 새 줄은 이보다 적다. */
  private static final int FRESH_LINES = 300;

  /** 원본에 있는 태그 하나를 고쳐 쓴 조각. 원본의 줄마다 그대로 있거나, 낱말의 절반이 남은 새 줄이 있거나, talk 에서 지우라고 했어야 한다. */
  private static @Nullable Change element(String text, String code, String talk) {
    String is = code.strip();
    List<Tag> now = tags(is);
    // 여는 태그만 쓴 것은 여는 태그만 바꾼다.
    boolean open = now.size() == 1 && !now.get(0).closed && now.get(0).to == is.length();
    if (now.isEmpty() || now.get(0).from != 0 || !open && end(is, now, 0) != is.length()) return null;
    Tag root = now.get(0);
    List<Tag> old = tags(text);
    int at = -1;
    long most = -1;
    boolean two = false;
    for (int k = 0; k < old.size(); k++) {
      Tag t = old.get(k);
      long same = common(root, t);
      if (!t.name.equals(root.name) || same < most || !root.attributes.isEmpty() && same == 0) continue;
      // 다른 것과 가르는 속성이 다르면 다른 태그다.
      if (t.attributes.stream().anyMatch(a -> !root.attributes.contains(a) && KEY.matcher(a).lookingAt()) || same < t.attributes.size() && (t.attributes.size() > root.attributes.size() || root.attributes.stream().allMatch(a -> !t.attributes.contains(a) || COMMON.matcher(a).matches()))) continue;
      two = same == most;
      most = same;
      at = k;
    }
    // <td> 처럼 속성이 없는 태그가 여럿이면 첫 자식을 다른 것과 가르는 속성으로 고른다.
    Set<String> child = !two || open || !root.attributes.isEmpty() || now.size() < 2 ? Set.of() : keyed(now.get(1));
    if (!child.isEmpty()) {
      List<Integer> same = new ArrayList<>();
      for (int k = 0; k + 1 < old.size(); k++) if (old.get(k).name.equals(root.name) && old.get(k).attributes.isEmpty() && old.get(k + 1).from < end(text, old, k) && old.get(k + 1).name.equals(now.get(1).name) && keyed(old.get(k + 1)).equals(child)) same.add(k);
      two = same.size() != 1;
      if (!two) at = same.get(0);
    }
    int end = at < 0 || two ? -1 : open ? old.get(at).to : end(text, old, at);
    if (end < 0) return null;
    String was = text.substring(old.get(at).from, end);
    // 여러 태그가 같이 쓰는 속성만 같으면 줄이 절반은 남아 있거나 안의 낱말이 다 남아 있어야 한다.
    int share = old.get(at).attributes.stream().allMatch(a -> COMMON.matcher(a).matches()) && (own(was).size() < OWN_LINES || !kept(was, is)) ? 1 : 2;
    Set<String> has = lines(is);
    List<Set<String>> fresh = new ArrayList<>();
    Set<String> had = lines(was);
    for (String l : has) if (!had.contains(l)) fresh.add(tokens(l));
    if (fresh.size() > FRESH_LINES) return null;
    Set<String> asked = DROPS.matcher(talk).find() ? tokens(talk) : Set.of();
    // 저 혼자 닫히는 태그의 속성이 다 남아 있으면 줄을 어떻게 나눴든 그 태그다.
    boolean same = now.size() == 1 && root.closed && old.get(at).closed && root.attributes.containsAll(old.get(at).attributes);
    for (String l : had) {
      if (same || has.contains(l)) continue;
      Set<String> own = tokens(l);
      if (fresh.stream().noneMatch(f -> own.stream().filter(f::contains).count() * share >= own.size()) && own.stream().noneMatch(w -> w.charAt(0) >= '가' && asked.contains(w))) return null;
    }
    String indent = AiEdits.indentAt(text, old.get(at).from);
    return was.equals(is) ? null : new Change(was, AiEdits.indented(is, AiEdits.indentAt(code.stripTrailing(), code.length() - code.stripLeading().length()), indent));
  }

  /** 글의 낱말과 이름. */
  private static Set<String> tokens(String text) { return TOKEN.matcher(text).results().map(t -> t.group()).collect(Collectors.toSet()); }
  private static final Pattern TOKEN = Pattern.compile("[A-Za-z_$][\\w$]*+|[가-힣]++|\\d++");

  /** tags 의 at 번째 태그가 닫히는 곳. 닫히지 않으면 -1. */
  private static int end(String text, List<Tag> tags, int at) {
    Tag t = tags.get(at);
    if (t.closed) return t.to;
    int open = 1;
    int k = at + 1;
    for (Matcher m = Pattern.compile("</" + Pattern.quote(t.name) + "\\s*>").matcher(text).region(t.to, text.length()); m.find(); ) {
      for (; k < tags.size() && tags.get(k).from < m.start(); k++) if (tags.get(k).name.equals(t.name) && !tags.get(k).closed) open++;
      if (--open == 0) return m.end();
    }
    return -1;
  }

  /** 줄마다 그 앞까지 연 태그와 괄호에서 닫은 것을 뺀 수. 끝은 글 전체의 것이다. */
  private static int[] depths(String text) {
    int[] out = new int[(int) text.chars().filter(c -> c == '\n').count() + 2];
    int[] adds = new int[text.length() + 1];
    String code = QUOTED.matcher(text).replaceAll(q -> " ".repeat(q.group().length())).replace("=>", "  ");
    for (Matcher t = DEPTH.matcher(code); t.find(); ) adds[t.start()] += t.group(1) != null ? TAG_DEPTH : t.group(2) != null ? -TAG_DEPTH : "([{".contains(t.group()) ? 1 : -1;
    for (Tag t : tags(text)) if (t.closed && !text.startsWith("/>", t.to - 2)) adds[t.from] -= TAG_DEPTH;
    int line = 0;
    for (int k = 0; k < text.length(); k++) {
      out[line + 1] += adds[k];
      if (text.charAt(k) == '\n') out[++line + 1] = out[line];
    }
    return out;
  }

  private static int depth(String code) { int[] all = depths(code); return all[all.length - 1]; }
  private static final Pattern DEPTH = Pattern.compile("(<[A-Za-z])|(</[A-Za-z]|/>)|[(\\[{}\\])]");
  /** 태그 하나를 괄호 여럿과 다르게 세는 값. */
  private static final int TAG_DEPTH = 1000;

  /** 주석 · 줄임표 · 쉼표를 뺀, 중괄호에서도 끊은 줄들. */
  private static List<String> pieces(String code) {
    List<String> out = new ArrayList<>();
    for (String l : without(NOTES, TAIL_NOTE.matcher(code).replaceAll("")).replace("{", "{\n").replace("}", "\n}").split("\n")) {
      String line = tight(l.strip().replaceAll("[,;]++$", ""));
      if (!line.isEmpty() && !line.matches("\\.{3}|…")) out.add(line);
    }
    return out;
  }

  /** said 의 SEARCH/REPLACE 묶음들을 넣고 파일마다 새 줄을 put 에 더한다. 고친 파일들을 준다. */
  private static Set<String> applied(List<AnswerWhole.Source> now, String said, Map<String, Set<String>> put) {
    List<AnswerWhole.Source> was = List.copyOf(now);
    for (int[] b : AiEdits.blocks(said)) apply(now, null, said.substring(b[0], b[1]));
    Set<String> out = moved(was, now);
    for (String p : out) {
      Set<String> had = lines(text(was, p));
      for (String l : lines(text(now, p))) if (!had.contains(l)) put.computeIfAbsent(p, x -> new HashSet<>()).add(l);
    }
    return out;
  }

  /** 확인하려고 찍는 줄은 뒤의 코드에 없어도 된다. */
  private static final String LOG = "console.";

  /** 고친 파일에 들어 있어야 하는 코드. */
  private static final String NOWHERE = "\0";

  /** code 에 sources 에 없는 주석이 있는가. */
  private static boolean noted(String code, List<AnswerWhole.Source> sources) {
    return notes(code).stream().anyMatch(n -> sources.stream().noneMatch(s -> s.text().contains(n))) || code.lines().map(TAIL_NOTE::matcher).anyMatch(n -> n.find() && sources.stream().noneMatch(s -> s.text().contains(n.group())));
  }

  /** 주석을 달라는 질문. */
  private static final Pattern NOTED = Pattern.compile("(?i)주석|comment|jsdoc");
  /** 주고받는 값을 보인다는 말과, 이름을 쓰지 않은 값. */
  private static final Pattern SAMPLE = Pattern.compile("(?:값|응답|데이터|결과|형태)[이가은는을를]?(?: [가-힣]+){0,3} ?(?:들어|들었|전달|넘어|내려|돌아|반환|나[오옵온]|받)|(?i:\\bresponse\\b)");
  private static final Pattern LITERAL = Pattern.compile("\\s*+[\\[{](?:[\\s\\d.,:\\[\\]{}-]|true|false|null|[A-Za-z_$][\\w$]*+\\s*+:)*+;?");

  /** code 가 word 라는 파일(null 이면 아무 파일)에 그대로 있는가. loose 면 주석을 빼고 견준다. */
  private static boolean shown(String code, List<AnswerWhole.Source> sources, @Nullable String word, boolean loose) {
    String is = silent(code);
    return !is.isEmpty() && sources.stream().anyMatch(s -> s.path() != null && (word == null || word.equals(s.path()) || at(s.path(), word)) && stands(silent(s.text()), is) && directed(code, s.text()) && (loose || has(s.text(), code)));
  }

  /** code 의 도구가 읽는 주석이 바로 아래 줄과 같이 text 에 다 있는가. */
  private static boolean directed(String code, String text) {
    List<String> lines = code.lines().map(String::strip).toList();
    List<String> had = text.lines().map(String::strip).toList();
    for (int k = 0; k < lines.size(); k++) if (DIRECTIVE.matcher(lines.get(k)).find() && Collections.indexOfSubList(had, lines.subList(k, Math.min(lines.size(), k + 2))) < 0) return false;
    return true;
  }

  /** 줄 끝의 주석. 'http://…' 은 주석이 아니다. */
  private static final Pattern TAIL_NOTE = Pattern.compile("(?m)(?<![:'\"`\\\\])//[^\\n'\"`]*+$");

  /** 줄 끝의 것까지 주석을 뺀 글. */
  private static String silent(String text) { return tight(without(SILENT, text)); }
  private static final Pattern SILENT = Pattern.compile("(" + STRINGS + "|`[^`]*+`)|" + COMMENTS + "|(?:" + TAIL_NOTE.pattern() + ")|(?<![/\\[])[,;]++(?![/\\]])");
  /** 빌드 · 검사 도구가 읽는 주석. */
  private static final Pattern DIRECTIVE = Pattern.compile("(?:/[/*]|<!--)\\s*(?:eslint|@ts-|@vite-|prettier-|istanbul|noinspection|webpack)[^\\n]*");

  /** 따옴표 안의 글(1)은 두고 drop 을 뺀 글. */
  private static String without(Pattern drop, String text) { return drop.matcher(text).replaceAll(m -> m.group(1) == null ? "" : Matcher.quoteReplacement(m.group())); }

  private static List<String> notes(String text) { return NOTES.matcher(text).results().filter(n -> n.group(1) == null).map(n -> n.group().strip()).toList(); }

  /** 앞의 글자에 이어져 한 문장이 되는 글자. */
  private static final String JOINS = ".|&+*?=%^:([-";

  /** text 에 code 가 끝까지 있는가. SIZE=10 은 SIZE=100 에 있는 것이 아니다. 둘 다 silent · tight 로 빈칸을 뺀 글이다. */
  private static boolean stands(String text, String code) {
    for (int at = code.isEmpty() ? -1 : text.indexOf(code); at >= 0; at = text.indexOf(code, at + 1)) {
      int end = at + code.length();
      if (end == text.length() || JOINS.indexOf(code.charAt(code.length() - 1)) >= 0) return true;
      char next = text.charAt(end);
      if (JOINS.indexOf(next) < 0 && !(Character.isJavaIdentifierPart(next) && Character.isJavaIdentifierPart(code.charAt(code.length() - 1)))) return true;
    }
    return false;
  }

  private static Set<String> words(Set<String> lines) {
    Set<String> out = new HashSet<>();
    words(QUOTED.matcher(String.join("\n", lines)).replaceAll(" "), out);
    return out;
  }

  private static String text(List<AnswerWhole.Source> sources, String path) {
    for (AnswerWhole.Source s : sources) if (path.equals(s.path())) return s.text();
    return "";
  }

  /** 끝의 쉼표 · 세미콜론을 뺀 줄들. import 는 뒤의 코드가 이름을 더할 수 있어 뺀다. */
  private static Set<String> lines(String text) {
    Set<String> out = new HashSet<>();
    for (String l : IMPORT.matcher(text).replaceAll("").split("\n")) if (!l.isBlank()) out.add(l.strip().replaceAll("[,;]++$", ""));
    return out;
  }

  /** 답의 다른 코드가 code 의 함수 · 선언을 다시 썼는가. 묶음은 code 의 줄을 찾는 것도 본다. */
  private static boolean again(String code, String rest) {
    Set<String> names = new HashSet<>();
    for (FrontCheck.Unit u : units("a.tsx", code)) names.add(u.name());
    Set<String> own = lines(code);
    if (AiEdits.blocks(rest).stream().map(b -> rest.substring(b[0], b[1])).anyMatch(b -> names.isEmpty() || names.stream().anyMatch(n -> word(b, n)) || !Collections.disjoint(lines(b), own))) return true;
    return FENCE.matcher(rest).results().anyMatch(f -> units("a.tsx", f.group(3)).stream().anyMatch(u -> names.contains(u.name())));
  }

  /** 묶음을 path 의 글에 넣고, 넣었는지 준다. path 가 null 이면 들어가는 파일이 하나일 때만 넣는다. */
  private static boolean apply(List<AnswerWhole.Source> now, @Nullable String path, String block) {
    Map<String, AnswerWhole.Source> to = new LinkedHashMap<>();
    for (AnswerWhole.Source s : now) {
      if (s.path() == null || (path != null ? !path.equals(s.path()) : !FrontCheck.reads(s.name())) || to.containsKey(s.path())) continue;
      AiEdits.Result r = AiEdits.piece(s.text(), block);
      if (r.failed().isEmpty()) to.put(s.path(), new AnswerWhole.Source(s.name(), s.path(), r.text(), s.answer()));
    }
    if (to.size() != 1) return false;
    AnswerWhole.Source s = to.values().iterator().next();
    for (int k = 0; k < now.size(); k++) {
      if (!s.path().equals(now.get(k).path())) continue;
      now.set(k, s);
      return true;
    }
    return false;
  }

  private static final Pattern FILE_NAME = Pattern.compile("(?<![\\w$])(?!(?i:vue|node|next|nuxt|chart|three|moment|day|express|d3)\\.js(?!\\w))[\\w$@~./\\\\\\[\\]-]+\\.(?:vue|svelte|[cm]?[jt]sx?|jspf?|html?)(?!\\w)");
  private static final String CLOSE = "[`*'\")\\]]*+\\s*+(?:(?:파일|화면|컴포넌트|페이지|팝업|모달)(?![가-힣]*\\.))?\\s*+";
  /** 파일 이름 뒤가 이러면 고칠 파일이 아니라 견주거나 그 파일이 하는 일이다. */
  private static final Pattern OTHER = Pattern.compile(CLOSE + "(?:[이가와과로]|으로|처럼|보다|까지|부터)(?![가-힣])");
  /** 파일 이름만 적은 자리의 끝. */
  private static final Pattern LABEL = Pattern.compile(CLOSE + "(?:$|[:：,(\\[—–-]|\\*/|입니다)");
  /** 뒤에 적은 파일과 나란히 적은 이름. */
  private static final Pattern JOINED = Pattern.compile(CLOSE + "(?:[와과,·/]|및)\\s*+[`*'\"(]*+$");
  /** 「A 에 B 를 …」 의 A. */
  private static final Pattern INTO = Pattern.compile(CLOSE + "에(?:는|도)?\\s*+[`*'\"(]*+$");
  /** 확장자 없이 적은 컴포넌트 이름 뒤. */
  private static final Pattern PLACE = Pattern.compile(CLOSE + "(?:에|의)(?:는|도)?(?![가-힣])");
  /** 파일 이름 뒤의 「의 이름」 「에 있는 이름」. */
  private static final Pattern OWNS = Pattern.compile(CLOSE + "(?:의|에 있는)\\s+[`*]*([A-Za-z_$][\\w$]*)");
  private static final Pattern INTO_IT = Pattern.compile("[`*'\")\\]]*+\\s*+(?:객체|모듈|함수)?\\s*+에(?:는|도)?(?![가-힣])[^\\n.]*?(?:추가|넣)");
  /** 파일 이름 앞이 이러면 불러 쓰는 파일이다. */
  private static final Pattern FROM = Pattern.compile("(?i)\\b(?:from|by|like|with|using|calls?|import)\\s+[`*'\"(]*$");
  /** 확장자 없이 적은 컴포넌트 이름. JavaScript · TypeScript 는 언어의 이름이다. */
  private static final Pattern COMPONENT_NAME = Pattern.compile("(?<![\\w$@~./\\\\<-])(?!(?:Java|Type)Script(?!\\w))[A-Z][a-z0-9]+[A-Z][\\w$]*+(?![./\\\\(-])");
  private static final Pattern NOTE_LINE = Pattern.compile("[ \\t]*(?://|/\\*|<!--|<%--).*");
  private static final Pattern HEADING = Pattern.compile("[ \\t]*(?:(#{1,6})[ \\t].*|\\*\\*[^*]+\\*\\*[ \\t:]*)");
  private static final int BOLD = 7;
  private static final String CHANGE = "(?:고치|고칩|고친|고쳐|고칠|수정|추가|넣|바꾸|바꿉|바꿔|바꿀|바꾼|변경|작성|(?i:\\b(?:update|add|modify|change|fix|replace)\\b))";
  static final Pattern CHANGES = Pattern.compile(CHANGE);
  /** 이름 뒤에 먼저 나온 말: 안 고친다(1), 불러 쓰거나 주고받는다(2), 이미 고친(3), 고친다(4). */
  private static final Pattern VERB = Pattern.compile("(" + CHANGE + "[가-힣]{0,3}\\s?(?:(?:필요|것|곳|내용|부분|점)[가은는이도]?\\s?)?(?:없|않|아니))|((?<![가-힣])(?:부르|부릅|부른|불러|불리|불린|쓰[는도고던이]|쓸|씁|써서|쓴|받|여는|열어|열 때|닫|띄우|띄운|띄울)|호출|사용[하합해할한되]|참고|참조|가져|넘기|넘겨|넘긴|넘길|넘어|전달|보내|보낸|보냅|그대로 ?(?:두|둡|둔|쓰|씁|사용|유지))|((?:수정|추가|변경|작성)[한된]|바꾼|고친|넣은)|" + CHANGE);
  /** 문장으로 끝난 줄. 아니면 제목처럼 이름만 적은 줄이다. */
  private static final Pattern TALK = Pattern.compile("(?:다|요|죠|시오|[a-z])[.!?:]*\\s*$");
  private static final Pattern SENTENCE = Pattern.compile("(?<=[.!?])\\s+");

  /** 넣을 코드가 아니라 보기이거나, 새 파일로 만들 코드라는 말. */
  private static final Pattern SHOWS = Pattern.compile("예시|예제|예를|사용 ?예|사용법|새(?:로운)? 파일|콘솔에서|테스트 ?(?:코드|용)|(?:쓰|부르|호출하|사용하)려면|다른 (?:화면|컴포넌트|파일)에서(?:는|도)? (?:다음|아래|이렇게)|(?:같이|처럼|이렇게) (?:쓸|부를|호출할|사용할) 수 있(?:습|다|어)|(?i:\\b(?:example|usage|new file)\\b)");
  /** 고치기 전의 코드나 틀린 코드를 보인다는 말. */
  private static final Pattern WRONG = Pattern.compile("(?:쓰|하|부르|두|넣으)면 안 ?(?:됩|돼|되)|잘못된 (?:예|코드)|(?:수정|변경|고치기) ?전(?!\\s*/)(?![가-힣])|원래 코드|^\\W*(?:\\d+\\.\\s*)?기존(?: 코드)?\\W*$");
  /** 「…하면 안 됩니다」 가운데 「이렇게 · 아래처럼 …」 으로 코드를 가리키지 않은 말. */
  private static final Pattern MUST_NOT = Pattern.compile("(?m)^(?!.*(?:이렇게|처럼|같이|식으로)[^\\n]*면 안).*면 안 ?(?:됩|돼|되)");
  /** 앞의 것을 다 합쳤다는 말. */
  private static final Pattern FINAL = Pattern.compile("최종|전체|완성|합치|합친|모두 (?:반영|적용)");
  /** 받은 화면의 methods 가 아닌 자리에 넣으라는 말: 공통 파일(1), 팝업(2), 다른 컴포넌트(3), 옵션(4). */
  private static final Pattern AWAY = Pattern.compile("(?:(유틸(?:리티)?|공통(?: ?(?:함수|모듈|스크립트|유틸))?)|(팝업|모달|다이얼로그)|((?:자식|부모|상위|하위) ?컴포넌트)|(?<![\\w$-])`?(computed|watch|filters|getters|mutations|actions)`?)(?: ?(?:파일|컴포넌트|화면|창|모듈|속성|옵션|블록))?(?:\\([^)]*\\))?\\s?에(?:는|도)?(?![가-힣])");
  private static final Pattern SHARED = Pattern.compile("(?:공통|유틸(?:리티)?) ?(?:함수|메서드|유틸|모듈|스크립트)[은는을를]");
  private static final Pattern SHARED_FILE = Pattern.compile("(?i)util|common|helper|shared|lib");
  private static final Pattern POPUP_FILE = Pattern.compile("(?i)pop|modal|dialog|drawer");

  /** 앞의 것 대신 고를 수 있는 다른 방법이라는 말. */
  private static final Pattern ANOTHER = Pattern.compile("(?m)(?:방법|방안|대안|옵션) ?[2-9](?!\\d| ?(?:개|가지|종|건|줄|곳|단계))|(?<![\\d.])[2-9] ?(?:안(?![가-힣])|번째 (?:방법|방안|대안))|[두세] ?번째 (?:방법|방안|대안)|^[^\\w가-힣]*(?:대안으로|다른 방법|또는 .*수(?:도)? 있)");

  /** 「개선 방안 1 · 2」 는 고르는 것이 아니라 같이 넣는 것이다. */
  private static final Pattern IMPROVES = Pattern.compile("개선|방안");

  /** 옛 코드라는 말. */
  private static final Pattern OLD = Pattern.compile("(?i)기존|원래|이전|문제|원인|\\bbefore\\b|\\bas-?is\\b");
  /** 「A 에 …」 처럼 그 파일에 넣는다고 바로 적은 말. */
  private static final String TO = CLOSE + "에(?:는|도)?(?![가-힣])";
  private static final Pattern PLACE_TO = Pattern.compile(TO);
  /** 새로 넣는다고 끝난 말. */
  private static final Pattern ADDS = Pattern.compile("(?:추가|넣|작성|선언)[가-힣]*+[\\s.!:]*+$");
  /** 「A 를 …」. */
  private static final Pattern OBJECT = Pattern.compile(CLOSE + "[을를](?![가-힣])");

  /** 「A 에서 쓰는 함수를 …」 의 A 는 함수를 쓰기만 한다. */
  private static final Pattern USED_THERE = Pattern.compile(CLOSE + "에서\\s+(?:쓰|부르|호출하|사용하)는(?![가-힣])");

  /**
   * 코드 위의 말에서 읽은 것.
   *
   * @param file  이 코드로 고친다고 짚은 파일 이름. 이 파일에 넣을 수 없으면 다른 파일에도 넣지 않는다
   * @param hard  file 을 제목 · 주석이나 「A 에 …」 로 바로 짚었다. 아니면 문장에서 읽은 것이라 코드가 쓰는 이름을 먼저 본다
   * @param weak  바로 위 문장에 하나만 나온 받은 파일이나, 글 없이 이어 쓴 앞의 코드가 고친 파일의 경로. 코드로도 정할 수 없을 때 쓴다
   * @param old   바로 위에서 옛 코드라고 했다
   * @param under 앞에 적은 제목이나 문장이 짚은 파일 이름. 코드만으로 파일을 정할 수 없을 때 쓴다
   * @param near  바로 위 문장과 가까운 제목
   * @param all   앞 코드 뒤의 글과 코드의 첫 줄
   */
  private record Said(@Nullable String file, boolean hard, @Nullable String under, @Nullable String weak, String near, String all, boolean shows, boolean wrong, boolean old) {
    Said at(String path, List<AnswerWhole.Source> sources, Set<String> names) {
      return new Said(file, hard, sources.stream().allMatch(s -> path.equals(s.path()) || Collections.disjoint(declared(s.text()), names)) ? path : under, path, near, all, shows, wrong, old);
    }

    Said next(String path) { return new Said(file, hard, under, path, near, all, shows, wrong, old); }
  }

  /** told 는 앞에 넣은 코드와 이 코드 사이의 글, above 는 답의 처음부터의 글. */
  private static Said said(String code, String info, String told, String above, List<AnswerWhole.Source> sources) {
    String first = code.lines().findFirst().orElse("");
    List<String> lines = told.lines().filter(l -> !l.isBlank()).toList();
    String line = lines.isEmpty() ? "" : lines.get(lines.size() - 1);
    String[] last = SENTENCE.split(line);
    List<String> heads = new ArrayList<>();
    for (int k = lines.size() - 1; k >= 0; k--) if (HEADING.matcher(lines.get(k)).matches()) heads.add(lines.get(k));
    String near = last[last.length - 1] + (heads.isEmpty() ? "" : "\n" + heads.get(0));
    // 코드의 첫 주석, 여는 ``` 줄, 바로 위 문장, 가까운 제목 차례.
    String file = NOTE_LINE.matcher(first).matches() && sources.stream().noneMatch(s -> s.text().contains(first.strip())) ? only(files(first, true, code, sources)) : null;
    if (file == null) file = only(files(info, true, code, sources));
    boolean label = HEADING.matcher(line).matches() || !TALK.matcher(line).find();
    boolean hard = file != null || label;
    String end = last[last.length - 1];
    if (file == null) file = only(files(end, label, code, sources));
    if (file != null) hard |= Pattern.compile(Pattern.quote(file.replace(ANY, "")) + TO).matcher(end).find();
    else hard = true;
    for (String h : heads) if (file == null) file = only(files(h, true, code, sources));
    // 「B 는 그대로 둡니다」 「B 에서 부릅니다」 는 다른 문장이 고칠 파일을 말했으면 넘긴다.
    Set<String> named = Set.of();
    for (boolean strict : List.of(true, false)) for (int k = last.length - 1; k >= 0 && named.isEmpty(); k--) {
      named = named(last[k], strict, code, sources);
      if (!strict && FILE_NAME.matcher(last[k]).find()) break;
    }
    String weak = only(named);
    String under = file == null ? heading(above, code, sources) : null;
    if (file == null && under == null && weak != null) {
      under = weak;
      hard = false;
    }
    else if (file == null) {
      Set<String> far = new LinkedHashSet<>();
      for (String l : lines) if (!HEADING.matcher(l).matches()) for (String one : SENTENCE.split(l)) far.addAll(files(one, false, code, sources));
      String name = only(far);
      if (name != null && name.contains(".") && sources.stream().noneMatch(s -> s.path() != null && at(s.path(), name))) file = name;
      else if (under == null) under = name;
    }
    return new Said(file, hard, under, weak, near, told + "\n" + first, SHOWS.matcher(told).find(), WRONG.matcher(line).find(), OLD.matcher(near).find() && !CHANGES.matcher(near).find());
  }

  /** 문장에 나온 받은 파일의 경로들. 불러 쓰거나(strict 면 무엇을 부르는 곳도) 견주거나 고치지 않는다고 한 파일과, 이 코드가 import 하거나 이 코드의 export 를 둘 수 없는 파일은 뺀다. */
  private static Set<String> named(String said, boolean strict, String code, List<AnswerWhole.Source> sources) {
    Set<String> out = new LinkedHashSet<>();
    for (Pattern name : List.of(FILE_NAME, COMPONENT_NAME)) {
      if (!out.isEmpty()) break;
      List<int[]> at = name.matcher(said).results().map(m -> new int[]{m.start(), m.end()}).toList();
      for (int k = 0; k < at.size(); k++) {
        String file = tail(said.substring(at.get(k)[0], at.get(k)[1]), sources);
        String rest = said.substring(at.get(k)[1], k + 1 < at.size() ? at.get(k + 1)[0] : said.length());
        // 「A 와 B 의 save 를 고칩니다」 는 둘 다 고친다는 말이다.
        boolean joined = k + 1 < at.size() && JOINED.matcher(rest).matches();
        if (!joined && OTHER.matcher(rest).lookingAt() || USED_THERE.matcher(rest).lookingAt() || FROM.matcher(said.substring(0, at.get(k)[0])).find() || brings(code, file, sources) || calls(file, rest, code, sources)) continue;
        Matcher verb = VERB.matcher(rest);
        if (verb.find() && (verb.group(1) != null || verb.group(2) != null && (OBJECT.matcher(rest).lookingAt() || strict && !CHANGES.matcher(rest).region(verb.end(), rest.length()).find()))) continue;
        for (AnswerWhole.Source s : sources) if (s.path() != null && at(s.path(), file) && !(EXPORTED.matcher(code).find() && PAGE.matcher(s.name()).find())) out.add(s.path());
      }
    }
    return out;
  }

  private static @Nullable String only(Set<String> names) { return names.size() == 1 ? names.iterator().next() : null; }

  /** 이 코드를 감싼 제목 가운데 파일을 짚은 가장 가까운 것의 파일 이름. 같은 단계의 다른 제목이 나왔으면 그 위는 끝난 것이다. */
  private static @Nullable String heading(String above, String code, List<AnswerWhole.Source> sources) {
    List<String> lines = above.lines().toList();
    int level = Integer.MAX_VALUE;
    for (int k = lines.size() - 1; k >= 0; k--) {
      Matcher h = HEADING.matcher(lines.get(k));
      if (!h.matches()) continue;
      int is = h.group(1) == null ? BOLD : h.group(1).length();
      if (is >= level) continue;
      level = is;
      String name = only(files(lines.get(k), true, code, sources));
      if (name != null) return name;
    }
    return null;
  }

  /** 글이 고친다고 짚은 파일 이름들. label 은 제목 · 주석처럼 이름만 적는 글이다. 확장자 없는 이름은 파일 이름이 없을 때만 본다. */
  private static Set<String> files(String said, boolean label, String code, List<AnswerWhole.Source> sources) {
    Set<String> out = new LinkedHashSet<>();
    List<int[]> at = FILE_NAME.matcher(said).results().map(m -> new int[]{m.start(), m.end()}).toList();
    boolean next = false;
    String after = "";
    for (int k = at.size() - 1; k >= 0; k--) {
      boolean more = k + 1 < at.size();
      String name = tail(said.substring(at.get(k)[0], at.get(k)[1]), sources);
      String rest = said.substring(at.get(k)[1], more ? at.get(k + 1)[0] : said.length());
      if (more && INTO.matcher(rest).matches()) {
        next = target(said.substring(at.get(k)[1]), false, false);
        if (next) out.clear();
      }
      else if (!more || !JOINED.matcher(rest).matches()) next = target(rest + after, label, more) && !FROM.matcher(said.substring(0, at.get(k)[0])).find() && !calls(name, rest, code, sources);
      if (next && !brings(code, name, sources)) out.add(name);
      // 「A 의 저장도 B 와 같게 고칩니다」 의 고칩니다는 A 의 것이다.
      after = OTHER.matcher(rest).lookingAt() ? rest + after : "";
    }
    if (!at.isEmpty()) return out;
    for (Matcher m = COMPONENT_NAME.matcher(said); m.find(); ) {
      String rest = said.substring(m.end());
      // 받은 파일이 아니면서 타입이거나 패키지의 것이거나 new 로 만드는 이름은 컴포넌트가 아니다.
      if (sources.stream().noneMatch(s -> s.name().startsWith(m.group() + ".")) && (Pattern.compile("\\bnew\\s+" + m.group() + "\\b").matcher(code).find() || library(code, m.group()) || sources.stream().anyMatch(s -> declares(s.text(), m.group()) || library(s.text(), m.group()) || TYPE.matcher(s.text()).results().anyMatch(t -> t.group(1).equals(m.group()))))) continue;
      if (label && LABEL.matcher(rest).matches() && !said.substring(0, m.start()).matches(".*[A-Za-z가-힣].*")) out.add(m.group() + ANY);
      else if (PLACE.matcher(rest).lookingAt() && target(rest, false, false)) out.add(m.group());
    }
    return out;
  }

  /** text 가 패키지에서 가져온 이름인가. */
  private static boolean library(String text, String name) { return IMPORT.matcher(text).results().anyMatch(i -> !OURS.matcher(spec(i.group())).lookingAt() && read(i.group()).all.contains(name)); }

  /** line 이 path 의 파일을 고친다고 했는가. */
  static boolean aims(String line, String path, String code, List<AnswerWhole.Source> sources) {
    boolean label = HEADING.matcher(line).matches() || !TALK.matcher(line).find();
    return SENTENCE.splitAsStream(line).anyMatch(l -> files(l, label, code, sources).stream().anyMatch(f -> at(path, f)));
  }

  /** 글이 「file 을 고칩니다」 나, 그 파일(text)이 선언한 X 를 적은 「file 의 X …」 라고 했는가. */
  private static boolean firm(String near, String file, String text) {
    Matcher m = Pattern.compile(Pattern.quote(file.replace(ANY, "")) + "(?:" + CLOSE + "[을를만][^\\n.]{0,20}" + CHANGE + "|" + OWNS.pattern() + ")").matcher(near);
    return m.find() && (m.group(1) == null || declared(text).contains(m.group(1)));
  }

  /** 파일 이름 뒤(rest)의 말이 그 파일을 고친다는 것인가. more 면 뒤에 다른 파일 이름이 있다. */
  private static boolean target(String rest, boolean label, boolean more) {
    if (OTHER.matcher(rest).lookingAt()) return false;
    Matcher v = VERB.matcher(rest);
    boolean verb = v.find();
    if (verb && v.group(1) != null) return false;
    // 「A 에 창을 띄우는 함수를 추가합니다」 의 A 는 마지막 말이 고칠 파일이다.
    Matcher to = PLACE_TO.matcher(rest);
    if (verb && v.group(2) != null && !more && to.lookingAt() && !rest.substring(to.end(), v.start()).isBlank() && ADDS.matcher(rest).find()) return true;
    if (LABEL.matcher(rest.replaceFirst("[.!?]\\s*$", "")).lookingAt()) return true;
    if (verb) return v.group(2) == null && (v.group(3) == null || !more);
    return label;
  }

  /** 「order.js 의 fetchOrders 응답을 …」 처럼, 그 파일이 내보내는 것을 쓰기만 하는 코드인가. */
  private static boolean calls(String file, String rest, String code, List<AnswerWhole.Source> sources) {
    Matcher owns = OWNS.matcher(rest);
    // 「A 의 X 에 추가합니다」 는 A 를 고친다는 말이다.
    if (!owns.lookingAt() || INTO_IT.matcher(rest).region(owns.end(), rest.length()).lookingAt() || !word(code, owns.group(1)) || units(piece(file), code).stream().anyMatch(u -> u.name().equals(owns.group(1)))) return false;
    return sources.stream().anyMatch(s -> s.path() != null && at(s.path(), file) && (exports(s.text(), owns.group(1)) || declares(s.text(), owns.group(1))));
  }

  /** code 가 import 하는 파일인가. 그 파일의 코드가 아니다. 이름이 같아도 폴더가 다르면(api/order 와 types/order) 다른 파일이다. */
  static boolean brings(String code, String file, List<AnswerWhole.Source> sources) {
    List<String> paths = sources.stream().map(AnswerWhole.Source::path).filter(p -> p != null && at(p, file)).map(p -> p.replace('\\', '/')).toList();
    return IMPORT.matcher(code).results().map(i -> spec(i.group())).anyMatch(s -> (paths.isEmpty() ? List.of(file) : paths).stream().allMatch(p -> same(s, p)));
  }

  /** import 경로의 이름과, 둘 다 적은 폴더가 있으면 바로 위 폴더까지 path 와 같은가. */
  private static boolean same(String spec, String path) {
    String to = spec.replaceFirst("\\.(?:vue|[cm]?[jt]sx?)$", "").replaceFirst("^(?:[@~.][\\w.-]*/)+", "").replaceFirst(path.contains("/") ? "^.*/(?=[^/]+/)" : "^.*/", "");
    return ("/" + path.replaceFirst("\\.\\w+$", "")).endsWith("/" + to);
  }

  private static boolean exports(String text, String name) { return Pattern.compile("(?m)^[ \\t]*export\\b[^\\n=(]*(?<![\\w$])" + Pattern.quote(name) + "(?![\\w$])").matcher(text).find(); }

  private static boolean word(String text, String name) { return text.contains(name) && Pattern.compile("(?<![\\w$])" + Pattern.quote(name) + "(?![\\w$])").matcher(text).find(); }

  /** 글이 「… 에」 로 마지막에 짚은 옵션 블록. 없으면 빈 글. */
  private static String into(String told) { return AWAY.matcher(told).results().map(m -> m.group(4)).filter(Objects::nonNull).reduce("", (a, b) -> b); }

  /** 바로 위 문장이 s 가 아닌 곳에 넣으라고 했는가. named 면 s 를 이름으로 짚었다. */
  private static boolean away(String near, AnswerWhole.Source s, String code, boolean named) {
    for (Matcher m = AWAY.matcher(near); m.find(); ) {
      if (named && m.group(4) == null) continue;
      if (m.group(1) != null && SHARED_FILE.matcher(s.path()).find() || m.group(2) != null && POPUP_FILE.matcher(s.name()).find()) continue;
      if (m.group(4) != null && (units("a.ts", code).stream().allMatch(u -> u.block() >= 0 || shape(code, u) == Shape.DECLARED) || units(s.name(), s.text()).stream().anyMatch(u -> u.key().equals(m.group(4))))) continue;
      if (target(near.substring(m.end()).lines().findFirst().orElse(""), false, false)) return true;
    }
    return false;
  }

  /**
   * code 를 넣을 파일과 바꿀 것들. 파일을 하나로 정할 수 없거나 자리를 찾지 못하면 null.
   * 있는 것을 고치는 코드의 파일: 그 함수 · 블록이 있는 파일. 여럿이면 글이 짚은 파일, 줄이 가장 많이 남은 파일, 코드가 쓰는 이름이 다 있는 파일 차례로 고른다.
   * 새 코드의 파일: 코드가 쓰는 이름이 다 있는 파일. 글이 짚은 파일에 없는 이름이 다른 파일에 있으면 넣지 않는다. 이름으로 정할 수 없으면 글이나 답의 다른 코드가 고친 파일(homes)로 정한다.
   */
  private static @Nullable Fit changes(String code, boolean plain, Said said, List<AnswerWhole.Source> all, Map<String, String> homes, Map<String, String> wholes, Set<String> mixed, String talk, String rest) {
    List<AnswerWhole.Source> sources = new ArrayList<>();
    for (AnswerWhole.Source s : all) if (s.path() != null && FrontCheck.reads(s.name()) && sources.stream().noneMatch(o -> o.path().equals(s.path()))) sources.add(s);
    String word = said.file != null ? said.file : said.under;
    // 훅 · 함수를 부르기만 하는 코드는, 그 문장이 거기에 없으면 그것을 내보내는 파일의 것이 아니다.
    Set<String> heads = own(code.stripIndent().lines().filter(l -> !l.isEmpty() && !Character.isWhitespace(l.charAt(0))).collect(Collectors.joining("\n")));
    if (sources.size() > 1 && !MODULE.matcher(code).find()) sources.removeIf(s -> (word == null || !at(s.path(), word)) && kept(s, heads) == 0 && caller(code, s));
    // 확장자 없이 적은 이름이 받은 파일이 아니면 새로 넣지만 않는다.
    boolean known = word == null || word.contains(".") || sources.stream().anyMatch(s -> at(s.path(), word));
    String file = known ? said.file : null;
    List<AnswerWhole.Source> full = sources.stream().filter(s -> (file == null || at(s.path(), file)) && AnswerWhole.wholeFile(s.name(), s.text(), code, talk)).toList();
    Set<String> own = own(code);
    AnswerWhole.Source most = full.isEmpty() ? null : closest(full, code, 1);
    // 다른 파일의 줄이 더 많이 남아 있으면 그 파일의 코드다.
    AnswerWhole.Source rewritten = most == null || said.file == null && sources.stream().anyMatch(s -> kept(s, own) > kept(most, own)) ? null : most;
    wholes.put(code.strip(), rewritten == null ? null : rewritten.path());
    if (rewritten != null && mixed.contains(rewritten.path())) return new Fit(rewritten.path(), has(rewritten.text(), code) ? List.of() : List.of(new Change(rewritten.text().strip(), named(code, rewritten.name(), rewritten.text()).strip())));
    String told = talk + "\n" + said.all;
    boolean imports = IMPORT.matcher(code).find() && flat(IMPORT.matcher(code).replaceAll("")).isEmpty();
    Map<String, List<Change>> fits = new LinkedHashMap<>();
    Set<String> done = new LinkedHashSet<>();
    Set<String> owners = new LinkedHashSet<>();
    // 이 파일의 이름을 적은 주석은 넣지 않는다.
    Map<String, String> bodies = new HashMap<>();
    for (AnswerWhole.Source s : sources) bodies.put(s.path(), named(code, s.name(), s.text()));
    for (AnswerWhole.Source s : rewritten == null ? sources : List.of(rewritten)) {
      String body = bodies.get(s.path());
      boolean parts = section(s.name()).matcher(body).find();
      // 통째로 다시 쓴 파일에 없는 함수는 지우거나 이름을 바꾼 것이다. 첫 줄이 다르면 넣을 수 있는 만큼 원본에 넣는다.
      boolean whole = s == rewritten;
      boolean top = whole && AnswerWhole.sameHead(s.text(), code);
      if (!whole && !parts && (file == null || at(s.path(), file)) && AnswerWhole.sameHead(s.text(), code) && unsure(s.name(), s.text(), code, talk)) return null;
      List<Change> c = top && !parts && !all(s.name(), s.text(), body) ? null : parts ? sections(s.name(), s.text(), body, top, false, talk, told, rest) : members(s.name(), s.text(), body, false, told, rest);
      boolean owner = defines(s, body, parts, file == null);
      if (owner) owners.add(s.path());
      if (c != null && !c.isEmpty() && (owner || word != null || sources.size() < 2 || common(s.text()).stream().noneMatch(declared(code)::contains))) fits.put(s.path(), c);
      else if (c != null && c.isEmpty() || whole || imports && contains(s.text(), code)) done.add(s.path());
    }
    // 글에 없는 다른 파일의 함수를 조금 고친 것이면 파일을 잘못 적은 것이다.
    if (file != null) for (AnswerWhole.Source s : sources) if (fits.containsKey(s.path()) && !at(s.path(), file) && !mentioned(said.all, s.path(), sources) && mine(s, own) && sources.stream().filter(o -> at(o.path(), file)).allMatch(o -> kept(o, own) * CLEAR < kept(s, own))) return null;

    Map<String, Set<String>> users = users(gives(code), sources, homes);
    boolean used = fits.isEmpty() && users.values().stream().anyMatch(u -> !u.isEmpty());
    Map<String, Set<String>> names = sources.size() < 2 || rewritten != null ? Map.of() : imports || used ? users : names(code, sources, owners);
    Set<String> scope = new LinkedHashSet<>();
    if (known && word != null) for (AnswerWhole.Source s : sources) if (at(s.path(), word)) scope.add(s.path());
    boolean here = scope.stream().anyMatch(p -> fits.containsKey(p) || done.contains(p));
    Set<String> inside = new HashSet<>(own);
    for (FrontCheck.Unit u : units("a.tsx", code)) inside.remove(body(code, u).strip().lines().findFirst().orElse(""));
    // 제목 아래의 코드여도 제목의 파일에 없고 다른 파일의 함수를 조금 고친 것이면 그 파일의 것이다. 제목 없이 문장에만 나온 파일이면 다른 파일에만 있는 이름도 쓸 때만 그렇고, 아니면 어느 것인지 모른다.
    boolean soft = !said.hard && word != null && word.equals(said.weak);
    boolean past = false;
    Set<String> there = scope;
    if (file == null && (!here || soft && there.stream().allMatch(p -> kept(p, sources, inside) == 0))) for (AnswerWhole.Source s : sources) {
      if (there.contains(s.path()) || !fits.containsKey(s.path()) || !owners.contains(s.path()) || !(mine(s, own) || soft && kept(s, inside) > 0)) continue;
      boolean only = !soft || names.getOrDefault(s.path(), Set.of()).stream().anyMatch(n -> there.stream().noneMatch(p -> names.getOrDefault(p, Set.of()).contains(n)));
      if (!only) return null;
      past |= only;
    }
    if (past) scope.clear();
    // 쓰는 이름이 다른 파일에만 있고, 줄도 그 파일보다 더 남아 있지 않다.
    Set<String> near = scope.isEmpty() ? fits.keySet() : scope;
    long left = near.stream().filter(fits::containsKey).mapToLong(p -> kept(p, sources, own)).max().orElse(0);
    Set<String> better = near.isEmpty() || near.stream().anyMatch(done::contains) ? new HashSet<>() : better(names, near);
    better.removeIf(p -> kept(p, sources, own) < left);
    // 짚은 파일에 넣을 import 이거나 그 파일에 있는 함수면, 그 함수가 없는 파일은 보지 않는다.
    if (!scope.isEmpty() && imports || near.stream().anyMatch(p -> owners.contains(p) && kept(p, sources, inside) > 0)) better.retainAll(imports ? Set.of() : fits.keySet());
    // 그 함수가 있는 파일에 남은 줄이 없으면, 그 함수를 부르기만 하는 파일만 보지 않는다.
    else if (near.stream().anyMatch(owners::contains)) {
      Set<String> made = units("a.tsx", code).stream().map(FrontCheck.Unit::name).collect(Collectors.toSet());
      better.removeIf(p -> made.containsAll(names.get(p)));
    }
    if (!better.isEmpty()) {
      // 고친다고 짚은 파일이나 코드와 같은 이름을 선언한 파일을 두고 다른 파일에 넣으려면, 고치는 함수가 그 파일에 있어야 한다.
      Set<String> aimed = scope;
      Set<String> makes = declared(code);
      if (better.size() > 1 || (scope.isEmpty() ? !owners.isEmpty() : said.hard || here || Collections.disjoint(better, owners) && sources.stream().anyMatch(s -> aimed.contains(s.path()) && (!Collections.disjoint(declared(s.text()), makes) || firm(said.near, word, s.text()))))) return null;
      scope = better;
    }
    if (file != null || !scope.isEmpty()) {
      Set<String> to = scope;
      fits.keySet().retainAll(to);
      done.retainAll(to);
      owners.removeIf(p -> !to.contains(p) && sources.stream().noneMatch(s -> s.path().equals(p) && mine(s, own)));
    }
    if (word == null && fits.isEmpty() && done.isEmpty()) scope.addAll(shared(said.near, sources));
    // 새 함수 · import 만 넣는 것.
    Map<String, List<Change>> adds = new LinkedHashMap<>();
    Set<String> only = scope;
    if (fits.isEmpty() && (done.isEmpty() || imports || used || said.weak != null) && known && !said.shows && rewritten == null && (word == null || past || !scope.isEmpty())) {
      Set<String> to = full(names, sources.stream().filter(s -> only.isEmpty() || only.contains(s.path())).toList());
      for (AnswerWhole.Source s : sources) {
        if (!to.contains(s.path()) || done.contains(s.path()) || away(said.near, s, code, !scope.isEmpty())) continue;
        String body = bodies.get(s.path());
        List<Change> c = section(s.name()).matcher(body).find() ? sections(s.name(), s.text(), body, false, true, talk, told, rest) : members(s.name(), s.text(), body, true, told, rest);
        if (c != null) adds.put(s.path(), c);
      }
      // this 를 쓰거나 .vue 를 불러오는 코드는, 뷰 화면이 하나면 그 화면의 것이다.
      List<String> pages = sources.stream().map(AnswerWhole.Source::path).filter(p -> p.endsWith(".vue")).toList();
      if (scope.isEmpty() && said.weak == null && pages.size() == 1 && ON_PAGE.matcher(code).find()) adds.keySet().retainAll(pages);
      else if (scope.isEmpty() && (adds.size() > 1 || sources.size() > 1 && names.values().stream().allMatch(Set::isEmpty))) adds.keySet().retainAll(said.weak == null ? homes.keySet() : Set.of(said.weak));
      // 다른 파일에 이미 있는 import 는 이 파일이 그 이름을 쓸 때만 더 넣는다.
      if (scope.isEmpty() && !done.isEmpty()) adds.keySet().removeIf(p -> !p.equals(said.weak) && names.getOrDefault(p, Set.of()).isEmpty());
    }
    if (!done.isEmpty() && (fits.isEmpty() || file == null) && adds.isEmpty()) return new Fit(done.iterator().next(), List.of());
    if (fits.size() > 1) fits.keySet().retainAll(tie(fits.keySet(), sources, code, names, said.all, said.weak));
    // data · created 처럼 어느 화면에나 있는 것만 쓴 코드는, 줄이 가장 많이 남았거나 쓰는 이름이 있는 파일의 것이다.
    if (fits.size() == 1 && scope.isEmpty() && owners.isEmpty() && sources.size() > 1 && into(said.near).isEmpty()) {
      String path = fits.keySet().iterator().next();
      long same = kept(path, sources, own);
      if (same == 0 && names.getOrDefault(path, Set.of()).isEmpty() || sources.stream().anyMatch(s -> kept(s, own) > same)) return null;
    }
    if (fits.size() == 1) return new Fit(fits.keySet().iterator().next(), fits.values().iterator().next());
    if (fits.isEmpty() && adds.size() == 1 && (used || adds.keySet().containsAll(owners))) return new Fit(adds.keySet().iterator().next(), adds.values().iterator().next());
    // 원본에 그대로 있거나 보기로 적은 것, 코드가 아닌 것은 알리지 않는다.
    String where = word != null ? word : said.weak;
    boolean shown = sources.isEmpty() || SHOWS.matcher(said.near).find() || plain && !(said.file != null && ADDS.matcher(said.near).find()) && owners.isEmpty() && !code.stripLeading().startsWith("<") && units("a.tsx", code).isEmpty() || sources.stream().anyMatch(s -> (where == null || where.equals(s.path()) || at(s.path(), where)) && has(s.text(), code));
    return fits.isEmpty() && shown ? new Fit(null, List.of()) : null;
  }

  /** code 가 s 의 것은 고치지 않고 s 가 내보내는 이름을 쓰기만 하는가. */
  private static boolean caller(String code, AnswerWhole.Source s) {
    if (PAGE.matcher(s.name()).find() || defines(s, code, false, true)) return false;
    String bare = QUOTED.matcher(code).replaceAll(" ");
    Set<String> made = declared(bare);
    received(bare, made);
    return CALLED.matcher(bare).results().map(c -> c.group(1)).distinct().anyMatch(c -> !made.contains(c) && exports(s.text(), c));
  }

  /** 공통 함수를 더한다고 했을 때, 하나뿐인 공통 파일. */
  private static Set<String> shared(String near, List<AnswerWhole.Source> sources) {
    Matcher m = SHARED.matcher(near);
    if (!m.find() || !target(near.substring(m.end()).lines().findFirst().orElse(""), false, false)) return Set.of();
    Set<String> out = sources.stream().map(AnswerWhole.Source::path).filter(p -> SHARED_FILE.matcher(p.substring(p.lastIndexOf('/') + 1)).find()).collect(Collectors.toSet());
    return out.size() == 1 ? out : Set.of();
  }

  /** 파일 이름 name 만 적은 한 줄 주석을 뺀 코드. 원본(text)에 있는 주석과, 줄이 주석으로 끝나지 않는 것은 둔다. */
  private static String named(String code, String name, String text) {
    return !code.contains(name) ? code : Pattern.compile("(?m)^[ \\t]*(?=[^\\n]*" + Pattern.quote(name) + ")(?://[^\\n]*|<!--(?:(?!-->)[^\\n])*-->|<%--(?:(?!--%>)[^\\n])*--%>|/\\*(?:(?!\\*/)[^\\n])*\\*/)[ \\t]*\\n").matcher(code).replaceAll(m -> text.lines().anyMatch(l -> l.strip().equals(m.group().strip())) ? Matcher.quoteReplacement(m.group()) : "");
  }

  /** some 의 어느 파일보다도 code 가 쓰는 이름이 더 있는 파일들. import 는 새로 넣을 수 있어 보지 않는다. */
  private static Set<String> better(Map<String, Set<String>> all, Set<String> some) {
    Map<String, Set<String>> names = new LinkedHashMap<>();
    all.forEach((p, has) -> names.put(p, has.stream().filter(n -> !n.startsWith(BROUGHT)).collect(Collectors.toSet())));
    Set<String> out = new LinkedHashSet<>();
    names.forEach((p, has) -> { if (!some.contains(p) && some.stream().allMatch(o -> has.size() > names.get(o).size() && has.containsAll(names.get(o)))) out.add(p); });
    return out;
  }

  /** sources 에 있는 이름이 다 있는 파일들. 있는 이름이 없으면 모든 파일이다. */
  private static Set<String> full(Map<String, Set<String>> names, List<AnswerWhole.Source> sources) {
    Set<String> every = new HashSet<>();
    for (AnswerWhole.Source s : sources) every.addAll(names.getOrDefault(s.path(), Set.of()));
    return sources.stream().map(AnswerWhole.Source::path).filter(p -> every.isEmpty() || names.getOrDefault(p, Set.of()).containsAll(every)).collect(Collectors.toCollection(LinkedHashSet::new));
  }

  /** import 와 값의 선언만 적은 code 가 만드는 이름들. 다른 것이 있으면 비었다. */
  private static Set<String> gives(String code) {
    Set<String> out = new LinkedHashSet<>();
    StringBuilder rest = new StringBuilder(code);
    for (FrontCheck.Unit u : units("a.tsx", code)) {
      if (u.block() >= 0) continue;
      if (function(u) || shape(code, u) != Shape.DECLARED) return Set.of();
      out.add(u.name());
      for (int k = u.from(); k < u.to(); k++) rest.setCharAt(k, ' ');
    }
    for (Matcher i = IMPORT.matcher(rest); i.find(); ) out.addAll(read(i.group()).all);
    return flat(IMPORT.matcher(rest).replaceAll("")).isEmpty() ? out : Set.of();
  }

  /** gives 를 쓰는데 아직 없는 파일마다 그 이름들. homes 에는 답의 다른 코드까지 넣은 글이 있고, 거기에 쓰거나 이미 다 가진 파일이 있으면 그 밖의 파일은 보지 않는다. */
  private static Map<String, Set<String>> users(Set<String> gives, List<AnswerWhole.Source> sources, Map<String, String> homes) {
    Map<String, Set<String>> out = new LinkedHashMap<>();
    boolean home = false;
    for (AnswerWhole.Source s : sources) {
      Set<String> has = out.computeIfAbsent(s.path(), x -> new HashSet<>());
      if (gives.isEmpty()) continue;
      String rest = IMPORT.matcher(homes.getOrDefault(s.path(), s.text())).replaceAll("");
      String is = IMPORT.matcher(s.text()).replaceAll("");
      if (!PAGE.matcher(s.name()).find()) {
        rest = QUOTED.matcher(rest).replaceAll(" ");
        is = QUOTED.matcher(is).replaceAll(" ");
      }
      Set<String> had = declared(is);
      received(is, had);
      for (Matcher i = IMPORT.matcher(s.text()); i.find(); ) had.addAll(read(i.group()).all);
      for (Matcher t = TYPE.matcher(s.text()); t.find(); ) had.add(t.group(1));
      for (String n : gives) if (!had.contains(n) && uses(rest, n)) has.add(n);
      home |= homes.containsKey(s.path()) && (!has.isEmpty() || had.containsAll(gives));
    }
    if (home) out.forEach((p, has) -> { if (!homes.containsKey(p)) has.clear(); });
    return out;
  }

  private static final Pattern THIS = Pattern.compile("\\bthis\\.([A-Za-z_][\\w$]*+)");
  /** 다른 것의 필드 · 태그 · 태그의 속성이 아닌 이름. */
  private static final Pattern USED = Pattern.compile("(?<![\\w$<])(?<!</)(?<!(?<!\\.\\.)\\.)[A-Za-z_$][\\w$]*+(?!\\s*+:(?!:)|=[\"'{])");
  private static final Pattern TICKS = Pattern.compile("`[^`]*+`");
  private static final Pattern CAUGHT = Pattern.compile("\\bcatch\\s*+\\(\\s*+([\\w$]++)");
  private static final Pattern ON_PAGE = Pattern.compile("\\bthis\\.|\\.vue['\"]");
  /** 부른 함수. */
  private static final Pattern CALLED = Pattern.compile("(?<![\\w$.])([A-Za-z_$][\\w$]*+)(?=\\s*+(?:\\(|\\.\\w))");
  /** 컴포넌트가 받는 props, 훅이 받는 값. */
  private static final Pattern PROPS = Pattern.compile("(?:\\bfunction\\s++(?:[A-Z]|use[A-Z])[\\w$]*+|\\bconst\\s++(?:[A-Z]|use[A-Z])[\\w$]*+[^=\\n]*+=\\s*+(?:[\\w.]++\\s*+\\(\\s*+)*+(?:function\\b[^(\\n]*+)?)\\s*+\\(");

  /**
   * 파일마다, code 가 밖에서 가져다 쓰는 이름 가운데 그 파일에 있는 것: this. 의 필드, 선언, props, code 가 만드는 함수를 부르는 곳, import.
   * 어느 파일에서나 가져다 쓸 수 있는 것(export, 모듈이 아닌 js 의 전역)은 뺀다.
   */
  private static Map<String, Set<String>> names(String said, List<AnswerWhole.Source> sources, Set<String> owners) {
    // 화면 태그에 적은 말은 이름이 아니다.
    String code = !said.stripLeading().startsWith("<") ? said : SECTION.matcher(said).results().filter(s -> s.group(1).equalsIgnoreCase("script")).map(s -> inner(s.group())).collect(Collectors.joining("\n"));
    StringBuilder text = new StringBuilder(code);
    for (Matcher t = TICKS.matcher(code); t.find(); ) text.append('\n').append(t.group().replaceAll("(?s)(?:\\A|})[^$]*+(?:\\$(?!\\{)[^$]*+)*+", " ").replace("${", " "));
    String bare = QUOTED.matcher(TICKS.matcher(text).replaceAll(" ")).replaceAll(" ");
    Set<String> fields = THIS.matcher(bare).results().map(t -> t.group(1)).collect(Collectors.toSet());
    Set<String> roots = USED.matcher(bare).results().map(t -> t.group()).collect(Collectors.toSet());
    Set<String> made = new HashSet<>();
    Set<String> calls = new HashSet<>();
    for (FrontCheck.Unit u : units("a.tsx", code)) {
      made.add(u.name());
      if (function(u) && !HOOKS.contains(u.name()) && !exports(code, u.name())) calls.add(u.name());
    }
    fields.removeIf(f -> made.contains(f) || Pattern.compile("(?m)^[ \\t]*" + Pattern.quote(f) + "\\s*:").matcher(code).find());
    made.addAll(declared(bare));
    received(bare, made);
    for (Matcher m = CAUGHT.matcher(bare); m.find(); ) made.add(m.group(1));
    for (Matcher i = IMPORT.matcher(code); i.find(); ) made.addAll(read(i.group()).all);
    roots.removeAll(made);
    roots.removeAll(DECLARING);
    Map<String, Set<String>> out = new LinkedHashMap<>();
    Map<String, Set<String>> brings = new LinkedHashMap<>();
    // 내보내는 함수를 부르는 코드는, 저도 내보낼 때만 같은 파일의 것일 수 있다.
    boolean exported = MODULE.matcher(code).find();
    for (AnswerWhole.Source s : sources) {
      Set<String> has = out.computeIfAbsent(s.path(), x -> new HashSet<>());
      Set<String> from = brings.computeIfAbsent(s.path(), x -> new HashSet<>());
      // 화면이 가져다 쓰는 mixin 의 것도 그 화면의 것이다.
      List<AnswerWhole.Source> mixed = sources.stream().filter(o -> o == s || !PAGE.matcher(o.name()).find() && word(s.text(), o.name().replaceFirst("\\..*", ""))).toList();
      for (String f : fields) if (mixed.stream().anyMatch(o -> Pattern.compile("(?<![\\w$.])['\"]?" + Pattern.quote(f) + "['\"]?\\s*[:(]|\\bthis\\." + Pattern.quote(f) + "(?![\\w$])|['\"]" + Pattern.quote(f) + "['\"]").matcher(o.text()).find())) has.add(THIS_DOT + f);
      String rest = IMPORT.matcher(s.text()).replaceAll("");
      for (Matcher i = IMPORT.matcher(s.text()); i.find(); ) for (String n : read(i.group()).all) if (roots.contains(n) && (OURS.matcher(spec(i.group())).lookingAt() || !HOOK.matcher(n).matches())) from.add(BROUGHT + n);
      // 화면의 @click="remove" 는 부르는 것이고, 모듈의 '/order/remove' 는 글이다.
      String calling = PAGE.matcher(s.name()).find() ? rest : QUOTED.matcher(rest).replaceAll(" ");
      if (!owners.contains(s.path())) for (String n : calls) if (word(calling, n)) if (PAGE.matcher(s.name()).find() && section(s.name()) != SECTION) from.add(BROUGHT + n); else has.add(n);
      if (!PAGE.matcher(s.name()).find() && rest.equals(s.text()) && !MODULE.matcher(rest).find()) continue;
      String clean = QUOTED.matcher(rest).replaceAll(" ");
      Set<String> declared = declared(rest);
      Map<Integer, Integer> heads = parameters(clean).stream().collect(Collectors.toMap(p -> p[0], p -> p[1]));
      for (Matcher m = PROPS.matcher(clean); m.find(); ) if (heads.containsKey(m.end() - 1)) words(clean.substring(m.end(), heads.get(m.end() - 1)), declared);
      declared.removeAll(common(s.text()));
      for (String n : roots) if (declared.contains(n)) if (!exports(rest, n)) has.add(n); else if (exported) from.add(BROUGHT + n);
    }
    // 한 파일이 선언한 이름을 다른 파일이 import 했으면 둘 다 가진 것이다.
    for (String p : out.keySet()) for (String n : brings.get(p)) if (out.values().stream().anyMatch(o -> o.contains(n.substring(BROUGHT.length())))) out.get(p).add(n.substring(BROUGHT.length()));
    // import 와, 화면끼리 같이 쓰는 JSP 의 함수를 부르는 것은 그 밖의 이름으로 가를 수 없을 때만 본다.
    Set<String> full = full(out, sources);
    if (full.size() > 1) for (String p : full) out.get(p).addAll(brings.get(p));
    return out;
  }

  private static final String THIS_DOT = "this.";
  /** 선언할 때 쓰는 말. const enum 의 enum 은 이름이 아니다. */
  private static final Set<String> DECLARING = Set.of("const", "let", "var", "function", "class", "enum");
  private static final String BROUGHT = "import ";

  /** 이보다 짧은 줄과 태그 이름뿐인 줄, 슬롯을 여는 줄은 여러 곳에 있다. */
  private static final int OWN_LINE = 12;
  private static final Pattern BARE = Pattern.compile("<template (?:#|v-slot|slot)[^>]*>|</?[\\w-]+(?: (?:setup|scoped|lang=\"\\w+\"))*\\s*/?>");
  /** 가장 많이 남은 파일의 줄이 다음 파일의 이만큼은 넘어야 그 파일의 블록으로 본다. */
  private static final int CLEAR = 2;

  /** 다른 파일의 코드로 보는 줄 수와 몫: 세 줄 이상이고 네 줄에 세 줄은 그 파일에 있다. */
  private static final int OWN_LINES = 3;
  private static final int OWN_SHARE = 4;

  /** code 에서 어느 파일의 것인지 알 수 있는 줄. */
  private static Set<String> own(String code) { return code.lines().map(String::strip).filter(l -> l.length() >= OWN_LINE && !BARE.matcher(l).matches()).collect(Collectors.toSet()); }

  /** code 의 줄(own)이 거의 s 에 있어, 그 파일의 함수를 조금 고친 것인가. */
  private static boolean mine(AnswerWhole.Source s, Set<String> own) { return kept(s, own) >= OWN_LINES && kept(s, own) * OWN_SHARE >= own.size() * (OWN_SHARE - 1); }

  private static long kept(String path, List<AnswerWhole.Source> sources, Set<String> own) { return sources.stream().filter(s -> s.path().equals(path)).mapToLong(s -> kept(s, own)).sum(); }

  /** lines 가운데 s 에 남아 있는 줄의 수. */
  private static long kept(AnswerWhole.Source s, Set<String> lines) { return s.text().lines().map(String::strip).filter(lines::contains).distinct().count(); }

  /** 원본의 줄이 code 에 가장 많이 남아 있는 파일. 다음 파일의 times 배를 넘지 않으면 null. */
  static @Nullable AnswerWhole.Source closest(List<AnswerWhole.Source> some, String code, int times) {
    if (some.size() == 1) return some.get(0);
    Set<String> lines = own(code);
    AnswerWhole.Source best = null;
    long most = 0;
    long second = 0;
    for (AnswerWhole.Source s : some) {
      long n = kept(s, lines);
      if (n > most) best = s;
      second = Math.max(second, Math.min(n, most));
      most = Math.max(most, n);
    }
    return most > second * times ? best : null;
  }

  /**
   * 여러 파일에 들어가는 코드의 파일: 그 줄이 남아 있는 파일, 쓰는 이름이 다 있는 파일, 글(weak, told)에 이름이 나온 하나뿐인 파일, 남은 줄이 다른 파일의 것을 모두 담은 파일.
   * 줄과 이름과 글이 다른 파일을 가리키면 정하지 않는다.
   */
  private static Set<String> tie(Set<String> paths, List<AnswerWhole.Source> sources, String code, Map<String, Set<String>> names, String told, @Nullable String weak) {
    List<AnswerWhole.Source> some = sources.stream().filter(s -> paths.contains(s.path())).toList();
    AnswerWhole.Source near = closest(some, code, CLEAR);
    Set<String> full = full(names, some);
    if (near != null) return full.isEmpty() || full.contains(near.path()) ? Set.of(near.path()) : paths;
    Set<String> own = own(code);
    Map<String, Set<String>> left = new LinkedHashMap<>();
    for (AnswerWhole.Source s : some) left.put(s.path(), s.text().lines().map(String::strip).filter(own::contains).collect(Collectors.toSet()));
    if (full.size() == 1 && left.values().stream().allMatch(l -> l.size() <= left.get(only(full)).size())) return full;
    Set<String> named = new HashSet<>();
    if (weak != null && paths.contains(weak)) named.add(weak);
    else for (AnswerWhole.Source s : some) if (mentioned(told, s.path(), sources)) named.add(s.path());
    Set<String> all = left.keySet().stream().filter(p -> left.entrySet().stream().allMatch(o -> o.getKey().equals(p) || left.get(p).size() > o.getValue().size() && left.get(p).containsAll(o.getValue()))).collect(Collectors.toSet());
    return named.size() == 1 && (all.isEmpty() || all.equals(named)) ? named : named.size() != 1 && all.size() == 1 && full.containsAll(all) ? all : paths;
  }

  /** code 의 import 가 text 에 다 있는가. */
  private static boolean contains(String text, String code) { return IMPORT.matcher(code).results().allMatch(i -> imported(text, i.group())); }

  /** 주석으로 막은 줄은 있는 것이 아니다. */
  private static boolean imported(String text, String line) { return has(text.replaceAll("(?m)^[ \\t]*//.*$", ""), line.strip().replaceAll(";$", "")); }

  /** text 가 name 을 쓰는가. 화면에는 order-popup 으로도 쓴다. */
  private static boolean uses(String text, String name) { return word(text, name) || Character.isUpperCase(name.charAt(0)) && Pattern.compile("<" + Pattern.quote(name.replaceAll("(?<=[a-z0-9])(?=[A-Z])", "-").toLowerCase()) + "(?![\\w-])").matcher(text).find(); }

  /** 제목에 컴포넌트 이름만 적었을 때 붙이는 확장자. */
  private static final String ANY = ".*";

  /** 답에 적은 파일 이름(확장자가 없으면 컴포넌트 이름)이 이 경로인가. 폴더까지 적었으면 폴더도 같아야 한다. */
  private static boolean at(String path, String file) {
    String is = path.replace('\\', '/');
    String name = is.substring(is.lastIndexOf('/') + 1);
    if (!file.substring(file.lastIndexOf('/') + 1).contains(".") || file.endsWith(ANY)) return name.replaceFirst("\\.[^.]*$", "").equals(file.substring(file.lastIndexOf('/') + 1).replace(ANY, ""));
    return ("/" + is).endsWith("/" + file);
  }

  /** 답에 적은 파일 이름에서, 이름이 같은 받은 파일들과 가장 길게 맞는 뒤쪽만. 폴더를 잘못 적었으면, 그런 이름의 파일이 여럿이거나 index.js 처럼 흔한 이름일 때는 적은 그대로 준다. */
  private static String tail(String said, List<AnswerWhole.Source> sources) {
    String file = said.replace('\\', '/');
    String[] b = file.split("/");
    Set<String> same = new HashSet<>();
    int most = 0;
    for (AnswerWhole.Source s : sources) {
      String[] a = s.path() == null ? new String[0] : s.path().replace('\\', '/').split("/");
      int n = 0;
      while (n < Math.min(a.length, b.length) && a[a.length - 1 - n].equals(b[b.length - 1 - n])) n++;
      if (n > 0) same.add(s.path());
      most = Math.max(most, n);
    }
    boolean wrong = most == 1 && b.length > 1 && b[b.length - 2].matches("[\\w$-]+") && (same.size() > 1 || b[b.length - 1].startsWith("index."));
    return most == 0 || wrong ? file : String.join("/", List.of(b).subList(b.length - most, b.length));
  }

  /** 글(line)에 path 의 파일 이름이 있는가. 이름이 같은 파일이 여럿인데 폴더까지 적었으면 폴더도 같아야 한다. */
  static boolean mentioned(String line, String path, List<AnswerWhole.Source> sources) {
    String name = path.substring(path.replace('\\', '/').lastIndexOf('/') + 1);
    if (!AnswerWhole.mentioned(line, name)) return false;
    List<String> said = FILE_NAME.matcher(line).results().map(f -> tail(f.group(), sources)).filter(f -> f.substring(f.lastIndexOf('/') + 1).equals(name)).toList();
    return said.isEmpty() || said.stream().anyMatch(f -> at(path, f));
  }

  private static final Pattern DECLARATION = Pattern.compile("\\b(?:const|let|var|function|class)\\s++([A-Za-z_$][\\w$]*+)");

  /** text 가 선언한 이름들. let a = 0, b = 0 의 b 와 풀어 받은 것도 든다. */
  private static Set<String> declared(String text) {
    Set<String> out = new HashSet<>();
    for (Matcher m = DECLARATION.matcher(text); m.find(); ) {
      out.add(m.group(1));
      if (text.startsWith("function", m.start()) || text.startsWith("class", m.start())) continue;
      int depth = 0;
      for (int k = m.end(); k < text.length() && depth >= 0 && ";\n".indexOf(text.charAt(k)) < 0; k++) {
        char c = text.charAt(k);
        depth += "([{".indexOf(c) >= 0 ? 1 : ")]}".indexOf(c) >= 0 ? -1 : 0;
        Matcher next = c == ',' && depth == 0 ? NEXT.matcher(text).region(k, text.length()) : null;
        if (next != null && next.lookingAt()) out.add(next.group(1));
      }
    }
    for (Matcher m = DESTRUCTURED.matcher(text); m.find(); ) words(m.group(1), out);
    return out;
  }

  private static final Pattern NEXT = Pattern.compile(",[ \\t]*+([A-Za-z_$][\\w$]*+)(?=[ \\t]*+(?:[=,;\\n]|$))");

  private static final Pattern SAME_AS_HOOK = Pattern.compile("(?i)\\bconst\\s++([\\w$]++)\\s*+=\\s*+(use\\1)\\s*+\\(");

  /** 훅의 이름 그대로 받은 것: const navigate = useNavigate(). 패키지의 것이면 어느 화면이나 만들 수 있어, 있다고 그 파일의 코드인 것은 아니다. */
  private static Set<String> common(String text) {
    Set<String> ours = IMPORT.matcher(text).results().map(i -> i.group()).filter(i -> OURS.matcher(spec(i)).lookingAt()).flatMap(i -> read(i).all.stream()).collect(Collectors.toSet());
    return SAME_AS_HOOK.matcher(text).results().filter(m -> !ours.contains(m.group(2))).map(m -> m.group(1)).collect(Collectors.toSet());
  }

  /** 패키지가 아니라 프로젝트의 파일. */
  private static final Pattern OURS = Pattern.compile("[./~]|@/");

  /** code 가 쓴 함수 · 선언이 이 파일에 있는가. deep 이면 함수 안에서 선언한 것도 본다. created 처럼 어느 화면에나 있는 것은 뺀다. */
  private static boolean defines(AnswerWhole.Source s, String code, boolean parts, boolean deep) {
    Set<String> names = new HashSet<>();
    Set<String> taken = new HashSet<>();
    StringBuilder script = new StringBuilder();
    if (parts) for (Matcher m = section(s.name()).matcher(code); m.find(); ) if (m.group(1).equalsIgnoreCase("script")) script.append(inner(m.group())).append('\n');
    String text = parts ? script.toString() : code;
    for (FrontCheck.Unit u : units(piece(s.name()), text)) if ((u.block() < 0 || !u.key().isEmpty()) && !HOOKS.contains(u.name())) (takes(text, u) ? taken : names).add(u.name());
    for (Matcher m = OPENING.matcher(text); m.find(); ) names.add(m.group(1) != null ? m.group(1) : m.group(2));
    names.removeAll(common(s.text()));
    Set<String> types = TYPE.matcher(text).results().map(t -> t.group(1)).collect(Collectors.toSet());
    if (TYPE.matcher(s.text()).results().anyMatch(t -> types.contains(t.group(1)))) return true;
    if (names.isEmpty() && taken.isEmpty()) return false;
    for (FrontCheck.Unit u : units(s.name(), s.text())) if (names.contains(u.name()) || taken.contains(u.name()) && takes(s.text(), u)) return true;
    return deep && (DECLARATION.matcher(s.text()).results().anyMatch(d -> names.contains(d.group(1))) || !taken.isEmpty() && FrontCheck.locals(s.name(), s.text()).stream().anyMatch(u -> taken.contains(u.name()) && takes(s.text(), u)));
  }

  /** 답이 빠뜨려도 원본의 여는 태그에서 살리는 것. setup 은 export default 로 고쳐 쓴 답이면 뺀 것이 맞다. */
  private static final Pattern LANG = Pattern.compile("(?i)\\s+(lang)\\s*=\\s*(?:\"[^\"]*\"|'[^']*')|\\s+(setup)(?=[\\s>])");

  /** template · script · style 을 쓴 답. 놓을 자리를 모르면 null, 파일을 통째로(whole) 쓴 것이면 빈 목록. room 은 members 와 같다. */
  private static @Nullable List<Change> sections(String name, String text, String code, boolean whole, boolean room, String talk, String told, String answer) {
    List<String> had = new ArrayList<>();
    List<Integer> used = new ArrayList<>();
    Pattern section = section(name);
    Matcher m = section.matcher(text);
    while (m.find()) had.add(m.group());
    List<Change> out = new ArrayList<>();
    Matcher now = section.matcher(code);
    while (now.find()) {
      int at = -1;
      int most = -1;
      int fits = 0;
      boolean script = now.group(1).equalsIgnoreCase("script");
      for (int k = 0; k < had.size(); k++) {
        if (used.contains(k) || !had.get(k).toLowerCase().startsWith("<" + now.group(1).toLowerCase())) continue;
        // 다른 파일을 붙이는 script 는 그 줄 하나가 그대로일 때만 같은 것이다.
        if (script && (SRC.matcher(tag(had.get(k))).find() || SRC.matcher(tag(now.group())).find()) && !tag(had.get(k)).equals(tag(now.group()))) continue;
        fits++;
        // JSP 처럼 script 가 여럿이면 같은 함수가 있는 것이다.
        int same = shared(name, had.get(k), now.group());
        if (same > most) at = k;
        most = Math.max(most, same);
      }
      boolean lone = script && fits > 1 && most < SAME_NAME && had.stream().noneMatch(h -> has(h, now.group()));
      if (at < 0 && name.endsWith(".vue") && !had.isEmpty() && now.group(1).equalsIgnoreCase("style")) {
        // 마지막 블록도 바꾸는 답이면 그 전에 넣어야 자리를 찾는다.
        out.add(0, new Change(had.get(had.size() - 1), had.get(had.size() - 1) + "\n\n" + now.group().replaceFirst("\\A" + STYLE, "<style scoped>")));
        continue;
      }
      if (at < 0 || lone && !room) return null;
      used.add(at);
      String was = inner(had.get(at));
      String inner = inner(now.group());
      if (script && has(was, inner) && !drops(talk, missing(piece(name), was, inner))) continue;
      boolean elided = AiEdits.omitted(was, inner);
      // 「나머지는 그대로」 만 적은 블록은 고칠 것이 없다.
      if (elided && without(NOTES, inner).isBlank()) continue;
      if (script && (elided || lone || !whole(name, was, inner, talk) || IMPORT.matcher(was).find() && !IMPORT.matcher(inner).find())) {
        List<Change> some = !elided && unsure(piece(name), was, inner, talk) ? null : members(name, text, inner, room, told, answer);
        if (some == null) return null;
        out.addAll(some);
      }
      else if (now.group(1).equalsIgnoreCase("style") && (elided || !kept(was, inner))) {
        // 파일을 통째로 쓴 답이면 스타일도 다시 쓴 것이다.
        String to = !elided && had.size() > 1 && had.stream().allMatch(h -> section.matcher(code).results().anyMatch(o -> o.group(1).equalsIgnoreCase(h.substring(1, 1 + o.group(1).length())))) ? null : rules(was, inner);
        if (to == null) return null;
        out.add(new Change(had.get(at), tag(had.get(at)) + to + had.get(at).substring(tag(had.get(at)).length() + was.length())));
      }
      else if (elided || !script && !tagged(was, inner)) {
        if (elided || whole || !now.group(1).equalsIgnoreCase("template")) return null;
        // template 으로 감싸 고친 태그만 적은 것은 감싸지 않은 조각과 같다.
        String part = inner.replaceAll("\\A\\s*\\n|\\s+\\z", "");
        Change c = inserted(had.get(at), part);
        if (c == null) c = element(had.get(at), part, talk);
        if (c == null || text.indexOf(c.was) != text.lastIndexOf(c.was)) return null;
        out.add(c);
      }
      else {
        // 스타일만 적은 조각은 원본의 여는 태그를 쓴다.
        String tag = tag(now.group()).equals(STYLE) || !whole && now.group(1).equalsIgnoreCase("style") && !SECTION.matcher(told).find() && tag(now.group()).matches("<style lang=\"\\w+\">") ? tag(had.get(at)) : tag(now.group());
        for (Matcher lang = LANG.matcher(tag(had.get(at))); lang.find(); ) {
          boolean has = LANG.matcher(tag).results().anyMatch(t -> Objects.equals(t.group(1), lang.group(1)));
          if (!has && (lang.group(1) != null || !EXPORTS.matcher(inner).find())) tag = tag.substring(0, tag.length() - 1) + lang.group() + ">";
        }
        out.add(new Change(had.get(at), tag + now.group().substring(tag(now.group()).length())));
      }
    }
    boolean rest = without(NOTES, section.matcher(code).replaceAll("")).isBlank();
    out.removeIf(c -> c.was.equals(c.to));
    return whole && used.size() == had.size() ? List.of() : rest ? out : null;
  }

  private static final Set<String> STYLES = Set.of("css", "scss", "sass", "less");
  private static final String STYLE = "<style>";
  private static final Pattern STYLE_FILE = Pattern.compile("[\\w-]\\.(?:css|scss|sass|less)(?!\\w)");
  /** 스타일이 고르는 class · id. */
  private static final Pattern PICK = Pattern.compile("[.#]([A-Za-z_][\\w-]*+)(?=[^{};]*\\{)");
  /** 스타일 블록 하나의 머리와, 그 안에서 정한 속성 · 안쪽 블록의 이름. */
  private static final Pattern RULE = Pattern.compile("([^{};]*+)\\{");
  private static final Pattern STYLED = Pattern.compile("(?<=[{;}])\\s*+(?:([$@\\w-]++)\\s*+:(?=[^{}]*+[;}])|([^{};]++)(?=\\{))");

  private static boolean picked(String text, String pick) { return Pattern.compile("(?<![\\w-])" + Pattern.quote(pick) + "(?![\\w-])").matcher(text).find(); }

  /** 스타일 was 에서 now 의 블록과 같은 것을 고르는 블록은 바꾸고 새 블록은 끝에 더한 글. 있던 속성이 빠졌거나 블록이 아닌 것이 있으면 null. */
  private static @Nullable String rules(String was, String now) {
    String out = was.stripTrailing();
    int from = 0;
    String code = hollow(now);
    for (Matcher r = RULE.matcher(code); r.find(from) && r.start() == from; ) {
      int end = close(code, r.end() - 1);
      String one = code.substring(from, end);
      String body = now.substring(r.end(), end);
      String text = added(was, now.substring(from, r.end())) + body;
      from = end;
      if (r.group(1).isBlank() || !STYLED.matcher(one).find() || !one.endsWith("}") || AiEdits.elided(was, body) || ELLIPSIS.matcher(body).find()) return null;
      String old = hollow(out);
      String same = null;
      int start = 0;
      for (int at = 0; at < old.length(); ) {
        Matcher o = RULE.matcher(old).region(at, old.length());
        if (!o.find()) break;
        at = close(old, o.end() - 1);
        if (!tight(o.group(1)).equals(tight(r.group(1)))) continue;
        if (same != null) return null;
        start = o.start() + o.group(1).length() - o.group(1).stripLeading().length();
        same = out.substring(start, at);
        if (!same.endsWith("}")) return null;
      }
      if (same != null && notes(text.substring(0, text.length() - body.length())).stream().allMatch(was::contains)) text = r.group(1).stripLeading() + "{" + body;
      if (same != null && !properties(one).containsAll(properties(hollow(same)))) return null;
      String indent = AiEdits.indentAt(out, Math.max(0, same == null ? out.lastIndexOf('}') : start));
      String fresh = AiEdits.indented(text.strip(), AiEdits.indentAt(text, text.length() - 1), indent);
      out = same == null ? out + "\n" + (out.isBlank() ? "" : "\n") + indent + fresh : out.substring(0, start) + fresh.stripLeading() + out.substring(start + same.length());
    }
    return from == 0 || !code.substring(from).isBlank() ? null : out + was.substring(was.stripTrailing().length());
  }

  private static Set<String> properties(String rule) { return STYLED.matcher(rule).results().map(p -> tight(p.group())).collect(Collectors.toSet()); }

  /** 주석을 같은 길이의 빈칸으로 바꾼 글. */
  private static String hollow(String text) { return NOTES.matcher(text).replaceAll(n -> n.group(1) == null ? " ".repeat(n.group().length()) : Matcher.quoteReplacement(n.group())); }

  private static final Pattern SRC = Pattern.compile("(?i)\\bsrc\\s*=");
  /** 여는 태그만 같고 같은 함수가 하나도 없으면 이보다 작다. */
  private static final int SAME_NAME = 2;

  private static String tag(String block) { return block.substring(0, block.indexOf('>') + 1); }

  /** 블록을 통째로 다시 쓴 것인가: 원래 있던 함수 · 선언이 다 있고, 그 밖의 줄도 거의 남아 있다. */
  private static boolean whole(String name, String was, String now, String talk) {
    if (!all(piece(name), was, now) && !drops(talk, missing(piece(name), was, now))) return false;
    StringBuilder rest = new StringBuilder(was);
    for (FrontCheck.Unit u : units(piece(name), was)) for (int k = u.from(); k < u.to(); k++) if (rest.charAt(k) != '\n') rest.setCharAt(k, ' ');
    return kept(IMPORT.matcher(rest).replaceAll(""), now);
  }

  /** was 의 줄이 절반은 now 에 남아 있는가. */
  static boolean kept(String was, String now) {
    List<String> lines = without(NOTES, was).lines().map(String::strip).filter(l -> l.matches(".*\\w.*")).toList();
    Set<String> has = new java.util.HashSet<>(now.lines().map(String::strip).toList());
    return lines.stream().filter(has::contains).count() * 2 >= lines.size();
  }

  private static final Pattern TAG = Pattern.compile("<[A-Za-z][\\w.-]*");

  /** was 의 태그가 절반은 now 에 남아 있는가. 넣을 태그만 적은 template 을 거른다. */
  private static boolean tagged(String was, String now) {
    List<String> left = TAG.matcher(now).results().map(t -> t.group()).collect(Collectors.toCollection(ArrayList::new));
    List<String> tags = TAG.matcher(without(NOTES, was)).results().map(t -> t.group()).toList();
    return tags.stream().filter(left::remove).count() * 2 >= tags.size();
  }

  /** code 가 함수 · 선언 하나만 없고 새것도 없이 text 를 다 쓴 글이면 그 하나의 이름. */
  private static @Nullable String missing(String name, String text, String code) {
    Set<String> has = new LinkedHashSet<>();
    Set<String> had = new LinkedHashSet<>();
    List<FrontCheck.Unit> old = units(name, text);
    for (FrontCheck.Unit u : old) had.add(u.name());
    for (FrontCheck.Unit u : units(piece(name), code)) if (!had.contains(u.name()) && (u.block() < 0 || !u.key().isEmpty())) return null; else has.add(u.name());
    FrontCheck.Unit gone = null;
    for (FrontCheck.Unit u : old) {
      if (has.contains(u.name()) || gone != null && u.from() < gone.to()) continue;
      if (gone != null) return null;
      gone = u;
    }
    return gone == null || !AnswerLoss.paired(code) ? null : gone.name();
  }

  /** 지우라는 말. 「삭제 버튼」 은 아니다. */
  private static final String DROP = "(?:삭제|제거|빼[고줘기]|뺀다|뺍니|지우|지워|지운|지웁|없애|없앤|없앱)(?!(?:하|되)?지 ?(?:마|말|않))(?! ?(?:버튼|기능|API|메서드|함수))";
  private static final Pattern DROPS = Pattern.compile(DROP);

  /** talk 에서 name 을 지우라고 했는가. 「name 에서 … 을 지운다」 는 그 안의 것을 지우는 것이다. */
  static boolean drops(String talk, @Nullable String name) { return name != null && Pattern.compile("(?<![\\w$])" + Pattern.quote(name) + "(?![\\w$])(?![`'\")]*+ ?(?:에서?|의|안|중)(?![가-힣]))[^\\n.]{0,30}" + DROP).matcher(talk).find(); }

  /** 무엇을 지우라고 했고 함수 하나만 빠졌는데 그것을 지우라는 말인지 모르는가. */
  private static boolean unsure(String name, String text, String code, String talk) {
    if (!DROPS.matcher(talk).find()) return false;
    String gone = missing(name, text, code);
    return gone != null && !drops(talk, gone);
  }

  /** 두 블록에 다 있는 함수 · 선언의 수. 여는 태그까지 같으면 하나 더. */
  private static int shared(String name, String a, String b) {
    Set<String> names = new LinkedHashSet<>();
    for (FrontCheck.Unit u : units(piece(name), inner(a))) names.add(u.name());
    Set<String> has = new LinkedHashSet<>();
    for (FrontCheck.Unit u : units(piece(name), inner(b))) has.add(u.name());
    names.retainAll(has);
    return names.size() * 2 + (tag(a).equals(tag(b)) ? 1 : 0);
  }

  private static String inner(String block) { return block.replaceAll("\\A<[^>]*>|</\\w+>\\z", ""); }

  private static final Pattern EXPORTS = Pattern.compile("(?m)^[ \\t]*(?:export\\s+default\\b|module\\.exports\\s*=)");

  /** 원본의 끝까지 쓴 글인가: template · script · style 이 다 있고, 맨 아래의 선언(talk 에서 지우라고 했으면 없어도 된다)과 export default 가 있다. */
  static boolean ends(String name, String text, String code, String talk) {
    Pattern section = section(name);
    Set<String> kinds = new LinkedHashSet<>();
    for (Matcher m = section.matcher(text); m.find(); ) kinds.add(m.group(1).toLowerCase());
    for (Matcher m = section.matcher(code); m.find(); ) kinds.remove(m.group(1).toLowerCase());
    if (!kinds.isEmpty()) return false;
    if (section == SECTION) {
      // template 은 다 쓰고 script 에는 고친 함수만 쓴 답이 있다.
      Set<String> had = units(name, text).stream().map(FrontCheck.Unit::name).collect(Collectors.toSet());
      Set<String> gone = new HashSet<>(had);
      for (FrontCheck.Unit u : units(name, code)) gone.remove(u.name());
      gone.removeAll(declared(code));
      for (Matcher i = IMPORT.matcher(code); i.find(); ) gone.removeAll(read(i.group()).all);
      if (gone.size() > 1 && gone.size() * 2 >= had.size()) return false;
    }
    if (PAGE.matcher(name).find()) return has(code, text.strip().substring(text.strip().lastIndexOf('\n') + 1));
    if (EXPORTS.matcher(text).find() && !EXPORTS.matcher(code).find()) return false;
    // 고친 타입 하나만 쓴 답은 파일을 통째로 쓴 것이 아니다.
    Set<String> types = TYPE.matcher(code).results().map(t -> t.group(1)).collect(Collectors.toSet());
    for (Matcher t = TYPE.matcher(text); t.find(); ) if (!types.contains(t.group(1)) && !drops(talk, t.group(1))) return false;
    // 내보내던 것이나 아직 쓰는 것이 없으면 고친 것만 쓴 답이다.
    Set<String> made = declared(code);
    List<FrontCheck.Unit> fresh = new ArrayList<>(units(piece(name), code));
    for (FrontCheck.Unit u : fresh) made.add(u.name());
    for (FrontCheck.Unit u : units(name, text)) fresh.removeIf(f -> f.name().equals(u.name()));
    for (Matcher i = IMPORT.matcher(code); i.find(); ) made.addAll(read(i.group()).all);
    Set<String> used = ROOT.matcher(QUOTED.matcher(code).replaceAll(" ")).results().map(r -> r.group()).collect(Collectors.toSet());
    String last = null;
    for (FrontCheck.Unit u : units(name, text)) {
      if (u.block() >= 0) continue;
      if (!made.contains(u.name()) && !drops(talk, u.name()) && fresh.stream().noneMatch(f -> bare(body(code, f)).replace(f.name(), "").equals(bare(body(text, u)).replace(u.name(), ""))) && (exports(text, u.name()) || used.contains(u.name()))) return false;
      last = u.name();
    }
    String end = last;
    return end == null || units(piece(name), code).stream().anyMatch(u -> u.name().equals(end)) || AnswerWhole.sameHead(text, code) && drops(talk, missing(name, text, code));
  }

  private static final Pattern TYPE = Pattern.compile("(?m)^(?:export\\s+)?(?:declare\\s+)?(?:interface|type|(?:const\\s+)?enum|namespace)\\s+([A-Za-z_$][\\w$]*+)(?=\\s*[={<]|\\s+extends\\b)");
  private static final Pattern PAGE = Pattern.compile("(?i)\\.(?:vue|svelte|jspf?|html?)$");

  /** 원본의 함수 · 선언이 code 에 모두 있는가. */
  private static boolean all(String name, String text, String code) {
    Set<String> has = new LinkedHashSet<>();
    for (FrontCheck.Unit u : units(piece(name), code)) has.add(u.name());
    for (FrontCheck.Unit u : units(name, text)) if (!has.contains(u.name())) return false;
    return true;
  }

  /** code 에 쓴 함수 · 선언을 원본의 같은 것 자리에. 놓을 자리를 알 수 없는 것이 있으면 null. room 이면 이 파일의 것이 확실해, 옆에 쓴 것이 없는 새 함수 · import 도 넣는다. told 는 질문과 코드 위의 글, answer 는 답의 나머지. */
  private static @Nullable List<Change> members(String name, String text, String code, boolean room, String told, String answer) {
    List<Change> types = new ArrayList<>();
    String other = types(text, code, room, told, types);
    if (other != null) other = statements(name, text, other, room, told, types);
    if (other != null) other = listeners(text, other, types);
    if (other != null && room) other = bindings(name, text, other, told, types);
    if (other != null) other = opened(name, text, other, types);
    if (other != null) other = objects(name, text, other, told, answer, types);
    if (other != null && room) other = groups(name, text, other, told, types);
    if (other == null) return null;
    if (!types.isEmpty()) {
      List<Change> more = flat(other).isEmpty() ? List.of() : other.equals(code) ? null : members(name, text, other, room, told, answer);
      if (more == null) return null;
      types.addAll(more);
      types.removeIf(c -> c.was.equals(c.to));
      return types;
    }
    List<FrontCheck.Unit> now = new ArrayList<>(units(piece(name), code));
    for (FrontCheck.Unit u : FrontCheck.locals(piece(name), code)) if (u.sure()) now.add(u);
    now.sort(Comparator.comparingInt(FrontCheck.Unit::from).thenComparingInt(u -> -u.to()));
    List<FrontCheck.Unit> old = units(name, text);
    List<FrontCheck.Unit> every = new ArrayList<>(old);
    for (FrontCheck.Unit l : FrontCheck.locals(name, text)) if (old.stream().noneMatch(o -> o.name().equals(l.name()) && o.from() < l.to() && l.from() < o.to())) every.add(l);
    // 답에 쓴 차례. 값은 원본의 같은 것이고 새 것이면 null.
    Map<FrontCheck.Unit, FrontCheck.Unit> said = new LinkedHashMap<>();
    List<Change> grown = new ArrayList<>();
    StringBuilder rest = new StringBuilder();
    int from = 0;
    for (FrontCheck.Unit u : now) {
      // 앞의 것 안에 든 것이다.
      if (u.from() < from) continue;
      List<FrontCheck.Unit> found = same(old, every, now, u, text, code);
      if (found == null) return null;
      FrontCheck.Unit was = found.isEmpty() ? null : found.get(0);
      String body = body(code, u);
      boolean elided = DOTS.matcher(body).find() || (was == null ? AiEdits.elided(text, body) : AiEdits.omitted(body(text, was), body));
      // 클래스 · 컴포넌트를 줄여 썼으면 껍데기는 두고 안에 쓴 것만 본다.
      if (was != null && wraps(old, now, was, u, elided, text, body)) {
        // 주석을 달라고 했으면 껍데기 위의 새 주석도 넣는다.
        String note = note(code.substring(u.from(), u.to()));
        if (NOTED.matcher(told).find() && !AiEdits.elided(text, note) && !note.isBlank() && !text.contains(note.strip())) {
          String head = body(text, was).stripLeading().lines().findFirst().orElse("");
          if (!note(text.substring(was.from(), was.to())).isEmpty() || !AiEdits.indentAt(code, u.from()).isEmpty()) return null;
          grown.add(new Change(head, note.stripTrailing() + "\n" + head));
        }
        continue;
      }
      if (elided || was != null && function(u) && instead(told, u.name(), body(text, was), body)) return null;
      rest.append(code, from, u.from()).append("\n\0\n");
      from = u.to();
      // 똑같은 것이 여러 곳에 있거나 다른 함수 안에 있으면 고칠 것이 없다.
      if (found.size() > 1 || was != null && !was.sure()) continue;
      if (was != null && !function(u) && !function(was)) {
        // 객체에 추가한다고 하고 새 필드만 쓴 것은 끝에 더한다. 새 필드로 바꾼 것보다 더 많이 빠졌으면 지운 것인지 모른다.
        String had = body(text, was);
        int a = literal(had);
        int b = literal(body);
        Set<String> keys = a < 0 || b < 0 ? Set.of() : entries(had.substring(a, close(had, a))).keySet();
        Set<String> is = keys.isEmpty() ? keys : entries(body.substring(b, close(body, b))).keySet();
        boolean adds = Collections.disjoint(keys, is) && instead(told, u.name(), had, body);
        if (adds && !keys.isEmpty() || keys.stream().filter(k -> !is.contains(k) && !drops(told, k)).count() > is.stream().filter(k -> !keys.contains(k)).count()) {
          int end = close(had, a);
          String more = adds ? merged(had.substring(0, end), a, body.substring(b + 1, Math.max(b + 1, close(body, b) - 1))) : null;
          if (more == null) return null;
          grown.add(new Change(had, more + had.substring(end)));
          continue;
        }
      }
      if (was != null && (said.containsValue(was) || !alike(code, u, text, was) || shape(text, was) == Shape.DECLARED && early(name, text, code, u, was))) return null;
      said.put(u, was);
    }
    rest.append(code.substring(from));
    // 함수 · 선언이 아닌 줄은 원본에 이어서 그대로 있어야 한다. methods: { 처럼 감싸는 줄은 있기만 하면 된다.
    String all = flat(text);
    String lines = IMPORT.matcher(rest).replaceAll("").lines().map(l -> AiEdits.elided(text, l) ? "\0" : l).collect(Collectors.joining("\n"));
    for (String part : lines.split("\0")) {
      if (all.contains(flat(part))) continue;
      for (String line : without(NOTES, part).split("\n")) if (!flat(line).isEmpty() && !(AROUND.matcher(line).matches() && all.contains(flat(line)))) return null;
    }

    // 원본에 없는 것은 같은 블록에 쓴 앞의 것 뒤에, 맨 앞이면 다음 것 앞에 넣는다.
    Map<FrontCheck.Unit, List<FrontCheck.Unit>> ahead = new HashMap<>();
    Map<FrontCheck.Unit, List<FrontCheck.Unit>> behind = new HashMap<>();
    Map<FrontCheck.Unit, FrontCheck.Unit> to = new TreeMap<>(Comparator.comparingInt(FrontCheck.Unit::from).thenComparingInt(FrontCheck.Unit::to));
    Map<Integer, FrontCheck.Unit> last = new HashMap<>();
    Map<Integer, FrontCheck.Unit> next = new HashMap<>();
    for (Map.Entry<FrontCheck.Unit, FrontCheck.Unit> e : said.entrySet()) if (e.getValue() != null) next.putIfAbsent(e.getKey().block(), e.getValue());
    boolean options = old.stream().anyMatch(o -> SECTIONS.contains(o.key()) || PAGE.matcher(name).find() && o.key().equals(FrontCheck.OPTIONS));
    boolean hooks = !PAGE.matcher(name).find() && !components(text, old).isEmpty();
    String into = into(told);
    Map<Integer, Set<String>> scopes = null;
    // computed 가 없는 화면에 새로 만들 것.
    List<FrontCheck.Unit> getters = new ArrayList<>();
    for (Map.Entry<FrontCheck.Unit, FrontCheck.Unit> e : said.entrySet()) {
      FrontCheck.Unit u = e.getKey();
      if (e.getValue() != null) {
        last.put(u.block(), e.getValue());
        to.put(e.getValue(), u);
        continue;
      }
      FrontCheck.Unit named = renamed(text, code, u, old, said, told);
      if (named != null) {
        // 이름을 바꾼다고 했으면 옛 함수 자리에 넣고, 부르는 곳만 바꿨으면 옛 함수를 지울지 모른다.
        if (!RENAME.matcher(told).find()) return null;
        last.put(u.block(), named);
        to.put(named, u);
        continue;
      }
      FrontCheck.Unit near = last.getOrDefault(u.block(), next.get(u.block()));
      String key = u.key();
      if (options && fits(code, u, FrontCheck.Place.OBJECT) && (u.block() < 0 || key.equals(FrontCheck.OPTIONS))) {
        // methods 를 빠뜨리고 쓴 답이다. created 같은 것만 어디에 넣을지 안다.
        Matcher noted = SECTION_NOTE.matcher(note(code.substring(u.from(), u.to())));
        boolean getter = GETTER.matcher(body(code, u)).matches();
        if (HOOKS.contains(u.name())) key = FrontCheck.OPTIONS;
        else if (key.isEmpty() && noted.find()) key = noted.group(1);
        else if (key.isEmpty() && !into.isEmpty()) key = into;
        else if (key.isEmpty() && getter && (valued(u.name(), code) || valued(u.name(), text) || valued(u.name(), answer) || word(told, COMPUTED) && !word(told, METHODS))) key = COMPUTED;
        else if (near == null || !key.isEmpty() || !near.key().equals(METHODS)) {
          if (!room || !key.isEmpty() || getter || Pattern.compile("(?m)^[ \\t]*['\"]?" + Pattern.quote(u.name()) + "['\"]?\\s*:|(?<![(,]\\s?)\\bthis\\." + Pattern.quote(u.name()) + "(?![\\w$(])").matcher(text).find()) return null;
          key = METHODS;
        }
        if (getter && u.key().isEmpty() && key.equals(COMPUTED) && methods(text) != null && !COMPUTED_HEAD.matcher(text).find()) {
          getters.add(u);
          continue;
        }
      }
      // 파일 맨 위에서는 훅을 쓸 수 없고, 다른 컴포넌트가 만든 이름도 보이지 않는다.
      boolean inside = near != null && key.isEmpty() && shape(code, u) == Shape.DECLARED;
      if (inside && scopes == null) scopes = scopes(name, text, old, every);
      inside = inside && (hooks && near.block() < 0 && HOOK.matcher(u.head()).matches() || hidden(name, body(code, u), near, scopes));
      if (inside && near.block() >= 0) return null;
      boolean beside = near != null && !inside && (key.isEmpty() || key.equals(near.key()));
      if (!beside) near = (room || inside) && key.isEmpty() ? home(name, text, code, u, old, every) : end(old, key);
      if (near == null || !fits(code, u, near.place()) || twice(text, near, u.name())) return null;
      // 값과, 고친 함수가 부르는 const 함수는 먼저 실행되는 문장보다 위에 있어야 한다.
      if (beside && shape(code, u) == Shape.DECLARED && !HOISTED.matcher(body(code, u)).matches() && (!function(u) || said.entrySet().stream().anyMatch(o -> o.getValue() != null && word(body(code, o.getKey()), u.name())))) {
        FrontCheck.Unit value = value(text, code, u, near, every, false);
        beside = value == near;
        near = value;
      }
      (!beside || last.containsKey(u.block()) ? behind : ahead).computeIfAbsent(near, x -> new ArrayList<>()).add(u);
      to.putIfAbsent(near, null);
    }
    if (to.isEmpty() && getters.isEmpty() && grown.isEmpty()) return room && IMPORT.matcher(code).find() ? imports(text, code) : null;
    List<Change> out = new ArrayList<>(grown);
    for (Map.Entry<FrontCheck.Unit, FrontCheck.Unit> e : to.entrySet()) {
      FrontCheck.Unit was = e.getKey();
      int line = text.indexOf('\n', was.to());
      String tail = text.substring(was.to(), line < 0 ? text.length() : line);
      String before = text.substring(was.from(), was.to());
      String indent = AiEdits.indentAt(text, was.from());
      String self = before;
      if (e.getValue() != null) {
        // 끝 세미콜론은 원본에 있던 대로 둔다.
        self = headed(text, before, moved(text, code, e.getValue(), indent).replaceFirst(";\\z", "") + (before.endsWith(";") ? ";" : ""));
        self = noted(note(before), note(self)) + self.substring(note(self).length());
      }
      // rows: { default() { … } } 처럼 줄 가운데에서 시작하면 그 줄의 앞까지 넣는다.
      String start = text.substring(text.lastIndexOf('\n', was.from() - 1) + 1, was.from());
      if (!start.isEmpty()) {
        if (ahead.containsKey(was)) return null;
        if (e.getValue() != null) self = self.substring(indent.length());
      }
      boolean object = was.place() == FrontCheck.Place.OBJECT;
      StringBuilder b = new StringBuilder();
      for (FrontCheck.Unit u : ahead.getOrDefault(was, List.of())) b.append(moved(text, code, u, indent)).append(object ? ",\n\n" : "\n\n");
      List<FrontCheck.Unit> after = behind.getOrDefault(was, List.of());
      if (!after.isEmpty() && !TAIL.matcher(tail).matches()) return null;
      // 객체의 마지막 메서드에는 쉼표가 없다.
      boolean comma = tail.startsWith(",");
      b.append(self).append(!after.isEmpty() && object && !comma ? "," : "").append(tail);
      for (int k = 0; k < after.size(); k++) b.append("\n\n").append(moved(text, code, after.get(k), indent)).append(object && (comma || k < after.size() - 1) ? "," : "");
      out.add(new Change(start + before + tail, start + b));
    }
    if (!getters.isEmpty()) {
      String line = methods(text);
      String indent = AiEdits.indentAt(line, 0);
      out.add(new Change(line, indent + COMPUTED + ": {\n" + getters.stream().map(u -> moved(text, code, u, indent + indent)).collect(Collectors.joining(",\n\n")) + "\n" + indent + "},\n" + line));
    }
    out.removeIf(c -> c.was.equals(c.to));
    List<Change> imports = imports(text, code);
    if (imports == null) return null;
    // 첫 import 는 맨 위 선언의 원래 줄로 자리를 찾는다.
    out.addAll(0, imports);
    return out;
  }

  private static final String TYPE_HEAD = "^(?:export\\s+)?(?:declare\\s+)?(?:interface|type|(?:const\\s+)?enum)\\s+";
  /** 들여 썼거나 비었거나 주석인 줄들. */
  private static final String INSIDE = "(?:(?:[ \\t/*][^\\n]*+)?+\\n)*+";
  /** 첫 칸에서 시작해 첫 칸의 } 로 끝나는 타입. */
  private static final Pattern TYPE_BLOCK = Pattern.compile("(?m)" + TYPE_HEAD + "([A-Za-z_$][\\w$]*+)[^\\n;]*\\{[ \\t]*\\n(" + INSIDE + ")};?");
  private static final Pattern MEMBER = Pattern.compile("(?m)^[ \\t]*(?:readonly\\s+)?['\"]?([\\w$]++)");

  /** code 의 타입 가운데 text 와 다른 것을 out 에 더하고 나머지 코드를 준다. 줄여 썼거나 있던 필드가 빠졌거나 놓을 자리를 모르면 null. */
  private static @Nullable String types(String text, String code, boolean room, String told, List<Change> out) {
    Map<String, String> had = new LinkedHashMap<>();
    for (Matcher t = TYPE_BLOCK.matcher(text); t.find(); ) had.put(t.group(1), t.group());
    StringBuilder rest = new StringBuilder();
    int from = 0;
    for (Matcher t = TYPE_BLOCK.matcher(code); t.find(); ) {
      String was = had.get(t.group(1));
      if (was != null && has(was, t.group())) continue;
      String near = was != null ? was : had.isEmpty() ? null : List.copyOf(had.values()).get(had.size() - 1);
      if (near == null || was == null && (!room || AiEdits.elided(text, t.group()))) return null;
      if (was != null && (AiEdits.omitted(was, t.group()) || ELLIPSIS.matcher(t.group(2)).find() && !ELLIPSIS.matcher(was).find())) {
        // 줄였다는 주석과 새 필드만 적었으면 끝에 더한다.
        String more = added(was, t.group(2));
        Set<String> old = MEMBER.matcher(was.substring(was.indexOf('\n'))).results().map(f -> f.group(1)).collect(Collectors.toSet());
        String to = more.isBlank() ? was : AiEdits.elided(was, more) || MEMBER.matcher(more).results().anyMatch(f -> old.contains(f.group(1))) ? null : append(was, was.indexOf('{'), more, was.matches("(?s)[^{]*\\benum\\b.*"));
        if (to == null) return null;
        out.add(new Change(was, to));
        had.put(t.group(1), to);
        rest.append(code, from, t.start());
        from = t.end();
        continue;
      }
      Set<String> now = MEMBER.matcher(without(NOTES, t.group(2))).results().map(f -> f.group(1)).collect(Collectors.toSet());
      if (was != null && MEMBER.matcher(without(NOTES, was.substring(was.indexOf('\n')))).results().anyMatch(f -> !now.contains(f.group(1)) && !drops(told, f.group(1)) && !(RENAMED.matcher(told).find() && word(told, f.group(1))))) return null;
      String to = was != null ? headed(text, was, t.group()) : t.group();
      out.add(new Change(near, was != null ? to : near + "\n\n" + to));
      had.put(t.group(1), to);
      rest.append(code, from, t.start());
      from = t.end();
    }
    String left = rest.append(code.substring(from)).toString();
    Map<String, String> lines = new LinkedHashMap<>();
    for (Matcher t = ALIAS.matcher(text); t.find(); ) lines.put(t.group(1), t.group());
    for (Matcher t = ALIAS.matcher(left); t.find(); ) {
      String was = lines.get(t.group(1));
      if (close("(" + t.group() + ")", 0) != t.group().length() + 2 || was != null && has(was, t.group())) continue;
      if (was == null && (!room || had.containsKey(t.group(1)))) return null;
      List<String> above = new ArrayList<>(had.values());
      if (above.isEmpty()) above.addAll(lines.values());
      if (above.isEmpty()) for (Matcher i = IMPORT.matcher(text); i.find(); ) above.add(i.group());
      if (was == null && above.isEmpty()) return null;
      String near = was != null ? was : above.get(above.size() - 1);
      String to = was != null ? headed(text, was, t.group()) : t.group();
      out.add(new Change(near, was != null ? to : near + "\n\n" + to));
      (was != null || had.isEmpty() ? lines : had).put(t.group(1), to);
      left = left.replace(t.group(), "");
      t = ALIAS.matcher(left);
    }
    return left;
  }

  /** 한 줄이나 | 로 이어 쓴 타입. */
  private static final Pattern ALIAS = Pattern.compile("(?m)^(?:export\\s+)?(?:declare\\s+)?type\\s+([A-Za-z_$][\\w$]*+)(?:<[^\\n=]*>)?[ \\t]*=(?![ \\t]*\\{[ \\t]*$)[^\\n]*+(?:\\n[ \\t]+[|&][^\\n]*+)*+");

  /** 객체 안(body)에서, 있던 것(was)을 줄였다는 줄을 뺀 글. 필드 안에서 줄인 것은 둔다. */
  private static String added(String was, String body) {
    int level = body.lines().filter(l -> !l.isBlank()).mapToInt(l -> AiEdits.indentAt(l, 0).length()).min().orElse(0);
    return body.lines().filter(l -> AiEdits.indentAt(l, 0).length() > level || !ELLIPSIS.matcher(l).matches() && (!NOTE_LINE.matcher(l).matches() || !AiEdits.elided(was, l))).collect(Collectors.joining("\n")).stripTrailing();
  }

  /** 「…」 이나 「// 기존 데이터」 만 적은 줄. */
  private static final Pattern ELLIPSIS = Pattern.compile("(?m)^[ \\t]*+(?:(?:\\.{3}|…)[,;]?|(?://|/\\*)[ \\t]*(?:기존|나머지|이전)[^\\n]*+)[ \\t]*+$");
  private static final String INDENT = "  ";

  /** was 의 open 자리에서 시작해 끝에서 닫히는 객체에서 more 에 다시 쓴 것은 바꾸고 새것은 끝에 더한 글. 다시 쓴 객체에 빠진 것이 있거나 괄호의 짝이 맞지 않으면 null. */
  private static @Nullable String merged(String was, int open, String more) {
    if (more.isBlank()) return was;
    if (!AnswerLoss.paired(more)) return null;
    Map<String, int[]> old = entries(was.substring(open));
    String fresh = "{" + more + "}";
    Map<String, int[]> now = entries(fresh);
    String out = was;
    // 필드 안에서 줄인 것은 무엇을 줄였는지 모른다.
    if (now.values().stream().map(o -> fresh.substring(o[0], o[1])).anyMatch(b -> AiEdits.elided(was, b) || ELLIPSIS.matcher(b).find() && !ELLIPSIS.matcher(was).find())) return null;
    for (String key : List.copyOf(old.keySet()).reversed()) {
      if (!now.containsKey(key)) continue;
      String a = was.substring(open + old.get(key)[0], open + old.get(key)[1]);
      String b = fresh.substring(now.get(key)[0], now.get(key)[1]);
      Matcher value = OBJECT_VALUE.matcher(a);
      Matcher other = OBJECT_VALUE.matcher(b);
      if (AiEdits.omitted(a, b) || !AnswerLoss.paired(a) || !AnswerLoss.paired(b) || value.lookingAt() && !(other.lookingAt() && entries(b.substring(other.end() - 1)).keySet().containsAll(entries(a.substring(value.end() - 1)).keySet()))) return null;
      out = out.substring(0, open + old.get(key)[0]) + AiEdits.indented(b, AiEdits.indentAt(fresh, now.get(key)[0]), AiEdits.indentAt(was, open + old.get(key)[0])) + out.substring(open + old.get(key)[1]);
    }
    if (Collections.disjoint(old.keySet(), now.keySet())) return append(was, open, more, true);
    if (!notes(more).stream().allMatch(was::contains)) return null;
    String rest = now.keySet().stream().filter(k -> !old.containsKey(k)).map(k -> AiEdits.indentAt(fresh, now.get(k)[0]) + fresh.substring(now.get(k)[0], now.get(k)[1])).collect(Collectors.joining(",\n"));
    return rest.isEmpty() ? out : append(out, open, rest, true);
  }

  /** 선언의 값으로 바로 쓴 객체가 시작하는 곳. reactive · ref 로 감싼 것도 본다. 없으면 -1. */
  private static int literal(String body) {
    Matcher m = LITERAL_VALUE.matcher(body);
    return m.lookingAt() ? m.end() - 1 : -1;
  }
  private static final Pattern LITERAL_VALUE = Pattern.compile("\\s*+(?:export\\s++)?(?:const|let|var)\\s++[\\w$]++[^=\\n]*+=\\s*+(?:(?:shallowR|r)(?:ef|eactive)(?:<[^\\n(]*+>)?\\()?\\{");

  /** 객체를 담은 필드의 시작. */
  private static final Pattern OBJECT_VALUE = Pattern.compile("[^:{(]*+:\\s*+\\{");

  /** was 의 open 자리에서 시작해 끝에서 닫히는 객체의 끝에 more 를 더한 글. comma 면 쉼표로 잇는다. 어디에 쉼표를 붙일지 모르면 null. */
  private static @Nullable String append(String was, int open, String more, boolean comma) {
    if (was.lastIndexOf('}') <= open) return null;
    String head = was.substring(0, was.lastIndexOf('}')).stripTrailing();
    int last = head.lastIndexOf('\n') + 1;
    // 줄 끝 주석 앞에 쉼표를 붙인다. 'http://…' 은 주석이 아니다.
    if (comma && head.indexOf("//", last) >= 0 && !head.startsWith(":", head.indexOf("//", last) - 1)) {
      Matcher note = TAIL_NOTE.matcher(head);
      if (!note.find(last) || head.substring(last, note.start()).isBlank()) return null;
      String code = head.substring(0, note.start()).stripTrailing();
      head = code + (code.endsWith(",") || code.endsWith("{") ? "" : ",") + head.substring(code.length());
      comma = false;
    }
    int line = was.indexOf('\n', open);
    String base = AiEdits.indentAt(was, was.lastIndexOf('\n', open) + 1);
    String indent = line < 0 || was.lastIndexOf('}') < line ? base + INDENT : AiEdits.indentAt(was, line + 1);
    String fresh = more.replaceFirst("\\A(?:[ \\t]*\\n)+", "");
    return head + (!comma || head.endsWith(",") || head.endsWith("{") ? "" : ",") + "\n" + indent + AiEdits.indented(fresh.strip().replaceFirst(comma ? ",\\z" : "\\z", ""), AiEdits.indentAt(fresh, 0), indent) + "\n" + base + was.substring(was.lastIndexOf('}'));
  }

  /** text 의 open 자리에서 연 괄호가 닫힌 바로 뒤. 문자열 · 주석 안의 괄호는 세지 않는다. 닫히지 않으면 text 의 끝. */
  private static int close(String text, int open) {
    int depth = 0;
    for (int k = open; k < text.length(); k++) {
      char c = text.charAt(k);
      if ("([{".indexOf(c) >= 0) depth++;
      else if (")]}".indexOf(c) >= 0 && --depth == 0) return k + 1;
      else if (c == '/' && text.startsWith("/*", k)) k = Math.max(k, text.indexOf("*/", k + 2) + 1);
      else if (c == '/' && text.startsWith("//", k) && text.charAt(k - 1) != ':') k = Math.max(k, text.indexOf('\n', k) - 1);
      else if ("'\"`".indexOf(c) >= 0) {
        int end = k + 1;
        while (end < text.length() && text.charAt(end) != c && (c == '`' || text.charAt(end) != '\n')) end += text.charAt(end) == '\\' ? 2 : 1;
        // 화면 글의 don't 는 문자열이 아니다.
        if (end < text.length() && text.charAt(end) == c) k = end;
      }
    }
    return text.length();
  }

  /** 함수 · 선언이 아니면서 화면에 하나씩 있는 문장의 시작: onMounted · watch · useEffect · ready 와 컴포넌트의 return. */
  private static final Pattern CALL = Pattern.compile("(?m)^([ \\t]*+)(?:(watch|watchEffect|on(?:Before)?(?:Mount|Unmount|Update)(?:e?d)?|on(?:Dea|A)ctivated|useEffect|useLayoutEffect|return)|(?:\\$|jQuery)(?:\\(document\\)\\.ready|(?=\\((?:function|\\(\\)))))[ \\t]*+(?:\\(|(?<=return[ \\t]{1,4})(<)[^\\n]*>;?$)");
  private static final String READY = "$";
  private static final String WATCH = "watch";
  private static final String RETURN = "return";

  /** 태그 하나로 시작해 그 태그로 끝나는 글. */
  private static final Pattern ROOT_TAG = Pattern.compile("(?s)(?:[ \\t\\r]*+\\n)*+([ \\t]*+)<([A-Za-z][\\w.]*+)\\b.*</\\2>\\s*");

  /** 문장 하나의 줄 앞부터 끝까지. */
  private record Call(String kind, String text) {}

  /** text 의 indent 칸(null 이면 종류마다 가장 바깥 칸)에서 시작하는 문장들. */
  private static List<Call> calls(String text, @Nullable String indent) {
    Map<String, Integer> least = new HashMap<>();
    if (indent == null) for (Matcher m = CALL.matcher(text); m.find(); ) least.merge(m.group(2) == null ? READY : m.group(2), m.group(1).length(), Math::min);
    List<Call> out = new ArrayList<>();
    int from = 0;
    for (Matcher m = CALL.matcher(text); from <= text.length() && m.find(from); ) {
      from = m.end();
      String kind = m.group(2) == null ? READY : m.group(2);
      if (indent == null ? m.group(1).length() > least.get(kind) : !m.group(1).equals(indent)) continue;
      int end = m.group(3) != null ? m.end() : close(text, m.end() - 1);
      if (m.group(3) == null && text.charAt(end - 1) != ')') break;
      if (end < text.length() && text.charAt(end) == ';') end++;
      from = end;
      if (text.startsWith("\n", end) || end == text.length()) out.add(new Call(kind, text.substring(m.start(), end)));
    }
    return out;
  }

  /** code 의 문장 가운데 원본에 같은 것이 하나 있는 것을 바꾸게 out 에 더하고 나머지 코드를 준다. */
  private static String statements(String name, String text, String said, boolean room, String told, List<Change> out) {
    // 컴포넌트가 그리는 태그만 다시 쓴 것은 return 을 쓴 것이다.
    Matcher root = ROOT_TAG.matcher(said);
    boolean bare = root.matches() && piece(name).endsWith("x") && calls(text, null).stream().anyMatch(c -> c.text.strip().replaceFirst("\\Areturn[ \\t]*\\(?\\s*", "").startsWith("<" + root.group(2)) && rooted(c.text, said));
    String code = bare ? RETURN + " (\n" + AiEdits.indented(said.strip(), root.group(1), INDENT).replaceFirst("\\A", INDENT) + "\n)" : said;
    if (!CALL.matcher(code).find()) return code;
    String rest = code;
    Set<Call> used = new HashSet<>();
    // 줄여 쓴 컴포넌트면 그 안의 문장이다.
    String first = IMPORT.matcher(without(NOTES, code)).replaceAll("").stripLeading().lines().findFirst().orElse("");
    int open = code.indexOf(first) + first.length() - 1;
    boolean part = first.endsWith("{") && code.startsWith("\n", open + 1) && code.substring(open + 2, Math.max(open + 2, close(code, open) - 1)).lines().anyMatch(l -> AiEdits.indentAt(l, 0).equals(AiEdits.indentAt(code, open + 2)) && (ELLIPSIS.matcher(l).matches() || NOTE_LINE.matcher(l).matches() && AiEdits.elided(text, l)));
    int in = part ? open + 2 : 0;
    while (code.startsWith("\n", in)) in++;
    List<Call> had = calls(text, null);
    for (Call now : calls(code, AiEdits.indentAt(code, in))) {
      if (now.kind.equals(RETURN) && PAGE.matcher(name).find()) continue;
      List<Call> same = had.stream().filter(c -> c.kind.equals(now.kind)).toList();
      List<Call> watched = same.stream().filter(c -> c.kind.equals(WATCH) && trigger(c).equals(trigger(now))).toList();
      List<Call> last = same;
      same = !watched.isEmpty() ? watched : same.stream().filter(c -> stays(c, now, adds(told, now.kind))).toList();
      String more = same.isEmpty() && room && !AiEdits.elided(text, now.text) ? more(name, text, now, last, told) : null;
      if (more != null) {
        out.add(new Change(more, now.kind.equals(READY) ? more + "\n\n" + indented(now, more) : indented(now, more) + "\n\n" + more));
        rest = drop(rest, now.text, text);
      }
      if (same.size() != 1 || AiEdits.omitted(same.get(0).text, now.text)) continue;
      Call was = same.get(0);
      if (!used.add(was)) return code;
      String indent = AiEdits.indentAt(was.text, 0);
      String to = indented(now, was.text).replaceFirst(";\\z", "") + (was.text.endsWith(";") ? ";" : "");
      rest = drop(rest, now.text, text);
      // 이름으로 넘기거나 의존성 배열에 적은 새 함수는 이 문장보다 먼저 만들어야 한다.
      for (FrontCheck.Unit u : units(piece(name), rest)) {
        if (u.block() >= 0 || shape(rest, u) != Shape.DECLARED || HOISTED.matcher(body(rest, u)).matches() || word(text, u.name()) || !Pattern.compile((RUNS.matcher(body(rest, u)).find() ? "[(,\\[]" : "[(,]") + "\\s*" + Pattern.quote(u.name()) + "\\s*[,)\\]]").matcher(now.text).find()) continue;
        to = moved(text, rest, u, indent) + "\n\n" + to;
        rest = rest.substring(0, u.from()) + rest.substring(u.to());
        break;
      }
      if (!was.text.equals(to)) out.add(lowered(name, text, was, now, to));
    }
    if (bare && used.isEmpty()) return said;
    return part && !used.isEmpty() && flat(IMPORT.matcher(rest).replaceAll("")).replaceAll("\\.{3}|…", "").equals(flat(first) + "}") ? imports(rest) : rest;
  }

  /** 문장 was 를 to 로 바꾸는 것. now 가 바로 쓰는 값을 원본의 더 아래에서 만들면, 위에 붙은 주석과 같이 그 선언 뒤로 옮긴다. */
  private static Change lowered(String name, String text, Call was, Call now, String to) {
    Set<String> names = instant(now);
    names.removeAll(instant(was));
    int from = text.indexOf(was.text);
    int end = from + was.text.length();
    int last = -1;
    if (!names.isEmpty()) for (FrontCheck.Unit u : Stream.concat(units(name, text).stream(), FrontCheck.locals(name, text).stream()).toList()) {
      if (u.from() < end || u.to() <= last || !names.contains(u.name()) || shape(text, u) != Shape.DECLARED || HOISTED.matcher(body(text, u)).matches()) continue;
      int level = AiEdits.indentAt(was.text, 0).length();
      if (AiEdits.indentAt(text, u.to() - body(text, u).length()).length() == level && text.substring(end, u.from()).lines().allMatch(l -> l.isBlank() || AiEdits.indentAt(l, 0).length() >= level)) last = u.to();
    }
    if (last < 0) return new Change(was.text, to);
    while (from > 0) {
      int above = text.lastIndexOf('\n', from - 2) + 1;
      if (!text.substring(above, from).strip().startsWith("//")) break;
      from = above;
    }
    int line = text.indexOf('\n', last) < 0 ? text.length() : text.indexOf('\n', last);
    return new Change(text.substring(from, line), text.substring(end, line).replaceFirst("\\A(?:[ \\t]*\\n)+", "") + "\n\n" + text.substring(from, end - was.text.length()) + to);
  }

  /** 문장을 만들 때 바로 읽는 이름들: 넘긴 값과 의존성 배열, watch 가 보는 것. 넘긴 함수 안의 것은 나중에 읽는다. */
  private static Set<String> instant(Call call) {
    Set<String> out = new HashSet<>();
    if (call.kind.equals(RETURN)) return out;
    List<String> all = arguments(call);
    for (int k = 0; k < all.size(); k++) if (k == 0 && call.kind.startsWith(WATCH) || !CALLBACK.matcher(all.get(k)).lookingAt()) words(all.get(k), out);
    return out;
  }

  /** a.b('…', function () { 처럼 문장을 여는 줄. */
  private static final Pattern LISTENER = Pattern.compile("(?m)^([ \\t]*+)[\\w$][\\w$.]*+(?:\\([^\\n]*?\\))?(?:(?<=\\))\\.[\\w$]++|(?<=\\.[\\w$]{1,40}))\\([^\\n]*(?<=[{(\\[])[ \\t]*$");

  /** code 의 가장 바깥 칸에 쓴 문장 가운데, 여는 줄이 원본에 하나뿐이고 안에 쓴 것이 절반은 남은 것을 바꾸게 out 에 더하고 나머지 코드를 준다. */
  private static String listeners(String text, String code, List<Change> out) {
    String level = code.lines().filter(l -> !l.isBlank()).map(l -> AiEdits.indentAt(l, 0)).min(Comparator.comparingInt(String::length)).orElse("");
    List<String> lines = text.lines().map(String::strip).toList();
    String rest = code;
    int from = 0;
    for (Matcher m = LISTENER.matcher(code); from < code.length() && m.find(from); ) {
      from = m.end();
      String head = m.group().strip();
      int end = shut(code, m.start(), m.end());
      if (!m.group(1).equals(level) || end < 0 || CALL.matcher(head).find() || Collections.frequency(lines, head) != 1) continue;
      from = end;
      int start = text.lastIndexOf('\n', AiLinks.offset(text, lines.indexOf(head) + 1)) + 1;
      int stop = shut(text, start, text.indexOf(head, start) + head.length());
      if (stop < 0) continue;
      String was = text.substring(start, stop);
      String now = code.substring(m.start(), end);
      String indent = AiEdits.indentAt(was, 0);
      Set<String> had = tokens(was.substring(was.indexOf(head) + head.length()));
      Set<String> left = new HashSet<>(had);
      left.retainAll(tokens(now.substring(now.indexOf(head) + head.length())));
      if (left.size() * 2 < had.size() || !kept(was, now) || AiEdits.omitted(was, now) || ELLIPSIS.matcher(now).find() || DOTS.matcher(now).find()) continue;
      String tail = text.substring(stop, text.indexOf('\n', stop) < 0 ? text.length() : text.indexOf('\n', stop));
      out.add(new Change(was + tail, indent + AiEdits.indented(now.strip(), level, indent) + tail));
      rest = drop(rest, code.substring(m.start(), code.indexOf('\n', end) < 0 ? code.length() : code.indexOf('\n', end)), text);
    }
    return rest;
  }

  /** code 에서 넣은 문장 done 을 뺀 글. 바로 위의 주석이 원본(text)에 있는 것이면 같이 뺀다. */
  private static String drop(String code, String done, String text) {
    int at = code.indexOf(done);
    if (at < 0) return code;
    int from = code.lastIndexOf('\n', at) + 1;
    for (int end = from; end > 0; end = from) {
      int above = code.lastIndexOf('\n', end - 2) + 1;
      String line = code.substring(above, end).strip();
      if (line.endsWith("*/")) above = code.lastIndexOf('\n', code.lastIndexOf("/*", end)) + 1;
      if (!line.startsWith("//") && !(line.endsWith("*/") && code.startsWith("/*", above + AiEdits.indentAt(code, above).length()))) break;
      from = above;
    }
    String note = code.substring(from, code.lastIndexOf('\n', at) + 1);
    if (!note.isBlank() && !lines(text).containsAll(lines(note))) return code.replace(done, "");
    // 문장이 있던 자리의 빈 줄이 앞뒤로 겹치지 않게 한다.
    String left = code.substring(at).replace(done, "").replaceFirst("\\A(?:[ \\t]*+\\n)++", "");
    return left.isBlank() ? code.substring(0, from).stripTrailing() + "\n" : code.substring(0, from) + left;
  }

  /** 고른 것(1)에 이벤트(2 나 4)를 거는 문장의 시작. 3 은 안에서 다시 고르는 것. */
  private static final Pattern BINDS = Pattern.compile("(?m)^[ \\t]*+(?:\\$|jQuery)\\(([^()\\n]+)\\)\\.(?:on\\([ \\t]*['\"]([^'\"\\n]+)['\"](?:[ \\t]*,[ \\t]*(['\"][^'\"\\n]+['\"]))?|(click|change|submit|keypress|keydown|keyup|blur|focus|input)\\()");
  private static String bound(MatchResult m) { return tight((m.group(1) + " " + (m.group(3) == null ? "" : m.group(3))).replace('"', '\'')) + " " + (m.group(2) == null ? m.group(4) : m.group(2)); }

  /** code 의 가장 바깥 칸에서 이벤트를 거는 문장을, 원본에 하나뿐인 ready 의 끝에 더하게 out 에 넣고 나머지 코드를 준다. 이미 건 이벤트이거나, 글이 ready 가 아니라 다른 함수를 말했으면 그대로 준다. */
  private static String bindings(String name, String text, String code, String told, List<Change> out) {
    List<Call> ready = calls(text, null).stream().filter(c -> c.kind.equals(READY)).toList();
    if (ready.size() != 1 || !BINDS.matcher(code).find() || !adds(told, READY) && units(name, text).stream().anyMatch(u -> function(u) && word(told, u.name()) && !word(code, u.name()))) return code;
    String was = ready.get(0).text;
    int last = was.lastIndexOf('\n') + 1;
    if (last == 0 || !was.substring(last).strip().startsWith("}")) return code;
    String level = code.lines().filter(l -> l.matches(".*\\w.*")).map(l -> AiEdits.indentAt(l, 0)).min(Comparator.comparingInt(String::length)).orElse("");
    String indent = was.lines().skip(1).filter(l -> !l.isBlank()).map(l -> AiEdits.indentAt(l, 0)).findFirst().orElse("");
    Set<String> bound = BINDS.matcher(text).results().map(AnswerFront::bound).collect(Collectors.toSet());
    StringBuilder more = new StringBuilder();
    String rest = code;
    for (Matcher m = BINDS.matcher(code); m.find(); ) {
      if (!AiEdits.indentAt(code, m.start()).equals(level)) continue;
      int end = close(code, code.indexOf('(', code.indexOf(").", m.end(1)) + 1));
      int line = code.indexOf('\n', end) < 0 ? code.length() : code.indexOf('\n', end);
      String one = code.substring(m.start(), line);
      if (!code.substring(end - 1, line).strip().matches("\\);?") || AiEdits.elided(text, one) || ELLIPSIS.matcher(one).find() || DOTS.matcher(one).find()) return code;
      rest = drop(rest, one, text);
      if (has(text, one)) continue;
      if (!bound.add(bound(m.toMatchResult()))) return code;
      more.append('\n').append(indent).append(AiEdits.indented(one.strip(), level, indent)).append('\n');
    }
    if (more.isEmpty()) return code;
    out.add(new Change(was, was.substring(0, last) + more + was.substring(last)));
    return rest;
  }

  /** 여는 줄 [start, end) 에서 연 괄호가 닫힌 바로 뒤. 그 줄이나 그 뒤가 줄 끝이 아니면 -1. */
  private static int shut(String text, int start, int end) {
    for (int k = text.indexOf('(', start); k >= 0 && k < end; k = text.indexOf('(', k + 1)) {
      int to = close(text, k);
      if (to <= end) {
        k = to - 1;
        continue;
      }
      return text.charAt(to - 1) == ')' && text.substring(to, text.indexOf('\n', to) < 0 ? text.length() : text.indexOf('\n', to)).strip().matches("[;,]?") ? to : -1;
    }
    return -1;
  }

  /** css` · styled.div` · = ` 로 열고 그 줄을 끝냈는데 뒤에 닫는 ` 가 없는 글. */
  private static final Pattern UNCLOSED = Pattern.compile("(?:[=(]|\\b(?:css|keyframes|createGlobalStyle|styled[\\w.$]*+(?:\\([^()`]*+\\))?+)(?:<[^<>`]*+>)?+)[ \\t]*+`[ \\t]*+\\n[^`]*+\\z");

  /** 컴포넌트를 여는 한 줄. 이름은 1 이나 2. */
  private static final Pattern OPENING = Pattern.compile("(?m)^(?:export\\s+(?:default\\s+)?)?(?:const\\s+([A-Z][\\w$]*+)\\b[^\\n]*=>|function\\s+([A-Z][\\w$]*+)\\b[^\\n]*\\))\\s*\\{[ \\t]*$");

  /** 닫지 않고 쓴 컴포넌트의 첫 줄을 원본의 첫 줄과 바꾸게 out 에 더하고 나머지 코드를 준다. 있던 이름이 빠졌으면 null. */
  private static @Nullable String opened(String name, String text, String code, List<Change> out) {
    Matcher now = OPENING.matcher(code);
    if (!piece(name).endsWith("x") || AnswerLoss.paired(code) || !now.find() || close(code, now.end() - 1) < code.length()) return code;
    String component = now.group(1) != null ? now.group(1) : now.group(2);
    List<String> was = OPENING.matcher(text).results().filter(o -> component.equals(o.group(1) != null ? o.group(1) : o.group(2))).map(o -> o.group()).toList();
    if (was.size() != 1 || !words(Set.of(now.group())).containsAll(words(Set.of(was.get(0))))) return null;
    out.add(new Change(was.get(0), headed(text, was.get(0), now.group())));
    return code.substring(0, now.start()) + code.substring(now.end()).stripIndent().stripLeading();
  }

  /** call 을 원본의 문장 near 와 같은 칸으로 옮긴 글. */
  private static String indented(Call call, String near) {
    String indent = AiEdits.indentAt(near, 0);
    return indent + AiEdits.indented(call.text.strip(), AiEdits.indentAt(call.text, 0), indent);
  }

  /** 글이 kind 의 문장을 하나 더 둔다고 했는가. 「watch 에서 …」 는 그 안을 고치는 것이다. */
  private static boolean adds(String told, String kind) { return Pattern.compile("(?<![\\w$])" + (kind.equals(READY) ? "ready" : kind) + "(?![\\w$])[`'\")(]*+ ?(?!에서)[^\\n.]{0,20}?(?:추가|넣|하나 더)").matcher(told).find(); }

  /** 새 문장을 옆에 둘 원본의 문장: ready 는 마지막 ready, effect 는 앞에서 먼저 나가지 않는 하나뿐인 컴포넌트의 return. 이미 있는 종류면 하나 더 둔다고 했어야 한다. */
  private static @Nullable String more(String name, String text, Call now, List<Call> same, String told) {
    if (now.kind.equals(READY)) return !same.isEmpty() && adds(told, READY) ? same.get(same.size() - 1).text : null;
    if (!now.kind.endsWith("Effect") || !now.kind.startsWith("use") || !same.isEmpty() && !adds(told, now.kind)) return null;
    List<Call> returns = calls(text, null).stream().filter(c -> c.kind.equals(RETURN)).toList();
    List<FrontCheck.Unit> components = components(text, units(name, text));
    if (returns.size() != 1 || components.size() != 1) return null;
    String indent = AiEdits.indentAt(returns.get(0).text, 0);
    int from = components.get(0).from();
    int to = text.indexOf(returns.get(0).text);
    if (to < from || to > components.get(0).to()) return null;
    return Pattern.compile("(?m)^" + indent + "(?:if|switch)\\b[^\\n]*(?:\\n(?:" + indent + "[ \\t}][^\\n]*|[ \\t]*(?=\\n)))*").matcher(text.substring(from, to)).results().anyMatch(b -> word(b.group(), RETURN)) ? null : returns.get(0).text;
  }

  /** 문장의 파라미터들. */
  private static List<String> arguments(Call call) {
    String text = without(NOTES, TAIL_NOTE.matcher(call.text).replaceAll(""));
    int from = text.indexOf('(', Math.max(0, text.indexOf(".ready("))) + 1;
    List<String> out = new ArrayList<>();
    for (int k = from; k < text.length(); k++) {
      char c = text.charAt(k);
      if ("([{'\"`".indexOf(c) >= 0) k = Math.max(k, quoted(text, k) - 1);
      else if (c == ',' || c == ')') {
        out.add(text.substring(from, k).strip());
        from = k + 1;
        if (c == ')') break;
      }
    }
    return out;
  }

  /** 문장을 언제 실행할지 정하는 것: watch 가 보는 값, useEffect 의 둘째 파라미터. 그 밖의 문장은 비었다. */
  private static String trigger(Call call) {
    List<String> all = arguments(call);
    return tight(call.kind.equals(WATCH) ? all.isEmpty() ? "" : all.get(0) : call.kind.startsWith("use") && all.size() > 1 ? all.get(1) : "");
  }

  private static final Pattern CALLBACK = Pattern.compile("(?:async\\s*+)?(?:\\([^()]*(?:\\([^()]*\\)[^()]*)*\\)|[\\w$]++)\\s*=>\\s*|(?:async\\s*+)?function\\b[^{]*");

  /** 문장에 넘긴 함수가 바로 하는 일들. 조건 안의 것은 들여 쓴다. 안쪽 함수가 나중에 하는 일은 빼고, 이름으로 넘긴 함수는 그것을 부르는 것으로 본다. */
  private static List<String> runs(Call call) {
    List<String> all = arguments(call);
    int at = call.kind.equals(WATCH) ? 1 : 0;
    if (all.size() <= at) return List.of();
    String body = all.get(at);
    Matcher head = CALLBACK.matcher(body);
    if (!head.lookingAt()) return List.of(tight(body) + "()");
    body = body.substring(head.end());
    if (body.startsWith("{")) body = body.substring(1, Math.max(1, close(body, 0) - 1));
    StringBuilder own = new StringBuilder();
    int from = 0;
    for (Matcher f = CALLBACK.matcher(body); from <= body.length() && f.find(from); ) {
      own.append(body, from, f.end());
      from = f.end();
      if (body.startsWith("{", from)) from = close(body, from);
      else while (from < body.length() && ",)\n".indexOf(body.charAt(from)) < 0) from = "([{'\"`".indexOf(body.charAt(from)) < 0 ? from + 1 : Math.max(from + 1, quoted(body, from));
    }
    if (from < body.length()) own.append(body, from, body.length());
    List<String> out = new ArrayList<>();
    int depth = 0;
    for (String line : own.toString().replace(";", "\n").split("\n")) {
      String one = tight(line.strip()).replaceFirst("\\A(?:await|return)\\b ?", "");
      if (one.matches(".*\\w.*")) out.add((depth > 0 ? INDENT : "") + one);
      for (char c : one.toCharArray()) depth += c == '{' ? 1 : c == '}' ? -1 : 0;
    }
    return out;
  }

  /** 문장 하나가 부르는 것의 이름. $(…) 처럼 무엇을 부르는지 이름만으로 모르는 것은 뺀다. */
  private static final Pattern CALLEE = Pattern.compile("(?<![\\w$.])(?!(?:if|for|while|switch|function|\\$|jQuery)\\()[A-Za-z_$][\\w$.?]*\\(");

  /** was 를 고친 문장인가. return 은 태그로 본다. 다른 것은 바로 하던 일이 다 남았거나, 하나 더 둔다고 하지(adds) 않았고 있던 때에도 실행하며 하던 일이 절반은 남아 있다. */
  private static boolean stays(Call was, Call now, boolean adds) {
    if (was.kind.equals(RETURN)) return rooted(was.text, now.text) && tagged(was.text, now.text);
    List<String> had = runs(was);
    List<String> has = runs(now);
    if (had.stream().allMatch(h -> has.stream().anyMatch(n -> n.startsWith(h)))) return true;
    Set<String> old = words(Set.of(trigger(was)));
    if (adds || !trigger(was).equals(trigger(now)) && (was.kind.equals(WATCH) || old.isEmpty() || !words(Set.of(trigger(now))).containsAll(old))) return false;
    String all = String.join("\n", has);
    return had.stream().filter(h -> {
      Matcher callee = CALLEE.matcher(h);
      return all.contains(h.strip()) || callee.find() && all.contains(callee.group());
    }).count() * 2 >= had.size();
  }

  /** 여는 태그 하나: 이름, 빈칸을 뺀 속성들, 시작과 끝, 저 혼자 닫히는지. */
  private record Tag(String name, Set<String> attributes, int from, int to, boolean closed) {}

  private static final Pattern OPEN_TAG = Pattern.compile("<([A-Za-z][\\w.:-]*+)(?=[\\s/>])");
  private static final Set<String> VOID = Set.of("input", "br", "img", "hr", "link", "meta", "col");

  /** text 의 at 에서 여는 태그. 닫히지 않으면 null. */
  private static @Nullable Tag opened(String text, String name, int at) {
    Set<String> out = new LinkedHashSet<>();
    int k = at + 1 + name.length();
    while (k < text.length()) {
      if (Character.isWhitespace(text.charAt(k))) k++;
      else if (text.charAt(k) == '<') return null;
      else if (text.charAt(k) == '>') return new Tag(name, out, at, k + 1, VOID.contains(name));
      else if (text.startsWith("/>", k)) return new Tag(name, out, at, k + 2, true);
      else {
        int from = k;
        while (k < text.length() && !Character.isWhitespace(text.charAt(k)) && text.charAt(k) != '>' && !text.startsWith("/>", k)) k = "([{'\"`".indexOf(text.charAt(k)) < 0 ? k + 1 : Math.max(k + 1, quoted(text, k));
        out.add(tight(text.substring(from, k)));
      }
    }
    return null;
  }

  private static List<Tag> tags(String text) {
    List<Tag> out = new ArrayList<>();
    for (Matcher m = OPEN_TAG.matcher(text); m.find(); ) {
      Tag t = opened(text, m.group(1), m.start());
      if (t != null) out.add(t);
    }
    return out;
  }

  private static long common(Tag a, Tag b) { return a.attributes.stream().filter(b.attributes::contains).count(); }

  /** now 의 첫 태그가 was 의 첫 태그인가. was 의 안쪽 태그와 속성이 더 같으면 그 안쪽 태그만 쓴 것이다. */
  private static boolean rooted(String was, String now) {
    List<Tag> old = tags(was);
    List<Tag> is = tags(now);
    if (old.isEmpty() || is.isEmpty()) return true;
    Tag root = is.get(0);
    long same = common(root, old.get(0));
    return old.stream().noneMatch(t -> t.name.equals(root.name) && common(root, t) > same);
  }

  /** 옵션 블록 하나. 여는 줄과 같은 칸의 } 로 끝난다. */
  private static final Pattern GROUP = Pattern.compile("(?m)^([ \\t]*+)(computed|watch|filters)[ \\t]*:[ \\t]*\\{[ \\t]*\\n(?:(?:\\1[ \\t][^\\n]*+|[ \\t]*+)\\n)*+\\1},?[ \\t]*$");
  private static final Pattern METHODS_LINE = Pattern.compile("(?m)^[ \\t]+methods[ \\t]*:[ \\t]*\\{[ \\t]*$");
  /** script setup 에 바로 쓰는 문장 하나. */
  private static final Pattern STATEMENT = Pattern.compile("(?m)^(watch|watchEffect|on(?:Before)?(?:Mount|Unmount|Update|RouteLeave|RouteUpdate)(?:e?d)?|on(?:Dea|A)ctivated)\\((?:[^\\n]*\\)|[^\\n]*+\\n" + INSIDE + "[})\\]][^\\n]*(?<=\\)));?[ \\t]*$");
  private static final String SCRIPT_END = "</script>";
  private static final String EMPTY_OPTIONS = "exportdefault{}";

  /** 파일 맨 위에서 함수들을 모아 만든 객체. */
  private static final Pattern API = Pattern.compile("(?m)^(?:export[ \\t]+)?(?:const|let|var)[ \\t]+([\\w$]++)[^=\\n]*=[ \\t]*\\{[ \\t]*\\n(" + INSIDE + ")\\};?[ \\t]*$");
  private static final Pattern WAY = Pattern.compile("(?:[ \\t]*+//[^\\n]*+\\n)*+[ \\t]*+[A-Za-z_$][\\w$]*+[ \\t]*:[ \\t]*(?:async\\b|function\\b|\\()");

  /** 줄여 쓴 API 객체의 새 필드는 그 객체의 끝에, 원본에 없는 옵션 블록은 methods 앞에, 원본에서 부르지 않는 watch · onMounted 는 script setup 끝에 두게 out 에 더하고 나머지 코드를 준다. */
  private static String groups(String name, String text, String code, String told, List<Change> out) {
    String rest = code;
    if (!PAGE.matcher(name).find()) {
      Map<String, String> had = new LinkedHashMap<>();
      for (Matcher o = API.matcher(text); o.find(); ) had.put(o.group(1), o.group());
      Map<String, String> said = new LinkedHashMap<>();
      for (Matcher o = API.matcher(code); o.find(); ) if (had.containsKey(o.group(1)) && AiEdits.elided(had.get(o.group(1)), o.group(2))) said.put(o.group(), o.group(1));
      // 필드만 적었으면 하나뿐인 객체의 것이다.
      if (had.size() == 1 && WAY.matcher(code).lookingAt()) said.put(code, had.keySet().iterator().next());
      for (Map.Entry<String, String> e : said.entrySet()) {
        String was = had.get(e.getValue());
        String old = was.substring(was.indexOf('\n') + 1);
        String body = WAY.matcher(e.getKey()).lookingAt() ? e.getKey() : e.getKey().substring(e.getKey().indexOf('\n') + 1, e.getKey().lastIndexOf('}'));
        String fresh = added(was, body);
        if (!WAY.matcher(old).lookingAt() || !WAY.matcher(fresh).lookingAt() || AiEdits.elided(was, fresh)) continue;
        String to = merged(was, was.indexOf('{', was.indexOf('=')), fresh);
        if (to == null) continue;
        out.add(new Change(was, to));
        rest = rest.replace(e.getKey(), "");
      }
      return rest;
    }
    if (section(name) != SECTION) return code;
    String at = methods(text);
    // data 안의 filters: { 는 옵션이 아니다.
    String level = level(code);
    if (at != null) for (Matcher g = GROUP.matcher(code); g.find(); ) {
      if (!g.group(1).equals(level) || AiEdits.elided(text, g.group()) || Pattern.compile("(?m)^[ \\t]*" + g.group(2) + "\\b[ \\t]*[:(]").matcher(text).find()) continue;
      String indent = AiEdits.indentAt(at, 0);
      out.add(new Change(at, indent + AiEdits.indented(g.group().strip().replaceFirst(",\\z", ""), g.group(1), indent) + ",\n" + at));
      rest = rest.replace(g.group(), "");
    }
    int end = text.indexOf(SCRIPT_END);
    if (end >= 0 && end == text.lastIndexOf(SCRIPT_END) && text.lastIndexOf("<script", end) >= 0 && SETUP.matcher(text.substring(text.lastIndexOf("<script", end), end)).find()) {
      String last = text.substring(text.lastIndexOf('\n', end - 2) + 1, end);
      String indent = AiEdits.indentAt(text, text.indexOf('\n', text.lastIndexOf("<script", end)) + 1);
      StringBuilder more = new StringBuilder();
      for (Matcher s = STATEMENT.matcher(code); s.find(); ) {
        if (AiEdits.elided(text, s.group()) || !adds(told, s.group(1)) && Pattern.compile("(?<![\\w$.])" + s.group(1) + "\\(").matcher(text).find()) continue;
        more.append('\n').append(indent).append(AiEdits.indented(s.group().strip(), "", indent)).append('\n');
        rest = rest.replace(s.group(), "");
      }
      if (!more.isEmpty()) out.add(new Change(last + SCRIPT_END, last + more + SCRIPT_END));
    }
    return !out.isEmpty() && flat(rest).equals(EMPTY_OPTIONS) ? "" : rest;
  }

  /** 컴포넌트 옵션이나 조각이 시작하는 칸. */
  private static String level(String code) {
    Matcher root = EXPORTS.matcher(code);
    return root.find() && code.indexOf('\n', root.start()) >= 0 ? AiEdits.indentAt(code, code.indexOf('\n', root.start()) + 1) : code.replaceFirst("(?s)\\A(?:[ \\t]*+\\n)*+([ \\t]*+).*", "$1");
  }

  /** 옵션 · data 의 필드에 바로 담은 객체의 시작. */
  private static final Pattern ENTRY = Pattern.compile("(?m)^([ \\t]*+)([A-Za-z_$][\\w$]*+)[ \\t]*:[ \\t]*\\{");
  /** data 가 돌려주는 객체의 시작. */
  private static final Pattern DATA = Pattern.compile("(?m)^([ \\t]*+)(data)\\b[^\\n{]*\\{\\s*+(?://[^\\n]*+\\s*+)*+return\\s*+\\{");
  /** 상태를 모아 둔 스토어. */
  private static final Pattern STORE = Pattern.compile("\\bdefineStore\\(|(?m)^[ \\t]+(?:getters|mutations|actions)[ \\t]*:[ \\t]*\\{");
  /** 스토어의 state 가 돌려주는 객체의 시작. */
  private static final Pattern STATE = Pattern.compile("(?m)^([ \\t]*+)(state)[ \\t]*:[ \\t]*\\(\\)[^=\\n]*=>[ \\t]*\\(\\{");
  /** 이름: 받는 것 => 값. */
  private static final Pattern ARROWED = Pattern.compile("\\s*+[\\w$]++[ \\t]*:[ \\t]*(?:\\([^()]*\\)|[\\w$]++)[ \\t]*=>");
  private static final Pattern ENTRY_NAME = Pattern.compile("\\s*+(?:async\\s++)?(\\.\\.\\.[^,\\n]++|['\"]?[\\w$-]++)");

  /**
   * 뷰 옵션 객체(components · filters · data 의 필드)를 다시 쓴 것은 있던 것이 다 들었으면 바꾸고, 줄였다고 하고 새것만 썼으면 끝에 더하게 out 에 넣는다. 나머지 코드를 준다.
   * 함수만 든 블록은 함수마다 본다.
   */
  private static String objects(String name, String text, String code, String told, String answer, List<Change> out) {
    if (name.endsWith(".vue") ? !EXPORTS.matcher(text).find() : PAGE.matcher(name).find() || !STORE.matcher(text).find()) return code;
    String level = level(code);
    String rest = code;
    String into = into(told);
    Map<Pattern, Map<String, List<int[]>>> heads = new HashMap<>();
    for (Pattern head : List.of(DATA, STATE, ENTRY)) heads.put(head, head.matcher(text).results().collect(Collectors.groupingBy(o -> o.group(2), Collectors.mapping(o -> new int[]{o.start(), o.end() - 1}, Collectors.toList()))));
    for (Pattern head : List.of(DATA, STATE, ENTRY)) for (Matcher e = head.matcher(code); e.find(); ) {
      String key = e.group(2);
      List<int[]> all = heads.get(head).getOrDefault(key, List.of());
      if (!e.group(1).equals(level) || all.size() != 1) continue;
      String was = text.substring(all.get(0)[0], close(text, all.get(0)[1]));
      int start = e.start();
      int body = e.end();
      int end = close(code, body - 1);
      e.region(end, code.length());
      String now = code.substring(start, end);
      if (!now.endsWith("}") || !was.endsWith("}")) continue;
      int open = all.get(0)[1] - all.get(0)[0];
      Map<String, int[]> old = entries(was.substring(open));
      Map<String, int[]> has = entries(code.substring(body - 1, end));
      // data 의 query: {} 는 watch · computed 에 새로 넣는 query: { handler() { … } } 가 아니다.
      if (head == ENTRY && !key.equals(into) && (old.isEmpty() && has.values().stream().anyMatch(o -> o[2] > 0) || !into.isEmpty() && !SECTIONS.contains(key) && blocks(text, into).stream().noneMatch(b -> b[0] < all.get(0)[0] && all.get(0)[1] < b[1]))) continue;
      boolean functions = SECTIONS.contains(key) && old.values().stream().allMatch(o -> o[2] > 0) && has.values().stream().allMatch(o -> o[2] > 0);
      String to = null;
      if (!AiEdits.elided(was, now) && !ELLIPSIS.matcher(now).find()) {
        if (head != DATA && !functions && has.keySet().containsAll(old.keySet())) to = AiEdits.indentAt(was, 0) + AiEdits.indented(now.strip(), level, AiEdits.indentAt(was, 0));
        // 「data 에 추가합니다」 하거나 있던 필드를 다른 곳에서 아직 쓰는데 새 필드만 쓴 것은 끝에 더한다.
        else if (!functions && !old.isEmpty() && Collections.disjoint(old.keySet(), has.keySet()) && (adds(told, key) || head != ENTRY && !AiEdits.omitted(was, now) && reads(name, text.replace(was, ""), code, old.keySet()))) to = merged(was, open, code.substring(body, end - 1));
      }
      // 함수만 든 블록에서 있던 함수를 다시 썼으면 함수마다 본다.
      else if (functions && !Collections.disjoint(old.keySet(), has.keySet())) continue;
      else to = merged(was, open, added(was, code.substring(body, end - 1)));
      // 그대로인 블록을 빼면 앞뒤 줄이 이어지지 않는다.
      if (to == null || to.equals(was) || AiEdits.elided(was, to)) continue;
      out.add(line(text, was, to));
      rest = rest.replace(head == DATA ? code.substring(start, close(code, code.indexOf('{', start))) : head == STATE ? code.substring(start, close(code, body - 2)) : now, "");
    }
    // 「computed 에 추가합니다」 하고 computed: { … } 로 감싸 쓴 것은 그 안에 쓴 것과 같다.
    Matcher wrap = ENTRY.matcher(code);
    if (rest.equals(code) && !into.isEmpty() && wrap.lookingAt() && wrap.group(2).equals(into)) {
      int end = close(code, wrap.end() - 1);
      return code.substring(end).strip().matches(",?") ? objects(name, text, code.substring(wrap.end(), end - 1).replaceFirst("\\A[ \\t]*\\n", "").stripTrailing(), told, answer, out) : code;
    }
    // 「data 에 추가합니다」 하거나 답의 다른 코드가 this 로 쓰는 필드만 쓴 것.
    List<int[]> state = heads.get(DATA).getOrDefault(DATA_KEY, List.of());
    if (rest.equals(code) && into.isEmpty() && state.size() == 1 && AnswerLoss.paired(code) && !AiEdits.elided(text, code) && !ELLIPSIS.matcher(code).find()) {
      String was = text.substring(state.get(0)[0], close(text, state.get(0)[1]));
      int open = state.get(0)[1] - state.get(0)[0];
      String fields = "{" + code + "}";
      Map<String, int[]> has = entries(fields);
      if (was.endsWith("}") && !has.isEmpty() && (adds(told, DATA_KEY) || has.keySet().stream().allMatch(f -> word(answer, THIS_DOT + f) && !Pattern.compile("(?m)^[ \\t]*['\"]?" + Pattern.quote(f) + "['\"]?\\s*[:(]").matcher(text).find())) && Collections.disjoint(entries(was.substring(open)).keySet(), has.keySet()) && has.values().stream().allMatch(f -> f[2] == 0 && PLAIN.matcher(fields.substring(f[0], f[1])).lookingAt())) {
        String to = merged(was, open, code);
        if (to != null) {
          out.add(line(text, was, to));
          return "";
        }
      }
    }
    // 「filters 에 추가합니다」 인데 있던 것이 이름뿐인 블록.
    if (rest.equals(code) && !into.isEmpty() && level.equals(AiEdits.indentAt(code, 0)) && units(name, text).stream().noneMatch(u -> u.key().equals(into))) {
      List<int[]> all = heads.get(ENTRY).getOrDefault(into, List.of());
      List<FrontCheck.Unit> units = units(piece(name), code);
      if (all.size() == 1 && (!units.isEmpty() || ARROWED.matcher(code).lookingAt()) && units.stream().allMatch(u -> u.block() >= 0 || fits(code, u, FrontCheck.Place.OBJECT)) && !AiEdits.elided(text, code)) {
        String was = text.substring(all.get(0)[0], close(text, all.get(0)[1]));
        String to = !was.endsWith("}") ? null : merged(was, was.indexOf('{'), code);
        if (to != null) {
          out.add(line(text, was, to));
          return "";
        }
      }
    }
    if (rest.equals(code)) return rest;
    String left = flat(IMPORT.matcher(rest).replaceAll(""));
    return left.equals(EMPTY_OPTIONS) || (left + "}").equals(EMPTY_OPTIONS) ? imports(rest) : rest;
  }

  /** 화면(text)이 fields 를 값으로 쓰는가. code 가 다시 쓴 함수는 보지 않는다. */
  private static boolean reads(String name, String text, String code, Set<String> fields) {
    Set<String> made = units(piece(name), code).stream().map(FrontCheck.Unit::name).collect(Collectors.toSet());
    StringBuilder left = new StringBuilder(text);
    for (FrontCheck.Unit u : units(name, text)) if (made.contains(u.name())) for (int k = u.from(); k < u.to(); k++) left.setCharAt(k, ' ');
    return fields.stream().anyMatch(f -> valued(f, left.toString()));
  }

  /** text 의 옵션 블록 key 들의 [시작, 끝). */
  private static List<int[]> blocks(String text, String key) { return ENTRY.matcher(text).results().filter(e -> e.group(2).equals(key)).map(e -> new int[]{e.start(), close(text, e.end() - 1)}).toList(); }

  private static String imports(String code) { return IMPORT.matcher(code).results().map(i -> i.group()).collect(Collectors.joining("\n")); }

  /** 줄 끝의 쉼표까지 넣은 것. 묶음은 줄로 찾는다. */
  private static Change line(String text, String was, String to) {
    int end = text.indexOf(was) + was.length();
    String tail = text.substring(end, text.indexOf('\n', end) < 0 ? text.length() : text.indexOf('\n', end));
    return new Change(was + tail, to + tail);
  }

  /** 객체 { … } 에 바로 든 것들의 이름과 {시작, 끝, 함수면 1}. */
  private static Map<String, int[]> entries(String object) {
    Map<String, int[]> out = new LinkedHashMap<>();
    String text = hollow(TAIL_NOTE.matcher(object).replaceAll(n -> " ".repeat(n.group().length())));
    for (int from = 1; from < text.length(); ) {
      int end = from;
      while (end < text.length() - 1 && text.charAt(end) != ',') end = "([{'\"`".indexOf(text.charAt(end)) < 0 ? end + 1 : Math.max(end + 1, quoted(text, end));
      String one = text.substring(from, Math.min(end, text.length()));
      Matcher n = ENTRY_NAME.matcher(one);
      if (n.lookingAt()) out.put(n.group(1).replaceAll("['\"\\s]", ""), new int[]{from + one.length() - one.stripLeading().length(), from + one.stripTrailing().length(), one.substring(n.end()).stripLeading().replaceFirst("\\A['\"]", "").startsWith("(") ? 1 : 0});
      from = end + 1;
    }
    return out;
  }

  /** 괄호나 따옴표로 연 것이 닫힌 바로 뒤. */
  private static int quoted(String text, int open) {
    if ("([{".indexOf(text.charAt(open)) >= 0) return close(text, open);
    int end = text.indexOf(text.charAt(open), open + 1);
    return end < 0 ? open + 1 : end + 1;
  }

  /** 하나뿐인 methods 의 첫 줄. */
  private static @Nullable String methods(String text) {
    List<String> at = METHODS_LINE.matcher(text).results().map(m -> m.group()).toList();
    return at.size() == 1 ? at.get(0) : null;
  }

  /** 인자나 할 일을 줄여 쓴 load(...) · save() { ... } */
  private static final Pattern DOTS = Pattern.compile("[({]\\s*+(?:\\.\\.\\.|…)\\s*+[)}]");
  private static final Pattern AROUND = Pattern.compile("\\s*+(?:[})\\]].*|.*[{(\\[]\\s*)");

  /** 주석 · 빈칸 · 쉼표 · 세미콜론을 뺀 글. */
  private static String flat(String text) { return without(GAPS, without(NOTES, text)); }
  private static final Pattern GAPS = Pattern.compile("(" + STRINGS + ")|[\\s,;]++");

  private static final String DATA_KEY = "data";
  private static final String METHODS = "methods";
  private static final String COMPUTED = "computed";
  private static final Pattern COMPUTED_HEAD = Pattern.compile("(?m)^[ \\t]*computed\\b[ \\t]*[:(]");
  /** 함수 위에 어느 옵션의 것인지만 적은 주석. */
  private static final Pattern SECTION_NOTE = Pattern.compile("(?m)^[ \\t]*(?://|/\\*+)[ \\t]*(methods|computed|watch|filters)\\b[ \\t:]*(?:\\*/)?[ \\t]*$");
  private static final Set<String> SECTIONS = Set.of(METHODS, COMPUTED, "watch", "filters", "mutations", "actions", "getters");
  /** 컴포넌트 옵션에 바로 쓰는 함수들. */
  private static final Set<String> HOOKS = Set.of("data", "setup", "beforeCreate", "created", "beforeMount", "mounted", "beforeUpdate", "updated", "activated", "deactivated", "beforeDestroy", "destroyed", "beforeUnmount", "unmounted", "errorCaptured", "beforeRouteEnter", "beforeRouteUpdate", "beforeRouteLeave", "render");

  /**
   * 원본(every)에서 u 와 같은 것. 원본에 없는 이름이면 빈 목록, 어느 것인지 모르면 null.
   * 여럿이거나 첫 것이 sure 가 아니면 u 와 똑같은 것이 이미 있는 것이다.
   */
  private static @Nullable List<FrontCheck.Unit> same(List<FrontCheck.Unit> old, List<FrontCheck.Unit> every, List<FrontCheck.Unit> now, FrontCheck.Unit u, String text, String code) {
    // const { a, b } = … 처럼 한 문장이 만든 이름들.
    Set<String> names = new LinkedHashSet<>();
    for (FrontCheck.Unit n : now) if (n.from() == u.from() && n.to() == u.to()) names.add(n.name());
    List<FrontCheck.Unit> found = new ArrayList<>();
    for (FrontCheck.Unit o : every) if (names.contains(o.name()) && found.stream().noneMatch(f -> f.from() == o.from() && f.to() == o.to())) found.add(o);
    if (found.isEmpty()) return found;
    String is = bare(body(code, u));
    List<FrontCheck.Unit> equal = found.stream().filter(o -> bare(body(text, o)).equals(is)).toList();
    if (!equal.isEmpty()) return equal;
    if (SECTIONS.contains(u.key()) && found.stream().anyMatch(o -> !o.key().isEmpty())) found.removeIf(o -> !o.key().equals(u.key()));
    else if (found.stream().anyMatch(o -> !u.key().isEmpty() && o.key().equals(u.key()))) found.removeIf(o -> !o.key().equals(u.key()));
    List<FrontCheck.Unit> like = found.stream().filter(o -> o.head().equals(u.head()) || o.head().isEmpty()).toList();
    if (like.size() > 1) like = like.stream().filter(o -> alike(code, u, text, o)).toList();
    FrontCheck.Unit one = like.size() == 1 ? like.get(0) : like.isEmpty() && found.size() == 1 && old.contains(found.get(0)) ? found.get(0) : null;
    // 다른 것이 만든 것을 받기만 하는 선언은 그 함수가 아니다. 함수를 훅으로 감싼 것이면 하던 일이 남아 있다.
    if (one == null || !one.sure() || takes(code, u) && !takes(text, one) && own(body(text, one)).stream().noneMatch(body(code, u)::contains)) return null;
    // let a = 1, b = 2 의 b 만 쓴 답이면 a 가 없어진다.
    for (FrontCheck.Unit o : old) if (o.from() == one.from() && o.to() < one.to() && now.stream().noneMatch(n -> n.name().equals(o.name()))) return null;
    return List.of(one);
  }

  /** 「name 에 추가한다」 고 하고 원본(was)의 줄은 하나도 없이 넣을 것만 쓴 함수인가. */
  private static boolean instead(String told, String name, String was, String now) {
    if (!Pattern.compile("(?<![\\w$])" + Pattern.quote(name) + "(?:\\(\\))?[`'\")]*+ ?(?:훅|함수|메서드)? ?에(?:는|도)?(?![가-힣])[^\\n.]*?(?:추가|넣)").matcher(told).find()) return false;
    List<String> lines = without(NOTES, was).lines().skip(1).map(String::strip).filter(l -> l.matches(".*\\w.*")).toList();
    return !lines.isEmpty() && lines.stream().noneMatch(now::contains) && !tokens(now).containsAll(tokens(String.join("\n", lines)));
  }

  /** 원본의 was 안에 있던 함수들을 답이 줄여 썼는가. */
  private static boolean wraps(List<FrontCheck.Unit> old, List<FrontCheck.Unit> now, FrontCheck.Unit was, FrontCheck.Unit u, boolean elided, String text, String body) {
    List<FrontCheck.Unit> in = old.stream().filter(o -> o.from() > was.from() && o.to() <= was.to() && !o.name().equals(was.name())).toList();
    if (in.isEmpty() || elided) return !in.isEmpty();
    Set<String> has = new LinkedHashSet<>();
    for (FrontCheck.Unit n : now) if (n.from() > u.from() && n.to() <= u.to()) has.add(n.name());
    return in.stream().anyMatch(o -> !has.contains(o.name())) && !kept(body(text, was), body);
  }

  /** key 블록의 마지막 것. 그런 블록이 없거나 여럿이면 null. */
  private static @Nullable FrontCheck.Unit end(List<FrontCheck.Unit> old, String key) {
    FrontCheck.Unit end = null;
    for (FrontCheck.Unit o : old) {
      if (key.isEmpty() || !o.key().equals(key)) continue;
      if (end != null && end.block() != o.block()) return null;
      if (end == null || o.to() > end.to()) end = o;
    }
    return end;
  }

  /** 파라미터 없이 값을 돌려주는 메서드. methods 의 것인지 computed 의 것인지 모른다. */
  private static final Pattern GETTER = Pattern.compile("(?s)\\s*[\\w$]+(?:\\s*:\\s*function)?\\s*\\(\\s*\\).*\\breturn[ \\t]+[^\\s;}].*");
  /** 부르지 않고 값으로 쓰는가. */
  private static boolean valued(String name, String text) {
    if (!word(text, name)) return false;
    String read = Pattern.quote(name) + "(?![\\w$(]|\\s*=(?!=))";
    String is = "(?<![\\w$.])" + read;
    if (Pattern.compile("\\bthis\\." + read + "|\\{\\{[^}\\n]{0,80}?" + is).matcher(text).find()) return true;
    // { title: x } 의 title 은 쓰는 것이 아니다.
    Pattern used = Pattern.compile("(?<![{,]\\s{0,9})" + is + "|" + is + "(?!\\s*:)");
    return BOUND.matcher(text).results().anyMatch(b -> b.group(2).strip().equals(name) ? !TAKES_FUNCTION.matcher(b.group(1)).find() : used.matcher(QUOTED.matcher(b.group(2)).replaceAll(" ")).find());
  }

  /** 값을 넣는 속성과 그 값. */
  private static final Pattern BOUND = Pattern.compile("(?<=\\s)(?:v-bind)?+(:[\\w.-]++|v-(?:if|else-if|show|for|model|text|html)[\\w.:-]*+)=\"([^\"]*+)\"");
  /** 함수를 받는 속성. */
  private static final Pattern TAKES_FUNCTION = Pattern.compile("^:(?:on|before|after|load|fetch)\\b|(?:method|fn|func|function|handler|callback|formatter|request|filter|validator|render)$");

  /** 컴포넌트 · setup 에서 다른 것을 앞서 부르지 않고 만드는 값. */
  private static final Pattern MAKES = Pattern.compile("\\{?(?:computed|ref|reactive|shallowRef|use[A-Z][\\w$]*+)");
  /** 대문자로 시작하는 컴포넌트와 use… 함수. MAX_SIZE 같은 상수는 아니다. */
  private static final Pattern COMPONENT = Pattern.compile("[A-Z][\\w$]*[a-z][\\w$]*|use[A-Z][\\w$]*");
  private static final Pattern RUNS = Pattern.compile("=>|\\bfunction\\b|\\)\\s*(?::[^{}()]*)?\\{");
  /** JSP 의 태그나 블록이 닫히는 곳. 그 앞은 조건에 따라 나가지 않을 수 있다. */
  private static final Pattern SERVER_END = Pattern.compile("</\\w+:|<%\\s*}");

  /** 새 함수 · 선언 u 를 바로 뒤에 둘, 원본의 마지막 함수: script setup · 파일 맨 위 · 하나뿐인 컴포넌트 · 함수가 든 하나뿐인 script 의 것. 자리를 하나로 정할 수 없으면 null. */
  private static @Nullable FrontCheck.Unit home(String name, String text, String code, FrontCheck.Unit u, List<FrontCheck.Unit> old, List<FrontCheck.Unit> every) {
    boolean function = function(u);
    Matcher head = HEAD.matcher(body(code, u));
    boolean exported = head.lookingAt() && !head.group(1).isEmpty();
    if (shape(code, u) == Shape.METHOD || shape(code, u) == Shape.PROPERTY) return member(name, old);
    boolean hook = COMPONENT.matcher(u.name()).matches();
    if (shape(code, u) != Shape.DECLARED || old.stream().anyMatch(o -> o.name().equals("setup")) || hook && !exported && PAGE.matcher(name).find() || IMPORT.matcher(text).results().anyMatch(i -> read(i.group()).all.contains(u.name()))) return null;
    List<FrontCheck.Unit> tops = old.stream().filter(o -> o.block() < 0).toList();
    List<FrontCheck.Unit> functions = tops.stream().filter(AnswerFront::function).toList();
    List<FrontCheck.Unit> all = functions;
    boolean state = false;
    String after = "";
    if (PAGE.matcher(name).find()) {
      // 함수가 든 script 가 하나여야 한다. vue 는 script setup 하나만 있어야 화면에서 쓸 수 있다.
      List<int[]> scripts = new ArrayList<>();
      for (Matcher s = section(name).matcher(text); s.find(); ) if (s.group(1).equalsIgnoreCase("script") && !SRC.matcher(tag(s.group())).find()) scripts.add(new int[]{s.start(), s.end()});
      state = name.endsWith(".vue");
      if (exported || state && (scripts.size() != 1 || !SETUP.matcher(tag(text.substring(scripts.get(0)[0]))).find())) return null;
      scripts.removeIf(s -> functions.stream().noneMatch(o -> s[0] < o.from() && o.to() <= s[1]));
      if (scripts.size() != 1) return null;
      // style 의 :deep(.a) { 는 함수가 아니다.
      int[] in = scripts.get(0);
      all = functions.stream().filter(o -> in[0] < o.from() && o.to() <= in[1]).toList();
      after = text.substring(all.get(all.size() - 1).to(), in[1]);
    }
    else {
      List<FrontCheck.Unit> components = components(text, old);
      // 내보내지 않는 새 컴포넌트와, use… 만 든 파일에서 내보내는 함수는 파일 맨 위에 둔다.
      boolean hooks = hook && !exported || exported && function && components.stream().allMatch(o -> o.name().startsWith("use"));
      if (hook && !hooks || hooks && !functions.isEmpty() && hidden(name, body(code, u), functions.get(functions.size() - 1), scopes(name, text, old, every))) return null;
      if (!components.isEmpty() && !hooks) {
        // 컴포넌트가 하나면 그 안에 바로 든 함수들 뒤.
        int block = exported || components.size() > 1 || components.get(0).name().startsWith("use") ? -1 : FrontCheck.body(name, text, components.get(0).name());
        if (block < 0) return null;
        state = true;
        all = old.stream().filter(o -> o.block() == block).toList();
      }
      else if (all.isEmpty()) all = tops;
    }
    // 화면을 그리며 상태로 계산하는 값.
    boolean calculated = state && !function && !PAGE.matcher(name).find() && !HOOK.matcher(u.head()).matches();
    if (all.isEmpty() || !function && !hook && !(state && MAKES.matcher(u.head()).matches() || calculated || VALUE.matcher(body(code, u)).lookingAt()) || SERVER_END.matcher(after).find()) return null;
    FrontCheck.Unit near = all.get(all.size() - 1);
    // 이미 return 한 뒤이거나, 뒤에서 만드는 것을 바로 쓰는 값이거나, 앞에서 벌써 쓴 이름이다.
    if (near.block() >= 0 && Pattern.compile("(?m)^" + Pattern.quote(AiEdits.indentAt(text, near.from())) + "return\\b").matcher(text.substring(near.block(), near.from())).find()) return null;
    if (!function && every.stream().anyMatch(o -> o.from() > near.to() && o.block() == near.block() && word(body(code, u), o.name()))) return null;
    if (early(name, text, code, u, near)) return null;
    return function || calculated ? near : value(text, code, u, near, every, true);
  }

  /** 적은 그대로의 값. */
  private static final Pattern VALUE = Pattern.compile("[^=]*+=\\s*+(?:[\\[{'\"`\\d-]|(?:true|false|null|new)\\b)");

  /** 메서드를 모아 둔 객체가 하나뿐인 파일이면 그 마지막 메서드. 화면의 칼럼 정의 같은 객체에는 넣지 않는다. */
  private static @Nullable FrontCheck.Unit member(String name, List<FrontCheck.Unit> old) {
    List<FrontCheck.Unit> in = old.stream().filter(o -> o.place() == FrontCheck.Place.OBJECT && function(o)).toList();
    if (in.isEmpty() || name.matches("(?i).*\\.(?:vue|svelte|[jt]sx)") || in.stream().anyMatch(o -> o.block() != in.get(0).block()) || in.size() < 2 && in.get(0).key().isEmpty()) return null;
    return in.get(in.size() - 1);
  }

  /** 함수가 아닌 값으로 시작하는 필드. */
  private static final Pattern PLAIN = Pattern.compile("\\s*+['\"]?[\\w$-]++['\"]?\\s*+:\\s*+(?!async\\b|function\\b|\\(|[\\w$]++\\s*+=>)");

  /** 이름이 있는 함수 · 선언들. 객체의 함수에 그 위의 필드가 붙어 나온 것은 필드마다 나눈다. */
  static List<FrontCheck.Unit> units(String name, String text) {
    List<FrontCheck.Unit> out = new ArrayList<>();
    for (FrontCheck.Unit u : FrontCheck.units(name, text)) {
      String body = body(text, u);
      Map<String, int[]> all = !function(u) || !PLAIN.matcher(body).lookingAt() ? Map.of() : entries("{" + body + "}");
      List<FrontCheck.Unit> parts = new ArrayList<>();
      int start = u.to() - body.length() - 1;
      int from = u.from();
      for (Map.Entry<String, int[]> e : all.entrySet()) {
        boolean last = parts.size() == all.size() - 1;
        int to = last ? u.to() : start + e.getValue()[1];
        int line = text.indexOf('\n', to);
        if (!last && line >= start + body.length()) break;
        parts.add(new FrontCheck.Unit(e.getKey(), from, to, u.place(), u.block(), u.key(), last ? u.head() : "", u.sure()));
        for (from = line + 1; !last && text.indexOf('\n', from) >= 0 && text.substring(from, text.indexOf('\n', from)).isBlank(); ) from = text.indexOf('\n', from) + 1;
      }
      if (parts.size() > 1 && parts.size() == all.size()) out.addAll(parts);
      else out.add(u);
    }
    return out;
  }

  /** 한 객체에 같은 이름을 두 번 쓴 수. 받는 것을 여러 줄에 쓴 함수는 이름이 async 로 나온다. */
  private static long doubled(String name, String text) {
    Set<String> seen = new HashSet<>();
    return units(name, text).stream().filter(u -> u.place() == FrontCheck.Place.OBJECT && !u.name().equals("async") && !seen.add(u.block() + " " + u.name())).count();
  }

  private static boolean function(FrontCheck.Unit u) { return u.head().equals(FrontCheck.FUNCTION); }

  /** 파일 맨 위의 컴포넌트와 use… 함수. */
  private static List<FrontCheck.Unit> components(String text, List<FrontCheck.Unit> old) { return old.stream().filter(o -> o.block() < 0 && COMPONENT.matcher(o.name()).matches() && RUNS.matcher(body(text, o)).find() && !OBJECT_LITERAL.matcher(body(text, o)).lookingAt()).toList(); }

  /** var CommonUtil = { … } 처럼 함수를 모아 둔 객체. */
  private static final Pattern OBJECT_LITERAL = Pattern.compile("[^={]*+=\\s*+\\{");

  private static final Pattern HOOK = Pattern.compile("\\{?use[A-Z].*");
  /** 함수의 파라미터들. */
  private static final Pattern BODY = Pattern.compile("\\s*+(?::[^{}()=]*+)?(?:=>|\\{)");
  private static final Pattern CONTROL = Pattern.compile("(?<![\\w$])(?:if|for|while|switch|catch)\\s*+$");
  private static final Pattern ARROW = Pattern.compile("([\\w$]++)\\s*+=>");
  /** 가장 긴 CONTROL 과 빈칸 하나. */
  private static final int CONTROL_LENGTH = 8;

  /** 함수마다 파라미터를 적은 괄호의 [시작, 끝). 타입 · 기본값에 괄호가 또 있어도 읽는다. */
  private static List<int[]> parameters(String text) {
    List<int[]> out = new ArrayList<>();
    Deque<Integer> open = new ArrayDeque<>();
    Matcher body = BODY.matcher(text);
    for (int k = 0; k < text.length(); k++) {
      if (text.charAt(k) == '(') open.push(k);
      if (text.charAt(k) != ')' || open.isEmpty()) continue;
      int from = open.pop();
      if (body.region(k + 1, text.length()).lookingAt() && !CONTROL.matcher(text.substring(Math.max(0, from - CONTROL_LENGTH), from)).find()) out.add(new int[]{from, k + 1});
    }
    return out;
  }

  private static final Pattern TYPED = Pattern.compile("[:|&<]\\s*+[A-Z][\\w$]*+");
  /** text 의 함수들이 받는 파라미터 이름. 타입은 이름이 아니다. */
  private static void received(String text, Set<String> to) {
    for (int[] p : parameters(text)) words(TYPED.matcher(text.substring(p[0], p[1])).replaceAll(" "), to);
    for (Matcher m = ARROW.matcher(text); m.find(); ) to.add(m.group(1));
  }

  /** 기본값 · 타입에 쓰는 말은 이름이 아니다. */
  private static final Pattern WORD = Pattern.compile("(?<![\\w$])(?!(?:undefined|null|true|false|function|return|new|void|any|unknown|string|number|boolean|object)\\b)[A-Za-z_$][\\w$]*+");

  /** 컴포넌트 · setup 블록이 만든 이름과 파라미터. -1 은 파일 맨 위의 이름과 import. */
  private static Map<Integer, Set<String>> scopes(String name, String text, List<FrontCheck.Unit> old, List<FrontCheck.Unit> every) {
    Map<Integer, Set<String>> scopes = new HashMap<>();
    for (FrontCheck.Unit c : components(text, old)) scopes.put(FrontCheck.body(name, text, c.name()), new HashSet<>());
    for (FrontCheck.Unit o : every) if (o.sure() && o.place() == FrontCheck.Place.CODE) scopes.computeIfAbsent(o.block(), x -> new HashSet<>()).add(o.name());
    for (Map.Entry<Integer, Set<String>> b : scopes.entrySet()) {
      if (b.getKey() < 0) continue;
      String head = text.substring(Math.max(0, b.getKey() - HEAD_LENGTH), b.getKey() + 1);
      for (int[] p : parameters(head)) if (OPENS.matcher(head.substring(p[1])).matches()) words(head.substring(p[0], p[1]), b.getValue());
    }
    Set<String> top = scopes.computeIfAbsent(-1, x -> new HashSet<>());
    for (FrontCheck.Unit o : every) if (o.block() < 0) top.add(o.name());
    for (Matcher i = IMPORT.matcher(text); i.find(); ) top.addAll(read(i.group()).all);
    return scopes;
  }

  /** near 옆에서 보이지 않는, 다른 컴포넌트 · setup 이 만든 이름을 쓰는가. */
  private static boolean hidden(String name, String body, FrontCheck.Unit near, Map<Integer, Set<String>> scopes) {
    if (scopes.size() == 1) return false;
    Set<String> seen = new HashSet<>(scopes.get(-1));
    seen.addAll(scopes.getOrDefault(near.block(), Set.of()));
    for (FrontCheck.Unit l : FrontCheck.locals(piece(name), body)) seen.add(l.name());
    received(body, seen);
    for (Matcher m = ASSIGNED.matcher(body); m.find(); ) seen.add(m.group(1));
    for (Matcher m = DESTRUCTURED.matcher(body); m.find(); ) words(m.group(1), seen);
    for (Matcher m = ROOT.matcher(QUOTED.matcher(body).replaceAll(" ")); m.find(); ) {
      String word = m.group();
      if (!seen.contains(word) && scopes.values().stream().anyMatch(b -> b.contains(word))) return true;
    }
    return false;
  }

  /** 파라미터 뒤에서 함수가 열리는 곳까지. */
  private static final Pattern OPENS = Pattern.compile("\\s*+(?::[^{}()=]*+)?(?:=>)?\\s*+\\{");
  /** 함수의 머리에서 파라미터를 찾아보는 글자 수. */
  private static final int HEAD_LENGTH = 600;
  private static final Pattern ASSIGNED = Pattern.compile("([A-Za-z_$][\\w$]*+)\\s*+=(?![=>])");
  private static final Pattern DESTRUCTURED = Pattern.compile("\\b(?:const|let|var)\\s*+([{\\[][^;]*?[}\\]])\\s*+=");
  /** 주석과 따옴표 안의 글. */
  private static final Pattern QUOTED = Pattern.compile("(?s)/\\*.*?\\*/|//[^\\n]*+|'(?:[^'\\\\\\n]|\\\\.)*+'|\"(?:[^\"\\\\\\n]|\\\\.)*+\"");
  /** 다른 것의 필드가 아닌 이름. */
  private static final Pattern ROOT = Pattern.compile("(?<![\\w$])(?<!(?<!\\.\\.)\\.)[A-Za-z_$][\\w$]*+(?!\\s*+:(?!:))");

  private static void words(String text, Set<String> to) { for (Matcher m = WORD.matcher(text); m.find(); ) to.add(m.group()); }

  /** 값 u 를 바로 뒤에 둘, near 와 같은 블록의 값들 가운데 실행되는 문장이 나오기 전의 마지막 것. 사이에 문장이 없거나(always 가 아니면) 그 뒤에서 만드는 것을 쓰면 near. */
  private static FrontCheck.Unit value(String text, String code, FrontCheck.Unit u, FrontCheck.Unit near, List<FrontCheck.Unit> every, boolean always) {
    List<FrontCheck.Unit> in = every.stream().filter(o -> o.block() == near.block() && o.place() == FrontCheck.Place.CODE && o.to() <= near.from()).sorted(Comparator.comparingInt(FrontCheck.Unit::from)).toList();
    FrontCheck.Unit at = null;
    for (FrontCheck.Unit o : in) {
      if (function(o)) continue;
      if (at != null && runs(text, at, o, in)) break;
      at = o;
    }
    if (at == null || !always && !runs(text, at, near, in)) return near;
    int to = at.to();
    return every.stream().anyMatch(o -> o.from() >= to && o.block() == near.block() && word(body(code, u), o.name())) ? near : at;
  }

  /** a 와 b 사이에 선언이 아닌 문장이 있는가. */
  private static boolean runs(String text, FrontCheck.Unit a, FrontCheck.Unit b, List<FrontCheck.Unit> in) {
    StringBuilder rest = new StringBuilder();
    int from = a.to();
    for (FrontCheck.Unit o : in) {
      if (o.from() < from || o.to() > b.from()) continue;
      rest.append(text, from, o.from()).append('\n');
      from = o.to();
    }
    if (from < b.from()) rest.append(text, from, b.from());
    return WORD.matcher(without(NOTES, rest.toString())).find();
  }

  /** 이름을 바꾸라거나 바꾼다는 말. */
  /** 「a 를 b 로 바꿔」. */
  private static final Pattern RENAMED = Pattern.compile("[\\w$][`'\"]?[을를]? [`'\"]?[\\w$]+[`'\"]?(?:으로|로) (?:이름을 )?(?:바꾸|바꿔|바꿉|바꾼|변경|수정)");
  private static final Pattern RENAME = Pattern.compile("(?i)(?:이름|함수명|메서드명|변수명)[^.\\n]{0,30}(?:바꾸|바꿔|바꿉|바꾼|변경|수정)|\\brename");

  /** 이름만 바꾼 함수면 원본의 그것. 답에 옛 이름이 없고, 이름을 바꾼다고 했거나(told) 그 함수를 부르던 곳이 새 이름을 부르게 고친 것이다. */
  private static @Nullable FrontCheck.Unit renamed(String text, String code, FrontCheck.Unit u, List<FrontCheck.Unit> old, Map<FrontCheck.Unit, FrontCheck.Unit> said, String told) {
    if (!function(u) || HOOKS.contains(u.name())) return null;
    String is = bare(body(code, u)).replace(u.name(), "");
    for (FrontCheck.Unit o : old) {
      if (HOOKS.contains(o.name()) || said.containsValue(o) || word(code, o.name()) || !bare(body(text, o)).replace(o.name(), "").equals(is)) continue;
      if (RENAME.matcher(told).find() || said.entrySet().stream().anyMatch(e -> e.getValue() != null && word(body(text, e.getValue()), o.name()) && word(body(code, e.getKey()), u.name()))) return o;
    }
    return null;
  }

  private static final Pattern SETUP = Pattern.compile("(?i)\\ssetup(?=[\\s>=])");
  private static final Pattern HOISTED = Pattern.compile("\\s*+(?:export\\s+(?:default\\s+)?)?(?:async\\s+)?function\\b.*", Pattern.DOTALL);

  /** u 를 at 자리에 두면 만들기 전에 쓰게 되는가. function 으로 쓴 것은 앞에서 써도 된다. */
  private static boolean early(String name, String text, String code, FrontCheck.Unit u, FrontCheck.Unit at) {
    if (HOISTED.matcher(body(code, u)).matches() || at.name().equals(u.name()) && !HOISTED.matcher(body(text, at)).matches()) return false;
    return FrontCheck.early(name, text, u.name(), at.from());
  }

  /** near 와 같은 블록에 name 이 이미 있는가. 함수가 아닌 프로퍼티도 본다. */
  private static boolean twice(String text, FrontCheck.Unit near, String name) {
    if (near.place() == FrontCheck.Place.CODE) return false;
    return Pattern.compile("(?m)^" + Pattern.quote(AiEdits.indentAt(text, near.from())) + "(?:async\\s+)?['\"]?" + Pattern.quote(name) + "['\"]?\\s*[:(=]").matcher(text.substring(near.block(), close(text, near.block()))).find();
  }

  /** 함수 뒤에 이만큼만 있으면 그 뒤에 새 함수를 넣을 수 있다. */
  private static final Pattern TAIL = Pattern.compile("[,;]?\\s*(?://.*|/\\*.*\\*/)?\\s*");
  /** const { a, b } = … 처럼 다른 것이 만든 것을 풀어 받는 선언. */
  private static final Pattern TAKES = Pattern.compile("(?:const|let|var)\\s*+[{\\[]");
  private static boolean takes(String text, FrontCheck.Unit u) { return TAKES.matcher(body(text, u).strip()).lookingAt(); }

  private static final Pattern DECLARES = Pattern.compile("(?:export|async\\s+function|function|const|let|var|class)\\b(?!\\s*[:(]).*", Pattern.DOTALL);
  private static final Pattern ASSIGNS = Pattern.compile("[\\w$]+(?:\\.[\\w$]+)+\\s*=(?![=>]).*", Pattern.DOTALL);
  private static final Pattern FIELD = Pattern.compile("(?:(?:static|private|public|protected|readonly|override)\\s+)*#?[\\w$]+\\s*[?!]?(?::[^={}(]*)?=(?![=>]).*", Pattern.DOTALL);
  private static final Pattern PROPERTY = Pattern.compile("['\"]?[\\w$-]+['\"]?\\s*:.*", Pattern.DOTALL);

  /** 쓴 모양: const a · function a, a.b = 값, a = 값, a: 값, a() { … }. */
  private enum Shape { DECLARED, ASSIGNED, FIELD, PROPERTY, METHOD }

  private static Shape shape(String text, FrontCheck.Unit u) {
    String t = body(text, u).strip();
    return DECLARES.matcher(t).matches() ? Shape.DECLARED : ASSIGNS.matcher(t).matches() ? Shape.ASSIGNED : FIELD.matcher(t).matches() ? Shape.FIELD : PROPERTY.matcher(t).matches() ? Shape.PROPERTY : Shape.METHOD;
  }

  /** 원본의 was 를 u 로 바꿔도 되는 모양인가. 객체 · 클래스에서는 그 자리에 쓸 수 있는 다른 모양도 된다. */
  private static boolean alike(String code, FrontCheck.Unit u, String text, FrontCheck.Unit was) {
    return shape(code, u) == shape(text, was) || was.place() != FrontCheck.Place.CODE && fits(code, u, was.place());
  }

  /** 새 함수 · 선언을 그 자리의 모양(객체 · 클래스의 메서드, 코드)으로 썼는가. */
  private static boolean fits(String code, FrontCheck.Unit u, FrontCheck.Place place) {
    return switch (shape(code, u)) {
      case DECLARED, ASSIGNED -> place == FrontCheck.Place.CODE;
      case FIELD -> place == FrontCheck.Place.CLASS;
      case PROPERTY -> place == FrontCheck.Place.OBJECT;
      case METHOD -> place != FrontCheck.Place.CODE;
    };
  }

  /** 주석을 뺀 u. */
  private static String body(String text, FrontCheck.Unit u) {
    String all = text.substring(u.from(), u.to());
    return all.substring(note(all).length());
  }

  /** 견줄 때 쓰는 글: 빈칸 · export · 끝 세미콜론을 뺀다. */
  private static String bare(String body) { return tight(body.strip().replaceFirst("\\Aexport\\s+(?:default\\s+)?", "").replaceFirst(";\\z", "")); }

  /** 함수 위에 붙은 주석. */
  private static String note(String text) {
    Matcher m = NOTE_HEAD.matcher(text);
    return m.find() ? m.group() : "";
  }

  /** 「수정」 「추가」 라고 적은 주석 줄과, 원래 주석 끝에 붙인 「(수정)」. */
  private static final Pattern MARKED = Pattern.compile("\\s*(?://+|/\\*+)\\W*(?:수정|추가|변경)(?![가-힣]*[을를]).*");
  private static final Pattern MARK = Pattern.compile("\\s*[(\\[<-]+\\s*(?:수정|추가|변경)[됨함]?\\s*[)\\]]?\\s*(?=(?:\\*/)?\\s*$)");

  /** 고친 함수 위에 둘 주석. 답이 원본의 주석(was)을 한 줄도 남기지 않았으면 원본의 것을 앞에 두고, 무엇을 고쳤다는 줄은 뺀다. */
  private static String noted(String was, String now) {
    if (was.isEmpty()) return now;
    Set<String> had = new LinkedHashSet<>();
    for (String l : was.split("\n")) if (!plain(l).isEmpty()) had.add(plain(l));
    StringBuilder b = new StringBuilder();
    boolean same = false;
    for (String l : now.split("(?<=\n)")) {
      String bare = MARK.matcher(l.stripTrailing()).replaceAll("");
      boolean mine = had.contains(plain(bare));
      same |= mine;
      // 여러 줄 주석을 여는 줄만 빼면 나머지가 코드가 된다.
      boolean open = l.strip().startsWith("/*") && !l.contains("*/");
      if (mine || open || !MARKED.matcher(l.stripTrailing()).matches()) b.append(mine ? bare + "\n" : l);
    }
    return same ? b.toString() : was + b;
  }

  /** 주석 줄의 글만. */
  private static String plain(String line) { return line.replaceAll("[/*\\s]+", ""); }

  private static final Pattern HEAD = Pattern.compile("\\s*((?:export\\s+default\\s+|export\\s+|static\\s+)?)");

  /** 원본의 export · static 을 빠뜨렸으면 되살리고, 파일 아래에서 따로 내보내는데 또 붙였으면 뺀다. */
  private static String headed(String text, String before, String to) {
    Matcher was = HEAD.matcher(before.substring(note(before).length()));
    Matcher now = HEAD.matcher(to.substring(note(to).length()));
    if (!was.lookingAt() || !now.lookingAt() || was.group(1).equals(now.group(1))) return to;
    int at = note(to).length();
    if (was.group(1).isEmpty() && !Pattern.compile("(?m)^[ \\t]*export\\s+(?:default\\s+[\\w$]+\\s*;?[ \\t]*$|\\{)").matcher(text).find()) return to;
    return to.substring(0, at + now.start(1)) + was.group(1) + to.substring(at + now.end(1));
  }

  /** import 한 줄. main 은 기본 이름, all 은 기본 이름과 중괄호 안에서 만든 이름들. joins 가 아니면 다른 줄과 합칠 수 없다. */
  private record Import(boolean type, String main, boolean braces, Set<String> all, String spec, boolean joins) {}

  private static final Pattern PARTS = Pattern.compile("(?s)import\\s+(type\\s+(?!from\\b|,))?(?:([\\w$]+)\\s*,?\\s*)?(\\{[^}]*})?\\s*(\\*\\s*as\\s+[\\w$]+)?\\s*(?:from\\b\\s*)?['\"].*");

  private static Import read(String line) {
    Matcher m = PARTS.matcher(line.strip());
    if (!m.matches()) return new Import(false, "", false, Set.of(), spec(line), false);
    Set<String> all = new LinkedHashSet<>();
    if (m.group(2) != null) all.add(m.group(2));
    if (m.group(4) != null) all.add(m.group(4).replaceFirst("(?s).*\\s", ""));
    if (m.group(3) != null) for (String n : names(line)) all.add(made(n));
    return new Import(m.group(1) != null, m.group(2) == null ? "" : m.group(2), m.group(3) != null, all, spec(line), m.group(4) == null && !all.isEmpty());
  }

  /** 「A as b」 · 「type A」 로 이 파일에 만드는 이름. */
  private static String made(String name) { return name.replaceFirst("(?s).*\\s", ""); }

  /** import 가 하나도 없는 모듈에서 첫 import 를 바로 위에 둘 곳: 바로 위 주석까지 든 첫 선언. */
  private static final Pattern FIRST = Pattern.compile("(?m)^(?:(?:/\\*[^*]*+(?:\\*(?!/)[^*]*+)*+\\*/[ \\t]*|//[^\\n]*+)\\n)*+(?:export|const|let|var|async|function|class|interface|type|enum)\\b[^\\n]*+");
  private static final Pattern MODULE = Pattern.compile("(?m)^export\\b");
  private static final Pattern EXPORTED = Pattern.compile("(?m)^[ \\t]*export\\b(?!\\s+default\\b)");

  /** 원본에 없는 import 들. 같은 파일의 것은 합치고, 같은 이름을 다른 파일에서 가져오면 그 줄을 바꾼다. 놓을 자리가 없으면 null. */
  private static @Nullable List<Change> imports(String text, String code) {
    Map<String, String> lines = new LinkedHashMap<>();
    Matcher i = IMPORT.matcher(text);
    while (i.find()) lines.putIfAbsent(i.group(), i.group());
    List<String> fresh = new ArrayList<>();
    i = IMPORT.matcher(code);
    while (i.find()) {
      String one = i.group().strip();
      if (imported(text, one)) continue;
      Import in = read(one);
      // 이 파일이 만드는 이름을 다른 파일에서 가져올 수는 없다.
      if (in.all.stream().anyMatch(n -> declares(text, n))) return null;
      boolean done = false;
      for (Map.Entry<String, String> e : lines.entrySet()) {
        Import was = read(e.getValue());
        Set<String> both = new LinkedHashSet<>(in.all);
        both.retainAll(was.all);
        boolean joins = in.joins && was.joins && was.spec.equals(in.spec) && was.type == in.type && (was.main.isEmpty() || in.main.isEmpty() || was.main.equals(in.main));
        if (joins && !done) {
          e.setValue(joined(e.getValue(), was, one, in));
          done = true;
        }
        else if (!both.isEmpty()) {
          if (done || was.all.size() > both.size()) return null;
          e.setValue(e.getValue().replace(e.getValue().strip(), one));
          done = true;
        }
      }
      if (!done) fresh.add(one);
    }
    List<Change> out = new ArrayList<>();
    if (!fresh.isEmpty() && lines.isEmpty()) {
      Matcher at = SCRIPT_OPEN.matcher(text);
      Matcher first = FIRST.matcher(text);
      if (at.find()) out.add(new Change(at.group(), at.group() + "\n" + String.join("\n", fresh)));
      else if (MODULE.matcher(text).find() && first.find()) out.add(new Change(first.group(), String.join("\n", fresh) + "\n\n" + first.group()));
      else return null;
      fresh.clear();
    }
    lines.forEach((was, now) -> {
      String to = fresh.isEmpty() ? now : now + "\n" + String.join("\n", fresh);
      fresh.clear();
      if (!to.equals(was)) out.add(new Change(was, to));
    });
    return out;
  }

  private static boolean declares(String text, String name) { return Pattern.compile("(?m)^(?:export\\s+(?:default\\s+)?)?(?:async\\s+)?(?:const|let|var|function\\*?|class)\\s+" + Pattern.quote(name) + "(?![\\w$])").matcher(text).find(); }

  /** code 의 u 를 indent 만큼 들인 글. 답에서 위에 붙인 「나머지는 그대로」 는 뺀다. */
  private static String moved(String text, String code, FrontCheck.Unit u, String indent) {
    String all = code.substring(u.from(), u.to());
    String note = note(all);
    if (AiEdits.elided(text, note)) all = note.lines().filter(l -> !AiEdits.elided(text, l)).map(l -> l + "\n").collect(Collectors.joining()) + all.substring(note.length());
    return indent + AiEdits.indented(all.strip(), AiEdits.indentAt(code, u.from()), indent);
  }

  private static String spec(String line) { return line.strip().replaceAll("(?s)^.*(['\"])([^'\"]+)\\1;?$", "$2"); }

  /** 원본 import 에 없는 이름만 더한다. */
  private static String joined(String line, Import was, String more, Import in) {
    String out = line;
    if (was.main.isEmpty() && !in.main.isEmpty()) out = out.replaceFirst("(import\\s+(?:type\\s+)?)", "$1" + Matcher.quoteReplacement(in.main) + ", ");
    if (!in.braces) return out;
    List<String> fresh = new ArrayList<>(names(more));
    fresh.removeIf(n -> was.all.contains(made(n)));
    if (fresh.isEmpty()) return out;
    if (!was.braces) return out.replaceFirst("(import\\s+(?:type\\s+)?[\\w$]+)", "$1, { " + Matcher.quoteReplacement(String.join(", ", fresh)) + " }");
    int end = out.indexOf('}');
    String head = out.substring(0, end).stripTrailing();
    return head + (head.endsWith(",") || head.endsWith("{") ? " " : ", ") + String.join(", ", fresh) + out.substring(head.length(), end) + out.substring(end);
  }

  private static List<String> names(String line) {
    List<String> out = new ArrayList<>();
    for (String n : line.substring(line.indexOf('{') + 1, line.indexOf('}')).split(",")) if (!n.isBlank()) out.add(n.strip().replaceAll("\\s+", " "));
    return out;
  }

  static boolean has(String text, String line) { return line.isBlank() || stands(tight(text), tight(line)); }

  /** 견줄 때 쓰는 글: 코드의 빈칸은 빼고, 따옴표 안과 낱말 사이 · 한글 옆의 빈칸은 남긴다. */
  private static String tight(String text) {
    StringBuilder b = new StringBuilder(text.length());
    for (int k = 0; k < text.length(); k++) {
      char c = text.charAt(k);
      int end = k + 1;
      if (c == '\'' || c == '"') while (end < text.length() && text.charAt(end) != c && text.charAt(end) != '\n') end++;
      if ((c == '\'' || c == '"') && end < text.length() && text.charAt(end) == c) {
        b.append(text, k, end + 1);
        k = end;
        continue;
      }
      if (!Character.isWhitespace(c)) {
        b.append(c);
        continue;
      }
      int to = k;
      boolean line = false;
      for (; to < text.length() && Character.isWhitespace(text.charAt(to)); to++) line |= text.charAt(to) == '\n';
      if (k > 0 && to < text.length() && spaced(text.charAt(k - 1), text.charAt(to), line)) b.append(' ');
      k = to - 1;
    }
    return b.toString();
  }

  private static boolean spaced(char a, char b, boolean line) { return Character.isLetterOrDigit(a) && Character.isLetterOrDigit(b) || !line && (hangul(a) || hangul(b)); }

  private static boolean hangul(char c) { return c >= '가' && c <= '힣'; }

  /** 고칠 자리를 알 수 없는 코드 조각들. 원본에 그대로 있는 것은 짚어 보인 것이라 뺀다. */
  static List<String> loose(String answer, List<AnswerWhole.Source> sources) {
    List<String> out = new ArrayList<>();
    for (AiMarkdown.Block b : AiMarkdown.parse(answer)) {
      String lang = b.lang().isEmpty() ? "" : AiMarkdown.extension(b.lang().replaceFirst("[^\\w-].*", ""));
      if (!b.code() || AiEdits.marked(b.text()) || b.text().isBlank() || lang.isEmpty() || !(LANGS.contains(lang) || lang.equals("java") || lang.equals("xml")) || AnswerMerge.applicable(b.lang(), b.text())) continue;
      if (sources.stream().noneMatch(s -> has(s.text(), b.text()))) out.add(b.text());
    }
    return out;
  }
}
