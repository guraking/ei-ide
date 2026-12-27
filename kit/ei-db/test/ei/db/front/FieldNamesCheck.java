package ei.db.front;

import ei.db.ai.AiNames;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** FieldNames · AiNames.bound 자체 점검. */
public final class FieldNamesCheck {
  private static final Set<String> CALLS = Set.of("save", "getOrders", "fnAjax", "list");
  private static final List<String> NM = List.of("custNm → custName");
  private static final List<String> NONE = List.of();

  private static Map<String, String> dto(String... names) {
    Map<String, String> out = new LinkedHashMap<>();
    for (String n : names) out.put(FixRank.key(n), n);
    return out;
  }

  private static final Map<String, String> DTO = dto("orderNo", "orderDate", "custName", "regDate", "totalAmount", "itemList", "qty", "eMail");

  private static List<String> wrong(String path, String before, String after) { return FieldNames.wrong(path, before, after, DTO, List.of(), CALLS); }

  /** 목록을 조회하는 Vue 화면에 마크업과 스크립트를 더한 것. */
  private static List<String> vue(String markup, String script) {
    String base = "<template><div>TPL</div></template>\n<script setup lang=\"ts\">\nimport { ref, reactive } from 'vue'\nimport { save, getOrders } from '@/api/order'\nconst list = ref([])\nasync function load() { list.value = (await getOrders({ orderNo: '1' })).data }\nSCR\n</script>\n";
    return wrong("a.vue", base.replace("TPL", "").replace("SCR", ""), base.replace("TPL", markup).replace("SCR", script));
  }

  /** script 가 든 React 화면에 X 자리를 넣은 것. */
  private static List<String> react(String script, String x) { return wrong("a.tsx", script.replace("X", ""), script.replace("X", x)); }

  private static void received() {
    String row = "import { memo } from 'react';\nimport { save } from './api';\nHEAD(({ item }, ref) => <tr onClick={() => save({ orderNo: item.orderNo })}><td>X</td></tr>);\n";
    for (String head : List.of("export const Row = memo", "export const Row = React.memo", "export const Row = memo(forwardRef", "export default observer")) eq(NONE, react(row.replace("HEAD", head), "{item.custNm}"));
    eq(NONE, react("import { save } from './api';\nexport default ({ item }) => <td>X</td>;\n", "{item.custNm}"));
    for (String props : List.of("import type { P } from './p'\ndefineProps<P>()", "interface P extends Base { a: string }\ndefineProps<P>()", "const order = defineModel()", "const order = defineModel<Order>('order')", "const order = JSON.parse(localStorage.getItem('order'))", "import { getUser } from '@/utils/auth'\nconst order = getUser()")) eq(NONE, vue("<p>{{ order.custNm }}</p>", props));
    // props 를 몰라도 이 화면이 만든 목록은 견준다.
    eq(NM, vue("<li v-for=\"r in list\">{{ r.custNm }}</li>", "import type { P } from './p'\ndefineProps<P>()"));
    // 고르는 팝업이 준 값
    eq(NONE, vue("<CustPopup @select=\"onCust\" /><p>{{ cust.custNm }}</p>", "import CustPopup from './CustPopup.vue'\nconst cust = ref({})\nfunction onCust(row) { cust.value = row }"));
    eq(NONE, vue("<x @a=\"1\" :b=\"$event.custNm\" />", ""));
  }

  private static void typed() {
    String order = "import type { Order } from './order'\n";
    eq(NM, vue("<li v-for=\"r in rows\">{{ r.custNm }}</li>", order + "const rows = ref<Order[]>([])"));
    eq(NM, vue("<li v-for=\"r in rows\">{{ r.custNm }}</li>", order + "const rows = ref([] as Order[])"));
    eq(NONE, vue("<li v-for=\"r in rows\">{{ r.custName }}</li>", order + "const rows = ref<Order[]>([])"));
    eq(NONE, vue("<li v-for=\"r in rows\">{{ r.custNm }}</li>", order + "const props = defineProps(['a'])\nconst rows = ref<Order[]>(props.a)"));
    String react = "import { Order } from './types';\nimport { list } from './api';\nexport function A() { const [rows, setRows] = useState<Order[]>([]); return <ul>X</ul>; }\n";
    eq(NM, react(react, "{rows.map((o) => <li key={o.orderNo}>{o.custNm}</li>)}"));
    eq(NONE, react(react, "{rows.map((o) => <li key={o.orderNo}>{o.custName}</li>)}"));
  }

