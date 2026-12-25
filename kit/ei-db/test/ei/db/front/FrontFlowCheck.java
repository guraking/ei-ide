package ei.db.front;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** 화면 → API 따라가기 자체 점검(Vue · React · JSP 예제 프로젝트): java -cp out:test-out ei.db.front.FrontFlowCheck */
public class FrontFlowCheck {
  static void eq(Object a, Object b) { if (!Objects.equals(a, b)) throw new AssertionError("\n" + a + "\n!=\n" + b); }

  /** 글자 위치 표시. 예제 글에서 빼고 그 자리를 우클릭한 것으로 본다. */
  private static final String CARET = "¦";

  /** 메모리에 둔 화면 파일들. */
  static final class Project implements FrontFlow.Files {
    final Map<String, String> files = new LinkedHashMap<>();
    final Map<String, String> aliases = new LinkedHashMap<>();

    Project file(String path, String text) {
      files.put(path, text);
      return this;
    }
    @Override public String text(String path) { return files.get(path); }
    @Override public Collection<String> all() { return files.keySet(); }
    @Override public Collection<String> withWord(String word) {
      List<String> out = new ArrayList<>();
      for (Map.Entry<String, String> e : files.entrySet()) if (e.getValue().contains(word)) out.add(e.getKey());
      return out;
    }
    @Override public List<String> aliases(String from, String spec) {
      for (Map.Entry<String, String> e : aliases.entrySet()) if (spec.startsWith(e.getKey())) return List.of(e.getValue() + spec.substring(e.getKey().length()));
      return List.of();
    }
    @Override public void check() {}
  }

  /** 글에서 CARET 자리를 우클릭했을 때 나오는 「방식 주소」 들. */
  static List<String> calls(Project base, String path, String marked, String... names) {
    FrontFlow.Found f = found(base, path, marked, names);
    List<String> out = new ArrayList<>();
    for (FrontFlow.Call c : f.calls()) if (c.sure() || !c.http().isEmpty() || !c.urls().isEmpty()) out.add((c.http() + " " + String.join("|", shown(c.urls()))).trim());
    return out;
  }

  static List<String> shown(List<String> urls) {
    List<String> out = new ArrayList<>();
    for (String u : urls) out.add(UrlMatch.display(u));
    return out;
  }

  static FrontFlow.Found found(Project base, String path, String marked, String... names) {
    int at = marked.indexOf(CARET);
    Project p = new Project();
    p.files.putAll(base.files);
    p.aliases.putAll(base.aliases);
    p.file(path, marked.replace(CARET, ""));
    return new FrontFlow(p, List.of(names)).from(path, Math.max(0, at));
  }

  static void script(String code, String... expected) { eq(calls(new Project(), "a/src/x.js", code), List.of(expected)); }

  /** 화면이 쓰는 API 모두(「방식 주소」)와 못 따라간 이름. */
  static void reach(Project p, String page, List<String> urls, String... lost) {
    FrontFlow.Reach r = new FrontFlow(p, List.of()).reach(page);
    List<String> out = new ArrayList<>();
    for (FrontFlow.Call c : r.found().calls()) {
      String one = (c.http() + " " + String.join("|", shown(c.urls()))).trim();
      if (!out.contains(one)) out.add(one);
    }
    out.sort(null);
    eq(out, urls);
    List<String> names = new ArrayList<>();
    for (FrontFlow.Lost l : r.lost()) names.add(l.name());
    eq(names, List.of(lost));
  }

  /** 부르지 않고 넘기기만 한 API, 폴더째 모은 index, 자식 컴포넌트, import 없이 쓴 이름. */
  static void reaches() {
    Project p = new Project()
      .file("w/src/api/receipt.js", "import http from '@/utils/http'\nconst BASE = '/api/receipt'\nexport const fetchReceiptList = (c) => http.post(`${BASE}/list`, c)\nexport const saveReceipt = (c) => http.post(`${BASE}/save`, c)\n")
      .file("w/src/api/index.js", "export * as receiptApi from './receipt'\n")
      .file("w/src/api/url.js", "export const ORDER = { list: '/api/order/list' }\n");
    p.aliases.put("@/", "w/src/");
    reach(p.file("w/src/views/A.vue", "<template><button @click=\"save\"/></template>\n<script setup>\nimport { receiptApi } from '@/api'\nasync function search() { await receiptApi.fetchReceiptList(c) }\nfunction save() { receiptApi.saveReceipt(c) }\n</script>\n"),
          "w/src/views/A.vue", List.of("POST /api/receipt/list", "POST /api/receipt/save"));
    // 표에 함수를 넘기기만 한 화면과, 자식 컴포넌트가 부르는 것.
    reach(p.file("w/src/views/B.vue", "<template><Grid :api=\"fetchReceiptList\"/><Pop/></template>\n<script setup>\nimport { fetchReceiptList } from '@/api/receipt'\nimport Pop from './Pop.vue'\n</script>\n")
           .file("w/src/views/Pop.vue", "<template><div/></template>\n<script setup>\nimport { saveReceipt } from '@/api/receipt'\nconst ok = () => saveReceipt({})\n</script>\n"),
          "w/src/views/B.vue", List.of("POST /api/receipt/list", "POST /api/receipt/save"));
    // import 없이 쓴 함수.
    reach(p.file("w/src/views/C.vue", "<template><div/></template>\n<script setup>\nconst go = () => saveReceipt({})\n</script>\n"), "w/src/views/C.vue", List.of("POST /api/receipt/save"));
    // 소스가 없는 API 는 못 따라갔다고 알린다.
    reach(p.file("w/src/views/D.vue", "<template><div/></template>\n<script setup>\nimport { getStockApi } from '@/api/stock'\nconst go = () => getStockApi({})\n</script>\n"), "w/src/views/D.vue", List.of(), "getStockApi");
    // API 파일의 타입과 계산만 하는 함수는 못 따라간 API 가 아니다.
    p.file("w/src/api/qty.ts", "export interface Qty { n: number }\nexport function total(rows: Qty[]) { return rows.reduce((s, r) => s + r.n, 0) }\nexport const sendQty = (r: Qty) => bridge.go(r)\nexport function pushQty(r: Qty) { return request.go(r) }\n");
    reach(p.file("w/src/views/E.vue", "<template><b/></template>\n<script setup lang=\"ts\">\nimport { total, pushQty, type Qty } from '@/api/qty'\nconst n = ref<Qty[]>([])\nconst a = () => total(n.value)\nconst b = () => pushQty(n.value[0])\n</script>\n"), "w/src/views/E.vue", List.of(), "pushQty");
    eq(new FrontFlow(p, List.of()).reach("w/none.vue"), null);
  }

