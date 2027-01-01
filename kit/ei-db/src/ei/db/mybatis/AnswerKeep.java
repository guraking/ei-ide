package ei.db.mybatis;

import ei.db.ai.AiLinks;
import ei.db.front.Hunks;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 「기존 코드 주석 처리」: 고친 글에, 바뀐 곳의 기존 코드를 주석으로 남긴다. IntelliJ 클래스를 쓰지 않는다.
 * 쿼리와 메서드는 바뀐 줄만이 아니라 통째로 남기고, 그 밖의 곳은 바뀐 줄만 남긴다.
 */
final class AnswerKeep {
  private AnswerKeep() {}

  private static final Set<String> SLASH = Set.of("java", "kt", "kts", "groovy", "gradle", "js", "mjs", "cjs", "ts", "mts", "cts", "jsx", "tsx");
  private static final Set<String> JSX = Set.of("jsx", "tsx");
  private static final Set<String> CSS = Set.of("css", "scss", "less");
  private static final Set<String> JSP = Set.of("jsp", "jspf", "tag");
  private static final Set<String> MARKUP = Set.of("xml", "vue", "html", "htm", "jsp", "jspf", "tag");
  /** 이보다 긴 메서드(setup 등)는 바뀐 줄만 남긴다. */
  private static final int LONG_LINES = 150;
  /** 들여쓴 줄에 있는 것은 .vue 의 구역이 아니다. */
  private static final Pattern VUE_CODE = Pattern.compile("(?ims)^<(script|style)\\b[^>]*>(.*?)^</\\1\\s*>");
  private static final Pattern HTML_CODE = Pattern.compile("(?is)<(script|style)\\b[^>]*>(.*?)</\\1\\s*>");
  private static final Pattern PUG = Pattern.compile("(?im)^<template\\b[^>]*\\blang\\s*=\\s*[\"'](?:pug|jade)");
  private static final Pattern TAG = Pattern.compile("(?s)<!--.*?-->|<%.*?%>|<!\\[CDATA\\[.*?]]>|</?[A-Za-z](?:[^>\"']|\"[^\"]*\"|'[^']*')*+>");
  /** 문자열과 주석. ' 와 " 는 줄을 넘지 않는다. */
  private static final Pattern TOKEN = Pattern.compile("(?s)/\\*.*?\\*/|//[^\\n]*|\"\"\".*?\"\"\"|\"(?:\\\\.|[^\"\\\\\\n])*+\"?|'(?:\\\\.|[^'\\\\\\n])*+'?|`(?:\\\\.|[^`\\\\])*+`");
  private static final Pattern SQL_TOKEN = Pattern.compile("(?s)/\\*.*?\\*/|--[^\\n]*|'[^']*+'");
  private static final Pattern SECTION_EDGE = Pattern.compile("(?i)</?(?:script|style)\\b");

  /** 주석을 남길 수 있는 파일인가. */
  static boolean can(String name) {
    String ext = ext(name);
    return SLASH.contains(ext) || CSS.contains(ext) || MARKUP.contains(ext) || ext.equals("sql");
  }

  /** after 에 before 의 바뀐 코드를 주석으로 남긴 글. 남길 것이 없으면 after, 주석을 넣을 수 없는 자리면 null. */
  static @Nullable String of(String name, String before, String after) {
    if (!can(name) || PUG.matcher(after).find()) return null;
    if (before.equals(after)) return after;
    List<Hunks.Change> changes = AnswerWhole.changes(before, after);
    if (changes.isEmpty()) return null;
    String[] old = before.split("\n", -1);
    String[] now = after.split("\n", -1);
    // 고친 글의 줄 → 그 위에 넣을 주석.
    Map<Integer, String> notes = new TreeMap<>();
    for (int[] r : regions(ext(name), before, old, after, changes)) {
      List<String> lines = List.of(old).subList(r[0], r[1]);
      if (String.join("", lines).isBlank()) continue;
      int line = Math.min(shifted(r[0], changes), now.length - 1);
      String note = null;
      for (int from = -1; note == null && from != line; ) {
        from = line;
        int at = offset(now, line);
        Place p = place(name, after, at);
        if (p == null) return null;
        if (p.at < 0) break;
        line = line(after, p.at);
        if (line != from) continue;
        note = comment(p.style, lines, ext(name).equals("java"));
        if (note == null) return null;
      }
      // 주석 안에서 바뀐 것은 남기지 않는다.
      if (note != null) notes.merge(line, note, String::concat);
    }
    StringBuilder out = new StringBuilder();
    for (int k = 0; k < now.length; k++) out.append(notes.getOrDefault(k, "")).append(now[k]).append(k + 1 < now.length ? "\n" : "");
    return out.toString();
  }

