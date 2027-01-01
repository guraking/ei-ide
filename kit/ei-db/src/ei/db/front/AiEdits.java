package ei.db.front;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BiPredicate;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * AI 가 고칠 곳만 적은 답(SEARCH / REPLACE 묶음)이나 파일 전체 답을 원래 글에 넣는다. 못 찾은 묶음은 넣지 않고 센다. IntelliJ 클래스를 쓰지 않는다.
 */
public final class AiEdits {
  private AiEdits() {}

  /** text 는 넣은 뒤의 글, applied 는 넣은 묶음 수(파일 전체 답이면 1), failed 는 자리를 못 찾거나 여러 곳이라 넣지 못한 묶음의 SEARCH 글들. */
  public record Result(String text, int applied, List<String> failed) {}

  /** AI 에게 알려 주는 답의 모양. */
  static final String FORMAT = """
      답은 [지금 글] 에서 고칠 곳만 아래 묶음으로 쓴다. 고칠 곳이 여럿이면 묶음을 여러 번 쓴다.
      <<<<<<< SEARCH
      지금 글에서 바꿀 줄들(빈칸까지 그대로, 그 자리를 찾을 만큼만)
      =======
      바꾼 줄들
      >>>>>>> REPLACE
      새로 넣을 때도 넣을 자리의 앞 줄을 SEARCH 에 적고 REPLACE 에 그 줄과 새 줄을 함께 쓴다.
      묶음마다 <<<<<<< SEARCH 줄로 시작하고, 지금 글의 줄을 먼저 적은 다음 ======= 를 쓴다.
      고칠 곳이 아닌 줄과 주석 · 태그 · 속성 · 조회 칼럼 · 별칭 · 값은 지금 글 그대로 둔다.
      고칠 것이 없으면 「그대로」 라고만 쓴다. 설명은 쓰지 않는다.
      """;

  private static final Pattern THINK = Pattern.compile("(?s)<think>.*?(?:</think>|$)");
  /** 가운데 줄은 「=======」. 더 긴 것은 소스의 주석 줄이다. */
  private static final Pattern BLOCK = Pattern.compile("(?ms)^[ \\t]*<{5,}[ \\t]*SEARCH[^\\n]*\\n(.*?)^[ \\t]*={5,9}[ \\t]*\\n(.*?)^[ \\t]*>{5,}(?:[ \\t]*REPLACE)?[^\\n]*$");
  /** 「=======」 로 바로 시작한 묶음. */
  private static final Pattern NO_SEARCH = Pattern.compile("(?ms)^[ \\t]*={5,9}[ \\t]*\\n(.*?)^(?:[ \\t]*={5,9}[ \\t]*\\n)?[ \\t]*>{5,}(?:[ \\t]*REPLACE)?[^\\n]*$");
  private static final Pattern LINE = Pattern.compile("(?m)^[ \\t]*={5,9}[ \\t]*\\n");
  /** 고칠 것이 없다는 답의 첫 줄. */
  private static final Pattern NOTHING = Pattern.compile("그대로|고칠 (?:것|곳|내용|필요)[이가은]? ?없");
  private static final Pattern FENCE = Pattern.compile("(?ms)^[ \\t]*```[^\\n]*\\n(.*?)^[ \\t]*```[ \\t]*$");
  /** 파일 전체로 보려면 원래 글의 이만큼은 되어야 한다. 조각만 보여 준 답으로 파일을 덮지 않는다. */
  private static final double WHOLE = 0.5;

  /** 고친 묶음 안에 또 있으면 앞 묶음의 끝을 빠뜨린 답이다. */
  private static final Pattern MARK = Pattern.compile("(?m)^[ \\t]*(?:<{5,}[ \\t]*SEARCH|>{5,}[ \\t]*REPLACE)");

  private static final Pattern OPEN = Pattern.compile("(?m)^[ \\t]*<{5,}");

  /** 답에 든 고친 묶음마다 [시작, 끝). 첫 줄과 끝 줄의 표시까지. */
  public static List<int[]> blocks(String answer) {
    List<int[]> out = new ArrayList<>();
    Matcher m = BLOCK.matcher(answer);
    while (m.find()) out.add(new int[]{m.start(), m.end()});
    return out;
  }

  /** 답의 코드 하나의 줄들과, 그 앞에서 마지막으로 적은 파일들. */
  private record Part(Set<String> at, Set<String> lines) {}

  /** 답의 묶음 하나. head 는 앞 묶음과의 사이에 적은 글, full 은 그 사이의 묶음 없는 코드 블록까지 둔 글, files · names 는 바로 위 줄에 적은 파일과 메서드 · 쿼리들, at 은 앞에서 마지막으로 적은 파일들, less · more 는 뺀 줄과 더한 줄. */
  private record Edit(String head, String full, String block, String search, String to, Set<String> files, Set<String> names, Set<String> at, Set<String> less, Set<String> more) {
    /** 바로 위에 서로 다른 곳을 적었다. */
    boolean apart(Edit o) { return !files.containsAll(o.files) && !o.files.containsAll(files) || !names.containsAll(o.names) && !o.names.containsAll(names); }

    /** 같은 줄을 더하거나, 더한 것 없이 같은 줄을 뺀 묶음인가. */
    boolean same(Edit o) { return more.equals(o.more) && (!more.isEmpty() || less.equals(o.less)); }

    /** 더한 줄이 o 에 다 있거나, other 들이 빼지 않은 같은 줄을 뺐다. */
    boolean in(Edit o, List<Edit> other) { return !more.isEmpty() && lines(o.to).containsAll(more) || less.stream().anyMatch(l -> o.less.contains(l) && other.stream().noneMatch(e -> e.less.contains(l))); }

    /** o 와 같은 곳을 고친 것으로 볼 만한 정도. */
    int near(Edit o) { return (head.equals(o.head) ? 8 : 0) + (files.equals(o.files) && names.equals(o.names) ? 4 : 0) + (search.strip().equals(o.search.strip()) ? 2 : 0) + (Collections.disjoint(more, o.more) ? 0 : 1); }
  }

  /**
   * 다시 물은 답(second)의 앞에, first 에서 자리를 찾은 묶음 가운데 second 가 다시 쓰지 않은 것을 위의 설명과 함께 더한 답.
   * 묶음 없이 쓴 코드 블록도 second 가 다시 쓰지 않았으면 더한다. failed 는 first 에서 자리를 찾지 못한 묶음이나 그 SEARCH 나 코드. second 가 모두 다시 썼으면 second 그대로다.
   */
  public static String together(String first, String second, List<String> failed) {
    List<String> left = new ArrayList<>(failed.stream().map(String::strip).toList());
    // 두 답에 적은 파일 이름들. 답은 파일마다 다른 코드로 고친다.
    Set<String> known = Stream.of(first, second).flatMap(a -> TOLD.matcher(a).results()).filter(m -> m.group(1) != null).map(MatchResult::group).collect(Collectors.toSet());
    List<Part> codes = new ArrayList<>();
    List<Edit> now = edits(second, known, (code, at) -> {
      codes.add(new Part(at, lines(code)));
      return false;
    }, new StringBuilder());
    for (Edit n : now) codes.add(new Part(n.at, lines(n.search + n.to)));
    Set<String> all = lines(second);
    List<String> plain = new ArrayList<>();
    StringBuilder tail = new StringBuilder();
    List<Edit> was = edits(first, known, (code, at) -> {
      Set<String> own = lines(code);
      // 다른 파일의 코드로 쓴 것은 이 코드를 다시 쓴 것이 아니다.
      Set<String> wrote = codes.stream().noneMatch(c -> elsewhere(c.at, at)) ? all : codes.stream().filter(c -> !elsewhere(c.at, at)).flatMap(c -> c.lines.stream()).collect(Collectors.toSet());
      if (left.contains(code.strip()) || own.stream().filter(wrote::contains).count() * 2 >= own.size()) return false;
      return plain.add(code);
    }, tail);
    int count = now.isEmpty() ? (int)FENCE.matcher(second).results().count() : now.size();
    if (count == 0 || now.size() >= was.size() && plain.isEmpty()) return second;
    List<Edit> missed = new ArrayList<>();
    // 같은 SEARCH 가 여럿이면 앞의 것은 들어갔고 뒤의 것이 들어가지 못했다.
    for (int k = was.size() - 1; k >= 0; k--) if (left.remove(was.get(k).search.strip()) || left.remove(was.get(k).block.strip())) missed.add(was.get(k));
    // 들어가지 못한 묶음을 다시 쓴 것은 다른 묶음을 다시 쓴 것으로 보지 않는다.
    Map<Edit, Edit> fixed = new IdentityHashMap<>();
    for (Edit m : missed) for (Edit n : now) if (!fixed.containsKey(n) && !m.apart(n) && m.in(n, List.of())) {
      fixed.put(n, m);
      break;
    }
    Set<Edit> again = Collections.newSetFromMap(new IdentityHashMap<>());
    again.addAll(fixed.values());
    // 앞의 어느 묶음과도 짝이 없는 묶음은 못 들어간 것을 다르게 고쳐 쓴 것이다. 그보다 많이 남은 것은 버리지 않고 둔다.
    int free = now.isEmpty() ? count : 0;
    if (now.isEmpty()) {
      // 두 파일에 같은 줄을 더했으면 코드 하나는 한 파일의 것이다. 들어가지 못한 것이 먼저다.
      Map<Part, List<Edit>> taken = new IdentityHashMap<>();
      for (Edit w : Stream.concat(missed.stream(), was.stream().filter(x -> !missed.contains(x))).toList()) for (Part c : codes) {
        List<Edit> mine = taken.computeIfAbsent(c, x -> new ArrayList<>());
        if (w.more.isEmpty() || !c.lines.containsAll(w.more) || elsewhere(c.at, w.at) || mine.stream().anyMatch(o -> o.more.equals(w.more) && elsewhere(o.at, w.at))) continue;
        mine.add(w);
        again.add(w);
      }
    }
    if (now.size() >= was.size()) again.addAll(was);
    for (Edit n : now) {
      Edit m = fixed.get(n);
      // 여러 곳에 같은 것을 고친 묶음들은 하나만 다시 쓴 것이다. 같은 곳을 적은 것이 먼저다.
      List<Edit> mine = new ArrayList<>(m == null ? List.of() : List.of(m));
      for (Edit w : was.stream().filter(x -> !again.contains(x) && !x.apart(n)).sorted(Comparator.comparingInt((Edit x) -> -x.near(n))).toList()) {
        if (mine.stream().noneMatch(w::same) && (w.in(n, mine) || mine.isEmpty() && w.search.strip().equals(n.search.strip()))) mine.add(w);
      }
      again.addAll(mine);
      if (mine.isEmpty()) free++;
    }
    StringBuilder out = new StringBuilder();
    for (Edit w : was) {
      // 뺀 묶음의 바로 위 줄은 다음 묶음의 자리를 말한 것이 아니다.
      if (again.contains(w) || missed.contains(w) && free-- > 0) out.append(w.full, 0, w.full.stripTrailing().endsWith("```") ? w.full.length() : w.full.stripTrailing().lastIndexOf('\n') + 1);
      else out.append(w.full).append(w.block).append('\n');
    }
    return out.append(tail) + "\n" + second;
  }

