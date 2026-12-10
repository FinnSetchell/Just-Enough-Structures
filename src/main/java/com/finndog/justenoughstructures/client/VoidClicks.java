package com.finndog.justenoughstructures.client;

import com.finndog.justenoughstructures.server.EditPlots;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;

/**
 * Whether clicks stop at structure voids in the edit dimension, as the server last said for this game's
 * player. A mixin reads it on both sides, so it holds nothing from the client's own classes.
 */
public final class VoidClicks {
    /** Off until the player turns it on: a click goes through a void to the block behind, so voids aren't broken by accident. */
    private static volatile boolean clickable;

    private VoidClicks() {
    }

    public static void set(boolean value) {
        clickable = value;
    }

    /** Whether a void in {@code level} has no shape to click, so the game looks past it. */
    public static boolean through(BlockGetter level) {
        return !clickable && level instanceof Level in && in.dimension().equals(EditPlots.LEVEL);
    }
}
