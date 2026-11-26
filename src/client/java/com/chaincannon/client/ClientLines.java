package com.chaincannon.client;

import com.chaincannon.chain.Rope;
import com.chaincannon.client.render.ChainMesh;
import com.chaincannon.client.sound.ChainSoundPlayer;
import com.chaincannon.sound.ChainSound;
import com.chaincannon.config.CannonConfig;
import com.chaincannon.item.CannonMode;
import com.chaincannon.line.LineData;
import com.chaincannon.line.LineGeometry;
import com.chaincannon.line.LineRide;
import com.chaincannon.net.LinePayloads;
import com.chaincannon.registry.ModComponents;
import com.chaincannon.registry.ModItems;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.render.Frustum;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.WorldRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The client's view of persistent chains: the chains the server sent (those within view range), who hangs on which, the local rider's predicted
 * position, the pending first anchor, and drawing all of it. Drawing is bounded: chains outside the frustum or view range are skipped, and a
 * per-frame link budget ({@code lineRenderBudget}) decides which near chains get full links; the rest are ribbons.
 */
public final class ClientLines {
    /** A player hanging on a chain, as this client knows it. For the local player {@code t} is predicted; for others it is only informative. */
    public static final class Ride {
        public final UUID line;
        public double t;
        public final boolean towardB;
        /** The local player's predicted place and speed (others are estimated from their position). */
        public final LineRide.Motion motion;
        private Vec3d lastPos;
        private float slideBlend;
        private float prevSlideBlend;
        private float phase;
        private float prevPhase;
        private float rate;

        Ride(UUID line, double t, boolean towardB, Vec3d at) {
            this.line = line;
            this.t = t;
            this.towardB = towardB;
            this.motion = new LineRide.Motion(t);
            this.lastPos = at;
        }

        /** 0 climbing or hanging, 1 sliding fast; eased so the pose never snaps. */
        public float slideBlend(float tickDelta) {
            return MathHelper.lerp(tickDelta, this.prevSlideBlend, this.slideBlend);
        }

        public float phase(float tickDelta) {
            return MathHelper.lerp(tickDelta, this.prevPhase, this.phase);
        }

        /** True on the tick a hand lands on the chain (the climbing phase passed a multiple of pi). */
        public boolean handLanded() {
            return ChainSound.handLanded(this.prevPhase, this.phase);
        }

        /** Blocks moved per tick, smoothed. */
        public float rate() {
            return this.rate;
        }
    }

    private static final Map<UUID, LineData> LINES = new HashMap<>();
    private static final Int2ObjectOpenHashMap<Ride> RIDERS = new Int2ObjectOpenHashMap<>();
    private static @Nullable Vec3d pending;
    private static int linksLastFrame;

    private ClientLines() {
    }

    // ---------------------------------------------------------------- packets

    public static void onLines(LinePayloads.Lines payload) {
        for (LineData line : payload.lines()) {
            LINES.put(line.id(), line);
        }
    }

    public static void onRemoved(LinePayloads.Removed payload) {
        payload.ids().forEach(LINES::remove);
    }

    public static void onPending(LinePayloads.Pending payload) {
        pending = payload.anchor().orElse(null);
    }

    public static void onRider(LinePayloads.Rider payload) {
        MinecraftClient client = MinecraftClient.getInstance();
        Entity entity = client.world == null ? null : client.world.getEntityById(payload.entityId());
        if (payload.line().isEmpty()) {
            Ride was = RIDERS.remove(payload.entityId());
            if (was != null && entity != null) {
                // Letting go: the links swing free; jumping off adds a rush of air.
                ChainSoundPlayer.play(payload.towardB() ? ChainSound.JUMP_OFF : ChainSound.RELEASE, LineRide.grip(entity), entity.getId(), 0.8f, 1.0f);
            }
            return;
        }
        Vec3d at = entity == null ? Vec3d.ZERO : entity.getPos();
        if (entity != null) {
            ChainSoundPlayer.play(ChainSound.GRAB, LineRide.grip(entity), entity.getId(), 0.8f, 1.0f);
        }
        RIDERS.put(payload.entityId(), new Ride(payload.line().get(), payload.t(), payload.towardB(), at));
    }

