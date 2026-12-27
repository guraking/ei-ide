package ei.db.mybatis;

import com.intellij.ide.highlighter.JavaFileType;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiArrayType;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiClassType;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiFileFactory;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiModifier;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.PsiType;
import com.intellij.psi.PsiTypeParameter;
import com.intellij.psi.search.searches.DirectClassInheritorsSearch;
import com.intellij.psi.util.InheritanceUtil;
import com.intellij.psi.util.PsiTreeUtil;
import ei.db.bench.SqlParts;
import org.jetbrains.annotations.Nullable;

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
 * 같이 고친 매퍼 XML · 매퍼 인터페이스 · DTO 가 서로 맞는지: 문장 id ↔ 메서드, #{파라미터} · test · collection ↔ 파라미터 타입, 조회 칼럼 · resultMap ↔ 결과 DTO.
 * 고치기 전에도 있던 것과 확실하지 않은 것(Map · 못 읽는 클래스 · 오버로드)은 내지 않는다. 색인이 끝났을 때 읽기 접근 안에서 부른다.
 */
final class MapperLinks {
  static final String NO_METHOD = "매퍼 인터페이스에 없는 쿼리 id: ";
  static final String NO_STATEMENT = "매퍼 XML 에 없는 쿼리 id: ";
  static final String NO_PARAM = "파라미터 타입에 없는 이름: ";
  static final String NO_RESULT = "결과 DTO 에 없는 칼럼 · 필드: ";
  static final String NO_SUPER = "인터페이스에 없는데 @Override 한 메서드: ";

  private static final Pattern PATH = Pattern.compile("#\\{\\s*([\\w$.]+)");
  private static final Pattern TEXT = Pattern.compile("'[^']*'|\"[^\"]*\"|@[\\w$.]+@");
  private static final Pattern OGNL = Pattern.compile("(?<![\\w$.@#)\\]])[A-Za-z_$][\\w$]*(?:\\.[A-Za-z_$][\\w$]*)*(?![\\w$]|\\s*\\()");
  private static final Pattern CALLED = Pattern.compile("(?<![\\w$.@#)\\]])([A-Za-z_$][\\w$.]*)\\.[A-Za-z_$][\\w$]*\\s*\\(");
  private static final Set<String> WORDS = Set.of("and", "or", "not", "null", "true", "false", "eq", "neq", "ne", "gt", "gte", "lt", "lte", "in", "new", "instanceof", "shl", "shr", "ushr", "band", "bor", "xor", "this", "_parameter", "_databaseId");
  /** 매퍼가 파라미터로 세지 않는 타입. */
  private static final Pattern NOT_PARAM = Pattern.compile("RowBounds|ResultHandler\\b.*");
  /** selectList("Order.selectList", vo) 처럼 글로 부르는 쿼리. */
  private static final Pattern NAMED = Pattern.compile("\\b(?:select\\w*|insert|update|delete|list)\\s*\\(\\s*\"([\\w.]+)\\.(\\w+)\"\\s*[,)]");
  private static final Pattern STAR = Pattern.compile("(?:[\\w$\"]+\\s*\\.\\s*)?\\*");
  private static final Pattern PLAIN = Pattern.compile("(?:[\\w$#\"]+\\s*\\.\\s*)*\"?([A-Za-z_][\\w$#]*)\"?");
  private static final Pattern ALIASED = Pattern.compile("(?is).*(?:\\bAS\\s+|(?<=[\\w$\"')])\\s+(?<!\\b(?:AND|OR|NOT|IS|IN|LIKE|THEN|ELSE|BETWEEN|WHEN|CASE)\\s)|(?<=\\)))\"?([A-Za-z_][\\w$#]*)\"?");
  private static final Set<String> NOT_ALIAS = Set.of("end", "null", "sysdate");
  private static final Pattern NUMBERING = Pattern.compile("(?i)\\bROWNUM\\b|\\bOVER\\s*\\(");
  private static final Pattern HEAD = Pattern.compile("(?i)^\\s*(?:DISTINCT|ALL|UNIQUE)\\s+");
  private static final Pattern WORD = Pattern.compile("(?i)(?<![\\w$#.])(SELECT|FROM)(?![\\w$#])");
  private static final Pattern NOISE = Pattern.compile("(?s)<!--.*?-->|/\\*.*?\\*/|--[^\\n]*|</?[A-Za-z][^>]*>|<!\\[CDATA\\[|]]>");

