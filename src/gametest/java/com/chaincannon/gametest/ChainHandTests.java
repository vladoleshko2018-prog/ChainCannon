package com.chaincannon.gametest;

import com.chaincannon.chain.CannonHand;
import com.chaincannon.chain.ChainManager;
import com.chaincannon.chain.ChainSession;
import com.chaincannon.entity.GrappleHookEntity;
import com.chaincannon.entity.HookState;
import com.chaincannon.registry.ModItems;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Arm;
import net.minecraft.util.Hand;
import net.minecraft.util.math.Vec3d;

import static com.chaincannon.gametest.ChainTestKit.attached;
import static com.chaincannon.gametest.ChainTestKit.rig;
import static com.chaincannon.gametest.ChainTestKit.session;

/** Which hand a chain comes out of: the hand that holds the cannon (Main Hand option, main or off hand, swaps, both hands, none). */
public class ChainHandTests implements FabricGameTest {
    private static final int FIRE = 2;
    private static final int HELD = 10;

    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 40)
    public void originHandSelection(TestContext ctx) {
        ServerPlayerEntity player = ChainTestKit.player(ctx, ctx.getAbsolute(new Vec3d(2.5, 2.0, 2.5)), 0.0f);
        ItemStack cannon = player.getMainHandStack();
        for (Arm main : Arm.values()) {
            player.setMainArm(main);
            String when = " (Main Hand " + main + ")";
            ctx.assertTrue(CannonHand.arm(player, Hand.MAIN_HAND) == main, "the main hand is on the Main Hand side" + when);
            ctx.assertTrue(CannonHand.arm(player, Hand.OFF_HAND) == main.getOpposite(), "the off hand is on the other side" + when);

            hold(player, cannon, ItemStack.EMPTY);
            ctx.assertTrue(CannonHand.holding(player, Hand.MAIN_HAND) == Hand.MAIN_HAND, "cannon in the main hand: from the main hand" + when);
            hold(player, ItemStack.EMPTY, cannon);
            ctx.assertTrue(CannonHand.holding(player, Hand.OFF_HAND) == Hand.OFF_HAND, "cannon in the off hand: from the off hand" + when);
            ctx.assertTrue(CannonHand.holding(player, Hand.MAIN_HAND) == Hand.OFF_HAND, "fired from the main hand, now in the off hand: follows it" + when);
            hold(player, cannon, new ItemStack(ModItems.CHAIN_CANNON));
            ctx.assertTrue(CannonHand.holding(player, Hand.MAIN_HAND) == Hand.MAIN_HAND, "cannons in both hands: the hand that fired (main)" + when);
            ctx.assertTrue(CannonHand.holding(player, Hand.OFF_HAND) == Hand.OFF_HAND, "cannons in both hands: the hand that fired (off)" + when);
            hold(player, new ItemStack(Items.TORCH), ItemStack.EMPTY);
            ctx.assertTrue(CannonHand.holding(player, Hand.MAIN_HAND) == null, "no cannon held: from the body" + when);
            ctx.assertTrue(CannonHand.holding(player, Hand.OFF_HAND) == null, "no cannon held: from the body" + when);

            Vec3d right = player.getRotationVec(1.0f).crossProduct(new Vec3d(0.0, 1.0, 0.0)).normalize();
            for (Hand hand : Hand.values()) {
                double side = ChainManager.muzzle(player, hand).subtract(player.getEyePos()).dotProduct(right);
                boolean onRight = CannonHand.arm(player, hand) == Arm.RIGHT;
                ctx.assertTrue(onRight ? side > 0.1 : side < -0.1, "the muzzle of the " + hand + " is on its side (" + side + ")" + when);
            }
        }
        ChainTestKit.done(ctx);
    }

    /** The hook leaves from the hand that fired, on that hand's side of the body, and the clients are told which hand it is. */
    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 40)
    public void offHandShotLeavesFromTheOffHand(TestContext ctx) {
        for (Arm main : Arm.values()) {
            double x = main == Arm.RIGHT ? 1.5 : 4.5;
            ServerPlayerEntity player = ChainTestKit.player(ctx, ctx.getAbsolute(new Vec3d(x, 2.0, 1.5)), 0.0f);
            player.setMainArm(main);
            hold(player, ItemStack.EMPTY, new ItemStack(ModItems.CHAIN_CANNON));
            ctx.runAtTick(FIRE, () -> {
                ctx.assertEquals(ChainManager.fire(player, Hand.OFF_HAND), ChainManager.FireResult.FIRED, "the off hand cannon fires");
                ChainSession session = session(player);
                ctx.assertTrue(session != null && session.hand() == Hand.OFF_HAND, "the chain belongs to the off hand");
                GrappleHookEntity hook = session.hook();
                ctx.assertTrue(hook.getHand() == Hand.OFF_HAND, "the hook tells the clients it came from the off hand");
                Vec3d right = player.getRotationVec(1.0f).crossProduct(new Vec3d(0.0, 1.0, 0.0)).normalize();
                double side = hook.getPos().subtract(player.getEyePos()).dotProduct(right);
                boolean offOnRight = main == Arm.LEFT;
                ctx.assertTrue(offOnRight ? side > 0.1 : side < -0.1,
                        "Main Hand " + main + ": the hook starts on the " + (offOnRight ? "right" : "left") + " (" + side + ")");
            });
        }
        ctx.runAtTick(FIRE + 1, () -> ChainTestKit.done(ctx));
    }

    /** Swapping hands mid-chain (the same cannon moves across) keeps the chain and moves its start to the other hand. */
    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 100)
    public void swappingHandsKeepsTheChain(TestContext ctx) {
        ServerPlayerEntity player = rig(ctx);
        ctx.runAtTick(FIRE, () -> ChainTestKit.fireHeld(ctx, player));
        ctx.runAtTick(HELD, () -> {
            attached(ctx, player);
            swap(player);
        });
        ctx.runAtTick(HELD + 3, () -> {
            ChainSession session = attached(ctx, player);
            ctx.assertTrue(session.hand() == Hand.OFF_HAND, "the chain went with the cannon to the off hand");
            ctx.assertTrue(session.hook().getHand() == Hand.OFF_HAND, "the clients draw it from the off hand");
            ctx.assertTrue(session.hook().getState() == HookState.ATTACHED, "the hook still holds");
            swap(player);
        });
        ctx.runAtTick(HELD + 6, () -> {
            ChainSession session = attached(ctx, player);
            ctx.assertTrue(session.hand() == Hand.MAIN_HAND && session.hook().getHand() == Hand.MAIN_HAND, "and back to the main hand");
            ChainTestKit.done(ctx);
        });
    }

    /** Cannons in both hands: a swap moves the chain with the cannon that fired; putting that cannon away ends it (the other one did not fire). */
    @GameTest(templateName = EMPTY_STRUCTURE, tickLimit = 100)
    public void bothHandsFollowTheCannonThatFired(TestContext ctx) {
        ServerPlayerEntity player = rig(ctx);
        player.setStackInHand(Hand.OFF_HAND, new ItemStack(ModItems.CHAIN_CANNON));
        ctx.runAtTick(FIRE, () -> ChainTestKit.fireHeld(ctx, player));
        ctx.runAtTick(HELD, () -> {
            ChainSession session = attached(ctx, player);
            ctx.assertTrue(session.hand() == Hand.MAIN_HAND && session.hook().getHand() == Hand.MAIN_HAND, "fired from the main hand");
            swap(player);
        });
        ctx.runAtTick(HELD + 3, () -> {
            ChainSession session = attached(ctx, player);
            ctx.assertTrue(session.hand() == Hand.OFF_HAND && session.hook().getHand() == Hand.OFF_HAND, "the firing cannon is now in the off hand");
            player.setStackInHand(Hand.OFF_HAND, new ItemStack(Blocks.TORCH));
        });
        ctx.runAtTick(HELD + 6, () -> {
            ctx.assertTrue(session(player) == null, "the cannon that fired was put away: the chain ends");
            ChainTestKit.done(ctx);
        });
    }

    private static void hold(ServerPlayerEntity player, ItemStack main, ItemStack off) {
        player.setStackInHand(Hand.MAIN_HAND, main);
        player.setStackInHand(Hand.OFF_HAND, off);
    }

    /** What the swap-hands key does on the server: the two stacks change places. */
    private static void swap(ServerPlayerEntity player) {
        ItemStack off = player.getOffHandStack();
        player.setStackInHand(Hand.OFF_HAND, player.getMainHandStack());
        player.setStackInHand(Hand.MAIN_HAND, off);
    }
}
