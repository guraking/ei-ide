package ei.db.mybatis;

import ei.db.ai.AiLinks;
import ei.db.ai.AiMarkdown;
import ei.db.front.AiEdits;
import ei.db.front.FrontCheck;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 묶음 대신 함수 · 선언 · template 을 통째로 쓴 화면 코드를, 원본의 같은 것을 바꾸는 묶음으로 만든다. IntelliJ 클래스를 쓰지 않는다.
 */
final class AnswerFront {
  private AnswerFront() {}

  private static final Pattern FENCE = Pattern.compile("(?ms)^[ \\t]*```[ \\t]*([\\w-]*)([^\\n`]*)\\n(.*?)^[ \\t]*```[ \\t]*$\\n?");
  private static final Set<String> LANGS = Set.of("", "vue", "js", "ts", "mjs", "cjs", "html", "jsx", "tsx", "jsp");
  private static final Pattern SECTION = Pattern.compile("(?is)^<(template|script|style)\\b[^>]*>(?:[^\\n]*?</\\1>[ \\t]*$|.*?^</\\1>)", Pattern.MULTILINE);
  /** HTML · JSP 는 script · style 을 들여 쓴다. */
  private static final Pattern PAGE_SECTION = Pattern.compile("(?is)(?<=^[ \\t]{0,40})<(script|style)\\b[^>]*>.*?</\\1>", Pattern.MULTILINE);
  private static final Pattern IMPORT = Pattern.compile("(?m)^[ \\t]*import\\b[^;'\"\\n]*(?:\\{[^}]*}[^;'\"\\n]*)?(?:from\\s*)?['\"][^'\"\\n]+['\"][ \\t]*;?[ \\t]*$");
  private static final Pattern SCRIPT_OPEN = Pattern.compile("(?im)^<script\\b[^>]*>[ \\t]*$");
  private static final Pattern NOTES = Pattern.compile("(?s)/\\*.*?\\*/|<!--.*?-->|(?m)^[ \\t]*//[^\\n]*$");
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
  static String edits(String answer, List<AnswerWhole.Source> sources, Set<String> fresh, String talk, Map<Integer, String> files, Map<String, String> wholes, List<String> unplaced) {
    // 새 함수 · import 만 적은 코드를 넣을 수 있는 파일과 그 글: 하나뿐인 화면 파일, 여럿이면 답의 다른 코드가 고친 파일.
    Map<String, String> homes = new LinkedHashMap<>();
    for (AnswerWhole.Source s : sources) if (s.path() != null && FrontCheck.reads(s.name())) homes.putIfAbsent(s.path(), s.text());
    boolean one = homes.size() == 1;
    // 뒤의 코드는 앞의 코드를 넣은 글에서 자리를 찾는다. 둘 다 쓴 import · 선언이 두 번 들어가지 않는다.
    List<AnswerWhole.Source> now = new ArrayList<>(sources);
    String out = edits(answer, sources, now, fresh, talk, one ? homes : Map.of(), files, wholes, unplaced);
    homes.clear();
    for (int k = 0; k < now.size(); k++) if (now.get(k) != sources.get(k)) homes.put(now.get(k).path(), now.get(k).text());
    if (one || homes.isEmpty() || unplaced.isEmpty()) return out;
    files.clear();
    wholes.clear();
    unplaced.clear();
    return edits(answer, sources, new ArrayList<>(sources), fresh, talk, homes, files, wholes, unplaced);
  }

