package local.bootservers.excel;

import local.bootservers.excel.ExcelSpec.Col;
import local.bootservers.excel.ExcelSpec.ColType;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 붙여 넣은 DTO 자바 코드에서 클래스 이름 · 필드를 읽어 컬럼으로 만든다(IntelliJ 클래스 없음).
 * 헤더명은 필드 바로 위의 주석(/** 부품번호 *&#47; · // 부품번호) 이나 @Schema(description) · @ApiModelProperty(value) 에서, 없으면 필드 이름.
 * static 필드는 건너뛴다. 모르는 타입은 문자열로 두고 notes 에 남긴다.
 */
public final class ExcelDto {

    public record Parsed(String className, List<Col> cols, List<String> notes) {
    }

    private static final Pattern CLASS = Pattern.compile("\\b(?:class|record)\\s+([A-Z][A-Za-z0-9_]*)");
    private static final Pattern FIELD = Pattern.compile(
            "^\\s*(?:@\\w+(?:\\([^)]*\\))?\\s+)*(?:(?:private|protected|public)\\s+)?(?:final\\s+)?([A-Za-z_][\\w.]*(?:<[^;=]*>)?(?:\\[])?)\\s+([a-z_$][\\w$]*)\\s*(?:=[^;]*)?;");
    private static final Pattern RECORD = Pattern.compile("\\brecord\\s+[A-Z][A-Za-z0-9_]*\\s*\\(([^)]*)\\)");
    private static final Pattern SCHEMA = Pattern.compile("@(?:Schema|ApiModelProperty)\\s*\\((?:[^)]*?\\b(?:description|value)\\s*=\\s*)?\"([^\"]*)\"");
    private static final Pattern LINE_COMMENT = Pattern.compile("//\\s*(.+)$");
    private static final Pattern TRAILING_COMMENT = Pattern.compile(";\\s*//\\s*(.+)$");
    private static final Pattern BLOCK_ONE_LINE = Pattern.compile("/\\*\\*?\\s*(.*?)\\s*\\*/");

    private ExcelDto() {
    }

    public static Parsed parse(String text) {
        Matcher cm = CLASS.matcher(text);
        String className = cm.find() ? cm.group(1) : "";
        List<Col> cols = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        Matcher rm = RECORD.matcher(text);
        if (rm.find()) {
            for (String part : rm.group(1).split(",")) {
                Matcher f = FIELD.matcher(part.strip() + ";");
                if (f.find()) {
                    add(cols, notes, f.group(1), f.group(2), f.group(2));
                }
            }
            return new Parsed(className, cols, notes);
        }
        String pending = null;
        boolean inBlock = false;
        int depth = 0;
        StringBuilder block = new StringBuilder();
        for (String raw : text.replace("\r\n", "\n").split("\n")) {
            String line = raw.strip();
            if (inBlock) {
                int end = line.indexOf("*/");
                String part = (end >= 0 ? line.substring(0, end) : line).replaceFirst("^\\*+", "").strip();
                if (block.isEmpty() && !part.isEmpty() && !part.startsWith("@")) {
                    block.append(part);
                }
                if (end >= 0) {
                    inBlock = false;
                    pending = block.isEmpty() ? pending : block.toString();
                }
                continue;
            }
            if (line.startsWith("/*")) {
                Matcher one = BLOCK_ONE_LINE.matcher(line);
                if (one.find()) {
                    pending = one.group(1).isEmpty() ? pending : one.group(1);
                } else {
                    inBlock = true;
                    block.setLength(0);
                    String first = line.replaceFirst("^/\\*+", "").strip();
                    if (!first.isEmpty()) {
                        block.append(first);
                    }
                }
                continue;
            }
            if (line.startsWith("//")) {
                Matcher m = LINE_COMMENT.matcher(line);
                if (m.find()) {
                    pending = m.group(1).strip();
                }
                continue;
            }
            Matcher schema = SCHEMA.matcher(line);
            if (schema.find() && !schema.group(1).isBlank()) {
                pending = schema.group(1).strip();
            }
            int before = depth;
            for (char ch : line.toCharArray()) {
                depth += ch == '{' ? 1 : ch == '}' ? -1 : 0;
            }
            // 필드는 클래스 본문 바로 아래(깊이 1)에만 있다. 메서드 · 안쪽 클래스 안 줄은 건너뛴다
            if (before != 1 || line.startsWith("@") && !line.contains(";")) {
                continue;
            }
            Matcher f = FIELD.matcher(line);
            if (line.startsWith("static ") || line.contains(" static ") || !f.find()) {
                pending = null;
                continue;
            }
            Matcher trailing = TRAILING_COMMENT.matcher(line);
            add(cols, notes, f.group(1), f.group(2), trailing.find() ? trailing.group(1).strip() : pending != null ? pending : f.group(2));
            pending = null;
        }
        return new Parsed(className, cols, notes);
    }

    private static void add(List<Col> cols, List<String> notes, String type, String field, String header) {
        ColType ct = type(type);
        if (ct == null) {
            notes.add(field + " (" + type + ") 은 문자열로 두었습니다.");
            ct = ColType.STRING;
        } else if (!ct.javaType.equals(simple(type))) {
            notes.add(field + " (" + type + ") 은 " + ct.javaType + " 로 만듭니다.");
        }
        cols.add(new Col(field, header, ct, "", false, 0, false, false, false));
    }

    private static String simple(String type) {
        int dot = type.lastIndexOf('.');
        return dot >= 0 ? type.substring(dot + 1) : type;
    }

    private static ColType type(String javaType) {
        return switch (simple(javaType)) {
            case "String", "char", "Character" -> ColType.STRING;
            case "int", "Integer", "short", "Short", "byte", "Byte" -> ColType.INT;
            case "long", "Long", "BigInteger" -> ColType.LONG;
            case "BigDecimal" -> ColType.MONEY;
            case "double", "Double", "float", "Float" -> ColType.DECIMAL;
            case "LocalDate" -> ColType.DATE;
            case "LocalDateTime", "Date", "Timestamp", "ZonedDateTime", "OffsetDateTime" -> ColType.DATETIME;
            case "boolean", "Boolean" -> ColType.YN;
            default -> null;
        };
    }
}