  private final Project project;
  private final Map<String, PsiClass> classes = new HashMap<>();
  private final Map<String, MapperDoc> docs = new LinkedHashMap<>();
  private final Map<String, String> texts;
  /** 자바 파일마다 그 안의 클래스들. */
  private final Map<String, List<PsiClass>> javas = new LinkedHashMap<>();
  /** 문법 에러가 있어 메서드 · 필드를 다 읽지 못한 자바 글이 있다. */
  private boolean broken;

  private MapperLinks(Project project, Map<String, String> texts) {
    this.project = project;
    this.texts = texts;
    texts.forEach((path, text) -> {
      if (path.endsWith(".xml") && MapperDoc.isMapperText(text)) docs.put(path, MapperDoc.parse(text));
      if (!path.endsWith(".java")) return;
      PsiFile f = PsiFileFactory.getInstance(project).createFileFromText("Answer.java", JavaFileType.INSTANCE, text);
      broken |= PsiTreeUtil.hasErrorElements(f);
      List<PsiClass> own = javas.computeIfAbsent(path, k -> new ArrayList<>());
      for (PsiClass c : PsiTreeUtil.findChildrenOfType(f, PsiClass.class)) if (!(c instanceof PsiTypeParameter) && c.getQualifiedName() != null) own.add(c);
      for (PsiClass c : own) classes.put(c.getQualifiedName(), c);
    });
  }

  /** before · after 는 고친 파일의 경로 → 글(새 파일은 before 에 없다), written 은 어느 파일의 것인지 모르는 코드(거기 있는 이름은 내지 않는다). 결과는 경로 → 새로 어긋난 것들. */
  static Map<String, List<String>> problems(Project project, Map<String, String> before, Map<String, String> after, String written) {
    MapperLinks links = new MapperLinks(project, after);
    if (links.broken) return Map.of();
    Map<String, Set<String>> now = links.all();
    now.values().forEach(found -> found.removeIf(one -> said(written, one)));
    if (now.values().stream().allMatch(Set::isEmpty)) return Map.of();
    Map<String, Set<String>> was = new MapperLinks(project, before).all();
    Map<String, List<String>> out = new LinkedHashMap<>();
    now.forEach((path, found) -> {
      Set<String> old = was.getOrDefault(path, Set.of());
      found.removeAll(old);
      // parameterType 에 부모를 적고 자식을 넘기던 쿼리는 무엇을 받는지 모른다.
      found.removeIf(one -> one.startsWith(NO_PARAM) && old.stream().anyMatch(o -> o.startsWith(NO_PARAM) && o.contains(one.substring(one.indexOf(" ["), one.indexOf("] ") + 1))));
      Map<String, List<String>> lines = new LinkedHashMap<>();
      for (String one : found) lines.computeIfAbsent(one.substring(0, one.indexOf(": ") + 2), k -> new ArrayList<>()).add(one.substring(one.indexOf(": ") + 2));
      lines.forEach((head, items) -> out.computeIfAbsent(path, k -> new ArrayList<>()).add(head + String.join(", ", items)));
    });
    return out;
  }

  /** 찾은 것의 이름이 written 에 낱말로 있는가. 칼럼과 필드는 밑줄과 대소문자가 다르다. */
  static boolean said(String written, String one) {
    String name = one.substring(one.indexOf(": ") + 2).replaceFirst(" .*", "");
    return !written.isEmpty() && Pattern.compile("(?<![\\w$])" + Pattern.quote(plain(name.substring(name.lastIndexOf('.') + 1))) + "(?![\\w$])").matcher(plain(written)).find();
  }

  private Map<String, Set<String>> all() {
    Map<String, Set<String>> out = new LinkedHashMap<>();
    docs.forEach((path, doc) -> out.put(path, mapper(texts.get(path), doc)));
    javas.forEach((path, own) -> out.put(path, java(texts.get(path), own)));
    return out;
  }

  // ---------------------------------------------------------------- id ↔ 메서드

