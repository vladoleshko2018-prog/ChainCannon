package com.chaincannon;

import com.chaincannon.chain.ChainManager;
import com.chaincannon.config.CannonConfig;
import com.chaincannon.line.ChainLines;
import com.chaincannon.line.LineRiders;
import com.chaincannon.net.ChainNetworking;
import com.chaincannon.registry.ModComponents;
import com.chaincannon.registry.ModEntities;
import com.chaincannon.registry.ModGameRules;
import com.chaincannon.registry.ModItems;
import com.chaincannon.registry.ModParticles;
import com.chaincannon.registry.ModSounds;
import net.fabricmc.api.ModInitializer;
import net.minecraft.util.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Chain Cannon: a handheld cannon that fires a grappling hook on a chain the player can climb.
 * <p>
 * Common entry point. Everything the server needs is registered here; client code (rendering, keys, HUD, animation) lives in the
 * {@code client} source set and is never loaded by a dedicated server.
 */
public class ChainCannon implements ModInitializer {
    public static final String MOD_ID = "chaincannon";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    public static Identifier id(String path) {
        return Identifier.of(MOD_ID, path);
    }

    @Override
    public void onInitialize() {
        CannonConfig.load();
        ModSounds.register();
        ModParticles.register();
        ModComponents.register();
        ModEntities.register();
        ModItems.register();
        ModGameRules.register();
        ChainNetworking.register();
        ChainManager.register();
        ChainLines.register();
        LineRiders.register();
        com.chaincannon.line.Mantling.register();
        LOGGER.info("Chain Cannon loaded (max chain length {}, {} chain(s) per player)", CannonConfig.get().maxLength, CannonConfig.get().maxChainsPerPlayer);
    }
}
