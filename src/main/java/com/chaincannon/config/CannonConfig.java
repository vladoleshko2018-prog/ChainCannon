package com.chaincannon.config;

import com.chaincannon.ChainCannon;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.util.math.MathHelper;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * {@code config/chaincannon.json}. Read once at start-up; every value is clamped to a safe range and the clamped file is written back,
 * so a typo can never produce a 10 000-block chain. Server values that the client needs for prediction are sent on join
 * ({@link com.chaincannon.net.ConfigSyncPayload}).
 */
public final class CannonConfig {
    // ---- chain
    /** Longest chain in blocks. Also the hook's range. */
    public double maxLength = 32.0;
    /** Hook launch speed, blocks per tick. */
    public double hookSpeed = 2.0;
    /** Downward pull on a flying hook, blocks per tick squared. */
    public double hookGravity = 0.03;
    /** How many chains one player may have out at once. */
    public int maxChainsPerPlayer = 1;

    // ---- cannon
    /** Ticks between shots. */
    public int cooldownTicks = 20;
    /** Hooks may grab living entities (and the climb-up key then reels them in). */
    public boolean hookEntities = false;
    /** How hard a hooked entity is pulled per tick when the chain is shorter than the distance to it. */
    public double pullStrength = 0.35;

    // ---- climbing
    /** Blocks per tick climbed up or down the chain. */
    public double climbSpeed = 0.2;
    /** Speed of the small launch along the chain when the player jumps off. */
    public double releaseLaunch = 0.6;
    /** Exhaustion added per block climbed (0 = no hunger cost; vanilla sprinting is 0.1 per metre). */
    public double hungerPerBlock = 0.0;
    /** Lets the player swing on the chain like a pendulum (strafe keys pump the swing). Off = the chain only holds the player. */
    public boolean pendulumSwing = true;

    // ---- rules and anti-exploit
    /** A chain whose line of sight is blocked for this many ticks breaks. */
    public int lineOfSightBreakTicks = 40;
    /** Radius around a block in #chaincannon:disables_cannon in which the cannon does not work. */
    public int disableRadius = 6;
    /** Climb and release packets accepted per player per second; the rest are dropped. */
    public int maxPacketsPerSecond = 20;

    // ---- range upgrades (chain extenders)
    /** Range added by each chain extender built into a cannon. */
    public double extenderBlocks = 16.0;
    /** How many extenders one cannon takes. */
    public int maxExtenderLevel = 3;
    /** No cannon ever reaches further than this, whatever its extenders (default 32 + 3 x 16). */
    public double rangeHardCap = 80.0;

    // ---- grapple mode: the pull
    /** Top reel-in speed, blocks per tick. */
    public double pullSpeed = 0.9;
    /** How much the reel-in speed may grow per tick (blocks per tick squared). */
    public double pullAcceleration = 0.15;
    /** The pull ends this close to the hook. */
    public double pullArriveDistance = 1.5;
    /** A pull that makes no progress (held back by a block) for this many ticks ends; the hook comes back. */
    public int pullStallTicks = 30;
    /** No fall damage for this many ticks after a pull ends. */
    public int fallGraceTicks = 40;

    // ---- chain_line mode: persistent chains
    /** A first anchor waits this many ticks for the second shot. */
    public int pendingAnchorTimeoutTicks = 600;
    /** One shot makes a chain from the shooter's own block surface to the hit block. */
    public boolean singleShotLine = false;
    public int maxLinesPerPlayer = 8;
    /** Chains touching one chunk (counted at both anchors). */
    public int maxLinesPerChunk = 4;
    public double minAnchorDistance = 3.0;
    /** Grappling hooks a chain costs (given back when it is removed with a tool or an anchor breaks). */
    public int ammoPerLine = 1;
    /** How far a new chain hangs at its middle, per block of span. */
    public double lineSag = 0.04;
    /** Who may cut a chain with shears or a tool: "owner" (and operators) or "anyone". */
    public String lineRemoval = "owner";