    /** Drops a rider without a sound (a pull-up over the edge took over). */
    public static void forget(int entityId) {
        RIDERS.remove(entityId);
    }

    public static void clear() {
        LINES.clear();
        RIDERS.clear();
        pending = null;
    }

    // ---------------------------------------------------------------- queries

    public static @Nullable LineData line(UUID id) {
        return LINES.get(id);
    }

    public static int count() {
        return LINES.size();
    }

    public static int linksLastFrame() {
        return linksLastFrame;
    }

    public static @Nullable Vec3d pendingAnchor() {
        return pending;
    }

    /** The chain this player hangs on, or null. Stale entries (the player or the chain gone) are dropped. */
    public static @Nullable Ride ride(PlayerEntity player) {
        Ride ride = RIDERS.get(player.getId());
        if (ride != null && (player.isRemoved() || !LINES.containsKey(ride.line))) {
            RIDERS.remove(player.getId());
            return null;
        }
        return ride;
    }

    public static int ridersOn(UUID line) {
        int count = 0;
        for (Ride ride : RIDERS.values()) {
            if (ride.line.equals(line)) {
                count++;
            }
        }
        return count;
    }

    /** The nearest chain whose curve passes within {@code reach} of {@code point}, or null. */
    public static @Nullable LineData nearest(Vec3d point, double reach) {
        LineData best = null;
        double bestD = reach;
        for (LineData line : LINES.values()) {
            if (new Box(line.a(), line.b()).expand(reach + line.sag()).contains(point)) {
                double d = LineGeometry.distance(line.a(), line.b(), line.sag(), point);
                if (d <= bestD) {
                    bestD = d;
                    best = line;
                }
            }
        }
        return best;
    }

    /** The chain under the crosshair within {@code reach} (closer than any block in the way), or null. */
    public static @Nullable LineData targeted(ClientPlayerEntity player, double reach) {
        Vec3d eye = player.getEyePos();
        Vec3d look = player.getRotationVec(1.0f);
        double limit = reach;
        HitResult hit = MinecraftClient.getInstance().crosshairTarget;
        if (hit != null && hit.getType() == HitResult.Type.BLOCK) {
            limit = Math.min(limit, hit.getPos().distanceTo(eye));
        }
        LineData best = null;
        double bestAlong = limit;
        for (LineData line : LINES.values()) {
            if (!new Box(line.a(), line.b()).expand(reach + line.sag()).contains(eye)) {
                continue;
            }
            for (int i = 0; i <= 32; i++) {
                Vec3d rel = line.point(i / 32.0).subtract(eye);
                double along = rel.dotProduct(look);
                if (along < 0.0 || along > bestAlong) {
                    continue;
                }
                if (rel.subtract(look.multiply(along)).lengthSquared() < 0.4 * 0.4) {
                    best = line;
                    bestAlong = along;
                }
            }
        }
        return best;
    }

    /** The chain the player could grab now, or null. */
    public static @Nullable LineData grabbable(ClientPlayerEntity player) {
        CannonConfig config = CannonConfig.get();
        if (config.requireEmptyHands && (!player.getStackInHand(Hand.MAIN_HAND).isEmpty() || !player.getStackInHand(Hand.OFF_HAND).isEmpty())) {
            return null;
        }
        if (player.isFallFlying() || player.hasVehicle() || player.getAbilities().flying) {
            return null;
        }
        return nearest(LineRide.grip(player), config.lineGrabDistance);
    }

    /** True if right-click should grab (or keep holding) a chain rather than use the held item: the grab key is unbound and a chain is in reach. */
    public static boolean useKeyGrabs(ClientPlayerEntity player) {
        return ModKeys.GRAB.isUnbound() && (ride(player) != null || grabbable(player) != null);
    }

    // ---------------------------------------------------------------- the local rider

