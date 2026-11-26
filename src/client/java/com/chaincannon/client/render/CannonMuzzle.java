package com.chaincannon.client.render;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.client.render.model.json.ModelTransformationMode;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Arm;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Where the muzzle of a held cannon is, so the chain comes out of it: the front of the barrel in the cannon model, carried through the same
 * transforms the game used to draw the cannon in that hand.
 * <ul>
 *   <li>First person: the hand's matrix is caught when the cannon is drawn (equip, swing and sway included), then moved from the hand's fixed
 *   field of view into the world's.</li>
 *   <li>Third person and other players: the arm angles are caught when the player model is posed (walk, swing, sneak, riding and the mod's own
 *   poses included), then the arm, the held-item offset and the cannon's display transform are applied like the held item layer does.</li>
 * </ul>
 * Both catches are one frame old at most; when one is missing (hand hidden, model not drawn) the caller falls back to a fixed offset.
 */
public final class CannonMuzzle {
    /** The front of the barrel in the cannon model (pixels / 16): the middle of the muzzle ring, where the hook sits. */
    private static final Vector3f MUZZLE = new Vector3f(8.0f / 16.0f, 10.0f / 16.0f, 0.0f);

    private static final Matrix4f HANDS_INVERSE = new Matrix4f();
    private static final Vector3f[] VIEW = {new Vector3f(), new Vector3f()};
    private static final int[] VIEW_AGE = {Integer.MIN_VALUE, Integer.MIN_VALUE};
    private static double handFov = 70.0;
    private static double worldFov = 70.0;

    /** A player's arm angles: pivot x, y, z, pitch, yaw, roll for the right arm, then the left; the slim-arm flag; the age they were caught at. */
    private record Pose(float[] arms, boolean thin, int age) {
    }

    private static final Map<PlayerEntity, Pose> POSES = new WeakHashMap<>();

    private CannonMuzzle() {
    }

    // ---------------------------------------------------------------- catching (mixins)

    public static void fov(boolean world, double fov) {
        if (world) {
            worldFov = fov;
        } else {
            handFov = fov;
        }
    }

    /** First person, before the hands are drawn: the matrix the hand transforms start from (view bobbing and hurt tilt; the world has them too). */
    public static void beginHands(MatrixStack matrices) {
        HANDS_INVERSE.set(matrices.peek().getPositionMatrix()).invert();
    }

    /** A held item is drawn; for the local player's cannon in first person, remember where its muzzle is in view space. */
    public static void heldItem(LivingEntity entity, ItemStack stack, ModelTransformationMode mode, boolean leftHanded, MatrixStack matrices) {
        if (!mode.isFirstPerson() || !stack.isOf(com.chaincannon.registry.ModItems.CHAIN_CANNON) || entity != MinecraftClient.getInstance().player) {
            return;
        }
        MatrixStack local = new MatrixStack();
        local.peek().getPositionMatrix().set(HANDS_INVERSE).mul(matrices.peek().getPositionMatrix());
        Vector3f view = muzzleIn(local, stack, entity, mode, leftHanded);
        int i = leftHanded ? 1 : 0;
        VIEW[i].set(view);
        VIEW_AGE[i] = entity.age;
    }

    /** The player model was posed for drawing (not for the first-person arm, which is posed with all zeros). */
    public static void posed(PlayerEntity player, PlayerEntityModel<?> model, boolean thinArms, float limbDistance, float age, float headYaw,
                             float headPitch) {
        if (age == 0.0f && limbDistance == 0.0f && headYaw == 0.0f && headPitch == 0.0f) {
            return;                                                    // PlayerEntityRenderer.renderArm: not the pose seen in the world
        }
        float[] arms = new float[12];
        put(arms, 0, model.rightArm);
        put(arms, 6, model.leftArm);
        POSES.put(player, new Pose(arms, thinArms, player.age));
    }

    private static void put(float[] to, int at, ModelPart part) {
        to[at] = part.pivotX;
        to[at + 1] = part.pivotY;
        to[at + 2] = part.pivotZ;
        to[at + 3] = part.pitch;
        to[at + 4] = part.yaw;
        to[at + 5] = part.roll;
    }

