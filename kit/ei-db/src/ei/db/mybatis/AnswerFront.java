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
  private static final Set<String> LANGS = Set.of("", "vue", "js", "ts", "mjs", "cjs", "html");
  private static final Pattern SECTION = Pattern.compile("(?is)^<(template|script|style)\\b[^>]*>.*?^</\\1>", Pattern.MULTILINE);
  private static final Pattern IMPORT = Pattern.compile("(?m)^[ \\t]*import\\b[^;'\"\\n]*(?:\\{[^}]*}[^;'\"\\n]*)?(?:from\\s*)?['\"][^'\"\\n]+['\"][ \\t]*;?[ \\t]*$");
  private static final Pattern SCRIPT_OPEN = Pattern.compile("(?im)^<script\\b[^>]*>[ \\t]*$");
  private static final Pattern NOTES = Pattern.compile("(?s)/\\*.*?\\*/|<!--.*?-->|(?m)^[ \\t]*//[^\\n]*$");
  private static final Pattern NOTE_HEAD = Pattern.compile("\\A(?:[ \\t]*(?://[^\\n]*|/\\*(?s:.*?)\\*/)[ \\t]*\\n)+");
  private static final String TS = "a.ts";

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
      List<Change> c = SECTION.matcher(body).find() ? sections(s.name(), s.text(), body) : members(s.name(), s.text(), body);
      if (!c.isEmpty()) fits.put(s.path(), c);
    }
    if (fits.size() > 1) fits.keySet().retainAll(named);
    return fits.size() == 1 ? fits.values().iterator().next() : List.of();
  }

  /** template · script · style 가운데 일부만 쓴 답. 셋 다 있으면 파일을 통째로 쓴 것이다. */
  private static List<Change> sections(String name, String text, String code) {
    List<String> had = new ArrayList<>();
    List<Integer> used = new ArrayList<>();
    Matcher m = SECTION.matcher(text);
    while (m.find()) had.add(m.group());
    List<Change> out = new ArrayList<>();
    Matcher now = SECTION.matcher(code);
    while (now.find()) {
      int at = -1;
      for (int k = 0; k < had.size() && at < 0; k++) if (!used.contains(k) && had.get(k).toLowerCase().startsWith("<" + now.group(1).toLowerCase())) at = k;
      if (at < 0) return List.of();
      used.add(at);
      String inner = now.group().replaceAll("\\A<[^>]*>|</\\w+>\\z", "");
      List<Change> some = now.group(1).equalsIgnoreCase("script") && !all(name, text, inner) ? members(name, text, inner) : List.of();
      if (!some.isEmpty()) out.addAll(some);
      else if (!had.get(at).equals(now.group())) out.add(new Change(had.get(at), now.group()));
    }
    boolean rest = NOTES.matcher(SECTION.matcher(code).replaceAll("")).replaceAll("").isBlank();
    return rest && used.size() < had.size() ? out : List.of();
  }

  /** 원본의 함수 · 선언이 code 에 모두 있는가. */
  private static boolean all(String name, String text, String code) {
    Set<String> has = new LinkedHashSet<>();
    for (FrontCheck.Unit u : FrontCheck.units(TS, code)) has.add(u.name());
    for (FrontCheck.Unit u : FrontCheck.units(name, text)) if (!has.contains(u.name())) return false;
    return true;
  }

  private static List<Change> members(String name, String text, String code) {
    List<FrontCheck.Unit> now = FrontCheck.units(TS, code);
    List<FrontCheck.Unit> old = FrontCheck.units(name, text);
    List<Change> out = new ArrayList<>();
    StringBuilder rest = new StringBuilder();
    // 원본에 없는 것은 바로 앞의 것 뒤에, 맨 앞이면 다음 것 앞에 넣는다.
    List<FrontCheck.Unit> first = new ArrayList<>();
    // 객체 안이면 뒤에 쉼표가 있다.
    String tail = "";
    String indent = "";
    int from = 0;
    for (FrontCheck.Unit u : now) {
      // 앞의 것 안에 든 것이다.
      if (u.from() < from) continue;
      rest.append(code, from, u.from()).append('\n');
      from = u.to();
      FrontCheck.Unit was = null;
      for (FrontCheck.Unit o : old) {
        if (!o.name().equals(u.name())) continue;
        if (was != null) return List.of();
        was = o;
      }
      if (was == null) {
        if (out.isEmpty()) first.add(u);
        else out.set(out.size() - 1, new Change(out.get(out.size() - 1).was, out.get(out.size() - 1).to + "\n\n" + moved(code, u, indent) + (tail.startsWith(",") ? "," : "")));
        continue;
      }
      int line = text.indexOf('\n', was.to());
      tail = text.substring(was.to(), line < 0 ? text.length() : line);
      String before = text.substring(was.from(), was.to()) + tail;
      indent = AiEdits.indentAt(text, was.from());
      String to = moved(code, u, indent) + tail;
      Matcher note = NOTE_HEAD.matcher(before);
      if (note.find() && !NOTE_HEAD.matcher(to).find()) to = note.group() + to;
      StringBuilder ahead = new StringBuilder();
      for (FrontCheck.Unit f : first) ahead.append(moved(code, f, indent)).append(tail.startsWith(",") ? ",\n\n" : "\n\n");
      out.add(new Change(before, ahead + to));
      first.clear();
    }
    if (out.isEmpty()) return List.of();
    rest.append(code.substring(from));
    String other = NOTES.matcher(IMPORT.matcher(rest).replaceAll("")).replaceAll("").replaceAll("(?m)^[ \\t]*[,;][ \\t]*$", "");
    for (String line : other.split("\n")) if (!line.isBlank() && !line.strip().equals(",") && !line.strip().equals(";") && !has(text, line)) return List.of();
    out.removeIf(c -> c.was.equals(c.to));
    List<String> imports = new ArrayList<>();
    Matcher i = IMPORT.matcher(code);
    while (i.find()) {
      String one = i.group().strip();
      if (has(text, one.replaceAll(";$", ""))) continue;
      Matcher line = IMPORT.matcher(text);
      String same = null;
      while (line.find()) if (spec(line.group()).equals(spec(one)) && line.group().contains("{") && one.contains("{")) same = line.group();
      if (same == null) imports.add(one);
      else out.add(new Change(same, joined(same, one)));
    }
    out.removeIf(c -> c.was.equals(c.to));
    if (!imports.isEmpty()) {
      Matcher at = IMPORT.matcher(text);
      if (!at.find()) at = SCRIPT_OPEN.matcher(text);
      if (!at.reset().find()) return List.of();
      String added = String.join("\n", imports);
      int k = -1;
      for (int n = 0; n < out.size(); n++) if (out.get(n).was.equals(at.group())) k = n;
      if (k < 0) out.add(new Change(at.group(), at.group() + "\n" + added));
      else out.set(k, new Change(at.group(), out.get(k).to + "\n" + added));
    }
    return out;
  }

  /** code 의 u 를 indent 만큼 들인 글. */
  private static String moved(String code, FrontCheck.Unit u, String indent) { return indent + AiEdits.indented(code.substring(u.from(), u.to()).strip(), AiEdits.indentAt(code, u.from()), indent); }

  private static String spec(String line) { return line.strip().replaceAll("(?s)^.*(['\"])([^'\"]+)\\1;?$", "$2"); }

  /** 원본 import 의 중괄호 안에 없는 이름만 더한다. */
  private static String joined(String was, String now) {
    int end = was.indexOf('}');
    List<String> has = names(was);
    List<String> more = new ArrayList<>(names(now));
    more.removeAll(has);
    if (more.isEmpty()) return was;
    String head = was.substring(0, end).stripTrailing();
    return head + (head.endsWith(",") || has.isEmpty() ? " " : ", ") + String.join(", ", more) + was.substring(head.length(), end) + was.substring(end);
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
