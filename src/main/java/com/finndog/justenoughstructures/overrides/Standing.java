package com.finndog.justenoughstructures.overrides;

import net.minecraft.network.chat.Component;

/**
 * How the edit of a structure's file stands with the game: whether it's in use, what it waits for, or
 * that it's left out. {@code why} says what for, and is null unless it's left out.
 */
public record Standing(Use use, Component why) {
    /** Sent by number, so new ones go last. */
    public enum Use {
        /** Not edited, and nothing waits. */
        NONE,
        IN_USE,
        /** Saved or removed since the world was opened, which is when the game reads it. */
        AFTER_REOPEN,
        /** Left out as the game read it, as it couldn't be used. */
        LEFT_OUT,
        /** Saved or removed since the last /reload, which is when the game reads it. */
        AFTER_RELOAD,
        /** The same, and it also lets a structure where only opening the world again can put it. */
        AFTER_RELOAD_AND_REOPEN;

        public boolean needsReload() {
            return this == AFTER_RELOAD || this == AFTER_RELOAD_AND_REOPEN;
        }

        public boolean waits() {
            return needsReload() || this == AFTER_REOPEN;
        }
    }

    public static final Standing NONE = new Standing(Use.NONE, null);
    public static final Standing IN_USE = new Standing(Use.IN_USE, null);
    public static final Standing AFTER_REOPEN = new Standing(Use.AFTER_REOPEN, null);

    public static final Standing AFTER_RELOAD = new Standing(Use.AFTER_RELOAD, null);
    public static final Standing AFTER_RELOAD_AND_REOPEN = new Standing(Use.AFTER_RELOAD_AND_REOPEN, null);

    public static Standing leftOut(Component why) {
        return new Standing(Use.LEFT_OUT, why);
    }

    public boolean isLeftOut() {
        return use == Use.LEFT_OUT;
    }
}
