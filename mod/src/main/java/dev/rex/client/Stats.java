package dev.rex.client;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

final class Stats {
    static final long started = System.currentTimeMillis();
    static double speed, vertical, top, walked;
    static int jumps, deaths;
    private static double x, y, z;
    private static boolean ground, dead, tracking, sneaking;
    private static long watchStart, watchTotal;

    static void tick(Minecraft mc) {
        var p = mc.player;
        if (p == null) {
            tracking = false;
            return;
        }
        if (tracking) {
            double step = Math.hypot(p.getX() - x, p.getZ() - z);
            if (step < 20) {
                speed = step * 20;
                vertical = (p.getY() - y) * 20;
                walked += step;
                top = Math.max(top, speed);
            }
            if (ground && !p.onGround() && p.getDeltaMovement().y > 0) jumps++;
        }
        x = p.getX();
        y = p.getY();
        z = p.getZ();
        ground = p.onGround();
        tracking = true;
        if (p.isDeadOrDying() && !dead) deaths++;
        dead = p.isDeadOrDying();
    }

    static void copyCoords(Minecraft mc) {
        mc.keyboardHandler.setClipboard(coords(mc));
        say(mc, "Coordinates copied");
    }

    static void shareCoords(Minecraft mc) { mc.player.connection.sendChat("I'm at " + coords(mc)); }

    static void toggleWaypoint(Minecraft mc) {
        if (WaypointManager.active() == null) {
            int index = WaypointManager.addCurrent(mc);
            say(mc, index < 0 ? "Could not add waypoint" : "Waypoint saved");
        } else {
            WaypointManager.setActive(-1);
            say(mc, "Waypoint navigation paused");
        }
    }

    static void toggleSneak(Minecraft mc) {
        sneaking = !sneaking;
        mc.options.keyShift.setDown(sneaking);
        say(mc, "Toggle sneak " + (sneaking ? "on" : "off"));
    }

    static void resetSneak(Minecraft mc) {
        if (!sneaking) return;
        sneaking = false;
        mc.options.keyShift.setDown(false);
    }

    static void toggleStopwatch() {
        if (watchStart == 0) watchStart = System.currentTimeMillis();
        else {
            watchTotal += System.currentTimeMillis() - watchStart;
            watchStart = 0;
        }
    }

    static String stopwatch() {
        return duration(watchTotal + (watchStart == 0 ? 0 : System.currentTimeMillis() - watchStart));
    }

    static String duration(long ms) {
        long s = ms / 1000;
        return String.format("%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60);
    }

    private static void say(Minecraft mc, String s) { mc.player.displayClientMessage(Component.literal(s), true); }

    private static String coords(Minecraft mc) {
        return mc.player.getBlockX() + " " + mc.player.getBlockY() + " " + mc.player.getBlockZ();
    }

    static int count(Minecraft mc, Item item) {
        var inv = mc.player.getInventory();
        int n = 0;
        for (int i = 0; i < inv.getContainerSize(); i++)
            if (inv.getItem(i).is(item)) n += inv.getItem(i).getCount();
        return n;
    }

    static int free(Minecraft mc) {
        int n = 0;
        for (int i = 0; i < 36; i++)
            if (mc.player.getInventory().getItem(i).isEmpty()) n++;
        return n;
    }

    static String dimension(Minecraft mc) {
        return mc.level.dimension() == Level.NETHER ? "Nether" : mc.level.dimension() == Level.END ? "The End" : "Overworld";
    }

    static String portal(Minecraft mc) {
        if (mc.level.dimension() == Level.END) return null;
        boolean nether = mc.level.dimension() == Level.NETHER;
        double f = nether ? 8 : 0.125;
        return (nether ? "Overworld: " : "Nether: ") + (int) Math.floor(mc.player.getX() * f) + " " + (int) Math.floor(mc.player.getZ() * f);
    }

    static String moon(Minecraft mc) {
        String[] names = {"Full", "Waning gibbous", "Last quarter", "Waning crescent", "New", "Waxing crescent", "First quarter", "Waxing gibbous"};
        return "Moon: " + names[(int) (mc.level.getDayTime() / 24000 % 8)];
    }

    static String block(Minecraft mc) {
        if (!(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) return null;
        return mc.level.getBlockState(hit.getBlockPos()).getBlock().getName().getString();
    }

    static String blockPos(Minecraft mc) {
        if (!(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) return null;
        BlockPos b = hit.getBlockPos();
        return "Looking at: " + b.getX() + " " + b.getY() + " " + b.getZ();
    }

    static void render(Ui ui, Minecraft mc) {
        var p = mc.player;
        if (Module.DOT.on) {
            int d = RexSettings.dotSize;
            ui.round((ui.width - d) / 2, (ui.height - d) / 2, d, d, d / 2, HudItem.accent(0));
        }
        int warn = 0xFFFFC45B;
        if (Module.HUNGER.on && p.getFoodData().getFoodLevel() <= 6) Hud.notice("Eat something", warn);
        if (Module.AIR.on && p.isUnderWater() && p.getAirSupply() < p.getMaxAirSupply() / 3) Hud.notice("Running out of air", warn);
        if (Module.FIRE.on && p.isOnFire()) Hud.notice("You are on fire", warn);
        if (Module.INVFULL.on && free(mc) == 0) Hud.notice("Inventory full", warn);
        if (Module.NOTOTEM.on && !p.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) Hud.notice("No totem in off hand", warn);
        long t = mc.level.getDayTime() % 24000;
        if (Module.NIGHT.on && mc.level.dimension() == Level.OVERWORLD && t > 12000 && t < 12600) Hud.notice("Night is falling", warn);
        ItemStack chest = p.getItemBySlot(EquipmentSlot.CHEST);
        if (Module.ELYTRA.on && chest.is(Items.ELYTRA) && chest.getMaxDamage() - chest.getDamageValue() < 40) Hud.notice("Elytra almost broken", warn);
        if (Module.ARMORLOW.on) {
            for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
                ItemStack a = p.getItemBySlot(slot);
                if (a.isDamageableItem() && a.getMaxDamage() - a.getDamageValue() <= a.getMaxDamage() / 10) {
                    Hud.notice("Armor about to break", warn);
                    break;
                }
            }
        }
        WaypointManager.Waypoint way = WaypointManager.active();
        if (way != null && WaypointManager.sameDimension(mc, way) && WaypointManager.distance(mc, way) >= 3)
            Hud.pill(ui, arrow(mc, way.x() + 0.5, way.z() + 0.5) + " " + way.name() + "  " + (int) WaypointManager.distance(mc, way) + " m", ui.height - 104, Ui.GREEN);
    }

    /** An arrow pointing from where the player looks to a place. */
    static String arrow(Minecraft mc, double tx, double tz) {
        double turn = Math.toDegrees(Math.atan2(-(tx - mc.player.getX()), tz - mc.player.getZ())) - mc.player.getYRot();
        int i = Math.floorMod((int) Math.round(turn / 45.0), 8);
        return "\u2191\u2197\u2192\u2198\u2193\u2199\u2190\u2196".substring(i, i + 1);
    }
}
