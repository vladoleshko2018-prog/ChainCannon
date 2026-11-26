package com.chaincannon.client;

import com.chaincannon.ChainCannon;
import com.chaincannon.client.particle.SparkParticle;
import com.chaincannon.client.render.GrappleHookRenderer;
import com.chaincannon.client.render.ItemIcons;
import com.chaincannon.config.CannonConfig;
import com.chaincannon.entity.HookIndex;
import com.chaincannon.client.sound.ChainSoundPlayer;
import com.chaincannon.entity.GrappleHookEntity;
import com.chaincannon.entity.HookState;
import com.chaincannon.item.CannonMode;
import com.chaincannon.line.ChainLines;
import com.chaincannon.registry.ModComponents;
import com.chaincannon.sound.ChainSound;
import com.chaincannon.sound.ChainSounds;
import net.minecraft.entity.Entity;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import com.chaincannon.line.LineData;
import com.chaincannon.net.ConfigSyncPayload;
import com.chaincannon.net.LinePayloads;
import com.chaincannon.registry.ModTags;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.TypedActionResult;
import com.chaincannon.registry.ModEntities;
import com.chaincannon.registry.ModItems;
import com.chaincannon.registry.ModParticles;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.particle.v1.ParticleFactoryRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.item.ModelPredicateProviderRegistry;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.MathHelper;

/** Client entry point: renderer, particles, model predicates (empty muzzle, recoil), keys, climbing input, HUD and tooltips. */
public class ChainCannonClient implements ClientModInitializer {
    /** Recoil lasts this many ticks after a shot (read from the item cooldown). */
    private static final float RECOIL_TICKS = 6.0f;

    @Override
    public void onInitializeClient() {
        EntityRendererRegistry.register(ModEntities.GRAPPLE_HOOK, GrappleHookRenderer::new);
        ParticleFactoryRegistry.getInstance().register(ModParticles.SPARK, SparkParticle.Factory::new);
        ModelLoadingPlugin.register(context -> context.addModels(ItemIcons.CANNON_ICON, ItemIcons.HOOK_ICON));

        // "empty": no hook sits in the muzzle (one is out on the chain, or there is none to load). "recoil": 1 at the shot, falling to 0.
        ModelPredicateProviderRegistry.register(ModItems.CHAIN_CANNON, ChainCannon.id("empty"), (stack, world, entity, seed) -> empty(entity) ? 1.0f : 0.0f);
        ModelPredicateProviderRegistry.register(ModItems.CHAIN_CANNON, ChainCannon.id("recoil"), (stack, world, entity, seed) -> recoil(stack, entity));

        ModKeys.init();
        ClientTickEvents.END_CLIENT_TICK.register(ClientChains::tick);
        HudRenderCallback.EVENT.register(ChainHud::draw);
        HudRenderCallback.EVENT.register((context, counter) -> KeyHints.draw(context));
        ItemTooltipCallback.EVENT.register(ChainHud::tooltip);

        ClientPlayNetworking.registerGlobalReceiver(ConfigSyncPayload.ID, (payload, context) -> CannonConfig.set(payload.applyTo(CannonConfig.get())));
        ClientPlayNetworking.registerGlobalReceiver(LinePayloads.Lines.ID, (payload, context) -> ClientLines.onLines(payload));
        ClientPlayNetworking.registerGlobalReceiver(LinePayloads.Removed.ID, (payload, context) -> ClientLines.onRemoved(payload));
        ClientPlayNetworking.registerGlobalReceiver(LinePayloads.Pending.ID, (payload, context) -> ClientLines.onPending(payload));
        ClientPlayNetworking.registerGlobalReceiver(LinePayloads.Rider.ID, (payload, context) -> ClientLines.onRider(payload));
        ClientPlayNetworking.registerGlobalReceiver(LinePayloads.Mantle.ID, (payload, context) -> ClientMantle.onPayload(payload));
        WorldRenderEvents.AFTER_ENTITIES.register(ClientLines::render);
        WorldRenderEvents.AFTER_ENTITIES.register(AnchorPreview::render);
        ClientPlayNetworking.registerGlobalReceiver(ChainSounds.Play.ID,
                (payload, context) -> ChainSoundPlayer.play(ChainSound.byId(payload.sound()), payload.pos(), -1, payload.volume(), 1.0f));
        ChainSounds.setBridge(new ChainSounds.ClientBridge() {
            @Override
            public void localFire(PlayerEntity player, Hand hand) {
                if (player instanceof ClientPlayerEntity local && predictsShot(local)) {
                    ChainSoundPlayer.play(ChainSound.CANNON_FIRE, com.chaincannon.chain.ChainManager.muzzle(local, hand), local.getId(), 1.0f, 1.0f);
                    hintOnce(local);
                }
            }

            @Override
            public void hookState(GrappleHookEntity hook, HookState state) {
                Entity owner = hook.getOwner();
                int source = owner == null ? -1 : owner.getId();
                switch (state) {
                    case ATTACHED -> {
                        ChainSound impact = ChainSound.IMPACT_GENERIC;
                        if (!hook.hasTargetEntity()) {
                            BlockPos pos = BlockPos.ofFloored(hook.getPos().subtract(Vec3d.of(hook.getFace().getVector()).multiply(0.3)));
                            impact = ChainSound.impactFor(hook.getWorld().getBlockState(pos));
                        }
                        ChainSoundPlayer.play(impact, hook.getPos(), source, 1.0f, 1.0f);
                    }
                    case RETRACTING -> {
                        if (hook.wasAttached()) {
                            ChainSoundPlayer.play(ChainSound.RELEASE, hook.getPos(), source, 0.7f, 1.0f);
                        }
                    }
                    case BROKEN -> ChainSoundPlayer.play(ChainSound.SNAP, hook.getPos(), source, 1.0f, 1.0f);
                    default -> {
                    }
                }
            }
        });

        // Right-click with shears or a tool on a chain line cuts it; right-click near a chain line grabs it (when the grab key is unbound).
        UseItemCallback.EVENT.register((player, world, hand) -> {
            ItemStack stack = player.getStackInHand(hand);
            if (world.isClient && player instanceof ClientPlayerEntity local && intercept(local, hand)) {
                return TypedActionResult.fail(stack);
            }
            return TypedActionResult.pass(stack);
        });
        UseBlockCallback.EVENT.register((player, world, hand, hit) -> {
            if (world.isClient && player instanceof ClientPlayerEntity local && intercept(local, hand)) {
                return ActionResult.FAIL;
            }
            return ActionResult.PASS;
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            client.execute(() -> {
                ClientChains.reset();
                ClientLines.clear();
                ClientMantle.clear();
                ChainSoundPlayer.stopAll();
                HookIndex.clear();
                CannonConfig.load();                                 // back to the local values after a server's
            });
        });
    }

