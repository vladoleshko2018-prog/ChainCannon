package com.chaincannon.gametest;

import com.chaincannon.ChainCannon;
import com.chaincannon.chain.ChainManager;
import com.chaincannon.chain.ChainSession;
import com.chaincannon.chain.Rope;
import com.chaincannon.config.CannonConfig;
import com.chaincannon.entity.GrappleHookEntity;
import com.chaincannon.entity.HookState;
import com.chaincannon.item.CannonMode;
import com.chaincannon.line.ChainLine;
import com.chaincannon.line.ChainLineState;
import com.chaincannon.line.ChainLines;
import com.chaincannon.line.LineRide;
import com.chaincannon.line.LineRiders;
import com.chaincannon.net.ChainNetworking;
import com.chaincannon.registry.ModComponents;
import com.chaincannon.registry.ModItems;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.entity.ItemEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.SimpleNamedScreenHandlerFactory;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.UUID;

import static com.chaincannon.gametest.ChainTestKit.CEILING;
import static com.chaincannon.gametest.ChainTestKit.HOOKS;
import static com.chaincannon.gametest.ChainTestKit.POST_A;
import static com.chaincannon.gametest.ChainTestKit.POST_B;
import static com.chaincannon.gametest.ChainTestKit.anchor;
import static com.chaincannon.gametest.ChainTestKit.bridge;
import static com.chaincannon.gametest.ChainTestKit.done;
import static com.chaincannon.gametest.ChainTestKit.fire;
import static com.chaincannon.gametest.ChainTestKit.hooks;
import static com.chaincannon.gametest.ChainTestKit.lineOwnedBy;
import static com.chaincannon.gametest.ChainTestKit.rig;
import static com.chaincannon.gametest.ChainTestKit.session;
import static com.chaincannon.gametest.ChainTestKit.simulateClient;
import static com.chaincannon.gametest.ChainTestKit.underBridge;

/** Grapple pulls, chain lines and riding them, and their failure cases, on a real headless server. */
public class ChainModesTests implements FabricGameTest {

