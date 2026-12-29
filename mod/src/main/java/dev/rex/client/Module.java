package dev.rex.client;

import net.minecraft.client.Minecraft;
import net.minecraft.world.item.Items;
import java.util.function.Function;

/** A feature exposed by the Rex Client module browser. */
public enum Module {
    // HUD and visual overlays
    FPS("FPS", Cat.HUD), PING("Ping", Cat.SERVER), COORDS("Coordinates", Cat.HUD),
    KEYSTROKES("Keystrokes", Cat.HUD), CPS("CPS", Cat.HUD), ARMOR("Armor HUD", Cat.HUD),
    TARGET("Target HP", Cat.HUD), HEALTH("Your HP", Cat.HUD), POTIONS("Potion timers", Cat.HUD, false),
    DIRBAR("Compass bar", Cat.HUD, false), DOT("Crosshair dot", Cat.HUD, false),
    CHROMA("Rainbow text", Cat.HUD, false), BACKGROUND("Text background", Cat.HUD),
    DURABILITY("Held item durability", Cat.HUD, false, true), FPSGRAPH("FPS graph", Cat.HUD, false, true),

    // Client-side mechanics and visual tweaks
    ZOOM("Zoom", Cat.MECHANIC), FULLBRIGHT("Fullbright", Cat.MECHANIC),
    SPRINT("Toggle Sprint", Cat.MECHANIC), SNEAK("Toggle Sneak", Cat.MECHANIC, true, true),
    LOGO("Name logo", Cat.MECHANIC),
    BOOST("Ultra Boost", Cat.MECHANIC),

    // Nothing in here is useful.
    PHONE("Rex Phone", Cat.FUN, true), FAKEFPS("Fake FPS", Cat.FUN, false), CHAOS("Chaos mode", Cat.FUN, false),
    FX_TRIP("Acid trip", Cat.FUN, false), FX_KALEIDO("Kaleidoscope", Cat.FUN, false), FX_BLACKHOLE("Black hole", Cat.FUN, false),
    FX_TUNNEL("Infinite screen", Cat.FUN, false), FX_MELT("Melting world", Cat.FUN, false), FX_MATRIX("Code rain", Cat.FUN, false),
    FX_DISCO("Disco", Cat.FUN, false), FX_COMIC("Comic book", Cat.FUN, false), FX_PIXELS("8-bit", Cat.FUN, false),
    FX_VHS("Old tape", Cat.FUN, false), FX_THERMAL("Heat vision", Cat.FUN, false), FX_DEEPFRY("Deep fried", Cat.FUN, false),
    FX_GLITCH("Broken GPU", Cat.FUN, false), FX_DRUNK("Drunk", Cat.FUN, false), FX_FISHEYE("Fisheye", Cat.FUN, false),
    FX_UPSIDE("Upside down", Cat.FUN, false),
    BRAINROT("Brainrot mode", Cat.FUN, false), MONTAGE("Montage mode", Cat.FUN, false), POPUPS("Popup ads", Cat.FUN, false),
    DUCK("Desk duck", Cat.FUN, false), BOUNCER("Bouncing logo", Cat.FUN, false), VILLAGER("Surprise villager", Cat.FUN, false),

    // Reversible vanilla client-option tweaks; off by default and profile-aware.
    NO_HURT_SHAKE("No hurt shake", Cat.TWEAKS, false, true),
    NO_VIEW_BOBBING("No view bobbing", Cat.TWEAKS, false, true),
    NO_FOV_WARP("No FOV warping", Cat.TWEAKS, false, true),
    NO_NAUSEA_WARP("No nausea warp", Cat.TWEAKS, false, true),
    NO_DARKNESS_PULSE("No darkness pulse", Cat.TWEAKS, false, true),
    AUTO_RESPAWN("Auto respawn", Cat.TWEAKS, false, true),

    // Situational alerts
    LOWHP("Low health", Cat.ALERT), FALL("Fall warning", Cat.ALERT),
    RECAP("Death recap", Cat.ALERT), COMPASS("Death compass", Cat.ALERT), TOOL("Tool break", Cat.ALERT),
    HUNGER("Hunger alert", Cat.ALERT, false), AIR("Air alert", Cat.ALERT, false),
    ARMORLOW("Armor low", Cat.ALERT, false), INVFULL("Inventory full", Cat.ALERT, false),
    NIGHT("Nightfall alert", Cat.ALERT, false), ELYTRA("Elytra low", Cat.ALERT, false),
    FIRE("On fire alert", Cat.ALERT, false), NOTOTEM("No totem alert", Cat.ALERT, false),

