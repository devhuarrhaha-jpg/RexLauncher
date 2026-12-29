package dev.rex.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import org.lwjgl.glfw.GLFW;
import java.util.ArrayList;
import java.util.List;

/** Drag HUD items around, scroll to resize them. They snap to the screen and to each other. */
public class HudEditor extends RexScreen {
    private final Screen back;
    private HudItem held, picked;
    private double grabX, grabY;
    private int guideX = -1, guideY = -1;

    public HudEditor(Screen back) { this(back, null); }

    HudEditor(Screen back, HudItem picked) {
        super("Move HUD");
        this.back = back;
        this.picked = picked;
    }

    @Override
    public void renderBackground(GuiGraphics g, int x, int y, float delta) {
        if (minecraft.level == null) renderPanorama(g, delta);
        g.fill(0, 0, width, height, Ui.withAlpha(0xFF08090B, 0.45f * opening()));
    }

    @Override
    public void render(GuiGraphics g, int x, int y, float delta) {
        HudItem.renderAll(g, minecraft, true);
        for (HudItem i : HudItem.ALL.values()) {
            if (i.w == 0) continue;
            boolean over = i == held || held == null && i == at(x, y);
            int c = i == picked ? Theme.accent() : over ? 0xFFFFFFFF : 0x50FFFFFF;
            g.fill(i.x - 1, i.y - 1, i.right() + 1, i.y, c);
            g.fill(i.x - 1, i.bottom(), i.right() + 1, i.bottom() + 1, c);
            g.fill(i.x - 1, i.y, i.x, i.bottom(), c);
            g.fill(i.right(), i.y, i.right() + 1, i.bottom(), c);
        }
        if (guideX >= 0) g.fill(guideX, 0, guideX + 1, height, Theme.accent());
        if (guideY >= 0) g.fill(0, guideY, width, guideY + 1, Theme.accent());
        g.nextStratum();
        super.render(g, x, y, delta);
    }

    @Override
    protected void paint() {
        int w = 372, h = 58, x = (ui.width - w) / 2, y = (ui.height - h) / 2;
        // Stay out of the way: hide while dragging, and only sit in the middle where the HUD isn't.
        if (held != null) return;
        ui.framed(x, y, w, h, 8, Ui.BG, Ui.LINE);
        if (picked == null) {
            ui.text("Move your HUD", x + 14, y + 17, "bold", Ui.TEXT);
            ui.text("Drag to move, scroll to resize, right-click to reset.", x + 14, y + 39, "small", Ui.DIM);
        } else {
            ui.text(picked.module.label, x + 14, y + 17, "bold", Ui.TEXT);
            ui.text("Size " + Math.round(picked.scale * 100) + "%", x + 14, y + 39, "small", Ui.DIM);
            slider(x + 72, y + 33, 104, (picked.scale - .5f) / 2.5f, p -> resize(picked, .5f + p * 2.5f));
        }
        button(x + w - 74, y + 8, 62, null, "Done", 0, this::onClose);
        button(x + w - 158, y + 8, 78, null, "Reset all", 1, () -> {
            HudItem.ALL.values().forEach(HudItem::reset);
            HudItem.flowX = HudItem.flowY = 4;
            picked = null;
        });
        if (picked != null) {
            ui.text("Background", x + w - 100, y + 39, "small", Ui.DIM);
            toggle(x + w - 38, y + 32, "hudbg", picked.background, () -> picked.background = !picked.background);
        }
        area(x, y, w, 7, b -> { });
    }

    private HudItem at(double x, double y) {
        HudItem best = null;
        for (HudItem i : HudItem.ALL.values())
            if (i.w > 0 && x >= i.x - 1 && x <= i.right() && y >= i.y - 1 && y <= i.bottom()
                    && (best == null || i.w * i.h < best.w * best.h)) best = i;
        return best;
    }

    private void resize(HudItem i, float s) {
        int cx = i.x + i.w / 2, cy = i.y + i.h / 2;
        float next = Math.round(Math.clamp(s, .5f, 3f) * 20) / 20f;
        i.w = Math.round(i.w / i.scale * next);
        i.h = Math.round(i.h / i.scale * next);
        i.scale = next;
        if (i.placed) i.moveTo(cx - i.w / 2, cy - i.h / 2, width, height);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean doubled) {
        if (super.mouseClicked(e, doubled)) return true;
        picked = at(e.x(), e.y());
        if (picked == null) return true;
        if (e.button() == 1) {
            picked.reset();
            return true;
        }
        held = picked;
        grabX = e.x() - held.x;
        grabY = e.y() - held.y;
        return true;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent e, double dx, double dy) {
        if (held == null) return super.mouseDragged(e, dx, dy);
        int x = (int) Math.round(e.x() - grabX), y = (int) Math.round(e.y() - grabY);
        guideX = guideY = -1;
        if ((e.modifiers() & GLFW.GLFW_MOD_SHIFT) == 0) { // hold Shift to move freely
            List<int[]> xs = new ArrayList<>(List.of(new int[]{4, 4}, new int[]{width / 2, width / 2}, new int[]{width - 4, width - 4}));
            List<int[]> ys = new ArrayList<>(List.of(new int[]{4, 4}, new int[]{height / 2, height / 2}, new int[]{height - 4, height - 4}));
            for (HudItem i : HudItem.ALL.values()) {
                if (i == held || i.w == 0) continue;
                xs.add(new int[]{i.x, i.x});
                xs.add(new int[]{i.right(), i.right()});
                ys.add(new int[]{i.y, i.y});
                ys.add(new int[]{i.bottom(), i.bottom()});
                ys.add(new int[]{i.bottom() + 2, i.bottom() + 1}); // stack neatly below
                ys.add(new int[]{i.y - 2, i.y - 2});               // or above
            }
            int[] sx = snap(x, held.w, xs), sy = snap(y, held.h, ys);
            x = sx[0];
            guideX = sx[1];
            y = sy[0];
            guideY = sy[1];
        }
        held.moveTo(x, y, width, height);
        return true;
    }

    /** Finds the closest line within 4 units of either edge or the middle. Returns the new position and the line. */
    private static int[] snap(int at, int size, List<int[]> lines) {
        int best = 5, pos = at, guide = -1;
        for (int[] l : lines)
            for (int part : new int[]{0, size / 2, size}) {
                int d = Math.abs(at + part - l[0]);
                if (d < best) {
                    best = d;
                    pos = l[0] - part;
                    guide = l[1];
                }
            }
        return new int[]{pos, guide};
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent e) {
        held = null;
        guideX = guideY = -1;
        return super.mouseReleased(e);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double sideways, double amount) {
        HudItem i = held != null ? held : at(x, y);
        if (i == null) return false;
        picked = i;
        resize(i, i.scale + (float) Math.signum(amount) * .1f);
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent e) {
        int dx = e.key() == GLFW.GLFW_KEY_LEFT ? -1 : e.key() == GLFW.GLFW_KEY_RIGHT ? 1 : 0;
        int dy = e.key() == GLFW.GLFW_KEY_UP ? -1 : e.key() == GLFW.GLFW_KEY_DOWN ? 1 : 0;
        if (picked != null && dx + dy != 0) {
            picked.moveTo(picked.x + dx, picked.y + dy, width, height);
            return true;
        }
        return super.keyPressed(e);
    }

    @Override
    public void onClose() { minecraft.setScreen(back); }
}
