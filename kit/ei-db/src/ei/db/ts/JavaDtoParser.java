package ei.db.ts;

import ei.db.ts.TsModel.Ann;
import ei.db.ts.TsModel.Cls;
import ei.db.ts.TsModel.Field;
import ei.db.ts.TsModel.JType;
import ei.db.ts.TsModel.Kind;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 붙여 넣은 자바 글에서 클래스 · 레코드 · enum 의 필드만 읽는다(TS 작업대 「자바 붙여 넣기」 · 예제). 메서드 · 생성자 · 초기화 블록은 건너뛴다.
 * 다른 파일의 클래스는 볼 수 없으므로 형식은 짧은 이름으로만 남긴다(java.util.List → List, Outer.Inner → Inner).
 */
public final class JavaDtoParser {

  /** 글이 자바 꼴이 아닐 때. line 은 1부터 센 줄(모르면 0). */
  public static final class ParseError extends Exception {
    public final int line;

    ParseError(String message, int line) {
      super(line > 0 ? line + "번째 줄: " + message : message);
      this.line = line;
    }
  }

  private enum T { ID, SYM, STR, CHR, NUM, DOC, LINE, BLOCK }

  private record Tok(T type, String text, int line) {}

  private static final Set<String> PRIMITIVES = Set.of("byte", "short", "int", "long", "float", "double", "boolean", "char", "void");
  private static final Set<String> MODIFIERS = Set.of("public", "private", "protected", "static", "final", "transient", "volatile",
      "abstract", "default", "synchronized", "native", "strictfp", "sealed");
  private static final Set<String> DECLS = Set.of("class", "interface", "enum", "record");
  private static final String BOOLEAN = "boolean";
  /** 이보다 깊게 겹친 형식 · 괄호는 받지 않는다(재귀가 스택을 넘기지 않게). */
  private static final int MAX_DEPTH = 200;

  private final List<Tok> toks;
  private int i;
  /** 지난 의미 있는 토막 뒤에 나온 주석들. */
  private final List<Tok> comments = new ArrayList<>();
  private final List<Cls> out = new ArrayList<>();
  /** 스프링 부품(@Service 등)으로 붙여 넣은 클래스 이름. */
  private final Set<String> beans = new java.util.HashSet<>();

  private JavaDtoParser(List<Tok> toks) { this.toks = toks; }

  /** 자바 글 → 클래스들(바깥 클래스 먼저, 안쪽 static 클래스는 그 뒤). 모두 root 로 둔다. */
  public static List<Cls> parse(String text) throws ParseError {
    JavaDtoParser p = new JavaDtoParser(lex(text));
    p.compilationUnit();
    if (p.beans.isEmpty()) return p.out;
    // 컨트롤러 · 서비스 · 매퍼는 만들지 않고, 그 형식으로 주입받는 필드도 뺀다.
    List<Cls> r = new ArrayList<>();
    for (Cls c : p.out) {
      if (p.beans.contains(c.name())) continue;
      List<Field> fields = new ArrayList<>();
      for (Field f : c.fields()) {
        if (!(f.type().kind() == Kind.CLASS && p.beans.contains(f.type().simple()))) fields.add(f);
      }
      r.add(new Cls(c.key(), c.name(), c.typeParams(), c.parent(), fields, c.comment(), c.isEnum(), c.enumValues(), c.root()));
    }
    return r;
  }

  // ---- 글자 → 토막 ----