  private static void queries() {
    String q = "import { useQuery } from '@tanstack/react-query';\nimport { list } from './api';\nexport function A({ id }) { const { data: rows = [] } = useQuery({ queryKey: ['o', id], queryFn: () => list(id) }); return <div>X</div>; }\n";
    eq(NM, react(q, "{rows.map(r => <td>{r.custNm}</td>)}"));
    eq(NM, react(q.replace("{ data: rows = [] }", "{ data }"), "{data?.map(r => <td>{r.custNm}</td>)}"));
    eq(NONE, react(q, "{rows.map(r => <td>{r.custName}</td>)}"));
    eq(NONE, react(q.replace("useQuery({ queryKey: ['o', id], queryFn: () => list(id) })", "useSelector(state => state.order.list)"), "{rows.map(r => <td>{r.custNm}</td>)}"));
  }

  private static void sent() {
    for (String s : List.of("const form = reactive({ custNm: '' })\nconst go = () => save(form)", "const form = ref<Order>({ custNm: '' })\nconst go = () => save({ ...form.value, qty: 1 })", "const go = () => { const params = { custNm: 1 }; return getOrders(params) }", "const go = () => save([{ custNm: 1 }])", "const go = () => save(list.value.map(r => ({ custNm: r.custName })))", "const go = () => save(list.value.map(r => { return { custNm: r.custName } }))", "const go = () => save({ itemList: [{ custNm: 1 }] })", "const go = () => axios.post('/a', { custNm: 1 })", "const go = () => axios({ url: '/a', data: { custNm: 1 } })")) eq(NM, vue("", s));
    eq(NM, vue("<input v-model=\"form.custNm\">", "const form = reactive({ custNm: '' })\nconst go = () => save(form)"));
    String option = "<template><i></i></template>\n<script>\nimport { save } from '@/api/order'\nexport default { data() { return { form: { NAME: '' }, view: { VIEW: '' } } }, methods: { go() { save(this.form) } } }\n</script>\n";
    eq(NM, wrong("a.vue", option, option.replace("NAME", "custNm")));
    eq(NONE, wrong("a.vue", option, option.replace("VIEW", "custNm")));
    // 보내지 않는 값, 가려진 변수, 요청 설정, 화면이 쓰는 빈 배열
    for (String s : List.of("const form = reactive({ custName: '' })\nconst view = reactive({ custNm: '' })\nconst go = () => save(form)", "const form = { custNm: 1 }\nfunction go(form) { save(form) }", "const go = (params) => axios.get('/a', { params, itemLst: 1 })", "const form = reactive({ orderDates: [] })\nconst go = () => save(form)", "import store from '@/utils/storage'\nstore.put({ custNm: 1 })")) eq(NONE, vue("", s));
  }

  private static void grids() {
    String column = "<el-table :data=\"list\"><el-table-column prop=\"custNm\" /></el-table>";
    String slot = "<el-table :data=\"list\"><el-table-column><template #default=\"{ row }\">{{ row.custNm }}</template></el-table-column></el-table>";
    String props = "import { CODES } from './codes'\nconst props = defineProps(['a'])";
    for (String grid : List.of(column, slot)) {
      eq(NM, vue("<el-select :options=\"CODES\" />" + grid, props));
      eq(NM, vue("<x :value=\"props.a\" />" + grid, props));
      eq(NONE, vue(grid.replace("\"list\"", "\"props.a\""), props));
      eq(NONE, vue(grid.replace(":data=\"list\"", ":value=\"props.a\""), props));
    }
    eq(NONE, vue("<Grid :rows=\"props.a\" :columns=\"cols\" />", props + "\nconst cols = [{ field: 'custNm' }, { valueGetter: p => p.data.custNm }]"));
  }

