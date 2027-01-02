package ei.db.ai;

import com.sun.net.httpserver.HttpServer;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/** AiMemo 점검: 엔진인 척하는 서버와 「찾아 읽기 → 정리 → 답 → 진행 → 코드」 를 끝까지 주고받는다. */
public final class AiMemoCheck {
  private static final String MD = """
      # 주문 저장 오류

      ## 이해한 요청
      - 저장을 두 번 누르면 두 건이 들어간다. 한 건만 들어가야 한다.

      ## 원인
      - 저장 중인지 보지 않는다.

      ## 고칠 곳
      - src/OrderService.java save: 저장 중이면 멈춘다.
      - src/Order.vue save: 저장 버튼을 잠근다.

      ## 손대지 않는 곳
      - 조회 화면

      ## 확인이 필요한 것
      1. 저장 중에 버튼을 잠글까요?
         추천: 잠근다
      2. 이미 두 번 들어간 주문은 지울까요?
         추천: 그대로 둔다
      """;
  private static final String CODE = "src/OrderService.java\n<<<<<<< SEARCH\nvoid save() {}\n=======\nvoid save() { lock(); }\n>>>>>>> REPLACE\n";
  private static final String VUE = "src/Order.vue\n<<<<<<< SEARCH\nsave()\n=======\nsave(true)\n>>>>>>> REPLACE\n";

  /** 차례로 돌려줄 답들. 「도구 이름 {인자}」 로 시작하면 도구를 부른다. */
  private static final Deque<String> SAY = new ArrayDeque<>();
  private static final List<String> GOT = new ArrayList<>();
  private static final AtomicBoolean STOP = new AtomicBoolean();
  private static final List<String> SEEN = new ArrayList<>();
  private static int port;
  private static int bad;

