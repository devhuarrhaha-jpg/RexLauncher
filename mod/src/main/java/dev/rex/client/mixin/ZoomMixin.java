package dev.rex.client.mixin;

import dev.rex.client.RexClient;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GameRenderer.class)
public class ZoomMixin {
    @Inject(method = "getFov", at = @At("RETURN"), cancellable = true)
    private void rex$zoom(CallbackInfoReturnable<Float> cir) {
        cir.setReturnValue(cir.getReturnValueF() / RexClient.zoomFactor());
    }
}
