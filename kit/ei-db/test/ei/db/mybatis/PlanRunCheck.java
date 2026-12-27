package ei.db.mybatis;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileSystem;
import ei.db.front.FrontFlow;

import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 계획의 결과를 단계에 적는 규칙, 같이 고친 파일이 주는 이름, 새 파일 자리 점검. */
public final class PlanRunCheck {
  private static final String VUE = "<template>\n  <td>{{ fnDate(day) }}</td>\n</template>\n<script>\nexport default {\n  data() {\n    return { day: '' }\n  }\n}\n</script>\n";
  private static final String USES = VUE.replace("</td>", " {{ fnMoney(1) }}</td>");
  private static final String MIXIN = "export default {\n  methods: {\n    fnDate(v) {\n      return v\n    }\n  }\n}\n";
  private static final String MAIN = "import Vue from 'vue'\nimport common from './common'\nVue.mixin(common)\n";
  private static final String API = "export function getOrders() {\n  return 1\n}\n";

  public static void main(String[] args) {
    supplied();
    counts();
    causes();
    told();
    places();
    queries();
    methods();
    System.out.println("PlanRunCheck 통과");
  }

  /** 같은 답이나 계획에서 전역 mixin · prototype 에 더한 이름은 주는 것이고, 같이 고친 파일이 쓰기만 하는 이름은 아니다. */
  private static void supplied() {
    Map<String, String> disk = Map.of("/p/src/main.js", MAIN, "/p/src/common.js", MIXIN, "/p/src/A.vue", VUE, "/p/src/B.vue", VUE, "/p/src/api.js", API);
    List<String> lost = AnswerLoss.of("A.vue", VUE, USES);
    eq(lost.size(), 1);
    eq(left(disk, Map.of(), "/p/src/A.vue", lost), lost);
    for (String path : List.of("/p/src/A.vue", "")) {
      eq(left(disk, Map.of("/p/src/A.vue", USES, "/p/src/common.js", MIXIN.replace("    fnDate(v) {", "    fnMoney(v) {\n      return v\n    },\n    fnDate(v) {")), path, lost), List.of());
      eq(left(disk, Map.of("/p/src/A.vue", USES, "/p/src/main.js", MAIN + "Vue.prototype.fnMoney = v => v\n"), path, lost), List.of());
      eq(left(disk, Map.of("/p/src/A.vue", USES, "/p/src/B.vue", USES, "/p/src/X.java", "class X { void fnMoney(int v) {} }"), path, lost), lost);
    }
    String calls = API.replace("  return 1", "  saveLog(1)\n  return 1");
    List<String> undeclared = AnswerLoss.of("api.js", API, calls);
    eq(undeclared.size(), 1);
    eq(left(disk, Map.of("/p/src/api.js", calls, "/p/src/main.js", MAIN + "saveLog(2)\n"), "", undeclared), undeclared);
  }

  private static List<String> left(Map<String, String> disk, Map<String, String> changed, String path, List<String> lines) { return AnswerLinks.unsupplied(new Disk(disk), changed, path, lines); }

  private static final String MAPPER = """
      <mapper namespace="a.ItemMapper">
        <select id="selectItemList" resultType="ItemDto">
          SELECT A.ITEM_NO
            FROM TB_ITEM A
           WHERE A.USE_YN = 'Y'
        </select>

        <select id="selectItemCount" resultType="int">
          SELECT COUNT(*)
            FROM TB_ITEM A
           WHERE A.USE_YN = 'Y'
        </select>
      </mapper>
      """;
  private static final String AND = block("     WHERE A.USE_YN = 'Y'", "     WHERE A.USE_YN = 'Y'\n       AND A.ITEM_DT = #{itemDt}");

  private static String block(String search, String to) { return "<<<<<<< SEARCH\n" + search + "\n=======\n" + to + "\n>>>>>>> REPLACE\n"; }

  /** 이름이 name 인 쿼리의 글. */
  private static String query(String text, String name) {
    int at = text.indexOf("id=\"" + name + "\"");
    return text.substring(at, text.indexOf("</select>", at));
  }

