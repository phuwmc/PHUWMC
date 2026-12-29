package com.phuwmc.studio;

import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** A player's card as a picture for Discord: their skin, name, rank, level and the few numbers that matter. Nothing private is on it. */
final class PlayerCard {

    static final int WIDTH = 1000, HEIGHT = 480;
    private static final Color BACK = new Color(0x17181D), BOX = new Color(0x23252D), WHITE = new Color(0xF5F6F8), GREY = new Color(0xA3A9B8), GOLD = new Color(0xFFAA00);

    /** @param progress how far into the level, 0 to 1, or below 0 when no server has said how levels work
     *  @param pictures names of pictures in the resource pack, the rank first */
    record Data(String uuid, String name, String rank, int rankColor, List<String> pictures, long level, double progress, long wins, long games, String played, long place, String favourite) {

        /** What the picture shows, for who can't see it. */
        String inWords() {
            return name + (rank.isEmpty() ? "" : ", " + rank) + ", level " + level + (progress < 0 || progress >= 1 ? "" : " (" + (int) (progress * 100) + "% to level " + (level + 1) + ")")
                    + ", " + wins + " wins, " + games + " games, " + played + " played" + (place > 0 ? ", #" + place + " by wins" : "") + (favourite.isEmpty() ? "" : ", plays most: " + favourite);
        }
    }

    private PlayerCard() {
    }

    // ---- Drawing ------------------------------------------------------------------------------

    private static Font bold, medium;

    private static synchronized Font font(boolean heavy, float size) throws IOException {
        if (bold == null) {
            bold = load("Poppins-Bold");
            medium = load("Poppins-Medium");
        }
        return (heavy ? bold : medium).deriveFont(size);
    }

    private static Font load(String name) throws IOException {
        try (InputStream in = PlayerCard.class.getResourceAsStream("/fonts/" + name + ".ttf")) {
            if (in == null) {
                throw new IOException("the font is missing");
            }
            return Font.createFont(Font.TRUETYPE_FONT, in);
        } catch (java.awt.FontFormatException e) {
            throw new IOException(e);
        }
    }

