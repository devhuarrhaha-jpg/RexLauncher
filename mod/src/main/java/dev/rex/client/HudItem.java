package dev.rex.client;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** One piece of the HUD. Each can be moved, resized and given a background on its own. */
final class HudItem {
    static final Map<Module, HudItem> ALL = new EnumMap<>(Module.class);
    static int flowX = 4, flowY = 4; // where the column of unmoved text starts

    final Module module;
    /** Which edge the position counts from: 0 left or top, 1 centre, 2 right or bottom. dx and dy point inwards. */
    int ax, ay, dx, dy;
    float scale = 1;
    boolean placed, background = true;
    /** Where it was last drawn, in GUI units. */
    int x, y, w, h;
    private float shownHp;
    private Object lastTarget;

    static {
        for (Module m : Module.values())
            if (m.isHud()) ALL.put(m, new HudItem(m));
    }

    private HudItem(Module module) {
        this.module = module;
        reset();
    }

    boolean text() { return module.info != null || module.simpleText(); }

    void reset() {
        scale = 1;
        placed = !text();
        background = true;
        switch (module) {
            case KEYSTROKES -> spot(2, 2, 4, 4);
            case ARMOR -> spot(2, 1, 4, 0);
            case POTIONS -> spot(2, 0, 4, 30); // below Minecraft's own effect icons
            case TARGET -> spot(1, 0, 0, 24);
            case DIRBAR -> spot(1, 0, 0, 4);
            case FPSGRAPH -> spot(2, 0, 4, 60);
            default -> spot(0, 0, 0, 0);
        }
    }

    private void spot(int ax, int ay, int dx, int dy) {
        this.ax = ax;
        this.ay = ay;
        this.dx = dx;
        this.dy = dy;
    }

    int right() { return x + w; }
    int bottom() { return y + h; }

    /** Pins the item with its top left corner here, counting from whichever edge is closest. */
    void moveTo(int nx, int ny, int sw, int sh) {
        nx = Math.clamp(nx, 0, Math.max(0, sw - w));
        ny = Math.clamp(ny, 0, Math.max(0, sh - h));
        int mx = nx + w / 2, my = ny + h / 2;
        ax = mx < sw * 2 / 5 ? 0 : mx > sw * 3 / 5 ? 2 : 1;
        ay = my < sh * 2 / 5 ? 0 : my > sh * 3 / 5 ? 2 : 1;
        dx = ax == 0 ? nx : ax == 2 ? sw - w - nx : nx - (sw - w) / 2;
        dy = ay == 0 ? ny : ay == 2 ? sh - h - ny : ny - (sh - h) / 2;
        placed = true;
        x = nx;
        y = ny;
    }

    void settle(int sw, int sh) {
        x = ax == 0 ? dx : ax == 2 ? sw - w - dx : (sw - w) / 2 + dx;
        y = ay == 0 ? dy : ay == 2 ? sh - h - dy : (sh - h) / 2 + dy;
        x = Math.clamp(x, 0, Math.max(0, sw - w));
        y = Math.clamp(y, 0, Math.max(0, sh - h));
    }

    /** Lays out and draws every item that is on. In the editor, items with nothing to show use sample data. */
    static void renderAll(GuiGraphics g, Minecraft mc, boolean sample) {
        Ui ui = Ui.hud(g);
        int fx = flowX, fy = flowY, widest = 0;
        for (HudItem i : ALL.values()) {
            i.w = i.h = 0;
            if (!i.module.on) continue;
            int[] size = i.size(ui, mc, sample);
            if (size == null) continue;
            i.w = Math.round(size[0] * i.scale);
            i.h = Math.round(size[1] * i.scale);
            if (i.placed) i.settle(ui.width, ui.height);
            else {
                if (fy + i.h > ui.height - 50 && fy > flowY) {
                    fx += widest + 3;
                    fy = flowY;
                    widest = 0;
                }
                i.x = fx;
                i.y = fy;
                fy += i.h + 2;
                widest = Math.max(widest, i.w);
            }
            g.pose().pushMatrix();
            g.pose().translate((float) i.x, (float) i.y);
            g.pose().scale(i.scale, i.scale);
            i.draw(ui, mc, sample, size[0], size[1]);
            g.pose().popMatrix();
        }
    }

    private static int back() { return RexSettings.hudOpacity << 24 | 0x0B0C0E; }

    private boolean boxed() { return background && Module.BACKGROUND.on; }

    private String value(Minecraft mc, boolean sample) {
        String s = null;
        try {
            if (mc.player != null && mc.level != null) s = module.text(mc);
        } catch (RuntimeException ignored) { } // a value that isn't ready yet must never break the HUD
        return s == null && sample ? module.sample() : s;
    }

    private static int textWidth(Ui ui, String s) { return RexSettings.smoothHud ? ui.width(s, "bold") : ui.font.width(s); }

