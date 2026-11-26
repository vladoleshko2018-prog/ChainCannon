package com.chaincannon.registry;

import com.chaincannon.ChainCannon;
import net.minecraft.block.Block;
import net.minecraft.item.Item;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.tag.TagKey;

public final class ModTags {
    /** Blocks a hook can never bite into (bedrock, barriers, portals, command blocks...). */
    public static final TagKey<Block> UNHOOKABLE = TagKey.of(RegistryKeys.BLOCK, ChainCannon.id("unhookable"));
    /** Any block in this tag switches the cannon off within {@code disableRadius} blocks of it (empty by default: for map makers and servers). */
    public static final TagKey<Block> DISABLES_CANNON = TagKey.of(RegistryKeys.BLOCK, ChainCannon.id("disables_cannon"));
    /**
     * The protection tag: near any of these blocks the cannon does not fire, no chain can be placed and none can be grabbed. Contains
     * {@code #chaincannon:disables_cannon}, so data packs written for 1.0 keep working.
     */
    public static final TagKey<Block> NO_USE = TagKey.of(RegistryKeys.BLOCK, ChainCannon.id("no_use"));
    /** Items that cut a persistent chain (shears and the vanilla tools by default). */
    public static final TagKey<Item> CHAIN_CUTTERS = TagKey.of(RegistryKeys.ITEM, ChainCannon.id("chain_cutters"));

    /** Blocks nobody is pulled up onto or next to (fire, magma, cactus, berry bushes, powder snow...); lava and other liquids never count. */
    public static final TagKey<Block> MANTLE_HAZARDS = TagKey.of(RegistryKeys.BLOCK, ChainCannon.id("mantle_hazards"));

    private ModTags() {
    }
}
