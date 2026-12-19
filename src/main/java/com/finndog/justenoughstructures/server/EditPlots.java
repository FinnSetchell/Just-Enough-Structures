package com.finndog.justenoughstructures.server;

import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.Levels;
import com.finndog.justenoughstructures.capture.StructureSnapshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;

/**
 * The structure edit dimension, declared in JES's own data pack, and the plots in it. Its dimension
 * type (one file per format, under src/versioned) is the overworld's, always at midday, with respawn
 * anchors that work and no weather (on 26.1 and later through having a ceiling, before that through
 * EditWeatherMixin), so the sky never darkens while editing. One plot per
 * structure being edited, {@link #SPACING} blocks apart along x, so the biggest structure JES shows
 * ({@link StructureSnapshot#MAX_SIZE} blocks across) never reaches the next. While a plot is in use its
 * middle chunks, and any others changed, are kept loaded the way /forceload does it, and it is emptied
 * when the last player leaves.
 */
public final class EditPlots {
    public static final ResourceKey<Level> LEVEL = ResourceKey.create(Registries.DIMENSION, JustEnoughStructures.id("structure_edit"));
    /** The same dimension as the data pack declares it, which worlds count as stable (see WorldDimensionsMixin). */
    public static final ResourceKey<LevelStem> STEM = ResourceKey.create(Registries.LEVEL_STEM, JustEnoughStructures.id("structure_edit"));
    /** How far apart plots are, in blocks: twice the biggest structure, so one in the middle of a plot keeps out of the next. */
    public static final int SPACING = 2 * StructureSnapshot.MAX_SIZE;
    /** How far a plot reaches either side of its middle, in blocks. */
    private static final int HALF = SPACING / 2;
    /** How many chunks around a plot's middle stay loaded while it is in use. */
    static final int HELD_CHUNKS = 2;
    /** The height players arrive at, flying, until a structure is placed there. */
    static final int ARRIVAL_Y = 100;

    private EditPlots() {
    }

    /** The edit dimension, or null when the data pack that declares it is turned off. */
    public static ServerLevel level(MinecraftServer server) {
        return server.getLevel(LEVEL);
    }

    /** Where players arrive in plot {@code index}. */
    public static BlockPos middle(int index) {
        return new BlockPos(index * SPACING, ARRIVAL_Y, 0);
    }

    /** The plot whose ground the x coordinate is on. */
    public static int plotAt(double x) {
        return Math.floorDiv((int) Math.floor(x) + HALF, SPACING);
    }

    /** The ground plot {@code index} covers, at any height. */
    static BoundingBox bounds(int index) {
        BlockPos middle = middle(index);
        return new BoundingBox(middle.getX() - HALF, Integer.MIN_VALUE, middle.getZ() - HALF,
                middle.getX() + HALF - 1, Integer.MAX_VALUE, middle.getZ() + HALF - 1);
    }

    /** Whether the chunk is on plot {@code index}'s ground. */
    static boolean inPlot(int index, int chunkX, int chunkZ) {
        BoundingBox bounds = bounds(index);
        return chunkX >= bounds.minX() >> 4 && chunkX <= bounds.maxX() >> 4 && chunkZ >= bounds.minZ() >> 4 && chunkZ <= bounds.maxZ() >> 4;
    }

    /** Empties the plot and lets all its chunks go, when no one is editing in it any more. */
    static void release(ServerLevel level, int index) {
        clear(level, index);
        hold(level, index, false);
        // And any held for a structure placed there, as a crash leaves them held.
        //? if >=1.21.11 {
        /*long[] forced = level.getForceLoadedChunks().toLongArray();
        *///?} else {
        long[] forced = level.getForcedChunks().toLongArray();
        //?}
        for (long chunk : forced) {
            // Packed as the game packs a chunk's place: x in the low half, z in the high.
            int x = (int) chunk;
            int z = (int) (chunk >>> 32);
            if (inPlot(index, x, z)) {
                level.setChunkForced(x, z, false);
            }
        }
    }

