package ei.db.mybatis;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.IntStream;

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

  /** 앞에서 넣은 묶음을 또 쓴 답. */
  private static void repeated() {
    String block = "<<<<<<< SEARCH\n  a();\n=======\n  a();\n  b();\n>>>>>>> REPLACE";
    String was = "class A {\n  void x() {\n  a();\n  }\n}\n";
    String now = "class A {\n  void x() {\n  a();\n  b();\n  }\n}\n";
    eq(repeated("A.java\n" + block + "\n끝", was, now), "A.java\n\n끝");
    // 같은 줄이 다른 메서드나 다른 파일에도 있으면 거기 넣을 것일 수 있다.
    String y = "  void y() {\n  a();\n  }\n}\n";
    eq(repeated(block, was.replaceAll("}\n$", y), now.replaceAll("}\n$", y)), block);
    eq(repeated(block, was, now, file("B.java", was)), block);
    eq(repeated("B.java\n" + block, was, now, file("B.java", was)), "B.java\n" + block);
    eq(repeated("B 의 x\n" + block, was, now, file("B.java", was)), "B 의 x\n" + block);
    eq(repeated("`A.java` 의 `x`\n" + block, was, now, file("B.java", was)), "`A.java` 의 `x`\n");
    // 아직 넣지 않았거나, 원래 있던 줄이다.
    eq(repeated(block, was, was), block);
    eq(repeated(block, now, now), block);
    // 고친 묶음을 그대로 또 쓰면 SEARCH 는 이제 없다.
    String change = "<<<<<<< SEARCH\n  a();\n=======\n  c();\n>>>>>>> REPLACE";
    eq(repeated(change, was, was.replace("a()", "c()")), "");

    // 쿼리마다 본다: 빈칸만 다른 쿼리에 아직 안 넣은 것은 두고, 원본의 다른 쿼리에 같은 줄이 있었어도 이미 넣은 것은 뺀다.
    String add = "<<<<<<< SEARCH\n  WHERE 1 = 1\n=======\n  WHERE 1 = 1\n  AND USE_YN = 'Y'\n>>>>>>> REPLACE";
    String two = "<mapper namespace=\"a.M\">\n<select id=\"selectList\">\n  SELECT A FROM T\n  WHERE 1 = 1%s\n</select>\n<select id=\"selectCount\">\n  SELECT COUNT(*) FROM T\n  WHERE 1%s=  1%s\n</select>\n</mapper>\n";
    String yes = "\n  AND USE_YN = 'Y'";
    String count = "`A.xml` 의 `selectCount`: 조건을 더한다.\n" + add;
    for (String told : List.of(count, add)) eq(AnswerWhole.unrepeated(told, two.formatted("", "  ", ""), xml(two.formatted(yes, "  ", "")), List.of(xml(two.formatted(yes, "  ", "")))), told);
    String had = two.replace("1%s=  1%s", "1 = 1%s");
    eq(AnswerWhole.unrepeated(count, had.formatted(yes, ""), xml(had.formatted(yes, yes)), List.of(xml(had.formatted(yes, yes)))), "`A.xml` 의 `selectCount`: 조건을 더한다.\n");

    // 넣지 못한 묶음: 말한 파일에 들어 있을 때만 넣은 것이고, 지우는 묶음은 줄이 없어졌으면 넣은 것이다.
    eq(AnswerWhole.put(block, "`A.java` 의 `x`", was, file("A.java", now)), true);
    eq(AnswerWhole.put(block, "`B.java` 의 `x`", was, file("A.java", now)), false);
    eq(AnswerWhole.told("가\n" + change + "\n나\n" + block, block).strip(), "나");
    String drop = "<<<<<<< SEARCH\n  a();\n=======\n>>>>>>> REPLACE";
    eq(AnswerWhole.put(drop, "", was, file("A.java", was.replace("  a();\n", ""))), true);
    eq(AnswerWhole.put(drop, "", was, file("A.java", was)), false);
  }

  private static AnswerWhole.Source xml(String text) { return file("A.xml", text); }

  private static String repeated(String answer, String was, String now, AnswerWhole.Source... more) {
    List<AnswerWhole.Source> all = new ArrayList<>(List.of(file("A.java", now)));
    all.addAll(List.of(more));
    return AnswerWhole.unrepeated(answer, was, file("A.java", now), all);
  }

  public static void main(String[] args) {
    // 조각이 원본에서 처음 달라지는 줄. 들여쓰기가 달라도 찾고, 새 조각 · 못 찾은 조각은 0.
    eq(AnswerWhole.changed("a\nb\n  void f() {\n    x();\n  }\n", new AnswerWhole.Piece("void f() {\n  y();\n}", "void f() {\n  x();\n}", 0)), 4);
    eq(AnswerWhole.changed("a\nb\n", new AnswerWhole.Piece("void g() {}", null, 0)), 0);
    eq(AnswerWhole.changed("a\nb\n", new AnswerWhole.Piece("c", "zz", 0)), 0);
    String svc = "package a.b;\nimport java.util.List;\npublic class S {\n  List<String> all() { return List.of(); }\n}\n";
    eq(AnswerLoss.unimported(svc, svc.replace("return List.of();", "Optional<Project> p = find(); Map.Entry<String, Long> e = null; String s = StringUtils.trim(\"Abc\"); // Zebra\n return List.of();")), List.of("Optional", "Project", "Map", "StringUtils"));
    eq(AnswerLoss.unimported(svc, svc.replace("import java.util.List;", "import java.util.*;").replace("return List.of();", "Optional<Integer> p = null; Thread t; return List.of();")), List.of());
    eq(AnswerLoss.unimported(svc, svc.replace("import java.util.List;", "import java.util.List;\nimport c.d.*;").replace("return List.of();", "Other o; return List.of();")), List.of());

    losses();
    // 앞 답에서 넣은 것을 스스로 뺀 것은 짚지 않고, 원본에 있던 것이 같이 빠졌으면 그것만 짚는다. 깨진 것은 늘 짚는다.
    eq(AnswerLoss.real(List.of("A.java 빠진 주석: 내 메모"), List.of(), Set.of()), List.of());
    eq(AnswerLoss.real(List.of("A.java 빠진 주석: 내 메모, 재고 확인", "A.java 빠진 예외 처리: catch"), List.of("A.java 빠진 주석: 재고 확인", "B.java 빠진 예외 처리: catch"), Set.of()), List.of("A.java 빠진 주석: 재고 확인"));
    eq(AnswerLoss.real(List.of("A.xml XML 에러: 태그"), List.of(), Set.of()), List.of("A.xml XML 에러: 태그"));
    eq(AnswerLoss.real(List.of("A.xml 빠진 주석: 내 메모"), List.of("A.xml XML 에러: 태그", "B.xml XML 에러: 속성"), Set.of("B.xml XML 에러: 속성")), List.of("A.xml XML 에러: 태그"));
    freeze();
    nearest();
    AnswerWhole.Source file = new AnswerWhole.Source("StockMapper.xml", "/p/StockMapper.xml", MAPPER, false);

    // 바꿀 곳만 적은 답은 완성된 쿼리가 된다. 같은 줄이 두 쿼리에 있으면 말한 쿼리를 고친다.
    same();
    AnswerWhole.Result r = AnswerWhole.of(FIX, List.of(file), "selectStockList 속도 개선해줘");
    eq(r.failed(), List.of());
    eq(r.lost(), List.of());
    eq(r.pieces().size(), 1);
    has(r.text(), "범위 비교로 바꿉니다.", "### StockMapper.xml\n\n`selectStockList · 17줄`\n```xml\n<select id=\"selectStockList\"", "ELSE '' END AS HOLD_NM   /* 보류 여부 */", "<!-- 공장을 고른 때만 -->", "TO_DATE(#{toDt}, 'YYYYMMDD') + 1\n</select>\n```");
    hasNot(r.text(), "SEARCH", "REPLACE", "=======");
    eq(r.after().get(0).equals(MAPPER.replaceFirst("SUBSTR\\(s.IN_DTM, 1, 8\\) <!\\[CDATA\\[<=]]> #\\{toDt}", "s.IN_DTM <![CDATA[<]]> TO_DATE(#{toDt}, 'YYYYMMDD') + 1")), true);
    // AI 가 묶음 위에 적은 파일 이름은 두 번 보이지 않는다.
    AnswerWhole.Result once = AnswerWhole.of("바꿉니다.\n\n`view/Stock.vue`\n\n```js\n<<<<<<< SEARCH\nconst busy = ref(false)\n=======\nconst busy = ref(true)\n>>>>>>> REPLACE\n```", List.of(new AnswerWhole.Source("Stock.vue", "/p/view/Stock.vue", VUE, false)), "고쳐줘");
    eq(once.text().split("Stock\\.vue", -1).length, 2);
    has(once.text(), "바꿉니다.\n\n### Stock.vue (");
    // 묶음 위에 적은 설명은 그 파일의 제목 아래로 옮겨, 설명과 코드가 떨어지지 않는다.
    AnswerWhole.Result grouped = AnswerWhole.of("## 고칠 곳\n- view/Stock.vue\n\n`view/Stock.vue` 의 `busy`: 처음부터 켠다.\n\n```js\n<<<<<<< SEARCH\nconst busy = ref(false)\n=======\nconst busy = ref(true)\n>>>>>>> REPLACE\n```", List.of(new AnswerWhole.Source("Stock.vue", "/p/view/Stock.vue", VUE, false)), "고쳐줘");
    has(grouped.text(), "- view/Stock.vue", "### Stock.vue\n- `busy`: 처음부터 켠다. (");
    if (Pattern.compile("(?m)^`\\d+줄`$").matcher(grouped.text()).find()) throw new AssertionError("줄 번호만 따로 떨어진 줄\n" + grouped.text());
    hasNot(grouped.text(), "의 `busy`");
    shaped();
    named();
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
      has(all, "XML 에러: AND SUBSTR(s.IN_DTM, 1, 8) <= #{toDt}", "<if test=\"plantCd != null and plantCd != ''\">", "빠진 조건: s.PLANT_CD = #{plantCd}", "빠진 칼럼 · 테이블: STOCK_NO", "HOLD_NM (CASE WHEN s.HOLD_YN = 'Y' THEN '보류' ELSE '' END AS HOLD_NM → ",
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
    has(AnswerLoss.of("a.xml", "<mapper>" + "<select id=\"a\">SELECT 1</select></mapper>", "<mapper><select id=\"a\">SELECT 1</select><select id=\"a\">SELECT 2</select><sql id=\"a\">1</sql></mapper>").toString(), "하나만 남긴다: a]");
    eq(AnswerLoss.of("a.xml", "<mapper><select id=\"a\" databaseId=\"o\">SELECT 1</select></mapper>", "<mapper><select id=\"a\" databaseId=\"o\">SELECT 1</select><select id=\"a\" databaseId=\"m\">SELECT 1</select></mapper>"), List.of());
    repeated();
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
    has(r.text(), "### StockService.java\n\n`list · 14줄`\n```java\n/** 재고 목록. */\n@Transactional(readOnly = true)\npublic List<StockDto> list(", "    // 공장은 필수다".substring(2), "return list == null ? List.of() : list;\n}\n```");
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
    eq(AnswerWhole.of("```vue\n<style>\n.d { x: 1 }\n</style>\n```", List.of(page5), "").after().get(0), setup.replace("</style>", "\n.d { x: 1 }\n</style>"));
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
    omissions();
    backend();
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
    eq(r.after().get(0), null);
    has(r.after().get(1), "export function drop(no) {", "export function remove(no) {\n  return request('/user/' + no)\n}");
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
    merged("M.vue", mount, mount.substring(0, mount.indexOf("\n<template>")).replace("  search()\n})", "  search(1)\n})").replaceAll("const rows = .*\n", ""), mount.replace("  search()\n})", "  search(1)\n})"));
    String store = "const state = {\n  list: []\n}\n\nconst mutations = {\n  SET(state, v) {\n    state.list = v\n  }\n}\n\nexport default { state, mutations }\n";
    merged("store.js", store, "const state = {\n  list: [],\n  total: 0\n}\n\nconst mutations = {\n  SET(state, v) {\n    state.list = v\n  }\n}", store.replace("list: []\n", "list: [],\n  total: 0\n"));
    // 줄여 쓴 것이나 이어지지 않는 줄은 조용히 버리지 않는다.
    asked("M.vue", mount, "async function search() {\n  rows.value = []\n}\n\nsearch(1)");

    // 첫 줄 위에 파일 이름 · 새 import 를 더 썼거나 차례를 바꾼, 통째로 쓴 답
    merged("O.vue", vue, "<!-- O.vue -->\n" + sought, sought);
    merged("O.vue", vue, sought.substring(sought.indexOf("<script>")) + "\n" + sought.substring(0, sought.indexOf("\n<script>")), sought);
    String router = "import Vue from 'vue'\nimport Router from 'vue-router'\n\nVue.use(Router)\n\nexport default new Router({\n  routes: [\n    { path: '/', component: Home }\n  ]\n})\n";
    for (String head : List.of("// src/router/index.js\n", "import Order from '@/Order.vue'\n")) {
      r = AnswerWhole.of("```js\n" + head + router.replace("Home }", "Home },\n    { path: '/order', component: Order }") + "```", List.of(new AnswerWhole.Source("index.js", "/p/src/router/index.js", router, false)), "");
      eq(r.failed(), List.of());
      eq(r.pieces().get(0).source(), 0);
      has(r.pieces().get(0).code(), "Vue.use(Router)", "path: '/order'");
    }
    String jsp = "<%@ page contentType=\"text/html\" %>\n<script>\nfunction search() {\n  a();\n}\n</script>\n<form id=\"frm\">\n  <p>1</p>\n</form>\n";
    eq(AnswerWhole.of("```jsp\n<%-- o.jsp --%>\n" + jsp.replace("a();", "b();") + "```", List.of(front("o.jsp", jsp)), "").pieces().get(0).source(), 0);
    asked("o.jsp", jsp, jsp.substring(0, jsp.indexOf("<form")).replace("a();", "b();") + "<!-- ... 기존 코드 -->");
    round3();
    round4();
    everyday();
    fragments();
    exact();
    aimed();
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
    // 지운다고 말했거나 새 파일로 옮긴 것은 빠진 것이 아니다. 그 안의 것을 지운다는 말은 아니다.
    String still = STOCK.replace("onMounted(() => {\n  search()\n})\n", "");
    for (String told : List.of("`onMounted` 를 지우면 됩니다.", "onMounted 는 필요 없어 제거했습니다.")) eq(AnswerLoss.of("StockList.vue", STOCK, still, told, Set.of()).stream().filter(l -> l.startsWith("빠진 문장")).toList(), List.of());
    for (String told : List.of("", "onMounted 에서 로딩 표시를 제거합니다.", "onMounted 는 지우지 마세요.")) has(AnswerLoss.of("StockList.vue", STOCK, still, told, Set.of()).toString(), "빠진 문장 · 옵션: onMounted");
    eq(AnswerLoss.of("StockList.vue", STOCK, still, "", Set.of("import { onMounted } from 'vue'\n\nexport function useStock() {\n  onMounted(() => {\n    search()\n  })\n}\n")).stream().filter(l -> l.startsWith("빠진 문장")).toList(), List.of());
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
    eq(AnswerWhole.of("`saveOrder` 의 이름을 바꿉니다.\n```js\nexport function saveOrders(data) {\n  return request.post('/order/save', data)\n}\n```", List.of(api), "").after().get(0), API.replace("saveOrder(", "saveOrders("));
    asked("o.jsp", jsp.replace("  a();\n}\n", "  a();\n}\n<c:if test=\"${y}\">\nb();\n</c:if>\n"), "function fn_excel() {\n  b();\n}");
    asked("S.vue", "<script>\nexport default {\n  setup() {\n    const load = () => {\n      a()\n    }\n    return { load }\n  }\n}\n</script>\n", "const reset = () => {\n  b()\n}");
    asks("사용 예시입니다.\n```js\n" + reset + "\n```", List.of(front("StockList.vue", STOCK)));
    asks("```js\nfunction print() {\n  window.print()\n}\n```", List.of(front("StockList.vue", STOCK), api));
    // this 를 쓰는 새 메서드는 하나뿐인 뷰 화면의 것이다.
    has(AnswerWhole.of("함수를 추가합니다.\n```js\nopenEmp() {\n  this.$refs.emp.open()\n}\n```", List.of(api, orders), "").after().get(1), "    openEmp() {\n      this.$refs.emp.open()\n    }");
    // 쓰는 이름이 한 파일에만 있으면 그 파일의 것이다.
    has(AnswerWhole.of("```js\n" + reset + "\n```", List.of(front("StockList.vue", STOCK), api), "").after().get(0), reset);
  }

  /** 파일은 코드로 먼저 정하고, 새 함수 · 값은 실행되는 자리에 넣는다. */
  private static void round4() {
    AnswerWhole.Source orders = front("OrderList.vue", ORDERS), api = front("order.js", API);
    String form = "<template>\n  <el-dialog :visible.sync=\"visible\"></el-dialog>\n</template>\n\n<script>\nexport default {\n  name: 'OrderPopup',\n  methods: {\n    open(row) {\n      this.row = row\n      this.visible = true\n    }\n  }\n}\n</script>\n";
    AnswerWhole.Source popup = front("OrderPopup.vue", form);
    String search = "async search() {\n  this.rows = (await fetchOrders(this.cond)).data || []\n}";
    String searched = ORDERS.replace("      const res = await fetchOrders(this.cond)\n      this.rows = res.data\n", "      this.rows = (await fetchOrders(this.cond)).data || []\n");

    // 함수가 있는 파일에 넣는다. 부르는 쪽 · 받는 쪽으로 글에 나온 파일에는 넣지 않는다.
    for (String told : List.of("`OrderPopup.vue` 가 닫힐 때 부르는 메서드를 고칩니다.", "조회 메서드를 고칩니다. `OrderPopup.vue` 에서 저장하면 다시 부릅니다.", "`OrderPopup.vue` 수정은 필요 없습니다.", "`order.js` 가 null 을 돌려주면 에러가 납니다.", "`OrderList.vue` 를 고칩니다. `order.js` 에서 이 함수를 부릅니다.",
        "`OrderPopup.vue` 에서 emit 한 이벤트를 `OrderList.vue` 에서 받도록 수정합니다.", "`order.js` 의 함수를 `OrderList.vue` 에서 호출하도록 수정합니다.", "2. `OrderPopup.vue` 의 이벤트를 `OrderList.vue` 에서 받습니다.")) {
      AnswerWhole.Result r = AnswerWhole.of(told + "\n\n```js\n" + search + "\n```", List.of(popup, orders, api), "");
      eq(r.after(), java.util.Arrays.asList(null, searched, null));
      eq(r.failed(), List.of());
    }
    // 다른 파일의 함수를 조금 고친 것인데 파일 이름이 다르면 다시 묻는다. 그 파일도 글에 나오면 적은 대로 넣는다.
    String save = "    async save(row) {\n      const no = row.orderNo\n      if (!no) return\n      await saveOrder({ ...row, no })\n      this.$message.success('저장되었습니다.')\n    }\n";
    AnswerWhole.Source saves = front("OrderPopup.vue", form.replace("    open(row) {", save.replace("    }\n", "    },\n") + "    open(row) {")), list = front("OrderList.vue", ORDERS.replace("      this.$message.success('저장되었습니다.')\n", ""));
    String same = "```js\n" + save.replace("if (!no) return", "if (!no) return false").replaceAll("(?m)^    ", "") + "```";
    asks("`OrderList.vue` 의 저장을 고칩니다.\n\n" + same, List.of(saves, list));
    has(AnswerWhole.of("`OrderList.vue` 의 저장도 `OrderPopup.vue` 와 같게 고칩니다.\n\n" + same, List.of(saves, list), "").after().get(1), "if (!no) return false");

    // 한 블록만 들어갔으면 넣지 못한 다른 블록을 알린다. 보기로 적은 것은 알리지 않는다.
    AnswerWhole.Source stock = front("StockList.vue", STOCK);
    String clear = "```js\nasync function search() {\n  rows.value = (await fetchStock()) ?? []\n}\n```\n\n";
    for (String b : List.of("document.title = '재고'", "interface Cond {\n  itemNm: string\n}", "router.beforeEach((to) => check(to))")) {
      AnswerWhole.Result r = AnswerWhole.of(clear + "처음 조회도 바꿉니다.\n\n```js\n" + b + "\n```", List.of(stock), "");
      eq(r.failed().size(), 1);
      has(r.after().get(0), "?? []");
    }
    for (String b : List.of("onMounted(() => {\n  search()\n})", "npm install dayjs")) eq(AnswerWhole.of(clear + "```\n" + b + "\n```", List.of(stock), "").failed(), List.of());
    eq(AnswerWhole.of(clear + "다른 화면에서는 다음과 같이 호출합니다.\n\n```js\nstock.search()\n```", List.of(stock), "").failed(), List.of());

    // 파일 맨 위의 상수 옆에 써도 컴포넌트의 것을 쓰는 함수 · 훅은 컴포넌트 안에 넣는다. 아무것도 안 쓰면 그 옆에 둔다.
    String page = USERS.replace("export default", "const PAGE_SIZE = 20;\n\nexport default");
    String reset = "const handleReset = () => {\n  setRows([]);\n  load();\n};";
    String placed = page.replace("= 20", "= 50").replace("(deptCd));\n  };\n", "(deptCd));\n  };\n\n  " + reset.replace("\n", "\n  ") + "\n");
    merged("UserList.jsx", page, "const PAGE_SIZE = 50;\n\n" + reset, placed);
    merged("UserList.jsx", page, reset + "\n\nconst PAGE_SIZE = 50;", placed);
    merged("UserList.jsx", page, "const PAGE_SIZE = 50;\n\nconst [loading, setLoading] = useState(false);", page.replace("= 20", "= 50").replace("useState([]);\n", "useState([]);\n\n  const [loading, setLoading] = useState(false);\n"));
    // 파라미터로 받은 것을 써도 같다.
    String arrows = page.replace("export default function UserList({ deptCd }) {", "const UserList = ({ deptCd }) => {");
    String print = "const print = () => {\n  window.open('/print?dept=' + deptCd);\n};";
    for (String one : List.of(page, arrows)) merged("UserList.jsx", one, "const PAGE_SIZE = 50;\n\n" + print, one.replace("= 20", "= 50").replace("(deptCd));\n  };\n", "(deptCd));\n  };\n\n  " + print.replace("\n", "\n  ") + "\n"));
    String total = "const total = (list) => {\n  return list.length;\n};";
    merged("UserList.jsx", page, "const PAGE_SIZE = 50;\n\n" + total, page.replace("= 20;", "= 50;\n\n" + total));

    // 여러 줄 주석의 첫 줄만 빠지지 않는다. 한 줄짜리 「수정」 주석은 뺀다.
    for (String note : List.of("/* 수정: 로딩 처리\n * 2026-12-26 */", "/** 추가 조건을 넣어 조회한다.\n *  빈 값이면 전체다.\n */")) {
      AnswerWhole.Result r = AnswerWhole.of("```js\n" + note + "\n" + search + "\n```", List.of(orders), "");
      has(r.after().get(0), note.replace("\n", "\n    ") + "\n    async search() {");
    }

    // 받지 않은 파일 · methods 가 아닌 곳에 넣으라고 한 새 함수는 넣지 않는다. 이 파일에 넣으라고 했으면 넣는다.
    String init = "```js\nreset() {\n  this.form = {}\n}\n```";
    for (String told : List.of("OrderPopup 컴포넌트에 초기화 메서드를 추가합니다.", "### OrderPopup", "filters 에 추가합니다.", "computed 에 추가합니다.")) asks(told + "\n\n" + init, List.of(orders));
    asks("공통 유틸에 날짜 함수를 추가합니다.\n\n```js\nexport function today() {\n  return new Date()\n}\n```", List.of(api));
    for (String told : List.of("OrderList 컴포넌트에 초기화 메서드를 추가합니다.", "### OrderList", "methods 에 추가합니다.", "초기화 메서드를 추가합니다.")) has(AnswerWhole.of(told + "\n\n" + init, List.of(orders), "").after().get(0), "    reset() {\n");

    // 같은 함수를 또 쓴 원래 코드 · 잘못된 예는 먼저 고친 것을 되돌리지 않는다. 그 밖에는 뒤에 쓴 것이 맞다.
    String fixed = "```js\n" + search + "\n```\n\n";
    String was = "async search() {\n  const res = await fetchOrders(this.cond)\n  this.rows = res.data\n}";
    for (String second : List.of("참고로 아래처럼 쓰면 안 됩니다.\n\n```js\nsearch() {\n  this.rows = fetchOrders(this.cond)\n}\n```", "원래 코드는 다음과 같았습니다.\n\n```js\n" + was + "\n```", "```js\n" + was + "\n```")) {
      AnswerWhole.Result r = AnswerWhole.of(fixed + second, List.of(orders), "");
      eq(List.of(r.after().get(0), r.failed()), List.of(searched, List.of()));
    }
    AnswerWhole.Result r = AnswerWhole.of(fixed + "최종 코드입니다.\n\n```js\n" + search.replace("|| []", "?? []") + "\n```", List.of(orders), "");
    eq(List.of(r.after().get(0), r.failed()), List.of(searched.replace("|| []", "?? []"), List.of()));

    // style 의 :deep(…) { 는 함수가 아니다.
    String excel = "function onExcel() {\n  window.open('/excel')\n}";
    for (String rule : List.of(":deep(.el-table)", ".a :deep(.b)", "&:not(.c)", "tr:nth-child(2n)", "@include mobile()")) {
      String deep = STOCK + "\n<style scoped>\n" + rule + " {\n  margin: 0;\n}\n</style>\n";
      merged("StockList.vue", deep, excel, deep.replace("fetchStock()\n}\n", "fetchStock()\n}\n\n" + excel + "\n"));
    }

    // 통째로 쓴 파일은 글이 짚은 파일, 이름이 없으면 줄이 가장 많이 남은 파일과 견준다.
    String edited = ORDERS.replace("      <el-table-column prop=\"orderNo\" />\n", "      <el-table-column prop=\"orderNo\" />\n      <el-table-column prop=\"custNm\" />\n");
    for (String told : List.of("`OrderList.vue`\n\n", "")) {
      r = AnswerWhole.of(told + "```vue\n" + edited + "```", List.of(popup, orders), "칼럼 추가해줘");
      eq(List.of(r.pieces().size(), r.pieces().get(0).source(), r.lost(), r.failed()), List.of(1, 1, List.of(), List.of()));
    }
    r = AnswerWhole.of("### OrderPopup.vue\n\n```vue\n" + form.replace("this.row = row", "this.row = { ...row }") + "```\n\n### OrderList.vue\n\n```vue\n" + edited + "```", List.of(orders, popup), "");
    eq(List.of(r.pieces().get(0).source(), r.pieces().get(1).source(), r.lost()), List.of(1, 0, List.of()));

    // ref(false) 가 이미 있어도 새 ref(false) 는 이름을 바꾼 것이 아니다. 함수 이름을 바꾼다고 했으면 옛 함수 자리에 넣고, 말없이 부르는 곳만 바꿨으면 묻는다.
    String open = STOCK.replace("const rows = ref([])\n", "const rows = ref([])\nconst open = ref(false)\n");
    merged("StockList.vue", open, "const loading = ref(false)", open.replace("open = ref(false)\n", "open = ref(false)\n\nconst loading = ref(false)\n"));
    String flag = "const excelOpen = ref(false)\n\nconst onExcel = () => {\n  excelOpen.value = true\n}";
    r = AnswerWhole.of("```js\n" + flag + "\n```", List.of(front("StockList.vue", open)), "");
    eq(r.failed(), List.of());
    has(r.after().get(0), "const excelOpen = ref(false)\n", "const onExcel = () => {\n");
    String load = STOCK.replace("onMounted(", "const onOpen = () => {\n  rows.value = []\n}\n\nonMounted(");
    has(AnswerWhole.of("`onOpen` 의 이름을 바꿉니다.\n```js\nasync function search() {\n  rows.value = await fetchStock()\n  openPopup()\n}\n\nconst openPopup = () => {\n  rows.value = []\n}\n```", List.of(front("StockList.vue", load)), "").after().get(0), load.replace("onOpen", "openPopup").replace("fetchStock()\n", "fetchStock()\n  openPopup()\n"));

    // 제목 하나 아래의 코드는 모두 그 파일의 것이다. 내보내는 파일이 자기 것을 import 하지 않는다.
    String button = ORDERS.substring(0, ORDERS.indexOf("\n\n<script>")).replace("조회</el-button>\n", "조회</el-button>\n    <el-button @click=\"onExcel\">엑셀</el-button>\n");
    String rows = "export const excelRows = () => request.get('/order/excel')";
    for (List<AnswerWhole.Source> src : List.of(List.of(orders, popup, api), List.of(api, popup, orders))) {
      r = AnswerWhole.of("### OrderList.vue\n\n1. 버튼\n\n```vue\n" + button + "\n```\n\n2. import\n\n```js\nimport { excelRows } from '@/api/order'\n```\n\n3. 메서드\n\n```js\nasync onExcel() {\n  await excelRows()\n}\n```\n\n### order.js\n\n```js\n" + rows + "\n```", src, "");
      eq(List.of(r.failed(), r.lost()), List.of(List.of(), List.of()));
      eq(r.after().get(src.indexOf(api)), API + "\n" + rows + "\n");
      has(r.after().get(src.indexOf(orders)), "saveOrder, excelRows }", "async onExcel() {");
    }
    for (String told : List.of("의 import 에 추가합니다.", "의 import 를 고칩니다.")) has(AnswerWhole.of("`OrderList.vue` " + told + "\n\n```js\nimport dayjs from 'dayjs'\n```", List.of(popup, orders), "").after().get(1), "import dayjs from 'dayjs'\n");

    // 새 값은 고친 함수를 먼저 부르는 문장보다 위에 둔다. 그런 문장이 없으면 옆에 둔다.
    String watch = STOCK.replace("const rows = ref([])\n", "const rows = ref([])\n\nwatch(() => props.no, () => search(), { immediate: true })\n\n");
    String paged = "async function search() {\n  rows.value = await fetchStock(page.value)\n}";
    merged("StockList.vue", watch, "const page = ref(1)\n\n" + paged, watch.replace("const rows = ref([])\n", "const rows = ref([])\n\nconst page = ref(1)\n").replace("fetchStock()\n", "fetchStock(page.value)\n"));
    merged("StockList.vue", STOCK, "const page = ref(1)\n\n" + paged, STOCK.replace("async function", "const page = ref(1)\n\nasync function").replace("fetchStock()\n", "fetchStock(page.value)\n"));

    // import 가 하나도 없는 모듈에는 첫 선언 위에 넣는다. export 가 없는 스크립트에는 넣지 않는다.
    String date = "/** 날짜 공통 함수 */\nexport function fmt(d) {\n  return String(d)\n}\n\nexport function comma(n) {\n  return n.toLocaleString()\n}\n";
    String day = "import dayjs from 'dayjs'\n\nexport function fmt(d) {\n  return dayjs(d).format('YYYY-MM-DD')\n}";
    merged("date.js", date, day, "import dayjs from 'dayjs'\n\n" + date.replace("String(d)", "dayjs(d).format('YYYY-MM-DD')"));
    asked("common.js", date.replace("export ", ""), day.replace("export ", ""));

    // 타입 파라미터가 여럿인 화살표 함수를 고치고, 그 옆에 새 함수를 넣는다.
    String post = "export const post = <T, R>(url: string, body: T): Promise<R> => {\n  return http.post(url, body)\n}\n";
    String added = "export const put = <T, R>(url: string, body: T): Promise<R> => {\n  return http.put(url, body)\n}";
    merged("http.ts", post, post.replace("http.post(url, body)", "http.post(url, body, OPTIONS)").stripTrailing() + "\n\n" + added, post.replace("body)\n", "body, OPTIONS)\n") + "\n" + added + "\n");

    // style 에서 뺀 :deep(…) { 는 없어진 메서드가 아니다.
    String css = STOCK + "\n<style scoped>\n:deep(.a) {\n  margin: 0;\n}\n</style>\n";
    eq(AnswerLoss.of("StockList.vue", css, css.replace(":deep(.a) {\n  margin: 0;\n}\n", "")).stream().filter(l -> l.contains("메서드")).toList(), List.of());
  }

  private static String js(String code) { return "\n```js\n" + code + "\n```\n"; }

  /** 여러 파일을 준 질문의 답: 어느 파일 어느 자리에 넣는가. 파일과 그 뒤에 있어야 할 글을 차례로 적고, 파일이 없으면 되묻는 답이다. */
  private static void everyday() {
    List<AnswerWhole.Source> vue2 = List.of(front("OrderList.vue", ORDERS), front("OrderPopup.vue", """
      <template>
        <el-dialog :visible.sync="visible"><el-input v-model="form.memo" /></el-dialog>
      </template>

      <script>
      import { saveOrder } from '@/api/order'

      export default {
        name: 'OrderPopup',
        data() {
          return {
            visible: false,
            form: { memo: '' }
          }
        },
        methods: {
          open(row) {
            this.form = { ...row }
            this.visible = true
          },
          async onSave() {
            await saveOrder(this.form)
            this.visible = false
          }
        }
      }
      </script>
      """), front("order.js", API));
    String clear = "onClear() {\n  this.form = { memo: '' }\n}", excel = "onExcel() {\n  window.open('/order/excel?nm=' + this.cond.custNm)\n}", remove = "export function removeOrder(no) {\n  return request.post('/order/remove', { no })\n}";
    String saved = "async onSave() {\n  if (!this.form.memo) return\n  await saveOrder(this.form)\n  this.visible = false\n}", search = "async search() {\n  const res = await fetchOrders(this.cond)\n  this.rows = res.data || []\n}";
    String reload = "async reload() {\n  const res = await fetchOrders(this.cond)\n  this.rows = res.data\n}";
    for (String[] c : new String[][]{
        // 제목 · 문장보다 코드가 쓰는 이름을 먼저 본다.
        {"함수를 추가합니다." + js(clear), "OrderPopup.vue", "    },\n\n    onClear() {\n      this.form = { memo: '' }\n    }\n  }"},
        {"`OrderList.vue` 에서 호출하는 함수입니다." + js(clear), "OrderPopup.vue", "    onClear() {"},
        {"팝업을 닫은 뒤 쓰는 엑셀 함수입니다." + js(excel), "OrderList.vue", "    },\n\n    onExcel() {"},
        {"### OrderList.vue\n" + js(excel) + "\n### OrderPopup.vue\n" + js(saved), "OrderList.vue", "    onExcel() {", "OrderPopup.vue", "    async onSave() {\n      if (!this.form.memo) return\n"},
        {"삭제 API 를 추가하고 `OrderList.vue` 에서 호출합니다." + js(remove) + js("import { fetchOrders, saveOrder, removeOrder } from '@/api/order'") + js("async remove(row) {\n  await removeOrder(row.orderNo)\n  this.search()\n}"),
          "order.js", "}\n\n" + remove, "OrderList.vue", "import { fetchOrders, saveOrder, removeOrder } from '@/api/order'\n", "OrderList.vue", "    async remove(row) {\n      await removeOrder(row.orderNo)"},
        // 제목이 짚은 파일과 코드가 쓰는 이름이 다른 파일을 가리키면 묻는다.
        {"### OrderList.vue\n" + js(clear)},
        {"공통 함수입니다." + js("function print() {\n  window.print()\n}")},
        // 고치지 않고 설명만 한 파일은 묶음의 파일을 정하지 않는다.
        {"팝업(`OrderPopup.vue`)은 이미 `open()` 을 가지고 있어 그대로 부릅니다.\n<<<<<<< SEARCH\n    <el-button @click=\"search\">조회</el-button>\n=======\n    <el-button @click=\"search\">조회</el-button>\n    <el-button @click=\"$refs.popup.open({})\">등록</el-button>\n>>>>>>> REPLACE\n", "OrderList.vue", "open({})\">등록</el-button>\n"},
        // 화면이 값으로 쓰는 것은 computed 이다. 코드가 앞에 있어도 같다.
        {"조건이 있을 때만 조회합니다." + js("canSearch() {\n  return this.cond.custNm !== ''\n}") + "\n<<<<<<< SEARCH\n    <el-button @click=\"search\">조회</el-button>\n=======\n    <el-button :disabled=\"!canSearch\" @click=\"search\">조회</el-button>\n>>>>>>> REPLACE\n", "OrderList.vue", "  computed: {\n    canSearch() {\n"},
        // 글자 안의 빈칸만 고친 것과 주석을 지운 것도 고친 것이다.
        {"문구를 고칩니다." + js("async save(row) {\n  await saveOrder(row)\n  this.$message.success('저장 되었습니다.')\n  this.search()\n}") + js(excel), "OrderList.vue", "'저장 되었습니다.'", "OrderList.vue", "    onExcel() {"},
        // 옛 코드라는 제목 아래여도 원본에 없는 줄이 있으면 고친 코드다.
        {"### 문제 해결\n" + js(search), "OrderList.vue", "      this.rows = res.data || []\n"},
        // 옛 코드와 보기는 넣지 않고, 같은 것을 또 쓰면 뒤의 것이 맞다.
        {"### 수정 전\n" + js(search.replace(" || []", "")) + "\n### 수정 후\n" + js(search), "OrderList.vue", "      this.rows = res.data || []\n"},
        {"먼저 이렇게 고칩니다." + js(search.replace("||", "??")) + "\n최종 코드입니다." + js(search), "OrderList.vue", "      this.rows = res.data || []\n"},
        {"저장을 고칩니다." + js(saved) + "\n`saveOrder` 는 다음과 같습니다." + js(API.substring(API.indexOf("export function saveOrder")).strip()), "OrderPopup.vue", "      if (!this.form.memo) return\n"},
        // 옵션 블록이 없으면 methods 앞에 만든다.
        {"저장할 수 있는지 계산합니다." + js("computed: {\n  canSave() {\n    return !!this.form.memo\n  }\n}"), "OrderPopup.vue", "  },\n  computed: {\n    canSave() {\n      return !!this.form.memo\n    }\n  },\n  methods: {\n"},
        {"조건이 바뀌면 다시 조회합니다." + js("export default {\n  // ... 기존 코드\n  watch: {\n    'cond.custNm'() {\n      this.search()\n    }\n  }\n}"), "OrderList.vue", "  watch: {\n    'cond.custNm'() {\n      this.search()\n    }\n  },\n  methods: {\n"},
        {"`data` 를 고칩니다. `OrderList.vue`" + js("data() {\n  return {\n    cond: { custNm: '' },\n    rows: [],\n    filters: {\n      useYn: 'Y'\n    }\n  }\n}"), "OrderList.vue", "      rows: [],\n      filters: {\n        useYn: 'Y'\n      }\n    }\n  },\n  methods: {\n"},
        // 본문이 같은 새 함수는 더하고, 한 코드에서 부르던 곳까지 새 이름으로 고쳤으면 옛 함수를 지울지 묻는다.
        {"새로고침을 추가합니다." + js(reload), "OrderList.vue", "    async reload() {", "OrderList.vue", "    async search() {"},
        {"정리합니다." + js(reload + ",\nasync save(row) {\n  await saveOrder(row)\n  this.$message.success('저장되었습니다.')\n  this.reload()\n}")},
        // 줄여 쓴 data · components 는 새것만 더하고, 필드 안에서 줄인 것은 묻는다.
        {"로딩을 더합니다. `OrderList.vue`" + js("data() {\n  return {\n    // 기존 데이터\n    loading: false\n  }\n}"), "OrderList.vue", "      rows: [],\n      loading: false\n    }\n  },\n"},
        {"엑셀 팝업을 붙입니다." + js("import ExcelPopup from './ExcelPopup.vue'\n\nexport default {\n  components: { OrderPopup, ExcelPopup },\n  // ... 기존 코드\n}"), "OrderList.vue", "import ExcelPopup from './ExcelPopup.vue'\n", "OrderList.vue", "  components: { OrderPopup, ExcelPopup },\n  data() {"},
        {"조건을 더합니다. `OrderList.vue`" + js("cond: { custNm: '', useYn: 'Y' }"), "OrderList.vue", "      cond: { custNm: '', useYn: 'Y' },\n      rows: []\n"},
        {"조건을 더합니다. `OrderList.vue`" + js("data() {\n  return {\n    cond: { useYn: 'Y' }\n    // 기존 데이터\n  }\n}")},
        // 고르라고 적은 둘째 방법은 넣지 않고, 다 고친 뒤 고친 곳만 다시 보인 것은 묻지 않는다.
        {"### 방법 1\n" + js(search) + "\n### 방법 2\n" + js(search.replace("|| []", "?? []")), "OrderList.vue", "      this.rows = res.data || []\n"},
        {"조회를 고칩니다." + js(search) + "\n옵션 2개를 만드는 함수도 추가합니다." + js(excel), "OrderList.vue", "      this.rows = res.data || []\n", "OrderList.vue", "    onExcel() {"},
        {"저장을 고칩니다." + js(saved) + "\n핵심은 이 부분입니다." + js("if (!this.form.memo) return\nawait saveOrder(this.form)"), "OrderPopup.vue", "      if (!this.form.memo) return\n"},
        // 고친 것 없이 다시 보인 함수는 묻지 않고, 목록 안에 들여 쓴 코드도 넣는다.
        {"조회를 고칩니다." + js(search) + "\n`order.js` 의 `fetchOrders` 는 그대로 사용합니다." + js(API.substring(API.indexOf("export function fetchOrders"), API.indexOf("\n\nexport function saveOrder"))), "OrderList.vue", "      this.rows = res.data || []\n"},
        {"1. 조회를 고칩니다.\n\n   ```js\n" + search.indent(3) + "   ```\n", "OrderList.vue", "      this.rows = res.data || []\n    },\n"},
        // 한 줄에서 숫자만 고친 것도 고친 것이고, 문장의 파일과 코드의 함수가 있는 파일이 다르면 넣지 않거나 함수가 있는 파일에 넣는다.
        {"`OrderList.vue` 의 조회에 쓰는 함수를 고칩니다." + js("export function fetchOrders(params) {\n  return request.get('/order/list', { params, timeout: 100 })\n}"), "order.js", "{ params, timeout: 100 })\n"},
        // 스타일은 고르는 이름이 있는 화면에 넣고, 있던 속성이 빠졌으면 묻는다.
        {"버튼을 고칩니다. `OrderList.vue`\n```css\n.wide {\n  width: 100%;\n}\n```\n", "OrderList.vue", "</script>\n\n<style scoped>\n.wide {\n  width: 100%;\n}\n</style>\n"},
        {"```diff\n     async search() {\n       const res = await fetchOrders(this.cond)\n-      this.rows = res.data\n+      this.rows = res.data || []\n     },\n```\n", "OrderList.vue", "      this.rows = res.data || []\n    },\n"}})
      placed(vue2, c);

    List<AnswerWhole.Source> vue3 = List.of(front("StockList.vue", STOCK), front("StockModal.vue", "<script setup>\nimport { reactive } from 'vue'\nimport { saveStock } from '@/api/stock'\n\nconst form = reactive({ qty: 0 })\n\nconst save = async () => {\n  await saveStock(form)\n}\n</script>\n\n<template>\n  <input v-model=\"form.qty\" @change=\"save\" />\n</template>\n"),
      front("stock.ts", "import http from '@/http'\n\nexport interface Stock {\n  no: string\n  qty: number\n}\n\nexport const stockApi = {\n  list: () => http.get<Stock[]>('/stock'),\n  save: (s: Stock) => http.post('/stock', s)\n}\n"));
    for (String[] c : new String[][]{
        {"라우터로 이동합니다." + js("import { useRouter } from 'vue-router'") + js("const router = useRouter()") + js("async function search() {\n  rows.value = await fetchStock()\n  router.push('/stock')\n}"), "StockList.vue", "import { useRouter } from 'vue-router'\n", "StockList.vue", "const router = useRouter()\n", "StockList.vue", "  router.push('/stock')\n"},
        {"수량이 바뀌면 저장합니다." + js("import { reactive, watch } from 'vue'\n\nwatch(() => form.qty, () => {\n  save()\n})"), "StockModal.vue", "import { reactive, watch } from 'vue'\n", "StockModal.vue", "}\n\nwatch(() => form.qty, () => {\n  save()\n})\n</script>"},
        {"이렇게 부릅니다." + js("onSearch(() => rows.value)")},
        {"처음에 하나 더 조회합니다." + js("onMounted(() => {\n  search()\n  search()\n})"), "StockList.vue", "onMounted(() => {\n  search()\n  search()\n})\n</script>"},
        {"타입에 단위를 추가합니다." + js("export interface Stock {\n  no: string\n  qty: number\n  unit?: string\n}"), "stock.ts", "  qty: number\n  unit?: string\n}\n\nexport const"},
        {"타입입니다." + js("export interface Stock {\n  no: string\n  unit?: string\n}")},
        {"삭제 API 를 추가합니다." + js("export const stockApi = {\n  // ... 기존 코드\n  remove: (no: string) => http.delete(`/stock/${no}`)\n}"), "stock.ts", "http.post('/stock', s),\n  remove: (no: string) => http.delete(`/stock/${no}`)\n}\n"},
        {"삭제 API 를 추가합니다." + js("remove: (no: string) => http.delete(`/stock/${no}`),"), "stock.ts", "http.post('/stock', s),\n  remove: (no: string) => http.delete(`/stock/${no}`)\n}\n"},
        {"한 번에 읽는 수입니다. `StockList.vue` 에 넣습니다." + js("const PAGE_SIZE = 20"), "StockList.vue", "const PAGE_SIZE = 20\n"},
        // 화면에 하나뿐인 onMounted · 감시와, 줄여 쓴 타입 · 한 줄 타입.
        {"처음에 단위도 읽습니다." + js("onMounted(async () => {\n  await search()\n  rows.value.sort()\n})"), "StockList.vue", "onMounted(async () => {\n  await search()\n  rows.value.sort()\n})\n</script>"},
        {"단위를 추가합니다." + js("export interface Stock {\n  // ... 기존 필드\n  unit?: string\n}"), "stock.ts", "  qty: number\n  unit?: string\n}\n\nexport const"},
        {"`stock.ts` 에 타입을 추가합니다." + js("export type StockKey = keyof Stock"), "stock.ts", "  qty: number\n}\n\nexport type StockKey = keyof Stock\n\nexport const"},
        {"목록 주소를 고칩니다." + js("list: () => http.get<Stock[]>('/stock/list'),"), "stock.ts", "  list: () => http.get<Stock[]>('/stock/list'),\n  save:"}})
      placed(vue3, c);

    List<AnswerWhole.Source> react = List.of(front("UserList.jsx", USERS), front("UserItem.jsx", "import React from 'react';\n\nexport default function UserItem({ row, onToggle }) {\n  const handleClick = () => {\n    onToggle(row);\n  };\n\n  return <li onClick={handleClick}>{row.nm}</li>;\n}\n"));
    for (String[] c : new String[][]{
        {"`UserList` 에서 부르는 함수입니다." + js("const handleRemove = () => {\n  onToggle({ ...row, useYn: 'N' });\n};"), "UserItem.jsx", "  };\n\n  const handleRemove = () => {\n    onToggle("},
        // 두 화면에 다 넣을 수 있는 선언은 다른 코드가 그것을 쓰는 화면에 넣고, 모르면 묻는다.
        {"컴포넌트 안에서 `navigate` 를 선언합니다." + js("const navigate = useNavigate();") + "\n조회 뒤에 옮깁니다." + js("const load = async () => {\n  setRows(await list(deptCd));\n  navigate('/users');\n};"), "UserList.jsx", "  const navigate = useNavigate();\n", "UserList.jsx", "    navigate('/users');\n"},
        {"컴포넌트 안에서 `navigate` 를 선언합니다." + js("const navigate = useNavigate();")},
        {"사용 중인 수입니다." + js("const used = rows.filter((r) => r.useYn === 'Y').length;"), "UserList.jsx", "  };\n\n  const used = rows.filter((r) => r.useYn === 'Y').length;\n"},
        {"로딩을 넣습니다." + js("const [loading, setLoading] = useState(false);\n\nconst load = async () => {\n  setLoading(true);\n  setRows(await list(deptCd));\n  setLoading(false);\n};"), "UserList.jsx", "useState([]);\n\n  const [loading, setLoading] = useState(false);\n\n  const load = async () => {\n    setLoading(true);\n"},
        // 줄여 쓴 컴포넌트의 useEffect · return, 태그만 쓴 화면.
        {"처음 한 번만 읽습니다." + js("useEffect(() => {\n  load();\n}, []);"), "UserList.jsx", "    load();\n  }, []);\n"},
        {"빈 목록을 처리합니다." + js("export default function UserList({ deptCd }) {\n  // ... 기존 코드\n\n  return <ul>{rows.length || '없음'}</ul>;\n}"), "UserList.jsx", "  return <ul>{rows.length || '없음'}</ul>;\n}\n"},
        {"굵게 보입니다." + js("return (\n  <li onClick={handleClick}><b>{row.nm}</b></li>\n);"), "UserItem.jsx", "  return (\n    <li onClick={handleClick}><b>{row.nm}</b></li>\n  );\n}\n"}})
      placed(react, c);

    // 있던 스타일 블록은 속성을 다 썼을 때만 바꾸고, 새 블록은 끝에 더한다.
    String styled = STOCK + "\n<style lang=\"scss\" scoped>\n.box {\n  margin: 0;\n  padding: 4px;\n}\n.list {\n  color: red;\n}\n</style>\n";
    for (String fence : List.of("```scss\n%s\n```", "```vue\n<style lang=\"scss\" scoped>\n%s\n</style>\n```")) {
      AnswerWhole.Result r = AnswerWhole.of(fence.formatted(".box {\n  margin: 0;\n  padding: 8px;\n}\n.on {\n  color: blue;\n}"), List.of(front("StockList.vue", styled)), "");
      eq(r.failed(), List.of());
      eq(r.after().get(0), styled.replace("4px", "8px").replace("red;\n}\n", "red;\n}\n\n.on {\n  color: blue;\n}\n"));
      asks(fence.formatted(".box {\n  padding: 8px;\n}"), List.of(front("StockList.vue", styled)));
    }

    String form = "<template>\n  <button @click=\"load\">조회</button>\n</template>\n\n<script setup>\nimport { ref } from 'vue'\nimport { useCode } from './useCode'\n\nconst rows = ref([])\nconst cond = ref({ nm: '' })\nconst { codes } = useCode('USE_YN')\n\nasync function load() {\n  rows.value = await list(cond.value)\n}\n\nfunction onReset() {\n  cond.value = { nm: '' }\n}\n</script>\n";
    List<AnswerWhole.Source> hooks = List.of(front("CodeForm.vue", form), front("useCode.js", "import { ref } from 'vue'\n\nexport function useCode(group) {\n  const codes = ref([])\n  async function loadCodes(size = Number(20)) {\n    codes.value = await fetchCodes(group, size)\n  }\n  return { codes, loadCodes }\n}\n"),
      front("common.js", "export function comma(v) {\n  return v.toLocaleString()\n}\n"));
    for (String[] c : new String[][]{
        // 훅에서 풀어 받는 코드는 훅이 아니라 화면의 것이다.
        {"공통코드를 다시 읽는 함수도 받습니다." + js("const { codes, loadCodes } = useCode('USE_YN')"), "CodeForm.vue", "const { codes, loadCodes } = useCode('USE_YN')\n"},
        {"건수를 받아 읽습니다." + js("async function loadCodes(size = Number(50)) {\n  codes.value = await fetchCodes(group, size)\n}"), "useCode.js", "  async function loadCodes(size = Number(50)) {\n"},
        {"공통 함수를 추가합니다." + js("export function ymd(v) {\n  return v.slice(0, 10)\n}"), "common.js", "}\n\nexport function ymd(v) {\n"},
        // 언어를 적지 않은 코드 블록과, 두 문장을 한 블록에 쓴 것도 넣는다.
        {"초기화할 때 다시 조회합니다.\n```\nfunction onReset() {\n  cond.value = { nm: '' }\n  load()\n}\n```\n", "CodeForm.vue", "  cond.value = { nm: '' }\n  load()\n"},
        // template 은 다 쓰고 script 에는 고친 함수만 쓴 답은 파일을 통째로 쓴 것이 아니다.
        {"바뀐 부분만 적었습니다.\n```vue\n<template>\n  <button @click=\"load\">조회</button>\n  <button @click=\"onReset\">초기화</button>\n</template>\n\n<script setup>\nfunction onReset() {\n  cond.value = { nm: '' }\n  load()\n}\n</script>\n```\n", "CodeForm.vue", "초기화</button>\n", "CodeForm.vue", "const rows = ref([])\nconst cond = ref({ nm: '' })\n", "CodeForm.vue", "  cond.value = { nm: '' }\n  load()\n}\n</script>"}})
      placed(hooks, c);

    // 새 파일의 코드 뒤에 쓴 것은 제목 없이도 원본의 것이다.
    String made = "export function toYmd(v) {\n  return v.slice(0, 10)\n}";
    AnswerWhole.Result r = AnswerWhole.of("새 파일: `src/utils/date.js`" + js(made) + "\n초기화를 고칩니다." + js("function onReset() {\n  cond.value = { nm: '', ymd: toYmd(now()) }\n}"), hooks, "", Set.of(made, made + "\n"));
    eq(r.failed(), List.of());
    has(r.after().get(0), "ymd: toYmd(now()) }\n");
  }

  private static final String LIST_PAGE = """
    import React, { useEffect, useState } from 'react';

    export default function OrderPage({ onSelect }) {
      const [rows, setRows] = useState([]);
      const [keyword, setKeyword] = useState('');

      const search = async () => {
        const res = await getOrders(keyword);
        setRows(res.data);
      };

      useEffect(() => {
        search();
      }, []);

      return (
        <div className="page">
          <div className="toolbar">
            <input value={keyword} onChange={(e) => setKeyword(e.target.value)} />
            <button onClick={search}>조회</button>
          </div>
          <ul>
            {rows.map((o) => (
              <li key={o.id} onClick={() => onSelect(o)}>
                <span>{o.name}</span>
              </li>
            ))}
          </ul>
        </div>
      );
    }
    """;
  private static final String ORDER_JSP = """
    <form id="frm">
      <input type="text" name="custNm" id="custNm" />
      <button type="button" id="btnSearch">조회</button>
    </form>
    <table id="grid"></table>
    <script>
    $(document).ready(function() {
      $('#btnSearch').click(fnSearch);
    });

    function fnSearch() {
      $.get('/order/list', $('#frm').serialize(), function(res) {
        $('#grid').html(res);
      });
    }
    </script>
    """;

  /** 바꿀 곳만 적은 조각. 줄마다 파일 · 원본 · 질문 · 답과 옛 글 · 새 글의 짝들. 짝이 없거나 하나 남으면 다시 묻는다. */
  private static void fragments() {
    String column = "      <el-table-column prop=\"orderNo\" />\n", button = "    <el-button @click=\"search\">조회</el-button>\n", rows = "      rows: []\n", methods = "  methods: {\n";
    String tool = "        <button onClick={search}>조회</button>\n", effect = "  useEffect(() => {\n    search();\n  }, []);\n", li = "          <li key={o.id} onClick={() => onSelect(o)}>\n";
    String save = "      await saveOrder(row)\n", ready = "  $('#btnSearch').click(fnSearch);\n});\n", search = "      const res = await fetchOrders(this.cond)\n      this.rows = res.data\n";
    for (String[] c : new String[][]{
      // 태그 조각: 줄을 더한 것, 태그 하나를 고친 것, 여는 태그만 쓴 것, 옛 것과 새 것을 나란히 쓴 것, 지우라고 한 것.
      {"OrderList.vue", ORDERS, "고객명 칼럼 추가", "표에 추가합니다.\n\n```html\n<el-table :data=\"rows\">\n  <el-table-column prop=\"orderNo\" />\n  <el-table-column prop=\"custNm\" />\n</el-table>\n```", column, column + column.replace("orderNo", "custNm")},
      {"OrderList.vue", ORDERS, "초기화 버튼", "조회 버튼 옆에 넣습니다.\n\n```html\n<el-button @click=\"search\">조회</el-button>\n<el-button @click=\"reset\">초기화</el-button>\n```\n" + js("reset() {\n  this.cond.custNm = ''\n}"), button, button + button.replace("search", "reset").replace("조회", "초기화"), "      this.search()\n    }\n", "      this.search()\n    },\n\n    reset() {\n      this.cond.custNm = ''\n    }\n"},
      {"OrderList.vue", ORDERS, "조회 버튼 색", "버튼을 고칩니다.\n\n```html\n<el-button type=\"primary\" @click=\"search\">조회</el-button>\n```", "<el-button @", "<el-button type=\"primary\" @"},
      {"OrderList.vue", ORDERS, "행을 누르면 저장", "표의 여는 태그를 고칩니다.\n\n```html\n<el-table :data=\"rows\" @row-click=\"save\">\n```", ":data=\"rows\"", ":data=\"rows\" @row-click=\"save\""},
      {"OrderList.vue", ORDERS, "페이지", "표 아래에 넣습니다.\n\n```html\n</el-table>\n<el-pagination :total=\"rows.length\" />\n```", "    </el-table>\n", "    </el-table>\n    <el-pagination :total=\"rows.length\" />\n"},
      {"OrderPage.jsx", LIST_PAGE, "초기화 버튼", "버튼 옆에 추가합니다.\n\n```jsx\n<div className=\"toolbar\">\n  <input value={keyword} onChange={(e) => setKeyword(e.target.value)} />\n  <button onClick={search}>조회</button>\n  <button onClick={() => setKeyword('')}>초기화</button>\n</div>\n```", tool, tool + tool.replace("search", "() => setKeyword('')").replace("조회", "초기화")},
      {"OrderPage.jsx", LIST_PAGE, "금액도 보여줘", "행을 고칩니다.\n\n```jsx\n{rows.map((o) => (\n  <li key={o.id} onClick={() => onSelect(o)}>\n    <span>{o.name}</span>\n    <span>{o.price}</span>\n  </li>\n))}\n```", "            <span>{o.name}</span>\n", "            <span>{o.name}</span>\n            <span>{o.price}</span>\n"},
      {"OrderPage.jsx", LIST_PAGE, "행 강조", "행을 고칩니다.\n\n```jsx\n<li key={o.id} className=\"row\" onClick={() => onSelect(o)}>\n  <span>{o.name}</span>\n</li>\n```", li, li.replace(" onClick", " className=\"row\" onClick")},
      {"OrderPage.jsx", LIST_PAGE, "버튼 글", "기존\n\n```jsx\n<button onClick={search}>조회</button>\n```\n\n변경\n\n```jsx\n<button onClick={() => search()}>조회</button>\n```", "onClick={search}", "onClick={() => search()}"},
      {"OrderPage.jsx", LIST_PAGE, "키워드 칸 빼줘", "입력을 지웁니다.\n\n```jsx\n<div className=\"toolbar\">\n  <button onClick={search}>조회</button>\n</div>\n```"},
      {"OrderPage.jsx", LIST_PAGE, "링크", "```jsx\n<li key={o.id} onClick={() => onSelect(o)}>\n  <a href=\"#\">보기</a>\n</li>\n```"},
      {"order.jsp", ORDER_JSP, "초기화 버튼", "폼에 추가합니다.\n\n```html\n<button type=\"button\" id=\"btnSearch\">조회</button>\n<button type=\"button\" id=\"btnReset\">초기화</button>\n```", "조회</button>\n", "조회</button>\n  <button type=\"button\" id=\"btnReset\">초기화</button>\n"},
      // 옵션 · 초기화 블록에 하나 더 두는 것. 있던 것은 그대로다.
      {"OrderList.vue", ORDERS, "페이지 번호", "`data` 에 추가합니다.\n" + js("data() {\n  return {\n    page: 1\n  }\n}"), rows, "      rows: [],\n      page: 1\n"},
      {"OrderList.vue", ORDERS.replace(methods, "  computed: {\n    count() {\n      return this.rows.length\n    }\n  },\n" + methods), "합계", "`computed` 에 추가합니다.\n" + js("computed: {\n  empty() {\n    return !this.count\n  }\n}"), "      return this.rows.length\n    }\n", "      return this.rows.length\n    },\n\n    empty() {\n      return !this.count\n    }\n"},
      {"OrderPage.jsx", LIST_PAGE, "제목", "`useEffect` 를 하나 더 추가합니다.\n\n```jsx\nuseEffect(() => {\n  document.title = keyword;\n}, [keyword]);\n```", effect, effect + "\n  useEffect(() => {\n    document.title = keyword;\n  }, [keyword]);\n"},
      {"order.jsp", ORDER_JSP, "엔터", "ready 에 추가합니다.\n" + js("$(document).ready(function() {\n  $('#custNm').focus();\n});"), ready, ready + "\n$(document).ready(function() {\n  $('#custNm').focus();\n});\n"},
      // 본문을 줄이거나 더할 줄만 쓴 함수로 있던 본문을 지우지 않는다.
      {"OrderList.vue", ORDERS, "저장 확인", js("async save(row) { ... }")},
      {"OrderList.vue", ORDERS, "저장 확인", "`save` 에 추가합니다.\n" + js("async save(row) {\n  if (!row.custNm) return\n}")},
      // 앞의 블록이 넣은 것을 모르고 쓴 뒤의 블록, 「안 되므로」 로 까닭을 적은 고친 코드, 같이 넣는 두 방안.
      {"OrderList.vue", ORDERS, "로딩과 에러", "로딩을 넣습니다.\n" + js("async search() {\n  this.loading = true\n  const res = await fetchOrders(this.cond)\n  this.rows = res.data\n}") + "\n에러 처리를 넣습니다.\n" + js("async search() {\n  const res = await fetchOrders(this.cond).catch(() => null)\n  this.rows = res.data\n}"), search, "      this.loading = true\n" + search, "다시 묻는다"},
      {"OrderList.vue", ORDERS, "빈 값", "고객명이 비어 있으면 안 되므로 `save` 에서 먼저 검사합니다.\n" + js("async save(row) {\n  if (!row.custNm) return\n  await saveOrder(row)\n  this.$message.success('저장되었습니다.')\n  this.search()\n}"), save, "      if (!row.custNm) return\n" + save},
      {"OrderList.vue", ORDERS, "개선", "### 개선 방안 1\n" + js("async search() {\n  const res = await fetchOrders(this.cond)\n  this.rows = res.data || []\n}") + "\n### 개선 방안 2\n" + js("async save(row) {\n  if (!row.custNm) return\n  await saveOrder(row)\n  this.$message.success('저장되었습니다.')\n  this.search()\n}"), "res.data\n", "res.data || []\n", save, "      if (!row.custNm) return\n" + save},
    }) {
      String want = c[1];
      for (int k = 4; k + 1 < c.length; k += 2) {
        has(want, c[k]);
        want = want.replaceFirst(java.util.regex.Pattern.quote(c[k]), java.util.regex.Matcher.quoteReplacement(c[k + 1]));
      }
      AnswerWhole.Result r = AnswerWhole.of(c[3], List.of(front(c[0], c[1])), c[2]);
      if (!java.util.Objects.equals(r.after().get(0), want.equals(c[1]) ? null : want)) throw new AssertionError(c[2] + "\n" + r.after().get(0) + "\n---\n" + r.failed());
      eq(c[3] + r.failed().isEmpty(), c[3] + (c.length % 2 == 0 && c.length > 4));
    }
  }

  /** 여러 파일을 같이 줬을 때 고친 자리가 글자까지 맞는지, 짚지 않은 파일은 그대로인지. {답, 파일, 옛 글, 새 글, …}, 답만 있으면 다시 묻는다. */
  private static void exact() {
    String form = "  const save = async () => {\n    await uploadFile(file);\n    onClose();\n  };\n", input = "      <input type=\"file\" accept=\"image/*\" onChange={(e) => setFile(e.target.files[0])} />\n", button = "      <button onClick={save}>저장</button>\n";
    String guard = "router.beforeEach((to, from, next) => {\n  const token = localStorage.getItem('token')\n  if (to.meta.auth && !token) next('/login')\n  else next()\n})", load = "      this.user = await getUser()\n";
    String clicked = "        $('#btnSave').on('click', function () {\n            popup.save(1);\n        });\n", init = "    init: function () {\n        this.bind();\n    },\n";
    List<AnswerWhole.Source> sources = List.of(
      front("FileForm.jsx", "import React, { useState } from 'react';\nimport { uploadFile, removeFile } from '../api/file';\nimport Preview from './Preview';\n\nexport default function FileForm({ onClose }) {\n  const [file, setFile] = useState(null);\n\n" + form + "\n  return (\n    <div className=\"popup\">\n" + input + button + "      {/* 닫기 */}\n      <button onClick={onClose}>닫기</button>\n      <button onClick={() => removeFile(file)}>삭제</button>\n      {file && <Preview file={file} />}\n    </div>\n  );\n}\n"),
      front("file.js", "import axios from 'axios';\n\nexport const uploadFile = file => axios.post('/api/files', file);\nexport const removeFile = file => axios.delete('/api/files/' + file.id);\n"),
      front("csv.js", "export function toCsv(rows) {\n  return rows.map(r => r.join(',')).join('\\n');\n}\n"),
      front("router.js", "import { createRouter } from 'vue-router'\nimport routes from './routes'\n\nconst router = createRouter({ routes })\n\n" + guard + "\n\nexport default router\n"),
      front("user.js", "import { defineStore } from 'pinia'\nimport { getUser } from '@/api/user'\n\nexport const useUserStore = defineStore('user', {\n  state: () => ({\n    user: null\n  }),\n  getters: {\n    isLogin: state => !!state.user\n  },\n  actions: {\n    async load() {\n" + load + "    }\n  }\n})\n"),
      front("form.css", ".popup {\n  width: 400px;\n}\n\n.popup button {\n  color: #333;\n}\n"),
      front("popup.js", "var popup = {\n    url: '/popup/save.do',\n    isOpen: false,\n\n" + init + "\n    bind: function () {\n" + clicked + "    },\n\n    save: function (id) {\n        $.post(this.url, { id: id });\n    }\n};\n"));
    String history = "`file.js` 에 추가합니다.\n" + js("export const listFiles = id => axios.get('/api/files/' + id);") + "\n";
    String removed = "\nexport const removeFile = file => axios.delete('/api/files/' + file.id);\n", listed = removed.substring(1) + "\nexport const listFiles = id => axios.get('/api/files/' + id);\n";
    for (String[] c : new String[][]{
      // 새 함수를 쓰는 보기는 있던 함수를 덮지 않는다. 있던 줄을 남겼으면 고친 것이다.
      {history + "사용 예시\n" + js("const save = async () => {\n  const res = await listFiles(1);\n  console.log(res.data);\n};"), "file.js", removed.substring(1), listed},
      {history + "저장한 뒤 다시 읽습니다.\n" + js("const save = async () => {\n  await uploadFile(file);\n  await listFiles(file.id);\n  onClose();\n};"), "file.js", removed.substring(1), listed, "FileForm.jsx", "uploadFile(file);\n", "uploadFile(file);\n    await listFiles(file.id);\n"},
      // 줄을 뺀 수정 후 코드.
      {"삭제 버튼을 지웁니다.\n\n수정 전\n```jsx\n<button onClick={onClose}>닫기</button>\n<button onClick={() => removeFile(file)}>삭제</button>\n```\n\n수정 후\n```jsx\n<button onClick={onClose}>닫기</button>\n```", "FileForm.jsx", "      <button onClick={() => removeFile(file)}>삭제</button>\n", ""},
      {"수정 전\n```jsx\n<button onClick={onCancel}>취소</button>\n<button onClick={onClose}>닫기</button>\n```\n\n수정 후\n```jsx\n<button onClick={onClose}>닫기</button>\n```"},
      // 짚은 파일에서 쓴다고만 한 코드로 있던 줄을 다 지우지 않는다. 고친다고 했으면 바꾼다.
      {"`popup.js` 에서 다음과 같이 호출합니다.\n" + js("init: function () {\n    this.save(1);\n},")},
      {"`popup.js` 의 `init` 을 다음과 같이 호출하도록 수정합니다.\n" + js("init: function () {\n    this.save(1);\n},"), "popup.js", "        this.bind();\n", "        this.save(1);\n"},
      // 필드와 함수를 같이 쓴 객체.
      {"플래그를 넣습니다.\n" + js("var popup = {\n    url: '/popup/save.do',\n    isOpen: false,\n    isBusy: false,\n\n    init: function () {\n        this.bind();\n        this.isBusy = false;\n    },\n    // 기존 코드\n};"), "popup.js", "    isOpen: false,\n", "    isOpen: false,\n\n    isBusy: false,\n", "popup.js", "        this.bind();\n", "        this.bind();\n        this.isBusy = false;\n"},
      // 스타일 파일. 받지 않은 파일이라고 했으면 묻는다.
      {"`form.css` 를 고칩니다.\n\n```css\n.popup {\n  width: 600px;\n}\n```", "form.css", "400px", "600px"},
      {"`App.css` 에 추가합니다.\n\n```css\n.box {\n  color: red;\n}\n```"},
      {"`FileForm.jsx`\n" + js("const save = async () => {\n  if (!file) return;\n  await uploadFile(file);\n  onClose();\n};") + "\n스타일도 고칩니다.\n\n```css\n.popup button {\n  color: #333;\n  float: right;\n}\n```", "FileForm.jsx", "    await uploadFile", "    if (!file) return;\n    await uploadFile", "form.css", "#333;\n", "#333;\n  float: right;\n"},
      // 받는 것만 바꾼 컴포넌트의 첫 줄과 속성을 더한 태그.
      {"props 를 받습니다.\n\n```jsx\nexport default function FileForm({ onClose, readOnly }) {\n```\n\n```jsx\n<button onClick={save} disabled={readOnly}>저장</button>\n```", "FileForm.jsx", "({ onClose })", "({ onClose, readOnly })", "FileForm.jsx", "<button onClick={save}>", "<button onClick={save} disabled={readOnly}>"},
      {"미리보기에 폭을 줍니다.\n\n```jsx\n<Preview file={file} width={320} />\n```", "FileForm.jsx", "<Preview file={file} />", "<Preview file={file} width={320} />"},
      // 문장이 이름을 말한 함수 안의 한 줄.
      {"`toCsv` 에서 구분자를 바꿉니다.\n" + js("return rows.map(r => r.join(';')).join('\\n');"), "csv.js", "','", "';'"},
      {"`popup.js` 의 `save` 를 고칩니다.\n" + js("$.post(this.url, { id: id, type: 'A' });"), "popup.js", "{ id: id }", "{ id: id, type: 'A' }"},
      {"`popup.js` 의 `save` 를 고칩니다.\n" + js("window.open('/popup/other.do');")},
      // 따옴표 안의 쉼표와 image/* 는 견줄 때 빼지 않는다.
      {js("export function toCsv(rows) {\n  return rows.map(r => r.join('')).join('\\n');\n}"), "csv.js", "','", "''"},
      {"`FileForm.jsx` 의 화면입니다.\n\n```jsx\n<div className=\"popup\">\n" + (input + button.replace("save}", "save} disabled={!file}") + "      {/* 닫기 */}\n      <button onClick={onClose}>닫기</button>\n      <button onClick={() => removeFile(file)}>삭제</button>\n      {file && <Preview file={file} />}\n").replace("      ", "  ") + "</div>\n```", "FileForm.jsx", "onClick={save}", "onClick={save} disabled={!file}"},
      // 검사 도구가 읽는 주석만 더한 것.
      {"경고를 끕니다.\n" + js("const save = async () => {\n  // eslint-disable-next-line no-undef\n  await uploadFile(file);\n  onClose();\n};"), "FileForm.jsx", "    await uploadFile", "    // eslint-disable-next-line no-undef\n    await uploadFile"},
      // 파일 이름이 없는 문장은 여는 줄이 있는 파일의 것이다. 안을 다 바꾼 것은 묻는다.
      {"토큰을 세션에서 읽습니다.\n" + js(guard.replace("localStorage", "sessionStorage")), "router.js", "localStorage", "sessionStorage"},
      {js("$('#btnSave').on('click', function () {\n    if (!confirm('저장할까요?')) return;\n    popup.save(1);\n});"), "popup.js", "            popup.save(1);\n", "            if (!confirm('저장할까요?')) return;\n            popup.save(1);\n"},
      {"이벤트를 추가합니다.\n" + js("$('#btnSave').on('click', function () {\n    alert('저장');\n});")},
      // 스토어의 getters 와 state.
      {"`getters` 에 추가합니다.\n" + js("isAdmin: state => state.user?.role === 'ADMIN'"), "user.js", "!!state.user\n", "!!state.user,\n    isAdmin: state => state.user?.role === 'ADMIN'\n"},
      {"메뉴도 읽습니다.\n" + js("state: () => ({\n  user: null,\n  menus: []\n}),") + js("async load() {\n  this.user = await getUser()\n  this.menus = this.user.menus\n}"), "user.js", "    user: null\n", "    user: null,\n    menus: []\n", "user.js", load, load + "      this.menus = this.user.menus\n"},
    }) exactly(sources, c);
    // 옮기고 가져와 쓰는 이름은 없어진 것이 아니다.
    String page = "function comma(v) {\n  return v.toLocaleString();\n}\n\nexport function show(v) {\n  return comma(v);\n}\n";
    eq(AnswerLoss.of("a.js", page, "import { comma } from './util';\n\n" + page.substring(page.indexOf("export"))), List.of());
  }

  /** 답 want[0] 을 넣으면, 뒤에 (파일, 있던 글, 바뀐 글) 로 적은 것만 바뀌는가. 적은 것이 없으면 되물어야 한다. */
  private static void exactly(List<AnswerWhole.Source> sources, String[] want) {
    AnswerWhole.Result r = AnswerWhole.of(want[0], sources, "");
    List<String> after = new ArrayList<>(java.util.Collections.nCopies(sources.size(), null));
    for (int k = 1; k < want.length; k += 3) {
      int at = 0;
      while (!sources.get(at).path().endsWith("/" + want[k])) at++;
      String was = after.get(at) == null ? sources.get(at).text() : after.get(at);
      has(was, want[k + 1]);
      after.set(at, was.replaceFirst(java.util.regex.Pattern.quote(want[k + 1]), java.util.regex.Matcher.quoteReplacement(want[k + 2])));
    }
    eq(want[0] + "\n" + r.after(), want[0] + "\n" + after);
    eq(want[0] + r.failed().isEmpty(), want[0] + (want.length > 1));
  }

  /** 글이 짚은 파일과, 새로 쓴 코드가 들어갈 자리. */
  private static void aimed() {
    String list = "<template>\n  <div>\n    <el-table :data=\"rows\">\n      <el-table-column label=\"이름\">\n        <template #default=\"{ row }\">{{ row.name }}</template>\n      </el-table-column>\n    </el-table>\n  </div>\n</template>\n\n<script>\nexport default {\n  data() {\n    return {\n      rows: [],\n      page: 1\n    }\n  },\n  methods: {\n    search() {\n      this.page = 1\n      this.rows = load(this.page)\n    }\n  }\n}\n</script>\n";
    AnswerWhole.Source order = new AnswerWhole.Source("List.vue", "/p/src/views/order/List.vue", list, false), stock = new AnswerWhole.Source("List.vue", "/p/src/views/stock/List.vue", list.replace("이름", "품목"), false);
    String column = "      <el-table-column label=\"단가\">\n        <template #default=\"{ row }\">{{ row.price }}</template>\n      </el-table-column>\n", busy = "      rows: [],\n      page: 1", saving = "search() {\n  this.busy = true\n  this.page = 1\n  this.rows = load(this.page)\n}";
    String patch = "\n<<<<<<< SEARCH\n      this.page = 1\n=======\n      this.page = 0\n>>>>>>> REPLACE\n";
    for (String[] c : new String[][]{
      // 이름이 같은 화면은 폴더로 가른다.
      {"`views/stock/List.vue`" + patch, "stock/List.vue", "this.page = 1", "this.page = 0"},
      {"`src/views/order/List.vue` 를 고칩니다.\n" + js("search() {\n  this.page = 0\n  this.rows = load(this.page)\n}"), "order/List.vue", "this.page = 1", "this.page = 0"},
      {"`views/item/List.vue`" + patch},
      {"`List.vue`" + patch},
    }) exactly(List.of(order, stock), c);
    for (String[] c : new String[][]{
      // 언어의 이름은 파일의 이름이 아니다.
      {"**JavaScript**\n" + js("search() {\n  this.page = 0\n  this.rows = load(this.page)\n}"), "order/List.vue", "this.page = 1", "this.page = 0"},
      // 슬롯은 화면의 template 이 아니다.
      {"칼럼을 추가합니다.\n\n```vue\n<el-table-column label=\"이름\">\n  <template #default=\"{ row }\">{{ row.name }}</template>\n</el-table-column>\n" + column.indent(-6) + "```", "order/List.vue", "    </el-table>\n", column + "    </el-table>\n"},
      // data 의 일부나 필드만 쓴 것은 더한다. 있던 필드는 화면이 아직 쓴다.
      {js("data() {\n  return {\n    busy: false\n  }\n}") + js(saving), "order/List.vue", busy, busy + ",\n      busy: false", "order/List.vue", "      this.page = 1\n", "      this.busy = true\n      this.page = 1\n"},
      {js("busy: false") + js(saving), "order/List.vue", busy, busy + ",\n      busy: false", "order/List.vue", "      this.page = 1\n", "      this.busy = true\n      this.page = 1\n"},
    }) exactly(List.of(order), c);

    String setup = "<script setup>\nimport { ref } from 'vue'\n\n// List.vue 의 상태\nconst rows = ref([])\n</script>\n\n<template>\n  <ul>\n    <li v-for=\"r in rows\" :key=\"r.id\">{{ r.name }}</li>\n  </ul>\n</template>\n", ul = setup.substring(setup.indexOf("<template>")).replace("<ul>", "<ul class=\"rows\">");
    // 마지막 블록인 template 을 고치면서 처음 넣는 style 도 그 뒤에 들어간다.
    exactly(List.of(front("Rows.vue", setup)), new String[]{"```vue\n" + ul + "\n<style scoped>\n.rows { color: red; }\n</style>\n```", "Rows.vue", "  <ul>", "  <ul class=\"rows\">", "Rows.vue", "  </ul>\n</template>\n", "  </ul>\n</template>\n\n<style scoped>\n.rows { color: red; }\n</style>\n"});

    // 바로 읽는 값이 아래에 있으면 그 뒤로 옮긴다.
    String effect = "  // 처음 조회\n  useEffect(() => {\n    search();\n  }, []);\n", search = "  const search = useCallback(async () => {\n    setRows(await load());\n  }, []);\n";
    String page = "import { useCallback, useEffect, useState } from 'react';\n\nexport default function Page() {\n  const [rows, setRows] = useState([]);\n\n" + effect + "\n" + search + "\n  return <Table rows={rows} />;\n}\n";
    exactly(List.of(front("Page.jsx", page)), new String[]{"의존성을 넣습니다.\n" + js("useEffect(() => {\n  search();\n}, [search]);"), "Page.jsx", effect + "\n" + search, search + "\n" + effect.replace("[]", "[search]")});

    String columns = "export const columns = [\n  { title: '이름', dataIndex: 'name' },\n  { title: '수량', dataIndex: 'qty' }\n];\n", item = "  { title: '수량', dataIndex: 'qty' }";
    exactly(List.of(front("columns.js", columns)), new String[]{"단가를 추가합니다.\n" + js(item + ",\n  { title: '단가', dataIndex: 'price' }"), "columns.js", item, item + ",\n  { title: '단가', dataIndex: 'price' }"});

    String button = "<button id=\"btnSearch\">조회</button>\n", ready = "  $('#btnSearch').on('click', function () {\n    fnSearch(1);\n  });\n", jsp = "<script>\n$(document).ready(function () {\n" + ready + "});\n\nfunction fnSearch(page) {\n  $.post('/order/list.do', { page: page }, fnDraw);\n}\n\nfunction fnDraw(res) {\n  $('#list').html(res.html);\n}\n</script>\n" + button;
    String excel = "$('#btnExcel').on('click', function () {\n  location.href = '/order/excel.do';\n});", util = "var CommonUtil = {\n  isEmpty: function (v) {\n    return !v;\n  }\n};\n", date = "date: function (v) {\n  return CommonUtil.isEmpty(v) ? '' : v.substring(0, 10);\n}";
    for (String[] c : new String[][]{
      // 이벤트는 하나뿐인 ready 에 더한다. 이미 건 이벤트이거나 다른 함수를 말했으면 묻는다.
      {"`orderList.jsp` 에 엑셀 이벤트를 추가합니다.\n" + js(excel), "orderList.jsp", ready, ready + "\n" + excel.indent(2)},
      {"```html\n" + button + button.replace("btnSearch", "btnExcel").replace("조회", "엑셀") + "```\n\n이벤트를 추가합니다.\n" + js(excel), "orderList.jsp", button, button + button.replace("btnSearch", "btnExcel").replace("조회", "엑셀"), "orderList.jsp", ready, ready + "\n" + excel.indent(2)},
      {"이벤트를 추가합니다.\n" + js(excel.replace("btnExcel", "btnSearch"))},
      {"`fnDraw` 에서 목록을 그린 뒤 겁니다.\n" + js(excel)},
      // 「A 의 X 에 추가」 는 X 를 부른다는 말이 아니다.
      {"`common.js` 의 `CommonUtil` 에 추가합니다.\n" + js(date), "common.js", "    return !v;\n  }\n", "    return !v;\n  },\n" + date.indent(2)},
      // 괄호의 짝이 맞지 않는 객체는 넣지 않는다.
      {js("var CommonUtil = {\n  isEmpty: function (v) {\n    return v == null;\n  // 이하 생략\n};")},
    }) exactly(List.of(front("orderList.jsp", jsp), front("common.js", util)), c);

    String name = "  const name = user.nickname || user.name\n", save = "export function save(data) {\n  // user.js 의 공통 검사\n  check(data)\n  return http.post('/save', data)\n}\n";
    for (String[] c : new String[][]{
      // 짚은 파일을 두고 그 이름을 쓰기만 하는 화면에 넣지 않는다.
      {"`user.js` 를 고칩니다.\n" + js("const name = user.nickname ? user.nickname + user.name : user.name")},
      // 함수와 파일을 같이 말했으면 그 안에서 같은 이름을 만드는 하나뿐인 줄을 바꾼다.
      {"`user.js` 의 `displayName` 을 고칩니다.\n" + js("const name = user.nickname ? user.nickname + user.name : user.name"), "user.js", name, "  const name = user.nickname ? user.nickname + user.name : user.name\n"},
      {"`user.js` 의 `displayName` 에 나이를 추가합니다.\n" + js("const age = user.birth ? year(user.birth) : ''")},
      // 원본에 있는 주석은 파일 이름을 적었어도 둔다. 이름만 적은 주석은 뺀다.
      {js("// user.js\n" + save.replace("'/save'", "'/user/save'")), "user.js", "'/save'", "'/user/save'"},
    }) exactly(List.of(front("user.js", "export function displayName(user) {\n" + name + "  return name + '님'\n}\n\n" + save), front("UserPage.jsx", "import { displayName } from './user'\n\nexport default function UserPage({ user }) {\n  const close = () => window.close()\n\n  return <h3 onClick={close}>{displayName(user)}</h3>\n}\n")), c);
  }

  private static void placed(List<AnswerWhole.Source> sources, String[] want) {
    AnswerWhole.Result r = AnswerWhole.of(want[0], sources, "");
    if (want.length == 1) {
      asks(want[0], sources);
      return;
    }
    if (!r.failed().isEmpty()) throw new AssertionError("되물음: " + r.failed() + "\n" + want[0]);
    Set<String> files = new TreeSet<>();
    for (int k = 1; k < want.length; k += 2) {
      String file = want[k];
      files.add(file);
      int at = 0;
      while (!sources.get(at).name().equals(file)) at++;
      has(want[0] + "\n=> " + r.after().get(at), want[k + 1]);
    }
    eq(IntStream.range(0, sources.size()).filter(k -> r.after().get(k) != null).mapToObj(k -> sources.get(k).name()).sorted().toList(), List.copyOf(files));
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
    // template 만 있는 다른 화면을 통째로 쓴 것이 아니고, import 와 마지막 함수만 쓴 것은 파일을 통째로 쓴 것이 아니다.
    AnswerWhole.Result only = AnswerWhole.of(answer, List.of(front("Empty.vue", "<template>\n  <div class=\"empty\">\n    <slot />\n  </div>\n</template>\n"), front("OrderList.vue", list)), "");
    eq(only.failed(), List.of());
    has(only.after().get(1), "<button @click=\"excel\">", "function excel() {", "onMounted(search)");
    String api = "import http from '@/http'\n\nexport const list = () => http.get('/a')\n\nexport const save = (d) => {\n  return http.post('/a', d)\n}\n";
    merged("stock.js", api, api.replace("export const list = () => http.get('/a')\n\n", "").replace("'/a', d", "'/b', d"), api.replace("'/a', d", "'/b', d"));
    // 이름이 같은 types 파일을 import 하는 api 파일도 제목이 짚은 파일이다.
    String calls = "import { api } from '@common/lib/api'\nimport type { Notice } from '@/types/notice'\n\nexport const noticeApi = {\n  /** 목록 */\n  list() {\n    return api.get<Notice[]>('/notices')\n  },\n  /** 삭제 */\n  remove(id: number) {\n    return api.delete<void>(`/notices/${id}`)\n  }\n}\n";
    String types = "export interface Notice {\n  id: number\n  title: string\n}\n\nexport interface NoticeSearch {\n  keyword: string\n  page: number\n}\n";
    String stat = calls.replace("{ Notice }", "{ Notice, NoticeStat }").replace("  /** 삭제 */", "  /** 통계 */\n  stat() {\n    return api.get<NoticeStat[]>('/notices/stat')\n  },\n  /** 삭제 */");
    String more = types.replace("\n\nexport interface NoticeSearch", "\n\nexport interface NoticeStat {\n  count: number\n}\n\nexport interface NoticeSearch");
    AnswerWhole.Result two = AnswerWhole.of("### notice.ts\n```ts\n" + stat + "```\n\n### notice.ts\n```ts\n" + more + "```", List.of(new AnswerWhole.Source("notice.ts", "/p/src/api/notice.ts", calls, false), new AnswerWhole.Source("notice.ts", "/p/src/types/notice.ts", types, false)), "통계 추가해줘");
    eq(two.failed(), List.of());
    eq(two.after().get(0).strip(), stat.strip());
    has(two.pieces().stream().filter(p -> p.source() == 1).map(AnswerWhole.Piece::code).collect(java.util.stream.Collectors.joining()), "interface NoticeStat {");
    // 어느 화면의 줄도 남아 있지 않으면 되묻는다.
    eq(AnswerWhole.of("```vue\n<template>\n  <p>안내</p>\n</template>\n```", List.of(front("OrderList.vue", list), front("BaseGrid.vue", grid)), "").failed().size(), 1);
  }

  private static void omissions() {
    // 있던 코드를 말로 대신했으면 어떤 말이든 넣지 않는다.
    for (String note : List.of("// 변경 없음", "// (변경 없음)", "// 수정 없음", "// 이전과 동일", "// 동일", "// 그대로", "// 이 부분은 기존과 동일합니다", "// 위 코드와 동일", "// 원래 코드", "// 저장 로직은 기존과 동일", "// 중간 생략", "// [기존 코드]", "// --- 기존 코드 ---", "// 이하 기존 코드", "// 기존 코드는 변경하지 않습니다", "// 기존 로직 수행", "// unchanged", "// same as before", "// no changes", "// keep existing code", "// your existing code here", "/*\n   * 기존 로직과 동일\n   */")) {
      asked("OrderList.vue", ORDERS, "async save(row) {\n  if (!row.orderNo) return\n  " + note + "\n}");
      asked("OrderList.vue", ORDERS, "async save(row) {\n  if (!row.orderNo) return\n  " + note + "\n  this.search()\n}");
      asked("OrderList.vue", ORDERS, "async save(row) {\n  " + note + "\n  this.saved = true\n}");
      asked("OrderList.vue", ORDERS, ORDERS.replace("res.data", "res.data || []").replaceAll("(?s)      await saveOrder\\(row\\).*?this\\.search\\(\\)\n", "      " + note + "\n"));
      asked("StockList.vue", STOCK, "onMounted(() => {\n  " + note + "\n  rows.value = []\n})");
      asked("OrderList.vue", ORDERS, "data() {\n  return {\n    form: {\n      " + note + "\n      memo: ''\n    }\n  }\n}");
    }
    asked("OrderList.vue", ORDERS, "async save(row) { /* 기존 코드 */ }");
    asked("OrderList.vue", ORDERS, "async save(row) {\n  // 기존 조건 유지\n  this.saved = true\n}");
    String routes = "const routes = [\n  { path: '/order', name: 'Order', component: () => import('@/views/OrderList.vue') },\n  { path: '/stock', name: 'Stock', component: () => import('@/views/StockList.vue') }\n]\nexport default routes\n";
    asked("index.js", routes, "const routes = [\n  // 기존 라우트\n  { path: '/item', name: 'Item', component: () => import('@/views/ItemList.vue') }\n]");
    asked("OrderList.vue", ORDERS, "async save(row) {\n  // 기타 로직\n}");
    // 있던 코드가 다 있으면 같은 말을 적은 주석은 설명이다.
    String res = "      const res = await fetchOrders(this.cond)\n", rows = "      this.rows = res.data\n";
    for (String note : List.of("기존 조건 유지", "기존 값과 동일", "기존 선택은 그대로 유지", "결과가 없으면 기존 목록 유지", "나머지 항목", "기존 로직 유지", "기존 조회 로직", "기존과 동일하게 조회한다", "keep existing rows")) {
      for (String[] to : new String[][]{{res, rows.replace("res.data", "res.data || []")}, {res.replace("this.cond", "{ ...this.cond, page: 1 }"), rows}, {res + "      if (!res.data) return\n", rows}, {"      this.busy = true\n" + res, rows}}) {
        String want = ORDERS.replace(res + rows, "      // " + note + "\n" + to[0] + to[1]);
        String code = want.substring(want.indexOf("    async search"), want.indexOf(",\n    async save"));
        merged("OrderList.vue", ORDERS, code, want);
        lost("OrderList.vue", ORDERS, want, null);
        AnswerWhole.Result r = AnswerWhole.of("`OrderList.vue` 의 search\n<<<<<<< SEARCH\n" + res + rows + "=======\n      // " + note + "\n" + to[0] + to[1] + ">>>>>>> REPLACE\n", List.of(front("OrderList.vue", ORDERS)), "");
        eq(List.of(r.after().get(0), r.lost(), r.failed()), List.of(want, List.of(), List.of()));
      }
    }
    String spread = ORDERS.replace("      await saveOrder(row)\n", "      await saveOrder({\n        // 기존 값 유지\n        ...row,\n        useYn: 'Y'\n      })\n");
    lost("OrderList.vue", ORDERS, spread, null);
    lost("OrderList.vue", ORDERS, ORDERS.replace("    <el-table :", "    <!-- 기존 목록 유지 -->\n    <el-table border :"), null);
    // 자바와 쿼리도 같다. 지웠다고 적은 주석은 줄인 것이 아니다.
    String check = "    check(cond);\n    return mapper.selectStockList(cond);\n";
    eq(AnswerLoss.of("StockService.java", JAVA, JAVA.replace(check, "    // 기존 로직 유지\n" + check.replace("    return", "    cond.setPage(1);\n    return"))), List.of());
    has(AnswerLoss.of("StockService.java", JAVA, JAVA.replace(check, "    cond.setPage(1);\n    // 기존과 동일\n")).toString(), "줄여 쓴 곳");
    eq(ei.db.front.AiEdits.apply(JAVA, "```java\n" + JAVA.replace(check, "    cond.setPage(1);\n    // 변경 없음\n") + "```").applied(), 0);
    eq(ei.db.front.AiEdits.omitted("a() {\n  confirm(x);\n  b();\n}", "a() {\n  // 기존 confirm 로직 제거\n  b();\n}"), false);
    String and = "     AND s.USE_YN = 'Y'\n     AND s.DEL_YN = 'N'\n", sql = "<mapper><select id=\"a\">\n  SELECT s.QTY\n    FROM TB_STOCK s\n   WHERE s.PLANT_CD = #{plantCd}\n" + and + "</select></mapper>";
    for (String note : List.of("     -- 기존 조건 유지\n", "     /* 기존과 동일 */\n", "     <!-- 기존 조건 유지 -->\n")) {
      eq(AnswerLoss.of("a.xml", sql, sql.replace(and, note + and + "     AND s.WARE_CD = #{wareCd}\n")), List.of());
      has(AnswerLoss.of("a.xml", sql, sql.replace(and, "     AND s.WARE_CD = #{wareCd}\n" + note)).toString(), "줄여 쓴 곳");
    }
    // 새 파일은 견줄 것이 없어, 아래에 코드가 없을 때만 줄인 것이다.
    eq(ei.db.front.AiEdits.elided("", "class A {\n  // 기존 필드\n  int a;\n  // 기존 값 유지\n  int b;\n}"), false);
    eq(ei.db.front.AiEdits.elided("", "class A {\n  void a() {\n    // 기존 로직 유지\n  }\n}"), true);

    // 모양이나 이름만 바꾼 함수는 없어진 것이 아니다.
    String rowsOf = "const rows = ref([])\nasync function search() {\n  rows.value = await getRows()\n}\n";
    for (String to : List.of("const search = async () => (rows.value = await getRows())\n", "const search = () => getRows().then((r) => (rows.value = r))\n", "const search = debounce(async () => {\n  rows.value = await getRows()\n}, 300)\n", "// 목록\nasync function load() {\n  rows.value = await getRows()\n}\n")) eq(AnswerLoss.of("rows.js", "export " + rowsOf, "export const rows = ref([])\n" + to).toString().contains("없어진 메서드"), false);
    has(AnswerLoss.of("rows.js", rowsOf, "const rows = ref([])\nfunction load() {\n  rows.value = []\n}\n").toString(), "없어진 메서드: search");
    has(AnswerLoss.of("A.vue", "<script>\nexport default {\n  created() {\n    this.a()\n  }\n}\n</script>\n", "<script>\nexport default {\n  mounted() {\n    this.a()\n  }\n}\n</script>\n").toString(), "없어진 메서드: created");
    lost("StockList.vue", STOCK.replace("onMounted(() => {\n  search()\n})", "watch(rows, search)"), STOCK.replace("onMounted(() => {\n  search()\n})", "const stop = watch(rows, search)"), null);
    // 값에 중괄호가 겹친 JSX 태그도 읽는다.
    String page = "export default function Page({ onOpen, form }) {\n  return <Form.Item name=\"nm\" onClick={onOpen}><input {...form.register('nm')} /></Form.Item>;\n}\n";
    for (String[] to : new String[][]{{"onClick={onOpen}", "onClick={onOpen} style={{ width: 100 }}"}, {"onClick={onOpen}", "onDoubleClick={onOpen}"}, {"onClick={onOpen}", "onClick={() => { onOpen(); }}"}, {"onClick={onOpen}", "onClick={onOpen} rules={[{ required: true, validator: (r, v) => { if (!v) { return { a: 1 }; } } }]}"}, {"'nm')", "'nm', { required: true })"}}) eq(AnswerLoss.of("Page.jsx", page, page.replace(to[0], to[1])), List.of());
    has(AnswerLoss.of("Page.jsx", page, page.replace(" onClick={onOpen}", " style={{ width: 100 }}")).toString(), "빠진 태그 속성: <Form.Item onClick>");
    // 태그를 다른 태그나 반복으로 바꾸고, 속성을 같은 일을 하는 것으로 바꾸고, 함수를 다른 이벤트로 옮긴 것은 빠진 것이 아니다.
    String tags = "<template>\n  <el-dialog title=\"휴가\" :visible.sync=\"open\" @closed=\"reset\">\n    <input v-model.number=\"amt\" type=\"number\" />\n    <option label=\"연차\" value=\"01\" />\n    <option label=\"반차\" value=\"02\" />\n    <button @click=\"save\">저장</button>\n  </el-dialog>\n</template>\n";
    for (String[] to : new String[][]{{"title=\"휴가\"", ":title=\"title\""}, {":visible.sync", "v-model:visible"}, {"v-model.number", "v-model"}, {"@closed", "@close"}, {"    <option label=\"연차\" value=\"01\" />\n    <option label=\"반차\" value=\"02\" />\n", "    <option v-for=\"c in codes\" :key=\"c.code\" :label=\"c.name\" :value=\"c.code\" />\n"}, {"<button @click=\"save\">저장</button>", "<icon-button icon=\"save\" />"}}) eq(AnswerLoss.of("A.vue", tags, tags.replace(to[0], to[1])), List.of());
    for (String[] to : new String[][]{{" @closed=\"reset\"", "", "<el-dialog @closed>"}, {" type=\"number\"", "", "<input type>"}, {"    <button @click=\"save\">저장</button>\n", "", "<button>, <button @click>"}, {"    <option label=\"반차\" value=\"02\" />\n", "", "<option>, <option label>, <option value>"}}) eq(AnswerLoss.of("A.vue", tags, tags.replace(to[0], to[1])), List.of("빠진 태그 속성: " + to[2]));
    eq(AnswerLoss.of("Page.tsx", "const a = useState<Row>(b);\n", "const a = useState<Row | null>(b);\n"), List.of());
    // 더 자세히 쓴 주석은 빠진 것이 아니다.
    eq(AnswerLoss.of("a.js", "/** 저장 */\nfunction a() {}\n", "/** 값을 저장하고 다시 조회한다 */\nfunction a() {}\n"), List.of());
    has(AnswerLoss.of("a.js", "/** 저장 */\nfunction a() {}\n", "/** 조회 */\nfunction a() {}\n").toString(), "빠진 주석: 저장");
    eq(AnswerLoss.of("a.js", "function a() {\n  // TODO Auto-generated method stub\n}\n", "function a() {\n}\n"), List.of());
  }

  /** 통째로 쓴 답의 빠진 것이 want 하나인가. want 가 null 이면 없어야 한다. */
  private static final String CONTRACT = """
      <!-- 계약 목록 -->
      <select id="selectContractList" parameterType="ContractCond" resultType="ContractDto">
        SELECT C.CONT_NO
             , C.VEND_CD
             , V.VEND_NM
             , NVL(C.CONT_AMT, 0) AS CONT_AMT
          FROM TB_CONT C
             , TB_VEND V
         WHERE C.VEND_CD = V.VEND_CD(+)
           AND V.DEL_YN(+) = 'N'
           AND C.DEL_YN = 'N'
           AND C.SITE = #{site}
           AND (C.STAT_CD = '10' OR C.STAT_CD = '20')
        <if test="vendCd != null and vendCd != ''">
           AND C.VEND_CD = #{vendCd}
        </if>
           AND C.CONT_DT BETWEEN #{fromDt} AND #{toDt}
         ORDER BY C.CONT_NO DESC
      </select>
      <sql id="alive">
           AND C.DEL_YN = 'N'
      </sql>
      <update id="updateContract">
        UPDATE TB_CONT
           SET SITE = #{site}
             , AMT = 0
             , UPD_DT = SYSDATE
         WHERE CONT_NO = #{contNo}
           AND SITE = #{site}
      </update>
      <select id="selectContractHist" resultType="ContractDto">
        SELECT A.CONT_NO FROM TB_CONT A WHERE A.DEL_YN = 'N' AND A.CONT_NO = #{contNo}
        UNION ALL
        SELECT A.CONT_NO FROM TB_CONT_HIST A WHERE A.DEL_YN = 'N' AND A.CONT_NO = #{contNo}
      </select>
    """;
  private static final String SHIP = """
    package a.ship;

    import a.ship.ShipDto;
    import java.util.ArrayList;
    import java.util.List;

    /** 출하. */
    @Service
    public class ShipService {
      @Resource(name = "shipMapper")
      private ShipMapper shipMapper;
      private static final int LIMIT = 10;

      @GetMapping("/list")
      @Transactional(rollbackFor = Exception.class)
      public List<ShipDto> selectShipList(@Valid @RequestBody ShipDto dto) {
        if (dto == null) throw new IllegalArgumentException("없음");
        List<ShipDto> out = new ArrayList<>(shipMapper.selectShipList(dto));
        shipMapper.updateRead(dto);
        shipMapper.insertShipLog(dto);
        return out;
      }

      @Override @PreAuthorize("x")
      public int deleteShip(String no) {
        try {
          return shipMapper.deleteShip(no);
        } catch (DuplicateKeyException e) {
          throw new BizException("이미 있음");
        }
      }
    }
    """;

  /** 빠진 것은 알리고(want), 같은 일을 하게 고친 것은 조용하다(null). */
  private static void losses() {
    String mapper = "<mapper namespace=\"a.b\">\n" + CONTRACT + "</mapper>\n";
    String site = "       AND C.SITE = #{site}\n";
    String del = "       AND C.DEL_YN = 'N'\n       AND C.SITE";
    String dates = "C.CONT_DT BETWEEN #{fromDt} AND #{toDt}";
    String stat = "(C.STAT_CD = '10' OR C.STAT_CD = '20')";
    String from = "      FROM TB_CONT C\n         , TB_VEND V\n     WHERE C.VEND_CD = V.VEND_CD(+)\n       AND V.DEL_YN(+) = 'N'\n";
    String ansi = "      FROM TB_CONT C\n      LEFT JOIN TB_VEND V ON V.VEND_CD = C.VEND_CD AND V.DEL_YN = 'N'\n     WHERE 1 = 1\n";
    for (String[] c : new String[][]{
      // 조건: 같은 파라미터 · 칼럼을 다른 쿼리나 다른 별칭이 써도 빠진 것이다.
      {site, "", "selectContractList 빠진 조건: C.SITE = #{site}"},
      {del, "       AND C.SITE", "selectContractList 빠진 조건: C.DEL_YN = 'N'"},
      {del, "       AND EXISTS (SELECT 1 FROM TB_ITEM I WHERE I.CONT_NO = C.CONT_NO AND I.DEL_YN = 'N')\n       AND C.SITE", "빠진 조건: C.DEL_YN = 'N'"},
      {"       AND " + stat + "\n", "", "빠진 조건: C.STAT_CD = '10', C.STAT_CD = '20'"},
      {"       AND " + dates + "\n", "", "빠진 조건: C.CONT_DT BETWEEN #{fromDt} AND #{toDt}"},
      {"TB_CONT_HIST A WHERE A.DEL_YN = 'N' AND", "TB_CONT_HIST A WHERE", "selectContractHist 빠진 조건: A.DEL_YN = 'N'"},
      {"     WHERE CONT_NO = #{contNo}\n       AND SITE = #{site}\n", "     WHERE CONT_NO = #{contNo}\n", "updateContract 빠진 조건: SITE = #{site}"},
      {"         , AMT = 0\n", "", "updateContract 빠진 칼럼 · 테이블: AMT"},
      {"C.SITE = #{site}", "#{site} = C.SITE", null},
      {del, "    <include refid=\"alive\"/>\n       AND C.SITE", null},
      {del, "    <if test=\"delYn != null\">\n       AND C.DEL_YN = #{delYn}\n    </if>\n       AND C.SITE", null},
      {stat, "C.STAT_CD IN ('10', '20')", null},
      {stat, "C.STAT_CD IN <foreach collection=\"stats\" item=\"s\" open=\"(\" separator=\",\" close=\")\">#{s}</foreach>", null},
      {dates, "C.CONT_DT >= #{fromDt}\n       AND C.CONT_DT <![CDATA[<=]]> #{toDt}", null},
      {dates, "C.CONT_DT >= TO_DATE(#{fromDt}, 'YYYYMMDD')\n       AND C.CONT_DT &lt; TO_DATE(#{toDt}, 'YYYYMMDD') + 1", null},
      {"     WHERE C.VEND_CD = V.VEND_CD(+)\n", "         , TB_ITEM I\n     WHERE C.VEND_CD = V.VEND_CD(+)\n       AND C.CONT_NO = I.CONT_NO(+)\n", null},
      // 조인 · 정렬 · 페이징
      {"V.VEND_CD(+)", "V.VEND_CD", "빠진 외부 조인: C.VEND_CD = V.VEND_CD (+)"},
      {"     ORDER BY C.CONT_NO DESC\n", "", "빠진 ORDER BY: C.CONT_NO DESC"},
      {from, ansi, null},
      {"    SELECT C.CONT_NO\n", "    SELECT * FROM (SELECT ROWNUM RN, X.* FROM (\n    SELECT C.CONT_NO\n", "C.CONT_NO DESC\n", "C.CONT_NO DESC\n    ) X WHERE ROWNUM &lt;= #{last}) WHERE RN > #{first}\n", null},
      // 조회 칼럼
      {"         , NVL(C.CONT_AMT, 0) AS CONT_AMT\n", "         , C.CONT_AMT\n", "식이 달라진 칼럼: CONT_AMT"},
      {"NVL(C.CONT_AMT, 0) AS CONT_AMT", "TO_CHAR(COALESCE(C.CONT_AMT, 0), 'FM999,999') AS contAmt", null},
      {"         , V.VEND_NM\n", "         , (SELECT V.VEND_NM FROM TB_VEND V WHERE C.VEND_CD = V.VEND_CD) AS VEND_NM\n", null},
      // 태그
      {"<if test=\"vendCd != null and vendCd != ''\">", "<if test=\"vendCd != null\">", "빠지거나 바뀐 태그 · 조건: <if test="},
      {"<if test=\"vendCd != null and vendCd != ''\">", "<if test='vendCd != null and vendCd != \"\" and vendCd != \"ALL\"'>", null},
      {" parameterType=\"ContractCond\"", "", null},
      {"resultType=\"ContractDto\">\n    SELECT C", "resultType=\"map\">\n    SELECT C", "resultType=\"ContractDto\""},
      {"  <!-- 계약 목록 -->\n", "", "빠진 주석: 계약 목록"},
      {"id=\"selectContractHist\"", "id=\"selectContractLog\"", null},
      {"<update id=\"updateContract\">", "<update id=\"changeContract\">", "SET SITE = #{site}\n         , AMT = 0\n", "SET AMT = 0\n", "updateContract 이(가) 없어졌다"},
    }) lost("a.xml", mapper, c);
    // 정렬 항목 하나만 빠진 것. 새 항목으로 바꾼 것은 고친 것이다.
    for (String[] c : new String[][]{
      {"C.REG_DT DESC, C.CONT_NO", "C.CONT_NO", "빠진 ORDER BY: C.REG_DT DESC"},
      {"C.CONT_NO DESC\n", "C.CONT_NO\n", null},
      {"C.REG_DT DESC", "C.UPD_DT DESC", null},
      {"C.REG_DT DESC", "C.SITE, REG_DT DESC", null},
      {"     ORDER BY C.REG_DT DESC, C.CONT_NO DESC\n", "", "SELECT C.CONT_NO\n", "SELECT ROW_NUMBER() OVER (ORDER BY C.REG_DT DESC, C.CONT_NO DESC) AS RN\n         , C.CONT_NO\n", null},
    }) lost("a.xml", mapper.replace("ORDER BY C.CONT_NO DESC", "ORDER BY C.REG_DT DESC, C.CONT_NO DESC"), c);
    // choose 를 if 로 풀어 쓴 것과 otherwise 의 조건만 잃은 것
    String choose = "<choose>\n<when test=\"yn != null\">\nAND C.YN = #{yn}\n</when>\n<otherwise>\nAND C.YN = 'Y'\n</otherwise>\n</choose>";
    String unfold = "<if test=\"yn != null\">\nAND C.YN = #{yn}\n</if>\n<if test=\"yn == null\">\nAND C.YN = 'Y'\n</if>";
    String chosen = mapper.replace(site, site + choose + "\n");
    lost("a.xml", chosen, new String[]{choose, unfold, null});
    lost("a.xml", chosen, new String[]{choose, unfold.substring(0, unfold.indexOf("<if test=\"yn == null")), "빠진 조건: C.YN = 'Y'"});
    lost("a.xml", chosen, new String[]{"<otherwise>\nAND C.YN = 'Y'\n</otherwise>\n", "", "<otherwise>"});
    // 말한 대로 바꾼 별칭 · 결과 타입 · 정렬 · 주석
    String named = mapper.replace("NVL(C.CONT_AMT, 0) AS CONT_AMT", "NVL(C.CONT_AMT, 0) AS totalAmt");
    has(AnswerLoss.of("a.xml", mapper, named).toString(), "빠진 칼럼 · 테이블: CONT");
    eq(AnswerLoss.of("a.xml", mapper, named, "금액 별칭을 TOTAL_AMT 로 바꿔줘", Set.of()), List.of());
    String map = mapper.replace("resultType=\"ContractDto\">\n    SELECT C", "resultType=\"egovMap\">\n    SELECT C");
    eq(AnswerLoss.of("a.xml", mapper, map, "결과를 egovMap 으로 바꿔줘", Set.of()), List.of());
    eq(AnswerLoss.of("a.xml", mapper, map, "목록이 느려", Set.of()).size(), 1);
    lost("a.xml", mapper.replace(from, ansi), new String[]{"LEFT JOIN", "JOIN", "빠진 외부 조인: TB_VEND"});
    // 두 쿼리가 쓰던 조각으로 조건을 옮긴 것과 조각에서 뺀 것
    String shared = mapper.replace("       AND C.SITE = #{site}\n", "       AND C.SITE = #{site}\n        <include refid=\"alive\"/>\n").replace("       AND C.DEL_YN = 'N'\n       AND C.SITE", "       AND C.SITE");
    lost("a.xml", shared, new String[]{"       AND C.SITE = #{site}\n", "", "       AND C.DEL_YN = 'N'\n", "       AND C.DEL_YN = 'N'\n       AND C.SITE = #{site}\n", null});
    lost("a.xml", shared, new String[]{"       AND C.DEL_YN = 'N'\n", "", "alive 빠진 조건: C.DEL_YN = 'N'"});
    // 별칭을 바꾼 것
    eq(AnswerLoss.of("a.xml", mapper, mapper.replaceAll("\\bV\\.", "D.").replace("TB_VEND V", "TB_VEND D")), List.of());

    String list = "public List<ShipDto> selectShipList(";
    for (String[] c : new String[][]{
      {"    shipMapper.insertShipLog(dto);\n", "", "빠진 호출: shipMapper.insertShipLog"},
      {"    shipMapper.updateRead(dto);\n    shipMapper.insertShipLog(dto);\n", "    shipMapper.updateRead(dto);\n", "new ArrayList<>(", "check(shipMapper.selectAuth(dto), ", "빠진 호출: shipMapper.insertShipLog"},
      {"insertShipLog(dto)", "insertShipLogs(List.of(dto))", null},
      {"@Transactional(rollbackFor = Exception.class)", "@Transactional", "빠진 어노테이션 옵션: @Transactional(rollbackFor)"},
      {"@Override @PreAuthorize(\"x\")", "@Override", "빠진 어노테이션: @PreAuthorize"},
      {"@Valid @RequestBody", "@RequestBody", "빠진 어노테이션: @Valid"},
      {"@Valid", "@Validated", null},
      {"@GetMapping", "@PostMapping", null},
      {"  @GetMapping(\"/list\")\n", "", "빠진 어노테이션: @GetMapping"},
      {"@GetMapping(\"/list\")\n  @Transactional", "@GetMapping(\"/list\") @Transactional", null},
      {"@Service\n", "@Service\n@RequiredArgsConstructor\n", "  @Resource(name = \"shipMapper\")\n  private ShipMapper", "  private final ShipMapper", null},
      {"  private static final int LIMIT = 10;\n", "", "빠진 필드: LIMIT"},
      {"int LIMIT", "int ROW_LIMIT", null},
      {"private ShipMapper shipMapper", "private ShipMapper mapper", " shipMapper.", " mapper.", "(shipMapper.", "(mapper.", null},
      {"    } catch (DuplicateKeyException e) {\n      throw new BizException(\"이미 있음\");\n    }\n", "    } finally {\n    }\n", "빠진 예외 처리: new BizException"},
      {"new IllegalArgumentException(\"없음\")", "new BizException(\"없음\")", null},
      {"if (dto == null) throw new IllegalArgumentException(\"없음\");", "Objects.requireNonNull(dto);", null},
      {"import java.util.ArrayList;\nimport java.util.List;\n", "import java.util.*;\n", null},
      {"import a.ship.ShipDto;\n", "", null},
      {"import java.util.List;\n", "", "쓰는데 빠진 import: List"},
      {list, "public List<ShipDto> getShipList(", null},
      {list, "public List<ShipDto> getShipList(", "    shipMapper.updateRead(dto);\n", "", "없어진 메서드: selectShipList"},
    }) lost("ShipService.java", SHIP, c);

    // 날짜 타입으로 바꾼다고 했으면 != '' 를 뺀 조건, 여러 값을 받게 고친 조건은 바꾼 것이다.
    String day = "<select id=\"a\">SELECT 1 FROM TB_A A WHERE 1 = 1 <if test=\"fromDt != null and fromDt != ''\">AND A.DT = #{fromDt}</if></select>";
    String noBlank = day.replace(" and fromDt != ''", "");
    eq(AnswerLoss.of("a", day, noBlank, day, noBlank, "날짜 LocalDate 로"), List.of());
    has(AnswerLoss.of("a", day, noBlank, day, noBlank, "속도 개선").toString(), "빠지거나 바뀐 태그");
    String days = day.replace("fromDt != null and fromDt != ''", "fromDts != null and fromDts.size() > 0").replace("= #{fromDt}", "IN <foreach collection=\"fromDts\" item=\"d\" open=\"(\" separator=\",\" close=\")\">#{d}</foreach>");
    eq(AnswerLoss.of("a", day, days, day, days, ""), List.of());
    has(AnswerLoss.of("a", day, days.replace("fromDts", "toDts"), day, days.replace("fromDts", "toDts"), "").toString(), "빠지거나 바뀐 태그");

    // 되풀이한 코드를 메서드로 묶은 것. 묶으면서 한 곳을 빠뜨린 것은 빠진 것이다.
    String save = "    int n = shipMapper.insertShipLog(dto);\n    if (n == 0) throw new BizException(\"실패\");\n";
    String call = "    saveLog(dto);\n";
    String twice = "class A {\n  void a(ShipDto dto) {\n" + save + "  }\n\n  void b(ShipDto dto) {\n    check();\n" + save + "  }\n}\n";
    String helper = twice.replace(save, call).replaceFirst("}\n$", "\n  private void saveLog(ShipDto dto) {\n" + save.replace("$", "") + "  }\n}\n");
    eq(AnswerLoss.of("A.java", twice, helper), List.of());
    has(AnswerLoss.of("A.java", twice, helper.replace("check();\n" + call, "check();\n")).toString(), "빠진 예외 처리: new BizException", "빠진 호출: shipMapper.insertShipLog");
    // 어노테이션을 같은 일을 하는 것으로 바꾼 것, 빈을 바꾼 것, 숫자나 이름만 고친 주석
    String bean = "package a.api;\n\nimport io.swagger.annotations.Api;\n\n@Api(tags = \"출하\")\n@RequiredArgsConstructor\npublic class ShipApi {\n  private final HolidayService holidayService;\n\n  /** 한 번에 500건씩 */\n  @ApiOperation(\"목록\")\n  public int list(@RequestParam(required = false) String keyword) {\n    return holidayService.count(keyword);\n  }\n}\n";
    for (String[] c : new String[][]{
      {"import io.swagger.annotations.Api;", "import io.swagger.v3.oas.annotations.tags.Tag;", "@Api(tags", "@Tag(name", "@ApiOperation(", "@Operation(summary = ", null},
      {"@Api(tags = \"출하\")\n", "", "빠진 어노테이션: @Api"},
      {"@RequiredArgsConstructor\n", "", "private final", "@Autowired\n  private", null},
      {"@RequiredArgsConstructor\n", "", "빠진 어노테이션: @RequiredArgsConstructor"},
      {"HolidayService holidayService", "WorkCalendarService workCalendarService", "holidayService.count", "workCalendarService.count", null},
      {"HolidayService holidayService", "WorkCalendarService workCalendarService", "빠진 필드: holidayService"},
      {"500", "1000", null},
      {"한 번에 500건씩", "목록을 읽는다", "빠진 주석: 한 번에 500건씩"},
      {"@RequestParam(required = false) ", "@RequestParam ", "빠진 어노테이션 옵션: @RequestParam(required) keyword"},
      {"required = false", "defaultValue = \"\"", null},
      {"@RequestParam(required = false) String keyword", "ShipSearch search", "count(keyword)", "count(search)", null},
    }) lost("ShipApi.java", bean, c);
    eq(AnswerLoss.of("ShipApi.java", bean, bean.replace("(required = false)", ""), "검색어는 필수로 해줘", Set.of()), List.of());
    lost("A.java", "// 사용자 이름을 바꾼다\nclass A {}\n", new String[]{"사용자 이름을 바꾼다", "사용자의 이름과 부서를 바꾼다", "빠진 주석"});
    eq(AnswerLoss.of("A.java", "// 사용자 이름을 바꾼다\nclass A {}\n", "// 사용자의 이름과 부서를 바꾼다\nclass A {}\n", "주석 고쳐줘", Set.of()), List.of());

    // 롬복이 똑같이 만들어 주는 getter · setter · 생성자는 빠진 것이 아니다. 하는 일이 다르거나 final 이 아닌 필드의 생성자는 빠진 것이다.
    String vo = "class ShipVO {\n  private String no;\n  private final ShipMapper shipMapper;\n\n  ShipVO(ShipMapper shipMapper) {\n    this.shipMapper = shipMapper;\n  }\n\n  /** 번호를 준다. */\n  public String getNo() {\n    return no;\n  }\n\n  public void setNo(String no) {\n    this.no = no;\n  }\n}\n";
    String plain = "@Getter\n@Setter\n@RequiredArgsConstructor\nclass ShipVO {\n  private String no;\n  private final ShipMapper shipMapper;\n}\n";
    eq(AnswerLoss.of("ShipVO.java", vo, plain), List.of());
    eq(AnswerLoss.of("ShipVO.java", vo, plain.replace("@Setter\n", "")), List.of("없어진 메서드: setNo"));
    eq(AnswerLoss.of("ShipVO.java", vo.replace("return no;", "return no.trim();"), plain), List.of("없어진 메서드: getNo", "빠진 주석: 번호를 준다."));
    eq(AnswerLoss.of("ShipVO.java", vo.replace("final ", ""), plain.replace("final ", "")), List.of("없어진 메서드: ShipVO"));

    // 새 파일로 옮긴 것은 빠진 것이 아니다.
    String moved = SHIP.replace("    shipMapper.insertShipLog(dto);\n", "");
    eq(AnswerLoss.of("ShipService.java", SHIP, moved, "", Set.of("class ShipLog {\n  void add(ShipDto dto) { shipMapper.insertShipLog(dto); }\n}")), List.of());

    String port = "public interface ShipMapper {\n  List<ShipDto> selectShipList(@Param(\"dto\") ShipDto dto);\n\n  int insertShips(List<ShipDto> list) throws Exception;\n\n  int deleteShip(String no);\n}\n";
    for (String[] c : new String[][]{
      {"  int insertShips(List<ShipDto> list) throws Exception;\n\n", "", "없어진 메서드: insertShips"},
      {"insertShips(", "insertShipList(", null},
      {"int deleteShip(String no)", "int removeShip(String shipNo)", null},
      {"int deleteShip(String no)", "int removeShip(ShipDto dto)", "없어진 메서드: deleteShip"},
      {"insertShips(List<ShipDto> list) throws Exception;", "insertShips(List<ShipDto> list);\n\n  int selectShipCount(ShipDto dto);", null},
    }) lost("ShipMapper.java", port, c);
    String keyed = "public interface ShipMapper {\n  int updateStatus(@Param(\"shipNo\") String shipNo, @Param(\"status\") String status);\n}\n";
    for (String[] c : new String[][]{
      {"@Param(\"shipNo\") String shipNo, @Param(\"status\") String", "String shipNo, String", "빠진 어노테이션 옵션: @Param shipNo, @Param status"},
      {"@Param(\"shipNo\") String shipNo, @Param(\"status\") String status", "ShipDto dto", null},
      {"@Param(\"status\") String status", "@Param(\"status\") String status, @Param(\"userId\") String userId", null},
      {"@Param(\"shipNo\")", "@Param(value = \"shipNo\")", null},
    }) lost("ShipMapper.java", keyed, c);
    String dto = "@Data\npublic class ShipDto {\n  @NotNull private String shipNo;\n  private String custNm;\n  private Long shipAmt;\n}\n";
    for (String[] c : new String[][]{
      {"  private Long shipAmt;\n", "  private String dlvDt;\n", "빠진 필드: shipAmt"},
      {"  private String custNm;\n", "", "빠진 필드: custNm"},
      {"@NotNull ", "", "빠진 어노테이션: @NotNull"},
      {"@NotNull ", "@NotBlank ", null},
      {"String custNm", "String customerNm", null},
      {"Long shipAmt;", "BigDecimal shipAmt;\n  private String dlvDt;", null},
      {"@Data\n", "@Getter\n@Setter\n", null},
    }) lost("ShipDto.java", dto, c);
    lost("ShipDto.java", dto.replace("@Data", "@Getter\n@Setter"), new String[]{"@Getter\n@Setter", "@Data", null});
    lost("ShipDto.java", dto.replace("@Data", "@Getter\n@Setter"), new String[]{"@Getter\n@Setter", "@Getter", "빠진 어노테이션: @Setter"});
  }

  /** change 는 {앞 글, 뒤 글}(여러 짝)과 끝에 나올 말. null 이면 아무 말도 없어야 한다. */
  private static void lost(String name, String text, String[] change) {
    String now = text;
    for (int k = 0; k + 1 < change.length; k += 2) {
      has(now, change[k]);
      now = now.replace(change[k], change[k + 1]);
    }
    List<String> lost = AnswerLoss.of(name, text, now);
    String want = change[change.length - 1];
    if (want == null ? !lost.isEmpty() : lost.stream().noneMatch(l -> l.contains(want))) throw new AssertionError(String.join("\n→ ", change) + "\n" + lost);
  }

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

  private static void freeze() {
    // 새 스타일 파일과 화면의 묶음을 같이 쓴 답.
    String css = ".box {\n  color: red;\n}";
    AnswerWhole.Source page = front("A.vue", "<template>\n  <div>\n    <p>a</p>\n  </div>\n</template>\n");
    AnswerWhole.Result made = AnswerWhole.of("새 파일: src/a.css\n```css\n" + css + "\n```\n`A.vue`\n```vue\n" + change("    <p>a</p>", "    <p class=\"box\">a</p>") + "```\n", List.of(page), "", Set.of(css));
    eq(made.failed(), List.of());
    has(made.after().get(0), "<p class=\"box\">a</p>");
    // 별칭을 바꾸고 주석을 고쳐 쓴 쿼리.
    String select = "<select id=\"list\">\n  /* 주문 목록 */\n  SELECT A.NO\n    FROM TB_ORDER A\n   WHERE A.USE_YN = 'Y'\n</select>";
    AnswerWhole.Source orders = file("OrderMapper.xml", "<mapper namespace=\"a.OrderMapper\">\n" + select + "\n</mapper>\n");
    eq(AnswerWhole.of("```xml\n" + select.replace("A.", "O.").replace("ORDER A", "ORDER O").replace("주문 목록", "주문 내역 조회") + "\n```", List.of(orders), "주석 수정하고 별칭은 O 로 해줘").lost(), List.of());
    // 파일 이름 뒤에 이어 쓴 같은 import 묶음은 그 파일의 것이고, 모아 다시 보인 것은 되풀이다.
    String java = "package a;\n\nimport java.util.List;\n\npublic class %s {\n  List<String> %s() { return null; }\n}\n";
    List<AnswerWhole.Source> two = List.of(file("AService.java", java.formatted("AService", "find")), file("BController.java", java.formatted("BController", "show")));
    String map = change("import java.util.List;", "import java.util.List;\nimport java.util.Map;");
    String first = "`AService.java`\n```java\n" + change("  List<String> find() { return null; }", "  Map<String, Object> find() { return null; }") + "```\n```java\n" + map + "```\n";
    String next = "`BController.java`\n```java\n" + change("  List<String> show() { return null; }", "  Map<String, Object> show() { return null; }");
    for (String gap : List.of("```\n```java\n", "\n")) {
      AnswerWhole.Result r = AnswerWhole.of(first + next + gap + map + "```\n", two, "");
      eq(r.failed(), List.of());
      for (String after : r.after()) has(after, "import java.util.Map;");
    }
    AnswerWhole.Result recap = AnswerWhole.of(first + next + "```\n정리하면\n```java\n" + map + "```\n", two, "");
    hasNot(recap.after().get(1), "import java.util.Map;");
    // 앞의 코드 안에 적은 파일 이름은 다음 묶음을 말한 것이 아니다.
    AnswerWhole.Result label = AnswerWhole.of("```java\n// BController.java\nprivate String nm;\n```\n화면\n" + change("  List<String> find() { return null; }", "  List<String> find() { return List.of(); }"), two, "");
    has(label.after().get(0), "List.of()");
    // 새로 넣는 제목이 목록의 머리글과 같다.
    String jsp = "<table>\n<tr>\n<th>제목</th>\n<td><input name=\"title\"/></td>\n</tr>\n</table>\n<p>a</p>\n<p>b</p>\n<p>c</p>\n<p>d</p>\n<table>\n<tr>\n<th>번호</th>\n<th>작성자</th>\n</tr>\n</table>\n";
    String cell = "<th>작성자</th>\n<td><input name=\"regNm\"/></td>\n";
    eq(AnswerWhole.of("```jsp\n<tr>\n<th>제목</th>\n<td><input name=\"title\"/></td>\n" + cell + "</tr>\n```", List.of(front("a.jsp", jsp)), "").after().get(0), jsp.replace("\"title\"/></td>\n", "\"title\"/></td>\n" + cell));
    // 고친 줄과 함께 더한 칸이 다른 표에만 있어도 그 표에 넣지 않는다. 고친 줄이 없으면 줄이 많은 표의 것이다.
    String tables = "<table>\n<tr>\n<th>주문번호입니다</th>\n<th>고객명입니다</th>\n<th>주문일자입니다</th>\n<th>주문금액입니다</th>\n</tr>\n</table>\n<p>a</p>\n<p>b</p>\n<p>c</p>\n<p>d</p>\n<table>\n<tr>\n<th>상품코드입니다</th>\n<th>담당자입니다</th>\n</tr>\n</table>\n";
    AnswerWhole.Result changed = AnswerWhole.of("```jsp\n<th>주문번호입니다</th>\n<th>고객사입니다</th>\n<th>담당자입니다</th>\n<th>주문일자입니다</th>\n```", List.of(front("a.jsp", tables)), "");
    eq(changed.after().get(0), null);
    eq(changed.failed().size(), 1);
    eq(AnswerWhole.of("```jsp\n<th>주문번호입니다</th>\n<th>고객명입니다</th>\n<th>담당자입니다</th>\n<th>주문일자입니다</th>\n```", List.of(front("a.jsp", tables)), "").after().get(0), tables.replaceFirst("(<th>고객명입니다</th>\n)", "$1<th>담당자입니다</th>\n"));
    // 닮은 두 화면에서는 쓰는 이름을 선언한 화면의 것이다. 둘 다 선언했으면 모른다.
    String twin = "<script setup>\nconst %s = ref(false)\n</script>\n<template>\n  <div class=\"list-page\">\n    <table>\n    </table>\n  </div>\n</template>\n";
    String busy = "```html\n<BaseLoading :show=\"loading\" />\n<table>\n```";
    AnswerWhole.Result alike = AnswerWhole.of(busy, List.of(front("A.vue", twin.formatted("loading")), front("B.vue", twin.formatted("open"))), "");
    has(alike.after().get(0), "    <BaseLoading :show=\"loading\" />\n    <table>");
    eq(alike.after().get(1), null);
    eq(AnswerWhole.of(busy, List.of(front("A.vue", twin.formatted("loading")), front("B.vue", twin.formatted("loading"))), "").failed().size(), 1);
    // 이름을 말한 쿼리에 더할 <if> 는 마지막 조건 뒤에 넣는다. 이미 있는 조건이거나, 별칭이 없거나, 견준 쿼리면 넣지 않는다.
    String search = "<mapper namespace=\"a.OrderMapper\">\n\t<select id=\"selectOrders\">\n\t\tSELECT O.NO\n\t\t  FROM TB_ORDER O\n\t\t WHERE 1 = 1\n\t\t<if test=\"no != null\">\n\t\t   AND O.NO = #{no}\n\t\t</if>\n\t\t ORDER BY O.NO\n\t</select>\n</mapper>\n";
    List<AnswerWhole.Source> mapper = List.of(file("OrderMapper.xml", search));
    String when = "\n```xml\n<if test=\"%s != null\">\n   AND %s = #{nm}\n</if>\n```\n";
    AnswerWhole.Result cond = AnswerWhole.of("`selectOrders` 쿼리에 조건을 추가합니다." + when.formatted("nm", "O.NM"), mapper, "이름 조건 추가");
    eq(cond.failed(), List.of());
    eq(cond.after().get(0), search.replace("</if>\n", "</if>\n\t\t<if test=\"nm != null\">\n\t\t   AND O.NM = #{nm}\n\t\t</if>\n"));
    for (String no : List.of("`selectOrders` 쿼리에 추가합니다." + when.formatted("no", "O.NM"), "`selectOrders` 쿼리에 추가합니다." + when.formatted("nm", "C.NM"), "`selectOrders` 처럼 조건을 추가합니다." + when.formatted("nm", "O.NM"))) {
      eq(AnswerWhole.of(no, mapper, "").after().get(0), null);
      eq(AnswerWhole.of(no, mapper, "").failed().size(), 1);
    }
    // NOT EXISTS 안의 조건들에 바깥 쿼리의 조건을 넣지 않는다.
    String inner = "<mapper namespace=\"a.OrderMapper\">\n<select id=\"selectOrders\">\nSELECT O.NO FROM TB_ORDER O WHERE NOT EXISTS (SELECT 1 FROM TB_BAD B WHERE B.NO = O.NO\n<if test=\"no != null\">\n   AND B.NO = #{no}\n</if>\n)\n</select>\n</mapper>\n";
    for (String c : List.of("O.NM", "B.NM")) eq(AnswerWhole.of("`selectOrders` 쿼리에 추가합니다." + when.formatted("nm", c), List.of(file("OrderMapper.xml", inner)), "").failed().size(), c.startsWith("O") ? 1 : 0);
    // 쿼리 일부만 적은 sql 도 넣지 못했으면 알린다. 원본에 있는 것을 보인 것은 아니다.
    eq(AnswerWhole.of("`selectOrders` 의 SELECT 절에 추가합니다.\n```sql\n     , O.NM\n```", mapper, "").failed().size(), 1);
    eq(AnswerWhole.of("`selectOrders` 의 정렬은 바꾸지 않습니다.\n```sql\n ORDER BY O.NO\n```", mapper, "").failed(), List.of());
    // 고친 태그만 template 으로 감쌌다. 새 태그뿐이면 자리를 모른다.
    String vue = "<template>\n  <div class=\"page\">\n    <div class=\"search\">\n      <input v-model=\"nm\" />\n      <button @click=\"load\">조회</button>\n    </div>\n    <table>\n      <tr v-for=\"r in rows\" :key=\"r.id\">\n        <td>{{ r.id }}</td>\n        <td>{{ r.nm }}</td>\n        <td><button @click=\"edit(r)\">수정</button></td>\n        <td><button @click=\"remove(r)\">삭제</button></td>\n      </tr>\n    </table>\n  </div>\n</template>\n\n<script setup>\nconst load = () => {}\n</script>\n";
    String more = "      <button @click=\"excel\">엑셀</button>\n";
    AnswerWhole.Result part = AnswerWhole.of("```vue\n<template>\n    <div class=\"search\">\n      <input v-model=\"nm\" />\n      <button @click=\"load\">조회</button>\n" + more + "    </div>\n</template>\n```", List.of(front("A.vue", vue)), "");
    eq(part.after().get(0), vue.replace("조회</button>\n", "조회</button>\n" + more));
    eq(AnswerWhole.of("```vue\n<template>\n" + more + "</template>\n```", List.of(front("A.vue", vue)), "").failed().size(), 1);
    // 속성 없는 칸은 안의 버튼으로 고른다.
    String hide = "<td><button v-if=\"r.ok\" @click=\"remove(r)\">삭제</button></td>";
    eq(AnswerWhole.of("```vue\n" + hide + "\n```", List.of(front("A.vue", vue)), "").after().get(0), vue.replace("<td><button @click=\"remove(r)\">삭제</button></td>", hide));
    eq(AnswerWhole.of("```vue\n" + hide.replace("remove(r)", "drop(r)") + "\n```", List.of(front("A.vue", vue)), "").after().get(0), null);
    // 안 고친 문장 위의 주석은 두 번 넣지 않는다.
    String setup = "function stop(e) {\n  return false;\n}\n\n/** 공통 설정 */\n$.ajaxSetup({\n  complete: function (xhr) {\n    alert('a');\n  }\n});\n";
    merged("common.js", setup, setup.replace("return false;", "return true;").stripTrailing(), setup.replace("return false;", "return true;"));
    // 닫지 않은 템플릿 글.
    String styled = "const box = css`\n  width: 100%;\n  color: red;\n`;\n";
    asked("styles.ts", styled, "const box = css`\n  width: 50%;\n  color: red;");
    merged("styles.ts", styled, "const box = css`\n  width: 50%;\n  color: red;\n`;", styled.replace("100%", "50%"));

    // 분리하라고 해서 새 파일로 옮긴 함수 · 태그는 빠진 것이 아니다. 옮기라는 말이 없거나 새 파일에 없으면 빠진 것이다.
    String list = "<script src=\"a.js\"></script>\n<button onclick=\"fnGo()\">a</button>\n<script>\nfunction fnGo() {\n  a();\n}\n</script>\n";
    String left = "<script src=\"a.js\"></script>\n<button onclick=\"fnGo()\">a</button>\n";
    eq(AnswerLoss.of("a.jsp", list, left, "스크립트를 a.js 로 분리해줘", Set.of("function fnGo() {\n  a();\n}\n")).stream().filter(l -> l.contains("fnGo")).toList(), List.of());
    for (String[] c : new String[][]{{"조회해줘", "function fnGo() {\n  a();\n}\n"}, {"a.js 로 분리해줘", "function fnOther() {}\n"}}) eq(AnswerLoss.of("a.jsp", list, left, c[0], Set.of(c[1])).stream().anyMatch(l -> l.contains("fnGo")), true);
    // 요청의 catch 만 빠뜨렸다. 에러 처리를 바꾸라고 했으면 아니다.
    String load = "export async function load() {\n  try {\n    await get();\n  } catch (e) {\n    fail();\n  }\n}\n";
    eq(AnswerLoss.of("a.js", load, "export async function load() {\n  await get();\n}\n", "정리해줘", Set.of()), List.of("빠진 예외 처리: catch"));
    // 두 요청을 하나로 모아 한 번에 잡거나, 넘기기만 하던 .catch(reject) 를 없앤 것은 빠뜨린 것이 아니다.
    String each = "export async function init() {\n  try {\n    a = await getA();\n  } catch (e) {\n    alert(e);\n  }\n  try {\n    b = await getB();\n  } catch (e) {\n    alert(e);\n  }\n}\n";
    eq(AnswerLoss.of("a.js", each, "export async function init() {\n  try {\n    [a, b] = await Promise.all([getA(), getB()]);\n  } catch (e) {\n    alert(e);\n  }\n}\n", "정리해줘", Set.of()), List.of());
    eq(AnswerLoss.of("a.js", "export function load() {\n  return new Promise((resolve, reject) => {\n    get().then(r => resolve(r)).catch((e) => reject(e));\n  });\n}\n", "export async function load() {\n  return await get();\n}\n", "정리해줘", Set.of()), List.of());
    eq(AnswerLoss.of("a.js", load, "export async function load() {\n  await get();\n}\n", "에러 처리는 공통으로 해줘", Set.of()), List.of());
    // script setup 으로 바꾼 것과 이름을 바꾼 항목.
    eq(AnswerLoss.of("A.vue", "<script>\nexport default {\n  props: { a: String },\n  data() {\n    return { b: 1 }\n  },\n}\n</script>\n", "<script setup>\nconst props = defineProps({ a: String })\nconst b = ref(1)\n</script>\n", "script setup 으로 바꿔줘", Set.of()).stream().filter(l -> l.contains("data") || l.contains("props")).toList(), List.of());
    String grid = "const cols = [{ field: 'custNm' }]\n";
    eq(AnswerLoss.of("a.js", grid, grid.replace("custNm", "userNm"), "custNm 을 userNm 으로 바꿔줘", Set.of()), List.of());
    eq(AnswerLoss.of("a.js", grid, grid.replace("custNm", "userNm"), "custNm 옆에 userNm 을 추가해줘", Set.of()), List.of("빠진 칼럼 · 항목: custNm"));
  }

  private static void asked(String name, String text, String code) {
    AnswerWhole.Result r = AnswerWhole.of("```js\n" + code + "\n```", List.of(front(name, text)), "");
    eq(r.after().get(0), null);
    eq(r.failed().size(), 1);
  }

  private static void asks(String answer, List<AnswerWhole.Source> sources) {
    AnswerWhole.Result r = AnswerWhole.of(answer, sources, "");
    eq(r.after().stream().allMatch(java.util.Objects::isNull), true);
    eq(r.failed().size(), 1);
  }

  private static final String SHOP = """
    <?xml version="1.0"?>
    <mapper namespace="a.ShopMapper">
    \t<!-- 상점 목록 -->
    \t<select id="selectShopList" resultType="ShopDto">
    \t\tSELECT SHOP_NO

    \t\t     , SHOP_NM
    \t\t  FROM ( SELECT *
    \t\t           FROM TB_SHOP
    \t\t          WHERE DEL_YN = 'N'
    \t\t       )
    \t</select>

    \t<select id="selectShopCnt" resultType="int">
    \t\tSELECT COUNT(*)
    \t\t  FROM TB_SHOP
    \t\t WHERE DEL_YN = 'N'
    \t</select>

    \t<update id="closeShop">
    \t\tUPDATE TB_SHOP
    \t\t   SET CLOSE_YN = 'Y',  MEMO = '폐점  처리'
    \t\t WHERE SHOP_NO = #{shopNo}
    \t</update>
    </mapper>
    """;
  private static final String SHOPS = """
    package a.shop;

    public class ShopServiceImpl implements ShopService {
      private final ShopMapper shopMapper;

      /** 저장. */
      @Override
      public int save(ShopDto dto) {
        int n = 0;

        log.info("start");
        n += shopMapper.insertShop(dto);
        return n;
      }

      @Override
      public int save(ShopDto dto, String userId) {
        dto.setUserId(userId);
        log.info("start");
        return shopMapper.insertShop(dto);
      }

      @Override
      public int close(Long shopNo) {
          log.info("start");
          return shopMapper.closeShop(shopNo);
      }
    }
    """;

  private static String change(String search, String to) { return "<<<<<<< SEARCH\n" + search + "\n=======\n" + to + "\n>>>>>>> REPLACE\n"; }

  private static AnswerWhole.Source file(String name, String text) { return new AnswerWhole.Source(name, "/p/" + name, text, false); }

  private static void put(String answer, AnswerWhole.Source s, String want) { put(answer, s, want, ""); }

  private static void put(String answer, AnswerWhole.Source s, String want, String talk) {
    AnswerWhole.Result r = AnswerWhole.of(answer, List.of(s), talk);
    eq(r.failed(), List.of());
    eq(r.after().get(0), want);
    // 조각을 하나씩 교체해도 같다.
    String now = s.text();
    for (AnswerWhole.Piece p : r.pieces()) now = p.was().isBlank() ? now : ei.db.front.AiEdits.put(now, p.was(), p.code());
    if (r.pieces().stream().noneMatch(p -> p.was().isBlank())) eq(now, want);
  }

  /** 자바 · 매퍼의 묶음: 이름을 적은 쿼리 · 메서드, 되풀이한 묶음, 오버로드, 빈칸만 다른 SEARCH, 쿼리 밖의 주석. */
  private static void backend() {
    AnswerWhole.Source shop = file("ShopMapper.xml", SHOP);
    AnswerWhole.Source impl = file("ShopServiceImpl.java", SHOPS);
    String cnt = "\t\t WHERE DEL_YN = 'N'\n\t</select>";
    String cntOpen = "\t\t WHERE DEL_YN = 'N'\n\t\t   AND OPEN_YN = 'Y'\n\t</select>";
    String list = "\t\t          WHERE DEL_YN = 'N'\n";
    String listOpen = list + "\t\t            AND OPEN_YN = 'Y'\n";
    String cond = change("\t\t WHERE DEL_YN = 'N'", "\t\t WHERE DEL_YN = 'N'\n\t\t   AND OPEN_YN = 'Y'");
    // 다른 쿼리의 들여쓰기로 적어도 바로 위에 적은 쿼리에 넣는다. 이름이 없으면 글자까지 같은 곳이다.
    put("`ShopMapper.xml` 의 `selectShopList`:\n" + cond, shop, SHOP.replace(list, listOpen));
    put("조건을 더합니다.\n" + cond, shop, SHOP.replace(cnt, cntOpen));
    put("### selectShopList\n변경 후:\n```xml\n" + cond + "```\n", shop, SHOP.replace(list, listOpen));
    // 호출 · 본보기로 적은 이름은 고칠 곳이 아니다.
    put("`selectShopList` 와 같은 조건을 `selectShopCnt` 에 더합니다.\n" + cond, shop, SHOP.replace(cnt, cntOpen));
    put("건수(`selectShopCnt`)에도 더합니다. `selectShopList` 의 결과와 맞습니다.\n" + cond, shop, SHOP.replace(cnt, cntOpen));
    // 같은 묶음을 다른 쿼리에 또 쓴 것은 거기에도 넣고, 그냥 되풀이한 것은 한 번만 넣는다.
    String both = SHOP.replace(list, listOpen).replace(cnt, cntOpen);
    put("`selectShopList`\n" + cond + "\n`selectShopCnt`\n" + cond, shop, both);
    put("`selectShopList` 에 더합니다.\n" + cond + "\n건수 쿼리에도 같은 조건을 더합니다.\n" + cond, shop, both);
    put("`selectShopList` 에 더합니다.\n" + cond + "\n정리하면 다음과 같습니다.\n" + cond + "\n`selectShopList`\n" + cond, shop, SHOP.replace(list, listOpen));
    // 다른 곳에도 넣으라는데 어디인지 모르면 다시 묻는다.
    eq(AnswerWhole.of("`selectShopList` 에 더합니다.\n" + cond + "\n다른 쿼리에도 똑같이 더합니다.\n" + cond, List.of(shop), "").failed().size(), 1);
    // 「다음과 같이」 는 다른 곳에도 넣으라는 말이 아니다. 적은 쿼리에 그 줄이 없으면 다시 묻는다.
    put("`selectShopList` 에 더합니다.\n" + cond + "\n다음과 같이 고쳤습니다.\n" + cond, shop, SHOP.replace(list, listOpen));
    eq(AnswerWhole.of("`selectShopList` 에 더합니다.\n" + cond + "\n`closeShop` 에도 더합니다.\n" + cond, List.of(shop), "").failed().size(), 1);
    // 「총 건수」 만 적은 제목, 목록에 넣은 것을 건수 쿼리에도 넣으라는 말. 들여쓰기가 달라도 목록에 두 번 넣지 않는다.
    String deep = change(list.stripTrailing(), listOpen.stripTrailing());
    for (String say : List.of("**총 건수**", "2. 건수 조회", "`selectShopList` 에 넣은 조건을 건수 쿼리에도 더합니다.", "`ShopMapper.xml`: `selectShopList` 와 맞게 건수 조회에도 더합니다.")) for (String c : List.of(cond, deep)) put("`selectShopList`\n" + deep + "\n" + say + "\n" + c, shop, both);
    // 어디인지 모르는 새 설명이면 버리지 않고 다시 묻는다.
    eq(AnswerWhole.of("`selectShopList`\n" + cond + "\n엑셀에 쓰는 조회\n" + cond, List.of(shop), "").failed().size(), 1);
    // 콜론 앞에 적은 이름이 고칠 곳이다.
    put("`ShopMapper.xml` 의 `selectShopList`: 건수(`selectShopCnt`)와 다릅니다.\n" + cond, shop, SHOP.replace(list, listOpen));
    put("`selectShopList` 만 고칩니다(`selectShopCnt` 는 그대로).\n" + cond, shop, SHOP.replace(list, listOpen));
    // 앞 묶음이 더한 줄에 걸친 묶음. 앞 묶음이 바꾼 줄을 다르게 바꾸면 넣지 않는다.
    String no = "\t\t   SET CLOSE_YN = 'Y',  MEMO = '폐점  처리'";
    String where = "\n\t\t WHERE SHOP_NO = #{shopNo}";
    String mod = "\n\t\t     , MOD_DT = SYSDATE";
    put("`closeShop`: 수정일\n" + change(no, no + mod) + "\n`closeShop`: 조건\n" + change(no + where, no + where + "\n\t\t   AND DEL_YN = 'N'"), shop, SHOP.replace(no + where, no + mod + where + "\n\t\t   AND DEL_YN = 'N'"));
    eq(AnswerWhole.of("`closeShop`: 수정일\n" + change(no, no.replace("'Y'", "'N'")) + "\n`closeShop`: 조건\n" + change(no + where, no.replace("'Y'", "'X'") + where), List.of(shop), "").failed().size(), 1);
    // 질문에 「shopMapper.selectShopCnt」 로 적은 쿼리.
    put(change("WHERE DEL_YN = 'N'", "WHERE DEL_YN = 'Y'"), shop, SHOP.replace(cnt, cnt.replace("'N'", "'Y'")), "shopMapper.selectShopCnt 에서 삭제된 것만 세어줘");
    // 자바: 이름을 적은 메서드에, 질문에만 적었으면 그 메서드에.
    String log = change("    log.info(\"start\");", "    log.info(\"start\");\n    check();");
    String closed = SHOPS.replace("      log.info(\"start\");\n      return", "      log.info(\"start\");\n      check();\n      return");
    put("`ShopServiceImpl.close`\n" + log, impl, closed);
    put(log, impl, closed, "close 할 때 확인을 넣어줘");
    // 그대로 둔다고 적은 메서드는 고칠 곳이 아니다.
    for (String say : List.of("`close` 는 고치지 않습니다. 저장만 고칩니다.\n\n`ShopServiceImpl.java`", "폐점(`close`)과 조회는 이미 남기므로 저장 쪽만 고칩니다.", "`close` 말고 저장만 고칩니다.")) eq(AnswerWhole.of(say + "\n" + log, List.of(impl), "").failed().size(), 1);
    eq(AnswerWhole.of("확인을 더합니다.\n" + log, List.of(impl), "close 는 그대로 두고 저장할 때만").failed().size(), 1);
    AnswerWhole.Source built = file("ShopServiceImpl.java", SHOPS.replace("  /** 저장. */", "  public ShopServiceImpl(ShopMapper shopMapper) {\n    this.shopMapper = shopMapper;\n  }\n\n  /** 저장. */"));
    put("ShopServiceImpl 의 close 를 고칩니다.\n" + log, built, built.text().replace("      log.info(\"start\");\n      return", "      log.info(\"start\");\n      check();\n      return"));
    // 다른 묶음의 코드에 나온 메서드 이름은 고칠 곳을 말한 것이 아니다.
    eq(AnswerWhole.of(change("      return shopMapper.closeShop(shopNo);", "      return close(shopNo);") + "\n확인을 더합니다.\n" + log.replace("    log", " log"), List.of(file("ShopServiceImpl.java", SHOPS.replace("    log.info(\"start\");\n    n", "      log.info(\"start\");\n    n"))), "").failed().size(), 1);
    // 오버로드 가운데 어느 것인지 모르면 넣지 않는다. 글자까지 같은 줄이 다른 메서드에 있어도 거기에 넣지 않는다.
    eq(AnswerWhole.of("`save` 메서드\n" + change("      log.info(\"start\");", "      check();"), List.of(impl), "").failed().size(), 1);
    AnswerWhole.Result two = AnswerWhole.of("`save` 메서드\n" + log, List.of(impl), "");
    eq(two.failed().size(), 1);
    eq(two.after().get(0), null);
    // 새 오버로드를 앞에 더하고 원래 오버로드를 고친다: 고친 것은 고친 것끼리 짝이 된다.
    String head = "  @Override\n  public int close(Long shopNo) {";
    AnswerWhole.Result over = AnswerWhole.of("`ShopServiceImpl.java`\n" + change(head, "  public int close(Long shopNo, String memo) {\n    return close(shopNo);\n  }\n\n" + head) + "\n" + change("      return shopMapper.closeShop(shopNo);", "      return shopMapper.closeShop(shopNo) + 1;"), List.of(impl), "");
    AnswerWhole.Piece fresh = over.pieces().stream().filter(p -> p.code().contains("String memo")).findFirst().orElseThrow();
    AnswerWhole.Piece old = over.pieces().stream().filter(p -> p.code().contains("+ 1")).findFirst().orElseThrow();
    eq(fresh.was(), "");
    has(old.was(), "public int close(Long shopNo) {", "closeShop(shopNo);");
    hasNot(old.code(), "String memo");
    // 파라미터를 더한 메서드는 그 오버로드의 원본과 짝이 된다.
    AnswerWhole.Result more = AnswerWhole.of(change("  public int save(ShopDto dto, String userId) {", "  public int save(ShopDto dto, String userId, String ip) {"), List.of(impl), "");
    has(more.pieces().get(0).was(), "public int save(ShopDto dto, String userId) {");
    // 빈 줄을 빼고 탭을 빈칸으로 적은 SEARCH. 안 바꾼 줄은 소스 그대로다.
    String whole = SHOP.substring(SHOP.indexOf("\t<select id=\"selectShopList\""), SHOP.indexOf("\t\t       )"));
    String said = whole.replace("\n\n", "\n").replace("\t", "    ");
    put(change(said.stripTrailing(), said.replace("     , SHOP_NM\n", "     , SHOP_NM\n             , ADDR\n").stripTrailing()), shop, SHOP.replace("\t\t     , SHOP_NM\n", "\t\t     , SHOP_NM\n\t\t     , ADDR\n"));
    put(change("    int n = 0;\n    log.info(\"start\");", "    int n = 0;\n    check(dto);\n    log.info(\"start\");"), impl, SHOPS.replace("    int n = 0;\n", "    int n = 0;\n    check(dto);\n"));
    // 문자열 안의 빈칸이 다르면 같은 줄이 아니다. 문자열 밖의 빈칸은 괜찮다.
    String memo = "\t\t   SET CLOSE_YN = 'Y',  MEMO = '폐점  처리'";
    put(change(memo.replace("',  M", "', M"), memo + "\n\t\t     , MOD_DT = SYSDATE"), shop, SHOP.replace(memo, memo + "\n\t\t     , MOD_DT = SYSDATE"));
    eq(AnswerWhole.of(change(memo.replace("폐점  처리", "폐점 처리"), "\t\t   SET CLOSE_YN = 'N'"), List.of(shop), "").failed().size(), 1);
    // 자바의 여러 줄 문자열도 그대로 견준다.
    String sql = SHOPS.replace("    int n = 0;\n", "    String s = \"\"\"\n      A  B\n      \"\"\";\n");
    eq(AnswerWhole.of(change("      A B", "      C"), List.of(file("ShopServiceImpl.java", sql)), "").failed().size(), 1);
    // 화면 파일은 글자를 그대로 견준다.
    eq(AnswerWhole.of(change("const  a = 1", "const a = 2"), List.of(file("a.js", "const a = 1\n\nconst b = 2\n")), "").failed().size(), 1);
    // 쿼리 밖의 주석만 고친 것과, 주석과 쿼리를 같이 고친 것.
    String note = "\t<!-- 상점 목록 -->";
    put(change(note, "\t<!-- 열린 상점 목록 -->"), shop, SHOP.replace(note, "\t<!-- 열린 상점 목록 -->"));
    put(change(note + "\n\t<select id=\"selectShopList\" resultType=\"ShopDto\">\n\t\tSELECT SHOP_NO", "\t<!-- 열린 상점 목록 -->\n\t<select id=\"selectShopList\" resultType=\"ShopDto\">\n\t\tSELECT SHOP_NO AS NO"), shop, SHOP.replace(note, "\t<!-- 열린 상점 목록 -->").replace("SELECT SHOP_NO\n", "SELECT SHOP_NO AS NO\n"));
    put(change("\t<update id=\"closeShop\">", "\t<!-- 폐점 -->\n\t<update id=\"closeShop\">"), shop, SHOP.replace("\t<update", "\t<!-- 폐점 -->\n\t<update"));
    AnswerWhole.Result added = AnswerWhole.of(change("</mapper>", "\n\t<!-- 지역 -->\n\t<select id=\"selectArea\" resultType=\"string\">\n\t\tSELECT 1 FROM DUAL\n\t</select>\n</mapper>"), List.of(shop), "");
    eq(added.pieces().size(), 1);
    eq(added.pieces().get(0).code().lines().findFirst().orElse(""), "<!-- 지역 -->");
    has(added.text(), "selectArea`");
    // 두 메서드 사이에 넣은 새 메서드는 그 메서드만 보인다.
    AnswerWhole.Result between = AnswerWhole.of(change(head, "  @Override\n  public int open(Long shopNo) {\n    return 1;\n  }\n\n" + head), List.of(impl), "");
    eq(between.pieces().size(), 1);
    eq(between.pieces().get(0).code(), "@Override\npublic int open(Long shopNo) {\n  return 1;\n}");
    // 파일 이름 없이 계층만 말했으면 앞 묶음의 파일이 아니라 그 계층의 파일에.
    String mapper = "package a;\n\npublic interface ShopMapper {\n  int deleteShop(Long shopNo);\n}\n";
    List<AnswerWhole.Source> layers = List.of(file("ShopMapper.java", mapper), file("ShopService.java", mapper.replace("ShopMapper", "ShopService")), file("ShopController.java", "package a;\n\npublic class ShopController {\n}\n"));
    String method = change("  int deleteShop(Long shopNo);", "  int deleteShop(Long shopNo);\n  int openShop(Long shopNo);");
    AnswerWhole.Result layer = AnswerWhole.of("`ShopMapper.java`\n" + change("public interface ShopMapper {", "@Mapper\npublic interface ShopMapper {") + "\n서비스 인터페이스에 더합니다.\n" + method, layers, "");
    has(layer.after().get(1), "openShop");
    hasNot(layer.after().get(0), "openShop");
    has(AnswerWhole.of("`ShopMapper.java`\n" + change("public interface ShopMapper {", "@Mapper\npublic interface ShopMapper {") + "\n메서드를 더합니다.\n" + method, layers, "").after().get(0), "openShop");
    // 같은 묶음을 다른 계층에 또 쓴 것.
    for (String say : List.of("### 2. Service", "서비스 인터페이스도 같습니다.", "컨트롤러에서 호출할 서비스 인터페이스에 더합니다.")) {
      AnswerWhole.Result again = AnswerWhole.of("### 1. Mapper\n" + method + "\n" + say + "\n" + method, layers, "");
      eq(again.failed(), List.of());
      for (int k = 0; k < 2; k++) has(again.after().get(k), "openShop");
    }
    eq(AnswerWhole.of("### 1. Mapper\n" + method + "\n호출하는 쪽\n" + method, layers, "").failed().size(), 1);
    eq(AnswerWhole.of("### 1. Mapper\n" + method + "\n정리하면 다음과 같습니다.\n" + method, layers, "").failed(), List.of());
    // 말한 계층의 파일에 그 줄이 없으면 다시 묻고, 같은 계층을 다시 말한 것은 되풀이다.
    eq(AnswerWhole.of("### 1. Mapper\n" + method + "\n컨트롤러에도 더합니다.\n" + method, layers, "").failed().size(), 1);
    String rename = method.replace("=\n  int deleteShop(Long shopNo);\n", "=\n");
    eq(AnswerWhole.of("### 1. Mapper\n" + rename + "\n### Mapper\n" + rename, layers, "").failed(), List.of());
    // 어노테이션 매퍼의 쿼리는 그 메서드의 것이다.
    String query = "  @Select(\"\"\"\n      SELECT NO\n           , QTY\n        FROM TB_A\n      \"\"\")\n  List<Shop> findBy";
    AnswerWhole.Source noted = file("ShopMapper.java", "package a;\n\npublic interface ShopMapper {\n\n  // 이름\n" + query + "Name(String nm);\n\n  /** 지역 */\n" + query + "Area(@Param(\"cd\") String cd);\n}\n");
    int second = noted.text().lastIndexOf("           , QTY\n");
    put("`ShopMapper.java` 의 `findByArea`: 칼럼을 더합니다.\n" + change("           , QTY", "           , QTY\n           , SAFE_QTY"), noted, noted.text().substring(0, second) + "           , QTY\n           , SAFE_QTY\n" + noted.text().substring(second + "           , QTY\n".length()));
    // 다른 계층을 부르는 코드를 더한다는 말이나 변수 이름은 고칠 파일이 아니다.
    for (String say : List.of("매퍼 호출을 더합니다.", "shopMapper 로 조회합니다.")) has(AnswerWhole.of("`ShopService.java`\n" + change("public interface ShopService {", "@Deprecated\npublic interface ShopService {") + "\n" + say + "\n" + method, layers, "").after().get(1), "openShop");
    // 다시 묻는 글은 SEARCH 의 줄이 있는 파일에서 비슷한 줄을 보인다.
    String missing = change("  int deleteShop(Long no);\n}", "  }");
    AnswerWhole.Result failed = new AnswerWhole.Result("", List.of(), List.of(), List.of(), List.of(change("    log.info(\"start\");\n    int cnt = 0;", "")));
    has(AnswerWhole.again(failed, List.of(file("Other.java", "package a;\nclass Other { void a() { log.info(\"start\", 1); } }\n"), impl)), "ShopServiceImpl.java 에서 비슷한 줄이다");
    String runs = "class T {\n  void a() {\n    run();\n  }\n  void b() {\n    run();\n  }\n}\n";
    has(AnswerWhole.why("<<<<<<< SEARCH\n  run();\n=======\n  runAll();\n>>>>>>> REPLACE", List.of(file("T.java", runs))), "T.java 의 2곳(3, 6줄)에 맞는다");
    has(AnswerWhole.why("<<<<<<< SEARCH\n    go();\n=======\n    run();\n  }\n  void b() {\n>>>>>>> REPLACE", List.of(file("T.java", runs))), "T.java 의 3줄에 이미 그대로 있다");
    if (!AnswerWhole.why("<<<<<<< SEARCH\n    go();\n=======\n    stop();\n>>>>>>> REPLACE", List.of(file("T.java", runs))).isEmpty()) throw new AssertionError("까닭을 모르면 적지 않는다");
    has(AnswerWhole.again(new AnswerWhole.Result("", List.of(), List.of(), List.of(), List.of(missing)), layers), "ShopMapper.java 에서 비슷한 줄이다");
    // 통째로 쓴 쿼리들과 새 조각은 코드 블록이 나뉘어 있어도 함께 견준다. 묶음으로 고친 쿼리도 같다.
    String cols = "```xml\n<sql id=\"shopCols\">SHOP_NO, SHOP_NM</sql>\n```\n";
    String lists = "<select id=\"selectShopList\" resultType=\"ShopDto\">\n  SELECT <include refid=\"shopCols\"/>\n    FROM ( SELECT * FROM TB_SHOP WHERE DEL_YN = 'N' )\n</select>";
    String counts = "<select id=\"selectShopCnt\" resultType=\"int\">\n  SELECT COUNT(*) FROM TB_SHOP WHERE DEL_YN = 'N'\n</select>";
    eq(AnswerWhole.of(cols + "```xml\n" + lists + "\n```\n```xml\n" + counts + "\n```", List.of(shop), "").lost(), List.of());
    eq(AnswerWhole.of(cols + change("\t\tSELECT SHOP_NO\n\n\t\t     , SHOP_NM", "\t\tSELECT <include refid=\"shopCols\"/>"), List.of(shop), "").lost(), List.of());
    eq(AnswerWhole.of("```xml\n" + lists.replace("<include refid=\"shopCols\"/>", "SHOP_NO, SHOP_NM").replace(" WHERE DEL_YN = 'N'", "") + "\n" + counts + "\n```", List.of(shop), "").lost(), List.of("selectShopList 빠진 조건: DEL_YN = 'N'"));
    // 조각은 묶음으로 넣고 쿼리는 통째로 썼다.
    eq(AnswerWhole.of(change("\t<!-- 상점 목록 -->", "\t<sql id=\"shopCols\">SHOP_NO, SHOP_NM</sql>\n\t<!-- 상점 목록 -->") + "```xml\n" + lists + "\n```", List.of(shop), "").lost(), List.of());
    // 다른 매퍼의 쿼리에 있는 같은 조건은 이 매퍼의 것이 아니다.
    AnswerWhole.Source other = file("AreaMapper.xml", "<mapper namespace=\"a.AreaMapper\">\n  <select id=\"selectArea\">SELECT 1 FROM TB_AREA</select>\n</mapper>\n");
    eq(AnswerWhole.of("```xml\n" + counts.replace(" WHERE DEL_YN = 'N'", "") + "\n```\n```xml\n<select id=\"selectArea\">SELECT 1 FROM TB_AREA WHERE DEL_YN = 'N'</select>\n```", List.of(shop, other), "").lost(), List.of("selectShopCnt 빠진 조건: DEL_YN = 'N'"));
    // 「변경 전」 으로 줄여 보인 쿼리는 견주지 않는다.
    eq(AnswerWhole.of("변경 전\n```xml\n<select id=\"selectShopCnt\" resultType=\"int\">\n  SELECT ...\n</select>\n```\n변경 후\n```xml\n" + counts + "\n```", List.of(shop), "").lost(), List.of());
    // 화면의 onclick 에 적은 이름은 그 함수가 아니다.
    String page = "<table>\n<c:forEach items=\"${list}\" var=\"n\">\n  <td>${n.cnt}</td>\n</c:forEach>\n</table><b>📄</b>\n<script>\n  function fnRemove(id) {\n    go(id);\n  }\n</script>\n";
    AnswerWhole.Result button = AnswerWhole.of(change("  <td>${n.cnt}</td>", "  <td>${n.cnt}</td>\n  <td onclick=\"fnRemove(${n.no})\">삭제</td>"), List.of(file("list.jsp", page)), "");
    eq(button.pieces().size(), 1);
    has(button.pieces().get(0).was(), "<td>${n.cnt}</td>", "</table>");
    hasNot(button.pieces().get(0).code(), "go(id)");
    eq(AnswerWhole.of(change("    go(id);", "    go(id, 1);"), List.of(file("list.jsp", page)), "").pieces().get(0).code(), "function fnRemove(id) {\n  go(id, 1);\n}");
    // 이름을 적은 하나에만 넣는다.
    has(AnswerWhole.inside(SHOP, cond, "`selectShopList` 에"), listOpen);
    eq(AnswerWhole.inside(SHOP, cond, "조건을 더합니다."), null);
    eq(AnswerWhole.inside(SHOP, cond, "`selectShopList`, `selectShopCnt`"), null);
    eq(AnswerWhole.inside(SHOP, cond, "`closeShop`"), null);
    eq(AnswerWhole.inside(SHOPS, log, "save"), null);
    has(AnswerWhole.inside(SHOPS, log, "```\nclose\n```java\n"), "      check();\n");
  }

  private static void eq(Object got, Object want) { if (!java.util.Objects.equals(got, want)) throw new AssertionError("got=" + got + "\nwant=" + want); }

  private static void has(String text, String... parts) { for (String p : new ArrayList<>(List.of(parts))) if (!text.contains(p)) throw new AssertionError("없음: " + p + "\n---\n" + text); }

  private static void hasNot(String text, String... parts) { for (String p : parts) if (text.contains(p)) throw new AssertionError("있음: " + p + "\n---\n" + text); }

  /** 여러 파일을 고친 답: 코드는 모두 그 파일의 제목 아래에 있고, 코드가 옮겨 간 자리에 코드 없는 제목 · 「…추가:」 가 남지 않는다. */
  private static void shaped() {
    String mapper = "package a;\n\npublic interface ShopMapper {\n  ShopDto getShop(String no);\n\n  int insertShop(ShopDto dto);\n}\n";
    String xml = "<mapper namespace=\"a.ShopMapper\">\n  <select id=\"getShop\" resultType=\"ShopDto\">\n    SELECT SHOP_NO FROM TB_SHOP WHERE SHOP_NO = #{no}\n  </select>\n\n  <insert id=\"insertShop\">\n    INSERT INTO TB_SHOP (SHOP_NO) VALUES (#{no})\n  </insert>\n</mapper>\n";
    String service = "package a;\n\npublic class ShopService {\n  public void save(ShopDto dto) {\n    mapper.insertShop(dto);\n  }\n\n  public void close(ShopDto dto) {\n    dto.close();\n  }\n}\n";
    List<AnswerWhole.Source> from = List.of(new AnswerWhole.Source("ShopMapper.xml", "/p/ShopMapper.xml", xml, false), new AnswerWhole.Source("ShopService.java", "/p/ShopService.java", service, false), new AnswerWhole.Source("ShopMapper.java", "/p/ShopMapper.java", mapper, false));
    String one = "<<<<<<< SEARCH\n  ShopDto getShop(String no);\n=======\n  ShopDto getShop(String no);\n\n  String selectShopByKey(ShopDto dto);\n>>>>>>> REPLACE\n";
    String two = "<<<<<<< SEARCH\n  <insert id=\"insertShop\">\n=======\n  <select id=\"selectShopByKey\" resultType=\"String\">\n    SELECT SHOP_NO FROM TB_SHOP WHERE KEY_NO = #{keyNo}\n  </select>\n\n  <insert id=\"insertShop\">\n>>>>>>> REPLACE\n";
    String three = "<<<<<<< SEARCH\n    mapper.insertShop(dto);\n=======\n    if (mapper.selectShopByKey(dto) == null) mapper.insertShop(dto);\n>>>>>>> REPLACE\n";
    String four = "<<<<<<< SEARCH\n    dto.close();\n=======\n    if (dto != null) dto.close();\n>>>>>>> REPLACE\n";
    String java = "```java\n";
    for (String answer : List.of(
      // 31판에서 받은 꼴
      "## 고칠 곳\n\n`…ShopMapper.java`의 `getShop` 뒤에 키 조회 메서드 추가:\n\n" + one + "\n`…ShopMapper.xml`의 `insertShop` 앞에 키 조회 쿼리 추가:\n\n" + two + "\n`…ShopService.java`의 `save`: 같은 상점이 있으면 넣지 않는다.\n\n" + three + "\n`…ShopService.java`의 `close`: 빈 값을 거른다.\n\n" + four,
      "## 고칠 곳\n\n### 1. ShopMapper.java\n키 조회 메서드를 더합니다.\n" + java + one + "```\n\n### 2. ShopMapper.xml\n- 키 조회 쿼리 추가\n```xml\n" + two + "```\n\n### 3. ShopService.java\n1. 같은 상점이 있으면 넣지 않는다.\n" + java + three + four + "```",
      "## 고칠 곳\n\n**ShopMapper.java**\n" + java + one + "```\n\n**ShopMapper.xml**:\n```xml\n" + two + "```\n\n`a/ShopService.java` 파일:\n" + java + three + "```\n\n다음도 고칩니다:\n" + java + four + "```\n\n## 확인할 것\n- 상점 등록")) {
      AnswerWhole.Result r = AnswerWhole.of(answer, from, "같은 상점이 두 번 들어가. 고쳐줘");
      eq(r.failed(), List.of());
      String title = "";
      List<String> titles = new ArrayList<>();
      String above = "";
      boolean code = false;
      for (String line : r.text().split("\n")) {
        if (line.startsWith("```")) {
          if (!code && !title.startsWith("### Shop")) throw new AssertionError("파일 제목이 없는 코드\n" + r.text());
          code = !code;
        }
        else if (!code && line.startsWith("#")) titles.add(title = line);
        if (!code && line.matches("#.*") && above.matches("### .*|\\*\\*.*\\*\\*")) throw new AssertionError("코드 없는 제목\n" + r.text());
        if (!code && line.matches(".*[:：]$")) throw new AssertionError("코드 없이 끝난 줄: " + line + "\n" + r.text());
        if (!line.isBlank()) above = line;
      }
      if (titles.stream().filter(t -> t.startsWith("### ShopMapper.xml")).count() != 1 || titles.stream().filter(t -> t.startsWith("### ShopService.java")).count() != 1 || titles.stream().filter(t -> t.startsWith("### ShopMapper.java")).count() != 1) throw new AssertionError("파일마다 제목 하나\n" + r.text());
      if (r.text().indexOf("### ShopMapper.java") > r.text().indexOf("### ShopMapper.xml") || r.text().indexOf("### ShopMapper.xml") > r.text().indexOf("### ShopService.java")) throw new AssertionError("파일은 AI 가 고친 차례로 보인다\n" + r.text());
      if (r.text().contains("다음도 고칩니다")) throw new AssertionError(r.text());
      if (System.getProperty("shape") != null) System.out.println(r.text() + "\n\n==========\n");
    }
  }

  /** 통째로 쓴 쿼리도 어느 파일인지 말하지 않았으면 파일 제목 아래에 둔다. */
  private static void named() {
    AnswerWhole.Source file = new AnswerWhole.Source("StockMapper.xml", "/p/StockMapper.xml", MAPPER, false);
    String code = "```xml\n" + LIST.replace("s.PLANT_CD = p.PLANT_CD", "p.PLANT_CD = s.PLANT_CD").strip() + "\n```";
    has(AnswerWhole.of("조인을 바꿉니다.\n" + code + "\n\n끝", List.of(file), "").text(), "조인을 바꿉니다.\n\n### StockMapper.xml\n\n```xml\n<select", "\n\n끝");
    for (String told : List.of("### StockMapper.xml\n조인을 바꿉니다.\n", "`StockMapper.xml` 의 조인을 바꿉니다.\n")) eq(AnswerWhole.of(told + code, List.of(file), "").text(), told + code);
  }

  /** 조건의 서브쿼리를 MAX() 로 감싼 것은 칼럼이 빠진 것이 아니고, 이름이 같은 파일은 제목에 폴더가 보인다. */
  private static void same() {
    String was = "<mapper>\n<select id=\"selectPlan\">\nSELECT A.ID\n     , B.REV_NO\n  FROM TB_PLAN A\n  LEFT OUTER JOIN TB_REV B\n    ON B.REV_NO = (SELECT P.REV_NO FROM TB_PART P WHERE P.ID = A.PART_ID)\n WHERE A.USE_YN = 'Y'\n</select>\n</mapper>\n";
    List<String> lost = AnswerLoss.of("PlanMapper.xml", was, was.replace("SELECT P.REV_NO FROM", "SELECT MAX(P.REV_NO) FROM"));
    if (!lost.isEmpty()) throw new AssertionError("MAX 로 감싼 조건: " + lost);
    for (String gone : List.of(was.replace("     , B.REV_NO\n", ""), was.replace("B.REV_NO\n  FROM", "MAX(B.REV_NO)\n  FROM"))) {
      if (AnswerLoss.of("PlanMapper.xml", was, gone).isEmpty()) throw new AssertionError("조회 칼럼이 빠지거나 이름이 바뀐 것은 알린다: " + gone);
    }
    List<AnswerWhole.Source> two = List.of(new AnswerWhole.Source("List.vue", "/p/web/orderNew/List.vue", "<script setup>\nconst a = 1;\n</script>\n", false),
                                           new AnswerWhole.Source("List.vue", "/p/web/orderDetail/tab/List.vue", "<script setup>\nconst b = 1;\n</script>\n", false),
                                           new AnswerWhole.Source("Other.vue", "/p/web/orderDetail/tab/Other.vue", "<script setup>\nconst c = 1;\n</script>\n", false));
    StringBuilder answer = new StringBuilder();
    for (String[] e : new String[][]{{"orderNew/List.vue", "a"}, {"orderDetail/tab/List.vue", "b"}, {"Other.vue", "c"}}) answer.append("`").append(e[0]).append("`:\n<<<<<<< SEARCH\nconst ").append(e[1]).append(" = 1;\n=======\nconst ").append(e[1]).append(" = 2;\n>>>>>>> REPLACE\n\n");
    String text = AnswerWhole.of(answer.toString(), two, "고쳐줘").text();
    for (String title : List.of("### orderNew/List.vue (2줄)", "### tab/List.vue (2줄)", "### Other.vue (2줄)")) if (!("\n" + text).contains("\n" + title + "\n\n```")) throw new AssertionError("제목 " + title + "\n" + text);
  }
}
