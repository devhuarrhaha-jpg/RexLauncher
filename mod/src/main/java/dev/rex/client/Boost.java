package dev.rex.client;

import com.mojang.blaze3d.buffers.GpuFence;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.opengl.GL11;
import java.util.ArrayDeque;

/**
 * Ultra Boost: removes work the renderer repeats for nothing. The mixins ask this class whether to step in.
 * <p>
 * The biggest win is GPU fences. Minecraft creates and deletes one per buffer per frame, and each costs a trip
 * through the graphics driver. One fence per frame gives the same guarantee for all of them.
 */
public final class Boost {
    /** Set by the benchmark to switch single parts off. */
    static boolean fences = true, sprites = true, hud = true, far = true;
    /** While the benchmark compares, this overrides the module switch. */
    static Boolean forced;

    private Boost() { }

    static boolean on() { return forced != null ? forced : Module.BOOST.on; }

    // One fence per frame, shared by every ring buffer.

    private record Fence(long frame, GpuFence fence) { }

    private static final ArrayDeque<Fence> FENCES = new ArrayDeque<>();
    private static long frame = 1, finished;

    public static boolean shareFences() { return on() && fences; }
    public static long frame() { return frame; }

    /** Marks the end of a frame. Everything the frame used is covered by its fence. */
    public static void endFrame() {
        if (shareFences()) FENCES.add(new Fence(frame, RenderSystem.getDevice().createCommandEncoder().createFence()));
        frame++;
        while (FENCES.size() > 4) {
            Fence oldest = FENCES.peek();
            if (!oldest.fence.awaitCompletion(0)) break;
            retire();
        }
    }

    private static void retire() {
        Fence f = FENCES.poll();
        f.fence.close();
        finished = f.frame;
    }

    /** Waits until the graphics card is done with everything up to and including this frame. */
    public static void await(long f) {
        if (f <= finished) return;
        while (!FENCES.isEmpty() && FENCES.peek().frame <= f) {
            FENCES.peek().fence.awaitCompletion(Long.MAX_VALUE);
            retire();
        }
        if (f <= finished) return;
        // Used earlier in this very frame, or before sharing was switched on: wait for all work so far.
        GpuFence now = RenderSystem.getDevice().createCommandEncoder().createFence();
        GL11.glFlush();
        now.awaitCompletion(Long.MAX_VALUE);
        now.close();
    }

    // Sodium marks animated textures as visible on every frame, but they only advance once per game tick.

    private static long tick, scanned = -1;

    static void clientTick() { tick++; }

    public static boolean skipSpriteScan() {
        if (!on() || !sprites) return false;
        if (scanned == tick) return true;
        scanned = tick;
        return false;
    }

    // The HUD is built 60 times a second and redrawn from the finished result in between.

    private static boolean reuse, held;
    private static long builtAt;
    private static int look;

    /** Called before anything is drawn, to decide whether this frame can show the last HUD again. */
    public static void beginFrame() {
        Minecraft mc = Minecraft.getInstance();
        boolean may = on() && hud && mc.level != null && mc.screen == null && mc.getOverlay() == null;
        var w = mc.getWindow();
        int now = w.getWidth() * 31 + w.getHeight() * 7 + w.getGuiScale() * 100003 + (mc.options.hideGui ? 1 : 0)
                + (mc.getDebugOverlay().showDebugScreen() ? 2 : 0) + mc.options.getCameraType().ordinal() * 4;
        long rate = 1_000_000_000L / (mc.getDebugOverlay().showDebugScreen() ? 30 : RexSettings.hudRate);
        long t = System.nanoTime();
        reuse = may && held && now == look && t - builtAt < rate;
        if (!reuse) {
            look = now;
            builtAt = t;
        }
        caching = may;
    }

    private static boolean caching;

    public static boolean reuseHud() { return reuse; }
    public static boolean cachingHud() { return caching; }
    public static boolean held() { return held; }
    public static void setHeld(boolean h) { held = h; }

    // Small things far away: too tiny to see, still full price to draw.

    public static boolean tooFar(Entity e, double x, double y, double z) {
        if (!on() || !far) return false;
        double most;
        if (e instanceof ItemEntity || e instanceof ExperienceOrb || e instanceof Projectile) most = 40;
        else if (e instanceof HangingEntity) most = 48;
        else if (e instanceof ArmorStand) most = 64;
        else return false;
        most *= RexSettings.farScale;
        return e.distanceToSqr(x, y, z) > most * most && !e.isCurrentlyGlowing();
    }

    public static boolean dropParticle(double x, double y, double z) {
        if (!on() || !far) return false;
        Minecraft mc = Minecraft.getInstance();
        Vec3 eye = mc.gameRenderer.getMainCamera().position();
        double most = 32 * RexSettings.farScale;
        return eye.distanceToSqr(x, y, z) > most * most;
    }

    // A fair test: alternates off and on while you stand still, and compares the real frame counts.

    private static final int ROUNDS = 6;
    private static final double SECONDS = 1.5;
    private static int round = -1;
    private static long phaseAt, counted;
    private static final double[] sum = new double[2], frames = new double[2];
    static String result = "";
    private static boolean oldVsync;
    private static int oldLimit;
    private static long resultAt;

    static boolean testing() { return round >= 0; }

    static void startTest() {
        var o = Minecraft.getInstance().options;
        if (round < 0) { // a frame cap would hide the difference
            oldVsync = o.enableVsync().get();
            oldLimit = o.framerateLimit().get();
        }
        o.enableVsync().set(false);
        o.framerateLimit().set(260);
        round = 0;
        phaseAt = 0;
        sum[0] = sum[1] = frames[0] = frames[1] = 0;
        forced = false;
    }

    /** Called once per real frame. */
    public static void countFrame() {
        if (round < 0) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            stopTest();
            return;
        }
        long now = System.nanoTime();
        if (phaseAt == 0) {
            phaseAt = now;
            counted = 0;
            return;
        }
        double t = (now - phaseAt) / 1e9;
        if (t > .3) { // let the switch settle first
            if (counted++ == 0) sum[round % 2] -= t;
            if (t >= SECONDS) {
                sum[round % 2] += t;
                frames[round % 2] += counted - 1;
                round++;
                phaseAt = 0;
                forced = round % 2 == 1;
                if (round == ROUNDS * 2) {
                    double off = frames[0] / sum[0], with = frames[1] / sum[1];
                    result = String.format("Off %.0f FPS, on %.0f FPS (%+.0f%%)", off, with, (with / off - 1) * 100);
                    resultAt = System.currentTimeMillis();
                    stopTest();
                }
            }
        }
    }

    private static void stopTest() {
        round = -1;
        forced = null;
        var o = Minecraft.getInstance().options;
        o.enableVsync().set(oldVsync);
        o.framerateLimit().set(oldLimit);
    }

    static String banner() {
        if (round >= 0) return "Testing Ultra Boost, stand still " + (100 * round / (ROUNDS * 2)) + "%";
        return !result.isEmpty() && System.currentTimeMillis() - resultAt < 12000 ? "Ultra Boost: " + result : null;
    }
}
