package com.chaincannon.gametest;

import com.chaincannon.ChainCannon;
import org.jetbrains.annotations.Nullable;
import com.chaincannon.config.CannonConfig;
import com.chaincannon.chain.ChainManager;
import com.chaincannon.item.CannonMode;
import com.chaincannon.line.ChainLine;
import com.chaincannon.line.ChainLineState;
import com.chaincannon.line.ChainLines;
import com.chaincannon.registry.ModComponents;
import com.chaincannon.registry.ModGameRules;
import com.chaincannon.registry.ModItems;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.advancement.AdvancementEntry;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.gui.screen.advancement.AdvancementsScreen;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.network.ClientAdvancementManager;
import net.minecraft.network.message.ChatVisibility;
import net.minecraft.client.option.Perspective;
import net.minecraft.client.tutorial.TutorialStep;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.resource.DataConfiguration;
import net.minecraft.screen.CraftingScreenHandler;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.ScreenHandlerContext;
import net.minecraft.screen.SimpleNamedScreenHandlerFactory;
import net.minecraft.server.integrated.IntegratedServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.Util;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Difficulty;
import net.minecraft.world.GameMode;
import net.minecraft.world.GameRules;
import net.minecraft.world.gen.GeneratorOptions;
import net.minecraft.world.gen.WorldPresets;
import net.minecraft.world.gen.feature.TreeConfiguredFeatures;
import net.minecraft.world.level.LevelInfo;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * {@code ./gradlew runListing}: the screenshots and GIF frames for the Modrinth / CurseForge pages (release/screenshots-checklist.md). A real
 * client at 1920x1080, GUI scale 2, builds a scene in a flat world (two grassy stone cliffs with trees, a spire with a steep chain down to a
 * post) and plays a script: a grapple pull, the gamerule refusal, placing a chain line across the gap with its ghost preview, climbing it,
 * sunset hero shots, a slide, the three recipes, the extender tooltip and read-out, a mode switch, the advancements. Screenshots go to
 * build/listing/screenshots/, GIF frames to build/listing/frames/&lt;name&gt;/ (tools/FramesToGif.java turns them into GIFs).
 * Only active with -Dchaincannon.listing=true; part of the gametest source set, never shipped.
 */
public class ListingShots implements ClientModInitializer {
    private static final String WORLD = "chaincannon-listing";
    /** Cliff A (west, higher) and cliff B (east, lower): x ranges, the top grass layer's y. */
    private static final int A_X0 = -16, A_X1 = -7, A_TOP = -48;
    private static final int B_X0 = 9, B_X1 = 18, B_TOP = -51;
    private static final int CLIFF_Z0 = -7, CLIFF_Z1 = 7;
    /** The blocks the gap chain hangs from, on the cliffs' inner faces. */
    private static final BlockPos GAP_A = new BlockPos(A_X1, -50, 0);
    private static final BlockPos GAP_B = new BlockPos(B_X0, -53, 0);
    /** The steep slide chain: from the top of a spire on cliff A down to a post on the ground far to the west. */
    private static final BlockPos SPIRE = new BlockPos(-14, -45, 0);
    private static final BlockPos FOOT = new BlockPos(-42, -59, 0);
    private static final BlockPos TABLE = new BlockPos(3, -60, 12);

    private final TreeMap<Integer, Consumer<MinecraftClient>> script = new TreeMap<>();
    private boolean started;
    private int tick = -1;
    private float bodyTurn;
    private String recording;
    private int frame;
    private int every = 1;
    /** A smooth turn of the view: from (yaw, pitch) to (yaw, pitch) over ticks, starting at tick. */
    private float[] turn;
    private int turnStart;
    private int turnTicks;

    @Override
    public void onInitializeClient() {
        if (!Boolean.getBoolean("chaincannon.listing")) {
            return;
        }
        buildScript();
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }

    private void tick(MinecraftClient client) {
        client.options.pauseOnLostFocus = false;
        if (!this.started && client.currentScreen instanceof AccessibilityOnboardingScreen) {
            client.options.onboardAccessibility = false;
            client.options.write();
            client.setScreen(new TitleScreen());
            return;
        }
        if (!this.started && client.currentScreen instanceof TitleScreen) {
            this.started = true;
            client.options.getGuiScale().setValue(2);
            client.options.getViewDistance().setValue(12);
            client.options.getFov().setValue(70);
            client.options.tutorialStep = TutorialStep.NONE;
            client.options.getChatVisibility().setValue(ChatVisibility.HIDDEN);
            client.onResolutionChanged();
            createWorld(client);
            return;
        }
        if (client.player == null || client.world == null || client.getServer() == null) {
            return;
        }
        this.tick++;
        if (this.bodyTurn != 0.0f) {
            client.player.bodyYaw = client.player.getYaw() + this.bodyTurn;
            client.player.prevBodyYaw = client.player.bodyYaw;
        }
        if (this.turn != null) {
            float f = MathHelper.clamp((this.tick - this.turnStart) / (float) this.turnTicks, 0.0f, 1.0f);
            float e = f * f * (3.0f - 2.0f * f);
            client.player.setYaw(MathHelper.lerp(e, this.turn[0], this.turn[2]));
            client.player.setPitch(MathHelper.lerp(e, this.turn[1], this.turn[3]));
            if (f >= 1.0f) {
                this.turn = null;
            }
        }
        client.getToastManager().clear();                                    // no tutorial, recipe or advancement toasts in the shots
        Consumer<MinecraftClient> step = this.script.get(this.tick);
        if (step != null) {
            step.accept(client);
        }
        watchMantle(client);
        if (this.recording != null && this.tick % this.every == 0) {
            frame(client);
        }
    }

