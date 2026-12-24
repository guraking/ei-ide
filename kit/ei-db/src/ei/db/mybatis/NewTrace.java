package ei.db.mybatis;

import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.impl.LoadTextUtil;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ProjectFileIndex;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiArrayType;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiClassType;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiImportStatement;
import com.intellij.psi.PsiJavaCodeReferenceElement;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiManager;
import com.intellij.psi.PsiMember;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.PsiReference;
import com.intellij.psi.PsiType;
import com.intellij.psi.PsiTypeParameter;
import com.intellij.psi.PsiWildcardType;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.search.searches.ReferencesSearch;
import com.intellij.psi.util.PropertyUtilBase;
import com.intellij.psi.util.PsiTreeUtil;
import ei.db.EiDbBundle;
import ei.db.front.FixRank;
import ei.db.front.FixSpot.Kind;
import ei.db.front.FrontFlow;
import ei.db.front.FrontSpots;
import ei.db.front.NameSwap;
import ei.db.gen.Merge;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 「새로 만들기」의 본보기: 화면 하나가 쓰는 화면 · 스크립트 · 컨트롤러 · 서비스 · 매퍼 · 쿼리 · DTO 파일들을 모으고, 이름을 바꾼 초안을 만든다.
 * 복사하지 않는 파일을 가리키는 이름은 그대로 두어 초안이 컴파일되게 한다.
 */
final class NewTrace {
  /** 만드는 차례. 뒤의 것이 앞의 것을 쓴다. */
  enum Layer { DTO, QUERY, MAPPER, SERVICE, CONTROLLER, SCRIPT, SCREEN }

  /**
   * 글에서 다른 파일을 가리키는 자리. owner 는 그 파일 경로(프로젝트 밖이면 빈 글, 「pkg:」 로 시작하면 통째로 import 한 패키지, 여러 파일 가운데 하나면 줄바꿈으로 이은 경로들).
   * fqn 은 import 없이 쓴 클래스의 전체 이름(아니면 null).
   */
  record Ref(int from, int to, String owner, @Nullable String fqn) {}

  /** 본보기 파일 하나. root 는 이름을 바꾸지 않는 앞쪽 폴더, relative 는 그 뒤. mine 이면 처음에 체크한다. packageName 은 자바 파일만. */
  record Source(VirtualFile file, String root, String relative, Layer layer, boolean last, String text, List<Ref> refs, @Nullable String packageName, boolean mine) {
    String path() { return file.getPath(); }
    boolean code() { return relative.endsWith(".java") || relative.endsWith(".xml"); }
  }

  /** 모은 것. name 은 짐작한 본보기 이름, elsewhere 는 본보기 화면을 적은 다른 파일들(라우터 · 메뉴). */
  record Sample(String start, String name, List<Source> sources, List<String> elsewhere, boolean cut) {}

  private static final int MAX_FILES = 60;
  private static final int MAX_ELSEWHERE = 5;
  /** 이름을 바꾸지 않는 폴더의 끝. */
  private static final List<String> ROOTS = List.of("/src/main/java/", "/src/main/resources/", "/webapp/", "/WebContent/", "/src/");
  private static final Pattern CLASS_NAME = Pattern.compile("\\b[a-z]\\w*(?:\\.\\w+)*\\.[A-Z]\\w*|(?<=(?:type|Type)=\")[\\w$]+(?=\")");
  private static final Pattern SCREENS = Pattern.compile("(?i)\\.(?:vue|jsx|tsx|html?|jspf?)$");
  private static final String PACKAGE = "pkg:";

  private final Project project;
  private final FixFind find;
  private final Map<String, Set<Kind>> kinds = new LinkedHashMap<>();
  private FrontSource source;
  private FrontFlow flow;

  NewTrace(Project project, FixFind find) {
    this.project = project;
    this.find = find;
  }