    /** Whether the server will most likely fire this click (so the shooter hears it at once): the same checks the server makes. */
    private static boolean predictsShot(ClientPlayerEntity player) {
        ItemStack cannon = player.getMainHandStack().isOf(ModItems.CHAIN_CANNON) ? player.getMainHandStack() : player.getOffHandStack();
        if (!cannon.isOf(ModItems.CHAIN_CANNON) || !HookIndex.of(player).isEmpty()) {
            return false;
        }
        boolean creative = player.getAbilities().creativeMode;
        int hooks = player.getInventory().count(ModItems.GRAPPLING_HOOK);
        if (ModComponents.mode(cannon) == CannonMode.GRAPPLE) {
            return ClientLines.ride(player) == null && !player.getAbilities().flying && (creative || hooks > 0);
        }
        return creative || hooks >= CannonConfig.get().ammoPerLine;
    }

    /** The first shot ever on this computer: a one-time hint about grabbing chain lines. */
    private static void hintOnce(ClientPlayerEntity player) {
        java.nio.file.Path marker = net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("chaincannon-hint-shown");
        if (java.nio.file.Files.exists(marker)) {
            return;
        }
        player.sendMessage(Text.translatable("hint.chaincannon.first_shot").formatted(Formatting.YELLOW), false);
        try {
            java.nio.file.Files.writeString(marker, "The Chain Cannon hint has been shown; delete this file to see it again.\n");
        } catch (java.io.IOException ignored) {
            // the hint shows again next time: harmless
        }
    }

    /** True if this use is taken over: cutting the chain line under the crosshair, or grabbing/holding one in reach. */
    private static boolean intercept(ClientPlayerEntity player, Hand hand) {
        ItemStack stack = player.getStackInHand(hand);
        if (stack.isIn(ModTags.CHAIN_CUTTERS)) {
            LineData line = ClientLines.targeted(player, ChainLines.CUT_REACH);
            if (line != null) {
                if (ClientPlayNetworking.canSend(LinePayloads.Cut.ID)) {
                    ClientPlayNetworking.send(new LinePayloads.Cut(line.id()));
                }
                player.swingHand(hand);
                return true;
            }
        }
        return ClientLines.useKeyGrabs(player) || ClientMantle.of(player) != null || ClientChains.useHeldFromChain(MinecraftClient.getInstance());
    }

    private static boolean empty(LivingEntity entity) {
        if (!(entity instanceof PlayerEntity player)) {
            return false;
        }
        if (!HookIndex.of(player).isEmpty()) {
            return true;
        }
        if (player.getAbilities().creativeMode) {
            return false;
        }
        for (int i = 0; i < player.getInventory().size(); i++) {
            if (player.getInventory().getStack(i).isOf(ModItems.GRAPPLING_HOOK)) {
                return false;
            }
        }
        return true;
    }

    private static float recoil(ItemStack stack, LivingEntity entity) {
        if (!(entity instanceof PlayerEntity player)) {
            return 0.0f;
        }
        float tickDelta = MinecraftClient.getInstance().getRenderTickCounter().getTickDelta(true);
        float left = player.getItemCooldownManager().getCooldownProgress(stack.getItem(), tickDelta);
        if (left <= 0.0f) {
            return 0.0f;
        }
        float elapsed = (1.0f - left) * CannonConfig.get().cooldownTicks;
        return MathHelper.clamp(1.0f - elapsed / RECOIL_TICKS, 0.0f, 1.0f);
    }
}