    /** Moves the local player along their chain (replacing vanilla movement). Returns false if they are not riding. */
    public static boolean rideTravel(ClientPlayerEntity player, int input) {
        Ride ride = ride(player);
        LineData line = ride == null ? null : LINES.get(ride.line);
        if (line == null) {
            return false;
        }
        CannonConfig config = CannonConfig.get();
        LineRide.step(ride.motion, line.a(), line.b(), line.sag(), input, ride.towardB, config, gapAhead(player, ride, line), player);
        ride.t = ride.motion.t;
        LineRide.moveBody(player, line.a(), line.b(), line.sag(), ride.t);
        player.updateLimbs(false);
        return true;
    }

    /** Free distance to the nearest rider ahead of the local player on the same chain (as this client sees them). */
    private static double gapAhead(PlayerEntity player, Ride ride, LineData line) {
        int moving = (int) Math.signum(ride.motion.v);
        if (moving == 0) {
            return Double.MAX_VALUE;
        }
        double span = line.a().distanceTo(line.b());
        double gap = Double.MAX_VALUE;
        for (var entry : RIDERS.int2ObjectEntrySet()) {
            Ride other = entry.getValue();
            if (other != ride && other.line.equals(ride.line) && entry.getIntKey() != player.getId()) {
                double ahead = (other.t - ride.t) * span;
                if (ahead * moving > 0.0) {
                    gap = Math.min(gap, Math.abs(ahead));
                }
            }
        }
        return gap;
    }