  private static String edits(String answer, List<AnswerWhole.Source> sources, List<AnswerWhole.Source> now, Set<String> fresh, String talk, Map<String, String> homes, Map<Integer, String> files, Map<String, String> wholes, List<String> unplaced) {
    Matcher m = FENCE.matcher(answer);
    StringBuilder out = new StringBuilder();
    int from = 0;
    int read = 0;
    // 파일마다 앞의 코드가 넣은 줄과 지운 줄.
    Map<String, Set<String>> made = new HashMap<>();
    Map<String, Set<String>> gone = new HashMap<>();
    while (m.find()) {
      String code = m.group(3).stripTrailing();
      String lang = m.group(1).isEmpty() ? "" : AiMarkdown.extension(m.group(1));
      if (!LANGS.contains(lang) || AiEdits.marked(code) || fresh.contains(code) || fresh.contains(m.group(3))) continue;
      for (int[] b : AiEdits.blocks(answer.substring(read, m.start()))) apply(now, null, answer.substring(read + b[0], read + b[1]));
      read = m.end();
      Said said = said(code, m.group(2), FENCE.matcher(answer.substring(from, m.start())).replaceAll(""), FENCE.matcher(answer.substring(0, m.start())).replaceAll(""), now);
      Fit fit = said.wrong ? null : changes(code, lang.isEmpty(), said, now, homes, wholes, talk);
      if (fit == null) {
        if (!said.wrong || !again(code, answer.substring(0, m.start()) + answer.substring(m.end()))) unplaced.add(code);
        continue;
      }
      if (fit.all.isEmpty()) continue;
      List<AnswerWhole.Source> before = List.copyOf(now);
      List<String> blocks = new ArrayList<>();
      for (Change c : fit.all) {
        blocks.add("<<<<<<< SEARCH\n" + c.was + "\n=======\n" + c.to + "\n>>>>>>> REPLACE");
        apply(now, fit.path, blocks.get(blocks.size() - 1));
      }
      Set<String> was = lines(text(before, fit.path));
      Set<String> is = lines(text(now, fit.path));
      Set<String> added = made.computeIfAbsent(fit.path, x -> new HashSet<>());
      Set<String> dropped = gone.computeIfAbsent(fit.path, x -> new HashSet<>());
      // 답이 이미 고친 것을 되돌리는 코드는 넣지 않는다. 원본을 다시 보인 것이면 알리지 않는다.
      if (!is.containsAll(added) || dropped.stream().anyMatch(l -> is.contains(l) && !was.contains(l))) {
        for (int k = 0; k < now.size(); k++) now.set(k, before.get(k));
        if (!flat(text(sources, fit.path)).contains(flat(code))) unplaced.add(code);
        continue;
      }
      for (String l : is) if (!was.contains(l)) added.add(l);
      // 바꾼 함수는 그대로 둔 줄까지 답이 정한 것이다.
      for (Change c : fit.all) if (!flat(c.to).contains(flat(c.was))) added.addAll(lines(c.to));
      added.retainAll(is);
      for (String l : was) if (!is.contains(l)) dropped.add(l);
      out.append(answer, from, m.start());
      for (String block : blocks) {
        files.put(out.length(), fit.path);
        out.append(block).append('\n');
      }
      from = m.end();
    }
    return out.append(answer.substring(from)).toString();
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

  /** 답의 다른 코드가 code 의 함수 · 선언을 다시 썼는가. */
  private static boolean again(String code, String rest) {
    if (AiEdits.marked(rest)) return true;
    Set<String> names = new HashSet<>();
    for (FrontCheck.Unit u : FrontCheck.units("a.tsx", code)) names.add(u.name());
    return FENCE.matcher(rest).results().anyMatch(f -> FrontCheck.units("a.tsx", f.group(3)).stream().anyMatch(u -> names.contains(u.name())));
  }

  /** 묶음을 path 의 글에 넣는다. path 가 null 이면 들어가는 파일이 하나일 때만 넣는다. */
  private static void apply(List<AnswerWhole.Source> now, @Nullable String path, String block) {
    Map<String, AnswerWhole.Source> to = new LinkedHashMap<>();
    for (AnswerWhole.Source s : now) {
      if (s.path() == null || path != null && !path.equals(s.path()) || !FrontCheck.reads(s.name()) || to.containsKey(s.path())) continue;
      AiEdits.Result r = AiEdits.piece(s.text(), block);
      if (r.failed().isEmpty()) to.put(s.path(), new AnswerWhole.Source(s.name(), s.path(), r.text(), s.answer()));
    }
    if (to.size() != 1) return;
    AnswerWhole.Source s = to.values().iterator().next();
    for (int k = 0; k < now.size(); k++) {
      if (!s.path().equals(now.get(k).path())) continue;
      now.set(k, s);
      return;
    }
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
  /** 파일 이름 뒤의 「의 이름」. */
  private static final Pattern OWNS = Pattern.compile(CLOSE + "의\\s+[`*]*([A-Za-z_$][\\w$]*)");
  /** 파일 이름 앞이 이러면 불러 쓰는 파일이다. */
  private static final Pattern FROM = Pattern.compile("(?i)\\b(?:from|by|like|with|using|calls?|import)\\s+[`*'\"(]*$");
  private static final Pattern COMPONENT_NAME = Pattern.compile("(?<![\\w$@~./\\\\<-])[A-Z][a-z0-9]+[A-Z][\\w$]*+(?![./\\\\(-])");
  private static final Pattern NOTE_LINE = Pattern.compile("[ \\t]*(?://|/\\*|<!--|<%--).*");
  private static final Pattern HEADING = Pattern.compile("[ \\t]*(?:(#{1,6})[ \\t].*|\\*\\*[^*]+\\*\\*[ \\t:]*)");
  private static final int BOLD = 7;
  private static final String CHANGE = "(?:고치|고칩|고친|고쳐|고칠|수정|추가|넣|바꾸|바꿉|바꿔|바꿀|바꾼|변경|작성|(?i:\\b(?:update|add|modify|change|fix|replace)\\b))";
  /** 이름 뒤에 먼저 나온 말: 안 고친다(1), 불러 쓰거나 주고받는다(2), 이미 고친(3), 고친다(4). */
  private static final Pattern VERB = Pattern.compile("(" + CHANGE + "[가-힣]{0,3}\\s?(?:(?:필요|것|곳|내용|부분|점)[가은는이도]?\\s?)?(?:없|않|아니))|((?<![가-힣])(?:부르|부릅|부른|불러|불리|불린|쓰[는도고던이]|쓸|씁|써서|쓴|받|여는|열어|열고|열 때|닫|띄우|띄운|띄울)|호출|사용[하합해할한되]|참고|참조|가져|넘기|넘겨|넘긴|넘길|넘어|전달|보내|보낸|보냅|그대로 ?(?:두|둡|둔|쓰|씁|사용|유지))|((?:수정|추가|변경|작성)[한된]|바꾼|고친|넣은)|" + CHANGE);
  /** 제목 · 주석에 적은 이름 뒤가 이러면 그 파일이 일으키는 일이다. */
  private static final Pattern WHEN = Pattern.compile("[가-힣](?:면|때)(?![가-힣])");
  /** 「A 에서는 다음과 같이 부릅니다」 의 A 는 고칠 파일이다. */
  private static final Pattern HERE = Pattern.compile(CLOSE + "에서(?:는|도)?\\s+(?:(?:다음|아래)(?:[과와] 같이|처럼)|이렇게)");
  /** 문장으로 끝난 줄. 아니면 제목처럼 이름만 적은 줄이다. */
  private static final Pattern TALK = Pattern.compile("(?:다|요|죠|시오|[a-z])[.!?:]*\\s*$");
  private static final Pattern SENTENCE = Pattern.compile("(?<=[.!?])\\s+");

  /** 넣을 코드가 아니라 보기이거나, 새 파일로 만들 코드라는 말. */
  private static final Pattern SHOWS = Pattern.compile("예시|예제|예를|사용 ?예|사용법|새(?:로운)? 파일|콘솔에서|테스트 ?(?:코드|용)|(?:쓰|부르|호출하|사용하)려면|다른 (?:화면|컴포넌트|파일)에서(?:는|도)? (?:다음|아래|이렇게)|(?:같이|처럼|이렇게) (?:쓸|부를|호출할|사용할) 수 있(?:습|다|어)|(?i:\\b(?:example|usage|new file)\\b)");
  /** 고치기 전의 코드나 틀린 코드를 보인다는 말. */
  private static final Pattern WRONG = Pattern.compile("(?:쓰|하|부르|두|넣으)면 안 ?(?:됩|돼|되)|잘못된 (?:예|코드)|(?:수정|변경|고치기) ?전(?!\\s*/)(?![가-힣])|원래 코드|^\\W*(?:\\d+\\.\\s*)?기존(?: 코드)?\\W*$");
  /** 받은 화면의 methods 가 아닌 자리에 넣으라는 말: 공통 파일(1), 팝업(2), 다른 컴포넌트(3), 옵션(4). */
  private static final Pattern AWAY = Pattern.compile("(?:(유틸(?:리티)?|공통(?: ?(?:함수|모듈|스크립트|유틸))?)|(팝업|모달|다이얼로그)|((?:자식|부모|상위|하위) ?컴포넌트)|(?<![\\w$-])`?(computed|watch|filters|getters|mutations|actions)`?)(?: ?(?:파일|컴포넌트|화면|창|모듈|속성|옵션|블록))?(?:\\([^)]*\\))?\\s?에(?:는|도)?(?![가-힣])");
  private static final Pattern SHARED_FILE = Pattern.compile("(?i)util|common|helper|shared|lib");
  private static final Pattern POPUP_FILE = Pattern.compile("(?i)pop|modal|dialog|drawer");

  /**
   * 코드 위의 말에서 읽은 것.
   *
   * @param file  이 코드로 고친다고 짚은 파일 이름. 이 파일에 넣을 수 없으면 다른 파일에도 넣지 않는다
   * @param under 앞에 적은 제목이나 문장이 짚은 파일 이름. 코드만으로 파일을 정할 수 없을 때 쓴다
   * @param near  바로 위 문장과 가까운 제목
   * @param all   앞 코드 뒤의 글과 코드의 첫 줄
   */
  private record Said(@Nullable String file, @Nullable String under, String near, String all, boolean shows, boolean wrong) {}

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
    if (file == null) file = only(files(last[last.length - 1], HEADING.matcher(line).matches() || !TALK.matcher(line).find(), code, sources));
    for (String h : heads) if (file == null) file = only(files(h, true, code, sources));
    String under = file == null ? heading(above, code, sources) : null;
    if (file == null) {
      Set<String> far = new LinkedHashSet<>();
      for (String l : lines) if (!HEADING.matcher(l).matches()) for (String one : SENTENCE.split(l)) far.addAll(files(one, false, code, sources));
      String name = only(far);
      if (name != null && name.contains(".") && sources.stream().noneMatch(s -> s.path() != null && at(s.path(), name))) file = name;
      else if (under == null) under = name;
    }
    return new Said(file, under, near, told + "\n" + first, SHOWS.matcher(told).find(), WRONG.matcher(line).find());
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
      String name = said.substring(at.get(k)[0], at.get(k)[1]).replace('\\', '/');
      String rest = said.substring(at.get(k)[1], more ? at.get(k + 1)[0] : said.length());
      if (more && INTO.matcher(rest).matches()) {
        next = target(said.substring(at.get(k)[1]), false, false);
        if (next) out.clear();
      }
      else if (!more || !JOINED.matcher(rest).matches()) next = target(rest + after, label, more) && !FROM.matcher(said.substring(0, at.get(k)[0])).find() && !calls(name, rest, code, sources);
      if (next) out.add(name);
      // 「A 의 저장도 B 와 같게 고칩니다」 의 고칩니다는 A 의 것이다.
      after = OTHER.matcher(rest).lookingAt() ? rest + after : "";
    }
    if (!at.isEmpty()) return out;
    for (Matcher m = COMPONENT_NAME.matcher(said); m.find(); ) {
      String rest = said.substring(m.end());
      if (sources.stream().anyMatch(s -> declares(s.text(), m.group()) && !s.name().startsWith(m.group() + "."))) continue;
      if (label && LABEL.matcher(rest).matches() && !said.substring(0, m.start()).matches(".*[A-Za-z가-힣].*")) out.add(m.group() + ANY);
      else if (PLACE.matcher(rest).lookingAt() && target(rest, false, false)) out.add(m.group());
    }
    return out;
  }

