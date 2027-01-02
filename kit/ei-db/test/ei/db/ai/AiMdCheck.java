package ei.db.ai;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** AiMd 점검: 「진행」 알아보기, 정리의 모양, 파일. */
public final class AiMdCheck {
  public static void main(String[] args) throws Exception {
    go();
    shape();
    bare();
    files();
    System.out.println("AiMdCheck 통과");
  }

  private static void go() {
    for (String s : List.of("진행", "진행.", "진행!", "진행해", "진행해줘", "진행해주세요", "진행 해줘", "진행하자", "진행합시다", "진행하세요", "진행시켜", "진행ㄱㄱ", "진행 부탁해", "진행 부탁드립니다", "착수", "착수해", "착수해줘", "착수하자", "네, 이대로 진행",
                            "응 진행", "네 진행해주세요!", "ㅇㅇ 진행ㅋㅋ", "그럼 이대로 진행해줘", "추천대로 진행해줘", "1번은 추천대로, 2번은 전체로. 진행해줘", "1. 전체\n2. 등록한 사람만\n\n진행", "진행해줘\n1번은 전체로", "3번 화면은 수정하지 말고 진행해줘", "진행해줘 감사합니다", "좋아 바로 착수", "전부 추천대로 진행", "그럼 이걸로 진행해봐", "문제 없으면 진행해줘", "진행하면 돼", "배열로 하고 진행", "1번 추천대로, 2번은 빼고 착수", "전부 추천대로, 진행", "진행, 1번은 전체로", "진행ㅇㅇ", "응응 진행진행", "이력 빼고 진행해", "그렇게 하면 되겠다 진행해줘", "배열로 진행해줘", "1번은 전체로, 2번은 등록자만 진행해줘", "확인했어 진행해", "얼른 진행해줘", "이제 진짜 진행해줘", "수고했어 이제 진행해줘", "문제 없어 보이니 진행해줘", "그 정도면 됐어 진행하자", "주석은 짧게 달고 진행해줘", "이름만 orderNo 로 바꿔서 진행해줘", "칼럼 추가하고 진행해")) eq(s, AiMd.go(s, false), AiMd.Go.GO);
    for (String s : List.of("진행 하지마", "착수 하지마", "진행하지 마", "착수하지 말고", "아직 수정하지 마", "진행하지마", "진행하지 마세요", "진행 하지말고", "착수 하지말고", "진행하지 말아줘", "아직 수정하지마", "아직 진행 하지마", "잠깐", "잠깐만 기다려줘", "아직", "보류", "진행은 하지 마", "진행 하지말고 2번부터 다시 봐줘", "아직 코드 쓰지마", "아직 진행하지 말아줘", "아직 착수하지 말아줘", "진행하라고 할 때까지 기다려", "내가 진행이라고 할때까지 하지마", "진행 ㄴㄴ", "진행 안 해도 돼", "진행하면 안돼")) eq(s, AiMd.go(s, false), AiMd.Go.HOLD);
    for (String s : List.of("진행할까?", "진행해도 돼?", "진행해도 될까?", "진행해줘?", "진행 전에 하나만 더", "진행하기 전에 잠깐 진행", "아직 저장 안 된 건도 넣고 진행", "진행은 이따가", "착수할까요?", "진행할게", "착수해도 될까?", "진행해줄래?", "진행 해줄수있어?", "진행할 수 있어?", "진행 가능해?", "내일 진행하자", "2번 답이 정해지면 진행하자", "진행하면 될 것 같아", "팀장님한테 물어보고 진행할게", "상태가 진행", "상태값은 대기, 진행, 완료 로 해줘", "상태값은 대기, 완료, 진행", "완료 대신 진행", "1번은 진행, 2번은 완료 상태로", "내가 말하면 그때 진행해", "내가 확인하고 진행하자", "다음주에 진행해줘", "퇴근하고 진행해줘", "1번 답 오면 진행해줘", "2번 확정되면 그때 진행", "점심 먹고 진행하자", "월요일에 진행해줘", "오후에 진행하자", "회의하고 나서 진행해", "내가 다시 말할때 진행해", "명절 지나고 진행하자", "디비 반영된 다음에 진행해줘", "커피 한잔 하고 진행하자", "30분 뒤에 진행해줘", "1번 승인 난 뒤에 진행해줘", "배포 끝나는대로 진행해줘", "승인 나는 즉시 착수해줘", "밥 먹고 진행하자", "배포하고 진행해줘")) eq(s, AiMd.go(s, false), AiMd.Go.UNSURE);
    for (String s : List.of("상태가 진행중일때에도 공유대상 수정이 가능해야 한다", "상태가 진행중일 때도 되게 해줘", "진행중일 때도 수정 가능해야 해", "진행률이 안 나와", "진행률 칼럼 추가해줘", "진행 상태도 같이 보여줘", "진행된 건은 빼줘", "진행하는 화면에서도 같아", "1번은 전체로 해줘", "코드 써줘", "수정해줘", "네", "미진행 건만 보여줘", "아직 저장 안 된 건은 빼줘", "2번은 화면을 고치지 말고 조회만 바꿔줘", "추천대로")) eq(s, AiMd.go(s, false), AiMd.Go.NONE);
    // 긴 글의 끝에 한 낱말만 있으면 믿지 않는다.
    eq("긴 글", AiMd.go("조회 조건을 바꿔 줘. ".repeat(20) + "\n구분: 진행", false), AiMd.Go.UNSURE);
    // 코드를 쓴 뒤에는 「진행」 만 적은 글이라야 다시 쓴다.
    eq("다시", AiMd.go("응 진행해줘", true), AiMd.Go.GO);
    eq("새 요청", AiMd.go("이번에는 목록에 등록일 칼럼을 넣고 진행해줘", true), AiMd.Go.NONE);
    eq("혼자", AiMd.alone("진행 하지마"), true);
    for (String s : List.of("착수해도 될까?", "이제 진행해도 되나", "진행은 아직이야", "진행은 좀 있다가", "진행 해줄수있어?", "진행 가능해?", "이대로 만들어줘", "코드 써줘", "좋아 가자", "진행하라고 할 때까지 기다려", "진행해도 될 것 같아", "착수해도 될꺼 같은데", "이대로 착수해도 문제 없을까?", "이제 코드 짜도 될까?", "착수해볼까?")) eq("혼자 " + s, AiMd.alone(s), true);
    for (String s : List.of("진행 하지말고 질문 더 해줘", "2번은 배열, 진행은 아직", "버튼 만들어줘", "내일 등록한 건도 넣고 진행", "1번 배열로 하고 착수해도 될까?")) eq("혼자 아님 " + s, AiMd.alone(s), false);
    eq("혼자 아님", AiMd.alone("2번은 전체야 아직 진행 하지마"), false);
    eq("파일 이름", AiMd.alone("진행 OrderList.vue"), false);
  }

