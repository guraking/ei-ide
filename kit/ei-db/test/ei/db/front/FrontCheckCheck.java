package ei.db.front;

import java.util.List;

/** AI 가 고친 화면 파일이 돌지 않게 된 곳 찾기 점검. */
public final class FrontCheckCheck {
  private static final String PAGE = """
      <template>
        <div class="page">
          <base-grid ref="gridRef" :column-defs="columnDefs" :row-data="rows" @row-clicked="open">
            <template #cell="{ row, index }">{{ index }} {{ fmtQty(row.qty) }}</template>
          </base-grid>
          <li v-for="(w, i) in wares" :key="i" :title="`${w.nm} (${total})`">{{ w.nm }}</li>
          <input v-model="cond.toDt" @input="(e) => change(e.target.value)">
          <p v-if="busy && rows.length > 0">조회 중
        </div>
      </template>

      <script setup>
      import { ref, computed } from 'vue'
      import BaseGrid from '@/components/BaseGrid.vue'
      import { fmtQty } from '@/utils/format'
      import { fetchStock } from '@/api/stock'

      const gridRef = ref(null)
      const rows = ref([])
      const wares = ref([])
      const busy = ref(false)
      const cond = ref({ toDt: '' })
      const total = computed(() => rows.value.length)
      const columnDefs = [
        { field: 'stockNo', headerName: '재고번호' },
        { field: 'qty', headerName: '수량', valueFormatter: (p) => fmtQty(p.value) },
      ]

      async function search() {
        busy.value = true
        rows.value = await fetchStock(cond.value)
        busy.value = false
      }
      const change = (v) => { cond.value.toDt = v; search() }
      function open(row) { console.log(row) }
      </script>
      """;