  /** 거꾸로: 이 파일을 쓰는 화면들과, 화면이 쓰는 같은 업무의 조각들. */
  static void users() {
    Project p = new Project()
      .file("w/src/api/order.js", "import http from '@/utils/http'\nexport const getOrders = (c) => http.post('/api/order/list', c)\nexport function saveOrder(c) { return http.post('/api/order/save', c) }\n")
      .file("w/src/api/index.js", "import order from './order'\nexport * as orderApi from './order'\nexport * from './order'\nexport default { order }\n")
      .file("w/src/api/stock.js", "export const getStocks = () => http.get('/api/stock')\n")
      .file("w/src/composables/useOrder.js", "export function useOrder() { return {} }\n")
      .file("w/src/views/order/A.vue", "<template><order-grid :rows=\"rows\"/></template>\n<script setup>\nimport { orderApi } from '@/api'\nimport OrderGrid from './parts/OrderGrid.vue'\norderApi.getOrders()\n</script>\n")
      .file("w/src/views/order/B.vue", "<template><OrderGrid/><BaseGrid/></template>\n<script setup>\nimport api from '@/api'\nconst { a } = useOrder()\napi.order.saveOrder()\n</script>\n")
      .file("w/src/views/order/C.vue", "<template><div/></template>\n<script>\nimport { saveOrder } from '@/api'\nexport default { methods: { save() { saveOrder() } } }\n</script>\n")
      .file("w/src/views/order/parts/OrderGrid.vue", "<template><OrderCell/></template>\n<script setup>\nimport { cols } from '../cols'\nimport { cut } from '@/utils/cut'\n</script>\n")
      .file("w/src/views/order/parts/OrderCell.vue", "<template><b/></template>\n")
      .file("w/src/views/order/cols.js", "export const cols = []\n")
      .file("w/src/components/BaseGrid.vue", "<template><b/></template>\n")
      .file("w/src/utils/cut.js", "export const cut = (s) => s\n")
      .file("w/src/views/stock/S.vue", "<template><BaseGrid/></template>\n<script setup>\nimport { getStocks } from '@/api/stock'\nimport { orderNote } from '@/api'\n</script>\n")
      .file("w/src/router/index.js", "export default [{ path: '/a', component: () => import('@/views/order/A.vue') }]\n");
    p.aliases.put("@/", "w/src/");
    FrontFlow f = new FrontFlow(p, List.of());
    eq(f.users("w/src/api/order.js", 5), List.of("w/src/views/order/A.vue", "w/src/views/order/B.vue", "w/src/views/order/C.vue"));
    eq(f.users("w/src/views/order/parts/OrderGrid.vue", 5), List.of("w/src/views/order/A.vue", "w/src/views/order/B.vue"));
    eq(f.users("w/src/composables/useOrder.js", 5), List.of("w/src/views/order/B.vue"));
    eq(f.users("w/src/views/order/cols.js", 5), List.of("w/src/views/order/parts/OrderGrid.vue"));
    eq(f.users("w/src/views/order/A.vue", 5), List.of());
    // 여러 곳이 쓰는 공통 파일이면 어느 것인지 모른다.
    eq(f.users("w/src/api/order.js", 2), List.of());
    eq(f.parts("w/src/views/order/A.vue"), List.of("w/src/views/order/parts/OrderGrid.vue", "w/src/views/order/parts/OrderCell.vue", "w/src/views/order/cols.js"));
    eq(f.parts("w/src/views/stock/S.vue"), List.of());
    eq(f.routes("w/src/views/order/A.vue"), List.of("w/src/router/index.js"));
    eq(f.routes("w/src/views/order/B.vue"), List.of());

    // API ← 스토어 ← composable ← 화면, 그 화면의 표, API 의 타입
    Project q = new Project()
      .file("w/src/types/plant.ts", "export interface Plant { cd: string }\n")
      .file("w/src/api/plant.ts", "import type { Plant } from '@/types/plant'\nexport function fetchPlants() { return http.post<Plant[]>('/api/plant/list') }\n")
      .file("w/src/stores/plant.ts", "import { fetchPlants } from '@/api/plant'\nexport const usePlantStore = defineStore('plant', { actions: { load() { return fetchPlants() } } })\n")
      .file("w/src/composables/usePlantSearch.js", "import { usePlantStore } from '@/stores/plant'\nexport function usePlantSearch() { return usePlantStore() }\n")
      .file("w/src/views/plant/PlantList.vue", "<template><plant-grid/></template>\n<script setup>\nimport PlantGrid from './PlantGrid.vue'\nimport { usePlantSearch } from '@/composables/usePlantSearch'\nusePlantSearch().load()\n</script>\n")
      .file("w/src/views/plant/PlantGrid.vue", "<template><b/></template>\n");
    q.aliases.put("@/", "w/src/");
    f = new FrontFlow(q, List.of());
    eq(f.screens("w/src/api/plant.ts", 5), List.of("w/src/stores/plant.ts", "w/src/composables/usePlantSearch.js", "w/src/views/plant/PlantList.vue", "w/src/views/plant/PlantGrid.vue"));
    eq(f.screens("w/src/views/plant/PlantGrid.vue", 5), List.of("w/src/views/plant/PlantList.vue"));
    eq(f.screens("w/src/views/plant/PlantList.vue", 5), List.of());
    eq(f.types("w/src/api/plant.ts", 5), List.of("w/src/types/plant.ts"));
    eq(f.types("w/src/stores/plant.ts", 5), List.of());
  }