  /** 여러 쿼리에 있는 줄은 이름을 적은 쿼리에, 통째로 쓴 쿼리는 같은 id 의 자리에 넣는다. */
  private static void queries() {
    var both = PlanRun.applied("ItemMapper.xml", MAPPER, true, "`selectItemList`:\n" + AND + "`selectItemCount`:\n" + AND + "`selectItemCount`:\n" + AND, "");
    eq(both.applied() + "" + both.failed(), "2[]");
    for (String id : List.of("selectItemList", "selectItemCount")) eq(query(both.text(), id).split("ITEM_DT", -1).length, 2);
    var one = PlanRun.applied("ItemMapper.xml", MAPPER, false, AND + AND, "날짜 조건\n- selectItemCount: 날짜 조건 추가");
    eq(one.applied() + "" + one.failed() + query(one.text(), "selectItemList").contains("ITEM_DT") + query(one.text(), "selectItemCount").contains("ITEM_DT"), "1[]falsetrue");
    // 어느 쿼리인지 모르면 넣지 않는다.
    eq(PlanRun.applied("ItemMapper.xml", MAPPER, true, AND, "- selectItemList: 날짜 조건\n- selectItemCount: 날짜 조건").failed().size(), 1);
    String cut = "<<<<<<< SEARCH\n     WHERE A.USE_YN = 'Y'\n=======\n";
    eq(PlanRun.applied("ItemMapper.xml", MAPPER, true, "`selectItemList`:\n" + AND + cut, "").failed().size(), 1);

    String count = "<select id=\"selectItemCount\" resultType=\"int\">\n  SELECT COUNT(1)\n    FROM TB_ITEM A\n</select>\n";
    var whole = PlanRun.applied("ItemMapper.xml", MAPPER, false, "```xml\n" + count + "```", "");
    eq(whole.applied() + "" + whole.failed() + query(whole.text(), "selectItemList").equals(query(MAPPER, "selectItemList")) + whole.text().contains("COUNT(1)") + whole.text().contains("COUNT(*)"), "1[]truetruefalse");
    // 묶음과 함께 쓴 새 쿼리는 넣고, 있는 쿼리를 다시 보인 것은 넣지 않는다.
    String added = PlanRun.applied("ItemMapper.xml", MAPPER, true, "`selectItemList`:\n" + AND + "```xml\n" + count.replace("ItemCount", "ItemMax") + "```\n```xml\n" + count + "```", "").text();
    eq(added.contains("selectItemMax") && added.contains("COUNT(*)"), true);
    // 다른 매퍼의 것 · 줄여 쓴 것 · 끊긴 것 · 다른 파일 이름을 적은 것은 넣지 않는다.
    for (String s : List.of("```xml\n<mapper namespace=\"a.OtherMapper\">\n" + count + "</mapper>\n```", "```xml\n" + count.replace("    FROM TB_ITEM A", "    <!-- 기존과 동일 -->") + "```", "```xml\n" + count.replace("</select>\n", "") + "```", "`OtherMapper.xml`\n```xml\n" + count + "```",
                            "```java\nclass A {\n  void a() {\n  }\n}\n```")) {
      var r = PlanRun.applied("ItemMapper.xml", MAPPER, false, s, "");
      eq(r.applied() + r.text(), 0 + MAPPER);
    }
    // 화면 파일은 앞과 같다.
    eq(PlanRun.applied("A.vue", VUE, true, block("  <td>{{ fnDate(day) }}</td>", "  <td>{{ day }}</td>"), "").text(), VUE.replace("fnDate(day)", "day"));
    eq(PlanRun.done("a\nb\n", block("a", "a\nb")) + "" + PlanRun.done("a\nb\n", block("a", "a\nc")), "truefalse");
  }

