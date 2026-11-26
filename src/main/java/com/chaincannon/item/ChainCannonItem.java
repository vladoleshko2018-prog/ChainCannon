package com.chaincannon.item;

import com.chaincannon.chain.ChainManager;
import com.chaincannon.config.CannonConfig;
import com.chaincannon.registry.ModComponents;
import com.chaincannon.registry.ModItems;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.TypedActionResult;
import net.minecraft.world.World;

import java.util.List;
import java.util.Locale;

/**
 * The chain cannon. Use fires (or, with a chain out, reels in); sneak + use switches between grapple and chain line mode; use with a chain
 * extender in the off hand builds the extender in. The work happens on the server; the client only plays the recoil (model overrides driven by
 * the item cooldown).
 */
public class ChainCannonItem extends Item {
    public ChainCannonItem(Settings settings) {
        super(settings);
    }

    @Override
    public TypedActionResult<ItemStack> use(World world, PlayerEntity user, Hand hand) {
        ItemStack stack = user.getStackInHand(hand);
        if (world.isClient) {
            if (!user.isSneaking() && !user.getOffHandStack().isOf(ModItems.CHAIN_EXTENDER)) {
                com.chaincannon.sound.ChainSounds.bridge().localFire(user, hand);   // the shooter hears it at once; the server tells the others
            }
            return TypedActionResult.consume(stack);           // the server decides; no arm swing for a cannon
        }
        ServerPlayerEntity player = (ServerPlayerEntity) user;
        if (hand == Hand.MAIN_HAND && user.getOffHandStack().isOf(ModItems.CHAIN_EXTENDER)) {
            return installExtender(player, stack) ? TypedActionResult.consume(stack) : TypedActionResult.fail(stack);
        }
        if (user.isSneaking()) {
            ChainManager.switchMode(player, hand);
            return TypedActionResult.consume(stack);
        }
        ChainManager.FireResult result = ChainManager.fire(player, hand);
        return result.consumesClick() ? TypedActionResult.consume(stack) : TypedActionResult.fail(stack);
    }

    /** Builds the off-hand chain extender into the cannon: one level more range, up to {@code maxExtenderLevel}. */
    public static boolean installExtender(ServerPlayerEntity player, ItemStack cannon) {
        int level = ModComponents.level(cannon);
        CannonConfig config = CannonConfig.get();
        if (level >= config.maxExtenderLevel || ModComponents.range(cannon) >= config.rangeHardCap) {
            player.sendMessage(Text.translatable("message.chaincannon.extender_full"), true);
            return false;
        }
        cannon.set(ModComponents.RANGE_LEVEL, level + 1);
        if (!player.getAbilities().creativeMode) {
            player.getOffHandStack().decrement(1);
        }
        player.getWorld().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.BLOCK_SMITHING_TABLE_USE, SoundCategory.PLAYERS, 0.8f, 1.2f);
        player.sendMessage(Text.translatable("message.chaincannon.extender_added", level + 1, format(ModComponents.range(cannon))), true);
        return true;
    }

    @Override
    public void appendTooltip(ItemStack stack, TooltipContext context, List<Text> tooltip, TooltipType type) {
        tooltip.add(Text.translatable("item.chaincannon.chain_cannon.tooltip").formatted(Formatting.GRAY));
        tooltip.add(Text.translatable("tooltip.chaincannon.mode", Text.translatable(ModComponents.mode(stack).translationKey())).formatted(Formatting.DARK_AQUA));
    }

    public static String format(double blocks) {
        return String.format(Locale.ROOT, "%.0f", blocks);
    }

    @Override
    public int getEnchantability() {
        return 10;
    }

    @Override
    public boolean canRepair(ItemStack stack, ItemStack ingredient) {
        return ingredient.isOf(Items.IRON_INGOT);
    }
}
