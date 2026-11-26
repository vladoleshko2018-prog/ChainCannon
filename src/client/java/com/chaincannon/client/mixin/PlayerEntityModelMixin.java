package com.chaincannon.client.mixin;

import com.chaincannon.client.ClimbPose;
import com.chaincannon.client.ClientLines;
import com.chaincannon.client.render.CannonMuzzle;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The hand-over-hand climbing pose for every player (local and remote, third person; the first-person arms are in HeldItemRendererMixin).
 * Applied after vanilla's angles, so armor and cape layers, which copy these parts, follow without help.
 */
@Mixin(PlayerEntityModel.class)
abstract class PlayerEntityModelMixin {
    @Shadow
    @Final
    private boolean thinArms;

    @Inject(method = "setAngles(Lnet/minecraft/entity/LivingEntity;FFFFF)V", at = @At("TAIL"))
    private void chaincannon$climbPose(LivingEntity entity, float limbAngle, float limbDistance, float age, float headYaw, float headPitch, CallbackInfo ci) {
        if (!(entity instanceof PlayerEntity player)) {
            return;
        }
        float tickDelta = MinecraftClient.getInstance().getRenderTickCounter().getTickDelta(true);
        com.chaincannon.client.ClientMantle.Run mantle = com.chaincannon.client.ClientMantle.of(player);
        if (mantle != null) {
            com.chaincannon.client.MantlePose.apply((PlayerEntityModel<?>) (Object) this, mantle.progress(tickDelta));
            return;
        }
        ClientLines.Ride ride = ClimbPose.hanging(player);
        if (ride == null) {
            return;
        }
        ClimbPose.apply((PlayerEntityModel<?>) (Object) this, ride.phase(tickDelta), ClimbPose.stroke(ride), age, ride.slideBlend(tickDelta));
    }

    /** After every pose (vanilla's and the climb and pull-up poses above): the arm angles, for the chain to start at the held cannon. */
    @Inject(method = "setAngles(Lnet/minecraft/entity/LivingEntity;FFFFF)V", at = @At("TAIL"))
    private void chaincannon$armsForMuzzle(LivingEntity entity, float limbAngle, float limbDistance, float age, float headYaw, float headPitch, CallbackInfo ci) {
        if (entity instanceof PlayerEntity player) {
            CannonMuzzle.posed(player, (PlayerEntityModel<?>) (Object) this, this.thinArms, limbDistance, age, headYaw, headPitch);
        }
    }
}
