package com.chaincannon.client.render;

import com.chaincannon.client.ClimbPose;
import com.chaincannon.client.ClientLines;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.render.entity.PlayerEntityRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;

/**
 * First-person arms while hanging from a chain: both arms come up from below the view and grip the chain above, one reaching higher while the
 * other pulls down, in step with the climb (the same phase the third-person pose uses). Drawn in the hand camera space (x right, y up, -z ahead).
 */
public final class FirstPersonClimb {
    private static final float SHOULDER_X = 0.36f;
    private static final float SHOULDER_Y = -0.62f;
    private static final float SHOULDER_Z = -0.62f;
    private static final float LEAN_FORWARD = -18.0f;
    private static final float LEAN_IN = 13.0f;
    private static final float STROKE = 0.16f;

    private FirstPersonClimb() {
    }

    public static void render(float tickDelta, MatrixStack matrices, VertexConsumerProvider.Immediate providers, ClientPlayerEntity player, int light,
                              ClientLines.Ride ride) {
        EntityRenderer<? super ClientPlayerEntity> renderer = MinecraftClient.getInstance().getEntityRenderDispatcher().getRenderer(player);
        if (!(renderer instanceof PlayerEntityRenderer playerRenderer)) {
            return;
        }
        float phase = ride.phase(tickDelta);
        float stroke = ClimbPose.stroke(ride);
        float idle = 0.015f * MathHelper.sin((player.age + tickDelta) * 0.08f);
        float slide = ride.slideBlend(tickDelta);
        float s = MathHelper.sin(phase) * stroke * (1.0f - slide);
        float together = 0.1f * slide;                         // sliding: both hands up together on the chain
        arm(matrices, providers, light, player, playerRenderer, true, s * STROKE + idle + together);
        arm(matrices, providers, light, player, playerRenderer, false, -s * STROKE - idle + together);
        providers.draw();
    }

    /**
     * First-person arms during a pull-up ({@code f} 0..0.8): still up on the chain at first, then both hands come forward onto the edge and push
     * down as the body rises over it, sinking out of view before the held items come back.
     */
    public static void renderMantle(float tickDelta, MatrixStack matrices, VertexConsumerProvider.Immediate providers, ClientPlayerEntity player, int light,
                                    float f) {
        EntityRenderer<? super ClientPlayerEntity> renderer = MinecraftClient.getInstance().getEntityRenderDispatcher().getRenderer(player);
        if (!(renderer instanceof PlayerEntityRenderer playerRenderer)) {
            return;
        }
        float push = MathHelper.clamp((f - 0.25f) / 0.5f, 0.0f, 1.0f);     // 0 hands on the chain, 1 pushed down on the edge
        push = push * push * (3.0f - 2.0f * push);
        float lift = MathHelper.lerp(push, 0.05f, -0.5f) - Math.max(0.0f, f - 0.65f) * 2.0f;
        float lean = MathHelper.lerp(push, LEAN_FORWARD, -70.0f);
        arm(matrices, providers, light, player, playerRenderer, true, lift, lean);
        arm(matrices, providers, light, player, playerRenderer, false, lift, lean);
        providers.draw();
    }

    private static void arm(MatrixStack matrices, VertexConsumerProvider providers, int light, ClientPlayerEntity player, PlayerEntityRenderer renderer,
                            boolean right, float lift) {
        arm(matrices, providers, light, player, renderer, right, lift, LEAN_FORWARD);
    }

    private static void arm(MatrixStack matrices, VertexConsumerProvider providers, int light, ClientPlayerEntity player, PlayerEntityRenderer renderer,
                            boolean right, float lift, float leanForward) {
        float side = right ? 1.0f : -1.0f;
        matrices.push();
        matrices.translate(side * SHOULDER_X, SHOULDER_Y + lift, SHOULDER_Z);
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(leanForward));
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(side * LEAN_IN));
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(180.0f));
        // The arm's model part is drawn from its shoulder pivot (x -5 right / +5 left, y 2 in model pixels); put that pivot at the origin.
        // (After the half turn above, the model's x runs the other way, hence +5 for the right arm.)
        matrices.translate(side * 5.0f / 16.0f, -2.0f / 16.0f, 0.0f);
        if (right) {
            renderer.renderRightArm(matrices, providers, light, player);
        } else {
            renderer.renderLeftArm(matrices, providers, light, player);
        }
        matrices.pop();
    }
}
