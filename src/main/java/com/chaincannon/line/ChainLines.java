package com.chaincannon.line;

import com.chaincannon.ChainCannon;
import com.chaincannon.chain.ChainManager;
import com.chaincannon.chain.ChainSession;
import com.chaincannon.config.CannonConfig;
import com.chaincannon.item.CannonMode;
import com.chaincannon.net.LinePayloads;
import com.chaincannon.registry.ModComponents;
import com.chaincannon.registry.ModGameRules;
import com.chaincannon.registry.ModItems;
import com.chaincannon.registry.ModParticles;
import com.chaincannon.registry.ModSounds;
import com.chaincannon.registry.ModTags;
import com.chaincannon.sound.ChainSound;
import com.chaincannon.sound.ChainSounds;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityWorldChangeEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.advancement.AdvancementEntry;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.entity.ItemEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.particle.BlockStateParticleEffect;
import net.minecraft.particle.ItemStackParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.RegistryKey;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Persistent chains (chain_line mode): placing them (two shots, or one with {@code singleShotLine}), the pending first anchor, every placement
 * rule, the anchor watch (a chain whose anchor block is broken, replaced or pushed away removes itself and drops its hooks), cutting with a tool,
 * and sending each player the chains within their view range, only when that set changes.
 */
public final class ChainLines {
    /** Anchor points sit this far out of the block face. */
    public static final double FACE_OFFSET = 0.06;
    /** How far a player may reach to cut a chain. */
    public static final double CUT_REACH = 5.0;

    public record Anchor(Vec3d point, BlockPos pos, Block block, Direction face) {
    }

    private record Pending(RegistryKey<World> world, Anchor anchor, long expires) {
    }

    public enum ShotResult {
        PENDING, CREATED, REJECTED
    }

    private static final Map<UUID, Pending> PENDING = new HashMap<>();
    private static final Map<UUID, Set<UUID>> KNOWN = new HashMap<>();
    private static final Set<UUID> SYNC_NOW = new HashSet<>();
    /** Chains whose anchor just broke: they creak and shed dust for {@link #STRESS_TICKS}, then snap. */
    private record Breaking(RegistryKey<World> world, long snapAt) {
    }

    private static final Map<UUID, Breaking> BREAKING = new HashMap<>();
    public static final int STRESS_TICKS = 10;

    private ChainLines() {
    }

