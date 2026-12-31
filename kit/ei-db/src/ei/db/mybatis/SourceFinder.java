package ei.db.mybatis;

import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ProjectFileIndex;
import com.intellij.openapi.roots.ProjectRootManager;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.search.FilenameIndex;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.search.PsiShortNamesCache;
import com.intellij.util.text.EditDistance;
import ei.db.ai.AiCuts;
import ei.db.ai.AiLines;
import ei.db.ai.AiRules;
import ei.db.ai.AiSource;
import ei.db.ai.ide.AiSourceService;
import ei.db.ai.ide.RealMethods;
import ei.db.front.FrontFlow;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * AI 가 이름으로 달라고 한 소스를 열린 프로젝트의 인덱스에서 찾는다: 파일 · 클래스 · 메서드 · 매퍼 쿼리 · 라이브러리 클래스.
 * 같은 이름이 여럿이면 지금 고치는 파일들(near)과 이어진 것을 고르고, 못 고르면 후보를, 없으면 비슷한 실제 이름을 알려 준다.
 * 모두 읽기 동작 안에서, 화면 스레드가 아닌 곳에서 부른다.
 */
public final class SourceFinder {
  /** 클래스 하나의 메서드 목록 글 길이(글자). */
  private static final int ONE = 12_000;
  private static final int SIMILAR = 5;
  private static final int CANDIDATES = 8;
  /** 이름이 이보다 많은 곳에 있으면 후보로 볼 만한 이름이 아니다. */
  private static final int MANY = 50;
  /** 같은 이름의 메서드 · 함수가 이만큼까지면 되묻지 않고 모두 보낸다. */
  private static final int FEW = 3;
  private static final List<String> FRONT = List.of("vue", "ts", "js", "tsx", "jsx", "mjs", "cjs");
  private static final Pattern FILE_NAME = Pattern.compile(".*\\.(?:java|kt|xml|vue|[mc]?js|jsx|tsx?|sql|jspf?|html?|css|scss|properties|ya?ml|json|gradle|kts|md|txt|pks|pkb|prc|fnc)", Pattern.CASE_INSENSITIVE);

  /** 찾은 소스 하나. file 은 프로젝트 파일이 아니면(라이브러리) null, name 은 AI 가 달라고 한 이름, text 는 파일 전체, asked 는 물어본 메서드 · 쿼리(소문자, 파일을 물었으면 빈 것), lines 는 물어본 줄(전체면 null). */
  public record Source(String name, String label, @Nullable VirtualFile file, String text, Set<String> asked, @Nullable AiLines.Range lines) {
    public Source(String name, String label, @Nullable VirtualFile file, String text, Set<String> asked) { this(name, label, file, text, asked, null); }
    /** 물어본 메서드를 더한 것. 이름은 소문자로 견준다. */
    Source with(Set<String> more) {
      Set<String> all = new LinkedHashSet<>(asked);
      for (String m : more) all.add(m.toLowerCase(Locale.ROOT));
      return new Source(name, label, file, text, all, lines);
    }
  }

  /** 찾은 것들과, 못 찾았거나 여럿인 이름을 AI 에게 알리는 글. */
  public record Found(List<Source> sources, List<String> notes, List<String> missing) {}

  private final Project project;
  private final GlobalSearchScope scope;
  private final Map<VirtualFile, String> working;
  private static final Pattern MEMBER = Pattern.compile("(?<![\\w$.])([A-Z][A-Za-z0-9_]*[a-z][A-Za-z0-9_]*)[.#]([a-z][A-Za-z0-9_]*)(?![\\w$])");
  private final List<VirtualFile> near;
  /** 규칙 파일의 「먼저 볼 곳」. */
  private final List<String> first;

  /** working: 이번에 고친(아직 저장하지 않은) 글들, near: 지금 고치거나 보고 있는 파일들. */
  public SourceFinder(Project project, Map<VirtualFile, String> working, Collection<VirtualFile> near) {
    this.project = project;
    this.working = working;
    this.near = List.copyOf(new LinkedHashSet<>(near));
    scope = GlobalSearchScope.projectScope(project);
    String base = project.getBasePath();
    first = AiRules.first(AiRules.load(base == null ? null : Path.of(base)).text());
  }

