package ei.db.mybatis;

import ei.db.ai.AiLinks;
import ei.db.ai.AiMarkdown;
import ei.db.front.AiEdits;
import ei.db.front.FrontCheck;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 묶음 대신 함수 · 선언 · template 을 통째로 쓴 화면 코드를, 원본의 같은 것을 바꾸는 묶음으로 만든다. IntelliJ 클래스를 쓰지 않는다.
 */
final class AnswerFront {
  private AnswerFront() {}

  private static final Pattern FENCE = Pattern.compile("(?ms)^[ \\t]*```[ \\t]*([\\w-]*)[^\\n`]*\\n(.*?)^[ \\t]*```[ \\t]*$\\n?");
  private static final Set<String> LANGS = Set.of("", "vue", "js", "ts", "mjs", "cjs", "html", "jsx", "tsx", "jsp");
  private static final Pattern SECTION = Pattern.compile("(?is)^<(template|script|style)\\b[^>]*>(?:[^\\n]*?</\\1>[ \\t]*$|.*?^</\\1>)", Pattern.MULTILINE);
  /** HTML · JSP 는 script · style 을 들여 쓴다. */
  private static final Pattern PAGE_SECTION = Pattern.compile("(?is)(?<=^[ \\t]{0,40})<(script|style)\\b[^>]*>.*?</\\1>", Pattern.MULTILINE);
  private static final Pattern IMPORT = Pattern.compile("(?m)^[ \\t]*import\\b[^;'\"\\n]*(?:\\{[^}]*}[^;'\"\\n]*)?(?:from\\s*)?['\"][^'\"\\n]+['\"][ \\t]*;?[ \\t]*$");
  private static final Pattern SCRIPT_OPEN = Pattern.compile("(?im)^<script\\b[^>]*>[ \\t]*$");
  private static final Pattern NOTES = Pattern.compile("(?s)/\\*.*?\\*/|<!--.*?-->|(?m)^[ \\t]*//[^\\n]*$");
  private static final Pattern NOTE_HEAD = Pattern.compile("\\A(?:[ \\t]*(?://[^\\n]*|/\\*(?s:.*?)\\*/)[ \\t]*\\n)+");
  /** 조각을 읽을 때의 이름: 타입스크립트는 a.ts, 화면을 함수로 쓰는 React 는 a.tsx. */
  private static String piece(String name) { return name.matches("(?i).*\\.[jt]sx") ? "a.tsx" : "a.ts"; }

  private static Pattern section(String name) { return name.matches("(?i).*\\.(?:vue|svelte)") ? SECTION : PAGE_SECTION; }

  /** 바꿀 글과 바꾼 글. */
  private record Change(String was, String to) {}

  /** fresh 는 새 파일의 코드들. 어느 파일의 것인지 모르거나 원본에 없는 것이 섞였으면 그대로 둔다. */
  static String edits(String answer, List<AnswerWhole.Source> sources, Set<String> fresh) {
    Matcher m = FENCE.matcher(answer);
    StringBuilder out = new StringBuilder();
    int from = 0;
    while (m.find()) {
      String code = m.group(2).stripTrailing();
      String lang = m.group(1).isEmpty() ? "" : AiMarkdown.extension(m.group(1));
      if (!LANGS.contains(lang) || AiEdits.marked(code) || fresh.contains(code) || fresh.contains(m.group(2))) continue;
      List<Change> all = changes(code, answer.substring(from, m.start()), sources);
      if (all.isEmpty()) continue;
      out.append(answer, from, m.start());
      for (Change c : all) out.append("<<<<<<< SEARCH\n").append(c.was).append("\n=======\n").append(c.to).append("\n>>>>>>> REPLACE\n");
      from = m.end();
    }
    return out.append(answer.substring(from)).toString();
  }

  private static List<Change> changes(String code, String told, List<AnswerWhole.Source> sources) {
    Map<String, List<Change>> fits = new LinkedHashMap<>();
    Set<String> seen = new LinkedHashSet<>();
    Set<String> named = new LinkedHashSet<>();
    String head = told + "\n" + code.lines().findFirst().orElse("");
    for (AnswerWhole.Source s : sources) {
      if (s.path() == null || !FrontCheck.reads(s.name()) || !seen.add(s.path())) continue;
      if (AnswerWhole.mentioned(head, s.name())) named.add(s.path());
      // 어느 파일인지 적은 주석은 넣지 않는다.
      String body = code.replaceAll("(?m)^[ \\t]*(?://|<!--|/\\*)[^\\n]*" + Pattern.quote(s.name()) + "[^\\n]*\\n", "");
      boolean parts = section(s.name()).matcher(body).find();
      // 통째로 다시 쓴 파일에 없는 함수는 지우거나 이름을 바꾼 것이다. 줄여 쓴 것이면 나머지는 원본대로 둔다.
      if (!parts && AnswerWhole.wholeFile(s.text(), body) && !AiEdits.elided(s.text(), body) && !all(s.name(), s.text(), body)) continue;
      List<Change> c = parts ? sections(s.name(), s.text(), body) : members(s.name(), s.text(), body);
      if (c != null && !c.isEmpty()) fits.put(s.path(), c);
    }
    if (fits.size() > 1) fits.keySet().retainAll(named);
    return fits.size() == 1 ? fits.values().iterator().next() : List.of();
  }

