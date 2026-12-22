package local.bootservers.excel;

import local.bootservers.excel.ExcelSpec.Col;
import local.bootservers.excel.ExcelSpec.ColType;
import local.bootservers.excel.ExcelSpec.Download;
import local.bootservers.excel.ExcelSpec.Format;
import local.bootservers.excel.ExcelSpec.Mode;
import local.bootservers.excel.ExcelSpec.Output;
import local.bootservers.excel.ExcelSpec.Poi;
import local.bootservers.excel.ExcelSpec.Result;
import local.bootservers.excel.ExcelSpec.Sheet;
import local.bootservers.excel.ExcelSpec.Spec;
import local.bootservers.excel.ExcelSpec.Style;
import local.bootservers.excel.ExcelSpec.Upload;
import local.bootservers.excel.ExcelSpec.Width;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * 엑셀 작업대 점검: 예제 파일 모양, 「만들기」 옵션 조합이 모두 코드를 만드는지.
 * POI · Spring jar 폴더(-Dmoa.poi.lib 또는 환경값 MOA_POI_LIB)가 있으면 만든 코드 · 예제를 모두 컴파일하고 실제로 돌린다:
 * 다운로드는 만든 파일을 다시 읽어 헤더 · 값 · 병합 · 서식을, 업로드는 정상 · 에러 행을 넣은 파일로 정상 · 에러 건수와 셀 주소를 본다.
 */
public final class ExcelBenchCheck {

    private static final String POI_PROPERTY = "moa.poi.lib";
    private static final String POI_ENV = "MOA_POI_LIB";
    private static final String POI4_PROPERTY = "moa.poi.lib4";
    private static final String POI3_PROPERTY = "moa.poi.lib3";
    /** 예제를 쓰는 동안: 이 파일의 예제만 컴파일 · 실행하고 만들기 점검은 건너뛴다. */
    private static final String ONLY_PROPERTY = "moa.excel.only";
    private static int failures;

    public static void main(String[] args) throws Exception {
        examplesShape();
        String only = System.getProperty(ONLY_PROPERTY);
        List<ExcelExamples.Example> examples = only == null ? ExcelExamples.load()
                : ExcelExamples.parse(Files.readString(Path.of(only), StandardCharsets.UTF_8));
        if (only == null) {
            examplesContent(examples);
        }
        dtoParse();
        List<Spec> downloads = downloadSpecs();
        List<Spec> uploads = uploadSpecs();
        List<Spec> boths = bothSpecs();
        generatedShape(downloads, uploads);
        bothShape(boths);
        String lib = System.getProperty(POI_PROPERTY, System.getenv(POI_ENV));
        if (lib == null || lib.isBlank() || !Files.isDirectory(Path.of(lib))) {
            System.out.println("POI jar 폴더(" + POI_PROPERTY + " · " + POI_ENV + ")가 없어 컴파일 · 실행 점검은 건너뜀");
        } else if (ToolProvider.getSystemJavaCompiler() == null) {
            System.out.println("이 JDK 에 javac 가 없어 컴파일 · 실행 점검은 건너뜀");
        } else {
            List<Path> jars = new ArrayList<>();
            try (Stream<Path> s = Files.list(Path.of(lib))) {
                s.filter(p -> p.toString().endsWith(".jar")).sorted().forEach(jars::add);
            }
            if (only == null) {
                generatedRun(downloads, uploads, boths, jars, Poi.V5);
            }
            examplesRun(examples, jars);
        }
        if (only == null) {
            olderPoiRun(downloads, uploads, boths);
        }
        if (failures > 0) {
            System.out.println("ExcelBenchCheck 실패 " + failures + "건");
            System.exit(1);
        }
        System.out.println("ExcelBenchCheck 통과 (예제 " + examples.size() + "개, 옵션 조합 " + (downloads.size() + uploads.size() + boths.size()) + "개)");
    }

    static void check(boolean ok, String what) {
        if (!ok) {
            failures++;
            System.out.println("실패: " + what);
        }
    }

    // ---------------------------------------------------------------- 예제 파일

    private static void examplesShape() {
        List<ExcelExamples.Example> list = ExcelExamples.parse("""
                #! 부품
                public static class Part {}
                ## 다운로드
                ### 첫 예제
                > 설명 한 줄
                > 둘째 줄
                --- 준비 부품
                int extra;
                --- 코드
                import java.util.List;

                void a() {}
                --- 실행
                a();
                ### 프론트
                --- js
                axios.get('/x');
                """);
        check(list.size() == 2, "예제 두 개");
        ExcelExamples.Example a = list.get(0);
        check(a.description().equals("설명 한 줄 둘째 줄"), "설명 이어 붙임: " + a.description());
        check(a.prep().equals("public static class Part {}\n\nint extra;"), "준비 붙임: " + a.prep());
        check(a.code().startsWith("import java.util.List;") && !a.js(), "코드 영역");
        check(a.run().equals("a();"), "실행 영역");
        check(list.get(1).js() && list.get(1).run().isEmpty(), "js 예제");
        bad("### 그룹 없음\n--- 코드\nx", "그룹 없이");
        bad("## g\n### 코드 없음\n> d\n", "코드 영역 없음");
        bad("## g\n### 없는 준비\n--- 준비 없음\n--- 코드\nx", "없는 준비 블록");
        bad("## g\n### 두 번\n--- 코드\nx\n--- js\ny", "코드 두 번");
        bad("## g\n### js 실행\n--- js\nx\n--- 실행\ny", "js 에 실행");
        bad("## g\n### 앞 글\n떠도는 글\n--- 코드\nx", "영역 앞 글");
    }

    private static void bad(String text, String what) {
        try {
            ExcelExamples.parse(text);
            check(false, "틀린 모양을 받아들임: " + what);
        } catch (IllegalArgumentException expected) {
            // 예상한 거절
        }
    }

    private static void examplesContent(List<ExcelExamples.Example> examples) {
        check(examples.size() >= 300, "예제가 300개 이상: " + examples.size());
        Set<String> titles = new TreeSet<>();
        Set<String> groups = new LinkedHashSet<>();
        for (ExcelExamples.Example e : examples) {
            groups.add(e.group());
            check(titles.add(e.group() + " / " + e.title()), "같은 묶음에 같은 제목: " + e.title());
            check(!e.description().isBlank(), "설명 없음: " + e.title());
            check(!e.js() || e.prep().isEmpty(), "js 예제에 자바 준비 코드: " + e.title());
            for (String word : List.of("초급", "중급", "고급", "특급", "홍길동", "사과", "foo", "bar")) {
                check(!(e.title() + e.description() + e.code()).contains(word), "쓰지 않는 말 「" + word + "」: " + e.title());
            }
        }
        check(groups.size() >= 10, "묶음이 10개 이상: " + groups.size());
        check(examples.get(0).run().length() > 0 && !examples.get(0).js(), "첫 예제는 실행되는 자바 예제");
    }

    private static void dtoParse() {
        ExcelDto.Parsed p = ExcelDto.parse("""
                @Getter
                @Setter
                public class PartViewModel {
                    private static final long serialVersionUID = 1L;

                    /** 부품번호 */
                    private String partNo;
                    /**
                     * 부품명
                     * 화면 표시용
                     */
                    private String partNm;
                    @Schema(description = "수량")
                    private Integer qty;
                    @ApiModelProperty(value = "단가", required = true)
                    private BigDecimal unitPrice;
                    // 납기일
                    private LocalDate dueDate;
                    private java.util.Date regDt; // 등록일시
                    private boolean used;
                    private List<String> tags = new ArrayList<>();

                    public String getPartNo() {
                        String partNo = "x";
                        return partNo;
                    }

                    static class Inner {
                        private String notAField;
                    }
                }
                """);
        check(p.className().equals("PartViewModel"), "DTO 클래스 이름: " + p.className());
        List<String> got = new ArrayList<>();
        for (Col c : p.cols()) {
            got.add(c.field() + ":" + c.header() + ":" + c.type().name());
        }
        check(got.equals(List.of("partNo:부품번호:STRING", "partNm:부품명:STRING", "qty:수량:INT", "unitPrice:단가:MONEY", "dueDate:납기일:DATE",
                "regDt:등록일시:DATETIME", "used:used:YN", "tags:tags:STRING")), "DTO 필드 읽기: " + got);
        check(p.notes().size() == 3, "타입 바뀐 필드 안내(Date · boolean · List): " + p.notes());
        ExcelDto.Parsed r = ExcelDto.parse("public record VendorRow(String vendorCd, BigDecimal amount) {}");
        check(r.className().equals("VendorRow") && r.cols().size() == 2 && r.cols().get(1).type() == ColType.MONEY, "record 읽기: " + r.cols());
        check(ExcelDto.parse("아무 글").cols().isEmpty(), "자바 아닌 글은 빈 결과");
    }

    // ---------------------------------------------------------------- 옵션 조합

    static List<Col> partCols(boolean groups, boolean merge) {
        return List.of(
                new Col("carType", "차종", ColType.STRING, "", false, 10, false, false, merge),
                new Col("partNo", "부품번호", ColType.STRING, "", true, 20, false, true, false),
                new Col("partNm", "부품명", ColType.STRING, "", true, 30, false, false, false),
                new Col("qty", "수량", ColType.INT, "", false, 0, false, false, false),
                new Col("weight", "중량(g)", ColType.LONG, "", false, 0, false, false, false),
                new Col("unitPrice", "단가", ColType.MONEY, groups ? "금액" : "", false, 0, false, false, false),
                new Col("rate", "환율", ColType.DECIMAL, groups ? "금액" : "", false, 0, false, false, false),
                new Col("lossRate", "손실률", ColType.PERCENT, "", false, 0, false, false, false),
                new Col("dueDate", "납기일", ColType.DATE, "", false, 0, false, false, false),
                new Col("regDt", "등록일시", ColType.DATETIME, "", false, 0, false, false, false),
                new Col("useYn", "사용여부", ColType.YN, "", true, 0, false, false, false),
                new Col("status", "상태", ColType.STRING, "", false, 0, true, false, false));
    }

    static List<Col> vendorCols() {
        return List.of(
                new Col("vendorCd", "협력사코드", ColType.STRING, "", true, 10, false, true, false),
                new Col("vendorNm", "협력사명", ColType.STRING, "", true, 0, false, false, false),
                new Col("grade", "등급", ColType.STRING, "", false, 0, true, false, false),
                new Col("amount", "거래금액", ColType.MONEY, "", false, 0, false, false, false));
    }

    static Sheet part(boolean groups, boolean merge) {
        return new Sheet("부품", "Part", partCols(groups, merge));
    }

    static Sheet vendor() {
        return new Sheet("협력사", "Vendor", vendorCols());
    }

    static Spec down(List<Sheet> sheets, Download d) {
        return new Spec(Mode.DOWNLOAD, Style.PLAIN, sheets, d, null, true, true, false, false, "");
    }

