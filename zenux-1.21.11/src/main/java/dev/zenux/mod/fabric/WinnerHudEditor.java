package dev.zenux.mod.fabric;

import dev.zenux.mod.Zenux;
import dev.zenux.mod.api.Gfx;
import dev.zenux.mod.api.UiScreen;
import dev.zenux.mod.fabric.WinnerHudArt.State;
import dev.zenux.mod.fabric.WinnerHudStyle.Slot;
import java.awt.Color;

/** Drag the HUD to move it, scroll to resize it, and recolour every part. The HUD itself is the preview. */
final class WinnerHudEditor extends UiScreen {
    private static final int W = 156, H = 270, SV_Y = 158, SV_H = 44, HUE_Y = 206, OP_Y = 217;
    private static final int[][] PRESETS = {
            {0x8B3DFF, 0x22135A}, {0x2F8CFF, 0x0E2250}, {0xFF3D7F, 0x4A0F2E}, {0xFFB020, 0x3D2A08}, {0x19D3C5, 0x083A3E}};

    private enum Grab { NONE, HUD, SQUARE, HUE, OPACITY }

    private final WinnerHudStyle style;
    private final WinnerHudView view;
    private final Runnable save;
    State preview = State.WAITING;

    private Slot slot = Slot.ACCENT;
    private final float[] hsb = new float[3];
    private String hex = "";
    private boolean typing, onRight;
    private Grab grab = Grab.NONE;
    private double offX, offY;

    WinnerHudEditor(WinnerHudStyle style, WinnerHudView view, Runnable save) {
        this.style = style;
        this.view = view;
        this.save = save;
        select(Slot.ACCENT);
    }

    private float fit() {
        return Math.min(1f, (height - 6f) / H);
    }

    private float panelX() {
        return onRight ? width - W * fit() - 3 : 3;
    }

