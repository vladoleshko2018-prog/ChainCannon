package com.chaincannon.item;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.List;

/** A spool of extra chain. Held in the off hand while using the cannon, it is built into the cannon: +{@code extenderBlocks} range per level. */
public class ChainExtenderItem extends Item {
    public ChainExtenderItem(Settings settings) {
        super(settings);
    }

    @Override
    public void appendTooltip(ItemStack stack, TooltipContext context, List<Text> tooltip, TooltipType type) {
        tooltip.add(Text.translatable("item.chaincannon.chain_extender.tooltip").formatted(Formatting.GRAY));
    }
}