    // ================================================================ the script

    private int at;

    private void beat(int delay, Consumer<MinecraftClient> action) {
        this.at += delay;
        this.script.merge(this.at, action, Consumer::andThen);
    }

    private void onServer(int delay, BiConsumer<IntegratedServer, ServerPlayerEntity> action) {
        beat(delay, c -> c.getServer().execute(() -> action.accept(c.getServer(), player(c))));
    }

    private void buildScript() {
        this.at = 40;
        onServer(0, ListingShots::setUp);
        beat(100, c -> ChainCannon.LOGGER.info("[listing] scene built"));          // trees, chunks and lighting settle

        // ---- 1: grapple pull (GIF + stills): fire at the top of cliff A from the ground, be reeled up and pull up over the edge
        beat(0, c -> {
            CannonConfig.get().keyHints = false;                       // hints only in their own shot
            try {
                Files.deleteIfExists(c.runDirectory.toPath().resolve("config").resolve("chaincannon-hints.txt"));
            } catch (IOException ignored) {
                // the hint shot may then miss its hint
            }
        });
        Vec3d hookTarget = new Vec3d(A_X1 + 1.02, A_TOP - 0.6, -3.5);
        onServer(0, (s, p) -> {
            p.networkHandler.requestTeleport(1.5, -60.0, -3.5, 90.0f, 0.0f);
            p.getItemCooldownManager().remove(ModItems.CHAIN_CANNON);
        });
        beat(6, c -> {
            look(c, 90.0f, -10.0f, Perspective.THIRD_PERSON_BACK, true);
            aimAt(c, hookTarget);
            record("grapple", 1);
        });
        onServer(10, (s, p) -> ChainManager.fire(p, Hand.MAIN_HAND));
        beat(2, c -> turnTo(c, c.player.getYaw(), -18.0f, 10));
        beat(8, c -> {
            shot(c, "01_grapple_pull");
            shotWhenMantling("01_grapple_mantle", 0.5f);
        });
        beat(63, c -> stopRecording());

        // ---- 7: the gamerule switches cannons off (the only shot with chat)
        onServer(10, (s, p) -> p.networkHandler.requestTeleport(0.5, -60.0, -9.5, 60.0f, -12.0f));
        beat(6, c -> {
            look(c, 60.0f, -12.0f, Perspective.FIRST_PERSON, false);
            c.inGameHud.getChatHud().clear(false);
            c.options.getChatVisibility().setValue(ChatVisibility.FULL);
        });
        beat(4, c -> c.player.networkHandler.sendChatCommand("gamerule chainCannonEnabled false"));
        onServer(8, (s, p) -> {
            p.getItemCooldownManager().remove(ModItems.CHAIN_CANNON);
            ChainManager.fire(p, Hand.MAIN_HAND);
        });
        beat(12, c -> shot(c, "07_gamerule_off"));
        onServer(4, (s, p) -> s.getGameRules().get(ModGameRules.CHAIN_CANNON_ENABLED).set(true, s));
        beat(2, c -> c.options.getChatVisibility().setValue(ChatVisibility.HIDDEN));

        // ---- 2: placing the chain line across the gap: anchor A, the ghost line following the crosshair, anchor B (GIF + still)
        onServer(20, (s, p) -> {
            p.getMainHandStack().set(ModComponents.FIRE_MODE, CannonMode.CHAIN_LINE);
            p.getItemCooldownManager().remove(ModItems.CHAIN_CANNON);
            p.networkHandler.requestTeleport(1.0, -60.0, 9.5, 180.0f, 0.0f);
        });
        beat(6, c -> {
            look(c, 180.0f, 0.0f, Perspective.FIRST_PERSON, false);
            aimAt(c, GAP_FACE_A);
            record("chain_line", 1);
        });
        onServer(8, (s, p) -> ChainManager.fire(p, Hand.MAIN_HAND));
        beat(18, c -> turnTo(c, GAP_FACE_B, 46));
        beat(24, c -> shot(c, "02_ghost_preview"));
        onServer(24, (s, p) -> {
            p.getItemCooldownManager().remove(ModItems.CHAIN_CANNON);
            ChainManager.fire(p, Hand.MAIN_HAND);
        });
        beat(30, c -> stopRecording());
        onServer(2, ListingShots::ensureGapChain);
        beat(4, c -> look(c, 200.0f, -16.0f, Perspective.FIRST_PERSON, true));
        beat(4, c -> shot(c, "02_chain_line_made"));
        onServer(2, (s, p) -> p.getMainHandStack().set(ModComponents.FIRE_MODE, CannonMode.GRAPPLE));

        // ---- 3: hand over hand along the gap chain: third person from behind and to the side, then first person
        grabGap(-3.5, -90.0f);
        beat(2, c -> {
            look(c, -45.0f, 16.0f, Perspective.THIRD_PERSON_BACK, true);
            record("climb_third_person", 1);
            c.options.forwardKey.setPressed(true);
        });
        beat(26, c -> shot(c, "03_climb_third_person"));
        beat(34, c -> {
            stopRecording();
            c.options.forwardKey.setPressed(false);
        });
        grabGap(-3.5, -90.0f);
        beat(2, c -> {
            look(c, -62.0f, -20.0f, Perspective.FIRST_PERSON, false);
            record("climb_first_person", 1);
            c.options.forwardKey.setPressed(true);
        });
        beat(22, c -> shot(c, "03_climb_first_person"));
        beat(28, c -> {
            stopRecording();
            c.options.forwardKey.setPressed(false);
        });

        // ---- 12: the one-time key hint, the first time a chain is grabbed with hints on
        beat(2, c -> CannonConfig.get().keyHints = true);
        grabGap(0.5, -90.0f);
        beat(2, c -> look(c, -90.0f, -8.0f, Perspective.FIRST_PERSON, false));
        beat(8, c -> shot(c, "12_key_hint_climb"));
        beat(2, c -> CannonConfig.get().keyHints = false);

        // ---- hero shots at sunset, hanging in the middle of the gap
        grabGap(0.5, 90.0f);
        onServer(0, (s, p) -> p.getServerWorld().setTimeOfDay(12550));
        beat(30, c -> look(c, 120.0f, 10.0f, Perspective.THIRD_PERSON_BACK, true));
        beat(6, c -> shot(c, "00_hero_sunset_back"));
        beat(4, c -> look(c, -45.0f, 16.0f, Perspective.THIRD_PERSON_BACK, true));
        beat(6, c -> shot(c, "00_hero_sunset_three_quarter"));
        beat(2, c -> c.options.useKey.setPressed(false));
        onServer(2, (s, p) -> {
            p.networkHandler.requestTeleport(0.5, -60.0, 9.5, 180.0f, 0.0f);
            p.getServerWorld().setTimeOfDay(DAY);
        });

        // ---- 4: the slide down the steep chain from the spire (first person GIF + still)
        beat(20, c -> {
        });
        grab(SLIDE_TOP, SLIDE_FOOT, -17.5, 90.0f);
        beat(2, c -> {
            look(c, 90.0f, 20.0f, Perspective.FIRST_PERSON, false);
            record("slide", 1);
            c.options.sneakKey.setPressed(true);
            c.options.backKey.setPressed(true);
        });
        beat(34, c -> shot(c, "04_slide"));
        beat(46, c -> {
            stopRecording();
            c.options.sneakKey.setPressed(false);
            c.options.backKey.setPressed(false);
            c.options.useKey.setPressed(false);
        });

        // ---- 13: pulling up over the edge at the top of a chain (third person, then first person; GIFs + stills mid pull-up)
        onServer(10, ListingShots::mantleChain);
        grabLater(() -> new Vec3d[]{mantleA, mantleB}, ends -> ends[0].x + 0.45 * (ends[1].x - ends[0].x), -90.0f);
        beat(2, c -> {
            look(c, -55.0f, 16.0f, Perspective.THIRD_PERSON_BACK, true);
            c.options.forwardKey.setPressed(true);
            shotWhenMantling("13_mantle_third_person", 0.45f);
        });
        beat(30, c -> record("mantle_third_person", 1));
        beat(60, c -> {
            stopRecording();
            c.options.forwardKey.setPressed(false);
        });
        beat(2, c -> c.options.useKey.setPressed(false));
        onServer(2, (s, p) -> p.networkHandler.requestTeleport(3.5, -60.0, 9.5, -90.0f, 0.0f));   // a reset on open ground between the two takes
        beat(20, c -> {
        });
        grabLater(() -> new Vec3d[]{mantleA, mantleB}, ends -> ends[0].x + 0.45 * (ends[1].x - ends[0].x), -90.0f);
        beat(2, c -> {
            look(c, -90.0f, -14.0f, Perspective.FIRST_PERSON, false);
            c.options.forwardKey.setPressed(true);
            shotWhenMantling("13_mantle_first_person", 0.25f);
        });
        beat(30, c -> record("mantle_first_person", 1));
        beat(60, c -> {
            stopRecording();
            c.options.forwardKey.setPressed(false);
        });

        // ---- 14: the anchor preview in chain line mode: valid (snapped to the top edge), too far, unhookable
        onServer(10, (s, p) -> {
            p.getMainHandStack().set(ModComponents.FIRE_MODE, CannonMode.CHAIN_LINE);
            p.getServerWorld().setBlockState(BEDROCK, Blocks.BEDROCK.getDefaultState());
            p.networkHandler.requestTeleport(-2.5, -60.0, -5.5, -90.0f, 0.0f);
        });
        beat(8, c -> {
            look(c, -90.0f, 0.0f, Perspective.FIRST_PERSON, false);
            aimAt(c, new Vec3d(B_X0 + 0.02, topAt(c, B_X0, -5) + 0.6, -4.5));      // the cliff side just under its top
        });
        beat(4, c -> shot(c, "14_preview_valid"));
        beat(2, c -> look(c, 180.0f, -22.0f, Perspective.FIRST_PERSON, false));          // north, into open sky
        beat(4, c -> shot(c, "14_preview_too_far"));
        beat(2, c -> aimAt(c, Vec3d.ofCenter(BEDROCK).add(0.0, 0.3, 0.0)));
        beat(4, c -> shot(c, "14_preview_unhookable"));
        onServer(2, (s, p) -> {
            p.getServerWorld().setBlockState(BEDROCK, Blocks.AIR.getDefaultState());
            p.getMainHandStack().set(ModComponents.FIRE_MODE, CannonMode.GRAPPLE);
        });

        // ---- 8 and 9: the extender's range read-out next to the crosshair, and switching modes (action bar)
        onServer(20, (s, p) -> {
            p.getInventory().clear();
            ItemStack cannon = new ItemStack(ModItems.CHAIN_CANNON);
            cannon.set(ModComponents.RANGE_LEVEL, 3);
            p.getInventory().setStack(0, cannon);
            p.getInventory().setStack(1, new ItemStack(ModItems.GRAPPLING_HOOK, 16));
            p.getInventory().setStack(2, new ItemStack(ModItems.CHAIN_EXTENDER, 2));
            p.getInventory().selectedSlot = 0;
            p.networkHandler.requestTeleport(-2.5, -60.0, 14.5, 160.0f, -14.0f);
        });
        beat(8, c -> look(c, 160.0f, -14.0f, Perspective.FIRST_PERSON, false));
        beat(6, c -> shot(c, "08_extender_range_hud"));
        onServer(6, (s, p) -> ChainManager.switchMode(p, Hand.MAIN_HAND));
        beat(8, c -> shot(c, "09_mode_switch_chain_line"));
        onServer(30, (s, p) -> ChainManager.switchMode(p, Hand.MAIN_HAND));
        beat(8, c -> shot(c, "09_mode_switch_grapple"));

        // ---- 5: the three recipes in a crafting table (GUI scale 4 for the menu shots)
        beat(10, c -> guiScale(c, 4));
        onServer(4, (s, p) -> {
            p.getServerWorld().setBlockState(TABLE, Blocks.CRAFTING_TABLE.getDefaultState());
            p.networkHandler.requestTeleport(3.5, -60.0, 10.5, 0.0f, 30.0f);
        });
        beat(6, c -> look(c, 0.0f, 30.0f, Perspective.FIRST_PERSON, false));
        String[][] recipes = {{" CI", "NII", "P  "}, {"I I", " C ", " N "}, {"NIN", "ICI", "NIN"}};
        String[] names = {"05_recipe_chain_cannon", "05_recipe_grappling_hook", "05_recipe_chain_extender"};
        for (int i = 0; i < 3; i++) {
            String[] pattern = recipes[i];
            String name = names[i];
            onServer(4, (s, p) -> craft(p, pattern));
            beat(14, c -> shot(c, name));
            onServer(2, (s, p) -> {
                p.closeHandledScreen();                                     // the grid's items come back: take them away again
                for (int slot = 0; slot < p.getInventory().size(); slot++) {
                    ItemStack stack = p.getInventory().getStack(slot);
                    if (stack.isOf(Items.IRON_INGOT) || stack.isOf(Items.COPPER_INGOT) || stack.isOf(Items.CHAIN) || stack.isOf(Items.OAK_PLANKS)) {
                        p.getInventory().setStack(slot, ItemStack.EMPTY);
                    }
                }
            });
        }

        // ---- 8: the extender's tooltip in the inventory
        beat(10, c -> c.setScreen(new InventoryScreen(c.player)));
        beat(4, ListingShots::hoverExtender);
        beat(6, c -> shot(c, "08_extender_tooltip"));
        beat(2, c -> c.setScreen(null));

        // ---- 10: the advancements, in the Adventure tab, with the mouse on Zip Line
        onServer(10, (s, p) -> s.getCommandManager().executeWithPrefix(p.getCommandSource().withLevel(4).withSilent(),
                "advancement grant @s through chaincannon:long_slide"));
        beat(20, ListingShots::openAdvancements);
        beat(6, ListingShots::centreAdvancements);
        beat(4, ListingShots::centreAdvancements);
        beat(6, c -> shot(c, "10_advancements"));
        beat(4, c -> {
            c.setScreen(null);
            guiScale(c, 2);
        });
        beat(20, c -> {
            ChainCannon.LOGGER.info("[listing] done");
            c.scheduleStop();
        });
    }

