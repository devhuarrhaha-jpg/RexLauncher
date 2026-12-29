package dev.rex.client.mixin;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuFence;
import dev.rex.client.Boost;
import net.minecraft.client.renderer.MappableRingBuffer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Remembers which frame last used each slot instead of giving every slot its own fence. */
@Mixin(MappableRingBuffer.class)
public class RingBufferMixin {
    @Shadow @Final private GpuBuffer[] buffers;
    @Shadow @Final private GpuFence[] fences;
    @Shadow private int current;
    @Unique private final long[] rex$usedIn = new long[3];

    @Inject(method = "currentBuffer", at = @At("HEAD"))
    private void rex$wait(CallbackInfoReturnable<GpuBuffer> cir) {
        if (rex$usedIn[current] != 0) {
            Boost.await(rex$usedIn[current]);
            rex$usedIn[current] = 0;
        }
    }

    @Inject(method = "rotate", at = @At("HEAD"), cancellable = true)
    private void rex$rotate(CallbackInfo ci) {
        if (!Boost.shareFences()) return;
        if (fences[current] != null) {
            fences[current].close();
            fences[current] = null;
        }
        rex$usedIn[current] = Boost.frame();
        current = (current + 1) % 3;
        ci.cancel();
    }
}
