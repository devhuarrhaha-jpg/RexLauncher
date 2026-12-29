package dev.rex.client;

import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelTargetBundle;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.resources.Identifier;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Full-screen effects. Any number can run at once; each works on the result of the one before. */
public final class Effects {
    static final Map<Module, String> ALL = new EnumMap<>(Module.class);
    private static final Set<String> BROKEN = new HashSet<>();
    private static Module chaos;
    private static long chaosAt;

    static {
        ALL.put(Module.FX_TRIP, "trip");
        ALL.put(Module.FX_KALEIDO, "kaleido");
        ALL.put(Module.FX_BLACKHOLE, "blackhole");
        ALL.put(Module.FX_TUNNEL, "tunnel");
        ALL.put(Module.FX_MELT, "melt");
        ALL.put(Module.FX_MATRIX, "matrix");
        ALL.put(Module.FX_DISCO, "disco");
        ALL.put(Module.FX_COMIC, "comic");
        ALL.put(Module.FX_PIXELS, "pixels");
        ALL.put(Module.FX_VHS, "vhs");
        ALL.put(Module.FX_THERMAL, "thermal");
        ALL.put(Module.FX_DEEPFRY, "deepfry");
        ALL.put(Module.FX_GLITCH, "glitch");
        ALL.put(Module.FX_DRUNK, "drunk");
        ALL.put(Module.FX_FISHEYE, "fisheye");
        ALL.put(Module.FX_UPSIDE, "upside");
    }

    private Effects() { }

    static void allOff() {
        for (Module m : ALL.keySet()) m.on = false;
        Module.CHAOS.on = false;
    }

    /** The effect chaos mode picked, or null. */
    static Module chaos() { return Module.CHAOS.on ? chaos : null; }
    static float chaosLeft() { return 1 - (System.currentTimeMillis() - chaosAt) / (RexSettings.chaosSeconds * 1000f); }

    public static void apply(GraphicsResourceAllocator pool) {
        Minecraft mc = Minecraft.getInstance();
        List<String> run = new ArrayList<>();
        for (var e : ALL.entrySet()) if (e.getKey().on) run.add(e.getValue());
        if (Module.CHAOS.on && !mc.isPaused()) {
            long now = System.currentTimeMillis();
            if (chaos == null || now - chaosAt > RexSettings.chaosSeconds * 1000L) {
                List<Module> all = new ArrayList<>(ALL.keySet());
                all.remove(chaos);
                chaos = all.get(mc.level.random.nextInt(all.size()));
                chaosAt = now;
            }
        }
        if (Module.CHAOS.on && chaos != null && !chaos.on) run.add(ALL.get(chaos));
        for (String name : run) {
            if (BROKEN.contains(name)) continue;
            PostChain chain = mc.getShaderManager().getPostChain(Identifier.fromNamespaceAndPath("rexclient", name), LevelTargetBundle.MAIN_TARGETS);
            if (chain == null) BROKEN.add(name); // the reason is already in the log, so don't ask every frame
            else chain.process(mc.getMainRenderTarget(), pool);
        }
    }

    static Set<String> broken() { return BROKEN; }
}