  /** 통째로 쓴 메서드는 이름과 파라미터 타입이 같은 하나의 자리에 넣는다. */
  private static void methods() {
    String text = """
        package a;

        public class ItemService {
            private final ItemMapper mapper;

            /** 저장 */
            @Transactional
            public int save(ItemDto dto) {
                return mapper.save(dto);
            }

            /** 여러 건 저장 */
            public int save(final List<ItemDto> list, @Param("x") java.lang.String x) {
                return list.size();
            }

            static class Key {
                String no() {
                    return "";
                }
            }
        }
        """;
    String one = "@Transactional\npublic int save(ItemDto item) {\n    check(item);\n    return mapper.save(item);\n}";
    String now = PlanRun.methods(text, one);
    eq(now, text.replace("public int save(ItemDto dto) {\n        return mapper.save(dto);", "public int save(ItemDto item) {\n        check(item);\n        return mapper.save(item);"));
    // 주석 · 어노테이션 없이 썼으면 원래 것을 남긴다.
    eq(PlanRun.methods(text, one.replace("@Transactional\n", "")), now);
    eq(PlanRun.methods(text, "public int save(List<ItemDto> all, String x) {\n    return 0;\n}").contains("    /** 여러 건 저장 */\n    public int save(List<ItemDto> all, String x) {\n        return 0;\n    }"), true);
    // 없는 이름이면 안쪽 클래스가 아니라 바깥 클래스의 마지막 메서드 뒤다.
    eq(PlanRun.methods(text, "public int remove(long no) {\n    return 0;\n}").contains("        return list.size();\n    }\n\n    public int remove(long no) {\n        return 0;\n    }\n\n    static class Key"), true);
    // 파라미터가 다른 메서드 · 새 필드 · 다른 클래스는 어디에 넣을지 모른다.
    for (String s : List.of("public int save(long no) {\n    return 0;\n}", "private int count;\n" + one, "public class Other {\n" + one + "\n}", "int a = 1;")) eq(PlanRun.methods(text, s), null);
    eq(PlanRun.methods(text, "public class ItemService {\n    private final ItemMapper mapper;\n" + one + "\n}") != null, true);
    eq(PlanRun.applied("ItemService.java", text, false, "```java\n" + one + "\n```", "").text(), now);
    eq(PlanRun.applied("ItemService.java", text, true, "컨트롤러에서는 이렇게 부른다. ItemController.java\n```java\n" + one + "\n```", "").applied(), 0);
    // 필드만 적은 코드 블록도 자바 넣기에 맡기고, 다른 파일의 것이나 메서드 안의 문장이면 넣지 않는다.
    eq(PlanRun.units("ItemDto.java", text, "```java\n    private String regDt;\n```", (a, code) -> a + code.strip()), text + "private String regDt;");
    eq(PlanRun.units("ItemDto.java", text, "OrderDto.java\n```java\n    private String regDt;\n```", (a, code) -> a + code.strip()), null);
    eq(PlanRun.units("ItemDto.java", text, "```java\n    String regDt = dto.getRegDt();\n```", (a, code) -> a + code.strip()), null);
  }

  /** 여러 가지를 한 줄에 적어도 몇 가지인지 센다. */
  private static void counts() {
    String now = "<template>\n  <p>{{ day }}</p>\n</template>\n<script setup>\nimport { ref } from 'vue'\nconst day = ref('')\n</script>\n";
    String two = now.replace("</p>", "</p>\n  <i>{{ total }}</i>\n  <b @click=\"clearAll\">x</b>");
    eq(PlanRun.counted(AnswerLoss.of("A.vue", now, two)), 2);
    eq(PlanRun.counted(AnswerLoss.of("A.vue", now, two.replace("  <i>{{ total }}</i>\n", ""))), 1);
    eq(PlanRun.counted(List.of()), 0);
  }

  /** 다른 파일에 난 것은 그 까닭인 고친 파일의 단계에 적는다. */
  private static void causes() {
    String line = "B.vue 자식 컴포넌트가 받지 않는 props: list (Grid.vue)";
    Set<String> changed = new java.util.LinkedHashSet<>(List.of("/p/src/Grid.vue", "/p/src/api/index.js", "/p/src/router/index.js", "/p/src/ko.json"));
    eq(PlanRun.cause(line, changed, Map.of()), "/p/src/Grid.vue");
    eq(PlanRun.cause("B.vue 그 파일에서 export 하지 않은 이름: save (@/api)", changed, Map.of()), "/p/src/api/index.js");
    eq(PlanRun.cause("B.vue 그 파일에서 export 하지 않은 이름: save (../api/index.js)", Set.of("/p/src/api/index.js"), Map.of()), "/p/src/api/index.js");
    // 앞에서 그 줄이 적힌 파일이 먼저다.
    eq(PlanRun.cause(line, changed, Map.of("/p/src/router/index.js", List.of(line))), "/p/src/router/index.js");
    // 까닭을 모르면 마지막으로 고친 화면, 화면이 없으면 마지막으로 고친 것.
    String key = "B.vue 소스에 없는 다국어 키: order.excel";
    eq(PlanRun.cause(key, changed, Map.of()), "/p/src/router/index.js");
    eq(PlanRun.cause(key, Set.of("/p/src/ko.json"), Map.of()), "/p/src/ko.json");
    eq(PlanRun.cause(key, Set.of(), Map.of()), null);
    // 고치지 못한 부모에 난 것은 이미 적용한 자식의 것이고, 적용한 파일에 난 것은 아직 넣지 않은 파일이 있으면 그것의 것이다.
    eq(PlanRun.cause("/p/src/B.vue", line, Set.of("/p/src/router/index.js"), Set.of("/p/src/Grid.vue"), Map.of()), "/p/src/Grid.vue");
    eq(PlanRun.cause("/p/src/B.vue", line, Set.of(), Set.of("/p/src/Grid.vue"), Map.of()), "/p/src/Grid.vue");
    eq(PlanRun.cause("/p/src/B.vue", key, Set.of("/p/src/ko.json"), Set.of("/p/src/B.vue"), Map.of()), "/p/src/ko.json");
    eq(PlanRun.cause("/p/src/B.vue", key, Set.of(), Set.of("/p/src/B.vue"), Map.of()), null);
  }

