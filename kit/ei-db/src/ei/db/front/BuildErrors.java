package ei.db.front;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 화면 프로젝트의 타입 체크(tsc · vue-tsc)와 빌드(Vite · webpack)가 적은 글에서 에러를 읽는다. 에러의 file 은 app 기준 경로(/ 로 나눔). IntelliJ 클래스를 쓰지 않는다. */
public final class BuildErrors {
  private BuildErrors() {}

  /** 에러 하나에서 AI 에게 보일 줄 수. */
  private static final int LINES = 14;
  private static final Pattern ANSI = Pattern.compile("\\u001B\\[[0-9;?]*[A-Za-z]");
  private static final Pattern TSC = Pattern.compile("^(\\S.*?)\\((\\d+),\\d+\\): error (TS\\d+: .*)$");
  private static final Pattern TSC_BARE = Pattern.compile("^error (TS\\d+: .*)$");
  private static final String FILE = "((?:file://)?(?:[A-Za-z]:[\\\\/]|\\.{0,2}/)?[^\\s:\"'`()\\[\\]<>|?*]+\\.(?:vue|[cm]?[jt]sx?|s?css|sass|less|styl|json|html))(\\?[^\\s:\"'`)\\]]*)?";
  private static final Pattern PATH = Pattern.compile(FILE + "(?::(\\d+)|\\s\\((\\d+):\\d+\\))?");
  /** 에러가 난 자리를 적는 꼴. 앞의 것부터 본다. */
  private static final List<Pattern> PLACES = List.of(Pattern.compile("─\\[\\s*" + FILE + "(?::(\\d+))?"), Pattern.compile("(?m)^\\s*file: " + FILE + "(?::(\\d+))?"),
                                                      Pattern.compile("imported by \"?" + FILE + "()"), Pattern.compile("(?i)\\berror\\s+in\\s+" + FILE + "(?:[: ](\\d+))?"));
  private static final Pattern NOT_EXPORTED = Pattern.compile("(?:^|\\s)\"([^\"]+)\" is not exported by \"([^\"]+)\", imported by \"([^\"]+)\"");
  private static final Pattern WEBPACK = Pattern.compile("^\\s*(?i:(error|warning))\\s+in\\s+\\S.*$");
  private static final Pattern WEBPACK_END = Pattern.compile("^\\s*(?:(?:ERROR|WARNING|DONE|INFO)\\s{2,}.*|File\\s{2,}Size.*|webpack .* compiled .*|\\d+ (?:errors?|warnings?) .*)$");
  private static final Pattern ROLLDOWN = Pattern.compile("^\\s*\\[(?:[A-Z][A-Z_]+|plugin [^\\]]+)] .*$");
  private static final Pattern FRAME = Pattern.compile("^\\s*(>?)\\s*(\\d+)\\s*[|│:](?: (.*)|$)");
  private static final Pattern CARET = Pattern.compile("^[\\s|│·>]*(?:\\^|─*┬─*).*$");
  private static final Pattern STACK = Pattern.compile("^\\s*at (?:.*\\(.*\\)|.*(?:node_modules|node:|<anonymous>).*|async .*)$");
  private static final Pattern NOISE = Pattern.compile("^\\s*(?:(?:x|✗|✖) Build failed in .*|Build failed with \\d+ errors?:|error during build:|errors: \\[.*|[}{]|[─╯╰│ ]*╯?|JSON report written .*)$");

  /** 색 글자를 뺀 글. */
  public static String plain(String output) { return ANSI.matcher(output.replace("\r\n", "\n").replace('\r', '\n')).replaceAll(""); }

  // ---------------------------------------------------------------- 타입 체크

  public static List<JavacErrors.Error> types(String output, Path app) {
    List<JavacErrors.Error> out = new ArrayList<>();
    String[] lines = plain(output).split("\n");
    for (int i = 0; i < lines.length; i++) {
      Matcher m = TSC.matcher(lines[i]);
      Matcher bare = TSC_BARE.matcher(lines[i]);
      boolean head = m.matches();
      if (!head && !bare.matches()) continue;
      List<String> more = new ArrayList<>();
      while (i + 1 < lines.length && lines[i + 1].startsWith("  ")) more.add(lines[++i].strip());
      String detail = String.join("\n", more.subList(0, Math.min(more.size(), LINES)));
      if (!head) out.add(new JavacErrors.Error("", 0, bare.group(1).strip(), "", detail));
      else {
        String file = file(m.group(1), app);
        out.add(new JavacErrors.Error(file == null ? m.group(1).replace('\\', '/') : file, Integer.parseInt(m.group(2)), m.group(3).strip(), "", detail));
      }
    }
    return out;
  }

  // ---------------------------------------------------------------- 빌드

