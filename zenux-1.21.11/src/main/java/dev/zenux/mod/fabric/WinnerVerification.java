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
            for (String[] line : chat.inbox) {
                if (line != null && line.length >= 2 && line[0] != null
                        && line[0].equalsIgnoreCase(winner)) {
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
        int boxW = 218;
        int boxH = verified ? 112 + Math.min(messages.size(), 3) * 12 : 142 + Math.min(messages.size(), 4) * 12;
        int x = width - boxW - 14;
        int y = 18;
        g.fill(x, y, x + boxW, y + boxH, 0xE9181D28);
        g.fill(x, y, x + 3, y + boxH, verified ? 0xFF36D399 : 0xFF65A9FF);
        g.drawString(mc.font, verified ? "WINNER VERIFIED" : "WINNER VERIFICATION", x + 12, y + 10, verified ? 0xFF55E6A5 : 0xFFFFFFFF, false);
        g.drawString(mc.font, winner, x + 12, y + 27, 0xFF9CCBFF, false);
        if (verified) {
            g.drawString(mc.font, "VERIFIED WINNER!", x + 12, y + 49, 0xFF55E6A5, false);
            int row = 0;
            for (int i = Math.max(0, messages.size() - 3); i < messages.size(); i++) {
                String message = messages.get(i);
                g.drawString(mc.font, message.length() > 30 ? message.substring(0, 27) + "..." : message,
                        x + 12, y + 68 + row * 12, 0xFFE5EAF2, false);
                row++;
            }
            return;
        }
        long left = Math.max(0, deadline - System.currentTimeMillis());
        int seconds = (int) Math.ceil(left / 1000.0);
        String timer = String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60);
        g.drawString(mc.font, timer, x + 12, y + 45, 0xFFFFFFFF, false);
        g.drawString(mc.font, "Type anything in TikTok chat to claim", x + 12, y + 64, 0xFFB8C2D1, false);
        int barX = x + 12, barY = y + 81, barW = boxW - 24;
        g.fill(barX, barY, barX + barW, barY + 4, 0xFF394353);
        float progress = Math.max(0f, Math.min(1f, left / (durationSeconds * 1000f)));
        g.fill(barX, barY, barX + Math.round(barW * progress), barY + 4, 0xFF65A9FF);
        g.drawString(mc.font, "WINNER CHAT", x + 12, y + 92, 0xFF8EA0B8, false);
        int row = 0;
        for (String message : messages) {
            if (row >= 4) break;
            g.drawString(mc.font, message.length() > 30 ? message.substring(0, 27) + "..." : message,
                    x + 12, y + 106 + row * 12, 0xFFE5EAF2, false);
            row++;
        }
    }

    private static int parseInt(String s, int fallback) {
        try { return Integer.parseInt(s); } catch (Exception ignored) { return fallback; }
    }
    private static int clamp(int n, int min, int max) { return Math.max(min, Math.min(max, n)); }
}
