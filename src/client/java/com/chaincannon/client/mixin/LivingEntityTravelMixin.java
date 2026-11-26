package com.chaincannon.client.mixin;

import com.chaincannon.client.ClientChains;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The local player's movement while a grapple hook pulls them or while they hang on a chain line replaces vanilla movement
 * ({@link ClientChains#travel}); the server checks every position against its own state.
 */
@Mixin(LivingEntity.class)
abstract class LivingEntityTravelMixin {
    @Inject(method = "travel", at = @At("HEAD"), cancellable = true)
    private void chaincannon$hang(Vec3d movementInput, CallbackInfo ci) {
        if ((Object) this instanceof ClientPlayerEntity player && player.isMainPlayer() && ClientChains.travel(player)) {
            ci.cancel();
        }
    }
}
