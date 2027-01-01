package dev.zenux.mod.fabric;

import com.mojang.blaze3d.platform.NativeImage;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/**
 * Puts {@link WinnerHudArt} on screen. Textures are made at the window's real pixel size and drawn
 * one texel per pixel, so edges stay smooth at every GUI scale.
 */
final class WinnerHudView {
    private static final class Layer {
        private final Identifier id;
        private DynamicTexture texture;
        private String key = "";
        private int w, h;

        Layer(String name) {
            id = Identifier.fromNamespaceAndPath("zenuxmod", "winner_hud/" + name);
        }

        void update(String newKey, Supplier<BufferedImage> art) {
            if (texture != null && key.equals(newKey)) return;
            BufferedImage img = art.get();
            if (texture == null || w != img.getWidth() || h != img.getHeight()) {
                if (texture != null) Minecraft.getInstance().getTextureManager().release(id);
                w = img.getWidth();
                h = img.getHeight();
                texture = new DynamicTexture(() -> id.toString(), new NativeImage(w, h, true));
                Minecraft.getInstance().getTextureManager().register(id, texture);
            }
            NativeImage target = texture.getPixels();
            int[] px = img.getRGB(0, 0, w, h, null, 0, w);
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) target.setPixel(x, y, px[y * w + x]);
            }
            texture.upload();
            key = newKey;
        }

        void draw(GuiGraphics g, int x, int y, int rgb, float alpha) {
            int a = Math.round(255 * Math.max(0f, Math.min(1f, alpha)));
            if (texture == null || a <= 0) return;
            g.blit(RenderPipelines.GUI_TEXTURED, id, x, y, 0f, 0f, w, h, w, h, (a << 24) | rgb);
        }
    }

    private final Layer purplePanel = new Layer("panel"), greenPanel = new Layer("panel_verified");
    private final Layer footer = new Layer("footer"), greenFooter = new Layer("footer_verified");
    private final Layer ring = new Layer("ring"), star = new Layer("star"), dot = new Layer("dot");

    /** Reroll button in GUI coordinates; zero size while it is not on screen. */
    private double bx, by, bw, bh;

    void hide() {
        bw = bh = 0;
    }

    boolean overButton(double x, double y) {
        return bw > 0 && x >= bx && x < bx + bw && y >= by && y < by + bh;
    }

    void render(GuiGraphics g, String winner, String tiktok, float progress, int seconds,
                boolean verified, List<String> messages, float alpha, float intro, float green) {
        Minecraft mc = Minecraft.getInstance();
        double guiScale = mc.getWindow().getGuiScale();
        float screenW = (float) (g.guiWidth() * guiScale), screenH = (float) (g.guiHeight() * guiScale);
        float s = Math.min(screenW * 0.46f / WinnerHudArt.SIZE_W, screenH * 0.46f / WinnerHudArt.SIZE_H);
        s = Math.max(0.25f, s);

        float ox = screenW / 2f - WinnerHudArt.CENTER_X * s;
        float rise = (1f - intro) * (1f - intro) * 28f * s;
        float oy = screenH * 0.5f - WinnerHudArt.CENTER_Y * s + rise;
        float a = alpha * intro;

        String size = Float.toString(s);
        purplePanel.update(size + "|" + tiktok + "|" + winner,
                () -> WinnerHudArt.panel(Float.parseFloat(size), tiktok, winner, false));
        footer.update(size + "|" + hovered(g, mc),
                () -> WinnerHudArt.footer(Float.parseFloat(size), hovered(g, mc)));
        String label = seconds + "s";
        float shown = Math.round(progress * 1440) / 1440f;
        final float scale = s;
        ring.update(size + "|" + label + "|" + shown + "|" + verified,
                () -> WinnerHudArt.ring(scale, verified ? 1f : shown, label, verified));
        star.update(size, () -> WinnerHudArt.sprite(scale, true));
        dot.update(size, () -> WinnerHudArt.sprite(scale, false));

        g.pose().pushMatrix();
        g.pose().scale((float) (1.0 / guiScale), (float) (1.0 / guiScale));

        particles(g, ox, oy, s, a, verified);

        place(g, purplePanel, WinnerHudArt.PANEL, ox, oy, s, a * (1f - green));
        place(g, footer, WinnerHudArt.FOOTER, ox, oy, s, a * (1f - green));
        if (verified) {
            greenPanel.update(size + "|" + tiktok + "|" + winner,
                    () -> WinnerHudArt.panel(scale, tiktok, winner, true));
            greenFooter.update(size + "|" + messages, () -> WinnerHudArt.verifiedFooter(scale, messages));
            place(g, greenPanel, WinnerHudArt.PANEL, ox, oy, s, a * green);
            place(g, greenFooter, WinnerHudArt.FOOTER, ox, oy, s, a * green);
        }
        place(g, ring, WinnerHudArt.RING, ox, oy, s, a);

        // The head is a vanilla draw call with no alpha, so it appears once the panel is mostly in.
        if (a > 0.5f) {
            int face = Math.round(WinnerHudArt.FACE_SIZE * s);
            new McGfx(g).face(winner, Math.round(ox + WinnerHudArt.FACE_X * s - face / 2f),
                    Math.round(oy + WinnerHudArt.FACE_Y * s - face / 2f), face);
        }

        double t = System.currentTimeMillis() / 1000.0;
        int tint = verified ? 0x8CFFD0 : 0xC39BFF;
        sparkle(g, star, ox + 394 * s, oy + 429 * s, 1f + 0.12f * (float) Math.sin(t * 2.6), tint, a);
        sparkle(g, star, ox + 1301 * s, oy + 406 * s, 1f + 0.12f * (float) Math.sin(t * 2.6 + 2.0), tint, a);

        g.pose().popMatrix();

        if (verified) {
            hide();
        } else {
            bx = (ox + WinnerHudArt.BUTTON_X * s) / guiScale;
            by = (oy + WinnerHudArt.BUTTON_Y * s) / guiScale;
            bw = WinnerHudArt.BUTTON_W * s / guiScale;
            bh = WinnerHudArt.BUTTON_H * s / guiScale;
        }
    }

    private boolean hovered(GuiGraphics g, Minecraft mc) {
        if (!(mc.screen instanceof ChatScreen)) return false;
        double x = mc.mouseHandler.xpos() * g.guiWidth() / Math.max(1, mc.getWindow().getScreenWidth());
        double y = mc.mouseHandler.ypos() * g.guiHeight() / Math.max(1, mc.getWindow().getScreenHeight());
        return overButton(x, y);
    }

    private static void place(GuiGraphics g, Layer layer, WinnerHudArt.Box box, float ox, float oy,
                              float s, float alpha) {
        layer.draw(g, Math.round(ox + box.x() * s), Math.round(oy + box.y() * s), 0xFFFFFF, alpha);
    }

    private static void sparkle(GuiGraphics g, Layer sprite, float x, float y, float size, int rgb, float alpha) {
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(size, size);
        sprite.draw(g, -sprite.w / 2, -sprite.h / 2, rgb, alpha);
        g.pose().popMatrix();
    }

    private void particles(GuiGraphics g, float ox, float oy, float s, float alpha, boolean verified) {
        double t = System.currentTimeMillis() / 1000.0;
        for (int i = 0; i < 16; i++) {
            double seed = i * 0.6180339887 % 1.0;
            double life = (t * (0.08 + 0.05 * seed) + seed * 7.0) % 1.0;
            float x = (float) (400 + ((i * 0.381966) % 1.0) * 880 + Math.sin(t + i) * 10);
            float y = (float) (560 - life * 290);
            float fade = (float) Math.sin(life * Math.PI);
            sparkle(g, dot, ox + x * s, oy + y * s, 0.35f + 0.4f * (float) seed,
                    verified ? 0x66F5B8 : 0xA66BFF, alpha * fade * 0.8f);
        }
    }
}
