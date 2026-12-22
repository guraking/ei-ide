package local.bootservers.excel;

import local.bootservers.excel.ExcelSpec.Col;
import local.bootservers.excel.ExcelSpec.ColType;
import local.bootservers.excel.ExcelSpec.Format;
import local.bootservers.excel.ExcelSpec.Mode;
import local.bootservers.excel.ExcelSpec.Output;
import local.bootservers.excel.ExcelSpec.Poi;
import local.bootservers.excel.ExcelSpec.Result;
import local.bootservers.excel.ExcelSpec.Sheet;
import local.bootservers.excel.ExcelSpec.Spec;
import local.bootservers.excel.ExcelSpec.Style;
import local.bootservers.excel.ExcelSpec.Width;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * 엑셀 작업대 「만들기」: 옵션으로 Apache POI 5 코드를 만든다(IntelliJ 클래스 없음).
 * 고른 옵션에 필요한 코드만 넣는다. 모양이 틀리면 IllegalArgumentException(화면에 그대로 보일 문장).
 */
public final class ExcelGen {

    /** 만든 파일 하나. */
    public record GenFile(String name, String text) {
    }

    private static final Pattern IDENT = Pattern.compile("[A-Za-z_$][A-Za-z0-9_$]*");
    private static final String SERVLET = "jakarta.servlet.http.HttpServletResponse";
    private static final String JAVAX_SERVLET = "javax.servlet.http.HttpServletResponse";
    private static final String XLSX_TYPE = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private static final String CSV_TYPE = "text/csv; charset=UTF-8";
    private static final int MAX_WIDTH_CHARS = 60;
    private static final String I1 = "    ";
    private static final String I2 = I1 + I1;
    private static final String I3 = I2 + I1;
    private static final String I4 = I3 + I1;
    private static final String I5 = I4 + I1;

    private ExcelGen() {
    }

    public static List<GenFile> generate(Spec spec) {
        check(spec);
        List<GenFile> out = new ArrayList<>();
        String base = spec.sheets().get(0).dto();
        if (spec.style() == Style.PLAIN) {
            if (spec.download()) {
                out.add(new GenFile(base + "Excel.java", download(spec, base + "Excel")));
            }
            if (spec.upload()) {
                out.add(new GenFile(base + "Upload.java", upload(spec, base + "Upload")));
            }
        } else {
            out.add(new GenFile("ExcelUtil.java", library("ExcelUtil")));
            if (spec.style() == Style.UTIL) {
                out.add(new GenFile(base + "ExcelColumns.java", utilColumns(spec, base)));
            } else {
                out.add(new GenFile("ExcelColumn.java", library("ExcelColumn")));
                out.add(new GenFile("ExcelColumnReader.java", library("ExcelColumnReader")));
            }
        }
        if (spec.controller()) {
            out.add(new GenFile(controllerName(spec, base) + ".java", spec.style() == Style.PLAIN ? controller(spec, base) : utilController(spec, base)));
        }
        if (spec.service()) {
            out.add(new GenFile(base + "Service.java", service(spec, base)));
            out.add(new GenFile(base + "Mapper.java", mapper(spec, base)));
        }
        if (spec.dto() || spec.style() == Style.ANNOTATION) {
            for (Sheet s : spec.sheets()) {
                out.add(new GenFile(s.dto() + ".java", dto(spec, s)));
            }
        }
        if (spec.front()) {
            out.add(new GenFile(lower(base) + "Excel.js", front(spec, base)));
        }
        return out;
    }

    /** 다운로드만이면 PartExcelController, 업로드만이면 PartUploadController, 통합이면 PartExcelController. */
    static String controllerName(Spec spec, String base) {
        return base + (spec.mode() == Mode.UPLOAD ? "UploadController" : "ExcelController");
    }

