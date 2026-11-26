package com.chaincannon.chain;

import com.chaincannon.registry.ModItems;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.Arm;
import net.minecraft.util.Hand;
import org.jetbrains.annotations.Nullable;

/**
 * Which hand a chain comes out of, and on which side of the body that hand is. Shared by the server (hook spawn point, fire sound and sparks)
 * and the client (where the chain is drawn from), so both pick the same hand.
 */
public final class CannonHand {
    private CannonHand() {
    }

    /**
     * The hand the chain is drawn from: the hand that fired it while that hand still holds a cannon, else the other hand if it holds one (the
     * cannon was moved across), else null (no cannon held: the chain starts from the body).
     */
    public static @Nullable Hand holding(LivingEntity player, Hand fired) {
        if (player.getStackInHand(fired).isOf(ModItems.CHAIN_CANNON)) {
            return fired;
        }
        Hand other = other(fired);
        return player.getStackInHand(other).isOf(ModItems.CHAIN_CANNON) ? other : null;
    }

    public static Hand other(Hand hand) {
        return hand == Hand.MAIN_HAND ? Hand.OFF_HAND : Hand.MAIN_HAND;
    }

    /** The arm holding {@code hand}: the main hand is on the Main Hand option's side, the off hand on the other. */
    public static Arm arm(LivingEntity player, Hand hand) {
        return hand == Hand.MAIN_HAND ? player.getMainArm() : player.getMainArm().getOpposite();
    }

    /** +1 for a hand on the right side of the body, -1 on the left. */
    public static int side(LivingEntity player, Hand hand) {
        return arm(player, hand) == Arm.RIGHT ? 1 : -1;
    }
}
