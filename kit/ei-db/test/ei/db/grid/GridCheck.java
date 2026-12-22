package ei.db.grid;

import ei.db.grid.DtoGrid.Column;
import ei.db.grid.DtoGrid.Show;
import ei.db.grid.GridCompare.Col;
import ei.db.grid.GridCompare.ColumnList;
import ei.db.grid.GridCompare.Diff;
import ei.db.grid.GridCompare.Row;
import ei.db.grid.GridExamples.Button;
import ei.db.grid.GridExamples.Example;
import ei.db.grid.GridExamples.Value;
import ei.db.ts.JavaDtoParser;
import ei.db.ts.TsModel.Cls;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * AG Grid 작업대 자체 점검: java -cp out:test-out:resources ei.db.grid.GridCheck
 * 폴더를 주면 실제 AG Grid 로 돌려 볼 화면 코드(예제 전부와 DTO 로 만든 코드)를 거기에 쓴다. 돌리는 법은 gridbench-verify/README.md.
 */
public final class GridCheck {
  private static final int FEWEST_EXAMPLES = 190;
  private static final Pattern NAME = Pattern.compile("[A-Za-z_$][\\w$]*");

  static void eq(Object a, Object b) { if (!Objects.equals(a, b)) throw new AssertionError("\n" + a + "\n!=\n" + b); }
  static void ok(boolean v, String what) { if (!v) throw new AssertionError(what); }
  static void has(String text, String part) { ok(text.contains(part), part + " 가 없습니다:\n" + text); }

  public static void main(String[] args) throws Exception {
    List<Example> examples = GridExamples.load();
    if (args.length > 0) {
      List<Example> all = new ArrayList<>(examples);
      all.add(fromDto());
      dump(all, examples.size(), Path.of(args[0]));
      return;
    }
    examples(examples);
    parser();
    mount(examples);
    generate();
    scan();
    compare();
    System.out.println("GridCheck 통과: 예제 " + examples.size() + "개");
  }

  // ---- 예제 ----

  private static void examples(List<Example> examples) throws Exception {
    ok(examples.size() >= FEWEST_EXAMPLES, "예제가 " + examples.size() + "개뿐입니다");
    Set<String> images = new HashSet<>();
    for (Example e : examples) {
      String t = e.title();
      images.add(e.imageName());
      ok(GridExamples.class.getResource(GridExamples.IMAGES + e.imageName()) != null, t + ": 그림이 없습니다(gridbench-verify 로 다시 찍기)");
      ok(!e.part(GridExamples.TEST).isEmpty(), t + ": 확인이 없습니다");
      String code = String.join("\n", e.part(GridExamples.FUNCTIONS), e.part(GridExamples.COLUMNS), e.part(GridExamples.OPTIONS),
                                e.part(GridExamples.CODE), e.part(GridExamples.CSS), e.part(GridExamples.ROWS));
      String page = GridMount.text(e, GridMount.Target.JSP) + e.part(GridExamples.FUNCTIONS);
      // JSP 는 ${ } 를 EL 로 읽는다
      ok(!code.contains("`") && !code.contains("${"), t + ": JSP 에서 못 쓰는 백틱 글자가 있습니다");
      // Vue 는 @grid-ready 가 gridOptions 의 것을 덮는다
      ok(e.part(GridExamples.CODE).isEmpty() || !e.part(GridExamples.OPTIONS).contains("onGridReady"), t + ": 코드가 있으면 onGridReady 를 못 씁니다");
      ok(!(e.part(GridExamples.FUNCTIONS) + e.part(GridExamples.COLUMNS) + e.part(GridExamples.OPTIONS)).contains("gridApi"), t + ": gridApi 는 「코드」에서만 씁니다");
      for (Button b : e.buttons()) has(e.part(GridExamples.CODE), "const " + b.function() + " = ");
      for (Value v : e.values()) {
        // 왼쪽은 코드에서 찾아 고칠 글이다. 이름 하나라도 코드에 있어야 한다
        Matcher m = NAME.matcher(v.code());
        boolean found = false;
        boolean any = false;
        while (m.find()) {
          any = true;
          found |= page.contains(m.group());
        }
        ok(!any || found, t + ": 「바꿀 값」이 코드에 없습니다: " + v.code());
      }
    }
    Path dir = Path.of(GridExamples.class.getResource(GridExamples.IMAGES + examples.get(0).imageName()).toURI()).getParent();
    try (var files = Files.list(dir)) {
      for (Path f : files.toList()) ok(images.contains(f.getFileName().toString()), "쓰지 않는 그림: " + f.getFileName());
    }
  }

