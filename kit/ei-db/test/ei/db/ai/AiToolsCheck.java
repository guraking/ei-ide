package ei.db.ai;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** AiTools 점검: 검색 · 파일 이름 · 읽기와, 찬 대화 비우기. */
public final class AiToolsCheck {
  private static final Map<String, Path> FILES = new HashMap<>();
  private static Path root;

  public static void main(String[] args) throws Exception {
    root = Files.createTempDirectory("aitools");
    put("api/src/main/OrderService.java", "class OrderService {\r\n  void save() {}\r\n  void find() {}\r\n}\r\n");
    put("api/src/main/OrderMapper.xml", "<mapper>\n<select id=\"find\">\nSELECT A\nFROM TB_ORDER\n</select>\n</mapper>");
    put("web/src/order/List.vue", "<template/>\n<script>\nconst a = 1\n</script>");
    put("web/src/user/List.vue", "<template/>\n" + "x".repeat(3_000) + "TB_ORDER" + "y".repeat(3_000));
    StringBuilder many = new StringBuilder();
    for (int k = 1; k <= 1_500; k++) many.append("row ").append(k).append('\n');
    put("web/many.js", many.toString());
    AiTools t = new AiTools(FILES, Map.of(), name -> name.equals("TB_ORDER") ? "TB_ORDER: ORDER_ID" : "", 0, () -> false);

    String found = t.run(call("search", "{\"pattern\":\"TB_ORDER\"}"));
    has(found, "2개 파일, 2건", "── api/src/main/OrderMapper.xml\n  [find 2~5줄]\n3- SELECT A\n4: FROM TB_ORDER\n5- </select>", "줄임)", "TB_ORDER");
    has(t.run(call("search", "{\"pattern\":\"void \\\\w+\\\\(\",\"path\":\"**/*.java\"}")), "1개 파일, 2건", "  [save 2~2줄]\n1- class OrderService {\n2:   void save() {}\n  [find 3~3줄]\n3:   void find() {}\n");
    has(t.run(call("search", "{\"pattern\":\"<select[\\\\s\\\\S]*?FROM\"}")), "1건", "2: <select");
    has(t.run(call("search", "{\"pattern\":\"row\"}")), "1500건 가운데 100건만", "web/many.js 1400건", "100: row 100\n");
    has(t.run(call("search", "{\"pattern\":\"없는말\"}")), "찾은 것이 없다. 파일 5개를");
    has(t.run(call("search", "{\"pattern\":\"(없는말|또없는말\"}")), "정규식이 틀려", "소스에 없다는 뜻이 아니다");
    // 그대로는 없으면 대소문자 · 정규식 글자 · 이름 모양을 차례로 풀어 찾고, 무엇을 풀었는지 알린다.
    has(t.run(call("search", "{\"pattern\":\"tb_order\"}")), "적은 그대로는 0건이라 대소문자를 가리지 않고 찾았다. ", "2개 파일, 2건");
    has(t.run(call("grep", "{\"pattern\":\"tbOrder\"}")), "이름의 모양", "4: FROM TB_ORDER");
    has(t.run(call("search", "{\"pattern\":\"save() \\\\{\"}")), "글자 그대로 찾았다", "1개 파일, 1건");
    has(t.run(call("search", "{\"pattern\":\"void  find(\"}")), "정규식이 틀려", "글자 그대로 찾았다", "1개 파일, 1건");
    AiTools named = new AiTools(FILES, Map.of(), null, 0, () -> false);
    has(named.run(new AiChat.Call("1", "Read_File", Map.of("path", "web/many.js", "offset", "20", "limit", 2), "")), "20\trow 20\n21\trow 21\n");
    has(named.run(new AiChat.Call("1", "read", Map.of("path", "web/many.js", "start_line", 20, "end_line", 21), "")), "20~21");
    eq(Json.parse(AiChat.escaped("{\"pattern\":\"void \\w+\\(\\\"a\\\\.b\"}")), Map.of("pattern", "void \\w+\\(\"a\\.b"));
    // 읽지 못한 파일이 있으면 맞은 것이 있든 없든 AI 에게도 알린다.
    Map<String, Path> broken = new HashMap<>(FILES);
    broken.put("api/src/main/Gone.xml", root.resolve("api/src/main/Gone.xml"));
    AiTools part = new AiTools(broken, Map.of(), null, 0, () -> false);
    has(part.run(call("search", "{\"pattern\":\"없는말\"}")), "찾아보았다.\n읽지 못한 파일 1개", "없다고 할 수 없다: api/src/main/Gone.xml");
    has(part.run(call("search", "{\"pattern\":\"void save\"}")), "1개 파일, 1건\n읽지 못한 파일 1개", "Gone.xml\n── api/src/main/OrderService.java\n");
    String web = part.run(call("search", "{\"pattern\":\"없는말\",\"path\":\"web\"}"));
    has(web, "찾은 것이 없다. web 에 맞는 파일 3개를");
    eq(web.contains("읽지 못한"), false);
    List<String> rest = new ArrayList<>();
    for (int k = 0; k < 45; k++) rest.add((k < 30 ? "a/x/F" : k < 44 ? "b/F" : "F") + k + ".xml 1건");
    eq(AiTools.less(rest.subList(0, 2)), "a/x/F0.xml 1건, a/x/F1.xml 1건");
    has(AiTools.less(rest), "a/x/F19.xml 1건. 그 밖에 폴더마다: ./ 1개, a/x/ 10개, b/ 14개");
    rest.clear();
    for (int k = 0; k < 50; k++) rest.add("p" + k + "/F.xml 1건");
    has(AiTools.less(rest), "p39/ 1개", ", 다른 폴더에 10개");
    Map<String, Path> names = new HashMap<>();
    for (int k = 0; k < 130; k++) names.put((k < 90 ? "a/" : "b/") + String.format("F%03d.xml", k), root.resolve("none"));
    has(new AiTools(names, Map.of(), null, 0, () -> false).run(call("glob", "{\"pattern\":\"*.xml\"}")), "130개 가운데 처음 100개만", "덜 보인 것은 폴더마다: ", "b/ 30개\n");
    has(t.run(call("search", "{\"pattern\":\"a\",\"path\":\"없는/*.x\"}")), "맞는 파일이 없다");
    has(t.run(call("search", "{\"pattern\":\"(\",\"path\":\"*.xml\"}")), "소스에 없다는 뜻이 아니다");
    eq(t.label(), "");

    has(t.run(call("glob", "{\"pattern\":\"**/*.vue\"}")), "2개\nweb/src/order/List.vue\nweb/src/user/List.vue");
    has(t.run(call("glob", "{\"pattern\":\"*Service.java\"}")), "1개\napi/src/main/OrderService.java");
    has(t.run(call("glob", "{\"pattern\":\"ordermapper\"}")), "OrderMapper.xml");
    has(t.run(call("glob", "{\"pattern\":\"src/**/*.{xml,vue}\"}")), "3개");

    has(t.run(call("read", "{\"path\":\"api/src/main/OrderService.java\"}")), "전체 5줄 가운데 1~5", "2\t  void save() {}\n");
    has(t.run(call("read", "{\"path\":\"OrderService.java\",\"start\":2,\"lines\":1}")), "2~2", "뒤에 3줄이 더 있다", "start=3");
    has(t.run(call("read", "{\"path\":\"OrderService.java\",\"start\":\"3\",\"lines\":\"1\"}")), "3~3");
    has(t.run(call("read", "{\"path\":\"List.vue\"}")), "그런 파일이 없다", "web/src/order/List.vue\nweb/src/user/List.vue");
    has(t.run(call("read", "{\"path\":\"web/many.js\"}")), "1~1000", "start=1001");
    has(t.run(call("read", "{\"path\":\"web/many.js\",\"start\":5000}")), "1501줄이다");
    has(t.run(call("read", "{\"path\":\"" + root.toString().replace("\\", "\\\\") + "/web/many.js\",\"start\":1500}")), "1500\trow 1500");
    has(t.run(call("read", "{\"path\":\"없다.java\"}")), "glob 으로");
    eq(t.read(), List.of(FILES.get("api/src/main/OrderService.java"), FILES.get("web/many.js")));

    // 앞에서 읽은 뒤 바뀐 파일은 다음 질문에서 알린다.
    AiTools next = new AiTools(FILES, Map.of(), null, 0, () -> false);
    eq(next.changed(t.seen()), "");
    next = new AiTools(FILES, Map.of(FILES.get("web/many.js"), "고친 글"), null, 0, () -> false);
    has(next.changed(t.seen()), "바뀐 파일", "web/many.js");
    eq(next.changed(t.seen()).contains("OrderService"), false);

    has(t.run(call("table", "{\"name\":\"TB_ORDER\"}")), "ORDER_ID");
    has(t.run(call("table", "{\"name\":\"TB_X\"}")), "찾지 못했다");
    has(t.run(call("delete", "{\"path\":\"a\"}")), "없는 도구");
    has(t.run(call("read", "{}")), "path 를 적는다");
    has(t.run(new AiChat.Call("x", "read", null, "{}")), "JSON 이 아니다");
    eq(((List<?>)Json.parse(t.json())).size(), 4);
    AiTools plain = new AiTools(FILES, Map.of(), null, 0, () -> false);
    eq(((List<?>)Json.parse(plain.json())).size(), 3);
    has(plain.run(call("table", "{\"name\":\"TB_ORDER\"}")), "없는 도구");

    // 저장하지 않은 에디터의 글이 먼저다.
    AiTools edited = new AiTools(FILES, Map.of(FILES.get("web/src/order/List.vue"), "const b = 2"), null, 0, () -> false);
    has(edited.run(call("read", "{\"path\":\"web/src/order/List.vue\"}")), "const b = 2");
    // 작은 모델에는 한 번에 덜 보내고 이어 읽을 줄을 알린다.
    has(new AiTools(FILES, Map.of(), null, 8_000, () -> false).run(call("read", "{\"path\":\"web/many.js\"}")), "이어 읽으려면 start=");
    // 끝나지 않는 정규식은 시간을 보고 멈춘다.
    eq(AiTools.match("a/b/C.java", "b/C.java"), true);
    eq(AiTools.match("a/b/C.java", "b"), true);
    eq(AiTools.match("a/b/C.java", "a/*.java"), false);
    eq(AiTools.match("a/b/C.java", "**/b/*.java"), true);

    typed();
    room();
    System.out.println("AiToolsCheck 통과");
  }

