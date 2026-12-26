package ei.db.front;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 고친 화면을 다른 파일과 견주는 검사 자체 점검: 공통 · 화면 · 퍼블리싱 폴더가 따로인 프로젝트. java -cp out:test-out ei.db.front.FrontLinksCheck */
public class FrontLinksCheck {
  static void eq(Object a, Object b) { if (!java.util.Objects.equals(a, b)) throw new AssertionError("\n" + a + "\n!=\n" + b); }

  private static class Work implements FrontFlow.Files {
    final FrontFlowCheck.Project base = new FrontFlowCheck.Project();
    final Map<String, String> extras = new LinkedHashMap<>();
    final Map<String, String> packages = new LinkedHashMap<>();
    final Set<String> disk = new LinkedHashSet<>();

    Work file(String path, String text) {
      base.file(path, text);
      return this;
    }
    @Override public String text(String path) { return base.text(path); }
    @Override public Collection<String> all() { return base.all(); }
    @Override public Collection<String> withWord(String word) { return base.withWord(word); }
    @Override public List<String> aliases(String from, String spec) { return base.aliases(from, spec); }
    @Override public boolean exists(String path) { return base.all().contains(path) || disk.contains(path); }
    @Override public Map<String, String> extras() { return extras; }
    @Override public Map<String, String> packages() { return packages; }
    @Override public void check() {}
  }

  private static final String LIST = "/w/app/src/views/OrderList.vue";
  private static final String VUE = """
      <template>
        <div class="order-wrap">
          <OrderGrid :rows="rows" @select="onSelect" />
          <BaseButton label="조회" @click="search" />
          <el-table :data="rows" />
          <p>{{ $t('order.title') }}</p>
        </div>
      </template>
      <script setup>
      import { ref } from 'vue'
      import OrderGrid from './OrderGrid.vue'
      import { getOrders } from '@/api/order'
      import { toDate } from '@group/common'
      const rows = ref([])
      async function search() {
        const res = await getOrders({ from: toDate() })
        rows.value = res.data
      }
      function onSelect(row) {}
      </script>
      """;
  private static final String GRID = """
      <template><table class="order-table"><tr v-for="r in rows" :key="r.id" @click="$emit('select', r)"></tr></table></template>
      <script setup>
      defineProps({ rows: Array, title: String })
      defineEmits(['select'])
      </script>
      """;

  private static Work project() {
    Work w = new Work()
        .file(LIST, VUE)
        .file("/w/app/src/views/OrderGrid.vue", GRID)
        .file("/w/app/src/views/Other.vue", "<template><div class=\"page-title\"><BaseButton label=\"a\" /><el-table /><el-form /></div></template>\n<script setup>\n</script>\n")
        .file("/w/app/src/main.js", "import { createApp } from 'vue'\nimport common from '@group/common'\nimport App from './App.vue'\ncreateApp(App).use(common).mount('#app')\n")
        .file("/w/app/src/api/order.js", "import request from '@/utils/request'\nexport function getOrders(p) { return request.post('/api/orders', p) }\nexport async function getOrder(id) { return (await request.get('/api/orders/' + id)).data }\nexport default { getOrders }\n")
        .file("/w/app/src/utils/request.js", "import axios from 'axios'\nexport default axios.create({})\n")
        .file("/w/common/src/index.js", "import BaseButton from './components/Btn.vue'\nexport * from './date'\nexport default { install(app) { app.component('BaseButton', BaseButton) } }\n")
        .file("/w/common/src/date.js", "export const toDate = () => ''\n")
        .file("/w/common/src/components/Btn.vue", "<template><button>{{ label }}</button></template>\n<script>\nexport default { name: 'BaseButton', props: { label: String, size: { type: String } }, emits: ['press'] }\n</script>\n")
        .file("/w/pub/html/order_list.html", "<div class=\"order-wrap\"><table class=\"order-table\"><tr class=\"row-on\"></tr></table><div class=\"order-foot\"></div></div>\n");
    w.packages.put("@group/common", "/w/common");
    w.extras.put("/w/pub/css/order.css", ".order-wrap { padding: 0 }\n.order-table, .order-foot { width: 100% }\n");
    w.extras.put("/w/app/src/locales/ko.json", "{ \"order\": { \"title\": \"주문\", \"save\": \"저장\" } }");
    return w;
  }

