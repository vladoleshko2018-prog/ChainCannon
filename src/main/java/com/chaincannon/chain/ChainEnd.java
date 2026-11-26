package com.chaincannon.chain;

/** Why a chain ended. Detaching gives the hook back; breaking loses it. */
public enum ChainEnd {
    // ---- the player lets go: the hook reels back and returns to the inventory
    RELEASED(Kind.RETRACT, null),
    JUMPED(Kind.RETRACT, null),
    MISSED(Kind.RETRACT, null),
    MODE_SWITCH(Kind.RETRACT, null),
    /** The pull brought the player to the hook. */
    ARRIVED(Kind.RETRACT, null),
    /** The pull was held back by a block for too long. */
    STALLED(Kind.RETRACT, "pull_blocked"),
    /** A chain_line shot set the first anchor (or was refused): the hook flies back. */
    LINE_ANCHOR(Kind.RETRACT, null),
    /** A chain_line shot made the chain: the hook becomes part of it. */
    LINE_MADE(Kind.VANISH, null),
    SWITCHED_ITEM(Kind.RETRACT, "switched_item"),
    SCREEN(Kind.RETRACT, null),
    VEHICLE(Kind.RETRACT, "vehicle"),
    TELEPORT(Kind.RETRACT, "teleport"),
    FLYING(Kind.RETRACT, null),
    DISABLED(Kind.RETRACT, "disabled"),
    DISABLED_AREA(Kind.RETRACT, "disabled_area"),
    // ---- the player is gone from here: the hook vanishes at once (and is still given back)
    DEATH(Kind.VANISH, null),
    LOGOUT(Kind.VANISH, null),
    DIMENSION(Kind.VANISH, null),
    SERVER_STOP(Kind.VANISH, null),
    // ---- the chain snaps: the hook is lost
    BLOCK_GONE(Kind.BREAK, "snapped"),
    HOOK_GONE(Kind.BREAK, "snapped"),
    TARGET_GONE(Kind.BREAK, "snapped"),
    LINE_OF_SIGHT(Kind.BREAK, "line_of_sight"),
    OVERSTRETCHED(Kind.BREAK, "snapped");

    public enum Kind {
        RETRACT, VANISH, BREAK
    }

    private final Kind kind;
    private final String message;

    ChainEnd(Kind kind, String message) {
        this.kind = kind;
        this.message = message;
    }

    public Kind kind() {
        return this.kind;
    }

    /** The action bar message key suffix ({@code message.chaincannon.<suffix>}), or null for none. */
    public String message() {
        return this.message;
    }

    public boolean returnsHook() {
        return this.kind != Kind.BREAK;
    }
}
