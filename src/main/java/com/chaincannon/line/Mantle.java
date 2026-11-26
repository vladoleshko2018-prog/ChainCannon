package com.chaincannon.line;

import com.chaincannon.registry.ModTags;
import net.minecraft.block.BlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityDimensions;
import net.minecraft.entity.EntityPose;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

/**
 * Pulling up over the edge at the top of a chain (a mantle): where the player may stand, and the way there. Shared by the server (which decides
 * and checks), the client (which moves its own player along the same path) and the gametests.
 * <p>
 * A standing spot is looked for within {@link #SEARCH} blocks around the anchor block and up to {@link #SEARCH} above it (its own top included).
 * A spot is valid when the block below has a full solid top, the standing body fits (two free blocks of height, no other player in it), nothing
 * in or under the body is a liquid or in {@code #chaincannon:mantle_hazards} (fire, magma, cactus, berry bushes, powder snow...), the spot is at
 * least {@link #MIN_RISE} above the feet, and the whole way there is free of blocks. Of the valid spots, the nearest to the player wins.
 * The way there rises straight up beside the edge and then steps over onto the spot; if that is blocked, a straight line is tried.
 */
public final class Mantle {
    /** Blocks around (and above) the anchor block searched for a standing spot. */
    public static final int SEARCH = 2;
    /** A pull-up climbs: the spot must be at least this much higher than the feet. */
    public static final double MIN_RISE = 0.5;
    /** The path is checked against blocks every this many blocks. */
    public static final double CHECK_STEP = 0.1;
    /** Slack around the body when checking the path (the hanging body may touch the wall it hangs against). */
    private static final double PATH_SLACK = 0.05;

    private Mantle() {
    }

    /**
     * The way up: from the hanging feet up to {@code via}, across at that height to above the spot, and down onto it ({@code to}). With
     * {@code via == to} it is a straight line.
     */
    public record Path(Vec3d from, Vec3d via, Vec3d to) {
        private Vec3d over() {
            return new Vec3d(this.to.x, this.via.y, this.to.z);
        }

        public double length() {
            return this.from.distanceTo(this.via) + this.via.distanceTo(over()) + over().distanceTo(this.to);
        }

        /** The feet after the fraction {@code s} (0..1) of the path's length, without easing. */
        public Vec3d point(double s) {
            Vec3d[] p = {this.from, this.via, over(), this.to};
            double total = length();
            if (total < 1.0E-6) {
                return this.to;
            }
            double d = MathHelper.clamp(s, 0.0, 1.0) * total;
            for (int i = 0; i < 3; i++) {
                double leg = p[i].distanceTo(p[i + 1]);
                if (d <= leg || i == 2) {
                    return leg < 1.0E-6 ? p[i + 1] : p[i].lerp(p[i + 1], Math.min(1.0, d / leg));
                }
                d -= leg;
            }
            return this.to;
        }

        /** The feet at the fraction {@code f} (0..1) of the pull-up's time: eased, slow off the chain, fast in the middle, gentle onto the spot. */
        public Vec3d at(double f) {
            double e = MathHelper.clamp(f, 0.0, 1.0);
            return point(e * e * (3.0 - 2.0 * e));
        }
    }

    /**
     * Which end of the chain a and b the hands at {@code t} are within {@code reach} of, if it is a top end a climber could go over: +1 for b,
     * -1 for a, 0 for neither. An end is a top end unless it lies clearly (half a block) lower than the other one; level chains have two.
     */
    public static int topEnd(Vec3d a, Vec3d b, double sag, double t, double reach) {
        Vec3d hands = LineGeometry.point(a, b, sag, t);
        double toA = hands.distanceTo(a);
        double toB = hands.distanceTo(b);
        boolean aTop = a.y >= b.y - 0.5 && toA <= reach;
        boolean bTop = b.y >= a.y - 0.5 && toB <= reach;
        if (aTop && bTop) {
            return toA <= toB ? -1 : 1;
        }
        return aTop ? -1 : bTop ? 1 : 0;
    }

    /** A place to stand and the way there. */
    public record Spot(BlockPos feet, Vec3d stand, Path path) {
    }