  private static List<String> lines(Work w, String path, String after) { return FrontLinks.problems(w, Map.of(path, after), "").getOrDefault(path, List.of()); }

  /** VUE 에서 from 을 to 로 고친 답. */
  private static List<String> vue(String from, String to) {
    if (!VUE.contains(from)) throw new AssertionError(from);
    return lines(project(), LIST, VUE.replace(from, to));
  }

  private static void vue() {
    eq(Map.of(), FrontLinks.problems(project(), Map.of(LIST, VUE), ""));
    eq(List.of(), vue("label=\"조회\"", "label=\"조회\" size=\"s\" class=\"order-foot\" data-id=\"1\""));
    eq(List.of("자식 컴포넌트가 받지 않는 props: list (OrderGrid.vue)"), vue(":rows=\"rows\"", ":list=\"rows\""));
    eq(List.of("자식 컴포넌트가 알리지 않는 이벤트: @row-pick (OrderGrid.vue)"), vue("@select", "@row-pick"));
    // 이름으로 등록한, 다른 폴더의 공통 컴포넌트.
    eq(List.of("자식 컴포넌트가 받지 않는 props: color (Btn.vue)"), vue("label=\"조회\"", "label=\"조회\" color=\"red\""));
    eq(List.of("그 파일이 내보내지 않는 이름: saveOrders (@/api/order)"), vue("{ getOrders }", "{ getOrders, saveOrders }"));
    eq(List.of("그 파일이 내보내지 않는 이름: toMonth (@group/common)"), vue("{ toDate }", "{ toDate, toMonth }"));
    eq(List.of("없는 파일의 import: ./OrderPopup.vue"), vue("import OrderGrid", "import OrderPopup from './OrderPopup.vue'\nimport OrderGrid"));
    eq(List.of("없는 파일의 import: @/api/stock"), vue("import OrderGrid", "import { a } from '@/api/stock'\nimport OrderGrid"));
    eq(List.of(), vue("import OrderGrid", "import dayjs from 'dayjs'\nimport logo from './logo.png'\nimport './a.css'\nimport { h } from '@vendor/ui'\nimport OrderGrid"));
    eq(List.of("import 하지 않았거나 없는 컴포넌트: <OrderPopup>"), vue("<OrderGrid", "<OrderPopup />\n    <OrderGrid"));
    // 라이브러리 컴포넌트는 처음 쓰는 것이어도 알리지 않는다.
    eq(List.of(), vue("<OrderGrid", "<el-tree />\n    <OrderGrid"));
    eq(List.of("await 없이 결과를 쓴 호출: getOrder()"), lines(project(), LIST, VUE.replace("{ getOrders }", "{ getOrders, getOrder }").replace("function onSelect(row) {}", "function onSelect(row) {\n  const one = getOrder(row.id)\n  rows.value = one.items\n}")));
    eq(List.of(), vue("order.title", "order.save"));
    eq(List.of("소스에 없는 다국어 키(지어내지 말고 있는 키나 빈 문자열로): order.remove"), vue("order.title", "order.remove"));
    eq(List.of(), FrontLinks.problems(project(), Map.of(LIST, VUE.replace("order.title", "order.remove")), "키는 order.remove 로 해줘").getOrDefault(LIST, List.of()));
    eq(List.of("CSS 와 다른 화면 어디에도 없는 class: order-head"), vue("class=\"order-wrap\"", "class=\"order-wrap order-head el-row\""));
    eq(true, FrontLinks.soft("CSS 와 다른 화면 어디에도 없는 class: order-head"));
  }

  /** w 에서 path 를 before 로 두고 after 로 고친 답. */
  private static List<String> changed(Work w, String path, String before, String after) { return lines(w.file(path, before), path, after); }

