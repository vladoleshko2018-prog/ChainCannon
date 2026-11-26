package com.chaincannon.sound;

import com.chaincannon.registry.ModSounds;
import net.minecraft.block.BlockState;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.sound.BlockSoundGroup;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.math.MathHelper;

import java.util.Set;

/**
 * Every chain sound, with how far it carries (the server only tells players within this range) and whether it loops. The decisions about when
 * loops play and when a hand lands are plain functions here, shared by the client and the gametests.
 */
public enum ChainSound {
    GRAB_HAND(ModSounds.CHAIN_GRAB_HAND, 16, false),
    SLIDE(ModSounds.CHAIN_SLIDE, 16, true),
    TENSION(ModSounds.CHAIN_TENSION, 16, true),
    HANG_IDLE(ModSounds.CHAIN_HANG_IDLE, 16, false),
    GRAB(ModSounds.CHAIN_GRAB, 16, false),
    RELEASE(ModSounds.CHAIN_RELEASE, 16, false),
    JUMP_OFF(ModSounds.CHAIN_JUMP_OFF, 16, false),
    GRIP_WARNING(ModSounds.GRIP_WARNING, 16, false),
    CANNON_FIRE(ModSounds.CANNON_FIRE, 32, false),
    IMPACT_STONE(ModSounds.HOOK_IMPACT_STONE, 32, false),
    IMPACT_WOOD(ModSounds.HOOK_IMPACT_WOOD, 32, false),
    IMPACT_METAL(ModSounds.HOOK_IMPACT_METAL, 32, false),
    IMPACT_GENERIC(ModSounds.HOOK_IMPACT_GENERIC, 32, false),
    PULL_LOOP(ModSounds.GRAPPLE_PULL_LOOP, 32, true),
    SNAP(ModSounds.CHAIN_SNAP, 32, false),
    STRESS(ModSounds.CHAIN_STRESS, 32, false),
    MANTLE(ModSounds.CHAIN_MANTLE, 16, false);

    private static final ChainSound[] VALUES = values();
    private static final Set<BlockSoundGroup> METAL = Set.of(BlockSoundGroup.METAL, BlockSoundGroup.COPPER, BlockSoundGroup.CHAIN, BlockSoundGroup.ANVIL,
            BlockSoundGroup.NETHERITE, BlockSoundGroup.LANTERN, BlockSoundGroup.COPPER_BULB, BlockSoundGroup.COPPER_GRATE, BlockSoundGroup.HEAVY_CORE);
    private static final Set<BlockSoundGroup> WOOD = Set.of(BlockSoundGroup.WOOD, BlockSoundGroup.NETHER_WOOD, BlockSoundGroup.BAMBOO_WOOD,
            BlockSoundGroup.CHERRY_WOOD, BlockSoundGroup.BAMBOO, BlockSoundGroup.SCAFFOLDING, BlockSoundGroup.LADDER);

    private final SoundEvent event;
    private final int range;
    private final boolean loop;

    ChainSound(SoundEvent event, int range, boolean loop) {
        this.event = event;
        this.range = range;
        this.loop = loop;
    }

    public SoundEvent event() {
        return this.event;
    }

    /** Blocks within which the sound is heard (and sent). */
    public int range() {
        return this.range;
    }

    public boolean loop() {
        return this.loop;
    }

    public static ChainSound byId(int id) {
        return VALUES[Math.floorMod(id, VALUES.length)];
    }

    /** The impact a hook makes on this block: wood, metal, stone (anything a pickaxe mines) or a dull generic thud. */
    public static ChainSound impactFor(BlockState state) {
        BlockSoundGroup group = state.getSoundGroup();
        if (METAL.contains(group)) {
            return IMPACT_METAL;
        }
        if (WOOD.contains(group) || state.isIn(BlockTags.LOGS) || state.isIn(BlockTags.PLANKS)) {
            return IMPACT_WOOD;
        }
        if (state.isIn(BlockTags.PICKAXE_MINEABLE)) {
            return IMPACT_STONE;
        }
        return IMPACT_GENERIC;
    }

    // ---------------------------------------------------------------- loop and trigger rules (blocks per tick for speeds)

    /** Volume of the slide loop: silent below sliding, rising with speed. 0 means the loop stops. */
    public static float slideVolume(float slideBlend, double speed) {
        return slideBlend < 0.05f ? 0.0f : MathHelper.clamp(slideBlend * (0.25f + (float) speed * 1.2f), 0.0f, 0.9f);
    }

    /** Pitch of the slide loop: from 0.8 at walking speed up to 1.4 at the hard cap. */
    public static float slidePitch(double speed) {
        return MathHelper.clamp(0.8f + (float) speed * 0.6f, 0.8f, 1.4f);
    }

    /** Volume of the tension loop: the chain's load (riders on it) and how hard the rider moves. 0 means the loop stops. */
    public static float tensionVolume(int riders, double speed) {
        return riders <= 0 ? 0.0f : MathHelper.clamp(0.08f + 0.06f * riders + (float) speed * 0.5f, 0.0f, 0.6f);
    }

    /** Tension pitch shifts slightly lower with more weight on the chain. */
    public static float tensionPitch(int riders) {
        return MathHelper.clamp(1.05f - 0.05f * riders, 0.85f, 1.05f);
    }

    /** The grapple pull loop plays while a hook holds and the chain is reeling in. */
    public static boolean pullLoopActive(boolean attached, float reelRate) {
        return attached && reelRate > 0.02f;
    }

    /** A hand lands each time the climbing phase passes a multiple of pi (one hand per half cycle). */
    public static boolean handLanded(float previousPhase, float phase) {
        return Math.floor(phase / Math.PI) > Math.floor(previousPhase / Math.PI);
    }
}
