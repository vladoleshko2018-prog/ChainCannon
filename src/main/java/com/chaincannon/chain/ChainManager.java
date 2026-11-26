package com.chaincannon.chain;

import com.chaincannon.ChainCannon;
import com.chaincannon.config.CannonConfig;
import com.chaincannon.entity.GrappleHookEntity;
import com.chaincannon.entity.HookState;
import com.chaincannon.item.CannonMode;
import com.chaincannon.line.ChainLines;
import com.chaincannon.line.LineRiders;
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
import net.minecraft.advancement.AdvancementEntry;
import net.minecraft.block.BlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.particle.BlockStateParticleEffect;
import net.minecraft.particle.ItemStackParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.stat.Stats;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The server's record of every chain: who fired it, how long it is, what it holds. Every rule lives here: firing, attaching, climbing (the
 * length changes only here, from the player's input), and every way a chain ends: released, missed, the block gone, the line of sight
 * blocked, the player dead, gone, teleported, riding, in a screen, holding something else, or the cannon switched off.
 * <p>
 * Nothing is persisted: the hook entity type is never saved and this state is cleared when the server stops, so a restart always starts with
 * no chains and no orphaned hooks.
 */
public final class ChainManager {
    /** A player who moves further than this in one tick was teleported. */
    public static final double TELEPORT_JUMP = 8.0;
    /** A hook is pushed this far out of the face it bit into, so it sits on the block. */
    private static final double FACE_OFFSET = 0.12;

    private static final Map<UUID, List<ChainSession>> SESSIONS = new HashMap<>();
    private static final Map<GrappleHookEntity, ChainSession> BY_HOOK = new IdentityHashMap<>();
    private static final Map<UUID, Integer> INPUTS = new HashMap<>();
    private static final Map<UUID, Integer> RELOADS = new HashMap<>();
    private static final Map<UUID, Integer> LAST_FIRE = new HashMap<>();
    /** Server tick until which a player takes no fall damage (after a pull). */
    private static final Map<UUID, Integer> FALL_GRACE = new HashMap<>();

    public enum FireResult {
        FIRED, RELEASED, NO_AMMO, DISABLED, BLOCKED;

        public boolean consumesClick() {
            return this == FIRED || this == RELEASED;
        }
    }