  /** 알 수 없는 것은 알리지 않는다. */
  private static void unsure() {
    String page = "/w/app/src/views/A.vue";
    String has = "<template><div><Kid /></div></template>\n<script setup>\nimport Kid from './Kid.vue'\n</script>\n";
    String to = has.replace("<Kid />", "<Kid :rows=\"r\" @picked=\"f\" />").replace("import Kid", "const r = 1\nconst f = 2\nimport Kid");
    for (String kid : List.of("<script lang=\"ts\">\n@Component export default class Kid extends Vue { @Prop() readonly rows!: Order[]; @Emit('picked') pick(r) { return r } }\n</script>",
                              "<script>\nimport { props } from './kid'\nexport default { name: 'Kid', props, setup(props) {} }\n</script>", "<script src=\"./Kid.js\"></script>"))
      eq(List.of(), changed(project().file("/w/app/src/views/Kid.vue", "<template><div>a</div></template>\n" + kid), page, has, to));
    Work w = project().file("/w/app/src/views/Kid.vue", "<template><div @click=\"$emit('update:' + a, 1)\">a</div></template>\n<script setup lang=\"ts\">\ninterface Props {\n  readonly rows: Order[]\n  readonly pageSize?: number\n  onSave?: () => void\n}\ndefineProps<Props>()\n</script>");
    eq(List.of(), changed(w, page, has, has.replace("<Kid />", "<Kid :rows=\"1\" :page-size=\"1\" @update:name=\"1\" />")));
    eq(List.of("자식 컴포넌트가 받지 않는 props: size (Kid.vue)"), changed(w, page, has, has.replace("<Kid />", "<Kid :size=\"1\" />")));
    w = project().file("/w/app/src/views/Kid.vue", "<template><div>a</div></template>\n<script>\nexport default { props: { onSave: Function }, setup(props, { emit }) { return useSave(emit) } }\n</script>");
    eq(List.of(), changed(w, page, has, has.replace("<Kid />", "<Kid @saved=\"1\" @save=\"1\" />")));
    // 이름만 같은 다른 컴포넌트
    for (String script : List.of("const EditDialog = defineAsyncComponent(() => import('@/components/EditDialog.vue'))", "export default { components: { EditDialog: () => import('@/components/EditDialog.vue') } }")) {
      w = project().file("/w/app/src/components/EditDialog.vue", "<template><div /></template>\n<script>\nexport default { props: ['orderId'] }\n</script>").file("/w/app/src/views/user/EditDialog.vue", "<template><div /></template>\n<script>\nexport default { props: ['userId'] }\n</script>");
      String b = "<template><p /></template>\n<script>\n" + script + "\n</script>\n";
      eq(List.of(), changed(w, "/w/app/src/views/user/Index.vue", b, b.replace("<p />", "<EditDialog :order-id=\"1\" />")));
      eq(List.of("자식 컴포넌트가 받지 않는 props: user-id (EditDialog.vue)"), changed(w, "/w/app/src/views/user/Index.vue", b, b.replace("<p />", "<EditDialog :user-id=\"1\" />")));
    }
    w = project().file("/w/app/src/components/Grid.vue", "<template><div /></template>\n<script>\nexport default { props: ['list'] }\n</script>");
    String grid = "<template><p /></template>\n<script>\nimport OrderGrid from './OrderGrid.vue'\nexport default { components: { Grid: OrderGrid } }\n</script>\n";
    eq(List.of(), changed(w, page, grid, grid.replace("<p />", "<Grid :rows=\"1\" />")));
    // 라이브러리 · Nuxt 의 컴포넌트
    String bare = "<template><p /></template>\n<script setup>\n</script>\n";
    w = project().file("/w/app/src/views/B1.vue", "<template><VBtn /><VCard /></template>").file("/w/app/src/views/B2.vue", "<template><VBtn /><VCard /></template>");
    eq(List.of(), changed(w, page, bare, bare.replace("<p />", "<VDialog />")));
    w = project().file("/w/app/src/components/order/Popup.vue", bare).file("/w/app/src/components/base/Button.vue", bare).file("/w/app/src/views/B1.vue", "<template><BaseButton /></template>");
    eq(List.of(), changed(w, page, bare, bare.replace("<p />", "<OrderPopup /><LazyOrderPopup />")));
    // 두 앱이 같은 이름으로 등록한 컴포넌트
    w = new Work().file("/w/app1/src/main.js", "import G from './Grid.vue'\napp.component('BaseGrid', G)\n").file("/w/app1/src/Grid.vue", "<template><div /></template>\n<script>\nexport default { props: ['rows'] }\n</script>")
        .file("/w/app2/src/main.js", "import G from './components/Grid.vue'\napp.component('BaseGrid', G)\n").file("/w/app2/src/components/Grid.vue", "<template><div /></template>\n<script>\nexport default { props: ['items', 'heading'] }\n</script>");
    eq(List.of(), changed(w, "/w/app2/src/views/B.vue", bare, bare.replace("<p />", "<BaseGrid heading=\"a\" />")));
    eq(List.of("자식 컴포넌트가 받지 않는 props: rows (Grid.vue)"), changed(w, "/w/app2/src/views/B.vue", bare, bare.replace("<p />", "<BaseGrid :rows=\"1\" />")));
    // 실행할 때 채우는 객체, 이어 붙인 경로
    w = project().file("/w/app/src/api/index.js", "const api = {}\nconst files = require.context('./modules', false, /\\.js$/)\nfiles.keys().forEach(k => Object.assign(api, files(k)))\nexport default api\n");
    eq(List.of(), changed(w, page, bare, bare.replace("<script setup>\n", "<script setup>\nimport api from '@/api'\napi.getOrders()\nconst load = l => import('@/lang/locale-' + l)\n")));
    w = new Work().file("/j/a.jsp", "<script src=\"https://cdn.x/html2canvas.min.js\"></script>\n<script>\nfunction a() {}\n</script>\n").file("/j/js/common.js", "function fnPaging() {}\n").file("/j/js/order.js", "function b() {}\n");
    eq(List.of(), lines(w, "/j/a.jsp", w.text("/j/a.jsp").replace("{}", "{ html2canvas(1); }")));
    eq(List.of(), lines(w, "/j/js/order.js", "function b() { fnPaging(1); clearTimeout(1); }\n"));
    eq(List.of("프로젝트에 없는 함수: fnSaveAll"), lines(w, "/j/js/order.js", "function b() { fnSaveAll(1); }\n"));
    // React: 안쪽까지 나눠 받는 props, 약속이 아닌 결과
    w = new Work().file("/r/Card.jsx", "export default function Card({ order: { id, name }, onClose }) { return <p onClick={onClose}>{id}{name}</p>; }\n").file("/r/client.js", "export const createClient = (base) => axios.create({ baseURL: base });\nexport function newCancel() { return axios.CancelToken.source(); }\n");
    String r = "export default function A() { return <p>1</p>; }\n";
    eq(List.of(), changed(w, "/r/A.jsx", r, "import Card from './Card';\nimport { createClient, newCancel } from './client';\nexport default function A() { const http = createClient('/x'); const src = newCancel(); http.get('/a', { cancelToken: src.token }); return <Card order={{ id: 1 }} onClose={() => 1} />; }\n"));
  }

