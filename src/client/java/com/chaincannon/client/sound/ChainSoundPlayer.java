package com.chaincannon.client.sound;

import com.chaincannon.config.CannonConfig;
import com.chaincannon.sound.ChainSound;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.sound.MovingSoundInstance;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.client.sound.Sound;
import net.minecraft.client.sound.SoundInstance;
import net.minecraft.client.sound.SoundManager;
import net.minecraft.client.sound.WeightedSoundSet;
import net.minecraft.entity.Entity;
import net.minecraft.sound.SoundCategory;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.random.Random;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Plays every chain sound on this client: one-shots get 5 to 10 percent random pitch and never the same variant twice in a row; loops fade in and
 * out (no clicks) and end on their own when what drives them is gone. At most {@link #PER_SOURCE} chain sounds per player and {@link #GLOBAL}
 * in all play at once; the master volume and the loop switch come from the config.
 */
public final class ChainSoundPlayer {
    public static final int PER_SOURCE = 4;
    public static final int GLOBAL = 16;

    private record Active(SoundInstance sound, int source, long started) {
    }

    private static final List<Active> ACTIVE = new ArrayList<>();
    private static final Map<ChainSound, Identifier> LAST_VARIANT = new EnumMap<>(ChainSound.class);
    private static final Random RANDOM = Random.create();
    private static long ticks;

    private ChainSoundPlayer() {
    }

    public static void tick() {
        ticks++;
    }

    /** A one-shot at {@code pos}, credited to {@code source} (an entity id, or -1). */
    public static void play(ChainSound sound, Vec3d pos, int source, float volume, float pitch) {
        float v = volume * (float) CannonConfig.get().chainVolume;
        MinecraftClient client = MinecraftClient.getInstance();
        if (v <= 0.001f || client.world == null || !room(source)) {
            return;
        }
        float jitter = 1.0f + (RANDOM.nextBoolean() ? 1.0f : -1.0f) * (0.05f + RANDOM.nextFloat() * 0.05f);
        OneShot instance = new OneShot(sound, pos, v, pitch * jitter);
        client.getSoundManager().play(instance);
        ACTIVE.add(new Active(instance, source, ticks));
    }

    /** Starts a loop that follows {@code source}; {@code drive} gives its volume and pitch each tick (volume 0 ends it). Null if not allowed now. */
    public static @Nullable Loop loop(ChainSound sound, Entity source, Loop.Drive drive) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (!CannonConfig.get().chainLoops || CannonConfig.get().chainVolume <= 0.001 || !room(source.getId())) {
            return null;
        }
        Loop loop = new Loop(sound, source, drive);
        client.getSoundManager().play(loop);
        ACTIVE.add(new Active(loop, source.getId(), ticks));
        return loop;
    }

    /** True if one more chain sound fits under the per-player and global limits. */
    private static boolean room(int source) {
        SoundManager manager = MinecraftClient.getInstance().getSoundManager();
        int mine = 0;
        for (Iterator<Active> it = ACTIVE.iterator(); it.hasNext(); ) {
            Active active = it.next();
            boolean over = active.sound() instanceof Loop loop ? loop.isDone() : ticks - active.started() > 2 && !manager.isPlaying(active.sound());
            if (over) {
                it.remove();
            } else if (active.source() == source && source >= 0) {
                mine++;
            }
        }
        return ACTIVE.size() < GLOBAL && mine < PER_SOURCE;
    }

    public static int playing() {
        room(-1);
        return ACTIVE.size();
    }

    /** Disconnect, world change: everything stops at once (no stuck loops). */
    public static void stopAll() {
        SoundManager manager = MinecraftClient.getInstance().getSoundManager();
        for (Active active : ACTIVE) {
            if (active.sound() instanceof Loop loop) {
                loop.end();
            }
            manager.stop(active.sound());
        }
        ACTIVE.clear();
    }

    /** A one-shot that picks a different variant from the last one of the same sound. */
    private static final class OneShot extends PositionedSoundInstance {
        private final ChainSound kind;

        OneShot(ChainSound kind, Vec3d pos, float volume, float pitch) {
            super(kind.event(), SoundCategory.PLAYERS, volume, pitch, RANDOM, pos.x, pos.y, pos.z);
            this.kind = kind;
        }

        @Override
        public WeightedSoundSet getSoundSet(SoundManager manager) {
            WeightedSoundSet set = super.getSoundSet(manager);
            if (set != null) {
                Identifier last = LAST_VARIANT.get(this.kind);
                Sound chosen = this.sound;
                for (int i = 0; i < 8 && chosen != null && chosen.getIdentifier().equals(last); i++) {
                    chosen = set.getSound(this.random);
                }
                if (chosen != null) {
                    this.sound = chosen;
                    LAST_VARIANT.put(this.kind, chosen.getIdentifier());
                }
            }
            return set;
        }
    }

    /** A looping chain sound that follows an entity, eased towards the volume and pitch its {@link Drive} asks for. */
    public static final class Loop extends MovingSoundInstance {
        /** Volume (0 = should stop) and pitch, each tick. */
        public interface Drive {
            float volume();

            float pitch();
        }

        private final Entity source;
        private final Drive drive;
        private final net.minecraft.world.World world;
        private float target;
        private int silentTicks;

        Loop(ChainSound sound, Entity source, Drive drive) {
            super(sound.event(), SoundCategory.PLAYERS, SoundInstance.createRandom());
            this.source = source;
            this.drive = drive;
            this.world = source.getWorld();
            this.repeat = true;
            this.repeatDelay = 0;
            this.volume = 0.01f;
            this.pitch = drive.pitch();
            follow();
        }

        @Override
        public boolean shouldAlwaysPlay() {
            return true;
        }

        @Override
        public void tick() {
            MinecraftClient client = MinecraftClient.getInstance();
            boolean gone = this.source.isRemoved() || this.source.getWorld() != client.world || this.world != client.world
                    || !CannonConfig.get().chainLoops;
            this.target = gone ? 0.0f : MathHelper.clamp(this.drive.volume(), 0.0f, 1.0f) * (float) CannonConfig.get().chainVolume;
            this.volume += (this.target - this.volume) * 0.3f;            // eased: no clicks when starting or stopping
            this.pitch += (MathHelper.clamp(this.drive.pitch(), 0.5f, 2.0f) - this.pitch) * 0.3f;
            follow();
            this.silentTicks = this.target <= 0.001f ? this.silentTicks + 1 : 0;
            if (gone && this.volume < 0.01f || this.silentTicks > 6) {
                setDone();
            }
        }

        public void end() {
            setDone();
        }

        private void follow() {
            this.x = this.source.getX();
            this.y = this.source.getY() + 1.6;
            this.z = this.source.getZ();
        }
    }
}
