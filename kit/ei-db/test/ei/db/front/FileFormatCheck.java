package ei.db.front;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** FileFormat 점검. */
public final class FileFormatCheck {
  public static void main(String[] args) {
    eq(FileFormat.lines("a\r\nb\r\n"), List.of("CRLF"));
    eq(FileFormat.lines("a\nb"), List.of("LF"));
    eq(FileFormat.lines("a\r\nb\nc"), List.of("CRLF", "LF"));
    eq(FileFormat.lines("a\rb\r"), List.of("CR"));
    eq(FileFormat.lines("a"), List.of());
    eq(FileFormat.unsupported("가 → 😀 ✅ 똠", Charset.forName("x-windows-949")), List.of("😀", "✅"));
    eq(FileFormat.unsupported("가 😀", StandardCharsets.UTF_8), List.of());
    eq(FileFormat.unsupported("abcdefg가나다라마바", StandardCharsets.ISO_8859_1).size(), 5);
    Charset ms949 = Charset.forName("x-windows-949");
    eq(FileFormat.misread("// 가나".getBytes(ms949), StandardCharsets.UTF_8), true);
    eq(FileFormat.misread("// 가나".getBytes(ms949), ms949), false);
    eq(FileFormat.misread("\uFEFF// 가나".getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8), false);
    System.out.println("FileFormatCheck 통과");
  }

  private static void eq(Object now, Object want) {
    if (!now.equals(want)) throw new AssertionError(now + " ≠ " + want);
  }
}