  /** 파일 이름 뒤(rest)의 말이 그 파일을 고친다는 것인가. more 면 뒤에 다른 파일 이름이 있다. */
  private static boolean target(String rest, boolean label, boolean more) {
    if (OTHER.matcher(rest).lookingAt()) return false;
    if (HERE.matcher(rest).lookingAt()) return true;
    Matcher v = VERB.matcher(rest);
    boolean verb = v.find();
    if (verb && v.group(1) != null) return false;
    if (LABEL.matcher(rest.replaceFirst("[.!?]\\s*$", "")).lookingAt()) return true;
    if (verb) return v.group(2) == null && (v.group(3) == null || !more);
    return label && !WHEN.matcher(rest).find();
  }

  /** 「order.js 의 fetchOrders 응답을 …」 처럼, 그 파일이 내보내는 것을 쓰기만 하는 코드인가. */
  private static boolean calls(String file, String rest, String code, List<AnswerWhole.Source> sources) {
    Matcher owns = OWNS.matcher(rest);
    if (!owns.lookingAt() || !word(code, owns.group(1)) || FrontCheck.units(piece(file), code).stream().anyMatch(u -> u.name().equals(owns.group(1)))) return false;
    return sources.stream().anyMatch(s -> s.path() != null && at(s.path(), file) && exports(s.text(), owns.group(1)));
  }

  private static boolean exports(String text, String name) { return Pattern.compile("(?m)^[ \\t]*export\\b[^\\n=(]*(?<![\\w$])" + Pattern.quote(name) + "(?![\\w$])").matcher(text).find(); }

  private static boolean word(String text, String name) { return text.contains(name) && Pattern.compile("(?<![\\w$])" + Pattern.quote(name) + "(?![\\w$])").matcher(text).find(); }

  /** 바로 위 문장이 s 가 아닌 곳에 넣으라고 했는가. */
  private static boolean away(String near, AnswerWhole.Source s, String code) {
    for (Matcher m = AWAY.matcher(near); m.find(); ) {
      if (m.group(1) != null && SHARED_FILE.matcher(s.path()).find() || m.group(2) != null && POPUP_FILE.matcher(s.name()).find()) continue;
      if (m.group(4) != null && FrontCheck.units("a.ts", code).stream().allMatch(u -> u.block() >= 0 || shape(code, u) == Shape.DECLARED)) continue;
      if (target(near.substring(m.end()).lines().findFirst().orElse(""), false, false)) return true;
    }
    return false;
  }