  private static String ext(String name) { return name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT); }

  /** 남길 줄들 [시작, 끝). 서로 겹치지 않는다. */
  private static List<int[]> regions(String ext, String before, String[] old, String after, List<Hunks.Change> changes) {
    List<int[]> units = new ArrayList<>();
    if (ext.equals("xml")) {
      for (MapperDoc.Node n : AnswerMerge.parts(MapperDoc.parse(before)).values()) units.add(new int[]{line(before, n.start), line(before, n.end - 1) + 1});
    }
    else if (SLASH.contains(ext) || ext.equals("vue")) {
      for (int[] u : AiLinks.units(before, !ext.equals("java"))) {
        int from = line(before, u[0]);
        // 앞 문장 끝의 주석부터 잡히기도 한다.
        if (!before.substring(offset(old, from), u[0]).isBlank()) from++;
        int to = line(before, u[1] - 1) + 1;
        while (from < to && old[from].isBlank()) from++;
        if (from < to && (JSX.contains(ext) || to - from <= LONG_LINES)) units.add(new int[]{from, to});
      }
    }
    String all = "\n" + after + "\n";
    // 옆에 새로 넣기만 해 그대로인 것은 남길 것이 없다.
    units.removeIf(u -> all.contains("\n" + String.join("\n", List.of(old).subList(u[0], u[1])) + "\n"));
    List<int[]> out = new ArrayList<>();
    for (Hunks.Change c : changes) {
      int[] r = {c.fromA(), c.toA()};
      boolean unit = false;
      for (int[] u : units) {
        if (c.fromA() == c.toA() ? c.fromA() <= u[0] || c.fromA() >= u[1] : c.fromA() >= u[1] || c.toA() <= u[0]) continue;
        r = new int[]{Math.min(r[0], u[0]), Math.max(r[1], u[1])};
        unit = true;
      }
      if (!unit && bare(ext, old, r).equals(bare(ext, after.split("\n", -1), new int[]{c.fromB(), c.toB()}))) continue;
      int[] last = out.isEmpty() ? null : out.get(out.size() - 1);
      if (last != null && r[0] < last[1]) last[1] = Math.max(last[1], r[1]);
      else out.add(r);
    }
    return out;
  }

  private static String bare(String ext, String[] lines, int[] r) {
    String text = String.join("\n", List.of(lines).subList(r[0], r[1]));
    return ext.equals("java") ? AnswerMerge.bare(text) : text.replaceAll("\\s", "");
  }

  /** 고치기 전의 줄 line 이 고친 글에서는 몇째 줄인지. */
  private static int shifted(int line, List<Hunks.Change> changes) {
    int by = 0;
    for (Hunks.Change c : changes) if (c.toA() <= line && c.fromA() < line) by = c.toB() - c.toA();
    return line + by;
  }

  private enum Style { SLASHES, DASHES, STARS, XML, JSP }

  /** 주석을 넣을 수 있는 자리와 모양. at 이 음수면 주석 안이다. */
  private record Place(int at, Style style) {}

  /** at 에 주석을 넣을 수 있는지. 문자열이나 태그 안이면 그것이 시작하는 자리, 넣을 수 없으면 null. */
  private static @Nullable Place place(String name, String text, int at) {
    String ext = ext(name);
    if (ext.equals("sql")) return token(SQL_TOKEN, text, 0, text.length(), at, Style.DASHES);
    if (CSS.contains(ext)) return token(TOKEN, text, 0, text.length(), at, Style.STARS);
    if (SLASH.contains(ext)) return JSX.contains(ext) && deep(text, at) ? null : token(TOKEN, text, 0, text.length(), at, Style.SLASHES);
    String markup = text;
    if (!ext.equals("xml")) {
      StringBuilder b = new StringBuilder(text);
      Matcher m = (ext.equals("vue") ? VUE_CODE : HTML_CODE).matcher(text);
      while (m.find()) {
        if (m.start(2) < at && at <= m.end(2)) return token(TOKEN, text, m.start(2), m.end(2), at, m.group(1).equalsIgnoreCase("style") ? Style.STARS : Style.SLASHES);
        b.replace(m.start(2), m.end(2), " ".repeat(m.end(2) - m.start(2)));
      }
      markup = b.toString();
    }
    return token(TAG, markup, 0, markup.length(), at, JSP.contains(ext) ? Style.JSP : Style.XML);
  }

  private static Place token(Pattern tokens, String text, int from, int to, int at, Style style) {
    Matcher m = tokens.matcher(text).region(from, to);
    while (m.find() && m.start() < at) {
      if (at >= m.end()) continue;
      String s = m.group();
      return new Place(s.startsWith("/*") || s.startsWith("<!--") || s.startsWith("<%--") ? -1 : m.start(), style);
    }
    return new Place(at, style);
  }

  /** 괄호 안인가. JSX 의 태그 사이에서는 // 가 글자로 나온다. */
  private static boolean deep(String text, int at) {
    String code = TOKEN.matcher(text).replaceAll(m -> " ".repeat(m.end() - m.start()));
    int depth = 0;
    for (int k = 0; k < at; k++) {
      if ("({[".indexOf(code.charAt(k)) >= 0) depth++;
      else if (")}]".indexOf(code.charAt(k)) >= 0) depth--;
    }
    return depth > 0;
  }

  /** 줄들을 주석으로. 끝에 줄바꿈이 붙는다. 스크립트 구역을 넘는 줄이면 null. 자바에는 구역이 없다. */
  private static @Nullable String comment(Style style, List<String> lines, boolean java) {
    if (!java && SECTION_EDGE.matcher(String.join("\n", lines)).find() && style != Style.XML && style != Style.JSP) return null;
    StringBuilder b = new StringBuilder();
    if (style == Style.SLASHES || style == Style.DASHES) {
      int indent = Integer.MAX_VALUE;
      for (String l : lines) if (!l.isBlank()) indent = Math.min(indent, l.length() - l.stripLeading().length());
      String mark = style == Style.SLASHES ? "//" : "--";
      String has = "";
      for (String l : lines) if (!l.isBlank()) has = l.substring(0, indent);
      for (String l : lines) b.append(has).append(mark).append(l.isBlank() ? "" : " " + l.substring(indent)).append('\n');
      return b.toString();
    }
    int first = 0;
    while (lines.get(first).isBlank()) first++;
    int last = lines.size();
    while (lines.get(last - 1).isBlank()) last--;
    String text = String.join("\n", lines.subList(first, last)).stripTrailing();
    int at = text.length() - text.stripLeading().length();
    String body = text.substring(at);
    // 안에 든 주석 표시가 바깥 주석을 닫거나 XML 을 깨지 않게 띄운다.
    body = switch (style) {
      case STARS -> body.replace("*/", "* /");
      case JSP -> body.replace("--%>", "-- %>");
      default -> body.replaceAll("-(?=-)", "- ");
    };
    String open = style == Style.STARS ? "/* " : style == Style.JSP ? "<%-- " : "<!-- ";
    String close = style == Style.STARS ? " */" : style == Style.JSP ? " --%>" : " -->";
    return b.append(text, 0, at).append(open).append(body).append(close).append('\n').toString();
  }

  private static int offset(String[] lines, int line) {
    int at = 0;
    for (int k = 0; k < line; k++) at += lines[k].length() + 1;
    return at;
  }

  private static int line(String text, int at) {
    int n = 0;
    for (int k = 0; k < at; k++) if (text.charAt(k) == '\n') n++;
    return n;
  }
}
