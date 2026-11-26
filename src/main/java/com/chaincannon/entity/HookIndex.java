package com.chaincannon.entity;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Client-side lookup from a player's entity id to the hooks it owns, kept up to date by the hooks as they tick (no scan of the world). The
 * server keeps its own state in {@link com.chaincannon.chain.ChainManager}. Only ever touched on the client thread.
 */
public final class HookIndex {
    private static final Int2ObjectOpenHashMap<List<GrappleHookEntity>> BY_OWNER = new Int2ObjectOpenHashMap<>();

    private HookIndex() {
    }

    static void put(GrappleHookEntity hook, int owner) {
        List<GrappleHookEntity> list = BY_OWNER.computeIfAbsent(owner, k -> new ArrayList<>(2));
        if (!list.contains(hook)) {
            list.add(hook);
        }
    }

    static void remove(GrappleHookEntity hook, int owner) {
        List<GrappleHookEntity> list = BY_OWNER.get(owner);
        if (list != null) {
            list.remove(hook);
            if (list.isEmpty()) {
                BY_OWNER.remove(owner);
            }
        }
    }

    /** The owner's hooks still in its world, oldest first (stale entries are dropped on the way). */
    public static List<GrappleHookEntity> of(Entity owner) {
        List<GrappleHookEntity> list = BY_OWNER.get(owner.getId());
        if (list == null) {
            return List.of();
        }
        for (Iterator<GrappleHookEntity> it = list.iterator(); it.hasNext(); ) {
            GrappleHookEntity hook = it.next();
            if (hook.isRemoved() || hook.getWorld() != owner.getWorld() || hook.getOwnerId() != owner.getId()) {
                it.remove();
            }
        }
        return list;
    }

    /** The newest hook of this owner that holds (bitten into a block), or null. This is the chain the player climbs. */
    public static @Nullable GrappleHookEntity climbable(Entity owner) {
        List<GrappleHookEntity> list = of(owner);
        for (int i = list.size() - 1; i >= 0; i--) {
            GrappleHookEntity hook = list.get(i);
            if (hook.getState() == HookState.ATTACHED && !hook.hasTargetEntity()) {
                return hook;
            }
        }
        return null;
    }

    public static void clear() {
        BY_OWNER.clear();
    }
}