  private static void forms() {
    for (String x : List.of("regDt → regDate", "totalAmt → totalAmount", "cust_name → custName", "CUST_NAME → custName", "custname → custName")) eq(List.of(x), vue("<el-table :data=\"list\"><el-table-column prop=\"" + x.substring(0, x.indexOf(' ')) + "\" /></el-table>", ""));
    eq(List.of("cust_name → custName"), vue("", "const go = () => save({ cust_name: 1 })"));
    eq(NONE, vue("<p>{{ list.email }} {{ list.QTY }}</p>", ""));
    // 이름을 order_no 로 주고받는 프로젝트, 스스로 그렇게 적은 DTO
    String snake = "<template><p>{{ row.order_no }}</p></template>\n<script setup>\nconst row = ref({})\n</script>\n";
    eq(NONE, wrong("a.vue", snake, snake.replace("</p>", "{{ row.cust_name }}</p>")));
    eq(NONE, wrong("a.vue", "", snake.replace("</p>", "{{ row.cust_name }}</p>")));
    String camel = snake.replace("order_no", "orderNo");
    Map<String, String> mixed = new LinkedHashMap<>(DTO);
    mixed.put("cust_name", "cust_name");
    eq(NONE, FieldNames.wrong("a.vue", camel, camel.replace("</p>", "{{ row.cust_name }}</p>"), mixed, List.of(), CALLS));
  }

  private static void columns() {
    for (String c : List.of("{ header: 'a', name: 'custNm' }", "{ name: 'custNm', fieldName: 'custNm' }", "{ field: 'item.custNm' }", "{ valueGetter: p => p.data.custNm }", "{ valueGetter: (p: Params) => p.data.custNm }")) eq(NM, vue("", "const cols = [" + c + "]"));
    eq(NONE, vue("", "const cols = [{ header: 'a', name: 'custName' }, { name: 'custNm', path: '/a' }]"));
    String rows = "import { list } from './api';\nimport { theme } from './theme';\nexport function A() { const [rows, setRows] = useState([]); return <div>X</div>; }\n";
    for (String x : List.of("{r.custNm || '-'}", "{fmt(r.custNm)}", "{r.custNm && <b className=\"x\">a</b>}")) eq(NM, react(rows, "{rows.map(r => <td>" + x + "</td>)}"));
    eq(NM, react(rows, "{rows.map(({ custNm }) => <td>{custNm}</td>)}"));
    eq(NONE, react(rows, "{rows.map(({ custName }) => <td>{custName || '-'}</td>)}<b>{fmt(theme.custNm)}</b>"));
    eq(NONE, react(rows, "{theme.rows.map(({ custNm }) => <td>{custNm}</td>)}"));
    // 이벤트 함수 · 객체 · 코드 블록 · 글 · 주석의 이름은 화면이 묶는 필드가 아니다.
    for (String x : List.of("<input onChange={e => set(e.currentTarget.files)} />", "<p>{on && <b>www.naver.com</b>}</p>", "<p>{/* see a.b */}</p>", "<p>{\"a.b\"}</p>", "async function f(): Promise<void> {\n  this.a = b.scroller\n}", "const a = [\n  { key: b.scroller },\n]")) eq(Set.of(), AiNames.bound("", x));
    eq(Set.of("custNm", "qty"), AiNames.bound("", "<p>{fmt(r.custNm)}{r.qty + 1}</p>"));
  }

