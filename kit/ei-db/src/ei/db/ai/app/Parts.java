package ei.db.ai.app;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * 나눠 받은 모델 조각(이름.gguf.001, .002 …)을 이름.gguf 하나로 합친다. 자료 폴더 한 파일이 500 MB 를 넘지 못해 나눠 올린다.
 * 이름.gguf.sha256 이 있으면 합친 파일의 SHA-256 이 같아야 하고, 다르면 합친 파일을 지우고 조각은 둔다.
 * 다 맞으면 조각을 지운다. 이미 합친 파일이 있으면 건너뛴다.
 */
public final class Parts {
  private Parts() {}

  private static final String FIRST = ".001";
  private static final String SHA = ".sha256";
  private static final String TEMP = ".joining";
  private static final int BUFFER = 1 << 20;

  /** moa-ai.bat 이 프로그램을 띄우기 전에 부른다. 인자: models 폴더. 실패하면 종료 번호 1. */
  public static void main(String[] args) {
    try {
      join(Path.of(args[0]), System.out::println);
    }
    catch (IOException e) {
      System.out.println("모델 조각을 합치지 못했습니다: " + e.getMessage());
      System.exit(1);
    }
  }

  /** dir 안의 조각 묶음을 모두 합친다. */
  public static void join(Path dir, Consumer<String> progress) throws IOException {
    if (!Files.isDirectory(dir)) return;
    List<Path> firsts = new ArrayList<>();
    try (Stream<Path> files = Files.list(dir)) {
      for (Path p : (Iterable<Path>)files::iterator) {
        if (p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(FIRST)) firsts.add(p);
      }
    }
    firsts.sort(null);
    for (Path first : firsts) {
      String name = first.getFileName().toString();
      Path target = dir.resolve(name.substring(0, name.length() - FIRST.length()));
      if (Files.exists(target)) continue;
      joinOne(target, progress);
    }
  }

  private static void joinOne(Path target, Consumer<String> progress) throws IOException {
    List<Path> parts = new ArrayList<>();
    for (int k = 1; ; k++) {
      Path p = target.resolveSibling(target.getFileName() + String.format(".%03d", k));
      if (!Files.isRegularFile(p)) break;
      parts.add(p);
    }
    Path shaFile = target.resolveSibling(target.getFileName() + SHA);
    String expected = Files.isRegularFile(shaFile) ? Files.readString(shaFile, StandardCharsets.US_ASCII).trim().split("\\s+")[0] : null;
    Path temp = target.resolveSibling(target.getFileName() + TEMP);
    MessageDigest digest;
    try {
      digest = MessageDigest.getInstance("SHA-256");
    }
    catch (NoSuchAlgorithmException e) {
      throw new IOException(e);
    }
    byte[] buf = new byte[BUFFER];
    try (OutputStream out = Files.newOutputStream(temp)) {
      for (int k = 0; k < parts.size(); k++) {
        progress.accept(target.getFileName() + " 조각 " + (k + 1) + "/" + parts.size() + " 합치는 중…");
        try (InputStream in = new DigestInputStream(Files.newInputStream(parts.get(k)), digest)) {
          for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
        }
      }
    }
    catch (IOException e) {
      Files.deleteIfExists(temp);
      throw new IOException(target.getFileName() + ": " + e.getMessage(), e);
    }
    String actual = HexFormat.of().formatHex(digest.digest());
    if (expected != null && !expected.equalsIgnoreCase(actual)) {
      Files.deleteIfExists(temp);
      throw new IOException(target.getFileName() + " 조각이 덜 받아졌거나 깨졌습니다(SHA-256 다름). 조각 zip 을 다시 받아 푸세요.");
    }
    Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
    for (Path p : parts) Files.deleteIfExists(p);
    progress.accept(target.getFileName() + " 합침(" + (expected != null ? "SHA-256 확인" : "확인 파일 없음") + ").");
  }
}
