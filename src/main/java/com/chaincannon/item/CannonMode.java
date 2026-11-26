package com.chaincannon.item;

import com.mojang.serialization.Codec;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.util.StringIdentifiable;

/** The cannon's firing mode, stored on the item (data component {@code chaincannon:fire_mode}); sneak + use switches it. */
public enum CannonMode implements StringIdentifiable {
    /** Fire a hook and be reeled to it. */
    GRAPPLE("grapple"),
    /** Two shots set the two anchors of a persistent chain. */
    CHAIN_LINE("chain_line");

    public static final Codec<CannonMode> CODEC = StringIdentifiable.createCodec(CannonMode::values);
    public static final PacketCodec<ByteBuf, CannonMode> PACKET_CODEC = PacketCodecs.indexed(i -> values()[Math.floorMod(i, values().length)], Enum::ordinal);

    private final String id;

    CannonMode(String id) {
        this.id = id;
    }

    @Override
    public String asString() {
        return this.id;
    }

    public CannonMode next() {
        return values()[(ordinal() + 1) % values().length];
    }

    public String translationKey() {
        return "mode.chaincannon." + this.id;
    }
}