  /** 이 namespace 의 모든 문장 id. 매퍼 XML 이 없으면 null. */
  private @Nullable Set<String> ids(String namespace) {
    Set<String> out = new HashSet<>();
    boolean any = false;
    for (MapperIndex.Entry e : MapperIndex.find(project, namespace)) {
      any = true;
      if (!docs.containsKey(e.file().getPath())) out.addAll(e.ids().keySet());
    }
    for (MapperDoc d : docs.values()) {
      if (!namespace.equals(d.namespace)) continue;
      any = true;
      for (MapperDoc.Node s : d.statements) out.add(s.attr("id"));
    }
    return any ? out : null;
  }

  private Set<String> java(String text, List<PsiClass> own) {
    Set<String> out = new LinkedHashSet<>();
    for (PsiClass c : own) {
      if (!c.isInterface()) {
        overrides(c, out);
        continue;
      }
      Set<String> ids = ids(c.getQualifiedName());
      if (ids == null) continue;
      for (PsiMethod m : c.getMethods()) {
        if (!ids.contains(m.getName()) && LayerRules.needsStatement(m.hasModifierProperty(PsiModifier.DEFAULT), m.hasModifierProperty(PsiModifier.STATIC), LayerNav.annotationNames(m))) out.add(NO_STATEMENT + m.getName());
      }
      // 매퍼 XML 도 고쳤으면 거기서 본다.
      if (docs.values().stream().anyMatch(d -> c.getQualifiedName().equals(d.namespace)) || !complete(c, new HashSet<>())) continue;
      for (String id : ids) if (id != null && methods(c, id).isEmpty()) out.add(NO_METHOD + id + " (" + c.getName() + ")");
    }
    Matcher m = NAMED.matcher(text);
    while (m.find()) {
      Set<String> ids = ids(m.group(1));
      if (ids != null && !ids.contains(m.group(2)) && !ids.contains(m.group(2) + "_S")) out.add(NO_STATEMENT + m.group(1) + "." + m.group(2));
    }
    return out;
  }

  /** 이름이 name 인 메서드들. 상위 타입도 같이 고쳤으면 그것의 메서드까지. */
  private List<PsiMethod> methods(PsiClass c, String name) {
    List<PsiMethod> out = new ArrayList<>(List.of(c.findMethodsByName(name, true)));
    for (PsiClass s : InheritanceUtil.getSuperClasses(c)) if (over(s) != s) out.addAll(List.of(over(s).findMethodsByName(name, true)));
    return out;
  }

  /** 같이 고친 인터페이스까지 봐도 상위에 없는 @Override 메서드. */
  private void overrides(PsiClass c, Set<String> out) {
    if (!complete(c, new HashSet<>())) return;
    Set<String> had = new HashSet<>();
    for (PsiClass s : InheritanceUtil.getSuperClasses(c)) for (PsiMethod m : over(s).getAllMethods()) had.add(m.getName());
    String owner = c.getImplementsListTypes().length > 0 ? c.getImplementsListTypes()[0].getClassName() : String.valueOf(c.getName());
    for (PsiMethod m : c.getMethods()) if (LayerNav.annotationNames(m).stream().anyMatch(n -> n.endsWith("Override")) && !had.contains(m.getName())) out.add(NO_SUPER + m.getName() + " (" + owner + ")");
  }

  private Set<String> mapper(String text, MapperDoc doc) {
    Set<String> out = new LinkedHashSet<>();
    PsiClass mapper = doc.namespace == null ? null : over(LayerCode.findClass(project, doc.namespace));
    if (mapper == null && doc.namespace != null) mapper = classes.get(doc.namespace);
    if (mapper != null && !mapper.isInterface()) mapper = null;
    for (MapperDoc.Node s : doc.statements) {
      ProgressManager.checkCanceled();
      if (s.attr("id") == null) continue;
      List<PsiMethod> ms = mapper == null ? List.of() : methods(mapper, s.attr("id"));
      if (mapper != null && ms.isEmpty() && complete(mapper, new HashSet<>())) out.add(NO_METHOD + s.attr("id") + " (" + mapper.getName() + ")");
      Names names = ms.size() > 1 ? null : names(s, ms.isEmpty() ? null : ms.get(0));
      if (names != null) params(text, doc, s, names, out);
      if ("select".equals(s.name)) results(text, doc, s, out);
    }
    for (MapperDoc.Node n : AnswerMerge.parts(doc).values()) if ("resultMap".equals(n.name)) mapped(n, find(n.attr("type")), out);
    return out;
  }

