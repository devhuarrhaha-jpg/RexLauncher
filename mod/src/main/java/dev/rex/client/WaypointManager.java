package dev.rex.client;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/** Persistent, named waypoints for the client. */
final class WaypointManager {
    record Waypoint(String name, String dimension, int x, int y, int z) { }

    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("rexclient-waypoints.properties");
    private static final List<Waypoint> ENTRIES = new ArrayList<>();
    private static int activeIndex = -1;

    private WaypointManager() { }

    static void load() {
        ENTRIES.clear();
        activeIndex = -1;
        if (!Files.exists(FILE)) return;
        Properties p = new Properties();
        try (InputStream in = Files.newInputStream(FILE)) {
            p.load(in);
            int count = Math.clamp(Integer.parseInt(p.getProperty("count", "0")), 0, 100);
            for (int i = 0; i < count; i++) {
                String prefix = "waypoint." + i + ".";
                String name = p.getProperty(prefix + "name", "Waypoint " + (i + 1));
                String dimension = p.getProperty(prefix + "dimension", "");
                int x = Integer.parseInt(p.getProperty(prefix + "x", "0"));
                int y = Integer.parseInt(p.getProperty(prefix + "y", "0"));
                int z = Integer.parseInt(p.getProperty(prefix + "z", "0"));
                ENTRIES.add(new Waypoint(name, dimension, x, y, z));
            }
            activeIndex = Integer.parseInt(p.getProperty("active", "-1"));
            if (activeIndex < 0 || activeIndex >= ENTRIES.size()) activeIndex = -1;
        } catch (IOException | NumberFormatException ignored) {
            ENTRIES.clear();
            activeIndex = -1;
        }
    }

    static List<Waypoint> entries() { return List.copyOf(ENTRIES); }
    static int activeIndex() { return activeIndex; }
    static Waypoint active() {
        return activeIndex >= 0 && activeIndex < ENTRIES.size() ? ENTRIES.get(activeIndex) : null;
    }

    static int addCurrent(Minecraft mc) {
        if (mc.player == null || mc.level == null || ENTRIES.size() >= 100) return -1;
        BlockPos pos = mc.player.blockPosition();
        for (int i = 0; i < ENTRIES.size(); i++) { // same spot: reuse it
            Waypoint w = ENTRIES.get(i);
            if (sameDimension(mc, w) && w.x() == pos.getX() && w.y() == pos.getY() && w.z() == pos.getZ()) {
                setActive(i);
                return i;
            }
        }
        int number = 1;
        String name;
        do {
            name = "Waypoint " + number++;
        } while (containsName(name));
        ENTRIES.add(new Waypoint(name, mc.level.dimension().identifier().toString(), pos.getX(), pos.getY(), pos.getZ()));
        activeIndex = ENTRIES.size() - 1;
        save();
        return activeIndex;
    }

    static void rename(int index, String name) {
        if (index < 0 || index >= ENTRIES.size() || name.isBlank()) return;
        Waypoint w = ENTRIES.get(index);
        ENTRIES.set(index, new Waypoint(name.trim(), w.dimension(), w.x(), w.y(), w.z()));
        save();
    }

    static void setActive(int index) {
        activeIndex = index >= 0 && index < ENTRIES.size() ? index : -1;
        save();
    }

    static void remove(int index) {
        if (index < 0 || index >= ENTRIES.size()) return;
        ENTRIES.remove(index);
        if (ENTRIES.isEmpty()) activeIndex = -1;
        else if (activeIndex == index) activeIndex = -1;
        else if (activeIndex > index) activeIndex--;
        save();
    }

    static boolean sameDimension(Minecraft mc, Waypoint waypoint) {
        return mc.level != null && waypoint != null && waypoint.dimension().equals(mc.level.dimension().identifier().toString());
    }

    static double distance(Minecraft mc, Waypoint waypoint) {
        if (mc.player == null || waypoint == null) return 0;
        double dx = waypoint.x() + 0.5 - mc.player.getX();
        double dz = waypoint.z() + 0.5 - mc.player.getZ();
        return Math.hypot(dx, dz);
    }

    private static boolean containsName(String name) {
        return ENTRIES.stream().anyMatch(w -> w.name().equalsIgnoreCase(name));
    }

    private static void save() {
        Properties p = new Properties();
        p.setProperty("count", String.valueOf(ENTRIES.size()));
        p.setProperty("active", String.valueOf(activeIndex));
        for (int i = 0; i < ENTRIES.size(); i++) {
            Waypoint w = ENTRIES.get(i);
            String prefix = "waypoint." + i + ".";
            p.setProperty(prefix + "name", w.name());
            p.setProperty(prefix + "dimension", w.dimension());
            p.setProperty(prefix + "x", String.valueOf(w.x()));
            p.setProperty(prefix + "y", String.valueOf(w.y()));
            p.setProperty(prefix + "z", String.valueOf(w.z()));
        }
        try {
            Files.createDirectories(FILE.getParent());
            Path temp = FILE.resolveSibling(FILE.getFileName() + ".tmp");
            try (OutputStream out = Files.newOutputStream(temp)) {
                p.store(out, "Rex Client waypoints");
            }
            try {
                Files.move(temp, FILE, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temp, FILE, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException ignored) { }
    }
}
