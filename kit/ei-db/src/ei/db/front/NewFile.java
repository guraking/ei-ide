package ei.db.front;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 「새로 만들기」 로 만들 파일 하나와, 그 파일을 AI 에게 고치게 묻는 글. path 는 화면에 보이는 새 경로, text 는 지금까지의 글. IntelliJ 클래스를 쓰지 않는다. */
public record NewFile(String path, String text) {
  /** 앞에서 만든 파일들의 글자 수(모두 · 한 파일). 노트북에서 읽는 시간이 이 길이에 비례한다. */
  static final int BEFORE_TOTAL = 24_000;
  static final int BEFORE_ONE = 8_000;
  /** 이보다 긴 파일은 AI 에게 맡기지 않는다(엔진이 한 번에 읽는 길이). */
  public static final int MAX_FILE = 60_000;

  private static final String SYSTEM = """
      너는 웹 프로젝트의 소스를 잘 아는 개발자다. 비슷한 기능의 소스를 복사해 이름만 바꾼 파일을 [요청] 에 맞게 고친다. 한 번에 [이번 파일] 하나만 고친다.
      규칙:
      - 지금 글의 구조 · 어노테이션 · 들여쓰기 · 주석 모양을 그대로 따른다.
      - 요청에 없는 본보기의 필드 · 쿼리 칼럼 · 화면 항목은 지우고, 요청에 있는 것을 넣는다.
      - 이력 남기기 · 권한 확인 · 에러 처리처럼 본보기가 하는 일은 요청에 빼라고 적은 것만 뺀다.
      - 테이블 · 칼럼 · 필드 이름은 요청에 적힌 것과 [앞에서 만든 파일] 에 있는 것을 그대로 쓴다. 앞 파일의 필드를 빠뜨리지 않는다.
      - [테이블] 은 DB 에서 읽은 실제 테이블이다. 있으면 SQL 의 테이블 · 칼럼은 거기 있는 이름만 쓰고, 필드 타입도 칼럼 타입에 맞춘다. 요청에 적은 칼럼이 거기 없으면 같은 뜻의 칼럼 이름을 쓴다.
      - SELECT 의 칼럼 이름이 자바 필드와 다르면 필드에 맞는 별칭을 붙인다(필드가 carNumber 면 A.CAR_NO AS CAR_NUMBER).
      - [앞에서 만든 파일] 에 있는 메서드 · 클래스 이름은 바꾸지 않는다.
      - [실제 메서드] 에 적힌 클래스에서는 거기 있는 메서드와 [앞에서 만든 파일] 에 있는 것만 부른다. [사용 예] 가 있으면 목록을 넘기는 방식까지 그대로 따른다.
      """ + AiEdits.FORMAT;

  private static final String READ_SPEC = """
      너는 화면 설계서를 읽고 개발할 내용을 글로 옮겨 적는다.
      규칙:
      - 그림에 보이는 것만 적는다. 화면 항목 · 테이블 · 칼럼 · 코드값은 그림의 글자 그대로 쓴다.
      - 표는 제목 줄(No · 항목명 · 타입)이 아니라 그 아래 줄마다 있는 항목을 하나도 빠뜨리지 않고 옮긴다.
      - 검색 조건 · 목록 · 입력은 그림에 그 영역이 따로 보일 때만 적는다. 목록에 있는 항목을 검색 조건으로 옮겨 적지 않는다.
      - 흐리거나 잘려 확실하지 않은 이름 뒤에는 (확인 필요) 를 붙인다. 지어내지 않는다.
      - 아래 꼴로만 쓴다. 그림에 없는 줄은 통째로 뺀다(화면 이름이 안 보이면 「화면:」 줄도). 인사 · 설명 · 마크다운은 쓰지 않는다.
      화면: 화면 이름과 하는 일
      검색 조건: 항목(칼럼), …
      목록: 항목(칼럼), …
      입력 · 저장: 항목(칼럼, 타입 · 길이, 필수), …
      버튼: 버튼 이름 - 하는 일
      테이블: 테이블 이름(칼럼, …)
      규칙: 검증 · 계산 · 코드값 · 권한
      """;

