package dev.rex.client.mixin;

import dev.rex.client.Wear;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.Avatar;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Swaps in Rex capes after Minecraft has read the player's own skin. */
@Mixin(AvatarRenderer.class)
public class CapeMixin {
    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/Avatar;Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;F)V", at = @At("TAIL"))
    private void rex$dress(Avatar who, AvatarRenderState state, float delta, CallbackInfo ci) { Wear.dress(state, who.getUUID()); }
}
