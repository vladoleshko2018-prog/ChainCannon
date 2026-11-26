package com.chaincannon.client.mixin;

import com.chaincannon.client.ClientChains;
import com.chaincannon.config.CannonConfig;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A light widening of the view (up to 8 percent) while sliding fast on a chain line; off with {@code speedFov = false}. */
@Mixin(GameRenderer.class)
abstract class GameRendererMixin {
    @Inject(method = "getFov", at = @At("RETURN"), cancellable = true)
    private void chaincannon$speedFov(Camera camera, float tickDelta, boolean changingFov, CallbackInfoReturnable<Double> cir) {
        if (CannonConfig.get().speedFov) {
            float fx = ClientChains.speedFx(tickDelta);
            if (fx > 0.001f) {
                cir.setReturnValue(cir.getReturnValue() * (1.0 + 0.08 * fx));
            }
        }
        com.chaincannon.client.render.CannonMuzzle.fov(changingFov, cir.getReturnValue());   // the world's and the hand's, for the chain's start
    }
}
