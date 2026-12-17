package ei.db.ai;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 규칙 파일: AI 에게 매번 질문 앞에 같이 보내는 회사 · 프로젝트 규칙.
 * 공통은 ~/.moa-ai/규칙.md, 프로젝트는 <프로젝트 폴더>/.moa-ai/규칙.md(있을 때만). 틀 그대로(제목 · 빈 「- 」 줄뿐)면 보내지 않는다.
 */
public final class AiRules {
  private AiRules() {}

  public static final String FILE = "규칙.md";
  public static final String DIR = ".moa-ai";
  /** 규칙 파일 하나에서 보내는 글 길이(글자). 길면 엔진 글 칸을 먹으므로 자른다. */
  public static final int LIMIT = 6_000;

  public static final String TEMPLATE = """
    # AI 에게 매번 같이 보내는 규칙
    # 「- 」 뒤에 한 줄씩 적습니다. 비어 있는 줄 · # 로 시작하는 줄은 보내지 않습니다.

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

  public static Path common() {
    return AiEngine.stateDir().resolve(FILE);
  }

  public static Path project(Path root) {
    return root.resolve(DIR).resolve(FILE);
  }

  /** 파일이 없으면 틀을 써 두고 그 경로를 돌려준다. */
  public static Path ensure(Path file) throws IOException {
    if (!Files.exists(file)) {
      Files.createDirectories(file.getParent());
      Files.writeString(file, TEMPLATE, StandardCharsets.UTF_8);
    }
    return file;
  }

  /** 시스템 글에 붙일 규칙. 보낼 줄이 없으면 빈 글. projectRoot 는 없어도 된다(null). */
  public static String text(Path projectRoot) {
    StringBuilder b = new StringBuilder();
    String common = useful(readQuietly(common()));
    if (!common.isEmpty()) b.append("[회사 공통 규칙]\n").append(common);
    if (projectRoot != null) {
      String own = useful(readQuietly(project(projectRoot)));
      if (!own.isEmpty()) b.append(b.isEmpty() ? "" : "\n").append("[이 프로젝트 규칙]\n").append(own);
    }
    return b.toString();
  }

  /** # 줄 · 빈 줄 · 「-」 만 있는 줄을 빼고 LIMIT 까지. */
  static String useful(String text) {
    StringBuilder b = new StringBuilder();
    for (String line : text.split("\r?\n")) {
      String t = line.strip();
      if (t.isEmpty() || t.startsWith("#") || t.equals("-")) continue;
      if (b.length() + t.length() + 1 > LIMIT) break;
      b.append(t).append('\n');
    }
    return b.toString();
  }

  private static String readQuietly(Path file) {
    try {
      return Files.exists(file) ? AiSource.read(file) : "";
    }
    catch (IOException e) {
      return "";
    }
  }
}
