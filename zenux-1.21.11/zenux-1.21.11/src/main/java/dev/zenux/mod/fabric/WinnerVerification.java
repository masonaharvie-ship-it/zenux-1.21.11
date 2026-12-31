package dev.zenux.mod.fabric;

import dev.zenux.mod.Zenux;
import dev.zenux.mod.giveaway.Entry;
import dev.zenux.mod.giveaway.Giveaways;
import dev.zenux.mod.giveaway.LiveChat;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

/** Lightweight winner confirmation layered over the existing giveaway/TikTok connection. */
public final class WinnerVerification {
    private static final Map<String, Entry.Source> entrants = new LinkedHashMap<>();
    private static final List<String> messages = new ArrayList<>();
    private static final Map<String, String> tiktokUsersByMinecraft = new LinkedHashMap<>();
    private static int durationSeconds = 30;
    private static long deadline;
    private static String winner = "";
    private static String lastSeenWinner = "";
    private static boolean active;
    private static boolean verified;
    private static boolean initialized;
    private static boolean hasWinnerBaseline;

    private WinnerVerification() {}

    public static void load() {
        Path file = configPath();
        try {
            Files.createDirectories(file.getParent());
            if (Files.exists(file)) {
                Properties p = new Properties();
                try (InputStream in = Files.newInputStream(file)) { p.load(in); }
                durationSeconds = clamp(parseInt(p.getProperty("countdownSeconds"), 30), 5, 300);
            }
        } catch (IOException ignored) {}
        initialized = true;
    }

    private static Path configPath() {
        return FabricLoader.getInstance().getConfigDir().resolve("zenux-winner-verification.properties");
    }

    private static void save() {
        try {
            Properties p = new Properties();
            p.setProperty("countdownSeconds", Integer.toString(durationSeconds));
            try (OutputStream out = Files.newOutputStream(configPath())) { p.store(out, "Zenux winner verification"); }
        } catch (IOException ignored) {}
    }

    public static int durationSeconds() { return durationSeconds; }

    public static void setDuration(int seconds) {
        durationSeconds = clamp(seconds, 5, 300);
        save();
        if (active) deadline = System.currentTimeMillis() + durationSeconds * 1000L;
    }

    public static void beforeCoreTick(Giveaways gw) {
        if (!initialized) load();
        if (gw == null) return;
        if (!hasWinnerBaseline) {
            lastSeenWinner = gw.lastWinner == null ? "" : gw.lastWinner;
            hasWinnerBaseline = true;
        }

        // Observe TikTok join commands before the existing giveaway consumer polls them.
        // The typed Minecraft name is linked to the TikTok chat author without a second connection.
        if (gw.state == Giveaways.State.ENTRY && gw.tiktok != null) {
            String join = Zenux.cfg().giveaway.joinCommand == null ? "!join" : Zenux.cfg().giveaway.joinCommand.trim();
            for (String[] line : gw.tiktok.inbox) {
                if (line == null || line.length < 2 || line[0] == null || line[1] == null) continue;
                String body = line[1].trim();
                if (!join.isEmpty() && body.regionMatches(true, 0, join, 0, join.length())) {
                    String rest = body.substring(join.length()).trim();
                    if (!rest.isEmpty()) {
                        String mcName = rest.split("\\s+", 2)[0].replace("<", "").replace(">", "");
                        if (!mcName.isBlank()) tiktokUsersByMinecraft.put(mcName.toLowerCase(Locale.ROOT), line[0]);
                    }
                }
            }
        }

        // Keep a snapshot while entries are open; the core clears its entry list after drawing.
        if (gw.state == Giveaways.State.ENTRY && !gw.entries.isEmpty() && !active) {
            entrants.clear();
            for (Entry e : gw.entries) entrants.put(e.name, e.source);
        }

        // Observe the existing TikTok queue without removing anything. The original giveaway
        // tick remains the only consumer, so this does not create another connection.
        LiveChat chat = gw.tiktok;
        if ((active || verified) && chat != null) {
            boolean responded = false;
            String expectedTikTok = tiktokUsersByMinecraft.get(winner.toLowerCase(Locale.ROOT));
            String expectedChatName = expectedTikTok == null || expectedTikTok.isBlank() ? winner : expectedTikTok;
            for (String[] line : chat.inbox) {
                if (line != null && line.length >= 2 && line[0] != null
                        && line[0].equalsIgnoreCase(expectedChatName)) {
                    String message = line[1] == null ? "" : line[1].trim();
                    if (!message.isEmpty() && (messages.isEmpty() || !messages.get(messages.size() - 1).equals(message))) {
                        messages.add(message);
                        if (messages.size() > 5) messages.remove(0);
                    }
                    responded = true;
                }
            }
            if (responded) {
                verified = true;
                active = false;
            }
        }
    }