  public static void main(String[] args) {
    eq(after(PAGE), List.of());
    // 바르게 더한 것은 아무것도 내지 않는다.
    eq(after(PAGE.replace("import { ref, computed }", "import { ref, computed, onMounted }").replace("function open(row)", "onMounted(search)\nconst wareNm = ref('')\nfunction open(row)").replace("조회 중", "{{ wareNm }}")), List.of());
    eq(after(PAGE.replace("const columnDefs = [", "const columnDefs = [{")), List.of("괄호 짝이 맞지 않는다: const columnDefs = [{"));
    eq(after(PAGE.replace("    </base-grid>\n", "")), List.of("태그 짝이 맞지 않는다: <base-grid>"));
    eq(after(PAGE.replace("function open(row)", "async function search() { rows.value = [] }\nfunction open(row)")), List.of("두 번 선언한 이름: search"));
    // 화면에서만 쓰는 import · 컴포넌트
    eq(after(PAGE.replace("import BaseGrid from '@/components/BaseGrid.vue'\n", "").replace("import { fmtQty } from '@/utils/format'\n", "").replace(", valueFormatter: (p) => fmtQty(p.value)", "")), List.of("쓰는데 빠진 import: BaseGrid, fmtQty"));
    eq(after(PAGE.replace("const total = computed(() => rows.value.length)\n", "")), List.of("없앴는데 아직 쓰는 이름: total"));
    eq(after(PAGE.replace("function open(row)", "onMounted(search)\nfunction open(row)")), List.of("import 가 없는 이름: onMounted"));
    eq(after(PAGE.replace("조회 중", "{{ wareNm }}").replace("@row-clicked=\"open\"", "@row-clicked=\"open\" @sort=\"onSort($event)\"")), List.of("script 에 없는데 화면에서 쓰는 이름: onSort, wareNm"));
    // 안 쓰게 된 것을 지운 것은 맞다.
    eq(after(PAGE.replace("const total = computed(() => rows.value.length)\n", "").replace(" (${total})", "")), List.of());
    // import 를 저절로 넣는 프로젝트
    String auto = PAGE.replace("import { ref, computed } from 'vue'\n", "");
    eq(FrontCheck.problems("StockList.vue", auto, auto.replace("function open(row)", "onMounted(search)\nfunction open(row)")), List.of());

    // Options API · JS · TS
    String options = "<template><p @click=\"go\">{{ nm }}</p></template>\n<script>\nexport default {\n  data() { return { nm: '' } },\n  methods: { go() { this.nm = 'a' } }\n}\n</script>\n";
    eq(FrontCheck.problems("A.vue", options, options.replace("nm: ''", "nm: '', cnt: 0").replace("{{ nm }}", "{{ nm }} {{ cnt }}")), List.of());
    eq(FrontCheck.problems("A.vue", options, options.replace("{{ nm }}", "{{ nm }} {{ cnt }}")), List.of("script 에 없는데 화면에서 쓰는 이름: cnt"));
    eq(FrontCheck.problems("A.vue", options.replace("export default {", "export default {\n  mixins: [base],"), options.replace("export default {", "export default {\n  mixins: [base],").replace("{{ nm }}", "{{ nm }} {{ cnt }}")), List.of());
    String js = "import request from '@/utils/request'\nconst BASE = '/stock'\nexport function list(p) { return request.get(BASE, { params: p }) }\n";
    eq(FrontCheck.problems("stock.js", js, js.replace("const BASE = '/stock'\n", "")), List.of("없앴는데 아직 쓰는 이름: BASE"));
    eq(FrontCheck.problems("stock.js", js, js + "export function save(d) { return request.post(BASE, d) }\n"), List.of());
    String ts = "export interface Stock { no: string }\nexport function pick(a: string): string\nexport function pick(a: number): string\nexport function pick(a: any): string { return `${a}` }\n";
    eq(FrontCheck.problems("stock.ts", ts, ts.replace("no: string", "no: string; qty?: number")), List.of());
    // 새로 부르는데 만들지 않은 함수 · 상수, data 에 없는 this
    eq(FrontCheck.problems("stock.js", js, js + "export const later = () => setTimeout(() => list(DELAY_MS), debounceTime(3))\n"), List.of("선언하지 않고 쓰는 이름: DELAY_MS, debounceTime"));
    eq(FrontCheck.problems("A.vue", options, options.replace("this.nm = 'a'", "this.failed = true; this.reload()").replace("{{ nm }}", "{{ nm }} {{ failed }}")), List.of("data · methods 에 없는데 this 로 쓰는 이름: failed, reload"));
    eq(FrontCheck.problems("A.vue", options, options.replace("this.nm = 'a'", "this.timer = setTimeout(() => { this.go(); this.$emit('x') }, 1)")), List.of());
    eq(FrontCheck.problems("a.java", "class A {}", "class A {"), List.of());

    int at = PAGE.indexOf("'수량'");
    eq(FrontCheck.variable("a.vue", PAGE, at, at, 50), "columnDefs");
    eq(FrontCheck.variable("a.vue", PAGE, at, at, 3), null);
    eq(FrontCheck.variable("a.vue", PAGE, PAGE.indexOf("cond.value.toDt = v"), PAGE.indexOf("cond.value.toDt = v"), 50), null);
    int[] range = FrontCheck.statement("a.vue", PAGE, "columnDefs");
    eq(PAGE.substring(range[0], range[1]).lines().count(), 4L);
    habits();
    react();
    page();
    System.out.println("FrontCheckCheck 통과");
  }

  private static final String V = "<template>\n  <p v-for=\"r in rows\" :key=\"r.id\">{{ r.nm }}</p>\n</template>\n<script setup>\nimport { ref } from 'vue'\nimport { getOrders } from './api'\nconst props = defineProps({ id: String })\nconst rows = ref([])\nasync function load() {\n  const res = await getOrders(props.id)\n  rows.value = res.data\n}\n</script>\n";

  private static List<String> v(String from, String to) {
    if (!V.contains(from)) throw new AssertionError(from);
    return FrontCheck.problems("A.vue", V, V.replace(from, to));
  }

