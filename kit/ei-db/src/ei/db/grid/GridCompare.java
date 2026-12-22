package ei.db.grid;

import ei.db.ts.TsGen;
import ei.db.ts.TsGen.Shape;
import ei.db.ts.TsModel.Cls;
import ei.db.ts.TsModel.Field;
import ei.db.ts.TsModel.JType;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 화면 파일(js · jsx · ts · tsx · vue · html · jsp)의 columnDefs 와 DTO 비교. 파일을 실행하지 않고 글만 읽으므로
 * 함수가 만들어 돌려주는 컬럼(textColumn('partNo', '품번') 같은 것)은 찾지 못한다. IntelliJ 클래스에 기대지 않는다.
 */
public final class GridCompare {
  private GridCompare() {}

  /** 컬럼 정의 하나. field 는 글자로 적힌 field(없거나 변수면 ""), refs 는 셀 함수가 쓰는 data.xxx 이름, line 은 1부터. */
  public record Col(String header, String field, boolean computed, Set<String> refs, int line) {}

  /** 변수 하나에 담긴 컬럼들. name 은 변수 이름, line 은 첫 컬럼의 줄. */
  public record ColumnList(String name, int line, List<Col> columns) {
    @Override
    public String toString() { return name + "  (" + line + "줄, 컬럼 " + columns.size() + "개)"; }
  }

  public enum Diff {
    MISSING("DTO 에 없는 field"), CASE("이름 형식만 다름(대소문자 · _)"), REF("셀 함수가 쓰는 이름이 DTO 에 없음"), CHECK("확인 필요"), UNUSED("컬럼에 없는 DTO 필드");

    public final String label;

    Diff(String label) { this.label = label; }
  }

  /** 다른 점 한 줄. dto 는 짝으로 보이는 DTO 이름(없으면 ""), line 은 화면 파일의 줄(DTO 쪽이면 0). */
  public record Row(Diff diff, String header, String field, String dto, String note, int line) {}

  private static final Set<String> COLUMN_KEYS = Set.of("headerName", "headerValueGetter", "valueGetter", "valueFormatter", "cellRenderer",
      "cellEditor", "cellRendererSelector", "cellDataType", "cellClass", "cellStyle", "checkboxSelection", "editable", "filter", "sortable");
  private static final String FIELD = "field";
  private static final String COL_ID = "colId";
  private static final String CHILDREN = "children";
  private static final Pattern KEY = Pattern.compile("([A-Za-z_$][\\w$]*|'[^'\\n]*'|\"[^\"\\n]*\")\\s*:(?!:)");
  /** 변수 선언 · 대입. title="…" · value={…} 처럼 붙여 쓴 JSX 속성은 뺀다. */
  private static final Pattern DECLARED = Pattern.compile("(?:const|let|var)\\s+\\[?\\s*([A-Za-z_$][\\w$]*)|((?:this\\.)?[A-Za-z_$][\\w$.]*)\\s*=(?![=>'\"{])");
  private static final Pattern RETURN = Pattern.compile("return\\b");
  private static final Pattern LITERAL = Pattern.compile("(['\"`])((?:\\\\.|(?!\\1).)*)\\1", Pattern.DOTALL);
  private static final Pattern DATA_REF = Pattern.compile("(?<![\\w$])(?:params|event|node|props|p|e|row)\\??\\.data\\??\\.([A-Za-z_$][\\w$]*)");
  private static final Pattern SCRIPT = Pattern.compile("(?is)<script\\b[^>]*>(.*?)</script>");
  private static final Pattern MARKUP = Pattern.compile("(?is)^\\s*(<!--|<%|<!DOCTYPE|<(template|script|html|style|div|head|body|link|jsp:|c:))");
  private static final String REGEX_BEFORE = "(,=:[!&|?{;+\n";

  // ---- 화면 파일 읽기 ----

  /** 괄호 하나. object 면 keys 에 이름 → 값 자리(끝은 닫힐 때 · 다음 쉼표에서). */
  private static final class Box {
    final char open;
    final int start;
    final Box parent;
    final Map<String, int[]> keys = new LinkedHashMap<>();
    String key;
    String declared;

    Box(char open, int start, Box parent) {
      this.open = open;
      this.start = start;
      this.parent = parent;
    }
  }

