package com.chaincannon.client.render;

import com.chaincannon.chain.CannonHand;
import com.chaincannon.chain.Rope;
import com.chaincannon.entity.GrappleHookEntity;
import com.chaincannon.entity.HookState;
import com.chaincannon.registry.ModItems;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.Frustum;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.item.ItemRenderer;
import net.minecraft.client.render.model.json.ModelTransformationMode;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Arm;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Draws a hook (its item model, turned to point away from the player, or into the block it holds) and the chain from the player's hands or
 * cannon to the hook. The renderer culls by the span of the whole chain, so a chain whose ends are both off screen is not drawn, and a chain
 * beyond view distance is not drawn at all.
 */
public class GrappleHookRenderer extends EntityRenderer<GrappleHookEntity> {
    private static final ItemStack HOOK = new ItemStack(ModItems.GRAPPLING_HOOK);
    /** How far behind the hook's centre the chain is fastened (its eye). */
    private static final double EYE_BACK = 0.3;
    private static final float HOOK_SCALE = 0.75f;
    private final ItemRenderer items;

    public GrappleHookRenderer(EntityRendererFactory.Context context) {
        super(context);
        this.items = context.getItemRenderer();
        this.shadowRadius = 0.0f;
    }

    @Override
    public Identifier getTexture(GrappleHookEntity entity) {
        return ChainMesh.TEXTURE;
    }

    @Override
    public boolean shouldRender(GrappleHookEntity hook, Frustum frustum, double x, double y, double z) {
        if (!hook.shouldRender(x, y, z)) {
            return false;
        }
        Entity owner = hook.getOwner();
        Box box = hook.getBoundingBox();
        if (owner != null) {
            box = box.union(owner.getBoundingBox());
        }
        return frustum.isVisible(box.expand(2.0));
    }

    @Override
    public void render(GrappleHookEntity hook, float yaw, float tickDelta, MatrixStack matrices, VertexConsumerProvider providers, int light) {
        Vec3d origin = hook.getLerpedPos(tickDelta);
        Entity owner = hook.getOwner();
        HookState state = hook.getState();
        Vec3d direction;
        Vec3d anchor = owner instanceof PlayerEntity player ? anchor(player, hook, tickDelta) : null;
        if (state == HookState.ATTACHED && !hook.hasTargetEntity()) {
            direction = Vec3d.of(hook.getFace().getVector()).negate();
        } else if (anchor != null && anchor.squaredDistanceTo(origin) > 0.01) {
            direction = origin.subtract(anchor).normalize();
        } else {
            direction = hook.getVelocity().lengthSquared() > 1.0E-4 ? hook.getVelocity().normalize() : new Vec3d(0.0, 0.0, -1.0);
        }

        if (anchor != null && state != HookState.BROKEN) {
            Vec3d eye = origin.subtract(direction.multiply(EYE_BACK));
            Vector3f a = anchor.subtract(origin).toVector3f();
            Vector3f b = eye.subtract(origin).toVector3f();
            // The chain length is measured from the player's grip; the chain is drawn from the hands or the muzzle. Keep the same slack.
            float span = (float) anchor.distanceTo(eye);
            float length = span;
            if (state == HookState.ATTACHED) {
                double gripSpan = Rope.grip(owner.getLerpedPos(tickDelta), owner).distanceTo(eye);
                length = span + (float) Math.max(0.0, hook.getLerpedLength(tickDelta) - gripSpan);
            }
            float since = hook.getTicksSinceAttach(tickDelta);
            float wobble = state == HookState.ATTACHED && since < 40.0f
                    ? 0.22f * (float) Math.exp(-since / 9.0f) * MathHelper.sin(since * 1.15f) * MathHelper.clamp(a.distance(b) / 4.0f, 0.0f, 1.0f)
                    : 0.0f;
            Camera camera = this.dispatcher.camera;
            boolean detailed = camera == null || camera.getPos().squaredDistanceTo(origin.lerp(anchor, 0.5)) < ChainMesh.DETAIL_DISTANCE * ChainMesh.DETAIL_DISTANCE;
            ChainMesh.draw(providers.getBuffer(RenderLayer.getEntityCutoutNoCull(ChainMesh.TEXTURE)), matrices.peek(), hook.getWorld(), origin, a, b,
                    length, wobble, detailed);
        }

        matrices.push();
        matrices.multiply(new Quaternionf().rotationTo(new Vector3f(0.0f, 0.0f, -1.0f), direction.toVector3f()));
        matrices.scale(HOOK_SCALE, HOOK_SCALE, HOOK_SCALE);
        this.items.renderItem(HOOK, ModelTransformationMode.NONE, light, OverlayTexture.DEFAULT_UV, matrices, providers, hook.getWorld(), hook.getId());
        matrices.pop();
        super.render(hook, yaw, tickDelta, matrices, providers, light);
    }

