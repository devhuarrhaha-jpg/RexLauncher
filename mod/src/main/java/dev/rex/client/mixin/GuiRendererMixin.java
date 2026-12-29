package dev.rex.client.mixin;

import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.rex.client.Boost;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.gui.render.state.GuiRenderState;
import net.minecraft.client.renderer.MappableRingBuffer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.util.List;
import java.util.Map;

/** Keeps the finished HUD geometry on the graphics card and draws it again until it is due for a rebuild. */
@Mixin(GuiRenderer.class)
public abstract class GuiRendererMixin {
    @Shadow @Final GuiRenderState renderState;
    @Shadow @Final private List<?> draws;
    @Shadow @Final private List<?> meshesToDraw;
    @Shadow @Final private Map<VertexFormat, MappableRingBuffer> vertexBuffers;
    @Shadow private int firstDrawIndexAfterBlur;
    @Shadow private void prepare() { }
    @Shadow private void draw(GpuBufferSlice fog) { }
    @Shadow private void clearUnusedOversizedItemRenderers() { }

    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void rex$render(GpuBufferSlice fog, CallbackInfo ci) {
        if (Boost.reuseHud() && Boost.held()) {
            renderState.reset();
            draw(fog);
            ci.cancel();
            return;
        }
        if (Boost.held()) rex$release();
        if (!Boost.cachingHud()) return;
        prepare();
        draw(fog);
        renderState.reset();
        clearUnusedOversizedItemRenderers();
        Boost.setHeld(true);
        ci.cancel();
    }

    @Unique
    private void rex$release() {
        for (MappableRingBuffer b : vertexBuffers.values()) b.rotate();
        draws.clear();
        meshesToDraw.clear();
        firstDrawIndexAfterBlur = Integer.MAX_VALUE;
        Boost.setHeld(false);
    }
}
