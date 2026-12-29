package dev.rex.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;
import java.util.ArrayList;
import java.util.List;

/**
 * Base for Rex screens. Drawing a control also registers its click area for that frame, so what you see and what
 * you can click are always the same thing.
 */
abstract class RexScreen extends Screen {
    protected interface Press { void run(int button); }
    protected interface Slide { void set(float part); }

    private record Hit(int x, int y, int w, int h, int cx, int cy, int cw, int ch, Press press, Slide slide) {
        boolean in(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h && mx >= cx && mx < cx + cw && my >= cy && my < cy + ch;
        }
    }

    /** A one-line text box. */
    static final class Field {
        final String hint;
        final int max;
        String value = "";
        int caret;
        Runnable enter = () -> { };

        Field(String hint, int max) {
            this.hint = hint;
            this.max = max;
        }

        void set(String s) {
            value = s;
            caret = s.length();
        }

        void insert(String s) {
            s = s.replaceAll("[\\p{Cntrl}\u00a7]", "");
            s = s.substring(0, Math.min(s.length(), max - value.length()));
            value = value.substring(0, caret) + s + value.substring(caret);
            caret += s.length();
        }
    }

    private final List<Hit> hits = new ArrayList<>(), drawing = new ArrayList<>();
    private int[] clip = {0, 0, 1 << 20, 1 << 20};
    private Hit dragging;
    protected Field typing;
    protected Ui ui;
    protected double mx, my;
    protected long openedAt = System.currentTimeMillis();
    private String tip;

    protected RexScreen(String title) { super(Component.literal(title)); }

    protected abstract void paint();

    @Override
    public void renderBackground(GuiGraphics g, int x, int y, float delta) {
        if (minecraft.level == null) renderPanorama(g, delta);
        if (RexSettings.blur) renderBlurredBackground(g);
        g.fill(0, 0, width, height, Ui.withAlpha(0xFF08090B, 0.55f * opening()));
    }

    /** 0 to 1 while the screen opens. */
    protected float opening() {
        float t = Math.min(1, (System.currentTimeMillis() - openedAt) / 140f);
        return 1 - (1 - t) * (1 - t);
    }

    @Override
    public void render(GuiGraphics g, int x, int y, float delta) {
        ui = Ui.menu(g);
        // Unrounded mouse position, because our units are finer than Minecraft's.
        var w = minecraft.getWindow();
        mx = minecraft.mouseHandler.xpos() * w.getWidth() / Math.max(1, w.getScreenWidth()) / ui.pixels;
        my = minecraft.mouseHandler.ypos() * w.getHeight() / Math.max(1, w.getScreenHeight()) / ui.pixels;
        Ui.tickFades();
        drawing.clear();
        tip = null;
        clip = new int[]{0, 0, 1 << 20, 1 << 20};
        ui.begin();
        ui.alpha = opening();
        paint();
        if (tip != null) {
            g.nextStratum();
            int tw = ui.width(tip, "small") + 12;
            int tx = Math.clamp((int) mx - tw / 2, 2, Math.max(2, ui.width - tw - 2)), ty = (int) my + 14;
            if (ty + 15 > ui.height) ty = (int) my - 19;
            ui.round(tx, ty, tw, 15, 4, 0xFFF0F1EF);
            ui.text(tip, tx + 6, ty + 7, "small", 0xFF141517);
        }
        ui.end();
        hits.clear();
        hits.addAll(drawing);
    }

    protected boolean hover(int x, int y, int w, int h) {
        return new Hit(x, y, w, h, clip[0], clip[1], clip[2], clip[3], null, null).in(mx, my);
    }

    protected void area(int x, int y, int w, int h, Press press) {
        drawing.add(new Hit(x, y, w, h, clip[0], clip[1], clip[2], clip[3], press, null));
    }

    protected void clipped(int x, int y, int w, int h, Runnable body) {
        int[] old = clip;
        clip = new int[]{x, y, w, h};
        ui.clip(x, y, w, h);
        body.run();
        ui.unclip();
        clip = old;
    }

    protected void tooltip(int x, int y, int w, int h, String s) { if (hover(x, y, w, h)) tip = s; }

    protected int buttonWidth(String icon, String s) { return ui.width(s, "bold") + (icon == null ? 20 : 34); }

    /** kind: 0 accent, 1 plain, 2 red. */
    protected void button(int x, int y, int w, String icon, String s, int kind, Runnable act) {
        boolean over = hover(x, y, w, 20);
        float h = Ui.fade("b" + x + "," + y + s, over);
        int back = kind == 0 ? Ui.mix(Theme.accent(), 0xFFFFFFFF, h * .18f) : kind == 1 ? Ui.mix(0xFF2C2F34, 0xFF3A3E45, h) : Ui.mix(0xFF3A2324, 0xFF532C2D, h);
        int front = kind == 0 ? Ui.on(Theme.accent()) : kind == 1 ? Ui.TEXT : Ui.RED;
        ui.round(x, y, w, 20, 5, back);
        int tx = x + (w - ui.width(s, "bold") - (icon == null ? 0 : 15)) / 2;
        if (icon != null) {
            ui.icon(icon, tx + 5, y + 10, front);
            tx += 15;
        }
        ui.text(s, tx, y + 10, "bold", front);
        area(x, y, w, 20, b -> act.run());
    }

