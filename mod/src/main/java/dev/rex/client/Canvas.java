package dev.rex.client;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/** A small pixel picture that is painted in code and shown as one texture. */
final class Canvas {
    private static final Map<String, Canvas> ALL = new HashMap<>();

    final int w, h;
    private final int[] px;
    private final DynamicTexture texture;
    private final Identifier id;

    private Canvas(String name, int w, int h) {
        this.w = w;
        this.h = h;
        px = new int[w * h];
        texture = new DynamicTexture(() -> "Rex " + name, w, h, false);
        id = Identifier.fromNamespaceAndPath("rexclient", "canvas/" + name);
        Minecraft.getInstance().getTextureManager().register(id, texture);
    }

    static Canvas get(String name, int w, int h) { return ALL.computeIfAbsent(name, k -> new Canvas(name, w, h)); }

    void clear(int c) { Arrays.fill(px, c | 0xFF000000); }

    void fill(double x, double y, double fw, double fh, int c) {
        int x0 = Math.max(0, (int) Math.floor(x)), y0 = Math.max(0, (int) Math.floor(y));
        int x1 = Math.min(w, (int) Math.floor(x + fw)), y1 = Math.min(h, (int) Math.floor(y + fh));
        for (int j = y0; j < y1; j++) for (int i = x0; i < x1; i++) px[j * w + i] = c | 0xFF000000;
    }

    void blend(double x, double y, double fw, double fh, int c, float a) {
        int x0 = Math.max(0, (int) x), y0 = Math.max(0, (int) y), x1 = Math.min(w, (int) (x + fw)), y1 = Math.min(h, (int) (y + fh));
        for (int j = y0; j < y1; j++) for (int i = x0; i < x1; i++) px[j * w + i] = Ui.mix(px[j * w + i], c | 0xFF000000, a);
    }

    void disc(double cx, double cy, double r, int c) {
        for (int j = (int) Math.max(0, cy - r); j <= Math.min(h - 1, cy + r); j++)
            for (int i = (int) Math.max(0, cx - r); i <= Math.min(w - 1, cx + r); i++)
                if ((i + .5 - cx) * (i + .5 - cx) + (j + .5 - cy) * (j + .5 - cy) <= r * r) px[j * w + i] = c | 0xFF000000;
    }

    /** Sky colour from top to bottom of a region. */
    void sky(int y0, int y1, int top, int low) {
        for (int j = Math.max(0, y0); j < Math.min(h, y1); j++) fill(0, j, w, 1, Ui.mix(top | 0xFF000000, low | 0xFF000000, (j - y0) / (float) (y1 - y0)));
    }

    /** Draws rows of characters. Each character looks up a colour in key; a space is see-through. */
    void sprite(double x, double y, int s, boolean flip, String key, int[] colors, String... rows) {
        for (int j = 0; j < rows.length; j++)
            for (int i = 0; i < rows[j].length(); i++) {
                int k = key.indexOf(rows[j].charAt(flip ? rows[j].length() - 1 - i : i));
                if (k >= 0) fill(x + i * s, y + j * s, s, s, colors[k]);
            }
    }

    void draw(Ui ui, int x, int y, int dw, int dh) {
        upload();
        show(ui, x, y, dw, dh);
    }

    /** Sends the picture to the graphics card. */
    void upload() {
        NativeImage img = texture.getPixels();
        if (img == null) return;
        for (int j = 0; j < h; j++) for (int i = 0; i < w; i++) img.setPixel(i, j, px[j * w + i]);
        texture.upload();
    }

    Identifier id() { return id; }

    /** Draws what was painted last, without painting again. */
    void show(Ui ui, int x, int y, int dw, int dh) {
        ui.g.blit(RenderPipelines.GUI_TEXTURED, id, x, y, 0, 0, dw, dh, w, h, w, h, Ui.withAlpha(0xFFFFFFFF, ui.alpha));
    }
}