    /** Draws on a 9 pixel high line and returns the width. */
    static int line(Ui ui, String s, int x, int y, int c) {
        if (RexSettings.smoothHud) return ui.text(s, x, y + 4, "bold", c);
        ui.g.drawString(ui.font, s, x, y, c);
        return ui.font.width(s);
    }

    static int accent(int offset) {
        if (!Module.CHROMA.on) return Theme.accent();
        float period = RexSettings.chromaSeconds * 1000;
        return java.awt.Color.HSBtoRGB(System.currentTimeMillis() % (long) period / period + offset / 400f, 0.6f, 1f);
    }

    private int[] size(Ui ui, Minecraft mc, boolean sample) {
        if (text()) {
            String s = value(mc, sample);
            return s == null ? null : new int[]{textWidth(ui, s.replace(": ", " ")) + 8, 13};
        }
        return switch (module) {
            case KEYSTROKES -> new int[]{64, 82};
            case ARMOR -> {
                int n = armor(mc, sample).size();
                yield n == 0 ? null : new int[]{46, n * 18 + 4};
            }
            case POTIONS -> {
                List<String> l = potions(mc, sample);
                int wide = 0;
                for (String s : l) wide = Math.max(wide, textWidth(ui, s));
                yield l.isEmpty() ? null : new int[]{wide + 8, l.size() * 11 + 4};
            }
            case TARGET -> target(mc) != null || sample ? new int[]{132, 30} : null;
            case DIRBAR -> new int[]{190, 17};
            case FPSGRAPH -> new int[]{104, 40};
            default -> null;
        };
    }

    private void draw(Ui ui, Minecraft mc, boolean sample, int w, int h) {
        if (boxed() && module != Module.KEYSTROKES) ui.round(0, 0, w, h, 4, back());
        if (text()) {
            String s = value(mc, sample);
            if (s == null) return;
            int split = s.indexOf(": ");
            int tx = 4;
            if (split > 0) tx += line(ui, s.substring(0, split) + " ", tx, 3, accent(y));
            line(ui, split > 0 ? s.substring(split + 2) : s, tx, 3, split < 0 && Module.CHROMA.on ? accent(y) : 0xFFFFFFFF);
            return;
        }
        switch (module) {
            case KEYSTROKES -> {
                key(ui, mc, "W", mc.options.keyUp, 22, 0, 20);
                key(ui, mc, "A", mc.options.keyLeft, 0, 22, 20);
                key(ui, mc, "S", mc.options.keyDown, 22, 22, 20);
                key(ui, mc, "D", mc.options.keyRight, 44, 22, 20);
                key(ui, mc, Hud.leftCps() == 0 ? "LMB" : String.valueOf(Hud.leftCps()), mc.options.keyAttack, 0, 44, 31);
                key(ui, mc, Hud.rightCps() == 0 ? "RMB" : String.valueOf(Hud.rightCps()), mc.options.keyUse, 33, 44, 31);
                boolean jump = mc.options.keyJump.isDown();
                ui.round(0, 66, 64, 16, 4, jump ? accent(0) : back());
                ui.round(22, 73, 20, 2, 1, jump ? Ui.on(accent(0)) : 0xFFFFFFFF);
            }
            case ARMOR -> {
                int ay = 2;
                for (ItemStack s : armor(mc, sample)) {
                    ui.g.renderItem(s, w - 19, ay + 1);
                    if (s.isDamageableItem()) {
                        int part = Math.round((s.getMaxDamage() - s.getDamageValue()) * 100f / s.getMaxDamage());
                        String t = String.valueOf(part);
                        line(ui, t, w - 22 - textWidth(ui, t), ay + 5, part <= 15 ? 0xFFFF6666 : part <= 40 ? 0xFFFFC45B : 0xFFFFFFFF);
                    }
                    ay += 18;
                }
            }
            case POTIONS -> {
                int py = 3;
                for (String s : potions(mc, sample)) {
                    line(ui, s, w - 4 - textWidth(ui, s), py, 0xFFFFFFFF);
                    py += 11;
                }
            }
            case TARGET -> {
                LivingEntity t = target(mc);
                String name = t == null ? "Zombie" : t.getName().getString();
                float hp = t == null ? 13 : t.getHealth(), max = t == null ? 20 : t.getMaxHealth();
                float part = Math.clamp(hp / Math.max(1, max), 0f, 1f);
                shownHp = t == lastTarget ? shownHp + (part - shownHp) * 0.15f : part;
                lastTarget = t;
                String right = String.format("%.1f / %.0f", hp, max);
                int room = w - 18 - textWidth(ui, right);
                line(ui, RexSettings.smoothHud ? ui.fit(name, room, "bold") : ui.font.plainSubstrByWidth(name, room), 6, 6, 0xFFFFFFFF);
                line(ui, right, w - 6 - textWidth(ui, right), 6, 0xFFD5D9DE);
                ui.round(6, 19, w - 12, 5, 2, 0x66FFFFFF);
                ui.round(6, 19, Math.max(4, Math.round((w - 12) * shownHp)), 5, 2, part > .5f ? 0xFF62C370 : part > .25f ? 0xFFF0B13F : 0xFFF26D6D);
            }
            case DIRBAR -> compass(ui, mc, w);
            case FPSGRAPH -> {
                line(ui, "FPS", 5, 4, accent(y));
                String now = String.valueOf(Fun.fps(mc));
                line(ui, now, w - 5 - textWidth(ui, now), 4, 0xFFFFFFFF);
                int most = 60, n = 0;
                for (int f : Hud.FPS) most = Math.max(most, f);
                for (int f : Hud.FPS) {
                    int bar = Math.clamp(f * 20L / most, 1, 20);
                    ui.fill(4 + n++ * 2, 36 - bar, 1, bar, f < 30 ? 0xFFF26D6D : accent(n));
                }
            }
            default -> { }
        }
    }

