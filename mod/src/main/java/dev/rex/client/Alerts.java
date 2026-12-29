package dev.rex.client;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.ItemStack;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

final class Alerts {
    private static final ArrayDeque<String> HITS = new ArrayDeque<>();
    private static List<String> recap = new ArrayList<>();
    private static BlockPos death;
    private static Object deathWorld;
    private static float lastHp = -1;
    private static boolean dead;
    private static long recapUntil, ticks;

    static void tick(Minecraft mc) {
        if (mc.player == null) {
            HITS.clear();
            death = null;
            lastHp = -1;
            return;
        }
        ticks++;
        float hp = mc.player.getHealth();
        if (lastHp >= 0 && hp < lastHp) {
            DamageSource src = mc.player.getLastDamageSource();
            String who = src == null ? "unknown" : src.getEntity() != null ? src.getEntity().getName().getString() : src.getMsgId();
            HITS.add(String.format("-%.1f HP from %s", lastHp - hp, who));
            while (HITS.size() > 5) HITS.removeFirst();
        }
        lastHp = hp;

        boolean nowDead = mc.player.isDeadOrDying();
        if (nowDead && !dead) {
            recap = new ArrayList<>(HITS);
            recapUntil = System.currentTimeMillis() + 45000;
            death = mc.player.blockPosition();
            deathWorld = mc.player.level().dimension();
            HITS.clear();
        }
        dead = nowDead;

        if (Module.LOWHP.on && !nowDead && hp <= RexSettings.lowHealthThreshold && ticks % 25 == 0)
            mc.player.playSound(SoundEvents.WARDEN_HEARTBEAT, 1f, 1f);
    }

    /** Where the player last died, if they are in the same world and haven't been back yet. */
    static BlockPos deathSpot(Minecraft mc) {
        return Module.COMPASS.on && death != null && mc.player.level().dimension().equals(deathWorld) ? death : null;
    }

    static void render(Ui ui, Minecraft mc) {
        var p = mc.player;
        int w = ui.width, h = ui.height;
        float hp = p.getHealth();

        if (Module.LOWHP.on && hp <= RexSettings.lowHealthThreshold && !p.isDeadOrDying()) {
            int alpha = (int) (80 + 50 * Math.sin(System.currentTimeMillis() / 150.0));
            int red = alpha << 24 | 0xF02020;
            ui.g.fillGradient(0, 0, w, 36, red, 0x00F02020);
            ui.g.fillGradient(0, h - 36, w, h, 0x00F02020, red);
            Hud.notice("Low health", Ui.RED);
        }

        if (Module.HEALTH.on && !p.isCreative() && !p.isSpectator())
            Hud.pill(ui, String.format("%.1f HP", hp + p.getAbsorptionAmount()), h - 66, 0xFFFF8A8A);

        if (Module.FALL.on && !p.onGround() && !p.isInWater() && !p.isFallFlying() && !p.getAbilities().flying && !p.isCreative()
                && !p.hasEffect(MobEffects.SLOW_FALLING) && p.fallDistance > 4) {
            int dmg = (int) (p.fallDistance - 3);
            Hud.notice(dmg >= hp ? "This fall will kill you" : "Fall damage about " + dmg + " HP", dmg >= hp ? Ui.RED : 0xFFFFC45B);
        }

        if (Module.TOOL.on) {
            ItemStack held = p.getMainHandItem();
            int left = held.getMaxDamage() - held.getDamageValue();
            if (held.isDamageableItem() && left <= held.getMaxDamage() / 10) Hud.notice("Tool about to break, " + left + " uses left", 0xFFFFC45B);
        }

        if (Module.RECAP.on && !p.isDeadOrDying() && System.currentTimeMillis() < recapUntil && !recap.isEmpty()) {
            int y = 48;
            Hud.pill(ui, "How you died", y, Ui.RED);
            for (String line : recap) Hud.pill(ui, line, y += 15, 0xFFFFFFFF);
        }

        BlockPos spot = p.isDeadOrDying() ? null : deathSpot(mc);
        if (spot != null) {
            double dist = Math.hypot(spot.getX() + 0.5 - p.getX(), spot.getZ() + 0.5 - p.getZ());
            if (dist < 4 && Math.abs(spot.getY() - p.getY()) < 6) death = null;
            else Hud.pill(ui, Stats.arrow(mc, spot.getX() + 0.5, spot.getZ() + 0.5) + " Last death  " + (int) dist + " m, Y " + spot.getY(), h - 88, Ui.RED);
        }
    }
}
