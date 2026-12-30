package ei.db.ai;

import ei.db.front.AiEdits;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 점검: 파일 이름 없이 업무 말로 물은 질문에서, 모양이 다른 프로젝트마다 고칠 파일을 찾고 AI 가 고르게 하는 것(main 으로 돌린다). */
public final class AiWorkCheck {
  private static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }

  private static void eq(Object a, Object b, String what) { check(a.equals(b), what + "\n  나옴 " + a + "\n  기대 " + b); }

  private static Path root;

  private static void put(String path, String text) throws IOException {
    Path p = root.resolve(path);
    Files.createDirectories(p.getParent());
    Files.writeString(p, text);
  }

  private static AiSource index(String... roots) throws IOException {
    List<Path> all = new ArrayList<>();
    for (String r : roots) all.add(root.resolve(r));
    AiSource out = new AiSource(all);
    out.refresh(() -> false, t -> {});
    return out;
  }

  /** 찾은 파일 이름들을 맞는 차례로. */
  private static List<String> files(AiSource source, List<AiWork.Found> found) {
    List<String> out = new ArrayList<>();
    for (AiPick.File f : AiPick.files(source, found, Set.of(), 100)) out.add(f.path().getFileName().toString());
    return out;
  }

  private static void top(AiSource source, String question, int limit, String... want) {
    List<String> got = files(source, AiWork.find(source, question, 400));
    for (String w : want) check(got.contains(w) && got.indexOf(w) < limit, question + ": " + w + " 이(가) 앞 " + limit + "개에 없다: " + got);
  }

  public static void main(String[] args) throws Exception {
    eq(AiPick.plain("<!-- <div class=\"node-info\"> 문서분류 <strong class=\"info\" v-if=\"selectedNod"), "문서분류", "주석으로 막아 둔 태그는 설명에서 뺀다");
    eq(AiPick.plain("<!-- 양산 외주 PPAP 승인서 - 산출물 그리드 -->"), "양산 외주 PPAP 승인서 - 산출물 그리드", "주석 기호는 뺀다");
    AiNote memo = new AiNote("질문");
    memo.said("메모: - A.java 10, 조건이 반대");
    eq(memo.found().contains("- A.java 10, 조건이 반대") && !memo.found().contains("- - "), true, "메모 줄의 앞머리 표시는 한 번만");
    memo.rewrite("## 확인한 사실\n- A.java 10 조건이 반대\n- B.xml selectList 는 WH_CD 를 안 본다\n- C.vue 120 은 값을 그대로 넘긴다\n## 상관없는 것\n- D.java");
    memo.rewrite("메모 갱신:\n- 다음에 볼 곳: E.java");
    eq(memo.found().contains("B.xml selectList") && memo.found().contains("E.java"), true, "바뀐 것만 적은 메모는 덧붙인다");
    check(!memo.found().contains("메모 갱신"), "메모 머리말은 뺀다: " + memo.found());
    root = Files.createTempDirectory("ai-work");
    vueMapper();
    reactJpa();
    jsp();
    english();
    unnoted();
    picking();
    columns();
    said();
    shown();
  }

  /** 보낸 소스의 이름과 쓴 토큰. */
  private static void shown() {
    List<AiParts.Part> parts = new ArrayList<>();
    for (String p : List.of("w/view/new/Target.vue", "w/view/tab/Target.vue", "w/A.java", "x/tab/Target.vue")) parts.add(new AiParts.Part("[" + p + "]", Path.of(p).getFileName().toString(), Path.of(p), "글", Set.of(), AiParts.Rank.ASKED));
    eq(AiParts.labels(parts), List.of("new/Target.vue", "view/tab/Target.vue", "A.java", "x/tab/Target.vue"), "이름이 같은 파일의 폴더");
    List<AiChat.Message> msgs = List.of(AiChat.Message.system("가".repeat(10)), AiChat.Message.user("나".repeat(30)), AiChat.Message.user("다".repeat(60)));
    AiTokens t = AiTokens.of(Json.parse("{\"prompt_n\":200,\"cache_n\":800,\"predicted_n\":500}"), 2000, msgs, 1);
    eq(t, new AiTokens(2000, 100, 300, 600, 500), "나눈 토큰");
    check(t.percent() == 75 && t.level() == AiTokens.Level.WARM && AiTokens.of(Json.parse("{}"), 2000, msgs, 1) == null && new AiTokens(0, 1, 1, 1, 1).percent() == 0, "찬 정도");
  }

  /** Vue + MyBatis, 한국어 주석이 있는 프로젝트. */
  private static void vueMapper() throws IOException {
    for (int k = 0; k < 6; k++) {
      put("a/web/src/etc" + k + "/EtcList" + k + ".vue", "<!-- 기타 " + k + " 목록 -->\n<template><div>기타</div></template>\n");
      put("a/api/src/etc" + k + "/Etc" + k + "Mapper.xml", "<mapper>\n<!-- 기타 " + k + " 목록 조회 -->\n<select id=\"selectEtcList" + k + "\">SELECT 1 FROM TB_ETC" + k + "</select>\n</mapper>\n");
    }
    put("a/web/src/order/OrderList.vue", "<!-- 주문 목록 -->\n<template><h2>주문 목록</h2><Field label=\"창고\"/><Button>검색</Button></template>\n<script setup>\nconst search = () => api.getOrderList(cond);\n</script>\n");
    put("a/web/src/order/OrderDetail.vue", "<!-- 주문 상세 -->\n<template><h2>주문 상세</h2></template>\n<script setup>\n// 주문 삭제\nconst removeOrder = () => api.deleteOrder(id);\n</script>\n");
    put("a/api/src/order/OrderService.java", "public class OrderService {\n  /** 주문 삭제 */\n  public void deleteOrder(String id) { mapper.deleteOrder(id); }\n  /** 주문 목록 조회 */\n  public List<Order> getOrderList(Cond c) { return mapper.selectOrderList(c); }\n}\n");
    put("a/api/src/order/OrderMapper.xml", "<mapper>\n<!-- 주문 목록 조회 -->\n<select id=\"selectOrderList\">\nSELECT A.ORDER_NO, (SELECT B.WH_NAME FROM TB_WH B WHERE B.WH_CODE = A.WH_CODE) FROM TB_ORDER A\nWHERE A.WH_CODE = #{whCode} /* 창고 */\n</select>\n<!-- 주문 삭제 -->\n<delete id=\"deleteOrder\">DELETE FROM TB_ORDER WHERE ORDER_NO = #{id}</delete>\n</mapper>\n");
    put("a/api-common/src/task/TaskEventService.java", "public class TaskEventService { public void publish() { } }\n");
    put("a/api-common/src/task/MyTaskMapper.xml", "<mapper><select id=\"selectTask\">SELECT 1 FROM TB_TASK</select></mapper>\n");
    put("a/api-common/src/item/ItemEventService.java", "public class ItemEventService { private TaskEventService task; void go() { task.publish(); } }\n");
    put("a/web/src/task/TaskPopup.vue", "<!-- Task 팝업 -->\n<template>Task</template>\n");
    AiSource s = index("a/web", "a/api", "a/api-common");
    top(s, "주문 목록에서 창고로 검색하면 있는 것도 안 나와요", 4, "OrderList.vue", "OrderMapper.xml");
    top(s, "주문 삭제했는데 계속 남아 있어요", 4, "OrderDetail.vue", "OrderService.java", "OrderMapper.xml");
    eq(files(s, AiWork.find(s, "주문 목록 조회하면 ORA-01427 에러 나요", 400)), List.of("OrderMapper.xml"), "여러 줄이 나올 수 있는 쿼리만");

    // 말투가 달라도 같은 곳.
    for (String q : List.of("하나 주문 삭제했는데 검토좀 해줘", "주문삭제 확인좀", "아니 주문을 지웠는데 그대로야 봐줘", "주문 삭제 관련된 소스 전체 검토해줘")) top(s, q, 4, "OrderDetail.vue", "OrderService.java", "OrderMapper.xml");
    eq(files(s, AiWork.find(s, "주문 목록 01427 에러 떠", 400)), List.of("OrderMapper.xml"), "ORA 없이 적은 에러 번호");
    check(AiPick.wide("리비전 관련된 소스 전체 검토해줘") && AiPick.wide("관련 파일 다 봐줘") && !AiPick.wide("주문 목록 전체 건수가 달라") && !AiPick.wide("소스 다시 봐줘"), "다 보라는 말");

    // 「공통 …」 은 공통 소스 안에서만, 부르는 곳이 있는 입구부터.
    List<String> shared = files(s, AiWork.find(s, "공통 Task 기능 분석해줘", 400));
    eq(shared.get(0), "TaskEventService.java", "공통 기능의 입구");
    check(!shared.contains("TaskPopup.vue"), "공통 밖의 파일: " + shared);
    check(AiWork.scope(s, "주문 목록 고쳐줘").isEmpty() && AiWork.widens("다른 모듈도 봐줘") && !AiWork.widens("예제도 만들어줘"), "범위");
    check(AiWork.topical(s, "주문 화면도") && !AiWork.topical(s, "그러면 만들어 줄 수 있어?"), "업무 말이 있는가");

    // 글자 그대로 찾아 메서드째로.
    List<AiSource.Hit> hit = s.grep("WH_CODE = #{whCode}", 10_000, List.of(), Set.of());
    check(hit.size() == 1 && hit.get(0).text().contains("<select id=\"selectOrderList\">") && hit.get(0).text().contains("</select>"), "쿼리째로: " + hit);
    // 줄 검색: 파일 · 줄 번호 · 든 쿼리를 모두 알려 주고, 없으면 비었다.
    String lines = s.lines("WH_CODE = #{whCode}", 8_000, List.of());
    check(lines.contains(".xml\n") && java.util.regex.Pattern.compile("(?m)^  \\d+ \\[\\w+]  .*WH_CODE = #\\{whCode}").matcher(lines).find(), "줄 검색: " + lines);
    check(s.lines("없는 글자", 8_000, List.of()).isEmpty() && s.lines("", 8_000, List.of()).isEmpty(), "없는 글자의 줄 검색");
    check(s.lines("H_CODE", 8_000, List.of()).contains("WH_CODE"), "더 긴 이름의 한 토막으로 찾는 줄 검색");
    check(s.elsewhere("WH_CODE @ *.nothing", List.of()).contains(".xml") && s.elsewhere("WH_CODE", List.of()).isEmpty() && s.elsewhere("없는글자xyz @ *.nothing", List.of()).isEmpty(), "범위 안에 없으면 범위 밖의 파일을 알린다");
    String both = s.lines("없는글자xyz | WH_CODE = #{whCode}", 8_000, List.of());
    check(both.equals(lines) && s.lines("WH_CODE @ *.xml", 8_000, List.of()).contains(".xml\n") && s.lines("WH_CODE @ *.nothing", 8_000, List.of()).isEmpty() && !s.lines("WH_[A-Z]+ = #", 8_000, List.of()).isEmpty() && s.lines("arr[0] | (", 10, List.of()) != null, "OR · 파일 패턴 · 정규식 검색: " + both);
    check(s.lines("deleteOrder", 10, List.of()).contains("개 더 있다"), "자리가 모자라면 남은 파일 수를 알린다");
    check(ei.db.front.AiEdits.signed("- a\n+ b\n") && !ei.db.front.AiEdits.signed("- a\n- b\n") && !ei.db.front.AiEdits.signed("a\n+ b"), "바꿀 줄만 보인 코드");
    note();
    AiPick.File a = new AiPick.File(Path.of("/w/OrderMapper.xml"), "w/OrderMapper.xml", "", List.of(), 1);
    AiPick.File b = new AiPick.File(Path.of("/w/Order.java"), "w/Order.java", "", List.of(), 1);
    check(AiDig.kept(List.of(a), List.of(b, a), "원인: `OrderMapper.selectList` 의 조건").equals(List.of(a)), "답에 나온 파일만 남긴다");
    check(AiDig.kept(List.of(a), List.of(b), "모르겠다").equals(List.of(a, b)), "나온 것이 없으면 모두 남긴다");
    check(s.grep("없는 글자", 10_000, List.of(), Set.of()).isEmpty() && s.grep("deleteOrder", 10_000, List.of(root.resolve("a/web")), Set.of()).size() == 1, "없으면 없다고, 폴더 안에서만");
  }

  /** 찾는 동안 고쳐 쓰는 메모. */
  private static void note() {
    eq(AiLinks.brief("<li>app/src/main/A.java</li><a href=\"moa:app/src/main/A.java\"><code>app/src/main/A.java</code></a> x/y/B.vue z/w/B.vue src/C.js 1/2/3"), "<li>A.java</li><a href=\"moa:app/src/main/A.java\"><code>A.java</code></a> x/…/B.vue z/…/B.vue src/C.js 1/2/3", "긴 경로는 이름만, 같은 이름은 앞 폴더를 남긴다");
    eq(AiLines.folds(List.of(new int[] {10, 12}, new int[] {40, 41}), 60, 3, 4).stream().map(java.util.Arrays::toString).toList(), List.of("[1, 7]", "[15, 37]", "[44, 60]"), "안 바뀐 줄 접기");
    eq(AiLines.folds(List.of(new int[] {2, 3}), 8, 3, 4).size(), 0, "짧은 코드는 접지 않는다");
    eq(AiLines.folds(List.of(), 80, 3, 4).size(), 0, "바뀐 줄을 모르면 접지 않는다");
    AiNote asked = new AiNote("주문 삭제하면\nORA-01427");
    asked.rewrite("## 확인한 사실\n- A.java 10: 초기값이 빈 목록");
    asked.said("메모: A.java 10: 초기값이 빈 목록\n메모: B.vue 20: 버튼 조건");
    eq(asked.asking(), "## 확인한 사실\n- A.java 10: 초기값이 빈 목록\n\n## 새로 확인한 사실\n- B.vue 20: 버튼 조건", "묻는 답: 요청 글 없이, 같은 사실은 한 번만");
    eq(new AiNote("q").asking(), "", "찾은 것이 없으면 빈 글");
    // 자르는 곳은 남은 것의 이름을 알리고 기록을 남긴다.
    AiCuts.drain();
    StringBuilder longMapper = new StringBuilder("<mapper namespace=\"a.M\">\n");
    for (int k = 0; k < 60; k++) longMapper.append("<select id=\"selectVeryLongQueryName").append(k).append("\">\n  SELECT 1 FROM DUAL\n</select>\n");
    String map = AiLines.map(longMapper.append("</mapper>\n").toString(), "M.xml", 400);
    if (!map.contains("selectVeryLongQueryName59")) throw new AssertionError("파일 지도: 줄 범위를 못 적은 쿼리도 이름은 적는다\n" + map);
    AiNote read = new AiNote("q");
    read.sent("── M.xml ──\n<mapper namespace=\"a.M\">\n<select id=\"getA\">\n SELECT 1 FROM DUAL\n</select>\n<select id=\"getB\">\n SELECT 2 FROM DUAL\n</select>\n</mapper>\n");
    if (!read.text().contains("M.xml (전체 · 쿼리 · 메서드 2개: getA, getB)")) throw new AssertionError("메모: 통째로 읽은 파일의 쿼리 이름\n" + read.text());
    AiCuts.note("규칙 3개", "a.xml 의\n  2곳");
    eq(AiCuts.drain(), List.of("[규칙 3개] a.xml 의 2곳"), "기록 한 줄");
    eq(AiCuts.drain(), List.of(), "꺼낸 기록은 비운다");
    StringBuilder cand = new StringBuilder();
    AiPick.line(cand, new AiPick.File(Path.of("/w/M.xml"), "w/M.xml", "", List.of(), 1, List.of("getA", "getB")));
    if (!cand.toString().contains("그 밖의 쿼리 · 메서드: getA, getB")) throw new AssertionError("후보 줄: 나머지 이름\n" + cand);
    eq(AiLinks.listed(List.of("검색 「a|b」", "back/src/npp/NppPartMapper.xml", "back/src/npp/NppPartMapper.xml (23~102줄)", "back/src/A.java", "front/src/A.java", "검색 「a|b」", "검색 「c」")),
       "NppPartMapper.xml (2번)\nback/…/A.java\nfront/…/A.java\n\n검색 「a|b」 (2번)\n검색 「c」", "보낸 목록: 같은 파일은 한 줄에 횟수, 이름만, 검색은 따로");
    String whole = "a\n  void run() {\n\tint x = 1;\n    return;\n  }\nz\n";
    eq(AiLines.at(whole, "void run() {\n  int x = 1;\n  return;\n}"), 1, "조각이 원본에서 시작하는 줄: 들여쓰기는 보지 않는다");
    eq(AiLines.at("x\ny\nx\ny\n", "x\ny"), -1, "여러 곳이면 모른다");
    eq(AiLines.at(whole, ""), -1, "빈 조각은 모른다");
    // 고치기 전 4줄(원본 2~5줄)에서 둘째 줄을 두 줄로 바꿨다.
    eq(java.util.Arrays.toString(AiLines.numbers(List.of(new int[] {1, 2, 1, 3}), 5, 1)), "[2, 0, 0, 4, 5]", "고친 코드의 줄마다 원본 줄 번호, 새 줄은 0");
    eq(AiLines.first(List.of(new int[] {1, 2, 1, 3}), 1), 3, "처음 바뀌는 원본 줄");
    eq(java.util.Arrays.toString(AiLines.numbers(List.of(), 3, 9)), "[10, 11, 12]", "바뀐 것이 없으면 이어서 센다");
    check(!AiDig.conditional("개발 품목에 부품 삭제했다가 같은 부품 다시 추가하고 들어가면 에러 나. 고쳐줘"), "증상만 적은 글은 조건을 견주지 않는다");
    check(AiDig.conditional("목록이 하나일 때만 버튼을 숨겨줘") && AiDig.conditional("3번 추천대로") && AiDig.conditional("완료 상태는 제외하고 보여줘"), "조건을 적은 글은 견준다");
    check(AiDig.match("하나일 때만 숨겨줘").endsWith("사용자가 쓴 글:\n하나일 때만 숨겨줘\n"), "견주기 글에 사용자가 쓴 글을 싣는다");
    String wrote = "설명\n<<<<<<< SEARCH\n  a > 0,\n=======\n  a > 0 &&\n  list.length > 1,\n>>>>>>> REPLACE\n끝\n<<<<<<< SEARCH\nx\n=======\ny\n>>>>>>> REPLACE";
    String redo = "- 요청: 1개일 때만 숨김 / 코드: list.length > 1 / 다름: 0개일 때도 숨긴다\n- 요청: PL 유지 / 코드: new Set / 같음\n<<<<<<< SEARCH\n  a > 0,\n=======\n  a > 0 &&\n  list.length !== 1,\n>>>>>>> REPLACE";
    eq(AiDig.differs(redo), List.of("요청: 1개일 때만 숨김 / 코드: list.length > 1 / 다름: 0개일 때도 숨긴다"), "견준 답에서 다름 줄만");
    eq(AiDig.differs("- 요청: PL 유지 / 코드: new Set / 같음\n모두 같음"), List.of(), "다름이 없으면 빈 목록");
    String swap = ei.db.front.AiEdits.swapped(wrote, redo);
    check(swap.contains("list.length !== 1") && !swap.contains("list.length > 1") && swap.contains("\ny\n") && swap.startsWith("설명") && swap.indexOf("!== 1") < swap.indexOf("끝"), "SEARCH 가 같은 묶음만 그 자리에서 바뀐다");
    check(ei.db.front.AiEdits.swapped(wrote, "<<<<<<< SEARCH\nz\n=======\nw\n>>>>>>> REPLACE").endsWith(">>>>>>> REPLACE\n\n<<<<<<< SEARCH\nz\n=======\nw\n>>>>>>> REPLACE"), "같은 SEARCH 가 없는 묶음은 끝에 잇는다");
    check(AiDig.question("질문: 1) 버튼을 숨길까요? (추천: 1개만 숨김 — 여러 개일 때는 추가 PL 선정이 필요할 수 있음) 2) 범위는? (추천: 모두)").contains("   - 추천: 1개만 숨김\n   - 까닭: 여러 개일 때는 추가 PL 선정이 필요할 수 있음"), "추천 줄의 까닭은 아래 줄로");
    check(AiDig.question("질문: 1) 버튼을 숨길까요? (추천: 1개만 숨김 — 여러 개일 때는 추가 PL 선정이 필요할 수 있음) 2) 범위는? (추천: 모두)").contains("   - 추천: 모두"), "까닭이 없는 추천은 그대로");
    eq(AiNote.seen("## 확인한 사실\n- A.java: 초기값\n\n## 상관없는 것\n- B.java: 필드뿐\n\n## 다음에 볼 곳\n- C.vue 10~20\n\n## 찾은 원인\nPM 만 채운다"), "## 확인한 사실\n- A.java: 초기값\n\n## 찾은 원인\nPM 만 채운다", "답에 보이는 메모: 찾을 때만 쓰는 절은 뺀다");
    eq(AiNote.seen("## 확인한 사실\n- A.java: 초기값\n## 다음에 볼 곳\n(없음)"), "## 확인한 사실\n- A.java: 초기값", "끝에 있는 절도 뺀다");
    AiNote n = new AiNote("주문 삭제하면\nORA-01427");
    n.whole("api/A.java");
    n.candidate("w/api/A.java", "이미 읽은 것", Set.of());
    n.candidate("w/api/OrderMapper.xml", "주문", Set.of("selectOrderList"));
    n.candidate("w/api/B.java", "", Set.of());
    eq(n.unseen().stream().map(AiNote.Candidate::path).toList(), List.of("w/api/OrderMapper.xml", "w/api/B.java"), "읽은 파일은 후보가 아니다");
    check(n.text().contains("- w/api/OrderMapper.xml : 주문 selectOrderList\n- w/api/B.java\n"), "후보: " + n.text());
    n.sent("[보낸 소스]\n── api/OrderMapper.xml ──\n(전체 300줄 가운데 71~128줄. 왼쪽 숫자는 줄 번호다)\n71\ta\n\n── api/Big.java ──\nx\n[api/Big.java 전체 900줄] 못 받은 곳은\n");
    eq(n.unseen().stream().map(AiNote.Candidate::path).toList(), List.of("w/api/B.java"), "보낸 것은 후보에서 빠진다");
    check(n.known("OrderMapper.xml:71~128") && !n.known("OrderMapper.xml:71~130") && !n.known("OrderMapper.xml:120~260") && !n.known("OrderMapper.xml") && !n.known("Big.java") && !n.known("Order.list"), "이미 읽은 줄");
    n.cleared();
    check(!n.known("OrderMapper.xml:71~130"), "비운 뒤에는 한 번 더 볼 수 있다");
    n.sent("── api/OrderMapper.xml ──\n(전체 300줄 가운데 71~130줄. 왼쪽 숫자는 줄 번호다)\n");
    n.cleared();
    check(!n.known("OrderMapper.xml:71~128") && !n.known("OrderMapper.xml"), "비워서 지금 대화에 없는 자리는 몇 번이든 다시 보낸다");
    n.sent("── api/OrderMapper.xml ──\n(전체 300줄 가운데 71~130줄. 왼쪽 숫자는 줄 번호다)\n");
    check(n.known("OrderMapper.xml:75~130") && !n.known("OrderMapper.xml:75~135") && !n.known("OrderMapper.xml:120~260"), "한 줄이라도 안 보인 줄이 있으면 읽었다고 하지 않는다");
    eq(n.rest("OrderMapper.xml:120~260"), "OrderMapper.xml:131~260", "읽은 줄은 덜고 달라고 한다");
    eq(n.rest("OrderMapper.xml:140~260"), "OrderMapper.xml:140~260", "덜 것이 없으면 그대로");
    eq(AiDig.alike("원인: TB_ORDER_LINK 의 STATUS 를 안 보고 LATEST_REV 를 읽는다. getOrder() 가 TB_ORDER_LINK 를", Set.of("LATEST_REV"), x -> 1), List.of("TB_ORDER_LINK", "getOrder"), "원인에 적힌 이름");
    check(!n.shown().startsWith("# ") && AiDig.room(0, 120_000) == AiDig.read(120_000) && AiDig.room(106_000, 120_000) == AiDig.read(120_000) / 4 && AiDig.full(93_000, 10_000, 120_000) && !AiDig.full(91_000, 10_000, 120_000), "화면 메모 · 한 번에 보내는 길이");
    n.said("<think>메모: 생각</think>- **메모:** OrderMapper.xml 80줄 서브쿼리에 상태 조건이 없다\n필요: B");
    n.searched("ORDER_NO");
    check(n.text().contains("- OrderMapper.xml 80줄") && !n.text().contains("생각") && n.text().contains("(71~130줄)") && n.text().contains("# 주문 삭제하면 ORA-01427\n") && n.text().contains("- ORDER_NO"), n.text());
    n.rewrite("```md\n## 확인한 사실\n- 정리함\n```");
    check(n.text().contains("- 정리함") && !n.text().contains("80줄") && !n.text().contains("```"), "고쳐 쓴 메모: " + n.text());
    n.said("원인: 지운 행까지 읽는다\n고칠 곳: `OrderMapper.selectOrderList` 와 api/B.java 의 save");
    check(n.text().contains("## 찾은 원인\n원인: 지운 행까지"), n.text());
    n.rewrite("  ");
    check(n.text().contains("- 정리함"), "빈 글로는 바꾸지 않는다");
    eq(AiDig.places("원인: X.java\n고칠 곳: `OrderMapper.selectOrderList` 와 api/B.java 의 save, NppTrxService"), List.of("OrderMapper.selectOrderList", "api/B.java", "NppTrxService"), "고칠 곳의 이름");
    check(AiDig.question("질문: 창고가 없는 주문도 넣을까요? 추천: 뺀다\n질문: 지난 주문에도 적용할까요?").equals("\n1. 창고가 없는 주문도 넣을까요?\n   - 추천: 뺀다\n\n2. 지난 주문에도 적용할까요?"), "여러 개를 번호로 묻는 글");
    check(AiDig.question("메모: A.java 10줄 사실\n질문: 서버 로그의 ### SQL 줄이 있나요?").equals("서버 로그의 ### SQL 줄이 있나요?") && AiDig.question("[질문]\n부품 삭제\n원인: 없음").isEmpty(), "사용자에게 묻는 글");
    check(AiDig.asked(0, 400_000) == 133_333 && AiDig.asked(0, 120_000) == 40_000 && AiDig.asked(28_000, 128_991) > 2 * 16_223 && AiDig.asked(350_000, 400_000) == 10_000 && AiDig.asked(359_000, 400_000) == AiDig.read(400_000) / 4, "짚어 달라고 한 소스의 길이");
    eq(AiDig.facts("## 확인한 사실\n- A.java 10줄 save\n## 상관없는 것\n- B.java"), "- A.java 10줄 save", "메모의 확인한 사실 절");
    eq(AiDig.facts("## 다음에 볼 곳\n- C.java"), "", "확인한 사실이 없는 메모");
    eq(AiDig.question("질문: 1) 적용 범위는? (추천: 신규만. 저장값은 둔다) 2) 버튼을 숨기나? (추천: 숨김) 3) 이전 PM 은?"), "\n1. 적용 범위는?\n   - 추천: 신규만. 저장값은 둔다\n\n2. 버튼을 숨기나?\n   - 추천: 숨김\n\n3. 이전 PM 은?", "한 줄에 몰아 적은 질문은 번호마다 나눈다");
    eq(AiDig.question("질문: 버전 1.2 와 2.0 가운데 어느 쪽인가요?"), "버전 1.2 와 2.0 가운데 어느 쪽인가요?", "글 안의 숫자로는 나누지 않는다");
    check(AiDig.memo("## 확인한 사실\n(없음)") && !AiDig.memo("A.java 를 더 읽겠습니다."), "고쳐 쓴 메모에는 확인한 사실 절이 있어야 한다");
    eq(AiDig.wider("A.java:120~130"), "A.java:85~164", "좁은 줄 범위는 넓혀 읽는다");
    check(AiDig.wider("A.java:3~9").equals("A.java:1~80") && AiDig.wider("A.java:100~400").equals("A.java:100~400") && AiDig.wider("A.save").equals("A.save"), "넓힐 것이 없는 요청은 그대로");
    String loop = "같은 줄을 되풀이하는 모델이 쓴 글이다. 이 줄은 예순 글자를 넘기려고 일부러 길게 적었다. 그래서 한 번 더 길게 적는다. 끝.\n";
    check(AiRepeat.looping(loop.repeat(AiRepeat.TIMES)) && !AiRepeat.looping(loop.repeat(AiRepeat.TIMES - 1) + "다른 줄") && !AiRepeat.looping("-".repeat(50) + "\n짧은 글"), "같은 토막을 여섯 번 이으면 되풀이다");
    AiRepeat pieces = new AiRepeat();
    boolean caught = false;
    for (int i = 0; i < 40 && !caught; i++) caught = pieces.add(i < 5 ? "서로 다른 글 " + i + " 이다. " : loop);
    check(caught, "조각으로 받아도 되풀이를 잡는다");
    eq(AiChat.closed("{\"path\":\"A.java\",\"from\":10"), "{\"path\":\"A.java\",\"from\":10}", "괄호만 덜 닫힌 인자는 닫는다");
    check(AiChat.closed("{\"text\":\"잘린 메") == null && AiChat.closed("{\"a\":1}") == null, "따옴표 안에서 끊긴 인자는 닫지 않는다");
    java.util.TreeMap<Integer, String[]> calling = new java.util.TreeMap<>();
    calling.put(0, new String[] {"read_file", "{\"file_path\":\"A.java\",\"from\":\"10\",\"to\":200"});
    calling.put(1, new String[] {"search", "{\"query\":\"saveOrder\",\"path\":\"*Service.java\"}"});
    calling.put(2, new String[] {"note", "{\"text\":\"잘린"});
    eq(AiDig.said(AiChat.called(calling)), "필요: A.java 10~200\n검색: saveOrder @ *Service.java\n", "틀에 없는 인자 이름 · 글로 적은 숫자 · 덜 닫힌 괄호도 받는다");
    eq(AiDig.places(AiDig.facts("## 확인한 사실\n- A.java 10줄 save\n## 상관없는 것\n- B.java")), List.of("A.java"), "상관없는 파일은 다시 붙이지 않는다");
    AiNote intent = new AiNote("q");
    intent.said("잠금 조건을 확인합니다.필요: A.vue 170~210");
    check(!intent.text().contains("확인합니다") && !intent.touched("A.vue"), "하려는 일은 메모에 사실로 적지 않는다");
    intent.said("메모: A.vue 12줄 isDisabled 가 잠근다");
    check(intent.text().contains("isDisabled 가 잠근다"), "메모 줄은 적는다");
    AiParts.Part big = new AiParts.Part("", "Big.java", null, "x".repeat(900), Set.of(), AiParts.Rank.ASKED);
    AiParts.Part small = new AiParts.Part("", "Small.java", null, "x".repeat(100), Set.of(), AiParts.Rank.ASKED);
    eq(AiParts.wholeOnly(List.of(small, big, small), 250), List.of(small, small), "통째로 들어가는 후보만");
    eq(AiParts.wholeOnly(List.of(big, small), 250), List.of(big), "맨 앞 후보는 넘쳐도 둔다");
    check(AiDig.photo(" 화면 제목: 이슈 ").contains("\n화면 제목: 이슈\n") && AiDig.TOGETHER.contains("8개"), "사진에서 읽은 글 · 묶어 요청 안내");
    check(AiDig.full(255_000, 60_000, 300_000) && !AiDig.full(253_000, 60_000, 300_000) && !AiDig.full(100_000, 45_000, 130_000) && AiDig.full(102_000, 45_000, 130_000), "비울 때");
  }

  /** 주석이 하나도 없는 프로젝트: 화면 제목만 업무 말이고, 나머지는 주소와 이름이 이어 준다. */
  private static void unnoted() throws Exception {
    for (int k = 0; k < 8; k++) {
      put("u/web/src/etc" + k + "/Etc" + k + ".vue", "<template><h2>기타 " + k + "</h2></template>\n");
      put("u/api/src/etc/Etc" + k + "Mapper.xml", "<mapper namespace=\"x.Etc" + k + "Mapper\"><select id=\"select" + k + "\">SELECT 1 FROM TB_ETC</select></mapper>\n");
    }
    put("u/web/src/ship/ShipList.vue", "<template><h2>출하 현황</h2><Button @click=\"find\">조회</Button></template>\n<script setup>\nimport { useShip } from '@/ship/useShip';\nconst { search } = useShip();\nconst find = () => search();\n</script>\n");
    put("u/web/src/ship/useShip.js", "import shipApi from './shipApi.js';\nexport const useShip = () => {\n  const search = async () => { const r = await shipApi.list({}); return r.data; };\n  return { search };\n};\n");
    put("u/web/src/ship/shipApi.js", "const BASE = CONF.API + '/ship';\nexport default {\n  list: (p) => axios.post(BASE + '/search', p),\n  close: (id) => axios.put(`${BASE}/${id}/close`),\n};\n");
    put("u/api/src/x/ShipController.java", "@RestController\n@RequestMapping(Consts.API + \"/ship\")\npublic class ShipController {\n  private final ShipService shipService;\n  @PostMapping(\"/search\")\n  public List<Ship> search(Cond c) { return shipService.find(c); }\n  @PutMapping(\"/{id}/close\")\n  public void close(String id) { shipService.close(id); }\n}\n");
    put("u/api/src/x/ShipService.java", "public interface ShipService {\n  List<Ship> find(Cond c);\n  void close(String id);\n}\n");
    put("u/api/src/x/ShipServiceImpl.java", "public class ShipServiceImpl implements ShipService {\n  @Autowired\n  private DlvMapper mapper;\n  private OldDao dao;\n  public List<Ship> find(Cond c) {\n    dao.old();\n    return mapper.selectDlv(c);\n  }\n  public void close(String id) { mapper.updateClose(id); }\n}\n");
    put("u/api/src/x/DlvMapper.java", "public interface DlvMapper {\n  List<Ship> selectDlv(Cond c);\n  void updateClose(String id);\n}\n");
    put("u/api/src/x/OldDao.java", "public class OldDao {\n  public void old() { sql.selectList(\"OldDAO.listOld\"); }\n}\n");
    put("u/api/src/sql/DlvMapper.xml", "<mapper namespace=\"x.DlvMapper\">\n<select id=\"selectDlv\">SELECT DLV_QTY FROM TB_DLV</select>\n<update id=\"updateClose\">UPDATE TB_DLV SET X = 1</update>\n</mapper>\n");
    put("u/api/src/sql/old.xml", "<sqlMap><select id=\"OldDAO.listOld\">SELECT 1 FROM TB_OLD</select></sqlMap>\n");
    put("u/api/src/sql/StockMapper.xml", "<mapper namespace=\"x.StockMapper\"><select id=\"selectA\">SELECT SFT_STK FROM TB_Z</select></mapper>\n");
    AiSource s = index("u/web", "u/api");
    top(s, "출하 현황에서 조회하면 안 나와요", 10, "ShipList.vue", "ShipController.java", "ShipServiceImpl.java", "DlvMapper.xml", "old.xml");
    AiFollow follow = new AiFollow(s);
    List<String> stops = new ArrayList<>();
    for (AiFollow.Stop one : follow.from(root.resolve("u/web/src/ship/ShipList.vue"))) stops.add(one.member());
    check(stops.contains("selectDlv") && stops.contains("OldDAO.listOld") && !stops.contains("updateClose"), "화면이 부르는 것만 따라간다: " + stops);
    check(follow.from(root.resolve("u/web/src/none.vue")).isEmpty(), "없는 화면");

    // DB 의 칼럼 설명이 이름을 알려 준다.
    List<String> asked = new ArrayList<>();
    AiPick.Result r = AiPick.run(s, new AiPick.Request("안전 재고가 틀리게 나와", "", List.of(), Set.of(), "", List.of()), java.util.Map.of("SFT_STK", "안전 재고", "DLV_QTY", "출하 수량"), (text, pics) -> {
      asked.add(text);
      return "고름: 1";
    });
    check(asked.size() == 1 && r.files().size() == 1 && r.files().get(0).relative().endsWith("StockMapper.xml"), "칼럼 설명으로 찾기: " + r.files());
  }

  /** React + TypeScript + JPA. 매퍼도 주석도 없고 한국어는 다국어 파일에만 있다. */
  private static void reactJpa() throws IOException {
    for (int k = 0; k < 8; k++) put("b/web/src/pages/etc" + k + "/Etc" + k + "Page.tsx", "export function Etc" + k + "Page() { return <h1>{t('etc" + k + ".title')}</h1>; }\n");
    put("b/web/src/locales/ko.json", "{\n  \"invoice\": { \"list\": { \"title\": \"청구서 목록\", \"overdue\": \"연체\" }, \"send\": \"청구서 발송\" },\n  \"etc1\": { \"title\": \"기타\" }\n}\n");
    put("b/web/src/pages/invoice/InvoiceListPage.tsx", "export function InvoiceListPage() {\n  return <h1>{t('invoice.list.title')}</h1>;\n}\n");
    put("b/web/src/pages/invoice/SendButton.tsx", "export const SendButton = () => <button onClick={send}>{t(\"invoice.send\")}</button>;\n");
    put("b/api/src/main/java/com/shop/invoice/InvoiceService.java", "public class InvoiceService {\n  public void send(Long id) { }\n  public List<Invoice> findOverdue() { return repository.findByOverdueTrue(); }\n}\n");
    put("b/web/src/router.tsx", "const MemberGrid = lazy(() => import('./pages/member/MemberGrid'));\nexport const routes = [\n  { path: '/members', label: '회원 관리', element: <MemberGrid/> },\n];\n");
    put("b/web/src/pages/member/MemberGrid.tsx", "export default function MemberGrid() { return <Grid/>; }\n");
    AiSource s = index("b/web", "b/api");
    top(s, "청구서 목록에서 연체 표시가 안 나와요", 3, "InvoiceListPage.tsx");
    top(s, "청구서 발송 버튼을 누르면 두 번 가요", 3, "SendButton.tsx");
    top(s, "회원 관리 화면이 하얗게 나와요", 2, "MemberGrid.tsx");
  }

  /** JSP + jQuery + iBatis 모양. 테이블 설명은 DDL 에만 있다. */
  private static void jsp() throws IOException {
    for (int k = 0; k < 8; k++) put("c/web/WEB-INF/jsp/etc/etc" + k + ".jsp", "<html><head><title>기타 " + k + "</title></head></html>\n");
    put("c/web/WEB-INF/jsp/stock/stockList.jsp", "<html><head><title>재고 현황</title></head><body><button onclick=\"fnSearch()\">조회</button>\n<script>\nfunction fnSearch() { $.ajax({ url: '/stock/list.do' }); }\n</script></body></html>\n");
    put("c/src/stock/StockController.java", "@Controller\npublic class StockController {\n  @RequestMapping(\"/stock/list.do\")\n  public String list() { return \"stock/stockList\"; }\n}\n");
    put("c/src/sql/recv.xml", "<sqlMap><select id=\"RecvDAO.list\">SELECT * FROM TB_RCV_MST WHERE 1=1</select></sqlMap>\n");
    put("c/db/schema.sql", "CREATE TABLE TB_RCV_MST (RCV_NO VARCHAR2(20));\nCOMMENT ON TABLE TB_RCV_MST IS '입고 마스터';\n");
    AiSource s = index("c/web", "c/src", "c/db");
    top(s, "재고 현황에서 조회 버튼이 안 먹어요", 3, "stockList.jsp");
    top(s, "입고 목록이 이상해요", 3, "recv.xml");
  }

  /** 한국어가 전혀 없는 소스. 업무 말을 무엇이라고 부르는지 AI 에게 묻는다. */
  private static void english() throws Exception {
    for (int k = 0; k < 8; k++) put("d/src/etc/Etc" + k + "Service.java", "public class Etc" + k + "Service { void run() { } }\n");
    put("d/src/warranty/WarrantyClaimService.java", "public class WarrantyClaimService {\n  public void reject(long id) { }\n}\n");
    put("d/web/warranty/WarrantyClaimList.vue", "<template><Grid/></template>\n");
    AiSource s = index("d/src", "d/web");
    eq(AiWork.strange(s, "보증 청구 반려했는데 상태가 그대로예요"), List.of("보증", "청구", "반려"), "소스에 없는 말");
    List<String> asked = new ArrayList<>();
    AiPick.Result r = AiPick.run(s, new AiPick.Request("보증 청구 반려했는데 그대로예요", "", List.of(), Set.of(), "", List.of()), (text, pics) -> {
      asked.add(text);
      return asked.size() == 1 ? "보증: warranty\n청구: claim, billing\n반려: reject\n엉뚱: etc" : "고름: 1, 2";
    });
    check(asked.get(0).contains("warranty") && asked.get(0).contains("[찾지 못한 말]\n보증, 청구, 반려"), "소스의 낱말을 보여 준다: " + asked.get(0));
    List<String> names = new ArrayList<>();
    for (AiPick.File f : r.files()) names.add(f.path().getFileName().toString());
    check(names.contains("WarrantyClaimService.java") && names.contains("WarrantyClaimList.vue"), "영문 이름으로 찾는다: " + names + "\n" + asked);
  }

  private static void picking() throws Exception {
    AiSource s = index("a/web", "a/api", "a/api-common");
    // 항목마다 따로 찾고, 되묻지 않고, 사진의 글도 쓴다.
    List<String> asked = new ArrayList<>();
    AiPick.Result two = AiPick.run(s, new AiPick.Request("1. 주문 목록에서 창고 검색이 안돼\n2. 주문 삭제가 안돼", "", List.of(), Set.of(), "web/x/Now.vue", List.of("img")), (text, pics) -> {
      if (text.contains("[찾지 못한 말]")) return "없음";
      asked.add(text);
      return pics.isEmpty() ? "<think>7</think>\n**고름:** 1, 0" : "화면 제목: 주문 목록\n칼럼: 주문번호";
    });
    check(asked.get(0).equals(AiPick.READ) && asked.get(1).contains("[후보: 1번 주문 목록에서") && asked.get(1).contains("[후보: 2번 주문 삭제") && asked.get(1).contains("0. web/x/Now.vue") && asked.get(1).contains("화면 제목: 주문 목록"), "묻는 글: " + asked);
    check(two.files().size() == 1 && two.open() && two.screens().isEmpty(), "고른 것: " + two.files());
    // 이름 모양의 말(에러 번호)이 있어도 그 항목을 빠뜨리지 않는다.
    List<String> ora = new ArrayList<>();
    AiPick.run(s, new AiPick.Request("1. 주문 삭제가 안돼\n2. 주문 목록 조회하면 ORA-01427 에러 나", "", List.of(), Set.of(), "", List.of()), (text, pics) -> {
      ora.add(text);
      return "고름: 1";
    });
    check(ora.get(ora.size() - 1).contains("[후보: 2번 주문 목록 조회하면"), "에러 번호 항목: " + ora);
    // 여러 화면이면 되묻고, 번호나 이름으로 답을 받는다.
    AiPick.Result which = AiPick.run(s, new AiPick.Request("주문 화면이 이상해", "", List.of(), Set.of(), "", List.of()), (text, pics) -> "화면 여럿: 1, 2");
    check(which.files().isEmpty() && which.screens().size() == 2, "되물을 화면: " + which);
    eq(AiPick.answered("2번이요", which.screens()), List.of(which.screens().get(1)), "번호로 답");
    eq(AiPick.answered("둘 다", which.screens()), which.screens(), "둘 다");
    check(AiPick.answered("그러면 다른 걸 물어볼게", which.screens()).isEmpty(), "답이 아닌 말");
    // 고르지 못하면 맨 앞의 것, 이어서 묻는 말이면 없는 대로.
    check(!AiPick.run(s, new AiPick.Request("주문 삭제가 안돼", "", List.of(), Set.of(), "", List.of()), (text, pics) -> "모르겠다").files().isEmpty(), "고르지 못한 답");
    check(AiPick.run(s, new AiPick.Request("주문 예제도", "주문 삭제가 안돼", List.of(), Set.of(), "", List.of()), (text, pics) -> "고름: 없음").files().isEmpty(), "이미 보낸 것으로 충분");
    check(AiPick.run(s, new AiPick.Request("주문 삭제가 안돼", "", List.of(), Set.of(), "", List.of()), (text, pics) -> null) == null, "멈춤");
    check(AiPick.here("이 화면 분석해줘") && AiPick.here("여기 고쳐줘") && !AiPick.here("주문 화면 분석해줘") && !AiPick.here("고객이 화면을 못 열어"), "보고 있는 파일 이야기");
  }

  /** 같은 칼럼을 한쪽은 = 로, 한쪽은 여러 값으로 찾는다. */
  private static void columns() {
    AiColumns.Mapper sent = new AiColumns.Mapper(Path.of("a.xml"), "order/A.xml", "<mapper>\n<select id=\"selectA\">\nSELECT 1 FROM T A WHERE A.WH_CODE = #{wh} AND A.ORDER_NO = #{no}\n</select>\n</mapper>\n");
    AiColumns.Mapper other = new AiColumns.Mapper(Path.of("b.xml"), "ship/B.xml", "<mapper>\n<select id=\"selectB\">\nSELECT 1 FROM T A WHERE INSTR(',' || A.WH_CODE || ',', #{wh}) > 0\n</select>\n<insert id=\"insertB\">\nINSERT INTO T (ORDER_NO, WH_CODE) VALUES (#{a}, #{b})\n</insert>\n</mapper>\n");
    String text = AiColumns.text(List.of(sent), List.of(sent, other));
    check(text.contains("- WH_CODE") && text.contains("ship/B.xml#selectB") && text.contains("저장하는 곳: ship/B.xml#insertB") && !text.contains("- ORDER_NO"), "다르게 찾는 칼럼: " + text);
    eq(AiColumns.text(List.of(other), List.of(sent, other)), "", "이미 여러 값으로 찾는 쿼리");
  }

  /** 다시 물은 답을 이은 뒤. */
  private static void said() {
    String a = "새 파일: `a/B.java`\n공통으로 반복되는 필드와 담당자 조립만 묶었다. 앞에서만 한 말이다 그러니 남는다.\n\n새 파일: `a/B.java`\n공통으로 반복되는 필드와 담당자 조립만 묶었다. 뒤에서 새로 한 말이라 이것도 남긴다.\n```java\nclass B { }\n```\n";
    String one = AiEdits.once(a);
    check(one.split("새 파일:", -1).length == 2 && one.split("담당자 조립만 묶었다", -1).length == 2 && one.contains("뒤에서 새로") && one.indexOf("새 파일:") > one.indexOf("앞에서만") && one.contains("class B { }"), "되풀이한 설명: " + one);
    String code = "```java\nint aaaaaaaaaaaaaaaaaaaaaaaa = 1;\n```\n- 목록에서 되풀이한 긴 문장은 그대로 둔다 그렇다.\n- 목록에서 되풀이한 긴 문장은 그대로 둔다 그렇다.\n```java\nint aaaaaaaaaaaaaaaaaaaaaaaa = 1;\n```\n";
    eq(AiEdits.once(code), code, "코드 · 목록은 그대로");
    String bare = "앞\n<<<<<<< SEARCH\n    AND o.SHIP_COMPANY_ID = #{shipCompanyId}\n=======\n    AND o.DEL_YN = 'N'\n    AND o.SHIP_COMPANY_ID = #{shipCompanyId}\n>>>>>>> REPLACE\n\n뒤\n";
    eq(AiEdits.once(bare), bare, "울타리 없이 쓴 묶음의 되풀이한 줄도 그대로");
    check(AiItems.missing("1. 가\n2. 나\n3. 다\n4. 라", "1번 고쳤다\n2번 고쳤다\n3, 4번은 같은 곳이다").isEmpty(), "「3, 4번」");
    eq(AiWords.parse("부품: part, ITEM\n모름: x", List.of("부품")), Map.of("부품", List.of("part", "item")), "이름 답");
  }
}
