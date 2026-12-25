package ei.db.front;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;

/** 새로 만드는 화면 · 기능이 본뜰 비슷한 파일을 고른다. IntelliJ 클래스를 쓰지 않는다. */
public final class Samples {
  private Samples() {}

  /** 프로젝트의 파일 하나와 글자 수. */
  public record File(String path, int size) {}

  private static final Pattern SCREEN = Pattern.compile("(?i).*/(?:views?|pages?|screens?|jsp)/(?:.*/)?[^/]+\\.(?:vue|jsx|tsx|jsp)");
  private static final Pattern PART = Pattern.compile("(?i).*/(?:components?|common|commons|layouts?|error|errors|modals?|popups?|tests?|__tests__|include|includes|sample|samples)/.*|.*(?:Layout|Login|Error|NotFound|Popup|Modal|Dialog|Home|Dashboard|Test|\\.spec|\\.test)\\.\\w+");
  private static final Pattern CONTROLLER = Pattern.compile(".*/\\w+Controller\\.java");
  private static final Pattern NO_CONTROLLER = Pattern.compile("(?i).*/(?:test|common|commons|sample|error|auth|login)/.*|.*/(?:Abstract|Base|Common|Error|Login|Auth|Home|Main|File|Health)\\w*Controller\\.java");
  /** 질문의 말과, 그 일을 하는 화면 이름. */
  private static final List<Kind> KINDS = List.of(
    new Kind(Pattern.compile("상세"), Pattern.compile("(?i).*(?:Detail|Dtl|View|Info)\\.\\w+")),
    new Kind(Pattern.compile("등록|저장|입력|수정"), Pattern.compile("(?i).*(?:Form|Edit|Reg|Regist|Register|Create|Save|Write|Mng|Mgmt|Manage)\\.\\w+")),
    new Kind(Pattern.compile("조회|목록|관리|화면|기능"), Pattern.compile("(?i).*(?:List|Search|Mng|Mgmt|Manage|Management|Inquiry)\\.\\w+")));

  private record Kind(Pattern asked, Pattern name) {}

  /** 본뜨기 좋은 글자 수. 너무 짧으면 배울 것이 없고, 너무 길면 자리를 다 쓴다. */
  private static final int GOOD_SIZE = 6_000;
  private static final int LEAST = 300;
  private static final int MOST = 40_000;

  /** 화면 파일부터, 화면이 없으면 컨트롤러를 좋은 차례로. */
  public static List<String> best(List<File> files, String question, int limit) {
    List<File> all = new ArrayList<>();
    for (File f : files) if (SCREEN.matcher(f.path).matches() && !PART.matcher(f.path).matches() && fits(f)) all.add(f);
    if (all.isEmpty()) for (File f : files) if (CONTROLLER.matcher(f.path).matches() && !NO_CONTROLLER.matcher(f.path).matches() && fits(f)) all.add(f);
    all.sort(Comparator.comparingInt((File f) -> kind(f.path, question)).thenComparingInt(f -> Math.abs(f.size - GOOD_SIZE)).thenComparing(File::path));
    List<String> out = new ArrayList<>();
    for (File f : all.subList(0, Math.min(all.size(), limit))) out.add(f.path);
    return out;
  }

  private static boolean fits(File f) { return f.size >= LEAST && f.size <= MOST; }

  private static int kind(String path, String question) {
    int at = 0;
    for (Kind k : KINDS) {
      if (k.asked.matcher(question).find()) {
        if (k.name.matcher(path).matches()) return at;
        at++;
      }
    }
    return at;
  }
}