  private static void told() {
    Project project = (Project)Proxy.newProxyInstance(PlanRunCheck.class.getClassLoader(), new Class<?>[]{Project.class}, (p, m, a) -> m.getName().equals("getBasePath") ? "/p" : null);
    PlanRun plan = new PlanRun(project, () -> {});
    Map<String, PlanRun.Work> now = new HashMap<>();
    Map<String, EditState> states = new HashMap<>();
    Map<String, List<String>> links = new HashMap<>();
    Map<String, List<String>> before = new HashMap<>();
    for (PlanRun.State s : List.of(PlanRun.State.MADE, PlanRun.State.WARN, PlanRun.State.APPLIED, PlanRun.State.FAILED)) {
      PlanRun.Step step = new PlanRun.Step(null, "", s + ".vue", false, "", "");
      step.state = s;
      step.note = "적은 것";
      plan.steps.add(step);
      // 만든 단계만 고친 것이 남아 있고, WARN 은 그 사이 파일이 바뀌어 고친 것을 버렸다.
      now.put("/p/" + step.path, new PlanRun.Work("/p/" + step.path, null, null, "a", "a", s == PlanRun.State.MADE ? "b" : "a"));
      states.put("/p/" + step.path, new EditState("고침", false));
      links.put("/p/" + step.path, List.of("props: list"));
      before.put("/p/" + step.path, List.of());
    }
    plan.told(now, states, states, before, before);
    for (PlanRun.Step s : plan.steps) eq(s.note, "적은 것");
    plan.told(now, states, states, links, before);
    eq(plan.steps.get(0).state, PlanRun.State.WARN);
    eq(plan.steps.get(0).note.startsWith("고침") && plan.steps.get(0).note.contains("props: list"), true);
    eq(plan.steps.get(1).note, "적은 것");
    eq(plan.steps.get(2).state, PlanRun.State.APPLIED);
    eq(plan.steps.get(2).note.contains("props: list"), true);
    eq(plan.steps.get(3).note, "적은 것");

    // 적용한 파일은 계획을 세울 때의 글과, 새 파일이었으면 빈 글과 견준다.
    Map<String, PlanRun.Work> works = new HashMap<>();
    works.put("/p/A.vue", new PlanRun.Work("/p/A.vue", null, null, "a", "b", "b"));
    works.put("/p/New.vue", new PlanRun.Work("/p/New.vue", null, null, null, "b", "b"));
    works.put("/p/Same.vue", new PlanRun.Work("/p/Same.vue", null, null, "a", "a", "a"));
    works.put("/p/Draft.vue", new PlanRun.Work("/p/Draft.vue", null, null, null, "", "b"));
    eq(PlanRun.origins(works, works.keySet()), Map.of("/p/A.vue", "a", "/p/New.vue", ""));
    eq(PlanRun.origins(works, Set.of()), Map.of());

    // 모두 적용했으면 남은 것이 없어 적용한 표시를 그대로 둔다. 남은 것이 있으면 적용한 파일은 다시 보이지 않고, 그 사이 다른 글이 된 파일은 그대로 둬 적용할 때 알린다.
    Map<String, PlanRun.Work> kept = new HashMap<>(Map.of("/p/A.vue", new PlanRun.Work("/p/A.vue", null, null, "a", "a", "b")));
    Map<String, PlanRun.Work> disk = new HashMap<>(Map.of("/p/A.vue", works.get("/p/A.vue")));
    eq(PlanRun.left(kept, disk), false);
    eq(kept.get("/p/A.vue").changed(), true);
    PlanRun.Work edited = new PlanRun.Work("/p/E.vue", null, null, "a", "a", "b");
    kept.put("/p/E.vue", edited);
    disk.put("/p/E.vue", new PlanRun.Work("/p/E.vue", null, null, "a", "c", "c"));
    kept.put("/p/Draft.vue", works.get("/p/Draft.vue"));
    disk.put("/p/Draft.vue", works.get("/p/Draft.vue"));
    eq(PlanRun.left(kept, disk), true);
    eq(kept.get("/p/A.vue").changed(), false);
    eq(kept.get("/p/E.vue"), edited);
  }

