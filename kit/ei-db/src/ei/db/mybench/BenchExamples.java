package ei.db.mybench;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * MyBatis 작업대 예제(resources/ei/db/mybench/*.txt, FILES 차례).
 * 「## 묶음」, 「### 제목 | 설명」, 그다음 줄부터 매퍼 XML. 「@db oracle postgresql」 줄이 있으면 그 DB 를 골랐을 때만 보인다.
 * 「@case 이름」 아래 「파라미터 = 값」 줄이 그 케이스 값이다(적지 않은 파라미터는 빈 값). 「# 」 로 시작하는 줄은 파일 주석.
 */
public final class BenchExamples {
  private BenchExamples() {}

  /** values 는 넣은 차례 그대로. */
  public record Case(String name, Map<String, String> values) {}

  /** dbs 가 비면 모든 DB. */
  public record Example(String group, String title, String desc, Set<String> dbs, String xml, List<Case> cases) {
    public boolean shows(String databaseId) { return dbs.isEmpty() || dbs.contains(databaseId); }
  }

  private static final String DIR = "/ei/db/mybench/";
  /** 묶음 차례: 태그 하나씩 → 검색 조건 → IN · 다건 → 수정 · 삭제 → 페이징 → 자주 틀리는 것. */
  static final List<String> FILES = List.of("tags.txt", "search.txt", "multi.txt", "modify.txt", "paging.txt", "mistakes.txt");
  private static final String GROUP = "## ";
  private static final String TITLE = "### ";
  private static final String COMMENT = "# ";
  private static final String DB = "@db ";
  private static final String CASE = "@case ";
  public static final Set<String> DATABASE_IDS = Set.of("oracle", "postgresql", "mysql");

  public static List<Example> load() {
    List<Example> out = new ArrayList<>();
    for (String f : FILES) out.addAll(load(f));
    return out;
  }

  static List<Example> load(String f) {
    try (InputStream in = BenchExamples.class.getResourceAsStream(DIR + f)) {
      if (in == null) throw new IllegalStateException("예제 파일이 없습니다: " + DIR + f);
      return parse(new String(in.readAllBytes(), StandardCharsets.UTF_8), f);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** 형식이 틀리면 파일 이름 · 줄 번호를 담은 IllegalStateException. */
  static List<Example> parse(String text, String file) {
    List<Example> r = new ArrayList<>();
    String group = "";
    Builder b = null;
    String[] lines = text.split("\\R", -1);
    for (int n = 0; n < lines.length; n++) {
      String line = lines[n];
      String where = file + ":" + (n + 1);
      if (line.startsWith(GROUP) || line.startsWith(TITLE)) {
        if (b != null) r.add(b.build(where));
        b = null;
      }
      if (line.startsWith(GROUP)) {
        group = line.substring(GROUP.length()).strip();
      } else if (line.startsWith(TITLE)) {
        String t = line.substring(TITLE.length());
        int bar = t.indexOf('|');
        b = new Builder(group, (bar < 0 ? t : t.substring(0, bar)).strip(), bar < 0 ? "" : t.substring(bar + 1).strip());
      } else if (b == null) {
        if (!line.isBlank() && !line.startsWith(COMMENT)) throw new IllegalStateException(where + ": 예제 제목(###) 앞에 텍스트가 있습니다: " + line);
      } else if (line.startsWith(DB)) {
        for (String id : line.substring(DB.length()).trim().split("\\s+")) {
          if (!DATABASE_IDS.contains(id)) throw new IllegalStateException(where + ": 모르는 DB 입니다: " + id);
          b.dbs.add(id);
        }
      } else if (line.startsWith(CASE)) {
        b.cases.add(new Case(line.substring(CASE.length()).strip(), new LinkedHashMap<>()));
      } else if (!b.cases.isEmpty()) {
        if (line.isBlank()) continue;
        int eq = line.indexOf('=');
        if (eq <= 0) throw new IllegalStateException(where + ": 케이스 값은 「파라미터 = 값」 형식이어야 합니다: " + line);
        b.cases.get(b.cases.size() - 1).values().put(line.substring(0, eq).strip(), line.substring(eq + 1).strip());
      } else {
        b.xml.append(line).append('\n');
      }
    }
    if (b != null) r.add(b.build(file + ":" + lines.length));
    return r;
  }

  private static final class Builder {
    final String group, title, desc;
    final Set<String> dbs = new java.util.LinkedHashSet<>();
    final StringBuilder xml = new StringBuilder();
    final List<Case> cases = new ArrayList<>();

    Builder(String group, String title, String desc) {
      this.group = group;
      this.title = title;
      this.desc = desc;
    }

    Example build(String where) {
      if (cases.isEmpty()) throw new IllegalStateException(where + ": 「" + title + "」 에 @case 가 없습니다");
      return new Example(group, title, desc, Set.copyOf(dbs), xml.toString().strip() + "\n", List.copyOf(cases));
    }
  }
}