    private static List<Spec> downloadSpecs() {
        List<Spec> out = new ArrayList<>();
        for (Format f : Format.values()) {
            for (Output o : Output.values()) {
                out.add(down(List.of(part(false, false)), new Download(f, o, "부품목록", 100, true, true, true, Width.CHARS, true, false, "", true, false)));
            }
        }
        out.add(down(List.of(part(true, true)), new Download(Format.XSSF, Output.RESPONSE, "부품 목록", 100, false, false, false, Width.AUTO, false, false, "", true, false)));
        out.add(down(List.of(part(true, false)), new Download(Format.SXSSF, Output.RESPONSE, "부품목록", 50, true, true, true, Width.AUTO, true, true, "", true, false)));
        out.add(down(List.of(part(false, true)), new Download(Format.SXSSF, Output.FILE, "부품목록", 10, true, false, true, Width.NONE, true, true, "carType", true, false)));
        out.add(down(List.of(part(false, false)), new Download(Format.XSSF, Output.RESPONSE_ENTITY, "차종별", 100, true, true, false, Width.CHARS, false, false, "carType", true, false)));
        out.add(down(List.of(part(false, false), vendor()), new Download(Format.XSSF, Output.RESPONSE, "부품_협력사", 100, true, true, true, Width.CHARS, true, false, "", true, false)));
        out.add(down(List.of(part(true, true), vendor()), new Download(Format.SXSSF, Output.RESPONSE_ENTITY, "부품_협력사", 100, true, true, true, Width.CHARS, true, true, "", true, false)));
        out.add(down(List.of(new Sheet("숫자 먼저", "Amount", List.of(new Col("amount", "금액", ColType.MONEY, "", false, 0, false, false, false),
                new Col("memo", "비고", ColType.STRING, "", false, 0, false, false, false)))),
                new Download(Format.XSSF, Output.FILE, "금액", 100, true, false, false, Width.CHARS, true, false, "", true, false)));
        return out;
    }

    private static List<Spec> uploadSpecs() {
        List<Spec> out = new ArrayList<>();
        for (Result r : Result.values()) {
            out.add(new Spec(Mode.UPLOAD, Style.PLAIN, List.of(part(false, false)), null, new Upload(1, true, true, 1000, 1000, 10, r, false, false), true, true, false, false, ""));
            out.add(new Spec(Mode.UPLOAD, Style.PLAIN, List.of(part(false, false), vendor()), null, new Upload(2, true, true, 0, 0, 0, r, false, false), true, true, false, false, ""));
        }
        out.add(new Spec(Mode.UPLOAD, Style.PLAIN, List.of(part(false, false)), null, new Upload(1, false, false, 3, 0, 0, Result.SPLIT, false, false), true, true, false, false, "/api/part/v2"));
        out.add(new Spec(Mode.UPLOAD, Style.PLAIN, List.of(part(false, false)), null, new Upload(3, true, true, 0, 2, 0, Result.ERRORS_ONLY, false, false), true, true, false, false, ""));
        out.add(new Spec(Mode.UPLOAD, Style.PLAIN, List.of(part(false, false)), null, new Upload(1, true, true, 1000, 1000, 10, Result.MARKED_FILE, false, true), true, true, false, false, ""));
        out.add(new Spec(Mode.UPLOAD, Style.PLAIN, List.of(part(false, false), vendor()), null, new Upload(2, true, false, 0, 0, 0, Result.PARTIAL, false, true), true, true, false, false, ""));
        // 대용량 읽기: 통째로 읽을 때와 같은 결과여야 한다
        out.add(new Spec(Mode.UPLOAD, Style.PLAIN, List.of(part(false, false)), null, new Upload(1, true, true, 1000, 1000, 10, Result.SPLIT, false, false, true), true, true, false, false, ""));
        out.add(new Spec(Mode.UPLOAD, Style.PLAIN, List.of(part(false, false)), null, new Upload(1, true, false, 0, 0, 0, Result.ERRORS_ONLY, false, true, true), true, true, false, false, ""));
        out.add(new Spec(Mode.UPLOAD, Style.PLAIN, List.of(part(false, false), vendor()), null, new Upload(2, false, true, 0, 0, 0, Result.PARTIAL, false, true, true), true, true, false, false, ""));
        out.add(new Spec(Mode.UPLOAD, Style.PLAIN, List.of(part(false, false)), null, new Upload(1, false, false, 3, 0, 0, Result.SPLIT, false, false, true), true, true, false, false, ""));
        out.add(new Spec(Mode.UPLOAD, Style.PLAIN, List.of(part(false, false)), null, new Upload(3, true, true, 0, 2, 0, Result.ERRORS_ONLY, false, false, true), true, true, false, false, ""));
        return out;
    }

    static Sheet bom() {
        return new Sheet("BOM", "BomItem", List.of(
                new Col("partNo", "부품번호", ColType.STRING, "", true, 20, false, false, false),
                new Col("childNo", "자품번호", ColType.STRING, "", true, 20, false, false, false),
                new Col("qty", "소요량", ColType.INT, "", true, 0, false, false, false)));
    }

    static Sheet crossPart() {
        return new Sheet("부품", "Part", List.of(
                new Col("partNo", "부품번호", ColType.STRING, "", true, 20, false, true, false),
                new Col("partNm", "부품명", ColType.STRING, "", true, 30, false, false, false),
                new Col("useYn", "사용여부", ColType.YN, "", false, 0, false, false, false)));
    }

    static Spec both(Style style, List<Sheet> sheets, Format f, Output o, Result r, boolean cross) {
        return new Spec(Mode.BOTH, style, sheets, new Download(f, o, "부품목록", 100, true, true, true, Width.CHARS, false, false, "", true, true),
                new Upload(1, true, true, 1000, 1000, 10, r, cross, false), true, true, true, true, "");
    }

    /** 통합(다운로드 + 업로드) · 공통 ExcelUtil · 어노테이션: 내려받은 파일을 다시 올리는 흐름으로 돌린다. */
    private static List<Spec> bothSpecs() {
        List<Spec> out = new ArrayList<>();
        Output[] outputs = {Output.RESPONSE, Output.RESPONSE_ENTITY, Output.FILE, Output.RESPONSE};
        Result[] results = Result.values();
        for (int i = 0; i < results.length; i++) {
            out.add(both(Style.PLAIN, List.of(part(false, false)), Format.XSSF, outputs[i], results[i], false));
            out.add(both(Style.UTIL, i % 2 == 0 ? List.of(part(false, false)) : List.of(part(false, false), vendor()),
                    i == 2 ? Format.SXSSF : Format.XSSF, outputs[(i + 1) % outputs.length], results[i], false));
            out.add(both(Style.ANNOTATION, i % 2 == 1 ? List.of(part(false, false)) : List.of(part(false, false), vendor()),
                    Format.XSSF, outputs[(i + 2) % outputs.length], results[i], false));
        }
        out.add(both(Style.PLAIN, List.of(crossPart(), bom()), Format.SXSSF, Output.RESPONSE_ENTITY, Result.SPLIT, true));
        out.add(both(Style.PLAIN, List.of(part(false, false), vendor()), Format.XSSF, Output.FILE, Result.PARTIAL, false));
        for (boolean cross : new boolean[]{false, true}) {
            List<Sheet> sheets = cross ? List.of(crossPart(), bom()) : List.of(part(false, false));
            Spec base = both(Style.PLAIN, sheets, Format.SXSSF, Output.RESPONSE, Result.SPLIT, cross);
            out.add(new Spec(Mode.BOTH, Style.PLAIN, sheets, base.down(), new Upload(1, true, true, 1000, 1000, 10, Result.SPLIT, cross, true, true), true, true, true, true, ""));
        }
        return out;
    }

    private static void bothShape(List<Spec> boths) {
        for (Spec s : boths) {
            List<String> names = new ArrayList<>();
            for (ExcelGen.GenFile f : ExcelGen.generate(s)) {
                names.add(f.name());
            }
            String base = s.sheets().get(0).dto();
            check(names.contains(base + "ExcelController.java") && names.contains(base + "Service.java") && names.contains(base + "Mapper.java")
                    && names.contains(ExcelGen.lower(base) + "Excel.js"), "통합 파일: " + names);
            check(names.contains("ExcelUtil.java") == (s.style() != Style.PLAIN), "공통 ExcelUtil 은 그 방식만: " + names);
            check(names.contains("ExcelColumn.java") == (s.style() == Style.ANNOTATION), "어노테이션 파일은 그 방식만: " + names);
            check(names.contains(base + "Excel.java") == (s.style() == Style.PLAIN) && names.contains(base + "Upload.java") == (s.style() == Style.PLAIN),
                    "DTO 마다 클래스 방식만 Excel · Upload 클래스: " + names);
        }
        // 끈 항목은 코드에서 빠진다
        Spec full = both(Style.PLAIN, List.of(part(false, false)), Format.XSSF, Output.RESPONSE, Result.SPLIT, false);
        Spec noList = new Spec(Mode.BOTH, Style.PLAIN, full.sheets(), new Download(Format.XSSF, Output.RESPONSE, "부품", 100, true, true, true, Width.CHARS,
                false, false, "", false, true), full.up(), true, false, false, false, "");
        String controller = text(noList, "PartExcelController.java");
        check(!controller.contains("\"/excel\")") && controller.contains("/excel/template") && controller.contains("/excel/check"), "목록 다운로드를 끄면 엔드포인트 없음");
        check(!text(noList, "PartExcel.java").contains("FILE_NAME"), "목록 다운로드를 끄면 download 없음");
        Spec noTemplate = new Spec(Mode.BOTH, Style.UTIL, full.sheets(), new Download(Format.XSSF, Output.RESPONSE, "부품", 100, true, true, true, Width.CHARS,
                false, false, "", true, false), full.up(), true, false, false, true, "");
        check(!text(noTemplate, "PartExcelController.java").contains("template") && !text(noTemplate, "partExcel.js").contains("Template"), "빈 양식을 끄면 엔드포인트 · axios 없음");
        Spec downOnly = new Spec(Mode.DOWNLOAD, Style.UTIL, full.sheets(), full.down(), null, true, false, true, false, "");
        String cols = text(downOnly, "PartExcelColumns.java");
        check(!cols.contains(".required()") && !cols.contains(".code("), "다운로드만이면 업로드 룰 없음");
        check(!text(downOnly, "PartService.java").contains("save"), "다운로드만이면 저장 서비스 없음");
        // 틀린 조합은 문장으로 거절
        refuse(new Spec(Mode.BOTH, Style.PLAIN, full.sheets(), new Download(Format.XSSF, Output.RESPONSE, "부품", 100, true, true, true, Width.CHARS,
                false, false, "", false, false), full.up(), true, false, false, false, ""), "목록 · 양식 둘 다 끔");
        refuse(both(Style.PLAIN, List.of(part(false, false)), Format.CSV, Output.RESPONSE, Result.SPLIT, false), "통합 CSV");
        refuse(both(Style.PLAIN, List.of(part(false, false), vendor()), Format.XSSF, Output.RESPONSE, Result.SPLIT, true), "대조할 필드 없음");
        refuse(both(Style.UTIL, List.of(crossPart(), bom()), Format.XSSF, Output.RESPONSE, Result.SPLIT, true), "공통 방식 시트 대조");
        refuse(new Spec(Mode.DOWNLOAD, Style.ANNOTATION, List.of(part(true, false)), full.down(), null, true, true, false, false, ""), "공통 방식 두 줄 헤더");
    }

    private static String text(Spec s, String name) {
        for (ExcelGen.GenFile f : ExcelGen.generate(s)) {
            if (f.name().equals(name)) {
                return f.text();
            }
        }
        check(false, "파일 없음: " + name);
        return "";
    }

