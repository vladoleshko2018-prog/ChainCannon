package com.chaincannon.client;

import com.chaincannon.config.CannonConfig;
import com.chaincannon.item.CannonMode;
import com.chaincannon.line.ChainLines;
import com.chaincannon.line.LedgeAssist;
import com.chaincannon.registry.ModComponents;
import com.chaincannon.registry.ModItems;
import com.chaincannon.registry.ModTags;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.block.BlockState;
import net.minecraft.block.ShapeContext;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemStack;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import org.jetbrains.annotations.Nullable;

/**
 * Chain line mode's anchor preview ({@code anchorPreview}): while the cannon is held in chain line mode, a thin translucent line runs to where
 * the anchor would go (after the ledge assist) and a small marker sits there, coloured by what would happen: valid, too far, blocked (the chain
 * from the first anchor would pass through a block, or be too short), or unhookable. One raycast per client tick, no longer than the cannon's
 * range plus a little; drawing is two dozen line vertices.
 */
public final class AnchorPreview {
    public enum Status {
        VALID(0xE070E080), TOO_FAR(0xE0FFA030), BLOCKED(0xE0FF4040), UNHOOKABLE(0xE0707078);

        final int color;

        Status(int color) {
            this.color = color;
        }
    }

    private static @Nullable Vec3d target;
    private static Status status = Status.VALID;

    private AnchorPreview() {
    }

    /** Where the anchor would go if the cannon fired now (chain line mode), or null. */
    public static @Nullable Vec3d target() {
        return target;
    }

    public static Status status() {
        return status;
    }

    public static void tick(MinecraftClient client) {
        target = null;
        ClientPlayerEntity player = client.player;
        CannonConfig config = CannonConfig.get();
        if (player == null || client.world == null || !config.anchorPreview || ClientLines.ride(player) != null) {
            return;
        }
        ItemStack cannon = player.getMainHandStack().isOf(ModItems.CHAIN_CANNON) ? player.getMainHandStack() : player.getOffHandStack();
        if (!cannon.isOf(ModItems.CHAIN_CANNON) || ModComponents.mode(cannon) != CannonMode.CHAIN_LINE) {
            return;
        }
        double range = ModComponents.range(cannon);
        Vec3d eye = player.getEyePos();
        HitResult raw = player.raycast(range + 4.0, 1.0f, false);
        if (!(raw instanceof BlockHitResult block) || raw.getType() != HitResult.Type.BLOCK) {
            target = eye.add(player.getRotationVec(1.0f).multiply(range));
            status = Status.TOO_FAR;
            return;
        }
        BlockHitResult hit = LedgeAssist.apply(client.world, block, config);
        BlockPos pos = hit.getBlockPos();
        BlockState state = client.world.getBlockState(pos);
        target = hit.getPos().add(Vec3d.of(hit.getSide().getVector()).multiply(ChainLines.FACE_OFFSET));
        if (state.isAir() || state.isIn(ModTags.UNHOOKABLE) || state.getCollisionShape(client.world, pos).isEmpty()) {
            status = Status.UNHOOKABLE;
        } else if (eye.distanceTo(target) > range) {
            status = Status.TOO_FAR;
        } else {
            Vec3d pending = ClientLines.pendingAnchor();
            boolean blocked = false;
            if (pending != null) {
                double span = pending.distanceTo(target);
                blocked = span < config.minAnchorDistance || span > range || sightBlocked(client, pending, target, pos);
            }
            status = blocked ? Status.BLOCKED : Status.VALID;
        }
    }

    private static boolean sightBlocked(MinecraftClient client, Vec3d from, Vec3d to, BlockPos targetBlock) {
        BlockHitResult hit = client.world.raycast(new RaycastContext(from, to, RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE,
                ShapeContext.absent()));
        if (hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(targetBlock)) {
            return false;
        }
        return hit.getPos().squaredDistanceTo(from) > 0.6 * 0.6;    // the first anchor's own block does not count
    }

    public static void render(WorldRenderContext context) {
        MinecraftClient client = MinecraftClient.getInstance();
        Vec3d at = target;
        if (at == null || client.player == null || context.matrixStack() == null || context.consumers() == null) {
            return;
        }
        Vec3d camera = context.camera().getPos();
        MatrixStack matrices = context.matrixStack();
        VertexConsumerProvider providers = context.consumers();
        VertexConsumer lines = providers.getBuffer(RenderLayer.getLines());
        MatrixStack.Entry entry = matrices.peek();
        int color = status.color;
        // the line starts a little ahead of the eye (so it does not cut through the view) and ends at the marker
        Vec3d eye = client.player.getCameraPosVec(context.tickCounter().getTickDelta(false));
        Vec3d dir = at.subtract(eye);
        double length = dir.length();
        if (length > 1.6) {
            Vec3d start = eye.add(dir.multiply(1.2 / length)).add(0.0, -0.25, 0.0);
            line(lines, entry, start.subtract(camera), at.subtract(camera), color);
        }
        // the marker: a small cross on all three axes
        Vec3d c = at.subtract(camera);
        double s = 0.2;
        line(lines, entry, c.add(-s, 0.0, 0.0), c.add(s, 0.0, 0.0), color);
        line(lines, entry, c.add(0.0, -s, 0.0), c.add(0.0, s, 0.0), color);
        line(lines, entry, c.add(0.0, 0.0, -s), c.add(0.0, 0.0, s), color);
    }

    private static void line(VertexConsumer buffer, MatrixStack.Entry entry, Vec3d a, Vec3d b, int color) {
        Vec3d n = b.subtract(a).normalize();
        buffer.vertex(entry, (float) a.x, (float) a.y, (float) a.z).color(color).normal(entry, (float) n.x, (float) n.y, (float) n.z);
        buffer.vertex(entry, (float) b.x, (float) b.y, (float) b.z).color(color).normal(entry, (float) n.x, (float) n.y, (float) n.z);
    }
}
