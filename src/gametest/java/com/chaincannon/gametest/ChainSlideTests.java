package com.chaincannon.gametest;

import com.chaincannon.ChainCannon;
import com.chaincannon.chain.Rope;
import com.chaincannon.config.CannonConfig;
import com.chaincannon.line.ChainLine;
import com.chaincannon.line.ChainLineState;
import com.chaincannon.line.ChainLines;
import com.chaincannon.line.LineGeometry;
import com.chaincannon.line.LineRide;
import com.chaincannon.line.LineRiders;
import com.chaincannon.net.ChainNetworking;
import com.chaincannon.sound.ChainSound;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.block.Blocks;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.vehicle.BoatEntity;
import net.minecraft.registry.Registries;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.TeleportTarget;
import net.minecraft.world.World;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static com.chaincannon.gametest.ChainTestKit.anchor;
import static com.chaincannon.gametest.ChainTestKit.bridge;
import static com.chaincannon.gametest.ChainTestKit.done;
import static com.chaincannon.gametest.ChainTestKit.lineOwnedBy;
import static com.chaincannon.gametest.ChainTestKit.simulateClient;
import static com.chaincannon.gametest.ChainTestKit.underBridge;

/** Sliding on chain lines, its limits and failure cases, and the chain sound rules and files. */
public class ChainSlideTests implements FabricGameTest {
    private static final int SLIDE = Rope.IN_DOWN | Rope.IN_SLIDE;
    private static final Vec3d TOP = new Vec3d(0.0, 24.0, 0.0);
    private static final Vec3d STEEP_END = new Vec3d(18.0, 0.0, 0.0);

    private static double speedAfter(Vec3d a, Vec3d b, int ticks) {
        LineRide.Motion m = new LineRide.Motion(0.2);
        for (int i = 0; i < ticks; i++) {
            LineRide.step(m, a, b, 0.0, SLIDE, true, CannonConfig.get(), Double.MAX_VALUE, null);
        }
        return Math.abs(m.v);
    }