  private static List<Tok> lex(String s) throws ParseError {
    List<Tok> r = new ArrayList<>();
    int n = s.length();
    int line = 1;
    int k = 0;
    while (k < n) {
      char c = s.charAt(k);
      if (c == '\n') { line++; k++; continue; }
      if (Character.isWhitespace(c)) { k++; continue; }
      int start = k;
      int startLine = line;
      if (c == '/' && k + 1 < n && s.charAt(k + 1) == '/') {
        while (k < n && s.charAt(k) != '\n') k++;
        r.add(new Tok(T.LINE, s.substring(start, k), startLine));
      } else if (c == '/' && k + 1 < n && s.charAt(k + 1) == '*') {
        int end = s.indexOf("*/", k + 2);
        if (end < 0) throw new ParseError("주석(/* */)이 닫히지 않았습니다", startLine);
        String body = s.substring(start, end + 2);
        line += count(body, '\n');
        k = end + 2;
        r.add(new Tok(body.startsWith("/**") && body.length() > 4 ? T.DOC : T.BLOCK, body, startLine));
      } else if (c == '"' && s.startsWith("\"\"\"", k)) {
        int end = s.indexOf("\"\"\"", k + 3);
        if (end < 0) throw new ParseError("텍스트 블록(\"\"\")이 닫히지 않았습니다", startLine);
        String body = s.substring(k + 3, end);
        line += count(body, '\n');
        k = end + 3;
        r.add(new Tok(T.STR, body.strip(), startLine));
      } else if (c == '"' || c == '\'') {
        StringBuilder b = new StringBuilder();
        k++;
        while (true) {
          if (k >= n || s.charAt(k) == '\n') throw new ParseError("따옴표가 닫히지 않았습니다", startLine);
          char d = s.charAt(k);
          if (d == c) { k++; break; }
          if (d == '\\' && k + 1 < n) {
            char e = s.charAt(k + 1);
            b.append(switch (e) { case 'n' -> '\n'; case 't' -> '\t'; case 'r' -> '\r'; default -> e; });
            k += 2;
            continue;
          }
          b.append(d);
          k++;
        }
        r.add(new Tok(c == '"' ? T.STR : T.CHR, b.toString(), startLine));
      } else if (Character.isJavaIdentifierStart(c)) {
        while (k < n && Character.isJavaIdentifierPart(s.charAt(k))) k++;
        r.add(new Tok(T.ID, s.substring(start, k), startLine));
      } else if (Character.isDigit(c)) {
        while (k < n && (Character.isLetterOrDigit(s.charAt(k)) || s.charAt(k) == '.' || s.charAt(k) == '_')) k++;
        r.add(new Tok(T.NUM, s.substring(start, k), startLine));
      } else {
        k++;
        r.add(new Tok(T.SYM, String.valueOf(c), startLine));
      }
    }
    return r;
  }

  private static int count(String s, char c) {
    int r = 0;
    for (int k = 0; k < s.length(); k++) if (s.charAt(k) == c) r++;
    return r;
  }

  // ---- 토막 읽기 ----

  /** 주석을 건너뛰며(모아 두며) 다음 의미 있는 토막 자리로. */
  private void skipComments() {
    while (i < toks.size()) {
      T t = toks.get(i).type();
      if (t != T.DOC && t != T.LINE && t != T.BLOCK) return;
      comments.add(toks.get(i));
      i++;
    }
  }

  private Tok peek() {
    skipComments();
    return i < toks.size() ? toks.get(i) : null;
  }

  /** 의미 있는 토막 k 번째 뒤(0 이면 peek). */
  private Tok peekAt(int ahead) {
    int j = i;
    int seen = -1;
    while (j < toks.size()) {
      T t = toks.get(j).type();
      if (t != T.DOC && t != T.LINE && t != T.BLOCK && ++seen == ahead) return toks.get(j);
      j++;
    }
    return null;
  }

  private boolean at(String text) {
    Tok t = peek();
    return t != null && (t.type() == T.ID || t.type() == T.SYM) && t.text().equals(text);
  }

  private Tok next() throws ParseError {
    Tok t = peek();
    if (t == null) throw new ParseError("코드가 중간에 끝났습니다(괄호가 닫히지 않았는지 보세요)", lastLine());
    i++;
    return t;
  }

  private void expect(String text) throws ParseError {
    Tok t = next();
    if (!((t.type() == T.ID || t.type() == T.SYM) && t.text().equals(text))) {
      throw new ParseError("'" + text + "' 가 와야 하는데 '" + t.text() + "' 가 있습니다", t.line());
    }
  }

