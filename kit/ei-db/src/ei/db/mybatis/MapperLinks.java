package ei.db.mybatis;

import com.intellij.ide.highlighter.JavaFileType;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiArrayType;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiClassType;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiFileFactory;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiModifier;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.PsiRecordComponent;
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
import java.util.Objects;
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
  private static final Pattern DOLLAR = Pattern.compile("\\$\\{\\s*([\\w.]+)\\s*}");
  private static final Pattern TEXT = Pattern.compile("'[^']*'|\"[^\"]*\"|@[\\w$.]+@\\w+|\\b(?:instanceof|new)\\s+[\\w$.]+");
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
  private static final Pattern NOISE = Pattern.compile("(?s)<!--.*?-->|/\\*.*?\\*/|--[^\\n]*|</?[A-Za-z](?:\"[^\"]*+\"|'[^']*+'|[^>\"']++)*+>|<!\\[CDATA\\[|]]>");

  private final Project project;
  private final Map<String, PsiClass> classes = new HashMap<>();
  private final Map<String, MapperDoc> docs = new LinkedHashMap<>();
  private final Map<String, String> texts;
  /** 자바 파일마다 그 안의 클래스들. */
  private final Map<String, List<PsiClass>> javas = new LinkedHashMap<>();
  private final Map<PsiClass, Set<String>> properties = new HashMap<>();
  /** 고치기 전 매퍼들이 ${} 로 쓰던 이름들. MyBatis 설정이 주는 것(${schema})일 수 있다. 고치기 전 매퍼가 없으면 null 이고 ${} 를 보지 않는다. */
  private @Nullable Set<String> dollars;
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

  /**
   * 고친 자바가 전과 달라 다시 볼, 같이 고치지 않은 매퍼 XML 들(→ 그 자바의 경로): 메서드의 이름 · 파라미터가 바뀐 매퍼 인터페이스의 것, DTO 에서 없어진 필드를 쓰는 것.
   */
  private static Map<VirtualFile, String> others(Project project, MapperLinks was, MapperLinks now) {
    Map<VirtualFile, String> out = new LinkedHashMap<>();
    if (was.broken) return out;
    Map<String, Pattern> gone = new LinkedHashMap<>();
    now.javas.forEach((path, own) -> {
      for (PsiClass c : own) {
        PsiClass old = was.classes.get(c.getQualifiedName());
        if (old == null) continue;
        if (c.isInterface()) {
          if (!signatures(old).equals(signatures(c))) for (MapperIndex.Entry e : MapperIndex.find(project, c.getQualifiedName())) out.putIfAbsent(e.file(), path);
          continue;
        }
        Set<String> lost = new HashSet<>(was.properties(old));
        lost.removeAll(now.properties(c));
        lost.removeIf(p -> !p.matches("\\w+"));
        if (!lost.isEmpty()) gone.merge(path, Pattern.compile("(?i)\\b(?:" + String.join("|", lost).replaceAll("(?<=[a-z0-9])(?=[A-Z])", "_?") + ")\\b"), (a, b) -> Pattern.compile(a.pattern() + "|" + b.pattern()));
      }
    });
    if (!gone.isEmpty()) for (MapperIndex.Entry e : MapperIndex.all(project)) {
      ProgressManager.checkCanceled();
      if (now.docs.containsKey(e.file().getPath()) || out.containsKey(e.file())) continue;
      String text = MapperFiles.text(e.file());
      for (Map.Entry<String, Pattern> g : gone.entrySet()) if (g.getValue().matcher(text).find()) out.putIfAbsent(e.file(), g.getKey());
    }
    out.keySet().removeIf(f -> now.docs.containsKey(f.getPath()));
    out.keySet().retainAll(new HashSet<>(MapperFiles.originals(project, out.keySet())));
    return out;
  }

  private static Set<String> signatures(PsiClass c) {
    Set<String> out = new HashSet<>();
    for (PsiMethod m : c.getMethods()) out.add(m.getName() + AnswerMerge.bare(m.getParameterList().getText()));
    return out;
  }

  /** before · after 는 고친 파일의 경로 → 글(새 파일은 before 에 없다), written 은 어느 파일의 것인지 모르는 코드(거기 있는 이름은 내지 않는다). 결과는 경로 → 새로 어긋난 것들. */
  static Map<String, List<String>> problems(Project project, Map<String, String> before, Map<String, String> after, String written) {
    MapperLinks links = new MapperLinks(project, after);
    if (links.broken) return Map.of();
    MapperLinks origin = new MapperLinks(project, before);
    Map<VirtualFile, String> others = others(project, origin, links);
    if (!others.isEmpty()) {
      Map<String, String> first = new LinkedHashMap<>(before);
      Map<String, String> last = new LinkedHashMap<>(after);
      for (VirtualFile f : others.keySet()) for (Map<String, String> m : List.of(first, last)) m.put(f.getPath(), MapperFiles.text(f));
      links = new MapperLinks(project, last);
      origin = new MapperLinks(project, first);
    }
    if (!origin.docs.isEmpty()) links.dollars = new HashSet<>();
    for (String path : origin.docs.keySet()) for (Matcher m = DOLLAR.matcher(origin.texts.get(path)); m.find(); ) links.dollars.add(m.group(1));
    Map<String, Set<String>> now = links.all();
    now.values().forEach(found -> found.removeIf(one -> said(written, one) || signed(written, one)));
    if (now.values().stream().allMatch(Set::isEmpty)) return Map.of();
    Map<String, Set<String>> was = origin.all();
    now.forEach((path, found) -> {
      Set<String> old = was.getOrDefault(path, Set.of());
      found.removeAll(old);
      // parameterType 에 부모를 적고 자식을 넘기던 쿼리는 무엇을 받는지 모른다.
      found.removeIf(one -> one.startsWith(NO_PARAM) && old.stream().anyMatch(o -> o.startsWith(NO_PARAM) && o.contains(one.substring(one.indexOf(" ["), one.indexOf("] ") + 1))));
    });
    // 고치지 않은 매퍼의 것은 고친 자바에 매퍼 이름과 함께 적는다. 한 매퍼(DB 마다 하나씩 있으면 그것들)의 같은 이름은 한 번만.
    Set<String> seen = new HashSet<>();
    for (Map.Entry<VirtualFile, String> e : others.entrySet()) {
      Set<String> to = now.computeIfAbsent(e.getValue(), k -> new LinkedHashSet<>());
      String space = links.docs.containsKey(e.getKey().getPath()) ? links.docs.get(e.getKey().getPath()).namespace : null;
      for (String one : now.getOrDefault(e.getKey().getPath(), Set.of())) if (seen.add(space + one.replaceFirst(" \\[.*", ""))) to.add(one.replaceFirst(" \\[", " [" + Matcher.quoteReplacement(e.getKey().getName()) + " "));
      now.remove(e.getKey().getPath());
    }
    Map<String, List<String>> out = new LinkedHashMap<>();
    now.forEach((path, found) -> {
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

  /** written 에 그 쿼리의 인터페이스 메서드가 있어 파라미터가 바뀌는가. */
  private static boolean signed(String written, String one) {
    if (!one.startsWith(NO_PARAM)) return false;
    String id = one.substring(one.indexOf(" [") + 2, one.indexOf("] "));
    return Pattern.compile("(?<=[\\w>\\]])(?<!\\b(?:return|else))\\s+" + Pattern.quote(id) + "\\s*+\\((?:[^;{}()]|\\([^()]*\\))*+\\)\\s*+(?:throws\\s[^;{}]*)?;").matcher(written).find();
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
      for (String id : ids) if (id != null && methods(c, id).isEmpty() && !nested(c.getQualifiedName(), id)) out.add(NO_METHOD + id + " (" + c.getName() + ")");
    }
    Matcher m = NAMED.matcher(text);
    while (m.find()) {
      Set<String> ids = ids(m.group(1));
      if (ids != null && !ids.contains(m.group(2)) && !ids.contains(m.group(2) + "_S")) out.add(NO_STATEMENT + m.group(1) + "." + m.group(2));
    }
    return out;
  }

  /** resultMap 의 select 로 부르는 쿼리인가. 인터페이스에 메서드가 없어도 된다. */
  private boolean nested(String namespace, String id) {
    Pattern p = Pattern.compile("\\sselect\\s*=\\s*[\"'](?:" + Pattern.quote(namespace) + "\\.)?" + Pattern.quote(id) + "[\"']");
    for (String path : docs.keySet()) if (p.matcher(texts.get(path)).find()) return true;
    for (MapperIndex.Entry e : MapperIndex.find(project, namespace)) if (!docs.containsKey(e.file().getPath()) && p.matcher(MapperFiles.text(e.file())).find()) return true;
    return false;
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
    for (PsiRecordComponent r : c.getRecordComponents()) had.add(r.getName());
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
      if (mapper != null && ms.isEmpty() && complete(mapper, new HashSet<>()) && !nested(doc.namespace, s.attr("id"))) out.add(NO_METHOD + s.attr("id") + " (" + mapper.getName() + ")");
      Names names = ms.size() > 1 ? null : names(s, ms.isEmpty() ? null : ms.get(0));
      if (names != null) params(text, doc, s, names, out);
      if ("select".equals(s.name)) results(text, doc, s, out);
    }
    for (MapperDoc.Node n : AnswerMerge.parts(doc).values()) if ("resultMap".equals(n.name)) mapped(n, n, find(n.attr("type")), out);
    return out;
  }

  /** 「dlvDt [insertOrder] (OrderDto)」. 괄호 안은 맞지 않는 상대의 파일 이름이다. */
  private static String line(String head, String name, MapperDoc.Node s, String owner) { return head + name + " [" + s.attr("id") + "] (" + owner + ")"; }

  // ---------------------------------------------------------------- 파라미터

  /** 문장이 쓸 수 있는 이름 → 그 타입(모르면 null). dto 는 파라미터가 DTO 하나일 때 그것, owner 는 알릴 때 적을 타입 이름. */
  private record Names(Map<String, PsiType> all, @Nullable PsiClass dto, String owner) {}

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
      Map<String, PsiType> out = new HashMap<>();
      for (int k = 0; k < ps.size(); k++) {
        String name = StatementParams.paramName(ps.get(k));
        // @Param(상수) 는 이름을 알 수 없다.
        if (name == null && ps.get(k).getText().contains("@Param")) return null;
        PsiType t = ps.get(k).getType();
        out.put(name != null ? name : ps.get(k).getName(), t);
        out.put("param" + (k + 1), t);
        out.put("arg" + k, t);
      }
      return new Names(out, null, m.getContainingClass().getName());
    }
    if (ps.size() == 1) {
      PsiType t = ps.get(0).getType();
      if (t instanceof PsiArrayType || InheritanceUtil.isInheritor(t, "java.util.Collection")) {
        Map<String, PsiType> out = new HashMap<>();
        for (String n : List.of("collection", "list", "array", "arg0", "param1", String.valueOf(ps.get(0).getName()))) out.put(n, t);
        return new Names(out, null, m.getContainingClass().getName());
      }
      return names(dto(t));
    }
    return names(find(MapperParams.checkedType(s)));
  }

  private @Nullable Names names(@Nullable PsiClass c) {
    if (c == null || extended(c)) return null;
    Map<String, PsiType> out = new HashMap<>();
    for (String p : properties(c)) out.put(p, null);
    return new Names(out, c, c.getName());
  }

  /** 자식 클래스가 있으면 자식을 넘겨 자식의 필드도 쓸 수 있어 모르는 것으로 본다. */
  private boolean extended(PsiClass c) {
    PsiClass real = LayerCode.findClass(project, c.getQualifiedName());
    if (real != null && DirectClassInheritorsSearch.search(real).findFirst() != null) return true;
    for (PsiClass n : classes.values()) for (PsiClassType t : n.getExtendsListTypes()) if (t.getClassName().equals(c.getName())) return true;
    return false;
  }

  /** c 의 필드 · getter 의 타입. 모르면 null. */
  private @Nullable PsiType type(PsiClass c, String property) {
    List<PsiClass> all = new ArrayList<>(List.of(c));
    for (PsiClass s : InheritanceUtil.getSuperClasses(c)) all.add(over(s));
    for (PsiClass one : all) {
      PsiField f = one.findFieldByName(property, false);
      if (f != null) return f.getType();
      for (PsiMethod m : one.findMethodsByName("get" + StringUtil.capitalize(property), false)) if (m.getParameterList().isEmpty()) return m.getReturnType();
    }
    return null;
  }

  /** 배열 · 컬렉션에 든 것의 타입. */
  private static @Nullable PsiType item(@Nullable PsiType t) {
    if (t instanceof PsiArrayType a) return a.getComponentType();
    return t instanceof PsiClassType c && c.getParameterCount() == 1 && InheritanceUtil.isInheritor(t, "java.util.Collection") ? c.getParameters()[0] : null;
  }

  /** 점으로 이어 적은 이름을 끝까지 따라간 타입. 모르면 null. wrong 이면 없는 이름을 out 에 적는다. items 는 foreach 의 item 들. */
  private @Nullable PsiType follow(String path, MapperDoc.Node s, Names names, Map<String, PsiType> items, @Nullable Set<String> out) {
    String[] at = path.split("\\.");
    if (at.length == 0) return null;
    PsiType t = items.containsKey(at[0]) ? items.get(at[0]) : names.dto != null ? type(names.dto, at[0]) : names.all.get(at[0]);
    for (int k = 1; k < at.length; k++) {
      PsiClass c = t == null ? null : dto(t);
      if (c == null || extended(c)) return null;
      if (!properties(c).contains(at[k])) {
        if (out != null) out.add(line(NO_PARAM, path, s, c.getName()));
        return null;
      }
      t = type(c, at[k]);
    }
    return t;
  }

  /** foreach 의 item → 그 타입. 한 문장에서 같은 이름을 다른 것에 쓰면 모르는 것이다. */
  private void items(MapperDoc.Node n, MapperDoc.Node s, Names names, Map<String, PsiType> items) {
    for (MapperDoc.Node c : n.children) {
      if (c.name == null) continue;
      if (c.name.equals("foreach") && c.attr("item") != null) {
        PsiType t = c.attr("collection") == null ? null : item(follow(c.attr("collection").strip(), s, names, items, null));
        String name = c.attr("item").strip();
        items.put(name, items.containsKey(name) && !Objects.equals(t, items.get(name)) ? null : t);
      }
      items(c, s, names, items);
    }
  }

  private void params(String text, MapperDoc doc, MapperDoc.Node s, Names names, Set<String> out) {
    Set<String> locals = new HashSet<>(MapperParams.localNames(s));
    Set<String> used = new LinkedHashSet<>();
    List<MapperDoc.Node> parts = new ArrayList<>(List.of(s));
    for (int k = 0; k < parts.size(); k++) {
      locals.addAll(MapperParams.localNames(parts.get(k)));
      walk(text, doc, parts.get(k), parts, used, locals);
    }
    List<MapperDoc.Node> keys = new ArrayList<>(List.of(s));
    for (MapperDoc.Node c : s.children) if ("selectKey".equals(c.name)) keys.add(c);
    for (MapperDoc.Node k : keys) {
      if (k.attr("keyProperty") == null) continue;
      // 파라미터가 DTO 하나가 아니면 MyBatis 가 그 이름을 새로 만든다.
      for (String p : k.attr("keyProperty").split(",")) if (names.dto != null) used.add(p.strip());
      else locals.add(p.strip());
    }
    Map<String, PsiType> items = new HashMap<>();
    for (MapperDoc.Node p : parts) items(p, s, names, items);
    Set<String> binds = new HashSet<>(locals);
    binds.removeAll(items.keySet());
    for (String path : used) {
      String[] at = path.split("\\.");
      if (at.length == 0 || at[0].isEmpty() || binds.contains(at[0]) || WORDS.contains(at[0]) || Character.isDigit(at[0].charAt(0))) continue;
      if (items.containsKey(at[0]) || names.all.containsKey(at[0])) follow(path, s, names, items, out);
      else out.add(line(NO_PARAM, path, s, names.owner));
    }
  }

  /** #{} · ${} · test · collection · bind 의 이름들. include 한 조각은 parts 에, include 가 주는 이름은 locals 에 더한다. */
  private void walk(String text, MapperDoc doc, MapperDoc.Node n, List<MapperDoc.Node> parts, Set<String> used, Set<String> locals) {
    for (MapperDoc.Node c : n.children) {
      if (c.name == null) {
        for (Matcher m = PATH.matcher(text).region(c.start, Math.min(c.end, text.length())); m.find(); ) used.add(m.group(1));
        if (dollars != null) for (Matcher m = DOLLAR.matcher(text).region(c.start, Math.min(c.end, text.length())); m.find(); ) if (!dollars.contains(m.group(1))) used.add(m.group(1));
        continue;
      }
      if (c.name.equals("property") && c.attr("name") != null) locals.add(c.attr("name").strip());
      if (c.name.equals("include")) for (MapperDoc.Node p : AnswerMerge.parts(doc).values()) if (p.name.equals("sql") && p.attr("id").equals(c.attr("refid")) && !parts.contains(p)) parts.add(p);
      String code = c.name.equals("foreach") ? c.attr("collection") : c.name.equals("bind") ? c.attr("value") : c.attr("test");
      if (code != null) {
        code = TEXT.matcher(code.replace("&quot;", "\"").replace("&apos;", "'").replace("&gt;", ">").replace("&lt;", "<").replace("&amp;", "&")).replaceAll(" ");
        Matcher m = OGNL.matcher(code);
        while (m.find()) if (!WORDS.contains(m.group())) used.add(m.group());
        m = CALLED.matcher(code);
        while (m.find()) used.add(m.group(1));
      }
      walk(text, doc, c, parts, used, locals);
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
      if (c.attr("select") != null || c.attr("columnPrefix") != null || "true".equals(c.attr("autoMapping")) || c.name.equals("discriminator")) return false;
      if (c.attr("column") != null) out.add(plain(c.attr("column")));
      MapperDoc.Node to = c.attr("resultMap") == null ? null : AnswerMerge.parts(doc).get("resultMap#" + c.attr("resultMap") + "#null");
      if (to == null && c.attr("resultMap") != null || to != null && !columns(doc, to, out, seen) || !columns(doc, c, out, seen)) return false;
    }
    return true;
  }

  private void mapped(MapperDoc.Node map, MapperDoc.Node n, @Nullable PsiClass c, Set<String> out) {
    Set<String> props = c == null ? Set.of() : properties(c);
    for (MapperDoc.Node r : n.children) {
      if (r.name == null || r.name.equals("constructor") || r.name.equals("discriminator")) continue;
      String p = r.attr("property");
      if (c != null && p != null && !props.contains(p.replaceFirst("[.\\[].*", "").strip())) out.add(line(NO_RESULT, p, map, c.getName()));
      boolean many = r.name.equals("collection");
      if (!many && !r.name.equals("association")) continue;
      String type = many ? r.attr("ofType") : r.attr("javaType");
      PsiType of = type != null || c == null || p == null ? null : many ? item(type(c, p)) : type(c, p);
      mapped(map, r, type != null ? find(type) : of == null ? null : dto(of), out);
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
      // FROM 이 include 조각에 있으면 어디까지가 칼럼인지 모른다.
      if (end < 0) return out;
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
      int open = end + 4;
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
    type = type.strip().replace('$', '.');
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
    Set<String> known = properties.get(c);
    if (known != null) return known;
    Set<String> out = new HashSet<>(DtoFields.properties(c));
    // 부모도 같이 고쳤을 수 있다.
    for (PsiClass s : InheritanceUtil.getSuperClasses(c)) if (over(s) != s) out.addAll(DtoFields.properties(over(s)));
    for (PsiMethod m : c.getAllMethods()) if (m.getName().length() > 3 && m.getName().startsWith("set")) out.add(Character.toLowerCase(m.getName().charAt(3)) + m.getName().substring(4));
    properties.put(c, out);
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
