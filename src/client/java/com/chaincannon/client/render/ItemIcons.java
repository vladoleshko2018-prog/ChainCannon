package com.chaincannon.client.render;

import com.chaincannon.ChainCannon;
import com.chaincannon.registry.ModItems;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.render.model.json.ModelTransformationMode;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Identifier;

/** The flat inventory icons of the two items (loaded as extra models, see ChainCannonClient). */
public final class ItemIcons {
    public static final Identifier CANNON_ICON = ChainCannon.id("item/chain_cannon_icon");
    public static final Identifier HOOK_ICON = ChainCannon.id("item/grappling_hook_icon");

    private ItemIcons() {
    }

    public static BakedModel swap(ItemStack stack, ModelTransformationMode mode, BakedModel model) {
        if (mode != ModelTransformationMode.GUI && mode != ModelTransformationMode.GROUND && mode != ModelTransformationMode.FIXED) {
            return model;
        }
        Identifier icon = stack.isOf(ModItems.CHAIN_CANNON) ? CANNON_ICON : stack.isOf(ModItems.GRAPPLING_HOOK) ? HOOK_ICON : null;
        if (icon == null) {
            return model;
        }
        BakedModel flat = MinecraftClient.getInstance().getBakedModelManager().getModel(icon);
        return flat == null ? model : flat;
    }
}