  /** names 를 찾는다. removed 는 사용자가 보내지 않기로 한 경로들. */
  public Found find(Collection<String> names, Set<String> removed) {
    List<Source> sources = new ArrayList<>();
    List<String> notes = new ArrayList<>();
    List<String> missing = new ArrayList<>();
    if (DumbService.isDumb(project)) {
      notes.add("프로젝트를 인덱싱하는 중이라 소스를 찾지 못했다. 지금 있는 것으로 답한다.");
      return new Found(sources, notes, List.of());
    }
    for (String given : names) {
      AiLines.Want want = AiLines.want(given);
      String name = want.name();
      int before = sources.size() + notes.size();
      List<Source> found = new ArrayList<>();
      one(name, found, notes);
      // 줄 범위는 이름을 부른 파일의 것이다. 짝 매퍼에는 맞지 않는다.
      if (want.lines() != null && !found.isEmpty()) {
        Source s = found.get(0);
        found = List.of(new Source(name, s.label(), s.file(), s.text(), s.asked(), want.lines()));
      }
      sources.addAll(found);
      if (sources.size() + notes.size() == before) missing.add(name);
    }
    sources.removeIf(s -> {
      if (s.file() == null || !removed.contains(path(project, s.file()))) return false;
      notes.add(s.name() + ": 사용자가 보내지 않기로 한 소스다. 없이 답한다.");
      return true;
    });
    return new Found(sources, notes, missing);
  }

  /** 못 찾은 이름을 AI 에게 알리는 글: 비슷한 실제 이름도 같이. */
  public String missing(String name) {
    List<String> similar = similar(name);
    return name + ": 프로젝트에 없다." + (similar.isEmpty() ? "" : " 비슷한 실제 이름: " + String.join(", ", similar));
  }

  /** 수정 내용에 「클래스.이름」 으로 적었는데 그 클래스에 없는 것들. targets 는 이번에 고치는 파일이라 새로 생길 수 있는 클래스들. */
  public List<String> strangers(String task, Set<String> targets) {
    List<String> out = new ArrayList<>();
    if (DumbService.isDumb(project)) return out;
    Matcher m = MEMBER.matcher(task);
    while (m.find()) {
      String member = m.group(2);
      if (targets.contains(m.group(1)) || out.contains(m.group()) || FILE_NAME.matcher(m.group()).matches()) continue;
      List<PsiClass> owners = classes(m.group(1), "");
      boolean has = owners.isEmpty();
      for (PsiClass c : owners) {
        has |= RealMethods.has(c, member);
        if (c.getQualifiedName() != null) for (MapperIndex.Entry e : MapperIndex.find(project, c.getQualifiedName())) has |= e.ids().containsKey(member);
      }
      if (!has) out.add(m.group());
    }
    return out;
  }

  /** strangers 가 준 이름을 AI 에게 알리는 글: 그 클래스의 실제 메서드도 같이. */
  public String lacks(String name) {
    String owner = name.split("[.#]")[0];
    return name + ": " + owner + " 에 없는 이름이다. 있는 것으로 바꾼다.\n" + RealMethods.describe(project, null, owner, Set.of(), ONE).strip();
  }

