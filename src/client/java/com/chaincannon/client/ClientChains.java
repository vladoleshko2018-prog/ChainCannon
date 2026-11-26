package com.chaincannon.client;

import com.chaincannon.chain.Rope;
import com.chaincannon.client.sound.ChainSoundPlayer;
import com.chaincannon.registry.ModParticles;
import com.chaincannon.sound.ChainSound;
import com.chaincannon.config.CannonConfig;
import com.chaincannon.entity.GrappleHookEntity;
import com.chaincannon.entity.HookIndex;
import com.chaincannon.line.LineData;
import com.chaincannon.line.LineGeometry;
import com.chaincannon.net.ClimbInputPayload;
import com.chaincannon.net.LinePayloads;
import com.chaincannon.net.ReleasePayload;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.gui.screen.DeathScreen;
import net.minecraft.client.gui.screen.GameMenuScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.jetbrains.annotations.Nullable;

/**
 * The client half of both modes. Grapple: predicts the pull speed the server uses and moves the local player along the line (the server checks
 * every position); jump lets go. Chain line: the grab key grabs a chain in reach and letting go of it drops the player; while hanging, the
 * climb keys are sent to the server only when they change and the player is moved along the chain with the server's rule. Also: hanging players
 * turn along their chain, and climbing makes the chain rattle and creak.
 */
public final class ClientChains {
    private static int rideInput;
    private static int sentInput;
    private static boolean releaseWasDown;
    private static boolean screenReleaseSent;
    private static boolean grabSent;
    private static @Nullable GrappleHookEntity pulling;
    private static double pullSpeed;
    private static float stamina = 1.0f;

    private ClientChains() {
    }

    public static void tick(MinecraftClient client) {
        ClientPlayerEntity player = client.player;
        if (player == null || client.world == null) {
            reset();
            return;
        }
        tickHooks(client, player);
        tickRide(client, player);
        ClientLines.tickRiders();
        ClientMantle.tick(client);
        AnchorPreview.tick(client);
        KeyHints.tick(client);
        ChainSoundPlayer.tick();
        tickSpeedFx(player);
        gripWarning(player);
        for (AbstractClientPlayerEntity other : client.world.getPlayers()) {
            faceChain(other);
            sounds(client, other);
        }
    }

    public static void reset() {
        rideInput = 0;
        sentInput = 0;
        releaseWasDown = false;
        screenReleaseSent = false;
        grabSent = false;
        pulling = null;
        pullSpeed = 0.0;
        stamina = 1.0f;
        SLIDES.clear();
        TENSIONS.clear();
        PULLS.clear();
        ChainSoundPlayer.stopAll();
        HookIndex.clear();
        ClientMantle.clear();
    }

    /**
     * The Use key (standing in for the unbound grab key) is still held from hanging on a chain or pulling up: it must not fire the cannon
     * until it is let go (otherwise landing on top of a ledge, or jumping off a chain, with Use still down shoots a hook).
     */
    public static boolean useHeldFromChain(MinecraftClient client) {
        return grabSent && ModKeys.GRAB.isUnbound() && client.options.useKey.isPressed();
    }

    /** The grab key counts as already used until it is released (after a pull-up, holding it does not catch the chain again). */
    public static void holdGrab() {
        grabSent = true;
    }

    /** Grip stamina for the HUD (the server keeps its own count and is the one that lets go). */
    public static float stamina() {
        return stamina;
    }

    // ---------------------------------------------------------------- grapple