  /** 컬럼 목록들을 파일에 나온 차례대로. 못 찾으면 빈 목록. */
  public static List<ColumnList> scan(String file) {
    String text = MARKUP.matcher(file).find() ? scripts(file) : file;
    String m = mask(text);
    Map<String, List<Col>> found = new LinkedHashMap<>();
    Map<String, String> names = new LinkedHashMap<>();
    Box box = new Box(' ', 0, null);
    boolean entry = false;
    for (int k = 0; k < m.length(); k++) {
      char c = m.charAt(k);
      if (Character.isWhitespace(c)) continue;
      if (c == '{' || c == '[' || c == '(') {
        box = new Box(c, k, box);
        entry = c == '{';
      } else if (c == '}' || c == ']' || c == ')') {
        endValue(box, k);
        if (box.open == '{') column(box, text, found, names);
        if (box.parent != null) box = box.parent;
        entry = false;
      } else if (c == ',') {
        endValue(box, k);
        entry = box.open == '{';
      } else if (c == ';') {
        box.declared = null;
        entry = false;
      } else if (Character.isJavaIdentifierPart(c) || c == '\'' || c == '"') {
        boolean wordStart = k == 0 || !Character.isJavaIdentifierPart(m.charAt(k - 1)) && m.charAt(k - 1) != '.';
        Matcher key = KEY.matcher(m).region(k, m.length());
        if (entry && key.lookingAt()) {
          String raw = text.substring(key.start(1), key.end(1));
          box.key = c == '\'' || c == '"' ? raw.substring(1, raw.length() - 1) : raw;
          box.keys.put(box.key, new int[]{key.end(), key.end()});
          k = key.end() - 1;
        } else if (wordStart) {
          Matcher d = DECLARED.matcher(m).region(k, m.length());
          if (d.lookingAt()) {
            box.declared = d.group(1) != null ? d.group(1) : d.group(2);
            k = d.end() - 1;
            if (m.substring(d.start(), d.end()).contains("[")) box = new Box('[', k, box);
          } else {
            // 돌려주는 목록은 앞 문장의 변수가 아니라 바깥 함수의 이름을 쓴다
            if (RETURN.matcher(m).region(k, m.length()).lookingAt()) box.declared = null;
            while (k + 1 < m.length() && Character.isJavaIdentifierPart(m.charAt(k + 1))) k++;
          }
        }
        entry = false;
      }
    }
    List<ColumnList> out = new ArrayList<>();
    for (Map.Entry<String, List<Col>> e : found.entrySet()) {
      List<Col> columns = e.getValue();
      columns.sort((a, b) -> Integer.compare(a.line(), b.line()));
      out.add(new ColumnList(names.get(e.getKey()), columns.get(0).line(), columns));
    }
    out.sort((a, b) -> Integer.compare(a.line(), b.line()));
    return out;
  }

  private static void endValue(Box box, int at) {
    if (box.key != null) box.keys.get(box.key)[1] = at;
    box.key = null;
  }

  private static void column(Box box, String text, Map<String, List<Col>> found, Map<String, String> names) {
    Map<String, int[]> keys = box.keys;
    if (keys.containsKey(CHILDREN)) return;
    boolean named = keys.containsKey(FIELD) || keys.containsKey(COL_ID) || keys.containsKey("headerName") || keys.containsKey("headerValueGetter");
    boolean columnLike = false;
    for (String k : keys.keySet()) if (COLUMN_KEYS.contains(k)) columnLike = true;
    if (!named || !columnLike && !(keys.containsKey(FIELD) && box.parent != null && box.parent.open == '[')) return;
    // 이름을 준 자리 가운데 가장 가까운 것: 변수 → 객체의 이름(columnDefs: [ … ])
    Box owner = null;
    String name = null;
    for (Box b = box.parent; b != null && name == null; b = b.parent) {
      if (b.declared != null || b.key != null) {
        owner = b;
        name = b.declared != null ? b.declared : b.key;
        if (name.equals(CHILDREN)) name = null;
      }
    }
    String id = (owner == null ? "" : owner.start) + " " + name;
    names.putIfAbsent(id, name == null ? "columnDefs" : name);

    String field = value(keys.get(FIELD), text);
    String literal = literal(field);
    boolean computed = keys.containsKey("valueGetter");
    Set<String> refs = new LinkedHashSet<>();
    for (Map.Entry<String, int[]> e : keys.entrySet()) {
      Matcher r = DATA_REF.matcher(value(e.getValue(), text));
      while (r.find()) refs.add(r.group(1));
    }
    String header = keys.containsKey("headerName") ? value(keys.get("headerName"), text) : value(keys.get("headerValueGetter"), text);
    String shown = lastLiteral(header);
    if (shown.isEmpty() && keys.containsKey(COL_ID)) shown = literal(value(keys.get(COL_ID), text));
    found.computeIfAbsent(id, k -> new ArrayList<>()).add(new Col(shown, literal, computed || literal.isEmpty(), refs, line(text, box.start)));
  }

