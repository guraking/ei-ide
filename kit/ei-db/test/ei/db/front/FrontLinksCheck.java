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
    eq(List.of("자식 컴포넌트가 emit 하지 않는 이벤트: @row-pick (OrderGrid.vue)"), vue("@select", "@row-pick"));
    // change 는 안에 값을 넣는 요소가 있어야 난다. click 은 어디서나 난다.
    eq(List.of("자식 컴포넌트가 emit 하지 않는 이벤트: @change (Btn.vue)"), vue("label=\"조회\"", "label=\"조회\" @change=\"1\" @click=\"1\""));
    Work typed = project().file("/w/common/src/components/Btn.vue", "<template><label><input type=\"checkbox\"></label></template>\n<script>\nexport default { name: 'BaseButton', props: { label: String }, emits: ['press'] }\n</script>\n");
    eq(List.of(), lines(typed, LIST, VUE.replace("label=\"조회\"", "label=\"조회\" @change=\"1\"")));
    // 이름으로 등록한, 다른 폴더의 공통 컴포넌트.
    eq(List.of("자식 컴포넌트가 받지 않는 props: color (Btn.vue)"), vue("label=\"조회\"", "label=\"조회\" color=\"red\""));
    eq(List.of("그 파일에서 export 하지 않은 이름: saveOrders (@/api/order)"), vue("{ getOrders }", "{ getOrders, saveOrders }"));
    eq(List.of("그 파일에서 export 하지 않은 이름: toMonth (@group/common)"), vue("{ toDate }", "{ toDate, toMonth }"));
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
    for (One o : List.of(new One("ko/item.json", "{ \"item\": { \"count_one\": \"1\", \"count_other\": \"n\" } }", "item.count"), new One("ko/order/list.json", "{ \"title\": \"목록\" }", "order.list.title"), new One("ko.json", "{ \"error\": { \"404\": { \"title\": \"없음\" } } }", "error.404.title"), new One("ko.yml", "stock:\n  popup: # 팝업\n    title: 팝업\n", "stock.popup.title"),
                         new One("en.json", "{ \"stock\": { \"popup.title\": \"a\" } }", "stock.popup.title"))) {
      Work w = project();
      w.extras.put("/w/app/src/locales/" + o.file, o.text);
      eq(List.of(), changed(w, page, has, has.replace("order.title') }}", "order.title') }}{{ $t('" + o.key + "') }}")));
    }
    Work w = project().file("/w/app/src/locales/lang/ko/routes/basic.ts", "export default { login: '로그인' }");
    eq(List.of(), changed(w, page, has, has.replace("order.title') }}", "order.title') }}{{ $t('routes.basic.login') }}")));
    for (String[] o : new String[][]{{"error.404.title", "[]"}, {"error.500.title", "[소스에 없는 다국어 키(지어내지 말고 있는 키나 빈 문자열로): error.500.title]"}, {"menus.0.name", "[]"}})
      eq(o[1], changed(project().file("/w/app/src/locales/ko.ts", "export default { error: { common: '에러', 404: { title: '없음' } }, menus: [{ name: '주문' }] }"), page, has, has.replace("order.title') }}", "order.title') }}{{ $t('" + o[0] + "') }}")).toString());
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

  /** 앞의 답이 고쳐 두고 반영하지 않은 것은 이미 있는 소스로 친다. */
  private static void drafts() {
    String grid = "/w/app/src/views/OrderGrid.vue";
    String other = "/w/app/src/views/Other.vue";
    Work w = project();
    Map<String, String> after = new LinkedHashMap<>();
    after.put(grid, GRID.replace("rows: Array", "list: Array").replace("in rows", "in list"));
    after.put(other, w.text(other).replace("label=\"a\"", "label=\"b\""));
    eq(Map.of(), FrontLinks.problems(w, after, Set.of(other), ""));
    eq(Map.of(LIST, List.of("자식 컴포넌트가 받지 않는 props: rows (OrderGrid.vue)")), FrontLinks.problems(w, after, Set.of(grid), ""));
    // 앞의 답에서 등록한 키 · 만든 파일은 있는 것이다.
    after.put("/w/app/src/locales/ko.json", "{ \"order\": { \"title\": \"주문\", \"memo\": \"메모\" } }");
    after.put("/w/app/src/api/stock.js", "export const a = 1\n");
    after.put(other, w.text(other).replace("<el-form />", "{{ $t('order.memo') }}<OrderGrid :list=\"[]\" />").replace("<script setup>\n", "<script setup>\nimport OrderGrid from './OrderGrid.vue'\nimport { a } from '@/api/stock'\n"));
    eq(Map.of(), FrontLinks.problems(w, after, Set.of(other), ""));
    // 뒤 단계에서 고칠 파일에 있어야 하는 것
    String later = "src/api/order.js 저장 API 저장하는 함수를 더한다\nsrc/views/OrderGrid.vue 표 건수를 받아 표 아래에 보인다\n";
    eq(null, FrontLinks.without("그 파일에서 export 하지 않은 이름: saveOrder (@/api/order)", later));
    eq(null, FrontLinks.without("자식 컴포넌트가 받지 않는 props: total (OrderGrid.vue)", later));
    eq("자식 컴포넌트가 받지 않는 props: total (Btn.vue)", FrontLinks.without("자식 컴포넌트가 받지 않는 props: total (Btn.vue), page (OrderGrid.vue)", later));
    eq("그 파일에서 export 하지 않은 이름: a (./list)", FrontLinks.without("그 파일에서 export 하지 않은 이름: a (./list)", "order list 화면"));
  }

  /** import 경로와 내보낸 이름. */
  private static void modules() {
    String page = "/w/app/src/views/A.vue";
    String bare = "<template><p /></template>\n<script setup>\nimport { h } from 'vue'\n</script>\n";
    // 별칭이 가리키는 폴더가 프로젝트에 있을 때만 없는 파일이라고 한다.
    Work w = new Work() {
      @Override public List<String> aliases(String from, String spec) { return FrontAlias.targets("alias: {\n '@common': resolve('../common/src'),\n '@gen': resolve('../gen'),\n 'vue': 'vue/dist/vue.esm.js'\n}", spec).stream().map(t -> "/w/app/" + t).toList(); }
    };
    w.file("/w/common/src/components/Btn.vue", "<template><b /></template>");
    for (String ok : List.of("import Btn from '@common/components/Btn.vue'", "import a from '@gen/a'", "import Vue from 'vue'", "import x from '@commons/x'")) eq(List.of(), changed(w, page, bare, bare.replace("import { h }", ok + "\nimport { h }")));
    eq(List.of("없는 파일의 import: @common/components/Paging.vue"), changed(w, page, bare, bare.replace("import { h }", "import P from '@common/components/Paging.vue'\nimport { h }")));
    // baseUrl: 첫 폴더가 있는 것만, node_modules 에 있으면 라이브러리다.
    w = new Work() {
      @Override public List<String> aliases(String from, String spec) { return List.of("/v/src/" + spec); }
    };
    w.file("/v/src/components/Modal.js", "export default 1\n").file("/v/src/charts/a.js", "export default 1\n");
    w.disk.add("/v/node_modules/charts");
    eq(List.of("없는 파일의 import: components/CartPanel"), changed(w, "/v/src/A.vue", bare, bare.replace("import { h }", "import a from 'components/Modal'\nimport b from 'components/CartPanel'\nimport c from 'lodash/get'\nimport e from 'charts/lib/x'\nimport { h }")));
    // Nuxt: 설정 없이 쓰는 ~/ · @/
    w = new Work().file("/n/types/product.ts", "export interface Product { id: string }\n");
    String nuxt = "<script setup lang=\"ts\">\nimport type { Product } from '~/types/product'\n</script>\n";
    eq(List.of("없는 파일의 import: ~/types/order, @/types/stock"), changed(w, "/n/pages/index.vue", nuxt, nuxt.replace("import type", "import type { O } from '~/types/order'\nimport type { S } from '@/types/stock'\nimport type")));
    eq(List.of(), changed(w, "/n/pages/b.vue", bare, bare.replace("import { h }", "import type { O } from '~/types/order'\nimport { h }")));
    // 다시 내보내기
    w = new Work().file("/r/api/stock.ts", "export const stockApi = { list() {} }\n");
    String index = "export * from './stock'\n";
    eq(List.of(), changed(w, "/r/api/index.ts", index, index + "export { stockApi as api } from './stock'\n"));
    eq(List.of("없는 파일의 import: ./code, ./order", "그 파일에서 export 하지 않은 이름: orderApi (./stock)"), changed(w, "/r/api/index.ts", index, index + "export * from './order'\nexport { a } from './code'\nexport { orderApi } from './stock'\n"));
    // export default 뿐인 파일을 { } 로 받기
    w = new Work().file("/r/Dialog.jsx", "export default function Dialog(props) { return <p>{props.open}</p>; }\n").file("/r/Card.jsx", "function Card() { return <p />; }\nexport { Card };\nexport default Card;\n");
    String a = "export const A = () => <p />;\n";
    eq(List.of("그 파일에서 export 하지 않은 이름: Dialog (./Dialog)"), changed(w, "/r/A.jsx", a, "import { Dialog } from './Dialog';\nimport { Card } from './Card';\nimport { default as D } from './Dialog';\n" + a));
    // API 객체에 없는 함수
    String api = "export const stockApi = {\n  list(s: S): Promise<Stock[]> { return get<Stock[]>('/a', { ...s }) },\n  detail: (id: number) => http.delete(`/a/${id}`),\n  async save(s: S) {},\n  keys: ['a']\n}\nstockApi.open = () => 1\n";
    String use = "import { stockApi } from './stock'\nexport const load = () => stockApi.list()\n";
    w = new Work().file("/r/stock.ts", api);
    eq(List.of(), changed(w, "/r/b.ts", use, use.replace("stockApi.list()", "[stockApi.detail(1), stockApi.save(), stockApi.open()]")));
    eq(List.of("그 파일에서 export 하지 않은 이름: stockApi.remove (./stock), stockApi.delete (./stock)"), changed(w, "/r/b.ts", use, use.replace("stockApi.list()", "[stockApi.remove(1), stockApi.delete(1)]")));
    eq(Map.of("/r/b.ts", List.of("그 파일에서 export 하지 않은 이름: stockApi.list (./stock)")), FrontLinks.problems(w.file("/r/b.ts", use), Map.of("/r/stock.ts", api.replace("  list(", "  search(")), ""));
    for (String more : List.of("stockApi[name] = 1", "Object.assign(stockApi, extra)", "register(stockApi)")) eq(List.of(), changed(new Work().file("/r/stock.ts", api + more + "\n"), "/r/b.ts", use, use.replace("list()", "remove()")));
    for (String more : List.of("[NAME]: 1,", "async [NAME]() {},", "...base,")) eq(List.of(), changed(new Work().file("/r/stock.ts", api.replace("  async save", "  " + more + "\n  async save")), "/r/b.ts", use, use.replace("list()", "remove()")));
    // 돌려주는 타입이 Promise 인 함수
    String late = "<template><p /></template>\n<script setup lang=\"ts\">\nimport { ref } from 'vue'\nimport { stockApi, now } from './stock'\nconst rows = ref([])\nasync function load() {\n  rows.value = await stockApi.list()\n}\n</script>\n";
    w = new Work().file("/r/stock.ts", api + "export function now(): Promise<number> | number { return cached() }\n");
    eq(List.of("await 없이 결과를 쓴 호출: stockApi.list()"), changed(w, "/r/L.vue", late, late.replace("await stockApi", "stockApi")));
    eq(List.of(), changed(w, "/r/L.vue", late, late.replace("await stockApi.list()", "now()")));
  }

  /** 자식 컴포넌트를 찾는 여러 모양. */
  private static void kids() {
    String page = "/w/app/src/views/A.vue";
    String title = "<template><h2>{{ title }}</h2></template>\n<script setup lang=\"ts\">\ndefineProps<{ title: string }>()\n</script>\n";
    // 어느 요소에나 붙는 속성
    eq(List.of(), vue("label=\"조회\"", "label=\"조회\" inert spellcheck=\"false\" inputmode=\"numeric\" translate=\"no\""));
    // index.ts 로 다시 내보낸 script setup 화면
    for (String index : List.of("export { default as PageTitle } from './PageTitle.vue'\n", "import PageTitle from './PageTitle.vue'\nexport { PageTitle }\n", "export * from './title'\n")) {
      Work w = new Work().file("/w/ui/PageTitle.vue", title).file("/w/ui/index.ts", index).file("/w/ui/title.ts", "import T from './PageTitle.vue'\nexport { T as PageTitle }\n");
      String has = "<template><PageTitle title=\"a\" /></template>\n<script setup>\nimport { PageTitle } from '../ui'\n</script>\n";
      eq(List.of("자식 컴포넌트가 받지 않는 props: subtitle (PageTitle.vue)"), changed(w, "/w/app/A.vue", has, has.replace("title=\"a\"", "title=\"a\" subtitle=\"b\"")));
    }
    // 소문자로 쓴 태그. HTML 의 것은 아니다.
    Work w = project().file("/w/app/src/views/Pagination.vue", title).file("/w/app/src/views/Table.vue", title);
    String has = "<template><div><pagination title=\"a\" /><table></table></div></template>\n<script>\nimport Pagination from './Pagination'\nimport Table from './Table'\nexport default { components: { Pagination, Table } }\n</script>\n";
    eq(List.of("자식 컴포넌트가 받지 않는 props: page-count (Pagination.vue)"), changed(w, page, has, has.replace("<table>", "<table border=\"1\">").replace("title=\"a\"", ":page-count=\"1\"")));
    // Nuxt 의 폴더 이름을 앞에 붙인 컴포넌트
    w = new Work().file("/n/components/product/Card.vue", "<template><div>{{ product }}</div></template>\n<script setup>\ndefineProps({ product: Object })\ndefineEmits(['buy'])\n</script>\n");
    has = "<template><div><ProductCard :product=\"p\" @buy=\"b\" /></div></template>\n<script setup>\nconst p = 1\nconst b = 2\n</script>\n";
    w.file("/n/pages/b.vue", has);
    eq(List.of(), changed(w, "/n/pages/a.vue", has, has.replace("<div>", "<div><LazyProductCard :product=\"p\" />")));
    eq(List.of("자식 컴포넌트가 받지 않는 props: item (Card.vue)", "자식 컴포넌트가 emit 하지 않는 이벤트: @purchase (Card.vue)"), changed(w, "/n/pages/a.vue", has, has.replace(":product", ":item").replace("@buy", "@purchase")));
    eq(List.of("import 하지 않았거나 없는 컴포넌트: <ProductFilter>"), changed(w, "/n/pages/a.vue", has, has.replace("<div>", "<div><ProductFilter />")));
    // 폴더 이름과 앞이 같은 라이브러리 태그
    w = new Work().file("/n/components/el/Table.vue", "<template><div /></template>\n<script setup>\ndefineProps({ list: Array })\n</script>\n").file("/n/pages/b.vue", "<template><div><el-table /><el-input /></div></template>");
    eq(List.of(), changed(w, "/n/pages/a.vue", "<template><p /></template>", "<template><el-table :data=\"[]\" /></template>"));
    // React: 감싼 컴포넌트와 props 로 받는 컴포넌트
    String use = "import Modal from './Modal';\nexport function A() { return <Modal open={true} title=\"a\">b</Modal>; }\n";
    // 어트리뷰트의 값 안에 쓴 것도 본다.
    String at = "import Modal from './Modal';\nimport { Form } from './Form';\nexport function A() { return <Form footer={<Modal open={true} />} render={({ field }) => <Modal {...field} title=\"a\" />} columns={[{ key: 'a', render: (v) => <Modal title={v} /> }]} />; }\n";
    w = new Work().file("/r/Modal.jsx", "export default function Modal({ open, title }) { return <p>{open}{title}</p>; }\n");
    eq(List.of("자식 컴포넌트가 받지 않는 props: visible (Modal.jsx), label (Modal.jsx), text (Modal.jsx)"), changed(w, "/r/A.jsx", at, at.replace("open=", "visible=").replace("title=\"a\"", "label=\"a\"").replace("title={v}", "text={v}")));
    eq(List.of(), changed(w, "/r/A.jsx", at, at.replace("open=", "title=\"b\" open=")));
    for (String modal : List.of("export default function Modal(props) { const { open, title, onClose = () => {} } = props; return <p>{title}{props.children}</p>; }", "const Modal = props => <p title={`${props.title}`}>{props.open}{props.onClose}</p>;\nexport default Modal;",
                                "const Modal = React.memo(({ open, title, onClose }) => <p>{title}</p>);\nexport default Modal;", "export default forwardRef<HTMLDivElement, Props>(function Modal({ open, title, onClose }, ref) { return <p ref={ref}>{title}</p>; });",
                                "function Modal({ open, title, onClose }) { return <p>{title}</p>; }\nModal.propTypes = { open: PropTypes.bool, size: PropTypes.string };\nexport default React.memo(Modal);")) {
      w = new Work().file("/r/Modal.jsx", modal + "\n");
      eq(List.of("자식 컴포넌트가 받지 않는 props: visible (Modal.jsx)"), changed(w, "/r/A.jsx", use, use.replace("open=", "visible=")));
      eq(List.of(), changed(w, "/r/A.jsx", use, use.replace("open=", (modal.contains("size") ? "size=\"s\" " : "") + "key=\"k\" onClose={close} open=")));
    }
    for (String modal : List.of("export default function Modal(props) { return <Base {...props} title={props.title} />; }", "export default function Modal(props) { const { title, ...rest } = props; return <p {...rest}>{title}</p>; }", "export default function Modal(props) { const s = useModal(props); return <p>{props.title}</p>; }",
                                "const Modal = memo(({ title, ...rest }) => <p {...rest}>{title}</p>);\nexport default Modal;", "export default connect(map)(Modal);\nfunction Modal({ title }) { return <p>{title}</p>; }", "export default class Modal extends Component { render() { return <p>{this.props.title}</p>; } }"))
      eq(List.of(), changed(new Work().file("/r/Modal.jsx", modal + "\n"), "/r/A.jsx", use, use.replace("open=", "visible=")));
    // 다른 파일의 타입에 적고 쓰지 않는 props
    for (String type : List.of("import { ModalProps } from './types';\n", "import { ModalProps as Base } from './types';\ntype ModalProps = Base & { b: string };\n", "import { ModalProps as Base } from './types';\ninterface ModalProps extends Base { b: string }\n")) {
      w = new Work().file("/r/types.ts", "export interface ModalProps { open: boolean; title: string; size?: string }\n").file("/r/Modal.tsx", type + "export default function Modal(props: ModalProps) { return <p>{props.open}{props.title}</p>; }\n");
      eq(List.of(), changed(w, "/r/A.tsx", use, use.replace("open=", "size=\"s\" open=")));
      eq(List.of("자식 컴포넌트가 받지 않는 props: visible (Modal.tsx)"), changed(w, "/r/A.tsx", use, use.replace("open=", "visible=")));
    }
    w = new Work().file("/r/Modal.tsx", "import { ModalProps } from 'antd';\nexport default function Modal({ open, title }: ModalProps) { return <p>{open}{title}</p>; }\n");
    eq(List.of(), changed(w, "/r/A.tsx", use, use.replace("open=", "size=\"s\" open=")));
  }

  /** 새 키와 class 를 w 에 있는 것으로 치는가. */
  private static void names() {
    String page = "/w/app/src/views/A.vue";
    String has = "<template><p class=\"wrap\">{{ $t('order.title') }}</p></template>\n<script setup>\n</script>\n";
    record One(String file, String text, String code, String wrong) {}
    String ko = "{ \"order\": { \"title\": \"a\", \"save\": \"b\", \"status_A\": \"1\" }, \"stock\": { \"memo\": \"{n}개\", \"popup\": { \"close\": \"x\" } } }";
    for (One o : List.of(new One("ko.json", ko, "$t('order.status_' + s)", ""), new One("ko.json", ko, "$t('order.remove', '삭제')", ""), new One("ko.json", ko, "t('order.remove', { count: 1, defaultValue: '삭제' })", ""), new One("ko.json", ko, "f.formatMessage({ id: 'order.remove', defaultMessage: '삭제' })", ""),
                         new One("ko.json", ko, "t('order.save', { count: 1 })", ""), new One("ko.json", ko, "t('order.remove', { count: 1 })", "order.remove"), new One("ko.json", ko, "$t('common.stock.popup.close')", ""),
                         // 다른 묶음에 있는 이름 · 더 안쪽 이름 · 있는 키의 앞부분
                         new One("ko.json", ko, "$t('order.memo')", "order.memo"), new One("ko.json", ko, "$t('order.close')", "order.close"), new One("ko.json", "{ \"order.title\": \"a\" }", "$t('order.tit')", "order.tit"), new One("ko.json", "{ \"page\": { \"order\": { \"title\": 1 } } }", "$t('screen.order.title')", "screen.order.title"),
                         new One("ko.yml", "order:\n  title: a\n  popup: &p\n    save: b\nstock:\n  memo: c\n  popup: *p\n", "$t('order.popup.save') + $t('stock.popup.save')", ""), new One("ko.yml", "order:\n  title: a\nstock:\n  memo: c\n", "$t('order.memo')", "order.memo"),
                         new One("ko.js", "import order from './orderKo'\nexport default { page: { order, ok: 1 }, order: { title: 'a' } }", "$t('page.order.save')", ""), new One("ko.js", "export default { order: { title: 'a', ...common, close: wrap({ ok: 'b' }) } }", "$t('order.save') + $t('order.close.ok')", ""),
                         new One("ko.js", "const order = { title: 'a', memo: 'b' }\nexport default { page: { order } }", "$t('page.order.memo')", ""), new One("ko.js", "export default { order: { title: 'a' }, stock: { memo: 'b' } }", "$t('order.memo')", "order.memo"))) {
      Work w = project().file("/w/app/src/locales/orderKo.js", "export default { save: 'b' }\n");
      w.extras.remove("/w/app/src/locales/ko.json");
      if (o.file.endsWith(".js")) w.file("/w/app/src/locales/" + o.file, o.text);
      else w.extras.put("/w/app/src/locales/" + o.file, o.text);
      eq(o.wrong.isEmpty() ? List.of() : List.of("소스에 없는 다국어 키(지어내지 말고 있는 키나 빈 문자열로): " + o.wrong), changed(w, page, has, has.replace(" }}", " }}{{ " + o.code + " }}")));
    }
    for (One o : List.of(new One("b.scss", ".btn { @each $k, $v in $c { &-#{$k} { x: 1 } } }", "btn-danger", ""), new One("b.less", ".btn { &-@{i} { x: 1 } }", "btn-danger", ""), new One("b.scss", "$ns: 'app';\n.#{$ns}-card { x: 1 }", "app-card", ""), new One("b.less", ".@{ns} { &-item { x: 1 } }", "app-item", ""),
                         new One("b.scss", ".card { @at-root #{&}-title { x: 1 } }", "card-title", ""), new One("b.scss", "@include b(order) { @include e(title) { x: 1 } }", "order__title", ""), new One("b.scss", "@include b(order) { @include e(title) { x: 1 } }", "order__head", "order__head"),
                         new One("b.scss", "$ns: 'app';\n.#{$ns}-card { x: 1 }", "app-head", "app-head"), new One("b.scss", ".btn { &-#{$k} { x: 1 } }", "card-danger", "card-danger"))) {
      Work w = project();
      w.extras.put("/w/pub/css/a.css", ".wrap { x: 1 }");
      w.extras.put("/w/app/src/" + o.file, o.text);
      eq(o.wrong.isEmpty() ? List.of() : List.of("CSS 와 다른 화면 어디에도 없는 class: " + o.wrong), changed(w, page, has, has.replace("</p>", "</p><b class=\"" + o.code + "\">x</b>")));
    }
    eq(List.of(), changed(project().file("/w/app/src/main.ts", "import 'uno.css'\n"), page, has, has.replace("</p>", "</p><b class=\"flex gap-2\">x</b>")));
  }

  /** 큰 화면 · 큰 스타일 · 긴 낱말에도 금방 끝난다. */
  private static void large() {
    long at = System.nanoTime();
    StringBuilder rows = new StringBuilder();
    for (int k = 0; k < 1000; k++) rows.append("<el-form-item label=\"a\"><el-input v-model=\"f.a").append(k).append("\" /></el-form-item>\n");
    StringBuilder made = new StringBuilder();
    for (int k = 0; k < 400; k++) made.append("m").append(k).append("() { this.f.a").append(k).append(" = 1; return this.f },\n");
    String big = "<template><div>\n" + rows + "</div></template>\n<script>\nexport default { data() { return { f: {} } }, methods: {\n" + made + "} }\n</script>\n";
    Work w = new Work().file("/w/src/B.vue", "<template><div><img src=\"data:image/png;base64," + "iVBORw0KGgoAAAANSUhEUgAA".repeat(3000) + "\"><el-input /></div></template>");
    eq(List.of(), changed(w, "/w/src/A.vue", big, big.replaceFirst("label=\"a\"", "label=\"b\"")));
    StringBuilder scss = new StringBuilder();
    for (int k = 0; k < 5000; k++) scss.append(".block").append(k).append(" { &-title { x: 1 } }\n");
    w.extras.put("/w/a.scss", scss.toString());
    String has = "<template><p /></template>\n";
    eq(List.of("CSS 와 다른 화면 어디에도 없는 class: order0-title, order1-title"), changed(w, "/w/src/C.vue", has, has.replace("<p />", "<p class=\"order0-title order1-title\" />")));
    eq(true, System.nanoTime() - at < 10_000_000_000L);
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
    eq(List.of("그 파일에서 export 하지 않은 이름: api.save (./api)"), lines(w, list, text.replace("api.list()", "api.save()")));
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

  /** 맨 바깥이 다른 컴포넌트이거나 HTML 요소인 자식. */
  private static void roots() {
    String page = "/w/app/src/views/A.vue";
    String has = "<template><div><Kid /></div></template>\n<script setup>\nimport Kid from './Kid.vue'\nconst f = 1\n</script>\n";
    String kid = "<template>\n  %s\n</template>\n<script>\nimport BasePopup from './BasePopup.vue'\nexport default { components: { BasePopup }, props: { member: Object }, emits: ['saved'] }\n</script>\n<i18n>\n{}\n</i18n>\n";
    String popup = "<template><div>{{ title }}<slot /></div></template>\n<script>\nexport default { props: { visible: Boolean, title: String }, emits: ['close'] }\n</script>\n";
    String all = "<Kid :member=\"f\" visible title=\"a\" @saved=\"f\" @close=\"f\" @click=\"f\" />";
    record One(String root, List<String> wrong) {}
    List<String> both = List.of("자식 컴포넌트가 받지 않는 props: data (Kid.vue)", "자식 컴포넌트가 emit 하지 않는 이벤트: @save (Kid.vue)");
    for (One o : List.of(new One("<base-popup :visible=\"true\" title=\"a\"><p /></base-popup>", both), new One("<BasePopup v-if=\"member\" /><a v-else>b</a>", both), new One("<div v-if=\"member\" /><el-dialog v-else />", List.of()), new One("<template v-if=\"member\"><div /></template><template v-else><el-dialog /></template>", List.of()), new One("<BasePopup /><el-dialog />", both), new One("<el-dialog />", List.of()), new One("<BasePopup v-bind=\"$attrs\" />", List.of()), new One("<transition><p /></transition>", List.of()))) {
      Work w = project().file("/w/app/src/views/BasePopup.vue", popup).file("/w/app/src/views/Kid.vue", kid.formatted(o.root));
      if (o.wrong == both) eq(List.of(), changed(w, page, has, has.replace("<Kid />", all)));
      eq(o.wrong, changed(w, page, has, has.replace("<Kid />", "<Kid :data=\"f\" @save=\"f\" />")));
    }
    // 고친 자식의 props 를 부모가 아직 옛 이름으로 넘긴다.
    Work w = project().file("/w/app/src/views/BasePopup.vue", popup).file("/w/app/src/views/Kid.vue", kid.formatted("<base-popup />")).file(page, has.replace("<Kid />", "<Kid :member=\"f\" />"));
    eq(Map.of(page, List.of("자식 컴포넌트가 받지 않는 props: member (Kid.vue)")), FrontLinks.problems(w, Map.of("/w/app/src/views/Kid.vue", kid.formatted("<base-popup />").replace("member: Object", "user: Object")), ""));
    // Vue 2 는 이벤트를 안쪽 컴포넌트로 넘기지 않는다.
    w = new Work().file("/v/main.js", "import Vue from 'vue'\nnew Vue({ el: '#app' })\n").file("/v/Kid.vue", kid.formatted("<el-dialog />"));
    eq(List.of("자식 컴포넌트가 emit 하지 않는 이벤트: @save (Kid.vue)"), changed(w, "/v/A.vue", has, has.replace("<Kid />", "<Kid :data=\"f\" @save=\"f\" @saved=\"f\" />")));
    // 맨 바깥 요소가 받는 속성
    for (One o : List.of(new One("<button form=\"a\" formnovalidate download=\"b\">c</button>", List.of("download")), new One("<svg fill=\"a\" stroke-width=\"1\" />", List.of()), new One("<img loading=\"lazy\" rows=\"1\">", List.of("rows")), new One("<a download loading=\"b\">c</a>", List.of("loading")), new One("<table border=\"1\" cellspacing=\"0\" data=\"a\" />", List.of("data")), new One("<form action=\"/x\" method=\"post\" novalidate size=\"1\" />", List.of("size")))) {
      w = project().file("/w/app/src/views/Kid.vue", kid.formatted(o.root));
      List<String> wrong = o.wrong.stream().map(n -> "자식 컴포넌트가 받지 않는 props: " + n + " (Kid.vue)").toList();
      eq(wrong, changed(w, page, has, has.replace("<Kid />", o.root.replaceFirst("^<\\w+", "<Kid").replaceFirst("\\s*/?>.*", " />"))));
    }
    // ctx 나 ctx.emit 을 받은 함수가 알리는 것
    for (String setup : List.of("setup(props, ctx) { return useSave(props, ctx) }", "setup(props, context) { return useSave(props, context.emit) }", "setup(props, { emit: fire }) { return { save: () => fire('saved') } }")) {
      w = project().file("/w/app/src/views/Kid.vue", "<template><div /></template>\n<script>\nexport default { props: { id: String }, " + setup + " }\n</script>\n");
      eq(List.of(), changed(w, page, has, has.replace("<Kid />", "<Kid id=\"1\" @saved=\"f\" />")));
    }
    w = project().file("/w/app/src/views/Kid.vue", "<template><div /></template>\n<script>\nexport default { setup(props, ctx) { ctx.emit('saved', ctx.slots) } }\n</script>\n");
    eq(List.of("자식 컴포넌트가 emit 하지 않는 이벤트: @save (Kid.vue)"), changed(w, page, has, has.replace("<Kid />", "<Kid @save=\"f\" />")));
    // 부모가 먼저 쓰고 있던 새 자식
    w = project().file(page, has.replace("<Kid />", "<Kid :open=\"f\" :rows=\"f\" />"));
    String made = "<template><div /></template>\n<script setup>\ndefineProps({ open: Boolean })\n</script>\n";
    eq(Map.of(page, List.of("자식 컴포넌트가 받지 않는 props: rows (Kid.vue)")), FrontLinks.problems(w, Map.of("/w/app/src/views/Kid.vue", made), ""));
    eq(Map.of(), FrontLinks.problems(w, Map.of("/w/app/src/views/Kid.vue", made.replace("open:", "rows: Array, open:")), ""));
  }

  /** 플러그인이 등록하는 라이브러리 컴포넌트의 첫 사용. */
  private static void libraries() {
    String page = "/w/src/views/A.vue";
    String bare = "<template><div><p /></div></template>\n<script setup>\n</script>\n";
    String main = "import Vue from 'vue'\nimport Editor from 'vue-quill-editor'\nimport Slider from 'vue-awesome-swiper'\nimport Calendar from 'v-calendar'\nimport order from './order'\nVue.use(Editor)\nVue.use(Slider)\nVue.use(Calendar)\nVue.use(order)\n";
    Work w = new Work().file("/w/src/main.js", main).file("/w/src/order.js", "export default {}\n");
    eq(List.of("import 하지 않았거나 없는 컴포넌트: <OrderPopup>, <cm-grid>"), changed(w, page, bare, bare.replace("<p />", "<quill-editor /><swiper-slide /><vc-date-picker /><i18n-t /><OrderPopup /><cm-grid />")));
    // 머리가 없는 라이브러리. 이번 답에서 처음 쓴 태그는 근거가 아니다.
    String use = "<template><DataTable><Column /></DataTable></template>\n";
    eq(List.of(), changed(new Work().file("/w/src/B.vue", use), page, bare, bare.replace("<p />", "<InputText />")));
    eq(List.of("import 하지 않았거나 없는 컴포넌트: <InputText>, <DataTable>, <Column>"), changed(new Work(), page, bare, bare.replace("<p />", "<InputText /><DataTable /><Column />")));
    w = new Work().file("/w/src/B.vue", use).file("/w/src/main.js", "app.component('DataTable', D)\napp.component('Column', C)\n");
    eq(List.of("import 하지 않았거나 없는 컴포넌트: <InputText>"), changed(w, page, bare, bare.replace("<p />", "<InputText />")));
    w = new Work().file("/w/src/components/OrderPopup.vue", bare).file("/w/components.d.ts", "declare module 'vue' {\n  export interface GlobalComponents {\n    OrderPopup: typeof import('./src/components/OrderPopup.vue')['default']\n  }\n}\n");
    eq(List.of(), changed(w, page, bare, bare.replace("<p />", "<OrderPopup />")));
  }

  /** 서버를 부르는 함수를 한 번 더 감싼 프로젝트에서 빠진 await. */
  private static void wrappers() {
    String page = "/r/A.jsx";
    String use = "import { fetchOrders } from './orderApi';\nexport default function A() {\n  const load = async () => {\n    const res = await fetchOrders(1);\n    setOrders(res.list);\n  };\n  return <p />;\n}\n";
    record One(String http, String api, boolean late) {}
    for (One o : List.of(new One("const client = axios.create({ baseURL: '/api' });\nexport default client;", "import client from './http';\nexport const fetchOrders = (p) => client.get('/orders', { params: p });", true),
                         new One("export async function get(url) { return (await axios(url)).data; }", "import { get } from './http';\nexport const fetchOrders = (p) => get('/orders');", true),
                         new One("export function get(url) { return new Promise((ok) => { axios.get(url).then((r) => ok(r.data)); }); }", "import { get } from './http';\nexport function fetchOrders(p) { return get('/orders'); }", true),
                         new One("const client = axios.create();\nexport const authApi = { list: (url) => client.get(url) };", "import { authApi } from './http';\nexport const fetchOrders = () => authApi.list('/a');", true),
                         new One("export function get(key) { return cache[key]; }", "import { get } from './http';\nexport const fetchOrders = (p) => get('/orders');", false), new One("export const client = axios.create();", "import { client } from './http';\nexport const fetchOrders = (p) => client.getUri(p);", false), new One("export const client = new Map();", "import { client } from './http';\nexport const fetchOrders = (p) => client.get(p);", false),
                         new One("export async function get(url) {}", "import { get } from './http';\nexport const fetchOrders = (get) => get('/orders');", false), new One("export const get = (k) => get(k);", "import { get } from './http';\nexport const fetchOrders = (k) => get(k);", false))) {
      Work w = new Work().file("/r/http.js", o.http + "\n").file("/r/orderApi.js", o.api + "\n");
      eq(o.late ? List.of("await 없이 결과를 쓴 호출: fetchOrders()") : List.of(), changed(w, page, use, use.replace("await fetch", "fetch")));
      eq(List.of(), changed(w, page, use, use.replace("fetchOrders(1)", "fetchOrders(2)")));
    }
  }

  /** TSX 자식의 본문에 나오기만 하는 이름은 받는 props 가 아니다. */
  private static void typed() {
    String use = "import Card from './Card';\nexport function A() { return <Card id=\"a\" />; }\n";
    String card = "import type { ChangeEvent } from 'react';\n%s\nexport default function Card({ id }: Props) { return <div className=\"card\" onClick={() => go(id)}><input type=\"text\" />{size}</div>; }\n";
    for (String name : List.of("className", "onClick", "type", "size")) for (String type : List.of("interface Props { id: string; size?: string; onClick(id: string): void; type: 'a'; className?: string }", "type Props = Pick<Base, 'id' | 'size' | 'onClick' | 'type' | 'className'>;\ninterface Base { a: string }", "interface Props extends React.HTMLAttributes<HTMLDivElement> { id: string }", "")) {
      Work w = new Work().file("/r/Card.tsx", card.formatted(type));
      eq(List.of(), changed(w, "/r/A.tsx", use, use.replace("id=", name + "=\"b\" id=")));
      eq(List.of("자식 컴포넌트가 받지 않는 props: " + name + " (Card.tsx)"), changed(w.file("/r/Card.tsx", card.formatted("interface Props { id: string }")), "/r/A.tsx", use, use.replace("id=", name + "=\"b\" id=")));
    }
  }

  /** 읽지 않는 스크립트(.min.js · 인터넷)가 만드는 함수. */
  private static void scripts() {
    String page = "/j/WEB-INF/order.jsp";
    String text = "<%@ include file=\"/WEB-INF/head.jsp\" %>\n<script>\nfunction search() {}\n</script>\n";
    String to = text.replace("{}", "{ swal('조회'); fnSaveAll(); }");
    Map<String, String> min = new LinkedHashMap<>();
    Work w = new Work() {
      @Override public String script(String name) { return min.get(name); }
    };
    w.file("/j/WEB-INF/head.jsp", "<script src=\"${ctx}/js/jquery-3.6.0.min.js\"></script>\n<script src=\"${ctx}/js/sweetalert.min.js?v=1\"></script>\n<script src=\"/js/common.js\"></script>\n").file("/j/js/common.js", "function fnPaging() {}\n");
    // 글을 읽을 수 없으면 어떤 함수가 있는지 모른다.
    eq(List.of(), changed(w, page, text, to));
    min.put("sweetalert.min.js", "!function(t){t.swal=function(){}}(window)");
    eq(List.of("프로젝트에 없는 함수: fnSaveAll"), changed(w, page, text, to));
    // 그 화면에 붙인 .js
    w.file("/j/WEB-INF/list.jsp", text.replace("<script>", "<script src=\"${ctx}/js/list.js\"></script>\n<script>"));
    eq(List.of("프로젝트에 없는 함수: fnSaveAll"), changed(w, "/j/js/list.js", "function a() {}\n", "function a() { swal(1); fnSaveAll(); }\n"));
    String map = text.replace("head.jsp\" %>", "none.jsp\" %>\n<script src=\"//maps.example.com/api/js?key=1\"></script>");
    eq(List.of(), changed(w, "/j/WEB-INF/map.jsp", map, map.replace("{}", "{ initMap(1); }")));
    // Tiles 의 배치 화면
    w.file("/j/WEB-INF/layout.jsp", "<script src=\"/js/moment.min.js\"></script><tiles:insertAttribute name=\"body\"/>\n");
    min.put("moment.min.js", "e.numeral=t()");
    String body = "<script>\nfunction a() {}\n</script>\n";
    eq(List.of("프로젝트에 없는 함수: fnSaveAll"), changed(w, "/j/WEB-INF/body.jsp", body, body.replace("{}", "{ numeral(1); fnSaveAll(); }")));
  }

  /** 한 파일만 본 검사의 결과에서 프로젝트가 주는 이름을 뺀다. */
  private static void supplied() {
    String page = "/w/src/A.vue";
    String none = "선언하지 않고 쓰는 이름: ";
    String no = "import 가 없는 이름: ";
    String unknown = "script 에 없는데 화면에서 쓰는 이름: ";
    String data = "data · methods 에 없는데 this 로 쓰는 이름: ";
    record One(String path, String text, String line, String left) {}
    for (One o : List.of(new One("/w/auto-imports.d.ts", "export {}\ndeclare global {\n  const ElMessage: typeof import('element-plus/es')['ElMessage']\n}\n", none + "ElMessage, saveOrder", none + "saveOrder"),
                         new One("/w/src/B.vue", "<script setup>\nconst go = () => showToast('a')\n</script>\n", none + "showToast", null), new One("/w/src/B.vue", "<script setup>\nimport { showToast } from 'vant'\nshowToast('a')\n</script>\n", none + "showToast", none + "showToast"),
                         new One("/w/src/util.js", "export function showToast(a) { return a }\n", none + "showToast", none + "showToast"),
                         new One("/w/src/B.vue", "<script setup>\nconst go = () => Swal.fire('a')\n</script>\n", none + "Swal, axios", none + "axios"), new One("/w/src/B.vue", "<script setup>\nimport Swal from 'sweetalert2'\nSwal.fire('a')\n</script>\n", none + "Swal", none + "Swal"),
                         new One("/w/src/main.js", "import axios from 'axios'\nwindow.axios = axios\nif (window.Swal == null) a()\n", none + "Swal, axios", none + "Swal"), new One("/w/vue.config.js", "module.exports = { plugins: [new webpack.ProvidePlugin({ $: 'jquery', _: 'lodash' })] }\n", none + "_, axios", none + "axios"), new One("/w/web/a.jsp", "<script>\nsaveOrder(1);\n</script>\n", none + "saveOrder", none + "saveOrder"),
                         new One("/w/src/B.vue", "<script setup>\nwatch(a, b)\n</script>\n", no + "watch, onMounted", no + "onMounted"),
                         new One("/w/vite.config.ts", "import AutoImport from 'unplugin-auto-import/vite'\n", none + "useRouter, ElMessageBox, saveOrder", none + "saveOrder"), new One("/w/nuxt.config.ts", "export default {}\n", none + "ref, navigateTo", null),
                         new One("/w/src/main.js", "Vue.mixin({ methods: { comma(v) { return v }, isAuth: (c) => c } })\nVue.prototype.moment = moment\n", unknown + "comma, isAuth, total", unknown + "total"),
                         new One("/w/src/main.js", "Vue.prototype.moment = moment\n", data + "moment, search", data + "search"), new One("/w/src/main.js", "const g = app.config.globalProperties\ng.fmt = fmt\nif (g.total === 1) a()\n", unknown + "fmt, total", unknown + "total"),
                         new One("/w/src/main.js", "Object.assign(app.config.globalProperties, { fmt, isAdmin: 1 })\n", unknown + "fmt, isAdmin", null), new One("/w/src/main.js", "import common from './common'\nimport order from './order'\napp.mixin(common)\n", unknown + "openAlert, saveOrder", unknown + "saveOrder"),
                         new One("/w/src/B.vue", "<template><p>{{ comma(1) }}</p></template>\n<script>\nexport default { data() { return { total: 1 } }, created() { this.moment() } }\n</script>\n", unknown + "comma, total", unknown + "total"),
                         new One("/w/src/B.vue", "<template><p>{{ total }}</p></template>\n<script>\nexport default { data() { return { total: 1 } }, created() { this.moment() } }\n</script>\n", data + "moment, total", data + "total"),
                         new One("/w/src/B.vue", "<template><p /></template>\n", "두 번 선언한 이름: comma", "두 번 선언한 이름: comma"))) {
      Work w = new Work().file("/w/src/common.js", "export default { methods: { openAlert() {} } }\n").file("/w/src/order.js", "export const saveOrder = 1\n").file(page, "<template />\n").file(o.path, o.text);
      eq(o.left == null ? List.of() : List.of(o.left), FrontLinks.unsupplied(w, page, List.of(o.line)));
    }
    eq(List.of(), FrontLinks.unsupplied(new Work(), page, List.of()));
    eq(List.of(1, 3, 1, 2, 1, 1), java.util.stream.Stream.of(none + "a", none + "a, b, c", "괄호 짝이 맞지 않는다: function f(a, b) {", "자식 컴포넌트가 받지 않는 props: rows (A.vue), total (B.vue)", "key 가 없는 반복: <li v-for=\"(a, b) in c\">", "a").map(FrontLinks::count).toList());
  }

  /** import 를 지운 것: 프로젝트가 저절로 넣는 이름 · 컴포넌트면 맞다. */
  private static void dropped() {
    String page = "/w/src/A.vue";
    String lost = "쓰는데 빠진 import: ";
    String none = "선언하지 않고 쓰는 이름: ";
    eq(List.of(), FrontLinks.unsupplied(new Work(), "/w/nuxt.config.ts", List.of(none + "defineNuxtConfig")));
    String has = "<template><OrderGrid /></template>\n<script setup>\nimport { ref } from 'vue'\nimport OrderGrid from './OrderGrid.vue'\n</script>\n";
    String auto = "import AutoImport from 'unplugin-auto-import/vite'\nexport default { plugins: [AutoImport({ ";
    record One(String path, String text, String line, String left) {}
    for (One o : List.of(new One("/w/vite.config.js", auto + "imports: ['vue', 'vue-router'] })] }\n", lost + "ref, onMounted, onBeforeRouteLeave, dayjs", lost + "dayjs"), new One("/w/vite.config.js", auto + "resolvers: [ElementPlusResolver()] })] }\n", lost + "ref, ElMessage, useOrder", lost + "ref, useOrder"), new One("/w/vite.config.js", auto + "dirs: ['src/composables'] })] }\n", lost + "useOrder", null),
                         new One("/w/src/types/global.d.ts", "declare global {\n  interface OrderVO { id: string }\n}\n", lost + "OrderVO, StockVO", lost + "StockVO"), new One("/w/nuxt.config.ts", "export default {}\n", lost + "ref, OrderGrid", null), new One("/w2/nuxt.config.ts", "export default {}\n", lost + "ref, OrderGrid", lost + "ref, OrderGrid"), new One("/w/src/B.vue", "<template><p /></template>\n", lost + "ref, OrderGrid", lost + "ref, OrderGrid"),
                         new One("/w/src/B.vue", "<template><OrderGrid /></template>\n", lost + "OrderGrid", null), new One("/w/src/B.vue", "<template><Search /></template>\n<script setup>\nimport { Search } from '@element-plus/icons-vue'\n</script>\n", lost + "ElInput, Search", lost + "Search"), new One("/w/components.d.ts", "declare module 'vue' {\n  export interface GlobalComponents {\n    OrderGrid: typeof import('./src/OrderGrid.vue')['default']\n  }\n}\n", lost + "OrderGrid", null),
                         new One("/w/src/main.js", "import * as Icons from '@element-plus/icons-vue'\nimport Base from './Base.vue'\nfor (const [k, c] of Object.entries(Icons)) app.component(k, c)\napp.component('BaseBox', Base)\n", lost + "OrderGrid", lost + "OrderGrid"),
                         new One("/w/src/main.js", "import * as Icons from '@element-plus/icons-vue'\nimport all from './components'\nfor (const k in Icons) app.component(k, Icons[k])\nall.forEach(c => app.component(c.name, c))\n", lost + "OrderGrid", null))) {
      Work w = new Work().file(page, has).file("/w/src/OrderGrid.vue", GRID).file("/w/src/Base.vue", GRID).file("/w/src/composables/useOrder.js", "export function useOrder() { return 1 }\n").file("/w/src/C.vue", "<template><base-box /><el-table /></template>\n").file(o.path, o.text);
      eq(o.left == null ? List.of() : List.of(o.left), FrontLinks.unsupplied(w, page, List.of(o.line)));
      if (o.path.endsWith("main.js")) eq(o.left == null ? List.of() : List.of(o.left), FrontLinks.unsupplied(w, "", List.of(o.line)));
    }
    // el-* 태그를 전역 등록해도 스크립트에서 부르는 ElMessage 는 import 해야 한다.
    Work el = new Work().file("/w/src/main.js", "import * as Icons from '@element-plus/icons-vue'\nimport all from './components'\nall.forEach(c => app.component(c.name, c))\n").file("/w/src/C.vue", "<template><el-table /><el-input /></template>\n").file(page, has);
    eq(List.of(lost + "ElMessage, MessageBox"), FrontLinks.unsupplied(el, page, List.of(lost + "ElMessage, ElInput, MessageBox")));
    // 빠진 이름이 여럿이어도 프로젝트의 파일은 한 번만 읽어 센다.
    int[] read = {0};
    Work many = new Work() {
      @Override public String text(String path) {
        if (path.endsWith("/C.vue")) read[0]++;
        return super.text(path);
      }
    };
    many.file(page, has).file("/w/src/C.vue", "<template><base-box /></template>\n");
    eq(List.of(lost + "OrderGrid, OrderBox, OrderPopup"), FrontLinks.unsupplied(many, page, List.of(lost + "OrderGrid, OrderBox, OrderPopup")));
    eq(1, read[0]);
  }

  /** 라이브러리의 컴포넌트를 돌며 모두 등록한 것, Nuxt 가 주는 것. */
  private static void given() {
    String page = "/w/app/src/views/A.vue";
    String bare = "<template><p /></template>\n<script setup>\n</script>\n";
    String icon = bare.replace("<p />", "<el-button><Search /></el-button>");
    String none = "import 하지 않았거나 없는 컴포넌트: ";
    for (String loop : List.of("for (const [key, icon] of Object.entries(Icons)) app.component(key, icon)", "for (const key in Icons) {\n  app.component(Icons[key].name, Icons[key])\n}", "Object.keys(Icons).forEach((k) => app.component(k, Icons[k]))")) {
      eq(List.of(), changed(project().file("/w/app/src/icons.js", "import * as Icons from '@element-plus/icons-vue'\n" + loop + "\n"), page, bare, icon));
      // 폴더의 컴포넌트를 등록한 것은 라이브러리의 것이 아니다.
      eq(List.of(none + "<Search>"), changed(project().file("/w/app/src/icons.js", "import * as Icons from './views'\n" + loop + "\n"), page, bare, icon));
      // 아이콘과 이름이 같은 화면이 있어도 아이콘일 수 있다.
      eq(List.of(), changed(project().file("/w/app/src/views/user/Search.vue", GRID).file("/w/app/src/icons.js", "import * as Icons from '@element-plus/icons-vue'\n" + loop + "\n"), page, bare, icon));
    }
    String config = "import Components from 'unplugin-vue-components/vite'\n";
    for (String tag : List.of("OrderGrid", "OrderHead")) eq(tag.equals("OrderGrid") ? List.of(none + "<OrderGrid>") : List.of(), changed(project().file("/w/app/vite.config.js", config).file("/w/app/src/components/OrderHead.vue", GRID), page, bare, bare.replace("<p />", "<" + tag + " />")));
    Work w = new Work().file("/n/components/order/OrderTable.vue", GRID).file("/n/pages/b.vue", bare);
    String tags = bare.replace("<p />", "<div><OrderTable /><LazyOrderTable /><UButton /></div>");
    eq(List.of(none + "<OrderTable>, <LazyOrderTable>, <UButton>"), changed(w, "/n/pages/a.vue", bare, tags));
    eq(List.of(), changed(w.file("/n/nuxt.config.ts", "export default {}\n"), "/n/pages/a.vue", bare, tags));
    eq(List.of("자식 컴포넌트가 받지 않는 props: list (OrderTable.vue)"), changed(w, "/n/pages/a.vue", bare, bare.replace("<p />", "<OrderTable :list=\"1\" />")));
    // 제네릭 메서드 get<T>( 는 getter 가 아니다.
    w = new Work().file("/r/api.ts", "export const api = {\n  get<T>(url: string): Promise<T> { return call(url) },\n  async post<T>(url: string): Promise<T> { return call(url) },\n  get base() { return '/' },\n}\n");
    eq(List.of("그 파일에서 export 하지 않은 이름: api.put (./api)"), changed(w, "/r/a.ts", "import { api } from './api'\n", "import { api } from './api'\napi.get('/a')\napi.post('/a')\napi.put('/a')\n"));
    // Emotion 의 css
    String use = "import Pic from './Pic'\nexport const A = () => <Pic src=\"a\" />\n";
    for (String[] kid : new String[][]{{"src, className", "[]"}, {"src", "[자식 컴포넌트가 받지 않는 props: css (Pic.tsx)]"}})
      eq(kid[1], changed(new Work().file("/r/Pic.tsx", "interface Props { src: string }\nconst Pic = ({ " + kid[0] + " }: Props) => <img src={src} />\nexport default Pic\n"), "/r/A.tsx", use, use.replace("src=", "css={css`margin: 0`} src=")).toString());
  }

  /** 맨 바깥이 Teleport 인 팝업과 그것을 감싼 팝업. */
  private static void teleports() {
    String page = "/w/app/src/views/A.vue";
    String modal = "<template>\n  <Teleport to=\"body\">\n    <div v-if=\"modelValue\" class=\"modal\"><h3>{{ title }}</h3><slot /></div>\n  </Teleport>\n</template>\n<script setup>\ndefineProps({ modelValue: Boolean, title: String })\ndefineEmits(['update:modelValue'])\n</script>\n";
    String popup = "<template>\n  <BaseModal v-model=\"open\" title=\"공지\">{{ notice }}</BaseModal>\n</template>\n<script setup>\nimport BaseModal from './BaseModal.vue'\nconst open = defineModel()\ndefineProps({ notice: Object })\ndefineEmits(['removed'])\n</script>\n";
    String has = "<template><div><BaseModal title=\"a\" /><NoticePopup :notice=\"1\" @removed=\"f\" /></div></template>\n<script setup>\nimport BaseModal from './BaseModal.vue'\nimport NoticePopup from './NoticePopup.vue'\nconst f = 1\n</script>\n";
    Work w = project().file("/w/app/src/views/BaseModal.vue", modal).file("/w/app/src/views/NoticePopup.vue", popup);
    eq(List.of("자식 컴포넌트가 받지 않는 props: tilte (BaseModal.vue), row (NoticePopup.vue)", "자식 컴포넌트가 emit 하지 않는 이벤트: @deleted (NoticePopup.vue)"), changed(w, page, has, has.replace("title", "tilte").replace(":notice", ":row").replace("@removed", "@deleted")));
    eq(List.of(), changed(w, page, has, has.replace("title=\"a\"", "title=\"b\" class=\"modal\" v-model=\"f\" @click=\"f\"").replace(":notice", "title=\"b\" @update:model-value=\"f\" :notice")));
    // 속성을 손으로 넘기는 것, 같은 이름의 라이브러리 컴포넌트
    for (String other : List.of(modal.replace("class=", "v-bind=\"$attrs\" class="), modal.replace("<script setup>\n", "<script setup>\nimport { Teleport } from '@ui/portal'\n"))) eq(List.of(), changed(project().file("/w/app/src/views/BaseModal.vue", other).file("/w/app/src/views/NoticePopup.vue", popup), page, has, has.replace("title", "tilte")));
  }

  /** 모듈이 많은 index 를 화면마다 다시 훑지 않는다. */
  private static void barrel() {
    Work w = new Work();
    StringBuilder index = new StringBuilder();
    for (int m = 0; m < 60; m++) {
      index.append("export * from './m").append(m).append("'\n");
      StringBuilder b = new StringBuilder();
      for (int k = 0; k < 25; k++) b.append("export function get").append(m).append("List").append(k).append("(params) {\n  return request({ url: '/api/list', method: 'get', params })\n}\n");
      w.file("/w/src/api/m" + m + ".js", b.toString());
    }
    w.file("/w/src/api/index.js", index.toString()).file("/w/src/Grid.vue", GRID);
    for (int u = 0; u < 30; u++) w.file("/w/src/P" + u + ".vue", "<template><Grid :rows=\"[]\" /></template>\n<script setup>\nimport Grid from './Grid.vue'\nimport { get" + u + "List1, get" + (59 - u) + "List2, get5List3, get59List24 } from './api'\n</script>\n");
    long at = System.nanoTime();
    eq(Map.of(), FrontLinks.problems(w, Map.of("/w/src/Grid.vue", GRID.replace(", title: String", "")), ""));
    eq(true, System.nanoTime() - at < 5_000_000_000L);
  }

  /** 고치지 않은 화면은 고치기 전에 읽은 것을 다시 쓴다. */
  private static void unread() {
    Work w = new Work().file("/j/js/common.js", "function fnA() { alert(1); }\n").file("/j/p7.jsp", "<script src=\"/js/common.js\"></script>\n<script>\nfunction go() { fnA(); }\n</script>\n");
    FrontFlow was = new FrontFlow(w, List.of());
    FrontFlow now = new FrontFlow(FrontLinks.over(w, Map.of("/j/js/common.js", "function fnB() {}\n")), List.of(), was);
    eq(true, now.doc("/j/p7.jsp") == was.doc("/j/p7.jsp"));
    eq(false, now.doc("/j/js/common.js") == was.doc("/j/js/common.js"));
    eq(List.of("프로젝트에 없는 함수: gfnFormat"), lines(w, "/j/js/common.js", "function fnA() { alert(gfnFormat(1)); }\n"));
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
    drafts();
    modules();
    kids();
    names();
    large();
    react();
    jsp();
    alias();
    publish();
    roots();
    libraries();
    wrappers();
    typed();
    scripts();
    supplied();
    dropped();
    given();
    teleports();
    unread();
    barrel();
    fields();
    System.out.println("FrontLinksCheck 통과");
  }
}
