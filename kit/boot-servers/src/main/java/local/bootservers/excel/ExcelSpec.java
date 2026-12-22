package local.bootservers.excel;

import java.util.List;

/** 엑셀 작업대 「만들기」 옵션(IntelliJ 클래스 없음). ExcelGen 이 이것으로 POI 코드를 만든다. */
public final class ExcelSpec {

    private ExcelSpec() {
    }

    /** 컬럼 타입. javaType 은 DTO 필드 타입, format 은 다운로드 셀 서식(없으면 일반). */
    public enum ColType {
        STRING("문자열", "String", null),
        INT("정수 (Integer)", "Integer", "#,##0"),
        LONG("정수 (Long)", "Long", "#,##0"),
        MONEY("금액", "BigDecimal", "#,##0"),
        DECIMAL("소수", "BigDecimal", "#,##0.00"),
        PERCENT("퍼센트", "BigDecimal", "0.0%"),
        DATE("날짜", "LocalDate", "yyyy-mm-dd"),
        DATETIME("날짜시간", "LocalDateTime", "yyyy-mm-dd hh:mm:ss"),
        YN("Y/N", "String", null);

        public final String label;
        public final String javaType;
        public final String format;

        ColType(String label, String javaType, String format) {
            this.label = label;
            this.javaType = javaType;
            this.format = format;
        }

        public boolean numeric() {
            return this == INT || this == LONG || this == MONEY || this == DECIMAL || this == PERCENT;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /**
     * 컬럼 하나. group 은 두 줄 헤더의 윗줄(비우면 두 줄을 세로 병합), maxBytes 는 업로드 바이트 길이 제한(0 이면 없음),
     * code 는 업로드 때 공통코드 값만 허용(파라미터로 받음), unique 는 파일 안 중복 불가, merge 는 다운로드 때 같은 값 세로 병합.
     */
    public record Col(String field, String header, ColType type, String group, boolean required, int maxBytes,
                      boolean code, boolean unique, boolean merge) {
    }

    /** 시트 하나. name 은 시트 이름, dto 는 행 하나를 담는 클래스 이름. */
    public record Sheet(String name, String dto, List<Col> cols) {
    }

    public enum Format {
        XSSF("XSSF (.xlsx)"), SXSSF("SXSSF (대용량 .xlsx)"), CSV("CSV");

        public final String label;

        Format(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    public enum Output {
        RESPONSE("HttpServletResponse 로 쓰기"), RESPONSE_ENTITY("ResponseEntity<byte[]>"), FILE("파일로 저장");

        public final String label;

        Output(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    public enum Width {
        CHARS("문자 수로 계산"), AUTO("autoSizeColumn"), NONE("그대로");

        public final String label;

        Width(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /** 업로드에서 밸리데이션에 걸린 행을 돌려주는 방법. */
    public enum Result {
        ERRORS_ONLY("에러가 있으면 저장 안 함 · List<UploadError> 응답"),
        SPLIT("정상 · 에러 나눠서 응답 (확인 뒤 저장)"),
        PARTIAL("정상 행만 저장 · 에러 List 응답"),
        MARKED_FILE("에러 셀 표시한 엑셀 다시 내려주기");

        public final String label;

        Result(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /**
     * 다운로드 옵션. fileName 은 확장자 없는 파일 이름, window 는 SXSSF 가 메모리에 두는 행 수,
     * splitField 는 그 필드 값마다 시트를 나눔(비우면 안 나눔, 시트가 하나일 때만), overflow 는 시트 최대 행 수를 넘으면 다음 시트로.
     * list 는 목록 다운로드, template 는 헤더만 있는 빈 양식 다운로드(업로드용)를 만들지.
     */
    public record Download(Format format, Output output, String fileName, int window, boolean headerStyle, boolean freeze,
                           boolean filter, Width width, boolean sumRow, boolean overflow, String splitField, boolean list, boolean template) {
    }

    /**
     * 업로드 옵션. headerRow 는 엑셀에 보이는 헤더 행 번호(1부터), maxRows · maxErrors · maxFileMb 가 0 이면 제한 없음.
     * 시트가 하나면 첫 시트를, 여럿이면 시트 이름으로 찾는다. crossCheck 는 둘째 시트부터 첫 시트 첫 컬럼과 같은 필드 값이 첫 시트에 있는지 본다.
     * nextSheets 는 「부품」 다음의 「부품_2」 · 「부품_3」 시트(다운로드 「다음 시트」 가 만든 것)도 이어서 읽는다.
     * streaming 은 .xlsx 를 통째로 메모리에 올리지 않고 한 행씩 읽는다(대용량 읽기).
     */
    public record Upload(int headerRow, boolean headerCheck, boolean skipBlank, int maxRows, int maxErrors, int maxFileMb,
                         Result result, boolean crossCheck, boolean nextSheets, boolean streaming) {

        public Upload(int headerRow, boolean headerCheck, boolean skipBlank, int maxRows, int maxErrors, int maxFileMb,
                      Result result, boolean crossCheck, boolean nextSheets) {
            this(headerRow, headerCheck, skipBlank, maxRows, maxErrors, maxFileMb, result, crossCheck, nextSheets, false);
        }
    }

    /** 만든 코드가 맞출 POI 판. V5 밖의 판은 Java 8 문법 · javax.servlet 으로 만든다. */
    public enum Poi {
        V5("POI 5.x"), V4("POI 4.x (Java 8)"), V3("POI 3.17 (Java 8)");

        public final String label;

        Poi(String label) {
            this.label = label;
        }

        public boolean java8() {
            return this != V5;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /** 무엇을 만들지: 다운로드 · 업로드 · 둘 다(통합). */
    public enum Mode {
        DOWNLOAD, UPLOAD, BOTH
    }

    /** 코드 모양. */
    public enum Style {
        PLAIN("DTO 마다 클래스"), UTIL("공통 ExcelUtil"), ANNOTATION("DTO 어노테이션 @ExcelColumn");

        public final String label;

        Style(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /**
     * 만들 코드 전체. controller · dto · service(서비스 + 매퍼 인터페이스) · front(axios) 는 그 파일도 같이 만들지.
     * 다운로드만이면 up, 업로드만이면 down 은 null 이어도 된다.
     */
    public record Spec(Mode mode, Style style, List<Sheet> sheets, Download down, Upload up, boolean controller, boolean dto,
                       boolean service, boolean front, String basePath, Poi poi) {

        public Spec(Mode mode, Style style, List<Sheet> sheets, Download down, Upload up, boolean controller, boolean dto,
                    boolean service, boolean front, String basePath) {
            this(mode, style, sheets, down, up, controller, dto, service, front, basePath, Poi.V5);
        }

        public boolean download() {
            return mode != Mode.UPLOAD;
        }

        public boolean upload() {
            return mode != Mode.DOWNLOAD;
        }
    }
}
