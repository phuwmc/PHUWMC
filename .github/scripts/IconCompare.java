import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * CI helper: compares the icon in a server-list ping (ping.py output) with an image made
 * independently from the files: base (scaled to 64x64) with overlays drawn on top.
 *   java IconCompare.java ping.json base.png [overlay.png ...]
 * Prints "diff N" (mean difference per channel, 0-255) and "match" when it is below 1.5.
 */
public class IconCompare {
    public static void main(String[] args) throws Exception {
        String json = Files.readString(Path.of(args[0]));
        Matcher m = Pattern.compile("data:image/png;base64,([A-Za-z0-9+/=\\\\n]+)").matcher(json);
        if (!m.find()) {
            System.out.println("no favicon");
            return;
        }
        byte[] png = Base64.getMimeDecoder().decode(m.group(1).replace("\\n", ""));
        BufferedImage got = ImageIO.read(new ByteArrayInputStream(png));
        BufferedImage want = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = want.createGraphics();
        for (int i = 1; i < args.length; i++) {
            BufferedImage img = ImageIO.read(new File(args[i]));
            boolean exact = img.getWidth() == 64 && img.getHeight() == 64;
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, exact
                    ? RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR : RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(img, 0, 0, 64, 64, null);
        }
        g.dispose();
        if (got.getWidth() != 64 || got.getHeight() != 64) {
            System.out.println("size " + got.getWidth() + "x" + got.getHeight());
            return;
        }
        long total = 0;
        for (int y = 0; y < 64; y++) {
            for (int x = 0; x < 64; x++) {
                int a = got.getRGB(x, y), b = want.getRGB(x, y);
                for (int shift = 0; shift < 32; shift += 8) {
                    total += Math.abs(((a >>> shift) & 0xFF) - ((b >>> shift) & 0xFF));
                }
            }
        }
        double diff = total / (64.0 * 64 * 4);
        System.out.printf("diff %.3f%n", diff);
        if (diff < 1.5) {
            System.out.println("match");
        }
    }
}