  /** screen 을 본보기로 모은다. name 이 비면 파일 이름들에서 짐작한다. 화면 파일이 아니면 null. */
  @Nullable Sample of(ProgressIndicator indicator, VirtualFile screen, String name) {
    FixFind.Traced t = find.trace(indicator, screen, FixFind.WHOLE, false);
    if (t == null) return null;
    source = FrontSource.read(project);
    flow = source.flow();
    kinds.computeIfAbsent(screen.getPath(), k -> EnumSet.noneOf(Kind.class)).add(Kind.SCREEN);
    boolean cut = t.cut();
    for (FixTrace.Place p : t.screens()) add(p);
    for (FixFind.Link l : t.links()) {
      if (l.api() == null || l.many() > 1) continue;
      for (FixTrace.Place p : t.screensOf().getOrDefault(l, List.of())) add(p);
      indicator.setText(EiDbBundle.message("codeflow.fix.step.server", l.api().label()));
      FixTrace.Result r = find.server(t, l.api());
      cut |= r.cut();
      for (FixTrace.Place p : r.places()) add(p);
    }
    List<String> names = new ArrayList<>();
    for (String p : kinds.keySet()) names.add(p.substring(p.lastIndexOf('/') + 1));
    String stem = name.isBlank() ? NameSwap.guess(names) : name;
    if (stem.isEmpty()) return new Sample(screen.getName(), "", List.of(), List.of(), cut);

    indicator.setText(EiDbBundle.message("codeflow.new.step.files"));
    NameSwap probe = new NameSwap(stem, stem + PROBE, "", "");
    Map<String, Source> out = new LinkedHashMap<>();
    Set<String> seen = new LinkedHashSet<>(kinds.keySet());
    ArrayDeque<String> todo = new ArrayDeque<>(seen);
    while (!todo.isEmpty()) {
      ProgressManager.checkCanceled();
      String path = todo.poll();
      Source s = read(path, probe, screen);
      if (s == null) continue;
      if (out.size() >= MAX_FILES) {
        cut = true;
        break;
      }
      out.put(path, s);
      for (Ref r : s.refs()) {
        if (!r.owner().isEmpty() && !r.owner().startsWith(PACKAGE) && !r.owner().contains(OR) && probe.in(r.owner().substring(r.owner().lastIndexOf('/') + 1)) && seen.add(r.owner())) todo.add(r.owner());
      }
    }
    List<Source> list = new ArrayList<>();
    for (Source s : out.values()) list.add(kept(s, out.keySet(), probe));
    list.sort(Comparator.comparing(Source::layer).thenComparing(Source::last).thenComparing(Source::path));
    return new Sample(screen.getName(), stem, list, elsewhere(screen, out.keySet()), cut);
  }

  /** 이름이 드는지 볼 때만 쓰는 새 이름의 꼬리. */
  private static final String PROBE = "Copy";

  private void add(FixTrace.Place p) {
    String path = p.key().replaceFirst("#.*$", "").replaceFirst(":\\d+$", "");
    kinds.computeIfAbsent(path, k -> EnumSet.noneOf(Kind.class)).add(p.spot().kind());
  }

  /** 파일 하나를 읽는다. 새 이름으로 바꿔도 경로가 그대로면(공통 파일) null. */
  private @Nullable Source read(String path, NameSwap probe, VirtualFile screen) {
    return CodeFlow.read(project, () -> {
      VirtualFile f = LocalFileSystem.getInstance().findFileByPath(path);
      if (f == null || f.isDirectory()) return null;
      String root = root(f);
      String relative = path.substring(root.length());
      if (probe.file(relative).equals(relative)) return null;
      Document doc = FileDocumentManager.getInstance().getCachedDocument(f);
      String text = (doc != null ? doc.getImmutableCharSequence() : LoadTextUtil.loadText(f)).toString();
      PsiFile psi = PsiManager.getInstance(project).findFile(f);
      List<Ref> refs = new ArrayList<>();
      String pkg = null;
      boolean isInterface = false;
      if (psi instanceof PsiJavaFile java) {
        pkg = java.getPackageName();
        javaRefs(java, refs);
        isInterface = java.getClasses().length > 0 && java.getClasses()[0].isInterface();
      }
      else if (relative.endsWith(".xml")) xmlRefs(f, text, refs);
      else for (FrontSpots.Ref r : FrontSpots.refs(flow, path)) refs.add(new Ref(r.from(), r.to(), r.owner(), null));
      Set<Kind> k = kinds.getOrDefault(path, Set.of());
      return new Source(f, root, relative, layer(relative, k, isInterface, java(psi)), f.equals(screen) || java(psi) && !isInterface, text, refs, pkg, true);
    });
  }

  private static boolean java(@Nullable PsiFile f) { return f instanceof PsiJavaFile; }