    public static void afterCoreTick(Giveaways gw) {
        if (gw == null) return;
        String current = gw.lastWinner == null ? "" : gw.lastWinner;
        if (!current.isBlank() && !current.equals(lastSeenWinner)) {
            lastSeenWinner = current;
            begin(current);
        }
        if (active && System.currentTimeMillis() >= deadline) reroll(gw);
    }

    private static void begin(String name) {
        winner = name;
        messages.clear();
        verified = false;
        active = true;
        deadline = System.currentTimeMillis() + durationSeconds * 1000L;
    }

    public static void manualReroll(Giveaways gw) {
        if (gw != null && active) reroll(gw);
    }

    private static void reroll(Giveaways gw) {
        active = false;
        verified = false;
        if (entrants.isEmpty()) return;
        entrants.remove(winner);
        if (entrants.isEmpty()) return;

        // Reuse the existing giveaway draw logic and its existing chat integrations.
        gw.entries.clear();
        for (Map.Entry<String, Entry.Source> e : entrants.entrySet()) {
            gw.add(e.getKey(), e.getValue());
        }
        gw.state = Giveaways.State.ENTRY;
        gw.entryEndsAt = System.currentTimeMillis();
    }

    public static void render(GuiGraphics g, int width, int height) {
        if (!active && !verified) return;

        Minecraft mc = Minecraft.getInstance();
        long now = System.currentTimeMillis();
        long left = Math.max(0L, deadline - now);
        float progress = active
                ? Math.max(0f, Math.min(1f, left / (durationSeconds * 1000f)))
                : 0f;
        int seconds = (int) Math.ceil(left / 1000.0);

        // Compact, centered composition matching the supplied reference.
        int panelW = Math.min(390, width - 32);
        int panelH = 104;
        int x = (width - panelW) / 2;
        int y = Math.max(18, height / 2 - 116);
        int cx = x + 64;
        int cy = y + 52;
        int radius = 43;

        // Soft ambient glow behind the single glass panel.
        for (int i = 3; i >= 1; i--) {
            int a = 5 + (4 - i) * 3;
            rounded(g, x - i * 2, y - i * 2, x + panelW + i * 2, y + panelH + i * 2,
                    18 + i * 2, (a << 24) | (verified ? 0x35D99B : 0x8B42FF));
        }
        rounded(g, x, y, x + panelW, y + panelH, 19, 0xE9141026);
        roundedOutline(g, x, y, x + panelW, y + panelH, 19, verified ? 0xB842E6A0 : 0xB58B42FF, 1);

        // Avatar timer: the arc is sampled every frame from the real deadline,
        // so it drains continuously rather than stepping once per second.
        for (int i = 2; i >= 1; i--) {
            arc(g, cx, cy, radius, 3 + i * 2, 0f, 360f, (verified ? 0x1242E6A0 : 0x168B42FF));
        }
        arc(g, cx, cy, radius, 3, 0f, 360f, 0x663A2B58);
        if (active) {
            arc(g, cx, cy, radius, 4, -90f, 360f * progress, 0xFFB66CFF);
            arc(g, cx, cy, radius, 1, -90f, 360f * progress, 0xFFFFD8FF);
        } else {
            arc(g, cx, cy, radius, 4, -90f, 360f, 0xFF42E6A0);
        }

        // Player face is intentionally smaller than the timer ring.
        int faceSize = 34;
        try {
            new McGfx(g).face(winner, cx - faceSize / 2, cy - faceSize / 2 - 3, faceSize);
        } catch (Throwable ignored) {
            rounded(g, cx - 17, cy - 20, cx + 17, cy + 14, 8, 0xFF302345);
            centered(g, mc, initials(winner), cx, cy - 8, 0xFFFFFFFF);
        }
        centered(g, mc, verified ? "✓" : seconds + "s", cx, cy + 29, verified ? 0xFF65F0B5 : 0xFFFFFFFF);

        // A restrained orbital sweep and two small star glints.
        orbit(g, cx, cy, 57, -28f, 205f, 0x889D54FF);
        star(g, x + 18, cy - 1, 4, verified ? 0xFF65F0B5 : 0xFFD18BFF);
        star(g, x + panelW - 19, cy - 1, 4, verified ? 0xFF65F0B5 : 0xFFD18BFF);

        int textX = x + 112;
        int rightMax = x + panelW - 16;
        String displayName = winner == null || winner.isBlank() ? "Winner" : winner;
        String linkedTikTok = tiktokUsersByMinecraft.get(displayName.toLowerCase(Locale.ROOT));
        String tiktok = linkedTikTok == null || linkedTikTok.isBlank()
                ? (displayName.startsWith("@") ? displayName : "@" + displayName)
                : (linkedTikTok.startsWith("@") ? linkedTikTok : "@" + linkedTikTok);
        String minecraft = displayName;
        tiktok = fit(mc, tiktok, rightMax - textX - 34);
        minecraft = fit(mc, minecraft, rightMax - textX - 34);

        // Platform marks and aligned account names.
        rounded(g, textX, y + 26, textX + 23, y + 49, 7, 0xFF21183B);
        centered(g, mc, "♪", textX + 11, y + 31, 0xFFFFFFFF);
        g.drawString(mc.font, tiktok, textX + 34, y + 30, 0xFFF8F5FF, false);
        rounded(g, textX, y + 62, textX + 23, y + 85, 7, 0xFF263B38);
        centered(g, mc, "M", textX + 11, y + 67, 0xFF8EF0B0);
        g.drawString(mc.font, minecraft, textX + 34, y + 66, 0xFFB9B1CC, false);

        // One instruction line, no additional cards or chat boxes.
        String status = verified ? "VERIFIED WINNER!" : "Type anything in TikTok chat to claim your prize!";
        int statusColor = verified ? 0xFF65F0B5 : 0xFFE8E1F5;
        int statusY = y + panelH + 18;
        centered(g, mc, status, width / 2, statusY, statusColor);

        // Reroll control is kept visually attached to the same composition.
        int buttonW = 150;
        int buttonH = 38;
        int bx = (width - buttonW) / 2;
        int by = statusY + 31;
        for (int i = 3; i >= 1; i--) {
            rounded(g, bx - i, by - i, bx + buttonW + i, by + buttonH + i, 22,
                    (8 + i * 3) << 24 | 0x8B42FF);
        }
        rounded(g, bx, by, bx + buttonW, by + buttonH, 20, 0xE91D1237);
        roundedOutline(g, bx, by, bx + buttonW, by + buttonH, 20, 0xFF9C58FF, 2);
        centered(g, mc, "↻  Reroll", width / 2, by + 11, 0xFFFFFFFF);
        line(g, bx - 118, by + buttonH / 2, bx - 18, by + buttonH / 2, 0xFF9C58FF, 2);
        line(g, bx + buttonW + 18, by + buttonH / 2, bx + buttonW + 118, by + buttonH / 2, 0xFF9C58FF, 2);
    }