  /**
   * first 의 묶음 가운데 second 가 다시 쓴 파일의 것을 빼고 second 를 이은 답. second 가 그 파일의 묶음을 덜 썼으면 같은 곳을 고친 것만 바꾼다.
   * second 에 묶음이 없으면 코드 블록은 together 와 같고, 글뿐이면 뒤에 잇는다.
   */
  public static String replaced(String first, String second) {
    Set<String> known = Stream.of(first, second).flatMap(a -> TOLD.matcher(a).results()).filter(m -> m.group(1) != null).map(MatchResult::group).collect(Collectors.toSet());
    List<Edit> now = edits(second, known, (code, at) -> false, new StringBuilder());
    if (now.isEmpty()) return FENCE.matcher(second).find() ? together(first, second, List.of()) : first + "\n\n" + second;
    StringBuilder tail = new StringBuilder();
    List<Edit> was = edits(first, known, (code, at) -> true, tail);
    if (was.isEmpty()) return together(first, second, List.of());
    StringBuilder out = new StringBuilder();
    for (Edit w : was) {
      long before = was.stream().filter(o -> !elsewhere(o.at, w.at)).count();
      long after = now.stream().filter(n -> !elsewhere(n.at, w.at)).count();
      if (after > 0 && after < before) return together(first, second, List.of());
      if (after == 0) out.append(w.full).append(w.block).append('\n');
      else out.append(w.full, 0, w.full.stripTrailing().endsWith("```") ? w.full.length() : w.full.stripTrailing().lastIndexOf('\n') + 1);
    }
    return out.append(tail) + "\n" + second;
  }

  /** 답의 묶음 가운데 SEARCH 가 같은 것을 고쳐 쓴 묶음으로 바꾼 답. 같은 SEARCH 가 없는 묶음은 끝에 잇는다. */
  public static String swapped(String answer, String fixes) {
    String out = answer;
    StringBuilder rest = new StringBuilder();
    Matcher fix = BLOCK.matcher(fixes);
    while (fix.find()) {
      String search = fix.group(1).strip();
      boolean put = false;
      Matcher old = BLOCK.matcher(out);
      while (old.find()) {
        if (!old.group(1).strip().equals(search)) continue;
        out = out.substring(0, old.start()) + fix.group() + out.substring(old.end());
        put = true;
        break;
      }
      if (!put) rest.append("\n\n").append(fix.group());
    }
    return out + rest;
  }

  private static final Pattern NAMED = Pattern.compile("[\\w$./\\\\-]+\\.(?:java|kt|xml|vue|[jt]sx?|jsp|sql|html?|s?css|ya?ml|properties)(?!\\w)");

  /**
   * 스스로 되짚은 답 second 의 코드를 first 에 넣은 답. SEARCH 가 first 가 새로 쓴 코드에 있으면 그 자리에서 고치고, 같은 SEARCH 의 묶음과 다시 쓴 새 파일은 바꾼다.
   * 넣을 자리가 first 에 없는 코드는 끝에 잇는다. 넣은 코드의 설명은 버린다.
   */
  public static String amended(String first, String second) {
    String out = first.replace("\r", "");
    String a = THINK.matcher(second.replace("\r", "")).replaceAll("");
    List<int[]> all = blocks(a);
    int count = all.size();
    all.addAll(plains(a));
    all.sort(Comparator.comparingInt(x -> x[0]));
    StringBuilder rest = new StringBuilder();
    int from = 0;
    for (int[] at : all) {
      String head = a.substring(from, at[0]).replaceAll("(?m)^[ \\t]*```.*$", "").strip();
      String code = a.substring(at[0], at[1]);
      String next = count > 0 && BLOCK.matcher(code).matches() ? mended(out, code) : rewritten(out, head, code);
      if (next != null) out = next;
      else rest.append("\n\n").append(head).append('\n').append(code);
      from = at[1];
    }
    return rest.isEmpty() ? out : out.stripTrailing() + rest + "\n";
  }

  /** 고친 묶음이 들어 있지 않은 코드 블록마다 [시작, 끝). */
  private static List<int[]> plains(String answer) {
    List<int[]> blocks = blocks(answer);
    List<int[]> out = new ArrayList<>();
    Matcher m = FENCE.matcher(answer);
    while (m.find()) {
      int start = m.start();
      int end = m.end();
      if (blocks.stream().noneMatch(b -> b[0] < end && start < b[1])) out.add(new int[]{start, end});
    }
    return out;
  }

  /** 답이 새로 쓴 코드의 한 곳을 묶음 block 으로 고친 답. 자리가 없거나 여러 곳이면 null. */
  private static String mended(String answer, String block) {
    Matcher b = BLOCK.matcher(block);
    if (!b.matches() || b.group(1).isBlank()) return null;
    List<int[]> same = new ArrayList<>();
    List<int[]> in = new ArrayList<>();
    Matcher m = BLOCK.matcher(answer);
    while (m.find()) {
      if (m.group(1).strip().equals(b.group(1).strip())) same.add(new int[]{m.start(), m.end()});
      else if (find(m.group(2), block)[0] >= 0) in.add(new int[]{m.start(2), m.end(2)});
    }
    if (same.size() == 1) return answer.substring(0, same.get(0)[0]) + block + answer.substring(same.get(0)[1]);
    for (int[] at : plains(answer)) if (find(answer.substring(at[0], at[1]), block)[0] >= 0) in.add(at);
    if (!same.isEmpty() || in.size() != 1) return null;
    int[] at = in.get(0);
    Result r = piece(answer.substring(at[0], at[1]), block, true);
    return r.failed().isEmpty() ? answer.substring(0, at[0]) + r.text() + answer.substring(at[1]) : null;
  }

  /** 답의 새 파일 하나를 다시 쓴 코드로 바꾼 답. 그 파일이 답에 하나가 아니거나 조각만 쓴 코드면 null. */
  private static String rewritten(String answer, String head, String code) {
    String line = head.substring(head.lastIndexOf('\n') + 1);
    Matcher name = NAMED.matcher(line);
    if (!name.find()) return null;
    List<int[]> was = new ArrayList<>();
    for (int[] at : plains(answer)) {
      String above = answer.substring(0, at[0]).stripTrailing();
      Matcher m = NAMED.matcher(above.substring(above.lastIndexOf('\n') + 1));
      if (m.find() && (("/" + m.group()).endsWith("/" + name.group()) || ("/" + name.group()).endsWith("/" + m.group()))) was.add(at);
    }
    if (was.size() != 1) return null;
    int[] at = was.get(0);
    return line.contains("새 파일") || code.length() >= (at[1] - at[0]) * WHOLE ? answer.substring(0, at[0]) + code + answer.substring(at[1]) : null;
  }

  /** 이보다 짧은 문장(글자)은 되풀이해도 둔다. */
  private static final int REPEATED = 20;
  private static final Pattern FILE_LINE = Pattern.compile("^\\s*[*#\\s]*(?:새\\s*)?파일[*]*\\s*[:：].*");
  private static final Pattern LISTED = Pattern.compile("^\\s*(?:[|>#•-]|\\*(?!\\*)|\\d{1,2}[.)]).*");