  // ---------------------------------------------------------------- 낱개

  static void urlForms() {
    // 줄 앞 빈칸을 우클릭해도 그 줄의 버튼이다.
    eq(calls(new Project(), "a/a.html", "<div>\n¦    <button onclick=\"$.post('/a/save')\">저장</button>\n    <button onclick=\"$.post('/a/remove')\">삭제</button>\n</div>"), List.of("POST /a/save"));
    script("function save() { ¦axios.post('/order/save', body); }", "POST /order/save");
    script("const save = async () => { ¦await axios.get<Order[]>(`/order/${id}/items?x=1`); }", "GET /order/{id}/items?x=1");
    script("const BASE = '/api'; const save = () => { ¦http.put(BASE + '/order/' + id, body) }", "PUT /api/order/{id}");
    script("const URL = { save: BASE + '/order/save', del: '/order/del' };\nfunction f() { ¦http.delete(URL.del); http.post(URL.save) }",
        "DELETE /order/del", "POST {BASE}/order/save");
    script("const api = { one: '/order/{id}' }; function f() { ¦http.get(api.one.replace('{id}', id)) }", "GET /order/{id}");
    script("const api = { one: (id) => `/order/${id}` }; function f() { ¦http.get(api.one(3)) }", "GET /order/3");
    script("function f() { ¦fetch('/order/save', { method: 'POST', body }) }", "POST /order/save");
    script("function f() { ¦fetch('/order/list') }", "GET /order/list");
    script("function f() { ¦axios({ url: '/order/save', method: 'post', data }) }", "POST /order/save");
    script("function f() { const c = { url: '/order/save', method: 'post' }; ¦axios(c) }", "POST /order/save");
    script("function f() { ¦$.ajax({ type: 'POST', url: '/order/save.do', success: function (r) { load(); } }) }\nfunction load() { $.get('/order/list.do') }",
        "POST /order/save.do", "GET /order/list.do");
    script("function f() { ¦http.get(isNew ? '/order/new' : '/order/edit') }", "GET /order/new|/order/edit");
    script("function f() { let u = '/order/a'; if (x) u = '/order/b'; ¦http.get(u) }", "GET /order/a|/order/b");
    script("function f() { ¦http.get(['/order', id, 'items'].join('/')) }", "GET /order/{id}/items");
    script("const http = axios.create({ baseURL: '/api/order' }); function f() { ¦http.get('/list') }", "GET /api/order/list");
    script("const http = axios.create({ baseURL: import.meta.env.VITE_URL }); function f() { ¦http.get('/order/list') }", "GET {import.meta.env.VITE_URL}/order/list");
    script("function f() { const x = new XMLHttpRequest(); ¦x.open('POST', '/order/save') }", "POST /order/save");
    script("function f() { ¦location.href = '/order/excel?id=' + id }", "GET /order/excel?id={id}");
    // 서버 호출이 아닌 것
    script("function f() { ¦router.push('/order/list'); map.get(key); d.format('YYYY/MM/DD'); console.log('a/b') }");
    script("function f() { ¦const m = 'application/json'; send(m, 'text/html') }");
    // 이름 있는 안쪽 함수는 불릴 때만
    script("function f() { const later = () => http.get('/a/later'); ¦http.get('/a/now') }", "GET /a/now");
    script("function f() { const later = () => http.get('/a/later'); ¦later() }", "GET /a/later");
    // 되부르기
    script("function a() { ¦b() } function b() { a(); http.get('/x/y') }", "GET /x/y");
    // 공통 호출 함수: 파라미터로 받은 주소
    script("function call(url, p) { return axios.post(BASE + url, p) } function f() { ¦call('/order/save', 1) }", "POST {BASE}/order/save");
    script("function call({ url, data }) { return axios.post(url, data) } function f() { ¦call({ url: '/order/save', data: 1 }) }", "POST /order/save");
    script("function call(o) { return axios({ url: o.url, method: 'put' }) } function f() { ¦call({ url: '/order/save' }) }", "PUT /order/save");
    // 정의를 못 찾는 공통 함수
    script("function f() { ¦sendForm('/order/save', p) }", "/order/save");
    script("function f() { ¦apiPost('/order/save', p) }", "POST /order/save");
    // 주석 · 정규식 · 문자열 안의 괄호
    script("function f() { // }\n const r = /[}/'\"]/g; const s = '}'; /* } */ ¦http.get('/order/list') }", "GET /order/list");
    script("const o = { save() { ¦http.post('/o/save') }, list: function () { http.get('/o/list') } }", "POST /o/save");
    script("class Api { async save(): Promise<void> { ¦await this.http.post('/o/save') } }", "POST /o/save");
    // 설정한 함수 이름
    eq(calls(new Project(), "a/x.js", "function f() { ¦callSvc('orderList', p) }", "callSvc"), List.of("orderList"));
    eq(calls(new Project(), "a/x.js", "function f() { ¦callSvc('orderList', p) }"), List.of());
  }

