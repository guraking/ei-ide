package ei.db.ts;

import ei.db.ts.TsGen.Iface;
import ei.db.ts.TsGen.Prop;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 이미 있는 .ts 글 다루기: 맨 위 interface · type 선언 찾기, 만든 선언을 그 글에 넣기(같은 이름은 바꿔 쓰고 없는 것만 덧붙임),
 * 자바에서 만든 선언과 견주기. IntelliJ 에 기대지 않는다.
 */
public final class TsFile {
  private TsFile() {}

  /**
   * 선언 하나. start 는 export(없으면 interface · type) 자리, end 는 끝 다음 자리. body 는 { } 안 글(객체 꼴이 아니면 null).
   * typeParams 는 형식 변수 이름, parents 는 extends 뒤 글 그대로(Base<Row> 처럼 인자 포함).
   */
  public record Decl(String name, int start, int end, boolean isInterface, List<String> typeParams, List<String> parents, String body, String alias) {}

  public record MergeResult(String text, List<String> replaced, List<String> added) {}

  public enum Diff { NO_INTERFACE, MISSING_IN_TS, MISSING_IN_JAVA, TYPE, NAME_CASE, RENAMED }

  /** 견준 결과 한 줄. javaField · tsField 는 해당 쪽이 없으면 "". */
  public record Row(String iface, String javaField, String javaType, String tsField, String tsType, Diff diff) {}

  private static final Pattern DECL = Pattern.compile("(export\\s+)?(declare\\s+)?(interface|type)\\s+([A-Za-z_$][\\w$]*)");
  private static final Pattern PROP = Pattern.compile("(?s)(readonly\\s+)?(?:(['\"])(.*?)\\2|([A-Za-z_$][\\w$]*))\\s*(\\?)?\\s*:\\s*(.+)");
  private static final Pattern ARRAY_GENERIC = Pattern.compile("(?:Readonly)?Array<([^<>]*)>");
  private static final Pattern PARENT_NAME = Pattern.compile("[A-Za-z_$][\\w$.]*");
  private static final Set<String> LOOSE = Set.of("any", "unknown", "object");

  // ---- 찾기 ----

  /** 맨 위(괄호 밖)의 interface · type 선언들. 주석 · 글자 안의 것은 보지 않는다. */
  public static List<Decl> scan(String ts) {
    String m = mask(ts);
    List<Decl> r = new ArrayList<>();
    int depth = 0;
    int k = 0;
    while (k < m.length()) {
      char c = m.charAt(k);
      if (c == '{' || c == '(' || c == '[') { depth++; k++; continue; }
      if (c == '}' || c == ')' || c == ']') { depth = Math.max(0, depth - 1); k++; continue; }
      boolean wordStart = k == 0 || !Character.isJavaIdentifierPart(m.charAt(k - 1));
      if (depth == 0 && wordStart && (c == 'e' || c == 'i' || c == 't' || c == 'd')) {
        Matcher d = DECL.matcher(m);
        d.region(k, m.length());
        if (d.lookingAt() && (d.end() >= m.length() || !Character.isJavaIdentifierPart(m.charAt(d.end())))) {
          Decl decl = d.group(3).equals("interface") ? iface(ts, m, k, d) : alias(ts, m, k, d);
          if (decl != null) {
            r.add(decl);
            k = decl.end();
            continue;
          }
        }
      }
      k++;
    }
    return r;
  }

  private static Decl iface(String ts, String m, int start, Matcher d) {
    int open = m.indexOf('{', d.end());
    if (open < 0) return null;
    int close = match(m, open);
    if (close < 0) return null;
    String header = ts.substring(d.end(), open);
    return new Decl(d.group(4), start, close + 1, true, typeParams(header), parents(header), ts.substring(open + 1, close), null);
  }

