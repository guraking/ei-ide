package ei.db.ai;

import ei.db.front.AiEdits;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 점검: 질문이 말한 파일을 고르고, 자리가 모자라도 빠뜨리지 않고, 답이 빠뜨린 것을 찾는 것(main 으로 돌린다). */
public final class AiMentionCheck {
  private static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }

  private static void eq(Object a, Object b, String what) { check(a.equals(b), what + "\n  나옴 " + a + "\n  기대 " + b); }

  private static Path root;
  private static AiSource index;

  private static void put(String path, String text) throws IOException {
    Path p = root.resolve(path);
    Files.createDirectories(p.getParent());
    Files.writeString(p, text);
  }

  private static List<String> named(String question, String open) {
    List<String> out = new ArrayList<>();
    for (Path p : index.asked(question, open == null ? null : root.resolve(open)).files().keySet()) out.add(root.relativize(p).toString().replace('\\', '/'));
    return out;
  }

  public static void main(String[] args) throws IOException {
    root = Files.createTempDirectory("ai-mention");
    for (int k = 0; k < 9; k++) put("api/src/Work" + k + "Service.java", "class Work" + k + "Service {\n  public void saveWork" + k + "() { }\n}\n");
    for (String f : List.of("orderNew", "orderDetail/request-tab", "claimNew", "claimDetail")) put("web/src/" + f + "/ItemList.vue", "<template><div/></template>\n<script setup>\nconst removeRows = () => {\n  api.remove();\n};\n</script>\n");
    put("web/src/orderNew/useOrderNew.js", "export const loadCustomerRows = async (rows) => {\n  if (!rows.length) return undefined;\n  return api.post(rows);\n};\n");
    put("web/src/part-list.vue", "<template/>");
    put("api/src/order/OrderMapper.xml", "<mapper>\n<select id=\"selectOrderList\">\nSELECT * FROM TB_ORDER A WHERE A.WC_CODE = #{wcCode}\n</select>\n</mapper>\n");
    put("api/src/part4m/ChangeMapper.xml", "<mapper>\n<sql id=\"searchParam\">\nAND INSTR(A.WC_CODE, #{wc}) <![CDATA[>]]> 0\n</sql>\n<select id=\"selectChange\">\nSELECT 1 FROM TB_CHANGE\n</select>\n</mapper>\n");
    put("api/src/claim/ClaimMapper.xml", "<mapper>\n<select id=\"selectClaim\">\nSELECT INSTR(B.NAME, 'x') FROM TB_CLAIM B WHERE B.WC_CODE = 1\n</select>\n</mapper>\n");
    index = new AiSource(List.of(root.resolve("api"), root.resolve("web")));
    index.refresh(() -> false, t -> {});

    // 몇 개를 적어도 적은 차례대로 모두.
    StringBuilder q = new StringBuilder("아래만 고쳐줘\n\n");
    List<String> want = new ArrayList<>();
    for (int k = 8; k >= 0; k--) {
      q.append(9 - k).append(". 저장\n- Work").append(k).append("Service.java 에 로그 추가\n\n");
      want.add("api/src/Work" + k + "Service.java");
    }
    eq(named(q.toString(), null), want, "아홉 파일");
    eq(named(q.toString().replace(".java", ""), null), want, "확장자 없이 아홉 파일");

    // 같은 이름은 폴더로 고른다: 앞에, 뒤에, 가까운 파일로, 보고 있는 파일로. 못 고르면 알린다.
    eq(named("claimNew/ItemList.vue 삭제가 안돼", null), List.of("web/src/claimNew/ItemList.vue"), "앞에 적은 폴더");
    eq(named("web\\src\\orderNew\\ItemList.vue 삭제가 안돼", null), List.of("web/src/orderNew/ItemList.vue"), "윈도우 경로");
    eq(named("대상 삭제 (ItemList.vue 2개)\n- orderNew, orderDetail/request-tab\n- 실패하면 알림", null), List.of("web/src/orderDetail/request-tab/ItemList.vue", "web/src/orderNew/ItemList.vue"), "뒤에 적은 폴더 둘");
    eq(named("useOrderNew.js 와 ItemList.vue 고쳐줘", null), List.of("web/src/orderNew/useOrderNew.js", "web/src/orderNew/ItemList.vue"), "같이 적은 파일 옆의 것");
    eq(named("ItemList.vue 고쳐줘", "web/src/claimNew/ItemList.vue"), List.of("web/src/claimNew/ItemList.vue"), "보고 있는 것");
    AiSource.Asked many = index.asked("ItemList.vue 고쳐줘", null);
    check(many.files().isEmpty() && many.unclear().get("ItemList.vue").size() == 4, "고르지 못한 것은 경로를 알린다: " + many);

    // 메서드 · 쿼리 이름만, vue 파일 이름의 -, 스택 트레이스.
    AiSource.Asked method = index.asked("saveWork3 저장이 두 번 돼", null);
    eq(method.files(), Map.of(root.resolve("api/src/Work3Service.java"), Set.of("savework3")), "메서드 이름만");
    eq(named("selectOrderList 느려", null), List.of("api/src/order/OrderMapper.xml"), "쿼리 id 만");
    eq(named("part-list 화면 깨져", null), List.of("web/src/part-list.vue"), "- 로 이은 이름");
    eq(named("저장하면 에러\n\tat com.x.Work1Service.saveWork1(Work1Service.java:3)\n\tat org.spring.Foo.a(Foo.java:1)", null), List.of("api/src/Work1Service.java"), "스택 트레이스");
    check(!index.asked("저장이 안돼", null).certain(), "이름이 없는 질문");

    // 「…처럼」 의 본보기.
    Set<Path> own = Set.of(root.resolve("api/src/order/OrderMapper.xml"));
    eq(index.likes("OrderMapper.xml 의 WC_CODE 검색을 4M 목록처럼 INSTR 로 변경", own), Map.of(root.resolve("api/src/part4m/ChangeMapper.xml"), Set.of("searchparam")), "4M 목록처럼");
    eq(index.likes("OrderMapper.xml 의 WC_CODE 검색을 ChangeMapper.xml처럼 INSTR 로 변경", own), Map.of(), "파일 이름으로 말한 것은 이름으로 고른다");
    eq(index.likes("OrderMapper.xml 를 4M 목록과 같은 방식으로 WC_CODE 검색", own).keySet(), Set.of(root.resolve("api/src/part4m/ChangeMapper.xml")), "파일 이름 바로 뒤에 말한 본보기");
    eq(index.likes("OrderMapper.xml 은 지금처럼 두고 WC_CODE 만 봐줘", own), Map.of(), "지금처럼은 본보기가 아니다");

    fit();
    gaps();
    items();
    replaced();
    wrapped();
    System.out.println("AiMentionCheck ok");
  }

  /** 다 안 들어가도 이름을 부른 파일은 모두, 물은 메서드 · 줄은 꼭. */
  private static void fit() {
    StringBuilder vue = new StringBuilder("<script setup>\n");
    for (int k = 0; k < 900; k++) vue.append(k == 700 ? "  red: (p) => p.data.rate > 31 && p.data.rate <= 50,\n" : "const unrelatedValue" + k + " = " + k % 7 + ";\n");
    StringBuilder java = new StringBuilder("class A {\n");
    for (int k = 0; k < 200; k++) java.append("  void method").append(k).append("() {\n    call").append(k).append("();\n  }\n\n");
    java.append("}\n");
    List<AiParts.Part> parts = new ArrayList<>();
    parts.add(new AiParts.Part("[화면]", "Rate.vue", Path.of("/w/Rate.vue"), vue.toString(), Set.of(), AiParts.Rank.ASKED));
    parts.add(new AiParts.Part("[서비스]", "AService.java", Path.of("/w/AService.java"), java.toString(), Set.of("method150"), AiParts.Rank.ASKED));
    parts.add(new AiParts.Part("[작은 것]", "Small.java", Path.of("/w/Small.java"), "class Small {}\n", Set.of(), AiParts.Rank.ASKED));
    String q = "1. Rate.vue 비율 색\n- 31%에 색이 안 나옴. > 31 을 > 30 으로\n\n2. AService.java 의 method150 에 로그\n\n3. Small.java 주석";
    AiParts.Fitted f = AiParts.fit(parts, AiSource.names(q), q, 6_000);
    eq(f.sent().size(), 3, "빠진 파일이 없다");
    check(f.text().contains("p.data.rate > 31") && f.text().contains("void method150()") && f.text().contains("class Small {}"), "물은 줄 · 메서드가 있다\n" + f.text());
    check(f.text().length() < 6_300, "자리를 넘지 않는다: " + f.text().length());
    check(f.whole().contains(Path.of("/w/Small.java")) && f.cut().size() == 2, "작은 파일은 통째로: " + f.cut());
    eq(AiParts.fit(parts, AiSource.names(q), q, 200_000).whole().size(), 3, "자리가 넉넉하면 모두 통째로");
    eq(AiParts.fit(parts, Set.of(), "", 0).sent().size(), 3, "자리가 없어도 멈추지 않는다");
  }

  private static void gaps() {
    String seen = "[물어본 파일]\n1\tconst onDeleteRow = () => {\n2\t  removeRows();\n3\t};\n4\tconst removeRows = () => {};\n";
    String edit = "`ItemList.vue` 의 `onDeleteRow`:\n<<<<<<< SEARCH\n  removeRows();\n=======\n  removeRows();\n  const found = await customer.value.loadCustomerRows([]);\n  // checkNothing();\n  if (!found) showWarn();\n>>>>>>> REPLACE\n";
    List<AiGaps.Call> calls = AiGaps.called(edit, seen, false);
    eq(calls, List.of(new AiGaps.Call("value", "loadCustomerRows"), new AiGaps.Call("", "showWarn")), "바꾼 줄이 부르는 것");
    eq(List.copyOf(index.definitions(calls).keySet()), List.of("loadCustomerRows"), "프로젝트에 있는 것만");
    eq(AiGaps.called(edit, seen + "5\texport const loadCustomerRows = async (rows) => {\n6\t};\n7\tfunction showWarn() {}\n", false), List.of(), "받은 소스에 있으면 다시 보지 않는다");
    eq(AiGaps.called("설명: `loadCustomerRows()` 가 원인이다.", seen, false), List.of(), "코드가 아닌 글은 보지 않는다");
    eq(index.definitions(AiGaps.called("- `onDeleteRow`: loadCustomerRows 가 실패하면 지우지 않는다", seen, true)).keySet(), Set.of("loadCustomerRows"), "계획에 적은 이름");
    check(AiGaps.same("모두 확인했습니다. 그대로 맞다.") && !AiGaps.same("그대로 맞지 않아 고친다\n```js\na\n```"), "그대로 맞다");
  }

  private static void items() {
    String q = "3가지 고쳐줘\n\n1. 삭제\n- WorkService.java\n\n2. 조회 2곳\n- AMapper.xml getA\n- BMapper.xml getB\n\n3. 안내 글을 쉽게\n\nSQL 은 콤마 조인으로.";
    eq(AiItems.of(q).size(), 3, "항목 수");
    eq(AiItems.missing(q, "### 1\n`WorkService.java`\n### 2\n`AMapper.xml` `BMapper.xml`\n### 3\n글"), List.of(), "다 있다");
    eq(AiItems.lines(AiItems.missing(q, "### 1. 삭제\n`WorkService.java`\n### 2. 조회\n`AMapper.xml`")), List.of("2번 「조회 2곳」: BMapper.xml", "3번 「안내 글을 쉽게」"), "빠진 파일과 항목");
    eq(AiItems.missing(q, "### 1\n`WorkService.java`\n### 3\n글\n\n2번: 고칠 것 없음. 이미 맞다."), List.of(), "고칠 것 없다고 답했다");
    eq(AiItems.missing("이 쿼리 고쳐줘", "a"), List.of(), "번호가 없는 질문");
    eq(AiItems.of("버전 1.8 에서\n2.7 로 올려줘"), List.of(), "버전 숫자는 항목이 아니다");
    eq(AiItems.of("1) A\n2) B").size(), 2, "괄호 번호");
    eq(AiItems.of("① A\n② B").size(), 2, "동그라미 번호");
  }

  /** 함수들을 통째로 감싼 useOrder 에서 물은 함수만. */
  private static void wrapped() {
    StringBuilder b = new StringBuilder("import { ref } from 'vue';\n\nexport const useOrder = () => {\n  const rows = ref([]);\n");
    for (int k = 0; k < 40; k++) b.append("\n  const other").append(k).append(" = (a) => {\n    rows.value.push(a + ").append(k).append(");\n  };\n");
    b.append("\n  // 이름을 채운다\n  const fillNames = async (list) => {\n    if (!list.length) return;\n    return trimAll(list);\n  };\n\n  function trimAll(list) {\n    return list.filter((x) => { return x; });\n  }\n\n  return { fillNames };\n};\n");
    String text = b.toString();
    String some = AiMethods.pick(text, Set.of("fillnames"), 1_500);
    check(some != null && some.contains("if (!list.length) return;") && some.contains("function trimAll") && !some.contains("other7 ") && some.contains("줄임"), "감싼 안의 함수\n" + some);
    check(AiMethods.pick(text, Set.of("useorder"), text.length()).contains("other39"), "감싼 것을 물으면 다 보낸다");
    check(AiMethods.pick(text, Set.of("useorder"), 1_500) == null, "감싼 것이 자리보다 크면 고르지 않는다");
    check(AiLines.map(text.replace("  return { fillNames }", "  // " + "-".repeat(6_000) + "\n  return { fillNames }"), "useOrder.js", 4_000).contains("fillNames "), "줄 목록에 안의 함수");
    eq(AiMethods.split("class A {\n  void save() { run(() -> { a(); }); }\n}\n", Set.of(), 1_000).size(), 1, "작은 메서드는 나누지 않는다");
  }

  private static void replaced() {
    String a = "### 1\n`A.java` 의 `save`:\n<<<<<<< SEARCH\n  a();\n=======\n  b();\n>>>>>>> REPLACE\n";
    String b = "### 2\n`B.vue` 의 `remove`:\n<<<<<<< SEARCH\n  c();\n=======\n  d([]);\n>>>>>>> REPLACE\n";
    String fixed = "`B.vue` 빈 목록이면 undefined 라 틀렸다:\n<<<<<<< SEARCH\n  c();\n  e();\n=======\n  if (rows.length) d(rows);\n  e();\n>>>>>>> REPLACE\n";
    String out = AiEdits.replaced(a + b, fixed);
    check(out.contains("  b();") && !out.contains("d([])") && out.contains("d(rows)"), "틀린 파일만 바뀐다\n" + out);
    eq(AiEdits.blocks(out).size(), 2, "묶음 수");
    check(AiEdits.replaced(a, "덧붙일 말").startsWith(a) && AiEdits.replaced(a, "덧붙일 말").contains("덧붙일 말"), "글뿐이면 잇는다");
  }
}
