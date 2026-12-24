package ei.db.plsql;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * PL/SQL 작업대 예제(resources/ei/db/plsql/*.txt, FILES 차례). 순수 자바.
 * 「## 묶음」, 「### 제목 | 설명」, 그다음 줄부터 코드. 코드 뒤에 붙는 구역:
 * 「@lang java」 · 「@lang xml」 코드가 SQL 이 아닐 때(코드 앞 줄),
 * 「@call」 불러 보는 SQL, 「@wrong」 에러가 나는 틀린 코드, 「@proc」 자바 · 매퍼가 부르는 프로시저. 셋 중 하나만 쓴다.
 * 「@test」 점검에서만 쓰는 자바 코드, 「@out 해시」 Oracle 에서 실제로 나온 결과(PlsqlBenchVerify 가 쓴다).
 */
public final class PlsqlExamples {
  private PlsqlExamples() {}

  /** 코드 아래 둘째 에디터에 보이는 것. */
  public enum Second {
    NONE(""), CALL("실행해 보기"), WRONG("에러가 나는 코드"), PROC("부르는 프로시저");

    public final String label;

    Second(String label) { this.label = label; }
  }

  /** lang 은 sql · java · xml. */
  public record Example(String group, String title, String desc, String lang, String code, Second kind, String second, String test, String out, String outHash) {
    public boolean sql() { return SQL.equals(lang); }

    /** 코드 · 둘째 구역 · 점검 코드가 바뀌면 달라진다. 결과(@out)가 지금 코드의 것인지 본다. */
    public String hash() { return Integer.toHexString((lang + '\n' + code + kind + second + test).hashCode()); }
  }

  public static final String SQL = "sql";
  static final Set<String> LANGS = Set.of(SQL, "java", "xml");
  private static final String DIR = "/ei/db/plsql/";
  static final List<String> FILES = List.of("basic.txt", "cursor.txt", "exception.txt", "program.txt", "package.txt", "bulk.txt", "dynamic.txt", "trigger.txt",
                                            "batch.txt", "java.txt", "error.txt");
  private static final String GROUP = "## ";
  private static final String TITLE = "### ";
  private static final String COMMENT = "# ";
  private static final String LANG = "@lang ";
  private static final String TEST = "@test";
  static final String OUT = "@out ";

  public static List<Example> load() {
    List<Example> out = new ArrayList<>();
    for (String f : FILES) out.addAll(parse(resource(f), f));
    return out;
  }

  /** 예제 테이블을 만드는 SQL. */
  public static String setup() { return resource("setup.sql"); }

  /** setup.sql 의 첫 블록: 예제 테이블 · 시퀀스를 지운다. */
  public static String drop() { return PlsqlRun.split(setup()).get(0).text(); }

  private static String resource(String f) {
    try (InputStream in = PlsqlExamples.class.getResourceAsStream(DIR + f)) {
      if (in == null) throw new IllegalStateException("예제 파일이 없습니다: " + DIR + f);
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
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
        if (bar < 0) throw new IllegalStateException(where + ": 「제목 | 설명」 형식이어야 합니다: " + line);
        b = new Builder(group, t.substring(0, bar).strip(), t.substring(bar + 1).strip());
      } else if (b == null) {
        if (!line.isBlank() && !line.startsWith(COMMENT)) throw new IllegalStateException(where + ": 예제 제목(###) 앞에 텍스트가 있습니다: " + line);
      } else if (line.startsWith(LANG)) {
        b.lang = line.substring(LANG.length()).strip();
        if (!LANGS.contains(b.lang)) throw new IllegalStateException(where + ": 모르는 언어입니다: " + b.lang);
      } else if (line.startsWith(OUT)) {
        b.outHash = line.substring(OUT.length()).strip();
        b.now = b.out;
      } else if (line.strip().equals(TEST)) {
        b.now = b.test;
      } else if (second(line.strip()) != Second.NONE) {
        if (b.kind != Second.NONE) throw new IllegalStateException(where + ": 둘째 구역은 하나만 씁니다: " + line);
        b.kind = second(line.strip());
        b.now = b.second;
      } else {
        b.now.append(line).append('\n');
      }
    }
    if (b != null) r.add(b.build(file + ":" + lines.length));
    return r;
  }

  private static Second second(String line) {
    return switch (line) {
      case "@call" -> Second.CALL;
      case "@wrong" -> Second.WRONG;
      case "@proc" -> Second.PROC;
      default -> Second.NONE;
    };
  }

  private static final class Builder {
    final String group, title, desc;
    final StringBuilder code = new StringBuilder(), second = new StringBuilder(), test = new StringBuilder(), out = new StringBuilder();
    StringBuilder now = code;
    String lang = SQL, outHash = "";
    Second kind = Second.NONE;

    Builder(String group, String title, String desc) {
      this.group = group;
      this.title = title;
      this.desc = desc;
    }

    Example build(String where) {
      if (code.toString().isBlank()) throw new IllegalStateException(where + ": 「" + title + "」 에 코드가 없습니다");
      return new Example(group, title, desc, lang, body(code), kind, body(second), body(test), body(out), outHash);
    }

    /** 앞뒤 빈 줄만 뗀다(첫 줄 들여쓰기는 둔다). */
    private static String body(StringBuilder b) {
      String s = b.toString().stripTrailing();
      while (s.startsWith("\n")) s = s.substring(1);
      return s.isEmpty() ? "" : s + "\n";
    }
  }
}
