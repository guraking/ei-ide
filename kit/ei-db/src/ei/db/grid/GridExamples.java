package ei.db.grid;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * AG Grid 작업대 예제(jar 안 EXAMPLES, IntelliJ 클래스 없음). 파일 모양(UTF-8):
 * <pre>
 * ## 그룹
 * ### 제목
 * &gt; 설명(여러 줄이면 이어 붙인다)
 * --- 함수           columnDefs · gridOptions 가 쓰는 함수(없어도 된다)
 * --- React 함수     React 에서 「함수」 대신 쓰는 것. 셀 렌더러가 JSX 를 돌려줄 때(없어도 된다)
 * --- columnDefs    꼭 있어야 한다
 * --- gridOptions   없어도 된다
 * --- 코드           버튼이 부르는 함수. 그리드는 gridApi 로 쓴다(없어도 된다)
 * --- 버튼           「라벨 | 함수」, 글을 받는 칸이면 「입력: 라벨 | 함수」 한 줄에 하나(없어도 된다)
 * --- CSS           없어도 된다
 * --- rowData       꼭 있어야 한다
 * --- 바꿀 값        「코드에 있는 글 | 바꾸면 달라지는 것」 한 줄에 하나, 한 줄 이상
 * --- 유료           Enterprise 라이선스가 있어야 하는 예제 표시
 * --- 확인           gridbench-verify 가 실제 그리드에서 돌리는 점검. 작업대에는 보이지 않는다
 * </pre>
 * 그림은 IMAGES 폴더의 imageName() 파일이다. 이름이 코드에서 나오므로 예제를 고치면 그림을 다시 찍어야 한다.
 */
public final class GridExamples {
  private GridExamples() {}

  static final String EXAMPLES = "/ei/db/grid/examples.txt";
  public static final String IMAGES = "/ei/db/grid/img/";
  private static final String GROUP = "## ";
  private static final String TITLE = "### ";
  private static final String DESCRIPTION = "> ";
  private static final String PART = "--- ";
  private static final String CELL = " | ";
  private static final String INPUT = "입력: ";
  static final String FUNCTIONS = "함수";
  static final String REACT_FUNCTIONS = "React 함수";
  static final String COLUMNS = "columnDefs";
  static final String OPTIONS = "gridOptions";
  static final String CODE = "코드";
  static final String BUTTONS = "버튼";
  static final String CSS = "CSS";
  static final String ROWS = "rowData";
  static final String VALUES = "바꿀 값";
  static final String PAID = "유료";
  static final String TEST = "확인";
  private static final Set<String> PARTS = Set.of(FUNCTIONS, REACT_FUNCTIONS, COLUMNS, OPTIONS, CODE, BUTTONS, CSS, ROWS, VALUES, PAID, TEST);
  /** 그림 이름에 쓰는 SHA-256 앞자리 바이트 수. */
  private static final int NAME_BYTES = 6;

  /** 바꿀 값 한 줄: code 는 예제 코드에 그대로 있는 글. */
  public record Value(String code, String effect) {}

  /** 그리드 위 버튼 하나. input 이면 글을 받는 칸이고 함수에 그 글을 넘긴다. */
  public record Button(String label, String function, boolean input) {}

  public record Example(String group, String title, String description, Map<String, String> parts, List<Button> buttons, List<Value> values) {
    /** 영역 글. 없으면 "". */
    public String part(String name) { return parts.getOrDefault(name, ""); }

    public boolean paid() { return parts.containsKey(PAID); }

    public String imageName() {
      try {
        String text = String.join("\0", part(FUNCTIONS), part(COLUMNS), part(OPTIONS), part(CODE), part(BUTTONS), part(CSS), part(ROWS), part(TEST));
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(hash, 0, NAME_BYTES) + ".png";
      } catch (NoSuchAlgorithmException e) {
        throw new IllegalStateException(e);
      }
    }

    @Override
    public String toString() { return title; }
  }

  /** jar 안 예제를 읽는다. 파일이 없거나 모양이 틀리면 IOException · IllegalArgumentException. */
  public static List<Example> load() throws IOException {
    try (InputStream in = GridExamples.class.getResourceAsStream(EXAMPLES)) {
      if (in == null) throw new IOException("jar 안에 " + EXAMPLES + " 가 없습니다.");
      return parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
    }
  }