  private void one(String name, List<Source> out, List<String> notes) {
    // 「폴더/매퍼.xml#쿼리id」 · 「매퍼.xml.쿼리id」 처럼 파일 이름 뒤에 메서드 · 쿼리를 붙인 이름은 「매퍼.쿼리id」 로 읽는다.
    if (!FILE_NAME.matcher(name).matches()) name = name.replaceFirst("^(?:.*/)?([^/]+?)\\.(?:xml|java|vue|[mc]?js|jsx|tsx?)[.#]([A-Za-z_$][\\w$]*)$", "$1.$2");
    if (FILE_NAME.matcher(name).matches() || name.contains("/")) {
      List<VirtualFile> files = files(name);
      // 매퍼 인터페이스 파일을 달라고 했으면 짝 XML 도 보낸다.
      if (name.endsWith(".java")) {
        List<PsiClass> in = classes(name.substring(name.lastIndexOf('/') + 1, name.length() - ".java".length()), "");
        in.removeIf(c -> !files.contains(file(c)));
        if (!in.isEmpty()) {
          classes(name, in, "", out, notes);
          return;
        }
      }
      pick(name, files, out, notes, Set.of());
      return;
    }
    String[] parts = name.split("\\.+");
    String last = parts[parts.length - 1];
    List<PsiClass> classes = classes(last, name);
    if (!classes.isEmpty()) {
      classes(name, classes, "", out, notes);
      return;
    }
    if (parts.length > 1) {
      String owner = parts[parts.length - 2];
      List<PsiClass> owners = classes(owner, name.substring(0, name.lastIndexOf('.')));
      if (owners.isEmpty() && !owner.isEmpty() && Character.isLowerCase(owner.charAt(0))) owners = classes(Character.toUpperCase(owner.charAt(0)) + owner.substring(1), "");
      if (!owners.isEmpty()) {
        classes(name, owners, last, out, notes);
        return;
      }
      List<VirtualFile> xml = new ArrayList<>();
      for (MapperIndex.Entry e : MapperIndex.all(project)) {
        String space = String.valueOf(e.namespace());
        if ((space.equals(owner) || space.endsWith("." + owner) || e.file().getNameWithoutExtension().equals(owner)) && e.ids().containsKey(last)) xml.add(e.file());
      }
      if (xml.isEmpty()) for (String ext : FRONT) xml.addAll(FilenameIndex.getVirtualFilesByName(owner + "." + ext, scope));
      if (!xml.isEmpty()) {
        pick(name, MapperFiles.originals(project, xml), out, notes, Set.of(last.toLowerCase(Locale.ROOT)));
        return;
      }
    }
    else {
      List<VirtualFile> front = new ArrayList<>();
      for (String ext : FRONT) front.addAll(FilenameIndex.getVirtualFilesByName(last + "." + ext, scope));
      front.addAll(FilenameIndex.getVirtualFilesByName(last + ".xml", scope));
      if (!front.isEmpty()) {
        pick(name, MapperFiles.originals(project, front), out, notes, Set.of());
        return;
      }
      Set<VirtualFile> in = new LinkedHashSet<>();
      for (PsiMethod m : PsiShortNamesCache.getInstance(project).getMethodsByNameIfNotMoreThan(last, scope, MANY)) if (file(m) != null) in.add(file(m));
      for (MapperIndex.Entry e : MapperIndex.all(project)) if (e.ids().containsKey(last)) in.add(e.file());
      in = new LinkedHashSet<>(MapperFiles.originals(project, in));
      in.addAll(scripts(last));
      if (in.size() <= FEW) {
        for (VirtualFile f : in) add(out, name, f, Set.of(last.toLowerCase(Locale.ROOT)));
        if (!in.isEmpty()) return;
      }
      if (!in.isEmpty() && in.size() <= MANY) {
        pick(name, List.copyOf(in), out, notes, Set.of(last.toLowerCase(Locale.ROOT)));
        return;
      }
    }
    // 라이브러리(jar)에만 있는 클래스는 메서드 목록을 보낸다.
    String type = Character.isUpperCase(last.charAt(0)) || parts.length == 1 ? last : parts[parts.length - 2];
    String real = Character.isUpperCase(type.charAt(0)) ? RealMethods.describe(project, null, type, Set.of(), RealMethods.LIMIT) : "";
    if (!real.isEmpty()) out.add(new Source(name, type, null, real, Set.of()));
  }