    /** In {@code #chaincannon:mantle_hazards} or lava. */
    public static boolean hazard(BlockState state) {
        return state.isIn(ModTags.MANTLE_HAZARDS) || state.getFluidState().isIn(FluidTags.LAVA);
    }

    /** The standing body with its feet at {@code feet}, a hair smaller so that touching a wall or the ground is not a collision. */
    public static Box body(Entity entity, Vec3d feet) {
        EntityDimensions d = entity.getDimensions(EntityPose.STANDING);
        Box box = d.getBoxAt(feet);
        return new Box(box.minX + 0.01, box.minY + 0.01, box.minZ + 0.01, box.maxX - 0.01, box.maxY - 0.01, box.maxZ - 0.01);
    }

    /** Another (living, non-spectator) player is in the box. */
    public static boolean occupied(World world, Entity self, Box box) {
        return !world.getEntitiesByClass(PlayerEntity.class, box, p -> p != self && p.isAlive() && !p.isSpectator()).isEmpty();
    }

    /** Whether a player can stand with the feet in this block, ignoring the way there. */
    public static boolean standable(World world, Entity player, BlockPos feet) {
        BlockPos below = feet.down();
        BlockState ground = world.getBlockState(below);
        if (!ground.isSideSolidFullSquare(world, below, Direction.UP) || hazard(ground)) {
            return false;
        }
        Box box = body(player, Vec3d.ofBottomCenter(feet));
        // nothing liquid or hazardous in the body's blocks (a little wider, so a cactus beside the spot counts too)
        Box around = box.expand(0.1, 0.0, 0.1);
        for (BlockPos pos : BlockPos.iterate(BlockPos.ofFloored(around.minX, around.minY, around.minZ), BlockPos.ofFloored(around.maxX, around.maxY, around.maxZ))) {
            BlockState state = world.getBlockState(pos);
            if (hazard(state) || (!state.getFluidState().isEmpty() && pos.getY() >= feet.getY())) {
                return false;
            }
        }
        return world.isSpaceEmpty(player, box) && !occupied(world, player, box);
    }

    /** True if the body can travel the whole path without touching a block. */
    public static boolean free(World world, Entity player, Path path) {
        int n = Math.max(1, MathHelper.ceil(path.length() / CHECK_STEP));
        for (int i = 0; i <= n; i++) {
            Box box = body(player, path.point(i / (double) n)).expand(-PATH_SLACK, 0.0, -PATH_SLACK);
            if (!world.isSpaceEmpty(player, box)) {
                return false;
            }
        }
        return true;
    }

    /** Up beside the edge, across and down onto the spot, or failing that straight there; null if neither way is free. */
    public static @Nullable Path route(World world, Entity player, Vec3d from, Vec3d stand) {
        Path upAndOver = new Path(from, new Vec3d(from.x, Math.max(from.y, stand.y) + 0.1, from.z), stand);
        if (free(world, player, upAndOver)) {
            return upAndOver;
        }
        Path straight = new Path(from, stand, stand);
        return free(world, player, straight) ? straight : null;
    }

    /**
     * The nearest valid spot for a player whose feet are at {@code from} to be pulled up onto, around and above {@code anchor}, or null if
     * there is none.
     */
    public static @Nullable Spot find(World world, Entity player, BlockPos anchor, Vec3d from) {
        Spot best = null;
        double bestD = Double.MAX_VALUE;
        for (int dy = 0; dy <= SEARCH; dy++) {
            for (int dx = -SEARCH; dx <= SEARCH; dx++) {
                for (int dz = -SEARCH; dz <= SEARCH; dz++) {
                    BlockPos feet = anchor.add(dx, dy, dz);
                    Vec3d stand = Vec3d.ofBottomCenter(feet);
                    if (stand.y < from.y + MIN_RISE) {
                        continue;
                    }
                    double d = stand.squaredDistanceTo(from);
                    if (d >= bestD || !standable(world, player, feet)) {
                        continue;
                    }
                    Path path = route(world, player, from, stand);
                    if (path != null) {
                        best = new Spot(feet.toImmutable(), stand, path);
                        bestD = d;
                    }
                }
            }
        }
        return best;
    }
}
