package com.chaincannon.client.mixin;

import com.chaincannon.client.ClimbPose;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.feature.HeldItemFeatureRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Both hands are on the chain while hanging, so held items (the cannon, a torch...) are not drawn in them in third person. */
@Mixin(HeldItemFeatureRenderer.class)
abstract class HeldItemFeatureRendererMixin {
    @Inject(method = "render(Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;ILnet/minecraft/entity/LivingEntity;FFFFFF)V",
            at = @At("HEAD"), cancellable = true)
    private void chaincannon$handsOnChain(MatrixStack matrices, VertexConsumerProvider providers, int light, LivingEntity entity, float limbAngle,
                                         float limbDistance, float tickDelta, float age, float headYaw, float headPitch, CallbackInfo ci) {
        if (entity instanceof PlayerEntity player && ClimbPose.hanging(player) != null) {
            ci.cancel();
        }
    }
}