  private static void shape() {
    // 받은 글 모양 1: 제목 없이, 묻는 것을 한 줄에 몰아 적고 추천도 붙여 적음.
    String raw = """
      **이해한 요청**
      주문이 진행 중일 때도 담당자를 바꿀 수 있어야 한다. 다 되면 상세 화면의 변경 버튼이 눌린다. 지금은 안내만 나온다.
      ## 원인
      - `OrderService.save()` 가 상태를 보고 막는다.
      ## 고칠 곳
      1) `OrderService.java` 의 `save`: 상태 검사를 뺀다. 2) `OrderDetail.vue` 의 버튼 조건을 바꾼다.
      ## 확인이 필요한 것
      1) 완료된 주문도 바꿀 수 있어야 하나요? 추천: 안 됨 — 완료 뒤에는 이력이 어긋날 수 있습니다. 2) 바뀐 담당자에게 메일을 보낼까요? (추천: 보냄)
      ## 손대지 않는 곳
      - `OrderList.vue`: 조회만 한다.
      """;
    eq("정리다", AiMd.is(raw), true);
    String md = AiMd.shaped(raw);
    eq("모양", md, """
      # 주문이 진행 중일 때도 담당자를 바꿀 수 있어야 한다

      ## 이해한 요청

      - 주문이 진행 중일 때도 담당자를 바꿀 수 있어야 한다. 다 되면 상세 화면의 변경 버튼이 눌린다.
        - 지금은 안내만 나온다.

      ## 원인

      - `OrderService.save()` 가 상태를 보고 막는다.

      ## 고칠 곳

      1. `OrderService.java` 의 `save`: 상태 검사를 뺀다.
      2. `OrderDetail.vue` 의 버튼 조건을 바꾼다.

      ## 손대지 않는 곳

      - `OrderList.vue`: 조회만 한다.

      ## 확인이 필요한 것

      1. 완료된 주문도 바꿀 수 있어야 하나요?
         - 추천: 안 됨
         - 까닭: 완료 뒤에는 이력이 어긋날 수 있습니다.

      2. 바뀐 담당자에게 메일을 보낼까요?
         - 추천: 보냄
      """);
    eq("두 번 다듬어도 같다", AiMd.shaped(md), md);
    eq("묻는 수", AiMd.questions(md), 2);
    eq("파일", AiMd.files(md), Set.of("OrderService.java", "OrderDetail.vue"));
    eq("복사", AiMd.copy(md), """
      [주문이 진행 중일 때도 담당자를 바꿀 수 있어야 한다] 확인 부탁드립니다.

      1. 완료된 주문도 바꿀 수 있어야 하나요?
         추천: 안 됨
         까닭: 완료 뒤에는 이력이 어긋날 수 있습니다.

      2. 바뀐 담당자에게 메일을 보낼까요?
         추천: 보냄
      """);

    // 2: 새로 만드는 일. 빠진 제목은 채우고 묻는 것이 없으면 없음.
    String fresh = AiMd.shaped("""
      # 공지 목록 화면

      ## 이해한 요청
      * 공지를 검색하고 등록한다.
      ## 만들 곳
      - `NoticeList.vue` (새 파일): 목록
      - `NoticeService.java`: `BoardService.java` 처럼 조회를 만든다
      ## 확인이 필요한 것
      없음
      """);
    has(fresh, "# 공지 목록 화면\n", "## 확인이 필요한 것\n\n- 없음");
    eq("적지 않은 제목은 없다", fresh.contains("## 원인") || fresh.contains("## 따라 할 것") || fresh.contains("## 손대지 않는 곳"), false);
    eq("부르는 파일은 세지 않는다", AiMd.files(fresh), Set.of("NoticeList.vue", "NoticeService.java"));
    eq("물을 것 없음", AiMd.copy(fresh), "");
    eq("물을 것 없음 수", AiMd.questions(fresh), 0);

    // 처음 정리는 늘 묻고, 답을 받은 뒤의 정리는 정해진 것을 잃지 않는다.
    String asked = AiMd.asking(fresh, null);
    has(asked, "## 확인이 필요한 것\n\n1. 「공지를 검색하고 등록한다」 로 이해했습니다. 맞나요?\n   - 추천: ");
    eq("묻는다", AiMd.questions(asked), 1);
    eq("다듬어도 같다", AiMd.shaped(asked), asked);
    eq("물은 정리는 그대로", AiMd.asking(md, null), md);
    String settled = AiMd.shaped(md.replace("## 확인이 필요한 것", "## 정해진 것\n- 완료된 주문은 바꾸지 않는다\n\n## 확인이 필요한 것"));
    has(settled, "## 정해진 것\n\n- 완료된 주문은 바꾸지 않는다\n\n## 확인이 필요한 것\n\n1. ");
    eq("되살린다", AiMd.asking(md, settled), settled);
    String more = settled.replace("바꾸지 않는다", "모두 바꾼다");
    eq("고친 답이 맞다", AiMd.asking(more, settled), more);
    String none = AiMd.shaped(settled.substring(0, settled.indexOf("## 확인이 필요한 것")) + "## 확인이 필요한 것\n더 정할 것이 없습니다.");
    eq("더 물을 것 없음", AiMd.questions(AiMd.asking(none, settled)), 0);
    // 정해진 것이 하나라도 사라지면 안다. 말을 다듬었거나 다른 제목 아래로 옮긴 것은 괜찮다.
    String two = settled.replace("- 완료된 주문은 바꾸지 않는다", "- 완료된 주문은 바꾸지 않는다\n- 담당자가 없으면 저장을 막는다");
    eq("하나만 빠짐", AiMd.forgotten(two, settled), List.of("담당자가 없으면 저장을 막는다"));
    eq("그대로", AiMd.forgotten(two, two), List.of());
    eq("다듬음", AiMd.forgotten(two, two.replace("바꾸지 않는다", "바꾸지 않음(조회만)")), List.of());
    eq("다시 물으면 빠진 것", AiMd.forgotten(two, settled.replace("1. ", "1. 담당자가 없으면 저장을 막을까요?\n\n2. ")), List.of("담당자가 없으면 저장을 막는다"));
    eq("뒤집힘", AiMd.flipped(two, two.replace("저장을 막는다", "저장을 막지 않는다")), List.of("담당자가 없으면 저장을 막는다 → 담당자가 없으면 저장을 막지 않는다"));
    eq("뒤집힘", AiMd.flipped(two, two.replace("바꾸지 않는다", "모두 바꾼다")), List.of("완료된 주문은 바꾸지 않는다 → 완료된 주문은 모두 바꾼다"));
    eq("다듬으면 그대로", AiMd.flipped(two, two.replace("바꾸지 않는다", "바꾸지 않음(조회만)")), List.of());
    eq("같으면 그대로", AiMd.flipped(two, two), List.of());
    eq("정해진 뒤 「아직」 이 빠진 것은 뒤집힘이 아니다", AiMd.flipped(two.replace("저장을 막는다", "저장을 막는다. 알릴 사람은 아직 정해지지 않았다."), two), List.of());
    // 고칠 곳에 적었어도 고치지 않겠다는 파일은 세지 않는다.
    eq("고칠 곳의 경로", AiMd.paths("## 고칠 곳\n- `web\\src\\A.vue` save: 막는다\n- …/b/B.java 의 C.java 호출\n- src/D.java: 새 파일\n- E.xml 은 변경 없음\n- F.xml: 조건을 더한다\n\n## 손대지 않는 곳\n- G.java\n"), Set.of("web/src/A.vue", "b/B.java", "F.xml"));
    eq("점이 든 이름과 여러 모양의 경로", AiMd.targets("## 고칠 곳\n- `vite.config.js`: 프록시\n- src/order.service.ts: 저장\n- `@/views/a/index.vue`: 막는다\n- /src/views/b/index.vue: 막는다\n- ./C.java: 막는다\n- D.java 는 고칠 것이 없다\n"), Set.of("vite.config.js", "src/order.service.ts", "views/a/index.vue", "src/views/b/index.vue", "C.java"));
    eq("나란히 적은 파일", AiMd.targets("## 고칠 곳\n- `A.vue`, `B.vue` 와 C.js: 저장을 막고 D.js 를 부른다\n- E.java 의 F.java 호출\n"), Set.of("A.vue", "B.vue", "C.js", "E.java"));
    eq("짝을 붙여 나란히 적은 파일", AiMd.targets("## 고칠 곳\n- `a/A.java`와 XML, `B.java`와 XML, `C.java`: 조건을 더한다\n"), Set.of("a/A.java", "B.java", "C.java"));
    eq("파일마다 할 일을 적은 줄", AiMd.targets("## 고칠 곳\n- `A.java`에 D.java 를 부르는 메서드(값이 없으면 막음) 추가, `B.java`에 필드 추가, C.java에 있는 것처럼 한다\n"), Set.of("A.java", "B.java"));
    eq("세지 않은 파일", AiMd.aside("## 고칠 곳\n- `A.java`: D.java 를 부른다\n## 손대지 않는 곳\n- E.java\n"), Set.of("D.java"));
    eq("고친 뒤 덧붙인 말", AiMd.targets("## 고칠 곳\n- A.xml: 조건을 더한다. selectB 는 쓰지 않아 손대지 않는다\n- B.java: 막고 다른 것은 바꾸지 않는다\n- C.java 는 고치지 않는다\n- 백엔드 D.java · 프론트 E.vue: 더한다\n- 백엔드: F.java, 프론트: G.vue\n"), Set.of("A.xml", "B.java", "D.java", "E.vue", "F.java", "G.vue"));
    eq("통째로 두겠다는 말이 뒤에 있다", AiMd.targets("## 고칠 곳\n- `a/A.java` — 12번째 줄의 `throw`는 다른 곳에도 많이 쓰이고, 예외를 상속이라 타입상 문제는 없다. 에디터가 의존성을 다시 읽지 못한 것으로 보고 코드 변경 없이 두되, 로그로 남기도록 한다.\n- B.java: 저장을 막는다. 코드는 그대로 두는 곳이 많다\n- C.vue: 이름만 쓰인다. 이 파일은 고치지 않는다\n"), Set.of("B.java"));
    Map<String, Set<String>> stems = Map.of("OrderService", Set.of("OrderService.java"), "OrderDto", Set.of("OrderDto.java"), "OrderMapper", new TreeSet<>(Set.of("OrderMapper.java", "OrderMapper.xml")), "orders", Set.of("orders.js"));
    String bare = "## 고칠 곳\n- OrderService.save: OrderDto 를 받는다\n- 백엔드: `OrderService.load` · 프론트: `orders`\n- 백엔드: OrderDto · 화면: OrderDto\n- 등록 화면: OrderDto 에 담는다\n- **OrderDto**, `OrderMapper`: 칼럼\n- orders 를 읽는다\n- `orders`: 주소\n- OrderService 는 고칠 것이 없다\n- com/a/OrderService.java: 그대로\n- src/OrderDto/ 폴더\n\n## 손대지 않는 곳\n- OrderService\n";
    String named = bare.replace("백엔드: OrderDto · 화면: OrderDto", "백엔드: OrderDto.java · 화면: OrderDto.java").replace("OrderService.save:", "OrderService.java save:").replace("`OrderService.load`", "`OrderService.java` `load`").replace("**OrderDto**", "**OrderDto.java**").replace("`orders`", "`orders.js`");
    eq("확장자 없이 적은 이름", AiMd.named(bare, s -> stems.getOrDefault(s, Set.of()), false), named);
    eq("확장자가 여럿", AiMd.named(bare, s -> stems.getOrDefault(s, Set.of()), true), named.replace("`OrderMapper`", "`OrderMapper.java, OrderMapper.xml`"));
    // 파일을 적은 항목의 설명에 나온 타입 · 부르는 이름은 파일로 바꾸지 않는다.
    String under = "## 만들 곳\n- `a/OrderIn.java` (새 파일) — `OrderService.save`를 부른다.\n  - 본문을 `List<OrderDto>` 로 읽는다. `OrderService.save`가 던지는 예외도 잡는다.\n  - `orders` 주소\n  - 주소는 `orders`에 더한다\n- 등록 화면\n  - 값을 OrderDto 로 받는다\n- Map<String, OrderDto> 를 돌려주는 OrderService 조회\n- 수량 < 10 이면 막는 OrderService\n";
    eq("설명에 나온 이름", AiMd.named(under, s -> stems.getOrDefault(s, Set.of()), true), under.replace("- `orders` 주소", "- `orders.js` 주소").replace("`orders`에", "`orders.js`에").replace("값을 OrderDto", "값을 OrderDto.java").replace("돌려주는 OrderService", "돌려주는 OrderService.java").replace("막는 OrderService", "막는 OrderService.java"));
    // 한 문장에 길게 이은 차례는 마디마다 한 줄. 괄호 안과 뒤 마디에 파일이 있는 것은 나누지 않는다.
    String chain = "수신 차례는 다음과 같다: 본문이 비어 있지 않으면 목록으로 읽고, 공통코드(쓰는 것만 보고, 없으면 빈 것)가 비어 있으면 예외를 던지며, 번호나 품번이 없는 줄은 건너뛰고, 같은 번호가 이미 저장되어 있으면 그 줄도 건너뛰고, 그 밖의 줄은 미처리 상태로 저장한다.";
    String cut = AiMd.shaped("# 수신\n\n## 만들 곳\n\n- a/OrderIn.java (새 파일)\n  - " + chain + "\n\n## 이해한 요청\n\n- 받기\n\n## 확인이 필요한 것\n\n- 없음\n");
    eq("이어 적은 차례", cut.contains("  - 수신 차례는 다음과 같다: 본문이 비어 있지 않으면 목록으로 읽고,\n    - 공통코드(쓰는 것만 보고, 없으면 빈 것)가 비어 있으면 예외를 던지며,\n    - 번호나 품번이 없는 줄은 건너뛰고,\n    - 같은 번호"), true);
    eq("다시 다듬어도 같다", AiMd.shaped(cut), cut);
    eq("뒤 마디의 파일", AiMd.shaped("# 수신\n\n## 만들 곳\n\n- " + chain.replace("번호나 품번", "`B.java` 의 품번") + "\n").contains("읽고, 공통코드"), true);
    eq("파일 없는 줄", AiMd.fileless("## 고칠 곳\n- 등록 화면: 칸을 더한다\n  - 이유 칸\n- 목록 화면\n  - List.vue: 표시\n- DB: 칼럼 두 개\n- A.java: 저장\n- 배치는 고치지 않는다\n- 조회 쿼리에 조건\n"), List.of("등록 화면: 칸을 더한다", "조회 쿼리에 조건"));
    eq("고치지 않는 파일", AiMd.files("## 고칠 곳\n- `A.java`: 저장을 막는다\n  - `routes.js`: 이미 있어 새로 등록하지 않는다\n- `B.vue`: 지운 건은 보이지 않게 한다\n- C.xml 은 변경 없음\n- D.java: 같이 고치지 않으면 안 된다\n"), Set.of("A.java", "B.vue", "D.java"));
    eq("딸린 줄에서 말만 한 파일", AiMd.targets("## 만들 곳\n- `a/OrderController.java` — 다시 보내는 엔드포인트 추가. `SendService.send(id)`를 부른다.\n  - `OrderTrxService.java`의 트랜잭션 메서드를 거치지 않고, `SendService.java`에 직접 연결한다.\n  - 주문 조회 쿼리(`SendMapper.xml`의 `selectList`)는 이미 `STATUS='DONE'` · 삭제되지 않은 것만 걸러낸다.\n- `b/ItemPopup.vue` — 단추를 둔다. 승인된 때만 보인다.\n  - `ItemPage.vue` 상단에는 두지 않는다.\n  - `ItemApi.js`: 실패하면 저장되지 않고 안내만 나오게 한다\n  - `ItemMapper.xml`의 `selectItem`에 조건 추가\n  - `E.java`의 목록에 지운 건이 보이지 않고 걸러지게 한다\n  - `F.xml`은 이미 승인된 건도 읽어서 조건을 더한다\n- 백엔드\n  - `C.java`: 더한다\n  - D.java 에 필드 추가\n"), Set.of("a/OrderController.java", "b/ItemPopup.vue", "ItemApi.js", "ItemMapper.xml", "E.java", "F.xml", "C.java", "D.java"));
    // 진행하면 남은 질문은 정해진 것이 된다. 같이 적은 말이 추천보다 먼저다.
    String went = AiMd.agreed(settled, "추천대로 진행해줘");
    eq("남은 질문 없음", AiMd.questions(went), 0);
    has(went, "- 완료된 주문은 바꾸지 않는다\n- 완료된 주문도 바꿀 수 있어야 하나요?\n  - 추천대로: ", "- 바뀐 담당자에게 메일을 보낼까요?\n  - 추천대로: 보냄", "## 확인이 필요한 것\n\n- 없음");
    eq("다듬어도 같다", AiMd.shaped(went), went);
    eq("한 번 더", AiMd.agreed(went, "진행"), went);
    has(AiMd.agreed(md, "2번은 보내지 말고\n진행해줘"), "## 정해진 것\n\n- 진행하라며 적은 말(추천보다 먼저 따른다): 2번은 보내지 말고 진행해줘\n", "- (2번) 바뀐 담당자에게 메일을 보낼까요?\n  - 적은 말에 답이 없으면 추천대로: 보냄");
    has(AiMd.agreed(asked, "진행"), "## 확인이 필요한 것\n\n- 없음");
    eq("이해했는지 묻는 것은 옮기지 않는다", AiMd.agreed(asked, "진행").contains("정해진 것"), false);
    // 답하지 않은 질문이 말없이 사라지면 안다. 정해졌거나 더 좁혀 다시 물었으면 괜찮다.
    eq("하나만 정하고 둘 다 지움", AiMd.gone(md, none, "완료된 건은 안 돼"), List.of("완료된 주문도 바꿀 수 있어야 하나요?", "바뀐 담당자에게 메일을 보낼까요?"));
    eq("그대로 물음", AiMd.gone(md, md, "글쎄"), List.of());
    eq("하나 정하고 하나 남음", AiMd.gone(md, settled.replace("2. 바뀐 담당자에게 메일을 보낼까요?\n   - 추천: 보냄\n", ""), "완료된 건은 안 돼"), List.of());
    eq("모두 추천대로", AiMd.gone(md, none, "다 추천대로 해줘"), List.of());
    eq("번호마다 추천대로", AiMd.gone(md, none, "1번 추천 대로\n2번 추천 대로"), List.of());
    eq("한 번호만 추천대로", AiMd.gone(md, none, "1번 추천 대로").size(), 2);
    eq("한 번호는 모름", AiMd.gone(md, none, "1번 추천대로\n2번은 아직 몰라").size(), 2);
    eq("네", AiMd.gone(md, none, "네 추천대로"), List.of());
    eq("Moa 가 더한 질문은 답이 없어도 된다", AiMd.gone(asked, asked.replaceAll("(?s)1\\. 「.*", "- 없음\n"), "엑셀도 고쳐 줘"), List.of());
    eq("같은 일", AiMd.same(md, more), true);
    eq("다른 일", AiMd.same(md, fresh), false);

    // 3: 굵은 추천 · 까닭과 딸린 줄, 글머리표로 물은 것, 제목 앞의 말, 모르는 제목.
    String third = AiMd.shaped("""
      소스를 읽었습니다.
      ## 1. 이해한 요청:
      - 목록 색을 되돌린다
      ## 원인
      ### 화면
      색을 정하는 조건이 빠졌다.
      ## 고칠 곳
      | 파일 | 할 일 |
      |---|---|
      | a | b |
      ## 참고
      - 앞 판의 모양
      ## 확인이 필요한 것
      - 빈 값은 회색으로 보일까요?
        - **추천:** 회색
        - **까닭:** 지금도 회색입니다
      - 완료는 어떤 색인가요?
      """);
    has(third, "# 목록 색을 되돌린다\n\n소스를 읽었습니다.\n", "### 화면\n\n- 색을", "| a | b |", "## 참고\n\n- 앞 판의 모양\n\n## 확인이 필요한 것\n\n1. 빈 값은 회색으로 보일까요?\n   - 추천: 회색\n   - 까닭: 지금도 회색입니다\n\n2. 완료는 어떤 색인가요?");
    eq("설명은 정리가 아니다", AiMd.is("## 원인\n- 값이 없다\n\n이렇게 고칩니다."), false);
    eq("이름의 점", AiMd.sentences("a.b 를 부른다. 「끝난다. 정말」 이라고 적는다.").size(), 2);
  }

