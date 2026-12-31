package ei.db.ai;

import ei.db.DbKind;
import ei.db.bench.Examples;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** AI 도우미 순수 논리 자체 점검: JSON · 스트림 조각 · 예제 이름 짝 바꾸기 · 엔진 기록 · 빈 포트. */
public class AiCheck {
  static void eq(Object a, Object b) { if (!java.util.Objects.equals(a, b)) throw new AssertionError("\n" + a + "\n!=\n" + b); }

  private static void spare(List<AiGpus.Gpu> two, AiGpus.Gpu bigCard, AiGpus.Gpu smallCard, long mb) throws java.io.IOException {
    // 남는 카드: 큰 모델이 쓰지 않는 카드. 모르거나 없으면 null.
    eq(AiGpus.spare(two, List.of(bigCard)), smallCard);
    eq(AiGpus.spare(two, List.of(smallCard)), bigCard);
    eq(AiGpus.spare(two, two), null);
    eq(AiGpus.spare(two, List.of()), null);
    eq(AiGpus.spare(List.of(bigCard), List.of(bigCard)), null);
    // 작은 AI: 남는 카드에 통째로 들어가는, 켜 둔 모델이 아닌 가장 큰 것. 그림 읽기 파일은 작은 AI 자리를 남기고도 들어갈 때만.
    Path helpers = Files.createTempDirectory("moa-helper");
    Path dir = Files.createDirectories(helpers.resolve(AiEngine.MODELS));
    Path main = sized(dir.resolve("Muse-Q3.gguf"), 12_200 * mb), four = sized(dir.resolve("Qwen3.5-4B-Q4_K_M.gguf"), 2_610 * mb);
    sized(dir.resolve("Qwen3.5-2B-Q4_K_M.gguf"), 1_220 * mb);
    sized(dir.resolve("Qwen3.5-9B-Q4_K_M.gguf"), 5_600 * mb);
    Path eyes = sized(dir.resolve("mmproj-Muse-INT4.gguf"), 1_000 * mb);
    eq(AiEngine.helperModel(helpers, main, smallCard), four);
    eq(AiEngine.helperModel(helpers, four, smallCard).getFileName().toString(), "Qwen3.5-2B-Q4_K_M.gguf");
    eq(AiEngine.helperModel(helpers, main, null), null);
    eq(AiEngine.helperModel(helpers, main, new AiGpus.Gpu("GPU-a", "RTX 3060 Laptop", 5_000 * mb, 6144 * mb)), null);
    eq(AiGpus.forVision(two, List.of(bigCard), eyes, null), smallCard);
    eq(AiGpus.forVision(two, List.of(bigCard), eyes, four), null);
    eq(AiGpus.forVision(two, two, eyes, null), null);
    eq(AiGpus.forVision(two, List.of(bigCard), null, null), null);
    // 답을 빠르게 하는 보조 모델: 남는 카드에 먼저, 카드가 하나면 큰 모델을 올리고 자리가 남을 때만. 남는 카드에 올리면 작은 AI 는 남은 자리에 맞는 것으로.
    Path draft = sized(dir.resolve("dflash-Muse-Q4_K_M.gguf"), 1_800 * mb);
    eq(AiGpus.forDraft(two, List.of(bigCard), draft), smallCard);
    eq(AiGpus.forDraft(two, two, draft), null);
    eq(AiGpus.forDraft(two, List.of(bigCard), null), null);
    eq(AiEngine.helperModel(helpers, main, AiGpus.spare(AiGpus.taken(two, smallCard, 3_300 * mb), List.of(bigCard))), null);
    AiGpus.Gpu sixteen = new AiGpus.Gpu("GPU-h", "RTX 4080", 0, 16_376 * mb);
    eq(AiEngine.drafts(10_800 * mb, draft, List.of(sixteen)), true);
    eq(AiEngine.drafts(12_600 * mb, draft, List.of(sixteen)), false);
    eq(AiEngine.drafts(10_800 * mb, null, List.of(sixteen)), false);
    eq(AiEngine.drafts(10_800 * mb, draft, List.of()), false);
    // 빠진 까닭: 카드에서 비운 자리(여유 1 GB 포함)와 비어 있는 자리.
    eq(AiEngine.noDraft(12_288 * mb, 2_048 * mb, List.of(sixteen)), "그래픽 메모리가 모자랍니다. 16.0 GB 가 비어 있어야 하는데 16.0 GB 비어 있었습니다.");
    eq(AiEngine.noDraft(12_288 * mb, 2_048 * mb, List.of()), "보조 모델은 그래픽 카드로 켰을 때만 씁니다.");
    try (java.util.stream.Stream<Path> made = Files.walk(helpers)) {
      for (Path p : made.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(p);
    }
  }

  /** 자리를 차지하지 않는, 크기만 bytes 인 파일. */
  private static Path sized(Path p, long bytes) throws java.io.IOException {
    try (java.io.RandomAccessFile f = new java.io.RandomAccessFile(p.toFile(), "rw")) { f.setLength(bytes); }
    return p;
  }

  private static AiParts.Part part(String name, String text, AiParts.Rank rank) { return new AiParts.Part("[파일: " + name + "]", name, Path.of("/w/" + name), text, Set.of(), rank); }

  /** 붙일 파일을 글 길이 안에 맞추기 · 긴 파일에서 메서드 고르기 · 앞 대화. */
  private static void parts() {
    AiParts.Part asked = part("A.java", "a".repeat(50_000), AiParts.Rank.ASKED);
    AiParts.Part ref = part("B.java", "b".repeat(14_532), AiParts.Rank.IMPORT);
    AiParts.Part small = part("C.java", "c".repeat(3_000), AiParts.Rank.IMPORT);
    // 다 들어가면 모두 통째로, 붙인 차례대로.
    AiParts.Fitted f = AiParts.fit(List.of(ref, asked), Set.of("a"), AiParts.TOTAL_LIMIT);
    eq(f.text().contains("a".repeat(50_000)) && f.text().contains("b".repeat(14_532)), true);
    eq(f.text().indexOf("B.java") < f.text().indexOf("A.java"), true);
    eq(f.whole(), Set.of(Path.of("/w/A.java"), Path.of("/w/B.java")));
    eq(f.cut().size() + f.dropped().size(), 0);
    // 자리가 모자라면 물어본 파일부터, import 한 것은 작은 것부터. 못 보낸 파일은 보냈다고 하지 않는다.
    f = AiParts.fit(List.of(ref, small, asked), Set.of("a"), 53_100);
    eq(f.sent(), List.of(small, asked));
    eq(f.dropped(), List.of("B.java (14,532자)"));
    eq(f.text().contains("bbb"), false);
    eq(AiParts.fit(List.of(ref), Set.of(), -10).text(), "");
    eq(AiParts.fit(List.of(), Set.of(), 100), new AiParts.Fitted("", List.of(), List.of(), List.of(), Set.of()));
    // 흐름: 앞의 큰 서비스 때문에 뒤의 쿼리가 빠지지 않게, 큰 것은 지나가는 메서드만.
    String service = "class S {\n  void save() { dao.save(); }\n" + "  void other() { }\n".repeat(3_000) + "}\n";
    AiParts.Part s = new AiParts.Part("[이어지는 파일: S.java]", "S.java", Path.of("/w/S.java"), service, Set.of("save"), AiParts.Rank.FLOW);
    AiParts.Part q = new AiParts.Part("[이어지는 파일: M.xml]", "M.xml", Path.of("/w/M.xml"), "<select id=\"save\">" + "x".repeat(9_000) + "</select>", Set.of("save"), AiParts.Rank.FLOW);
    AiParts.Part dto = new AiParts.Part("[이어지는 파일: D.java]", "D.java", Path.of("/w/D.java"), "d".repeat(40_000), Set.of(), AiParts.Rank.FLOW);
    f = AiParts.fit(List.of(s, q, dto), Set.of(), service.length() + 2_000);
    eq(f.text().contains("dao.save()") && f.text().contains("x".repeat(9_000)), true);
    eq(f.whole().contains(Path.of("/w/M.xml")) && !f.whole().contains(Path.of("/w/S.java")), true);
    eq(f.cut().size(), 1);
    eq(AiParts.fit(List.of(s, q, dto), Set.of(), AiParts.TOTAL_LIMIT).whole().size(), 3);
    // 지나가는 메서드만 골라도 통째와 같은 길이면 통째로 보낸다. 뒤 파일의 자리를 남기느라 줄이지 않는다.
    AiParts.Part v = new AiParts.Part("[이어지는 파일: V.java]", "V.java", Path.of("/w/V.java"), "class V {\n  void check() {" + " a();".repeat(1_600) + " }\n  void b() { }\n}\n", Set.of("check"), AiParts.Rank.FLOW);
    AiParts.Part query = new AiParts.Part("[이어지는 파일: B.xml]", "B.xml", Path.of("/w/B.xml"), "<select id=\"save\">" + "x".repeat(30_000) + "</select>", Set.of("save"), AiParts.Rank.FLOW);
    f = AiParts.fit(List.of(v, query), Set.of(), 36_000);
    eq(f.whole().contains(Path.of("/w/V.java")), true);
    // 같은 업무: 같은 업무 폴더이거나 이름 머리가 같은 것.
    List<Path> bid = List.of(Path.of("/s/sales/od/service/SalesOrderItemService.java"));
    eq(AiParts.sameWork(Path.of("/s/sales/od/validator/OrderCheck.java"), bid), true);
    eq(AiParts.sameWork(Path.of("/s/sales/com/SalesOrderRow.java"), bid), true);
    eq(AiParts.sameWork(Path.of("/s/sales/ct/service/SalesContractService.java"), bid), false);
    // 이름을 부른 파일이 다 못 들어가게 커도, import 한 파일이 많아도 흐름은 간다.
    f = AiParts.fit(List.of(small, part("Huge.vue", "v".repeat(200_000), AiParts.Rank.ASKED), q), Set.of(), 60_000);
    eq(f.whole().contains(Path.of("/w/M.xml")), true);
    f = AiParts.fit(List.of(ref, q), Set.of(), 15_000);
    eq(f.whole(), Set.of(Path.of("/w/M.xml")));
    eq(AiParts.Room.BASE.left(List.of(AiChat.Message.user("a".repeat(100_000)))), 70_000);
    // 엔진 글 길이가 크면 더 보내고, 못 읽으면 기본값.
    eq(AiEngine.parseContext("{\"default_generation_settings\":{\"n_ctx\":32768}}"), 32768);
    eq(AiEngine.parseContext("{}"), 0);
    eq(AiEngine.context(1, List.of()), AiEngine.CONTEXT);
    long gb = 1024L * 1024 * 1024;
    eq(List.of(AiEngine.context(10 * gb, 11 * gb), AiEngine.context(10 * gb, 13 * gb), AiEngine.context(10 * gb, 15 * gb)), List.of(65536, 131072, 262144));
    eq(List.of(AiEngine.shared(10 * gb, 11 * gb), AiEngine.shared(10 * gb, 12 * gb), AiEngine.shared(10 * gb, 15 * gb)), List.of(65536, 131072, 262144));
    eq(AiParts.Room.of(131072, 3.0).total() > AiParts.Room.of(65536, 3.0).total(), true);
    eq(AiParts.Room.of(65536, 2.0).total() < AiParts.Room.of(65536, 3.5).total(), true);
    eq(AiEngine.sample("가".repeat(200_000)).length(), 60_000);
    eq(AiEngine.sample("짧다"), "짧다");
    // 줄 번호는 통째로 간 파일에만.
    AiParts.Part src = part("N.java", "a\nb", AiParts.Rank.ASKED);
    eq(AiParts.numbered("a\nb"), "1\ta\n2\tb\n");
    eq(AiParts.numbered(AiParts.fit(List.of(src), Set.of(), 1_000), List.of(src)).contains("2\tb"), true);
    eq(AiParts.numbered(AiParts.fit(List.of(src), Set.of(), -10), List.of(src)).contains("2\tb"), false);
    eq(AiParts.left(AiParts.fit(List.of(src), Set.of(), 1_000)), "");

    // 한도를 넘는 파일: 물어본 메서드와 그 메서드가 부르는 메서드만 통째로.
    String filler = "  void other%d() {\n" + "    // 다른 일 }{\n".repeat(200) + "  }\n\n";
    StringBuilder big = new StringBuilder("package a;\n\n@Service(value = \"x{\")\npublic class Big {\n  private final Dao dao;\n\n  public Big(Dao dao) { this.dao = dao; }\n\n");
    for (int k = 0; k < 30; k++) big.append(filler.formatted(k));
    big.append("""
        /** 저장한다. */
        @PostMapping(value = {"/a", "/b"})
        public <T> List<T> saveAll(@RequestBody Map<String, List<T>> in, int n) throws IOException, SqlException {
          if (n > 0) { check(in); }
          String s = "}";
          return dao.save(in);
        }

      """);
    for (int k = 30; k < 60; k++) big.append(filler.formatted(k));
    big.append("  private void check(Object o) {\n    char c = '{';\n    for (;;) { break; }\n  }\n}\n");
    AiParts.Part whole = part("Big.java", big.toString(), AiParts.Rank.ASKED);
    f = AiParts.fit(List.of(whole), AiSource.names("Big 의 saveAll 메서드 봐줘"), AiParts.TOTAL_LIMIT);
    eq(big.length() > AiParts.TOTAL_LIMIT, true);
    eq(f.text().contains("@Service") && f.text().contains("/** 저장한다. */") && f.text().contains("return dao.save(in);\n  }"), true);
    eq(f.text().contains("char c = '{';") && !f.text().contains("void other5()") && f.text().contains("줄임)"), true);
    eq(f.cut().size(), 1);
    // 클래스 이름만 부르면 생성자를 부른 것이 아니다: 앞부분을 보낸다.
    f = AiParts.fit(List.of(whole), AiSource.names("Big 전체 소스 보여줘"), AiParts.TOTAL_LIMIT);
    eq(f.text().contains("void other5()") && f.text().length() > AiParts.TOTAL_LIMIT - 1_000, true);

    eq(methods("const save = async (a) => {\n x()\n}\nfunction load({ a, b }) { y() }\nexport default { methods: { go(e) { if (e) { z() } }, run: function (k) { } } }\nconst one = e => { q() }\n"),
       List.of("save", "load", "go", "run", "one"));
    eq(methods("class A(val b: Int) {\n fun find(id: Long): List<Int> { return x }\n}\n"), List.of("find"));
    eq(methods("Runnable r = new Runnable() {\n public void run() { }\n};\n"), List.of("run"));
    eq(methods("class A { void broken() { "), List.of());
    String xml = "<mapper namespace=\"a\">\n<sql id=\"cols\">A, B</sql>\n<select id=\"findAll\" resultType=\"x\">SELECT <include refid=\"cols\"/> FROM T</select>\n"
      + "<select id=\"other\">" + "x".repeat(2_000) + "</select>\n</mapper>";
    String picked = AiMethods.pick(xml, Set.of("findall"), 1_000);
    eq(picked.contains("A, B") && picked.contains("SELECT <include") && !picked.contains("xxx"), true);
    eq(AiMethods.pick(xml, Set.of("none"), 1_000), null);

    // 앞 대화: 길면 오래된 짝부터 빼고, 이름 없는 질문은 앞에서 부른 이름을 따른다.
    List<AiChat.Message> h = List.of(AiChat.Message.user("OrderService 설명해줘"), AiChat.Message.assistant("x".repeat(30_000)),
      AiChat.Message.user("왜 그래?"), AiChat.Message.assistant("y".repeat(20_000)));
    eq(AiParts.recent(h), h.subList(2, 4));
    eq(AiParts.recent(List.of()), List.of());
    // 넘치면 앞부분을 요약하고 반은 비운다. 다 들어가면 요약하지 않는다.
    List<AiChat.Message> shorter = List.of(h.get(0), h.get(1), h.get(2), AiChat.Message.assistant("y".repeat(15_000)));
    eq(AiParts.old(shorter), 2);
    eq(AiParts.old(h), 4);
    eq(AiParts.old(h.subList(2, 4)), 0);
    eq(AiParts.old(List.of(AiChat.Message.user("q"), AiChat.Message.assistant("z".repeat(50_000)))), 2);
    List<AiChat.Message> memo = AiPrompt.memo("앞 요약", h);
    eq(memo.get(1).content().contains("앞 요약") && memo.get(1).content().contains("OrderService 설명해줘") && memo.get(1).content().length() < 20_000, true);

    // 줄 범위로 읽기: 줄 번호를 붙이고, 자리가 모자라면 어디부터 이어 읽을지 알린다.
    String ten = "l1\nl2\nl3\nl4\nl5\nl6\nl7\nl8\nl9\nl10";
    eq(AiLines.slice(ten, new AiLines.Range(3, 4), "A.java", 1_000), "(전체 10줄 가운데 3~4줄. 왼쪽 숫자는 줄 번호다)\n3\tl3\n4\tl4\n");
    eq(AiLines.slice(ten, new AiLines.Range(9, 99), "A.java", 1_000).contains("9~10줄"), true);
    eq(AiLines.slice(ten, new AiLines.Range(1, 99), "A.java", 12).endsWith("「필요: A.java 3~10」)\n"), true);
    eq(AiLines.slice(ten, new AiLines.Range(50, 60), "A.java", 100), "(전체 10줄이라 50~60줄은 없다)\n");
    eq(AiLines.slice("x".repeat(100), new AiLines.Range(1, 1), "A.js", 10).contains("xxxxxxxxxx…"), true);
    eq(AiLines.want("a/B.java:3~9"), new AiLines.Want("a/B.java", new AiLines.Range(3, 9)));
    eq(AiLines.want("B.save"), new AiLines.Want("B.save", null));
    eq(AiLines.want("B.java:0~0"), new AiLines.Want("B.java:0~0", null));
    eq(AiLines.want("B.java:99999999999~1").lines(), null);
    String two = "class A {\n  void one() {\n    x();\n  }\n\n  void two() {\n  }\n}";
    eq(AiLines.map(two, "A.java", 500).contains("전체 8줄") && AiLines.map(two, "A.java", 500).contains("one 2~4, two 6~7"), true);
    AiParts.Fitted longFile = AiParts.fit(List.of(new AiParts.Part("[현재 파일]", "Big.java", Path.of("/p/Big.java"), "class Big {\n" + "  int a;\n".repeat(5_000) + "  void save() {\n  }\n}", Set.of(), AiParts.Rank.CURRENT)), Set.of(), 10_000);
    eq(longFile.text().contains("필요: Big.java 120~260") && longFile.text().contains("save 5002~5003") && longFile.text().length() <= 10_000, true);

    // 생각한 글: 그 답에만 붙고, 자리가 모자라면 오래된 것부터 빠진다.
    AiThoughts th = new AiThoughts(new AiParts.Room(1_000, 1_000));
    th.put("필요: A.java", "첫 생각");
    th.put("필요: B.java", "b".repeat(500));
    th.put("필요: C.java", " ");
    List<AiChat.Message> tl = List.of(AiChat.Message.user("질문"), AiChat.Message.assistant("필요: A.java"), AiChat.Message.more("A 소스"),
      AiChat.Message.assistant("필요: B.java"), AiChat.Message.more("B 소스"), AiChat.Message.assistant("필요: C.java"));
    List<AiChat.Message> tw = th.with(tl);
    eq(List.of(tw.get(0).thought(), tw.get(1).thought(), tw.get(3).thought().length(), tw.get(5).thought()), List.of("", "첫 생각", 500, ""));
    th.put("필요: B.java", "b".repeat(575));
    eq(th.with(tl).get(1).thought(), "");
    eq(AiChat.body(tw, "high", null, true).contains("\"content\":\"필요: A.java\",\"reasoning_content\":\"첫 생각\""), true);
    eq(AiChat.body(tl, "high", null, true).contains("reasoning_content"), false);
    eq(AiChat.marked(tl).get(2).content(), "<tool_response>\nA 소스\n</tool_response>");
    eq(AiChat.marked(tl).get(0).content(), "질문");
    eq(AiEngine.parseDropsThoughts("{\"chat_template\":\"content.startswith('<tool_response>')\"}"), true);
    eq(AiEngine.parseDropsThoughts("{\"chat_template\":\"x\"}") || AiEngine.parseDropsThoughts("{}"), false);
    eq(AiParts.naming("전체 소스 보여줘", h), "OrderService 설명해줘");
    eq(AiParts.naming("UserService 는?", h), "UserService 는?");
    eq(AiParts.naming("전체 소스 보여줘", List.of()), "전체 소스 보여줘");
  }

  private static List<String> methods(String code) {
    List<String> out = new java.util.ArrayList<>();
    for (AiMethods.Method m : AiMethods.methods(code)) out.add(m.name());
    return out;
  }

  public static void main(String[] args) throws IOException {
    // JSON: 객체 · 배열 · 이스케이프 · 숫자 · 참거짓, 틀린 글은 예외.
    Object j = Json.parse("{\"a\":[1,2.5,{\"b\":\"줄\\n\\\"따옴\\\" \\u0041\"}],\"t\":true,\"n\":null}");
    eq(Json.string(j, "a", 2, "b"), "줄\n\"따옴\" A");
    eq(Json.at(j, "a", 1), 2.5);
    eq(Json.at(j, "t"), Boolean.TRUE);
    eq(Json.at(j, "a", 9), null);
    eq(Json.parse(Json.quote("탭\t\u0001끝\\")), "탭\t\u0001끝\\");
    for (String bad : List.of("{", "{\"a\" 1}", "[1,]x", "\"끝없음", "{\"a\":\"\\u12\"}")) {
      try {
        Json.parse(bad);
        throw new AssertionError("틀린 JSON 을 받았습니다: " + bad);
      }
      catch (IllegalArgumentException expected) {
        // 기대한 대로
      }
    }

    // 스트림 조각: 생각 글 · 답 글 · 빈 조각 · 끝 표시 · 오류.
    eq(AiChat.piece("data: {\"choices\":[{\"delta\":{\"reasoning_content\":\"음\"}}]}"), new AiChat.Piece(true, "음"));
    eq(AiChat.piece("data: {\"choices\":[{\"delta\":{\"content\":\"SELECT\"}}]}"), new AiChat.Piece(false, "SELECT"));
    eq(AiChat.piece("data: {\"choices\":[{\"delta\":{\"role\":\"assistant\",\"content\":null}}]}"), null);
    eq(AiChat.piece("data: [DONE]"), null);
    eq(AiChat.piece(": ping"), null);
    eq(AiChat.timings("data: {\"choices\":[],\"timings\":{\"predicted_n\":12.0,\"predicted_per_second\":30.5}}"),
       Map.of("predicted_n", 12.0, "predicted_per_second", 30.5));
    eq(AiChat.timings("data: {\"choices\":[{\"delta\":{\"content\":\"x\"}}]}"), null);
    // 답 여러 번의 속도와 보조 모델 적중률. 수치가 없는 엔진 · 보조 모델 없이 쓴 답도 있다.
    AiSpeed speed = new AiSpeed();
    speed.add(Map.of("predicted_n", 0.0, "predicted_ms", 0.0));
    speed.add(null);
    eq(speed.perSecond(), 0L);
    speed.add(Map.of("predicted_n", 100.0, "predicted_ms", 2000.0));
    eq(speed.perSecond(), 50L);
    eq(speed.hit(), -1);
    speed.add(Map.of("predicted_n", 300.0, "predicted_ms", 2000.0, "draft_n", 200.0, "draft_n_accepted", 142.0));
    eq(speed.perSecond(), 100L);
    eq(speed.hit(), 71);
    try {
      AiChat.piece("data: {\"error\":{\"message\":\"글 칸을 넘었습니다\"}}");
      throw new AssertionError("오류 조각을 넘겼습니다");
    }
    catch (IllegalStateException expected) {
      eq(expected.getMessage(), "글 칸을 넘었습니다");
    }

    // 예제 이름: 대문자 테이블 · 칼럼만, 문자열 · 주석 · 함수 · 값 자리 · 소문자 별칭 · SQL 낱말은 뺀다.
    String ex = """
        SELECT o.ORDER_ID
             , COUNT(*) AS CNT  -- ORDERS 건수
             , NVL(o.AMT, 0) AS AMT
          FROM ORDERS o, CUSTOMER c
         WHERE o.CUST_ID = c.CUST_ID(+)
           AND o.STATUS = 'ORDERS'
           AND o.ORDER_DT >= :FROM_DT
         GROUP BY o.ORDER_ID, o.AMT""";
    eq(AiPrompt.names(ex), List.of("ORDER_ID", "CNT", "AMT", "ORDERS", "CUSTOMER", "CUST_ID", "STATUS", "ORDER_DT"));

    // 짝 바꾸기: 내 테이블 · 칼럼에 있는 이름으로만, 글자 그대로 바꾼다. 주석 · 문자열 · 값 자리는 그대로.
    Map<String, String> pairs = AiPrompt.parseMap("이렇게 바꿉니다:\n```json\n{\"ORDERS\":\"tb_order\",\"ORDER_ID\":\"ORD_NO\",\"CUST_ID\":\"CUST_NO\"," +
                                                  "\"CUSTOMER\":\"TB_CUST\",\"AMT\":\"없는칼럼\",\"FROM_DT\":\"ORD_DT\"}\n```");
    AiPrompt.Mapped m = AiPrompt.apply(ex, pairs, Set.of("TB_ORDER", "ORD_NO", "CUST_NO", "TB_CUST", "ORD_DT"));
    eq(m.sql(), """
        SELECT o.ORD_NO
             , COUNT(*) AS CNT  -- ORDERS 건수
             , NVL(o.AMT, 0) AS AMT
          FROM TB_ORDER o, TB_CUST c
         WHERE o.CUST_NO = c.CUST_NO(+)
           AND o.STATUS = 'ORDERS'
           AND o.ORDER_DT >= :FROM_DT
         GROUP BY o.ORD_NO, o.AMT""");
    eq(m.skipped(), Map.of("AMT", "없는칼럼", "FROM_DT", "ORD_DT"));
    eq(AiPrompt.parseMap("JSON 아님"), Map.of());
    eq(AiPrompt.parseMap("{깨짐"), Map.of());

    // 모든 예제에서 이름 뽑기 · 빈 짝 바꾸기가 예외 없이 원문을 그대로 둔다.
    for (Examples.Example e : Examples.ALL) {
      for (DbKind k : DbKind.values()) {
        String sql = e.sql(k);
        AiPrompt.names(sql);
        eq(AiPrompt.apply(sql, Map.of(), Set.of()).sql(), sql);
      }
    }

    // 비슷한 예제: 띄어쓰기 · 낱말 끝이 달라도 찾고, 점수 높은 순, 개수 제한.
    List<Examples.Example> sim = AiPrompt.similar("중복된 행 찾기", Examples.ALL, AiPrompt.EXAMPLE_COUNT);
    if (sim.isEmpty() || sim.size() > AiPrompt.EXAMPLE_COUNT) throw new AssertionError("비슷한 예제 수: " + sim.size());
    eq(AiPrompt.similar("", Examples.ALL, 3), List.of());

    // 테이블 설명: 길면 뒤 테이블을 빼고 뺀 수를 적는다.
    AiPrompt.Column col = new AiPrompt.Column("C", "VARCHAR2(10)", true, "주석");
    String one = AiPrompt.schema(List.of(new AiPrompt.Table("T1", "표", List.of(col))));
    eq(one, "[테이블]\nT1  -- 표\n  C VARCHAR2(10) PK  -- 주석\n");
    List<AiPrompt.Column> many = new java.util.ArrayList<>();
    for (int k = 0; k < 400; k++) many.add(new AiPrompt.Column("COLUMN_" + k, "NUMBER", false, ""));
    String big = AiPrompt.schema(List.of(new AiPrompt.Table("A", "", many), new AiPrompt.Table("B", "", many)));
    if (big.length() > AiPrompt.SCHEMA_LIMIT + 100 || !big.contains("1개는 뺐습니다")) throw new AssertionError("긴 설명 줄이기: " + big.length());

    // 마지막 코드 블록.
    eq(AiPrompt.lastCode("설명\n```sql\nSELECT 1\n  FROM DUAL\n```\n끝"), "SELECT 1\n  FROM DUAL");
    eq(AiPrompt.lastCode("```java\nA\n```\n그리고\n```sql\nB\n```"), "B");
    eq(AiPrompt.lastCode("코드 없음"), null);

    // 답을 화면 조각으로: 글(HTML)과 코드.
    eq(AiMarkdown.parse("설명\n```sql\nSELECT 1\n\n  FROM DUAL\n```\n끝"), List.of(
      new AiMarkdown.Block(false, "", "<p>설명</p>", true), new AiMarkdown.Block(true, "sql", "SELECT 1\n\n  FROM DUAL", true),
      new AiMarkdown.Block(false, "", "<p>끝</p>", true)));
    eq(AiMarkdown.parse("```java\nList<A> a;"), List.of(new AiMarkdown.Block(true, "java", "List<A> a;", false)));
    eq(AiMarkdown.parse("```"), List.of(new AiMarkdown.Block(true, "", "", false)));
    eq(AiMarkdown.parse(""), List.of());
    eq(AiMarkdown.parse("1. 하나\n   ```xml\n   <if test='a'>\n     B\n   ```\n2. 둘"), List.of(
      new AiMarkdown.Block(false, "", "<ol start=\"1\"><li>하나</li></ol>", true), new AiMarkdown.Block(true, "xml", "<if test='a'>\n  B", true),
      new AiMarkdown.Block(false, "", "<ol start=\"2\"><li>둘</li></ol>", true)));
    eq(AiMarkdown.parse("````\n```\n````").get(0).text(), "```");
    String[][] texts = {
      {"## 원인 ##\n글\n둘째", "<h2>원인</h2><p>글<br>둘째</p>"},
      {"- a\n  - b\n  - c\n- d\n  이어짐\n\n글", "<ul><li>a<ul><li>b</li><li>c</li></ul></li><li>d<br>이어짐</li></ul><p>글</p>"},
      {"- a\n\n- b", "<ul><li>a</li><li>b</li></ul>"},
      {"- a\n1. b", "<ul><li>a</li></ul><ol start=\"1\"><li>b</li></ol>"},
      {"| 칼럼 | 값 |\n|---|:-:|\n| A | `x` |\n| B \\| C | |", "<table><tr><th>칼럼</th><th>값</th></tr><tr><td>A</td><td><code>x</code></td></tr><tr><td>B | C</td><td></td></tr></table>"},
      {"| 표 아님 |", "<p>| 표 아님 |</p>"},
      {"a\n---\n> 하나\n> 둘", "<p>a</p><hr><blockquote>하나<br>둘</blockquote>"},
      {"**`USER_ID` 값**이 List<String> & \"빈 값\"", "<p><b><code>USER_ID</code> 값</b>이 List&lt;String&gt; &amp; &quot;빈 값&quot;</p>"},
      {"COUNT(*) 와 SUM(*) , a * b * c, SELECT * FROM a, b.* c.*", "<p>COUNT(*) 와 SUM(*) , a * b * c, SELECT * FROM a, b.* c.*</p>"},
      {"*기울임* USER_ID_NO `**그대로**` ``a`b``", "<p><i>기울임</i> USER_ID_NO <code>**그대로**</code> <code>a`b</code></p>"},
      {"[문서](https://a.b/c?d=1&e=2) [x](javascript:a)", "<p><a href=\"https://a.b/c?d=1&amp;e=2\">문서</a> [x](javascript:a)</p>"},
      {"**닫지 않음", "<p>**닫지 않음</p>"},
    };
    for (String[] t : texts) eq(AiMarkdown.parse(t[0]), List.of(new AiMarkdown.Block(false, "", t[1], true)));
    eq(List.of(AiMarkdown.extension("SQL"), AiMarkdown.extension("typescript"), AiMarkdown.extension(""), AiMarkdown.extension("c++"), AiMarkdown.extension("vue")),
       List.of("sql", "ts", "txt", "txt", "vue"));

    // 프런트 파일이 가져오는 프로젝트 안 파일.
    eq(AiPrompt.frontImports("""
      import { ref } from 'vue'
      import Grid from '@/components/Grid.vue'
      import {
        a,
        b
      } from "../api/user"
      import './style.css'
      const X = () => import('./X.vue')
      const y = require('~/util/y')
      import Grid2 from '@/components/Grid.vue'
      """), List.of("vue", "@/components/Grid.vue", "../api/user", "./style.css", "./X.vue", "~/util/y"));
    eq(AiPrompt.frontImports("import axios from 'axios'\nimport x from 'https://cdn.x/y.js'"), List.of("axios"));
    eq(AiPrompt.frontImports("import Btn from 'components/Btn'"), List.of("components/Btn"));

    // JSP · HTML 이 붙인 파일: include · jsp:include · c:import · 스크립트 src · th:src · tagdir 태그. 컨텍스트 경로는 떼고 값 섞인 것 · 바깥 주소는 뺀다.
    eq(AiPrompt.pageRefs("""
      <%@ page contentType="text/html" %>
      <%@ include file="/WEB-INF/views/common/header.jsp" %>
      <%@ taglib prefix="ui" tagdir="/WEB-INF/tags/ui/" %>
      <jsp:include page="menu.jsp" flush="true"/>
      <jsp:include page="${body}"/>
      <c:import url="/WEB-INF/views/footer.jsp"/>
      <script type="text/javascript" src="${pageContext.request.contextPath}/js/user.js?v=3"></script>
      <script src="<%=request.getContextPath()%>/js/app.js"></script>
      <script src="https://cdn.example.com/jquery.js"></script>
      <script th:src="@{/js/page.js}"></script>
      <ui:grid id="g"/><ui:grid id="h"/><ui:search/>
      <c:out value="${user.name}"/>
      """), List.of("/WEB-INF/views/common/header.jsp", "menu.jsp", "/WEB-INF/views/footer.jsp", "/js/user.js", "/js/app.js",
                    "/js/page.js", "/WEB-INF/tags/ui/grid.tag", "/WEB-INF/tags/ui/search.tag"));
    eq(AiPrompt.pageRefs("<div>${a}</div>"), List.of());

    // tsconfig · jsconfig 별칭: 주석 · 끝 쉼표 허용, paths 의 * 자리, baseUrl.
    String tsconfig = """
      {
        // 경로 별칭
        "compilerOptions": {
          "baseUrl": "./src", /* 뿌리 */
          "paths": {
            "@components/*": ["components/*", "shared/*",],
            "@api": ["api/index.ts"],
            "http://x": ["a"]
          },
        },
      }
      """;
    eq(AiPrompt.aliasTargets(tsconfig, "@components/Grid"), List.of("src/components/Grid", "src/shared/Grid", "src/@components/Grid"));
    eq(AiPrompt.aliasTargets(tsconfig, "@api"), List.of("src/api/index.ts", "src/@api"));
    eq(AiPrompt.aliasTargets(tsconfig, "views/Main"), List.of("src/views/Main"));
    eq(AiPrompt.aliasTargets("{\"compilerOptions\":{\"paths\":{\"@/*\":[\"./src/*\"]}}}", "@/a/b"), List.of("src/a/b"));
    eq(AiPrompt.aliasTargets("{\"compilerOptions\":{}}", "x"), List.of());
    eq(AiPrompt.aliasTargets("{ 틀린 글", "x"), List.of());
    eq(AiPrompt.jsonc("{\"a\": \"//안 지움, }\", /* x */ \"b\": [1,],}"), "{\"a\": \"//안 지움, }\",   \"b\": [1]}");

    // 엔진 기록: 탭으로 나눈 네 칸, 틀리면 null.
    AiEngine.Running r = new AiEngine.Running(54321, 1234L, "Qwen3.5-9B-Q4_K_M.gguf", "cuda");
    eq(AiEngine.parseState(AiEngine.formatState(r)), r);
    eq(AiEngine.parseState("x\t1\ta\tb"), null);
    eq(AiEngine.parseState("1\t2\t3"), null);

    // 그래픽 카드: 메모리 큰 것부터, 연결이 끊긴 카드의 에러 줄 · 메모리를 못 읽은 카드는 뺀다.
    List<AiGpus.Gpu> two = AiGpus.parse("GPU-a, NVIDIA GeForce RTX 3060 Laptop GPU, 412, 6144\r\n" +
                                        "GPU-b, NVIDIA GeForce RTX 5060 Ti, 300, 16311\r\n" +
                                        "GPU-c, NVIDIA T400, [N/A], [N/A]\r\nUnable to determine the device handle for GPU1: GPU is lost.\r\n");
    long mb = 1024L * 1024;
    AiGpus.Gpu smallCard = new AiGpus.Gpu("GPU-a", "RTX 3060 Laptop", 412 * mb, 6144 * mb);
    AiGpus.Gpu bigCard = new AiGpus.Gpu("GPU-b", "RTX 5060 Ti", 300 * mb, 16311 * mb);
    eq(two, List.of(bigCard, smallCard));
    eq(AiGpus.parse(""), List.of());
    long q3 = 13_414 * mb;
    long q4 = 14_960 * mb;
    AiGpus.Choice auto = AiGpus.parseChoice("");
    eq(auto, new AiGpus.Choice(AiGpus.AUTO, ""));
    eq(AiGpus.pick(auto, two, q3), List.of(bigCard));
    eq(AiGpus.pick(auto, two, q4), two);
    eq(AiGpus.pick(AiGpus.parseChoice("all\t"), two, q3), two);
    eq(AiGpus.pick(AiGpus.parseChoice("GPU-a\tRTX 3060 Laptop"), two, q4), List.of(smallCard));
    // 고른 카드가 빠졌으면 자동, 한 장뿐이면 그 카드, 카드가 없으면 빈 목록(엔진이 고름).
    eq(AiGpus.pick(new AiGpus.Choice("GPU-x", "RTX 4090"), two, q3), List.of(bigCard));
    eq(AiGpus.pick(new AiGpus.Choice("GPU-b", "RTX 5060 Ti"), List.of(smallCard), q4), List.of(smallCard));
    eq(AiGpus.pick(auto, List.of(), q3), List.of());
    // 다른 프로그램이 큰 카드를 쓰고 있어 모자라면 같이 쓴다.
    AiGpus.Gpu crowded = new AiGpus.Gpu("GPU-b", "RTX 5060 Ti", 8_000 * mb, 16311 * mb);
    eq(AiGpus.pick(auto, List.of(crowded, smallCard), q3), List.of(crowded, smallCard));
    // 모델이 카드에 들거나, 못 올린 몫이 남은 메모리에 들 때만 사본 없이 올린다. 카드를 못 읽었으면 엔진에 맡긴다.
    long gb = 1024 * mb;
    eq(AiEngine.noCopy(q3, List.of(bigCard), 4 * gb), true);
    eq(AiEngine.noCopy(q3, List.of(smallCard), 8 * gb), false);
    eq(AiEngine.noCopy(q3, List.of(smallCard), 12 * gb), true);
    eq(AiEngine.noCopy(q3, List.of(), 32 * gb), false);
    eq(AiEngine.noCopy(q3, List.of(bigCard), -1), false);
    // 엔진이 쓰는 카드 기록: 다른 엔진 것이면 모름(null), CPU 로 켰으면 빈 목록.
    spare(two, bigCard, smallCard, mb);
    String used = AiGpus.formatUsed(77, two);
    eq(AiGpus.parseUsed(used, 77, 0), List.of("GPU-b", "GPU-a"));
    eq(AiGpus.parseUsed(used, 77, 1), List.of("RTX 5060 Ti", "RTX 3060 Laptop"));
    eq(AiGpus.parseUsed(used, 78, 0), null);
    eq(AiGpus.parseUsed(AiGpus.formatUsed(77, List.of()), 77, 0), List.of());
    // 메모리 안내: 카드를 못 읽으면 6 GB 노트북 기준, 읽었으면 카드마다 여유 1 GB 를 뺀 합.
    eq(AiEngine.gpuShare(List.of()), 4_500 * mb);
    eq(AiEngine.gpuShare(two), (16311 - 300 - 1024 + 6144 - 412 - 1024) * mb);

    // 빈 포트: 운영체제가 준 포트를 바로 열 수 있다(다른 서버와 겹치지 않음).
    int port = AiEngine.freePort();
    try (ServerSocket s = new ServerSocket(port, 1, InetAddress.getLoopbackAddress())) {
      eq(s.getLocalPort(), port);
    }
    eq(AiEngine.healthy(port), false);

    // 짝 고르기 질문: 바꿀 이름마다 빈 값을 둔 JSON 을 준다.
    if (!AiPrompt.mapQuestion("t", "SELECT 1", List.of("ORDERS", "CUST_ID"), "").contains("{\"ORDERS\": \"\", \"CUST_ID\": \"\"}"))
      throw new AssertionError("짝 고르기 빈 JSON");

    // 그림을 붙인 질문: 글 + 그림 조각 배열. 그림 없으면 글 그대로.
    String withImage = AiChat.body(List.of(AiChat.Message.user("보여?", List.of("data:image/png;base64,AA=="))), false);
    if (!withImage.contains("\"content\":[{\"type\":\"text\",\"text\":\"보여?\"},{\"type\":\"image_url\",\"image_url\":{\"url\":\"data:image/png;base64,AA==\"}}]"))
      throw new AssertionError(withImage);
    if (!AiChat.body(List.of(AiChat.Message.user("글")), true).contains("\"content\":\"글\"")) throw new AssertionError("글만");
    if (!AiChat.body(List.of(AiChat.Message.user("글")), true).contains("\"enable_thinking\":true")) throw new AssertionError("생각 켬");
    if (!AiChat.body(List.of(AiChat.Message.user("글")), "xhigh", null).contains("\"enable_thinking\":true,\"reasoning_effort\":\"xhigh\"}}")) throw new AssertionError("생각 단계");
    if (!AiChat.body(List.of(AiChat.Message.user("글")), AiChat.OFF, null).endsWith("{\"enable_thinking\":false}}")) throw new AssertionError("생각 끔");
    eq(AiEngine.parseEfforts("{\"chat_template_caps\":{\"reasoning_effort_levels\":[\"xhigh\",\"low\",\"high\"]},\"chat_template\":\"\"}"), List.of(AiChat.OFF, "low", "high", "xhigh"));
    eq(AiEngine.parseEfforts("{\"chat_template\":\"reasoning_effort not in ('xhigh', 'high', 'low', 'off')\"}"), List.of("low", "high", "xhigh"));
    eq(AiEngine.parseEfforts("{\"chat_template\":\"enable_thinking reasoning_effort 'low' 'high'\"}"), List.of(AiChat.OFF, "low", "high"));
    eq(AiEngine.parseEfforts("{\"chat_template\":\"enable_thinking 'high'\"}"), List.of());

    // 모델 파일에 권하는 값이 있으면 Qwen 의 값을 보내지 않는다.
    eq(AiEngine.parseOwnSampling("{\"default_generation_settings\":{\"params\":{\"temperature\":0.800000011920929,\"top_k\":40}}}"), false);
    eq(AiEngine.parseOwnSampling("{\"default_generation_settings\":{\"params\":{\"temperature\":1.0,\"top_k\":64}}}"), true);
    eq(AiEngine.parseOwnSampling("{}"), false);
    eq(AiChat.body(List.of(), "high", null, true).contains("temperature"), false);
    eq(AiChat.body(List.of(), "high", null, true, 8000).contains(",\"max_tokens\":8000,\"chat_template_kwargs\""), true);
    eq(AiChat.body(List.of(), "high", null, true).contains("max_tokens"), false);
    eq(AiChat.body(List.of(), "high", null, true, 0, "[]").contains(",\"tools\":[],\"tool_choice\":\"auto\",\"parallel_tool_calls\":true,\"chat_template_kwargs\""), true);
    eq(AiChat.body(List.of(), "high", null, true).contains("tools"), false);
    // 엔진이 보내는 모양: 이름은 첫 줄에만, 인자는 칸 번호별로 잘게 나뉘어 온다.
    java.util.Map<Integer, String[]> calling = new java.util.TreeMap<>();
    AiChat.calls("data: {\"choices\":[{\"finish_reason\":null,\"index\":0,\"delta\":{\"tool_calls\":[{\"index\":0,\"id\":\"a\",\"type\":\"function\",\"function\":{\"name\":\"read_file\",\"arguments\":\"{\"}}]}}]}", calling);
    AiChat.calls("data: {\"choices\":[{\"finish_reason\":null,\"index\":0,\"delta\":{\"tool_calls\":[{\"index\":0,\"function\":{\"arguments\":\"\\\"path\\\":\"}}]}}]}", calling);
    AiChat.calls("data: {\"choices\":[{\"finish_reason\":null,\"index\":0,\"delta\":{\"tool_calls\":[{\"index\":0,\"function\":{\"arguments\":\"\\\"A.vue\\\"}\"}}]}}]}", calling);
    AiChat.calls("data: {\"choices\":[{\"finish_reason\":null,\"index\":0,\"delta\":{\"tool_calls\":[{\"index\":1,\"id\":\"b\",\"type\":\"function\",\"function\":{\"name\":\"search\",\"arguments\":\"{\\\"text\\\":\"}}]}}]}", calling);
    AiChat.calls("data: {\"choices\":[{\"index\":0,\"delta\":{\"content\":\"글\"}}]}", calling);
    List<AiChat.Call> got = AiChat.called(calling);
    eq(got.size(), 2);
    eq(got.get(0).name() + got.get(0).args() + got.get(0).id(), "read_file{path=A.vue}a");
    // 끊긴 인자는 부른 쪽이 AI 에게 알리게 null 로 남기고, 되보내는 글은 읽히는 JSON 으로 둔다.
    eq(got.get(1).args() == null, true);
    eq(got.get(1).json(), "{}");
    // 부른 도구와 결과를 되보내는 모양.
    String talk = AiChat.body(List.of(AiChat.Message.answer(new AiChat.Answer("", "생각", List.of(got.get(0)))), AiChat.Message.result(got.get(0), "내용")), "high", null, true, 0, "[]");
    if (!talk.contains("{\"role\":\"assistant\",\"content\":\"\",\"reasoning_content\":\"생각\",\"tool_calls\":[{\"id\":\"a\",\"type\":\"function\",\"function\":{\"name\":\"read_file\",\"arguments\":\"{\\\"path\\\":\\\"A.vue\\\"}\"}}]},{\"role\":\"tool\",\"content\":\"내용\",\"tool_call_id\":\"a\",\"name\":\"read_file\"}")) throw new AssertionError(talk);
    ei.db.ai.Json.parse(talk);
    eq(AiChat.body(List.of(), "high", 0.2, true).contains("\"temperature\":0.2"), true);
    eq(AiChat.body(List.of(), "high", null, false).contains("\"temperature\":0.6,\"top_p\":0.95,\"top_k\":20"), true);
    ei.db.ai.Json.parse(AiChat.body(List.of(AiChat.Message.user("글")), "high", null, true));

    // 그림 읽기 보조 파일 짝 · 모델 목록(보조 파일 제외) · 조각 합치기.
    java.nio.file.Path dir = java.nio.file.Files.createTempDirectory("aicheck");
    java.nio.file.Path models = java.nio.file.Files.createDirectories(dir.resolve(AiEngine.MODELS));
    java.nio.file.Path model = java.nio.file.Files.writeString(models.resolve("Qwen3.5-9B-Q4_K_M.gguf"), "m");
    java.nio.file.Files.writeString(models.resolve("mmproj-Qwen2.5-7B-F16.gguf"), "x");
    eq(AiEngine.visionFile(model), null);
    java.nio.file.Path vision = java.nio.file.Files.writeString(models.resolve("mmproj-Qwen3.5-9B-F16.gguf"), "v");
    eq(AiEngine.visionFile(model), vision);
    eq(AiEngine.draftFile(model), null);
    java.nio.file.Path speedup = java.nio.file.Files.writeString(models.resolve("dflash-Qwen3.5-9B-Q4_K_M.gguf"), "d");
    eq(AiEngine.draftFile(model), speedup);
    eq(AiEngine.visionFile(model), vision);
    eq(AiEngine.models(dir), List.of(model));
    eq(AiChat.full("data: {\"choices\":[{\"finish_reason\":\"length\",\"index\":0,\"delta\":{}}]}"), true);
    eq(AiChat.full("data: {\"choices\":[{\"finish_reason\":null,\"index\":0,\"delta\":{\"content\":\"\\\"length\\\"\"}}]}"), false);
    eq(AiChat.full("data: [DONE]"), false);
    eq(AiChat.errorText("{\"error\":{\"code\":400,\"message\":\"request (9 tokens) exceeds\",\"type\":\"exceed_context_size_error\"}}").contains("새 대화"), true);
    java.nio.file.Files.delete(speedup);
    java.nio.file.Files.writeString(models.resolve("dflash-Qwen3.5-2B-INT4-Q4_K.gguf"), "x");
    eq(AiEngine.draftFile(model), null);
    speedup = java.nio.file.Files.writeString(models.resolve("dflash-Qwen3.5-9B-INT4-Q4_K.gguf"), "x");
    eq(AiEngine.draftFile(model), speedup);
    java.nio.file.Files.writeString(models.resolve("B.gguf.001"), "abc");
    java.nio.file.Files.writeString(models.resolve("B.gguf.002"), "def");
    // "abcdef" 의 SHA-256
    java.nio.file.Files.writeString(models.resolve("B.gguf.sha256"), "bef57ec7f53a6d40beb640a780a639c83bc29ac8a9816f1fc6c5c6dcd93c4721  B.gguf\n");
    java.nio.file.Files.writeString(models.resolve("C.gguf.001"), "abc");
    java.nio.file.Files.writeString(models.resolve("C.gguf.sha256"), "bef57ec7f53a6d40beb640a780a639c83bc29ac8a9816f1fc6c5c6dcd93c4721");
    try {
      ei.db.ai.app.Parts.join(models, t -> {});
      throw new AssertionError("빠진 조각을 못 알아챔");
    }
    catch (IOException e) {
      if (!e.getMessage().contains("C.gguf")) throw new AssertionError(e.getMessage());
    }
    eq(java.nio.file.Files.readString(models.resolve("B.gguf")), "abcdef");
    eq(java.nio.file.Files.exists(models.resolve("B.gguf.001")), false);
    eq(java.nio.file.Files.exists(models.resolve("C.gguf")), false);
    eq(java.nio.file.Files.exists(models.resolve("C.gguf.001")), true);
    eq(java.nio.file.Files.exists(models.resolve("C.gguf.joining")), false);
    // 옛 파일이 있어도 새 조각으로 바꾼다.
    java.nio.file.Files.delete(models.resolve("C.gguf.001"));
    java.nio.file.Files.delete(models.resolve("C.gguf.sha256"));
    java.nio.file.Files.delete(models.resolve("B.gguf.sha256"));
    java.nio.file.Files.writeString(models.resolve("B.gguf.001"), "new");
    ei.db.ai.app.Parts.join(models, t -> {});
    eq(java.nio.file.Files.readString(models.resolve("B.gguf")), "new");

    // 나눠진 모델 · ngram 파일: 첫 파일만 목록에 보이고, 빠진 둘째 파일은 ngram 파일로 채우거나 무엇이 없는지 알린다.
    java.nio.file.Path home4 = java.nio.file.Files.createTempDirectory("aicheck4");
    java.nio.file.Path models4 = java.nio.file.Files.createDirectories(home4.resolve(AiEngine.MODELS));
    java.nio.file.Path single = java.nio.file.Files.writeString(models4.resolve("Qwen3.5-9B-Q4_K_M.gguf"), "m");
    java.nio.file.Path first = java.nio.file.Files.writeString(models4.resolve("Qwen4-35B-A3B-GSQ-RCO-IQ2_S-00001-of-00002.gguf"), "m");
    java.nio.file.Path vision4 = java.nio.file.Files.writeString(models4.resolve("mmproj-Qwen4-35B-A3B-BF16.gguf"), "v");
    java.nio.file.Path ngramDir = java.nio.file.Files.createDirectories(models4.resolve("ngram"));
    java.nio.file.Files.writeString(ngramDir.resolve("Other-7B-ngram-Q8_0.gguf"), "x");
    eq(AiEngine.separateNgram(single), null);
    eq(AiEngine.visionFile(first), vision4);
    try {
      AiEngine.separateNgram(first);
      throw new AssertionError("빠진 모델 파일을 못 알아챔");
    }
    catch (IOException e) {
      if (!e.getMessage().contains("Qwen4-35B-A3B-GSQ-RCO-IQ2_S-00002-of-00002.gguf")) throw new AssertionError(e.getMessage());
    }
    java.nio.file.Path beside = java.nio.file.Files.writeString(models4.resolve("Qwen4-35B-A3B-ngram-Q8_0.gguf"), "n");
    eq(AiEngine.separateNgram(first), beside);
    java.nio.file.Path inDir = java.nio.file.Files.writeString(ngramDir.resolve("Qwen4-35B-A3B-ngram-Q8_0.gguf"), "n");
    eq(AiEngine.separateNgram(first), inDir);
    java.nio.file.Files.writeString(models4.resolve("Qwen4-35B-A3B-GSQ-RCO-IQ2_S-00002-of-00002.gguf"), "n");
    eq(AiEngine.separateNgram(first), null);
    eq(AiEngine.models(home4), List.of(single, first));
    eq(AiEngine.modelBytes(first), 2L);
    eq(AiEngine.modelBytes(single), 1L);
    java.nio.file.Path three = java.nio.file.Files.writeString(models4.resolve("Qwen4-35B-A3B-Q8_0-00001-of-00003.gguf"), "m");
    eq(AiEngine.missingShards(three), List.of("Qwen4-35B-A3B-Q8_0-00002-of-00003.gguf", "Qwen4-35B-A3B-Q8_0-00003-of-00003.gguf"));

    eq(AiEngine.shortName("Qwen3.5-9B-Q4_K_M.gguf"), "Qwen3.5-9B-Q4_K_M");
    eq(AiEngine.shortName("Qwen4-35B-A3B-IQ2_S-00001-of-00002.GGUF"), "Qwen4-35B-A3B-IQ2_S");
    // 소스 낱말: 카멜 · 밑줄 이름이 같은 붙임 꼴로 만나고, 한글은 두 글자 조각.
    Map<String, Integer> w = AiSource.words("SupPartLink SUP_PART_LINK 공급사");
    eq(w.get("suppartlink"), 2);
    eq(w.containsKey("part") && w.containsKey("link") && w.containsKey("공급") && w.containsKey("급사"), true);
    eq(AiSource.words("public static final").isEmpty(), true);

    // 소스 색인: 건너뛸 폴더 · 큰 파일은 빼고, 파일 이름이 질문에 있으면 맨 앞, 바뀐 파일만 다시 읽고 지운 파일은 뺀다.
    java.nio.file.Path src = java.nio.file.Files.createTempDirectory("ai-src");
    java.nio.file.Path svc = src.resolve("back/src/SupplierSourcingReqTrxService.java");
    java.nio.file.Files.createDirectories(svc.getParent());
    StringBuilder longer = new StringBuilder();
    for (int k = 0; k < 200; k++) longer.append("// 줄 ").append(k).append('\n');
    java.nio.file.Files.writeString(svc, longer + "public class SupplierSourcingReqTrxService {\n  void sendInterface() { mapper.selectSupPartLink(); }\n}\n" + longer);
    java.nio.file.Path xml = src.resolve("back/src/SupPartLinkMapper.xml");
    java.nio.file.Files.writeString(xml, "<mapper>\n<select id=\"selectSupPartLink\">SELECT * FROM SUP_PART_LINK WHERE PART_NO = #{partNo}</select>\n</mapper>\n");
    java.nio.file.Path skipped = src.resolve("front/node_modules/lib/SupPartLink.js");
    java.nio.file.Files.createDirectories(skipped.getParent());
    java.nio.file.Files.writeString(skipped, "SupPartLink SupPartLink");
    java.nio.file.Path legacy = src.resolve("back/src/Legacy.properties");
    java.nio.file.Files.write(legacy, "msg=공급사 목록".getBytes(java.nio.charset.Charset.forName("MS949")));
    AiSource index = new AiSource(List.of(src));
    eq(index.built(), false);
    AiSource.Stats st = index.refresh(() -> false, t -> {});
    eq(st.files(), 3);
    List<AiSource.Hit> hits = index.search("SupplierSourcingReqTrxService 의 인터페이스 전송 로직", 100_000);
    eq(hits.get(0).path(), "back/src/SupplierSourcingReqTrxService.java");
    eq(hits.get(0).text().contains("class SupplierSourcingReqTrxService"), true);
    hits = index.search("SupPartLink 테이블 조회 SQL", 100_000);
    eq(hits.get(0).path(), "back/src/SupPartLinkMapper.xml");
    for (AiSource.Hit h : hits) eq(h.path().contains("node_modules"), false);
    eq(index.search("공급사 목록", 100_000).get(0).path(), "back/src/Legacy.properties");
    eq(index.search("전혀없는낱말", 100_000), List.of());
    // 관련이 뚜렷한 파일만: 찾을 낱말이 없는 질문 · 반도 안 맞는 질문이면 보내지 않고, 이름을 부르면 그 이름이 든 파일만. 이미 보낸 파일은 뺀다.
    eq(index.search("이 코드에서 뭐가 문제야? 왜 안돼? 수정하고 설명해줘 sql", 100_000), List.of());
    eq(index.search("거래명세 목록", 100_000), List.of());
    eq(index.search("SupPartLinkMapper 공급사 목록", 100_000).size(), 1);
    eq(index.search("공급사 목록", 100_000, Set.of(legacy)), List.of());
    // 이름을 부른 파일: 확장자까지 적으면 그 파일만, 같은 이름이 너무 많으면 뺀다.
    eq(index.named("SupPartLinkMapper 전체 소스 보여줘"), List.of(xml));
    eq(index.named("suppartlinkmapper.xml 과 Legacy 봐줘"), List.of(xml, legacy));
    eq(index.named("전체 소스 보여줘"), List.of());
    eq(index.relative(xml), "back/src/SupPartLinkMapper.xml");
    java.nio.file.Path same = java.nio.file.Files.createTempDirectory("ai-same");
    for (int k = 0; k < 4; k++) {
      java.nio.file.Files.createDirectories(same.resolve("p" + k));
      java.nio.file.Files.writeString(same.resolve("p" + k + "/index.vue"), "<template/>");
      if (k < 2) java.nio.file.Files.writeString(same.resolve("p" + k + "/Dup.java"), "class Dup {}");
    }
    java.nio.file.Files.writeString(same.resolve("p0/Dup.xml"), "<mapper/>");
    for (int k = 0; k < 6; k++) java.nio.file.Files.writeString(same.resolve("Trace" + k + ".java"), "class T {}");
    // 저장소가 여럿이면 어느 저장소의 것인지 경로에 보이고, 이름이 이어진 파일은 같은 저장소의 것부터.
    java.nio.file.Path work = java.nio.file.Files.createTempDirectory("ai-repos");
    for (String f : List.of("api/OrderService.java", "api/OrderMapper.xml", "api/StockService.java", "web/OrderList.vue", "web/order/index.vue", "web/order/orderApi.js")) {
      java.nio.file.Files.createDirectories(work.resolve(f).getParent());
      java.nio.file.Files.writeString(work.resolve(f), "a");
    }
    AiSource repos = new AiSource(List.of(work.resolve("api"), work.resolve("web")));
    repos.refresh(() -> false, t -> {});
    eq(repos.relative(work.resolve("web/OrderList.vue")), "web/OrderList.vue");
    eq(repos.family(work.resolve("api/OrderService.java"), 9), List.of("api/OrderMapper.xml", "web/OrderList.vue", "web/order/orderApi.js"));
    eq(repos.family(work.resolve("web/order/index.vue"), 2), List.of("web/OrderList.vue", "web/order/orderApi.js"));
    AiSource repeated = new AiSource(List.of(same));
    repeated.refresh(() -> false, t -> {});
    eq(repeated.named("index 봐줘"), List.of());
    eq(repeated.named("Dup 봐줘").size(), 3);
    eq(repeated.named("Dup.xml 봐줘"), List.of(same.resolve("p0/Dup.xml")));
    eq(repeated.named("at Trace0 at Trace1 at Trace2 at Trace3 at Trace4").size(), 5);
    eq(repeated.named("Trace0 Trace1 Trace2 Trace3 Trace4 Trace5 고쳐줘").size(), 6);
    parts();
    // # 파일 붙이기: 이름 앞부분이 맞는 것 먼저, 낱말은 모두 들어 있어야 한다. 색인 밖 경로는 읽지 않는다.
    eq(index.names("sup", 10), List.of("back/src/SupPartLinkMapper.xml", "back/src/SupplierSourcingReqTrxService.java"));
    eq(index.names("src legacy", 10), List.of("back/src/Legacy.properties"));
    eq(index.names("sup", 1).size(), 1);
    eq(index.file("back/src/Legacy.properties") != null, true);
    eq(index.file("../outside.txt"), null);
    // 글 한도: 넘치면 줄을 덜어 낸다.
    for (AiSource.Hit h : index.search("SupplierSourcingReqTrxService", 200)) eq(h.text().length() <= 200, true);
    java.nio.file.Files.delete(xml);
    java.nio.file.Files.writeString(legacy, "msg=거래처 목록 GradeCode", java.nio.charset.StandardCharsets.UTF_8);
    java.nio.file.Files.setLastModifiedTime(legacy, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis() + 5_000));
    st = index.refresh(() -> false, t -> {});
    eq(st.files(), 2);
    eq(st.read(), 1);
    eq(index.search("GradeCode", 100_000).get(0).path(), "back/src/Legacy.properties");
    for (AiSource.Hit h : index.search("SupPartLink", 100_000)) eq(h.path().endsWith(".xml"), false);
    eq(AiSource.format(List.of(new AiSource.Hit("a/B.java", 3, 4, "x\ny\n"))), "[찾은 소스: a/B.java (줄 3~4)]\nx\ny\n\n");

    // 규칙 파일: 틀 그대로면 보내지 않고, 적은 줄만 보낸다(공통 · 프로젝트).
    eq(AiRules.useful(AiRules.TEMPLATE, AiRules.LIMIT), "");
    eq(AiRules.useful("# 제목\n- 표는 CommonGrid\n-\n\n  - 날짜는 UTC  \n", AiRules.LIMIT), "- 표는 CommonGrid\n- 날짜는 UTC\n");
    String oldHome = System.getProperty("user.home");
    java.nio.file.Path fakeHome = java.nio.file.Files.createTempDirectory("ai-home");
    System.setProperty("user.home", fakeHome.toString());
    try {
      eq(AiRules.load(src).text(), "");
      java.nio.file.Path common = AiRules.ensure(AiRules.common());
      eq(java.nio.file.Files.readString(common), AiRules.TEMPLATE);
      eq(AiRules.load(src).text(), "");
      java.nio.file.Files.writeString(common, AiRules.TEMPLATE + "- 공통 규칙 줄\n");
      java.nio.file.Files.createDirectories(AiRules.project(src).getParent());
      java.nio.file.Files.writeString(AiRules.project(src), "- 프로젝트 규칙 줄\n");
      eq(AiRules.load(src).text(), "[회사 공통 규칙]\n- 공통 규칙 줄\n\n[이 프로젝트 규칙]\n- 프로젝트 규칙 줄\n");
      eq(AiRules.load(null).text(), "[회사 공통 규칙]\n- 공통 규칙 줄\n");
      eq(AiRules.load(src).notices(), List.of());

      // 다른 파일로 정하기: 그 자리에서 읽고, 없어지거나 길면 알리고, 되돌리면 기본 자리.
      java.nio.file.Path mine = fakeHome.resolve("팀 규칙").resolve("a=b #1.md");
      java.nio.file.Files.createDirectories(mine.getParent());
      java.nio.file.Files.writeString(mine, "- 고른 규칙 줄\n");
      AiRules.chooseCommon(mine);
      eq(AiRules.common(), mine);
      eq(AiRules.isChosen(mine), true);
      eq(AiRules.load(null).text(), "[회사 공통 규칙]\n- 고른 규칙 줄\n");
      AiRules.chooseProject(src, mine);
      eq(AiRules.load(src).text(), "[회사 공통 규칙]\n- 고른 규칙 줄\n");
      eq(AiRules.project(fakeHome), fakeHome.resolve(".moa-ai").resolve("규칙.md"));
      java.nio.file.Files.writeString(mine, "- 열 글자 줄이다\n".repeat(10_000));
      eq(AiRules.load(null).notices().size(), 1);
      eq(AiRules.load(null).text().length() <= AiRules.LIMIT + "[회사 공통 규칙]\n".length(), true);
      java.nio.file.Files.delete(mine);
      eq(AiRules.load(null), new AiRules.Loaded("", List.of("규칙 파일을 읽지 못해 빼고 묻습니다: " + mine)));
      boolean refused = false;
      try {
        AiRules.ensure(mine);
      }
      catch (java.io.IOException e) {
        refused = true;
      }
      eq(refused && !java.nio.file.Files.exists(mine), true);
      AiRules.chooseCommon(null);
      eq(AiRules.common(), common);
      eq(AiRules.project(src), mine);
      AiRules.chooseProject(src, null);
      eq(AiRules.load(src).text(), "[회사 공통 규칙]\n- 공통 규칙 줄\n\n[이 프로젝트 규칙]\n- 프로젝트 규칙 줄\n");
      eq(AiPrompt.withRules("지시", ""), "지시");
      eq(AiPrompt.withRules("지시", "R\n").endsWith("R\n"), true);
    }
    finally {
      System.setProperty("user.home", oldHome);
    }
    // 규칙 폴더(.moa-ai)는 색인하지 않는다.
    eq(index.refresh(() -> false, t -> {}).files(), 2);

    // 충돌 묶음: 앞뒤 줄을 붙이고, 겹치면 하나로, 한도를 넘으면 줄임.
    StringBuilder conflict = new StringBuilder();
    for (int k = 1; k <= 40; k++) {
      if (k == 10) conflict.append("<<<<<<< HEAD\n내 쪽\n=======\n받은 쪽\n>>>>>>> origin\n");
      if (k == 14) conflict.append("<<<<<<< HEAD\n둘\n=======\n둘받\n>>>>>>> origin\n");
      conflict.append("줄").append(k).append('\n');
    }
    String hunks = AiPrompt.conflicts(conflict.toString(), 2, 100_000);
    eq(hunks.startsWith("(줄 8~"), true);
    eq(hunks.indexOf("(줄 ", 1), -1);
    eq(hunks.contains("내 쪽") && hunks.contains("둘받"), true);
    eq(AiPrompt.conflicts("a\nb\n", 2, 100), "");
    eq(AiPrompt.conflicts(conflict.toString(), 2, 10).contains("줄임"), true);
    eq(AiPrompt.looksLikeError("java.lang.NullPointerException\n\tat a.B.c(B.java:3)"), true);
    eq(AiPrompt.looksLikeError("SELECT 1 FROM DUAL"), false);

    // AI 주석: 코드 블록 · 들여쓰기를 벗기고, 빠진 @author · @since 는 초안에서 되살린다. 설명 글이 없으면 null.
    String draft = "/**\n * 사용자 목록 조회\n *\n * @param id 아이디\n * @author 홍길동\n * @since 2026-12-18\n */";
    eq(AiPrompt.docComment(draft, "```java\n/**\n   * 사용자 목록을 읽는다.\n   *\n   * @param id 사용자 아이디\n   */\n```"),
       "/**\n * 사용자 목록을 읽는다.\n *\n * @param id 사용자 아이디\n * @author 홍길동\n * @since 2026-12-18\n */");
    eq(AiPrompt.docComment("/**\n * x\n */", "답: /** 한 줄 */"), "/**\n * 한 줄\n */");
    eq(AiPrompt.docComment(draft, "/**\n * 읽는다.\n * @author 누구\n */"), "/**\n * 읽는다.\n * @author 홍길동\n * @since 2026-12-18\n */");
    eq(AiPrompt.docComment("/**\n * x\n */", "/**\n * @param id x\n */"), null);
    eq(AiPrompt.docComment("/**\n * x\n */", "주석이 없어요"), null);
    eq(AiPrompt.docComment("/**\n * x\n */", "/**/"), null);
    // Swagger 칸 채우기: JSON 배열을 칸 수만큼, 아니면 null.
    eq(AiPrompt.stringArray("답은 다음과 같습니다.\n[\"목록 조회\", \" 설명 \", 3]", 3), List.of("목록 조회", "설명", ""));
    eq(AiPrompt.stringArray("[\"a\"]", 2), null);
    eq(AiPrompt.stringArray("배열 없음", 1), null);
    eq(AiPrompt.stringArray("[\"a\", ]", 1), null);

    // 보안 프로그램 · DLL 때문에 엔진이 뜨지도 못한 종료 번호만 「막힘」(AI 메뉴 숨김), 보통 실패 번호는 아님.
    for (int code : new int[]{0xC0000135, 0xC0000428, 0xC0000142, 0xC000007B}) eq(AiEngine.blockedExit(code), true);
    for (int code : new int[]{0, 1, 2, -1, 0x80000003, 0xE0000001}) eq(AiEngine.blockedExit(code), false);
    System.out.println("AiCheck 통과");
  }
}
