package ei.db.mybatis;

import java.util.ArrayList;
import java.util.List;

/** AnswerWhole · AnswerLoss 점검. */
public final class AnswerWholeCheck {
  private static final String LIST = """
      <select id="selectStockList" parameterType="StockCond" resultType="StockDto">
        /* 재고 목록 */
        SELECT s.STOCK_NO
             , p.PLANT_NM AS PLANT_NM
             , CASE WHEN s.HOLD_YN = 'Y' THEN '보류' ELSE '' END AS HOLD_NM   /* 보류 여부 */
             , (SELECT u.USER_NM FROM TB_USER u WHERE u.USER_ID = s.REG_ID) AS REG_NM
          FROM TB_STOCK s, TB_PLANT p, TB_WARE w
         WHERE s.PLANT_CD = p.PLANT_CD
           AND s.WARE_CD = w.WARE_CD
           <!-- 공장을 고른 때만 -->
           <if test="plantCd != null and plantCd != ''">
           AND s.PLANT_CD = #{plantCd}
           </if>
           AND SUBSTR(s.IN_DTM, 1, 8) <![CDATA[<=]]> #{toDt}
      </select>
    """;
  private static final String COUNT = """
      <select id="selectStockCount" parameterType="StockCond" resultType="int">
        SELECT COUNT(*) FROM TB_STOCK s
         WHERE 1 = 1
           AND SUBSTR(s.IN_DTM, 1, 8) <![CDATA[<=]]> #{toDt}
      </select>
    """;
  private static final String MAPPER = "<?xml version=\"1.0\"?>\n<!DOCTYPE mapper PUBLIC \"a\" \"b.dtd\">\n<mapper namespace=\"a.StockMapper\">\n" + LIST + "\n" + COUNT + "</mapper>\n";
  private static final String FIX = "범위 비교로 바꿉니다.\n\n<<<<<<< SEARCH\n       AND SUBSTR(s.IN_DTM, 1, 8) <![CDATA[<=]]> #{toDt}\n=======\n       AND s.IN_DTM <![CDATA[<]]> TO_DATE(#{toDt}, 'YYYYMMDD') + 1\n>>>>>>> REPLACE\n";
  private static final String JAVA = """
    package a;

    import a.b.StockDto;
    import java.util.List;

    public class StockService {
      private final StockMapper mapper;

      /** 재고 목록. */
      @Transactional(readOnly = true)
      public List<StockDto> list(StockCond cond) {
        // 공장은 필수다
        check(cond);
        return mapper.selectStockList(cond);
      }

      private void check(StockCond cond) {
        if (cond.getPlantCd() == null) throw new IllegalArgumentException("공장");
      }
    }
    """;
  private static final String VUE = """
    <template>
      <!-- 조회 조건 -->
      <el-button :disabled="busy" @click="search">조회</el-button>
      <el-table :data="rows">
        <el-table-column prop="stockNo" label="재고번호" />
      </el-table>
    </template>

    <script setup>
    import { ref } from 'vue'
    import { fetchStock } from '@/api/stock'

    const rows = ref([])
    const busy = ref(false)
    // 조회
    async function search() {
      busy.value = true
      rows.value = await fetchStock()
      busy.value = false
    }
    </script>

    <style scoped>
    .bar { margin: 4px; }
    .grid { height: 100%; }
    </style>
    """;