    private void select(Slot next) {
        slot = next;
        int rgb = style.get(slot);
        Color.RGBtoHSB((rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255, hsb);
        hex = String.format("%06X", rgb);
        typing = false;
    }

    private void applyHsb() {
        style.set(slot, Color.HSBtoRGB(hsb[0], hsb[1], hsb[2]));
        hex = String.format("%06X", style.get(slot));
    }

    @Override
    public void render(Gfx g, int mouseX, int mouseY, float delta) {
        g.centered("Drag the HUD to move it  -  scroll to resize (" + Math.round(style.scale * 100) + "%)",
                width / 2, height - 11, 0xFFFFFFFF, true);
        float k = fit();
        g.push();
        g.translate(panelX(), 3);
        g.scale(k, k);
        g.fill(0, 0, W, H, 0xF0100C24);
        g.fill(0, 0, W, 1, 0xFF000000 | style.get(Slot.ACCENT));
        g.text("Edit winner HUD", 7, 6, 0xFFFFFFFF, false);
        button(g, W - 22, 3, 18, "<>", false);

        Slot[] slots = Slot.values();
        for (int i = 0; i < slots.length; i++) {
            int y = 19 + i * 13;
            if (slots[i] == slot) g.fill(3, y, W - 3, y + 13, 0x40FFFFFF);
            g.fill(7, y + 2, 16, y + 11, 0xFF000000 | style.get(slots[i]));
            g.text(slots[i].label, 21, y + 3, 0xFFE6E2FF, false);
        }

        // Saturation runs left to right, brightness top to bottom.
        for (int i = 0; i < W - 14; i += 2) {
            int top = Color.HSBtoRGB(hsb[0], i / (W - 16f), 1f);
            g.gradientV(7 + i, SV_Y, 9 + i, SV_Y + SV_H, top, 0xFF000000);
            g.fill(7 + i, HUE_Y, 9 + i, HUE_Y + 7, Color.HSBtoRGB(i / (W - 16f), 0.85f, 1f));
        }
        int mx = 7 + Math.round(hsb[1] * (W - 16)), my = SV_Y + Math.round((1 - hsb[2]) * (SV_H - 1));
        g.outline(mx - 2, my - 2, 5, 5, 0xFFFFFFFF);
        int hx = 7 + Math.round(hsb[0] * (W - 16));
        g.fill(hx, HUE_Y - 2, hx + 2, HUE_Y + 9, 0xFFFFFFFF);

        g.fill(7, OP_Y, W - 7, OP_Y + 9, 0xFF2A2448);
        g.fill(7, OP_Y, 7 + Math.round((W - 14) * style.opacity), OP_Y + 9, 0xFF5B4B9A);
        g.text("Opacity " + Math.round(style.opacity * 100) + "%", 10, OP_Y + 1, 0xFFFFFFFF, false);

        button(g, 7, 230, 70, "#" + hex + (typing ? "_" : ""), typing);
        for (int i = 0; i < PRESETS.length; i++) {
            g.fill(82 + i * 14, 231, 93 + i * 14, 242, 0xFF000000 | PRESETS[i][0]);
        }
        String shown = preview == State.WAITING ? "countdown" : preview == State.VERIFIED ? "claimed" : "missed";
        button(g, 7, 244, 142, "Preview: " + shown, false);
        button(g, 7, 257, 45, "Colours", false);
        button(g, 55, 257, 46, "Layout", false);
        button(g, 104, 257, 45, "Done", true);
        g.pop();
    }

    private static void button(Gfx g, int x, int y, int w, String label, boolean lit) {
        g.fill(x, y, x + w, y + 11, lit ? 0xFF5B34B8 : 0xFF2A2448);
        g.centered(label, x + w / 2, y + 2, 0xFFFFFFFF, false);
    }

    private static boolean in(double x, double y, int bx, int by, int bw, int bh) {
        return x >= bx && x < bx + bw && y >= by && y < by + bh;
    }

    private boolean overPanel(double x, double y) {
        float k = fit();
        return x >= panelX() && x < panelX() + W * k && y >= 3 && y < 3 + H * k;
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (button != 0) return false;
        typing = false;
        if (!overPanel(x, y)) {
            if (view.overHud(x, y)) {
                grab = Grab.HUD;
                offX = x - style.posX * width;
                offY = y - style.posY * height;
            }
            return true;
        }
        double px = (x - panelX()) / fit(), py = (y - 3) / fit();
        if (in(px, py, W - 22, 3, 18, 11)) onRight = !onRight;
        else if (py >= 19 && py < 19 + Slot.values().length * 13) select(Slot.values()[(int) ((py - 19) / 13)]);
        else if (in(px, py, 7, SV_Y, W - 14, SV_H)) grab = Grab.SQUARE;
        else if (in(px, py, 7, HUE_Y - 2, W - 14, 11)) grab = Grab.HUE;
        else if (in(px, py, 7, OP_Y, W - 14, 9)) grab = Grab.OPACITY;
        else if (in(px, py, 7, 230, 70, 11)) {
            typing = true;
            hex = "";
        } else if (in(px, py, 82, 231, PRESETS.length * 14, 11)) {
            int[] preset = PRESETS[(int) ((px - 82) / 14)];
            style.set(Slot.ACCENT, preset[0]);
            style.set(Slot.HIGHLIGHT, preset[0]);
            style.set(Slot.PANEL, preset[1]);
            select(slot);
        } else if (in(px, py, 7, 244, 142, 11)) {
            preview = State.values()[(preview.ordinal() + 1) % State.values().length];
        } else if (in(px, py, 7, 257, 45, 11)) {
            style.resetColors();
            select(slot);
        } else if (in(px, py, 55, 257, 46, 11)) {
            style.resetLayout();
        } else if (in(px, py, 104, 257, 45, 11)) {
            Zenux.platform().closeScreen();
        }
        drag(x, y);
        return true;
    }

    private void drag(double x, double y) {
        double px = (x - panelX()) / fit(), py = (y - 3) / fit();
        float across = WinnerHudStyle.clamp((float) (px - 7) / (W - 16), 0f, 1f);
        switch (grab) {
            case HUD -> style.move((float) ((x - offX) / width), (float) ((y - offY) / height));
            case SQUARE -> {
                hsb[1] = across;
                hsb[2] = 1f - WinnerHudStyle.clamp((float) (py - SV_Y) / (SV_H - 1), 0f, 1f);
                applyHsb();
            }
            case HUE -> {
                hsb[0] = Math.min(across, 0.999f);
                applyHsb();
            }
            case OPACITY -> style.setOpacity((float) (px - 7) / (W - 14));
            case NONE -> {
            }
        }
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        drag(x, y);
        return true;
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        grab = Grab.NONE;
        save.run();
        return true;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double amount) {
        if (amount != 0 && !overPanel(x, y)) {
            style.resize(Math.round(style.scale * 20 + Math.signum(amount)) / 20f);
        }
        return true;
    }

    private void type(String input) {
        for (char c : input.toCharArray()) {
            if (hex.length() < 6 && Character.digit(c, 16) >= 0) hex += Character.toUpperCase(c);
        }
        if (hex.length() == 6) {
            style.set(slot, Integer.parseInt(hex, 16));
            select(slot);
        }
    }

    @Override
    public boolean charTyped(char c) {
        if (typing) type(String.valueOf(c));
        return typing;
    }

    @Override
    public boolean keyPressed(int key, int modifiers) {
        if (!typing) return false;
        if (key == 259 && !hex.isEmpty()) hex = hex.substring(0, hex.length() - 1);
        else if (key == 86 && (modifiers & (2 | 8)) != 0) type(Zenux.platform().getClipboard().replace("#", "").trim());
        else if (key == 257 || key == 256) select(slot);
        else return false;
        return true;
    }

    @Override
    public void onClose() {
        save.run();
    }

    @Override
    public String title() {
        return "Edit winner HUD";
    }
}
