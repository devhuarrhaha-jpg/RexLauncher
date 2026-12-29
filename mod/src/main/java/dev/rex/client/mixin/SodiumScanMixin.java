package dev.rex.client.mixin;

import dev.rex.client.Boost;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager", remap = false)
public class SodiumScanMixin {
    @Inject(method = "tickVisibleRenders", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void rex$oncePerTick(CallbackInfo ci) {
        if (Boost.skipSpriteScan()) ci.cancel();
    }
}
