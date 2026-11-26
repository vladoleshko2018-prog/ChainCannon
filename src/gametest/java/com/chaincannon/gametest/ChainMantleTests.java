package com.chaincannon.gametest;

import com.chaincannon.chain.ChainManager;
import com.chaincannon.chain.Rope;
import com.chaincannon.config.CannonConfig;
import com.chaincannon.line.ChainLine;
import com.chaincannon.line.ChainLines;
import com.chaincannon.line.LedgeAssist;
import com.chaincannon.line.LineGeometry;
import com.chaincannon.line.LineRide;
import com.chaincannon.line.LineRiders;
import com.chaincannon.line.Mantle;
import com.chaincannon.line.Mantling;
import com.chaincannon.net.ChainNetworking;
import com.chaincannon.net.ReleasePayload;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import static com.chaincannon.gametest.ChainTestKit.anchor;
import static com.chaincannon.gametest.ChainTestKit.done;
import static com.chaincannon.gametest.ChainTestKit.lineOwnedBy;
import static com.chaincannon.gametest.ChainTestKit.simulateClient;

/**
 * Pulling up over the edge at the top of a chain (mantling), in every mode and failure case, and the ledge assist for anchors. The scene: a
 * stone cliff (x 5..6, y 1..5, z 2..4, its top at relative y 6) and a low post at (0,2,3), with a chain from the post's east face up to the
 * cliff's west face at (5,5,3). The climber grabs near the post, so climbing on goes up to the cliff.
 */
public class ChainMantleTests implements FabricGameTest {
    static final BlockPos POST = new BlockPos(0, 2, 3);
    static final BlockPos ANCHOR = new BlockPos(5, 5, 3);
    static final double TOP = 6.0;

    /** The cliff, with {@code top} as its top layer. */
    static void cliff(TestContext ctx, Block top) {
        for (int x = 5; x <= 6; x++) {
            for (int y = 1; y <= 5; y++) {
                for (int z = 2; z <= 4; z++) {
                    ctx.setBlockState(new BlockPos(x, y, z), y == 5 ? top : Blocks.STONE);
                }
            }
        }
        ctx.setBlockState(POST, Blocks.STONE);
    }

    /** Builds the scene and a climber whose hands are on the chain near the post. */
    static ServerPlayerEntity climber(TestContext ctx, Block top) {
        cliff(ctx, top);
        ServerPlayerEntity player = ChainTestKit.player(ctx, ctx.getAbsolute(new Vec3d(2.5, 2.0, 3.5)), 0.0f);
        boolean made = ChainLines.create(player, ctx.getWorld(), anchor(ctx, POST, Direction.EAST), anchor(ctx, ANCHOR, Direction.WEST),
                player.getMainHandStack());
        ctx.assertTrue(made, "the chain up to the cliff is made");
        ChainLine line = lineOwnedBy(player);
        Vec3d hands = LineGeometry.point(line.a(), line.b(), line.sag(), 0.35);
        player.refreshPositionAndAngles(hands.x, hands.y - LineRide.GRIP_Y, hands.z, -90.0f, 0.0f);
        return player;
    }

    /** Grab at tick 2, climb on from tick 3; every tick the client moves the player and no part of them is ever inside a block. */
    static void climbOn(TestContext ctx, ServerPlayerEntity player) {
        ctx.runAtEveryTick(() -> {
            simulateClient(player);
            if (!player.isRemoved() && player.isAlive()) {
                ctx.assertTrue(ctx.getWorld().isSpaceEmpty(player, player.getBoundingBox().contract(0.02)), "never inside a block");
            }
        });
        ctx.runAtTick(2, () -> ctx.assertTrue(LineRiders.grab(player), "grabbed the chain"));
        ctx.runAtTick(3, () -> ChainNetworking.handleInput(player, Rope.IN_UP));
    }

    static Vec3d rel(TestContext ctx, ServerPlayerEntity player) {
        return player.getPos().subtract(ctx.getAbsolute(Vec3d.ZERO));
    }

    static void standsOnTop(TestContext ctx, ServerPlayerEntity player) {
        Vec3d at = rel(ctx, player);
        ctx.assertFalse(LineRiders.isRiding(player), "off the chain");
        ctx.assertFalse(Mantling.isMantling(player), "the pull-up is over");
        ctx.assertTrue(Math.abs(at.y - TOP) < 0.05 && at.x > 5.0 && at.x < 7.0 && at.z > 2.0 && at.z < 5.0, "standing on the cliff top (at " + at + ")");
        ctx.assertTrue(player.getHealth() == player.getMaxHealth(), "unhurt");
    }

