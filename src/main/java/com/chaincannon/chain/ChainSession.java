package com.chaincannon.chain;

import com.chaincannon.entity.GrappleHookEntity;
import com.chaincannon.item.CannonMode;
import com.chaincannon.line.ChainLines;
import net.minecraft.block.Block;
import net.minecraft.entity.Entity;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import org.jetbrains.annotations.Nullable;

/** One chain of one player, as the server sees it. Owned and ticked by {@link ChainManager}. */
public final class ChainSession {
    private final ServerPlayerEntity player;
    private final GrappleHookEntity hook;
    /** The hand holding the cannon that fired: it follows that cannon if it is swapped to the other hand. */
    private Hand hand;
    private final ItemStack cannon;
    /** False in creative: nothing to give back. */
    private final boolean ammoTaken;
    /** The longest chain the cannon that fired it allows (its extenders included). */
    private final double maxLength;

    double length;
    int input;
    int losBlockedTicks;
    double climbedUp;
    int age;
    Vec3d lastPos;
    @Nullable BlockPos attachedPos;
    @Nullable Block attachedBlock;
    @Nullable Entity target;
    /** Grapple pull: current reel-in speed and how long it has made no progress. */
    double pullSpeed;
    int stalledTicks;
    /** Gametests only: hold the chain still instead of pulling. */
    boolean pullFrozen;
    /** mantleMode "jump_key": the pull has arrived under a ledge with room on top; the player hangs there until jump pulls them up. */
    boolean waitingMantle;
    private final CannonMode mode;
    /** For a single-shot chain line: the first anchor, found beside or below the shooter when firing. */
    private final ChainLines.@Nullable Anchor singleShotAnchor;

    ChainSession(ServerPlayerEntity player, GrappleHookEntity hook, Hand hand, boolean ammoTaken, double maxLength, CannonMode mode,
                 ChainLines.@Nullable Anchor singleShotAnchor) {
        this.player = player;
        this.hook = hook;
        this.hand = hand;
        this.cannon = player.getStackInHand(hand);
        this.ammoTaken = ammoTaken;
        this.maxLength = maxLength;
        this.mode = mode;
        this.singleShotAnchor = singleShotAnchor;
        this.lastPos = player.getPos();
    }

    public ServerPlayerEntity player() {
        return this.player;
    }

    public GrappleHookEntity hook() {
        return this.hook;
    }

    public Hand hand() {
        return this.hand;
    }

    /** The very stack that fired (to tell "moved to the other hand" from "another cannon is in the other hand"). */
    ItemStack cannon() {
        return this.cannon;
    }

    /** The cannon was swapped to the other hand: the chain goes with it, and the clients draw it from there. */
    void moveTo(Hand hand) {
        this.hand = hand;
        this.hook.setHand(hand);
    }

    public boolean ammoTaken() {
        return this.ammoTaken;
    }

    public CannonMode mode() {
        return this.mode;
    }

    public ChainLines.@Nullable Anchor singleShotAnchor() {
        return this.singleShotAnchor;
    }

    /** Gametests: hold the chain at its length (no pull), to test what happens to an attached chain. */
    public void freezePull(boolean frozen) {
        this.pullFrozen = frozen;
    }

    public boolean isPullFrozen() {
        return this.pullFrozen;
    }

    public double pullSpeed() {
        return this.pullSpeed;
    }

    public double maxLength() {
        return this.maxLength;
    }

    public double length() {
        return this.length;
    }

    public int input() {
        return this.input;
    }

    public double climbedUp() {
        return this.climbedUp;
    }

    public @Nullable BlockPos attachedPos() {
        return this.attachedPos;
    }

    public @Nullable Entity target() {
        return this.target;
    }

    public boolean isAttached() {
        return this.attachedPos != null || this.target != null;
    }
}
