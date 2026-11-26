package com.chaincannon.client.render;

import com.chaincannon.ChainCannon;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.WorldRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * Builds a chain as instanced links: every link is an oval of four thin iron bars (vanilla chain proportions: 3 px wide, 6 px long, 1 px thick),
 * each one turned a quarter round from the last so they interlock. The chain follows a parabola that sags with slack (the same curve as
 * {@code LineGeometry} on the server, so riders' hands sit on it), shivers for a moment after a hook bites, and dips a little under riders.
 * <p>
 * Bounded cost: at most {@link #MAX_LINKS} links per chain (further links are spaced out), light sampled every few links, flat crossed ribbons
 * instead of links far away or when the frame's link budget is spent.
 */
public final class ChainMesh {
    public static final Identifier TEXTURE = ChainCannon.id("textures/entity/chain_link.png");

    private static final float LINK_LENGTH = 6.0f / 16.0f;
    private static final float LINK_WIDTH = 3.0f / 16.0f;
    private static final float BAR = 1.0f / 16.0f;
    /** From one link's middle to the next: the inside length, so each link rests in the next one's bend. */
    public static final float PITCH = LINK_LENGTH - 2.0f * BAR;
    public static final int MAX_LINKS = 352;          // 80 blocks of chain at full density
    public static final double DETAIL_DISTANCE = 48.0;
    private static final int LIGHT_EVERY = 6;
    private static final Vector3f UP = new Vector3f(0.0f, 1.0f, 0.0f);

    private ChainMesh() {
    }

    /** A hook's chain from {@code a} to {@code b}: it sags by the slack between the chain {@code length} and the span. */
    public static void draw(VertexConsumer buffer, MatrixStack.Entry entry, World world, Vec3d origin, Vector3f a, Vector3f b, float length,
                            float wobble, boolean detailed) {
        float d = a.distance(b);
        if (d < 0.05f) {
            return;
        }
        Vector3f along = new Vector3f(b).sub(a).div(d);
        float downLen = (float) Math.sqrt(Math.max(0.0f, 1.0f - along.y * along.y));
        float slack = Math.max(0.0f, length - d);
        float sag = Math.min((float) Math.sqrt(3.0 * d * slack / 8.0) + 0.012f * d * downLen, d * 0.5f);
        drawCurve(buffer, entry, world, origin, a, b, sag, wobble, detailed, 0xFFFFFFFF, null);
    }

    /**
     * Draws the curve from {@code a} to {@code b} (relative to the matrix origin, which is {@code origin} in the world) with sag {@code sag} at
     * its middle (scaled by how horizontal it is, as in LineGeometry). {@code dips} are pairs of (t, depth) pulling the chain down locally.
     * Returns the number of links drawn.
     */
    public static int drawCurve(VertexConsumer buffer, MatrixStack.Entry entry, World world, Vec3d origin, Vector3f a, Vector3f b, float sag,
                                float wobble, boolean detailed, int color, float @Nullable [] dips) {
        Vector3f span = new Vector3f(b).sub(a);
        float d = span.length();
        if (d < 0.05f) {
            return 0;
        }
        Vector3f along = new Vector3f(span).div(d);
        // "perp": straight down minus whatever part of "down" runs along the chain; its length is how horizontal the chain is.
        Vector3f perp = new Vector3f(0.0f, -1.0f, 0.0f);
        perp.sub(new Vector3f(along).mul(perp.dot(along)));
        Vector3f side = new Vector3f(along).cross(UP);
        if (side.lengthSquared() < 1.0E-4f) {
            side.set(1.0f, 0.0f, 0.0f);
        }
        side.normalize();

        float realSag = sag * perp.length();
        float curve = d + 8.0f * realSag * realSag / (3.0f * d);
        int links = MathHelper.clamp(Math.round(curve / PITCH), 2, MAX_LINKS);
        if (!detailed) {
            ribbon(buffer, entry, world, origin, a, span, perp, side, sag, wobble, dips, Math.max(2, links / 4), color);
            return 0;
        }

        Vector3f center = new Vector3f();
        Vector3f next = new Vector3f();
        Vector3f tangent = new Vector3f();
        Vector3f u = new Vector3f();
        Vector3f w = new Vector3f();
        BlockPos.Mutable at = new BlockPos.Mutable();
        int light = 0;
        float h = 0.5f / links;
        for (int k = 0; k < links; k++) {
            float t = (k + 0.5f) / links;
            point(center, a, span, perp, side, sag, wobble, dips, t);
            point(next, a, span, perp, side, sag, wobble, dips, Math.min(1.0f, t + h));
            point(tangent, a, span, perp, side, sag, wobble, dips, Math.max(0.0f, t - h));
            tangent.set(next).sub(tangent);
            if (tangent.lengthSquared() < 1.0E-8f) {
                tangent.set(along);
            }
            tangent.normalize();
            u.set(tangent).cross(side);
            if (u.lengthSquared() < 1.0E-4f) {
                u.set(tangent).cross(UP);
            }
            u.normalize();
            w.set(u).cross(tangent).normalize();
            if (k % 2 == 1) {
                Vector3f swap = new Vector3f(u);
                u.set(w);
                w.set(swap);
            }
            if (k % LIGHT_EVERY == 0) {
                at.set(origin.x + center.x, origin.y + center.y, origin.z + center.z);
                light = WorldRenderer.getLightmapCoordinates(world, at);
            }
            link(buffer, entry, center, tangent, u, w, light, color);
        }
        return links;
    }

    private static void point(Vector3f out, Vector3f a, Vector3f span, Vector3f perp, Vector3f side, float sag, float wobble, float @Nullable [] dips,
                              float t) {
        float bend = 4.0f * t * (1.0f - t);
        float shiver = wobble * MathHelper.sin(MathHelper.PI * t);
        float dip = 0.0f;
        if (dips != null) {
            for (int i = 0; i + 1 < dips.length; i += 2) {
                float x = (t - dips[i]) / 0.08f;
                dip += dips[i + 1] * (float) Math.exp(-x * x);
            }
        }
        out.set(span).mul(t).add(a);
        out.add(perp.x * sag * bend + side.x * shiver, perp.y * sag * bend + side.y * shiver - dip, perp.z * sag * bend + side.z * shiver);
    }

    /** One link: two long side bars and two short end bars. */
    private static void link(VertexConsumer buffer, MatrixStack.Entry entry, Vector3f c, Vector3f along, Vector3f across, Vector3f thick, int light, int color) {
        float half = BAR / 2.0f;
        float sideOffset = LINK_WIDTH / 2.0f - half;
        float endOffset = LINK_LENGTH / 2.0f - half;
        Vector3f p = new Vector3f();
        for (int s = -1; s <= 1; s += 2) {
            p.set(across).mul(s * sideOffset).add(c);
            box(buffer, entry, p, across, along, thick, half, LINK_LENGTH / 2.0f - BAR, half, 0.0f, 0.5f, light, color);
            p.set(along).mul(s * endOffset).add(c);
            box(buffer, entry, p, across, along, thick, LINK_WIDTH / 2.0f, half, half, 0.5f, 1.0f, light, color);
        }
    }

    /** Far away (or over budget): two crossed flat strips along the curve, textured like the links. */
    private static void ribbon(VertexConsumer buffer, MatrixStack.Entry entry, World world, Vec3d origin, Vector3f a, Vector3f span, Vector3f perp,
                               Vector3f side, float sag, float wobble, float @Nullable [] dips, int segments, int color) {
        Vector3f p0 = new Vector3f();
        Vector3f p1 = new Vector3f();
        Vector3f up = new Vector3f(side).cross(new Vector3f(span).normalize()).normalize();
        float half = LINK_WIDTH / 2.0f;
        int light = WorldRenderer.getLightmapCoordinates(world, BlockPos.ofFloored(origin.x + a.x + span.x * 0.5, origin.y + a.y + span.y * 0.5,
                origin.z + a.z + span.z * 0.5));
        for (int i = 0; i < segments; i++) {
            point(p0, a, span, perp, side, sag, wobble, dips, (float) i / segments);
            point(p1, a, span, perp, side, sag, wobble, dips, (float) (i + 1) / segments);
            quad(buffer, entry, p0, p1, side, half, light, color);
            quad(buffer, entry, p0, p1, up, half, light, color);
        }
    }

    private static void quad(VertexConsumer buffer, MatrixStack.Entry entry, Vector3f p0, Vector3f p1, Vector3f across, float half, int light, int color) {
        Vector3f n = new Vector3f(p1).sub(p0).cross(across).normalize();
        vertex(buffer, entry, p0.x - across.x * half, p0.y - across.y * half, p0.z - across.z * half, 0.0f, 0.0f, light, n, color);
        vertex(buffer, entry, p0.x + across.x * half, p0.y + across.y * half, p0.z + across.z * half, 0.5f, 0.0f, light, n, color);
        vertex(buffer, entry, p1.x + across.x * half, p1.y + across.y * half, p1.z + across.z * half, 0.5f, 1.0f, light, n, color);
        vertex(buffer, entry, p1.x - across.x * half, p1.y - across.y * half, p1.z - across.z * half, 0.0f, 1.0f, light, n, color);
    }

    /** A box round {@code c} with half sizes {@code hx, hy, hz} along the unit axes {@code ax, ay, az}; every face shows the texture's columns u0..u1. */
    static void box(VertexConsumer buffer, MatrixStack.Entry entry, Vector3f c, Vector3f ax, Vector3f ay, Vector3f az, float hx, float hy, float hz,
                    float u0, float u1, int light, int color) {
        for (int f = 0; f < 6; f++) {
            Vector3f n = switch (f) {
                case 0 -> ax;
                case 1 -> new Vector3f(ax).negate();
                case 2 -> ay;
                case 3 -> new Vector3f(ay).negate();
                case 4 -> az;
                default -> new Vector3f(az).negate();
            };
            int[] face = FACES[f];
            for (int v = 0; v < 4; v++) {
                float sx = face[v * 3] * hx;
                float sy = face[v * 3 + 1] * hy;
                float sz = face[v * 3 + 2] * hz;
                vertex(buffer, entry, c.x + ax.x * sx + ay.x * sy + az.x * sz, c.y + ax.y * sx + ay.y * sy + az.y * sz,
                        c.z + ax.z * sx + ay.z * sy + az.z * sz, v < 2 ? u0 : u1, v == 1 || v == 2 ? 1.0f : 0.0f, light, n, color);
            }
        }
    }

    /** A small shackle plate where a persistent chain is fastened. */
    public static void shackle(VertexConsumer buffer, MatrixStack.Entry entry, Vector3f at, int light) {
        Vector3f x = new Vector3f(1.0f, 0.0f, 0.0f);
        Vector3f y = new Vector3f(0.0f, 1.0f, 0.0f);
        Vector3f z = new Vector3f(0.0f, 0.0f, 1.0f);
        box(buffer, entry, at, x, y, z, 0.14f, 0.14f, 0.14f, 0.5f, 1.0f, light, 0xFFFFFFFF);
    }

    private static final int[][] FACES = {
            {1, -1, -1, 1, 1, -1, 1, 1, 1, 1, -1, 1},
            {-1, -1, 1, -1, 1, 1, -1, 1, -1, -1, -1, -1},
            {-1, 1, -1, -1, 1, 1, 1, 1, 1, 1, 1, -1},
            {-1, -1, 1, -1, -1, -1, 1, -1, -1, 1, -1, 1},
            {-1, -1, 1, 1, -1, 1, 1, 1, 1, -1, 1, 1},
            {-1, 1, -1, 1, 1, -1, 1, -1, -1, -1, -1, -1}};

    private static void vertex(VertexConsumer buffer, MatrixStack.Entry entry, float x, float y, float z, float u, float v, int light, Vector3f n, int color) {
        buffer.vertex(entry, x, y, z).color(color).texture(u, v).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, n.x, n.y, n.z);
    }
}