  /** 글로 찍힌 도구 호출만 빼고, 보기로 적은 것과 소스는 남긴다. */
  private static void typed() {
    for (String t : List.of("<function=search>\n<parameter=pattern>\nsave\n</parameter>\n</function>",
                            "<tool_call>\n<function=read>\n<parameter=path>a</parameter>\n</function>\n</tool_call>",
                            "<tool_call>\n<function=read>\n<parameter=path>\na/B.java",
                            "<tool_call>\n{\"name\": \"glob\", \"arguments\": {\"pattern\": \"*.xml\"}}\n</tool_call>",
                            "{\"name\":\"table\",\"arguments\":{\"name\":\"TB_ORDER\"}}",
                            "<atem:function_calls>\n<atem:invoke name=\"search\">\n<atem:parameter name=\"pattern\">a</atem:parameter>\n</atem:invoke>\n</atem:function_calls>")) {
      eq(AiTools.untyped(t), "");
      eq(AiTools.untyped("저장하는 곳을 찾겠습니다. " + t), "저장하는 곳을 찾겠습니다.");
      String shown = "이렇게 적습니다.\n```\n" + t + "\n```\n끝";
      eq(AiTools.untyped(shown), shown);
    }
    eq(AiTools.untyped("앞\n<function=search></function>\n<function=read></function>\n뒤"), "앞\n\n뒤");
    for (String t : List.of("", "`<function=search>` 는 호출이다.", "<function=save>", "{\"name\":\"read\",\"type\":\"Y\"}", "<select id=\"read\">\nSELECT 1\n</select>", "const search = function() {}")) eq(AiTools.untyped(t), t);
  }