  private static Layer layer(String relative, Set<Kind> k, boolean isInterface, boolean java) {
    if (relative.endsWith(".xml")) return Layer.QUERY;
    if (!java) return SCREENS.matcher(relative).find() ? Layer.SCREEN : Layer.SCRIPT;
    if (k.contains(Kind.CONTROLLER)) return Layer.CONTROLLER;
    if (k.contains(Kind.MAPPER) || k.contains(Kind.REPOSITORY)) return Layer.MAPPER;
    return k.contains(Kind.SERVICE) || k.contains(Kind.METHOD) || k.contains(Kind.REMOTE) || k.isEmpty() && isInterface ? Layer.SERVICE : Layer.DTO;
  }

  /**
   * 처음에 체크할지 정한다. 이름에 본보기 이름이 든 것은 이 기능의 것이다. 이름이 그대로인 클래스와, 다른 기능도 쓰는 DTO · 열거형은 체크하지 않는다(새 파일이 본보기 것을 같이 쓴다).
   */
  private Source kept(Source s, Set<String> sample, NameSwap probe) {
    return CodeFlow.read(project, () -> {
      if (!s.file().isValid()) return s;
      boolean named = probe.in(s.file().getNameWithoutExtension());
      PsiClass c = s.packageName() == null ? null : first(s.file());
      boolean mine;
      // 클래스 이름이 그대로면 스프링 빈 · MyBatis 별칭이 본보기 것과 겹친다.
      if (c != null) mine = named && (!c.isEnum() && (kinds.containsKey(s.path()) || c.isInterface()) || !usedOutside(c, sample));
      else if (s.code()) mine = named || kinds.containsKey(s.path());
      else mine = kinds.containsKey(s.path()) && (named || s.layer() == Layer.SCREEN) || !usedOutside(s, sample);
      return new Source(s.file(), s.root(), s.relative(), s.layer(), s.last(), s.text(), s.refs(), s.packageName(), mine);
    });
  }

  private @Nullable PsiClass first(VirtualFile f) {
    return PsiManager.getInstance(project).findFile(f) instanceof PsiJavaFile j && j.getClasses().length > 0 ? j.getClasses()[0] : null;
  }

  private static boolean usedOutside(PsiClass c, Set<String> sample) {
    return !ReferencesSearch.search(c, GlobalSearchScope.projectScope(c.getProject())).forEach((PsiReference r) -> {
      ProgressManager.checkCanceled();
      PsiFile f = r.getElement().getContainingFile();
      return f == null || f.getVirtualFile() == null || sample.contains(f.getVirtualFile().getPath());
    });
  }

  private boolean usedOutside(Source s, Set<String> sample) {
    String word = s.file().getNameWithoutExtension();
    if (GENERIC_FILE.matcher(word).matches()) return false;
    for (String p : source.withWord(word)) if (!sample.contains(p)) return true;
    return false;
  }

  private static final Pattern GENERIC_FILE = Pattern.compile("(?i)index|main|list|detail|form|view|edit");

  /** 이름을 바꾸지 않는 앞쪽 폴더(빗금까지). 저장소 · 모듈 폴더 이름에 본보기 이름이 들어도 새 파일은 같은 모듈에 만든다. */
  private String root(VirtualFile f) {
    ProjectFileIndex index = ProjectFileIndex.getInstance(project);
    VirtualFile src = index.getSourceRootForFile(f);
    if (src != null && !src.equals(f)) return src.getPath() + "/";
    String path = f.getPath();
    for (String r : ROOTS) {
      int at = path.lastIndexOf(r);
      if (at >= 0) return path.substring(0, at + r.length());
    }
    VirtualFile content = index.getContentRootForFile(f);
    return (content == null || content.equals(f) ? f.getParent().getPath() : content.getPath()) + "/";
  }

  // ---------------------------------------------------------------- 다른 파일을 가리키는 자리

  private void javaRefs(PsiJavaFile file, List<Ref> out) {
    Set<String> imported = new LinkedHashSet<>();
    if (file.getImportList() != null) {
      for (PsiImportStatement i : file.getImportList().getImportStatements()) {
        PsiJavaCodeReferenceElement ref = i.getImportReference();
        if (ref == null || i.getQualifiedName() == null) continue;
        if (i.isOnDemand()) out.add(new Ref(ref.getTextRange().getStartOffset(), ref.getTextRange().getEndOffset(), PACKAGE + i.getQualifiedName(), null));
        else imported.add(i.getQualifiedName());
      }
    }
    for (PsiJavaCodeReferenceElement ref : PsiTreeUtil.findChildrenOfType(file, PsiJavaCodeReferenceElement.class)) {
      PsiElement target = ref.resolve();
      if (!(target instanceof PsiMember m) || target instanceof PsiTypeParameter) continue;
      PsiFile of = m.getContainingFile();
      if (of == null || of.equals(file)) continue;
      VirtualFile vf = of.getVirtualFile();
      boolean inside = vf != null && vf.isInLocalFileSystem() && ProjectFileIndex.getInstance(project).isInContent(vf);
      String owner = inside ? vf.getPath() : "";
      PsiElement name = ref.getReferenceNameElement();
      if (name == null) continue;
      // List<Order> 는 List 까지만이다.
      int from = (m instanceof PsiClass ? ref : name).getTextRange().getStartOffset();
      boolean bare = m instanceof PsiClass c && inside && !ref.isQualified() && c.getContainingClass() == null && !imported.contains(c.getQualifiedName());
      out.add(new Ref(from, name.getTextRange().getEndOffset(), owner, bare ? ((PsiClass)m).getQualifiedName() : null));
    }
  }