  /** name 을 함수 · 값으로 정의한 화면 쪽 파일들. */
  private List<VirtualFile> scripts(String name) {
    List<VirtualFile> out = new ArrayList<>();
    for (Path p : AiSourceService.get(project).source().with(name, FRONT, MANY)) {
      VirtualFile f = LocalFileSystem.getInstance().findFileByNioFile(p);
      if (f != null && inProject(f) && FrontFlow.defines(text(f), name)) out.add(f);
    }
    return out;
  }

  private static @Nullable VirtualFile file(com.intellij.psi.PsiElement e) { return e.getContainingFile() == null ? null : e.getContainingFile().getVirtualFile(); }

  /** 이름이 같은 프로젝트의 클래스. qualified 가 패키지까지 적은 이름이면 그것만. */
  private List<PsiClass> classes(String simple, String qualified) {
    List<PsiClass> out = new ArrayList<>();
    if (simple.isEmpty()) return out;
    for (PsiClass c : PsiShortNamesCache.getInstance(project).getClassesByName(simple, scope)) if (file(c) != null) out.add(c);
    List<PsiClass> exact = new ArrayList<>();
    for (PsiClass c : out) if (qualified.contains(".") && qualified.equals(c.getQualifiedName())) exact.add(c);
    return exact.isEmpty() ? out : exact;
  }

  /** member 가 있으면 그 메서드 · 쿼리를. 매퍼 인터페이스면 짝 XML 도 보낸다. */
  private void classes(String name, List<PsiClass> classes, String member, List<Source> out, List<String> notes) {
    List<PsiClass> has = new ArrayList<>();
    if (!member.isEmpty()) for (PsiClass c : classes) if (c.findMethodsByName(member, true).length > 0 || c.findFieldByName(member, true) != null) has.add(c);
    List<PsiClass> use = has.isEmpty() ? classes : has;
    Map<VirtualFile, PsiClass> byFile = new LinkedHashMap<>();
    for (PsiClass c : use) byFile.putIfAbsent(file(c), c);
    VirtualFile f = choose(name, List.copyOf(byFile.keySet()), notes);
    if (f == null) return;
    Set<String> asked = member.isEmpty() ? Set.of() : Set.of(member.toLowerCase(Locale.ROOT));
    add(out, name, f, asked);
    PsiClass c = byFile.get(f);
    boolean query = false;
    if (c.isInterface() && c.getQualifiedName() != null) {
      List<VirtualFile> xml = MapperFiles.xmlFor(project, c.getQualifiedName());
      for (MapperIndex.Entry e : MapperIndex.find(project, c.getQualifiedName())) {
        if (!xml.contains(e.file())) continue;
        add(out, name, e.file(), asked);
        query |= e.ids().containsKey(member);
      }
    }
    if (!member.isEmpty() && has.isEmpty() && !query) notes.add(name + ": " + c.getName() + " 에 " + member + " 은(는) 없다. 보낸 소스에 있는 것을 쓴다.");
  }

  private void pick(String name, List<VirtualFile> files, List<Source> out, List<String> notes, Set<String> asked) {
    if (files.isEmpty()) return;
    VirtualFile f = choose(name, files, notes);
    if (f != null) add(out, name, f, asked);
  }

  private void add(List<Source> out, String name, VirtualFile f, Set<String> asked) {
    for (Source s : out) if (f.equals(s.file()) && s.name().equals(name)) return;
    String text = text(f);
    if (!text.isEmpty()) out.add(new Source(name, path(project, f), f, text, asked));
  }

  private String text(VirtualFile f) { return working.containsKey(f) ? working.get(f) : MapperFiles.text(f); }

