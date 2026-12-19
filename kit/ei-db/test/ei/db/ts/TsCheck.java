package ei.db.ts;

import ei.db.ts.TsFile.Diff;
import ei.db.ts.TsFile.Row;
import ei.db.ts.TsGen.CommentStyle;
import ei.db.ts.TsGen.Options;
import ei.db.ts.TsModel.Cls;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/** TS 작업대 자체 점검: java -cp out:test-out ei.db.ts.TsCheck (인자 print 를 주면 예제마다 만든 TS 를 찍는다) */
public class TsCheck {
  static void eq(Object a, Object b) { if (!Objects.equals(a, b)) throw new AssertionError("\n" + a + "\n!=\n" + b); }
  static void ok(boolean v, String what) { if (!v) throw new AssertionError(what); }

  static String ts(String java) throws Exception { return ts(java, Options.DEFAULT); }

  static String ts(String java, Options o) throws Exception { return TsGen.render(JavaDtoParser.parse(java), o).text(); }

  static Options with(TsGen.Optional optional, boolean nullable, boolean flatten, CommentStyle c, List<String> strip) {
    Options d = Options.DEFAULT;
    return new Options(optional, nullable, d.dateUnion(), d.decimalString(), d.genericArray(), flatten, d.enumString(), c, d.export(), strip);
  }

  static int errorLine(String java) {
    try {
      JavaDtoParser.parse(java);
    } catch (JavaDtoParser.ParseError e) {
      return e.line;
    }
    throw new AssertionError("틀린 자바를 받았습니다: " + java);
  }