    // ---------------------------------------------------------------- answers (renderer)

    /** First person: the muzzle of the cannon in the {@code arm} hand, in world space, or null if it was not drawn last frame. */
    public static @Nullable Vec3d firstPerson(PlayerEntity player, Arm arm, Camera camera) {
        int i = arm == Arm.LEFT ? 1 : 0;
        if (Math.abs(player.age - VIEW_AGE[i]) > 1) {
            return null;
        }
        // Same spot on screen in the world's projection: scale x and y by the ratio of the two fields of view, keep the depth.
        double k = Math.tan(Math.toRadians(worldFov) * 0.5) / Math.tan(Math.toRadians(handFov) * 0.5);
        Vector3f view = new Vector3f((float) (VIEW[i].x * k), (float) (VIEW[i].y * k), VIEW[i].z);
        camera.getRotation().transform(view);
        return camera.getPos().add(view.x, view.y, view.z);
    }

    /** Third person and other players: the muzzle of {@code stack} held on the {@code arm} side, or null if the model was not posed lately. */
    public static @Nullable Vec3d thirdPerson(PlayerEntity player, Arm arm, ItemStack stack, float tickDelta) {
        Pose pose = POSES.get(player);
        if (pose == null || Math.abs(player.age - pose.age()) > 1) {
            return null;
        }
        boolean left = arm == Arm.LEFT;
        float[] a = pose.arms();
        int at = left ? 6 : 0;
        float scale = player.getScale();
        float bodyYaw = MathHelper.lerpAngleDegrees(tickDelta, player.prevBodyYaw, player.bodyYaw);
        MatrixStack m = new MatrixStack();
        // LivingEntityRenderer: scale, turn to the body yaw, flip, the player renderer's 0.9375, model origin
        m.scale(scale, scale, scale);
        m.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(180.0f - bodyYaw));
        m.scale(-0.9375f, -0.9375f, 0.9375f);
        m.translate(0.0f, -1.501f, 0.0f);
        // PlayerEntityModel.setArmAngle (slim arms sit half a pixel in), then HeldItemFeatureRenderer's turn and offset into the hand
        float pivotX = a[at] + (pose.thin() ? (left ? -0.5f : 0.5f) : 0.0f);
        m.translate(pivotX / 16.0f, a[at + 1] / 16.0f, a[at + 2] / 16.0f);
        m.multiply(new Quaternionf().rotationZYX(a[at + 5], a[at + 4], a[at + 3]));
        m.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-90.0f));
        m.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(180.0f));
        m.translate((left ? -1.0f : 1.0f) / 16.0f, 0.125f, -0.625f);
        Vector3f p = muzzleIn(m, stack, player, left ? ModelTransformationMode.THIRD_PERSON_LEFT_HAND : ModelTransformationMode.THIRD_PERSON_RIGHT_HAND, left);
        // PlayerEntityRenderer.getPositionOffset: a sneaking player is drawn 2 pixels lower
        double down = player.isInSneakingPose() ? scale * 2.0 / 16.0 : 0.0;
        return player.getLerpedPos(tickDelta).add(p.x, p.y - down, p.z);
    }

    /** The muzzle through the cannon's display transform for {@code mode} (as ItemRenderer applies it), then through {@code matrices}. */
    private static Vector3f muzzleIn(MatrixStack matrices, ItemStack stack, LivingEntity entity, ModelTransformationMode mode, boolean leftHanded) {
        MinecraftClient client = MinecraftClient.getInstance();
        matrices.push();
        client.getItemRenderer().getModel(stack, entity.getWorld(), entity, entity.getId()).getTransformation().getTransformation(mode)
                .apply(leftHanded, matrices);
        matrices.translate(-0.5f, -0.5f, -0.5f);
        Vector3f p = matrices.peek().getPositionMatrix().transformPosition(new Vector3f(MUZZLE));
        matrices.pop();
        return p;
    }
}