  /** 오래된 도구 결과부터 비우고, 새것과 대화 글은 남긴다. */
  private static void room() {
    AiChat.Call one = call("read", "{\"path\":\"a\"}");
    AiChat.Call two = call("read", "{\"path\":\"b\"}");
    List<AiChat.Message> msgs = new ArrayList<>(List.of(AiChat.Message.user("앞 질문"), AiChat.Message.answer(new AiChat.Answer("", "앞 생각", List.of(one))), AiChat.Message.result(one, "가".repeat(100_000)),
                                                       AiChat.Message.answer(new AiChat.Answer("앞 답", "생각", List.of())), AiChat.Message.user("새 질문"), AiChat.Message.answer(new AiChat.Answer("", "새 생각", List.of(two))), AiChat.Message.result(two, "나".repeat(100_000))));
    double used = AiTools.tokens(msgs);
    eq(used > 80_000, true);
    List<AiChat.Message> same = new ArrayList<>(msgs);
    eq(AiTools.forget(same, 1, used, 0), used);
    eq(AiTools.forget(same, 1, used, 200_000), used);
    eq(same, msgs);
    double left = AiTools.forget(msgs, 1, used, 80_000);
    eq(left < 65_000, true);
    eq(msgs.get(2).content(), AiTools.GONE);
    eq(msgs.get(6).content().length(), 100_000);
    eq(msgs.get(3).content(), "앞 답");
    eq(msgs.get(5).thought(), "새 생각");
    eq(AiTools.given(msgs, one, "가"), false);
    eq(AiTools.given(msgs, two, msgs.get(6).content()), true);
    eq(AiTools.given(msgs, two, "그 사이 바뀐 글"), false);
    eq(AiCuts.drain().stream().anyMatch(l -> l.contains("자리 비우기")), true);
  }

  private static AiChat.Call call(String name, String json) { return new AiChat.Call("c", name, (Map<?, ?>)Json.parse(json), json); }

  private static void put(String path, String text) throws Exception {
    Path p = root.resolve(path);
    Files.createDirectories(p.getParent());
    Files.writeString(p, text, StandardCharsets.UTF_8);
    FILES.put(path, p);
  }

  private static void has(String text, String... parts) {
    for (String p : parts) if (!text.contains(p)) throw new AssertionError(p + " 없음\n" + (text.length() > 2_000 ? text.substring(0, 2_000) : text));
  }

  private static void eq(Object now, Object want) {
    if (!now.equals(want)) throw new AssertionError(now + " ≠ " + want);
  }
}