    private static void generatedShape(List<Spec> downloads, List<Spec> uploads) {
        for (Spec s : downloads) {
            List<ExcelGen.GenFile> files = ExcelGen.generate(s);
            String main = files.get(0).text();
            check(files.size() == 2 + s.sheets().size(), "다운로드 파일 수: " + files);
            Download d = s.down();
            if (d.format() == Format.CSV) {
                check(!main.contains("org.apache.poi"), "CSV 에 POI 없음");
            } else {
                check(main.contains(d.format() == Format.SXSSF ? "new SXSSFWorkbook(WINDOW_ROWS)" : "new XSSFWorkbook()"), "워크북 종류");
                check(main.contains("wb.dispose()") == (d.format() == Format.SXSSF), "SXSSF 만 dispose");
                check(main.contains("createFreezePane") == d.freeze(), "틀 고정 옵션대로");
                check(main.contains("setAutoFilter") == d.filter(), "필터 옵션대로");
                check(main.contains("autoSizeColumn") == (d.width() == Width.AUTO), "autoSizeColumn 옵션대로");
                check(main.contains("BorderStyle") == d.headerStyle(), "테두리 옵션대로");
                check(main.contains("MAX_SHEET_ROWS") == d.overflow(), "다음 시트 옵션대로");
            }
        }
        for (Spec s : uploads) {
            String main = ExcelGen.generate(s).get(0).text();
            check(main.contains("writeMarked") == (s.up().result() == Result.MARKED_FILE), "에러 표시 파일 옵션대로");
            check(main.contains("headerMatches") == s.up().headerCheck(), "헤더 확인 옵션대로");
            check(main.contains("MAX_ROWS") == (s.up().maxRows() > 0), "최대 행 옵션대로");
            check(main.contains("withNextSheets") == s.up().nextSheets(), "이어진 시트 옵션대로");
            check(main.contains("SheetRows") == s.up().streaming() && main.contains("WorkbookFactory") != s.up().streaming(), "대용량 읽기 옵션대로");
        }
        // 다운로드 「다음 시트」 와 업로드 「이어진 시트」 는 같은 시트 이름 규칙(31자 안으로 자르고 _번호)
        Spec pair = new Spec(Mode.BOTH, Style.PLAIN, List.of(part(false, false)),
                new Download(Format.XSSF, Output.RESPONSE, "부품목록", 100, true, true, true, Width.CHARS, false, true, "", true, true),
                new Upload(1, true, true, 0, 0, 0, Result.SPLIT, false, true), true, true, true, false, "");
        String rule = nextRule(text(pair, "PartExcel.java"));
        check(!rule.isEmpty() && rule.equals(nextRule(text(pair, "PartUpload.java"))), "다음 시트 이름 규칙이 다운로드 · 업로드 같음");
        poiShape(downloads, uploads);
        // 고른 타입만 helper 가 들어간다
        Spec small = down(List.of(new Sheet("부품", "Part", List.of(new Col("partNo", "부품번호", ColType.STRING, "", false, 0, false, false, false)))),
                new Download(Format.XSSF, Output.RESPONSE, "부품", 100, true, true, true, Width.CHARS, true, false, "", true, false));
        String smallText = ExcelGen.generate(small).get(0).text();
        check(!smallText.contains("dateTime(") && !smallText.contains("number(") && !smallText.contains("SUM("), "안 고른 helper 없음");
        Spec smallUp = new Spec(Mode.UPLOAD, Style.PLAIN, small.sheets(), null, new Upload(1, false, false, 0, 0, 0, Result.ERRORS_ONLY, false, false), false, false, false, false, "");
        String upText = ExcelGen.generate(smallUp).get(0).text();
        check(!upText.contains("import java.time.LocalDate;") && !upText.contains("decimal(") && !upText.contains("java.util.Set"), "업로드도 안 고른 helper 없음");
        check(ExcelGen.generate(smallUp).size() == 1, "컨트롤러 · DTO 안 고르면 파일 하나");
        // 틀린 옵션은 문장으로 거절
        refuse(new Spec(Mode.DOWNLOAD, Style.PLAIN, List.of(), small.down(), null, false, false, false, false, ""), "시트 없음");
        refuse(down(List.of(part(false, false), vendor()), new Download(Format.CSV, Output.RESPONSE, "x", 100, true, true, true, Width.CHARS, true, false, "", true, false)), "CSV 여러 시트");
        refuse(down(List.of(part(false, false)), new Download(Format.XSSF, Output.RESPONSE, "x", 100, true, true, true, Width.CHARS, true, false, "nope", true, false)), "없는 나눌 필드");
        refuse(down(List.of(new Sheet("a", "part", partCols(false, false))), small.down()), "소문자 DTO");
        refuse(down(List.of(new Sheet("a", "Part", List.of(new Col("PartNo", "x", ColType.STRING, "", false, 0, false, false, false)))), small.down()), "대문자 필드");
        refuse(down(List.of(new Sheet("a", "Part", List.of(new Col("partNo", " ", ColType.STRING, "", false, 0, false, false, false)))), small.down()), "빈 헤더");
        refuse(down(List.of(part(false, false), new Sheet("부품", "Vendor", vendorCols())), small.down()), "시트 이름 겹침");
        refuse(new Spec(Mode.UPLOAD, Style.PLAIN, small.sheets(), null, new Upload(0, false, false, 0, 0, 0, Result.SPLIT, false, false), false, false, false, false, ""), "헤더 행 0");
        check(ExcelGen.constant("PartItem").equals("PART_ITEM") && ExcelGen.column(0).equals("A") && ExcelGen.column(26).equals("AA")
                && ExcelGen.column(701).equals("ZZ") && ExcelGen.column(702).equals("AAA"), "이름 · 컬럼 문자");
        check(ExcelGen.quote("a\"b\\c\n").equals("\"a\\\"b\\\\c\\n\""), "문자열 따옴표");
    }

    private static String nextRule(String code) {
        int at = code.indexOf("private static String nextSheetName(");
        return at < 0 ? "" : code.substring(at, code.indexOf("\n    }\n", at));
    }

    /** POI 판: 5.x 는 예전 그대로, 4.x · 3.17 은 Java 8 문법 · javax.servlet, 3.17 은 3.17 에 있는 API 만. */
    private static void poiShape(List<Spec> downloads, List<Spec> uploads) {
        String[] java9 = {"record ", "List.of(", "Set.of(", ".strip()", ".isBlank()", " -> {", "yield ", "case STRING ->", "jakarta.", ", StandardCharsets.UTF_8).replace("};
        List<Spec> all = new ArrayList<>(downloads);
        all.addAll(uploads);
        for (Spec s : all) {
            for (Poi poi : new Poi[]{Poi.V4, Poi.V3}) {
                for (ExcelGen.GenFile f : ExcelGen.generate(withPoi(s, poi))) {
                    if (!f.name().endsWith(".java")) {
                        continue;
                    }
                    for (String bad : java9) {
                        check(!f.text().contains(bad), poi + " 에 Java 8 에 없는 「" + bad + "」: " + f.name());
                    }
                    if (poi == Poi.V3) {
                        check(!f.text().contains("getLocalDateTimeCellValue") && !f.text().contains("getCellType()"),
                                "3.17 에 없는 날짜 API: " + f.name());
                    }
                }
            }
        }
        Spec util = both(Style.UTIL, List.of(part(false, false)), Format.XSSF, Output.RESPONSE, Result.SPLIT, false);
        refuse(withPoi(util, Poi.V4), "공통 방식 POI 4");
        refuse(new Spec(Mode.BOTH, Style.UTIL, util.sheets(), util.down(), new Upload(1, true, true, 0, 0, 0, Result.SPLIT, false, false, true), true, true, true, true, ""), "공통 방식 대용량 읽기");
        refuse(new Spec(Mode.UPLOAD, Style.PLAIN, util.sheets(), null, new Upload(1, true, true, 0, 0, 0, Result.MARKED_FILE, false, false, true), true, true, false, false, ""), "대용량 읽기 에러 표시 파일");
        refuse(withPoi(both(Style.ANNOTATION, List.of(part(false, false)), Format.XSSF, Output.RESPONSE, Result.SPLIT, false), Poi.V3), "어노테이션 방식 POI 3.17");
        refuse(new Spec(Mode.BOTH, Style.UTIL, util.sheets(), util.down(), new Upload(1, true, true, 0, 0, 0, Result.SPLIT, false, true), true, true, true, true, ""), "공통 방식 이어진 시트");
    }

    static Spec withPoi(Spec s, Poi poi) {
        return new Spec(s.mode(), s.style(), s.sheets(), s.down(), s.up(), s.controller(), s.dto(), s.service(), s.front(), s.basePath(), poi);
    }

    private static void refuse(Spec s, String what) {
        try {
            ExcelGen.generate(s);
            check(false, "틀린 옵션을 받아들임: " + what);
        } catch (IllegalArgumentException expected) {
            check(!expected.getMessage().isBlank(), "거절 문장: " + what);
        }
    }

    // ---------------------------------------------------------------- 만든 코드 컴파일 · 실행

    private static String stub(Spec spec, String base) {
        StringBuilder b = new StringBuilder("import java.util.ArrayList;\nimport java.util.Arrays;\nimport java.util.HashSet;\nimport java.util.List;\nimport java.util.Set;\n\npublic class " + base + "Service {\n");
        for (String m : ExcelGen.serviceMethods(spec)) {
            // Java 8 로 만든 코드와도 같이 컴파일되게 Java 8 문법만 쓴다
            String body = m.startsWith("void") ? "{ saved += rows.size(); }" : m.startsWith("Set") ? (m.contains("Grade") ? "{ return new HashSet<>(Arrays.asList(\"A\", \"B\")); }" : "{ return new HashSet<>(Arrays.asList(\"ACTIVE\", \"STOP\")); }") : "{ return new ArrayList<>(); }";
            b.append("    public ").append(m).append(' ').append(body).append('\n');
        }
        return b.append("    public int saved;\n}\n").toString();
    }

    /**
     * POI 4.x · 3.17 jar 폴더(-Dmoa.poi.lib4 · -Dmoa.poi.lib3, Spring 5 · javax.servlet 과 함께)가 있으면
     * 기본 방식 조합을 그 판으로 만들어 Java 8(--release 8)로 컴파일하고 그 판의 POI 로 돌린다.
     */
    private static void olderPoiRun(List<Spec> downloads, List<Spec> uploads, List<Spec> boths) throws Exception {
        String[][] libs = {{POI4_PROPERTY, Poi.V4.name()}, {POI3_PROPERTY, Poi.V3.name()}};
        for (String[] lib : libs) {
            String dir = System.getProperty(lib[0]);
            if (dir == null || dir.isBlank() || !Files.isDirectory(Path.of(dir)) || ToolProvider.getSystemJavaCompiler() == null) {
                System.out.println(lib[1] + " jar 폴더(" + lib[0] + ")가 없어 그 판 컴파일 · 실행 점검은 건너뜀");
                continue;
            }
            List<Path> jars = new ArrayList<>();
            try (Stream<Path> s = Files.list(Path.of(dir))) {
                s.filter(p -> p.toString().endsWith(".jar")).sorted().forEach(jars::add);
            }
            generatedRun(downloads, uploads, boths, jars, Poi.valueOf(lib[1]));
        }
    }

    /** 3.17 에는 LocalDate · LocalDateTime 셀 API 가 없고 셀 종류 · 테두리 · 채우기는 ...Enum() 으로 읽는다: 실행용 코드만 그 판에 맞춘다. */
    private static String runner(String text, Poi poi) {
        if (poi != Poi.V3) {
            return text;
        }
        return text.replace(".getCellType()", ".getCellTypeEnum()").replace(".getBorderTop()", ".getBorderTopEnum()").replace(".getFillPattern()", ".getFillPatternEnum()")
                .replace(".getLocalDateTimeCellValue()", ".getDateCellValue().toInstant().atZone(java.time.ZoneId.systemDefault()).toLocalDateTime()")
                .replaceAll("(instanceof LocalDate d\\) \\{\\s+cell\\.setCellValue\\()d\\);", "$1java.util.Date.from(d.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant()));")
                .replaceAll("(instanceof LocalDateTime d\\) \\{\\s+cell\\.setCellValue\\()d\\);", "$1java.util.Date.from(d.atZone(java.time.ZoneId.systemDefault()).toInstant()));");
    }

    private static List<Spec> plainWith(List<Spec> specs, Poi poi) {
        List<Spec> out = new ArrayList<>();
        for (Spec s : specs) {
            if (poi == Poi.V5 || s.style() == Style.PLAIN) {
                out.add(withPoi(s, poi));
            }
        }
        return out;
    }

