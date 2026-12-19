package com.finndog.justenoughstructures.server;

import it.unimi.dsi.fastutil.longs.Long2BooleanLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The blocks changed in the structure edit dimension, noted as they change (from EditCopyMixin, on
 * Level.setBlock) so that each one can be copied into the other copies of its piece at the end of the
 * tick, and the count of unsaved changes kept without reading every spot again. Every change counts:
 * a player's building, commands and other mods' tools alike. JES's own writes there (placing, clearing
 * and the copying itself) are made quietly and not noted.
 *
 * <p>What a block holds, as a sign's text or a chest's items, is noted too (from EditDataMixin), but
 * only outside the dimension's own tick: there it's the game changing it, as a furnace burning its fuel.
 */
public final class EditCopies {
    /** Where blocks changed since the last tick, in the order they changed, and whether any of it was by hand. */
    private static final Long2BooleanLinkedOpenHashMap CHANGED = new Long2BooleanLinkedOpenHashMap();
    /** The chunks those blocks are in, packed as the game packs a chunk's place, for EditSessions to keep loaded. */
    private static final LongOpenHashSet CHUNKS = new LongOpenHashSet();
    private static boolean quiet;
    private static boolean asTemplates;
    /** What the copying has cost since it was last read, for the game tests: changes taken, blocks written, nanoseconds. */
    private static long edits;
    private static long writes;
    private static long nanos;
    private static long most;

    /** A changed spot, and whether it was changed by hand: by a player, a command or another mod, not by the dimension's own tick. */
    record Noted(BlockPos pos, boolean byHand) {
    }

    private EditCopies() {
    }

    /** A block that was {@code before} was changed in {@code level}: noted as {@link #changed} does, unless it's a furnace the game lit or put out. Called for every block set in every level. */
    public static void blockChanged(Level level, BlockPos pos, BlockState before) {
        if (!level.dimension().equals(EditPlots.LEVEL) || quiet || !(level instanceof ServerLevel here)) {
            return;
        }
        // Another mod's tool may set blocks from its own thread, which only notes them.
        PlacedStructure placed = here.getServer().isSameThread() ? EditSessions.placedAt(pos) : null;
        if (placed == null || !placed.blockChanged(pos, before, level.getBlockState(pos), EditMobs.ticking())) {
            changed(level, pos);
        }
    }

    /** A block was changed in {@code level}: noted if that's the edit dimension on the server. */
    public static void changed(Level level, BlockPos pos) {
        if (!level.dimension().equals(EditPlots.LEVEL) || quiet || !(level instanceof ServerLevel)) {
            return;
        }
        synchronized (CHANGED) {
            CHANGED.put(pos.asLong(), CHANGED.get(pos.asLong()) || !EditMobs.ticking());
            CHUNKS.add((pos.getX() >> 4 & 0xFFFFFFFFL) | (long) (pos.getZ() >> 4) << 32);
        }
    }

    /** What a block holds was changed in {@code level}: noted as a changed block is, if it was by hand. Called for every block entity in every level. */
    public static void dataChanged(Level level, BlockPos pos) {
        if (!EditMobs.ticking()) {
            changed(level, pos);
        } else if (level instanceof ServerLevel here && level.dimension().equals(EditPlots.LEVEL)) {
            PlacedStructure placed = EditSessions.placedAt(pos);
            if (placed != null) {
                placed.dataTicked(here, pos);
            }
        }
    }

    /** The game rolled the loot of a container, in any level. In an edit plot that's kept from counting as a change. */
    public static void rolled(BlockEntity container) {
        if (container.getLevel() instanceof ServerLevel level && level.dimension().equals(EditPlots.LEVEL)) {
            PlacedStructure placed = EditSessions.placedAt(container.getBlockPos());
            if (placed != null) {
                placed.rolled(level, container.getBlockPos());
            }
        }
    }

    /** Whether JES itself is changing blocks, in {@link #quietly}. */
    static boolean quiet() {
        return quiet;
    }

    /**
     * Whether a block set in {@code level} now skips its placing code (rails turning, redstone working
     * out its power, a pumpkin on snow making a golem): JES's own writes in the edit dimension do, so a
     * block shows as it was written, as world generation leaves one. Called from EditPlacingMixin.
     */
    public static boolean placesInertly(Level level) {
        return quiet && !level.isClientSide() && level.dimension().equals(EditPlots.LEVEL);
    }

    /**
     * Whether a block entity added to {@code level} now is left unstarted: no ticker and, on Forge and
     * NeoForge, no onLoad. So while JES puts its templates' blocks in a plot ({@link #asTemplates}), as
     * world generation leaves a block entity until its chunk is loaded: a clock or hive stands still, and
     * mods that start their work there, as Lootr swapping loot chests, see nothing. Called from EditPlacingMixin.
     */
    public static boolean leavesUnstarted(Level level) {
        return asTemplates && placesInertly(level);
    }

    /** Runs {@code write} without noting the blocks it changes, or letting them drop anything. Server thread only. */
    public static void quietly(Runnable write) {
        boolean was = quiet;
        quiet = true;
        try {
            write.run();
        } finally {
            quiet = was;
        }
    }

    /**
     * Runs {@code write} quietly, as putting back what the templates have: the block entities it adds
     * are left unstarted ({@link #leavesUnstarted}). Not for copying a player's change, whose copies
     * should work as the block they copy does, as a furnace burning. Server thread only.
     */
    static void asTemplates(Runnable write) {
        boolean was = asTemplates;
        asTemplates = true;
        try {
            quietly(write);
        } finally {
            asTemplates = was;
        }
    }

    /** Takes the next changed spot, oldest first, or null if none is left. */
    static Noted next() {
        synchronized (CHANGED) {
            return CHANGED.isEmpty() ? null : new Noted(BlockPos.of(CHANGED.firstLongKey()), CHANGED.removeFirstBoolean());
        }
    }

    /** Takes the chunks changed since this was last called, packed with x in the low half and z in the high. */
    static long[] chunks() {
        synchronized (CHANGED) {
            long[] chunks = CHUNKS.toLongArray();
            CHUNKS.clear();
            return chunks;
        }
    }

    /** Forgets every change noted, as when nobody is editing or the server starts. */
    static void forget() {
        synchronized (CHANGED) {
            CHANGED.clear();
            CHUNKS.clear();
        }
    }

    static void measured(int taken, int written, long took) {
        edits += taken;
        writes += written;
        nanos += took;
        most = Math.max(most, took);
    }

    /**
     * What copying has cost since the last call: changes taken, blocks written, nanoseconds spent, and
     * the most nanoseconds spent in one tick. For the game tests.
     */
    public static long[] cost() {
        long[] cost = {edits, writes, nanos, most};
        edits = 0;
        writes = 0;
        nanos = 0;
        most = 0;
        return cost;
    }
}