  /** 메시지 · CSS 를 찾는 여러 모양. */
  private static void words() {
    String page = "/w/app/src/views/A.vue";
    String has = "<template><p>{{ $t('order.title') }}</p></template>\n<script setup>\n</script>\n";
    // 같은 답에서 등록한 키와 class
    Map<String, String> both = new LinkedHashMap<>();
    both.put(LIST, VUE.replace("order.title", "order.memo").replace("order-wrap", "order-wrap order-head"));
    both.put("/w/app/src/locales/ko.json", "{ \"order\": { \"title\": \"주문\", \"memo\": \"메모\" } }");
    both.put("/w/pub/css/order.css", ".order-wrap .order-head { x: 1 }");
    eq(Map.of(), FrontLinks.problems(project(), both, ""));
    record One(String file, String text, String key) {}
    for (One o : List.of(new One("ko/item.json", "{ \"item\": { \"count_one\": \"1\", \"count_other\": \"n\" } }", "item.count"), new One("ko/order/list.json", "{ \"title\": \"목록\" }", "order.list.title"), new One("ko.yml", "stock:\n  popup: # 팝업\n    title: 팝업\n", "stock.popup.title"),
                         new One("en.json", "{ \"stock\": { \"popup.title\": \"a\" } }", "stock.popup.title"))) {
      Work w = project();
      w.extras.put("/w/app/src/locales/" + o.file, o.text);
      eq(List.of(), changed(w, page, has, has.replace("order.title') }}", "order.title') }}{{ $t('" + o.key + "') }}")));
    }
    Work w = project().file("/w/app/src/locales/lang/ko/routes/basic.ts", "export default { login: '로그인' }");
    eq(List.of(), changed(w, page, has, has.replace("order.title') }}", "order.title') }}{{ $t('routes.basic.login') }}")));
    eq(List.of(), changed(project(), page, has, has.replace("order.title') }}", "order.title') }}{{ $t('order.memo') }}") + "<i18n>\n{ \"ko\": { \"order\": { \"memo\": \"메모\" } } }\n</i18n>\n"));
    // 메시지가 DB · 서버에 있는 프로젝트
    String jsp = "<p><spring:message code=\"label.name\"/></p>\n";
    eq(List.of(), changed(project(), "/w/app/web/a.jsp", jsp, jsp + "<spring:message code=\"label.memo\"/>\n"));
    eq(List.of(), changed(project(), page, has, has.replace("<p>", "<p><spring:message code=\"label.memo\" text=\"메모\"/>")));
    // SCSS · CSS 도구
    for (One o : List.of(new One("b.scss", ".card { &__title { x: 1 } &-body { x: 1 } }", "card__title"), new One("b.scss", "@for $i from 1 through 9 { .mt-#{$i} { x: 1 } }", "mt-10"), new One("b.scss", "@import \"~bootstrap/scss/bootstrap\";", "col-md-6"), new One("b.scss", "@use \"../../node_modules/bootstrap/scss/bootstrap\";", "col-md-6"))) {
      Work c = project();
      c.extras.put("/w/app/src/" + o.file, o.text);
      eq(List.of(), changed(c, page, has, has.replace("<p>", "<p class=\"" + o.key + "\">")));
    }
    eq(List.of("CSS 와 다른 화면 어디에도 없는 class: card__head"), changed(project(), page, has, has.replace("<p>", "<p class=\"card__head\">")));
    // 키 하나를 바꾸는 데 모든 화면을 훑지 않는다.
    Work many = project();
    for (int k = 0; k < 2000; k++) many.file("/w/app/src/views/m/V" + k + ".vue", "<template><p title=\"a\">" + "title name status ".repeat(200) + "</p></template>");
    long at = System.nanoTime();
    lines(many, LIST, VUE.replace("order.title", "order.save"));
    eq(true, System.nanoTime() - at < 10_000_000_000L);
  }