  /** 새 파일은 적은 폴더가 가장 깊게까지 있는 곳에 둔다. 앞의 것이 프로젝트 폴더다. */
  private static void places() {
    Dir w = new Dir(null, "w").with("src/main/java").with("frontend/src/views/order");
    eq(place("src/views/order", w, w.at("frontend")), "/w/frontend");
    eq(place("src/main/java/a", w, w.at("frontend")), "/w");
    eq(place("frontend/src/views", w, w.at("frontend")), "/w");
    eq(place("docs", w, w.at("frontend")), "/w");
    // 이름이 같은 폴더가 안에 있으면 안의 것이다.
    Dir shop = new Dir(new Dir(null, "r"), "shop").with("src/main").with("shop/src/views");
    eq(place("shop/src/main", shop, shop.at("shop")), "/r/shop");
    eq(place("shop/shop/src/views", shop, shop.at("shop")), "/r");
  }

  private static String place(String path, VirtualFile... roots) { return SourceFinder.deepest(new ArrayList<>(List.of(roots)), path.split("/")).getPath(); }

  private static final class Disk implements FrontFlow.Files {
    private final Map<String, String> texts;
    Disk(Map<String, String> texts) { this.texts = texts; }
    @Override public String text(String path) { return texts.get(path); }
    @Override public Collection<String> all() { return texts.keySet(); }
    @Override public Collection<String> withWord(String word) { return texts.keySet().stream().filter(p -> FlowRules.hasWord(texts.get(p), word)).toList(); }
    @Override public List<String> aliases(String from, String spec) { return List.of(); }
    @Override public Map<String, String> extras() { return Map.of(); }
    @Override public void check() {}
  }

  /** 메모리에만 있는 폴더. */
  private static final class Dir extends VirtualFile {
    private final Dir parent;
    private final String name;
    private final Map<String, Dir> kids = new HashMap<>();
    Dir(Dir parent, String name) {
      this.parent = parent;
      this.name = name;
      if (parent != null) parent.kids.put(name, this);
    }
    Dir with(String path) {
      Dir d = this;
      for (String n : path.split("/")) d = d.kids.containsKey(n) ? d.kids.get(n) : new Dir(d, n);
      return this;
    }
    Dir at(String kid) { return kids.get(kid); }
    @Override public String getName() { return name; }
    @Override public VirtualFileSystem getFileSystem() { throw new UnsupportedOperationException(); }
    @Override public String getPath() { return (parent == null ? "" : parent.getPath()) + "/" + name; }
    @Override public boolean isWritable() { return false; }
    @Override public boolean isDirectory() { return true; }
    @Override public boolean isValid() { return true; }
    @Override public VirtualFile getParent() { return parent; }
    @Override public VirtualFile[] getChildren() { return kids.values().toArray(VirtualFile[]::new); }
    @Override public VirtualFile findChild(String kid) { return kids.get(kid); }
    @Override public OutputStream getOutputStream(Object requestor, long modified, long time) { throw new UnsupportedOperationException(); }
    @Override public byte[] contentsToByteArray() { return new byte[0]; }
    @Override public long getTimeStamp() { return 0; }
    @Override public long getLength() { return 0; }
    @Override public void refresh(boolean async, boolean recursive, Runnable after) {}
    @Override public InputStream getInputStream() { throw new UnsupportedOperationException(); }
  }

  private static void eq(Object got, Object want) { if (!java.util.Objects.equals(got, want)) throw new AssertionError("got=" + got + "\nwant=" + want); }
}
