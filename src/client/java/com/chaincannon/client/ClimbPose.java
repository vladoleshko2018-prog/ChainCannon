package com.chaincannon.client;

import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.MathHelper;
import org.jetbrains.annotations.Nullable;

/**
 * The hand-over-hand pose, applied on top of the vanilla player model angles (see {@code PlayerEntityModelMixin}): both arms up on the chain,
 * one reaching while the other pulls, in step with how fast the chain is climbed; legs slightly bent and alternating; a still, gently swaying
 * hang when the player does not climb. Armor, sleeves and capes follow the model parts, so they need nothing extra.
 */
public final class ClimbPose {
    /** Arm pitch with the hand straight above the shoulder is -PI; a little less leans the hands forward onto the chain. */
    private static final float ARM_UP = -2.8f;
    private static final float ARM_REACH = 0.42f;
    private static final float ARM_IN = 0.18f;
    private static final float LEG_BEND = -0.32f;
    private static final float LEG_SWING = 0.22f;
    /** Slide pose: hands together straight over the head, legs straight and trailing. */
    private static final float SLIDE_ARM_UP = -3.05f;
    private static final float SLIDE_ARM_IN = 0.32f;
    private static final float SLIDE_LEG = 0.12f;
    /** Speed along the chain (blocks per tick) at which the animation runs at full stroke. */
    private static final float FULL_RATE = 0.1f;

    private ClimbPose() {
    }

    /** The chain line the player hangs on right now, or null. */
    public static ClientLines.@Nullable Ride hanging(PlayerEntity player) {
        ClientLines.Ride ride = ClientLines.ride(player);
        if (ride == null || player.isFallFlying() || player.hasVehicle()) {
            return null;
        }
        return ride;
    }

    /** How strongly the climbing stroke plays, 0 (hanging still) to 1. */
    public static float stroke(ClientLines.Ride ride) {
        return MathHelper.clamp(ride.rate() / FULL_RATE, 0.0f, 1.0f);
    }

    /**
     * Applies the pose. {@code slide} (0..1) blends from climbing/hanging to the slide pose: both hands together on the chain right above the
     * head, the body stretched, the legs straight and together, trailing a little; nothing alternates any more.
     */
    public static void apply(PlayerEntityModel<?> model, float phase, float stroke, float age, float slide) {
        float s = MathHelper.sin(phase) * (1.0f - slide);
        float idle = 0.04f * MathHelper.sin(age * 0.08f) * (1.0f - slide);
        float shiver = 0.03f * MathHelper.sin(age * 1.7f) * slide;     // the chain hums under a fast slide

        model.rightArm.pitch = MathHelper.lerp(slide, ARM_UP, SLIDE_ARM_UP) + ARM_REACH * s * stroke + idle + shiver;
        model.leftArm.pitch = MathHelper.lerp(slide, ARM_UP, SLIDE_ARM_UP) - ARM_REACH * s * stroke - idle + shiver;
        model.rightArm.yaw = -0.1f * (1.0f - slide);
        model.leftArm.yaw = 0.1f * (1.0f - slide);
        model.rightArm.roll = MathHelper.lerp(slide, ARM_IN, SLIDE_ARM_IN);
        model.leftArm.roll = -MathHelper.lerp(slide, ARM_IN, SLIDE_ARM_IN);

        model.rightLeg.pitch = MathHelper.lerp(slide, LEG_BEND, SLIDE_LEG) - LEG_SWING * s * stroke + idle;
        model.leftLeg.pitch = MathHelper.lerp(slide, LEG_BEND, SLIDE_LEG) + LEG_SWING * s * stroke - idle;
        model.rightLeg.yaw = 0.0f;
        model.leftLeg.yaw = 0.0f;
        model.rightLeg.roll = 0.05f * (1.0f - slide);
        model.leftLeg.roll = -0.05f * (1.0f - slide);

        // Undo the crouch (sneak = hang still): a hanging body is straight.
        model.body.pitch = 0.0f;
        model.body.pivotY = 0.0f;
        model.head.pivotY = 0.0f;
        model.rightArm.pivotY = 2.0f;
        model.leftArm.pivotY = 2.0f;
        model.rightLeg.pivotY = 12.0f;
        model.leftLeg.pivotY = 12.0f;
        model.rightLeg.pivotZ = 0.1f;
        model.leftLeg.pivotZ = 0.1f;

        copy(model.leftSleeve, model.leftArm);
        copy(model.rightSleeve, model.rightArm);
        copy(model.leftPants, model.leftLeg);
        copy(model.rightPants, model.rightLeg);
        copy(model.jacket, model.body);
        copy(model.hat, model.head);
    }

    private static void copy(ModelPart to, ModelPart from) {
        to.copyTransform(from);
    }
}