  // ---------------------------------------------------------------- Vue

  static Project vue() {
    return new Project()
        .file("web/src/constants/api.ts", "export const PREFIX = { SHOP: import.meta.env.VITE_SHOP, PARTNER: import.meta.env.VITE_PARTNER };\n")
        .file("web/src/api/order.ts", """
            import { PREFIX } from '@/constants/api';
            import http from '@/utils/http';
            import { makeUrl } from '@/utils/url';
            const apiUrl = {
              search: PREFIX.SHOP + '/order/list/search',
              detail: `${PREFIX.SHOP}/order/{orderId}`,
              save: PREFIX.SHOP + "/order/save",
              approve: (p: any) => `${PREFIX.SHOP}/order/${p.orderId}/approve`,
            };
            export const useOrderApi = () => {
              const search = async (params: OrderSearch) => {
                const { data } = await http.post(apiUrl.search, params);
                return data;
              };
              const detail = (id: string) => http.get(makeUrl(apiUrl.detail, { orderId: id }));
              function save(body: Order) { return http.post(apiUrl.save, body); }
              return { search, detail, saveOrder: save, approve: (p: any) => http.put(apiUrl.approve(p)) };
            };
            """)
        .file("web/src/api/index.ts", "export * from './order';\n")
        .file("web/src/utils/http.ts", "import axios from 'axios';\nconst http = axios.create({ timeout: 1000 });\nexport default http;\n")
        .file("web/src/utils/url.ts", "export const makeUrl = (url: string, p: Record<string, string>) => {\n  let out = url;\n  for (const k in p) out = out.replace(`{${k}}`, p[k]);\n  return out;\n};\n")
        .file("web/src/stores/order.ts", "import { defineStore } from 'pinia';\nimport http from '@/utils/http';\nexport const useOrderStore = defineStore('order', {\n  state: () => ({ rows: [] }),\n  actions: {\n    async load() { this.rows = await http.get('/order/store'); },\n  },\n});\n")
        .file("web/src/views/OrderPopup.vue", "<template><button @click=\"ok\">확인</button></template>\n<script setup>\nconst emit = defineEmits(['confirm']);\nconst ok = () => emit('confirm', 1);\n</script>\n");
  }

  private static final String VUE = """
      <template>
        <div class="page">
          <el-form-item label="주문 수량"><el-input v-model="form.orderQty" /></el-form-item>
          <button @click="onSearch">조회</button>
          <button type="button" @click="onSave(form)"><span>저장</span></button>
          <button @click="() => { orderStore.load() }">새로 고침</button>
          <OrderPopup @confirm="onConfirm" />
          <p>글만 있는 곳</p>
        </div>
      </template>
      <script setup lang="ts">
      import { reactive, onMounted } from 'vue';
      import { useOrderApi } from '@/api';
      import { useOrderStore } from '@/stores/order';
      import OrderPopup from './OrderPopup.vue';
      const { search, saveOrder } = useOrderApi();
      const orderApi = useOrderApi();
      const orderStore = useOrderStore();
      const form = reactive({ orderQty: 0 });
      const onSearch = async () => {
        await search({ page: 1 });
      };
      async function onSave(row) {
        await saveOrder(row);
        await onSearch();
      }
      const onConfirm = (id) => orderApi.approve({ orderId: id });
      onMounted(() => orderApi.detail('1'));
      </script>
      """;

  static List<String> at(Project p, String path, String text, String before) {
    int at = text.indexOf(before);
    if (at < 0) throw new AssertionError("없음: " + before);
    return calls(p, path, text.substring(0, at + 1) + CARET + text.substring(at + 1));
  }