    private static final Vec3d GAP_FACE_A = Vec3d.ofCenter(GAP_A).add(0.56, 0.0, 0.0);
    private static final Vec3d GAP_FACE_B = Vec3d.ofCenter(GAP_B).add(-0.56, 0.0, 0.0);
    private static final Vec3d SLIDE_TOP = Vec3d.ofCenter(SPIRE).add(-0.56, 0.0, 0.0);
    private static final Vec3d SLIDE_FOOT = Vec3d.ofCenter(FOOT).add(0.56, 0.0, 0.0);
    private static final long DAY = 7000L;

    private void grabGap(double x, float yaw) {
        grab(GAP_FACE_A, GAP_FACE_B, x, yaw);
    }

    /**
     * Lets go, stands the player on a stone block under the chain from a to b at x (hands just under the links), holds use to grab it,
     * then takes the block away. The chain sags 0.04 per block of span, as when it is fired.
     */
    private void grab(Vec3d a, Vec3d b, double x, float yaw) {
        grabLater(() -> new Vec3d[]{a, b}, ends -> x, yaw);
    }

    /** {@link #grab}, for a chain whose ends are only known when the beat runs (placed during the run). */
    private void grabLater(java.util.function.Supplier<Vec3d[]> ends, java.util.function.ToDoubleFunction<Vec3d[]> xOf, float yaw) {
        BlockPos[] stand = new BlockPos[1];
        beat(2, c -> c.options.useKey.setPressed(false));
        onServer(2, (s, p) -> {
            Vec3d[] e = ends.get();
            Vec3d a = e[0];
            Vec3d b = e[1];
            double x = xOf.applyAsDouble(e);
            double f = (x - a.x) / (b.x - a.x);
            double h = a.y + f * (b.y - a.y) - 4.0 * 0.04 * a.distanceTo(b) * f * (1.0 - f);
            int standY = MathHelper.floor(h - 2.2 - 0.3) - 1;
            double z = a.z + f * (b.z - a.z);
            stand[0] = BlockPos.ofFloored(x, standY, z);
            p.getServerWorld().setBlockState(stand[0], Blocks.STONE.getDefaultState());
            p.networkHandler.requestTeleport(x, standY + 1.0, z, yaw, 0.0f);
        });
        beat(6, c -> {
            look(c, yaw, 0.0f, Perspective.FIRST_PERSON, true);
            c.options.useKey.setPressed(true);
        });
        onServer(12, (s, p) -> p.getServerWorld().setBlockState(stand[0], Blocks.AIR.getDefaultState()));
        beat(4, c -> {
        });
    }

