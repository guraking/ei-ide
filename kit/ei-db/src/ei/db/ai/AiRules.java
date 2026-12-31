package ei.db.ai;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 규칙 파일: AI 에게 매번 질문 앞에 같이 보내는 회사 · 프로젝트 규칙.
 * 공통은 ~/.moa-ai/규칙.md, 프로젝트는 <프로젝트 폴더>/.moa-ai/규칙.md(있을 때만). 둘 다 다른 파일을 골라 쓸 수 있다.
 * 틀 그대로(제목 · 빈 「- 」 줄뿐)면 보내지 않는다.
 */
public final class AiRules {
  private AiRules() {}

  public static final String FILE = "규칙.md";
  public static final String DIR = ".moa-ai";
  /** 고른 규칙 파일 자리(~/.moa-ai 안). 키는 common 또는 프로젝트 폴더, 값은 파일 경로. */
  private static final String CHOICES = "rules-files.properties";
  private static final String COMMON_KEY = "common";
  /** 공통과 프로젝트 규칙을 더해 보내는 글 길이(글자). 소스를 보낼 자리를 남긴다. */
  public static final int LIMIT = 50_000;

  public static final String TEMPLATE = """
    # AI 에게 매번 같이 보내는 규칙
    # 「- 」 뒤에 한 줄씩 적습니다. 비어 있는 줄 · # 로 시작하는 줄은 보내지 않습니다.

    ## 여러 저장소를 열었을 때 Moa 가 소스를 먼저 찾을 폴더 (예: 먼저 볼 곳: order-api, order-web)
    -

    ## 공통 컴포넌트 (예: 표는 CommonGrid, 날짜 칸은 CommonDatePicker)
    -

    ## 다국어 (예: 화면 글은 $t('키') 로, 키는 등록된 것만)
    -

    ## SQL (예: 테이블 머리 TB_, 공통 칼럼 CREATE_USER_ID · CREATE_DATE)
    -

    ## 자바 · 백엔드 (예: 컨트롤러 → 서비스 → 매퍼, 응답은 ResponseDto)
    -

    ## 프런트 (예: Vue 3 Composition API, axios 대신 공통 api 함수)
    -
    """;

  /** 지금 쓰는 공통 규칙 파일(고른 것, 없으면 기본 자리). */
  public static Path common() {
    return chosen(COMMON_KEY, defaultCommon());
  }

  /** 지금 쓰는 프로젝트 규칙 파일(고른 것, 없으면 기본 자리). */
  public static Path project(Path root) {
    return chosen(key(root), defaultProject(root));
  }

  /** 공통 규칙 파일을 file 로 정한다. null 이면 기본 자리로. */
  public static void chooseCommon(Path file) throws IOException {
    choose(COMMON_KEY, defaultCommon(), file);
  }

  /** 이 프로젝트 규칙 파일을 file 로 정한다. null 이면 기본 자리로. */
  public static void chooseProject(Path root, Path file) throws IOException {
    choose(key(root), defaultProject(root), file);
  }

  /** 사용자가 골라 둔 파일인가(기본 자리가 아님). */
  public static boolean isChosen(Path file) {
    try {
      return choices().containsValue(file.toString());
    }
    catch (IOException | IllegalArgumentException e) {
      return false;
    }
  }

  private static Path defaultCommon() {
    return AiEngine.stateDir().resolve(FILE);
  }

  private static Path defaultProject(Path root) {
    return root.resolve(DIR).resolve(FILE);
  }

  private static String key(Path root) {
    return root.toAbsolutePath().normalize().toString();
  }

  private static Path chosen(String key, Path standard) {
    try {
      String saved = choices().getProperty(key);
      return saved == null ? standard : Path.of(saved);
    }
    catch (IOException | IllegalArgumentException e) {
      return standard;
    }
  }

  private static void choose(String key, Path standard, Path file) throws IOException {
    Properties all = choices();
    if (file == null || file.equals(standard)) all.remove(key);
    else all.setProperty(key, file.toString());
    Files.createDirectories(AiEngine.stateDir());
    try (Writer w = Files.newBufferedWriter(AiEngine.stateDir().resolve(CHOICES), StandardCharsets.UTF_8)) {
      all.store(w, null);
    }
  }

  private static Properties choices() throws IOException {
    Properties p = new Properties();
    Path f = AiEngine.stateDir().resolve(CHOICES);
    if (Files.exists(f)) {
      try (Reader r = Files.newBufferedReader(f, StandardCharsets.UTF_8)) {
        p.load(r);
      }
    }
    return p;
  }