  static void vueProject() {
    Project p = vue();
    String page = "web/src/views/OrderList.vue";
    String shop = "{import.meta.env.VITE_SHOP}";
    eq(at(p, page, VUE, "조회"), List.of("POST " + shop + "/order/list/search"));
    eq(at(p, page, VUE, "저장"), List.of("POST " + shop + "/order/save", "POST " + shop + "/order/list/search"));
    eq(at(p, page, VUE, "새로 고침"), List.of("GET /order/store"));
    eq(at(p, page, VUE, "onConfirm\" />"), List.of("PUT " + shop + "/order/{id}/approve"));
    eq(at(p, page, VUE, "await saveOrder"), List.of("POST " + shop + "/order/save", "POST " + shop + "/order/list/search"));
    // 핸들러가 없는 곳은 화면 전체
    FrontFlow.Found all = found(p, page, VUE.replace("글만", "글" + CARET + "만"));
    eq(all.whole(), true);
    eq(all.name(), "OrderList.vue");
    List<String> urls = new ArrayList<>();
    for (FrontFlow.Call c : all.calls()) urls.addAll(shown(c.urls()));
    eq(urls, List.of(shop + "/order/list/search", shop + "/order/save", shop + "/order/{id}/approve", "/order/store", shop + "/order/{orderId}"));
    // 자식이 알린 것을 부모가 처리
    Project q = vue().file(page, VUE);
    String popup = q.files.get("web/src/views/OrderPopup.vue");
    eq(at(q, "web/src/views/OrderPopup.vue", popup, "확인"), List.of("PUT " + shop + "/order/{id}/approve"));
    // 거쳐 간 자리: 버튼 → 함수 → api 파일
    FrontFlow.Found f = found(p, page, VUE.replace("조회", "조" + CARET + "회"));
    List<FrontFlow.Site> trail = f.calls().get(0).trail();
    eq(f.name(), "조회 · onSearch");
    eq(trail.get(1).name(), "onSearch");
    eq(trail.get(trail.size() - 1).path(), "web/src/api/order.ts");
    // 옵션 API · Vuex · 전역 $api
    Project o = new Project()
        .file("w/src/main.js", "import api from './api/user'\nVue.prototype.$api = api\n")
        .file("w/src/api/user.js", "import request from '../request'\nexport default { list(p) { return request({ url: '/user/list', method: 'get', params: p }) } }\n")
        .file("w/src/request.js", "import axios from 'axios'\nconst service = axios.create({ baseURL: process.env.API })\nexport default service\n")
        .file("w/src/store/modules/user.js", "import request from '../../request'\nexport default { namespaced: true, actions: { fetchUser({ commit }, id) { return request.get('/user/' + id) } } }\n");
    String options = "<template><a @click=\"load\">가</a><a @click=\"one\">나</a><a @click=\"fetchUser(1)\">다</a><a v-on:click=\"$store.dispatch('user/fetchUser', 1)\">라</a></template>\n"
        + "<script>\nimport { mapActions } from 'vuex'\nexport default {\n  methods: {\n    ...mapActions('user', ['fetchUser']),\n    load() { this.$api.list(this.q).then(r => { this.rows = r }) },\n"
        + "    one: function () { this.$store.dispatch('user/fetchUser', 3) }\n  }\n}\n</script>";
    eq(at(o, "w/src/User.vue", options, "가<"), List.of("GET {process.env.API}/user/list"));
    eq(at(o, "w/src/User.vue", options, "나<"), List.of("GET {process.env.API}/user/{id}"));
    eq(at(o, "w/src/User.vue", options, "다<"), List.of("GET {process.env.API}/user/{id}"));
    eq(at(o, "w/src/User.vue", options, "라<"), List.of("GET {process.env.API}/user/{id}"));
  }

  // ---------------------------------------------------------------- React

  static void reactProject() {
    Project p = new Project()
        .file("app/src/services/client.ts", "import axios from 'axios';\nexport const client = axios.create({ baseURL: '/api' });\n")
        .file("app/src/services/orderService.ts", """
            import { client } from './client';
            class OrderService {
              private readonly root = '/orders';
              list(cond: Cond) { return client.get<Order[]>(this.root, { params: cond }); }
              save = async (o: Order): Promise<Order> => (await client.post(`${this.root}/save`, o)).data;
              remove(id: number) { return client.delete(`${this.root}/${id}`); }
            }
            export default new OrderService();
            """)
        .file("app/src/hooks/useOrders.ts", """
            import { useMutation, useQuery } from '@tanstack/react-query';
            import orderService from '~/services/orderService';
            export function useOrders() {
              const list = useQuery({ queryKey: ['orders'], queryFn: () => orderService.list({}) });
              const { mutate: saveOrder } = useMutation({ mutationFn: orderService.save, onSuccess: () => list.refetch() });
              return { list, saveOrder };
            }
            """)
        .file("app/src/store/orderSlice.ts", "import { createAsyncThunk } from '@reduxjs/toolkit';\nimport { client } from '../services/client';\nexport const fetchOrder = createAsyncThunk('order/one', async (id: number) => {\n  const r = await client.get('/orders/' + id + '/detail');\n  return r.data;\n});\n");
    p.aliases.put("~/", "app/src/");
    String page = """
        import React, { useCallback } from 'react';
        import orderService from '~/services/orderService';
        import { useOrders } from '~/hooks/useOrders';
        import { fetchOrder } from '../store/orderSlice';
        import { OrderRow } from './OrderRow';

        export const OrderPage: React.FC<Props> = ({ id }) => {
          const { saveOrder } = useOrders();
          const dispatch = useDispatch();
          const handleSave = useCallback(async () => {
            await saveOrder(form);
          }, [form]);
          const onRemove = (rowId: number) => {
            if (rowId < 0) return;
            orderService.remove(rowId).then(() => reload());
          };
          return (
            <div>
              <p>Don't worry, it's fine</p>
              <button onClick={handleSave}>저장</button>
              <button onClick={() => dispatch(fetchOrder(id))}>상세</button>
              <OrderRow rows={rows} onDelete={onRemove} />
            </div>
          );
        };
        """;
    String path = "app/src/pages/OrderPage.tsx";
    eq(at(p, path, page, "저장"), List.of("POST /api/orders/save"));
    eq(at(p, path, page, "상세"), List.of("GET /api/orders/{id}/detail"));
    eq(at(p, path, page, "orderService.remove"), List.of("DELETE /api/orders/{rowId}"));
    eq(at(p, path, page, "handleSave = useCallback"), List.of("POST /api/orders/save"));
    Project q = new Project();
    q.files.putAll(p.files);
    q.aliases.putAll(p.aliases);
    q.file(path, page);
    String row = "export const OrderRow = ({ rows, onDelete }) => <button onClick={() => onDelete(rows[0].id)}>삭제</button>;\n";
    eq(at(q, "app/src/pages/OrderRow.tsx", row, "삭제"), List.of("DELETE /api/orders/{rowId}"));
  }

