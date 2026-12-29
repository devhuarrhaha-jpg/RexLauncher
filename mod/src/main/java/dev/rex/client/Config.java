package dev.rex.client;

import net.fabricmc.loader.api.FabricLoader;
import java.io.*;
import java.nio.file.*;
import java.util.Properties;

final class Config {
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("rexclient.properties");

    static void load() {
        if (!Files.exists(FILE)) return;
        Properties p = new Properties();
        try (InputStream in = Files.newInputStream(FILE)) {
            p.load(in);
        } catch (IOException e) {
            return;
        }
        for (Module m : Module.values())
            m.on = Boolean.parseBoolean(p.getProperty(m.name(), String.valueOf(m.on)));
        Theme.accent = number(p, "accent", Theme.accent);
        RexSettings.zoomStrength = decimal(p, "zoomStrength", 4.0f, 1.5f, 8.0f);
        RexSettings.lowHealthThreshold = decimal(p, "lowHealthThreshold", 6.0f, 1.0f, 20.0f);
        RexSettings.hudOpacity = Math.clamp(number(p, "hudOpacity", 128), 32, 224);
        RexSettings.chromaSeconds = decimal(p, "chromaSeconds", 4.0f, 1.0f, 12.0f);
        RexSettings.dotSize = Math.clamp(number(p, "dotSize", 2), 1, 6);
        RexSettings.menuSize = Math.clamp(number(p, "menuSize", 0), -1, 1);
        RexSettings.smoothHud = Boolean.parseBoolean(p.getProperty("smoothHud", "false"));
        RexSettings.blur = Boolean.parseBoolean(p.getProperty("blur", "true"));
        RexSettings.clicks = Boolean.parseBoolean(p.getProperty("clicks", "true"));
        RexSettings.hudRate = Math.clamp(number(p, "hudRate", 60), 20, 240);
        RexSettings.farScale = decimal(p, "farScale", 1, 0.25f, 4);
        RexSettings.fakeFps = Math.clamp(number(p, "fakeFps", 10), 2, 100);
        RexSettings.chaosSeconds = Math.clamp(number(p, "chaosSeconds", 12), 3, 60);
        RexSettings.social = Boolean.parseBoolean(p.getProperty("social", "false"));
        RexSettings.shareServer = Boolean.parseBoolean(p.getProperty("shareServer", "true"));
        RexSettings.socialNotes = Boolean.parseBoolean(p.getProperty("socialNotes", "true"));
        RexSettings.seeCosmetics = Boolean.parseBoolean(p.getProperty("seeCosmetics", "true"));
        Social.mineChanged = Boolean.parseBoolean(p.getProperty("wear.changed", "false"));
        for (String slot : Wear.SLOTS) if (!p.getProperty("wear." + slot, "").isEmpty()) Social.MINE.put(slot, p.getProperty("wear." + slot));
        HudItem.flowX = Math.clamp(number(p, "flowX", 4), 0, 4000);
        HudItem.flowY = Math.clamp(number(p, "flowY", 4), 0, 4000);
        for (HudItem i : HudItem.ALL.values()) {
            String[] v = p.getProperty("hud." + i.module.name(), "").split(",");
            if (v.length != 7) {
                carryOver(p, i);
                continue;
            }
            try {
                i.ax = Math.clamp(Integer.parseInt(v[0]), 0, 2);
                i.ay = Math.clamp(Integer.parseInt(v[1]), 0, 2);
                i.dx = Integer.parseInt(v[2]);
                i.dy = Integer.parseInt(v[3]);
                i.scale = Math.clamp(Float.parseFloat(v[4]), 0.5f, 3f);
                i.placed = !i.text() || v[5].equals("1");
                i.background = v[6].equals("1");
            } catch (NumberFormatException e) {
                i.reset();
            }
        }
    }

    /** Brings over positions saved by 1.x, which only knew six blocks. */
    private static void carryOver(Properties p, HudItem i) {
        String old = switch (i.module) {
            case KEYSTROKES -> "KEYS";
            case ARMOR, POTIONS, TARGET, FPSGRAPH -> i.module.name();
            default -> null;
        };
        if (old == null) return;
        int x = number(p, "x." + old, 0), y = number(p, "y." + old, 0);
        if (x == 0 && y == 0) return; // never moved: use the new default spot
        i.dx += i.ax == 2 ? -x : x;
        i.dy += i.ay == 2 ? -y : y;
    }

    private static int number(Properties p, String key, int fallback) {
        try {
            return Integer.parseInt(p.getProperty(key, String.valueOf(fallback)));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static float decimal(Properties p, String key, float fallback, float min, float max) {
        try {
            return Math.clamp(Float.parseFloat(p.getProperty(key, String.valueOf(fallback))), min, max);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    static void save() {
        Properties p = new Properties();
        for (Module m : Module.values()) p.setProperty(m.name(), String.valueOf(m.on));
        p.setProperty("accent", String.valueOf(Theme.accent));
        p.setProperty("chromaSeconds", String.valueOf(RexSettings.chromaSeconds));
        p.setProperty("dotSize", String.valueOf(RexSettings.dotSize));
        p.setProperty("menuSize", String.valueOf(RexSettings.menuSize));
        p.setProperty("smoothHud", String.valueOf(RexSettings.smoothHud));
        p.setProperty("blur", String.valueOf(RexSettings.blur));
        p.setProperty("clicks", String.valueOf(RexSettings.clicks));
        p.setProperty("hudRate", String.valueOf(RexSettings.hudRate));
        p.setProperty("farScale", String.valueOf(RexSettings.farScale));
        p.setProperty("fakeFps", String.valueOf(RexSettings.fakeFps));
        p.setProperty("chaosSeconds", String.valueOf(RexSettings.chaosSeconds));
        p.setProperty("social", String.valueOf(RexSettings.social));
        p.setProperty("shareServer", String.valueOf(RexSettings.shareServer));
        p.setProperty("socialNotes", String.valueOf(RexSettings.socialNotes));
        p.setProperty("seeCosmetics", String.valueOf(RexSettings.seeCosmetics));
        p.setProperty("wear.changed", String.valueOf(Social.mineChanged));
        Social.MINE.forEach((slot, id) -> p.setProperty("wear." + slot, id));
        p.setProperty("flowX", String.valueOf(HudItem.flowX));
        p.setProperty("flowY", String.valueOf(HudItem.flowY));
        p.setProperty("zoomStrength", String.valueOf(RexSettings.zoomStrength));
        p.setProperty("lowHealthThreshold", String.valueOf(RexSettings.lowHealthThreshold));
        p.setProperty("hudOpacity", String.valueOf(RexSettings.hudOpacity));
        for (HudItem i : HudItem.ALL.values())
            p.setProperty("hud." + i.module.name(), i.ax + "," + i.ay + "," + i.dx + "," + i.dy + "," + i.scale
                    + "," + (i.placed ? 1 : 0) + "," + (i.background ? 1 : 0));
        try {
            Files.createDirectories(FILE.getParent());
            Path temp = FILE.resolveSibling(FILE.getFileName() + ".tmp");
            try (OutputStream out = Files.newOutputStream(temp)) {
                p.store(out, "Rex Client");
            }
            try {
                Files.move(temp, FILE, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temp, FILE, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException ignored) {
        }
    }
}