  private static void bare() {
    String text = "## 고칠 곳\n- a\n```java\nint a;\n```\n<<<<<<< SEARCH\nx\n=======\ny\n>>>>>>> REPLACE\n```java\n1\n2\n3\n4\n```\n끝";
    AiMd.Bare b = AiMd.bare(text);
    eq("뺀 줄", b.lines(), 9);
    eq("뺀 글", b.text(), "## 고칠 곳\n- a\n```java\nint a;\n```\n끝");
    eq("묶음을 감싼 블록", AiMd.bare("앞\n```java\n<<<<<<< SEARCH\nx\n=======\ny\n>>>>>>> REPLACE\n```\n뒤").text(), "앞\n뒤");
    eq("끊긴 묶음", AiMd.bare("앞\n<<<<<<< SEARCH\nx\n=======").text(), "앞");
    eq("코드 없음", AiMd.bare("그대로\n").text(), "그대로\n");
    eq("코드다", AiMd.coded("<<<<<<< SEARCH\na\n=======\nb\n>>>>>>> REPLACE"), true);
    eq("새 파일", AiMd.coded("새 파일: a/B.java\n```java\nclass B {}\n```"), true);
    eq("말뿐", AiMd.coded("새 파일: a/B.java 를 만든다"), false);
  }

  private static void files() throws Exception {
    Path dir = Files.createTempDirectory("aimd").resolve("없던 폴더");
    LocalDate day = LocalDate.of(2026, 1, 2);
    String md = AiMd.shaped("# 목록: \"상태\" / 색?\n## 이해한 요청\n- a\n## 원인\n- b\n## 고칠 곳\n- c\n");
    String one = AiMd.file(md, "색이 이상해\n```\n로그\n```");
    Path p = AiMd.save(dir, day, one, null, null);
    eq("이름", p.getFileName().toString(), "2026-01-02-목록 상태 색.md");
    eq("정리만", AiMd.body(Files.readString(p)), md);
    has(AiMd.request(Files.readString(p)), "색이 이상해", "로그");
    // 같은 대화의 정리를 고치면 그 파일에, 다른 대화면 새 파일에.
    String two = AiMd.file(md.replace("- c", "- d"), "색이 이상해");
    eq("덮어쓰기", AiMd.save(dir, day, two, p, one), p);
    Path q = AiMd.save(dir, day, one, null, null);
    eq("새 파일", q.getFileName().toString(), "2026-01-02-목록 상태 색 (2).md");
    // 사용자가 고친 파일은 덮어쓰지 않는다.
    Files.writeString(p, two + "손으로 적음", StandardCharsets.UTF_8);
    eq("고친 것은 남긴다", AiMd.save(dir, day, one, p, two).equals(p), false);
    Files.delete(q);
    eq("지운 자리에 다시", AiMd.save(dir, day, one, q, one), q);
    Files.writeString(dir.resolve("다른 문서.md"), "# 회의록\n- 내용", StandardCharsets.UTF_8);
    eq("정리만 보인다", AiMd.list(dir).size(), 3);
    eq("없는 폴더", AiMd.list(dir.resolve("x")).size(), 0);
    eq("이름 없는 제목", AiMd.name(day, "???"), "2026-01-02-정리");
  }

  private static void has(String text, String... parts) {
    for (String p : parts) if (!text.contains(p)) throw new AssertionError(p + " 없음\n" + text);
  }

  private static void eq(String what, Object now, Object want) {
    if (!now.equals(want)) throw new AssertionError(what + ": " + now + " ≠ " + want);
  }
}