    /** Keeps every chunk a placed structure covers loaded, so it's all there while the plot is in use and all emptied after. */
    static void hold(ServerLevel level, BoundingBox area) {
        for (int x = area.minX() >> 4; x <= area.maxX() >> 4; x++) {
            for (int z = area.minZ() >> 4; z <= area.maxZ() >> 4; z++) {
                level.setChunkForced(x, z, true);
            }
        }
    }

    /** Whether every chunk under {@code area} is loaded and ticking its entities, as a held chunk soon is. */
    static boolean entitiesTicking(ServerLevel level, BoundingBox area) {
        for (int x = area.minX() >> 4; x <= area.maxX() >> 4; x++) {
            for (int z = area.minZ() >> 4; z <= area.maxZ() >> 4; z++) {
                if (!level.isPositionEntityTicking(new BlockPos(x << 4, 0, z << 4))) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Keeps the plot's middle chunks loaded, or lets them go. */
    static void hold(ServerLevel level, int index, boolean held) {
        BlockPos middle = middle(index);
        int chunkX = middle.getX() >> 4;
        int chunkZ = middle.getZ() >> 4;
        for (int x = chunkX - HELD_CHUNKS; x <= chunkX + HELD_CHUNKS; x++) {
            for (int z = chunkZ - HELD_CHUNKS; z <= chunkZ + HELD_CHUNKS; z++) {
                level.setChunkForced(x, z, held);
            }
        }
    }

    /**
     * Empties the plot: every block in its held chunks and any others loaded becomes air, containers
     * emptied first so nothing spills, and every entity there but players is removed. Chunks further
     * out that aren't loaded are left as they are: EditSessions keeps every chunk changed while the plot
     * is in use loaded until it's released. Not noted as changes for live copy.
     */
    static void clear(ServerLevel level, int index) {
        EditCopies.quietly(() -> clearAll(level, index));
    }

    private static void clearAll(ServerLevel level, int index) {
        BoundingBox bounds = bounds(index);
        int middleChunkX = middle(index).getX() >> 4;
        int minY = Levels.minY(level);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;
        for (int chunkX = bounds.minX() >> 4; chunkX <= bounds.maxX() >> 4; chunkX++) {
            for (int chunkZ = bounds.minZ() >> 4; chunkZ <= bounds.maxZ() >> 4; chunkZ++) {
                // The held chunks are loaded if they aren't yet, as just after a start; the rest only if they are.
                boolean held = Math.abs(chunkX - middleChunkX) <= HELD_CHUNKS && Math.abs(chunkZ) <= HELD_CHUNKS;
                LevelChunk chunk = held ? level.getChunk(chunkX, chunkZ) : level.getChunkSource().getChunkNow(chunkX, chunkZ);
                if (chunk == null) {
                    continue;
                }
                LevelChunkSection[] sections = chunk.getSections();
                for (int i = 0; i < sections.length; i++) {
                    if (sections[i].hasOnlyAir()) {
                        continue;
                    }
                    int bottom = minY + i * 16;
                    for (int y = bottom; y < bottom + 16; y++) {
                        for (int x = chunkX << 4; x < (chunkX << 4) + 16; x++) {
                            for (int z = chunkZ << 4; z < (chunkZ << 4) + 16; z++) {
                                pos.set(x, y, z);
                                if (level.getBlockState(pos).isAir()) {
                                    continue;
                                }
                                if (level.getBlockEntity(pos) instanceof Container container) {
                                    container.clearContent();
                                }
                                level.setBlock(pos, Blocks.AIR.defaultBlockState(), flags);
                            }
                        }
                    }
                }
            }
        }
        AABB box = new AABB(bounds.minX(), minY, bounds.minZ(), bounds.maxX() + 1, Levels.maxY(level) + 1, bounds.maxZ() + 1);
        for (Entity entity : level.getEntities((Entity) null, box, entity -> !(entity instanceof Player))) {
            entity.discard();
        }
    }
}
