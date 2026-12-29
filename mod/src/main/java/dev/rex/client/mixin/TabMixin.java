package dev.rex.client.mixin;

import dev.rex.client.Logo;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PlayerTabOverlay.class)
public class TabMixin {
    @Inject(method = "getNameForDisplay", at = @At("RETURN"), cancellable = true)
    private void rex$logo(PlayerInfo info, CallbackInfoReturnable<Component> cir) {
        Minecraft mc = Minecraft.getInstance();
        if (Logo.on() && mc.player != null && mc.getConnection() != null
                && info == mc.getConnection().getPlayerInfo(mc.player.getUUID()))
            cir.setReturnValue(Logo.prefix(cir.getReturnValue()));
    }
}
