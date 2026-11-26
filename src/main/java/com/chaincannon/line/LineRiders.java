package com.chaincannon.line;

import com.chaincannon.chain.ChainManager;
import com.chaincannon.chain.Rope;
import com.chaincannon.config.CannonConfig;
import com.chaincannon.net.LinePayloads;
import com.chaincannon.registry.ModGameRules;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityWorldChangeEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.entity.Entity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Vec3d;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Players hanging on persistent chains. The server owns each rider's place on the chain ({@code t}) and moves it by the climb keys with the
 * shared rule ({@link LineRide}): slower uphill, never into a block, never closer to another rider than {@code riderSpacing}. The client moves
 * the body the same way; the server checks every position against its own and puts a player who strays (or moves too fast) back on the chain.
 * <p>
 * Riders are never saved: a restart, a logout, death, a dimension change, a teleport, a vehicle, a screen, elytra, flight or the chain's
 * removal all let go cleanly.
 */
public final class LineRiders {
    private static final class Rider {
        final ServerPlayerEntity player;
        final UUID line;
        final ServerWorld world;
        final boolean towardB;
        final LineRide.Motion motion;
        int input;
        boolean slideCredited;
        Vec3d lastPos;

        Rider(ServerPlayerEntity player, UUID line, ServerWorld world, double t, boolean towardB) {
            this.player = player;
            this.line = line;
            this.world = world;
            this.motion = new LineRide.Motion(t);
            this.towardB = towardB;
            this.lastPos = player.getPos();
        }
    }

    private static final Map<UUID, Rider> RIDERS = new HashMap<>();
    /** Grip left (1 = full), per player; refills off the chain. Only used with {@code gripStamina}. */
    private static final Map<UUID, Double> STAMINA = new HashMap<>();

    private LineRiders() {
    }