  public static void main(String[] args) throws Exception {
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/", x -> {
      byte[] asked = x.getRequestBody().readAllBytes();
      if (!x.getRequestURI().getPath().endsWith("/chat/completions")) {
        x.sendResponseHeaders(404, -1);
        x.close();
        return;
      }
      GOT.add(new String(asked, StandardCharsets.UTF_8));
      String say = SAY.isEmpty() ? "더 할 말이 없다" : SAY.poll();
      boolean over = say.equals("OVER");
      byte[] out = (over ? "{\"error\":{\"type\":\"exceed_context_size_error\",\"message\":\"too long\"}}" : stream(say)).getBytes(StandardCharsets.UTF_8);
      x.sendResponseHeaders(over ? 400 : 200, out.length);
      x.getResponseBody().write(out);
      x.close();
    });
    server.start();
    port = server.getAddress().getPort();
    try {
      run();
    }
    finally {
      server.stop(0);
    }
    if (bad > 0) throw new AssertionError(bad + "개 실패");
    System.out.println("AiMemoCheck OK");
  }

  private static void run() throws Exception {
    Path root = Files.createTempDirectory("aimemo");
    Files.createDirectories(root.resolve("src"));
    Files.writeString(root.resolve("src/OrderService.java"), "class OrderService {\n  void save() {}\n}\n");
    Files.writeString(root.resolve("src/Order.vue"), "<template/>\n");
    AiTools tools = new AiTools(Map.of("src/OrderService.java", root.resolve("src/OrderService.java"), "src/Order.vue", root.resolve("src/Order.vue")), Map.of(), null, 0, STOP::get);

    // 찾아 읽고, 정리를 쓰고 멈춘다.
    String asked = "저장을 두 번 누르면 두 건이 들어가요. 고쳐 주세요.";
    AiMemo m = memo(tools, asked, "search {\"pattern\":\"save\"}", "read {\"path\":\"src/OrderService.java\"}", MD);
    AiMemo.Settled s = m.settle(asked, true, null);
    has(s.md(), "# 주문 저장 오류", "1. 저장 중에 버튼을 잠글까요?\n   - 추천: 잠근다\n\n2. 이미");
    eq(s.notices(), List.of());
    eq(m.files().size(), 1);
    eq(SEEN, List.of("[검색 「save」]", "[src/OrderService.java (1~4줄)]", "다시: 더 물을 것이 없는지 소스를 다시 보는 중…"));
    has(GOT.get(2), "\"role\":\"tool\"", "\"tool_calls\"", "void save() {}");
    eq(m.msgs().getLast().content(), s.md());

    // 하나만 답하면 다른 하나를 다시 묻게 한다.
    AiMemo.Paper p = AiMemo.saved(null, s.md(), asked, root.resolve("정리"), LocalDate.of(2026, 12, 31));
    eq(p.file().getFileName().toString(), "2026-12-31-주문 저장 오류.md");
    String one = MD.replaceAll("(?s)## 확인이.*", "## 정해진 것\n- 저장 중에 버튼을 잠근다\n\n## 확인이 필요한 것\n- 없음\n");
    String kept = MD.replaceAll("(?s)## 확인이.*", "## 정해진 것\n- 저장 중에 버튼을 잠근다\n\n## 확인이 필요한 것\n1. 두 번 들어간 주문은 화면에서 어떻게 보이면 되나요?\n");
    s = memo(tools, "1번은 잠가 주세요", one, kept).settle("1번은 잠가 주세요", true, p);
    eq(AiMd.questions(s.md()), 1);
    eq(s.notices(), List.of());
    has(GOT.toString(), "앞에서 물은 것이 답도 없이 사라졌다");
    // 다시 물어도 지우면 알린다.
    s = memo(tools, "1번은 잠가 주세요", one, one).settle("1번은 잠가 주세요", true, p);
    has(s.notices().toString(), "앞에서 물은 것 가운데", "이미 두 번 들어간");
    AiMemo.Paper q = AiMemo.saved(p, s.md(), "1번은 잠가 주세요", root.resolve("정리"), LocalDate.of(2026, 12, 31));
    eq(q.file(), p.file());
    has(q.request(), asked, "[답] 1번은 잠가 주세요");
    eq(AiMemo.opened(q.file()), new AiMemo.Paper(q.md(), q.file(), q.written(), q.request(), false));
    eq(q.fresh(), q);
    Files.writeString(q.file(), Files.readString(q.file()).replace("조회 화면", "조회 화면과 엑셀"));
    has(q.fresh().md(), "조회 화면과 엑셀");

    // 정해진 것이 하나 사라지면 다시 쓰게 하고, 그래도 없으면 알린다.
    AiMemo.Paper two = AiMemo.unsaved(null, AiMd.shaped(kept.replace("잠근다\n", "잠근다\n- 엑셀에는 넣지 않는다\n")), asked);
    s = memo(tools, "취소 표시로 보여요", one, one.replace("잠근다\n", "잠근다\n- 엑셀에는 넣지 않는다\n- 취소로 표시한다\n")).settle("취소 표시로 보여요", true, two);
    has(GOT.toString(), "앞에서 정해진 것이 사라졌다", "엑셀에는 넣지 않는다");
    eq(s.notices(), List.of());
    s = memo(tools, "취소 표시로 보여요", one, one).settle("취소 표시로 보여요", true, two);
    has(s.notices().toString(), "정해진 것 가운데", "엑셀에는 넣지 않는다");

    // 말만 보고 모르면 AI 가 뜻을 정한다. 정리를 쓰면 정리로, 말로 답하면 말로 받는다.
    String unsure = "이 화면에서 납기일도 볼 수 있어?";
    eq(AiMemo.wants(unsure, null), false);
    has(AiMemo.meant(unsure, null), "뜻 정하기", "답하는 꼴");
    no(AiMemo.meant("고치지 말고 원인만 봐줘", null), "뜻 정하기");
    eq(AiMemo.meant(asked, null), "");
    has(AiMemo.meant("2번이 무슨 뜻이야", p), "정리를 두고 한 말이다");
    no(AiMemo.meant("2번이 무슨 뜻이야", p), "답하는 꼴");
    eq(AiMemo.wants("이 버튼도 추가할 수 있어?", p), true);
    has(memo(tools, unsure, MD, "그대로").settle(unsure, false, null).md(), "## 고칠 곳");
    eq(memo(tools, unsure, "목록에 이미 있습니다.").settle(unsure, false, null).md(), null);
    // 만들라는 말로 잘못 보았으면 AI 가 바로잡는다. 코드를 썼을 때는 정리를 다시 쓰게만 한다.
    m = memo(tools, asked, "지금은 막지 않습니다.", "그대로");
    s = m.settle(asked, true, null);
    eq(s.md() + s.said().text(), "null지금은 막지 않습니다.");
    eq(m.msgs().getLast().content(), "지금은 막지 않습니다.");
    has(GOT.getLast(), "인사만 한 말이면", asked.strip());
    eq(GOT.size(), 2);
    has(memo(tools, asked, "지금은 막지 않습니다.", "정리", MD, "그대로").settle(asked, true, null).md(), "## 고칠 곳");
    no(GOT.get(2), "인사만 한 말이면");
    memo(tools, asked, CODE, MD).settle(asked, true, null);
    no(GOT.get(1), "인사만 한 말이면");
    eq(AiMemo.wants("고마워", p.finished()), false);
    has(AiMemo.meant("1번은 배열로", p), "정리를 두고 한 말이다");

    // 이미 정한 것을 다시 묻는 질문은 뺀다. 더 들어간 것을 묻는 질문은 둔다.
    String topic = MD.replaceAll("(?s)## 확인이.*", """
        ## 정해진 것
        - 페이로드는 `OrderIfEntity` 기준으로 한다.
        - 토픽에는 `\\${server.profile}` 접두사가 필요하다.
        - 실패 시 로그만 남긴다.

        ## 확인이 필요한 것
        1. `orderDate` 예시 값을 알려줄 수 있나요? `OrderIfEntity.orderDate`가 `Instant`라서, 예: `2026-01-01T00:00:00Z` 형태인지 확인해야 합니다.
           추천: ISO-8601 형태를 보내면 `ObjectMapper`가 그대로 변환합니다.
        2. 최종 토픽이 `\\${server.profile}.ORDER_TOPIC`인가요? `server.profile` 값을 앞에 붙인 이름인지, `ORDER_TOPIC` 그대로인지 확인해야 합니다.
           추천: 기존 SHOP 컨슈머와 같은 `\\${server.profile}.` 접두사 형태를 쓰면 프로파일별로 토픽을 나눌 수 있습니다.
        """);
    for (String said : List.of("2", "2번", "**2**")) {
      m = memo(tools, asked, topic, "그대로", said);
      s = m.settle(asked, true, null);
      eq(AiMd.questions(s.md()), 1);
      has(s.md(), "1. `orderDate` 예시", "접두사가 필요하다");
      no(s.md(), "최종 토픽이");
      eq(m.msgs().getLast().content(), s.md());
    }
    for (String said : List.of("없음", "2번 질문은 토픽 이름을 물으니 두는 것이 좋다", "7", "")) eq(AiMd.questions(memo(tools, asked, topic, "그대로", said).settle(asked, true, null).md()), 2);
    s = memo(tools, asked, topic, "그대로", "1, 2").settle(asked, true, null);
    has(s.md(), "로 이해했습니다. 맞나요?");
    eq(AiMd.repeats(s.md()), Map.of());
    eq(AiMd.repeats(AiMd.shaped(MD)), Map.of());

    // 앞에서 말로 한 답에만 있던 것을 되짚을 때 알려 준다.
    String spoken = "네, 만들 수 있습니다.\n\n## 흐름\n\n1. `OrderService` 의 save 로 저장 버튼을 잠근다.\n2. 기준 값 `SHOP.ITEM_TYPE` 이 비어 있으면 저장하지 않고 예외를 던집니다.\n";
    eq(AiMd.unsaid(spoken, AiMd.shaped(MD)).stream().filter(l -> l.contains("SHOP.ITEM_TYPE")).count(), 1L);
    eq(AiMd.unsaid("- `OrderService` 저장 중이면 멈춘다", AiMd.shaped(MD)), List.of());
    for (boolean after : new boolean[]{true, false}) {
      m = memo(tools, "1번 응", MD, "그대로");
      m.msgs().addAll(1, List.of(AiChat.Message.user("만들 수 있나"), AiChat.Message.assistant(after ? spoken : MD)));
      m.settle("1번 응", true, null);
      eq(GOT.get(1).contains("앞에서 말로 답한 것 가운데"), after);
    }

    // 메모장에서 ANSI 로 저장한 정리도 읽는다.
    Files.write(q.file(), Files.readString(q.file()).getBytes("MS949"));
    has(q.fresh().md(), "조회 화면과 엑셀");
    eq(AiMd.list(root.resolve("정리")).size(), 1);

    // 진행 전의 코드는 빼고 정리를 다시 받는다.
    s = memo(tools, asked, CODE, MD).settle(asked, true, null);
    has(s.md(), "## 고칠 곳");
    s = memo(tools, asked, CODE, CODE).settle(asked, true, null);
    eq(s.md(), null);
    no(s.said().text(), "SEARCH", "lock()");
    eq(s.notices(), List.of());
    s = memo(tools, asked, MD + "\n" + CODE).settle(asked, true, null);
    no(s.md(), "SEARCH");
    // 코드를 빼고 남은 제목과 토막도 정리에 두지 않는다.
    s = memo(tools, asked, MD + "\n## 코드\n### 1. OrderService\n- 메서드 토막\n" + CODE).settle(asked, true, null);
    no(s.md(), "## 코드", "토막", "SEARCH");
    eq(AiMd.questions(s.md()), 2);

    // 묻는 것이 없는 첫 정리에는 Moa 가 하나를 묻는다.
    s = memo(tools, asked, MD.replaceAll("(?s)1\\. 저장 중에.*", "없음\n")).settle(asked, true, null);
    eq(AiMd.questions(s.md()), 1);

    for (String t : List.of("네", "2번은 그대로 둬도 돼", "주석은 고치지 마", "1. 잠가 주세요 2. 그대로", "모두 추천대로")) if (!AiMemo.wants(t, p)) eq("정리를 고쳐 써야 하는 말: " + t, "");
    for (String t : List.of("왜 두 건이 들어가?", "2번이 무슨 뜻이야", "원인을 설명해줘")) if (AiMemo.wants(t, p)) eq("묻는 말: " + t, "");
    // 남에게 알리거나 보이라는 말은 만들라는 것이고, 나에게 알려 달라는 말은 묻는 것이다.
    for (String t : List.of("주문이 취소되면 담당자한테 알려주세요.", "승인되면 작성자에게 메일로 알려 줘", "단가는 관리자한테만 보여줘", "재고가 모자라면 구매팀에 알려줘", "마감 전날 팀장님께 알려드려야 해", "반려되면 작성자한테 반려 사유를 알려주세요", "중복이면 팝업으로 알려줘", "담당자분들께 알려주세요", "요청자에게도 결과를 알려줬으면 해요")) {
      if (!AiMemo.wants(t, null) || !AiMemo.wants(t, p)) eq("남에게 알리라는 말: " + t, "");
    }
    if (!AiMemo.wants("1번은 담당자한테도 알려주고 2번은 추천대로", p)) eq("남에게 알리라는 답", "");
    for (String t : List.of("담당자한테 메일 가는 곳 알려줘", "나한테 알려줘", "누구한테 가는지 알려줘", "담당자한테 언제 가는지 알려줘", "고칠 곳을 함께 알려줘", "에러 메시지로 원인 알려줘", "작성자에게 보내는 조건 알려줘", "저한테만 먼저 보여줘", "담당자에게 메일 알려주는 코드 찾아줘", "관리자에게만 보이는 메뉴 알려줘", "협력사에 보내는 값 알려줘", "이거 누구한테 알려줘야 해?")) {
      if (AiMemo.wants(t, null)) eq("나에게 묻는 말: " + t, "");
    }
    eq(AiMemo.wants("이 메서드 설명해줘", null), false);
    eq(AiMemo.wants(asked, null), true);
    // 설명만 묻는 말은 정리 없이 답한다.
    s = memo(tools, "이 메서드 설명해줘", "저장하는 메서드입니다.").settle("이 메서드 설명해줘", false, null);
    eq(s.md(), null);
    eq(s.said().text(), "저장하는 메서드입니다.");
    eq(s.notices(), List.of());

    // 코드: 파일 하나를 받을 때마다 소스에 넣고, 남은 파일을 이어서 받는다.
    Desk desk = new Desk();
    m = memo(tools, "진행", CODE, VUE, "그대로");
    AiMemo.Coded c = m.code(MD, desk);
    eq(desk.got, List.of(CODE, VUE));
    eq(c.left(), Map.of());
    eq(c.failed(), "");
    has(GOT.get(1), "남은 파일: src/Order.vue", "lock()");
    no(GOT.get(1), "남은 파일: src/OrderService.java");
    has(GOT.getLast(), "되짚는다");
    // 고칠 것이 없다는 되짚기는 대화에 남기지 않는다.
    eq(m.msgs().getLast().content(), VUE);
    // 코드 없이 답하면 한 번 더 시키고, 한꺼번에 다 써도 받는다.
    desk = new Desk();
    eq(memo(tools, "진행", "네, 고치겠습니다.", CODE + VUE, "그대로").code(MD, desk).left(), Map.of());
    eq(desk.got, List.of(CODE + VUE));
    eq(GOT.size(), 3);
    desk = new Desk();
    c = memo(tools, "진행", "고칠 것이 없습니다.", "정말 없습니다.").code(MD, desk);
    eq(c.said().text(), "고칠 것이 없습니다.");
    eq(c.left().keySet(), List.of("src/OrderService.java", "src/Order.vue"));
    eq(desk.got, List.of());
    // 맞지 않는 곳은 다음 파일로 가기 전에 고치게 한다. 두 번까지다.
    desk = new Desk("SEARCH 를 찾지 못했다 1", "SEARCH 를 찾지 못했다 2", "SEARCH 를 찾지 못했다 3", "");
    memo(tools, "진행", CODE, CODE.replace("lock", "tryLock"), CODE, VUE, "그대로").code(MD, desk);
    eq(desk.got.size(), 4);
    eq(desk.fixes, List.of(false, true, true, false));
    has(GOT.get(2), "찾지 못했다 2");
    no(GOT.toString(), "찾지 못했다 3");
    // 고칠 것이 없다는 파일은 까닭과 함께 넘긴다.
    desk = new Desk();
    c = memo(tools, "진행", CODE, "- src/Order.vue: 이미 잠그고 있어 고칠 것이 없습니다.", "그대로").code(MD, desk);
    eq(c.left(), Map.of("src/Order.vue", "src/Order.vue: 이미 잠그고 있어 고칠 것이 없습니다."));
    // 남은 파일 대신 같은 파일만 또 쓰면 그 파일만 짚어 한 번 더 시키고 그만 묻는다.
    c = memo(tools, "진행", CODE, CODE, CODE, CODE, "그대로").code(MD, new Desk());
    eq(c.left(), Map.of("src/Order.vue", ""));
    eq(GOT.size(), 5);
    has(GOT.get(3), "src/Order.vue 을(를) 아직 쓰지 않았다");
    eq(memo(tools, "진행", CODE, CODE, CODE, VUE, "그대로").code(MD, new Desk()).left(), Map.of());
    eq(memo(tools, "진행", CODE, CODE, CODE, "이미 되어 있다.", "그대로").code(MD, new Desk()).left(), Map.of("src/Order.vue", "이미 되어 있다."));
    // 다른 파일과 맞지 않는 것은 다 쓴 뒤에 고치게 하고, 그대로면 되풀이해 묻지 않는다.
    desk = new Desk();
    desk.later = "Order.vue 가 부르는 lock 이 없다";
    memo(tools, "진행", CODE, VUE, CODE, "그대로").code(MD, desk);
    has(GOT.get(1), "이것도 맞아야 한다", "lock 이 없다");
    has(GOT.get(2), "틀린 곳만");
    eq(GOT.size(), 4);
    has(GOT.getLast(), "되짚는다");
    // 되짚어 찾은 것도 소스에 넣는다.
    desk = new Desk();
    memo(tools, "진행", CODE + VUE, "틀린 곳이 있다.\n\n" + CODE).code(MD, desk);
    eq(desk.got.size(), 2);
    // 엔진이 끊겨도 앞에서 고친 것은 남는다.
    desk = new Desk();
    m = memo(tools, "진행", CODE, "OVER", "OVER");
    c = m.code(MD, desk);
    has(c.failed(), "길이를 넘었습니다");
    eq(c.left(), Map.of("src/Order.vue", ""));
    eq(m.msgs().getLast().content(), CODE);
    eq(memo(tools, "진행", CODE + VUE, "OVER", "OVER").code(MD, new Desk()).left(), Map.of());
    // 컴파일 에러는 고치게 하고, 같은 에러가 또 나오면 그만 묻는다.
    desk = new Desk();
    desk.builds.addAll(List.of("OrderService.java 2: cannot find symbol lock", "", "남으면 안 됨"));
    memo(tools, "진행", CODE + VUE, "그대로", CODE).code(MD, desk);
    has(GOT.getLast(), "컴파일했다", "cannot find symbol lock");
    eq(desk.got.size(), 2);
    eq(desk.builds.size(), 1);
    desk = new Desk();
    desk.builds.addAll(List.of("에러 1", "에러 1", "에러 1"));
    memo(tools, "진행", CODE + VUE, "그대로", CODE, CODE).code(MD, desk);
    eq(GOT.size(), 3);
    desk = new Desk();
    desk.builds.addAll(List.of("에러 1", "에러 2", "에러 3", "에러 4", "에러 5"));
    memo(tools, "진행", CODE + VUE, "그대로", CODE, CODE, CODE, CODE).code(MD, desk);
    eq(GOT.size(), 5);
    // 길이 한도에서 끊긴 답은 끝까지 쓴 묶음만 넣고 이어서 받는다.
    desk = new Desk();
    eq(memo(tools, "진행", "CUT " + CODE + VUE.substring(0, VUE.indexOf("save(true)")), VUE, "그대로").code(MD, desk).left(), Map.of());
    eq(desk.fixes, List.of(false, true));
    no(desk.got.get(0), "Order.vue\n<<<");
    has(GOT.get(1), "끊겼다");
    // 이어 쓰지 않거나 계속 끊기면 일부만 고쳤을 수 있다고 알린다.
    String torn = "CUT " + CODE + VUE.substring(0, VUE.indexOf("save(true)"));
    eq(memo(tools, "진행", torn, "나머지는 그대로 두면 됩니다.", VUE, "그대로").code(MD, new Desk()).half().size(), 1);
    eq(memo(tools, "진행", torn, VUE, "그대로").code(MD, new Desk()).half(), Set.of());
    // 자리가 거의 찼으면 물을 글까지 셈해 오래된 도구 결과를 비우고 이어 간다.
    m = full(tools, 48_800, CODE, VUE, "그대로");
    c = m.code(MD, new Desk());
    eq(c.failed() + c.left(), "{}");
    no(m.msgs().toString(), "가가가");
    // 끊긴 답의 생각 글은 대화에 남지 않으므로 세지 않는다.
    cutTimings = ",\"timings\":{\"prompt_n\":30000,\"cache_n\":0,\"predicted_n\":24000}";
    m = full(tools, 30_000, torn, VUE, "그대로");
    c = m.code(MD, new Desk());
    cutTimings = "";
    eq(c.failed() + c.left(), "{}");
    has(m.msgs().toString(), "가가가");
    // 이름이 겹치는 파일은 경계와 경로로 가린다.
    List<String> names = List.of("Order.java", "PurchaseOrder.java", "a/index.vue", "b/index.vue");
    Set<String> all = new LinkedHashSet<>(names);
    eq(AiMemo.kept("- PurchaseOrder.java 는 고칠 것이 없습니다.", names, all).keySet(), List.of("PurchaseOrder.java"));
    eq(AiMemo.kept("src/a/index.vue 는 이미 되어 있습니다. 다음은 Order.java 를 쓰겠습니다.", names, all).keySet(), List.of("a/index.vue"));
    eq(AiMemo.kept("바꿀 것이 없다.", names, all), Map.of("Order.java", "바꿀 것이 없다."));
    String fenced = "```java\nclass A {}\n```\n";
    eq(AiMemo.finished(fenced + "```java\nclass B {"), fenced);
    eq(AiMemo.finished(fenced + "a.vue\n```vue\n<<<<<<< SEARCH\nb"), fenced + "a.vue\n");
    eq(AiMemo.finished(CODE), CODE);
    // 정리 없이 바로 쓰는 일은 되짚지 않는다.
    memo(tools, "진행", CODE).code("", new Desk());
    eq(GOT.size(), 1);
    // 이름만 적었거나 경로를 달리 적은 파일, 이름이 같은 두 파일.
    eq(AiMemo.left(MD, java.util.Set.of("D:/a/src/order.vue", "D:/a/web/OrderService.java"), Map.of()), Map.of());
    String twins = "## 고칠 곳\n- a/index.vue: x\n- b/index.vue: y\n- `.../c/Dto.java` z\n";
    eq(AiMemo.left(twins, java.util.Set.of("D:/p/a/index.vue", "D:/p/c/Dto.java"), Map.of()).keySet(), List.of("b/index.vue"));
    // 고친 파일은 도구로 다시 읽어도 고친 글이다.
    AiTools edited = new AiTools(Map.of("src/OrderService.java", root.resolve("src/OrderService.java")), Map.of(), null, 0, STOP::get);
    edited.put("src/OrderService.java", root.resolve("src/OrderService.java"), "class OrderService {\r\n  void lock() {}\r\n}");
    edited.put("src\\OrderDto.java", root.resolve("src/OrderDto.java"), "class OrderDto { lock }");
    has(edited.search("lock", ""), "src/OrderService.java", "src/OrderDto.java", "2건");
    no(edited.read("src/OrderService.java", 1, 10), "save()", "\r");

    // 보이기 전에 되짚는다: 처음 쓴 정리와, 더 물을 것이 없다는 정리.
    String three = MD + "3. 저장에 실패하면 버튼을 다시 풀까요?\n   추천: 푼다\n";
    m = memo(tools, asked, MD, "read {\"path\":\"src/OrderService.java\"}", three);
    s = m.settle(asked, true, null);
    eq(AiMd.questions(s.md()), 3);
    has(GOT.getLast(), "되짚는다");
    eq(m.msgs().getLast().content(), s.md());
    eq(AiMd.questions(memo(tools, asked, MD, "그대로").settle(asked, true, null).md()), 2);
    // 되짚다가 질문을 빠뜨리거나 엔진이 끊겨도 앞의 정리는 남는다.
    eq(AiMd.questions(memo(tools, asked, MD, one).settle(asked, true, null).md()), 2);
    eq(AiMd.questions(memo(tools, asked, MD, "OVER", "OVER").settle(asked, true, null).md()), 2);
    // 되짚은 정리에 파일을 적지 않은 줄이 생기면 그것만 바로잡게 하고, 그래도 남으면 더 살핀 정리를 쓴다.
    String flow = three.replace("- src/Order.vue save", "- 흐름: 여러 번 눌러도 한 건만 저장하고 실패하면 로그를 남긴다\n- src/Order.vue save");
    String filed = three.replace("- src/Order.vue save", "- src/OrderService.java 흐름: 여러 번 눌러도 한 건만 저장한다\n- src/Order.vue save");
    s = memo(tools, asked, MD, flow, filed).settle(asked, true, null);
    has(GOT.getLast(), "이것만 바로잡고", "흐름: 여러 번 눌러도");
    has(s.md(), "src/OrderService.java 흐름");
    eq(AiMd.questions(s.md()), 3);
    m = memo(tools, asked, MD, flow, flow);
    s = m.settle(asked, true, null);
    has(s.md(), "흐름: 여러 번 눌러도");
    eq(AiMd.questions(s.md()), 3);
    eq(GOT.size(), 3);
    eq(m.msgs().getLast().content(), s.md());
    // 바로잡다가 질문을 빠뜨리거나 엔진이 끊기면 되짚은 정리를 쓴다.
    eq(AiMd.questions(memo(tools, asked, MD, flow, MD).settle(asked, true, null).md()), 3);
    eq(AiMd.questions(memo(tools, asked, MD, flow, "OVER", "OVER").settle(asked, true, null).md()), 3);
    // 되짚다가 빠뜨린 질문은 다시 적게 한다.
    s = memo(tools, asked, MD, one, three).settle(asked, true, null);
    has(GOT.getLast(), "앞의 정리에서 물은 것이 빠졌다");
    eq(AiMd.questions(s.md()), 3);
    // 없는 파일을 적고 바로잡지 못하면 앞의 정리를 쓴다.
    String absent = three.replace("src/Order.vue", "src/views/Order.vue");
    s = memo(tools, asked, MD, absent, absent).settle(asked, true, null);
    eq(AiMd.questions(s.md()), 2);
    no(s.md(), "src/views/Order.vue");
    // 답을 받아 고친 정리에 아직 물을 것이 있으면 되짚지 않는다.
    memo(tools, "1번은 잠가 주세요", kept, "그대로").settle("1번은 잠가 주세요", true, p);
    eq(GOT.size(), 1);
    String none = one.replace("잠근다\n", "잠근다\n- 이미 두 번 들어간 주문은 그대로 둔다\n");
    s = memo(tools, "모두 추천대로", none, none.replace("- 없음", "1. 저장에 실패하면 버튼을 다시 풀까요?")).settle("모두 추천대로", true, p);
    // 세 번째는 정해진 것과 글이 겹치는 질문을 다시 묻는 것인지 가려내는 것이다.
    eq(GOT.size(), 3);
    eq(AiMd.questions(s.md()), 1);

    // 고칠 곳에 없는 경로를 적으면 맞는 경로로 다시 쓰게 하고, 그래도 없으면 알린다.
    String lost = MD.replace("src/Order.vue", "src/views/Order.vue");
    s = memo(tools, asked, lost, MD, "그대로").settle(asked, true, null);
    has(GOT.get(1), "src/views/Order.vue (이름이 같은 파일: src/Order.vue)");
    has(s.md(), "- src/Order.vue save");
    eq(s.notices(), List.of());
    eq(memo(tools, asked, lost, lost, "그대로").settle(asked, true, null).notices(), List.of());
    // 다시 쓰게 하다 엔진이 끊겨도 처음 쓴 정리는 남는다.
    eq(AiMd.questions(memo(tools, asked, lost, "OVER", "OVER", "그대로").settle(asked, true, null).md()), 2);

    // 다 정해진 뒤에 말을 더 적어도 정리를 고쳐 쓴다.
    AiMemo.Paper over = AiMemo.unsaved(null, AiMd.shaped(none), asked);
    s = memo(tools, "엑셀에도 넣어줘", none.replace("- 없음", "1. 엑셀 어느 칸에 넣을까요?")).settle("엑셀에도 넣어줘", true, over);
    eq(AiMd.questions(s.md()), 1);

    // 빈 답 · 끊긴 답 · 너무 긴 글은 한 번 다시 한다.
    eq(memo(tools, "a", "", "b").say().text(), "b");
    fails(() -> memo(tools, "a", "", "").say(), "빈 답");
    eq(memo(tools, "a", "CUT ", "b").say(), new AiMemo.Said("b", false));
    eq(memo(tools, "a", "CUT 반쯤 쓴 답").say().stopped(), true);
    eq(memo(tools, "a", "OVER", "b").say().text(), "b");
    fails(() -> memo(tools, "a", "OVER", "OVER").say(), "길이를 넘었습니다");

    // 글로 찍힌 도구 호출은 답이 아니다. 돌리지 않고 도구로 다시 부르게 한다.
    String typed = "찾아보겠습니다.\n<tool_call>\n<function=search>\n<parameter=pattern>\nsave\n</tool_call>";
    AiCuts.drain();
    m = memo(tools, "a", typed, "search {\"pattern\":\"save\"}", typed, "b");
    eq(m.say().text(), "b");
    has(GOT.get(1), "글로 찍혀 돌지 않았다", "\"tool_choice\"");
    no(GOT.get(1), "<function=");
    // 도구를 제대로 부른 뒤에 또 찍으면 다시 한 번 기회를 준다.
    has(GOT.getLast(), "\"tool_choice\"");
    has(AiCuts.drain().toString(), "돌리지 않고 뺌. 받은 글: 찾아보겠습니다. <tool_call> <function=search>", "도구로 다시 부르게 함");
    // 잇달아 찍으면 지금까지 읽은 것으로 답하게 하고, 그래도 찍으면 그것만 빼고 보인다.
    eq(memo(tools, "a", typed, typed, "b").say().text(), "b");
    has(GOT.getLast(), "더 찾지 않는다");
    no(GOT.getLast(), "\"tool_choice\"");
    eq(memo(tools, "a", typed, typed, typed).say().text(), "찾아보겠습니다.");
    String only = typed.substring(typed.indexOf('<'));
    fails(() -> memo(tools, "a", only, only, only, only).say(), "빈 답");
    // 생각 글에 찍고 답이 비어도 같다.
    eq(memo(tools, "a", "THINK " + typed, "b").say().text(), "b");
    has(GOT.getLast(), "글로 찍혀 돌지 않았다");
    // 끊긴 답 · 도구 없는 차례 · 코드 블록 안의 보기.
    eq(memo(tools, "a", "CUT " + only, "b").say(), new AiMemo.Said("b", false));
    no(memo(tools, "a", "CUT " + typed).say().text(), "<function=");
    eq(memo(null, "a", only, "b").say().text(), "b");
    has(GOT.getLast(), "더 찾지 않는다");
    String shown = "이렇게 적습니다.\n```\n" + only + "\n```";
    eq(memo(tools, "a", shown).say().text(), shown);
    // 정리를 쓰다 찍어도 찾은 뒤에 정리를 받는다.
    s = memo(tools, asked, typed, "search {\"pattern\":\"save\"}", MD, "그대로").settle(asked, true, null);
    eq(AiMd.questions(s.md()), 2);
    eq(s.notices(), List.of());

    // 같은 호출만 되풀이하면 그만 찾게 한다.
    String same = "read {\"path\":\"src/OrderService.java\"}";
    eq(memo(tools, "a", same, same, same, same, "b").say().text(), "b");
    has(GOT.getLast(), "더 찾지 않는다");
    no(GOT.getLast(), "\"tool_choice\"");

    // 도구가 없으면 받은 글로만 답한다.
    eq(memo(null, "a", "b").say().text(), "b");
    no(GOT.getLast(), "\"tools\"");

    // 멈추면 거기까지다.
    m = memo(tools, "a", "b");
    STOP.set(true);
    eq(m.say().stopped(), true);
    STOP.set(false);
  }

  /** 소스인 척하는 것. wrong 은 넣을 때마다 차례로 짚을 것. */
  private static final class Desk implements AiMemo.Hands {
    final List<String> got = new ArrayList<>();
    final List<Boolean> fixes = new ArrayList<>();
    final Deque<String> wrong;
    final java.util.Set<String> files = new java.util.LinkedHashSet<>();
    final Deque<String> builds = new ArrayDeque<>();
    String later = "";

    @Override public String built() { return builds.isEmpty() ? "" : builds.poll(); }

    Desk(String... wrong) { this.wrong = new ArrayDeque<>(List.of(wrong)); }

    @Override
    public AiMemo.Put put(String answer, boolean fix) {
      got.add(answer);
      fixes.add(fix);
      for (String f : List.of("src/OrderService.java", "src/Order.vue")) if (answer.contains(f)) files.add("D:/p/" + f);
      return new AiMemo.Put(new java.util.LinkedHashSet<>(files), wrong.isEmpty() ? "" : wrong.poll(), later);
    }
  }

  /** 엔진이 끊긴 답 끝에 알려 주는 수. */
  private static String cutTimings = "";

  /** 도구 결과로 tokens 만큼 찬 대화. */
  private static AiMemo full(AiTools tools, int tokens, String... say) {
    SAY.clear();
    SAY.addAll(List.of(say));
    AiChat.Call call = new AiChat.Call("1", "read", Map.of(), "{}");
    List<AiChat.Message> msgs = new ArrayList<>(List.of(AiChat.Message.system("s"), AiChat.Message.user("q"), AiChat.Message.answer(new AiChat.Answer("", "", List.of(call))),
                                                        AiChat.Message.result(call, "가".repeat((int)(tokens * AiTools.PER_TOKEN))), AiChat.Message.user("진행")));
    return new AiMemo(port, AiChat.OFF, 65_536, tools, STOP, new AiMemo.View() {
      @Override public void piece(AiChat.Piece piece) {}
      @Override public void read(int percent) {}
      @Override public void timings(Object timings, List<AiChat.Message> sent) {}
      @Override public void found(List<String> labels) {}
      @Override public void again(String why) {}
      @Override public void traced(String what, String sent, String received) {}
    }, msgs);
  }

  private static AiMemo memo(AiTools tools, String question, String... say) {
    SAY.clear();
    SAY.addAll(List.of(say));
    GOT.clear();
    SEEN.clear();
    List<AiChat.Message> msgs = new ArrayList<>(List.of(AiChat.Message.system(AiMd.SYSTEM), AiChat.Message.user(question)));
    return new AiMemo(port, AiChat.OFF, 0, tools, STOP, new AiMemo.View() {
      @Override public void piece(AiChat.Piece piece) {}
      @Override public void read(int percent) {}
      @Override public void timings(Object timings, List<AiChat.Message> sent) {}
      @Override public void found(List<String> labels) { SEEN.add(labels.toString()); }
      @Override public void again(String why) { SEEN.add("다시: " + why); }
      @Override public void traced(String what, String sent, String received) {
        if (sent.isBlank() && !received.isBlank()) eq("보낸 글이 기록에 없음: " + received, "");
      }
    }, msgs);
  }

  private static String stream(String say) {
    boolean cut = say.startsWith("CUT ");
    boolean think = say.startsWith("THINK ");
    String text = cut ? say.substring(4) : think ? say.substring(6) : say;
    String delta = text.matches("(?s)[a-z]+ \\{.*")
                   ? "\"tool_calls\":[{\"index\":0,\"id\":\"c1\",\"type\":\"function\",\"function\":{\"name\":\"" + text.substring(0, text.indexOf(' ')) + "\",\"arguments\":" + Json.quote(text.substring(text.indexOf(' ') + 1)) + "}}]"
                   : (think ? "\"reasoning_content\":" : "\"content\":") + Json.quote(text);
    return "data: {\"choices\":[{\"index\":0,\"delta\":{" + delta + "}}]}\n\n"
           + "data: {\"choices\":[{\"index\":0,\"delta\":{},\"finish_reason\":\"" + (cut ? "length" : "stop") + "\"}]" + (cut ? cutTimings : "") + "}\n\ndata: [DONE]\n\n";
  }

  private interface Work { void run() throws Exception; }

  private static void fails(Work work, String why) {
    try {
      work.run();
      eq("실패해야 함", why);
    }
    catch (Exception e) {
      has(String.valueOf(e.getMessage()), why);
    }
  }

  private static void has(String text, String... parts) {
    for (String p : parts) if (text == null || !text.contains(p)) fail("없음: " + p + "\n    " + text);
  }

  private static void no(String text, String... parts) {
    for (String p : parts) if (text.contains(p)) fail("있으면 안 됨: " + p + "\n    " + text);
  }

  private static void eq(Object got, Object want) {
    if (!String.valueOf(got).equals(String.valueOf(want))) fail("받은 것: " + got + "\n    바란 것: " + want);
  }

  private static void fail(String why) {
    bad++;
    StackTraceElement at = null;
    for (StackTraceElement e : Thread.currentThread().getStackTrace()) if (e.getMethodName().equals("run") && e.getClassName().endsWith("AiMemoCheck")) at = e;
    System.out.println("실패 " + (at == null ? "" : at.getLineNumber()) + ": " + why);
  }
}