  private static void parser() {
    String good = "## 묶음\n### 제목\n> 설명\n--- columnDefs\nconst columnDefs = [];\n--- rowData\nconst rowData = [];\n--- 바꿀 값\na | b\n";
    Example e = GridExamples.parse(good.replace("\n", "\r\n")).get(0);
    eq(e.part(GridExamples.COLUMNS), "const columnDefs = [];");
    eq(e.imageName(), GridExamples.parse(good).get(0).imageName());
    for (String bad : List.of(good.replace("## 묶음\n", ""), good + good, good.replace("> 설명\n", ""), good.replace("a | b", "a"),
                              good.replace("--- rowData", "--- 모름"), good.replace("--- 바꿀 값\na | b\n", ""), "글\n" + good)) {
      boolean failed = false;
      try {
        GridExamples.parse(bad);
      } catch (IllegalArgumentException x) {
        failed = true;
      }
      ok(failed, "틀린 모양을 받아들였습니다:\n" + bad);
    }
  }

  private static void mount(List<Example> examples) {
    for (Example e : examples) {
      for (GridMount.Target t : GridMount.Target.values()) {
        String s = GridMount.text(e, t);
        has(s, e.part(GridExamples.COLUMNS).split("\n")[0]);
        ok(t == GridMount.Target.CODE || s.contains(e.paid() ? "nterprise" : "ommunity"), e.title() + ": " + t.label + " 판이 맞지 않습니다");
        ok(t != GridMount.Target.REACT || !Pattern.compile("\\bgridApi\\b").matcher(s).find(), e.title() + ": React 에 gridApi 가 남았습니다");
      }
    }
  }

  // ---- DTO → columnDefs ----

  private static List<Column> columns(String java) throws Exception {
    List<Cls> all = JavaDtoParser.parse(java);
    return DtoGrid.columns(all.get(0), all);
  }

  private static Column column(List<Column> columns, String field) {
    for (Column c : columns) if (c.field().equals(field)) return c;
    throw new AssertionError(field + " 가 없습니다: " + columns);
  }

  private static List<Column> all(List<Column> columns, boolean edit) {
    List<Column> r = new ArrayList<>();
    for (Column c : columns) r.add(new Column(true, c.field(), c.header(), c.described(), c.show(), edit, c.hide(), c.group(), c.codes()));
    return r;
  }

