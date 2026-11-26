package com.chaincannon.item;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.List;

/** Ammunition for the chain cannon: given back when the chain is released or reeled in, lost when the chain snaps. */
public class GrapplingHookItem extends Item {
    public GrapplingHookItem(Settings settings) {
        super(settings);
    }

    @Override
    public void appendTooltip(ItemStack stack, TooltipContext context, List<Text> tooltip, TooltipType type) {
        tooltip.add(Text.translatable("item.chaincannon.grappling_hook.tooltip").formatted(Formatting.GRAY));
    }
}
