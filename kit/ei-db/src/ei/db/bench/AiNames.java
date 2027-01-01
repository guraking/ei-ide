package ei.db.bench;

import ei.db.DbKind;
import ei.db.Meta;
import ei.db.ai.AiPrompt;
import ei.db.ai.ide.AiIde;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/** 「AI 로 맞추기」: 내 테이블을 고르면 그 칼럼과 SQL 을 이 PC 의 AI 에게 보내 이름 짝만 받고, 바꿔 끼우기는 AiPrompt.apply 가 한다. */
final class AiNames {
  private AiNames() {}

  /** 내 테이블을 고르고 → 칼럼을 읽고 → AI 가 고른 이름 짝으로 SQL 칸을 바꾼다. 바꾸기 전 문장은 「되돌리기」 로 돌아간다. */
  static void ask(Bench bench, String title, String exSql) {
    if (bench.config() == null || exSql.isBlank()) return;
    DbKind kind = bench.kind();
    bench.tables(all -> {
      TablePickDialog pick = new TablePickDialog(bench.project, all);
      if (!pick.showAndGet() || pick.picked().isEmpty()) return;
      describe(bench, pick.picked(), 0, new ArrayList<>(), described -> {
        Set<String> known = new HashSet<>();
        for (AiPrompt.Table t : described) {
          known.add(t.name());
          for (AiPrompt.Column c : t.columns()) known.add(c.name());
        }
        String question = AiPrompt.mapQuestion(title, exSql, AiPrompt.names(exSql), AiPrompt.schema(described));
        AiIde.ask(bench.project, "AI 가 예제를 내 테이블로 맞추는 중", AiPrompt.system(kind), question, answer -> {
          if (bench.closed()) return;
          AiPrompt.Mapped m = AiPrompt.apply(exSql, AiPrompt.parseMap(answer), known);
          List<String> notes = new ArrayList<>();
          notes.add(m.applied().isEmpty() ? "AI 가 맞는 이름을 고르지 못해 바꾼 것이 없습니다." : "바꾼 이름: " + pairs(m.applied()));
          if (!m.skipped().isEmpty()) notes.add("내 테이블에 없어 안 바꾼 것: " + pairs(m.skipped()));
          notes.add("바꾼 뒤 「실행」 로 확인하세요. 남은 예시 이름은 직접 수정합니다.");
          bench.replace(m.sql(), notes);
        });
      });
    });
  }

  /** 고른 테이블의 칼럼을 차례로 읽어 AI 설명으로(읽기는 Bench 가 풀 스레드에서, 이어 하기는 화면 스레드에서). */
  private static void describe(Bench bench, List<Meta.Table> tables, int at, List<AiPrompt.Table> out, Consumer<List<AiPrompt.Table>> done) {
    if (at >= tables.size()) {
      done.accept(out);
      return;
    }
    Meta.Table t = tables.get(at);
    bench.columns(t.name(), cols -> {
      List<AiPrompt.Column> cs = new ArrayList<>();
      for (Meta.Column c : cols) cs.add(new AiPrompt.Column(c.name(), c.type(), c.pk(), c.comment()));
      out.add(new AiPrompt.Table(t.name(), t.comment(), cs));
      describe(bench, tables, at + 1, out, done);
    });
  }

  private static String pairs(Map<String, String> m) {
    List<String> out = new ArrayList<>();
    for (Map.Entry<String, String> e : m.entrySet()) out.add(e.getKey() + " → " + e.getValue());
    return String.join(", ", out);
  }
}