  /** failed 는 빌드가 실패로 끝났는가. 실패했는데 읽을 에러가 없으면 끝의 글을 파일 없는 에러 하나로. */
  public static List<JavacErrors.Error> build(String output, Path app, boolean failed) {
    List<String> lines = new ArrayList<>();
    for (String l : plain(output).split("\n")) if (!STACK.matcher(l).matches()) lines.add(l);
    List<JavacErrors.Error> out = new ArrayList<>();
    Set<String> seen = new LinkedHashSet<>();
    int from = -1;
    for (int i = 0; i < lines.size(); i++) if (lines.get(i).strip().equals("error during build:")) from = i + 1;
    // 없는 export 를 import 해도 경고만 하고 빌드를 끝내는 판이 있다. 화면을 열면 그 자리에서 죽는다.
    for (int i = 0; i < (from < 0 ? lines.size() : from); i++) {
      Matcher m = NOT_EXPORTED.matcher(lines.get(i));
      if (!m.find()) continue;
      String file = file(m.group(3), app);
      if (file != null && seen.add(m.group())) out.add(new JavacErrors.Error(file, 0, m.group().strip(), "", ""));
    }
    if (from >= 0) {
      List<String> block = new ArrayList<>();
      for (String l : lines.subList(from, lines.size())) {
        if (ROLLDOWN.matcher(l).matches() && !block.stream().allMatch(b -> b.isBlank() || NOISE.matcher(b).matches())) {
          add(out, block, app);
          block.clear();
        }
        block.add(l);
      }
      add(out, block, app);
    }
    else {
      for (int i = 0; i < lines.size(); i++) {
        Matcher m = WEBPACK.matcher(lines.get(i));
        if (!m.matches()) continue;
        List<String> block = new ArrayList<>(List.of(lines.get(i)));
        while (i + 1 < lines.size() && !WEBPACK.matcher(lines.get(i + 1)).matches() && !WEBPACK_END.matcher(lines.get(i + 1)).matches()) block.add(lines.get(++i));
        String text = String.join("\n", block);
        if (m.group(1).equalsIgnoreCase("error") || text.contains(" was not found in ") || text.contains("Module not found")) add(out, block, app);
      }
    }
    if (failed && out.isEmpty()) {
      List<String> tail = new ArrayList<>();
      for (String l : lines) if (!l.isBlank() && !NOISE.matcher(l).matches()) tail.add(l);
      add(out, tail.subList(Math.max(0, tail.size() - LINES), tail.size()), app);
    }
    return out;
  }

  private static void add(List<JavacErrors.Error> out, List<String> block, Path app) {
    String text = String.join("\n", block);
    String file = null;
    int line = 0;
    boolean part = false;
    for (Pattern p : PLACES) {
      Matcher m = p.matcher(text);
      while (file == null && m.find()) {
        file = file(m.group(1), app);
        part = m.group(2) != null;
        if (file != null && m.group(3) != null && !m.group(3).isEmpty()) line = Integer.parseInt(m.group(3));
      }
    }
    Matcher any = PATH.matcher(text);
    while (any.find()) {
      String f = file(any.group(1), app);
      if (f == null || file != null && !f.equals(file)) continue;
      file = f;
      part |= any.group(2) != null;
      String at = any.group(3) != null ? any.group(3) : any.group(4);
      if (line == 0 && at != null) line = Integer.parseInt(at);
    }
    List<String> kept = new ArrayList<>();
    String code = "";
    int framed = 0;
    for (int i = 0; i < block.size(); i++) {
      String l = block.get(i);
      Matcher f = FRAME.matcher(l);
      if (f.matches()) {
        boolean here = !f.group(1).isEmpty() || i + 1 < block.size() && CARET.matcher(block.get(i + 1)).matches();
        if (here && framed == 0) {
          framed = Integer.parseInt(f.group(2));
          code = f.group(3) == null ? "" : f.group(3).strip();
        }
        continue;
      }
      if (l.isBlank() || CARET.matcher(l).matches() || NOISE.matcher(l).matches() || l.contains("─[") || l.strip().startsWith("file: ") || WEBPACK.matcher(l).matches() || l.strip().startsWith("Module Error (from")) continue;
      String clean = brief(l.replaceFirst("^[\\s│]+", "").strip(), app);
      if (!clean.isEmpty() && kept.size() < LINES && !kept.contains(clean)) kept.add(clean);
    }
    // 소스의 줄 번호가 적힌 조각이 있으면 그것이 맞다. .vue 의 일부만 떼어 빌드한 글(?vue)은 원본의 줄이 아니다.
    if (part) line = 0;
    else if (framed > 0) line = framed;
    if (kept.isEmpty() && file == null) return;
    String message = kept.isEmpty() ? "" : kept.get(0).replaceAll("\\s*\\(\\d+:\\d+\\)", "");
    JavacErrors.Error e = new JavacErrors.Error(file == null ? "" : file, line, message, code, kept.size() < 2 ? "" : String.join("\n", kept.subList(1, kept.size())).replaceAll("\\s*\\(\\d+:\\d+\\)", ""));
    if (!out.contains(e)) out.add(e);
  }

  /** 임시 폴더의 긴 경로를 뺀다. */
  private static String brief(String text, Path app) {
    String at = app.toString();
    return text.replace(at.replace('\\', '/') + "/", "").replace(at + "/", "").replace(at + "\\", "").replaceAll("\\?vue&type=[^\\s:'\"`]*", "").replaceAll("(\\.\\w+):\\d+:\\d+", "$1");
  }

  /** app 안에 있는 파일이면 그 경로. node_modules 의 것과 없는 것은 null. */
  static String file(String said, Path app) {
    String s = said.startsWith("file://") ? said.replaceFirst("^file:///(?=[A-Za-z]:)|^file://", "") : said;
    try {
      Path p = app.resolve(s).normalize();
      if (!p.startsWith(app) || !Files.isRegularFile(p)) return null;
      String rel = app.relativize(p).toString().replace('\\', '/');
      return rel.startsWith("node_modules/") ? null : rel;
    }
    catch (InvalidPathException e) {
      return null;
    }
  }
}