  private static Decl alias(String ts, String m, int start, Matcher d) {
    int eq = m.indexOf('=', d.end());
    if (eq < 0) return null;
    // type 이름 [<형식 변수>] = … 꼴만(import type X from … 는 선언이 아니다).
    String between = m.substring(d.end(), eq).strip();
    if (!between.isEmpty() && !(between.startsWith("<") && between.endsWith(">"))) return null;
    int depth = 0;
    int k = eq + 1;
    int lastSolid = eq + 1;
    while (k < m.length()) {
      char c = m.charAt(k);
      if (c == '{' || c == '(' || c == '[' || c == '<') depth++;
      else if (c == '}' || c == ')' || c == ']' || (c == '>' && m.charAt(k - 1) != '=')) depth--;
      else if (depth == 0 && c == ';') { lastSolid = k + 1; break; }
      else if (depth == 0 && c == '\n' && nextLineStartsDecl(m, k + 1)) break;
      if (!Character.isWhitespace(c)) lastSolid = k + 1;
      k++;
    }
    String value = ts.substring(eq + 1, lastSolid).strip();
    if (value.endsWith(";")) value = value.substring(0, value.length() - 1).strip();
    String body = null;
    String mv = m.substring(eq + 1, lastSolid).strip();
    if (mv.startsWith("{")) {
      int open = m.indexOf('{', eq);
      int close = match(m, open);
      if (close > 0) body = ts.substring(open + 1, close);
    }
    return new Decl(d.group(4), start, lastSolid, false, typeParams(ts.substring(d.end(), eq)), List.of(), body, body == null ? value : null);
  }

  private static boolean nextLineStartsDecl(String m, int from) {
    int k = from;
    while (k < m.length() && (m.charAt(k) == ' ' || m.charAt(k) == '\t' || m.charAt(k) == '\r' || m.charAt(k) == '\n')) k++;
    if (k >= m.length()) return true;
    String rest = m.substring(k, Math.min(m.length(), k + 20));
    return rest.startsWith("export") || rest.startsWith("interface") || rest.startsWith("type ") || rest.startsWith("import")
           || rest.startsWith("const ") || rest.startsWith("function") || rest.startsWith("declare") || rest.startsWith("enum ");
  }

  /** 머리 글(이름 뒤 · { 앞)의 extends 뒤를 맨 위 쉼표로 나눈 것(Base<Row> 처럼 인자 포함). */
  private static List<String> parents(String header) {
    int ext = header.indexOf("extends");
    if (ext < 0) return List.of();
    String s = header.substring(ext + "extends".length());
    // 형식 변수 extends(<T extends X>) 가 먼저 나오면 그 뒤의 extends 를 본다.
    int close = header.indexOf('>');
    if (header.strip().startsWith("<") && close > ext) {
      int again = header.indexOf("extends", close);
      if (again < 0) return List.of();
      s = header.substring(again + "extends".length());
    }
    return topSplit(s);
  }

  /** 머리 글 맨 앞 <T, U extends X> 의 변수 이름들. */
  private static List<String> typeParams(String header) {
    String h = header.strip();
    if (!h.startsWith("<")) return List.of();
    int depth = 0;
    for (int k = 0; k < h.length(); k++) {
      if (h.charAt(k) == '<') depth++;
      if (h.charAt(k) == '>' && --depth == 0) {
        List<String> r = new ArrayList<>();
        for (String p : topSplit(h.substring(1, k))) {
          Matcher n = PARENT_NAME.matcher(p);
          if (n.lookingAt()) r.add(n.group());
        }
        return r;
      }
    }
    return List.of();
  }

  /** <> · () · {} 바깥 쉼표로 나눈다(앞뒤 빈칸 뺌, 빈 것 뺌). */
  private static List<String> topSplit(String s) {
    List<String> r = new ArrayList<>();
    int depth = 0;
    StringBuilder cur = new StringBuilder();
    for (char c : (s + ",").toCharArray()) {
      if (c == '<' || c == '(' || c == '{' || c == '[') depth++;
      if (c == '>' || c == ')' || c == '}' || c == ']') depth--;
      if (c == ',' && depth == 0) {
        if (!cur.toString().isBlank()) r.add(cur.toString().strip());
        cur.setLength(0);
        continue;
      }
      cur.append(c);
    }
    return r;
  }

  /** 여는 괄호 자리 open 의 짝 자리(mask 글 기준). 없으면 -1. */
  private static int match(String m, int open) {
    int depth = 0;
    for (int k = open; k < m.length(); k++) {
      char c = m.charAt(k);
      if (c == '{') depth++;
      else if (c == '}' && --depth == 0) return k;
    }
    return -1;
  }