    /** The chain for the pull-up scenes: from a post on the ground up to the lip of cliff B (anchored on its top edge). */
    private static final BlockPos MANTLE_POST = new BlockPos(1, -58, 5);
    private static final BlockPos BEDROCK = new BlockPos(0, -60, -6);
    private static Vec3d mantleA = Vec3d.ZERO;
    private static Vec3d mantleB = Vec3d.ZERO;

    private static void mantleChain(IntegratedServer server, ServerPlayerEntity player) {
        ServerWorld world = player.getServerWorld();
        for (int y = -60; y <= MANTLE_POST.getY(); y++) {
            world.setBlockState(new BlockPos(MANTLE_POST.getX(), y, MANTLE_POST.getZ()), Blocks.MOSSY_COBBLESTONE.getDefaultState());
        }
        int top = -60;
        for (int y = -40; y > -60; y--) {
            if (!world.getBlockState(new BlockPos(B_X0, y, MANTLE_POST.getZ())).isAir()) {
                top = y;
                break;
            }
        }
        // a level lip where the chain comes over (the cliff's crags may have lowered it here)
        for (int z = MANTLE_POST.getZ() - 1; z <= MANTLE_POST.getZ() + 1; z++) {
            for (int y = B_TOP - 2; y <= B_TOP + 2; y++) {
                world.setBlockState(new BlockPos(B_X0, y, z), (y == B_TOP ? Blocks.GRASS_BLOCK : y < B_TOP ? Blocks.DIRT : Blocks.AIR).getDefaultState());
            }
        }
        top = B_TOP;
        BlockPos edge = new BlockPos(B_X0, top, MANTLE_POST.getZ());
        mantleA = Vec3d.ofCenter(MANTLE_POST).add(0.56, 0.0, 0.0);
        mantleB = new Vec3d(B_X0 + com.chaincannon.line.LedgeAssist.INSET, top + 1.0 + ChainLines.FACE_OFFSET, MANTLE_POST.getZ() + 0.5);
        ChainLineState state = ChainLineState.of(world);
        state.add(new ChainLine(UUID.randomUUID(), mantleA, mantleB, MANTLE_POST, edge, Blocks.MOSSY_COBBLESTONE, world.getBlockState(edge).getBlock(),
                0.04 * mantleA.distanceTo(mantleB), player.getUuid(), 0));
        ChainLines.sync(player, state);
        ChainCannon.LOGGER.info("[listing] mantle chain from {} to {}", mantleA, mantleB);
    }