  private String ident() throws ParseError {
    Tok t = next();
    if (t.type() != T.ID) throw new ParseError("이름이 와야 하는데 '" + t.text() + "' 가 있습니다", t.line());
    return t.text();
  }

  private int lastLine() {
    return toks.isEmpty() ? 0 : toks.get(toks.size() - 1).line();
  }

  /** 모아 둔 주석 가운데 문서 주석(없으면 이어진 줄 주석들)을 설명으로 꺼내고 비운다. */
  private String takeComment() {
    String doc = null;
    StringBuilder lines = new StringBuilder();
    for (Tok c : comments) {
      if (c.type() == T.DOC) doc = c.text();
      else if (c.type() == T.LINE) lines.append(c.text()).append('\n');
    }
    comments.clear();
    return doc != null ? doc : lines.toString();
  }

  /** 짝이 맞는 괄호 묶음 하나를 건너뛴다(지금 자리가 여는 괄호). */
  private void skipGroup() throws ParseError {
    Tok open = next();
    String o = open.text();
    String close = switch (o) { case "(" -> ")"; case "[" -> "]"; case "{" -> "}"; default -> throw new ParseError("괄호가 와야 합니다", open.line()); };
    int depth = 1;
    while (depth > 0) {
      Tok t = next();
      if (t.type() != T.SYM) continue;
      if (t.text().equals(o)) depth++;
      else if (t.text().equals(close)) depth--;
    }
    comments.clear();
  }

  /** ; 또는 , 가 괄호 바깥에 나올 때까지 건너뛴다(그 토막은 남긴다). } 를 만나면 멈춘다. */
  private void skipExpression() throws ParseError {
    while (true) {
      Tok t = peek();
      if (t == null) throw new ParseError("';' 가 빠졌습니다", lastLine());
      if (t.type() == T.SYM) {
        String s = t.text();
        if (s.equals(";") || s.equals(",") || s.equals("}")) return;
        if (s.equals("(") || s.equals("[") || s.equals("{")) { skipGroup(); continue; }
      }
      i++;
    }
  }

  private void skipStatement() throws ParseError {
    while (!at(";")) {
      if (at("}")) return;
      if (at("{") || at("(") || at("[")) { skipGroup(); continue; }
      next();
    }
    next();
  }

  // ---- 문법 ----

  private void compilationUnit() throws ParseError {
    while (peek() != null) {
      if (at("package") || at("import")) { skipStatement(); comments.clear(); continue; }
      if (at(";")) { next(); continue; }
      if (!member(null, null)) {
        Tok t = next();
        throw new ParseError("클래스 선언이 와야 하는데 '" + t.text() + "' 가 있습니다", t.line());
      }
    }
  }

  private Ann annotation() throws ParseError {
    expect("@");
    StringBuilder name = new StringBuilder(ident());
    while (at(".")) { next(); name.setLength(0); name.append(ident()); }
    Map<String, String> attrs = new LinkedHashMap<>();
    if (at("(")) {
      next();
      while (!at(")")) {
        String key = "value";
        Tok a = peekAt(0);
        Tok b = peekAt(1);
        if (a != null && a.type() == T.ID && b != null && b.text().equals("=") && b.type() == T.SYM) {
          key = a.text();
          next();
          next();
        }
        attrs.put(key, annotationValue());
        if (at(",")) next();
      }
      next();
    }
    return new Ann(name.toString(), attrs);
  }

  /** 주석 값 하나: "a" + "b" 처럼 이은 글은 붙여서, {..} 배열 · 다른 식은 소스 글 그대로. */
  private String annotationValue() throws ParseError {
    StringBuilder b = new StringBuilder();
    int depth = 0;
    while (true) {
      Tok t = peek();
      if (t == null) throw new ParseError("주석(@) 괄호가 닫히지 않았습니다", lastLine());
      if (t.type() == T.SYM && depth == 0 && (t.text().equals(",") || t.text().equals(")"))) break;
      if (t.type() == T.SYM && (t.text().equals("(") || t.text().equals("{"))) depth++;
      if (t.type() == T.SYM && (t.text().equals(")") || t.text().equals("}"))) depth--;
      next();
      if (t.type() == T.SYM && t.text().equals("+")) continue;
      b.append(t.text());
    }
    return b.toString();
  }