  private static void pages() {
    String jsp = "<%@ page %><p>${order.orderNo}</p>\n<script>\nfunction fnList() {\n  fnAjax('/order/list.do', { orderNo: 1 }, function (res) {\n    $.each(res.list, function (i, item) { html += '<td>' + item.orderNo + '</td>'; });\n  });\n}\n</script>\n";
    for (String x : List.of("item.custNm", "`<td>${item.custNm}</td>`", "`<td>\\${item.custNm}</td>`")) eq(NM, wrong("a.jsp", jsp, jsp.replace("item.orderNo", "item.orderNo + " + x)));
    eq(NM, wrong("a.jsp", jsp, jsp.replace("{ orderNo: 1 }", "{ orderNo: 1, custNm: 2 }")));
    eq(NM, wrong("a.jsp", jsp, jsp.replace("function fnList", "var cols = [{name:'custNm',index:'custNm'}];\nfunction fnList")));
    // 함수로 넘긴 목록, 조회한 목록의 한 건
    eq(NM, wrong("a.jsp", jsp, jsp.replace("$.each(res.list", "draw(res.list);\n    $.each(res.list").replace("function fnList", "function draw(rows) { rows.forEach(function (r) { html += r.custNm; }); }\nfunction fnList")));
    eq(NM, wrong("a.jsp", jsp, jsp.replace("$.each(res.list", "var first = res.list[0]; html += first.custNm;\n    $.each(res.list")));
    // EL, 다른 목록, 팝업이 준 값, 응답 자체의 속성
    eq(NONE, wrong("a.jsp", jsp, jsp.replace("</p>", "${order.custNm}</p><c:forEach items=\"${list}\" var=\"item\">${item.custNm}</c:forEach>")));
    eq(NONE, wrong("a.jsp", jsp, jsp.replace("function fnList", "var name = '${order.custNm}';\nfunction fnUser(users) { $.each(users, function (i, item) { html += item.custNm; }); }\nfunction fnList")));
    eq(NONE, wrong("a.jsp", jsp, jsp.replace("$.each(res.list", "if (res.custNm) return;\n    $.each(codes, function (i, item) { html += item.custNm; });\n    $.each(res.list")));
    eq(NONE, wrong("a.jsp", jsp, jsp.replace("item.orderNo", "item.orderNo + item.custName + item.custName.length")));
    String js = "function fnList() {\n  $.ajax({ url: '/order/list.do', type: 'POST', dataType: 'json', data: { orderNo: 'a' }, success: function (res) {\n    $.each(res.list, function (i, item) { html += item.orderNo; });\n  } });\n}\n";
    eq(NM, wrong("order.js", js, js.replace("item.orderNo", "item.orderNo + item.custNm")));
    eq(NM, wrong("order.js", js, js.replace("orderNo: 'a'", "orderNo: 'a', custNm: 'b'")));
    eq(NM, wrong("order.js", js, js.replace("{ orderNo: 'a' }", "JSON.stringify({ orderNo: 'a', custNm: 'b' })")));
    eq(NONE, FieldNames.wrong("order.js", "", js, dto("orderNo", "dateType", "types"), List.of(), CALLS));
  }

  /** Vue 2 화면의 methods 에 SCR, 마크업에 TPL 자리를 넣은 것. */
  private static List<String> option(String markup, String script) {
    String base = "<template><div><p v-for=\"r in rows\">{{ r.orderNo }}</p>TPL</div></template>\n<script>\nimport { getOrders } from '@/api/order'\nimport { toRow, trim } from '@/utils/row'\nexport default {\n  props: { init: Array },\n  data() { return { rows: [], one: {}, view: [], temp: this.init } },\n  methods: {\n    async load() {\n      const res = await getOrders({ orderNo: '1' })\n      this.rows = res.list\n      this.one = res.list[0]\n    },SCR\n  }\n}\n</script>\n";
    return wrong("a.vue", base.replace("TPL", "").replace("SCR", ""), base.replace("TPL", markup).replace("SCR", script));
  }

