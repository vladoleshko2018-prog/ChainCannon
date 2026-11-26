package com.chaincannon.gametest;

import com.chaincannon.ChainCannon;
import com.chaincannon.chain.ChainManager;
import com.chaincannon.client.ClientLines;
import com.chaincannon.item.CannonMode;
import com.chaincannon.line.ChainLine;
import com.chaincannon.line.ChainLineState;
import com.chaincannon.line.ChainLines;
import com.chaincannon.registry.ModComponents;
import com.chaincannon.registry.ModItems;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.option.Perspective;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.resource.DataConfiguration;
import net.minecraft.server.integrated.IntegratedServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Difficulty;
import net.minecraft.world.GameMode;
import net.minecraft.world.GameRules;
import net.minecraft.world.gen.GeneratorOptions;
import net.minecraft.world.gen.WorldPresets;
import net.minecraft.world.level.LevelInfo;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.UUID;

/**
 * {@code ./gradlew runShowcase}: a real client makes a flat world and plays a script: hold the cannon, a grapple pull, setting a chain line with
 * its ghost preview, hanging on it and climbing along (first person, third person), then 50 chains in view. A screenshot of each step goes to
 * build/showcase/screenshots/; frame rate and links drawn are logged. Only active with -Dchaincannon.showcase=true.
 */
public class Showcase implements ClientModInitializer {
    private static final String WORLD = "chaincannon-showcase";
    /** The grapple target: a stone overhang 9 up and 5 ahead of the start. */
    private static final BlockPos ROOF = new BlockPos(0, -51, 5);
    /** The two posts of the chain line, and the stand under it. */
    private static final BlockPos POST_A = new BlockPos(-4, -54, 12);
    private static final BlockPos POST_B = new BlockPos(6, -54, 12);
    private static final BlockPos STAND = new BlockPos(0, -57, 12);

    private boolean started;
    private int tick = -1;
    private float bodyTurn;

    @Override
    public void onInitializeClient() {
        if (!Boolean.getBoolean("chaincannon.showcase")) {
            return;
        }
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }

    private void tick(MinecraftClient client) {
        client.options.pauseOnLostFocus = false;
        if (!this.started && client.currentScreen instanceof TitleScreen) {
            this.started = true;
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
        step(client, this.tick);
    }

    private void step(MinecraftClient client, int t) {
        IntegratedServer server = client.getServer();
        switch (t) {
            case 40 -> server.execute(() -> setUp(server, client));
            case 60 -> look(client, 0.0f, 8.0f, Perspective.FIRST_PERSON, false);
            case 64 -> shot(client, "01_first_person_hud");
            // ---- grapple: fire at the overhang and be pulled up
            case 66 -> aimAt(client, Vec3d.ofCenter(ROOF).add(0.0, -0.5, 0.0));
            case 68 -> server.execute(() -> ChainManager.fire(player(server, client), Hand.MAIN_HAND));
            case 70 -> shot(client, "02_grapple_fired");
            case 71 -> client.options.setPerspective(Perspective.THIRD_PERSON_BACK);
            case 73 -> shot(client, "03_grapple_pull_third_person");
            // ---- chain line: anchor A, the ghost preview, anchor B
            case 100 -> server.execute(() -> {
                ServerPlayerEntity player = player(server, client);
                player.getMainHandStack().set(ModComponents.FIRE_MODE, CannonMode.CHAIN_LINE);
                player.getItemCooldownManager().remove(ModItems.CHAIN_CANNON);
                player.networkHandler.requestTeleport(0.5, -60.0, 6.5, 0.0f, 0.0f);
            });
            case 104 -> {
                client.options.setPerspective(Perspective.FIRST_PERSON);
                aimAt(client, face(POST_A, 1));
            }
            case 107 -> server.execute(() -> ChainManager.fire(player(server, client), Hand.MAIN_HAND));
            case 114 -> aimAt(client, face(POST_B, -1).add(0.0, 0.0, 0.0));
            case 118 -> shot(client, "04_ghost_preview");
            case 130 -> server.execute(() -> {
                player(server, client).getItemCooldownManager().remove(ModItems.CHAIN_CANNON);
                ChainManager.fire(player(server, client), Hand.MAIN_HAND);
            });
            case 140 -> {
                look(client, -30.0f, 15.0f, Perspective.THIRD_PERSON_BACK, true);
            }
            case 144 -> shot(client, "05_chain_line_made");
            // ---- hang on it and climb along (the Use key grabs: the grab key is unbound)
            case 146 -> server.execute(() -> player(server, client).networkHandler.requestTeleport(0.5, STAND.getY() + 1.0, STAND.getZ() + 0.5, -90.0f, 0.0f));
            case 150 -> {
                look(client, -90.0f, -10.0f, Perspective.FIRST_PERSON, false);
                client.options.useKey.setPressed(true);
            }
            case 158 -> shot(client, "06_hanging_first_person");
            case 159 -> client.options.forwardKey.setPressed(true);
            case 168 -> shot(client, "07_climbing_first_person");
            case 169 -> look(client, -90.0f, 0.0f, Perspective.THIRD_PERSON_FRONT, true);
            case 174 -> shot(client, "08_climbing_third_person_front");
            case 175 -> {
                client.options.forwardKey.setPressed(false);
                this.bodyTurn = -50.0f;
            }
            case 180 -> shot(client, "09_hanging_three_quarter");
            case 181 -> {
                this.bodyTurn = 0.0f;
                look(client, 0.0f, 20.0f, Perspective.THIRD_PERSON_BACK, true);
            }
            case 185 -> shot(client, "10_hanging_back");
            case 187 -> client.options.useKey.setPressed(false);        // let go
            // ---- 50 chains in view
            case 190 -> server.execute(() -> fiftyChains(server, client));
            case 196 -> server.execute(() -> player(server, client).networkHandler.requestTeleport(0.5, -60.0, 16.5, 0.0f, 10.0f));
            case 200 -> look(client, 0.0f, 8.0f, Perspective.FIRST_PERSON, true);
            case 220 -> {
                shot(client, "11_fifty_chains");
                ChainCannon.LOGGER.info("[showcase] 50 chains: {} chain lines known, {} links drawn in detail last frame, {} fps", ClientLines.count(),
                        ClientLines.linksLastFrame(), client.getCurrentFps());
            }
            case 260 -> ChainCannon.LOGGER.info("[showcase] 50 chains, two seconds later: {} fps", client.getCurrentFps());
            case 262 -> client.scheduleStop();
            default -> {
            }
        }
    }

    private static void setUp(IntegratedServer server, MinecraftClient client) {
        ServerPlayerEntity player = player(server, client);
        ServerWorld world = player.getServerWorld();
        player.changeGameMode(GameMode.SURVIVAL);
        world.setTimeOfDay(6000);
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                world.setBlockState(ROOF.add(dx, 0, dz), Blocks.STONE_BRICKS.getDefaultState());
            }
        }
        for (int y = -60; y < ROOF.getY(); y++) {
            world.setBlockState(new BlockPos(3, y, 5), Blocks.STONE_BRICKS.getDefaultState());
        }
        for (int y = -60; y <= POST_A.getY(); y++) {
            world.setBlockState(new BlockPos(POST_A.getX(), y, POST_A.getZ()), Blocks.STONE_BRICKS.getDefaultState());
            world.setBlockState(new BlockPos(POST_B.getX(), y, POST_B.getZ()), Blocks.STONE_BRICKS.getDefaultState());
        }
        world.setBlockState(STAND, Blocks.OAK_PLANKS.getDefaultState());
        player.getInventory().clear();
        player.getInventory().setStack(0, new ItemStack(ModItems.CHAIN_CANNON));
        player.getInventory().setStack(1, new ItemStack(ModItems.GRAPPLING_HOOK, 16));
        player.getInventory().setStack(2, new ItemStack(ModItems.CHAIN_EXTENDER, 3));
        player.getInventory().selectedSlot = 0;
        player.networkHandler.requestTeleport(0.5, -60.0, 0.5, 0.0f, 8.0f);
    }

    /** 50 chain lines in a grid ahead of the player (posts in two rows, five levels), sent to the client at once. */
    private static void fiftyChains(IntegratedServer server, MinecraftClient client) {
        ServerPlayerEntity player = player(server, client);
        ServerWorld world = player.getServerWorld();
        ChainLineState state = ChainLineState.of(world);
        for (int i = 0; i < 50; i++) {
            int x = -12 + (i % 10) * 3;
            int y = -59 + (i / 10) * 2;
            BlockPos a = new BlockPos(x, y, 24);
            BlockPos b = new BlockPos(x, y, 40);
            world.setBlockState(a, Blocks.STONE_BRICKS.getDefaultState());
            world.setBlockState(b, Blocks.STONE_BRICKS.getDefaultState());
            state.add(new ChainLine(UUID.randomUUID(), Vec3d.ofCenter(a).add(0.0, 0.0, 0.56), Vec3d.ofCenter(b).add(0.0, 0.0, -0.56), a, b,
                    Blocks.STONE_BRICKS, Blocks.STONE_BRICKS, 0.6, player.getUuid(), 0));
        }
        ChainLines.sync(player, state);
    }

    private static Vec3d face(BlockPos post, int towardsX) {
        return Vec3d.ofCenter(post).add(0.56 * towardsX, 0.0, 0.0);
    }

    private static ServerPlayerEntity player(IntegratedServer server, MinecraftClient client) {
        return server.getPlayerManager().getPlayer(client.player.getUuid());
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
        ClientLines.Ride ride = ClientLines.ride(client.player);
        ChainCannon.LOGGER.info("[showcase] {} (player at {}, {})", name, client.player.getBlockPos().toShortString(),
                ride == null ? "not hanging" : String.format("hanging at t=%.2f", ride.t));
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
            throw new IllegalStateException("Could not clear the showcase world " + save, e);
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
