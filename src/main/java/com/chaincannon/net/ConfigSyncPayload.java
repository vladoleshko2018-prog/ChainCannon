package com.chaincannon.net;

import com.chaincannon.ChainCannon;
import com.chaincannon.config.CannonConfig;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;

/**
 * Server to client on join: the server's config (as JSON), so the client predicts pulls and chain riding exactly as the server will and shows
 * the server's ranges. The client keeps its own display settings and clamps everything again (never trust the network).
 */
public record ConfigSyncPayload(String json) implements CustomPayload {
    public static final Id<ConfigSyncPayload> ID = new Id<>(ChainCannon.id("config_sync"));
    public static final PacketCodec<RegistryByteBuf, ConfigSyncPayload> CODEC = PacketCodec.tuple(PacketCodecs.string(16384), ConfigSyncPayload::json,
            ConfigSyncPayload::new);

    public static ConfigSyncPayload of(CannonConfig config) {
        return new ConfigSyncPayload(config.toJson());
    }

    /** The server's values with the local display settings put back. */
    public CannonConfig applyTo(CannonConfig local) {
        try {
            return CannonConfig.fromJson(this.json).withClientSettingsOf(local);
        } catch (RuntimeException e) {
            ChainCannon.LOGGER.warn("Ignoring a malformed config from the server: {}", e.getMessage());
            return local;
        }
    }

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}
