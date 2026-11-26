package com.chaincannon.line;

import com.chaincannon.config.CannonConfig;
import net.minecraft.block.BlockState;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

/**
 * Anchor aim assist ({@code ledgeAssist}): a shot that hits the side of a block whose top is free and at most {@code ledgeAssistDistance}
 * above the hit point anchors on that top instead, just inside the upper edge. Chains then hang from the lip of a ledge or cliff, where a
 * climber can pull up over it. Shared by the server (where the hook lands) and the client's anchor preview, so the marker shows what happens.
 */
public final class LedgeAssist {
    /** How far in from the edge the anchor sits on the top face. */
    public static final double INSET = 0.2;

    private LedgeAssist() {
    }

    /** The hit, moved to the top edge when the assist applies; otherwise the hit unchanged. */
    public static BlockHitResult apply(World world, BlockHitResult hit, CannonConfig config) {
        if (!config.ledgeAssist || config.ledgeAssistDistance <= 0.0 || hit.getType() != HitResult.Type.BLOCK) {
            return hit;
        }
        Direction side = hit.getSide();
        if (!side.getAxis().isHorizontal()) {
            return hit;                                       // already a top (or bottom) face
        }
        BlockPos pos = hit.getBlockPos();
        if (solid(world, pos.up())) {
            return hit;                                       // the face goes on up: no edge within reach (a whole block above is beyond the clamp)
        }
        double rise = pos.getY() + 1.0 - hit.getPos().y;
        if (rise > config.ledgeAssistDistance) {
            return hit;
        }
        BlockState state = world.getBlockState(pos);
        if (!state.isSideSolidFullSquare(world, pos, Direction.UP)) {
            return hit;                                       // slabs, fences, stairs: no flat top to anchor on
        }
        Vec3d out = Vec3d.of(side.getVector());
        Vec3d point = new Vec3d(hit.getPos().x - out.x * INSET, pos.getY() + 1.0, hit.getPos().z - out.z * INSET);
        return new BlockHitResult(point, Direction.UP, pos, false);
    }

    private static boolean solid(World world, BlockPos pos) {
        return !world.getBlockState(pos).getCollisionShape(world, pos).isEmpty();
    }
}
