package dev.zenux.mod.fabric;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/** Everything the player can change about the winner HUD: colours, position and size. */
final class WinnerHudStyle {
    enum Slot {
        ACCENT("Glow & ring", 0x8B3DFF),
        PANEL("Panel background", 0x22135A),
        NAME("TikTok name", 0xFFFFFF),
        SUBNAME("Minecraft name", 0x9D98BF),
        TIMER("Countdown number", 0xFFFFFF),
        INSTRUCTION("Instruction text", 0xD6D0F2),
        HIGHLIGHT("\"TikTok\" word", 0x9B4DFF),
        CHAT("Winner chat text", 0xF1EEFF),
        VERIFIED("Claimed colour", 0x2DEB9A),
        MISSED("Missed colour", 0xFF4D6D);

        final String label;
        final int fallback;

        Slot(String label, int fallback) {
            this.label = label;
            this.fallback = fallback;
        }
    }

    private final int[] colors = new int[Slot.values().length];
    float opacity;
    /** Centre of the main panel as a fraction of the screen. */
    float posX, posY;
    float scale;
    /** Bumped on every colour change so cached textures are redrawn. */
    int version;

    WinnerHudStyle() {
        resetColors();
        resetLayout();
    }

    int get(Slot slot) {
        return colors[slot.ordinal()];
    }

    void set(Slot slot, int rgb) {
        colors[slot.ordinal()] = rgb & 0xFFFFFF;
        version++;
    }

    void setOpacity(float value) {
        opacity = clamp(value, 0.15f, 1f);
        version++;
    }

    void move(float x, float y) {
        posX = clamp(x, 0.05f, 0.95f);
        posY = clamp(y, 0.05f, 0.95f);
    }

    void resize(float value) {
        scale = clamp(value, 0.4f, 2f);
    }

    void resetColors() {
        for (Slot slot : Slot.values()) colors[slot.ordinal()] = slot.fallback;
        opacity = 0.84f;
        version++;
    }

    void resetLayout() {
        posX = 0.5f;
        posY = 0.43f;
        scale = 1f;
    }

    static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }

    void load(Path file) {
        if (!Files.exists(file)) return;
        Properties p = new Properties();
        try (InputStream in = Files.newInputStream(file)) {
            p.load(in);
        } catch (IOException e) {
            e.printStackTrace();
            return;
        }
        for (Slot slot : Slot.values()) {
            try {
                set(slot, Integer.parseInt(p.getProperty("color." + slot.name(), ""), 16));
            } catch (NumberFormatException ignored) {
            }
        }
        setOpacity(number(p, "opacity", opacity));
        move(number(p, "x", posX), number(p, "y", posY));
        resize(number(p, "scale", scale));
    }

    private static float number(Properties p, String key, float fallback) {
        try {
            float value = Float.parseFloat(p.getProperty(key, ""));
            return Float.isFinite(value) ? value : fallback;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    void save(Path file) {
        Properties p = new Properties();
        for (Slot slot : Slot.values()) p.setProperty("color." + slot.name(), String.format("%06X", get(slot)));
        p.setProperty("opacity", Float.toString(opacity));
        p.setProperty("x", Float.toString(posX));
        p.setProperty("y", Float.toString(posY));
        p.setProperty("scale", Float.toString(scale));
        try {
            Files.createDirectories(file.getParent());
            try (OutputStream out = Files.newOutputStream(file)) {
                p.store(out, "Zenux winner HUD");
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
    }
}