    /** The y of the highest block in the column (as the client sees it). */
    private static int topAt(MinecraftClient client, int x, int z) {
        for (int y = -40; y > -60; y--) {
            if (!client.world.getBlockState(new BlockPos(x, y, z)).isAir()) {
                return y + 1;
            }
        }
        return -60;
    }

    private @Nullable String mantleShot;
    private float mantleShotAt;
    private boolean mantleLogged;

    /** Takes a screenshot by itself once the local player's next pull-up has reached the given progress. */
    private void shotWhenMantling(String name, float progress) {
        this.mantleShot = name;
        this.mantleShotAt = progress;
        this.mantleLogged = false;
    }

    private void watchMantle(MinecraftClient client) {
        com.chaincannon.client.ClientMantle.Run run = com.chaincannon.client.ClientMantle.of(client.player);
        if (run == null) {
            return;
        }
        if (!this.mantleLogged) {
            this.mantleLogged = true;
            ChainCannon.LOGGER.info("[listing] pull-up starts (recording {} at frame {})", this.recording, this.frame);
        }
        if (this.mantleShot != null && run.progress(0.0f) >= this.mantleShotAt) {
            shot(client, this.mantleShot);
            this.mantleShot = null;
        }
    }

    private static void guiScale(MinecraftClient client, int scale) {
        client.options.getGuiScale().setValue(scale);
        client.onResolutionChanged();
    }

