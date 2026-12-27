package ei.db.mybatis;

import ei.db.ai.AiLinks;
import ei.db.ai.AiMarkdown;
import ei.db.front.AiEdits;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** 기존 코드를 주석으로 남긴 글이 깨지지 않는지. */
public final class AnswerKeepCheck {
  private static final String MAPPER = """
      <mapper namespace="a.B">
        <!-- 목록 -->
        <select id="list" resultType="map">
          SELECT A -- 번호
            FROM T <!-- 재고 -->
           WHERE A <![CDATA[<]]> #{a}
        </select>

        <select id="count" resultType="int">
          SELECT COUNT(1) FROM T
        </select>
      </mapper>
      """;

  public static void main(String[] args) {
    // 매퍼: 태그까지 통째로 감싸고, 안의 -- 와 주석 표시를 띄운다.
    String now = MAPPER.replace("SELECT A --", "SELECT A, B --");
    String kept = AnswerKeep.of("B.xml", MAPPER, now);
    eq(kept, """
        <mapper namespace="a.B">
          <!-- 목록 -->
          <!-- <select id="list" resultType="map">
            SELECT A - - 번호
              FROM T <!- - 재고 - ->
             WHERE A <![CDATA[<]]> #{a}
          </select> -->
          <select id="list" resultType="map">
            SELECT A, B -- 번호
              FROM T <!-- 재고 -->
             WHERE A <![CDATA[<]]> #{a}
          </select>

          <select id="count" resultType="int">
            SELECT COUNT(1) FROM T
          </select>
        </mapper>
        """);
    MapperDoc doc = MapperDoc.parse(kept);
    eq(AnswerMerge.parts(doc).size(), 2);
    eq(doc.plainText(AnswerMerge.parts(doc).get("#list#null")).contains("A, B"), true);
    eq(AiLinks.methods(kept), List.of("list", "count"));
    // 남긴 주석을 원본으로 잡지 않는다.
    String was = MAPPER.substring(MAPPER.indexOf("  <select id=\"count\""), MAPPER.indexOf("</mapper>")).strip();
    String count = AnswerKeep.of("B.xml", MAPPER, MAPPER.replace("COUNT(1)", "COUNT(*)"));
    eq(count.contains("<!-- <select id=\"count\""), true);
    eq(AiEdits.put(count, was, "x") == null, true);
    // 주석으로 남긴 쿼리와 줄이 같아도 다음 답은 살아 있는 쿼리를 고친다.
    for (String line : List.of("     WHERE A <![CDATA[<]]> #{a}\n", "WHERE A <![CDATA[<]]> #{a}\n")) {
      String next = "<<<<<<< SEARCH\n" + line + "=======\n" + line.replace("<![CDATA[<]]> #{a}", "= 1") + ">>>>>>> REPLACE\n";
      eq(AiEdits.apply(kept, next).text(), kept.substring(0, kept.lastIndexOf("WHERE A")) + "WHERE A = 1\n" + kept.substring(kept.indexOf("  </select>\n\n")));
      AnswerWhole.Result r = AnswerWhole.of(next, List.of(new AnswerWhole.Source("B.xml", "/p/B.xml", kept, false)), "고쳐줘");
      eq(r.failed(), List.of());
      eq(r.text().contains("A, B") && r.text().contains("WHERE A = 1"), true);
    }
    // 두 번 고치면 앞 주석은 두고 지금 것만 더 남긴다.
    String twice = AnswerKeep.of("B.xml", count, count.replace("COUNT(*)", "MAX(A)"));
    eq(twice.split("<!-- <select id=\"count\"", -1).length, 3);
    eq(AnswerMerge.parts(MapperDoc.parse(twice)).size(), 2);
    // 새 쿼리만 넣으면 남길 것이 없다.
    String added = MAPPER.replace("</mapper>", "\n  <select id=\"one\">\n    SELECT 1\n  </select>\n</mapper>");
    eq(AnswerKeep.of("B.xml", MAPPER, added), added);

    String java = """
        class A {
          private int a; // 번호

          /** 값 */
          @Override
          public String get(int x) {
            /* 옛 것 */
            return "a" + x;
          }

          int b() { return 1; }
        }
        """;
    eq(AnswerKeep.of("A.java", java, java.replace("\"a\" + x", "\"b\" + x")), """
        class A {
          private int a; // 번호

          // /** 값 */
          // @Override
          // public String get(int x) {
          //   /* 옛 것 */
          //   return "a" + x;
          // }
          /** 값 */
          @Override
          public String get(int x) {
            /* 옛 것 */
            return "b" + x;
          }

          int b() { return 1; }
        }
        """);
    // 메서드 밖은 바뀐 줄만. import 를 더한 것은 남기지 않는다.
    String field = java.replace("class A", "import x.Y;\n\nclass A").replace("private int a;", "private long a;");
    eq(AnswerKeep.of("A.java", java, field), field.replace("  private long", "  // private int a; // 번호\n  private long"));
    // 텍스트 블록 안은 그 시작 줄 위에, 주석 안에서 바뀐 것은 남기지 않는다.
    String block = "interface M {\n  /**\n   * 목록\n   */\n  @Select(\"\"\"\n    SELECT A\n      FROM T\n    \"\"\")\n  int a();\n}\n";
    eq(AnswerKeep.of("M.java", block, block.replace("SELECT A", "SELECT B")), block.replace("  @Select", "    // SELECT A\n  @Select").replaceFirst("(?m)^    SELECT A", "    SELECT B"));
    eq(AnswerKeep.of("M.java", block, block.replace("목록", "조회")), block.replace("목록", "조회"));

    String vue = """
        <template>
          <div>
            <input
              v-model="a"
              :style="{ width: 'var(--w)' }"
            />
            <b>{{ a }}</b>
          </div>
        </template>

        <script setup>
        import { ref } from 'vue'
        const a = ref('')
        const defs = [
          { field: 'a' },
          { field: 'b', width: 10 },
        ]
        async function search() {
          await go(`<b>
        ${a.value}</b>`)
        }
        </script>

        <style scoped>
        .a { color: red; } /* 빨강 */
        </style>
        """;
    // 태그 안의 속성은 태그 위에, 구역마다 그 구역의 주석으로.
    eq(AnswerKeep.of("A.vue", vue, vue.replace("var(--w)", "10px")), vue.replace("var(--w)", "10px").replace("    <input\n", "      <!-- :style=\"{ width: 'var(- -w)' }\" -->\n    <input\n"));
    eq(AnswerKeep.of("A.vue", vue, vue.replace("<b>{{ a }}</b>", "<i>{{ a }}</i>")), vue.replace("    <b>{{ a }}</b>", "    <!-- <b>{{ a }}</b> -->\n    <i>{{ a }}</i>"));
    eq(AnswerKeep.of("A.vue", vue, vue.replace("width: 10 ", "width: 20 ")), vue.replace("  { field: 'b', width: 10 },", "  // { field: 'b', width: 10 },\n  { field: 'b', width: 20 },"));
    eq(AnswerKeep.of("A.vue", vue, vue.replace("await go", "await run")), vue.replace("async function", "// async function search() {\n//   await go(`<b>\n// ${a.value}</b>`)\n// }\nasync function").replaceFirst("(?m)^  await go", "  await run"));
    eq(AnswerKeep.of("A.vue", vue, vue.replace("red", "blue")), vue.replace(".a { color: red; } /* 빨강 */", "/* .a { color: red; } /* 빨강 * / */\n.a { color: blue; } /* 빨강 */"));
    eq(AnswerKeep.of("A.vue", vue, vue.replace("<template>", "<template lang=\"pug\">")) == null, true);

    eq(AnswerKeep.of("a.ts", "export interface A {\n  a: string\n}\n", "export interface A {\n  a: number\n}\n"), "export interface A {\n  // a: string\n  a: number\n}\n");
    eq(AnswerKeep.of("a.sql", "SELECT A\n  FROM T\n", "SELECT B\n  FROM T\n"), "-- SELECT A\nSELECT B\n  FROM T\n");
    // JSX 의 태그 사이에서는 // 가 글자로 나온다.
    eq(AnswerKeep.of("a.jsx", "const A = () => (\n  <b>\n    a\n  </b>\n)\n", "const A = () => (\n  <b>\n    b\n  </b>\n)\n") == null, true);
    eq(AnswerKeep.can("a.json"), false);
    // 자바의 문자열에 든 태그는 구역이 아니다. 화면 파일의 스크립트에서는 구역이 끝날 수 있다.
    String alert = "class A {\n    void a() {\n        out.println(\"<script>alert(1);</script>\");\n    }\n}\n";
    eq(AnswerKeep.of("A.java", alert, alert.replace("(1)", "(2)")), "class A {\n    // void a() {\n    //     out.println(\"<script>alert(1);</script>\");\n    // }\n    void a() {\n        out.println(\"<script>alert(2);</script>\");\n    }\n}\n");
    eq(AnswerKeep.of("a.js", "const a = '<script>1'\n", "const a = '<script>2'\n") == null, true);
    // 문자열 안의 빈칸만 달라도 바뀐 코드다.
    eq(AnswerKeep.of("A.java", "class A {\n    String a = \"저장 됨\";\n}\n", "class A {\n    String a = \"저장됨\";\n}\n"), "class A {\n    // String a = \"저장 됨\";\n    String a = \"저장됨\";\n}\n");
    eq(AnswerKeep.of("A.java", "class A {\n  String a = \"저장 됨\";\n}\n", "class A {\n    String a = \"저장 됨\";\n}\n"), "class A {\n    String a = \"저장 됨\";\n}\n");
    // 들여쓰기만 다른 줄은 남기지 않는다.
    eq(AnswerKeep.of("a.ts", "const a = 1\n", "  const a = 1\n"), "  const a = 1\n");
    told();
    System.out.println("AnswerKeepCheck 통과");
  }