  private static void generate() throws Exception {
    List<Column> c = columns(GridSample.DTO);
    eq(column(c, "orderId"), new Column(true, "orderId", "orderId", false, Show.TEXT, false, true, "", List.of()));
    eq(column(c, "vendor.name"), new Column(false, "vendor.name", "협력사명", true, Show.TEXT, false, false, "협력사", List.of()));
    eq(column(c, "qty").show(), Show.NUMBER);
    eq(column(c, "status"), new Column(true, "status", "상태", true, Show.CODE, false, false, "", List.of("DRAFT", "ORDERED", "RECEIVED")));
    eq(column(c, "dueDate").show(), Show.DATE);
    eq(column(c, "createdAt").show(), Show.DATETIME);
    eq(column(c, "urgentYn").show(), Show.YN);
    eq(column(c, "files"), new Column(false, "files", "첨부", true, Show.COUNT, false, false, "", List.of()));
    ok(!column(c, "remark").described(), "설명이 없는 필드");

    String code = DtoGrid.code(c, "");
    has(code, "{ field: 'orderNo', headerName: '발주번호' },");
    has(code, "const rowData = res.data ?? [];");
    has(code, "const formatDate = ");
    ok(!code.contains("vendor") && !code.contains("editable") && !code.contains("children"), "고르지 않은 것이 나왔습니다:\n" + code);
    has(DtoGrid.code(all(c, false), "res.data.content"), "const rowData = res.data.content ?? [];");
    has(DtoGrid.code(all(c, false), ""), "headerName: '협력사',\n    children: [");
    // 고른 것만: 숫자 · 날짜가 없으면 그 함수도 없다
    eq(DtoGrid.code(columns("class A { String name; }"), "").contains("format"), false);
    eq(DtoGrid.code(List.of(), ""), "");

    // 안쪽 객체가 없으면 Y/N 을 고치지 않는다
    code = DtoGrid.code(all(columns("class A { V vendor; } class V { String useYn; }"), true), "");
    has(code, "if (!params.data?.vendor) return false;");
    has(code, "params.data.vendor.useYn = params.newValue ? 'Y' : 'N';");

    // 부모 필드 · 이름 규칙 · 글자로 나가는 숫자 · 따옴표가 든 설명 · 자기 자신을 담은 필드
    c = columns("""
        class Child extends Base { /** 담당자's 메모 */ String memo; @JsonProperty("part-no") String partNo; Child parent; int seq; int year; double rate;
          @JsonFormat(shape = JsonFormat.Shape.STRING) long amount; boolean isUsed; Optional<Integer> stock; Map<String, String> extra; Object any; String regDt; Date regDate; LocalTime startTime; }
        class Base { Long id; }""");
    eq(c.get(0).field(), "id");
    eq(column(c, "seq").show(), Show.TEXT);
    eq(column(c, "year").show(), Show.TEXT);
    eq(column(c, "rate").show(), Show.NUMBER);
    eq(column(c, "amount").show(), Show.TEXT);
    eq(column(c, "used").show(), Show.CHECK);
    eq(column(c, "stock").show(), Show.NUMBER);
    eq(column(c, "extra").use(), false);
    eq(column(c, "any").use(), false);
    eq(column(c, "regDt").show(), Show.DATE);
    eq(column(c, "regDate").show(), Show.DATE);
    eq(column(c, "startTime").show(), Show.TEXT);
    eq(column(c, "parent.memo").use(), false);
    code = DtoGrid.code(all(c, false), "");
    has(code, "headerName: '담당자\\'s 메모'");
    has(code, "field: 'part-no'");
  }

  // ---- columnDefs 읽기 · 비교 ----

  private static String fields(ColumnList l) {
    List<String> r = new ArrayList<>();
    for (Col c : l.columns()) r.add(c.header() + "=" + c.field() + "@" + c.line());
    return l.name() + " " + r;
  }

  private static List<String> scanned(String text) {
    List<String> r = new ArrayList<>();
    for (ColumnList l : GridCompare.scan(text)) r.add(fields(l));
    return r;
  }