    // ---- riding persistent chains
    /** How close the hands must be to a chain to grab it. */
    public double lineGrabDistance = 1.2;
    /** Grabbing needs both hands empty. */
    public boolean requireEmptyHands = false;
    /** Blocks per tick along a chain (level). */
    public double lineClimbSpeed = 0.15;
    /** Speed lost going uphill, at the steepest (0 = none, 0.5 = half speed straight up). */
    public double uphillSlowdown = 0.5;
    public int maxRidersPerLine = 4;
    /** Riders on one chain keep at least this far apart. */
    public double riderSpacing = 1.0;
    /** Grip stamina: drains while hanging, forced release at zero. */
    public boolean gripStamina = false;
    /** Ticks of hanging a full grip lasts (it refills twice as fast off the chain). */
    public int gripStaminaTicks = 300;
    /** Push when jumping off a chain. */
    public double lineReleasePush = 0.4;

    // ---- sliding on chain lines (speeds in blocks per tick: 0.6 = 12 blocks a second)
    /** How fast normal climbing gets up to speed. */
    public double climbAcceleration = 0.05;
    /** Slide acceleration on a vertical chain (scaled by the slope: 0 on a level chain). */
    public double slideAcceleration = 0.04;
    /** Friction taken off the slide acceleration every tick. */
    public double slideFriction = 0.004;
    /** Top slide speed (hard cap 1.0 = 20 blocks a second). */
    public double slideMaxSpeed = 0.6;
    /** Deceleration back to normal speed when the slide key is released. */
    public double slideBrake = 0.03;
    /** Deceleration when forward or sneak is pressed while sliding (also the soft stop at the lower anchor). */
    public double hardBrake = 0.08;
    /** The slide brakes on its own over this many blocks before the end of the chain. */
    public double autoBrakeDistance = 2.5;
    /** Share of the slide speed kept along the chain when jumping off. */
    public double jumpMomentum = 0.8;

    // ---- mantling (pulling up over the edge at the top of a chain)
    /** "auto": climbing on at the top pulls the player up; "jump_key": jump at the top does; "off": never. */
    public String mantleMode = "auto";
    /** How long the pull-up takes, in ticks (0.3 to 0.5 s). */
    public int mantleTicks = 8;
    /** The hands must be this close to the upper anchor (blocks) for a pull-up. */
    public double mantleReach = 1.2;

    // ---- anchor aim assist
    /** A shot at the side of a block whose top is at most ledgeAssistDistance above the hit snaps to that top edge. */
    public boolean ledgeAssist = true;
    public double ledgeAssistDistance = 1.0;

    // ---- client
    /** The pull-up's effort sound and the dust at the edge. */
    public boolean mantleEffects = true;
    /** Volume of the pull-up sound (0..1, on top of chainVolume). */
    public double mantleVolume = 1.0;
    /** In chain line mode, a thin line and a marker at the aimed anchor point, coloured by whether it would work. */
    public boolean anchorPreview = true;
    /** One-time hints for the climb, slide and pull-up keys. */
    public boolean keyHints = true;
    /** Slide key when unbound: "sneak_back" (sneak + back) or "back_only" (back slides, sneak + back climbs down slowly). */
    public String slideKey = "sneak_back";
    /** Master volume of all chain sounds (0..1). */
    public double chainVolume = 1.0;
    /** Looping chain sounds (slide, tension, pull). */
    public boolean chainLoops = true;
    /** A slight widening of the view at high slide speed. */
    public boolean speedFov = true;
    /** A light camera tremble at high slide speed. */
    public boolean cameraShake = true;
    /** Slide speed read-out next to the crosshair. */
    public boolean speedHud = false;

    /** Small chain length read-out next to the crosshair. */
    public boolean showHud = true;
    /** Chain links drawn in detail per frame, over all persistent chains; the rest are drawn as flat ribbons. */
    public int lineRenderBudget = 8000;

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static CannonConfig instance = new CannonConfig();

    public static CannonConfig get() {
        return instance;
    }