  /** 코드 위의 말이 적은 넣을 곳. */
  private static void told() {
    Set<String> names = Set.of("OrderController", "OrderDto", "StockService");
    record One(String said, String type, Set<String> to) {}
    for (One o : List.of(new One("컨트롤러에 `StockService` 를 주입합니다.", "StockService", Set.of()), new One("OrderController 에 `StockService` 를 주입합니다.", "StockService", Set.of("OrderController")),
                         new One("`OrderController` 에서 받을 필드를 추가합니다.", "LocalDate", Set.of()), new One("`OrderController` 에서 받을 필드를 `OrderDto` 에 추가합니다.", "LocalDate", Set.of("OrderDto")), new One("**OrderDto.java** (`OrderController` 연동)", "LocalDate", Set.of("OrderDto")),
                         new One("### OrderController.java\n\n`StockService` 를 주입합니다.", "StockService", Set.of("OrderController")), new One("**1. src/main/OrderController.java**\n\n필드를 추가합니다.", "StockService", Set.of("OrderController")),
                         new One("OrderController 는 그대로 둡니다.\n\n필드를 추가합니다.", "LocalDate", Set.of()), new One("### OrderController.java\n\n그대로 둡니다.\n\n### DTO\n\n필드를 추가합니다.", "LocalDate", Set.of()),
                         new One("OrderDto 에 하위 목록을 추가합니다.", "OrderDto", Set.of("OrderDto")), new One("OrderDto 와 OrderController 를 고칩니다.", "LocalDate", Set.of("OrderDto", "OrderController")),
                         new One("`OrderController`가 부르는 서비스에 추가합니다.", "LocalDate", Set.of()), new One("`OrderDto` 와 맞추려면 매퍼도 바꿉니다.", "LocalDate", Set.of()), new One("`OrderDto`의 `qty` 에 맞춰 매퍼에 추가", "LocalDate", Set.of()), new One("`OrderDto` 클래스에 맞게 고칩니다.", "LocalDate", Set.of()),
                         new One("`OrderDto`의 필드를 다음과 같이 수정합니다.", "LocalDate", Set.of("OrderDto")), new One("`OrderDto` 클래스에 추가합니다.", "OrderDto", Set.of("OrderDto")), new One("`OrderDto`를 수정합니다.", "LocalDate", Set.of("OrderDto")))) {
      eq(AnswerApply.told(AiMarkdown.parse(o.said).get(0).text(), names, Set.of(o.type)), o.to);
    }
    // 새 쿼리를 넣을 매퍼 파일.
    Set<String> xml = Set.of("OrderMapper", "ItemMapper", "order-sql");
    for (Map.Entry<String, Set<String>> e : Map.<String, Set<String>>of("`OrderMapper.xml`", Set.of("OrderMapper"), "### 3. OrderMapper.xml\n\n건수 쿼리를 추가합니다.", Set.of("OrderMapper"), "`src/main/resources/mapper/OrderMapper.xml`\n\n건수 쿼리입니다.", Set.of("OrderMapper"), "`ItemMapper` 처럼 `OrderMapper.xml` 에 추가합니다.", Set.of("OrderMapper"),
                                                   "`OrderMapper` 에 쿼리를 추가합니다.", Set.of("OrderMapper"), "`order-sql.xml` 에 추가합니다.", Set.of("order-sql"), "`OrderMapper.java`", Set.of(), "`OrderMapper.xml` 과 `ItemMapper.xml` 에 추가합니다.", Set.of("OrderMapper", "ItemMapper"), "매퍼 XML", Set.of(), "`PreOrderMapper.xml`", Set.of()).entrySet()) {
      eq(AnswerApply.mappers(AiMarkdown.parse(e.getKey()).get(0).text(), xml), e.getValue());
    }
    for (String said : List.of("매퍼 인터페이스", "`OrderService`가 호출하는 매퍼 메서드를 추가합니다.", "**2. Mapper**")) eq(AnswerApply.toMapper(AiMarkdown.parse(said).get(0).text()), true);
    for (String said : List.of("서비스 인터페이스", "매퍼를 부르는 서비스 메서드", "`OrderMapper` 를 고칩니다.", "매퍼는 그대로 둡니다.\n\n선언을 추가합니다.")) eq(AnswerApply.toMapper(AiMarkdown.parse(said).get(0).text()), false);
  }

  private static void eq(Object now, Object want) {
    if (!now.equals(want)) throw new AssertionError("\n" + now + "\n≠\n" + want);
  }
}