  /** 하나면 그것, 여럿이면 지금 고치는 파일이거나 그 파일들이 쓰는 것 하나. 못 고르면 후보를 notes 에 적고 null. */
  private @Nullable VirtualFile choose(String name, List<VirtualFile> files, List<String> notes) {
    if (files.size() == 1) return files.get(0);
    List<VirtualFile> own = new ArrayList<>(files);
    own.retainAll(near);
    if (own.size() == 1) return own.get(0);
    List<VirtualFile> linked = new ArrayList<>();
    for (VirtualFile f : files) if (linked(f)) linked.add(f);
    if (linked.size() == 1) return linked.get(0);
    List<String> same = new ArrayList<>();
    for (VirtualFile f : linked.isEmpty() ? files : linked) same.add(path(project, f));
    List<String> paths = new ArrayList<>(AiCuts.first(same, CANDIDATES, "「" + name + "」 과 이름이 같은 파일"));
    List<VirtualFile> home = home(linked.isEmpty() ? files : linked);
    if (home.size() == 1) {
      paths.remove(path(project, home.get(0)));
      notes.add(name + ": 같은 이름이 여럿이라 지금 고치는 파일과 가장 가까운 " + path(project, home.get(0)) + " 을(를) 보냈다. 다른 것이 맞으면 경로까지 적어 달라고 한다. " + String.join(", ", paths));
      return home.get(0);
    }
    notes.add(name + ": 같은 이름이 " + files.size() + "개다. 필요한 것을 경로까지 적어 다시 달라고 한다. " + String.join(", ", paths));
    return null;
  }

  /** 고치는 파일들과 같은 모듈, 없으면 규칙 파일의 「먼저 볼 곳」, 없으면 같은 저장소(프로젝트 바로 아래 폴더)에 있는 것. */
  private List<VirtualFile> home(List<VirtualFile> files) {
    ProjectFileIndex index = ProjectFileIndex.getInstance(project);
    List<VirtualFile> module = new ArrayList<>();
    List<VirtualFile> repo = new ArrayList<>();
    List<VirtualFile> told = new ArrayList<>();
    for (VirtualFile f : files) {
      boolean sameModule = false;
      boolean sameRepo = false;
      for (VirtualFile n : near) {
        sameModule |= index.getModuleForFile(n) != null && index.getModuleForFile(n) == index.getModuleForFile(f);
        sameRepo |= repo(n).equals(repo(f));
      }
      if (sameModule) module.add(f);
      if (sameRepo) repo.add(f);
      if (AiRules.under(f.getPath(), first)) told.add(f);
    }
    return !module.isEmpty() ? module : !told.isEmpty() ? told : repo;
  }

  private String repo(VirtualFile f) {
    String path = path(project, f);
    int slash = path.indexOf('/');
    return slash <= 0 ? "" : path.substring(0, slash);
  }

  /** 지금 고치는 파일이 f 를 쓰거나(import · 같은 패키지 · 경로), f 가 그 파일을 쓴다. */
  private boolean linked(VirtualFile f) {
    for (VirtualFile n : near) if (uses(n, f) || uses(f, n)) return true;
    return false;
  }

  /** 같이 고치는 파일들이 f 가 아니라 이름이 같은 다른 자바 파일을 쓰면 그 파일. 아니면 null. */
  public @Nullable VirtualFile instead(VirtualFile f) {
    if (!"java".equals(f.getExtension()) || DumbService.isDumb(project)) return null;
    VirtualFile other = null;
    for (VirtualFile n : near) {
      if (n.getName().equals(f.getName())) continue;
      if (uses(n, f)) return null;
      for (VirtualFile g : FilenameIndex.getVirtualFilesByName(f.getName(), true, scope)) if (!g.equals(f) && uses(n, g)) other = g;
    }
    return other;
  }

  private boolean uses(VirtualFile from, VirtualFile to) {
    String text = text(from);
    String base = to.getNameWithoutExtension();
    if (!Pattern.compile("(?<![\\w$])" + Pattern.quote(base) + "(?![\\w$])").matcher(text).find()) return false;
    String pack = ProjectFileIndex.getInstance(project).getPackageNameByDirectory(to.getParent());
    if ("java".equals(to.getExtension()) && pack != null) return text.contains(pack + "." + base) || text.contains("import " + pack + ".*") || to.getParent().equals(from.getParent());
    if ("xml".equals(to.getExtension())) return text.contains("." + base);
    // 화면 파일은 import 경로의 끝 두 칸까지 맞는 것.
    return text.contains(to.getParent().getName() + "/" + base) || text.contains("./" + base) && to.getParent().equals(from.getParent());
  }