    static void staysHanging(TestContext ctx, ServerPlayerEntity player) {
        ctx.assertTrue(LineRiders.isRiding(player), "still hanging on the chain (never dropped)");
        ctx.assertFalse(Mantling.isMantling(player), "no pull-up");
    }

    /** Every tick until the end of the test: this player never starts a pull-up (other tests run at the same time, so no global counts). */
    static void neverMantles(TestContext ctx, ServerPlayerEntity player) {
        ctx.runAtEveryTick(() -> ctx.assertFalse(Mantling.isMantling(player), "never starts a pull-up"));
    }

    // ---------------------------------------------------------------- where the player ends up

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 120)
    public void mantleOntoFlatTop(TestContext ctx) {
        ServerPlayerEntity player = climber(ctx, Blocks.STONE);
        climbOn(ctx, player);
        ctx.runAtTick(100, () -> {
            standsOnTop(ctx, player);
            done(ctx);
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 120)
    public void mantleOntoLedgeBesideTheAnchor(TestContext ctx) {
        ServerPlayerEntity player = climber(ctx, Blocks.STONE);
        ctx.setBlockState(new BlockPos(5, 6, 3), Blocks.WHITE_CARPET);       // the anchor block's own top is no place to stand
        ctx.setBlockState(new BlockPos(6, 6, 3), Blocks.WHITE_CARPET);
        climbOn(ctx, player);
        ctx.runAtTick(100, () -> {
            standsOnTop(ctx, player);
            Vec3d at = rel(ctx, player);
            ctx.assertTrue(at.z < 3.0 || at.z > 4.0, "on the ledge beside the anchor, not on its covered top (z " + at.z + ")");
            done(ctx);
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 120)
    public void anotherPlayerInTheSpotIsAvoided(TestContext ctx) {
        ServerPlayerEntity player = climber(ctx, Blocks.STONE);
        ServerPlayerEntity standing = ChainTestKit.player(ctx, ctx.getAbsolute(new Vec3d(5.5, TOP, 3.5)), 0.0f);
        climbOn(ctx, player);
        ctx.runAtTick(100, () -> {
            standsOnTop(ctx, player);
            ctx.assertTrue(player.getPos().distanceTo(standing.getPos()) > 0.5, "took the nearest free spot, not the other player's");
            done(ctx);
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 140)
    public void aPlayerSteppingIntoTheSpotMidMantleIsAvoided(TestContext ctx) {
        ServerPlayerEntity player = climber(ctx, Blocks.STONE);
        ServerPlayerEntity other = ChainTestKit.player(ctx, ctx.getAbsolute(new Vec3d(0.5, 6.0, 0.5)), 0.0f);
        ctx.setBlockState(new BlockPos(0, 5, 0), Blocks.STONE);
        boolean[] moved = {false};
        climbOn(ctx, player);
        ctx.runAtEveryTick(() -> {
            Mantle.Spot spot = Mantling.spotOf(player);
            if (spot != null && !moved[0]) {
                moved[0] = true;
                other.refreshPositionAndAngles(spot.stand().x, spot.stand().y, spot.stand().z, 0.0f, 0.0f);
            }
        });
        ctx.runAtTick(110, () -> {
            ctx.assertTrue(moved[0], "a pull-up started");
            standsOnTop(ctx, player);
            ctx.assertTrue(player.getPos().distanceTo(other.getPos()) > 0.5, "moved on to another spot when the first one was taken");
            done(ctx);
        });
    }

    // ---------------------------------------------------------------- no room: the player keeps hanging

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 100)
    public void oneBlockCeilingIsRejectedWithAHint(TestContext ctx) {
        ServerPlayerEntity player = climber(ctx, Blocks.STONE);
        for (int x = 3; x <= 7; x++) {
            for (int z = 1; z <= 5; z++) {
                ctx.setBlockState(new BlockPos(x, 7, z), Blocks.STONE);       // one free block over the top: nobody fits
            }
        }
        int hints = Mantling.hintCount();
        climbOn(ctx, player);
        neverMantles(ctx, player);
        ctx.runAtTick(70, () -> {
            staysHanging(ctx, player);
            ctx.assertTrue(Mantling.hintCount() > hints, "the \"No room to climb up\" hint was shown");
            done(ctx);
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 100)
    public void hazardOnTheSpotIsRejected(TestContext ctx) {
        ServerPlayerEntity player = climber(ctx, Blocks.MAGMA_BLOCK);
        climbOn(ctx, player);
        neverMantles(ctx, player);
        ctx.runAtTick(70, () -> {
            staysHanging(ctx, player);
            done(ctx);
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 100)
    public void liquidOnTheSpotIsRejected(TestContext ctx) {
        ServerPlayerEntity player = climber(ctx, Blocks.STONE);
        for (int x = 5; x <= 6; x++) {
            for (int z = 2; z <= 4; z++) {
                ctx.setBlockState(new BlockPos(x, 6, z), Blocks.WATER);
            }
        }
        climbOn(ctx, player);
        neverMantles(ctx, player);
        ctx.runAtTick(70, () -> {
            staysHanging(ctx, player);
            done(ctx);
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 100)
    public void noMantleThroughWalls(TestContext ctx) {
        ServerPlayerEntity player = climber(ctx, Blocks.STONE);
        for (int y = 6; y <= 7; y++) {
            for (int z = 1; z <= 5; z++) {
                ctx.setBlockState(new BlockPos(4, y, z), Blocks.STONE);       // an overhang between the climber and the free top
            }
        }
        climbOn(ctx, player);
        neverMantles(ctx, player);
        ctx.runAtTick(70, () -> {
            staysHanging(ctx, player);
            done(ctx);
        });
    }

    // ---------------------------------------------------------------- the three modes (they change the global config: own batches)

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 140, batchId = "mantle_jump_key")
    public void jumpKeyModeWaitsForJump(TestContext ctx) {
        CannonConfig.get().mantleMode = "jump_key";
        ServerPlayerEntity player = climber(ctx, Blocks.STONE);
        climbOn(ctx, player);
        ctx.runAtEveryTick(() -> {
            if (ctx.getTick() < 60) {
                ctx.assertFalse(Mantling.isMantling(player), "climbing on at the top does not pull up in jump_key mode");
            }
        });
        ctx.runAtTick(60, () -> {
            staysHanging(ctx, player);
            ctx.assertTrue(ChainNetworking.handleRelease(player, ReleasePayload.JUMP), "jump is taken");
            ctx.assertTrue(Mantling.isMantling(player), "jump at the top pulls up");
        });
        ctx.runAtTick(100, () -> {
            CannonConfig.get().mantleMode = "auto";
            standsOnTop(ctx, player);
            done(ctx);
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 120, batchId = "mantle_off")
    public void offModeNeverPullsUp(TestContext ctx) {
        CannonConfig.get().mantleMode = "off";
        ServerPlayerEntity player = climber(ctx, Blocks.STONE);
        int hints = Mantling.hintCount();
        climbOn(ctx, player);
        neverMantles(ctx, player);
        ctx.runAtTick(60, () -> {
            staysHanging(ctx, player);
            ctx.assertTrue(Mantling.hintCount() == hints, "no hint when pull-ups are off");
            ChainNetworking.handleRelease(player, ReleasePayload.JUMP);
            CannonConfig.get().mantleMode = "auto";
            ctx.assertFalse(LineRiders.isRiding(player), "jump lets go, as before");
            ctx.assertFalse(Mantling.isMantling(player), "and does not pull up");
            done(ctx);
        });
    }

    // ---------------------------------------------------------------- grapple mode

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 140)
    public void grapplePullEndsInAMantle(TestContext ctx) {
        cliff(ctx, Blocks.STONE);
        ctx.setBlockState(new BlockPos(2, 1, 3), Blocks.STONE);
        ServerPlayerEntity player = ChainTestKit.player(ctx, ctx.getAbsolute(new Vec3d(2.5, 2.0, 3.5)), 0.0f);
        int finished = Mantling.finishedCount();
        ctx.runAtEveryTick(() -> {
            simulateClient(player);
            ctx.assertTrue(ctx.getWorld().isSpaceEmpty(player, player.getBoundingBox().contract(0.02)), "never inside a block");
        });
        ctx.runAtTick(2, () -> {
            ChainTestKit.aim(player, ctx.getAbsolute(new Vec3d(5.0, 5.6, 3.5)));   // the side of the cliff, just under its top
            ChainTestKit.fire(ctx, player);
        });
        ctx.runAtTick(110, () -> {
            standsOnTop(ctx, player);
            ctx.assertTrue(Mantling.finishedCount() > finished, "the pull ended in a pull-up");
            ctx.assertTrue(ChainManager.sessions(player).isEmpty(), "the grapple chain is done");
            done(ctx);
        });
    }

    // ---------------------------------------------------------------- interrupted pull-ups end safely

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 100)
    public void chainRemovedMidMantle(TestContext ctx) {
        ServerPlayerEntity player = climber(ctx, Blocks.STONE);
        ChainLine line = lineOwnedBy(player);
        int[] removedAt = {-1};
        climbOn(ctx, player);
        ctx.runAtEveryTick(() -> {
            if (removedAt[0] < 0 && Mantling.isMantling(player)) {
                removedAt[0] = (int) ctx.getTick();
                ChainLines.remove(ctx.getWorld(), line, null, false);
            } else if (removedAt[0] >= 0 && ctx.getTick() == removedAt[0] + 2) {
                ctx.assertFalse(Mantling.isMantling(player), "the pull-up ended when the chain went");
                ctx.assertTrue(ChainManager.inFallGrace(player), "with no fall damage");
                ctx.killAllEntities(net.minecraft.entity.ItemEntity.class);
                done(ctx);
            }
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 100)
    public void logoutMidMantle(TestContext ctx) {
        ServerPlayerEntity player = climber(ctx, Blocks.STONE);
        int[] leftAt = {-1};
        climbOn(ctx, player);
        ctx.runAtEveryTick(() -> {
            if (leftAt[0] < 0 && Mantling.isMantling(player)) {
                leftAt[0] = (int) ctx.getTick();
                ChainTestKit.leave(player);
            } else if (leftAt[0] >= 0 && ctx.getTick() == leftAt[0] + 2) {
                ctx.assertFalse(Mantling.isMantling(player), "a player who logs out mid pull-up is let go");
                done(ctx);
            }
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 100)
    public void deathMidMantle(TestContext ctx) {
        ServerPlayerEntity player = climber(ctx, Blocks.STONE);
        int[] diedAt = {-1};
        climbOn(ctx, player);
        ctx.runAtEveryTick(() -> {
            if (diedAt[0] < 0 && Mantling.isMantling(player)) {
                diedAt[0] = (int) ctx.getTick();
                player.kill();
            } else if (diedAt[0] >= 0 && ctx.getTick() == diedAt[0] + 1) {
                ctx.assertFalse(Mantling.isMantling(player), "a player who dies mid pull-up is let go");
                done(ctx);
            }
        });
    }

    // ---------------------------------------------------------------- ledge assist

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 20)
    public void ledgeAssistSnapsToTheTopEdge(TestContext ctx) {
        CannonConfig config = CannonConfig.get();
        BlockPos ledge = ctx.getAbsolutePos(new BlockPos(3, 2, 3));
        ctx.setBlockState(new BlockPos(3, 2, 3), Blocks.STONE);
        BlockHitResult side = new BlockHitResult(new Vec3d(ledge.getX(), ledge.getY() + 0.4, ledge.getZ() + 0.5), Direction.WEST, ledge, false);
        BlockHitResult snapped = LedgeAssist.apply(ctx.getWorld(), side, config);
        ctx.assertTrue(snapped.getSide() == Direction.UP && snapped.getBlockPos().equals(ledge), "a side hit under a free top anchors on the top");
        ctx.assertTrue(Math.abs(snapped.getPos().y - (ledge.getY() + 1.0)) < 1.0E-9 && snapped.getPos().x > ledge.getX(), "just inside the upper edge");

        ctx.setBlockState(new BlockPos(3, 3, 3), Blocks.STONE);
        ctx.assertTrue(LedgeAssist.apply(ctx.getWorld(), side, config) == side, "no snap when the face goes on up");
        ctx.setBlockState(new BlockPos(3, 3, 3), Blocks.AIR);
        double before = config.ledgeAssistDistance;
        config.ledgeAssistDistance = 0.3;
        ctx.assertTrue(LedgeAssist.apply(ctx.getWorld(), side, config) == side, "no snap when the top is further above than the clamp");
        config.ledgeAssistDistance = before;
        done(ctx);
    }
}
