package com.chaincannon.entity;

/** The life of a hook. The server decides every change; the client only draws it. */
public enum HookState {
    /** Shot from the cannon, flying in an arc. */
    FLYING,
    /** Bitten into a block (or, if allowed, an entity): the chain holds. */
    ATTACHED,
    /** Released or missed: reeling back to the cannon, then gone (the hook goes back into the inventory at once). */
    RETRACTING,
    /** The chain snapped: the hook is lost; the entity lingers a few ticks for the break effects, then is removed. */
    BROKEN;

    private static final HookState[] VALUES = values();

    public static HookState byId(int id) {
        return id >= 0 && id < VALUES.length ? VALUES[id] : BROKEN;
    }
}
