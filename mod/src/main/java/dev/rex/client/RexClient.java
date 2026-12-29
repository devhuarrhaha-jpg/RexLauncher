package dev.rex.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import org.lwjgl.glfw.GLFW;
import net.minecraft.client.gui.screens.DeathScreen;
import java.nio.file.Files;
import java.nio.file.Path;

public class RexClient implements ClientModInitializer {
    private static KeyMapping menuKey, zoomKey, copyKey, shareKey, waypointKey, watchKey, sneakKey, phoneKey;
    private static boolean addedVision, forcedSprint, wasSneakEnabled = true;
    private static boolean autoRespawnRequested;
    private static final Path AUTO_RESPAWN_FLAG = FabricLoader.getInstance().getConfigDir().resolve("rex-autorespawn");

    /** Pressing the menu key again closes Rex screens. */
    static boolean isMenuKey(net.minecraft.client.input.KeyEvent e) { return menuKey != null && menuKey.matches(e); }

    static boolean isPhoneKey(net.minecraft.client.input.KeyEvent e) { return phoneKey != null && phoneKey.matches(e); }

    static java.util.List<KeyMapping> keys() {
        return java.util.List.of(menuKey, zoomKey, waypointKey, copyKey, shareKey, sneakKey, watchKey, phoneKey);
    }

    public static boolean zooming() {
        return Module.ZOOM.on && zoomKey != null && zoomKey.isDown();
    }

    private static float zoom = 1;
    private static long zoomAt;

    public static float zoomFactor() {
        long now = System.nanoTime();
        float step = Math.min(1f, (now - zoomAt) / 80_000_000f);
        zoomAt = now;
        zoom += ((zooming() ? RexSettings.zoomStrength : 1f) - zoom) * step;
        return zoom;
    }

    @Override
    public void onInitializeClient() {
        Config.load();
        ProfileManager.load();
        // Migrate the older standalone rexui.jar auto-respawn sentinel into the real module config.
        if (Files.exists(AUTO_RESPAWN_FLAG)) {
            Module.AUTO_RESPAWN.on = true;
            ProfileManager.markModified();
            Config.save();
            try { Files.deleteIfExists(AUTO_RESPAWN_FLAG); } catch (java.io.IOException ignored) { }
        }
        WaypointManager.load();
        menuKey = bind("key.rexclient.menu", GLFW.GLFW_KEY_RIGHT_SHIFT);
        zoomKey = bind("key.rexclient.zoom", GLFW.GLFW_KEY_C);
        copyKey = bind("key.rexclient.copy", GLFW.GLFW_KEY_J);
        shareKey = bind("key.rexclient.share", GLFW.GLFW_KEY_U);
        waypointKey = bind("key.rexclient.waypoint", GLFW.GLFW_KEY_K);
        watchKey = bind("key.rexclient.stopwatch", GLFW.GLFW_KEY_H);
        sneakKey = bind("key.rexclient.sneak", GLFW.GLFW_KEY_N);
        phoneKey = bind("key.rexclient.phone", GLFW.GLFW_KEY_O);
        Fun.init();
        net.fabricmc.fabric.api.client.rendering.v1.LivingEntityFeatureRendererRegistrationCallback.EVENT.register((type, renderer, layers, context) -> {
            if (renderer instanceof net.minecraft.client.renderer.entity.player.AvatarRenderer<?> players) layers.register(new WearLayer(players));
        });
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("rexclient", "hud"),
                (g, delta) -> Hud.render(g));
        ClientTickEvents.END_CLIENT_TICK.register(RexClient::tick);
        ClientLifecycleEvents.CLIENT_STOPPING.register(ClientTweaks::restoreAll);
    }

    private static KeyMapping bind(String name, int key) {
        return KeyBindingHelper.registerKeyBinding(
                new KeyMapping(name, InputConstants.Type.KEYSYM, key, KeyMapping.Category.MISC));
    }

    private static void tick(Minecraft mc) {
        ClientTweaks.tick(mc);
        Boost.clientTick();
        Social.tick(mc);
        Wear.tick(mc);
        while (menuKey.consumeClick()) {
            mc.setScreen(new MenuScreen());
        }
        while (phoneKey.consumeClick()) if (Module.PHONE.on) mc.setScreen(new Phone());

        boolean deathScreen = mc.player != null && mc.screen instanceof DeathScreen;
        if (deathScreen && Module.AUTO_RESPAWN.on && !autoRespawnRequested) {
            mc.player.respawn();
            autoRespawnRequested = true;
        } else if (!deathScreen) {
            autoRespawnRequested = false;
        }

        if (mc.player == null) {
            addedVision = false;
            return;
        }

        Alerts.tick(mc);
        Stats.tick(mc);
        if (wasSneakEnabled && !Module.SNEAK.on) Stats.resetSneak(mc);
        wasSneakEnabled = Module.SNEAK.on;
        while (copyKey.consumeClick()) Stats.copyCoords(mc);
        while (shareKey.consumeClick()) Stats.shareCoords(mc);
        while (waypointKey.consumeClick()) Stats.toggleWaypoint(mc);
        while (watchKey.consumeClick()) Stats.toggleStopwatch();
        while (sneakKey.consumeClick()) { if (Module.SNEAK.on) Stats.toggleSneak(mc); }

        if (Module.FULLBRIGHT.on) {
            if (addedVision || !mc.player.hasEffect(MobEffects.NIGHT_VISION)) {
                mc.player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 400, 0, false, false, false));
                addedVision = true;
            }
        } else if (addedVision) {
            mc.player.removeEffect(MobEffects.NIGHT_VISION);
            addedVision = false;
        }

        if (Module.SPRINT.on && mc.screen == null && mc.options.keyUp.isDown()) {
            mc.options.keySprint.setDown(true);
            forcedSprint = true;
        } else if (forcedSprint) {
            mc.options.keySprint.setDown(false);
            forcedSprint = false;
        }
    }
}
