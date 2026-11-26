package com.chaincannon.registry;

import com.chaincannon.ChainCannon;
import com.chaincannon.item.ChainCannonItem;
import com.chaincannon.item.ChainExtenderItem;
import com.chaincannon.item.GrapplingHookItem;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.minecraft.item.Item;
import net.minecraft.item.ItemGroups;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;

public final class ModItems {
    /** 384 shots before it breaks; repaired with iron ingots, takes Unbreaking and Mending. */
    public static final Item CHAIN_CANNON = Registry.register(Registries.ITEM, ChainCannon.id("chain_cannon"),
            new ChainCannonItem(new Item.Settings().maxDamage(384)));
    public static final Item GRAPPLING_HOOK = Registry.register(Registries.ITEM, ChainCannon.id("grappling_hook"),
            new GrapplingHookItem(new Item.Settings().maxCount(16)));
    /** Built into a cannon from the off hand: +extenderBlocks range per level. */
    public static final Item CHAIN_EXTENDER = Registry.register(Registries.ITEM, ChainCannon.id("chain_extender"),
            new ChainExtenderItem(new Item.Settings().maxCount(16)));

    private ModItems() {
    }

    public static void register() {
        ItemGroupEvents.modifyEntriesEvent(ItemGroups.TOOLS).register(entries -> {
            entries.addAfter(Items.LEAD, CHAIN_CANNON, GRAPPLING_HOOK, CHAIN_EXTENDER);
        });
    }
}
