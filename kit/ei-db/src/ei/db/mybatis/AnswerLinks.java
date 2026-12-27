package ei.db.mybatis;

import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiMethod;
import ei.db.ai.AiMarkdown;
import ei.db.front.AiEdits;
import ei.db.front.FieldNames;
import ei.db.front.FrontCheck;
import ei.db.front.FrontFlow;
import ei.db.front.FrontLinks;
import ei.db.front.UrlMatch;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** AI 가 고친 화면 파일을 프로젝트의 다른 파일 · 부르는 API 의 DTO 와, 매퍼 XML · 인터페이스 · DTO 는 서로 견준다. 화면 스레드에서 부르지 않는다. */
public final class AnswerLinks {
  private AnswerLinks() {}

  private static final Logger LOG = Logger.getInstance(AnswerLinks.class);

  /**
   * all 은 지금까지 고친 · 새로 만든 파일의 경로 → 글(자바 · 매퍼도), mine 은 그 가운데 이번에 고친 것, written 은 어느 파일인지 모르는 자바 · 매퍼 코드, said 는 사용자가 한 말.
   * origins 는 고치기 전 글이 지금 소스와 다른(이미 적용한) 파일의 고치기 전 글. 결과는 경로 → 맞지 않는 것들. 견주지 못하면 빈 것.
   */
  public static Map<String, List<String>> of(Project project, Map<String, String> all, Set<String> mine, List<String> written, String said, Map<String, String> origins) {
    if (mine.stream().noneMatch(FrontCheck::reads)) return Map.of();
    try {
      FrontSource now = FrontSource.read(project);
      FrontFlow.Files source = origins.isEmpty() ? now : FrontLinks.over(now, origins);
      // 있는데 읽지 않은 파일(빌드 폴더 · 아주 큰 파일)은 무엇이 새것인지 알 수 없다.
      Map<String, String> after = new LinkedHashMap<>(all);
      after.keySet().removeIf(p -> FrontCheck.reads(p) && source.text(p) == null && Files.exists(Path.of(p)));
      Map<String, List<String>> out = new LinkedHashMap<>(FrontLinks.problems(source, after, mine, said));
      Map<String, String> fronts = new HashMap<>(after);
      fronts.keySet().removeIf(p -> !FrontCheck.reads(p));
      List<CodeFlow.Api> apis = null;
      for (Map.Entry<String, String> e : fronts.entrySet()) {
        String was = source.text(e.getKey());
        if (!mine.contains(e.getKey()) || e.getValue().equals(was)) continue;
        if (apis == null) apis = CodeFlow.read(project, () -> CodeFlow.apis(project));
        if (apis.isEmpty()) break;
        Set<String> calls = new HashSet<>();
        Map<String, String> known = fields(project, now, FrontLinks.over(source, fronts), e.getKey(), apis, calls);
        if (known == null || known.isEmpty()) continue;
        List<String> made = new ArrayList<>(written);
        after.forEach((p, t) -> {
          if (!FrontCheck.reads(p)) made.add(t);
        });
        List<String> wrong = FieldNames.wrong(e.getKey(), was == null ? "" : was, e.getValue(), known, made, calls);
        if (!wrong.isEmpty()) {
          List<String> lines = new ArrayList<>(out.getOrDefault(e.getKey(), List.of()));
          lines.add(FrontLinks.NO_FIELD + String.join(", ", wrong));
          out.put(e.getKey(), lines);
        }
      }
      return out;
    }
    catch (ProcessCanceledException e) {
      throw e;
    }
    catch (RuntimeException e) {
      LOG.warn("고친 화면을 다른 파일과 견주지 못했습니다", e);
      return Map.of();
    }
  }