    private static String fit(Minecraft mc, String value, int maxWidth) {
        if (maxWidth <= 0) return "";
        String out = value == null ? "" : value;
        while (!out.isEmpty() && mc.font.width(out) > maxWidth) out = out.substring(0, out.length() - 1);
        return out;
    }

    private static String initials(String name) {
        if (name == null || name.isBlank()) return "?";
        return name.substring(0, 1).toUpperCase(Locale.ROOT);
    }

    private static void centered(GuiGraphics g, Minecraft mc, String text, int centerX, int y, int color) {
        g.drawString(mc.font, text, centerX - mc.font.width(text) / 2, y, color, false);
    }

    private static void rounded(GuiGraphics g, int x1, int y1, int x2, int y2, int r, int color) {
        if (x2 <= x1 || y2 <= y1) return;
        int rr = Math.max(0, Math.min(r, Math.min((x2 - x1) / 2, (y2 - y1) / 2)));
        g.fill(x1 + rr, y1, x2 - rr, y2, color);
        g.fill(x1, y1 + rr, x2, y2 - rr, color);
        for (int yy = -rr; yy <= rr; yy++) {
            int dx = (int) Math.floor(Math.sqrt(Math.max(0, rr * rr - yy * yy)));
            g.fill(x1 + rr - dx, y1 + rr + yy, x1 + rr + dx + 1, y1 + rr + yy + 1, color);
            g.fill(x2 - rr - dx, y1 + rr + yy, x2 - rr + dx + 1, y1 + rr + yy + 1, color);
            g.fill(x1 + rr - dx, y2 - rr + yy, x1 + rr + dx + 1, y2 - rr + yy + 1, color);
            g.fill(x2 - rr - dx, y2 - rr + yy, x2 - rr + dx + 1, y2 - rr + yy + 1, color);
        }
    }