  /** 다시 물은 답을 이은 뒤 되풀이된 설명을 뺀 답: 앞에 나온 문장은 뒤에서, 코드 없이 되풀이한 「새 파일:」 줄은 앞에서. 코드 · 목록 · 표는 그대로 둔다. */
  public static String once(String answer) {
    String[] all = answer.split("\n", -1);
    Set<String> said = new HashSet<>();
    Map<String, Integer> named = new HashMap<>();
    boolean[] out = new boolean[all.length];
    boolean code = false;
    boolean block = false;
    for (int k = 0; k < all.length; k++) {
      String line = all[k];
      if (line.strip().startsWith("```")) {
        code = !code;
        named.clear();
        continue;
      }
      // 코드 울타리 없이 쓴 묶음도 코드다.
      if (OPEN.matcher(line).lookingAt()) block = true;
      if (block) {
        if (!CLOSE.matcher(line).lookingAt()) continue;
        block = false;
        named.clear();
        continue;
      }
      if (code || line.isBlank() || LISTED.matcher(line).matches()) continue;
      if (FILE_LINE.matcher(line).matches()) {
        Integer before = named.put(line.strip(), k);
        if (before != null) out[before] = true;
        continue;
      }
      List<String> left = new ArrayList<>();
      for (String one : line.split("(?<=[.!?])\\s+")) {
        String plain = one.replaceAll("[\\s`*]", "");
        if (plain.length() < REPEATED || said.add(plain)) left.add(one);
      }
      all[k] = String.join(" ", left);
      out[k] = left.isEmpty();
    }
    // 묶음 표시가 깨져 코드가 안 닫혔으면 어디까지 설명인지 모른다.
    if (code || block) return answer;
    StringBuilder b = new StringBuilder();
    for (int k = 0; k < all.length; k++) {
      if (out[k] || all[k].isBlank() && k > 0 && out[k - 1]) out[k] = true;
      else b.append(all[k]).append(k < all.length - 1 ? "\n" : "");
    }
    return b.toString();
  }

  /** 설명에 적은 파일(확장자는 뺀다)이나 클래스, 메서드 · 쿼리. 「Mapper」 나 백틱 없이 적은 소문자 낱말은 이름이 아니다. */
  private static final Pattern TOLD = Pattern.compile("(?<![\\w$])(?:([A-Za-z_$][\\w$-]*+)\\.(?:java|xml|vue|[jt]sx?|jsp|html?|s?css)\\b|(?!MyBatis|JavaScript|TypeScript)([A-Z][a-z\\d]++[A-Z][\\w$]*+)|(?<=`)([a-z_$][\\w$]*+)|([a-z][a-z\\d]*+[A-Z][\\w$]*+))");

  /** 첫 콜론 앞에 이름이 있으면 거기에 적은 것만. */
  private static void told(String line, Set<String> files, Set<String> names) {
    for (String part : new String[]{line.replaceFirst("[:：].*", ""), line}) {
      if (!files.isEmpty() || !names.isEmpty()) return;
      for (Matcher m = TOLD.matcher(part); m.find(); ) {
        if (m.group(1) != null || m.group(2) != null) files.add(m.group(1) != null ? m.group(1) : m.group(2));
        else names.add(m.group(3) != null ? m.group(3) : m.group(4));
      }
    }
  }

  /** 두 파일이 서로 다른 것을 아는가. 폴더를 적었으면 폴더도 본다. */
  private static boolean elsewhere(Set<String> a, Set<String> b) { return !a.isEmpty() && !b.isEmpty() && a.stream().noneMatch(x -> b.stream().anyMatch(y -> x.equals(y) || x.endsWith("/" + y) || y.endsWith("/" + x))); }

  /** 줄에 적은 파일들. 확장자 없이 적은 이름은 답이 파일로 적은 것(known)만 센다. */
  private static Set<String> files(String line, Set<String> known) {
    Set<String> out = new HashSet<>();
    for (Matcher m = TOLD.matcher(line); m.find(); ) {
      if (m.group(1) != null) out.add(line.substring(folder(line, m.start()), m.end()));
      else if (m.group(2) != null) known.stream().filter(k -> k.startsWith(m.group(2) + ".")).forEach(out::add);
    }
    return out;
  }

  /** at 의 파일 이름 앞에 적은 폴더가 시작하는 자리. */
  private static int folder(String line, int at) {
    int k = at;
    // 한글은 파일 이름에 붙여 쓴 말이다.
    while (k > 0 && line.charAt(k - 1) < 128 && (Character.isLetterOrDigit(line.charAt(k - 1)) || "/._-$@".indexOf(line.charAt(k - 1)) >= 0)) k--;
    return k;
  }

  /** 답의 묶음들. known 은 답에 적은 파일 이름들. 묶음 없는 코드 블록은 keep 이 (코드, 앞에서 마지막으로 적은 파일들)을 보고 고른 것만 full 에, 마지막 묶음의 뒤에 있으면 tail 에 둔다. */
  private static List<Edit> edits(String answer, Set<String> known, BiPredicate<String, Set<String>> keep, StringBuilder tail) {
    String a = THINK.matcher(answer.replace("\r", "")).replaceAll("");
    List<Edit> out = new ArrayList<>();
    boolean code = false;
    Set<String> at = Set.of();
    Matcher m = BLOCK.matcher(a);
    for (int from = 0; ; from = m.end()) {
      boolean last = !m.find();
      List<String> said = new ArrayList<>();
      StringBuilder full = new StringBuilder("\n");
      // 이 사이에서 연 코드 블록.
      List<String> open = null;
      int kept = 0;
      for (String l : a.substring(from, last ? a.length() : m.start()).split("\n")) {
        boolean fence = l.strip().startsWith("```");
        if (fence) code = !code;
        // 코드 안에서는 첫 줄이나 묶음 사이의 주석만 파일을 말한 것이다.
        else if (!code || (open == null || open.size() == 1) && NOTE_HEAD.matcher(l).lookingAt()) {
          Set<String> here = files(l, known);
          if (!here.isEmpty()) at = here;
        }
        if (fence && code) open = new ArrayList<>(List.of(l));
        else if (!fence && code && open != null) open.add(l);
        else if (!fence && !code) {
          said.add(l);
          full.append(l).append('\n');
        }
        else if (fence && open != null && keep.test(String.join("\n", open.subList(1, open.size())), at)) kept = full.append(String.join("\n", open)).append("\n```\n").length();
      }
      if (last) {
        tail.append(full, 0, kept);
        return out;
      }
      String head = String.join("\n", said).strip();
      Set<String> files = new HashSet<>();
      Set<String> names = new HashSet<>();
      told(head.substring(head.lastIndexOf('\n') + 1), files, names);
      Set<String> less = lines(m.group(1));
      Set<String> added = lines(m.group(2));
      added.removeAll(less);
      less.removeAll(lines(m.group(2)));
      head = head.isEmpty() ? "" : "\n" + head + "\n";
      out.add(new Edit(head, kept == 0 ? head : full.toString(), m.group(), m.group(1), m.group(2), files, names, at, less, added));
    }
  }

  /** 이름이 있는 줄들. */
  private static Set<String> lines(String text) {
    Set<String> out = new HashSet<>();
    for (String l : text.split("\n")) if (NAME.matcher(l).find()) out.add(l.strip());
    return out;
  }

  private static final Pattern BARE = Pattern.compile("[ \\t]*<{5,}[ \\t]*");
  private static final Pattern SPLIT = Pattern.compile("[ \\t]*={5,9}[ \\t]*");
  private static final Pattern CLOSE = Pattern.compile("[ \\t]*>{5,}(?:[ \\t]*REPLACE)?[ \\t]*");

  /** 코드 블록 안에서 「<<<<<<< SEARCH」 를 빠뜨리거나 화살표만 적은 묶음에 첫 줄을 넣은 답. 바꿀 줄 없이 「=======」 로 시작한 것은 그대로 둔다. */
  public static String headed(String answer) {
    List<String> out = new ArrayList<>();
    boolean code = false;
    boolean open = false;
    // 이 묶음이 시작할 수 있는 자리와 「=======」 의 자리. 없으면 -1.
    int from = -1;
    int split = -1;
    for (String line : answer.replace("\r", "").split("\n", -1)) {
      if (line.strip().startsWith("```")) {
        code = !code;
        open = false;
        split = -1;
        out.add(line);
        from = code ? out.size() : -1;
        continue;
      }
      if (OPEN.matcher(line).find()) {
        open = true;
        if (BARE.matcher(line).matches()) line = HEAD_LINE;
      }
      else if (code && !open && split < 0 && SPLIT.matcher(line).matches()) split = out.size();
      else if (CLOSE.matcher(line).matches()) {
        if (code && !open && split >= 0 && !String.join("", out.subList(from, split)).isBlank()) {
          while (out.get(from).isBlank()) from++;
          out.add(from, HEAD_LINE);
        }
        out.add(line);
        open = false;
        split = -1;
        from = out.size();
        continue;
      }
      out.add(line);
    }
    return String.join("\n", out);
  }

  private static final String HEAD_LINE = "<<<<<<< SEARCH";

  /** 원본에 끼우지 못해 남은 묶음을 표시 없이 보일 글. 「- 바꿀 줄」 「+ 바꾼 줄」 로 바꾸고, 코드 블록 밖에 적은 묶음은 코드 블록에 넣는다. */
  public static String unmarked(String text) {
    if (!marked(text)) return text;
    StringBuilder out = new StringBuilder();
    List<String> code = null;
    boolean bare = false;
    for (String line : text.split("\n", -1)) {
      boolean fence = line.strip().startsWith("```");
      if (code == null && FIRST_LINE.matcher(line).matches()) {
        code = new ArrayList<>(List.of("```", line));
        bare = true;
      }
      else if (bare) {
        code.add(line);
        if (!LAST_LINE.matcher(line).matches()) continue;
        out.append(diff(code));
        code = null;
        bare = false;
      }
      else if (fence && code == null) code = new ArrayList<>(List.of(line));
      else if (code == null) out.append(MARK_LINE.matcher(line).matches() ? "" : line + "\n");
      else {
        code.add(line);
        if (!fence) continue;
        out.append(diff(code));
        code = null;
      }
    }
    if (code != null) out.append(diff(code));
    return out.toString().stripTrailing();
  }

