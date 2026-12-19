package ei.db.ts;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** TS 작업대 예제(resources/ei/db/ts/examples.txt): 「## 묶음」, 「### 제목 | 설명」 뒤에 자바 글. 「#」 한 개 줄은 설명 주석. */
public final class TsExamples {
  private TsExamples() {}

  public record Example(String group, String title, String desc, String code) {}

  private static final String RESOURCE = "/ei/db/ts/examples.txt";
  private static final String GROUP = "## ";
  private static final String TITLE = "### ";
  private static final String COMMENT = "# ";

  public static List<Example> load() {
    try (InputStream in = TsExamples.class.getResourceAsStream(RESOURCE)) {
      if (in == null) throw new IllegalStateException("예제 파일이 없습니다: " + RESOURCE);
      return parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  static List<Example> parse(String text) {
    List<Example> r = new ArrayList<>();
    String group = "";
    String title = null;
    String desc = "";
    StringBuilder code = new StringBuilder();
    for (String line : text.split("\\R", -1)) {
      boolean head = line.startsWith(TITLE) || line.startsWith(GROUP);
      if (head && title != null) {
        r.add(new Example(group, title, desc, code.toString().strip() + "\n"));
        title = null;
      }
      if (line.startsWith(TITLE)) {
        String t = line.substring(TITLE.length());
        int bar = t.indexOf('|');
        title = (bar < 0 ? t : t.substring(0, bar)).strip();
        desc = bar < 0 ? "" : t.substring(bar + 1).strip();
        code.setLength(0);
      } else if (line.startsWith(GROUP)) {
        group = line.substring(GROUP.length()).strip();
      } else if (title != null) {
        code.append(line).append('\n');
      } else if (!line.isBlank() && !line.startsWith(COMMENT)) {
        throw new IllegalStateException("예제 제목(###) 앞에 텍스트가 있습니다: " + line);
      }
    }
    if (title != null) r.add(new Example(group, title, desc, code.toString().strip() + "\n"));
    return r;
  }
}