  private static final String READ_FIX = """
      너는 수정 요청 캡처(메일 · 메신저 · 표 · 화면에 적은 표시 · 설계서)를 읽고 고칠 내용을 글로 옮겨 적는다.
      규칙:
      - 그림에 보이는 것만 적는다. 화면 항목 · 테이블 · 칼럼 · 코드값은 그림의 글자 그대로 쓴다.
      - 할 일마다 번호를 붙여 한 줄로 적는다(1. … 2. …). 인사 · 보낸 사람 · 날짜는 뺀다.
      - 화면 그림에 색 글씨 · 네모 · 화살표로 적은 말은 그것이 가리키는 항목 이름과 함께 적는다.
      - 표는 줄마다 있는 것을 하나도 빠뜨리지 않는다.
      - 흐리거나 잘려 확실하지 않은 이름 뒤에는 (확인 필요) 를 붙인다. 지어내지 않는다.
      - 번호 붙은 줄만 쓴다. 인사 · 설명 · 마크다운은 쓰지 않는다.
      """;

  /** 수정 요청 캡처를 「고칠 내용」 에 넣을 글로 바꾸게 묻는 글. */
  public static FixRank.Prompt fixSpec() { return new FixRank.Prompt(READ_FIX, "이 수정 요청을 글로 옮겨 줘."); }

  /** 설계서 캡처를 「만들 내용」 에 넣을 글로 바꾸게 묻는 글. */
  public static FixRank.Prompt spec() { return new FixRank.Prompt(READ_SPEC, "이 설계서를 글로 옮겨 줘."); }

  /** 다른 클래스를 부르는 자바 필드(private LogMapper logMapper;). */
  private static final Pattern FIELD = Pattern.compile("(?m)^\\s*private\\s+(?:final\\s+)?([A-Z]\\w*)(?:<[^;=]*>)?\\s+(\\w+)\\s*;");

  /** 고치면서 빠진 자바 필드의 클래스들: 이력 남기기 · 외부 연동처럼 본보기가 하던 일이 사라졌는지 사용자가 보게 한다. 값만 담는 필드는 세지 않는다. */
  public static List<String> lost(String before, String after) {
    List<String> out = new ArrayList<>();
    Matcher m = FIELD.matcher(before);
    while (m.find()) {
      boolean called = before.contains(m.group(2) + ".");
      if (called && !after.contains(m.group(2) + ".")) out.add(m.group(1));
    }
    return out;
  }

  /**
   * 파일 하나를 묻는 글. 앞부분(요청 · 파일 목록 · 앞에서 만든 파일)은 파일마다 뒤로만 늘어나, 엔진이 앞에서 읽은 것을 다시 읽지 않는다.
   *
   * @param names  본보기 이름과 새 이름(Order → Delivery)
   * @param all    만들 파일들의 경로(만드는 차례)
   * @param tables DB 에서 읽은 테이블 설명(AiPrompt.schema). 없으면 빈 글
   * @param before 앞에서 만든 파일들
   */
  public static FixRank.Prompt prompt(String request, String names, String tables, List<String> all, List<NewFile> before, NewFile now) {
    StringBuilder b = new StringBuilder("[요청]\n").append(request.strip()).append("\n\n[이름]\n").append(names).append("\n\n").append(tables).append(tables.isEmpty() ? "" : "\n").append("[만들 파일]\n");
    for (String p : all) b.append("- ").append(p).append('\n');
    b.append("\n[앞에서 만든 파일]\n");
    before(b, before);
    b.append("[이번 파일]\n").append(now.path()).append("\n\n[지금 글]\n").append(now.text());
    return new FixRank.Prompt(SYSTEM, b.toString());
  }

  /** 앞 파일들을 한도 안에서 적는다. */
  static void before(StringBuilder b, List<NewFile> before) {
    int left = BEFORE_TOTAL;
    for (NewFile f : before) {
      String t = f.text().strip();
      if (t.length() > Math.min(left, BEFORE_ONE)) t = left < BEFORE_ONE / 4 ? "" : t.substring(0, Math.min(left, BEFORE_ONE)) + "\n…(줄임)";
      if (t.isEmpty()) continue;
      b.append("── ").append(f.path()).append(" ──\n").append(t).append("\n\n");
      left -= t.length();
    }
  }
}
