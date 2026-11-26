package com.chaincannon.client.particle;

import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleFactory;
import net.minecraft.client.particle.ParticleTextureSheet;
import net.minecraft.client.particle.SpriteBillboardParticle;
import net.minecraft.client.particle.SpriteProvider;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.particle.SimpleParticleType;

/** A short-lived hot spark: bright, falls and bounces, cools from yellow to dull red. */
public class SparkParticle extends SpriteBillboardParticle {
    private final SpriteProvider sprites;

    protected SparkParticle(ClientWorld world, double x, double y, double z, double vx, double vy, double vz, SpriteProvider sprites) {
        super(world, x, y, z, vx, vy, vz);
        this.sprites = sprites;
        this.velocityX = vx + (this.random.nextDouble() - 0.5) * 0.15;
        this.velocityY = vy + this.random.nextDouble() * 0.12;
        this.velocityZ = vz + (this.random.nextDouble() - 0.5) * 0.15;
        this.gravityStrength = 0.9f;
        this.velocityMultiplier = 0.92f;
        this.maxAge = 6 + this.random.nextInt(8);
        this.scale = 0.04f + this.random.nextFloat() * 0.03f;
        this.collidesWithWorld = true;
        setSpriteForAge(sprites);
    }

    @Override
    public void tick() {
        super.tick();
        if (!this.dead) {
            setSpriteForAge(this.sprites);
            float t = (float) this.age / this.maxAge;
            this.red = 1.0f;
            this.green = 0.85f - 0.55f * t;
            this.blue = 0.35f - 0.3f * t;
        }
    }

    @Override
    public ParticleTextureSheet getType() {
        return ParticleTextureSheet.PARTICLE_SHEET_OPAQUE;
    }

    @Override
    protected int getBrightness(float tint) {
        return 0xF000F0;
    }

    public record Factory(SpriteProvider sprites) implements ParticleFactory<SimpleParticleType> {
        @Override
        public Particle createParticle(SimpleParticleType type, ClientWorld world, double x, double y, double z, double vx, double vy, double vz) {
            return new SparkParticle(world, x, y, z, vx, vy, vz, this.sprites);
        }
    }
}
