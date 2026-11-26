package com.chaincannon.net;

import com.chaincannon.ChainCannon;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;

/** Client to server: the climb keys now held ({@link com.chaincannon.chain.Rope#IN_UP} etc.). Sent only when they change. */
public record ClimbInputPayload(byte input) implements CustomPayload {
    public static final Id<ClimbInputPayload> ID = new Id<>(ChainCannon.id("climb_input"));
    public static final PacketCodec<RegistryByteBuf, ClimbInputPayload> CODEC = PacketCodec.tuple(PacketCodecs.BYTE, ClimbInputPayload::input, ClimbInputPayload::new);

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}
