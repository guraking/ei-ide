package ei.db.ai;

import ei.db.front.AiEdits;
import ei.db.front.Plan;
import ei.db.mybatis.AnswerLoss;
import ei.db.mybatis.AnswerWhole;

import java.util.List;
import java.util.Set;

/** 점검: 여러 건을 한 건씩 나눠 묻는 것과, 첫 줄을 빠뜨린 묶음 · 깨진 답(main 으로 돌린다). */
public final class AiApartCheck {
  private static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }

  private static final String FIVE = """
      아래 5가지 문제점 %s

      1. 주문 상세에서 품목 삭제했는데 합계에 계속 남아 있어

      2. 품목 삭제했다가 같은 품목 다시 추가하고 들어가면 ORA-01427 에러 나

      3. 배송 목록에서 창고로 검색하면 있는 것도 안 나와

      4. 배송 요청에서 품목 삭제하면 가끔 알림 대상이 그대로 남아 있어

      5. 주문 현황에서 지연 색이 안 나오는 게 있어""";

  public static void main(String[] args) {
    apart();
    headed();
    spoiled();
    amended();
    System.out.println("AiApartCheck ok");
  }

  /** 스스로 되짚은 답을 앞 답에 넣는다. */
  private static void amended() {
    String block = "<<<<<<< SEARCH\n%s\n=======\n%s\n>>>>>>> REPLACE";
    String java = "```java\npackage a;\n\nimport x.Wrong;\n\nclass StockJob {\n  void run() {\n    save();\n  }\n}\n```";
    String first = "`src/OrderService.java` 의 save\n```java\n" + block.formatted("  save();", "  save();\n  check();") + "\n```\n\n새 파일: src/StockJob.java\n" + java + "\n";
    // 새 파일의 한 줄, 묶음이 새로 쓴 줄, 원본의 다른 곳.
    String now = AiEdits.amended(first, "틀린 곳:\n```java\n" + block.formatted("import x.Wrong;", "import x.Right;") + "\n```\n두 번째\n" + block.formatted("  check();", "  recheck();") + "\n`src/OrderDao.java` 의 find\n```java\n" + block.formatted("int a;", "int b;") + "\n```\n끝.");
    check(now.contains("import x.Right;") && !now.contains("x.Wrong"), now);
    check(now.contains("  save();\n  recheck();\n>>>>>>>"), now);
    check(now.contains("`src/OrderDao.java` 의 find\n<<<<<<< SEARCH\nint a;"), now);
    check(!now.contains("틀린 곳:") && !now.contains("끝."), now);
    check(AiEdits.blocks(now).size() == 2, now);
    // 같은 자리를 다시 쓴 묶음은 바꾼다.
    now = AiEdits.amended(first, block.formatted("  save();", "  store();"));
    check(now.contains("  store();") && !now.contains("check();") && AiEdits.blocks(now).size() == 1, now);
    // 새 파일을 통째로 다시 쓰면 바꾸고, 조각만 쓰면 버리지 않고 끝에 둔다.
    now = AiEdits.amended(first, "새 파일: src/StockJob.java\n" + java.replace("Wrong", "Right"));
    check(now.contains("x.Right") && !now.contains("x.Wrong") && now.indexOf("class StockJob") == now.lastIndexOf("class StockJob"), now);
    now = AiEdits.amended(first, "StockJob.java 의 run\n```java\nvoid run() {}\n```");
    check(now.startsWith(first.stripTrailing()) && now.contains("void run() {}"), now);
    // 자리가 여러 곳이면 함부로 넣지 않는다.
    String two = first + "\n새 파일: src/OtherJob.java\n" + java.replace("StockJob", "OtherJob") + "\n";
    now = AiEdits.amended(two, "`src/OtherJob.java`\n" + block.formatted("import x.Wrong;", "import x.Right;"));
    check(now.startsWith(two.stripTrailing()) && now.contains("`src/OtherJob.java`\n<<<<<<<"), now);
    // 이름이 비슷한 다른 파일은 건드리지 않는다.
    now = AiEdits.amended(first, "새 파일: src/BigStockJob.java\n" + java.replace("StockJob", "BigStockJob"));
    check(now.contains("class StockJob") && now.contains("class BigStockJob"), now);
  }

  private static void apart() {
    for (String how : List.of("진행해줘", "우선 검토 해줘", "고쳐줘")) {
      String q = FIVE.formatted(how);
      List<AiItems.Ask> asks = AiItems.apart(q);
      check(asks.size() == 5, how + ": " + asks.size());
      for (AiItems.Ask a : asks) {
        check(Plan.explains(a.question(), false) == Plan.explains(q, false), how + " 의 뜻이 그대로다: " + a.no());
        check(AiItems.of(a.question()).isEmpty() && AiItems.own(a.question()).equals(a.text()), "한 건이다: " + a.question());
      }
      check(asks.get(2).text().equals("배송 목록에서 창고로 검색하면 있는 것도 안 나와"), asks.get(2).text());
      String left = AiItems.joined(asks.subList(3, 5));
      check(AiItems.apart(left).size() == 2 && AiItems.apart(left).get(0).text().equals(asks.get(3).text()) && left.contains(how), left);
      check(!AiItems.joined(asks.subList(4, 5)).contains("1."), "한 건만 남으면 번호가 없다");
    }
    // 검토한 것을 고치라는 말.
    for (AiItems.Ask a : AiItems.apart(FIVE.formatted("우선 검토 해줘"))) check(!Plan.explains(a.text() + "\n앞에서 검토한 대로 고쳐줘", false) && !Plan.goes(a.text() + "\n앞에서 검토한 대로 고쳐줘"), "고치라는 말이다: " + a.text());
    // 뒤에 적은 말은 건마다 간다.
    List<AiItems.Ask> tail = AiItems.apart(FIVE.formatted("진행해줘") + "\n\n다른 곳은 건드리지 말고 쉼표는 줄 앞에 써줘.");
    check(tail.size() == 5 && tail.stream().allMatch(a -> a.question().contains("쉼표는 줄 앞에")) && !tail.get(4).text().contains("쉼표"), "뒤의 말");
    // 줄바꿈 한 번, 머리말 없이.
    check(AiItems.apart("1. 저장이 안 돼\n2. 합계가 이상해").size() == 2, "머리말 없이");
    // 한 기능을 나눠 적었거나, 같은 화면을 두고 말했거나, 서로 기대면 나누지 않는다.
    check(AiItems.apart("쿠폰 기능 만들어줘\n1. 목록 조회\n2. 등록 버튼 추가").isEmpty(), "한 기능");
    check(AiItems.apart("아래 해줘\n1. DTO 에 비고 추가해줘\n2. 쿼리에 비고 추가해줘").isEmpty(), "이어지는 일");
    check(AiItems.apart("주문 상세 화면에서\n1. 저장이 안 돼\n2. 합계가 이상해").isEmpty(), "같은 화면");
    check(AiItems.apart("OrderDetail.vue 봐줘\n1. 저장이 안 돼\n2. 합계가 이상해").isEmpty(), "같은 파일");
    check(AiItems.apart("아래 고쳐줘\n1. 저장이 안 돼\n2. 1번처럼 삭제도 안 돼").isEmpty(), "앞 번호");
    check(AiItems.apart("아래 고쳐줘\n1. 주문 저장이 안 돼\n2. 그 화면에서 삭제도 안 돼").isEmpty(), "앞의 화면");
    check(AiItems.apart("저장이 안 돼").isEmpty() && AiItems.own("저장이 안 돼").equals("저장이 안 돼") && AiItems.joined(List.of()).isEmpty(), "한 건");
    check(AiItems.told("2번이랑 4 번 다시 봐줘").equals(Set.of(2, 4)) && AiItems.told("두 번 저장돼").isEmpty() && AiItems.told("3번째 줄").isEmpty(), "말한 번호");
  }

  private static void headed() {
    String two = "설명\n```js\n%s  const a = 1;\n=======\n  const a = 2;\n>>>>>>> REPLACE\n%s  const b = 1;\n=======\n  const b = 2;\n>>>>>>> REPLACE\n```\n끝";
    String full = two.formatted("<<<<<<< SEARCH\n", "<<<<<<< SEARCH\n");
    check(AiEdits.headed(full).equals(full), "제대로 쓴 답은 그대로다");
    check(AiEdits.headed(two.formatted("", "")).equals(full), "첫 줄이 없다");
    check(AiEdits.headed(two.formatted("<<<<<<<\n", "")).equals(full), "화살표만 있다");
    check(AiEdits.headed(two.formatted("\n", "\n")).contains("```js\n\n<<<<<<< SEARCH\n  const a = 1;"), "빈 줄은 묶음 밖이다");
    for (String same : List.of("제목\n=======\n글", "```\n=======\n  const a = 2;\n>>>>>>> REPLACE\n```", "```java\nint a;\n// =======\nint b;\n```", "```sql\nSELECT 1\n=======\nSELECT 2\n```", "")) check(AiEdits.headed(same).equals(same), same);

    String page = "<script setup>\nfunction load() {\n  const a = 1;\n  const b = 1;\n}\n</script>\n";
    AnswerWhole.Result r = AnswerWhole.of("`Order.vue` 를 고친다.\n" + two.formatted("", ""), List.of(new AnswerWhole.Source("Order.vue", "/p/Order.vue", page, false)), "q");
    check(r.failed().isEmpty() && r.after().get(0).contains("const a = 2;") && r.after().get(0).contains("const b = 2;"), "첫 줄이 없어도 끼운다: " + r);
    check(!r.text().contains("=======") && !r.text().contains(">>>>>>>"), r.text());

    // 끝내 끼우지 못한 묶음도 표시를 보이지 않는다.
    String cut = "설명\n```js\n<<<<<<< SEARCH\n  a();\n=======\n  b();\n```\n끝";
    check(AiEdits.unmarked(cut).equals("설명\n```diff\n-   a();\n+   b();\n```\n끝"), AiEdits.unmarked(cut));
    check(AiEdits.unmarked("```js\n<<<<<<< SEARCH\n  a();").equals("```diff\n-   a();\n```"), "끊긴 답");
    check(AiEdits.unmarked("설명\n<<<<<<< SEARCH\na\n=======\nb\n>>>>>>> REPLACE").equals("설명\n```diff\n- a\n+ b\n```"), "코드 블록 밖");
    check(AiEdits.unmarked("설명\n=======\n글").equals("설명\n=======\n글"), "표시가 없는 글");
  }

  private static void spoiled() {
    String java = "class A {\n  void a() {\n    b();\n  }\n}\n";
    check(AnswerLoss.spoiled("A.java", java, java.replace("    b();\n  }\n", "    b();\n")), "괄호가 모자라다");
    check(!AnswerLoss.spoiled("A.java", java, java.replace("b();", "c();")), "멀쩡하다");
    String xml = "<mapper namespace=\"a\">\n<select id=\"s\">SELECT 1 FROM A <if test='a'>WHERE B = 1</if></select>\n</mapper>";
    check(AnswerLoss.spoiled("A.xml", xml, xml.replace("</if>", "")), "태그가 안 닫혔다");
    check(!AnswerLoss.spoiled("A.xml", xml, xml.replace("B = 1", "C = 1")), "멀쩡한 매퍼");
    check(AnswerLoss.spoiled("B.java", "", "class B {"), "새 파일");
    check(!AnswerLoss.spoiled("B.java", "", "class B {\n  String a = \"(\" + '{'; // (\n}"), "문자열 · 주석의 괄호");
  }
}