  /** 자식을 고쳐 다른 화면이 어긋나는 것, 같이 만든 새 파일. */
  private static void together() {
    String grid = "/w/app/src/views/OrderGrid.vue";
    eq(Map.of(LIST, List.of("자식 컴포넌트가 받지 않는 props: rows (OrderGrid.vue)")), FrontLinks.problems(project(), Map.of(grid, GRID.replace("rows: Array", "list: Array").replace("in rows", "in list")), ""));
    Map<String, String> both = new LinkedHashMap<>();
    both.put(LIST, VUE.replace("import OrderGrid", "import OrderPopup from './OrderPopup.vue'\nimport OrderGrid").replace("<OrderGrid", "<OrderPopup :open=\"true\" />\n    <OrderGrid"));
    both.put("/w/app/src/views/OrderPopup.vue", "<template><div v-if=\"open\" /></template>\n<script setup>\ndefineProps({ open: Boolean })\n</script>\n");
    eq(Map.of(), FrontLinks.problems(project(), both, ""));
    eq("없는 파일의 import: ./A.vue", FrontLinks.without("없는 파일의 import: ./A.vue, ./OrderPopup.vue", "OrderPopup.vue 를 만든다"));
    eq(null, FrontLinks.without("자식 컴포넌트가 받지 않는 props: color (Btn.vue)", "color 를 받게 한다"));
  }

  private static void react() {
    String list = "/r/src/OrderList.tsx";
    String text = """
        import { useEffect, useState } from 'react';
        import { OrderTable } from './OrderTable';
        import * as api from './api';
        export function OrderList() {
          const [rows, setRows] = useState<Order[]>([]);
          useEffect(() => { api.list().then(setRows); }, []);
          return <OrderTable rows={rows} onPick={(r) => setRows([r])} />;
        }
        """;
    Work w = new Work().file(list, text)
        .file("/r/src/OrderTable.tsx", "type Props = { rows: Order[]; onPick: (r: Order) => void };\nexport function OrderTable({ rows, onPick }: Props) {\n  return <table>{rows.map(r => <tr key={r.id} onClick={() => onPick(r)} />)}</table>;\n}\n")
        .file("/r/src/api.ts", "export const list = () => fetch('/api/orders').then(r => r.json());\n");
    eq(List.of("자식 컴포넌트가 받지 않는 props: onSelect (OrderTable.tsx)"), lines(w, list, text.replace("onPick=", "onSelect=")));
    eq(List.of("그 파일이 내보내지 않는 이름: api.save (./api)"), lines(w, list, text.replace("api.list()", "api.save()")));
    eq(List.of(), lines(w, list, text.replace("<OrderTable", "<OrderTable key=\"a\"")));
  }

