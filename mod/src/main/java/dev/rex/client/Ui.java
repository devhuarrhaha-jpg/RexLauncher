package dev.rex.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Drawing kit for Rex screens. It uses its own scale instead of Minecraft's GUI scale, so the menu stays a
 * sensible size on every monitor, and text is rendered at exactly the pixel size it is shown at.
 */
final class Ui {
    static final int BG = 0xFF141517, SIDE = 0xFF191A1D, CARD = 0xFF202226, HOVER = 0xFF282B30, WELL = 0xFF101113,
            LINE = 0xFF2B2E33, TEXT = 0xFFF0F1EF, DIM = 0xFF9A9FA3, RED = 0xFFF26D6D, GREEN = 0xFF62C370, INK = 0xFF10150C;
    private static final Identifier DISC = Identifier.fromNamespaceAndPath("rexclient", "textures/gui/disc.png");
    private static final Map<String, Style> FONTS = new HashMap<>();
    private static final Map<String, Float> FADES = new HashMap<>();
    private static long frameAt;
    private static float step;

    final GuiGraphics g;
    final Font font;
    final int pixels;        // screen pixels per unit
    final float scale;       // units to Minecraft GUI units
    final int width, height; // screen size in units
    float alpha = 1;

    Ui(GuiGraphics g, int pixels, float scale, int width, int height) {
        this.g = g;
        this.font = Minecraft.getInstance().font;
        this.pixels = pixels;
        this.scale = scale;
        this.width = width;
        this.height = height;
    }

    /** Pixels per unit for menus: 2 on a 1080p screen, 3 on 1440p, 4 on 4K. */
    static int menuPixels() {
        var w = Minecraft.getInstance().getWindow();
        int auto = Math.min(Math.round(w.getHeight() / 520f), Math.round(w.getWidth() / 900f));
        return Math.clamp(auto + RexSettings.menuSize, 1, Math.max(1, w.getWidth() / 560)); // never too big to fit
    }

    static float menuScale() { return menuPixels() / (float) Minecraft.getInstance().getWindow().getGuiScale(); }

    static Ui menu(GuiGraphics g) {
        var w = Minecraft.getInstance().getWindow();
        int p = menuPixels();
        return new Ui(g, p, menuScale(), w.getWidth() / p, w.getHeight() / p);
    }

    /** The HUD follows Minecraft's own GUI scale. */
    static Ui hud(GuiGraphics g) {
        return new Ui(g, Minecraft.getInstance().getWindow().getGuiScale(), 1, g.guiWidth(), g.guiHeight());
    }

    void begin() {
        g.pose().pushMatrix();
        g.pose().scale(scale, scale);
    }

    void end() { g.pose().popMatrix(); }

    /** Call once per frame before using fade(). */
    static void tickFades() {
        long now = System.nanoTime();
        step = Math.min((now - frameAt) / 1e9f, 0.05f) * 8;
        frameAt = now;
    }

    /** Moves smoothly between 0 and 1. */
    static float fade(String id, boolean on) {
        float v = FADES.getOrDefault(id, 0f);
        v = on ? Math.min(1, v + step) : Math.max(0, v - step);
        if (v == 0) FADES.remove(id);
        else FADES.put(id, v);
        return v * v * (3 - 2 * v);
    }

    static int mix(int a, int b, float t) {
        int out = 0;
        for (int s = 0; s < 32; s += 8) {
            int x = a >>> s & 255, y = b >>> s & 255;
            out |= Math.round(x + (y - x) * t) << s;
        }
        return out;
    }

    static int withAlpha(int c, float a) { return c & 0xFFFFFF | Math.round((c >>> 24) * Math.clamp(a, 0f, 1f)) << 24; }

    /** Dark or light text, whichever reads better on an accent colour. */
    static int on(int c) {
        return (c >> 16 & 255) * 3 + (c >> 8 & 255) * 6 + (c & 255) > 1150 ? INK : 0xFFFFFFFF;
    }