    // World, player and server information
    BIOME("Biome", Cat.INFO, mc -> "Biome: " + mc.level.getBiome(mc.player.blockPosition()).getRegisteredName().replace("minecraft:", "")),
    FACING("Yaw and pitch", Cat.INFO, mc -> String.format("Yaw %.1f Pitch %.1f", net.minecraft.util.Mth.wrapDegrees(mc.player.getYRot()), mc.player.getXRot())),
    SPEED("Speed", Cat.INFO, mc -> String.format("Speed: %.2f b/s", Stats.speed)),
    VSPEED("Vertical speed", Cat.INFO, mc -> String.format("Vertical: %.2f b/s", Stats.vertical)),
    TOPSPEED("Top speed", Cat.INFO, mc -> String.format("Top speed: %.2f b/s", Stats.top)),
    WALKED("Distance moved", Cat.INFO, mc -> String.format("Moved: %.0f m", Stats.walked)),
    JUMPS("Jump counter", Cat.INFO, mc -> "Jumps: " + Stats.jumps),
    DEATHS("Death counter", Cat.INFO, mc -> "Deaths: " + Stats.deaths),
    LIGHT("Light level", Cat.INFO, mc -> "Light: " + mc.level.getMaxLocalRawBrightness(mc.player.blockPosition())),
    CHUNK("Chunk position", Cat.INFO, mc -> "Chunk: " + (mc.player.getBlockX() >> 4) + " " + (mc.player.getBlockZ() >> 4)),
    NETHER("Portal coords", Cat.INFO, Stats::portal),
    DIMENSION("Dimension", Cat.INFO, Stats::dimension),
    TIME("World time", Cat.INFO, mc -> {
        long t = (mc.level.getDayTime() + 6000) % 24000;
        return String.format("Time: %02d:%02d", t / 1000, (t % 1000) * 60 / 1000);
    }),
    DAY("Day counter", Cat.INFO, mc -> "Day " + mc.level.getDayTime() / 24000),
    MOON("Moon phase", Cat.INFO, Stats::moon),
    WEATHER("Weather", Cat.INFO, mc -> mc.level.isThundering() ? "Thunder" : mc.level.isRaining() ? "Rain" : "Clear"),
    CLOCK("Real clock", Cat.INFO, mc -> "Clock: " + java.time.LocalTime.now().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))),
    SESSION("Session timer", Cat.INFO, mc -> "Session: " + Stats.duration(System.currentTimeMillis() - Stats.started)),
    STOPWATCH("Stopwatch", Cat.INFO, mc -> "Stopwatch: " + Stats.stopwatch()),
    MEMORY("Memory", Cat.INFO, mc -> "RAM: " + (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / 1048576 + " MB"),
    SERVER("Server address", Cat.SERVER, mc -> mc.getCurrentServer() == null ? "Singleplayer" : mc.getCurrentServer().ip),
    PLAYERS("Player count", Cat.SERVER, mc -> "Players: " + (mc.getConnection() == null ? 1 : mc.getConnection().getOnlinePlayers().size())),
    FOOD("Food level", Cat.INFO, mc -> "Food: " + mc.player.getFoodData().getFoodLevel()),
    SATURATION("Saturation", Cat.INFO, mc -> String.format("Saturation: %.1f", mc.player.getFoodData().getSaturationLevel())),
    XP("XP progress", Cat.INFO, mc -> "XP: " + mc.player.experienceLevel + " + " + (int) (mc.player.experienceProgress * 100) + "%"),
    ARMORPTS("Armor points", Cat.INFO, mc -> "Armor: " + mc.player.getArmorValue()),
    HELD("Held item", Cat.INFO, mc -> mc.player.getMainHandItem().isEmpty() ? null : "Held: " + mc.player.getMainHandItem().getHoverName().getString()),
    STACKS("Held item total", Cat.INFO, mc -> mc.player.getMainHandItem().isEmpty() ? null : "Total: " + Stats.count(mc, mc.player.getMainHandItem().getItem())),
    ARROWS("Arrow count", Cat.INFO, mc -> "Arrows: " + Stats.count(mc, Items.ARROW)),
    TOTEMS("Totem count", Cat.INFO, mc -> "Totems: " + Stats.count(mc, Items.TOTEM_OF_UNDYING)),
    GAPPLES("Gapple count", Cat.INFO, mc -> "Gapples: " + Stats.count(mc, Items.GOLDEN_APPLE)),
    PEARLS("Pearl count", Cat.INFO, mc -> "Pearls: " + Stats.count(mc, Items.ENDER_PEARL)),
    SLOTS("Free slots", Cat.INFO, mc -> "Free slots: " + Stats.free(mc)),
    LOOKING("Block looked at", Cat.INFO, Stats::block),
    LOOKPOS("Looked at position", Cat.INFO, Stats::blockPos),
    DISTANCE("Target distance", Cat.INFO, mc -> mc.crosshairPickEntity == null ? null : String.format("Target: %.1f m", mc.player.distanceTo(mc.crosshairPickEntity)));

    public enum Cat {
        HUD("HUD"), INFO("Info"), SERVER("Server"), ALERT("Alerts"), MECHANIC("Gameplay"), TWEAKS("Comfort"), FUN("Fun");

        final String label;
        Cat(String label) { this.label = label; }
    }

    public final String label;
    public final Cat cat;
    public final Function<Minecraft, String> info;
    public final boolean fresh;
    public final boolean defaultOn;
    public boolean on;

    Module(String label, Cat cat) { this(label, cat, true, false); }
    Module(String label, Cat cat, boolean on) { this(label, cat, on, false); }
    Module(String label, Cat cat, boolean on, boolean fresh) {
        this.label = label;
        this.cat = cat;
        this.on = on;
        this.defaultOn = on;
        this.fresh = fresh;
        this.info = null;
    }

    Module(String label, Cat cat, Function<Minecraft, String> info) {
        this.label = label;
        this.cat = cat;
        this.on = false;
        this.defaultOn = false;
        this.fresh = false;
        this.info = info;
    }

    public String description() {
        return switch (this) {
            case FPS -> "Your live frames per second.";
            case PING -> "How fast the server answers you.";
            case COORDS -> "Your block position and the way you face.";
            case KEYSTROKES -> "Shows WASD, mouse buttons and jump as you press them.";
            case CPS -> "Left and right clicks in the last second.";
            case ARMOR -> "Your armor and how much each piece has left.";
            case TARGET -> "Name and health of whatever you look at.";
            case HEALTH -> "Your exact health, golden hearts included.";
            case POTIONS -> "Your active effects and the time left on them.";
            case DIRBAR -> "A compass strip that also marks your waypoint and last death.";
            case DOT -> "A small dot in the exact center of the crosshair.";
            case CHROMA -> "HUD colors cycle through the rainbow.";
            case BACKGROUND -> "Dark panels behind HUD items so they stay readable.";
            case DURABILITY -> "Uses left on the item in your hand.";
            case FPSGRAPH -> "The last twelve seconds of frame rate as a graph.";
            case ZOOM -> "Hold the zoom key to look closer.";
            case FULLBRIGHT -> "See in the dark. Only changes your own view.";
            case SPRINT -> "Sprints whenever you walk forward.";
            case SNEAK -> "Lets one key press keep you sneaking.";
            case LOGO -> "Puts the Rex mark by your own name. Only you see it.";
            case LOWHP -> "Red screen edges and a heartbeat when your health is low.";
            case FALL -> "Estimates incoming fall damage while you are descending.";
            case RECAP -> "Keeps a short summary of recent damage after you respawn.";
            case COMPASS -> "Points toward the location where you last died.";
            case TOOL -> "Warns when the item in your main hand is close to breaking.";
            case HUNGER -> "Warns when your food level gets critically low.";
            case AIR -> "Warns when your air supply is running low underwater.";
            case ARMORLOW -> "Warns when an equipped armor piece is nearly broken.";
            case INVFULL -> "Warns when every inventory slot is occupied.";
            case NIGHT -> "Warns shortly before night begins in the current world.";
            case ELYTRA -> "Warns when your equipped elytra is close to breaking.";
            case FIRE -> "Displays a warning while you are burning.";
            case NOTOTEM -> "Warns when your off hand does not contain a totem.";
            case NO_HURT_SHAKE -> "No camera tilt when you get hit.";
            case NO_VIEW_BOBBING -> "The camera stays level while you walk.";
            case NO_FOV_WARP -> "Sprinting and potions no longer stretch your view.";
            case NO_NAUSEA_WARP -> "No wobbling screen from nausea or portals.";
            case NO_DARKNESS_PULSE -> "No pulsing dark from Wardens and shriekers.";
            case AUTO_RESPAWN -> "Skips the death screen.";
            case BOOST -> "Cuts wasted work out of the renderer. Same picture, far more FPS.";
            case PHONE -> "TV, music, AI chat and games on a phone. The world keeps running.";
            case FAKEFPS -> "Multiplies the FPS you see. Your friends don't need to know.";
            case CHAOS -> "A new random screen effect every few seconds.";
            case FX_TRIP -> "The world breathes and the colors wander off.";
            case FX_KALEIDO -> "Mirrors the world into a spinning star.";
            case FX_BLACKHOLE -> "Something in the middle of your screen eats the light.";
            case FX_TUNNEL -> "Your screen inside your screen inside your screen.";
            case FX_MELT -> "Everything drips.";
            case FX_MATRIX -> "Green symbols rain, shaped like the world.";
            case FX_DISCO -> "Colored light sweeps over everything.";
            case FX_COMIC -> "Ink lines and printed dots.";
            case FX_PIXELS -> "Chunky pixels and very few colors.";
            case FX_VHS -> "Rented in 1994. Never rewound.";
            case FX_THERMAL -> "Bright is hot and dark is cold.";
            case FX_DEEPFRY -> "Reposted 900 times.";
            case FX_GLITCH -> "Looks broken. Isn't.";
            case FX_DRUNK -> "Double vision and a slow sway.";
            case FX_FISHEYE -> "Bends the world around you.";
            case FX_UPSIDE -> "Up is down. Good luck.";
            case BRAINROT -> "A runner, slime cutting and a story, all beside your game.";
            case MONTAGE -> "Hitmarkers, combos and flying words when you hit things.";
            case POPUPS -> "Ads for things nobody should sell.";
            case DUCK -> "A duck walks over your HUD and has opinions.";
            case BOUNCER -> "The Rex logo bounces around. Wait for the corner.";
            case VILLAGER -> "Hmm. You won't know when.";
            default -> "Shows " + label.toLowerCase() + " on your HUD.";
        };
    }

    /** Profiles leave Ultra Boost and the fun stuff alone. */
    boolean profiled() { return this != BOOST && cat != Cat.FUN; }

    /** Whether this module has a movable place on the HUD. */
    boolean isHud() {
        return info != null || simpleText() || switch (this) {
            case KEYSTROKES, ARMOR, POTIONS, TARGET, DIRBAR, FPSGRAPH -> true;
            default -> false;
        };
    }

    /** Text modules that need more than the info function. */
    boolean simpleText() { return this == FPS || this == PING || this == COORDS || this == CPS || this == DURABILITY; }

    /** The live HUD text, or null when there is nothing to show. */
    String text(Minecraft mc) {
        return switch (this) {
            case FPS -> "FPS: " + Fun.fps(mc);
            case PING -> {
                var i = mc.getConnection() == null ? null : mc.getConnection().getPlayerInfo(mc.player.getUUID());
                yield i == null ? null : "Ping: " + i.getLatency() + " ms";
            }
            case COORDS -> {
                String d = mc.player.getDirection().getName();
                yield "XYZ: " + mc.player.getBlockX() + " " + mc.player.getBlockY() + " " + mc.player.getBlockZ() + " " + Character.toUpperCase(d.charAt(0));
            }
            case CPS -> "CPS: " + Hud.leftCps() + " | " + Hud.rightCps();
            case DURABILITY -> {
                var held = mc.player.getMainHandItem();
                if (!held.isDamageableItem()) yield null;
                int left = held.getMaxDamage() - held.getDamageValue();
                yield "Durability: " + left + " (" + Math.round(left * 100f / held.getMaxDamage()) + "%)";
            }
            default -> info == null ? null : info.apply(mc);
        };
    }

    /** Stand-in text for the HUD editor. */
    String sample() {
        return switch (this) {
            case FPS -> "FPS: 144";
            case PING -> "Ping: 24 ms";
            case COORDS -> "XYZ: 120 64 -38 N";
            case CPS -> "CPS: 7 | 0";
            case DURABILITY -> "Durability: 1204 (77%)";
            case HELD -> "Held: Diamond Sword";
            case DISTANCE -> "Target: 2.8 m";
            case LOOKPOS -> "Looking at: 121 63 -40";
            default -> label + ": --";
        };
    }

    String icon() {
        return switch (this) {
            case FPS -> Icons.GAUGE;
            case PING -> Icons.WIFI;
            case COORDS -> Icons.MAP_PIN;
            case KEYSTROKES -> Icons.KEYBOARD;
            case CPS -> Icons.MOUSE_POINTER_CLICK;
            case ARMOR, ARMORPTS -> Icons.SHIELD;
            case TARGET -> Icons.CROSSHAIR;
            case HEALTH -> Icons.HEART;
            case POTIONS -> Icons.FLASK_CONICAL;
            case DIRBAR -> Icons.COMPASS;
            case DOT -> Icons.CIRCLE_DOT;
            case CHROMA -> Icons.RAINBOW;
            case BACKGROUND -> Icons.SQUARE;
            case DURABILITY -> Icons.HAMMER;
            case FPSGRAPH -> Icons.CHART_LINE;
            case ZOOM -> Icons.ZOOM_IN;
            case FULLBRIGHT -> Icons.SUN;
            case SPRINT -> Icons.ZAP;
            case SNEAK -> Icons.CHEVRONS_DOWN;
            case LOGO -> Icons.BADGE;
            case NO_HURT_SHAKE -> Icons.VIBRATE;
            case NO_VIEW_BOBBING, WALKED -> Icons.FOOTPRINTS;
            case NO_FOV_WARP -> Icons.MAXIMIZE;
            case NO_NAUSEA_WARP -> Icons.WAVES;
            case NO_DARKNESS_PULSE, NIGHT -> Icons.MOON;
            case AUTO_RESPAWN -> Icons.ROTATE_CCW;
            case LOWHP -> Icons.HEART_PULSE;
            case FALL -> Icons.ARROW_DOWN_TO_LINE;
            case RECAP, DEATHS -> Icons.SKULL;
            case COMPASS -> Icons.NAVIGATION;
            case TOOL -> Icons.WRENCH;
            case HUNGER -> Icons.DRUMSTICK;
            case AIR -> Icons.WIND;
            case ARMORLOW -> Icons.SHIELD_ALERT;
            case INVFULL -> Icons.PACKAGE;
            case ELYTRA -> Icons.FEATHER;
            case FIRE -> Icons.FLAME;
            case NOTOTEM -> Icons.GEM;
            case BIOME -> Icons.TREES;
            case FACING -> Icons.ROTATE_3D;
            case SPEED -> Icons.TIMER;
            case VSPEED -> Icons.ARROW_UP_DOWN;
            case TOPSPEED -> Icons.ROCKET;
            case JUMPS -> Icons.ARROW_UP;
            case LIGHT -> Icons.LIGHTBULB;
            case CHUNK -> Icons.GRID_3X3;
            case NETHER -> Icons.DOOR_OPEN;
            case DIMENSION -> Icons.GLOBE;
            case TIME, CLOCK -> Icons.CLOCK;
            case DAY -> Icons.CALENDAR;
            case MOON -> Icons.MOON_STAR;
            case WEATHER -> Icons.CLOUD_SUN;
            case SESSION -> Icons.HOURGLASS;
            case STOPWATCH -> Icons.WATCH;
            case MEMORY -> Icons.MEMORY_STICK;
            case SERVER -> Icons.SERVER;
            case PLAYERS -> Icons.USERS;
            case FOOD -> Icons.UTENSILS;
            case SATURATION, GAPPLES -> Icons.APPLE;
            case HELD -> Icons.SWORDS;
            case ARROWS -> Icons.TARGET;
            case TOTEMS, PEARLS -> Icons.GEM;
            case LOOKPOS -> Icons.EYE;
            case DISTANCE -> Icons.RULER;
            case BOOST -> Icons.ROCKET;
            case PHONE -> Icons.SMARTPHONE;
            case FAKEFPS -> Icons.BADGE_DOLLAR_SIGN;
            case CHAOS -> Icons.SHUFFLE;
            case FX_TRIP -> Icons.SPARKLES;
            case FX_KALEIDO -> Icons.SNOWFLAKE;
            case FX_BLACKHOLE -> Icons.ORBIT;
            case FX_TUNNEL -> Icons.INFINITY;
            case FX_MELT -> Icons.DROPLET;
            case FX_MATRIX -> Icons.BINARY;
            case FX_DISCO -> Icons.DISC_3;
            case FX_COMIC -> Icons.BOOK_OPEN;
            case FX_PIXELS -> Icons.GRID_2X2;
            case FX_VHS -> Icons.CASSETTE_TAPE;
            case FX_THERMAL -> Icons.THERMOMETER;
            case FX_DEEPFRY -> Icons.EGG_FRIED;
            case FX_GLITCH -> Icons.CPU;
            case FX_DRUNK -> Icons.BEER;
            case FX_FISHEYE -> Icons.APERTURE;
            case FX_UPSIDE -> Icons.ARROW_DOWN_UP;
            case BRAINROT -> Icons.SMILE;
            case MONTAGE -> Icons.CROSSHAIR;
            case POPUPS -> Icons.MEGAPHONE;
            case DUCK -> Icons.BIRD;
            case BOUNCER -> Icons.TV;
            case VILLAGER -> Icons.SCAN_FACE;
            default -> cat == Cat.ALERT ? Icons.BELL : Icons.BOX;
        };
    }
}
