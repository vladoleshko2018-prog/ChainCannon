package com.chaincannon.gametest;

import com.chaincannon.chain.ChainManager;
import com.chaincannon.chain.ChainSession;
import com.chaincannon.chain.Rope;
import com.chaincannon.entity.GrappleHookEntity;
import com.chaincannon.config.CannonConfig;
import com.chaincannon.entity.HookState;
import com.chaincannon.item.CannonMode;
import com.chaincannon.line.ChainLine;
import com.chaincannon.line.ChainLineState;
import com.chaincannon.line.ChainLines;
import com.chaincannon.line.LineRide;
import com.chaincannon.line.LineRiders;
import com.chaincannon.registry.ModComponents;
import net.minecraft.util.math.Direction;
import com.chaincannon.registry.ModItems;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.block.Blocks;
import net.minecraft.entity.MovementType;
import net.minecraft.item.ItemStack;
import net.minecraft.network.ClientConnection;
import net.minecraft.network.NetworkSide;
import net.minecraft.server.network.ConnectedClientData;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.TestContext;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * The standard test rig: a stone block overhead at relative (3, 7, 3), a one-block platform at (3, 1, 3), and a survival player (its own random
 * UUID, a real connection on an embedded channel) standing on it, looking straight up, with a chain cannon and four grappling hooks.
 * <p>
 * The test server has no client to move the player, so {@link #simulateClient} plays the client's part each tick with the very same code the real
 * client runs (Rope.hang in the air, vanilla-like falling otherwise, Rope.tether after): the server's chain length then really moves the player,
 * through real collisions.
 */
final class ChainTestKit {
    static final BlockPos CEILING = new BlockPos(3, 7, 3);
    static final BlockPos PLATFORM = new BlockPos(3, 1, 3);
    static final int HOOKS = 4;

    private ChainTestKit() {
    }

    static ServerPlayerEntity rig(TestContext ctx) {
        ctx.setBlockState(CEILING, Blocks.STONE);
        ctx.setBlockState(PLATFORM, Blocks.STONE);
        Vec3d feet = ctx.getAbsolute(new Vec3d(3.5, 2.0, 3.5));
        return player(ctx, feet, -90.0f);
    }

    static ServerPlayerEntity player(TestContext ctx, Vec3d feet, float pitch) {
        ServerWorld world = ctx.getWorld();
        ConnectedClientData data = ConnectedClientData.createDefault(new GameProfile(UUID.randomUUID(), "climber"), false);
        ServerPlayerEntity player = new ServerPlayerEntity(world.getServer(), world, data.gameProfile(), data.syncedOptions());
        ClientConnection connection = new ClientConnection(NetworkSide.SERVERBOUND);
        new EmbeddedChannel(connection);
        world.getServer().getPlayerManager().onPlayerConnect(connection, player, data);
        player.changeGameMode(GameMode.SURVIVAL);
        player.refreshPositionAndAngles(feet.x, feet.y, feet.z, 0.0f, pitch);
        player.setVelocity(Vec3d.ZERO);
        player.setStackInHand(Hand.MAIN_HAND, new ItemStack(ModItems.CHAIN_CANNON));
        player.getInventory().insertStack(new ItemStack(ModItems.GRAPPLING_HOOK, HOOKS));
        PLAYERS.computeIfAbsent(ctx, k -> new java.util.ArrayList<>()).add(player);
        return player;
    }

    private static final java.util.Map<TestContext, java.util.List<ServerPlayerEntity>> PLAYERS = new java.util.IdentityHashMap<>();

    /** Removes the test's players from the server, then passes the test. */
    static void done(TestContext ctx) {
        java.util.List<ServerPlayerEntity> players = PLAYERS.remove(ctx);
        if (players != null) {
            players.forEach(ChainTestKit::leave);
        }
        ctx.complete();
    }

    static void leave(ServerPlayerEntity player) {
        if (!player.isRemoved()) {
            player.server.getPlayerManager().remove(player);
        }
    }

    /** Fires straight up from the rig and checks the shot was taken. */
    static void fire(TestContext ctx, ServerPlayerEntity player) {
        ChainManager.FireResult result = ChainManager.fire(player, Hand.MAIN_HAND);
        ctx.assertEquals(result, ChainManager.FireResult.FIRED, "the cannon fires");
    }

    static @Nullable ChainSession session(ServerPlayerEntity player) {
        var list = ChainManager.sessions(player);
        return list.isEmpty() ? null : list.get(list.size() - 1);
    }

    static ChainSession attached(TestContext ctx, ServerPlayerEntity player) {
        ChainSession session = session(player);
        ctx.assertTrue(session != null, "the player has a chain");
        ctx.assertTrue(session.hook().getState() == HookState.ATTACHED, "the hook holds (state " + session.hook().getState() + ")");
        return session;
    }

    static int hooks(ServerPlayerEntity player) {
        int count = 0;
        for (int i = 0; i < player.getInventory().size(); i++) {
            ItemStack stack = player.getInventory().getStack(i);
            if (stack.isOf(ModItems.GRAPPLING_HOOK)) {
                count += stack.getCount();
            }
        }
        return count;
    }

    /** One tick of what the player's client would do: ride a chain line, follow a grapple pull, or else fall and stand. */
    static void simulateClient(ServerPlayerEntity player) {
        if (player.isRemoved() || !player.isAlive()) {
            return;
        }
        CannonConfig config = CannonConfig.get();
        Vec3d mantle = com.chaincannon.line.Mantling.nextPosition(player);
        if (mantle != null) {
            // the client follows the pull-up's path, through real collisions
            player.move(MovementType.SELF, mantle.subtract(player.getPos()));
            player.setVelocity(Vec3d.ZERO);
            player.fallDistance = 0.0f;
            return;
        }
        if (LineRiders.isRiding(player)) {
            ChainLine line = ChainLineState.of(player.getServerWorld()).get(LineRiders.lineOf(player));
            if (line != null) {
                // the client follows the server's place on the chain (the server applies the input and moves t)
                LineRide.moveBody(player, line.a(), line.b(), line.sag(), LineRiders.tOf(player));
                return;
            }
        }
        ChainSession session = ChainManager.climbSession(player);
        GrappleHookEntity hook = session == null ? null : session.hook();
        if (hook != null) {
            if (session.isPullFrozen()) {
                if (!player.isOnGround()) {
                    Rope.hang(player, hook.getPos(), session.length(), 0.0f, false, true);
                    return;
                }
            } else {
                Rope.pull(player, hook.getPos(), session.pullSpeed(), config.pullArriveDistance);
                return;
            }
        }
        Vec3d v = player.getVelocity();
        v = new Vec3d(v.x * 0.91, (v.y - 0.08) * 0.98, v.z * 0.91);
        player.setVelocity(v);
        player.move(MovementType.SELF, v);
        if (player.isOnGround()) {
            player.setVelocity(player.getVelocity().multiply(1.0, 0.0, 1.0));
        }
    }

    /** Fires and holds the chain at its length (no pull), for the tests about what happens to a chain that holds. */
    static void fireHeld(TestContext ctx, ServerPlayerEntity player) {
        fire(ctx, player);
        ChainSession session = session(player);
        if (session != null) {
            session.freezePull(true);
        }
    }

    static void aim(ServerPlayerEntity player, Vec3d target) {
        Vec3d d = target.subtract(player.getEyePos());
        float yaw = (float) (Math.atan2(d.z, d.x) * 180.0 / Math.PI) - 90.0f;
        float pitch = (float) -(Math.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)) * 180.0 / Math.PI);
        player.refreshPositionAndAngles(player.getX(), player.getY(), player.getZ(), yaw, pitch);
        player.setHeadYaw(yaw);                               // the server aims by the head, as a real client's look packets set it
    }

    static void setMode(ServerPlayerEntity player, CannonMode mode) {
        player.getMainHandStack().set(ModComponents.FIRE_MODE, mode);
    }

    static void clearCooldown(ServerPlayerEntity player) {
        player.getItemCooldownManager().remove(ModItems.CHAIN_CANNON);
    }

    /** An anchor on the given face of the block at the relative position. */
    static ChainLines.Anchor anchor(TestContext ctx, BlockPos rel, Direction face) {
        BlockPos pos = ctx.getAbsolutePos(rel);
        Vec3d point = Vec3d.ofCenter(pos).add(Vec3d.of(face.getVector()).multiply(0.5 + ChainLines.FACE_OFFSET));
        return new ChainLines.Anchor(point, pos, ctx.getWorld().getBlockState(pos).getBlock(), face);
    }

    /** The standard bridge: stone posts at relative (0,5,3) and (7,5,3), a chain between their facing sides (span about 5.9). */
    static final BlockPos POST_A = new BlockPos(0, 5, 3);
    static final BlockPos POST_B = new BlockPos(7, 5, 3);

    static boolean bridge(TestContext ctx, ServerPlayerEntity owner) {
        ctx.setBlockState(POST_A, Blocks.STONE);
        ctx.setBlockState(POST_B, Blocks.STONE);
        return ChainLines.create(owner, ctx.getWorld(), anchor(ctx, POST_A, Direction.EAST), anchor(ctx, POST_B, Direction.WEST), owner.getMainHandStack());
    }

    static @Nullable ChainLine lineOwnedBy(ServerPlayerEntity player) {
        for (ChainLine line : ChainLineState.of(player.getServerWorld()).all()) {
            if (line.owner().equals(player.getUuid())) {
                return line;
            }
        }
        return null;
    }

    /** A player standing on a block under the bridge, hands within reach of the chain, at relative x. */
    static ServerPlayerEntity underBridge(TestContext ctx, double relX) {
        ctx.setBlockState(new BlockPos((int) Math.floor(relX), 2, 3), Blocks.STONE);
        return player(ctx, ctx.getAbsolute(new Vec3d(relX, 3.0, 3.5)), 0.0f);
    }
}
