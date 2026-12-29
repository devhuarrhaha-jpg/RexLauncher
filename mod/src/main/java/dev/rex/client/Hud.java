package dev.rex.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import org.lwjgl.glfw.GLFW;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/** Counts clicks and frames, and draws everything on the game screen. */
final class Hud {
    private static final ArrayDeque<Long> LEFT = new ArrayDeque<>(), RIGHT = new ArrayDeque<>();
    static final ArrayDeque<Integer> FPS = new ArrayDeque<>();
    private static final List<Notice> NOTICES = new ArrayList<>();
    private static boolean wasLeft, wasRight;
    private static long graphAt;

    private record Notice(String text, int color) { }

    static int leftCps() { return LEFT.size(); }
    static int rightCps() { return RIGHT.size(); }

    /** Adds a short message under the crosshair for this frame. */
    static void notice(String s, int color) { NOTICES.add(new Notice(s, color)); }

    static void render(GuiGraphics g) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.options.hideGui) return;
        countClicks(mc);
        if (mc.screen == null) Ui.tickFades();
        // The editor draws the HUD itself, and F3 needs the space.
        if (mc.screen instanceof HudEditor || mc.getDebugOverlay().showDebugScreen()) return;

        NOTICES.clear();
        Ui ui = Ui.hud(g);
        Alerts.render(ui, mc);
        Stats.render(ui, mc);
        HudItem.renderAll(g, mc, false);
        Fun.render(ui, mc);
        if (!(mc.screen instanceof Phone)) Social.drawNotes(ui);
        String test = Boost.banner();
        if (test != null) pill(ui, test, 24, 0xFFFFFFFF);
        int y = ui.height / 2 + 16;
        for (Notice n : NOTICES) {
            pill(ui, n.text, y, n.color);
            y += 15;
        }
    }

    /** A centred line of text on a dark backing. */
    static void pill(Ui ui, String s, int y, int color) {
        int w = RexSettings.smoothHud ? ui.width(s, "bold") : ui.font.width(s);
        ui.round((ui.width - w) / 2 - 5, y, w + 10, 13, 4, 0xA00B0C0E);
        HudItem.line(ui, s, (ui.width - w) / 2, y + 3, color);
    }

    private static void countClicks(Minecraft mc) {
        long window = mc.getWindow().handle(), now = System.currentTimeMillis();
        boolean l = GLFW.glfwGetMouseButton(window, 0) == GLFW.GLFW_PRESS, r = GLFW.glfwGetMouseButton(window, 1) == GLFW.GLFW_PRESS;
        if (mc.screen == null) {
            if (l && !wasLeft) LEFT.add(now);
            if (r && !wasRight) RIGHT.add(now);
        }
        wasLeft = l;
        wasRight = r;
        LEFT.removeIf(t -> now - t > 1000);
        RIGHT.removeIf(t -> now - t > 1000);
        if (!Module.FPSGRAPH.on) FPS.clear();
        else if (now - graphAt > 250) { // four samples a second, twelve seconds of history
            graphAt = now;
            FPS.addLast(Fun.fps(mc));
            while (FPS.size() > 48) FPS.removeFirst();
        }
    }
}