  private static final Pattern FIRST_LINE = Pattern.compile("[ \\t]*<{5,}[ \\t]*SEARCH.*");
  private static final Pattern LAST_LINE = Pattern.compile("[ \\t]*>{5,}.*");
  private static final Pattern MARK_LINE = Pattern.compile("[ \\t]*(?:<{5,}[ \\t]*(?:SEARCH.*)?|={5,9}[ \\t]*|>{5,}[ \\t]*(?:REPLACE.*)?)");

  private static String diff(List<String> code) {
    String all = String.join("\n", code) + "\n";
    if (!marked(all)) return all;
    StringBuilder b = new StringBuilder("```diff\n");
    List<String> was = new ArrayList<>();
    List<String> now = new ArrayList<>();
    boolean after = false;
    for (String line : code.subList(1, code.size())) {
      if (line.strip().startsWith("```")) return b.append(changed(was, now)).append(line).append('\n').toString();
      if (!MARK_LINE.matcher(line).matches()) (after ? now : was).add(line);
      else {
        after = line.strip().startsWith("=");
        // 한 코드 블록에 묶음이 여럿이면 하나씩 견준다.
        if (after) continue;
        b.append(changed(was, now));
        was.clear();
        now.clear();
      }
    }
    return b.append(changed(was, now)).append("```\n").toString();
  }

  /** was 를 now 로 바꾼 것을 한 번만 적는다: 그대로인 줄은 「  」, 지운 줄은 「- 」, 더한 줄은 「+ 」 로 시작한다. now 가 비었으면 모두 지운 줄이다. */
  public static String changed(List<String> was, List<String> now) {
    StringBuilder b = new StringBuilder();
    int[] pair = same(was.stream().map(String::stripTrailing).toList(), now.stream().map(String::stripTrailing).toList());
    int at = 0;
    for (int k = 0; k <= now.size(); k++) {
      // 다음에 짝이 맞는 줄까지 지운 줄을 먼저, 더한 줄을 뒤에 적는다.
      int next = k;
      while (next < now.size() && pair[next] < 0) next++;
      for (int end = next < now.size() ? pair[next] : was.size(); at < end; at++) b.append("- ").append(was.get(at)).append('\n');
      for (; k < next; k++) b.append("+ ").append(now.get(k)).append('\n');
      if (k < now.size()) b.append("  ").append(now.get(k)).append('\n');
      at++;
    }
    return b.toString();
  }

  /** 모든 줄이 「- 바꿀 줄」 「+ 바꾼 줄」 이거나 두 칸 들어간 그대로인 줄인가. 그대로 넣을 수 있는 코드가 아니다. */
  public static boolean signed(String code) {
    boolean plus = false;
    for (String line : code.split("\n")) {
      if (line.isBlank()) continue;
      if (!line.startsWith("- ") && !line.startsWith("+ ") && !line.startsWith("  ")) return false;
      plus |= line.startsWith("+ ");
    }
    return plus;
  }

  /** 고친 묶음을 쓰려던 답인가. 모양이 깨진 것도 센다. */
  public static boolean marked(String answer) { return MARK.matcher(answer).find(); }

  /** 조각 하나를 넣는다. 파일 전체 답으로 보지 않는다. */
  public static Result piece(String text, String block) { return apply(text, block, -1); }

  /** 조각 하나를 넣는다. backend 면 text 가 자바 · 매퍼의 일부라도 빈 줄 · 빈칸만 다른 SEARCH 를 받는다. */
  public static Result piece(String text, String block, boolean backend) { return apply(text, block, -1, backend); }

  /** 자바 · 매퍼에서 묶음의 SEARCH 가 있는 자리 [시작, 끝). 없으면 시작이 NONE, 여러 곳이면 MANY. */
  public static int[] find(String text, String block) {
    Matcher m = BLOCK.matcher(block.replace("\r", ""));
    if (!m.find()) return new int[]{NONE, NONE, SAME};
    String tail = tail(text, m.group(1), true);
    return find(text, tail.isEmpty() ? m.group(1) : m.group(1).stripTrailing() + tail + "\n", true);
  }

  /** 자바 · 매퍼에서 SEARCH 의 줄에 새 줄을 더하는 묶음의 REPLACE 가 이미 있는가. */
  public static boolean has(String text, String block) {
    Matcher m = BLOCK.matcher(block.replace("\r", ""));
    return m.find() && !m.group(1).strip().equals(m.group(2).strip()) && lines(m.group(2)).containsAll(lines(m.group(1))) && find(text, m.group(2), true)[0] != NONE;
  }

  /** 자바 파일이나 매퍼의 글인가. */
  private static final Pattern BACKEND = Pattern.compile("(?m)^[ \\t]*+package\\s++[\\w.$]++\\s*+;|<mapper(?=[\\s>])");

  public static Result apply(String text, String answer) { return apply(text, answer, 1); }

  /** mayLose 는 파일 전체 답에서 줄어들어도 되는 줄의 비율. 음수면 전체 답을 받지 않는다(줄여 보낸 글에 대한 답). */
  static Result apply(String text, String answer, double mayLose) { return apply(text, answer, mayLose, BACKEND.matcher(text).find()); }

  private static Result apply(String text, String answer, double mayLose, boolean backend) {
    String a = THINK.matcher(answer.replace("\r", "")).replaceAll("");
    String now = text;
    int applied = 0;
    List<String> failed = new ArrayList<>();
    Set<String> seen = new HashSet<>();
    Matcher m = BLOCK.matcher(a);
    int end = 0;
    while (m.find()) {
      end = m.end();
      if (MARK.matcher(m.group(1)).find() || MARK.matcher(m.group(2)).find()) {
        failed.add(m.group().strip());
        continue;
      }
      // 작은 모델은 같은 묶음을 되풀이하곤 한다. 한 번만 넣는다.
      if (seen.contains(m.group(1) + "\0" + m.group(2))) continue;
      String next = replace(now, m.group(1), m.group(2), backend, backend);
      if (next == null) failed.add(m.group(1));
      else if (!next.equals(now)) {
        now = next;
        applied++;
        seen.add(m.group(1) + "\0" + m.group(2));
      }
    }
    // 쓰다 끊긴 묶음.
    Matcher rest = OPEN.matcher(a).region(end, a.length());
    if (rest.find()) failed.add(a.substring(rest.start()).strip());
    if (end > 0 || !failed.isEmpty()) return new Result(now, applied, failed);
    // SEARCH 를 빠뜨리고 바꾼 줄만 적은 묶음들.
    m = NO_SEARCH.matcher(a);
    while (m.find()) {
      end = m.end();
      String[] two = LINE.split(m.group(1), 2);
      String next = two.length == 2 ? replace(now, two[0], two[1], backend, backend) : widen(now, two[0]);
      if (next == null) failed.add(m.group(1));
      else if (!next.equals(now)) {
        now = next;
        applied++;
      }
    }
    if (end > 0) return new Result(now, applied, failed);
    Matcher f = FENCE.matcher(a);
    if (f.find()) {
      String all = f.group(1);
      if (mayLose >= 0 && !f.find() && !shortened(text, all, mayLose) && all.strip().length() >= text.strip().length() * WHOLE && sameHead(text, all)) return new Result(all.stripTrailing() + "\n", all.strip().equals(text.strip()) ? 0 : 1, List.of());
      return new Result(text, 0, List.of(all.strip()));
    }
    // 고칠 것이 없다는 말이 아니면 못 알아들은 답이다.
    return new Result(text, 0, NOTHING.matcher(a.strip().lines().findFirst().orElse("")).find() ? List.of() : List.of(a.strip()));
  }

  /**
   * 바꾼 줄들만 있을 때: 첫 줄과 끝 줄이 있는 자리를 찾아 그 사이를 바꾼다. 그 자리의 줄이 하나라도 사라지거나, 자리가 없거나 여럿이면 null.
   */
  private static String widen(String text, String to) {
    List<String> want = to.lines().filter(l -> !l.isBlank()).map(String::strip).toList();
    if (want.size() < 2) return null;
    String[] lines = text.split("\n", -1);
    int from = -1;
    int last = -1;
    for (int i = 0; i < lines.length; i++) {
      if (!lines[i].strip().equals(want.get(0))) continue;
      // want 를 앞에서부터 훑으며 소스의 줄이 차례로 다 들어 있는 동안만 넓힌다.
      int k = 1;
      for (int j = i + 1; j < lines.length; j++) {
        if (lines[j].isBlank()) continue;
        String line = lines[j].strip();
        if (line.equals(want.get(want.size() - 1))) {
          if (from >= 0) return null;
          from = i;
          last = j;
        }
        while (k < want.size() && !want.get(k).equals(line)) k++;
        if (k++ >= want.size()) break;
      }
    }
    if (from < 0) return null;
    List<String> out = new ArrayList<>(List.of(lines).subList(0, from));
    out.add(indent(lines[from]) + to.strip());
    out.addAll(List.of(lines).subList(last + 1, lines.length));
    return String.join("\n", out);
  }

