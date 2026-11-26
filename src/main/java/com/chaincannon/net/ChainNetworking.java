package com.chaincannon.net;

import com.chaincannon.ChainCannon;
import com.chaincannon.chain.ChainManager;
import com.chaincannon.chain.Rope;
import com.chaincannon.config.CannonConfig;
import com.chaincannon.line.ChainLines;
import com.chaincannon.line.LineRiders;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.network.ServerPlayerEntity;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The three packets and the server's guard in front of them. Every client packet is rate-limited per player (a one-second window of
 * {@code maxPacketsPerSecond}), stripped to the known bits, and checked against the server's state: a player without a chain cannot climb,
 * one who is dead or in a vehicle cannot do anything. Rejections are counted and logged once per player per minute.
 */
public final class ChainNetworking {
    private static final Map<UUID, Window> WINDOWS = new HashMap<>();

    private ChainNetworking() {
    }

    private static final class Window {
        long start;
        int count;
        int rejected;
        long lastLog = Long.MIN_VALUE;
    }

    public static void register() {
        PayloadTypeRegistry.playC2S().register(ClimbInputPayload.ID, ClimbInputPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(ReleasePayload.ID, ReleasePayload.CODEC);
        PayloadTypeRegistry.playS2C().register(ConfigSyncPayload.ID, ConfigSyncPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(LinePayloads.Lines.ID, LinePayloads.Lines.CODEC);
        PayloadTypeRegistry.playS2C().register(LinePayloads.Removed.ID, LinePayloads.Removed.CODEC);
        PayloadTypeRegistry.playS2C().register(LinePayloads.Pending.ID, LinePayloads.Pending.CODEC);
        PayloadTypeRegistry.playS2C().register(LinePayloads.Rider.ID, LinePayloads.Rider.CODEC);
        PayloadTypeRegistry.playS2C().register(LinePayloads.Mantle.ID, LinePayloads.Mantle.CODEC);
        PayloadTypeRegistry.playS2C().register(com.chaincannon.sound.ChainSounds.Play.ID, com.chaincannon.sound.ChainSounds.Play.CODEC);
        PayloadTypeRegistry.playC2S().register(LinePayloads.Grab.ID, LinePayloads.Grab.CODEC);
        PayloadTypeRegistry.playC2S().register(LinePayloads.Cut.ID, LinePayloads.Cut.CODEC);

        ServerPlayNetworking.registerGlobalReceiver(ClimbInputPayload.ID, (payload, context) -> handleInput(context.player(), payload.input()));
        ServerPlayNetworking.registerGlobalReceiver(ReleasePayload.ID, (payload, context) -> handleRelease(context.player(), payload.reason()));
        ServerPlayNetworking.registerGlobalReceiver(LinePayloads.Grab.ID, (payload, context) -> handleGrab(context.player(), payload.hold()));
        ServerPlayNetworking.registerGlobalReceiver(LinePayloads.Cut.ID, (payload, context) -> handleCut(context.player(), payload.line()));

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            if (ServerPlayNetworking.canSend(handler.getPlayer(), ConfigSyncPayload.ID)) {
                sender.sendPacket(ConfigSyncPayload.of(CannonConfig.get()));
            }
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> WINDOWS.remove(handler.getPlayer().getUuid()));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> WINDOWS.clear());
    }

    /** Returns true if the input was accepted. Public so the gametests can hammer it the way a modified client would. */
    public static boolean handleInput(ServerPlayerEntity player, int input) {
        if (!allow(player) || !canAct(player)) {
            return false;
        }
        if (LineRiders.isRiding(player)) {
            return LineRiders.setInput(player, input & Rope.IN_ALL);
        }
        return ChainManager.setInput(player, input & Rope.IN_ALL);
    }

    /** The grab key went down or up (hanging on a persistent chain). */
    public static boolean handleGrab(ServerPlayerEntity player, boolean hold) {
        if (!allow(player) || !canAct(player)) {
            return false;
        }
        return hold ? LineRiders.grab(player) : LineRiders.letGo(player, false);
    }

    /** Cutting a persistent chain with a tool: checked for reach, tool and permission in {@link ChainLines#cut}. */
    public static boolean handleCut(ServerPlayerEntity player, java.util.UUID line) {
        if (!allow(player) || !canAct(player)) {
            return false;
        }
        return ChainLines.cut(player, line);
    }

    public static boolean handleRelease(ServerPlayerEntity player, int reason) {
        if (!allow(player) || !canAct(player)) {
            return false;
        }
        return switch (reason) {
            case ReleasePayload.JUMP -> LineRiders.isRiding(player) ? LineRiders.letGo(player, true) : ChainManager.jumpOff(player);
            case ReleasePayload.SCREEN -> ChainManager.screenOpened(player);
            default -> false;
        };
    }

    private static boolean canAct(ServerPlayerEntity player) {
        return player.isAlive() && !player.isSpectator() && !player.hasVehicle();
    }

    /** The rate limit: at most {@code maxPacketsPerSecond} packets in any one-second (20 tick) window. */
    private static boolean allow(ServerPlayerEntity player) {
        long now = player.server.getTicks();
        Window window = WINDOWS.computeIfAbsent(player.getUuid(), k -> new Window());
        if (now - window.start >= 20) {
            window.start = now;
            window.count = 0;
        }
        if (window.count < CannonConfig.get().maxPacketsPerSecond) {
            window.count++;
            return true;
        }
        window.rejected++;
        if (now - window.lastLog >= 1200) {
            window.lastLog = now;
            ChainCannon.LOGGER.warn("{} is sending chain packets too fast ({} rejected so far)", player.getName().getString(), window.rejected);
        }
        return false;
    }

    public static int rejectedCount(ServerPlayerEntity player) {
        Window window = WINDOWS.get(player.getUuid());
        return window == null ? 0 : window.rejected;
    }
}
