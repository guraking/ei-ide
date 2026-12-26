package ei.db.front;

import ei.db.ai.AiRules;

import java.util.List;

/** 계획 읽기 · 소스 달라는 답 · 고친 묶음 넣기 · javac 에러 읽기 점검. main 으로 돌린다. */
public final class PlanCheck {
  private static int count;

  private static void eq(Object actual, Object expected) {
    count++;
    if (!String.valueOf(expected).equals(String.valueOf(actual))) throw new AssertionError(count + "번째\n기대: " + expected + "\n실제: " + actual);
  }

  private static String brief(Plan p) {
    StringBuilder b = new StringBuilder();
    for (Plan.Step s : p.steps()) b.append(s.fresh() ? "+" : "").append(s.path()).append('|').append(s.task().replace("\n", "/")).append('|').append(s.why()).append('\n');
    return b.toString();
  }

  public static void main(String[] args) {
    Plan p = Plan.parse("""
      <think>1. 파일: a.java</think>
      요청을 보니 두 곳을 고칩니다.

      ### 계획
      1. **파일:** `order/src/main/java/com/a/OrderDto.java`
         **할 일:** `dueDate` 필드를 더한다
         - getter 는 롬복이 만든다
         **까닭:** 화면에 보여야 한다
      2. 새 파일: src\\main\\resources\\mapper\\OrderMapper.xml
         할 일: selectList 에 DUE_DATE 를 더한다
         까닭: DB 에서 읽어야 한다
      """);
    eq(brief(p), "order/src/main/java/com/a/OrderDto.java|dueDate 필드를 더한다/- getter 는 롬복이 만든다|화면에 보여야 한다\n+src/main/resources/mapper/OrderMapper.xml|selectList 에 DUE_DATE 를 더한다|DB 에서 읽어야 한다\n");
    eq(String.join(",", p.leftOut("OrderDto 에 TaskUtil.remainDays 로 넣고 Vue 화면 · orderMapper · DB 는 두고 TaskUtil 만")), "TaskUtil,Vue");
    eq(p.leftOut("TaskUtil 로 계산해 줘\nTaskUtil 은 쓰지 말고 바로 계산해").toString(), "[]");
    eq(p.leftOut("OldUtil 대신 TaskUtil 을 써 줘").toString(), "[TaskUtil]");
    // 자바 유틸을 SQL 에서 부르게 적은 계획.
    Plan sql = Plan.parse("### 계획\n1. 파일: a/OrderMapper.xml\n   할 일: TaskUtil 로 계산한 값을 더한다\n2. 파일: a/OrderDto.java\n   할 일: remain 을 더한다\n");
    eq(sql.misplaced("OrderDto 에 TaskUtil 로 계산해 줘").toString(), "[TaskUtil]");
    eq(p.misplaced("TaskUtil 로 계산해 줘").toString(), "[]");
    // 화면에서 다시 만든 글도 같은 계획이다.
    eq(brief(Plan.parse(p.text())), brief(p));
    eq(brief(Plan.parse("## 계획\n1. OrderMapper.xml: 조건 추가\n2. OrderService.java (신규) - 서비스\n")), "OrderMapper.xml|조건 추가|\n+OrderService.java|서비스|\n");
    eq(brief(Plan.parse("### 계획\n### 1. 파일: a/B.java\n할 일: 하나\n### 2. 파일: a/B.java\n할 일: 둘\n")), "a/B.java|하나/둘|\n");
    eq(Plan.parse("### 물어볼 것\n- 납기일이 없으면 어떻게 보일까요?\n- 정렬은 최신순인가요?\n").questions(), "[납기일이 없으면 어떻게 보일까요?, 정렬은 최신순인가요?]");
    eq(Plan.parse("### 물어볼 것\n- 없음\n### 계획\n1. 파일: A.java\n   할 일: x\n").questions(), "[]");
    eq(Plan.parse("그냥 설명입니다. OrderService.java 는 주문을 다룹니다.").steps(), "[]");
    eq(Plan.parse("").steps(), "[]");

    eq(Plan.needs("필요: OrderService.save(), `OrderMapper`\n- 필요: TB_ORDER 테이블"), "[OrderService.save, OrderMapper, TB_ORDER]");
    eq(Plan.onlyNeeds("필요: OrderService.save"), true);
    eq(Plan.onlyNeeds("### 계획\n1. 파일: A.java\n   할 일: x\n필요: B"), false);
    eq(Plan.onlyNeeds("```java\n// 필요: B\n```"), false);
    eq(Plan.needs("필요: 없음"), "[]");
    eq(Plan.other("고칠 파일: `OrderDto.java`"), "OrderDto.java");
    eq(Plan.other("설명만 있다"), "");

    String text = "class A {\n  int a;\n}\n";
    eq(Plan.apply(text, true, "<<<<<<< SEARCH\n  int a;\n=======\n  int a;\n  int b;\n>>>>>>> REPLACE\n").text(), "class A {\n  int a;\n  int b;\n}\n");
    eq(Plan.apply(text, false, "```java\nclass A {}\n```").applied(), 0);
    eq(Plan.fresh("```java\nclass N {}\n```"), "class N {}\n");
    eq(Plan.fresh("만들 수 없습니다"), null);

    String out = """
      C:\\w\\A.java:3: error: cannot find symbol
          foo.bar();
             ^
        symbol:   method bar()
        location: variable foo of type Foo
      C:\\w\\B.java:7: warning: [x] y
      1 error
      1 warning
      """;
    List<JavacErrors.Error> errors = JavacErrors.parse(out);
    eq(errors.size(), 1);
    eq(errors.get(0).text(), "A.java:3: cannot find symbol\n    foo.bar();\n    symbol: method bar()\n    location: variable foo of type Foo");
    eq(JavacErrors.fresh(errors, JavacErrors.parse(out.replace(":3:", ":9:"))), "[]");
    eq(JavacErrors.fresh(List.of(), errors).size(), 1);
    eq(JavacErrors.parse("error: invalid flag: -x").get(0).message(), "invalid flag: -x");

    List<String> first = AiRules.first("- 표는 CommonGrid\n- 먼저 볼 곳: `order-api`, order-web/\n");
    eq(first, "[order-api, order-web]");
    eq(AiRules.under("C:\\w\\Order-API\\src\\A.java", first), true);
    eq(AiRules.under("/w/order-api2/A.java", first), false);
    eq(AiRules.first(AiRules.TEMPLATE), "[]");
    String log = """
      e5\u001fHEAD@{2026-12-25 09:10}\u001fcommit: 내 것
      d4\u001fHEAD@{2026-12-25 09:00}\u001fmerge feature/a: Merge made by the 'ort' strategy.
      c3\u001fHEAD@{2026-12-24 18:00}\u001fpull --ff-only --quiet: Fast-forward
      b2\u001fHEAD@{2026-12-23 18:00}\u001fmerge origin/main: Fast-forward
      a1\u001fHEAD@{2026-12-22 18:00}\u001fclone: from x
      """;
    eq(PullLog.last(log, java.util.Set.of("origin")), "Range[from=b2, to=c3, when=2026-12-24 18:00]");
    eq(PullLog.last(log.replace("pull --ff-only", "commit"), java.util.Set.of("origin")), "Range[from=a1, to=b2, when=2026-12-23 18:00]");
    // rebase 로 받으면 시작 줄의 커밋이 서버 것이고, 옮겨 담은 내 커밋 줄은 받은 것이 아니다.
    eq(PullLog.last("c\u001fh\u001fpull --rebase (finish): returning to refs/heads/m\nb\u001fh\u001fpull --rebase (pick): 내 것\na\u001fh\u001fpull --rebase (start): checkout 12ab\no\u001fh\u001fcommit: 내 것", java.util.Set.of("origin")), "Range[from=o, to=a, when=]");
    eq(PullLog.last("", java.util.Set.of()), null);
    eq(PullLog.about("공통에서 뭐가 바꼈는지 알려줘"), true);
    eq(PullLog.about("조건을 변경해줘"), false);

    eq(Plan.added("`dueDate` 필드 추가 및 Getter/Setter 생성\nisOverdue() 메서드를 새로 만든다. orderNo 필드를 조회한다").toString(), "[dueDate, isOverdue]");
    eq(Plan.added("- remainDays (Long) 필드를 추가한다").toString(), "[remainDays]");
    eq(Plan.twins(List.of("a/x/OrderDto.java", "b/y/OrderDto.java", "a/x/OrderService.java", "a/index.vue", "b/index.vue")).toString(), "[a/x/OrderDto.java, b/y/OrderDto.java]");
    eq(Plan.idle("SELECT 쿼리에서 DUE_DATE 칼럼만 조회 (필요 없음)"), true);
    eq(Plan.idle("수정 없음"), true);
    eq(Plan.idle("변경할 필요 없음."), true);
    eq(Plan.idle("remainDays 필드 추가. null 체크는 필요 없음"), false);
    eq(Plan.idle("값이 없으면 빈칸으로 보인다"), false);
    eq(Plan.removes("비고 칼럼을 빼줘") && !Plan.removes("남은 일수를 표시해줘"), true);
    String grows = "### 계획\n1. 파일: a/OrderService.java\n   할 일: 값을 넣는다\n2. 파일: b/OrderList.vue\n   할 일: OrderDto 의 새 필드 (남은 일수) 를 표에 추가\n";
    eq(Plan.parse(grows).forgotten().toString(), "[OrderDto]");
    eq(Plan.parse(grows + "3. 파일: a/OrderDto.java\n   할 일: remainDays 필드 추가\n").forgotten().toString(), "[]");
    eq(Plan.noNeed("selectOrderList 는 이미 DUE_DATE 를 조회하고 있다."), true);
    eq(Plan.noNeed("변경 사항이 없습니다."), true);
    eq(Plan.noNeed("<think>이미 있다</think>DUE_DATE 를 넣었습니다."), false);
    Plan titled = Plan.parse("### 계획\n1. 파일: a/F.vue\n   제목: 날짜를 바꾸면 검색에 반영되게\n   할 일:\n   - onDtChange: `cond.bgnDt` 에 넣는다\n   - required: 뺀다\n   까닭: 빈 값으로 조회된다\n2. 파일: b/G.java\n   할 일: x\n");
    eq(titled.steps().get(0).title(), "날짜를 바꾸면 검색에 반영되게");
    eq(titled.steps().get(0).task(), "- onDtChange: cond.bgnDt 에 넣는다\n- required: 뺀다");
    eq(titled.steps().get(1).title(), "");
    // 제목을 파일보다 먼저 적은 답 · 할 일에 적은 「제목」 칼럼.
    Plan early = Plan.parse("### 계획\n1. 제목: 앞 제목\n   파일: a/F.vue\n   할 일:\n   - 제목: 칼럼 추가\n2. 제목: 뒤 제목\n   파일: b/G.java\n   할 일: x\n");
    eq(early.steps().size(), 2);
    eq(early.steps().get(0).title(), "앞 제목");
    eq(early.steps().get(0).task(), "- 제목: 칼럼 추가");
    eq(early.steps().get(1).title(), "뒤 제목");
    eq(early.steps().get(1).task(), "x");
    eq(Plan.parse(titled.text()), titled);
    eq(Plan.markdown(titled.steps().get(0).task()), "- `onDtChange`: `cond.bgnDt` 에 넣는다\n- `required`: 뺀다\n");
    eq(Plan.markdown("save() 가 TB_ORDER 를 읽는다. API 는 그대로\n\n2. OrderDto.java 의 null 확인"), "- `save()` 가 `TB_ORDER` 를 읽는다. API 는 그대로\n- `OrderDto.java` 의 null 확인\n");
    // 고쳐 달라는 말이 없으면 분석이다.
    for (String q : List.of("이 화면 분석해줘", "저장 흐름 설명해줘", "위험한 코드 있는지 찾아줘", "수정할 곳 알려줘", "왜 null 이 들어가?", "고치지 말고 문제만 봐줘", "고치지 마. 왜 느린지 알려줘", "수정하지 말고 고칠 곳만 알려줘", "분석만 해줘", "이거 수정하면 어떻게 돼?", "저장 처리 흐름", "에러 처리 어떻게 하고 있어?", "정렬 설정 설명해줘", "이거 연결해주는 데가 어디야?", "비교해줘", "소스도 보여줘", "호출하는 곳도 보여줘", "어떤 API 쓰는지 보여줘", "이거 왜 안돼", "이게 어디로", "둘 중 하나 추천해줘", "에러 원인", "이 부분 읽어줘", "이 코드 이해가 안돼", "에러가 왜 나", "에러가 나는 이유", "어디서 오류가 나", "저장하면 에러가 나?", "흐름 좀 짚어줘"))
      eq(q + Plan.explains(q, false), q + true);
    for (String q : List.of("null 체크 추가해줘", "목록에 납기일 보여줘", "버그 찾아서 고쳐줘", "정렬을 최신순으로 바꿔 줄 수 있어?", "조회 조건에 상태를 넣어줘", "쿼리 짜줘", "수량이 비었을 때 막아줘", "null 처리 해줘", "날짜 형식 맞춰 주세요", "버튼 숨겨줄 수 있어?", "수정해줘 속도 개선", "속도 개선해줘", "에러 고쳐줘", "컬럼 추가해줘",
                           "조회 건수도 보여줘", "로딩바 보여줘", "저장 후 재조회 해줘", "금액 콤마 찍어줘", "필수값 체크해줘", "권한 없으면 버튼 안보이게", "글자색 빨간색으로", "재고 조회 화면 개발해줘", "재고 관리 기능 개발", "API 연동해줘", "값이 안 나와", "에러나", "버튼이 안 눌려", "undefined 나와", "조회 결과가 없으면 에러가 나", "저장하면 오류가 나요", "조회하면 에러가 떠", "저장하면 오류가 발생해", "수량이 undefined 로 나와", "합계가 틀리게 나와", "버튼이 두 번 눌려", "중복으로 저장돼", "글자가 깨지네",
                           "selectStockList 에서 네 곳만 고쳐줘.\n1) 날짜 조건을 범위 비교로\nSELECT 컬럼, 주석은 한 글자도 바꾸지 마. 전체를 다시 쓰지 마", "주석은 건드리지 말고 속도 개선해줘"))
      eq(q + Plan.explains(q, false), q + false);
    // 계획을 두고 주고받는 중에는 묻는 말만 분석이다.
    eq(Plan.explains("응 그대로", true), false);
    eq(Plan.explains("2번은 왜 필요해?", true), true);
    eq(Plan.onlyLook("고치지 마") && !Plan.onlyLook("고쳐줘"), true);
    eq(Plan.idle("save() 의 null 처리를 확인한다"), true);
    eq(Plan.idle("save() 를 확인하고 null 체크를 추가한다"), false);
    eq(Plan.idle(""), false);
    eq(Plan.searches("검색: 납기 지연, `partner bid`\n검색: 없음").contains("납기 지연"), true);
    eq(Plan.onlyNeeds("필요: OrderMapper.xml\n검색: 주문 저장"), true);
    eq(brief(Plan.parse("### 계획\n1. 파일: a/B.java\n   제목: 빈 값 막기\n   수정 내용:\n   - save(): null 이면 돌아간다\n   수정 이유: 에러가 난다\n")), "a/B.java|- save(): null 이면 돌아간다|에러가 난다\n");
    // 줄 범위: 괄호 · 여러 범위 · L 표시도 알아듣고, 범위만 적으면 앞 파일의 것이다.
    eq(Plan.needs("필요: OrderService.java 120-260, 300~310, src/a/B.vue(L5~L9), OrderMapper"), List.of("OrderService.java:120~260", "OrderService.java:300~310", "src/a/B.vue:5~9", "OrderMapper"));
    eq(Plan.needs("필요: A.java:7, B.java 260줄~120줄 (저장 부분)"), List.of("A.java:7~7", "B.java:120~260"));
    eq(Plan.needs("필요: 100~150"), List.of());
    // 자리를 못 찾은 묶음은 비슷한 줄을 줄 번호와 함께 알린다.
    String near = Plan.again("class A {\n  int total = sumQty(items);\n}", List.of("int total = sumQty(item);"), List.of(), List.of(), List.of(), List.of(), 0);
    eq(near.contains("2:   int total = sumQty(items);"), true);
    eq(Plan.again("a\nb", List.of("zzzz yyyy"), List.of(), List.of(), List.of(), List.of(), 0).contains("비슷한 줄"), false);
    // 따옴표 · 하이픈을 다르게 적은 답: 소스의 문자로 넣는다.
    eq(put("f(\"a-b\");\ng();\n", "f(“a–b”);\ng();", "f(“a–b”);\nh(“x”);"), "f(\"a-b\");\nh(\"x\");\n");
    eq(put("t = \"“안내”\";\n", "t = \"\"안내\"\";", "t = \"\"안내\"\";\nu();"), "t = \"“안내”\";\nu();\n");
    eq(put("a(\"x\");\na(“x”);\nb();\n", "a(\"x\");", "c();"), "c();\na(“x”);\nb();\n");
    eq(put("a('x');\na('x');\n", "a(‘x’);", "c();"), "a('x');\na('x');\n");
    System.out.println("PlanCheck " + count + " ok");
  }

  private static String put(String text, String search, String to) { return Plan.apply(text, true, "<<<<<<< SEARCH\n" + search + "\n=======\n" + to + "\n>>>>>>> REPLACE").text(); }
}