  public static void main(String[] args) throws Exception {
    // 서비스 · 매퍼와 주입 필드는 빼고, 소스 주석은 첫 줄만 · 도구 주석은 빼고 쓴다
    eq(ts("""
        /** 품목 서비스
         *  - 2025.03.13 [kim] 최초 생성 */
        @Service
        public class ItemService {
          private final ItemMapper itemMapper;
          @Autowired private ObjectMapper objectMapper;
          public ItemView find() { return null; }
        }
        @Mapper
        public interface ItemMapper { ItemView select(); }
        public class ItemView {
          /** 품목 번호
           * @since 1.0 */
          private String itemNo;
          @Value("${x}") private String secret;
          private String buildVersion; // @formatter:off
          // @formatter:off
          // 품목 이름
          private String itemName;
          private ItemMapper mapper;
        }
        """), """
        export interface ItemView {
          itemNo?: string; // 품목 번호
          buildVersion?: string;
          itemName?: string; // 품목 이름
        }
        """);
    // 기본 형식 · 주석 · 설명
    eq(ts("""
        package a.b;
        import java.util.*;
        /** 부품 조회 */
        @Getter
        public class PartSearchRequest {
            /** 부품 번호 */
            private String partNo;
            private Integer page; // 페이지
            // 등록일 시작
            private LocalDate fromDate;
            private List<String> statusList;
            private BigDecimal price;
            private boolean isUsed;
            private Boolean isOpen;
            private Map<String, Long> counts;
            private byte[] image;
            private int[][] grid;
            private static final String X = "a;b";
            private transient String cache;
            public String getX() { return "}"; }
        }
        """), """
        /** 부품 조회 */
        export interface PartSearchRequest {
          partNo?: string; // 부품 번호
          page?: number; // 페이지
          fromDate?: string; // 등록일 시작
          statusList?: string[];
          price?: number;
          used?: boolean;
          isOpen?: boolean;
          counts?: Record<string, number>;
          image?: string;
          grid?: number[][];
        }
        """);

    // 검증 주석 · | null · 윗줄 설명
    eq(ts("""
        public class SaveRequest {
            @NotBlank @Size(max = 10) private String title;
            /** 내용 */
            private String body;
            @Schema(description = "담당", requiredMode = Schema.RequiredMode.REQUIRED) private String owner;
        }
        """, with(TsGen.Optional.VALIDATION, true, false, CommentStyle.ABOVE, List.of())), """
        export interface SaveRequest {
          title: string;
          /** 내용 */
          body?: string | null;
          /** 담당 */
          owner: string;
        }
        """);

    // 상속 · 제네릭 · enum · 중첩 · 이름 끝 떼기
    String family = """
        public class BaseViewModel { private String createdBy; }
        public class PageResult<T> { private List<T> list; private long total; }
        public enum Status { DRAFT, DONE; private String x; Status() {} }
        public class IssueViewModel extends BaseViewModel {
            private Status status;
            private PageResult<Line> lines;
            public static class Line { private String text; }
        }
        """;
    eq(ts(family), """
        export interface BaseViewModel {
          createdBy?: string;
        }

        export interface PageResult<T> {
          list?: T[];
          total?: number;
        }

        export type Status = 'DRAFT' | 'DONE';

        export interface IssueViewModel extends BaseViewModel {
          status?: Status;
          lines?: PageResult<Line>;
        }

        export interface Line {
          text?: string;
        }
        """);
    String flat = ts(family, with(TsGen.Optional.NONE, false, true, CommentStyle.TRAILING, List.of("ViewModel")));
    ok(flat.contains("export interface Issue {\n  createdBy: string;\n  status: Status;\n  lines: PageResult<Line>;\n}"), flat);
    ok(flat.contains("export interface Base {"), "부모도 root 라 남는다: " + flat);

    // 제네릭 부모 풀어 넣기 · 형식 바꾸기
    String gen = ts("""
        public class BaseList<T> { private List<T> items; }
        public class Notice extends BaseList<Row> { private String board; }
        public class Row { private String title; }
        """, with(TsGen.Optional.ALL, false, true, CommentStyle.NONE, List.of()));
    ok(gen.contains("export interface Notice {\n  items?: Row[];\n  board?: string;\n}"), gen);

    // Jackson 주석
    eq(ts("""
        @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
        public class Ship {
            private String shipmentNo;
            @JsonProperty("trackingURL") private String trackingUrl;
            @JsonFormat(shape = JsonFormat.Shape.STRING) private Long orderId;
            @JsonSerialize(using = ToStringSerializer.class) private List<Long> ids;
            @JsonIgnore private String secret;
            @JsonProperty("unit-price") private BigDecimal price;
        }
        """), """
        export interface Ship {
          shipment_no?: string;
          trackingURL?: string;
          order_id?: string;
          ids?: string[];
          'unit-price'?: number;
        }
        """);

    // record · @JsonValue enum · 짧은 생성자
    eq(ts("""
        public enum Flag { Y("Y"), N("N"); private final String c; Flag(String c) { this.c = c; } @JsonValue public String code() { return c; } }
        public record Copy(@NotBlank String from, boolean isDeep, Flag flag) {
            public Copy { Objects.requireNonNull(from); }
        }
        """, with(TsGen.Optional.VALIDATION, false, false, CommentStyle.NONE, List.of())), """
        export type Flag = string;

        export interface Copy {
          from: string;
          isDeep?: boolean;
          flag?: Flag;
        }
        """);

    // 모르는 형식은 any 로 두고 알린다
    TsGen.Output unknown = TsGen.render(JavaDtoParser.parse("class A { private PartDto part; private Page<PartDto> page; }"), Options.DEFAULT);
    ok(unknown.text().contains("part?: any;"), unknown.text());
    eq(unknown.unknown(), List.of("PartDto", "Page"));

    // 같은 이름 두 클래스, 여러 선언자, 식 안 쉼표
    String multi = ts("class A { private int a = 1, b; private Map<String, Integer> m = new HashMap<String, Integer>(); private String c; }");
    ok(multi.contains("a?: number;\n  b?: number;\n  m?: Record<string, number>;\n  c?: string;"), multi);

    // 틀린 자바
    eq(errorLine("class A {\n  private String a\n"), 2);
    eq(errorLine("class A {\n  /* 닫히지 않음\n}"), 2);
    eq(errorLine("class A {\n  private String a = \"x;\n}"), 2);

    // TS 파일: 찾기 · 속성
    String existing = """
        import type { Foo } from './foo';
        // 부품
        export interface Part {
          partNo?: string; // 번호
          partName: string | null;
          /* 값 */ price?: number;
          status?:
            | 'A'
            | 'B';
          vendor?: { code: string; name: string };
          onClick?: () => void;
          save(): void;
          [key: string]: any;
          'unit-price'?: number;
        }
        export type Status = 'A' | 'B';
        type Box = { width: number; height: number };
        export interface Child extends Part, Other<string> {
          memo: string;
        }
        """;
    List<TsFile.Decl> decls = TsFile.scan(existing);
    eq(decls.size(), 4);
    eq(decls.get(0).name(), "Part");
    eq(decls.get(3).parents(), List.of("Part", "Other<string>"));
    eq(decls.get(1).alias(), "'A' | 'B'");
    eq(TsFile.props(decls.get(0).body()).toString(),
       "[Prop[name=partNo, type=string, optional=true], Prop[name=partName, type=string | null, optional=false], " +
       "Prop[name=price, type=number, optional=true], Prop[name=status, type=| 'A' | 'B', optional=true], " +
       "Prop[name=vendor, type={ code: string; name: string }, optional=true], Prop[name=onClick, type=() => void, optional=true], Prop[name=unit-price, type=number, optional=true]]");
    eq(TsFile.props(decls.get(2).body()).size(), 2);

    // 파일에 넣기: 같은 이름은 바꾸고(앞 주석 유지), 없는 것은 덧붙임
    String generated = ts("""
        /** 부품 */
        public class Part { private String partNo; private BigDecimal price; }
        /** 새 것 */
        public class Fresh { private String a; }
        """);
    TsFile.MergeResult merged = TsFile.merge(existing, generated);
    eq(merged.replaced(), List.of("Part"));
    eq(merged.added(), List.of("Fresh"));
    ok(merged.text().startsWith("import type { Foo } from './foo';\n// 부품\nexport interface Part {\n  partNo?: string;\n  price?: number;\n}\nexport type Status"), merged.text());
    ok(!merged.text().contains("vendor?:"), "옛 Part 몸은 바뀐다");
    ok(merged.text().endsWith("}\n\n/** 새 것 */\nexport interface Fresh {\n  a?: string;\n}\n"), merged.text());
    ok(merged.text().contains("export interface Child extends Part"), "다른 선언은 그대로");
    eq(TsFile.merge(merged.text(), generated).text(), merged.text());
    eq(TsFile.merge("", generated).text(), generated);

    // 견주기
    String front = """
        export interface Base { createdBy: string; }
        export interface Part extends Base {
          partNo?: string;
          partNm?: string;
          price?: string;
          status?: 'A' | 'B';
          PART_TYPE?: string;
          extra?: number;
          qty?: number | null;
          tags?: Array<string>;
        }
        """;
    TsGen.Output java = TsGen.render(JavaDtoParser.parse("""
        public class Base { private String createdBy; }
        public class Part extends Base {
            private String partNo; private String partName; private BigDecimal price; private String status;
            private String partType; private Integer qty; private List<String> tags;
        }
        public class Missing { private String a; }
        """), Options.DEFAULT);
    List<Row> rows = TsFile.compare(front, java.decls());
    eq(rows.toString(), List.of(
        new Row("Part", "price", "number", "price", "string", Diff.TYPE),
        new Row("Part", "partName", "string", "", "", Diff.MISSING_IN_TS),
        new Row("Part", "partType", "string", "PART_TYPE", "string", Diff.NAME_CASE),
        new Row("Part", "", "", "partNm", "string", Diff.MISSING_IN_JAVA),
        new Row("Part", "", "", "extra", "number", Diff.MISSING_IN_JAVA),
        new Row("Missing", "", "", "", "", Diff.NO_INTERFACE)).toString());
    ok(TsFile.compatible("string | number", "number"), "겹침");
    ok(!TsFile.compatible("string", "number | null"), "다름");
    ok(TsFile.compatible("Part[]", "Array<Part> | null"), "배열 꼴");

    // AI: 빈 설명 · 이름 짝
    List<Cls> classes = JavaDtoParser.parse("class Part { private String partNo; // 번호\n private String vndrCd; private String partNm; }");
    List<String> keys = TsAi.blankKeys(classes, TsAi.COMMENT_BATCH);
    eq(keys, List.of("Part.vndrCd", "Part.partNm"));
    String q = TsAi.commentQuestion(classes, keys);
    ok(q.contains("partNo: String  // 번호") && q.contains("\"Part.vndrCd\": \"\""), q);
    List<Cls> filled = TsAi.withComments(classes, Map.of("Part.vndrCd", "협력사 코드", "Part.partNo", "덮으면 안 됨"));
    eq(filled.get(0).fields().get(0).comment(), "번호");
    eq(filled.get(0).fields().get(1).comment(), "협력사 코드");
    eq(TsAi.renameKeys(rows), List.of("Part.partName"));
    ok(TsAi.renameQuestion(rows, TsAi.renameKeys(rows)).contains("TS 에만 있는 프로퍼티: partNm, extra"), "질문");
    List<Row> renamed = TsAi.applyRenames(rows, Map.of("Part.partName", "partNm", "Part.price", "extra"));
    eq(renamed.get(1), new Row("Part", "partName", "string", "partNm", "string", Diff.RENAMED));
    eq(renamed.size(), rows.size() - 1);

    // 이름 규칙
    eq(TsModel.naming("partNoURL", "SnakeCase"), "part_no_url");
    eq(TsModel.naming("partNo", "UpperCamelCase"), "PartNo");
    eq(TsModel.naming("partNo", "KebabCase"), "part-no");
    eq(TsModel.clean("/**\n * 부품 <b>번호</b>\n * @param x 무시\n */"), "부품 번호");

    // 예제: 모두 읽히고, 만든 TS 에 모르는 형식(any)이 없다(일부러 넣은 Object · Map<String, Object> 는 빼고)
    List<TsExamples.Example> examples = TsExamples.load();
    ok(examples.size() >= 75, "예제 수 " + examples.size());
    boolean print = args.length > 0 && args[0].equals("print");
    for (TsExamples.Example e : examples) {
      List<Cls> parsed;
      try {
        parsed = JavaDtoParser.parse(e.code());
      } catch (JavaDtoParser.ParseError err) {
        throw new AssertionError(e.title() + ": " + err.getMessage());
      }
      ok(!parsed.isEmpty(), e.title() + ": 클래스가 없습니다");
      ok(!e.desc().isBlank(), e.title() + ": 설명이 없습니다");
      for (Options o : List.of(Options.DEFAULT, with(TsGen.Optional.VALIDATION, true, true, CommentStyle.ABOVE, List.of("ViewModel", "Request")))) {
        TsGen.Output out = TsGen.render(parsed, o);
        eq(e.title() + " " + out.unknown(), e.title() + " []");
        eq(TsFile.scan(out.text()).size(), out.decls().size());
        for (Row r : TsFile.compare(out.text(), out.decls())) throw new AssertionError(e.title() + ": 자기 자신과 다름 " + r);
      }
      if (print) {
        System.out.println("// ==== " + e.group() + " / " + e.title());
        System.out.println(TsGen.render(parsed, Options.DEFAULT).text());
      }
    }
    if (!print) System.out.println("TsCheck 통과 (예제 " + examples.size() + "개)");
  }
}