    private static void generatedRun(List<Spec> allDownloads, List<Spec> allUploads, List<Spec> allBoths, List<Path> jars, Poi poi) throws Exception {
        List<Spec> downloads = plainWith(allDownloads, poi);
        List<Spec> uploads = plainWith(allUploads, poi);
        List<Spec> boths = plainWith(allBoths, poi);
        Path root = Files.createTempDirectory("excel-gen");
        List<String> runners = new ArrayList<>();
        int n = 0;
        for (Spec s : downloads) {
            String pkg = "g" + n++;
            writeAll(root, pkg, s);
            Files.writeString(root.resolve(pkg).resolve("Run.java"), runner("package " + pkg + ";\n" + GenRuns.download(s), poi), StandardCharsets.UTF_8);
            runners.add(pkg + ".Run");
        }
        for (Spec s : uploads) {
            String pkg = "g" + n++;
            writeAll(root, pkg, s);
            Files.writeString(root.resolve(pkg).resolve("Run.java"), runner("package " + pkg + ";\n" + GenRuns.upload(s), poi), StandardCharsets.UTF_8);
            runners.add(pkg + ".Run");
        }
        for (Spec s : boths) {
            String pkg = "g" + n++;
            writeAll(root, pkg, s);
            int required = 0;
            for (int i = 0; i < s.sheets().get(0).cols().size(); i++) {
                if (s.sheets().get(0).cols().get(i).required()) {
                    required = i;
                    break;
                }
            }
            StringBuilder dtos = new StringBuilder();
            StringBuilder sheets = new StringBuilder();
            for (Sheet sh : s.sheets()) {
                dtos.append(dtos.isEmpty() ? "" : ", ").append('"').append(sh.dto()).append('"');
                sheets.append(sheets.isEmpty() ? "" : ", ").append('"').append(sh.name()).append('"');
            }
            String run = GenRuns.ROUNDTRIP.replace("@PKG@", pkg).replace("@BASE@", s.sheets().get(0).dto()).replace("@DTOS@", dtos)
                    .replace("@SHEETS@", sheets).replace("@RESULT@", s.up().result().name()).replace("@FILE@", String.valueOf(s.down().output() == Output.FILE))
                    .replace("@REQ@", String.valueOf(required)).replace("@CROSS@", String.valueOf(s.up().crossCheck()));
            Files.writeString(root.resolve(pkg).resolve("Run.java"), runner("package " + pkg + ";\n" + run, poi), StandardCharsets.UTF_8);
            Path js = root.resolve(pkg).resolve(ExcelGen.lower(s.sheets().get(0).dto()) + "Excel.js");
            nodeCheck(js);
            runners.add(pkg + ".Run");
        }
        annotationStubs(root, jars);
        String what = "만든 코드(" + poi + ")";
        if (poi.java8() && !compile(root, root.resolve("out8"), jars, what + " Java 8", true)) {
            return;
        }
        Files.writeString(root.resolve("GenCheck.java"), GenRuns.SUPPORT, StandardCharsets.UTF_8);
        Path out = root.resolve("out");
        if (!compile(root, out, jars, what, false)) {
            return;
        }
        runAll(out, jars, runners, what);
    }

    private static void writeAll(Path root, String pkg, Spec s) throws IOException {
        Path dir = Files.createDirectories(root.resolve(pkg));
        for (ExcelGen.GenFile f : ExcelGen.generate(s)) {
            String text = f.name().endsWith(".java") ? "package " + pkg + ";\n\n" + f.text() : f.text();
            Files.writeString(dir.resolve(f.name()), text, StandardCharsets.UTF_8);
        }
        if (!s.service()) {
            Files.writeString(dir.resolve(s.sheets().get(0).dto() + "Service.java"), "package " + pkg + ";\n\n" + stub(s, s.sheets().get(0).dto()), StandardCharsets.UTF_8);
        }
    }

    /** 만든 axios 파일을 node --check 로 문법만 본다(node 가 없으면 건너뜀). */
    private static void nodeCheck(Path js) throws IOException, InterruptedException {
        Path module = js.resolveSibling(js.getFileName().toString().replace(".js", ".mjs"));
        Files.copy(js, module);
        Process p;
        try {
            p = new ProcessBuilder("node", "--check", module.toString()).redirectErrorStream(true).start();
        } catch (IOException noNode) {
            return;
        }
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        check(p.waitFor() == 0, "axios 파일 문법 " + js.getFileName() + ": " + out);
        Files.delete(module);
    }

    /** 서비스 · 매퍼가 쓰는 어노테이션 jar(spring-context · spring-tx · mybatis)가 없으면 빈 어노테이션을 둔다. */
    private static void annotationStubs(Path root, List<Path> jars) throws IOException {
        String[][] stubs = {{"spring-context", "org.springframework.stereotype", "Service"},
                {"spring-tx", "org.springframework.transaction.annotation", "Transactional"},
                {"mybatis", "org.apache.ibatis.annotations", "Mapper"}};
        for (String[] stub : stubs) {
            boolean found = false;
            for (Path j : jars) {
                found |= j.getFileName().toString().startsWith(stub[0] + "-");
            }
            if (!found) {
                Path dir = Files.createDirectories(root.resolve(stub[1].replace('.', '/')));
                Files.writeString(dir.resolve(stub[2] + ".java"), "package " + stub[1] + ";\n\npublic @interface " + stub[2] + " {\n}\n", StandardCharsets.UTF_8);
            }
        }
    }

    /** java8 이면 실행용 Run.java 를 빼고 만든 코드만 --release 8 로 컴파일한다. */
    private static boolean compile(Path root, Path out, List<Path> jars, String what, boolean java8) throws IOException {
        Files.createDirectories(out);
        List<String> args = new ArrayList<>(List.of("-encoding", "UTF-8", "-proc:none", "-nowarn", "-d", out.toString(), "-cp", cp(jars, null)));
        if (java8) {
            args.addAll(List.of("--release", "8"));
        }
        try (Stream<Path> s = Files.walk(root)) {
            s.filter(p -> p.toString().endsWith(".java") && !(java8 && p.getFileName().toString().equals("Run.java"))).forEach(p -> args.add(p.toString()));
        }
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        int code = javac.run(null, err, err, args.toArray(String[]::new));
        if (code != 0) {
            String text = err.toString(StandardCharsets.UTF_8);
            check(false, what + " 컴파일 실패:\n" + (text.length() > 20000 ? text.substring(0, 20000) : text));
            return false;
        }
        return true;
    }

    private static String cp(List<Path> jars, Path extra) {
        StringBuilder b = new StringBuilder();
        for (Path j : jars) {
            b.append(b.isEmpty() ? "" : File.pathSeparator).append(j);
        }
        if (extra != null) {
            b.append(File.pathSeparator).append(extra);
        }
        return b.toString();
    }

    private static void runAll(Path out, List<Path> jars, List<String> classes, String what) throws Exception {
        List<URL> urls = new ArrayList<>();
        urls.add(out.toUri().toURL());
        for (Path j : jars) {
            urls.add(j.toUri().toURL());
        }
        PrintStream original = System.out;
        try (URLClassLoader loader = new URLClassLoader(urls.toArray(URL[]::new), ClassLoader.getPlatformClassLoader())) {
            for (String cls : classes) {
                ByteArrayOutputStream captured = new ByteArrayOutputStream();
                System.setOut(new PrintStream(captured, true, StandardCharsets.UTF_8));
                try {
                    Method m = loader.loadClass(cls).getMethod("main", String[].class);
                    m.invoke(null, (Object) new String[0]);
                } catch (InvocationTargetException e) {
                    Throwable t = e.getCause();
                    System.setOut(original);
                    check(false, what + " 실행 실패 " + cls + ": " + t + " " + firstFrames(t) + "\n" + captured.toString(StandardCharsets.UTF_8));
                } finally {
                    System.setOut(original);
                }
            }
        }
    }

    private static String firstFrames(Throwable t) {
        StringBuilder b = new StringBuilder();
        StackTraceElement[] st = t.getStackTrace();
        for (int i = 0; i < Math.min(4, st.length); i++) {
            b.append(" at ").append(st[i]);
        }
        return b.toString();
    }

    // ---------------------------------------------------------------- 예제 컴파일 · 실행

    private static final Pattern IMPORT = Pattern.compile("(?m)^import\\s+[\\w.*]+\\s*;\\s*$");

    /** 예제 하나를 클래스 하나로 감싼다: 준비 · 코드 · 실행의 import 를 맨 위로, 준비 · 코드는 멤버로, 실행은 run() 안에. */
    static String wrap(String pkg, String cls, ExcelExamples.Example e) {
        Set<String> imports = new TreeSet<>();
        String prep = takeImports(e.prep(), imports);
        String code = takeImports(e.code(), imports);
        String run = takeImports(e.run(), imports);
        StringBuilder b = new StringBuilder("package " + pkg + ";\n\n");
        for (String i : imports) {
            b.append(i).append('\n');
        }
        b.append("\n@SuppressWarnings(\"all\")\npublic class ").append(cls).append(" {\n");
        b.append(prep).append("\n\n").append(code).append("\n\n");
        b.append("    public void run() throws Exception {\n").append(run).append("\n    }\n\n");
        b.append("    public static void main(String[] args) throws Exception {\n        new ").append(cls).append("().run();\n    }\n}\n");
        return b.toString();
    }

    private static String takeImports(String text, Set<String> imports) {
        Matcher m = IMPORT.matcher(text);
        while (m.find()) {
            imports.add(m.group().strip());
        }
        return m.replaceAll("");
    }

    private static void examplesRun(List<ExcelExamples.Example> examples, List<Path> jars) throws Exception {
        Path root = Files.createTempDirectory("excel-ex");
        Path src = Files.createDirectories(root.resolve("ex"));
        List<String> classes = new ArrayList<>();
        int runnable = 0;
        for (int i = 0; i < examples.size(); i++) {
            ExcelExamples.Example e = examples.get(i);
            if (e.js()) {
                continue;
            }
            String cls = "Ex" + e.line();
            Files.writeString(src.resolve(cls + ".java"), wrap("ex", cls, e), StandardCharsets.UTF_8);
            if (!e.run().isEmpty()) {
                classes.add("ex." + cls);
                runnable++;
            }
        }
        annotationStubs(src, jars);
        Path out = root.resolve("out");
        if (!compile(src, out, jars, "예제", false)) {
            System.out.println("예제 소스: " + src);
            return;
        }
        int java = 0;
        for (ExcelExamples.Example e : examples) {
            java += e.js() ? 0 : 1;
        }
        check(runnable * 10 >= java * 7, "자바 예제의 70% 이상에 실행 점검: " + runnable + "/" + java);
        runAll(out, jars, classes, "예제");
    }

    /** ExcelBenchCheck 가 만든 코드 옆에 두고 돌리는 실행 클래스 글(점검 전용). 컬럼은 ExcelBenchCheck.partCols · vendorCols 와 같다. */
    static final class GenRuns {

        private GenRuns() {
        }

