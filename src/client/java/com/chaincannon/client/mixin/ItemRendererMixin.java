package com.chaincannon.client.mixin;

import com.chaincannon.client.render.ItemIcons;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.item.ItemRenderer;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.render.model.json.ModelTransformationMode;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Like vanilla's trident and spyglass: the 3D cannon and hook models are used in the hand and on the hook entity, the flat 16x16 icons in the
 * inventory, on the ground and in item frames.
 */
@Mixin(ItemRenderer.class)
abstract class ItemRendererMixin {
    @ModifyVariable(method = "renderItem(Lnet/minecraft/item/ItemStack;Lnet/minecraft/client/render/model/json/ModelTransformationMode;ZLnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;IILnet/minecraft/client/render/model/BakedModel;)V",
            at = @At("HEAD"), argsOnly = true)
    private BakedModel chaincannon$flatIcon(BakedModel model, ItemStack stack, ModelTransformationMode mode, boolean leftHanded, MatrixStack matrices,
                                            VertexConsumerProvider providers, int light, int overlay) {
        return ItemIcons.swap(stack, mode, model);
    }
}