    /** Replaces the active values (used by the client with the server's values, and by tests). Clamps first. */
    public static void set(CannonConfig config) {
        config.clamp();
        instance = config;
    }

    public static Path path() {
        return FabricLoader.getInstance().getConfigDir().resolve(ChainCannon.MOD_ID + ".json");
    }

    public static void load() {
        Path path = path();
        CannonConfig config = new CannonConfig();
        if (Files.isRegularFile(path)) {
            try (Reader reader = Files.newBufferedReader(path)) {
                CannonConfig read = GSON.fromJson(reader, CannonConfig.class);
                if (read != null) {
                    config = read;
                }
            } catch (IOException | JsonParseException e) {
                ChainCannon.LOGGER.warn("Could not read {} ({}); using defaults", path, e.getMessage());
            }
        }
        config.clamp();
        instance = config;
        save();
    }

    public static void save() {
        try {
            Files.createDirectories(path().getParent());
            try (Writer writer = Files.newBufferedWriter(path())) {
                GSON.toJson(instance, writer);
            }
        } catch (IOException e) {
            ChainCannon.LOGGER.warn("Could not write {}: {}", path(), e.getMessage());
        }
    }

    public void clamp() {
        maxLength = MathHelper.clamp(finite(maxLength, 32.0), 8.0, 64.0);
        hookSpeed = MathHelper.clamp(finite(hookSpeed, 2.0), 0.5, 5.0);
        hookGravity = MathHelper.clamp(finite(hookGravity, 0.03), 0.0, 0.2);
        maxChainsPerPlayer = MathHelper.clamp(maxChainsPerPlayer, 1, 4);
        cooldownTicks = MathHelper.clamp(cooldownTicks, 0, 200);
        pullStrength = MathHelper.clamp(finite(pullStrength, 0.35), 0.0, 1.5);
        climbSpeed = MathHelper.clamp(finite(climbSpeed, 0.2), 0.05, 0.6);
        releaseLaunch = MathHelper.clamp(finite(releaseLaunch, 0.6), 0.0, 1.5);
        hungerPerBlock = MathHelper.clamp(finite(hungerPerBlock, 0.0), 0.0, 0.5);
        lineOfSightBreakTicks = MathHelper.clamp(lineOfSightBreakTicks, 10, 200);
        disableRadius = MathHelper.clamp(disableRadius, 0, 16);
        maxPacketsPerSecond = MathHelper.clamp(maxPacketsPerSecond, 5, 100);
        extenderBlocks = MathHelper.clamp(finite(extenderBlocks, 16.0), 4.0, 32.0);
        maxExtenderLevel = MathHelper.clamp(maxExtenderLevel, 0, 5);
        rangeHardCap = MathHelper.clamp(finite(rangeHardCap, 80.0), 16.0, 128.0);
        pullSpeed = MathHelper.clamp(finite(pullSpeed, 0.9), 0.2, 2.0);
        pullAcceleration = MathHelper.clamp(finite(pullAcceleration, 0.15), 0.02, 1.0);
        pullArriveDistance = MathHelper.clamp(finite(pullArriveDistance, 1.5), 1.0, 4.0);
        pullStallTicks = MathHelper.clamp(pullStallTicks, 10, 200);
        fallGraceTicks = MathHelper.clamp(fallGraceTicks, 0, 200);
        pendingAnchorTimeoutTicks = MathHelper.clamp(pendingAnchorTimeoutTicks, 100, 6000);
        maxLinesPerPlayer = MathHelper.clamp(maxLinesPerPlayer, 1, 64);
        maxLinesPerChunk = MathHelper.clamp(maxLinesPerChunk, 1, 32);
        minAnchorDistance = MathHelper.clamp(finite(minAnchorDistance, 3.0), 2.0, 16.0);
        ammoPerLine = MathHelper.clamp(ammoPerLine, 0, 16);
        lineSag = MathHelper.clamp(finite(lineSag, 0.04), 0.0, 0.15);
        lineRemoval = "anyone".equals(lineRemoval) ? "anyone" : "owner";
        lineGrabDistance = MathHelper.clamp(finite(lineGrabDistance, 1.2), 0.5, 2.0);
        lineClimbSpeed = MathHelper.clamp(finite(lineClimbSpeed, 0.15), 0.05, 0.5);
        uphillSlowdown = MathHelper.clamp(finite(uphillSlowdown, 0.5), 0.0, 0.9);
        maxRidersPerLine = MathHelper.clamp(maxRidersPerLine, 1, 8);
        riderSpacing = MathHelper.clamp(finite(riderSpacing, 1.0), 0.6, 3.0);
        gripStaminaTicks = MathHelper.clamp(gripStaminaTicks, 40, 2400);
        lineReleasePush = MathHelper.clamp(finite(lineReleasePush, 0.4), 0.0, 1.5);
        lineRenderBudget = MathHelper.clamp(lineRenderBudget, 1000, 50000);
        climbAcceleration = MathHelper.clamp(finite(climbAcceleration, 0.05), 0.01, 0.5);
        slideAcceleration = MathHelper.clamp(finite(slideAcceleration, 0.04), 0.0, 0.2);
        slideFriction = MathHelper.clamp(finite(slideFriction, 0.004), 0.0, 0.05);
        slideMaxSpeed = MathHelper.clamp(finite(slideMaxSpeed, 0.6), 0.1, 1.0);
        slideBrake = MathHelper.clamp(finite(slideBrake, 0.03), 0.005, 0.3);
        hardBrake = MathHelper.clamp(finite(hardBrake, 0.08), 0.02, 0.5);
        autoBrakeDistance = MathHelper.clamp(finite(autoBrakeDistance, 2.5), 1.0, 5.0);
        jumpMomentum = MathHelper.clamp(finite(jumpMomentum, 0.8), 0.0, 1.0);
        slideKey = "back_only".equals(slideKey) ? "back_only" : "sneak_back";
        chainVolume = MathHelper.clamp(finite(chainVolume, 1.0), 0.0, 1.0);
        mantleMode = "jump_key".equals(mantleMode) || "off".equals(mantleMode) ? mantleMode : "auto";
        mantleTicks = MathHelper.clamp(mantleTicks, 6, 10);
        mantleReach = MathHelper.clamp(finite(mantleReach, 1.2), 0.8, 2.0);
        ledgeAssistDistance = MathHelper.clamp(finite(ledgeAssistDistance, 1.0), 0.0, 1.5);
        mantleVolume = MathHelper.clamp(finite(mantleVolume, 1.0), 0.0, 1.0);
    }

