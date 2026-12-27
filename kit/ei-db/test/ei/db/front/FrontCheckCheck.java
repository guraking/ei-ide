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
    names();
    options();
    changes();
    declarations();
    supplied();
    templates();
    instances();
    renamed();
    taken();
    styles();
    generics();
    inside();
    big();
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
    // 이름.함수( 로 부르는 라이브러리. 지금까지도 import 없이 쓰던 파일이면 저절로 들어오는 것이다.
    String ask = "import { ElMessage } from 'element-plus'\nexport const a = () => ElMessage.success('a')\n";
    eq(FrontCheck.problems("a.js", ask, ask + "export const b = () => ElMessageBox.confirm('b')\n"), List.of("선언하지 않고 쓰는 이름: ElMessageBox"));
    ask = ask.substring(ask.indexOf("export"));
    eq(FrontCheck.problems("a.js", ask, ask + "export const b = () => ElMessageBox.confirm('b')\n"), List.of());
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

  private static String setup(String page, String script) { return "<template>\n<div>\n" + page + "\n</div>\n</template>\n<script setup lang=\"ts\">\n" + script + "\n</script>\n"; }
  private static String options(String page, String script) { return "<template>\n<div>\n" + page + "\n</div>\n</template>\n<script>\n" + script + "\n</script>\n"; }

  /** 화면의 식에서 쓰는 이름. */
  private static void names() {
    String script = "const rows: any[] = []\nfunction onChange(a: any, b: any) {}";
    String plain = setup("<i>a</i>", script);
    // 화살표 함수의 파라미터 · 타입 · 주석은 script 에 없어도 된다.
    for (String in : List.of("<i @change=\"(v, w) => onChange(v, w)\">a</i>", "<i @change=\"(v: string) => onChange(rows, v)\">a</i>", "<i @change=\"({ row, idx }) => onChange(row, idx)\">a</i>", "<i>{{ rows.filter(z => z.on).length }}</i>",
                             "<i>{{ `${rows.map((z, i) => z.nm + i).join()}건` }}</i>", "<i @input=\"onChange(($event.target as HTMLInputElement).value, ($event as CustomEvent<Row>).detail)\">a</i>", "<i @change=\"() => {\n // don't reload the grid\n onChange('a', 2)\n}\">a</i>")) eq(FrontCheck.problems("A.vue", plain, setup(in, script)), List.of());
    eq(FrontCheck.problems("A.vue", plain, setup("<i @change=\"(v) => onSave(v)\">{{ rows.length ? fmt(cnt) : `${sum}건` }}</i>", script)), List.of("script 에 없는데 화면에서 쓰는 이름: onSave, fmt, cnt, sum"));
    // 다른 파일의 props · composable 로 받은 이름은 알 수 없다.
    String typed = "import type { CardProps } from './types'\ndefineProps<CardProps>()";
    eq(FrontCheck.problems("A.vue", setup("<i>a</i>", typed), setup("<i v-if=\"showIcon\">a</i>", typed)), List.of());
    for (String s : List.of("props: cardProps", "setup() { const page = 1; return { page, ...useTable() } }", "setup() { const table = useTable(); return { ...toRefs(table) } }", "computed: { ...shared }")) {
      String o = "export default {\n  " + s + ",\n  mounted() { }\n}";
      eq(FrontCheck.problems("A.vue", options("<i>a</i>", o), options("<i>{{ total }}</i>", o.replace("mounted() { }", "mounted() { this.reload() }"))), List.of());
    }
    for (String s : List.of("setup() { const state = reactive({ page: 1 }); return { ...toRefs(state) } }", "computed: { ...mapGetters(['page']) }")) {
      String o = "export default {\n  " + s + "\n}";
      eq(FrontCheck.problems("A.vue", options("<i>{{ page }}</i>", o), options("<i>{{ page }} {{ total }}</i>", o)), List.of("script 에 없는데 화면에서 쓰는 이름: total"));
    }
    // 변수를 props · data · getter · v-for · 슬롯에서 받게 바꾼 것
    String grid = "<el-table :data=\"rows\" />";
    String ref = setup(grid, "import { ref } from 'vue'\nconst rows = ref([])");
    for (String s : List.of("defineProps({ rows: Array })", "defineProps<{ rows: any[] }>()", "defineProps(['rows'])")) eq(FrontCheck.problems("A.vue", ref, setup(grid, s)), List.of());
    eq(FrontCheck.problems("A.vue", ref, setup(grid, "defineProps({ list: Array })")), List.of("없앴는데 아직 쓰는 이름: rows"));
    eq(FrontCheck.problems("A.vue", options(grid, "const rows = [{ id: 1 }]\nexport default {\n  data() { return { rows } }\n}"), options(grid, "export default {\n  data() { return { rows: [{ id: 1 }] } }\n}")), List.of());
    eq(FrontCheck.problems("A.vue", options("<b>{{ userNm }}</b>", "import { userNm } from './user'\nexport default {\n  data() { return { userNm } }\n}"), options("<b>{{ userNm }}</b>", "import { mapGetters } from 'vuex'\nexport default {\n  computed: { ...mapGetters(['userNm']) }\n}")), List.of());
    String one = "import { ref } from 'vue'\nconst rows = ref([])\n";
    for (String in : List.of("<p v-for=\"item in rows\" :key=\"item.id\">{{ item.nm }}</p>", "<base-grid :rows=\"rows\"><template #default=\"{ item }\">{{ item.nm }}</template></base-grid>")) eq(FrontCheck.problems("A.vue", setup("<p>{{ item.nm }}</p>", one + "const item = ref({})"), setup(in, one)), List.of());
    // props 를 다 알 수 없어도 그 줄을 고치지 않았으면 변수가 없어진 것이다.
    String card = "import type { CardProps } from './types'\nimport { ref } from 'vue'\n";
    eq(FrontCheck.problems("A.vue", setup(grid, card + "defineProps<CardProps>()\nconst rows = ref([])"), setup(grid, card + "defineProps<CardProps>()")), List.of("없앴는데 아직 쓰는 이름: rows"));
    eq(FrontCheck.problems("A.vue", setup(grid, card + "const rows = ref([])"), setup(grid, card + "defineProps<CardProps>()")), List.of());
    // <form> 은 변수 form 이 아니고, import type 은 변수 type 이 아니다.
    eq(FrontCheck.problems("A.vue", setup("<form>{{ form.nm }} {{ type }}</form>", "import type { Row } from './row'\nimport { ref } from 'vue'\nconst form = ref({})\nconst type = ref('')"), setup("<form>a</form>", "import type { Row } from './row'\nimport { ref } from 'vue'")), List.of());
    eq(FrontCheck.problems("A.jsx", "const label = 'a';\nexport const A = () => <label>{label}</label>;\n", "export const A = () => <label>a</label>;\n"), List.of());
    // 가져와서 내보내던 것을 바로 내보내기
    eq(FrontCheck.problems("index.ts", "import { isFn } from './shared'\nimport type { Fn } from './shared'\nimport Grid from './Grid.vue'\nexport { isFn, Grid }\nexport type { Fn }\n", "export { isFn } from './shared'\nexport type { Fn } from './shared'\nexport { default as Grid } from './Grid.vue'\n"), List.of());
    eq(FrontCheck.problems("index.ts", "import { isFn } from './shared'\nexport { isFn }\n", "export { isFn }\n"), List.of("쓰는데 빠진 import: isFn"));
  }

  /** Options API 의 data · this. */
  private static void options() {
    String o = options("<p>{{ page }}</p>", "export default {\n  data() {\n    return {\n      rows: [],\n      page: 1\n    }\n  },\n  created() { },\n  methods: {\n    load() { this.rows = this.page }\n  }\n}");
    String data = "      rows: [],\n      page: 1\n";
    // data() 에 새 필드만 적어 예전 필드가 없어진 답
    eq(FrontCheck.problems("A.vue", o, o.replace(data, "      busy: false\n")), List.of("없앴는데 아직 쓰는 이름: rows, page"));
    eq(FrontCheck.problems("A.vue", o, o.replace(data, "      ...initial,\n      busy: false\n")), List.of());
    eq(FrontCheck.problems("A.vue", o, o.replace("      rows: [],\n", "").replace("this.rows = this.page", "this.page = 2")), List.of());
    eq(FrontCheck.problems("A.vue", o, o.replace("      rows: [],\n", "").replace("  created() { },", "  computed: { rows() { return [] } },")), List.of());
    eq(FrontCheck.problems("A.vue", o, o.replace(data, "      busy: false\n").replace("  created() { },", "  watch: { page() { this.load() } },")), List.of("없앴는데 아직 쓰는 이름: rows, page"));
    // created() 에서 넣은 상수 · 함수는 화면에서 쓸 수 있고, 주석은 쓰는 것이 아니다.
    eq(FrontCheck.problems("A.vue", o, o.replace("created() { }", "created() { this.STATUS = { 1: '접수' } }").replace("{{ page }}", "{{ STATUS[page] }}")), List.of());
    eq(FrontCheck.problems("A.vue", o, o.replace("created() { }", "created() {\n    // this.reload()\n  }")), List.of());
    eq(FrontCheck.problems("A.vue", o, o.replace("created() { }", "created() { this.reload() }")), List.of("data · methods 에 없는데 this 로 쓰는 이름: reload"));
    // 큰 화면도 바로 끝난다.
    StringBuilder calls = new StringBuilder();
    for (int k = 0; k < 4000; k++) calls.append("      this.onChange").append(k % 200).append("(1)\n");
    for (int k = 0; k < 200; k++) calls.append("    },\n    onChange").append(k).append("(v) {\n");
    String big = o.replace("this.rows = this.page }", "this.rows = this.page\n" + calls + "    }");
    long at = System.nanoTime();
    eq(FrontCheck.problems("A.vue", big.replace("{{ page }}", "{{ rows }}"), big), List.of());
    eq(System.nanoTime() - at < 3_000_000_000L, true);
  }

  private static final String R = "import { useState } from 'react'\nexport default function Orders({ orders, history, inputRef, fields, ...rest }) {\n  const [rows, setRows] = useState([])\n  const [job, setJob] = useState(null)\n  async function list(id) { return id }\n  function save(o) {\n    //\n  }\n  return <ul onClick={save}>{orders.map(r => <li key={r.id}>{r.nm}</li>)}</ul>\n}\n";

  private static List<String> r(String line) { return FrontCheck.problems("A.jsx", R, R.replace("    //\n", "    " + line + "\n")); }

  private static String o(String line) { return options("<p>{{ no }}</p>", "export default {\n  props: { onDone: Function, member: Object, items: Array },\n  data() { return { no: 0, list: [], wait: null } },\n  methods: {\n    async load() { return 1 },\n    save() {\n      " + line + "\n    }\n  }\n}"); }

  /** ref · state · props 에 바로 넣기, 기다리지 않은 값 담기. */
  private static void changes() {
    // 줄 끝의 n++ 는 다음 줄의 이름을 바꾸는 것이 아니다.
    eq(v("rows.value = res.data", "let n = 0\n  n++\n  rows.value = res.data\n  --n"), List.of());
    eq(r("let i = 0\n    i++\n    rows.forEach(r => i += r.n)"), List.of());
    eq(FrontCheck.problems("A.vue", o(""), o("this.no++\n      this.onDone(this.no)")), List.of());
    eq(v("rows.value = res.data", "++rows"), List.of(".value 없이 쓴 ref: rows ++"));
    // 블록의 첫 문장
    for (String s : List.of("function clear() { rows = [] }", "function clear(): void { rows = [] }", "const clear = () => {\n  rows = []\n}", "function clear(a) {\n  if (a) { rows = [] }\n}", "async function clear() {\n  try { rows = [] } finally { }\n}")) eq(v("</script>", s + "\n</script>"), List.of(".value 없이 쓴 ref: rows ="));
    for (String s : List.of("function clear({ rows = [] }) { return rows }", "const { a, b = 1 } = { a: { rows: 1 } }", "class Box { rows = [] }")) eq(v("</script>", s + "\n</script>"), List.of());
    eq(r("rows = []"), List.of("state 를 직접 바꾼다: rows ="));
    // 기다리지 않은 값을 담기
    for (String s : List.of("setRows(list(1))", "const got = list(1)\n    setRows(got)")) eq(r(s), List.of("await 없이 결과를 쓴 호출: list()"));
    for (String s : List.of("list(1).then(setRows)", "const got = list(1)\n    got.then(r => setRows(r))", "const a = list(1), b = list(2)\n    Promise.all([a, b]).then(r => setRows(r))", "setJob(list(1))\n    job.then(r => setRows(r))", "return list(1)")) eq(r(s), List.of());
    for (String s : List.of("this.list = this.load()", "const got = this.load()\n      this.list = got")) eq(FrontCheck.problems("A.vue", o(""), o(s)), List.of("await 없이 결과를 쓴 호출: this.load()"));
    for (String s : List.of("this.wait = this.load()\n      this.wait.then(() => { this.no = 1 })", "this.load().then(r => { this.list = r })")) eq(FrontCheck.problems("A.vue", o(""), o(s)), List.of());
    // 받은 값의 안쪽
    for (String s : List.of("orders.push(o)", "orders.sort()")) eq(r(s), List.of("props 를 직접 바꾼다: " + s.replaceAll("\\(.*", "()")));
    eq(r("orders[0].nm = 'a'"), List.of("props 를 직접 바꾼다: orders[0].nm ="));
    for (String s : List.of("history.push('/a')", "inputRef.current = o", "fields.push({})", "rest.nm = 'a'", "const next = [...orders].sort()", "const orders = [o]\n    orders.push(o)", "orders.slice().sort()", "rows.map(orders => { orders.nm = 'a' })")) eq(r(s), List.of());
    eq(FrontCheck.problems("A.vue", o(""), o("this.member.nm = ''\n      this.items.push(1)")), List.of("props 를 직접 바꾼다: this.member.nm =, this.items.push()"));
    eq(FrontCheck.problems("A.vue", o(""), o("const next = [...this.items]\n      next.push(this.member.nm)\n      this.items.slice().sort()")), List.of());
    eq(FrontCheck.problems("A.vue", o(""), o("").replace("<p>", "<input v-model=\"member.nm\"><p>")), List.of("props 를 직접 바꾼다: v-model=\"member.nm\""));
    eq(FrontCheck.problems("A.vue", o(""), o("").replace("<p>", "<p v-for=\"member in list\" :key=\"member.id\"><input v-model=\"member.nm\"></p><p>")), List.of());
    // 예전부터 받은 객체를 바로 고치는 파일
    eq(FrontCheck.problems("A.vue", o("this.member.nm = ''"), o("this.member.nm = ''\n      this.member.no = 1")), List.of());
    String props = "const props = defineProps({ rows: Array, id: String })";
    eq(FrontCheck.problems("A.vue", setup("<p>a</p>", props), setup("<p>a</p>", props + "\nfunction f(r) {\n  props.rows.push(r)\n  props.rows[0].nm = ''\n}")), List.of("props 를 직접 바꾼다: props.rows.push(), props.rows[0].nm ="));
    eq(FrontCheck.problems("A.vue", setup("<p>a</p>", props), setup("<p>a</p>", props + "\nfunction f(r) {\n  const next = [...props.rows].sort()\n  return props.rows.slice().reverse()\n}")), List.of());
  }

  /** 세미콜론 없는 선언의 끝. */
  private static void declarations() {
    String tail = "\n\nconst save = (row: Row) => row\n";
    for (String head : List.of("const cache = window as Win<Row>", "const row = ref(null) as Ref<Row<string>>", "type Row = z.infer<typeof Schema>")) eq(FrontCheck.units("a.ts", head + tail).stream().map(u -> (head + tail).substring(u.from(), u.to())).filter(t -> t.contains("save")).toList(), List.of(tail.strip()));
    for (String head : List.of("let timer: number", "let timer: Map<string, Row> | undefined")) eq(FrontCheck.units("a.ts", head + tail).stream().map(FrontCheck.Unit::name).toList(), List.of("save"));
    String icon = "const icon = <Icon\n  name=\"a\"\n  size={3}\n/>\nconst text = <b>a</b>\nconst n = 1\n";
    eq(FrontCheck.units("a.jsx", icon).stream().map(u -> icon.substring(u.from(), u.to()).lines().count()).toList(), List.of(4L, 1L, 1L));
    // 비교와 여러 줄 타입은 다음 줄로 이어진다.
    for (String one : List.of("const over = rows.length >\n  MAX", "const map: Record<\n  string,\n  Row\n> = {}", "const kind:\n  | 'a'\n  | 'b' = 'a'")) eq(FrontCheck.units("a.ts", one + tail).stream().map(u -> (one + tail).substring(u.from(), u.to())).toList(), List.of(one, tail.strip()));
    // 제네릭 함수 타입은 태그가 아니다.
    eq(FrontCheck.problems("A.tsx", "", "type Pick = <T>(rows: T[]) => T\nexport const A = () => (<Table><Row>a</Row></Table>)\n").toString().contains("짝이 맞지 않는다"), false);
    eq(FrontCheck.problems("A.jsx", "", "export const A = () => (<T>(a)<b>x</T>)\n").toString().contains("태그 짝이 맞지 않는다"), true);
    eq(FrontDoc.of("index.ts", "export type * from './order'\nexport * as api from './api'\n").exportAll, List.of("./order"));
    // 「>」 를 빠뜨린 script
    FrontDoc.of("a.jsp", "<body>\n<script type=\"text/javascript\"\n" + "  total += parseInt(row.qty, 10);\n".repeat(2000) + "</body>");
  }

  /** 다른 곳에서 주는 이름: 저절로 import, 웹팩의 require, 다른 것의 필드. */
  private static void supplied() {
    String type = "import type { PropType } from 'vue'\nconst page = ref(1)";
    eq(FrontCheck.problems("A.vue", setup("<p>{{ page }}</p>", type), setup("<p>{{ page }}</p>", type + "\nwatch(page, () => {})")), List.of());
    String some = "import { nextTick } from 'vue'\nconst page = ref(1)\nnextTick(() => {})";
    eq(FrontCheck.problems("A.vue", setup("<p>{{ page }}</p>", some), setup("<p>{{ page }}</p>", some + "\nwatch(page, () => {})")), List.of());
    String nuxt = "const { data } = await useFetch('/api')";
    eq(FrontCheck.problems("A.vue", setup("<p>{{ data }}</p>", nuxt), setup("<p>{{ data }}</p>", nuxt + "\nconst page = ref(1)\nuseHead({ title: 'a' })\nnavigateTo('/')")), List.of());
    // 직접 import 하는 파일이면 빠뜨린 것이다.
    String hand = "import { ref } from 'vue'\nconst page = ref(1)";
    eq(FrontCheck.problems("A.vue", setup("<p>{{ page }}</p>", hand), setup("<p>{{ page }}</p>", hand + "\nwatch(page, () => {})\nuseRouter()")), List.of("import 가 없는 이름: watch", "선언하지 않고 쓰는 이름: useRouter"));
    eq(FrontCheck.problems("A.vue", "", setup("<p>{{ page }}</p>", hand + "\nwatch(page, () => {})")), List.of("import 가 없는 이름: watch"));
    eq(FrontCheck.problems("A.jsx", "", "import { Box } from './box'\nexport const A = () => { const go = useNavigate(); return <Box onClick={go} /> }\n"), List.of("선언하지 않고 쓰는 이름: useNavigate"));
    String data = "export default { data() { return { type: 'a' } } }";
    for (String in : List.of("<img :src=\"require('@/assets/logo.png')\">", "<img :src=\"require(`@/assets/${type}.png`)\">")) eq(FrontCheck.problems("A.vue", options("<p>a</p>", data), options("<p>a</p>" + in, data)), List.of());
    eq(FrontCheck.problems("A.vue", options("<p>a</p>", data), options("<p>a</p><img :src=\"requires('@/a.png')\">", data)), List.of("script 에 없는데 화면에서 쓰는 이름: requires"));
    // 다른 것의 필드는 화면에서 쓸 수 있는 이름이 아니다.
    String field = "import { ref } from 'vue'\nconst total = ref(0)\nfunction load(res: any) { total.value = res.totalCount }";
    eq(FrontCheck.problems("A.vue", setup("<p>{{ total }}</p>", field), setup("<p>{{ total }} {{ totalCount }}</p>", field)), List.of("script 에 없는데 화면에서 쓰는 이름: totalCount"));
    for (String s : List.of("created() { this.totalCount = 1 }", "created() { const vm = this; vm.totalCount = 1 }", "computed: { ...mapFields(['form.totalCount']) }")) eq(FrontCheck.problems("A.vue", options("<p>a</p>", "export default { " + s + " }"), options("<p>{{ totalCount }}</p>", "export default { " + s + " }")), List.of());
    eq(FrontCheck.problems("A.vue", setup("<p>a</p>", "const 합계 = 1"), setup("<p>{{ 합계 }}</p>", "const 합계 = 1")), List.of());
    // JSTL 은 한쪽만 보낸다.
    String two = "<script>\n<c:choose><c:when test=\"${x eq 'A'}\">function go() { location.href = '/a'; }</c:when><c:otherwise>function go() { }</c:otherwise></c:choose>\n</script>\n";
    eq(FrontCheck.problems("a.jsp", "<p>a</p>\n", "<p>a</p>\n" + two), List.of());
    eq(FrontCheck.problems("a.jsp", "<p>a</p>\n", "<p>a</p>\n<script>\n<% if (a) { %>\nfunction go() { return 1; }\n<% } else { %>\nfunction go() { }\n<% } %>\n</script>\n"), List.of());
    eq(FrontCheck.problems("a.jsp", "<p>a</p>\n", "<p>a</p>\n<script>\nfunction go() { }\n<c:if test=\"${a}\">go();</c:if>\nfunction go() { }\n</script>\n"), List.of("두 번 선언한 이름: go"));
  }

  /** 화면에서 읽는 자리: {{ i<n }} · v-pre · slot, 화면의 식에서 바꾸는 props. */
  private static void templates() {
    String script = "import { ref } from 'vue'\nconst rows = ref([])";
    String page = setup("<b>a</b>", script);
    for (String in : List.of("<i v-for=\"(r, i) in rows\" :key=\"i\">{{ i<rows.length-1 ? ',' : '' }}</i>", "<!-- {{ --><i>{{ rows }}</i>", "<p v-pre>{{ userName }} <i :title=\"nm\">a</i></p>", "<slot v-for=\"c in rows\" :name=\"c.key\" />")) eq(FrontCheck.problems("A.vue", page, setup("<b>a</b>" + in, script)), List.of());
    eq(FrontCheck.problems("A.vue", page, setup("<p v-pre>{{ a }}</p><i>{{ userName }}</i>", script)), List.of("script 에 없는데 화면에서 쓰는 이름: userName"));
    eq(FrontCheck.problems("A.vue", page, setup("<b>a</b><i>{{ rows<1 }}", script)).toString().contains("태그 짝이 맞지 않는다: <i>"), true);
    String props = "const props = defineProps({ visible: Boolean, keyword: String, emp: Object, items: Array })\nconst emit = defineEmits(['close'])\nfunction load(a: any) {}";
    for (String in : List.of("@close=\"visible = false\"", "v-model=\"props.keyword\"", "v-model.trim=\"props.keyword\"", "@click=\"props.keyword = ''\"", "v-model=\"props.emp.nm\"", "@click=\"$props.visible = !visible\"", ":before-close=\"visible = false\""))
      eq(FrontCheck.problems("A.vue", setup("<b>a</b>", props), setup("<b>a</b><cm-box " + in + " />", props)), List.of("props 를 직접 바꾼다: " + in.replace(".trim", "")));
    eq(FrontCheck.problems("A.vue", setup("<b>a</b>", props), setup("<b>a</b><cm-box @click=\"() => { visible = false; load(1) }\" />", props)), List.of("props 를 직접 바꾼다: @click=\"visible = false\""));
    eq(FrontCheck.problems("A.vue", setup("<b>a</b>", props), setup("<b v-for=\"r in items\" :key=\"r\" @click=\"items.push(1); emp.nm = ''\">a</b>", props)), List.of("props 를 직접 바꾼다: items.push(), emp.nm ="));
    for (String in : List.of("@click=\"emit('close', visible === false)\"", "@change=\"(keyword) => { keyword = 'a'; load(keyword) }\"", "@click=\"load({ visible: false })\"", ":class=\"{ on: visible }\"", "@click=\"$emit('update:keyword', '')\"", "@click=\"load([...items].sort())\""))
      eq(FrontCheck.problems("A.vue", setup("<b>a</b>", props), setup("<b>a</b><cm-box " + in + " />", props)), List.of());
    eq(FrontCheck.problems("A.vue", setup("<b>a</b>", props), setup("<b>a</b><cm-box v-model=\"keyword\" @click=\"keyword = ''\" />", props + "\nconst keyword = ref(props.keyword)")).toString().contains("props 를"), false);
    eq(FrontCheck.problems("A.vue", setup("<b v-for=\"visible in items\" :key=\"visible\">a</b>", props), setup("<b v-for=\"visible in items\" :key=\"visible\" @click=\"visible = 1\">a</b>", props)), List.of());
    // 예전에도 바꾸던 자리에 다른 문장을 더한 것
    eq(FrontCheck.problems("A.vue", setup("<b @click=\"visible = false\">a</b>", props), setup("<b @click=\"visible = false; load(1)\">a</b>", props)), List.of());
    // 펼치기 · 반복 · 번호 · 템플릿 문자열의 .value
    for (String[] s : new String[][]{{"rows.value = [...rows, 1]", "...rows"}, {"load({ ...rows, a: 1 })", "...rows"}, {"for (const r of rows) load(r)", "of rows"}, {"for (const r in rows) load(r)", "in rows"}, {"const one = rows[0]", "rows[]"}, {"load(`총 ${rows.length}건`)", "rows.length"}, {"load(`총 ${rows}건`)", "${rows}"}, {"load(`a ${`b ${rows.length}`}`)", "rows.length"}})
      eq(FrontCheck.problems("A.vue", setup("<b>a</b>", script + "\nfunction load(a: any) {}"), setup("<b>a</b>", script + "\nfunction load(a: any) {}\n" + s[0])), List.of(".value 없이 쓴 ref: " + s[1]));
    for (String s : List.of("rows.value = [...rows.value, 1]", "for (const r of rows.value) load(r)", "const one = rows.value[0]", "type Row = typeof rows['value'][number]", "load(`${rows.value.length}건`)", "load(`${list.map(rows => rows.nm)}`)", "load(`${list.map(r => { const rows = r.a; return rows.length })}`)", "load(css`${rows}`)", "load(`${'rows'}`)", "load(rows)\n[1].forEach(load)", "load([rows])"))
      eq(FrontCheck.problems("A.vue", setup("<b>a</b>", script + "\nconst list: any[] = []\nfunction load(a: any) {}\nfunction css(a: any, b: any) {}"), setup("<b>a</b>", script + "\nconst list: any[] = []\nfunction load(a: any) {}\nfunction css(a: any, b: any) {}\n" + s)), List.of());
  }

  /** 그리는 값이 아닌 state 와 그리드의 행, key 를 넣어 주는 toArray. */
  private static void instances() {
    String a = "import { useState } from 'react'\nexport function A({ rows }) {\n  //\n  return <ul>{rows.length}</ul>\n}\n";
    for (String s : List.of("const [history2] = useState(() => new EditHistory())\n  function add() { history2.push(1); history2.pop() }", "const [audio] = useState(() => load())\n  audio.volume = 0.5", "const [audio, setAudio] = useState(() => new Audio('/a.mp3'))\n  audio.volume = 0.5", "const [audio, setAudio] = useState(new Audio('/a.mp3'))\n  audio.volume = 0.5"))
      eq(FrontCheck.problems("A.jsx", a, a.replace("//", s)).toString().contains("state 를 직접 바꾼다"), false);
    eq(FrontCheck.problems("A.jsx", a, a.replace("//", "const [list, setList] = useState(new Array(3))\n  function add() { list[0] = 1 }")), List.of("state 를 직접 바꾼다: list[0] ="));
    String cell = "export const Qty = ({ data, api, node }: ICellRendererParams) => <input value={data.qty} />\n";
    String set = " onChange={e => { data.qty = e.target.value; api.refreshCells({ rowNodes: [node] }) }}";
    eq(FrontCheck.problems("Qty.tsx", cell, cell.replace(" />", set + " />")), List.of());
    eq(FrontCheck.problems("Qty.jsx", cell.replace(": ICellRendererParams", ""), cell.replace(": ICellRendererParams", "").replace(" />", set + " />")), List.of());
    eq(FrontCheck.problems("Qty.jsx", "export const Qty = ({ data }) => <input value={data.qty} />\n", "export const Qty = ({ data }) => <input value={data.qty} onChange={e => { data.qty = e.target.value }} />\n"), List.of("props 를 직접 바꾼다: data.qty ="));
    String vue = options("<input :checked=\"params.data.chk\">", "export default {\n  props: ['params'],\n  methods: { onChange(e) { } }\n}");
    eq(FrontCheck.problems("Chk.vue", vue, vue.replace(":checked", "v-model").replace("onChange(e) { }", "onChange(e) { this.params.data.chk = e.target.checked; this.params.api.refreshCells() }")), List.of());
    eq(FrontCheck.problems("Chk.vue", vue, vue.replace("onChange(e) { }", "onChange(e) { this.params.title = '' }")), List.of("props 를 직접 바꾼다: this.params.title ="));
    eq(FrontCheck.problems("A.jsx", a, a.replace("{rows.length}", "{React.Children.toArray(rows.map((r) => <li>{r}</li>))}")), List.of());
    eq(FrontCheck.problems("A.jsx", a, a.replace("{rows.length}", "{rows.map((r) => <li>{r}</li>)}")), List.of("key 가 없는 반복: rows.map <li>"));
  }

  /** 없앤 import 를 아직 쓰는 것이 아닌 자리들. */
  private static void renamed() {
    String lost = "쓰는데 빠진 import: ";
    String card = "import { form, title } from './Card.styles'\nexport const Card = () => <form css={form}><b css={title}>a</b></form>\n";
    eq(FrontCheck.problems("Card.tsx", card, card.replace("{ form,", "{ formStyle,").replace("css={form}", "css={formStyle}")), List.of());
    eq(FrontCheck.problems("Card.tsx", card, card.replace("{ form,", "{ formStyle,")), List.of(lost + "form"));
    String page = "import Grid from './Grid'\nexport const Page = () => <Grid />\n";
    eq(FrontCheck.problems("Page.jsx", page, page.replace("import Grid from './Grid'\n", "")).get(0), lost + "Grid");
    String was = "<template><order-grid /></template>\n<script>\nimport orderGrid from '@/components/OrderGrid'\nexport default { components: { orderGrid } }\n</script>\n";
    String now = was.replace("orderGrid", "OrderGrid");
    eq(FrontCheck.problems("A.vue", was, now), List.of());
    eq(FrontCheck.problems("A.vue", now, was), List.of());
    eq(FrontCheck.problems("A.vue", now, now.replace("import OrderGrid from '@/components/OrderGrid'\n", "").replace("{ OrderGrid }", "{ OrderGrid: () => import('@/components/OrderGrid') }")), List.of());
    eq(FrontCheck.problems("A.vue", now, now.replace("import OrderGrid from '@/components/OrderGrid'\n", "").replace("{ OrderGrid }", "{ }")), List.of(lost + "OrderGrid"));
    // script setup 의 매크로와 전역 React 의 타입
    String macro = "<template><p @click=\"emit('a')\">{{ n }}</p></template>\n<script setup>\nimport { ref, defineProps, defineEmits } from 'vue'\ndefineProps({ a: String })\nconst emit = defineEmits(['a'])\nconst n = ref(0)\n</script>\n";
    eq(FrontCheck.problems("A.vue", macro, macro.replace("{ ref, defineProps, defineEmits }", "{ ref }")), List.of());
    eq(FrontCheck.problems("A.vue", macro, macro.replace("{ ref, defineProps, defineEmits }", "{ defineProps }")).get(0), lost + "ref");
    String react = "import React, { useState } from 'react'\ntype Props = { children: React.ReactNode }\nexport const A: React.FC<Props> = ({ children }) => { const [n] = useState(0); return <p>{n}{children}</p> }\n";
    eq(FrontCheck.problems("A.tsx", react, react.replace("React, ", "")), List.of());
    for (String use : List.of("export const b = React.memo(A)\n", "export class B extends React.Component {}\n", "export const b = <React.Fragment />\n")) eq(FrontCheck.problems("A.tsx", react + use, (react + use).replace("React, ", "")), List.of(lost + "React"));
  }

  /** 나눠 받은 ref 를 .value 없이 쓴 것. */
  private static void taken() {
    String was = "<template><p>{{ rows.length }}</p></template>\n<script setup>\nimport { toRefs } from 'vue'\nimport { storeToRefs } from 'pinia'\nconst store = useOrderStore()\nconst { rows, total: sum, ...rest } = storeToRefs(store)\nfunction load() { }\n</script>\n";
    String plain = was.replace(", ...rest", "");
    eq(FrontCheck.problems("A.vue", plain, plain.replace("load() { }", "load() { if (rows.length === 0 && sum === 0) store.load() }")), List.of(".value 없이 쓴 ref: rows.length, sum ==="));
    eq(FrontCheck.problems("A.vue", plain.replace("storeToRefs(store)", "toRefs(state)"), plain.replace("storeToRefs(store)", "toRefs(state)").replace("load() { }", "load() { rows.push(1) }")), List.of(".value 없이 쓴 ref: rows.push"));
    for (String ok : List.of("if (rows.value.length === 0 && sum.value === 0) store.load()", "useTable(rows); store.rows.push(1)", "const has = (rows) => rows.length"))
      eq(FrontCheck.problems("A.vue", plain, plain.replace("load() { }", "load() { " + ok + " }")), List.of());
    eq(FrontCheck.problems("A.vue", was, was.replace("load() { }", "load() { rest.page.value = 1 }")), List.of());
    // 스토어에서 바로 받은 것 · 다른 함수가 준 것
    for (String from : List.of("store", "useTable(store)")) eq(FrontCheck.problems("A.vue", plain.replace("storeToRefs(store)", from), plain.replace("storeToRefs(store)", from).replace("load() { }", "load() { rows.push(1) }")), List.of());
  }

  /** 스타일의 :deep(.x) { 는 함수가 아니다. */
  private static void styles() {
    String script = "<script setup>\nfunction load() {\n}\nconst save = () => {\n}\n</script>\n";
    for (String css : List.of(":deep(.el-table) {", "::v-deep(.x) {", "@include mobile() {", "&:not(.c) {", "tr:nth-child(2) {", "div:has(> a) {"))
      for (String text : List.of(script + "<style lang=\"scss\" scoped>\n" + css + "\n  color: red;\n}\n</style>\n", "<style>\n" + css + "\n}\n</style>\n" + script)) {
        List<FrontCheck.Unit> all = FrontCheck.units("A.vue", text);
        eq(all.stream().map(FrontCheck.Unit::name).toList(), List.of("load", "save"));
        eq(text.substring(all.get(0).from(), all.get(0).to()), "function load() {\n}");
      }
    // 인쇄 창에 써 넣는 문자열 안의 <style>
    String print = "<style>\ntr:not(.a) {\n}\n</style>\n<script>\nfunction fnPrint() {\n  var s = '<style>';\n  if (a) { s += 'td{}'; }\n  s += '</style>';\n}\nfunction fnNext() {\n}\n</script>\n";
    eq(FrontCheck.units("a.jsp", print).stream().map(FrontCheck.Unit::name).toList(), List.of("fnPrint", "fnNext"));
  }

  /** 타입 파라미터가 여럿인 화살표 함수도 끝까지가 한 함수다. */
  private static void generics() {
    for (String head : List.of("<T, R>(url: string, body: T) =>", "async <T, R>(url: string, body: T): Promise<R> =>", "<T extends Row, K extends keyof T>(a: T, k: K) =>", "<T,>(a: T) =>"))
      for (String body : List.of(" {\n  const r = go(a)\n  return r\n}", " go(a)")) {
        String code = "export const post = " + head + body;
        String text = "import { go } from './go'\n\n" + code + "\n\nexport const next = 1\n";
        List<FrontCheck.Unit> all = FrontCheck.units("a.ts", text);
        eq(all.stream().map(FrontCheck.Unit::name).toList(), List.of("post", "next"));
        eq(text.substring(all.get(0).from(), all.get(0).to()), code);
      }
    eq(FrontCheck.units("a.ts", "const a = b < c, d = e > (f)\n").stream().map(FrontCheck.Unit::name).sorted().toList(), List.of("a", "d"));
  }

  private static final long LONG_FILE = 5_000_000_000L;

  /** 어트리뷰트의 값 안에 쓴 태그도 자식으로 쓴 태그와 같게 본다. */
  private static void inside() {
    String routes = "import { Routes, Route } from 'react-router-dom'\nimport Home from './Home'\nexport default function App() {\n  return <Routes><Route path=\"/\" element={<Home title=\"}\" />} /></Routes>\n}\n";
    String more = routes.replace("</Routes>", "<Route path=\"/orders\" element={<OrderList />} /></Routes>");
    eq(FrontCheck.problems("App.jsx", routes, more), List.of("선언하지 않고 쓰는 이름: OrderList"));
    eq(FrontCheck.problems("App.jsx", routes, "import OrderList from './OrderList'\n" + more), List.of());
    FrontDoc d = FrontDoc.of("App.jsx", more);
    eq(d.tags.stream().map(FrontDoc.Tag::name).toList(), List.of("Routes", "Route", "Route"));
    eq(d.deep.stream().map(FrontDoc.Tag::name).toList(), List.of("Routes", "Route", "Home", "Route", "OrderList"));
    String pick = "import { Select, Option } from './ui'\nexport const Pick = ({ rows }) => <Select footer={() => rows.map((r) => <Option key={r.id}>{r.nm}</Option>)} />\n";
    eq(FrontCheck.problems("Pick.jsx", pick, pick.replace(" key={r.id}", "")), List.of("key 가 없는 반복: rows.map <Option>"));
    eq(FrontCheck.problems("Pick.jsx", pick, pick.replace("r.nm", "r.no")), List.of());
    FrontDoc vue = FrontDoc.of("A.vue", "<template><Row v-for=\"r in rows\" :key=\"r.id\" :cell=\"a < b ? '<i>' : c\"><b /></Row></template>");
    eq(vue.deep, vue.tags);
    // 조건 뒤의 괄호는 파라미터가 아니다.
    String cond = "import Empty from './Empty'\nexport default function L({ rows }) {\n  return <div>{rows.length ? (<b />) : (<Empty />)}</div>\n}\n";
    eq(FrontCheck.problems("L.jsx", cond, cond.replace("<b />", "<Grid />")), List.of("선언하지 않고 쓰는 이름: Grid"));
    eq(FrontCheck.problems("L.jsx", cond, "import Grid from './Grid'\n" + cond.replace("<b />", "<Grid />")), List.of());
  }

  /** 5,000줄 파일도 바로 끝난다. */
  private static void big() {
    StringBuilder form = new StringBuilder("export default function A({ form, onChange }) {\n  const onSave = () => 1\n  return (\n    <Form>\n");
    for (int k = 0; k < 900; k++) form.append("      <Item\n        label=\"항목\"\n        name=\"field").append(k).append("\"\n        value={form.field").append(k).append("}\n        onChange={onChange}\n        maxLength={20}\n      />\n");
    String jsx = "import { Form, Item } from './form'\n" + form + "    </Form>\n  )\n}\n";
    FrontDoc d = FrontDoc.of("A.jsx", jsx);
    eq(d.defs.stream().filter(x -> x.kind == FrontDoc.Kind.ASSIGNED && x.name.equals("value")).allMatch(x -> d.text.substring(d.tok(x.from).from(), d.tok(x.to - 1).to()).matches("\\{form\\.field\\d+}")), true);
    StringBuilder call = new StringBuilder("<script>\n");
    for (int k = 0; k < 1000; k++) call.append("function fn_save").append(k).append("(a) {\n  gfn_ajax(gfn_trim(a));\n  if (gfn_isNull(a)) { gfn_alert('a'); }\n  gfn_setComma(a);\n}\n");
    long at = System.nanoTime();
    eq(FrontCheck.problems("A.jsx", jsx, jsx.replace("() => 1", "() => 2")), List.of());
    eq(FrontCheck.undeclared(FrontDoc.of("a.jsp", call + "</script>\n")).size(), 5);
    eq(System.nanoTime() - at < LONG_FILE, true);
  }

  private static List<String> after(String text) { return FrontCheck.problems("StockList.vue", PAGE, text); }

  private static void eq(Object got, Object want) { if (!java.util.Objects.equals(got, want)) throw new AssertionError("got=" + got + "\nwant=" + want); }
}
