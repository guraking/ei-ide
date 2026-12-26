package ei.db.mybatis;

import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiMethod;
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
import java.util.Set;

/** AI 가 고친 화면 파일을 프로젝트의 다른 파일 · 부르는 API 의 DTO 와 견준다. 화면 스레드에서 부르지 않는다. */
public final class AnswerLinks {
  private AnswerLinks() {}

  private static final Logger LOG = Logger.getInstance(AnswerLinks.class);

  public static Map<String, List<String>> of(Project project, Map<String, String> after, String said) { return of(project, after, List.of(), said); }

  /**
   * after 는 고친 · 새로 만든 파일의 경로 → 글(자바 · 매퍼도), written 은 어느 파일인지 모르는 자바 · 매퍼 코드, said 는 사용자가 한 말.
   * 결과는 경로 → 맞지 않는 것들. 견주지 못하면 빈 것.
   */
  public static Map<String, List<String>> of(Project project, Map<String, String> all, List<String> written, String said) {
    if (all.keySet().stream().noneMatch(FrontCheck::reads)) return Map.of();
    try {
      FrontSource source = FrontSource.read(project);
      // 있는데 읽지 않은 파일(빌드 폴더 · 아주 큰 파일)은 무엇이 새것인지 알 수 없다.
      Map<String, String> after = new LinkedHashMap<>(all);
      after.keySet().removeIf(p -> FrontCheck.reads(p) && source.text(p) == null && Files.exists(Path.of(p)));
      Map<String, List<String>> out = new LinkedHashMap<>(FrontLinks.problems(source, after, said));
      Map<String, String> fronts = new HashMap<>(after);
      fronts.keySet().removeIf(p -> !FrontCheck.reads(p));
      List<CodeFlow.Api> apis = null;
      for (Map.Entry<String, String> e : fronts.entrySet()) {
        String was = source.text(e.getKey());
        if (e.getValue().equals(was)) continue;
        if (apis == null) apis = CodeFlow.read(project, () -> CodeFlow.apis(project));
        if (apis.isEmpty()) break;
        Set<String> calls = new HashSet<>();
        Map<String, String> known = fields(project, source.flow(FrontLinks.over(source, fronts)), e.getKey(), apis, calls);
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

  /** path 가 부르는 모든 API 의 DTO 필드. calls 에는 거기까지 이어지는 함수들의 이름을 넣는다. 하나라도 어느 API 인지 · 무엇을 주고받는지 모르면 null. */
  private static @Nullable Map<String, String> fields(Project project, FrontFlow flow, String path, List<CodeFlow.Api> apis, Set<String> calls) {
    FrontFlow.Reach reach = flow.reach(path);
    if (reach == null || reach.found().cut() || !reach.lost().isEmpty()) return null;
    List<UrlMatch.Endpoint> endpoints = new ArrayList<>();
    for (CodeFlow.Api a : apis) endpoints.add(new UrlMatch.Endpoint(a.http(), a.url()));
    Map<String, String> out = new LinkedHashMap<>();
    for (FrontFlow.Call c : reach.found().calls()) {
      for (FrontFlow.Site at : c.trail()) calls.add(at.name());
      List<UrlMatch.Hit> hits = flow.match(c, endpoints).hits();
      if (hits.isEmpty() && c.sure()) return null;
      for (UrlMatch.Hit h : hits) {
        Map<String, String> one = CodeFlow.read(project, () -> {
          PsiMethod m = apis.get(h.index()).method().getElement();
          return m == null ? null : FixTrace.fields(project, m);
        });
        if (one == null) return null;
        out.putAll(one);
      }
    }
    return out;
  }
}
