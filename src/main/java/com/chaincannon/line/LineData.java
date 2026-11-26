package com.chaincannon.line;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.util.Uuids;
import net.minecraft.util.math.Vec3d;

import java.util.UUID;

/** What a client needs to draw and ride a persistent chain: its id, both anchor points and its sag. */
public record LineData(UUID id, Vec3d a, Vec3d b, float sag) {
    public static final PacketCodec<ByteBuf, Vec3d> VEC3D = PacketCodec.of(
            (v, buf) -> {
                buf.writeDouble(v.x);
                buf.writeDouble(v.y);
                buf.writeDouble(v.z);
            },
            buf -> new Vec3d(buf.readDouble(), buf.readDouble(), buf.readDouble()));

    public static final PacketCodec<ByteBuf, LineData> CODEC = PacketCodec.of(
            (line, buf) -> {
                Uuids.PACKET_CODEC.encode(buf, line.id());
                VEC3D.encode(buf, line.a());
                VEC3D.encode(buf, line.b());
                buf.writeFloat(line.sag());
            },
            buf -> new LineData(Uuids.PACKET_CODEC.decode(buf), VEC3D.decode(buf), VEC3D.decode(buf), buf.readFloat()));

    public Vec3d point(double t) {
        return LineGeometry.point(this.a, this.b, this.sag, t);
    }
}