  /** 기본 자리에 파일이 없으면 틀을 써 두고 그 경로를 돌려준다. 고른 파일이 없어졌으면 만들지 않고 오류. */
  public static Path ensure(Path file) throws IOException {
    if (!Files.exists(file)) {
      if (isChosen(file)) throw new IOException("고른 규칙 파일이 없습니다: " + file);
      Files.createDirectories(file.getParent());
      Files.writeString(file, TEMPLATE, StandardCharsets.UTF_8);
    }
    return file;
  }

  /** 질문마다 보낼 규칙(text)과, 못 읽었거나 잘린 파일을 알리는 글(notices). */
  public record Loaded(String text, List<String> notices) {}

  /** 시스템 글에 붙일 규칙. 보낼 줄이 없으면 text 가 빈 글. projectRoot 는 없어도 된다(null). */
  public static Loaded load(Path projectRoot) {
    List<String> notices = new ArrayList<>();
    Path common = common();
    StringBuilder b = new StringBuilder();
    String shared = section(common, LIMIT, notices);
    if (!shared.isEmpty()) b.append("[회사 공통 규칙]\n").append(shared);
    Path project = projectRoot == null ? null : project(projectRoot);
    // 공통과 같은 파일을 골랐으면 한 번만 보낸다.
    if (project != null && !project.equals(common)) {
      String own = section(project, LIMIT - shared.length(), notices);
      if (!own.isEmpty()) b.append(b.isEmpty() ? "" : "\n").append("[이 프로젝트 규칙]\n").append(own);
    }
    return new Loaded(b.toString(), notices);
  }

  private static final Pattern FIRST = Pattern.compile("(?m)^\\s*(?:-\\s*)?먼저 볼 곳\\s*[:：]\\s*(.+)$");

  /** 규칙 글의 「먼저 볼 곳: 폴더, 폴더」 에 적힌 폴더들. 같은 이름이 여럿일 때 먼저 고를 곳이고, 다른 폴더도 찾는다. */
  public static List<String> first(String rules) { return dirs(FIRST, rules); }

  private static final Pattern EDITABLE = Pattern.compile("(?m)^\\s*(?:-\\s*)?수정 범위\\s*[:：]\\s*(.+)$");

  /** 규칙 글의 「수정 범위: 폴더, 폴더」 에 적힌 폴더들. 적혀 있으면 이 밖의 파일은 읽기만 하고 고치지 않는다. */
  public static List<String> editable(String rules) { return dirs(EDITABLE, rules); }

  /** [수정 범위] 를 AI 에게 알리는 글. 범위가 없으면 빈 글. */
  public static String editableNote(List<String> editable) {
    return editable.isEmpty() ? "" : "\n[수정 범위] " + String.join(", ", editable) + " 안의 파일만 고친다. 이 밖의 파일은 읽기만 하고 고치는 코드를 쓰지 않는다. 거기를 고쳐야 하면 「요청: 파일 — 바꿀 내용」 한 줄로만 적는다.";
  }

  private static List<String> dirs(Pattern line, String rules) {
    List<String> out = new ArrayList<>();
    Matcher m = line.matcher(rules);
    while (m.find()) {
      for (String part : m.group(1).split("[,、·]")) {
        String dir = part.replaceAll("[`「」\"']", "").strip().replace('\\', '/').replaceAll("^/+|/+$", "");
        if (!dir.isEmpty()) out.add(dir);
      }
    }
    return out;
  }

  /** path 가 first 에 적힌 폴더 안인가. */
  public static boolean under(String path, List<String> first) {
    String p = path.replace('\\', '/').toLowerCase(Locale.ROOT);
    for (String dir : first) if (("/" + p).contains("/" + dir.toLowerCase(Locale.ROOT) + "/")) return true;
    return false;
  }

  /** 규칙 파일 하나에서 보낼 줄. 고른 적 없는 기본 자리에 파일이 없는 것은 알리지 않는다. */
  private static String section(Path file, int limit, List<String> notices) {
    if (!Files.exists(file) && !isChosen(file)) return "";
    String text;
    try {
      text = AiSource.read(file);
    }
    catch (IOException e) {
      notices.add("규칙 파일을 읽지 못해 빼고 묻습니다: " + file);
      return "";
    }
    String all = useful(text, Integer.MAX_VALUE);
    String sent = useful(text, limit);
    if (sent.length() < all.length()) {
      notices.add(String.format("규칙 파일이 길어 앞 %,d자만 보냅니다(전체 %,d자): %s", sent.length(), all.length(), file));
    }
    return sent;
  }

  /** # 줄 · 빈 줄 · 「-」 만 있는 줄을 빼고 limit 글자까지. */
  static String useful(String text, int limit) {
    StringBuilder b = new StringBuilder();
    for (String line : text.split("\r?\n")) {
      String t = line.strip();
      if (t.isEmpty() || t.startsWith("#") || t.equals("-")) continue;
      if (b.length() + t.length() + 1 > limit) break;
      b.append(t).append('\n');
    }
    return b.toString();
  }
}