  /**
   * 클래스 몸 안 멤버 하나(또는 맨 위 선언 하나). owner 가 null 이면 맨 위. 처리했으면 true.
   * 필드면 fields 에 넣는다.
   */
  private boolean member(Owner owner, List<Field> fields) throws ParseError {
    List<Ann> anns = new ArrayList<>();
    boolean isStatic = false;
    boolean isTransient = false;
    while (true) {
      if (at("@") && !"interface".equals(textAt(1))) { anns.add(annotation()); continue; }
      Tok t = peek();
      if (t == null) return false;
      if (t.type() == T.ID && MODIFIERS.contains(t.text())) {
        next();
        if (t.text().equals("static")) isStatic = true;
        if (t.text().equals("transient")) isTransient = true;
        continue;
      }
      if (t.type() == T.ID && t.text().equals("non") && "-".equals(textAt(1)) && "sealed".equals(textAt(2))) {
        next(); next(); next();
        continue;
      }
      break;
    }
    Tok t = peek();
    if (t == null) return false;
    if (at("@") && "interface".equals(textAt(1))) {
      next(); next(); ident();
      comments.clear();
      skipGroup();
      return true;
    }
    if (t.type() == T.ID && DECLS.contains(t.text())) {
      String comment = takeComment();
      typeDecl(anns, comment);
      return true;
    }
    if (owner == null) return false;
    if (at("{")) { skipGroup(); return true; }
    if (at("<")) skipAngles();
    String comment = takeComment();
    t = peek();
    if (t == null) return false;
    // 생성자: 이름 바로 뒤가 ( . 레코드의 짧은 생성자: 이름 바로 뒤가 {
    if (t.type() == T.ID && t.text().equals(owner.name) && "(".equals(textAt(1))) {
      next();
      skipGroup();
      skipMethodRest();
      return true;
    }
    if (t.type() == T.ID && t.text().equals(owner.name) && "{".equals(textAt(1))) {
      next();
      skipGroup();
      return true;
    }
    JType type = type(0);
    String name = ident();
    if (at("(")) {
      skipGroup();
      skipMethodRest();
      return true;
    }
    // 필드 선언: 이름 [=식] (, 이름 [=식])* ;
    String trailing = null;
    while (true) {
      int dims = 0;
      while (at("[")) { next(); expect("]"); dims++; }
      JType ft = dims == 0 ? type : type.withDims(type.dims() + dims);
      if (at("=")) { next(); skipExpression(); }
      Tok after = peek();
      if (after == null) throw new ParseError("';' 가 빠졌습니다", lastLine());
      boolean ok = after.type() == T.SYM && (after.text().equals(",") || after.text().equals(";"));
      if (!ok) {
        // 식 안의 < , > 를 쉼표로 잘못 나눈 경우: 남은 것은 문장 끝까지 버린다.
        skipStatement();
        return true;
      }
      if (after.text().equals(";")) trailing = trailingComment(after);
      if (fields != null && !isStatic && !isTransient && !TsModel.ignored(anns)) {
        String c = comment.isBlank() && trailing != null ? trailing : comment;
        fields.add(field(name, ft, anns, c, owner));
      }
      Tok sep = next();
      if (sep.text().equals(";")) return true;
      name = ident();
    }
  }

  /** ; 와 같은 줄에 붙은 // 주석. 쓰면 다음 멤버의 주석이 되지 않게 건너뛴다. */
  private String trailingComment(Tok semicolon) {
    int j = toks.indexOf(semicolon);
    if (j < 0 || j + 1 >= toks.size()) return null;
    Tok c = toks.get(j + 1);
    if (c.type() != T.LINE || c.line() != semicolon.line()) return null;
    toks.set(j + 1, new Tok(T.BLOCK, "", c.line()));
    return c.text();
  }