        /** 통합(다운로드 + 업로드) 생성 코드를 실제로 돌린다: 내려받은 파일을 그대로 올려 에러 없이 저장되는지, 필수 값을 비우면 에러가 나는지. */
        static final String ROUNDTRIP = """
                import static support.GenCheck.eq;
                import static support.GenCheck.is;

                import java.lang.reflect.Constructor;
                import java.lang.reflect.Field;
                import java.lang.reflect.Method;
                import java.lang.reflect.Proxy;
                import java.math.BigDecimal;
                import java.nio.file.Files;
                import java.nio.file.Path;
                import java.time.LocalDate;
                import java.time.LocalDateTime;
                import java.util.ArrayList;
                import java.util.HashMap;
                import java.util.List;
                import java.util.Map;
                import org.apache.poi.ss.usermodel.Row;
                import org.apache.poi.ss.usermodel.Sheet;
                import org.apache.poi.ss.usermodel.Workbook;
                import org.apache.poi.ss.usermodel.WorkbookFactory;
                import org.springframework.http.ResponseEntity;
                import org.springframework.mock.web.MockHttpServletResponse;
                import org.springframework.mock.web.MockMultipartFile;

                public class Run {
                    static final String PKG = "@PKG@";
                    static final String BASE = "@BASE@";
                    static final String[] DTOS = {@DTOS@};
                    static final String[] SHEETS = {@SHEETS@};
                    static final String RESULT = "@RESULT@";
                    static final boolean FILE_OUTPUT = @FILE@;
                    static final int REQUIRED = @REQ@;
                    static final boolean CROSS = @CROSS@;
                    static final int ROWS = 3;
                    static final Map<String, List<Object>> saved = new HashMap<>();
                    static final Map<String, List<Object>> sample = new HashMap<>();

                    static Object value(Field f, int i) {
                        Class<?> t = f.getType();
                        if (t == String.class) {
                            return f.getName().endsWith("Yn") ? "Y" : "값" + i;
                        }
                        if (t == Integer.class) {
                            return i + 1;
                        }
                        if (t == Long.class) {
                            return 100L + i;
                        }
                        if (t == BigDecimal.class) {
                            return new BigDecimal("12.5");
                        }
                        if (t == LocalDate.class) {
                            return LocalDate.of(2026, 12, 1 + i);
                        }
                        return LocalDateTime.of(2026, 12, 1, 9, 30);
                    }

                    static List<Object> rows(String dto) throws Exception {
                        Class<?> c = Class.forName(PKG + "." + dto);
                        List<Object> out = new ArrayList<>();
                        for (int i = 0; i < ROWS; i++) {
                            Object row = c.getDeclaredConstructor().newInstance();
                            for (Field f : c.getDeclaredFields()) {
                                f.setAccessible(true);
                                f.set(row, value(f, i));
                            }
                            out.add(row);
                        }
                        return out;
                    }

                    static Object invoke(Object target, String name, Object... args) throws Exception {
                        for (Method m : target.getClass().getMethods()) {
                            if (m.getName().equals(name) && m.getParameterCount() == args.length) {
                                return m.invoke(target, args);
                            }
                        }
                        throw new AssertionError("메서드 없음: " + name);
                    }

                    static boolean has(Object target, String name) {
                        for (Method m : target.getClass().getMethods()) {
                            if (m.getName().equals(name)) {
                                return true;
                            }
                        }
                        return false;
                    }

                    static int savedCount(String dto) {
                        return saved.getOrDefault(dto, List.of()).size();
                    }

                    static List<?> errorsOf(Object result) throws Exception {
                        return (List<?>) invoke(result, has(result, "getErrorList") ? "getErrorList" : "errorList");
                    }

                    static byte[] bytes(Object response) throws Exception {
                        if (response instanceof ResponseEntity<?> e) {
                            return (byte[]) e.getBody();
                        }
                        return ((MockHttpServletResponse) response).getContentAsByteArray();
                    }

                    static MockMultipartFile file(byte[] data) {
                        return new MockMultipartFile("file", "업로드.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", data);
                    }

                    static byte[] edit(byte[] data, int sheet, int column, String value) throws Exception {
                        try (Workbook wb = WorkbookFactory.create(new java.io.ByteArrayInputStream(data))) {
                            Row row = wb.getSheetAt(sheet).getRow(1);
                            // SXSSF 가 쓴 인라인 문자열 셀은 값만 바꾸면 남으므로 지우고 새로 만든다
                            row.removeCell(row.getCell(column));
                            if (value != null) {
                                row.createCell(column).setCellValue(value);
                            }
                            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                            wb.write(out);
                            return out.toByteArray();
                        }
                    }

                    /** 업로드 한 번: 에러 건수를 돌려준다(에러 표시 파일이면 에러 파일일 때 1). */
                    static int upload(Object controller, byte[] data) throws Exception {
                        MockMultipartFile f = file(data);
                        switch (RESULT) {
                            case "ERRORS_ONLY" -> {
                                ResponseEntity<?> res = (ResponseEntity<?>) invoke(controller, "upload", f);
                                List<?> body = (List<?>) res.getBody();
                                eq(body.isEmpty() ? 200 : 400, res.getStatusCode().value(), "에러 있으면 400");
                                return body.size();
                            }
                            case "SPLIT" -> {
                                Object result = invoke(controller, "check", f);
                                int errors = errorsOf(result).size();
                                if (errors == 0) {
                                    for (String dto : DTOS) {
                                        invoke(controller, "save" + (DTOS.length > 1 ? dto : ""), listOf(result, dto));
                                    }
                                }
                                return errors;
                            }
                            case "PARTIAL" -> {
                                return errorsOf(invoke(controller, "upload", f)).size();
                            }
                            default -> {
                                MockHttpServletResponse res = new MockHttpServletResponse();
                                invoke(controller, "upload", f, res);
                                if (res.getStatus() == 204) {
                                    return 0;
                                }
                                try (Workbook wb = WorkbookFactory.create(new java.io.ByteArrayInputStream(res.getContentAsByteArray()))) {
                                    Row header = wb.getSheetAt(0).getRow(0);
                                    eq("에러 내용", header.getCell(header.getLastCellNum() - 1).getStringCellValue(), "에러 표시 파일 헤더");
                                }
                                return 1;
                            }
                        }
                    }

                    public static void main(String[] a) throws Exception {
                        for (String dto : DTOS) {
                            sample.put(dto, rows(dto));
                        }
                        Class<?> mapperType = Class.forName(PKG + "." + BASE + "Mapper");
                        Object mapper = Proxy.newProxyInstance(mapperType.getClassLoader(), new Class<?>[]{mapperType}, (p, m, args) -> {
                            String n = m.getName();
                            if (n.startsWith("insert")) {
                                saved.computeIfAbsent(n.substring("insert".length()), k -> new ArrayList<>()).add(args[0]);
                                return 1;
                            }
                            if (n.endsWith("Codes")) {
                                return List.of("값0", "값1", "값2", "Y");
                            }
                            if (n.endsWith("ExcelList")) {
                                return sample.get(n.substring("select".length(), n.length() - "ExcelList".length()));
                            }
                            if (n.equals("toString")) {
                                return "mapper";
                            }
                            throw new AssertionError("매퍼 메서드 없음: " + n);
                        });
                        Object service = Class.forName(PKG + "." + BASE + "Service").getConstructor(mapperType).newInstance(mapper);
                        Path folder = Files.createTempDirectory("excel-export");
                        Constructor<?> ctor = Class.forName(PKG + "." + BASE + "ExcelController").getConstructors()[0];
                        Object controller = ctor.getParameterCount() == 2 ? ctor.newInstance(service, folder) : ctor.newInstance(service);

                        byte[] template = bytes(invoke(controller, "template"));
                        try (Workbook wb = WorkbookFactory.create(new java.io.ByteArrayInputStream(template))) {
                            eq(SHEETS.length, wb.getNumberOfSheets(), "빈 양식 시트 수");
                            for (int i = 0; i < SHEETS.length; i++) {
                                Sheet s = wb.getSheetAt(i);
                                eq(SHEETS[i], s.getSheetName(), "빈 양식 시트 이름");
                                eq(0, s.getLastRowNum(), "빈 양식은 헤더만");
                                eq(Class.forName(PKG + "." + DTOS[i]).getDeclaredFields().length, (int) s.getRow(0).getLastCellNum(), "빈 양식 헤더 수");
                            }
                        }
                        is(upload(controller, template) == 0, "빈 양식 그대로 올리면 에러 없음");

                        byte[] data;
                        if (FILE_OUTPUT) {
                            String name = (String) invoke(controller, "export");
                            data = Files.readAllBytes(folder.resolve(name));
                        } else if (((Method) find(controller, "download")).getParameterCount() == 1) {
                            MockHttpServletResponse res = new MockHttpServletResponse();
                            invoke(controller, "download", res);
                            data = res.getContentAsByteArray();
                        } else {
                            data = bytes(invoke(controller, "download"));
                        }
                        try (Workbook wb = WorkbookFactory.create(new java.io.ByteArrayInputStream(data))) {
                            for (int i = 0; i < SHEETS.length; i++) {
                                eq(ROWS, wb.getSheet(SHEETS[i]).getLastRowNum(), "다운로드 행 수 " + SHEETS[i]);
                            }
                        }

                        eq(0, upload(controller, data), "내려받은 파일을 그대로 올리면 에러 없음");
                        for (String dto : DTOS) {
                            eq(ROWS, savedCount(dto), "저장 건수 " + dto);
                            Object first = saved.get(dto).get(0);
                            Field f = first.getClass().getDeclaredFields()[0];
                            f.setAccessible(true);
                            eq(f.get(sample.get(dto).get(0)), f.get(first), "저장 값 " + dto);
                        }

                        int before = savedCount(DTOS[0]);
                        int errors = upload(controller, edit(data, 0, REQUIRED, null));
                        is(errors >= 1, "필수 값을 비우면 에러");
                        eq(RESULT.equals("PARTIAL") ? before + ROWS - 1 : before, savedCount(DTOS[0]), "에러 때 저장 건수");

                        if (CROSS) {
                            is(upload(controller, edit(data, 1, 0, "없는값")) >= 1, "시트끼리 대조 에러");
                        }
                        System.out.println("ok");
                    }

                    /** 업로드 결과에서 그 DTO 정상 목록: getPartList · partList · getValidList · validList 중 있는 것. */
                    static Object listOf(Object result, String dto) throws Exception {
                        String lower = Character.toLowerCase(dto.charAt(0)) + dto.substring(1) + "List";
                        for (String name : new String[]{"get" + dto + "List", lower, "getValidList", "validList"}) {
                            if (has(result, name)) {
                                return invoke(result, name);
                            }
                        }
                        throw new AssertionError("정상 목록 없음: " + dto);
                    }

                    static Object find(Object target, String name) {
                        for (Method m : target.getClass().getMethods()) {
                            if (m.getName().equals(name)) {
                                return m;
                            }
                        }
                        return null;
                    }
                }
                """;

        static final String SUPPORT = """
                package support;

                public final class GenCheck {
                    public static void is(boolean ok, String what) {
                        if (!ok) {
                            throw new AssertionError(what);
                        }
                    }

                    public static void eq(Object expected, Object actual, String what) {
                        if (!java.util.Objects.equals(expected, actual)) {
                            throw new AssertionError(what + ": 기대 " + expected + ", 실제 " + actual);
                        }
                    }
                }
                """;

        private static final String IMPORTS = """
                import static support.GenCheck.eq;
                import static support.GenCheck.is;

                import java.io.ByteArrayInputStream;
                import java.io.ByteArrayOutputStream;
                import java.math.BigDecimal;
                import java.nio.charset.StandardCharsets;
                import java.nio.file.Files;
                import java.nio.file.Path;
                import java.time.LocalDate;
                import java.time.LocalDateTime;
                import java.util.ArrayList;
                import java.util.List;
                import java.util.Set;
                import org.apache.poi.ss.usermodel.*;
                import org.apache.poi.ss.util.CellRangeAddress;
                import org.apache.poi.xssf.usermodel.XSSFWorkbook;
                import org.springframework.http.ResponseEntity;
                import org.springframework.mock.web.MockHttpServletResponse;
                import org.springframework.mock.web.MockMultipartFile;

                """;

