package com.chaincannon.registry;

import com.chaincannon.ChainCannon;
import com.chaincannon.config.CannonConfig;
import com.chaincannon.item.CannonMode;
import net.minecraft.component.ComponentType;
import net.minecraft.item.ItemStack;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.dynamic.Codecs;

/**
 * Data components on the chain cannon. Both are optional: a cannon from an older save has neither and reads as level 0, grapple mode, so old
 * items keep working unchanged.
 */
public final class ModComponents {
    /** Chain extenders built into this cannon (each adds {@code extenderBlocks} of range). */
    public static final ComponentType<Integer> RANGE_LEVEL = Registry.register(Registries.DATA_COMPONENT_TYPE, ChainCannon.id("range_level"),
            ComponentType.<Integer>builder().codec(Codecs.rangedInt(0, 8)).packetCodec(PacketCodecs.VAR_INT).build());
    /** The firing mode. */
    public static final ComponentType<CannonMode> FIRE_MODE = Registry.register(Registries.DATA_COMPONENT_TYPE, ChainCannon.id("fire_mode"),
            ComponentType.<CannonMode>builder().codec(CannonMode.CODEC).packetCodec(CannonMode.PACKET_CODEC).build());

    private ModComponents() {
    }

    public static void register() {
    }

    public static int level(ItemStack cannon) {
        return Math.max(0, cannon.getOrDefault(RANGE_LEVEL, 0));
    }

    public static CannonMode mode(ItemStack cannon) {
        return cannon.getOrDefault(FIRE_MODE, CannonMode.GRAPPLE);
    }

    /** The longest chain this cannon can make: the base length plus its extenders, never above the hard cap. */
    public static double range(ItemStack cannon) {
        CannonConfig config = CannonConfig.get();
        int level = Math.min(level(cannon), config.maxExtenderLevel);
        return Math.min(config.rangeHardCap, config.maxLength + level * config.extenderBlocks);
    }
}