    /**
     * Where the chain meets its player: between the raised hands while hanging, otherwise at the cannon's muzzle. In first person the point is
     * placed relative to the camera so the chain comes out of the held cannon on screen.
     */
    public static Vec3d anchor(PlayerEntity player, GrappleHookEntity hook, float tickDelta) {
        MinecraftClient client = MinecraftClient.getInstance();
        boolean hanging = false;                          // grapple chains are held at the cannon; only chain lines are hung from
        Hand hand = CannonHand.holding(player, hook.getHand());       // the hand that fired, or the one the cannon moved to
        if (hand == null) {
            // no cannon in either hand: from the chest
            float yaw = MathHelper.lerpAngleDegrees(tickDelta, player.prevBodyYaw, player.bodyYaw) * MathHelper.RADIANS_PER_DEGREE;
            return player.getLerpedPos(tickDelta).add(0.0, player.isInSneakingPose() ? 1.0 : 1.25, 0.0)
                    .add(-MathHelper.sin(yaw) * 0.25, 0.0, MathHelper.cos(yaw) * 0.25);
        }
        Arm arm = CannonHand.arm(player, hand);
        float side = arm == Arm.RIGHT ? 1.0f : -1.0f;
        if (player == client.getCameraEntity() && client.options.getPerspective().isFirstPerson()) {
            Camera camera = client.gameRenderer.getCamera();
            Vec3d muzzle = CannonMuzzle.firstPerson(player, arm, camera);
            if (muzzle != null && !hanging) {
                return muzzle;
            }
            Vec3d forward = Vec3d.fromPolar(camera.getPitch(), camera.getYaw());
            Vec3d right = forward.crossProduct(new Vec3d(0.0, 1.0, 0.0));
            right = right.lengthSquared() < 1.0E-6 ? new Vec3d(1.0, 0.0, 0.0) : right.normalize();
            Vec3d up = right.crossProduct(forward).normalize();
            if (hanging) {
                return camera.getPos().add(forward.multiply(0.8)).add(up.multiply(0.03));   // between the hands (see FirstPersonClimb)
            }
            return camera.getPos().add(forward.multiply(0.95)).add(right.multiply(0.42 * side)).add(up.multiply(-0.36));
        }
        Vec3d muzzle = hanging ? null : CannonMuzzle.thirdPerson(player, arm, player.getStackInHand(hand), tickDelta);
        if (muzzle != null) {
            return muzzle;
        }
        // the model was not drawn lately (out of view): about where the muzzle is
        Vec3d feet = player.getLerpedPos(tickDelta);
        float bodyYaw = MathHelper.lerpAngleDegrees(tickDelta, player.prevBodyYaw, player.bodyYaw) * MathHelper.RADIANS_PER_DEGREE;
        Vec3d forward = new Vec3d(-MathHelper.sin(bodyYaw), 0.0, MathHelper.cos(bodyYaw));
        Vec3d right = new Vec3d(-MathHelper.cos(bodyYaw), 0.0, -MathHelper.sin(bodyYaw));
        if (hanging) {
            return feet.add(0.0, 2.05, 0.0).add(forward.multiply(0.12));
        }
        double y = player.isInSneakingPose() ? 0.75 : 0.9;
        return feet.add(0.0, y, 0.0).add(forward.multiply(0.95)).add(right.multiply(0.36 * side));
    }
}