        private static final String PART_ROWS = """
                        List<Part> partList = new ArrayList<>();
                        partList.add(part("NX4", "52910-P2000", "프런트 범퍼 브래킷", 120, 350L, "3250.50", "1350.25", "0.125",
                                LocalDate.of(2026, 3, 2), LocalDateTime.of(2026, 3, 2, 9, 30), "Y", "ACTIVE"));
                        partList.add(part("NX4", "52920-P2100", "=HYPERLINK(\\"x\\")", 80, 340L, "2980", "1", "0", null, null, "N", "STOP"));
                        partList.add(part("CN7", "86511-N9000", "커버, 좌측", 40, 2100L, "48500", "1", "1", LocalDate.of(2025, 11, 1), null, "Y", "ACTIVE"));
                        partList.add(part(null, "91200-L1010", "메인 와이어링 \\"A\\"", null, null, null, null, null, null, null, null, null));
                """;

        private static final String PART_FACTORY = """
                    static Part part(String carType, String partNo, String partNm, Integer qty, Long weight, String unitPrice, String rate,
                                     String lossRate, LocalDate dueDate, LocalDateTime regDt, String useYn, String status) {
                        Part p = new Part();
                        p.setCarType(carType);
                        p.setPartNo(partNo);
                        p.setPartNm(partNm);
                        p.setQty(qty);
                        p.setWeight(weight);
                        p.setUnitPrice(unitPrice == null ? null : new BigDecimal(unitPrice));
                        p.setRate(rate == null ? null : new BigDecimal(rate));
                        p.setLossRate(lossRate == null ? null : new BigDecimal(lossRate));
                        p.setDueDate(dueDate);
                        p.setRegDt(regDt);
                        p.setUseYn(useYn);
                        p.setStatus(status);
                        return p;
                    }

                    static String text(Cell c) {
                        return c == null ? null : new DataFormatter().formatCellValue(c);
                    }

                    static boolean merged(Sheet s, int r1, int r2, int c1, int c2) {
                        for (CellRangeAddress a : s.getMergedRegions()) {
                            if (a.getFirstRow() == r1 && a.getLastRow() == r2 && a.getFirstColumn() == c1 && a.getLastColumn() == c2) {
                                return true;
                            }
                        }
                        return false;
                    }
                """;

        private static final String VENDOR_FACTORY = """
                    static Vendor vendor(String cd, String nm, String grade, String amount) {
                        Vendor v = new Vendor();
                        v.setVendorCd(cd);
                        v.setVendorNm(nm);
                        v.setGrade(grade);
                        v.setAmount(amount == null ? null : new BigDecimal(amount));
                        return v;
                    }

                """;

        static String download(Spec s) {
            Download d = s.down();
            boolean multi = s.sheets().size() > 1;
            Sheet first = s.sheets().get(0);
            boolean csv = d.format() == Format.CSV;
            boolean amountOnly = first.dto().equals("Amount");
            boolean twoRow = !amountOnly && !first.cols().get(5).group().isBlank();
            boolean merge = first.cols().get(0).merge();
            boolean split = !d.splitField().isBlank();
            int hr = twoRow ? 2 : 1;
            String args = multi ? "partList, vendorList" : "partList";
            StringBuilder b = new StringBuilder(IMPORTS);
            b.append("public class Run {\n");
            if (!amountOnly) {
                b.append(PART_FACTORY);
            }
            if (multi) {
                b.append(VENDOR_FACTORY);
            }
            b.append("    public static void main(String[] a) throws Exception {\n");
            if (amountOnly) {
                b.append("""
                                List<Amount> rows = new ArrayList<>();
                                Amount one = new Amount();
                                one.setAmount(new BigDecimal("1500"));
                                rows.add(one);
                                rows.add(new Amount());
                                Path file = AmountExcel.save(Files.createTempDirectory("amount"), rows);
                                try (Workbook wb = WorkbookFactory.create(file.toFile())) {
                                    Sheet sh = wb.getSheetAt(0);
                                    eq("숫자 먼저", sh.getSheetName(), "시트 이름 공백 그대로");
                                    eq(CellType.FORMULA, sh.getRow(3).getCell(0).getCellType(), "첫 컬럼이 숫자면 합계 라벨 없이 수식");
                                    eq("SUM(A2:A3)", sh.getRow(3).getCell(0).getCellFormula(), "합계 수식");
                                    eq(CellType.BLANK, sh.getRow(2).getCell(0).getCellType(), "null 은 빈 셀");
                                }
                            }
                        }
                        """);
                return b.toString();
            }
            b.append(PART_ROWS);
            if (multi) {
                b.append("        List<Vendor> vendorList = List.of(vendor(\"V1001\", \"한빛정밀\", \"A\", \"1000000\"), vendor(\"V1002\", null, null, null));\n");
            }
            b.append("        ByteArrayOutputStream out = new ByteArrayOutputStream();\n");
            b.append("        PartExcel.write(out, ").append(args).append(");\n");
            if (csv) {
                b.append("""
                                String text = out.toString(StandardCharsets.UTF_8);
                                is(text.startsWith("\\uFEFF차종,부품번호,부품명,수량"), "CSV BOM + 헤더: " + text.substring(0, 20));
                                String[] lines = text.substring(1).split("\\r\\n");
                                eq(5, lines.length, "CSV 줄 수");
                                is(lines[1].startsWith("NX4,52910-P2000,프런트 범퍼 브래킷,120,350,3250.50,1350.25,0.125,2026-03-02,2026-03-02 09:30:00,Y,ACTIVE"), "CSV 값: " + lines[1]);
                                is(lines[2].contains(",\\"'=HYPERLINK(\\"\\"x\\"\\")\\","), "수식 막기 + 따옴표: " + lines[2]);
                                is(lines[3].contains(",\\"커버, 좌측\\","), "쉼표 감싸기: " + lines[3]);
                                is(lines[4].startsWith(",91200-L1010,\\"메인 와이어링 \\"\\"A\\"\\"\\",,,,,,,,,"), "null 은 빈 값: " + lines[4]);
                        """);
            } else {
                b.append("        try (Workbook wb = WorkbookFactory.create(new ByteArrayInputStream(out.toByteArray()))) {\n");
                if (split) {
                    b.append("""
                                        eq(3, wb.getNumberOfSheets(), "차종마다 시트");
                                        eq("NX4", wb.getSheetName(0), "첫 시트 이름");
                                        eq("(없음)", wb.getSheetName(2), "빈 값 시트 이름");
                                        eq(2, wb.getSheetAt(0).getLastRowNum() - %d + 1 - %d, "NX4 시트 행 수");
                            """.formatted(hr, d.sumRow() ? 1 : 0));
                } else {
                    b.append("            eq(").append(multi ? 2 : 1).append(", wb.getNumberOfSheets(), \"시트 수\");\n");
                    b.append("            eq(\"부품\", wb.getSheetName(0), \"시트 이름\");\n");
                    b.append("            eq(").append(hr - 1 + 4 + (d.sumRow() ? 1 : 0)).append(", wb.getSheetAt(0).getLastRowNum(), \"마지막 행\");\n");
                }
                b.append("            Sheet sh = wb.getSheetAt(0);\n");
                b.append("            eq(\"부품번호\", text(sh.getRow(").append(hr - 1).append(").getCell(1)), \"헤더\");\n");
                if (twoRow) {
                    b.append("            eq(\"금액\", text(sh.getRow(0).getCell(5)), \"두 줄 헤더 윗줄\");\n");
                    b.append("            eq(\"단가\", text(sh.getRow(1).getCell(5)), \"두 줄 헤더 아랫줄\");\n");
                    b.append("            is(merged(sh, 0, 0, 5, 6), \"윗줄 가로 병합\");\n");
                    b.append("            is(merged(sh, 0, 1, 1, 1), \"묶음 없는 컬럼 세로 병합\");\n");
                }
                b.append("            Row r = sh.getRow(").append(hr).append(");\n");
                b.append("""
                                    eq("52910-P2000", text(r.getCell(1)), "문자열");
                                    eq(120.0, r.getCell(3).getNumericCellValue(), "정수");
                                    eq("#,##0", r.getCell(5).getCellStyle().getDataFormatString(), "금액 서식");
                                    eq(3250.5, r.getCell(5).getNumericCellValue(), "금액 값");
                                    eq("#,##0.00", r.getCell(6).getCellStyle().getDataFormatString(), "소수 서식");
                                    eq("0.0%", r.getCell(7).getCellStyle().getDataFormatString(), "퍼센트 서식");
                                    is(DateUtil.isCellDateFormatted(r.getCell(8)), "날짜 서식");
                                    eq(LocalDate.of(2026, 3, 2), r.getCell(8).getLocalDateTimeCellValue().toLocalDate(), "날짜 값");
                                    eq(LocalDateTime.of(2026, 3, 2, 9, 30), r.getCell(9).getLocalDateTimeCellValue(), "날짜시간 값");
                        """);
                if (!split) {
                    b.append("            eq(CellType.BLANK, sh.getRow(").append(hr + 3).append(").getCell(3).getCellType(), \"null 은 빈 셀\");\n");
                    b.append("            eq(\"=HYPERLINK(\\\"x\\\")\", sh.getRow(").append(hr + 1).append(").getCell(2).getStringCellValue(), \"문자열은 수식이 아님\");\n");
                }
                if (d.sumRow() && !split) {
                    b.append("            Row sum = sh.getRow(").append(hr + 4).append(");\n");
                    b.append("            eq(\"합계\", text(sum.getCell(0)), \"합계 라벨\");\n");
                    b.append("            eq(\"SUM(D").append(hr + 1).append(":D").append(hr + 4).append(")\", sum.getCell(3).getCellFormula(), \"합계 수식\");\n");
                    b.append("            wb.getCreationHelper().createFormulaEvaluator().evaluateAll();\n");
                    b.append("            eq(240.0, sum.getCell(3).getNumericCellValue(), \"합계 값\");\n");
                }
                if (merge && !split) {
                    b.append("            is(merged(sh, ").append(hr).append(", ").append(hr + 1).append(", 0, 0), \"같은 값 세로 병합\");\n");
                    b.append("            is(!merged(sh, ").append(hr + 1).append(", ").append(hr + 2).append(", 0, 0), \"다른 값은 병합 안 함\");\n");
                }
                if (d.freeze()) {
                    b.append("            is(sh.getPaneInformation() != null && sh.getPaneInformation().isFreezePane(), \"틀 고정\");\n");
                    b.append("            eq((short) ").append(hr).append(", sh.getPaneInformation().getHorizontalSplitPosition(), \"틀 고정 행\");\n");
                }
                if (d.width() == Width.CHARS) {
                    b.append("            is(sh.getColumnWidth(2) >= 18 * 256 && sh.getColumnWidth(2) <= 62 * 256, \"문자 수 너비: \" + sh.getColumnWidth(2));\n");
                }
                if (d.headerStyle()) {
                    b.append("            eq(BorderStyle.THIN, r.getCell(1).getCellStyle().getBorderTop(), \"테두리\");\n");
                    b.append("            eq(FillPatternType.SOLID_FOREGROUND, sh.getRow(").append(hr - 1).append(").getCell(1).getCellStyle().getFillPattern(), \"헤더 배경\");\n");
                }
                if (multi) {
                    b.append("            Sheet v = wb.getSheet(\"협력사\");\n");
                    b.append("            eq(\"협력사코드\", text(v.getRow(0).getCell(0)), \"둘째 시트 헤더\");\n");
                    b.append("            eq(\"V1002\", text(v.getRow(2).getCell(0)), \"둘째 시트 값\");\n");
                    b.append("            eq(CellType.BLANK, v.getRow(2).getCell(1).getCellType(), \"둘째 시트 null\");\n");
                }
                b.append("        }\n");
            }
            // 진입점 · 컨트롤러(빈 목록)
            String type = csv ? "text/csv; charset=UTF-8" : "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
            String name = d.fileName().strip() + (csv ? ".csv" : ".xlsx");
            switch (d.output()) {
                case RESPONSE -> {
                    b.append("        MockHttpServletResponse response = new MockHttpServletResponse();\n");
                    b.append("        PartExcel.download(response, ").append(args).append(");\n");
                    b.append("        eq(\"").append(type).append("\", response.getContentType(), \"응답 타입\");\n");
                    b.append("        is(response.getHeader(\"Content-Disposition\").startsWith(\"attachment; filename*=UTF-8''\")"
                            + " && java.net.URLDecoder.decode(response.getHeader(\"Content-Disposition\").substring(29), StandardCharsets.UTF_8).equals(\"")
                            .append(name).append("\"), \"한글 파일 이름: \" + response.getHeader(\"Content-Disposition\"));\n");
                    b.append("        is(response.getContentAsByteArray().length > 0, \"응답 본문\");\n");
                    b.append("        MockHttpServletResponse empty = new MockHttpServletResponse();\n");
                    b.append("        new PartExcelController(new PartService()).download(empty);\n");
                    b.append("        is(empty.getContentAsByteArray().length > 0, \"빈 목록도 파일\");\n");
                    if (!csv) {
                        b.append("        try (Workbook wb = WorkbookFactory.create(new ByteArrayInputStream(empty.getContentAsByteArray()))) {\n");
                        b.append("            eq(").append(hr - 1).append(", wb.getSheetAt(0).getLastRowNum(), \"빈 목록은 헤더만(합계 없음)\");\n");
                        b.append("        }\n");
                    }
                }
                case RESPONSE_ENTITY -> {
                    b.append("        ResponseEntity<byte[]> entity = PartExcel.download(").append(args).append(");\n");
                    b.append("        eq(\"").append(name).append("\", entity.getHeaders().getContentDisposition().getFilename(), \"파일 이름\");\n");
                    b.append("        is(entity.getBody().length > 0, \"본문\");\n");
                    b.append("        is(new PartExcelController(new PartService()).download().getBody().length > 0, \"빈 목록도 파일\");\n");
                }
                case FILE -> {
                    b.append("        Path folder = Files.createTempDirectory(\"excel\").resolve(\"sub\");\n");
                    b.append("        Path saved = PartExcel.save(folder, ").append(args).append(");\n");
                    b.append("        eq(\"").append(name).append("\", saved.getFileName().toString(), \"저장 파일 이름\");\n");
                    b.append("        is(Files.size(saved) > 0, \"저장 파일\");\n");
                    b.append("        eq(\"").append(name).append("\", new PartExcelController(new PartService(), folder).export(), \"컨트롤러 저장\");\n");
                }
            }
            b.append("    }\n}\n");
            return b.toString();
        }

