package com.chaincannon.client.mixin;

import com.chaincannon.client.ClimbPose;
import com.chaincannon.client.render.CannonMuzzle;
import com.chaincannon.client.render.FirstPersonClimb;
import com.chaincannon.client.ClientLines;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.item.HeldItemRenderer;
import net.minecraft.client.render.model.json.ModelTransformationMode;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.LivingEntity;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** First person while hanging: both bare arms reach up to the chain, hand over hand, instead of the held items. */
@Mixin(HeldItemRenderer.class)
abstract class HeldItemRendererMixin {
    @Inject(method = "renderItem(FLnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider$Immediate;Lnet/minecraft/client/network/ClientPlayerEntity;I)V",
            at = @At("HEAD"), cancellable = true)
    private void chaincannon$climbingArms(float tickDelta, MatrixStack matrices, VertexConsumerProvider.Immediate providers, ClientPlayerEntity player, int light,
                                         CallbackInfo ci) {
        CannonMuzzle.beginHands(matrices);
        com.chaincannon.client.ClientMantle.Run mantle = com.chaincannon.client.ClientMantle.of(player);
        if (mantle != null && !player.isInvisible() && mantle.progress(tickDelta) < 0.8f) {
            FirstPersonClimb.renderMantle(tickDelta, matrices, providers, player, light, mantle.progress(tickDelta));
            ci.cancel();
            return;
        }
        ClientLines.Ride ride = ClimbPose.hanging(player);
        if (ride != null && !player.isInvisible()) {
            FirstPersonClimb.render(tickDelta, matrices, providers, player, light, ride);
            ci.cancel();
        }
    }

    /** Where the cannon's muzzle is on screen, for the chain to start from it. */
    @Inject(method = "renderItem(Lnet/minecraft/entity/LivingEntity;Lnet/minecraft/item/ItemStack;Lnet/minecraft/client/render/model/json/ModelTransformationMode;ZLnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;I)V",
            at = @At("HEAD"))
    private void chaincannon$muzzle(LivingEntity entity, ItemStack stack, ModelTransformationMode mode, boolean leftHanded, MatrixStack matrices,
                                    VertexConsumerProvider providers, int light, CallbackInfo ci) {
        CannonMuzzle.heldItem(entity, stack, mode, leftHanded, matrices);
    }
}