    private ChainManager() {
    }

    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(ChainManager::tick);
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (entity instanceof ServerPlayerEntity player) {
                endAll(player, ChainEnd.DEATH);
            }
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> endAll(handler.getPlayer(), ChainEnd.LOGOUT));
        ServerEntityWorldChangeEvents.AFTER_PLAYER_CHANGE_WORLD.register((player, origin, destination) -> endAll(player, ChainEnd.DIMENSION));
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> endEverything(ChainEnd.SERVER_STOP));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> clear());
    }

    // ---------------------------------------------------------------- queries

    public static @Nullable ChainSession sessionOf(GrappleHookEntity hook) {
        return BY_HOOK.get(hook);
    }

    public static List<ChainSession> sessions(ServerPlayerEntity player) {
        List<ChainSession> list = SESSIONS.get(player.getUuid());
        return list == null ? List.of() : List.copyOf(list);
    }

    /** The newest chain of this player that holds a block: the one the player climbs. */
    public static @Nullable ChainSession climbSession(ServerPlayerEntity player) {
        List<ChainSession> list = SESSIONS.get(player.getUuid());
        if (list == null) {
            return null;
        }
        for (int i = list.size() - 1; i >= 0; i--) {
            ChainSession session = list.get(i);
            if (session.attachedPos != null) {
                return session;
            }
        }
        return null;
    }

    public static int activeChains() {
        return BY_HOOK.size();
    }

    // ---------------------------------------------------------------- firing

    /** Shots closer together than this are dropped whatever the cooldown setting: the fire packet rate limit. */
    public static final int MIN_FIRE_INTERVAL = 4;
    /** Grapple shots never come faster than this, so pulls cannot be chained into flight. */
    public static final int MIN_GRAPPLE_COOLDOWN = 10;

    /** Right-click with the cannon (server side). With the most chains out already, the click reels them all in instead. */
    public static FireResult fire(ServerPlayerEntity player, Hand hand) {
        ServerWorld world = player.getServerWorld();
        CannonConfig config = CannonConfig.get();
        ItemStack cannon = player.getStackInHand(hand);
        if (!cannon.isOf(ModItems.CHAIN_CANNON) || player.isSpectator() || player.hasVehicle()) {
            return FireResult.BLOCKED;
        }
        CannonMode mode = ModComponents.mode(cannon);
        int now = world.getServer().getTicks();
        Integer last = LAST_FIRE.get(player.getUuid());
        if (last != null && now - last < MIN_FIRE_INTERVAL && now >= last) {
            return FireResult.BLOCKED;                         // packet spam: dropped silently
        }
        if (com.chaincannon.line.Mantling.isMantling(player)) {
            return FireResult.BLOCKED;                         // pulling up over an edge
        }
        if (mode == CannonMode.GRAPPLE && (LineRiders.isRiding(player) || player.getAbilities().flying)) {
            return FireResult.BLOCKED;                         // hanging on a chain line, or flying in creative: ignored
        }
        if (!world.getGameRules().getBoolean(ModGameRules.CHAIN_CANNON_ENABLED)) {
            message(player, "disabled");
            return FireResult.DISABLED;
        }
        if (isDisabledArea(world, player.getBlockPos())) {
            message(player, "disabled_area");
            return FireResult.DISABLED;
        }
        List<ChainSession> own = SESSIONS.get(player.getUuid());
        if (own != null && own.size() >= config.maxChainsPerPlayer) {
            endAll(player, ChainEnd.RELEASED);
            return FireResult.RELEASED;
        }
        boolean creative = player.getAbilities().creativeMode;
        ItemStack ammo = ItemStack.EMPTY;
        ChainLines.Anchor ownAnchor = null;
        if (mode == CannonMode.GRAPPLE) {
            ammo = creative ? ItemStack.EMPTY : findAmmo(player);
            if (!creative && ammo.isEmpty()) {
                noHook(player, world);
                return FireResult.NO_AMMO;
            }
        } else {
            // A chain line costs its hooks only when the chain is made; the shot needs enough of them to make one.
            if (!ChainLines.hasHooksFor(player)) {
                noHook(player, world);
                return FireResult.NO_AMMO;
            }
            if (config.singleShotLine) {
                ownAnchor = ChainLines.ownAnchor(player);
                if (ownAnchor == null) {
                    message(player, "no_anchor_here");
                    return FireResult.BLOCKED;
                }
            }
        }

        Vec3d muzzle = muzzle(player, hand);
        Vec3d velocity = player.getRotationVec(1.0f).multiply(config.hookSpeed);
        GrappleHookEntity hook = GrappleHookEntity.launch(world, player, hand, muzzle, velocity);
        boolean ammoTaken = mode == CannonMode.GRAPPLE && !creative;
        ChainSession session = new ChainSession(player, hook, hand, ammoTaken, ModComponents.range(cannon), mode, ownAnchor);
        session.length = hook.getLength();
        SESSIONS.computeIfAbsent(player.getUuid(), k -> new ArrayList<>(2)).add(session);
        BY_HOOK.put(hook, session);
        world.spawnEntity(hook);
        LAST_FIRE.put(player.getUuid(), now);

        if (ammoTaken) {
            ammo.decrement(1);
        }
        if (!creative) {
            cannon.damage(1, player, LivingEntity.getSlotForHand(hand));
        }
        int cooldown = mode == CannonMode.GRAPPLE ? Math.max(config.cooldownTicks, MIN_GRAPPLE_COOLDOWN) : config.cooldownTicks;
        if (cooldown > 0) {
            player.getItemCooldownManager().set(ModItems.CHAIN_CANNON, cooldown);
            RELOADS.put(player.getUuid(), now + cooldown);
        }
        player.incrementStat(Stats.USED.getOrCreateStat(ModItems.CHAIN_CANNON));
        ChainSounds.broadcast(world, ChainSound.CANNON_FIRE, muzzle, 1.0f, player);   // the shooter's client already played it
        Vec3d out = muzzle.add(velocity.normalize().multiply(0.3));
        world.spawnParticles(ParticleTypes.SMOKE, out.x, out.y, out.z, 3, 0.04, 0.04, 0.04, 0.01);
        world.spawnParticles(ModParticles.SPARK, out.x, out.y, out.z, 5, 0.05, 0.05, 0.05, 0.12);
        return FireResult.FIRED;
    }

    private static void noHook(ServerPlayerEntity player, ServerWorld world) {
        message(player, "no_hook");
        world.playSound(null, player.getX(), player.getEyeY(), player.getZ(), SoundEvents.BLOCK_DISPENSER_FAIL, SoundCategory.PLAYERS, 0.6f, 1.4f);
    }

    /** Ammunition is taken like arrows: off hand, main hand, then the inventory. */
    private static ItemStack findAmmo(ServerPlayerEntity player) {
        for (Hand hand : Hand.values()) {
            ItemStack stack = player.getStackInHand(hand);
            if (stack.isOf(ModItems.GRAPPLING_HOOK)) {
                return stack;
            }
        }
        for (int i = 0; i < player.getInventory().size(); i++) {
            ItemStack stack = player.getInventory().getStack(i);
            if (stack.isOf(ModItems.GRAPPLING_HOOK)) {
                return stack;
            }
        }
        return ItemStack.EMPTY;
    }

    /** Roughly where the cannon's muzzle is: in front of the eyes, towards the hand that holds it. */
    public static Vec3d muzzle(LivingEntity player, Hand hand) {
        Vec3d look = player.getRotationVec(1.0f);
        Vec3d right = look.crossProduct(new Vec3d(0.0, 1.0, 0.0));
        right = right.lengthSquared() < 1.0E-6 ? new Vec3d(1.0, 0.0, 0.0) : right.normalize();
        double side = CannonHand.side(player, hand) * 0.25;           // the main hand on the Main Hand option's side, the off hand opposite
        return player.getEyePos().add(look.multiply(0.6)).add(right.multiply(side)).add(0.0, -0.15, 0.0);
    }

    /** Sneak + use: grapple <-> chain line. Anything in flight or pending comes back first; a cue plays. */
    public static void switchMode(ServerPlayerEntity player, Hand hand) {
        ItemStack cannon = player.getStackInHand(hand);
        if (!cannon.isOf(ModItems.CHAIN_CANNON)) {
            return;
        }
        CannonMode next = ModComponents.mode(cannon).next();
        cannon.set(ModComponents.FIRE_MODE, next);
        endAll(player, ChainEnd.MODE_SWITCH);
        ChainLines.cancelPending(player, null);
        ServerWorld world = player.getServerWorld();
        world.playSound(null, player.getX(), player.getEyeY(), player.getZ(), SoundEvents.BLOCK_CHAIN_HIT, SoundCategory.PLAYERS, 0.8f,
                next == CannonMode.GRAPPLE ? 1.3f : 0.8f);
        world.playSound(null, player.getX(), player.getEyeY(), player.getZ(), ModSounds.RELOAD, SoundCategory.PLAYERS, 0.5f, 1.4f);
        Vec3d at = muzzle(player, hand);
        world.spawnParticles(ModParticles.SPARK, at.x, at.y, at.z, 4, 0.05, 0.05, 0.05, 0.05);
        player.sendMessage(Text.translatable("message.chaincannon.mode_switched", Text.translatable(next.translationKey())), true);
    }

    // ---------------------------------------------------------------- the hook lands

    public static void onHookHitBlock(ChainSession session, BlockHitResult hit) {
        GrappleHookEntity hook = session.hook();
        ServerWorld world = (ServerWorld) hook.getWorld();
        hit = com.chaincannon.line.LedgeAssist.apply(world, hit, CannonConfig.get());    // the side just under a free top: anchor on the top edge
        BlockPos pos = hit.getBlockPos();
        BlockState state = world.getBlockState(pos);
        Vec3d at = hit.getPos();
        boolean fluid = !state.getFluidState().isEmpty() && state.getCollisionShape(world, pos).isEmpty();
        if (fluid) {
            world.spawnParticles(ParticleTypes.SPLASH, at.x, at.y + 0.1, at.z, 8, 0.15, 0.05, 0.15, 0.1);
            world.playSound(null, at.x, at.y, at.z, SoundEvents.ENTITY_FISHING_BOBBER_SPLASH, SoundCategory.PLAYERS, 0.5f, 1.2f);
            hook.setPosition(at.x, at.y, at.z);
            end(session, ChainEnd.MISSED);
            return;
        }
        if (!canHookInto(world, pos, state)) {
            world.spawnParticles(ModParticles.SPARK, at.x, at.y, at.z, 6, 0.05, 0.05, 0.05, 0.15);
            world.playSound(null, at.x, at.y, at.z, ModSounds.HOOK_BOUNCE, SoundCategory.PLAYERS, 0.9f, 1.0f);
            hook.setPosition(at.x, at.y, at.z);
            end(session, ChainEnd.MISSED);
            return;
        }
        if (session.mode() == CannonMode.CHAIN_LINE) {
            hook.setPosition(at.x, at.y, at.z);
            ChainLines.ShotResult result = ChainLines.onAnchorShot(session, world, hit, state);
            end(session, result == ChainLines.ShotResult.CREATED ? ChainEnd.LINE_MADE : ChainEnd.LINE_ANCHOR);
            return;
        }
        Vec3d seat = at.add(Vec3d.of(hit.getSide().getVector()).multiply(FACE_OFFSET));
        hook.attachToBlock(seat, hit.getSide());
        session.attachedPos = pos.toImmutable();
        session.attachedBlock = state.getBlock();
        session.length = MathHelper.clamp(seat.distanceTo(Rope.grip(session.player())), Rope.MIN_LENGTH, session.maxLength());
        session.losBlockedTicks = 0;
        session.pullSpeed = 0.0;
        session.stalledTicks = 0;
        hook.setLength(session.length);
        world.spawnParticles(new BlockStateParticleEffect(ParticleTypes.BLOCK, state), seat.x, seat.y, seat.z, 12, 0.15, 0.15, 0.15, 0.1);
        world.spawnParticles(ModParticles.SPARK, seat.x, seat.y, seat.z, 8, 0.05, 0.05, 0.05, 0.18);
    }

    public static void onHookHitEntity(ChainSession session, Entity target) {
        GrappleHookEntity hook = session.hook();
        hook.attachToEntity(target);
        session.target = target;
        session.length = MathHelper.clamp(hook.getPos().distanceTo(Rope.grip(session.player())), Rope.MIN_LENGTH, session.maxLength());
        hook.setLength(session.length);
    }

    public static void onHookMissed(ChainSession session, boolean bounced) {
        end(session, ChainEnd.MISSED);
    }

    /** Not air, not a liquid, not in {@code #chaincannon:unhookable}, not in an area where the cannon is switched off. */
    public static boolean canHookInto(ServerWorld world, BlockPos pos, BlockState state) {
        if (state.isAir() || state.isIn(ModTags.UNHOOKABLE) || state.getCollisionShape(world, pos).isEmpty()) {
            return false;
        }
        return !isDisabledArea(world, pos);
    }

    // ---------------------------------------------------------------- client requests (already rate-limited and checked by ChainNetworking)

    /** The climb keys held by the player. Returns false when the player has no chain to climb (the input is ignored). */
    public static boolean setInput(ServerPlayerEntity player, int input) {
        List<ChainSession> list = SESSIONS.get(player.getUuid());
        if (list == null || list.isEmpty()) {
            INPUTS.remove(player.getUuid());
            return false;
        }
        INPUTS.put(player.getUuid(), input & Rope.IN_ALL);
        return true;
    }

    /** The player jumped off the chain: a small launch along the chain on top of the swing the server saw, then the hook reels in. */
    public static boolean jumpOff(ServerPlayerEntity player) {
        ChainSession session = climbSession(player);
        if (session == null) {
            return false;
        }
        CannonConfig config = CannonConfig.get();
        if (session.waitingMantle && session.attachedPos != null) {
            BlockPos anchor = session.attachedPos;
            endAll(player, ChainEnd.ARRIVED);
            com.chaincannon.line.Mantling.tryStart(player, anchor, null);     // no room any more: let go, as a jump always did
            return true;
        }
        Vec3d to = session.hook().getPos().subtract(Rope.grip(player));
        if (config.releaseLaunch > 0.0 && to.lengthSquared() > 1.0E-4) {
            Vec3d swing = player.getPos().subtract(session.lastPos);
            if (swing.length() > Rope.MAX_SPEED) {
                swing = swing.normalize().multiply(Rope.MAX_SPEED);
            }
            player.setVelocity(swing.add(to.normalize().multiply(config.releaseLaunch)).add(0.0, 0.1, 0.0));
            player.velocityModified = true;
        }
        endAll(player, ChainEnd.JUMPED);
        return true;
    }

    /** A screen was opened on the client (the server only sees container screens itself). */
    public static boolean screenOpened(ServerPlayerEntity player) {
        List<ChainSession> list = SESSIONS.get(player.getUuid());
        if (list == null || list.isEmpty()) {
            return false;
        }
        endAll(player, ChainEnd.SCREEN);
        return true;
    }

    // ---------------------------------------------------------------- ticking

    private static void tick(MinecraftServer server) {
        if (!BY_HOOK.isEmpty()) {
            for (ChainSession session : new ArrayList<>(BY_HOOK.values())) {
                if (BY_HOOK.get(session.hook()) == session) {
                    tickSession(session);
                }
            }
        }
        if (!RELOADS.isEmpty()) {
            int now = server.getTicks();
            RELOADS.entrySet().removeIf(entry -> {
                if (entry.getValue() > now) {
                    return false;
                }
                ServerPlayerEntity player = server.getPlayerManager().getPlayer(entry.getKey());
                if (player != null && player.isAlive() && (player.getMainHandStack().isOf(ModItems.CHAIN_CANNON) || player.getOffHandStack().isOf(ModItems.CHAIN_CANNON))) {
                    player.getWorld().playSound(null, player.getX(), player.getEyeY(), player.getZ(), ModSounds.RELOAD, SoundCategory.PLAYERS, 0.6f, 1.0f);
                }
                return true;
            });
        }
    }

    /** Public for the gametests, which tick a session by hand between moves of a test player. */
    public static void tickSession(ChainSession session) {
        ServerPlayerEntity player = session.player();
        GrappleHookEntity hook = session.hook();
        if (!player.isAlive()) {
            end(session, ChainEnd.DEATH);
            return;
        }
        if (player.isRemoved() || player.isDisconnected()) {
            end(session, ChainEnd.LOGOUT);
            return;
        }
        if (hook.isRemoved()) {
            end(session, ChainEnd.HOOK_GONE);                 // its chunk unloaded, or something killed it
            return;
        }
        if (hook.getWorld() != player.getWorld()) {
            end(session, ChainEnd.DIMENSION);
            return;
        }
        ServerWorld world = player.getServerWorld();
        if (!world.getGameRules().getBoolean(ModGameRules.CHAIN_CANNON_ENABLED)) {
            end(session, ChainEnd.DISABLED);
            return;
        }
        if (player.hasVehicle()) {
            end(session, ChainEnd.VEHICLE);
            return;
        }
        if (player.isSpectator() || player.getAbilities().flying) {
            end(session, ChainEnd.FLYING);
            return;
        }
        Hand other = CannonHand.other(session.hand());
        if (player.getStackInHand(session.hand()) != session.cannon() && player.getStackInHand(other) == session.cannon()) {
            session.moveTo(other);                                     // swap hands: the chain goes with the cannon
        } else if (!player.getStackInHand(session.hand()).isOf(ModItems.CHAIN_CANNON)) {
            end(session, ChainEnd.SWITCHED_ITEM);
            return;
        }
        if (player.currentScreenHandler != player.playerScreenHandler) {
            end(session, ChainEnd.SCREEN);
            return;
        }
        if (player.getPos().squaredDistanceTo(session.lastPos) > TELEPORT_JUMP * TELEPORT_JUMP) {
            end(session, ChainEnd.TELEPORT);
            return;
        }
        if (session.age % 20 == 10 && isDisabledArea(world, player.getBlockPos())) {
            end(session, ChainEnd.DISABLED_AREA);
            return;
        }
        session.age++;
        if (hook.getState() == HookState.FLYING && session.age > GrappleHookEntity.MAX_FLIGHT_TICKS + 20) {
            end(session, ChainEnd.MISSED);                    // flight watchdog: the hook stopped ticking (its chunk no longer ticks)
            return;
        }
        if (hook.getState() == HookState.ATTACHED && !tickAttached(session, world)) {
            return;
        }
        session.lastPos = player.getPos();
    }

    /** Returns false if the chain ended. */
    private static boolean tickAttached(ChainSession session, ServerWorld world) {
        CannonConfig config = CannonConfig.get();
        ServerPlayerEntity player = session.player();
        GrappleHookEntity hook = session.hook();
        int input = session.target != null ? Rope.IN_UP : 0;          // a hooked mob is reeled in on its own
        session.input = input;

        if (session.target != null) {
            return tickPull(session, world, config, input);
        }
        BlockPos pos = session.attachedPos;
        if (pos == null || !world.isChunkLoaded(pos)) {
            end(session, ChainEnd.HOOK_GONE);
            return false;
        }
        BlockState state = world.getBlockState(pos);
        if (state.isAir() || state.getBlock() != session.attachedBlock) {
            end(session, ChainEnd.BLOCK_GONE);                // broken, pushed away by a piston, replaced
            return false;
        }
        Vec3d hookPos = hook.getPos();
        Vec3d grip = Rope.grip(player);
        double distance = grip.distanceTo(hookPos);

        if (session.age % 4 == 0) {
            session.losBlockedTicks = sightBlocked(world, player, hookPos, pos) ? session.losBlockedTicks + 4 : 0;
            if (session.losBlockedTicks >= config.lineOfSightBreakTicks - 10 && session.losBlockedTicks < config.lineOfSightBreakTicks - 6) {
                // Half a second before it snaps: the chain groans and the hook grinds dust out of the block.
                ChainSounds.broadcast(world, ChainSound.STRESS, hookPos, 1.0f, null);
                world.spawnParticles(new BlockStateParticleEffect(ParticleTypes.BLOCK, state), hookPos.x, hookPos.y, hookPos.z, 10, 0.1, 0.1, 0.1, 0.05);
            }
            if (session.losBlockedTicks >= config.lineOfSightBreakTicks) {
                end(session, ChainEnd.LINE_OF_SIGHT);
                return false;
            }
        }

        // The pull: the server reels the chain in, speeding up to pullSpeed; the player follows along the line (the client moves them with the
        // same rule, through real collisions) and the server checks every position against the chain.
        CannonConfig cfg = config;
        if (distance <= cfg.pullArriveDistance) {
            if (session.waitingMantle) {
                player.fallDistance = 0.0f;                   // hanging at the hook until jump pulls them up
                grantFallGrace(player);
                session.lastPos = player.getPos();
                return true;
            }
            // Arrived: with room above or beside the hook, a pull-up over the edge instead of letting go.
            BlockPos anchor = session.attachedPos;
            if (!cfg.mantleOff() && cfg.mantleOnJump() && com.chaincannon.line.Mantle.find(world, player, anchor, player.getPos()) != null) {
                session.waitingMantle = true;
                return true;
            }
            end(session, ChainEnd.ARRIVED);
            if (!cfg.mantleOff() && !cfg.mantleOnJump()) {
                com.chaincannon.line.Mantling.tryStart(player, anchor, null);
            }
            return false;
        }
        if (!session.pullFrozen) {
            session.pullSpeed = Math.min(cfg.pullSpeed, session.pullSpeed + cfg.pullAcceleration);
            if (distance > session.length + Rope.BLOCKED_SLACK + 0.3) {
                session.stalledTicks++;                       // held back by a block: the chain waits instead of winding on
            } else {
                double before = session.length;
                session.length = Math.max(cfg.pullArriveDistance * 0.8, Math.min(session.length, distance + 0.1) - session.pullSpeed);
                if (before - session.length > 0.02) {
                    session.stalledTicks = 0;
                    climbed(session, before - session.length, cfg);
                }
            }
            if (session.stalledTicks >= cfg.pullStallTicks) {
                end(session, ChainEnd.STALLED);
                return false;
            }
        }
        hook.setLength(session.length);
        player.fallDistance = 0.0f;                           // no fall damage while pulled
        grantFallGrace(player);

        // Server-side speed cap: nothing moves a pulled player faster than the pull (plus a margin for gravity and latency).
        double moved = player.getPos().distanceTo(session.lastPos);
        if (moved > cfg.pullSpeed + 1.5 && !player.isFallFlying()) {
            player.networkHandler.requestTeleport(session.lastPos.x, session.lastPos.y, session.lastPos.z, player.getYaw(), player.getPitch());
            return true;
        }
        if (distance > session.length + 8.0) {
            end(session, ChainEnd.OVERSTRETCHED);
            return false;
        }
        if (distance > session.length + tolerance(config)) {
            pullBack(session, hookPos);
        }
        return true;
    }

    /** How far beyond the chain the server lets a player be before it moves them back (covers a few ticks of latency). */
    public static double tolerance(CannonConfig config) {
        return 1.0 + config.climbSpeed * 6.0;
    }

    /** A hooked entity: the climb-up key reels it in, the chain drags it towards the player whenever it is further than the chain allows. */
    private static boolean tickPull(ChainSession session, ServerWorld world, CannonConfig config, int input) {
        Entity target = session.target;
        ServerPlayerEntity player = session.player();
        if (target == null || target.isRemoved() || !target.isAlive() || target.getWorld() != world) {
            end(session, ChainEnd.TARGET_GONE);
            return false;
        }
        Vec3d at = target.getPos().add(0.0, target.getHeight() * 0.5, 0.0);
        Vec3d grip = Rope.grip(player);
        double distance = grip.distanceTo(at);
        if (distance > session.maxLength() + 4.0) {
            end(session, ChainEnd.OVERSTRETCHED);
            return false;
        }
        session.length = Rope.nextLength(session.length, distance, input, 1.0, config.climbSpeed, session.maxLength());
        if (distance > session.length && config.pullStrength > 0.0) {
            Vec3d pull = grip.subtract(at).normalize().multiply(Math.min(config.pullStrength, distance - session.length));
            target.addVelocity(pull.x, pull.y + 0.02, pull.z);
            target.velocityModified = true;
        }
        session.hook().setLength(session.length);
        return true;
    }

    private static boolean sightBlocked(ServerWorld world, ServerPlayerEntity player, Vec3d hookPos, BlockPos attached) {
        BlockHitResult hit = world.raycast(new RaycastContext(player.getEyePos(), hookPos, RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, player));
        if (hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(attached)) {
            return false;
        }
        return hit.getPos().squaredDistanceTo(hookPos) > 0.6 * 0.6;
    }

    /** Moves a player who is further from the hook than the chain allows back onto the chain, stopping at any block on the way. */
    private static void pullBack(ChainSession session, Vec3d hookPos) {
        ServerPlayerEntity player = session.player();
        Vec3d grip = Rope.grip(player);
        Vec3d off = grip.subtract(hookPos);
        double d = off.length();
        if (d < 1.0E-6) {
            return;
        }
        Vec3d delta = hookPos.add(off.multiply(session.length / d)).subtract(grip);
        delta = Entity.adjustMovementForCollisions(player, delta, player.getBoundingBox(), player.getWorld(), List.of());
        player.networkHandler.requestTeleport(player.getX() + delta.x, player.getY() + delta.y, player.getZ() + delta.z, player.getYaw(), player.getPitch());
        session.lastPos = player.getPos();
    }

    private static void climbed(ChainSession session, double amount, CannonConfig config) {
        ServerPlayerEntity player = session.player();
        double before = session.climbedUp;
        session.climbedUp += amount;
        if (config.hungerPerBlock > 0.0) {
            player.addExhaustion((float) (amount * config.hungerPerBlock));
        }
        if (before < 3.0 && session.climbedUp >= 3.0) {
            AdvancementEntry advancement = player.server.getAdvancementLoader().get(ChainCannon.id("first_climb"));
            if (advancement != null) {
                player.getAdvancementTracker().grantCriterion(advancement, "climbed");
            }
        }
    }

    // ---------------------------------------------------------------- ending chains

    public static void endAll(ServerPlayerEntity player, ChainEnd reason) {
        List<ChainSession> list = SESSIONS.get(player.getUuid());
        if (list == null) {
            return;
        }
        for (ChainSession session : new ArrayList<>(list)) {
            end(session, reason);
        }
    }

    public static void endEverything(ChainEnd reason) {
        for (ChainSession session : new ArrayList<>(BY_HOOK.values())) {
            end(session, reason);
        }
    }

    public static void end(ChainSession session, ChainEnd reason) {
        if (BY_HOOK.remove(session.hook()) == null) {
            return;                                           // already ended
        }
        ServerPlayerEntity player = session.player();
        List<ChainSession> list = SESSIONS.get(player.getUuid());
        if (list != null) {
            list.remove(session);
            if (list.isEmpty()) {
                SESSIONS.remove(player.getUuid());
                INPUTS.remove(player.getUuid());
            }
        }
        GrappleHookEntity hook = session.hook();
        ServerWorld world = (ServerWorld) hook.getWorld();
        if (session.attachedPos != null && reason.kind() != ChainEnd.Kind.VANISH) {
            grantFallGrace(player);                           // a pull that ends in the air ends softly
        }
        switch (reason.kind()) {
            case RETRACT -> {
                if (!hook.isRemoved()) {
                    hook.startRetracting();
                }
            }
            case VANISH -> hook.discard();
            case BREAK -> {
                Vec3d mid = hook.getPos().lerp(Rope.grip(player), 0.5);
                world.spawnParticles(new ItemStackParticleEffect(ParticleTypes.ITEM, new ItemStack(Items.CHAIN)), mid.x, mid.y, mid.z, 16, 0.4, 0.4, 0.4, 0.08);
                world.spawnParticles(ModParticles.SPARK, hook.getX(), hook.getY(), hook.getZ(), 8, 0.05, 0.05, 0.05, 0.15);
                if (!hook.isRemoved()) {
                    hook.snap();
                }
            }
        }
        if (reason.returnsHook() && session.ammoTaken()) {
            giveBack(player);
        }
        if (reason.message() != null && player.isAlive() && !player.isDisconnected()) {
            message(player, reason.message());
        }
    }

    /** The hook goes back into the inventory; if it is full, or the player died, it drops where the player is. */
    private static void giveBack(ServerPlayerEntity player) {
        ItemStack stack = new ItemStack(ModItems.GRAPPLING_HOOK);
        if (!player.isAlive()) {
            player.dropItem(stack, true, false);
            return;
        }
        if (!player.getInventory().insertStack(stack) || !stack.isEmpty()) {
            player.dropItem(stack, false);
        }
    }

    // ---------------------------------------------------------------- rules

    /** True if a block in {@code #chaincannon:disables_cannon} is within {@code disableRadius} of {@code center}. Free when the tag is empty. */
    public static boolean isDisabledArea(ServerWorld world, BlockPos center) {
        int r = CannonConfig.get().disableRadius;
        if (r <= 0 || !Registries.BLOCK.iterateEntries(ModTags.NO_USE).iterator().hasNext()) {
            return false;
        }
        for (BlockPos pos : BlockPos.iterate(center.add(-r, -r, -r), center.add(r, r, r))) {
            if (world.getBlockState(pos).isIn(ModTags.NO_USE)) {
                return true;
            }
        }
        return false;
    }

    private static void message(ServerPlayerEntity player, String key) {
        player.sendMessage(Text.translatable("message.chaincannon." + key), true);
    }

    /** No fall damage for {@code fallGraceTicks} from now. */
    public static void grantFallGrace(ServerPlayerEntity player) {
        FALL_GRACE.put(player.getUuid(), player.server.getTicks() + CannonConfig.get().fallGraceTicks);
    }

    public static boolean inFallGrace(ServerPlayerEntity player) {
        Integer until = FALL_GRACE.get(player.getUuid());
        if (until == null) {
            return false;
        }
        if (player.server.getTicks() > until) {
            FALL_GRACE.remove(player.getUuid());
            return false;
        }
        return true;
    }

    private static void clear() {
        FALL_GRACE.clear();
        LAST_FIRE.clear();
        SESSIONS.clear();
        BY_HOOK.clear();
        INPUTS.clear();
        RELOADS.clear();
    }
}