  /** 주석 · 글자(따옴표 · 백틱) 안을 빈칸으로 바꾼 글(줄바꿈 · 길이는 그대로). 괄호 세기 · 선언 찾기에 쓴다. */
  static String mask(String s) {
    StringBuilder b = new StringBuilder(s);
    int k = 0;
    int n = s.length();
    while (k < n) {
      char c = s.charAt(k);
      if (c == '/' && k + 1 < n && s.charAt(k + 1) == '/') {
        while (k < n && s.charAt(k) != '\n') b.setCharAt(k++, ' ');
      } else if (c == '/' && k + 1 < n && s.charAt(k + 1) == '*') {
        int end = s.indexOf("*/", k + 2);
        end = end < 0 ? n : end + 2;
        for (; k < end; k++) if (s.charAt(k) != '\n') b.setCharAt(k, ' ');
      } else if (c == '\'' || c == '"' || c == '`') {
        k++;
        while (k < n && s.charAt(k) != c) {
          if (s.charAt(k) == '\\') b.setCharAt(k++, ' ');
          if (k < n && s.charAt(k) != '\n') b.setCharAt(k, ' ');
          k++;
        }
        k++;
      } else {
        k++;
      }
    }
    return b.toString();
  }

  /** interface 몸 글에서 속성들(메서드 · [key: string] 꼴 · 주석은 뺀다). */
  public static List<Prop> props(String body) {
    String m = mask(body);
    List<Prop> r = new ArrayList<>();
    int depth = 0;
    int from = 0;
    for (int k = 0; k <= m.length(); k++) {
      char c = k < m.length() ? m.charAt(k) : ';';
      if (c == '{' || c == '(' || c == '[' || c == '<') depth++;
      else if (c == '}' || c == ')' || c == ']' || (c == '>' && k > 0 && m.charAt(k - 1) != '=')) depth--;
      boolean end = depth <= 0 && (c == ';' || c == ',' || (c == '\n' && lineDone(m, from, k)));
      if (k == m.length()) end = true;
      if (!end) continue;
      prop(r, body.substring(from, k), m.substring(from, k));
      from = k + 1;
      depth = Math.max(depth, 0);
    }
    return r;
  }

  /** 줄바꿈에서 속성을 끝내도 되는가: 이 줄까지 '이름: 형식' 이 다 나왔고, 다음 줄이 | · & 로 이어지지 않는다. */
  private static boolean lineDone(String m, int from, int k) {
    String cur = m.substring(from, k).strip();
    if (cur.isEmpty() || !cur.contains(":")) return false;
    if (cur.endsWith("|") || cur.endsWith("&") || cur.endsWith(":") || cur.endsWith("=>")) return false;
    int j = k + 1;
    while (j < m.length() && Character.isWhitespace(m.charAt(j))) j++;
    return j >= m.length() || (m.charAt(j) != '|' && m.charAt(j) != '&');
  }

  private static void prop(List<Prop> r, String raw, String masked) {
    String m = masked.strip();
    if (m.isEmpty() || m.startsWith("[")) return;
    int colon = m.indexOf(':');
    int paren = m.indexOf('(');
    if (colon < 0 || (paren >= 0 && paren < colon)) return;
    // 이름 · 형식은 원래 글에서(글자 형식 'A' | 'B' 를 살린다). 앞뒤 주석은 mask 기준으로 잘라 낸다.
    int lead = 0;
    while (lead < masked.length() && Character.isWhitespace(masked.charAt(lead))) lead++;
    int tail = masked.length();
    while (tail > lead && Character.isWhitespace(masked.charAt(tail - 1))) tail--;
    String text = raw.substring(lead, tail);
    Matcher p = PROP.matcher(text);
    if (!p.matches()) return;
    String name = p.group(3) != null ? p.group(3) : p.group(4);
    String type = stripComments(p.group(6)).strip();
    r.add(new Prop(name, type, p.group(5) != null));
  }

