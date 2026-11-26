package com.chaincannon.client.mixin;

import com.chaincannon.client.ClientChains;
import com.chaincannon.config.CannonConfig;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.Camera;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.BlockView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A light camera tremble (a few centimetres) while the local player slides fast on a chain line; off with {@code cameraShake = false}. */
@Mixin(Camera.class)
abstract class CameraMixin {
    @Shadow
    protected abstract void setPos(Vec3d pos);

    @Inject(method = "update", at = @At("TAIL"))
    private void chaincannon$tremble(BlockView area, Entity focused, boolean thirdPerson, boolean inverseView, float tickDelta, CallbackInfo ci) {
        if (!CannonConfig.get().cameraShake || focused != MinecraftClient.getInstance().player) {
            return;
        }
        float fx = ClientChains.speedFx(tickDelta);
        if (fx < 0.01f) {
            return;
        }
        float t = focused.age + tickDelta;
        double a = 0.025 * fx;
        Vec3d pos = ((Camera) (Object) this).getPos();
        setPos(pos.add(a * MathHelper.sin(t * 2.9f) * MathHelper.sin(t * 1.3f), a * MathHelper.sin(t * 3.7f + 1.0f), a * MathHelper.sin(t * 2.3f + 2.0f)));
    }
}
