package com.chaincannon.net;

import com.chaincannon.ChainCannon;
import com.chaincannon.line.LineData;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Uuids;
import net.minecraft.util.math.Vec3d;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** The packets of persistent chains. Server to client ones are sent only on change; client to server ones are rate-limited and checked. */
public final class LinePayloads {
    private static final PacketCodec<ByteBuf, List<LineData>> LINE_LIST = LineData.CODEC.collect(PacketCodecs.toList(4096));
    private static final PacketCodec<ByteBuf, List<UUID>> ID_LIST = Uuids.PACKET_CODEC.collect(PacketCodecs.toList(4096));

    private LinePayloads() {
    }

    /** S2C: chains that came into this player's range (or were just made). */
    public record Lines(List<LineData> lines) implements CustomPayload {
        public static final Id<Lines> ID = new Id<>(ChainCannon.id("lines"));
        public static final PacketCodec<RegistryByteBuf, Lines> CODEC = PacketCodec.tuple(LINE_LIST, Lines::lines, Lines::new);

        @Override
        public Id<? extends CustomPayload> getId() {
            return ID;
        }
    }

    /** S2C: chains gone (removed, or out of this player's range). */
    public record Removed(List<UUID> ids) implements CustomPayload {
        public static final Id<Removed> ID = new Id<>(ChainCannon.id("lines_removed"));
        public static final PacketCodec<RegistryByteBuf, Removed> CODEC = PacketCodec.tuple(ID_LIST, Removed::ids, Removed::new);

        @Override
        public Id<? extends CustomPayload> getId() {
            return ID;
        }
    }

    /** S2C: this player's pending first anchor (for the ghost preview), or none. */
    public record Pending(Optional<Vec3d> anchor) implements CustomPayload {
        public static final Id<Pending> ID = new Id<>(ChainCannon.id("pending_anchor"));
        public static final PacketCodec<RegistryByteBuf, Pending> CODEC = PacketCodec.tuple(
                PacketCodecs.optional(LineData.VEC3D), Pending::anchor, Pending::new);

        @Override
        public Id<? extends CustomPayload> getId() {
            return ID;
        }
    }

    /**
     * S2C: a player started or stopped hanging on a chain (sent to that player and everyone tracking them). When {@code line} is empty, the last
     * flag says whether they jumped off (for the jump-off sound) instead of the climbing direction.
     */
    public record Rider(int entityId, Optional<UUID> line, float t, boolean towardB) implements CustomPayload {
        public static final Id<Rider> ID = new Id<>(ChainCannon.id("rider"));
        public static final PacketCodec<RegistryByteBuf, Rider> CODEC = PacketCodec.tuple(
                PacketCodecs.VAR_INT, Rider::entityId,
                PacketCodecs.optional(Uuids.PACKET_CODEC), Rider::line,
                PacketCodecs.FLOAT, Rider::t,
                PacketCodecs.BOOL, Rider::towardB,
                Rider::new);

        @Override
        public Id<? extends CustomPayload> getId() {
            return ID;
        }
    }

    /**
     * S2C: a pull-up over the edge started (its path and how many ticks it takes) or ended, for one player; sent to that player and everyone
     * tracking them. The player moves along the path on their own client; the others use it for the pose.
     */
    public record Mantle(int entityId, boolean active, Vec3d from, Vec3d via, Vec3d to, int ticks) implements CustomPayload {
        public static final Id<Mantle> ID = new Id<>(ChainCannon.id("mantle"));
        public static final PacketCodec<RegistryByteBuf, Mantle> CODEC = PacketCodec.tuple(
                PacketCodecs.VAR_INT, Mantle::entityId,
                PacketCodecs.BOOL, Mantle::active,
                LineData.VEC3D, Mantle::from,
                LineData.VEC3D, Mantle::via,
                LineData.VEC3D, Mantle::to,
                PacketCodecs.VAR_INT, Mantle::ticks,
                Mantle::new);

        public static Mantle end(int entityId) {
            return new Mantle(entityId, false, Vec3d.ZERO, Vec3d.ZERO, Vec3d.ZERO, 0);
        }

        @Override
        public Id<? extends CustomPayload> getId() {
            return ID;
        }
    }

    /** C2S: the grab key went down (true) or up (false). */
    public record Grab(boolean hold) implements CustomPayload {
        public static final Id<Grab> ID = new Id<>(ChainCannon.id("grab"));
        public static final PacketCodec<RegistryByteBuf, Grab> CODEC = PacketCodec.tuple(PacketCodecs.BOOL, Grab::hold, Grab::new);

        @Override
        public Id<? extends CustomPayload> getId() {
            return ID;
        }
    }

    /** C2S: cut this chain with the tool in hand. */
    public record Cut(UUID line) implements CustomPayload {
        public static final Id<Cut> ID = new Id<>(ChainCannon.id("cut_line"));
        public static final PacketCodec<RegistryByteBuf, Cut> CODEC = PacketCodec.tuple(Uuids.PACKET_CODEC, Cut::line, Cut::new);

        @Override
        public Id<? extends CustomPayload> getId() {
            return ID;
        }
    }
}