  private static String stripComments(String s) {
    String m = mask(s);
    StringBuilder b = new StringBuilder();
    for (int k = 0; k < s.length(); k++) {
      char c = s.charAt(k);
      boolean blanked = m.charAt(k) == ' ' && c != ' ';
      boolean inString = blanked && insideString(s, k);
      b.append(blanked && !inString ? ' ' : c);
    }
    return b.toString().replaceAll("\\s+", " ");
  }

  /** k 가 따옴표 글 안인가(주석이 아니라). mask 가 둘 다 지우므로 앞에서부터 다시 센다. */
  private static boolean insideString(String s, int pos) {
    char quote = 0;
    for (int k = 0; k < pos; k++) {
      char c = s.charAt(k);
      if (quote != 0) {
        if (c == '\\') { k++; continue; }
        if (c == quote) quote = 0;
        continue;
      }
      if (c == '/' && k + 1 < s.length() && (s.charAt(k + 1) == '/' || s.charAt(k + 1) == '*')) return false;
      if (c == '\'' || c == '"' || c == '`') quote = c;
    }
    return quote != 0;
  }

  // ---- 파일에 넣기 ----

  /**
   * existing 에 generated 의 선언들을 넣는다. 같은 이름이 있으면 그 선언(export 부터 끝까지)만 바꿔 쓰고 앞 주석은 둔다.
   * 없는 것은 만든 글의 앞 주석과 함께 끝에 덧붙인다.
   */
  public static MergeResult merge(String existing, String generated) {
    List<Decl> gen = scan(generated);
    Map<String, Decl> old = new LinkedHashMap<>();
    for (Decl d : scan(existing)) old.putIfAbsent(d.name(), d);
    List<Decl> replace = new ArrayList<>();
    Map<Decl, String> replaceText = new HashMap<>();
    List<String> replaced = new ArrayList<>();
    List<String> added = new ArrayList<>();
    StringBuilder tail = new StringBuilder();
    int prevEnd = 0;
    for (Decl g : gen) {
      Decl o = old.get(g.name());
      if (o != null) {
        replace.add(o);
        replaceText.put(o, generated.substring(g.start(), g.end()));
        replaced.add(g.name());
      } else {
        if (!tail.isEmpty()) tail.append("\n");
        tail.append(generated.substring(prevEnd, g.end()).strip()).append('\n');
        added.add(g.name());
      }
      prevEnd = g.end();
    }
    StringBuilder b = new StringBuilder(existing);
    replace.sort((x, y) -> Integer.compare(y.start(), x.start()));
    for (Decl o : replace) b.replace(o.start(), o.end(), replaceText.get(o));
    if (!tail.isEmpty()) {
      String head = b.toString().stripTrailing();
      b.setLength(0);
      b.append(head);
      if (!head.isEmpty()) b.append("\n\n");
      b.append(tail);
    }
    return new MergeResult(b.toString(), replaced, added);
  }

  // ---- 견주기 ----

  /** 자바에서 만든 선언들을 existing 의 같은 이름 선언과 견준다(부모 interface 의 속성도 같은 파일 안이면 넣어 본다). */
  public static List<Row> compare(String existing, List<Iface> java) {
    Map<String, Decl> ts = new LinkedHashMap<>();
    for (Decl d : scan(existing)) ts.putIfAbsent(d.name(), d);
    List<Row> rows = new ArrayList<>();
    for (Iface j : java) {
      Decl d = ts.get(j.name());
      if (d == null) {
        rows.add(new Row(j.name(), "", "", "", "", Diff.NO_INTERFACE));
        continue;
      }
      if (j.alias() != null) {
        String tsType = d.alias() != null ? d.alias() : "{…}";
        if (!compatible(j.alias(), tsType)) rows.add(new Row(j.name(), "", j.alias(), "", tsType, Diff.TYPE));
        continue;
      }
      Map<String, Prop> tp = new LinkedHashMap<>();
      for (Prop p : allProps(d, ts, new HashSet<>())) tp.put(p.name(), p);
      List<Prop> javaOnly = new ArrayList<>();
      for (Prop p : j.props()) {
        Prop t = tp.remove(p.name());
        if (t == null) javaOnly.add(p);
        else if (!compatible(p.type(), t.type())) rows.add(new Row(j.name(), p.name(), p.type(), t.name(), t.type(), Diff.TYPE));
      }
      for (Prop p : javaOnly) {
        Prop same = null;
        for (Prop t : tp.values()) if (loose(t.name()).equals(loose(p.name()))) same = t;
        if (same != null) {
          tp.remove(same.name());
          rows.add(new Row(j.name(), p.name(), p.type(), same.name(), same.type(), Diff.NAME_CASE));
        } else {
          rows.add(new Row(j.name(), p.name(), p.type(), "", "", Diff.MISSING_IN_TS));
        }
      }
      for (Prop t : tp.values()) rows.add(new Row(j.name(), "", "", t.name(), t.type(), Diff.MISSING_IN_JAVA));
    }
    return rows;
  }