  /** Vue 에서 흔히 틀리는 것. */
  private static void habits() {
    eq(v("rows.value = res.data", "rows = res.data").toString().contains(".value 없이 쓴 ref: rows"), true);
    eq(v("</script>", "async function first() {\n  const all = load2()\n  return all.length\n}\nasync function load2() { return (await getOrders(1)).data }\n</script>").toString().contains("await 없이 결과를 쓴 호출: load2()"), true);
    eq(v(" :key=\"r.id\"", "").toString().contains("key 가 없는 반복: "), true);
    eq(v("rows.value = res.data", "props.id = 'a'").toString().contains("props 를 직접 바꾼다: props.id"), true);
    eq(v("rows.value = res.data", "rows.value = res.data ?? []\n  const one = rows.value[0]\n  if (one) one.nm = 'a'"), List.of());
    eq(v("const res = await getOrders(props.id)\n  rows.value = res.data", "getOrders(props.id).then(res => { rows.value = res.data })"), List.of());
    eq(v("<p v-for", "<template v-for=\"g in rows\" :key=\"g.id\"><i>{{ g.nm }}</i></template>\n  <p v-for"), List.of());
  }

  private static void react() {
    String r = "import { useState } from 'react';\nimport { list } from './api';\nexport default function A({ id }) {\n  const [rows, setRows] = useState([]);\n  async function search() { setRows(await list(id)); }\n  return (\n    <div>\n      <button onClick={search}>조회</button>\n      {rows.map(r => <p key={r.id}>{r.nm}</p>)}\n    </div>\n  );\n}\n";
    eq(FrontCheck.problems("A.jsx", r, r.replace("{search}", "{save}")), List.of("선언하지 않고 쓰는 이름: save"));
    eq(FrontCheck.problems("A.jsx", r, r.replace("</button>", "")).toString().contains("태그 짝이 맞지 않는다"), true);
    eq(FrontCheck.problems("A.jsx", r, r.replace("async function", "useEffect(() => {}, []);\n  async function")).toString().contains("useEffect"), true);
    eq(FrontCheck.problems("A.tsx", r, r.replace(" key={r.id}", "")).toString().contains("key 가 없는 반복: "), true);
    eq(FrontCheck.problems("A.jsx", r, r.replace("setRows(await list(id))", "rows.push(await list(id))")).toString().contains("state 를 직접 바꾼다: "), true);
    eq(FrontCheck.problems("A.tsx", r, r.replace("<div>", "<>").replace("</div>", "</>").replace("{r.nm}", "{r.nm > 1 ? <b>{r.nm}</b> : '없음 {'}")), List.of());
    eq(FrontCheck.problems("a.ts", "export const a = 1\n", "export const a = 1\nexport { ORDER_KEY as key } from './b'\nimport { STOCK_KEY as stock } from './c'\n"), List.of());
    // 다른 모양으로 다시 선언한 이름은 없앤 것이 아니다.
    String s = "import { Order } from './types';\nconst STATUS = { A: 'a' };\nlet timer = null;\nexport function f(a) { timer = STATUS[a]; return a as Order; }\n";
    for (String to : List.of("const STATUS: Record<string, string> = {", "enum STATUS {")) eq(FrontCheck.problems("a.ts", s, s.replace("const STATUS = {", to)), List.of());
    eq(FrontCheck.problems("a.ts", s, s.replace("let timer = null;", "let timer: ReturnType<typeof setTimeout> | undefined;")), List.of());
    eq(FrontCheck.problems("a.ts", s, s.replace("import { Order } from './types';", "interface Order { a: string }")), List.of());
    eq(FrontCheck.problems("a.ts", s, s.replace("let timer = null;\n", "")).toString().contains("timer"), true);
    String b = "const row = a[0];\nfunction fnDraw() {}\nfnDraw(row);\n";
    eq(FrontCheck.problems("a.js", b, "for (const row of a) fnDraw(row);\nwindow.fnDraw = function() {};\n"), List.of());
    eq(FrontCheck.problems("a.js", "const Head = 1;\n", "const Head = function Head() { return 1; };\n"), List.of());
    eq(FrontCheck.problems("A.tsx", r, r.replace("  async function", "  const { page, ...filters } = { page: 1 };\n  const [first, ...others] = rows;\n  const opts = [];\n  for (const [code, label] of Object.entries(first)) { opts.push(<option key={code} value={label}>{label}</option>); }\n  use(<Box a={filters} b={others} c={escape(page)} />);\n  async function")).toString().replaceAll("[^,]*(?:use|Box).*", "").contains("filters"), false);
    eq(FrontCheck.problems("A.jsx", r, r.replace("setRows(await list(id))", "rows[0].st = await list(id)")).toString().contains("state 를 직접 바꾼다: rows[0].st ="), true);
    eq(FrontCheck.problems("A.jsx", r, r.replace("setRows(await list(id))", "rows.items.push(await list(id))")).toString().contains("state 를 직접 바꾼다: rows.items.push()"), true);
    eq(FrontCheck.problems("a.ts", "export const a = 1;\n", "export const a = 1;\nexport type P = Config & {\n  RETURN_DOM?: false | undefined;\n};\n"), List.of());
    // 템플릿 문자열 안의 정규식
    eq(FrontCheck.problems("a.js", "function f(r) { return r; }\n", "function f(r) { return `<a title=\"${r.nm.replace(/\"/g, '&quot;')}\">${r.nm.replace(/'/g, '')}</a>`; }\n"), List.of());
    // 잘린 답도 바로 끝난다.
    long at = System.nanoTime();
    FrontCheck.problems("A.jsx", r, "function A() { return " + "<div>{a && (".repeat(25) + "\n" + "function f() { return 1; }\n".repeat(300));
    eq(System.nanoTime() - at < 5_000_000_000L, true);
  }