  private static void jsp() {
    String page = "/j/WEB-INF/order.jsp";
    String text = "<script src=\"/js/common.js\"></script>\n<button onclick=\"search()\">조회</button>\n<script>\nfunction search() { fn_call('/a'); }\n</script>\n";
    Work w = new Work().file(page, text).file("/j/js/common.js", "function fn_call(u) {}\nfunction fn_popup(u) {}\n");
    eq(List.of(), lines(w, page, text.replace("fn_call('/a')", "fn_popup('/a')")));
    eq(List.of("프로젝트에 없는 함수: fn_save"), lines(w, page, text.replace("fn_call('/a')", "fn_save('/a')")));
    eq(List.of("프로젝트에 없는 함수: excel"), lines(w, page, text.replace("onclick=\"search()\"", "onclick=\"excel()\"")));
  }

  private static void alias() {
    eq(List.of("src/api/a"), FrontAlias.targets("export default defineConfig({ resolve: { alias: { '@': fileURLToPath(new URL('./src', import.meta.url)) } } })", "@/api/a"));
    eq(List.of("../common/src/x"), FrontAlias.targets("module.exports = { chainWebpack: c => { c.resolve.alias.set('@common', path.resolve(__dirname, '../common/src')) } }", "@common/x"));
    eq(List.of("../common/src/x"), FrontAlias.targets("resolve: { alias: [{ find: '@common', replacement: path.resolve(__dirname, '../common/src') }] }", "@common/x"));
    eq(List.of("src/a"), FrontAlias.targets("resolve: {\n  alias: {\n    'vue$': 'vue/dist/vue.esm.js',\n    '@': resolve('src'),\n  }\n}", "@/a"));
    eq(List.of(), FrontAlias.targets("resolve: { alias: { '@': resolve('src') } }", "axios"));
    String one = "alias: { '@': path.resolve(__dirname, 'src'), '@common': path.resolve(__dirname, '../common/src') }";
    eq(List.of("src/a"), FrontAlias.targets(one, "@/a"));
    eq(List.of("../common/src/a"), FrontAlias.targets(one, "@common/a"));
    String set = "config.resolve.alias.set('@', resolve('src')).set('@common', path.resolve(__dirname, '..', 'common', 'src'))";
    eq(List.of("src/a"), FrontAlias.targets(set, "@/a"));
    eq(List.of("../common/src/a"), FrontAlias.targets(set, "@common/a"));
    // tsconfig 의 baseUrl 이 만든 후보로 라이브러리를 우리 파일로 보지 않는다.
    Work w = new Work() {
      @Override public List<String> aliases(String from, String spec) { return List.of("/v/" + spec); }
    };
    w.file("/v/src/validators/index.js", "export const isPhone = 1\n");
    eq(List.of(), changed(w, "/v/src/A.vue", "<script setup>\n</script>\n", "<script setup>\nimport { required } from '@vuelidate/validators'\nrequired()\n</script>\n"));
  }

  private static void publish() {
    Work w = project();
    Set<String> used = Publish.classes(VUE + GRID);
    eq(true, used.containsAll(List.of("order-wrap", "order-table")));
    eq(Set.of("a", "on", "b-c"), Publish.classes("<div class=\"a\" :class=\"{ on: open, 'b-c': row.x }\">").stream().filter(n -> !n.equals("open")).collect(java.util.stream.Collectors.toSet()));
    eq(Map.of("/w/pub/css/order.css", ".order-wrap { padding: 0 }\n\n.order-table, .order-foot { width: 100% }\n\n"), Publish.styles(w.extras, used, 2));
    eq(".a { x: 1 }\n\n", Publish.rules("/* .a {} */\n.b { y: 1 }\n.a { x: 1 }\n", Set.of("a")));
    eq("@media print {\n.a { x: 1 }\n}\n\n", Publish.rules("@media print { .a { x: 1 } " + ".b { y: 1 } ".repeat(200) + "}", Set.of("a")));
    eq(null, Publish.markup(w, w.all(), LIST, Set.of("order-wrap", "order-table")));
    eq("/w/pub/html/order_list.html", Publish.markup(w, w.all(), LIST, Set.of("order-wrap", "order-table", "order-foot", "search")));
    eq(List.of("/w/common/src/components/Btn.vue", "/w/app/src/api/order.js", "/w/common/src/date.js"), new FrontFlow(w, List.of()).commons(LIST, 5));
  }

