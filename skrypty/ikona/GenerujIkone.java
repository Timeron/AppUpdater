import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Arc2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Generuje ikonę AppUpdatera: niebieski zaokrąglony kwadrat, biała strzałka "odśwież" i strzałka w dół.
 * <p>
 * Uruchomienie (z głównego katalogu projektu, wystarczy JDK 11+):
 * <pre>
 *     java skrypty\ikona\GenerujIkone.java
 * </pre>
 * Tworzy:
 * <ul>
 *     <li>{@code packaging/AppUpdater.ico} - ikona pliku .exe (używana przez deploy.bat),</li>
 *     <li>{@code src/main/resources/com/timeron/appupdater/icons/icon-N.png} - ikony okna JavaFX.</li>
 * </ul>
 */
public class GenerujIkone {

    private static final int[] ICO_SIZES = {16, 20, 24, 32, 40, 48, 64, 256};
    private static final int[] PNG_SIZES = {16, 32, 48, 64, 256};

    public static void main(String[] args) throws IOException {
        Path ico = Path.of("packaging", "AppUpdater.ico");
        Path pngDir = Path.of("src", "main", "resources", "com", "timeron", "appupdater", "icons");
        Files.createDirectories(ico.getParent());
        Files.createDirectories(pngDir);

        List<BufferedImage> images = new ArrayList<>();
        for (int size : ICO_SIZES) {
            images.add(draw(size));
        }
        Files.write(ico, toIco(images));
        System.out.println("Zapisano " + ico.toAbsolutePath());

        for (int size : PNG_SIZES) {
            Path png = pngDir.resolve("icon-" + size + ".png");
            ImageIO.write(draw(size), "png", png.toFile());
            System.out.println("Zapisano " + png.toAbsolutePath());
        }
    }

    static BufferedImage draw(int s) {
        BufferedImage img = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);

        // tło: zaokrąglony kwadrat z gradientem
        double inset = Math.max(0.5, s * 0.03);
        double arc = s * 0.42;
        RoundRectangle2D bg = new RoundRectangle2D.Double(inset, inset, s - 2 * inset, s - 2 * inset, arc, arc);
        g.setPaint(new GradientPaint(0, 0, new Color(0x3A, 0x8D, 0xFF), 0, s, new Color(0x16, 0x45, 0xA8)));
        g.fill(bg);

        g.setColor(Color.WHITE);
        double cx = s / 2.0;
        double cy = s / 2.0;

        if (s <= 24) {
            // małe rozmiary: sama gruba strzałka w dół
            g.setStroke(new BasicStroke((float) (s * 0.17), BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER));
            g.draw(new Line2D.Double(cx, s * 0.18, cx, s * 0.52));
            g.fill(triangle(cx, s * 0.82, cx, s * 0.48, s * 0.30));
        } else {
            // strzałka "odśwież": łuk zgodnie z ruchem wskazówek zegara, przerwa u góry
            double r = s * 0.30;
            double start = 60;
            double extent = -290;
            g.setStroke(new BasicStroke((float) (s * 0.085), BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
            g.draw(new Arc2D.Double(cx - r, cy - r, 2 * r, 2 * r, start, extent, Arc2D.OPEN));

            double end = Math.toRadians(start + extent);
            double px = cx + r * Math.cos(end);
            double py = cy - r * Math.sin(end);
            // kierunek ruchu przy malejącym kącie (zgodnie z ruchem wskazówek zegara)
            double dx = Math.sin(end);
            double dy = Math.cos(end);
            double len = s * 0.20;
            g.fill(triangle(px + dx * len * 0.65, py + dy * len * 0.65,
                    px - dx * len * 0.35, py - dy * len * 0.35, s * 0.13));

            // strzałka w dół w środku
            g.setStroke(new BasicStroke((float) (s * 0.075), BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER));
            g.draw(new Line2D.Double(cx, cy - r * 0.55, cx, cy + r * 0.20));
            g.fill(triangle(cx, cy + r * 0.62, cx, cy + r * 0.12, r * 0.38));
        }
        g.dispose();
        return img;
    }

    /** Trójkąt o wierzchołku (tipX, tipY) i podstawie o środku (baseX, baseY) i połowie szerokości halfWidth. */
    private static Path2D triangle(double tipX, double tipY, double baseX, double baseY, double halfWidth) {
        double dx = tipX - baseX;
        double dy = tipY - baseY;
        double len = Math.hypot(dx, dy);
        double nx = -dy / len * halfWidth;
        double ny = dx / len * halfWidth;
        Path2D p = new Path2D.Double();
        p.moveTo(tipX, tipY);
        p.lineTo(baseX + nx, baseY + ny);
        p.lineTo(baseX - nx, baseY - ny);
        p.closePath();
        return p;
    }

    /** Plik .ico: rozmiary do 48 px jako 32-bitowe DIB, większe jako PNG. */
    static byte[] toIco(List<BufferedImage> images) throws IOException {
        List<byte[]> data = new ArrayList<>();
        for (BufferedImage img : images) {
            data.add(img.getWidth() >= 64 ? png(img) : dib(img));
        }
        int headerSize = 6 + 16 * images.size();
        int total = headerSize + data.stream().mapToInt(d -> d.length).sum();
        ByteBuffer buf = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN);
        buf.putShort((short) 0).putShort((short) 1).putShort((short) images.size());
        int offset = headerSize;
        for (int i = 0; i < images.size(); i++) {
            int size = images.get(i).getWidth();
            buf.put((byte) (size >= 256 ? 0 : size));
            buf.put((byte) (size >= 256 ? 0 : size));
            buf.put((byte) 0);              // liczba kolorów
            buf.put((byte) 0);              // zarezerwowane
            buf.putShort((short) 1);        // płaszczyzny
            buf.putShort((short) 32);       // bity na piksel
            buf.putInt(data.get(i).length);
            buf.putInt(offset);
            offset += data.get(i).length;
        }
        for (byte[] d : data) {
            buf.put(d);
        }
        return buf.array();
    }

    private static byte[] png(BufferedImage img) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    private static byte[] dib(BufferedImage img) {
        int s = img.getWidth();
        int maskRow = ((s + 31) / 32) * 4;
        int pixels = s * s * 4;
        ByteBuffer buf = ByteBuffer.allocate(40 + pixels + maskRow * s).order(ByteOrder.LITTLE_ENDIAN);
        buf.putInt(40).putInt(s).putInt(s * 2);           // BITMAPINFOHEADER, wysokość x2 (obraz + maska)
        buf.putShort((short) 1).putShort((short) 32);
        buf.putInt(0).putInt(pixels + maskRow * s);
        buf.putInt(0).putInt(0).putInt(0).putInt(0);
        for (int y = s - 1; y >= 0; y--) {                  // od dołu do góry
            for (int x = 0; x < s; x++) {
                int argb = img.getRGB(x, y);
                buf.put((byte) argb).put((byte) (argb >> 8)).put((byte) (argb >> 16)).put((byte) (argb >>> 24));
            }
        }
        // maska AND: same zera (przezroczystość z kanału alfa)
        return buf.array();
    }
}