  /**
   * code 를 넣을 파일과 바꿀 것들. 파일을 하나로 정할 수 없거나 자리를 찾지 못하면 null.
   * 파일은 코드로 먼저 정한다: 통째로 다시 쓴 파일, 그 함수 · 블록이 있는 파일. 글이 짚은 파일(file)이 아니면 넣지 않는다.
   * 어디에도 없는 것은 글이 짚은 파일, 없으면 답의 다른 코드가 고친 파일(homes)에 새로 넣는다. 다른 파일에 있는 이름은 새로 넣지 않는다.
   */
  private static @Nullable Fit changes(String code, boolean plain, Said said, List<AnswerWhole.Source> all, Map<String, String> homes, Map<String, String> wholes, String talk) {
    List<AnswerWhole.Source> sources = new ArrayList<>();
    for (AnswerWhole.Source s : all) if (s.path() != null && FrontCheck.reads(s.name()) && sources.stream().noneMatch(o -> o.path().equals(s.path()))) sources.add(s);
    String word = said.file != null ? said.file : said.under;
    // 확장자 없이 적은 이름이 받은 파일이 아니면 새로 넣지만 않는다.
    boolean known = word == null || word.contains(".") || sources.stream().anyMatch(s -> at(s.path(), word));
    String file = known ? said.file : null;
    String under = known ? said.under : null;
    List<AnswerWhole.Source> full = sources.stream().filter(s -> (file == null || at(s.path(), file)) && AnswerWhole.wholeFile(s.name(), s.text(), code, talk)).toList();
    AnswerWhole.Source rewritten = full.isEmpty() ? null : closest(full, code, 1);
    wholes.put(code.strip(), rewritten == null ? null : rewritten.path());
    boolean imports = IMPORT.matcher(code).find() && flat(IMPORT.matcher(code).replaceAll("")).isEmpty();
    Map<String, List<Change>> fits = new LinkedHashMap<>();
    // 파일에 있는 것은 하나도 없고 새 함수 · import 만 넣는 것.
    Map<String, List<Change>> adds = new LinkedHashMap<>();
    Set<String> done = new LinkedHashSet<>();
    Set<String> owners = new LinkedHashSet<>();
    for (AnswerWhole.Source s : rewritten == null ? sources : List.of(rewritten)) {
      boolean mine = file != null && at(s.path(), file);
      // 어느 파일인지 적은 주석은 넣지 않는다.
      String body = code.replaceAll("(?m)^[ \\t]*(?://|<!--|<%--|/\\*)[^\\n]*" + Pattern.quote(s.name()) + "[^\\n]*\\n", "");
      boolean parts = section(s.name()).matcher(body).find();
      // 통째로 다시 쓴 파일에 없는 함수는 지우거나 이름을 바꾼 것이다. 첫 줄이 다르면 넣을 수 있는 만큼 원본에 넣는다.
      boolean whole = s == rewritten;
      boolean top = whole && AnswerWhole.sameHead(s.text(), code);
      if (!whole && !parts && (file == null || mine) && AnswerWhole.sameHead(s.text(), code) && unsure(s.name(), s.text(), code, talk)) return null;
      boolean room = known && !said.shows && (file != null ? mine : under != null ? at(s.path(), under) : homes.containsKey(s.path())) && !away(said.near, s, code) && !(imports && homes.size() > 1 && !uses(s.text(), code));
      List<Change> c = top && !parts && !all(s.name(), s.text(), body) ? null : parts ? sections(s.name(), s.text(), body, top, false, talk) : members(s.name(), s.text(), body, false);
      if (c != null && !c.isEmpty()) fits.put(s.path(), c);
      else if (c != null || whole || imports && contains(s.text(), code)) done.add(s.path());
      else if (room && (c = parts ? sections(s.name(), s.text(), body, top, true, talk) : members(s.name(), s.text(), body, true)) != null) adds.put(s.path(), c);
      if (defines(s, body, parts, file == null)) owners.add(s.path());
    }
    if (file != null) {
      // 글에 없는 다른 파일의 함수를 조금 고친 것이면 파일을 잘못 적은 것이다.
      for (AnswerWhole.Source s : sources) {
        if (!fits.containsKey(s.path()) || at(s.path(), file) || AnswerWhole.mentioned(said.all, s.name())) continue;
        Set<String> own = own(code);
        long here = kept(s, own);
        if (here >= OWN_LINES && here * OWN_SHARE >= own.size() * (OWN_SHARE - 1) && sources.stream().filter(o -> at(o.path(), file)).allMatch(o -> kept(o, own) * CLEAR < here)) return null;
      }
      fits.keySet().removeIf(p -> !at(p, file));
      done.removeIf(p -> !at(p, file));
    }
    else if (under != null && fits.size() + done.size() > 1 && (fits.keySet().stream().anyMatch(p -> at(p, under)) || done.stream().anyMatch(p -> at(p, under)))) {
      fits.keySet().removeIf(p -> !at(p, under));
      done.removeIf(p -> !at(p, under));
    }
    // 다른 파일에 이미 있는 import 는 이 파일이 그 이름을 쓸 때만 더 넣는다.
    if (imports && !done.isEmpty()) adds.keySet().removeIf(p -> !uses(text(sources, p), code));
    if (!done.isEmpty() && (fits.isEmpty() || file == null) && !(imports && !adds.isEmpty())) return new Fit(done.iterator().next(), List.of());
    if (fits.size() > 1) fits.keySet().retainAll(tie(fits.keySet(), sources, code, said.all));
    if (fits.size() == 1) return new Fit(fits.keySet().iterator().next(), fits.values().iterator().next());
    if (fits.isEmpty() && adds.size() == 1 && adds.keySet().containsAll(owners)) return new Fit(adds.keySet().iterator().next(), adds.values().iterator().next());
    // 원본에 그대로 있거나 보기로 적은 것, 코드가 아닌 것은 알리지 않는다.
    boolean shown = sources.isEmpty() || SHOWS.matcher(said.near).find() || plain && owners.isEmpty() && !code.stripLeading().startsWith("<") || sources.stream().anyMatch(s -> (file == null || at(s.path(), file)) && has(s.text(), code));
    return fits.isEmpty() && shown ? new Fit(null, List.of()) : null;
  }

  /** 이보다 짧은 줄과 태그 이름뿐인 줄은 여러 파일에 있다. */
  private static final int OWN_LINE = 12;
  private static final Pattern BARE = Pattern.compile("</?[\\w-]+(?: (?:setup|scoped|lang=\"\\w+\"))*\\s*/?>");
  /** 가장 많이 남은 파일의 줄이 다음 파일의 이만큼은 넘어야 그 파일의 블록으로 본다. */
  private static final int CLEAR = 2;

  /** 다른 파일의 코드로 보는 줄 수와 몫: 세 줄 이상이고 네 줄에 세 줄은 그 파일에 있다. */
  private static final int OWN_LINES = 3;
  private static final int OWN_SHARE = 4;

  /** code 에서 어느 파일의 것인지 알 수 있는 줄. */
  private static Set<String> own(String code) { return code.lines().map(String::strip).filter(l -> l.length() >= OWN_LINE && !BARE.matcher(l).matches()).collect(Collectors.toSet()); }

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

  /** 여러 파일에 들어가는 코드의 파일: 그 줄이 남아 있는 파일, 없으면 글에 이름이 나온 하나뿐인 파일. */
  private static Set<String> tie(Set<String> paths, List<AnswerWhole.Source> sources, String code, String told) {
    List<AnswerWhole.Source> some = sources.stream().filter(s -> paths.contains(s.path())).toList();
    AnswerWhole.Source near = closest(some, code, CLEAR);
    if (near != null) return Set.of(near.path());
    Set<String> named = new HashSet<>();
    for (AnswerWhole.Source s : some) if (AnswerWhole.mentioned(told, s.name())) named.add(s.path());
    return named.size() == 1 ? named : paths;
  }