    public boolean mantleOff() {
        return "off".equals(mantleMode);
    }

    public boolean mantleOnJump() {
        return "jump_key".equals(mantleMode);
    }

    /** Everything from {@code server} except the client's own display settings. */
    public CannonConfig withClientSettingsOf(CannonConfig local) {
        CannonConfig copy = copy();
        copy.showHud = local.showHud;
        copy.lineRenderBudget = local.lineRenderBudget;
        copy.slideKey = local.slideKey;
        copy.chainVolume = local.chainVolume;
        copy.chainLoops = local.chainLoops;
        copy.speedFov = local.speedFov;
        copy.cameraShake = local.cameraShake;
        copy.speedHud = local.speedHud;
        copy.mantleEffects = local.mantleEffects;
        copy.mantleVolume = local.mantleVolume;
        copy.anchorPreview = local.anchorPreview;
        copy.keyHints = local.keyHints;
        copy.clamp();
        return copy;
    }

    public String toJson() {
        return GSON.toJson(this);
    }

    public static CannonConfig fromJson(String json) {
        CannonConfig config = GSON.fromJson(json, CannonConfig.class);
        if (config == null) {
            config = new CannonConfig();
        }
        config.clamp();
        return config;
    }

    private static double finite(double value, double fallback) {
        return Double.isFinite(value) ? value : fallback;
    }

    public CannonConfig copy() {
        return GSON.fromJson(GSON.toJson(this), CannonConfig.class);
    }
}