    // ---------------------------------------------------------------- the physics (pure)

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 20)
    public void slideAccelerationScalesWithSlope(TestContext ctx) {
        CannonConfig config = CannonConfig.get();
        double flat = speedAfter(new Vec3d(0, 0, 0), new Vec3d(30, 0, 0), 15);
        double gentle = speedAfter(new Vec3d(0, 6, 0), new Vec3d(30, 0, 0), 15);
        double steep = speedAfter(TOP, STEEP_END, 15);
        ctx.assertTrue(Math.abs(flat - config.lineClimbSpeed) < 1.0E-6, "no slide on a level chain, only normal speed (" + flat + ")");
        ctx.assertTrue(steep > gentle && gentle > flat, "steeper chains slide faster (" + flat + " < " + gentle + " < " + steep + ")");
        done(ctx);
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 20)
    public void slideSpeedIsCapped(TestContext ctx) {
        CannonConfig config = CannonConfig.get();
        LineRide.Motion m = new LineRide.Motion(0.05);
        Vec3d a = new Vec3d(0, 120, 0);
        Vec3d b = new Vec3d(20, 0, 0);
        double max = 0.0;
        for (int i = 0; i < 400 && m.t < 0.99; i++) {
            LineRide.step(m, a, b, 0.0, SLIDE, true, config, Double.MAX_VALUE, null);
            max = Math.max(max, Math.abs(m.v));
        }
        ctx.assertTrue(max <= config.slideMaxSpeed + 1.0E-9, "never faster than slideMaxSpeed (" + max + ")");
        CannonConfig wild = config.copy();
        wild.slideMaxSpeed = 50.0;
        wild.clamp();
        ctx.assertTrue(wild.slideMaxSpeed <= LineRide.HARD_CAP, "the config cannot go past the hard cap");
        done(ctx);
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 20)
    public void brakingIsSmoothAndStopsShort(TestContext ctx) {
        CannonConfig config = CannonConfig.get();
        Vec3d a = new Vec3d(0, 200, 0);
        Vec3d b = new Vec3d(40, 0, 0);
        LineRide.Motion m = new LineRide.Motion(0.05);
        for (int i = 0; i < 25; i++) {
            LineRide.step(m, a, b, 0.0, SLIDE, true, config, Double.MAX_VALUE, null);
        }
        double fast = Math.abs(m.v);
        ctx.assertTrue(fast > config.lineClimbSpeed * 2, "got up to speed (" + fast + ")");
        LineRide.step(m, a, b, 0.0, Rope.IN_DOWN, true, config, Double.MAX_VALUE, null);
        ctx.assertTrue(Math.abs(fast - Math.abs(m.v) - config.slideBrake) < 1.0E-6, "releasing the slide key brakes by slideBrake per tick");
        double v = Math.abs(m.v);
        double start = m.t;
        int ticks = 0;
        while (m.v != 0.0 && ticks++ < 100) {
            LineRide.step(m, a, b, 0.0, Rope.IN_HANG, true, config, Double.MAX_VALUE, null);
        }
        double stopped = Math.abs(m.t - start) * a.distanceTo(b);
        ctx.assertTrue(stopped <= v * v / (2 * config.hardBrake) + v, "sneak stops within a short distance (" + stopped + " blocks)");
        done(ctx);
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 20)
    public void autoBrakeStopsSoftlyAtTheAnchor(TestContext ctx) {
        CannonConfig config = CannonConfig.get();
        double span = TOP.distanceTo(STEEP_END);
        double end = 1.0 - Math.min(0.45, LineRide.END_MARGIN / span);
        LineRide.Motion m = new LineRide.Motion(0.2);
        for (int i = 0; i < 400; i++) {
            LineRide.step(m, TOP, STEEP_END, 0.0, SLIDE, true, config, Double.MAX_VALUE, null);
            double toEnd = (end - m.t) * span;
            ctx.assertTrue(Math.abs(m.v) <= Math.max(LineRide.CREEP, Math.sqrt(2 * config.hardBrake * Math.max(0.0, toEnd))) + 1.0E-6, "always able to stop before the anchor");
        }
        ctx.assertTrue(Math.abs(m.t - end) < 1.0E-9 && m.v == 0.0, "stopped softly at the end of the chain");
        done(ctx);
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 20)
    public void jumpOffKeepsMomentum(TestContext ctx) {
        CannonConfig config = CannonConfig.get();
        LineRide.Motion m = new LineRide.Motion(0.5);
        m.v = 0.5;
        Vec3d jump = LineRide.jumpVelocity(TOP, STEEP_END, 0.0, m, new Vec3d(0, 1, 0), config);
        Vec3d expected = LineGeometry.tangent(TOP, STEEP_END, 0.0, 0.5).multiply(0.5 * config.jumpMomentum)
                .add(0.0, 0.25 + config.lineReleasePush * 0.25, 0.0);
        ctx.assertTrue(jump.distanceTo(expected) < 1.0E-9, "jumpMomentum of the slide speed is kept along the chain (" + jump + ")");
        done(ctx);
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 20)
    public void riderAheadSlowsTheSlide(TestContext ctx) {
        CannonConfig config = CannonConfig.get();
        LineRide.Motion m = new LineRide.Motion(0.2);
        double gap = config.riderSpacing + 0.5;
        for (int i = 0; i < 30; i++) {
            LineRide.step(m, TOP, STEEP_END, 0.0, SLIDE, true, config, gap, null);
            ctx.assertTrue(Math.abs(m.v) <= Math.sqrt(2 * config.hardBrake * 0.5) + 1.0E-9, "slows to stop before the rider ahead");
        }
        done(ctx);
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 20)
    public void slideInputIsValidated(TestContext ctx) {
        ctx.assertEquals(Rope.validInput(Rope.IN_SLIDE), 0, "slide without down is dropped");
        ctx.assertEquals(Rope.validInput(Rope.IN_SLIDE | Rope.IN_DOWN | Rope.IN_HANG | Rope.IN_UP), Rope.IN_SLIDE | Rope.IN_DOWN,
                "a slide cancels hold-still and up");
        ctx.assertEquals(Rope.validInput(0xF0), 0, "unknown bits are dropped");
        done(ctx);
    }

    // ---------------------------------------------------------------- in the world

    /** A steep chain in the test box: from the east face of a post at (0,7,3) down to the west face of a post at (7,1,3). */
    private static ChainLine steepChain(TestContext ctx, ServerPlayerEntity owner) {
        BlockPos top = new BlockPos(0, 7, 3);
        BlockPos bottom = new BlockPos(7, 1, 3);
        ctx.setBlockState(top, Blocks.STONE);
        ctx.setBlockState(bottom, Blocks.STONE);
        ctx.assertTrue(ChainLines.create(owner, ctx.getWorld(), anchor(ctx, top, Direction.EAST), anchor(ctx, bottom, Direction.WEST),
                owner.getMainHandStack()), "the steep chain is made");
        return lineOwnedBy(owner);
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 120)
    public void slideStopsAtABlockInTheWay(TestContext ctx) {
        ctx.setBlockState(new BlockPos(2, 2, 3), Blocks.STONE);
        ServerPlayerEntity player = ChainTestKit.player(ctx, ctx.getAbsolute(new Vec3d(2.5, 3.0, 3.5)), 0.0f);
        ChainLine line = steepChain(ctx, player);
        ctx.setBlockState(new BlockPos(4, 2, 3), Blocks.STONE);   // body height under the chain, further down
        double wall = ctx.getAbsolutePos(new BlockPos(4, 2, 3)).getX();
        ctx.runAtEveryTick(() -> {
            simulateClient(player);
            if (LineRiders.isRiding(player)) {
                ctx.assertTrue(player.getBoundingBox().maxX <= wall + 1.0E-3, "never slides into the block");
            }
        });
        ctx.runAtTick(2, () -> ctx.assertTrue(LineRiders.grab(player), "grabbed the steep chain"));
        ctx.runAtTick(4, () -> {
            ctx.setBlockState(new BlockPos(2, 2, 3), Blocks.AIR);
            ChainNetworking.handleInput(player, SLIDE);
        });
        ctx.runAtTick(60, () -> {
            ctx.assertTrue(LineRiders.isRiding(player), "still on the chain, stopped by the block");
            ctx.assertTrue(LineRiders.vOf(player) == 0.0, "stopped, unhurt");
            ctx.assertTrue(player.getHealth() == player.getMaxHealth(), "no damage");
            ChainLines.remove(ctx.getWorld(), line, null, false);
            done(ctx);
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 120)
    public void chainBreaksMidSlide(TestContext ctx) {
        ctx.setBlockState(new BlockPos(2, 2, 3), Blocks.STONE);
        ServerPlayerEntity player = ChainTestKit.player(ctx, ctx.getAbsolute(new Vec3d(2.5, 3.0, 3.5)), 0.0f);
        ChainLine line = steepChain(ctx, player);
        UUID id = line.id();
        ctx.runAtEveryTick(() -> simulateClient(player));
        ctx.runAtTick(2, () -> ctx.assertTrue(LineRiders.grab(player), "grabbed"));
        ctx.runAtTick(4, () -> {
            ctx.setBlockState(new BlockPos(2, 2, 3), Blocks.AIR);
            ChainNetworking.handleInput(player, SLIDE);
        });
        ctx.runAtTick(8, () -> ctx.getWorld().breakBlock(ctx.getAbsolutePos(new BlockPos(0, 7, 3)), false));
        ctx.runAtTick(40, () -> {
            ctx.assertTrue(ChainLineState.of(ctx.getWorld()).get(id) == null, "the chain snapped after its warning");
            ctx.assertFalse(LineRiders.isRiding(player), "the slider was let go");
            ctx.killAllEntities(net.minecraft.entity.ItemEntity.class);
            done(ctx);
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 80, batchId = "chain_detach_riders")
    public void ridersDetachOnDeathLogoutDimensionAndVehicle(TestContext ctx) {
        ServerPlayerEntity dies = underBridge(ctx, 1.9);
        ServerPlayerEntity leaves = underBridge(ctx, 3.2);
        ServerPlayerEntity travels = underBridge(ctx, 4.5);
        ServerPlayerEntity rides = underBridge(ctx, 5.8);
        ctx.assertTrue(bridge(ctx, dies), "the bridge is made");
        ctx.runAtTick(2, () -> {
            for (ServerPlayerEntity p : new ServerPlayerEntity[]{dies, leaves, travels, rides}) {
                ctx.assertTrue(LineRiders.grab(p), "four riders on one chain");
            }
            dies.kill();
            ServerPlayConnectionEvents.DISCONNECT.invoker().onPlayDisconnect(leaves.networkHandler, leaves.server);
            ServerWorld nether = travels.server.getWorld(World.NETHER);
            travels.teleportTo(new TeleportTarget(nether, new Vec3d(0.5, 100.0, 0.5), Vec3d.ZERO, 0.0f, 0.0f, TeleportTarget.NO_OP));
            BoatEntity boat = EntityType.BOAT.create(ctx.getWorld());
            boat.refreshPositionAndAngles(rides.getX(), rides.getY(), rides.getZ(), 0.0f, 0.0f);
            ctx.getWorld().spawnEntity(boat);
            rides.startRiding(boat, true);
        });
        ctx.runAtTick(4, () -> {
            ctx.assertFalse(LineRiders.isRiding(dies), "death lets go");
            ctx.assertFalse(LineRiders.isRiding(leaves), "logout lets go");
            ctx.assertFalse(LineRiders.isRiding(travels), "a dimension change lets go");
            ctx.assertFalse(LineRiders.isRiding(rides), "a vehicle lets go");
            rides.stopRiding();
            ctx.killAllEntities(BoatEntity.class);
            ctx.killAllEntities(net.minecraft.entity.ItemEntity.class);
            ChainLines.remove(ctx.getWorld(), lineOwnedBy(dies), null, false);
            done(ctx);
        });
    }

    // ---------------------------------------------------------------- sounds

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 20)
    public void soundLoopsStartAndStop(TestContext ctx) {
        ctx.assertTrue(ChainSound.slideVolume(0.0f, 0.5) == 0.0f, "no slide loop while not sliding");
        ctx.assertTrue(ChainSound.slideVolume(1.0f, 0.6) > ChainSound.slideVolume(1.0f, 0.2), "the slide loop grows with speed");
        ctx.assertTrue(ChainSound.slidePitch(0.6) > ChainSound.slidePitch(0.1), "and rises in pitch");
        ctx.assertTrue(ChainSound.tensionVolume(0, 0.0) == 0.0f && ChainSound.tensionVolume(3, 0.0) > ChainSound.tensionVolume(1, 0.0),
                "tension: silent with nobody on the chain, louder with more load");
        ctx.assertTrue(ChainSound.tensionPitch(4) < ChainSound.tensionPitch(1), "tension pitch drops a little under load");
        ctx.assertTrue(!ChainSound.pullLoopActive(false, 0.5f) && !ChainSound.pullLoopActive(true, 0.0f) && ChainSound.pullLoopActive(true, 0.3f),
                "the pull loop plays only while a holding hook reels in");
        ctx.assertTrue(ChainSound.handLanded(3.0f, 3.2f) && !ChainSound.handLanded(3.2f, 3.5f), "a hand lands as the phase passes pi");
        done(ctx);
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 20)
    public void everySoundEventResolvesToFiles(TestContext ctx) {
        JsonObject index = JsonParser.parseReader(new InputStreamReader(resource("/assets/chaincannon/sounds.json"), StandardCharsets.UTF_8))
                .getAsJsonObject();
        JsonObject lang = JsonParser.parseReader(new InputStreamReader(resource("/assets/chaincannon/lang/en_us.json"), StandardCharsets.UTF_8))
                .getAsJsonObject();
        int files = 0;
        for (Identifier id : Registries.SOUND_EVENT.getIds()) {
            if (!id.getNamespace().equals(ChainCannon.MOD_ID)) {
                continue;
            }
            ctx.assertTrue(index.has(id.getPath()), "sounds.json has " + id);
            JsonObject event = index.getAsJsonObject(id.getPath());
            ctx.assertTrue(lang.has(event.get("subtitle").getAsString()), "subtitle of " + id + " is translated");
            for (JsonElement sound : event.getAsJsonArray("sounds")) {
                String name = sound.isJsonObject() ? sound.getAsJsonObject().get("name").getAsString() : sound.getAsString();
                String path = "/assets/chaincannon/sounds/" + Identifier.of(name).getPath() + ".ogg";
                try (InputStream in = ChainSlideTests.class.getResourceAsStream(path)) {
                    ctx.assertTrue(in != null, "file for " + id + ": " + path);
                } catch (java.io.IOException e) {
                    ctx.throwGameTestException(e.getMessage());
                }
                files++;
            }
        }
        for (ChainSound sound : ChainSound.values()) {
            ctx.assertTrue(index.has(sound.event().getId().getPath()), "chain sound " + sound + " is in sounds.json");
        }
        ChainCannon.LOGGER.info("[gametest] every chain sound event resolves ({} files)", files);
        done(ctx);
    }

    private static InputStream resource(String path) {
        InputStream in = ChainSlideTests.class.getResourceAsStream(path);
        if (in == null) {
            throw new IllegalStateException("missing resource " + path);
        }
        return in;
    }
}