    // ================================================================ the scene

    private static void setUp(IntegratedServer server, ServerPlayerEntity player) {
        ServerWorld world = player.getServerWorld();
        player.changeGameMode(GameMode.SURVIVAL);
        world.setTimeOfDay(DAY);
        Random r = new Random(7L);
        cliff(world, r, A_X0, A_X1, A_TOP);
        cliff(world, r, B_X0, B_X1, B_TOP);
        // anchor blocks stay solid whatever the crags did
        world.setBlockState(GAP_A, Blocks.STONE.getDefaultState());
        world.setBlockState(GAP_B, Blocks.STONE.getDefaultState());
        // the spire on cliff A and the post at the foot of the slide chain
        for (int y = A_TOP + 1; y <= SPIRE.getY(); y++) {
            world.setBlockState(new BlockPos(SPIRE.getX(), y, SPIRE.getZ()), (y == SPIRE.getY() ? Blocks.STONE : Blocks.COBBLESTONE).getDefaultState());
        }
        for (int y = -60; y <= FOOT.getY(); y++) {
            world.setBlockState(new BlockPos(FOOT.getX(), y, FOOT.getZ()), Blocks.MOSSY_COBBLESTONE.getDefaultState());
        }
        // trees and flowers on the ground and the cliff tops
        int[][] trees = {{-1, 14}, {4, -14}, {-24, -9}, {-28, 8}, {24, 3}, {14, 12}, {-11, 4}, {13, -4}, {-34, 12}, {-20, -16}};
        for (int[] t : trees) {
            int top = t[0] >= A_X0 && t[0] <= A_X1 && t[1] >= CLIFF_Z0 && t[1] <= CLIFF_Z1 ? A_TOP
                    : t[0] >= B_X0 && t[0] <= B_X1 && t[1] >= CLIFF_Z0 && t[1] <= CLIFF_Z1 ? B_TOP : -61;
            BlockPos at = new BlockPos(t[0], top + 1, t[1]);
            world.getRegistryManager().get(RegistryKeys.CONFIGURED_FEATURE).getEntry(TreeConfiguredFeatures.OAK).ifPresent(tree ->
                    tree.value().generate(world, world.getChunkManager().getChunkGenerator(), world.getRandom(), at));
        }
        Block[] plants = {Blocks.SHORT_GRASS, Blocks.SHORT_GRASS, Blocks.SHORT_GRASS, Blocks.POPPY, Blocks.DANDELION, Blocks.OXEYE_DAISY};
        for (int i = 0; i < 260; i++) {
            int x = -48 + r.nextInt(80);
            int z = -24 + r.nextInt(48);
            BlockPos ground = new BlockPos(x, -60, z);
            boolean nearCamera = x >= -6 && x <= 9 && z >= -8 && z <= 1;           // flowers in front of the grapple camera would fill the frame
            if (!nearCamera && world.getBlockState(ground).isAir() && world.getBlockState(ground.down()).isOf(Blocks.GRASS_BLOCK) && Math.abs(z) > 1) {
                world.setBlockState(ground, plants[r.nextInt(plants.length)].getDefaultState());
            }
        }
        // the slide chain, made directly (the scene does not show it being placed)
        ChainLineState state = ChainLineState.of(world);
        Vec3d top = Vec3d.ofCenter(SPIRE).add(-0.56, 0.0, 0.0);
        Vec3d foot = Vec3d.ofCenter(FOOT).add(0.56, 0.0, 0.0);
        state.add(new ChainLine(UUID.randomUUID(), top, foot, SPIRE, FOOT, Blocks.STONE, Blocks.MOSSY_COBBLESTONE, 0.04 * top.distanceTo(foot),
                player.getUuid(), 0));
        ChainLines.sync(player, state);
        player.getInventory().clear();
        player.getInventory().setStack(0, new ItemStack(ModItems.CHAIN_CANNON));
        player.getInventory().setStack(1, new ItemStack(ModItems.GRAPPLING_HOOK, 16));
        player.getInventory().setStack(2, new ItemStack(ModItems.CHAIN_EXTENDER, 3));
        player.getInventory().selectedSlot = 0;
        player.networkHandler.requestTeleport(1.5, -60.0, -3.5, 90.0f, 0.0f);
    }

    /** A craggy stone cliff from the ground to `top`: grass on top, dirt under it, a little andesite, gravel and cobblestone in the faces. */
    private static void cliff(ServerWorld world, Random r, int x0, int x1, int top) {
        for (int x = x0; x <= x1; x++) {
            for (int z = CLIFF_Z0; z <= CLIFF_Z1; z++) {
                boolean edge = x == x0 || x == x1 || z == CLIFF_Z0 || z == CLIFF_Z1;
                boolean corner = (x == x0 || x == x1) && (z == CLIFF_Z0 || z == CLIFF_Z1);
                int h = top - (corner ? 1 + r.nextInt(3) : edge && r.nextInt(4) == 0 ? 1 : 0);
                for (int y = -60; y <= h; y++) {
                    Block b;
                    if (y == h) {
                        b = Blocks.GRASS_BLOCK;
                    } else if (y >= h - 2) {
                        b = Blocks.DIRT;
                    } else {
                        int roll = r.nextInt(20);
                        b = roll < 2 ? Blocks.ANDESITE : roll == 2 ? Blocks.COBBLESTONE : roll == 3 && edge ? Blocks.GRAVEL : roll == 4 ? Blocks.TUFF : Blocks.STONE;
                    }
                    world.setBlockState(new BlockPos(x, y, z), b.getDefaultState());
                }
            }
        }
    }

