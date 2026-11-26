package com.chaincannon.mixin;

import com.chaincannon.chain.ChainManager;
import com.chaincannon.line.LineRiders;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** No fall damage while pulled, for a short grace after a pull, or while hanging on a chain line. */
@Mixin(PlayerEntity.class)
abstract class PlayerFallDamageMixin {
    @Inject(method = "handleFallDamage", at = @At("HEAD"), cancellable = true)
    private void chaincannon$noFallOnChain(float fallDistance, float damageMultiplier, DamageSource source, CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof ServerPlayerEntity player
                && (ChainManager.climbSession(player) != null || ChainManager.inFallGrace(player) || LineRiders.isRiding(player))) {
            cir.setReturnValue(false);
        }
    }
}