  private static void longRules() {
    String scss = ".order-page { display: flex; gap: 8px;\n" + "  .x { y: 1; }\n".repeat(200) + "  .grid { z: 1; }\n}\n";
    String some = Publish.rules(scss, Set.of("order-page", "grid"));
    eq(true, some.contains("display: flex;") && some.contains("gap: 8px;") && some.contains(".grid { z: 1; }") && !some.contains(".x"));
    Map<String, String> files = new LinkedHashMap<>();
    files.put("a.css", ".ico { background: url(data:image/png;base64," + "A".repeat(9000) + ") }\n.wrap { x: 1 }");
    eq(true, Publish.styles(files, Set.of("ico", "wrap"), 2).get("a.css").contains(".wrap { x: 1 }"));
  }

  private static void fields() {
    Map<String, String> dto = Map.of("orderdate", "orderDate", "custname", "custName", "qty", "qty");
    Set<String> calls = Set.of("save", "list");
    String was = "<template><p>{{ row.custName }}</p></template>\n<script setup>\nimport { save } from '@/api/order'\nsave({ custName: 1 })\n</script>\n";
    eq(List.of("orderDt → orderDate"), FieldNames.wrong("a.vue", was, was.replace("</p>", "{{ row.orderDt }}</p>"), dto, List.of(), calls));
    eq(List.of(), FieldNames.wrong("a.vue", was, was.replace("</p>", "{{ row.orderDate }}{{ row.memo }}</p>"), dto, List.of(), calls));
    eq(List.of(), FieldNames.wrong("a.vue", was, was.replace("</p>", "{{ row.orderDt }}</p>"), dto, List.of("private String orderDt;"), calls));
    eq(List.of("custNm → custName"), FieldNames.wrong("a.vue", was, was.replace("custName: 1", "custNm: 1"), dto, List.of(), calls));
    String react = "import { list } from './api';\nexport function A() { const [row, setRow] = useState({}); return <td>{row.custName}</td>; }\n";
    eq(List.of("orderDt → orderDate"), FieldNames.wrong("a.tsx", react, react.replace("</td>", "{row.orderDt}</td>"), dto, List.of(), calls));
    // 화면이 만든 이름, 부모 · 스토어 · 라이브러리의 것
    String script = "<template><p>X</p></template>\n<script setup>\nimport { save } from '@/api/order'\nimport { Modal } from 'ant-design-vue'\nconst props = defineProps({ order: Object, rows: Array })\nconst store = useOrderStore()\nconst list = ref([])\n</script>\n";
    for (String x : List.of("{{ order.orderDt }}", "{{ props.order.orderDt }}", "{{ store.orderDt.length }}", "{{ store.now.orderDt }}", "{{ $route.query.orderDt }}", "<i v-for=\"r in rows\">{{ r.orderDt }}</i>")) eq(List.of(), FieldNames.wrong("a.vue", script, script.replace("X", x), dto, List.of(), calls));
    eq(List.of("orderDt → orderDate"), FieldNames.wrong("a.vue", script, script.replace("X", "<i v-for=\"r in list\">{{ r.orderDt }}</i>"), dto, List.of(), calls));
    eq(List.of(), FieldNames.wrong("a.vue", script, script.replace("X", "<i v-for=\"r in list\">{{ r.orderDateStr }}</i>").replace("</script>", "for (const r of list.value) r.orderDateStr = fmt(r.orderDate)\n</script>"), dto, List.of(), calls));
    eq(List.of(), FieldNames.wrong("a.vue", script, script.replace("</script>", "Modal.confirm({ custNam: 1 })\n</script>"), dto, List.of(), calls));
  }

  public static void main(String[] args) {
    vue();
    unsure();
    words();
    longRules();
    together();
    react();
    jsp();
    alias();
    publish();
    fields();
    System.out.println("FrontLinksCheck 통과");
  }
}