  // ---------------------------------------------------------------- 계획의 파일

  /** 계획에 적힌 경로의 실제 파일들. 경로 끝이 맞는 것이 있으면 그것만, 없으면 이름이 같은 것. */
  public List<VirtualFile> files(String path) {
    String p = path.replace('\\', '/').replaceFirst("^/+", "");
    if (path.startsWith("/") || path.contains(":/")) {
      VirtualFile f = LocalFileSystem.getInstance().findFileByPath(path);
      if (f != null && !f.isDirectory() && inProject(f)) return List.of(f);
    }
    String base = project.getBasePath();
    if (base != null && p.contains("/")) {
      VirtualFile f = LocalFileSystem.getInstance().findFileByPath(base + "/" + p);
      if (f != null && !f.isDirectory() && inProject(f)) return List.of(f);
    }
    if (DumbService.isDumb(project)) return List.of();
    String name = p.substring(p.lastIndexOf('/') + 1);
    List<VirtualFile> all = new ArrayList<>();
    if (name.isEmpty()) return all;
    if (name.contains(".")) all.addAll(FilenameIndex.getVirtualFilesByName(name, false, scope));
    else {
      for (PsiClass c : classes(name, "")) all.add(file(c));
      for (String ext : FRONT) all.addAll(FilenameIndex.getVirtualFilesByName(name + "." + ext, scope));
    }
    all.removeIf(f -> f.isDirectory() || !f.isInLocalFileSystem());
    // 경로를 조금 틀리게 적어도 끝에서부터 가장 길게 맞는 것을 고른다.
    int best = 0;
    List<VirtualFile> out = new ArrayList<>();
    for (VirtualFile f : new LinkedHashSet<>(all)) {
      int same = tail(f.getPath(), p);
      if (same < best) continue;
      if (same > best) out.clear();
      best = same;
      out.add(f);
    }
    if (out.size() > 1) {
      List<VirtualFile> linked = new ArrayList<>();
      for (VirtualFile f : out) if (near.contains(f) || linked(f)) linked.add(f);
      if (linked.size() == 1) return linked;
      List<VirtualFile> home = home(linked.isEmpty() ? out : linked);
      if (home.size() == 1) return home;
    }
    return out;
  }

  private boolean inProject(VirtualFile f) { return ProjectFileIndex.getInstance(project).isInContent(f); }

  /** 뒤에서부터 같은 칸 수. */
  private static int tail(String a, String b) {
    String[] x = a.split("/");
    String[] y = b.split("/");
    int n = 0;
    while (n < x.length && n < y.length && x[x.length - 1 - n].equalsIgnoreCase(y[y.length - 1 - n])) n++;
    return n;
  }

  /** 이름이 비슷한 실제 파일 · 클래스들. */
  public List<String> similar(String name) {
    String want = name.substring(name.lastIndexOf('/') + 1);
    boolean file = FILE_NAME.matcher(want).matches();
    if (!file) {
      String[] parts = want.split("\\.+");
      want = parts.length > 1 && Character.isLowerCase(parts[parts.length - 1].charAt(0)) ? parts[parts.length - 2] : parts[parts.length - 1];
    }
    if (DumbService.isDumb(project) || want.isEmpty()) return List.of();
    String low = want.toLowerCase(Locale.ROOT);
    int limit = Math.max(2, low.length() / 3);
    Map<String, Integer> found = new LinkedHashMap<>();
    if (file) FilenameIndex.processAllFileNames(n -> score(n, low, limit, found), scope, null);
    else for (String n : PsiShortNamesCache.getInstance(project).getAllClassNames()) score(n, low, limit, found);
    List<String> order = new ArrayList<>(found.keySet());
    order.sort(Comparator.comparingInt(found::get));
    List<String> out = new ArrayList<>();
    for (String n : order) {
      if (out.size() == SIMILAR) break;
      if (!file) {
        if (!classes(n, "").isEmpty()) out.add(n);
        continue;
      }
      for (VirtualFile f : FilenameIndex.getVirtualFilesByName(n, scope)) if (out.size() < SIMILAR) out.add(path(project, f));
    }
    return out;
  }

