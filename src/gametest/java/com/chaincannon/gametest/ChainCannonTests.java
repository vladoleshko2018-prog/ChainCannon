package com.chaincannon.gametest;

import com.chaincannon.chain.ChainManager;
import com.chaincannon.chain.ChainSession;
import com.chaincannon.chain.Rope;
import com.chaincannon.config.CannonConfig;
import com.chaincannon.entity.GrappleHookEntity;
import com.chaincannon.entity.HookState;
import com.chaincannon.net.ChainNetworking;
import com.chaincannon.net.ReleasePayload;
import com.chaincannon.registry.ModEntities;
import com.chaincannon.registry.ModGameRules;
import com.chaincannon.registry.ModItems;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.block.Blocks;
import net.minecraft.block.PistonBlock;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.vehicle.BoatEntity;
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
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.TeleportTarget;
import net.minecraft.world.World;

import static com.chaincannon.gametest.ChainTestKit.CEILING;
import static com.chaincannon.gametest.ChainTestKit.HOOKS;
import static com.chaincannon.gametest.ChainTestKit.PLATFORM;
import static com.chaincannon.gametest.ChainTestKit.attached;
import static com.chaincannon.gametest.ChainTestKit.fire;
import static com.chaincannon.gametest.ChainTestKit.hooks;
import static com.chaincannon.gametest.ChainTestKit.rig;
import static com.chaincannon.gametest.ChainTestKit.session;
import static com.chaincannon.gametest.ChainTestKit.simulateClient;

/**
 * In-world tests of the chain cannon on a real (dedicated, headless) server. Each test builds the standard rig (see {@link ChainTestKit}): a stone
 * block overhead, a platform, a survival player looking up with a cannon and four hooks. The hook flies up and bites by tick 10.
 */
public class ChainCannonTests implements FabricGameTest {
    private static final int FIRE = 2;
    private static final int HELD = 10;

