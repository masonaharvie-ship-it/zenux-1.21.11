package dev.zenux.mod.fabric;

import dev.zenux.mod.Stats;
import dev.zenux.mod.Zenux;
import dev.zenux.mod.api.UiScreen;
import dev.zenux.mod.fabric.WinnerHudArt.State;
import dev.zenux.mod.giveaway.Entry;
import dev.zenux.mod.giveaway.Giveaways;
import dev.zenux.mod.giveaway.LiveChat;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.GuiGraphics;

/** Lightweight winner confirmation layered over the existing giveaway/TikTok connection. */
public final class WinnerVerification {
    private static final Map<String, Entry.Source> entrants = new LinkedHashMap<>();
    private static final List<String> messages = new ArrayList<>();
    private static int durationSeconds = 30;
    private static long deadline;
    private static String winner = "";
    private static boolean active;
    private static boolean verified;
    private static boolean initialized;
    private static boolean hasWinnerBaseline;

    /** How long the core's winner reveal plays before this HUD takes over from it. */
    private static final long REVEAL_MS = 3000;
    /** A claimed card stays this long after the winner's latest message. */
    private static final long VERIFIED_MS = 20000;
    private static final long MISSED_MS = 5000;
    private static final int MAX_MESSAGES = 6;
    private static final WinnerHudStyle style = new WinnerHudStyle();
    private static boolean missed;
    private static boolean canRedraw;
    private static long missedAt;
    private static long lastMessageAt;
    private static final long FADE_MS = 500;
    private static final Map<String, String> tiktokUsersByMinecraft = new LinkedHashMap<>();
    private static final WinnerHudView view = new WinnerHudView();
    private static Stats.Winner lastSeenRecord;
    private static Giveaways.State lastState = Giveaways.State.IDLE;
    private static boolean shown;
    private static long revealUntil;
    private static long shownAt;
    private static long verifiedAt;
    private static Field boardUntil;
    private static boolean renderFailed;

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
        style.load(stylePath());
        initialized = true;
    }

    private static Path configPath() {
        return FabricLoader.getInstance().getConfigDir().resolve("zenux-winner-verification.properties");
    }

    private static Path stylePath() {
        return FabricLoader.getInstance().getConfigDir().resolve("zenux-winner-hud.properties");
    }

    public static void openEditor() {
        Zenux.platform().openScreen(new WinnerHudEditor(style, view, () -> style.save(stylePath())));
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
        if (active && shown) deadline = System.currentTimeMillis() + durationSeconds * 1000L;
    }

    public static void beforeCoreTick(Giveaways gw) {
        if (!initialized) load();
        if (gw == null) return;
        if (!hasWinnerBaseline) {
            lastSeenRecord = newestWinner();
            hasWinnerBaseline = true;
        }

        // A brand new giveaway starts with a clean slate.
        if (gw.state == Giveaways.State.ENTRY && lastState != Giveaways.State.ENTRY) {
            entrants.clear();
            tiktokUsersByMinecraft.clear();
            canRedraw = false;
        }
        lastState = gw.state;

        LiveChat chat = gw.tiktok;

        // Remember which TikTok account each entry came from, using the core's own naming rules.
        // The queue is only read; the core stays its one consumer.
        if (gw.state == Giveaways.State.ENTRY && chat != null) {
            String join = Zenux.cfg().giveaway.joinCommand == null ? "!join" : Zenux.cfg().giveaway.joinCommand.trim();
            for (String[] line : chat.inbox) {
                if (line == null || line.length < 2 || line[0] == null || line[1] == null) continue;
                String body = line[1].trim();
                if (join.isEmpty() || !body.regionMatches(true, 0, join, 0, join.length())) continue;
                String rest = body.substring(join.length()).trim();
                String name = rest.isEmpty() ? "" : rest.split("\\s+", 2)[0].replace("<", "").replace(">", "");
                if (!name.matches("\\.?[A-Za-z0-9_]{3,16}")) name = sanitize(line[0]);
                if (!name.isEmpty()) tiktokUsersByMinecraft.putIfAbsent(name.toLowerCase(Locale.ROOT), line[0]);
            }
        }

        // Keep a snapshot while entries are open; the core clears its entry list after drawing.
        if (gw.state == Giveaways.State.ENTRY && !gw.entries.isEmpty()) {
            entrants.clear();
            for (Entry e : gw.entries) entrants.put(e.name, e.source);
        }

        if ((active || verified) && chat != null) {
            String account = tiktokUsersByMinecraft.get(winner.toLowerCase(Locale.ROOT));
            for (String[] line : chat.inbox) {
                if (line == null || line.length < 2 || line[0] == null || line[1] == null) continue;
                boolean match = account != null ? line[0].equalsIgnoreCase(account)
                        : line[0].equalsIgnoreCase(winner) || sanitize(line[0]).equalsIgnoreCase(winner);
                String message = line[1].trim();
                if (!match || message.isEmpty()) continue;
                messages.add(message);
                if (messages.size() > MAX_MESSAGES) messages.remove(0);
                lastMessageAt = System.currentTimeMillis();
                if (active) {
                    active = false;
                    verified = true;
                    canRedraw = false;
                    verifiedAt = lastMessageAt;
                }
            }
        }
    }

    private static String sanitize(String author) {
        String name = author.replaceAll("[^A-Za-z0-9_ .-]", "").trim();
        return name.length() > 24 ? name.substring(0, 24) : name;
    }

    private static Stats.Winner newestWinner() {
        List<Stats.Winner> winners = Zenux.stats().winners;
        return winners.isEmpty() ? null : winners.get(0);
    }

    public static void afterCoreTick(Giveaways gw) {
        if (gw == null) return;
        long now = System.currentTimeMillis();
        // A new record, not a new name: the same player can win twice in a row.
        Stats.Winner record = newestWinner();
        if (record != lastSeenRecord) {
            lastSeenRecord = record;
            if (record != null && gw.lastWinner != null && !gw.lastWinner.isBlank()) begin(gw.lastWinner);
        }
        if (!visible()) return;

        // Another giveaway was started: its own HUD takes over.
        if (gw.state == Giveaways.State.ENTRY) {
            dismiss();
            return;
        }

        if (!shown) {
            boolean revealing = revealOpen();
            if (revealing && now < revealUntil) return;
            if (revealing) Zenux.platform().closeScreen();
            shown = true;
            shownAt = now;
            deadline = now + durationSeconds * 1000L;
            if (verified) verifiedAt = lastMessageAt = now;
        }

        if (active && now >= deadline) {
            // Nobody is redrawn automatically. /giveaways reroll stays available.
            active = false;
            missed = true;
            missedAt = now;
        } else if (verified && now - lastMessageAt >= VERIFIED_MS) {
            dismiss();
            gw.showBoard();
        } else if (missed && now - missedAt >= MISSED_MS) {
            dismiss();
        }
    }

    private static boolean visible() {
        return active || verified || missed;
    }

    private static boolean revealOpen() {
        UiScreen screen = Zenux.platform().currentScreen();
        return screen != null && screen.getClass().getSimpleName().endsWith("GameScreen");
    }

    private static void begin(String name) {
        winner = name;
        messages.clear();
        verified = false;
        missed = false;
        active = true;
        canRedraw = true;
        shown = false;
        revealUntil = System.currentTimeMillis() + REVEAL_MS;
        deadline = revealUntil + durationSeconds * 1000L;
    }

    private static void dismiss() {
        active = false;
        verified = false;
        missed = false;
    }

    /** Command only: draws someone else while the winner is unclaimed, including after time ran out. */
    public static void manualReroll(Giveaways gw) {
        if (gw != null && canRedraw && gw.state == Giveaways.State.IDLE) reroll(gw);
    }

    private static void reroll(Giveaways gw) {
        if (entrants.keySet().stream().allMatch(n -> n.equals(winner))) {
            Zenux.get().msg("No other entrants to reroll.", 0xFF6B6B);
            return;
        }
        entrants.remove(winner);
        canRedraw = false;
        dismiss();

        // Back into the entry state with the remaining players, then the core draws on its next tick.
        // (Giveaways.add() ignores calls outside that state, and would announce every name again.)
        gw.entries.clear();
        for (Map.Entry<String, Entry.Source> e : entrants.entrySet()) {
            gw.entries.add(new Entry(e.getKey(), e.getValue()));
        }
        gw.state = Giveaways.State.ENTRY;
        gw.entryEndsAt = System.currentTimeMillis();
        lastState = Giveaways.State.ENTRY;
    }

    /** Call before the core draws its HUD, so its winners board never sits on top of or beside this one. */
    public static void beforeHud(Giveaways gw) {
        if (gw == null || (!visible() && editor() == null)) return;
        try {
            if (boardUntil == null) {
                boardUntil = Giveaways.class.getDeclaredField("boardUntil");
                boardUntil.setAccessible(true);
            }
            boardUntil.setLong(gw, 0L);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("zenux-core changed: Giveaways.boardUntil is gone", e);
        }
    }

    private static WinnerHudEditor editor() {
        return Zenux.platform().currentScreen() instanceof WinnerHudEditor e ? e : null;
    }

    public static void render(GuiGraphics g, int width, int height) {
        if (renderFailed) return;
        WinnerHudEditor editor = editor();
        try {
            if (editor != null) {
                // The one HUD doubles as the editor's preview, with sample data.
                State state = editor.preview;
                view.render(g, style, state, "MasonTimmag", "@masonalt", state == State.MISSED ? 0f : 0.75f, 30,
                        state == State.VERIFIED ? List.of("omg no way I won!!", "im here im here") : List.of(), 1f, 1f);
                return;
            }
            if (!visible() || !shown || revealOpen()) return;

            long now = System.currentTimeMillis();
            long left = active ? Math.max(0L, deadline - now) : 0L;
            float progress = Math.min(1f, left / (durationSeconds * 1000f));
            float intro = Math.min(1f, (now - shownAt) / 350f);
            long remaining = verified ? VERIFIED_MS - (now - lastMessageAt)
                    : missed ? MISSED_MS - (now - missedAt) : FADE_MS;
            float alpha = Math.max(0f, Math.min(1f, remaining / (float) FADE_MS));

            String account = tiktokUsersByMinecraft.get(winner.toLowerCase(Locale.ROOT));
            String tiktok = account == null || account.isBlank() ? winner : account;
            if (!tiktok.startsWith("@")) tiktok = "@" + tiktok;
            State state = verified ? State.VERIFIED : missed ? State.MISSED : State.WAITING;
            view.render(g, style, state, winner, tiktok, progress, (int) Math.ceil(left / 1000.0),
                    List.copyOf(messages), alpha, intro);
        } catch (RuntimeException e) {
            renderFailed = true;
            e.printStackTrace();
        }
    }

    private static int parseInt(String s, int fallback) {
        try { return Integer.parseInt(s); } catch (Exception ignored) { return fallback; }
    }
    private static int clamp(int n, int min, int max) { return Math.max(min, Math.min(max, n)); }
}