  /** 「dlvDt [insertOrder] (OrderDto)」. 괄호 안은 맞지 않는 상대의 파일 이름이다. */
  private static String line(String head, String name, MapperDoc.Node s, String owner) { return head + name + " [" + s.attr("id") + "] (" + owner + ")"; }

  // ---------------------------------------------------------------- 파라미터

  /** 문장이 쓸 수 있는 이름 → 그 타입(모르거나 더 볼 것이 없으면 null). owner 는 알릴 때 적을 타입 이름. */
  private record Names(Map<String, PsiClass> all, String owner) {}

  private @Nullable Names names(MapperDoc.Node s, @Nullable PsiMethod m) {
    List<PsiParameter> ps = new ArrayList<>();
    boolean named = false;
    if (m != null) {
      for (PsiParameter p : m.getParameterList().getParameters()) {
        if (NOT_PARAM.matcher(p.getType().getPresentableText()).matches()) continue;
        ps.add(p);
        named |= p.hasAnnotation("org.apache.ibatis.annotations.Param") || p.getText().contains("@Param");
      }
      if (ps.isEmpty()) return null;
    }
    if (ps.size() > 1 || named) {
      Map<String, PsiClass> out = new HashMap<>();
      for (int k = 0; k < ps.size(); k++) {
        String name = StatementParams.paramName(ps.get(k));
        // @Param(상수) 는 이름을 알 수 없다.
        if (name == null && ps.get(k).getText().contains("@Param")) return null;
        PsiClass c = dto(ps.get(k).getType());
        out.put(name != null ? name : ps.get(k).getName(), c);
        out.put("param" + (k + 1), c);
        out.put("arg" + k, c);
      }
      return new Names(out, m.getContainingClass().getName());
    }
    if (ps.size() == 1) {
      PsiType t = ps.get(0).getType();
      if (t instanceof PsiArrayType || InheritanceUtil.isInheritor(t, "java.util.Collection")) {
        Map<String, PsiClass> out = new HashMap<>();
        for (String n : List.of("collection", "list", "array", "arg0", "param1", String.valueOf(ps.get(0).getName()))) out.put(n, null);
        return new Names(out, m.getContainingClass().getName());
      }
      return names(dto(t));
    }
    return names(find(MapperParams.checkedType(s)));
  }

  /** 자식 클래스가 있으면 자식을 넘겨 자식의 필드도 쓸 수 있어 모르는 것으로 본다. */
  private @Nullable Names names(@Nullable PsiClass c) {
    PsiClass real = c == null ? null : LayerCode.findClass(project, c.getQualifiedName());
    if (c == null || real != null && DirectClassInheritorsSearch.search(real).findFirst() != null) return null;
    for (PsiClass n : classes.values()) for (PsiClassType t : n.getExtendsListTypes()) if (t.getClassName().equals(c.getName())) return null;
    Map<String, PsiClass> out = new HashMap<>();
    for (String p : properties(c)) out.put(p, null);
    return new Names(out, c.getName());
  }

  private void params(String text, MapperDoc doc, MapperDoc.Node s, Names names, Set<String> out) {
    Set<String> locals = new HashSet<>(MapperParams.localNames(s));
    Set<String> used = new LinkedHashSet<>();
    List<MapperDoc.Node> parts = new ArrayList<>(List.of(s));
    for (int k = 0; k < parts.size(); k++) {
      locals.addAll(MapperParams.localNames(parts.get(k)));
      for (MapperParams.Ref r : MapperParams.refs(text, parts.get(k))) {
        Matcher m = PATH.matcher(text).region(text.lastIndexOf("#{", r.start()), text.length());
        if (m.lookingAt()) used.add(m.group(1));
      }
      walk(doc, parts.get(k), parts, used);
    }
    for (String path : used) {
      String[] at = path.split("\\.");
      if (at.length == 0 || at[0].isEmpty() || locals.contains(at[0]) || WORDS.contains(at[0]) || Character.isDigit(at[0].charAt(0))) continue;
      if (!names.all.containsKey(at[0])) out.add(line(NO_PARAM, path, s, names.owner));
      else if (at.length > 1 && names.all.get(at[0]) != null && !properties(names.all.get(at[0])).contains(at[1])) out.add(line(NO_PARAM, path, s, names.all.get(at[0]).getName()));
    }
  }