  // ---------------------------------------------------------------- JSP · HTML

  static void jspProject() {
    Project p = new Project()
        .file("web/src/main/webapp/js/common.js", "function fnAjax(url, param, callback) {\n  $.ajax({ url: contextPath + url, type: 'POST', data: param, success: callback });\n}\n")
        .file("web/src/main/webapp/js/order.js", "$(function () {\n  $('#btnSearch').on('click', function () { fnSearch(); });\n  $(document).on('click', '.btn-del', function () { fnAjax('/order/delete.do', {}, fnSearch); });\n});\nfunction fnSearch() { fnAjax(\"/order/list.do\", $('#frm').serialize(), function (r) { draw(r); }); }\n");
    String page = """
        <%@ page language="java" pageEncoding="UTF-8" %>
        <%-- <button onclick="old()"> --%>
        <c:set var="ctx" value="${pageContext.request.contextPath}" />
        <script src="${ctx}/js/common.js?v=1"></script>
        <script type="text/javascript" src="<c:url value='/js/order.js'/>"></script>
        <script>
          var saveUrl = "<c:url value='/order/save.do'/>";
          function fnSave() {
            <c:if test="${mode eq 'edit'}">
            if (!confirm("저장할까요?")) return;
            </c:if>
            $.post(saveUrl, $("#frm").serialize(), function (r) { fnSearch(); }, "json");
          }
          function fnExcel() { document.frm.action = "${ctx}/order/excel.do"; document.frm.submit(); }
        </script>
        <form id="frm" name="frm" action="<c:url value="/order/upload.do"/>" method="post">
          <label for="orderQty">주문수량</label><input type="text" id="orderQty" name="orderQty" value="${order.orderQty}">
          <button type="button" id="btnSearch">조회</button>
          <button type="button" class="btn btn-del">삭제</button>
          <a href="#" onclick="fnSave(); return false;">저장</a>
          <a href="javascript:void(0)" onclick="fnExcel()">엑셀</a>
          <button type="submit">올리기</button>
        </form>
        <a href="<%=request.getContextPath()%>/order/detail.do?id=${id}">상세</a>
        """;
    String path = "web/src/main/webapp/WEB-INF/jsp/order/list.jsp";
    eq(at(p, path, page, "조회"), List.of("POST {contextPath}/order/list.do"));
    eq(at(p, path, page, "삭제"), List.of("POST {contextPath}/order/delete.do", "POST {contextPath}/order/list.do"));
    eq(at(p, path, page, "저장</a>"), List.of("POST /order/save.do", "POST {contextPath}/order/list.do"));
    eq(at(p, path, page, "엑셀"), List.of("{ctx}/order/excel.do"));
    eq(at(p, path, page, "올리기"), List.of("POST /order/upload.do"));
    eq(at(p, path, page, "상세"), List.of("GET {request.getContextPath}/order/detail.do?id={id}"));
    eq(at(p, path, page, "$.post("), List.of("POST /order/save.do", "POST {contextPath}/order/list.do"));
    // 순수 HTML + fetch
    String html = "<button id=\"go\">가기</button><script>document.getElementById('go').addEventListener('click', () => { fetch('/user/list').then(r => r.json()); });</script>";
    eq(at(new Project(), "s/index.html", html, "가기"), List.of("GET /user/list"));
    String th = "<form th:action=\"@{/order/save}\" method=\"post\"><button>저장</button></form>";
    eq(at(new Project(), "s/t.html", th, "저장"), List.of("POST /order/save"));
  }

  // ---------------------------------------------------------------- 컨트롤러 URL 맞추기

  static final List<UrlMatch.Endpoint> ENDPOINTS = List.of(
      new UrlMatch.Endpoint("POST", "/rest/shop/v1/order/list/search"),      // 0
      new UrlMatch.Endpoint("POST", "/rest/partner/v1/order/list/search"),   // 1
      new UrlMatch.Endpoint("GET", "/rest/shop/v1/order/{orderId}"),         // 2
      new UrlMatch.Endpoint("GET", "/rest/shop/v1/order/summary"),           // 3
      new UrlMatch.Endpoint("POST", "/rest/shop/v1/order/save"),             // 4
      new UrlMatch.Endpoint("GET", "/user/list"),                            // 5
      new UrlMatch.Endpoint("POST", "/user/list"),                           // 6
      new UrlMatch.Endpoint("", "/files/**"),                                // 7
      new UrlMatch.Endpoint("GET", "/{version}/item/{id}.json"),             // 8
      new UrlMatch.Endpoint("PUT", "/rest/shop/v1/order/{orderId}/approve")); // 9

  static List<Integer> match(String http, String url) {
    List<Integer> out = new ArrayList<>();
    for (UrlMatch.Hit h : UrlMatch.match(url.replace('{', FrontDoc.OPEN).replace('}', FrontDoc.CLOSE), http, ENDPOINTS)) out.add(h.methodDiffers() ? -1 - h.index() : h.index());
    return out;
  }

