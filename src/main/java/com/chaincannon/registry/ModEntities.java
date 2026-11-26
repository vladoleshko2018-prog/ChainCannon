package com.chaincannon.registry;

import com.chaincannon.ChainCannon;
import com.chaincannon.entity.GrappleHookEntity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;

public final class ModEntities {
    /**
     * The hook and its chain: one entity per chain, never saved (a chain does not survive a restart or a chunk unload), and tracked every tick
     * while it flies. The chain links are drawn by its renderer, not by separate entities.
     */
    public static final EntityType<GrappleHookEntity> GRAPPLE_HOOK = Registry.register(Registries.ENTITY_TYPE, ChainCannon.id("grapple_hook"),
            EntityType.Builder.<GrappleHookEntity>create(GrappleHookEntity::new, SpawnGroup.MISC)
                    .dimensions(0.3f, 0.3f)
                    .maxTrackingRange(10)
                    .trackingTickInterval(1)
                    .disableSaving()
                    .disableSummon()
                    .makeFireImmune()
                    .build(ChainCannon.id("grapple_hook").toString()));

    private ModEntities() {
    }

    public static void register() {
    }
}
