package dev.rex.client.mixin;

import dev.rex.client.Logo;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Player.class)
public class NameMixin {
    @Inject(method = "getDisplayName", at = @At("RETURN"), cancellable = true)
    private void rex$logo(CallbackInfoReturnable<Component> cir) {
        Minecraft mc = Minecraft.getInstance();
        if (Logo.on() && (Object) this == mc.player) cir.setReturnValue(Logo.prefix(cir.getReturnValue()));
    }
}