    /** @param skin the player's skin as a figure, or null */
    static byte[] draw(Data d, BufferedImage skin) throws IOException {
        BufferedImage img = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
            Color rank = new Color(d.rankColor() == 0 ? 0xFFAA00 : d.rankColor());
            g.setColor(BACK);
            g.fillRect(0, 0, WIDTH, HEIGHT);
            // The figure stands in the colour of the rank.
            g.setPaint(new GradientPaint(0, 0, mix(rank, BACK, 0.75), 0, HEIGHT, mix(rank, BACK, 0.2)));
            g.fillRect(0, 0, 290, HEIGHT);
            figure(g, skin, rank);

            int x = 334, right = WIDTH - 44;
            Font name = fit(g, d.name(), 60, right - x);
            g.setFont(name);
            g.setColor(WHITE);
            g.drawString(d.name(), x, 92);
            int at = x, y = 116;
            for (String picture : d.pictures()) {
                BufferedImage p = picture(picture);
                if (p != null && at + p.getWidth() * 4 <= right) {
                    // (Pixel art: whole pixels, four times as large.)
                    g.drawImage(p, at, y + (36 - p.getHeight() * 4) / 2, p.getWidth() * 4, p.getHeight() * 4, null);
                    at += p.getWidth() * 4 + 12;
                }
            }
            if (at == x && !d.rank().isEmpty()) {
                g.setFont(font(true, 28));
                g.setColor(rank);
                g.drawString(d.rank(), x, y + 28);
            }

            y = 206;
            g.setFont(font(true, 32));
            g.setColor(WHITE);
            g.drawString("Level " + d.level(), x, y);
            if (d.progress() >= 0) {
                double part = Math.min(1, d.progress());
                g.setFont(font(false, 24));
                g.setColor(GREY);
                String say = part >= 1 ? "Highest level" : (int) (part * 100) + "% to level " + (d.level() + 1);
                g.drawString(say, right - g.getFontMetrics().stringWidth(say), y);
                box(g, x, y + 18, right - x, 18, 18, BOX);
                if (part > 0) {
                    box(g, x, y + 18, Math.max(18, (int) ((right - x) * part)), 18, 18, GOLD);
                }
            }

            String[][] numbers = {{number(d.wins()), d.wins() == 1 ? "win" : "wins"}, {number(d.games()), d.games() == 1 ? "game" : "games"}, {d.played(), "played"}};
            int gap = 16, w = (right - x - gap * 2) / 3;
            y = 272;
            for (int i = 0; i < numbers.length; i++) {
                int bx = x + i * (w + gap);
                box(g, bx, y, w, 112, 20, BOX);
                g.setFont(fit(g, numbers[i][0], 42, w - 36));
                g.setColor(WHITE);
                g.drawString(numbers[i][0], bx + 20, y + 54);
                g.setFont(font(false, 24));
                g.setColor(GREY);
                g.drawString(numbers[i][1], bx + 20, y + 90);
            }

            g.setFont(font(false, 25));
            String last = (d.place() > 0 ? "#" + number(d.place()) + " by wins" : "") + (d.place() > 0 && !d.favourite().isEmpty() ? "   ·   " : "") + (d.favourite().isEmpty() ? "" : "Plays most: " + d.favourite());
            g.setColor(GREY);
            g.drawString(last, x, 432);
        } finally {
            g.dispose();
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    private static void figure(Graphics2D g, BufferedImage skin, Color rank) {
        g.setColor(new Color(0, 0, 0, 70));
        g.fillOval(60, 424, 170, 28);
        if (skin == null) {
            // Nobody's skin: a plain figure, so the card is never empty.
            g.setColor(mix(rank, Color.BLACK, 0.45));
            g.fillRect(105, 60, 80, 80);
            g.fillRect(105, 144, 80, 120);
            g.fillRect(61, 144, 40, 120);
            g.fillRect(189, 144, 40, 120);
            g.fillRect(105, 268, 38, 168);
            g.fillRect(147, 268, 38, 168);
            return;
        }
        double k = Math.min(230.0 / skin.getWidth(), 400.0 / skin.getHeight());
        int w = (int) (skin.getWidth() * k), h = (int) (skin.getHeight() * k);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.drawImage(skin, 145 - w / 2, 440 - h, w, h, null);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
    }

    private static void box(Graphics2D g, int x, int y, int w, int h, int round, Color c) {
        g.setColor(c);
        g.setStroke(new BasicStroke(1));
        g.fill(new RoundRectangle2D.Double(x, y, w, h, round, round));
    }

    private static Font fit(Graphics2D g, String text, float size, int width) throws IOException {
        Font f = font(true, size);
        FontMetrics m = g.getFontMetrics(f);
        int have = m.stringWidth(text);
        return have <= width ? f : font(true, size * width / have);
    }

    private static Color mix(Color a, Color b, double of) {
        return new Color((int) (a.getRed() * of + b.getRed() * (1 - of)), (int) (a.getGreen() * of + b.getGreen() * (1 - of)), (int) (a.getBlue() * of + b.getBlue() * (1 - of)));
    }

    private static String number(long n) {
        return String.format(java.util.Locale.ENGLISH, "%,d", n);
    }

    private static BufferedImage picture(String name) {
        if (!name.matches("[a-z0-9_]{1,60}")) {
            return null;
        }
        try (InputStream in = PlayerCard.class.getResourceAsStream("/pictures/" + name + ".png")) {
            return in == null ? null : ImageIO.read(in);
        } catch (IOException e) {
            return null;
        }
    }

    static boolean hasPicture(String name) {
        return picture(name) != null;
    }

    // ---- Skins --------------------------------------------------------------------------------

    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    private static final long KEPT = 3600_000L;

    private record Kept(BufferedImage image, long time) {
    }

    private static final Map<String, Kept> SKINS = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Kept> e) {
            return size() > 60;
        }
    };

    /** The player's skin as a figure, from the same site as the pictures on the Studio's pages; null when it can't be had quickly. */
    static BufferedImage skin(String uuid, long now) {
        synchronized (SKINS) {
            Kept k = SKINS.get(uuid);
            if (k != null && now - k.time() < KEPT) {
                return k.image();
            }
        }
        BufferedImage got = null;
        try {
            HttpResponse<byte[]> r = HTTP.send(HttpRequest.newBuilder(URI.create("https://mc-heads.net/body/" + uuid + "/200")).timeout(Duration.ofSeconds(4)).build(), HttpResponse.BodyHandlers.ofByteArray());
            BufferedImage read = r.statusCode() == 200 && r.body().length < 2_000_000 ? ImageIO.read(new ByteArrayInputStream(r.body())) : null;
            got = read != null && read.getWidth() <= 1000 && read.getHeight() <= 2000 ? read : null;
        } catch (IOException e) {
            // Without the skin, then.
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (got != null) {
            synchronized (SKINS) {
                SKINS.put(uuid, new Kept(got, now));
            }
        }
        return got;
    }
}