    private static void key(Ui ui, Minecraft mc, String s, KeyMapping k, int x, int y, int w) {
        float t = Ui.fade("key" + x + "," + y, k.isDown());
        int c = Ui.mix(back(), accent(x), t);
        ui.round(x, y, w, 20, 4, c);
        line(ui, s, x + (w - textWidth(ui, s) + 1) / 2, y + 6, t > .5f ? Ui.on(accent(x)) : 0xFFFFFFFF);
    }

    /** A strip of the horizon with compass points, your waypoint and your last death on it. */
    private static void compass(Ui ui, Minecraft mc, int w) {
        float yaw = mc.player == null ? 0 : mc.player.getYRot();
        String[] names = {"S", "SW", "W", "NW", "N", "NE", "E", "SE"};
        for (int i = 0; i < 24; i++) {
            float off = Mth.wrapDegrees(i * 15f - yaw);
            if (Math.abs(off) > 88) continue;
            int cx = w / 2 + Math.round(off);
            float edge = Math.clamp((92 - Math.abs(off)) / 25f, 0f, 1f);
            if (i % 3 == 0) {
                String s = names[i / 3];
                line(ui, s, cx - textWidth(ui, s) / 2, 5, Ui.withAlpha(s.equals("N") ? accent(0) : 0xFFFFFFFF, edge));
            } else ui.fill(cx, 7, 1, 4, Ui.withAlpha(0x88FFFFFF, edge));
        }
        if (mc.player != null) {
            var way = WaypointManager.active();
            if (way != null && WaypointManager.sameDimension(mc, way)) mark(ui, mc, w, way.x() + .5, way.z() + .5, Ui.GREEN);
            var dead = Alerts.deathSpot(mc);
            if (dead != null) mark(ui, mc, w, dead.getX() + .5, dead.getZ() + .5, Ui.RED);
        }
        ui.fill(w / 2, 0, 1, 3, 0xFFFFFFFF);
    }

    private static void mark(Ui ui, Minecraft mc, int w, double tx, double tz, int c) {
        double turn = Math.toDegrees(Math.atan2(-(tx - mc.player.getX()), tz - mc.player.getZ())) - mc.player.getYRot();
        int off = Math.clamp(Math.round(Mth.wrapDegrees((float) turn)), -90, 90);
        ui.round(w / 2 + off - 2, 12, 5, 5, 2, c);
    }

    static LivingEntity target(Minecraft mc) {
        return mc.crosshairPickEntity instanceof LivingEntity t && t.isAlive() ? t : null;
    }

    private static List<ItemStack> armor(Minecraft mc, boolean sample) {
        List<ItemStack> out = new ArrayList<>();
        if (mc.player != null)
            for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
                ItemStack s = mc.player.getItemBySlot(slot);
                if (!s.isEmpty()) out.add(s);
            }
        if (out.isEmpty() && sample && mc.level != null)
            for (var i : List.of(Items.DIAMOND_HELMET, Items.DIAMOND_CHESTPLATE, Items.DIAMOND_LEGGINGS, Items.DIAMOND_BOOTS)) out.add(new ItemStack(i));
        return out;
    }

    private static List<String> potions(Minecraft mc, boolean sample) {
        List<String> out = new ArrayList<>();
        if (mc.player != null)
            for (MobEffectInstance e : mc.player.getActiveEffects()) {
                if (!e.showIcon()) continue; // skips Rex's own Fullbright
                String level = e.getAmplifier() == 0 ? "" : " " + (e.getAmplifier() + 1);
                long s = e.getDuration() / 20;
                out.add(e.getEffect().value().getDisplayName().getString() + level + "  "
                        + (e.isInfiniteDuration() ? "--" : String.format("%d:%02d", s / 60, s % 60)));
            }
        if (out.isEmpty() && sample) out.addAll(List.of("Speed 2  1:24", "Strength  0:42"));
        return out;
    }
}
