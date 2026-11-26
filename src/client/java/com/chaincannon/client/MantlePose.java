package com.chaincannon.client;

import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.util.math.MathHelper;

/**
 * The pull-up pose, applied like {@link ClimbPose} on top of the vanilla angles (see {@code PlayerEntityModelMixin}). Keyframes over the
 * pull-up's progress: hanging (the climbing pose, so nothing snaps when it takes over), the hands catching the edge as the body lifts, the
 * body leaning over the edge with one knee coming up and over, standing up; over the last fifth it fades into the vanilla pose.
 */
public final class MantlePose {
    //                                        hang    catch   over    stand
    private static final float[] TIME = {0.0f, 0.3f, 0.58f, 0.8f};
    private static final float[] ARM = {-2.8f, -2.25f, -0.95f, -0.3f};
    private static final float[] ARM_ROLL = {0.18f, 0.12f, 0.25f, 0.08f};
    private static final float[] BODY = {0.0f, 0.18f, 0.5f, 0.12f};
    private static final float[] KNEE = {-0.32f, -0.7f, -1.65f, -0.45f};
    private static final float[] TRAIL = {-0.32f, -0.15f, 0.25f, 0.0f};

    private MantlePose() {
    }

    /** {@code f} is the pull-up's progress, 0..1. */
    public static void apply(PlayerEntityModel<?> model, float f) {
        float weight = f < 0.8f ? 1.0f : MathHelper.clamp((1.0f - f) / 0.2f, 0.0f, 1.0f);
        float arm = key(ARM, f);
        float body = key(BODY, f);
        set(model.rightArm, weight, arm, -0.05f, key(ARM_ROLL, f));
        set(model.leftArm, weight, arm, 0.05f, -key(ARM_ROLL, f));
        set(model.rightLeg, weight, key(KNEE, f), 0.0f, 0.05f);
        set(model.leftLeg, weight, key(TRAIL, f), 0.0f, -0.05f);
        model.body.pitch = MathHelper.lerp(weight, model.body.pitch, body);
        // leaning over the edge like a crouch: shoulders and hips follow the tilted body (vanilla's sneak offsets, scaled by the lean)
        float lean = body / 0.5f * weight;
        model.body.pivotY = MathHelper.lerp(weight, model.body.pivotY, 3.2f * lean);
        model.head.pivotY = MathHelper.lerp(weight, model.head.pivotY, 4.2f * lean);
        model.rightArm.pivotY = MathHelper.lerp(weight, model.rightArm.pivotY, 2.0f + 3.2f * lean);
        model.leftArm.pivotY = MathHelper.lerp(weight, model.leftArm.pivotY, 2.0f + 3.2f * lean);
        model.rightLeg.pivotY = MathHelper.lerp(weight, model.rightLeg.pivotY, 12.0f + 0.2f * lean);
        model.leftLeg.pivotY = MathHelper.lerp(weight, model.leftLeg.pivotY, 12.0f + 0.2f * lean);
        model.rightLeg.pivotZ = MathHelper.lerp(weight, model.rightLeg.pivotZ, 0.1f + 3.9f * lean);
        model.leftLeg.pivotZ = MathHelper.lerp(weight, model.leftLeg.pivotZ, 0.1f + 3.9f * lean);

        model.leftSleeve.copyTransform(model.leftArm);
        model.rightSleeve.copyTransform(model.rightArm);
        model.leftPants.copyTransform(model.leftLeg);
        model.rightPants.copyTransform(model.rightLeg);
        model.jacket.copyTransform(model.body);
        model.hat.copyTransform(model.head);
    }

    private static void set(ModelPart part, float weight, float pitch, float yaw, float roll) {
        part.pitch = MathHelper.lerp(weight, part.pitch, pitch);
        part.yaw = MathHelper.lerp(weight, part.yaw, yaw);
        part.roll = MathHelper.lerp(weight, part.roll, roll);
    }

    /** The keyframed value at progress f, eased between keys (held after the last one). */
    static float key(float[] values, float f) {
        if (f <= TIME[0]) {
            return values[0];
        }
        for (int i = 1; i < TIME.length; i++) {
            if (f <= TIME[i]) {
                float u = (f - TIME[i - 1]) / (TIME[i] - TIME[i - 1]);
                u = u * u * (3.0f - 2.0f * u);
                return MathHelper.lerp(u, values[i - 1], values[i]);
            }
        }
        return values[values.length - 1];
    }
}
