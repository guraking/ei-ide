package ei.db.ai;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Base64;

/** 질문에 붙이는 그림(스크린샷)을 엔진에 보낼 글(data:image/png;base64,…)로 바꾼다. 큰 그림은 긴 변을 줄여 글 칸을 아낀다. */
public final class AiImages {
  private AiImages() {}

  /** 긴 변 최대 픽셀. 화면 글자가 읽히는 정도로 두고 더 크면 줄인다. */
  public static final int MAX_SIDE = 1600;

  public static String fromFile(Path file) throws IOException {
    BufferedImage img = ImageIO.read(file.toFile());
    if (img == null) throw new IOException("그림 파일이 아닙니다: " + file.getFileName());
    return dataUrl(img);
  }

  /** 클립보드에 그림이 있으면 그 글, 없으면 null. */
  public static String fromClipboard() throws IOException {
    Clipboard cb = Toolkit.getDefaultToolkit().getSystemClipboard();
    // 엑셀 · 워드에서 복사하면 글과 그림이 같이 있다. 그때는 글로 붙인다.
    if (!cb.isDataFlavorAvailable(DataFlavor.imageFlavor) || cb.isDataFlavorAvailable(DataFlavor.stringFlavor)) return null;
    try {
      return cb.getData(DataFlavor.imageFlavor) instanceof Image img ? dataUrl(img) : null;
    }
    catch (UnsupportedFlavorException | IllegalStateException e) {
      return null;
    }
  }

  public static String dataUrl(Image source) throws IOException {
    int w = source.getWidth(null);
    int h = source.getHeight(null);
    if (w <= 0 || h <= 0) throw new IOException("그림 크기를 읽지 못했습니다.");
    double scale = Math.min(1.0, (double)MAX_SIDE / Math.max(w, h));
    int tw = Math.max(1, (int)Math.round(w * scale));
    int th = Math.max(1, (int)Math.round(h * scale));
    BufferedImage out = new BufferedImage(tw, th, BufferedImage.TYPE_INT_RGB);
    Graphics2D g = out.createGraphics();
    try {
      g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
      g.drawImage(source, 0, 0, tw, th, java.awt.Color.WHITE, null);
    }
    finally {
      g.dispose();
    }
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    ImageIO.write(out, "png", bytes);
    return "data:image/png;base64," + Base64.getEncoder().encodeToString(bytes.toByteArray());
  }
}