  private static List<Prop> allProps(Decl d, Map<String, Decl> all, Set<String> seen) {
    List<Prop> r = new ArrayList<>();
    if (!seen.add(d.name())) return r;
    for (String p : d.parents()) {
      Matcher n = PARENT_NAME.matcher(p);
      if (!n.lookingAt()) continue;
      Decl parent = all.get(n.group());
      if (parent == null) continue;
      String rest = p.substring(n.end()).strip();
      List<String> args = rest.startsWith("<") && rest.endsWith(">") ? topSplit(rest.substring(1, rest.length() - 1)) : List.of();
      for (Prop q : allProps(parent, all, seen)) {
        String type = q.type();
        for (int k = 0; k < parent.typeParams().size() && k < args.size(); k++) {
          type = type.replaceAll("\\b" + Pattern.quote(parent.typeParams().get(k)) + "\\b", Matcher.quoteReplacement(args.get(k)));
        }
        r.add(new Prop(q.name(), type, q.optional()));
      }
    }
    if (d.body() != null) {
      for (Prop p : props(d.body())) {
        r.removeIf(x -> x.name().equals(p.name()));
        r.add(p);
      }
    }
    return r;
  }

  /** 대소문자 · _ · - 를 무시한 이름(partNo · part_no · PART_NO 를 같게 본다). */
  static String loose(String name) {
    return name.replace("_", "").replace("-", "").toLowerCase(Locale.ROOT);
  }

  /** 두 TS 형식이 함께 쓰일 수 있는가: null · undefined 를 빼고 겹치는 것이 있거나, 한쪽이 any 이거나, string 과 글자 묶음. */
  static boolean compatible(String a, String b) {
    Set<String> x = parts(a);
    Set<String> y = parts(b);
    if (x.isEmpty() || y.isEmpty()) return true;
    for (String s : x) if (LOOSE.contains(s)) return true;
    for (String s : y) if (LOOSE.contains(s)) return true;
    for (String s : x) if (y.contains(s)) return true;
    return (x.contains("string") && allLiterals(y)) || (y.contains("string") && allLiterals(x));
  }

  private static boolean allLiterals(Set<String> s) {
    for (String v : s) if (!(v.startsWith("'") || v.startsWith("\""))) return false;
    return true;
  }

  /** 형식 글을 맨 위 | 로 나눈 묶음(빈칸 없앰, Array<X> → X[], 'A' 와 "A" 같게, null · undefined 뺌). */
  static Set<String> parts(String type) {
    String t = type.replaceAll("\\s+", "");
    String prev;
    do {
      prev = t;
      t = ARRAY_GENERIC.matcher(t).replaceAll("$1[]");
    } while (!t.equals(prev));
    Set<String> r = new LinkedHashSet<>();
    int depth = 0;
    StringBuilder cur = new StringBuilder();
    for (char c : (t + "|").toCharArray()) {
      if (c == '<' || c == '(' || c == '{' || c == '[') depth++;
      if (c == '>' || c == ')' || c == '}' || c == ']') depth--;
      if (c == '|' && depth == 0) {
        String s = cur.toString();
        while (s.startsWith("(") && s.endsWith(")")) s = s.substring(1, s.length() - 1);
        if (s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) s = "'" + s.substring(1, s.length() - 1) + "'";
        if (!s.isEmpty() && !s.equals("null") && !s.equals("undefined")) r.add(s);
        cur.setLength(0);
        continue;
      }
      cur.append(c);
    }
    return r;
  }
}
