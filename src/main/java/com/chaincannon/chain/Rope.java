package com.chaincannon.chain;

import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.MovementType;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

/**
 * The rope maths shared by the server (which owns the chain length and checks every position) and the client (which moves its own player
 * with the same rules, so climbing feels immediate). The chain is an inextensible rope: the player may be anywhere within {@code length}
 * of the hook, never further. Climbing changes the length; collisions are left to {@link Entity#move}, so the player is never pushed into a
 * block.
 */
public final class Rope {
    /** Where the chain meets a player: the hands, held above the head. */
    public static final double PLAYER_GRIP_Y = 1.8;
    /** Shortest chain: the hook is right above the hands. */
    public static final double MIN_LENGTH = 1.5;
    /** How directly the player must look along the chain for "forward" to climb (cosine of the angle). */
    public static final double CLIMB_LOOK_DOT = 0.2;
    /** A player held back this far beyond the chain length (by a block in the way) stops climbing. */
    public static final double BLOCKED_SLACK = 0.3;
    /** The chain never drags a player faster than this per tick. */
    public static final double MAX_PULL = 1.5;
    /** Top speed while hanging. */
    public static final double MAX_SPEED = 2.5;

    /** Input bits sent by the client (see {@link com.chaincannon.net.ClimbInputPayload}). */
    public static final int IN_UP = 1;
    public static final int IN_DOWN = 2;
    public static final int IN_HANG = 4;
    /** The slide key (on a chain line): only valid together with IN_DOWN. */
    public static final int IN_SLIDE = 8;
    public static final int IN_ALL = IN_UP | IN_DOWN | IN_HANG | IN_SLIDE;

    /** The server's reading of a client's keys: slide only with down, and slide overrides hold-still. Anything else is dropped. */
    public static int validInput(int input) {
        input &= IN_ALL;
        if ((input & IN_SLIDE) != 0) {
            input = (input & IN_DOWN) != 0 ? (input & ~IN_HANG & ~IN_UP) : (input & ~IN_SLIDE);
        }
        return input;
    }

    private Rope() {
    }

    public static Vec3d grip(Entity entity) {
        return grip(entity.getPos(), entity);
    }

    public static Vec3d grip(Vec3d feet, Entity entity) {
        double y = entity instanceof LivingEntity living && living.isPlayer() ? PLAYER_GRIP_Y : entity.getHeight() * 0.5;
        return feet.add(0.0, y, 0.0);
    }

    /**
     * The chain length after one tick of input. Up shortens it (taking in any slack first) while the player looks along the chain, down lets it
     * out to {@code max}, hang (sneak) holds it. A player held back by a block stops climbing instead of winding the chain shorter and shorter.
     */
    public static double nextLength(double length, double distance, int input, double lookDot, double speed, double max) {
        if ((input & IN_HANG) != 0) {
            return Math.min(length, max);
        }
        if ((input & IN_UP) != 0 && lookDot >= CLIMB_LOOK_DOT) {
            if (distance > length + BLOCKED_SLACK) {
                return Math.min(length, max);
            }
            return Math.max(MIN_LENGTH, Math.min(length, distance + 0.1) - speed);
        }
        if ((input & IN_DOWN) != 0) {
            return Math.min(max, length + speed);
        }
        return Math.min(length, max);
    }

    /** The cosine between the entity's look and the direction from its grip to the hook. */
    public static double lookDot(Entity entity, Vec3d hook) {
        Vec3d to = hook.subtract(grip(entity));
        double d = to.length();
        if (d < 1.0E-4) {
            return 1.0;
        }
        return entity.getRotationVec(1.0f).dotProduct(to.multiply(1.0 / d));
    }

    /**
     * The velocity that keeps a point within {@code length} of {@code anchor} after it moves by {@code velocity}: the outward part is cut off and
     * the tangential part kept, which makes a pendulum of a falling player (position-based constraint, stable for any step).
     */
    public static Vec3d constrain(Vec3d point, Vec3d velocity, Vec3d anchor, double length) {
        Vec3d next = point.add(velocity);
        Vec3d off = next.subtract(anchor);
        double d = off.length();
        if (d <= length || d < 1.0E-6) {
            return velocity;
        }
        Vec3d target = anchor.add(off.multiply(length / d));
        Vec3d corrected = target.subtract(point);
        double pull = corrected.length();
        return pull > MAX_PULL ? corrected.multiply(MAX_PULL / pull) : corrected;
    }

    /**
     * One tick of hanging from the chain in the air, replacing vanilla air movement: gravity and drag, strafe keys pump a swing (if allowed),
     * sneaking damps it, the chain holds the player, and {@link Entity#move} resolves collisions.
     *
     * @param strafe the sideways movement input (positive = left), -1..1
     */
    public static void hang(LivingEntity entity, Vec3d anchor, double length, float strafe, boolean still, boolean swing) {
        Vec3d v = entity.getVelocity();
        v = new Vec3d(v.x * 0.98, (v.y - 0.08) * 0.98, v.z * 0.98);
        float yaw = entity.getYaw() * MathHelper.RADIANS_PER_DEGREE;
        if (swing) {
            if (strafe != 0.0f) {
                v = v.add(MathHelper.cos(yaw) * strafe * 0.015, 0.0, MathHelper.sin(yaw) * strafe * 0.015);
            }
        } else {
            v = new Vec3d(v.x * 0.75, v.y, v.z * 0.75);
        }
        if (still) {
            v = new Vec3d(v.x * 0.85, v.y, v.z * 0.85);
        }
        v = constrain(grip(entity), v, anchor, length);
        double speed = v.length();
        if (speed > MAX_SPEED) {
            v = v.multiply(MAX_SPEED / speed);
        }
        entity.setVelocity(v);
        entity.move(MovementType.SELF, v);
        entity.fallDistance = 0.0f;
    }

    /**
     * One tick of the grapple pull: the entity moves straight along the line towards {@code anchor} at {@code speed}, stopping short of it,
     * through {@link Entity#move} so blocks stop it. No gravity while pulled. The server reels the chain in at the same speed and checks the result.
     */
    public static void pull(LivingEntity entity, Vec3d anchor, double speed, double arrive) {
        Vec3d to = anchor.subtract(grip(entity));
        double d = to.length();
        double step = Math.min(speed, Math.max(0.0, d - arrive * 0.8));
        Vec3d v = d < 1.0E-6 ? Vec3d.ZERO : to.multiply(step / d);
        entity.setVelocity(v);
        entity.move(MovementType.SELF, v);
        entity.fallDistance = 0.0f;
    }

    /**
     * After vanilla movement (on the ground, on a ladder, gliding, swimming): pulls the entity back inside the chain if it walked out of it and
     * removes the outward part of its velocity.
     */
    public static void tether(LivingEntity entity, Vec3d anchor, double length) {
        Vec3d grip = grip(entity);
        Vec3d off = grip.subtract(anchor);
        double d = off.length();
        if (d <= length + 0.01 || d < 1.0E-6) {
            return;
        }
        Vec3d correction = anchor.add(off.multiply(length / d)).subtract(grip);
        double pull = correction.length();
        if (pull > 1.0) {
            correction = correction.multiply(1.0 / pull);
        }
        entity.move(MovementType.SELF, correction);
        Vec3d n = off.multiply(1.0 / d);
        Vec3d v = entity.getVelocity();
        double out = v.dotProduct(n);
        if (out > 0.0) {
            entity.setVelocity(v.subtract(n.multiply(out)));
        }
    }
}