    /** 공통 ExcelUtil · 어노테이션 방식 파일(고정 글, resources/excelbench/lib). */
    static String library(String name) {
        try (InputStream in = ExcelGen.class.getResourceAsStream("/excelbench/lib/" + name + ".java.txt")) {
            if (in == null) {
                throw new IllegalStateException("엑셀 작업대 파일이 없습니다: " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // ---------------------------------------------------------------- 확인

    private static void check(Spec spec) {
        if (spec.sheets().isEmpty()) {
            throw new IllegalArgumentException("시트를 하나 이상 추가하세요.");
        }
        Set<String> dtos = new HashSet<>();
        Set<String> names = new HashSet<>();
        for (Sheet s : spec.sheets()) {
            if (!IDENT.matcher(s.dto()).matches() || !Character.isUpperCase(s.dto().charAt(0))) {
                throw new IllegalArgumentException("DTO 클래스 이름이 자바 클래스 이름이 아닙니다: 「" + s.dto() + "」 (예: Part)");
            }
            if (!dtos.add(s.dto())) {
                throw new IllegalArgumentException("시트마다 DTO 클래스 이름이 달라야 합니다: " + s.dto());
            }
            if (s.name().isBlank()) {
                throw new IllegalArgumentException("시트 이름이 비었습니다: " + s.dto());
            }
            if (!names.add(s.name().strip().toLowerCase(Locale.ROOT))) {
                throw new IllegalArgumentException("시트 이름이 겹칩니다: " + s.name());
            }
            if (s.cols().isEmpty()) {
                throw new IllegalArgumentException("「" + s.name() + "」 시트에 컬럼이 없습니다.");
            }
            Set<String> fields = new HashSet<>();
            for (Col c : s.cols()) {
                if (!IDENT.matcher(c.field()).matches() || !Character.isLowerCase(c.field().charAt(0))) {
                    throw new IllegalArgumentException("「" + s.name() + "」 필드 이름이 자바 필드 이름이 아닙니다: 「" + c.field() + "」 (예: partNo)");
                }
                if (!fields.add(c.field())) {
                    throw new IllegalArgumentException("「" + s.name() + "」 필드 이름이 겹칩니다: " + c.field());
                }
                if (c.header().isBlank()) {
                    throw new IllegalArgumentException("「" + s.name() + "」 " + c.field() + " 의 헤더명이 비었습니다.");
                }
                if (c.maxBytes() < 0) {
                    throw new IllegalArgumentException("「" + s.name() + "」 " + c.field() + " 의 최대 바이트는 0 이상이어야 합니다.");
                }
            }
        }
        if (spec.download()) {
            ExcelSpec.Download d = spec.down();
            if (d.format() == Format.CSV && spec.sheets().size() > 1) {
                throw new IllegalArgumentException("CSV 는 시트를 하나만 만들 수 있습니다. 시트가 여러 개면 XSSF · SXSSF 를 고르세요.");
            }
            if (!d.splitField().isBlank()) {
                if (spec.sheets().size() > 1) {
                    throw new IllegalArgumentException("「값마다 시트 나누기」 는 시트가 하나일 때만 됩니다.");
                }
                if (find(spec.sheets().get(0), d.splitField()) == null) {
                    throw new IllegalArgumentException("시트를 나눌 필드가 컬럼에 없습니다: " + d.splitField());
                }
            }
            if (d.fileName().isBlank()) {
                throw new IllegalArgumentException("파일 이름이 비었습니다.");
            }
            if (d.format() == Format.SXSSF && d.window() < 1) {
                throw new IllegalArgumentException("SXSSF 메모리 행 수는 1 이상이어야 합니다.");
            }
            if (!d.list() && !d.template()) {
                throw new IllegalArgumentException("다운로드에서 「목록 다운로드」 · 「빈 양식 다운로드」 중 하나 이상 고르세요.");
            }
        }
        if (spec.upload()) {
            ExcelSpec.Upload u = spec.up();
            if (u.headerRow() < 1) {
                throw new IllegalArgumentException("헤더 행 번호는 1 이상이어야 합니다.");
            }
            if (u.maxRows() < 0 || u.maxErrors() < 0 || u.maxFileMb() < 0) {
                throw new IllegalArgumentException("최대 행 수 · 최대 에러 수 · 최대 파일 크기는 0(제한 없음) 이상이어야 합니다.");
            }
            if (u.crossCheck() && crossFields(spec).isEmpty()) {
                Sheet first = spec.sheets().get(0);
                throw new IllegalArgumentException("「시트끼리 대조」 는 둘째 시트부터 「" + first.name().strip() + "」 시트 첫 컬럼과 같은 필드("
                        + first.cols().get(0).field() + ")가 있어야 합니다.");
            }
        }
        if (spec.mode() == Mode.BOTH && spec.down().format() == Format.CSV) {
            throw new IllegalArgumentException("업로드는 엑셀 파일(.xlsx)을 읽습니다. 통합에서는 XSSF · SXSSF 를 고르세요.");
        }
        if (spec.upload() && spec.up().streaming() && spec.up().result() == Result.MARKED_FILE) {
            throw new IllegalArgumentException("「" + Result.MARKED_FILE + "」 는 올린 파일을 통째로 메모리에 올려 고칩니다. 「대용량 읽기」 를 끄거나 다른 에러 처리를 고르세요.");
        }
        if (spec.poi().java8() && spec.style() != Style.PLAIN) {
            throw new IllegalArgumentException("「" + spec.style().label + "」 방식은 " + Poi.V5.label + " 에서만 만듭니다. 「POI 판」을 "
                    + Poi.V5.label + " 로 두거나 「" + Style.PLAIN.label + "」 를 고르세요.");
        }
        if (spec.style() != Style.PLAIN) {
            List<String> unsupported = new ArrayList<>();
            if (spec.download()) {
                ExcelSpec.Download d = spec.down();
                if (d.format() == Format.CSV) {
                    unsupported.add("CSV");
                }
                if (d.sumRow()) {
                    unsupported.add("합계 행");
                }
                if (d.overflow()) {
                    unsupported.add("행이 넘치면 다음 시트");
                }
                if (!d.splitField().isBlank()) {
                    unsupported.add("값마다 시트 나누기");
                }
                for (Sheet s : spec.sheets()) {
                    if (twoRow(s)) {
                        unsupported.add("두 줄 헤더(윗줄 헤더)");
                        break;
                    }
                }
                for (Sheet s : spec.sheets()) {
                    if (hasMerge(s)) {
                        unsupported.add("같은 값 병합");
                        break;
                    }
                }
            }
            if (spec.upload() && spec.up().crossCheck()) {
                unsupported.add("시트끼리 대조");
            }
            if (spec.upload() && spec.up().nextSheets()) {
                unsupported.add("이어진 시트도 같이 읽기");
            }
            if (spec.upload() && spec.up().streaming()) {
                unsupported.add("대용량 읽기");
            }
            if (!unsupported.isEmpty()) {
                throw new IllegalArgumentException("「" + spec.style().label + "」 방식은 " + String.join(" · ", unsupported)
                        + " 을 만들지 않습니다. 끄거나 「" + Style.PLAIN.label + "」 를 고르세요.");
            }
        }
    }

    private static boolean hasMerge(Sheet s) {
        for (Col c : s.cols()) {
            if (c.merge()) {
                return true;
            }
        }
        return false;
    }

    /** 시트끼리 대조할 컬럼: 둘째 시트부터, 첫 시트 첫 컬럼과 필드 이름이 같은 컬럼(시트 번호, 컬럼 번호). */
    private static List<int[]> crossFields(Spec spec) {
        List<int[]> out = new ArrayList<>();
        String key = spec.sheets().get(0).cols().get(0).field();
        for (int i = 1; i < spec.sheets().size(); i++) {
            List<Col> cols = spec.sheets().get(i).cols();
            for (int c = 0; c < cols.size(); c++) {
                if (cols.get(c).field().equals(key)) {
                    out.add(new int[]{i, c});
                }
            }
        }
        return out;
    }

    private static Col find(Sheet s, String field) {
        for (Col c : s.cols()) {
            if (c.field().equals(field.strip())) {
                return c;
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- 이름

    static String cap(String s) {
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    static String lower(String s) {
        return Character.toLowerCase(s.charAt(0)) + s.substring(1);
    }

    /** PartItem → PART_ITEM */
    static String constant(String camel) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < camel.length(); i++) {
            char ch = camel.charAt(i);
            if (Character.isUpperCase(ch) && i > 0 && !Character.isUpperCase(camel.charAt(i - 1))) {
                b.append('_');
            }
            b.append(Character.toUpperCase(ch));
        }
        return b.toString();
    }

    private static String list(Sheet s) {
        return lower(s.dto()) + "List";
    }

    private static String headers(Sheet s) {
        return constant(s.dto()) + "_HEADERS";
    }

    private static String getter(Col c) {
        return "get" + cap(c.field()) + "()";
    }

    static String quote(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (char ch : s.toCharArray()) {
            switch (ch) {
                case '"' -> b.append("\\\"");
                case '\\' -> b.append("\\\\");
                case '\n' -> b.append("\\n");
                case '\r' -> b.append("\\r");
                case '\t' -> b.append("\\t");
                default -> b.append(ch);
            }
        }
        return b.append('"').toString();
    }

    /** 0 → A, 26 → AA */
    static String column(int index) {
        StringBuilder b = new StringBuilder();
        for (int n = index + 1; n > 0; n = (n - 1) / 26) {
            b.insert(0, (char) ('A' + (n - 1) % 26));
        }
        return b.toString();
    }

    private static boolean twoRow(Sheet s) {
        for (Col c : s.cols()) {
            if (!c.group().isBlank()) {
                return true;
            }
        }
        return false;
    }

    private static Set<ColType> types(Spec spec) {
        Set<ColType> out = new TreeSet<>();
        for (Sheet s : spec.sheets()) {
            for (Col c : s.cols()) {
                out.add(c.type());
            }
        }
        return out;
    }

    private static String headerArray(Sheet s, String name, boolean groups) {
        StringBuilder b = new StringBuilder(I1 + "private static final String[] " + name + " = {");
        for (int i = 0; i < s.cols().size(); i++) {
            Col c = s.cols().get(i);
            b.append(i == 0 ? "" : ", ").append(quote(groups && !c.group().isBlank() ? c.group().strip() : c.header().strip()));
        }
        return b.append("};\n").toString();
    }

    private static String file(Set<String> imports, String body) {
        StringBuilder b = new StringBuilder();
        for (String i : imports) {
            b.append("import ").append(i).append(";\n");
        }
        return b.append('\n').append(body).toString();
    }

    /** POI 5 밖의 판은 Java 8 프로젝트(스프링 부트 2 · javax.servlet)에 맞춘다. */
    private static boolean j8(Spec spec) {
        return spec.poi().java8();
    }

    private static String servlet(Spec spec) {
        return j8(spec) ? JAVAX_SERVLET : SERVLET;
    }

    /** URLEncoder.encode 의 문자셋 파라미터. Java 8 에는 Charset 을 받는 encode 가 없다. */
    private static String urlCharset(Spec spec) {
        return j8(spec) ? "StandardCharsets.UTF_8.name()" : "StandardCharsets.UTF_8";
    }

    private static String emptyList(Spec spec, Set<String> im) {
        if (j8(spec)) {
            im.add("java.util.Collections");
            return "Collections.emptyList()";
        }
        return "List.of()";
    }

    /** 앞뒤 공백 떼기: Java 8 에는 strip 이 없다. */
    private static String strip(Spec spec) {
        return j8(spec) ? "trim()" : "strip()";
    }

    // ---------------------------------------------------------------- 다운로드

    private static String download(Spec spec, String cls) {
        ExcelSpec.Download d = spec.down();
        Set<String> im = new TreeSet<>();
        StringBuilder b = new StringBuilder();
        boolean csv = d.format() == Format.CSV;
        String ext = csv ? ".csv" : ".xlsx";
        im.add("java.io.IOException");
        im.add("java.io.OutputStream");
        im.add("java.util.List");

        b.append("public class ").append(cls).append(" {\n\n");
        if (d.list()) {
            b.append(I1).append("private static final String FILE_NAME = ").append(quote(d.fileName().strip() + ext)).append(";\n");
        }
        if (d.template()) {
            b.append(I1).append("private static final String TEMPLATE_NAME = ").append(quote(d.fileName().strip() + "_양식" + ext)).append(";\n");
        }
        b.append(I1).append("private static final String CONTENT_TYPE = ").append(quote(csv ? CSV_TYPE : XLSX_TYPE)).append(";\n");
        if (d.format() == Format.SXSSF) {
            b.append(I1).append("private static final int WINDOW_ROWS = ").append(d.window()).append(";\n");
        }
        if (!csv && d.width() == Width.CHARS) {
            b.append(I1).append("private static final int MAX_WIDTH_CHARS = ").append(MAX_WIDTH_CHARS).append(";\n");
        }
        if (!csv) {
            b.append(I1).append("private static final int MAX_SHEET_NAME = 31;\n");
        }
        if (!csv && !d.splitField().isBlank()) {
            b.append(I1).append("private static final String EMPTY_SHEET = \"(없음)\";\n");
        }
        if (!csv && d.overflow()) {
            im.add("org.apache.poi.ss.SpreadsheetVersion");
            b.append(I1).append("private static final int MAX_SHEET_ROWS = SpreadsheetVersion.EXCEL2007.getMaxRows();\n");
        }
        for (Sheet s : spec.sheets()) {
            b.append(headerArray(s, headers(s), false));
            if (!csv && twoRow(s)) {
                b.append(headerArray(s, constant(s.dto()) + "_GROUPS", true));
            }
        }
        b.append('\n');

        String params = params(spec);
        String args = args(spec);
        if (d.list()) switch (d.output()) {
            case RESPONSE -> {
                im.add(servlet(spec));
                im.add("java.net.URLEncoder");
                im.add("java.nio.charset.StandardCharsets");
                b.append(I1).append("public static void download(HttpServletResponse response, ").append(params).append(") throws IOException {\n");
                b.append(I2).append("String encoded = URLEncoder.encode(FILE_NAME, ").append(urlCharset(spec)).append(").replace(\"+\", \"%20\");\n");
                b.append(I2).append("response.setContentType(CONTENT_TYPE);\n");
                b.append(I2).append("response.setHeader(\"Content-Disposition\", \"attachment; filename*=UTF-8''\" + encoded);\n");
                b.append(I2).append("write(response.getOutputStream(), ").append(args).append(");\n");
                b.append(I1).append("}\n\n");
            }
            case RESPONSE_ENTITY -> {
                im.add("java.io.ByteArrayOutputStream");
                im.add("java.nio.charset.StandardCharsets");
                im.add("org.springframework.http.ContentDisposition");
                im.add("org.springframework.http.HttpHeaders");
                im.add("org.springframework.http.MediaType");
                im.add("org.springframework.http.ResponseEntity");
                b.append(I1).append("public static ResponseEntity<byte[]> download(").append(params).append(") throws IOException {\n");
                b.append(I2).append("ByteArrayOutputStream out = new ByteArrayOutputStream();\n");
                b.append(I2).append("write(out, ").append(args).append(");\n");
                b.append(I2).append("ContentDisposition disposition = ContentDisposition.attachment().filename(FILE_NAME, StandardCharsets.UTF_8).build();\n");
                b.append(I2).append("return ResponseEntity.ok()\n");
                b.append(I4).append(".header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())\n");
                b.append(I4).append(".contentType(MediaType.parseMediaType(CONTENT_TYPE))\n");
                b.append(I4).append(".body(out.toByteArray());\n");
                b.append(I1).append("}\n\n");
            }
            case FILE -> {
                im.add("java.nio.file.Files");
                im.add("java.nio.file.Path");
                b.append(I1).append("public static Path save(Path folder, ").append(params).append(") throws IOException {\n");
                b.append(I2).append("Files.createDirectories(folder);\n");
                b.append(I2).append("Path file = folder.resolve(FILE_NAME);\n");
                b.append(I2).append("try (OutputStream out = Files.newOutputStream(file)) {\n");
                b.append(I3).append("write(out, ").append(args).append(");\n");
                b.append(I2).append("}\n");
                b.append(I2).append("return file;\n");
                b.append(I1).append("}\n\n");
            }
        }
        if (d.template()) {
            im.add("java.io.ByteArrayOutputStream");
            im.add("java.nio.charset.StandardCharsets");
            im.add("org.springframework.http.ContentDisposition");
            im.add("org.springframework.http.HttpHeaders");
            im.add("org.springframework.http.MediaType");
            im.add("org.springframework.http.ResponseEntity");
            StringBuilder empty = new StringBuilder();
            for (Sheet ignored : spec.sheets()) {
                empty.append(empty.isEmpty() ? "" : ", ").append(emptyList(spec, im));
            }
            b.append(I1).append("/** 업로드용 빈 양식: 헤더만 있는 파일. */\n");
            b.append(I1).append("public static ResponseEntity<byte[]> template() throws IOException {\n");
            b.append(I2).append("ByteArrayOutputStream out = new ByteArrayOutputStream();\n");
            b.append(I2).append("write(out, ").append(empty).append(");\n");
            b.append(I2).append("ContentDisposition disposition = ContentDisposition.attachment().filename(TEMPLATE_NAME, StandardCharsets.UTF_8).build();\n");
            b.append(I2).append("return ResponseEntity.ok()\n");
            b.append(I4).append(".header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())\n");
            b.append(I4).append(".contentType(MediaType.parseMediaType(CONTENT_TYPE))\n");
            b.append(I4).append(".body(out.toByteArray());\n");
            b.append(I1).append("}\n\n");
        }
        if (csv) {
            csvBody(spec.sheets().get(0), b, im);
        } else {
            xlsxBody(spec, b, im);
        }
        b.append("}\n");
        return file(im, b.toString());
    }

    private static String params(Spec spec) {
        StringBuilder b = new StringBuilder();
        for (Sheet s : spec.sheets()) {
            b.append(b.isEmpty() ? "" : ", ").append("List<").append(s.dto()).append("> ").append(list(s));
        }
        return b.toString();
    }

    private static String args(Spec spec) {
        StringBuilder b = new StringBuilder();
        for (Sheet s : spec.sheets()) {
            b.append(b.isEmpty() ? "" : ", ").append(list(s));
        }
        return b.toString();
    }

    private static void csvBody(Sheet s, StringBuilder b, Set<String> im) {
        im.add("java.io.BufferedWriter");
        im.add("java.io.OutputStreamWriter");
        im.add("java.io.Writer");
        im.add("java.nio.charset.StandardCharsets");
        for (Col c : s.cols()) {
            if (c.type() == ColType.DATETIME) {
                im.add("java.time.format.DateTimeFormatter");
                b.append(I1).append("private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern(\"yyyy-MM-dd HH:mm:ss\");\n\n");
                break;
            }
        }
        b.append(I1).append("public static void write(OutputStream out, List<").append(s.dto()).append("> ").append(list(s)).append(") throws IOException {\n");
        b.append(I2).append("Writer writer = new BufferedWriter(new OutputStreamWriter(out, StandardCharsets.UTF_8));\n");
        b.append(I2).append("writer.write('\\uFEFF');\n");
        b.append(I2).append("line(writer, ").append(headers(s)).append(");\n");
        b.append(I2).append("for (").append(s.dto()).append(" row : ").append(list(s)).append(") {\n");
        b.append(I3).append("line(writer, new String[]{\n");
        for (int i = 0; i < s.cols().size(); i++) {
            Col c = s.cols().get(i);
            String v = "row." + getter(c);
            String text = switch (c.type()) {
                case STRING, YN -> v;
                case MONEY, DECIMAL, PERCENT -> v + " == null ? null : " + v + ".toPlainString()";
                case DATETIME -> v + " == null ? null : " + v + ".format(DATE_TIME)";
                default -> v + " == null ? null : " + v + ".toString()";
            };
            b.append(I5).append(text).append(i + 1 < s.cols().size() ? "," : "").append('\n');
        }
        b.append(I3).append("});\n");
        b.append(I2).append("}\n");
        b.append(I2).append("writer.flush();\n");
        b.append(I1).append("}\n\n");
        b.append(I1).append("private static void line(Writer writer, String[] values) throws IOException {\n");
        b.append(I2).append("for (int i = 0; i < values.length; i++) {\n");
        b.append(I3).append("if (i > 0) {\n");
        b.append(I4).append("writer.write(',');\n");
        b.append(I3).append("}\n");
        b.append(I3).append("writer.write(field(values[i]));\n");
        b.append(I2).append("}\n");
        b.append(I2).append("writer.write(\"\\r\\n\");\n");
        b.append(I1).append("}\n\n");
        b.append(I1).append("/** 엑셀이 수식으로 읽는 =, +, -, @ 로 시작하는 값은 앞에 ' 를 붙인다. 쉼표 · 따옴표 · 줄바꿈이 있으면 따옴표로 감싼다. */\n");
        b.append(I1).append("private static String field(String value) {\n");
        b.append(I2).append("if (value == null || value.isEmpty()) {\n");
        b.append(I3).append("return \"\";\n");
        b.append(I2).append("}\n");
        b.append(I2).append("String text = \"=+-@\".indexOf(value.charAt(0)) >= 0 ? \"'\" + value : value;\n");
        b.append(I2).append("if (text.contains(\",\") || text.contains(\"\\\"\") || text.contains(\"\\n\") || text.contains(\"\\r\")) {\n");
        b.append(I3).append("return \"\\\"\" + text.replace(\"\\\"\", \"\\\"\\\"\") + \"\\\"\";\n");
        b.append(I2).append("}\n");
        b.append(I2).append("return text;\n");
        b.append(I1).append("}\n");
    }

    private static void xlsxBody(Spec spec, StringBuilder b, Set<String> im) {
        ExcelSpec.Download d = spec.down();
        boolean sx = d.format() == Format.SXSSF;
        boolean widths = d.width() == Width.CHARS;
        im.add("org.apache.poi.ss.usermodel.Cell");
        im.add("org.apache.poi.ss.usermodel.CellStyle");
        im.add("org.apache.poi.ss.usermodel.Row");
        im.add("org.apache.poi.ss.usermodel.Workbook");
        im.add("org.apache.poi.ss.util.WorkbookUtil");
        im.add(sx ? "org.apache.poi.xssf.streaming.SXSSFWorkbook" : "org.apache.poi.xssf.usermodel.XSSFWorkbook");

        // write
        b.append(I1).append("public static void write(OutputStream out, ").append(params(spec)).append(") throws IOException {\n");
        if (sx) {
            b.append(I2).append("try (SXSSFWorkbook wb = new SXSSFWorkbook(WINDOW_ROWS)) {\n");
            b.append(I3).append("try {\n");
        } else {
            b.append(I2).append("try (XSSFWorkbook wb = new XSSFWorkbook()) {\n");
        }
        String in = sx ? I4 : I3;
        b.append(in).append("Styles styles = new Styles(wb);\n");
        if (!d.splitField().isBlank()) {
            Sheet s = spec.sheets().get(0);
            Col key = find(s, d.splitField());
            im.add("java.util.ArrayList");
            im.add("java.util.LinkedHashMap");
            im.add("java.util.Map");
            b.append(in).append("Map<String, List<").append(s.dto()).append(">> bySheet = new LinkedHashMap<>();\n");
            b.append(in).append("for (").append(s.dto()).append(" row : ").append(list(s)).append(") {\n");
            b.append(in).append(I1).append("String key = row.").append(getter(key)).append(" == null ? EMPTY_SHEET : String.valueOf(row.").append(getter(key)).append(");\n");
            b.append(in).append(I1).append("bySheet.computeIfAbsent(key, k -> new ArrayList<>()).add(row);\n");
            b.append(in).append("}\n");
            b.append(in).append("if (bySheet.isEmpty()) {\n");
            b.append(in).append(I1).append(sheetCall(d, s)).append("(wb, styles, ").append(quote(s.name().strip())).append(", ").append(list(s)).append(");\n");
            b.append(in).append("}\n");
            b.append(in).append("for (Map.Entry<String, List<").append(s.dto()).append(">> e : bySheet.entrySet()) {\n");
            b.append(in).append(I1).append(sheetCall(d, s)).append("(wb, styles, e.getKey(), e.getValue());\n");
            b.append(in).append("}\n");
        } else {
            for (Sheet s : spec.sheets()) {
                b.append(in).append(sheetCall(d, s)).append("(wb, styles, ").append(quote(s.name().strip())).append(", ").append(list(s)).append(");\n");
            }
        }
        b.append(in).append("wb.write(out);\n");
        if (sx) {
            b.append(I3).append("} finally {\n");
            b.append(I4).append("wb.dispose();\n");
            b.append(I3).append("}\n");
        }
        b.append(I2).append("}\n");
        b.append(I1).append("}\n\n");

        for (Sheet s : spec.sheets()) {
            if (d.overflow()) {
                overflow(s, d, b);
            }
            sheet(s, d, b, im);
        }
        if (d.overflow()) {
            nextSheetName(b);
        }
        cellHelpers(spec, widths, b, im);
        safeName(spec, b);
        styles(spec, b, im);
    }

    private static String sheetCall(ExcelSpec.Download d, Sheet s) {
        return "write" + s.dto() + (d.overflow() ? "Sheets" : "Sheet");
    }

    private static int headerRows(Sheet s) {
        return twoRow(s) ? 2 : 1;
    }

    private static void overflow(Sheet s, ExcelSpec.Download d, StringBuilder b) {
        int reserved = headerRows(s) + (d.sumRow() && hasNumber(s) ? 1 : 0);
        b.append(I1).append("/** 한 시트 최대 행 수를 넘으면 「이름_2」 · 「이름_3」 시트로 이어 쓴다. */\n");
        b.append(I1).append("private static void write").append(s.dto()).append("Sheets(Workbook wb, Styles styles, String sheetName, List<")
                .append(s.dto()).append("> rows) {\n");
        b.append(I2).append("int perSheet = MAX_SHEET_ROWS - ").append(reserved).append(";\n");
        b.append(I2).append("int no = 1;\n");
        b.append(I2).append("int from = 0;\n");
        b.append(I2).append("String first = sheetName;\n");
        b.append(I2).append("do {\n");
        b.append(I3).append("int to = Math.min(rows.size(), from + perSheet);\n");
        b.append(I3).append("write").append(s.dto()).append("Sheet(wb, styles, no == 1 ? sheetName : nextSheetName(first, no), rows.subList(from, to));\n");
        b.append(I3).append("if (no == 1) {\n");
        b.append(I4).append("first = wb.getSheetAt(wb.getNumberOfSheets() - 1).getSheetName();\n");
        b.append(I3).append("}\n");
        b.append(I3).append("from = to;\n");
        b.append(I3).append("no++;\n");
        b.append(I2).append("} while (from < rows.size());\n");
        b.append(I1).append("}\n\n");
    }

    /** 다운로드 「다음 시트」 와 업로드 「이어진 시트」 가 같은 이름 규칙을 쓴다. */
    private static void nextSheetName(StringBuilder b) {
        b.append(I1).append("/** 「이름_2」 · 「이름_3」: 시트 이름 31자 안에 들도록 첫 시트 이름 뒤를 잘라 _번호를 붙인다. */\n");
        b.append(I1).append("private static String nextSheetName(String first, int no) {\n");
        b.append(I2).append("String suffix = \"_\" + no;\n");
        b.append(I2).append("return first.substring(0, Math.min(first.length(), MAX_SHEET_NAME - suffix.length())) + suffix;\n");
        b.append(I1).append("}\n\n");
    }

    private static boolean hasNumber(Sheet s) {
        for (Col c : s.cols()) {
            if (c.type().numeric()) {
                return true;
            }
        }
        return false;
    }

    private static void sheet(Sheet s, ExcelSpec.Download d, StringBuilder b, Set<String> im) {
        boolean sx = d.format() == Format.SXSSF;
        boolean widths = d.width() == Width.CHARS;
        int hr = headerRows(s);
        String h = headers(s);
        b.append(I1).append("private static void write").append(s.dto()).append("Sheet(Workbook wb, Styles styles, String sheetName, List<")
                .append(s.dto()).append("> rows) {\n");
        im.add("org.apache.poi.ss.usermodel.Sheet");
        b.append(I2).append("Sheet sheet = wb.createSheet(safeSheetName(wb, sheetName));\n");
        if (sx && d.width() == Width.AUTO) {
            im.add("org.apache.poi.xssf.streaming.SXSSFSheet");
            b.append(I2).append("((SXSSFSheet) sheet).trackAllColumnsForAutoSizing();\n");
        }
        if (hr == 2) {
            im.add("org.apache.poi.ss.util.CellRangeAddress");
            String g = constant(s.dto()) + "_GROUPS";
            b.append(I2).append("Row groupRow = sheet.createRow(0);\n");
            b.append(I2).append("Row headerRow = sheet.createRow(1);\n");
            b.append(I2).append("for (int c = 0; c < ").append(h).append(".length; c++) {\n");
            b.append(I3).append("Cell top = groupRow.createCell(c);\n");
            b.append(I3).append("top.setCellValue(").append(g).append("[c]);\n");
            b.append(I3).append("top.setCellStyle(styles.header);\n");
            b.append(I3).append("Cell cell = headerRow.createCell(c);\n");
            b.append(I3).append("cell.setCellValue(").append(h).append("[c]);\n");
            b.append(I3).append("cell.setCellStyle(styles.header);\n");
            b.append(I2).append("}\n");
            List<Col> cols = s.cols();
            for (int i = 0; i < cols.size(); ) {
                String group = cols.get(i).group().strip();
                if (group.isEmpty()) {
                    b.append(I2).append("sheet.addMergedRegion(new CellRangeAddress(0, 1, ").append(i).append(", ").append(i).append("));\n");
                    i++;
                    continue;
                }
                int end = i;
                while (end + 1 < cols.size() && cols.get(end + 1).group().strip().equals(group)) {
                    end++;
                }
                if (end > i) {
                    b.append(I2).append("sheet.addMergedRegion(new CellRangeAddress(0, 0, ").append(i).append(", ").append(end).append("));\n");
                }
                i = end + 1;
            }
        } else {
            b.append(I2).append("Row headerRow = sheet.createRow(0);\n");
            b.append(I2).append("for (int c = 0; c < ").append(h).append(".length; c++) {\n");
            b.append(I3).append("Cell cell = headerRow.createCell(c);\n");
            b.append(I3).append("cell.setCellValue(").append(h).append("[c]);\n");
            b.append(I3).append("cell.setCellStyle(styles.header);\n");
            b.append(I2).append("}\n");
        }
        if (widths) {
            b.append(I2).append("int[] widths = new int[").append(h).append(".length];\n");
            b.append(I2).append("for (int c = 0; c < ").append(h).append(".length; c++) {\n");
            b.append(I3).append("widths[c] = displayWidth(").append(h).append("[c]);\n");
            b.append(I2).append("}\n");
        }
        String w = widths ? ", widths" : "";
        List<Integer> merges = new ArrayList<>();
        for (int i = 0; i < s.cols().size(); i++) {
            if (s.cols().get(i).merge()) {
                merges.add(i);
                b.append(I2).append("String prev").append(i).append(" = null;\n");
                b.append(I2).append("int start").append(i).append(" = ").append(hr).append(";\n");
            }
        }
        if (!merges.isEmpty()) {
            im.add("java.util.Objects");
            im.add("org.apache.poi.ss.util.CellRangeAddress");
        }
        b.append(I2).append("int r = ").append(hr).append(";\n");
        b.append(I2).append("for (").append(s.dto()).append(" row : rows) {\n");
        for (int i : merges) {
            Col c = s.cols().get(i);
            b.append(I3).append("String key").append(i).append(" = Objects.toString(row.").append(getter(c)).append(", \"\");\n");
            b.append(I3).append("if (r > ").append(hr).append(" && !key").append(i).append(".equals(prev").append(i).append(")) {\n");
            b.append(I4).append("merge(sheet, start").append(i).append(", r - 1, ").append(i).append(");\n");
            b.append(I4).append("start").append(i).append(" = r;\n");
            b.append(I3).append("}\n");
            b.append(I3).append("prev").append(i).append(" = key").append(i).append(";\n");
        }
        b.append(I3).append("Row line = sheet.createRow(r++);\n");
        for (int i = 0; i < s.cols().size(); i++) {
            Col c = s.cols().get(i);
            b.append(I3).append(helper(c.type())).append("(line, ").append(i).append(", row.").append(getter(c)).append(", styles.")
                    .append(style(c.type())).append(w).append(");\n");
        }
        b.append(I2).append("}\n");
        for (int i : merges) {
            b.append(I2).append("merge(sheet, start").append(i).append(", r - 1, ").append(i).append(");\n");
        }
        if (d.sumRow() && hasNumber(s)) {
            b.append(I2).append("if (r > ").append(hr).append(") {\n");
            b.append(I3).append("Row sum = sheet.createRow(r);\n");
            if (!s.cols().get(0).type().numeric()) {
                b.append(I3).append("Cell label = sum.createCell(0);\n");
                b.append(I3).append("label.setCellValue(\"합계\");\n");
                b.append(I3).append("label.setCellStyle(styles.header);\n");
            }
            for (int i = 0; i < s.cols().size(); i++) {
                Col c = s.cols().get(i);
                if (!c.type().numeric()) {
                    continue;
                }
                String col = column(i);
                b.append(I3).append("Cell sum").append(i).append(" = sum.createCell(").append(i).append(");\n");
                b.append(I3).append("sum").append(i).append(".setCellFormula(\"SUM(").append(col).append(hr + 1).append(':').append(col).append("\" + r + \")\");\n");
                b.append(I3).append("sum").append(i).append(".setCellStyle(styles.").append(style(c.type())).append(");\n");
            }
            b.append(I2).append("}\n");
        }
        if (d.freeze()) {
            b.append(I2).append("sheet.createFreezePane(0, ").append(hr).append(");\n");
        }
        if (d.filter()) {
            im.add("org.apache.poi.ss.util.CellRangeAddress");
            b.append(I2).append("sheet.setAutoFilter(new CellRangeAddress(").append(hr - 1).append(", ").append(hr - 1).append(", 0, ").append(h).append(".length - 1));\n");
        }
        if (widths) {
            b.append(I2).append("for (int c = 0; c < widths.length; c++) {\n");
            b.append(I3).append("sheet.setColumnWidth(c, Math.min(MAX_WIDTH_CHARS, widths[c] + 2) * 256);\n");
            b.append(I2).append("}\n");
        } else if (d.width() == Width.AUTO) {
            b.append(I2).append("for (int c = 0; c < ").append(h).append(".length; c++) {\n");
            b.append(I3).append("sheet.autoSizeColumn(c);\n");
            b.append(I2).append("}\n");
        }
        b.append(I1).append("}\n\n");
        if (!merges.isEmpty()) {
            b.append(I1).append("private static void merge(Sheet sheet, int first, int last, int column) {\n");
            b.append(I2).append("if (last > first) {\n");
            b.append(I3).append("sheet.addMergedRegion(new CellRangeAddress(first, last, column, column));\n");
            b.append(I2).append("}\n");
            b.append(I1).append("}\n\n");
        }
    }

    private static String helper(ColType t) {
        return switch (t) {
            case STRING, YN -> "text";
            case INT, LONG, MONEY, DECIMAL, PERCENT -> "number";
            case DATE -> "date";
            case DATETIME -> "dateTime";
        };
    }

    private static String style(ColType t) {
        return switch (t) {
            case STRING, YN -> "text";
            case INT, LONG -> "integer";
            case MONEY -> "money";
            case DECIMAL -> "decimal";
            case PERCENT -> "percent";
            case DATE -> "date";
            case DATETIME -> "dateTime";
        };
    }

    private static void cellHelpers(Spec spec, boolean widths, StringBuilder b, Set<String> im) {
        Set<String> done = new HashSet<>();
        String wp = widths ? ", int[] widths" : "";
        for (ColType t : types(spec)) {
            String name = helper(t);
            if (!done.add(name)) {
                continue;
            }
            switch (name) {
                case "text" -> {
                    b.append(I1).append("private static void text(Row line, int c, String value, CellStyle style").append(wp).append(") {\n");
                    open(b);
                    b.append(I2).append("cell.setCellValue(value);\n");
                    if (widths) {
                        b.append(I2).append("widths[c] = Math.max(widths[c], displayWidth(value));\n");
                    }
                }
                case "number" -> {
                    b.append(I1).append("private static void number(Row line, int c, Number value, CellStyle style").append(wp).append(") {\n");
                    open(b);
                    b.append(I2).append("cell.setCellValue(value.doubleValue());\n");
                    if (widths) {
                        b.append(I2).append("String shown = value.toString();\n");
                        b.append(I2).append("widths[c] = Math.max(widths[c], shown.length() + shown.length() / 3);\n");
                    }
                }
                case "date" -> {
                    im.add("java.time.LocalDate");
                    b.append(I1).append("private static void date(Row line, int c, LocalDate value, CellStyle style").append(wp).append(") {\n");
                    open(b);
                    if (spec.poi() == Poi.V3) {
                        im.add("java.time.ZoneId");
                        im.add("java.util.Date");
                        b.append(I2).append("cell.setCellValue(Date.from(value.atStartOfDay(ZoneId.systemDefault()).toInstant()));\n");
                    } else {
                        b.append(I2).append("cell.setCellValue(value);\n");
                    }
                    if (widths) {
                        b.append(I2).append("widths[c] = Math.max(widths[c], 10);\n");
                    }
                }
                default -> {
                    im.add("java.time.LocalDateTime");
                    b.append(I1).append("private static void dateTime(Row line, int c, LocalDateTime value, CellStyle style").append(wp).append(") {\n");
                    open(b);
                    if (spec.poi() == Poi.V3) {
                        im.add("java.time.ZoneId");
                        im.add("java.util.Date");
                        b.append(I2).append("cell.setCellValue(Date.from(value.atZone(ZoneId.systemDefault()).toInstant()));\n");
                    } else {
                        b.append(I2).append("cell.setCellValue(value);\n");
                    }
                    if (widths) {
                        b.append(I2).append("widths[c] = Math.max(widths[c], 19);\n");
                    }
                }
            }
            b.append(I1).append("}\n\n");
        }
        if (widths) {
            b.append(I1).append("/** 한글 · 한자 등 넓은 문자는 2칸으로 센다. */\n");
            b.append(I1).append("private static int displayWidth(String value) {\n");
            b.append(I2).append("int width = 0;\n");
            b.append(I2).append("for (int i = 0; i < value.length(); i++) {\n");
            b.append(I3).append("width += value.charAt(i) > 0x2E7F ? 2 : 1;\n");
            b.append(I2).append("}\n");
            b.append(I2).append("return width;\n");
            b.append(I1).append("}\n\n");
        }
    }

    private static void open(StringBuilder b) {
        b.append(I2).append("Cell cell = line.createCell(c);\n");
        b.append(I2).append("cell.setCellStyle(style);\n");
        b.append(I2).append("if (value == null) {\n");
        b.append(I3).append("return;\n");
        b.append(I2).append("}\n");
    }

    private static void safeName(Spec spec, StringBuilder b) {
        b.append(I1).append("/** 시트 이름에 못 쓰는 문자(/ \\\\ ? * [ ] :)와 31자 넘는 부분을 고치고, 이미 있는 이름이면 뒤에 _2 · _3 을 붙인다. */\n");
        b.append(I1).append("private static String safeSheetName(Workbook wb, String name) {\n");
        if (j8(spec)) {
            b.append(I2).append("String base = WorkbookUtil.createSafeSheetName(name == null || name.trim().isEmpty() ? \"Sheet\" : name.trim());\n");
        } else {
            b.append(I2).append("String base = WorkbookUtil.createSafeSheetName(name == null || name.isBlank() ? \"Sheet\" : name.strip());\n");
        }
        b.append(I2).append("String candidate = base;\n");
        b.append(I2).append("for (int no = 2; wb.getSheet(candidate) != null; no++) {\n");
        b.append(I3).append("String suffix = \"_\" + no;\n");
        b.append(I3).append("candidate = base.substring(0, Math.min(base.length(), MAX_SHEET_NAME - suffix.length())) + suffix;\n");
        b.append(I2).append("}\n");
        b.append(I2).append("return candidate;\n");
        b.append(I1).append("}\n\n");
    }

    private static void styles(Spec spec, StringBuilder b, Set<String> im) {
        boolean deco = spec.down().headerStyle();
        im.add("org.apache.poi.ss.usermodel.DataFormat");
        im.add("org.apache.poi.ss.usermodel.Font");
        im.add("org.apache.poi.ss.usermodel.HorizontalAlignment");
        im.add("org.apache.poi.ss.usermodel.VerticalAlignment");
        if (deco) {
            im.add("org.apache.poi.ss.usermodel.BorderStyle");
            im.add("org.apache.poi.ss.usermodel.FillPatternType");
            im.add("org.apache.poi.ss.usermodel.IndexedColors");
        }
        Set<String> fields = new TreeSet<>();
        for (ColType t : types(spec)) {
            fields.add(style(t));
        }
        b.append(I1).append("/** 셀 스타일은 시트 · 행마다 만들지 않고 파일 하나에 한 번만 만든다(엑셀 스타일 수 제한). */\n");
        b.append(I1).append("private static final class Styles {\n");
        b.append(I2).append("final CellStyle header;\n");
        for (String f : fields) {
            b.append(I2).append("final CellStyle ").append(f).append(";\n");
        }
        b.append('\n');
        b.append(I2).append("Styles(Workbook wb) {\n");
        b.append(I3).append("DataFormat format = wb.createDataFormat();\n");
        b.append(I3).append("Font bold = wb.createFont();\n");
        b.append(I3).append("bold.setBold(true);\n");
        b.append(I3).append("header = wb.createCellStyle();\n");
        b.append(I3).append("header.setFont(bold);\n");
        b.append(I3).append("header.setAlignment(HorizontalAlignment.CENTER);\n");
        b.append(I3).append("header.setVerticalAlignment(VerticalAlignment.CENTER);\n");
        if (deco) {
            b.append(I3).append("header.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());\n");
            b.append(I3).append("header.setFillPattern(FillPatternType.SOLID_FOREGROUND);\n");
            b.append(I3).append("border(header);\n");
        }
        for (ColType t : types(spec)) {
            String f = style(t);
            if (!fields.remove(f)) {
                continue;
            }
            b.append(I3).append(f).append(" = data(wb, ").append(t.format == null ? "null" : "format.getFormat(" + quote(t.format) + ")").append(");\n");
        }
        b.append(I2).append("}\n\n");
        b.append(I2).append("private static CellStyle data(Workbook wb, Short format) {\n");
        b.append(I3).append("CellStyle style = wb.createCellStyle();\n");
        b.append(I3).append("style.setVerticalAlignment(VerticalAlignment.CENTER);\n");
        b.append(I3).append("if (format != null) {\n");
        b.append(I4).append("style.setDataFormat(format);\n");
        b.append(I3).append("}\n");
        if (deco) {
            b.append(I3).append("border(style);\n");
        }
        b.append(I3).append("return style;\n");
        b.append(I2).append("}\n");
        if (deco) {
            b.append('\n');
            b.append(I2).append("private static void border(CellStyle style) {\n");
            b.append(I3).append("style.setBorderTop(BorderStyle.THIN);\n");
            b.append(I3).append("style.setBorderBottom(BorderStyle.THIN);\n");
            b.append(I3).append("style.setBorderLeft(BorderStyle.THIN);\n");
            b.append(I3).append("style.setBorderRight(BorderStyle.THIN);\n");
            b.append(I2).append("}\n");
        }
        b.append(I1).append("}\n");
    }

    // ---------------------------------------------------------------- 컨트롤러

    private static String path(Spec spec, String base) {
        return quote(spec.basePath().isBlank() ? "/api/" + lower(base) : spec.basePath().strip());
    }

    private static boolean exportFolder(Spec spec) {
        return spec.download() && spec.down().list() && spec.down().output() == Output.FILE;
    }

    /** 컨트롤러 머리: 클래스 선언 · 서비스 필드 · 생성자(파일로 저장이면 저장 폴더도). */
    private static void controllerHead(Spec spec, String base, Set<String> im, StringBuilder b) {
        String svc = base + "Service";
        String var = lower(svc);
        String name = controllerName(spec, base);
        im.add("org.springframework.web.bind.annotation.RequestMapping");
        im.add("org.springframework.web.bind.annotation.RestController");
        b.append("@RestController\n");
        b.append("@RequestMapping(").append(path(spec, base)).append(")\n");
        b.append("public class ").append(name).append(" {\n\n");
        b.append(I1).append("private final ").append(svc).append(' ').append(var).append(";\n");
        if (exportFolder(spec)) {
            im.add("java.nio.file.Path");
            im.add("org.springframework.beans.factory.annotation.Value");
            b.append(I1).append("private final Path exportFolder;\n\n");
            b.append(I1).append("public ").append(name).append('(').append(svc).append(' ').append(var)
                    .append(", @Value(\"${excel.export-folder}\") Path exportFolder) {\n");
            b.append(I2).append("this.").append(var).append(" = ").append(var).append(";\n");
            b.append(I2).append("this.exportFolder = exportFolder;\n");
        } else {
            b.append('\n');
            b.append(I1).append("public ").append(name).append('(').append(svc).append(' ').append(var).append(") {\n");
            b.append(I2).append("this.").append(var).append(" = ").append(var).append(";\n");
        }
        b.append(I1).append("}\n");
    }

    /** DTO 마다 클래스 방식 컨트롤러: 다운로드 · 업로드 중 고른 엔드포인트만. */
    private static String controller(Spec spec, String base) {
        Set<String> im = new TreeSet<>();
        im.add("java.io.IOException");
        StringBuilder b = new StringBuilder();
        controllerHead(spec, base, im, b);
        String var = lower(base + "Service");
        if (spec.download()) {
            ExcelSpec.Download d = spec.down();
            String cls = base + "Excel";
            StringBuilder call = new StringBuilder();
            for (Sheet s : spec.sheets()) {
                call.append(call.isEmpty() ? "" : ", ").append(var).append(".find").append(s.dto()).append("ExcelList()");
            }
            if (d.list()) {
                im.add("org.springframework.web.bind.annotation.GetMapping");
                b.append('\n');
                switch (d.output()) {
                    case RESPONSE -> {
                        im.add(servlet(spec));
                        b.append(I1).append("/** 엑셀 다운로드 */\n");
                        b.append(I1).append("@GetMapping(\"/excel\")\n");
                        b.append(I1).append("public void download(HttpServletResponse response) throws IOException {\n");
                        b.append(I2).append(cls).append(".download(response, ").append(call).append(");\n");
                    }
                    case RESPONSE_ENTITY -> {
                        im.add("org.springframework.http.ResponseEntity");
                        b.append(I1).append("/** 엑셀 다운로드 */\n");
                        b.append(I1).append("@GetMapping(\"/excel\")\n");
                        b.append(I1).append("public ResponseEntity<byte[]> download() throws IOException {\n");
                        b.append(I2).append("return ").append(cls).append(".download(").append(call).append(");\n");
                    }
                    case FILE -> {
                        b.append(I1).append("/** 엑셀 파일 만들기 (서버 폴더에 저장하고 파일 이름을 돌려준다) */\n");
                        b.append(I1).append("@GetMapping(\"/excel/export\")\n");
                        b.append(I1).append("public String export() throws IOException {\n");
                        b.append(I2).append("return ").append(cls).append(".save(exportFolder, ").append(call).append(").getFileName().toString();\n");
                    }
                }
                b.append(I1).append("}\n");
            }
            if (d.template()) {
                im.add("org.springframework.http.ResponseEntity");
                im.add("org.springframework.web.bind.annotation.GetMapping");
                b.append('\n');
                b.append(I1).append("/** 업로드용 빈 양식 다운로드 */\n");
                b.append(I1).append("@GetMapping(\"/excel/template\")\n");
                b.append(I1).append("public ResponseEntity<byte[]> template() throws IOException {\n");
                b.append(I2).append("return ").append(cls).append(".template();\n");
                b.append(I1).append("}\n");
            }
        }
        if (spec.upload()) {
            uploadEndpoints(spec, base, im, b);
        }
        b.append("}\n");
        return file(im, b.toString());
    }

    private static void uploadEndpoints(Spec spec, String base, Set<String> im, StringBuilder b) {
        ExcelSpec.Upload u = spec.up();
        String var = lower(base + "Service");
        String cls = base + "Upload";
        im.add("org.springframework.http.MediaType");
        im.add("org.springframework.web.bind.annotation.PostMapping");
        im.add("org.springframework.web.bind.annotation.RequestParam");
        im.add("org.springframework.web.multipart.MultipartFile");
        StringBuilder codes = new StringBuilder();
        for (Sheet s : spec.sheets()) {
            for (Col c : s.cols()) {
                if (c.code()) {
                    codes.append(", ").append(var).append(".find").append(cap(codeVar(spec, s, c))).append("()");
                }
            }
        }
        String read = "result = " + cls + ".read(file" + codes + ");";
        StringBuilder save = new StringBuilder();
        for (Sheet s : spec.sheets()) {
            save.append(I2).append(var).append(".save").append(s.dto()).append("List(result.get").append(cap(resultList(spec, s))).append("());\n");
        }
        String consumes = "@PostMapping(value = \"/excel\", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)\n";
        b.append('\n');
        switch (u.result()) {
            case ERRORS_ONLY -> {
                im.add("java.util.List");
                im.add("org.springframework.http.ResponseEntity");
                b.append(I1).append("/** 엑셀 업로드: 에러가 한 건이라도 있으면 저장하지 않고 400 + 에러 목록, 없으면 저장하고 200 + 빈 목록 */\n");
                b.append(I1).append(consumes);
                b.append(I1).append("public ResponseEntity<List<").append(cls).append(".UploadError>> upload(@RequestParam(\"file\") MultipartFile file) throws IOException {\n");
                b.append(I2).append(cls).append(".UploadResult ").append(read).append('\n');
                b.append(I2).append("if (result.hasError()) {\n");
                b.append(I3).append("return ResponseEntity.badRequest().body(result.getErrorList());\n");
                b.append(I2).append("}\n");
                b.append(save);
                b.append(I2).append("return ResponseEntity.ok(").append(emptyList(spec, im)).append(");\n");
                b.append(I1).append("}\n");
            }
            case SPLIT -> {
                im.add("java.util.List");
                im.add("org.springframework.web.bind.annotation.RequestBody");
                b.append(I1).append("/** 엑셀 확인: 저장하지 않고 정상 목록 · 에러 목록 · 전체 건수를 돌려준다 */\n");
                b.append(I1).append(consumes.replace("/excel\"", "/excel/check\""));
                b.append(I1).append("public ").append(cls).append(".UploadResult check(@RequestParam(\"file\") MultipartFile file) throws IOException {\n");
                b.append(I2).append("return ").append(cls).append(".read(file").append(codes).append(");\n");
                b.append(I1).append("}\n");
                saveEndpoints(spec, var, b);
            }
            case PARTIAL -> {
                b.append(I1).append("/** 엑셀 업로드: 정상 행만 저장하고 정상 목록 · 에러 목록 · 전체 건수를 돌려준다 */\n");
                b.append(I1).append(consumes);
                b.append(I1).append("public ").append(cls).append(".UploadResult upload(@RequestParam(\"file\") MultipartFile file) throws IOException {\n");
                b.append(I2).append(cls).append(".UploadResult ").append(read).append('\n');
                b.append(save);
                b.append(I2).append("return result;\n");
                b.append(I1).append("}\n");
            }
            case MARKED_FILE -> {
                im.add(servlet(spec));
                im.add("java.net.URLEncoder");
                im.add("java.nio.charset.StandardCharsets");
                b.append(I1).append("/** 엑셀 업로드: 에러가 없으면 저장하고 204, 있으면 에러를 표시한 엑셀을 내려준다(저장 안 함) */\n");
                b.append(I1).append(consumes);
                b.append(I1).append("public void upload(@RequestParam(\"file\") MultipartFile file, HttpServletResponse response) throws IOException {\n");
                b.append(I2).append(cls).append(".UploadResult ").append(read).append('\n');
                b.append(I2).append("if (!result.hasError()) {\n");
                b.append(save.toString().replace(I2, I3));
                b.append(I3).append("response.setStatus(HttpServletResponse.SC_NO_CONTENT);\n");
                b.append(I3).append("return;\n");
                b.append(I2).append("}\n");
                markedResponse(spec, b);
                b.append(I2).append(cls).append(".writeMarked(file, result.getErrorList(), response.getOutputStream());\n");
                b.append(I1).append("}\n");
            }
        }
    }

    private static void markedResponse(Spec spec, StringBuilder b) {
        b.append(I2).append("String name = URLEncoder.encode(\"에러_\" + file.getOriginalFilename(), ").append(urlCharset(spec)).append(").replace(\"+\", \"%20\");\n");
        b.append(I2).append("response.setContentType(file.getContentType() == null ? \"application/octet-stream\" : file.getContentType());\n");
        b.append(I2).append("response.setHeader(\"Content-Disposition\", \"attachment; filename*=UTF-8''\" + name);\n");
    }

    /** 미리 보기 뒤 저장(SPLIT): 시트마다 저장 엔드포인트. */
    private static void saveEndpoints(Spec spec, String var, StringBuilder b) {
        for (Sheet s : spec.sheets()) {
            b.append('\n');
            b.append(I1).append("/** 확인한 정상 목록 저장 */\n");
            b.append(I1).append("@PostMapping(\"/excel/").append(multi(spec) ? lower(s.dto()) + "/" : "").append("save\")\n");
            b.append(I1).append("public void save").append(multi(spec) ? s.dto() : "").append("(@RequestBody List<").append(s.dto()).append("> rows) {\n");
            b.append(I2).append(var).append(".save").append(s.dto()).append("List(rows);\n");
            b.append(I1).append("}\n");
        }
    }

    // ---------------------------------------------------------------- 공통 ExcelUtil · 어노테이션 방식

    /** 시트 컬럼 정의 식: 공통 ExcelUtil 이면 PartExcelColumns.part(), 어노테이션이면 ExcelColumnReader.of(Part.class). */
    private static String columnsOf(Spec spec, String base, Sheet s) {
        return spec.style() == Style.UTIL ? base + "ExcelColumns." + lower(s.dto()) + "()" : "ExcelColumnReader.of(" + s.dto() + ".class)";
    }

    /** 코드 값 키: 시트가 하나면 필드 이름, 여럿이면 DTO + 필드(예: vendorGrade). */
    private static String codeKey(Spec spec, Sheet s, Col c) {
        String v = codeVar(spec, s, c);
        return v.substring(0, v.length() - "Codes".length());
    }

    private static String utilColumns(Spec spec, String base) {
        Set<String> im = new TreeSet<>();
        im.add("java.util.List");
        StringBuilder b = new StringBuilder();
        b.append("/** 엑셀 컬럼 정의: 다운로드 · 업로드가 같이 쓴다. 순서가 엑셀 컬럼 순서다. */\n");
        b.append("public final class ").append(base).append("ExcelColumns {\n\n");
        b.append(I1).append("private ").append(base).append("ExcelColumns() {\n");
        b.append(I1).append("}\n");
        for (Sheet s : spec.sheets()) {
            b.append('\n');
            b.append(I1).append("/** 「").append(s.name().strip()).append("」 시트 */\n");
            b.append(I1).append("public static List<ExcelUtil.Column<").append(s.dto()).append(">> ").append(lower(s.dto())).append("() {\n");
            b.append(I2).append("return List.of(\n");
            for (int i = 0; i < s.cols().size(); i++) {
                Col c = s.cols().get(i);
                String factory = switch (c.type()) {
                    case STRING -> "text";
                    case YN -> "yn";
                    case INT -> "integer";
                    case LONG -> "longValue";
                    case MONEY -> "money";
                    case DECIMAL -> "decimal";
                    case PERCENT -> "percent";
                    case DATE -> "date";
                    case DATETIME -> "dateTime";
                };
                b.append(I4).append("ExcelUtil.Column.").append(factory).append('(').append(quote(c.header().strip())).append(", ")
                        .append(s.dto()).append("::get").append(cap(c.field())).append(", ").append(s.dto()).append("::set").append(cap(c.field())).append(')');
                if (spec.upload()) {
                    if (c.required()) {
                        b.append(".required()");
                    }
                    if (c.maxBytes() > 0 && c.type() == ColType.STRING) {
                        b.append(".maxBytes(").append(c.maxBytes()).append(')');
                    }
                    if (c.unique()) {
                        b.append(".unique()");
                    }
                    if (c.code()) {
                        b.append(".code(").append(quote(codeKey(spec, s, c))).append(')');
                    }
                }
                b.append(i == s.cols().size() - 1 ? ");\n" : ",\n");
            }
            b.append(I1).append("}\n");
        }
        b.append("}\n");
        return file(im, b.toString());
    }

    /** 공통 ExcelUtil · 어노테이션 방식 컨트롤러: 다운로드 · 업로드 중 고른 엔드포인트만. */
    private static String utilController(Spec spec, String base) {
        Set<String> im = new TreeSet<>();
        im.add("java.io.IOException");
        im.add("java.util.List");
        StringBuilder b = new StringBuilder();
        controllerHead(spec, base, im, b);
        String var = lower(base + "Service");
        StringBuilder consts = new StringBuilder();
        if (spec.download()) {
            ExcelSpec.Download d = spec.down();
            if (d.list()) {
                consts.append(I1).append("private static final String FILE_NAME = ").append(quote(d.fileName().strip() + ".xlsx")).append(";\n");
            }
            if (d.template()) {
                consts.append(I1).append("private static final String TEMPLATE_NAME = ").append(quote(d.fileName().strip() + "_양식.xlsx")).append(";\n");
            }
            consts.append(I1).append("private static final ExcelUtil.WriteOptions WRITE_OPTIONS = new ExcelUtil.WriteOptions(")
                    .append(d.format() == Format.SXSSF).append(", ").append(d.window()).append(", ").append(d.headerStyle()).append(", ")
                    .append(d.freeze()).append(", ").append(d.filter()).append(", ExcelUtil.Width.").append(d.width().name()).append(");\n");
        }
        if (spec.upload()) {
            ExcelSpec.Upload u = spec.up();
            consts.append(I1).append("private static final ExcelUtil.ReadOptions READ_OPTIONS = new ExcelUtil.ReadOptions(")
                    .append(u.headerRow()).append(", ").append(u.headerCheck()).append(", ").append(u.skipBlank()).append(", ")
                    .append(u.maxRows()).append(", ").append(u.maxErrors()).append(", ").append(u.maxFileMb()).append("L * 1024 * 1024);\n");
        }
        int at = b.indexOf("{\n\n") + 3;
        b.insert(at, consts + "\n");
        if (spec.download()) {
            ExcelSpec.Download d = spec.down();
            if (d.list()) {
                im.add("org.springframework.web.bind.annotation.GetMapping");
                StringBuilder data = new StringBuilder();
                for (Sheet s : spec.sheets()) {
                    data.append(I4).append("new ExcelUtil.SheetData<>(").append(quote(s.name().strip())).append(", ").append(columnsOf(spec, base, s))
                            .append(", ").append(var).append(".find").append(s.dto()).append("ExcelList())");
                    data.append(s == spec.sheets().get(spec.sheets().size() - 1) ? ")" : ",\n");
                }
                b.append('\n');
                switch (d.output()) {
                    case RESPONSE -> {
                        im.add(servlet(spec));
                        b.append(I1).append("/** 엑셀 다운로드 */\n");
                        b.append(I1).append("@GetMapping(\"/excel\")\n");
                        b.append(I1).append("public void download(HttpServletResponse response) throws IOException {\n");
                        b.append(I2).append("ExcelUtil.download(response, FILE_NAME, WRITE_OPTIONS, List.of(\n").append(data).append(");\n");
                    }
                    case RESPONSE_ENTITY -> {
                        im.add("org.springframework.http.ResponseEntity");
                        b.append(I1).append("/** 엑셀 다운로드 */\n");
                        b.append(I1).append("@GetMapping(\"/excel\")\n");
                        b.append(I1).append("public ResponseEntity<byte[]> download() throws IOException {\n");
                        b.append(I2).append("return ExcelUtil.response(FILE_NAME, WRITE_OPTIONS, List.of(\n").append(data).append(");\n");
                    }
                    case FILE -> {
                        im.add("java.io.OutputStream");
                        im.add("java.nio.file.Files");
                        b.append(I1).append("/** 엑셀 파일 만들기 (서버 폴더에 저장하고 파일 이름을 돌려준다) */\n");
                        b.append(I1).append("@GetMapping(\"/excel/export\")\n");
                        b.append(I1).append("public String export() throws IOException {\n");
                        b.append(I2).append("Files.createDirectories(exportFolder);\n");
                        b.append(I2).append("Path file = exportFolder.resolve(FILE_NAME);\n");
                        b.append(I2).append("try (OutputStream out = Files.newOutputStream(file)) {\n");
                        b.append(I3).append("ExcelUtil.write(out, WRITE_OPTIONS, List.of(\n").append(data.toString().replace(I4, I5)).append(");\n");
                        b.append(I2).append("}\n");
                        b.append(I2).append("return file.getFileName().toString();\n");
                    }
                }
                b.append(I1).append("}\n");
            }
            if (d.template()) {
                im.add("org.springframework.http.ResponseEntity");
                im.add("org.springframework.web.bind.annotation.GetMapping");
                StringBuilder data = new StringBuilder();
                for (Sheet s : spec.sheets()) {
                    data.append(I4).append("new ExcelUtil.SheetData<>(").append(quote(s.name().strip())).append(", ").append(columnsOf(spec, base, s))
                            .append(", List.of())");
                    data.append(s == spec.sheets().get(spec.sheets().size() - 1) ? ")" : ",\n");
                }
                b.append('\n');
                b.append(I1).append("/** 업로드용 빈 양식 다운로드 */\n");
                b.append(I1).append("@GetMapping(\"/excel/template\")\n");
                b.append(I1).append("public ResponseEntity<byte[]> template() throws IOException {\n");
                b.append(I2).append("return ExcelUtil.response(TEMPLATE_NAME, WRITE_OPTIONS, List.of(\n").append(data).append(");\n");
                b.append(I1).append("}\n");
            }
        }
        if (spec.upload()) {
            utilUploadEndpoints(spec, base, im, b);
        }
        b.append("}\n");
        return file(im, b.toString());
    }

    private static void utilUploadEndpoints(Spec spec, String base, Set<String> im, StringBuilder b) {
        ExcelSpec.Upload u = spec.up();
        String var = lower(base + "Service");
        boolean multi = multi(spec);
        im.add("org.springframework.http.MediaType");
        im.add("org.springframework.web.bind.annotation.PostMapping");
        im.add("org.springframework.web.bind.annotation.RequestParam");
        im.add("org.springframework.web.multipart.MultipartFile");
        String result = multi ? "UploadResult" : "ExcelUtil.UploadResult<" + base + ">";
        if (multi && u.result() != ExcelSpec.Result.ERRORS_ONLY && u.result() != ExcelSpec.Result.MARKED_FILE) {
            b.append('\n');
            b.append(I1).append("/** 업로드 결과: 시트마다 정상 목록 · 에러 목록 · 전체 행 수. */\n");
            b.append(I1).append("public record UploadResult(");
            for (Sheet s : spec.sheets()) {
                b.append("List<").append(s.dto()).append("> ").append(list(s)).append(", ");
            }
            b.append("List<ExcelUtil.UploadError> errorList, int totalCount) {\n");
            b.append(I1).append("}\n");
        }
        // 파일을 열고 시트마다 읽는 줄(들여쓰기 I3: try 안)
        StringBuilder read = new StringBuilder();
        for (Sheet s : spec.sheets()) {
            for (Col c : s.cols()) {
                if (c.code()) {
                    read.append(I3).append("upload.codes(").append(quote(codeKey(spec, s, c))).append(", ").append(var).append(".find")
                            .append(cap(codeVar(spec, s, c))).append("());\n");
                }
            }
        }
        for (Sheet s : spec.sheets()) {
            read.append(I3).append("List<").append(s.dto()).append("> ").append(list(s)).append(" = upload.read(")
                    .append(multi ? quote(s.name().strip()) : "null").append(", ").append(columnsOf(spec, base, s)).append(", ")
                    .append(s.dto()).append("::new);\n");
        }
        StringBuilder save = new StringBuilder();
        for (Sheet s : spec.sheets()) {
            save.append(I3).append(var).append(".save").append(s.dto()).append("List(").append(list(s)).append(");\n");
        }
        StringBuilder made = new StringBuilder("new ").append(multi ? "UploadResult" : "ExcelUtil.UploadResult<>").append('(');
        for (Sheet s : spec.sheets()) {
            made.append(list(s)).append(", ");
        }
        made.append("upload.getErrorList(), upload.getTotalCount())");
        String open = I2 + "try (ExcelUtil.Upload upload = ExcelUtil.open(file, READ_OPTIONS)) {\n";
        String consumes = "@PostMapping(value = \"/excel\", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)\n";
        b.append('\n');
        switch (u.result()) {
            case ERRORS_ONLY -> {
                im.add("org.springframework.http.ResponseEntity");
                b.append(I1).append("/** 엑셀 업로드: 에러가 한 건이라도 있으면 저장하지 않고 400 + 에러 목록, 없으면 저장하고 200 + 빈 목록 */\n");
                b.append(I1).append(consumes);
                b.append(I1).append("public ResponseEntity<List<ExcelUtil.UploadError>> upload(@RequestParam(\"file\") MultipartFile file) throws IOException {\n");
                b.append(open).append(read);
                b.append(I3).append("if (upload.hasError()) {\n");
                b.append(I4).append("return ResponseEntity.badRequest().body(upload.getErrorList());\n");
                b.append(I3).append("}\n");
                b.append(save);
                b.append(I3).append("return ResponseEntity.ok(List.of());\n");
                b.append(I2).append("}\n");
                b.append(I1).append("}\n");
            }
            case SPLIT -> {
                im.add("org.springframework.web.bind.annotation.RequestBody");
                b.append(I1).append("/** 엑셀 확인: 저장하지 않고 정상 목록 · 에러 목록 · 전체 건수를 돌려준다 */\n");
                b.append(I1).append(consumes.replace("/excel\"", "/excel/check\""));
                b.append(I1).append("public ").append(result).append(" check(@RequestParam(\"file\") MultipartFile file) throws IOException {\n");
                b.append(open).append(read);
                b.append(I3).append("return ").append(made).append(";\n");
                b.append(I2).append("}\n");
                b.append(I1).append("}\n");
                saveEndpoints(spec, var, b);
            }
            case PARTIAL -> {
                b.append(I1).append("/** 엑셀 업로드: 정상 행만 저장하고 정상 목록 · 에러 목록 · 전체 건수를 돌려준다 */\n");
                b.append(I1).append(consumes);
                b.append(I1).append("public ").append(result).append(" upload(@RequestParam(\"file\") MultipartFile file) throws IOException {\n");
                b.append(open).append(read);
                b.append(save);
                b.append(I3).append("return ").append(made).append(";\n");
                b.append(I2).append("}\n");
                b.append(I1).append("}\n");
            }
            case MARKED_FILE -> {
                im.add(servlet(spec));
                im.add("java.net.URLEncoder");
                im.add("java.nio.charset.StandardCharsets");
                b.append(I1).append("/** 엑셀 업로드: 에러가 없으면 저장하고 204, 있으면 에러를 표시한 엑셀을 내려준다(저장 안 함) */\n");
                b.append(I1).append(consumes);
                b.append(I1).append("public void upload(@RequestParam(\"file\") MultipartFile file, HttpServletResponse response) throws IOException {\n");
                b.append(I2).append("List<ExcelUtil.UploadError> errors;\n");
                b.append(open).append(read);
                b.append(I3).append("if (!upload.hasError()) {\n");
                b.append(save.toString().replace(I3, I4));
                b.append(I4).append("response.setStatus(HttpServletResponse.SC_NO_CONTENT);\n");
                b.append(I4).append("return;\n");
                b.append(I3).append("}\n");
                b.append(I3).append("errors = upload.getErrorList();\n");
                b.append(I2).append("}\n");
                markedResponse(spec, b);
                b.append(I2).append("ExcelUtil.writeMarked(file, errors, READ_OPTIONS.headerRow(), response.getOutputStream());\n");
                b.append(I1).append("}\n");
            }
        }
    }

    // ---------------------------------------------------------------- 서비스 · 매퍼

    /** 컨트롤러가 부르는 서비스 메서드: [반환형, 이름, 파라미터, 매퍼 메서드, 설명]. */
    private static List<String[]> serviceSpecs(Spec spec) {
        List<String[]> out = new ArrayList<>();
        for (Sheet s : spec.sheets()) {
            if (spec.download() && spec.down().list()) {
                out.add(new String[]{"List<" + s.dto() + ">", "find" + s.dto() + "ExcelList", "", "select" + s.dto() + "ExcelList",
                        "「" + s.name().strip() + "」 엑셀 다운로드 목록"});
            }
        }
        if (spec.upload()) {
            for (Sheet s : spec.sheets()) {
                out.add(new String[]{"void", "save" + s.dto() + "List", "List<" + s.dto() + "> rows", "insert" + s.dto(),
                        "「" + s.name().strip() + "」 엑셀 업로드 저장"});
            }
            for (Sheet s : spec.sheets()) {
                for (Col c : s.cols()) {
                    if (c.code()) {
                        String v = cap(codeVar(spec, s, c));
                        out.add(new String[]{"Set<String>", "find" + v, "", "select" + v, c.header().strip() + " 코드 값"});
                    }
                }
            }
        }
        return out;
    }

    /** 컨트롤러가 부르는 서비스 메서드 이름들(점검 · 안내용). */
    static List<String> serviceMethods(Spec spec) {
        List<String> out = new ArrayList<>();
        for (String[] m : serviceSpecs(spec)) {
            out.add(m[0] + " " + m[1] + "(" + m[2] + ")");
        }
        return out;
    }

    private static String service(Spec spec, String base) {
        Set<String> im = new TreeSet<>();
        im.add("org.springframework.stereotype.Service");
        String mapper = base + "Mapper";
        String var = lower(mapper);
        StringBuilder b = new StringBuilder();
        b.append("@Service\n");
        b.append("public class ").append(base).append("Service {\n\n");
        b.append(I1).append("private final ").append(mapper).append(' ').append(var).append(";\n\n");
        b.append(I1).append("public ").append(base).append("Service(").append(mapper).append(' ').append(var).append(") {\n");
        b.append(I2).append("this.").append(var).append(" = ").append(var).append(";\n");
        b.append(I1).append("}\n");
        for (String[] m : serviceSpecs(spec)) {
            b.append('\n');
            b.append(I1).append("/** ").append(m[4]).append(" */\n");
            im.add("java.util.List");
            if (m[0].equals("void")) {
                im.add("org.springframework.transaction.annotation.Transactional");
                String dto = m[2].substring("List<".length(), m[2].indexOf('>'));
                b.append(I1).append("@Transactional\n");
                b.append(I1).append("public void ").append(m[1]).append('(').append(m[2]).append(") {\n");
                b.append(I2).append("for (").append(dto).append(" row : rows) {\n");
                b.append(I3).append(var).append('.').append(m[3]).append("(row);\n");
                b.append(I2).append("}\n");
            } else if (m[0].startsWith("Set")) {
                im.add("java.util.HashSet");
                im.add("java.util.Set");
                b.append(I1).append("public Set<String> ").append(m[1]).append("() {\n");
                b.append(I2).append("return new HashSet<>(").append(var).append('.').append(m[3]).append("());\n");
            } else {
                b.append(I1).append("public ").append(m[0]).append(' ').append(m[1]).append("() {\n");
                b.append(I2).append("return ").append(var).append('.').append(m[3]).append("();\n");
            }
            b.append(I1).append("}\n");
        }
        b.append("}\n");
        return file(im, b.toString());
    }

    private static String mapper(Spec spec, String base) {
        Set<String> im = new TreeSet<>();
        im.add("org.apache.ibatis.annotations.Mapper");
        im.add("java.util.List");
        StringBuilder b = new StringBuilder();
        b.append("@Mapper\n");
        b.append("public interface ").append(base).append("Mapper {\n");
        for (String[] m : serviceSpecs(spec)) {
            b.append('\n');
            b.append(I1).append("/** ").append(m[4]).append(" */\n");
            if (m[0].equals("void")) {
                String dto = m[2].substring("List<".length(), m[2].indexOf('>'));
                b.append(I1).append("int ").append(m[3]).append('(').append(dto).append(" row);\n");
            } else if (m[0].startsWith("Set")) {
                b.append(I1).append("List<String> ").append(m[3]).append("();\n");
            } else {
                b.append(I1).append(m[0]).append(' ').append(m[3]).append("();\n");
            }
        }
        b.append("}\n");
        return file(im, b.toString());
    }

    // ---------------------------------------------------------------- 프론트

    /** axios 호출: 컨트롤러가 가진 엔드포인트만. */
    private static String front(Spec spec, String base) {
        String path = spec.basePath().isBlank() ? "/api/" + lower(base) : spec.basePath().strip();
        StringBuilder b = new StringBuilder();
        b.append("import axios from 'axios';\n\n");
        b.append("const BASE = ").append(jsQuote(path)).append(";\n\n");
        boolean files = spec.download() && (spec.down().list() && spec.down().output() != Output.FILE || spec.down().template())
                || spec.upload() && spec.up().result() == ExcelSpec.Result.MARKED_FILE;
        if (files) {
            b.append("/** 응답 헤더 Content-Disposition 의 파일 이름(filename*=UTF-8'' 우선). */\n");
            b.append("function fileNameOf(headers, fallback) {\n");
            b.append("  const value = headers['content-disposition'] || '';\n");
            b.append("  const utf8 = /filename\\*=UTF-8''([^;]+)/i.exec(value);\n");
            b.append("  if (utf8) {\n");
            b.append("    return decodeURIComponent(utf8[1]);\n");
            b.append("  }\n");
            b.append("  const plain = /filename=\"?([^\";]+)\"?/i.exec(value);\n");
            b.append("  return plain ? plain[1] : fallback;\n");
            b.append("}\n\n");
            b.append("/** 받은 파일을 브라우저 다운로드로 저장한다. */\n");
            b.append("function saveBlob(blob, name) {\n");
            b.append("  const url = URL.createObjectURL(blob);\n");
            b.append("  const a = document.createElement('a');\n");
            b.append("  a.href = url;\n");
            b.append("  a.download = name;\n");
            b.append("  document.body.appendChild(a);\n");
            b.append("  a.click();\n");
            b.append("  a.remove();\n");
            b.append("  URL.revokeObjectURL(url);\n");
            b.append("}\n\n");
        }
        if (spec.download()) {
            ExcelSpec.Download d = spec.down();
            if (d.list()) {
                if (d.output() == Output.FILE) {
                    b.append("/** 서버 폴더에 엑셀 파일을 만들고 파일 이름을 돌려받는다. */\n");
                    b.append("export async function export").append(base).append("Excel() {\n");
                    b.append("  const res = await axios.get(`${BASE}/excel/export`);\n");
                    b.append("  return res.data;\n");
                    b.append("}\n\n");
                } else {
                    b.append("/** 엑셀 다운로드 */\n");
                    b.append("export async function download").append(base).append("Excel() {\n");
                    b.append("  const res = await axios.get(`${BASE}/excel`, { responseType: 'blob' });\n");
                    b.append("  saveBlob(res.data, fileNameOf(res.headers, ").append(jsQuote(d.fileName().strip() + (d.format() == Format.CSV ? ".csv" : ".xlsx"))).append("));\n");
                    b.append("}\n\n");
                }
            }
            if (d.template()) {
                b.append("/** 업로드용 빈 양식 다운로드 */\n");
                b.append("export async function download").append(base).append("Template() {\n");
                b.append("  const res = await axios.get(`${BASE}/excel/template`, { responseType: 'blob' });\n");
                b.append("  saveBlob(res.data, fileNameOf(res.headers, ").append(jsQuote(d.fileName().strip() + "_양식" + (d.format() == Format.CSV ? ".csv" : ".xlsx"))).append("));\n");
                b.append("}\n\n");
            }
        }
        if (spec.upload()) {
            b.append("function formOf(file) {\n");
            b.append("  const form = new FormData();\n");
            b.append("  form.append('file', file);\n");
            b.append("  return form;\n");
            b.append("}\n\n");
            switch (spec.up().result()) {
                case ERRORS_ONLY -> {
                    b.append("/** 엑셀 업로드: 에러가 없으면 저장되고 빈 배열, 있으면 저장 안 되고 에러 목록(sheetName · rowNum · columnName · cellRef · value · message). */\n");
                    b.append("export async function upload").append(base).append("Excel(file) {\n");
                    b.append("  const res = await axios.post(`${BASE}/excel`, formOf(file), { validateStatus: (s) => s === 200 || s === 400 });\n");
                    b.append("  return res.data;\n");
                    b.append("}\n\n");
                }
                case SPLIT -> {
                    b.append("/** 엑셀 확인(저장 안 함): 정상 목록 · errorList · totalCount 를 받는다. */\n");
                    b.append("export async function check").append(base).append("Excel(file) {\n");
                    b.append("  const res = await axios.post(`${BASE}/excel/check`, formOf(file));\n");
                    b.append("  return res.data;\n");
                    b.append("}\n\n");
                    for (Sheet s : spec.sheets()) {
                        b.append("/** 확인한 「").append(s.name().strip()).append("」 정상 목록 저장 */\n");
                        b.append("export async function save").append(s.dto()).append("List(rows) {\n");
                        b.append("  await axios.post(`${BASE}/excel/").append(multi(spec) ? lower(s.dto()) + "/" : "").append("save`, rows);\n");
                        b.append("}\n\n");
                    }
                }
                case PARTIAL -> {
                    b.append("/** 엑셀 업로드: 정상 행만 저장되고 정상 목록 · errorList · totalCount 를 받는다. */\n");
                    b.append("export async function upload").append(base).append("Excel(file) {\n");
                    b.append("  const res = await axios.post(`${BASE}/excel`, formOf(file));\n");
                    b.append("  return res.data;\n");
                    b.append("}\n\n");
                }
                case MARKED_FILE -> {
                    b.append("/** 엑셀 업로드: 에러가 없으면 저장되고 true, 있으면 에러를 표시한 엑셀을 내려받고 false. */\n");
                    b.append("export async function upload").append(base).append("Excel(file) {\n");
                    b.append("  const res = await axios.post(`${BASE}/excel`, formOf(file), { responseType: 'blob' });\n");
                    b.append("  if (res.status === 204) {\n");
                    b.append("    return true;\n");
                    b.append("  }\n");
                    b.append("  saveBlob(res.data, fileNameOf(res.headers, `에러_${file.name}`));\n");
                    b.append("  return false;\n");
                    b.append("}\n\n");
                }
            }
        }
        return b.toString().stripTrailing() + "\n";
    }

    private static String jsQuote(String s) {
        return "'" + s.replace("\\", "\\\\").replace("'", "\\'") + "'";
    }

    // ---------------------------------------------------------------- 업로드

    private static boolean multi(Spec spec) {
        return spec.sheets().size() > 1;
    }

    private static String resultList(Spec spec, Sheet s) {
        return multi(spec) ? list(s) : "validList";
    }

    private static String codeParams(Spec spec) {
        StringBuilder b = new StringBuilder();
        for (Sheet s : spec.sheets()) {
            for (Col c : s.cols()) {
                if (c.code()) {
                    b.append(", Set<String> ").append(codeVar(spec, s, c));
                }
            }
        }
        return b.toString();
    }

    private static String codeArgs(Spec spec) {
        StringBuilder b = new StringBuilder();
        for (Sheet s : spec.sheets()) {
            for (Col c : s.cols()) {
                if (c.code()) {
                    b.append(", ").append(codeVar(spec, s, c));
                }
            }
        }
        return b.toString();
    }

    private static String sheetCodeParams(Spec spec, Sheet s) {
        StringBuilder b = new StringBuilder();
        for (Col c : s.cols()) {
            if (c.code()) {
                b.append(", Set<String> ").append(codeVar(spec, s, c));
            }
        }
        return b.toString();
    }

    private static String sheetCodeArgs(Spec spec, Sheet s) {
        StringBuilder b = new StringBuilder();
        for (Col c : s.cols()) {
            if (c.code()) {
                b.append(", ").append(codeVar(spec, s, c));
            }
        }
        return b.toString();
    }

    private static String codeVar(Spec spec, Sheet s, Col c) {
        return (multi(spec) ? lower(s.dto()) + cap(c.field()) : c.field()) + "Codes";
    }

    private static String crossKeys(Spec spec) {
        return spec.sheets().get(0).cols().get(0).field() + "Keys";
    }

    private static String upload(Spec spec, String cls) {
        ExcelSpec.Upload u = spec.up();
        Set<String> im = new TreeSet<>();
        im.add("java.io.IOException");
        im.add("java.io.InputStream");
        im.add("java.util.ArrayList");
        im.add("java.util.List");
        im.add("java.util.Locale");
        im.add("org.apache.poi.poifs.filesystem.FileMagic");
        im.add("org.apache.poi.ss.usermodel.DateUtil");
        if (!u.streaming()) {
            im.add("org.apache.poi.EncryptedDocumentException");
            im.add("org.apache.poi.ss.usermodel.Cell");
            im.add("org.apache.poi.ss.usermodel.CellType");
            im.add("org.apache.poi.ss.usermodel.FormulaEvaluator");
            im.add("org.apache.poi.ss.usermodel.Row");
            im.add("org.apache.poi.ss.usermodel.Sheet");
            im.add("org.apache.poi.ss.usermodel.Workbook");
            im.add("org.apache.poi.ss.usermodel.WorkbookFactory");
        }
        im.add("org.apache.poi.ss.util.CellReference");
        im.add("org.springframework.web.multipart.MultipartFile");
        if (!codeParams(spec).isEmpty()) {
            im.add("java.util.Set");
        }
        Set<ColType> types = types(spec);
        StringBuilder b = new StringBuilder();
        b.append("public class ").append(cls).append(" {\n\n");
        b.append(I1).append("private static final int HEADER_ROW = ").append(u.headerRow() - 1).append(";\n");
        if (u.nextSheets()) {
            b.append(I1).append("private static final int MAX_SHEET_NAME = 31;\n");
        }
        if (u.maxFileMb() > 0) {
            b.append(I1).append("private static final long MAX_FILE_BYTES = ").append(u.maxFileMb()).append("L * 1024 * 1024;\n");
        }
        if (u.maxRows() > 0) {
            b.append(I1).append("private static final int MAX_ROWS = ").append(u.maxRows()).append(";\n");
        }
        if (u.maxErrors() > 0) {
            b.append(I1).append("private static final int MAX_ERRORS = ").append(u.maxErrors()).append(";\n");
        }
        if (types.contains(ColType.DATE) || types.contains(ColType.DATETIME)) {
            im.add("java.time.format.DateTimeFormatter");
            im.add("java.time.format.DateTimeParseException");
            im.add("java.time.LocalDateTime");
            b.append(I1).append("private static final DateTimeFormatter SHOWN_DATE = DateTimeFormatter.ofPattern(\"yyyy-MM-dd\");\n");
            b.append(I1).append("private static final DateTimeFormatter SHOWN_DATE_TIME = DateTimeFormatter.ofPattern(\"yyyy-MM-dd HH:mm:ss\");\n");
        }
        String listOf = j8(spec) ? "Arrays.asList(" : "List.of(";
        if (j8(spec) && (types.contains(ColType.DATE) || types.contains(ColType.DATETIME))) {
            im.add("java.util.Arrays");
        }
        if (types.contains(ColType.DATE)) {
            im.add("java.time.LocalDate");
            b.append(I1).append("private static final List<DateTimeFormatter> DATE_FORMATS = ").append(listOf).append('\n');
            b.append(I3).append("DateTimeFormatter.ofPattern(\"yyyy-MM-dd\"), DateTimeFormatter.ofPattern(\"yyyyMMdd\"),\n");
            b.append(I3).append("DateTimeFormatter.ofPattern(\"yyyy.MM.dd\"), DateTimeFormatter.ofPattern(\"yyyy/MM/dd\"));\n");
        }
        if (types.contains(ColType.DATETIME)) {
            b.append(I1).append("private static final List<DateTimeFormatter> DATE_TIME_FORMATS = ").append(listOf).append('\n');
            b.append(I3).append("DateTimeFormatter.ofPattern(\"yyyy-MM-dd HH:mm:ss\"), DateTimeFormatter.ofPattern(\"yyyy-MM-dd HH:mm\"),\n");
            b.append(I3).append("DateTimeFormatter.ofPattern(\"yyyyMMddHHmmss\"), DateTimeFormatter.ofPattern(\"yyyy.MM.dd HH:mm:ss\"));\n");
        }
        for (Sheet s : spec.sheets()) {
            b.append(headerArray(s, headers(s), false));
        }
        b.append('\n');
        b.append(I1).append("/** 밸리데이션 에러 한 건. rowNum 은 엑셀에 보이는 행 번호, cellRef 는 셀 주소(예: C5). 시트 · 파일 단위 에러는 rowNum 0, cellRef 빈 값. */\n");
        if (j8(spec)) {
            uploadErrorClass(b);
        } else {
            b.append(I1).append("public record UploadError(String sheetName, int rowNum, String columnName, String cellRef, String value, String message) {\n");
            b.append(I1).append("}\n\n");
        }

        // 결과
        b.append(I1).append("public static final class UploadResult {\n");
        for (Sheet s : spec.sheets()) {
            b.append(I2).append("private final List<").append(s.dto()).append("> ").append(resultList(spec, s)).append(" = new ArrayList<>();\n");
        }
        b.append(I2).append("private final List<UploadError> errorList = new ArrayList<>();\n");
        b.append(I2).append("private int totalCount;\n");
        if (u.crossCheck()) {
            im.add("java.util.HashSet");
            im.add("java.util.Set");
            Sheet first = spec.sheets().get(0);
            b.append(I2).append("/** 「").append(first.name().strip()).append("」 시트에서 읽은 ").append(first.cols().get(0).header().strip())
                    .append("(시트끼리 대조용, 그 시트가 없으면 null). */\n");
            b.append(I2).append("private Set<String> ").append(crossKeys(spec)).append(";\n");
        }
        b.append('\n');
        for (Sheet s : spec.sheets()) {
            String f = resultList(spec, s);
            b.append(I2).append("public List<").append(s.dto()).append("> get").append(cap(f)).append("() {\n");
            b.append(I3).append("return ").append(f).append(";\n");
            b.append(I2).append("}\n\n");
        }
        b.append(I2).append("public List<UploadError> getErrorList() {\n");
        b.append(I3).append("return errorList;\n");
        b.append(I2).append("}\n\n");
        b.append(I2).append("public int getTotalCount() {\n");
        b.append(I3).append("return totalCount;\n");
        b.append(I2).append("}\n\n");
        b.append(I2).append("public boolean hasError() {\n");
        b.append(I3).append("return !errorList.isEmpty();\n");
        b.append(I2).append("}\n");
        b.append(I1).append("}\n\n");

        // read
        b.append(I1).append("public static UploadResult read(MultipartFile file").append(codeParams(spec)).append(") throws IOException {\n");
        b.append(I2).append("UploadResult result = new UploadResult();\n");
        b.append(I2).append("String fileName = file.getOriginalFilename() == null ? \"\" : file.getOriginalFilename();\n");
        b.append(I2).append("String lower = fileName.toLowerCase(Locale.ROOT);\n");
        if (u.streaming()) {
            b.append(I2).append("if (file.isEmpty() || !lower.endsWith(\".xlsx\")) {\n");
            b.append(I3).append("result.errorList.add(new UploadError(\"\", 0, \"\", \"\", fileName, \"엑셀 파일(.xlsx)을 올려 주세요.\"));\n");
        } else {
            b.append(I2).append("if (file.isEmpty() || !(lower.endsWith(\".xlsx\") || lower.endsWith(\".xls\"))) {\n");
            b.append(I3).append("result.errorList.add(new UploadError(\"\", 0, \"\", \"\", fileName, \"엑셀 파일(.xlsx, .xls)을 올려 주세요.\"));\n");
        }
        b.append(I3).append("return result;\n");
        b.append(I2).append("}\n");
        if (u.maxFileMb() > 0) {
            b.append(I2).append("if (file.getSize() > MAX_FILE_BYTES) {\n");
            b.append(I3).append("result.errorList.add(new UploadError(\"\", 0, \"\", \"\", fileName, \"파일은 ").append(u.maxFileMb()).append("MB 까지 올릴 수 있습니다.\"));\n");
            b.append(I3).append("return result;\n");
            b.append(I2).append("}\n");
        }
        if (u.streaming()) {
            streamOpen(spec, b, im);
        } else {
            workbookOpen(spec, b, im);
        }

        for (Sheet s : spec.sheets()) {
            readSheet(spec, s, b, im);
        }
        if (u.nextSheets()) {
            withNextSheets(u.streaming(), b);
        }

        // 헤더 확인
        if (u.headerCheck()) {
            b.append(I1).append("/** 헤더 행이 양식과 같은지 본다. 다르면 다른 칸마다 에러를 넣고 false. */\n");
            if (u.streaming()) {
                b.append(I1).append("private static boolean headerMatches(String[] row, String sheetName, String[] headers, UploadResult result) {\n");
            } else {
                b.append(I1).append("private static boolean headerMatches(Sheet sheet, String sheetName, String[] headers, FormulaEvaluator evaluator, UploadResult result) {\n");
                b.append(I2).append("Row row = sheet.getRow(HEADER_ROW);\n");
            }
            b.append(I2).append("boolean same = true;\n");
            b.append(I2).append("for (int c = 0; c < headers.length; c++) {\n");
            b.append(I3).append("String shown = ").append(u.streaming() ? "row[c]" : "cellText(row == null ? null : row.getCell(c), evaluator)").append(";\n");
            b.append(I3).append("if (!headers[c].equals(shown)) {\n");
            b.append(I4).append("result.errorList.add(new UploadError(sheetName, HEADER_ROW + 1, headers[c], new CellReference(HEADER_ROW, c).formatAsString(),\n");
            b.append(I5).append("shown, \"헤더가 양식과 다릅니다(양식: \" + headers[c] + \"). 양식 파일을 다시 받아 올려 주세요.\"));\n");
            b.append(I4).append("same = false;\n");
            b.append(I3).append("}\n");
            b.append(I2).append("}\n");
            b.append(I2).append("return same;\n");
            b.append(I1).append("}\n\n");
        }
        if (u.skipBlank() && u.streaming()) {
            b.append(I1).append("private static boolean blankRow(String[] row) {\n");
            b.append(I2).append("for (String value : row) {\n");
            b.append(I3).append("if (!value.isEmpty()) {\n");
            b.append(I4).append("return false;\n");
            b.append(I3).append("}\n");
            b.append(I2).append("}\n");
            b.append(I2).append("return true;\n");
            b.append(I1).append("}\n\n");
        } else if (u.skipBlank()) {
            b.append(I1).append("private static boolean blankRow(Row row, int columns, FormulaEvaluator evaluator) {\n");
            b.append(I2).append("if (row == null) {\n");
            b.append(I3).append("return true;\n");
            b.append(I2).append("}\n");
            b.append(I2).append("for (int c = 0; c < columns; c++) {\n");
            b.append(I3).append("if (!cellText(row.getCell(c), evaluator).isEmpty()) {\n");
            b.append(I4).append("return false;\n");
            b.append(I3).append("}\n");
            b.append(I2).append("}\n");
            b.append(I2).append("return true;\n");
            b.append(I1).append("}\n\n");
        }
        if (!u.streaming()) {
            cellText(spec, types, b, im);
        }
        rowReader(spec, types, b, im);
        if (u.streaming()) {
            streamClasses(spec, types, b, im);
        }
        if (u.result() == Result.MARKED_FILE) {
            marked(spec, b, im);
        }
        b.append("}\n");
        return file(im, b.toString());
    }

    private static void workbookOpen(Spec spec, StringBuilder b, Set<String> im) {
        ExcelSpec.Upload u = spec.up();
        b.append(I2).append("try (InputStream in = FileMagic.prepareToCheckMagic(file.getInputStream())) {\n");
        b.append(I3).append("FileMagic magic = FileMagic.valueOf(in);\n");
        b.append(I3).append("if (magic != FileMagic.OOXML && magic != FileMagic.OLE2) {\n");
        b.append(I4).append("result.errorList.add(new UploadError(\"\", 0, \"\", \"\", fileName, \"엑셀 파일이 아니거나 깨진 파일입니다.\"));\n");
        b.append(I4).append("return result;\n");
        b.append(I3).append("}\n");
        b.append(I3).append("try (Workbook wb = WorkbookFactory.create(in)) {\n");
        b.append(I4).append("FormulaEvaluator evaluator = wb.getCreationHelper().createFormulaEvaluator();\n");
        if (multi(spec)) {
            for (Sheet s : spec.sheets()) {
                b.append(I4).append("read").append(s.dto()).append("Sheet(").append(u.nextSheets() ? "wb, " : "").append("wb.getSheet(").append(quote(s.name().strip())).append("), ")
                        .append(quote(s.name().strip())).append(", evaluator, result").append(sheetCodeArgs(spec, s)).append(");\n");
            }
        } else {
            Sheet s = spec.sheets().get(0);
            b.append(I4).append("Sheet sheet = wb.getNumberOfSheets() == 0 ? null : wb.getSheetAt(0);\n");
            b.append(I4).append("read").append(s.dto()).append("Sheet(").append(u.nextSheets() ? "wb, " : "").append("sheet, sheet == null ? ").append(quote(s.name().strip()))
                    .append(" : sheet.getSheetName(), evaluator, result").append(sheetCodeArgs(spec, s)).append(");\n");
        }
        b.append(I3).append("}\n");
        b.append(I2).append("} catch (EncryptedDocumentException e) {\n");
        b.append(I3).append("result.errorList.add(new UploadError(\"\", 0, \"\", \"\", fileName, \"암호가 걸린 파일은 올릴 수 없습니다. 암호를 풀고 올려 주세요.\"));\n");
        if (spec.poi() == Poi.V3) {
            im.add("org.apache.poi.openxml4j.exceptions.InvalidFormatException");
            b.append(I2).append("} catch (InvalidFormatException e) {\n");
            b.append(I3).append("result.errorList.add(new UploadError(\"\", 0, \"\", \"\", fileName, \"엑셀 파일이 아니거나 깨진 파일입니다.\"));\n");
        }
        b.append(I2).append("}\n");
        b.append(I2).append("return result;\n");
        b.append(I1).append("}\n\n");
    }

    private static void readSheet(Spec spec, Sheet s, StringBuilder out, Set<String> im) {
        ExcelSpec.Upload u = spec.up();
        boolean next = u.nextSheets();
        boolean streaming = u.streaming();
        String h = headers(s);
        if (streaming) {
            out.append(I1).append("private static void read").append(s.dto()).append("Sheet(XlsxFile xlsx, String ").append(next ? "firstName" : "sheetName")
                    .append(", UploadResult result").append(sheetCodeParams(spec, s)).append(") throws IOException, OpenXML4JException, XMLStreamException {\n");
            out.append(I2).append("if (xlsx.find(").append(next ? "firstName" : "sheetName").append(") == null) {\n");
        } else {
            out.append(I1).append("private static void read").append(s.dto()).append("Sheet(").append(next ? "Workbook wb, Sheet first, String firstName" : "Sheet sheet, String sheetName")
                    .append(", FormulaEvaluator evaluator, UploadResult result").append(sheetCodeParams(spec, s)).append(") {\n");
            out.append(I2).append("if (").append(next ? "first" : "sheet").append(" == null) {\n");
        }
        out.append(I3).append("result.errorList.add(new UploadError(").append(next ? "firstName" : "sheetName").append(", 0, \"\", \"\", \"\", ")
                .append(quote("「" + s.name().strip() + "」 시트가 없습니다.")).append("));\n");
        out.append(I3).append("return;\n");
        out.append(I2).append("}\n");
        boolean crossFirst = u.crossCheck() && s == spec.sheets().get(0);
        List<Col> uniques = new ArrayList<>();
        StringBuilder counters = new StringBuilder();
        for (Col c : s.cols()) {
            if (c.unique()) {
                uniques.add(c);
                im.add("java.util.HashMap");
                im.add("java.util.Map");
                counters.append(I2).append("Map<String, ").append(next ? "String" : "Integer").append("> ").append(c.field()).append("Rows = new HashMap<>();\n");
            }
        }
        if (u.maxRows() > 0) {
            counters.append(I2).append("int count = 0;\n");
        }
        // 이어진 시트는 중복 · 행 수를 시트를 넘어 함께 센다
        StringBuilder b = out;
        String inner = (next ? I1 : "") + (streaming ? I1 : "");
        if (next || streaming) {
            out.append(counters);
            b = new StringBuilder();
        }
        if (next && streaming) {
            out.append(I2).append("for (String sheetName : withNextSheets(xlsx, firstName)) {\n");
        } else if (next) {
            out.append(I2).append("for (Sheet sheet : withNextSheets(wb, first)) {\n");
            out.append(I3).append("String sheetName = sheet == first ? firstName : sheet.getSheetName();\n");
        }
        if (streaming) {
            out.append(next ? I3 : I2).append("try (SheetRows rows = xlsx.open(sheetName, ").append(h).append(".length)) {\n");
            b.append(I2).append("String[] row = rows.moveTo(HEADER_ROW);\n");
        }
        if (u.headerCheck() && streaming) {
            b.append(I2).append("if (!headerMatches(row, sheetName, ").append(h).append(", result)) {\n");
            b.append(I3).append(next ? "continue;\n" : "return;\n");
            b.append(I2).append("}\n");
        } else if (u.headerCheck()) {
            b.append(I2).append("if (!headerMatches(sheet, sheetName, ").append(h).append(", evaluator, result)) {\n");
            b.append(I3).append(next ? "continue;\n" : "return;\n");
            b.append(I2).append("}\n");
        }
        if (crossFirst) {
            if (next) {
                b.append(I2).append("if (result.").append(crossKeys(spec)).append(" == null) {\n");
                b.append(I3).append("result.").append(crossKeys(spec)).append(" = new HashSet<>();\n");
                b.append(I2).append("}\n");
            } else {
                b.append(I2).append("result.").append(crossKeys(spec)).append(" = new HashSet<>();\n");
            }
        }
        if (!next && !streaming) {
            b.append(counters);
        }
        if (streaming) {
            b.append(I2).append("while ((row = rows.next()) != null) {\n");
            b.append(I3).append("int r = rows.rowIndex;\n");
        } else {
            b.append(I2).append("for (int r = HEADER_ROW + 1; r <= sheet.getLastRowNum(); r++) {\n");
            b.append(I3).append("Row row = sheet.getRow(r);\n");
        }
        if (u.skipBlank()) {
            b.append(I3).append("if (blankRow(row").append(streaming ? "" : ", " + h + ".length, evaluator").append(")) {\n");
            b.append(I4).append("continue;\n");
            b.append(I3).append("}\n");
        }
        if (u.maxErrors() > 0) {
            b.append(I3).append("if (result.errorList.size() >= MAX_ERRORS) {\n");
            b.append(I4).append("result.errorList.add(new UploadError(sheetName, r + 1, \"\", \"\", \"\", \"에러가 \" + MAX_ERRORS + \"건을 넘어 나머지 행은 확인하지 않았습니다.\"));\n");
            b.append(I4).append("return;\n");
            b.append(I3).append("}\n");
        }
        if (u.maxRows() > 0) {
            b.append(I3).append("if (++count > MAX_ROWS) {\n");
            b.append(I4).append("result.errorList.add(new UploadError(sheetName, r + 1, \"\", \"\", \"\", \"한 번에 \" + MAX_ROWS + \"행까지 올릴 수 있습니다.\"));\n");
            b.append(I4).append("return;\n");
            b.append(I3).append("}\n");
        }
        b.append(I3).append("result.totalCount++;\n");
        b.append(I3).append("int errorsBefore = result.errorList.size();\n");
        b.append(I3).append("RowReader cells = new RowReader(sheetName, row, r, ").append(h).append(streaming ? "" : ", evaluator").append(", result.errorList);\n");
        b.append(I3).append(s.dto()).append(" dto = new ").append(s.dto()).append("();\n");
        for (int i = 0; i < s.cols().size(); i++) {
            Col c = s.cols().get(i);
            String call = switch (c.type()) {
                case STRING -> "text(" + i + ", " + c.required() + ", " + c.maxBytes() + ")";
                case YN -> "yn(" + i + ", " + c.required() + ")";
                case INT -> "integer(" + i + ", " + c.required() + ")";
                case LONG -> "longValue(" + i + ", " + c.required() + ")";
                case MONEY, DECIMAL -> "decimal(" + i + ", " + c.required() + ")";
                case PERCENT -> "percent(" + i + ", " + c.required() + ")";
                case DATE -> "date(" + i + ", " + c.required() + ")";
                case DATETIME -> "dateTime(" + i + ", " + c.required() + ")";
            };
            b.append(I3).append("dto.set").append(cap(c.field())).append("(cells.").append(call).append(");\n");
        }
        for (Col c : s.cols()) {
            if (!c.code()) {
                continue;
            }
            int i = s.cols().indexOf(c);
            String v = "dto." + getter(c);
            b.append(I3).append("if (").append(v).append(" != null && !").append(codeVar(spec, s, c)).append(".contains(").append(v).append(")) {\n");
            b.append(I4).append("cells.error(").append(i).append(", ").append(v).append(", \"허용하지 않는 코드 값입니다.\");\n");
            b.append(I3).append("}\n");
        }
        if (crossFirst) {
            String v = "dto." + getter(s.cols().get(0));
            b.append(I3).append("if (").append(v).append(" != null) {\n");
            b.append(I4).append("result.").append(crossKeys(spec)).append(".add(String.valueOf(").append(v).append("));\n");
            b.append(I3).append("}\n");
        }
        if (u.crossCheck()) {
            int sheetIndex = spec.sheets().indexOf(s);
            for (int[] f : crossFields(spec)) {
                if (f[0] != sheetIndex) {
                    continue;
                }
                String v = "dto." + getter(s.cols().get(f[1]));
                b.append(I3).append("if (result.").append(crossKeys(spec)).append(" != null && ").append(v).append(" != null && !result.")
                        .append(crossKeys(spec)).append(".contains(String.valueOf(").append(v).append("))) {\n");
                b.append(I4).append("cells.error(").append(f[1]).append(", String.valueOf(").append(v).append("), ")
                        .append(quote("「" + spec.sheets().get(0).name().strip() + "」 시트에 없는 값입니다.")).append(");\n");
                b.append(I3).append("}\n");
            }
        }
        for (Col c : uniques) {
            int i = s.cols().indexOf(c);
            String v = "dto." + getter(c);
            String keyExpr = c.type() == ColType.STRING || c.type() == ColType.YN ? v : "String.valueOf(" + v + ")";
            b.append(I3).append("if (").append(v).append(" != null) {\n");
            if (next) {
                b.append(I4).append("String seen = ").append(c.field()).append("Rows.putIfAbsent(").append(keyExpr).append(", sheetName + \" \" + (r + 1));\n");
                b.append(I4).append("if (seen != null) {\n");
                b.append(I5).append("cells.error(").append(i).append(", ").append(keyExpr).append(", \"파일 안에서 중복입니다(처음 \" + seen + \"행).\");\n");
            } else {
                b.append(I4).append("Integer first = ").append(c.field()).append("Rows.putIfAbsent(").append(keyExpr).append(", r + 1);\n");
                b.append(I4).append("if (first != null) {\n");
                b.append(I5).append("cells.error(").append(i).append(", ").append(keyExpr).append(", \"파일 안에서 중복입니다(처음 \" + first + \"행).\");\n");
            }
            b.append(I4).append("}\n");
            b.append(I3).append("}\n");
        }
        b.append(I3).append("if (result.errorList.size() == errorsBefore) {\n");
        b.append(I4).append("result.").append(resultList(spec, s)).append(".add(dto);\n");
        b.append(I3).append("}\n");
        b.append(I2).append("}\n");
        if (!inner.isEmpty()) {
            for (String line : b.toString().split("\n")) {
                out.append(line.isEmpty() ? "" : inner + line).append('\n');
            }
        }
        if (streaming) {
            out.append(next ? I3 : I2).append("}\n");
        }
        if (next) {
            out.append(I2).append("}\n");
        }
        out.append(I1).append("}\n\n");
    }

    /** 대용량 읽기의 파일 열기: 올린 파일을 임시 파일로 두고 xlsx 안의 XML 을 앞에서부터 읽는다. */
    private static void streamOpen(Spec spec, StringBuilder b, Set<String> im) {
        im.add("java.nio.file.Files");
        im.add("java.nio.file.Path");
        im.add("java.nio.file.StandardCopyOption");
        im.add("org.apache.poi.openxml4j.opc.OPCPackage");
        im.add("org.apache.poi.openxml4j.opc.PackageAccess");
        b.append("""
                        Path temp = Files.createTempFile("excel-upload", ".xlsx");
                        try {
                            try (InputStream in = FileMagic.prepareToCheckMagic(file.getInputStream())) {
                                FileMagic magic = FileMagic.valueOf(in);
                                if (magic != FileMagic.OOXML) {
                                    result.errorList.add(new UploadError("", 0, "", "", fileName, magic == FileMagic.OLE2
                                            ? "암호가 걸렸거나 옛 형식(.xls)인 파일입니다. 암호를 풀고 .xlsx 로 저장해 올려 주세요." : "엑셀 파일이 아니거나 깨진 파일입니다."));
                                    return result;
                                }
                                Files.copy(in, temp, StandardCopyOption.REPLACE_EXISTING);
                            }
                            try (OPCPackage pkg = OPCPackage.open(temp.toFile(), PackageAccess.READ)) {
                                XlsxFile xlsx = new XlsxFile(pkg);
                """);
        if (multi(spec)) {
            for (Sheet s : spec.sheets()) {
                b.append(I4).append("read").append(s.dto()).append("Sheet(xlsx, ").append(quote(s.name().strip())).append(", result").append(sheetCodeArgs(spec, s)).append(");\n");
            }
        } else {
            Sheet s = spec.sheets().get(0);
            b.append(I4).append("read").append(s.dto()).append("Sheet(xlsx, xlsx.names.isEmpty() ? ").append(quote(s.name().strip()))
                    .append(" : xlsx.names.get(0), result").append(sheetCodeArgs(spec, s)).append(");\n");
        }
        b.append("""
                            }
                        } catch (OpenXML4JException | XMLStreamException e) {
                            // 중간에 깨진 파일은 앞에서 읽은 행도 돌려주지 않는다
                            result = new UploadResult();
                            result.errorList.add(new UploadError("", 0, "", "", fileName, "엑셀 파일이 아니거나 깨진 파일입니다."));
                        } finally {
                            Files.deleteIfExists(temp);
                        }
                        return result;
                    }

                """);
    }

    /** 대용량 읽기의 도우미 클래스: XlsxFile(시트 이름 · 공유 문자열 · 날짜 서식), SheetRows(한 시트를 한 행씩). */
    private static void streamClasses(Spec spec, Set<ColType> types, StringBuilder b, Set<String> im) {
        boolean dates = types.contains(ColType.DATE) || types.contains(ColType.DATETIME);
        boolean v3 = spec.poi() == Poi.V3;
        im.add("java.io.Closeable");
        im.add("java.math.BigDecimal");
        im.add("java.time.LocalDateTime");
        im.add("java.time.format.DateTimeFormatter");
        im.add("java.util.Arrays");
        im.add("javax.xml.stream.XMLInputFactory");
        im.add("javax.xml.stream.XMLStreamConstants");
        im.add("javax.xml.stream.XMLStreamException");
        im.add("javax.xml.stream.XMLStreamReader");
        im.add("org.apache.poi.openxml4j.exceptions.OpenXML4JException");
        im.add("org.apache.poi.ss.SpreadsheetVersion");
        im.add("org.apache.poi.xssf.eventusermodel.XSSFReader");
        im.add("org.apache.poi.xssf.model.StylesTable");
        im.add("org.apache.poi.xssf.usermodel.XSSFCellStyle");
        im.add("org.apache.poi.xssf.usermodel.XSSFRichTextString");
        if (v3) {
            im.add("java.time.ZoneId");
        }
        b.append(STREAM_CLASSES
                .replace("@STRIP@", strip(spec))
                .replace("@DATE@", v3 ? "LocalDateTime.ofInstant(DateUtil.getJavaDate(number, xlsx.date1904).toInstant(), ZoneId.systemDefault())"
                        : "DateUtil.getLocalDateTime(number, xlsx.date1904)")
                .replace("@SHOWN@", dates ? "date.toLocalTime().toSecondOfDay() == 0 ? date.format(SHOWN_DATE) : date.format(SHOWN_DATE_TIME)"
                        : "date.format(DateTimeFormatter.ISO_LOCAL_DATE)"));
    }

    private static final String STREAM_CLASSES = """

                /** 통째로 메모리에 올리지 않고 읽는 xlsx. 시트 이름은 파일에 있는 순서, 문자열 표와 날짜 서식만 메모리에 둔다. */
                private static final class XlsxFile {
                    private static final String[] XML_SIZE_LIMITS = {"http://www.oracle.com/xml/jaxp/properties/maxGeneralEntitySizeLimit",
                            "http://www.oracle.com/xml/jaxp/properties/totalEntitySizeLimit"};
                    private final XSSFReader reader;
                    private final List<String> strings = new ArrayList<>();
                    private final List<String> names = new ArrayList<>();
                    private final boolean[] dateStyles;
                    private final boolean date1904;

                    XlsxFile(OPCPackage pkg) throws IOException, OpenXML4JException, XMLStreamException {
                        reader = new XSSFReader(pkg);
                        try (InputStream in = reader.getSharedStringsData()) {
                            if (in != null) {
                                readStrings(in);
                            }
                        }
                        StylesTable styles = reader.getStylesTable();
                        dateStyles = new boolean[styles == null ? 0 : styles.getNumCellStyles()];
                        for (int i = 0; i < dateStyles.length; i++) {
                            XSSFCellStyle style = styles.getStyleAt(i);
                            dateStyles[i] = DateUtil.isADateFormat(style.getDataFormat(), style.getDataFormatString());
                        }
                        XSSFReader.SheetIterator sheets = (XSSFReader.SheetIterator) reader.getSheetsData();
                        while (sheets.hasNext()) {
                            sheets.next().close();
                            names.add(sheets.getSheetName());
                        }
                        try (InputStream in = reader.getWorkbookData()) {
                            date1904 = usesDate1904(in);
                        }
                    }

                    /** 공유 문자열 표. 일본어 후리가나(rPh)는 뺀다. */
                    private void readStrings(InputStream in) throws XMLStreamException {
                        XMLStreamReader xml = xmlReader(in);
                        StringBuilder text = new StringBuilder();
                        boolean phonetic = false;
                        while (xml.hasNext()) {
                            int event = xml.next();
                            if (event != XMLStreamConstants.START_ELEMENT && event != XMLStreamConstants.END_ELEMENT) {
                                continue;
                            }
                            boolean start = event == XMLStreamConstants.START_ELEMENT;
                            String tag = xml.getLocalName();
                            if (tag.equals("rPh")) {
                                phonetic = start;
                            } else if (tag.equals("t") && start && !phonetic) {
                                text.append(xml.getElementText());
                            } else if (tag.equals("si") && !start) {
                                strings.add(SheetRows.decode(text.toString()));
                                text.setLength(0);
                            }
                        }
                    }

                    /** 1904 년부터 세는 날짜(옛 맥 엑셀)를 쓰는 파일인지 */
                    private static boolean usesDate1904(InputStream in) throws XMLStreamException {
                        XMLStreamReader xml = xmlReader(in);
                        while (xml.hasNext()) {
                            if (xml.next() == XMLStreamConstants.START_ELEMENT && xml.getLocalName().equals("workbookPr")) {
                                String value = xml.getAttributeValue(null, "date1904");
                                return "1".equals(value) || "true".equals(value);
                            }
                        }
                        return false;
                    }

                    /** 외부 엔티티 · DTD 를 읽지 않는 XML 리더. 새 JDK 는 & · < 같은 글자를 파일당 10만 개까지만 읽어서 그 제한을 푼다. */
                    static XMLStreamReader xmlReader(InputStream in) throws XMLStreamException {
                        XMLInputFactory factory = XMLInputFactory.newInstance();
                        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
                        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
                        for (String limit : XML_SIZE_LIMITS) {
                            if (factory.isPropertySupported(limit)) {
                                factory.setProperty(limit, "0");
                            }
                        }
                        return factory.createXMLStreamReader(in);
                    }

                    /** 대소문자 구분 없이 찾은 시트의 실제 이름, 없으면 null */
                    String find(String name) {
                        for (String n : names) {
                            if (n.equalsIgnoreCase(name)) {
                                return n;
                            }
                        }
                        return null;
                    }

                    SheetRows open(String name, int columns) throws IOException, OpenXML4JException, XMLStreamException {
                        XSSFReader.SheetIterator sheets = (XSSFReader.SheetIterator) reader.getSheetsData();
                        while (sheets.hasNext()) {
                            InputStream in = sheets.next();
                            if (sheets.getSheetName().equalsIgnoreCase(name)) {
                                return new SheetRows(this, in, columns);
                            }
                            in.close();
                        }
                        throw new IOException("시트가 없습니다: " + name);
                    }
                }

                /** 한 시트를 위에서부터 한 행씩 읽는다. 파일에 없는 빈 행은 빈 값으로 채워 행 번호를 맞춘다. */
                private static final class SheetRows implements Closeable {
                    private final XlsxFile xlsx;
                    private final InputStream in;
                    private final XMLStreamReader xml;
                    private final String[] cells;
                    private final String[] blank;
                    private int readIndex = -1;
                    private int rowIndex = -1;

                    SheetRows(XlsxFile xlsx, InputStream in, int columns) throws XMLStreamException {
                        this.xlsx = xlsx;
                        this.in = in;
                        this.xml = XlsxFile.xmlReader(in);
                        this.cells = new String[columns];
                        this.blank = new String[columns];
                        Arrays.fill(blank, "");
                    }

                    /** 다음 행의 셀 값(배열은 다시 쓴다). 끝이면 null */
                    String[] next() throws XMLStreamException {
                        while (readIndex <= rowIndex) {
                            if (!readRow()) {
                                return null;
                            }
                        }
                        rowIndex++;
                        return rowIndex < readIndex ? blank : cells;
                    }

                    /** index 행까지 읽어 그 행을 돌려준다. 파일이 더 짧으면 빈 행 */
                    String[] moveTo(int index) throws XMLStreamException {
                        String[] row = blank;
                        while (row != null && rowIndex < index) {
                            row = next();
                        }
                        return row == null ? blank : row;
                    }

                    private boolean readRow() throws XMLStreamException {
                        int column = -1;
                        while (xml.hasNext()) {
                            int event = xml.next();
                            if (event == XMLStreamConstants.START_ELEMENT && xml.getLocalName().equals("row")) {
                                String no = xml.getAttributeValue(null, "r");
                                readIndex = no == null ? readIndex + 1 : Integer.parseInt(no) - 1;
                                if (readIndex > SpreadsheetVersion.EXCEL2007.getLastRowIndex()) {
                                    throw new XMLStreamException("엑셀에 없는 행 번호입니다: " + no);
                                }
                                Arrays.fill(cells, "");
                            } else if (event == XMLStreamConstants.START_ELEMENT && xml.getLocalName().equals("c")) {
                                String ref = xml.getAttributeValue(null, "r");
                                column = ref == null ? column + 1 : columnOf(ref);
                                String value = readCell();
                                if (column < cells.length) {
                                    cells[column] = value;
                                }
                            } else if (event == XMLStreamConstants.END_ELEMENT && xml.getLocalName().equals("row")) {
                                return true;
                            } else if (event == XMLStreamConstants.END_ELEMENT && xml.getLocalName().equals("sheetData")) {
                                return false;
                            }
                        }
                        return false;
                    }

                    /** AB12 의 컬럼 번호(0부터) */
                    private static int columnOf(String ref) {
                        int column = 0;
                        for (int i = 0; i < ref.length() && Character.isLetter(ref.charAt(i)); i++) {
                            column = column * 26 + Character.toUpperCase(ref.charAt(i)) - 'A' + 1;
                        }
                        return column - 1;
                    }

                    private String readCell() throws XMLStreamException {
                        String type = xml.getAttributeValue(null, "t");
                        String style = xml.getAttributeValue(null, "s");
                        StringBuilder text = new StringBuilder();
                        boolean phonetic = false;
                        while (xml.hasNext()) {
                            int event = xml.next();
                            if (event == XMLStreamConstants.END_ELEMENT && xml.getLocalName().equals("c")) {
                                break;
                            }
                            if (event != XMLStreamConstants.START_ELEMENT && event != XMLStreamConstants.END_ELEMENT) {
                                continue;
                            }
                            String tag = xml.getLocalName();
                            if (tag.equals("rPh")) {
                                phonetic = event == XMLStreamConstants.START_ELEMENT;
                            } else if (event == XMLStreamConstants.START_ELEMENT && !phonetic && (tag.equals("v") || tag.equals("t"))) {
                                text.append(xml.getElementText());
                            }
                        }
                        return cellText(type, style, text.toString());
                    }

                    /** 셀 값을 화면에 보이는 문자열로 바꾼다. 수식은 파일에 저장된 계산 결과, 숫자는 지수 표기 없이, 날짜 셀은 yyyy-MM-dd(시간이 있으면 HH:mm:ss 까지). */
                    private String cellText(String type, String style, String value) {
                        if (value.isEmpty() || "e".equals(type)) {
                            return "";
                        }
                        if ("s".equals(type)) {
                            return xlsx.strings.get(Integer.parseInt(value)).@STRIP@;
                        }
                        if ("str".equals(type) || "inlineStr".equals(type)) {
                            return decode(value).@STRIP@;
                        }
                        if ("b".equals(type)) {
                            return value.equals("1") ? "Y" : "N";
                        }
                        double number = Double.parseDouble(value);
                        int styleNo = style == null ? 0 : Integer.parseInt(style);
                        if (styleNo < xlsx.dateStyles.length && xlsx.dateStyles[styleNo] && DateUtil.isValidExcelDate(number)) {
                            LocalDateTime date = @DATE@;
                            return @SHOWN@;
                        }
                        return BigDecimal.valueOf(number).stripTrailingZeros().toPlainString();
                    }

                    /** 엑셀이 _x000D_ 처럼 적어 둔 제어 문자를 되돌린다. */
                    private static String decode(String value) {
                        return value.contains("_x") ? new XSSFRichTextString(value).getString() : value;
                    }

                    @Override
                    public void close() throws IOException {
                        in.close();
                    }
                }
            """;

    private static void withNextSheets(boolean streaming, StringBuilder b) {
        b.append(I1).append("/** 「이름」 시트 뒤에 다운로드가 이어 쓴 「이름_2」 · 「이름_3」 시트까지 차례로 모은다. */\n");
        if (streaming) {
            b.append(I1).append("private static List<String> withNextSheets(XlsxFile xlsx, String first) {\n");
            b.append(I2).append("List<String> sheets = new ArrayList<>();\n");
            b.append(I2).append("sheets.add(first);\n");
            b.append(I2).append("for (int no = 2; xlsx.find(nextSheetName(first, no)) != null; no++) {\n");
            b.append(I3).append("sheets.add(xlsx.find(nextSheetName(first, no)));\n");
            b.append(I2).append("}\n");
            b.append(I2).append("return sheets;\n");
            b.append(I1).append("}\n\n");
            nextSheetName(b);
            return;
        }
        b.append(I1).append("private static List<Sheet> withNextSheets(Workbook wb, Sheet first) {\n");
        b.append(I2).append("List<Sheet> sheets = new ArrayList<>();\n");
        b.append(I2).append("sheets.add(first);\n");
        b.append(I2).append("for (int no = 2; wb.getSheet(nextSheetName(first.getSheetName(), no)) != null; no++) {\n");
        b.append(I3).append("sheets.add(wb.getSheet(nextSheetName(first.getSheetName(), no)));\n");
        b.append(I2).append("}\n");
        b.append(I2).append("return sheets;\n");
        b.append(I1).append("}\n\n");
        nextSheetName(b);
    }

    /** Java 8 에는 record 가 없다: 같은 이름의 값 메서드를 둔 클래스. JSON 키는 public 필드 이름(record 와 같음). */
    private static void uploadErrorClass(StringBuilder b) {
        String[][] fields = {{"String", "sheetName"}, {"int", "rowNum"}, {"String", "columnName"}, {"String", "cellRef"}, {"String", "value"}, {"String", "message"}};
        b.append(I1).append("public static final class UploadError {\n");
        StringBuilder params = new StringBuilder();
        for (String[] f : fields) {
            b.append(I2).append("public final ").append(f[0]).append(' ').append(f[1]).append(";\n");
            params.append(params.length() == 0 ? "" : ", ").append(f[0]).append(' ').append(f[1]);
        }
        b.append('\n');
        b.append(I2).append("public UploadError(").append(params).append(") {\n");
        for (String[] f : fields) {
            b.append(I3).append("this.").append(f[1]).append(" = ").append(f[1]).append(";\n");
        }
        b.append(I2).append("}\n");
        for (String[] f : fields) {
            b.append('\n');
            b.append(I2).append("public ").append(f[0]).append(' ').append(f[1]).append("() {\n");
            b.append(I3).append("return ").append(f[1]).append(";\n");
            b.append(I2).append("}\n");
        }
        b.append(I1).append("}\n\n");
    }

    private static void cellText(Spec spec, Set<ColType> types, StringBuilder b, Set<String> im) {
        if (j8(spec)) {
            cellText8(spec, types, b, im);
            return;
        }
        boolean dates = types.contains(ColType.DATE) || types.contains(ColType.DATETIME);
        im.add("java.math.BigDecimal");
        b.append(I1).append("/** 셀 값을 화면에 보이는 문자열로 읽는다. 수식은 계산한 값, 숫자는 지수 표기 없이, 날짜 셀은 yyyy-MM-dd(시간이 있으면 HH:mm:ss 까지). 빈 셀은 빈 문자열. */\n");
        b.append(I1).append("static String cellText(Cell cell, FormulaEvaluator evaluator) {\n");
        b.append(I2).append("if (cell == null) {\n");
        b.append(I3).append("return \"\";\n");
        b.append(I2).append("}\n");
        b.append(I2).append("CellType type = cell.getCellType() == CellType.FORMULA ? evaluator.evaluateFormulaCell(cell) : cell.getCellType();\n");
        b.append(I2).append("return switch (type) {\n");
        b.append(I3).append("case STRING -> cell.getStringCellValue().strip();\n");
        b.append(I3).append("case NUMERIC -> {\n");
        b.append(I4).append("if (DateUtil.isCellDateFormatted(cell)) {\n");
        if (dates) {
            b.append(I5).append("LocalDateTime value = cell.getLocalDateTimeCellValue();\n");
            b.append(I5).append("yield value.toLocalTime().toSecondOfDay() == 0 ? value.format(SHOWN_DATE) : value.format(SHOWN_DATE_TIME);\n");
        } else {
            im.add("java.time.format.DateTimeFormatter");
            b.append(I5).append("yield cell.getLocalDateTimeCellValue().format(DateTimeFormatter.ISO_LOCAL_DATE);\n");
        }
        b.append(I4).append("}\n");
        b.append(I4).append("yield BigDecimal.valueOf(cell.getNumericCellValue()).stripTrailingZeros().toPlainString();\n");
        b.append(I3).append("}\n");
        b.append(I3).append("case BOOLEAN -> cell.getBooleanCellValue() ? \"Y\" : \"N\";\n");
        b.append(I3).append("default -> \"\";\n");
        b.append(I2).append("};\n");
        b.append(I1).append("}\n\n");
    }

    /** cellText 의 Java 8 모양: 고전 switch, 3.17 은 getCellTypeEnum 과 Date 로 읽는다. */
    private static void cellText8(Spec spec, Set<ColType> types, StringBuilder b, Set<String> im) {
        boolean dates = types.contains(ColType.DATE) || types.contains(ColType.DATETIME);
        boolean v3 = spec.poi() == Poi.V3;
        im.add("java.math.BigDecimal");
        b.append(I1).append("/** 셀 값을 화면에 보이는 문자열로 읽는다. 수식은 계산한 값, 숫자는 지수 표기 없이, 날짜 셀은 yyyy-MM-dd(시간이 있으면 HH:mm:ss 까지). 빈 셀은 빈 문자열. */\n");
        b.append(I1).append("static String cellText(Cell cell, FormulaEvaluator evaluator) {\n");
        b.append(I2).append("if (cell == null) {\n");
        b.append(I3).append("return \"\";\n");
        b.append(I2).append("}\n");
        if (v3) {
            b.append(I2).append("CellType type = cell.getCellTypeEnum() == CellType.FORMULA ? evaluator.evaluateFormulaCellEnum(cell) : cell.getCellTypeEnum();\n");
        } else {
            b.append(I2).append("CellType type = cell.getCellType() == CellType.FORMULA ? evaluator.evaluateFormulaCell(cell) : cell.getCellType();\n");
        }
        b.append(I2).append("switch (type) {\n");
        b.append(I3).append("case STRING:\n");
        b.append(I4).append("return cell.getStringCellValue().trim();\n");
        b.append(I3).append("case NUMERIC:\n");
        b.append(I4).append("if (DateUtil.isCellDateFormatted(cell)) {\n");
        im.add("java.time.LocalDateTime");
        if (v3) {
            im.add("java.time.ZoneId");
            b.append(I5).append("LocalDateTime value = LocalDateTime.ofInstant(cell.getDateCellValue().toInstant(), ZoneId.systemDefault());\n");
        } else {
            b.append(I5).append("LocalDateTime value = cell.getLocalDateTimeCellValue();\n");
        }
        if (dates) {
            b.append(I5).append("return value.toLocalTime().toSecondOfDay() == 0 ? value.format(SHOWN_DATE) : value.format(SHOWN_DATE_TIME);\n");
        } else {
            im.add("java.time.format.DateTimeFormatter");
            b.append(I5).append("return value.format(DateTimeFormatter.ISO_LOCAL_DATE);\n");
        }
        b.append(I4).append("}\n");
        b.append(I4).append("return BigDecimal.valueOf(cell.getNumericCellValue()).stripTrailingZeros().toPlainString();\n");
        b.append(I3).append("case BOOLEAN:\n");
        b.append(I4).append("return cell.getBooleanCellValue() ? \"Y\" : \"N\";\n");
        b.append(I3).append("default:\n");
        b.append(I4).append("return \"\";\n");
        b.append(I2).append("}\n");
        b.append(I1).append("}\n\n");
    }

    private static void rowReader(Spec spec, Set<ColType> types, StringBuilder b, Set<String> im) {
        im.add("java.nio.charset.StandardCharsets");
        b.append(I1).append("/** 한 행을 읽으며 컬럼마다 밸리데이션한다. 걸리면 errors 에 넣고 null 을 돌려준다. */\n");
        b.append(I1).append("private static final class RowReader {\n");
        b.append(I2).append("private final String sheetName;\n");
        boolean streaming = spec.up().streaming();
        b.append(I2).append("private final ").append(streaming ? "String[]" : "Row").append(" row;\n");
        b.append(I2).append("private final int rowIndex;\n");
        b.append(I2).append("private final String[] headers;\n");
        if (!streaming) {
            b.append(I2).append("private final FormulaEvaluator evaluator;\n");
        }
        b.append(I2).append("private final List<UploadError> errors;\n\n");
        b.append(I2).append("RowReader(String sheetName, ").append(streaming ? "String[] row, int rowIndex, String[] headers" : "Row row, int rowIndex, String[] headers, FormulaEvaluator evaluator")
                .append(", List<UploadError> errors) {\n");
        b.append(I3).append("this.sheetName = sheetName;\n");
        b.append(I3).append("this.row = row;\n");
        b.append(I3).append("this.rowIndex = rowIndex;\n");
        b.append(I3).append("this.headers = headers;\n");
        if (!streaming) {
            b.append(I3).append("this.evaluator = evaluator;\n");
        }
        b.append(I3).append("this.errors = errors;\n");
        b.append(I2).append("}\n\n");
        b.append(I2).append("void error(int c, String value, String message) {\n");
        b.append(I3).append("errors.add(new UploadError(sheetName, rowIndex + 1, headers[c], new CellReference(rowIndex, c).formatAsString(), value, message));\n");
        b.append(I2).append("}\n\n");
        b.append(I2).append("/** 빈 값이면 null. required 인데 비었으면 에러. */\n");
        b.append(I2).append("private String raw(int c, boolean required) {\n");
        b.append(I3).append("String value = ").append(streaming ? "row[c]" : "cellText(row == null ? null : row.getCell(c), evaluator)").append(";\n");
        b.append(I3).append("if (value.isEmpty()) {\n");
        b.append(I4).append("if (required) {\n");
        b.append(I5).append("error(c, value, \"필수 값입니다.\");\n");
        b.append(I4).append("}\n");
        b.append(I4).append("return null;\n");
        b.append(I3).append("}\n");
        b.append(I3).append("return value;\n");
        b.append(I2).append("}\n");
        boolean anyNumber = false;
        for (ColType t : types) {
            anyNumber |= t.numeric();
        }
        if (types.contains(ColType.STRING)) {
            b.append('\n');
            b.append(I2).append("/** maxBytes 가 0 보다 크면 UTF-8 바이트 길이를 본다(한글 1자 3바이트). */\n");
            b.append(I2).append("String text(int c, boolean required, int maxBytes) {\n");
            b.append(I3).append("String value = raw(c, required);\n");
            b.append(I3).append("if (value != null && maxBytes > 0) {\n");
            b.append(I4).append("int bytes = value.getBytes(StandardCharsets.UTF_8).length;\n");
            b.append(I4).append("if (bytes > maxBytes) {\n");
            b.append(I5).append("error(c, value, \"최대 \" + maxBytes + \"바이트까지 넣을 수 있습니다(지금 \" + bytes + \"바이트).\");\n");
            b.append(I5).append("return null;\n");
            b.append(I4).append("}\n");
            b.append(I3).append("}\n");
            b.append(I3).append("return value;\n");
            b.append(I2).append("}\n");
        }
        if (types.contains(ColType.YN)) {
            b.append('\n');
            b.append(I2).append("String yn(int c, boolean required) {\n");
            b.append(I3).append("String value = raw(c, required);\n");
            b.append(I3).append("if (value == null) {\n");
            b.append(I4).append("return null;\n");
            b.append(I3).append("}\n");
            b.append(I3).append("String upper = value.toUpperCase(Locale.ROOT);\n");
            b.append(I3).append("if (!upper.equals(\"Y\") && !upper.equals(\"N\")) {\n");
            b.append(I4).append("error(c, value, \"Y 또는 N 만 넣을 수 있습니다.\");\n");
            b.append(I4).append("return null;\n");
            b.append(I3).append("}\n");
            b.append(I3).append("return upper;\n");
            b.append(I2).append("}\n");
        }
        if (anyNumber) {
            b.append('\n');
            b.append(I2).append("/** 1,234 처럼 쉼표가 있어도 숫자로 읽는다. */\n");
            b.append(I2).append("BigDecimal decimal(int c, boolean required) {\n");
            b.append(I3).append("String value = raw(c, required);\n");
            b.append(I3).append("if (value == null) {\n");
            b.append(I4).append("return null;\n");
            b.append(I3).append("}\n");
            b.append(I3).append("try {\n");
            b.append(I4).append("return new BigDecimal(value.replace(\",\", \"\"));\n");
            b.append(I3).append("} catch (NumberFormatException e) {\n");
            b.append(I4).append("error(c, value, \"숫자가 아닙니다.\");\n");
            b.append(I4).append("return null;\n");
            b.append(I3).append("}\n");
            b.append(I2).append("}\n");
        }
        if (types.contains(ColType.INT) || types.contains(ColType.LONG)) {
            b.append('\n');
            b.append(I2).append("private Long whole(int c, boolean required, long min, long max) {\n");
            b.append(I3).append("BigDecimal value = decimal(c, required);\n");
            b.append(I3).append("if (value == null) {\n");
            b.append(I4).append("return null;\n");
            b.append(I3).append("}\n");
            b.append(I3).append("if (value.stripTrailingZeros().scale() > 0) {\n");
            b.append(I4).append("error(c, value.toPlainString(), \"정수만 넣을 수 있습니다.\");\n");
            b.append(I4).append("return null;\n");
            b.append(I3).append("}\n");
            b.append(I3).append("if (value.compareTo(BigDecimal.valueOf(min)) < 0 || value.compareTo(BigDecimal.valueOf(max)) > 0) {\n");
            b.append(I4).append("error(c, value.toPlainString(), \"숫자가 너무 큽니다.\");\n");
            b.append(I4).append("return null;\n");
            b.append(I3).append("}\n");
            b.append(I3).append("return value.longValueExact();\n");
            b.append(I2).append("}\n");
        }
        if (types.contains(ColType.INT)) {
            b.append('\n');
            b.append(I2).append("Integer integer(int c, boolean required) {\n");
            b.append(I3).append("Long value = whole(c, required, Integer.MIN_VALUE, Integer.MAX_VALUE);\n");
            b.append(I3).append("return value == null ? null : value.intValue();\n");
            b.append(I2).append("}\n");
        }
        if (types.contains(ColType.LONG)) {
            b.append('\n');
            b.append(I2).append("Long longValue(int c, boolean required) {\n");
            b.append(I3).append("return whole(c, required, Long.MIN_VALUE, Long.MAX_VALUE);\n");
            b.append(I2).append("}\n");
        }
        if (types.contains(ColType.PERCENT)) {
            b.append('\n');
            b.append(I2).append("/** 셀이 퍼센트 서식이면 0.125, 문자열 「12.5%」 도 0.125 로 읽는다. */\n");
            b.append(I2).append("BigDecimal percent(int c, boolean required) {\n");
            b.append(I3).append("String value = raw(c, required);\n");
            b.append(I3).append("if (value == null) {\n");
            b.append(I4).append("return null;\n");
            b.append(I3).append("}\n");
            b.append(I3).append("boolean sign = value.endsWith(\"%\");\n");
            b.append(I3).append("try {\n");
            b.append(I4).append("BigDecimal number = new BigDecimal((sign ? value.substring(0, value.length() - 1) : value).replace(\",\", \"\").").append(strip(spec)).append(");\n");
            b.append(I4).append("return sign ? number.movePointLeft(2) : number;\n");
            b.append(I3).append("} catch (NumberFormatException e) {\n");
            b.append(I4).append("error(c, value, \"퍼센트 숫자가 아닙니다(예: 12.5% 또는 0.125).\");\n");
            b.append(I4).append("return null;\n");
            b.append(I3).append("}\n");
            b.append(I2).append("}\n");
        }
        if (types.contains(ColType.DATE)) {
            b.append('\n');
            b.append(I2).append("/** 날짜 셀, 2026-12-31 · 20261231 · 2026.12.31 · 2026/12/31 을 읽는다. 날짜 셀에 시간이 있으면 날짜만 쓴다. */\n");
            b.append(I2).append("LocalDate date(int c, boolean required) {\n");
            b.append(I3).append("String value = raw(c, required);\n");
            b.append(I3).append("if (value == null) {\n");
            b.append(I4).append("return null;\n");
            b.append(I3).append("}\n");
            b.append(I3).append("String day = value.length() > 10 && value.charAt(10) == ' ' ? value.substring(0, 10) : value;\n");
            b.append(I3).append("for (DateTimeFormatter format : DATE_FORMATS) {\n");
            b.append(I4).append("try {\n");
            b.append(I5).append("return LocalDate.parse(day, format);\n");
            b.append(I4).append("} catch (DateTimeParseException e) {\n");
            b.append(I5).append("// 다음 형식으로\n");
            b.append(I4).append("}\n");
            b.append(I3).append("}\n");
            b.append(I3).append("error(c, value, \"날짜 형식이 아닙니다(예: 2026-12-31).\");\n");
            b.append(I3).append("return null;\n");
            b.append(I2).append("}\n");
        }
        if (types.contains(ColType.DATETIME)) {
            b.append('\n');
            b.append(I2).append("/** 날짜시간 셀, 2026-12-31 13:30:00 · 2026-12-31 13:30 · 20261231133000 을 읽는다. 날짜만 있으면 0시. */\n");
            b.append(I2).append("LocalDateTime dateTime(int c, boolean required) {\n");
            b.append(I3).append("String value = raw(c, required);\n");
            b.append(I3).append("if (value == null) {\n");
            b.append(I4).append("return null;\n");
            b.append(I3).append("}\n");
            b.append(I3).append("String full = value.length() == 10 ? value + \" 00:00:00\" : value;\n");
            b.append(I3).append("for (DateTimeFormatter format : DATE_TIME_FORMATS) {\n");
            b.append(I4).append("try {\n");
            b.append(I5).append("return LocalDateTime.parse(full, format);\n");
            b.append(I4).append("} catch (DateTimeParseException e) {\n");
            b.append(I5).append("// 다음 형식으로\n");
            b.append(I4).append("}\n");
            b.append(I3).append("}\n");
            b.append(I3).append("error(c, value, \"날짜시간 형식이 아닙니다(예: 2026-12-31 13:30:00).\");\n");
            b.append(I3).append("return null;\n");
            b.append(I2).append("}\n");
        }
        b.append(I1).append("}\n");
    }

    private static void marked(Spec spec, StringBuilder b, Set<String> im) {
        im.add("java.io.OutputStream");
        im.add("java.util.LinkedHashMap");
        im.add("java.util.Map");
        im.add("org.apache.poi.ss.usermodel.CellStyle");
        im.add("org.apache.poi.ss.usermodel.ClientAnchor");
        im.add("org.apache.poi.ss.usermodel.Comment");
        im.add("org.apache.poi.ss.usermodel.CreationHelper");
        im.add("org.apache.poi.ss.usermodel.Drawing");
        im.add("org.apache.poi.ss.usermodel.FillPatternType");
        im.add("org.apache.poi.ss.usermodel.IndexedColors");
        b.append('\n');
        b.append(I1).append("/** 올린 파일에 에러 셀을 빨간 배경 · 메모로 표시하고, 행 끝에 「에러 내용」 컬럼을 붙여 out 에 쓴다. */\n");
        b.append(I1).append("public static void writeMarked(MultipartFile file, List<UploadError> errors, OutputStream out) throws IOException {\n");
        b.append(I2).append("try (InputStream in = file.getInputStream(); Workbook wb = WorkbookFactory.create(in)) {\n");
        b.append(I3).append("CreationHelper helper = wb.getCreationHelper();\n");
        b.append(I3).append("Map<String, StringBuilder> cellMessages = new LinkedHashMap<>();\n");
        b.append(I3).append("Map<String, StringBuilder> rowMessages = new LinkedHashMap<>();\n");
        b.append(I3).append("for (UploadError e : errors) {\n");
        b.append(I4).append("if (e.rowNum() <= 0 || wb.getSheet(e.sheetName()) == null) {\n");
        b.append(I5).append("continue;\n");
        b.append(I4).append("}\n");
        b.append(I4).append("String rowKey = e.sheetName() + \"\\n\" + e.rowNum();\n");
        b.append(I4).append("String text = e.columnName().isEmpty() ? e.message() : e.columnName() + \": \" + e.message();\n");
        String noText = j8(spec) ? ".length() == 0" : ".isEmpty()";
        b.append(I4).append("rowMessages.computeIfAbsent(rowKey, k -> new StringBuilder()).append(rowMessages.get(rowKey)").append(noText).append(" ? \"\" : \" / \").append(text);\n");
        b.append(I4).append("if (!e.cellRef().isEmpty()) {\n");
        b.append(I5).append("String cellKey = e.sheetName() + \"\\n\" + e.cellRef();\n");
        b.append(I5).append("cellMessages.computeIfAbsent(cellKey, k -> new StringBuilder()).append(cellMessages.get(cellKey)").append(noText).append(" ? \"\" : \"\\n\").append(e.message());\n");
        b.append(I4).append("}\n");
        b.append(I3).append("}\n");
        b.append(I3).append("for (Map.Entry<String, StringBuilder> e : cellMessages.entrySet()) {\n");
        b.append(I4).append("String[] key = e.getKey().split(\"\\n\", 2);\n");
        b.append(I4).append("Sheet sheet = wb.getSheet(key[0]);\n");
        b.append(I4).append("CellReference ref = new CellReference(key[1]);\n");
        b.append(I4).append("Row row = sheet.getRow(ref.getRow()) == null ? sheet.createRow(ref.getRow()) : sheet.getRow(ref.getRow());\n");
        b.append(I4).append("Cell cell = row.getCell(ref.getCol(), Row.MissingCellPolicy.CREATE_NULL_AS_BLANK);\n");
        b.append(I4).append("CellStyle style = wb.createCellStyle();\n");
        b.append(I4).append("style.cloneStyleFrom(cell.getCellStyle());\n");
        b.append(I4).append("style.setFillForegroundColor(IndexedColors.ROSE.getIndex());\n");
        b.append(I4).append("style.setFillPattern(FillPatternType.SOLID_FOREGROUND);\n");
        b.append(I4).append("cell.setCellStyle(style);\n");
        b.append(I4).append("cell.removeCellComment();\n");
        b.append(I4).append("Drawing<?> drawing = sheet.createDrawingPatriarch();\n");
        b.append(I4).append("ClientAnchor anchor = helper.createClientAnchor();\n");
        b.append(I4).append("anchor.setCol1(cell.getColumnIndex());\n");
        b.append(I4).append("anchor.setCol2(cell.getColumnIndex() + 3);\n");
        b.append(I4).append("anchor.setRow1(row.getRowNum());\n");
        b.append(I4).append("anchor.setRow2(row.getRowNum() + 3);\n");
        b.append(I4).append("Comment comment = drawing.createCellComment(anchor);\n");
        b.append(I4).append("comment.setString(helper.createRichTextString(e.getValue().toString()));\n");
        b.append(I4).append("cell.setCellComment(comment);\n");
        b.append(I3).append("}\n");
        b.append(I3).append("for (Map.Entry<String, StringBuilder> e : rowMessages.entrySet()) {\n");
        b.append(I4).append("String[] key = e.getKey().split(\"\\n\", 2);\n");
        b.append(I4).append("Sheet sheet = wb.getSheet(key[0]);\n");
        b.append(I4).append("int errorColumn = errorColumn(sheet);\n");
        b.append(I4).append("int rowIndex = Integer.parseInt(key[1]) - 1;\n");
        b.append(I4).append("Row row = sheet.getRow(rowIndex) == null ? sheet.createRow(rowIndex) : sheet.getRow(rowIndex);\n");
        b.append(I4).append("row.createCell(errorColumn).setCellValue(e.getValue().toString());\n");
        b.append(I3).append("}\n");
        b.append(I3).append("wb.write(out);\n");
        if (spec.poi() == Poi.V3) {
            im.add("org.apache.poi.openxml4j.exceptions.InvalidFormatException");
            b.append(I2).append("} catch (InvalidFormatException e) {\n");
            b.append(I3).append("throw new IOException(e);\n");
        }
        b.append(I2).append("}\n");
        b.append(I1).append("}\n\n");
        b.append(I1).append("/** 헤더 행 끝 다음 칸에 「에러 내용」 헤더를 넣고(이미 있으면 그 칸) 칸 번호를 돌려준다. */\n");
        b.append(I1).append("private static int errorColumn(Sheet sheet) {\n");
        b.append(I2).append("Row header = sheet.getRow(HEADER_ROW) == null ? sheet.createRow(HEADER_ROW) : sheet.getRow(HEADER_ROW);\n");
        b.append(I2).append("int last = Math.max(header.getLastCellNum(), 0);\n");
        b.append(I2).append("if (last > 0 && \"에러 내용\".equals(header.getCell(last - 1) == null ? null : header.getCell(last - 1).toString())) {\n");
        b.append(I3).append("return last - 1;\n");
        b.append(I2).append("}\n");
        b.append(I2).append("header.createCell(last).setCellValue(\"에러 내용\");\n");
        b.append(I2).append("return last;\n");
        b.append(I1).append("}\n");
    }

    // ---------------------------------------------------------------- DTO

    private static String dto(Spec spec, Sheet s) {
        Set<String> im = new TreeSet<>();
        StringBuilder b = new StringBuilder();
        b.append("public class ").append(s.dto()).append(" {\n\n");
        int order = 0;
        for (Col c : s.cols()) {
            switch (c.type().javaType) {
                case "BigDecimal" -> im.add("java.math.BigDecimal");
                case "LocalDate" -> im.add("java.time.LocalDate");
                case "LocalDateTime" -> im.add("java.time.LocalDateTime");
                default -> {
                }
            }
            b.append(I1).append("/** ").append(c.header().strip()).append(" */\n");
            if (spec.style() == Style.ANNOTATION) {
                b.append(I1).append("@ExcelColumn(header = ").append(quote(c.header().strip())).append(", order = ").append(++order);
                switch (c.type()) {
                    case YN -> b.append(", kind = ExcelUtil.Kind.YN");
                    case DECIMAL -> b.append(", kind = ExcelUtil.Kind.DECIMAL");
                    case PERCENT -> b.append(", kind = ExcelUtil.Kind.PERCENT");
                    default -> {
                    }
                }
                if (spec.upload()) {
                    if (c.required()) {
                        b.append(", required = true");
                    }
                    if (c.maxBytes() > 0 && c.type() == ColType.STRING) {
                        b.append(", maxBytes = ").append(c.maxBytes());
                    }
                    if (c.unique()) {
                        b.append(", unique = true");
                    }
                    if (c.code()) {
                        b.append(", code = ").append(quote(codeKey(spec, s, c)));
                    }
                }
                b.append(")\n");
            }
            b.append(I1).append("private ").append(c.type().javaType).append(' ').append(c.field()).append(";\n");
        }
        for (Col c : s.cols()) {
            String t = c.type().javaType;
            b.append('\n');
            b.append(I1).append("public ").append(t).append(" get").append(cap(c.field())).append("() {\n");
            b.append(I2).append("return ").append(c.field()).append(";\n");
            b.append(I1).append("}\n\n");
            b.append(I1).append("public void set").append(cap(c.field())).append('(').append(t).append(' ').append(c.field()).append(") {\n");
            b.append(I2).append("this.").append(c.field()).append(" = ").append(c.field()).append(";\n");
            b.append(I1).append("}\n");
        }
        b.append("}\n");
        return im.isEmpty() ? b.toString() : file(im, b.toString());
    }

}