    public static void register() {
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> drop(handler.getPlayer(), null));
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (entity instanceof ServerPlayerEntity player) {
                drop(player, null);
            }
        });
        ServerEntityWorldChangeEvents.AFTER_PLAYER_CHANGE_WORLD.register((player, origin, destination) -> drop(player, null));
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> releaseAll());
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            RIDERS.clear();
            STAMINA.clear();
        });
    }

    /** Everyone lets go (the server is stopping: nobody stays hanging through a restart). */
    public static void releaseAll() {
        for (Rider rider : new ArrayList<>(RIDERS.values())) {
            drop(rider.player, null);
        }
    }

    // ---------------------------------------------------------------- queries

    public static boolean isRiding(ServerPlayerEntity player) {
        Rider rider = RIDERS.get(player.getUuid());
        return rider != null && rider.player == player;
    }

    public static @Nullable UUID lineOf(ServerPlayerEntity player) {
        Rider rider = RIDERS.get(player.getUuid());
        return rider == null ? null : rider.line;
    }

    /** The rider's place on the chain (0 at A, 1 at B), or NaN. */
    public static double tOf(ServerPlayerEntity player) {
        Rider rider = RIDERS.get(player.getUuid());
        return rider == null ? Double.NaN : rider.motion.t;
    }

    /** The rider's speed along the chain, blocks per tick (+ towards B), or 0. */
    public static double vOf(ServerPlayerEntity player) {
        Rider rider = RIDERS.get(player.getUuid());
        return rider == null ? 0.0 : rider.motion.v;
    }

    public static boolean towardB(ServerPlayerEntity player) {
        Rider rider = RIDERS.get(player.getUuid());
        return rider != null && rider.towardB;
    }

    public static int ridersOn(UUID line) {
        int count = 0;
        for (Rider rider : RIDERS.values()) {
            if (rider.line.equals(line)) {
                count++;
            }
        }
        return count;
    }

    public static double stamina(ServerPlayerEntity player) {
        return STAMINA.getOrDefault(player.getUuid(), 1.0);
    }

    // ---------------------------------------------------------------- grabbing and letting go

    public static boolean setInput(ServerPlayerEntity player, int input) {
        Rider rider = RIDERS.get(player.getUuid());
        if (rider == null) {
            return false;
        }
        rider.input = Rope.validInput(input);
        return true;
    }

    /** The grab key: takes hold of the nearest chain within {@code lineGrabDistance} of the hands, if every rule allows it. */
    public static boolean grab(ServerPlayerEntity player) {
        if (isRiding(player)) {
            return true;
        }
        CannonConfig config = CannonConfig.get();
        ServerWorld world = player.getServerWorld();
        if (!player.isAlive() || player.isSpectator() || player.hasVehicle() || player.isFallFlying() || player.getAbilities().flying) {
            return false;
        }
        if (!ChainManager.sessions(player).isEmpty() || Mantling.isMantling(player)) {
            return false;                                     // grappling or pulling up: no chain lines at the same time
        }
        if (config.requireEmptyHands && (!player.getMainHandStack().isEmpty() || !player.getOffHandStack().isEmpty())) {
            message(player, "hands_full");
            return false;
        }
        if (!world.getGameRules().getBoolean(ModGameRules.CHAIN_CANNON_ENABLED) || !ChainLines.allowedAt(world, player.getBlockPos())) {
            return false;
        }
        if (config.gripStamina && stamina(player) < 0.2) {
            message(player, "grip_gone");
            return false;
        }
        Vec3d grip = LineRide.grip(player);
        ChainLine line = nearest(world, grip, config.lineGrabDistance);
        if (line == null) {
            return false;
        }
        if (ridersOn(line.id()) >= config.maxRidersPerLine) {
            message(player, "line_full");
            return false;
        }
        double t = LineGeometry.closestT(line.a(), line.b(), line.sag(), grip);
        double margin = Math.min(0.45, LineRide.END_MARGIN / Math.max(1.0E-3, line.span()));
        t = Math.max(margin, Math.min(1.0 - margin, t));
        for (Rider other : RIDERS.values()) {
            if (other.line.equals(line.id()) && Math.abs(other.motion.t - t) * line.span() < config.riderSpacing) {
                message(player, "line_full");
                return false;
            }
        }
        boolean towardB = grip.squaredDistanceTo(line.b()) >= grip.squaredDistanceTo(line.a());
        Rider rider = new Rider(player, line.id(), world, t, towardB);
        RIDERS.put(player.getUuid(), rider);
        player.fallDistance = 0.0f;
        player.setVelocity(Vec3d.ZERO);
        broadcast(player, new LinePayloads.Rider(player.getId(), Optional.of(line.id()), (float) t, towardB));
        return true;
    }

    /** The grab key went up (drop) or jump (let go with a small push; with mantleMode "jump_key", at a top end with room: a pull-up). */
    public static boolean letGo(ServerPlayerEntity player, boolean jump) {
        Rider rider = RIDERS.get(player.getUuid());
        if (rider == null || rider.player != player) {
            return false;
        }
        ChainLine line = ChainLineState.of(player.getServerWorld()).get(rider.line);
        CannonConfig config = CannonConfig.get();
        if (jump && line != null && config.mantleOnJump()) {
            int end = Mantling.topEndNear(line, rider.motion.t, config.mantleReach);
            if (end != 0 && Mantling.tryStart(player, end > 0 ? line.bPos() : line.aPos(), line.id())) {
                handOff(player);
                return true;
            }
        }
        dropRider(player, null, jump);
        if (jump && line != null) {
            // Jumping off keeps jumpMomentum of the speed along the chain, plus a small push and a hop.
            player.setVelocity(LineRide.jumpVelocity(line.a(), line.b(), line.sag(), rider.motion, player.getRotationVec(1.0f), CannonConfig.get()));
            player.velocityModified = true;
        }
        return true;
    }

    /** The ride ends because a pull-up takes over: no let-go packet (the pull-up's own packet tells the clients). */
    private static void handOff(ServerPlayerEntity player) {
        RIDERS.remove(player.getUuid());
    }

    /** Ends a ride (with an optional action-bar message) and tells the player and everyone watching. */
    public static void drop(ServerPlayerEntity player, @Nullable String messageKey) {
        dropRider(player, messageKey, false);
    }

    private static void dropRider(ServerPlayerEntity player, @Nullable String messageKey, boolean jumped) {
        Rider rider = RIDERS.remove(player.getUuid());
        if (rider == null) {
            return;
        }
        broadcast(player, new LinePayloads.Rider(player.getId(), Optional.empty(), 0.0f, jumped));
        if (messageKey != null && player.isAlive()) {
            message(player, messageKey);
        }
    }

    public static void onLineRemoved(ServerWorld world, UUID id) {
        for (Rider rider : new ArrayList<>(RIDERS.values())) {
            if (rider.line.equals(id)) {
                drop(rider.player, "line_gone");
            }
        }
    }

    private static @Nullable ChainLine nearest(ServerWorld world, Vec3d grip, double reach) {
        ChainLineState state = ChainLineState.of(world);
        int radius = (int) Math.ceil(CannonConfig.get().rangeHardCap / 32.0) + 1;
        ChainLine best = null;
        double bestD = reach;
        for (ChainLine line : state.near(new ChunkPos(net.minecraft.util.math.BlockPos.ofFloored(grip)), radius)) {
            if (!line.bounds().expand(reach).contains(grip)) {
                continue;
            }
            double d = LineGeometry.distance(line.a(), line.b(), line.sag(), grip);
            if (d <= bestD) {
                bestD = d;
                best = line;
            }
        }
        return best;
    }

    // ---------------------------------------------------------------- ticking

    public static void tickWorld(ServerWorld world, ChainLineState state) {
        CannonConfig config = CannonConfig.get();
        if (config.gripStamina) {
            STAMINA.replaceAll((id, value) -> RIDERS.containsKey(id) ? value : Math.min(1.0, value + 2.0 / config.gripStaminaTicks));
        }
        if (RIDERS.isEmpty()) {
            return;
        }
        for (Rider rider : new ArrayList<>(RIDERS.values())) {
            if (rider.world == world && RIDERS.get(rider.player.getUuid()) == rider) {
                tickRider(rider, world, state, config);
            }
        }
    }

    private static void tickRider(Rider rider, ServerWorld world, ChainLineState state, CannonConfig config) {
        ServerPlayerEntity player = rider.player;
        ChainLine line = state.get(rider.line);
        if (line == null) {
            drop(player, "line_gone");
            return;
        }
        if (!player.isAlive() || player.isRemoved() || player.isDisconnected() || player.getServerWorld() != world || player.hasVehicle()
                || player.isSpectator() || player.getAbilities().flying || player.isFallFlying() || player.isClimbing()   // ladders take priority
                || player.currentScreenHandler != player.playerScreenHandler) {
            drop(player, null);
            return;
        }
        if (player.getPos().squaredDistanceTo(rider.lastPos) > ChainManager.TELEPORT_JUMP * ChainManager.TELEPORT_JUMP) {
            drop(player, null);                                // teleported away
            return;
        }
        if (config.gripStamina) {
            double left = stamina(player) - 1.0 / config.gripStaminaTicks;
            STAMINA.put(player.getUuid(), Math.max(0.0, left));
            if (left <= 0.0) {
                drop(player, "grip_gone");
                return;
            }
        }

        // Move along the chain with the shared rule: speed, slope, braking, the rider ahead, blocks.
        int moving = (int) Math.signum(rider.motion.v);
        double gap = Double.MAX_VALUE;
        for (Rider other : RIDERS.values()) {
            if (other != rider && other.line.equals(rider.line)) {
                double ahead = (other.motion.t - rider.motion.t) * line.span();
                int dir = moving != 0 ? moving : ((rider.input & Rope.IN_UP) != 0 ? (rider.towardB ? 1 : -1) : (rider.towardB ? -1 : 1));
                if (ahead * dir > 0.0) {
                    gap = Math.min(gap, Math.abs(ahead));
                }
            }
        }
        LineRide.step(rider.motion, line.a(), line.b(), line.sag(), rider.input, rider.towardB, config, gap, player);
        slideAdvancements(rider);
        player.fallDistance = 0.0f;

        // At a top end, climbing on (or pushing the climb key there) pulls the player up over the edge; with no room, they stay hanging.
        if (!config.mantleOff() && !config.mantleOnJump()) {
            int end = Mantling.topEndNear(line, rider.motion.t, config.mantleReach);
            int upDir = rider.towardB ? 1 : -1;
            boolean pushing = end != 0 && (rider.motion.v * end > 0.005 || ((rider.input & Rope.IN_UP) != 0 && upDir == end));
            if (pushing) {
                if (Mantling.tryStart(player, end > 0 ? line.bPos() : line.aPos(), line.id())) {
                    handOff(player);
                    return;
                }
                Mantling.hintNoRoom(player);
            }
        }

        // The server checks every position: off the chain, or faster than climbing allows, and the player is put back on it.
        Vec3d feet = LineRide.feetAt(line.a(), line.b(), line.sag(), rider.motion.t);
        double off = LineRide.offChain(player, feet);
        double moved = player.getPos().distanceTo(rider.lastPos);
        if (off > tolerance(config) + Math.abs(rider.motion.v) * 4.0 || moved > Math.abs(rider.motion.v) + config.lineClimbSpeed + 1.0) {
            Vec3d delta = Entity.adjustMovementForCollisions(player, feet.subtract(player.getPos()), player.getBoundingBox(), world, List.of());
            Vec3d to = player.getPos().add(delta);
            player.networkHandler.requestTeleport(to.x, to.y, to.z, player.getYaw(), player.getPitch());
        }
        rider.lastPos = player.getPos();
    }

    private static void slideAdvancements(Rider rider) {
        if (rider.motion.sliding && !rider.slideCredited) {
            rider.slideCredited = true;
            grant(rider.player, "first_slide", "slid");
        }
        if (rider.motion.slid >= LONG_SLIDE) {
            grant(rider.player, "long_slide", "slid_far");
        }
    }

    /** A slide this long in one go earns the long-slide advancement. */
    public static final double LONG_SLIDE = 50.0;

    private static void grant(ServerPlayerEntity player, String advancement, String criterion) {
        net.minecraft.advancement.AdvancementEntry entry = player.server.getAdvancementLoader().get(com.chaincannon.ChainCannon.id(advancement));
        if (entry != null) {
            player.getAdvancementTracker().grantCriterion(entry, criterion);
        }
    }

    /** How far a rider's body may be from where the server puts it before it is moved back (covers a few ticks of latency). */
    public static double tolerance(CannonConfig config) {
        return 0.75 + config.lineClimbSpeed * 6.0;
    }

    private static void broadcast(ServerPlayerEntity player, LinePayloads.Rider payload) {
        ChainLines.send(player, payload);
        for (ServerPlayerEntity watcher : PlayerLookup.tracking(player)) {
            if (watcher != player) {
                ChainLines.send(watcher, payload);
            }
        }
    }

    private static void message(ServerPlayerEntity player, String key) {
        player.sendMessage(Text.translatable("message.chaincannon." + key), true);
    }
}