  /** 줄 앞이나 여는 괄호 바로 뒤에서 시작하는 주석. 코드 끝에 붙은 주석은 그 줄의 설명이라 보지 않는다. */
  private static final Pattern NOTE = Pattern.compile("(?m)(?:^|[{(\\[>])[ \\t]*+((?://++|/\\*++(?!/)|<!--|<%--|\\*(?=[ \\t])|#(?=[ \\t])|--(?=[ \\t(\\[.…가-힣]))([^\\n]*+))$");
  private static final Pattern NOTE_END = Pattern.compile("\\*/}?|--%?>");
  /** 문자열(주석이 아니다)이나 주석. */
  private static final Pattern NOTES = Pattern.compile("(?s)\"(?:\\\\.|[^\"\\\\\\n])*+\"|'(?:\\\\.|[^'\\\\\\n])*+'|\\{/\\*.*?\\*/}|/\\*.*?\\*/|<!--.*?-->|<%--.*?--%>|(?<!:)//[^\\n]*+|(?<![^\\s])--(?=[ \\t(\\[.…가-힣])[^\\n]*+");
  private static final Pattern NOTE_HEAD = Pattern.compile("\\s*+(?://|/\\*|<!--|<%--|#)");
  private static final Pattern NAME = Pattern.compile("[\\p{L}_$][\\p{L}\\p{N}_$]*");
  private static final Set<String> KEYWORDS = Set.of("const", "let", "var", "function", "async", "await", "return", "if", "else", "for", "of", "in", "new", "this", "try", "catch", "finally", "break", "continue");
  /** 줄임표만 있는 줄. */
  private static final Pattern DOTS = Pattern.compile("(?m)^[ \\t]*(\\.{3}|…|⋮|⋯|\\. \\. \\.|[ㆍ·]{3})[,;]?[ \\t]*$");
  /** 줄임표 노릇을 하는 기호뿐인 말. 길게 이은 것은 구분선이다. */
  private static final Pattern MARKS = Pattern.compile("\\s*(?:[.…⋮⋯ㆍ·:~]\\s*){1,6}");

  /** 있던 것을 그대로 둔다는 말. */
  private static final String KEEPS = "동일|같음|같습|생략|중략|그대로|유지|나머지|(?:변경|수정)(?: ?사항| ?내용| ?된 ?것)?[은는이가]? ?(?:없|하지|되지|안 )|\\b(?:existing|unchanged|remaining|omitted|same|no changes?|rest of|keep|as[- ]is)\\b";
  private static final Pattern KEPT = Pattern.compile("(?i)" + KEEPS);
  /** 있던 것을 가리키는 말. */
  private static final String OLD = KEEPS + "|기존|이전|원래|원본|기타|다른|이하|위와|\\b(?:previous|original|other)\\b|\\.{3}|…";
  private static final Pattern HINT = Pattern.compile("(?i)" + OLD);
  /** 있던 것을 바꾸거나 없앴다는 말. */
  private static final Pattern CHANGED = Pattern.compile("(?i)제거|삭제|대신|교체|대체|옮|이동|분리|개선|변경|수정|remov|replac|instead|moved|delet");
  /** 데이터 · 화면이 아니라 코드를 가리키는 말이거나, 가리키는 것 없이 그대로라는 말뿐이면 바로 아래 줄의 설명이 아니다. */
  private static final String CODE = "(?:코드|로직|소스|구현|함수|메서드|필드|처리|내용|본문|부분|\\b(?:code|logic|implementation|functions?|methods?)\\b)";
  private static final Pattern STANDS = Pattern.compile("(?i).*" + CODE + ".*|(?>" + OLD + "|합니다|한다|입니다|둡니다|둔다|둠|않습니다|않음|중간|이후|아래|여기|before|above|as|[위과와은는을를이가도음함됨\\s\\p{P}\\p{S}]++)++");
  /** 그 말로 끝나는 주석. */
  private static final Pattern LAST = Pattern.compile("(?i).*(?:" + CODE + "들?|" + KEEPS + ")(?>수행|실행|합니다|한다|입니다|둡니다|둔다|둠|않습니다|않음|[을를은는함음됨\\s\\p{P}\\p{S}]++)*+");
  /** 원래 글과 견주지 않아도 줄인 것이 분명한 말. */
  private static final Pattern SURELY = Pattern.compile("(?:\\.{3}|…).*|\\(?(?:나머지|이하).{0,20}?(?:그대로|동일|생략|같음|유지)(?:함|합니다|한다|입니다)?[\\s.)]*|\\(?(?:기존|나머지|이하).{0,20}(?:생략|\\.{3}|…)[\\s.)]*");
  /** 아래 줄의 설명일 수 없게, 그 줄 말고도 있던 것을 가리키는 말. 「검색 조건을 그대로 넘긴다」 · 「다른 조건은 서버에서 처리」 · 「조회 중...」 은 아니다. */
  private static final Pattern REST = Pattern.compile("(?i)기존|이전|원래|원본|기타|이하|위와|생략|중략|나머지(?![은는])|다른\\s*" + CODE + "|\\b(?:existing|remaining|previous|original|omitted|rest|other|same|keep)\\b|(?<![\\s중다요]|ing)\\s*(?:\\.{3}|…)$");
  /** 객체 · 배열을 여는 줄. 그 뒤의 주석은 바로 아래 줄만의 설명이 아니다. */
  private static final Pattern OPENS = Pattern.compile("(?:[\\[(]|(?:[=:,(\\[]|\\breturn)\\s*\\{)\\s*\\z");
  private static final Pattern CLOSES = Pattern.compile("[})\\]]|</");
  /** 줄 수의 곱이 이보다 크면 맞추지 않고 한 덩어리로 견준다. */
  private static final long MATCHED = 9_000_000;

  /** 주석 한 줄. mark 는 표시까지의 글, said 는 그 안의 말, [from, to) 는 자리. */
  private record Note(String mark, String said, int from, int to) {}

  /** now 에 새로 적은, 있던 코드를 가리키는 주석들. */
  private static List<Note> notes(String was, String now) {
    List<Note> out = new ArrayList<>();
    for (Matcher m = NOTE.matcher(now); m.find(); ) {
      String said = m.group(2);
      int to = m.end();
      Matcher end = NOTE_END.matcher(said);
      if (end.find()) {
        String rest = said.substring(end.end()).strip();
        if (!rest.isEmpty() && !CLOSES.matcher(rest).lookingAt()) continue;
        to = m.start(2) + end.end();
        said = said.substring(0, end.start());
      }
      String mark = now.substring(m.start(1), to);
      if ((MARKS.matcher(said).matches() || HINT.matcher(said).find()) && (KEPT.matcher(said).find() || !CHANGED.matcher(said).find()) && !was.contains(mark.strip())) out.add(new Note(mark, said.strip(), m.start(1), to));
    }
    return out;
  }

  /** 주석 바로 아래의 코드 줄. 블록이 끝나거나 빈 줄이면 null. code 는 주석을 비운 text. */
  private static String below(String code, String text, Note n) {
    for (int from = n.to; from < code.length(); ) {
      int end = code.indexOf('\n', from);
      if (end < 0) end = code.length();
      String line = code.substring(from, end).strip();
      if (!line.isEmpty()) return CLOSES.matcher(line).lookingAt() ? null : line;
      if (from > n.to && text.substring(from, end).isBlank()) return null;
      from = end + 1;
    }
    return null;
  }

  /** 원래 글에 없던 「나머지는 그대로」 같은 줄임이 있는 답인가. 무엇이 없어졌는지는 보지 않는다. */
  public static boolean elided(String before, String after) {
    List<Note> notes = notes(before, after);
    String code = notes.isEmpty() ? "" : code(after);
    for (Note n : notes) if (MARKS.matcher(n.said).matches() || SURELY.matcher(n.said).matches() || STANDS.matcher(n.said).matches() && LAST.matcher(n.said).matches() && below(code, after, n) == null) return true;
    // 줄임표는 펼침(...a)에도 들어 있어 줄째로 견준다.
    return DOTS.matcher(after).find() && !DOTS.matcher(before).find();
  }