  private static boolean score(String name, String want, int limit, Map<String, Integer> found) {
    String n = name.toLowerCase(Locale.ROOT);
    if (n.equals(want) || Math.abs(n.length() - want.length()) > limit && !n.contains(want)) return true;
    int d = n.contains(want) ? 1 : EditDistance.optimalAlignment(n, want, false);
    if (d <= limit) found.putIfAbsent(name, d);
    return true;
  }

  // ---------------------------------------------------------------- 새 파일

  /** 새 파일의 절대 경로. 적은 폴더가 실제 폴더와 가장 깊게 맞는 자리(같으면 프로젝트 폴더)에, 폴더를 안 적었으면 이름 끝이 같은 파일(…Dto.java)이 있는 폴더에 둔다. 자리를 못 정하면 null. */
  public @Nullable String newPath(String path) {
    String p = path.replace('\\', '/');
    String base = project.getBasePath();
    if (p.matches("[A-Za-z]:/.*") || p.startsWith("/")) return p.contains("/../") || !inside(p) ? null : p;
    if (List.of(p.split("/")).contains("..")) return null;
    int slash = p.lastIndexOf('/');
    if (slash < 0) {
      VirtualFile s = sample(null, p);
      // 화면 폴더에 자바 파일을, 자바 폴더에 화면 파일을 두지 않는다.
      VirtualFile dir = s != null ? s.getParent() : near.isEmpty() || p.endsWith(".java") || near.get(0).getName().endsWith(".java") ? null : near.get(0).getParent();
      return dir == null ? null : dir.getPath() + "/" + p;
    }
    List<VirtualFile> roots = new ArrayList<>();
    if (base != null) roots.add(LocalFileSystem.getInstance().findFileByPath(base));
    for (VirtualFile n : near) {
      ProjectFileIndex index = ProjectFileIndex.getInstance(project);
      roots.add(index.getContentRootForFile(n));
      roots.add(index.getSourceRootForFile(n));
    }
    Collections.addAll(roots, ProjectRootManager.getInstance(project).getContentRoots());
    Collections.addAll(roots, ProjectRootManager.getInstance(project).getContentSourceRoots());
    // views/order/OrderPopup.vue 처럼 가운데부터 적은 것은 고치는 파일의 위 폴더들에서 찾는다.
    for (VirtualFile n : near) {
      VirtualFile root = ProjectFileIndex.getInstance(project).getContentRootForFile(n);
      if (root != null) for (VirtualFile d = n.getParent(); d != null && !d.equals(root); d = d.getParent()) roots.add(d);
    }
    roots.removeIf(r -> r == null || !r.isInLocalFileSystem());
    VirtualFile best = deepest(roots, p.substring(0, slash).split("/"));
    return best == null ? null : best.getPath() + "/" + p;
  }

  /** dirs 의 폴더가 가장 깊게까지 있는 곳. 같으면 앞의 것. */
  static @Nullable VirtualFile deepest(List<VirtualFile> roots, String[] dirs) {
    for (VirtualFile r : List.copyOf(roots)) roots.add(above(r, dirs));
    VirtualFile best = null;
    int most = -1;
    for (VirtualFile r : roots) {
      VirtualFile at = r;
      int n = 0;
      while (n < dirs.length && at.findChild(dirs[n]) instanceof VirtualFile c && c.isDirectory()) {
        at = c;
        n++;
      }
      if (n <= most) continue;
      most = n;
      best = r;
    }
    return best;
  }

  /** 프로젝트 폴더나, 같은 창에 붙인 다른 폴더의 안인가. */
  private boolean inside(String path) {
    String base = project.getBasePath();
    if (base != null && FileUtil.isAncestor(base, path, true)) return true;
    for (VirtualFile r : ProjectRootManager.getInstance(project).getContentRoots()) if (FileUtil.isAncestor(r.getPath(), path, true)) return true;
    return false;
  }