  /** 상태에 담은 API 의 값을 스크립트에서 읽는 것. */
  private static void states() {
    for (String x : List.of("this.rows = this.rows.filter(r => r.custNm)", "return this.rows.map(r => r.custNm).join(', ')", "if (!this.one.custNm) return", "return this.rows.reduce((s, r) => s + r.custNm, '')", "return this.rows[0].custNm", "this.rows.forEach(function (r) { a += r.custNm })", "this.rows.splice(i, 1); return this.rows.filter(r => r.custNm)", "for (const r of this.rows) a += r.custNm", "return [...this.rows].sort((a, b) => a.custNm > b.custNm ? 1 : -1)")) {
      eq(NM, option("", "\n    go() { " + x + " }"));
      eq(NONE, option("", "\n    go() { " + x.replace("custNm", "custName") + " }"));
    }
    // 화면이 붙인 필드, 이름을 바꿔 만든 행, 다른 곳에서 받은 값, 같은 이름의 다른 변수, 응답 자체의 속성
    for (String x : List.of("this.rows = this.rows.map(r => ({ ...r, custNm: r.custName })); return this.rows.filter(r => r.custNm)", "this.rows.forEach(r => this.$set(r, 'custNm', '')); return this.rows.filter(r => r.custNm)", "this.rows = this.rows.map(toRow); return this.rows.filter(r => r.custNm)", "return this.rows.map(toRow).filter(r => r.custNm)", "this.rows = this.init; return this.rows.filter(r => r.custNm)", "return this.temp.filter(r => r.custNm)", "this.rows.push(this.temp); return this.rows.filter(r => r.custNm)", "Object.assign(this.one, this.view); return this.one.custNm", "const rows = this.view; return rows.filter(r => r.custNm)", "this.one = JSON.parse(localStorage.getItem('a')); return this.one.custNm")) eq(NONE, option("", "\n    go() { " + x + " }"));
    eq(NONE, option("<x @select=\"one = $event\" />", "\n    go() { return this.one.custNm }"));
    eq(NONE, option("<x v-model=\"one\" />", "\n    go() { return this.one.custNm }"));
    eq(NM, option("<p>{{ one.custNm }}</p>", "\n    go() { this.view = this.rows.filter(one => one.qty) }"));
    for (String x : List.of("const n = computed(() => list.value.filter((r) => r.custNm).length)", "watch(list, () => { if (list.value[0].custNm) go() })", "const state = reactive({ rows: [] })\ngetOrders({}).then((r) => { state.rows = r.list })\nconst n = () => state.rows.filter((r) => r.custNm)")) {
      eq(NM, vue("", x));
      eq(NONE, vue("", x.replace("custNm", "custName")));
    }
    for (String x : List.of("const pick = (list) => list.filter((r) => r.custNm)", "const go = () => { const list = codes(); return list.filter((r) => r.custNm) }", "const go = function (list: Row[]): Row[] { return list.filter((r) => r.custNm) }", "const reset = (e) => { list.value = e.rows }\nconst n = () => list.value.filter((r) => r.custNm)", "const view = ref([])\nconst n = () => view.value.filter((r) => r.custNm)")) eq(NONE, vue("", x));
    String react = "import { list } from './api';\nimport { toRow } from './row';\nexport function A({ init }) {\n  const [rows, setRows] = useState([]);\n  const load = async () => { const res = await list({ orderNo: 1 }); setRows(res.list); };\n  X\n  return <ul>{rows.map((r) => <li>{r.orderNo}</li>)}</ul>;\n}\n";
    for (String x : List.of("const n = rows.reduce((s, r) => s + r.custNm, 0);", "const n = rows.filter((r) => r.custNm);", "const del = () => setRows((prev) => prev.filter((r) => r.qty)); const n = rows.find((r) => r.custNm);", "const n = useMemo(() => [...rows].sort((a, b) => a.custNm - b.custNm), [rows]);")) {
      eq(NM, react(react, x));
      eq(NONE, react(react, x.replace("custNm", "custName")));
    }
    for (String x : List.of("const n = (rows) => rows.filter((r) => r.custNm);", "useEffect(() => setRows(init), []); const n = rows.filter((r) => r.custNm);", "const back = () => setRows(res.list.map(toRow)); const n = rows.filter((r) => r.custNm);", "const pop = <Pop onSelect={setRows} />; const n = rows.filter((r) => r.custNm);", "const add = () => setRows(rows.map((r) => ({ ...r, custNm: '' }))); const n = rows.filter((r) => r.custNm);", "const all = () => { const rows = codes(); return rows.filter((r) => r.custNm); };")) eq(NONE, react(react, x));
  }

