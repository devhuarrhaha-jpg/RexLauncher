package dev.rex.client.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.resource.CrossFrameResourcePool;
import dev.rex.client.Boost;
import dev.rex.client.Effects;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.toasts.ToastManager;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Decides once per frame whether the HUD is rebuilt, and runs the screen effects after the world is drawn. */
@Mixin(GameRenderer.class)
public class FrameMixin {
    @Shadow @Final private CrossFrameResourcePool resourcePool;

    @Inject(method = "render", at = @At("HEAD"))
    private void rex$begin(DeltaTracker delta, boolean world, CallbackInfo ci) { Boost.beginFrame(); }

    @Inject(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;doEntityOutline()V", shift = At.Shift.AFTER))
    private void rex$effects(DeltaTracker delta, boolean world, CallbackInfo ci) { Effects.apply(resourcePool); }

    @WrapOperation(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/Gui;render(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/client/DeltaTracker;)V"))
    private void rex$hud(Gui gui, GuiGraphics g, DeltaTracker d, Operation<Void> draw) { if (!Boost.reuseHud()) draw.call(gui, g, d); }

    @WrapOperation(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/Gui;renderSavingIndicator(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/client/DeltaTracker;)V"))
    private void rex$saving(Gui gui, GuiGraphics g, DeltaTracker d, Operation<Void> draw) { if (!Boost.reuseHud()) draw.call(gui, g, d); }

    @WrapOperation(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/Gui;renderDebugOverlay(Lnet/minecraft/client/gui/GuiGraphics;)V"))
    private void rex$debug(Gui gui, GuiGraphics g, Operation<Void> draw) { if (!Boost.reuseHud()) draw.call(gui, g); }

    @WrapOperation(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/components/toasts/ToastManager;render(Lnet/minecraft/client/gui/GuiGraphics;)V"))
    private void rex$toasts(ToastManager toasts, GuiGraphics g, Operation<Void> draw) { if (!Boost.reuseHud()) draw.call(toasts, g); }
}