  /** code 의 import 가 text 에 다 있는가. */
  private static boolean contains(String text, String code) { return IMPORT.matcher(code).results().allMatch(i -> has(text, i.group().strip().replaceAll(";$", ""))); }

  /** text 가 code 의 import 로 받는 이름을 쓰는가. 화면에는 order-popup 으로도 쓴다. */
  private static boolean uses(String text, String code) {
    String rest = IMPORT.matcher(text).replaceAll("");
    for (Matcher i = IMPORT.matcher(code); i.find(); ) for (String n : read(i.group()).all) if (word(rest, n) || rest.contains("<" + n.replaceAll("(?<=[a-z0-9])(?=[A-Z])", "-").toLowerCase())) return true;
    return false;
  }

  /** 제목에 컴포넌트 이름만 적었을 때 붙이는 확장자. */
  private static final String ANY = ".*";

  /** 답에 적은 파일 이름(확장자가 없으면 컴포넌트 이름)이 이 경로인가. index.js 처럼 흔한 이름은 폴더까지 적었으면 바로 위 폴더도 같아야 한다. */
  private static boolean at(String path, String file) {
    String[] a = path.replace('\\', '/').split("/");
    String[] b = file.split("/");
    if (!b[b.length - 1].contains(".") || file.endsWith(ANY)) return a[a.length - 1].replaceFirst("\\.[^.]*$", "").equals(b[b.length - 1].replace(ANY, ""));
    if (!a[a.length - 1].equals(b[b.length - 1])) return false;
    return b.length < 2 || a.length < 2 || !b[b.length - 1].startsWith("index.") || !b[b.length - 2].matches("[\\w$-]+") || b[b.length - 2].equals(a[a.length - 2]);
  }

  private static final Pattern DECLARATION = Pattern.compile("\\b(?:const|let|var|function|class)\\s++([A-Za-z_$][\\w$]*+)");

  /** code 가 쓴 함수 · 선언이 이 파일에 있는가. deep 이면 함수 안에서 선언한 것도 본다. created 처럼 어느 화면에나 있는 것은 뺀다. */
  private static boolean defines(AnswerWhole.Source s, String code, boolean parts, boolean deep) {
    Set<String> names = new HashSet<>();
    StringBuilder script = new StringBuilder();
    if (parts) for (Matcher m = section(s.name()).matcher(code); m.find(); ) if (m.group(1).equalsIgnoreCase("script")) script.append(inner(m.group())).append('\n');
    String text = parts ? script.toString() : code;
    for (FrontCheck.Unit u : FrontCheck.units(piece(s.name()), text)) if ((u.block() < 0 || !u.key().isEmpty()) && !HOOKS.contains(u.name())) names.add(u.name());
    if (names.isEmpty()) return false;
    for (FrontCheck.Unit u : FrontCheck.units(s.name(), s.text())) if (names.contains(u.name())) return true;
    return deep && DECLARATION.matcher(s.text()).results().anyMatch(d -> names.contains(d.group(1)));
  }

  /** 답이 빠뜨려도 원본의 여는 태그에서 살리는 것. setup 은 export default 로 고쳐 쓴 답이면 뺀 것이 맞다. */
  private static final Pattern LANG = Pattern.compile("(?i)\\s+(lang)\\s*=\\s*(?:\"[^\"]*\"|'[^']*')|\\s+(setup)(?=[\\s>])");

