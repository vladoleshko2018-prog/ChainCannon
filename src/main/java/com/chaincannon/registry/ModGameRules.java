package com.chaincannon.registry;

import net.fabricmc.fabric.api.gamerule.v1.GameRuleFactory;
import net.fabricmc.fabric.api.gamerule.v1.GameRuleRegistry;
import net.minecraft.world.GameRules;

public final class ModGameRules {
    /** {@code /gamerule chainCannonEnabled false} stops all cannons in the world and drops everyone hanging from a chain. */
    public static final GameRules.Key<GameRules.BooleanRule> CHAIN_CANNON_ENABLED =
            GameRuleRegistry.register("chainCannonEnabled", GameRules.Category.PLAYER, GameRuleFactory.createBooleanRule(true));

    private ModGameRules() {
    }

    public static void register() {
    }
}