    /** Every tick, for every rider this client knows: animation phase and climbing rate from how far they moved. */
    public static void tickRiders() {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.world == null) {
            return;
        }
        for (var entry : RIDERS.int2ObjectEntrySet()) {
            Entity entity = client.world.getEntityById(entry.getIntKey());
            Ride ride = entry.getValue();
            if (entity == null) {
                continue;
            }
            float moved = (float) entity.getPos().distanceTo(ride.lastPos);
            if (moved > 2.0f) {
                moved = 0.0f;
            }
            ride.lastPos = entity.getPos();
            ride.rate = ride.rate * 0.6f + moved * 0.4f;
            ride.prevSlideBlend = ride.slideBlend;
            float slideTarget = MathHelper.clamp((ride.rate - (float) CannonConfig.get().lineClimbSpeed * 1.3f) / 0.15f, 0.0f, 1.0f);
            ride.slideBlend += (slideTarget - ride.slideBlend) * 0.2f;
            ride.prevPhase = ride.phase;
            ride.phase += moved * (float) (Math.PI * 2.0);
            if (entity != client.player) {
                LineData line = LINES.get(ride.line);
                if (line != null) {
                    ride.t = LineGeometry.closestT(line.a(), line.b(), line.sag(), LineRide.grip(entity));
                }
            }
        }
    }

    // ---------------------------------------------------------------- drawing

    public static void render(WorldRenderContext context) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.world == null || (LINES.isEmpty() && pending == null)) {
            linksLastFrame = 0;
            return;
        }
        MatrixStack matrices = context.matrixStack();
        VertexConsumerProvider providers = context.consumers();
        if (matrices == null || providers == null) {
            return;
        }
        Vec3d camera = context.camera().getPos();
        Frustum frustum = context.frustum();
        double maxDistance = (client.options.getClampedViewDistance() + 1) * 16.0;
        int budget = CannonConfig.get().lineRenderBudget;
        float time = client.world.getTime() + context.tickCounter().getTickDelta(false);
        VertexConsumer buffer = providers.getBuffer(RenderLayer.getEntityCutoutNoCull(ChainMesh.TEXTURE));
        int drawn = 0;
        for (LineData line : LINES.values()) {
            Box bounds = new Box(line.a(), line.b()).union(new Box(line.point(0.5), line.point(0.5))).expand(0.5);
            if (frustum != null && !frustum.isVisible(bounds)) {
                continue;
            }
            double distance = Math.sqrt(bounds.squaredMagnitude(camera));
            if (distance > maxDistance) {
                continue;
            }
            int links = (int) Math.min(ChainMesh.MAX_LINKS, line.a().distanceTo(line.b()) / ChainMesh.PITCH + 1);
            boolean detailed = distance < ChainMesh.DETAIL_DISTANCE && budget >= links;
            if (detailed) {
                budget -= links;
            }
            float[] dips = dips(line);
            int riders = dips == null ? 0 : dips.length / 2;
            float wobble = riders == 0 ? 0.0f : Math.min(0.12f, 0.04f * riders) * MathHelper.sin(time * 0.35f + line.id().hashCode());
            matrices.push();
            matrices.translate(line.a().x - camera.x, line.a().y - camera.y, line.a().z - camera.z);
            Vector3f a = new Vector3f();
            Vector3f b = line.b().subtract(line.a()).toVector3f();
            drawn += ChainMesh.drawCurve(buffer, matrices.peek(), client.world, line.a(), a, b, line.sag(), wobble, detailed, 0xFFFFFFFF, dips);
            ChainMesh.shackle(buffer, matrices.peek(), a, WorldRenderer.getLightmapCoordinates(client.world, BlockPos.ofFloored(line.a())));
            ChainMesh.shackle(buffer, matrices.peek(), b, WorldRenderer.getLightmapCoordinates(client.world, BlockPos.ofFloored(line.b())));
            matrices.pop();
        }
        linksLastFrame = drawn;
        if (pending != null && client.player != null) {
            ghost(client.player, matrices, providers, camera);
        }
    }

    /** Riders pull the chain down a little where they hang (at most 8 dips, so it stays light). */
    private static float @Nullable [] dips(LineData line) {
        float[] dips = new float[16];
        int n = 0;
        for (Ride ride : RIDERS.values()) {
            if (ride.line.equals(line.id()) && n < 8) {
                dips[n * 2] = (float) ride.t;
                dips[n * 2 + 1] = 0.1f;
                n++;
            }
        }
        if (n == 0) {
            return null;
        }
        float[] out = new float[n * 2];
        System.arraycopy(dips, 0, out, 0, n * 2);
        return out;
    }

    /** The preview from the first anchor to where the crosshair points: pale while it would work, reddish when too short or too long. */
    private static void ghost(ClientPlayerEntity player, MatrixStack matrices, VertexConsumerProvider providers, Vec3d camera) {
        ItemStack cannon = player.getMainHandStack().isOf(ModItems.CHAIN_CANNON) ? player.getMainHandStack() : player.getOffHandStack();
        if (!cannon.isOf(ModItems.CHAIN_CANNON) || ModComponents.mode(cannon) != CannonMode.CHAIN_LINE) {
            return;
        }
        double range = ModComponents.range(cannon);
        HitResult hit = player.raycast(range + 4.0, 0.0f, false);
        Vec3d target = hit.getType() == HitResult.Type.BLOCK ? hit.getPos() : player.getEyePos().add(player.getRotationVec(1.0f).multiply(range));
        boolean ok = hit.getType() == HitResult.Type.BLOCK;
        Vec3d assisted = AnchorPreview.target();
        if (assisted != null) {
            target = assisted;                                 // where the anchor really goes (after the ledge assist)
            ok = AnchorPreview.status() == AnchorPreview.Status.VALID;
        }
        double span = pending.distanceTo(target);
        ok = ok && span >= CannonConfig.get().minAnchorDistance && span <= range;
        int color = ok ? 0x90E8F0FF : 0x90FF7060;
        VertexConsumer buffer = providers.getBuffer(RenderLayer.getEntityTranslucent(ChainMesh.TEXTURE));
        matrices.push();
        matrices.translate(pending.x - camera.x, pending.y - camera.y, pending.z - camera.z);
        ChainMesh.drawCurve(buffer, matrices.peek(), player.getWorld(), pending, new Vector3f(), target.subtract(pending).toVector3f(),
                (float) (span * CannonConfig.get().lineSag), 0.0f, false, color, null);
        matrices.pop();
    }
}
