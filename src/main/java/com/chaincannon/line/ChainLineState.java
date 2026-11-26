package com.chaincannon.line;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.PersistentState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The persistent chains of one dimension ({@code data/chaincannon_lines.dat} in that dimension's folder). Independent of chunks: a chain stays
 * when its chunks unload and is back after a restart. Indexed by chunk (both anchor chunks and the middle) for the per-chunk limit and for
 * finding the chains near a player.
 */
public final class ChainLineState extends PersistentState {
    public static final String NAME = "chaincannon_lines";
    private static final int VERSION = 1;

    private final Map<UUID, ChainLine> lines = new LinkedHashMap<>();
    private final Long2ObjectOpenHashMap<Set<UUID>> byChunk = new Long2ObjectOpenHashMap<>();

    public static final Type<ChainLineState> TYPE = new Type<>(ChainLineState::new, ChainLineState::fromNbt, null);

    public static ChainLineState of(ServerWorld world) {
        return world.getPersistentStateManager().getOrCreate(TYPE, NAME);
    }

    public static ChainLineState fromNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        ChainLineState state = new ChainLineState();
        NbtList list = nbt.getList("Lines", NbtElement.COMPOUND_TYPE);
        for (int i = 0; i < list.size(); i++) {
            ChainLine line = ChainLine.fromNbt(list.getCompound(i));
            if (line != null) {
                state.put(line);
            }
        }
        return state;
    }

    @Override
    public NbtCompound writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        nbt.putInt("Version", VERSION);
        NbtList list = new NbtList();
        for (ChainLine line : this.lines.values()) {
            list.add(line.toNbt());
        }
        nbt.put("Lines", list);
        return nbt;
    }

    public void add(ChainLine line) {
        put(line);
        markDirty();
    }

    private void put(ChainLine line) {
        this.lines.put(line.id(), line);
        for (long chunk : chunks(line)) {
            this.byChunk.computeIfAbsent(chunk, k -> new HashSet<>()).add(line.id());
        }
    }

    public @Nullable ChainLine remove(UUID id) {
        ChainLine line = this.lines.remove(id);
        if (line != null) {
            for (long chunk : chunks(line)) {
                Set<UUID> set = this.byChunk.get(chunk);
                if (set != null) {
                    set.remove(id);
                    if (set.isEmpty()) {
                        this.byChunk.remove(chunk);
                    }
                }
            }
            markDirty();
        }
        return line;
    }

    public @Nullable ChainLine get(UUID id) {
        return this.lines.get(id);
    }

    public Collection<ChainLine> all() {
        return this.lines.values();
    }

    public int size() {
        return this.lines.size();
    }

    /** Chains with an anchor in this chunk. */
    public int countTouching(ChunkPos chunk) {
        int count = 0;
        Set<UUID> set = this.byChunk.get(chunk.toLong());
        if (set != null) {
            for (UUID id : set) {
                ChainLine line = this.lines.get(id);
                if (line != null && (line.chunkA().equals(chunk) || line.chunkB().equals(chunk))) {
                    count++;
                }
            }
        }
        return count;
    }

    public int countOwnedBy(UUID owner) {
        int count = 0;
        for (ChainLine line : this.lines.values()) {
            if (line.owner().equals(owner)) {
                count++;
            }
        }
        return count;
    }

    /** Chains indexed in the square of chunks within {@code radius} chunks of {@code center}. */
    public List<ChainLine> near(ChunkPos center, int radius) {
        List<ChainLine> out = new ArrayList<>();
        if (this.lines.isEmpty()) {
            return out;
        }
        Set<UUID> seen = new HashSet<>();
        if ((2L * radius + 1) * (2L * radius + 1) > this.byChunk.size() * 4L) {
            for (ChainLine line : this.lines.values()) {            // few chains: cheaper to check them all
                ChunkPos mid = new ChunkPos(net.minecraft.util.math.BlockPos.ofFloored(line.middle()));
                if (Math.abs(mid.x - center.x) <= radius && Math.abs(mid.z - center.z) <= radius) {
                    out.add(line);
                }
            }
            return out;
        }
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                Set<UUID> set = this.byChunk.get(ChunkPos.toLong(center.x + dx, center.z + dz));
                if (set != null) {
                    for (UUID id : set) {
                        if (seen.add(id)) {
                            out.add(this.lines.get(id));
                        }
                    }
                }
            }
        }
        return out;
    }

    private static long[] chunks(ChainLine line) {
        ChunkPos mid = new ChunkPos(net.minecraft.util.math.BlockPos.ofFloored(line.middle()));
        return new long[]{line.chunkA().toLong(), line.chunkB().toLong(), mid.toLong()};
    }
}