  /** 예제 글을 읽는다. 모양이 틀리면 줄 번호와 함께 IllegalArgumentException. */
  static List<Example> parse(String text) {
    List<Example> out = new ArrayList<>();
    Set<String> titles = new HashSet<>();
    String group = null;
    Draft draft = null;
    String[] lines = text.replace("\r\n", "\n").split("\n", -1);
    for (int i = 0; i < lines.length; i++) {
      String line = lines[i];
      boolean title = line.startsWith(TITLE);
      if (title || line.startsWith(GROUP)) {
        if (draft != null) out.add(draft.done());
        draft = null;
        if (!title) {
          group = line.substring(GROUP.length()).strip();
          continue;
        }
        String name = line.substring(TITLE.length()).strip();
        if (group == null || name.isEmpty() || !titles.add(name)) throw new IllegalArgumentException((i + 1) + "줄: 제목이 비었거나 겹치거나 그룹 앞에 있습니다: " + name);
        draft = new Draft(group, name);
      } else if (draft != null) {
        draft.add(line, i + 1);
      } else if (!line.isBlank()) {
        throw new IllegalArgumentException((i + 1) + "줄: 예제 밖에 글이 있습니다.");
      }
    }
    if (draft != null) out.add(draft.done());
    return out;
  }

  private static final class Draft {
    private final String group;
    private final String title;
    private final List<String> description = new ArrayList<>();
    private final Map<String, StringBuilder> parts = new LinkedHashMap<>();
    private StringBuilder current;

    Draft(String group, String title) {
      this.group = group;
      this.title = title;
    }

    void add(String line, int lineNo) {
      if (line.startsWith(PART)) {
        String name = line.substring(PART.length()).strip();
        current = new StringBuilder();
        if (!PARTS.contains(name) || parts.put(name, current) != null) throw new IllegalArgumentException(lineNo + "줄: 모르거나 두 번 나온 영역입니다: " + name);
      } else if (current != null) {
        current.append(line).append('\n');
      } else if (line.startsWith(DESCRIPTION)) {
        description.add(line.substring(DESCRIPTION.length()).strip());
      } else if (!line.isBlank()) {
        throw new IllegalArgumentException(lineNo + "줄: 영역 밖에 글이 있습니다.");
      }
    }

    Example done() {
      Map<String, String> texts = new LinkedHashMap<>();
      for (Map.Entry<String, StringBuilder> e : parts.entrySet()) texts.put(e.getKey(), e.getValue().toString().strip());
      if (description.isEmpty()) throw new IllegalArgumentException(title + ": 설명이 없습니다.");
      for (String need : List.of(COLUMNS, ROWS, VALUES)) {
        if (texts.getOrDefault(need, "").isEmpty()) throw new IllegalArgumentException(title + ": " + need + " 영역이 없습니다.");
      }
      List<Button> buttons = new ArrayList<>();
      for (String[] c : cells(texts.getOrDefault(BUTTONS, ""))) {
        boolean input = c[0].startsWith(INPUT);
        buttons.add(new Button(input ? c[0].substring(INPUT.length()) : c[0], c[1], input));
      }
      List<Value> values = new ArrayList<>();
      for (String[] c : cells(texts.get(VALUES))) values.add(new Value(c[0], c[1]));
      return new Example(group, title, String.join(" ", description), texts, List.copyOf(buttons), List.copyOf(values));
    }

    private List<String[]> cells(String text) {
      List<String[]> out = new ArrayList<>();
      for (String line : text.split("\n")) {
        if (line.isBlank()) continue;
        int bar = line.lastIndexOf(CELL);
        if (bar < 1 || bar + CELL.length() >= line.length()) throw new IllegalArgumentException(title + ": 「왼쪽 | 오른쪽」 모양이 아닙니다: " + line);
        out.add(new String[]{line.substring(0, bar).strip(), line.substring(bar + CELL.length()).strip()});
      }
      return out;
    }
  }
}