  private void xmlRefs(VirtualFile f, String text, List<Ref> out) {
    Matcher m = CLASS_NAME.matcher(text);
    while (m.find()) {
      PsiClass c = DtoFields.find(project, m.group(), f);
      VirtualFile vf = c == null || c.getContainingFile() == null ? null : c.getContainingFile().getVirtualFile();
      if (vf != null) out.add(new Ref(m.start(), m.end(), vf.isInLocalFileSystem() ? vf.getPath() : "", null));
    }
    fieldRefs(f, text, out);
  }

  private static final Pattern BIND = Pattern.compile("[#$]\\{\\s*([\\w.]+)");
  private static final Pattern TEST = Pattern.compile("\\b(?:test|collection|value|keyProperty)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')");
  private static final Pattern PROPERTY = Pattern.compile("\\bproperty\\s*=\\s*[\"']([\\w.]+)");
  private static final Pattern ALIAS = Pattern.compile("(?i)\\bAS\\s+\"?(\\w+)");
  private static final Pattern NAME = Pattern.compile("[A-Za-z_]\\w*");
  /** 한 자리가 여러 클래스의 필드일 수 있을 때 owner 의 경로들을 나누는 글자. 모두 복사하지 않을 때만 이름을 그대로 둔다. */
  private static final String OR = "\n";

  /** 문장(또는 sql 조각)이 받는 것과 돌려주는 것: 클래스마다 필드 이름 → 그 필드를 적은 파일, 그리고 매퍼 메서드의 파라미터 · foreach · bind 이름. */
  private record Scope(Map<PsiClass, Map<String, String>> in, Map<PsiClass, Map<String, String>> back, Set<String> locals) {
    Scope() { this(new LinkedHashMap<>(), new LinkedHashMap<>(), new LinkedHashSet<>()); }
  }

  /**
   * 문장이 받고 돌려주는 클래스의 필드를 적은 자리(#{item.orderNo} · test · resultMap property · 별칭). 복사하지 않는 DTO 의 필드 이름이 바뀌면 실행할 때 못 찾는다.
   */
  private void fieldRefs(VirtualFile f, String text, List<Ref> out) {
    MapperDoc doc = MapperDoc.parse(text);
    Map<MapperDoc.Node, Scope> fragments = new LinkedHashMap<>();
    for (MapperDoc.Node st : doc.statements) {
      PsiMethod m = LayerCode.mapperMethod(project, doc.namespace, st.attr("id"));
      Scope scope = new Scope();
      // resultMap 의 column 은 칼럼과 같이 바뀌므로 돌려주는 클래스를 보지 않는다.
      Map<PsiClass, Map<String, String>> back = st.attr("resultMap") == null ? scope.back() : new LinkedHashMap<>();
      holders(DtoFields.find(project, st.attr("parameterType"), f), scope.in());
      holders(DtoFields.find(project, st.attr("resultType"), f), back);
      if (m != null) {
        for (PsiParameter p : m.getParameterList().getParameters()) {
          scope.locals().add(StringUtil.notNullize(StatementParams.paramName(p), p.getName()));
          holders(p.getType(), scope.in());
        }
        holders(m.getReturnType(), back);
      }
      include(doc, st, scope, fragments, new LinkedHashSet<>());
      scope.locals().addAll(MapperParams.localNames(st));
      binds(text, st, scope, out);
      aliases(text, st, scope.back(), out);
    }
    fragments.forEach((sql, scope) -> {
      scope.locals().addAll(MapperParams.localNames(sql));
      binds(text, sql, scope, out);
      aliases(text, sql, scope.back(), out);
    });
    for (MapperDoc.Node mapper : doc.root.children) for (MapperDoc.Node map : mapper.children) {
      if (!"resultMap".equals(map.name)) continue;
      Scope of = new Scope();
      holders(DtoFields.find(project, map.attr("type"), f), of.in());
      names(PROPERTY, text, map, of, out);
    }
  }