    private static void tickHooks(MinecraftClient client, ClientPlayerEntity player) {
        CannonConfig config = CannonConfig.get();
        boolean hasHooks = !HookIndex.of(player).isEmpty();
        Screen screen = client.currentScreen;
        // A screen opening lets go (chat, the pause menu and the death screen do not).
        boolean releasingScreen = screen != null && !(screen instanceof ChatScreen) && !(screen instanceof GameMenuScreen) && !(screen instanceof DeathScreen);
        if (releasingScreen && (hasHooks || ClientLines.ride(player) != null) && !screenReleaseSent) {
            send(new ReleasePayload(ReleasePayload.SCREEN));
            screenReleaseSent = true;
        } else if (screen == null) {
            screenReleaseSent = false;
        }

        GrappleHookEntity hook = HookIndex.climbable(player);
        if (hook != pulling) {
            pulling = hook;
            pullSpeed = 0.0;
        }
        if (hook != null) {
            pullSpeed = Math.min(config.pullSpeed, pullSpeed + config.pullAcceleration);
        }
        boolean releaseDown = screen == null && ModKeys.held(ModKeys.RELEASE, client.options.jumpKey);
        if (releaseDown && !releaseWasDown && (hook != null || ClientLines.ride(player) != null)) {
            send(new ReleasePayload(ReleasePayload.JUMP));
        }
        releaseWasDown = releaseDown;
    }

    // ---------------------------------------------------------------- chain lines

    private static void tickRide(MinecraftClient client, ClientPlayerEntity player) {
        CannonConfig config = CannonConfig.get();
        boolean grabDown = client.currentScreen == null && ModKeys.held(ModKeys.GRAB, client.options.useKey);
        ClientLines.Ride ride = ClientLines.ride(player);
        if (ride == null) {
            rideInput = 0;
            sentInput = 0;
            stamina = Math.min(1.0f, stamina + 2.0f / config.gripStaminaTicks);
            if (grabDown && !grabSent && HookIndex.climbable(player) == null && ClientLines.grabbable(player) != null) {
                send(new LinePayloads.Grab(true));               // the server answers with a Rider packet if the grab works
                grabSent = true;
            } else if (!grabDown) {
                grabSent = false;
            }
            return;
        }
        if (!grabDown) {
            send(new LinePayloads.Grab(false));                  // letting go of the key drops the player
            grabSent = false;
        }
        int input = client.currentScreen != null ? 0 : input(client);
        rideInput = input;
        if (input != sentInput) {
            send(new ClimbInputPayload((byte) input));
            sentInput = input;
        }
        if (config.gripStamina) {
            stamina = Math.max(0.0f, stamina - 1.0f / config.gripStaminaTicks);
        }
    }

    private static int input(MinecraftClient client) {
        int input = 0;
        boolean back = ModKeys.held(ModKeys.CLIMB_DOWN, client.options.backKey);
        boolean sneak = ModKeys.held(ModKeys.HANG, client.options.sneakKey);
        if (ModKeys.held(ModKeys.CLIMB_UP, client.options.forwardKey)) {
            input |= Rope.IN_UP;
        }
        if (back) {
            input |= Rope.IN_DOWN;
        }
        if (sneak) {
            input |= Rope.IN_HANG;
        }
        boolean slide;
        if (!ModKeys.SLIDE.isUnbound()) {
            slide = ModKeys.SLIDE.isPressed();
            if (slide) {
                input |= Rope.IN_DOWN;
            }
        } else if ("back_only".equals(CannonConfig.get().slideKey)) {
            slide = back && !sneak;
        } else {
            slide = back && sneak;
        }
        return Rope.validInput(slide ? input | Rope.IN_SLIDE : input);
    }

    /** The local rider's speed along the chain in blocks per second (for the HUD and the camera effects), or 0. */
    public static double rideSpeed(ClientPlayerEntity player) {
        ClientLines.Ride ride = ClientLines.ride(player);
        return ride == null ? 0.0 : Math.abs(ride.motion.v) * 20.0;
    }

    private static void send(net.minecraft.network.packet.CustomPayload payload) {
        if (ClientPlayNetworking.canSend(payload.getId())) {
            ClientPlayNetworking.send(payload);
        }
    }

    // ---------------------------------------------------------------- movement (called from LivingEntityTravelMixin)

