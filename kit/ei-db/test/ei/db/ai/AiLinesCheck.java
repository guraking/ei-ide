package ei.db.ai;

import ei.db.front.AiEdits;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** 점검: 줄 번호 · 접기 · 파일 지도, 되풀이 잡기, 보낸 소스 이름과 토큰, 다시 물은 답을 이은 뒤(main 으로 돌린다). */
public final class AiLinesCheck {
  private static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }

  private static void eq(Object a, Object b, String what) { check(a.equals(b), what + "\n  나옴 " + a + "\n  기대 " + b); }

  public static void main(String[] args) {
    lines();
    repeats();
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

  private static void lines() {
    eq(AiLinks.brief("<li>app/src/main/A.java</li><a href=\"moa:app/src/main/A.java\"><code>app/src/main/A.java</code></a> x/y/B.vue z/w/B.vue src/C.js 1/2/3"), "<li>A.java</li><a href=\"moa:app/src/main/A.java\"><code>A.java</code></a> x/…/B.vue z/…/B.vue src/C.js 1/2/3", "긴 경로는 이름만, 같은 이름은 앞 폴더를 남긴다");
    eq(AiLines.folds(List.of(new int[] {10, 12}, new int[] {40, 41}), 60, 3, 4).stream().map(java.util.Arrays::toString).toList(), List.of("[1, 7]", "[15, 37]", "[44, 60]"), "안 바뀐 줄 접기");
    eq(AiLines.folds(List.of(new int[] {2, 3}), 8, 3, 4).size(), 0, "짧은 코드는 접지 않는다");
    eq(AiLines.folds(List.of(), 80, 3, 4).size(), 0, "바뀐 줄을 모르면 접지 않는다");
    // 자르는 곳은 남은 것의 이름을 알리고 기록을 남긴다.
    AiCuts.drain();
    StringBuilder longMapper = new StringBuilder("<mapper namespace=\"a.M\">\n");
    for (int k = 0; k < 60; k++) longMapper.append("<select id=\"selectVeryLongQueryName").append(k).append("\">\n  SELECT 1 FROM DUAL\n</select>\n");
    String map = AiLines.map(longMapper.append("</mapper>\n").toString(), "M.xml", 400);
    if (!map.contains("selectVeryLongQueryName59")) throw new AssertionError("파일 지도: 줄 범위를 못 적은 쿼리도 이름은 적는다\n" + map);
    AiCuts.note("규칙 3개", "a.xml 의\n  2곳");
    eq(AiCuts.drain(), List.of("[규칙 3개] a.xml 의 2곳"), "기록 한 줄");
    eq(AiCuts.drain(), List.of(), "꺼낸 기록은 비운다");
    eq(AiLinks.listed(List.of("검색 「a|b」", "back/src/order/OrderPartMapper.xml", "back/src/order/OrderPartMapper.xml (23~102줄)", "back/src/A.java", "front/src/A.java", "검색 「a|b」", "검색 「c」")),
       "OrderPartMapper.xml (2번)\nback/…/A.java\nfront/…/A.java\n\n검색 「a|b」 (2번)\n검색 「c」", "보낸 목록: 같은 파일은 한 줄에 횟수, 이름만, 검색은 따로");
    String whole = "a\n  void run() {\n\tint x = 1;\n    return;\n  }\nz\n";
    eq(AiLines.at(whole, "void run() {\n  int x = 1;\n  return;\n}"), 1, "조각이 원본에서 시작하는 줄: 들여쓰기는 보지 않는다");
    eq(AiLines.at("x\ny\nx\ny\n", "x\ny"), -1, "여러 곳이면 모른다");
    eq(AiLines.at(whole, ""), -1, "빈 조각은 모른다");
    // 고치기 전 4줄(원본 2~5줄)에서 둘째 줄을 두 줄로 바꿨다.
    eq(java.util.Arrays.toString(AiLines.numbers(List.of(new int[] {1, 2, 1, 3}), 5, 1)), "[2, 0, 0, 4, 5]", "고친 코드의 줄마다 원본 줄 번호, 새 줄은 0");
    eq(AiLines.first(List.of(new int[] {1, 2, 1, 3}), 1), 3, "처음 바뀌는 원본 줄");
    eq(java.util.Arrays.toString(AiLines.numbers(List.of(), 3, 9)), "[10, 11, 12]", "바뀐 것이 없으면 이어서 센다");
  }

  private static void repeats() {
    String loop = "같은 줄을 되풀이하는 모델이 쓴 글이다. 이 줄은 예순 글자를 넘기려고 일부러 길게 적었다. 그래서 한 번 더 길게 적는다. 끝.\n";
    check(AiRepeat.looping(loop.repeat(AiRepeat.TIMES)) && !AiRepeat.looping(loop.repeat(AiRepeat.TIMES - 1) + "다른 줄") && !AiRepeat.looping("-".repeat(50) + "\n짧은 글"), "같은 토막을 여섯 번 이으면 되풀이다");
    AiRepeat pieces = new AiRepeat();
    boolean caught = false;
    for (int i = 0; i < 40 && !caught; i++) caught = pieces.add(i < 5 ? "서로 다른 글 " + i + " 이다. " : loop);
    check(caught, "조각으로 받아도 되풀이를 잡는다");
    eq(AiChat.closed("{\"path\":\"A.java\",\"from\":10"), "{\"path\":\"A.java\",\"from\":10}", "괄호만 덜 닫힌 인자는 닫는다");
    check(AiChat.closed("{\"text\":\"잘린 메") == null && AiChat.closed("{\"a\":1}") == null, "따옴표 안에서 끊긴 인자는 닫지 않는다");
  }

  /** 다시 물은 답을 이은 뒤. */
  private static void said() {
    String copied = "a.java\n<<<<<<< SEARCH\n  12\tint a;\n  13\t\n14\tint b;\n=======\n12\tint c;\n  int d;\n>>>>>>> REPLACE\n끝";
    eq(AiEdits.unnumbered(copied, List.of("int a;\n\nint b;\n")), "a.java\n<<<<<<< SEARCH\nint a;\n\nint b;\n=======\nint c;\n  int d;\n>>>>>>> REPLACE\n끝", "베껴 쓴 줄 번호를 뗀다");
    String yml = "<<<<<<< SEARCH\n1: a\n5: b\n=======\n1: c\n>>>>>>> REPLACE\n";
    eq(AiEdits.unnumbered(yml, List.of()), yml, "이어지지 않는 번호는 소스의 글이다");
    String map = "<<<<<<< SEARCH\n  404: '없음',\n=======\n  404: '없음',\n  500: '에러',\n>>>>>>> REPLACE";
    eq(AiEdits.unnumbered(map, List.of("const S = {\n  200: '성공',\n  404: '없음',\n};\n")), map, "소스에 그대로 있는 줄의 숫자는 줄 번호가 아니다");
    String near = AiEdits.nearest("save() {\n a\n}\nvoid x() {}\nvoid save() {\n order.pay();\n order.ship();\n}\n", "void save() {\n order.pay(now);\n order.ship(now);");
    check(near.startsWith("3: ") && near.contains("6:  order.pay();") && !near.contains("1: "), "첫 줄만이 아니라 모든 줄로 비슷한 곳을 찾는다: " + near);
    String a = "새 파일: `a/B.java`\n공통으로 반복되는 필드와 담당자 조립만 묶었다. 앞에서만 한 말이다 그러니 남는다.\n\n새 파일: `a/B.java`\n공통으로 반복되는 필드와 담당자 조립만 묶었다. 뒤에서 새로 한 말이라 이것도 남긴다.\n```java\nclass B { }\n```\n";
    String one = AiEdits.once(a);
    check(one.split("새 파일:", -1).length == 2 && one.split("담당자 조립만 묶었다", -1).length == 2 && one.contains("뒤에서 새로") && one.indexOf("새 파일:") > one.indexOf("앞에서만") && one.contains("class B { }"), "되풀이한 설명: " + one);
    String code = "```java\nint aaaaaaaaaaaaaaaaaaaaaaaa = 1;\n```\n- 목록에서 되풀이한 긴 문장은 그대로 둔다 그렇다.\n- 목록에서 되풀이한 긴 문장은 그대로 둔다 그렇다.\n```java\nint aaaaaaaaaaaaaaaaaaaaaaaa = 1;\n```\n";
    eq(AiEdits.once(code), code, "코드 · 목록은 그대로");
    String bare = "앞\n<<<<<<< SEARCH\n    AND o.SHIP_COMPANY_ID = #{shipCompanyId}\n=======\n    AND o.DEL_YN = 'N'\n    AND o.SHIP_COMPANY_ID = #{shipCompanyId}\n>>>>>>> REPLACE\n\n뒤\n";
    eq(AiEdits.once(bare), bare, "울타리 없이 쓴 묶음의 되풀이한 줄도 그대로");
    check(AiItems.missing("1. 가\n2. 나\n3. 다\n4. 라", "1번 고쳤다\n2번 고쳤다\n3, 4번은 같은 곳이다").isEmpty(), "「3, 4번」");
  }
}