        /** 대용량 읽기: 메모리에 문자열 표를 두지 않는 SXSSF 파일 · 1904 날짜 · 논리값 셀, 암호 · 옛 형식 파일, 임시 파일 정리. */
        /** 최대 행 수 · 에러 수에서 멈추는 옵션은 파일 끝까지 읽지 않아 깨진 파일 점검에서 뺀다. */
        private static void streamRun(StringBuilder b, String codes, String valid, boolean multi, int head, Upload u) {
            String read = ", wb), " + codes + ")";
            b.append("        for (Workbook wb : new Workbook[]{new org.apache.poi.xssf.streaming.SXSSFWorkbook(10), new XSSFWorkbook()}) {\n");
            b.append("            if (wb instanceof XSSFWorkbook x) {\n");
            b.append("                x.getCTWorkbook().addNewWorkbookPr().setDate1904(true);\n");
            b.append("            }\n");
            b.append("            parts(wb, \"부품\", \"차종\");\n");
            if (multi) {
                b.append("            vendors(wb);\n");
            }
            b.append("            wb.getSheetAt(0).getRow(HEAD + 2).createCell(10).setCellValue(true);\n");
            b.append("            for (int c = 20; c < 28; c++) {\n");
            b.append("                StringBuilder marks = new StringBuilder();\n");
            b.append("                for (int digit : new java.util.Random(c).ints(16000, 0, 10).toArray()) {\n");
            b.append("                    marks.append('&').append(digit);\n");
            b.append("                }\n");
            b.append("                wb.getSheetAt(0).getRow(HEAD + 1).createCell(c).setCellValue(marks.toString());\n");
            b.append("            }\n");
            b.append("            MockMultipartFile xlsx = file(\"부품.xlsx\", wb);\n");
            b.append("            PartUpload.UploadResult same = PartUpload.read(xlsx, ").append(codes).append(");\n");
            b.append("            eq(result.getErrorList().size(), same.getErrorList().size(), \"SXSSF · 1904 에러 건수: \" + same.getErrorList());\n");
            b.append("            eq(LocalDate.of(2026, 3, 2), same.").append(valid).append("().get(0).getDueDate(), \"SXSSF · 1904 날짜 셀\");\n");
            b.append("            eq(\"Y\", same.").append(valid).append("().get(1).getUseYn(), \"논리값 셀\");\n");
            if (u.maxRows() != 3 && u.maxErrors() != 2) {
                for (String[] broken : new String[][]{{"</sheetData>", ""}, {"</sheetData>", "<row r=\\\"2000000000\\\"/></sheetData>"}}) {
                    b.append("            if (wb instanceof XSSFWorkbook) {\n");
                    b.append("            PartUpload.UploadResult broken = PartUpload.read(edited(xlsx, \"").append(broken[0]).append("\", \"").append(broken[1]).append("\"), ").append(codes).append(");\n");
                    b.append("            eq(1, broken.getErrorList().size(), \"중간에 깨진 파일 에러 한 건\");\n");
                    b.append("            eq(0, broken.").append(valid).append("().size(), \"중간에 깨진 파일은 앞 행도 안 돌려줌\");\n");
                    b.append("            }\n");
                }
            }
            b.append("            wb.close();\n");
            b.append("        }\n");
            b.append("        try (Workbook wb = new org.apache.poi.hssf.usermodel.HSSFWorkbook()) {\n");
            b.append("            wb.createSheet(\"부품\");\n");
            b.append("            is(PartUpload.read(file(\"부품.xlsx\"").append(read).append(".getErrorList().get(0).message().contains(\"옛 형식\"), \"이름만 xlsx 인 xls\");\n");
            b.append("            eq(1, PartUpload.read(file(\"부품.xls\"").append(read).append(".getErrorList().size(), \".xls 는 받지 않음\");\n");
            b.append("        }\n");
        }