  /** useState 로 만든 폼을 보내는 것. */
  private static void stateForms() {
    String form = "import { save } from './api';\nexport function A({ order }) {\n  const [form, setForm] = useState({ orderNo: order.orderNoX });\n  const [view, setView] = useState({ open: falseY });\n  const go = async () => { await save(form); };\n  return <input value={form.orderNo} />;\n}\n";
    for (String p : List.of("a.jsx", "a.tsx")) for (String s : List.of(form, form.replace("useState({ orderNo", "useState<Order>({ orderNo"), form.replace("useState(", "React.useState("), form.replace("save(form)", "save({ ...form, qty: 1 })"))) {
      String before = s.replace("X", "").replace("Y", "");
      eq(NM, wrong(p, before, s.replace("X", ", custNm: ''").replace("Y", "")));
      eq(NONE, wrong(p, before, s.replace("X", ", custName: ''").replace("Y", "")));
      eq(NONE, wrong(p, before, s.replace("X", "").replace("Y", ", custNm: ''")));
    }
    eq(NONE, wrong("a.jsx", "", form.replace("X", ", custNm: ''").replace("Y", "").replace("save(form)", "save({ orderNo: form.orderNo, custName: form.custNm })")));
  }

  /** 페이지를 옮기거나 새 창을 여는 자리와, 값을 받아 쓰는 자리. */
  private static void opens() {
    for (String x : List.of("location.href @= '/a.do?no=' + no;", "window.location @= '/a.do'", "document.f.action @= '/a.do';", "$('#f').@attr('action', '/a.do').submit();", "$f.@attr({ action: '/a.do' })", "window.@open('/a.do')", "@open(url, 'p')", "location.@replace('/a.do')", "<a onclick=\"@location.href='/a.do'\">", "<a onclick=\"@window.open('/a.do')\">")) eq(true, FieldNames.opens(x.replace("@", ""), x.indexOf('@')));
    for (String x : List.of("@gfnCall('/a.do', fn)", "xhr.@open(type, '/a.do')", "$('#a').@data('url', '/a.do')", "$('#a').@load('/a.do')", "<a onclick=\"@fnAjax('/a.do')\">", "@")) eq(false, FieldNames.opens(x.replace("@", ""), x.indexOf('@')));
  }

  /** 닫히지 않은 글 · 빈 글에서 멈추지 않는다. */
  private static void broken() {
    for (String x : List.of("", "$.ajax({", "save(", "save(a", "list().then(", "for (const x of", "$.each(", "const a = { b: a }; save(a)", "rows.map(({", "<template><p v-for=\"", "useQuery(", "const a = useQuery<", "const [a, setA] = useState(", "this.a = ", "a.push(", "Object.assign(", "a.b = [", "[...a].sort(")) for (String p : List.of("a.vue", "a.tsx", "a.jsp", "a.js")) {
      wrong(p, "", x);
      wrong(p, "", "<script>" + x + "</script>");
    }
  }

  public static void main(String[] args) {
    received();
    typed();
    queries();
    sent();
    grids();
    forms();
    columns();
    pages();
    states();
    stateForms();
    opens();
    broken();
    System.out.println("FieldNamesCheck 통과");
  }

  private static void eq(Object expected, Object actual) {
    if (!Objects.equals(expected, actual)) throw new AssertionError("예상: " + expected + "\n실제: " + actual);
  }
}
