package ei.db.front;

import java.nio.charset.Charset;
import java.nio.charset.CharsetEncoder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** 고칠 파일의 줄바꿈 · 인코딩. IntelliJ 클래스를 쓰지 않는다. */
public final class FileFormat {
  private FileFormat() {}

  /** 알려 줄 글자 수. */
  private static final int SHOWN = 5;

  /** 디스크의 글(raw)이 쓰는 줄바꿈들. 둘 이상이면 섞인 파일이고, 한 줄짜리면 빈 목록. */
  public static List<String> lines(String raw) {
    boolean crlf = false;
    boolean lf = false;
    boolean cr = false;
    for (int i = 0; i < raw.length(); i++) {
      char c = raw.charAt(i);
      if (c == '\r' && i + 1 < raw.length() && raw.charAt(i + 1) == '\n') {
        crlf = true;
        i++;
      }
      else if (c == '\r') cr = true;
      else if (c == '\n') lf = true;
    }
    List<String> out = new ArrayList<>();
    if (crlf) out.add("CRLF");
    if (lf) out.add("LF");
    if (cr) out.add("CR");
    return out;
  }

  /** 이 인코딩으로 읽으면 글자가 깨지는 파일(인코딩을 잘못 잡은 것). 그대로 저장하면 안 고친 줄의 한글까지 못 쓰게 된다. */
  public static boolean misread(byte[] raw, Charset charset) { return charset.canEncode() && !Arrays.equals(new String(raw, charset).getBytes(charset), raw); }

  /** 이 인코딩으로 저장할 수 없는 글자들(앞의 몇 개). */
  public static List<String> unsupported(String text, Charset charset) {
    if (!charset.canEncode()) return List.of();
    CharsetEncoder encoder = charset.newEncoder();
    List<String> out = new ArrayList<>();
    if (encoder.canEncode(text)) return out;
    for (int c : text.codePoints().distinct().toArray()) {
      if (out.size() == SHOWN) break;
      if (!encoder.canEncode(Character.toString(c))) out.add(Character.toString(c));
    }
    return out;
  }
}
