package ei.db.ai;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 점검: 같은 에러가 날 수 있는 쿼리를 찾기 · 메모 · 판정이 하나도 놓치지 않는가(main 으로 돌린다). */
public final class AiDigCheck {
  private static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }

  private static void eq(Object a, Object b, String what) { check(a.equals(b), what + "\n  나옴 " + a + "\n  기대 " + b); }

  /** 어디에나 있는 칼럼이 든 파일 수. */
  private static final int EVERYWHERE = 45;
  private static final String QUESTION = "품목을 지웠다가 다시 넣고 들어가면 ORA-01427 에러 나";

  public static void main(String[] args) throws IOException {
    Path root = Files.createTempDirectory("ai-dig");
    // 값 하나를 쓰는 자리에 여러 줄이 나올 수 있는 쿼리 셋: 비교 뒤 · SELECT 목록 · 조인한 조회 안. 모두 SELECT 와 FROM 이 다른 줄이다.
    put(root, "api/ScheduleMapper.xml", """
      <mapper namespace="a.ScheduleMapper">
      <select id="getScheduleList">
        SELECT T.ID
          FROM TB_SCHEDULE T
         WHERE T.REV = (SELECT p.REV
                          FROM TB_PIECE p
                         WHERE p.PIECE_NO = T.PIECE_NO
                           AND p.LATEST = 1)
      </select>
      <select id="getScheduleMax">
        SELECT (SELECT MAX(p.REV)
                  FROM TB_PIECE p) AS REV
             , (SELECT NVL(MAX(p.REV), 0)
                  FROM TB_PIECE p) AS REV2
          FROM TB_SCHEDULE
      </select>
      </mapper>
      """);
    put(root, "api/CouncilMapper.xml", """
      <mapper namespace="a.CouncilMapper">
      <select id="getMeetingPart">
        SELECT S.ID
             , (SELECT DISTINCT NP.USER_ID
                  FROM TB_PIECE NP, TB_PIECE_LINK NL
                 WHERE NP.ID = NL.PIECE_ID) AS USER_ID
          FROM TB_COUNCIL S, (SELECT X.ID
                                FROM TB_PIECE X) Y
         WHERE S.ID IN (SELECT Z.ID
                          FROM TB_PIECE Z)
           AND EXISTS (SELECT 1
                         FROM TB_PIECE)
      </select>
      <insert id="copyPiece">
        INSERT INTO TB_PIECE
        (SELECT * FROM TB_PIECE)
      </insert>
      </mapper>
      """);
    put(root, "api/EvalMapper.xml", """
      <mapper namespace="a.EvalMapper">
      <select id="getEvalSet">
        SELECT A.ID FROM TB_SUPPLIER A
         WHERE 1 = 1
           /* (SELECT x FROM TB_PIECE) */
           AND A.ID = (SELECT q.SUPPLIER_ID
                         FROM TB_PIECE q
                        WHERE q.PIECE_NO = #{pieceNo})
      </select>
      <select id="getOther">
        SELECT (SELECT W.NAME
                  FROM TB_WH W) FROM DUAL
      </select>
      </mapper>
      """);
    for (int k = 0; k < EVERYWHERE; k++) put(root, "web/Etc" + k + ".vue", "<template>\n{{ PIECE_NO }}\n</template>\n" + (k == 0 ? "<!-- PIECE_NO -->\n".repeat(20) : ""));
    AiSource s = new AiSource(List.of(root));
    s.refresh(() -> false, x -> {});
    AiCuts.drain();
    search(s);
    suspects(s);
    memo(s);
    judge(s);
    tail();
    System.out.println("AiDigCheck ok");
  }

  private static void put(Path root, String path, String text) throws IOException {
    Files.createDirectories(root.resolve(path).getParent());
    Files.writeString(root.resolve(path), text);
  }

  /** 정규식의 「.*」 가 쿼리 하나 안에서 줄을 넘어가고, 찾은 것은 모두 적거나 이름을 알린다. */
  private static void search(AiSource s) {
    String wide = s.lines("\\(SELECT.*FROM TB_PIECE", 14_000, List.of());
    for (String want : List.of("ScheduleMapper.xml\n", "CouncilMapper.xml\n", "EvalMapper.xml\n", "[getScheduleList]", "[getMeetingPart]", "[getEvalSet]")) check(wide.contains(want), "여러 줄에 걸친 검색: " + want + "\n" + wide);
    check(wide.contains("6~7 [getEvalSet]"), "여러 줄이면 줄 범위\n" + wide);
    check(!wide.contains("[getOther]"), "다른 테이블의 쿼리까지 넘어가지 않는다\n" + wide);
    check(s.lines("(SELECT .*FROM TB_PIECE", 14_000, List.of()).contains("[getEvalSet]"), "괄호를 글자로 적은 정규식도 같다");
    check(s.lines("FROM TB_COUNCIL.*FROM TB_SUPPLIER", 14_000, List.of()).isEmpty(), "파일 · 쿼리를 넘어가지 않는다");
    check(s.lines("(a|b)+.*(x+x+)+y", 14_000, List.of()) != null, "오래 걸리는 정규식도 끝난다");
    String all = s.lines("PIECE_NO", 14_000, List.of());
    check(all.startsWith("모두 " + (EVERYWHERE + 2) + "개 파일 ") && !all.contains("글을 적지 않은"), "자리가 되면 모두 글로 적는다\n" + all);
    AiCuts.drain();
    String some = s.lines("PIECE_NO", 1_800, List.of());
    check(some.contains("글을 적지 않은 20곳: 4, 5") && some.contains("web/Etc9.vue") && !some.contains("개 더 있다"), "모자라면 모든 파일을 고르게 줄이고 줄 번호를 알린다\n" + some);
    String few = s.lines("PIECE_NO", 600, List.of());
    check(few.contains("개 더 있다") && few.contains("web/Etc9.vue 1곳") && few.length() < 3_000, "그래도 모자라면 파일 이름을 알린다\n" + few);
    check(AiCuts.drain().size() >= 2, "못 적은 것은 기록한다");
    check(s.spread("PIECE_NO") > 40 && s.spread("TB_PIECE") == 3 && s.spread("없는이름X") == 0, "이름이 든 파일 수 " + s.spread("PIECE_NO") + " " + s.spread("TB_PIECE"));
    eq(AiDig.alike("원인: PIECE_NO 만 보고 TB_PIECE 를 읽는다. TB_NOWHERE 는 없다", Set.of(), s::spread), List.of("TB_PIECE"), "드문 이름이 있으면 흔한 이름은 찾아 주지 않는다");
    eq(AiDig.alike("원인: PIECE_NO", Set.of(), s::spread), List.of("PIECE_NO"), "흔한 이름뿐이면 그것이라도");
  }

  /** 같은 에러가 날 수 있는 자리: 집계 · IN · EXISTS · FROM 절의 조회 · 주석 · 다른 테이블은 빠진다. */
  private static void suspects(AiSource s) {
    List<String> found = new ArrayList<>();
    for (AiSuspects.Suspect x : AiSuspects.of(s, QUESTION, "원인: TB_PIECE 에 지운 행이 남는다", List.of())) found.add(x.id());
    eq(Set.copyOf(found), Set.of("getScheduleList", "getMeetingPart", "getEvalSet"), "의심 쿼리 " + found);
    eq(found.size(), 3, "쿼리마다 하나 " + found);
    eq(AiSuspects.of(s, QUESTION, "원인: EvalMapper.getEvalSet 이 여러 줄을 읽는다", List.of()).size(), 3, "테이블을 적지 않았으면 적은 쿼리의 테이블로");
    eq(AiSuspects.of(s, "목록이 안 나와", "TB_PIECE", List.of()), List.of(), "에러 번호가 없으면 없다");
    eq(AiSuspects.of(s, "ORA-00001 떠", "TB_PIECE 에 두 번 넣는다", List.of()).stream().map(AiSuspects.Suspect::id).toList(), List.of("copyPiece"), "넣는 문장");
    check(AiSuspects.error("ORA-01427").test("SELECT (SELECT MAX(A) FROM T GROUP BY B) FROM X") && !AiSuspects.error("01427 에러").test("SELECT (SELECT MAX(A) FROM T) FROM X"), "묶어서 집계하면 여러 줄이다");
  }

  /** 「다음에 볼 곳」 은 읽거나 까닭을 적어야 지워지고, 메모를 고쳐 써도 남는다. */
  private static void memo(AiSource s) {
    AiNote n = new AiNote("q");
    n.rewrite("## 확인한 사실\n- a\n## 상관없는 것\n(없음)\n## 다음에 볼 곳\n- EvalMapper.getEvalSet 도 같은 모양인지\n- CouncilMapper.xml");
    n.follow(s, List.of(), n.text());
    n.rewrite("## 확인한 사실\n- 다른 것을 확인했다\n## 상관없는 것\n(없음)\n## 다음에 볼 곳\n(없음)");
    n.follow(s, List.of(), n.text());
    check(n.waiting() == 2 && n.text().contains("EvalMapper") && n.judging().contains("CouncilMapper.xml"), "고쳐 쓴 메모에서 빠져도 남는다\n" + n.text());
    n.follow(s, List.of(), "## 상관없는 것\n- CouncilMapper.xml\n");
    eq(n.waiting(), 2, "까닭이 없으면 지우지 않는다");
    n.follow(s, List.of(), "## 상관없는 것\n- CouncilMapper.xml: 회의 화면은 이 테이블을 쓰지 않는다\n");
    eq(n.waiting(), 1, "까닭을 적으면 지운다");
    n.sent("── api/EvalMapper.xml ──\n(전체 20줄 가운데 1~20줄. 왼쪽 숫자는 줄 번호다)\n");
    eq(n.waiting(), 0, "읽으면 지운다");
    n.follow(s, List.of(), "## 다음에 볼 곳\n- EvalMapper.xml 5~9\n- EvalMapper.xml\n- ScheduleMapper.xml\n");
    n.sent("── web/Etc1.vue ──\n(전체 90줄 가운데 1~20줄. 왼쪽 숫자는 줄 번호다)\n");
    n.follow(s, List.of(), "## 다음에 볼 곳\n- Etc1.vue 5~20\n- Etc1.vue 30~40\n");
    check(n.waiting() == 2 && n.known("EvalMapper.xml:1~500") && n.known("EvalMapper.xml"), "이미 읽은 줄은 더하지 않는다\n" + n.text());
    n.cleared(List.of("web/x.vue", "p/api/EvalMapper.xml"));
    check(!n.known("EvalMapper.xml:1~5"), "대화에서 뺀 파일은 읽었다고 하지 않는다");
    eq(AiDig.heads("## 원인\n- a\n\n**고칠 곳:**\n- b\n원인을 찾았다"), "원인:\n- a\n\n고칠 곳:\n- b\n원인을 찾았다", "제목으로 적은 원인");
    // note 도구에 제목까지 적어도 그 절로 읽고, 고쳐 쓴 메모에서 빠져도 남는다.
    AiNote t = new AiNote("q");
    t.said(AiDig.said(List.of(new AiChat.Call("note", Map.of("text", "## 확인한 사실\n- A.java 는 하나만 본다\n\n## 다음에 볼 곳\n- CouncilMapper.xml getMeetingPart 도 같은지")))));
    check(t.found().contains("## 확인한 사실\n- A.java") && t.found().contains("\n## 다음에 볼 곳\n- CouncilMapper.xml") && !t.found().contains("- ##"), "메모의 제목\n" + t.found());
    t.follow(s, List.of(), t.found());
    t.rewrite("## 확인한 사실\n- A.java 는 하나만 본다");
    eq(t.waiting(), 1, "note 도구로 적은 곳도 읽어야 지워진다");
  }

  private static void judge(AiSource s) {
    AiNote n = new AiNote(QUESTION);
    n.said("메모: 확인 안 됨: 저장할 때 REV 가 바뀌는지\n원인: TB_PIECE 를 번호만으로 읽는다\n고칠 곳: ScheduleMapper.getScheduleList 에 상태 조건");
    n.doubt(AiSuspects.of(s, QUESTION, n.found(), List.of()));
    eq(n.waiting(), 4, "의심 셋과 확인 안 됨 하나\n" + n.text());
    String ask = n.judging();
    check(ask.contains("FROM TB_PIECE NP") && ask.contains("getEvalSet") && ask.contains("REV 가 바뀌는지"), "소스와 같이 묻는다\n" + ask);
    int council = no(ask, "getMeetingPart");
    int schedule = no(ask, "getScheduleList");
    int eval = no(ask, "getEvalSet");
    String said = AiDig.said(List.of(new AiChat.Call("judge", Map.of("items", List.of(
      Map.of("no", (long)council, "verdict", "맞음", "reason", "상태를 보지 않는다"),
      Map.of("no", (long)schedule, "verdict", "맞음", "reason", "LATEST 만 본다"),
      Map.of("no", (long)eval, "verdict", "아님", "reason", ""))))));
    n.said(said);
    eq(n.waiting(), 2, "까닭 없는 아님은 받지 않는다\n" + said);
    n.said("- 판정 " + eval + ": **모름** — 데이터를 봐야 안다");
    eq(n.waiting(), 1, "글로 적은 판정");
    String more = n.forgotten("원인: x\n고칠 곳: ScheduleMapper.getScheduleList");
    check(more.startsWith("- CouncilMapper.getMeetingPart") && !more.contains("getScheduleList"), "고칠 곳에 빠진 자리\n" + more);
    eq(AiDig.places("고칠 곳:\n" + more).get(0), "CouncilMapper.getMeetingPart", "빠진 자리는 고칠 곳으로 읽힌다");
    String left = n.left("ScheduleMapper 의 getScheduleList 를 고쳤다", "", true);
    check(left.contains("## 확인 안 된 것\n") && left.contains("getEvalSet") && left.contains("데이터를 봐야 안다") && left.contains("REV 가 바뀌는지") && left.contains("고친 코드가 없음") && left.contains("getMeetingPart") && !left.contains("getScheduleList"), "답 끝에 남는 것\n" + left);
    check(!n.left("getMeetingPart getScheduleList", "", true).contains("고친 코드가 없음"), "고친 자리는 남지 않는다");
    // 처음 답이 고치지 않는 까닭을 적었는데 다시 쓴 답에서 그 줄이 빠졌으면 까닭을 보인다.
    String spared = n.left("### ScheduleMapper.xml\ngetScheduleList", "## 고칠 곳\n- getMeetingPart\n\n- getMeetingPart: 한 줄만 온다.\n", true);
    check(spared.contains("다시 보고 고치지 않은 곳: getMeetingPart: 한 줄만 온다.") && !spared.contains("고친 코드가 없음"), "고치지 않는 까닭\n" + spared);
    AiNote u = new AiNote("q");
    u.unread("a/ScheduleMapper.xml", "같은 서브쿼리가 있는지");
    check(u.left("", "", true).contains("아직 읽지 않은 파일"), "읽지 않은 파일");
    eq(u.left("### ScheduleMapper.xml\n```xml\n```", "", true), "", "답이 고친 파일은 읽지 않은 파일이 아니다");
    // 「고칠 곳」 에 이름만 늘어놓고 코드를 빠뜨린 자리는 고친 것이 아니다.
    eq(n.missed("## 고칠 곳\n\n- CouncilMapper.xml getMeetingPart\n- ScheduleMapper.xml getScheduleList\n\n`getScheduleList`: 한 줄만\n").size(), 1, "이름만 적은 자리");
    eq(n.missed("## 원인\n- getMeetingPart 와 getScheduleList 가 여러 줄을 읽는다\n\n## 고칠 곳\n- ScheduleMapper.xml\n\n`getScheduleList`: 한 줄만\n").size(), 1, "원인에만 적은 자리");
    eq(n.missed("- getMeetingPart: 막아 주는 조건이 있다.\n`getScheduleList`: 한 줄만\n").size(), 0, "까닭을 적은 자리");
    String list = n.listed("## 고칠 곳\n- ScheduleMapper.xml getScheduleList\n\n`getScheduleList`: 한 줄만\n", "<<<<<<< SEARCH\n" + ask.substring(ask.indexOf("getMeetingPart")).lines().skip(1).findFirst().orElse("") + "\n=======\n");
    check(list.matches("(?s)## 고칠 곳\n- ScheduleMapper.xml getScheduleList\n- CouncilMapper.xml.*getMeetingPart.*\n\n`getScheduleList`: 한 줄만\n"), "이어서 고친 자리도 고칠 곳에 적는다\n" + list);
    n.rewrite("## 확인한 사실\n- 새로 씀");
    check(n.text().contains("## 판정") && n.text().contains("상태를 보지 않는다"), "메모를 고쳐 써도 판정은 남는다");
    eq(new AiNote("q").left("", "", true), "", "남은 것이 없으면 빈 글");
  }

  /** ask 에서 name 이 적힌 줄의 번호. */
  private static int no(String ask, String name) {
    for (String line : ask.split("\n")) if (line.contains("[" + name + "]")) return Integer.parseInt(line.substring(0, line.indexOf('.')));
    throw new AssertionError(name + " 이 없음\n" + ask);
  }

  /** 정리한 뒤에도 맨 뒤에 주고받은 글은 그대로 둔다. */
  private static void tail() {
    List<AiChat.Message> all = new ArrayList<>(List.of(AiChat.Message.system("s"), AiChat.Message.user("질문")));
    for (int k = 0; k < 5; k++) {
      all.add(AiChat.Message.assistant("답" + k));
      all.add(AiChat.Message.more("소스" + k + "x".repeat(1_000)));
    }
    all.add(AiChat.Message.assistant("답5"));
    List<AiChat.Message> tail = AiDig.tail(all, 1, 8 * 2_100);
    eq(tail.size(), 5, "자리의 몫만큼 짝으로");
    check(tail.get(0).content().equals("답3") && tail.get(4).content().equals("답5"), "맨 뒤부터");
    eq(AiDig.tail(all, 1, 10_000_000).size(), 11, "처음 질문은 넣지 않는다");
    eq(AiDig.tail(all, 1, 80).size(), 1, "자리가 없어도 마지막 답은 남는다");
  }
}