    private int tint(int c) { return alpha >= 1 ? c : withAlpha(c, alpha); }

    void fill(int x, int y, int w, int h, int c) {
        c = tint(c);
        if (w > 0 && h > 0 && c >>> 24 != 0) g.fill(x, y, x + w, y + h, c);
    }

    void round(int x, int y, int w, int h, int r, int c) {
        r = Math.min(r, Math.min(w, h) / 2);
        if (r <= 0) {
            fill(x, y, w, h, c);
            return;
        }
        fill(x + r, y, w - 2 * r, h, c);
        fill(x, y + r, r, h - 2 * r, c);
        fill(x + w - r, y + r, r, h - 2 * r, c);
        corner(x, y, r, 0, 0, c);
        corner(x + w - r, y, r, 16, 0, c);
        corner(x, y + h - r, r, 0, 16, c);
        corner(x + w - r, y + h - r, r, 16, 16, c);
    }

    private void corner(int x, int y, int r, int u, int v, int c) {
        c = tint(c);
        if (c >>> 24 != 0) g.blit(RenderPipelines.GUI_TEXTURED, DISC, x, y, u, v, r, r, 16, 16, 32, 32, c);
    }

    void framed(int x, int y, int w, int h, int r, int c, int edge) {
        round(x, y, w, h, r, edge);
        round(x + 1, y + 1, w - 2, h - 2, r - 1, c);
    }

    private Style style(String name) {
        return FONTS.computeIfAbsent(name + "_" + Math.clamp(pixels, 1, 4), k ->
                Style.EMPTY.withFont(new FontDescription.Resource(Identifier.fromNamespaceAndPath("rexclient", k))));
    }

    private Component styled(String s, String name) { return Component.literal(s).withStyle(style(name)); }

    int width(String s, String name) { return font.width(styled(s, name)); }

    /** Draws text centred vertically on cy. Names: text, bold, small, head. */
    int text(String s, int x, int cy, String name, int c) {
        c = tint(c);
        Component t = styled(s, name);
        int up = name.equals("head") ? 2 : 4;
        if (c >>> 24 > 3) g.drawString(font, t, x, cy - up, c, false);
        return font.width(t);
    }

    void centre(String s, int cx, int cy, String name, int c) { text(s, cx - width(s, name) / 2, cy, name, c); }

    String fit(String s, int max, String name) {
        if (width(s, name) <= max) return s;
        int n = s.length();
        while (n > 0 && width(s.substring(0, n) + "...", name) > max) n--;
        return s.substring(0, n).stripTrailing() + "...";
    }

    void icon(String glyph, int cx, int cy, int c) {
        c = tint(c);
        if (c >>> 24 > 3) g.drawString(font, styled(glyph, "icon"), cx - 6, cy - 1, c, false);
    }

    List<String> wrap(String s, int max, String name) {
        List<String> out = new ArrayList<>();
        String line = "";
        for (String word : s.split(" ")) {
            String next = line.isEmpty() ? word : line + " " + word;
            if (!line.isEmpty() && width(next, name) > max) {
                out.add(line);
                next = word;
            }
            line = next;
        }
        if (!line.isEmpty()) out.add(line);
        return out;
    }

    void clip(int x, int y, int w, int h) { g.enableScissor(x, y, x + w, y + h); }
    void unclip() { g.disableScissor(); }

    /** The REX wordmark, drawn as pixels like in the launcher. */
    void wordmark(int x, int y, int u, int c) {
        int[][] letters = {{0x7F, 0x09, 0x19, 0x29, 0x46}, {0x7F, 0x49, 0x49, 0x49, 0x41}, {0x63, 0x14, 0x08, 0x14, 0x63}};
        for (int n = 0; n < 3; n++)
            for (int col = 0; col < 5; col++)
                for (int row = 0; row < 7; row++)
                    if ((letters[n][col] >> row & 1) == 1) fill(x + (n * 6 + col) * u, y + row * u, u, u, c);
    }
}