  private String textAt(int ahead) {
    Tok t = peekAt(ahead);
    return t == null ? null : t.text();
  }

  private void skipAngles() throws ParseError {
    expect("<");
    int depth = 1;
    while (depth > 0) {
      Tok t = next();
      if (t.type() != T.SYM) continue;
      if (t.text().equals("<")) depth++;
      else if (t.text().equals(">")) depth--;
    }
  }

  /** 메서드 괄호 뒤: throws ... 를 지나 { 몸 } 이나 ; 또는 default 값(@interface). */
  private void skipMethodRest() throws ParseError {
    while (!at("{") && !at(";")) {
      if (peek() == null) throw new ParseError("메서드 몸이 없습니다", lastLine());
      if (at("(") || at("[")) { skipGroup(); continue; }
      next();
    }
    if (at("{")) skipGroup();
    else next();
    comments.clear();
  }

  private static final class Owner {
    final String name;
    final String naming;
    final boolean record;

    Owner(String name, String naming, boolean record) {
      this.name = name;
      this.naming = naming;
      this.record = record;
    }
  }

  private static Field field(String name, JType type, List<Ann> anns, String comment, Owner owner) {
    boolean primitiveBoolean = type.kind() == Kind.PRIMITIVE && type.name().equals(BOOLEAN) && type.dims() == 0;
    return new Field(TsModel.jsonName(name, anns, owner.naming, primitiveBoolean, owner.record), type,
                     TsModel.required(anns), TsModel.asString(anns), TsModel.comment(anns, comment));
  }

  private void typeDecl(List<Ann> anns, String comment) throws ParseError {
    String kw = ident();
    String name = ident();
    List<String> params = at("<") ? typeParams() : List.of();
    String classComment = TsModel.comment(anns, comment);
    String naming = TsModel.naming(anns);
    if (TsModel.bean(anns)) beans.add(name);
    if (kw.equals("interface")) {
      while (!at("{")) next();
      skipGroup();
      return;
    }
    if (kw.equals("enum")) {
      while (!at("{")) next();
      enumBody(name, classComment);
      return;
    }
    boolean record = kw.equals("record");
    Owner owner = new Owner(name, naming, record);
    List<Field> fields = new ArrayList<>();
    if (record) {
      expect("(");
      while (!at(")")) {
        List<Ann> ca = new ArrayList<>();
        String cc = takeComment();
        while (at("@")) ca.add(annotation());
        while (at("final")) next();
        JType ct = type(0);
        String cn = ident();
        if (!TsModel.ignored(ca)) fields.add(field(cn, ct, ca, cc, owner));
        if (at(",")) next();
      }
      next();
    }
    JType parent = null;
    while (!at("{")) {
      Tok t = next();
      if (t.type() == T.ID && t.text().equals("extends") && !record) {
        parent = type(0);
      }
    }
    int index = out.size();
    out.add(null);
    expect("{");
    comments.clear();
    while (!at("}")) {
      if (peek() == null) throw new ParseError("'" + name + "' 의 '}' 가 빠졌습니다", lastLine());
      if (at(";")) { next(); continue; }
      if (!member(owner, fields)) {
        Tok t = next();
        throw new ParseError("알 수 없는 토큰 '" + t.text() + "'", t.line());
      }
    }
    next();
    comments.clear();
    out.set(index, new Cls(name, name, params, parent == null ? null : vars(parent, params), vars(fields, params), classComment, false, null, true));
  }

  /** 붙여 넣은 글에서는 T 가 클래스인지 형식 변수인지 모르므로, 클래스의 형식 변수 이름이면 변수로 바꾼다. */
  private static List<Field> vars(List<Field> fields, List<String> params) {
    if (params.isEmpty()) return fields;
    List<Field> r = new ArrayList<>();
    for (Field f : fields) r.add(new Field(f.jsonName(), vars(f.type(), params), f.required(), f.asString(), f.comment()));
    return r;
  }