  public static void main(String[] args) {
    AnswerWhole.Source file = new AnswerWhole.Source("StockMapper.xml", "/p/StockMapper.xml", MAPPER, false);

    // 바꿀 곳만 적은 답은 완성된 쿼리가 된다. 같은 줄이 두 쿼리에 있으면 말한 쿼리를 고친다.
    AnswerWhole.Result r = AnswerWhole.of(FIX, List.of(file), "selectStockList 속도 개선해줘");
    eq(r.failed(), List.of());
    eq(r.lost(), List.of());
    eq(r.pieces().size(), 1);
    has(r.text(), "범위 비교로 바꿉니다.", "`StockMapper.xml · selectStockList`\n```xml\n<select id=\"selectStockList\"", "ELSE '' END AS HOLD_NM   /* 보류 여부 */", "<!-- 공장을 고른 때만 -->", "TO_DATE(#{toDt}, 'YYYYMMDD') + 1\n</select>\n```");
    hasNot(r.text(), "SEARCH", "REPLACE", "=======");
    eq(r.after().get(0).equals(MAPPER.replaceFirst("SUBSTR\\(s.IN_DTM, 1, 8\\) <!\\[CDATA\\[<=]]> #\\{toDt}", "s.IN_DTM <![CDATA[<]]> TO_DATE(#{toDt}, 'YYYYMMDD') + 1")), true);
    // AI 가 묶음 위에 적은 파일 이름은 두 번 보이지 않는다.
    AnswerWhole.Result once = AnswerWhole.of("바꿉니다.\n\n`view/Stock.vue`\n\n```js\n<<<<<<< SEARCH\nconst busy = ref(false)\n=======\nconst busy = ref(true)\n>>>>>>> REPLACE\n```", List.of(new AnswerWhole.Source("Stock.vue", "/p/view/Stock.vue", VUE, false)), "고쳐줘");
    eq(once.text().split("Stock\\.vue", -1).length, 2);
    has(once.text(), "바꿉니다.\n\n`Stock.vue");
    // 어느 쿼리인지 모르면 넣지 않고 알린다.
    r = AnswerWhole.of(FIX, List.of(file), "속도 개선해줘");
    eq(r.failed().size(), 1);
    eq(r.after().get(0), null);
    has(r.text(), "```diff\n-        AND SUBSTR(s.IN_DTM");

    // 대화에 붙인 쿼리
    for (String asked : List.of("속도 개선해줘\n" + LIST, LIST + "\n이거 속도 개선해줘")) {
      AnswerWhole.Source paste = new AnswerWhole.Source("붙인 쿼리", null, AnswerWhole.pasted(asked), false);
      r = AnswerWhole.of("```xml\n" + FIX.substring(FIX.indexOf("<<<")) + "```\n끝", List.of(paste, file), asked);
      eq(r.failed(), List.of());
      eq(r.lost(), List.of());
      has(r.text(), "`selectStockList`\n```xml\n<select", "+ 1\n</select>\n```\n\n끝");
      eq(r.after().get(1), null);
    }
    String bare = "SELECT a.X_NO\n     , a.X_NM -- 이름\n  FROM TB_X a\n WHERE TRUNC(a.REG_DT) = TRUNC(SYSDATE)";
    eq(AnswerWhole.pasted(bare + "\n\n이거 빠르게 해줘"), bare);
    eq(AnswerWhole.pasted("재고 화면 고쳐줘"), "");
    r = AnswerWhole.of("<<<<<<< SEARCH\n WHERE TRUNC(a.REG_DT) = TRUNC(SYSDATE)\n=======\n WHERE a.REG_DT >= TRUNC(SYSDATE)\n>>>>>>> REPLACE", List.of(new AnswerWhole.Source("붙인 쿼리", null, bare, false)), "");
    has(r.text(), "```sql\nSELECT a.X_NO\n     , a.X_NM -- 이름\n  FROM TB_X a\n WHERE a.REG_DT >= TRUNC(SYSDATE)\n```");
    eq(r.lost(), List.of());

    // 통째로 다시 쓰며 빠뜨린 답
    String bad = LIST.replaceAll("(?s) *<!-- 공장.*?</if>\n", "").replace("   /* 보류 여부 */", "").replace("ELSE ''", "ELSE 'N'").replace("p.PLANT_NM AS", "w.PLANT_NM AS")
      .replace("<![CDATA[<=]]>", "<=").replace("SELECT s.STOCK_NO\n         , ", "SELECT ").stripTrailing();
    for (AnswerWhole.Source s : List.of(file, new AnswerWhole.Source("붙인 쿼리", null, AnswerWhole.pasted(LIST + "\n빠르게"), false))) {
      r = AnswerWhole.of("고쳤습니다.\n```xml\n" + bad + "\n```", List.of(s), "");
      String all = String.join("\n", r.lost());
      has(all, "XML 에러: AND SUBSTR(s.IN_DTM, 1, 8) <= #{toDt}", "<if test=\"plantCd != null and plantCd != ''\">", "빠진 파라미터: plantCd", "빠진 칼럼 · 테이블: STOCK_NO", "HOLD_NM (CASE WHEN s.HOLD_YN = 'Y' THEN '보류' ELSE '' END AS HOLD_NM → ",
          "PLANT_NM (p.PLANT_NM AS PLANT_NM → w.PLANT_NM AS PLANT_NM)", "보류 여부", "공장을 고른 때만");
      eq(r.pieces().size(), 1);
      eq(r.pieces().get(0).source(), -1);
    }
    // 그대로 옮긴 답, 새 쿼리, 비교할 것 없는 답은 조용하다.
    eq(AnswerWhole.of("```xml\n" + LIST + "```", List.of(file), "").lost(), List.of());
    // 칼럼에 씌운 함수를 빼는 것은 칼럼이 빠진 것이 아니다.
    String only = "<mapper namespace=\"a\">\n" + LIST + "</mapper>";
    eq(AnswerLoss.of("a.xml", only, only.replace("SUBSTR(s.IN_DTM, 1, 8) <![CDATA[<=]]> #{toDt}", "s.IN_DTM <![CDATA[<]]> TO_DATE(#{toDt}, 'YYYYMMDD') + 1")), List.of());
    eq(AnswerWhole.of("```xml\n<select id=\"other\">SELECT 1 FROM DUAL</select>\n```", List.of(file), "").lost(), List.of());
    eq(AnswerWhole.of("```sql\nSELECT COUNT(*) AS CNT FROM TB_X\n```", List.of(new AnswerWhole.Source("붙인 쿼리", null, bare, false)), "").lost(), List.of());
    // 서브쿼리를 조인으로 바꾸고, 조건을 sql 조각으로 옮긴 것은 빠진 것이 아니다.
    eq(AnswerLoss.of("a.xml", MAPPER, MAPPER.replace("(SELECT u.USER_NM FROM TB_USER u WHERE u.USER_ID = s.REG_ID) AS REG_NM", "u.USER_NM AS REG_NM").replace("TB_WARE w\n", "TB_WARE w, TB_USER u\n").replace("w.WARE_CD\n", "w.WARE_CD\n           AND s.REG_ID = u.USER_ID\n")), List.of());
    // FROM 안의 SELECT 칼럼도 본다.
    String view = "<select id=\"v\">SELECT * FROM (SELECT ROWNUM AS RN, a.X_NM AS X_NM FROM TB_X a) WHERE RN = 1</select>";
    has(String.join("\n", AnswerLoss.of("a.xml", "<mapper>" + view + "</mapper>", "<mapper>" + view.replace("a.X_NM AS", "a.Y_NM AS") + "</mapper>")), "X_NM (a.X_NM AS X_NM → a.Y_NM AS X_NM)");

    // 이어서 고치면 AI 의 앞 답에 넣는다.
    String first = LIST.replace("SUBSTR(s.IN_DTM, 1, 8) <![CDATA[<=]]> #{toDt}", "s.IN_DTM = #{toDt}");
    r = AnswerWhole.of("<<<<<<< SEARCH\n       AND s.IN_DTM = #{toDt}\n=======\n       AND s.IN_DTM > #{toDt}\n>>>>>>> REPLACE", List.of(new AnswerWhole.Source("앞 답", null, AnswerWhole.pasted(first), true), file), "");
    has(r.text(), "s.IN_DTM > #{toDt}");
    eq(r.lost(), List.of());
    // 끊긴 묶음
    eq(AnswerWhole.of("<<<<<<< SEARCH\nabc\n=======\nd", List.of(file), "").failed().size(), 1);

    // 자바: 고친 메서드를 완성된 채로
    AnswerWhole.Source java = new AnswerWhole.Source("StockService.java", "/p/StockService.java", JAVA, false);
    r = AnswerWhole.of("목록이 없을 때를 막습니다.\n<<<<<<< SEARCH\n    return mapper.selectStockList(cond);\n=======\n    List<StockDto> list = mapper.selectStockList(cond);\n    return list == null ? List.of() : list;\n>>>>>>> REPLACE", List.of(file, java), "");
    has(r.text(), "`StockService.java · list`\n```java\n/** 재고 목록. */\n@Transactional(readOnly = true)\npublic List<StockDto> list(", "    // 공장은 필수다".substring(2), "return list == null ? List.of() : list;\n}\n```");
    eq(r.lost(), List.of());
    has(r.after().get(1), "import a.b.StockDto;", "private void check(");
    has(String.join("\n", AnswerLoss.of("StockService.java", JAVA, JAVA.replace("    // 공장은 필수다\n", "").replace("  @Transactional(readOnly = true)\n", "").replace("import java.util.List;\n", "").replaceAll("(?s)\n  private void check.*?\n  }\n", ""))),
        "없어진 메서드: check", "@Transactional", "쓰는데 빠진 import: List", "빠진 주석: 공장은 필수다");
    eq(AnswerLoss.of("StockService.java", JAVA, JAVA.replace("/** 재고 목록. */", "/**\n   * 재고 목록.\n   * @param cond 조건\n   */")), List.of());

    // Vue
    AnswerWhole.Source vue = new AnswerWhole.Source("StockList.vue", "/p/StockList.vue", VUE, false);
    r = AnswerWhole.of("<<<<<<< SEARCH\n    <el-table-column prop=\"stockNo\" label=\"재고번호\" />\n=======\n    <el-table-column prop=\"stockNo\" label=\"재고번호\" />\n    <el-table-column prop=\"plantNm\" label=\"공장\" />\n>>>>>>> REPLACE\n"
                       + "<<<<<<< SEARCH\n  rows.value = await fetchStock()\n=======\n  rows.value = (await fetchStock()) ?? []\n>>>>>>> REPLACE", List.of(vue), "");
    eq(r.failed(), List.of());
    eq(r.lost(), List.of());
    eq(r.pieces().size(), 2);
    has(r.text(), "```vue\n// 조회\nasync function search() {", "  rows.value = (await fetchStock()) ?? []\n  busy.value = false\n}\n```", "<el-table-column prop=\"plantNm\" label=\"공장\" />\n  </el-table>");
    String page = VUE.replace("  <!-- 조회 조건 -->\n", "").replace(" @click=\"search\"", "").replace(".grid { height: 100%; }\n", "").replace("import { ref } from 'vue'\n", "").stripTrailing();
    r = AnswerWhole.of("```vue\n" + page + "\n```", List.of(vue), "");
    has(String.join("\n", r.lost()), "<el-button @click>", "빠진 style: .grid", "쓰는데 빠진 import: ref", "빠진 주석: 조회 조건");
    eq(r.pieces().get(0).source(), 0);
    eq(AnswerWhole.of("```vue\n" + VUE + "```", List.of(vue), "").lost(), List.of());
    eq(AnswerLoss.of("a.ts", "import { a } from './a'\nconst u = 'http://x.y'\na(u)\n", "import { a, b } from './a'\nconst u = 'http://x.y'\na(b(u))\n"), List.of());
    // 그리드 칼럼처럼 메서드 밖의 선언은 그 선언을 통째로 보인다.
    String grid = "const columnDefs = [\n" + "  { field: 'a', headerName: '가' },\n".repeat(6) + "  { field: 'qty', headerName: '수량' },\n]\nexport default columnDefs\n";
    AnswerWhole.Source defs = new AnswerWhole.Source("stockGrid.js", "/p/stockGrid.js", grid, false);
    r = AnswerWhole.of("<<<<<<< SEARCH\n  { field: 'qty', headerName: '수량' },\n=======\n  { field: 'qty', headerName: '수량' },\n  { field: 'plantNm', headerName: '공장' },\n>>>>>>> REPLACE", List.of(defs), "");
    has(r.text(), "```js\nconst columnDefs = [\n  { field: 'a'", "headerName: '공장' },\n]\n```");
    eq(r.lost(), List.of());
    has(String.join("\n", AnswerLoss.of("stockGrid.js", grid, grid.replace("  { field: 'qty', headerName: '수량' },\n", ""))), "빠진 칼럼 · 항목: qty");
    eq(AnswerLoss.of("A.java", "class A { String s = \"}\"; // {\n}", "class A { String s = \"}\"; // {\n int a() { return 1;\n}").contains("괄호 짝이 맞지 않는다"), true);
    // 묶음 대신 함수 · 선언 · template 만 통째로 써도 원본에 끼워 견준다.
    r = AnswerWhole.of("칼럼을 넣습니다.\n\n```js\nconst columnDefs = [\n  { field: 'a', headerName: '가' },\n  { field: 'plantNm', headerName: '공장' },\n]\n```\n끝입니다.", List.of(defs), "");
    has(String.join("\n", r.lost()), "빠진 칼럼 · 항목: a, a, a, a, a, qty");
    has(r.text(), "칼럼을 넣습니다.", "headerName: '공장' },\n]\n```", "끝입니다.");
    has(r.after().get(0), "export default columnDefs");
    r = AnswerWhole.of("```vue\n<script setup>\nasync function search() {\n  rows.value = []\n}\n</script>\n```", List.of(vue), "");
    has(r.after().get(0), "const busy = ref(false)\n// 조회\nasync function search() {\n  rows.value = []\n}\n</script>");
    r = AnswerWhole.of("```js\nimport { ref, computed } from 'vue'\nimport { useStore } from '@/s'\n\n// StockList.vue\nasync function search() {\n  busy.value = true\n  rows.value = (await fetchStock()) ?? []\n  busy.value = false\n}\n\nconst total = computed(() => rows.value.length)\n```", List.of(vue), "");
    eq(r.lost(), List.of());
    has(r.after().get(0), "import { ref, computed } from 'vue'\nimport { useStore } from '@/s'\nimport { fetchStock }", "// 조회\nasync function search() {", "}\n\nconst total = computed(", ".grid { height: 100%; }");
    r = AnswerWhole.of("```vue\n<template>\n  <!-- 조회 조건 -->\n  <el-button :disabled=\"busy\" @click=\"search\">조회</el-button>\n</template>\n```", List.of(vue), "");
    has(String.join("\n", r.lost()), "<el-table>", "빠진 칼럼 · 항목: stockNo");
    has(r.after().get(0), "async function search()", ".grid");
    // 객체 안의 메서드
    AnswerWhole.Source opt = new AnswerWhole.Source("A.vue", "/p/A.vue", "<template>\n  <p>{{ a }}</p>\n</template>\n\n<script>\nexport default {\n  data() {\n    return { a: 1 }\n  },\n  methods: {\n    /** 조회 */\n    async load() {\n      this.a = await get()\n    },\n  },\n}\n</script>\n", false);
    r = AnswerWhole.of("```js\nmethods: {\n  async load() {\n    this.a = (await get()) || 0\n  },\n}\n```", List.of(opt), "");
    has(r.after().get(0), "    /** 조회 */\n    async load() {\n      this.a = (await get()) || 0\n    },\n  },");
    eq(r.lost(), List.of());
    r = AnswerWhole.of("```js\nreset() {\n  this.a = 0\n},\nasync load() {\n  this.a = await get()\n},\nclear() {\n  this.a = 1\n},\n```", List.of(opt), "");
    has(r.after().get(0), "  methods: {\n    reset() {\n      this.a = 0\n    },\n\n    /** 조회 */\n    async load() {\n      this.a = await get()\n    },\n\n    clear() {\n      this.a = 1\n    },\n  },");
    // 어느 파일의 함수인지 모르면 끼우지 않고 다시 묻는다.
    AnswerWhole.Source other = new AnswerWhole.Source("B.vue", "/p/B.vue", opt.text().replace("get()", "got()"), false);
    String load = "```js\nasync load() {\n  this.a = 2\n}\n```";
    eq(AnswerWhole.of(load, List.of(opt, other), "").failed().size(), 1);
    has(AnswerWhole.of("`B.vue` 를 고칩니다.\n" + load, List.of(opt, other), "").after().get(1), "this.a = 2");
    // 넣을 줄만 적은 답은 다시 묻고, 원본을 짚어 보인 것은 그냥 둔다.
    eq(AnswerWhole.of("이 줄을 넣으세요.\n```vue\n<el-table-column prop=\"plantNm\" />\n```", List.of(vue), "").failed().size(), 1);
    eq(AnswerWhole.of("여기입니다.\n```js\nrows.value = await fetchStock()\n```", List.of(vue), "").failed().size(), 0);
    // 여러 파일에 같은 줄이 있으면 설명에 이름이 나온 파일에만 넣는다.
    AnswerWhole.Source cond = new AnswerWhole.Source("StockCond.java", "/w/StockCond.java", "public class StockCond {\n  private String plantCd;\n}\n", false);
    AnswerWhole.Source dto = new AnswerWhole.Source("StockDto.java", "/w/StockDto.java", "public class StockDto {\n  private String plantCd;\n}\n", false);
    String field = "<<<<<<< SEARCH\n  private String plantCd;\n=======\n  private String plantCd;\n  private String plantNm;\n>>>>>>> REPLACE\n";
    r = AnswerWhole.of("`StockDto.java` 에 필드를 넣습니다.\n\n" + field, List.of(cond, dto), "");
    eq(r.after().get(0), null);
    has(r.after().get(1), "plantNm");
    r = AnswerWhole.of("필드를 넣습니다.\n\n" + field, List.of(cond, dto), "");
    eq(r.failed().size(), 1);
    eq(r.after().get(0), null);
    eq(r.after().get(1), null);
    // 파일 이름을 한 번만 적고 묶음을 이어 쓰면 앞 묶음의 파일이다.
    r = AnswerWhole.of("StockCond 와 비슷하게 고칩니다.\n`StockDto.java`\n\n" + field + "\n이어서\n\n" + field.replace("private String plantCd;\n  private String plantNm", "private String plantCd;\n  private String plantTp"), List.of(cond, dto), "");
    eq(r.after().get(0), null);
    has(r.after().get(1), "plantNm", "plantTp");
    eq(AnswerWhole.of("StockCond, StockDto 에 넣습니다.\n\n" + field, List.of(cond, dto), "").failed().size(), 1);
    // 고친다는 파일에 그 줄이 없으면 다른 파일에 넣지 않는다.
    AnswerWhole.Source none = new AnswerWhole.Source("StockDto.java", "/w/StockDto.java", "public class StockDto {\n}\n", false);
    eq(AnswerWhole.of("StockDto 에 필드를 넣습니다.\n\n" + field, List.of(cond, none), "").failed().size(), 1);
    eq(AnswerWhole.of("필드를 넣습니다.\n\n" + field, List.of(cond, none), "").failed().size(), 0);

    System.out.println("AnswerWholeCheck 통과");
  }

  private static void eq(Object got, Object want) { if (!java.util.Objects.equals(got, want)) throw new AssertionError("got=" + got + "\nwant=" + want); }

  private static void has(String text, String... parts) { for (String p : new ArrayList<>(List.of(parts))) if (!text.contains(p)) throw new AssertionError("없음: " + p + "\n---\n" + text); }

  private static void hasNot(String text, String... parts) { for (String p : parts) if (text.contains(p)) throw new AssertionError("있음: " + p + "\n---\n" + text); }
}
