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
    nearest();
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
    r = AnswerWhole.of("```vue\n<template>\n  <!-- 조회 조건 -->\n  <el-button :disabled=\"busy\" @click=\"search\">조회</el-button>\n  <el-table :data=\"rows\">\n  </el-table>\n</template>\n```", List.of(vue), "");
    has(String.join("\n", r.lost()), "<el-table-column>", "빠진 칼럼 · 항목: stockNo");
    has(r.after().get(0), "async function search()", ".grid");
    // 객체 안의 메서드
    AnswerWhole.Source opt = new AnswerWhole.Source("A.vue", "/p/A.vue", "<template>\n  <p>{{ a }}</p>\n</template>\n\n<script>\nexport default {\n  data() {\n    return { a: 1 }\n  },\n  methods: {\n    /** 조회 */\n    async load() {\n      this.a = await get()\n    },\n  },\n}\n</script>\n", false);
    r = AnswerWhole.of("```js\nmethods: {\n  async load() {\n    this.a = (await get()) || 0\n  },\n}\n```", List.of(opt), "");
    has(r.after().get(0), "    /** 조회 */\n    async load() {\n      this.a = (await get()) || 0\n    },\n  },");
    eq(r.lost(), List.of());
    r = AnswerWhole.of("```js\nreset() {\n  this.a = 0\n},\nasync load() {\n  this.a = await get()\n},\nclear() {\n  this.a = 1\n},\n```", List.of(opt), "");
    has(r.after().get(0), "  methods: {\n    reset() {\n      this.a = 0\n    },\n\n    /** 조회 */\n    async load() {\n      this.a = await get()\n    },\n\n    clear() {\n      this.a = 1\n    },\n  },");
    // React: 함수 하나만 쓴 답도 파일 전체에 넣는다. 컴포넌트 안의 함수도.
    String tsx = "import { useState } from 'react';\n\nexport default function OrderList({ id }: { id: string }) {\n  const [rows, setRows] = useState<Order[]>([]);\n  // 조회\n  const search = async () => {\n    setRows(await list(id));\n  };\n\n  useEffect(() => { search(); }, []);\n  const move = useCallback((no) => {\n    go(no);\n  }, []);\n\n  return <Grid rows={rows} onClick={search} />;\n}\n\nexport function Foot() {\n  return <p>끝</p>;\n}\n";
    AnswerWhole.Source page2 = new AnswerWhole.Source("OrderList.tsx", "/p/OrderList.tsx", tsx, false);
    r = AnswerWhole.of("```tsx\nconst search = async () => {\n  setRows((await list(id)) ?? []);\n};\n```", List.of(page2), "");
    eq(r.after().get(0), tsx.replace("setRows(await list(id));", "setRows((await list(id)) ?? []);"));
    eq(r.lost(), List.of());
    r = AnswerWhole.of("```jsx\nexport function Foot() {\n  return (\n    <p className=\"a\">끝</p>\n  );\n}\n```", List.of(page2), "");
    eq(r.after().get(0), tsx.replace("  return <p>끝</p>;\n", "  return (\n    <p className=\"a\">끝</p>\n  );\n"));
    r = AnswerWhole.of("```tsx\nconst move = useCallback((no) => {\n  if (no) go(no);\n}, [])\n```", List.of(page2), "");
    eq(r.after().get(0), tsx.replace("    go(no);\n  }, []);", "    if (no) go(no);\n  }, []);"));
    // JSP: 스크립트가 여럿이어도 그 함수가 있는 곳에 넣는다.
    String jsp = "<%@ page contentType=\"text/html\" %>\n<script src=\"${ctx}/js/common.js\"></script>\n<button onclick=\"search()\">조회</button>\n<script>\nvar grid;\n// 조회\nfunction search() {\n  $.ajax({ url: '${ctx}/order/list' });\n}\nfunction excel() {\n  location.href = '<c:url value=\"/excel\"/>';\n}\n</script>\n";
    AnswerWhole.Source page3 = new AnswerWhole.Source("order.jsp", "/p/order.jsp", jsp, false);
    String fixed = jsp.replace("'${ctx}/order/list' }", "'${ctx}/order/list', data: $('#f').serialize() }");
    for (String code : List.of("```js\nfunction search() {\n  $.ajax({ url: '${ctx}/order/list', data: $('#f').serialize() });\n}\n```", "```jsp\n<script>\nfunction search() {\n  $.ajax({ url: '${ctx}/order/list', data: $('#f').serialize() });\n}\n</script>\n```")) {
      r = AnswerWhole.of(code, List.of(page3), "");
      eq(r.after().get(0), fixed);
      eq(r.lost(), List.of());
      // script 를 들여 쓴 페이지
      AnswerWhole.Source in = new AnswerWhole.Source("order.jsp", "/p/order.jsp", jsp.replaceAll("(?m)^(?=[<\\w/$} ])", "    "), false);
      eq(AnswerWhole.of(code, List.of(in), "").after().get(0), fixed.replaceAll("(?m)^(?=[<\\w/$} ])", "    "));
    }

    // 스크립트 일부만 쓴 답이 블록 전체를 지우지 않는다.
    String ready = jsp.replace("<script>\nvar grid;", "<script>\n$(function() {\n  initGrid();\n});\n</script>\n<script>\nvar grid;");
    AnswerWhole.Source page4 = new AnswerWhole.Source("order.jsp", "/p/order.jsp", ready, false);
    r = AnswerWhole.of("```jsp\n<script>\nfunction print() {\n  window.print();\n}\n</script>\n```", List.of(page4), "");
    eq(r.after().get(0), ready.replace("\"/excel\"/>';\n}\n", "\"/excel\"/>';\n}\n\nfunction print() {\n  window.print();\n}\n"));
    eq(r.failed(), List.of());
    r = AnswerWhole.of("```jsp\n<script src=\"/js/order.js\"></script>\n```", List.of(page4), "");
    eq(r.after().get(0), null);
    String setup = "<template>\n  <p>{{ a }}</p>\n</template>\n<script setup>\nimport { ref } from 'vue'\nconst a = ref(1)\nwatch(a, () => save())\nonMounted(load)\nfunction load() {\n  a.value = 2\n}\n</script>\n<style>\n.a { x: 1 }\n.b { x: 1 }\n.c { x: 1 }\n</style>\n";
    AnswerWhole.Source page5 = new AnswerWhole.Source("S.vue", "/p/S.vue", setup, false);
    eq(AnswerWhole.of("```vue\n<script setup>\nconst a = ref(1)\nfunction load() {\n  a.value = 3\n}\n</script>\n```", List.of(page5), "").after().get(0), setup.replace("a.value = 2", "a.value = 3"));
    eq(AnswerWhole.of("```vue\n<style>\n.d { x: 1 }\n</style>\n```", List.of(page5), "").after().get(0), null);
    // 객체의 마지막 메서드 뒤 · 앞에 넣을 때의 쉼표.
    AnswerWhole.Source last = new AnswerWhole.Source("m.js", "/p/m.js", "export default {\n  methods: {\n    load() {\n      a()\n    } // 끝\n  }\n}\n", false);
    r = AnswerWhole.of("```js\nfirst() {\n  z()\n},\nload() {\n  b()\n},\nclear() {\n  c()\n},\nstop() {\n  d()\n}\n```", List.of(last), "");
    eq(r.after().get(0), "export default {\n  methods: {\n    first() {\n      z()\n    },\n\n    load() {\n      b()\n    }, // 끝\n\n    clear() {\n      c()\n    },\n\n    stop() {\n      d()\n    }\n  }\n}\n");
    // 객체 안에 function 을, 스크립트에 메서드 모양을 끼우지 않는다.
    eq(AnswerWhole.of("```js\nload() {\n  b()\n},\nfunction clear() {\n  c()\n}\n```", List.of(last), "").after().get(0), null);
    AnswerWhole.Source cls = new AnswerWhole.Source("s.js", "/p/s.js", "export class S {\n  static load() {\n    a()\n  }\n}\n", false);
    eq(AnswerWhole.of("```js\nload() {\n  b()\n}\nclear() {\n  c()\n}\n```", List.of(cls), "").after().get(0), "export class S {\n  static load() {\n    b()\n  }\n\n  clear() {\n    c()\n  }\n}\n");
    // export 를 빠뜨리거나 더 붙여도 원본대로.
    AnswerWhole.Source ex = new AnswerWhole.Source("e.js", "/p/e.js", "// 조회\nexport const list = () => {\n  a()\n}\nexport default function One() {\n  return 1\n}\n", false);
    eq(AnswerWhole.of("```js\nconst list = () => {\n  b()\n}\nfunction One() {\n  return 2\n}\n```", List.of(ex), "").after().get(0), ex.text().replace("a()", "b()").replace("return 1", "return 2"));
    AnswerWhole.Source ex2 = new AnswerWhole.Source("e.js", "/p/e.js", "function A() {\n  return 1\n}\nexport default A;\n", false);
    eq(AnswerWhole.of("```js\nexport default function A() {\n  return 2\n}\n```", List.of(ex2), "").after().get(0), ex2.text().replace("return 1", "return 2"));
    // import 합치기
    AnswerWhole.Source imp = new AnswerWhole.Source("i.tsx", "/p/i.tsx", "import React from 'react';\nimport http from './http';\nimport type { Row } from './types';\nimport { AxiosError } from 'axios';\nfunction A() {\n  return 1\n}\n", false);
    eq(AnswerWhole.of("```tsx\nimport React, { useState } from 'react';\nimport http from './http2';\nimport { toRow } from './types';\nimport axios from 'axios';\nfunction A() {\n  return 2\n}\n```", List.of(imp), "").after().get(0),
       "import React, { useState } from 'react';\nimport { toRow } from './types';\nimport http from './http2';\nimport type { Row } from './types';\nimport axios, { AxiosError } from 'axios';\nfunction A() {\n  return 2\n}\n");
    // 긴 문자열이 있는 파일
    String big = "const icon = \"" + "a".repeat(200_000) + "\"\nfunction A() {\n  return 1\n}\n";
    eq(AnswerWhole.of("```js\nfunction A() {\n  return 2\n}\n```", List.of(new AnswerWhole.Source("b.js", "/p/b.js", big, false)), "").after().get(0), big.replace("return 1", "return 2"));
    // order.jsp 를 말하면 order.js 가 아니다.
    eq(AnswerWhole.mentioned("order.jsp 를 고칩니다", "order.js"), false);
    eq(AnswerWhole.mentioned("order.js 를 고칩니다", "order.js"), true);
    // 파일을 통째로 쓰면서 이름을 바꾼 함수
    AnswerWhole.Source full = new AnswerWhole.Source("f.js", "/p/f.js", "import a from './a'\nexport function save() {\n  a(1)\n}\nexport function list() {\n  a(2)\n}\n", false);
    r = AnswerWhole.of("```js\nimport a from './a'\nexport function saveAll() {\n  a(1)\n}\nexport function list() {\n  a(3)\n}\n```", List.of(full), "");
    eq(r.pieces().get(0).code().contains("function save()"), false);

    // 세미콜론 없는 줄 끝의 「!」 는 다음 줄로 이어지지 않는다.
    AnswerWhole.Source bang = new AnswerWhole.Source("n.ts", "/p/n.ts", "import p from './p'\nconst id = p.id!\n\nexport function a() {\n  return id\n}\n", false);
    eq(AnswerWhole.of("```ts\nconst id = p.no!\n```", List.of(bang), "").after().get(0), bang.text().replace("p.id!", "p.no!"));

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

    fronts();
    System.out.println("AnswerWholeCheck 통과");
  }

  /** 화면 조각을 원본에 끼우는 자리. 모르면 끼우지 않고 다시 묻는다. */
  private static void fronts() {
    // 줄 앞에 * 이 없는 여러 줄 주석은 닫는 줄까지 그대로다.
    String note = "import a from './a'\n/*\n  재고 조회\n*/\nexport function list() {\n  return a()\n}\nexport function clear() {\n  return a(0)\n}\n";
    merged("f.js", note, "export function list() {\n  return a() || []\n}", note.replace("return a()\n", "return a() || []\n"));
    merged("f.js", note.replace("*/\n", "*/ // eslint\n"), "export function list() {\n  return a() || []\n}", note.replace("*/\n", "*/ // eslint\n").replace("return a()\n", "return a() || []\n"));
    String doc = "export default {\n  methods: {\n    /**\n     * 재고 조회\n     */\n    async list() {\n      return a()\n    },\n    clear() {\n      return a(0)\n    }\n  }\n}\n";
    merged("f.js", doc, "async list() {\n  return a() || []\n}", doc.replace("return a()\n", "return a() || []\n"));
    // 줄 가운데에서 시작하는 메서드
    String mid = "export default {\n  props: {\n    rows: { default() { return []; } },\n  },\n  methods: {\n    list() {\n      a()\n    },\n  },\n}\n";
    merged("f.js", mid, "props: {\n  rows: { default() { return [1]; } },\n},\nmethods: {\n  list() {\n    b()\n  },\n},", mid.replace("[]", "[1]").replace("a()", "b()"));
    merged("f.js", mid, mid.replace("a()", "b()").replace("    rows", "    // 목록\n    rows").replace("props: {\n    // 목록\n", "props: {\n"), mid.replace("a()", "b()"));
    // 메서드로 쓴 답은 다른 함수 안의 같은 이름 변수와 헷갈리지 않는다.
    String move = "export default {\n  methods: {\n    down() {\n      const move = (e) => {\n        a(e)\n      }\n      on(move)\n    },\n    move(e) {\n      b(e)\n    },\n  },\n}\n";
    merged("f.js", move, "move(e) {\n  c(e)\n}", move.replace("b(e)", "c(e)"));
    asked("f.js", move, "const move = (e) => {\n  c(e)\n}");
    // 주석이 아주 길어도 된다.
    String notes = "import x from 'x'\n" + "//  $('#a').val(b)\n".repeat(5000) + "function A() {\n  return 1\n}\n";
    merged("a.js", notes, "function A() {\n  return 2\n}", notes.replace("return 1", "return 2"));

    // 같은 이름의 지역 변수가 있으면 맨 위의 것이 맞을 때만 바꾼다. 구조 분해로 받은 것은 다른 것이다.
    String two = "<script setup>\nimport { ref } from 'vue'\nconst rows = ref([])\nconst data = ref()\nasync function search() {\n  const rows = await list()\n  const { data } = await get()\n  apply(rows, data)\n}\n</script>\n";
    asked("a.vue", two, "const rows = (await list()) ?? []");
    merged("a.vue", two, "const rows = ref([1])", two.replace("ref([])", "ref([1])"));
    merged("a.vue", two, "const data = ref({})", two.replace("ref()", "ref({})"));
    String react = "export const Search = forwardRef(function Search(props, ref) {\n  const onSearch = () => { props.onSearch(q); };\n  return <a ref={ref} onClick={onSearch} />;\n});\nexport const format = (v) => {\n  return v;\n};\n";
    asked("Search.jsx", react, "const format = (v) => {\n  return v || '';\n};\n\nconst onSearch = () => { props.onSearch(q || ''); };");
    merged("Search.jsx", react, "const format = (v) => {\n  return v || '';\n};\n\nconst trim = (v) => {\n  return v;\n};", react.replace("  return v;\n};\n", "  return v || '';\n};\n\nconst trim = (v) => {\n  return v;\n};\n"));
    // 값 없이 만든 변수도 같은 것이다.
    String bare = "let grid;\nfunction search() {\n  a()\n}\n";
    merged("a.js", bare, "let grid = null;\nfunction search() {\n  b()\n}", bare.replace("grid;", "grid = null;").replace("a()", "b()"));
    asked("a.js", "let a = 1, b = 2\nfunction search() {\n  a = 2\n}\n", "let b = 7");

    // 메서드와 이름이 같은 변수가 안에 있어도 메서드 전체를 바꾼다.
    String text = "<script>\nexport default {\n  computed: {\n    text() {\n      let text = this.template\n      return text\n    },\n    size() {\n      return 1\n    }\n  }\n}\n</script>\n";
    merged("a.vue", text, "text() {\n  let text = this.template || ''\n  return text\n}", text.replace("this.template", "this.template || ''"));

    // import 없이 쓴 script 는 줄여 쓴 것이다. 통째로 쓴 것이면 lang · setup 을 빠뜨려도 남긴다.
    String ts = "<script setup lang=\"ts\">\nimport { ref } from 'vue'\nimport { get } from '@/api'\n\nconst rows = ref([])\nasync function search() {\n  rows.value = await get()\n}\n</script>\n\n<template>\n  <p @click=\"search\">{{ rows }}</p>\n</template>\n";
    String script = ts.substring(0, ts.indexOf("\n<template>")).replace(" lang=\"ts\"", "").replace("await get()", "(await get()) ?? []");
    merged("b.vue", ts, script.replaceAll("import .*\n", ""), ts.replace("await get()", "(await get()) ?? []"));
    merged("b.vue", ts, script, ts.replace("await get()", "(await get()) ?? []"));
    merged("b.vue", ts, script.replace(" setup", ""), ts.replace("await get()", "(await get()) ?? []"));

    // 글꼴을 넣은 style
    String font = "<style>\n@font-face { src: url(data:font/woff2;base64," + "A".repeat(200_000) + ") }\n.a { x: 1 }\n</style>\n";
    long start = System.nanoTime();
    eq(AnswerLoss.of("a.vue", font, font.replace(".a {", ".b {")).toString().contains("빠진 style: .a"), true);
    eq(System.nanoTime() - start < 5_000_000_000L, true);

    // 놓을 자리의 모양과 다르게 쓴 것은 끼우지 않는다.
    String vue = "<template>\n  <a @click=\"search\">{{ total }}</a>\n</template>\n\n<script>\nexport default {\n  data() {\n    return { rows: [] }\n  },\n  computed: {\n    total() {\n      return this.rows.length\n    }\n  },\n  created() {\n    this.search()\n  },\n  methods: {\n    async search() {\n      this.rows = await get()\n    },\n    clear() {\n      this.rows = []\n    }\n  }\n}\n</script>\n";
    String sought = vue.replace("this.rows = await get()", "this.rows = (await get()) || []");
    merged("O.vue", vue, "async search() {\n  this.rows = (await get()) || []\n}", sought);
    merged("O.vue", vue, "search: async function () {\n  this.rows = (await get()) || []\n}", sought.replace("async search()", "search: async function ()"));
    for (String code : List.of("async function search() {\n  this.rows = []\n}", "const search = async () => {\n  this.rows = []\n}")) asked("O.vue", vue, code);
    asked("b.vue", ts, "async search() {\n  rows.value = []\n}");
    String cls = "class Form extends Component {\n  constructor(props) {\n    super(props);\n  }\n\n  load() {\n    a();\n  }\n\n  save() {\n    b();\n  }\n\n  render() {\n    return <a onClick={this.save} />;\n  }\n}\n";
    asked("Form.jsx", cls, "const save = () => {\n  c();\n};");
    asked("Form.jsx", cls, "function save() {\n  c();\n}");
    merged("Form.jsx", cls, "save = () => {\n  c();\n}", cls.replace("save() {\n    b();", "save = () => {\n    c();"));
    String obj = "var Order = {\n    init: function() {\n        a();\n    },\n    search: function() {\n        b();\n    },\n    render: function() {\n        c();\n    }\n};\n";
    asked("order.js", obj, "Order.search = function() {\n    d();\n};");
    merged("order.js", obj, "search: function() {\n    d();\n}", obj.replace("b();", "d();"));

    // 새 메서드는 답이 쓴 블록(methods · computed · 맨 바깥)에 넣는다.
    String mounted = sought.replace("    this.search()\n  },\n", "    this.search()\n  },\n\n  mounted() {\n    this.clear()\n  },\n");
    merged("O.vue", vue, "export default {\n  methods: {\n    async search() {\n      this.rows = (await get()) || []\n    }\n  },\n  mounted() {\n    this.clear()\n  }\n}", mounted);
    merged("O.vue", vue, "mounted() {\n  this.clear()\n},\nasync search() {\n  this.rows = (await get()) || []\n}", mounted);
    String has = vue.replace("rows: [] }", "rows: [], busy: false }").replace("      return this.rows.length\n    }\n", "      return this.rows.length\n    },\n\n    has() {\n      return this.rows.length > 0\n    }\n");
    merged("O.vue", vue, "data() {\n  return { rows: [], busy: false }\n},\ncomputed: {\n  has() {\n    return this.rows.length > 0\n  }\n}", has);
    merged("O.vue", vue, "data() {\n  return { rows: [], busy: false }\n},\nexcel() {\n  a()\n}", vue.replace("rows: [] }", "rows: [], busy: false }").replace("      this.rows = []\n    }\n", "      this.rows = []\n    },\n\n    excel() {\n      a()\n    }\n"));
    asked("O.vue", vue, "computed: {\n  search() {\n    return 1\n  }\n}");

    // 컴포넌트 · setup() 안의 변수를 다시 적은 것은 두 번 넣지 않는다.
    String list = "export default function List() {\n  const columns = [\n    { title: '이름' },\n  ];\n  const [rows, setRows] = useState([]);\n\n  const search = () => {\n    load();\n  };\n\n  return <Table columns={columns} rows={rows} onSearch={search} />;\n}\n";
    String searched = list.replace("load();", "load(1);");
    merged("List.jsx", list, "const [rows, setRows] = useState([]);\n\nconst search = () => {\n  load(1);\n};", searched);
    merged("List.jsx", list, "const columns = [\n  { title: '이름' },\n  { title: '메일' },\n];\n\nconst search = () => {\n  load(1);\n};", searched.replace("'이름' },\n", "'이름' },\n    { title: '메일' },\n"));
    merged("List.jsx", list, "const [rows, setRows] = useState([]);\nconst [busy, setBusy] = useState(false);\n\nconst search = () => {\n  load(1);\n};", searched.replace("useState([]);\n", "useState([]);\n\n  const [busy, setBusy] = useState(false);\n"));
    String use = "export function useOrder() {\n  const rows = ref([])\n  const load = async () => {\n    rows.value = await get()\n  }\n  return { rows, load }\n}\n";
    merged("useOrder.js", use, "const rows = ref([])\n\nconst load = async () => {\n  rows.value = []\n}", use.replace("await get()", "[]"));

    // 다른 파일이라고 적은 코드는 끼우지 않는다.
    String api = "import request from '@/r'\n\nexport function fetchList(p) {\n  return request('/order', p)\n}\n\nexport function remove(no) {\n  return request('/order/' + no)\n}\n";
    AnswerWhole.Source order = front("order.js", api);
    AnswerWhole.Source user = front("user.js", api.replace("order", "user").replace("remove", "drop"));
    String fetch = "export function fetchList(p) {\n  return request('/user', p || {})\n}";
    eq(AnswerWhole.of("```js\n// src/api/user.js\n" + fetch + "\n```", List.of(order), "").after().get(0), null);
    AnswerWhole.Result r = AnswerWhole.of("`src/api/user.js` 에 넣습니다.\n```js\nexport function remove(no) {\n  return request('/user/' + no)\n}\n```", List.of(order, user), "");
    eq(r.after(), java.util.Arrays.asList(null, null));
    eq(r.failed().size(), 1);
    // 코드의 첫 줄에만 파일 이름을 적은 답, 두 파일에 같은 코드를 쓴 답
    r = AnswerWhole.of("```js\n// src/api/user.js\n" + fetch + "\n```", List.of(order, user), "");
    eq(r.failed(), List.of());
    eq(r.after(), java.util.Arrays.asList(null, user.text().replace("'/user', p", "'/user', p || {}")));
    AnswerWhole.Source a = front("A.vue", ts);
    AnswerWhole.Source b = front("B.vue", ts.replace("<p ", "<b ").replace("</p>", "</b>"));
    String same = "```js\nasync function search() {\n  rows.value = []\n}\n```\n";
    String block = "<<<<<<< SEARCH\n  rows.value = await get()\n=======\n  rows.value = []\n>>>>>>> REPLACE\n";
    for (String code : List.of(same, block)) {
      r = AnswerWhole.of("`A.vue`\n" + code + "`B.vue`\n" + code, List.of(a, b), "");
      eq(r.failed(), List.of());
      eq(r.after(), List.of(a.text().replace("await get()", "[]"), b.text().replace("await get()", "[]")));
      // 같은 파일에 되풀이한 것은 한 번만 넣는다.
      eq(AnswerWhole.of("`A.vue`\n" + code + "`A.vue`\n" + code, List.of(a, b), "").failed(), List.of());
    }

    // 뒤의 코드는 앞의 코드를 넣은 글에 끼운다.
    r = AnswerWhole.of("```js\nimport { ref, watch } from 'vue'\nimport day from 'day'\nconst busy = ref(false)\nasync function search() {\n  rows.value = []\n}\n```\n그리고\n```js\nimport { ref, nextTick } from 'vue'\nimport day from 'day'\nconst busy = ref(false)\nconst rows = ref([day()])\n```", List.of(a), "");
    eq(r.failed(), List.of());
    eq(r.after().get(0), ts.replace("import { ref } from 'vue'\n", "import { ref, watch, nextTick } from 'vue'\nimport day from 'day'\n").replace("ref([])\n", "ref([day()])\nconst busy = ref(false)\n\n").replace("await get()", "[]"));

    // 클래스 · 컴포넌트 · 객체를 줄여 썼으면 쓴 것만 바꾼다.
    String saved = cls.replace("b();", "c();");
    merged("Form.jsx", cls, "class Form extends Component {\n  save() {\n    c();\n  }\n}", saved);
    merged("Form.jsx", cls, "class Form extends Component {\n  // ... 기존 코드\n  save() {\n    c();\n  }\n  // ... 기존 코드\n}", saved);
    merged("order.js", obj, "var Order = {\n    // ... 기존 코드\n    search: function() {\n        d();\n    },\n    // ... 기존 코드\n};", obj.replace("b();", "d();"));
    merged("List.jsx", list, "export default function List() {\n  // ... 기존 코드\n  const search = () => {\n    load(1);\n  };\n  // ... 기존 코드\n}", searched);
    asked("List.jsx", list, "const search = () => {\n  busy();\n  // ... 기존 코드\n};");
    merged("O.vue", vue, "<template>\n  <!-- ... 기존 코드 -->\n</template>\n\n" + sought.substring(sought.indexOf("<script>")), sought);
    asked("O.vue", vue, "<template>\n  <!-- ... 기존 코드 -->\n  <b>1</b>\n</template>");

    // 파일의 첫 줄부터 썼어도 template 이 없으면 통째로 쓴 답이 아니다.
    String mount = ts.replace("</script>", "onMounted(() => {\n  search()\n})\n</script>");
    asked("M.vue", mount, mount.substring(0, mount.indexOf("\n<template>")).replace("  search()\n})", "  search(1)\n})").replaceAll("const rows = .*\n", ""));
    String store = "const state = {\n  list: []\n}\n\nconst mutations = {\n  SET(state, v) {\n    state.list = v\n  }\n}\n\nexport default { state, mutations }\n";
    merged("store.js", store, "const state = {\n  list: [],\n  total: 0\n}\n\nconst mutations = {\n  SET(state, v) {\n    state.list = v\n  }\n}", store.replace("list: []\n", "list: [],\n  total: 0\n"));
    // 줄여 쓴 것이나 이어지지 않는 줄은 조용히 버리지 않는다.
    asked("M.vue", mount, "async function search() {\n  rows.value = []\n}\n\nsearch(1)");

    // 첫 줄 위에 파일 이름 · 새 import 를 더 썼거나 차례를 바꾼, 통째로 쓴 답
    merged("O.vue", vue, "<!-- O.vue -->\n" + sought, sought);
    merged("O.vue", vue, sought.substring(sought.indexOf("<script>")) + "\n" + sought.substring(0, sought.indexOf("\n<script>")), sought);
    String router = "import Vue from 'vue'\nimport Router from 'vue-router'\n\nVue.use(Router)\n\nexport default new Router({\n  routes: [\n    { path: '/', component: Home }\n  ]\n})\n";
    for (String head : List.of("// src/router/index.js\n", "import Order from '@/Order.vue'\n")) {
      r = AnswerWhole.of("```js\n" + head + router.replace("Home }", "Home },\n    { path: '/order', component: Order }") + "```", List.of(front("index.js", router)), "");
      eq(r.failed(), List.of());
      eq(r.pieces().get(0).source(), 0);
      has(r.pieces().get(0).code(), "Vue.use(Router)", "path: '/order'");
    }
    String jsp = "<%@ page contentType=\"text/html\" %>\n<script>\nfunction search() {\n  a();\n}\n</script>\n<form id=\"frm\">\n  <p>1</p>\n</form>\n";
    eq(AnswerWhole.of("```jsp\n<%-- o.jsp --%>\n" + jsp.replace("a();", "b();") + "```", List.of(front("o.jsp", jsp)), "").pieces().get(0).source(), 0);
    asked("o.jsp", jsp, jsp.substring(0, jsp.indexOf("<form")).replace("a();", "b();") + "<!-- ... 기존 코드 -->");
    round3();
  }

  private static final String ORDERS = "<template>\n  <div>\n    <el-input v-model=\"cond.custNm\" />\n    <el-button @click=\"search\">조회</el-button>\n    <el-table :data=\"rows\">\n      <el-table-column prop=\"orderNo\" />\n    </el-table>\n    <order-popup ref=\"popup\" />\n  </div>\n</template>\n\n<script>\nimport { fetchOrders, saveOrder } from '@/api/order'\nimport OrderPopup from './OrderPopup.vue'\n\nexport default {\n  name: 'OrderList',\n  components: { OrderPopup },\n  data() {\n    return {\n      cond: { custNm: '' },\n      rows: []\n    }\n  },\n  methods: {\n    // 조회\n    async search() {\n      const res = await fetchOrders(this.cond)\n      this.rows = res.data\n    },\n    async save(row) {\n      await saveOrder(row)\n      this.$message.success('저장되었습니다.')\n      this.search()\n    }\n  }\n}\n</script>\n";
  private static final String API = "import request from '@/utils/request'\n\nexport function fetchOrders(params) {\n  return request.get('/order/list', { params })\n}\n\nexport function saveOrder(data) {\n  return request.post('/order/save', data)\n}\n";
  private static final String STOCK = "<script setup>\nimport { ref, onMounted } from 'vue'\nimport { fetchStock } from '@/api/stock'\n\nconst rows = ref([])\nasync function search() {\n  rows.value = await fetchStock()\n}\nonMounted(() => {\n  search()\n})\n</script>\n\n<template>\n  <p @click=\"search\">{{ rows }}</p>\n</template>\n";
  private static final String USERS = "import React, { useEffect, useState } from 'react';\n\nexport default function UserList({ deptCd }) {\n  const [rows, setRows] = useState([]);\n\n  const load = async () => {\n    setRows(await list(deptCd));\n  };\n\n  useEffect(() => {\n    load();\n  }, [deptCd]);\n\n  return <ul>{rows.length}</ul>;\n}\n";

  private static void round3() {
    AnswerWhole.Source orders = front("OrderList.vue", ORDERS), api = front("order.js", API);
    String search = "async search() {\n  this.rows = (await fetchOrders(this.cond)).data || []\n}";
    String searched = ORDERS.replace("      const res = await fetchOrders(this.cond)\n      this.rows = res.data\n", "      this.rows = (await fetchOrders(this.cond)).data || []\n");

    // 「기존 로직」 「생략」 「...」 으로 본문을 줄였으면 넣지 않는다. 코드의 설명인 주석은 넣는다.
    for (String note : List.of("// 기존 로직", "// 기존 조회 로직", "// 나머지 코드", "// (생략)", "// 중략", "// existing code", "// rest of the code", "// 기존 로직은 그대로 둡니다", "/* 기존 로직 */", "...", "…")) asked("OrderList.vue", ORDERS, "async save(row) {\n  if (!row.orderNo) return\n  " + note + "\n}");
    String state = "const state = {\n  list: [],\n  total: 0\n}\n\nexport default { state }\n";
    asked("store.js", state, "const state = {\n  // 기존 상태\n  loading: false\n}");
    merged("store.js", state, "const state = {\n  // 기존 목록\n  list: [],\n  total: 0,\n  loading: false\n}", state.replace("  list: [],\n  total: 0\n", "  // 기존 목록\n  list: [],\n  total: 0,\n  loading: false\n"));
    String kept = "async save(row) {\n  // 기존 데이터\n  const old = this.rows.find(r => r.orderNo === row.orderNo)\n  if (!old) return\n  await saveOrder({ ...old, ...row })\n}";
    merged("OrderList.vue", ORDERS, kept, ORDERS.replaceAll("(?s)async save.*?\n    }", java.util.regex.Matcher.quoteReplacement(kept.replace("\n", "\n    "))));

    // import 만 적은 코드는 그 답이 고친 파일에 넣는다.
    AnswerWhole.Result r = AnswerWhole.of("```js\nimport dayjs from 'dayjs'\n```\n```js\nasync search() {\n  this.rows = (await fetchOrders({ dt: dayjs() })).data\n}\n```", List.of(orders, api), "");
    has(r.after().get(0), "import dayjs from 'dayjs'\n", "dt: dayjs()");
    eq(List.of(r.failed(), r.lost()), List.of(List.of(), List.of()));
    eq(r.after().get(1), null);

    // 설명에 나온 다른 파일 이름은 넣을 파일을 바꾸지 않는다. 고칠 파일이라고 했으면 그 파일에만 넣는다.
    for (String told : List.of("order 목록이 비었을 때를 처리합니다.", "`order.js` 의 fetchOrders 를 그대로 씁니다. 조회 메서드만 바꿉니다.", "`order.js` 는 고칠 것이 없습니다.\n\n화면의 조회만 바꿉니다.", "`order.js` 의 `fetchOrders` 를 부르도록 조회를 고칩니다.")) {
      r = AnswerWhole.of(told + "\n```js\n" + search + "\n```", List.of(orders, api), "");
      eq(r.after(), java.util.Arrays.asList(searched, null));
      eq(r.failed(), List.of());
    }
    String popup = "async save(row) {\n  this.$emit('saved', row)\n  this.visible = false\n}\n```";
    for (String told : List.of("`OrderPopup.vue` 의 저장 메서드를 고칩니다.\n```js\n", "### 1. OrderPopup.vue 수정\n\n```js\n", "**OrderPopup.vue (자식 컴포넌트)**\n\n```js\n", "저장을 고칩니다.\n```js:src/views/OrderPopup.vue\n", "저장을 고칩니다.\n```js title=\"OrderPopup.vue\"\n", "저장을 고칩니다.\n```js\n// OrderPopup.vue 의 methods\n")) {
      r = AnswerWhole.of(told + popup, List.of(orders), "");
      eq(r.after().get(0), null);
      eq(r.failed().size(), 1);
    }

    // 통째로 고친 답에서 빠진 onMounted · useEffect · components 를 알린다. 다 있으면 조용하다.
    lost("StockList.vue", STOCK, STOCK.replace("await fetchStock()", "(await fetchStock()) ?? []").replace("onMounted(() => {\n  search()\n})\n", ""), "빠진 문장 · 옵션: onMounted");
    lost("StockList.vue", STOCK, STOCK.replace("await fetchStock()", "(await fetchStock()) ?? []").replace("onMounted(() => {\n  search()\n})", "onMounted(search)"), null);
    lost("UserList.jsx", USERS, USERS.replaceAll("(?s)  useEffect\\(.*?;\n  }.*?\n\n", "").replace("rows.length", "rows.length || 0"), "빠진 문장 · 옵션: useEffect");
    lost("UserList.jsx", USERS, USERS.replace("rows.length", "rows.length || 0"), null);
    lost("OrderList.vue", ORDERS, searched.replace("  components: { OrderPopup },\n", ""), "빠진 문장 · 옵션: components");
    lost("OrderList.vue", ORDERS, searched, null);
    String page = "<%@ page contentType=\"text/html\" %>\n<script>\n$(function() {\n  fn_search();\n});\nfunction fn_search() {\n  a();\n}\n</script>\n<p>1</p>\n";
    lost("o.jsp", page, page.replace("a();", "b();").replaceAll("(?s)\\$\\(function.*?\\}\\);\n", ""), "빠진 문장 · 옵션: $(document).ready");
    lost("o.jsp", page, page.replace("a();", "b();").replace("$(function() {", "$(document).ready(() => {"), null);

    // 새 태그만 적은 template 으로 화면을 덮지 않는다.
    String excel = "excel() {\n  location.href = '/excel'\n}";
    asked("OrderList.vue", ORDERS, "<template>\n  <el-button @click=\"excel\">엑셀</el-button>\n</template>\n\n<script>\nexport default {\n  methods: {\n    " + excel.replace("\n", "\n    ") + "\n  }\n}\n</script>");
    asked("OrderList.vue", ORDERS, "<template>\n  <div>\n    <el-button @click=\"search\">조회</el-button>\n    <!-- 기존 테이블 -->\n  </div>\n</template>");

    // 「수정」 주석은 원본의 주석을 대신하지 않는다.
    merged("OrderList.vue", ORDERS, "// 수정: 빈 목록 처리\n" + search, searched);
    merged("OrderList.vue", ORDERS, "// 조회 (수정)\n" + search, searched);

    // 위에서 쓰는 function 을 const 로 바꾸면 만들기 전에 쓰게 된다. 함수 안에서만 쓰면 괜찮다.
    String arrow = "const search = async () => {\n  rows.value = []\n}";
    String above = STOCK.replace("async function search() {\n  rows.value = await fetchStock()\n}\nonMounted(() => {\n  search()\n})\n", "onMounted(search)\nasync function search() {\n  rows.value = await fetchStock()\n}\n");
    asked("StockList.vue", above, arrow);
    merged("StockList.vue", above.replace("(search)", "(() => search())"), arrow, above.replace("(search)", "(() => search())").replace("async function search() {\n  rows.value = await fetchStock()\n}", arrow));

    // 파일 끝의 함수를 지우라고 했으면 지우고 알린다. 무엇을 지우라는지 모르면 다시 묻는다.
    String cut = API.substring(0, API.indexOf("\nexport function saveOrder"));
    r = AnswerWhole.of("```js\n" + cut + "```", List.of(api), "saveOrder 함수 삭제해줘");
    eq(r.pieces().get(0).code().strip(), cut.strip());
    eq(r.lost(), List.of("없어진 메서드: saveOrder"));
    eq(AnswerWhole.of("```js\n" + cut.replace("get(", "post(") + "```", List.of(api), "저장 함수 지워줘").failed().size(), 1);
    eq(AnswerWhole.of("```js\n" + cut.replace("get(", "post(") + "```", List.of(api), "조회를 post 로 바꿔줘").after().get(0), API.replace("get(", "post("));
    eq(AnswerWhole.of("```js\n" + cut.replace("get(", "post(") + "```", List.of(api), "삭제 버튼 추가해줘").failed(), List.of());

    // 새 함수만 적은 답은 넣을 자리가 하나뿐이면 그 자리의 마지막 함수 뒤에 넣는다.
    merged("OrderList.vue", ORDERS, excel, ORDERS.replace("      this.search()\n    }\n", "      this.search()\n    },\n\n    " + excel.replace("\n", "\n    ") + "\n"));
    String remove = "export function deleteOrder(no) {\n  return request.delete('/order/' + no)\n}";
    merged("order.js", API, remove, API + "\n" + remove + "\n");
    String reset = "const reset = () => {\n  rows.value = []\n}";
    merged("StockList.vue", STOCK, reset, STOCK.replace("fetchStock()\n}\n", "fetchStock()\n}\n\n" + reset + "\n"));
    String clear = "const clear = () => {\n  setRows([]);\n};";
    merged("UserList.jsx", USERS, clear, USERS.replace("(deptCd));\n  };\n", "(deptCd));\n  };\n\n  " + clear.replace("\n", "\n  ") + "\n"));
    String jsp = "<%@ page contentType=\"text/html\" %>\n<script src=\"/a.js\"></script>\n<script>\nfunction search() {\n  a();\n}\n</script>\n<p>1</p>\n";
    merged("o.jsp", jsp, "function fn_excel() {\n  b();\n}", jsp.replace("  a();\n}\n", "  a();\n}\n\nfunction fn_excel() {\n  b();\n}\n"));
    r = AnswerWhole.of("`order.js` 에 추가합니다.\n```js\n" + remove + "\n```", List.of(orders, api), "");
    eq(r.after(), java.util.Arrays.asList(null, API + "\n" + remove + "\n"));

    // 자리를 하나로 정할 수 없으면 넣지 않고 다시 묻는다.
    asked("OrderList.vue", ORDERS, remove);
    asked("OrderList.vue", ORDERS, "hasRows() {\n  return this.rows.length > 0\n}");
    asked("OrderList.vue", ORDERS, "function excel() {\n  a()\n}");
    asked("Two.jsx", USERS + "\nexport function UserItem({ row }) {\n  return <li>{row.nm}</li>;\n}\n", clear);
    asked("order.js", API, "export function saveOrders(data) {\n  return request.post('/order/save', data)\n}");
    asked("o.jsp", jsp.replace("  a();\n}\n", "  a();\n}\n<c:if test=\"${y}\">\nb();\n</c:if>\n"), "function fn_excel() {\n  b();\n}");
    asked("S.vue", "<script>\nexport default {\n  setup() {\n    const load = () => {\n      a()\n    }\n    return { load }\n  }\n}\n</script>\n", "const reset = () => {\n  b()\n}");
    for (String told : List.of("", "사용 예시입니다.")) {
      r = AnswerWhole.of(told + "\n```js\n" + reset + "\n```", told.isEmpty() ? List.of(front("StockList.vue", STOCK), api) : List.of(front("StockList.vue", STOCK)), "");
      eq(r.after().get(0), null);
      eq(r.failed().size(), 1);
    }
  }

  /** 화면이 여럿이어도 template 블록은 그 줄이 남아 있는 화면에, 새 함수는 같은 화면에 넣는다. */
  private static void nearest() {
    String list = "<template>\n  <div class=\"order\">\n    <base-grid :rows=\"rows\" row-key=\"orderNo\" />\n  </div>\n</template>\n\n<script setup>\nimport { ref, onMounted } from 'vue'\n\nconst rows = ref([])\n\nasync function search() {\n  rows.value = await load()\n}\n\nonMounted(search)\n</script>\n";
    String grid = "<template>\n  <table>\n    <slot />\n  </table>\n</template>\n\n<script setup>\ndefineProps(['rows'])\n</script>\n";
    String answer = "```vue\n" + list.substring(0, list.indexOf("\n\n<script")).replace("    <base-grid", "    <button @click=\"excel\">엑셀</button>\n    <base-grid") + "\n```\n\n```js\nfunction excel() {\n  window.open('/orders/excel')\n}\n```";
    for (List<AnswerWhole.Source> src : List.of(List.of(front("OrderList.vue", list), front("BaseGrid.vue", grid)), List.of(front("BaseGrid.vue", grid), front("OrderList.vue", list)))) {
      AnswerWhole.Result r = AnswerWhole.of(answer, src, "엑셀 버튼 추가해줘");
      eq(r.failed(), List.of());
      has(r.after().get(src.get(0).name().equals("OrderList.vue") ? 0 : 1), "<button @click=\"excel\">", "function excel() {", "onMounted(search)");
    }
    // 어느 화면의 줄도 남아 있지 않으면 되묻는다.
    eq(AnswerWhole.of("```vue\n<template>\n  <p>안내</p>\n</template>\n```", List.of(front("OrderList.vue", list), front("BaseGrid.vue", grid)), "").failed().size(), 1);
  }

  /** 통째로 쓴 답의 빠진 것이 want 하나인가. want 가 null 이면 없어야 한다. */
  private static void lost(String name, String text, String code, String want) {
    AnswerWhole.Result r = AnswerWhole.of("```" + name.substring(name.lastIndexOf('.') + 1) + "\n" + code + "```", List.of(front(name, text)), "");
    eq(r.failed(), List.of());
    eq(r.lost(), want == null ? List.of() : List.of(want));
  }

  private static AnswerWhole.Source front(String name, String text) { return new AnswerWhole.Source(name, "/p/src/api/" + name, text, false); }

  private static void merged(String name, String text, String code, String want) {
    AnswerWhole.Result r = AnswerWhole.of("```js\n" + code + "\n```", List.of(front(name, text)), "");
    eq(r.after().get(0), want);
    eq(r.failed(), List.of());
  }

  private static void asked(String name, String text, String code) {
    AnswerWhole.Result r = AnswerWhole.of("```js\n" + code + "\n```", List.of(front(name, text)), "");
    eq(r.after().get(0), null);
    eq(r.failed().size(), 1);
  }

  private static void eq(Object got, Object want) { if (!java.util.Objects.equals(got, want)) throw new AssertionError("got=" + got + "\nwant=" + want); }

  private static void has(String text, String... parts) { for (String p : new ArrayList<>(List.of(parts))) if (!text.contains(p)) throw new AssertionError("없음: " + p + "\n---\n" + text); }

  private static void hasNot(String text, String... parts) { for (String p : parts) if (text.contains(p)) throw new AssertionError("있음: " + p + "\n---\n" + text); }
}
