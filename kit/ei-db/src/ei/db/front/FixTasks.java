package ei.db.front;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 길게 적은 고칠 내용을 할 일마다 나눈다: 줄 · 번호 목록 · 문장 · 「…넣고, …보이고」 처럼 이어 적은 말. IntelliJ 클래스를 쓰지 않는다.
 */
public final class FixTasks {
  private FixTasks() {}

  /** 할 일 하나. follows 면 앞 할 일에 이어 적은 말이라(「목록에도 보이고」) 필드 이름이 없으면 앞 할 일의 것이다. */
  public record Task(String text, boolean follows) {}

  /** 이보다 많으면 나머지는 마지막 할 일에 붙인다. */
  static final int MAX_TASKS = 12;

  private static final Pattern BULLET = Pattern.compile("^\\s*(?:\\(?\\d{1,2}[.)]|[①-⑳]|[-*•·▶■□○●✓]|\\[[ xX]?])\\s+");
  /** 「주문 화면 수정:」 처럼 아래 목록의 제목인 줄. */
  private static final Pattern TITLE = Pattern.compile(".*[:：]\\s*$|^\\s*(?:#{1,6}\\s|\\[[^\\]]*]\\s*$).*");
  private static final Pattern SENTENCE = Pattern.compile("(?<=[가-힣)」'\"][.!?])\\s+|\\s*[;；]\\s*|\\s+(?:그리고|그 다음에?|그다음에?)\\s+");
  /**
   * 할 일을 잇는 「…고」. 「재고 · 입고 · 창고 · 광고」 같은 명사를 자르지 않게 동사로 끝나는 것만, 「넣고 싶어 · 저장하고 나면」 은 빼고.
   * 「이름하고 이메일」 의 「하고」 는 「와」 라서 {@link #DO} 로 거른다.
   */
  private static final Pattern AND = Pattern.compile("(?<=(?:하|되|시키|넣|빼|보이|보여주|나오|고치|바꾸|지우|만들|막|띄우|열|닫|옮기|맞추|늘리|줄이|없애|남기|받|부르|합치|나누)고)(?:\\s*,\\s*|\\s+)(?!싶|나서|나면|있|난 |나 |계시|말고)");
  /** 「…하고」 가 동작인가: 저장하고 · 필수로 하고 · 형식을 통일하고. */
  private static final Pattern DO = Pattern.compile("(?:\\s|저장|추가|수정|삭제|조회|표시|검색|등록|변경|적용|확인|제거|출력|입력|노출|정렬|처리|전송|연동|계산|체크|검증|생성|다운로드|업로드|발송|호출|이동|선택|반영|복사|활성화|제외|포함|설정|초기화|취소|승인|합산|가능|불가)하고$|[을를]\\s.*하고$");

  /** 앞 할 일의 필드를 가리키는 말. */
  private static final Pattern SAME = Pattern.compile("(?:에도|에서도|도 같이|도 함께)(?:\\s|$)|^(?:그|이) (?:값|필드|칼럼|항목)|해당 (?:값|필드|칼럼|항목)");

  private static final Pattern WORDS = Pattern.compile("\\S\\s+\\S");

  public static List<Task> split(String request) {
    List<Task> out = new ArrayList<>();
    String[] lines = request.split("\\R");
    boolean list = false;
    for (String l : lines) list |= BULLET.matcher(l).find();
    for (String line : lines) {
      Matcher b = BULLET.matcher(line);
      boolean bullet = b.find();
      String text = (bullet ? line.substring(b.end()) : line).trim();
      if (text.isEmpty() || !bullet && TITLE.matcher(line).matches()) continue;
      // 번호 목록 앞뒤의 줄글과 들여 쓴 설명 줄은 앞 할 일의 설명이다.
      if (list && !bullet && !out.isEmpty()) {
        join(out, text);
        continue;
      }
      boolean first = true;
      boolean lone = false;
      for (String sentence : SENTENCE.split(text)) {
        for (String part : parts(sentence)) {
          String p = part.replaceAll("^[,\\s]+|[,\\s]+$", "");
          if (p.isEmpty()) continue;
          // 「저장하고」 처럼 한 낱말뿐인 토막은 할 일이 아니라 옆의 것에 붙인다.
          boolean bare = !WORDS.matcher(p).find();
          if (out.size() >= MAX_TASKS || !first && (bare || lone)) join(out, p);
          else out.add(new Task(p, !first || SAME.matcher(p).find()));
          lone = first && bare;
          first = false;
        }
      }
    }
    return out;
  }

  private static List<String> parts(String sentence) {
    List<String> out = new ArrayList<>();
    int from = 0;
    Matcher m = AND.matcher(sentence);
    while (m.find()) {
      String part = sentence.substring(from, m.start());
      if (part.endsWith("하고") && !DO.matcher(part).find()) continue;
      out.add(part);
      from = m.end();
    }
    out.add(sentence.substring(from));
    return out;
  }

  private static void join(List<Task> out, String more) {
    Task last = out.remove(out.size() - 1);
    out.add(new Task(last.text() + " " + more, last.follows()));
  }
}