  private static String value(int[] range, String text) {
    return range == null ? "" : text.substring(range[0], Math.max(range[0], range[1])).strip();
  }

  /** 값 전체가 글자 하나면 그 글자, 아니면 "". */
  private static String literal(String value) {
    Matcher m = LITERAL.matcher(value.replaceAll("\\s+as\\s+const$", ""));
    return m.matches() && !m.group(2).contains("${") ? m.group(2) : "";
  }

  /** 마지막 글자. t('part.no', '품번') 처럼 다국어 함수로 감싼 헤더는 끝의 기본 글이 보이는 이름이다. */
  private static String lastLiteral(String value) {
    String r = "";
    Matcher m = LITERAL.matcher(value);
    while (m.find()) r = m.group(2);
    return r;
  }

  private static int line(String text, int at) {
    int n = 1;
    for (int k = 0; k < at; k++) if (text.charAt(k) == '\n') n++;
    return n;
  }

  /** script 안만 남기고 나머지를 빈칸으로(줄 번호는 그대로). script 가 없으면 받은 그대로. */
  private static String scripts(String file) {
    StringBuilder b = new StringBuilder(file.replaceAll("[^\\r\\n]", " "));
    Matcher m = SCRIPT.matcher(file);
    boolean any = false;
    while (m.find()) {
      any = true;
      b.replace(m.start(1), m.end(1), m.group(1));
    }
    return any ? b.toString() : file;
  }

  /** 주석 · 글자 · 정규식 안을 빈칸으로 바꾼 글(따옴표 · 줄바꿈 · 길이는 그대로). */
  static String mask(String s) {
    StringBuilder b = new StringBuilder(s);
    code(s, b, 0, false);
    return b.toString();
  }

  /** at 부터 코드로 읽는다. inTemplate 이면 짝이 맞지 않는 } 다음 자리에서 끝낸다. */
  private static int code(String s, StringBuilder b, int at, boolean inTemplate) {
    int depth = 0;
    int k = at;
    char last = '\n';
    while (k < s.length()) {
      char c = s.charAt(k);
      if (c == '/' && s.startsWith("//", k)) {
        int end = s.indexOf('\n', k);
        k = blank(b, k, end < 0 ? s.length() : end);
      } else if (c == '/' && s.startsWith("/*", k)) {
        int end = s.indexOf("*/", k + 2);
        k = blank(b, k, end < 0 ? s.length() : end + 2);
      } else if (c == '\'' && k > 0 && Character.isLetter(s.charAt(k - 1))) {
        // JSX 글의 어퍼스트로피(don't)
        b.setCharAt(k++, ' ');
      } else if (c == '\'' || c == '"') {
        k = quoted(s, b, k, c);
        last = c;
      } else if (c == '/' && REGEX_BEFORE.indexOf(last) >= 0) {
        k = regex(s, b, k);
        last = '/';
      } else if (c == '`') {
        k = template(s, b, k + 1);
        last = c;
      } else {
        if (c == '{') depth++;
        if (c == '}' && depth-- == 0 && inTemplate) return k + 1;
        if (!Character.isWhitespace(c)) last = c;
        k++;
      }
    }
    return k;
  }

  /** 한 줄 글자. 줄이 끝나도 안 닫히면 거기서 끝낸다(JSX 글의 어퍼스트로피). */
  private static int quoted(String s, StringBuilder b, int at, char quote) {
    int k = at + 1;
    while (k < s.length() && s.charAt(k) != quote && s.charAt(k) != '\n') k += s.charAt(k) == '\\' ? 2 : 1;
    int end = Math.min(k, s.length());
    blank(b, at + 1, end);
    return Math.min(s.length(), end + 1);
  }

  private static int regex(String s, StringBuilder b, int at) {
    boolean set = false;
    for (int k = at + 1; k < s.length() && s.charAt(k) != '\n'; k++) {
      char c = s.charAt(k);
      if (c == '\\') k++;
      else if (c == '[') set = true;
      else if (c == ']') set = false;
      else if (c == '/' && !set) return blank(b, at + 1, k) + 1;
    }
    return at + 1;
  }

  private static int template(String s, StringBuilder b, int at) {
    int k = at;
    while (k < s.length() && s.charAt(k) != '`') {
      if (s.charAt(k) == '\\') k += 2;
      else if (s.startsWith("${", k)) k = code(s, new StringBuilder(s), k + 2, true);
      else k++;
    }
    int end = Math.min(k, s.length());
    blank(b, at, end);
    return Math.min(s.length(), end + 1);
  }

