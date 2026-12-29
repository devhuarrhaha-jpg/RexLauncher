package dev.rex.client.mixin;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.rex.client.Boost;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = RenderSystem.class, remap = true)
public class FrameEndMixin {
    @Inject(method = "flipFrame", at = @At("TAIL"))
    private static void rex$endFrame(CallbackInfo ci) {
        Boost.endFrame();
        Boost.countFrame();
    }
}