  private static JType vars(JType t, List<String> params) {
    if (t.kind() == Kind.CLASS && t.args().isEmpty() && params.contains(t.name())) return new JType(Kind.VAR, t.name(), List.of(), t.dims());
    if (t.args().isEmpty()) return t;
    List<JType> args = new ArrayList<>();
    for (JType a : t.args()) args.add(vars(a, params));
    return new JType(t.kind(), t.name(), args, t.dims());
  }

  private List<String> typeParams() throws ParseError {
    expect("<");
    List<String> names = new ArrayList<>();
    while (true) {
      while (at("@")) annotation();
      names.add(ident());
      if (at("extends")) {
        next();
        type(0);
        while (at("&")) { next(); type(0); }
      }
      Tok t = next();
      if (t.text().equals(">")) return names;
      if (!t.text().equals(",")) throw new ParseError("타입 변수 목록이 틀렸습니다", t.line());
    }
  }

  private void enumBody(String name, String classComment) throws ParseError {
    expect("{");
    comments.clear();
    List<String> values = new ArrayList<>();
    while (true) {
      while (at("@")) annotation();
      if (at(";") || at("}")) break;
      values.add(ident());
      if (at("(")) skipGroup();
      if (at("{")) skipGroup();
      if (at(",")) next();
    }
    comments.clear();
    // 상수 뒤 필드 · 메서드는 TS 에 쓰지 않는다. @JsonValue 메서드가 있으면 값을 알 수 없다.
    boolean jsonValue = false;
    int depth = 0;
    while (true) {
      Tok t = next();
      if (t.type() == T.SYM && t.text().equals("@") && "JsonValue".equals(textAt(0))) jsonValue = true;
      if (t.type() != T.SYM) continue;
      if (t.text().equals("{")) depth++;
      else if (t.text().equals("}")) {
        if (depth == 0) break;
        depth--;
      }
    }
    comments.clear();
    out.add(new Cls(name, name, List.of(), null, List.of(), classComment, true, jsonValue ? null : values, true));
  }

  private JType type(int depth) throws ParseError {
    if (depth > MAX_DEPTH) throw new ParseError("타입이 너무 깊게 중첩됐습니다", lastLine());
    while (at("@")) annotation();
    Tok t = next();
    if (t.type() == T.SYM && t.text().equals("?")) {
      if (at("extends")) { next(); return type(depth + 1); }
      if (at("super")) { next(); type(depth + 1); }
      return JType.ANY_TYPE;
    }
    if (t.type() != T.ID) throw new ParseError("타입이 와야 하는데 '" + t.text() + "' 가 있습니다", t.line());
    JType base;
    if (PRIMITIVES.contains(t.text())) {
      base = new JType(Kind.PRIMITIVE, t.text(), List.of(), 0);
    } else {
      String name = t.text();
      List<JType> args = List.of();
      while (true) {
        if (at("<")) args = typeArgs(depth);
        if (at(".") && peekAt(1) != null && peekAt(1).type() == T.ID) {
          next();
          while (at("@")) annotation();
          name = ident();
          args = List.of();
          continue;
        }
        break;
      }
      base = new JType(Kind.CLASS, name, args, 0);
    }
    int dims = 0;
    while (true) {
      while (at("@")) annotation();
      if (at("[") && "]".equals(textAt(1))) { next(); next(); dims++; continue; }
      if (at(".") && ".".equals(textAt(1)) && ".".equals(textAt(2))) { next(); next(); next(); dims++; continue; }
      break;
    }
    return dims == 0 ? base : base.withDims(dims);
  }

  private List<JType> typeArgs(int depth) throws ParseError {
    expect("<");
    List<JType> args = new ArrayList<>();
    if (at(">")) { next(); return args; }
    while (true) {
      args.add(type(depth + 1));
      Tok t = next();
      if (t.text().equals(">")) return args;
      if (!t.text().equals(",")) throw new ParseError("타입 아규먼트 목록이 틀렸습니다", t.line());
    }
  }
}
