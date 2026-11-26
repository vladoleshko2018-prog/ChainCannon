package com.chaincannon.sound;

import com.chaincannon.ChainCannon;
import com.chaincannon.entity.GrappleHookEntity;
import com.chaincannon.entity.HookState;
import io.netty.buffer.ByteBuf;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.Hand;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Vec3d;
import org.jetbrains.annotations.Nullable;

/**
 * Server side of the chain sounds: only for events the clients cannot see for themselves (another player's shot, a chain line under stress or
 * snapping). Sent to players within the sound's range, never to the player who caused it (their client already played it). Everything else
 * (impacts, grabs, slides, loops) the clients derive from what they already see, so it costs no packets.
 * <p>
 * Also the bridge the common code uses to reach the client's sound player without loading client classes on a server.
 */
public final class ChainSounds {
    /** S2C: play this chain sound here. */
    public record Play(int sound, Vec3d pos, float volume) implements CustomPayload {
        public static final Id<Play> ID = new Id<>(ChainCannon.id("chain_sound"));
        private static final PacketCodec<ByteBuf, Vec3d> VEC = PacketCodec.of(
                (v, buf) -> {
                    buf.writeDouble(v.x);
                    buf.writeDouble(v.y);
                    buf.writeDouble(v.z);
                },
                buf -> new Vec3d(buf.readDouble(), buf.readDouble(), buf.readDouble()));
        public static final PacketCodec<RegistryByteBuf, Play> CODEC = PacketCodec.tuple(PacketCodecs.VAR_INT, Play::sound, VEC, Play::pos,
                PacketCodecs.FLOAT, Play::volume, Play::new);

        @Override
        public Id<? extends CustomPayload> getId() {
            return ID;
        }
    }

    /** What the client does with events seen in common code (set by the client entry point; nothing on a server). */
    public interface ClientBridge {
        /** The local player's shot (played at once, before the server answers). */
        void localFire(PlayerEntity player, Hand hand);

        /** A hook changed state on this client. */
        void hookState(GrappleHookEntity hook, HookState state);
    }

    private static ClientBridge bridge = new ClientBridge() {
        @Override
        public void localFire(PlayerEntity player, Hand hand) {
        }

        @Override
        public void hookState(GrappleHookEntity hook, HookState state) {
        }
    };

    private ChainSounds() {
    }

    public static void setBridge(ClientBridge clientBridge) {
        bridge = clientBridge;
    }

    public static ClientBridge bridge() {
        return bridge;
    }

    /** Tells every player within the sound's range (but {@code except}) to play it. */
    public static void broadcast(ServerWorld world, ChainSound sound, Vec3d pos, float volume, @Nullable ServerPlayerEntity except) {
        double range = sound.range();
        Play payload = new Play(sound.ordinal(), pos, volume);
        for (ServerPlayerEntity player : world.getPlayers()) {
            if (player != except && player.squaredDistanceTo(pos) <= range * range && ServerPlayNetworking.canSend(player, Play.ID)) {
                ServerPlayNetworking.send(player, payload);
            }
        }
    }
}
