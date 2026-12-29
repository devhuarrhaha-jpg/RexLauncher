package dev.rex.client;

import net.fabricmc.loader.api.FabricLoader;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.AtomicMoveNotSupportedException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Properties;

/** Built-in PvP/survival presets plus user-saved module layouts. */
final class ProfileManager {
    private static final java.util.List<Module> MODULES = java.util.Arrays.stream(Module.values()).filter(Module::profiled).toList();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("rexclient-profiles.properties");
    private static final List<String> BUILT_INS = List.of("Main", "Minimal", "Latest Version PvP", "Lower Version PvP");
    private static final List<String> CUSTOM = new ArrayList<>();
    private static final Properties SAVED = new Properties();
    private static String active = "Main";
    private static boolean modified;

    private ProfileManager() { }

    static void load() {
        CUSTOM.clear();
        SAVED.clear();
        if (Files.exists(FILE)) {
            try (InputStream in = Files.newInputStream(FILE)) {
                SAVED.load(in);
                String names = SAVED.getProperty("profiles", "");
                for (String name : names.split("\\n")) {
                    String trimmed = name.trim();
                    if (!trimmed.isEmpty() && !BUILT_INS.contains(trimmed) && !CUSTOM.contains(trimmed)) CUSTOM.add(trimmed);
                }
                active = SAVED.getProperty("active", "Main");
            } catch (IOException | IllegalArgumentException ignored) {
                CUSTOM.clear();
                SAVED.clear();
                active = "Main";
            }
        }
        // Older builds exposed a one-click all-on test profile. Never silently keep it active.
        if (active.equals("All Modules (Test)")) {
            active = "Main";
            for (Module module : Module.values()) module.on = module.defaultOn;
            Config.save();
            persist();
        }
        if (!BUILT_INS.contains(active) && !CUSTOM.contains(active)) active = "Main";
        modified = false;
    }

    static List<String> names() {
        List<String> result = new ArrayList<>(BUILT_INS);
        result.addAll(CUSTOM);
        return result;
    }

    static String about(String name) {
        return switch (name) {
            case "Main" -> "The usual set for survival.";
            case "Minimal" -> "Frame rate, position and the alerts that save you.";
            case "Latest Version PvP" -> "Totems, pearls, cooldown-era combat.";
            case "Lower Version PvP" -> "Clicks, keystrokes and health for 1.8-style fights.";
            default -> "Saved by you.";
        };
    }

    /** Puts the modules back to how the active profile was saved. */
    static void revert() { apply(active); }

    static String active() { return active; }
    static boolean isCustom(String name) { return CUSTOM.contains(name); }
    static boolean modified() { return modified; }
    static void markModified() { modified = true; }

    static void apply(String name) {
        if (name == null || name.isBlank()) return;
        if (name.equals("Main")) {
            for (Module m : MODULES) m.on = m.defaultOn;
        } else if (name.equals("Minimal")) {
            enableOnly("FPS", "COORDS", "BACKGROUND", "ZOOM", "SPRINT", "LOWHP", "TOOL", "COMPASS");
        } else if (name.equals("Latest Version PvP")) {
            enableOnly("FPS", "PING", "COORDS", "BACKGROUND", "KEYSTROKES", "CPS", "ARMOR", "TARGET", "HEALTH",
                    "POTIONS", "ZOOM", "SPRINT", "SNEAK", "LOWHP", "FALL", "TOOL", "FIRE",
                    "DURABILITY", "TOTEMS", "GAPPLES", "PEARLS", "ARROWS", "SPEED", "DISTANCE");
        } else if (name.equals("Lower Version PvP")) {
            enableOnly("FPS", "PING", "COORDS", "BACKGROUND", "KEYSTROKES", "CPS", "ARMOR", "TARGET", "HEALTH",
                    "ZOOM", "SPRINT", "LOWHP", "FALL", "TOOL", "TOTEMS", "GAPPLES", "PEARLS", "ARROWS");
        } else if (CUSTOM.contains(name)) {
            String prefix = "profile." + encode(name) + ".";
            for (Module m : MODULES)
                m.on = Boolean.parseBoolean(SAVED.getProperty(prefix + m.name(), String.valueOf(m.defaultOn)));
        } else return;
        active = name;
        modified = false;
        Config.save();
        persist();
    }

    static boolean saveCurrent(String requestedName) {
        if (requestedName == null) return false;
        String name = requestedName.trim().replaceAll("[^A-Za-z0-9 _-]", "");
        if (name.isBlank() || name.length() > 24 || BUILT_INS.contains(name)) return false;
        String prefix = "profile." + encode(name) + ".";
        for (Module m : MODULES) SAVED.setProperty(prefix + m.name(), String.valueOf(m.on));
        if (!CUSTOM.contains(name)) CUSTOM.add(name);
        active = name;
        modified = false;
        persist();
        Config.save();
        return true;
    }

    static void delete(String name) {
        if (!CUSTOM.remove(name)) return;
        String prefix = "profile." + encode(name) + ".";
        for (Module m : MODULES) SAVED.remove(prefix + m.name());
        if (active.equals(name)) {
            active = "Main";
            for (Module m : MODULES) m.on = m.defaultOn;
            modified = false;
            Config.save();
        }
        persist();
    }

    private static void enableOnly(String... names) {
        java.util.Set<String> enabled = java.util.Set.of(names);
        for (Module m : MODULES) m.on = enabled.contains(m.name());
    }

    private static String encode(String name) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(name.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private static void persist() {
        SAVED.setProperty("profiles", String.join("\n", CUSTOM));
        SAVED.setProperty("active", active);
        try {
            Files.createDirectories(FILE.getParent());
            Path temp = FILE.resolveSibling(FILE.getFileName() + ".tmp");
            try (OutputStream out = Files.newOutputStream(temp)) {
                SAVED.store(out, "Rex Client profiles");
            }
            try {
                Files.move(temp, FILE, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temp, FILE, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException ignored) { }
    }
}