  private static void binds(String text, MapperDoc.Node at, Scope scope, List<Ref> out) {
    names(BIND, text, at, scope, out);
    names(TEST, text, at, scope, out);
  }

  /** at 이 끌어 쓰는 sql 조각마다 끌어 쓰는 문장들이 받는 것을 모은다. 문장의 foreach 이름은 조각과 상관없어 넘기지 않는다. */
  private static void include(MapperDoc doc, MapperDoc.Node at, Scope scope, Map<MapperDoc.Node, Scope> fragments, Set<MapperDoc.Node> seen) {
    for (MapperDoc.Node n : at.children) {
      if (n.name == null) continue;
      include(doc, n, scope, fragments, seen);
      MapperDoc.Node sql = "include".equals(n.name) && n.attr("refid") != null ? doc.fragment(n.attr("refid")) : null;
      if (sql == null || !seen.add(sql)) continue;
      Scope to = fragments.computeIfAbsent(sql, k -> new Scope());
      to.in().putAll(scope.in());
      to.back().putAll(scope.back());
      to.locals().addAll(scope.locals());
      include(doc, sql, scope, fragments, seen);
    }
  }

  /** what 이 찾은 글 안의 이름들 가운데 받는 클래스의 필드. 파라미터 · foreach · bind 이름은 매퍼와 같이 바뀐다. */
  private static void names(Pattern what, String text, MapperDoc.Node at, Scope scope, List<Ref> out) {
    Matcher m = what.matcher(text).region(at.start, at.end);
    while (m.find()) {
      int g = m.group(1) != null ? 1 : 2;
      Matcher n = NAME.matcher(m.group(g));
      while (n.find()) {
        boolean first = n.start() == 0 || m.group(g).charAt(n.start() - 1) != '.';
        String owner = first && scope.locals().contains(n.group()) ? "" : owner(scope.in(), n.group());
        if (!owner.isEmpty()) out.add(new Ref(m.start(g) + n.start(), m.start(g) + n.end(), owner, null));
      }
    }
  }

  /** 돌려주는 클래스의 필드에 맞춘 별칭과, 그 문장에서 별칭을 다시 적은 자리(바깥 SELECT · ORDER BY). */
  private static void aliases(String text, MapperDoc.Node st, Map<PsiClass, Map<String, String>> back, List<Ref> out) {
    Map<String, String> found = new LinkedHashMap<>();
    Matcher m = ALIAS.matcher(text).region(st.start, st.end);
    while (m.find()) {
      String owner = owner(back, m.group(1));
      if (!owner.isEmpty()) found.put(m.group(1), owner);
    }
    found.forEach((alias, owner) -> {
      // 태그 안(test)과 #{} 는 받는 이름이고, 테이블을 앞에 적은 것(A.ORDER_NO)은 칼럼이라 별칭이 아니다. 안쪽 SELECT 를 앞에 적은 것은 별칭이다.
      Matcher all = Pattern.compile("</?[A-Za-z][^>]*>|[#$]\\{[^}]*}|(?:\\b(\\w+)\\.)?\\b(" + Pattern.quote(alias) + ")\\b").matcher(text).region(st.start, st.end);
      while (all.find()) {
        if (all.group(2) != null && (all.group(1) == null || inner(text.substring(st.start, st.end), all.group(1)))) out.add(new Ref(all.start(2), all.end(2), owner, null));
      }
    });
  }

  /** name 이 안쪽 SELECT 의 이름인가: (SELECT …) T · WITH T AS (. */
  private static boolean inner(String sql, String name) {
    return Pattern.compile("(?i)\\)\\s*(?:AS\\s+)?" + name + "\\b|\\b" + name + "\\s+AS\\s*\\(").matcher(sql).find();
  }

  private static String owner(Map<PsiClass, Map<String, String>> holders, String name) {
    Set<String> out = new LinkedHashSet<>();
    for (Map<String, String> fields : holders.values()) {
      String path = fields.get(FixRank.key(name));
      if (path != null) out.add(path);
    }
    return String.join(OR, out);
  }