  /** test · collection · bind 의 이름들. include 한 조각은 parts 에 더한다. */
  private static void walk(MapperDoc doc, MapperDoc.Node n, List<MapperDoc.Node> parts, Set<String> used) {
    for (MapperDoc.Node c : n.children) {
      if (c.name == null) continue;
      if (c.name.equals("include")) for (MapperDoc.Node p : AnswerMerge.parts(doc).values()) if (p.name.equals("sql") && p.attr("id").equals(c.attr("refid")) && !parts.contains(p)) parts.add(p);
      String code = c.name.equals("foreach") ? c.attr("collection") : c.name.equals("bind") ? c.attr("value") : c.attr("test");
      if (code != null) {
        code = TEXT.matcher(code.replace("&quot;", "\"").replace("&apos;", "'").replace("&gt;", ">").replace("&lt;", "<").replace("&amp;", "&")).replaceAll(" ");
        Matcher m = OGNL.matcher(code);
        while (m.find()) if (!WORDS.contains(m.group())) used.add(m.group());
        m = CALLED.matcher(code);
        while (m.find()) used.add(m.group(1));
      }
      walk(doc, c, parts, used);
    }
  }

  // ---------------------------------------------------------------- 결과

  private void results(String text, MapperDoc doc, MapperDoc.Node s, Set<String> out) {
    PsiClass c = find(s.attr("resultType"));
    Set<String> known = new HashSet<>();
    if (s.attr("resultMap") != null) {
      Set<String> seen = new HashSet<>();
      for (String id = s.attr("resultMap"); id != null && seen.add(id); ) {
        MapperDoc.Node rm = AnswerMerge.parts(doc).get("resultMap#" + id + "#null");
        if (rm == null) return;
        if (c == null) c = find(rm.attr("type"));
        // 다른 쿼리 · resultMap 으로 이어지는 칼럼은 여기서 알 수 없다.
        if (!columns(doc, rm, known, new HashSet<>())) return;
        id = rm.attr("extends");
      }
    }
    if (c == null) return;
    for (String p : properties(c)) known.add(plain(p));
    for (String name : outputs(NOISE.matcher(text.substring(s.start, s.end)).replaceAll(" "))) if (!known.contains(plain(name))) out.add(line(NO_RESULT, name, s, c.getName()));
  }

  private static boolean columns(MapperDoc doc, MapperDoc.Node n, Set<String> out, Set<MapperDoc.Node> seen) {
    if (!seen.add(n)) return true;
    for (MapperDoc.Node c : n.children) {
      if (c.name == null) continue;
      if (c.attr("select") != null || c.attr("columnPrefix") != null || c.name.equals("discriminator")) return false;
      if (c.attr("column") != null) out.add(plain(c.attr("column")));
      MapperDoc.Node to = c.attr("resultMap") == null ? null : AnswerMerge.parts(doc).get("resultMap#" + c.attr("resultMap") + "#null");
      if (to == null && c.attr("resultMap") != null || to != null && !columns(doc, to, out, seen) || !columns(doc, c, out, seen)) return false;
    }
    return true;
  }

  private void mapped(MapperDoc.Node n, @Nullable PsiClass c, Set<String> out) {
    Set<String> props = c == null ? Set.of() : properties(c);
    for (MapperDoc.Node r : n.children) {
      if (r.name == null || r.name.equals("constructor") || r.name.equals("discriminator")) continue;
      String p = r.attr("property");
      if (c != null && p != null && !props.contains(p.replaceFirst("[.\\[].*", "").strip())) out.add(line(NO_RESULT, p, n, c.getName()));
      if (r.name.equals("association") || r.name.equals("collection")) mapped(r, find(r.attr("ofType") != null ? r.attr("ofType") : r.attr("javaType")), out);
    }
  }

