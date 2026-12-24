package ei.db.ai;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** 「AI 대화」 의 답이 없는 메서드 · 테이블 · 칼럼을 쓰면 Moa 가 한 번 더 물을 글. IntelliJ 클래스를 쓰지 않는다. */
public final class AiRetry {
  private AiRetry() {}

  /**
   * 다시 물을 글. 물을 것이 없으면 빈 글. asked(이번 · 앞 질문들)에 사용자가 직접 적은 이름은 새로 만들려는 것일 수 있어 짚지 않는다.
   * methods: 없는 메서드 이름들, methodLines: 같은 차례로 그 메서드와 실제 메서드를 적은 줄들, wrong: DB 에 없는 「테이블」 · 「테이블.칼럼」, columns: 그 테이블들의 실제 칼럼.
   */
  public static String ask(String asked, List<String> methods, List<String> methodLines, List<String> wrong, List<String> columns) {
    StringBuilder out = new StringBuilder();
    List<String> code = new ArrayList<>();
    for (int i = 0; i < methods.size(); i++) if (!says(asked, methods.get(i))) code.add(methodLines.get(i));
    if (!code.isEmpty()) out.append("위 답이 부른 이 메서드는 소스에 없다.\n").append(String.join("\n", code)).append("\n\n");
    List<String> sql = new ArrayList<>();
    for (String w : wrong) if (!says(asked, w.substring(w.lastIndexOf('.') + 1))) sql.add(w);
    if (!sql.isEmpty()) {
      out.append("위 쿼리의 이 테이블 · 칼럼은 DB 에 없다: ").append(String.join(", ", sql)).append('\n');
      if (!columns.isEmpty()) out.append("실제 칼럼\n").append(String.join("\n", columns)).append('\n');
      out.append('\n');
    }
    if (out.isEmpty()) return "";
    return out.append("실제로 있는 것만 써서 틀린 메서드 · 쿼리를 통째로 다시 준다. 맞게 쓴 다른 부분은 다시 쓰지 않는다.").toString();
  }

  private static boolean says(String question, String name) {
    return Pattern.compile("(?<![A-Z0-9_])" + Pattern.quote(name.toUpperCase(Locale.ROOT)) + "(?![A-Z0-9_])").matcher(question.toUpperCase(Locale.ROOT)).find();
  }
}