    private static void roundedOutline(GuiGraphics g, int x1, int y1, int x2, int y2, int r, int color, int thickness) {
        rounded(g, x1, y1, x2, y2, r, color);
        rounded(g, x1 + thickness, y1 + thickness, x2 - thickness, y2 - thickness,
                Math.max(0, r - thickness), 0xE9141026);
    }

    private static void arc(GuiGraphics g, int cx, int cy, int radius, int thickness, float startDeg, float sweepDeg, int color) {
        if (Math.abs(sweepDeg) < 0.1f) return;
        int steps = Math.max(2, (int) (Math.abs(sweepDeg) * 0.5f));
        for (int i = 0; i <= steps; i++) {
            double a = Math.toRadians(startDeg + sweepDeg * i / steps);
            int px = cx + (int) Math.round(Math.cos(a) * radius);
            int py = cy + (int) Math.round(Math.sin(a) * radius);
            int half = Math.max(1, thickness / 2);
            g.fill(px - half, py - half, px + half + 1, py + half + 1, color);
        }
    }

    private static void orbit(GuiGraphics g, int cx, int cy, int radius, float start, float sweep, int color) {
        int steps = 110;
        for (int i = 0; i <= steps; i++) {
            double a = Math.toRadians(start + sweep * i / steps);
            int px = cx + (int) Math.round(Math.cos(a) * radius);
            int py = cy + (int) Math.round(Math.sin(a) * (radius * 0.34));
            g.fill(px, py, px + 2, py + 2, color);
        }
    }

    private static void star(GuiGraphics g, int x, int y, int r, int color) {
        g.fill(x - 1, y - r, x + 2, y + r + 1, color);
        g.fill(x - r, y - 1, x + r + 1, y + 2, color);
    }

    private static void line(GuiGraphics g, int x1, int y1, int x2, int y2, int color, int thickness) {
        int left = Math.min(x1, x2);
        int right = Math.max(x1, x2);
        g.fill(left, y1 - thickness / 2, right, y1 + (thickness + 1) / 2, color);
    }

    private static int parseInt(String s, int fallback) {
        try { return Integer.parseInt(s); } catch (Exception ignored) { return fallback; }
    }
    private static int clamp(int n, int min, int max) { return Math.max(min, Math.min(max, n)); }
}
