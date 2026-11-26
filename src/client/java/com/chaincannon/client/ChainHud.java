package com.chaincannon.client;

import com.chaincannon.config.CannonConfig;
import com.chaincannon.entity.GrappleHookEntity;
import com.chaincannon.entity.HookIndex;
import com.chaincannon.entity.HookState;
import com.chaincannon.item.ChainCannonItem;
import com.chaincannon.registry.ModComponents;
import com.chaincannon.registry.ModItems;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.Vec3d;

import java.util.List;
import java.util.Locale;

/** The HUD read-out (chain length next to the crosshair) and the long tooltips behind the details key. */
public final class ChainHud {
    private ChainHud() {
    }

    /**
     * Next to the crosshair: the hook's chain length while one is out; the cannon's mode and range while one is held; the distance from a
     * pending first anchor; grip stamina while hanging on a chain line (when enabled).
     */
    public static void draw(DrawContext context, RenderTickCounter counter) {
        MinecraftClient client = MinecraftClient.getInstance();
        CannonConfig config = CannonConfig.get();
        if (!config.showHud || client.player == null || client.options.hudHidden) {
            return;
        }
        int x = context.getScaledWindowWidth() / 2 + 9;
        int y = context.getScaledWindowHeight() / 2 + 5;
        List<GrappleHookEntity> hooks = HookIndex.of(client.player);
        if (!hooks.isEmpty() && hooks.get(hooks.size() - 1).getState() != HookState.BROKEN) {
            GrappleHookEntity hook = hooks.get(hooks.size() - 1);
            float length = hook.getLerpedLength(counter.getTickDelta(false));
            line(context, client, Text.translatable("hud.chaincannon.length", String.format(Locale.ROOT, "%.1f", length),
                    ChainCannonItem.format(heldRange(client))), hook.getState() == HookState.ATTACHED ? 0xFFE0E0E0 : 0xFF909090, x, y);
            y += 8;
        }
        ItemStack cannon = held(client);
        if (!cannon.isEmpty()) {
            Text mode = Text.translatable(ModComponents.mode(cannon).translationKey());
            line(context, client, Text.translatable("hud.chaincannon.mode", mode, ChainCannonItem.format(ModComponents.range(cannon))), 0xFFB8D8E0, x, y);
            y += 8;
            Vec3d pending = ClientLines.pendingAnchor();
            if (pending != null) {
                line(context, client, Text.translatable("hud.chaincannon.pending", String.format(Locale.ROOT, "%.1f", pending.distanceTo(client.player.getEyePos()))),
                        0xFFE0C070, x, y);
                y += 8;
            }
        }
        if (config.speedHud && ClientLines.ride(client.player) != null) {
            line(context, client, Text.translatable("hud.chaincannon.speed", String.format(Locale.ROOT, "%.1f", ClientChains.rideSpeed(client.player))),
                    ClientChains.speedFx(1.0f) > 0.5f ? 0xFFE0A030 : 0xFFE0E0E0, x, y);
            y += 8;
        }
        if (config.gripStamina && ClientLines.ride(client.player) != null) {
            int w = 30;
            int filled = Math.round(w * ClientChains.stamina());
            context.fill(x, y + 1, x + w, y + 3, 0x80000000);
            context.fill(x, y + 1, x + filled, y + 3, ClientChains.stamina() < 0.25f ? 0xFFE05030 : 0xFFE0E0E0);
        }
    }

    private static void line(DrawContext context, MinecraftClient client, Text text, int color, int x, int y) {
        context.getMatrices().push();
        context.getMatrices().translate(x, y, 0.0f);
        context.getMatrices().scale(0.75f, 0.75f, 1.0f);
        context.drawTextWithShadow(client.textRenderer, text, 0, 0, color);
        context.getMatrices().pop();
    }

    private static ItemStack held(MinecraftClient client) {
        if (client.player.getMainHandStack().isOf(ModItems.CHAIN_CANNON)) {
            return client.player.getMainHandStack();
        }
        return client.player.getOffHandStack().isOf(ModItems.CHAIN_CANNON) ? client.player.getOffHandStack() : ItemStack.EMPTY;
    }

    private static double heldRange(MinecraftClient client) {
        ItemStack cannon = held(client);
        return cannon.isEmpty() ? CannonConfig.get().maxLength : ModComponents.range(cannon);
    }

    public static void tooltip(ItemStack stack, Item.TooltipContext context, net.minecraft.item.tooltip.TooltipType type, List<Text> lines) {
        String item = stack.isOf(ModItems.CHAIN_CANNON) ? "chain_cannon" : stack.isOf(ModItems.GRAPPLING_HOOK) ? "grappling_hook"
                : stack.isOf(ModItems.CHAIN_EXTENDER) ? "chain_extender" : null;
        if (item == null) {
            return;
        }
        if (!ModKeys.detailsDown()) {
            lines.add(Text.translatable("tooltip.chaincannon.hold_for_details", ModKeys.DETAILS.getBoundKeyLocalizedText()).formatted(Formatting.DARK_GRAY));
            return;
        }
        CannonConfig config = CannonConfig.get();
        if (item.equals("chain_extender")) {
            lines.add(Text.translatable("tooltip.chaincannon.chain_extender.details.1", ChainCannonItem.format(config.extenderBlocks)).formatted(Formatting.GRAY));
            lines.add(Text.translatable("tooltip.chaincannon.chain_extender.details.2", config.maxExtenderLevel).formatted(Formatting.GRAY));
            return;
        }
        if (item.equals("chain_cannon")) {
            lines.add(Text.translatable("tooltip.chaincannon.chain_cannon.range", ChainCannonItem.format(ModComponents.range(stack)),
                    Math.min(ModComponents.level(stack), config.maxExtenderLevel), config.maxExtenderLevel).formatted(Formatting.YELLOW));
        }
        int count = item.equals("chain_cannon") ? 4 : 2;
        for (int i = 1; i <= count; i++) {
            lines.add(Text.translatable("tooltip.chaincannon." + item + ".details." + i,
                    item.equals("chain_cannon") ? ChainCannonItem.format(ModComponents.range(stack)) : "").formatted(Formatting.GRAY));
        }
    }
}
