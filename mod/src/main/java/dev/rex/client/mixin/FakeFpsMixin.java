package dev.rex.client.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.rex.client.Fun;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.debug.DebugEntryFps;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Fake FPS lies on the F3 screen too. */
@Mixin(DebugEntryFps.class)
public class FakeFpsMixin {
    @WrapOperation(method = "display", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;getFps()I"))
    private int rex$fake(Minecraft mc, Operation<Integer> real) { return Fun.fps(mc); }
}