  /** template · script · style 가운데 일부만 쓴 답. 셋 다 있으면 파일을 통째로 쓴 것이다. */
  private static List<Change> sections(String name, String text, String code) {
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
      if (at < 0 || script && fits > 1 && most < SAME_NAME && had.stream().noneMatch(h -> has(h, now.group()))) return List.of();
      used.add(at);
      String was = inner(had.get(at));
      String inner = inner(now.group());
      if (script && has(was, inner)) continue;
      if (script ? !whole(name, was, inner) : now.group(1).equalsIgnoreCase("style") && !kept(was, inner)) {
        List<Change> some = script ? members(name, text, inner) : null;
        if (some == null) return List.of();
        out.addAll(some);
      }
      else out.add(new Change(had.get(at), now.group()));
    }
    boolean rest = NOTES.matcher(section.matcher(code).replaceAll("")).replaceAll("").isBlank();
    return rest && used.size() < had.size() ? out : List.of();
  }

  private static final Pattern SRC = Pattern.compile("(?i)\\bsrc\\s*=");
  /** 여는 태그만 같고 같은 함수가 하나도 없으면 이보다 작다. */
  private static final int SAME_NAME = 2;

  private static String tag(String block) { return block.substring(0, block.indexOf('>') + 1); }

  /** 블록을 통째로 다시 쓴 것인가: 원래 있던 함수 · 선언이 다 있고, 그 밖의 줄도 거의 남아 있다. */
  private static boolean whole(String name, String was, String now) {
    if (!all(piece(name), was, now)) return false;
    StringBuilder rest = new StringBuilder(was);
    for (FrontCheck.Unit u : FrontCheck.units(piece(name), was)) for (int k = u.from(); k < u.to(); k++) if (rest.charAt(k) != '\n') rest.setCharAt(k, ' ');
    return kept(IMPORT.matcher(rest).replaceAll(""), now);
  }

  /** was 의 줄이 절반은 now 에 남아 있는가. */
  private static boolean kept(String was, String now) {
    List<String> lines = NOTES.matcher(was).replaceAll("").lines().map(String::strip).filter(l -> l.matches(".*\\w.*")).toList();
    Set<String> has = new java.util.HashSet<>(now.lines().map(String::strip).toList());
    return lines.stream().filter(has::contains).count() * 2 >= lines.size();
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

  /** 원본의 함수 · 선언이 code 에 모두 있는가. */
  private static boolean all(String name, String text, String code) {
    Set<String> has = new LinkedHashSet<>();
    for (FrontCheck.Unit u : FrontCheck.units(piece(name), code)) has.add(u.name());
    for (FrontCheck.Unit u : FrontCheck.units(name, text)) if (!has.contains(u.name())) return false;
    return true;
  }

  /** code 에 쓴 함수 · 선언을 원본의 같은 것 자리에. 놓을 자리를 알 수 없는 것이 있으면 null. */
  private static @Nullable List<Change> members(String name, String text, String code) {
    List<FrontCheck.Unit> now = FrontCheck.units(piece(name), code);
    List<FrontCheck.Unit> old = FrontCheck.units(name, text);
    List<Change> out = new ArrayList<>();
    StringBuilder rest = new StringBuilder();
    // 원본에 없는 것은 바로 앞의 것 뒤에, 맨 앞이면 다음 것 앞에 넣는다.
    List<FrontCheck.Unit> first = new ArrayList<>();
    FrontCheck.Place place = FrontCheck.Place.CODE;
    String tail = "";
    String indent = "";
    boolean added = false;
    int from = 0;
    for (FrontCheck.Unit u : now) {
      // 앞의 것 안에 든 것이다.
      if (u.from() < from) continue;
      rest.append(code, from, u.from()).append('\n');
      from = u.to();
      FrontCheck.Unit was = null;
      for (FrontCheck.Unit o : old) {
        if (!o.name().equals(u.name())) continue;
        if (was != null) return null;
        was = o;
      }
      if (was == null) {
        if (out.isEmpty()) {
          first.add(u);
          continue;
        }
        if (!TAIL.matcher(tail).matches() || !fits(code, u, place)) return null;
        Change last = out.get(out.size() - 1);
        String to = last.to;
        // 객체의 마지막 메서드에는 쉼표가 없다.
        if (place == FrontCheck.Place.OBJECT && !tail.startsWith(",")) to = added ? to + "," : to.substring(0, to.length() - tail.length()) + "," + tail;
        out.set(out.size() - 1, new Change(last.was, to + "\n\n" + moved(code, u, indent) + (tail.startsWith(",") ? "," : "")));
        added = true;
        continue;
      }
      added = false;
      place = FrontCheck.place(name, text, was.from() + note(text.substring(was.from(), was.to())).length());
      int line = text.indexOf('\n', was.to());
      tail = text.substring(was.to(), line < 0 ? text.length() : line);
      String before = text.substring(was.from(), was.to()) + tail;
      indent = AiEdits.indentAt(text, was.from());
      // 끝 세미콜론은 원본에 있던 대로 둔다.
      String to = moved(code, u, indent).replaceFirst(";\\z", "") + (text.charAt(was.to() - 1) == ';' ? ";" : "") + tail;
      to = headed(text, before, to);
      if (note(to).isEmpty()) to = note(before) + to;
      StringBuilder ahead = new StringBuilder();
      for (FrontCheck.Unit f : first) {
        if (!fits(code, f, place)) return null;
        ahead.append(moved(code, f, indent)).append(place == FrontCheck.Place.OBJECT ? ",\n\n" : "\n\n");
      }
      out.add(new Change(before, ahead + to));
      first.clear();
    }
    if (out.isEmpty()) return null;
    rest.append(code.substring(from));
    String other = NOTES.matcher(IMPORT.matcher(rest).replaceAll("")).replaceAll("").replaceAll("(?m)^[ \\t]*[,;][ \\t]*$", "");
    for (String line : other.split("\n")) if (!line.isBlank() && !line.strip().equals(",") && !line.strip().equals(";") && !has(text, line)) return null;
    out.removeIf(c -> c.was.equals(c.to));
    List<Change> imports = imports(text, code);
    if (imports == null) return null;
    out.addAll(imports);
    return out;
  }

  /** 함수 뒤에 이만큼만 있으면 그 뒤에 새 함수를 넣을 수 있다. */
  private static final Pattern TAIL = Pattern.compile("[,;]?\\s*(?://.*|/\\*.*\\*/)?\\s*");
  private static final Pattern DECLARES = Pattern.compile("(?:export|async\\s+function|function|const|let|var|class)\\b(?!\\s*[:(]).*", Pattern.DOTALL);

  /** 새 함수 · 선언을 그 자리의 모양(객체 · 클래스의 메서드, 코드)으로 썼는가. */
  private static boolean fits(String code, FrontCheck.Unit u, FrontCheck.Place place) {
    String text = code.substring(u.from(), u.to());
    return DECLARES.matcher(text.substring(note(text).length()).strip()).matches() == (place == FrontCheck.Place.CODE);
  }

  /** 함수 위에 붙은 주석. */
  private static String note(String text) {
    Matcher m = NOTE_HEAD.matcher(text);
    return m.find() ? m.group() : "";
  }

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
      if (!at.find()) return null;
      out.add(new Change(at.group(), at.group() + "\n" + String.join("\n", fresh)));
      fresh.clear();
    }
    lines.forEach((was, now) -> {
      String to = fresh.isEmpty() ? now : now + "\n" + String.join("\n", fresh);
      fresh.clear();
      if (!to.equals(was)) out.add(new Change(was, to));
    });
    return out;
  }

  /** code 의 u 를 indent 만큼 들인 글. */
  private static String moved(String code, FrontCheck.Unit u, String indent) { return indent + AiEdits.indented(code.substring(u.from(), u.to()).strip(), AiEdits.indentAt(code, u.from()), indent); }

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
      String lang = b.lang().isEmpty() ? "" : AiMarkdown.extension(b.lang());
      if (!b.code() || AiEdits.marked(b.text()) || b.text().isBlank() || lang.isEmpty() || !(LANGS.contains(lang) || lang.equals("java") || lang.equals("xml")) || AnswerMerge.applicable(b.lang(), b.text())) continue;
      if (sources.stream().noneMatch(s -> has(s.text(), b.text()))) out.add(b.text());
    }
    return out;
  }
}
