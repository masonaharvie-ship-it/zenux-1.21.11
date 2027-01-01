package dev.zenux.mod.fabric;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.List;
import java.util.function.Consumer;

/**
 * Anti-aliased artwork for the winner HUD. Pure Java2D (no Minecraft classes).
 * All coordinates are pixels of the 1672x941 design reference; {@code s} converts them to screen pixels.
 */
final class WinnerHudArt {
    /** A rectangle of the design that becomes one texture. */
    record Box(int x, int y, int w, int h) {}

    static final Box PANEL = new Box(332, 250, 1010, 350);
    static final Box FOOTER = new Box(380, 548, 912, 210);
    static final Box RING = new Box(448, 260, 320, 320);
    static final Box SPRITE = new Box(0, 0, 64, 64);

    /** Centre of the whole composition, and its visible size. */
    static final int CENTER_X = 836, CENTER_Y = 507, SIZE_W = 950, SIZE_H = 418;
    static final int FACE_X = 608, FACE_Y = 408, FACE_SIZE = 124;
    static final int BUTTON_X = 676, BUTTON_Y = 630, BUTTON_W = 320, BUTTON_H = 86;

    private static final Font BOLD = load("Inter-Bold.otf", Font.BOLD);
    private static final Font MEDIUM = load("Inter-Medium.otf", Font.PLAIN);

    private WinnerHudArt() {}

    private static Font load(String file, int fallbackStyle) {
        try (InputStream in = WinnerHudArt.class.getResourceAsStream("/assets/zenuxmod/fonts/" + file)) {
            if (in != null) return Font.createFont(Font.TRUETYPE_FONT, in);
        } catch (Exception e) {
            e.printStackTrace();
        }
        return new Font(Font.SANS_SERIF, fallbackStyle, 1);
    }