  private static int blank(StringBuilder b, int from, int to) {
    for (int k = from; k < to; k++) if (b.charAt(k) != '\n') b.setCharAt(k, ' ');
    return to;
  }

  // ---- 비교 ----

  /** DTO 와 이름이 가장 많이 맞는 목록의 차례(같으면 컬럼이 많은 것, 목록이 없으면 -1). */
  public static int best(List<ColumnList> lists, Cls root, List<Cls> all) {
    int best = -1;
    int score = -1;
    for (int i = 0; i < lists.size(); i++) {
      int matched = 0;
      for (Col c : lists.get(i).columns()) if (!c.field().isEmpty() && find(c.field(), root, all) == Found.YES) matched++;
      int s = matched * 1000 + lists.get(i).columns().size();
      if (s > score) {
        score = s;
        best = i;
      }
    }
    return best;
  }

  private enum Found { YES, NO, UNKNOWN }

  /** 다른 점들: 화면 쪽(파일 차례) → 컬럼에 없는 DTO 필드. */
  public static List<Row> compare(List<Col> columns, Cls root, List<Cls> all) {
    List<Field> fields = TsGen.fields(root, all);
    List<Row> rows = new ArrayList<>();
    Set<String> used = new LinkedHashSet<>();
    for (Col c : columns) {
      if (!c.field().isEmpty()) {
        used.add(head(c.field()));
        Found f = find(c.field(), root, all);
        String near = f == Found.NO ? near(c.field(), fields) : "";
        if (!near.isEmpty()) used.add(near);
        if (f == Found.UNKNOWN) rows.add(new Row(Diff.CHECK, c.header(), c.field(), "", "안쪽 클래스를 읽지 못했습니다", c.line()));
        else if (f == Found.NO && !near.isEmpty()) rows.add(new Row(Diff.CASE, c.header(), c.field(), near, "", c.line()));
        else if (f == Found.NO && c.computed()) rows.add(new Row(Diff.CHECK, c.header(), c.field(), "", "DTO 에 없지만 valueGetter 로 만드는 컬럼입니다", c.line()));
        else if (f == Found.NO) rows.add(new Row(Diff.MISSING, c.header(), c.field(), "", "셀이 비어 나옵니다", c.line()));
      }
      for (String ref : c.refs()) {
        used.add(ref);
        if (find(ref, root, all) != Found.NO) continue;
        String near = near(ref, fields);
        if (!near.isEmpty()) used.add(near);
        rows.add(new Row(Diff.REF, c.header(), "data." + ref, near, "", c.line()));
      }
      if (c.field().isEmpty() && c.refs().isEmpty()) {
        rows.add(new Row(Diff.CHECK, c.header(), "", "", "field 가 없거나 변수로 적혀 있습니다", c.line()));
      }
    }
    for (Field f : fields) {
      if (!used.contains(f.jsonName())) rows.add(new Row(Diff.UNUSED, f.comment(), "", f.jsonName(), "", 0));
    }
    return rows;
  }

  private static String head(String path) {
    int dot = path.indexOf('.');
    return dot < 0 ? path : path.substring(0, dot);
  }

  /** vendor.name 처럼 점으로 이은 이름을 클래스를 따라가며 찾는다. */
  private static Found find(String path, Cls root, List<Cls> all) {
    Deque<String> parts = new ArrayDeque<>(List.of(path.split("\\.")));
    Cls now = root;
    while (!parts.isEmpty()) {
      String name = parts.poll();
      JType type = null;
      for (Field f : TsGen.fields(now, all)) if (f.jsonName().equals(name)) type = TsGen.unwrap(f.type());
      if (type == null) return Found.NO;
      if (parts.isEmpty()) return Found.YES;
      if (TsGen.shape(type) == Shape.LIST) return Found.UNKNOWN;
      Cls next = null;
      for (Cls c : all) if (c.key().equals(type.name())) next = c;
      if (next == null) return TsGen.shape(type) == Shape.OTHER ? Found.UNKNOWN : Found.NO;
      now = next;
    }
    return Found.YES;
  }

  private static String near(String name, List<Field> fields) {
    for (Field f : fields) if (loose(f.jsonName()).equals(loose(head(name)))) return head(name).equals(f.jsonName()) ? "" : f.jsonName();
    return "";
  }

  private static String loose(String name) { return name.replaceAll("[_-]", "").toLowerCase(Locale.ROOT); }
}