    /** If the fired chain line did not come together (a missed shot), the gap chain is made directly so the rest of the script still works. */
    private static void ensureGapChain(IntegratedServer server, ServerPlayerEntity player) {
        ServerWorld world = player.getServerWorld();
        ChainLineState state = ChainLineState.of(world);
        if (state.size() >= 2) {
            return;
        }
        ChainCannon.LOGGER.warn("[listing] the fired chain line is missing; making it directly");
        Vec3d a = Vec3d.ofCenter(GAP_A).add(0.56, 0.0, 0.0);
        Vec3d b = Vec3d.ofCenter(GAP_B).add(-0.56, 0.0, 0.0);
        state.add(new ChainLine(UUID.randomUUID(), a, b, GAP_A, GAP_B, Blocks.STONE, Blocks.STONE, 0.04 * a.distanceTo(b), player.getUuid(), 0));
        ChainLines.sync(player, state);
    }

    private static void craft(ServerPlayerEntity player, String[] pattern) {
        ServerWorld world = player.getServerWorld();
        player.openHandledScreen(new SimpleNamedScreenHandlerFactory((syncId, inventory, p) ->
                new CraftingScreenHandler(syncId, inventory, ScreenHandlerContext.create(world, TABLE)), Text.translatable("container.crafting")));
        ScreenHandler handler = player.currentScreenHandler;
        Map<Character, ItemStack> key = Map.of('I', new ItemStack(Items.IRON_INGOT), 'C', new ItemStack(Items.COPPER_INGOT),
                'N', new ItemStack(Items.CHAIN), 'P', new ItemStack(Items.OAK_PLANKS));
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 3; col++) {
                char ch = pattern[row].charAt(col);
                if (ch != ' ') {
                    handler.getSlot(1 + row * 3 + col).setStack(key.get(ch).copy());
                }
            }
        }
        handler.sendContentUpdates();
    }

    // ================================================================ client helpers

    /** Puts the mouse over the chain extenders in hotbar slot 3 of the open inventory, so the tooltip shows. */
    private static void hoverExtender(MinecraftClient client) {
        if (!(client.currentScreen instanceof InventoryScreen screen)) {
            return;
        }
        var slot = client.player.playerScreenHandler.getSlot(36 + 2);
        int left = (screen.width - 176) / 2;
        int topY = (screen.height - 166) / 2;
        double scale = client.getWindow().getScaleFactor();
        setMouse(client, (left + slot.x + 8) * scale, (topY + slot.y + 8) * scale);
    }

    private static void setMouse(MinecraftClient client, double x, double y) {
        try {
            Field fx = client.mouse.getClass().getDeclaredField("x");
            Field fy = client.mouse.getClass().getDeclaredField("y");
            fx.setAccessible(true);
            fy.setAccessible(true);
            fx.setDouble(client.mouse, x);
            fy.setDouble(client.mouse, y);
        } catch (ReflectiveOperationException e) {
            ChainCannon.LOGGER.warn("[listing] could not move the mouse for the tooltip", e);
        }
    }

    private static final Identifier FIRST_BRIDGE = ChainCannon.id("first_bridge");

    private static void openAdvancements(MinecraftClient client) {
        ClientAdvancementManager manager = client.player.networkHandler.getAdvancementHandler();
        client.setScreen(new AdvancementsScreen(manager));
        AdvancementEntry root = manager.get(Identifier.ofVanilla("adventure/root"));
        if (root != null) {
            manager.selectTab(root, true);
        }
    }

    private static final Identifier LONG_SLIDE = ChainCannon.id("long_slide");

    /** Moves the Adventure tab so the Chain Cannon branch is in view (once the tab has laid itself out), then hovers Zip Line. */
    private static void centreAdvancements(MinecraftClient client) {
        if (!(client.currentScreen instanceof AdvancementsScreen screen)) {
            return;
        }
        try {
            Field tabField = AdvancementsScreen.class.getDeclaredField("selectedTab");
            tabField.setAccessible(true);
            Object tab = tabField.get(screen);
            ClientAdvancementManager manager = client.player.networkHandler.getAdvancementHandler();
            AdvancementEntry bridge = manager.get(FIRST_BRIDGE);
            AdvancementEntry zip = manager.get(LONG_SLIDE);
            if (tab == null || bridge == null || zip == null) {
                ChainCannon.LOGGER.warn("[listing] advancements: tab {} bridge {} zip {}", tab, bridge, zip);
                return;
            }
            Field init = tab.getClass().getDeclaredField("initialized");
            Field ox = tab.getClass().getDeclaredField("originX");
            Field oy = tab.getClass().getDeclaredField("originY");
            init.setAccessible(true);
            ox.setAccessible(true);
            oy.setAccessible(true);
            Object bw = tab.getClass().getMethod("getWidget", AdvancementEntry.class).invoke(tab, bridge);
            Object zw = tab.getClass().getMethod("getWidget", AdvancementEntry.class).invoke(tab, zip);
            int bx = (int) bw.getClass().getMethod("getX").invoke(bw);
            int by = (int) bw.getClass().getMethod("getY").invoke(bw);
            if (init.getBoolean(tab)) {
                double dx = (117 - 13 - bx - 30) - ox.getDouble(tab);
                double dy = (56 - 13 - by) - oy.getDouble(tab);
                tab.getClass().getMethod("move", double.class, double.class).invoke(tab, dx, dy);
            }
            int zx = (int) zw.getClass().getMethod("getX").invoke(zw);
            int zy = (int) zw.getClass().getMethod("getY").invoke(zw);
            int left = (screen.width - 252) / 2;
            int top = (screen.height - 140) / 2;
            double scale = client.getWindow().getScaleFactor();
            double mx = left + 9 + ox.getDouble(tab) + zx + 13;
            double my = top + 18 + oy.getDouble(tab) + zy + 13;
            ChainCannon.LOGGER.info("[listing] advancements: initialized {}, first_bridge at {},{}, origin {},{}, mouse {},{}", init.getBoolean(tab), bx, by,
                    ox.getDouble(tab), oy.getDouble(tab), mx, my);
            setMouse(client, mx * scale, my * scale);
        } catch (ReflectiveOperationException e) {
            ChainCannon.LOGGER.warn("[listing] could not scroll the advancements", e);
        }
    }

    private void record(String name, int every) {
        this.recording = name;
        this.every = every;
        this.frame = 0;
        ChainCannon.LOGGER.info("[listing] recording {}", name);
    }

    private void stopRecording() {
        ChainCannon.LOGGER.info("[listing] recorded {}: {} frames", this.recording, this.frame);
        this.recording = null;
    }

    private void frame(MinecraftClient client) {
        Path dir = client.runDirectory.toPath().resolve("frames").resolve(this.recording);
        Path file = dir.resolve(String.format("f%04d.png", this.frame++));
        NativeImage image = ScreenshotRecorder.takeScreenshot(client.getFramebuffer());
        Util.getIoWorkerExecutor().execute(() -> {
            try {
                Files.createDirectories(dir);
                image.writeTo(file);
            } catch (IOException e) {
                ChainCannon.LOGGER.warn("[listing] frame {} not written", file, e);
            } finally {
                image.close();
            }
        });
    }

    private void turnTo(MinecraftClient client, float yaw, float pitch, int ticks) {
        this.turn = new float[]{client.player.getYaw(), client.player.getPitch(), yaw, pitch};
        this.turnStart = this.tick;
        this.turnTicks = ticks;
    }

    private void turnTo(MinecraftClient client, Vec3d target, int ticks) {
        float fromYaw = client.player.getYaw();
        float fromPitch = client.player.getPitch();
        aimAt(client, target);
        this.turn = new float[]{fromYaw, fromPitch, client.player.getYaw(), client.player.getPitch()};
        client.player.setYaw(fromYaw);
        client.player.setPitch(fromPitch);
        this.turnStart = this.tick;
        this.turnTicks = ticks;
    }

    private static ServerPlayerEntity player(MinecraftClient client) {
        return client.getServer().getPlayerManager().getPlayer(client.player.getUuid());
    }

    private static void look(MinecraftClient client, float yaw, float pitch, Perspective perspective, boolean hideHud) {
        client.player.setYaw(yaw);
        client.player.setPitch(pitch);
        client.options.setPerspective(perspective);
        client.options.hudHidden = hideHud;
    }

    private static void aimAt(MinecraftClient client, Vec3d target) {
        Vec3d d = target.subtract(client.player.getEyePos());
        client.player.setYaw((float) (MathHelper.atan2(d.z, d.x) * MathHelper.DEGREES_PER_RADIAN) - 90.0f);
        client.player.setPitch((float) -(MathHelper.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)) * MathHelper.DEGREES_PER_RADIAN));
    }

    private static void shot(MinecraftClient client, String name) {
        ChainCannon.LOGGER.info("[listing] {} (player at {})", name, client.player.getBlockPos().toShortString());
        ScreenshotRecorder.saveScreenshot(client.runDirectory, name + ".png", client.getFramebuffer(), message -> {
        });
    }

    private static void createWorld(MinecraftClient client) {
        Path save = client.runDirectory.toPath().resolve("saves").resolve(WORLD);
        try {
            if (Files.isDirectory(save)) {
                try (var files = Files.walk(save)) {
                    for (Path path : (Iterable<Path>) files.sorted(Comparator.reverseOrder())::iterator) {
                        Files.delete(path);
                    }
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("Could not clear the listing world " + save, e);
        }
        GameRules rules = new GameRules();
        rules.get(GameRules.DO_DAYLIGHT_CYCLE).set(false, null);
        rules.get(GameRules.DO_WEATHER_CYCLE).set(false, null);
        rules.get(GameRules.DO_MOB_SPAWNING).set(false, null);
        LevelInfo info = new LevelInfo(WORLD, GameMode.CREATIVE, false, Difficulty.PEACEFUL, true, rules, DataConfiguration.SAFE_MODE);
        client.createIntegratedServerLoader().createAndStart(WORLD, info, new GeneratorOptions(0L, false, false),
                registries -> registries.get(RegistryKeys.WORLD_PRESET).entryOf(WorldPresets.FLAT).value().createDimensionsRegistryHolder(),
                new TitleScreen());
    }
}
