package com.chaincannon.line;

import com.chaincannon.chain.ChainManager;
import com.chaincannon.config.CannonConfig;
import com.chaincannon.net.LinePayloads;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityWorldChangeEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.block.Block;
import net.minecraft.entity.Entity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Pull-ups over the edge at the top of a chain, owned by the server. A pull-up starts only when {@link Mantle#find} gives a spot with a free
 * way there; it then takes {@code mantleTicks}. The player's own client moves them along the path (as it does when climbing); the server
 * follows the same path tick by tick, puts a player who strays back on it, and at the end stands them on the spot, with no fall damage.
 * <p>
 * It ends safely, leaving the player where they are with fall damage cancelled, on death, logout, a dimension change, a teleport, a vehicle,
 * flight, or the chain (or the hooked block) going away. If another player steps into the spot or a block appears in the way, the nearest
 * other spot is taken from where the player is; if there is none, the pull-up ends safely.
 */
public final class Mantling {
    /** How far (blocks) the server lets a player be from the path before putting them back on it (covers a few ticks of latency). */
    public static final double TOLERANCE = 1.5;
    /** The "No room to climb up" hint shows at most this often (ticks). */
    public static final int HINT_TICKS = 40;
    /** After a search that found no spot, the next one waits this many ticks (a player pushing at a closed top asks every tick). */
    private static final int RETRY_TICKS = 5;
    /** How often a pull-up may switch to another spot before it gives up. */
    private static final int MAX_REPLANS = 3;

    private static final class Run {
        final ServerPlayerEntity player;
        final ServerWorld world;
        final BlockPos anchor;
        final Block anchorBlock;
        final @Nullable UUID line;
        final int ticks;
        Mantle.Spot spot;
        int age;
        int replans;
        Vec3d lastPos;

        Run(ServerPlayerEntity player, BlockPos anchor, @Nullable UUID line, Mantle.Spot spot, int ticks) {
            this.player = player;
            this.world = player.getServerWorld();
            this.anchor = anchor;
            this.anchorBlock = this.world.getBlockState(anchor).getBlock();
            this.line = line;
            this.spot = spot;
            this.ticks = ticks;
            this.lastPos = player.getPos();
        }
    }

    private static final Map<UUID, Run> RUNS = new HashMap<>();
    private static final Map<UUID, Long> HINTED = new HashMap<>();
    private static final Map<UUID, Long> FAILED = new HashMap<>();
    private static int finished;
    private static int hints;

    private Mantling() {
    }

    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(Mantling::tick);
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> abort(handler.getPlayer()));
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (entity instanceof ServerPlayerEntity player) {
                abort(player);
            }
        });
        ServerEntityWorldChangeEvents.AFTER_PLAYER_CHANGE_WORLD.register((player, origin, destination) -> abort(player));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            RUNS.clear();
            HINTED.clear();
            FAILED.clear();
        });
    }

    // ---------------------------------------------------------------- queries (also for the gametests)

    public static boolean isMantling(ServerPlayerEntity player) {
        Run run = RUNS.get(player.getUuid());
        return run != null && run.player == player;
    }

    public static Mantle.@Nullable Spot spotOf(ServerPlayerEntity player) {
        Run run = RUNS.get(player.getUuid());
        return run == null ? null : run.spot;
    }

    /** Where the player's own client puts them on its next tick, or null if they are not pulling up. */
    public static @Nullable Vec3d nextPosition(ServerPlayerEntity player) {
        Run run = RUNS.get(player.getUuid());
        return run == null ? null : run.spot.path().at((run.age + 1) / (double) run.ticks);
    }

    /** "No room to climb up" hints sent since the server started (for the tests). */
    public static int hintCount() {
        return hints;
    }

    /** Pull-ups completed since the server started (for the tests). */
    public static int finishedCount() {
        return finished;
    }

    /**
     * Which end of the chain the hands are at, if it is a top end the player could climb over: +1 for B, -1 for A, 0 for neither. An end counts
     * as a top end unless it lies clearly lower than the other one (level chains have two).
     */
    public static int topEndNear(ChainLine line, double t, double reach) {
        return Mantle.topEnd(line.a(), line.b(), line.sag(), t, reach);
    }

    // ---------------------------------------------------------------- starting

    /** Starts a pull-up over the block {@code anchor} (on the chain {@code line}, or for a grapple when null). False if there is no spot. */
    public static boolean tryStart(ServerPlayerEntity player, BlockPos anchor, @Nullable UUID line) {
        CannonConfig config = CannonConfig.get();
        if (config.mantleOff() || isMantling(player) || !player.isAlive() || player.isSpectator() || player.hasVehicle()) {
            return false;
        }
        ServerWorld world = player.getServerWorld();
        long now = world.getTime();
        Long failedAt = FAILED.get(player.getUuid());
        if (failedAt != null && now >= failedAt && now - failedAt < RETRY_TICKS) {
            return false;
        }
        Mantle.Spot spot = Mantle.find(world, player, anchor, player.getPos());
        if (spot == null) {
            FAILED.put(player.getUuid(), now);
            return false;
        }
        FAILED.remove(player.getUuid());
        Run run = new Run(player, anchor.toImmutable(), line, spot, config.mantleTicks);
        RUNS.put(player.getUuid(), run);
        player.setVelocity(Vec3d.ZERO);
        player.velocityModified = true;
        player.fallDistance = 0.0f;
        broadcast(player, start(run));
        return true;
    }

    /** "No room to climb up" in the action bar, at most every {@link #HINT_TICKS}. */
    public static void hintNoRoom(ServerPlayerEntity player) {
        long now = player.getServerWorld().getTime();
        Long last = HINTED.get(player.getUuid());
        if (last == null || now < last || now - last >= HINT_TICKS) {
            HINTED.put(player.getUuid(), now);
            hints++;
            player.sendMessage(Text.translatable("message.chaincannon.no_room"), true);
        }
    }

    // ---------------------------------------------------------------- ticking

    private static void tick(MinecraftServer server) {
        if (RUNS.isEmpty()) {
            return;
        }
        for (Run run : new ArrayList<>(RUNS.values())) {
            if (RUNS.get(run.player.getUuid()) == run) {
                tickRun(run);
            }
        }
    }

    private static void tickRun(Run run) {
        ServerPlayerEntity player = run.player;
        ServerWorld world = run.world;
        if (!player.isAlive() || player.isRemoved() || player.isDisconnected() || player.getServerWorld() != world || player.hasVehicle()
                || player.isSpectator() || player.getAbilities().flying || player.isFallFlying()) {
            abort(run);
            return;
        }
        boolean gone = run.line != null ? ChainLineState.of(world).get(run.line) == null : world.getBlockState(run.anchor).getBlock() != run.anchorBlock;
        if (gone || player.getPos().squaredDistanceTo(run.lastPos) > ChainManager.TELEPORT_JUMP * ChainManager.TELEPORT_JUMP) {
            abort(run);                                       // the chain or hooked block went away, or something teleported the player
            return;
        }
        run.age++;
        Vec3d next = run.spot.path().at(run.age / (double) run.ticks);
        boolean spotTaken = Mantle.occupied(world, player, Mantle.body(player, run.spot.stand()));
        boolean wayBlocked = !world.isSpaceEmpty(player, Mantle.body(player, next).expand(-0.05, 0.0, -0.05));
        if (spotTaken || wayBlocked) {
            Mantle.Spot other = run.replans < MAX_REPLANS ? Mantle.find(world, player, run.anchor, player.getPos()) : null;
            if (other == null) {
                abort(run);
                return;
            }
            run.spot = other;
            run.age = 1;
            run.replans++;
            next = other.path().at(1.0 / run.ticks);
            broadcast(player, start(run));
        }
        player.fallDistance = 0.0f;
        if (run.age >= run.ticks) {
            finish(run);
            return;
        }
        if (player.getPos().distanceTo(next) > TOLERANCE) {
            Vec3d delta = Entity.adjustMovementForCollisions(player, next.subtract(player.getPos()), player.getBoundingBox(), world, List.of());
            Vec3d to = player.getPos().add(delta);
            player.networkHandler.requestTeleport(to.x, to.y, to.z, player.getYaw(), player.getPitch());
        }
        run.lastPos = player.getPos();
    }

    private static void finish(Run run) {
        ServerPlayerEntity player = run.player;
        RUNS.remove(player.getUuid());
        Vec3d stand = run.spot.stand();
        if (player.getPos().distanceTo(stand) > 0.05) {
            player.networkHandler.requestTeleport(stand.x, stand.y, stand.z, player.getYaw(), player.getPitch());
        }
        player.setVelocity(Vec3d.ZERO);
        player.velocityModified = true;
        player.fallDistance = 0.0f;
        ChainManager.grantFallGrace(player);
        finished++;
        broadcast(player, LinePayloads.Mantle.end(player.getId()));
    }

    /** Ends a pull-up early where the player is, with fall damage cancelled. */
    public static void abort(ServerPlayerEntity player) {
        Run run = RUNS.get(player.getUuid());
        if (run != null) {
            abort(run);
        }
    }

    private static void abort(Run run) {
        ServerPlayerEntity player = run.player;
        RUNS.remove(player.getUuid());
        player.fallDistance = 0.0f;
        if (player.isAlive() && !player.isDisconnected()) {
            ChainManager.grantFallGrace(player);
        }
        broadcast(player, LinePayloads.Mantle.end(player.getId()));
    }

    private static LinePayloads.Mantle start(Run run) {
        Mantle.Path path = run.spot.path();
        return new LinePayloads.Mantle(run.player.getId(), true, path.from(), path.via(), path.to(), run.ticks - run.age);
    }

    private static void broadcast(ServerPlayerEntity player, LinePayloads.Mantle payload) {
        if (!player.isDisconnected()) {
            ChainLines.send(player, payload);
        }
        for (ServerPlayerEntity watcher : PlayerLookup.tracking(player)) {
            if (watcher != player) {
                ChainLines.send(watcher, payload);
            }
        }
    }
}