  static void urlMatch() {
    eq(match("POST", "{BASE}/order/list/search"), List.of(0, 1));
    eq(match("POST", "/rest/partner/v1/order/list/search"), List.of(1));
    eq(match("GET", "{BASE}/order/{id}"), List.of(2));
    eq(match("GET", "{BASE}/order/summary?x={y}"), List.of(3));
    eq(match("GET", "{BASE}/order/17"), List.of(2));
    eq(match("GET", "/user/list"), List.of(5));
    eq(match("POST", "http://localhost:8080/user/list"), List.of(6));
    eq(match("", "/user/list"), List.of(5, 6));
    eq(match("GET", "/gw/api/user/list"), List.of(5));
    eq(match("GET", "/user/list{query}"), List.of(5));
    eq(match("DELETE", "/user/list"), List.of(-6, -7));
    eq(match("GET", "/user/lists"), List.of());
    eq(match("GET", "/files/a/b/c.pdf"), List.of(7));
    eq(match("GET", "/v2/item/{id}.json"), List.of(8));
    eq(match("PUT", "{BASE}/order/{id}/approve"), List.of(9));
    eq(match("PUT", "/order/:orderId/approve"), List.of(9));
    eq(match("GET", "{url}"), List.of());
    eq(match("GET", "/"), List.of());
    // {변수} 로만 맞는 것은 아니다
    eq(match("GET", "/nothing"), List.of());
    eq(UrlMatch.isUrlLike("/order/list"), true);
    for (String no : List.of("application/json", "YYYY/MM/DD", "yyyy/MM/dd HH:mm", "2026/12/23", "./order", "@/api/order", "/img/a.png", "예 / 아니오", "<b>/x</b>", "/", "abc")) eq(UrlMatch.isUrlLike(no), false);
    // 확장자가 있는 컨트롤러 주소는 그대로 주소다
    eq(UrlMatch.isUrlLike("/order/list.do"), true);
  }

  /** 같은 뒤 경로가 두 서버에 있을 때 기본 주소 상수로 가른다. */
  static void prefixVote() {
    Project p = new Project()
        .file("a/src/x.js", "import { A, B } from 'lib';\nconst u = { s: A.ONE + '/order/list/search', t: B.TWO + '/order/list/search' };\nfunction f() { http.post(u.s) }\nfunction g() { http.post(u.t) }\n")
        .file("a/src/y.js", "import { A } from 'lib';\nconst u = A.ONE + '/order/save';\n")
        .file("a/src/z.js", "import { SHOP_ROOT } from 'lib';\nfunction h() { http.post(SHOP_ROOT + '/order/list/search') }\n");
    FrontFlow flow = new FrontFlow(p, List.of());
    String x = p.files.get("a/src/x.js");
    FrontFlow.Match m = flow.match(flow.from("a/src/x.js", x.indexOf("http.post(u.s)")).calls().get(0), ENDPOINTS);
    eq(m.decided(), true);
    eq(m.hits().size(), 1);
    eq(m.hits().get(0).index(), 0);
    // 다른 곳에서 쓴 적이 없는 상수면 둘 다 후보다
    FrontFlow.Match n = flow.match(flow.from("a/src/x.js", x.indexOf("http.post(u.t)")).calls().get(0), ENDPOINTS);
    eq(n.decided(), false);
    eq(n.hits().size(), 2);
    // 상수 이름의 낱말
    FrontFlow.Match w = flow.match(flow.from("a/src/z.js", p.files.get("a/src/z.js").indexOf("http.post")).calls().get(0), ENDPOINTS);
    eq(w.hits().get(0).index(), 0);
    eq(w.decided(), true);
  }

