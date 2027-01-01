package dev.zenux.mod.fabric;

import com.mojang.blaze3d.platform.NativeImage;
import dev.zenux.mod.fabric.WinnerHudArt.State;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/**
 * Puts {@link WinnerHudArt} on screen. Textures are made at the window's real pixel size (up to a
 * cap that keeps the per-frame ring cheap), so edges stay smooth at every GUI scale.
 */
final class WinnerHudView {
    private static final float MAX_ART_SCALE = 1.5f;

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

    private final Layer panel = new Layer("panel"), footer = new Layer("footer");
    private final Layer ring = new Layer("ring"), star = new Layer("star"), dot = new Layer("dot");

    /** Draggable area in GUI coordinates. */
    private double gx, gy, gw, gh;

    boolean overHud(double x, double y) {
        return x >= gx && x < gx + gw && y >= gy && y < gy + gh;
    }

    void render(GuiGraphics g, WinnerHudStyle style, State state, String winner, String tiktok,
                float progress, int seconds, List<String> messages, float alpha, float intro) {
        double guiScale = Minecraft.getInstance().getWindow().getGuiScale();
        float screenW = (float) (g.guiWidth() * guiScale), screenH = (float) (g.guiHeight() * guiScale);
        float wanted = Math.max(0.15f, style.scale
                * Math.min(screenW * 0.46f / WinnerHudArt.SIZE_W, screenH * 0.46f / WinnerHudArt.SIZE_H));

        float left = screenW * style.posX - WinnerHudArt.CENTER_X * wanted;
        float top = screenH * style.posY - WinnerHudArt.CENTER_Y * wanted;
        WinnerHudArt.Box grab = WinnerHudArt.GRAB;
        gx = (left + grab.x() * wanted) / guiScale;
        gy = (top + grab.y() * wanted) / guiScale;
        gw = grab.w() * wanted / guiScale;
        gh = grab.h() * wanted / guiScale;

        // Above the cap the art is stretched; positions below are all in art pixels.
        final float s = Math.min(wanted, MAX_ART_SCALE);
        float stretch = wanted / s;
        float ox = left / stretch;
        float oy = top / stretch + (1f - intro) * (1f - intro) * 28f * s;
        float a = alpha * intro;

        String base = s + "|" + style.version + "|" + state;
        panel.update(base + "|" + tiktok + "|" + winner,
                () -> WinnerHudArt.panel(s, style, tiktok, winner, state));
        footer.update(base + "|" + tiktok + "|" + messages,
                () -> WinnerHudArt.footer(s, style, state, tiktok, messages));
        String label = seconds + "s";
        float shown = Math.round(progress * 1440) / 1440f;
        ring.update(base + "|" + label + "|" + shown,
                () -> WinnerHudArt.ring(s, style, state == State.VERIFIED ? 1f : shown, label, state));
        star.update(Float.toString(s), () -> WinnerHudArt.sprite(s, true));
        dot.update(Float.toString(s), () -> WinnerHudArt.sprite(s, false));

        g.pose().pushMatrix();
        g.pose().scale((float) (stretch / guiScale), (float) (stretch / guiScale));

        int tint = WinnerHudArt.mix(WinnerHudArt.neon(style, state), 0xFFFFFF, 0.38f);
        particles(g, ox, oy, s, a, tint);
        place(g, panel, WinnerHudArt.PANEL, ox, oy, s, a);
        place(g, footer, WinnerHudArt.FOOTER, ox, oy, s, a);
        place(g, ring, WinnerHudArt.RING, ox, oy, s, a);

        // The head is a vanilla draw call with no alpha, so it appears once the panel is mostly in.
        if (a > 0.5f) {
            int face = Math.round(WinnerHudArt.FACE_SIZE * s);
            new McGfx(g).face(winner, Math.round(ox + WinnerHudArt.FACE_X * s - face / 2f),
                    Math.round(oy + WinnerHudArt.FACE_Y * s - face / 2f), face);
        }

        double t = System.currentTimeMillis() / 1000.0;
        sparkle(g, star, ox + 394 * s, oy + 429 * s, 1f + 0.12f * (float) Math.sin(t * 2.6), tint, a);
        sparkle(g, star, ox + 1301 * s, oy + 406 * s, 1f + 0.12f * (float) Math.sin(t * 2.6 + 2.0), tint, a);
        g.pose().popMatrix();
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

    private void particles(GuiGraphics g, float ox, float oy, float s, float alpha, int tint) {
        double t = System.currentTimeMillis() / 1000.0;
        for (int i = 0; i < 16; i++) {
            double seed = i * 0.6180339887 % 1.0;
            double life = (t * (0.08 + 0.05 * seed) + seed * 7.0) % 1.0;
            float x = (float) (400 + ((i * 0.381966) % 1.0) * 880 + Math.sin(t + i) * 10);
            float y = (float) (560 - life * 290);
            float fade = (float) Math.sin(life * Math.PI);
            sparkle(g, dot, ox + x * s, oy + y * s, 0.35f + 0.4f * (float) seed, tint, alpha * fade * 0.8f);
        }
    }
}