  private static String plain(String name) { return name.strip().replace("_", "").toLowerCase(Locale.ROOT); }

  /** 쿼리가 내보내는 이름들. SELECT * 이면 FROM 의 인라인 뷰 것. 순번(ROWNUM · OVER)과 이름을 알 수 없는 식은 뺀다. */
  static List<String> outputs(String sql) {
    List<String> out = new ArrayList<>();
    String masked = SqlParts.mask(sql);
    int[] depth = SqlParts.depth(masked);
    int from = 0;
    for (int level = 0; ; level++) {
      int start = word(masked, depth, "SELECT", from, level);
      if (start < 0) return out;
      int end = word(masked, depth, "FROM", start, level);
      if (end < 0) end = masked.length();
      boolean star = false;
      for (String item : SqlParts.splitCommas(HEAD.matcher(sql.substring(start + 6, end)).replaceFirst(""))) {
        String one = item.strip();
        if (STAR.matcher(one).matches()) {
          star = true;
          continue;
        }
        if (NUMBERING.matcher(one).find()) continue;
        Matcher m = PLAIN.matcher(one);
        if (!m.matches()) m = ALIASED.matcher(one);
        if (m.matches() && !NOT_ALIAS.contains(m.group(1).toLowerCase(Locale.ROOT))) out.add(m.group(1));
      }
      int open = Math.min(masked.length(), end + 4);
      while (open < masked.length() && Character.isWhitespace(masked.charAt(open))) open++;
      if (!star || open >= masked.length() || masked.charAt(open) != '(') return out;
      from = open;
    }
  }

  private static int word(String masked, int[] depth, String word, int from, int level) {
    Matcher m = WORD.matcher(masked);
    for (int at = from; m.find(at); at = m.end()) if (depth[m.start()] == level && m.group(1).equalsIgnoreCase(word)) return m.start();
    return -1;
  }

  // ---------------------------------------------------------------- 클래스

  private @Nullable PsiClass over(@Nullable PsiClass c) { return c == null ? null : classes.getOrDefault(String.valueOf(c.getQualifiedName()), c); }

  /** type 의 DTO. Map · 기본형 · 못 읽는 것이면 null. */
  private @Nullable PsiClass find(@Nullable String type) {
    if (type == null || type.isBlank() || MapperParams.isBuiltinType(type)) return null;
    PsiClass c = over(DtoFields.find(project, type));
    if (c != null) return usable(c);
    List<PsiClass> made = new ArrayList<>();
    for (PsiClass n : classes.values()) if (type.equals(n.getQualifiedName()) || type.equalsIgnoreCase(n.getName()) && LayerCode.findClass(project, n.getQualifiedName()) == null) made.add(n);
    return made.size() == 1 ? usable(made.get(0)) : null;
  }

  private @Nullable PsiClass dto(PsiType t) {
    PsiClass c = t instanceof PsiClassType ct ? ct.resolve() : null;
    if (c == null || c instanceof PsiTypeParameter || c.isEnum() || c.getQualifiedName() == null || MapperParams.isBuiltinType(c.getQualifiedName())) return null;
    return usable(over(c));
  }

  private static @Nullable PsiClass usable(@Nullable PsiClass c) { return c == null || c.isEnum() || c.isInterface() || DtoFields.isMap(c) || !complete(c, new HashSet<>()) ? null : c; }

  private Set<String> properties(PsiClass c) {
    Set<String> out = new HashSet<>(DtoFields.properties(c));
    // 부모도 같이 고쳤을 수 있다.
    for (PsiClass s : InheritanceUtil.getSuperClasses(c)) if (over(s) != s) out.addAll(DtoFields.properties(over(s)));
    for (PsiMethod m : c.getAllMethods()) if (m.getName().length() > 3 && m.getName().startsWith("set")) out.add(Character.toLowerCase(m.getName().charAt(3)) + m.getName().substring(4));
    return out;
  }

  private static boolean complete(PsiClass c, Set<PsiClass> seen) {
    if (!seen.add(c)) return true;
    for (PsiClassType t : c.getSuperTypes()) {
      PsiClass s = t.resolve();
      if (s == null || !complete(s, seen)) return false;
    }
    return true;
  }
}