    private static Color c(int rgb, int a) {
        return new Color((rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255, a);
    }

    private static BufferedImage image(Box b, float s) {
        return new BufferedImage(Math.max(1, Math.round(b.w * s)), Math.max(1, Math.round(b.h * s)),
                BufferedImage.TYPE_INT_ARGB);
    }

    private static Graphics2D graphics(BufferedImage img, Box b, float s) {
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.scale(s, s);
        g.translate(-b.x, -b.y);
        return g;
    }

    /** Soft glow: draws the mask, blurs it, and composites it in one colour. */
    private static void glow(Graphics2D g, Box box, float s, int rgb, float strength, float radius,
                             Consumer<Graphics2D> mask) {
        BufferedImage img = image(box, s);
        Graphics2D m = graphics(img, box, s);
        m.setColor(Color.WHITE);
        mask.accept(m);
        m.dispose();
        int w = img.getWidth(), h = img.getHeight();
        int[] px = img.getRGB(0, 0, w, h, null, 0, w);
        int[] a = new int[px.length], tmp = new int[px.length];
        for (int i = 0; i < px.length; i++) a[i] = px[i] >>> 24;
        int r = Math.max(1, Math.round(radius * s / 2f));
        for (int pass = 0; pass < 3; pass++) {
            blur(a, tmp, w, h, r, 1, w);
            blur(tmp, a, h, w, r, w, 1);
        }
        for (int i = 0; i < px.length; i++) px[i] = (Math.min(255, Math.round(a[i] * strength)) << 24) | rgb;
        img.setRGB(0, 0, w, h, px, 0, w);
        AffineTransform old = g.getTransform();
        g.setTransform(new AffineTransform());
        g.drawImage(img, 0, 0, null);
        g.setTransform(old);
    }

    private static void blur(int[] in, int[] out, int len, int lines, int r, int step, int lineStep) {
        for (int l = 0; l < lines; l++) {
            int base = l * lineStep, sum = 0;
            for (int i = 0; i <= r && i < len; i++) sum += in[base + i * step];
            for (int i = 0; i < len; i++) {
                out[base + i * step] = sum / (2 * r + 1);
                if (i + r + 1 < len) sum += in[base + (i + r + 1) * step];
                if (i - r >= 0) sum -= in[base + (i - r) * step];
            }
        }
    }

    private static BasicStroke stroke(float w) {
        return new BasicStroke(w, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
    }

    private static Shape text(Graphics2D g, Font font, float size, String value, float x, float baseline) {
        Font f = usable(font, value).deriveFont(size);
        return f.createGlyphVector(g.getFontRenderContext(), value).getOutline(x, baseline);
    }

    private static Font usable(Font font, String value) {
        return font.canDisplayUpTo(value) < 0 ? font : new Font(Font.SANS_SERIF, Font.BOLD, 1);
    }

    private static float width(Graphics2D g, Font font, float size, String value) {
        return (float) usable(font, value).deriveFont(size).getStringBounds(value, g.getFontRenderContext()).getWidth();
    }

    /** Draws a left-aligned line, shrinking and then trimming it so it never leaves the panel. */
    private static void fitted(Graphics2D g, Font font, float size, String value, float x, float baseline, float max) {
        while (size > 30 && width(g, font, size, value) > max) size -= 2;
        String shown = value;
        while (shown.length() > 1 && width(g, font, size, shown.equals(value) ? shown : shown + "\u2026") > max) {
            shown = shown.substring(0, shown.length() - 1);
        }
        g.fill(text(g, font, size, shown.equals(value) ? shown : shown + "\u2026", x, baseline));
    }

    private static void centered(Graphics2D g, Font font, float size, String value, float cx, float baseline) {
        g.fill(text(g, font, size, value, cx - width(g, font, size, value) / 2f, baseline));
    }

    static BufferedImage panel(float s, String tiktok, String minecraft, boolean verified) {
        int neon = verified ? 0x2DEB9A : 0x8B3DFF;
        int light = verified ? 0x8CFFD0 : 0xB983FF;
        BufferedImage img = image(PANEL, s);
        Graphics2D g = graphics(img, PANEL, s);

        // Thin tilted ellipse that sweeps around the panel.
        Shape orbit = AffineTransform.getRotateInstance(Math.toRadians(-4.2), 836, 466)
                .createTransformedShape(new Arc2D.Double(396, 396, 884, 138, 145, 245, Arc2D.OPEN));
        glow(g, PANEL, s, neon, 1.4f, 10, m -> { m.setStroke(stroke(4)); m.draw(orbit); });
        g.setPaint(new GradientPaint(396, 520, c(light, 190), 1280, 420, c(neon, 40)));
        g.setStroke(stroke(2.4f));
        g.draw(orbit);

        Shape pill = new RoundRectangle2D.Float(418, 323, 856, 210, 210, 210);
        glow(g, PANEL, s, neon, 0.85f, 42, m -> { m.setStroke(stroke(12)); m.draw(pill); });
        g.setPaint(new GradientPaint(418, 323, c(verified ? 0x0F2F36 : 0x24145C, 214),
                1274, 533, c(verified ? 0x0B1C30 : 0x120D3E, 206)));
        g.fill(pill);
        glow(g, PANEL, s, neon, 1.2f, 12, m -> { m.setStroke(stroke(2.5f)); m.draw(pill); });
        g.setPaint(new GradientPaint(418, 323, c(light, 190), 1274, 533, c(neon, 100)));
        g.setStroke(stroke(2.5f));
        g.draw(pill);

        g.setPaint(c(light, 95));
        g.setStroke(stroke(2.5f));
        g.draw(new Line2D.Float(776, 365, 776, 491));

        tiktokLogo(g);
        grassBlock(g);

        g.setPaint(Color.WHITE);
        fitted(g, BOLD, 45, tiktok, 915, 406, 322);
        g.setPaint(c(0x9D98BF, 255));
        fitted(g, MEDIUM, 40, minecraft, 915, 481, 322);
        g.dispose();
        return img;
    }

    private static void tiktokLogo(Graphics2D g) {
        Path2D note = new Path2D.Float();
        // stem and flag, then the round head
        note.moveTo(854, 362);
        note.lineTo(854, 400);
        note.curveTo(854, 416, 830, 418, 830, 401);
        note.curveTo(830, 392, 837, 387, 846, 388);
        note.moveTo(854, 362);
        note.curveTo(856, 374, 864, 380, 874, 381);
        g.setStroke(new BasicStroke(9.5f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER));
        g.setPaint(c(0x25F4EE, 255));
        g.draw(AffineTransform.getTranslateInstance(-3.5, -2.5).createTransformedShape(note));
        g.setPaint(c(0xFE2C55, 255));
        g.draw(AffineTransform.getTranslateInstance(3.5, 2.5).createTransformedShape(note));
        g.setPaint(Color.WHITE);
        g.draw(note);
    }

    private static void grassBlock(Graphics2D g) {
        // Three faces of an isometric block, each an 8x8 grid of texels.
        face(g, 852, 437, 30, 16, -30, 16, 0);
        face(g, 822, 453, 30, 16, 0, 34, 1);
        face(g, 852, 469, 30, -16, 0, 34, 2);
    }

    private static void face(Graphics2D g, float ox, float oy, float ux, float uy, float vx, float vy, int side) {
        int[] grass = {0x6FBF3B, 0x5FAE32, 0x7ACB45, 0x529A2C};
        int[] dirt = {0x8A5A36, 0x74492B, 0x9A6A42, 0x5F3B24};
        float shade = side == 0 ? 1f : side == 1 ? 0.82f : 0.64f;
        for (int i = 0; i < 8; i++) {
            for (int j = 0; j < 8; j++) {
                int n = (i * 7 + j * 13 + i * j * 3 + side * 5) % 4;
                boolean green = side == 0 || j < 2 || (j == 2 && (i + side) % 3 == 0);
                int rgb = green ? grass[n] : dirt[n];
                g.setPaint(new Color(Math.round(((rgb >> 16) & 255) * shade),
                        Math.round(((rgb >> 8) & 255) * shade), Math.round((rgb & 255) * shade)));
                Path2D q = new Path2D.Float();
                float a = i / 8f, b = (i + 1.08f) / 8f, d = j / 8f, e = (j + 1.08f) / 8f;
                b = Math.min(1f, b);
                e = Math.min(1f, e);
                q.moveTo(ox + ux * a + vx * d, oy + uy * a + vy * d);
                q.lineTo(ox + ux * b + vx * d, oy + uy * b + vy * d);
                q.lineTo(ox + ux * b + vx * e, oy + uy * b + vy * e);
                q.lineTo(ox + ux * a + vx * e, oy + uy * a + vy * e);
                q.closePath();
                g.fill(q);
            }
        }
    }

    /** Instruction line, side lines and the reroll button. */
    static BufferedImage footer(float s, boolean hover) {
        BufferedImage img = image(FOOTER, s);
        Graphics2D g = graphics(img, FOOTER, s);

        String a = "Type anything in ", b = "TikTok", d = " chat to claim your prize!";
        float size = 30;
        float wa = width(g, MEDIUM, size, a), wb = width(g, MEDIUM, size, b), wd = width(g, MEDIUM, size, d);
        float x = CENTER_X - (wa + wb + wd) / 2f;
        g.setPaint(c(0xD6D0F2, 255));
        g.fill(text(g, MEDIUM, size, a, x, 593));
        g.fill(text(g, MEDIUM, size, d, x + wa + wb, 593));
        g.setPaint(c(0x9B4DFF, 255));
        g.fill(text(g, MEDIUM, size, b, x + wa, 593));

        Shape left = new Line2D.Float(440, 672, 636, 672);
        Shape right = new Line2D.Float(1036, 672, 1235, 672);
        Shape button = new RoundRectangle2D.Float(BUTTON_X, BUTTON_Y, BUTTON_W, BUTTON_H, BUTTON_H, BUTTON_H);
        glow(g, FOOTER, s, 0x8B3DFF, 1.5f, 14, m -> { m.setStroke(stroke(4)); m.draw(left); m.draw(right); });
        glow(g, FOOTER, s, 0x8B3DFF, hover ? 1.9f : 1.15f, 30, m -> { m.setStroke(stroke(10)); m.draw(button); });
        g.setPaint(c(0x8B45F5, 255));
        g.setStroke(stroke(3.5f));
        g.draw(left);
        g.draw(right);
        g.setPaint(new GradientPaint(0, BUTTON_Y, c(hover ? 0x3A1C8C : 0x24136A, 238),
                0, BUTTON_Y + BUTTON_H, c(hover ? 0x2A1470 : 0x170C4C, 238)));
        g.fill(button);
        g.setPaint(c(hover ? 0xB47CFF : 0x8440F5, 255));
        g.setStroke(stroke(3.5f));
        g.draw(button);

        // Refresh icon: two arcs with arrow heads.
        g.setPaint(Color.WHITE);
        g.setStroke(stroke(5f));
        g.draw(new Arc2D.Float(755, 655, 36, 36, 35, 120, Arc2D.OPEN));
        g.draw(new Arc2D.Float(755, 655, 36, 36, 215, 120, Arc2D.OPEN));
        arrowHead(g, 790, 655, 788, 666, 777, 665);
        arrowHead(g, 756, 691, 758, 680, 769, 681);

        fitted(g, BOLD, 33, "Reroll", 818, 685, 140);
        g.dispose();
        return img;
    }

    private static void arrowHead(Graphics2D g, float x1, float y1, float tipX, float tipY, float x2, float y2) {
        Path2D p = new Path2D.Float();
        p.moveTo(x1, y1);
        p.lineTo(tipX, tipY);
        p.lineTo(x2, y2);
        g.draw(p);
    }

    static BufferedImage verifiedFooter(float s, List<String> messages) {
        BufferedImage img = image(FOOTER, s);
        Graphics2D g = graphics(img, FOOTER, s);
        Shape title = text(g, BOLD, 40, "VERIFIED WINNER",
                CENTER_X - width(g, BOLD, 40, "VERIFIED WINNER") / 2f, 596);
        glow(g, FOOTER, s, 0x2DEB9A, 1.3f, 16, m -> m.fill(title));
        g.setPaint(c(0x7BFFC6, 255));
        g.fill(title);
        g.setPaint(c(0xD6D0F2, 255));
        int row = 0;
        for (String message : messages) {
            String line = message.length() > 44 ? message.substring(0, 43) + "\u2026" : message;
            centered(g, MEDIUM, 27, "\u201C" + line + "\u201D", CENTER_X, 642 + 36 * row++);
        }
        g.dispose();
        return img;
    }

    /** The countdown ring, redrawn every frame so it drains smoothly. */
    static BufferedImage ring(float s, float progress, String label, boolean verified) {
        BufferedImage img = image(RING, s);
        Graphics2D g = graphics(img, RING, s);
        float cx = 608, cy = 420, r = 117;
        int neon = verified ? 0x2DEB9A : 0x8B3DFF;
        int light = verified ? 0x9CFFD8 : 0xC792FF;

        g.setPaint(new GradientPaint(cx, cy - r, c(verified ? 0x103238 : 0x211257, 246),
                cx, cy + r, c(verified ? 0x0A1C2C : 0x100A38, 246)));
        g.fill(new Ellipse2D.Float(cx - r, cy - r, 2 * r, 2 * r));
        g.setPaint(c(neon, 70));
        g.setStroke(stroke(10));
        g.draw(new Ellipse2D.Float(cx - r, cy - r, 2 * r, 2 * r));

        if (progress > 0.001f) {
            Shape arc = new Arc2D.Float(cx - r, cy - r, 2 * r, 2 * r, 90, 360f * Math.min(1f, progress), Arc2D.OPEN);
            // stacked translucent strokes give the neon bloom without a per-frame blur
            for (int i = 9; i >= 1; i--) {
                g.setPaint(c(neon, 17));
                g.setStroke(stroke(10 + i * 4.4f));
                g.draw(arc);
            }
            g.setPaint(new GradientPaint(cx - r, cy - r, c(light, 255), cx + r, cy + r, c(neon, 255)));
            g.setStroke(stroke(11));
            g.draw(arc);
            g.setPaint(c(0xFFFFFF, 95));
            g.setStroke(stroke(2.5f));
            g.draw(arc);
        }

        g.setPaint(Color.WHITE);
        if (verified) {
            Path2D tick = new Path2D.Float();
            tick.moveTo(589, 504);
            tick.lineTo(602, 517);
            tick.lineTo(629, 490);
            g.setPaint(c(light, 255));
            g.setStroke(stroke(9));
            g.draw(tick);
        } else {
            centered(g, BOLD, 45, label, cx, 522);
        }
        g.dispose();
        return img;
    }

    /** White four-point sparkle or soft dot; tinted when drawn. */
    static BufferedImage sprite(float s, boolean star) {
        BufferedImage img = image(SPRITE, s);
        Graphics2D g = graphics(img, SPRITE, s);
        Path2D p = new Path2D.Float();
        p.moveTo(32, 10);
        p.quadTo(35, 29, 54, 32);
        p.quadTo(35, 35, 32, 54);
        p.quadTo(29, 35, 10, 32);
        p.quadTo(29, 29, 32, 10);
        Shape shape = star ? p : new Ellipse2D.Float(24, 24, 16, 16);
        glow(g, SPRITE, s, 0xFFFFFF, 1.0f, 10, m -> m.fill(shape));
        g.setComposite(AlphaComposite.SrcOver);
        g.setPaint(Color.WHITE);
        g.fill(shape);
        g.dispose();
        return img;
    }
}