  private static void page() {
    String j = "<%@ page contentType=\"text/html\" %>\n<c:if test=\"${a > 1}\"><p>x</p></c:if>\n<button onclick=\"search()\">조회</button>\n<script>\nfunction search() { $.ajax({ url: '${ctx}/a' }); }\n</script>\n";
    eq(FrontCheck.problems("a.jsp", j, j.replace("$.ajax({", "$.ajax(")).toString().contains("괄호 짝이 맞지 않는다"), true);
    eq(FrontCheck.problems("a.jsp", j, j.replace("<p>x</p>", "<c:out value=\"${b}\"/><%-- <p> --%>")), List.of());
    // 태그 안 · 조건마다 다른 태그
    for (String in : List.of("<select><option value=\"A\" <c:if test=\"${a eq 'A'}\">selected</c:if>>접수</option></select>", "<table><tr<c:if test=\"${a}\"> class=\"on\"</c:if>><td>1</td></tr></table>", "<a href=\"#\" <c:if test=\"${a}\">class=\"on\"</c:if>>x</a>",
                             "<c:choose><c:when test=\"${a}\"><div class=\"on\"></c:when><c:otherwise><div></c:otherwise></c:choose>a</div>", "<% if (a) { %><div class=\"on\"><% } else { %><div><% } %>a</div>")) eq(FrontCheck.problems("a.jsp", j, j.replace("<p>x</p>", in)), List.of());
    eq(FrontCheck.problems("a.jsp", j, j.replace("<p>x</p>", "<div><b>x</div>")).toString().contains("태그 짝이 맞지 않는다"), true);
    // 페이지에 붙이는 .js 는 다른 파일의 함수를 그냥 쓴다. 모듈은 아니다.
    eq(FrontCheck.problems("order.js", "function a() {}\n", "function a() { fnPaging(1); fn_ajax(CTX_PATH); jQuery('#a'); }\n"), List.of());
    eq(FrontCheck.problems("order.js", "export function a() {}\n", "export function a() { fnPaging(1); }\n"), List.of("선언하지 않고 쓰는 이름: fnPaging"));
  }

  private static List<String> after(String text) { return FrontCheck.problems("StockList.vue", PAGE, text); }

  private static void eq(Object got, Object want) { if (!java.util.Objects.equals(got, want)) throw new AssertionError("got=" + got + "\nwant=" + want); }
}