    // ================================================================ grapple: the pull

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 120)
    public void grapplePullReachesHook(TestContext ctx) {
        ServerPlayerEntity player = rig(ctx);
        double[] start = new double[1];
        double[] highest = {-1.0E9};
        double ceiling = ctx.getAbsolutePos(CEILING).getY();
        ctx.runAtEveryTick(() -> {
            simulateClient(player);
            highest[0] = Math.max(highest[0], Rope.grip(player).y);
            ctx.assertTrue(player.getBoundingBox().maxY <= ceiling + 1.0E-3, "the pull never takes the player into the block");
        });
        ctx.runAtTick(2, () -> {
            start[0] = Rope.grip(player).y;
            fire(ctx, player);
        });
        ctx.runAtTick(30, () -> {
            ctx.assertTrue(session(player) == null, "the pull ended at the hook");
            ctx.assertTrue(highest[0] > start[0] + 1.0, "the player was reeled up (" + start[0] + " -> " + highest[0] + ")");
            ctx.assertEquals(hooks(player), HOOKS, "the hook came back when the pull arrived");
        });
        ctx.runAtTick(60, () -> {
            ctx.assertTrue(player.getHealth() == player.getMaxHealth(), "no fall damage after the pull");
            done(ctx);
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 100)
    public void grappleJumpReleasesMidPull(TestContext ctx) {
        ServerPlayerEntity player = rig(ctx);
        ctx.runAtEveryTick(() -> simulateClient(player));
        ctx.runAtTick(2, () -> fire(ctx, player));
        boolean[] released = new boolean[1];
        ctx.runAtEveryTick(() -> {
            ChainSession session = session(player);
            if (!released[0] && session != null && session.hook().getState() == HookState.ATTACHED) {
                released[0] = true;
                ctx.assertTrue(ChainNetworking.handleRelease(player, com.chaincannon.net.ReleasePayload.JUMP), "jump lets go of the pull");
                ctx.assertTrue(session(player) == null, "the pull ended");
                ctx.assertTrue(player.getVelocity().y > 0.0, "with a boost along the pull");
                ctx.assertEquals(hooks(player), HOOKS, "and the hook came back");
                ctx.assertTrue(ChainManager.inFallGrace(player), "a short fall-damage grace follows");
            }
        });
        ctx.runAtTick(40, () -> {
            ctx.assertTrue(released[0], "the hook attached and was released");
            done(ctx);
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 100)
    public void blockBrokenDuringPull(TestContext ctx) {
        ServerPlayerEntity player = rig(ctx);
        ctx.runAtEveryTick(() -> simulateClient(player));
        ctx.runAtTick(2, () -> fire(ctx, player));
        int[] brokeAt = {-1};
        ctx.runAtEveryTick(() -> {
            ChainSession session = session(player);
            if (brokeAt[0] < 0 && session != null && session.hook().getState() == HookState.ATTACHED) {
                brokeAt[0] = (int) ctx.getTick();
                ctx.getWorld().breakBlock(ctx.getAbsolutePos(CEILING), false);
            }
        });
        ctx.runAtTick(30, () -> {
            ctx.assertTrue(brokeAt[0] > 0, "the hook bit before the block was broken");
            ctx.assertTrue(session(player) == null, "the chain snapped mid-pull");
            ctx.assertEquals(hooks(player), HOOKS - 1, "a snapped chain loses its hook");
            done(ctx);
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 140)
    public void pullBlockedByObstacle(TestContext ctx) {
        ServerPlayerEntity player = rig(ctx);
        BlockPos glass = new BlockPos(3, 5, 3);
        double glassBottom = ctx.getAbsolutePos(glass).getY();
        boolean[] placed = new boolean[1];
        ctx.runAtEveryTick(() -> {
            simulateClient(player);
            ChainSession session = session(player);
            if (!placed[0] && session != null && session.hook().getState() == HookState.ATTACHED) {
                placed[0] = true;
                ctx.setBlockState(glass, Blocks.GLASS);      // between the player and the hook, right after it bites
            }
            if (placed[0]) {
                ctx.assertTrue(player.getBoundingBox().maxY <= glassBottom + 1.0E-3, "the pull never drags the player through the glass");
            }
        });
        ctx.runAtTick(2, () -> fire(ctx, player));
        ctx.runAtTick(90, () -> {
            ctx.assertTrue(placed[0], "the obstacle went in");
            ctx.assertTrue(session(player) == null, "a pull that cannot progress ends");
            ctx.assertEquals(hooks(player), HOOKS, "a stalled pull gives the hook back");
            done(ctx);
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 60)
    public void fireSpamAndCreativeFlightAreRefused(TestContext ctx) {
        ServerPlayerEntity player = rig(ctx);
        ctx.runAtTick(2, () -> {
            fire(ctx, player);
            ChainTestKit.clearCooldown(player);
            ctx.assertEquals(ChainManager.fire(player, Hand.MAIN_HAND), ChainManager.FireResult.BLOCKED, "a second shot in the same tick is dropped");
        });
        ctx.runAtTick(20, () -> {
            ChainManager.endAll(player, com.chaincannon.chain.ChainEnd.RELEASED);
            ChainTestKit.clearCooldown(player);
            player.getAbilities().allowFlying = true;
            player.getAbilities().flying = true;
            ctx.assertEquals(ChainManager.fire(player, Hand.MAIN_HAND), ChainManager.FireResult.BLOCKED, "no grappling while flying in creative");
            player.getAbilities().flying = false;
            done(ctx);
        });
    }

    private static String debug(ServerPlayerEntity player) {
        ChainSession session = session(player);
        return "yaw " + player.getYaw() + " pitch " + player.getPitch() + " eye " + player.getEyePos() + ", hook "
                + (session == null ? "none" : session.hook().getState() + " at " + session.hook().getPos());
    }

    // ================================================================ chain lines: placing

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 100)
    public void twoPointChainCreation(TestContext ctx) {
        ctx.setBlockState(POST_A, Blocks.STONE);
        ctx.setBlockState(POST_B, Blocks.STONE);
        ctx.setBlockState(new BlockPos(3, 1, 3), Blocks.STONE);
        ServerPlayerEntity player = ChainTestKit.player(ctx, ctx.getAbsolute(new Vec3d(3.5, 2.0, 3.5)), 0.0f);
        ChainTestKit.setMode(player, CannonMode.CHAIN_LINE);
        Vec3d faceA = anchor(ctx, POST_A, Direction.EAST).point();
        Vec3d faceB = anchor(ctx, POST_B, Direction.WEST).point();
        ctx.runAtTick(2, () -> {
            ChainTestKit.aim(player, faceA);
            fire(ctx, player);
        });
        ctx.runAtTick(12, () -> {
            ctx.assertTrue(ChainLines.pendingAnchor(player) != null, "the first shot set anchor A (" + debug(player) + ")");
            ctx.assertTrue(lineOwnedBy(player) == null, "one shot alone makes no chain (single_shot_line off)");
            ctx.assertEquals(hooks(player), HOOKS, "setting A costs nothing yet");
            ChainTestKit.clearCooldown(player);
            ChainTestKit.aim(player, faceB);
            fire(ctx, player);
        });
        ctx.runAtTick(26, () -> {
            ChainLine line = lineOwnedBy(player);
            ctx.assertTrue(line != null, "the second shot made the chain");
            ctx.assertTrue(line.a().distanceTo(faceA) < 0.7 && line.b().distanceTo(faceB) < 0.7, "anchored on the two posts");
            ctx.assertEquals(hooks(player), HOOKS - CannonConfig.get().ammoPerLine, "the chain cost its hooks");
            ctx.assertTrue(ChainLines.pendingAnchor(player) == null, "no anchor is left pending");
            ChainLines.remove(ctx.getWorld(), line, null, false);
            done(ctx);
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 80, batchId = "chain_single_shot")
    public void singleShotLine(TestContext ctx) {
        ctx.setBlockState(POST_B, Blocks.STONE);
        ctx.setBlockState(new BlockPos(3, 1, 3), Blocks.STONE);
        ServerPlayerEntity player = ChainTestKit.player(ctx, ctx.getAbsolute(new Vec3d(3.5, 2.0, 3.5)), 0.0f);
        ChainTestKit.setMode(player, CannonMode.CHAIN_LINE);
        boolean before = CannonConfig.get().singleShotLine;
        CannonConfig.get().singleShotLine = true;
        ctx.runAtTick(2, () -> {
            ChainTestKit.aim(player, anchor(ctx, POST_B, Direction.WEST).point());
            fire(ctx, player);
        });
        ctx.runAtTick(14, () -> {
            CannonConfig.get().singleShotLine = before;
            ChainLine line = lineOwnedBy(player);
            ctx.assertTrue(line != null, "one shot made the chain (" + debug(player) + ")");
            ctx.assertTrue(line.aPos().equals(ctx.getAbsolutePos(new BlockPos(3, 1, 3))), "anchor A is the block under the shooter");
            ctx.assertTrue(line.bPos().equals(ctx.getAbsolutePos(POST_B)), "anchor B is the block hit");
            ChainLines.remove(ctx.getWorld(), line, null, false);
            done(ctx);
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 60)
    public void modeSwitchCancelsPendingAnchor(TestContext ctx) {
        ServerPlayerEntity player = rig(ctx);
        ChainTestKit.setMode(player, CannonMode.CHAIN_LINE);
        ctx.runAtTick(2, () -> fire(ctx, player));
        ctx.runAtTick(12, () -> {
            ctx.assertTrue(ChainLines.pendingAnchor(player) != null, "anchor A is pending");
            ChainManager.switchMode(player, Hand.MAIN_HAND);
            ctx.assertTrue(ChainLines.pendingAnchor(player) == null, "switching mode cancels it");
            ctx.assertEquals(ModComponents.mode(player.getMainHandStack()), CannonMode.GRAPPLE, "back in grapple mode");
            done(ctx);
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 60)
    public void modeSwitchMidFlight(TestContext ctx) {
        ServerPlayerEntity player = rig(ctx);
        ctx.setBlockState(CEILING, Blocks.AIR);              // nothing to hit: the hook is still flying when the mode changes
        GrappleHookEntity[] hook = new GrappleHookEntity[1];
        ctx.runAtTick(2, () -> {
            fire(ctx, player);
            hook[0] = session(player).hook();
        });
        ctx.runAtTick(3, () -> {
            ctx.assertTrue(hook[0].getState() == HookState.FLYING, "the hook is in flight");
            ChainManager.switchMode(player, Hand.MAIN_HAND);
            ctx.assertTrue(session(player) == null, "switching mode ends the shot");
            ctx.assertTrue(hook[0].getState() == HookState.RETRACTING, "the hook reels back");
            ctx.assertEquals(hooks(player), HOOKS, "and is given back");
            done(ctx);
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 60)
    public void placementRules(TestContext ctx) {
        ServerPlayerEntity player = underBridge(ctx, 3.5);
        ServerWorld world = ctx.getWorld();
        ctx.setBlockState(POST_A, Blocks.STONE);
        ctx.setBlockState(POST_B, Blocks.STONE);
        ctx.setBlockState(new BlockPos(4, 5, 3), Blocks.STONE);   // in the way
        ctx.assertFalse(bridge(ctx, player), "no chain through a block");
        ctx.setBlockState(new BlockPos(4, 5, 3), Blocks.AIR);
        ctx.setBlockState(new BlockPos(2, 5, 3), Blocks.STONE);
        ctx.assertFalse(ChainLines.create(player, world, anchor(ctx, POST_A, Direction.EAST), anchor(ctx, new BlockPos(2, 5, 3), Direction.WEST),
                player.getMainHandStack()), "no chain shorter than minAnchorDistance");
        BlockPos far = new BlockPos(3, 30, 3);
        BlockPos farther = new BlockPos(3, 30, 3 + 40);
        ctx.setBlockState(far, Blocks.STONE);
        ctx.setBlockState(farther, Blocks.STONE);
        ctx.assertFalse(ChainLines.create(player, world, anchor(ctx, far, Direction.SOUTH), anchor(ctx, farther, Direction.NORTH), player.getMainHandStack()),
                "no chain longer than the cannon's range");
        ctx.assertEquals(hooks(player), HOOKS, "refused chains cost nothing");
        ctx.setBlockState(far, Blocks.AIR);
        ctx.setBlockState(farther, Blocks.AIR);
        done(ctx);
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 60)
    public void extenderAddsRange(TestContext ctx) {
        ServerPlayerEntity player = rig(ctx);
        ItemStack cannon = player.getMainHandStack();
        CannonConfig config = CannonConfig.get();
        ctx.assertTrue(ModComponents.range(cannon) == config.maxLength, "a new cannon has the base range");
        player.setStackInHand(Hand.OFF_HAND, new ItemStack(ModItems.CHAIN_EXTENDER, 5));
        for (int i = 0; i < 5; i++) {
            com.chaincannon.item.ChainCannonItem.installExtender(player, cannon);
        }
        ctx.assertEquals(ModComponents.level(cannon), config.maxExtenderLevel, "extenders stop at the maximum level");
        ctx.assertEquals(player.getOffHandStack().getCount(), 5 - config.maxExtenderLevel, "only the fitted extenders were used");
        ctx.assertTrue(ModComponents.range(cannon) == Math.min(config.rangeHardCap, config.maxLength + config.maxExtenderLevel * config.extenderBlocks),
                "range = base + level x extender, capped (" + ModComponents.range(cannon) + ")");
        // A cannon from 1.0 has no components at all and reads as level 0, grapple mode.
        ItemStack old = new ItemStack(ModItems.CHAIN_CANNON);
        ctx.assertEquals(ModComponents.level(old), 0, "old cannons are level 0");
        ctx.assertEquals(ModComponents.mode(old), CannonMode.GRAPPLE, "old cannons are in grapple mode");
        done(ctx);
    }

    /** Save compatibility with 1.0.0: an item stack and a config file exactly as 1.0.0 wrote them load cleanly with the new defaults. */
    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 20)
    public void savesFromVersionOneStillLoad(TestContext ctx) {
        NbtCompound saved = new NbtCompound();
        saved.putString("id", "chaincannon:chain_cannon");
        saved.putInt("count", 1);
        NbtCompound components = new NbtCompound();
        components.putInt("minecraft:damage", 7);
        saved.put("components", components);
        ItemStack stack = ItemStack.fromNbt(ctx.getWorld().getRegistryManager(), saved).orElse(ItemStack.EMPTY);
        ctx.assertTrue(stack.isOf(ModItems.CHAIN_CANNON), "a 1.0 cannon loads");
        ctx.assertEquals(stack.getDamage(), 7, "with its wear");
        ctx.assertEquals(ModComponents.level(stack), 0, "as level 0");
        ctx.assertEquals(ModComponents.mode(stack), CannonMode.GRAPPLE, "in grapple mode");
        ctx.assertTrue(ModComponents.range(stack) == CannonConfig.get().maxLength, "with the base range");
        NbtCompound hooks = new NbtCompound();
        hooks.putString("id", "chaincannon:grappling_hook");
        hooks.putInt("count", 9);
        ctx.assertEquals(ItemStack.fromNbt(ctx.getWorld().getRegistryManager(), hooks).orElse(ItemStack.EMPTY).getCount(), 9, "1.0 hooks load");
        String oldConfig = "{\"maxLength\": 40.0, \"hookSpeed\": 2.0, \"hookGravity\": 0.03, \"maxChainsPerPlayer\": 1, \"cooldownTicks\": 20, "
                + "\"hookEntities\": false, \"pullStrength\": 0.35, \"climbSpeed\": 0.2, \"releaseLaunch\": 0.6, \"hungerPerBlock\": 0.0, "
                + "\"pendulumSwing\": true, \"lineOfSightBreakTicks\": 40, \"disableRadius\": 6, \"maxPacketsPerSecond\": 20, \"showHud\": true}";
        CannonConfig config = CannonConfig.fromJson(oldConfig);
        ctx.assertTrue(config.maxLength == 40.0, "old values are kept");
        ctx.assertTrue(config.extenderBlocks == 16.0 && config.rangeHardCap == 80.0 && config.pullSpeed == 0.9, "new keys get their defaults");
        ctx.assertEquals(config.lineRemoval, "owner", "removal defaults to owner only");
        done(ctx);
    }

    // ================================================================ chain lines: riding

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 120)
    public void rideAlongTheChain(TestContext ctx) {
        ServerPlayerEntity player = underBridge(ctx, 2.5);
        ctx.assertTrue(bridge(ctx, player), "the bridge is made");
        ctx.runAtEveryTick(() -> simulateClient(player));
        double[] t = new double[2];
        ctx.runAtTick(2, () -> {
            ctx.assertTrue(LineRiders.grab(player), "the player grabs the chain");
            ctx.assertTrue(LineRiders.towardB(player), "forward points to the far anchor (B)");
        });
        ctx.runAtTick(6, () -> {
            ctx.setBlockState(new BlockPos(2, 2, 3), Blocks.AIR);  // only the chain holds the player now
            t[0] = LineRiders.tOf(player);
            ctx.assertTrue(ChainNetworking.handleInput(player, Rope.IN_UP), "forward is accepted");
        });
        ctx.runAtTick(26, () -> {
            t[1] = LineRiders.tOf(player);
            ctx.assertTrue(t[1] > t[0] + 0.2, "forward moved along the chain to B (" + t[0] + " -> " + t[1] + ")");
            ChainLine line = lineOwnedBy(player);
            ctx.assertTrue(LineRide.grip(player).distanceTo(line.point(t[1])) < 0.6, "the hands are on the chain");
            ChainNetworking.handleInput(player, Rope.IN_HANG);
        });
        ctx.runAtTick(36, () -> {
            ctx.assertTrue(Math.abs(LineRiders.tOf(player) - t[1]) < 0.06, "sneak holds still");
            ChainNetworking.handleInput(player, Rope.IN_DOWN);
        });
        ctx.runAtTick(50, () -> {
            ctx.assertTrue(LineRiders.tOf(player) < t[1] - 0.1, "back moves to the near anchor");
            ctx.assertTrue(player.fallDistance == 0.0f, "no fall distance while hanging");
            ctx.assertTrue(ChainNetworking.handleRelease(player, com.chaincannon.net.ReleasePayload.JUMP), "jump lets go");
            ctx.assertFalse(LineRiders.isRiding(player), "released");
            ctx.assertTrue(player.getVelocity().y > 0.0, "with a small push");
            ChainLines.remove(ctx.getWorld(), lineOwnedBy(player), null, false);
            done(ctx);
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 120)
    public void twoPlayersShareAChain(TestContext ctx) {
        ServerPlayerEntity first = underBridge(ctx, 2.5);
        ServerPlayerEntity second = underBridge(ctx, 5.0);
        ServerPlayerEntity third = underBridge(ctx, 2.7);
        ctx.assertTrue(bridge(ctx, first), "the bridge is made");
        ctx.runAtEveryTick(() -> {
            simulateClient(first);
            simulateClient(second);
        });
        ctx.runAtTick(2, () -> {
            ctx.assertTrue(LineRiders.grab(first), "the first player grabs");
            ctx.assertTrue(LineRiders.grab(second), "the second player grabs the same chain");
            ctx.assertFalse(LineRiders.grab(third), "a third right next to the first is refused (spacing)");
            ctx.assertFalse(LineRiders.towardB(second), "for the second, forward is towards A");
            ChainNetworking.handleInput(second, Rope.IN_UP);   // climb towards the first player
        });
        ctx.runAtTick(40, () -> {
            ChainLine line = lineOwnedBy(first);
            double gap = Math.abs(LineRiders.tOf(first) - LineRiders.tOf(second)) * line.span();
            ctx.assertTrue(gap >= CannonConfig.get().riderSpacing - 0.05, "riders keep their spacing (" + gap + ")");
            ChainLines.remove(ctx.getWorld(), line, null, false);
            ctx.assertFalse(LineRiders.isRiding(first) || LineRiders.isRiding(second), "removing the chain drops both");
            done(ctx);
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 120)
    public void ridingStopsAtWalls(TestContext ctx) {
        ServerPlayerEntity player = underBridge(ctx, 2.5);
        ctx.assertTrue(bridge(ctx, player), "the bridge is made");
        ctx.setBlockState(new BlockPos(4, 3, 3), Blocks.STONE);   // body height under the chain
        double wall = ctx.getAbsolutePos(new BlockPos(4, 3, 3)).getX();
        ctx.runAtEveryTick(() -> {
            simulateClient(player);
            if (LineRiders.isRiding(player)) {
                ctx.assertTrue(player.getBoundingBox().maxX <= wall + 1.0E-3, "never into the wall (" + player.getBoundingBox().maxX + ")");
            }
        });
        ctx.runAtTick(2, () -> {
            ctx.assertTrue(LineRiders.grab(player), "grabbed");
            ChainNetworking.handleInput(player, Rope.IN_UP);
        });
        ctx.runAtTick(40, () -> {
            ctx.assertTrue(LineRiders.isRiding(player), "still hanging, stopped at the wall");
            ChainLines.remove(ctx.getWorld(), lineOwnedBy(player), null, false);
            done(ctx);
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 80)
    public void noFlyingAlongChains(TestContext ctx) {
        ServerPlayerEntity player = underBridge(ctx, 2.5);
        ctx.assertTrue(bridge(ctx, player), "the bridge is made");
        ctx.runAtTick(2, () -> ctx.assertTrue(LineRiders.grab(player), "grabbed"));
        ctx.runAtTick(6, () -> player.setPosition(player.getX() + 3.0, player.getY(), player.getZ()));   // a client claiming a 3-block dash
        ctx.runAtTick(8, () -> {
            ChainLine line = lineOwnedBy(player);
            Vec3d feet = LineRide.feetAt(line.a(), line.b(), line.sag(), LineRiders.tOf(player));
            ctx.assertTrue(player.getPos().distanceTo(feet) <= LineRiders.tolerance(CannonConfig.get()),
                    "the server put the player back where the chain allows (" + player.getPos().distanceTo(feet) + ")");
            ChainLines.remove(ctx.getWorld(), line, null, false);
            done(ctx);
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 80)
    public void ridersLetGoOnElytraScreenAndTeleport(TestContext ctx) {
        ServerPlayerEntity glider = underBridge(ctx, 1.9);
        ServerPlayerEntity reader = underBridge(ctx, 3.6);
        ServerPlayerEntity jumper = underBridge(ctx, 5.4);
        ctx.assertTrue(bridge(ctx, glider), "the bridge is made");
        ctx.runAtTick(2, () -> {
            ctx.assertTrue(LineRiders.grab(glider) && LineRiders.grab(reader) && LineRiders.grab(jumper), "three riders, spaced");
            glider.startFallFlying();
            reader.openHandledScreen(new SimpleNamedScreenHandlerFactory((id, inv, p) -> GenericContainerScreenHandler.createGeneric9x1(id, inv), Text.literal("chest")));
            jumper.requestTeleport(jumper.getX(), jumper.getY() + 30.0, jumper.getZ());
        });
        ctx.runAtTick(4, () -> {
            ctx.assertFalse(LineRiders.isRiding(glider), "elytra lets go");
            ctx.assertFalse(LineRiders.isRiding(reader), "a screen lets go");
            ctx.assertFalse(LineRiders.isRiding(jumper), "a teleport lets go");
            reader.closeHandledScreen();
            glider.stopFallFlying();
            ChainLines.remove(ctx.getWorld(), lineOwnedBy(glider), null, false);
            done(ctx);
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 80)
    public void grapplingAndRidingExcludeEachOther(TestContext ctx) {
        ServerPlayerEntity player = underBridge(ctx, 2.5);
        ctx.assertTrue(bridge(ctx, player), "the bridge is made");
        ctx.runAtTick(2, () -> {
            ctx.assertTrue(LineRiders.grab(player), "grabbed");
            ChainTestKit.clearCooldown(player);
            ctx.assertEquals(ChainManager.fire(player, Hand.MAIN_HAND), ChainManager.FireResult.BLOCKED, "grapple shots are ignored while hanging");
            LineRiders.letGo(player, false);
        });
        ctx.runAtTick(8, () -> {
            ChainTestKit.aim(player, player.getEyePos().add(0.0, 10.0, 0.01));
            fire(ctx, player);
            ctx.assertFalse(LineRiders.grab(player), "no grabbing a chain while a grapple shot is out");
            ChainManager.endAll(player, com.chaincannon.chain.ChainEnd.RELEASED);
            ChainLines.remove(ctx.getWorld(), lineOwnedBy(player), null, false);
            done(ctx);
        });
    }

    // ================================================================ chain lines: failure cases

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 80)
    public void anchorBrokenWhileRiding(TestContext ctx) {
        ServerPlayerEntity player = underBridge(ctx, 2.5);
        ctx.assertTrue(bridge(ctx, player), "the bridge is made");
        UUID[] id = new UUID[1];
        ctx.runAtEveryTick(() -> simulateClient(player));
        ctx.runAtTick(2, () -> {
            id[0] = lineOwnedBy(player).id();
            ctx.assertTrue(LineRiders.grab(player), "grabbed");
        });
        ctx.runAtTick(6, () -> ctx.getWorld().breakBlock(ctx.getAbsolutePos(POST_A), false));
        ctx.runAtTick(17, () -> ctx.assertTrue(ChainLines.isBreaking(id[0]) || ChainLineState.of(ctx.getWorld()).get(id[0]) == null,
                "the chain warns (creak and dust) before it snaps"));
        ctx.runAtTick(40, () -> {
            ctx.assertTrue(ChainLineState.of(ctx.getWorld()).get(id[0]) == null, "the chain removed itself");
            ctx.assertFalse(LineRiders.isRiding(player), "the rider was let go");
            long dropped = ctx.getWorld().getEntitiesByClass(ItemEntity.class, new net.minecraft.util.math.Box(ctx.getAbsolutePos(POST_A)).expand(3.0).stretch(0.0, -8.0, 0.0),   // it may have fallen
                    item -> item.getStack().isOf(ModItems.GRAPPLING_HOOK)).size();
            ctx.assertTrue(dropped > 0, "its hook dropped at the broken anchor");
            ctx.killAllEntities(ItemEntity.class);
            done(ctx);
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 40)
    public void unloadedAnchorKeepsTheChain(TestContext ctx) {
        ServerWorld world = ctx.getWorld();
        ctx.setBlockState(POST_A, Blocks.STONE);
        BlockPos near = ctx.getAbsolutePos(POST_A);
        BlockPos far = near.add(200000, 0, 0);
        ctx.assertFalse(world.isChunkLoaded(far), "the far anchor's chunk is not loaded");
        ChainLine line = new ChainLine(UUID.randomUUID(), Vec3d.ofCenter(near), Vec3d.ofCenter(far), near, far, Blocks.STONE, Blocks.STONE, 1.0,
                UUID.randomUUID(), 1);
        ChainLineState state = ChainLineState.of(world);
        state.add(line);
        ChainLines.watchAnchors(world, state);
        ctx.assertTrue(state.get(line.id()) != null, "an anchor in an unloaded chunk does not remove the chain");
        state.remove(line.id());
        done(ctx);
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 120, batchId = "chain_restart")
    public void restartKeepsChainsAndDropsRiders(TestContext ctx) {
        ServerPlayerEntity builder = underBridge(ctx, 2.5);
        ctx.assertTrue(bridge(ctx, builder), "the bridge is made");
        ServerWorld world = ctx.getWorld();
        UUID id = lineOwnedBy(builder).id();
        ctx.runAtTick(2, () -> ctx.assertTrue(LineRiders.grab(builder), "grabbed before the restart"));
        ServerPlayerEntity[] climber = new ServerPlayerEntity[1];
        double[] t = new double[1];
        ctx.runAtTick(4, () -> {
            // The server stops: riders let go; the chains are written to disk and read back by the next session.
            LineRiders.releaseAll();
            ctx.assertFalse(LineRiders.isRiding(builder), "nobody is left hanging through a restart");
            NbtCompound saved = ChainLineState.of(world).writeNbt(new NbtCompound(), world.getRegistryManager());
            ChainLineState reloaded = ChainLineState.fromNbt(saved, world.getRegistryManager());
            world.getPersistentStateManager().set(ChainLineState.NAME, reloaded);
            ChainLine line = reloaded.get(id);
            ctx.assertTrue(line != null, "the chain is back after the restart");
            ctx.assertTrue(line.aPos().equals(ctx.getAbsolutePos(POST_A)) && line.bPos().equals(ctx.getAbsolutePos(POST_B)), "with the same anchors");
            ChainTestKit.leave(builder);
            climber[0] = underBridge(ctx, 2.5);              // a player of the "next session"
        });
        ctx.runAtTick(6, () -> {
            ctx.assertTrue(LineRiders.grab(climber[0]), "the reloaded chain can be grabbed");
            t[0] = LineRiders.tOf(climber[0]);
            ChainNetworking.handleInput(climber[0], Rope.IN_UP);
        });
        ctx.runAtEveryTick(() -> {
            if (climber[0] != null) {
                simulateClient(climber[0]);
            }
        });
        ctx.runAtTick(26, () -> {
            ctx.assertTrue(LineRiders.tOf(climber[0]) > t[0] + 0.2, "and climbed along");
            ChainLines.remove(world, ChainLineState.of(world).get(id), null, false);
            done(ctx);
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 60)
    public void cuttingIsOwnerOnlyByDefault(TestContext ctx) {
        ServerPlayerEntity owner = underBridge(ctx, 2.5);
        ServerPlayerEntity other = underBridge(ctx, 5.0);
        ctx.assertTrue(bridge(ctx, owner), "the bridge is made");
        UUID id = lineOwnedBy(owner).id();
        other.setStackInHand(Hand.MAIN_HAND, new ItemStack(Items.SHEARS));
        owner.setStackInHand(Hand.MAIN_HAND, new ItemStack(Items.SHEARS));
        ctx.assertFalse(ChainNetworking.handleCut(other, id), "another player cannot cut it (lineRemoval = owner)");
        ctx.assertTrue(ChainLineState.of(ctx.getWorld()).get(id) != null, "the chain is still there");
        ctx.assertTrue(ChainNetworking.handleCut(owner, id), "the owner can");
        ctx.assertTrue(ChainLineState.of(ctx.getWorld()).get(id) == null, "and it is gone");
        ctx.assertEquals(hooks(owner), HOOKS, "its hook came back to the owner");
        done(ctx);
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 60, batchId = "chain_anyone")
    public void cuttingByAnyoneWhenAllowed(TestContext ctx) {
        ServerPlayerEntity owner = underBridge(ctx, 2.5);
        ServerPlayerEntity other = underBridge(ctx, 5.0);
        ctx.assertTrue(bridge(ctx, owner), "the bridge is made");
        UUID id = lineOwnedBy(owner).id();
        other.setStackInHand(Hand.MAIN_HAND, new ItemStack(Items.IRON_AXE));
        String before = CannonConfig.get().lineRemoval;
        CannonConfig.get().lineRemoval = "anyone";
        boolean cut = ChainNetworking.handleCut(other, id);
        CannonConfig.get().lineRemoval = before;
        ctx.assertTrue(cut, "with lineRemoval = anyone, another player can cut it with any tool");
        ctx.assertTrue(hooks(other) == HOOKS + CannonConfig.get().ammoPerLine, "and gets its hook");
        done(ctx);
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 60)
    public void cutPacketSpamIsRateLimited(TestContext ctx) {
        ServerPlayerEntity owner = underBridge(ctx, 2.5);
        ctx.assertTrue(bridge(ctx, owner), "the bridge is made");
        UUID id = lineOwnedBy(owner).id();
        ServerPlayerEntity spammer = underBridge(ctx, 5.0);
        int before = ChainNetworking.rejectedCount(spammer);
        for (int i = 0; i < 100; i++) {
            ChainNetworking.handleCut(spammer, UUID.randomUUID());
            ChainNetworking.handleGrab(spammer, i % 2 == 0);
        }
        ctx.assertTrue(ChainNetworking.rejectedCount(spammer) - before >= 200 - CannonConfig.get().maxPacketsPerSecond,
                "all but the allowed packets per second are dropped");
        ctx.assertTrue(ChainLineState.of(ctx.getWorld()).get(id) != null, "the chain is untouched");
        ChainLines.remove(ctx.getWorld(), ChainLineState.of(ctx.getWorld()).get(id), null, false);
        done(ctx);
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 60, batchId = "chain_protect")
    public void protectionTagIsRespected(TestContext ctx) {
        // The test data pack puts lodestone into #chaincannon:disables_cannon, which #chaincannon:no_use includes.
        ServerPlayerEntity player = underBridge(ctx, 2.5);
        ctx.assertTrue(bridge(ctx, player), "the bridge is made away from protection");
        ctx.setBlockState(new BlockPos(4, 1, 1), Blocks.LODESTONE);
        ctx.assertFalse(LineRiders.grab(player), "no grabbing in a protected area");
        ChainLine line = lineOwnedBy(player);
        ChainLines.remove(ctx.getWorld(), line, null, false);
        ctx.assertFalse(bridge(ctx, player), "no placing in a protected area");
        ctx.setBlockState(new BlockPos(4, 1, 1), Blocks.AIR);
        done(ctx);
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 80, batchId = "chain_perf")
    public void fiftyChainsStayCheap(TestContext ctx) {
        ServerWorld world = ctx.getWorld();
        ServerPlayerEntity player = underBridge(ctx, 3.5);
        ChainLineState state = ChainLineState.of(world);
        java.util.List<UUID> ids = new java.util.ArrayList<>();
        UUID owner = UUID.randomUUID();
        for (int y = 1; y <= 7 && ids.size() < 50; y++) {
            for (int z = 0; z <= 7 && ids.size() < 50; z++) {
                BlockPos a = new BlockPos(0, y, z);
                BlockPos b = new BlockPos(7, y, z);
                ctx.setBlockState(a, Blocks.STONE);
                ctx.setBlockState(b, Blocks.STONE);
                ChainLine line = new ChainLine(UUID.randomUUID(), anchor(ctx, a, Direction.EAST).point(), anchor(ctx, b, Direction.WEST).point(),
                        ctx.getAbsolutePos(a), ctx.getAbsolutePos(b), Blocks.STONE, Blocks.STONE, 0.2, owner, 0);
                state.add(line);
                ids.add(line.id());
            }
        }
        ctx.runAtTick(2, () -> {
            long t0 = System.nanoTime();
            for (int i = 0; i < 20; i++) {
                ChainLines.watchAnchors(world, state);
                ChainLines.sync(player, state);
                LineRiders.tickWorld(world, state);
            }
            double ms = (System.nanoTime() - t0) / 1.0e6 / 20.0;
            ChainCannon.LOGGER.info("[gametest] 50 chains: {} ms per tick for the anchor watch, sync and riders", String.format("%.3f", ms));
            ctx.assertTrue(ms < 2.0, "50 chains cost under 2 ms a tick (" + ms + " ms)");
            ids.forEach(state::remove);
            done(ctx);
        });
    }
}