    /** Replaces vanilla movement while the local player rides a chain or is pulled by a hook. Returns true if it moved the player. */
    public static boolean travel(ClientPlayerEntity player) {
        if (ClientMantle.travel(player)) {
            return true;
        }
        if (ClientLines.rideTravel(player, rideInput)) {
            return true;
        }
        GrappleHookEntity hook = HookIndex.climbable(player);
        if (hook == null || player.getAbilities().flying || player.isFallFlying()) {
            return false;
        }
        Rope.pull(player, hook.getPos(), pullSpeed, CannonConfig.get().pullArriveDistance);
        player.updateLimbs(false);
        return true;
    }

    // ---------------------------------------------------------------- everyone

    /** A hanging player's body turns along the chain, towards the anchor they climb to (the head still follows the look). */
    private static void faceChain(PlayerEntity player) {
        ClientLines.Ride ride = ClimbPose.hanging(player);
        LineData line = ride == null ? null : ClientLines.line(ride.line);
        if (line == null) {
            return;
        }
        Vec3d along = LineGeometry.tangent(line.a(), line.b(), line.sag(), ride.t).multiply(ride.towardB ? 1.0 : -1.0);
        if (along.x * along.x + along.z * along.z < 0.04) {
            return;                                           // a vertical chain: keep the facing
        }
        float target = (float) (MathHelper.atan2(along.z, along.x) * MathHelper.DEGREES_PER_RADIAN) - 90.0f;
        player.bodyYaw = player.bodyYaw + MathHelper.wrapDegrees(target - player.bodyYaw) * 0.3f;
    }

    /** Every player this client sees: chain loops (slide, tension, grapple pull), hand grabs on the climbing phase, idle creaks, sparks, dust. */
    private static void sounds(MinecraftClient client, PlayerEntity player) {
        int id = player.getId();
        ClientLines.Ride ride = ClientLines.ride(player);
        if (ride != null) {
            float rate = ride.rate();
            float slide = ride.slideBlend(1.0f);
            ensureLoop(SLIDES, ChainSound.SLIDE, player, () -> {
                ClientLines.Ride r = ClientLines.ride(player);
                return r == null ? 0.0f : ChainSound.slideVolume(r.slideBlend(1.0f), r.rate());
            }, () -> {
                ClientLines.Ride r = ClientLines.ride(player);
                return r == null ? 1.0f : ChainSound.slidePitch(r.rate());
            }, ChainSound.slideVolume(slide, rate) > 0.0f);
            ensureLoop(TENSIONS, ChainSound.TENSION, player, () -> {
                ClientLines.Ride r = ClientLines.ride(player);
                return r == null ? 0.0f : ChainSound.tensionVolume(ClientLines.ridersOn(r.line), r.rate()) * 0.6f;
            }, () -> {
                ClientLines.Ride r = ClientLines.ride(player);
                return r == null ? 1.0f : ChainSound.tensionPitch(ClientLines.ridersOn(r.line)) + r.rate() * 0.2f;
            }, true);
            Vec3d hands = com.chaincannon.line.LineRide.grip(player);
            if (ride.handLanded() && ClimbPose.stroke(ride) > 0.15f && slide < 0.5f) {
                ChainSoundPlayer.play(ChainSound.GRAB_HAND, hands, id, 0.5f, 1.0f);
            }
            if (rate < 0.01f && client.world.random.nextInt(160) == 0) {
                ChainSoundPlayer.play(ChainSound.HANG_IDLE, hands, id, 0.15f, 1.0f);
            }
            if (slide > 0.5f && client.world.random.nextFloat() < rate * 2.5f) {
                client.world.addParticle(ModParticles.SPARK, hands.x, hands.y, hands.z, (client.world.random.nextDouble() - 0.5) * 0.1, 0.05,
                        (client.world.random.nextDouble() - 0.5) * 0.1);
            }
            LineData line = ClientLines.line(ride.line);
            if (line != null && rate > 0.35f && client.world.random.nextInt(6) == 0) {
                for (Vec3d anchor : new Vec3d[]{line.a(), line.b()}) {
                    net.minecraft.block.BlockState state = client.world.getBlockState(net.minecraft.util.math.BlockPos.ofFloored(anchor));
                    if (!state.isAir()) {
                        client.world.addParticle(new net.minecraft.particle.BlockStateParticleEffect(net.minecraft.particle.ParticleTypes.BLOCK, state),
                                anchor.x, anchor.y - 0.1, anchor.z, 0.0, 0.0, 0.0);
                    }
                }
            }
        }
        GrappleHookEntity hook = HookIndex.climbable(player);
        if (hook != null) {
            ensureLoop(PULLS, ChainSound.PULL_LOOP, player, () -> {
                GrappleHookEntity h = HookIndex.climbable(player);
                return h != null && ChainSound.pullLoopActive(true, h.getClimbRate()) ? 0.45f : 0.0f;
            }, () -> {
                GrappleHookEntity h = HookIndex.climbable(player);
                return h == null ? 1.0f : 0.9f + Math.min(0.4f, h.getClimbRate());
            }, ChainSound.pullLoopActive(true, hook.getClimbRate()));
        }
    }

