package ei.db.front;

import ei.db.ai.AiChat;
import ei.db.ai.AiDig;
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
    eq(Plan.needs("조건 차이를 확인하겠습니다.필요: src/a/IssueTab.vue 239~520"), "[src/a/IssueTab.vue:239~520]");
    eq(Plan.needs("수정이 필요: 없는 문장"), "[]");
    eq(Plan.searches("더 찾겠습니다. 검색: selectIssueStatusCount"), "[selectIssueStatusCount]");
    eq(Plan.other("고칠 파일: `OrderDto.java`"), "OrderDto.java");
    eq(Plan.other("설명만 있다"), "");

    String text = "class A {\n  int a;\n}\n";
    eq(Plan.apply(text, true, "<<<<<<< SEARCH\n  int a;\n=======\n  int a;\n  int b;\n>>>>>>> REPLACE\n").text(), "class A {\n  int a;\n  int b;\n}\n");
    eq(Plan.apply(text, false, "```java\nclass A {}\n```").applied(), 0);
    eq(Plan.fresh("```java\nclass N {}\n```", "N.java"), "class N {}\n");
    eq(Plan.fresh("만들 수 없습니다", "N.java"), null);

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
    // 도구 호출을 Moa 가 읽는 줄로 바꾸면 해석이 그대로 읽는다.
    String tooled = AiDig.TOOLS.said().apply(List.of(
      new AiChat.Call("note", java.util.Map.of("text", "OrderList.vue 120, 창고 조건이 빠짐\nOrderMapper.xml selectList, WH_CD 조건 없음")),
      new AiChat.Call("read_file", java.util.Map.of("path", "OrderService.java")),
      new AiChat.Call("read_file", java.util.Map.of("path", "OrderMapper.xml", "from", 120L, "to", 260L)),
      new AiChat.Call("search", java.util.Map.of("text", "WH_CD | whCd", "scope", "*Mapper.xml")),
      new AiChat.Call("search", java.util.Map.of("text", "handleFileUpload"))));
    eq(Plan.needs(tooled), "[OrderService.java, OrderMapper.xml:120~260]");
    eq(Plan.searches(tooled), "[WH_CD | whCd @ Mapper.xml, handleFileUpload]");
    // 도구로 받은 검색은 정규식 · 괄호 · 쉼표를 그대로 둔다.
    eq(Plan.searches(tooled, true), "[WH_CD | whCd @ *Mapper.xml, handleFileUpload]");
    eq(Plan.searches("검색: 이슈.*공유|공유.*이슈\n검색: MAX(SEQ), 1 @ *Mapper.xml", true), "[이슈.*공유|공유.*이슈, MAX(SEQ), 1 @ *Mapper.xml]");
    // 글로 적은 검색도 여러 줄에 걸쳐 찾는 「.*」 과 「\\(」 는 그대로 둔다.
    eq(Plan.searches("검색: `\\(SELECT.*FROM TB_PIECE`"), "[\\(SELECT.*FROM TB_PIECE]");
    StringBuilder nine = new StringBuilder();
    for (int i = 1; i <= 9; i++) nine.append("필요: File").append(i).append(".java\n");
    eq(Plan.needs(nine.toString()).size(), 9);
    eq(tooled.startsWith("메모: OrderList.vue 120, 창고 조건이 빠짐\n메모: OrderMapper.xml selectList"), true);
    String done = AiDig.TOOLS.said().apply(List.of(new AiChat.Call("finish", java.util.Map.of("cause", "창고 조건이 쿼리에 없다. a.b 는 그대로다. 그래서 다 나온다.", "places", List.of("OrderMapper.xml selectList: WH_CD 조건 추가", "OrderList.vue search")))));
    eq(done, "원인:\n- 창고 조건이 쿼리에 없다.\n- a.b 는 그대로다.\n- 그래서 다 나온다.\n\n고칠 곳:\n- OrderMapper.xml selectList: WH_CD 조건 추가\n- OrderList.vue search\n");
    eq(AiDig.places(done), "[OrderMapper.xml, OrderList.vue]");
    eq(AiDig.sentences("서버가 「제출할 수 없습니다. 사양서를 작성해 주세요.」 를 던진다. 화면은 그대로다.").toString(), "[서버가 「제출할 수 없습니다. 사양서를 작성해 주세요.」 를 던진다., 화면은 그대로다.]");
    ei.db.ai.AiNote causeNote = new ei.db.ai.AiNote("q");
    causeNote.said(done);
    eq(causeNote.found().contains("## 찾은 원인\n원인:\n- 창고 조건이 쿼리에 없다.") && causeNote.found().contains("- OrderList.vue search"), true);
    eq(Plan.needs(done) + "" + Plan.searches(done), "[][]");
    eq(AiDig.question(AiDig.TOOLS.said().apply(List.of(new AiChat.Call("ask_user", java.util.Map.of("question", "어느 화면인가요?"))))), "어느 화면인가요?");
    ei.db.ai.Json.parse(AiDig.TOOLS.json());
    String mixed = "메모: 본 것\n\n필요: 검색: handleFileUpload\n필요: 검색: mapsUseYn\n\n있어야 확정할 수 있다.\n";
    eq(Plan.searches(mixed), "[handleFileUpload, mapsUseYn]");
    eq(Plan.needs(mixed), "[]");
    List<String> editable = AiRules.editable("- 먼저 볼 곳: order-api\n- 수정 범위: order-api, order-web/src/modules/order\n");
    eq(editable, "[order-api, order-web/src/modules/order]");
    eq(AiRules.under("C:\\w\\order-web\\src\\modules\\order\\A.vue", editable), true);
    eq(AiRules.under("C:/w/order-web/src/modules/project/A.vue", editable), false);
    eq(AiRules.editable("- 표는 CommonGrid"), "[]");
    eq(AiRules.editableNote(List.of()), "");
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
    removes();
    others();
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
    // 앞에서 말한 대로 하라는 말뿐이면 고쳐 달라는 것이다.
    for (String q : List.of("진행", "응", "ㅇㅇ 진행", "위대로 진행", "네 진행해줘", "진행해 주세요.", "그대로 진행해줘", "좋아 적용해줘", "ㅇㅋ", "계획대로 진행하자")) eq(q + Plan.goes(q) + Plan.explains(q, false), q + "truefalse");
    for (String q : List.of("진행 상태가 이상해", "응 근데 왜 그래?", "주문 수정해줘", "진행률 표시해줘")) eq(q + Plan.goes(q), q + false);
    // 증상만 말한 것도 고쳐 달라는 말이다.
    for (String q : List.of("부품 삭제했는데 계속 남아 있어", "색이 안 나오는 게 있어요", "같은 부품을 두 번 넣어도 저장돼", "참조 번호가 안 따라와요", "저장하면 내용이 날아가", "반려했는데 상태가 그대로예요", "제출일이 하루 전으로 나와요", "건수가 목록이랑 달라", "데이터가 안 보여요", "날짜가 하루 밀려", "분류가 비어요", "버튼이 사라졌어요", "미사용 창고도 나와", "필수인데 그냥 저장돼요", "저장이 되지 않는다")) {
      eq(q + Plan.explains(q, false), q + false);
    }
    String five = "1. 부품 삭제했는데 계속 남아 있어\n\n2. 다시 추가하면 ORA-01427 에러 나\n\n3. 색이 안 나오는 게 있어";
    eq(Plan.explains(five, false) + "" + Plan.explains("아래 3가지 문제점 우선 검토 해줘\n\n" + five, false) + Plan.explains("아래 3가지 고쳐줘\n\n" + five, false) + Plan.explains("검토하고 고쳐줘\n" + five, false), "falsetruefalsefalse");
    for (String q : List.of("이 버튼 누르면 어떻게 돼", "삭제하는 곳 있어", "공통 유틸 있어?", "왜 안 나와", "이 쿼리가 이해가 안 돼", "계속 남아 있어?", "주문 목록 흐름", "이거 어디서 저장돼")) eq(q + Plan.explains(q, false), q + true);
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

  /** 코드를 지우라는 말만 가린다. 지우는 기능 · 삭제 여부 · 값에서 빼는 것은 아니다. */
  private static void removes() {
    for (String s : List.of("비고 칼럼 삭제해줘", "비고 칼럼을 빼줘", "미사용 메서드 제거", "custNm 조건 삭제", "불필요한 조인 없애줘", "주석 지워줘", "이 필드 제거하고 싶어", "사용 안하는 import 삭제 부탁해", "SELECT 에서 비고를 뺀다",
                            "조건을 삭제하고 정렬을 추가해줘", "로그를 지우고 저장만 해줘", "(+) 조인을 빼고 스칼라 서브쿼리로 바꿔줘", "등록할 때 시퀀스 selectKey 빼고 INSERT 에 바로 쓰게 해줘", "배송일 칼럼 빼줘", "이 조건은 빼고 조회해줘", "엑셀 버튼을 없애줘",
                            "비고 제거", "- saveOrder: 안 쓰는 변수를 삭제한다", "orderMemo 를 삭제한다", "- selectOrderList: NVL 을 뺀다", "@Transactional 제거해주세요", "이거 지워줘", "삭제 버튼 제거해줘", "삭제 기능은 빼줘", "더 이상 쓰지 않는 로그 삭제할 것", "화면에서 전화번호 빼줘",
                            "중복 코드 제거하고 공통 메서드로 뽑아줘", "저장할 때 뜨는 알림 지워줘", "비고는 목록에서 빼줘", "로그인할 때 비밀번호 검사 빼줘"))
      eq(s + Plan.removes(s), s + true);
    for (String s : List.of("주문 삭제 기능 추가해줘", "주문 삭제 기능을 추가해줘", "주문 삭제 API 만들어줘", "삭제 여부(DEL_YN) 조건 추가해줘", "삭제 여부를 조건으로 받을 수 있게 해줘", "삭제된 주문도 조회되게 해줘", "할인 금액을 빼고 합계를 보여줘", "첨부파일 삭제 시 이력 남겨줘",
                            "주문 삭제하는 메서드 추가해줘", "삭제할 때 권한 확인", "- deleteOrder: 주문을 삭제한다", "- deleteOrder: orderNo 로 삭제한다", "삭제해도 되는지 확인하는 로직 추가", "남은 일수를 표시해줘", "삭제를 여러 건으로 바꿔줘", "삭제 로그 추가해줘",
                            "삭제여부 컬럼도 목록에 보이게 해줘. 삭제된 사용자도 구분하게", "상세랑 삭제에 userId 빈값 체크 넣어줘", "삭제 결과에 메시지도 내려줘", "삭제에 롤백 조건 넣어줘", "삭제할 때 자기 자신은 못 지우게 해줘", "updateUser 에서 수정자 null 이면 빼고 저장해줘",
                            "삭제 버튼 추가해줘", "선택한 주문을 일괄 삭제해줘", "버튼을 누르면 삭제하고 목록을 다시 조회해줘", "전화번호에서 하이픈을 빼고 저장해줘", "앞뒤 공백을 제거해줘", "목록에서 중복 제거해줘", "취소된 건은 빼고 보여줘", "- deleteFile: 첨부 파일을 삭제한다",
                            "TB_ORDER 를 삭제하고 이력을 남긴다", "- deleteOrder: 주문 삭제", "deleteOrder 를 호출하게 해줘", "삭제 요청 목록 조회 추가해줘", "휴지통에서 지운 주문을 복구해줘",
                            "회원 삭제할 때 주문도 같이 지워줘", "게시글을 지우면 첨부파일도 지워줘", "주문을 삭제하면 이력도 삭제해줘", "삭제된 주문은 목록에서 빼줘", "중복 제거하고 정렬해줘"))
      eq(s + Plan.removes(s), s + false);
  }

  /** 다른 파일의 이름 아래 쓴 묶음과 코드 블록은 이번 파일의 것이 아니다. */
  private static void others() {
    String own = block("  int save(Order o);", "  int save(Order o);\n  int cancel(Order o);");
    String other = block("  int update(Order o);", "  int update(Order o);\n  int cancel(Order o);");
    String both = block("  Order one(long no);", "  Order one(long no);\n  int cancels(List<Long> nos);");
    java.util.Map<String, String> texts = java.util.Map.of("OrderService.java", "interface OrderService {\n  Order one(long no);\n  int save(Order o);\n}\n", "OrderMapper.java", "interface OrderMapper {\n  Order one(long no);\n  int update(Order o);\n}\n");
    java.util.function.BiFunction<String, String, Boolean> fits = (f, b) -> texts.containsKey(f) ? AiEdits.piece(texts.get(f), b).failed().isEmpty() : null;
    List<String[]> left = new java.util.ArrayList<>();
    String said = "OrderService.java\n" + own + "`com/a/OrderMapper.java`:\n" + both + other;
    String mine = Plan.mine(said, "OrderService.java", fits, left);
    eq(mine.contains(own.strip()) && !mine.contains(both.strip()) && !mine.contains(other.strip()), true);
    eq(left.size() + left.get(0)[0] + left.get(1)[0], "2OrderMapper.javaOrderMapper.java");
    // 이름만 말했거나, 그 파일에는 없는 줄이거나, 이름을 적지 않은 묶음은 그대로 둔다.
    for (String s : List.of(own, "OrderMapper.java 의 update 를 부른다.\n" + own, "`OrderMapper.java` 에 있는 one 과 같은 자리\n" + both, "OrderDto.java 의 값을 쓴다\n" + own, "`OrderMapper.java`\n" + block("  int nothing();", "  int x();"))) {
      left.clear();
      eq(Plan.mine(s, "OrderService.java", fits, left).contains("SEARCH") && left.isEmpty(), true);
    }
    // 모르는 파일의 이름 아래 있고 이번 파일에 없는 줄이면 뺀다.
    eq(Plan.mine("OrderDto.java\n" + block("  private long no;", "  private String no;"), "OrderService.java", fits, left).contains("SEARCH"), false);

    String itf = "public interface CancelService {\n  int cancel(long no);\n}\n";
    String impl = "@Service\npublic class CancelServiceImpl implements CancelService {\n  @Override\n  public int cancel(long no) { return 0; }\n}\n";
    String two = "```java\n" + itf + "```\n```java\n" + impl + "```\n";
    eq(Plan.fresh(two, "CancelService.java"), itf);
    eq(Plan.fresh(two, "CancelServiceImpl.java"), impl);
    eq(Plan.fresh("```java\n// class CancelService 를 쓴다\n" + impl + "```", "CancelService.java"), null);
    eq(Plan.fresh("```java\n" + itf + "```\n```xml\n<mapper namespace=\"a.CancelMapper\">\n</mapper>\n```", "CancelMapper.xml"), "<mapper namespace=\"a.CancelMapper\">\n</mapper>\n");
    eq(Plan.fresh("```java\n" + itf + "```", "CancelMapper.xml"), null);
    eq(Plan.fresh("```vue\n<template/>\n```\n```js\nconst a = 1\nconst b = 2\n```", "Cancel.vue"), "const a = 1\nconst b = 2\n");

    // 쓰다 끊긴 묶음은 표시 줄이 아니라 찾던 줄과 비슷한 곳을 보인다.
    String text = "class A {\n  @RequestMapping(\"/a\")\n  String a() {\n    x();\n    return \"order/list\";\n  }\n}";
    eq(Plan.again(text, List.of("<<<<<<< SEARCH\n    return \"order/list\";\n=======\n    model.add("), List.of(), List.of(), List.of(), List.of(), 0).contains("5:     return"), true);
  }

  private static String block(String search, String to) { return "<<<<<<< SEARCH\n" + search + "\n=======\n" + to + "\n>>>>>>> REPLACE\n"; }

  private static String put(String text, String search, String to) { return Plan.apply(text, true, "<<<<<<< SEARCH\n" + search + "\n=======\n" + to + "\n>>>>>>> REPLACE").text(); }
}