  /** 실제 화면에서 놓치던 모양들. */
  static void realShapes() {
    // 처음 값이 빈 ref 는 비어 있는 경로가 아니라 모르는 값이다
    script("const id = ref(''); const make = (u) => u.replace('{id}', id.value); function f() { ¦http.get(make('/order/{id}/items')) }", "GET /order/{id}/items");
    script("function f() { const no = ref(null); ¦http.put('/order/' + no.value + '/close') }", "PUT /order/{no.value}/close");
    script("const id = ref(''); function f() { ¦http.get(`/order/${id.value}/items`) }", "GET /order/{id.value}/items");
    // 여러 번 이어 붙인 상수를 주소 만드는 함수 두 겹으로 넘긴다
    script("""
        const root = LIB.ROOT + '/shop';
        const step = root + '/{orderId}/{lineNo}';
        const url = { check: step + '/check/{checkId}' };
        const make = (u, p) => { let x = u; for (const k in p) { x = x.replace(`{${k}}`, p[k]); } return x; };
        const makeStep = (u, { orderId, lineNo, checkId }) => make(u, { orderId, lineNo, checkId });
        const f = (p) => { ¦http.post(makeStep(url.check, p), p); };
        """, "POST {LIB.ROOT}/shop/{orderId}/{lineNo}/check/{checkId}");
    // 종류로 고르는 주소
    script("const u = { a: '/order/approve', b: '/order/reject' }; function f(t) { ¦const x = { ok: u.a, no: u.b }[t]; http.put(x) }", "PUT /order/approve|/order/reject");
    script("const KIND = { A: 'card', B: 'cash' }; function f(t) { ¦http.post(`/pay/${KIND[t]}/request`) }", "POST /pay/card/request|/pay/cash/request");
    // 주소 만드는 함수는 호출이 아니다
    script("import { makeUrl } from 'lib'; function f() { ¦const u = makeUrl('/order/one', { a: 1 }); return http.get(u); }", "GET /order/one");

    // ref 로 자식의 함수를 부른다. 자식은 다른 이름으로 가져왔고 함수는 composable 이 준다
    Project p = new Project()
        .file("w/src/api/useDetail.js", "export function useDetail() { const saveAll = async () => { await http.put('/order/all'); }; return { saveAll }; }")
        .file("w/src/OrderDetail.vue", "<template><button @click=\"$emit('done')\">끝</button></template><script setup>\nimport { useDetail } from './api/useDetail';\nconst { saveAll } = useDetail();\ndefineExpose({ saveAll });\n</script>")
        .file("w/src/Wrap.vue", "<template><Detail @done=\"$emit('done')\"/></template><script setup>\nimport Detail from './OrderDetail.vue';\n</script>")
        .file("w/src/Top.vue", "<template><Wrap @done=\"close\"/></template><script setup>\nimport Wrap from './Wrap.vue';\nfunction close() { http.post('/order/close') }\n</script>");
    eq(calls(p, "w/src/Page.vue", "<template><button @click=\"¦save\">저장</button><Detail ref=\"detailRef\"/></template><script setup>\nimport Detail from './OrderDetail.vue';\nconst detailRef = ref(null);\nconst save = async () => { await detailRef.value?.saveAll(); };\n</script>"),
        List.of("PUT /order/all"));
    eq(calls(p, "w/src/OrderDetail.vue", p.files.get("w/src/OrderDetail.vue").replace("$emit", "¦$emit")), List.of("POST /order/close"));

    // 버튼 이름
    eq(found(p, "w/src/B.vue", "<template><x-button @click=\"¦a\"><x-label text=\"결재 요청\"/></x-button></template><script setup>const a = () => http.post('/a/b')</script>").name(), "결재 요청 · a");
    eq(found(p, "w/src/B.vue", "<template><button @click=\"¦a\">{{ $t(\"common.save\", \"저장\") }}</button></template><script setup>const a = () => http.post('/a/b')</script>").name(), "저장 · a");
  }

  /** 언제나 한 서버를 가리키는 상수면, 뒤만 비슷한 다른 서버의 URL 에 맞추지 않는다. */
  static void onePrefixOneServer() {
    List<UrlMatch.Endpoint> ends = List.of(new UrlMatch.Endpoint("GET", "/shop/v1/order/a"), new UrlMatch.Endpoint("GET", "/shop/v1/order/b"),
        new UrlMatch.Endpoint("GET", "/shop/v1/order/c"), new UrlMatch.Endpoint("GET", "/cms/v1/notice/order/{id}"));
    Project p = new Project().file("a/src/x.js", "import { SHOP } from 'lib';\nhttp.get(SHOP + '/order/a'); http.get(SHOP + '/order/b'); http.get(SHOP + '/order/c');\nfunction f() { http.get(SHOP + '/order/gone') }");
    FrontFlow flow = new FrontFlow(p, List.of());
    FrontFlow.Call c = flow.from("a/src/x.js", p.files.get("a/src/x.js").indexOf("http.get(SHOP + '/order/gone')")).calls().get(0);
    eq(flow.match(c, ends).hits(), List.of());
  }

  /** 거꾸로 찾기: 상수로 만든 주소도 자리를 안다. */
  static void urlSites() {
    Project p = vue();
    FrontFlow flow = new FrontFlow(p, List.of());
    List<String> out = new ArrayList<>();
    for (FrontFlow.UrlSite s : flow.urls("web/src/api/order.ts")) out.addAll(shown(s.urls()));
    String shop = "{import.meta.env.VITE_SHOP}";
    eq(out, List.of(shop + "/order/list/search", shop + "/order/{orderId}", shop + "/order/save", shop + "/order/{p.orderId}/approve"));
  }

  /** 깨진 글에서도 멈추거나 예외를 내지 않는다. */
  static void broken() {
    String[] texts = {"", "<", "<script>", "<script>function f( {", "function f() { `${", "const a = {", "const {", "a.b.", "import {", "export default", "((((", "}}}}", "'", "\"\\", "`${`${", "/", "<div @click=", "<div @click=\"", "const x = (", "class A extends", "async", "x = ", "f(", "const [a", "/* ", "<!--", "<%", "${"};
    for (String t : texts) {
      for (String ext : List.of("vue", "js", "tsx", "jsp", "html")) {
        FrontFlow f = new FrontFlow(new Project().file("a/x." + ext, t), List.of());
        for (int i = 0; i <= t.length(); i++) f.from("a/x." + ext, i);
        f.urls("a/x." + ext);
      }
    }
    // 큰 글을 어디서 잘라도
    for (int cut = 0; cut < VUE.length(); cut += 7) {
      FrontFlow f = new FrontFlow(vue().file("web/src/views/A.vue", VUE.substring(0, cut)), List.of());
      f.from("web/src/views/A.vue", cut / 2);
      f.urls("web/src/views/A.vue");
    }
  }

  public static void main(String[] args) {
    urlForms();
    reaches();
    users();
    vueProject();
    reactProject();
    jspProject();
    urlMatch();
    prefixVote();
    realShapes();
    onePrefixOneServer();
    urlSites();
    broken();
    System.out.println("FrontFlowCheck 통과");
  }
}