  /** 형식에 든 프로젝트 클래스들과 그 필드의 클래스들(주문 → 주문 상품). */
  private void holders(@Nullable PsiType type, Map<PsiClass, Map<String, String>> out) {
    if (type instanceof PsiArrayType a) holders(a.getComponentType(), out);
    if (type instanceof PsiWildcardType w) holders(w.getBound(), out);
    if (!(type instanceof PsiClassType t)) return;
    holders(t.resolve(), out);
    for (PsiType p : t.getParameters()) holders(p, out);
  }

  private void holders(@Nullable PsiClass c, Map<PsiClass, Map<String, String>> out) {
    if (c == null || c instanceof PsiTypeParameter || c.isEnum() || DtoFields.isMap(c) || out.containsKey(c) || !project(c)) return;
    Map<String, String> fields = new LinkedHashMap<>();
    out.put(c, fields);
    for (PsiMethod m : c.getAllMethods()) if (PropertyUtilBase.isSimplePropertyGetter(m)) put(fields, PropertyUtilBase.getPropertyNameByGetter(m), m);
    for (PsiField f : c.getAllFields()) {
      if (f.hasModifierProperty("static")) continue;
      put(fields, f.getName(), f);
      holders(f.getType(), out);
    }
  }

  /** 상위 클래스에서 물려받은 필드는 상위 클래스 파일의 것이다. */
  private static void put(Map<String, String> fields, String name, PsiMember at) {
    VirtualFile vf = at.getContainingFile() == null ? null : at.getContainingFile().getVirtualFile();
    if (vf != null) fields.put(FixRank.key(name), vf.getPath());
  }

  private boolean project(PsiClass c) {
    VirtualFile vf = c.getContainingFile() == null ? null : c.getContainingFile().getVirtualFile();
    return vf != null && ProjectFileIndex.getInstance(project).isInContent(vf);
  }

  /** 본보기 화면을 적은 다른 화면 파일(라우터 · 메뉴)들. 새 화면도 여기에 등록해야 열린다. */
  private List<String> elsewhere(VirtualFile screen, Collection<String> sample) {
    String base = screen.getNameWithoutExtension();
    VirtualFile dir = screen.getParent();
    boolean generic = GENERIC_FILE.matcher(base).matches() && dir != null;
    Pattern at = Pattern.compile("/" + Pattern.quote(generic ? dir.getName() + (base.equalsIgnoreCase("index") ? "" : "/" + base) : base) + "(?=['\"`./])");
    List<String> out = new ArrayList<>();
    for (String p : source.withWord(generic ? dir.getName() : base)) {
      ProgressManager.checkCanceled();
      if (out.size() < MAX_ELSEWHERE && !sample.contains(p) && at.matcher(String.valueOf(source.text(p))).find()) out.add(p);
    }
    return out;
  }

  // ---------------------------------------------------------------- 초안

  static String target(Source s, NameSwap swap) { return s.root() + swap.file(s.relative()); }

  /** 이름을 바꾼 초안. copied 는 새로 만드는(또는 이미 만든) 본보기 파일들이다. 그 밖의 것을 가리키는 이름은 그대로 둔다. */
  static String draft(Source s, NameSwap swap, Collection<Source> copied) {
    Set<String> now = new LinkedHashSet<>();
    for (Source c : copied) {
      now.add(c.path());
      if (c.packageName() != null) now.add(PACKAGE + c.packageName());
    }
    boolean moved = !dir(s.relative()).equals(dir(swap.file(s.relative())));
    Set<String> wild = new LinkedHashSet<>();
    for (Ref r : s.refs()) if (r.owner().startsWith(PACKAGE) && now.contains(r.owner())) wild.add(r.owner().substring(PACKAGE.length()));
    List<NameSwap.Keep> keep = new ArrayList<>();
    Set<String> imports = new LinkedHashSet<>();
    for (Ref r : s.refs()) {
      if (!Collections.disjoint(now, List.of(r.owner().split(OR)))) continue;
      keep.add(new NameSwap.Keep(r.from(), r.to()));
      // 파일이 옮겨지면 같은 패키지에 있던 것이, import 한 패키지 이름이 바뀌면 거기 남은 것이 안 보인다.
      if (r.fqn() != null && (moved || wild.contains(StringUtil.getPackageName(r.fqn())))) imports.add(r.fqn());
    }
    String out = swap.apply(s.text(), s.code(), keep);
    return s.packageName() == null || imports.isEmpty() ? out : Merge.addImports(out, new ArrayList<>(imports));
  }

  private static String dir(String path) { return path.substring(0, path.lastIndexOf('/') + 1); }
}
