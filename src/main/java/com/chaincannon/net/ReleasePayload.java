package com.chaincannon.net;

import com.chaincannon.ChainCannon;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;

/** Client to server: let go of the chain, either by jumping off ({@link #JUMP}) or because a screen opened ({@link #SCREEN}). */
public record ReleasePayload(byte reason) implements CustomPayload {
    public static final byte JUMP = 0;
    public static final byte SCREEN = 1;

    public static final Id<ReleasePayload> ID = new Id<>(ChainCannon.id("release"));
    public static final PacketCodec<RegistryByteBuf, ReleasePayload> CODEC = PacketCodec.tuple(PacketCodecs.BYTE, ReleasePayload::reason, ReleasePayload::new);

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}