  private static void scan() {
    eq(scanned("const columnDefs = [\n { field: 'a', headerName: '가' },\n { headerName: '묶음', children: [{ field: \"b\" }] },\n];\nconst other = [{ colId: 'x', headerName: 'X' }]"),
       List.of("columnDefs [가=a@2, =b@3]", "other [X=@5]"));
    // 주석 · 글자 · 정규식 · 템플릿 안의 괄호와 따옴표
    eq(scanned("""
        // const old = [{ field: 'no' }];
        /* { field: 'no' } */
        const re = /['"{]/g;
        const text = `a ${b ? `{ ${c}` : '}'} {`;
        const columnDefs: ColDef<Row>[] = [
          { field: 'a', headerName: t('part.no', '품번') as string, cellRenderer: (p) => <b title="{">don't</b> },
          { field: 'c', valueFormatter: ({ value }) => value },
        ]
        """), List.of("columnDefs [품번=a@6, =c@7]"));
    // React useMemo · useState, 함수가 돌려주는 목록, 옵션 안의 목록
    eq(scanned("export default function A() { const cols = useMemo(() => [{ field: 'a' }], []); const [defs, setDefs] = useState([{ field: 'b' }]); }"),
       List.of("cols [=a@1]", "defs [=b@1]"));
    eq(scanned("const getColumns = (edit) => {\n const x = 1\n return [\n ...base, { field: 'a', editable: edit },\n ...(edit ? [{ field: 'b' }] : [])]\n}"),
       List.of("getColumns [=a@4, =b@5]"));
    eq(scanned("export default { data() { return { columnDefs: [{ field: 'a' }], rules: { a: 1 } } } }"), List.of("columnDefs [=a@1]"));
    eq(scanned("this.columnDefs = [{ field: 'a' }]; vm.sort([{ colId: 'a', sort: 'asc' }]);"), List.of("this.columnDefs [=a@1]"));
    // Vue · JSP 는 script 안만 보고 줄 번호는 파일 그대로
    eq(scanned("<template>\n <p>it's { field: 'no' }</p>\n</template>\n<script setup lang=\"ts\">\nconst columnDefs = ref([{ field: 'a' }]);\n</script>"),
       List.of("columnDefs [=a@5]"));
    eq(scanned("<%@ page %>\r\n<script>\r\nvar columnDefs = [{ field: 'a' }];\r\n</script>"), List.of("columnDefs [=a@3]"));
    eq(scanned(""), List.of());
    eq(scanned("interface Row { field: string } const a = { b: [1, {"), List.of());
    eq(scanned("'"), List.of());
    eq(GridCompare.scan(GridSample.COLUMNS).get(0).columns().size(), 7);
  }

  private static void compare() throws Exception {
    List<Cls> all = JavaDtoParser.parse(GridSample.DTO);
    Cls root = all.get(0);
    List<String> r = new ArrayList<>();
    for (Row row : GridCompare.compare(GridCompare.scan(GridSample.COLUMNS).get(0).columns(), root, all)) {
      if (row.diff() != Diff.UNUSED) r.add(row.diff() + " " + row.header() + " " + row.field() + " " + row.dto() + " " + row.line());
    }
    eq(r, List.of("MISSING 품번 partNumber  3", "CASE 단가 unitprice unitPrice 6", "REF 금액 data.price  7"));
    // 만든 코드는 DTO 와 견주면 다른 곳이 없다
    List<ColumnList> made = GridCompare.scan(DtoGrid.code(all(DtoGrid.columns(root, all), true), ""));
    eq(GridCompare.compare(made.get(0).columns(), root, all), List.of());
    // 여러 목록이면 이름이 많이 맞는 것
    eq(GridCompare.best(GridCompare.scan("const a = [{ field: 'x' }, { field: 'y' }]; const b = [{ field: 'orderNo' }];"), root, all), 1);
    eq(GridCompare.best(List.of(), root, all), -1);

    Set<Diff> kinds = new LinkedHashSet<>();
    String js = "const c = [{ field: names.a }, { field: 'made', valueGetter: () => 1 }, { field: 'vendor.nam' }, { field: 'files.0' }, { field: 'qty.x' }]";
    for (Row row : GridCompare.compare(GridCompare.scan(js).get(0).columns(), root, all)) {
      if (row.diff() != Diff.UNUSED) r.add(row.diff() + " " + row.field());
      kinds.add(row.diff());
    }
    eq(r.subList(3, r.size()), List.of("CHECK ", "CHECK made", "MISSING vendor.nam", "CHECK files.0", "MISSING qty.x"));
    ok(kinds.contains(Diff.UNUSED), "컬럼에 없는 DTO 필드");
  }

  // ---- 실제 그리드로 돌려 볼 코드 ----

