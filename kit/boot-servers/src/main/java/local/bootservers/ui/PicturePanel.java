package local.bootservers.ui;

import com.intellij.openapi.diagnostic.Logger;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.Nullable;

import javax.imageio.ImageIO;
import javax.swing.JComponent;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;

/** jar 안 그림(두 배 크기로 찍은 것)을 영역에 맞춰 줄여 그린다. 원래 크기보다 키우지 않는다. */
public final class PicturePanel extends JComponent {
    private static final Logger LOG = Logger.getInstance(PicturePanel.class);
    private static final double SHOT_SCALE = 2;
    private @Nullable BufferedImage image;
    /** 가로세로 반으로 줄인 그림. 반보다 작게 그릴 때 써서 얇은 테두리가 사라지지 않게 한다. */
    private @Nullable BufferedImage half;

    public PicturePanel(String resource) {
        try (InputStream in = PicturePanel.class.getResourceAsStream(resource)) {
            image = in == null ? null : ImageIO.read(in);
        } catch (IOException e) {
            LOG.warn(e);
        }
        half = image == null ? null : halved(image);
    }

    private static BufferedImage halved(BufferedImage source) {
        int width = Math.max(1, source.getWidth() / 2);
        int height = Math.max(1, source.getHeight() / 2);
        BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(source, 0, 0, width, height, null);
        g.dispose();
        return out;
    }

    @Override
    protected void paintComponent(Graphics g) {
        int gap = JBUI.scale(BenchUi.PADDING);
        int width = getWidth() - gap * 2;
        int height = getHeight() - gap * 2;
        if (image == null || width <= 0 || height <= 0) {
            return;
        }
        double natural = JBUI.scale(1f) / SHOT_SCALE;
        double scale = Math.min(natural, Math.min((double) width / image.getWidth(), (double) height / image.getHeight()));
        int w = (int) Math.round(image.getWidth() * scale);
        int h = (int) Math.round(image.getHeight() * scale);
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g2.drawImage(w * g2.getTransform().getScaleX() * 2 <= image.getWidth() ? half : image, gap + (width - w) / 2, gap, w, h, null);
        } finally {
            g2.dispose();
        }
    }
}
