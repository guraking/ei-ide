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
    System.out.println("FrontCheckCheck 통과");
  }

  private static List<String> after(String text) { return FrontCheck.problems("StockList.vue", PAGE, text); }

  private static void eq(Object got, Object want) { if (!java.util.Objects.equals(got, want)) throw new AssertionError("got=" + got + "\nwant=" + want); }
}
