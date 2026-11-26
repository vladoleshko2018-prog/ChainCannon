package com.chaincannon.line;

import net.minecraft.block.Block;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtHelper;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Vec3d;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * A persistent chain between two block anchors. Saved with its world ({@link ChainLineState}): the exact anchor points on the block faces, the
 * anchor blocks and what they were (a chain whose anchor block changes removes itself), the sag, the owner and the hooks it cost.
 */
public final class ChainLine {
    private final UUID id;
    private final Vec3d a;
    private final Vec3d b;
    private final BlockPos aPos;
    private final BlockPos bPos;
    private final Block aBlock;
    private final Block bBlock;
    private final double sag;
    private final UUID owner;
    private final int ammo;

    public ChainLine(UUID id, Vec3d a, Vec3d b, BlockPos aPos, BlockPos bPos, Block aBlock, Block bBlock, double sag, UUID owner, int ammo) {
        this.id = id;
        this.a = a;
        this.b = b;
        this.aPos = aPos.toImmutable();
        this.bPos = bPos.toImmutable();
        this.aBlock = aBlock;
        this.bBlock = bBlock;
        this.sag = sag;
        this.owner = owner;
        this.ammo = ammo;
    }

    public UUID id() {
        return this.id;
    }

    public Vec3d a() {
        return this.a;
    }

    public Vec3d b() {
        return this.b;
    }

    public BlockPos aPos() {
        return this.aPos;
    }

    public BlockPos bPos() {
        return this.bPos;
    }

    public Block aBlock() {
        return this.aBlock;
    }

    public Block bBlock() {
        return this.bBlock;
    }

    public double sag() {
        return this.sag;
    }

    public UUID owner() {
        return this.owner;
    }

    public int ammo() {
        return this.ammo;
    }

    public double span() {
        return this.a.distanceTo(this.b);
    }

    public Vec3d middle() {
        return LineGeometry.point(this.a, this.b, this.sag, 0.5);
    }

    public Vec3d point(double t) {
        return LineGeometry.point(this.a, this.b, this.sag, t);
    }

    public Box bounds() {
        return new Box(this.a, this.b).union(new Box(middle(), middle())).expand(0.5);
    }

    public ChunkPos chunkA() {
        return new ChunkPos(this.aPos);
    }

    public ChunkPos chunkB() {
        return new ChunkPos(this.bPos);
    }

    public LineData toData() {
        return new LineData(this.id, this.a, this.b, (float) this.sag);
    }

    public NbtCompound toNbt() {
        NbtCompound nbt = new NbtCompound();
        nbt.putUuid("Id", this.id);
        putVec(nbt, "A", this.a);
        putVec(nbt, "B", this.b);
        nbt.put("APos", NbtHelper.fromBlockPos(this.aPos));
        nbt.put("BPos", NbtHelper.fromBlockPos(this.bPos));
        nbt.putString("ABlock", Registries.BLOCK.getId(this.aBlock).toString());
        nbt.putString("BBlock", Registries.BLOCK.getId(this.bBlock).toString());
        nbt.putDouble("Sag", this.sag);
        nbt.putUuid("Owner", this.owner);
        nbt.putInt("Ammo", this.ammo);
        return nbt;
    }

    /** Reads a saved chain, or null if it is unreadable (a removed block mod, a corrupted entry): such a chain is dropped. */
    public static @Nullable ChainLine fromNbt(NbtCompound nbt) {
        if (!nbt.containsUuid("Id") || !nbt.containsUuid("Owner")) {
            return null;
        }
        BlockPos aPos = NbtHelper.toBlockPos(nbt, "APos").orElse(null);
        BlockPos bPos = NbtHelper.toBlockPos(nbt, "BPos").orElse(null);
        Identifier aId = Identifier.tryParse(nbt.getString("ABlock"));
        Identifier bId = Identifier.tryParse(nbt.getString("BBlock"));
        if (aPos == null || bPos == null || aId == null || bId == null || !Registries.BLOCK.containsId(aId) || !Registries.BLOCK.containsId(bId)) {
            return null;
        }
        return new ChainLine(nbt.getUuid("Id"), getVec(nbt, "A"), getVec(nbt, "B"), aPos, bPos, Registries.BLOCK.get(aId), Registries.BLOCK.get(bId),
                nbt.getDouble("Sag"), nbt.getUuid("Owner"), nbt.getInt("Ammo"));
    }

    private static void putVec(NbtCompound nbt, String key, Vec3d v) {
        nbt.putDouble(key + "X", v.x);
        nbt.putDouble(key + "Y", v.y);
        nbt.putDouble(key + "Z", v.z);
    }

    private static Vec3d getVec(NbtCompound nbt, String key) {
        return new Vec3d(nbt.getDouble(key + "X"), nbt.getDouble(key + "Y"), nbt.getDouble(key + "Z"));
    }
}