  /** dirs 가 root 자신의 이름부터 적은 것이면(front/src/views, root 는 …/front) 그 이름이 시작되는 폴더, 아니면 root. 이름이 같은 폴더가 root 안에도 있으면(front/front/src) 안의 것을 적은 것이다. */
  private static VirtualFile above(VirtualFile root, String[] dirs) {
    if (dirs.length > 1 && root.findChild(dirs[0]) instanceof VirtualFile c && c.findChild(dirs[1]) != null) return root;
    VirtualFile out = root;
    VirtualFile up = root;
    String head = "";
    for (String dir : dirs) {
      up = up.getParent();
      if (up == null) break;
      head += "/" + dir;
      if (root.getPath().endsWith(head)) out = up;
    }
    return out;
  }

  /** 새 파일이 모양 · 인코딩 · 줄바꿈을 따를 파일: 같은 폴더(dir)나 고치는 파일에 가까운 폴더에서 이름 끝이 같은 것(OrderDto → …Dto). 없으면 같은 폴더의 확장자가 같은 것. */
  public @Nullable VirtualFile sample(@Nullable VirtualFile dir, String fileName) {
    String name = fileName.substring(fileName.lastIndexOf('/') + 1);
    int dot = name.lastIndexOf('.');
    if (dot <= 0) return null;
    String ext = name.substring(dot);
    String[] words = name.substring(0, dot).split("(?<=[a-z0-9])(?=[A-Z])");
    String tail = words.length > 1 ? words[words.length - 1] + ext : ext;
    if (dir != null) {
      for (VirtualFile f : dir.getChildren()) if (!f.isDirectory() && !f.getName().equals(name) && f.getName().endsWith(tail)) return f;
    }
    if (words.length > 1 && !DumbService.isDumb(project)) {
      List<String> names = new ArrayList<>();
      FilenameIndex.processAllFileNames(n -> {
        if (n.endsWith(tail) && !n.equals(name)) names.add(n);
        return names.size() < 2_000;
      }, scope, null);
      VirtualFile best = null;
      int most = -1;
      for (String n : names) {
        for (VirtualFile f : FilenameIndex.getVirtualFilesByName(n, scope)) {
          int same = 0;
          // OrderList.vue 를 보고 있으면 ReceiptDto 보다 OrderDto 다.
          for (VirtualFile a : near) same = Math.max(same, common(a.getPath(), f.getPath()) + (word(a).equals(word(f)) ? f.getPath().length() : 0));
          if (same <= most) continue;
          most = same;
          best = f;
        }
      }
      if (best != null) return best;
    }
    if (dir != null) for (VirtualFile f : dir.getChildren()) if (!f.isDirectory() && f.getName().endsWith(ext) && !f.getName().equals(name)) return f;
    for (VirtualFile f : near) if (f.getName().endsWith(ext)) return f;
    return null;
  }

  /** 파일 이름의 첫 낱말(OrderList → order). */
  private static String word(VirtualFile f) { return f.getNameWithoutExtension().split("(?<=[a-z0-9])(?=[A-Z])")[0].toLowerCase(Locale.ROOT); }

  private static int common(@NotNull String a, @NotNull String b) {
    int n = 0;
    while (n < a.length() && n < b.length() && a.charAt(n) == b.charAt(n)) n++;
    return n;
  }

  /** 화면과 AI 에게 보이는 경로: 프로젝트 폴더 기준. 밖이면 전체 경로. */
  public static String path(Project project, VirtualFile f) { return path(project, f.getPath()); }

  public static String path(Project project, String path) {
    String base = project.getBasePath();
    return base != null && path.startsWith(base + "/") ? path.substring(base.length() + 1) : path;
  }

  /** 고를 수 있는 소스 파일인가. */
  public static boolean source(VirtualFile f) { return !f.isDirectory() && f.isInLocalFileSystem() && f.getExtension() != null && AiSource.EXTS.contains(f.getExtension().toLowerCase(Locale.ROOT)); }
}