  /** template · script · style 을 쓴 답. 놓을 자리를 모르면 null, 파일을 통째로(whole) 쓴 것이면 빈 목록. room 은 members 와 같다. */
  private static @Nullable List<Change> sections(String name, String text, String code, boolean whole, boolean room, String talk) {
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
      if (at < 0 || lone && !room) return null;
      used.add(at);
      String was = inner(had.get(at));
      String inner = inner(now.group());
      if (script && has(was, inner)) continue;
      boolean elided = AiEdits.omitted(was, inner);
      // 「나머지는 그대로」 만 적은 블록은 고칠 것이 없다.
      if (elided && NOTES.matcher(inner).replaceAll("").isBlank()) continue;
      if (script && (elided || lone || !whole(name, was, inner, talk) || IMPORT.matcher(was).find() && !IMPORT.matcher(inner).find())) {
        List<Change> some = !elided && unsure(piece(name), was, inner, talk) ? null : members(name, text, inner, room);
        if (some == null) return null;
        out.addAll(some);
      }
      else if (elided || !script && !(now.group(1).equalsIgnoreCase("style") ? kept(was, inner) : tagged(was, inner))) return null;
      else {
        String tag = tag(now.group());
        for (Matcher lang = LANG.matcher(tag(had.get(at))); lang.find(); ) {
          boolean has = LANG.matcher(tag).results().anyMatch(t -> java.util.Objects.equals(t.group(1), lang.group(1)));
          if (!has && (lang.group(1) != null || !EXPORTS.matcher(inner).find())) tag = tag.substring(0, tag.length() - 1) + lang.group() + ">";
        }
        out.add(new Change(had.get(at), tag + now.group().substring(tag(now.group()).length())));
      }
    }
    boolean rest = NOTES.matcher(section.matcher(code).replaceAll("")).replaceAll("").isBlank();
    out.removeIf(c -> c.was.equals(c.to));
    return whole && used.size() == had.size() ? List.of() : rest ? out : null;
  }

  private static final Pattern SRC = Pattern.compile("(?i)\\bsrc\\s*=");
  /** 여는 태그만 같고 같은 함수가 하나도 없으면 이보다 작다. */
  private static final int SAME_NAME = 2;

  private static String tag(String block) { return block.substring(0, block.indexOf('>') + 1); }

  /** 블록을 통째로 다시 쓴 것인가: 원래 있던 함수 · 선언이 다 있고, 그 밖의 줄도 거의 남아 있다. */
  private static boolean whole(String name, String was, String now, String talk) {
    if (!all(piece(name), was, now) && !drops(talk, missing(piece(name), was, now))) return false;
    StringBuilder rest = new StringBuilder(was);
    for (FrontCheck.Unit u : FrontCheck.units(piece(name), was)) for (int k = u.from(); k < u.to(); k++) if (rest.charAt(k) != '\n') rest.setCharAt(k, ' ');
    return kept(IMPORT.matcher(rest).replaceAll(""), now);
  }

  /** was 의 줄이 절반은 now 에 남아 있는가. */
  static boolean kept(String was, String now) {
    List<String> lines = NOTES.matcher(was).replaceAll("").lines().map(String::strip).filter(l -> l.matches(".*\\w.*")).toList();
    Set<String> has = new java.util.HashSet<>(now.lines().map(String::strip).toList());
    return lines.stream().filter(has::contains).count() * 2 >= lines.size();
  }

  private static final Pattern TAG = Pattern.compile("<[A-Za-z][\\w.-]*");

  /** was 의 태그가 절반은 now 에 남아 있는가. 넣을 태그만 적은 template 을 거른다. */
  private static boolean tagged(String was, String now) {
    List<String> left = TAG.matcher(now).results().map(t -> t.group()).collect(Collectors.toCollection(ArrayList::new));
    List<String> tags = TAG.matcher(NOTES.matcher(was).replaceAll("")).results().map(t -> t.group()).toList();
    return tags.stream().filter(left::remove).count() * 2 >= tags.size();
  }

  /** code 가 함수 · 선언 하나만 없고 새것도 없이 text 를 다 쓴 글이면 그 하나의 이름. */
  private static @Nullable String missing(String name, String text, String code) {
    Set<String> has = new LinkedHashSet<>();
    Set<String> had = new LinkedHashSet<>();
    List<FrontCheck.Unit> old = FrontCheck.units(name, text);
    for (FrontCheck.Unit u : old) had.add(u.name());
    for (FrontCheck.Unit u : FrontCheck.units(piece(name), code)) if (!had.contains(u.name()) && (u.block() < 0 || !u.key().isEmpty())) return null; else has.add(u.name());
    FrontCheck.Unit gone = null;
    for (FrontCheck.Unit u : old) {
      if (has.contains(u.name()) || gone != null && u.from() < gone.to()) continue;
      if (gone != null) return null;
      gone = u;
    }
    return gone == null || !AnswerLoss.paired(code) ? null : gone.name();
  }

  /** 지우라는 말. 「삭제 버튼」 은 아니다. */
  private static final String DROP = "(?:삭제|제거|빼[고줘기]|뺀다|지우|지워|지운|없애|없앤)(?! ?(?:버튼|기능|API|메서드|함수))";
  private static final Pattern DROPS = Pattern.compile(DROP);

  /** talk 에서 name 을 지우라고 했는가. */
  private static boolean drops(String talk, @Nullable String name) { return name != null && Pattern.compile("(?<![\\w$])" + Pattern.quote(name) + "(?![\\w$])[^\\n.]{0,30}" + DROP).matcher(talk).find(); }

  /** 무엇을 지우라고 했고 함수 하나만 빠졌는데 그것을 지우라는 말인지 모르는가. */
  private static boolean unsure(String name, String text, String code, String talk) {
    if (!DROPS.matcher(talk).find()) return false;
    String gone = missing(name, text, code);
    return gone != null && !drops(talk, gone);
  }

  /** 두 블록에 다 있는 함수 · 선언의 수. 여는 태그까지 같으면 하나 더. */
  private static int shared(String name, String a, String b) {
    Set<String> names = new LinkedHashSet<>();
    for (FrontCheck.Unit u : FrontCheck.units(piece(name), inner(a))) names.add(u.name());
    Set<String> has = new LinkedHashSet<>();
    for (FrontCheck.Unit u : FrontCheck.units(piece(name), inner(b))) has.add(u.name());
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
    if (PAGE.matcher(name).find()) return has(code, text.strip().substring(text.strip().lastIndexOf('\n') + 1));
    if (EXPORTS.matcher(text).find() && !EXPORTS.matcher(code).find()) return false;
    String last = null;
    for (FrontCheck.Unit u : FrontCheck.units(name, text)) if (u.block() < 0) last = u.name();
    String end = last;
    return end == null || FrontCheck.units(piece(name), code).stream().anyMatch(u -> u.name().equals(end)) || AnswerWhole.sameHead(text, code) && drops(talk, missing(name, text, code));
  }

  private static final Pattern PAGE = Pattern.compile("(?i)\\.(?:vue|svelte|jspf?|html?)$");

  /** 원본의 함수 · 선언이 code 에 모두 있는가. */
  private static boolean all(String name, String text, String code) {
    Set<String> has = new LinkedHashSet<>();
    for (FrontCheck.Unit u : FrontCheck.units(piece(name), code)) has.add(u.name());
    for (FrontCheck.Unit u : FrontCheck.units(name, text)) if (!has.contains(u.name())) return false;
    return true;
  }

  /** code 에 쓴 함수 · 선언을 원본의 같은 것 자리에. 놓을 자리를 알 수 없는 것이 있으면 null. room 이면 이 파일의 것이 확실해, 옆에 쓴 것이 없는 새 함수 · import 도 넣는다. */
  private static @Nullable List<Change> members(String name, String text, String code, boolean room) {
    List<FrontCheck.Unit> now = new ArrayList<>(FrontCheck.units(piece(name), code));
    for (FrontCheck.Unit u : FrontCheck.locals(piece(name), code)) if (u.sure()) now.add(u);
    now.sort(Comparator.comparingInt(FrontCheck.Unit::from).thenComparingInt(u -> -u.to()));
    List<FrontCheck.Unit> old = FrontCheck.units(name, text);
    List<FrontCheck.Unit> every = new ArrayList<>(old);
    for (FrontCheck.Unit l : FrontCheck.locals(name, text)) if (old.stream().noneMatch(o -> o.name().equals(l.name()) && o.from() < l.to() && l.from() < o.to())) every.add(l);
    // 답에 쓴 차례. 값은 원본의 같은 것이고 새 것이면 null.
    Map<FrontCheck.Unit, FrontCheck.Unit> said = new LinkedHashMap<>();
    StringBuilder rest = new StringBuilder();
    int from = 0;
    for (FrontCheck.Unit u : now) {
      // 앞의 것 안에 든 것이다.
      if (u.from() < from) continue;
      List<FrontCheck.Unit> found = same(old, every, now, u, text, code);
      if (found == null) return null;
      FrontCheck.Unit was = found.isEmpty() ? null : found.get(0);
      String body = body(code, u);
      boolean elided = was == null ? AiEdits.elided(text, body) : AiEdits.omitted(body(text, was), body);
      // 클래스 · 컴포넌트를 줄여 썼으면 껍데기는 두고 안에 쓴 것만 본다.
      if (was != null && wraps(old, now, was, u, elided, text, body)) continue;
      if (elided) return null;
      rest.append(code, from, u.from()).append("\n\0\n");
      from = u.to();
      // 똑같은 것이 여러 곳에 있거나 다른 함수 안에 있으면 고칠 것이 없다.
      if (found.size() > 1 || was != null && !was.sure()) continue;
      if (was != null && (said.containsValue(was) || !alike(code, u, text, was) || shape(text, was) == Shape.DECLARED && early(name, text, code, u, was))) return null;
      said.put(u, was);
    }
    rest.append(code.substring(from));
    // 함수 · 선언이 아닌 줄은 원본에 이어서 그대로 있어야 한다. methods: { 처럼 감싸는 줄은 있기만 하면 된다.
    String all = flat(text);
    String other = IMPORT.matcher(rest).replaceAll("").lines().map(l -> AiEdits.elided(text, l) ? "\0" : l).collect(Collectors.joining("\n"));
    for (String part : other.split("\0")) {
      if (all.contains(flat(part))) continue;
      for (String line : NOTES.matcher(part).replaceAll("").split("\n")) if (!flat(line).isEmpty() && !(AROUND.matcher(line).matches() && all.contains(flat(line)))) return null;
    }

    // 원본에 없는 것은 같은 블록에 쓴 앞의 것 뒤에, 맨 앞이면 다음 것 앞에 넣는다.
    Map<FrontCheck.Unit, List<FrontCheck.Unit>> ahead = new HashMap<>();
    Map<FrontCheck.Unit, List<FrontCheck.Unit>> behind = new HashMap<>();
    Map<FrontCheck.Unit, FrontCheck.Unit> to = new TreeMap<>(Comparator.comparingInt(FrontCheck.Unit::from).thenComparingInt(FrontCheck.Unit::to));
    Map<Integer, FrontCheck.Unit> last = new HashMap<>();
    Map<Integer, FrontCheck.Unit> next = new HashMap<>();
    for (Map.Entry<FrontCheck.Unit, FrontCheck.Unit> e : said.entrySet()) if (e.getValue() != null) next.putIfAbsent(e.getKey().block(), e.getValue());
    boolean options = old.stream().anyMatch(o -> SECTIONS.contains(o.key()));
    boolean hooks = !PAGE.matcher(name).find() && !components(text, old).isEmpty();
    Map<Integer, Set<String>> scopes = null;
    for (Map.Entry<FrontCheck.Unit, FrontCheck.Unit> e : said.entrySet()) {
      FrontCheck.Unit u = e.getKey();
      if (e.getValue() != null) {
        last.put(u.block(), e.getValue());
        to.put(e.getValue(), u);
        continue;
      }
      FrontCheck.Unit near = last.getOrDefault(u.block(), next.get(u.block()));
      String key = u.key();
      if (options && fits(code, u, FrontCheck.Place.OBJECT) && (u.block() < 0 || key.equals(FrontCheck.OPTIONS))) {
        // methods 를 빠뜨리고 쓴 답이다. created 같은 것만 어디에 넣을지 안다.
        if (HOOKS.contains(u.name())) key = FrontCheck.OPTIONS;
        else if (near == null || !key.isEmpty() || !near.key().equals(METHODS)) {
          if (!room || !key.isEmpty() || GETTER.matcher(body(code, u)).matches() || Pattern.compile("(?m)^[ \\t]*['\"]?" + Pattern.quote(u.name()) + "['\"]?\\s*:|\\bthis\\." + Pattern.quote(u.name()) + "(?![\\w$(])").matcher(text).find()) return null;
          key = METHODS;
        }
      }
      // 파일 맨 위에서는 훅을 쓸 수 없고, 다른 컴포넌트가 만든 이름도 보이지 않는다.
      boolean inside = near != null && key.isEmpty() && shape(code, u) == Shape.DECLARED;
      if (inside && scopes == null) scopes = scopes(name, text, old, every);
      inside = inside && (hooks && near.block() < 0 && HOOK.matcher(u.head()).matches() || hidden(name, body(code, u), near, scopes));
      if (inside && near.block() >= 0) return null;
      boolean beside = near != null && !inside && (key.isEmpty() || key.equals(near.key()));
      if (!beside) near = (room || inside) && key.isEmpty() ? home(name, text, code, u, old, every) : end(old, key);
      if (near == null || !fits(code, u, near.place()) || twice(text, near, u.name()) || renamed(text, code, u, old)) return null;
      // 값과, 고친 함수가 부르는 const 함수는 먼저 실행되는 문장보다 위에 있어야 한다.
      if (beside && shape(code, u) == Shape.DECLARED && !HOISTED.matcher(body(code, u)).matches() && (!function(u) || said.entrySet().stream().anyMatch(o -> o.getValue() != null && word(body(code, o.getKey()), u.name())))) {
        FrontCheck.Unit value = value(text, code, u, near, every, false);
        beside = value == near;
        near = value;
      }
      (!beside || last.containsKey(u.block()) ? behind : ahead).computeIfAbsent(near, x -> new ArrayList<>()).add(u);
      to.putIfAbsent(near, null);
    }
    if (to.isEmpty()) return room && IMPORT.matcher(code).find() ? imports(text, code) : null;
    List<Change> out = new ArrayList<>();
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
    out.removeIf(c -> c.was.equals(c.to));
    List<Change> imports = imports(text, code);
    if (imports == null) return null;
    // 첫 import 는 맨 위 선언의 원래 줄로 자리를 찾는다.
    out.addAll(0, imports);
    return out;
  }

  private static final Pattern AROUND = Pattern.compile("\\s*(?:[})\\]].*|.*[{(\\[]\\s*)");

  /** 주석 · 빈칸 · 쉼표 · 세미콜론을 뺀 글. */
  private static String flat(String text) { return NOTES.matcher(text).replaceAll("").replaceAll("[\\s,;]+", ""); }

  private static final String METHODS = "methods";
  private static final Set<String> SECTIONS = Set.of(METHODS, "computed", "watch", "filters", "mutations", "actions", "getters");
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
    if (one == null || !one.sure()) return null;
    // let a = 1, b = 2 의 b 만 쓴 답이면 a 가 없어진다.
    for (FrontCheck.Unit o : old) if (o.from() == one.from() && o.to() < one.to() && now.stream().noneMatch(n -> n.name().equals(o.name()))) return null;
    return List.of(one);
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
  /** 컴포넌트 · setup 에서 다른 것을 앞서 부르지 않고 만드는 값. */
  private static final Pattern MAKES = Pattern.compile("\\{?(?:computed|ref|reactive|shallowRef|use(?:State|Ref|Memo|Callback|Reducer))");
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
    if (shape(code, u) != Shape.DECLARED || old.stream().anyMatch(o -> o.name().equals("setup")) || COMPONENT.matcher(u.name()).matches() || IMPORT.matcher(text).results().anyMatch(i -> word(i.group(), u.name()))) return null;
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
      if (!components.isEmpty()) {
        // 컴포넌트가 하나면 그 안에 바로 든 함수들 뒤.
        int block = exported || components.size() > 1 || components.get(0).name().startsWith("use") ? -1 : FrontCheck.body(name, text, components.get(0).name());
        if (block < 0) return null;
        state = true;
        all = old.stream().filter(o -> o.block() == block).toList();
      }
    }
    if (all.isEmpty() || !function && !(state && MAKES.matcher(u.head()).matches()) || SERVER_END.matcher(after).find()) return null;
    FrontCheck.Unit near = all.get(all.size() - 1);
    // 이미 return 한 뒤이거나, 뒤에서 만드는 것을 바로 쓰는 값이거나, 앞에서 벌써 쓴 이름이다.
    if (near.block() >= 0 && Pattern.compile("(?m)^" + Pattern.quote(AiEdits.indentAt(text, near.from())) + "return\\b").matcher(text.substring(near.block(), near.from())).find()) return null;
    if (!function && every.stream().anyMatch(o -> o.from() > near.to() && o.block() == near.block() && word(body(code, u), o.name()))) return null;
    if (early(name, text, code, u, near)) return null;
    return function ? near : value(text, code, u, near, every, true);
  }

  private static boolean function(FrontCheck.Unit u) { return u.head().equals(FrontCheck.FUNCTION); }

  /** 파일 맨 위의 컴포넌트와 use… 함수. */
  private static List<FrontCheck.Unit> components(String text, List<FrontCheck.Unit> old) { return old.stream().filter(o -> o.block() < 0 && COMPONENT.matcher(o.name()).matches() && RUNS.matcher(body(text, o)).find()).toList(); }

  private static final Pattern HOOK = Pattern.compile("\\{?use[A-Z].*");
  /** 함수의 파라미터들. */
  private static final Pattern PARAMETERS = Pattern.compile("(?<!\\b(?:if|for|while|switch|catch)\\s?)\\(([^()]*+)\\)\\s*+(?::[^{}()=]*+)?(?:=>|\\{)|([\\w$]++)\\s*+=>");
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
      for (Matcher m = PARAMETERS.matcher(head); m.find(); ) if (head.substring(m.end()).strip().length() <= 1) words(m.group(1) == null ? m.group(2) : m.group(1), b.getValue());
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
    for (Matcher m = PARAMETERS.matcher(body); m.find(); ) words(m.group(1) == null ? m.group(2) : m.group(1), seen);
    for (Matcher m = ASSIGNED.matcher(body); m.find(); ) seen.add(m.group(1));
    for (Matcher m = DESTRUCTURED.matcher(body); m.find(); ) words(m.group(1), seen);
    for (Matcher m = ROOT.matcher(QUOTED.matcher(body).replaceAll(" ")); m.find(); ) {
      String word = m.group();
      if (!seen.contains(word) && scopes.values().stream().anyMatch(b -> b.contains(word))) return true;
    }
    return false;
  }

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
    return WORD.matcher(NOTES.matcher(rest).replaceAll("")).find();
  }

  /** 원본에 있던 함수를 이름만 바꾼 것인가. 답에 옛 이름이 없으면 새로 넣는 것이 아니다. */
  private static boolean renamed(String text, String code, FrontCheck.Unit u, List<FrontCheck.Unit> old) {
    if (!function(u)) return false;
    String is = bare(body(code, u)).replace(u.name(), "");
    return old.stream().anyMatch(o -> !HOOKS.contains(o.name()) && bare(body(text, o)).replace(o.name(), "").equals(is) && !word(code, o.name()));
  }

  private static final Pattern SETUP = Pattern.compile("(?i)\\ssetup(?=[\\s>=])");
  private static final Pattern HOISTED = Pattern.compile("(?:export\\s+(?:default\\s+)?)?(?:async\\s+)?function\\b.*", Pattern.DOTALL);

  /** u 를 at 자리에 두면 만들기 전에 쓰게 되는가. function 으로 쓴 것은 앞에서 써도 된다. */
  private static boolean early(String name, String text, String code, FrontCheck.Unit u, FrontCheck.Unit at) {
    if (HOISTED.matcher(body(code, u)).matches() || at.name().equals(u.name()) && !HOISTED.matcher(body(text, at)).matches()) return false;
    return FrontCheck.early(name, text, u.name(), at.from());
  }

  /** near 와 같은 블록에 name 이 이미 있는가. 함수가 아닌 프로퍼티도 본다. */
  private static boolean twice(String text, FrontCheck.Unit near, String name) {
    if (near.place() == FrontCheck.Place.CODE) return false;
    return Pattern.compile("(?m)^" + Pattern.quote(AiEdits.indentAt(text, near.from())) + "(?:async\\s+)?['\"]?" + Pattern.quote(name) + "['\"]?\\s*[:(=]").matcher(text).find();
  }

  /** 함수 뒤에 이만큼만 있으면 그 뒤에 새 함수를 넣을 수 있다. */
  private static final Pattern TAIL = Pattern.compile("[,;]?\\s*(?://.*|/\\*.*\\*/)?\\s*");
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
  private static String bare(String body) { return body.strip().replaceFirst("\\Aexport\\s+(?:default\\s+)?", "").replaceFirst(";\\z", "").replaceAll("\\s+", ""); }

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

  /** 원본에 없는 import 들. 같은 파일의 것은 합치고, 같은 이름을 다른 파일에서 가져오면 그 줄을 바꾼다. 놓을 자리가 없으면 null. */
  private static @Nullable List<Change> imports(String text, String code) {
    Map<String, String> lines = new LinkedHashMap<>();
    Matcher i = IMPORT.matcher(text);
    while (i.find()) lines.putIfAbsent(i.group(), i.group());
    List<String> fresh = new ArrayList<>();
    i = IMPORT.matcher(code);
    while (i.find()) {
      String one = i.group().strip();
      if (has(text, one.replaceAll(";$", ""))) continue;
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

  private static boolean has(String text, String line) { return text.replaceAll("\\s+", "").contains(line.replaceAll("\\s+", "")); }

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
