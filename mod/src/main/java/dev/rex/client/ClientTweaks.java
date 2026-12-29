package dev.rex.client;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Properties;

/** Reversible, crash-safe bridges from Rex modules to native Minecraft options. */
final class ClientTweaks {
    private static final Path RECOVERY_FILE = FabricLoader.getInstance().getConfigDir()
            .resolve("rexclient-tweaks-recovery.properties");
    private static final State<Double> HURT_SHAKE = new State<>();
    private static final State<Boolean> VIEW_BOBBING = new State<>();
    private static final State<Double> FOV_WARP = new State<>();
    private static final State<Double> NAUSEA_WARP = new State<>();
    private static final State<Double> DARKNESS_PULSE = new State<>();
    private static boolean recovered;

    private ClientTweaks() { }

    static void tick(Minecraft minecraft) {
        if (minecraft.options == null) return;
        if (!recovered) {
            recover(minecraft);
            recovered = true;
        }
        apply(minecraft.options.damageTiltStrength(), Module.NO_HURT_SHAKE.on, HURT_SHAKE, 0.0);
        apply(minecraft.options.bobView(), Module.NO_VIEW_BOBBING.on, VIEW_BOBBING, false);
        apply(minecraft.options.fovEffectScale(), Module.NO_FOV_WARP.on, FOV_WARP, 0.0);
        apply(minecraft.options.screenEffectScale(), Module.NO_NAUSEA_WARP.on, NAUSEA_WARP, 0.0);
        apply(minecraft.options.darknessEffectScale(), Module.NO_DARKNESS_PULSE.on, DARKNESS_PULSE, 0.0);
    }

    static void restoreAll(Minecraft minecraft) {
        if (minecraft.options == null) return;
        boolean changed = false;
        changed |= restore(minecraft.options.damageTiltStrength(), HURT_SHAKE);
        changed |= restore(minecraft.options.bobView(), VIEW_BOBBING);
        changed |= restore(minecraft.options.fovEffectScale(), FOV_WARP);
        changed |= restore(minecraft.options.screenEffectScale(), NAUSEA_WARP);
        changed |= restore(minecraft.options.darknessEffectScale(), DARKNESS_PULSE);
        if (changed) minecraft.options.save();
        persistRecovery();
    }

    private static <T> void apply(OptionInstance<T> option, boolean enabled, State<T> state, T forcedValue) {
        if (enabled) {
            if (!state.active) {
                state.original = option.get();
                state.active = true;
                // Write the recovery copy before touching the vanilla option. If the game
                // crashes immediately afterwards, the next launch restores the old value.
                if (!persistRecovery()) {
                    state.clear();
                    return;
                }
            }
            if (!forcedValue.equals(option.get())) option.set(forcedValue);
        } else if (restore(option, state)) {
            persistRecovery();
        }
    }

    private static <T> boolean restore(OptionInstance<T> option, State<T> state) {
        if (!state.active) return false;
        option.set(state.original);
        state.clear();
        return true;
    }

    private static void recover(Minecraft minecraft) {
        if (!Files.exists(RECOVERY_FILE)) return;
        Properties saved = new Properties();
        try (InputStream in = Files.newInputStream(RECOVERY_FILE)) {
            saved.load(in);
            boolean changed = false;
            changed |= restoreNumber(minecraft.options.damageTiltStrength(), saved, "hurtShake");
            changed |= restoreBoolean(minecraft.options.bobView(), saved, "viewBobbing");
            changed |= restoreNumber(minecraft.options.fovEffectScale(), saved, "fovWarp");
            changed |= restoreNumber(minecraft.options.screenEffectScale(), saved, "nauseaWarp");
            changed |= restoreNumber(minecraft.options.darknessEffectScale(), saved, "darknessPulse");
            if (changed) minecraft.options.save();
            Files.deleteIfExists(RECOVERY_FILE);
        } catch (IOException | IllegalArgumentException ignored) {
            // Keep the recovery file if it could not be read; a later startup can retry.
        }
    }

    private static boolean restoreNumber(OptionInstance<Double> option, Properties saved, String key) {
        String value = saved.getProperty(key);
        if (value == null) return false;
        try {
            option.set(Double.parseDouble(value));
            return true;
        } catch (NumberFormatException ignored) {
            return false;
        }
    }

    private static boolean restoreBoolean(OptionInstance<Boolean> option, Properties saved, String key) {
        String value = saved.getProperty(key);
        if (value == null || !(value.equalsIgnoreCase("true") || value.equalsIgnoreCase("false"))) return false;
        option.set(Boolean.parseBoolean(value));
        return true;
    }

    private static boolean persistRecovery() {
        Properties saved = new Properties();
        put(saved, "hurtShake", HURT_SHAKE);
        put(saved, "viewBobbing", VIEW_BOBBING);
        put(saved, "fovWarp", FOV_WARP);
        put(saved, "nauseaWarp", NAUSEA_WARP);
        put(saved, "darknessPulse", DARKNESS_PULSE);
        try {
            if (saved.isEmpty()) {
                Files.deleteIfExists(RECOVERY_FILE);
                return true;
            }
            Files.createDirectories(RECOVERY_FILE.getParent());
            Path temp = RECOVERY_FILE.resolveSibling(RECOVERY_FILE.getFileName() + ".tmp");
            try (OutputStream out = Files.newOutputStream(temp)) {
                saved.store(out, "Rex Client native option recovery; do not edit while the game is running");
            }
            try {
                Files.move(temp, RECOVERY_FILE, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temp, RECOVERY_FILE, StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (IOException ignored) {
            return false;
        }
    }

    private static void put(Properties properties, String key, State<?> state) {
        if (state.active && state.original != null) properties.setProperty(key, String.valueOf(state.original));
    }

    private static final class State<T> {
        private T original;
        private boolean active;
        private void clear() { original = null; active = false; }
    }
}