    protected void iconButton(int x, int y, String icon, String hint, int color, Runnable act) {
        float h = Ui.fade("i" + x + "," + y + icon, hover(x, y, 20, 20));
        if (h > 0) ui.round(x, y, 20, 20, 5, Ui.withAlpha(0xFF3A3E45, h));
        ui.icon(icon, x + 10, y + 10, Ui.mix(color, Ui.TEXT, h));
        tooltip(x, y, 20, 20, hint);
        area(x, y, 20, 20, b -> act.run());
    }

    protected void toggle(int x, int y, String id, boolean on, Runnable act) {
        float t = Ui.fade("t" + id, on);
        ui.round(x, y, 24, 14, 7, Ui.mix(0xFF45494F, Theme.accent(), t));
        ui.round(x + 2 + Math.round(10 * t), y + 2, 10, 10, 5, Ui.mix(0xFFF0F1EF, Ui.on(Theme.accent()), t));
        if (act != null) area(x - 4, y - 4, 32, 22, b -> act.run());
    }

    protected void slider(int x, int y, int w, float part, Slide set) {
        part = Math.clamp(part, 0f, 1f);
        int k = Math.round((w - 10) * part);
        ui.round(x, y + 4, w, 4, 2, 0xFF3A3E45);
        ui.round(x, y + 4, k + 5, 4, 2, Theme.accent());
        ui.round(x + k, y + 1, 10, 10, 5, 0xFFFFFFFF);
        drawing.add(new Hit(x - 4, y - 4, w + 8, 20, clip[0], clip[1], clip[2], clip[3], null, p -> set.set(p)));
    }

    protected void field(Field f, int x, int y, int w, String icon) {
        boolean on = typing == f;
        ui.framed(x, y, w, 20, 5, Ui.WELL, on ? Theme.accent() : Ui.LINE);
        int tx = x + 8;
        if (icon != null) {
            ui.icon(icon, x + 12, y + 10, Ui.DIM);
            tx += 14;
        }
        int room = x + w - 6 - tx, left = tx;
        ui.clip(tx - 1, y, room + 2, 20);
        if (f.value.isEmpty() && !on) ui.text(ui.fit(f.hint, room, "text"), tx, y + 10, "text", Ui.DIM);
        else {
            int cw = ui.width(f.value.substring(0, f.caret), "text");
            if (cw > room - 2) left -= cw - room + 2;
            ui.text(f.value, left, y + 10, "text", Ui.TEXT);
            if (on && System.currentTimeMillis() / 500 % 2 == 0) ui.fill(left + cw, y + 5, 1, 10, Ui.TEXT);
        }
        ui.unclip();
        area(x, y, w, 20, b -> {
            typing = f;
            f.caret = f.value.length();
            if (b == 1) f.set("");
        });
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean doubled) {
        double x = e.x() / Ui.menuScale(), y = e.y() / Ui.menuScale();
        typing = null;
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (!h.in(x, y)) continue;
            if (h.slide != null) {
                dragging = h;
                h.slide.set(part(h, x));
            } else {
                if (h.press != null) {
                    if (RexSettings.clicks && typing == null) Theme.click();
                    h.press.run(e.button());
                }
            }
            return true;
        }
        return false;
    }

    private static float part(Hit h, double x) { return Math.clamp((float) ((x - h.x - 9) / (h.w - 18)), 0f, 1f); }

    @Override
    public boolean mouseDragged(MouseButtonEvent e, double dx, double dy) {
        if (dragging == null) return false;
        dragging.slide.set(part(dragging, e.x() / Ui.menuScale()));
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent e) {
        if (dragging != null) Config.save();
        dragging = null;
        return true;
    }

    @Override
    public boolean charTyped(CharacterEvent e) {
        if (typing == null || !e.isAllowedChatCharacter()) return false;
        typing.insert(e.codepointAsString());
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent e) {
        Field f = typing;
        if (f != null) {
            boolean ctrl = (e.modifiers() & GLFW.GLFW_MOD_CONTROL) != 0;
            switch (e.key()) {
                case GLFW.GLFW_KEY_ESCAPE -> typing = null;
                case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> f.enter.run();
                case GLFW.GLFW_KEY_BACKSPACE -> {
                    int from = ctrl ? 0 : Math.max(0, f.caret - 1);
                    f.value = f.value.substring(0, from) + f.value.substring(f.caret);
                    f.caret = from;
                }
                case GLFW.GLFW_KEY_DELETE -> {
                    if (f.caret < f.value.length()) f.value = f.value.substring(0, f.caret) + f.value.substring(f.caret + 1);
                }
                case GLFW.GLFW_KEY_LEFT -> f.caret = Math.max(0, f.caret - 1);
                case GLFW.GLFW_KEY_RIGHT -> f.caret = Math.min(f.value.length(), f.caret + 1);
                case GLFW.GLFW_KEY_HOME -> f.caret = 0;
                case GLFW.GLFW_KEY_END -> f.caret = f.value.length();
                case GLFW.GLFW_KEY_V -> { if (ctrl) f.insert(minecraft.keyboardHandler.getClipboard()); }
                default -> { }
            }
            return true;
        }
        if (RexClient.isMenuKey(e)) {
            onClose();
            return true;
        }
        return super.keyPressed(e);
    }

    @Override
    public void removed() { Config.save(); }

    @Override
    public boolean isPauseScreen() { return false; }
}
