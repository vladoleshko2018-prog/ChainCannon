package com.chaincannon.line;

import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

/**
 * The shape of a persistent chain, shared by the server (riders' positions, reach checks) and the client (drawing): a straight span from A to B
 * that sags at its middle as a parabola, the sag hanging straight down minus the part of "down" that runs along the chain (so a vertical chain
 * does not sag). The client's chain mesh uses the same formula, so hands are drawn on the chain.
 */
public final class LineGeometry {
    private LineGeometry() {
    }

    /** The point at {@code t} (0 at A, 1 at B). */
    public static Vec3d point(Vec3d a, Vec3d b, double sag, double t) {
        Vec3d span = b.subtract(a);
        return a.add(span.multiply(t)).add(sagOffset(span, sag, t));
    }

    public static Vec3d sagOffset(Vec3d span, double sag, double t) {
        double d = span.length();
        if (d < 1.0E-6 || sag <= 0.0) {
            return Vec3d.ZERO;
        }
        Vec3d along = span.multiply(1.0 / d);
        Vec3d down = new Vec3d(0.0, -1.0, 0.0);
        Vec3d perp = down.subtract(along.multiply(down.dotProduct(along)));   // length = how horizontal the chain is
        return perp.multiply(sag * 4.0 * t * (1.0 - t));
    }

    /** Unit tangent at {@code t}. */
    public static Vec3d tangent(Vec3d a, Vec3d b, double sag, double t) {
        Vec3d span = b.subtract(a);
        double d = span.length();
        if (d < 1.0E-6) {
            return new Vec3d(1.0, 0.0, 0.0);
        }
        Vec3d along = span.multiply(1.0 / d);
        Vec3d down = new Vec3d(0.0, -1.0, 0.0);
        Vec3d perp = down.subtract(along.multiply(down.dotProduct(along)));
        Vec3d dt = span.add(perp.multiply(sag * 4.0 * (1.0 - 2.0 * t)));
        return dt.normalize();
    }

    /** The {@code t} of the point on the chain closest to {@code p}: a coarse scan, then a few steps of refinement. */
    public static double closestT(Vec3d a, Vec3d b, double sag, Vec3d p) {
        int steps = 24;
        double best = 0.0;
        double bestD = Double.MAX_VALUE;
        for (int i = 0; i <= steps; i++) {
            double t = (double) i / steps;
            double d = point(a, b, sag, t).squaredDistanceTo(p);
            if (d < bestD) {
                bestD = d;
                best = t;
            }
        }
        double step = 1.0 / steps;
        for (int k = 0; k < 8; k++) {
            step *= 0.5;
            for (double t : new double[]{best - step, best + step}) {
                double c = MathHelper.clamp(t, 0.0, 1.0);
                double d = point(a, b, sag, c).squaredDistanceTo(p);
                if (d < bestD) {
                    bestD = d;
                    best = c;
                }
            }
        }
        return best;
    }

    public static double distance(Vec3d a, Vec3d b, double sag, Vec3d p) {
        return point(a, b, sag, closestT(a, b, sag, p)).distanceTo(p);
    }
}
