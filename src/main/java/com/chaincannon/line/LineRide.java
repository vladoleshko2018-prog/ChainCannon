package com.chaincannon.line;

import com.chaincannon.chain.Rope;
import com.chaincannon.config.CannonConfig;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.MovementType;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Hand-over-hand movement and sliding along a persistent chain, shared by the server (which owns each rider's {@link Motion}), the client (which
 * predicts it so movement is immediate) and the gametests.
 * <p>
 * The rider has a velocity {@code v} along the chain (blocks per tick, + towards B), integrated each tick in sub-steps of at most
 * {@link #SUB_STEP} blocks, each checked against blocks (a wall or ceiling stops the rider, with no damage):
 * <ul>
 * <li>forward: towards the far anchor at {@code lineClimbSpeed}, reduced uphill by {@code uphillSlowdown} x the rise;</li>
 * <li>back: towards the near anchor at the same normal speed;</li>
 * <li>slide (back + the slide key, only where back is downhill): {@code a = slideAcceleration x slope - slideFriction} per tick, up to
 * {@code slideMaxSpeed} (hard cap {@link #HARD_CAP});</li>
 * <li>releasing the slide key brakes by {@code slideBrake} per tick back to normal speed; forward or sneak brakes by {@code hardBrake};</li>
 * <li>no speed is ever kept going uphill beyond climbing speed (no gaining height by sliding), the speed is capped so the rider can always stop
 * before the end of the chain ({@code v <= sqrt(2 x hardBrake x distance)}, which also gives the soft stop at the anchor within
 * {@code autoBrakeDistance}) and before the next rider ahead.</li>
 * </ul>
 */
public final class LineRide {
    /** Where the hands hold a chain line, above the feet: arms raised over the head, so the chain runs overhead. */
    public static final double GRIP_Y = 2.2;
    /** The hands never come closer than this to an anchor block (blocks along the chain). */
    public static final double END_MARGIN = 0.7;
    /** Largest move along the chain checked against blocks at once. */
    public static final double SUB_STEP = 0.2;
    /** No setting makes a rider faster than this (blocks per tick: 20 blocks a second). */
    public static final double HARD_CAP = 1.0;
    /** The slowest the brakes let a rider move while approaching a stop, so the last centimetres are covered and the stop is exact. */
    public static final double CREEP = 0.02;

    /** A rider's place and speed on a chain. */
    public static final class Motion {
        public double t;
        /** Blocks per tick along the chain, + towards B. */
        public double v;
        /** Blocks slid in the current slide (for the long-slide advancement). */
        public double slid;
        public boolean sliding;

        public Motion(double t) {
            this.t = t;
        }
    }

    private LineRide() {
    }

    /** Where the rider's feet go when the hands are at {@code t}. */
    public static Vec3d feetAt(Vec3d a, Vec3d b, double sag, double t) {
        return LineGeometry.point(a, b, sag, t).subtract(0.0, GRIP_Y, 0.0);
    }

    /** Where a player's hands are when hanging on a chain line. */
    public static Vec3d grip(Entity entity) {
        return entity.getPos().add(0.0, GRIP_Y, 0.0);
    }

    /** Normal climbing speed in the given direction along t (+1 towards B): slower uphill. */
    public static double normalSpeed(Vec3d a, Vec3d b, double sag, double t, int dir, CannonConfig config) {
        double rise = LineGeometry.tangent(a, b, sag, t).y * dir;
        return config.lineClimbSpeed * (1.0 - config.uphillSlowdown * Math.max(0.0, rise));
    }

    /**
     * One tick. {@code gapAhead} is the free distance to the nearest rider ahead in the direction of motion (Double.MAX_VALUE if none);
     * {@code body} is checked against blocks (null: no collision checks).
     */
    public static void step(Motion m, Vec3d a, Vec3d b, double sag, int input, boolean towardB, CannonConfig config, double gapAhead,
                            @Nullable Entity body) {
        double span = Math.max(1.0E-3, a.distanceTo(b));
        int fwd = towardB ? 1 : -1;
        boolean slide = (input & Rope.IN_SLIDE) != 0 && (input & Rope.IN_DOWN) != 0;
        boolean up = (input & Rope.IN_UP) != 0 && !slide;
        boolean down = (input & Rope.IN_DOWN) != 0;
        boolean hold = (input & Rope.IN_HANG) != 0 && !slide;
        double ty = LineGeometry.tangent(a, b, sag, m.t).y;              // rise per block towards B
        double slope = Math.abs(ty);

        m.sliding = false;
        if (hold) {
            m.v = approach(m.v, 0.0, config.hardBrake);
        } else if (up) {
            double target = fwd * normalSpeed(a, b, sag, m.t, fwd, config);
            boolean braking = Math.signum(m.v) != fwd || Math.abs(m.v) > Math.abs(target);
            m.v = approach(m.v, target, braking ? config.hardBrake : config.climbAcceleration);
        } else if (down) {
            int dir = -fwd;
            if (slide) {
                int downhillDir = ty < -1.0E-3 ? 1 : ty > 1.0E-3 ? -1 : 0;
                if (downhillDir != 0) {
                    dir = downhillDir;                                  // a slide always goes downhill, whichever anchor that is
                }
            }
            double normal = normalSpeed(a, b, sag, m.t, dir, config);
            boolean downhill = ty * dir < -1.0E-3;
            if (slide && downhill) {
                double accel = config.slideAcceleration * slope - config.slideFriction;
                if (Math.signum(m.v) == -dir && m.v != 0.0) {
                    m.v = approach(m.v, 0.0, config.hardBrake);            // going the other way first: stop
                } else {
                    double speed = Math.abs(m.v) < normal ? Math.min(normal, Math.abs(m.v) + config.climbAcceleration) : Math.abs(m.v) + accel;
                    m.v = dir * MathHelper.clamp(speed, 0.0, Math.min(config.slideMaxSpeed, HARD_CAP));
                }
                m.sliding = Math.abs(m.v) > normal + 1.0E-3;
            } else {
                boolean fast = Math.abs(m.v) > normal || Math.signum(m.v) == -dir;
                m.v = approach(m.v, dir * normal, fast ? config.slideBrake : config.climbAcceleration);
            }
        } else {
            m.v = approach(m.v, 0.0, Math.abs(m.v) > config.lineClimbSpeed ? config.slideBrake : config.climbAcceleration);
        }

        // No height is gained by sliding: going uphill, never faster than climbing.
        int moving = (int) Math.signum(m.v);
        if (moving != 0 && ty * moving > 0.05) {
            double cap = normalSpeed(a, b, sag, m.t, moving, config);
            if (Math.abs(m.v) > cap) {
                m.v = moving * Math.max(cap, Math.abs(m.v) - config.hardBrake);
            }
        }
        // Always able to stop: before the end of the chain (the soft stop at the anchor) and before the rider ahead.
        double margin = Math.min(0.45, END_MARGIN / span);
        if (moving != 0) {
            double toEnd = (moving > 0 ? (1.0 - margin - m.t) : (m.t - margin)) * span;
            double stopEnd = Math.max(CREEP, Math.sqrt(2.0 * config.hardBrake * Math.max(0.0, toEnd)));
            if (toEnd < config.autoBrakeDistance) {
                stopEnd = Math.min(stopEnd, Math.max(0.03, toEnd / config.autoBrakeDistance * config.lineClimbSpeed * 2.0));
            }
            double stopAhead = gapAhead <= config.riderSpacing ? 0.0 : Math.max(Math.min(CREEP, gapAhead - config.riderSpacing),
                    Math.sqrt(2.0 * config.hardBrake * (gapAhead - config.riderSpacing)));
            double limit = Math.min(Math.min(stopEnd, stopAhead), HARD_CAP);
            if (Math.abs(m.v) > limit) {
                m.v = moving * limit;
            }
        }

        // Integrate in sub-steps; a wall or ceiling stops the rider where they are.
        double distance = Math.abs(m.v);
        int steps = Math.max(1, (int) Math.ceil(distance / SUB_STEP));
        double dt = m.v / span / steps;
        for (int i = 0; i < steps && dt != 0.0; i++) {
            double next = MathHelper.clamp(m.t + dt, margin, 1.0 - margin);
            if (body != null && blocked(body, feetAt(a, b, sag, next))) {
                m.v = 0.0;
                break;
            }
            if (m.sliding) {
                m.slid += Math.abs(next - m.t) * span;
            }
            boolean clamped = next != m.t + dt;
            m.t = next;
            if (clamped) {
                m.v = 0.0;                                         // at the end of the chain: stopped softly
                break;
            }
        }
        if (!m.sliding) {
            m.slid = 0.0;
        }
    }

    private static double approach(double v, double target, double rate) {
        return v < target ? Math.min(target, v + rate) : Math.max(target, v - rate);
    }

    /**
     * True if a block would cut short the move of the entity's feet to {@code feet} sideways or upwards: a wall or a ceiling, and the move is
     * refused. Ground or a platform under the feet does not block: it carries the body while the hands slide along the chain.
     */
    public static boolean blocked(Entity entity, Vec3d feet) {
        Vec3d wanted = feet.subtract(entity.getPos());
        Vec3d allowed = Entity.adjustMovementForCollisions(entity, wanted, entity.getBoundingBox(), entity.getWorld(), List.of());
        double dx = wanted.x - allowed.x;
        double dz = wanted.z - allowed.z;
        double up = wanted.y > 0.0 ? wanted.y - allowed.y : 0.0;
        return dx * dx + dz * dz > 0.02 * 0.02 || up > 0.02;
    }

    /**
     * How far the entity is from where the chain holds it, not counting a body that stands higher than its hanging point on something solid
     * (the server corrects only real strays).
     */
    public static double offChain(Entity entity, Vec3d feet) {
        Vec3d diff = entity.getPos().subtract(feet);
        double dy = diff.y > 0.0 && entity.isOnGround() ? 0.0 : diff.y;
        return Math.sqrt(diff.x * diff.x + dy * dy + diff.z * diff.z);
    }

    /** Moves the body of a self-moving rider (the client, or a gametest's stand-in) to where its hands are on the chain, through collisions. */
    public static void moveBody(LivingEntity entity, Vec3d a, Vec3d b, double sag, double t) {
        Vec3d delta = feetAt(a, b, sag, t).subtract(entity.getPos());
        double len = delta.length();
        if (len > 1.5) {
            delta = delta.multiply(1.5 / len);
        }
        entity.setVelocity(delta);
        entity.move(MovementType.SELF, delta);
        entity.fallDistance = 0.0f;
    }

    /** The velocity a rider leaves the chain with when jumping off: {@code jumpMomentum} of the speed along the chain, a push and a hop. */
    public static Vec3d jumpVelocity(Vec3d a, Vec3d b, double sag, Motion m, Vec3d look, CannonConfig config) {
        Vec3d along = LineGeometry.tangent(a, b, sag, m.t).multiply(m.v * config.jumpMomentum);
        Vec3d flat = new Vec3d(look.x, 0.0, look.z);
        flat = flat.lengthSquared() < 1.0E-4 ? Vec3d.ZERO : flat.normalize();
        return along.add(flat.multiply(config.lineReleasePush)).add(0.0, 0.25 + config.lineReleasePush * 0.25, 0.0);
    }
}