    private static final Int2ObjectOpenHashMap<ChainSoundPlayer.Loop> SLIDES = new Int2ObjectOpenHashMap<>();
    private static final Int2ObjectOpenHashMap<ChainSoundPlayer.Loop> TENSIONS = new Int2ObjectOpenHashMap<>();
    private static final Int2ObjectOpenHashMap<ChainSoundPlayer.Loop> PULLS = new Int2ObjectOpenHashMap<>();

    /** Starts the loop for this player if it should play and is not already playing (a finished loop is forgotten). */
    private static void ensureLoop(Int2ObjectOpenHashMap<ChainSoundPlayer.Loop> playing, ChainSound sound, PlayerEntity player,
                                   java.util.function.Supplier<Float> volume, java.util.function.Supplier<Float> pitch, boolean wanted) {
        ChainSoundPlayer.Loop loop = playing.get(player.getId());
        if (loop != null && !loop.isDone()) {
            return;
        }
        playing.remove(player.getId());
        if (wanted) {
            loop = ChainSoundPlayer.loop(sound, player, new ChainSoundPlayer.Loop.Drive() {
                @Override
                public float volume() {
                    return volume.get();
                }

                @Override
                public float pitch() {
                    return pitch.get();
                }
            });
            if (loop != null) {
                playing.put(player.getId(), loop);
            }
        }
    }

    // ---------------------------------------------------------------- speed effects (local rider)

    private static float speedFx;
    private static float prevSpeedFx;

    /** 0 below 6 blocks a second, 1 at 12 and faster: drives the FOV widening, the camera tremble and the speed HUD colour. */
    public static float speedFx(float tickDelta) {
        return MathHelper.lerp(tickDelta, prevSpeedFx, speedFx);
    }

    private static void tickSpeedFx(ClientPlayerEntity player) {
        prevSpeedFx = speedFx;
        float target = MathHelper.clamp(((float) rideSpeed(player) - 6.0f) / 6.0f, 0.0f, 1.0f);
        speedFx += (target - speedFx) * 0.15f;
    }

    private static boolean gripWarned;

    private static void gripWarning(ClientPlayerEntity player) {
        if (!CannonConfig.get().gripStamina || ClientLines.ride(player) == null) {
            gripWarned = false;
            return;
        }
        if (stamina < 0.25f && !gripWarned) {
            gripWarned = true;
            ChainSoundPlayer.play(ChainSound.GRIP_WARNING, com.chaincannon.line.LineRide.grip(player), player.getId(), 0.7f, 1.0f);
        } else if (stamina > 0.35f) {
            gripWarned = false;
        }
    }
}