        static String upload(Spec s) {
            Upload u = s.up();
            boolean multi = s.sheets().size() > 1;
            int head = u.headerRow() - 1;
            String codes = multi ? "Set.of(\"ACTIVE\", \"STOP\"), Set.of(\"A\", \"B\")" : "Set.of(\"ACTIVE\", \"STOP\")";
            StringBuilder b = new StringBuilder(IMPORTS);
            b.append("public class Run {\n");
            b.append("""
                        static final int HEAD = %d;

                        static Row row(Sheet sh, int r, Object... values) {
                            Row row = sh.createRow(r);
                            for (int c = 0; c < values.length; c++) {
                                Object v = values[c];
                                if (v == null) {
                                    continue;
                                }
                                Cell cell = row.createCell(c);
                                if (v instanceof Number n) {
                                    cell.setCellValue(n.doubleValue());
                                } else if (v instanceof LocalDate d) {
                                    cell.setCellValue(d);
                                    CellStyle st = sh.getWorkbook().createCellStyle();
                                    st.setDataFormat(sh.getWorkbook().createDataFormat().getFormat("yyyy-mm-dd"));
                                    cell.setCellStyle(st);
                                } else if (v instanceof LocalDateTime d) {
                                    cell.setCellValue(d);
                                    CellStyle st = sh.getWorkbook().createCellStyle();
                                    st.setDataFormat(sh.getWorkbook().createDataFormat().getFormat("yyyy-mm-dd hh:mm"));
                                    cell.setCellStyle(st);
                                } else if (v instanceof String t && t.startsWith("=")) {
                                    cell.setCellFormula(t.substring(1));
                                } else {
                                    cell.setCellValue(v.toString());
                                }
                            }
                            return row;
                        }

                        /** 첫 시트의 XML 에서 from 을 to 로 바꾼 파일 */
                        static MockMultipartFile edited(MockMultipartFile file, String from, String to) throws Exception {
                            ByteArrayOutputStream out = new ByteArrayOutputStream();
                            try (java.util.zip.ZipInputStream in = new java.util.zip.ZipInputStream(file.getInputStream());
                                    java.util.zip.ZipOutputStream zip = new java.util.zip.ZipOutputStream(out)) {
                                for (java.util.zip.ZipEntry e = in.getNextEntry(); e != null; e = in.getNextEntry()) {
                                    byte[] body = in.readAllBytes();
                                    if (e.getName().endsWith("/sheet1.xml")) {
                                        body = new String(body, java.nio.charset.StandardCharsets.UTF_8).replace(from, to).getBytes(java.nio.charset.StandardCharsets.UTF_8);
                                    }
                                    zip.putNextEntry(new java.util.zip.ZipEntry(e.getName()));
                                    zip.write(body);
                                }
                            }
                            return new MockMultipartFile("file", "부품.xlsx", "x", out.toByteArray());
                        }

                        static String[] PART = {"차종", "부품번호", "부품명", "수량", "중량(g)", "단가", "환율", "손실률", "납기일", "등록일시", "사용여부", "상태"};
                        static String[] VENDOR = {"협력사코드", "협력사명", "등급", "거래금액"};

                        static void parts(Workbook wb, String name, String firstHeader) {
                            Sheet sh = wb.createSheet(name);
                            if (HEAD > 0) {
                                row(sh, 0, "부품 업로드 양식");
                            }
                            Object[] header = PART.clone();
                            header[0] = firstHeader;
                            row(sh, HEAD, header);
                            row(sh, HEAD + 1, "NX4", "52910-P2000", "프런트 범퍼 브래킷", 120, 350, 3250.5, 1350.25, 0.125,
                                    LocalDate.of(2026, 3, 2), LocalDateTime.of(2026, 3, 2, 9, 30), "y", "ACTIVE");
                            row(sh, HEAD + 2, "CN7", "86511-N9000", "커버", "1,234", "2,100", "=1000*2", "1.5", "12.5%%",
                                    "2026.01.05", "2026-01-05 13:30", "N", "STOP");
                            sh.createRow(HEAD + 3);
                            row(sh, HEAD + 4, "NX4", " ", "가나다라마바사아자차카", "abc", 1.5, null, null, null, "2026-13-40", null, "X", "NOPE");
                            row(sh, HEAD + 5, null, "52910-P2000", "중복 부품", null, null, null, null, null, null, null, "Y", null);
                        }

                        static void vendors(Workbook wb) {
                            Sheet sh = wb.createSheet("협력사");
                            if (HEAD > 0) {
                                row(sh, 0, "협력사 업로드 양식");
                            }
                            row(sh, HEAD, (Object[]) VENDOR);
                            row(sh, HEAD + 1, "V1001", "한빛정밀", "A", 1000);
                            row(sh, HEAD + 2, "V1001", "중복", "A", null);
                            row(sh, HEAD + 3, "V1002", null, "Z", "x");
                        }

                        static MockMultipartFile file(String name, Workbook wb) throws Exception {
                            ByteArrayOutputStream out = new ByteArrayOutputStream();
                            wb.getCreationHelper().createFormulaEvaluator().evaluateAll();
                            wb.write(out);
                            return new MockMultipartFile("file", name, "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", out.toByteArray());
                        }

                        static boolean has(List<PartUpload.UploadError> errors, String ref, String text) {
                            for (PartUpload.UploadError e : errors) {
                                if (e.cellRef().equals(ref) && e.message().contains(text)) {
                                    return true;
                                }
                            }
                            return false;
                        }

                        public static void main(String[] a) throws Exception {
                            MockMultipartFile ok;
                            try (Workbook wb = new XSSFWorkbook()) {
                                parts(wb, "부품", "차종");
                    """.formatted(head));
            if (multi) {
                b.append("            vendors(wb);\n");
            }
            b.append("            ok = file(\"부품.xlsx\", wb);\n");
            b.append("        }\n");
            b.append("        PartUpload.UploadResult result = PartUpload.read(ok, ").append(codes).append(");\n");
            b.append("        List<PartUpload.UploadError> errors = result.getErrorList();\n");
            String valid = multi ? "getPartList" : "getValidList";
            // 파트 시트 행: HEAD+1 · HEAD+2 정상, HEAD+3 빈 행, HEAD+4 에러 7건, HEAD+5 중복 1건
            int r3 = head + 5;
            int vendorErrors = multi ? 4 : 0;
            if (u.maxRows() == 3) {
                b.append("        eq(2, result.").append(valid).append("().size(), \"정상 행\");\n");
                b.append("        eq(3, result.getTotalCount(), \"최대 행에서 멈춘 전체 건수\");\n");
                b.append("        eq(4, errors.size(), \"빈 행 필수 3건 + 최대 행 1건: \" + errors);\n");
                b.append("        is(errors.get(3).message().contains(\"3행까지\"), \"최대 행 에러\");\n");
            } else if (u.maxErrors() == 2) {
                b.append("        eq(2, result.").append(valid).append("().size(), \"정상 행\");\n");
                b.append("        eq(8, errors.size(), \"에러 7건 + 멈춤 1건: \" + errors);\n");
                b.append("        is(errors.get(7).message().contains(\"2건을 넘어\"), \"최대 에러 멈춤\");\n");
            } else {
                int partErrors = 8 + (u.skipBlank() ? 0 : 3);
                b.append("        eq(2, result.").append(valid).append("().size(), \"정상 행: \" + errors);\n");
                b.append("        eq(").append(partErrors + vendorErrors).append(", errors.size(), \"에러 건수: \" + errors);\n");
                b.append("        eq(").append(4 + (u.skipBlank() ? 0 : 1) + (multi ? 3 : 0)).append(", result.getTotalCount(), \"전체 건수\");\n");
                b.append("        is(has(errors, \"B").append(r3).append("\", \"필수\"), \"필수 셀 주소\");\n");
                b.append("        is(has(errors, \"C").append(r3).append("\", \"30바이트\"), \"바이트 길이\");\n");
                b.append("        is(has(errors, \"D").append(r3).append("\", \"숫자가 아닙니다\"), \"숫자\");\n");
                b.append("        is(has(errors, \"E").append(r3).append("\", \"정수만\"), \"정수\");\n");
                b.append("        is(has(errors, \"I").append(r3).append("\", \"날짜 형식\"), \"날짜\");\n");
                b.append("        is(has(errors, \"K").append(r3).append("\", \"Y 또는 N\"), \"Y/N\");\n");
                b.append("        is(has(errors, \"L").append(r3).append("\", \"코드 값\"), \"코드\");\n");
                b.append("        is(has(errors, \"B").append(r3 + 1).append("\", \"처음 ").append(u.nextSheets() ? "부품 " : "").append(head + 2).append("행\"), \"중복\");\n");
                b.append("        eq(").append(r3).append(", errors.get(").append(u.skipBlank() ? 0 : 3).append(").rowNum(), \"엑셀 행 번호\");\n");
                if (multi) {
                    b.append("        eq(1, result.getVendorList().size(), \"협력사 정상\");\n");
                    b.append("        is(has(errors, \"A").append(head + 3).append("\", \"중복\") && has(errors, \"B").append(head + 4)
                            .append("\", \"필수\") && has(errors, \"C").append(head + 4).append("\", \"코드\") && has(errors, \"D").append(head + 4)
                            .append("\", \"숫자\"), \"협력사 에러\");\n");
                    b.append("        eq(\"협력사\", errors.get(errors.size() - 1).sheetName(), \"시트 이름\");\n");
                }
            }
            b.append("""
                            Part first = result.%s().get(0);
                            eq("Y", first.getUseYn(), "Y/N 대문자로");
                            eq(LocalDate.of(2026, 3, 2), first.getDueDate(), "날짜 셀");
                            eq(LocalDateTime.of(2026, 3, 2, 9, 30), first.getRegDt(), "날짜시간 셀");
                            eq(0, new BigDecimal("0.125").compareTo(first.getLossRate()), "퍼센트 셀");
                            Part second = result.%s().get(1);
                            eq(1234, second.getQty(), "쉼표 정수");
                            eq(2100L, second.getWeight(), "쉼표 Long");
                            eq(0, new BigDecimal("2000").compareTo(second.getUnitPrice()), "수식 결과");
                            eq(0, new BigDecimal("0.125").compareTo(second.getLossRate()), "퍼센트 문자열");
                            eq(LocalDate.of(2026, 1, 5), second.getDueDate(), "날짜 문자열");
                            eq(LocalDateTime.of(2026, 1, 5, 13, 30), second.getRegDt(), "날짜시간 문자열");
                    """.formatted(valid, valid));
            // 파일 확인
            b.append("        eq(1, PartUpload.read(new MockMultipartFile(\"file\", \"부품.txt\", \"text/plain\", new byte[]{1}), ").append(codes)
                    .append(").getErrorList().size(), \"확장자\");\n");
            b.append("        is(PartUpload.read(new MockMultipartFile(\"file\", \"부품.xlsx\", \"x\", \"hello\".getBytes()), ").append(codes)
                    .append(").getErrorList().get(0).message().contains(\"엑셀 파일이 아니거나\"), \"엑셀 아닌 파일\");\n");
            if (u.maxFileMb() > 0) {
                b.append("        is(PartUpload.read(new MockMultipartFile(\"file\", \"부품.xlsx\", \"x\", new byte[").append(u.maxFileMb())
                        .append(" * 1024 * 1024 + 1]), ").append(codes).append(").getErrorList().get(0).message().contains(\"MB\"), \"파일 크기\");\n");
            }
            if (u.headerCheck()) {
                b.append("        try (Workbook wb = new XSSFWorkbook()) {\n");
                b.append("            parts(wb, \"부품\", \"차 종\");\n");
                if (multi) {
                    b.append("            vendors(wb);\n");
                }
                b.append("            PartUpload.UploadResult bad = PartUpload.read(file(\"부품.xlsx\", wb), ").append(codes).append(");\n");
                b.append("            eq(0, bad.").append(valid).append("().size(), \"헤더가 다르면 읽지 않음\");\n");
                b.append("            is(bad.getErrorList().get(0).message().contains(\"헤더가 양식과\"), \"헤더 에러\");\n");
                b.append("            eq(\"A").append(head + 1).append("\", bad.getErrorList().get(0).cellRef(), \"헤더 셀\");\n");
                b.append("        }\n");
            }
            if (multi) {
                b.append("        try (Workbook wb = new XSSFWorkbook()) {\n");
                b.append("            parts(wb, \"부품\", \"차종\");\n");
                b.append("            PartUpload.UploadResult noVendor = PartUpload.read(file(\"부품.xlsx\", wb), ").append(codes).append(");\n");
                b.append("            is(noVendor.getErrorList().get(noVendor.getErrorList().size() - 1).message().contains(\"「협력사」 시트가 없습니다\"), \"없는 시트\");\n");
                b.append("        }\n");
            }
            if (u.nextSheets()) {
                // 「부품_2」 에 같은 행을 한 번 더: 정상 두 행은 첫 시트와 중복, 에러는 「부품_2」 이름 · 행으로
                b.append("        try (Workbook wb = new XSSFWorkbook()) {\n");
                b.append("            parts(wb, \"부품\", \"차종\");\n");
                b.append("            parts(wb, \"부품_2\", \"차종\");\n");
                if (multi) {
                    b.append("            vendors(wb);\n");
                }
                b.append("            PartUpload.UploadResult next = PartUpload.read(file(\"부품.xlsx\", wb), ").append(codes).append(");\n");
                b.append("            eq(2, next.").append(valid).append("().size(), \"이어진 시트 정상 행: \" + next.getErrorList());\n");
                b.append("            boolean dup = false;\n");
                b.append("            boolean named = false;\n");
                b.append("            for (PartUpload.UploadError e : next.getErrorList()) {\n");
                b.append("                dup |= e.sheetName().equals(\"부품_2\") && e.cellRef().equals(\"B").append(head + 2).append("\") && e.message().contains(\"처음 부품 ")
                        .append(head + 2).append("행\");\n");
                b.append("                named |= e.sheetName().equals(\"부품_2\") && e.cellRef().equals(\"C").append(r3).append("\") && e.rowNum() == ").append(r3).append(";\n");
                b.append("            }\n");
                b.append("            is(dup, \"시트를 넘은 중복\");\n");
                b.append("            is(named, \"「부품_2」 에러 시트 이름 · 행\");\n");
                b.append("        }\n");
            }
            if (u.streaming()) {
                streamRun(b, codes, valid, multi, head, u);
            }
            // 컨트롤러
            switch (u.result()) {
                case ERRORS_ONLY -> {
                    b.append("        PartService service = new PartService();\n");
                    b.append("        ResponseEntity<List<PartUpload.UploadError>> resp = new PartUploadController(service).upload(ok);\n");
                    b.append("        eq(400, resp.getStatusCode().value(), \"에러 있으면 400\");\n");
                    b.append("        eq(0, service.saved, \"저장 안 함\");\n");
                }
                case SPLIT -> {
                    b.append("        PartService service = new PartService();\n");
                    b.append("        eq(result.getErrorList().size(), new PartUploadController(service).check(ok).getErrorList().size(), \"확인은 저장 안 하고 돌려줌\");\n");
                    b.append("        eq(0, service.saved, \"확인은 저장 안 함\");\n");
                }
                case PARTIAL -> {
                    b.append("        PartService service = new PartService();\n");
                    b.append("        new PartUploadController(service).upload(ok);\n");
                    b.append("        eq(").append(multi ? 3 : 2).append(", service.saved, \"정상 행만 저장\");\n");
                }
                case MARKED_FILE -> {
                    b.append("        ByteArrayOutputStream marked = new ByteArrayOutputStream();\n");
                    b.append("        PartUpload.writeMarked(ok, errors, marked);\n");
                    b.append("        try (Workbook wb = WorkbookFactory.create(new ByteArrayInputStream(marked.toByteArray()))) {\n");
                    b.append("            Sheet sh = wb.getSheet(\"부품\");\n");
                    b.append("            Cell bad = sh.getRow(").append(r3 - 1).append(").getCell(2);\n");
                    b.append("            eq(IndexedColors.ROSE.getIndex(), bad.getCellStyle().getFillForegroundColor(), \"에러 셀 배경\");\n");
                    b.append("            is(bad.getCellComment() != null && bad.getCellComment().getString().getString().contains(\"바이트\"), \"에러 메모\");\n");
                    b.append("            eq(\"에러 내용\", sh.getRow(HEAD).getCell(12).getStringCellValue(), \"에러 내용 헤더\");\n");
                    b.append("            is(sh.getRow(").append(r3 - 1).append(").getCell(12).getStringCellValue().contains(\"부품번호: 필수 값입니다.\"), \"행 에러 내용\");\n");
                    b.append("            eq(\"52910-P2000\", sh.getRow(HEAD + 1).getCell(1).getStringCellValue(), \"원래 값 그대로\");\n");
                    b.append("        }\n");
                    b.append("        MockHttpServletResponse resp = new MockHttpServletResponse();\n");
                    b.append("        PartService service = new PartService();\n");
                    b.append("        new PartUploadController(service).upload(ok, resp);\n");
                    b.append("        is(resp.getContentAsByteArray().length > 0 && service.saved == 0, \"에러 파일 내려주고 저장 안 함\");\n");
                }
            }
            b.append("    }\n}\n");
            return b.toString();
        }
    }
}
