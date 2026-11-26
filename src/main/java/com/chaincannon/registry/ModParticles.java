package com.chaincannon.registry;

import com.chaincannon.ChainCannon;
import net.fabricmc.fabric.api.particle.v1.FabricParticleTypes;
import net.minecraft.particle.SimpleParticleType;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;

public final class ModParticles {
    /** A hot spark thrown off when iron strikes stone (hook impact, muzzle). */
    public static final SimpleParticleType SPARK = Registry.register(Registries.PARTICLE_TYPE, ChainCannon.id("spark"), FabricParticleTypes.simple());

    private ModParticles() {
    }

    public static void register() {
    }
}