  /** 고친 글이 was 의 코드를 주석으로 대신했는가: 줄임표를 새로 적었거나, 있던 것을 가리키는 새 주석의 자리에서 was 의 코드가 없어졌다. */
  public static boolean omitted(String was, String now) {
    if (was.isBlank()) return elided(was, now);
    if (DOTS.matcher(now).find() && !DOTS.matcher(was).find()) return true;
    List<Note> notes = notes(was, now);
    if (notes.isEmpty()) return false;
    String code = code(now);
    Lines a = Lines.of(code(was));
    Lines b = Lines.of(code);
    int[] same = same(a.text, b.text);
    int line = 0;
    int read = 0;
    for (Note n : notes) {
      for (; read < n.to; read++) if (now.charAt(read) == '\n') line++;
      // 있던 줄을 주석으로 남긴 것이다.
      if (a.count.containsKey(n.said)) continue;
      if (MARKS.matcher(n.said).matches() || n.said.startsWith("...") || n.said.startsWith("…")) return true;
      boolean stands = STANDS.matcher(n.said).matches();
      String next = below(code, now, n);
      boolean opens = !stands && next != null && !next.startsWith("...") && OPENS.matcher(now.substring(now.lastIndexOf('\n', now.lastIndexOf('\n', n.from) - 1) + 1, n.from)).find();
      // 데이터 · 화면을 가리키는 주석이 새로 쓴 줄 위에 있으면 그 줄의 설명이다. 이름이 없어진 줄(rest 가 아니면 이름의 절반이 없어진 줄)이 새 줄보다 많을 때만 줄인 것으로 본다.
      boolean tells = !stands && !opens && next != null && !a.count.containsKey(next);
      boolean rest = REST.matcher(n.said).find() || KEPT.matcher(n.said).find() && LAST.matcher(n.said).matches();
      int to = 0;
      while (to < same.length && b.at.get(to) <= line) to++;
      int from = to - 1;
      while (from >= 0 && same[from] < 0) from--;
      while (to < same.length && same[to] < 0) to++;
      Set<String> left = new HashSet<>();
      for (Set<String> l : b.has.subList(from + 1, to)) left.addAll(l);
      int less = to - from - 1;
      for (int k = from < 0 ? 0 : same[from] + 1; k < (to < same.length ? same[to] : a.text.size()); k++) {
        String l = a.text.get(k);
        Set<String> names = a.has.get(k);
        long gone = names.stream().filter(x -> !left.contains(x) && b.names.getOrDefault(x, 0) < a.names.get(x)).count();
        boolean most = gone * 2 >= names.size();
        if (gone > 0 && (next == null || opens || !tells && most || (rest || most) && less-- <= 0) || stands && next == null && b.count.getOrDefault(l, 0) < a.count.get(l)) return true;
      }
    }
    return false;
  }