    // ---------------------------------------------------------------- attaching

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 100)
    public void attachToBlock(TestContext ctx) {
        ServerPlayerEntity player = rig(ctx);
        ctx.runAtTick(FIRE, () -> ChainTestKit.fireHeld(ctx, player));
        ctx.runAtTick(HELD, () -> {
            ChainSession session = attached(ctx, player);
            ctx.assertTrue(session.attachedPos().equals(ctx.getAbsolutePos(CEILING)), "the hook holds the block overhead");
            double distance = Rope.grip(player).distanceTo(session.hook().getPos());
            ctx.assertTrue(Math.abs(session.length() - distance) < 0.3, "the chain is as long as the span (" + session.length() + " vs " + distance + ")");
            ctx.assertEquals(hooks(player), HOOKS - 1, "one hook was loaded");
            ctx.assertEquals(player.getMainHandStack().getDamage(), 1, "the cannon took one point of wear");
            ctx.assertTrue(player.getItemCooldownManager().isCoolingDown(ModItems.CHAIN_CANNON), "the cannon is reloading");
            ChainTestKit.done(ctx);
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 100)
    public void unhookableBlockIsRefused(TestContext ctx) {
        ServerPlayerEntity player = rig(ctx);
        ctx.setBlockState(CEILING, Blocks.BEDROCK);
        ctx.runAtTick(FIRE, () -> fire(ctx, player));
        ctx.runAtTick(HELD, () -> {
            ctx.assertTrue(session(player) == null, "no chain holds bedrock");
            ctx.assertEquals(hooks(player), HOOKS, "the hook came back");
            ctx.assertTrue(ctx.getWorld().getEntitiesByType(ModEntities.GRAPPLE_HOOK, box(ctx), h -> h.getOwnerId() == player.getId() && h.getState() == HookState.ATTACHED).isEmpty(),
                    "no hook is attached");
            ChainTestKit.done(ctx);
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 120, batchId = "chain_range")
    public void missBeyondMaxLengthRetracts(TestContext ctx) {
        ctx.setBlockState(PLATFORM, Blocks.STONE);
        ServerPlayerEntity player = ChainTestKit.player(ctx, ctx.getAbsolute(new Vec3d(3.5, 2.0, 3.5)), -25.0f);
        ctx.runAtTick(FIRE, () -> fire(ctx, player));
        ctx.runAtEveryTick(() -> {
            ChainSession session = session(player);
            if (session != null) {
                double reach = Rope.grip(player).distanceTo(session.hook().getPos());
                ctx.assertTrue(reach <= CannonConfig.get().maxLength + CannonConfig.get().hookSpeed + 0.5, "the hook never flies past the range (" + reach + ")");
                ctx.assertTrue(session.hook().getState() == HookState.FLYING, "nothing to hold in open air");
            }
        });
        ctx.runAtTick(40, () -> {
            ctx.assertTrue(session(player) == null, "the miss ended the chain");
            ctx.assertEquals(hooks(player), HOOKS, "the hook came back after the miss");
            CannonConfig config = CannonConfig.get();
            double longest = Rope.nextLength(config.maxLength - 0.05, config.maxLength, Rope.IN_DOWN, 0.0, config.climbSpeed, config.maxLength);
            ctx.assertTrue(longest <= config.maxLength, "climbing down stops at the longest chain");
            ChainTestKit.done(ctx);
        });
    }

    // ---------------------------------------------------------------- climbing

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 100)
    public void jumpReleasesWithLaunchAndReturnsHook(TestContext ctx) {
        ServerPlayerEntity player = rig(ctx);
        ctx.runAtEveryTick(() -> simulateClient(player));
        ctx.runAtTick(FIRE, () -> ChainTestKit.fireHeld(ctx, player));
        ctx.runAtTick(HELD, () -> {
            attached(ctx, player);
            ctx.setBlockState(PLATFORM, Blocks.AIR);
        });
        ctx.runAtTick(25, () -> {
            ChainSession session = attached(ctx, player);
            GrappleHookEntity hook = session.hook();
            ctx.assertTrue(ChainNetworking.handleRelease(player, ReleasePayload.JUMP), "jumping off is accepted");
            ctx.assertTrue(session(player) == null, "the chain is released");
            ctx.assertTrue(hook.getState() == HookState.RETRACTING, "the hook reels in");
            ctx.assertEquals(hooks(player), HOOKS, "the hook is back in the inventory");
            ctx.assertTrue(player.getVelocity().y > 0.0, "the player is launched up along the chain");
        });
        ctx.runAtTick(60, () -> {
            ctx.assertTrue(ctx.getWorld().getEntitiesByType(ModEntities.GRAPPLE_HOOK, box(ctx), h -> h.getOwnerId() == player.getId()).isEmpty(), "the retracted hook is gone");
            ChainTestKit.done(ctx);
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 100)
    public void noFallDamageWhileAttached(TestContext ctx) {
        ServerPlayerEntity player = rig(ctx);
        ctx.runAtTick(FIRE, () -> ChainTestKit.fireHeld(ctx, player));
        ctx.runAtTick(HELD, () -> {
            attached(ctx, player);
            player.fallDistance = 30.0f;
            ctx.assertFalse(player.handleFallDamage(30.0f, 1.0f, player.getDamageSources().fall()), "no fall damage while the chain holds");
        });
        ctx.runAtTick(HELD + 2, () -> {
            ctx.assertTrue(player.fallDistance == 0.0f, "the fall distance is cleared every tick on the chain");
            ctx.assertTrue(player.getHealth() == player.getMaxHealth(), "unhurt");
            ChainTestKit.done(ctx);
        });
    }

    // ---------------------------------------------------------------- the chain breaks

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 100)
    public void brokenBlockSnapsChain(TestContext ctx) {
        ServerPlayerEntity player = rig(ctx);
        GrappleHookEntity[] hook = new GrappleHookEntity[1];
        ctx.runAtTick(FIRE, () -> ChainTestKit.fireHeld(ctx, player));
        ctx.runAtTick(HELD, () -> {
            hook[0] = attached(ctx, player).hook();
            ctx.getWorld().breakBlock(ctx.getAbsolutePos(CEILING), false);
        });
        ctx.runAtTick(HELD + 2, () -> {
            ctx.assertTrue(session(player) == null, "the chain snapped with its block");
            ctx.assertTrue(hook[0].getState() == HookState.BROKEN || hook[0].isRemoved(), "the hook is broken");
            ctx.assertEquals(hooks(player), HOOKS - 1, "a snapped chain loses its hook");
            ctx.assertFalse(ChainNetworking.handleInput(player, Rope.IN_UP), "no climbing on a broken chain");
        });
        ctx.runAtTick(HELD + 10, () -> {
            ctx.assertTrue(hook[0].isRemoved(), "the broken hook entity is removed");
            ChainTestKit.done(ctx);
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 100)
    public void pistonPushSnapsChain(TestContext ctx) {
        ServerPlayerEntity player = rig(ctx);
        ctx.setBlockState(new BlockPos(2, 7, 3), Blocks.PISTON.getDefaultState().with(PistonBlock.FACING, Direction.EAST));
        ctx.runAtTick(FIRE, () -> ChainTestKit.fireHeld(ctx, player));
        ctx.runAtTick(HELD, () -> {
            attached(ctx, player);
            ctx.setBlockState(new BlockPos(1, 7, 3), Blocks.REDSTONE_BLOCK);
        });
        ctx.runAtTick(HELD + 6, () -> {
            ctx.assertTrue(ctx.getWorld().getBlockState(ctx.getAbsolutePos(new BlockPos(4, 7, 3))).isOf(Blocks.STONE), "the piston pushed the block away");
            ctx.assertTrue(session(player) == null, "the chain snapped when its block moved");
            ChainTestKit.done(ctx);
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 100)
    public void unloadedHookSnapsChain(TestContext ctx) {
        ServerPlayerEntity player = rig(ctx);
        ctx.runAtTick(FIRE, () -> ChainTestKit.fireHeld(ctx, player));
        ctx.runAtTick(HELD, () -> attached(ctx, player).hook().setRemoved(Entity.RemovalReason.UNLOADED_TO_CHUNK));
        ctx.runAtTick(HELD + 2, () -> {
            ctx.assertTrue(session(player) == null, "a hook unloaded with its chunk ends the chain");
            ctx.assertEquals(hooks(player), HOOKS - 1, "the hook is lost");
            ChainTestKit.done(ctx);
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 140)
    public void blockedLineOfSightSnapsChain(TestContext ctx) {
        ServerPlayerEntity player = rig(ctx);
        ctx.runAtTick(FIRE, () -> ChainTestKit.fireHeld(ctx, player));
        ctx.runAtTick(HELD, () -> {
            attached(ctx, player);
            ctx.setBlockState(new BlockPos(3, 5, 3), Blocks.STONE);   // between the player's eyes and the hook
        });
        ctx.runAtTick(HELD + 20, () -> ctx.assertTrue(session(player) != null, "a short blockage is forgiven"));
        ctx.runAtTick(HELD + CannonConfig.get().lineOfSightBreakTicks + 10, () -> {
            ctx.assertTrue(session(player) == null, "a chain blocked for too long snaps");
            ChainTestKit.done(ctx);
        });
    }

    // ---------------------------------------------------------------- the player goes away

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 100)
    public void deathDetaches(TestContext ctx) {
        ServerPlayerEntity player = rig(ctx);
        GrappleHookEntity[] hook = new GrappleHookEntity[1];
        ctx.runAtTick(FIRE, () -> ChainTestKit.fireHeld(ctx, player));
        ctx.runAtTick(HELD, () -> {
            hook[0] = attached(ctx, player).hook();
            player.kill();
        });
        ctx.runAtTick(HELD + 2, () -> {
            ctx.assertTrue(session(player) == null, "death ends the chain");
            ctx.assertTrue(hook[0].isRemoved(), "no hook is left behind");
            long dropped = ctx.getWorld().getEntitiesByClass(ItemEntity.class, player.getBoundingBox().expand(4.0),
                    item -> item.getStack().isOf(ModItems.GRAPPLING_HOOK)).stream().mapToInt(item -> item.getStack().getCount()).sum();
            ctx.assertEquals((int) dropped, HOOKS, "the loaded hook dropped with the rest");
            ctx.killAllEntities(ItemEntity.class);
            ChainTestKit.done(ctx);
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 100)
    public void logoutDetaches(TestContext ctx) {
        ServerPlayerEntity player = rig(ctx);
        GrappleHookEntity[] hook = new GrappleHookEntity[1];
        ctx.runAtTick(FIRE, () -> ChainTestKit.fireHeld(ctx, player));
        ctx.runAtTick(HELD, () -> {
            hook[0] = attached(ctx, player).hook();
            ServerPlayConnectionEvents.DISCONNECT.invoker().onPlayDisconnect(player.networkHandler, player.server);
            ctx.assertTrue(session(player) == null, "logging out ends the chain");
            ctx.assertTrue(hook[0].isRemoved(), "the hook vanishes with the player");
            ctx.assertEquals(hooks(player), HOOKS, "the hook is saved back into the inventory");
            ChainTestKit.done(ctx);
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 100, batchId = "chain_dimension")
    public void dimensionChangeDetaches(TestContext ctx) {
        ServerPlayerEntity player = rig(ctx);
        GrappleHookEntity[] hook = new GrappleHookEntity[1];
        ctx.runAtTick(FIRE, () -> ChainTestKit.fireHeld(ctx, player));
        ctx.runAtTick(HELD, () -> {
            hook[0] = attached(ctx, player).hook();
            ServerWorld nether = player.server.getWorld(World.NETHER);
            ctx.assertTrue(nether != null, "the test server has a Nether");
            player.teleportTo(new TeleportTarget(nether, new Vec3d(0.5, 100.0, 0.5), Vec3d.ZERO, 0.0f, 0.0f, TeleportTarget.NO_OP));
        });
        ctx.runAtTick(HELD + 2, () -> {
            ctx.assertTrue(session(player) == null, "changing dimension ends the chain");
            ctx.assertTrue(hook[0].isRemoved(), "no hook is left in the old dimension");
            ctx.assertEquals(hooks(player), HOOKS, "the hook came along");
            ChainTestKit.done(ctx);
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 100)
    public void teleportDetaches(TestContext ctx) {
        ServerPlayerEntity player = rig(ctx);
        ctx.runAtTick(FIRE, () -> ChainTestKit.fireHeld(ctx, player));
        ctx.runAtTick(HELD, () -> {
            attached(ctx, player);
            player.requestTeleport(player.getX(), player.getY() + 20.0, player.getZ());
        });
        ctx.runAtTick(HELD + 2, () -> {
            ctx.assertTrue(session(player) == null, "a teleport ends the chain");
            ctx.assertEquals(hooks(player), HOOKS, "the hook came back");
            ChainTestKit.done(ctx);
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 100)
    public void vehicleDetaches(TestContext ctx) {
        ServerPlayerEntity player = rig(ctx);
        ctx.runAtTick(FIRE, () -> ChainTestKit.fireHeld(ctx, player));
        ctx.runAtTick(HELD, () -> {
            attached(ctx, player);
            BoatEntity boat = EntityType.BOAT.create(ctx.getWorld());
            boat.refreshPositionAndAngles(player.getX(), player.getY(), player.getZ(), 0.0f, 0.0f);
            ctx.getWorld().spawnEntity(boat);
            ctx.assertTrue(player.startRiding(boat, true), "the player boards");
        });
        ctx.runAtTick(HELD + 2, () -> {
            ctx.assertTrue(session(player) == null, "riding ends the chain");
            player.stopRiding();
            ctx.killAllEntities(BoatEntity.class);
            ChainTestKit.done(ctx);
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 100)
    public void screenDetaches(TestContext ctx) {
        ServerPlayerEntity player = rig(ctx);
        ctx.runAtTick(FIRE, () -> ChainTestKit.fireHeld(ctx, player));
        ctx.runAtTick(HELD, () -> {
            attached(ctx, player);
            player.openHandledScreen(new SimpleNamedScreenHandlerFactory((id, inventory, p) -> GenericContainerScreenHandler.createGeneric9x1(id, inventory),
                    Text.literal("chest")));
        });
        ctx.runAtTick(HELD + 2, () -> {
            ctx.assertTrue(session(player) == null, "opening a container ends the chain");
            player.closeHandledScreen();
            ChainTestKit.done(ctx);
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 100)
    public void clientScreenDetaches(TestContext ctx) {
        ServerPlayerEntity player = rig(ctx);
        ctx.runAtTick(FIRE, () -> ChainTestKit.fireHeld(ctx, player));
        ctx.runAtTick(HELD, () -> {
            attached(ctx, player);
            ctx.assertTrue(ChainNetworking.handleRelease(player, ReleasePayload.SCREEN), "a client screen lets go");
            ctx.assertTrue(session(player) == null, "the chain is released");
            ChainTestKit.done(ctx);
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 100)
    public void switchingItemDetaches(TestContext ctx) {
        ServerPlayerEntity player = rig(ctx);
        ctx.runAtTick(FIRE, () -> ChainTestKit.fireHeld(ctx, player));
        ctx.runAtTick(HELD, () -> {
            attached(ctx, player);
            player.getInventory().selectedSlot = 5;
        });
        ctx.runAtTick(HELD + 2, () -> {
            ctx.assertTrue(session(player) == null, "putting the cannon away ends the chain");
            ctx.assertEquals(hooks(player), HOOKS, "the hook came back");
            ChainTestKit.done(ctx);
        });
    }

    // ---------------------------------------------------------------- restarts and orphans

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 60)
    public void hooksAreNeverSavedAndOrphansVanish(TestContext ctx) {
        ServerWorld world = ctx.getWorld();
        ctx.assertFalse(ModEntities.GRAPPLE_HOOK.isSaveable(), "the hook entity type is never written to disk");
        GrappleHookEntity orphan = new GrappleHookEntity(ModEntities.GRAPPLE_HOOK, world);
        Vec3d at = ctx.getAbsolute(new Vec3d(3.5, 3.0, 3.5));
        orphan.setPosition(at.x, at.y, at.z);
        ctx.assertFalse(orphan.saveNbt(new NbtCompound()), "a chunk save skips hooks");
        world.spawnEntity(orphan);
        ctx.runAtTick(3, () -> {
            ctx.assertTrue(orphan.isRemoved(), "a hook without a chain (as after a restart) removes itself");
            ChainTestKit.done(ctx);
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 100)
    public void serverPullsStrayPlayerBack(TestContext ctx) {
        ServerPlayerEntity player = rig(ctx);
        ctx.runAtTick(FIRE, () -> ChainTestKit.fireHeld(ctx, player));
        ctx.runAtTick(HELD, () -> {
            attached(ctx, player);
            ctx.setBlockState(PLATFORM, Blocks.AIR);
            // A modified client claims to be 4 blocks below where the chain allows.
            player.setPosition(player.getX(), player.getY() - 4.0, player.getZ());
        });
        ctx.runAtTick(HELD + 2, () -> {
            ChainSession session = attached(ctx, player);
            double distance = Rope.grip(player).distanceTo(session.hook().getPos());
            ctx.assertTrue(distance <= session.length() + ChainManager.tolerance(CannonConfig.get()) + 0.01,
                    "the server put the player back on the chain (" + distance + " vs " + session.length() + ")");
            ChainTestKit.done(ctx);
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 100)
    public void packetSpamIsRejected(TestContext ctx) {
        ServerPlayerEntity player = rig(ctx);
        ServerPlayerEntity bystander = ChainTestKit.player(ctx, ctx.getAbsolute(new Vec3d(1.5, 2.0, 1.5)), 0.0f);
        ctx.setBlockState(new BlockPos(1, 1, 1), Blocks.STONE);
        ctx.runAtTick(FIRE, () -> ChainTestKit.fireHeld(ctx, player));
        ctx.runAtTick(HELD, () -> {
            attached(ctx, player);
            int accepted = 0;
            for (int i = 0; i < 100; i++) {
                if (ChainNetworking.handleInput(player, i % 2 == 0 ? Rope.IN_UP : Rope.IN_DOWN)) {
                    accepted++;
                }
            }
            ctx.assertEquals(accepted, CannonConfig.get().maxPacketsPerSecond, "only the allowed number of packets per second gets through");
            ctx.assertTrue(ChainNetworking.rejectedCount(player) >= 100 - accepted, "the rest are counted as rejected");
            ctx.assertFalse(ChainNetworking.handleInput(bystander, Rope.IN_UP), "a player without a chain cannot send climb input");
            ctx.assertFalse(ChainNetworking.handleRelease(bystander, 7), "unknown release reasons are ignored");
        });
        ctx.runAtTick(HELD + 25, () -> {
            ctx.assertTrue(ChainNetworking.handleInput(player, 0xFF), "a new second lets packets through again");
            ChainSession session = attached(ctx, player);
            ctx.assertEquals(session.input() & ~Rope.IN_ALL, 0, "unknown input bits are stripped");
            ChainTestKit.done(ctx);
        });
    }

    // ---------------------------------------------------------------- server rules

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 100, batchId = "chain_gamerule")
    public void gameruleSwitchesCannonsOff(TestContext ctx) {
        ServerPlayerEntity player = rig(ctx);
        ctx.runAtTick(FIRE, () -> ChainTestKit.fireHeld(ctx, player));
        ctx.runAtTick(HELD, () -> {
            attached(ctx, player);
            ctx.getWorld().getGameRules().get(ModGameRules.CHAIN_CANNON_ENABLED).set(false, player.server);
        });
        ctx.runAtTick(HELD + 2, () -> {
            ctx.assertTrue(session(player) == null, "switching the gamerule off drops everyone");
            player.getItemCooldownManager().remove(ModItems.CHAIN_CANNON);
            ctx.assertEquals(ChainManager.fire(player, Hand.MAIN_HAND), ChainManager.FireResult.DISABLED, "the cannon does not fire");
            ctx.getWorld().getGameRules().get(ModGameRules.CHAIN_CANNON_ENABLED).set(true, player.server);
            ChainTestKit.done(ctx);
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 100, batchId = "chain_area")
    public void disablingBlockStopsCannon(TestContext ctx) {
        // The test data pack puts lodestone into #chaincannon:disables_cannon.
        ServerPlayerEntity player = rig(ctx);
        ctx.setBlockState(new BlockPos(5, 1, 5), Blocks.LODESTONE);
        ctx.runAtTick(FIRE, () -> {
            ctx.assertEquals(ChainManager.fire(player, Hand.MAIN_HAND), ChainManager.FireResult.DISABLED, "the cannon does not fire near a lodestone");
            ctx.assertEquals(hooks(player), HOOKS, "no hook was used");
            ChainTestKit.done(ctx);
        });
    }

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 100)
    public void secondClickReelsIn(TestContext ctx) {
        ServerPlayerEntity player = rig(ctx);
        ctx.runAtTick(FIRE, () -> ChainTestKit.fireHeld(ctx, player));
        ctx.runAtTick(HELD, () -> {
            attached(ctx, player);
            ctx.assertEquals(ChainManager.fire(player, Hand.MAIN_HAND), ChainManager.FireResult.RELEASED, "with a chain out, the cannon reels it in");
            ctx.assertTrue(session(player) == null, "the chain is gone");
            ctx.assertEquals(hooks(player), HOOKS, "the hook is back");
            ChainTestKit.done(ctx);
        });
    }

    private static Box box(TestContext ctx) {
        return new Box(ctx.getAbsolutePos(BlockPos.ORIGIN)).expand(12.0);
    }

}