  /**
   * 매퍼 XML · 매퍼 인터페이스 · DTO 를 {@link MapperLinks} 로 서로 견준다. 색인이 끝나기를 기다린다. before 와 after 는 고친 파일의 경로 → 글(새 파일은 before 에 없다).
   * answer 의 코드 블록에 통째로 쓴 쿼리는 「교체」 로 들어갈 매퍼에 넣어 본다. open 은 보고 있는 파일. 결과는 경로 → 새로 어긋난 것들. 견주지 못하면 빈 것.
   */
  public static Map<String, List<String>> mappers(Project project, Map<String, String> before, Map<String, String> after, String answer, @Nullable VirtualFile open) {
    List<AiMarkdown.Block> codes = new ArrayList<>();
    for (AiMarkdown.Block b : AiMarkdown.parse(answer)) if (b.code() && !AiEdits.marked(b.text()) && after.values().stream().noneMatch(t -> t.strip().equals(b.text().strip()))) codes.add(b);
    if (codes.isEmpty() && after.keySet().stream().noneMatch(p -> p.endsWith(".java") || p.endsWith(".xml"))) return Map.of();
    try {
      return CodeFlow.read(project, () -> {
        Map<String, String> was = new LinkedHashMap<>(before);
        Map<String, String> now = new LinkedHashMap<>(after);
        StringBuilder loose = new StringBuilder();
        for (AiMarkdown.Block b : codes) {
          VirtualFile f = b.text().stripLeading().startsWith("<") && AnswerMerge.applicable(b.lang(), b.text()) ? MapperFiles.of(project, b.text(), open) : null;
          if (f == null) {
            loose.append(b.text()).append('\n');
            continue;
          }
          was.putIfAbsent(f.getPath(), MapperFiles.text(f));
          now.put(f.getPath(), AnswerMerge.merge(now.getOrDefault(f.getPath(), was.get(f.getPath())), b.text()).text());
        }
        return MapperLinks.problems(project, was, now, loose.toString());
      });
    }
    catch (ProcessCanceledException e) {
      throw e;
    }
    catch (RuntimeException e) {
      LOG.warn("고친 매퍼 · DTO 를 서로 견주지 못했습니다", e);
      return Map.of();
    }
  }

  /**
   * {@link AnswerLoss} 가 path(모르면 빈 글)에서 찾은 lines 에서, 프로젝트가 import 없이 주는 이름을 뺀 것. 화면 스레드에서 부르지 않는다.
   * changed 는 같이 고친, 아직 소스에 없는 글(경로 → 글): 거기서 전역 mixin · prototype 에 더한 이름도 주는 것이다.
   */
  public static List<String> unsupplied(Project project, Map<String, String> changed, String path, List<String> lines) {
    if (lines.stream().noneMatch(FrontLinks::single)) return lines;
    try {
      return unsupplied(FrontSource.read(project), changed, path, lines);
    }
    catch (ProcessCanceledException e) {
      throw e;
    }
    catch (RuntimeException e) {
      LOG.warn("프로젝트가 주는 이름을 찾지 못했습니다", e);
      return lines;
    }
  }

  static List<String> unsupplied(FrontFlow.Files now, Map<String, String> changed, String path, List<String> lines) {
    // 선언 없이 쓰는 이름이 새로 생긴 파일은 프로젝트가 그 이름을 준다는 근거가 아니다.
    Map<String, String> given = new HashMap<>(changed);
    given.entrySet().removeIf(e -> !FrontCheck.reads(e.getKey()) || FrontCheck.problems(e.getKey(), Objects.requireNonNullElse(now.text(e.getKey()), ""), e.getValue()).stream().anyMatch(FrontLinks::single));
    return FrontLinks.unsupplied(given.isEmpty() ? now : FrontLinks.over(now, given), path, lines);
  }

  /** path 가 부르는 모든 API 의 DTO 필드. calls 에는 거기까지 이어지는 함수들의 이름을 넣는다. 하나라도 어느 API 인지 · 무엇을 주고받는지 모르면 null. */
  private static @Nullable Map<String, String> fields(Project project, FrontSource source, FrontFlow.Files files, String path, List<CodeFlow.Api> apis, Set<String> calls) {
    FrontFlow flow = source.flow(files);
    FrontFlow.Reach reach = flow.reach(path);
    if (reach == null || reach.found().cut() || !reach.lost().isEmpty()) return null;
    List<UrlMatch.Endpoint> endpoints = new ArrayList<>();
    for (CodeFlow.Api a : apis) endpoints.add(new UrlMatch.Endpoint(a.http(), a.url()));
    Map<String, String> out = new LinkedHashMap<>();
    for (FrontFlow.Call c : reach.found().calls()) {
      for (FrontFlow.Site at : c.trail()) calls.add(at.name());
      List<UrlMatch.Hit> hits = flow.match(c, endpoints).hits();
      if (hits.isEmpty() && c.sure()) return null;
      FrontFlow.Site at = c.trail().isEmpty() ? null : c.trail().get(c.trail().size() - 1);
      String text = at == null || c.sure() ? null : files.text(at.path());
      boolean opened = text != null && FieldNames.opens(text, at.offset());
      for (UrlMatch.Hit h : hits) {
        Map<String, String> one = CodeFlow.read(project, () -> {
          PsiMethod m = apis.get(h.index()).method().getElement();
          return m == null ? null : FixTrace.fields(project, m, opened);
        });
        if (one == null) return null;
        out.putAll(one);
      }
    }
    return out;
  }
}
