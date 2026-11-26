package com.chaincannon.client;

import com.chaincannon.client.sound.ChainSoundPlayer;
import com.chaincannon.config.CannonConfig;
import com.chaincannon.line.Mantle;
import com.chaincannon.net.LinePayloads;
import com.chaincannon.sound.ChainSound;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.MovementType;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.particle.BlockStateParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.jetbrains.annotations.Nullable;

/**
 * Pull-ups over the edge, as this client sees them. The local player is moved along the server's path by {@link #travel} (the server checks
 * every position); everyone's pull-up drives {@link MantlePose} and the first-person arms, turns the body towards the spot, and plays the effort
 * sound and the dust at the edge (both behind {@code mantleEffects}).
 */
public final class ClientMantle {
    public static final class Run {
        public final Mantle.Path path;
        public final int ticks;
        private int age;

        Run(Mantle.Path path, int ticks) {
            this.path = path;
            this.ticks = Math.max(1, ticks);
        }

        /** 0 at the start (hanging), 1 when standing on the spot. */
        public float progress(float tickDelta) {
            return MathHelper.clamp((this.age + tickDelta) / this.ticks, 0.0f, 1.0f);
        }
    }

    private static final Int2ObjectOpenHashMap<Run> RUNS = new Int2ObjectOpenHashMap<>();

    private ClientMantle() {
    }

    public static void onPayload(LinePayloads.Mantle payload) {
        MinecraftClient client = MinecraftClient.getInstance();
        Entity entity = client.world == null ? null : client.world.getEntityById(payload.entityId());
        if (!payload.active()) {
            Run was = RUNS.remove(payload.entityId());
            if (was != null && entity == client.player && client.player != null) {
                client.player.setVelocity(Vec3d.ZERO);
            }
            return;
        }
        boolean fresh = !RUNS.containsKey(payload.entityId());
        ClientLines.forget(payload.entityId());                 // off the chain without a let-go sound: the pull-up has its own
        RUNS.put(payload.entityId(), new Run(new Mantle.Path(payload.from(), payload.via(), payload.to()), payload.ticks()));
        if (entity == client.player) {
            ClientChains.holdGrab();                            // the held grab key does not catch the chain again on the way up
        }
        if (fresh && entity != null) {
            effects(client, entity, payload.from(), payload.to());
        }
    }

    public static @Nullable Run of(PlayerEntity player) {
        Run run = RUNS.get(player.getId());
        if (run != null && player.isRemoved()) {
            RUNS.remove(player.getId());
            return null;
        }
        return run;
    }

    public static void clear() {
        RUNS.clear();
    }

    /** Every client tick: time moves on, bodies turn towards their spot, stale runs (a lost end packet) are dropped. */
    public static void tick(MinecraftClient client) {
        if (client.world == null || RUNS.isEmpty()) {
            return;
        }
        var it = RUNS.int2ObjectEntrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            Run run = entry.getValue();
            Entity entity = client.world.getEntityById(entry.getIntKey());
            run.age++;
            if (entity == null || run.age > run.ticks + 20) {
                it.remove();
                continue;
            }
            if (entity instanceof PlayerEntity player) {
                Vec3d dir = run.path.to().subtract(run.path.from());
                if (dir.x * dir.x + dir.z * dir.z > 0.01) {
                    float target = (float) (MathHelper.atan2(dir.z, dir.x) * MathHelper.DEGREES_PER_RADIAN) - 90.0f;
                    player.bodyYaw = player.bodyYaw + MathHelper.wrapDegrees(target - player.bodyYaw) * 0.4f;
                }
            }
        }
    }

    /** Moves the local player along their pull-up (replacing vanilla movement). Returns false if they are not pulling up. */
    public static boolean travel(ClientPlayerEntity player) {
        Run run = RUNS.get(player.getId());
        if (run == null) {
            return false;
        }
        Vec3d target = run.path.at((run.age + 1) / (double) run.ticks);
        Vec3d delta = target.subtract(player.getPos());
        double len = delta.length();
        if (len > 1.5) {
            delta = delta.multiply(1.5 / len);
        }
        player.move(MovementType.SELF, delta);
        player.setVelocity(Vec3d.ZERO);
        player.fallDistance = 0.0f;
        player.updateLimbs(false);
        return true;
    }

    /** The effort sound and dust off the edge, where the hands catch it (the top of the block under the spot, nearest the player). */
    private static void effects(MinecraftClient client, Entity entity, Vec3d from, Vec3d to) {
        CannonConfig config = CannonConfig.get();
        if (!config.mantleEffects || client.world == null) {
            return;
        }
        BlockPos ground = BlockPos.ofFloored(to.x, to.y - 0.5, to.z);
        Vec3d edge = new Vec3d(MathHelper.clamp(from.x, ground.getX() + 0.05, ground.getX() + 0.95), ground.getY() + 1.0,
                MathHelper.clamp(from.z, ground.getZ() + 0.05, ground.getZ() + 0.95));
        ChainSoundPlayer.play(ChainSound.MANTLE, edge, entity.getId(), (float) config.mantleVolume, 0.95f + client.world.random.nextFloat() * 0.1f);
        BlockState state = client.world.getBlockState(ground);
        if (!state.isAir()) {
            for (int i = 0; i < 10; i++) {
                client.world.addParticle(new BlockStateParticleEffect(ParticleTypes.BLOCK, state), edge.x + (client.world.random.nextDouble() - 0.5) * 0.6,
                        edge.y + 0.05, edge.z + (client.world.random.nextDouble() - 0.5) * 0.6, 0.0, 0.05, 0.0);
            }
        }
    }
}