  /** 이름이 있는 코드 줄들. has 는 줄마다의 이름, at 은 줄 번호, count · names 는 줄과 이름이 나온 횟수. */
  private record Lines(List<String> text, List<Set<String>> has, List<Integer> at, Map<String, Integer> count, Map<String, Integer> names) {
    static Lines of(String code) {
      Lines out = new Lines(new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), new HashMap<>(), new HashMap<>());
      int at = 0;
      for (String l : code.split("\n", -1)) {
        String line = l.strip();
        Set<String> names = line.startsWith("</") ? Set.of() : AiEdits.names(line);
        if (!names.isEmpty()) {
          out.text.add(line);
          out.has.add(names);
          out.at.add(at);
          for (String n : names) out.names.merge(n, 1, Integer::sum);
        }
        out.count.merge(line, 1, Integer::sum);
        at++;
      }
      return out;
    }
  }

  /** b 의 줄마다 짝이 되는 a 의 줄. 없으면 -1. */
  private static int[] same(List<String> a, List<String> b) {
    int[] out = new int[b.size()];
    java.util.Arrays.fill(out, -1);
    int head = 0;
    int n = a.size();
    int m = b.size();
    while (head < n && head < m && a.get(head).equals(b.get(head))) out[head] = head++;
    while (n > head && m > head && a.get(n - 1).equals(b.get(m - 1))) out[--m] = --n;
    if ((long)(n - head) * (m - head) > MATCHED) return out;
    int[][] most = new int[n - head + 1][m - head + 1];
    for (int i = n - head - 1; i >= 0; i--) for (int k = m - head - 1; k >= 0; k--) most[i][k] = a.get(head + i).equals(b.get(head + k)) ? most[i + 1][k + 1] + 1 : Math.max(most[i + 1][k], most[i][k + 1]);
    for (int i = 0, k = 0; i < n - head && k < m - head; ) {
      if (a.get(head + i).equals(b.get(head + k))) out[head + k++] = head + i++;
      else if (most[i + 1][k] >= most[i][k + 1]) i++;
      else k++;
    }
    // 함수마다 같은 줄(search())로 끝나면 지운 함수의 끝줄과 맞춘 것이다. 바로 앞 짝에서 같은 만큼 떨어진 것에 붙인다.
    for (int k = 0, last = -1; k < out.length; k++) {
      if (out[k] < 0) continue;
      int near = last < 0 ? out[k] : out[last] + k - last;
      if (out[k] > near && a.get(near).equals(b.get(k))) out[k] = near;
      last = k;
    }
    return out;
  }

  /** 주석을 빈칸으로 바꾼 글. 길이와 줄은 그대로다. */
  private static String code(String text) { return NOTES.matcher(text).replaceAll(m -> "\"'".indexOf(m.group().charAt(0)) >= 0 ? Matcher.quoteReplacement(m.group()) : m.group().replaceAll("[^\n]", " ")); }

  /** 예약어를 뺀 이름들. */
  private static Set<String> names(String code) {
    Set<String> out = new HashSet<>();
    for (Matcher m = NAME.matcher(code); m.find(); ) if (!KEYWORDS.contains(m.group())) out.add(m.group());
    return out;
  }

  /** 이만큼까지는 정말 지워서 줄어든 것으로 본다. */
  private static final int LOST_LINES = 3;

  /** 파일 전체라면서 뒤를 줄였거나 줄 수가 많이 줄어든 답인가. */
  private static boolean shortened(String text, String all, double mayLose) {
    Set<String> now = new HashSet<>();
    for (String l : all.split("\n")) now.add(l.strip());
    int lines = 0;
    int lost = 0;
    for (String l : text.split("\n")) {
      if (l.isBlank()) continue;
      lines++;
      if (!now.contains(l.strip())) lost++;
    }
    if (lost > 0 && omitted(text, all)) return true;
    int less = lines - (int)all.lines().filter(l -> !l.isBlank()).count();
    return less > LOST_LINES && less > lines * mayLose;
  }

  /** 파일의 첫 줄(package · &lt;?xml · &lt;template · import)이 같은가. 메서드 하나만 준 답을 거른다. */
  private static boolean sameHead(String a, String b) { return head(a).equals(head(b)); }

  private static String head(String s) {
    String line = s.strip().lines().findFirst().orElse("");
    return line.replaceAll("^(\\S+).*", "$1");
  }

  /** text 에서 was 가 있는 자리를 now 로 바꾼 글. 들여쓰기는 text 의 것을 따른다. 없거나 여러 곳이면 null. */
  public static String put(String text, String was, String now) {
    if (was.isBlank()) return null;
    boolean backend = BACKEND.matcher(text).find();
    // 첫 줄이 뒤의 줄보다 깊으면 그 차이를 남긴다.
    boolean deep = backend && !indent(solid(was)).isEmpty();
    return replace(text, (deep ? solid(was) : was.strip()) + "\n", (deep ? solid(now) : now.strip()) + "\n", backend, false);
  }

  /** 앞의 빈 줄과 뒤의 빈칸을 뺀 글. 첫 줄의 들여쓰기는 둔다. */
  private static String solid(String s) { return s.replaceFirst("\\A(?:[ \\t]*+\\n)++", "").stripTrailing(); }

  /**
   * search 가 한 곳에만 있으면 바꾼 글. 없거나 여러 곳이면 null.
   * backend 면 소스에 있던 줄은 소스 그대로 두고 새 줄의 들여쓰기만 옮긴다. spaced 면 빈 줄 · 빈칸만 다른 자리도 찾는다.
   */
  private static String replace(String text, String search, String to, boolean backend, boolean spaced) {
    String tail = tail(text, search, spaced);
    if (!tail.isEmpty()) {
      search = search.stripTrailing() + tail + "\n";
      if (to.lines().reduce((x, y) -> y).orElse("").contains("//")) return null;
      if (!to.isBlank() && !to.stripTrailing().endsWith(tail)) to = to.stripTrailing() + tail + "\n";
    }
    int[] at = find(text, search, spaced);
    if (at[0] < 0) return null;
    String source = text.substring(at[0], at[1]);
    if (at[2] == SAME) return text.substring(0, at[0]) + to + text.substring(at[1]);
    String[] want = solid(search).split("\n");
    if (backend) return text.substring(0, at[0]) + fitted(source, search, to) + text.substring(at[1]);
    if (at[2] == LIKE) to = typed(source, to);
    // AI 가 줄 앞 빈칸을 빼거나 더했으면 원래 들여쓰기에 맞춘다.
    String[] lines = source.split("\n", -1);
    String has = indent(lines[0]);
    String said = indent(want[0]);
    // 첫 줄의 빈칸만 빠뜨린 답이면 나머지 줄은 적은 그대로 쓴다.
    boolean firstOnly = false;
    for (int k = 1; said.isEmpty() && k < want.length; k++) firstOnly |= !indent(want[k]).isEmpty() && indent(want[k]).equals(indent(lines[k]));
    StringBuilder b = new StringBuilder();
    for (String line : to.isEmpty() ? new String[0] : to.stripTrailing().split("\n", -1)) {
      b.append(line.isBlank() ? "" : firstOnly && !indent(line).isEmpty() ? line : line.startsWith(said) ? has + line.substring(said.length()) : line).append('\n');
    }
    return text.substring(0, at[0]) + b + text.substring(at[1]);
  }

  /** SEARCH 의 끝줄이 빠뜨릴 수 있는 문장 부호. 「}」 로 적었는데 원본은 「};」 인 때다. */
  private static final List<String> TAILS = List.of(";", ",", ")", ");", "),");

  /** search 를 그대로는 못 찾고 끝줄 뒤에 이것을 붙이면 한 곳에서 찾는 문장 부호. 없거나 여러 가지면 빈 글. */
  private static String tail(String text, String search, boolean spaced) {
    if (search.strip().lines().count() < 2 || find(text, search, spaced)[0] != NONE) return "";
    String found = "";
    for (String t : TAILS) {
      if (find(text, search.stripTrailing() + t + "\n", spaced)[0] < 0) continue;
      if (!found.isEmpty()) return "";
      found = t;
    }
    return found;
  }

  /** 찾은 모양: 글자 그대로, 줄 앞뒤 빈칸만 다름, 따옴표 · 하이픈의 모양만 다름, 빈 줄 · 빈칸의 수만 다름. */
  private static final int SAME = 0;
  private static final int STRIPPED = 1;
  private static final int LIKE = 2;
  private static final int SPACED = 3;

  /** search 의 자리 {시작, 끝 줄의 줄바꿈 뒤, 찾은 모양}. 주석 안에도 있으면 주석이 아닌 곳을 고른다. 없으면 시작이 NONE, 여러 곳이면 MANY. */
  private static int[] find(String text, String search, boolean spaced) {
    if (search.isBlank()) return new int[]{NONE, NONE, SAME};
    int at = line(text, search, 0);
    if (at >= 0 && line(text, search, at + 1) >= 0) {
      String live = live(text);
      at = line(live, search, 0);
      if (at < 0 || line(live, search, at + 1) >= 0) return new int[]{MANY, MANY, SAME};
    }
    if (at >= 0) return new int[]{at, at + search.length(), SAME};
    String[] want = solid(search).split("\n");
    List<int[]> lines = new ArrayList<>();
    for (int from = 0; from < text.length(); ) {
      int end = text.indexOf('\n', from);
      if (end < 0) end = text.length();
      lines.add(new int[]{from, end});
      from = end + 1;
    }
    int how = STRIPPED;
    int found = only(text, lines, want, how);
    if (found == NONE) found = only(text, lines, want, how = LIKE);
    if (found == NONE && spaced) {
      lines.removeIf(l -> blank(text, l[0], l[1]));
      want = solid(search).lines().filter(l -> !blank(l, 0, l.length())).toArray(String[]::new);
      found = only(text, lines, want, how = SPACED);
      if (found >= 0 && quoted(text, lines.get(found)[0], lines.get(found + want.length - 1)[1])) found = NONE;
    }
    return found < 0 ? new int[]{found, found, how} : new int[]{lines.get(found)[0], Math.min(text.length(), lines.get(found + want.length - 1)[1] + 1), how};
  }

  private static boolean blank(String text, int from, int to) {
    while (from < to && Character.isWhitespace(usual(text.charAt(from)))) from++;
    return from == to;
  }

  private static final String TEXT_BLOCK = "\"\"\"";

  /** [from, to) 가 자바의 여러 줄 문자열에 걸쳐 있는가. */
  private static boolean quoted(String text, int from, int to) {
    boolean in = false;
    int at = text.indexOf(TEXT_BLOCK);
    for (; at >= 0 && at < from; at = text.indexOf(TEXT_BLOCK, at + TEXT_BLOCK.length())) in = !in;
    return in || at >= 0 && at < to;
  }

  /** 들여쓰기 한 단계의 빈칸 수를 알 수 없을 때. */
  private static final int STEP = 4;

  /** source 를 to 로 바꾼 글. search 에도 있는 줄은 source 의 줄 그대로, 새 줄의 들여쓰기는 search 와 source 의 들여쓰기를 견주어 옮긴다. */
  private static String fitted(String source, String search, String to) {
    boolean usual = !plain(search).equals(search) && plain(source).equals(source);
    List<String> has = new ArrayList<>();
    List<String> want = new ArrayList<>();
    List<String> now = new ArrayList<>();
    // 줄마다 바로 위의 빈 줄들.
    List<String> was = gaps(source, has);
    List<String> said = gaps(search, want);
    List<String> gaps = gaps(to, now);
    int[] pair = same(want.stream().map(String::strip).toList(), now.stream().map(String::strip).toList());
    Map<String, String> indents = new HashMap<>();
    for (int k = 0; k < want.size(); k++) indents.putIfAbsent(indent(want.get(k)), indent(has.get(k)));
    // 탭만 쓰는 소스와 빈칸만 쓰는 소스는 새 줄도 그렇게 쓴다. 주석의 「 * 」 앞 빈칸은 세지 않는다.
    List<String> own = has.stream().filter(l -> !l.stripLeading().startsWith("*")).toList();
    boolean tabs = own.stream().anyMatch(l -> l.startsWith("\t")) && own.stream().noneMatch(l -> indent(l).contains(" "));
    boolean spaces = has.stream().noneMatch(l -> indent(l).contains("\t"));
    String from = tabs ? step(want, now) : spaces ? "\t" : "";
    String into = tabs ? "\t" : spaces ? step(has, has) : "";
    StringBuilder b = new StringBuilder();
    for (int k = 0; k < now.size(); k++) {
      String line = now.get(k);
      int p = pair[k];
      String gap = gaps.get(k).replaceAll("[^\n]", "");
      if (k == 0 && !said.get(0).isEmpty()) gap = "";
      else if (k > 0 && p > 0 && gap.lines().count() == said.get(p).lines().count() && (pair[k - 1] == p - 1 || gap.isEmpty())) gap = was.get(p);
      String indent = indent(line);
      String body = p < 0 ? (usual ? plain(line) : line).strip() : has.get(p).strip();
      b.append(gap).append(p >= 0 && indent.equals(indent(want.get(p))) ? has.get(p) : moved(indent, indents, from, into) + body + (p < 0 ? line.substring(line.stripTrailing().length()) : "")).append('\n');
    }
    return b.toString();
  }

  /** 빈 줄이 아닌 줄을 out 에 담고, 줄마다 바로 위의 빈 줄들을 돌려준다. */
  private static List<String> gaps(String text, List<String> out) {
    List<String> gaps = new ArrayList<>();
    StringBuilder gap = new StringBuilder();
    for (String l : text.split("\n")) {
      if (blank(l, 0, l.length())) gap.append(l).append('\n');
      else {
        out.add(l);
        gaps.add(gap.toString());
        gap.setLength(0);
      }
    }
    return gaps;
  }

  /** 두 글의 줄들이 쓰는 들여쓰기 한 단계만큼의 빈칸. 한 칸 차이는 맞춘 자리라 세지 않는다. */
  private static String step(List<String> a, List<String> b) {
    TreeSet<Integer> sizes = new TreeSet<>();
    for (List<String> lines : List.of(a, b)) for (String l : lines) if (!indent(l).contains("\t") && !l.stripLeading().startsWith("*")) sizes.add(indent(l).length());
    int step = Integer.MAX_VALUE;
    int before = Integer.MAX_VALUE;
    for (int n : sizes) {
      if (n - before > 1) step = Math.min(step, n - before);
      before = n;
    }
    return " ".repeat(step == Integer.MAX_VALUE ? STEP : step);
  }

  /** 답의 들여쓰기를 소스의 것으로. 짝이 없으면 가장 가까운 짝에서 더 들어가거나 덜 들어간 만큼 옮긴다. 그만큼에서는 from 을 into 로 바꾼다. */
  private static String moved(String indent, Map<String, String> indents, String from, String into) {
    String near = null;
    for (String i : indents.keySet()) if (indent.startsWith(i) && (near == null || i.length() > near.length())) near = i;
    if (near != null) return indents.get(near) + (from.isEmpty() ? indent.substring(near.length()) : indent.substring(near.length()).replace(from, into));
    for (String i : indents.keySet()) if (i.startsWith(indent) && (near == null || i.length() < near.length())) near = i;
    if (near == null) return indent;
    String has = indents.get(near);
    String less = near.substring(indent.length());
    int cut = (from.isEmpty() ? less : less.replace(from, into)).length();
    return cut <= has.length() ? has.substring(0, has.length() - cut) : indent;
  }

  /** 여러 줄을 감싼 주석. 문자열에 든 /* 를 세지 않게 줄 앞에서 시작한 것만 본다. */
  private static final Pattern COMMENT = Pattern.compile("(?s)<!--.*?-->|<%--.*?--%>|(?m:^)[ \\t]*/\\*.*?\\*/");

  /** 주석을 가린 글. 길이와 줄은 그대로다. 주석으로 남긴 기존 코드에도 같은 줄이 있을 때 쓴다. */
  private static String live(String text) { return COMMENT.matcher(text).replaceAll(m -> m.group().replaceAll("[^\n]", "\1")); }

  public static final int NONE = -1;
  public static final int MANY = -2;

  /** want 의 줄들이 이어서 있는 첫 줄의 차례. 없으면 NONE, 여러 곳이면 MANY. how 는 같게 볼 모양. */
  private static int only(String text, List<int[]> lines, String[] want, int how) {
    int found = first(text, lines, want, how);
    return found == MANY ? first(live(text), lines, want, how) : found;
  }

  private static int first(String text, List<int[]> lines, String[] want, int how) {
    int found = NONE;
    for (int i = 0; i + want.length <= lines.size(); i++) {
      boolean same = true;
      for (int k = 0; same && k < want.length; k++) same = alike(text, lines.get(i + k)[0], lines.get(i + k)[1], want[k], how);
      if (!same) continue;
      if (found >= 0) return MANY;
      found = i;
    }
    return found;
  }

  /** text 의 [from, to) 가 want 와 같은가. 줄 앞뒤 빈칸은 보지 않는다. SPACED 여도 문자열 안의 빈칸은 글자 그대로 견준다. */
  private static boolean alike(String text, int from, int to, String want, int how) {
    int k = 0;
    int end = want.length();
    boolean plain = how != STRIPPED;
    while (from < to && Character.isWhitespace(plain ? usual(text.charAt(from)) : text.charAt(from))) from++;
    while (to > from && Character.isWhitespace(plain ? usual(text.charAt(to - 1)) : text.charAt(to - 1))) to--;
    while (k < end && Character.isWhitespace(plain ? usual(want.charAt(k)) : want.charAt(k))) k++;
    while (end > k && Character.isWhitespace(plain ? usual(want.charAt(end - 1)) : want.charAt(end - 1))) end--;
    if (!plain) return to - from == end - k && text.regionMatches(from, want, k, end - k);
    char quote = 0;
    boolean escaped = false;
    while (from < to && k < end) {
      char a = usual(text.charAt(from++));
      char b = usual(want.charAt(k++));
      if (how == SPACED && quote == 0 && Character.isWhitespace(a) && Character.isWhitespace(b)) {
        while (Character.isWhitespace(usual(text.charAt(from)))) from++;
        while (Character.isWhitespace(usual(want.charAt(k)))) k++;
        continue;
      }
      if (a != b) return false;
      if (escaped) escaped = false;
      else if (quote != 0 && a == '\\') escaped = true;
      else if (quote == 0 && (a == '"' || a == '\'')) quote = a;
      else if (a == quote) quote = 0;
    }
    return from == to && k == end;
  }

  /** 모양만 다른 따옴표 · 하이픈 · 빈칸을 보통 글자로. */
  private static char usual(char c) {
    return switch (c) {
      case '‘', '’', '‚', '‛' -> '\'';
      case '“', '”', '„', '‟' -> '"';
      case '‐', '‑', '‒', '–', '—', '―' -> '-';
      case '\u00a0' -> ' ';
      default -> c;
    };
  }

  private static String plain(String s) {
    char[] c = s.toCharArray();
    for (int k = 0; k < c.length; k++) c[k] = usual(c[k]);
    return new String(c);
  }

  /** AI 가 문자를 다르게 적은 답을 소스의 문자로 되돌린다: 안 바꾼 줄은 소스 그대로, 바꾼 줄은 소스에 그런 문자가 없을 때만 보통 문자로. */
  private static String typed(String source, String to) {
    boolean usual = plain(source).equals(source);
    List<String> out = new ArrayList<>();
    for (String line : to.split("\n", -1)) {
      String kept = usual ? plain(line) : line;
      for (String has : source.split("\n")) if (plain(has).strip().equals(plain(line).strip())) kept = indent(line) + has.strip();
      out.add(kept);
    }
    return String.join("\n", out);
  }

  private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}_]{3,}");
  /** 비슷한 줄로 보려면 첫 줄의 낱말이 이만큼은 들어 있어야 한다. */
  private static final double ALIKE = 0.5;
  /** 비슷한 줄의 앞뒤로 같이 보일 줄 수. */
  private static final int AROUND = 2;

  /** 견주는 줄 수와 보이는 줄 수의 한도. */
  private static final int COMPARED = 40;

  /** 자리를 찾지 못한 글의 줄들과 차례까지 가장 비슷한 곳을, 줄 번호를 붙여 앞뒤 줄과 함께. 비슷한 곳이 없으면 빈 글. */
  public static String nearest(String text, String search) {
    List<Set<String>> want = new ArrayList<>();
    int all = 0;
    for (String l : LINE.split(search.strip(), 2)[0].lines().filter(l -> !l.isBlank()).limit(COMPARED).toList()) {
      Set<String> words = new HashSet<>();
      for (Matcher m = WORD.matcher(l.toLowerCase(Locale.ROOT)); m.find(); ) words.add(m.group());
      all += words.size();
      want.add(words);
    }
    if (all == 0) return "";
    String[] lines = text.split("\n", -1);
    // 소스의 줄마다 그 줄에 있는 낱말들. 빈 줄은 세지 않는다.
    List<Integer> at = new ArrayList<>();
    List<String> low = new ArrayList<>();
    for (int k = 0; k < lines.length; k++) {
      if (lines[k].isBlank()) continue;
      at.add(k);
      low.add(lines[k].toLowerCase(Locale.ROOT));
    }
    int best = -1;
    int most = 0;
    for (int k = 0; k < at.size(); k++) {
      int n = 0;
      for (int i = 0; i < want.size() && k + i < at.size(); i++) for (String w : want.get(i)) if (low.get(k + i).contains(w)) n++;
      if (n > most) {
        most = n;
        best = k;
      }
    }
    if (most < all * ALIKE) return "";
    int last = at.get(Math.min(at.size(), best + want.size()) - 1);
    StringBuilder b = new StringBuilder();
    for (int k = Math.max(0, at.get(best) - AROUND); k <= Math.min(lines.length - 1, last + AROUND); k++) b.append(k + 1).append(": ").append(lines[k]).append('\n');
    return b.toString();
  }

  /** 도구가 보인 줄 번호: 「12⇥글」 · 「12: 글」 · 「12- 글」. */
  private static final Pattern NUMBERED = Pattern.compile("[ \\t]*(\\d{1,6})(?:\\t|: |- |:$)(.*)");

  /** 소스를 읽을 때 본 줄 번호까지 베껴 쓴 묶음에서 번호를 뗀 답. SEARCH 의 모든 줄에 이어지는 번호가 있고, 그대로는 texts(지금 소스의 글들) 어디에도 없을 때만이다. */
  public static String unnumbered(String answer, Collection<String> texts) {
    StringBuilder out = new StringBuilder();
    int from = 0;
    for (int[] at : blocks(answer)) {
      String block = answer.substring(at[0], at[1]);
      List<String> now = new ArrayList<>();
      int part = 0;
      int next = -1;
      boolean all = true;
      for (String l : block.split("\n", -1)) {
        boolean split = part == 1 && SPLIT.matcher(l).matches();
        Matcher m = NUMBERED.matcher(l);
        if (part == 0) part = 1;
        else if (split) part = 2;
        else if (m.matches() && !CLOSE.matcher(l).matches()) {
          int n = Integer.parseInt(m.group(1));
          if (part == 1) {
            all &= next < 0 || n == next;
            next = n + 1;
          }
          l = m.group(2);
        }
        else if (part == 1 && !l.isBlank()) all = false;
        now.add(l);
      }
      out.append(answer, from, at[0]).append(all && next >= 0 && texts.stream().allMatch(t -> find(t, block)[0] == NONE) ? String.join("\n", now) : block);
      from = at[1];
    }
    return out.append(answer.substring(from)).toString();
  }

  /** search 가 줄의 처음부터 있는 자리. 긴 줄의 끝부분만 같은 것은 세지 않는다. */
  private static int line(String text, String search, int from) {
    int at = text.indexOf(search, from);
    while (at > 0 && text.charAt(at - 1) != '\n') at = text.indexOf(search, at + 1);
    return at;
  }

  /** 첫 줄 뒤의 줄들을 from 들여쓰기에서 to 들여쓰기로 옮긴 글. to 가 탭이고 text 가 빈칸 2 · 4 개씩 들여 썼으면 그만큼을 탭으로 바꾼다. */
  public static String indented(String text, String from, String to) { return indented(text, from, to, Integer.MAX_VALUE); }

  /** 탭으로 바꾸는 것은 levels 단계까지다. SQL 의 줄 맞춤 빈칸은 그대로 둔다. */
  public static String indented(String text, String from, String to, int levels) {
    if (from.equals(to)) return text;
    String[] lines = text.split("\n", -1);
    int unit = to.indexOf('\t') < 0 || from.indexOf('\t') >= 0 ? 0 : unit(lines, from.length());
    StringBuilder b = new StringBuilder();
    for (String line : lines) {
      if (b.isEmpty() || line.isBlank() || !line.startsWith(from)) b.append(line).append('\n');
      else {
        String rest = line.substring(from.length());
        int tabs = unit == 0 ? 0 : Math.min(levels, indent(rest).length() / unit);
        b.append(to).append("\t".repeat(tabs)).append(rest.substring(tabs * unit)).append('\n');
      }
    }
    return b.substring(0, b.length() - 1);
  }

  /** 첫 줄 뒤에서 base 보다 더 들여 쓴 가장 작은 빈칸 수. 2 · 4 가 아니거나 탭을 섞어 썼으면 0. */
  private static int unit(String[] lines, int base) {
    int least = Integer.MAX_VALUE;
    for (int k = 1; k < lines.length; k++) {
      String indent = indent(lines[k]);
      if (indent.indexOf('\t') >= 0) return 0;
      // 주석의 별표는 한 칸 더 들어간다.
      if (indent.length() > base && !lines[k].isBlank() && !lines[k].stripLeading().startsWith("*")) least = Math.min(least, indent.length() - base);
    }
    return least == 2 || least == 4 ? least : 0;
  }

  /** at 이 있는 줄의 들여쓰기. */
  public static String indentAt(String text, int at) { return indent(text.substring(text.lastIndexOf('\n', at - 1) + 1, text.indexOf('\n', at) < 0 ? text.length() : text.indexOf('\n', at))); }

  private static String indent(String line) { return line.substring(0, line.length() - line.stripLeading().length()); }
}