    public static void register() {
        ServerTickEvents.END_WORLD_TICK.register(ChainLines::tickWorld);
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            KNOWN.remove(handler.getPlayer().getUuid());
            SYNC_NOW.add(handler.getPlayer().getUuid());
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            UUID id = handler.getPlayer().getUuid();
            PENDING.remove(id);
            KNOWN.remove(id);
            SYNC_NOW.remove(id);
        });
        ServerEntityWorldChangeEvents.AFTER_PLAYER_CHANGE_WORLD.register((player, origin, destination) -> {
            cancelPending(player, null);
            Set<UUID> known = KNOWN.remove(player.getUuid());
            if (known != null && !known.isEmpty()) {
                send(player, new LinePayloads.Removed(new ArrayList<>(known)));
            }
            SYNC_NOW.add(player.getUuid());
        });
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (entity instanceof ServerPlayerEntity player) {
                cancelPending(player, null);
            }
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            BREAKING.clear();
            PENDING.clear();
            KNOWN.clear();
            SYNC_NOW.clear();
        });
    }

    // ---------------------------------------------------------------- placing

    /** A chain_line hook bit a valid block. Sets the first anchor, or makes the chain. */
    public static ShotResult onAnchorShot(ChainSession session, ServerWorld world, BlockHitResult hit, BlockState state) {
        ServerPlayerEntity player = session.player();
        Anchor hitAnchor = new Anchor(hit.getPos().add(Vec3d.of(hit.getSide().getVector()).multiply(FACE_OFFSET)), hit.getBlockPos().toImmutable(),
                state.getBlock(), hit.getSide());
        ItemStack cannon = player.getStackInHand(session.hand());
        if (session.singleShotAnchor() != null) {
            return create(player, world, session.singleShotAnchor(), hitAnchor, cannon) ? ShotResult.CREATED : ShotResult.REJECTED;
        }
        Pending pending = PENDING.get(player.getUuid());
        if (pending == null || pending.world() != world.getRegistryKey()) {
            if (!allowedAt(world, hitAnchor.pos())) {
                message(player, "disabled_area");
                return ShotResult.REJECTED;
            }
            PENDING.put(player.getUuid(), new Pending(world.getRegistryKey(), hitAnchor, world.getTime() + CannonConfig.get().pendingAnchorTimeoutTicks));
            send(player, new LinePayloads.Pending(Optional.of(hitAnchor.point())));
            anchorEffects(world, hitAnchor, state);
            message(player, "anchor_set");
            return ShotResult.PENDING;
        }
        if (create(player, world, pending.anchor(), hitAnchor, cannon)) {
            PENDING.remove(player.getUuid());
            send(player, new LinePayloads.Pending(Optional.empty()));
            return ShotResult.CREATED;
        }
        return ShotResult.REJECTED;                        // the first anchor stays: try another second spot
    }

    /** For single-shot chains: the nearest hookable block surface below or beside the shooter, or null. */
    public static @Nullable Anchor ownAnchor(ServerPlayerEntity player) {
        ServerWorld world = player.getServerWorld();
        BlockPos feet = player.getBlockPos();
        Anchor best = null;
        double bestD = Double.MAX_VALUE;
        Vec3d grip = player.getPos().add(0.0, 1.0, 0.0);
        BlockPos below = feet.down();
        BlockState belowState = world.getBlockState(below);
        if (ChainManager.canHookInto(world, below, belowState)) {
            best = new Anchor(new Vec3d(player.getX(), below.getY() + 1.0 + FACE_OFFSET, player.getZ()), below, belowState.getBlock(), Direction.UP);
            bestD = best.point().squaredDistanceTo(grip);
        }
        for (Direction dir : Direction.Type.HORIZONTAL) {
            for (int dy = 0; dy <= 1; dy++) {
                BlockPos pos = feet.up(dy).offset(dir);
                BlockState state = world.getBlockState(pos);
                if (!ChainManager.canHookInto(world, pos, state)) {
                    continue;
                }
                Direction face = dir.getOpposite();
                Vec3d point = Vec3d.ofCenter(pos).add(Vec3d.of(face.getVector()).multiply(0.5 + FACE_OFFSET));
                double d = point.squaredDistanceTo(grip);
                if (d < bestD) {
                    bestD = d;
                    best = new Anchor(point, pos, state.getBlock(), face);
                }
            }
        }
        return best;
    }

    /** Checks every rule, takes the hooks it costs and makes the chain. Tells the player why not if it cannot. */
    public static boolean create(ServerPlayerEntity player, ServerWorld world, Anchor a, Anchor b, ItemStack cannon) {
        CannonConfig config = CannonConfig.get();
        if (!world.getGameRules().getBoolean(ModGameRules.CHAIN_CANNON_ENABLED)) {
            message(player, "disabled");
            return false;
        }
        if (!allowedAt(world, a.pos()) || !allowedAt(world, b.pos()) || !allowedAt(world, player.getBlockPos())) {
            message(player, "disabled_area");
            return false;
        }
        double span = a.point().distanceTo(b.point());
        if (a.pos().equals(b.pos()) || span < config.minAnchorDistance) {
            message(player, "line_too_short");
            return false;
        }
        double range = cannon.isOf(ModItems.CHAIN_CANNON) ? ModComponents.range(cannon) : config.maxLength;
        if (span > range) {
            message(player, "line_too_long");
            return false;
        }
        if (sightBlocked(world, a, b)) {
            message(player, "line_blocked");
            return false;
        }
        ChainLineState state = ChainLineState.of(world);
        if (state.countOwnedBy(player.getUuid()) >= config.maxLinesPerPlayer) {
            message(player, "too_many_lines");
            return false;
        }
        if (state.countTouching(new ChunkPos(a.pos())) >= config.maxLinesPerChunk || state.countTouching(new ChunkPos(b.pos())) >= config.maxLinesPerChunk) {
            message(player, "chunk_full");
            return false;
        }
        boolean creative = player.getAbilities().creativeMode;
        if (!creative && !takeHooks(player, config.ammoPerLine)) {
            message(player, "no_hook");
            return false;
        }
        double sag = Math.min(4.0, span * config.lineSag);
        ChainLine line = new ChainLine(UUID.randomUUID(), a.point(), b.point(), a.pos(), b.pos(), a.block(), b.block(), sag, player.getUuid(),
                creative ? 0 : config.ammoPerLine);
        state.add(line);
        announce(world, line);
        anchorEffects(world, a, world.getBlockState(a.pos()));
        anchorEffects(world, b, world.getBlockState(b.pos()));
        message(player, "line_made");
        AdvancementEntry advancement = player.server.getAdvancementLoader().get(ChainCannon.id("first_bridge"));
        if (advancement != null) {
            player.getAdvancementTracker().grantCriterion(advancement, "bridged");
        }
        return true;
    }

    /** True if the straight line between the anchors passes through a block other than the two anchor blocks. */
    public static boolean sightBlocked(ServerWorld world, Anchor a, Anchor b) {
        BlockHitResult hit = world.raycast(new RaycastContext(a.point(), b.point(), RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE,
                net.minecraft.block.ShapeContext.absent()));
        if (hit.getType() == HitResult.Type.MISS) {
            return false;
        }
        BlockPos at = hit.getBlockPos();
        return !at.equals(a.pos()) && !at.equals(b.pos());
    }

    public static boolean allowedAt(ServerWorld world, BlockPos pos) {
        return !ChainManager.isDisabledArea(world, pos);
    }

    private static boolean takeHooks(ServerPlayerEntity player, int count) {
        if (count <= 0) {
            return true;
        }
        if (player.getInventory().count(ModItems.GRAPPLING_HOOK) < count) {
            return false;
        }
        int left = count;
        for (int i = 0; i < player.getInventory().size() && left > 0; i++) {
            ItemStack stack = player.getInventory().getStack(i);
            if (stack.isOf(ModItems.GRAPPLING_HOOK)) {
                int take = Math.min(left, stack.getCount());
                stack.decrement(take);
                left -= take;
            }
        }
        return true;
    }

    public static boolean hasHooksFor(ServerPlayerEntity player) {
        return player.getAbilities().creativeMode || player.getInventory().count(ModItems.GRAPPLING_HOOK) >= CannonConfig.get().ammoPerLine;
    }

    private static void anchorEffects(ServerWorld world, Anchor anchor, BlockState state) {
        Vec3d p = anchor.point();
        world.playSound(null, p.x, p.y, p.z, ModSounds.ANCHOR_SET, SoundCategory.PLAYERS, 1.0f, 0.9f + world.random.nextFloat() * 0.2f);
        world.spawnParticles(ModParticles.SPARK, p.x, p.y, p.z, 8, 0.08, 0.08, 0.08, 0.15);
        if (!state.isAir()) {
            world.spawnParticles(new BlockStateParticleEffect(ParticleTypes.BLOCK, state), p.x, p.y, p.z, 10, 0.15, 0.15, 0.15, 0.1);
        }
    }

    // ---------------------------------------------------------------- the pending first anchor

    public static @Nullable Vec3d pendingAnchor(ServerPlayerEntity player) {
        Pending pending = PENDING.get(player.getUuid());
        return pending == null ? null : pending.anchor().point();
    }

    /** Forgets the player's first anchor (mode switch, item switch, death, logout, timeout). */
    public static void cancelPending(ServerPlayerEntity player, @Nullable String messageKey) {
        if (PENDING.remove(player.getUuid()) != null) {
            send(player, new LinePayloads.Pending(Optional.empty()));
            if (messageKey != null) {
                message(player, messageKey);
            }
        }
    }

    private static void tickPending(ServerWorld world) {
        if (PENDING.isEmpty()) {
            return;
        }
        for (ServerPlayerEntity player : world.getPlayers()) {
            Pending pending = PENDING.get(player.getUuid());
            if (pending == null) {
                continue;
            }
            if (!player.isAlive() || pending.world() != world.getRegistryKey()) {
                cancelPending(player, null);
            } else if (world.getTime() > pending.expires()) {
                cancelPending(player, "anchor_timeout");
            } else if (!holdsLineCannon(player)) {
                cancelPending(player, "anchor_cancelled");
            }
        }
    }

    private static boolean holdsLineCannon(ServerPlayerEntity player) {
        for (Hand hand : Hand.values()) {
            ItemStack stack = player.getStackInHand(hand);
            if (stack.isOf(ModItems.CHAIN_CANNON) && ModComponents.mode(stack) == CannonMode.CHAIN_LINE) {
                return true;
            }
        }
        return false;
    }

    // ---------------------------------------------------------------- ticking: anchors, pending, sync

    private static void tickWorld(ServerWorld world) {
        tickPending(world);
        ChainLineState state = ChainLineState.of(world);
        long time = world.getTime();
        if (time % 10 == 0 && state.size() > 0) {
            watchAnchors(world, state);
        }
        if (!BREAKING.isEmpty()) {
            snapBroken(world, state);
        }
        LineRiders.tickWorld(world, state);
        for (ServerPlayerEntity player : world.getPlayers()) {
            if (SYNC_NOW.remove(player.getUuid()) || (time + player.getId()) % 20 == 0) {
                sync(player, state);
            }
        }
    }

    /** A chain whose anchor block was broken, replaced or pushed away removes itself and drops its hooks. Unloaded anchors are left alone. */
    public static void watchAnchors(ServerWorld world, ChainLineState state) {
        for (ChainLine line : new ArrayList<>(state.all())) {
            BlockPos broken = null;
            if (world.isChunkLoaded(line.aPos()) && !holds(world, line.aPos(), line.aBlock())) {
                broken = line.aPos();
            } else if (world.isChunkLoaded(line.bPos()) && !holds(world, line.bPos(), line.bBlock())) {
                broken = line.bPos();
            }
            if (broken != null && !BREAKING.containsKey(line.id())) {
                // The warning: half a second of creaking and dust before the chain lets go.
                BREAKING.put(line.id(), new Breaking(world.getRegistryKey(), world.getTime() + STRESS_TICKS));
                Vec3d at = Vec3d.ofCenter(broken);
                ChainSounds.broadcast(world, ChainSound.STRESS, at, 1.0f, null);
                world.spawnParticles(new BlockStateParticleEffect(ParticleTypes.BLOCK, net.minecraft.block.Blocks.GRAVEL.getDefaultState()),
                        at.x, at.y, at.z, 16, 0.25, 0.25, 0.25, 0.05);
            }
        }
    }

    private static void snapBroken(ServerWorld world, ChainLineState state) {
        for (Map.Entry<UUID, Breaking> entry : new ArrayList<>(BREAKING.entrySet())) {
            if (entry.getValue().world() != world.getRegistryKey()) {
                continue;                                     // another dimension's chain
            }
            ChainLine line = state.get(entry.getKey());
            if (line == null) {
                BREAKING.remove(entry.getKey());
            } else if (world.getTime() >= entry.getValue().snapAt()) {
                BREAKING.remove(entry.getKey());
                BlockPos broken = holds(world, line.aPos(), line.aBlock()) ? line.bPos() : line.aPos();
                remove(world, line, Vec3d.ofCenter(broken), true);
            }
        }
    }

    /** True while a chain's anchor has broken and it is about to snap. */
    public static boolean isBreaking(UUID line) {
        return BREAKING.containsKey(line);
    }

    private static boolean holds(ServerWorld world, BlockPos pos, Block block) {
        BlockState state = world.getBlockState(pos);
        return !state.isAir() && state.isOf(block);
    }

    /**
     * Removes a chain: riders let go, nearby clients forget it. With {@code dropAt} its hooks drop there (a broken anchor); otherwise the caller
     * hands them out.
     */
    public static void remove(ServerWorld world, ChainLine line, @Nullable Vec3d dropAt, boolean snapped) {
        ChainLineState state = ChainLineState.of(world);
        if (state.remove(line.id()) == null) {
            return;
        }
        LineRiders.onLineRemoved(world, line.id());
        Vec3d mid = line.middle();
        if (snapped) {
            ChainSounds.broadcast(world, ChainSound.SNAP, mid, 1.0f, null);
            world.spawnParticles(new ItemStackParticleEffect(ParticleTypes.ITEM, new ItemStack(Items.CHAIN)), mid.x, mid.y, mid.z, 16, 0.6, 0.3, 0.6, 0.08);
        }
        if (dropAt != null && line.ammo() > 0) {
            ItemEntity drop = new ItemEntity(world, dropAt.x, dropAt.y, dropAt.z, new ItemStack(ModItems.GRAPPLING_HOOK, line.ammo()));
            drop.setToDefaultPickupDelay();
            world.spawnEntity(drop);
        }
        for (Map.Entry<UUID, Set<UUID>> entry : KNOWN.entrySet()) {
            if (entry.getValue().remove(line.id())) {
                ServerPlayerEntity player = world.getServer().getPlayerManager().getPlayer(entry.getKey());
                if (player != null) {
                    send(player, new LinePayloads.Removed(List.of(line.id())));
                }
            }
        }
    }

    /** Cutting with shears or another tool from {@code #chaincannon:chain_cutters}: the hooks go to whoever cut it. */
    public static boolean cut(ServerPlayerEntity player, UUID id) {
        ServerWorld world = player.getServerWorld();
        ChainLine line = ChainLineState.of(world).get(id);
        if (line == null) {
            return false;
        }
        ItemStack tool = player.getMainHandStack();
        if (!tool.isIn(ModTags.CHAIN_CUTTERS)) {
            return false;
        }
        if (LineGeometry.distance(line.a(), line.b(), line.sag(), player.getEyePos()) > CUT_REACH) {
            return false;
        }
        boolean allowed = "anyone".equals(CannonConfig.get().lineRemoval) || line.owner().equals(player.getUuid()) || player.hasPermissionLevel(2);
        if (!allowed) {
            message(player, "not_your_line");
            return false;
        }
        remove(world, line, null, false);
        Vec3d mid = LineGeometry.point(line.a(), line.b(), line.sag(), LineGeometry.closestT(line.a(), line.b(), line.sag(), player.getEyePos()));
        world.playSound(null, mid.x, mid.y, mid.z, SoundEvents.ENTITY_SHEEP_SHEAR, SoundCategory.PLAYERS, 1.0f, 0.7f);
        world.playSound(null, mid.x, mid.y, mid.z, ModSounds.RELEASE, SoundCategory.PLAYERS, 0.8f, 1.0f);
        if (line.ammo() > 0) {
            ItemStack back = new ItemStack(ModItems.GRAPPLING_HOOK, line.ammo());
            if (!player.getInventory().insertStack(back) || !back.isEmpty()) {
                player.dropItem(back, false);
            }
        }
        if (!player.getAbilities().creativeMode && tool.isDamageable()) {
            tool.damage(1, player, net.minecraft.entity.EquipmentSlot.MAINHAND);
        }
        return true;
    }

    // ---------------------------------------------------------------- sync

    /** Blocks around a player within which chains are sent and drawn. */
    public static double syncRange(ServerWorld world) {
        return (world.getServer().getPlayerManager().getViewDistance() + 1) * 16.0;
    }

    /** Sends the player the chains that came into range and forgets those that left it. Nothing is sent when nothing changed. */
    public static void sync(ServerPlayerEntity player, ChainLineState state) {
        if (!ServerPlayNetworking.canSend(player, LinePayloads.Lines.ID)) {
            return;
        }
        ServerWorld world = player.getServerWorld();
        double range = syncRange(world);
        int radius = (int) Math.ceil((range + CannonConfig.get().rangeHardCap * 0.5) / 16.0);
        Set<UUID> known = KNOWN.computeIfAbsent(player.getUuid(), k -> new HashSet<>());
        Set<UUID> wanted = new HashSet<>();
        List<LineData> added = new ArrayList<>();
        for (ChainLine line : state.near(player.getChunkPos(), radius)) {
            if (line.bounds().squaredMagnitude(player.getPos()) <= range * range) {
                wanted.add(line.id());
                if (known.add(line.id())) {
                    added.add(line.toData());
                }
            }
        }
        List<UUID> gone = new ArrayList<>();
        for (UUID id : known) {
            if (!wanted.contains(id)) {
                gone.add(id);
            }
        }
        gone.forEach(known::remove);
        for (int i = 0; i < added.size(); i += 512) {
            send(player, new LinePayloads.Lines(new ArrayList<>(added.subList(i, Math.min(added.size(), i + 512)))));
        }
        if (!gone.isEmpty()) {
            send(player, new LinePayloads.Removed(gone));
        }
    }

    /** A new chain: everyone in range hears about it at once. */
    private static void announce(ServerWorld world, ChainLine line) {
        double range = syncRange(world);
        for (ServerPlayerEntity player : world.getPlayers()) {
            if (line.bounds().squaredMagnitude(player.getPos()) <= range * range && ServerPlayNetworking.canSend(player, LinePayloads.Lines.ID)) {
                KNOWN.computeIfAbsent(player.getUuid(), k -> new HashSet<>()).add(line.id());
                send(player, new LinePayloads.Lines(List.of(line.toData())));
            }
        }
    }

    public static void send(ServerPlayerEntity player, net.minecraft.network.packet.CustomPayload payload) {
        if (ServerPlayNetworking.canSend(player, payload.getId())) {
            ServerPlayNetworking.send(player, payload);
        }
    }

    private static void message(ServerPlayerEntity player, String key) {
        player.sendMessage(Text.translatable("message.chaincannon." + key), true);
    }
}