  /** DTO 로 만든 코드를 예제 모양으로 바꾼 것. 만든 글을 그대로 쓰고 응답(res)만 붙인다. */
  private static Example fromDto() throws Exception {
    String code = DtoGrid.code(all(columns(GridSample.DTO + "class Dummy { }"), true), "res.data.content")
        .replace("DRAFT: 'DRAFT'", "DRAFT: '작성중'");
    int columns = code.indexOf("const columnDefs");
    int options = code.indexOf("const gridOptions");
    int rows = code.indexOf("// field 가");
    String res = """
        const res = { data: { content: [
          { orderId: 1, orderNo: 'PO-0001', partNo: '18101-A2000', vendor: { code: 'V001', name: '한빛정밀' }, qty: 1200, unitPrice: 1234.5678,
            status: 'DRAFT', dueDate: '2026-12-31', urgentYn: 'Y', files: ['a.pdf', 'b.pdf'], createdAt: '2026-12-22T09:30:15.123', remark: null },
          { orderId: 2, orderNo: 'PO-0002', partNo: '18110-A2000', vendor: null, qty: null, unitPrice: null,
            status: 'ETC', dueDate: null, urgentYn: 'N', files: null, createdAt: null, remark: '비고' },
        ] } };
        """;
    String test = """
        eq(await col('qty'), ['1,200', '']);
        eq(await col('unitPrice'), ['1,234.5678', '']);
        eq(await col('status'), ['작성중', 'ETC']);
        eq(await col('dueDate'), ['2026-12-31', '']);
        await js(api => api.ensureColumnVisible('createdAt'));
        await settle();
        eq(await col('createdAt'), ['2026-12-22 09:30', '']);
        await js(api => api.ensureColumnVisible('files'));
        await settle();
        eq(await col('files'), ['2', '0']);
        await js(api => api.ensureColumnVisible('vendor.name'));
        await settle();
        eq(await col('vendor.name'), ['한빛정밀', '']);
        await js(api => api.ensureColumnVisible('orderNo'));
        await settle();
        eq(await js(api => api.getColumn('orderId').isVisible()), false);
        await js(api => { const node = api.getDisplayedRowAtIndex(1); node.setDataValue('urgentYn', true); });
        eq(await js(api => api.getDisplayedRowAtIndex(1).data.urgentYn), 'Y');
        await edit(0, 'qty', '1500');
        eq(await js(api => api.getDisplayedRowAtIndex(0).data.qty), 1500);
        const format = (field, values) => js((api, [name, list]) => list.map((value) => api.getColumnDef(name).valueFormatter({ value })), [field, values]);
        eq(await format('createdAt', ['20261222', 20261222, '20261222093000', '미정', '', '2026-12-22']), ['2026-12-22', '2026-12-22', '2026-12-22 09:30', '미정', '', '2026-12-22']);
        eq((await format('createdAt', [0, '2026-12-22T09:30:00Z', '2026-12-22T09:30:00.000+09:00'])).map((text) => text.length), [16, 16, 16]);
        eq(await format('dueDate', ['2026-12-22T09:30:00', '미정 1차']), ['2026-12-22', '미정 1차']);
        eq(await format('unitPrice', ['1234', '없음', 0]), ['1,234', '없음', '0']);
        """;
    return GridExamples.parse("## DTO\n### DTO 로 만든 코드\n> 점검\n--- 함수\n" + res + "\n" + code.substring(0, columns) + "\n--- columnDefs\n"
                              + code.substring(columns, options) + "\n--- gridOptions\n" + code.substring(options, rows) + "\n--- rowData\n"
                              + code.substring(rows) + "\n--- 바꿀 값\na | b\n--- 확인\n" + test).get(0);
  }

  /** gridbench-verify/verify.js 가 읽을 화면 코드 · 점검을 쓴다. pictured 뒤의 것은 그림을 찍지 않는다. */
  private static void dump(List<Example> examples, int pictured, Path dir) throws Exception {
    Files.createDirectories(dir);
    StringBuilder list = new StringBuilder();
    int id = 0;
    for (Example e : examples) {
      id++;
      for (GridMount.Target t : GridMount.Target.values()) Files.writeString(dir.resolve(id + "." + t.extension), GridMount.text(e, t));
      Files.writeString(dir.resolve(id + ".css"), e.part(GridExamples.CSS));
      Files.writeString(dir.resolve(id + ".test.js"), e.part(GridExamples.TEST));
      list.append(id).append('\t').append(id > pictured ? "-" : e.imageName()).append('\t').append(e.title()).append('\n');
    }
    Files.writeString(dir.resolve("list.tsv"), list);
  }
}
